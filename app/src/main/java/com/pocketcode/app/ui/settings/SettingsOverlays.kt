package com.pocketcode.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcode.app.data.settings.KeyBarConfig
import com.pocketcode.app.data.settings.SettingsDefaults
import com.pocketcode.app.data.settings.ThemeMode
import com.pocketcode.app.editor.Languages
import com.pocketcode.app.ui.MainUiState
import com.pocketcode.app.ui.MainViewModel
import com.pocketcode.app.ui.dialogs.OverlayFrame
import com.pocketcode.app.ui.rememberAutoFocus
import com.pocketcode.app.ui.theme.LocalMonoFontFamily
import com.pocketcode.app.ui.theme.LocalPocketColors
import com.pocketcode.app.ui.theme.PocketButton
import com.pocketcode.app.ui.theme.PocketIcons
import com.pocketcode.app.ui.theme.PocketSectionLabel
import com.pocketcode.app.ui.theme.PocketSwitchRow
import com.pocketcode.app.ui.theme.PocketTextField
import com.pocketcode.app.ui.theme.PocketToggleChip

private data class HwShortcut(val keys: String, val action: String)

private val HARDWARE_SHORTCUTS = listOf(
    HwShortcut("Ctrl+S", "Save all"),
    HwShortcut("Ctrl+P", "Go to file"),
    HwShortcut("Ctrl+Shift+P", "Search everywhere (actions + files)"),
    HwShortcut("Ctrl+F", "Find in file"),
    HwShortcut("Ctrl+Shift+F", "Find in files"),
    HwShortcut("Ctrl+Shift+H", "Replace in project"),
    HwShortcut("Ctrl+G", "Go to line"),
    HwShortcut("Ctrl+W", "Close tab"),
    HwShortcut("Ctrl+B", "Toggle project panel"),
    HwShortcut("Ctrl+/", "Toggle comment"),
    HwShortcut("Alt+Up", "Move line up"),
    HwShortcut("Alt+Down", "Move line down"),
    HwShortcut("Shift+Alt+Down", "Duplicate line"),
    HwShortcut("Tab", "Accept inline suggestion (otherwise insert two spaces)"),
    HwShortcut("Esc", "Close dialog, find bar, drawer or panel"),
)

@Composable
fun ShortcutsOverlay(vm: MainViewModel, state: MainUiState) {
    val colors = LocalPocketColors.current
    var query by remember { mutableStateOf("") }
    val kind = state.activeTab?.kind
    val snippets = remember(state.activeTab?.path, kind) { vm.snippetsForActiveKind() }

    val hardware = remember(query) {
        if (query.isBlank()) {
            HARDWARE_SHORTCUTS
        } else {
            HARDWARE_SHORTCUTS.filter {
                it.keys.contains(query, ignoreCase = true) || it.action.contains(query, ignoreCase = true)
            }
        }
    }
    val filteredSnippets = remember(query, snippets) {
        if (query.isBlank()) {
            snippets
        } else {
            snippets.filter { (prefix, template) ->
                prefix.contains(query, ignoreCase = true) ||
                    template.replace('\u00A6', ' ').contains(query, ignoreCase = true)
            }
        }
    }

    OverlayFrame(title = "Shortcuts & snippets", onClose = { vm.closeOverlay() }, maxWidth = 620.dp) {
        Column(Modifier.fillMaxWidth()) {
            Box(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                PocketTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = "Filter shortcuts and snippets…",
                    leadingIcon = PocketIcons.Search,
                )
            }
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp),
            ) {
                item(key = "hdr-hardware") { PocketSectionLabel("Hardware keyboard") }
                items(hardware, key = { "hw:" + it.keys }) { row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .widthIn(min = 112.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(colors.bg)
                                .border(1.dp, colors.ln, RoundedCornerShape(5.dp))
                                .padding(horizontal = 7.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = row.keys,
                                color = colors.fg,
                                fontFamily = LocalMonoFontFamily.current,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = row.action,
                            color = colors.dm,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                item(key = "hdr-keybar") { PocketSectionLabel("Key bar") }
                item(key = "keybar-legend") {
                    Text(
                        text = "⚡ opens this panel · ↶ undo · ↷ redo · // toggle comment · Tab accepts the inline suggestion or inserts two spaces. Customize which keys appear in Key bar settings.",
                        color = colors.dm,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                item(key = "hdr-snippets") {
                    PocketSectionLabel(
                        if (kind != null) "Snippets · ${Languages.legacyKindName(kind)}" else "Snippets",
                    )
                }
                if (kind == null) {
                    item(key = "no-kind") {
                        Text(
                            text = "Open a file to see its snippets.",
                            color = colors.dm,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }
                } else if (filteredSnippets.isEmpty()) {
                    item(key = "no-snips") {
                        Text(
                            text = if (snippets.isEmpty()) "No snippets for this file type." else "No snippets match \"$query\".",
                            color = colors.dm,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }
                } else {
                    items(filteredSnippets, key = { "snip:" + it.first }) { (prefix, template) ->
                        val firstLine = template.replace('\u00A6', ' ').lineSequence().firstOrNull().orEmpty()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button) { vm.insertSnippet(template) }
                                .padding(horizontal = 16.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = prefix,
                                color = colors.ac,
                                fontFamily = LocalMonoFontFamily.current,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.widthIn(min = 72.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = firstLine,
                                color = colors.dm,
                                fontFamily = LocalMonoFontFamily.current,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                item(key = "bottom-space") { Spacer(Modifier.heightIn(min = 8.dp)) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KeyBarSettingsOverlay(vm: MainViewModel, state: MainUiState) {
    val colors = LocalPocketColors.current
    val kind = vm.keyBarCustomizationKind()
    val visible = KeyBarConfig.visibleLabels(state.settings.keyBarByLanguage, kind).toSet()
    val hasOverride = kind in state.settings.keyBarByLanguage
    OverlayFrame(
        title = "Key bar · ${Languages.legacyKindName(kind)}",
        onClose = { vm.closeOverlay() },
        maxWidth = 620.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            Text(
                text = "Choose which keys appear above the keyboard for this file type. ${visible.size} of ${KeyBarConfig.ALL.size} shown.",
                color = colors.dm,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.heightIn(min = 12.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (key in KeyBarConfig.ALL) {
                    val on = key.label in visible
                    PocketToggleChip(
                        label = key.label,
                        selected = on,
                        onClick = { vm.toggleKeyBarKey(kind, key.label) },
                        modifier = Modifier
                            .widthIn(min = 46.dp)
                            .semantics {
                                contentDescription = "${KeyBarConfig.aria(key.label)}: ${if (on) "shown" else "hidden"}"
                            },
                    )
                }
            }
            Spacer(Modifier.heightIn(min = 12.dp))
            Text(
                text = "⚡ Shortcuts · ↶ Undo · ↷ Redo · // Toggle comment · Tab accepts an inline suggestion or inserts two spaces.",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
            )
            if (!hasOverride) {
                Spacer(Modifier.heightIn(min = 6.dp))
                Text(
                    text = "This language currently uses the default (all keys). Toggling any key creates a custom set for it.",
                    color = colors.dm,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.heightIn(min = 16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PocketButton(
                    text = "Reset to all keys",
                    onClick = { vm.resetKeyBar(kind) },
                    enabled = hasOverride,
                    height = 44.dp,
                )
                Spacer(Modifier.weight(1f))
                PocketButton(
                    text = "Done",
                    onClick = { vm.closeOverlay() },
                    primary = true,
                    height = 44.dp,
                )
            }
        }
    }
}

@Composable
fun SettingsOverlay(vm: MainViewModel, state: MainUiState) {
    val colors = LocalPocketColors.current
    val s = state.settings
    OverlayFrame(title = "Settings", onClose = { vm.closeOverlay() }, maxWidth = 640.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 16.dp),
        ) {
            PocketSectionLabel("Appearance")
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PocketToggleChip(
                    label = "Darcula",
                    selected = s.theme == ThemeMode.DARCULA,
                    onClick = { vm.setTheme(ThemeMode.DARCULA) },
                    mono = false,
                )
                PocketToggleChip(
                    label = "IntelliJ Light",
                    selected = s.theme == ThemeMode.LIGHT,
                    onClick = { vm.setTheme(ThemeMode.LIGHT) },
                    mono = false,
                )
            }
            PocketSwitchRow(
                title = "Large text",
                checked = s.largeText,
                onCheckedChange = { vm.setLargeText(it) },
                subtitle = "Scale interface and editor text by 115%",
            )

            PocketSectionLabel("Editor")
            SettingsChipRow(
                label = "Font size",
                values = SettingsDefaults.FONT_SIZES,
                selected = s.fontSize,
                onSelect = { vm.setFontSize(it) },
            )
            SettingsChipRow(
                label = "Tab size",
                values = SettingsDefaults.TAB_SIZES,
                selected = s.tabSize,
                onSelect = { vm.setTabSize(it) },
            )
            PocketSwitchRow(
                title = "Word wrap",
                checked = s.wordWrap,
                onCheckedChange = { vm.setWordWrap(it) },
            )
            PocketSwitchRow(
                title = "Line numbers",
                checked = s.lineNumbers,
                onCheckedChange = { vm.setLineNumbers(it) },
            )
            PocketSwitchRow(
                title = "Open HTML in browser",
                checked = s.openInBrowser,
                onCheckedChange = { vm.setOpenInBrowser(it) },
                subtitle = "Open HTML files in your external browser",
            )

            PocketSectionLabel("Files")
            PocketSwitchRow(
                title = "Show hidden files",
                checked = s.showHidden,
                onCheckedChange = { vm.setShowHidden(it) },
                subtitle = "Include dotfiles such as .gitignore in the file tree",
            )

            PocketSectionLabel("Key bar & shortcuts")
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PocketButton(
                    text = "Customize key bar…",
                    onClick = { vm.openKeyBarSettings() },
                    leadingIcon = PocketIcons.Keyboard,
                    height = 44.dp,
                )
                PocketButton(
                    text = "Shortcuts…",
                    onClick = { vm.openShortcuts() },
                    height = 44.dp,
                )
            }

            PocketSectionLabel("Project & storage")
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = if (state.project != null) "Open project: ${state.project.name}" else "No project open",
                    color = colors.fg,
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = "Projects are mirrored into app-private storage so runtimes and preview can open real files. Edits sync back to your folder while the app is open. Nothing leaves your device.",
                    color = colors.dm,
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PocketButton(
                        text = "Open folder…",
                        onClick = { vm.requestOpenFolderPicker() },
                        leadingIcon = PocketIcons.FolderOpen,
                        height = 44.dp,
                    )
                    if (state.project != null) {
                        PocketButton(
                            text = "Close project",
                            onClick = { vm.closeProject() },
                            height = 44.dp,
                        )
                    }
                }
            }

            PocketSectionLabel("About")
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = "PocketIDE 1.4.0 (18)",
                    color = colors.fg,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = "Native Kotlin + Jetpack Compose for Android",
                    color = colors.dm,
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = "Editor: Sora Editor (LGPL-2.1). Fonts: Inter and JetBrains Mono (SIL OFL 1.1).",
                    color = colors.dm,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun SettingsChipRow(
    label: String,
    values: List<Int>,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    val colors = LocalPocketColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            color = colors.fg,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(bottom = 6.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (v in values) {
                PocketToggleChip(
                    label = v.toString(),
                    selected = selected == v,
                    onClick = { onSelect(v) },
                    modifier = Modifier.widthIn(min = 44.dp),
                )
            }
        }
    }
}
