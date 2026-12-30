package com.pocketcode.app.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcode.app.ui.EditorTab
import com.pocketcode.app.ui.MainUiState
import com.pocketcode.app.ui.MainViewModel
import com.pocketcode.app.ui.theme.HorizontalDividerLine
import com.pocketcode.app.ui.theme.LocalMonoFontFamily
import com.pocketcode.app.ui.theme.LocalPocketColors
import com.pocketcode.app.ui.theme.PocketFonts
import com.pocketcode.app.ui.theme.PocketIcons

private val TAB_HEIGHT = 44.dp

@Composable
fun PocketTabs(vm: MainViewModel, state: MainUiState) {
    if (state.tabs.isEmpty()) return
    val colors = LocalPocketColors.current
    val listState = rememberLazyListState()
    LaunchedEffect(state.activePath, state.tabs.size) {
        val index = state.tabs.indexOfFirst { it.path == state.activePath }
        if (index >= 0) {
            runCatching { listState.animateScrollToItem(index) }
        }
    }
    Column(Modifier.fillMaxWidth().background(if (colors.classicUi) colors.pn else colors.bg)) {
        LazyRow(
            state = listState,
            modifier = Modifier.fillMaxWidth().height(TAB_HEIGHT),
            contentPadding = if (colors.classicUi) PaddingValues(horizontal = 0.dp) else PaddingValues(horizontal = 8.dp, vertical = 5.dp),
            horizontalArrangement = if (colors.classicUi) Arrangement.Start else Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(state.tabs, key = { it.path }) { tab ->
                TabStripItem(
                    tab = tab,
                    active = tab.path == state.activePath,
                    onSelect = { vm.selectTab(tab.path) },
                    onClose = { vm.closeTab(tab.path) },
                )
            }
        }
        if (colors.classicUi) HorizontalDividerLine()
    }
}

@Composable
private fun TabStripItem(
    tab: EditorTab,
    active: Boolean,
    onSelect: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = LocalPocketColors.current
    if (colors.classicUi) {
        val background = if (active) colors.bg else colors.pn
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .background(background),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxHeight()
                    .clickable(role = Role.Tab, onClick = onSelect)
                    .padding(start = 12.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (tab.dirty) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(colors.ac),
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = tab.name,
                    color = if (active) colors.fg else colors.dm,
                    fontFamily = PocketFonts.Inter,
                    fontSize = 12.5.sp,
                    fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(2.dp))
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(role = Role.Button, onClick = onClose)
                        .semantics { contentDescription = "Close ${tab.name}" },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = PocketIcons.Close,
                        contentDescription = null,
                        tint = colors.dm,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            if (active) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(colors.ac),
                )
            }
        }
        return
    }
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .fillMaxHeight()
            .clip(shape)
            .background(if (active) colors.pn else Color.Transparent)
            .then(if (active) Modifier.border(1.dp, colors.ln, shape) else Modifier)
            .clickable(role = Role.Tab, onClick = onSelect)
            .padding(start = 10.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (active || tab.dirty) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (tab.dirty) colors.run else colors.ac),
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = tab.name,
            color = if (active) colors.fg else colors.dm,
            fontFamily = PocketFonts.Inter,
            fontSize = 12.5.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(2.dp))
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button, onClick = onClose)
                .semantics { contentDescription = "Close ${tab.name}" },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = PocketIcons.Close,
                contentDescription = null,
                tint = colors.dm,
                modifier = Modifier.size(13.dp),
            )
        }
    }
}

@Composable
fun PocketBreadcrumbs(vm: MainViewModel, state: MainUiState) {
    val tab = state.activeTab ?: return
    val project = state.project ?: return
    val colors = LocalPocketColors.current
    val parts = tab.path.split('/')
    val dirs = ArrayList<Pair<String, String>>()
    var acc = ""
    for (i in 0 until parts.size - 1) {
        acc = if (acc.isEmpty()) parts[i] else "$acc/${parts[i]}"
        dirs += acc to parts[i]
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.bg)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = project.name,
            color = colors.dm,
            fontSize = 11.5.sp,
            fontFamily = PocketFonts.Inter,
            maxLines = 1,
        )
        for ((path, segment) in dirs) {
            CrumbSeparator()
            Text(
                text = segment,
                color = colors.dm,
                fontSize = 11.5.sp,
                fontFamily = PocketFonts.Inter,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(role = Role.Button) { vm.revealDirectory(path) }
                    .padding(horizontal = 3.dp, vertical = 2.dp)
                    .semantics { contentDescription = "Reveal folder $segment" },
            )
        }
        CrumbSeparator()
        Text(
            text = parts.last(),
            color = colors.fg,
            fontSize = 11.5.sp,
            fontFamily = PocketFonts.Inter,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun CrumbSeparator() {
    val colors = LocalPocketColors.current
    Text(
        text = "›",
        color = colors.dm.copy(alpha = 0.7f),
        fontSize = 12.sp,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@Composable
fun PocketStatusBar(vm: MainViewModel, state: MainUiState) {
    val colors = LocalPocketColors.current
    val project = state.project ?: return
    val tab = state.activeTab
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.pn)
            .navigationBarsPadding(),
    ) {
        HorizontalDividerLine()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusSegment(project.name, colors.fg)
            val status = state.statusText
            val statusColor = when (status) {
                "Saved" -> colors.ok
                "Unsaved", "Save failed" -> colors.danger
                else -> colors.dm
            }
            if (status.isNotEmpty()) {
                StatusSeparator()
                StatusSegment(status, statusColor)
            }
            if (tab != null) {
                StatusSeparator()
                StatusSegment(tab.languageName, colors.dm)
                StatusSeparator()
                StatusSegment("Ln ${tab.cursorLine + 1}, Col ${tab.cursorCol + 1}", colors.dm, mono = true)
                StatusSeparator()
                StatusSegment("Spaces: ${state.settings.tabSize}", colors.dm)
            }
            StatusSeparator()
            val themeLabel = when {
                colors.classicUi && state.settings.theme.name == "DARCULA" -> "Darcula"
                colors.classicUi -> "IntelliJ Light"
                state.settings.theme.name == "DARCULA" -> "Studio Dark"
                else -> "Studio Light"
            }
            StatusSegment(themeLabel, colors.dm)
            if (state.pendingPushes > 0) {
                StatusSeparator()
                StatusSegment("Saving ${state.pendingPushes} file${if (state.pendingPushes == 1) "" else "s"}", colors.ac)
            }
            StatusSeparator()
            StatusSegment("UTF-8", colors.dm)
        }
    }
}

@Composable
private fun StatusSegment(text: String, color: Color, mono: Boolean = false) {
    Text(
        text = text,
        color = color,
        fontSize = 11.sp,
        fontFamily = if (mono) LocalMonoFontFamily.current else PocketFonts.Inter,
        maxLines = 1,
    )
}

@Composable
private fun StatusSeparator() {
    val colors = LocalPocketColors.current
    Box(
        modifier = Modifier
            .padding(horizontal = 7.dp)
            .size(width = 1.dp, height = 11.dp)
            .background(colors.ln2),
    )
}
