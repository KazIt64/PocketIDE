package com.pocketcode.app.data.runtimes

import android.content.Context
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Metadata stored next to the extracted rootfs after a verified install. */
@Serializable
data class LinuxRuntimeMetadata(
    val imageId: String = RootfsCatalog.alpine.id,
    val distro: String = RootfsCatalog.alpine.distro,
    val version: String = RootfsCatalog.alpine.version,
    val release: String = RootfsCatalog.alpine.release,
    val arch: String = "",
    val sha256: String = "",
    val installedAt: Long = 0L,
)

/**
 * On-disk layout and proot invocation shared by the app process (installer)
 * and the `:engine_linux` host process. Kept deliberately small so the engine
 * process does not need to construct [LinuxEnvManager].
 */
object LinuxInstallation {
    const val RUNTIMES_DIR = "runtimes"
    const val ALPINE_DIR = "alpine"
    const val ROOTFS_DIR = "rootfs"
    const val METADATA_FILE = "runtime.json"
    const val ARCHIVE_FILE = "alpine-minirootfs.tar.gz"
    const val DOWNLOAD_PART_FILE = "alpine-minirootfs.tar.gz.part"
    const val STAGING_DIR = "rootfs.staging"
    const val OLD_DIR = "rootfs.old"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun runtimeRoot(context: Context): File =
        File(context.noBackupFilesDir, "$RUNTIMES_DIR/$ALPINE_DIR")

    fun rootfsDir(context: Context): File = File(runtimeRoot(context), ROOTFS_DIR)

    fun metadataFile(context: Context): File = File(runtimeRoot(context), METADATA_FILE)

    fun archiveFile(context: Context): File = File(runtimeRoot(context), ARCHIVE_FILE)

    fun partialFile(context: Context): File = File(runtimeRoot(context), DOWNLOAD_PART_FILE)

    fun stagingDir(context: Context): File = File(runtimeRoot(context), STAGING_DIR)

    fun oldRootfsDir(context: Context): File = File(runtimeRoot(context), OLD_DIR)

    fun nativeLibDir(context: Context): String = context.applicationInfo.nativeLibraryDir

    fun prootBinary(context: Context): File = File(nativeLibDir(context), "libproot.so")

    fun prootLoader(context: Context): File = File(nativeLibDir(context), "libproot_loader.so")

    /** LD_PRELOAD helper for apk: Android 15 denies hard links to untrusted apps. */
    fun apkCompatLib(context: Context): File = File(nativeLibDir(context), "libpocket_apk_compat.so")

    fun prootTmpDir(context: Context): File = File(context.filesDir, "proot-tmp")

    fun arch(context: Context): String? = RootfsCatalog.archForAbis(android.os.Build.SUPPORTED_ABIS.toList())

    fun isSupported(context: Context): Boolean =
        arch(context) != null && prootBinary(context).isFile && prootLoader(context).isFile

    fun loadMetadata(file: File): LinuxRuntimeMetadata? = runCatching {
        json.decodeFromString<LinuxRuntimeMetadata>(file.readText())
    }.getOrNull()

    fun loadMetadata(context: Context): LinuxRuntimeMetadata? = loadMetadata(metadataFile(context))

    fun saveMetadata(context: Context, metadata: LinuxRuntimeMetadata) {
        val root = runtimeRoot(context).apply { mkdirs() }
        val tmp = File(root, "$METADATA_FILE.tmp")
        tmp.writeText(json.encodeToString(metadata))
        val target = metadataFile(context)
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            target.writeText(tmp.readText())
            tmp.delete()
        }
    }

    /** True when the pinned Alpine rootfs for this device architecture is installed and intact enough to launch. */
    fun isInstalled(context: Context): Boolean {
        val arch = arch(context) ?: return false
        if (!prootBinary(context).isFile || !prootLoader(context).isFile) return false
        val image = RootfsCatalog.primary
        val expectedSha = image.sha256For(arch) ?: return false
        val metadata = loadMetadata(context) ?: return false
        if (metadata.imageId != image.id || metadata.arch != arch) return false
        if (!metadata.sha256.equals(expectedSha, ignoreCase = true)) return false
        val rootfs = rootfsDir(context)
        if (!rootfs.isDirectory) return false
        return isGuestFile(rootfs, "bin/busybox") && isGuestFile(rootfs, "bin/sh")
    }

    /**
     * Checks whether [guestPath] resolves to a regular file inside [rootfsDir],
     * resolving symlinks manually because absolute guest links such as
     * `/bin/sh -> /bin/busybox` point at the host root for plain java.io.File.
     */
    fun isGuestFile(rootfsDir: File, guestPath: String): Boolean {
        val exists = resolveGuestNode(
            guestPath = guestPath,
            kindOf = { rel ->
                val stat = runCatching { android.system.Os.lstat(File(rootfsDir, rel).path) }
                    .getOrNull() ?: return@resolveGuestNode null
                val mode = stat.st_mode
                when {
                    android.system.OsConstants.S_ISLNK(mode) -> GuestNode.SYMLINK
                    android.system.OsConstants.S_ISDIR(mode) -> GuestNode.DIRECTORY
                    android.system.OsConstants.S_ISREG(mode) -> GuestNode.FILE
                    else -> GuestNode.OTHER
                }
            },
            readLink = { rel ->
                runCatching { android.system.Os.readlink(File(rootfsDir, rel).path) }.getOrNull()
            },
        )
        return exists == GuestNode.FILE
    }

    internal enum class GuestNode { FILE, DIRECTORY, SYMLINK, OTHER }

    /**
     * Resolves [guestPath] (relative to the rootfs root) component by component,
     * resolving even absolute symlink targets inside the rootfs. Returns the final
     * node or null when missing, escaping the rootfs, or looping.
     */
    internal fun resolveGuestNode(
        guestPath: String,
        kindOf: (String) -> GuestNode?,
        readLink: (String) -> String?,
    ): GuestNode? {
        if (guestPath.isEmpty() || guestPath.startsWith("/") || guestPath.contains('\u0000')) return null
        val pending = ArrayDeque<String>()
        fun pushFront(parts: List<String>) {
            for (i in parts.indices.reversed()) pending.addFirst(parts[i])
        }
        pushFront(guestPath.split('/'))
        val current = ArrayList<String>()
        var links = 0
        while (pending.isNotEmpty()) {
            val part = pending.removeFirst()
            when (part) {
                "", "." -> continue
                ".." -> {
                    if (current.isEmpty()) return null
                    current.removeAt(current.lastIndex)
                    continue
                }
            }
            current.add(part)
            val rel = current.joinToString("/")
            when (kindOf(rel)) {
                GuestNode.SYMLINK -> {
                    current.removeAt(current.lastIndex)
                    if (++links > 40) return null
                    val target = readLink(rel)
                    if (target.isNullOrEmpty() || target.contains('\u0000')) return null
                    if (target.startsWith("/")) current.clear()
                    pushFront(target.split('/'))
                }
                GuestNode.DIRECTORY -> {
                    if (pending.isEmpty()) return null
                }
                GuestNode.FILE -> return if (pending.isEmpty()) GuestNode.FILE else null
                GuestNode.OTHER, null -> return null
            }
        }
        return null
    }

    /**
     * Builds the proot command line: `proot -r rootfs -0 -w workDir -b ... /bin/sh -c ...`.
     * Callers pass guest arguments (typically `/bin/sh -c <command>`).
     */
    fun prootCommand(
        context: Context,
        rootfs: File,
        guestArgs: List<String>,
        binds: List<Pair<String, String>> = emptyList(),
        workDir: String = "/",
        bindProc: Boolean = true,
    ): List<String> {
        val args = ArrayList<String>()
        args += prootBinary(context).absolutePath
        args += "-r"
        args += rootfs.absolutePath
        args += "-0"
        args += "-w"
        args += workDir
        for ((host, guest) in binds) {
            args += "-b"
            args += if (host == guest) host else "$host:$guest"
        }
        args += "-b"
        args += "/dev"
        if (bindProc) {
            args += "-b"
            args += "/proc"
        }
        args += "-b"
        args += "/sys"
        args += guestArgs
        return args
    }

    fun applyProotEnvironment(pb: ProcessBuilder, context: Context) {
        val env = pb.environment()
        val nativeDir = nativeLibDir(context)
        env["LD_LIBRARY_PATH"] = nativeDir
        env["PROOT_LOADER"] = prootLoader(context).absolutePath
        env["PROOT_TMP_DIR"] = prootTmpDir(context).apply { mkdirs() }.absolutePath
        env["PATH"] = "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
        env["HOME"] = "/root"
        env["TERM"] = "dumb"
        env["TMPDIR"] = "/tmp"
        env["LANG"] = "C.UTF-8"
    }

    fun deleteTreeNoFollow(file: File) {
        val stat = runCatching { android.system.Os.lstat(file.absolutePath) }.getOrNull()
        if (stat != null && android.system.OsConstants.S_ISDIR(stat.st_mode)) {
            file.listFiles()?.forEach { deleteTreeNoFollow(it) }
            file.delete()
        } else {
            file.delete()
        }
    }
}
