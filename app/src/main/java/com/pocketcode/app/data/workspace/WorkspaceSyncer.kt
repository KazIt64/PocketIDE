package com.pocketcode.app.data.workspace

import com.pocketcode.app.data.projects.FileMeta
import com.pocketcode.app.data.projects.ProjectRepository
import com.pocketcode.app.data.projects.SnapshotEntry
import com.pocketcode.app.data.projects.WorkspaceStore
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Coordinates the app-private mirror with the SAF tree for the open project
 * (docs/NATIVE_MIGRATION.md §3.6).
 *
 * - Editor writes call [saveMirror] then [enqueuePush]; pushes for the same
 *   path are coalesced so only the latest mirror content is written remotely.
 * - [poll] compares remote listings against the base snapshot and returns
 *   deltas already classified through [ConflictResolver].
 * - [pullRemote] overwrites the mirror with the remote copy and advances the
 *   base snapshot.
 */
class WorkspaceSyncer(
    private val repo: WorkspaceStore,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    data class ProjectRef(val id: String, val uri: String, val name: String)

    data class RemoteRead(val bytes: ByteArray, val size: Long, val mtime: Long)

    data class RemoteDelta(
        val path: String,
        val remote: RemoteState,
        val local: LocalState,
        val decision: ConflictDecision,
        val meta: FileMeta? = null,
    )

    sealed interface PollOutcome {
        data object NoProject : PollOutcome
        data object Unreachable : PollOutcome
        data class Ok(val deltas: List<RemoteDelta>) : PollOutcome
    }

    sealed interface Event {
        data class PushFinished(val path: String, val success: Boolean, val message: String? = null) : Event
    }

    private val _events = MutableSharedFlow<Event>(extraBufferCapacity = 64)
    val events: SharedFlow<Event> = _events.asSharedFlow()

    @Volatile
    var project: ProjectRef? = null
        private set

    private val pushMutexes = ConcurrentHashMap<String, Mutex>()
    private val pushGeneration = ConcurrentHashMap<String, AtomicLong>()
    private val pendingPush = ConcurrentHashMap.newKeySet<String>()
    private val pushFailures = ConcurrentHashMap<String, String>()
    private val pushJobs = ConcurrentHashMap<String, Job>()
    private val generationCounter = AtomicLong(0)

    /**
     * Serializes every remote listing/write and base-snapshot update. A poll
     * must never observe a half-applied push (or vice versa), otherwise the
     * app's own autosave looks like an external edit.
     */
    private val syncMutex = Mutex()

    fun attach(ref: ProjectRef) {
        project = ref
        pushMutexes.clear()
        pushGeneration.clear()
        pendingPush.clear()
        pushFailures.clear()
    }

    fun detach() {
        project = null
        pendingPush.clear()
        pushFailures.clear()
    }

    fun pendingPushCount(): Int = pendingPush.size

    fun pendingPaths(): Set<String> = pendingPush.toSet()

    fun lastFailure(path: String): String? = pushFailures[path]

    /** Step 1 of a save: atomic write into the app-private mirror. */
    suspend fun saveMirror(path: String, text: String): Boolean {
        val p = project ?: return false
        return repo.writeLocalText(p.id, path, text)
    }

    /**
     * Step 3 of a save: enqueue a SAF write of the latest mirror bytes for
     * [path]. A newer request supersedes older queued work; at most one write
     * per path runs at a time.
     */
    fun enqueuePush(scope: CoroutineScope, path: String) {
        val p = project ?: return
        val key = repo.sanitizeRelative(path)
        if (key.isEmpty()) return
        pendingPush.add(key)
        val generation = generationCounter.incrementAndGet()
        val counter = pushGeneration.computeIfAbsent(key) { AtomicLong(0) }
        counter.set(generation)
        val mutex = pushMutexes.computeIfAbsent(key) { Mutex() }
        fun isCurrent(): Boolean = project?.id == p.id && pushGeneration[key]?.get() == generation
        var job: Job? = null
        job = scope.launch(io, start = CoroutineStart.LAZY) {
            try {
                mutex.withLock {
                    performPush(p, key) { isCurrent() }
                }
            } finally {
                val self = job
                if (self != null) pushJobs.remove(key, self)
            }
        }
        pushJobs[key] = job
        job.start()
    }

    private suspend fun performPush(p: ProjectRef, key: String, isCurrent: () -> Boolean) {
        syncMutex.withLock {
            if (!isCurrent()) return@withLock
            val bytes = repo.readMirrorBytes(p.id, key)
            if (bytes == null) {
                if (isCurrent()) {
                    pendingPush.remove(key)
                    _events.tryEmit(Event.PushFinished(key, success = true))
                }
                return@withLock
            }
            val ok = repo.pushBytes(p.id, p.uri, key, bytes)
            if (!isCurrent()) return@withLock
            if (ok) {
                pendingPush.remove(key)
                pushFailures.remove(key)
                _events.tryEmit(Event.PushFinished(key, success = true))
            } else {
                val message = "Could not save $key to the folder"
                pushFailures[key] = message
                // Keep the path pending so the banner's Retry can retry it.
                _events.tryEmit(Event.PushFinished(key, success = false, message = message))
            }
        }
    }

    /**
     * Waits for active pushes to settle (bounded by [timeoutMs]) so a project
     * switch or close does not detach while queued SAF writes are still using
     * the previous project reference.
     */
    suspend fun awaitPending(timeoutMs: Long = 5000) {
        withTimeoutOrNull(timeoutMs) {
            while (true) {
                val jobs = pushJobs.values.toList()
                if (jobs.isEmpty()) break
                jobs.forEach { it.join() }
            }
        }
    }

    /** Retry any failed pushes. */
    fun retryFailed(scope: CoroutineScope) {
        for (path in pushFailures.keys.toList()) enqueuePush(scope, path)
    }

    /** Pull remote content into the mirror and advance the snapshot. */
    suspend fun pullRemote(path: String): RemoteRead? {
        val p = project ?: return null
        val content = syncMutex.withLock { repo.pullRemote(p.id, p.uri, path) } ?: return null
        return RemoteRead(content.bytes, content.size, content.mtime)
    }

    /** Create a remote directory under the sync lock. */
    suspend fun createRemoteDir(path: String): Boolean {
        val p = project ?: return false
        return syncMutex.withLock { repo.createRemoteDir(p.uri, path) }
    }

    /** Push text (for example a new empty file) under the sync lock. */
    suspend fun pushText(path: String, text: String): Boolean {
        val p = project ?: return false
        return syncMutex.withLock { repo.pushText(p.id, p.uri, path, text) }
    }

    /** Delete a remote file/directory under the sync lock. */
    suspend fun deleteRemote(path: String): Boolean {
        val p = project ?: return false
        return syncMutex.withLock { repo.deleteRemote(p.id, p.uri, path) }
    }

    /** Rename a remote entry under the sync lock. */
    suspend fun renameRemote(oldPath: String, newName: String): Boolean {
        val p = project ?: return false
        return syncMutex.withLock { repo.renameRemote(p.id, p.uri, oldPath, newName) }
    }

    suspend fun poll(localStates: Map<String, LocalState>): PollOutcome {
        val p = project ?: return PollOutcome.NoProject
        return syncMutex.withLock {
            val remote = repo.listRemote(p.uri) ?: return@withLock PollOutcome.Unreachable
            val snapshot = repo.loadSnapshot(p.id)
            val result = compare(
                snapshot = snapshot.files,
                remote = remote,
                localStates = localStates,
                hashReader = { path -> repo.readRemoteBytes(p.uri, path)?.let { ProjectRepository.sha256Hex(it) } },
                localHashReader = { path -> repo.readMirrorBytes(p.id, path)?.let { ProjectRepository.sha256Hex(it) } },
            )
            if (result.snapshotUpdates.isNotEmpty()) {
                repo.saveSnapshot(p.id, snapshot.copy(files = snapshot.files + result.snapshotUpdates))
            }
            PollOutcome.Ok(result.deltas)
        }
    }

    /** Check a single path's remote state against the snapshot (delete/rename checks). */
    suspend fun checkRemote(path: String, local: LocalState): RemoteDelta {
        val p = project ?: return RemoteDelta(path, RemoteState.UNCHANGED, local, ConflictDecision.Nothing)
        val key = repo.sanitizeRelative(path)
        return syncMutex.withLock {
            val remote = repo.listRemote(p.uri)
                ?: return@withLock RemoteDelta(key, RemoteState.UNREACHABLE, local, ConflictDecision.ProviderError)
            val snapshot = repo.loadSnapshot(p.id)
            val result = compare(
                snapshot = snapshot.files,
                remote = remote,
                localStates = mapOf(key to local),
                hashReader = { path -> repo.readRemoteBytes(p.uri, path)?.let { ProjectRepository.sha256Hex(it) } },
                localHashReader = { path -> repo.readMirrorBytes(p.id, path)?.let { ProjectRepository.sha256Hex(it) } },
            )
            if (result.snapshotUpdates.isNotEmpty()) {
                repo.saveSnapshot(p.id, snapshot.copy(files = snapshot.files + result.snapshotUpdates))
            }
            val delta = result.deltas.firstOrNull { it.path == key }
            if (delta != null) return@withLock delta

            // Not reported as changed; classify explicitly so callers always get a state.
            val settled = snapshot.files + result.snapshotUpdates
            val base = settled[key]
            val meta = remote.firstOrNull { it.path == key }
            val state = when {
                meta != null -> RemoteState.UNCHANGED
                base != null -> RemoteState.DELETED
                else -> RemoteState.UNCHANGED
            }
            RemoteDelta(key, state, local, ConflictResolver.decide(local, state), meta)
        }
    }

    private data class CompareResult(
        val deltas: List<RemoteDelta>,
        val snapshotUpdates: Map<String, SnapshotEntry>,
    )

    private suspend fun compare(
        snapshot: Map<String, SnapshotEntry>,
        remote: List<FileMeta>,
        localStates: Map<String, LocalState>,
        hashReader: suspend (String) -> String?,
        localHashReader: suspend (String) -> String?,
    ): CompareResult {
        val remoteMap = remote.associateBy { it.path }
        val paths = (snapshot.keys + remoteMap.keys).sorted()
        val deltas = ArrayList<RemoteDelta>()
        val updates = HashMap<String, SnapshotEntry>()
        for (path in paths) {
            val base = snapshot[path]
            val meta = remoteMap[path]
            val local = localStates[path] ?: LocalState.CLEAN
            var state = classify(base, meta, hashReader)
            if (state == RemoteState.MODIFIED && meta != null && local != LocalState.CLEAN) {
                // The app writes the mirror before its SAF push lands. If the
                // remote bytes already equal the local copy this is our own
                // autosave, not an external edit: adopt it as the new base.
                val remoteHash = hashReader(path)
                val localHash = localHashReader(path)
                if (remoteHash != null && localHash != null && remoteHash == localHash) {
                    state = RemoteState.UNCHANGED
                    updates[path] = SnapshotEntry(meta.size, meta.mtime, remoteHash)
                }
            } else if (state == RemoteState.UNCHANGED && base != null && meta != null &&
                (base.size != meta.size || base.mtime != meta.mtime)
            ) {
                // Metadata-only drift (provider mtime rounding/lag): record the
                // new listing so the same file is not re-hashed on every poll.
                updates[path] = base.copy(size = meta.size, mtime = meta.mtime)
            }
            if (state == RemoteState.UNCHANGED) continue
            deltas.add(RemoteDelta(path, state, local, ConflictResolver.decide(local, state), meta))
        }
        return CompareResult(deltas, updates)
    }

    private suspend fun classify(
        base: SnapshotEntry?,
        meta: FileMeta?,
        hashReader: suspend (String) -> String?,
    ): RemoteState {
        if (meta == null) return if (base != null) RemoteState.DELETED else RemoteState.UNCHANGED
        if (base == null) return RemoteState.MODIFIED
        if (meta.size != base.size) return RemoteState.MODIFIED
        if (meta.mtime != base.mtime || meta.mtime == 0L) {
            // mtime changed or unavailable: compare content hash before declaring a change.
            val hash = hashReader(meta.path)
            return if (hash != null && hash == base.sha256) RemoteState.UNCHANGED else RemoteState.MODIFIED
        }
        return RemoteState.UNCHANGED
    }

    /**
     * Returns true when any remote file under [prefix] differs from the base
     * snapshot (or was added/deleted). Null means the provider is unreachable.
     * File-level conflict prompts use [poll]/[checkRemote]; this helper guards
     * whole-folder rename/delete in Phase 1.
     */
    suspend fun hasRemoteChangesUnder(prefix: String): Boolean? {
        val p = project ?: return false
        return syncMutex.withLock {
            val remote = repo.listRemote(p.uri) ?: return@withLock null
            val snapshot = repo.loadSnapshot(p.id)
            val clean = repo.sanitizeRelative(prefix)
            fun matches(path: String) = path == clean || path.startsWith("$clean/")
            val remoteMap = remote.associateBy { it.path }
            for (r in remote) {
                if (!matches(r.path)) continue
                val base = snapshot.files[r.path] ?: return@withLock true
                if (base.size != r.size) return@withLock true
                if (r.mtime != base.mtime || r.mtime == 0L) {
                    val hash = repo.readRemoteBytes(p.uri, r.path)?.let { ProjectRepository.sha256Hex(it) }
                    if (hash != base.sha256) return@withLock true
                }
            }
            for (path in snapshot.files.keys) {
                if (matches(path) && path !in remoteMap) return@withLock true
            }
            false
        }
    }

    /** Drops snapshot entries for files that no longer exist (used after directory deletes). */
    suspend fun forgetSnapshotPaths(paths: Collection<String>) {
        val p = project ?: return
        syncMutex.withLock {
            val snapshot = repo.loadSnapshot(p.id)
            val prefixes = paths.map { repo.sanitizeRelative(it) }
            val kept = snapshot.files.filterKeys { key ->
                prefixes.none { prefix -> key == prefix || key.startsWith("$prefix/") }
            }
            repo.saveSnapshot(p.id, snapshot.copy(files = kept))
        }
    }

    /** Rebuilds the snapshot from the remote tree after directory operations. */
    suspend fun rebuildSnapshot() {
        val p = project ?: return
        syncMutex.withLock { repo.rebuildSnapshot(p.id, p.uri) }
    }

    /** Writes mirror content to a new path and enqueues a push (used by conflict copies). */
    suspend fun copyToNewFile(oldPath: String, newPath: String, text: String, scope: CoroutineScope): Boolean {
        val p = project ?: return false
        if (!repo.writeLocalText(p.id, newPath, text)) return false
        enqueuePush(scope, newPath)
        return true
    }

    /**
     * Writes imported bytes into the mirror and queues the SAF push.
     * Used by multi-file and ZIP imports so all mutations still go through the syncer.
     */
    suspend fun writeNewFile(path: String, bytes: ByteArray, scope: CoroutineScope): Boolean {
        val p = project ?: return false
        val key = repo.sanitizeRelative(path)
        if (key.isEmpty()) return false
        if (!repo.writeLocalBytes(p.id, key, bytes)) return false
        enqueuePush(scope, key)
        return true
    }

    /**
     * Recursively copies a mirror file or folder to [destinationPath] and queues
     * pushes for every copied file. Returns the number of files written, or -1
     * when the source is missing or the destination already exists.
     */
    suspend fun copyTree(sourcePath: String, destinationPath: String, scope: CoroutineScope): Int {
        val p = project ?: return -1
        val sourceKey = repo.sanitizeRelative(sourcePath)
        val destinationKey = repo.sanitizeRelative(destinationPath)
        if (sourceKey.isEmpty() || destinationKey.isEmpty()) return -1
        return withContext(io) {
            val source = try {
                repo.mirrorFile(p.id, sourceKey)
            } catch (_: Exception) {
                return@withContext -1
            }
            if (!source.exists()) return@withContext -1
            val destination = try {
                repo.mirrorFile(p.id, destinationKey)
            } catch (_: Exception) {
                return@withContext -1
            }
            if (destination.exists()) return@withContext -1

            if (source.isFile) {
                val bytes = try {
                    source.readBytes()
                } catch (_: Exception) {
                    return@withContext -1
                }
                if (!repo.writeLocalBytes(p.id, destinationKey, bytes)) return@withContext -1
                enqueuePush(scope, destinationKey)
                return@withContext 1
            }

            var copied = 0
            repo.createLocalDir(p.id, destinationKey)
            val rootPath = source.toPath()
            source.walkTopDown().forEach { file ->
                val relative = rootPath.relativize(file.toPath()).toString().replace(File.separatorChar, '/')
                if (relative.isEmpty()) return@forEach
                val target = FileOpsPlanner.joinPath(destinationKey, relative)
                if (file.isDirectory) {
                    repo.createLocalDir(p.id, target)
                    // Preserve empty folders in the SAF tree as well; files push their own parents.
                    if (file.listFiles()?.isEmpty() == true) {
                        syncMutex.withLock { repo.createRemoteDir(p.uri, target) }
                    }
                    return@forEach
                }
                if (!file.isFile) return@forEach
                val bytes = try {
                    file.readBytes()
                } catch (_: Exception) {
                    return@forEach
                }
                if (repo.writeLocalBytes(p.id, target, bytes)) {
                    enqueuePush(scope, target)
                    copied++
                }
            }
            copied
        }
    }
}
