package com.pocketcode.app.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pocketcode.app.data.update.UpdatePhase
import com.pocketcode.app.data.workspace.MarkdownLinks
import com.pocketcode.app.ui.MainUiState
import com.pocketcode.app.ui.MainViewModel
import com.pocketcode.app.ui.Panel
import com.pocketcode.app.ui.WideTool
import com.pocketcode.app.ui.theme.LocalPocketColors
import com.pocketcode.app.ui.theme.PocketIconButton
import com.pocketcode.app.ui.theme.PocketIcons
import com.pocketcode.app.ui.theme.PocketMenuItem

@Composable
fun PocketHeader(vm: MainViewModel, state: MainUiState, isWide: Boolean) {
    val colors = LocalPocketColors.current
    val project = state.project ?: return
    val tab = state.activeTab
    val hasTab = tab != null
    var projectMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    val panelOpen = if (isWide) state.sidebarTool == WideTool.PROJECT else state.drawerOpen

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.pn)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(start = 2.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PocketIconButton(
                icon = PocketIcons.Menu,
                contentDescription = "Project files",
                onClick = { vm.openBottomPanel(Panel.FILES) },
                active = panelOpen,
                size = 44.dp,
            )
            Box(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button) { projectMenu = true }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(if (colors.classicUi) 24.dp else 26.dp)
                            .clip(RoundedCornerShape(if (colors.classicUi) 4.dp else 8.dp))
                            .background(colors.ac),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = PocketIcons.Folder,
                            contentDescription = null,
                            tint = colors.onAccent,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f, fill = false)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = project.name,
                                color = colors.fg,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Icon(
                                imageVector = PocketIcons.ChevronDown,
                                contentDescription = null,
                                tint = colors.dm,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                        val statusText = state.statusText
                        val statusColor = when (statusText) {
                            "Saved" -> colors.ok
                            "Unsaved", "Save failed" -> colors.danger
                            "Saving...", "Opening...", "Saved locally (folder offline)" -> colors.dm
                            else -> colors.dm
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (statusText.isNotEmpty()) {
                                Text(
                                    text = statusText,
                                    color = statusColor,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (statusText.isNotEmpty() && tab != null) {
                                Text(
                                    text = " · ",
                                    color = colors.dm,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                )
                            }
                            if (tab != null) {
                                Text(
                                    text = tab.languageName,
                                    color = colors.dm,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                DropdownMenu(
                    expanded = projectMenu,
                    onDismissRequest = { projectMenu = false },
                    containerColor = colors.pn,
                ) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                        Text(
                            text = project.name,
                            color = colors.fg,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Workspace",
                            color = colors.dm,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    PocketMenuItem("Open folder…", {
                        projectMenu = false
                        vm.requestOpenFolderPicker()
                    }, icon = PocketIcons.FolderOpen)
                    PocketMenuItem("Import files…", {
                        projectMenu = false
                        vm.requestImportFiles()
                    }, icon = PocketIcons.Import)
                    PocketMenuItem("Import ZIP…", {
                        projectMenu = false
                        vm.requestImportZip()
                    }, icon = PocketIcons.Archive)
                    PocketMenuItem("Export project as ZIP…", {
                        projectMenu = false
                        vm.requestExportZip("")
                    }, icon = PocketIcons.Export)
                    HorizontalDivider(color = colors.ln)
                    PocketMenuItem(
                        text = if (state.projectPinned) "Unpin project" else "Pin project",
                        onClick = {
                            projectMenu = false
                            vm.togglePinnedCurrentProject()
                        },
                        icon = PocketIcons.Star,
                    )
                    PocketMenuItem("Close project", {
                        projectMenu = false
                        vm.closeProject()
                    }, icon = PocketIcons.Close)
                    val otherRecents = state.settings.recents.filter { it.uri != project.uri }
                    if (otherRecents.isNotEmpty()) {
                        HorizontalDivider(color = colors.ln)
                        Text(
                            text = "RECENT",
                            color = colors.dm,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(start = 14.dp, top = 8.dp, bottom = 2.dp),
                        )
                        otherRecents.forEach { recent ->
                            PocketMenuItem(
                                text = recent.name.ifEmpty { "Project" },
                                onClick = {
                                    projectMenu = false
                                    vm.openRecent(recent.uri)
                                },
                                icon = PocketIcons.History,
                            )
                        }
                    }
                }
            }

            if (isWide) {
                PocketIconButton(
                    icon = PocketIcons.Warning,
                    contentDescription = "Problems",
                    onClick = { vm.openBottomPanel(Panel.PROBLEMS) },
                    active = state.sidebarTool == WideTool.PROBLEMS,
                    size = 44.dp,
                )
            }
            PocketIconButton(
                icon = PocketIcons.Eye,
                contentDescription = if (state.preview.running) "Live Preview (running)" else "Live Preview",
                onClick = { vm.runAppPreview() },
                active = state.preview.running,
                size = 44.dp,
            )
            PocketIconButton(
                icon = PocketIcons.Search,
                contentDescription = "Find in file",
                onClick = { if (hasTab) vm.openFindInFile(false) },
                enabled = hasTab,
                active = state.find.visible,
                size = 44.dp,
            )
            HeaderRunButton(
                compact = !isWide,
                enabled = hasTab,
                onClick = { vm.runRequested() },
            )
            Box {
                val update = state.update
                val updateRelease = update.release
                PocketIconButton(
                    icon = PocketIcons.More,
                    contentDescription = "More actions",
                    onClick = { moreMenu = true },
                    active = updateRelease != null && update.phase != UpdatePhase.INSTALLING,
                    size = 44.dp,
                )
                DropdownMenu(
                    expanded = moreMenu,
                    onDismissRequest = { moreMenu = false },
                    containerColor = colors.pn,
                ) {
                    val close = { moreMenu = false }
                    val markdown = tab != null && MarkdownLinks.hasMarkdownExtension(tab.path)
                    if (updateRelease != null && update.phase != UpdatePhase.INSTALLING) {
                        val updateSubtitle = when (update.phase) {
                            UpdatePhase.AVAILABLE -> "Download available"
                            UpdatePhase.DOWNLOADING -> "Downloading… ${update.percent}%"
                            UpdatePhase.VERIFYING -> "Verifying download…"
                            UpdatePhase.READY -> "Ready to install"
                            UpdatePhase.NEEDS_PERMISSION -> "Install permission needed"
                            UpdatePhase.MANUAL_REQUIRED -> "Manual install needed"
                            UpdatePhase.FAILED -> "Update failed — tap for details"
                            else -> null
                        }
                        PocketMenuItem(
                            text = "Update to ${updateRelease.displayVersion}…",
                            onClick = { close(); vm.openSettings() },
                            icon = PocketIcons.Download,
                            subtitle = updateSubtitle,
                        )
                        HorizontalDivider(color = colors.ln)
                    }
                    PocketMenuItem("Save all", { close(); vm.saveAllNow() }, icon = PocketIcons.Save, subtitle = "Ctrl+S")
                    if (hasTab) {
                        PocketMenuItem(
                            text = "Share file…",
                            onClick = { close(); vm.shareCurrentFile() },
                            icon = PocketIcons.Share,
                        )
                    }
                    if (markdown) {
                        PocketMenuItem(
                            text = if (state.markdownPreview?.path == tab?.path) "Close Markdown preview" else "Preview Markdown",
                            onClick = { close(); vm.toggleMarkdownPreview() },
                            icon = PocketIcons.Eye,
                        )
                    }
                    PocketMenuItem(
                        text = if (state.preview.running) "Open Live Preview" else "Live Preview (Run app)",
                        onClick = { close(); vm.runAppPreview() },
                        icon = PocketIcons.Eye,
                    )
                    if (tab != null && (tab.path.endsWith(".html", true) || tab.path.endsWith(".htm", true))) {
                        PocketMenuItem(
                            text = "Preview current file",
                            onClick = { close(); vm.runCurrentFilePreview() },
                            icon = PocketIcons.Play,
                        )
                    }
                    PocketMenuItem(
                        text = "Open preview in browser",
                        onClick = { close(); vm.openPreviewInBrowser() },
                        icon = PocketIcons.Export,
                    )
                    if (state.preview.running) {
                        PocketMenuItem(
                            text = "Stop preview server",
                            onClick = { close(); vm.stopPreview() },
                            icon = PocketIcons.Stop,
                        )
                    }
                    PocketMenuItem("Find in file", { close(); vm.openFindInFile(false) }, icon = PocketIcons.Search, subtitle = "Ctrl+F", enabled = hasTab)
                    PocketMenuItem("Find in files", { close(); vm.openFindInFiles(false) }, icon = PocketIcons.FolderOpen, subtitle = "Ctrl+Shift+F")
                    PocketMenuItem("Replace in project", { close(); vm.openFindInFiles(true) }, icon = PocketIcons.Edit, subtitle = "Ctrl+Shift+H")
                    PocketMenuItem("Go to line…", { close(); vm.openGoToLine() }, icon = PocketIcons.Command, subtitle = "Ctrl+G", enabled = hasTab)
                    PocketMenuItem("Toggle comment", { close(); vm.toggleComment() }, icon = PocketIcons.Edit, subtitle = "Ctrl+/", enabled = hasTab)
                    PocketMenuItem(
                        text = "Format document",
                        onClick = { close(); vm.formatDocument() },
                        icon = PocketIcons.Edit,
                        subtitle = "Shift+Alt+F",
                        enabled = hasTab && tab?.readOnly == false,
                    )
                    PocketMenuItem("Close tab", { close(); vm.closeActiveTab() }, icon = PocketIcons.Close, subtitle = "Ctrl+W", enabled = hasTab)
                    PocketMenuItem("SQL workspace", { close(); vm.openSqlWorkspace() }, icon = PocketIcons.Database)
                    PocketMenuItem("Design UI (Swing)", { close(); vm.openSwingDesigner() }, icon = PocketIcons.Layout)
                    if (tab != null && tab.path.endsWith(".java", ignoreCase = true)) {
                        PocketMenuItem("Import Swing (.java) → Designer", { close(); vm.importSwingJava() }, icon = PocketIcons.Import)
                    }
                    HorizontalDivider(color = colors.ln)
                    PocketMenuItem("Toggle theme", { close(); vm.toggleTheme() }, icon = PocketIcons.Theme)
                    PocketMenuItem("Customize theme colors…", { close(); vm.openThemeCustomizer() }, icon = PocketIcons.Theme)
                    PocketMenuItem("Key bar settings…", { close(); vm.openKeyBarSettings() }, icon = PocketIcons.Keyboard)
                    PocketMenuItem("Shortcuts & snippets…", { close(); vm.openShortcuts() }, icon = PocketIcons.Command)
                    PocketMenuItem("Settings…", { close(); vm.openSettings() }, icon = PocketIcons.Gear)
                    HorizontalDivider(color = colors.ln)
                    PocketMenuItem(
                        text = if (state.projectPinned) "Unpin project" else "Pin project",
                        onClick = { close(); vm.togglePinnedCurrentProject() },
                        icon = PocketIcons.Star,
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(colors.ln),
        )
    }
}

@Composable
private fun HeaderRunButton(
    compact: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalPocketColors.current
    val shape = RoundedCornerShape(if (colors.classicUi) 10.dp else 12.dp)
    val contentTint = if (enabled) colors.onRun else colors.dm.copy(alpha = 0.5f)
    val background = if (enabled) {
        Brush.linearGradient(listOf(colors.run, colors.runEnd))
    } else {
        Brush.linearGradient(listOf(colors.pn2, colors.pn2))
    }
    Row(
        modifier = Modifier
            .padding(horizontal = 2.dp)
            .height(40.dp)
            .then(if (compact) Modifier.width(44.dp) else Modifier)
            .clip(shape)
            .background(background)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Run" }
            .padding(horizontal = if (compact) 0.dp else if (colors.classicUi) 13.dp else 14.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = PocketIcons.Play,
            contentDescription = null,
            tint = contentTint,
            modifier = Modifier.size(17.dp),
        )
        if (!compact) {
            Spacer(Modifier.width(6.dp))
            Text(
                text = "Run",
                color = contentTint,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}
