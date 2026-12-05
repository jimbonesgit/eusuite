package com.eumeter.keys.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.eumeter.look.EuPalette

// eumeter's palette (ui-core ui/theme/Color.kt and the app's Theme.kt), value
// for value: eumeter is the family's visual model. What can be pressed is
// eumeter's amber on its warm surfaces. The logo's orange → amber is for the
// MARK only (Jim, 2026-11-17: leading with the orange was unasked drift,
// "too red").
val LogoOrange = EuPalette.LogoOrange
val LogoAmber = EuPalette.LogoAmber
val BrandBrush = Brush.horizontalGradient(listOf(LogoOrange, LogoAmber))

// the family's colours (eu-look's EuPalette); the roles below are eusafe's own
private val BackgroundDeep = EuPalette.BackgroundDeep
private val SurfaceDark = EuPalette.SurfaceDark
private val SurfaceElevated = EuPalette.SurfaceElevated
private val SurfaceOverlay = EuPalette.SurfaceOverlay
private val AmberGlow = EuPalette.AmberGlow
private val AmberGlowDim = EuPalette.AmberGlowDim
private val GoldBright = EuPalette.GoldBright
private val OnSurfaceWarm = EuPalette.OnSurfaceWarm
private val OnSurfaceMuted = EuPalette.OnSurfaceMuted
private val OutlineSubtle = EuPalette.OutlineSubtle
private val WarmError = EuPalette.WarmError

private fun mix(a: Color, b: Color, t: Float) = Color(
    red = a.red + (b.red - a.red) * t, green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t, alpha = 1f,
)

private val EuDark = darkColorScheme(
    primary = AmberGlow, onPrimary = BackgroundDeep, primaryContainer = AmberGlowDim, onPrimaryContainer = GoldBright,
    secondary = GoldBright, onSecondary = BackgroundDeep,
    tertiary = GoldBright, onTertiary = BackgroundDeep, tertiaryContainer = SurfaceOverlay, onTertiaryContainer = OnSurfaceWarm,
    background = BackgroundDeep, onBackground = OnSurfaceWarm, surface = SurfaceDark, onSurface = OnSurfaceWarm,
    surfaceVariant = SurfaceElevated, onSurfaceVariant = OnSurfaceMuted,
    // An outline has to be seen around a text field; eumeter's OutlineSubtle is its divider.
    outline = Color(0xFF5A4E44), outlineVariant = OutlineSubtle,
    error = WarmError, onError = OnSurfaceWarm, errorContainer = Color(0xFF3A1A14), onErrorContainer = Color(0xFFF2B8AA),
    surfaceDim = BackgroundDeep, surfaceBright = SurfaceOverlay,
    surfaceContainerLowest = BackgroundDeep, surfaceContainerLow = SurfaceDark, surfaceContainer = SurfaceElevated,
    surfaceContainerHigh = SurfaceOverlay, surfaceContainerHighest = SurfaceOverlay,
    inverseSurface = OnSurfaceWarm, inverseOnSurface = BackgroundDeep, inversePrimary = AmberGlowDim,
    surfaceTint = AmberGlow,
    // "Selected" and "tonal", as eumeter derives them: the top surface step tinted with the accent.
    secondaryContainer = mix(SurfaceOverlay, AmberGlow, 0.28f), onSecondaryContainer = OnSurfaceWarm,
    scrim = Color.Black,
)

private val LightTop = Color(0xFFE6DCCB)
private val EuLight = lightColorScheme(
    primary = AmberGlowDim, onPrimary = OnSurfaceWarm, primaryContainer = GoldBright, onPrimaryContainer = Color(0xFF1A130A),
    secondary = AmberGlow, onSecondary = BackgroundDeep,
    tertiary = AmberGlowDim, onTertiary = OnSurfaceWarm, tertiaryContainer = LightTop, onTertiaryContainer = Color(0xFF1A130A),
    background = Color(0xFFF5EFE6), onBackground = Color(0xFF1A130A), surface = Color(0xFFEDE5D8), onSurface = Color(0xFF1A130A),
    surfaceVariant = LightTop, onSurfaceVariant = Color(0xFF5E544A),
    outline = Color(0xFF8A7D6E), outlineVariant = Color(0xFFD3C8B6),
    error = WarmError, onError = OnSurfaceWarm, errorContainer = Color(0xFFF2B8AA), onErrorContainer = Color(0xFF3A1A14),
    surfaceDim = Color(0xFFE0D6C6), surfaceBright = Color(0xFFF5EFE6),
    surfaceContainerLowest = Color(0xFFFBF7F1), surfaceContainerLow = Color(0xFFF5EFE6), surfaceContainer = Color(0xFFF1EADF),
    surfaceContainerHigh = Color(0xFFEBE3D5), surfaceContainerHighest = LightTop,
    inverseSurface = SurfaceOverlay, inverseOnSurface = OnSurfaceWarm, inversePrimary = mix(AmberGlowDim, Color.White, 0.35f),
    surfaceTint = AmberGlowDim,
    secondaryContainer = mix(LightTop, AmberGlowDim, 0.28f), onSecondaryContainer = Color(0xFF1A130A),
    scrim = Color.Black,
)

@Composable
fun EuLockTheme(content: @Composable () -> Unit) {
    // dark unless the person chose light or the system's (eu-look EuTheme; docs/FAMILY_UI.md §19)
    val dark = com.eumeter.look.euDark()
    // the grounds follow the day and the seasons (eu-look EuTide, eusafe's own tones switch); the accent never does
    // on the desktop, the desktop's proportions (eu-look EuDesk); a phone draws as before
    MaterialTheme(colorScheme = com.eumeter.look.EuTide.follow(if (dark) EuDark else EuLight, dark)) { com.eumeter.look.EuDeskProportions(content) }
}
