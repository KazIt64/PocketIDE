package com.pocketcode.app.ui.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pocketcode.app.ads.CodeCoinPolicy
import com.pocketcode.app.ads.GatedAction
import com.pocketcode.app.ads.RewardGoal
import com.pocketcode.app.ads.findActivity
import com.pocketcode.app.data.projects.ProjectFile
import com.pocketcode.app.data.projects.Templates
import com.pocketcode.app.data.update.UpdatePhase
import com.pocketcode.app.data.update.UpdateText
import com.pocketcode.app.data.workspace.ConflictResolution
import com.pocketcode.app.data.workspace.ImportConflictChoice
import com.pocketcode.app.ui.InputAction
import com.pocketcode.app.ui.MainUiState
import com.pocketcode.app.ui.MainViewModel
import com.pocketcode.app.ui.Overlay
import com.pocketcode.app.ui.rememberAutoFocus
import com.pocketcode.app.ui.theme.HorizontalDividerLine
import com.pocketcode.app.ui.theme.LocalPocketColors
import com.pocketcode.app.ui.theme.PocketButton
import com.pocketcode.app.ui.theme.PocketIconButton
import com.pocketcode.app.ui.theme.PocketIcons
import com.pocketcode.app.ui.theme.PocketTextField
import com.pocketcode.app.ui.theme.PocketToggleChip

/** Centered card dialog used by every command-palette-style overlay. */
@Composable
fun OverlayFrame(
    title: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    maxWidth: Dp = 560.dp,
    showClose: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalPocketColors.current
    val shape = RoundedCornerShape(16.dp)
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding()
                .padding(horizontal = 12.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = modifier
                    .widthIn(max = maxWidth)
                    .fillMaxWidth()
                    .heightIn(max = 720.dp)
                    .clip(shape)
                    .background(colors.pn)
                    .border(1.dp, colors.ln, shape),
            ) {
                if (title.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .padding(start = 16.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = title,
                            color = colors.fg,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (showClose) {
                            PocketIconButton(PocketIcons.Close, "Close", onClose, size = 44.dp, iconSize = 18.dp)
                        }
                    }
                    HorizontalDividerLine()
                }
                content()
            }
        }
    }
}

@Composable
fun InputOverlay(vm: MainViewModel, overlay: Overlay.Input) {
    val colors = LocalPocketColors.current
    val state by vm.state.collectAsState()
    var value by remember(overlay) { mutableStateOf(overlay.initial) }
    val focus = rememberAutoFocus()
    val trimmed = value.trim()
    val isTerminalRename = overlay.action is InputAction.RenameTerminal
    val invalidChars = !isTerminalRename &&
        (value.contains('/') || value.contains('\\') || trimmed == "." || trimmed == "..")
    val showError = value.isNotEmpty() && invalidChars
    val canSubmit = trimmed.isNotEmpty() && !invalidChars && trimmed.length <= 48
    val submitLabel = when (overlay.action) {
        is InputAction.Rename -> "Rename"
        is InputAction.RenameTerminal -> "Rename"
        is InputAction.NewFile -> "Create file"
        is InputAction.NewFolder -> "Create folder"
        is InputAction.NewProject -> "Create project"
    }
    val placeholder = when (overlay.action) {
        is InputAction.NewFile -> "File name, e.g. index.html"
        is InputAction.NewFolder -> "Folder name, e.g. src"
        is InputAction.Rename -> "New name"
        is InputAction.RenameTerminal -> "Terminal tab title"
        is InputAction.NewProject -> "Project name, e.g. my-website"
    }
    val submit = { if (canSubmit) vm.confirmInput(overlay.action, value) }

    OverlayFrame(title = overlay.title, onClose = { vm.closeOverlay() }, maxWidth = 460.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PocketTextField(
                value = value,
                onValueChange = { value = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = placeholder,
                isError = showError,
                focusRequester = focus,
                onEnter = { submit() },
            )
            if (showError) {
                Text(
                    text = "Names can't contain / or \\ and can't be . or ..",
                    color = colors.danger,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (overlay.hint.isNotEmpty()) {
                Text(
                    text = overlay.hint,
                    color = colors.dm,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = com.pocketcode.app.ui.theme.LocalMonoFontFamily.current,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (overlay.action is InputAction.NewProject) {
                Text(
                    text = "Template",
                    color = colors.dm,
                    style = MaterialTheme.typography.labelMedium,
                )
                TemplateCards(
                    templates = Templates.ALL,
                    selectedId = state.newProjectTemplateId,
                    onSelect = { vm.setNewProjectTemplateId(it) },
                    maxHeight = 200.dp,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PocketButton("Cancel", { vm.closeOverlay() }, height = 44.dp)
                Spacer(Modifier.width(8.dp))
                PocketButton(submitLabel, { submit() }, primary = true, enabled = canSubmit, height = 44.dp)
            }
        }
    }
}

@Composable
fun ConfirmDeleteOverlay(vm: MainViewModel, state: MainUiState, overlay: Overlay.ConfirmDelete) {
    val colors = LocalPocketColors.current
    val paths = overlay.paths
    val first = paths.firstOrNull() ?: return
    val multiple = paths.size > 1
    val name = first.substringAfterLast('/')
    val isDir = multiple || state.files.firstOrNull { it.path == first }?.size == -1L
    OverlayFrame(
        title = if (multiple) "Delete ${paths.size} items?" else if (isDir) "Delete folder?" else "Delete file?",
        onClose = { vm.closeOverlay() },
        maxWidth = 460.dp,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(PocketIcons.Warning, contentDescription = null, tint = colors.danger, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (multiple) paths.joinToString("\n") else first,
                    color = colors.fg,
                    fontFamily = com.pocketcode.app.ui.theme.LocalMonoFontFamily.current,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = if (multiple) 4 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = when {
                    multiple -> "These ${paths.size} items and their contents will be deleted from your folder and the local mirror. This can't be undone."
                    isDir -> "\"$name\" and everything inside it will be deleted from your folder and the local mirror. This can't be undone."
                    else -> "\"$name\" will be deleted from your folder and the local mirror. This can't be undone."
                },
                color = colors.dm,
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PocketButton("Cancel", { vm.closeOverlay() }, height = 44.dp)
                Spacer(Modifier.width(8.dp))
                PocketButton("Delete", { vm.confirmDelete(paths) }, destructive = true, height = 44.dp)
            }
        }
    }
}

/** Batch import collision prompt: Replace / Keep both / Skip, optional apply-to-all. */
@Composable
fun ImportConflictDialog(vm: MainViewModel, state: MainUiState) {
    val conflict = state.importConflict ?: return
    val colors = LocalPocketColors.current
    var applyAll by remember(conflict.targetPath, conflict.index) { mutableStateOf(false) }
    val parent = conflict.targetPath.substringBeforeLast('/', "")
    OverlayFrame(
        title = if (conflict.isDirectory) "Folder already exists" else "File already exists",
        onClose = { vm.cancelImport() },
        maxWidth = 500.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.edbg)
                    .border(1.dp, colors.ln, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(PocketIcons.Warning, contentDescription = null, tint = colors.danger, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = conflict.targetPath,
                        color = colors.fg,
                        fontFamily = com.pocketcode.app.ui.theme.LocalMonoFontFamily.current,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (conflict.total > 1) {
                        Text(
                            text = "Item ${conflict.index} of ${conflict.total}",
                            color = colors.dm,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            Text(
                text = buildString {
                    append("\"${conflict.sourceName}\" ")
                    append(if (conflict.isDirectory) "matches a folder that already exists " else "already exists ")
                    append(if (parent.isEmpty()) "in the project root." else "in /$parent.")
                    if (conflict.isDirectory) append(" Choose Keep both to save the imported file with a new name.")
                },
                color = colors.dm,
                style = MaterialTheme.typography.bodyLarge,
            )
            if (conflict.total > 1) {
                PocketToggleChip(
                    label = if (applyAll) "Apply to all remaining" else "Apply to all",
                    selected = applyAll,
                    onClick = { applyAll = !applyAll },
                    mono = false,
                )
            }
            if (!conflict.isDirectory) {
                PocketButton(
                    text = "Replace",
                    onClick = { vm.resolveImportConflict(ImportConflictChoice.REPLACE, applyAll) },
                    modifier = Modifier.fillMaxWidth(),
                    primary = true,
                    height = 46.dp,
                )
            }
            PocketButton(
                text = "Keep both",
                onClick = { vm.resolveImportConflict(ImportConflictChoice.KEEP_BOTH, applyAll) },
                modifier = Modifier.fillMaxWidth(),
                primary = conflict.isDirectory,
                height = 46.dp,
            )
            PocketButton(
                text = "Skip",
                onClick = { vm.resolveImportConflict(ImportConflictChoice.SKIP, applyAll) },
                modifier = Modifier.fillMaxWidth(),
                height = 46.dp,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PocketButton("Cancel import", { vm.cancelImport() }, height = 44.dp)
            }
        }
    }
}

/** External-change conflict prompt (docs/NATIVE_MIGRATION.md §3.6). */
@Composable
fun ConflictDialog(vm: MainViewModel, state: MainUiState) {
    val conflict = state.conflict ?: return
    val colors = LocalPocketColors.current
    val cancelOnDismiss: () -> Unit = { vm.handleEscape() }
    OverlayFrame(title = conflict.title, onClose = cancelOnDismiss, maxWidth = 500.dp) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.edbg)
                    .border(1.dp, colors.ln, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(PocketIcons.Warning, contentDescription = null, tint = colors.danger, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = conflict.path,
                    color = colors.fg,
                    fontFamily = com.pocketcode.app.ui.theme.LocalMonoFontFamily.current,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = conflict.message,
                color = colors.dm,
                style = MaterialTheme.typography.bodyLarge,
            )
            Spacer(Modifier.width(2.dp))
            conflict.decision.options.forEachIndexed { index, option ->
                val primary = index == 0 && option.resolution != ConflictResolution.CANCEL && option.resolution != ConflictResolution.CANCEL_MOVE
                PocketButton(
                    text = option.label,
                    onClick = { vm.resolveConflict(option.resolution) },
                    modifier = Modifier.fillMaxWidth(),
                    primary = primary,
                    destructive = !primary && (option.resolution == ConflictResolution.DELETE_ANYWAY),
                    height = 46.dp,
                )
            }
        }
    }
}

/** In-app banners: transient message, SAF push failure retry, provider unreachable. */
@Composable
fun PocketBanners(vm: MainViewModel, state: MainUiState) {
    val colors = LocalPocketColors.current
    state.message?.let { message ->
        Banner(
            text = message,
            background = colors.pn2,
            accentText = null,
        )
    }
    state.pushFailure?.let { failure ->
        Banner(
            text = "Couldn't save to folder: $failure",
            background = colors.danger.copy(alpha = 0.16f),
            actionLabel = "Retry",
            actionSecondary = null,
            onAction = { vm.retryFailedPushes() },
            onSecondary = null,
        )
    }
    if (state.providerUnreachable) {
        Banner(
            text = "Can't reach the project folder. Your edits are saved locally.",
            background = colors.danger.copy(alpha = 0.16f),
            actionLabel = "Retry",
            actionSecondary = "Reopen",
            onAction = { vm.retryProvider() },
            onSecondary = { vm.reopenFolderPicker() },
        )
    }
    UpdateBanner(vm, state)
}

@Composable
private fun UpdateBanner(vm: MainViewModel, state: MainUiState) {
    val colors = LocalPocketColors.current
    val update = state.update
    val release = update.release ?: return
    if (update.bannerDismissed) return
    when (update.phase) {
        UpdatePhase.AVAILABLE -> Banner(
            text = "PocketIDE ${release.displayVersion} is available (${UpdateText.formatBytes(release.assetSize)}).",
            background = colors.ac.copy(alpha = 0.16f),
            actionLabel = "Update",
            actionSecondary = "Later",
            onAction = { vm.downloadUpdate() },
            onSecondary = { vm.dismissUpdateBanner() },
        )
        UpdatePhase.DOWNLOADING -> Banner(
            text = if (update.totalBytes > 0L) {
                "Downloading PocketIDE ${release.displayVersion}… ${update.percent}%"
            } else {
                "Downloading PocketIDE ${release.displayVersion}…"
            },
            background = colors.ac.copy(alpha = 0.16f),
            actionLabel = "View",
            actionSecondary = "Cancel",
            onAction = { vm.openSettings() },
            onSecondary = { vm.cancelUpdateDownload() },
        )
        UpdatePhase.VERIFYING -> Banner(
            text = "Verifying PocketIDE ${release.displayVersion}…",
            background = colors.ac.copy(alpha = 0.16f),
            actionLabel = "View",
            onAction = { vm.openSettings() },
        )
        UpdatePhase.READY -> Banner(
            text = "PocketIDE ${release.displayVersion} is ready to install.",
            background = colors.ac.copy(alpha = 0.16f),
            actionLabel = "Install",
            actionSecondary = "Later",
            onAction = { vm.installUpdate() },
            onSecondary = { vm.dismissUpdateBanner() },
        )
        UpdatePhase.NEEDS_PERMISSION -> Banner(
            text = "Allow installs to finish updating to PocketIDE ${release.displayVersion}.",
            background = colors.ac.copy(alpha = 0.16f),
            actionLabel = "Allow",
            actionSecondary = "Later",
            onAction = { vm.installUpdate() },
            onSecondary = { vm.dismissUpdateBanner() },
        )
        UpdatePhase.INSTALLING -> Banner(
            text = "Confirm the update in Android's installer.",
            background = colors.ac.copy(alpha = 0.16f),
            actionLabel = "View",
            onAction = { vm.openSettings() },
        )
        UpdatePhase.MANUAL_REQUIRED -> Banner(
            text = "PocketIDE ${release.displayVersion} needs a manual install (signing key changed).",
            background = colors.danger.copy(alpha = 0.16f),
            actionLabel = "Release page",
            actionSecondary = "Later",
            onAction = { vm.openUpdateReleasePage() },
            onSecondary = { vm.dismissUpdateBanner() },
        )
        UpdatePhase.FAILED -> Banner(
            text = update.message ?: "Couldn't update PocketIDE.",
            background = colors.danger.copy(alpha = 0.16f),
            actionLabel = "Retry",
            actionSecondary = "Details",
            onAction = { vm.downloadUpdate() },
            onSecondary = { vm.openSettings() },
        )
        else -> Unit
    }
}

@Composable
private fun Banner(
    text: String,
    background: Color,
    actionLabel: String? = null,
    actionSecondary: String? = null,
    onAction: (() -> Unit)? = null,
    onSecondary: (() -> Unit)? = null,
    accentText: Color? = null,
) {
    val colors = LocalPocketColors.current
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(background)
                .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = text,
                color = accentText ?: colors.fg,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f).padding(vertical = 4.dp),
            )
            if (actionSecondary != null && onSecondary != null) {
                BannerAction(actionSecondary, onSecondary)
            }
            if (actionLabel != null && onAction != null) {
                BannerAction(actionLabel, onAction)
            }
        }
        HorizontalDividerLine()
    }
}

@Composable
private fun BannerAction(label: String, onClick: () -> Unit) {
    val colors = LocalPocketColors.current
    Box(
        modifier = Modifier
            .heightIn(min = 36.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = colors.ac,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** Helper shared by the delete prompt (kept public for tests / future panels). */
fun isDirectoryEntry(files: List<ProjectFile>, path: String): Boolean =
    files.firstOrNull { it.path == path }?.size == -1L

// ---------------------------------------------------------------------
// Template card selector for "New project from template"
// ---------------------------------------------------------------------

@Composable
fun TemplateCards(
    templates: List<com.pocketcode.app.data.projects.ProjectTemplate>,
    selectedId: String,
    onSelect: (String) -> Unit,
    maxHeight: Dp = 440.dp,
) {
    val colors = LocalPocketColors.current
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(
            items = templates,
            key = { it.id },
        ) { tpl ->
            val selected = selectedId == tpl.id
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClick = { onSelect(tpl.id) }),
                colors = CardDefaults.cardColors(
                    containerColor = if (selected) colors.ac.copy(alpha = 0.15f) else colors.bg,
                    contentColor = colors.fg,
                ),
                shape = RoundedCornerShape(8.dp),
            ) {
                Column(
                    modifier = Modifier
                        .padding(12.dp)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = tpl.name,
                            color = colors.fg,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        if (selected) {
                            Icon(
                                imageVector = PocketIcons.Check,
                                contentDescription = "Selected",
                                tint = colors.ac,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    Text(
                        text = tpl.desc,
                        color = colors.dm,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = tpl.group,
                            color = colors.dm,
                            style = MaterialTheme.typography.labelSmall,
                        )
                        Text(
                            text = tpl.main,
                            color = colors.dm,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = com.pocketcode.app.ui.theme.LocalMonoFontFamily.current,
                        )
                    }
                }
            }
        }
    }
}

/** Single-currency CodeCoins wallet & Unity Ads rewarded dialog. */
@Composable
fun CodeCoinsDialog(vm: MainViewModel, state: MainUiState) {
    val prompt = state.codeCoinsDialog ?: return
    val colors = LocalPocketColors.current
    val coins = state.codeCoins
    val context = LocalContext.current

    LaunchedEffect(prompt, coins.cooldownRemainingSec) {
        if (coins.cooldownRemainingSec > 0L) {
            delay(1_000L)
            vm.refreshCodeCoinsTimers()
        }
    }

    OverlayFrame(
        title = "CodeCoins",
        onClose = { vm.closeCodeCoinsDialog() },
        maxWidth = 440.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Balance card
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.bg)
                    .border(1.dp, colors.ln, RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = PocketIcons.Star,
                    contentDescription = null,
                    tint = colors.run,
                    modifier = Modifier.size(26.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (coins.freePassActive) {
                            "${coins.balanceLabel} CodeCoins · Free ${coins.freePassRemainingLabel}"
                        } else {
                            "${coins.balanceLabel} CodeCoins"
                        },
                        color = colors.fg,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (coins.freePassActive) {
                            "12h Free Pass active — no CodeCoins spent for ${coins.freePassRemainingLabel}."
                        } else {
                            "Coding, running, terminal, Swing export & Wi-Fi preview are always free."
                        },
                        color = if (coins.freePassActive) colors.ok else colors.dm,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            // Optional shortfall banner when opened by a gated feature
            val required = prompt.requiredAction
            if (required != null) {
                val neededTenths = (required.costTenths - coins.balanceTenths).coerceAtLeast(0)
                val costLabel = CodeCoinPolicy.format(required.costTenths)
                val notice = if (neededTenths > 0) {
                    "${required.label} costs $costLabel CodeCoins — earn ${CodeCoinPolicy.format(neededTenths)} more to continue."
                } else {
                    "You have enough CodeCoins for ${required.label}."
                }
                Text(
                    text = notice,
                    color = colors.ac,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
            }

            // Action cost summary
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.pn2)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "COSTS",
                    color = colors.dm,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                for (action in GatedAction.entries) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = action.label,
                            color = colors.fg,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = "${CodeCoinPolicy.format(action.costTenths)} coins",
                            color = colors.dm,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }

            // Live ad status feedback
            if (!coins.statusMessage.isNullOrBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (coins.loadingAd) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = colors.ac,
                            strokeWidth = 2.dp,
                        )
                    }
                    Text(
                        text = coins.statusMessage,
                        color = colors.dm,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            // Watch rewarded ad button (Unity Ads, +2.0 CodeCoins, no daily cap)
            val rewardLabel = CodeCoinPolicy.format(CodeCoinPolicy.REWARD_AD_TENTHS)
            val watchEnabled = coins.adsConfigured &&
                !coins.loadingAd &&
                !coins.showingAd &&
                coins.cooldownRemainingSec == 0L
            val watchLabel = when {
                !coins.adsConfigured -> "Ads unavailable in this build"
                coins.loadingAd -> "Loading ad…"
                coins.showingAd -> "Playing ad…"
                coins.cooldownRemainingSec > 0L -> "Watch ad in ${coins.cooldownRemainingSec}s"
                else -> "Watch ad (+$rewardLabel CodeCoins)"
            }
            PocketButton(
                text = watchLabel,
                onClick = {
                    val activity = context.findActivity()
                    if (activity != null) vm.watchRewardedAd(activity, RewardGoal.COINS)
                },
                modifier = Modifier.fillMaxWidth(),
                primary = true,
                enabled = watchEnabled,
                height = 46.dp,
            )

            // Option 2: Watch 2 ads for 12h no-cost CodeCoins (no 60s timer between the 2 ads; 5h wait after 12h ends)
            val passEnabled = coins.adsConfigured &&
                !coins.loadingAd &&
                !coins.showingAd &&
                !coins.freePassActive &&
                !coins.freePassOnCooldown
            val passLabel = when {
                coins.freePassActive -> "12h Free active (${coins.freePassRemainingLabel} left)"
                coins.freePassOnCooldown -> "12h Free available in ${coins.freePassCooldownLabel}"
                !coins.adsConfigured -> "12h Free unavailable in this build"
                coins.loadingAd -> "Loading ad…"
                coins.showingAd -> "Playing ad…"
                coins.freePassAdProgress > 0 -> "Watch 2nd ad → Free for 12h (${coins.freePassAdProgress}/${CodeCoinPolicy.FREE_PASS_ADS_REQUIRED})"
                else -> "Watch 2 ads → No cost for 12h (0/${CodeCoinPolicy.FREE_PASS_ADS_REQUIRED})"
            }
            PocketButton(
                text = passLabel,
                onClick = {
                    val activity = context.findActivity()
                    if (activity != null) vm.watchRewardedAd(activity, RewardGoal.FREE_PASS_12H)
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = passEnabled,
                height = 44.dp,
            )
        }
    }
}
