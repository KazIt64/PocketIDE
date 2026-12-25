package com.pocketcode.app.ui.panels

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.pocketcode.app.data.workspace.terminal.TerminalEngine
import com.pocketcode.app.data.workspace.terminal.TerminalKey
import com.pocketcode.app.ui.MainUiState
import com.pocketcode.app.ui.MainViewModel
import com.pocketcode.app.ui.theme.HorizontalDividerLine
import com.pocketcode.app.ui.theme.LocalPocketColors
import com.pocketcode.app.ui.theme.PocketButton
import com.pocketcode.app.ui.theme.PocketIconButton
import com.pocketcode.app.ui.theme.PocketIcons
import com.pocketcode.app.ui.theme.PocketToggleChip
import com.termux.view.TerminalView

/**
 * Interactive terminal tool window. Each tab is backed by a [TerminalEngine]
 * session running `/system/bin/sh` through Termux's terminal-emulator; the
 * Compose [AndroidView] attaches Termux's [TerminalView] to the active session.
 * Sessions live in the engine, so switching tabs, panels or layouts keeps them
 * alive.
 */
@Composable
fun TerminalPanel(vm: MainViewModel, state: MainUiState) {
    val colors = LocalPocketColors.current
    val tabs = state.terminalTabs
    val activeId = state.activeTerminalId?.takeIf { id -> tabs.any { it.id == id } }
        ?: tabs.lastOrNull()?.id
    val active = tabs.firstOrNull { it.id == activeId }

    LaunchedEffect(tabs.isEmpty()) {
        if (tabs.isEmpty()) vm.ensureTerminalTab()
    }
    LaunchedEffect(activeId) {
        if (activeId != null && vm.terminalEngine.currentActiveId != activeId) {
            vm.selectTerminalTab(activeId)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(tabs, key = { it.id }) { tab ->
                    TerminalTabChip(
                        tab = tab,
                        selected = tab.id == activeId,
                        onSelect = { vm.selectTerminalTab(tab.id) },
                        onClose = { vm.closeTerminalTab(tab.id) },
                        onRename = { vm.openRenameTerminal(tab.id) },
                    )
                }
            }
            PocketIconButton(
                icon = PocketIcons.Plus,
                contentDescription = "New terminal",
                onClick = { vm.newTerminalTab() },
                size = 40.dp,
                iconSize = 18.dp,
            )
        }
        HorizontalDividerLine()
        if (active == null) {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "No terminal open",
                    color = colors.fg,
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.size(6.dp))
                Text(
                    text = "Start an interactive shell (/system/bin/sh) in the project workspace.",
                    color = colors.dm,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.size(12.dp))
                PocketButton(
                    text = "New terminal",
                    onClick = { vm.newTerminalTab() },
                    primary = true,
                    leadingIcon = PocketIcons.Plus,
                    height = 44.dp,
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (active.bell) {
                            Box(
                                modifier = Modifier.size(7.dp).clip(CircleShape).background(colors.ac),
                            )
                            Spacer(Modifier.width(5.dp))
                        }
                        Text(
                            text = active.title,
                            color = colors.fg,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = when {
                            active.running -> "running · ${active.cwd.ifEmpty { "workspace" }}"
                            active.exited -> "exited" + (active.exitCode?.let { " ($it)" } ?: "")
                            else -> "stopped"
                        },
                        color = if (active.running) colors.ok else colors.dm,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                PocketIconButton(
                    icon = PocketIcons.Edit,
                    contentDescription = "Rename terminal tab",
                    onClick = { vm.openRenameTerminal(active.id) },
                    size = 38.dp,
                    iconSize = 16.dp,
                )
                PocketIconButton(
                    icon = PocketIcons.Refresh,
                    contentDescription = "Clear terminal",
                    onClick = { vm.clearTerminalTab(active.id) },
                    enabled = active.running,
                    size = 38.dp,
                    iconSize = 17.dp,
                )
                PocketIconButton(
                    icon = PocketIcons.Stop,
                    contentDescription = "Stop foreground job",
                    onClick = { vm.stopTerminalTab(active.id) },
                    enabled = active.running,
                    tint = colors.danger,
                    size = 38.dp,
                    iconSize = 17.dp,
                )
                PocketButton(
                    text = "Stop all",
                    onClick = { vm.stopAllTerminals() },
                    enabled = tabs.any { it.running },
                    height = 36.dp,
                )
            }
            HorizontalDividerLine()
            Box(
                modifier = Modifier.fillMaxWidth().weight(1f).background(Color(0xFF0C0C0C)),
            ) {
                key(active.id) {
                    TerminalViewHost(vm, active.id, Modifier.fillMaxSize())
                }
            }
            HorizontalDividerLine()
            ExtraKeysBar(vm, active.id, state.terminalCtrl, state.terminalAlt)
        }
    }
}

@Composable
private fun TerminalTabChip(
    tab: TerminalEngine.TabInfo,
    selected: Boolean,
    onSelect: () -> Unit,
    onClose: () -> Unit,
    onRename: () -> Unit,
) {
    val colors = LocalPocketColors.current
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = Modifier
            .heightIn(min = 38.dp)
            .clip(shape)
            .background(if (selected) colors.pn2 else colors.bg)
            .border(1.dp, if (selected) colors.ac else colors.ln, shape)
            .clickable(role = Role.Tab, onClick = onSelect)
            .semantics(mergeDescendants = false) {
                contentDescription = "Terminal tab ${tab.title}" + if (tab.bell) ", bell" else ""
                this.selected = selected
            }
            .padding(start = 10.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (tab.bell) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(colors.ac))
            Spacer(Modifier.width(5.dp))
        }
        Text(
            text = tab.title,
            color = if (selected) colors.fg else colors.dm,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 128.dp),
        )
        if (!tab.running) {
            Spacer(Modifier.width(5.dp))
            Text(
                text = "×",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
                fontSize = 11.sp,
            )
        }
        PocketIconButton(
            icon = PocketIcons.Close,
            contentDescription = "Close terminal tab ${tab.title}",
            onClick = onClose,
            size = 30.dp,
            iconSize = 12.dp,
        )
    }
}

@Composable
private fun TerminalViewHost(vm: MainViewModel, tabId: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            val view = TerminalView(ctx, null)
            view.setBackgroundColor(android.graphics.Color.parseColor("#0C0C0C"))
            vm.terminalEngine.attachView(tabId, view)
            view
        },
        onRelease = { view ->
            vm.terminalEngine.detachView(tabId, view)
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExtraKeysBar(vm: MainViewModel, tabId: String, ctrl: Boolean, alt: Boolean) {
    val colors = LocalPocketColors.current
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ExtraKey("Esc") { vm.sendTerminalKey(tabId, TerminalKey.ESC) }
        PocketToggleChip(
            label = "Ctrl",
            selected = ctrl,
            onClick = { vm.toggleTerminalCtrl() },
            mono = false,
        )
        PocketToggleChip(
            label = "Alt",
            selected = alt,
            onClick = { vm.toggleTerminalAlt() },
            mono = false,
        )
        ExtraKey("Tab") { vm.sendTerminalKey(tabId, TerminalKey.TAB) }
        ExtraKey("←") { vm.sendTerminalKey(tabId, TerminalKey.LEFT) }
        ExtraKey("↑") { vm.sendTerminalKey(tabId, TerminalKey.UP) }
        ExtraKey("↓") { vm.sendTerminalKey(tabId, TerminalKey.DOWN) }
        ExtraKey("→") { vm.sendTerminalKey(tabId, TerminalKey.RIGHT) }
        ExtraKey("Home") { vm.sendTerminalKey(tabId, TerminalKey.HOME) }
        ExtraKey("End") { vm.sendTerminalKey(tabId, TerminalKey.END) }
        ExtraKey("Del") { vm.sendTerminalKey(tabId, TerminalKey.DEL) }
        ExtraKey("^C") { vm.sendTerminalKey(tabId, TerminalKey.CTRL_C) }
        ExtraKey("^D") { vm.sendTerminalKey(tabId, TerminalKey.CTRL_D) }
    }
    // Keep a reference to colors so theme changes recompose the bar consistently.
    @Suppress("UNUSED_EXPRESSION")
    colors
}

@Composable
private fun ExtraKey(label: String, onClick: () -> Unit) {
    PocketToggleChip(
        label = label,
        selected = false,
        onClick = onClick,
        mono = label.length <= 2,
    )
}
