package com.pocketcode.app.ui.editor

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.pocketcode.app.data.settings.ThemeMode
import com.pocketcode.app.data.workspace.MarkdownLinks
import com.pocketcode.app.ui.MainUiState
import com.pocketcode.app.ui.MainViewModel
import com.pocketcode.app.ui.MarkdownPreviewUi
import com.pocketcode.app.ui.dialogs.PocketBanners
import com.pocketcode.app.ui.theme.HorizontalDividerLine
import com.pocketcode.app.ui.theme.LocalMonoFontFamily
import com.pocketcode.app.ui.theme.LocalPocketColors
import com.pocketcode.app.ui.theme.PocketIconButton
import com.pocketcode.app.ui.theme.PocketIcons

/**
 * Side-by-side Markdown preview pane (wide layouts). The WebView has
 * JavaScript disabled; internal links are routed back through the ViewModel
 * and workspace images load from the project mirror via file URLs.
 */
@Composable
fun MarkdownPreviewPane(
    vm: MainViewModel,
    state: MainUiState,
    preview: MarkdownPreviewUi,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketColors.current
    Column(modifier.background(colors.bg)) {
        MarkdownPreviewHeader(vm, state, preview)
        HorizontalDividerLine()
        MarkdownPreviewWebView(
            vm = vm,
            state = state,
            preview = preview,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
    }
}

/** Full-screen Markdown preview (phones, or expanded on wide layouts). */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun MarkdownPreviewFullScreen(
    vm: MainViewModel,
    state: MainUiState,
    preview: MarkdownPreviewUi,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketColors.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(preview.path) {
        keyboard?.hide()
    }
    Column(modifier.fillMaxSize().background(colors.bg)) {
        Column(Modifier.fillMaxWidth().background(colors.pn).statusBarsPadding()) {
            MarkdownPreviewHeader(vm, state, preview)
            HorizontalDividerLine()
        }
        PocketBanners(vm, state)
        MarkdownPreviewWebView(
            vm = vm,
            state = state,
            preview = preview,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .navigationBarsPadding(),
        )
    }
}

@Composable
private fun MarkdownPreviewHeader(
    vm: MainViewModel,
    state: MainUiState,
    preview: MarkdownPreviewUi,
) {
    val colors = LocalPocketColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .background(colors.pn)
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = PocketIcons.Eye,
            contentDescription = null,
            tint = colors.ac,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = preview.path,
            color = colors.fg,
            fontFamily = LocalMonoFontFamily.current,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (state.isWide) {
            PocketIconButton(
                icon = if (preview.fullScreen) PocketIcons.Minimize else PocketIcons.Maximize,
                contentDescription = if (preview.fullScreen) "Split preview" else "Full screen preview",
                onClick = { vm.setMarkdownFullScreen(!preview.fullScreen) },
                size = 40.dp,
                iconSize = 17.dp,
            )
        }
        PocketIconButton(
            icon = PocketIcons.Close,
            contentDescription = "Close preview",
            onClick = { vm.closeMarkdownPreview() },
            size = 40.dp,
            iconSize = 16.dp,
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun MarkdownPreviewWebView(
    vm: MainViewModel,
    state: MainUiState,
    preview: MarkdownPreviewUi,
    modifier: Modifier = Modifier,
) {
    val latestPreview = rememberUpdatedState(preview)
    val lastKey = remember { arrayOf("") }
    val lastPath = remember { arrayOf("") }
    val pendingScroll = remember { intArrayOf(0) }
    val dark = state.settings.theme == ThemeMode.DARCULA
    val largeText = state.settings.largeText
    val background = android.graphics.Color.parseColor(if (dark) "#1E1F22" else "#FFFFFF")
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                setBackgroundColor(background)
                settings.javaScriptEnabled = false
                settings.domStorageEnabled = false
                settings.allowFileAccess = true
                settings.allowContentAccess = false
                @Suppress("DEPRECATION")
                settings.allowFileAccessFromFileURLs = true
                @Suppress("DEPRECATION")
                settings.allowUniversalAccessFromFileURLs = false
                settings.loadsImagesAutomatically = true
                settings.blockNetworkImage = false
                settings.setSupportZoom(true)
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val req = request ?: return false
                        val url = req.url?.toString() ?: return false
                        return handlePreviewUrl(url, latestPreview.value, vm)
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        val target = view ?: return
                        val y = pendingScroll[0]
                        if (y > 0) {
                            pendingScroll[0] = 0
                            target.post { target.scrollTo(0, y) }
                        }
                    }
                }
            }
        },
        update = { view ->
            view.setBackgroundColor(background)
            view.settings.textZoom = if (largeText) 115 else 100
            val key = preview.baseUrl + "\u0000" + preview.html
            if (key != lastKey[0]) {
                lastKey[0] = key
                if (lastPath[0] != preview.path) {
                    lastPath[0] = preview.path
                    pendingScroll[0] = 0
                } else {
                    pendingScroll[0] = view.scrollY
                }
                val html = preview.html.ifEmpty { "<html><body></body></html>" }
                view.loadDataWithBaseURL(preview.baseUrl, html, "text/html", "utf-8", null)
            }
        },
        onRelease = { view ->
            view.stopLoading()
            view.destroy()
        },
    )
}

private fun handlePreviewUrl(url: String, preview: MarkdownPreviewUi, vm: MainViewModel): Boolean {
    return when {
        url.startsWith(MarkdownLinks.OPEN_SCHEME, ignoreCase = true) -> {
            MarkdownLinks.decodeOpenUrl(url)?.let { vm.openPreviewWorkspacePath(it) }
            true
        }
        url.startsWith("file:") -> !isSameDocumentAnchor(url, preview.baseUrl)
        url.startsWith("about:") -> !isSameDocumentAnchor(url, preview.baseUrl)
        url.startsWith("data:") ||
            url.startsWith("javascript:", ignoreCase = true) ||
            url.startsWith("content:") ||
            url.startsWith("blob:") -> true
        else -> {
            vm.handleMarkdownLink(url)
            true
        }
    }
}

/** Allows `#heading` navigation inside the loaded document and blocks file navigation. */
private fun isSameDocumentAnchor(url: String, baseUrl: String): Boolean {
    val hash = url.indexOf('#')
    if (hash < 0) return false
    val prefix = url.substring(0, hash)
    val baseNoSlash = baseUrl.trimEnd('/')
    return prefix.isEmpty() || prefix == "about:blank" || prefix == baseUrl || prefix == baseNoSlash
}
