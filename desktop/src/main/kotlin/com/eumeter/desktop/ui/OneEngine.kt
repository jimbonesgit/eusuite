package com.eumeter.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.DesktopTimers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * WHAT RUNS ONCE FOR THE WHOLE PROGRAM, however many windows draw its tabs (Shell.kt): the timers, reminders, alarms'
 * notes, period resets, routines, and what eutime and the other family apps ask. Kept by the window with the strip,
 * which is composed for as long as eumeter runs, shown or not.
 */
@Composable
internal fun OneEngine(
    store: DesktopStore,
    shell: Shell,
    timers: DesktopTimers,
    /** The room the person is in, in whichever window. */
    roomNow: OpenRoomHandle?,
    editRoutine: (String) -> Unit,
) {
    androidx.compose.runtime.DisposableEffect(timers) {
        timers.restore()
        onDispose { timers.close() }
    }
    // EUTIME'S WAY IN (docs/EUTIME.md C5): its list and edits of eumeter's
    // alarms, timers and reminders, answered from the main record on the UI
    // thread (as every other door ask). Nothing rings from here: the
    // ticker below and the timers above stay the one engine.
    androidx.compose.runtime.DisposableEffect(store, timers) {
        val clock = com.eumeter.desktop.store.ClockDesk(store, timers)
        val handler: (String, String?) -> String? = { op, arg ->
            kotlinx.coroutines.runBlocking {
                kotlinx.coroutines.withTimeoutOrNull(3_000) { withContext(Dispatchers.Main) { clock.answer(op, arg) } }
            }
        }
        com.eumeter.desktop.FamilyDoor.onClock = handler
        onDispose { if (com.eumeter.desktop.FamilyDoor.onClock === handler) com.eumeter.desktop.FamilyDoor.onClock = null }
    }
    // eutime's clock-use rows on this computer (its Data › "Let eumeter record these"), sealed into
    // the main record as the phone seals them (DesktopFamilyUse; FamilyUseFiles reads them)
    androidx.compose.runtime.LaunchedEffect(store) { com.eumeter.desktop.store.DesktopFamilyUse.loop(store) }
    // ROUTINES (docs/ROUTINES.md; DESKTOP_PARITY #1): time slots looked at
    // every 30 s on the main record; family apps' firings come through the
    // door. The same derived uids as the phone, so a slot both fire is one row.
    val routineEngine = remember(store) { com.eumeter.desktop.store.DesktopRoutineEngine(store) }
    // another family app's `capture` writes into the main record, after the person's say (DesktopCapture)
    androidx.compose.runtime.DisposableEffect(store) {
        com.eumeter.desktop.FamilyDoor.captureStore = store
        onDispose { if (com.eumeter.desktop.FamilyDoor.captureStore === store) com.eumeter.desktop.FamilyDoor.captureStore = null }
    }
    // A ROUTINE'S HOME TILE (WidgetKind.ROUTINE): runs through this engine, says when it last ran,
    // and its gear opens the routine (Settings › Routines).
    if (!store.roomMode) androidx.compose.runtime.DisposableEffect(routineEngine) {
        val runs = java.io.File(com.eumeter.desktop.store.Prefs.dir, "routine-runs.json")
        com.eumeter.ui.routine.RoutineRuns.load(runCatching { runs.readText() }.getOrNull())
        com.eumeter.ui.routine.RoutineRuns.save = { json -> runCatching { com.eumeter.common.SafeFile.writeText(runs, json) } }
        com.eumeter.ui.routine.RoutineTiles.exists = { uid -> !store.roomMode && com.eumeter.desktop.store.DesktopRoutines.get(store, uid)?.isGeneral == true }
        com.eumeter.ui.routine.RoutineTiles.run = { uid ->
            val r = if (store.roomMode) null else com.eumeter.desktop.store.DesktopRoutines.get(store, uid)?.takeIf { it.isGeneral }
            if (r != null) kotlin.concurrent.thread(isDaemon = true, name = "routine-tile") { runCatching { routineEngine.runNow(r) } }
            r != null
        }
        com.eumeter.ui.routine.RoutineTiles.edit = { uid -> editRoutine(uid) }
        // "Not run today: condition not met" on the tile (docs/ROUTINES.md §11.2): judged when asked, never stored
        com.eumeter.ui.routine.RoutineTiles.note = { uid ->
            withContext(Dispatchers.IO) {
                com.eumeter.desktop.store.DesktopRoutines.get(store, uid)?.takeIf { it.onlyIf != null }?.let { routineEngine.notRunNote(it) }
            }
        }
        onDispose {
            com.eumeter.ui.routine.RoutineTiles.note = null
            com.eumeter.ui.routine.RoutineTiles.run = null
            com.eumeter.ui.routine.RoutineTiles.exists = null
            com.eumeter.ui.routine.RoutineTiles.edit = null
        }
    }
    androidx.compose.runtime.DisposableEffect(routineEngine) {
        com.eumeter.desktop.FamilyDoor.routines = routineEngine
        onDispose { if (com.eumeter.desktop.FamilyDoor.routines === routineEngine) com.eumeter.desktop.FamilyDoor.routines = null }
    }
    // EUMETER'S OWN EVENTS start routines (docs/ROUTINES.md §11.1, R3): a timer ending, a reminder
    // marked done, an entry recorded here. Asked at once whether anything wants it (most entries start
    // nothing), then run off the thread that told, as a routine's tile runs.
    if (!store.roomMode) androidx.compose.runtime.DisposableEffect(routineEngine) {
        val listener: (com.eumeter.desktop.store.DesktopRoutineEvents.Event) -> Unit = { e ->
            if (routineEngine.wanted(e)) kotlin.concurrent.thread(isDaemon = true, name = "routine-event") { runCatching { routineEngine.onEvent(e) } }
        }
        com.eumeter.desktop.store.DesktopRoutineEvents.listener = listener
        onDispose { if (com.eumeter.desktop.store.DesktopRoutineEvents.listener === listener) com.eumeter.desktop.store.DesktopRoutineEvents.listener = null }
    }
    // A ROOM ENTERED OR LEFT starts routines (H7): the room open in this window, as it changes.
    // The first telling (the room the window opened in) starts nothing.
    val roomUidNow = roomNow?.store?.roomUid?.takeIf { it.isNotBlank() }
    if (!store.roomMode) LaunchedEffect(routineEngine, roomUidNow) {
        runCatching { withContext(Dispatchers.IO) { routineEngine.onRoom(roomUidNow) } }
    }
    LaunchedEffect(routineEngine) {
        while (true) {
            runCatching { withContext(Dispatchers.IO) { routineEngine.tick() } }
            // A ROOM CALLS A ROUTINE (docs/ROUTINES.md §11.3): the room folders are looked at
            // only while some room names a routine for its session's start or end.
            if (!store.roomMode) runCatching {
                withContext(Dispatchers.IO) {
                    val rulesOf = { uid: String -> com.eumeter.common.HouseRules.of(store.row(com.eumeter.desktop.model.T.ROOMS, uid)?.optString("config")) }
                    val anyCalls = store.rows(com.eumeter.desktop.model.T.ROOMS).any { r ->
                        r.isLive && com.eumeter.common.HouseRules.of(r.optString("config")).let { it.startRoutine != null || it.endRoutine != null }
                    }
                    if (anyCalls) routineEngine.onSessions(
                        com.eumeter.desktop.store.SessionsHere.runningByRoom(store)
                            .filter { com.eumeter.desktop.store.SessionsHere.follows(it.value, store.writerId) }
                            .map { com.eumeter.ui.routine.RoomCalls.Live(it.value.optString("uid"), it.key, it.value.optLong("startedAt")) },
                        rulesOf,
                    )
                }
            }
            kotlinx.coroutines.delay(30_000L)
        }
    }
    // Reminders fire natively (DesktopNotifs) while the app runs; the phone
    // covers every other hour. Firings converge by derived uid, so both
    // devices notifying is one row, never two.
    val reminderTicker = remember(store) { com.eumeter.desktop.store.ReminderTicker(store) }
    LaunchedEffect(reminderTicker) {
        var lastCheck = System.currentTimeMillis()
        while (true) {
            kotlinx.coroutines.delay(30_000L)
            val now = System.currentTimeMillis()
            runCatching { reminderTicker.tick(lastCheck, now) }
            // Alarms: one quiet notification each; the phone does the ringing.
            runCatching { reminderTicker.tickAlarms(lastCheck, now) }
            // Reminder dots an hour old go out, notification or not.
            com.eumeter.desktop.store.DesktopNotifs.expire(now)
            // Answered on the phone (or done in the manager): the notification
            // here is withdrawn and its dot goes with it.
            runCatching {
                reminderTicker.answeredElsewhere(com.eumeter.desktop.store.DesktopNotifs.shown.mapValues { it.value.fireUid })
                    .forEach(com.eumeter.desktop.store.DesktopNotifs::answered)
            }
            // The same for an alarm: turned off on the phone and synced in, its note here comes down.
            runCatching {
                reminderTicker.alarmsAnsweredElsewhere(com.eumeter.desktop.store.DesktopNotifs.alarmsShown())
                    .forEach(com.eumeter.desktop.store.DesktopNotifs::alarmAnswered)
            }
            lastCheck = now
        }
    }
    // PERIOD RESETS, generated HERE too. The desktop used to receive its
    // reset boundaries only from the phone, so a desktop left running past
    // a boundary showed the old period until the phone happened to sync
    // ("desktop showing stale stuff even after reset period" — Jim).
    // Same derived identity as the phone (SyncStamp.resetUid from the local
    // calendar date), so both devices minting the same boundary converge on
    // one row. Once a minute, like the phone; rooms included.
    val resetTicker = remember(store) { com.eumeter.desktop.store.ResetTicker(store) }
    LaunchedEffect(resetTicker) {
        while (true) {
            runCatching { withContext(Dispatchers.IO) { resetTicker.tick() } }
            shell.roomStores.values.toList().forEach { rs ->
                runCatching { withContext(Dispatchers.IO) { com.eumeter.desktop.store.ResetTicker(rs).tick() } }
            }
            kotlinx.coroutines.delay(60_000L)
        }
    }
}
