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
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.SolidColor
import com.eumeter.look.EuFamilyTheme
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

// The family's parts, as eumeter's ui/theme/Color.kt names them. The logo's
// orange → amber belongs to the MARK alone (EuMark below, the launcher icon);
// everything a finger touches is in the theme's accent — eumeter's amber
// unless the person chose another (docs/FAMILY_UI.md).
val LogoOrange = com.eumeter.look.EuPalette.LogoOrange
val LogoAmber = com.eumeter.look.EuPalette.LogoAmber
val Ground = com.eumeter.look.EuPalette.BackgroundDeep
/** The family's interactive accent, eumeter's amber: what "no colour chosen" means. */
val FamilyAmber = com.eumeter.look.EuPalette.AmberGlow

/** The brand gradient, left to right — the mark, and nothing else. */
val BrandBrush = Brush.horizontalGradient(listOf(LogoOrange, LogoAmber))

// THE FAMILY'S SCHEMES, eumeter's own: ui-core's EuFamilyTheme (shared with
// euview and eufiles, copied in at build time — see build.gradle.kts).
private val EuDark = EuFamilyTheme.dark
private val EuLight = EuFamilyTheme.light

/** The person's look, for any composable that sizes or shapes itself by it. */
val LocalLook = staticCompositionLocalOf { Look() }

/** The app's chips (eu-look EuChips): the word after an act, with its Undo. Held by MainActivity, drawn once at the bottom. */
val LocalChips = staticCompositionLocalOf { com.eumeter.look.EuChips() }

fun parseColor(hex: String?): Color? = runCatching { hex?.let { Color(android.graphics.Color.parseColor(it)) } }.getOrNull()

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

/** The accent as a fill — the send button, the unread badge, a chosen chip: the theme's one accent, flat. */
@Composable
fun accentBrush(): Brush = SolidColor(MaterialTheme.colorScheme.primary)

/** Ink for anything drawn on [accentBrush]. */
@Composable
fun onAccent(): Color = MaterialTheme.colorScheme.onPrimary

/** Dark or light, as the person chose (or as the phone is). */
@Composable
fun isDark(look: Look): Boolean = when (look.mode) { 1 -> true; 2 -> false; else -> isSystemInDarkTheme() }

@Composable
fun EuTheme(look: Look, content: @Composable () -> Unit) {
    val dark = isDark(look)
    // the grounds follow the day and the seasons (eu-look EuTide, this app's own switch); the accent never does
    val scheme = withAccent(com.eumeter.look.EuTide.follow(if (dark) EuDark else EuLight, dark), parseColor(look.accent))
    // the family's type scale (eumeter's), in the person's text size
    val base = EuFamilyTheme.typography
    fun TextStyle.scaled() = copy(fontSize = fontSize * look.textScale, lineHeight = lineHeight * look.textScale)
    val type = if (look.textScale == 1f) base else Typography(
        displayLarge = base.displayLarge.scaled(), displayMedium = base.displayMedium.scaled(), displaySmall = base.displaySmall.scaled(),
        headlineLarge = base.headlineLarge.scaled(), headlineMedium = base.headlineMedium.scaled(), headlineSmall = base.headlineSmall.scaled(),
        titleLarge = base.titleLarge.scaled(), titleMedium = base.titleMedium.scaled(), titleSmall = base.titleSmall.scaled(),
        bodyLarge = base.bodyLarge.scaled(), bodyMedium = base.bodyMedium.scaled(), bodySmall = base.bodySmall.scaled(),
        labelLarge = base.labelLarge.scaled(), labelMedium = base.labelMedium.scaled(), labelSmall = base.labelSmall.scaled(),
    )
    CompositionLocalProvider(LocalLook provides look) { MaterialTheme(colorScheme = scheme, typography = type, shapes = EuFamilyTheme.shapes, content = content) }
}

/** One conversation in its own colour (as a room is in eumeter): the same scheme, re-accented, for everything inside. */
@Composable
fun Tinted(hex: String?, content: @Composable () -> Unit) {
    val c = parseColor(hex)
    if (c == null) content()
    else CompositionLocalProvider(LocalLook provides LocalLook.current.copy(accent = hex)) {
        MaterialTheme(colorScheme = withAccent(MaterialTheme.colorScheme, c), typography = MaterialTheme.typography, shapes = MaterialTheme.shapes, content = content)
    }
}

/** The colours offered wherever a colour is chosen: the family's amber (null, the default) first, then round the wheel, warm to cool. */
// Calm, earthy tones that sit with the warm ground. The logo's orange is the mark's alone and red is for deleting, so
// neither is offered; a colour chosen earlier that is no longer listed stays as it was.
val Swatches = listOf(null, "#C9A227", "#B8894A", "#B5694D", "#B0627A", "#9A78B8", "#7C82C9", "#5F93BF", "#4E9C97", "#7FA868", "#A39A8E")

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
