package com.eumeter.app.ui.components

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Chip-based tag picker section.
 *
 * Shows currently selected tags as filled FilterChips (tap × to remove) and
 * available but unselected tags as outlined FilterChips (tap to add).
 * Tags are managed in the dedicated Manage Tags screen.
 *
 * @param currentTags   Space-separated tag string currently stored on the entity.
 * @param availableTags All tag names from the managed tag_list table.
 * @param onTagsChanged Called with the new space-separated tag string (or null
 *                      if empty) whenever the selection changes.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagPickerSection(
    currentTags   : String?,
    availableTags : List<String>,
    onTagsChanged : (String?) -> Unit,
    modifier      : Modifier = Modifier,
) {
    val selected = remember(currentTags) {
        currentTags?.split(" ")?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet()
            ?: emptySet()
    }

    fun toggle(tag: String) {
        val next = if (tag in selected) selected - tag else selected + tag
        onTagsChanged(next.joinToString(" ").ifEmpty { null })
    }

    // Merge: show all available + any selected that aren't in the list yet
    val allTags = (availableTags + selected).distinct().sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it })

    FlowRow(modifier = modifier, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
        allTags.forEach { tag ->
            val isSelected = tag in selected
            FilterChip(
                selected  = isSelected,
                onClick   = { toggle(tag) },
                label     = { Text(tag, style = MaterialTheme.typography.labelMedium) },
                trailingIcon = if (isSelected) {
                    {
                        Icon(
                            imageVector        = Icons.Outlined.Close,
                            contentDescription = "Remove $tag",
                            modifier           = Modifier.padding(end = 2.dp),
                        )
                    }
                } else null,
            )
        }
    }
}
