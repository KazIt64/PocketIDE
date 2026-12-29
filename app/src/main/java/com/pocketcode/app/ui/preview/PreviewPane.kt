package com.pocketcode.app.ui.preview

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.pocketcode.app.preview.ConsoleLevel
import com.pocketcode.app.preview.PreviewConsoleEntry
import com.pocketcode.app.preview.PreviewDevicePreset
import com.pocketcode.app.preview.PreviewState
import com.pocketcode.app.preview.QrCodeGenerator
import com.pocketcode.app.ui.MainUiState
import com.pocketcode.app.ui.MainViewModel
import com.pocketcode.app.ui.dialogs.OverlayFrame
import com.pocketcode.app.ui.theme.HorizontalDividerLine
import com.pocketcode.app.ui.theme.LocalMonoFontFamily
import com.pocketcode.app.ui.theme.LocalPocketColors
import com.pocketcode.app.ui.theme.PocketButton
import com.pocketcode.app.ui.theme.PocketIconButton
import com.pocketcode.app.ui.theme.PocketIcons
import com.pocketcode.app.ui.theme.PocketMenuItem
import com.pocketcode.app.ui.theme.PocketSwitchRow
import java.io.ByteArrayInputStream

@Composable
fun LivePreviewFullScreen(
    vm: MainViewModel,
    state: MainUiState,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketColors.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .statusBarsPadding()
            .imePadding()
            .navigationBarsPadding(),
    ) {
        LivePreviewPane(vm = vm, state = state, isSplit = false, modifier = Modifier.fillMaxSize())
    }
}

@Composable
fun LivePreviewPane(
    vm: MainViewModel,
    state: MainUiState,
    isSplit: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketColors.current
    val preview = state.preview
    val context = LocalContext.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var addressText by remember(preview.currentUrl) { mutableStateOf(preview.currentUrl) }
    var menuOpen by remember { mutableStateOf(false) }
    var presetMenuOpen by remember { mutableStateOf(false) }

    LaunchedEffect(preview.reloadNonce) {
        if (preview.reloadNonce > 0L) webViewRef?.reload()
    }
    LaunchedEffect(preview.hardRefreshNonce) {
        if (preview.hardRefreshNonce > 0L) {
            webViewRef?.clearCache(true)
            webViewRef?.reload()
        }
    }

    Column(modifier = modifier.background(colors.bg)) {
        // Browser chrome toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .background(colors.pn)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PocketIconButton(
                icon = PocketIcons.Back,
                contentDescription = "Back",
                onClick = { webViewRef?.goBack() },
                enabled = canGoBack,
                size = 38.dp,
                iconSize = 16.dp,
            )
            PocketIconButton(
                icon = PocketIcons.Forward,
                contentDescription = "Forward",
                onClick = { webViewRef?.goForward() },
                enabled = canGoForward,
                size = 38.dp,
                iconSize = 16.dp,
            )
            PocketIconButton(
                icon = PocketIcons.Refresh,
                contentDescription = "Reload",
                onClick = { vm.reloadPreview() },
                size = 38.dp,
                iconSize = 15.dp,
            )

            // Address bar
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.edbg)
                    .border(1.dp, colors.ln, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                BasicTextField(
                    value = addressText,
                    onValueChange = { addressText = it },
                    singleLine = true,
                    textStyle = TextStyle(
                        color = colors.fg,
                        fontFamily = LocalMonoFontFamily.current,
                        fontSize = 11.5.sp,
                    ),
                    cursorBrush = SolidColor(colors.ac),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { vm.navigatePreview(addressText) }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(Modifier.width(4.dp))

            // Console toggle with live error count
            Box {
                PocketIconButton(
                    icon = PocketIcons.Terminal,
                    contentDescription = "Toggle preview console",
                    onClick = { vm.togglePreviewConsole() },
                    active = preview.consoleOpen,
                    size = 38.dp,
                    iconSize = 16.dp,
                )
                if (preview.errorCount > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 4.dp, end = 4.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(colors.danger)
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = preview.errorCount.coerceAtMost(99).toString(),
                            color = Color.White,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            // Device preset dropdown
            Box {
                PocketIconButton(
                    icon = PocketIcons.Layout,
                    contentDescription = "Device size preset",
                    onClick = { presetMenuOpen = true },
                    active = preview.devicePreset != PreviewDevicePreset.RESPONSIVE,
                    size = 38.dp,
                    iconSize = 16.dp,
                )
                DropdownMenu(
                    expanded = presetMenuOpen,
                    onDismissRequest = { presetMenuOpen = false },
                    containerColor = colors.pn,
                ) {
                    for (preset in PreviewDevicePreset.entries) {
                        PocketMenuItem(
                            text = preset.label,
                            onClick = {
                                presetMenuOpen = false
                                vm.setPreviewDevicePreset(preset)
                            },
                            icon = if (preview.devicePreset == preset) PocketIcons.Check else null,
                        )
                    }
                    if (preview.devicePreset != PreviewDevicePreset.RESPONSIVE) {
                        HorizontalDivider(color = colors.ln)
                        PocketMenuItem(
                            text = if (preview.rotated) "Portrait orientation" else "Rotate viewport",
                            onClick = {
                                presetMenuOpen = false
                                vm.togglePreviewRotate()
                            },
                            icon = PocketIcons.Refresh,
                        )
                    }
                }
            }

            // More preview actions
            Box {
                PocketIconButton(
                    icon = PocketIcons.More,
                    contentDescription = "Preview options",
                    onClick = { menuOpen = true },
                    active = preview.wifiShareEnabled,
                    size = 38.dp,
                    iconSize = 16.dp,
                )
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    containerColor = colors.pn,
                ) {
                    PocketMenuItem(
                        text = "Hard refresh (clear cache)",
                        onClick = { menuOpen = false; vm.hardRefreshPreview() },
                        icon = PocketIcons.Refresh,
                    )
                    PocketMenuItem(
                        text = "View page source",
                        onClick = { menuOpen = false; vm.openPreviewViewSource() },
                        icon = PocketIcons.FileCode,
                    )
                    PocketMenuItem(
                        text = "Open in external browser",
                        onClick = {
                            menuOpen = false
                            openExternalBrowser(context, preview.lanUrl ?: preview.currentUrl)
                        },
                        icon = PocketIcons.Export,
                    )
                    PocketMenuItem(
                        text = if (preview.wifiShareEnabled) "Wi-Fi sharing (on)…" else "Share on Wi-Fi…",
                        onClick = { menuOpen = false; vm.openLanShareDialog() },
                        icon = PocketIcons.Share,
                    )
                    if (state.isWide) {
                        PocketMenuItem(
                            text = if (isSplit) "Full-screen preview" else "Side-by-side split",
                            onClick = { menuOpen = false; vm.togglePreviewFullScreen() },
                            icon = if (isSplit) PocketIcons.Maximize else PocketIcons.Minimize,
                        )
                    }
                    HorizontalDivider(color = colors.ln)
                    PocketMenuItem(
                        text = "Stop preview server",
                        onClick = { menuOpen = false; vm.stopPreview() },
                        icon = PocketIcons.Stop,
                    )
                }
            }

            PocketIconButton(
                icon = PocketIcons.Close,
                contentDescription = "Hide preview",
                onClick = { vm.hidePreviewUi() },
                size = 38.dp,
                iconSize = 16.dp,
            )
        }
        HorizontalDividerLine()

        // Error or Wi-Fi sharing status strip
        preview.error?.let { err ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.dangerContainer)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = err,
                    color = colors.danger,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                PocketIconButton(
                    icon = PocketIcons.Close,
                    contentDescription = "Dismiss error",
                    onClick = { vm.clearPreviewError() },
                    size = 32.dp,
                    iconSize = 14.dp,
                )
            }
        }
        if (preview.wifiShareEnabled && preview.lanUrl != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.ac.copy(alpha = 0.14f))
                    .clickable(role = Role.Button) { vm.openLanShareDialog() }
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Wi-Fi sharing on: ${preview.lanUrl} (tap for QR / Stop)",
                    color = colors.ac,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Main preview viewport
        Box(
            modifier = Modifier
                .weight(if (preview.consoleOpen) 0.62f else 1f)
                .fillMaxWidth()
                .background(colors.pn2),
            contentAlignment = Alignment.Center,
        ) {
            PreviewViewport(
                preview = preview,
                onWebViewReady = { webViewRef = it },
                onNavState = { back, fwd, url ->
                    canGoBack = back
                    canGoForward = fwd
                    if (url != null) {
                        addressText = url
                        vm.onPreviewBrowserNavigated(url)
                    }
                },
                onBlockedNavigation = { blocked ->
                    vm.showPreviewError("Blocked external URL ($blocked). Use 'Open in external browser' for external links.")
                },
            )
        }

        if (preview.consoleOpen) {
            HorizontalDividerLine()
            PreviewConsolePanel(
                preview = preview,
                onClear = { vm.clearPreviewConsole() },
                onEval = { vm.evalPreviewJs(it) },
                onJumpToSource = { path, line -> vm.jumpToPreviewSource(path, line) },
                modifier = Modifier
                    .weight(0.38f)
                    .fillMaxWidth(),
            )
        }
    }

    if (preview.lanShareDialogOpen) {
        LanShareDialog(vm = vm, preview = preview)
    }
    if (preview.viewSourcePath != null && preview.viewSourceContent != null) {
        ViewSourceDialog(
            path = preview.viewSourcePath,
            content = preview.viewSourceContent,
            onClose = { vm.closePreviewViewSource() },
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun PreviewViewport(
    preview: PreviewState,
    onWebViewReady: (WebView?) -> Unit,
    onNavState: (canGoBack: Boolean, canGoForward: Boolean, url: String?) -> Unit,
    onBlockedNavigation: (String) -> Unit,
) {
    val colors = LocalPocketColors.current
    val preset = preview.devicePreset
    val targetW = if (preview.rotated) preset.heightDp else preset.widthDp
    val targetH = if (preview.rotated) preset.widthDp else preset.heightDp

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        val frameModifier = if (targetW != null && targetH != null) {
            val scaleW = (maxWidth.value - 16f).coerceAtLeast(120f) / targetW.toFloat()
            val scaleH = (maxHeight.value - 24f).coerceAtLeast(120f) / targetH.toFloat()
            val scale = minOf(1f, scaleW, scaleH)
            Modifier
                .width(targetW.dp)
                .height(targetH.dp)
                .graphicsLayer(scaleX = scale, scaleY = scale)
                .clip(RoundedCornerShape(8.dp))
                .border(1.dp, colors.ln, RoundedCornerShape(8.dp))
        } else {
            Modifier.fillMaxSize()
        }

        val lastLoadedUrl = remember { arrayOf("") }
        val allowedHostsState = remember { arrayOf(preview.allowedHosts()) }
        allowedHostsState[0] = preview.allowedHosts()
        val allowedPortState = remember { intArrayOf(preview.port) }
        allowedPortState[0] = preview.port

        AndroidView(
            modifier = frameModifier.background(Color.White),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    settings.setSupportZoom(true)
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.cacheMode = WebSettings.LOAD_NO_CACHE
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)

                    webChromeClient = WebChromeClient()
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val uri = request?.url ?: return true
                            val scheme = uri.scheme?.lowercase().orEmpty()
                            val host = uri.host?.lowercase().orEmpty()
                            val port = uri.port
                            val allowed = scheme == "http" &&
                                host in allowedHostsState[0] &&
                                port == allowedPortState[0]
                            if (!allowed) {
                                onBlockedNavigation(uri.toString())
                                return true
                            }
                            return false
                        }

                        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                            val scheme = request?.url?.scheme?.lowercase()
                            if (scheme == "file" || scheme == "content") {
                                return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                            }
                            return super.shouldInterceptRequest(view, request)
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            onNavState(view?.canGoBack() == true, view?.canGoForward() == true, url)
                        }
                    }

                    onWebViewReady(this)
                    if (preview.currentUrl.isNotBlank()) {
                        lastLoadedUrl[0] = preview.currentUrl
                        loadUrl(preview.currentUrl)
                    }
                }
            },
            update = { webView ->
                if (preview.currentUrl.isNotBlank() && preview.currentUrl != lastLoadedUrl[0]) {
                    lastLoadedUrl[0] = preview.currentUrl
                    webView.loadUrl(preview.currentUrl)
                }
            },
            onRelease = { webView ->
                onWebViewReady(null)
                runCatching {
                    webView.stopLoading()
                    webView.clearCache(true)
                    webView.clearHistory()
                    webView.destroy()
                }
            },
        )
    }
}

@Composable
private fun PreviewConsolePanel(
    preview: PreviewState,
    onClear: () -> Unit,
    onEval: (String) -> Unit,
    onJumpToSource: (String, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketColors.current
    var filterLevel by remember { mutableStateOf<ConsoleLevel?>(null) }
    var searchText by remember { mutableStateOf("") }
    var evalText by remember { mutableStateOf("") }
    val history = remember { mutableStateListOf<String>() }
    var historyIdx by remember { mutableIntStateOf(-1) }
    val listState = rememberLazyListState()

    val filtered = remember(preview.consoleEntries, filterLevel, searchText) {
        preview.consoleEntries.filter { entry ->
            val levelOk = filterLevel == null || entry.level == filterLevel
            val textOk = searchText.isBlank() ||
                entry.message.contains(searchText, ignoreCase = true) ||
                entry.source?.contains(searchText, ignoreCase = true) == true
            levelOk && textOk
        }
    }

    LaunchedEffect(filtered.size) {
        if (filtered.isNotEmpty()) {
            listState.scrollToItem(filtered.lastIndex)
        }
    }

    Column(modifier = modifier.background(colors.pn)) {
        // Console filter bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val connected = preview.connectedClients > 0
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background((if (connected) colors.ok else colors.dm).copy(alpha = 0.16f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = if (connected) "Live" else "Connecting",
                    color = if (connected) colors.ok else colors.dm,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            ConsoleFilterChip("All", filterLevel == null) { filterLevel = null }
            ConsoleFilterChip("Log", filterLevel == ConsoleLevel.LOG) { filterLevel = ConsoleLevel.LOG }
            ConsoleFilterChip("Info", filterLevel == ConsoleLevel.INFO) { filterLevel = ConsoleLevel.INFO }
            ConsoleFilterChip("Warn (${preview.warnCount})", filterLevel == ConsoleLevel.WARN) { filterLevel = ConsoleLevel.WARN }
            ConsoleFilterChip("Err (${preview.errorCount})", filterLevel == ConsoleLevel.ERROR) { filterLevel = ConsoleLevel.ERROR }

            Box(
                modifier = Modifier
                    .width(100.dp)
                    .height(26.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.edbg)
                    .border(1.dp, colors.ln, RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (searchText.isEmpty()) {
                    Text("Filter…", color = colors.dm, fontSize = 11.sp)
                }
                BasicTextField(
                    value = searchText,
                    onValueChange = { searchText = it },
                    singleLine = true,
                    textStyle = TextStyle(color = colors.fg, fontSize = 11.sp),
                    cursorBrush = SolidColor(colors.ac),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            PocketIconButton(
                icon = PocketIcons.Trash,
                contentDescription = "Clear console",
                onClick = onClear,
                size = 32.dp,
                iconSize = 14.dp,
            )
        }
        HorizontalDividerLine()

        // Entries list
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(colors.edbg)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (filtered.isEmpty()) {
                item {
                    Text(
                        text = "Console output, JS errors, and failed fetch requests appear here.",
                        color = colors.dm,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(8.dp),
                    )
                }
            }
            items(filtered, key = { it.id }) { entry ->
                ConsoleEntryRow(entry = entry, onJumpToSource = onJumpToSource)
            }
        }

        HorizontalDividerLine()

        // Eval input bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .background(colors.pn)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = ">",
                color = colors.ac,
                fontFamily = LocalMonoFontFamily.current,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (evalText.isEmpty()) {
                    Text(
                        text = "Evaluate JS in page…",
                        color = colors.dm,
                        fontFamily = LocalMonoFontFamily.current,
                        fontSize = 12.sp,
                    )
                }
                BasicTextField(
                    value = evalText,
                    onValueChange = { evalText = it },
                    singleLine = true,
                    textStyle = TextStyle(
                        color = colors.fg,
                        fontFamily = LocalMonoFontFamily.current,
                        fontSize = 12.sp,
                    ),
                    cursorBrush = SolidColor(colors.ac),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (evalText.isNotBlank()) {
                                history.add(evalText)
                                historyIdx = -1
                                onEval(evalText)
                                evalText = ""
                            }
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (history.isNotEmpty()) {
                PocketIconButton(
                    icon = PocketIcons.ChevronUp,
                    contentDescription = "Previous command",
                    onClick = {
                        historyIdx = if (historyIdx < 0) history.lastIndex else (historyIdx - 1).coerceAtLeast(0)
                        evalText = history[historyIdx]
                    },
                    size = 32.dp,
                    iconSize = 14.dp,
                )
            }
            PocketIconButton(
                icon = PocketIcons.Play,
                contentDescription = "Run JS expression",
                onClick = {
                    if (evalText.isNotBlank()) {
                        history.add(evalText)
                        historyIdx = -1
                        onEval(evalText)
                        evalText = ""
                    }
                },
                enabled = evalText.isNotBlank(),
                size = 34.dp,
                iconSize = 14.dp,
            )
        }
    }
}

@Composable
private fun ConsoleFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalPocketColors.current
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) colors.ac.copy(alpha = 0.18f) else colors.bg)
            .border(1.dp, if (selected) colors.ac else colors.ln, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 3.dp),
    ) {
        Text(
            text = label,
            color = if (selected) colors.ac else colors.dm,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun ConsoleEntryRow(
    entry: PreviewConsoleEntry,
    onJumpToSource: (String, Int) -> Unit,
) {
    val colors = LocalPocketColors.current
    val accent = when (entry.level) {
        ConsoleLevel.ERROR -> colors.danger
        ConsoleLevel.WARN -> Color(0xFFE0A458)
        ConsoleLevel.INFO -> colors.ac
        ConsoleLevel.RESULT -> colors.ok
        ConsoleLevel.LOG, ConsoleLevel.DEBUG -> colors.fg
    }
    val canJump = !entry.source.isNullOrBlank() && entry.line != null
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(if (entry.level == ConsoleLevel.ERROR) colors.dangerContainer else colors.pn)
            .then(
                if (canJump) {
                    Modifier.clickable(role = Role.Button) {
                        onJumpToSource(entry.source!!, entry.line!!)
                    }
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = entry.message,
            color = accent,
            fontFamily = LocalMonoFontFamily.current,
            fontSize = 11.5.sp,
            lineHeight = 15.sp,
        )
        if (canJump) {
            Text(
                text = "${entry.source}:${entry.line}" + (entry.col?.let { ":$it" } ?: "") + " · tap to open",
                color = colors.ac,
                fontFamily = LocalMonoFontFamily.current,
                fontSize = 10.5.sp,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LanShareDialog(vm: MainViewModel, preview: PreviewState) {
    val colors = LocalPocketColors.current
    val context = LocalContext.current
    OverlayFrame(
        title = "Share preview on Wi-Fi",
        onClose = { vm.closeLanShareDialog() },
        maxWidth = 460.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Anyone on the same Wi-Fi network can open and view your project files read-only while sharing is on. Off by default and stops automatically when preview stops.",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
            )
            PocketSwitchRow(
                title = "Share on local Wi-Fi",
                checked = preview.wifiShareEnabled,
                onCheckedChange = { vm.requestWifiShareWithAd(it) },
                subtitle = if (preview.wifiShareEnabled && preview.lanUrl != null) {
                    "Active on your Wi-Fi network"
                } else {
                    "Local device only (127.0.0.1)"
                },
            )
            val lanUrl = preview.lanUrl
            if (preview.wifiShareEnabled && lanUrl != null) {
                val matrix = remember(lanUrl) { runCatching { QrCodeGenerator.generate(lanUrl) }.getOrNull() }
                if (matrix != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White)
                            .padding(14.dp),
                    ) {
                        Canvas(modifier = Modifier.size(184.dp)) {
                            val cell = size.width / matrix.size.toFloat()
                            for (y in 0 until matrix.size) {
                                for (x in 0 until matrix.size) {
                                    if (matrix.get(x, y)) {
                                        drawRect(
                                            color = Color.Black,
                                            topLeft = Offset(x * cell, y * cell),
                                            size = Size(cell + 0.5f, cell + 0.5f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Text(
                    text = lanUrl,
                    color = colors.ac,
                    fontFamily = LocalMonoFontFamily.current,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    PocketButton(
                        text = "Copy URL",
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("Preview URL", lanUrl))
                            vm.showPreviewError("Copied $lanUrl")
                        },
                        primary = true,
                        height = 40.dp,
                        leadingIcon = PocketIcons.Copy,
                    )
                    PocketButton(
                        text = "Stop sharing",
                        onClick = { vm.setPreviewWifiShare(false) },
                        destructive = true,
                        height = 40.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun ViewSourceDialog(path: String, content: String, onClose: () -> Unit) {
    val colors = LocalPocketColors.current
    OverlayFrame(title = "Source · $path", onClose = onClose, maxWidth = 640.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 240.dp, max = 520.dp)
                .verticalScroll(rememberScrollState())
                .horizontalScroll(rememberScrollState())
                .background(colors.edbg)
                .padding(14.dp),
        ) {
            Text(
                text = content,
                color = colors.fg,
                fontFamily = LocalMonoFontFamily.current,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
        }
    }
}

internal fun openExternalBrowser(context: Context, url: String) {
    if (url.isBlank()) return
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
