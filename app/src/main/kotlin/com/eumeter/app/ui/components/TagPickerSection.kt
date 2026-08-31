package com.eumeter.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp

/**
 * Chip-based tag picker section.
 *
 * Shows currently selected tags as filled FilterChips (tap × to remove) and
 * available but unselected tags as outlined FilterChips (tap to add).
 * Tags are managed in the dedicated Manage Tags screen.
 *
 * A GROWN VOCABULARY COLLAPSES. This section sits inside capture sheets and
 * edit dialogs, and a FlowRow of every tag ever made is what pushed their
 * Save buttons off the bottom of the screen. Past [COLLAPSE_AT] unselected
 * tags it shows the first few plus a "+ n more" chip; expanding brings the
 * rest and a small search field, because past the point where tags need
 * collapsing they also need finding. Selected tags are ALWAYS all shown —
 * what is on the entry must never be hidden from the person saving it.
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
    /** Persist a newly typed tag to the managed tag list (optional — the tag
     *  is applied to this entity either way). */
    onCreateTag   : ((String) -> Unit)? = null,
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

    // Selected first is what makes collapsing safe: the tags already on the
    // entry can never be the ones hidden behind "+ n more".
    val selectedTags   = allTags.filter { it in selected }
    val unselectedTags = allTags.filter { it !in selected }

    var expanded by remember { mutableStateOf(false) }
    var query    by remember { mutableStateOf("") }
    val overflow = unselectedTags.size - COLLAPSE_AT
    val shownUnselected = when {
        expanded -> {
            val q = query.trim()
            if (q.isEmpty()) unselectedTags
            else unselectedTags.filter { it.contains(q, ignoreCase = true) }
        }
        overflow > 0 -> unselectedTags.take(COLLAPSE_AT)
        else -> unselectedTags
    }

    // Never invisible: with no tags yet, the "+ tag" chip IS the section —
    // tags must be addable right where a capture happens, first time included.
    var adding  by remember { mutableStateOf(false) }
    var newText by remember { mutableStateOf("") }
    // The in-progress token is committed to the selection ON EVERY KEYSTROKE,
    // so a parent Save mid-typing keeps the tag — hitting enter is optional.
    var pendingApplied by remember { mutableStateOf<String?>(null) }

    fun applyPartial(raw: String) {
        val token = raw.trim().replace(' ', '-')
        val base  = selected - setOfNotNull(pendingApplied)
        val next  = if (token.isEmpty()) base else base + token
        pendingApplied = token.ifEmpty { null }
        onTagsChanged(next.joinToString(" ").ifEmpty { null })
    }

    /** Commit the typed tag; [close] decides whether the adder stays open
     *  for the next one. */
    fun commitPartial(close: Boolean) {
        pendingApplied?.let { onCreateTag?.invoke(it) }
        pendingApplied = null
        newText = ""
        if (close) adding = false
    }

    Column(modifier) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
        ) {
            (selectedTags + shownUnselected).forEach { tag ->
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
            if (!expanded && overflow > 0) {
                FilterChip(
                    selected = false,
                    onClick  = { expanded = true },
                    label    = { Text("+ $overflow more", style = MaterialTheme.typography.labelMedium) },
                )
            }
            if (expanded) {
                FilterChip(
                    selected = false,
                    onClick  = { expanded = false; query = "" },
                    label    = { Text("less", style = MaterialTheme.typography.labelMedium) },
                )
            }
            if (!adding) {
                FilterChip(
                    selected = false,
                    onClick  = { adding = true },
                    label    = { Text("+ tag", style = MaterialTheme.typography.labelMedium) },
                )
            }
        }
        if (expanded) {
            // Finding, not browsing: past the size where the list needed
            // collapsing, scanning chips is slower than typing three letters.
            androidx.compose.material3.OutlinedTextField(
                value         = query,
                onValueChange = { query = it },
                placeholder   = { Text("search tags", style = MaterialTheme.typography.labelMedium) },
                singleLine    = true,
                textStyle     = MaterialTheme.typography.bodyMedium,
                modifier      = Modifier.fillMaxWidth().padding(top = 4.dp),
            )
        }
        if (adding) {
            androidx.compose.material3.OutlinedTextField(
                value         = newText,
                onValueChange = { newText = it; applyPartial(it) },
                placeholder   = { Text("new tag", style = MaterialTheme.typography.labelMedium) },
                singleLine    = true,
                textStyle     = MaterialTheme.typography.bodyMedium,
                // THE TICK KEEPS THE ADDER OPEN (Jim): confirming one tag
                // is usually the moment you think of the next, and closing
                // the field made adding three tags cost three trips through
                // "+ tag". Enter still confirms-and-closes for the one-tag
                // case, so neither habit is punished.
                trailingIcon  = {
                    if (newText.isNotBlank()) {
                        IconButton(onClick = { commitPartial(close = false) }) {
                            Icon(
                                imageVector        = Icons.Outlined.Check,
                                contentDescription = "Add tag, keep adding",
                            )
                        }
                    }
                },
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                ),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                    onDone = { commitPartial(close = true) },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .onFocusChanged { st ->
                        if (!st.isFocused && adding && pendingApplied != null) {
                            commitPartial(close = true)
                        }
                    },
            )
        }
    }
}

/** Unselected tags beyond this collapse behind "+ n more". */
private const val COLLAPSE_AT = 12
