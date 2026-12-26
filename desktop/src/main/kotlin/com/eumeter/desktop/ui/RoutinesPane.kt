package com.eumeter.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.eumeter.common.EuApps
import com.eumeter.common.FamilyTriggers
import com.eumeter.desktop.model.T
import com.eumeter.desktop.store.DesktopRoutines
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.routine.Routine
import com.eumeter.ui.routine.RoutineAskMetric
import com.eumeter.ui.routine.RoutineHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * ROUTINES ON THE DESKTOP (docs/DESKTOP_PARITY.md #1): Settings › Routines,
 * a routine's editor and a routine's Ask — ui-core's shared screens (the
 * phone's own, routine/RoutineScreens.kt), fed from the main record.
 */

private class DeskRoutineHost(private val store: DesktopStore) : RoutineHost {
    override val device = "this computer"
    override val alarmNote = "Fires on the phone once the alarm is turned off, never while it rings, never on a snooze. " +
        "On this computer an alarm is only a notification, so it never fires here."
    override val askNote = "Asked with its own input: a notification when the routine fires, and the question waiting in eumeter's window."
    override fun save(r: Routine) { DesktopRoutines.save(store, r) }
    override fun delete(uid: String) = DesktopRoutines.delete(store, uid)
    override suspend fun entryLive(uid: String) = DesktopRoutines.entryLive(store, uid)
    override fun undo(entryUid: String, done: () -> Unit) { DesktopRoutines.undo(store, entryUid); done() }
    /** Run now: the running engine's own firing path (one made for the press when none runs), off the window's thread. */
    override fun runNow(r: Routine) {
        val engine = com.eumeter.desktop.FamilyDoor.routines ?: com.eumeter.desktop.store.DesktopRoutineEngine(store)
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch { runCatching { engine.runNow(r) } }
    }
    override fun setRoomCall(roomUid: String, start: Boolean, routineUid: String, on: Boolean) = DesktopRoutines.setRoomCall(store, roomUid, start, routineUid, on)
    private fun engine() = com.eumeter.desktop.FamilyDoor.routines ?: com.eumeter.desktop.store.DesktopRoutineEngine(store)
    override suspend fun conditionHolds(r: Routine): Boolean? = withContext(Dispatchers.IO) { engine().conditionHolds(r) }
    /** "Not run today: condition not met" for the list (judged when shown, never stored). */
    suspend fun notRunNote(r: Routine): String? = withContext(Dispatchers.IO) { engine().notRunNote(r) }
}

/** The triggers the running desktop family apps offer, in the family's order (EuApps.ALL). */
suspend fun desktopFamilyOffers(): List<FamilyTriggers.Offers> = withContext(Dispatchers.IO) {
    coroutineScope {
        EuApps.WITH_DOOR.filter { it != EuApps.EUMETER && it.desktopProgram != null }
            .map { app -> async { runCatching { com.eumeter.desk.DeskTriggers.offersOf(app) }.getOrNull() } }
            .awaitAll().filterNotNull()
    }
}

/** A routine tile's "Edit the routine": the routine to open when Settings › Routines next shows (MainScaffold sets it). */
object DesktopRoutineOpen {
    var uid by mutableStateOf<String?>(null)
    /** The gear's "Manage routines" on home: Settings opens at the routines' list. */
    var list by mutableStateOf(false)
}

/** Settings › Routines and a routine's editor, in place of the settings page until [onClose]. */
@Composable
fun RoutinesPane(store: DesktopStore, onClose: () -> Unit) {
    val rev by store.revision.collectAsState()
    var editing by remember { mutableStateOf<String?>(DesktopRoutineOpen.uid.also { DesktopRoutineOpen.uid = null }) }
    // asked again while the pane already shows (another tile's gear)
    DesktopRoutineOpen.uid?.let { editing = it; DesktopRoutineOpen.uid = null }
    var creating by remember { mutableStateOf(false) }
    val routines = remember(rev) { DesktopRoutines.routines(store) }
    val choices = remember(rev) { DesktopRoutines.choices(store) }
    val surveys = remember(rev) { DesktopRoutines.surveys(store) }
    val rooms = remember(rev) { DesktopRoutines.rooms(store) }
    var offers by remember { mutableStateOf<List<FamilyTriggers.Offers>>(emptyList()) }
    LaunchedEffect(Unit) { offers = desktopFamilyOffers() }
    val recent by DesktopRoutines.recent.collectAsState()
    val host = remember(store) { DeskRoutineHost(store) }

    Box(Modifier.fillMaxSize()) {
        val uid = editing
        if (uid != null || creating) {
            androidx.compose.runtime.key(uid ?: "new") {
                com.eumeter.ui.routine.RoutineEditorScreen(
                    uid = uid,
                    load = { uid?.let { DesktopRoutines.get(store, it) } ?: DesktopRoutines.newRoutine() },
                    choices = choices,
                    surveys = surveys,
                    familyOffers = offers,
                    recentAll = recent,
                    host = host,
                    onBack = { editing = null; creating = false },
                    routines = routines,
                    rooms = rooms,
                )
            }
        } else {
            com.eumeter.ui.routine.RoutinesScreen(
                routines = routines,
                choices = choices,
                onBack = onClose,
                onOpen = { editing = it },
                onNew = { creating = true },
                onRunNow = host::runNow,
                rooms = rooms,
                notRunNote = host::notRunNote,
            )
        }
    }
}

/**
 * A ROUTINE'S ASK, waiting in eumeter's window: the first one comes up as a
 * dialog holding the shared Ask screen (a Yes/No, a number, a choice, a text),
 * saved as an ordinary entry of the general record. A survey or a note opens
 * where it is answered on this computer.
 */
@Composable
fun RoutineAskHost(store: DesktopStore, onTakeSurvey: (Long) -> Unit, onOpenNote: (String) -> Unit) {
    val asks by DesktopRoutines.asks.collectAsState()
    val ask = asks.firstOrNull() ?: return
    LaunchedEffect(ask.id) {
        DesktopRoutines.survey(store, ask.surveyUid)?.let { s ->
            DesktopRoutines.answered(ask.id); onTakeSurvey(s.optLong("id")); return@LaunchedEffect
        }
        val m = DesktopRoutines.generalMetric(store, ask.metricUid)
        if (m == null) { DesktopRoutines.answered(ask.id); return@LaunchedEffect }
        when (val type = DesktopRoutines.typeOf(m)) {
            PanelInputType.SURVEY -> {
                val sid = m.optLong("surveyId", 0L).takeIf { it > 0 }
                DesktopRoutines.answered(ask.id)
                if (sid != null) onTakeSurvey(sid)
            }
            else -> if (type.isNoteLike) { DesktopRoutines.answered(ask.id); onOpenNote(m.optString("uid")) }
        }
    }
    val m = remember(ask.id) { DesktopRoutines.generalMetric(store, ask.metricUid) } ?: return
    val type = DesktopRoutines.typeOf(m)
    if (type == PanelInputType.SURVEY || type.isNoteLike) return
    Dialog(onDismissRequest = { DesktopRoutines.answered(ask.id) }) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.width(460.dp).height(440.dp),
        ) {
            com.eumeter.ui.routine.RoutineAskScreen(
                title = ask.routineName,
                metric = RoutineAskMetric(m.optString("name"), type, m.optString("description").ifBlank { null },
                    m.optString("unit").ifBlank { null }, m.optString("config").ifBlank { null }),
                onAnswer = { n, i, b, t ->
                    store.row(T.METRICS, m.optString("uid"))?.let { row ->
                        Ops.logEntry(store, row, valueNumeric = n, valueInt = i, valueBool = b, valueText = t)
                    }
                    DesktopRoutines.answered(ask.id)
                },
                onBack = { DesktopRoutines.answered(ask.id) },
            )
        }
    }
}
