package com.pocketcode.app.ui.panels

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcode.app.data.workspace.run.SqlColumnInfo
import com.pocketcode.app.data.workspace.run.SqlMode
import com.pocketcode.app.data.workspace.run.SqlStatementResult
import com.pocketcode.app.data.workspace.run.SqlTableInfo
import com.pocketcode.app.ui.MainUiState
import com.pocketcode.app.ui.MainViewModel
import com.pocketcode.app.ui.theme.HorizontalDividerLine
import com.pocketcode.app.ui.theme.LocalMonoFontFamily
import com.pocketcode.app.ui.theme.LocalPocketColors
import com.pocketcode.app.ui.theme.PocketButton
import com.pocketcode.app.ui.theme.PocketIconButton
import com.pocketcode.app.ui.theme.PocketIcons
import com.pocketcode.app.ui.theme.PocketToggleChip

private enum class SqlPane(val label: String) {
    RESULTS("Results"),
    SCHEMA("Schema"),
    CONSOLE("Console"),
    HISTORY("History"),
}

/**
 * Full-screen SQL workspace (§3.10): tabs of SQL scripts, mode/header
 * options, database path, schema tree, result grid with timing, ANSI console
 * and run history. Backed by the isolated `:engine_sql` host process.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SqlWorkspaceScreen(vm: MainViewModel, state: MainUiState) {
    val colors = LocalPocketColors.current
    val ws = state.sqlWorkspace
    val active = ws.activeTab
    var pane by remember { mutableStateOf(SqlPane.RESULTS) }
    val effectiveDb = remember(ws.dbPath, ws.activeTabId, state.project?.mirrorDir, ws.tabs.size) {
        vm.resolvedSqlDbPath()
    }
    val resultCount = ws.results.size

    LaunchedEffect(resultCount) {
        if (resultCount > 0) pane = SqlPane.RESULTS
    }

    Box(Modifier.fillMaxSize().background(colors.bg)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            // Title bar
            Row(
                modifier = Modifier.fillMaxWidth().height(46.dp).padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = PocketIcons.Box,
                    contentDescription = null,
                    tint = colors.ac,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "SQL workspace",
                        color = colors.fg,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                    Text(
                        text = state.project?.name?.let { "$it · SQLite on-device" } ?: "SQLite on-device",
                        color = colors.dm,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                PocketIconButton(
                    icon = PocketIcons.Close,
                    contentDescription = "Close SQL workspace",
                    onClick = { vm.closeSqlWorkspace() },
                    size = 40.dp,
                    iconSize = 16.dp,
                )
            }
            HorizontalDividerLine()

            // Script tabs
            Row(
                modifier = Modifier.fillMaxWidth().height(40.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LazyRow(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items(ws.tabs, key = { it.id }) { tab ->
                        SqlTabChip(
                            title = tab.title,
                            selected = tab.id == active?.id,
                            canClose = !ws.running,
                            onSelect = { vm.sqlSelectTab(tab.id) },
                            onClose = { vm.sqlCloseTab(tab.id) },
                        )
                    }
                }
                PocketIconButton(
                    icon = PocketIcons.Plus,
                    contentDescription = "New SQL tab",
                    onClick = { vm.sqlNewTab() },
                    enabled = !ws.running,
                    size = 38.dp,
                    iconSize = 16.dp,
                )
            }
            HorizontalDividerLine()

            // Run controls + output mode
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PocketButton(
                        text = "Run",
                        onClick = { vm.sqlRun() },
                        primary = true,
                        enabled = !ws.running && active != null,
                        height = 38.dp,
                        leadingIcon = PocketIcons.Play,
                    )
                    PocketButton(
                        text = "Stop",
                        onClick = { vm.sqlStop() },
                        enabled = ws.running,
                        height = 38.dp,
                        leadingIcon = PocketIcons.Stop,
                    )
                    PocketButton(
                        text = "Clear",
                        onClick = {
                            vm.sqlClearConsole()
                            pane = SqlPane.RESULTS
                        },
                        enabled = ws.consoleLines.isNotEmpty() || ws.error != null,
                        height = 38.dp,
                    )
                    Spacer(Modifier.weight(1f))
                    if (ws.running) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            color = colors.ac,
                            strokeWidth = 2.dp,
                        )
                        Text(
                            text = "Running…",
                            color = colors.dm,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (mode in SqlMode.entries) {
                        SmallChip(
                            label = mode.displayLabel(),
                            selected = ws.mode == mode,
                            onClick = { vm.sqlSetMode(mode) },
                        )
                    }
                    SmallChip(
                        label = if (ws.headers) "Headers on" else "Headers off",
                        selected = ws.headers,
                        onClick = { vm.sqlToggleHeaders() },
                    )
                }
                // Database path (blank = automatic)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "DB",
                        color = colors.dm,
                        style = MaterialTheme.typography.labelSmall,
                    )
                    SqlTextInput(
                        value = ws.dbPath,
                        onValueChange = { vm.sqlSetDbPath(it) },
                        modifier = Modifier.weight(1f),
                        placeholder = "Auto: $effectiveDb",
                    )
                }
            }
            HorizontalDividerLine()

            // Script editor
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.34f)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.pn)
                    .border(1.dp, colors.ln, RoundedCornerShape(8.dp)),
            ) {
                BasicTextField(
                    value = active?.text.orEmpty(),
                    onValueChange = { vm.sqlUpdateTabText(it) },
                    enabled = active != null && !ws.running,
                    textStyle = TextStyle(
                        color = colors.fg,
                        fontFamily = LocalMonoFontFamily.current,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                    ),
                    cursorBrush = SolidColor(colors.ac),
                    modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp),
                    decorationBox = { inner ->
                        Box(Modifier.fillMaxSize()) {
                            if (active?.text.isNullOrEmpty()) {
                                Text(
                                    text = "SELECT * FROM sqlite_master;\n.tables · .schema · .mode json · .headers on · .open path.db",
                                    color = colors.dm,
                                    fontFamily = LocalMonoFontFamily.current,
                                    fontSize = 12.5.sp,
                                    lineHeight = 18.sp,
                                )
                            }
                            inner()
                        }
                    },
                )
                if (active == null) {
                    Text(
                        text = "Create a SQL tab to start.",
                        color = colors.dm,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
            }

            // Results / Schema / Console / History switcher
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PaneChip(
                    label = if (ws.results.isEmpty()) "Results" else "Results (${ws.results.size})",
                    selected = pane == SqlPane.RESULTS,
                    onClick = { pane = SqlPane.RESULTS },
                )
                PaneChip(
                    label = if (ws.schema.isEmpty()) "Schema" else "Schema (${ws.schema.size})",
                    selected = pane == SqlPane.SCHEMA,
                    onClick = { pane = SqlPane.SCHEMA },
                )
                PaneChip(
                    label = "Console",
                    selected = pane == SqlPane.CONSOLE,
                    onClick = { pane = SqlPane.CONSOLE },
                )
                PaneChip(
                    label = if (state.settings.sqlHistory.isEmpty()) "History" else "History (${state.settings.sqlHistory.size})",
                    selected = pane == SqlPane.HISTORY,
                    onClick = { pane = SqlPane.HISTORY },
                )
            }
            HorizontalDividerLine()

            Box(Modifier.fillMaxWidth().weight(0.66f)) {
                when (pane) {
                    SqlPane.RESULTS -> ResultsPane(vm, state, active)
                    SqlPane.SCHEMA -> SchemaPane(ws.schema, effectiveDb)
                    SqlPane.CONSOLE -> SqlConsolePane(ws, active != null)
                    SqlPane.HISTORY -> SqlHistoryPane(vm, state, active != null)
                }
            }
        }
    }
}

private fun SqlMode.displayLabel(): String = when (this) {
    SqlMode.TABLE -> "Table"
    SqlMode.LIST -> "List"
    SqlMode.CSV -> "CSV"
    SqlMode.JSON -> "JSON"
}

@Composable
private fun SqlTabChip(
    title: String,
    selected: Boolean,
    canClose: Boolean,
    onSelect: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = LocalPocketColors.current
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = Modifier
            .height(32.dp)
            .clip(shape)
            .background(if (selected) colors.pn2 else colors.bg)
            .border(1.dp, if (selected) colors.ac else colors.ln, shape)
            .clickable(role = Role.Tab, onClick = onSelect)
            .semantics {
                contentDescription = "SQL tab $title"
                this.selected = selected
            }
            .padding(start = 10.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = if (selected) colors.fg else colors.dm,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = LocalMonoFontFamily.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(112.dp),
        )
        PocketIconButton(
            icon = PocketIcons.Close,
            contentDescription = "Close SQL tab $title",
            onClick = onClose,
            enabled = canClose,
            size = 26.dp,
            iconSize = 11.dp,
        )
    }
}

@Composable
private fun SmallChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalPocketColors.current
    val shape = RoundedCornerShape(7.dp)
    Box(
        modifier = Modifier
            .heightIn(min = 28.dp)
            .clip(shape)
            .background(if (selected) colors.ac else colors.bg)
            .border(1.dp, if (selected) colors.ac else colors.ln, shape)
            .clickable(role = Role.Checkbox, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else colors.fg,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun PaneChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalPocketColors.current
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            .heightIn(min = 32.dp)
            .clip(shape)
            .background(if (selected) colors.ac.copy(alpha = 0.18f) else colors.bg)
            .border(1.dp, if (selected) colors.ac else colors.ln, shape)
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 9.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) colors.ac else colors.dm,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

/** Compact single-line bordered text input used for the database path. */
@Composable
private fun SqlTextInput(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
) {
    val colors = LocalPocketColors.current
    val shape = RoundedCornerShape(7.dp)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = TextStyle(
            color = colors.fg,
            fontFamily = LocalMonoFontFamily.current,
            fontSize = 11.5.sp,
        ),
        cursorBrush = SolidColor(colors.ac),
        modifier = modifier
            .height(32.dp)
            .clip(shape)
            .background(colors.pn)
            .border(1.dp, colors.ln, shape)
            .padding(horizontal = 8.dp),
        decorationBox = { inner ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        color = colors.dm,
                        fontFamily = LocalMonoFontFamily.current,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                inner()
            }
        },
    )
}

@Composable
private fun ResultsPane(vm: MainViewModel, state: MainUiState, active: com.pocketcode.app.ui.SqlTabUi?) {
    val colors = LocalPocketColors.current
    val ws = state.sqlWorkspace
    val selectedIndex = ws.selectedResultIndex.takeIf { it in ws.results.indices } ?: (ws.results.size - 1)
    val selected = ws.results.getOrNull(selectedIndex)

    Column(Modifier.fillMaxSize()) {
        if (ws.error != null) {
            Text(
                text = ws.error,
                color = colors.danger,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = LocalMonoFontFamily.current,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            )
            HorizontalDividerLine()
        }
        if (ws.results.isEmpty()) {
            if (ws.running) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        color = colors.ac,
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Executing SQL…",
                        color = colors.dm,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = if (active == null || active.text.isBlank()) "No query yet." else "No results.",
                        color = colors.fg,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "Tap Run to execute the script. Multiple statements are split safely (strings, comments and trigger bodies included). Meta commands: .tables, .schema [table], .headers on|off, .mode table|list|csv|json, .open path.",
                        color = colors.dm,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        text = "Database: ${vm.resolvedSqlDbPath()}",
                        color = colors.dm,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = LocalMonoFontFamily.current,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            return
        }
        if (ws.results.size > 1) {
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                itemsIndexed(ws.results) { index, result ->
                    val label = "${index + 1} ${result.action.ifBlank { "SQL" }}"
                    SmallChip(
                        label = label,
                        selected = index == selectedIndex,
                        onClick = { vm.sqlSelectResult(index) },
                    )
                }
            }
        }
        if (selected == null) return
        val totalMs = ws.results.sumOf { it.durationMs }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = selected.action.ifBlank { if (selected.isQuery) "QUERY" else "OK" },
                color = colors.ac,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = buildString {
                    if (selected.isQuery) {
                        append(selected.rows.size).append(if (selected.rows.size == 1) " row" else " rows")
                        append(" · ").append(selected.columns.size).append(if (selected.columns.size == 1) " col" else " cols")
                    } else {
                        append(selected.changes).append(if (selected.changes == 1) " change" else " changes")
                    }
                    append(" · ").append(formatSqlDuration(selected.durationMs))
                    if (ws.results.size > 1) append(" · total ").append(formatSqlDuration(totalMs))
                },
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = LocalMonoFontFamily.current,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        HorizontalDividerLine()
        if (selected.error != null) {
            Text(
                text = selected.error,
                color = colors.danger,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = LocalMonoFontFamily.current,
                modifier = Modifier.fillMaxWidth().padding(12.dp),
            )
        } else if (selected.isQuery) {
            ResultGrid(selected)
        } else {
            Box(Modifier.fillMaxSize().padding(14.dp)) {
                Text(
                    text = "Statement executed · ${selected.changes} row${if (selected.changes == 1) "" else "s"} affected",
                    color = colors.fg,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

private fun formatSqlDuration(ms: Long): String = when {
    ms >= 1000 -> String.format(java.util.Locale.US, "%.2f s", ms / 1000.0)
    else -> "$ms ms"
}

@Composable
private fun ResultGrid(result: SqlStatementResult) {
    val colors = LocalPocketColors.current
    val hScroll = rememberScrollState()
    val widths = remember(result) {
        result.columns.mapIndexed { index, column ->
            val longestCell = result.rows.asSequence().take(200)
                .map { row -> row.getOrNull(index)?.length ?: 4 }
                .maxOrNull() ?: 4
            val chars = maxOf(column.length, longestCell).coerceIn(4, 42)
            (chars * 7.4f + 20f).dp
        }
    }
    val rows = remember(result) { result.rows.take(1000) }
    Box(Modifier.fillMaxSize().horizontalScroll(hScroll).verticalScroll(rememberScrollState())) {
        Column(Modifier.padding(bottom = 12.dp)) {
            Row(Modifier.background(colors.pn2)) {
                result.columns.forEachIndexed { index, column ->
                    GridCell(
                        text = column,
                        width = widths.getOrElse(index) { 100.dp },
                        header = true,
                    )
                }
            }
            HorizontalDividerLine()
            rows.forEachIndexed { rowIndex, row ->
                Row(
                    Modifier.background(if (rowIndex % 2 == 1) colors.pn.copy(alpha = 0.55f) else Color.Transparent),
                ) {
                    for (colIndex in result.columns.indices) {
                        GridCell(
                            text = row.getOrNull(colIndex),
                            width = widths.getOrElse(colIndex) { 100.dp },
                            header = false,
                        )
                    }
                }
            }
            if (result.rows.size > rows.size) {
                Text(
                    text = "Showing first ${rows.size} of ${result.rows.size} rows",
                    color = colors.dm,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun GridCell(text: String?, width: Dp, header: Boolean) {
    val colors = LocalPocketColors.current
    Text(
        text = text ?: "NULL",
        color = when {
            header -> colors.fg
            text == null -> colors.dm
            else -> colors.fg
        },
        fontFamily = LocalMonoFontFamily.current,
        fontSize = 12.sp,
        fontWeight = if (header) FontWeight.SemiBold else FontWeight.Normal,
        fontStyle = if (!header && text == null) androidx.compose.ui.text.font.FontStyle.Italic else null,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.width(width).padding(horizontal = 8.dp, vertical = 6.dp),
    )
}

@Composable
private fun SchemaPane(schema: List<SqlTableInfo>, effectiveDb: String) {
    val colors = LocalPocketColors.current
    if (schema.isEmpty()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "No schema loaded yet.",
                color = colors.fg,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = "Run `.tables` or `.schema` to inspect tables and columns from $effectiveDb.",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 6.dp),
    ) {
        items(schema, key = { it.name }) { table ->
            SchemaTableRow(table)
        }
    }
}

@Composable
private fun SchemaTableRow(table: SqlTableInfo) {
    val colors = LocalPocketColors.current
    var expanded by remember(table.name) { mutableStateOf(true) }
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { expanded = !expanded }
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (expanded) PocketIcons.ChevronDown else PocketIcons.ChevronUp,
                contentDescription = if (expanded) "Collapse ${table.name}" else "Expand ${table.name}",
                tint = colors.dm,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = table.name,
                color = colors.fg,
                fontFamily = LocalMonoFontFamily.current,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "${table.columns.size} col${if (table.columns.size == 1) "" else "s"}",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (expanded) {
            Column(Modifier.padding(start = 32.dp, end = 12.dp, bottom = 6.dp)) {
                if (table.sql.isNotBlank()) {
                    Text(
                        text = table.sql.replace(Regex("\\s+"), " ").trim(),
                        color = colors.dm,
                        fontFamily = LocalMonoFontFamily.current,
                        fontSize = 10.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
                for (col in table.columns) {
                    SchemaColumnRow(col)
                }
            }
        }
        HorizontalDividerLine()
    }
}

@Composable
private fun SchemaColumnRow(col: SqlColumnInfo) {
    val colors = LocalPocketColors.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = col.name,
            color = colors.fg,
            fontFamily = LocalMonoFontFamily.current,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (col.type.isNotBlank()) {
            Text(
                text = col.type,
                color = colors.dm,
                fontFamily = LocalMonoFontFamily.current,
                fontSize = 11.sp,
                maxLines = 1,
            )
        }
        if (col.primaryKey) {
            SchemaBadge("PK", colors.ac)
        }
        if (col.notNull && !col.primaryKey) {
            SchemaBadge("NOT NULL", colors.dm)
        }
    }
}

@Composable
private fun SchemaBadge(label: String, tint: Color) {
    val colors = LocalPocketColors.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(colors.pn2)
            .padding(horizontal = 5.dp, vertical = 1.dp),
    ) {
        Text(
            text = label,
            color = tint,
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun SqlConsolePane(ws: com.pocketcode.app.ui.SqlWorkspaceUi, hasTab: Boolean) {
    val colors = LocalPocketColors.current
    if (ws.consoleLines.isEmpty()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = if (ws.running) "Running…" else "Console is empty.",
                color = colors.fg,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = "Engine output (formatted tables, messages and errors) appears here after Run.",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        return
    }
    val listState = rememberLazyListState()
    val count = ws.consoleLines.size
    LaunchedEffect(count) {
        if (count > 0) runCatching { listState.scrollToItem(count - 1) }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    ) {
        itemsIndexed(ws.consoleLines, key = { index, _ -> "sql-console:$index" }) { _, line ->
            AnsiLineText(line = line, baseColor = colors.fg, fontSize = 12.sp, wrap = true)
        }
    }
}

@Composable
private fun SqlHistoryPane(vm: MainViewModel, state: MainUiState, hasTab: Boolean) {
    val colors = LocalPocketColors.current
    val history = state.settings.sqlHistory
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (history.isEmpty()) "No SQL history yet." else "${history.size} recent script${if (history.size == 1) "" else "s"}",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            if (history.isNotEmpty()) {
                PocketButton(
                    text = "Clear history",
                    onClick = { vm.clearSqlHistory() },
                    height = 34.dp,
                )
            }
        }
        HorizontalDividerLine()
        if (history.isEmpty()) {
            Text(
                text = "Each script you run is saved here (up to 100). Tap an entry to load it into the editor.",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(16.dp),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 4.dp),
            ) {
                itemsIndexed(history, key = { index, sql -> "sql-history:$index:${sql.hashCode()}" }) { _, sql ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                vm.sqlLoadHistory(sql)
                                if (!hasTab) Unit
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = sql.replace(Regex("\\s+"), " ").trim(),
                            color = colors.fg,
                            fontFamily = LocalMonoFontFamily.current,
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    HorizontalDividerLine()
                }
            }
        }
    }
}
