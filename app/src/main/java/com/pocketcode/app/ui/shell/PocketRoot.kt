package com.pocketcode.app.ui.shell

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketcode.app.ui.MainUiState
import com.pocketcode.app.ui.MainViewModel
import com.pocketcode.app.ui.Overlay
import com.pocketcode.app.ui.Panel
import com.pocketcode.app.ui.dialogs.AdPassDialog
import com.pocketcode.app.ui.dialogs.CodeCoinsDialog
import com.pocketcode.app.ui.dialogs.ConfirmDeleteOverlay
import com.pocketcode.app.ui.dialogs.ConflictDialog
import com.pocketcode.app.ui.dialogs.ImportConflictDialog
import com.pocketcode.app.ui.dialogs.InputOverlay
import com.pocketcode.app.ui.dialogs.PocketBanners
import com.pocketcode.app.ui.designer.SwingDesignerScreen
import com.pocketcode.app.ui.editor.EditorPane
import com.pocketcode.app.ui.editor.MarkdownPreviewFullScreen
import com.pocketcode.app.ui.files.FileTreePanel
import com.pocketcode.app.ui.panels.CompletionOverlay
import com.pocketcode.app.ui.panels.PanelBody
import com.pocketcode.app.ui.panels.SqlWorkspaceScreen
import com.pocketcode.app.ui.preview.LivePreviewFullScreen
import com.pocketcode.app.ui.search.GoToLineOverlay
import com.pocketcode.app.ui.search.QuickOpenOverlay
import com.pocketcode.app.ui.search.SearchEverywhereOverlay
import com.pocketcode.app.ui.settings.KeyBarSettingsOverlay
import com.pocketcode.app.ui.settings.OnlineConsentDialog
import com.pocketcode.app.ui.settings.RuntimesOverlay
import com.pocketcode.app.ui.settings.SettingsOverlay
import com.pocketcode.app.ui.settings.ThemeCustomizerOverlay
import com.pocketcode.app.ui.settings.ShortcutsOverlay
import com.pocketcode.app.ui.tools.CssToolsOverlay
import com.pocketcode.app.ui.theme.HorizontalDividerLine
import com.pocketcode.app.ui.theme.LocalPocketColors
import com.pocketcode.app.ui.theme.PocketDimens
import com.pocketcode.app.ui.theme.PocketIconButton
import com.pocketcode.app.ui.theme.PocketIcons
import com.pocketcode.app.ui.theme.PocketTheme
import com.pocketcode.app.ui.welcome.WelcomeScreen

/**
 * App root: theme, SAF folder picker launcher, adaptive shell and overlays.
 *
 * Shell rules (docs/NATIVE_MIGRATION.md §3.4):
 * - Compact (< 600 dp): drawer for project files, bottom bar for the six
 *   panels (bottom sheets), floating Run for HTML files.
 * - Wide (>= 600 dp, includes landscape phones): persistent tool rail with a
 *   docked sidebar.
 * - IME visible: bottom bar and FAB animate out; the key bar sits above the
 *   keyboard via `imePadding()`.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PocketRoot(vm: MainViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val configuration = LocalConfiguration.current
    val wide = configuration.screenWidthDp >= 600
    LaunchedEffect(wide) { vm.setWideLayout(wide) }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        vm.onFolderPicked(uri)
    }
    val importFilesPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        vm.onImportFilesPicked(uris)
    }
    val importZipPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        vm.onImportZipPicked(uri)
    }
    val zipExportPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        vm.onZipExportPicked(uri)
    }
    LaunchedEffect(Unit) {
        vm.folderPickerRequests.collect {
            runCatching { folderPicker.launch(null) }
        }
    }
    LaunchedEffect(Unit) {
        vm.importFilesRequests.collect {
            runCatching { importFilesPicker.launch(arrayOf("*/*")) }
        }
    }
    LaunchedEffect(Unit) {
        vm.importZipRequests.collect {
            runCatching {
                importZipPicker.launch(
                    arrayOf(
                        "application/zip",
                        "application/x-zip-compressed",
                        "application/x-zip",
                        "application/octet-stream",
                    ),
                )
            }
        }
    }
    LaunchedEffect(Unit) {
        vm.zipExportRequests.collect { request ->
            runCatching { zipExportPicker.launch(request.suggestedName) }
        }
    }

    val consumesBack = state.ads.coinPromptOpen ||
        state.ads.promptFeature != null ||
        state.importConflict != null ||
        state.onlineConsentPrompt ||
        state.overlay != null ||
        state.conflict != null ||
        state.preview.visible ||
        state.markdownPreview != null ||
        state.selectedPaths.isNotEmpty() ||
        state.find.visible ||
        state.drawerOpen ||
        state.activePanel != null ||
        state.sidebarTool != null
    BackHandler(enabled = consumesBack) { vm.handleEscape() }

    PocketTheme(
        mode = state.settings.theme,
        largeText = state.settings.largeText,
        customTheme = state.settings.customTheme,
        classicUi = state.settings.classicUi,
    ) {
        val colors = LocalPocketColors.current
        val imeVisible = WindowInsets.isImeVisible
        Box(
            Modifier
                .fillMaxSize()
                .background(colors.bg),
        ) {
            if (state.project == null) {
                WelcomePane(vm, state)
            } else if (state.isWide) {
                WideShell(vm, state, imeVisible)
            } else {
                CompactShell(vm, state, imeVisible)
            }
            if (state.preview.visible && (state.preview.fullScreen || !state.isWide)) {
                LivePreviewFullScreen(vm, state, Modifier.fillMaxSize())
            }
            val preview = state.markdownPreview
            if (preview != null && (preview.fullScreen || !state.isWide)) {
                MarkdownPreviewFullScreen(vm, state, preview, Modifier.fillMaxSize())
            }
            OverlayHost(vm, state)
            if (state.onlineConsentPrompt) OnlineConsentDialog(vm, state)
            if (state.ads.promptFeature != null) AdPassDialog(vm, state)
            if (state.ads.coinPromptOpen) CodeCoinsDialog(vm, state)
            ConflictDialog(vm, state)
            ImportConflictDialog(vm, state)
            CompletionOverlay(vm, state)
        }
    }
}

@Composable
private fun WelcomePane(vm: MainViewModel, state: MainUiState) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        PocketBanners(vm, state)
        WelcomeScreen(
            state = state,
            onOpenFolder = { vm.requestOpenFolderPicker() },
            onOpenRecent = { uri -> vm.openRecent(uri) },
            onRemoveRecent = { uri -> vm.removeRecent(uri) },
            onTogglePinned = { uri, _, _ -> vm.togglePinnedWelcome(uri) },
            onRemovePinned = { id -> vm.removePinned(id) },
            onOpenSettings = { vm.openSettings() },
            onOpenShortcuts = { vm.openShortcuts() },
            onToggleTheme = { vm.toggleTheme() },
            onNewProject = { vm.openNewProjectDialog() },
            onOpenCodeCoins = { vm.openCodeCoinsPrompt() },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun CompactShell(vm: MainViewModel, state: MainUiState, imeVisible: Boolean) {
    val colors = LocalPocketColors.current
    val drawerState = rememberDrawerState(DrawerValue.Closed)

    LaunchedEffect(state.drawerOpen) {
        if (state.drawerOpen) {
            if (drawerState.isClosed) drawerState.open()
        } else if (drawerState.isOpen) {
            drawerState.close()
        }
    }
    LaunchedEffect(drawerState.currentValue) {
        if (drawerState.currentValue == DrawerValue.Closed && state.drawerOpen) {
            vm.setDrawerOpen(false)
        }
    }

    val canSwipeOpenDrawer = !imeVisible &&
        !state.drawerOpen &&
        !drawerState.isOpen &&
        state.activePanel == null &&
        state.overlay == null &&
        state.conflict == null &&
        state.importConflict == null &&
        !state.preview.visible &&
        state.markdownPreview == null

    Box(Modifier.fillMaxSize()) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            // Material 3's built-in drawer drag listens across the full screen width, which
            // hijacks code scrolling in Sora. Keep it active only to close an open drawer, and
            // require a deliberate left-edge horizontal swipe to open.
            gesturesEnabled = state.drawerOpen || drawerState.isOpen,
            scrimColor = Color.Black.copy(alpha = 0.42f),
            drawerContent = {
                ModalDrawerSheet(
                    modifier = Modifier.width(PocketDimens.DrawerWidth).fillMaxHeight(),
                    drawerShape = RoundedCornerShape(topEnd = 18.dp, bottomEnd = 18.dp),
                    drawerContainerColor = colors.pn,
                    drawerContentColor = colors.fg,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .padding(top = 4.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .padding(start = 14.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Project files",
                                color = colors.fg,
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f),
                            )
                            PocketIconButton(
                                icon = PocketIcons.Close,
                                contentDescription = "Close project files",
                                onClick = { vm.setDrawerOpen(false) },
                                size = 40.dp,
                                iconSize = 16.dp,
                            )
                        }
                        HorizontalDividerLine()
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            FileTreePanel(vm, state)
                        }
                    }
                }
            },
        ) {
            CompactContent(
                vm = vm,
                state = state,
                imeVisible = imeVisible,
                canSwipeOpenDrawer = canSwipeOpenDrawer,
            )
        }

        val isHtml = state.tabs.isNotEmpty() &&
            state.activePath?.let { isHtmlPath(it) } == true
        AnimatedVisibility(
            visible = !imeVisible && isHtml,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 16.dp, bottom = PocketDimens.BottomBarHeight + 16.dp),
        ) {
            CompactRunFab(onClick = { vm.runRequested() })
        }

        val activePanel = state.activePanel
        if (activePanel != null && state.activePanel != Panel.FILES) {
            PanelSheet(vm, state, activePanel)
        }
    }
}

@Composable
private fun CompactContent(
    vm: MainViewModel,
    state: MainUiState,
    imeVisible: Boolean,
    canSwipeOpenDrawer: Boolean,
) {
    val colors = LocalPocketColors.current
    val density = LocalDensity.current
    val touchSlopPx = LocalViewConfiguration.current.touchSlop
    val edgeWidthPx = with(density) { DrawerEdgeSwipe.EDGE_WIDTH_DP.dp.toPx() }
    val triggerDistancePx = with(density) { DrawerEdgeSwipe.TRIGGER_DISTANCE_DP.dp.toPx() }
    val edgeSwipeModifier = if (canSwipeOpenDrawer) {
        Modifier.pointerInput(vm, edgeWidthPx, triggerDistancePx, touchSlopPx) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val startX = down.position.x
                val startY = down.position.y
                if (startX > edgeWidthPx) return@awaitEachGesture
                val pointerId = down.id
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.size > 1) break
                    val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                    if (!change.pressed) break
                    val dx = change.position.x - startX
                    val dy = change.position.y - startY
                    when (DrawerEdgeSwipe.evaluate(startX, dx, dy, edgeWidthPx, triggerDistancePx, touchSlopPx)) {
                        DrawerEdgeSwipe.Decision.IGNORE -> break
                        DrawerEdgeSwipe.Decision.OPEN -> {
                            change.consume()
                            vm.setDrawerOpen(true)
                            break
                        }
                        DrawerEdgeSwipe.Decision.TRACKING -> Unit
                    }
                }
            }
        }
    } else {
        Modifier
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(colors.bg)
            .statusBarsPadding()
            .then(edgeSwipeModifier),
    ) {
        PocketHeader(vm, state, isWide = false)
        PocketBanners(vm, state)
        Column(Modifier.weight(1f).fillMaxWidth()) {
            if (state.activeTab != null) {
                PocketTabs(vm, state)
                PocketBreadcrumbs(vm, state)
            }
            if (colors.classicUi) {
                EditorPane(vm, state, Modifier.weight(1f).fillMaxWidth())
            } else {
                val wellShape = RoundedCornerShape(14.dp)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = if (imeVisible) 2.dp else 6.dp)
                        .clip(wellShape)
                        .background(colors.edbg)
                        .border(1.dp, colors.ln, wellShape),
                ) {
                    EditorPane(vm, state, Modifier.fillMaxSize())
                }
            }
        }
        PocketKeyBarColumn(vm, state, imeVisible)
        AnimatedVisibility(
            visible = !imeVisible,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
        ) {
            PocketBottomBar(vm, state)
        }
    }
}

@Composable
private fun WideShell(vm: MainViewModel, state: MainUiState, imeVisible: Boolean) {
    val colors = LocalPocketColors.current
    val bottomInsets = if (imeVisible) Modifier else Modifier.navigationBarsPadding()
    Column(Modifier.fillMaxSize().background(colors.bg).statusBarsPadding()) {
        PocketHeader(vm, state, isWide = true)
        PocketBanners(vm, state)
        Row(Modifier.weight(1f).fillMaxWidth()) {
            Box(Modifier.fillMaxHeight().then(bottomInsets)) {
                PocketWideRail(vm, state)
            }
            if (state.sidebarTool != null) {
                Box(Modifier.fillMaxHeight().then(bottomInsets)) {
                    PocketSidebar(vm, state, PocketDimens.SidebarWidth)
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .then(bottomInsets),
            ) {
                if (state.activeTab != null) {
                    PocketTabs(vm, state)
                    PocketBreadcrumbs(vm, state)
                }
                if (colors.classicUi) {
                    EditorPane(vm, state, Modifier.weight(1f).fillMaxWidth())
                } else {
                    val wellShape = RoundedCornerShape(14.dp)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .clip(wellShape)
                            .background(colors.edbg)
                            .border(1.dp, colors.ln, wellShape),
                    ) {
                        EditorPane(vm, state, Modifier.fillMaxSize())
                    }
                }
                PocketKeyBarColumn(vm, state, imeVisible)
            }
        }
    }
}

@Composable
private fun CompactRunFab(onClick: () -> Unit) {
    val colors = LocalPocketColors.current
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .height(52.dp)
            .clip(shape)
            .background(Brush.linearGradient(listOf(colors.run, colors.runEnd)))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Run" }
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = PocketIcons.Play,
            contentDescription = null,
            tint = colors.onRun,
            modifier = Modifier.size(19.dp),
        )
        Text(
            text = "Run",
            color = colors.onRun,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

private fun isHtmlPath(path: String): Boolean {
    val lower = path.lowercase()
    return lower.endsWith(".html") || lower.endsWith(".htm")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PanelSheet(vm: MainViewModel, state: MainUiState, panel: Panel) {
    val colors = LocalPocketColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = { vm.closeBottomPanel() },
        sheetState = sheetState,
        containerColor = colors.pn,
        contentColor = colors.fg,
        scrimColor = Color.Black.copy(alpha = 0.42f),
        dragHandle = {
            Box(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 36.dp, height = 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(colors.ln2),
                )
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .imePadding()
                .navigationBarsPadding()
                .fillMaxHeight(0.78f),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = sheetTitle(panel),
                    color = colors.fg,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                PocketIconButton(
                    icon = PocketIcons.Close,
                    contentDescription = "Close ${panel.label}",
                    onClick = { vm.closeBottomPanel() },
                    size = 40.dp,
                    iconSize = 16.dp,
                )
            }
            HorizontalDividerLine()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                PanelBody(panel, vm, state)
            }
        }
    }
}

private fun sheetTitle(panel: Panel): String = when (panel) {
    Panel.FILES -> "Project files"
    Panel.RECENT -> "Recent projects"
    Panel.SEARCH -> "Find in Files"
    Panel.STRUCTURE -> "Structure"
    Panel.OUTPUT -> "Output"
    Panel.TERMINAL -> "Terminal"
    Panel.PROBLEMS -> "Problems"
}

@Composable
private fun OverlayHost(vm: MainViewModel, state: MainUiState) {
    when (val overlay = state.overlay) {
        Overlay.QuickOpen -> QuickOpenOverlay(vm, state)
        Overlay.SearchEverywhere -> SearchEverywhereOverlay(vm, state)
        Overlay.GoToLine -> GoToLineOverlay(vm, state)
        Overlay.Shortcuts -> ShortcutsOverlay(vm, state)
        Overlay.KeyBarSettings -> KeyBarSettingsOverlay(vm, state)
        Overlay.Settings -> SettingsOverlay(vm, state)
        Overlay.ThemeCustomizer -> ThemeCustomizerOverlay(vm, state)
        Overlay.Runtimes -> RuntimesOverlay(vm, state)
        Overlay.CssTools -> CssToolsOverlay(vm, state)
        Overlay.SqlWorkspace -> SqlWorkspaceScreen(vm, state)
        is Overlay.SwingDesigner -> SwingDesignerScreen(vm, state, overlay.path, overlay.form)
        is Overlay.Input -> InputOverlay(vm, overlay)
        is Overlay.ConfirmDelete -> ConfirmDeleteOverlay(vm, state, overlay)
        null -> Unit
    }
}
