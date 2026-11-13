package com.eumeter.eumessages

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import kotlin.math.abs

// The family's parts, as eumeter's ui/theme/Color.kt names them.
val LogoOrange = Color(0xFFFD5F3A)
val LogoAmber = Color(0xFFFBB82E)
val Ground = Color(0xFF0D0A08)
private val OnSurfaceWarm = Color(0xFFE4DACD)
private val WarmError = Color(0xFFCF4A35)

/** The brand gradient, left to right — the unread badge, the send button, the mark. */
val BrandBrush = Brush.horizontalGradient(listOf(LogoOrange, LogoAmber))

// The family's schemes as euview, eufiles and euweather carry them, with
// eumeter's warm text and error colours (the stock Material ones are cold).
private val EuDark = darkColorScheme(
    primary = LogoOrange, onPrimary = Ground, secondary = LogoAmber, onSecondary = Ground,
    background = Ground, onBackground = OnSurfaceWarm, surface = Color(0xFF14110E), onSurface = OnSurfaceWarm,
    surfaceVariant = Color(0xFF2A241F), onSurfaceVariant = Color(0xFFB8AC9F),
    surfaceContainer = Color(0xFF1C1815), surfaceContainerHigh = Color(0xFF262119), surfaceContainerHighest = Color(0xFF2E2820),
    outline = Color(0xFF4A4038), outlineVariant = Color(0xFF332C26), error = WarmError, onError = OnSurfaceWarm,
)
private val EuLight = lightColorScheme(
    primary = Color(0xFFC8431F), onPrimary = Color.White, secondary = Color(0xFFB57F0A),
    background = Color(0xFFFBF7F2), onBackground = Color(0xFF1A130A), surface = Color(0xFFFFFFFF), onSurface = Color(0xFF1A130A),
    surfaceVariant = Color(0xFFEFE7DD), onSurfaceVariant = Color(0xFF5E544A),
    surfaceContainer = Color(0xFFF5EFE6), surfaceContainerHigh = Color(0xFFEFE7DD), surfaceContainerHighest = Color(0xFFE8DFD3),
    outline = Color(0xFFB7AB9C), outlineVariant = Color(0xFFDDD3C6), error = WarmError,
)

@Composable
fun EuTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) EuDark else EuLight, content = content)

/**
 * The eumessages mark, drawn live: the empty bubble with the dial's three
 * dots in the family colours. With [typing] the dots rise one after another,
 * the way text being typed shows — the idea of the mark, moving.
 */
@Composable
fun EuMark(size: Dp, modifier: Modifier = Modifier, typing: Boolean = false) {
    val phase = if (typing) {
        val t by rememberInfiniteTransition(label = "typing").animateFloat(
            0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart), label = "phase",
        )
        t
    } else -1f
    Canvas(modifier.size(size)) {
        val u = this.size.width / 64f                    // the mark on a 64-unit square
        val stroke = 5.2f * u
        val left = 6f * u; val top = 11f * u; val right = 58f * u; val bottom = 45f * u
        drawRoundRect(
            BrandBrush, topLeft = Offset(left, top), size = Size(right - left, bottom - top),
            cornerRadius = CornerRadius(10f * u), style = Stroke(stroke),
        )
        drawPath(Path().apply {
            moveTo(15f * u, bottom - stroke / 2); lineTo(12f * u, 56f * u); lineTo(27f * u, bottom - stroke / 2); close()
        }, BrandBrush)
        for (i in 0..2) {
            // each dot's turn comes a beat after the one before it
            val lift = if (phase < 0f) 0f else (1f - abs(((phase - i * 0.18f + 1f) % 1f) * 4f - 1f)).coerceIn(0f, 1f)
            drawCircle(
                lerp(LogoOrange, LogoAmber, i / 2f), radius = 3.9f * u,
                center = Offset((19f + i * 13f) * u, 28f * u - lift * 4f * u),
            )
        }
    }
}
