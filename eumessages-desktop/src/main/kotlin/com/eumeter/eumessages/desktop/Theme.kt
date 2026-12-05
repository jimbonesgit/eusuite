package com.eumeter.eumessages.desktop

// The phone's Theme.kt (eumessages/…/Theme.kt), as it is there: one look on both.

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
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
    // the stock containers are lilac; these keep buttons and switches in the family's warmth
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

/** The person's look, for any composable that sizes or shapes itself by it. */
val LocalLook = staticCompositionLocalOf { Look() }

/** The window's chips (eu-look EuChips): the word after an act, with its Undo. */
val LocalChips = staticCompositionLocalOf { com.eumeter.look.EuChips() }

fun parseColor(hex: String?): Color? = hex?.removePrefix("#")?.takeIf { it.length == 6 }?.toLongOrNull(16)?.let { Color(0xFF000000 or it) }

/** Dark ink on a light colour, light ink on a dark one. */
fun inkOn(c: Color): Color = if (c.luminance() > 0.45f) Ground else Color(0xFFFFF7EE)

/**
 * The theme colour applied the way eumeter applies its own (ui/theme
 * Accent.kt): the accent, a dim and a bright of it — everything else of the
 * warm scheme stays.
 */
fun withAccent(base: ColorScheme, accent: Color?): ColorScheme {
    accent ?: return base
    val bright = lerp(accent, Color.White, 0.45f)
    return base.copy(
        primary = accent, onPrimary = inkOn(accent), primaryContainer = lerp(accent, Color.Black, 0.45f), onPrimaryContainer = bright,
        secondary = bright, onSecondary = inkOn(bright), tertiary = bright, onTertiary = inkOn(bright),
        secondaryContainer = lerp(accent, base.surface, 0.78f),
    )
}

/** The gradient on the send button, the unread badge, a chosen chip: the brand's own, or the theme colour's. */
@Composable
fun accentBrush(): Brush {
    val accent = parseColor(LocalLook.current.accent) ?: return BrandBrush
    return Brush.horizontalGradient(listOf(MaterialTheme.colorScheme.primary, lerp(accent, Color.White, 0.32f)))
}

/** Ink for anything drawn on [accentBrush]. */
@Composable
fun onAccent(): Color = parseColor(LocalLook.current.accent)?.let { inkOn(it) } ?: Ground

/** Dark or light, as the person chose (or as the desktop is). */
@Composable
fun isDark(look: Look): Boolean = when (look.mode) { 1 -> true; 2 -> false; else -> isSystemInDarkTheme() }

@Composable
fun EuTheme(look: Look, content: @Composable () -> Unit) {
    val dark = isDark(look)
    // the grounds follow the day and the seasons (eu-look EuTide, this app's own switch); the accent never does
    val scheme = withAccent(com.eumeter.look.EuTide.follow(if (dark) EuDark else EuLight, dark), parseColor(look.accent))
    val base = Typography()
    fun TextStyle.scaled() = copy(fontSize = fontSize * look.textScale, lineHeight = lineHeight * look.textScale)
    val type = if (look.textScale == 1f) base else Typography(
        displayLarge = base.displayLarge.scaled(), displayMedium = base.displayMedium.scaled(), displaySmall = base.displaySmall.scaled(),
        headlineLarge = base.headlineLarge.scaled(), headlineMedium = base.headlineMedium.scaled(), headlineSmall = base.headlineSmall.scaled(),
        titleLarge = base.titleLarge.scaled(), titleMedium = base.titleMedium.scaled(), titleSmall = base.titleSmall.scaled(),
        bodyLarge = base.bodyLarge.scaled(), bodyMedium = base.bodyMedium.scaled(), bodySmall = base.bodySmall.scaled(),
        labelLarge = base.labelLarge.scaled(), labelMedium = base.labelMedium.scaled(), labelSmall = base.labelSmall.scaled(),
    )
    // the desktop's proportions, not the phone's finger targets (eu-look EuDesk)
    CompositionLocalProvider(LocalLook provides look) { MaterialTheme(colorScheme = scheme, typography = type) { com.eumeter.look.EuDeskProportions(content) } }
}

/** One conversation in its own colour (as a room is in eumeter): the same scheme, re-accented, for everything inside. */
@Composable
fun Tinted(hex: String?, content: @Composable () -> Unit) {
    val c = parseColor(hex)
    if (c == null) content()
    else CompositionLocalProvider(LocalLook provides LocalLook.current.copy(accent = hex)) {
        MaterialTheme(colorScheme = withAccent(MaterialTheme.colorScheme, c), typography = MaterialTheme.typography, content = content)
    }
}

/** The colours offered wherever a colour is chosen: the family's first, then round the wheel, warm to cool. */
val Swatches = listOf(null, "#FBB82E", "#E8B84B", "#D4860A", "#CF4A35", "#D8577E", "#B46BD6", "#7C7BE8", "#4D9DE0", "#3FB8AF", "#8FD46A", "#B8AC9F")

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
