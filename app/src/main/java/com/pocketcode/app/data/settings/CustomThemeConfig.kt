package com.pocketcode.app.data.settings

import kotlinx.serialization.Serializable

/**
 * User-customizable color overrides persisted in DataStore.
 * Empty strings inherit the active Studio Dark / Studio Light base palette.
 */
@Serializable
data class CustomThemeConfig(
    val presetId: String = "default",
    val accentHex: String = "",
    val runHex: String = "",
    val backgroundHex: String = "",
    val surfaceHex: String = "",
    val editorBgHex: String = "",
    val syntaxKeywordHex: String = "",
) {
    val hasOverrides: Boolean
        get() = accentHex.isNotBlank() ||
            runHex.isNotBlank() ||
            backgroundHex.isNotBlank() ||
            surfaceHex.isNotBlank() ||
            editorBgHex.isNotBlank() ||
            syntaxKeywordHex.isNotBlank()
}

data class ThemePreset(
    val id: String,
    val name: String,
    val recommendedBase: ThemeMode,
    val config: CustomThemeConfig,
)

enum class ThemeColorSlot(val label: String) {
    ACCENT("Accent"),
    RUN("Run CTA"),
    BACKGROUND("Frame"),
    SURFACE("Cards"),
    EDITOR_BG("Editor"),
    SYNTAX_KW("Syntax"),
}

/** Pure JVM-testable color parsing, contrast calculation, derivation, and presets. */
object CustomThemeLogic {

    val PRESETS: List<ThemePreset> = listOf(
        ThemePreset(
            id = "default",
            name = "Studio Bento",
            recommendedBase = ThemeMode.DARCULA,
            config = CustomThemeConfig(presetId = "default"),
        ),
        ThemePreset(
            id = "oled_midnight",
            name = "OLED Midnight",
            recommendedBase = ThemeMode.DARCULA,
            config = CustomThemeConfig(
                presetId = "oled_midnight",
                accentHex = "#38BDF8",
                runHex = "#22C55E",
                backgroundHex = "#06080D",
                surfaceHex = "#0E121B",
                editorBgHex = "#04060A",
                syntaxKeywordHex = "#7DD3FC",
            ),
        ),
        ThemePreset(
            id = "dracula_violet",
            name = "Dracula Violet",
            recommendedBase = ThemeMode.DARCULA,
            config = CustomThemeConfig(
                presetId = "dracula_violet",
                accentHex = "#BD93F9",
                runHex = "#50FA7B",
                backgroundHex = "#1E1F29",
                surfaceHex = "#282A36",
                editorBgHex = "#191A24",
                syntaxKeywordHex = "#FF79C6",
            ),
        ),
        ThemePreset(
            id = "tokyo_night",
            name = "Tokyo Night",
            recommendedBase = ThemeMode.DARCULA,
            config = CustomThemeConfig(
                presetId = "tokyo_night",
                accentHex = "#7AA2F7",
                runHex = "#9ECE6A",
                backgroundHex = "#16161E",
                surfaceHex = "#1F2335",
                editorBgHex = "#1A1B26",
                syntaxKeywordHex = "#BB9AF7",
            ),
        ),
        ThemePreset(
            id = "nord_frost",
            name = "Nord Frost",
            recommendedBase = ThemeMode.DARCULA,
            config = CustomThemeConfig(
                presetId = "nord_frost",
                accentHex = "#88C0D0",
                runHex = "#A3BE8C",
                backgroundHex = "#242933",
                surfaceHex = "#2E3440",
                editorBgHex = "#1E222A",
                syntaxKeywordHex = "#81A1C1",
            ),
        ),
        ThemePreset(
            id = "rose_pine",
            name = "Rose Pine",
            recommendedBase = ThemeMode.DARCULA,
            config = CustomThemeConfig(
                presetId = "rose_pine",
                accentHex = "#EBBCBA",
                runHex = "#F6C177",
                backgroundHex = "#191724",
                surfaceHex = "#1F1D2E",
                editorBgHex = "#14121E",
                syntaxKeywordHex = "#C4A7E7",
            ),
        ),
        ThemePreset(
            id = "gruvbox_warm",
            name = "Gruvbox Warm",
            recommendedBase = ThemeMode.DARCULA,
            config = CustomThemeConfig(
                presetId = "gruvbox_warm",
                accentHex = "#FABD2F",
                runHex = "#B8BB26",
                backgroundHex = "#1D2021",
                surfaceHex = "#282828",
                editorBgHex = "#17191A",
                syntaxKeywordHex = "#FB4934",
            ),
        ),
        ThemePreset(
            id = "paper_mint",
            name = "Paper Mint",
            recommendedBase = ThemeMode.LIGHT,
            config = CustomThemeConfig(
                presetId = "paper_mint",
                accentHex = "#0D9488",
                runHex = "#059669",
                backgroundHex = "#F0F5F4",
                surfaceHex = "#FFFFFF",
                editorBgHex = "#FAFDFC",
                syntaxKeywordHex = "#0F766E",
            ),
        ),
    )

    val QUICK_SWATCHES: List<String> = listOf(
        "#60A5FA", "#38BDF8", "#2563EB", "#818CF8",
        "#A78BFA", "#EC4899", "#F43F5E", "#F59E0B",
        "#22C55E", "#10B981", "#14B8A6", "#E2E8F0",
        "#06080D", "#14161B", "#1E222A", "#282A36",
        "#FFFFFF", "#F1F3F6",
    )

    /** Parses `#RRGGBB` or `RRGGBB` into an opaque ARGB int (`0xFFRRGGBB`), or null if invalid. */
    fun parseHexArgb(raw: String): Int? {
        val trimmed = raw.trim().removePrefix("#")
        if (trimmed.length != 6) return null
        val rgb = trimmed.toIntOrNull(16) ?: return null
        return (0xFF shl 24) or (rgb and 0x00FFFFFF)
    }

    /** Formats an ARGB int to uppercase `#RRGGBB`. */
    fun toHex(argb: Int): String {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return "#%02X%02X%02X".format(r, g, b)
    }

    /** Normalizes valid user hex input to `#RRGGBB`, or empty string if blank/invalid. */
    fun normalizeHex(raw: String): String = parseHexArgb(raw)?.let(::toHex) ?: ""

    fun rgbOf(argb: Int): Triple<Int, Int, Int> =
        Triple((argb ushr 16) and 0xFF, (argb ushr 8) and 0xFF, argb and 0xFF)

    fun fromRgb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r.coerceIn(0, 255)) shl 16) or ((g.coerceIn(0, 255)) shl 8) or b.coerceIn(0, 255)

    /** Perceived luminance in [0.0, 1.0] (ITU-R BT.709). */
    fun luminance(argb: Int): Double {
        val (r, g, b) = rgbOf(argb)
        return (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255.0
    }

    /** Picks dark ink or crisp white ink for guaranteed high contrast on top of [bgArgb]. */
    fun contrastingInk(bgArgb: Int): Int =
        if (luminance(bgArgb) > 0.54) 0xFF0F172A.toInt() else 0xFFFFFFFF.toInt()

    /** Blends [a] toward [b] by [fraction] in [0f, 1f]. */
    fun blend(a: Int, b: Int, fraction: Float): Int {
        val f = fraction.coerceIn(0f, 1f)
        val (ar, ag, ab) = rgbOf(a)
        val (br, bg, bb) = rgbOf(b)
        return fromRgb(
            (ar + (br - ar) * f).toInt(),
            (ag + (bg - ag) * f).toInt(),
            (ab + (bb - ab) * f).toInt(),
        )
    }

    /** Shifts brightness slightly lighter (for dark themes) or darker (for light themes). */
    fun shiftSurface(argb: Int, isDark: Boolean, amount: Float): Int =
        if (isDark) blend(argb, 0xFFFFFFFF.toInt(), amount) else blend(argb, 0xFF000000.toInt(), amount)

    fun slotValue(config: CustomThemeConfig, slot: ThemeColorSlot): String = when (slot) {
        ThemeColorSlot.ACCENT -> config.accentHex
        ThemeColorSlot.RUN -> config.runHex
        ThemeColorSlot.BACKGROUND -> config.backgroundHex
        ThemeColorSlot.SURFACE -> config.surfaceHex
        ThemeColorSlot.EDITOR_BG -> config.editorBgHex
        ThemeColorSlot.SYNTAX_KW -> config.syntaxKeywordHex
    }

    fun withSlot(config: CustomThemeConfig, slot: ThemeColorSlot, hex: String): CustomThemeConfig {
        val clean = normalizeHex(hex)
        return when (slot) {
            ThemeColorSlot.ACCENT -> config.copy(presetId = "custom", accentHex = clean)
            ThemeColorSlot.RUN -> config.copy(presetId = "custom", runHex = clean)
            ThemeColorSlot.BACKGROUND -> config.copy(presetId = "custom", backgroundHex = clean)
            ThemeColorSlot.SURFACE -> config.copy(presetId = "custom", surfaceHex = clean)
            ThemeColorSlot.EDITOR_BG -> config.copy(presetId = "custom", editorBgHex = clean)
            ThemeColorSlot.SYNTAX_KW -> config.copy(presetId = "custom", syntaxKeywordHex = clean)
        }
    }
}
