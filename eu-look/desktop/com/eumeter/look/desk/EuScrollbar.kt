package com.eumeter.look.desk

import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuShapes
import kotlin.math.roundToInt

/**
 * THE FAMILY'S SCROLLBAR, for a mouse (eureferences' second walk, 2026-12-24: the toolkit's own thumb is drawn for a
 * light ground, and on the family's dark one it was (17,16,14) on (20,19,17), there and not to be seen). One style for
 * every family window: the thumb is the tone half way between the text and its ground, stronger while the pointer is
 * on it, so it is seen on the dark grounds, the light ones and a white page alike and follows the tide with them; the
 * accent is never spent on it. A list of thousands is found again by where its thumb stands.
 */
@Composable
fun euScrollbarStyle(): ScrollbarStyle {
    // (half way between the text and its ground, so it is seen over the family's dark grounds and over a white page alike)
    val tone = androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.onSurface, MaterialTheme.colorScheme.surface, 0.5f)
    return remember(tone) { ScrollbarStyle(minimalHeight = 28.dp, thickness = 8.dp, shape = EuShapes.Badge, hoverDurationMillis = 250, unhoverColor = tone.copy(alpha = 0.60f), hoverColor = tone.copy(alpha = 0.95f)) }
}

/**
 * A list's bar at its edge in the family's style; [adapter] from `rememberScrollbarAdapter` of the list's own state.
 *
 * There from the list's first picture on: the toolkit's bar learns its own height by being laid out and shows its thumb only
 * in the picture after, so a tab come back to had no thumb for one picture. In that one picture the same thumb is drawn here.
 */
@Composable
fun EuScrollbar(adapter: androidx.compose.foundation.v2.ScrollbarAdapter, modifier: Modifier = Modifier) {
    val style = euScrollbarStyle()
    var laid by remember(adapter) { mutableStateOf(false) }
    val first = if (laid) Modifier else Modifier.onSizeChanged { laid = true }.drawBehind {
        val content = adapter.contentSize
        val thumb = (size.height * (adapter.viewportSize / content).coerceAtMost(1.0)).coerceAtLeast(style.minimalHeight.toPx().toDouble())
        if (content <= 0.0 || thumb >= size.height) return@drawBehind
        val most = (content - adapter.viewportSize).coerceAtLeast(1.0)
        val top = (size.height - thumb) * (adapter.scrollOffset / most)
        val outline = style.shape.createOutline(Size(size.width, thumb.roundToInt().toFloat()), layoutDirection, this)
        translate(top = top.roundToInt().toFloat()) { drawOutline(outline, style.unhoverColor) }
    }
    VerticalScrollbar(adapter, modifier.then(first), style = style)
}
