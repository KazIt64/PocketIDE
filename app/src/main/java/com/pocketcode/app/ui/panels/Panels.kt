package com.pocketcode.app.ui.panels

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import com.pocketcode.app.data.projects.PinnedItem
import com.pocketcode.app.data.projects.RecentProject
import com.pocketcode.app.data.workspace.CodeSymbol
import com.pocketcode.app.data.workspace.LintDiagnostic
import com.pocketcode.app.data.workspace.LintSeverity
import com.pocketcode.app.data.workspace.run.completion.CompletionItem
import com.pocketcode.app.data.workspace.run.completion.CompletionContext
import com.pocketcode.app.data.workspace.run.completion.CompletionManager
import com.pocketcode.app.data.workspace.SymbolKind
import com.pocketcode.app.editor.Languages
import com.pocketcode.app.ui.FileMatch
import com.pocketcode.app.ui.MainUiState
import com.pocketcode.app.ui.MainViewModel
import com.pocketcode.app.ui.Panel
import com.pocketcode.app.ui.WideTool
import com.pocketcode.app.ui.files.FileTreePanel
import com.pocketcode.app.ui.theme.HorizontalDividerLine
import com.pocketcode.app.ui.theme.LanguageBadge
import com.pocketcode.app.ui.theme.LocalMonoFontFamily
import com.pocketcode.app.ui.theme.LocalPocketColors
import com.pocketcode.app.ui.theme.PocketColors
import com.pocketcode.app.ui.theme.PlaceholderPanel
import com.pocketcode.app.ui.theme.PocketButton
import com.pocketcode.app.ui.theme.PocketIconButton
import com.pocketcode.app.ui.theme.PocketTextField
import com.pocketcode.app.ui.theme.PocketToggleChip
import com.pocketcode.app.ui.theme.PocketIcons
import com.pocketcode.app.ui.theme.formatRelativeTime

fun WideTool.toPanel(): Panel = when (this) {
    WideTool.PROJECT -> Panel.FILES
    WideTool.RECENT -> Panel.RECENT
    WideTool.SEARCH -> Panel.SEARCH
    WideTool.STRUCTURE -> Panel.STRUCTURE
    WideTool.OUTPUT -> Panel.OUTPUT
    WideTool.TERMINAL -> Panel.TERMINAL
    WideTool.PROBLEMS -> Panel.PROBLEMS
}

fun Panel.toWideTool(): WideTool = when (this) {
    Panel.FILES -> WideTool.PROJECT
    Panel.RECENT -> WideTool.RECENT
    Panel.SEARCH -> WideTool.SEARCH
    Panel.STRUCTURE -> WideTool.STRUCTURE
    Panel.OUTPUT -> WideTool.OUTPUT
    Panel.TERMINAL -> WideTool.TERMINAL
    Panel.PROBLEMS -> WideTool.PROBLEMS
}

/** Content shared by the compact bottom sheets, the compact drawer and the wide sidebar. */
@Composable
fun PanelBody(panel: Panel, vm: MainViewModel, state: MainUiState) {
    when (panel) {
        Panel.FILES -> FileTreePanel(vm, state)
        Panel.RECENT -> RecentPanel(vm, state)
        Panel.SEARCH -> FindInFilesPanel(vm, state)
        Panel.STRUCTURE -> StructurePanel(vm, state)
        Panel.OUTPUT -> RunPanel(vm, state)
        Panel.TERMINAL -> TerminalPanel(vm, state)
        Panel.PROBLEMS -> ProblemsPanel(vm, state)
    }
}

@Composable
private fun SectionHeader(text: String) {
    val colors = LocalPocketColors.current
    Text(
        text = text.uppercase(),
        color = colors.dm,
        style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 6.dp),
    )
}

@Composable
fun RecentPanel(vm: MainViewModel, state: MainUiState) {
    val colors = LocalPocketColors.current
    val recents = state.settings.recents
    val pinned = state.settings.pinned
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            PocketButton(
                text = "Open folder…",
                onClick = { vm.requestOpenFolderPicker() },
                modifier = Modifier.fillMaxWidth(),
                primary = true,
                leadingIcon = PocketIcons.FolderOpen,
                height = 44.dp,
            )
        }
        HorizontalDividerLine()
        if (recents.isEmpty() && pinned.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(PocketIcons.History, contentDescription = null, tint = colors.dm, modifier = Modifier.size(30.dp))
                Spacer(Modifier.size(8.dp))
                Text("No recent projects yet.", color = colors.fg, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.size(4.dp))
                Text(
                    text = "Projects you open appear here so you can switch back quickly.",
                    color = colors.dm,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 12.dp)) {
                if (pinned.isNotEmpty()) {
                    item(key = "header-pinned") { SectionHeader("Pinned") }
                    items(pinned, key = { "pinned-" + it.id }) { item ->
                        PinnedRow(
                            item = item,
                            onOpen = { vm.openRecent(item.projectUri.ifEmpty { item.id }) },
                            onRemove = { vm.removePinned(item.id) },
                        )
                    }
                }
                if (recents.isNotEmpty()) {
                    item(key = "header-recent") { SectionHeader("Recent") }
                    items(recents, key = { "recent-" + it.uri }) { item ->
                        val isPinned = pinned.any { it.id == item.uri || it.projectUri == item.uri }
                        RecentRow(
                            item = item,
                            isPinned = isPinned,
                            onOpen = { vm.openRecent(item.uri) },
                            onRemove = { vm.removeRecent(item.uri) },
                            onTogglePin = { vm.togglePinnedWelcome(item.uri) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PinnedRow(item: PinnedItem, onOpen: () -> Unit, onRemove: () -> Unit) {
    val colors = LocalPocketColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LanguageBadge(item.language, size = 30.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = item.name.ifEmpty { "Project" },
                color = colors.fg,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${Languages.get(item.language).name} · ${formatRelativeTime(item.time)}",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        PocketIconButton(
            icon = PocketIcons.Close,
            contentDescription = "Unpin ${item.name}",
            onClick = onRemove,
            size = 40.dp,
            iconSize = 15.dp,
        )
    }
}

@Composable
private fun RecentRow(
    item: RecentProject,
    isPinned: Boolean,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
    onTogglePin: () -> Unit,
) {
    val colors = LocalPocketColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(PocketIcons.History, contentDescription = null, tint = colors.dm, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = item.name.ifEmpty { "Project" },
                color = colors.fg,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = formatRelativeTime(item.lastOpened),
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        PocketIconButton(
            icon = if (isPinned) PocketIcons.Check else PocketIcons.Plus,
            contentDescription = if (isPinned) "Unpin ${item.name}" else "Pin ${item.name}",
            onClick = onTogglePin,
            tint = if (isPinned) colors.ac else colors.dm,
            size = 40.dp,
            iconSize = 17.dp,
        )
        PocketIconButton(
            icon = PocketIcons.Close,
            contentDescription = "Remove ${item.name} from recents",
            onClick = onRemove,
            size = 40.dp,
            iconSize = 15.dp,
        )
    }
}

@Composable
fun FindInFilesPanel(vm: MainViewModel, state: MainUiState) {
    val colors = LocalPocketColors.current
    val f = state.findInFiles
    val invalidRegex = f.regex && f.query.isNotEmpty() && runCatching { Regex(f.query) }.isFailure
    val canReplaceAll = f.replaceMode && f.query.isNotEmpty() && !invalidRegex && f.results.isNotEmpty() && !f.searching

    Column(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PocketTextField(
                value = f.query,
                onValueChange = { vm.onFindInFilesQueryChanged(it) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "Find in project",
                leadingIcon = PocketIcons.Search,
                isError = invalidRegex,
                onEnter = { if (f.results.isNotEmpty()) vm.openFindInFilesMatch(f.results.first()) },
            )
            if (f.replaceMode) {
                PocketTextField(
                    value = f.replacement,
                    onValueChange = { vm.onFindInFilesReplaceChanged(it) },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = "Replace with",
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PocketToggleChip(
                    label = "Aa",
                    selected = f.caseSensitive,
                    onClick = { vm.toggleFindInFilesCase() },
                )
                PocketToggleChip(
                    label = ".*",
                    selected = f.regex,
                    onClick = { vm.toggleFindInFilesRegex() },
                )
                Spacer(Modifier.weight(1f))
                PocketToggleChip(
                    label = if (f.replaceMode) "Replace on" else "Replace",
                    selected = f.replaceMode,
                    onClick = { vm.openFindInFiles(!f.replaceMode) },
                    mono = false,
                )
            }
            if (f.replaceMode) {
                PocketButton(
                    text = "Replace all" + if (f.results.isNotEmpty()) " (${f.results.size})" else "",
                    onClick = { vm.replaceAllInProject() },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = canReplaceAll,
                    height = 42.dp,
                )
            }
        }
        HorizontalDividerLine()
        Box(Modifier.fillMaxSize()) {
            when {
                f.query.isEmpty() -> HintText(
                    "Search every file in the project. Files over 600 KB are skipped and results are capped at ${MainViewModel.MAX_FIND_IN_FILES_RESULTS} matches.",
                )
                invalidRegex -> HintText("Invalid regular expression.", isError = true)
                f.searching -> Row(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = colors.ac,
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("Searching…", color = colors.dm, style = MaterialTheme.typography.bodyMedium)
                }
                f.searched && f.results.isEmpty() -> HintText("No matches for \"${f.query}\".")
                f.results.isEmpty() && !f.searched -> HintText("Type to search across files.")
                else -> {
                    Column(Modifier.fillMaxSize()) {
                        Text(
                            text = "${f.results.size} match${if (f.results.size == 1) "" else "es"}" +
                                if (f.truncated) " (truncated)" else "",
                            color = colors.dm,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
                        )
                        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 12.dp)) {
                            itemsIndexed(
                                items = f.results,
                                key = { index, m -> "${m.path}:${m.line}:${m.start}:$index" },
                            ) { _, match ->
                                FindResultRow(match, onClick = { vm.openFindInFilesMatch(match) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HintText(text: String, isError: Boolean = false) {
    val colors = LocalPocketColors.current
    Text(
        text = text,
        color = if (isError) colors.danger else colors.dm,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(16.dp),
    )
}

@Composable
private fun FindResultRow(match: FileMatch, onClick: () -> Unit) {
    val colors = LocalPocketColors.current
    val name = match.path.substringAfterLast('/')
    val dir = match.path.substringBeforeLast('/', "")
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = name,
                color = colors.fg,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
            if (dir.isNotEmpty()) {
                Spacer(Modifier.width(5.dp))
                Text(
                    text = dir,
                    color = colors.dm,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = ":${match.line}",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = LocalMonoFontFamily.current,
                maxLines = 1,
            )
        }
        Text(
            text = match.lineText.trim().ifEmpty { "(blank line)" },
            color = colors.dm,
            fontFamily = LocalMonoFontFamily.current,
            fontSize = 11.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(top = 2.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(colors.bg.copy(alpha = 0.5f))
                .padding(horizontal = 4.dp, vertical = 1.dp),
        )
    }
}

// ---------------------------------------------------------------------
// Problems panel (lint diagnostics)
// ---------------------------------------------------------------------

@Composable
fun ProblemsPanel(vm: MainViewModel, state: MainUiState) {
    val colors = LocalPocketColors.current
    val problems = state.allProblems
    val errorCount = problems.count { it.severity == LintSeverity.ERROR }
    val warningCount = problems.count { it.severity == LintSeverity.WARNING }
    val infoCount = problems.count { it.severity == LintSeverity.INFO }
    val activePath = state.activePath

    Column(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Problems",
                    color = colors.fg,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                )
                if (problems.isNotEmpty()) {
                    Text(
                        text = buildString {
                            append("$errorCount error${if (errorCount == 1) "" else "s"}")
                            append(" · $warningCount warning${if (warningCount == 1) "" else "s"}")
                            if (infoCount > 0) append(" · $infoCount info")
                        },
                        color = if (errorCount > 0) colors.danger else colors.ac,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            if (problems.isEmpty()) {
                HintText(
                    if (activePath == null && state.compilerProblems.isEmpty()) {
                        "Open a file to lint it."
                    } else {
                        "No problems detected."
                    },
                )
            }
        }
        HorizontalDividerLine()
        if (problems.isNotEmpty()) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(bottom = 12.dp),
            ) {
                itemsIndexed(
                    items = problems,
                    key = { index, d -> "${d.path}:${d.line}:${d.col}:$index" },
                ) { _, d ->
                    ProblemRow(
                        d = d,
                        fallbackPath = activePath,
                        onClick = { vm.openProblem(d) },
                        colors = colors,
                    )
                }
            }
        }
    }
}

@Composable
private fun ProblemRow(
    d: LintDiagnostic,
    fallbackPath: String?,
    onClick: () -> Unit,
    colors: PocketColors,
) {
    val severityColor = when (d.severity) {
        LintSeverity.ERROR -> colors.danger
        LintSeverity.WARNING -> colors.ok
        LintSeverity.INFO -> colors.dm
    }
    val severityLabel = when (d.severity) {
        LintSeverity.ERROR -> "error"
        LintSeverity.WARNING -> "warning"
        LintSeverity.INFO -> "info"
    }
    val path = d.path ?: fallbackPath
    val location = buildString {
        if (!path.isNullOrEmpty()) {
            append(path)
            append(':')
        }
        append(d.line)
        append(':')
        append(d.col)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier.padding(top = 5.dp).size(6.dp).clip(RoundedCornerShape(3.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Spacer(Modifier.size(4.dp).background(severityColor))
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = location,
                    color = colors.dm,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = LocalMonoFontFamily.current,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = severityLabel,
                    color = severityColor,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }
            Text(
                text = d.message,
                color = colors.fg,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ---------------------------------------------------------------------
// Structure panel (symbols for the active file)
// ---------------------------------------------------------------------

@Composable
fun StructurePanel(vm: MainViewModel, state: MainUiState) {
    val colors = LocalPocketColors.current
    val symbols = state.structure

    Column(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Structure",
                color = colors.fg,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
            )
            if (symbols.isEmpty()) {
                HintText(
                    if (state.structurePath == null) "Open a file to view its structure." else "No symbols detected.",
                )
            }
        }
        HorizontalDividerLine()
        if (symbols.isNotEmpty()) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(bottom = 12.dp),
            ) {
                itemsIndexed(items = symbols, key = { index, _ -> index }) { _, s ->
                    SymbolRow(s, onClick = { vm.openSymbol(s) }, colors = colors)
                }
            }
        }
    }
}

@Composable
private fun SymbolRow(s: CodeSymbol, onClick: () -> Unit, colors: PocketColors) {
    val kindIcon = when (s.kind) {
        SymbolKind.CLASS -> PocketIcons.Class
        SymbolKind.INTERFACE -> PocketIcons.Interface
        SymbolKind.ENUM -> PocketIcons.Enum
        SymbolKind.FUNCTION, SymbolKind.METHOD -> PocketIcons.Function
        SymbolKind.FIELD -> PocketIcons.Field
        SymbolKind.OTHER -> PocketIcons.Field
    }
    val indent = if (s.parent != null) 16.dp else 0.dp
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .padding(start = indent),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = kindIcon,
            contentDescription = null,
            tint = colors.dm,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(6.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = s.name,
                color = colors.fg,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "line ${s.line}" + if (s.kind == SymbolKind.METHOD && s.parent != null) " · in ${s.parent}" else "",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ---------------------------------------------------------------------
// Completion overlay: inline autocomplete dropdown
// ---------------------------------------------------------------------

@Composable
fun CompletionOverlay(
    vm: MainViewModel,
    state: MainUiState,
) {
    val colors = LocalPocketColors.current
    val items: List<CompletionItem> = state.completionItems
    if (items.isEmpty() || state.completionLine < 0 || state.completionCol < 0) return

    Box(Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    top = (state.completionLine * 24).dp,
                    start = (state.completionCol * 8).dp,
                ),
        ) {
            LazyColumn(
                modifier = Modifier
                    .width(240.dp)
                    .background(colors.bg)
                    .border(1.dp, colors.ln, RoundedCornerShape(4.dp))
                    .clip(RoundedCornerShape(4.dp)),
            ) {
                itemsIndexed(items = items, key = { index, _ -> index }) { index, item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button, onClick = {
                                vm.acceptCompletion(item)
                            })
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = PocketIcons.Field,
                            contentDescription = null,
                            tint = colors.dm,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = item.label,
                                color = colors.fg,
                                style = MaterialTheme.typography.bodyMedium,
                                fontFamily = com.pocketcode.app.ui.theme.LocalMonoFontFamily.current,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (item.detail != null) {
                                Text(
                                    text = item.detail,
                                    color = colors.dm,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontSize = 11.sp,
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

