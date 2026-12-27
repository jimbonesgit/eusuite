package com.eumeter.look

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * THE EU FAMILY'S LOOK, for eufiles and euview (Jim, 2026-11-14: "eumeter
 * is a great model of it"). eumeter's own palette, type scale and shapes —
 * the warm dark grey (never black: eye strain), amber accent, warm off-white
 * text, 12 dp panels — eumeter's own colours ([EuPalette], which eumeter's
 * ui-core Color.kt also reads) so the apps read as one family. Lives in
 * eu-look, which every family app compiles as source.
 */
object EuFamilyTheme {
    // the family's colours (EuPalette); the roles below are this theme's
    private val BackgroundDeep = EuPalette.BackgroundDeep
    private val SurfaceDark = EuPalette.SurfaceDark
    private val SurfaceElevated = EuPalette.SurfaceElevated
    private val SurfaceOverlay = EuPalette.SurfaceOverlay
    private val AmberGlow = EuPalette.AmberGlow
    private val AmberGlowDim = EuPalette.AmberGlowDim
    private val GoldBright = EuPalette.GoldBright
    private val ArcHigh = EuPalette.ArcHigh
    private val OnSurfaceWarm = EuPalette.OnSurfaceWarm
    private val OnSurfaceMuted = EuPalette.OnSurfaceMuted
    private val OutlineSubtle = EuPalette.OutlineSubtle
    private val WarmError = EuPalette.WarmError

    val dark: ColorScheme = darkColorScheme(
        primary = AmberGlow, onPrimary = BackgroundDeep,
        primaryContainer = AmberGlowDim, onPrimaryContainer = GoldBright,
        secondary = ArcHigh, onSecondary = BackgroundDeep,
        secondaryContainer = SurfaceElevated, onSecondaryContainer = OnSurfaceWarm,
        tertiary = GoldBright,
        background = BackgroundDeep, onBackground = OnSurfaceWarm,
        surface = SurfaceDark, onSurface = OnSurfaceWarm,
        surfaceVariant = SurfaceElevated, onSurfaceVariant = OnSurfaceMuted,
        // EVERY surface role, warm. Material draws menus on surfaceContainer,
        // dialogs on surfaceContainerHigh and sheets on surfaceContainerLow;
        // left unset they are its stock bluish greys (a #22232B rename dialog
        // on the warm ground). The steps are eumeter's own (its desktop theme:
        // surfaceContainer = SurfaceElevated, surfaceContainerHigh = SurfaceOverlay).
        surfaceDim = BackgroundDeep, surfaceBright = SurfaceOverlay,
        surfaceContainerLowest = BackgroundDeep, surfaceContainerLow = SurfaceDark,
        surfaceContainer = SurfaceElevated, surfaceContainerHigh = SurfaceOverlay,
        surfaceContainerHighest = SurfaceOverlay,
        surfaceTint = AmberGlow,
        inverseSurface = OnSurfaceWarm, inverseOnSurface = BackgroundDeep, inversePrimary = AmberGlowDim,
        outline = OutlineSubtle, outlineVariant = OutlineSubtle,
        error = WarmError, onError = OnSurfaceWarm,
        errorContainer = Color(0xFF3A1A14), onErrorContainer = Color(0xFFF2B8AA),
        scrim = Color.Black,
    )

    val light: ColorScheme = lightColorScheme(
        primary = AmberGlowDim, onPrimary = OnSurfaceWarm,
        secondaryContainer = EuPalette.LightTop, onSecondaryContainer = EuPalette.LightInk,
        background = EuPalette.LightPage, onBackground = EuPalette.LightInk,
        surface = Color(0xFFEDE5D8), onSurface = EuPalette.LightInk,
        surfaceVariant = EuPalette.LightTop, onSurfaceVariant = Color(0xFF5E544A),
        // the same roles in the light look: warm paper, a step darker each (never Material's lilac greys)
        surfaceDim = Color(0xFFE0D6C6), surfaceBright = EuPalette.LightPage,
        surfaceContainerLowest = Color(0xFFFBF7F1), surfaceContainerLow = EuPalette.LightPage,
        surfaceContainer = Color(0xFFF1EADF), surfaceContainerHigh = Color(0xFFEBE3D5),
        surfaceContainerHighest = EuPalette.LightTop,
        surfaceTint = AmberGlowDim,
        inverseSurface = EuPalette.SurfaceOverlay, inverseOnSurface = OnSurfaceWarm, inversePrimary = AmberGlow,
        outline = Color(0xFF8A7D6E), outlineVariant = Color(0xFFD3C8B6),
        error = WarmError,
    )

    // THE FONT IS NAMED, ALWAYS (2026-12-26). With no family named, a computer's drawing library looks through every font
    // there is for the first line of each weight, in each window, and then takes this same one: a third of a second a weight, measured
    // on a computer with 1592 families, against three hundredths. The same letters, pixel for pixel (33 screens of four programs). On a phone the two are one.
    private val PLAIN = androidx.compose.ui.text.font.FontFamily.Default
    val typography = Typography(
        titleLarge = TextStyle(fontFamily = PLAIN, fontWeight = FontWeight.W500, fontSize = 22.sp, lineHeight = 28.sp),
        titleMedium = TextStyle(fontFamily = PLAIN, fontWeight = FontWeight.W500, fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.15.sp),
        bodyLarge = TextStyle(fontFamily = PLAIN, fontWeight = FontWeight.W400, fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.5.sp),
        bodyMedium = TextStyle(fontFamily = PLAIN, fontWeight = FontWeight.W400, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.25.sp),
        labelLarge = TextStyle(fontFamily = PLAIN, fontWeight = FontWeight.W500, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp),
        labelSmall = TextStyle(fontFamily = PLAIN, fontWeight = FontWeight.W500, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.5.sp),
    )

    val shapes = Shapes(
        extraSmall = RoundedCornerShape(4.dp), small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(12.dp),
        large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(28.dp),
    )

    /** A chosen accent in place of the amber (the same re-colouring eumeter's theme colour does). */
    fun withAccent(base: ColorScheme, accent: Color?): ColorScheme {
        if (accent == null) return base
        fun mix(a: Color, b: Color, t: Float) = Color(a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, 1f)
        val on = if (accent.red * 0.299f + accent.green * 0.587f + accent.blue * 0.114f > 0.6f) EuPalette.BackgroundDeep else EuPalette.OnSurfaceWarm
        return base.copy(primary = accent, onPrimary = on, surfaceTint = accent, primaryContainer = mix(accent, Color.Black, 0.45f),
            onPrimaryContainer = mix(accent, Color.White, 0.55f), tertiary = mix(accent, Color.White, 0.35f))
    }
}

/** The family theme around [content]. */
@Composable
fun EuFamily(dark: Boolean, accent: Color? = null, content: @Composable () -> Unit) {
    MaterialTheme(
        // The grounds follow the day and the seasons (EuTide); the accent never does.
        colorScheme = EuFamilyTheme.withAccent(EuTide.follow(if (dark) EuFamilyTheme.dark else EuFamilyTheme.light, dark), accent),
        typography = EuFamilyTheme.typography,
        shapes = EuFamilyTheme.shapes,
        // the desktop's proportions, not the phone's finger targets (EuDesk); a phone draws as before
        content = { EuDeskProportions(content) },
    )
}
