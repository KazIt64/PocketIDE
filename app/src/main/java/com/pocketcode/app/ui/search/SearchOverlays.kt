package com.pocketcode.app.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcode.app.data.projects.ProjectFile
import com.pocketcode.app.ui.MainUiState
import com.pocketcode.app.ui.MainViewModel
import com.pocketcode.app.ui.dialogs.OverlayFrame
import com.pocketcode.app.ui.fuzzyMatch
import com.pocketcode.app.ui.rememberAutoFocus
import com.pocketcode.app.ui.theme.LocalMonoFontFamily
import com.pocketcode.app.ui.theme.LocalPocketColors
import com.pocketcode.app.ui.theme.PocketButton
import com.pocketcode.app.ui.theme.PocketIcons
import com.pocketcode.app.ui.theme.PocketTextField

@Composable
fun QuickOpenOverlay(vm: MainViewModel, state: MainUiState) {
    val colors = LocalPocketColors.current
    var query by remember { mutableStateOf("") }
    val focus = rememberAutoFocus()
    val files = remember(state.files) {
        state.files.filter { it.size != -1L }.sortedBy { it.path.lowercase() }
    }
    val filtered = remember(query, files) {
        if (query.isBlank()) {
            files.take(80)
        } else {
            files.filter { fuzzyMatch(query, it.path) }
                .sortedWith(
                    compareBy<ProjectFile> { !it.name.startsWith(query.trim(), ignoreCase = true) }
                        .thenBy { it.path.lowercase() },
                )
                .take(80)
        }
    }

    OverlayFrame(title = "Go to File", onClose = { vm.closeOverlay() }) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PocketTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "Type a file name or path…",
                leadingIcon = PocketIcons.Search,
                focusRequester = focus,
                onEnter = { filtered.firstOrNull()?.let { vm.openFile(it.path) } },
            )
            if (filtered.isEmpty()) {
                Text(
                    text = if (files.isEmpty()) "No files in this project yet." else "No files match \"$query\".",
                    color = colors.dm,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 12.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                ) {
                    items(filtered, key = { it.path }) { file ->
                        val dir = file.path.substringBeforeLast('/', "")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button) { vm.openFile(file.path) }
                                .padding(horizontal = 8.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = PocketIcons.FileCode,
                                contentDescription = null,
                                tint = colors.dm,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = file.name,
                                    color = colors.fg,
                                    fontFamily = LocalMonoFontFamily.current,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (dir.isNotEmpty()) {
                                    Text(
                                        text = dir,
                                        color = colors.dm,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SearchEverywhereOverlay(vm: MainViewModel, state: MainUiState) {
    val colors = LocalPocketColors.current
    var query by remember { mutableStateOf("") }
    val focus = rememberAutoFocus()
    val commands = remember(state.project?.projectId, state.activePath != null) { vm.paletteCommands() }
    val files = remember(state.files) {
        state.files.filter { it.size != -1L }.sortedBy { it.path.lowercase() }
    }

    val filteredCommands = remember(query, commands) {
        commands.filter { cmd ->
            query.isBlank() ||
                cmd.title.contains(query, ignoreCase = true) ||
                cmd.subtitle.contains(query, ignoreCase = true) ||
                cmd.id.contains(query, ignoreCase = true)
        }
    }
    val filteredFiles = remember(query, files) {
        if (query.isBlank()) {
            emptyList()
        } else {
            files.filter { fuzzyMatch(query, it.path) }
                .sortedWith(compareBy<ProjectFile> { !it.name.startsWith(query.trim(), ignoreCase = true) }.thenBy { it.path.lowercase() })
                .take(40)
        }
    }
    val runFirst = {
        if (query.isNotBlank()) {
            val cmd = filteredCommands.firstOrNull()
            if (cmd != null) {
                vm.closeOverlay()
                vm.runCommand(cmd.id)
            } else {
                filteredFiles.firstOrNull()?.let { vm.openFile(it.path) }
            }
        }
    }

    OverlayFrame(title = "Search Everywhere", onClose = { vm.closeOverlay() }) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PocketTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "Search actions and files…",
                leadingIcon = PocketIcons.Command,
                focusRequester = focus,
                onEnter = { runFirst() },
            )
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp),
            ) {
                if (filteredCommands.isNotEmpty()) {
                    item(key = "header-actions") { OverlaySectionLabel("Actions") }
                    items(filteredCommands, key = { "cmd:" + it.id }) { cmd ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button) {
                                    vm.closeOverlay()
                                    vm.runCommand(cmd.id)
                                }
                                .padding(horizontal = 8.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = PocketIcons.Command,
                                contentDescription = null,
                                tint = colors.ac,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = cmd.title,
                                    color = colors.fg,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (cmd.subtitle.isNotEmpty()) {
                                    Text(
                                        text = cmd.subtitle,
                                        color = colors.dm,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
                if (filteredFiles.isNotEmpty()) {
                    item(key = "header-files") { OverlaySectionLabel("Files") }
                    items(filteredFiles, key = { "file:" + it.path }) { file ->
                        val dir = file.path.substringBeforeLast('/', "")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button) { vm.openFile(file.path) }
                                .padding(horizontal = 8.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = PocketIcons.FileCode,
                                contentDescription = null,
                                tint = colors.dm,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = file.name,
                                    color = colors.fg,
                                    fontFamily = LocalMonoFontFamily.current,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (dir.isNotEmpty()) {
                                    Text(
                                        text = dir,
                                        color = colors.dm,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
                if (filteredCommands.isEmpty() && filteredFiles.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            text = "No matching actions or files.",
                            color = colors.dm,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 12.dp),
                        )
                    }
                }
            }
            if (query.isBlank()) {
                Text(
                    text = "Tip: Ctrl+P for files only, Ctrl+Shift+P for actions and files.",
                    color = colors.dm,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun OverlaySectionLabel(text: String) {
    val colors = LocalPocketColors.current
    Text(
        text = text.uppercase(),
        color = colors.dm,
        style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 8.dp, bottom = 4.dp),
    )
}

@Composable
fun GoToLineOverlay(vm: MainViewModel, state: MainUiState) {
    val colors = LocalPocketColors.current
    var value by remember { mutableStateOf("") }
    val focus = rememberAutoFocus()
    val lineCount = remember(state.activeTab?.text) {
        (state.activeTab?.text?.count { it == '\n' } ?: 0) + 1
    }
    val parsed = value.trim().toIntOrNull()
    val outOfRange = parsed != null && (parsed < 1 || parsed > lineCount)
    val submit = {
        if (parsed != null && !outOfRange) vm.goToLine(parsed)
    }
    OverlayFrame(title = "Go to Line", onClose = { vm.closeOverlay() }, maxWidth = 420.dp) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Line number (1–$lineCount)",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
            )
            PocketTextField(
                value = value,
                onValueChange = { input -> value = input.filter { it.isDigit() }.take(7) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "e.g. 42",
                keyboardType = KeyboardType.Number,
                isError = outOfRange,
                focusRequester = focus,
                onEnter = { submit() },
            )
            if (outOfRange) {
                Text(
                    text = "Enter a line between 1 and $lineCount.",
                    color = colors.danger,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PocketButton("Cancel", { vm.closeOverlay() }, height = 44.dp)
                Spacer(Modifier.width(8.dp))
                PocketButton("Go", { submit() }, primary = true, enabled = parsed != null && !outOfRange, height = 44.dp)
            }
        }
    }
}
