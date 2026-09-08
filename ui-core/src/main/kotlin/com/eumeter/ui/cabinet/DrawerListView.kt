package com.eumeter.ui.cabinet

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** One row of the classic view (FILING_CABINET_SPEC.md §8). */
data class DrawerListItem(
    val key: String,
    val kind: Kind,
    val name: String,
    val detail: String = "",
) {
    enum class Kind { CABINET, DRAWER, NOTE, PANEL, FILE }
}

/**
 * The CLASSIC view of a drawer surface: the same items as the grid — doors,
 * notes, other panels, then the folder's own files — as a sorted list.
 * Shared by both platforms; the host builds the items and handles taps.
 */
@Composable
fun DrawerListView(
    items: List<DrawerListItem>,
    onOpen: (DrawerListItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val order = listOf(
        DrawerListItem.Kind.CABINET, DrawerListItem.Kind.DRAWER, DrawerListItem.Kind.NOTE,
        DrawerListItem.Kind.PANEL, DrawerListItem.Kind.FILE,
    )
    val sorted = items.sortedWith(compareBy({ order.indexOf(it.kind) }, { it.name.lowercase() }))
    Column(modifier.fillMaxWidth()) {
        if (sorted.isEmpty()) {
            Text(
                "Nothing here yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(12.dp),
            )
        }
        sorted.forEach { item ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpen(item) }
                    .padding(horizontal = 8.dp, vertical = 10.dp),
            ) {
                Text(
                    text = when (item.kind) {
                        DrawerListItem.Kind.CABINET -> "▣"
                        DrawerListItem.Kind.DRAWER -> "▭"
                        DrawerListItem.Kind.NOTE -> "≡"
                        DrawerListItem.Kind.PANEL -> "◫"
                        DrawerListItem.Kind.FILE -> "◌"
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (item.detail.isNotBlank()) {
                        Text(
                            item.detail, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        }
    }
}
