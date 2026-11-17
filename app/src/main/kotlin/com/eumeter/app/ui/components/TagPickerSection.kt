package com.eumeter.app.ui.components

import androidx.compose.ui.text.style.TextOverflow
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
import androidx.compose.ui.focus.focusRequester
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
    /** FOLDED AT FIRST (Jim, 2026-11-06, editing an entry: "tags should be
     *  closed at first with just a +tag option, so it's tidier"): only the
     *  tags already on the entry and "+ tag" show; the vocabulary unfolds
     *  when "+ tag" is tapped, with the adder. */
    startFolded   : Boolean = false,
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
    val unselectedTags = allTags.filter { it !in selected }

    var expanded by remember { mutableStateOf(false) }
    var query    by remember { mutableStateOf("") }
    var browsing by remember { mutableStateOf(!startFolded) }
    val overflow = unselectedTags.size - COLLAPSE_AT
    val shownUnselected = when {
        !browsing -> emptyList()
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
    // THE ONE BEING TYPED SITS LAST (Jim, 2026-10-25: "adding to the end
    // of the list until entered"). Sorted among the others it jumped about
    // with every letter; at the end it stays put until it is confirmed and
    // takes its alphabetical place like the rest.
    val selectedTags = allTags.filter { it in selected && it != pendingApplied } + listOfNotNull(pendingApplied)
    // Typing starts the moment the adder opens — no second tap on the field.
    val adderFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(adding) { if (adding) runCatching { adderFocus.requestFocus() } }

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

    // A TAG TYPED IS A TAG KEPT. The in-progress token already rides the
    // entry on every keystroke; it reached the managed list only on the
    // tick or Enter, so a tag typed and then saved from the note (or the
    // picker folded away) was on the note and nowhere else (Jim,
    // 2026-10-18). Closing the picker commits it like the tick does.
    val latestPending by androidx.compose.runtime.rememberUpdatedState(pendingApplied)
    val latestCreate  by androidx.compose.runtime.rememberUpdatedState(onCreateTag)
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { latestPending?.let { latestCreate?.invoke(it) } }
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
                    label     = { Text(tag, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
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
            if (browsing && !expanded && overflow > 0) {
                FilterChip(
                    selected = false,
                    onClick  = { expanded = true },
                    label    = { Text("+ $overflow more", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                )
            }
            if (expanded) {
                FilterChip(
                    selected = false,
                    onClick  = { expanded = false; query = "" },
                    label    = { Text("less", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                )
            }
            if (!adding) {
                FilterChip(
                    selected = false,
                    onClick  = { browsing = true; adding = true },
                    label    = { Text("+ tag", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
        // THE ADDER, RIGHT UNDER THE CHIPS (Jim, 2026-10-25: "new tag
        // should just go right below the existing, not above"): the tag
        // being typed shows as the last chip above it, and the field is
        // focused as it opens. Still above the tag search, which comes
        // second — finding an old tag is the rarer act.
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
                    .focusRequester(adderFocus)
                    .onFocusChanged { st ->
                        if (!st.isFocused && adding && pendingApplied != null) {
                            commitPartial(close = true)
                        }
                    },
            )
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
    }
}

/** Unselected tags beyond this collapse behind "+ n more". */
private const val COLLAPSE_AT = 12
