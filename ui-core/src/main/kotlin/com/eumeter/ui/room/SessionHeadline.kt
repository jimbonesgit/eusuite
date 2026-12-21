package com.eumeter.ui.room

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * The line under a room's name while a session runs (its words are [SessionsAcross.headline]), with an eye at its
 * end: open while the running time is shown, crossed out while it is hidden. A tap anywhere on the line flips it.
 * The tap alone was there before and nobody could know (Jim, 2026-12-20: "want an eye icon there to make clear to
 * naive users otherwise its hidden"). Drawn once, for the phone's banner and the computer's header.
 */
@Composable
fun SessionHeadline(text: String, timeShown: Boolean, onFlip: () -> Unit, style: TextStyle, modifier: Modifier = Modifier, clock: String? = null) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val does = if (timeShown) "Hide the time" else "Show the time"
    Row(modifier.clickable(onClickLabel = does) { onFlip() }.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        // THE TIME FIRST, NEVER CUT (Jim, 2026-12-21: "session time is hidden by the d*** icon now ... just three
        // dots"): beside the banner's buttons the line was cut from its end, and the time went first. Only the words
        // after it may shorten; the eye keeps its place.
        if (clock != null) Text(
            clock, style = style.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1, softWrap = false, modifier = Modifier.padding(end = 6.dp),
        )
        Text(text, Modifier.weight(1f, fill = false), style = style, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(
            if (timeShown) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
            contentDescription = does, tint = muted, modifier = Modifier.padding(start = 6.dp, end = 4.dp).size(16.dp),
        )
    }
}
