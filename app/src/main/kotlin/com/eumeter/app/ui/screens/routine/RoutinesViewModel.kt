package com.eumeter.app.ui.screens.routine

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.data.routine.RoutineCatalog
import com.eumeter.app.data.routine.RoutineStore
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.app.domain.usecase.LogMetricEntryUseCase
import com.eumeter.app.domain.usecase.ResolvedSession
import com.eumeter.ui.routine.Routine
import com.eumeter.ui.routine.RoutineStep
import com.eumeter.ui.routine.RoutineTrigger
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import com.eumeter.app.ui.toPanelBox
import com.eumeter.ui.model.doorRoomId
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Settings › Routines, a routine's editor and a routine's Ask (docs/ROUTINES.md). */
@HiltViewModel
class RoutinesViewModel @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
    private val store: RoutineStore,
    private val catalog: RoutineCatalog,
    private val metricRepository: MetricRepository,
    private val logMetricEntry: LogMetricEntryUseCase,
    private val engine: com.eumeter.app.data.routine.RoutineEngine,
    private val roomDao: com.eumeter.app.data.local.dao.RoomDao,
    private val panelRepository: com.eumeter.app.domain.repository.PanelRepository,
) : ViewModel() {
    val routines: StateFlow<List<Routine>> = store.routines
    val recent: StateFlow<List<RoutineStore.Recent>> = store.recent

    private val _choices = MutableStateFlow<List<RoutineCatalog.Choice>>(emptyList())
    /** The general record's metrics, in the order they live. */
    val choices: StateFlow<List<RoutineCatalog.Choice>> = _choices

    private val _surveys = MutableStateFlow<List<RoutineCatalog.SurveyChoice>>(emptyList())
    val surveys: StateFlow<List<RoutineCatalog.SurveyChoice>> = _surveys

    private val _familyOffers = MutableStateFlow<List<com.eumeter.common.FamilyTriggers.Offers>>(emptyList())
    /**
     * Triggers other family apps offer (R2), one entry per installed app that
     * lists any, in the family's own order (EuApps.ALL) — apps that offer
     * none are simply not here.
     */
    val familyOffers: StateFlow<List<com.eumeter.common.FamilyTriggers.Offers>> = _familyOffers

    /**
     * THE ROOMS, for a routine's editor (docs/ROUTINES.md §11.3): which
     * room's session calls a routine (its house rules), and "a session is
     * running in …". In the order rooms LIVE, where their doors stand
     * (Manage › Rooms' order, roomsInDoorOrder), never the DAO's A–Z.
     */
    val rooms: StateFlow<List<com.eumeter.ui.routine.RoutineRoom>> = kotlinx.coroutines.flow.combine(
        roomDao.observeRooms(), panelRepository.observePanelsWithMetrics(),
    ) { rooms, panels ->
        val live = rooms.filter { it.deletedAt == null && !it.isArchived }
        val boxes = panels.map { pwm ->
            com.eumeter.app.widget.ChooserPanel(
                id = pwm.panel.id, page = pwm.panel.gridPage, row = pwm.panel.gridRow, col = pwm.panel.gridCol,
                roomId = pwm.panel.roomId, drawerUid = pwm.panel.drawerUid, doorRoomId = pwm.panel.toPanelBox().doorRoomId,
            )
        }
        val byId = live.associateBy { it.id }
        com.eumeter.app.widget.roomsInDoorOrder(boxes, live.map { com.eumeter.app.widget.ChooserRoom(it.id, it.uid, it.name, it.parentRoomUid) })
            .mapNotNull { (r, title) ->
                val room = byId[r.id] ?: return@mapNotNull null
                val rules = com.eumeter.common.HouseRules.of(room.config)
                com.eumeter.ui.routine.RoutineRoom(
                    uid = room.uid, name = title,
                    usesSessions = runCatching { org.json.JSONObject(room.config).optBoolean("requireSession", true) }.getOrDefault(true),
                    startRoutines = rules.startRoutines, endRoutines = rules.endRoutines,
                )
            }
    }.stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * A room's session start or end also calls [routineUid] ([on]), or no longer does:
     * written into the room's own house rules through the room's one update
     * path, exactly as its settings write it (HouseRules.into keeps every
     * other rule and key).
     */
    fun setRoomCall(roomUid: String, start: Boolean, routineUid: String, on: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val room = roomDao.getAllRoomsForBackup().firstOrNull { it.uid == roomUid && it.deletedAt == null } ?: return@launch
            val rules = com.eumeter.common.HouseRules.of(room.config)
            fun changed(l: List<String>) = if (on) l + routineUid else l - routineUid
            val next = if (start) rules.withStart(changed(rules.startRoutines)) else rules.withEnd(changed(rules.endRoutines))
            if (next != rules) roomDao.updateRoom(room.copy(config = com.eumeter.common.HouseRules.into(room.config, next)))
        }
    }

    suspend fun conditionHolds(r: Routine): Boolean? = withContext(Dispatchers.IO) { engine.conditionHolds(r) }

    /** "Not run today: condition not met" for the list (judged when shown, never stored). */
    suspend fun notRunNote(r: Routine): String? = withContext(Dispatchers.IO) { engine.notRunNote(r) }

    init { refresh() }

    fun refresh() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { _choices.value = catalog.choices() }
            runCatching { _surveys.value = catalog.surveys() }
        }
        viewModelScope.launch(Dispatchers.IO) {
            // asked side by side: each absent or slow app costs at most the seam's timeout, once
            val apps = com.eumeter.common.EuApps.WITH_DOOR.filter { it != com.eumeter.common.EuApps.EUMETER && it.androidPackage != null }
            val found = apps.map { app -> async { runCatching { com.eumeter.seam.EuTriggers.offersOf(appContext, app) }.getOrNull() } }.awaitAll()
            _familyOffers.value = found.filterNotNull()
        }
    }

    fun get(uid: String): Routine? = store.get(uid)

    /** A new routine: at 17:00 every day, or — from an alarm's settings — when that alarm is turned off. */
    suspend fun newRoutine(alarmMetricId: Long?): Routine {
        val alarmUid = alarmMetricId?.let { withContext(Dispatchers.IO) { catalog.uidOf(it) } }
        val now = System.currentTimeMillis()
        return Routine(
            uid = SyncStamp.newUid(),
            name = if (alarmUid != null) "Morning" else "",
            trigger = if (alarmUid != null) RoutineTrigger.Alarm(alarmUid) else RoutineTrigger.Time(17, 0),
            steps = emptyList<RoutineStep>(),
            createdAt = now,
            updatedAt = now,
        )
    }

    fun save(r: Routine) { viewModelScope.launch(Dispatchers.IO) { store.save(r) } }

    /** Run now: the engine's own firing path, at once; the schedule is untouched. */
    fun runNow(r: Routine) = engine.runNow(r)

    fun delete(uid: String) { viewModelScope.launch(Dispatchers.IO) { store.delete(uid) } }

    /** Is the entry a routine wrote still in the record (not undone, here or elsewhere)? */
    suspend fun entryLive(uid: String): Boolean = withContext(Dispatchers.IO) { metricRepository.getEntryByUid(uid) != null }

    /** Undo one entry a routine wrote: the ordinary delete (a tombstone that travels). */
    fun undo(entryUid: String, done: () -> Unit = {}) {
        viewModelScope.launch(Dispatchers.IO) {
            metricRepository.getEntryByUid(entryUid)?.let { metricRepository.deleteEntry(it) }
            withContext(Dispatchers.Main) { done() }
        }
    }

    // ── Ask ──────────────────────────────────────────────────────────────

    suspend fun metric(id: Long): Metric? = withContext(Dispatchers.IO) { metricRepository.getMetricById(id) }

    /** The person's answer to a routine's Ask: an ordinary entry, general record. */
    fun answer(metricId: Long, numeric: Double? = null, int: Long? = null, bool: Boolean? = null, text: String? = null, done: () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            logMetricEntry(
                metricId = metricId, valueNumeric = numeric, valueInt = int, valueBool = bool, valueText = text,
                resolvedSession = ResolvedSession(null),
            )
            withContext(Dispatchers.Main) { done() }
        }
    }
}
