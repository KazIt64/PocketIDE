package com.pocketcode.app.ui.files

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcode.app.data.projects.ProjectFile
import com.pocketcode.app.data.workspace.MarkdownLinks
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
    var moreMenu by remember { mutableStateOf(false) }
    val selection = state.selectedPaths

    Column(Modifier.fillMaxSize()) {
        if (selection.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 4.dp, top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${selection.size} selected",
                    color = colors.fg,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                PocketIconButton(
                    icon = PocketIcons.Copy,
                    contentDescription = "Copy selected",
                    onClick = { vm.copySelection() },
                    size = 40.dp,
                    iconSize = 18.dp,
                )
                PocketIconButton(
                    icon = PocketIcons.Cut,
                    contentDescription = "Cut selected",
                    onClick = { vm.cutSelection() },
                    size = 40.dp,
                    iconSize = 18.dp,
                )
                PocketIconButton(
                    icon = PocketIcons.Trash,
                    contentDescription = "Delete selected",
                    onClick = { vm.deleteSelection() },
                    tint = colors.danger,
                    size = 40.dp,
                    iconSize = 18.dp,
                )
                PocketIconButton(
                    icon = PocketIcons.Close,
                    contentDescription = "Clear selection",
                    onClick = { vm.clearSelection() },
                    size = 40.dp,
                    iconSize = 16.dp,
                )
            }
        } else {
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
                    icon = if (state.settings.showHidden) PocketIcons.EyeOff else PocketIcons.Eye,
                    contentDescription = if (state.settings.showHidden) "Hide hidden files" else "Show hidden files",
                    onClick = { vm.toggleHiddenFiles() },
                    active = state.settings.showHidden,
                    size = 40.dp,
                    iconSize = 18.dp,
                )
                Box {
                    PocketIconButton(
                        icon = PocketIcons.More,
                        contentDescription = "Import, export and refresh",
                        onClick = { moreMenu = true },
                        size = 40.dp,
                        iconSize = 17.dp,
                    )
                    DropdownMenu(
                        expanded = moreMenu,
                        onDismissRequest = { moreMenu = false },
                        containerColor = colors.pn,
                    ) {
                        val close = { moreMenu = false }
                        PocketMenuItem("Import files…", { close(); vm.requestImportFiles() }, icon = PocketIcons.Import)
                        PocketMenuItem("Import ZIP…", { close(); vm.requestImportZip() }, icon = PocketIcons.Archive)
                        PocketMenuItem(
                            "Export project ZIP…",
                            { close(); vm.requestExportZip("") },
                            icon = PocketIcons.Export,
                        )
                        HorizontalDivider(color = colors.ln)
                        PocketMenuItem("Refresh files", { close(); vm.refreshTree() }, icon = PocketIcons.Refresh)
                    }
                }
            }
        }
        if (state.clipboard != null) {
            val cb = state.clipboard
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.pn2)
                    .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${if (cb.cut) "Cut" else "Copied"} ${cb.paths.size} item${if (cb.paths.size == 1) "" else "s"}",
                    color = colors.dm,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                PocketButton("Paste", { vm.pasteClipboard() }, height = 36.dp)
                PocketIconButton(
                    icon = PocketIcons.Close,
                    contentDescription = "Clear clipboard",
                    onClick = { vm.clearClipboard() },
                    size = 36.dp,
                    iconSize = 14.dp,
                )
            }
        }
        Text(
            text = if (state.selectedDir.isEmpty()) {
                "New files and imports go in the project root · tap a folder to change"
            } else {
                "New files and imports go in /${state.selectedDir}"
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
                    text = "Create a file or import one to get started.",
                    color = colors.dm,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.size(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PocketButton("New file", { vm.openNewFileDialog(state.selectedDir) }, primary = true, height = 42.dp)
                    PocketButton("New folder", { vm.openNewFolderDialog(state.selectedDir) }, height = 42.dp)
                }
                Spacer(Modifier.size(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PocketButton("Import files", { vm.requestImportFiles() }, height = 42.dp)
                    PocketButton("Import ZIP", { vm.requestImportZip() }, height = 42.dp)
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

@OptIn(ExperimentalFoundationApi::class)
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
    val selected = file.path in state.selectedPaths
    val selectionMode = state.selectedPaths.isNotEmpty()
    val rowBackground = when {
        selected -> colors.ac.copy(alpha = 0.20f)
        !isDir && state.activePath == file.path -> colors.pn2
        isDir && state.selectedDir == file.path -> colors.pn2.copy(alpha = 0.55f)
        else -> Color.Transparent
    }
    val isMarkdown = !isDir && MarkdownLinks.hasMarkdownExtension(file.path)
    val multiSelected = selected && state.selectedPaths.size > 1

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .background(rowBackground)
            .combinedClickable(
                onClick = {
                    if (selectionMode) {
                        vm.toggleSelection(file.path)
                    } else if (isDir) {
                        vm.selectDirectory(file.path)
                        vm.toggleDir(file.path)
                    } else {
                        vm.openFile(file.path)
                    }
                },
                onLongClick = { vm.beginSelection(file.path) },
            )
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
                tint = if (selected) colors.ac else colors.dm,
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
        if (selected) {
            Icon(
                imageVector = PocketIcons.Check,
                contentDescription = "Selected",
                tint = colors.ac,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(4.dp))
        }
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
                if (isMarkdown) {
                    PocketMenuItem("Preview Markdown", {
                        onMenuChange(false)
                        vm.openMarkdownPreview(file.path)
                    }, icon = PocketIcons.Eye)
                }
                PocketMenuItem("Rename…", {
                    onMenuChange(false)
                    vm.openRenameDialog(file.path)
                }, icon = PocketIcons.Edit)
                PocketMenuItem("Duplicate", {
                    onMenuChange(false)
                    vm.duplicatePath(file.path)
                }, icon = PocketIcons.Duplicate)
                PocketMenuItem("Copy", {
                    onMenuChange(false)
                    vm.setClipboardFor(file.path, cut = false)
                }, icon = PocketIcons.Copy)
                PocketMenuItem("Cut", {
                    onMenuChange(false)
                    vm.setClipboardFor(file.path, cut = true)
                }, icon = PocketIcons.Cut)
                PocketMenuItem("Copy path", {
                    onMenuChange(false)
                    vm.copyPathText(file.path)
                }, icon = PocketIcons.Paste)
                PocketMenuItem("Share", {
                    onMenuChange(false)
                    vm.sharePath(file.path)
                }, icon = PocketIcons.Share)
                PocketMenuItem("Export ZIP…", {
                    onMenuChange(false)
                    vm.requestExportZip(file.path)
                }, icon = PocketIcons.Export)
                PocketMenuItem("Delete…", {
                    onMenuChange(false)
                    if (multiSelected) vm.openDeleteSelectionConfirm() else vm.openDeleteConfirm(file.path)
                }, icon = PocketIcons.Trash, destructive = true)
            }
        }
    }
}
