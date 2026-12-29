package com.pocketcode.app.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pocketcode.app.ui.MainUiState
import com.pocketcode.app.ui.MainViewModel
import com.pocketcode.app.ui.WideTool
import com.pocketcode.app.ui.panels.PanelBody
import com.pocketcode.app.ui.panels.toPanel
import com.pocketcode.app.ui.theme.HorizontalDividerLine
import com.pocketcode.app.ui.theme.LocalPocketColors
import com.pocketcode.app.ui.theme.PocketDimens
import com.pocketcode.app.ui.theme.PocketIconButton
import com.pocketcode.app.ui.theme.PocketIcons

private data class RailEntry(val tool: WideTool, val icon: ImageVector)

private val RAIL_ENTRIES = listOf(
    RailEntry(WideTool.PROJECT, PocketIcons.FolderOpen),
    RailEntry(WideTool.RECENT, PocketIcons.History),
    RailEntry(WideTool.SEARCH, PocketIcons.Search),
    RailEntry(WideTool.STRUCTURE, PocketIcons.Box),
    RailEntry(WideTool.OUTPUT, PocketIcons.Play),
    RailEntry(WideTool.TERMINAL, PocketIcons.Terminal),
    RailEntry(WideTool.PROBLEMS, PocketIcons.Warning),
)

/** Persistent tool-window rail for wide layouts (>= 600 dp). */
@Composable
fun PocketWideRail(vm: MainViewModel, state: MainUiState) {
    val colors = LocalPocketColors.current
    Row(Modifier.fillMaxHeight()) {
        Column(
            modifier = Modifier
                .width(PocketDimens.RailWidth)
                .fillMaxHeight()
                .background(colors.pn)
                .padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            for (entry in RAIL_ENTRIES) {
                RailButton(
                    icon = entry.icon,
                    label = entry.tool.title,
                    selected = state.sidebarTool == entry.tool,
                    onClick = {
                        vm.setSidebarTool(if (state.sidebarTool == entry.tool) null else entry.tool)
                    },
                )
            }
            Spacer(Modifier.weight(1f))
            RailButton(
                icon = PocketIcons.Eye,
                label = "Live Preview",
                selected = state.preview.running,
                onClick = { vm.runAppPreview() },
                isOverlayAction = true,
            )
            RailButton(
                icon = PocketIcons.Layout,
                label = "Design UI (Swing)",
                selected = state.overlay is com.pocketcode.app.ui.Overlay.SwingDesigner,
                onClick = { vm.openSwingDesigner() },
                isOverlayAction = true,
            )
            RailButton(
                icon = PocketIcons.Database,
                label = "SQL workspace",
                selected = state.overlay == com.pocketcode.app.ui.Overlay.SqlWorkspace,
                onClick = { vm.openSqlWorkspace() },
                isOverlayAction = true,
            )
            RailButton(
                icon = PocketIcons.Gear,
                label = "Settings",
                selected = false,
                onClick = { vm.openSettings() },
                isOverlayAction = true,
            )
            RailButton(
                icon = PocketIcons.Theme,
                label = "Toggle theme",
                selected = false,
                onClick = { vm.toggleTheme() },
                isOverlayAction = true,
            )
            RailButton(
                icon = PocketIcons.Keyboard,
                label = "Key bar settings",
                selected = state.overlay == com.pocketcode.app.ui.Overlay.KeyBarSettings,
                onClick = { vm.openKeyBarSettings() },
                isOverlayAction = true,
            )
        }
        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(colors.ln),
        )
    }
}

@Composable
private fun RailButton(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    isOverlayAction: Boolean = false,
) {
    val colors = LocalPocketColors.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp),
    ) {
        if (selected && !isOverlayAction) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(2.dp)
                    .height(26.dp)
                    .background(colors.ac),
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(40.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(if (selected) colors.pn2 else Color.Transparent)
                .clickable(role = Role.Tab, onClick = onClick)
                .semantics {
                    contentDescription = label
                    this.selected = selected
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) colors.ac else colors.dm,
                modifier = Modifier.size(21.dp),
            )
        }
    }
}

/** Docked tool window next to the rail on wide layouts. */
@Composable
fun PocketSidebar(
    vm: MainViewModel,
    state: MainUiState,
    width: Dp,
) {
    val tool = state.sidebarTool ?: return
    val colors = LocalPocketColors.current
    Row(Modifier.fillMaxHeight()) {
        Column(
            modifier = Modifier
                .width(width)
                .fillMaxHeight()
                .background(colors.pn),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = tool.title,
                    color = colors.fg,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                PocketIconButton(
                    icon = PocketIcons.Close,
                    contentDescription = "Close ${tool.title}",
                    onClick = { vm.setSidebarTool(null) },
                    size = 40.dp,
                    iconSize = 16.dp,
                )
            }
            HorizontalDividerLine()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                PanelBody(tool.toPanel(), vm, state)
            }
        }
        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(colors.ln),
        )
    }
}
