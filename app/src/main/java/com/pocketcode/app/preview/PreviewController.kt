package com.pocketcode.app.preview

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.FileObserver
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** Responsive viewport presets for the in-app Preview Browser. */
enum class PreviewDevicePreset(
    val id: String,
    val label: String,
    val widthDp: Int?,
    val heightDp: Int?,
) {
    RESPONSIVE("responsive", "Responsive", null, null),
    PHONE_SMALL("phone", "Phone 360×640", 360, 640),
    PHONE_MODERN("iphone", "Phone 390×844", 390, 844),
    PHONE_LARGE("pixel", "Phone 412×915", 412, 915),
    TABLET("tablet", "Tablet 768×1024", 768, 1024),
    DESKTOP("desktop", "Desktop 1024×768", 1024, 768);

    companion object {
        fun byId(id: String): PreviewDevicePreset =
            entries.firstOrNull { it.id == id } ?: RESPONSIVE
    }
}

data class PreviewState(
    val running: Boolean = false,
    val visible: Boolean = false,
    val fullScreen: Boolean = false,
    val projectId: String? = null,
    val projectName: String = "",
    val entryPath: String = "index.html",
    val currentUrl: String = "",
    val port: Int = 8080,
    val wifiShareEnabled: Boolean = false,
    val lanUrl: String? = null,
    val connectedClients: Int = 0,
    val consoleEntries: List<PreviewConsoleEntry> = emptyList(),
    val consoleOpen: Boolean = false,
    val devicePreset: PreviewDevicePreset = PreviewDevicePreset.RESPONSIVE,
    val rotated: Boolean = false,
    val spaFallback: Boolean = false,
    val lanShareDialogOpen: Boolean = false,
    val viewSourcePath: String? = null,
    val viewSourceContent: String? = null,
    val reloadNonce: Long = 0L,
    val hardRefreshNonce: Long = 0L,
    val error: String? = null,
) {
    val baseLocalUrl: String get() = if (port > 0) "http://localhost:$port" else ""
    val errorCount: Int get() = consoleEntries.count { it.level == ConsoleLevel.ERROR }
    val warnCount: Int get() = consoleEntries.count { it.level == ConsoleLevel.WARN }

    fun allowedHosts(): Set<String> = buildSet {
        add("127.0.0.1")
        add("localhost")
        lanUrl?.substringAfter("://")?.substringBefore('/')?.substringBefore(':')?.let { add(it) }
    }
}

/**
 * App-scoped controller owning the Live Preview HTTP/WebSocket server,
 * debounced live-reload pipeline, mirror FileObserver, console buffer, and foreground service.
 */
class PreviewController(private val appContext: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(PreviewState())
    val state: StateFlow<PreviewState> = _state.asStateFlow()

    private val entryIdGen = AtomicLong(1L)
    private val evalIdGen = AtomicLong(1L)
    private val loadedStylesheets = ConcurrentHashMap.newKeySet<String>()

    @Volatile private var server: PreviewServer? = null
    @Volatile private var workspaceRoot: File? = null
    @Volatile private var openBuffersProvider: () -> Map<String, String> = { emptyMap() }
    @Volatile private var preferredPort: Int = 8080
    @Volatile private var spaFallback: Boolean = false

    private var reloadJob: Job? = null
    private var pendingFullReloadPath: String? = null
    private var pendingFullReloadReason: String? = null
    private val dirObservers = ArrayList<FileObserver>()

    fun startPreview(
        projectId: String,
        projectName: String,
        rootDir: File,
        entryPath: String,
        preferredPort: Int,
        spaFallback: Boolean,
        devicePreset: PreviewDevicePreset,
        openBuffers: () -> Map<String, String>,
        showUi: Boolean = true,
    ): String? {
        this.workspaceRoot = rootDir
        this.openBuffersProvider = openBuffers
        this.preferredPort = preferredPort
        this.spaFallback = spaFallback

        val cleanEntry = entryPath.trimStart('/').ifBlank { "index.html" }
        val sameProjectRunning = _state.value.running && _state.value.projectId == projectId && server?.isRunning == true
        val port = if (sameProjectRunning) {
            server?.boundPort ?: preferredPort
        } else {
            startServerInternal(rootDir, preferredPort, bindLan = false) ?: return null
        }

        val url = "http://localhost:$port/$cleanEntry"
        val lanUrl = if (_state.value.wifiShareEnabled) computeLanUrl(port, cleanEntry) else null
        _state.update {
            it.copy(
                running = true,
                visible = if (showUi) true else it.visible,
                projectId = projectId,
                projectName = projectName,
                entryPath = cleanEntry,
                currentUrl = url,
                port = port,
                lanUrl = lanUrl,
                devicePreset = devicePreset,
                spaFallback = spaFallback,
                error = null,
            )
        }
        startForegroundNotification(url = lanUrl ?: url, running = true)
        return url
    }

    fun hideUiKeepServer() {
        _state.update { it.copy(visible = false, viewSourcePath = null, viewSourceContent = null, lanShareDialogOpen = false) }
    }

    fun showUiIfRunning() {
        if (_state.value.running) {
            _state.update { it.copy(visible = true) }
        }
    }

    fun toggleFullScreen() {
        _state.update { it.copy(fullScreen = !it.fullScreen) }
    }

    fun toggleConsole() {
        _state.update { it.copy(consoleOpen = !it.consoleOpen) }
    }

    fun clearConsole() {
        _state.update { it.copy(consoleEntries = emptyList()) }
    }

    fun setDevicePreset(preset: PreviewDevicePreset) {
        _state.update { it.copy(devicePreset = preset, rotated = if (preset == PreviewDevicePreset.RESPONSIVE) false else it.rotated) }
    }

    fun toggleRotate() {
        _state.update { it.copy(rotated = !it.rotated) }
    }

    fun setSpaFallback(enabled: Boolean) {
        spaFallback = enabled
        _state.update { it.copy(spaFallback = enabled) }
    }

    fun openLanShareDialog() {
        _state.update { it.copy(lanShareDialogOpen = true) }
    }

    fun closeLanShareDialog() {
        _state.update { it.copy(lanShareDialogOpen = false) }
    }

    fun setWifiShareEnabled(enabled: Boolean) {
        val st = _state.value
        val root = workspaceRoot ?: return
        if (!st.running) return
        if (enabled == st.wifiShareEnabled) return

        val newPort = startServerInternal(root, st.port.takeIf { it > 0 } ?: preferredPort, bindLan = enabled)
        if (newPort == null) {
            _state.update { it.copy(error = "Could not restart preview server for Wi-Fi sharing.") }
            return
        }
        val path = st.currentUrl.substringAfter("://").substringAfter('/', st.entryPath)
        val localUrl = "http://localhost:$newPort/$path"
        val lanUrl = if (enabled) computeLanUrl(newPort, path) else null
        _state.update {
            it.copy(
                port = newPort,
                currentUrl = localUrl,
                wifiShareEnabled = enabled && lanUrl != null,
                lanUrl = lanUrl,
                error = if (enabled && lanUrl == null) "No Wi-Fi IPv4 address found. Connect to a Wi-Fi network first." else null,
            )
        }
        startForegroundNotification(url = lanUrl ?: localUrl, running = true)
    }

    fun navigateTo(rawInput: String) {
        val st = _state.value
        if (!st.running || st.port <= 0) return
        val lanHost = st.lanUrl?.substringAfter("://")?.substringBefore('/')?.substringBefore(':')
        val trimmed = rawInput.trim()
        val targetPath = when {
            trimmed.startsWith("http://localhost:${st.port}", ignoreCase = true) ||
                trimmed.startsWith("http://127.0.0.1:${st.port}", ignoreCase = true) ||
                (lanHost != null && trimmed.startsWith("http://$lanHost:${st.port}", ignoreCase = true)) ->
                trimmed.substringAfter(":${st.port}").ifEmpty { "/" }
            trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) ||
                trimmed.startsWith("file://", ignoreCase = true) -> {
                _state.update { it.copy(error = "Preview browser only opens files from this local project server.") }
                return
            }
            else -> "/" + trimmed.trimStart('/')
        }
        val url = "http://localhost:${st.port}$targetPath"
        _state.update { it.copy(currentUrl = url, error = null) }
    }

    fun updateCurrentUrlFromBrowser(url: String) {
        _state.update { it.copy(currentUrl = url) }
    }

    fun requestReload() {
        _state.update { it.copy(reloadNonce = it.reloadNonce + 1L) }
    }

    fun requestHardRefresh() {
        _state.update { it.copy(hardRefreshNonce = it.hardRefreshNonce + 1L) }
    }

    fun openViewSource() {
        val st = _state.value
        val root = workspaceRoot ?: return
        val path = PreviewProtocol.extractProjectPath(st.currentUrl) ?: st.entryPath
        val source = WorkspacePreviewFileSource(root, openBuffersProvider)
        val entry = source.resolve(path)
        val resolved = when (entry) {
            is PreviewEntry.RegularFile -> path to entry.bytes.toString(Charsets.UTF_8)
            is PreviewEntry.Directory -> {
                val idx = if (path.isEmpty()) "index.html" else "$path/index.html"
                val idxEntry = source.resolve(idx) as? PreviewEntry.RegularFile
                idx to (idxEntry?.bytes?.toString(Charsets.UTF_8) ?: "<!-- Directory listing -->")
            }
            null -> path to "<!-- File not found: $path -->"
        }
        _state.update { it.copy(viewSourcePath = resolved.first, viewSourceContent = resolved.second) }
    }

    fun closeViewSource() {
        _state.update { it.copy(viewSourcePath = null, viewSourceContent = null) }
    }

    fun evalJs(code: String) {
        val trimmed = code.trim()
        if (trimmed.isEmpty()) return
        val id = evalIdGen.getAndIncrement()
        appendConsoleEntry(
            PreviewConsoleEntry(
                id = entryIdGen.getAndIncrement(),
                level = ConsoleLevel.LOG,
                message = "> $trimmed",
            ),
        )
        server?.broadcast(PreviewProtocol.encodeEval(id, trimmed))
    }

    /** Called by MainViewModel on editor buffer edits or saves to trigger debounced live reload / CSS hot-swap. */
    fun onFileChanged(relativePath: String) {
        if (!_state.value.running) return
        val action = FileChangeClassifier.classify(relativePath, loadedStylesheets)
        if (action == ReloadAction.None) return
        if (action is ReloadAction.FullReload) {
            pendingFullReloadPath = action.path
            pendingFullReloadReason = action.reason
        }
        val effective = pendingFullReloadPath?.let { p ->
            ReloadAction.FullReload(p, pendingFullReloadReason ?: "reload")
        } ?: action
        val delayMs = FileChangeClassifier.debounceMsFor(effective)
        reloadJob?.cancel()
        reloadJob = scope.launch {
            delay(delayMs)
            val srv = server ?: return@launch
            pendingFullReloadPath = null
            pendingFullReloadReason = null
            when (effective) {
                is ReloadAction.CssHotSwap -> srv.broadcast(PreviewProtocol.encodeCss(effective.path, effective.href))
                is ReloadAction.FullReload -> srv.broadcast(PreviewProtocol.encodeReload(effective.path, effective.reason))
                ReloadAction.None -> Unit
            }
        }
    }

    fun stopPreview() {
        reloadJob?.cancel()
        reloadJob = null
        pendingFullReloadPath = null
        pendingFullReloadReason = null
        stopObservers()
        server?.stop()
        server = null
        loadedStylesheets.clear()
        clearWebViewStorage()
        stopForegroundNotification()
        _state.update {
            PreviewState(
                devicePreset = it.devicePreset,
                spaFallback = it.spaFallback,
            )
        }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    private fun startServerInternal(rootDir: File, port: Int, bindLan: Boolean): Int? {
        stopObservers()
        server?.stop()
        loadedStylesheets.clear()

        val fileSource = WorkspacePreviewFileSource(rootDir, openBuffersProvider)
        lateinit var srv: PreviewServer
        val router = PreviewRouter(
            fileSource = fileSource,
            spaFallbackProvider = { spaFallback },
            portProvider = { srv.boundPort },
            onConsoleBeacon = { raw -> PreviewProtocol.decodeClient(raw)?.let(::onClientMessage) },
        )
        srv = PreviewServer(
            router = router,
            onClientMessage = ::onClientMessage,
            onClientsChanged = { count -> _state.update { it.copy(connectedClients = count) } },
        )
        return try {
            val bound = srv.start(preferredPort = port, bindLan = bindLan)
            server = srv
            startMirrorObservers(rootDir)
            bound
        } catch (e: Exception) {
            _state.update { it.copy(error = "Could not start preview server: ${e.message ?: "bind failed"}") }
            null
        }
    }

    private fun onClientMessage(msg: ClientMessage) {
        when (msg) {
            is ClientMessage.Ready -> {
                loadedStylesheets.clear()
                loadedStylesheets.addAll(msg.stylesheets)
            }
            is ClientMessage.Stylesheets -> {
                loadedStylesheets.clear()
                loadedStylesheets.addAll(msg.stylesheets)
            }
            is ClientMessage.Console -> {
                appendConsoleEntry(
                    PreviewConsoleEntry(
                        id = entryIdGen.getAndIncrement(),
                        level = msg.level,
                        message = msg.args.joinToString(" "),
                        timestampMs = msg.ts,
                    ),
                )
            }
            is ClientMessage.RuntimeError -> {
                appendConsoleEntry(
                    PreviewConsoleEntry(
                        id = entryIdGen.getAndIncrement(),
                        level = ConsoleLevel.ERROR,
                        message = msg.message,
                        source = PreviewProtocol.extractProjectPath(msg.source),
                        line = msg.line,
                        col = msg.col,
                        stack = msg.stack,
                        timestampMs = msg.ts,
                    ),
                )
            }
            is ClientMessage.UnhandledRejection -> {
                appendConsoleEntry(
                    PreviewConsoleEntry(
                        id = entryIdGen.getAndIncrement(),
                        level = ConsoleLevel.ERROR,
                        message = "Unhandled Promise Rejection: ${msg.reason}",
                        stack = msg.stack,
                        timestampMs = msg.ts,
                    ),
                )
            }
            is ClientMessage.NetworkFailure -> {
                val statusPart = if (msg.status != null && msg.status > 0) "HTTP ${msg.status}" else (msg.error ?: "Network error")
                appendConsoleEntry(
                    PreviewConsoleEntry(
                        id = entryIdGen.getAndIncrement(),
                        level = ConsoleLevel.ERROR,
                        message = "${msg.method} ${msg.url} failed ($statusPart)",
                        timestampMs = msg.ts,
                    ),
                )
            }
            is ClientMessage.EvalResult -> {
                appendConsoleEntry(
                    PreviewConsoleEntry(
                        id = entryIdGen.getAndIncrement(),
                        level = if (msg.ok) ConsoleLevel.RESULT else ConsoleLevel.ERROR,
                        message = if (msg.ok) "← ${msg.value}" else "✖ ${msg.value}",
                        timestampMs = msg.ts,
                    ),
                )
            }
        }
    }

    private fun appendConsoleEntry(entry: PreviewConsoleEntry) {
        _state.update { st ->
            val updated = (st.consoleEntries + entry).takeLast(MAX_CONSOLE_ENTRIES)
            st.copy(consoleEntries = updated)
        }
    }

    private fun startMirrorObservers(rootDir: File) {
        stopObservers()
        val dirs = collectDirectories(rootDir, maxDirs = 40)
        val rootPath = rootDir.path
        val mask = FileObserver.CLOSE_WRITE or FileObserver.MOVED_TO or FileObserver.CREATE
        for (dir in dirs) {
            val relDir = dir.path.removePrefix(rootPath).trimStart(File.separatorChar)
            val observer = createDirObserver(dir, mask) { name ->
                if (name != null && !name.startsWith(".")) {
                    val relPath = if (relDir.isEmpty()) name else "$relDir/$name"
                    onFileChanged(relPath)
                }
            }
            runCatching {
                observer.startWatching()
                dirObservers.add(observer)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun createDirObserver(dir: File, mask: Int, onEvent: (String?) -> Unit): FileObserver {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            object : FileObserver(dir, mask) {
                override fun onEvent(event: Int, path: String?) = onEvent(path)
            }
        } else {
            object : FileObserver(dir.path, mask) {
                override fun onEvent(event: Int, path: String?) = onEvent(path)
            }
        }
    }

    private fun stopObservers() {
        for (obs in dirObservers) runCatching { obs.stopWatching() }
        dirObservers.clear()
    }

    private fun collectDirectories(root: File, maxDirs: Int): List<File> {
        val out = ArrayList<File>()
        val queue = ArrayDeque<File>()
        if (root.isDirectory) queue.add(root)
        while (queue.isNotEmpty() && out.size < maxDirs) {
            val cur = queue.removeFirst()
            out.add(cur)
            cur.listFiles()?.forEach { child ->
                if (child.isDirectory && !child.name.startsWith(".") && child.name != "node_modules" && child.name != "build") {
                    queue.add(child)
                }
            }
        }
        return out
    }

    private fun clearWebViewStorage() {
        scope.launch(Dispatchers.Main) {
            runCatching {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
            }
            runCatching { WebStorage.getInstance().deleteAllData() }
        }
    }

    private fun startForegroundNotification(url: String, running: Boolean) {
        val intent = Intent(appContext, PreviewService::class.java).apply {
            action = if (running) PreviewService.ACTION_START else PreviewService.ACTION_STOP
            putExtra(PreviewService.EXTRA_URL, url)
        }
        runCatching {
            ContextCompat.startForegroundService(appContext, intent)
        }
    }

    private fun stopForegroundNotification() {
        runCatching { appContext.stopService(Intent(appContext, PreviewService::class.java)) }
    }

    companion object {
        private const val MAX_CONSOLE_ENTRIES = 500

        /** Finds the device's non-loopback LAN IPv4 address (no location permission required). */
        fun findLocalIpv4(): String? {
            return runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
                val candidates = ArrayList<Pair<Int, String>>()
                while (interfaces.hasMoreElements()) {
                    val nif = interfaces.nextElement()
                    if (!nif.isUp || nif.isLoopback || nif.isVirtual) continue
                    val name = nif.name.lowercase()
                    val priority = when {
                        name.startsWith("wlan") || name.startsWith("wifi") -> 0
                        name.startsWith("eth") -> 1
                        else -> 2
                    }
                    val addrs = nif.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                            candidates.add(priority to (addr.hostAddress ?: continue))
                        }
                    }
                }
                candidates.minByOrNull { it.first }?.second
            }.getOrNull()
        }

        fun computeLanUrl(port: Int, entryPath: String): String? {
            val ip = findLocalIpv4() ?: return null
            val clean = entryPath.trimStart('/')
            return if (clean.isEmpty()) "http://$ip:$port/" else "http://$ip:$port/$clean"
        }
    }
}
