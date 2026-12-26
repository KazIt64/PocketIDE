package com.pocketcode.app.data.projects

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class SnapshotEntry(val size: Long = 0L, val mtime: Long = 0L, val sha256: String = "")

@Serializable
data class ProjectSnapshot(val files: Map<String, SnapshotEntry> = emptyMap())

/**
 * SAF project access + app-private mirror + base snapshot
 * (`noBackupFilesDir/workspaces/<id>`, `filesDir/project-state/<id>.json`).
 * All methods switch to [io] and never throw for provider errors where a
 * boolean/null failure result is more useful.
 */
class ProjectRepository(
    private val context: Context,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : WorkspaceStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    data class LocalRead(
        val text: String?,
        val binary: Boolean = false,
        val tooLarge: Boolean = false,
        val exists: Boolean = false,
    )

    data class RemoteContent(val bytes: ByteArray, val size: Long, val mtime: Long)

    data class RemoteNode(
        val path: String,
        val name: String,
        val isDir: Boolean,
        val size: Long,
        val mtime: Long,
        val doc: DocumentFile,
    )

    // ---- paths ----

    fun mirrorRoot(projectId: String): File = File(context.noBackupFilesDir, "workspaces/$projectId")

    override fun sanitizeRelative(path: String): String =
        path.split('/').filter { it.isNotEmpty() && it != "." && it != ".." }.joinToString("/") { sanitizeName(it) }

    fun sanitizeName(raw: String): String =
        raw.replace('/', '_').replace('\u0000', '_').trim().let { if (it.isEmpty() || it == "." || it == "..") "untitled" else it }

    override fun mirrorFile(projectId: String, path: String): File {
        val root = mirrorRoot(projectId).canonicalFile
        val cleaned = sanitizeRelative(path)
        require(cleaned.isNotEmpty()) { "Empty path" }
        val file = File(root, cleaned).canonicalFile
        require(file.path.startsWith(root.path + File.separator)) { "Path escapes mirror: $path" }
        return file
    }

    private fun snapshotFile(projectId: String): File =
        File(context.filesDir, "project-state/$projectId.json")

    // ---- open / mirror ----

    suspend fun openProject(treeUri: Uri): Result<OpenedProject> = withContext(io) {
        runCatching {
            try {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            } catch (_: SecurityException) {
                try {
                    context.contentResolver.takePersistableUriPermission(
                        treeUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                } catch (_: SecurityException) {
                    // Read-only grants still allow opening; writes will surface an error banner.
                }
            }
            val root = DocumentFile.fromTreeUri(context, treeUri)
            if (root == null || !root.exists() || !root.isDirectory) {
                error("Folder is not accessible")
            }
            val projectId = sha256Hex(treeUri.toString().toByteArray())
            val name = sanitizeName(root.name ?: "project")
            val mirror = mirrorRoot(projectId)
            if (!mirror.exists()) mirror.mkdirs()

            val nodes = ArrayList<RemoteNode>()
            // Walk must be complete before the mirror is pruned: a partial walk
            // (provider error / depth limit) would otherwise delete local files.
            walkRemote(root, "", nodes)
            val remoteFiles = nodes.filter { !it.isDir }
            val remoteFilePaths = remoteFiles.map { it.path }.toSet()
            val remoteDirPaths = nodes.filter { it.isDir }.map { it.path }.toSet()

            // Copy/overwrite all remote files first. Any failure aborts the open
            // and leaves the previous mirror + snapshot untouched (no pruning).
            nodes.filter { it.isDir }.forEach { File(mirror, it.path).mkdirs() }
            for (node in remoteFiles) {
                val target = mirrorFile(projectId, node.path)
                target.parentFile?.mkdirs()
                copyRemoteToFile(node.doc.uri, target)
            }
            // Only after every remote file was copied successfully prune mirror
            // entries that no longer exist remotely (external deletes while closed).
            mirror.walkTopDown().filter { it.isFile }.forEach { f ->
                val rel = f.relativeTo(mirror).path.replace(File.separatorChar, '/')
                if (rel !in remoteFilePaths) f.delete()
            }
            // Prune empty mirror dirs that are not remote dirs anymore.
            mirror.walkBottomUp().filter { it.isDirectory && it != mirror }.forEach { d ->
                val rel = d.relativeTo(mirror).path.replace(File.separatorChar, '/')
                if (rel !in remoteDirPaths && d.list()?.isEmpty() == true) d.delete()
            }

            val snapshot = buildSnapshot(projectId, remoteFiles)
            saveSnapshotInternal(projectId, snapshot)
            OpenedProject(
                projectId = projectId,
                uri = treeUri.toString(),
                name = name,
                mirrorDir = mirror.absolutePath,
                files = listMirrorInternal(projectId),
            )
        }
    }

    private fun copyRemoteToFile(uri: Uri, target: File) {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Provider returned no stream for ${target.name}")
        input.use { stream ->
            val temp = File(target.parentFile, target.name + ".tmp-" + System.nanoTime())
            try {
                FileOutputStream(temp).use { out -> stream.copyTo(out) }
                if (temp.renameTo(target)) return
                // Some providers/filesystems refuse rename-over-existing; fall back
                // to delete + rename and only report success if the target exists.
                target.delete()
                if (!temp.renameTo(target)) {
                    // Last resort: rewrite target directly from temp.
                    temp.inputStream().use { src -> FileOutputStream(target).use { src.copyTo(it) } }
                }
            } finally {
                if (temp.exists()) temp.delete()
            }
        }
    }

    /**
     * Walks the SAF tree depth-first. Throws [IOException] when the tree cannot
     * be listed completely (depth limit, listFiles failure, unreadable entry)
     * so callers never prune the mirror from a partial listing.
     */
    private fun walkRemote(dir: DocumentFile, base: String, out: MutableList<RemoteNode>, depth: Int = 0) {
        if (depth > MAX_WALK_DEPTH) {
            throw IOException("Folder nesting is too deep (> $MAX_WALK_DEPTH levels)")
        }
        val children = try {
            dir.listFiles()
        } catch (e: Exception) {
            throw IOException("Could not list folder '${base.ifEmpty { "/" }}': ${e.message}", e)
        }
        for (child in children) {
            val rawName = try {
                child.name
            } catch (e: Exception) {
                throw IOException("Could not read an entry name in '${base.ifEmpty { "/" }}'", e)
            } ?: throw IOException("Provider returned an unnamed entry in '${base.ifEmpty { "/" }}'")
            val name = sanitizeName(rawName)
            val path = if (base.isEmpty()) name else "$base/$name"
            try {
                if (child.isDirectory) {
                    out.add(RemoteNode(path, name, true, -1L, child.lastModified(), child))
                    walkRemote(child, path, out, depth + 1)
                } else if (child.isFile) {
                    out.add(RemoteNode(path, name, false, child.length(), child.lastModified(), child))
                }
            } catch (e: IOException) {
                throw e
            } catch (e: Exception) {
                throw IOException("Could not read '$path': ${e.message}", e)
            }
        }
    }

    private fun listRemoteNodesLocked(root: DocumentFile): List<RemoteNode> {
        val nodes = ArrayList<RemoteNode>()
        walkRemote(root, "", nodes)
        return nodes
    }

    fun mirrorExists(projectId: String, path: String): Boolean = try {
        mirrorFile(projectId, path).exists()
    } catch (_: Exception) {
        false
    }

    fun listMirrorInternal(projectId: String): List<ProjectFile> {
        val root = mirrorRoot(projectId)
        if (!root.exists()) return emptyList()
        val out = ArrayList<ProjectFile>()
        root.walkTopDown().forEach { f ->
            if (f == root) return@forEach
            val rel = f.relativeTo(root).path.replace(File.separatorChar, '/')
            if (rel.isEmpty()) return@forEach
            if (f.isDirectory) {
                out.add(ProjectFile(path = rel, name = f.name, size = -1L, mtime = f.lastModified()))
            } else if (f.isFile) {
                if (f.name.contains(".tmp-")) return@forEach
                out.add(ProjectFile(path = rel, name = f.name, size = f.length(), mtime = f.lastModified()))
            }
        }
        return out.sortedWith(compareBy({ it.path.count { c -> c == '/' } }, { it.path.lowercase() }))
    }

    suspend fun listMirror(projectId: String): List<ProjectFile> = withContext(io) { listMirrorInternal(projectId) }

    // ---- local mirror IO ----

    suspend fun readLocal(projectId: String, path: String, maxBytes: Long = MAX_EDITABLE_BYTES): LocalRead = withContext(io) {
        val file = try {
            mirrorFile(projectId, path)
        } catch (_: Exception) {
            return@withContext LocalRead(null, exists = false)
        }
        if (!file.exists() || !file.isFile) return@withContext LocalRead(null, exists = false)
        if (file.length() > maxBytes) return@withContext LocalRead(null, tooLarge = true, exists = true)
        val bytes = try {
            file.readBytes()
        } catch (_: Exception) {
            return@withContext LocalRead(null, exists = false)
        }
        if (isProbablyBinary(bytes)) {
            LocalRead(null, binary = true, exists = true)
        } else {
            LocalRead(bytes.toString(Charsets.UTF_8), exists = true)
        }
    }

    override suspend fun writeLocalText(projectId: String, path: String, text: String): Boolean = withContext(io) {
        try {
            writeAtomic(mirrorFile(projectId, path), text.toByteArray(Charsets.UTF_8))
        } catch (_: Exception) {
            false
        }
    }

    override suspend fun writeLocalBytes(projectId: String, path: String, bytes: ByteArray): Boolean = withContext(io) {
        try {
            writeAtomic(mirrorFile(projectId, path), bytes)
        } catch (_: Exception) {
            false
        }
    }

    private fun writeAtomic(target: File, bytes: ByteArray): Boolean {
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, target.name + ".tmp-" + System.nanoTime())
        return try {
            FileOutputStream(temp).use { it.write(bytes) }
            if (!temp.renameTo(target)) {
                target.delete()
                if (!temp.renameTo(target)) {
                    temp.delete()
                    return false
                }
            }
            true
        } catch (_: Exception) {
            temp.delete()
            false
        }
    }

    suspend fun deleteLocal(projectId: String, path: String): Boolean = withContext(io) {
        try {
            val file = mirrorFile(projectId, path)
            val ok = if (file.isDirectory) file.deleteRecursively() else !file.exists() || file.delete()
            if (ok) pruneEmptyParents(projectId, file)
            ok
        } catch (_: Exception) {
            false
        }
    }

    private fun pruneEmptyParents(projectId: String, file: File) {
        val root = mirrorRoot(projectId).canonicalFile
        var parent = file.canonicalFile.parentFile
        while (parent != null && parent != root && parent.path.startsWith(root.path)) {
            val children = parent.list()
            if (children != null && children.isEmpty()) {
                if (!parent.delete()) break
                parent = parent.parentFile
            } else {
                break
            }
        }
    }

    override suspend fun createLocalDir(projectId: String, path: String): Boolean = withContext(io) {
        try {
            val dir = mirrorFile(projectId, path)
            dir.mkdirs() || dir.isDirectory
        } catch (_: Exception) {
            false
        }
    }

    suspend fun renameLocal(projectId: String, oldPath: String, newPath: String): Boolean = withContext(io) {
        try {
            val src = mirrorFile(projectId, oldPath)
            val dst = mirrorFile(projectId, newPath)
            if (!src.exists()) return@withContext false
            if (dst.exists()) return@withContext false
            dst.parentFile?.mkdirs()
            src.renameTo(dst)
        } catch (_: Exception) {
            false
        }
    }

    // ---- SAF remote operations ----

    private fun rootDoc(treeUri: String): DocumentFile? {
        val root = try {
            DocumentFile.fromTreeUri(context, Uri.parse(treeUri))
        } catch (_: Exception) {
            null
        }
        return if (root != null && root.exists() && root.isDirectory) root else null
    }

    private fun findRemote(root: DocumentFile, path: String): DocumentFile? {
        if (path.isEmpty()) return root
        var cur: DocumentFile = root
        for (seg in sanitizeRelative(path).split('/')) {
            if (seg.isEmpty()) continue
            val next = try {
                cur.findFile(seg)
            } catch (_: Exception) {
                null
            } ?: return null
            cur = next
        }
        return cur
    }

    private fun ensureRemoteDir(root: DocumentFile, segments: List<String>): DocumentFile? {
        var cur: DocumentFile = root
        for (seg in segments) {
            val next = try {
                cur.findFile(seg) ?: cur.createDirectory(seg)
            } catch (_: Exception) {
                null
            } ?: return null
            if (!next.isDirectory) return null
            cur = next
        }
        return cur
    }

    private fun findOrCreateRemoteFile(root: DocumentFile, path: String): DocumentFile? {
        val segments = sanitizeRelative(path).split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty()) return null
        val parent = ensureRemoteDir(root, segments.dropLast(1)) ?: return null
        val name = segments.last()
        val existing = try {
            parent.findFile(name)
        } catch (_: Exception) {
            null
        }
        if (existing != null) return existing
        return try {
            parent.createFile("application/octet-stream", name)
        } catch (_: Exception) {
            null
        }
    }

    private fun writeRemoteBytes(uri: Uri, bytes: ByteArray): Boolean {
        val stream = try {
            context.contentResolver.openOutputStream(uri, "wt")
        } catch (_: Exception) {
            null
        } ?: try {
            context.contentResolver.openOutputStream(uri, "w")
        } catch (_: Exception) {
            null
        } ?: return false
        return try {
            stream.use { it.write(bytes) }
            true
        } catch (_: Exception) {
            false
        }
    }

    /** SAF listing used by sync polling. Returns null when provider is unreachable/incomplete. */
    override suspend fun listRemote(treeUri: String): List<FileMeta>? = withContext(io) {
        val root = rootDoc(treeUri) ?: return@withContext null
        try {
            val nodes = listRemoteNodesLocked(root)
            nodes.filter { !it.isDir }.map { FileMeta(it.path, it.size, it.mtime) }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun listRemoteNodes(treeUri: String): List<RemoteNode>? = withContext(io) {
        val root = rootDoc(treeUri) ?: return@withContext null
        try {
            listRemoteNodesLocked(root)
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun readRemoteBytes(treeUri: String, path: String): ByteArray? = withContext(io) {
        val root = rootDoc(treeUri) ?: return@withContext null
        val doc = findRemote(root, path) ?: return@withContext null
        try {
            context.contentResolver.openInputStream(doc.uri)?.use { it.readBytes() }
        } catch (_: Exception) {
            null
        }
    }

    /** Writes [text] to the mirror file via SAF, creating parent folders/file if needed, and updates the snapshot. */
    override suspend fun readMirrorBytes(projectId: String, path: String): ByteArray? = withContext(io) {
        try {
            val file = mirrorFile(projectId, path)
            if (file.isFile && file.exists()) file.readBytes() else null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Reads the remote file, writes it atomically into the mirror and advances
     * the base snapshot. Returns null when the remote is missing/unreachable.
     */
    override suspend fun pullRemote(projectId: String, treeUri: String, path: String): RemoteContent? = withContext(io) {
        try {
            val root = rootDoc(treeUri) ?: return@withContext null
            val doc = findRemote(root, path) ?: return@withContext null
            val bytes = context.contentResolver.openInputStream(doc.uri)?.use { it.readBytes() }
                ?: return@withContext null
            val target = mirrorFile(projectId, path)
            if (!writeAtomic(target, bytes)) return@withContext null
            val size = try {
                doc.length().takeIf { it >= 0 } ?: bytes.size.toLong()
            } catch (_: Exception) {
                bytes.size.toLong()
            }
            val mtime = try {
                doc.lastModified()
            } catch (_: Exception) {
                0L
            }
            val snapshot = loadSnapshotInternal(projectId)
            saveSnapshotInternal(
                projectId,
                snapshot.copy(
                    files = snapshot.files + (sanitizeRelative(path) to SnapshotEntry(size, mtime, sha256Hex(bytes))),
                ),
            )
            RemoteContent(bytes, size, mtime)
        } catch (_: Exception) {
            null
        }
    }

    /** Copies every mirror file under [dirPath] to the SAF tree and updates the snapshot. */
    suspend fun pushDirectory(projectId: String, treeUri: String, dirPath: String): Boolean = withContext(io) {
        try {
            val root = rootDoc(treeUri) ?: return@withContext false
            val cleaned = sanitizeRelative(dirPath)
            if (cleaned.isEmpty()) return@withContext false
            ensureRemoteDir(root, cleaned.split('/'))
            val mirrorDir = mirrorFile(projectId, cleaned)
            var allOk = true
            for (file in mirrorDir.walkTopDown().filter { it.isFile }) {
                val rel = file.relativeTo(mirrorRoot(projectId)).path.replace(File.separatorChar, '/')
                val doc = findOrCreateRemoteFile(root, rel)
                if (doc == null) {
                    allOk = false
                    continue
                }
                val bytes = file.readBytes()
                if (!writeRemoteBytes(doc.uri, bytes)) {
                    allOk = false
                    continue
                }
                val mtime = try {
                    doc.lastModified()
                } catch (_: Exception) {
                    0L
                }
                val snapshot = loadSnapshotInternal(projectId)
                saveSnapshotInternal(
                    projectId,
                    snapshot.copy(
                        files = snapshot.files + (rel to SnapshotEntry(bytes.size.toLong(), mtime, sha256Hex(bytes))),
                    ),
                )
            }
            allOk
        } catch (_: Exception) {
            false
        }
    }

    override suspend fun pushText(projectId: String, treeUri: String, path: String, text: String): Boolean = withContext(io) {
        try {
            val root = rootDoc(treeUri) ?: return@withContext false
            val doc = findOrCreateRemoteFile(root, path) ?: return@withContext false
            val bytes = text.toByteArray(Charsets.UTF_8)
            if (!writeRemoteBytes(doc.uri, bytes)) return@withContext false
            val mtime = try {
                doc.lastModified()
            } catch (_: Exception) {
                0L
            }
            val snapshot = loadSnapshotInternal(projectId)
            val entry = SnapshotEntry(size = bytes.size.toLong(), mtime = mtime, sha256 = sha256Hex(bytes))
            saveSnapshotInternal(projectId, snapshot.copy(files = snapshot.files + (sanitizeRelative(path) to entry)))
            true
        } catch (_: Exception) {
            false
        }
    }

    override suspend fun pushBytes(projectId: String, treeUri: String, path: String, bytes: ByteArray): Boolean = withContext(io) {
        try {
            val root = rootDoc(treeUri) ?: return@withContext false
            val doc = findOrCreateRemoteFile(root, path) ?: return@withContext false
            if (!writeRemoteBytes(doc.uri, bytes)) return@withContext false
            val mtime = try {
                doc.lastModified()
            } catch (_: Exception) {
                0L
            }
            val snapshot = loadSnapshotInternal(projectId)
            val entry = SnapshotEntry(size = bytes.size.toLong(), mtime = mtime, sha256 = sha256Hex(bytes))
            saveSnapshotInternal(projectId, snapshot.copy(files = snapshot.files + (sanitizeRelative(path) to entry)))
            true
        } catch (_: Exception) {
            false
        }
    }

    override suspend fun createRemoteDir(treeUri: String, path: String): Boolean = withContext(io) {
        val root = rootDoc(treeUri) ?: return@withContext false
        val segments = sanitizeRelative(path).split('/').filter { it.isNotEmpty() }
        ensureRemoteDir(root, segments) != null
    }

    override suspend fun deleteRemote(projectId: String, treeUri: String, path: String): Boolean = withContext(io) {
        val root = rootDoc(treeUri) ?: return@withContext false
        val doc = findRemote(root, path) ?: run {
            removeSnapshotEntryInternal(projectId, path)
            return@withContext true
        }
        try {
            val ok = doc.delete()
            if (ok) removeSnapshotEntryInternal(projectId, path)
            ok
        } catch (_: Exception) {
            false
        }
    }

    override suspend fun renameRemote(projectId: String, treeUri: String, oldPath: String, newName: String): Boolean = withContext(io) {
        val root = rootDoc(treeUri) ?: return@withContext false
        val doc = findRemote(root, oldPath) ?: return@withContext false
        try {
            val ok = doc.renameTo(sanitizeName(newName))
            if (ok) rebuildSnapshotInternal(projectId, treeUri)
            ok
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Creates a new project folder [projectName] inside the SAF tree [treeUri],
     * writes every template [files] entry both remotely and to the mirror, then
     * rebuilds the base snapshot. Returns null on success or an error message.
     */
    suspend fun createProjectInTree(
        projectId: String,
        treeUri: String,
        projectName: String,
        files: Map<String, String>,
    ): String? = withContext(io) {
        try {
            val root = rootDoc(treeUri) ?: return@withContext "Folder is not accessible"
            val name = sanitizeName(projectName)
            if (name.isEmpty() || name == "." || name == "..") return@withContext "Enter a project name"
            val existing = try {
                root.findFile(name)
            } catch (e: Exception) {
                return@withContext "Could not read folder: ${e.message}"
            }
            if (existing != null) return@withContext "\"$name\" already exists"
            val folder = try {
                root.createDirectory(name)
            } catch (e: Exception) {
                null
            } ?: return@withContext "Could not create folder \"$name\""
            val prefix = sanitizeName(folder.name ?: name)
            // Shallow paths first so parent directories exist before children.
            val sorted = files.entries.sortedBy { it.key.count { c -> c == '/' } }
            for ((rel, content) in sorted) {
                val fullPath = "$prefix/$rel"
                val bytes = content.toByteArray(Charsets.UTF_8)
                val doc = findOrCreateRemoteFile(root, fullPath)
                    ?: return@withContext "Could not create $rel"
                if (!writeRemoteBytes(doc.uri, bytes)) {
                    return@withContext "Could not write $rel"
                }
                val mirror = mirrorFile(projectId, fullPath)
                if (!writeAtomic(mirror, bytes)) {
                    return@withContext "Could not write local copy of $rel"
                }
            }
            rebuildSnapshotInternal(projectId, treeUri)
            null
        } catch (e: Exception) {
            e.message ?: "Could not create project"
        }
    }

    override suspend fun rebuildSnapshot(projectId: String, treeUri: String): ProjectSnapshot? = withContext(io) {
        rebuildSnapshotInternal(projectId, treeUri)
    }

    /**
     * Rebuilds the snapshot from a full remote walk. Returns null and leaves the
     * previous snapshot intact when the tree cannot be listed completely.
     */
    private fun rebuildSnapshotInternal(projectId: String, treeUri: String): ProjectSnapshot? {
        val root = rootDoc(treeUri) ?: return null
        val files = try {
            listRemoteNodesLocked(root).filter { !it.isDir }
        } catch (_: Exception) {
            return null
        }
        val snapshot = buildSnapshot(projectId, files)
        saveSnapshotInternal(projectId, snapshot)
        return snapshot
    }

    // ---- snapshot ----

    private fun buildSnapshot(projectId: String, files: List<RemoteNode>): ProjectSnapshot {
        val map = LinkedHashMap<String, SnapshotEntry>()
        for (node in files) {
            val mirror = try {
                mirrorFile(projectId, node.path)
            } catch (_: Exception) {
                null
            }
            val hash = if (mirror != null && mirror.exists() && mirror.isFile) sha256Hex(mirror.readBytes()) else ""
            map[node.path] = SnapshotEntry(node.size, node.mtime, hash)
        }
        return ProjectSnapshot(map)
    }

    fun loadSnapshotInternal(projectId: String): ProjectSnapshot {
        val file = snapshotFile(projectId)
        if (!file.exists()) return ProjectSnapshot()
        return try {
            json.decodeFromString<ProjectSnapshot>(file.readText())
        } catch (_: Exception) {
            ProjectSnapshot()
        }
    }

    fun saveSnapshotInternal(projectId: String, snapshot: ProjectSnapshot) {
        try {
            val file = snapshotFile(projectId)
            file.parentFile?.mkdirs()
            writeAtomic(file, json.encodeToString(snapshot).toByteArray(Charsets.UTF_8))
        } catch (_: Exception) {
            // Snapshot is an optimization for change detection; failing to persist is non-fatal.
        }
    }

    override suspend fun loadSnapshot(projectId: String): ProjectSnapshot = withContext(io) { loadSnapshotInternal(projectId) }

    override suspend fun saveSnapshot(projectId: String, snapshot: ProjectSnapshot) = withContext(io) {
        saveSnapshotInternal(projectId, snapshot)
    }

    suspend fun updateSnapshotEntry(projectId: String, path: String, entry: SnapshotEntry) = withContext(io) {
        val snapshot = loadSnapshotInternal(projectId)
        saveSnapshotInternal(projectId, snapshot.copy(files = snapshot.files + (sanitizeRelative(path) to entry)))
    }

    suspend fun removeSnapshotEntry(projectId: String, path: String) = withContext(io) {
        removeSnapshotEntryInternal(projectId, path)
    }

    private fun removeSnapshotEntryInternal(projectId: String, path: String) {
        val snapshot = loadSnapshotInternal(projectId)
        val key = sanitizeRelative(path)
        if (key in snapshot.files) {
            saveSnapshotInternal(projectId, snapshot.copy(files = snapshot.files - key))
        }
    }

    // ---- helpers ----

    private fun isProbablyBinary(bytes: ByteArray): Boolean {
        val limit = minOf(bytes.size, 8192)
        for (i in 0 until limit) {
            if (bytes[i] == 0.toByte()) return true
        }
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
            false
        } catch (_: CharacterCodingException) {
            true
        }
    }

    companion object {
        const val MAX_EDITABLE_BYTES: Long = 5L * 1024 * 1024
        const val MAX_WALK_DEPTH: Int = 40

        fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            val sb = StringBuilder(digest.size * 2)
            for (b in digest) sb.append("%02x".format(b))
            return sb.toString()
        }

        /** Decodes remote bytes as text, or null when the content looks binary. */
        fun decodeTextOrNull(bytes: ByteArray): String? {
            val limit = minOf(bytes.size, 8192)
            for (i in 0 until limit) if (bytes[i] == 0.toByte()) return null
            return bytes.toString(Charsets.UTF_8)
        }
    }
}
