package com.pocketcode.app.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.pocketcode.app.ui.MainUiState
import com.pocketcode.app.ui.MainViewModel
import com.pocketcode.app.ui.preview.LivePreviewPane
import com.pocketcode.app.ui.theme.HorizontalDividerLine
import com.pocketcode.app.ui.theme.LocalMonoFontFamily
import com.pocketcode.app.ui.theme.LocalPocketColors
import com.pocketcode.app.ui.theme.PocketButton
import com.pocketcode.app.ui.theme.PocketIconButton
import com.pocketcode.app.ui.theme.PocketIcons
import com.pocketcode.app.ui.theme.PocketTextField
import com.pocketcode.app.ui.theme.PocketToggleChip

/**
 * Hosts the Sora editor (LGPL-2.1, unmodified) and the find-in-file bar.
 *
 * The ViewModel owns all tab text; this composable only creates one
 * [EditorController] per AndroidView instance and attaches/detaches it from the
 * ViewModel. Switching tabs reuses the same editor view and the ViewModel loads
 * the new tab's text into it.
 */
@Composable
fun EditorPane(
    vm: MainViewModel,
    state: MainUiState,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketColors.current
    val tab = state.activeTab
    val preview = state.markdownPreview
    val liveSplit = state.preview.visible && state.isWide && !state.preview.fullScreen
    Box(modifier = modifier.fillMaxSize().background(colors.edbg)) {
        if (tab == null) {
            if (liveSplit) {
                LivePreviewPane(vm = vm, state = state, isSplit = true, modifier = Modifier.fillMaxSize())
            } else if (preview != null && state.isWide && !preview.fullScreen) {
                MarkdownPreviewPane(vm, state, preview, Modifier.fillMaxSize())
            } else {
                EditorEmptyState(vm, state)
            }
        } else if (liveSplit) {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    if (state.find.visible) {
                        FindInFileBar(vm, state)
                    }
                    SoraEditorHost(vm, Modifier.weight(1f).fillMaxWidth())
                }
                Box(Modifier.width(1.dp).fillMaxHeight().background(colors.ln))
                LivePreviewPane(
                    vm = vm,
                    state = state,
                    isSplit = true,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        } else if (preview != null && state.isWide && !preview.fullScreen) {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    if (state.find.visible) {
                        FindInFileBar(vm, state)
                    }
                    SoraEditorHost(vm, Modifier.weight(1f).fillMaxWidth())
                }
                Box(Modifier.width(1.dp).fillMaxHeight().background(colors.ln))
                MarkdownPreviewPane(
                    vm = vm,
                    state = state,
                    preview = preview,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                if (state.find.visible) {
                    FindInFileBar(vm, state)
                }
                SoraEditorHost(vm, Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}

@Composable
private fun SoraEditorHost(vm: MainViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val holder = remember { arrayOfNulls<EditorController>(1) }
    AndroidView(
        modifier = modifier,
        factory = {
            val view = SoraEditorView(context)
            val controller = EditorController(view)
            holder[0] = controller
            vm.attachEditor(controller)
            view
        },
        update = { },
        onRelease = {
            holder[0]?.let { controller ->
                vm.detachEditor(controller)
                controller.dispose()
            }
            holder[0] = null
        },
    )
}

@Composable
private fun EditorEmptyState(vm: MainViewModel, state: MainUiState) {
    val colors = LocalPocketColors.current
    Box(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = PocketIcons.FileCode,
                contentDescription = null,
                tint = colors.dm,
                modifier = Modifier.size(34.dp),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = if (state.project?.name.isNullOrEmpty()) "No project open" else "No file open",
                color = colors.fg,
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (state.project != null) {
                    "Pick a file from the project panel, or press Ctrl+P on a hardware keyboard."
                } else {
                    "Open a folder from the welcome screen to start editing."
                },
                color = colors.dm,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
            if (state.project != null) {
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PocketButton(
                        text = "Browse files",
                        onClick = { vm.openProjectPanel() },
                        primary = true,
                        leadingIcon = PocketIcons.FolderOpen,
                        height = 44.dp,
                    )
                    PocketButton(
                        text = "Go to file…",
                        onClick = { vm.openQuickOpen() },
                        height = 44.dp,
                    )
                }
            }
        }
    }
}

/** Find / replace bar shown at the top of the editor for the active tab. */
@Composable
private fun FindInFileBar(vm: MainViewModel, state: MainUiState) {
    val colors = LocalPocketColors.current
    val f = state.find
    val tab = state.activeTab ?: return
    val counter = when {
        f.query.isEmpty() -> ""
        f.invalidRegex -> "Invalid regex"
        f.matches.isEmpty() -> "No results"
        else -> "${f.currentIndex + 1} of ${f.matches.size}"
    }
    Column(Modifier.fillMaxWidth().background(colors.pn)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                PocketTextField(
                    value = f.query,
                    onValueChange = { vm.onFindQueryChanged(it) },
                    modifier = Modifier.weight(1f),
                    placeholder = "Find in file",
                    leadingIcon = PocketIcons.Search,
                    isError = f.invalidRegex,
                    onEnter = { vm.findNext() },
                )
                PocketIconButton(
                    icon = PocketIcons.Close,
                    contentDescription = "Close find",
                    onClick = { vm.closeFindInFile() },
                    size = 44.dp,
                    iconSize = 18.dp,
                )
            }
            if (f.showReplace) {
                PocketTextField(
                    value = f.replacement,
                    onValueChange = { vm.onReplaceQueryChanged(it) },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = "Replace with",
                    onEnter = { vm.replaceCurrentMatch() },
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (counter.isNotEmpty()) {
                    Text(
                        text = counter,
                        color = if (f.invalidRegex) colors.danger else colors.dm,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = LocalMonoFontFamily.current,
                        maxLines = 1,
                        modifier = Modifier.padding(end = 2.dp),
                    )
                }
                PocketToggleChip(
                    label = "Aa",
                    selected = f.caseSensitive,
                    onClick = { vm.toggleFindCase() },
                )
                PocketToggleChip(
                    label = ".*",
                    selected = f.regex,
                    onClick = { vm.toggleFindRegex() },
                )
                PocketIconButton(
                    icon = PocketIcons.ChevronUp,
                    contentDescription = "Previous match",
                    onClick = { vm.findPrevious() },
                    enabled = f.matches.isNotEmpty(),
                    size = 40.dp,
                    iconSize = 18.dp,
                )
                PocketIconButton(
                    icon = PocketIcons.ChevronDown,
                    contentDescription = "Next match",
                    onClick = { vm.findNext() },
                    enabled = f.matches.isNotEmpty(),
                    size = 40.dp,
                    iconSize = 18.dp,
                )
                PocketToggleChip(
                    label = if (f.showReplace) "Replace on" else "Replace",
                    selected = f.showReplace,
                    onClick = { vm.toggleFindReplace() },
                    mono = false,
                )
                if (f.showReplace) {
                    PocketButton(
                        text = "Replace",
                        onClick = { vm.replaceCurrentMatch() },
                        enabled = f.matches.isNotEmpty() && !tab.readOnly,
                        height = 40.dp,
                    )
                    PocketButton(
                        text = "All",
                        onClick = { vm.replaceAllMatches() },
                        enabled = f.matches.isNotEmpty() && !tab.readOnly,
                        height = 40.dp,
                    )
                }
            }
        }
        HorizontalDividerLine()
    }
}
