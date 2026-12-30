package com.pocketcode.app.ui.theme

import android.app.Activity
import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcode.app.R
import com.pocketcode.app.data.settings.CustomThemeConfig
import com.pocketcode.app.data.settings.CustomThemeLogic
import com.pocketcode.app.data.settings.ThemeMode

/**
 * IntelliJ New UI palette tokens ported 1:1 from `www/index.html` CSS variables.
 * Names follow the web CSS custom properties so future parity work can compare
 * directly: bg, edbg, pn, pn2, ln, ln2, fg, dm, ac, sel, sel2, sel3, esel, cl,
 * gu, kw, st, nu, co, fn, tg, pr, danger, ok, run.
 */
@Immutable
data class PocketColors(
    val isDark: Boolean,
    val bg: Color,
    val edbg: Color,
    val pn: Color,
    val pn2: Color,
    val ln: Color,
    val ln2: Color,
    val fg: Color,
    val dm: Color,
    val ac: Color,
    val sel: Color,
    val sel2: Color,
    val sel3: Color,
    val esel: Color,
    val cl: Color,
    val gu: Color,
    val kw: Color,
    val st: Color,
    val nu: Color,
    val co: Color,
    val fn: Color,
    val tg: Color,
    val pr: Color,
    val danger: Color,
    val ok: Color,
    val run: Color,
    val runEnd: Color = Color(0xFFD97706),
    val onAccent: Color = Color.White,
    val onRun: Color = Color.White,
    val classicUi: Boolean = false,
) {
    val dangerContainer: Color get() = danger.copy(alpha = 0.16f)
}

object PocketPalette {
    /** Studio Bento Light — crisp studio gray canvas with elevated white modular cards. */
    val Light = PocketColors(
        isDark = false,
        bg = Color(0xFFF1F3F6),
        edbg = Color(0xFFFFFFFF),
        pn = Color(0xFFFFFFFF),
        pn2 = Color(0xFFE6E9EF),
        ln = Color(0xFFD8DDE6),
        ln2 = Color(0xFFBCC4D2),
        fg = Color(0xFF181B22),
        dm = Color(0xFF5A6272),
        ac = Color(0xFF2563EB),
        sel = Color(0xFFDBEAFE),
        sel2 = Color(0xFFBFDBFE),
        sel3 = Color(0xFF93C5FD),
        esel = Color(0xFFBFDBFE),
        cl = Color(0xFFF1F5FD),
        gu = Color(0xFF838C9E),
        kw = Color(0xFF1D4ED8),
        st = Color(0xFF047857),
        nu = Color(0xFFBE185D),
        co = Color(0xFF7B8394),
        fn = Color(0xFFB45309),
        tg = Color(0xFF1D4ED8),
        pr = Color(0xFF7E22CE),
        danger = Color(0xFFDC2626),
        ok = Color(0xFF059669),
        run = Color(0xFFD97706),
        runEnd = Color(0xFFB45309),
        onAccent = Color.White,
        onRun = Color.White,
    )

    /** Studio Bento Dark (default) — warm graphite studio frame, recessed editor well, cobalt + amber accents. */
    val Dark = PocketColors(
        isDark = true,
        bg = Color(0xFF14161B),
        edbg = Color(0xFF0E1015),
        pn = Color(0xFF1C1F27),
        pn2 = Color(0xFF242833),
        ln = Color(0xFF2E3340),
        ln2 = Color(0xFF3E4556),
        fg = Color(0xFFECEEF2),
        dm = Color(0xFF9299A8),
        ac = Color(0xFF60A5FA),
        sel = Color(0xFF23324D),
        sel2 = Color(0xFF2D4063),
        sel3 = Color(0xFF3B527E),
        esel = Color(0xFF253759),
        cl = Color(0xFF181C26),
        gu = Color(0xFF666E7F),
        kw = Color(0xFF60A5FA),
        st = Color(0xFF34D399),
        nu = Color(0xFFF472B6),
        co = Color(0xFF747D90),
        fn = Color(0xFFFBBF24),
        tg = Color(0xFF7DD3FC),
        pr = Color(0xFFC084FC),
        danger = Color(0xFFF87171),
        ok = Color(0xFF10B981),
        run = Color(0xFFF59E0B),
        runEnd = Color(0xFFD97706),
        onAccent = Color(0xFF0A192F),
        onRun = Color(0xFF1F1302),
    )

    /** Classic IntelliJ Light palette (pre-Studio Bento). */
    val ClassicLight = PocketColors(
        isDark = false,
        bg = Color(0xFFF8F9FA),
        edbg = Color(0xFFFFFFFF),
        pn = Color(0xFFF0F1F4),
        pn2 = Color(0xFFE4E6EC),
        ln = Color(0xFFD0D4DD),
        ln2 = Color(0xFFB8BDC6),
        fg = Color(0xFF1A1D23),
        dm = Color(0xFF6E7380),
        ac = Color(0xFF3A6BFF),
        sel = Color(0xFFD6E4FF),
        sel2 = Color(0xFFB8CCFF),
        sel3 = Color(0xFF9FB3FF),
        esel = Color(0xFFB8D0FF),
        cl = Color(0xFFE8EDF7),
        gu = Color(0xFF8A8FA6),
        kw = Color(0xFF0044CC),
        st = Color(0xFF0A7B1E),
        nu = Color(0xFF1A55E8),
        co = Color(0xFF8E8E96),
        fn = Color(0xFF005A8A),
        tg = Color(0xFF0044CC),
        pr = Color(0xFF8B0A9E),
        danger = Color(0xFFE04040),
        ok = Color(0xFF2E8B40),
        run = Color(0xFF5B7CE0),
        runEnd = Color(0xFF2F68D8),
        onAccent = Color.White,
        onRun = Color.White,
        classicUi = true,
    )

    /** Classic Darcula palette (pre-Studio Bento). */
    val ClassicDark = PocketColors(
        isDark = true,
        bg = Color(0xFF171920),
        edbg = Color(0xFF121318),
        pn = Color(0xFF20222B),
        pn2 = Color(0xFF272A34),
        ln = Color(0xFF343743),
        ln2 = Color(0xFF3D4150),
        fg = Color(0xFFE4E6EB),
        dm = Color(0xFF9DA0A8),
        ac = Color(0xFF6C9CFF),
        sel = Color(0xFF2C3350),
        sel2 = Color(0xFF3A4160),
        sel3 = Color(0xFF484F70),
        esel = Color(0xFF2D3A5E),
        cl = Color(0xFF1D202B),
        gu = Color(0xFF7A7D8A),
        kw = Color(0xFF8AB4FF),
        st = Color(0xFF7FC960),
        nu = Color(0xFF44C8FF),
        co = Color(0xFF8B8F9A),
        fn = Color(0xFF7CC8FF),
        tg = Color(0xFF9BB8FF),
        pr = Color(0xFFD08FFF),
        danger = Color(0xFFF2C94C),
        ok = Color(0xFF7FC960),
        run = Color(0xFF6D4CE8),
        runEnd = Color(0xFF2F68D8),
        onAccent = Color.White,
        onRun = Color.White,
        classicUi = true,
    )

    fun forMode(
        mode: ThemeMode,
        custom: CustomThemeConfig = CustomThemeConfig(),
        classicUi: Boolean = false,
    ): PocketColors {
        val base = when {
            classicUi && mode == ThemeMode.LIGHT -> ClassicLight
            classicUi -> ClassicDark
            mode == ThemeMode.LIGHT -> Light
            else -> Dark
        }
        if (!custom.hasOverrides) return base
        val bgArgb = CustomThemeLogic.parseHexArgb(custom.backgroundHex) ?: base.bg.toArgb()
        val pnArgb = CustomThemeLogic.parseHexArgb(custom.surfaceHex) ?: base.pn.toArgb()
        val edbgArgb = CustomThemeLogic.parseHexArgb(custom.editorBgHex) ?: base.edbg.toArgb()
        val acArgb = CustomThemeLogic.parseHexArgb(custom.accentHex) ?: base.ac.toArgb()
        val runArgb = CustomThemeLogic.parseHexArgb(custom.runHex) ?: base.run.toArgb()
        val kwArgb = CustomThemeLogic.parseHexArgb(custom.syntaxKeywordHex) ?: base.kw.toArgb()

        val isDark = base.isDark
        val hasSurfaceOverride = custom.surfaceHex.isNotBlank()
        val pn2Argb = if (hasSurfaceOverride) CustomThemeLogic.shiftSurface(pnArgb, isDark, 0.06f) else base.pn2.toArgb()
        val lnArgb = if (hasSurfaceOverride || custom.backgroundHex.isNotBlank()) {
            CustomThemeLogic.shiftSurface(pnArgb, isDark, 0.12f)
        } else {
            base.ln.toArgb()
        }
        val ln2Argb = if (hasSurfaceOverride || custom.backgroundHex.isNotBlank()) {
            CustomThemeLogic.shiftSurface(pnArgb, isDark, 0.20f)
        } else {
            base.ln2.toArgb()
        }
        val selArgb = CustomThemeLogic.blend(bgArgb, acArgb, if (isDark) 0.24f else 0.18f)
        val clArgb = CustomThemeLogic.shiftSurface(edbgArgb, isDark, 0.04f)
        val runEndArgb = CustomThemeLogic.blend(runArgb, 0xFF000000.toInt(), 0.18f)
        val fgArgb = if (custom.backgroundHex.isNotBlank() || hasSurfaceOverride) {
            if (CustomThemeLogic.luminance(pnArgb) > 0.54) 0xFF181B22.toInt() else 0xFFECEEF2.toInt()
        } else {
            base.fg.toArgb()
        }

        return base.copy(
            bg = Color(bgArgb),
            edbg = Color(edbgArgb),
            pn = Color(pnArgb),
            pn2 = Color(pn2Argb),
            ln = Color(lnArgb),
            ln2 = Color(ln2Argb),
            fg = Color(fgArgb),
            ac = Color(acArgb),
            sel = Color(selArgb),
            esel = Color(selArgb),
            cl = Color(clArgb),
            kw = Color(kwArgb),
            run = Color(runArgb),
            runEnd = Color(runEndArgb),
            onAccent = Color(CustomThemeLogic.contrastingInk(acArgb)),
            onRun = Color(CustomThemeLogic.contrastingInk(runArgb)),
        )
    }
}

val LocalPocketColors = staticCompositionLocalOf { PocketPalette.Dark }

object PocketFonts {
    val Inter: FontFamily = FontFamily(
        Font(R.font.inter_regular, FontWeight.Normal),
        Font(R.font.inter_medium, FontWeight.Medium),
        Font(R.font.inter_semibold, FontWeight.SemiBold),
        Font(R.font.inter_semibold, FontWeight.Bold),
    )

    val JetBrainsMono: FontFamily = FontFamily(
        Font(R.font.jetbrains_mono_regular, FontWeight.Normal),
        Font(R.font.jetbrains_mono_medium, FontWeight.Medium),
        Font(R.font.jetbrains_mono_medium, FontWeight.SemiBold),
        Font(R.font.jetbrains_mono_medium, FontWeight.Bold),
    )
}

val LocalMonoFontFamily = staticCompositionLocalOf { PocketFonts.JetBrainsMono }

/** Layout constants shared by composables. */
object PocketDimens {
    val TouchTarget = 48.dp
    val HeaderHeight = 52.dp
    val TabHeight = 48.dp
    val BreadcrumbHeight = 28.dp
    val StatusBarHeight = 24.dp
    val BottomBarHeight = 60.dp
    val KeyHeight = 38.dp
    val RailWidth = 48.dp
    val SidebarWidth = 300.dp
    val DrawerWidth = 320.dp
    val RadiusSm = 4.dp
    val RadiusMd = 12.dp
    val RadiusLg = 20.dp
}

private val PocketTypography = Typography(
    // MaterialTheme's default LocalTextStyle is bodyLarge; match the web's 13px base.
    bodyLarge = TextStyle(fontFamily = PocketFonts.Inter, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 19.sp),
    bodyMedium = TextStyle(fontFamily = PocketFonts.Inter, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 17.sp),
    bodySmall = TextStyle(fontFamily = PocketFonts.Inter, fontWeight = FontWeight.Normal, fontSize = 11.sp, lineHeight = 15.sp),
    labelLarge = TextStyle(fontFamily = PocketFonts.Inter, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp),
    labelMedium = TextStyle(fontFamily = PocketFonts.Inter, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 15.sp),
    labelSmall = TextStyle(fontFamily = PocketFonts.Inter, fontWeight = FontWeight.Medium, fontSize = 10.sp, lineHeight = 14.sp),
    titleLarge = TextStyle(fontFamily = PocketFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = PocketFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    titleSmall = TextStyle(fontFamily = PocketFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp),
)

private fun PocketColors.toColorScheme() =
    if (isDark) {
        darkColorScheme(
            primary = ac,
            onPrimary = onAccent,
            primaryContainer = sel,
            onPrimaryContainer = fg,
            secondary = ac,
            onSecondary = onAccent,
            tertiary = run,
            onTertiary = onRun,
            background = bg,
            onBackground = fg,
            surface = pn,
            onSurface = fg,
            surfaceVariant = pn2,
            onSurfaceVariant = dm,
            outline = ln2,
            outlineVariant = ln,
            error = danger,
            onError = Color(0xFF14161B),
            scrim = Color.Black,
        ).copy(
            surfaceContainerLowest = bg,
            surfaceContainerLow = pn,
            surfaceContainer = pn,
            surfaceContainerHigh = pn,
            surfaceContainerHighest = pn2,
            surfaceBright = pn2,
            surfaceDim = bg,
            inverseSurface = fg,
            inverseOnSurface = bg,
            inversePrimary = ac,
        )
    } else {
        lightColorScheme(
            primary = ac,
            onPrimary = Color.White,
            primaryContainer = sel,
            onPrimaryContainer = fg,
            secondary = ac,
            onSecondary = Color.White,
            tertiary = run,
            background = bg,
            onBackground = fg,
            surface = pn,
            onSurface = fg,
            surfaceVariant = pn2,
            onSurfaceVariant = dm,
            outline = ln2,
            outlineVariant = ln,
            error = danger,
            onError = Color.White,
            scrim = Color.Black,
        ).copy(
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = pn,
            surfaceContainer = pn,
            surfaceContainerHigh = pn,
            surfaceContainerHighest = pn2,
            surfaceBright = Color.White,
            surfaceDim = pn2,
            inverseSurface = fg,
            inverseOnSurface = bg,
            inversePrimary = ac,
        )
    }

const val LARGE_TEXT_SCALE = 1.15f

@Composable
fun PocketTheme(
    mode: ThemeMode,
    largeText: Boolean = false,
    customTheme: CustomThemeConfig = CustomThemeConfig(),
    classicUi: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colors = PocketPalette.forMode(mode, customTheme, classicUi)
    val colorScheme = colors.toColorScheme()
    val view = LocalView.current
    val density = LocalDensity.current

    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context as? ComponentActivity
            if (activity != null) {
                val transparent = AndroidColor.TRANSPARENT
                val style = if (colors.isDark) {
                    SystemBarStyle.dark(transparent)
                } else {
                    SystemBarStyle.light(transparent, transparent)
                }
                activity.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
        }
    }

    val scaledDensity = if (largeText) {
        Density(density.density, density.fontScale * LARGE_TEXT_SCALE)
    } else {
        density
    }

    CompositionLocalProvider(
        LocalPocketColors provides colors,
        LocalMonoFontFamily provides PocketFonts.JetBrainsMono,
        LocalDensity provides scaledDensity,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = PocketTypography,
            content = content,
        )
    }
}

/** Slight convenience for places that need a Color's ARGB int. */
fun Color.argb(): Int = toArgb()
