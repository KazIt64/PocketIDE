package com.pocketcode.app.data.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import com.pocketcode.app.BuildConfig
import com.pocketcode.app.data.projects.ProjectRepository
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Checks GitHub releases, downloads the APK into app cache, verifies its
 * digest/package/version/signing certificate, and hands it to Android's
 * PackageInstaller. All network and verification work runs on [io].
 */
class AppUpdater(
    context: Context,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(UPDATE_PREFS, Context.MODE_PRIVATE)
    private val persistedJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    @Volatile
    private var activeDownloadConnection: HttpURLConnection? = null
    private val downloadMutex = Mutex()
    private val _state = MutableStateFlow(
        UpdateUiState(
            currentVersion = BuildConfig.VERSION_NAME,
            currentVersionCode = BuildConfig.VERSION_CODE.toLong(),
        ),
    )
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    init {
        activeInstance = this
        val savedVersion = prefs.getString(KEY_LAST_VERSION, null)
        if (savedVersion != BuildConfig.VERSION_NAME) {
            // Fresh install or upgrade: check for a newer release right away.
            prefs.edit()
                .putString(KEY_LAST_VERSION, BuildConfig.VERSION_NAME)
                .remove(KEY_LAST_CHECK)
                .apply()
        } else {
            val savedLastCheck = prefs.getLong(KEY_LAST_CHECK, 0L)
            if (savedLastCheck > 0L) {
                _state.update { it.copy(lastCheckedAt = savedLastCheck) }
            }
        }
        restorePersistedRelease()
    }

    private val updatesDir: File
        get() = File(appContext.cacheDir, "updates")

    suspend fun checkForUpdates(dismissedTag: String = ""): Boolean {
        val before = _state.value
        if (before.phase in CHECK_BLOCKED_PHASES) return false
        _state.update { it.copy(phase = UpdatePhase.CHECKING, message = null) }
        return try {
            val body = withContext(io) { httpGetText(RELEASES_API, "application/vnd.github+json") }
            val parsed = UpdateReleaseParser.parse(body, BuildConfig.VERSION_NAME)
            val now = System.currentTimeMillis()
            when (parsed) {
                is ParsedRelease.Available -> {
                    val preserveManual = before.phase == UpdatePhase.MANUAL_REQUIRED &&
                        before.release?.tagName == parsed.release.tagName
                    _state.update { st ->
                        st.copy(
                            phase = if (preserveManual) UpdatePhase.MANUAL_REQUIRED else UpdatePhase.AVAILABLE,
                            release = parsed.release,
                            downloadedBytes = 0L,
                            totalBytes = parsed.release.assetSize,
                            lastCheckedAt = now,
                            message = if (preserveManual) before.message else null,
                            checkError = null,
                            bannerDismissed = parsed.release.tagName == dismissedTag,
                        )
                    }
                    prefs.edit()
                        .putString(KEY_RELEASE_JSON, persistedJson.encodeToString(parsed.release))
                        .putLong(KEY_LAST_CHECK, now)
                        .apply()
                }
                is ParsedRelease.UpToDate -> {
                    _state.update {
                        it.copy(
                            phase = UpdatePhase.UP_TO_DATE,
                            release = null,
                            downloadedBytes = 0L,
                            totalBytes = 0L,
                            lastCheckedAt = now,
                            message = null,
                            checkError = null,
                            bannerDismissed = false,
                        )
                    }
                    prefs.edit()
                        .remove(KEY_RELEASE_JSON)
                        .putLong(KEY_LAST_CHECK, now)
                        .apply()
                    withContext(io) { runCatching { pruneOldUpdates() } }
                }
            }
            true
        } catch (e: CancellationException) {
            _state.update { st ->
                if (st.phase == UpdatePhase.CHECKING) {
                    st.copy(
                        phase = before.phase,
                        release = before.release,
                        message = before.message,
                        checkError = before.checkError,
                        lastCheckedAt = before.lastCheckedAt,
                        bannerDismissed = before.bannerDismissed,
                        downloadedBytes = before.downloadedBytes,
                        totalBytes = before.totalBytes,
                    )
                } else {
                    st
                }
            }
            throw e
        } catch (e: Exception) {
            val now = System.currentTimeMillis()
            val error = friendlyCheckError(e)
            prefs.edit().putLong(KEY_LAST_CHECK, now).apply()
            val keepRelease = before.release != null &&
                (before.phase == UpdatePhase.AVAILABLE ||
                    before.phase == UpdatePhase.MANUAL_REQUIRED ||
                    before.phase == UpdatePhase.FAILED)
            _state.update { st ->
                if (keepRelease) {
                    st.copy(
                        phase = before.phase,
                        release = before.release,
                        downloadedBytes = before.downloadedBytes,
                        totalBytes = before.totalBytes,
                        lastCheckedAt = now,
                        message = before.message,
                        checkError = error,
                        bannerDismissed = before.bannerDismissed,
                    )
                } else {
                    st.copy(
                        phase = UpdatePhase.FAILED,
                        release = null,
                        downloadedBytes = 0L,
                        totalBytes = 0L,
                        lastCheckedAt = now,
                        message = error,
                        checkError = error,
                        bannerDismissed = false,
                    )
                }
            }
            false
        }
    }

    suspend fun downloadUpdate() {
        downloadMutex.withLock { downloadUpdateLocked() }
    }

    private suspend fun downloadUpdateLocked() {
        val start = _state.value
        val release = start.release ?: return
        if (start.phase != UpdatePhase.AVAILABLE && start.phase != UpdatePhase.FAILED) return
        _state.update {
            it.copy(
                phase = UpdatePhase.DOWNLOADING,
                downloadedBytes = 0L,
                totalBytes = release.assetSize,
                message = null,
                checkError = null,
                bannerDismissed = false,
            )
        }
        var activePart: File? = null
        var workTarget: File? = null
        try {
            val file = withContext(io) {
                val dir = updatesDir
                if (!dir.exists()) dir.mkdirs()
                val target = File(dir, cacheName(release))
                workTarget = target
                if (target.isFile) {
                    if (verifyApkFile(target, release) is ApkCheck.Ready) {
                        return@withContext target
                    }
                    target.delete()
                }
                val part = File(dir, "${target.name}.part")
                activePart = part
                dir.listFiles()?.forEach { old ->
                    if (old != target && old != part && (old.name.endsWith(".apk") || old.name.endsWith(".part"))) {
                        old.delete()
                    }
                }
                part.delete()
                downloadApk(release, part)
                if (!part.renameTo(target)) {
                    part.copyTo(target, overwrite = true)
                    part.delete()
                }
                activePart = null
                target
            }

            _state.update { st ->
                if (st.phase == UpdatePhase.DOWNLOADING) st.copy(phase = UpdatePhase.VERIFYING) else st
            }
            when (val check = withContext(io) { verifyApkFile(file, release) }) {
                ApkCheck.Ready -> {
                    withContext(io) { pruneOldUpdates(keep = file) }
                    workTarget = null
                    _state.update { st ->
                        if (st.phase != UpdatePhase.VERIFYING) {
                            st
                        } else {
                            st.copy(
                                phase = if (canInstallPackages()) UpdatePhase.READY else UpdatePhase.NEEDS_PERMISSION,
                                downloadedBytes = release.assetSize,
                                totalBytes = release.assetSize,
                                message = null,
                                bannerDismissed = false,
                            )
                        }
                    }
                }
                is ApkCheck.SignatureMismatch -> {
                    withContext(io) { file.delete() }
                    workTarget = null
                    _state.update { st ->
                        if (st.phase != UpdatePhase.VERIFYING) {
                            st
                        } else {
                            st.copy(
                                phase = UpdatePhase.MANUAL_REQUIRED,
                                downloadedBytes = 0L,
                                totalBytes = release.assetSize,
                                message = signatureMismatchMessage(),
                            )
                        }
                    }
                }
                is ApkCheck.Incompatible -> {
                    withContext(io) { file.delete() }
                    workTarget = null
                    _state.update { st ->
                        if (st.phase != UpdatePhase.VERIFYING) {
                            st
                        } else {
                            st.copy(
                                phase = UpdatePhase.FAILED,
                                downloadedBytes = 0L,
                                totalBytes = release.assetSize,
                                message = "This update can't be installed: ${check.reason}",
                            )
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            cleanupDownloadFiles(activePart, workTarget)
            _state.update { st ->
                if (st.release == release &&
                    (st.phase == UpdatePhase.DOWNLOADING ||
                        st.phase == UpdatePhase.VERIFYING ||
                        st.phase == UpdatePhase.AVAILABLE)
                ) {
                    st.copy(
                        phase = UpdatePhase.AVAILABLE,
                        downloadedBytes = 0L,
                        totalBytes = release.assetSize,
                        message = null,
                    )
                } else {
                    st
                }
            }
            throw e
        } catch (e: Exception) {
            cleanupDownloadFiles(activePart, workTarget)
            if (!currentCoroutineContext().isActive) {
                _state.update { st ->
                    if (st.release == release &&
                        (st.phase == UpdatePhase.DOWNLOADING || st.phase == UpdatePhase.VERIFYING)
                    ) {
                        st.copy(
                            phase = UpdatePhase.AVAILABLE,
                            downloadedBytes = 0L,
                            totalBytes = release.assetSize,
                            message = null,
                        )
                    } else {
                        st
                    }
                }
                throw CancellationException("Update download cancelled.", e)
            }
            _state.update { st ->
                if (st.release == release &&
                    (st.phase == UpdatePhase.DOWNLOADING || st.phase == UpdatePhase.VERIFYING)
                ) {
                    st.copy(
                        phase = UpdatePhase.FAILED,
                        downloadedBytes = 0L,
                        totalBytes = release.assetSize,
                        message = friendlyDownloadError(e),
                    )
                } else {
                    st
                }
            }
        }
    }

    private fun cleanupDownloadFiles(part: File?, target: File?) {
        runCatching { part?.delete() }
        runCatching { target?.delete() }
    }

    fun cancelDownload() {
        // Mark the download cancelled before disconnecting, so the IO thread
        // cannot race in and report the disconnect as a download failure.
        _state.update { st ->
            if (st.phase == UpdatePhase.DOWNLOADING || st.phase == UpdatePhase.VERIFYING) {
                st.copy(
                    phase = UpdatePhase.AVAILABLE,
                    downloadedBytes = 0L,
                    totalBytes = st.release?.assetSize ?: 0L,
                    message = null,
                )
            } else {
                st
            }
        }
        activeDownloadConnection?.let { runCatching { it.disconnect() } }
    }

    suspend fun installUpdate() {
        val before = _state.value
        val release = before.release ?: return
        if (before.phase != UpdatePhase.READY && before.phase != UpdatePhase.NEEDS_PERMISSION) return
        if (!canInstallPackages()) {
            _state.update { st ->
                if (st.release == release) st.copy(phase = UpdatePhase.NEEDS_PERMISSION, message = null) else st
            }
            if (!openInstallPermissionSettings()) {
                _state.update { st ->
                    if (st.release == release && st.phase == UpdatePhase.NEEDS_PERMISSION) {
                        st.copy(
                            message = "Couldn't open Android's install permission settings. Open Settings → Apps → PocketIDE → Install unknown apps.",
                        )
                    } else {
                        st
                    }
                }
            }
            return
        }
        _state.update { it.copy(phase = UpdatePhase.INSTALLING, message = null) }
        try {
            val outcome = withContext(io) {
                val file = File(updatesDir, cacheName(release))
                if (!file.isFile) {
                    return@withContext InstallOutcome.Failed("The update file is missing. Download it again.")
                }
                when (val check = verifyApkFile(file, release)) {
                    ApkCheck.Ready -> {
                        try {
                            commitInstallSession(file)
                            InstallOutcome.Launched
                        } catch (e: Exception) {
                            InstallOutcome.Failed(
                                "Android couldn't start the installer: ${e.message ?: e.javaClass.simpleName}",
                            )
                        }
                    }
                    is ApkCheck.SignatureMismatch -> {
                        file.delete()
                        InstallOutcome.Manual(signatureMismatchMessage())
                    }
                    is ApkCheck.Incompatible -> {
                        file.delete()
                        InstallOutcome.Failed("This update can't be installed: ${check.reason}")
                    }
                }
            }
            when (outcome) {
                InstallOutcome.Launched -> Unit
                is InstallOutcome.Failed -> _state.update {
                    it.copy(phase = UpdatePhase.FAILED, message = outcome.message, bannerDismissed = false)
                }
                is InstallOutcome.Manual -> _state.update {
                    it.copy(
                        phase = UpdatePhase.MANUAL_REQUIRED,
                        message = outcome.message,
                        downloadedBytes = 0L,
                        bannerDismissed = false,
                    )
                }
            }
        } catch (e: CancellationException) {
            _state.update { if (it.phase == UpdatePhase.INSTALLING) it.copy(phase = UpdatePhase.READY) else it }
            throw e
        } catch (e: Exception) {
            _state.update {
                it.copy(
                    phase = UpdatePhase.FAILED,
                    message = "Android couldn't start the installer: ${e.message ?: e.javaClass.simpleName}",
                    bannerDismissed = false,
                )
            }
        }
    }

    /** If the installer or permission screen was dismissed, refresh the phase. */
    fun onAppForeground() {
        _state.update { st ->
            when {
                st.phase == UpdatePhase.INSTALLING -> st.copy(
                    phase = if (canInstallPackages()) UpdatePhase.READY else UpdatePhase.NEEDS_PERMISSION,
                    message = null,
                )
                st.phase == UpdatePhase.NEEDS_PERMISSION && canInstallPackages() ->
                    st.copy(phase = UpdatePhase.READY, message = null)
                else -> st
            }
        }
    }

    fun canInstallPackages(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || appContext.packageManager.canRequestPackageInstalls()

    private fun openInstallPermissionSettings(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        val specific = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${appContext.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val fallback = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${appContext.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { appContext.startActivity(specific) }.isSuccess) return true
        return runCatching { appContext.startActivity(fallback) }.isSuccess
    }

    fun dismissBanner() {
        _state.update { if (it.release != null) it.copy(bannerDismissed = true) else it }
    }

    private suspend fun httpGetText(url: String, accept: String): String {
        val conn = openFollowingRedirects(url, accept)
        try {
            val input = conn.inputStream
            input.use { stream ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = stream.read(buffer)
                    if (read < 0) break
                    if (read == 0) continue
                    total += read
                    if (total > MAX_JSON_BYTES) {
                        throw UpdateHttpException("GitHub's release response was too large.")
                    }
                    out.write(buffer, 0, read)
                }
                return out.toString(Charsets.UTF_8.name())
            }
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun downloadApk(release: UpdateRelease, part: File) {
        val expected = release.assetSize
        val free = runCatching { updatesDir.usableSpace }.getOrDefault(0L)
        if (expected > 0L && free > 0L && free < expected + MIN_FREE_SPACE_BYTES) {
            throw UpdateHttpException("Not enough free storage to download the update. Free up space and try again.")
        }
        val conn = openFollowingRedirects(release.downloadUrl, "application/vnd.android.package-archive")
        activeDownloadConnection = conn
        try {
            val declared = conn.contentLengthLong.takeIf { it > 0L }
            val total = expected.takeIf { it > 0L } ?: declared ?: 0L
            if (total > MAX_APK_BYTES) throw UpdateHttpException("The update file is larger than expected.")
            _state.update { it.copy(totalBytes = total) }
            val digest = MessageDigest.getInstance("SHA-256")
            var written = 0L
            var lastReport = 0L
            conn.inputStream.use { input ->
                FileOutputStream(part).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        written += read
                        if (written > MAX_APK_BYTES || (expected > 0L && written > expected)) {
                            throw UpdateHttpException("The download exceeded the expected size.")
                        }
                        out.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastReport >= PROGRESS_INTERVAL_MS || (total > 0L && written == total)) {
                            lastReport = now
                            _state.update { st ->
                                if (st.phase == UpdatePhase.DOWNLOADING) {
                                    st.copy(
                                        downloadedBytes = written,
                                        totalBytes = if (total > 0L) total else st.totalBytes,
                                    )
                                } else {
                                    st
                                }
                            }
                        }
                    }
                    out.fd.sync()
                }
            }
            _state.update { st ->
                if (st.phase == UpdatePhase.DOWNLOADING) st.copy(downloadedBytes = written) else st
            }
            if (expected > 0L && written != expected) {
                throw UpdateHttpException(
                    "The download was incomplete (${UpdateText.formatBytes(written)} of ${UpdateText.formatBytes(expected)}).",
                )
            }
            if (declared != null && declared != written) {
                throw UpdateHttpException("The download size did not match the server response.")
            }
            val actual = digest.digest().toHex()
            val expectedHash = release.sha256
            if (expectedHash != null && !actual.equals(expectedHash, ignoreCase = true)) {
                throw UpdateHttpException("The download failed its SHA-256 integrity check. Please try again.")
            }
        } finally {
            if (activeDownloadConnection === conn) activeDownloadConnection = null
            conn.disconnect()
        }
    }

    private fun openFollowingRedirects(rawUrl: String, accept: String): HttpURLConnection {
        var current = rawUrl
        var redirects = 0
        while (true) {
            val url = URL(current)
            if (url.protocol != "https") {
                throw UpdateHttpException("Updates must use a secure HTTPS connection.")
            }
            val conn = url.openConnection() as? HttpURLConnection
                ?: throw UpdateHttpException("Couldn't open the update connection.")
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.requestMethod = "GET"
            conn.setRequestProperty(
                "User-Agent",
                "PocketIDE/${BuildConfig.VERSION_NAME} (Android ${Build.VERSION.SDK_INT})",
            )
            conn.setRequestProperty("Accept", accept)
            if (rawUrl == RELEASES_API) {
                conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                conn.setRequestProperty("Cache-Control", "no-cache")
            }
            val code = try {
                conn.responseCode
            } catch (e: Exception) {
                conn.disconnect()
                throw e
            }
            if (code in 300..399) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) throw UpdateHttpException("GitHub returned a redirect without a destination.")
                redirects++
                if (redirects > MAX_REDIRECTS) throw UpdateHttpException("GitHub returned too many redirects.")
                current = URL(url, location).toString()
                continue
            }
            if (code != 200) {
                val remaining = conn.getHeaderField("X-RateLimit-Remaining")
                conn.disconnect()
                throw when {
                    (code == 403 || code == 429) && remaining == "0" ->
                        UpdateHttpException("GitHub's request limit was reached. Try again later.")
                    code == 404 -> UpdateHttpException("No published GitHub release was found.")
                    else -> UpdateHttpException("GitHub returned HTTP $code.")
                }
            }
            return conn
        }
    }

    private fun verifyApkFile(file: File, release: UpdateRelease): ApkCheck {
        if (!file.isFile || file.length() <= 0L) return ApkCheck.Incompatible("The downloaded file is missing.")
        val expectedHash = release.sha256
        if (expectedHash != null && !fileSha256(file).equals(expectedHash, ignoreCase = true)) {
            return ApkCheck.Incompatible("The downloaded file failed its SHA-256 integrity check.")
        }
        val pm = appContext.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val archive = pm.getPackageArchiveInfo(file.absolutePath, flags)
            ?: return ApkCheck.Incompatible("The downloaded file is not a valid Android app.")
        if (archive.packageName != appContext.packageName) {
            return ApkCheck.Incompatible("The update's package name doesn't match PocketIDE.")
        }
        val archiveCode = archive.longVersionCode()
        if (archiveCode <= BuildConfig.VERSION_CODE.toLong()) {
            return ApkCheck.Incompatible("The update's version code is not newer than the installed app.")
        }
        val archiveVersion = archive.versionName
        if (archiveVersion.isNullOrBlank() || !UpdateVersion.isSame(archiveVersion, release.version)) {
            return ApkCheck.Incompatible("The update's version doesn't match the GitHub release.")
        }
        val archiveSigners = archive.signerSha256s()
        if (archiveSigners.isEmpty()) {
            return ApkCheck.Incompatible("Couldn't read the update's signing certificate.")
        }
        val installedSigners = installedSignerSha256s()
        if (installedSigners.isEmpty()) {
            return ApkCheck.Incompatible("Couldn't read the installed app's signing certificate.")
        }
        if (archiveSigners != installedSigners) {
            return ApkCheck.SignatureMismatch(archiveSigners)
        }
        return ApkCheck.Ready
    }

    private fun installedSignerSha256s(): Set<String> {
        val pm = appContext.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val info = runCatching { pm.getPackageInfo(appContext.packageName, flags) }.getOrNull() ?: return emptySet()
        return info.signerSha256s()
    }

    private fun commitInstallSession(apk: File) {
        val installer = appContext.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setSize(apk.length())
        }
        val sessionId = installer.createSession(params)
        val session = try {
            installer.openSession(sessionId)
        } catch (e: Exception) {
            runCatching { installer.abandonSession(sessionId) }
            throw e
        }
        var committed = false
        try {
            session.openWrite("base.apk", 0L, apk.length()).use { out ->
                apk.inputStream().use { input -> input.copyTo(out, 64 * 1024) }
                session.fsync(out)
            }
            // PackageInstaller reports progress and failures through this
            // PendingIntent; targetSdk 35 forbids an immutable sender.
            val statusIntent = Intent(appContext, InstallStatusReceiver::class.java)
                .setPackage(appContext.packageName)
            val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val pending = PendingIntent.getBroadcast(
                appContext,
                sessionId,
                statusIntent,
                pendingFlags,
            )
            session.commit(pending.intentSender)
            committed = true
        } finally {
            if (!committed) runCatching { session.abandon() }
            runCatching { session.close() }
        }
    }

    private fun cacheName(release: UpdateRelease): String {
        val safeTag = release.tagName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(48)
        val suffix = release.sha256?.take(12) ?: "apk"
        return "pocketide-$safeTag-$suffix.apk"
    }

    private fun pruneOldUpdates(keep: File? = null) {
        updatesDir.listFiles()?.forEach { file ->
            if (file != keep && (file.name.endsWith(".apk") || file.name.endsWith(".part"))) file.delete()
        }
    }

    private fun fileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (read > 0) digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHex()
    }

    private fun restorePersistedRelease() {
        val raw = prefs.getString(KEY_RELEASE_JSON, null) ?: return
        val release = runCatching { persistedJson.decodeFromString<UpdateRelease>(raw) }.getOrNull()
        if (release == null || !UpdateVersion.isNewer(release.version, BuildConfig.VERSION_NAME)) {
            prefs.edit().remove(KEY_RELEASE_JSON).apply()
            runCatching { pruneOldUpdates() }
            return
        }
        val dismissedTag = prefs.getString(KEY_DISMISSED_TAG, "").orEmpty()
        _state.value = UpdateUiState(
            phase = UpdatePhase.AVAILABLE,
            currentVersion = BuildConfig.VERSION_NAME,
            currentVersionCode = BuildConfig.VERSION_CODE.toLong(),
            release = release,
            totalBytes = release.assetSize,
            lastCheckedAt = prefs.getLong(KEY_LAST_CHECK, 0L),
            bannerDismissed = release.tagName == dismissedTag,
        )
    }

    private fun handleInstallStatus(status: Int, statusMessage: String?) {
        _state.update { st ->
            if (st.phase != UpdatePhase.INSTALLING) return@update st
            when (status) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> st
                PackageInstaller.STATUS_SUCCESS -> st.copy(
                    message = st.release?.let { "PocketIDE ${it.displayVersion} was installed." },
                )
                PackageInstaller.STATUS_FAILURE_ABORTED -> st.copy(
                    phase = if (canInstallPackages()) UpdatePhase.READY else UpdatePhase.NEEDS_PERMISSION,
                    message = null,
                )
                else -> st.copy(
                    phase = UpdatePhase.FAILED,
                    message = "Android couldn't install the update" +
                        if (statusMessage.isNullOrBlank()) "." else ": $statusMessage",
                    bannerDismissed = false,
                )
            }
        }
    }

    private fun signatureMismatchMessage(): String =
        "This release is signed with a different key than the PocketIDE installed on this device, " +
            "so Android can't install it over your current copy. Earlier GitHub releases used temporary CI keys. " +
            "Open the release page to download the new APK, uninstall PocketIDE, install the new APK, then open " +
            "your project folder again. Your project files stay on your device."

    private fun friendlyCheckError(error: Throwable): String = when (error) {
        is UpdateHttpException -> error.message ?: "Couldn't check for updates."
        is UnknownHostException -> "Can't reach GitHub. Check your internet connection and try again."
        is ConnectException -> "Can't reach GitHub. Check your internet connection and try again."
        is SocketTimeoutException -> "GitHub took too long to respond. Try again."
        is SSLException -> "Couldn't establish a secure connection to GitHub."
        is IllegalArgumentException -> error.message ?: "GitHub returned an invalid release response."
        else -> "Couldn't check for updates: ${error.message ?: error.javaClass.simpleName}"
    }

    private fun friendlyDownloadError(error: Throwable): String = when (error) {
        is UpdateHttpException -> error.message ?: "Couldn't download the update."
        is UnknownHostException -> "Can't reach GitHub to download the update. Check your connection and try again."
        is ConnectException -> "Can't reach GitHub to download the update. Check your connection and try again."
        is SocketTimeoutException -> "The download timed out. Try again."
        is SSLException -> "Couldn't establish a secure connection to GitHub for the download."
        else -> "Couldn't download the update: ${error.message ?: error.javaClass.simpleName}"
    }

    private sealed interface ApkCheck {
        data object Ready : ApkCheck
        data class SignatureMismatch(val archiveSigners: Set<String>) : ApkCheck
        data class Incompatible(val reason: String) : ApkCheck
    }

    private sealed interface InstallOutcome {
        data object Launched : InstallOutcome
        data class Failed(val message: String) : InstallOutcome
        data class Manual(val message: String) : InstallOutcome
    }

    private class UpdateHttpException(message: String) : Exception(message)

    companion object {
        const val RELEASES_API = "https://api.github.com/repos/KazIt64/PocketIDE/releases/latest"
        const val RELEASES_PAGE = "https://github.com/KazIt64/PocketIDE/releases"
        const val AUTO_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L
        const val UPDATE_PREFS = "pocket_updates"
        const val KEY_LAST_CHECK = "lastCheckMs"
        const val KEY_DISMISSED_TAG = "dismissedTag"
        private const val KEY_LAST_VERSION = "lastVersion"
        private const val KEY_RELEASE_JSON = "releaseJson"

        @Volatile
        private var activeInstance: AppUpdater? = null

        internal fun dispatchInstallStatus(status: Int, statusMessage: String?) {
            activeInstance?.handleInstallStatus(status, statusMessage)
        }
        private const val MAX_JSON_BYTES = 512 * 1024
        private const val MAX_APK_BYTES = 300L * 1024L * 1024L
        private const val MIN_FREE_SPACE_BYTES = 16L * 1024L * 1024L
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val MAX_REDIRECTS = 5
        private const val PROGRESS_INTERVAL_MS = 150L
        private val CHECK_BLOCKED_PHASES = setOf(
            UpdatePhase.CHECKING,
            UpdatePhase.DOWNLOADING,
            UpdatePhase.VERIFYING,
            UpdatePhase.READY,
            UpdatePhase.NEEDS_PERMISSION,
            UpdatePhase.INSTALLING,
        )
    }
}

private fun PackageInfo.longVersionCode(): Long =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        longVersionCode
    } else {
        @Suppress("DEPRECATION")
        versionCode.toLong()
    }

@Suppress("DEPRECATION")
private fun PackageInfo.signerSha256s(): Set<String> {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val info = signingInfo ?: return emptySet()
        val current = info.apkContentsSigners
        if (current != null && current.isNotEmpty()) {
            return current.mapTo(HashSet()) { ProjectRepository.sha256Hex(it.toByteArray()) }
        }
        val history = info.signingCertificateHistory
        if (history != null && history.isNotEmpty()) {
            return history.mapTo(HashSet()) { ProjectRepository.sha256Hex(it.toByteArray()) }
        }
        return emptySet()
    }
    val signatures = signatures ?: return emptySet()
    return signatures.mapTo(HashSet()) { ProjectRepository.sha256Hex(it.toByteArray()) }
}

private fun ByteArray.toHex(): String {
    val out = StringBuilder(size * 2)
    for (b in this) out.append("%02x".format(b))
    return out.toString()
}

/**
 * Receives PackageInstaller status callbacks. When Android needs the user to
 * confirm the install, it supplies the confirmation Intent as EXTRA_INTENT;
 * the receiver must launch it itself.
 */
class InstallStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirmation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_INTENT)
            }
            if (confirmation != null) {
                confirmation.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(confirmation) }
            }
        }
        AppUpdater.dispatchInstallStatus(
            status,
            intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE),
        )
    }
}
