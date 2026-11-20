package com.eumeter.look

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * A FOLDED GROUP'S HEADER: its title, the count and the open/closed arrow;
 * a tap opens or closes it in place. The one look for every fold in the
 * family — ui-core FoldedGroups' own, and the inline sections of eufiles' record
 * navigator (RecordScreen) — so a fold looks the same wherever it is.
 * [folding] false draws the title only (a group too small to fold).
 */
@Composable
fun EuFoldHeader(title: String, count: Int, isOpen: Boolean, folding: Boolean = true, depth: Int = 0, modifier: Modifier = Modifier, onToggle: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth()
            .then(if (folding) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onToggle) else Modifier)
            .padding(start = (depth * 14).dp, top = 6.dp, bottom = 2.dp),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.labelMedium,
            color = if (isOpen && folding) MaterialTheme.colorScheme.onSurface else muted,
            modifier = Modifier.weight(1f),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (folding) {
            Text("$count", style = MaterialTheme.typography.labelSmall, color = muted, maxLines = 1, softWrap = false)
            Icon(
                if (isOpen) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                contentDescription = if (isOpen) "Collapse" else "Expand", tint = muted,
                modifier = Modifier.padding(start = 4.dp).size(16.dp),
            )
        }
    }
}

