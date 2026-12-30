package com.pocketcode.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcode.app.editor.Languages

@Composable
fun PocketIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = LocalPocketColors.current.dm,
    active: Boolean = false,
    size: Dp = PocketDimens.TouchTarget,
    iconSize: Dp = 20.dp,
) {
    val colors = LocalPocketColors.current
    val shape = RoundedCornerShape(PocketDimens.RadiusMd)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .then(if (active) Modifier.background(colors.pn2) else Modifier)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = (if (active) colors.ac else tint).copy(alpha = if (enabled) 1f else 0.38f),
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
fun PocketButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    destructive: Boolean = false,
    height: Dp = PocketDimens.TouchTarget,
    leadingIcon: ImageVector? = null,
) {
    val colors = LocalPocketColors.current
    val shape = RoundedCornerShape(PocketDimens.RadiusMd)
    val background = when {
        primary && enabled -> colors.ac
        primary -> colors.pn2
        else -> colors.bg
    }
    val contentColor = when {
        !enabled -> colors.dm.copy(alpha = 0.6f)
        primary -> colors.onAccent
        destructive -> colors.danger
        else -> colors.fg
    }
    val borderColor = when {
        !enabled -> colors.ln
        primary -> colors.ac
        destructive -> colors.danger.copy(alpha = 0.6f)
        else -> colors.ln
    }
    Row(
        modifier = modifier
            .heightIn(min = height)
            .clip(shape)
            .background(background)
            .border(1.dp, borderColor, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            Icon(leadingIcon, contentDescription = null, tint = contentColor, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            color = contentColor,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun PocketTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    mono: Boolean = true,
    singleLine: Boolean = true,
    leadingIcon: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
    onEnter: (() -> Unit)? = null,
    isError: Boolean = false,
    focusRequester: FocusRequester? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = if (onEnter != null) ImeAction.Done else ImeAction.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    val colors = LocalPocketColors.current
    val shape = RoundedCornerShape(10.dp)
    val textStyle = TextStyle(
        color = colors.fg,
        fontFamily = if (mono) LocalMonoFontFamily.current else PocketFonts.Inter,
        fontSize = 13.sp,
    )
    val fieldModifier = if (focusRequester != null) modifier.focusRequester(focusRequester) else modifier
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = fieldModifier,
        singleLine = singleLine,
        textStyle = textStyle,
        visualTransformation = visualTransformation,
        cursorBrush = SolidColor(colors.ac),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        keyboardActions = KeyboardActions(
            onDone = { onEnter?.invoke() },
            onGo = { onEnter?.invoke() },
            onSend = { onEnter?.invoke() },
            onSearch = { onEnter?.invoke() },
        ),
        decorationBox = { innerTextField ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 46.dp)
                    .clip(shape)
                    .background(colors.edbg)
                    .border(1.dp, if (isError) colors.danger else colors.ln, shape)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (leadingIcon != null) {
                    Icon(leadingIcon, contentDescription = null, tint = colors.dm, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty() && placeholder.isNotEmpty()) {
                        Text(
                            text = placeholder,
                            color = colors.dm.copy(alpha = 0.8f),
                            style = textStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    innerTextField()
                }
                if (trailing != null) trailing()
            }
        },
    )
}

@Composable
fun PocketSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = LocalPocketColors.current
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = colors.onAccent,
            checkedTrackColor = colors.ac,
            checkedBorderColor = colors.ac,
            uncheckedThumbColor = colors.dm,
            uncheckedTrackColor = colors.pn2,
            uncheckedBorderColor = colors.ln2,
        ),
    )
}

@Composable
fun PocketToggleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    mono: Boolean = true,
) {
    val colors = LocalPocketColors.current
    val shape = RoundedCornerShape(if (colors.classicUi) 8.dp else 10.dp)
    Box(
        modifier = modifier
            .heightIn(min = 40.dp)
            .clip(shape)
            .background(if (selected) colors.ac else if (colors.classicUi) colors.bg else colors.pn2)
            .border(1.dp, if (selected) colors.ac else colors.ln, shape)
            .clickable(role = Role.Checkbox, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) colors.onAccent else colors.fg,
            fontFamily = if (mono) LocalMonoFontFamily.current else PocketFonts.Inter,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
fun PocketSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    val colors = LocalPocketColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Switch) { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = colors.fg, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(subtitle, color = colors.dm, style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.width(12.dp))
        PocketSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun PocketDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalPocketColors.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        containerColor = colors.pn,
        content = content,
    )
}

@Composable
fun PocketMenuItem(
    text: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    destructive: Boolean = false,
    subtitle: String? = null,
    trailingText: String? = null,
) {
    val colors = LocalPocketColors.current
    val contentColor = when {
        !enabled -> colors.dm.copy(alpha = 0.55f)
        destructive -> colors.danger
        else -> colors.fg
    }
    DropdownMenuItem(
        text = {
            Column {
                Text(text, color = contentColor, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!subtitle.isNullOrEmpty()) {
                    Text(subtitle, color = colors.dm, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        },
        onClick = onClick,
        enabled = enabled,
        leadingIcon = icon?.let {
            {
                Icon(
                    imageVector = it,
                    contentDescription = null,
                    tint = if (destructive) colors.danger else colors.dm,
                    modifier = Modifier.size(18.dp),
                )
            }
        },
        trailingIcon = trailingText?.let {
            {
                Text(it, color = colors.dm, style = MaterialTheme.typography.bodySmall)
            }
        },
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 2.dp),
        modifier = Modifier.heightIn(min = 44.dp),
    )
}

@Composable
fun LanguageBadge(
    languageId: String?,
    modifier: Modifier = Modifier,
    size: Dp = 26.dp,
) {
    val def = Languages.get(languageId ?: "txt")
    val bg = Color(def.iconColor)
    val fg = if (bg.luminance() > 0.55f) Color(0xFF111318) else Color.White
    val density = LocalDensity.current
    val label = def.iconLabel
    val fontPx = size.value * when {
        label.length >= 4 -> 0.28f
        label.length == 3 -> 0.36f
        else -> 0.46f
    }
    val fontSize = with(density) { fontPx.dp.toSp() }
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(6.dp))
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = fontSize,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            style = TextStyle(fontFamily = PocketFonts.Inter),
        )
    }
}

@Composable
fun HorizontalDividerLine(modifier: Modifier = Modifier) {
    val colors = LocalPocketColors.current
    Box(modifier.fillMaxWidth().heightIn(min = 1.dp).background(colors.ln))
}

fun formatRelativeTime(timestamp: Long, now: Long = System.currentTimeMillis()): String {
    if (timestamp <= 0L) return "—"
    val delta = (now - timestamp).coerceAtLeast(0L)
    val minutes = delta / 60_000L
    val hours = delta / 3_600_000L
    val days = delta / 86_400_000L
    return when {
        minutes < 1 -> "Just now"
        minutes < 60 -> "${minutes}m ago"
        hours < 24 -> "${hours}h ago"
        else -> "${days}d ago"
    }
}

/** Simple empty-state block used by panels that arrive in a later phase. */
@Composable
fun PlaceholderPanel(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketColors.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, contentDescription = null, tint = colors.dm, modifier = Modifier.size(30.dp))
        Text(title, color = colors.fg, style = MaterialTheme.typography.titleSmall)
        Text(
            text = body,
            color = colors.dm,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
    }
}

/** Small labelled section row for settings-style lists. */
@Composable
fun PocketSectionLabel(text: String, modifier: Modifier = Modifier) {
    val colors = LocalPocketColors.current
    Text(
        text = text.uppercase(),
        color = colors.dm,
        style = MaterialTheme.typography.labelMedium,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
    )
}
