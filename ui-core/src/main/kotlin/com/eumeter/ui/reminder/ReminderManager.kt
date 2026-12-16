package com.eumeter.ui.reminder

import com.eumeter.look.EuLabel
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DragIndicator
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.ui.time.toSpec
import com.eumeter.ui.util.ReminderEditItem
import com.eumeter.ui.util.reminderItemsProblem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * THE REMINDER MANAGER — what a tap on a reminder panel opens, on both
 * platforms. The panel is the door; this is the room: the whole SET of
 * reminders behind one panel, each its own thing — a one-off, a daily
 * time, an every-N-hours nudge — with its own arm switch, editable in
 * place, removable, and more added at the bottom. It mirrors the to-do
 * editor's shape (back · title · gear; rows; add at the foot) because a
 * reminder set IS a list you keep, not a form you fill once.
 *
 * Every change is committed the moment it is valid — like a tick in the
 * task editor, an edit here is a real moment, not a draft awaiting Save.
 * A row mid-edit with blank text is simply not committed yet: the
 * serialiser would drop it, and a reminder must never vanish because its
 * field happened to be empty when the screen closed.
 *
 * Arming goes through [onToggleArmed] separately from [onItemsChange]: the
 * arm flag is PATCHED into the stored config (re-serialising a spec
 * rewrote "every 3 weeks" as "21 days"), and both engines' auto-disarm
 * writes race a full rewrite otherwise.
 *
 * THE COPY NEVER OVERWRITES THE RECORD. What is edited here is a working
 * copy, and the record can move under it: the phone syncs a reminder in,
 * a one-off fires and stands down, the other door to the same set adds a
 * row. [onItemsChange] therefore hands the host BOTH what the copy started
 * from and what it is now, and the host carries the difference onto the
 * record as it stands at that instant ([rebaseReminderItems]) — it must
 * read the record fresh, never from the composition that built the
 * lambda. When the record moves, the copy is carried onto it the same
 * way, open row and half-typed text included.
 */
@Composable
fun ReminderManagerContent(
    title        : String,
    items        : List<ReminderEditItem>,
    onItemsChange: (base: List<ReminderEditItem>, next: List<ReminderEditItem>) -> Unit,
    onToggleArmed: (index: Int, armed: Boolean) -> Unit,
    /** The check: the [index]-th record row is DONE. The host records the
     *  completion and takes the row out of the set (configWithReminderDone),
     *  returning the completion row's uid — the handle Undo and the
     *  history's Restore hand back through [onRestore]. Null = nothing done.
     *  Done and deleted look the same on screen; they differ in what the
     *  record keeps, and in that done can be undone (Jim, 2026-10-01). */
    onDone       : (index: Int) -> String? = { null },
    onRestore    : (entryUid: String) -> Unit = {},
    onBack       : () -> Unit,
    onOpenSettings: () -> Unit,
    /** Past firings of this set, newest first — see [ReminderFiring]. */
    history      : List<ReminderFiring> = emptyList(),
    /** A tap on a history line opens a note on that past firing — it was
     *  cancelled, how it went. The host writes [text] (blank = no note)
     *  into the firing's own row, read FRESH at that instant: only the
     *  person's part of the row's note changes. Null = lines are not
     *  tappable. */
    onHistoryNote: ((entryUid: String, text: String) -> Unit)? = null,
    /** The phone has a back button; the desktop's tabs are the way out
     *  (Jim: "clunky, unneeded"). */
    showBack     : Boolean = true,
    /** IDENTITY of this set for the draft stash: a reminder half-typed
     *  when the manager is left (another tab, to double-check something)
     *  is still there on return, not discarded (Jim, 2026-09-23). */
    draftKey     : String? = null,
    modifier     : Modifier = Modifier,
) {
    // The working copy: follows the record whenever nothing is mid-edit —
    // seeded from the stash when this set was left mid-edit.
    val stashed = remember(draftKey) { draftKey?.let { reminderDraftStash.remove(it) } }
    var draft by remember { mutableStateOf(stashed?.draft ?: items) }
    var editing by remember { mutableStateOf<Int?>(stashed?.editing) }
    // WHAT THE COPY STARTED FROM: the record as this screen last saw it
    // (or last wrote it). A stash carries its own, so a copy put away
    // before the record moved is carried onto the record on return
    // rather than written over it.
    var base by remember { mutableStateOf(stashed?.base ?: items) }
    // JUST DONE: (completion row uid, words) — the quick way back, for a
    // few seconds, before the history's Restore is the way.
    var justDone by remember { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(justDone) { if (justDone != null) { delay(8_000L); justDone = null } }
    // IS THE OPEN ROW BEING BUILT NEW — started by "Add reminder", or by
    // Enter from the new row above it? Only then does Enter carry on to
    // the next one; in a reminder that already existed, Enter is Save.
    var fresh by remember { mutableStateOf(stashed?.fresh ?: false) }
    val latestItems by rememberUpdatedState(items)
    val latestOnItemsChange by rememberUpdatedState(onItemsChange)

    // THE NOTE ON A PAST FIRING. One history line at a time is open; its
    // field is this screen's own text from the moment it opens — the
    // record moving under it (a sync, "seen" landing) never replaces what
    // is being typed. Typing is written a moment after it stops, and at
    // once on Done, on opening another line and on leaving the screen.
    val latestOnHistoryNote by rememberUpdatedState(onHistoryNote)
    var noteOpen by remember { mutableStateOf<String?>(null) }
    var noteDraft by remember { mutableStateOf("") }
    var noteSaved by remember { mutableStateOf("") }
    fun flushNote() {
        val uid = noteOpen ?: return
        if (noteDraft != noteSaved) { noteSaved = noteDraft; latestOnHistoryNote?.invoke(uid, noteDraft) }
    }
    fun openNote(f: ReminderFiring?) {
        flushNote()
        noteOpen = f?.uid
        noteDraft = f?.note.orEmpty()
        noteSaved = noteDraft
    }
    LaunchedEffect(noteOpen, noteDraft) {
        if (noteOpen != null && noteDraft != noteSaved) { delay(400L); flushNote() }
    }
    DisposableEffect(Unit) { onDispose { flushNote() } }
    // The row whose text field should take focus once it is open — the
    // reminder Enter just created, or the last of a pasted list.
    var focusIndex by remember { mutableStateOf<Int?>(null) }

    // Minute-grain clock for the "next in 3h" lines.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) { now = System.currentTimeMillis(); delay(30_000L) }
    }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.US) }

    /** What the record holds of [rows]: every row with words. A blank row
     *  (the one Enter just opened) waits on screen and never blocks the
     *  rows above it from being saved. */
    fun saveable(rows: List<ReminderEditItem>) = rows.filter { it.text.isNotBlank() }
    fun commit(next: List<ReminderEditItem>) {
        draft = next
        val rows = saveable(next)
        if (reminderItemsProblem(rows) == null) {
            onItemsChange(base, rows)
            base = reminderItemsAsStored(rows)
        }
    }
    /** A screen row's index in the record, which has no blank rows. */
    fun recordIndexOf(index: Int): Int = draft.take(index).count { it.text.isNotBlank() }
    // TEXT commits are debounced: every keystroke would otherwise be a
    // record write (a journal append and, on the desktop, a snapshot).
    // Structural edits — schedule, add, remove, arm — still commit at once.
    var pendingText by remember { mutableStateOf<List<ReminderEditItem>?>(null) }
    val latestPending by rememberUpdatedState(pendingText)
    // The pending list is only the "there is unsaved typing" mark (and
    // the debounce's restart key): what is committed is the copy as it
    // stands, which may have been carried onto a moved record since.
    fun flushText() { if (pendingText != null) { pendingText = null; commit(draft) } }
    // A PROBLEM IS SHOWN ONLY AFTER A TRY. The row's red line ("needs its
    // text") appeared the instant a fresh reminder opened, before a single
    // letter was typed — it read as being told off for an empty field
    // (Jim, 2026-09-23). It now waits for Done, or for the field to be
    // left, and clears the moment the row is saveable.
    var tried by remember { mutableStateOf<Set<Int>>(emptySet()) }
    // THE RECORD MOVED (a sync, a firing, the other door): carry the copy
    // onto it. Our own write coming back is the base already — nothing to do.
    LaunchedEffect(items) {
        if (items == base) return@LaunchedEffect
        val open = editing?.let { draft.getOrNull(it) }
        val next = rebaseReminderItems(base, draft, items)
        base = items
        if (next == draft) return@LaunchedEffect
        val at = editing
        draft = next
        editing = open?.let { ref ->
            next.indexOfFirst { it === ref }.takeIf { it >= 0 }
                ?: at?.takeIf { next.getOrNull(it)?.text == ref.text }
        }
        if (editing == null) fresh = false
        tried = emptySet()
    }
    /**
     * Opens [index] (null closes). A row that was opened and left with
     * nothing in it — no words, no time — is let go rather than kept as a
     * "New reminder" nobody made (Jim, 2026-09-30: "if one is fully
     * empty just discard it"); one with a time typed waits for its words.
     */
    fun openRow(index: Int?) {
        fresh = false
        val keep = index?.let { draft.getOrNull(it) }
        val next = draft.filter { it === keep || !it.isUntouchedBlank() }
        if (next.size != draft.size) { draft = next; tried = emptySet() }
        editing = keep?.let { k -> next.indexOfFirst { it === k }.takeIf { it >= 0 } }
    }
    // REORDER BY DRAG (Jim, 2026-09-24): the handle on each row. The order
    // IS the items' order in the metric's config, so a move is one ordinary
    // commit and syncs like any other edit. Rows are not keyed, so the
    // dragged row never changes slot mid-gesture: it follows the pointer,
    // the rows it passes slide aside by its height, and the move lands
    // once, on release.
    val rowHeights = remember { androidx.compose.runtime.mutableStateMapOf<Int, Int>() }
    var dragFrom by remember { mutableStateOf<Int?>(null) }
    var dragDy by remember { mutableStateOf(0f) }
    fun dragTarget(): Int {
        val from = dragFrom ?: return -1
        var t = from
        var acc = 0f
        if (dragDy > 0) {
            while (t + 1 < draft.size) {
                val h = (rowHeights[t + 1] ?: 0).toFloat()
                if (dragDy > acc + h / 2f) { acc += h; t++ } else break
            }
        } else {
            while (t - 1 >= 0) {
                val h = (rowHeights[t - 1] ?: 0).toFloat()
                if (-dragDy > acc + h / 2f) { acc += h; t-- } else break
            }
        }
        return t
    }
    fun endDrag() {
        val from = dragFrom ?: return
        val to = dragTarget()
        dragFrom = null
        dragDy = 0f
        if (to < 0 || to == from || from !in draft.indices) return
        flushText()
        val openItem = editing?.let { draft.getOrNull(it) }
        val next = draft.toMutableList().also { it.add(to, it.removeAt(from)) }
        editing = openItem?.let { ref -> next.indexOfFirst { it === ref }.takeIf { i -> i >= 0 } }
        tried = emptySet()
        commit(next)
    }
    /**
     * ENTER (or the keyboard's action key) IS SAVE. In a reminder that
     * already existed it saves and closes the row — it used to open a new
     * reminder below every time, which is not what Enter after an edit
     * means (Jim, 2026-09-30: "when editing a reminder and hit enter,
     * just save … only go to create a new one when it's like building
     * fresh from bottom"). Only in a row being built new at the foot of
     * the list does it also start the next one, so a run of reminders can
     * still be typed one Enter apart. A row with no words goes nowhere:
     * Enter closes it, and an entirely empty one is dropped by [openRow].
     */
    fun nextRowAfter(index: Int) {
        val cur = draft.getOrNull(index) ?: return
        tried = tried + index
        if (cur.text.isBlank()) { flushText(); openRow(null); return }
        if (!(fresh && index == draft.lastIndex)) {
            flushText()
            if (reminderItemsProblem(listOf(cur)) == null) openRow(null)
            return
        }
        pendingText = null
        commit(draft + ReminderEditItem())
        editing = index + 1
        focusIndex = index + 1
        tried = emptySet()
    }
    LaunchedEffect(pendingText) {
        if (pendingText == null) return@LaunchedEffect
        delay(500L)
        flushText()
    }
    DisposableEffect(Unit) {
        onDispose {
            var stashBase = base
            if (latestPending != null) {
                val rows = saveable(draft)
                if (reminderItemsProblem(rows) == null) {
                    latestOnItemsChange(base, rows)
                    stashBase = reminderItemsAsStored(rows)
                }
            }
            // Anything not yet in the record — a row with a time but no
            // words yet, an edit a problem held back — waits in the stash
            // for the next opening, together with what it was based on. A
            // row left entirely empty does not: coming back must never
            // find a reminder nobody made.
            val open = editing?.let { draft.getOrNull(it) }
            val kept = draft.filter { !it.isUntouchedBlank() }
            val unsaved = kept.any { it.text.isBlank() } ||
                reminderItemsAsStored(kept) != latestItems
            if (draftKey != null && unsaved) {
                val at = open?.let { o -> kept.indexOfFirst { it === o }.takeIf { it >= 0 } }
                reminderDraftStash[draftKey] = ReminderDraftStash(kept, at, stashBase, fresh && at != null)
            }
        }
    }

    Column(modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (showBack) IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            } else Spacer(Modifier.width(16.dp))
            Text(
                text     = title,
                style    = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            // The gear goes to the SAME metric editor as every other gear.
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Outlined.Settings, contentDescription = "Metric settings")
            }
        }
        Spacer(Modifier.height(4.dp))
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
        ) {
            if (draft.isEmpty()) {
                Text(
                    "Nothing here yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp),
                )
            }
            draft.forEachIndexed { index, item ->
                val open = editing == index
                fun updateItem(block: ReminderEditItem.() -> ReminderEditItem) {
                    // getOrNull: an in-flight IME commit can land after an
                    // earlier row was removed — indexing then threw.
                    if (draft.getOrNull(index) == null) return
                    flushText()
                    commit(draft.toMutableList().also { it[index] = it[index].block() })
                }
                fun updateText(v: String) {
                    if (draft.getOrNull(index) == null) return
                    // A NEWLINE IS ENTER, and a pasted list — bullets, numbers
                    // and all — becomes one row per line, ready for its times
                    // (Jim, 2026-09-23: "like a standing note… copy-paste a
                    // bullet list and then add details"). What a plain Enter
                    // does is [nextRowAfter]'s to say. The field itself never
                    // keeps the newline.
                    if ('\n' in v) {
                        val lines = v.split('\n')
                        val first = lines.first().trim()
                        val rest = lines.drop(1).map { stripBullet(it) }.filter { it.isNotBlank() }
                        // A plain Enter: the same as the keyboard's action key.
                        if (rest.isEmpty()) {
                            val cur = draft.toMutableList().also { it[index] = it[index].copy(text = first) }
                            draft = cur
                            pendingText = cur
                            nextRowAfter(index)
                            return
                        }
                        val next = draft.toMutableList()
                        next[index] = next[index].copy(text = first)
                        val added = if (rest.isEmpty()) listOf(ReminderEditItem()) else rest.map { ReminderEditItem(text = it) }
                        next.addAll(index + 1, added)
                        pendingText = null
                        commit(next)
                        val target = index + added.size
                        editing = target
                        focusIndex = target
                        fresh = true
                        return
                    }
                    val next = draft.toMutableList().also { it[index] = it[index].copy(text = v) }
                    draft = next
                    pendingText = next
                }
                val from = dragFrom
                val target = if (from != null) dragTarget() else -1
                val shift: Float = when {
                    from == null -> 0f
                    index == from -> dragDy
                    from < target && index in (from + 1)..target -> -(rowHeights[from] ?: 0).toFloat()
                    target < from && index in target until from -> (rowHeights[from] ?: 0).toFloat()
                    else -> 0f
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { rowHeights[index] = it.size.height }
                        .zIndex(if (index == from) 1f else 0f)
                        .graphicsLayer { translationY = shift },
                ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (open || index == from) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            else MaterialTheme.colorScheme.surface,
                    shadowElevation = if (index == from) 4.dp else 0.dp,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { flushText(); openRow(if (open) null else index) }
                                .padding(start = 0.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        ) {
                            // THE HANDLE: press and drag to move this reminder.
                            // Quiet, like the rest of the row.
                            if (draft.size > 1) Icon(
                                Icons.Outlined.DragIndicator,
                                contentDescription = "Drag to reorder",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier
                                    .size(28.dp)
                                    .padding(4.dp)
                                    .pointerHoverIcon(androidx.compose.ui.input.pointer.PointerIcon.Hand)
                                    .pointerInput(index) {
                                        detectDragGestures(
                                            onDragStart = { dragFrom = index; dragDy = 0f },
                                            onDrag = { change, amount -> change.consume(); dragDy += amount.y },
                                            onDragEnd = { endDrag() },
                                            onDragCancel = { dragFrom = null; dragDy = 0f },
                                        )
                                    },
                            )
                            // THE ITEM'S SWITCH is the master over its times —
                            // but a time is what it switches, so it lives small
                            // on the time line below the words, not beside the
                            // name (Jim, 2026-09-23: "wayyy too prominent").
                            // A reminder with no time — words alone, or a day
                            // with no clock time — has nothing to switch and
                            // shows none; reminders only hit at a specific time.
                            val hasTime = item.schedule.type != "none" || item.also.isNotEmpty()
                            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                                Text(
                                    text     = item.text.ifBlank { "New reminder" },
                                    style    = MaterialTheme.typography.bodyLarge,
                                    color    = if (item.armed || !hasTime) MaterialTheme.colorScheme.onSurface
                                               else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                // Next across EVERY live time of the item, main and extras.
                                val nextAt: Long? = if (!item.armed) null else {
                                    val times = mutableListOf<Long>()
                                    if (item.also.isEmpty() || item.mainArmed) {
                                        item.schedule.toSpec()?.nextAt(now)?.let { times.add(it) }
                                    }
                                    item.also.filter { it.armed }.forEach { e ->
                                        e.schedule.toSpec()?.nextAt(now)?.let { times.add(it) }
                                    }
                                    times.minOrNull()
                                }
                                // PASSED AND NOT DONE: overdue (still to be checked off).
                                val overdue = com.eumeter.ui.time.overdueSinceOf(
                                    listOfNotNull(item.schedule.toSpec()) + item.also.mapNotNull { it.schedule.toSpec() }, now,
                                )
                                // The switch beside it says "off"; no word repeats it.
                                val line = listOfNotNull(
                                    reminderTimesSummary(item).takeIf { it.isNotBlank() },
                                    when {
                                        overdue != null -> "overdue"
                                        !item.armed    -> null
                                        nextAt != null -> if (com.eumeter.look.EuClock.hidden) null else "next " + formatWaitShort(nextAt - now) +
                                            " (" + timeFmt.format(Date(nextAt)) + ")"
                                        hasTime        -> "nothing coming up"
                                        else           -> null
                                    },
                                ).joinToString(" · ")
                                // A reminder that is only its words has no second line.
                                if (line.isNotBlank() || hasTime) Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(top = 2.dp),
                                ) {
                                    if (line.isNotBlank()) Text(
                                        text  = line,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (hasTime) {
                                        Spacer(Modifier.width(8.dp))
                                        SmallSwitch(
                                            checked         = item.armed,
                                            onCheckedChange = { on ->
                                                flushText()
                                                val recordIndex = recordIndexOf(index)
                                                val inRecord = draft.getOrNull(index)?.text?.isNotBlank() == true
                                                draft = draft.toMutableList().also { it[index] = it[index].copy(armed = on) }
                                                // A row without its words is not in the
                                                // record yet: its index there is the NEXT
                                                // reminder's, and the patch hit that one.
                                                if (inRecord) onToggleArmed(recordIndex, on)
                                            },
                                        )
                                    }
                                }
                            }
                            // TWO WAYS OUT, both offered (Jim, 2026-09-30): the
                            // check says DONE — the completion goes into the
                            // record and the reminder goes from the set, with
                            // Undo for a moment and Restore in the history — and
                            // ✕ says delete, which only takes it from the set.
                            // A CHECK, not a circle (Jim, 2026-10-01: "I
                            // specifically requested a check … an empty circle
                            // looks like a multi select"). Nothing a row without
                            // its words can be: it was never a reminder.
                            if (item.text.isNotBlank()) IconButton(onClick = {
                                flushText()
                                val uid = onDone(recordIndexOf(index))
                                if (uid != null) {
                                    val gone = draft[index]
                                    pendingText = null
                                    editing = null
                                    fresh = false
                                    // The host took it out of the record; the
                                    // copy and its base follow, no write of ours.
                                    draft = draft.filterIndexed { i, _ -> i != index }
                                    val goneStored = reminderItemsAsStored(listOf(gone)).firstOrNull()
                                    base = base.toMutableList().also { b ->
                                        val at = b.indexOf(goneStored); if (at >= 0) b.removeAt(at)
                                    }
                                    justDone = uid to gone.text
                                }
                            }) {
                                Icon(
                                    Icons.Outlined.Check,
                                    contentDescription = "Done",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                )
                            }
                            IconButton(onClick = {
                                pendingText = null
                                editing = null
                                fresh = false
                                commit(draft.toMutableList().also { it.removeAt(index) })
                            }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Remove reminder")
                            }
                        }
                        if (open) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                                var hadFocus by remember(index) { mutableStateOf(false) }
                                val rowFocus = remember(index) { androidx.compose.ui.focus.FocusRequester() }
                                LaunchedEffect(focusIndex) {
                                    if (focusIndex == index) { runCatching { rowFocus.requestFocus() }; focusIndex = null }
                                }
                                com.eumeter.look.EuOutlinedTextField(
                                    value         = item.text,
                                    onValueChange = { v -> updateText(v) },
                                    label         = { Text("Reminder") },
                                    // Not singleLine: Enter must reach the
                                    // field as a newline (see updateText).
                                    singleLine    = false,
                                    maxLines      = 1,
                                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                                        onNext = { nextRowAfter(index) },
                                        onDone = { nextRowAfter(index) },
                                    ),
                                    // The phone keyboard's key reads as what it does: "Next"
                                    // while a run is being built at the foot, "Done" in a
                                    // reminder that is being edited.
                                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                        imeAction = if (fresh && index == draft.lastIndex) androidx.compose.ui.text.input.ImeAction.Next
                                                    else androidx.compose.ui.text.input.ImeAction.Done,
                                    ),
                                    modifier      = Modifier.fillMaxWidth()
                                        .focusRequester(rowFocus)
                                        .onFocusChanged { f ->
                                            if (f.isFocused) hadFocus = true
                                            // Only while this row is still the open one: a field
                                            // going away because its row closed is not "left", and
                                            // marking its slot told off the NEXT row to open there.
                                            else if (hadFocus && editing == index) tried = tried + index
                                        },
                                )
                                Spacer(Modifier.height(6.dp))
                                ReminderTimesFields(item = item, verb = "reminds") { block ->
                                    updateItem { block() }
                                }
                                reminderItemsProblem(listOf(item))?.takeIf { index in tried }?.let { problem ->
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        problem,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                                Row(Modifier.fillMaxWidth()) {
                                    Spacer(Modifier.weight(1f))
                                    FilledTonalButton(onClick = {
                                        flushText()
                                        tried = tried + index
                                        // Done on a row nothing was put in is not a
                                        // mistake to point out: the row just goes.
                                        if (item.isUntouchedBlank() || reminderItemsProblem(listOf(item)) == null) openRow(null)
                                    }) { EuLabel("Done") }
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                }
            }
            // THE QUICK WAY BACK, for a moment after a check.
            // THE FAMILY'S CHIP (eu-look EuChip, docs/FAMILY_UI.md §14), as a recorded metric raises it.
            justDone?.let { (uid, words) ->
                Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
                    com.eumeter.look.EuChip(
                        text = "Done · $words", onDismiss = { justDone = null },
                        action = "Undo", onAction = { justDone = null; onRestore(uid) },
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            // Quiet, like the rest: Enter in a new reminder here starts the
            // next one and a pasted list becomes several — no caption needed.
            TextButton(
                onClick = {
                    flushText()
                    openRow(null)
                    draft = draft + ReminderEditItem()
                    editing = draft.lastIndex
                    focusIndex = draft.lastIndex
                    fresh = true
                },
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                EuLabel("Add reminder")
            }
            // WHAT FIRED, newest first — the set's own history, on the
            // page (Jim: "no history in reminders??"). Each line is a
            // firing row in the record; "done" is a firing that was
            // answered from the notification.
            if (history.isNotEmpty()) {
                Spacer(Modifier.height(20.dp))
                Text(
                    "History",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                Spacer(Modifier.height(4.dp))
                if (onHistoryNote != null) Text(
                    "Tap a line to add a note",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                val clockHidden = com.eumeter.look.EuClock.hidden
                val whenFmt = remember(clockHidden) { SimpleDateFormat(if (clockHidden) "EEE yyyy/MM/dd" else "EEE yyyy/MM/dd HH:mm", Locale.getDefault()) }
                history.forEach { f ->
                    val canNote = onHistoryNote != null && f.uid.isNotBlank()
                    val open = canNote && noteOpen == f.uid
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                            .then(if (canNote) Modifier.clickable { openNote(if (open) null else f) } else Modifier)
                            .padding(horizontal = 4.dp, vertical = 3.dp),
                    ) {
                        Text(
                            whenFmt.format(Date(f.at)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(132.dp),
                        )
                        Text(
                            f.text,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        // A reminder checked off by hand can come back from here.
                        if (f.restorable) TextButton(
                            onClick = { onRestore(f.uid) },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        ) { Text("Restore", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
                        else if (f.answered) Text(
                            "done",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (open) {
                        // The line in full (the row above cuts it to one
                        // line), selectable, then the note's own field.
                        Column(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 8.dp)) {
                            if (f.text.isNotBlank()) SelectionContainer {
                                Text(
                                    f.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            val noteFocus = remember { androidx.compose.ui.focus.FocusRequester() }
                            LaunchedEffect(Unit) { runCatching { noteFocus.requestFocus() } }
                            com.eumeter.look.EuOutlinedTextField(
                                value = noteDraft,
                                onValueChange = { noteDraft = it },
                                placeholder = { Text("Note: cancelled, how it went…", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                textStyle = MaterialTheme.typography.bodyMedium,
                                minLines = 1,
                                maxLines = 6,
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp).focusRequester(noteFocus),
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End) {
                                // the small editor's one act: tonal (FAMILY_UI §10)
                                FilledTonalButton(onClick = { openNote(null) }) { EuLabel("Done") }
                            }
                        }
                    } else if (f.note.isNotBlank()) {
                        // The note under its line: selectable to copy, the
                        // pencil (or the line itself) to change it.
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier.fillMaxWidth().padding(start = 136.dp, end = 4.dp, bottom = 4.dp),
                        ) {
                            androidx.compose.foundation.layout.Box(Modifier.weight(1f), propagateMinConstraints = true) { SelectionContainer {
                                Text(
                                    f.note,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } }
                            if (canNote) Icon(
                                Icons.Outlined.Edit,
                                contentDescription = "Edit note",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 8.dp).size(16.dp).clickable { openNote(f) },
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(96.dp))
        }
    }
}

/** A set left mid-edit: its working rows and which one was open. */
private class ReminderDraftStash(
    val draft: List<ReminderEditItem>, val editing: Int?,
    /** The record the copy was based on when it was put away. */
    val base: List<ReminderEditItem>,
    /** Whether the open row was one being built new. */
    val fresh: Boolean,
)

/** Opened and left empty: no words, no time, no day, no extra times. */
private fun ReminderEditItem.isUntouchedBlank(): Boolean =
    text.isBlank() && schedule.type == "none" && schedule.date.isBlank() && also.isEmpty()
private val reminderDraftStash = HashMap<String, ReminderDraftStash>()

/** One past firing of a reminder set: when, what it said, whether it was answered. */
data class ReminderFiring(
    val at: Long, val text: String, val answered: Boolean,
    /** The row's uid, and whether its reminder waits to be restored. */
    val uid: String = "", val restorable: Boolean = false,
    /** The person's own note on this firing ([reminderNoteText] of the
     *  row's note), "" when there is none. */
    val note: String = "",
)

/** "9h 12m" / "42m" / "under a minute" — coarse on purpose. */
private fun formatWaitShort(ms: Long): String {
    // minutes rounded up, as on the tile (ReminderPanelContent, 2026-12-08, second pass): the wait and the clock agree
    val mins = if (ms < 60_000L) 0L else (ms + 59_999L) / 60_000L
    return when {
        mins >= 24 * 60L -> "in ${mins / (24 * 60)}d ${(mins % (24 * 60)) / 60}h"
        mins >= 60L      -> "in ${mins / 60}h ${mins % 60}m"
        mins >= 1L       -> "in ${mins}m"
        else             -> "under a minute"
    }
}

/** "- x", "* x", "\u2022 x", "1. x", "2) x" \u2192 "x". */
internal fun stripBullet(line: String): String =
    line.replace(Regex("^\\s*(?:[-*\u2022\u2013]|\\d+[.)])\\s*"), "").trim()
