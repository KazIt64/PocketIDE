package com.pocketcode.app.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcode.app.ui.MainUiState
import com.pocketcode.app.ui.MainViewModel
import com.pocketcode.app.ui.Panel
import com.pocketcode.app.ui.theme.HorizontalDividerLine
import com.pocketcode.app.ui.theme.LocalPocketColors
import com.pocketcode.app.ui.theme.PocketFonts
import com.pocketcode.app.ui.theme.PocketIcons

private data class BottomItem(val panel: Panel, val icon: ImageVector)

private val BOTTOM_ITEMS = listOf(
    BottomItem(Panel.FILES, PocketIcons.Folder),
    BottomItem(Panel.RECENT, PocketIcons.History),
    BottomItem(Panel.SEARCH, PocketIcons.Search),
    BottomItem(Panel.STRUCTURE, PocketIcons.Box),
    BottomItem(Panel.OUTPUT, PocketIcons.Play),
    BottomItem(Panel.TERMINAL, PocketIcons.Terminal),
    BottomItem(Panel.PROBLEMS, PocketIcons.Warning),
)

/** Compact bottom navigation bar: seven panels as modal bottom sheets. */
@Composable
fun PocketBottomBar(vm: MainViewModel, state: MainUiState) {
    val colors = LocalPocketColors.current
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
                .height(60.dp)
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (item in BOTTOM_ITEMS) {
                val selected = if (item.panel == Panel.FILES) {
                    state.drawerOpen
                } else {
                    state.activePanel == item.panel
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(role = Role.Tab) { vm.openBottomPanel(item.panel) }
                        .semantics { contentDescription = item.panel.label },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = null,
                        tint = if (selected) colors.ac else colors.dm,
                        modifier = Modifier.size(21.dp),
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = item.panel.label,
                        color = if (selected) colors.ac else colors.dm,
                        fontFamily = PocketFonts.Inter,
                        fontSize = 10.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
