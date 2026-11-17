package com.eumeter.euweather

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eumeter.euweather.core.Glyph
import com.eumeter.euweather.core.GlyphIcon

/** An icon that is a button, at the family's sizes (a 48 dp touch target, a 24 dp icon), and what it does said for a screen reader. */
@Composable
fun IconBtn(glyph: Glyph, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, enabled: Boolean = true, size: Dp = 48.dp) {
    Box(
        modifier.size(size).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { GlyphIcon(glyph, if (enabled) tint else tint.copy(alpha = 0.35f), Modifier.size(24.dp)) }
}

/**
 * A small PILL that is a button: an optional glyph and a word, in the accent
 * — one line always (a label that cannot fit is cut with an ellipsis, never
 * broken mid-word).
 */
@Composable
fun Pill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, glyph: Glyph? = null, filled: Boolean = false) {
    val accent = MaterialTheme.colorScheme.primary
    Row(
        modifier.heightIn(min = 32.dp).clip(RoundedCornerShape(16.dp))
            .then(if (filled) Modifier.background(accent.copy(alpha = 0.18f)) else Modifier.border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(16.dp)))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glyph != null) GlyphIcon(glyph, accent, Modifier.padding(end = 6.dp).size(15.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = accent, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
}
