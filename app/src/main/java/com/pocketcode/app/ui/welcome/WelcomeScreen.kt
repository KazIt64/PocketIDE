package com.pocketcode.app.ui.welcome

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pocketcode.app.R
import com.pocketcode.app.data.projects.PinnedItem
import com.pocketcode.app.data.projects.RecentProject
import com.pocketcode.app.data.update.UpdatePhase
import com.pocketcode.app.ui.MainUiState
import com.pocketcode.app.ui.theme.LanguageBadge
import com.pocketcode.app.ui.theme.LocalPocketColors
import com.pocketcode.app.ui.theme.PocketButton
import com.pocketcode.app.ui.theme.PocketDimens
import com.pocketcode.app.ui.theme.PocketIcons
import com.pocketcode.app.ui.theme.PocketIconButton
import com.pocketcode.app.ui.theme.formatRelativeTime

/**
 * Welcome dashboard: recent projects (max 8), pinned projects (max 12) and
 * quick actions. Shown when no folder is open.
 */
@Composable
fun WelcomeScreen(
    state: MainUiState,
    onOpenFolder: () -> Unit,
    onOpenRecent: (String) -> Unit,
    onRemoveRecent: (String) -> Unit,
    onTogglePinned: (uri: String, name: String, language: String?) -> Unit,
    onRemovePinned: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenShortcuts: () -> Unit,
    onToggleTheme: () -> Unit,
    onNewProject: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketColors.current
    val recents = state.settings.recents
    val pinned = state.settings.pinned
    val total = recents.size + pinned.size

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                PocketIconButton(PocketIcons.Theme, "Switch theme", onToggleTheme)
                PocketIconButton(PocketIcons.Keyboard, "Shortcuts", onOpenShortcuts)
                PocketIconButton(PocketIcons.Gear, "Settings", onOpenSettings)
            }

            Spacer(Modifier.size(8.dp))

            Image(
                painter = painterResource(R.drawable.ic_pocket_logo),
                contentDescription = "PocketIDE logo",
                modifier = Modifier.size(76.dp),
            )

            Spacer(Modifier.size(14.dp))
            Text(
                text = "Welcome to PocketIDE",
                color = colors.fg,
                style = MaterialTheme.typography.titleLarge,
            )
            Spacer(Modifier.size(6.dp))
            Text(
                text = if (total > 0) {
                    "$total project${if (total == 1) "" else "s"} available · Open a folder or create a new one"
                } else {
                    "Open a folder to start editing, or create a new project from a template."
                },
                color = colors.dm,
                style = MaterialTheme.typography.bodyLarge,
            )

            Spacer(Modifier.size(18.dp))
            Row(
                modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PocketButton(
                    text = "Open folder…",
                    onClick = onOpenFolder,
                    modifier = Modifier.weight(1f),
                    primary = true,
                    leadingIcon = PocketIcons.FolderOpen,
                )
                PocketButton(
                    text = "New project…",
                    onClick = onNewProject,
                    modifier = Modifier.weight(1f),
                    leadingIcon = PocketIcons.Plus,
                )
            }

            Column(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth(),
            ) {
                if (pinned.isNotEmpty()) {
                    WelcomeSectionHeader("Pinned")
                    WelcomeGrid(
                        items = pinned,
                        key = { it.id },
                    ) { item ->
                        PinnedCard(
                            item = item,
                            onOpen = { onOpenRecent(item.projectUri.ifEmpty { item.id }) },
                            onRemove = { onRemovePinned(item.id) },
                        )
                    }
                }

                if (recents.isNotEmpty()) {
                    WelcomeSectionHeader("Recent")
                    WelcomeGrid(
                        items = recents,
                        key = { it.uri },
                    ) { item ->
                        val isPinned = pinned.any { it.id == item.uri || it.projectUri == item.uri }
                        RecentCard(
                            item = item,
                            isPinned = isPinned,
                            onOpen = { onOpenRecent(item.uri) },
                            onTogglePin = {
                                onTogglePinned(item.uri, item.name, pinned.firstOrNull { it.id == item.uri || it.projectUri == item.uri }?.language)
                            },
                            onRemove = { onRemoveRecent(item.uri) },
                        )
                    }
                }

                WelcomeSectionHeader("Quick start")
                val quickItems = buildList {
                    val update = state.update
                    val release = update.release
                    if (release != null) {
                        val meta = when (update.phase) {
                            UpdatePhase.AVAILABLE -> "GitHub release available"
                            UpdatePhase.DOWNLOADING -> "Downloading… ${update.percent}%"
                            UpdatePhase.VERIFYING -> "Verifying download…"
                            UpdatePhase.READY -> "Ready to install"
                            UpdatePhase.NEEDS_PERMISSION -> "Install permission needed"
                            UpdatePhase.INSTALLING -> "Confirm in Android's installer"
                            UpdatePhase.MANUAL_REQUIRED -> "Manual install needed"
                            UpdatePhase.FAILED -> "Update failed — open details"
                            else -> "GitHub release available"
                        }
                        add(
                            QuickItem(
                                label = "Update to ${release.displayVersion}",
                                icon = PocketIcons.Download,
                                meta = meta,
                                onClick = onOpenSettings,
                            ),
                        )
                    }
                    add(QuickItem("Open folder…", PocketIcons.FolderOpen, "Browse a project folder", onOpenFolder))
                    add(QuickItem("New project…", PocketIcons.Plus, "Create project from template", onNewProject))
                    add(QuickItem("Keyboard shortcuts", PocketIcons.Keyboard, "Hardware keys and snippets", onOpenShortcuts))
                    add(QuickItem("Settings", PocketIcons.Gear, "Editor, theme, key bar", onOpenSettings))
                }
                WelcomeGrid(
                    items = quickItems,
                    key = { it.label },
                ) { item ->
                    QuickCard(item)
                }

                Text(
                    text = "With a hardware keyboard: Ctrl+P for files, Ctrl+Shift+P for all actions.",
                    color = colors.dm,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 18.dp, bottom = 16.dp),
                )
            }
        }
    }
}

private data class QuickItem(
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val meta: String,
    val onClick: () -> Unit,
)

@Composable
private fun WelcomeSectionHeader(title: String) {
    val colors = LocalPocketColors.current
    Text(
        text = title,
        color = colors.fg,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 20.dp, bottom = 8.dp),
    )
}

@Composable
private fun <T> WelcomeGrid(
    items: List<T>,
    key: (T) -> Any,
    card: @Composable (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (row in items.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (item in row) {
                    androidx.compose.runtime.key(key(item)) {
                        Box(Modifier.weight(1f)) { card(item) }
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun CardShell(
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = LocalPocketColors.current
    val shape = RoundedCornerShape(PocketDimens.RadiusMd)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 116.dp)
            .clip(shape)
            .background(colors.pn)
            .border(1.dp, colors.ln, shape)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(10.dp),
    ) {
        content()
    }
}

@Composable
private fun PinnedCard(
    item: PinnedItem,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = LocalPocketColors.current
    CardShell(onClick = onOpen) {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LanguageBadge(item.language, size = 32.dp)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = item.name.ifEmpty { "Project" },
                        color = colors.fg,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Pinned · ${formatRelativeTime(item.time)}",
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
                    iconSize = 16.dp,
                )
            }
            Spacer(Modifier.weight(1f))
            PocketButton(
                text = "Open",
                onClick = onOpen,
                modifier = Modifier.fillMaxWidth(),
                height = 40.dp,
            )
        }
    }
}

@Composable
private fun RecentCard(
    item: RecentProject,
    isPinned: Boolean,
    onOpen: () -> Unit,
    onTogglePin: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = LocalPocketColors.current
    CardShell(onClick = onOpen) {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LanguageBadge(null, size = 32.dp)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = item.name.ifEmpty { "Project" },
                        color = colors.fg,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Recent · ${formatRelativeTime(item.lastOpened)}",
                        color = colors.dm,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                PocketIconButton(
                    icon = PocketIcons.Close,
                    contentDescription = "Remove ${item.name} from recents",
                    onClick = onRemove,
                    size = 40.dp,
                    iconSize = 16.dp,
                )
            }
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PocketButton(
                    text = if (isPinned) "Unpin" else "Pin",
                    onClick = onTogglePin,
                    modifier = Modifier.weight(1f),
                    height = 40.dp,
                )
                PocketButton(
                    text = "Open",
                    onClick = onOpen,
                    modifier = Modifier.weight(1f),
                    height = 40.dp,
                )
            }
        }
    }
}

@Composable
private fun QuickCard(item: QuickItem) {
    val colors = LocalPocketColors.current
    CardShell(onClick = item.onClick) {
        Column(Modifier.fillMaxWidth()) {
            Icon(
                imageVector = item.icon,
                contentDescription = null,
                tint = colors.ac,
                modifier = Modifier.size(26.dp),
            )
            Spacer(Modifier.size(8.dp))
            Text(
                text = item.label,
                color = colors.fg,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = item.meta,
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp, bottom = 6.dp),
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "Go →",
                color = colors.ac,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
