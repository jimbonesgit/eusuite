package com.eumeter.keys.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// eumeter's palette (ui-core ui/theme/Color.kt and the app's Theme.kt), value
// for value: eumeter is the family's visual model. What can be pressed is
// eumeter's amber on its warm surfaces. The logo's orange → amber is for the
// MARK only (Jim, 2026-11-17: leading with the orange was unasked drift,
// "too red").
val LogoOrange = Color(0xFFFD5F3A)
val LogoAmber = Color(0xFFFBB82E)
val BrandBrush = Brush.horizontalGradient(listOf(LogoOrange, LogoAmber))

private val BackgroundDeep = Color(0xFF14110E)
private val SurfaceDark = Color(0xFF1C1815)
private val SurfaceElevated = Color(0xFF262119)
private val SurfaceOverlay = Color(0xFF2E2820)
private val AmberGlow = Color(0xFFD4860A)
private val AmberGlowDim = Color(0xFF8A5500)
private val GoldBright = Color(0xFFE8B84B)
private val OnSurfaceWarm = Color(0xFFE4DACD)
private val OnSurfaceMuted = Color(0xFF9A8878)
private val OutlineSubtle = Color(0xFF332C26)
private val WarmError = Color(0xFFCF4A35)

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
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) EuDark else EuLight, content = content)
}
