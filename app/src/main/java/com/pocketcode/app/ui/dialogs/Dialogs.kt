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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
    val context = LocalContext.current
    val update = state.update
    val release = update.release ?: return
    if (update.bannerDismissed) return
    when (update.phase) {
        UpdatePhase.AVAILABLE -> Banner(
            text = "PocketIDE ${release.displayVersion} is available (${UpdateText.formatBytes(release.assetSize)}).",
            background = colors.ac.copy(alpha = 0.16f),
            actionLabel = "Update",
            actionSecondary = "Later",
            onAction = { vm.downloadUpdateWithAd(context.findActivity()) },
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

/** Optional 24-hour Rewarded Ad pass prompt for Swing Java export and Wi-Fi QR sharing. */
@Composable
fun AdPassDialog(vm: MainViewModel, state: MainUiState) {
    val feature = state.ads.promptFeature ?: return
    val colors = LocalPocketColors.current
    val context = LocalContext.current
    val loading = state.ads.loadingAd
    val showing = state.ads.showingAd
    val busy = state.ads.adBusy
    val error = state.ads.promptError
    OverlayFrame(
        title = feature.title,
        onClose = { vm.dismissAdPassPrompt() },
        maxWidth = 460.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = feature.description,
                color = colors.fg,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = "Writing and running code stays 100% ad-free. One short video unlocks both features for 24 hours.",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
            )
            if (loading) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = colors.ac,
                        strokeWidth = 2.dp,
                    )
                    Text(
                        text = "Loading short ad…",
                        color = colors.dm,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (!error.isNullOrBlank()) {
                Text(
                    text = error,
                    color = colors.danger,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PocketButton(
                    text = "Cancel",
                    onClick = { vm.dismissAdPassPrompt() },
                    height = 42.dp,
                )
                Spacer(Modifier.weight(1f))
                if (!error.isNullOrBlank() && !error.startsWith("Watch the full")) {
                    PocketButton(
                        text = "Continue without ad",
                        onClick = { vm.continueWithoutAdOffline() },
                        height = 42.dp,
                    )
                }
                PocketButton(
                    text = when {
                        showing -> "Showing…"
                        loading -> "Loading…"
                        else -> "Watch ad (24h)"
                    },
                    onClick = { vm.watchAdForPass(context.findActivity()) },
                    enabled = !busy,
                    primary = true,
                    height = 42.dp,
                    leadingIcon = PocketIcons.Play,
                )
            }
        }
    }
}

/** CodeCoins wallet & earn prompt: 10.0 starter, -0.5 open folder, -1.5 create template, +2.0 per Rewarded Ad. */
@Composable
fun CodeCoinsDialog(vm: MainViewModel, state: MainUiState) {
    if (!state.ads.coinPromptOpen) return
    val colors = LocalPocketColors.current
    val context = LocalContext.current
    val ads = state.ads
    val loading = ads.loadingAd
    val showing = ads.showingAd
    val busy = ads.adBusy
    val error = ads.coinPromptError
    val requiredTenths = ads.coinPromptRequiredTenths
    val needsCoins = requiredTenths > 0
    OverlayFrame(
        title = if (needsCoins) "Not enough CodeCoins" else "CodeCoins",
        onClose = { vm.dismissCodeCoinsPrompt() },
        maxWidth = 460.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val cardShape = RoundedCornerShape(12.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(colors.bg)
                    .border(1.dp, colors.ln, cardShape)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = PocketIcons.Star,
                    contentDescription = null,
                    tint = colors.run,
                    modifier = Modifier.size(22.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "${ads.codeCoinsLabel} CodeCoins",
                        color = colors.fg,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Open folder: 0.5 · Create template: 1.5",
                        color = colors.dm,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Text(
                text = when {
                    requiredTenths >= com.pocketcode.app.ads.CodeCoinPolicy.CREATE_TEMPLATE_COST_TENTHS ->
                        "You need at least 1.5 CodeCoins to create a project from a template. Watch 1 short ad to earn +2.0 CodeCoins and continue."
                    needsCoins ->
                        "You need at least 0.5 CodeCoins to open a folder. Watch 1 short ad to earn +2.0 CodeCoins and continue."
                    else ->
                        "Every install starts with 10.0 CodeCoins. Watch 1 short ad anytime to add +2.0 CodeCoins to your balance."
                },
                color = colors.fg,
                style = MaterialTheme.typography.bodyMedium,
            )
            if (loading) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = colors.ac,
                        strokeWidth = 2.dp,
                    )
                    Text(
                        text = "Loading short ad…",
                        color = colors.dm,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (!error.isNullOrBlank()) {
                Text(
                    text = error,
                    color = colors.danger,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PocketButton(
                    text = "Close",
                    onClick = { vm.dismissCodeCoinsPrompt() },
                    height = 42.dp,
                )
                Spacer(Modifier.weight(1f))
                PocketButton(
                    text = when {
                        showing -> "Showing…"
                        loading -> "Loading…"
                        else -> "Watch ad (+2.0)"
                    },
                    onClick = { vm.watchAdForCodeCoins(context.findActivity()) },
                    enabled = !busy,
                    primary = true,
                    height = 42.dp,
                    leadingIcon = PocketIcons.Play,
                )
            }
        }
    }
}
