package com.pocketcode.app.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcode.app.data.settings.KeyBarConfig
import com.pocketcode.app.ui.MainUiState
import com.pocketcode.app.ui.MainViewModel
import com.pocketcode.app.ui.theme.HorizontalDividerLine
import com.pocketcode.app.ui.theme.LocalMonoFontFamily
import com.pocketcode.app.ui.theme.LocalPocketColors

/**
 * Inline suggestion chip + symbol key bar. Both sit in a single column that
 * receives `imePadding()` from the shell, so the bar rides directly above the
 * IME and the editor shrinks to fit.
 */
@Composable
fun PocketKeyBarColumn(vm: MainViewModel, state: MainUiState, imeVisible: Boolean) {
    val colors = LocalPocketColors.current
    val tab = state.activeTab ?: return
    val suggestion = state.suggestion?.takeIf { it.path == tab.path }
    val keys = KeyBarConfig.visibleKeys(state.settings.keyBarByLanguage, tab.kind)

    // Keep the IME inset applied even when there are no keys to show so the
    // editor above shrinks instead of hiding behind the keyboard.
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.pn)
            .then(if (imeVisible) Modifier.imePadding() else Modifier),
    ) {
        if (suggestion == null && keys.isEmpty()) return@Column
        HorizontalDividerLine()
        if (suggestion != null) {
            SuggestionChip(suggestionPreview = suggestion.preview, onAccept = { vm.acceptSuggestion() })
            HorizontalDividerLine()
        }
        if (keys.isNotEmpty()) {
            val scroll = rememberScrollState()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(scroll)
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (key in keys) {
                    val shape = RoundedCornerShape(if (colors.classicUi) 4.dp else 8.dp)
                    val keyMin = if (colors.classicUi) 48.dp else 44.dp
                    Box(
                        modifier = Modifier
                            .heightIn(min = keyMin)
                            .widthIn(min = keyMin)
                            .clip(shape)
                            .background(if (colors.classicUi) colors.bg else colors.pn2)
                            .border(1.dp, colors.ln, shape)
                            .clickable(role = Role.Button) { vm.onKeyBarClick(key) }
                            .semantics { contentDescription = KeyBarConfig.aria(key.label) }
                            .padding(horizontal = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = key.label,
                            color = colors.fg,
                            fontFamily = LocalMonoFontFamily.current,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SuggestionChip(suggestionPreview: String, onAccept: () -> Unit) {
    val colors = LocalPocketColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onAccept)
            .semantics { contentDescription = "Accept inline suggestion $suggestionPreview" }
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val shape = RoundedCornerShape(4.dp)
        Box(
            modifier = Modifier
                .clip(shape)
                .background(colors.pn2)
                .border(1.dp, colors.ln2, shape)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        ) {
            Text(
                text = "Tab",
                color = colors.dm,
                fontFamily = LocalMonoFontFamily.current,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = suggestionPreview,
            color = colors.fg,
            fontFamily = LocalMonoFontFamily.current,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = "Accept",
            color = colors.ac,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
