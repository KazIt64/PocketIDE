package com.pocketcode.app.ui.panels

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcode.app.data.workspace.run.AnsiLine
import com.pocketcode.app.data.workspace.run.InlineStdinLogic
import com.pocketcode.app.data.workspace.run.OnlineLogic
import com.pocketcode.app.ui.MainUiState
import com.pocketcode.app.ui.MainViewModel
import com.pocketcode.app.ui.theme.HorizontalDividerLine
import com.pocketcode.app.ui.theme.LocalMonoFontFamily
import com.pocketcode.app.ui.theme.LocalPocketColors
import com.pocketcode.app.ui.theme.PocketButton
import com.pocketcode.app.ui.theme.PocketIcons
import com.pocketcode.app.ui.theme.PocketToggleChip

/**
 * Run / Output console. Engine runs execute in isolated processes and their
 * stdout/stderr (with ANSI colors) stream into [MainUiState.runConsole].
 */
@Composable
fun RunPanel(vm: MainViewModel, state: MainUiState) {
    val colors = LocalPocketColors.current
    val console = state.runConsole
    val tab = state.activeTab
    val engineForTab = tab?.let { vm.selectedEngineFor(it.path) }
    val canRun = tab != null && !tab.readOnly && engineForTab != null
    val running = console.running
    val truncatedPath = console.sourcePath?.let { it.substringAfterLast('/') }
    var stdinText by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val lineCount = console.lines.size
    val inlineInteractive = running && console.stdinEnabled
    val inlineBesidePrompt = inlineInteractive &&
        InlineStdinLogic.canTypeInlineBesidePrompt(console.lines, console.endsWithNewline, state.isWide)
    val hasStartingItem = console.lines.isEmpty() && running
    val totalConsoleItems = (if (hasStartingItem) 1 else 0) +
        (if (inlineBesidePrompt) lineCount - 1 else lineCount) +
        (if (inlineInteractive) 1 else 0)

    LaunchedEffect(running) {
        if (!running) stdinText = ""
    }

    LaunchedEffect(inlineBesidePrompt, lineCount) {
        if (inlineBesidePrompt) runCatching { focusRequester.requestFocus() }
    }

    LaunchedEffect(lineCount, totalConsoleItems) {
        if (totalConsoleItems > 0) runCatching { listState.scrollToItem(totalConsoleItems - 1) }
    }

    Column(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Run / Output",
                    color = colors.fg,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                PocketButton(
                    text = "SQL workspace",
                    onClick = { vm.openSqlWorkspace() },
                    height = 38.dp,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (tab == null) {
                    Text(
                        text = "Open a file to run it.",
                        color = colors.dm,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Text(
                        text = tab.path,
                        color = colors.fg,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = LocalMonoFontFamily.current,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    EnginePill(
                        label = when {
                            engineForTab != null -> engineForTab.displayName
                            tab.readOnly -> "Read-only"
                            else -> "No engine"
                        },
                        selected = engineForTab != null,
                    )
                }
            }
            if (!running && console.engineName.isNotEmpty()) {
                val statusColor = when {
                    console.error != null -> colors.danger
                    console.stopped -> colors.ok
                    console.exitCode == 0 -> colors.ok
                    console.exitCode != null -> colors.danger
                    console.signal != null -> colors.danger
                    else -> colors.dm
                }
                val statusText = buildString {
                    append(console.engineName)
                    if (truncatedPath != null) append(" · $truncatedPath")
                    if (console.stopped) append(" · stopped")
                    if (console.signal != null) append(" · signal ${console.signal}")
                    if (console.exitCode != null) append(" · exit ${console.exitCode}")
                }
                Text(
                    text = statusText,
                    color = statusColor,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = LocalMonoFontFamily.current,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        HorizontalDividerLine()
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when {
                console.guidance != null -> RunGuidance(
                    message = console.guidance,
                    canEnableOnline = console.guidanceCanEnableOnline,
                    canOpenRuntimes = console.guidanceCanOpenRuntimes,
                    canOpenMapping = console.guidanceCanOpenMapping,
                    onlineHost = OnlineLogic.hostOf(state.settings.onlineEndpoint),
                    onOpenRuntimes = { vm.openRuntimes() },
                    onEnableOnline = { vm.requestOnlineFallback(true) },
                    onOpenMapping = { vm.openSettings() },
                    onDismiss = { vm.dismissRunGuidance() },
                )
                console.lines.isEmpty() && !running -> {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (tab == null) "No output yet." else "Tap Run to execute ${tab.path.substringAfterLast('/')}.",
                            color = colors.dm,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = "Python, JavaScript, Lua, SQLite and Java run fully on-device. C/C++, Rust, Go, PHP and Kotlin use the optional Alpine Linux runtime; online fallback is opt-in. Output appears here with ANSI colors; tap directly in the output while running to type input inline.",
                            color = colors.dm,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                else -> {
                    val staticLines = if (inlineBesidePrompt) console.lines.dropLast(1) else console.lines
                    val tapModifier = if (inlineInteractive) {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            runCatching { focusRequester.requestFocus() }
                        }
                    } else {
                        Modifier
                    }
                    val wellShape = RoundedCornerShape(14.dp)
                    val containerModifier = if (colors.classicUi) {
                        Modifier.fillMaxSize()
                    } else {
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .clip(wellShape)
                            .background(colors.edbg)
                            .border(1.dp, colors.ln, wellShape)
                    }
                    Column(modifier = containerModifier) {
                        Row(
                            modifier = if (colors.classicUi) {
                                Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 2.dp)
                            } else {
                                Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 2.dp)
                            },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (inlineInteractive) "OUTPUT · tap to type" else "OUTPUT",
                                color = colors.dm,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.weight(1f),
                            )
                            if (running) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(12.dp),
                                    color = colors.ac,
                                    strokeWidth = 1.5.dp,
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            PocketToggleChip(
                                label = "Wrap",
                                selected = console.wrap,
                                onClick = { vm.setRunWrap(!console.wrap) },
                                mono = false,
                            )
                        }
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize().then(tapModifier),
                            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 12.dp),
                        ) {
                            if (console.lines.isEmpty() && running) {
                                item(key = "run-starting") {
                                    Text(
                                        text = "Running ${console.engineName.ifEmpty { "engine" }}…",
                                        color = colors.dm,
                                        fontFamily = LocalMonoFontFamily.current,
                                        fontSize = 12.sp,
                                        lineHeight = 12.sp * 1.35f,
                                    )
                                }
                            }
                            itemsIndexed(
                                items = staticLines,
                                key = { index, _ -> "run-line:$index" },
                            ) { _, line ->
                                AnsiLineText(
                                    line = line,
                                    baseColor = colors.fg,
                                    wrap = console.wrap,
                                )
                            }
                            if (inlineInteractive) {
                                item(key = "run-inline-stdin") {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        if (inlineBesidePrompt) {
                                            AnsiLineText(
                                                line = console.lines.last(),
                                                baseColor = colors.fg,
                                                wrap = false,
                                            )
                                        }
                                        BasicTextField(
                                            value = stdinText,
                                            onValueChange = { next ->
                                                val split = InlineStdinLogic.splitInput(next)
                                                for (committed in split.committedLines) {
                                                    vm.stdinRun(committed + "\n")
                                                }
                                                stdinText = split.remainingDraft
                                            },
                                            singleLine = true,
                                            textStyle = TextStyle(
                                                color = colors.ac,
                                                fontFamily = LocalMonoFontFamily.current,
                                                fontSize = 12.sp,
                                                lineHeight = 12.sp * 1.35f,
                                            ),
                                            cursorBrush = SolidColor(colors.ac),
                                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                            keyboardActions = KeyboardActions(
                                                onSend = {
                                                    vm.stdinRun(stdinText + "\n")
                                                    stdinText = ""
                                                },
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .focusRequester(focusRequester)
                                                .semantics { contentDescription = "Inline terminal input" },
                                            decorationBox = { inner ->
                                                Box(contentAlignment = Alignment.CenterStart) {
                                                    if (stdinText.isEmpty() && !inlineBesidePrompt) {
                                                        Text(
                                                            text = "Type input and press Enter…",
                                                            color = colors.dm.copy(alpha = 0.65f),
                                                            fontFamily = LocalMonoFontFamily.current,
                                                            fontSize = 12.sp,
                                                            lineHeight = 12.sp * 1.35f,
                                                        )
                                                    }
                                                    inner()
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (console.error != null) {
            Text(
                text = console.error,
                color = colors.danger,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        HorizontalDividerLine()
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PocketButton(
                text = "Run",
                onClick = { vm.runRequested() },
                primary = true,
                enabled = canRun && !running,
                height = 42.dp,
                leadingIcon = PocketIcons.Play,
            )
            PocketButton(
                text = "Stop",
                onClick = { vm.stopRun() },
                enabled = running,
                height = 42.dp,
                leadingIcon = PocketIcons.Stop,
            )
            PocketButton(
                text = "Clear",
                onClick = { vm.clearRun() },
                enabled = console.lines.isNotEmpty() || console.error != null || console.guidance != null,
                height = 42.dp,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Engines:",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
            )
            val engines = vm.availableEngines
            for (engine in engines) {
                val selected = engineForTab == engine.id || console.engineId == engine.id
                EnginePill(label = engine.id.displayName, selected = selected)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RunGuidance(
    message: String,
    canEnableOnline: Boolean,
    canOpenRuntimes: Boolean,
    canOpenMapping: Boolean,
    onlineHost: String,
    onOpenRuntimes: () -> Unit,
    onEnableOnline: () -> Unit,
    onOpenMapping: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalPocketColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "Set up a runner for this file",
            color = colors.fg,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Medium,
        )
        Text(
            text = message,
            color = colors.dm,
            style = MaterialTheme.typography.bodyMedium,
        )
        if (canEnableOnline) {
            val hostText = if (onlineHost.isNotBlank()) " to $onlineHost" else ""
            Text(
                text = "Want to run it without downloading Linux? The online runner is off by default and will ask your permission before sending code over HTTPS$hostText.",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (canOpenRuntimes) {
                PocketButton(
                    text = "Install in Runtimes",
                    onClick = onOpenRuntimes,
                    primary = true,
                    height = 42.dp,
                    leadingIcon = PocketIcons.Down,
                )
            }
            if (canEnableOnline) {
                PocketButton(
                    text = "Run online instead",
                    onClick = onEnableOnline,
                    height = 42.dp,
                    leadingIcon = PocketIcons.Play,
                )
            }
            if (canOpenMapping) {
                PocketButton(
                    text = "Change runner",
                    onClick = onOpenMapping,
                    height = 42.dp,
                    leadingIcon = PocketIcons.Gear,
                )
            }
            PocketButton(
                text = "Dismiss",
                onClick = onDismiss,
                height = 42.dp,
            )
        }
    }
}

@Composable
private fun EnginePill(label: String, selected: Boolean) {
    val colors = LocalPocketColors.current
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            .heightIn(min = 26.dp)
            .clip(shape)
            .background(if (selected) colors.ac.copy(alpha = 0.16f) else colors.bg)
            .border(1.dp, if (selected) colors.ac else colors.ln, shape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) colors.ac else colors.dm,
            fontFamily = LocalMonoFontFamily.current,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/** Renders one ANSI-parsed console line with 24-bit/256/16 colors and bold. */
@Composable
fun AnsiLineText(
    line: AnsiLine,
    baseColor: Color,
    modifier: Modifier = Modifier,
    wrap: Boolean = true,
    fontSize: TextUnit = 12.sp,
) {
    val annotated: AnnotatedString = remember(line, baseColor) {
        buildAnnotatedString {
            if (line.spans.isEmpty()) {
                append(" ")
            } else {
                for (span in line.spans) {
                    val style = SpanStyle(
                        color = span.style.fg?.let { Color(it) } ?: baseColor,
                        background = span.style.bg?.let { Color(it) } ?: Color.Unspecified,
                        fontWeight = if (span.style.bold) FontWeight.Bold else null,
                    )
                    withStyle(style) { append(span.text) }
                }
            }
        }
    }
    Text(
        text = annotated,
        fontFamily = LocalMonoFontFamily.current,
        fontSize = fontSize,
        lineHeight = fontSize * 1.35f,
        softWrap = wrap,
        maxLines = if (wrap) Int.MAX_VALUE else 1,
        overflow = if (wrap) TextOverflow.Clip else TextOverflow.Ellipsis,
        modifier = modifier,
    )
}
