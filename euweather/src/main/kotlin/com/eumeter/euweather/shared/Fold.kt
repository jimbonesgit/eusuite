package com.eumeter.euweather

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.eumeter.euweather.core.Glyph
import com.eumeter.euweather.core.GlyphIcon

/**
 * A FOLD — euweather's one way of going deeper (Jim, 2026-11-13: "a lot
 * hidden in collapsed options and boxes, not navigating endless menus but
 * always able to go a level deeper or not as you want the resolution").
 *
 * Closed, it is a line: what the thing is ([title]) and the figure that
 * matters most about it ([summary]) — so a column of closed folds already
 * reads as the answer. Opened, it shows the next level in place; that level
 * may hold folds of its own ([boxed] = false for those: a plain row, no
 * second box inside the first). Nothing is on another screen that could be
 * a level down on this one.
 *
 * [key] names it for remembering open/closed across rotation and leaving
 * and returning; it defaults to the title, so give one where titles change.
 */
/** The title of the fold a settings search landed on (MoreScreen); that fold opens itself. */
val LocalFoldReveal = androidx.compose.runtime.compositionLocalOf<String?> { null }

@Composable
fun Fold(
    title: String,
    summary: String = "",
    initiallyOpen: Boolean = false,
    key: String = title,
    boxed: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    var open by rememberSaveable(key) { mutableStateOf(initiallyOpen) }
    // a settings search that landed on this fold opens it (MoreScreen provides the title it landed on)
    val reveal = LocalFoldReveal.current
    androidx.compose.runtime.LaunchedEffect(reveal) { if (reveal != null && reveal == title) open = true }
    val box = if (boxed) Modifier.padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.32f)) else Modifier
    Column(Modifier.fillMaxWidth().then(box)) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.heightIn(min = if (boxed) 56.dp else 44.dp)
                .padding(horizontal = if (boxed) 14.dp else 8.dp, vertical = 8.dp)
                .semantics { contentDescription = "$title. $summary. ${if (open) "Open" else "Closed"}" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = if (boxed) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelLarge, color = if (boxed) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary)
                if (summary.isNotBlank()) Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // The family's fold arrow: down while closed, up while open.
            GlyphIcon(if (open) Glyph.UP else Glyph.DOWN, MaterialTheme.colorScheme.onSurfaceVariant, Modifier.padding(start = 8.dp).size(24.dp))
        }
        AnimatedVisibility(open) {
            Column(Modifier.fillMaxWidth().padding(start = if (boxed) 6.dp else 0.dp, end = if (boxed) 6.dp else 0.dp, bottom = 10.dp), content = content)
        }
    }
}
