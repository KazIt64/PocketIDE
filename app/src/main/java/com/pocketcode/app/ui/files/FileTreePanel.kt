package com.pocketcode.app.ui.files

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcode.app.data.projects.ProjectFile
import com.pocketcode.app.ui.MainUiState
import com.pocketcode.app.ui.MainViewModel
import com.pocketcode.app.ui.theme.HorizontalDividerLine
import com.pocketcode.app.ui.theme.LocalMonoFontFamily
import com.pocketcode.app.ui.theme.LocalPocketColors
import com.pocketcode.app.ui.theme.PocketButton
import com.pocketcode.app.ui.theme.PocketFonts
import com.pocketcode.app.ui.theme.PocketIconButton
import com.pocketcode.app.ui.theme.PocketIcons
import com.pocketcode.app.ui.theme.PocketMenuItem

internal data class TreeRow(val file: ProjectFile, val depth: Int, val isDir: Boolean)

private fun isHiddenPath(path: String): Boolean =
    path.split('/').any { it.startsWith(".") }

/** Builds the flattened, expanded tree from the mirror listing. */
internal fun buildVisibleTreeRows(
    files: List<ProjectFile>,
    expanded: Set<String>,
    showHidden: Boolean = false,
): List<TreeRow> {
    if (files.isEmpty()) return emptyList()
    val entries = LinkedHashMap<String, ProjectFile>()
    for (f in files) {
        if (f.path.isEmpty()) continue
        if (!showHidden && isHiddenPath(f.path)) continue
        entries[f.path] = f
    }
    // Synthesize missing directory entries (some SAF providers omit empty dirs).
    val snapshot = entries.values.toList()
    for (f in snapshot) {
        val parts = f.path.split('/')
        if (parts.size <= 1) continue
        var acc = ""
        for (i in 0 until parts.size - 1) {
            acc = if (acc.isEmpty()) parts[i] else "$acc/${parts[i]}"
            if (acc !in entries) {
                entries[acc] = ProjectFile(path = acc, name = parts[i], size = -1L, mtime = 0L)
            }
        }
    }
    val byParent = HashMap<String, MutableList<ProjectFile>>()
    for (entry in entries.values) {
        val parent = if ('/' in entry.path) entry.path.substringBeforeLast('/') else ""
        byParent.getOrPut(parent) { ArrayList() }.add(entry)
    }
    for (list in byParent.values) {
        list.sortWith(
            compareByDescending<ProjectFile> { it.size == -1L }
                .thenBy { it.name.lowercase() },
        )
    }
    val out = ArrayList<TreeRow>()
    fun walk(parent: String, depth: Int) {
        val children = byParent[parent] ?: return
        for (child in children) {
            val isDir = child.size == -1L
            out.add(TreeRow(child, depth, isDir))
            if (isDir && child.path in expanded) walk(child.path, depth + 1)
        }
    }
    walk("", 0)
    return out
}

@Composable
fun FileTreePanel(vm: MainViewModel, state: MainUiState) {
    val colors = LocalPocketColors.current
    val rows = remember(state.files, state.expandedDirs, state.settings.showHidden) {
        buildVisibleTreeRows(state.files, state.expandedDirs, state.settings.showHidden)
    }
    var menuFor by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = state.project?.name ?: "",
                color = colors.dm,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            PocketIconButton(
                icon = PocketIcons.FilePlus,
                contentDescription = "New file",
                onClick = { vm.openNewFileDialog(state.selectedDir) },
                size = 40.dp,
                iconSize = 19.dp,
            )
            PocketIconButton(
                icon = PocketIcons.FolderPlus,
                contentDescription = "New folder",
                onClick = { vm.openNewFolderDialog(state.selectedDir) },
                size = 40.dp,
                iconSize = 19.dp,
            )
            PocketIconButton(
                icon = PocketIcons.Refresh,
                contentDescription = "Refresh files",
                onClick = { vm.refreshTree() },
                size = 40.dp,
                iconSize = 18.dp,
            )
        }
        Text(
            text = if (state.selectedDir.isEmpty()) {
                "New files go in the project root · tap a folder to change"
            } else {
                "New files go in /${state.selectedDir}"
            },
            color = colors.dm,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 4.dp),
        )
        HorizontalDividerLine()
        if (rows.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = PocketIcons.FolderOpen,
                    contentDescription = null,
                    tint = colors.dm,
                    modifier = Modifier.size(30.dp),
                )
                Spacer(Modifier.size(8.dp))
                Text("This folder is empty", color = colors.fg, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.size(4.dp))
                Text(
                    text = "Create a file or folder to get started.",
                    color = colors.dm,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.size(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PocketButton("New file", { vm.openNewFileDialog(state.selectedDir) }, primary = true, height = 42.dp)
                    PocketButton("New folder", { vm.openNewFolderDialog(state.selectedDir) }, height = 42.dp)
                }
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(rows, key = { it.file.path }) { row ->
                    TreeRowItem(
                        row = row,
                        state = state,
                        vm = vm,
                        menuOpen = menuFor == row.file.path,
                        onMenuChange = { open -> menuFor = if (open) row.file.path else null },
                    )
                }
            }
        }
    }
}

@Composable
private fun TreeRowItem(
    row: TreeRow,
    state: MainUiState,
    vm: MainViewModel,
    menuOpen: Boolean,
    onMenuChange: (Boolean) -> Unit,
) {
    val colors = LocalPocketColors.current
    val file = row.file
    val isDir = row.isDir
    val expanded = file.path in state.expandedDirs
    val tab = if (isDir) null else state.tabs.firstOrNull { it.path == file.path }
    val rowBackground = when {
        !isDir && state.activePath == file.path -> colors.pn2
        isDir && state.selectedDir == file.path -> colors.pn2.copy(alpha = 0.55f)
        else -> Color.Transparent
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .background(rowBackground)
            .clickable {
                if (isDir) {
                    vm.selectDirectory(file.path)
                    vm.toggleDir(file.path)
                } else {
                    vm.openFile(file.path)
                }
            }
            .padding(start = (6 + row.depth * 14).dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isDir) {
            Icon(
                imageVector = PocketIcons.ChevronDown,
                contentDescription = null,
                tint = colors.dm,
                modifier = Modifier
                    .size(14.dp)
                    .rotate(if (expanded) 0f else -90f),
            )
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = if (expanded) PocketIcons.FolderOpen else PocketIcons.Folder,
                contentDescription = null,
                tint = if (state.selectedDir == file.path) colors.ac else colors.dm,
                modifier = Modifier.size(17.dp),
            )
        } else {
            Spacer(Modifier.width(18.dp))
            Icon(
                imageVector = PocketIcons.File,
                contentDescription = null,
                tint = colors.dm,
                modifier = Modifier.size(15.dp),
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = file.name,
            color = colors.fg,
            fontFamily = if (isDir) PocketFonts.Inter else LocalMonoFontFamily.current,
            fontSize = if (isDir) 13.sp else 12.5.sp,
            fontWeight = if (isDir) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (tab?.dirty == true) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(colors.ac),
            )
            Spacer(Modifier.width(4.dp))
        }
        Box {
            PocketIconButton(
                icon = PocketIcons.More,
                contentDescription = "Actions for ${file.name}",
                onClick = { onMenuChange(true) },
                size = 40.dp,
                iconSize = 16.dp,
            )
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { onMenuChange(false) },
                containerColor = colors.pn,
            ) {
                if (!isDir) {
                    PocketMenuItem("Open", {
                        onMenuChange(false)
                        vm.openFile(file.path)
                    }, icon = PocketIcons.FileCode)
                }
                PocketMenuItem("Rename…", {
                    onMenuChange(false)
                    vm.openRenameDialog(file.path)
                }, icon = PocketIcons.Edit)
                PocketMenuItem("Delete…", {
                    onMenuChange(false)
                    vm.openDeleteConfirm(file.path)
                }, icon = PocketIcons.Trash, destructive = true)
            }
        }
    }
}
