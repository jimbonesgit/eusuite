@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.eumeter.desktop.ui

import com.eumeter.look.EuLabel
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.eumeter.desktop.model.lngOrNull
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.input.TextFieldValue
import com.eumeter.look.EuShapes
import com.eumeter.ui.note.NoteEditHistory
import com.eumeter.ui.note.NoteFormattingToolbar
import com.eumeter.ui.note.LabelTooltip
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.zIndex
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.foundation.relocation.bringIntoViewResponder
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.launch
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eumeter.desktop.model.metricLabel
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.showAt
import com.eumeter.desktop.model.intOrNull
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.rowUid
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.model.timestampMs
import com.eumeter.desktop.store.SessionsHere
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.isEntryInCurrentPeriod
import com.eumeter.desktop.store.Ops
import org.json.JSONObject

/**
 * Standing notes — NOTE/TODO metrics as living documents. Saving an edit
 * APPENDS a new version row (the append-only rule): history is never
 * rewritten, so a concurrent phone edit can never be lost — both versions
 * stand in the record.
 */
/** Max width of the writing column — Obsidian's "readable line length".
 *  On a wide window an uncapped field runs 200+ characters per line, which
 *  is what separated this editor's feel from every desktop editor Jim
 *  compared it against; the type itself was already right. */
private val EDITOR_MEASURE = 720.dp
// The editor's icon buttons: Material's 48/24 is a thumb target. A mouse
// needs none, and at that size the two rows around the writing were the
// biggest things on the page (Jim: "the icons can be a tiny bit smaller").
private val HEADER_BUTTON = 36.dp
private val HEADER_ICON = 20.dp

/** How long typing must pause before an autosave lands. Short enough that
 *  losing the tail is losing a sentence at worst, long enough that a version
 *  row is a thought rather than a keystroke. */
private const val AUTOSAVE_IDLE_MS = 2_000L

/** Hoisted out of the filter predicate, where it was allocated per row. */
private val NOTE_TYPES = setOf("NOTE", "TODO")

@Composable
fun StandingNotesScreen(
    store: DesktopStore,
    /** Open on this note (a home panel asked for it), not the last selection. */
    initialUid: String? = null,
    onConsumedInitial: () -> Unit = {},
    /** "Add a window" into a room: that room's own store, opened without navigating. */
    onResolveRoomStore: (roomUid: String, roomName: String) -> DesktopStore? = { _, _ -> null },
    /** The note now open, so the workspace tab can be NAMED for it rather
     *  than for the screen it happens to be showing. */
    onOpenNoteChanged: (String?) -> Unit = {},
    /** The open note's uid, so the workspace can be restored onto it after
     *  a restart. */
    onOpenNoteUidChanged: (String?) -> Unit = {},
    /** The Save BUTTON was pressed (not an autosave): the scaffold decides
     *  whether that also means "go back" (Settings → Notes). */
    onSavedByHand: () -> Unit = {},
    /** Which way is "out" for the app's back button while a trail of followed
     *  links stands: back to the note the link was followed FROM. */
    onInnerBackChange: ((() -> Unit)?) -> Unit = {},
    /** The personal record when [store] is a room's: its writers registry
     *  and its room folders tell whose sessions run where
     *  (docs/SESSIONS_ACROSS_DEVICES.md). Null = [store] is the personal record. */
    mainStore: DesktopStore? = null,
) {
    // MEMOISED, and without the per-row waste. This scanned the whole
    // METRICS table on every recomposition; the setOf(...) was allocated
    // once PER ROW inside the predicate, and sortedBy re-ran metricLabel()
    // — which parses the row's config JSON — on every comparison. Now the
    // label is computed once per row and the sort works on that.
    val storeRevision = store.revision.collectAsState().value
    val standing = remember(storeRevision) {
        store.rows(T.METRICS)
            .filter {
                it.isLive && it.optString("inputType") in NOTE_TYPES && !it.optBoolean("isArchived")
            }
            .map { it to it.metricLabel().lowercase() }
            .sortedBy { it.second }
            .map { it.first }
    }
    // WHERE THE LIST IS STANDING. After an import the flat list was every
    // note in every folder at once — hundreds of rows, no structure, and
    // the drawers they live in nowhere in sight (Jim). The list now shows
    // ONE drawer at a time: the drawers inside it, then its own notes, with
    // a way back up. Same cabinet the home grid walks, same drawer rows.
    val drawers = remember(storeRevision) {
        com.eumeter.desktop.store.CabinetOps.drawersLive(store)
    }
    // Each note's drawer, parsed ONCE. drawerUidOf parses the row's config
    // JSON, and it was being called per note per drawer row while the list
    // was on screen — O(drawers x notes) JSON parses just to draw counts.
    val drawerOfNote = remember(standing) {
        standing.associate { it.rowUid to com.eumeter.desktop.store.CabinetOps.drawerUidOf(it) }
    }
    // null = the cabinet floor: every cabinet, plus anything unfiled.
    var browseDrawer by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf<String?>(null)
    }
    val childDrawers = remember(drawers, browseDrawer) {
        drawers
            .filter { it.strOrNull("parentUid") == browseDrawer }
            .sortedBy { it.optString("name").lowercase() }
    }
    val notesHere = remember(standing, browseDrawer, drawerOfNote) {
        standing.filter { drawerOfNote[it.rowUid] == browseDrawer }
    }
    /** How many drawers and notes a drawer holds — for the list's count. */
    val childCounts = remember(drawers, standing, drawerOfNote) {
        val byParent = drawers.groupingBy { it.strOrNull("parentUid").orEmpty() }.eachCount()
        val byDrawer = drawerOfNote.values.filterNotNull().groupingBy { it }.eachCount()
        drawers.associate { d ->
            val uid = d.optString("uid")
            uid to ((byParent[uid] ?: 0) + (byDrawer[uid] ?: 0))
        }
    }
    val browseChain = browseDrawer
        ?.let { com.eumeter.desktop.store.CabinetOps.chain(it, drawers) }
        .orEmpty()
    var selectedUid by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf<String?>(null)
    }
    // THE TRAIL OF FOLLOWED LINKS (Jim, 2026-10-25: following a crosslink
    // and pressing back "takes you all the way back to home or search, not
    // where you accessed it from"). A followed [[wiki link]] only re-selected
    // the note; the app's trail knew nothing of it, so back left the screen.
    // Each follow pushes the note it was followed from; while the trail
    // stands, back pops one step of it — the reader's trail, not the tab's.
    var noteTrail by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf<List<String>>(emptyList())
    }
    androidx.compose.runtime.DisposableEffect(noteTrail.isNotEmpty()) {
        onInnerBackChange(
            if (noteTrail.isEmpty()) null
            else ({
                val back = noteTrail.last()
                noteTrail = noteTrail.dropLast(1)
                selectedUid = back
                // And the list shows where THAT note lives again.
                standing.firstOrNull { it.rowUid == back }?.let { m ->
                    browseDrawer = com.eumeter.desktop.store.CabinetOps.drawerUidOf(m)
                }
            }),
        )
        onDispose { onInnerBackChange(null) }
    }

    // The list can be COLLAPSED for a focused view of one note, and its
    // width DRAGGED — this window is often narrow, and a fixed 260dp strip
    // takes room the writing needs. Both are remembered for the session.
    //
    // rememberSaveable, NOT remember: the tab host keeps each tab's state in
    // a SaveableStateHolder, which restores saveable state only. With plain
    // remember, switching to another tab and back rebuilt this as false —
    // so the sidebar you had just closed was open again every single time
    // (Jim). Saveable, it comes back exactly as you left it.
    var listCollapsed by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(false)
    }
    // Bumped whenever the list is shown or hidden: the chevron takes the
    // keyboard focus (it is a button), and the editor must have it back
    // without the caret, the selection or the scroll moving (Jim).
    var focusTick by remember { mutableStateOf(0) }
    // Freely draggable AND remembered: how wide you like the list — full
    // titles, or a sliver and more page — is a lasting preference, not a
    // per-visit fidget.
    var listWidth by remember {
        mutableStateOf(com.eumeter.desktop.store.Prefs.standingListWidth().dp)
    }

    androidx.compose.runtime.LaunchedEffect(initialUid) {
        if (initialUid != null) {
            selectedUid = initialUid
            // Show the list where that note actually LIVES, so bringing the
            // strip back lands on its drawer rather than wherever it was
            // last left — a list that does not contain the open note is
            // worse than no list.
            standing.firstOrNull { it.rowUid == initialUid }?.let { m ->
                browseDrawer = com.eumeter.desktop.store.CabinetOps.drawerUidOf(m)
            }
            // Opened FROM a home panel: that panel already said which note,
            // so the list of every other note is just a strip of things the
            // user did not ask for, taking room the writing wants. Browsing
            // in from the Standing tab leaves the list as it was.
            listCollapsed = true
            onConsumedInitial()
        }
    }
    // NEVER "the first note". A remembered selection that is gone (an
    // untitled note discarded on the way out) used to fall back to
    // whatever sorted first — a random vault note nobody had opened — and
    // the editor's restored state then wrote OVER it (2026-09-15, a note
    // wiped). No note selected shows no note.
    // And NOT the first note of the drawer either (Jim, 2026-10-26: press
    // new note, change tabs, change back — the empty untitled note had been
    // discarded on the way out and "a random recent unsorted note" stood in
    // its place). Nothing chosen is nothing open; the list is right there.
    val selected = standing.firstOrNull { it.rowUid == selectedUid }
    androidx.compose.runtime.LaunchedEffect(selectedUid, standing) {
        if (selectedUid != null && standing.none { it.rowUid == selectedUid }) selectedUid = null
    }
    // THE LIST SAYS WHERE THE OPEN NOTE IS. Whenever the selection changes
    // the list moves to that note's drawer — no more "in Unsorted" beside
    // a note that lives three drawers deep (Jim).
    androidx.compose.runtime.LaunchedEffect(selected?.rowUid) {
        val uid = selected?.rowUid ?: return@LaunchedEffect
        browseDrawer = drawerOfNote[uid]
    }
    // A tab that says "Standing notes" tells you nothing when three of them
    // are open; the note's own name is the only useful thing it could say.
    // NOT WHILE AN ASKED-FOR NOTE IS STILL PENDING. On a tab's first
    // composition the selection is empty and `selected` falls back to the
    // first note of the drawer; these effects reported THAT note (and its
    // name) as the tab's, and the host saved it, before the effect above
    // had applied initialUid. The right note followed a frame later — but
    // an exit in between kept the wrong one.
    val openLabel = selected?.metricLabel()
    androidx.compose.runtime.LaunchedEffect(openLabel, initialUid) {
        if (initialUid == null) onOpenNoteChanged(openLabel)
    }
    androidx.compose.runtime.LaunchedEffect(selected?.rowUid, initialUid) {
        if (initialUid == null) onOpenNoteUidChanged(selected?.rowUid)
    }
    // NO CLEAR ON DISPOSE. This screen is torn down on every workspace
    // switch too, and clearing here erased the name of the tab just LEFT —
    // it fell back to "Standing notes" (Jim, 2026-09-24). The scaffold
    // ties each title to the screen that set it, so a workspace that moves
    // on to the Log is "Log" again without this.

    Row(Modifier.fillMaxSize()) {
        if (listCollapsed) {
            // A thin edge to bring it back — never a vanished control.
            // THIN: a stock 48dp IconButton plus padding made this a 56dp
            // column of nothing down the whole window (Jim: "a big thick
            // column of black on the left"). 28dp — the chevron and no more.
            // On the page's own colour: with the list away, the page runs
            // to the window's edge and the chevron sits on it — a strip of
            // ground here read as a black bar down the side (Jim).
            Column(Modifier.fillMaxHeight().width(28.dp).background(com.eumeter.ui.theme.notePaperColor())) {
                LabelTooltip("Show the list of notes") {
IconButton(
                    onClick = { listCollapsed = false; focusTick++ },
                    modifier = Modifier.size(28.dp).handCursor(),
                ) {
                    Icon(
                        Icons.Outlined.ChevronRight,
                        contentDescription = "Show the list of notes",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
}
            }
        } else {
        Column(Modifier.width(listWidth).fillMaxHeight().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Standing notes", style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
                LabelTooltip("Hide the list") {
IconButton(
                    onClick = { listCollapsed = true; focusTick++ },
                    modifier = Modifier.handCursor(),
                ) {
                    Icon(
                        Icons.Outlined.ChevronLeft,
                        contentDescription = "Hide the list, focus the note",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
}
            }
            Spacer(Modifier.height(8.dp))
            // WHERE YOU ARE, and the way up. Only inside a drawer — on the
            // cabinet floor there is nothing to climb out of.
            if (browseDrawer != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)
                        .handCursor()
                        .clickable {
                            browseDrawer = browseChain.getOrNull(browseChain.size - 2)
                                ?.optString("uid")
                        },
                ) {
                    Icon(
                        Icons.Outlined.ChevronLeft,
                        contentDescription = "Up one cabinet",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        browseChain.joinToString("  ›  ") { it.optString("name") },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (standing.isEmpty()) EmptyHint("No standing notes yet: create a NOTE metric on the phone.")
            ScrollableList(Modifier.weight(1f)) {
                // DRAWERS FIRST, then the notes on this floor — a file
                // manager's order, and the one the home grid uses too.
                items(childDrawers, key = { "d:" + it.optString("uid") }) { d ->
                    val kids = childCounts[d.optString("uid")] ?: 0
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = EuShapes.Small,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                            .handCursor()
                            .clickable { browseDrawer = d.optString("uid") },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(10.dp),
                        ) {
                            Icon(
                                Icons.Outlined.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                d.optString("name"),
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (kids > 0) Text(
                                "$kids",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                items(notesHere, key = { it.rowUid }) { m ->
                    Surface(
                        color = if (m.rowUid == selected?.rowUid) SurfaceOverlay
                        else MaterialTheme.colorScheme.surface,
                        shape = EuShapes.Small,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                            .handCursor()
                            .clickable { selectedUid = m.rowUid },
                    ) {
                        // ONE LINE, then dots. The list strip is draggable and
                        // often narrow; a long name that wrapped turned every
                        // row into a paragraph and pushed the rest out of
                        // sight. Ellipsis is what the phone does with a metric
                        // name that will not fit, and what a list of names
                        // should do anywhere.
                        Text(
                            m.metricLabel(),
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        }
        // The divider is also the DRAG HANDLE: grab the seam and set the
        // list's width, the way every split view works.
        // THE SEAM between the list and the page: the handle wears the
        // page's colour so the page starts where the list ends, and one
        // hairline marks the edge the way every sidebar/editor pair does —
        // two flat tones meeting with nothing between them read as janky.
        Box(
            Modifier
                .width(10.dp)
                .fillMaxHeight()
                .background(com.eumeter.ui.theme.notePaperColor())
                .drawBehind {
                    drawLine(
                        color = com.eumeter.ui.theme.OutlineSubtle,
                        start = androidx.compose.ui.geometry.Offset(0.5f, 0f),
                        end = androidx.compose.ui.geometry.Offset(0.5f, size.height),
                        strokeWidth = 1f,
                    )
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragEnd = {
                            com.eumeter.desktop.store.Prefs
                                .setStandingListWidth(listWidth.value.toInt())
                        },
                    ) { _, drag ->
                        listWidth = (listWidth + drag.x.toDp())
                            .coerceIn(140.dp, 460.dp)
                    }
                },
            contentAlignment = androidx.compose.ui.Alignment.Center,
        ) {
            HorizontalDivider(
                Modifier.width(1.dp).fillMaxHeight(),
                color = MaterialTheme.colorScheme.outline,
            )
        }
        }
        // KEYED BY NOTE. rememberSaveable restores by call position, not by
        // its inputs: re-entering this tab restored the previous note's
        // field (blank) into whichever note was selected now. The key makes
        // every note's saved state its own.
        selected?.let { metric -> androidx.compose.runtime.key(metric.rowUid) {
            // The phone's router (NoteOrTodoEditor): a to-do list opens in
            // the TASK editor from the first click; "edit as text" is the
            // escape hatch into the full markdown editor. Remembered per
            // note, so switching lists does not carry the choice over.
            var asText by remember(metric.rowUid) { mutableStateOf(false) }
            WrittenOnce(store.folder.absolutePath + "|" + metric.rowUid) {
            if (metric.optString("inputType") == "TODO" && !asText) {
                TodoEditorPane(store, metric, onEditAsText = { asText = true })
            } else {
                StandingEditor(
                    store, metric, onResolveRoomStore,
                    standingAll = standing,
                    onSavedByHand = onSavedByHand,
                    // A followed wiki link SELECTS that note, and reveals it
                    // in the list where it lives — the same landing an
                    // ordinary click on it would give.
                    onFollowNote = { uid ->
                        if (uid != selectedUid) selectedUid?.let { from -> noteTrail = (noteTrail + from).takeLast(32) }
                        selectedUid = uid
                        standing.firstOrNull { it.rowUid == uid }?.let { m ->
                            browseDrawer = com.eumeter.desktop.store.CabinetOps.drawerUidOf(m)
                        }
                    },
                    onDiscarded = { selectedUid = null },
                    refocusKey = focusTick,
                    mainStore = mainStore ?: store,
                )
            }
            }
        } }
        if (selected == null) {
            androidx.compose.foundation.layout.Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                Text(
                    "Pick a note from the list, or Ctrl+N for a new one.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StandingEditor(
    store: DesktopStore,
    metric: JSONObject,
    onResolveRoomStore: (roomUid: String, roomName: String) -> DesktopStore? = { _, _ -> null },
    /** Every standing note, so a [[wiki link]] can find the one it names. */
    standingAll: List<JSONObject> = emptyList(),
    /** Follow a wiki link that resolved to a note in this record. */
    onFollowNote: (String) -> Unit = {},
    /** The Save button was pressed — see StandingNotesScreen. */
    onSavedByHand: () -> Unit = {},
    /** An untitled note was discarded from its own button: the selection must let go. */
    onDiscarded: () -> Unit = {},
    /** Changes when the host wants the editor to take the focus back. */
    refocusKey: Int = 0,
    /** The personal record (see StandingNotesScreen.mainStore). */
    mainStore: DesktopStore = store,
) {
    val metricId = metric.optLong("id")
    // NOTHING SAVES ITSELF UNTIL THE PERSON HAS TYPED. The autosave and the
    // leave-save exist to keep typed words; a document that differs from
    // the record without a keystroke is state that arrived from somewhere
    // else (a restore, a glitch) and must never be written over a note.
    var userEdited by remember(metric.rowUid) { mutableStateOf(false) }
    // EMPTIED ON PURPOSE: the person's LAST body edit took a document that was wholly selected (Ctrl+A or the menu's
    // Select all) to nothing in one step (Delete, Backspace, Cut). That emptying is an edit like any other, and the
    // automatic saves write it (a new version: undoable, the history keeps the old text — Jim, 2026-11-29: "if its
    // clearly selected all deleted intentionally then can"). Any other way to empty (a slow run of Backspace, a
    // restore, a reload, sync, a crash) keeps the never-blank rule. Not saveable: a restored field is never "on purpose".
    var emptiedOnPurpose by remember(metric.rowUid) { mutableStateOf(false) }
    // THIS EDITOR'S OWN NAME, kept with the tab's saved state, so a return to the tab finds what it left unsaved
    // (UnsavedEdits) and another tab on the same note does not.
    val editorId = androidx.compose.runtime.saveable.rememberSaveable(metric.rowUid) {
        java.util.UUID.randomUUID().toString()
    }
    /** What this editor left unsaved when its tab was last left (see UnsavedEdits) — taken once, on the return. */
    val returnedUnsaved = remember(metric.rowUid) { UnsavedEdits.take(metric.rowUid + "|" + editorId) }
    var returnTaken by remember(metric.rowUid) { mutableStateOf(false) }
    var discarded by remember(metric.rowUid) { mutableStateOf(false) }
    // SCOPED TO THE CURRENT PERIOD — the phone's periodVersions(), ported.
    // A fixed-period note is reset at each boundary: the old text is closed
    // off and the next period starts blank. Versions on opposite sides of a
    // reset are SEPARATE DOCUMENTS and must never be offered as a fork or
    // fed to a merge. Unscoped, every finished period's chain tip looked
    // like a rival reading of this week's note, and "Keep theirs" would
    // have overwritten the current text with last week's. Reset rows carry
    // no uid and no parents, so the DAG cannot see them; they are applied
    // here, exactly as on the phone.
    // By UID (see Rows.renderId): numeric metric ids are per-device.
    val metricUid = metric.optString("uid")
    // MEMOISED ON THE RECORD, NOT RECOMPUTED PER KEYSTROKE.
    //
    // These three scan the whole ENTRIES table, filter it, sort it and slice
    // it into periods. They sat bare in the composable body, so every
    // recomposition — and typing recomposes on every character — swept every
    // entry row in the record and re-sorted this note's whole history. On a
    // record with any real history that is the editor's lag: work whose
    // answer only ever changes when the RECORD changes, redone per letter.
    // Keyed on the store revision (which is exactly when rows change) and
    // the note, they now run once per actual change.
    val storeRev by store.revision.collectAsState()
    val allRows: List<JSONObject> = remember(storeRev, metric.rowUid) {
        if (metricUid.isNotBlank()) store.entriesOf(metricUid)
        else store.rows(T.ENTRIES).filter { row -> row.isLive && row.optLong("metricId") == metricId }
    }
    val boundaries: List<Long> = remember(allRows) {
        allRows
        .filter { it.optBoolean("isReset") }
        .map { it.timestampMs }
        .sorted()
    }
    val versions: List<JSONObject> = remember(allRows, boundaries) {
        allRows
        .filter { !it.optBoolean("isReset") && !it.optBoolean("isSummary") }
        .sortedByDescending { row -> row.timestampMs }
        .let { vs ->
            if (boundaries.isEmpty()) return@let vs
            // Equal stamps count as AFTER the boundary — the reset opens
            // the new period (VersionGraph.inCurrentPeriod's rule).
            fun periodOf(stamp: Long): Int = boundaries.count { it <= stamp }
            val newest = vs.firstOrNull() ?: return@let vs
            val currentPeriod = periodOf(newest.timestampMs)
            vs.filter { periodOf(it.timestampMs) == currentPeriod }
        }
    }

    // A daily-reset note whose newest version belongs to a PREVIOUS period
    // is not the current draft — it is history. Editing it would silently
    // continue yesterday's note into today. The period test is the shared
    // one (reset rows are written lazily, so "is there a reset row?" is the
    // wrong question); when it says the period has lapsed the editor starts
    // empty and the old text stays where it belongs, in versions below.
    val head: JSONObject? = versions.firstOrNull()
    // A boundary AFTER the newest version closes it, whatever the note's period says: a submit, and a reset another
    // device wrote. Without this a submitted note with no period of its own came straight back into the editor it had
    // just been cleared from, and looked as if it had never been submitted (Jim, 2026-12-17).
    val headClosed: Boolean = head != null && boundaries.any { it > head.timestampMs }
    val headIsCurrent: Boolean = remember(head?.optString("uid"), metric.rowUid, headClosed) {
        val newest = head ?: return@remember false
        if (headClosed) return@remember false
        isEntryInCurrentPeriod(
            metricConfig = metric.strOrNull("config"),
            inputType = runCatching {
                PanelInputType.valueOf(metric.optString("inputType").uppercase())
            }.getOrDefault(PanelInputType.NOTE),
            timestamp = newest.timestampMs,
            tzOffsetMin = if (newest.isNull("tzOffsetMin")) null else newest.optInt("tzOffsetMin"),
        )
    }
    val current: String = if (headIsCurrent) head?.strOrNull("valueText") ?: "" else ""
    val latestUid: String? = if (headIsCurrent) head?.optString("uid") else null
    val headTitle: String = if (headIsCurrent) head?.strOrNull("note") ?: "" else ""
    // The period's tags ride every version (phone: _periodTags). Carried
    // forward on each desktop save so a save here never strips them.
    val headTags: String? = if (headIsCurrent) head?.strOrNull("tags") else null
    // TextFieldValue, not String: the formatting toolbar works on the
    // SELECTION (wrap in bold, toggle a task prefix on the current line), and
    // undo restores the cursor to where the edit happened. A plain string
    // throws all of that away.
    //
    // KEYED ON THE METRIC ONLY — NEVER on the newest version's uid. Keying
    // on latestUid is what ATE JIM'S WRITING: a version arriving from the
    // phone mid-edit changed the key, and Compose threw the in-progress text
    // away and reseeded the field from the incoming version. No warning, no
    // trace, and the undo history (keyed the same way) died in the same
    // instant, so Ctrl+Z could not bring it back. The sync work that made
    // journals arrive every few seconds turned that latent landmine into a
    // constant one. An editor's text belongs to the PERSON TYPING; nothing
    // that happens in the record is ever allowed to replace it unseen.
    // PAGES — the phone's model, verbatim: one document split on `## `
    // headings (:ui-core NotePages). The editor field holds the SELECTED
    // page; the document is rebuilt from the pages for every save, merge
    // and comparison.
    // SAVEABLE, like the field (Jim, 2026-11-28: "make changes … jump tab … go back, its gone"). Re-parsed from
    // the record on a tab's return, the pages lost what parsePages trims — a space or a new line left at the end of
    // a page — and the document on screen was no longer the one written.
    var pages by androidx.compose.runtime.saveable.rememberSaveable(metric.rowUid, stateSaver = NotePagesSaver) {
        mutableStateOf(com.eumeter.ui.note.parsePages(current))
    }
    var selectedPage by androidx.compose.runtime.saveable.rememberSaveable(metric.rowUid) {
        mutableStateOf(0)
    }
    /** Where a page's caret and scroll are kept on this device: the note's own key for its first page (as before pages
     *  had places of their own), the page's number after it for the rest. */
    fun spotKey(page: Int): String = if (page == 0) metric.rowUid else "${metric.rowUid}#page$page"
    // SAVEABLE, so a trip Home (or to any tab) and back lands exactly
    // where you were — text, caret and all (Jim).
    var field by androidx.compose.runtime.saveable.rememberSaveable(
        metric.rowUid,
        stateSaver = androidx.compose.ui.text.input.TextFieldValue.Saver,
    ) {
        mutableStateOf(TextFieldValue(com.eumeter.ui.note.parsePages(current).first().content))
    }
    /** The whole document as it stands now — pages, with the field's live
     *  text folded into the selected one. */
    val docNow: () -> String = {
        com.eumeter.ui.note.buildDoc(
            pages.mapIndexed { i, p -> if (i == selectedPage) p.copy(content = field.text) else p },
        )
    }
    /** Replace the whole document (a reseed, a merge, a resolution).
     *
     *  KEEPS THE CARET. This runs on every clean reseed — including the
     *  round-trip moments after this editor's own save bumps the store
     *  revision — and rebuilding the field from a bare string threw the
     *  selection away, which the text field renders as caret-to-the-end:
     *  typing anywhere above the bottom got yanked back down within
     *  seconds of an autosave (Jim). The text may be replaced wholesale;
     *  the user's place in it survives, clamped to the new length. The
     *  deliberate open-at-the-end jump lives in its own once-per-note
     *  effect below and is unaffected. */
    val setDoc: (String) -> Unit = { text ->
        val next = com.eumeter.ui.note.parsePages(text)
        val keep = field.selection
        pages = next
        selectedPage = selectedPage.coerceIn(0, next.lastIndex)
        val content = next[selectedPage].content
        field = TextFieldValue(
            content,
            selection = androidx.compose.ui.text.TextRange(
                keep.start.coerceIn(0, content.length),
                keep.end.coerceIn(0, content.length),
            ),
        )
    }
    // Period TAGS — the phone's _periodTags: they ride every version and
    // log with the note at the next reset, then clear.
    var periodTags by remember(metric.rowUid) { mutableStateOf(headTags) }
    var tagsDirty by remember(metric.rowUid) { mutableStateOf(false) }
    var showTagPicker by remember(metric.rowUid) { mutableStateOf(false) }
    // Undo is per page, as on the phone (pageKey).
    val history = remember(metric.rowUid, selectedPage) { NoteEditHistory() }
    var showHistory by remember(metric.rowUid) { mutableStateOf(false) }
    /** The other version being picked apart: its text, who wrote it, the
     *  version both grew from (so a run is "added" or "removed", not just
     *  "theirs"), and who wrote the text on screen. */
    var picking by remember(metric.rowUid) { mutableStateOf<Picking?>(null) }
    var showSource by remember(metric.rowUid) { mutableStateOf(false) }
    var showSubmit by remember(metric.rowUid) { mutableStateOf(false) }
    var submitSaid by remember(metric.rowUid) { mutableStateOf<String?>(null) }
    var showAddPage by remember(metric.rowUid) { mutableStateOf(false) }
    var showAddWindow by remember(metric.rowUid) { mutableStateOf(false) }
    var windowNote by remember(metric.rowUid) { mutableStateOf<String?>(null) }
    // The entry's own name, carried on its `note` field — and blank again
    // once the period has lapsed, since the name belongs to the piece that
    // stood, not to the next one.
    var title by androidx.compose.runtime.saveable.rememberSaveable(metric.rowUid) {
        mutableStateOf(headTitle)
    }
    // What the editor's content was last seeded from or saved as. DIRTY is
    // measured against this — not against the newest version in the record,
    // which can move under our feet.
    var baseText by remember(metric.rowUid) { mutableStateOf(current) }
    var baseTitle by remember(metric.rowUid) { mutableStateOf(headTitle) }
    // THE SESSION'S OWN THREAD OF SAVES — mobile's headUid, ported verbatim
    // (NoteEditorViewModel). Each save's parent is the PREVIOUS SAVE FROM
    // THIS EDITOR, advanced synchronously the moment the save happens —
    // never something re-read from the record, which lags a recomposition
    // and is how two quick presses became SIBLINGS instead of a chain.
    // Saving repeatedly from one device is one evolving line, the way a
    // document is: save, edit, save again — one lineage, zero forks.
    var chainHeadUid by remember(metric.rowUid) { mutableStateOf(latestUid) }
    // Versions the user has folded into the editor but not yet saved. The
    // next save lists them as parents, so a merge taken mid-edit produces
    // ONE merge node in history — no fork ever forms in the record.
    val mergedInUids = remember(metric.rowUid) {
        androidx.compose.runtime.mutableStateListOf<String>()
    }
    /** A newer version arrived while edits were in flight — the OFFER to
     *  fold it in. Held as plain data so the banner can say who and show
     *  whether the combination is automatic or needs a look. */
    var mergeOffer by remember(metric.rowUid) {
        mutableStateOf<MergeOffer?>(null)
    }
    // The document, built ONCE per change instead of two full rebuilds per
    // recomposition. buildDoc concatenates every page, and both `dirty` and
    // `text` used to call docNow() in the composable body — so each keystroke
    // rebuilt the whole multi-page document twice and compared it in full.
    // docNow() stays for the save paths, which must read at CALL time.
    val text: String by remember {
        androidx.compose.runtime.derivedStateOf {
            com.eumeter.ui.note.buildDoc(
                pages.mapIndexed { i, p ->
                    if (i == selectedPage) p.copy(content = field.text) else p
                },
            )
        }
    }
    val dirty = text != baseText || title.trim() != baseTitle.trim() || tagsDirty

    // FOLLOW INCOMING VERSIONS ONLY WHILE CLEAN. Reading a note while the
    // phone edits it should show the phone's newest words; typing into it
    // must never be interrupted. When an edit is in flight the incoming
    // version simply stands as a concurrent fork — the same banner and
    // pick-apart flow every other fork gets — and the eventual save lists
    // it as a parent. Nothing is lost on either side.
    // Keyed on the store revision too: a clean editor then re-adopts the
    // instant the record changes — including a save made in ANOTHER TAB of
    // this same window (one shared store, so it is the same record). Two
    // tabs on one note therefore show the same text with next to no lag,
    // and a save in one can never leave the other parented on a stale head
    // (Jim). A DIRTY editor is still never touched — its in-flight text
    // belongs to the person typing; a concurrent change becomes the calm
    // merge offer below, exactly as a phone edit arriving mid-type does.
    LaunchedEffect(latestUid, headIsCurrent, storeRev) {
        // BACK TO A TAB THAT WAS LEFT WITH AN UNSAVED EDIT: that edit is what stands, still unsaved, exactly as it
        // was left — never the record's older text in its place (Jim, 2026-11-28: "jump tab without doing ctrl s
        // and go back, its gone"). Whatever the record did meanwhile meets it as any arrival meets an edit.
        if (!returnTaken) {
            returnTaken = true
            returnedUnsaved?.let { (doc, t) ->
                if (!com.eumeter.ui.note.sameDoc(doc, current) || t.trim() != headTitle.trim()) {
                    if (docNow() != doc) setDoc(doc)
                    title = t
                    userEdited = true
                }
            }
        }
        val clean = docNow() == baseText && title.trim() == baseTitle.trim() && !tagsDirty
        // NEVER REGRESS OFF OUR OWN LINE. "Clean" only means the text equals
        // what THIS editor last saved — it says nothing about whether the
        // record's head is newer than that save. The head is picked by wall
        // clock (versions is sortedByDescending { timestampMs }), so a peer
        // whose clock runs a few seconds fast outranks a save made here
        // afterwards; the clean branch then adopted the older text and the
        // words typed moments earlier were gone from the screen, on the very
        // device that wrote them (Jim). The version rows all survive, but
        // "it is in the history if you go and dig" is not local-first.
        //
        // Our own last save must still be IN the period's versions for the
        // head to be trustworthy: if it is not there yet (its row is still
        // only in the journal, or a reset moved the period), the head cannot
        // be newer than it and adopting would be a regression, not a follow.
        val ourSaveVisible = chainHeadUid == null ||
            versions.any { it.optString("uid") == chainHeadUid }
        // UNTOUCHED MEANS FOLLOW. "Clean" compares the text with what THIS
        // composition was seeded from — but a tab coming back restores its
        // field from before it left while the record has moved on (a save
        // in another tab, the phone), so the restored view differed from
        // the seed and counted as an edit: it sat there stale, showing an
        // old version as if it were live, and never saved or adopted
        // (Jim: "stale as f… I just had old versions open"). Without a
        // keystroke in this composition there is no edit to protect, so
        // the record's newest version is adopted exactly as a clean editor
        // adopts it. Typed text is still never touched.
        val untouched = !userEdited && !tagsDirty
        if ((clean || untouched) && ourSaveVisible &&
            (docNow() != current || title != headTitle || periodTags != headTags)
        ) {
            setDoc(current)
            title = headTitle
            periodTags = headTags
            baseText = current
            baseTitle = headTitle
            chainHeadUid = latestUid
            mergeOffer = null
            return@LaunchedEffect
        }
        // MID-EDIT ARRIVAL: never touch the text — OFFER instead. A version
        // from another device landing while lines are in flight is ordinary
        // life with two devices, not an error, so it gets a calm banner and
        // a one-click way in. The three-way merge (same engine as the
        // phone) knows immediately whether their lines fit alongside yours
        // — added lines elsewhere in the document always do — or whether
        // the same lines were touched and a quick pick is needed.
        if (!clean && latestUid != null &&
            latestUid != chainHeadUid && latestUid !in mergedInUids
        ) {
            val res = com.eumeter.app.domain.sync.TextMerge.merge(
                base = baseText,
                mine = docNow(),
                theirs = current,
            )
            mergeOffer = MergeOffer(
                uid = latestUid,
                who = store.displayNameFor(head?.strOrNull("writerId")),
                at = head?.timestampMs?.takeIf { it > 0L },
                writerId = head?.strOrNull("writerId"),
                theirs = current,
                merged = res.merged,
                fitsAlongside = res.clean,
            )
        }
    }
    // The editor's text, read straight off the field — never mirrored into a
    // second state. A mirror updated by LaunchedEffect lags composition by a
    // frame, and a save in the same breath as an edit (Ctrl+S, a checklist
    // tick) would then persist the text from before that edit.

    // Concurrent-edit forks (VersionGraph): versions the current text does
    // NOT descend from. Saving lists them as parents = reviewed.
    // Memoised with the versions it reads: analyze() is a BFS over the whole
    // version DAG, and the DAG only changes when the record does. Unmemoised
    // it ran per keystroke — and since autosave appends a version every two
    // seconds, it got steadily slower the longer the sitting went on.
    val analysis = remember(versions, headClosed) {
        com.eumeter.app.domain.sync.VersionGraph.analyze(
            // (a closed period's forks are finished history: nothing to ask, nothing for the next entry to descend from)
            (if (headClosed) emptyList() else versions).filter { it.strOrNull("uid") != null }.map { v ->
                com.eumeter.app.domain.sync.VersionGraph.V(
                    uid = v.optString("uid"),
                    parents = com.eumeter.app.domain.sync.VersionGraph.parentsOf(v.strOrNull("basedOnUids")),
                    stamp = v.timestampMs,
                    writerId = v.strOrNull("writerId") ?: "",
                    syncStamp = v.optLong("updatedAt"),
                )
            },
        )
    }
    // Memoised, and by MAP rather than a scan per uid — the firstOrNull made
    // this quadratic in the number of versions, on every keystroke.
    val buried: List<JSONObject> = remember(analysis, versions, head) {
        val byUid = versions.associateBy { it.strOrNull("uid") }
        analysis.buriedTipUids
        .mapNotNull { uid -> byUid[uid] }
        // A "fork" whose text matches the current head is not a question —
        // it is the same words twice (a double-press of a feedback-less Save
        // manufactured exactly this). Asking the user to choose between two
        // identical texts is unanswerable by construction. Hidden here, and
        // still absorbed silently: every save lists ALL buried tips as
        // parents, so the twin is settled by the next ordinary save without
        // anyone being interrogated about it.
        .filter { (it.strOrNull("valueText") ?: "") != (head?.strOrNull("valueText") ?: "") }
    }

    // AUTO-MERGE (same engine as the phone): additions and deletions in
    // different places combine themselves; only lines both sides rewrote
    // differently are left for the user. Offered as one click rather than
    // applied silently — on desktop the text is right there in an editor
    // the user may be looking at.
    val graph = remember(versions) {
        versions.filter { it.strOrNull("uid") != null }.map { v ->
            com.eumeter.app.domain.sync.VersionGraph.V(
                uid = v.optString("uid"),
                parents = com.eumeter.app.domain.sync.VersionGraph.parentsOf(v.strOrNull("basedOnUids")),
                stamp = v.timestampMs,
                writerId = v.strOrNull("writerId") ?: "",
                syncStamp = v.optLong("updatedAt"),
            )
        }
    }
    /** The version [forkUid] and the current one both grew from — null for
     *  history that predates parent tracking. */
    fun baseTextFor(forkUid: String): String? {
        val currentUid = analysis.currentUid ?: return null
        val baseUid = com.eumeter.app.domain.sync.VersionGraph
            .commonAncestor(graph, currentUid, forkUid) ?: return null
        return versions.firstOrNull { it.strOrNull("uid") == baseUid }?.strOrNull("valueText") ?: ""
    }
    val autoMerge: Pair<String, JSONObject>? = remember(versions.size, current) {
        val currentUid = analysis.currentUid
        val fork = buried.firstOrNull()
        val forkUid = fork?.strOrNull("uid")
        if (currentUid == null || fork == null || forkUid == null) return@remember null
        // The base, or no offer at all: VersionGraph.mergeBase. A parent
        // this machine never received is a hole in the history, not two
        // fresh starts — the empty-base union across one doubled a 64 K
        // note on both devices (2026-10-11 22:03). Left for the review.
        val theirsText = fork.strOrNull("valueText") ?: ""
        val known = graph.map { it.uid }.toSet()
        val baseText = when (
            val b = com.eumeter.app.domain.sync.VersionGraph.mergeBase(
                graph, known, currentUid, forkUid, current, theirsText,
            )
        ) {
            is com.eumeter.app.domain.sync.VersionGraph.MergeBase.Version ->
                versions.firstOrNull { it.strOrNull("uid") == b.uid }?.strOrNull("valueText") ?: ""
            com.eumeter.app.domain.sync.VersionGraph.MergeBase.Empty -> ""
            com.eumeter.app.domain.sync.VersionGraph.MergeBase.Unsafe -> return@remember null
        }
        val res = com.eumeter.app.domain.sync.TextMerge.merge(
            base = baseText,
            mine = current,
            theirs = theirsText,
        )
        if (res.clean && res.merged != current) res.merged to fork else null
    }

    // Whether Ctrl is down right now. A pointer gesture has no view of the
    // keyboard, so the modifier is tracked from the pointer events the field
    // already receives (every mouse event carries the modifier state).
    val hoverCtrl = remember { androidx.compose.runtime.mutableStateOf(false) }
    // WHICH LINES ARE COLLAPSED. Restored for this note when it opens, saved
    // whenever it changes — reopening a long outline gives you back the
    // shape you left it in, not the whole thing unrolled again.
    var foldedKeys by remember(metric.rowUid) {
        mutableStateOf(com.eumeter.desktop.store.Prefs.noteFolds(metric.rowUid))
    }
    // A FOLD NEVER HIDES WHERE YOU ARE TYPING. Folded lines render as
    // nothing, so a caret that ends up inside one (select-all, a jump to the
    // end, an edit above that shifts the offsets) would be putting text
    // somewhere invisible. Whenever the selection reaches into a folded
    // range, that fold opens — the same thing every outliner does, and the
    // only way "collapsed" can never cost a word.
    androidx.compose.runtime.LaunchedEffect(field.selection, field.text, foldedKeys) {
        // ONLY A LONE CARET opens a fold. Extending a selection over a
        // collapsed list used to spring it open and the highlight leapt
        // across everything it had hidden (Jim, 2026-09-23). A span
        // that reaches into hidden text just covers it, as it would in
        // any editor; the fold stays shut.
        if (!field.selection.collapsed) return@LaunchedEffect
        val opened = com.eumeter.ui.note.foldsToOpen(
            field.text, field.selection.min..field.selection.max, foldedKeys,
        )
        if (opened.isNotEmpty()) {
            foldedKeys = foldedKeys - opened
            com.eumeter.desktop.store.Prefs.setNoteFolds(metric.rowUid, foldedKeys)
        }
    }
    // One toggle for the arrow and for Ctrl+. — the shared helper moves the
    // caret out of what the fold hides, so the fold can actually stay shut.
    fun toggleFoldAt(lineIdx: Int) {
        val (keys, sel) = com.eumeter.ui.note.toggleFold(
            field.text, field.selection.min..field.selection.max, lineIdx, foldedKeys,
        )
        if (sel.first != field.selection.min || sel.last != field.selection.max) {
            field = field.copy(selection = androidx.compose.ui.text.TextRange(sel.first, sel.last))
        }
        foldedKeys = keys
        com.eumeter.desktop.store.Prefs.setNoteFolds(metric.rowUid, foldedKeys)
    }
    val editorFocusRequester = remember(metric.rowUid) { androidx.compose.ui.focus.FocusRequester() }
    // FIND (Ctrl+F): the page on screen. A match only ever moves the caret;
    // the text, the undo history and the save guards never hear of it.
    val find = com.eumeter.ui.note.rememberNoteFind(metric.rowUid, field.text) { m ->
        field = field.copy(selection = m.caretIn(field.text))
    }
    // Closing leaves the caret on the match, ready to type there.
    val findClosed: () -> Unit = { runCatching { editorFocusRequester.requestFocus() } }
    NoteFindTarget(find, enabled = picking == null, onClosed = findClosed) { find.open(field) }
    val canSave = dirty || buried.isNotEmpty()
    // When THIS save happened — drives the visible "Saved ✓" moment on
    // the button. A save that changes nothing on screen reads as a dead
    // button, and a dead-looking save next to an editor that once ate
    // text is exactly where trust goes to die.
    // ONLY A SAVE BY HAND flashes. The autosave fires at every pause in
    // typing, as it should — but a "Saved ✓" lighting up on each of them
    // made the button twitch all through a sitting (Jim: "play it cool").
    // The button and Ctrl+S set this; the automatic saves stay silent.
    var savedFlashAt by remember(metric.rowUid) { mutableStateOf(0L) }
    // ONE writer for every way a version gets persisted — the Save button,
    // Ctrl+S, the checklist tick, save-on-leave, and each conflict
    // resolution. Listing the buried tips as parents is what SETTLES a
    // fork: the record then shows one line of history again and the banner,
    // which is derived from the record, goes away by itself.
    val saveWith = { newText: String ->
        val saved = Ops.appendStandingVersion(
            store, metric, newText,
            // Parent = the chain head (this editor's own previous save, or
            // the version it was seeded from), plus any buried tips so a
            // save also settles outstanding forks. NOT analysis.currentUid:
            // that is re-read from the record and lags, and a stale read
            // here is what minted sibling versions from consecutive saves.
            parents = (listOfNotNull(chainHeadUid) + mergedInUids + analysis.buriedTipUids)
                .distinct(),
            note = title.trim().takeIf { it.isNotBlank() },
            tags = periodTags,
        )
        chainHeadUid = saved.optString("uid").takeIf { it.isNotBlank() } ?: chainHeadUid
        mergedInUids.clear()
        baseText = newText
        baseTitle = title
        tagsDirty = false
        emptiedOnPurpose = false
        Unit
    }
    // Read the LIVE state at call time, never a value captured at
    // composition: the checklist tick calls this in the same breath as its
    // edit, and a captured copy would be the pre-tick text — so ticking a
    // box saved the version from BEFORE the tick.
    val doSave = { saveWith(docNow()) }
    /** The Save button or Ctrl+S: the same save, plus the visible answer. */
    val saveByHand = { doSave(); savedFlashAt = System.currentTimeMillis() }
    /** A conflict choice is an ANSWER — write it into the record. */
    val resolveWith = { chosen: String -> saveWith(chosen) }

    // SAVE ON THE WAY OUT — the phone's own rule, finally ported. On
    // mobile the back button is labelled "Back (saves)" and every exit
    // runs saveIfDirty; the desktop port only saved on an explicit
    // button, so switching note or tab silently discarded whatever was
    // typed. "Every time I leave a standing note it deletes everything
    // I'd just typed" — this is that, closed. The guard object is keyed
    // per metric, so the dispose that fires when switching notes still
    // holds the OLD note's closure and saves the OLD note's text.
    val leaveGuard = remember(metric.rowUid) { LeaveGuard() }
    SideEffect {
        leaveGuard.shown = docNow
        leaveGuard.editorId = editorId
        leaveGuard.unsaved = {
            if (!discarded && userEdited &&
                (docNow() != baseText || title.trim() != baseTitle.trim())
            ) docNow() to title else null
        }
        leaveGuard.saveIfDirty = {
            if (discarded) Unit
            // NEVER BLANK A NOTE BY ITSELF: an automatic save that would
            // replace text with nothing is refused, whatever the state
            // says — the Save button is the only way to save an empty note,
            // or the person's own select-all-and-delete (emptiedOnPurpose).
            else if (docNow().isBlank() && baseText.isNotBlank() && !emptiedOnPurpose) Unit
            else if ((userEdited || tagsDirty) &&
                (docNow() != baseText || title.trim() != baseTitle.trim() || tagsDirty)
            ) doSave()
        }
    }
    // AUTOSAVE — typing is the save. Until now the desktop wrote a version
    // only at discrete moments (the button, Ctrl+S, a page switch, leaving),
    // so between them the words existed in RAM and nowhere else: a crash, a
    // kill, a logout or anything that ended the process without a clean
    // window-close took them with it. "It should have saved immediately on
    // editing and that not be at risk of loss" (Jim) — that is the whole
    // point of local-first, and this closes it.
    //
    // Debounced rather than per-keystroke: every save appends a version row,
    // and one row per character would make history unreadable and the
    // journal enormous. Two seconds after typing STOPS is imperceptible to
    // the writer and bounds the loss window to those two seconds. Keyed on
    // the text, so the timer restarts while typing continues and fires once
    // when it pauses; saveWith's identical-save no-op means a pause that
    // changed nothing costs nothing.
    LaunchedEffect(metric.rowUid, text, title, tagsDirty) {
        if (!dirty || discarded) return@LaunchedEffect
        if (!userEdited && !tagsDirty) return@LaunchedEffect
        kotlinx.coroutines.delay(AUTOSAVE_IDLE_MS)
        // Re-checked after the wait: a manual save (or a leave-save) during
        // the pause already wrote this text. And never blank by itself (but for the person's select-all-and-delete).
        if (docNow().isBlank() && baseText.isNotBlank() && !emptiedOnPurpose) return@LaunchedEffect
        if (docNow() != baseText || title.trim() != baseTitle.trim() || tagsDirty) doSave()
    }
    // Opening a note is THE freshness moment (phone: syncCheck "note-open",
    // priority) — ask eusync for a quick exchange, if it is listening.
    LaunchedEffect(metric.rowUid) {
        // A SOCKET CALL, so never on the composition thread: opening a
        // note stalled for the connect timeout when eusync was wedged.
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            if (com.eumeter.desktop.store.EusyncCall.available()) {
                runCatching { com.eumeter.desktop.store.EusyncCall.requestSync(thorough = false) }
            }
        }
    }
    DisposableEffect(metric.rowUid) {
        val g = leaveGuard
        val key = metric.rowUid
        EditorFlush.register(key, saveIfDirty = { g.saveIfDirty() }, shown = { g.shown() })
        onDispose {
            EditorFlush.unregister(key)
            runCatching { g.saveIfDirty() }
            // WHAT THE LEAVE-SAVE DID NOT WRITE STAYS AN EDIT. An automatic save never blanks a note, so "select all,
            // delete, switch tab" was refused here — and the return put the old text back as if nothing had been
            // done (Jim, 2026-11-28; NoteEditTabSwitchHarnessTest). Kept for the return, which takes it up.
            runCatching { UnsavedEdits.leave(key + "|" + g.editorId, g.unsaved()) }
            // An untitled loose note is NAMED on the way out, never deleted here:
            // a dispose is also a tab switch, and on 2026-11-23 it deleted a titled
            // note that was still open in its tab (Jim: "went to other note to copy
            // a bit of content in another tab, then back… it's f***ing gone").
            // Deleting an empty note belongs to really leaving it: App.kt, when its
            // tab opens another note or closes, and only if no other tab holds it.
            runCatching { com.eumeter.desktop.store.CabinetOps.finishUntitled(store, key, deleteEmpty = false) }
            // The phone pokes eusync on note-close (the "note-close" quick
            // push) so the other device sees the note in seconds rather
            // than at the next timer. Same here — but only if eusync is
            // already listening; leaving a note must never LAUNCH a carrier.
            // Off the UI thread — a dispose runs mid-frame during a tab
            // switch, and this is where tab switching felt laggy.
            Thread({
                if (com.eumeter.desktop.store.EusyncCall.available()) {
                    runCatching {
                        com.eumeter.desktop.store.EusyncCall.requestSync(thorough = false)
                    }
                }
            }, "eusync-note-close").apply { isDaemon = true }.start()
        }
    }

    // ── ANOTHER DEVICE IN A SESSION (docs/SESSIONS_ACROSS_DEVICES.md §3) ──
    // The phone's NoteEditorViewModel.decideElsewhere, ported: asked once
    // per note per session, only when the person's other device has
    // written this note during a session still running there.
    var elsewhereAsk by remember(metric.rowUid) { mutableStateOf<Pair<String, Pair<String, String>>?>(null) }
    var elsewhereSyncing by remember(metric.rowUid) { mutableStateOf(false) }
    val elsewhereScope = androidx.compose.runtime.rememberCoroutineScope()
    fun answerElsewhere() {
        elsewhereAsk?.second?.let { (noteUid, sessionUid) -> com.eumeter.ui.note.NoteElsewhere.markAnswered(noteUid, sessionUid) }
        elsewhereAsk = null
        elsewhereSyncing = false
    }
    LaunchedEffect(metric.rowUid) {
        val touches = versions.map { com.eumeter.ui.note.NoteElsewhere.Touch(it.optString("writerId"), it.timestampMs) }
        elsewhereAsk = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val me = mainStore.writerId
                val running = com.eumeter.desktop.store.SessionsHere.runningByRoom(mainStore)
                val folders = com.eumeter.desktop.store.SessionsHere.roomFolders(mainStore)
                val others = running.filter { (roomUid, s) ->
                    if (com.eumeter.desktop.store.SessionsHere.follows(s, me)) return@filter false
                    val w = com.eumeter.desktop.store.SessionsHere.writerOf(mainStore, store, s.optString("writerId"))
                    val shared = folders[roomUid]?.let { roomLooksShared(it, mainStore.userUid) } ?: false
                    com.eumeter.ui.room.SessionsAcross.whose(false, s.optString("writerId"), me, w, mainStore.userUid, shared) ==
                        com.eumeter.ui.room.SessionsAcross.Whose.MY_OTHER_DEVICE
                }
                if (others.isEmpty()) return@runCatching null
                val foreign = (store.rows("writers") + mainStore.rows("writers")).filter {
                    val u = it.optString("userUid"); u.isNotBlank() && mainStore.userUid.isNotBlank() && u != mainStore.userUid
                }.map { it.optString("writerId") }.toSet()
                val d = com.eumeter.ui.note.NoteElsewhere.decide(
                    noteUid = metricUid,
                    touches = touches,
                    others = others.values.map { com.eumeter.ui.note.NoteElsewhere.OtherSession(it.optString("uid"), it.optLong("startedAt")) },
                    myWriterId = me,
                    foreignWriters = foreign,
                    answered = com.eumeter.ui.note.NoteElsewhere.answeredSet(),
                ) as? com.eumeter.ui.note.NoteElsewhere.Decision.Ask ?: return@runCatching null
                val roomName = others.entries.firstOrNull { it.value.optString("uid") == d.sessionUid }
                    ?.let { mainStore.row(T.ROOMS, it.key)?.optString("name") }.orEmpty()
                val now = System.currentTimeMillis()
                com.eumeter.ui.note.NoteElsewhere.sentence(
                    com.eumeter.desktop.store.SessionsHere.writerOf(mainStore, store, d.writerId)?.deviceName, d.at, now,
                    com.eumeter.ui.room.SessionsAcross.syncGap(com.eumeter.desktop.store.SessionsHere.lastSyncAt(roomName), now),
                ) to (metricUid to d.sessionUid)
            }.getOrNull()
        }
    }
    // ── JOINED PAGES (ui-core JoinedPages): this note's pages, or its original ──
    val joinedTo = remember(storeRev, metric.rowUid) {
        com.eumeter.ui.note.JoinedPages.joinedTo(metric.strOrNull("config"))
            ?.let { o -> store.rows(T.METRICS).firstOrNull { it.optString("uid") == o && it.isLive } }
    }
    val joinedPages = remember(storeRev, metric.rowUid) {
        store.rows(T.METRICS).filter {
            it.isLive && !it.optBoolean("isArchived") &&
                com.eumeter.ui.note.JoinedPages.isPageOf(it.strOrNull("config"), metricUid)
        }
    }

    // THE PAGE: a step lighter than the chrome, ink a step dimmer than the
    // record's off-white — the Obsidian/VS Code pair (ui-core NoteColors).
    // The list beside it keeps the record's colours, so this pane reads as
    // the lit page inside the instrument.
    Column(
        Modifier.fillMaxSize()
            .background(com.eumeter.ui.theme.notePaperColor())
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        // ── Another device in a session (docs/SESSIONS_ACROSS_DEVICES.md) ──
        // Asked once, quietly; the editor stays usable beneath it — the
        // phone's NoteEditorScreen strip, the same ui-core view.
        elsewhereAsk?.let { ask ->
            com.eumeter.ui.note.NoteElsewhereStrip(
                text = ask.first,
                syncing = elsewhereSyncing,
                onSyncFirst = {
                    elsewhereSyncing = true
                    elsewhereScope.launch {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            runCatching { store.save() }
                            runCatching { com.eumeter.desktop.store.EusyncCall.requestSync(thorough = false) }
                        }
                        // Gone once something arrives (the record moves), or after a minute.
                        val rev0 = store.revision.value
                        kotlinx.coroutines.withTimeoutOrNull(60_000L) {
                            while (store.revision.value == rev0) kotlinx.coroutines.delay(500)
                        }
                        answerElsewhere()
                    }
                },
                onOpenHere = { answerElsewhere() },
                onNewPage = {
                    answerElsewhere()
                    leaveGuard.saveIfDirty()
                    val page = runCatching { com.eumeter.desktop.store.CabinetOps.createJoined(store, metric) }.getOrNull()
                    page?.let { onFollowNote(it.optString("uid")) }
                },
            )
        }
        // ── Joined pages: a note and its pages, shown together ──────────
        com.eumeter.ui.note.JoinedPagesStrip(
            joinedToName = joinedTo?.metricLabel(),
            onOpenOriginal = joinedTo?.let { o -> { leaveGuard.saveIfDirty(); onFollowNote(o.optString("uid")) } },
            pages = joinedPages.map { it.optString("uid") to it.metricLabel() },
            onOpenPage = { uid -> leaveGuard.saveIfDirty(); onFollowNote(uid) },
            onMergeIn = { uid ->
                // The page's words at the end of this note, saved on this
                // editor's own chain; the page archived, marked merged.
                val pageText = store.entriesOf(uid)
                    .filter { it.isLive && !it.optBoolean("isReset") && !it.optBoolean("isSummary") }
                    .maxByOrNull { it.timestampMs }?.strOrNull("valueText").orEmpty()
                val merged = com.eumeter.ui.note.JoinedPages.mergeIn(docNow(), pageText)
                if (merged != docNow()) { setDoc(merged); userEdited = true; doSave() }
                runCatching {
                    com.eumeter.desktop.store.CabinetOps.finishUntitled(store, uid, deleteEmpty = false)
                    store.rows(T.METRICS).firstOrNull { it.optString("uid") == uid }?.let { m ->
                        store.editRow(T.METRICS, uid) {
                            put("config", com.eumeter.ui.note.JoinedPages.markMerged(m.strOrNull("config")))
                        }
                        Ops.removePanelsOf(store, uid)
                        store.rows(T.METRICS).firstOrNull { it.optString("uid") == uid }
                            ?.let { Ops.setMetricArchived(store, it, true) }
                    }
                }
            },
        )
        // ── Newer version arrived mid-edit ──────────────────────────────
        // Deliberately the SAME calm surface as the auto-merge offer
        // below, not the error colour: two devices editing is the normal
        // shape of this app, and the merge is the feature that makes it
        // work, not a problem to be reported.
        mergeOffer?.let { offer ->
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                shape = EuShapes.Card,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        if (offer.fitsAlongside) {
                            "New from ${offer.who} while you were writing: " +
                                "their lines fit alongside yours."
                        } else {
                            "New from ${offer.who} while you were writing: " +
                                "it touches lines you are editing."
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    // WHAT it does, in words — "adds 3 lines and removes
                    // 12" — not a bare "new version arrived".
                    val offerSummary = remember(offer.uid, offer.theirs) {
                        com.eumeter.app.domain.sync.TextPieces.describeTheirs(
                            com.eumeter.app.domain.sync.TextPieces.summarize(
                                com.eumeter.app.domain.sync.TextPieces.threeWay(
                                    baseText, docNow(), offer.theirs,
                                ),
                            ),
                        )
                    }
                    Text(
                        "Against what you had saved, it $offerSummary. " +
                            "Nothing you have typed can be lost either way.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    Row(
                        Modifier.padding(top = 6.dp),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement
                            .spacedBy(6.dp),
                    ) {
                        // PICK WHAT TO KEEP, ALWAYS AND FIRST. The same
                        // pick-apart flow as a settled fork — one idiom for
                        // "two versions", whether noticed before or after a
                        // save. It used to be offered only when the lines
                        // clashed (and called "Combine…"); when they fitted,
                        // the only choices were "Add their lines" or
                        // "Later" — "that button got hidden from me this
                        // time with diff options" (Jim, 2026-10-09).
                        FilledTonalButton(onClick = {
                            mergedInUids += offer.uid
                            picking = Picking(
                                theirs = offer.theirs,
                                base = baseText,
                                // mine = what is being typed here, now; theirs = what arrived
                                labels = System.currentTimeMillis().let { t ->
                                    com.eumeter.ui.note.VersionSides.of(
                                        com.eumeter.ui.note.VersionSides.Side("this device", t, store.writerId),
                                        com.eumeter.ui.note.VersionSides.Side(offer.who, offer.at, offer.writerId),
                                        t, java.time.ZoneId.systemDefault(),
                                    )
                                },
                                mineIsSelf = true, theirsIsSelf = offer.who == "this device",
                            )
                            mergeOffer = null
                        }) { EuLabel("Pick what to keep") }
                        if (offer.fitsAlongside) {
                            // ONE CLICK, AND SAVED. The merged text goes
                            // into the editor and is written at once with
                            // the incoming uid as a parent — history shows
                            // one merge node, never a fork, and the merge
                            // can no longer be lost to a crash or a kill
                            // before the next save. Saves chain and dedupe,
                            // so the extra row costs nothing (Jim).
                            TextButton(onClick = {
                                history.recordEdit(field)
                                setDoc(offer.merged)
                                mergedInUids += offer.uid
                                mergeOffer = null
                                resolveWith(offer.merged)
                            }) { EuLabel("Add their lines") }
                        }
                        TextButton(onClick = { mergeOffer = null }) { EuLabel("Later") }
                    }
                }
            }
        }
        // AUTO-MERGE, exactly as the phone does it (tryAutoMerge): when the
        // editor is CLEAN and the record holds a fork whose sides changed
        // different lines, combine them, save the result, and say so — no
        // button, no decision, because there is nothing to decide. The
        // phone's own wording follows. A dirty editor never auto-merges;
        // that case gets the offer banner above.
        var mergedFlash by remember(metric.rowUid) { mutableStateOf<String?>(null) }
        // Forks put aside for this sitting (✕ on the banner). The record
        // still holds them; the banner returns when a NEW fork arrives.
        var dismissedForks by remember(metric.rowUid) { mutableStateOf<Set<String>>(emptySet()) }
        // THE NOTICE TIMES ITSELF OUT — on its own effect. The merge effect
        // used to set it and then sleep six seconds before clearing it, but
        // the merge itself changed `dirty`, which restarted that effect
        // (early return, no clear) — so "Merged with X's edits" stood there
        // forever (Jim, 2026-09-23). A ✕ closes it early.
        LaunchedEffect(mergedFlash) {
            if (mergedFlash != null) { kotlinx.coroutines.delay(6_000); mergedFlash = null }
        }
        LaunchedEffect(autoMerge?.second?.optString("uid"), dirty) {
            val (mergedText, fork) = autoMerge ?: return@LaunchedEffect
            if (dirty) return@LaunchedEffect
            history.recordEdit(field)
            setDoc(mergedText)
            resolveWith(mergedText)
            mergedFlash = store.displayNameFor(fork.strOrNull("writerId"))
        }
        // SUBMITTED, AND SAID SO (Jim, 2026-12-17: "it feels like it never confirms to you it was submitted"): the
        // note stands cleared, and this says where what was written went. A click on it opens the history.
        LaunchedEffect(submitSaid) { if (submitSaid != null) { kotlinx.coroutines.delay(6_000); submitSaid = null } }
        submitSaid?.let { said ->
            Box(Modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
                com.eumeter.look.EuChip(
                    text = said,
                    onDismiss = { submitSaid = null },
                    onText = { if (said == SUBMITTED) showHistory = true; submitSaid = null },
                )
            }
        }
        // THE FAMILY'S CHIP (eu-look EuChip, docs/FAMILY_UI.md §14), the phone's.
        mergedFlash?.let { who ->
            Box(Modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
                com.eumeter.look.EuChip(
                    text = "Merged with $who's edits · both kept in history",
                    onDismiss = { mergedFlash = null },
                    onText = { mergedFlash = null },
                )
            }
        }
        // Two readings of the same lines — a normal decision, not an error,
        // so it wears the same neutral surface as everything else and offers
        // the ordinary answers directly.
        //
        // ONE BANNER, HOWEVER MANY FORKS. Rendering one banner per fork let
        // a pile-up (exactly what the old wipe bug manufactured) stack
        // banners until the editor itself was pushed off the screen — the
        // note held hostage by questions about itself. Any single answer
        // here lists EVERY buried tip as a parent, so one click settles
        // them all; the count just says so honestly.
        if (picking == null) buried.filter { it.optString("uid") !in dismissedForks }.take(1).forEach { fork ->
            val forkText = fork.strOrNull("valueText") ?: ""
            val forkUid = fork.optString("uid")
            val forkBase = remember(forkUid, versions.size) { baseTextFor(forkUid) }
            val mineWho = store.displayNameFor(head?.strOrNull("writerId"))
            val forkWho = store.displayNameFor(fork.strOrNull("writerId"))
            // THE TWO SIDES, NAMED SO THEY CAN BE TOLD APART (Jim,
            // 2026-11-22: "keep model1 or keep model1 … useless buttons"):
            // when each was written, which is newer, what each changed; the
            // device once when one wrote both (ui-core VersionSides).
            val forkLabels = remember(forkUid, head?.optString("uid"), current, forkBase) {
                val t = System.currentTimeMillis()
                com.eumeter.ui.note.VersionSides.of(
                    com.eumeter.ui.note.VersionSides.Side(mineWho, head?.timestampMs?.takeIf { it > 0L }, head?.strOrNull("writerId")),
                    com.eumeter.ui.note.VersionSides.Side(forkWho, fork.timestampMs.takeIf { it > 0L }, fork.strOrNull("writerId")),
                    t, java.time.ZoneId.systemDefault(),
                    forkBase?.let {
                        com.eumeter.app.domain.sync.TextPieces.summarize(
                            com.eumeter.app.domain.sync.TextPieces.threeWay(it, current, forkText),
                        )
                    },
                )
            }
            // WHAT THE OTHER VERSION DOES, in words. The old banner showed
            // 240 characters of it — a reader could not tell whether it
            // added a paragraph or deleted the note (2026-09-21).
            val forkSummary = remember(forkUid, current, forkBase) {
                if (forkBase == null) "" else com.eumeter.app.domain.sync.TextPieces.describeTheirs(
                    com.eumeter.app.domain.sync.TextPieces.summarize(
                        com.eumeter.app.domain.sync.TextPieces.threeWay(forkBase, current, forkText),
                    ),
                )
            }
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                shape = EuShapes.Card,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            ) {
                Column(Modifier.padding(12.dp)) {
                    // ✕ — put the question aside for now; the note is not
                    // held hostage by it (Jim). It comes back with the
                    // next fork, and the record is unchanged either way.
                    Row(Modifier.fillMaxWidth()) {
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { dismissedForks = dismissedForks + forkUid }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Outlined.Close, contentDescription = "Dismiss", modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Text(
                        buildString {
                            append("Two versions of this note. ")
                            forkLabels.sameDevice?.let { append(it); append(' ') }
                            append("Shown: ${forkLabels.mine.noun}. The other: ${forkLabels.theirs.noun}")
                            if (forkSummary.isNotBlank()) append(" (it $forkSummary)")
                            if (buried.size > 1) {
                                append(", and ${buried.size - 1} more; one choice settles them all")
                            }
                            append(". ")
                            forkLabels.deltaLine.takeIf { it.isNotEmpty() }?.let { append(it); append(' ') }
                            append("The parts that don't clash merge on their own; ")
                            append("the rest is yours to pick. Both versions stay in history.")
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        forkText.take(240),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    Row(
                        // the labels carry times now: the row scrolls rather than push a button off
                        Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement
                            .spacedBy(6.dp),
                    ) {
                        // EVERY CHOICE COMMITS. These used to only edit the
                        // text field; the banner is derived from the record,
                        // so it stood there unchanged after any of them —
                        // the user's decision visibly went nowhere, and the
                        // note stayed hostage to a question already answered.
                        // "Keep mine" was also simply missing: the commonest
                        // answer — my text is right, settle it — had no
                        // button at all.
                        // PICK, don't paste — and FIRST, the default
                        // answer (Jim, 2026-10-09: "always default to
                        // pick what to keep. Always."). Writing both
                        // versions into the note leaves merge bookkeeping
                        // sitting in the user's prose for them to delete by
                        // hand. The picker offers each side's lines as a
                        // tick and writes only what was kept.
                        FilledTonalButton(onClick = {
                            picking = Picking(
                                theirs = forkText,
                                base = forkBase, labels = forkLabels,
                                mineIsSelf = head?.strOrNull("writerId") == store.writerId,
                                theirsIsSelf = fork.strOrNull("writerId") == store.writerId,
                            )
                        }) { EuLabel("Pick what to keep") }
                        TextButton(onClick = {
                            resolveWith(docNow())
                        }) { EuLabel(forkLabels.mine.keep) }
                        TextButton(onClick = {
                            history.recordEdit(field)
                            setDoc(forkText)
                            resolveWith(forkText)
                        }) { EuLabel(forkLabels.theirs.keep) }
                    }
                }
            }
        }

        // ── Top row: the METRIC NAME, then the phone's own actions in the
        // phone's own order.
        //
        // The name goes here, on ONE line with dots, exactly as the phone
        // draws it. The list on the left does show which note is open, but
        // that list can be collapsed — and is, automatically, whenever a
        // home panel opened this note — so leaning on it left the editor
        // with nothing naming the thing being written.
        //
        // RENAME IN PLACE: the name is shown here, so this is where a hand
        // goes to change it (Jim). Click the name, type, Enter — Escape
        // or clicking away leaves it as it was. The rename is the metric's
        // own name, so the list, every panel and the phone all follow.
        var renaming by remember(metric.rowUid) { mutableStateOf(false) }
        var renameField by remember(metric.rowUid) { mutableStateOf(TextFieldValue("")) }
        val renameFocus = remember { androidx.compose.ui.focus.FocusRequester() }
        com.eumeter.ui.LocalDismissHandler.current.Register(renaming) { renaming = false }
        fun commitRename() {
            val trimmed = renameField.text.trim()
            if (trimmed.isNotEmpty() && trimmed != metric.metricLabel()) {
                // THE one rename (CabinetOps.renameNote): name, displayName
                // along with it, and the untitled/auto-name marks OFF. This
                // used to write the name alone — so a compose-button note
                // named here was still "untitled" on the way out, and
                // finishUntitled renamed it from its first line (Jim,
                // 2026-11-06).
                com.eumeter.desktop.store.CabinetOps.renameNote(store, metric.rowUid, trimmed)
            }
            renaming = false
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            if (renaming) {
                var hadFocus by remember { mutableStateOf(false) }
                BasicTextField(
                    value = renameField,
                    onValueChange = { renameField = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.titleMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                        .focusRequester(renameFocus)
                        .onFocusChanged {
                            if (it.isFocused) hadFocus = true
                            else if (hadFocus && renaming) commitRename()
                        }
                        .onEnterKey { commitRename() },
                )
                LaunchedEffect(Unit) { renameFocus.requestFocus() }
            } else {
                // titleMedium, not titleLarge: this is the pane's name plate,
                // not the document's heading, and at 22sp it dwarfed the
                // writing under it (Jim: "way too big"). The entry's own
                // title below keeps the larger size.
                Text(
                    metric.metricLabel(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                        .handCursor()
                        .clickable {
                            val name = metric.metricLabel()
                            renameField = TextFieldValue(
                                name,
                                selection = androidx.compose.ui.text.TextRange(0, name.length),
                            )
                            renaming = true
                        },
                )
            }
            // FILE IN…: where the note lives, only when asked (Jim: a chip
            // under the title was bulky, both apps). The picker names the
            // current place; a loose note's icon is tinted.
            val filing = remember(storeRev, metric.rowUid) {
                com.eumeter.desktop.store.CabinetOps.filingLabel(store, metric)
            }
            var showFileIn by remember(metric.rowUid) { mutableStateOf(false) }
            var fileNote by remember(metric.rowUid) { mutableStateOf<String?>(null) }
            if (showFileIn) {
                val onFiled = { where: String? ->
                    fileNote = if (where != null) "Filed in $where" else "Couldn't file the note"
                    showFileIn = false
                }
                com.eumeter.ui.cabinet.WindowDestinationDialog(
                    title = "File in\u2026",
                    destinations = com.eumeter.desktop.store.CabinetOps.fileDestinations(
                        store, com.eumeter.desktop.store.CabinetOps.drawerUidOf(metric),
                    ),
                    blurb = "Now in ${filing.text}. Its tile moves with it; any windows stay where they are.",
                    newDrawerHint = "name a cabinet to make",
                    onPick = { d -> onFiled(com.eumeter.desktop.store.CabinetOps.fileAt(store, metric.rowUid, d.key)) },
                    onPickNewDrawer = { parent, name ->
                        onFiled(com.eumeter.desktop.store.CabinetOps.fileAt(store, metric.rowUid, parent.key, name))
                    },
                    onRename = if (runCatching {
                            org.json.JSONObject(metric.strOrNull("config") ?: "{}").optBoolean("untitled", false)
                        }.getOrDefault(false)
                    ) { name -> com.eumeter.desktop.store.CabinetOps.renameNote(store, metric.rowUid, name) } else null,
                    onDismiss = { showFileIn = false },
                )
            }
            // HOVER NAMES THE ICON (LabelTooltip): the phone's long-press
            // label, the same strings, so the row explains itself on both.
            LabelTooltip("File in\u2026") {
                IconButton(onClick = { showFileIn = true }, modifier = Modifier.size(HEADER_BUTTON).handCursor()) {
                    Icon(
                        Icons.Outlined.FolderOpen,
                        contentDescription = "File in\u2026",
                        tint = if (filing.loose) MaterialTheme.colorScheme.tertiary
                               else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(HEADER_ICON),
                    )
                }
            }
            fileNote?.let { note ->
                SelectionContainer {
                    Text(
                        note, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clickable { fileNote = null },
                    )
                }
            }
            // Add a window: another panel onto this note, wherever you like
            // (the phone's OpenInNew in the same row).
            LabelTooltip("Add a window") {
                IconButton(onClick = { showAddWindow = true }, modifier = Modifier.size(HEADER_BUTTON).handCursor()) {
                    Icon(
                        Icons.AutoMirrored.Outlined.OpenInNew,
                        contentDescription = "Add a window",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(HEADER_ICON),
                    )
                }
            }
            if (showAddWindow) {
                val drawers = com.eumeter.desktop.store.CabinetOps.drawersLive(store)
                // The record's tree: home, then its cabinets with their
                // drawers linked beneath (parentKey) — the picker folds them.
                val destinations = buildList {
                    add(com.eumeter.ui.cabinet.WindowDestination(
                        "home", if (store.roomMode) "This room's home" else "Home",
                        if (store.roomMode) "" else "the main home screen",
                    ))
                    drawers.sortedBy { it.optString("name").lowercase() }.forEach { d ->
                        add(com.eumeter.ui.cabinet.WindowDestination(
                            "drawer:" + d.optString("uid"), d.optString("name"),
                            "cabinet",
                            parentKey = d.strOrNull("parentUid")?.let { "drawer:$it" },
                        ))
                    }
                    if (!store.roomMode) {
                        // Rooms where their doors stand on home — each under
                        // the room it is inside (parentKey; the picker folds
                        // them), then page, row, column — never A–Z. The
                        // shared order (roomsInDoorOrder) the Rooms tab and
                        // the phone use.
                        val roomRows = store.rows(T.ROOMS).filter { it.isLive && !it.optBoolean("isArchived") }
                        val liveUids = roomRows.map { it.optString("uid") }.toSet()
                        val uidById = com.eumeter.desktop.store.RoomDoors.roomUidById(store)
                        com.eumeter.ui.room.roomsInDoorOrder(
                            rooms = roomRows,
                            keyOf = { it.optString("uid") },
                            parentOf = { it.strOrNull("parentRoomUid")?.ifBlank { null } },
                            nameOf = { it.optString("name") },
                            doors = com.eumeter.desktop.store.RoomDoors.spotsIn(
                                com.eumeter.desktop.store.RoomDoors.mainLayout(store), null, uidById,
                            ),
                        ).forEach { (r, _) ->
                            add(com.eumeter.ui.cabinet.WindowDestination(
                                "room:" + r.optString("uid"), r.optString("name"),
                                "room: a window from the room; the note stays in your personal record",
                                parentKey = r.strOrNull("parentRoomUid")?.takeIf { it in liveUids }?.let { "room:$it" },
                            ))
                        }
                    }
                }
                com.eumeter.ui.cabinet.WindowDestinationDialog(
                    title = "Add a window",
                    destinations = destinations,
                    onPick = { d ->
                        val uid = metric.optString("uid")
                        val id = metric.lngOrNull("id")
                        val ok = when {
                            d.key == "home" -> com.eumeter.desktop.store.PanelOps.addPanelForMetric(store, uid, id)
                            d.key.startsWith("drawer:") ->
                                com.eumeter.desktop.store.PanelOps.addPanelForMetric(
                                    store, uid, id, drawerUid = d.key.removePrefix("drawer:"),
                                )
                            d.key.startsWith("room:") -> {
                                val rs = onResolveRoomStore(d.key.removePrefix("room:"), d.label)
                                rs != null && com.eumeter.desktop.store.PanelOps.addPanelForMetric(
                                    rs, uid, id, displayConfig = "{\"superRoom\":true}",
                                )
                            }
                            else -> false
                        }
                        windowNote = if (ok) "Window added to ${d.label}" else "Couldn't add the window"
                        showAddWindow = false
                    },
                    onDismiss = { showAddWindow = false },
                )
            }
            windowNote?.let { note ->
                SelectionContainer {
                    Text(
                        note, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clickable { windowNote = null },
                    )
                }
            }
            // It's all logged anyway — let the user see it from here.
            LabelTooltip("History") {
                IconButton(onClick = { showHistory = true }, modifier = Modifier.size(HEADER_BUTTON).handCursor()) {
                    Icon(
                        Icons.Outlined.History,
                        contentDescription = "History",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(HEADER_ICON),
                    )
                }
            }
            LabelTooltip("Add page") {
                IconButton(onClick = { showAddPage = true }, modifier = Modifier.size(HEADER_BUTTON).handCursor()) {
                    Icon(Icons.Outlined.Add, contentDescription = "Add page",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(HEADER_ICON))
                }
            }
            LabelTooltip(if (showSource) "Rendered view" else "View source") {
                IconButton(onClick = { showSource = !showSource }, modifier = Modifier.size(HEADER_BUTTON).handCursor()) {
                    Icon(
                        Icons.Outlined.DataObject,
                        contentDescription = if (showSource) "Rendered view" else "View source",
                        tint = if (showSource) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(HEADER_ICON),
                    )
                }
            }
            // Submit: a quiet icon in this row — an occasional act that must
            // not shout over the writing.
            // Submit first, then Save — the phone's order, with Save LAST
            // at the far right where the eye ends up and the hand expects
            // it. Submit stays a quiet icon beside it.
            if (metric.optString("inputType") == "NOTE") {
                LabelTooltip("Submit") {
                    IconButton(onClick = { showSubmit = true }, modifier = Modifier.size(HEADER_BUTTON).handCursor()) {
                        Icon(
                            Icons.AutoMirrored.Outlined.Send,
                            contentDescription = "Submit",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(HEADER_ICON),
                        )
                    }
                }
            }
            // A press ANSWERS. "Saved ✓" for a moment after each save —
            // a save button that changes nothing on screen reads as dead,
            // and next to an editor that once ate text, dead-looking is
            // indistinguishable from broken.
            var savedFlash by remember(metric.rowUid) { mutableStateOf(false) }
            LaunchedEffect(savedFlashAt) {
                if (savedFlashAt > 0L) {
                    savedFlash = true
                    kotlinx.coroutines.delay(1500)
                    savedFlash = false
                }
            }
            // DISCARD, for an untitled note: the explicit way out for the
            // nervous (Jim). Leaving it empty already discards; this does
            // it on purpose, text or not.
            val untitled = remember(metric.rowUid, storeRev) {
                runCatching { JSONObject(metric.optString("config").ifBlank { "{}" }).optBoolean("untitled", false) }.getOrDefault(false)
            }
            // A red bin, not a word — the phone's Discard, ported: the label
            // was the child that squashed Save in a narrow window; the icon
            // says the same thing and names itself on hover.
            // DELETE, for every other note (Jim, 2026-10-26: "nowhere can I
            // just press delete"): asks, then archives — every word and
            // version kept, back from Manage › Archived (Ops.removePanelsOf +
            // setMetricArchived, the phone's ArchiveNoteUseCase).
            var askDelete by remember(metric.rowUid) { mutableStateOf(false) }
            if (!untitled) {
                LabelTooltip("Delete\u2026") {
                    IconButton(onClick = { askDelete = true }, modifier = Modifier.size(HEADER_BUTTON).handCursor()) {
                        Icon(
                            Icons.Outlined.Delete,
                            contentDescription = "Delete\u2026",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(HEADER_ICON),
                        )
                    }
                }
            }
            if (askDelete) {
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { askDelete = false },
                    title = { Text("Delete \u201C${metric.metricLabel()}\u201D?") },
                    text = { Text("It goes to the archive: every word and every version is kept, and Manage \u203A Archived brings it back to where it was.") },
                    confirmButton = {
                        androidx.compose.material3.TextButton(onClick = {
                            askDelete = false
                            // Typed text is already durable (the editor saves at once).
                            discarded = true
                            Ops.removePanelsOf(store, metric.rowUid)
                            Ops.setMetricArchived(store, metric, true)
                            onDiscarded()
                        }, modifier = Modifier.handCursor()) { Text("Delete", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
                    },
                    dismissButton = {
                        androidx.compose.material3.TextButton(onClick = { askDelete = false }, modifier = Modifier.handCursor()) { EuLabel("Cancel") }
                    },
                )
            }
            // WITH WORDS IN IT, the bin asks first (the phone's ask): a
            // mis-click must not lose the words. An empty one goes at once.
            var askDiscard by remember(metric.rowUid) { mutableStateOf(false) }
            val discardNow = {
                discarded = true
                Ops.deleteMetricPermanently(store, metric)
                onDiscarded()
            }
            if (askDiscard) {
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { askDiscard = false },
                    title = { Text("Discard this note?") },
                    text = { Text("What you wrote here is not kept anywhere else.") },
                    confirmButton = {
                        androidx.compose.material3.TextButton(onClick = { askDiscard = false; discardNow() }, modifier = Modifier.handCursor()) {
                            Text("Discard", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                    },
                    dismissButton = {
                        androidx.compose.material3.TextButton(onClick = { askDiscard = false }, modifier = Modifier.handCursor()) { EuLabel("Keep writing") }
                    },
                )
            }
            if (untitled) {
                LabelTooltip("Discard") {
                    IconButton(
                        onClick = {
                            if (field.text.isNotBlank()) askDiscard = true else discardNow()
                        },
                        modifier = Modifier.size(HEADER_BUTTON).handCursor(),
                    ) {
                        Icon(
                            Icons.Outlined.Delete,
                            contentDescription = "Discard",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(HEADER_ICON),
                        )
                    }
                }
            }
            LabelTooltip("Save") {
            TextButton(enabled = canSave || savedFlash, onClick = { saveByHand(); onSavedByHand() }) {
                Text(
                    if (savedFlash) "Saved ✓" else "Save",
                    // NEVER wraps. A narrow window used to squeeze this
                    // label into a vertical letter-stack; a button losing
                    // width should lose width, not grow downward. The
                    // metric name beside it owns all the shrinking (weight
                    // + ellipsis).
                    maxLines = 1,
                    softWrap = false,
                    color = if (savedFlash) MaterialTheme.colorScheme.primary
                    else androidx.compose.ui.graphics.Color.Unspecified,
                )
            }
            }
            // No "Ctrl+S saves" hint. The Save button is right there, and a
            // permanent reminder of a shortcut the user already knows is
            // just chrome sitting on the writing. Settings still lists every
            // shortcut for the once you want to look one up.
        }
        // THE SCREEN IS THE NOTE (Jim: it should not feel like typing
        // into a narrow box). An OutlinedTextField draws a border and a
        // floating label around the writing, which frames it as one small
        // field on a page of other controls — the opposite of the phone,
        // where the document simply fills what is left.
        //
        // A BasicTextField with no decoration does the same job: the text
        // starts at the top-left of the remaining space and grows into all
        // of it.
        // ── Page tabs (only shown when multiple pages exist) — the phone's.
        // Switching pages persists pending edits: autosave, no ceremony.
        if (pages.size > 1) {
            androidx.compose.material3.ScrollableTabRow(
                selectedTabIndex = selectedPage.coerceIn(0, pages.lastIndex),
                edgePadding = 0.dp,
            ) {
                pages.forEachIndexed { idx, page ->
                    androidx.compose.material3.Tab(
                        selected = idx == selectedPage,
                        onClick = {
                            if (idx == selectedPage) return@Tab
                            pages = pages.mapIndexed { i, p ->
                                if (i == selectedPage) p.copy(content = field.text) else p
                            }
                            if (dirty) doSave()
                            selectedPage = idx
                            field = TextFieldValue(pages[idx].content)
                        },
                        text = {
                            Text(
                                page.name.ifBlank { metric.metricLabel() },
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        },
                        modifier = Modifier.handCursor(),
                    )
                }
            }
        }
        // ── Period tags (toolbar button) — the phone's picker and its words.
        if (showTagPicker) {
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                TagField(
                    value = periodTags.orEmpty(),
                    onValueChange = { v ->
                        periodTags = v.takeIf { it.isNotBlank() }
                        tagsDirty = true
                    },
                    known = store.tags(),
                    onCreateTag = { store.addTag(it) },
                )
                Text(
                    "Tags ride this period's note: they log with it at the next reset, then clear.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                )
            }
        }
        val viewportHolder = remember { mutableStateOf(0) }
        // REVIEWING A FORK: the note itself with the changes shown in it —
        // green added, red removed, amber rewritten, undo/redo on each —
        // in the editor's place, at the editor's width. The phone's view,
        // shared (MergeReviewView).
        val review = picking
        if (review != null) {
            var reviewPieces by remember(review) {
                mutableStateOf(
                    com.eumeter.app.domain.sync.TextPieces.best(
                        review.base, review.mine ?: field.text, review.theirs,
                    ),
                )
            }
            com.eumeter.ui.note.MergeReviewView(
                pieces = reviewPieces,
                threeWay = review.base != null,
                labels = review.labels,
                mineIsSelf = review.mineIsSelf,
                theirsIsSelf = review.theirsIsSelf,
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    lineHeight = androidx.compose.ui.unit.TextUnit.Unspecified,
                    letterSpacing = 0.sp,
                ),
                onAccept = { reviewPieces = com.eumeter.app.domain.sync.TextPieces.accept(reviewPieces, it) },
                onReject = { reviewPieces = com.eumeter.app.domain.sync.TextPieces.reject(reviewPieces, it) },
                onReopen = { reviewPieces = com.eumeter.app.domain.sync.TextPieces.unresolve(reviewPieces, it) },
                onEdit = { i, t -> reviewPieces = com.eumeter.app.domain.sync.TextPieces.edit(reviewPieces, i, t) },
                onAcceptAll = { reviewPieces = com.eumeter.app.domain.sync.TextPieces.keepMerged(reviewPieces) },
                onKeepEverything = { reviewPieces = com.eumeter.app.domain.sync.TextPieces.keepEverything(reviewPieces) },
                onOnlyMine = {
                    reviewPieces = com.eumeter.app.domain.sync.TextPieces.keepOnly(
                        reviewPieces, com.eumeter.app.domain.sync.TextPieces.Side.MINE,
                    )
                },
                onOnlyTheirs = {
                    reviewPieces = com.eumeter.app.domain.sync.TextPieces.keepOnly(
                        reviewPieces, com.eumeter.app.domain.sync.TextPieces.Side.THEIRS,
                    )
                },
                onDone = {
                    val chosen = com.eumeter.app.domain.sync.TextPieces.apply(reviewPieces)
                    history.recordEdit(field)
                    setDoc(chosen)
                    picking = null
                    // The review IS the answer — write it. Leaving it as an
                    // unsaved edit kept the conflict banner standing over a
                    // question the user had just finished answering.
                    resolveWith(chosen)
                },
                onCancel = { picking = null },
                modifier = Modifier.fillMaxWidth().widthIn(max = EDITOR_MEASURE).weight(1f),
            )
        } else Box(
            Modifier.fillMaxWidth().weight(1f)
                .onGloballyPositioned { viewportHolder.value = it.size.height },
        ) {
            val editorScroll = rememberScrollState()
            // Caret-follow bookkeeping: where the text field sits inside the
            // scrolled column, how tall the viewport is, and where the caret
            // is on the page. Together they answer the only question that
            // matters while typing: is the line being written on screen?
            val viewportH = viewportHolder.value
            var fieldTopInContent by remember { mutableStateOf(0f) }
            var editorFocused by remember { mutableStateOf(false) }
            // The rendered document's offset mapping — shared by the
            // transformation (writer) and the caret-follow (reader).
            val renderedRef = remember { com.eumeter.ui.note.RenderedMarkdownRef() }
            // A click whose layout answer is one line too far (caretOffsetForTap):
            // (where the field will put the caret → where it belongs).
            var pendingCaretFix by remember(metric.rowUid) { mutableStateOf<Pair<Int, Int>?>(null) }
            var layoutResult by remember {
                mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null)
            }
            // A SCROLLBAR, draggable — how long the note is, and a way to
            // get to the top or bottom in one pull (Jim). Above the
            // column in z so its thumb wins the pointer over the dead-space
            // click handler below.
            androidx.compose.foundation.VerticalScrollbar(
                adapter = androidx.compose.foundation.rememberScrollbarAdapter(editorScroll),
                modifier = Modifier.align(Alignment.CenterEnd)
                    .fillMaxHeight().zIndex(1f),
            )
            // OPENING A NOTE STARTS WRITING, as on the phone — but WHERE
            // YOU LEFT OFF. A note opened fresh on this machine lands at
            // the end (the usual place to continue); one opened here before
            // lands where the caret last stood, scrolled to where you were
            // reading. Both are remembered per note, on this device only
            // (a caret is a view, like a fold — never synced).
            //
            // ONCE PER OPEN, and SAVEABLE. `pinned` used to be a plain
            // remember, so every tab switch threw it away and this effect
            // re-ran on the way back: the caret you had carefully placed
            // was yanked to the end and the page scrolled to the bottom on
            // EVERY switch between tabs or notes (Jim). Saveable state
            // survives the switch, so the jump happens once — on opening.
            val editorFocus = editorFocusRequester
            // FOCUS COMES BACK BY ITSELF. Not saveable, so it runs on every
            // entry: coming back from another tab (Ctrl+Tab included) the
            // caret was simply gone and typing went nowhere; the same after
            // the list chevron took the focus. Focus only — the caret, the
            // selection and the scroll stay exactly where they were.
            androidx.compose.runtime.LaunchedEffect(refocusKey) {
                androidx.compose.runtime.withFrameNanos { }
                runCatching { editorFocus.requestFocus() }
            }
            var pinned by androidx.compose.runtime.saveable.rememberSaveable(metric.rowUid, selectedPage) {
                mutableStateOf(false)
            }
            androidx.compose.runtime.LaunchedEffect(metric.rowUid, selectedPage) {
                if (pinned) return@LaunchedEffect
                pinned = true
                val remembered = com.eumeter.desktop.store.Prefs.noteCaret(spotKey(selectedPage))
                // Landing is not reaching: a caret that would fall inside a
                // fold lands on the fold's line, and the fold stays shut.
                val caret = com.eumeter.ui.note.caretClearOfFolds(
                    field.text,
                    remembered?.first?.coerceIn(0, field.text.length) ?: field.text.length,
                    foldedKeys,
                )
                field = field.copy(selection = androidx.compose.ui.text.TextRange(caret))
                runCatching { editorFocus.requestFocus() }
                if (field.text.isEmpty()) return@LaunchedEffect
                // The field lays out AFTER this effect first runs, so its
                // scroll range is still 0 here. Follow the range until it
                // settles rather than scrolling once into nothing.
                var lastMax = -1
                var stable = 0
                while (stable < 3) {
                    androidx.compose.runtime.withFrameMillis { }
                    if (editorScroll.maxValue != lastMax) {
                        lastMax = editorScroll.maxValue
                        stable = 0
                    } else {
                        stable++
                    }
                    val target = remembered?.second?.coerceIn(0, editorScroll.maxValue)
                        ?: editorScroll.maxValue
                    editorScroll.scrollTo(target)
                }
            }
            // Remember where the caret and the page are, a beat after they
            // settle — so the next open of this note lands here.
            // EACH PAGE ITS OWN PLACE (Jim, 2026-11-27: "jumping between tabs … jumps between scroll levels"):
            // one place per note meant page B's spot was where page A had been read, so A→B→A landed wherever B
            // was left. The page's spot is kept as it moves and written down the moment the page is left.
            val spotNow = remember(metric.rowUid) { IntArray(3) { -1 } }
            androidx.compose.runtime.LaunchedEffect(field.selection, editorScroll.value) {
                if (!pinned) return@LaunchedEffect
                spotNow[0] = selectedPage; spotNow[1] = field.selection.end; spotNow[2] = editorScroll.value
                kotlinx.coroutines.delay(400)
                com.eumeter.desktop.store.Prefs.setNoteCaret(
                    spotKey(selectedPage), field.selection.end, editorScroll.value,
                )
            }
            androidx.compose.runtime.DisposableEffect(metric.rowUid, selectedPage) {
                val page = selectedPage
                onDispose {
                    if (spotNow[0] == page) com.eumeter.desktop.store.Prefs.setNoteCaret(spotKey(page), spotNow[1], spotNow[2])
                }
            }
            // ONE SCROLLING PAGE: the title bar and the writing scroll
            // together, like a document. The title used to sit OUTSIDE the
            // scroll, permanently pinned — "follows you down and takes up
            // space" — when its place is the top of the page you scroll
            // back up to.
            //
            // DEAD SPACE WRITES (Jim). Only the text's own lines accepted
            // a click; the emptiness below a short note — and the breathing
            // room after a long one — swallowed it, so getting from the
            // title into the body meant hitting a line exactly. A click that
            // no field claims now means the obvious thing: caret to the end
            // of the note, ready to continue. (Clicks ON the text still
            // place the caret where they land — the field consumes those
            // before this handler ever sees them.)
            // GATED ON LANDING BELOW THE TEXT. This used to be a plain
            // clickable over the whole page, which also caught the ragged
            // right edge of wrapped lines and the margins beside the text —
            // a near-miss click teleported the caret to the bottom (part of
            // the jumps-to-end bug). Only the emptiness below the last
            // rendered line means "caret to the end".
            Column(
                Modifier
                    .fillMaxSize()
                    // A lane for the scrollbar: it overlays the right edge,
                    // and with the text allowed to run underneath it the
                    // thumb sat on the last character of a line whenever the
                    // window was narrow enough for the column to reach the
                    // edge (Jim). Content stops short of it instead.
                    .padding(end = 14.dp)
                    .verticalScroll(editorScroll)
                    .pointerInput(Unit) {
                        detectTapGestures { pos ->
                            val textBottom = fieldTopInContent + 4.dp.toPx() +
                                (layoutResult?.size?.height ?: 0)
                            if (pos.y > textBottom) {
                                field = field.copy(
                                    selection = androidx.compose.ui.text.TextRange(field.text.length),
                                )
                                runCatching { editorFocus.requestFocus() }
                            }
                        }
                    },
                // LEFT-ALIGNED UNDER THE HEADER. Centring the writing column
                // left a wide empty band on the left of every wide window,
                // with the note's name up in the corner and its text starting
                // a hand-span to the right of it (Jim: "a thick black bar
                // of dead space"). The measure cap still bounds the line.
                horizontalAlignment = Alignment.Start,
            ) {
                // The entry's TITLE — the top of the document. A per-entry
                // name (logged with every version, fresh after reset or
                // submit), on a barely-raised surface so it reads as
                // somewhere you may type without shouting about an option
                // most sittings never use. Phone parity: titleLarge
                // SemiBold, the same prominence the phone gives it.
                // QUIET SPACE, the phone's own treatment (NoteEditorScreen):
                // no surface, no colour, no border — just somewhere a title
                // can be typed. The raised bar it used to wear popped out of
                // the page and read as chrome demanding attention, when the
                // whole point is that most sittings ignore it.
                // A READABLE MEASURE. The writing ran the full window —
                // 200+ characters of prose edge to edge — which no desktop
                // editor does: Obsidian caps and centres its writing column,
                // and that cap is much of why its dark editor feels calm
                // where this one read as "off". Same type, same colours;
                // the line length was the tell. Title and body share the
                // cap so they stay one document.
                BasicTextField(
                    value = title,
                    onValueChange = { title = it; userEdited = true },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.titleLarge.copy(
                        color = com.eumeter.ui.theme.noteInkColor(),
                        fontWeight = FontWeight.SemiBold,
                        // Scaled with the body: the desktop body is 15sp to
                        // the phone's 16, and the title follows it down. The
                        // line height follows the size — titleLarge's 28sp
                        // line made this one row the tallest thing on the
                        // page (Jim: "fairly tall still").
                        fontSize = 17.sp,
                        lineHeight = 22.sp,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .widthIn(max = EDITOR_MEASURE)
                        .fillMaxWidth()
                        .padding(top = 2.dp, bottom = 2.dp),
                )
                // THE PHONE'S RENDERING, verbatim: markdown draws live, and
                // the line the caret is on shows its raw syntax (the
                // Obsidian-style reveal) — only while the selection is
                // collapsed, so a drag never has glyphs move underneath it.
                // The top-bar source toggle switches to plain highlighted
                // source. Desktop showed raw markdown for everything, and
                // its toggle did nothing.
                val colors = MaterialTheme.colorScheme
                // The reveal follows the SELECTION SPAN, not just a collapsed
                // caret. The old `selection.collapsed` guard meant the first
                // shift+arrow of a selection dropped the reveal entirely —
                // every line snapped from raw back to pretty in the same
                // frame the selection was extending, and the changed offsets
                // (bullets render shorter than their source) stalled the
                // walk a few characters into the line (Jim). Revealing
                // every line the selection touches keeps those offsets
                // identity-mapped for the whole gesture — the stable choice
                // the original "no glyphs moving underneath a drag" comment
                // was aiming for.
                val revealRange: IntRange? =
                    if (editorFocused && !showSource) {
                        val t = field.text
                        val sel = field.selection
                        val start = if (sel.min == 0) 0 else t.lastIndexOf('\n', sel.min - 1) + 1
                        val end = t.indexOf('\n', sel.max).let { if (it == -1) t.length else it }
                        start..end
                    } else null
                val caretRange: IntRange? = field.selection.let { it.min..it.max }
                val editorTextStyle = MaterialTheme.typography.bodyLarge.copy(
                    color = com.eumeter.ui.theme.noteInkColor(),
                    // Settings › Notes › text size. 15sp by default: Material's
                    // 16 read slightly large at monitor distance (Jim).
                    fontSize = com.eumeter.desktop.store.Prefs.noteTextSize().sp,
                    // The phone's rule, verbatim: per-line height follows
                    // the font (headings render large in place); the fixed
                    // paragraph lineHeight was squeezing every line — the
                    // subtle "something is off" of this editor (Jim).
                    lineHeight = androidx.compose.ui.unit.TextUnit.Unspecified,
                    // Tracking ZERO. Material's +0.5sp body tracking is a
                    // small-screen legibility device the phone rightly
                    // inherits; at monitor distance it spaces the words
                    // apart and reads loose — part of the "cartoony"
                    // impression. Desktop prose (Obsidian included)
                    // tracks at zero.
                    letterSpacing = 0.sp,
                )
                // HANGING INDENTS need the width of each line's prefix in
                // the font actually on screen — measured once per distinct
                // prefix (a handful per document) and cached for the style.
                val density = androidx.compose.ui.platform.LocalDensity.current
                val measurer = androidx.compose.ui.text.rememberTextMeasurer()
                val prefixCache = remember(editorTextStyle, density) {
                    HashMap<androidx.compose.ui.text.AnnotatedString, Float>()
                }
                val prefixWidthSp: (androidx.compose.ui.text.AnnotatedString) -> Float =
                    remember(prefixCache) {
                        { prefix ->
                            prefixCache.getOrPut(prefix) {
                                with(density) {
                                    measurer.measure(prefix, editorTextStyle, softWrap = false)
                                        .size.width.toSp().value
                                }
                            }
                        }
                    }
                // The fold arrow under the pointer, if any (its key) — and
                // whether a link is under it.
                var hoverFold by remember(metric.rowUid) { mutableStateOf<String?>(null) }
                var hoverLink by remember(metric.rowUid) { mutableStateOf(false) }
                /** The link under [pos], in the field's coordinates — the
                 *  pointer must be ON the line's text, not out past its end. */
                fun linkAt(pos: androidx.compose.ui.geometry.Offset): com.eumeter.ui.note.LinkHit? {
                    val rendered = renderedRef.value ?: return null
                    val layout = layoutResult ?: return null
                    if (pos.y < 0f || pos.y > layout.size.height) return null
                    val line = layout.getLineForVerticalPosition(pos.y)
                    if (pos.x > layout.getLineRight(line) + 2f || pos.x < layout.getLineLeft(line) - 2f) return null
                    val at = layout.getOffsetForPosition(pos)
                    return rendered.links.firstOrNull { at >= it.transStart && at < it.transEnd }
                }
                val foldSlackPx = with(density) { 8.dp.toPx() }
                /** The fold whose target (arrow, indent, bullet — everything
                 *  left of the prose) covers [pos], in the field's coordinates. */
                fun foldAt(pos: androidx.compose.ui.geometry.Offset): com.eumeter.ui.note.FoldHit? {
                    val rendered = renderedRef.value ?: return null
                    val layout = layoutResult ?: return null
                    if (pos.y < 0f || pos.y > layout.size.height) return null
                    val len = layout.layoutInput.text.length
                    val line = layout.getLineForVerticalPosition(pos.y)
                    return rendered.folds.firstOrNull { f ->
                        f.transStart < len &&
                            layout.getLineForOffset(f.transStart) == line &&
                            pos.x <= layout.getHorizontalPosition(
                                rendered.mapping.originalToTransformed(f.origProseStart).coerceIn(0, len),
                                true,
                            ) + foldSlackPx
                    }
                }
                val transformation = remember(
                    showSource, revealRange, caretRange, foldedKeys, hoverFold, prefixWidthSp,
                    colors.primary, colors.onSurface, colors.surfaceVariant,
                ) {
                    if (showSource) {
                        renderedRef.value = null
                        com.eumeter.ui.note.MarkdownTransformation(
                            colors.primary, colors.onSurface, colors.surfaceVariant,
                        )
                    } else {
                        com.eumeter.ui.note.LiveMarkdownTransformation(
                            colors.primary, colors.onSurface, colors.surfaceVariant, revealRange,
                            // The caret itself: a line's bullet or checkbox
                            // reveals only when the caret is IN it, the way
                            // Obsidian does it.
                            caretRange = caretRange,
                            foldedKeys = foldedKeys,
                            hoveredFoldKey = hoverFold,
                            prefixWidthSp = prefixWidthSp,
                        ) { renderedRef.value = it }
                    }
                }
                androidx.compose.foundation.text.BasicTextField(
                    value = field,
                    visualTransformation = com.eumeter.ui.note.rememberFindHighlight(find, transformation) {
                        renderedRef.value?.links.orEmpty()
                    },
                    onValueChange = { rawNext ->
                        // Enter on a list line continues the list (and a second
                        // Enter ends it) — the phone's own editing behaviour,
                        // from the shared :ui-core helper. Typing "- [ ] " by
                        // hand for every task is exactly the friction it removes.
                        val next = com.eumeter.ui.note.autoContinueList(field, rawNext)
                        // Record the PREVIOUS state before it is replaced; the
                        // history coalesces bursts of typing into pause-sized
                        // steps itself.
                        // A KEYSTROKE, not a caret move: only a text change
                        // arms the autosave and the leave-save. This line was
                        // missing from v1.7 to now — the title field and the
                        // toolbar set the flag, the body did not — so typing in
                        // the body never saved by itself: leave the note and
                        // the words were gone (Jim, 2026-09-22; harness:
                        // EditorLeaveHarnessTest).
                        if (next.text != field.text) {
                            history.recordEdit(field); userEdited = true
                            emptiedOnPurpose = com.eumeter.ui.note.emptiedAllAtOnce(field, next)
                        }
                        val fix = pendingCaretFix
                        pendingCaretFix = null
                        field = if (fix != null && next.text == field.text &&
                            next.selection.collapsed && next.selection.start == fix.first
                        ) next.copy(selection = androidx.compose.ui.text.TextRange(fix.second)) else next
                    },
                    onTextLayout = { layoutResult = it },
                    textStyle = editorTextStyle,
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(
                        MaterialTheme.colorScheme.primary,
                    ),
                    modifier = Modifier
                        .widthIn(max = EDITOR_MEASURE)
                        .fillMaxWidth()
                        .focusRequester(editorFocus)
                        // THE PAGE SCROLLS ONLY WHEN THE CARET MOVES — never
                        // because the field asked. A focused text field asks
                        // its scrolling parent to bring its cursor into view
                        // on every relayout and focus change, and inside this
                        // page that request landed wrong: opening the list
                        // (a width change) or taking focus back dropped the
                        // caret's line to the bottom edge of the viewport
                        // (Jim: "my view is different now"). This responder
                        // sits between the field and the page and answers
                        // every such request with a rect that is already on
                        // screen, so the page stays put; the caret-follow
                        // effect below is the one thing that moves it.
                        .bringIntoViewResponder(
                            remember {
                                object : androidx.compose.foundation.relocation.BringIntoViewResponder {
                                    override fun calculateRectForParent(localRect: androidx.compose.ui.geometry.Rect): androidx.compose.ui.geometry.Rect {
                                        val visibleTop = editorScroll.value - fieldTopInContent
                                        return androidx.compose.ui.geometry.Rect(
                                            localRect.left, visibleTop + 1f, localRect.left + 1f, visibleTop + 2f,
                                        )
                                    }
                                    override suspend fun bringChildIntoView(localRect: () -> androidx.compose.ui.geometry.Rect?) {}
                                }
                            },
                        )
                        .onFocusChanged { editorFocused = it.isFocused }
                        .onGloballyPositioned { fieldTopInContent = it.positionInParent().y }
                        // ROOM TO BREATHE AT THE END (see below) — applied
                        // HERE, before the pointer handlers, so their
                        // positions are the text's own coordinates and a
                        // click's line is the line under the pointer, not
                        // the one 4dp above it.
                        .padding(top = 4.dp, bottom = 220.dp)
                        // CTRL+CLICK FOLLOWS A LINK. Plain clicking still
                        // places the caret — this is an editor, and a link
                        // that swallowed ordinary clicks would make its own
                        // line the one place you could not put the cursor.
                        // Ctrl+click is what every editor uses for exactly
                        // this, Obsidian included. Taken on the Initial pass
                        // so the field never sees it.
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val ev = awaitPointerEvent(
                                        androidx.compose.ui.input.pointer.PointerEventPass.Initial,
                                    )
                                    hoverCtrl.value = ev.keyboardModifiers.isCtrlPressed
                                    // THE ARROW IS A BUTTON. Over a fold's
                                    // leading edge the pointer becomes a hand
                                    // and the arrow lights up; the field's own
                                    // I-beam everywhere else. It read as text
                                    // you happened to be able to click (Jim).
                                    when (ev.type) {
                                        androidx.compose.ui.input.pointer.PointerEventType.Exit -> {
                                            hoverFold = null; hoverLink = false
                                        }
                                        androidx.compose.ui.input.pointer.PointerEventType.Move,
                                        androidx.compose.ui.input.pointer.PointerEventType.Enter -> {
                                            val pos = ev.changes.firstOrNull()?.position
                                            val key = pos?.let { foldAt(it) }?.key
                                            if (key != hoverFold) hoverFold = key
                                            val link = key == null && pos?.let { linkAt(it) } != null
                                            if (link != hoverLink) hoverLink = link
                                        }
                                        else -> {}
                                    }
                                }
                            }
                        }
                        .pointerHoverIcon(
                            if (hoverFold != null || hoverLink) androidx.compose.ui.input.pointer.PointerIcon.Hand
                            else androidx.compose.ui.input.pointer.PointerIcon.Text,
                            overrideDescendants = hoverFold != null || hoverLink,
                        )
                        // Ctrl+. folds or unfolds the line the caret is on
                        // — the keyboard's route to the same thing as the
                        // arrow, for the hands that never leave it.
                        // UP AND DOWN BY VISUAL LINE (caretMovedVertically):
                        // the platform's own move loses its way among the
                        // per-line paragraphs. Plain arrows only — with
                        // Shift or Ctrl the platform still extends and jumps.
                        .onPreviewKeyEvent { ev ->
                            val vertical = when (ev.key) {
                                androidx.compose.ui.input.key.Key.DirectionUp -> -1
                                androidx.compose.ui.input.key.Key.DirectionDown -> 1
                                else -> 0
                            }
                            if (vertical != 0 && ev.type == androidx.compose.ui.input.key.KeyEventType.KeyDown &&
                                !ev.isCtrlPressed && !ev.isAltPressed && !ev.isMetaPressed
                            ) {
                                // SHIFT EXTENDS, by the same visual-line rule:
                                // the anchor stays, the active end moves one
                                // line. The platform's own extension lost its
                                // way across blank lines and folds (Jim).
                                val layout = layoutResult
                                val mapping = renderedRef.value?.mapping
                                if (layout != null && mapping != null) {
                                    val active = field.selection.end
                                    val t = mapping.originalToTransformed(active)
                                    val moved = com.eumeter.ui.note.caretMovedVertically(layout, t, vertical)
                                    if (moved != null) {
                                        val orig = mapping.transformedToOriginal(moved).coerceIn(0, field.text.length)
                                        field = field.copy(
                                            selection = if (ev.isShiftPressed)
                                                androidx.compose.ui.text.TextRange(field.selection.start, orig)
                                            else androidx.compose.ui.text.TextRange(orig),
                                        )
                                        return@onPreviewKeyEvent true
                                    }
                                }
                            }
                            false
                        }
                        .onPreviewKeyEvent { ev ->
                            if (ev.type == androidx.compose.ui.input.key.KeyEventType.KeyDown &&
                                ev.isCtrlPressed && ev.key == androidx.compose.ui.input.key.Key.Period
                            ) {
                                val lines = field.text.split("\n")
                                val lineIdx = field.text.take(field.selection.end.coerceIn(0, field.text.length))
                                    .count { it == '\n' }
                                if (lines.getOrNull(lineIdx) != null) toggleFoldAt(lineIdx)
                                true
                            } else false
                        }
                        // FOLD TARGET. Everything LEFT OF THE LINE'S PROSE:
                        // the arrow, the indent and the bullet or checkbox.
                        // The first cut confined the click to the two-glyph
                        // arrow at column 0, and the "whole leading edge" of
                        // the second cut was still just that arrow, because
                        // the arrow IS the line's first thing — a sub-bullet
                        // indented four spaces put the bullet a centimetre
                        // to the right of where the click had to land, so
                        // collapsing "did not work at all" (Jim). Clicking
                        // the prose still places the caret.
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(
                                    pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial,
                                )
                                val fold = foldAt(down.position) ?: return@awaitEachGesture
                                down.consume()
                                val up = waitForUpOrCancellation(
                                    androidx.compose.ui.input.pointer.PointerEventPass.Initial,
                                ) ?: return@awaitEachGesture
                                up.consume()
                                val lineIdx = field.text.take(fold.origLineStart.coerceIn(0, field.text.length))
                                    .count { it == '\n' }
                                toggleFoldAt(lineIdx)
                            }
                        }
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(
                                    pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial,
                                )
                                // A LINK IS A LINK: a plain click follows it,
                                // the way Obsidian's live preview does (Jim:
                                // "the text colour is there but it just doesn't
                                // do the thing"). Ctrl is no longer required;
                                // the caret goes into a link's text from the
                                // keyboard, or by clicking just past it.
                                val hit = linkAt(down.position) ?: return@awaitEachGesture
                                down.consume()
                                val up = waitForUpOrCancellation(
                                    androidx.compose.ui.input.pointer.PointerEventPass.Initial,
                                ) ?: return@awaitEachGesture
                                up.consume()
                                openNoteLink(hit, standingAll) { uid -> onFollowNote(uid) }
                            }
                        }
                        // THE END OF A HANGING LINE: the field is about to put
                        // the caret one line down; note the correction and
                        // apply it when the field reports the placement.
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(
                                    requireUnconsumed = false,
                                    pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial,
                                )
                                val layout = layoutResult ?: return@awaitEachGesture
                                val mapping = renderedRef.value?.mapping ?: return@awaitEachGesture
                                val tapped = layout.getOffsetForPosition(down.position)
                                val wanted = com.eumeter.ui.note.caretOffsetForTap(layout, down.position)
                                if (wanted != tapped) {
                                    pendingCaretFix = mapping.transformedToOriginal(tapped) to
                                        mapping.transformedToOriginal(wanted)
                                }
                            }
                        }
                        // ROOM TO BREATHE AT THE END. Without trailing space the
                        // last line is pinned against the bottom edge, so writing
                        // at the end of a long note happens in the least
                        // comfortable part of the screen. The phone leaves the
                        // same gap. (The padding itself sits above, ahead of
                        // the pointer handlers.)
                        .onCommitKey(enabled = canSave, saveStyle = true) { saveByHand() },
                )
            }
            // WHAT YOU ARE TYPING IS ALWAYS ON SCREEN. The caret's line is
            // brought into view whenever it moves — typing at the fold, or
            // pressing Enter at the bottom edge, scrolls the page instead of
            // hiding the words as they are written.
            // ONLY WHEN THE CARET MOVES. This used to be keyed on the layout
            // too, so a relayout — the list opening, a window resize, a tab
            // return — re-ran it with values captured at some earlier
            // composition and yanked the page (Jim: "click the exact
            // point I already was and it scrolls me"). Now: the first run
            // after (re)entry arms it and leaves the page as it was; after
            // that only a selection change counts, one frame later so the
            // layout for that selection has landed, and everything it
            // reads is read fresh.
            var followArmed by remember { mutableStateOf(false) }
            LaunchedEffect(field.selection, find.jumps) {
                if (!followArmed) { followArmed = true; return@LaunchedEffect }
                androidx.compose.runtime.withFrameNanos { }
                // a match inside a fold: the fold opens first, and lays out a frame or two later
                if (find.isOpen) repeat(2) { androidx.compose.runtime.withFrameNanos { } }
                val lr = layoutResult ?: return@LaunchedEffect
                val viewportH = viewportHolder.value
                if (viewportH <= 0) return@LaunchedEffect
                // The layout is of the RENDERED text; the selection is an
                // original offset. Map through the transformation, or the
                // caret would be looked up in the wrong string.
                val mapping = renderedRef.value?.mapping
                    ?: androidx.compose.ui.text.input.OffsetMapping.Identity
                val i = runCatching { mapping.originalToTransformed(field.selection.end) }
                    .getOrDefault(field.selection.end)
                    .coerceIn(0, lr.layoutInput.text.length)
                val rect = lr.getCursorRect(i)
                val top = fieldTopInContent + rect.top
                val bottom = fieldTopInContent + rect.bottom
                val margin = 48f
                when {
                    bottom > editorScroll.value + viewportH - margin ->
                        editorScroll.animateScrollTo(
                            (bottom - viewportH + margin).toInt().coerceAtLeast(0),
                        )
                    top < editorScroll.value + margin ->
                        editorScroll.animateScrollTo(
                            (top - margin).toInt().coerceAtLeast(0),
                        )
                }
            }
        }
        com.eumeter.ui.note.NoteFindBar(find, onClose = findClosed)
        // The formatting row sits BELOW the writing, as on the phone: it
        // acts on the selection, so it belongs next to the hand, not above
        // the document where it reads as a header.
        NoteFormattingToolbar(
            value = field,
            onValueChange = { field = it; userEdited = true },
            history = history,
            onToggleTags = { showTagPicker = !showTagPicker },
            onBeforeEdit = { runCatching { editorFocusRequester.requestFocus() } },
            // Mouse-sized, like the header row above the writing.
            buttonSize = HEADER_BUTTON,
            iconSize = HEADER_ICON,
        )

        // The review lives in the document slot (MergeReviewView), not a dialog.

        if (showSubmit) {
            SubmitDialog(
                onSubmit = submit@{
                    showSubmit = false
                    if (docNow().isBlank()) { submitSaid = "There is nothing written to submit yet"; return@submit }
                    Ops.submitStandingNote(
                        store, metric, docNow(),
                        // Same chain rule as every save — see saveWith.
                        parents = listOfNotNull(chainHeadUid) + analysis.buriedTipUids,
                        note = title.trim().takeIf { it.isNotBlank() },
                        tags = periodTags,
                    )
                    // The note is cleared by the submit's reset row; the
                    // next version starts a fresh chain from whatever the
                    // record shows then. Title and period tags start fresh,
                    // same as at a period boundary (phone).
                    chainHeadUid = null
                    baseText = ""
                    baseTitle = ""
                    setDoc("")
                    title = ""
                    periodTags = null
                    tagsDirty = false
                    mergedInUids.clear()
                    mergeOffer = null
                    userEdited = false
                    emptiedOnPurpose = false
                    submitSaid = SUBMITTED
                    onSavedByHand()      // Settings > Notes: where Save also goes back, a submit does too
                },
                onDismiss = { showSubmit = false },
            )
        }
        // ── Add page dialog — the phone's ──────────────────────────────
        if (showAddPage) {
            var newPageName by remember { mutableStateOf("") }
            com.eumeter.look.EuFieldBox(
                onDismissRequest = { showAddPage = false },
                title = "New page",
                content = { _ ->
                    OutlinedTextField(
                        value = newPageName,
                        onValueChange = { newPageName = it },
                        singleLine = true,
                        placeholder = { Text("Page name") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                confirmButton = {
                    FilledTonalButton(
                        enabled = newPageName.isNotBlank(),
                        onClick = {
                            // addPage saves pending edits first (phone).
                            pages = pages.mapIndexed { i, p ->
                                if (i == selectedPage) p.copy(content = field.text) else p
                            }
                            if (dirty) doSave()
                            pages = pages + com.eumeter.ui.note.NotePage(newPageName.trim(), "")
                            selectedPage = pages.lastIndex
                            field = TextFieldValue("")
                            // Adding a page is the person's act: the new
                            // heading must survive leaving without a keystroke.
                            userEdited = true
                            showAddPage = false
                        },
                    ) { EuLabel("Add") }
                },
                dismissButton = { TextButton(onClick = { showAddPage = false }) { EuLabel("Cancel") } },
            )
        }

        // ONE VERSION OF A PAST SESSION, changed there (T88), over the history it was opened from.
        var changing by remember { mutableStateOf<String?>(null) }
        // ── History — the phone's dialog: Submits / All edits, tap to open.
        if (showHistory) {
            // ONE HISTORY SCREEN, the phone's and this one (ui-core NoteHistoryDialog):
            // a click OPENS a version against the note now; Restore is a button there,
            // a new version on top, with an Undo (tester, 2026-11-27).
            val entries = allRows.sortedByDescending { it.timestampMs }
            fun versionOf(e: JSONObject, label: String, content: String) = com.eumeter.ui.note.HistoryVersion(
                key = e.rowUid, whenText = showAt(e.timestampMs, e.intOrNull("tzOffsetMin")), label = label, text = content,
                isMerge = com.eumeter.app.domain.sync.VersionGraph.parentsOf(e.strOrNull("basedOnUids")).size >= 2,
                pastSession = SessionsHere.ended(store, e),
            )
            val byKey = remember(allRows) { entries.associateBy { it.rowUid } }
            val submits = remember(allRows) {
                entries.filter { it.optBoolean("isReset") }.map { r ->
                    val content = entries.firstOrNull {
                        !it.optBoolean("isReset") && it.timestampMs < r.timestampMs &&
                            !it.strOrNull("valueText").isNullOrBlank()
                    }?.strOrNull("valueText").orEmpty()
                    versionOf(r, if (r.strOrNull("note") == "submit") "Submitted" else "Auto-submit · reset", content)
                }
            }
            val edits = remember(allRows) {
                entries.filter { !it.optBoolean("isReset") }.map { e ->
                    versionOf(e, e.strOrNull("note")?.takeIf { it.isNotBlank() } ?: "", e.strOrNull("valueText").orEmpty())
                }
            }
            com.eumeter.ui.note.NoteHistoryDialog(
                edits = edits,
                submits = submits,
                now = docNow(),
                // RESTORE: this version becomes the text again, saved as a
                // new version on top (history is never rewritten).
                onRestore = { content ->
                    // onto an empty note, it is that version's writing that goes on, and its session's (as on the phone: T88)
                    if (docNow().isBlank()) store.entriesOf(metric.optString("uid")).filter { !it.optBoolean("isReset") && it.strOrNull("valueText") == content }
                        .maxByOrNull { it.timestampMs }?.strOrNull("uid")?.let { chainHeadUid = it }
                    setDoc(content)
                    userEdited = true
                    saveWith(content)
                },
                onClose = { showHistory = false },
                onOpen = { v -> changing = v.key },
                // A MERGE can be reviewed again (phone rule): both parents
                // and their common ancestor rebuild the whole screen, and a
                // new ruling saves on top — history is never rewritten.
                onReReview = { v ->
                    val entry = byKey[v.key]
                    val parentUids = com.eumeter.app.domain.sync.VersionGraph
                        .parentsOf(entry?.strOrNull("basedOnUids"))
                    if (entry != null && parentUids.size >= 2) {
                        val rows = allRows.filter { !it.optBoolean("isReset") && !it.optBoolean("isSummary") }
                        val byUid = rows.associateBy { it.strOrNull("uid") }
                        val a = byUid[parentUids[0]]
                        val b = byUid[parentUids[1]]
                        if (a != null && b != null) {
                            val self = store.writerId
                            val (mineRow, theirsRow) =
                                if (a.strOrNull("writerId") != self && b.strOrNull("writerId") == self) b to a else a to b
                            val fullGraph = rows.filter { it.strOrNull("uid") != null }.map { v ->
                                com.eumeter.app.domain.sync.VersionGraph.V(
                                    uid = v.optString("uid"),
                                    parents = com.eumeter.app.domain.sync.VersionGraph.parentsOf(v.strOrNull("basedOnUids")),
                                    stamp = v.timestampMs,
                                    writerId = v.strOrNull("writerId") ?: "",
                                    syncStamp = v.optLong("updatedAt"),
                                )
                            }
                            val baseUid = com.eumeter.app.domain.sync.VersionGraph
                                .commonAncestor(fullGraph, mineRow.optString("uid"), theirsRow.optString("uid"))
                            val mineName = store.displayNameFor(mineRow.strOrNull("writerId"))
                            val theirsName = store.displayNameFor(theirsRow.strOrNull("writerId"))
                            picking = Picking(
                                theirs = theirsRow.strOrNull("valueText") ?: "",
                                base = baseUid?.let { byUid[it]?.strOrNull("valueText") ?: "" },
                                labels = com.eumeter.ui.note.VersionSides.of(
                                    com.eumeter.ui.note.VersionSides.Side(mineName, mineRow.timestampMs.takeIf { it > 0L }, mineRow.strOrNull("writerId")),
                                    com.eumeter.ui.note.VersionSides.Side(theirsName, theirsRow.timestampMs.takeIf { it > 0L }, theirsRow.strOrNull("writerId")),
                                    System.currentTimeMillis(), java.time.ZoneId.systemDefault(),
                                ),
                                mine = mineRow.strOrNull("valueText") ?: "",
                                mineIsSelf = mineRow.strOrNull("writerId") == self,
                                theirsIsSelf = theirsRow.strOrNull("writerId") == self,
                            )
                        }
                    }
                    showHistory = false
                },
            )
        }
        changing?.let { uid -> PastVersionDialog(store, uid) { changing = null } }
    }
}

/**
 * Submit: log what stands and clear the note for the next entry.
 *
 * The phone's wording, because the phone's wording is what the user has
 * learned. Submitting is an append plus a reset boundary — nothing is
 * lost, it just moves into history.
 */
/**
 * Follow a link from a note.
 *
 * A wiki link names another NOTE: resolve it against this record by name
 * (case-insensitively, the way Obsidian does) and open it. Nothing matching
 * is not an error — an imported vault is full of links to notes that were
 * never brought across, and an inert link is the honest result. Everything
 * else is a URL and belongs to the browser.
 */
private fun openNoteLink(
    hit: com.eumeter.ui.note.LinkHit,
    standingAll: List<JSONObject>,
    onFollowNote: (String) -> Unit,
) {
    if (hit.isWiki) {
        val want = hit.target.substringAfterLast('/').removeSuffix(".md").trim()
        val note = standingAll.firstOrNull { it.metricLabel().equals(want, ignoreCase = true) }
            ?: return
        onFollowNote(note.rowUid)
        return
    }
    runCatching {
        val uri = java.net.URI(hit.target)
        runCatching { java.awt.Desktop.getDesktop().browse(uri) }.onFailure {
            ProcessBuilder("xdg-open", hit.target).redirectErrorStream(true).start()
        }
    }
}

private const val SUBMITTED = "Submitted \u00B7 kept in History"

@Composable
private fun SubmitDialog(onSubmit: () -> Unit, onDismiss: () -> Unit) {
    ConfirmDialog(
        title = "Submit",
        body = "Logs the note to history and clears it, ready for the next entry: " +
            "the same thing a period reset does by itself, done now.",
        confirmLabel = "Submit",
        onDismiss = onDismiss,
        onConfirm = onSubmit,
    )
}


/** Holds the newest save-if-dirty closure for one note, so leaving it —
 *  switching note, switching tab — can persist what was typed. */
private class LeaveGuard {
    var saveIfDirty: () -> Unit = {}
    var shown: () -> String = { "" }
    var editorId: String = ""
    /** The document and title this editor holds that the record does not (null: nothing unsaved). */
    var unsaved: () -> Pair<String, String>? = { null }
}

/**
 * EDITS A LEAVE COULD NOT SAVE, held for the tab's return (keyed by note and editor). Only what the leave-save
 * refused lands here — today that is a document emptied other than by a select-all-and-delete (ui-core emptiedAllAtOnce),
 * which no automatic save writes — and the
 * returning editor takes it back as the edit it is, unsaved, instead of following the record's older text.
 */
internal object UnsavedEdits {
    private val held = LinkedHashMap<String, Pair<String, String>>()

    @Synchronized
    fun leave(key: String, unsaved: Pair<String, String>?) {
        if (unsaved == null) held.remove(key) else held[key] = unsaved
        while (held.size > 64) held.remove(held.keys.first())
    }

    @Synchronized
    fun take(key: String): Pair<String, String>? = held.remove(key)
}

private val NotePagesSaver = androidx.compose.runtime.saveable.listSaver<List<com.eumeter.ui.note.NotePage>, String>(
    save = { pages -> pages.flatMap { listOf(it.name, it.content) } },
    restore = { flat -> flat.chunked(2).map { com.eumeter.ui.note.NotePage(it[0], it.getOrElse(1) { "" }) }.ifEmpty { listOf(com.eumeter.ui.note.NotePage("", "")) } },
)

/** The other version being reviewed — see MergeReviewView. */
private data class Picking(
    val theirs: String,
    val base: String?,
    /** The two sides' words (ui-core VersionSides): when, which is newer, the
     *  device as one part — never two labels alike (Jim, 2026-11-22). */
    val labels: com.eumeter.ui.note.VersionSides.Labels,
    /** The "mine" text; null = the editor's own text right now. Set when
     *  a merge is re-reviewed from history, where mine is a past version. */
    val mine: String? = null,
    val mineIsSelf: Boolean = true,
    val theirsIsSelf: Boolean = false,
)

/** A newer version that landed while this editor had unsaved edits. */
private data class MergeOffer(
    val uid: String,
    val who: String,
    /** When and by which writer the arrived version was written (for VersionSides). */
    val at: Long?,
    val writerId: String?,
    val theirs: String,
    /** The three-way result — the whole document when [fitsAlongside]. */
    val merged: String,
    /** True when no line was changed on both sides: safe to fold in as-is. */
    val fitsAlongside: Boolean,
)
