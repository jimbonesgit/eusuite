package com.eumeter.ui.routine

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuSelectable
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.OnDismissRequest
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuDeleteIcon
import com.eumeter.look.EuLabel
import com.eumeter.look.EuNavRow
import com.eumeter.look.EuSection
import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuTopBar
import com.eumeter.ui.cabinet.FoldGroup
import com.eumeter.ui.cabinet.FoldRow
import com.eumeter.ui.cabinet.FoldSearchField
import com.eumeter.ui.cabinet.FoldedGroups
import com.eumeter.ui.cabinet.foldMatches
import com.eumeter.ui.time.TimePickerField
import java.time.DayOfWeek

// ── What a platform hands these screens ──────────────────────────────────────
//
// THE ROUTINE SCREENS (docs/ROUTINES.md) — Settings › Routines, a routine's
// editor, a routine's Ask — shared as source by the phone and the desktop
// (moved here from the phone's RoutineScreens.kt, 2026-11-20). Each app
// adapts its own metrics, store and family offers at the edge; the words
// that differ ("this phone", "this computer") come from [RoutineHost].

/** A general metric a routine can use, in the order it lives. */
data class RoutineChoice(
    val uid: String,
    val name: String,
    val type: PanelInputType,
    /** Where it lives: "Home · page 1", a cabinet's name, "No tile". */
    val place: String,
)

data class RoutineSurveyChoice(val uid: String, val title: String)

/**
 * A room, for what a routine has to do with rooms (docs/ROUTINES.md §11):
 * the routine its session's start and end CALL (kept in the room's own
 * house rules, shown in the routine's editor as one of the things that
 * start it), and "a session is running in …" in a condition. Rooms come in
 * the order they live (where their doors stand), never A–Z.
 */
data class RoutineRoom(
    val uid: String,
    val name: String,
    val usesSessions: Boolean = true,
    /** HouseRules.startRoutines / endRoutines: the routines' uids, in the room's order. */
    val startRoutines: List<String> = emptyList(),
    val endRoutines: List<String> = emptyList(),
)

/** What a routine recorded on this device (never synced), for its editor's Undo. */
data class RoutineRecent(val routineUid: String, val entryUid: String, val metricName: String, val what: String, val at: Long)

/** The metric a routine's Ask asks for. */
data class RoutineAskMetric(
    val name: String,
    val type: PanelInputType,
    val description: String? = null,
    val unit: String? = null,
    val config: String? = null,
)

/** The platform's side of the editor. */
interface RoutineHost {
    /** "this phone" / "this computer". */
    val device: String
    /** Under "When an alarm is turned off". */
    val alarmNote: String
    /** Under an Ask step. */
    val askNote: String
    fun save(r: Routine)
    fun delete(uid: String)
    /** Is the entry a routine wrote still in the record (not undone, here or elsewhere)? */
    suspend fun entryLive(uid: String): Boolean
    /** Undo one entry a routine wrote: the ordinary delete (a tombstone that travels). */
    fun undo(entryUid: String, done: () -> Unit)
    /**
     * RUN NOW (Jim, 2026-11-21): the routine's steps at once, through the
     * engine's own firing path — exactly what a scheduled run does — with a
     * by-hand slot (Routines.handSlotLabel). The schedule is not touched.
     */
    fun runNow(r: Routine)
    /**
     * BLOCK APPS (docs/ROUTINES.md §8): this device's way to keep apps
     * closed — the phone's, through euhome. Null where there is none (a
     * computer): the step is kept, shown, and skipped there.
     */
    val blocking: RoutineBlocking? get() = null
    /**
     * A ROOM CALLS A ROUTINE (§11.3), set from the routine's side: the room
     * [roomUid]'s session start ([start]) or end also runs [routineUid]
     * ([on]), or no longer does. Written where it lives, in the room's own
     * house rules (a list: a session may call any number of routines), so
     * the room's settings and the routine's editor show one fact.
     */
    fun setRoomCall(roomUid: String, start: Boolean, routineUid: String, on: Boolean) {}
    /** Does [r]'s "Only if" hold right now (null = it has none, or it can't be told)? For what is said about it; never stored. */
    suspend fun conditionHolds(r: Routine): Boolean? = null
}

/**
 * The one "Run now" control (the routines list's rows and a routine's
 * editor). Ghosted while there is nothing to run; says "Ran" for a moment
 * after a press, so the press is seen.
 */
@Composable
fun RoutineRunNowButton(enabled: Boolean, onRun: () -> Unit, modifier: Modifier = Modifier) {
    var ran by remember { mutableStateOf(0) }
    LaunchedEffect(ran) { if (ran > 0) { kotlinx.coroutines.delay(2_000L); ran = 0 } }
    TextButton(onClick = { onRun(); ran++ }, enabled = enabled && ran == 0, modifier = modifier) {
        EuLabel(if (ran > 0) "Ran" else "Run now")
    }
}

// ── Settings › Routines ──────────────────────────────────────────────────────

/**
 * EVERY ROUTINE (docs/ROUTINES.md), in the order they were made — never
 * alphabetical. A row opens its editor; "New routine" makes one.
 */
@Composable
fun RoutinesScreen(
    routines: List<Routine>,
    choices: List<RoutineChoice>,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    modifier: Modifier = Modifier,
    onRunNow: ((Routine) -> Unit)? = null,
    rooms: List<RoutineRoom> = emptyList(),
    /** "Not run today: condition not met" for a routine, judged when shown (Routines.notRunNote); null = nothing to say. */
    notRunNote: (suspend (Routine) -> String?)? = null,
) {
    val names = remember(choices) { choices.associate { it.uid to it.name } }
    val words = remember(names, rooms, routines) { conditionNames(names, rooms, routines) }
    Column(modifier.fillMaxSize()) {
        EuTopBar("Routines", onBack = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(8.dp))
            Text(
                "A routine is a set of things to do: record a value, ask for one, keep apps closed for a while. " +
                    "It can be started at a time, when an alarm is turned off, by a room's session, by another routine, or by hand.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            routines.forEach { r ->
                // SAID LIVE, NEVER STORED (§11.2): a routine that did not run because its condition was not met records nothing.
                val lastRun = RoutineRuns.lastRun(r.uid)
                val note by produceState<String?>(null, r, lastRun, notRunNote) { value = if (r.onlyIf == null) null else notRunNote?.invoke(r) }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    EuNavRow(
                        label = r.name.ifBlank { "Untitled routine" } + if (r.enabled) "" else " (off)",
                        about = (note?.let { "$it. " } ?: "") + startedByLine(r, names, rooms, routines) +
                            (r.onlyIf?.let { ", only if " + Conditions.sentence(it, words) } ?: "") + stepsSummary(r, names, routines),
                        onClick = { onOpen(r.uid) },
                        modifier = Modifier.weight(1f),
                    )
                    if (onRunNow != null) RoutineRunNowButton(enabled = r.steps.isNotEmpty(), onRun = { onRunNow(r) })
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            }
            Spacer(Modifier.height(16.dp))
            FilledTonalButton(onClick = onNew) { EuLabel("New routine") }
            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun stepsSummary(r: Routine, names: Map<String, String>, routines: List<Routine>): String {
    if (r.steps.isEmpty()) return ""
    val routineNames = routines.associate { it.uid to it.name.ifBlank { "Untitled routine" } }
    return " → " + r.steps.joinToString(", ") { stepLine(it, names, emptyMap(), routineNames) }
}

/** The names a condition's sentence needs, from what the screen already has. */
internal fun conditionNames(names: Map<String, String>, rooms: List<RoutineRoom>, routines: List<Routine>): Conditions.Names {
    val roomNames = rooms.associate { it.uid to it.name.ifBlank { "Room" } }
    val routineNames = routines.associate { it.uid to it.name.ifBlank { "Untitled routine" } }
    return Conditions.Names(metric = { names[it] }, room = { roomNames[it] }, routine = { routineNames[it] })
}

/** The rooms whose session's start (true) or end (false) call the routine [uid]: the room's own house rules, read from the routine's side. */
internal fun roomCallsOf(rooms: List<RoutineRoom>, uid: String): List<Pair<RoutineRoom, Boolean>> =
    rooms.flatMap { r -> listOfNotNull((r to true).takeIf { uid in r.startRoutines }, (r to false).takeIf { uid in r.endRoutines }) }

internal fun roomCallLine(room: RoutineRoom, start: Boolean): String =
    "When a session of ${room.name.ifBlank { "a room" }} " + if (start) "starts" else "ends"

/**
 * EVERYTHING THAT STARTS [r], on one line: its own triggers, the rooms that
 * call it and the routines that run it; "By hand" when nothing does.
 */
internal fun startedByLine(r: Routine, names: Map<String, String>, rooms: List<RoutineRoom>, routines: List<Routine>): String {
    val roomNames = rooms.associate { it.uid to it.name.ifBlank { "Room" } }
    val parts = r.triggers.map { Routines.describe(it, { uid -> roomNames[uid] ?: "a room no longer here" }) { uid -> names[uid] } } +
        roomCallsOf(rooms, r.uid).map { (room, start) -> roomCallLine(room, start) } +
        Routines.callersOf(routines, r.uid).map { "After “${it.name.ifBlank { "Untitled routine" }}”" }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ") ?: "By hand"
}

private fun stepLine(
    s: RoutineStep, names: Map<String, String>, surveys: Map<String, String>, routineNames: Map<String, String> = emptyMap(),
): String = when (s) {
    is RoutineStep.Record -> {
        val target = names[s.metricUid] ?: "a metric"
        when (s.mode) {
            RecordMode.TRUE -> "$target: yes"
            RecordMode.FALSE -> "$target: no"
            RecordMode.NUMBER -> "$target: ${num(s.number)}"
            RecordMode.ADD -> "$target +${num(s.number ?: 1.0)}"
            RecordMode.TEXT -> when (s.textMode) {
                TextMode.FIXED -> "$target: “${s.text}”"
                TextMode.CYCLE -> "$target: " + s.list.filter { it.isNotBlank() }.joinToString(" → ")
                TextMode.BY_TIME -> "$target by time of day"
            }
        }
    }
    is RoutineStep.Ask -> "ask " + (s.surveyUid?.let { surveys[it] ?: "a survey" } ?: names[s.metricUid] ?: "a metric")
    is RoutineStep.BlockApps -> Routines.blockLine(s)
    is RoutineStep.HideClock -> Routines.hideClockLine(s)
    is RoutineStep.Run -> "run “" + (routineNames[s.routineUid] ?: "a routine that isn't on this device") + "”"
    is RoutineStep.Unknown -> "a step this version can't run"
}

private fun num(d: Double?): String = when {
    d == null -> "?"
    d == Math.floor(d) && !d.isInfinite() -> d.toLong().toString()
    else -> d.toString()
}

// ── One routine ──────────────────────────────────────────────────────────────

/**
 * A ROUTINE'S EDITOR — the plain case on one screen (docs/ROUTINES.md §5.5):
 * its name, when it fires, what follows, on/off. Leaving keeps what was
 * changed (an editor saves; nothing typed is lost); Delete asks first.
 */
@Composable
fun RoutineEditorScreen(
    uid: String?,
    load: suspend () -> Routine?,
    choices: List<RoutineChoice>,
    surveys: List<RoutineSurveyChoice>,
    familyOffers: List<com.eumeter.common.FamilyTriggers.Offers>,
    recentAll: List<RoutineRecent>,
    host: RoutineHost,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /** Every routine of the record as saved, in the order made: "run another routine", who runs this one, "… has run today". */
    routines: List<Routine> = emptyList(),
    /** The rooms, in the order they live: whose session calls this routine, "a session is running in …". */
    rooms: List<RoutineRoom> = emptyList(),
) {
    val names = remember(choices) { choices.associate { it.uid to it.name } }
    val surveyNames = remember(surveys) { surveys.associate { it.uid to it.title } }
    val routineNames = remember(routines) { routines.associate { it.uid to it.name.ifBlank { "Untitled routine" } } }
    val words = remember(names, rooms, routines) { conditionNames(names, rooms, routines) }

    // SAVEABLE (walkthrough 2026-11-21): edits are only written on leaving,
    // so a turn of the phone or a theme switch — which rebuild the screen —
    // used to reload the routine from the store and drop everything typed.
    val routineSaver = remember {
        androidx.compose.runtime.saveable.Saver<androidx.compose.runtime.MutableState<Routine?>, String>(
            save    = { st -> st.value?.let { Routines.toJson(it) } },
            restore = { mutableStateOf(Routines.fromJson(it)) },
        )
    }
    var original by rememberSaveable(uid, saver = routineSaver) { mutableStateOf<Routine?>(null) }
    var draft by rememberSaveable(uid, saver = routineSaver) { mutableStateOf<Routine?>(null) }
    // As it was first shown: a NEW routine left exactly so is not kept, even
    // with a name filled in for it ("Morning", from an alarm's settings).
    var initial by rememberSaveable(uid, saver = routineSaver) { mutableStateOf<Routine?>(null) }
    LaunchedEffect(uid) {
        if (draft != null) return@LaunchedEffect   // restored after a rebuild
        val r = load() ?: run { onBack(); return@LaunchedEffect }
        original = if (uid != null) r else null
        initial = r
        draft = r
    }
    val d = draft ?: return
    var askDelete by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Pair<Int, RoutineStep>?>(null) }
    // MORE (§11): further triggers, who calls it, "Only if". Open by itself once the routine has any of them.
    var moreOpen by rememberSaveable(uid) { mutableStateOf(false) }
    var alsoMenu by remember { mutableStateOf(false) }
    /** A further trigger being made (-1) or changed (its place in [Routine.more]). */
    var editingTrigger by remember { mutableStateOf<Pair<Int, RoutineTrigger>?>(null) }
    var pickRecordedAlso by remember { mutableStateOf(false) }
    var pickCrossedAlso by remember { mutableStateOf(false) }
    /** Choosing the room whose session's start (true) or end (false) calls this routine. */
    var pickRoomCall by remember { mutableStateOf<Boolean?>(null) }
    var pickCaller by remember { mutableStateOf(false) }
    var editOnlyIf by remember { mutableStateOf(false) }

    fun leave() {
        val r = draft
        // An untouched new routine with nothing in it is not kept.
        val worthKeeping = r != null && (original != null || r.steps.isNotEmpty() || r != initial)
        if (r != null && worthKeeping && r != original) host.save(r)
        onBack()
    }
    OnDismissRequest { leave() }
    /** A room or another routine is about to point at this one, so it has to exist: saved as leaving would. */
    fun saveForOthers() { if (d != original) { host.save(d); original = d; initial = d } }

    Column(modifier.fillMaxSize()) {
        EuTopBar(if (original == null) "New routine" else "Routine", onBack = { leave() }) {
            // RUN NOW runs the routine as it stands on this screen: what was
            // changed is saved first (as leaving would), then it runs.
            RoutineRunNowButton(enabled = d.steps.isNotEmpty(), onRun = {
                if (d != original) { host.save(d); original = d; initial = d }
                host.runNow(d)
            })
            if (original != null) IconButton(onClick = { askDelete = true }) { EuDeleteIcon("Delete routine") }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(12.dp))
            com.eumeter.look.EuOutlinedTextField(
                value = d.name,
                onValueChange = { draft = d.copy(name = it) },
                label = { Text("Name") },
                placeholder = { Text("Evening") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            EuSwitchRow("On", d.enabled, { draft = d.copy(enabled = it) })
            // A BLOCK THIS ROUTINE HAS RUNNING (§8), with End for a gentle one.
            if (original != null) host.blocking?.let { b -> ActiveBlocksLine(d.uid, b) }

            Spacer(Modifier.height(16.dp))
            EuSection("When")
            Spacer(Modifier.height(6.dp))
            val roomCalls = remember(rooms, d.uid) { roomCallsOf(rooms, d.uid) }
            val callers = remember(routines, d.uid) { Routines.callersOf(routines, d.uid) }
            // THE PLAIN ROUTINE (one trigger, no condition) shows what it always has, and one quiet "More".
            val showMore = moreOpen || d.more.isNotEmpty() || roomCalls.isNotEmpty() || callers.isNotEmpty() ||
                d.onlyIf != null || d.trigger is RoutineTrigger.Hand
            TriggerFields(
                t = d.trigger, onChange = { draft = d.withTriggers(listOf(it) + d.more) },
                names = names, choices = choices, familyOffers = familyOffers, host = host, rooms = rooms,
                // with further triggers below, "only by hand" would mean nothing: this one is removed instead
                allowHand = showMore && d.more.isEmpty(),
            )
            if (d.more.isNotEmpty() && d.trigger !is RoutineTrigger.Hand) {
                TextButton(onClick = { draft = d.withTriggers(d.more) }) { EuLabel("Remove this trigger") }
            }

            // ── MORE (§11): the plain routine shows one quiet word here and nothing else ──
            if (!showMore) {
                TextButton(onClick = { moreOpen = true }) { EuLabel("More") }
            } else {
                d.more.forEachIndexed { i, t ->
                    RemovableLine(
                        "Also: " + Routines.describe(t, { uid -> rooms.firstOrNull { it.uid == uid }?.name?.ifBlank { "Room" } ?: "a room no longer here" }) { names[it] },
                        onClick = if (t is RoutineTrigger.Unknown) null else ({ editingTrigger = i to t }),
                        removeLabel = "Remove trigger",
                        onRemove = { draft = d.copy(more = d.more.filterIndexed { j, _ -> j != i }) },
                    )
                }
                // kept in the room's house rules (§11.3): the same fact its settings show
                roomCalls.forEach { (room, start) ->
                    RemovableLine(
                        "Also: " + roomCallLine(room, start).replaceFirstChar { it.lowercase() },
                        about = "Set in the room's settings too.",
                        removeLabel = "Stop the room calling it",
                        onRemove = { host.setRoomCall(room.uid, start, d.uid, false) },
                    )
                }
                // a step of the other routine: the same fact its own "Then" shows
                callers.forEach { c ->
                    RemovableLine(
                        "Also: after “${c.name.ifBlank { "Untitled routine" }}”",
                        about = "A step of that routine.",
                        removeLabel = "Remove that step",
                        onRemove = { host.save(c.copy(steps = c.steps.filterNot { it is RoutineStep.Run && it.routineUid == d.uid })) },
                    )
                }
                Box {
                    TextButton(onClick = { alsoMenu = true }) { EuLabel("Also when…") }
                    DropdownMenu(expanded = alsoMenu, onDismissRequest = { alsoMenu = false }) {
                        com.eumeter.look.EuMenuItem(text = { EuLabel("At a time") }, onClick = { alsoMenu = false; editingTrigger = -1 to RoutineTrigger.Time(17, 0) })
                        com.eumeter.look.EuMenuItem(text = { EuLabel("When an alarm is turned off") }, onClick = { alsoMenu = false; editingTrigger = -1 to RoutineTrigger.Alarm(null) })
                        // eumeter's own events (R3)
                        com.eumeter.look.EuMenuItem(text = { EuLabel("When a timer ends") }, onClick = { alsoMenu = false; editingTrigger = -1 to RoutineTrigger.Timer(null) })
                        com.eumeter.look.EuMenuItem(text = { EuLabel("When a reminder is marked done") }, onClick = { alsoMenu = false; editingTrigger = -1 to RoutineTrigger.Reminder(null) })
                        if (choices.any { Routines.recordable(it.type) }) com.eumeter.look.EuMenuItem(text = { EuLabel("When something is recorded") }, onClick = { alsoMenu = false; pickRecordedAlso = true })
                        // more of them (H7): a level crossed, a room walked into or out of
                        if (choices.any { Routines.levelable(it.type) }) com.eumeter.look.EuMenuItem(text = { EuLabel("When a level is crossed") }, onClick = { alsoMenu = false; pickCrossedAlso = true })
                        if (rooms.isNotEmpty()) com.eumeter.look.EuMenuItem(text = { EuLabel("When a room is entered or left") }, onClick = { alsoMenu = false; editingTrigger = -1 to RoutineTrigger.Room(null) })
                        if (familyOffers.isNotEmpty()) com.eumeter.look.EuMenuItem(text = { EuLabel("From an app") }, onClick = {
                            alsoMenu = false
                            familyOffers.firstOrNull { it.triggers.isNotEmpty() }?.let { o ->
                                editingTrigger = -1 to RoutineTrigger.Family(o.app, o.triggers.first().id, label = o.triggers.first().label)
                            }
                        })
                        if (rooms.any { it.usesSessions }) {
                            com.eumeter.look.EuMenuItem(text = { EuLabel("When a room's session starts") }, onClick = { alsoMenu = false; pickRoomCall = true })
                            com.eumeter.look.EuMenuItem(text = { EuLabel("When a room's session ends") }, onClick = { alsoMenu = false; pickRoomCall = false })
                        }
                        if (routines.any { it.uid != d.uid }) com.eumeter.look.EuMenuItem(text = { EuLabel("After another routine") }, onClick = { alsoMenu = false; pickCaller = true })
                    }
                }
                // ONLY IF (§11.2): one row; the whole condition is its sentence.
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    EuNavRow(
                        label = "Only if…",
                        about = d.onlyIf?.let { Conditions.sentence(it, words).replaceFirstChar { c -> c.uppercase() } },
                        onClick = { editOnlyIf = true },
                        modifier = Modifier.weight(1f),
                    )
                    if (d.onlyIf != null) IconButton(onClick = { draft = d.copy(onlyIf = null) }) {
                        Icon(Icons.Outlined.Close, contentDescription = "Remove the condition")
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            EuSection("Then", "In this order.")
            Spacer(Modifier.height(6.dp))
            d.steps.forEachIndexed { i, s ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "${i + 1}. " + stepLine(s, names, surveyNames, routineNames).replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).clickable(enabled = s !is RoutineStep.Unknown) { editing = i to s }.padding(vertical = 10.dp),
                    )
                    if (i > 0) IconButton(onClick = {
                        val l = d.steps.toMutableList(); l.add(i - 1, l.removeAt(i)); draft = d.copy(steps = l)
                    }) { Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = "Move up") }
                    IconButton(onClick = { draft = d.copy(steps = d.steps.filterIndexed { j, _ -> j != i }) }) {
                        Icon(Icons.Outlined.Close, contentDescription = "Remove step")
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { editing = -1 to RoutineStep.Record(Routines.newStepId(), "") }) { EuLabel("+ Record") }
                FilledTonalButton(onClick = { editing = -1 to RoutineStep.Ask(Routines.newStepId()) }) { EuLabel("+ Ask") }
                // Only where a device can carry it out (the phone, through euhome).
                if (host.blocking != null) FilledTonalButton(onClick = { editing = -1 to RoutineStep.BlockApps(Routines.newStepId()) }) { EuLabel("+ Block apps") }
                FilledTonalButton(onClick = { editing = -1 to RoutineStep.HideClock(Routines.newStepId()) }) { EuLabel("+ Hide the clock") }
                // RUN ANOTHER ROUTINE (§11.1): only where there is another one.
                if (routines.any { it.uid != d.uid }) FilledTonalButton(onClick = { editing = -1 to RoutineStep.Run(Routines.newStepId(), "") }) { EuLabel("+ Run a routine") }
            }

            // RECENT: what this routine recorded on this phone, each with Undo.
            val recent = remember(recentAll, d.uid) { recentAll.filter { it.routineUid == d.uid }.take(10) }
            if (recent.isNotEmpty()) {
                Spacer(Modifier.height(20.dp))
                EuSection("Recent", "What it recorded on ${host.device}.")
                Spacer(Modifier.height(4.dp))
                recent.forEach { item -> RecentRow(item, host) }
            }
            Spacer(Modifier.height(24.dp))
            FilledTonalButton(onClick = { leave() }) { EuLabel("Done") }
            Spacer(Modifier.height(24.dp))
        }
    }

    editing?.let { (index, step) ->
        if (step is RoutineStep.Run) RoutinePickDialog(
            title = "Run which routine?",
            rows = routines.filter { it.uid != d.uid }.map { r ->
                RoutinePick(
                    r, about = startedByLine(r, names, rooms, routines),
                    // THE CYCLE GUARD (§11.1): refused here, with the reason; the engines guard again when it runs.
                    refusal = if (Routines.wouldCycle(routines, d, r.uid)) "It runs this routine (itself or through another), so the two would run each other without end." else null,
                )
            },
            onPick = { r ->
                val l = d.steps.toMutableList()
                val made = step.copy(routineUid = r.uid)
                if (index < 0) l += made else l[index] = made
                draft = d.copy(steps = l)
                editing = null
            },
            onDismiss = { editing = null },
        ) else if (step is RoutineStep.BlockApps) BlockStepDialog(
            step = step, blocking = host.blocking, device = host.device,
            onDone = { s ->
                val l = d.steps.toMutableList()
                if (index < 0) l += s else l[index] = s
                draft = d.copy(steps = l)
                editing = null
            },
            onDismiss = { editing = null },
        ) else if (step is RoutineStep.HideClock) HideClockStepDialog(
            step = step, device = host.device,
            onDone = { s ->
                val l = d.steps.toMutableList()
                if (index < 0) l += s else l[index] = s
                draft = d.copy(steps = l)
                editing = null
            },
            onDismiss = { editing = null },
        ) else StepDialog(
            step = step, choices = choices, surveys = surveys, askNote = host.askNote,
            onDone = { s ->
                val l = d.steps.toMutableList()
                if (index < 0) l += s else l[index] = s
                draft = d.copy(steps = l)
                editing = null
            },
            onDismiss = { editing = null },
        )
    }
    editingTrigger?.let { (index, trigger) ->
        var t by remember(index, trigger) { mutableStateOf(trigger) }
        AlertDialog(
            onDismissRequest = { editingTrigger = null },
            title = { Text("Also when") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    TriggerFields(t = t, onChange = { t = it }, names = names, choices = choices, familyOffers = familyOffers, host = host, allowHand = false, rooms = rooms)
                }
            },
            confirmButton = {
                FilledTonalButton(onClick = {
                    val l = d.more.toMutableList()
                    if (index < 0) l += t else l[index] = t
                    draft = d.withTriggers(listOf(d.trigger) + l)
                    editingTrigger = null
                }) { EuLabel("Done") }
            },
            dismissButton = { TextButton(onClick = { editingTrigger = null }) { EuLabel("Cancel") } },
        )
    }
    // "Also when something is recorded": the metric first (or "Anything"), then it is a trigger like the others
    if (pickRecordedAlso) MetricPickDialog(
        title = "When what is recorded?",
        choices = remember(choices) { choices.filter { Routines.recordable(it.type) } },
        extraTop = ANYTHING_RECORDED,
        onExtraTop = { draft = d.withTriggers(listOf(d.trigger) + d.more + RoutineTrigger.AnyRecorded()); pickRecordedAlso = false },
        onPick = { c -> draft = d.withTriggers(listOf(d.trigger) + d.more + RoutineTrigger.Recorded(c.uid)); pickRecordedAlso = false },
        onDismiss = { pickRecordedAlso = false },
    )
    // "Also when a level is crossed": the metric first, then its level in the trigger's own dialog
    if (pickCrossedAlso) MetricPickDialog(
        title = "A level of what?",
        choices = remember(choices) { choices.filter { Routines.levelable(it.type) } },
        onPick = { c -> pickCrossedAlso = false; editingTrigger = -1 to RoutineTrigger.Crossed(c.uid) },
        onDismiss = { pickCrossedAlso = false },
    )
    pickRoomCall?.let { start ->
        RoomPickDialog(
            title = if (start) "When a session starts in" else "When a session ends in",
            rooms = rooms.filter { it.usesSessions },
            // a session may call any number of routines: what a room already runs is said, and this one is added after them
            detail = { room ->
                (if (start) room.startRoutines else room.endRoutines).filter { it != d.uid }.takeIf { it.isNotEmpty() }
                    ?.let { l -> "Also runs " + l.joinToString(", ") { "“" + (routineNames[it] ?: "another routine") + "”" } } ?: ""
            },
            onPick = { room ->
                if (room != null) { saveForOthers(); host.setRoomCall(room.uid, start, d.uid, true) }
                pickRoomCall = null
            },
            onDismiss = { pickRoomCall = null },
        )
    }
    if (pickCaller) RoutinePickDialog(
        title = "After which routine?",
        rows = routines.filter { it.uid != d.uid }.map { r ->
            RoutinePick(
                r, about = startedByLine(r, names, rooms, routines),
                refusal = when {
                    d.uid in Routines.runTargets(r) -> "It already runs this routine."
                    // the saved routines, with this one as it stands on screen
                    Routines.wouldCycle(routines.filter { it.uid != d.uid } + d, r, d.uid) ->
                        "This routine runs it (itself or through another), so the two would run each other without end."
                    else -> null
                },
            )
        },
        onPick = { r ->
            saveForOthers()
            host.save(r.copy(steps = r.steps + RoutineStep.Run(Routines.newStepId(), d.uid)))
            pickCaller = false
        },
        onDismiss = { pickCaller = false },
    )
    if (editOnlyIf) OnlyIfDialog(
        condition = d.onlyIf, self = d, choices = choices, rooms = rooms, routines = routines, words = words,
        onDone = { draft = d.copy(onlyIf = it); editOnlyIf = false },
        onDismiss = { editOnlyIf = false },
    )
    if (askDelete) {
        EuConfirm(
            title = "Delete “${d.name.ifBlank { "this routine" }}”?",
            text = "It stops firing on every device. What it already recorded stays in the record.",
            confirm = "Delete",
            destructive = true,
            onConfirm = { askDelete = false; host.delete(d.uid); onBack() },
            onDismiss = { askDelete = false },
        )
    }
}

// ── One trigger ──────────────────────────────────────────────────────────────

/**
 * ONE TRIGGER, edited: which kind (the chips) and that kind's own fields.
 * The routine's first trigger shows this in place, exactly as the editor
 * always has; a further one ("Also when…") shows the same thing in a small
 * dialog. [allowHand]: "Only by hand" is offered (a first trigger with no
 * others beside it).
 */
@Composable
internal fun TriggerFields(
    t: RoutineTrigger,
    onChange: (RoutineTrigger) -> Unit,
    names: Map<String, String>,
    choices: List<RoutineChoice>,
    familyOffers: List<com.eumeter.common.FamilyTriggers.Offers>,
    host: RoutineHost,
    allowHand: Boolean,
    /** The rooms, in the order they live: "when a room is entered or left". */
    rooms: List<RoutineRoom> = emptyList(),
) {
    var pickCrossed by remember { mutableStateOf(false) }
    var pickRoom by remember { mutableStateOf(false) }
    var pickAlarm by remember { mutableStateOf(false) }
    var pickTimer by remember { mutableStateOf(false) }
    var pickReminder by remember { mutableStateOf(false) }
    var pickRecorded by remember { mutableStateOf(false) }
    var pickFamily by remember { mutableStateOf(false) }
    var pickParam by remember { mutableStateOf<com.eumeter.common.FamilyTriggers.Param?>(null) }
    Column {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = t is RoutineTrigger.Time,
            onClick = { if (t !is RoutineTrigger.Time) onChange(RoutineTrigger.Time(17, 0)) },
            label = { EuLabel("At a time") },
        )
        FilterChip(
            selected = t is RoutineTrigger.Alarm,
            onClick = { if (t !is RoutineTrigger.Alarm) onChange(RoutineTrigger.Alarm(null)) },
            label = { EuLabel("When an alarm is turned off") },
        )
        // EUMETER'S OWN EVENTS (R3), after the two that were always here.
        FilterChip(
            selected = t is RoutineTrigger.Timer,
            onClick = { if (t !is RoutineTrigger.Timer) onChange(RoutineTrigger.Timer(null)) },
            label = { EuLabel("When a timer ends") },
        )
        FilterChip(
            selected = t is RoutineTrigger.Reminder,
            onClick = { if (t !is RoutineTrigger.Reminder) onChange(RoutineTrigger.Reminder(null)) },
            label = { EuLabel("When a reminder is marked done") },
        )
        // it needs its metric, or "Anything": the chip opens the chooser
        if (t is RoutineTrigger.Recorded || t is RoutineTrigger.AnyRecorded || choices.any { Routines.recordable(it.type) }) FilterChip(
            selected = t is RoutineTrigger.Recorded || t is RoutineTrigger.AnyRecorded,
            onClick = { pickRecorded = true },
            label = { EuLabel("When something is recorded") },
        )
        // MORE OF EUMETER'S OWN (H7): a level crossed (its metric first), a room walked into or out of.
        if (t is RoutineTrigger.Crossed || choices.any { Routines.levelable(it.type) }) FilterChip(
            selected = t is RoutineTrigger.Crossed,
            onClick = { pickCrossed = true },
            label = { EuLabel("When a level is crossed") },
        )
        if (t is RoutineTrigger.Room || rooms.isNotEmpty()) FilterChip(
            selected = t is RoutineTrigger.Room,
            onClick = { if (t !is RoutineTrigger.Room) onChange(RoutineTrigger.Room(null)) },
            label = { EuLabel("When a room is entered or left") },
        )
        // Another family app's trigger (R2): only when an installed app offers one.
        if (familyOffers.isNotEmpty() || t is RoutineTrigger.Family) FilterChip(
            selected = t is RoutineTrigger.Family,
            onClick = { pickFamily = true },
            label = { EuLabel("From an app") },
        )
        // BY HAND (§11.1): nothing starts it by itself.
        if (allowHand) FilterChip(
            selected = t is RoutineTrigger.Hand,
            onClick = { if (t !is RoutineTrigger.Hand) onChange(RoutineTrigger.Hand()) },
            label = { EuLabel("Only by hand") },
        )
    }
    when (t) {
        is RoutineTrigger.Time -> {
            TimePickerField("Time", t.hhmm) { v ->
                Routines.parseHhmm(v)?.let { (h, m) -> onChange(t.copy(hour = h, minute = m)) }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DayOfWeek.values().forEach { day ->
                    val on = day in t.days
                    FilterChip(
                        selected = on,
                        onClick = {
                            val next = if (on) t.days - day else t.days + day
                            // At least one day: a routine with none would never fire.
                            if (next.isNotEmpty()) onChange(t.copy(days = next))
                        },
                        label = { EuLabel(day.name.take(1) + day.name.substring(1, 3).lowercase()) },
                    )
                }
            }
        }
        is RoutineTrigger.Alarm -> {
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { pickAlarm = true }, modifier = Modifier.fillMaxWidth()) {
                EuLabel(t.alarmUid?.let { names[it] ?: "An alarm no longer here" } ?: "Any alarm")
            }
            Text(
                host.alarmNote,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        is RoutineTrigger.Timer -> {
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { pickTimer = true }, modifier = Modifier.fillMaxWidth()) {
                EuLabel(t.timerUid?.let { names[it] ?: "A timer no longer here" } ?: "Any timer")
            }
            Text(
                "Runs on ${host.device} when a countdown started on it reaches zero. A timer stopped early, or a stopwatch, doesn't start it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        is RoutineTrigger.Reminder -> {
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { pickReminder = true }, modifier = Modifier.fillMaxWidth()) {
                EuLabel(t.reminderUid?.let { uid -> names[uid]?.let { "Reminders in $it" } ?: "Reminders no longer here" } ?: "Any reminder")
            }
            Text(
                "Runs on ${host.device} when a reminder is marked done on it. Bringing the reminder back afterwards doesn't undo what the routine did.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        is RoutineTrigger.Recorded -> {
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { pickRecorded = true }, modifier = Modifier.fillMaxWidth()) {
                EuLabel(names[t.metricUid] ?: "Something no longer here")
            }
            Text(
                "Runs on ${host.device} each time a new entry is recorded on it, by hand or by a routine; an entry added for the past doesn't start it. " +
                    "For a level (“only when it is over 7”), add it under More › Only if; " +
                    "for the moment it gets there, choose “When a level is crossed”.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        is RoutineTrigger.AnyRecorded -> {
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { pickRecorded = true }, modifier = Modifier.fillMaxWidth()) { EuLabel(ANYTHING_RECORDED) }
            Text(
                "Runs on ${host.device} each time anything is recorded on it: a yes or no, a number, a text, a choice, a survey, a duration; " +
                    "not notes, alarms, timers or reminders, and not an entry added for the past. That is often: " +
                    "More › Only if (“has not run today”, a time of day) keeps it to when you want it. " +
                    "Started this way, its Ask steps are skipped, because each answer would start it again.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        is RoutineTrigger.Crossed -> {
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { pickCrossed = true }, modifier = Modifier.fillMaxWidth()) {
                EuLabel(names[t.metricUid] ?: "Something no longer here")
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = t.above, onClick = { onChange(t.copy(above = true)) }, label = { EuLabel("Goes above") })
                FilterChip(selected = !t.above, onClick = { onChange(t.copy(above = false)) }, label = { EuLabel("Goes below") })
            }
            // the field keeps what is typed ("7.", "-"); the trigger takes the number once it reads as one
            var levelText by remember(t.metricUid) { mutableStateOf(Routines.levelText(t.level)) }
            com.eumeter.look.EuOutlinedTextField(
                value = levelText,
                onValueChange = { v ->
                    levelText = v
                    v.trim().replace(',', '.').toDoubleOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() }?.let { onChange(t.copy(level = it)) }
                },
                label = { Text("Level") },
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !t.today, onClick = { onChange(t.copy(today = false)) }, label = { EuLabel("Its value") })
                FilterChip(selected = t.today, onClick = { onChange(t.copy(today = true)) }, label = { EuLabel("Today's total") })
            }
            Text(
                "Runs on ${host.device} when an entry recorded on it takes " + (if (t.today) "today's total" else "the value") +
                    (if (t.above) " above " else " below ") + Routines.levelText(t.level) +
                    ", and it was not there before that entry. Further entries beyond the level start nothing until it has come back." +
                    if (t.today) " Today is your own day, as everywhere in eumeter." else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        is RoutineTrigger.Room -> {
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { pickRoom = true }, modifier = Modifier.fillMaxWidth()) {
                EuLabel(t.roomUid?.let { uid -> rooms.firstOrNull { it.uid == uid }?.name?.ifBlank { "Room" } ?: "A room no longer here" } ?: "Any room")
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = t.enter, onClick = { onChange(t.copy(enter = true)) }, label = { EuLabel("Entered") })
                FilterChip(selected = !t.enter, onClick = { onChange(t.copy(enter = false)) }, label = { EuLabel("Left") })
            }
            Text(
                "Runs on ${host.device} each time you walk " + (if (t.enter) "into" else "out of") + " the room on it, session or not. " +
                    "What it records goes to the general record, never into the room. " +
                    "For a session's start or end, use “When a room's session starts” under Also when.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        is RoutineTrigger.Family -> {
            // the app as it is called now (a routine kept under "euclock" is eutime's); the stored row is not rewritten
            val appNow = com.eumeter.common.EuApps.current(t.app)
            val offer = remember(familyOffers, t.app, t.trigger) {
                familyOffers.firstOrNull { it.app == appNow }?.triggers?.firstOrNull { it.id == t.trigger }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { pickFamily = true }, modifier = Modifier.fillMaxWidth()) {
                EuLabel(appNow + " · " + (offer?.label ?: t.label.ifBlank { t.trigger }))
            }
            offer?.params?.forEach { p ->
                val v = t.params[p.key]?.takeIf { it.isNotBlank() && it != com.eumeter.common.FamilyTriggers.ANY }
                OutlinedButton(onClick = { pickParam = p }, modifier = Modifier.fillMaxWidth()) {
                    EuLabel(v?.let { x -> p.choices.firstOrNull { it.value == x }?.label ?: t.paramLabels[x] ?: x } ?: p.anyLabel)
                }
            }
            val note = offer?.note ?: familyOffers.firstOrNull { it.app == appNow }?.note
            Text(
                if (offer == null) "$appNow doesn't offer this on ${host.device} right now; the routine waits until it does."
                else note ?: "Fires on ${host.device} when $appNow says so.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        is RoutineTrigger.Hand -> Text(
            "Nothing starts it by itself. It runs from Run now, from its tile on home, or when a room's session or another routine calls it.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        is RoutineTrigger.Unknown -> Text(
            "This routine's trigger comes from a newer version of eumeter; it is kept as it is.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    }
    if (pickAlarm) {
        val alarms = remember(choices) { choices.filter { it.type == PanelInputType.ALARM } }
        MetricPickDialog(
            title = "Which alarm?",
            choices = alarms,
            extraTop = "Any alarm",
            onExtraTop = { onChange(RoutineTrigger.Alarm(null)); pickAlarm = false },
            onPick = { c -> onChange(RoutineTrigger.Alarm(c.uid)); pickAlarm = false },
            onDismiss = { pickAlarm = false },
        )
    }
    if (pickTimer) {
        MetricPickDialog(
            title = "Which timer?",
            choices = remember(choices) { choices.filter { it.type == PanelInputType.TIMER } },
            extraTop = "Any timer",
            onExtraTop = { onChange(RoutineTrigger.Timer(null)); pickTimer = false },
            onPick = { c -> onChange(RoutineTrigger.Timer(c.uid)); pickTimer = false },
            onDismiss = { pickTimer = false },
        )
    }
    if (pickReminder) {
        MetricPickDialog(
            title = "Reminders kept where?",
            choices = remember(choices) { choices.filter { it.type == PanelInputType.REMINDER } },
            extraTop = "Any reminder",
            onExtraTop = { onChange(RoutineTrigger.Reminder(null)); pickReminder = false },
            onPick = { c -> onChange(RoutineTrigger.Reminder(c.uid)); pickReminder = false },
            onDismiss = { pickReminder = false },
        )
    }
    if (pickRecorded) {
        MetricPickDialog(
            title = "When what is recorded?",
            choices = remember(choices) { choices.filter { Routines.recordable(it.type) } },
            extraTop = ANYTHING_RECORDED,
            onExtraTop = { onChange(RoutineTrigger.AnyRecorded()); pickRecorded = false },
            onPick = { c -> onChange(RoutineTrigger.Recorded(c.uid)); pickRecorded = false },
            onDismiss = { pickRecorded = false },
        )
    }
    if (pickCrossed) {
        MetricPickDialog(
            title = "A level of what?",
            choices = remember(choices) { choices.filter { Routines.levelable(it.type) } },
            // the level, direction and basis already set stay when only the metric changes
            onPick = { c -> onChange((t as? RoutineTrigger.Crossed)?.copy(metricUid = c.uid) ?: RoutineTrigger.Crossed(c.uid)); pickCrossed = false },
            onDismiss = { pickCrossed = false },
        )
    }
    if (pickRoom) {
        val r = t as? RoutineTrigger.Room
        if (r == null) pickRoom = false
        else RoomPickDialog(
            title = if (r.enter) "When which room is entered?" else "When which room is left?",
            rooms = rooms,
            extraTop = "Any room",
            emptyText = "No room here.",
            onPick = { room -> onChange(r.copy(roomUid = room?.uid)); pickRoom = false },
            onDismiss = { pickRoom = false },
        )
    }
    if (pickFamily) {
        FamilyTriggerPickDialog(
            offers = familyOffers, device = host.device,
            onPick = { app, offer ->
                onChange(RoutineTrigger.Family(app, offer.id, label = offer.label))
                pickFamily = false
            },
            onDismiss = { pickFamily = false },
        )
    }
    pickParam?.let { p ->
        val f = t as? RoutineTrigger.Family
        if (f == null) pickParam = null
        else ParamPickDialog(
            param = p,
            onPick = { c ->
                val params = if (c == null) f.params - p.key else f.params + (p.key to c.value)
                val labels = if (c == null) f.paramLabels else f.paramLabels + (c.value to c.label)
                onChange(f.copy(params = params, paramLabels = labels.filterKeys { it in params.values }))
                pickParam = null
            },
            onDismiss = { pickParam = null },
        )
    }
}

/** The chooser's first row for "when something is recorded": every recordable metric. */
internal const val ANYTHING_RECORDED = "Anything that is recorded"

/** One line of the editor that can be taken away (a further trigger, a room's call, a caller): the words, and ✕. */
@Composable
internal fun RemovableLine(
    text: String,
    removeLabel: String,
    onRemove: () -> Unit,
    onClick: (() -> Unit)? = null,
    about: String? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f).let { m -> if (onClick != null) m.clickable(onClick = onClick) else m }.padding(vertical = 8.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            if (about != null) Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onRemove) { Icon(Icons.Outlined.Close, contentDescription = removeLabel) }
    }
}

/** A routine in a chooser; [refusal] = why it cannot be chosen (shown, and the row does nothing). */
internal class RoutinePick(val routine: Routine, val about: String = "", val refusal: String? = null)

/** Routines to choose from, in the order they were made (never A–Z); a refused one says why. */
@Composable
internal fun RoutinePickDialog(
    title: String,
    rows: List<RoutinePick>,
    onPick: (Routine) -> Unit,
    onDismiss: () -> Unit,
    extraTop: String? = null,
    onExtraTop: () -> Unit = {},
) {
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    val shown = remember(rows, q) { rows.filter { foldMatches(q, it.routine.name) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (extraTop != null) {
                    FoldRow(extraTop, onClick = onExtraTop)
                    HorizontalDivider()
                }
                if (rows.size > 8) {
                    FoldSearchField(query, { query = it }, placeholder = "Find a routine")
                    Spacer(Modifier.height(6.dp))
                }
                Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                    shown.forEach { p ->
                        val name = p.routine.name.ifBlank { "Untitled routine" } + if (p.routine.enabled) "" else " (off)"
                        if (p.refusal == null) FoldRow(name, detail = p.about, onClick = { onPick(p.routine) })
                        else SelectionContainer {
                            Column(Modifier.fillMaxWidth().padding(start = 8.dp, top = 6.dp, bottom = 6.dp)) {
                                Text(name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f))
                                Text(p.refusal, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/** Rooms to choose from, in the order they live (where their doors stand), never A–Z. */
@Composable
internal fun RoomPickDialog(
    title: String,
    rooms: List<RoutineRoom>,
    onPick: (RoutineRoom?) -> Unit,
    onDismiss: () -> Unit,
    extraTop: String? = null,
    detail: (RoutineRoom) -> String = { "" },
    emptyText: String = "No room with sessions here.",
) {
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    val shown = remember(rooms, q) { rooms.filter { foldMatches(q, it.name) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (extraTop != null) {
                    FoldRow(extraTop, onClick = { onPick(null) })
                    HorizontalDivider()
                }
                if (rooms.size > 8) {
                    FoldSearchField(query, { query = it }, placeholder = "Find a room")
                    Spacer(Modifier.height(6.dp))
                }
                if (rooms.isEmpty()) Text(emptyText, style = MaterialTheme.typography.bodyMedium)
                Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                    shown.forEach { r -> FoldRow(r.name.ifBlank { "Room" }, detail = detail(r), onClick = { onPick(r) }) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

@Composable
private fun RecentRow(item: RoutineRecent, host: RoutineHost) {
    var tick by remember { mutableStateOf(0) }
    val live by produceState<Boolean?>(null, item.entryUid, tick) { value = host.entryLive(item.entryUid) }
    var ask by remember { mutableStateOf(false) }
    val clockHidden = com.eumeter.look.EuClock.hidden
    val time = remember(item.at, clockHidden) { java.text.SimpleDateFormat(if (clockHidden) "EEE yyyy/MM/dd" else "EEE yyyy/MM/dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date(item.at)) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        EuSelectable(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Column {
                Text("${item.metricName}: ${item.what}", style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(time + if (live == false) " · undone" else "", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (live == true) TextButton(onClick = { ask = true }) { EuLabel("Undo", color = MaterialTheme.colorScheme.error) }
    }
    if (ask) EuConfirm(
        title = "Undo this entry?",
        text = "${item.metricName}: ${item.what} leaves the record, on every device.",
        confirm = "Undo",
        destructive = true,
        onConfirm = { ask = false; host.undo(item.entryUid) { tick++ } },
        onDismiss = { ask = false },
    )
}

// ── A step's own small editor ────────────────────────────────────────────────

private val ASKABLE = RoutineValues.ASKABLE

@Composable
private fun StepDialog(
    step: RoutineStep,
    choices: List<RoutineChoice>,
    surveys: List<RoutineSurveyChoice>,
    askNote: String,
    onDone: (RoutineStep) -> Unit,
    onDismiss: () -> Unit,
) {
    var s by remember(step) { mutableStateOf(step) }
    var picking by remember { mutableStateOf(false) }
    val byUid = remember(choices) { choices.associateBy { it.uid } }
    val record = s as? RoutineStep.Record
    val ask = s as? RoutineStep.Ask
    val target = record?.let { byUid[it.metricUid] } ?: ask?.metricUid?.let { byUid[it] }
    val ready = when {
        record != null -> target != null && record.mode in RoutineValues.modesFor(target.type) && when (record.mode) {
            RecordMode.NUMBER -> record.number != null
            RecordMode.TEXT -> when (record.textMode) {
                TextMode.FIXED -> record.text.isNotBlank()
                TextMode.CYCLE -> record.list.any { it.isNotBlank() }
                TextMode.BY_TIME -> Routines.parseByTime(record.list).isNotEmpty()
            }
            else -> true
        }
        ask != null -> target != null || ask.surveyUid != null
        else -> false
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (record != null) "Record" else "Ask") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedButton(onClick = { picking = true }, modifier = Modifier.fillMaxWidth()) {
                    EuLabel(
                        target?.name
                            ?: ask?.surveyUid?.let { su -> surveys.firstOrNull { it.uid == su }?.title }
                            ?: "Choose…",
                    )
                }
                if (record != null && target != null) {
                    val modes = RoutineValues.modesFor(target.type)
                    Spacer(Modifier.height(8.dp))
                    if (modes.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        modes.forEach { m ->
                            FilterChip(
                                selected = record.mode == m,
                                onClick = { s = record.copy(mode = m) },
                                label = { EuLabel(when (m) { RecordMode.TRUE -> "Yes"; RecordMode.FALSE -> "No"; RecordMode.ADD -> "Add"; RecordMode.NUMBER -> "Set to"; RecordMode.TEXT -> "Text" }) },
                            )
                        }
                    }
                    when (record.mode) {
                        RecordMode.ADD, RecordMode.NUMBER -> {
                            var text by remember(record.id, record.mode) { mutableStateOf(record.number?.let(::num) ?: if (record.mode == RecordMode.ADD) "1" else "") }
                            LaunchedEffect(Unit) { if (record.mode == RecordMode.ADD && record.number == null) s = record.copy(number = 1.0) }
                            com.eumeter.look.EuOutlinedTextField(
                                value = text,
                                onValueChange = { v -> text = v; s = record.copy(number = v.trim().replace(',', '.').toDoubleOrNull()) },
                                label = { Text(if (record.mode == RecordMode.ADD) "Add" else "Value") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        RecordMode.TEXT -> {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextMode.values().forEach { tm ->
                                    FilterChip(
                                        selected = record.textMode == tm,
                                        onClick = { s = record.copy(textMode = tm) },
                                        label = { EuLabel(when (tm) { TextMode.FIXED -> "Fixed"; TextMode.CYCLE -> "Cycle"; TextMode.BY_TIME -> "By time of day" }) },
                                    )
                                }
                            }
                            when (record.textMode) {
                                TextMode.FIXED -> com.eumeter.look.EuOutlinedTextField(
                                    value = record.text,
                                    onValueChange = { s = record.copy(text = it) },
                                    label = { Text("Text") },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                TextMode.CYCLE, TextMode.BY_TIME -> {
                                    var text by remember(record.id, record.textMode) { mutableStateOf(record.list.joinToString("\n")) }
                                    com.eumeter.look.EuOutlinedTextField(
                                        value = text,
                                        onValueChange = { v -> text = v; s = record.copy(list = v.split('\n')) },
                                        label = { Text(if (record.textMode == TextMode.CYCLE) "One per line, in order" else "One per line: HH:mm=value") },
                                        placeholder = { Text(if (record.textMode == TextMode.CYCLE) "morning\nafternoon\nevening" else "06:00=morning\n12:00=afternoon\n17:00=evening") },
                                        minLines = 3,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                            Text(
                                "{time}, {date} and {routine} are filled in when it fires." +
                                    if (record.textMode == TextMode.CYCLE) " The next value is taken each day it fires." else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        else -> Unit
                    }
                }
                if (ask != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        askNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = { FilledTonalButton(onClick = { onDone(s) }, enabled = ready) { EuLabel("Done") } },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
    if (picking) {
        if (record != null) {
            MetricPickDialog(
                title = "Record into",
                choices = choices.filter { RoutineValues.canRecord(it.type) },
                onPick = { c ->
                    val modes = RoutineValues.modesFor(c.type)
                    s = record.copy(metricUid = c.uid, mode = if (record.mode in modes) record.mode else modes.first())
                    picking = false
                },
                onDismiss = { picking = false },
            )
        } else if (ask != null) {
            MetricPickDialog(
                title = "Ask for",
                choices = choices.filter { it.type in ASKABLE },
                surveys = surveys,
                onPick = { c -> s = ask.copy(metricUid = c.uid, surveyUid = null); picking = false },
                onPickSurvey = { sv -> s = ask.copy(metricUid = null, surveyUid = sv.uid); picking = false },
                onDismiss = { picking = false },
            )
        }
    }
}

/**
 * A metric chooser in the family's folded shape (FoldedGroups): one group
 * per place, in the order places and tiles sit (RoutineCatalog.choices) —
 * never A–Z — and a search that opens whatever matches.
 */
@Composable
internal fun MetricPickDialog(
    title: String,
    choices: List<RoutineChoice>,
    onPick: (RoutineChoice) -> Unit,
    onDismiss: () -> Unit,
    surveys: List<RoutineSurveyChoice> = emptyList(),
    onPickSurvey: (RoutineSurveyChoice) -> Unit = {},
    extraTop: String? = null,
    onExtraTop: () -> Unit = {},
) {
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    // Items are Any: a metric choice or a survey choice.
    val groups = remember(choices, surveys, q) {
        val shown = choices.filter { foldMatches(q, it.name, it.type.displayName, it.place) }
        val places = LinkedHashMap<String, MutableList<Any>>()
        shown.forEach { places.getOrPut(it.place) { mutableListOf() }.add(it) }
        val out = places.map { (place, items) -> FoldGroup<Any>("p:$place", place, items) }.toMutableList()
        val sv = surveys.filter { foldMatches(q, it.title, "survey") }
        if (sv.isNotEmpty()) out += FoldGroup<Any>("surveys", "Surveys", sv)
        out.toList()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (extraTop != null) {
                    FoldRow(extraTop, onClick = onExtraTop)
                    HorizontalDivider()
                }
                FoldSearchField(query, { query = it })
                Spacer(Modifier.height(6.dp))
                FoldedGroups(
                    groups = groups, query = q,
                    itemKey = { (it as? RoutineChoice)?.let { c -> "m:" + c.uid } ?: ("s:" + (it as RoutineSurveyChoice).uid) },
                    maxHeight = 380.dp,
                    emptyText = "Nothing to choose from yet.", noMatchText = "Nothing matches “$q”.",
                ) { item ->
                    when (item) {
                        is RoutineChoice -> FoldRow(item.name, detail = item.type.displayName, onClick = { onPick(item) })
                        is RoutineSurveyChoice -> FoldRow(item.title, detail = "Survey", onClick = { onPickSurvey(item) })
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/**
 * TRIGGERS FROM THE FAMILY (R2), in the family's folded shape: one group per
 * app that offers any, in the family's order (EuApps.ALL, never A–Z), its
 * triggers in the order the app lists them; a search opens what matches.
 */
@Composable
private fun FamilyTriggerPickDialog(
    offers: List<com.eumeter.common.FamilyTriggers.Offers>,
    device: String,
    onPick: (String, com.eumeter.common.FamilyTriggers.Offer) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    val groups = remember(offers, q) {
        offers.mapNotNull { o ->
            val shown = o.triggers.filter { foldMatches(q, it.label, o.app) }.map { o.app to it }
            if (shown.isEmpty()) null else FoldGroup(o.app, o.app, shown)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("When an app says so") },
        text = {
            Column {
                if (offers.sumOf { it.triggers.size } > 6) {
                    FoldSearchField(query, { query = it })
                    Spacer(Modifier.height(6.dp))
                }
                FoldedGroups(
                    groups = groups, query = q,
                    itemKey = { (app, t) -> app + ":" + t.id },
                    maxHeight = 380.dp,
                    emptyText = "No family app on $device offers a trigger yet.", noMatchText = "Nothing matches “$q”.",
                ) { (app, t) -> FoldRow(t.label, onClick = { onPick(app, t) }) }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/** One parameter of a family trigger: "any" first, then the app's choices in its own order. */
@Composable
private fun ParamPickDialog(
    param: com.eumeter.common.FamilyTriggers.Param,
    onPick: (com.eumeter.common.FamilyTriggers.Choice?) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    val shown = remember(param, q) { param.choices.filter { foldMatches(q, it.label) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(param.label) },
        text = {
            Column {
                FoldRow(param.anyLabel, onClick = { onPick(null) })
                HorizontalDivider()
                if (param.choices.size > 8) {
                    FoldSearchField(query, { query = it })
                    Spacer(Modifier.height(6.dp))
                }
                Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                    shown.forEach { c -> FoldRow(c.label, onClick = { onPick(c) }) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

// ── A routine's Ask ──────────────────────────────────────────────────────────

/**
 * WHAT A ROUTINE ASKS, answered here: the metric's value in the kind of
 * input it takes (Yes/No, a number, a choice, a text), saved as an ordinary
 * entry of the general record. Opened from the routine's notification, or
 * straight away when eumeter was in front.
 */
// ── A routine's Ask ──────────────────────────────────────────────────────────

/**
 * WHAT A ROUTINE ASKS, answered here: the metric's value in the kind of
 * input it takes (Yes/No, a number, a choice, a text), saved as an ordinary
 * entry of the general record. Opened from the routine's notification, or
 * straight away when eumeter was in front.
 */
@Composable
fun RoutineAskScreen(
    title: String,
    metric: RoutineAskMetric?,
    onAnswer: (numeric: Double?, int: Long?, bool: Boolean?, text: String?) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val m = metric
    Column(modifier.fillMaxSize()) {
        EuTopBar(title.ifBlank { "Routine" }, onBack = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            if (m == null) return@Column
            SelectionContainer { Text(m.name.ifBlank { m.type.displayName }, style = MaterialTheme.typography.headlineSmall) }
            m.description?.takeIf { it.isNotBlank() }?.let {
                SelectionContainer { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Spacer(Modifier.height(16.dp))
            when (m.type) {
                PanelInputType.BOOLEAN -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilledTonalButton(onClick = { onAnswer(null, null, true, null) }) { EuLabel("Yes") }
                    FilledTonalButton(onClick = { onAnswer(null, null, false, null) }) { EuLabel("No") }
                }
                PanelInputType.NUMERIC, PanelInputType.INTEGER -> {
                    var text by remember { mutableStateOf("") }
                    val v = text.trim().replace(',', '.').toDoubleOrNull()
                    com.eumeter.look.EuOutlinedTextField(
                        value = text, onValueChange = { text = it },
                        label = { Text("Value" + (m.unit?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "")) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    FilledTonalButton(enabled = v != null, onClick = {
                        if (m.type == PanelInputType.INTEGER) onAnswer(null, Math.round(v!!), null, null)
                        else onAnswer(v, null, null, null)
                    }) { EuLabel("Save") }
                }
                PanelInputType.MULTIPLE_CHOICE -> {
                    val options = remember(m.config) {
                        runCatching {
                            val a = org.json.JSONObject(m.config ?: "{}").optJSONArray("options")
                            (0 until (a?.length() ?: 0)).map { a!!.getString(it) }
                        }.getOrDefault(emptyList())
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        options.forEach { o ->
                            FilledTonalButton(onClick = { onAnswer(null, null, null, o) }, modifier = Modifier.fillMaxWidth()) { EuLabel(o) }
                        }
                    }
                }
                PanelInputType.STRING -> {
                    var text by remember { mutableStateOf("") }
                    com.eumeter.look.EuOutlinedTextField(value = text, onValueChange = { text = it }, label = { Text("Text") }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(12.dp))
                    FilledTonalButton(enabled = text.isNotBlank(), onClick = { onAnswer(null, null, null, text.trim()) }) { EuLabel("Save") }
                }
                else -> Text(
                    "This kind is answered on its tile.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onBack) { EuLabel("Not now") }
        }
    }
}
