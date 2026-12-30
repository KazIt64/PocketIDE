package com.pocketcode.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcode.app.data.settings.CustomThemeConfig
import com.pocketcode.app.data.settings.CustomThemeLogic
import com.pocketcode.app.data.settings.ThemeColorSlot
import com.pocketcode.app.data.settings.ThemeMode
import com.pocketcode.app.data.settings.ThemePreset
import com.pocketcode.app.ui.MainUiState
import com.pocketcode.app.ui.MainViewModel
import com.pocketcode.app.ui.dialogs.OverlayFrame
import com.pocketcode.app.ui.theme.LocalMonoFontFamily
import com.pocketcode.app.ui.theme.LocalPocketColors
import com.pocketcode.app.ui.theme.PocketButton
import com.pocketcode.app.ui.theme.PocketColors
import com.pocketcode.app.ui.theme.PocketIcons
import com.pocketcode.app.ui.theme.PocketSectionLabel
import com.pocketcode.app.ui.theme.PocketTextField
import com.pocketcode.app.ui.theme.PocketToggleChip
import kotlin.math.roundToInt

/**
 * Interactive Theme Studio: live preview, 8 one-tap presets, 6 customizable color slots
 * (Accent, Run CTA, Frame, Cards, Editor, Syntax), quick swatches, RGB sliders, and Hex input.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThemeCustomizerOverlay(vm: MainViewModel, state: MainUiState) {
    val colors = LocalPocketColors.current
    val settings = state.settings
    val custom = settings.customTheme
    var activeSlot by remember { mutableStateOf(ThemeColorSlot.ACCENT) }

    val currentSlotArgb = resolvedSlotArgb(colors, activeSlot)
    val currentHex = CustomThemeLogic.toHex(currentSlotArgb)
    var hexInput by remember(activeSlot, currentHex) { mutableStateOf(currentHex) }
    val (r, g, b) = CustomThemeLogic.rgbOf(currentSlotArgb)

    fun applySlotArgb(argb: Int) {
        val hex = CustomThemeLogic.toHex(argb)
        hexInput = hex
        vm.setCustomTheme(CustomThemeLogic.withSlot(custom, activeSlot, hex))
    }

    OverlayFrame(
        title = "Customize theme",
        onClose = { vm.closeOverlay() },
        maxWidth = 580.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Live Mini IDE Preview
            LiveThemePreviewCard(colors = colors)

            // Base mode + Reset row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PocketToggleChip(
                    label = if (settings.classicUi) "Darcula" else "Studio Dark",
                    selected = settings.theme == ThemeMode.DARCULA,
                    onClick = { vm.setTheme(ThemeMode.DARCULA) },
                    mono = false,
                )
                PocketToggleChip(
                    label = if (settings.classicUi) "IntelliJ Light" else "Studio Light",
                    selected = settings.theme == ThemeMode.LIGHT,
                    onClick = { vm.setTheme(ThemeMode.LIGHT) },
                    mono = false,
                )
                Spacer(Modifier.weight(1f))
                PocketButton(
                    text = "Reset",
                    onClick = { vm.resetCustomTheme() },
                    enabled = custom.hasOverrides,
                    height = 40.dp,
                )
            }

            // One-Tap Presets
            PocketSectionLabel("Presets")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (preset in CustomThemeLogic.PRESETS) {
                    val isSelected = custom.presetId == preset.id &&
                        (preset.id != "default" || !custom.hasOverrides)
                    PresetTile(
                        preset = preset,
                        selected = isSelected,
                        onClick = { vm.applyThemePreset(preset) },
                    )
                }
            }

            // Color Slot Picker
            PocketSectionLabel("Customize color")
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (slot in ThemeColorSlot.entries) {
                    val slotColor = Color(resolvedSlotArgb(colors, slot))
                    val selected = activeSlot == slot
                    val shape = RoundedCornerShape(10.dp)
                    Row(
                        modifier = Modifier
                            .clip(shape)
                            .background(if (selected) colors.ac else colors.pn2)
                            .border(1.dp, if (selected) colors.ac else colors.ln, shape)
                            .clickable(role = Role.Tab) { activeSlot = slot }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(slotColor)
                                .border(1.dp, Color.White.copy(alpha = 0.5f), CircleShape),
                        )
                        Text(
                            text = slot.label,
                            color = if (selected) colors.onAccent else colors.fg,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    }
                }
            }

            // Swatches + Sliders + Hex Card
            val cardShape = RoundedCornerShape(14.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clip(cardShape)
                    .background(colors.bg)
                    .border(1.dp, colors.ln, cardShape)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "${activeSlot.label} color",
                        color = colors.fg,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = currentHex,
                        color = colors.ac,
                        fontFamily = LocalMonoFontFamily.current,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                // 18 Quick Swatches
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (swatchHex in CustomThemeLogic.QUICK_SWATCHES) {
                        val argb = CustomThemeLogic.parseHexArgb(swatchHex) ?: continue
                        val isMatch = swatchHex.equals(currentHex, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color(argb))
                                .border(
                                    width = if (isMatch) 2.5.dp else 1.dp,
                                    color = if (isMatch) colors.fg else colors.ln2,
                                    shape = CircleShape,
                                )
                                .clickable(role = Role.Button) { applySlotArgb(argb) }
                                .semantics { contentDescription = "Pick $swatchHex" },
                        )
                    }
                }

                // RGB Sliders
                RgbChannelSlider(
                    label = "R",
                    value = r,
                    tint = Color(0xFFEF4444),
                    onValueChange = { nextR -> applySlotArgb(CustomThemeLogic.fromRgb(nextR, g, b)) },
                )
                RgbChannelSlider(
                    label = "G",
                    value = g,
                    tint = Color(0xFF10B981),
                    onValueChange = { nextG -> applySlotArgb(CustomThemeLogic.fromRgb(r, nextG, b)) },
                )
                RgbChannelSlider(
                    label = "B",
                    value = b,
                    tint = Color(0xFF3B82F6),
                    onValueChange = { nextB -> applySlotArgb(CustomThemeLogic.fromRgb(r, g, nextB)) },
                )

                // Exact Hex Input
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(currentSlotArgb))
                            .border(1.dp, colors.ln2, RoundedCornerShape(10.dp)),
                    )
                    PocketTextField(
                        value = hexInput,
                        onValueChange = { raw ->
                            hexInput = raw.take(7)
                            val parsed = CustomThemeLogic.parseHexArgb(raw)
                            if (parsed != null) {
                                vm.setCustomTheme(CustomThemeLogic.withSlot(custom, activeSlot, CustomThemeLogic.toHex(parsed)))
                            }
                        },
                        placeholder = "#60A5FA",
                        isError = hexInput.isNotBlank() && CustomThemeLogic.parseHexArgb(hexInput) == null,
                        modifier = Modifier.weight(1f),
                    )
                    val slotOverridden = CustomThemeLogic.slotValue(custom, activeSlot).isNotBlank()
                    if (slotOverridden) {
                        PocketButton(
                            text = "Clear",
                            onClick = {
                                vm.setCustomTheme(CustomThemeLogic.withSlot(custom, activeSlot, ""))
                            },
                            height = 44.dp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveThemePreviewCard(colors: PocketColors) {
    val outerShape = RoundedCornerShape(16.dp)
    val wellShape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(outerShape)
            .background(colors.bg)
            .border(1.dp, colors.ln, outerShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Mini header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(colors.pn)
                .border(1.dp, colors.ln, RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.ac),
                contentAlignment = Alignment.Center,
            ) {
                Icon(PocketIcons.Folder, contentDescription = null, tint = colors.onAccent, modifier = Modifier.size(12.dp))
            }
            Text(
                text = "main.py",
                color = colors.fg,
                fontFamily = LocalMonoFontFamily.current,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Brush.linearGradient(listOf(colors.run, colors.runEnd)))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(PocketIcons.Play, contentDescription = null, tint = colors.onRun, modifier = Modifier.size(11.dp))
                Text("Run", color = colors.onRun, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // Mini recessed editor well
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(wellShape)
                .background(colors.edbg)
                .border(1.dp, colors.ln, wellShape)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = colors.kw, fontWeight = FontWeight.SemiBold)) { append("def ") }
                    withStyle(SpanStyle(color = colors.fn)) { append("greet") }
                    withStyle(SpanStyle(color = colors.fg)) { append("(name):") }
                },
                fontFamily = LocalMonoFontFamily.current,
                fontSize = 11.5.sp,
            )
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = colors.kw, fontWeight = FontWeight.SemiBold)) { append("    return ") }
                    withStyle(SpanStyle(color = colors.st)) { append("f\"Hello, {name}!\"") }
                },
                fontFamily = LocalMonoFontFamily.current,
                fontSize = 11.5.sp,
            )
        }
    }
}

@Composable
private fun PresetTile(
    preset: ThemePreset,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalPocketColors.current
    val shape = RoundedCornerShape(12.dp)
    val bgDot = Color(CustomThemeLogic.parseHexArgb(preset.config.backgroundHex) ?: if (preset.recommendedBase == ThemeMode.LIGHT) 0xFFF1F3F6.toInt() else 0xFF14161B.toInt())
    val acDot = Color(CustomThemeLogic.parseHexArgb(preset.config.accentHex) ?: if (preset.recommendedBase == ThemeMode.LIGHT) 0xFF2563EB.toInt() else 0xFF60A5FA.toInt())
    val runDot = Color(CustomThemeLogic.parseHexArgb(preset.config.runHex) ?: if (preset.recommendedBase == ThemeMode.LIGHT) 0xFFD97706.toInt() else 0xFFF59E0B.toInt())
    Column(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) colors.ac.copy(alpha = 0.16f) else colors.bg)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) colors.ac else colors.ln, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            for (dot in listOf(bgDot, acDot, runDot)) {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(dot)
                        .border(1.dp, colors.ln2, CircleShape),
                )
            }
        }
        Text(
            text = preset.name,
            color = if (selected) colors.ac else colors.fg,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RgbChannelSlider(
    label: String,
    value: Int,
    tint: Color,
    onValueChange: (Int) -> Unit,
) {
    val colors = LocalPocketColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            color = tint,
            fontFamily = LocalMonoFontFamily.current,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            modifier = Modifier.width(14.dp),
        )
        Slider(
            value = value.toFloat(),
            onValueChange = { onValueChange(it.roundToInt()) },
            valueRange = 0f..255f,
            modifier = Modifier.weight(1f).height(28.dp),
            colors = SliderDefaults.colors(
                thumbColor = tint,
                activeTrackColor = tint,
                inactiveTrackColor = colors.pn2,
            ),
        )
        Text(
            text = value.toString().padStart(3, ' '),
            color = colors.dm,
            fontFamily = LocalMonoFontFamily.current,
            fontSize = 11.5.sp,
            modifier = Modifier.width(28.dp),
        )
    }
}

private fun resolvedSlotArgb(colors: PocketColors, slot: ThemeColorSlot): Int = when (slot) {
    ThemeColorSlot.ACCENT -> colors.ac.toArgb()
    ThemeColorSlot.RUN -> colors.run.toArgb()
    ThemeColorSlot.BACKGROUND -> colors.bg.toArgb()
    ThemeColorSlot.SURFACE -> colors.pn.toArgb()
    ThemeColorSlot.EDITOR_BG -> colors.edbg.toArgb()
    ThemeColorSlot.SYNTAX_KW -> colors.kw.toArgb()
}
