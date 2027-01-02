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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcode.app.R
import com.pocketcode.app.data.projects.PinnedItem
import com.pocketcode.app.data.projects.RecentProject
import com.pocketcode.app.data.update.UpdatePhase
import com.pocketcode.app.ui.MainUiState
import com.pocketcode.app.ui.theme.LanguageBadge
import com.pocketcode.app.ui.theme.LocalPocketColors
import com.pocketcode.app.ui.theme.PocketButton
import com.pocketcode.app.ui.theme.PocketDimens
import com.pocketcode.app.ui.theme.PocketIconButton
import com.pocketcode.app.ui.theme.PocketIcons
import com.pocketcode.app.ui.theme.formatRelativeTime

/**
 * Studio Bento Welcome dashboard: modular action tiles, quick studio strip,
 * and grouped Pinned/Recent project cards. Shown when no folder is open.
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
    onOpenCodeCoins: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketColors.current
    if (colors.classicUi) {
        ClassicWelcomeScreen(
            state = state,
            onOpenFolder = onOpenFolder,
            onOpenRecent = onOpenRecent,
            onRemoveRecent = onRemoveRecent,
            onTogglePinned = onTogglePinned,
            onRemovePinned = onRemovePinned,
            onOpenSettings = onOpenSettings,
            onOpenShortcuts = onOpenShortcuts,
            onToggleTheme = onToggleTheme,
            onNewProject = onNewProject,
            onOpenCodeCoins = onOpenCodeCoins,
            modifier = modifier,
        )
        return
    }
    val recents = state.settings.recents
    val pinned = state.settings.pinned

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 580.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Studio top bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_pocket_logo),
                        contentDescription = "PocketIDE logo",
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(12.dp)),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "PocketIDE",
                            color = colors.fg,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(colors.ok),
                            )
                            Text(
                                text = "Studio Workspace · 5 Offline",
                                color = colors.dm,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    CodeCoinsPill(
                        balance = if (state.codeCoins.freePassActive) "Free" else state.codeCoins.balanceLabel,
                        onClick = onOpenCodeCoins,
                    )
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.pn)
                            .border(1.dp, colors.ln, RoundedCornerShape(12.dp))
                            .padding(2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        PocketIconButton(PocketIcons.Theme, "Switch theme", onToggleTheme, size = 40.dp, iconSize = 18.dp)
                        PocketIconButton(PocketIcons.Gear, "Settings", onOpenSettings, size = 40.dp, iconSize = 18.dp)
                    }
                }

                // Optional update highlight tile
                val update = state.update
                val release = update.release
                if (release != null) {
                    val meta = when (update.phase) {
                        UpdatePhase.AVAILABLE -> "New release ready to download"
                        UpdatePhase.DOWNLOADING -> "Downloading… ${update.percent}%"
                        UpdatePhase.VERIFYING -> "Verifying download…"
                        UpdatePhase.READY -> "Ready to install"
                        UpdatePhase.NEEDS_PERMISSION -> "Install permission needed"
                        UpdatePhase.INSTALLING -> "Confirm in Android's installer"
                        UpdatePhase.MANUAL_REQUIRED -> "Manual install needed"
                        UpdatePhase.FAILED -> "Update failed — tap for details"
                        else -> "GitHub release available"
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(colors.ac.copy(alpha = 0.14f))
                            .border(1.dp, colors.ac.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                            .clickable(role = Role.Button, onClick = onOpenSettings)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.ac),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(PocketIcons.Download, contentDescription = null, tint = colors.onAccent, modifier = Modifier.size(18.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "Update to ${release.displayVersion}",
                                color = colors.fg,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(text = meta, color = colors.dm, style = MaterialTheme.typography.bodySmall)
                        }
                        Text("Open →", color = colors.ac, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    }
                }

                // 2-Column Primary Bento Hero Tiles
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Warm Amber New Project Hero Tile
                    val newShape = RoundedCornerShape(18.dp)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 128.dp)
                            .clip(newShape)
                            .background(Brush.linearGradient(listOf(colors.run, colors.runEnd)))
                            .clickable(role = Role.Button, onClick = onNewProject)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.Black.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(PocketIcons.Plus, contentDescription = null, tint = colors.onRun, modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.height(14.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "New project…",
                                color = colors.onRun,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "19 starter templates",
                                color = colors.onRun.copy(alpha = 0.82f),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }

                    // Elevated Open Folder Hero Tile
                    val openShape = RoundedCornerShape(18.dp)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 128.dp)
                            .clip(openShape)
                            .background(colors.pn)
                            .border(1.dp, colors.ln, openShape)
                            .clickable(role = Role.Button, onClick = onOpenFolder)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.pn2),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(PocketIcons.FolderOpen, contentDescription = null, tint = colors.ac, modifier = Modifier.size(19.dp))
                        }
                        Spacer(Modifier.height(14.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Open folder…",
                                color = colors.fg,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "Sync local storage",
                                color = colors.dm,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }

                // 3-Column Bento Quick Strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    BentoMiniTile(
                        title = "Runtimes",
                        subtitle = "5 offline",
                        icon = PocketIcons.Terminal,
                        tint = colors.ok,
                        onClick = onOpenSettings,
                        modifier = Modifier.weight(1f),
                    )
                    BentoMiniTile(
                        title = "Shortcuts",
                        subtitle = "Keys & clips",
                        icon = PocketIcons.Keyboard,
                        tint = colors.ac,
                        onClick = onOpenShortcuts,
                        modifier = Modifier.weight(1f),
                    )
                    BentoMiniTile(
                        title = "Theme",
                        subtitle = if (colors.isDark) "Bento Dark" else "Bento Light",
                        icon = PocketIcons.Theme,
                        tint = colors.run,
                        onClick = onToggleTheme,
                        modifier = Modifier.weight(1f),
                    )
                }

                // Pinned Projects Bento Card
                if (pinned.isNotEmpty()) {
                    BentoSectionCard(title = "PINNED PROJECTS") {
                        for (item in pinned) {
                            PinnedRow(
                                item = item,
                                onOpen = { onOpenRecent(item.projectUri.ifEmpty { item.id }) },
                                onRemove = { onRemovePinned(item.id) },
                            )
                        }
                    }
                }

                // Recent Projects Bento Card
                if (recents.isNotEmpty()) {
                    BentoSectionCard(title = "RECENT PROJECTS") {
                        for (item in recents) {
                            val isPinned = pinned.any { it.id == item.uri || it.projectUri == item.uri }
                            RecentRow(
                                item = item,
                                isPinned = isPinned,
                                onOpen = { onOpenRecent(item.uri) },
                                onTogglePin = {
                                    onTogglePinned(
                                        item.uri,
                                        item.name,
                                        pinned.firstOrNull { it.id == item.uri || it.projectUri == item.uri }?.language,
                                    )
                                },
                                onRemove = { onRemoveRecent(item.uri) },
                            )
                        }
                    }
                } else if (pinned.isEmpty()) {
                    BentoSectionCard(title = "READY OUT OF THE BOX") {
                        Text(
                            text = "Python 3.11, Java, JavaScript, Lua, SQLite, Live Web Server, and the Java Swing Visual Designer work right on your device — open a folder or start a new project above.",
                            color = colors.dm,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }

                Text(
                    text = "Hardware keyboard: Ctrl+P for files · Ctrl+Shift+P for all commands.",
                    color = colors.dm,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun BentoMiniTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketColors.current
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .heightIn(min = 78.dp)
            .clip(shape)
            .background(colors.pn)
            .border(1.dp, colors.ln, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Column {
            Text(
                text = title,
                color = colors.fg,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = colors.dm,
                fontSize = 10.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun BentoSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    val colors = LocalPocketColors.current
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.pn)
            .border(1.dp, colors.ln, shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            color = colors.dm,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        content()
    }
}

@Composable
private fun PinnedRow(
    item: PinnedItem,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = LocalPocketColors.current
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(shape)
            .background(colors.pn2)
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LanguageBadge(item.language, size = 34.dp)
        Spacer(Modifier.width(10.dp))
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
}

@Composable
private fun RecentRow(
    item: RecentProject,
    isPinned: Boolean,
    onOpen: () -> Unit,
    onTogglePin: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = LocalPocketColors.current
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(shape)
            .background(colors.pn2)
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LanguageBadge(null, size = 34.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = item.name.ifEmpty { "Project" },
                color = colors.fg,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "Opened ${formatRelativeTime(item.lastOpened)}",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        PocketIconButton(
            icon = PocketIcons.Star,
            contentDescription = if (isPinned) "Unpin ${item.name}" else "Pin ${item.name}",
            onClick = onTogglePin,
            tint = if (isPinned) colors.run else colors.dm,
            size = 40.dp,
            iconSize = 16.dp,
        )
        PocketIconButton(
            icon = PocketIcons.Close,
            contentDescription = "Remove ${item.name} from recents",
            onClick = onRemove,
            size = 40.dp,
            iconSize = 16.dp,
        )
    }
}

@Composable
private fun ClassicWelcomeScreen(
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
    onOpenCodeCoins: () -> Unit,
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
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CodeCoinsPill(
                    balance = if (state.codeCoins.freePassActive) "Free" else state.codeCoins.balanceLabel,
                    onClick = onOpenCodeCoins,
                )
                Row {
                    PocketIconButton(PocketIcons.Theme, "Switch theme", onToggleTheme)
                    PocketIconButton(PocketIcons.Keyboard, "Shortcuts", onOpenShortcuts)
                    PocketIconButton(PocketIcons.Gear, "Settings", onOpenSettings)
                }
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
                    ClassicSectionHeader("Pinned")
                    ClassicWelcomeGrid(items = pinned, key = { it.id }) { item ->
                        ClassicPinnedCard(
                            item = item,
                            onOpen = { onOpenRecent(item.projectUri.ifEmpty { item.id }) },
                            onRemove = { onRemovePinned(item.id) },
                        )
                    }
                }

                if (recents.isNotEmpty()) {
                    ClassicSectionHeader("Recent")
                    ClassicWelcomeGrid(items = recents, key = { it.uri }) { item ->
                        val isPinned = pinned.any { it.id == item.uri || it.projectUri == item.uri }
                        ClassicRecentCard(
                            item = item,
                            isPinned = isPinned,
                            onOpen = { onOpenRecent(item.uri) },
                            onTogglePin = {
                                onTogglePinned(
                                    item.uri,
                                    item.name,
                                    pinned.firstOrNull { it.id == item.uri || it.projectUri == item.uri }?.language,
                                )
                            },
                            onRemove = { onRemoveRecent(item.uri) },
                        )
                    }
                }

                ClassicSectionHeader("Quick start")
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
                        add(ClassicQuickItem("Update to ${release.displayVersion}", PocketIcons.Download, meta, onOpenSettings))
                    }
                    add(ClassicQuickItem("Open folder…", PocketIcons.FolderOpen, "Browse a project folder", onOpenFolder))
                    add(ClassicQuickItem("New project…", PocketIcons.Plus, "Create project from template", onNewProject))
                    add(ClassicQuickItem("Keyboard shortcuts", PocketIcons.Keyboard, "Hardware keys and snippets", onOpenShortcuts))
                    add(ClassicQuickItem("Settings", PocketIcons.Gear, "Editor, theme, key bar", onOpenSettings))
                }
                ClassicWelcomeGrid(items = quickItems, key = { it.label }) { item ->
                    ClassicQuickCard(item)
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

private data class ClassicQuickItem(
    val label: String,
    val icon: ImageVector,
    val meta: String,
    val onClick: () -> Unit,
)

@Composable
private fun ClassicSectionHeader(title: String) {
    val colors = LocalPocketColors.current
    Text(
        text = title,
        color = colors.fg,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 20.dp, bottom = 8.dp),
    )
}

@Composable
private fun <T> ClassicWelcomeGrid(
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
private fun ClassicCardShell(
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
private fun ClassicPinnedCard(
    item: PinnedItem,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = LocalPocketColors.current
    ClassicCardShell(onClick = onOpen) {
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
private fun ClassicRecentCard(
    item: RecentProject,
    isPinned: Boolean,
    onOpen: () -> Unit,
    onTogglePin: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = LocalPocketColors.current
    ClassicCardShell(onClick = onOpen) {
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
private fun ClassicQuickCard(item: ClassicQuickItem) {
    val colors = LocalPocketColors.current
    ClassicCardShell(onClick = item.onClick) {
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

@Composable
private fun CodeCoinsPill(
    balance: String,
    onClick: () -> Unit,
) {
    val colors = LocalPocketColors.current
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .heightIn(min = 40.dp)
            .clip(shape)
            .background(colors.pn)
            .border(1.dp, colors.ln, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = PocketIcons.Star,
            contentDescription = "CodeCoins balance",
            tint = colors.run,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = balance,
            color = colors.fg,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}
