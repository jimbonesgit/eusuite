// eumail: the part of Material 3's ColorScheme that eu-look's EuTide.scheme reads and copies (tide_test.sh).

package androidx.compose.material3

import androidx.compose.ui.graphics.Color

data class ColorScheme(
    val background: Color,
    val onBackground: Color,
    val surface: Color,
    val onSurface: Color,
    val surfaceVariant: Color,
    val onSurfaceVariant: Color,
    val surfaceDim: Color,
    val surfaceBright: Color,
    val surfaceContainerLowest: Color,
    val surfaceContainerLow: Color,
    val surfaceContainer: Color,
    val surfaceContainerHigh: Color,
    val surfaceContainerHighest: Color,
)
