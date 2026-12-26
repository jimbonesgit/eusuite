package com.eumeter.look.desk

import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuShapes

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

/** A list's bar at its edge in the family's style; [adapter] from `rememberScrollbarAdapter` of the list's own state. */
@Composable
fun EuScrollbar(adapter: androidx.compose.foundation.v2.ScrollbarAdapter, modifier: Modifier = Modifier) = VerticalScrollbar(adapter, modifier, style = euScrollbarStyle())
