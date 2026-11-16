package com.eumeter.keys.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// The family's parts (eumeter ui/theme/Color.kt), as eumessages carries them.
val LogoOrange = Color(0xFFFD5F3A)
val LogoAmber = Color(0xFFFBB82E)
val Ground = Color(0xFF0D0A08)
private val OnSurfaceWarm = Color(0xFFE4DACD)
private val WarmError = Color(0xFFCF4A35)

val BrandBrush = Brush.horizontalGradient(listOf(LogoOrange, LogoAmber))

private val EuDark = darkColorScheme(
    primary = LogoOrange, onPrimary = Ground, secondary = LogoAmber, onSecondary = Ground,
    background = Ground, onBackground = OnSurfaceWarm, surface = Color(0xFF14110E), onSurface = OnSurfaceWarm,
    surfaceVariant = Color(0xFF2A241F), onSurfaceVariant = Color(0xFFB8AC9F),
    surfaceContainer = Color(0xFF1C1815), surfaceContainerHigh = Color(0xFF262119), surfaceContainerHighest = Color(0xFF2E2820),
    outline = Color(0xFF4A4038), outlineVariant = Color(0xFF332C26), error = WarmError, onError = OnSurfaceWarm,
    secondaryContainer = Color(0xFF3A2E24), onSecondaryContainer = OnSurfaceWarm, tertiary = LogoAmber, onTertiary = Ground,
    tertiaryContainer = Color(0xFF3A2E24), onTertiaryContainer = OnSurfaceWarm, primaryContainer = Color(0xFF5A2616), onPrimaryContainer = Color(0xFFFFD9CC),
    surfaceContainerLow = Color(0xFF17130F), surfaceContainerLowest = Ground, surfaceBright = Color(0xFF2E2820), surfaceDim = Ground, inverseSurface = OnSurfaceWarm,
)
private val EuLight = lightColorScheme(
    primary = Color(0xFFC8431F), onPrimary = Color.White, secondary = Color(0xFFB57F0A),
    background = Color(0xFFFBF7F2), onBackground = Color(0xFF1A130A), surface = Color(0xFFFFFFFF), onSurface = Color(0xFF1A130A),
    surfaceVariant = Color(0xFFEFE7DD), onSurfaceVariant = Color(0xFF5E544A),
    surfaceContainer = Color(0xFFF5EFE6), surfaceContainerHigh = Color(0xFFEFE7DD), surfaceContainerHighest = Color(0xFFE8DFD3),
    outline = Color(0xFFB7AB9C), outlineVariant = Color(0xFFDDD3C6), error = WarmError,
    secondaryContainer = Color(0xFFF3E3D3), onSecondaryContainer = Color(0xFF1A130A), tertiary = Color(0xFFB57F0A), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF3E3D3), onTertiaryContainer = Color(0xFF1A130A), primaryContainer = Color(0xFFFFDBD0), onPrimaryContainer = Color(0xFF3A1206),
    surfaceContainerLow = Color(0xFFFAF4EC), surfaceContainerLowest = Color.White, surfaceBright = Color(0xFFFFFFFF), surfaceDim = Color(0xFFE8DFD3),
)

@Composable
fun EuLockTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) EuDark else EuLight, content = content)
}
