package com.pocketcode.app.data.runtimes

import android.content.Context
import android.os.StatFs
import com.pocketcode.app.BuildConfig
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class RuntimePhase {
    IDLE,
    CHECKING,
    DOWNLOADING,
    VERIFYING,
    EXTRACTING,
    INSTALLING_TOOLCHAIN,
    REMOVING_TOOLCHAIN,
    REMOVING,
}

data class LinuxToolchainUiState(
    val toolchain: LinuxToolchain,
    val installed: Boolean,
    val installing: Boolean = false,
)

data class LinuxRuntimeUiState(
    val supported: Boolean = false,
    val arch: String? = null,
    val installed: Boolean = false,
    val installedVersion: String? = null,
    val installedAt: Long? = null,
    val phase: RuntimePhase = RuntimePhase.IDLE,
    val progressBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val resumable: Boolean = false,
    val hasArchive: Boolean = false,
    val message: String? = null,
    val error: String? = null,
    val busy: Boolean = false,
    val cancelable: Boolean = false,
    val sizeBytes: Long = 0L,
    val installingToolchainId: String? = null,
    val toolchains: List<LinuxToolchainUiState> = emptyList(),
    val imageName: String = "${RootfsCatalog.primary.distro} ${RootfsCatalog.primary.version}",
    val imageSize: Long = 0L,
) {
    val progressFraction: Float?
        get() = if (totalBytes > 0L) (progressBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else null
}

/**
 * Downloads, verifies, extracts and manages the pinned Alpine minirootfs in
 * `noBackupFilesDir/runtimes/alpine/`. Runs proot for `apk` toolchain
 * operations and exposes a single [StateFlow] for the Runtimes UI.
 */
class LinuxEnvManager(context: Context) {
    private val appContext = context.applicationContext

    private companion object {
        const val APK_COMPAT_GUEST_PATH = "/usr/lib/libpocket_apk_compat.so"
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(snapshot())
    val state: StateFlow<LinuxRuntimeUiState> = _state.asStateFlow()

    @Volatile
    private var activeJob: Job? = null

    @Volatile
    private var cancelRequested = false

    @Volatile
    private var activeConnection: HttpURLConnection? = null

    init {
        refreshSizeAsync()
    }

    private fun snapshot(prev: LinuxRuntimeUiState? = null): LinuxRuntimeUiState {
        val arch = LinuxInstallation.arch(appContext)
        val supported = LinuxInstallation.isSupported(appContext)
        val image = RootfsCatalog.primary
        val installed = LinuxInstallation.isInstalled(appContext)
        val meta = if (installed) LinuxInstallation.loadMetadata(appContext) else null
        val rootfs = LinuxInstallation.rootfsDir(appContext)
        val toolchains = LinuxToolchains.all.map { tc ->
            LinuxToolchainUiState(toolchain = tc, installed = installed && tc.isInstalledIn(rootfs))
        }
        val expected = arch?.let { image.sizeFor(it) } ?: 0L
        val partLen = LinuxInstallation.partialFile(appContext).let { if (it.isFile) it.length() else 0L }
        val archiveLen = LinuxInstallation.archiveFile(appContext).let { if (it.isFile) it.length() else 0L }
        return LinuxRuntimeUiState(
            supported = supported,
            arch = arch,
            installed = installed,
            installedVersion = meta?.version,
            installedAt = meta?.installedAt,
            phase = RuntimePhase.IDLE,
            progressBytes = prev?.progressBytes ?: 0L,
            totalBytes = expected,
            resumable = partLen > 0L && (expected <= 0L || partLen < expected),
            hasArchive = archiveLen > 0L,
            message = null,
            error = null,
            busy = false,
            cancelable = false,
            sizeBytes = prev?.sizeBytes ?: 0L,
            installingToolchainId = null,
            toolchains = toolchains,
            imageName = "${image.distro} ${image.version}",
            imageSize = expected,
        )
    }

    fun refresh() {
        val cur = _state.value
        if (cur.busy) {
            refreshSizeAsync()
            return
        }
        _state.value = snapshot(cur).copy(message = cur.message, error = cur.error)
        refreshSizeAsync()
    }

    fun installOrUpdate() {
        if (!LinuxInstallation.isSupported(appContext)) {
            setError("The Linux runtime isn't supported on this device (requires arm64-v8a or x86_64).")
            return
        }
        if (activeJob?.isActive == true) return
        launchOperation {
            val image = RootfsCatalog.primary
            if (LinuxInstallation.isInstalled(appContext) &&
                LinuxInstallation.loadMetadata(appContext)?.version == image.version
            ) {
                _state.value = snapshot().copy(message = "${image.distro} ${image.version} is already installed.")
                refreshSizeAsync()
                return@launchOperation
            }
            performInstall(repair = false)
        }
    }

    fun repairRuntime() {
        if (!LinuxInstallation.isSupported(appContext)) {
            setError("The Linux runtime isn't supported on this device (requires arm64-v8a or x86_64).")
            return
        }
        if (activeJob?.isActive == true) return
        launchOperation {
            performInstall(repair = true)
        }
    }

    fun cancelDownload() {
        if (!_state.value.cancelable) return
        cancelRequested = true
        activeJob?.cancel()
        runCatching { activeConnection?.disconnect() }
    }

    fun removeRuntime() {
        if (activeJob?.isActive == true) return
        launchOperation {
            setPhase(RuntimePhase.REMOVING, "Removing ${RootfsCatalog.primary.distro}…")
            val root = LinuxInstallation.runtimeRoot(appContext)
            if (root.exists()) LinuxInstallation.deleteTreeNoFollow(root)
            _state.value = snapshot().copy(message = "Linux runtime removed.", sizeBytes = 0L)
        }
    }

    fun installToolchain(toolchainId: String) {
        val toolchain = LinuxToolchains.byId(toolchainId) ?: return
        if (!toolchain.installable || toolchain.packages.isEmpty()) {
            _state.update {
                snapshot(it).copy(error = toolchain.installHint ?: "This toolchain can't be installed automatically.")
            }
            return
        }
        if (!LinuxInstallation.isInstalled(appContext)) {
            _state.update { snapshot(it).copy(error = "Install the Alpine runtime before adding toolchains.") }
            return
        }
        if (activeJob?.isActive == true) return
        if (toolchain.isInstalledIn(LinuxInstallation.rootfsDir(appContext))) {
            _state.value = snapshot().copy(message = "${toolchain.name} is already installed.")
            return
        }
        launchOperation {
            setPhase(
                RuntimePhase.INSTALLING_TOOLCHAIN,
                "Installing ${toolchain.name} (${toolchain.packages.joinToString(" ")})…",
                installingToolchainId = toolchain.id,
            )
            val free = availableBytes(LinuxInstallation.runtimeRoot(appContext).apply { mkdirs() })
            if (free < toolchain.requiredFreeBytes) {
                throw LinuxEnvException(
                    "Not enough free space to install ${toolchain.name}: need about " +
                        "${RootfsCatalog.formatBytes(toolchain.requiredFreeBytes)}, " +
                        "${RootfsCatalog.formatBytes(free)} available.",
                )
            }
            val result = runApkCommand("apk add --no-cache " + toolchain.packages.joinToString(" "))
            if (result.exitCode != 0) {
                throw LinuxEnvException("Could not install ${toolchain.name}: ${result.summary()}")
            }
            if (!toolchain.isInstalledIn(LinuxInstallation.rootfsDir(appContext))) {
                throw LinuxEnvException("${toolchain.name} packages were installed but its executables weren't found.")
            }
            _state.value = snapshot().copy(message = "${toolchain.name} installed.")
            refreshSizeAsync()
        }
    }

    fun uninstallToolchain(toolchainId: String) {
        val toolchain = LinuxToolchains.byId(toolchainId) ?: return
        if (!toolchain.installable || toolchain.packages.isEmpty()) return
        if (!LinuxInstallation.isInstalled(appContext)) {
            _state.update { snapshot(it).copy(error = "The Linux runtime isn't installed.") }
            return
        }
        if (activeJob?.isActive == true) return
        if (!toolchain.isInstalledIn(LinuxInstallation.rootfsDir(appContext))) {
            _state.value = snapshot().copy(message = "${toolchain.name} isn't installed.")
            return
        }
        launchOperation {
            setPhase(
                RuntimePhase.REMOVING_TOOLCHAIN,
                "Removing ${toolchain.name}…",
                installingToolchainId = toolchain.id,
            )
            val result = runApkCommand("apk del " + toolchain.packages.joinToString(" "))
            if (result.exitCode != 0) {
                throw LinuxEnvException("Could not remove ${toolchain.name}: ${result.summary()}")
            }
            _state.value = snapshot().copy(message = "${toolchain.name} removed.")
            refreshSizeAsync()
        }
    }

    private fun launchOperation(block: suspend () -> Unit) {
        if (activeJob?.isActive == true) return
        cancelRequested = false
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                block()
            } catch (_: CancellationException) {
                handleCancelled()
            } catch (e: Exception) {
                if (cancelRequested) handleCancelled() else handleFailure(e)
            } finally {
                activeConnection = null
                cancelRequested = false
                activeJob = null
            }
        }
        activeJob = job
        job.start()
    }

    private suspend fun performInstall(repair: Boolean) {
        val arch = LinuxInstallation.arch(appContext)
            ?: throw LinuxEnvException("Unsupported device architecture for the Linux runtime.")
        val image = RootfsCatalog.primary
        val url = image.archiveUrlFor(arch) ?: throw LinuxEnvException("No rootfs image is available for $arch.")
        val expectedSize = image.sizeFor(arch) ?: throw LinuxEnvException("Missing rootfs size for $arch.")
        val expectedSha = image.sha256For(arch) ?: throw LinuxEnvException("Missing rootfs checksum for $arch.")
        val runtimeRoot = LinuxInstallation.runtimeRoot(appContext).apply { mkdirs() }

        setPhase(RuntimePhase.CHECKING, "Checking free space…")
        val archive = LinuxInstallation.archiveFile(appContext)
        val archiveValid = archive.isFile && archive.length() == expectedSize &&
            sha256(archive).equals(expectedSha, ignoreCase = true)
        val part = LinuxInstallation.partialFile(appContext)
        val partLen = if (!archiveValid && part.isFile) part.length().coerceAtMost(expectedSize) else 0L
        val reclaimed = if (archiveValid) expectedSize else partLen
        val required = RootfsCatalog.requiredDiskBytes(expectedSize)
        val remaining = (required - reclaimed).coerceAtLeast(0L)
        val free = availableBytes(runtimeRoot)
        if (free < remaining) {
            throw LinuxEnvException(
                "Not enough free space: need ${RootfsCatalog.formatBytes(remaining)} free, " +
                    "only ${RootfsCatalog.formatBytes(free)} available.",
            )
        }

        ensureArchive(url, expectedSize, expectedSha)
        extractArchive(expectedSha, arch, repair)
    }

    private suspend fun ensureArchive(url: String, expectedSize: Long, expectedSha: String) {
        val archive = LinuxInstallation.archiveFile(appContext)
        val part = LinuxInstallation.partialFile(appContext)
        if (archive.isFile && archive.length() == expectedSize &&
            sha256(archive).equals(expectedSha, ignoreCase = true)
        ) {
            return
        }
        if (archive.exists()) archive.delete()

        if (part.isFile && part.length() == expectedSize) {
            setPhase(RuntimePhase.VERIFYING, "Verifying SHA-256 checksum…", progressBytes = expectedSize)
            val hash = sha256(part)
            if (hash.equals(expectedSha, ignoreCase = true)) {
                moveReplace(part, archive)
                return
            }
            part.delete()
        }
        if (part.isFile && part.length() > expectedSize) part.delete()

        var offset = if (part.isFile) part.length() else 0L
        var fullRetry = false
        setPhase(RuntimePhase.DOWNLOADING, "Downloading Alpine Linux…", progressBytes = offset, cancelable = true)
        while (true) {
            try {
                downloadOnce(url, part, offset, expectedSize)
                break
            } catch (_: ResumeMismatchException) {
                part.delete()
                offset = 0L
                if (fullRetry) throw LinuxEnvException("The download server rejected resuming this file. Try again.")
                fullRetry = true
                setPhase(
                    RuntimePhase.DOWNLOADING,
                    "Downloading Alpine Linux…",
                    progressBytes = 0L,
                    cancelable = true,
                )
            } catch (e: IOException) {
                if (cancelRequested) throw CancellationException()
                val hint = if (part.isFile && part.length() > 0L) " Tap Resume to continue." else ""
                throw LinuxEnvException("Download failed: ${e.message ?: e.javaClass.simpleName}.$hint")
            }
        }

        val finalSize = if (part.isFile) part.length() else 0L
        if (finalSize != expectedSize) {
            val hint = if (finalSize in 1 until expectedSize) " Tap Resume to continue." else ""
            throw LinuxEnvException(
                "Download incomplete (${RootfsCatalog.formatBytes(finalSize)} of " +
                    "${RootfsCatalog.formatBytes(expectedSize)}).$hint",
            )
        }
        setPhase(RuntimePhase.VERIFYING, "Verifying SHA-256 checksum…", progressBytes = finalSize)
        val actual = sha256(part)
        if (!actual.equals(expectedSha, ignoreCase = true)) {
            part.delete()
            throw LinuxEnvException("SHA-256 checksum mismatch. The download was discarded; please try again.")
        }
        moveReplace(part, archive)
    }

    private suspend fun downloadOnce(url: String, part: File, offset: Long, expectedSize: Long) {
        val conn = openHttps(url, offset)
        activeConnection = conn
        try {
            val code = conn.responseCode
            if (code == 416) {
                if (offset > 0L) throw ResumeMismatchException()
                throw LinuxEnvException("Download failed (HTTP 416).")
            }
            val append: Boolean
            val startWritten: Long
            when (code) {
                200 -> {
                    append = false
                    startWritten = 0L
                }
                206 -> {
                    val contentRange = conn.getHeaderField("Content-Range")
                    val start = parseContentRangeStart(contentRange)
                    if (offset <= 0L || start != offset) throw ResumeMismatchException()
                    append = true
                    startWritten = offset
                }
                else -> throw LinuxEnvException("Download failed (HTTP $code).")
            }
            if (!append) {
                _state.update { it.copy(progressBytes = 0L, totalBytes = expectedSize) }
            }
            FileOutputStream(part, append).use { out ->
                val input = conn.inputStream
                val buf = ByteArray(32 * 1024)
                var written = startWritten
                while (true) {
                    currentCoroutineContext().ensureActive()
                    if (cancelRequested) throw CancellationException()
                    val n = input.read(buf)
                    if (n < 0) break
                    if (n == 0) continue
                    written += n
                    if (expectedSize > 0L && written > expectedSize) {
                        throw LinuxEnvException("Download exceeded the expected image size.")
                    }
                    out.write(buf, 0, n)
                    _state.update { it.copy(progressBytes = written, totalBytes = expectedSize) }
                }
            }
        } finally {
            activeConnection = null
            runCatching { conn.disconnect() }
        }
    }

    private fun openHttps(url: String, offset: Long): HttpsURLConnection {
        var current = try {
            URL(url)
        } catch (_: Exception) {
            throw LinuxEnvException("Invalid rootfs download URL.")
        }
        var redirects = 0
        while (true) {
            if (!current.protocol.equals("https", ignoreCase = true)) {
                throw LinuxEnvException("Rootfs downloads must use HTTPS.")
            }
            val conn = try {
                current.openConnection() as? HttpsURLConnection
            } catch (_: Exception) {
                null
            } ?: throw LinuxEnvException("Rootfs downloads must use HTTPS.")
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.requestMethod = "GET"
            conn.setRequestProperty("User-Agent", "PocketIDE/${BuildConfig.VERSION_NAME}")
            conn.setRequestProperty("Accept-Encoding", "identity")
            if (offset > 0L) conn.setRequestProperty("Range", "bytes=$offset-")
            val code = try {
                conn.responseCode
            } catch (e: IOException) {
                conn.disconnect()
                throw e
            }
            if (code in 301..308) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) throw LinuxEnvException("Download redirect had no location.")
                if (++redirects > 5) throw LinuxEnvException("Too many redirects while downloading the runtime.")
                current = try {
                    URL(current, location)
                } catch (_: Exception) {
                    throw LinuxEnvException("Download redirect URL is invalid.")
                }
                continue
            }
            return conn
        }
    }

    private fun parseContentRangeStart(header: String?): Long? {
        // Format: "bytes start-end/total"
        val raw = header?.trim() ?: return null
        if (!raw.startsWith("bytes ", ignoreCase = true)) return null
        val range = raw.substring(6).substringBefore('/')
        return range.substringBefore('-').trim().toLongOrNull()
    }

    private fun extractArchive(expectedSha: String, arch: String, repair: Boolean) {
        val image = RootfsCatalog.primary
        val archive = LinuxInstallation.archiveFile(appContext)
        setPhase(RuntimePhase.EXTRACTING, "Extracting Alpine Linux…")
        val staging = LinuxInstallation.stagingDir(appContext)
        if (staging.exists()) LinuxInstallation.deleteTreeNoFollow(staging)
        if (!staging.mkdirs()) throw LinuxEnvException("Could not create the extraction folder.")
        try {
            FileInputStream(archive).use { input ->
                TarExtractor.extractGzip(input, staging, AndroidRootfsFileOps)
            }
            writeResolvConf(staging)
            val busybox = File(staging, "bin/busybox")
            if (!busybox.isFile || busybox.length() == 0L) {
                throw LinuxEnvException("The runtime image is missing /bin/busybox.")
            }
        } catch (e: Exception) {
            LinuxInstallation.deleteTreeNoFollow(staging)
            if (e is LinuxEnvException) throw e
            throw LinuxEnvException("Could not extract the runtime image: ${e.message ?: "invalid archive"}")
        }

        val rootfs = LinuxInstallation.rootfsDir(appContext)
        val old = LinuxInstallation.oldRootfsDir(appContext)
        if (old.exists()) LinuxInstallation.deleteTreeNoFollow(old)
        if (rootfs.exists() && !rootfs.renameTo(old)) {
            LinuxInstallation.deleteTreeNoFollow(staging)
            throw LinuxEnvException("Could not replace the existing runtime files.")
        }
        if (!staging.renameTo(rootfs)) {
            old.renameTo(rootfs)
            LinuxInstallation.deleteTreeNoFollow(staging)
            throw LinuxEnvException("Could not install the runtime files.")
        }
        LinuxInstallation.deleteTreeNoFollow(old)
        LinuxInstallation.saveMetadata(
            appContext,
            LinuxRuntimeMetadata(
                imageId = image.id,
                distro = image.distro,
                version = image.version,
                release = image.release,
                arch = arch,
                sha256 = expectedSha,
                installedAt = System.currentTimeMillis(),
            ),
        )
        val note = if (repair) {
            "Runtime repaired. Reinstall toolchains if needed."
        } else {
            "${image.distro} ${image.version} installed. Add a toolchain to build compiled languages."
        }
        _state.value = snapshot().copy(message = note)
        refreshSizeAsync()
    }

    private fun writeResolvConf(rootfs: File) {
        val etc = File(rootfs, "etc").apply { mkdirs() }
        val resolv = File(etc, "resolv.conf")
        if (resolv.exists() && resolv.isDirectory) return
        resolv.writeText("nameserver 8.8.8.8\nnameserver 1.1.1.1\n")
        runCatching { android.system.Os.chmod(resolv.absolutePath, 0x1A4) } // 0644
    }

    private fun runApkCommand(command: String): CommandResult {
        val rootfs = LinuxInstallation.rootfsDir(appContext)
        val compat = LinuxInstallation.apkCompatLib(appContext)
        if (!compat.isFile) throw LinuxEnvException("The runtime helper library is missing from this build.")
        val guestCompat = File(rootfs, APK_COMPAT_GUEST_PATH.removePrefix("/"))
        if (!guestCompat.isFile || guestCompat.length() != compat.length()) {
            guestCompat.parentFile?.mkdirs()
            compat.copyTo(guestCompat, overwrite = true)
        }
        // No /proc bind: hides /proc/self/fd so apk falls back from O_TMPFILE
        // to plain temp files. The preload shim copies apk's package hard links
        // because Android 15 SELinux denies link() to untrusted_app.
        val args = LinuxInstallation.prootCommand(
            appContext,
            rootfs,
            listOf("/bin/sh", "-c", "LD_PRELOAD=$APK_COMPAT_GUEST_PATH $command"),
            bindProc = false,
        )
        val pb = ProcessBuilder(args).redirectErrorStream(true)
        LinuxInstallation.applyProotEnvironment(pb, appContext)
        val process = try {
            pb.start()
        } catch (e: Exception) {
            throw LinuxEnvException("Could not start proot: ${e.message ?: e.javaClass.simpleName}")
        }
        val output = ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        try {
            process.inputStream.use { input ->
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    // Keep only the tail of long package-manager output.
                    if (output.size() < 64 * 1024) output.write(buf, 0, n)
                }
            }
            val code = process.waitFor()
            return CommandResult(code, output.toString(Charsets.UTF_8.name()))
        } catch (e: InterruptedException) {
            process.destroy()
            Thread.currentThread().interrupt()
            throw LinuxEnvException("Package installation was interrupted.")
        } finally {
            runCatching { process.destroy() }
        }
    }

    private data class CommandResult(val exitCode: Int, val output: String) {
        fun summary(): String {
            val lines = output.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val errors = lines.filter {
                it.contains("ERROR", ignoreCase = true) || it.contains("failed", ignoreCase = true)
            }.takeLast(2)
            val picked = if (errors.isNotEmpty()) errors else lines.takeLast(3)
            val tail = picked.joinToString(" | ")
            val text = if (tail.isEmpty()) "exit code $exitCode" else "$tail (exit code $exitCode)"
            return if (text.length <= 320) text else "…" + text.takeLast(319)
        }
    }

    private class LinuxEnvException(message: String) : Exception(message)

    private class ResumeMismatchException : Exception()

    private fun setPhase(
        phase: RuntimePhase,
        message: String,
        progressBytes: Long? = null,
        cancelable: Boolean = false,
        installingToolchainId: String? = null,
    ) {
        _state.update { prev ->
            snapshot(prev).copy(
                phase = phase,
                message = message,
                error = null,
                busy = true,
                cancelable = cancelable,
                progressBytes = progressBytes ?: prev.progressBytes,
                installingToolchainId = installingToolchainId,
            )
        }
    }

    private fun setError(message: String) {
        _state.update { prev ->
            snapshot(prev).copy(
                error = message,
                message = null,
                busy = false,
                cancelable = false,
                phase = RuntimePhase.IDLE,
            )
        }
    }

    private fun handleFailure(error: Exception) {
        val detail = when (error) {
            is LinuxEnvException -> error.message ?: "Linux runtime operation failed."
            else -> error.message ?: error.javaClass.simpleName
        }
        _state.update { prev ->
            snapshot(prev).copy(
                error = detail,
                message = null,
                busy = false,
                cancelable = false,
                phase = RuntimePhase.IDLE,
            )
        }
        refreshSizeAsync()
    }

    private fun handleCancelled() {
        _state.update { prev ->
            val snap = snapshot(prev).copy(
                busy = false,
                cancelable = false,
                phase = RuntimePhase.IDLE,
                error = null,
            )
            snap.copy(
                message = if (snap.resumable) "Download paused. Tap Resume to continue." else "Cancelled.",
            )
        }
        refreshSizeAsync()
    }

    private fun refreshSizeAsync() {
        scope.launch {
            val size = calculateRuntimeSize()
            _state.update { st -> if (st.busy) st else st.copy(sizeBytes = size) }
        }
    }

    private fun calculateRuntimeSize(): Long = directorySizeNoFollow(LinuxInstallation.runtimeRoot(appContext))

    private fun directorySizeNoFollow(root: File): Long {
        if (!root.exists()) return 0L
        var total = 0L
        val stack = ArrayDeque<File>()
        stack.add(root)
        while (stack.isNotEmpty()) {
            val file = stack.removeLast()
            val stat = runCatching { android.system.Os.lstat(file.absolutePath) }.getOrNull() ?: continue
            when {
                android.system.OsConstants.S_ISREG(stat.st_mode) -> total += stat.st_size
                android.system.OsConstants.S_ISLNK(stat.st_mode) -> total += stat.st_size
                android.system.OsConstants.S_ISDIR(stat.st_mode) -> {
                    file.listFiles()?.forEach { stack.add(it) }
                }
            }
        }
        return total
    }

    private fun availableBytes(dir: File): Long = runCatching {
        StatFs(dir.absolutePath).availableBytes
    }.getOrDefault(Long.MAX_VALUE)

    private fun sha256(file: File): String {
        if (!file.isFile) return ""
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(32 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (n > 0) digest.update(buf, 0, n)
            }
        }
        val bytes = digest.digest()
        val out = StringBuilder(bytes.size * 2)
        for (b in bytes) out.append(String.format(Locale.US, "%02x", b.toInt() and 0xFF))
        return out.toString()
    }

    private fun moveReplace(from: File, to: File) {
        if (to.exists()) to.delete()
        if (!from.renameTo(to)) {
            from.copyTo(to, overwrite = true)
            from.delete()
        }
    }
}
