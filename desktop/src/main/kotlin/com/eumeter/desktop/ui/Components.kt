package com.eumeter.desktop.ui

import com.eumeter.look.EuLabel
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.dp
import com.eumeter.ui.model.containsTag
import com.eumeter.ui.model.formatTags
import com.eumeter.ui.model.parseTags
import com.eumeter.ui.model.tagToken

/** Hand cursor on hover — clickables should look clickable on a desktop. */
fun Modifier.handCursor(): Modifier = pointerHoverIcon(PointerIcon.Hand)

/**
 * Commit shortcut from inside a text field: Ctrl+Enter (composers) or
 * Ctrl+S ([saveStyle], documents). Fires only when [enabled].
 */
fun Modifier.onCommitKey(
    enabled: Boolean = true,
    saveStyle: Boolean = false,
    action: () -> Unit,
): Modifier = onPreviewKeyEvent { e ->
    val wanted = if (saveStyle) Key.S else Key.Enter
    if (e.type == KeyEventType.KeyDown && e.isCtrlPressed && e.key == wanted && enabled) {
        action()
        true
    } else {
        false
    }
}

/**
 * Enter commits, for SINGLE-LINE fields where Enter has no other job —
 * the desktop's ImeAction.Done, which is what the phone puts on the same
 * fields. (Multi-line composers use [onCommitKey]'s Ctrl+Enter instead,
 * because there Enter has to mean "new line".)
 */
fun Modifier.onEnterKey(action: () -> Unit): Modifier = onPreviewKeyEvent { e ->
    if (e.type == KeyEventType.KeyDown && e.key == Key.Enter) {
        action()
        true
    } else {
        false
    }
}

/**
 * A pop-up confined to THIS TAB's content area, never the window.
 *
 * AlertDialog on desktop scrims the whole window — tab strip included — so
 * opening a compound folder or a text entry locked the user out of the very
 * tabs they wanted to flick between while it stood open (Jim). This draws
 * the same card INSIDE the screen's own Box: the strip above stays live,
 * other tabs are one click away, and state hoisted into rememberSaveable
 * survives the trip away and back with the pop-up still standing.
 *
 * Clicking the scrim or pressing Escape dismisses, exactly as a dialog's
 * would — the caller registers Escape via LocalDismissHandler.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun androidx.compose.foundation.layout.BoxScope.TabOverlay(
    title: String,
    onDismiss: () -> Unit,
    buttons: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val noIndication = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(
        Modifier
            .matchParentSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f))
            .clickable(
                interactionSource = noIndication,
                indication = null,
                onClick = onDismiss,
            ),
    )
    androidx.compose.material3.Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        modifier = Modifier
            .align(Alignment.Center)
            .padding(24.dp)
            .widthIn(min = 300.dp, max = 560.dp),
    ) {
        Column(Modifier.padding(24.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(16.dp))
            content()
            Spacer(Modifier.height(20.dp))
            Row(
                modifier = Modifier.align(Alignment.End),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) { buttons() }
        }
    }
}

/** LazyColumn with a visible desktop scrollbar. */
@Composable
fun ScrollableList(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) {
    Box(modifier) {
        LazyColumn(Modifier.fillMaxSize().padding(end = 12.dp), state = state, content = content)
        VerticalScrollbar(
            rememberScrollbarAdapter(state),
            Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
        )
    }
}

/**
 * Edit dialog for a capture's text/note and tags. [textLabel] is null when
 * the row kind has no editable text (hues). Saving with a blank text keeps
 * the field null rather than writing "".
 */
@Composable
fun EditCaptureDialog(
    title: String,
    textLabel: String?,
    initialText: String,
    initialTags: String,
    /** Tags already in the record, offered as chips. */
    knownTags: List<String> = emptyList(),
    /** Persists a newly typed tag to the tag list, as the phone does. */
    onCreateTag: ((String) -> Unit)? = null,
    /**
     * THE VALUE, for rows that have one — a metric entry's number or text.
     * Null when the row kind has no value to edit (a note, a hue), which is
     * why the field is absent rather than empty in those cases.
     */
    valueLabel: String? = null,
    initialValue: String = "",
    /** A text value that is prose (a string metric, a note version): a tall field, not one line. */
    valueMultiline: Boolean = false,
    /**
     * A BOOLEAN entry's value — the phone's "yes → set to no" flip, which
     * saves at once together with the pending time. Null = not a boolean.
     */
    boolValue: Boolean? = null,
    onFlipBool: ((newValue: Boolean, timestamp: Long?) -> Unit)? = null,
    /**
     * WHEN IT WAS RECORDED, and the offset it was recorded at. The phone has
     * had a wheel for this since the log gained editing; the desktop could
     * change a note's words but never the moment it belonged to, which is
     * the correction people actually need after logging something late.
     *
     * Null timestamp = this row kind does not expose its time.
     */
    initialTimestamp: Long? = null,
    tzOffsetMin: Int? = null,
    /**
     * Locked rows ask first, exactly as on the phone: a capture past its
     * grace window is a considered record, and editing one should be a
     * decision rather than a slip.
     */
    locked: Boolean = false,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onSave: (text: String, tags: String, value: String, timestamp: Long?) -> Unit,
) {
    // The lock gate stands in FRONT of the editor — the phone returns early
    // here too, so the fields are never even built until it is answered.
    var lockConfirmed by remember { mutableStateOf(!locked) }
    if (!lockConfirmed) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Locked entry") },
            text = {
                Text(
                    "This entry is edit-locked. Edit it anyway? " +
                        "The change is recorded like any other edit.",
                )
            },
            confirmButton = {
                TextButton(onClick = { lockConfirmed = true }) { EuLabel("Edit anyway") }
            },
            dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
        )
        return
    }

    var text by remember { mutableStateOf(initialText) }
    var tags by remember { mutableStateOf(initialTags) }
    var value by remember { mutableStateOf(initialValue) }
    var pendingTimestamp by remember { mutableStateOf(initialTimestamp) }
    // Delete asks first (the phone's "Discard this observation?"): an ordinary destructive ask, §7.
    var askDelete by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    com.eumeter.look.EuFieldBox(
        onDismissRequest = onDismiss,
        title = title,
        content = { _ ->
            // Scrolls: with a value, a note, tags and a six-column time wheel
            // this is taller than a short window can show, and a dialog that
            // clips its Save button is worse than one that scrolls.
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(scroll)) {
                if (valueLabel != null) {
                    com.eumeter.look.EuOutlinedTextField(
                        value = value,
                        onValueChange = { value = it },
                        label = { Text(valueLabel) },
                        singleLine = !valueMultiline,
                        modifier = if (valueMultiline) Modifier.fillMaxWidth().height(160.dp)
                        else Modifier.fillMaxWidth().onEnterKey { onSave(text, tags, value, pendingTimestamp) },
                    )
                    Spacer(Modifier.height(8.dp))
                }
                if (boolValue != null && onFlipBool != null) {
                    // The phone's flip, verbatim: everything visible saves
                    // together, the pending time included.
                    TextButton(
                        onClick = { onFlipBool(!boolValue, pendingTimestamp) },
                        modifier = Modifier.handCursor(),
                    ) { EuLabel(if (boolValue) "yes \u2192 set to no" else "no \u2192 set to yes") }
                    Spacer(Modifier.height(4.dp))
                }
                if (textLabel != null) {
                    com.eumeter.look.EuOutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        label = { Text(textLabel) },
                        modifier = Modifier.fillMaxWidth().height(160.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                }
                TagField(
                    value = tags,
                    onValueChange = { tags = it },
                    known = knownTags,
                    onCreateTag = onCreateTag,
                )
                pendingTimestamp?.let { ts ->
                    Spacer(Modifier.height(8.dp))
                    // The SHARED wheel — the phone's own component, compiled
                    // here too, so a time edited on either device moves the
                    // same way and carries the same way.
                    com.eumeter.ui.time.EntryTimeField(
                        timestamp = ts,
                        tzOffsetMin = tzOffsetMin,
                        onApply = { pendingTimestamp = it },
                        original = initialTimestamp,
                        resetKey = initialTimestamp,
                    )
                    if (ts != initialTimestamp) {
                        Text(
                            "Time will change when you save.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(text, tags, value, pendingTimestamp) }) { EuLabel("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { EuLabel("Cancel") }
            TextButton(onClick = { askDelete = true }) {
                Text("Delete", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
        },
    )
    if (askDelete) ConfirmDialog(
        title = "Delete this entry?",
        body = "What was recorded (its value, text and tags) is removed from the record. Changes typed here are not saved.",
        confirmLabel = "Delete",
        dismissLabel = "Keep",
        destructive = true,
        onDismiss = { askDelete = false },
        onConfirm = { askDelete = false; onDelete() },
    )
}

@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    /** A weighty commit (docs/FAMILY_UI.md §10, question 2): the confirm is filled, not in `error`. */
    weighty: Boolean = false,
    /**
     * Data is lost (§10, question 1): the confirm word is in `error`. Red is
     * spent on nothing else, so an ordinary question ("Submit") leaves this
     * false and gets a plain confirm. Wins over [weighty].
     */
    destructive: Boolean = false,
    /** The safe way out: "Cancel", or "Keep" where the ask is about losing something. */
    dismissLabel: String = "Cancel",
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            if (weighty && !destructive) Button(onClick = onConfirm) { EuLabel(confirmLabel) }
            else TextButton(onClick = onConfirm) {
                EuLabel(confirmLabel, color = if (destructive) MaterialTheme.colorScheme.error else androidx.compose.ui.graphics.Color.Unspecified)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel(dismissLabel) } },
    )
}

@Composable
fun EmptyHint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(24.dp),
    )
}

/**
 * The tag picker — the phone's TagPickerSection, on the desktop.
 *
 * A LITERAL port of app/ui/components/TagPickerSection.kt. Every rule is
 * the phone's: which chips show, what "+ tag" does, that the in-progress
 * token is applied on every keystroke, when onCreateTag fires. Parameter
 * names differ only because this file's existing callers use value/
 * onValueChange; the behaviour behind them is the same function.
 *
 * If the phone's picker changes, change it here to match. Do not improve it
 * here — a tag surface that behaves differently per device is the bug.
 *
 * @param onCreateTag Persist a newly typed tag to the managed tag list
 *        (optional — the tag is applied to this entity either way).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagField(
    value: String,
    onValueChange: (String) -> Unit,
    known: List<String>,
    onCreateTag: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
    /** FOLDED AT FIRST (the phone's startFolded, and what this surface has
     *  always done): only the tags already on the entity and "+ tag" show;
     *  the vocabulary unfolds when "+ tag" is clicked, with the adder. */
    startFolded: Boolean = true,
) {
    val selected = remember(value) { parseTags(value).toSet() }

    fun toggle(tag: String) {
        val next = if (tag in selected) selected - tag else selected + tag
        onValueChange(formatTags(next).orEmpty())
    }

    // Merge: show all available + any selected that aren't in the list yet
    val allTags = (known + selected).distinct().sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it })

    // Selected first is what makes collapsing safe: the tags already on the
    // entry can never be the ones hidden behind "+ n more".
    val unselectedTags = allTags.filter { it !in selected }

    var expanded by remember { mutableStateOf(false) }
    var query    by remember { mutableStateOf("") }
    var browsing by remember { mutableStateOf(!startFolded) }
    val overflow = unselectedTags.size - TAG_COLLAPSE_AT
    val shownUnselected = when {
        !browsing -> emptyList()
        expanded -> {
            val q = query.trim()
            if (q.isEmpty()) unselectedTags
            else unselectedTags.filter { it.contains(q, ignoreCase = true) }
        }
        overflow > 0 -> unselectedTags.take(TAG_COLLAPSE_AT)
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
    // Typing starts the moment the adder opens — no second click on the field.
    val adderFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(adding) { if (adding) runCatching { adderFocus.requestFocus() } }

    fun applyPartial(raw: String) {
        val token = tagToken(raw)
        val base  = selected - setOfNotNull(pendingApplied)
        val next  = if (token.isEmpty()) base else base + token
        pendingApplied = token.ifEmpty { null }
        onValueChange(formatTags(next).orEmpty())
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
            horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                    modifier = Modifier.handCursor(),
                )
            }
            if (browsing && !expanded && overflow > 0) {
                FilterChip(
                    selected = false,
                    onClick  = { expanded = true },
                    label    = { Text("+ $overflow more", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.handCursor(),
                )
            }
            if (expanded) {
                FilterChip(
                    selected = false,
                    onClick  = { expanded = false; query = "" },
                    label    = { Text("less", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.handCursor(),
                )
            }
            if (!adding) {
                FilterChip(
                    selected = false,
                    onClick  = { browsing = true; adding = true },
                    label    = { Text("+ tag", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.handCursor(),
                )
            }
        }
        // THE ADDER, RIGHT UNDER THE CHIPS (Jim, 2026-10-25: "new tag
        // should just go right below the existing, not above"): the tag
        // being typed shows as the last chip above it, and the field is
        // focused as it opens. Still above the tag search, which comes
        // second — finding an old tag is the rarer act.
        if (adding) {
            com.eumeter.look.EuOutlinedTextField(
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
                        IconButton(onClick = { commitPartial(close = false) }, modifier = Modifier.handCursor()) {
                            Icon(
                                imageVector        = Icons.Outlined.Check,
                                contentDescription = "Add tag, keep adding",
                            )
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .focusRequester(adderFocus)
                    .onFocusChanged { st ->
                        if (!st.isFocused && adding && pendingApplied != null) {
                            commitPartial(close = true)
                        }
                    }
                    // Enter confirms-and-closes, as ImeAction.Done does on the phone.
                    .onEnterKey { commitPartial(close = true) },
            )
        }
        if (expanded) {
            // Finding, not browsing: past the size where the list needed
            // collapsing, scanning chips is slower than typing three letters.
            com.eumeter.look.EuOutlinedTextField(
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

/** Unselected tags beyond this collapse behind "+ n more" (the phone's COLLAPSE_AT). */
private const val TAG_COLLAPSE_AT = 12
