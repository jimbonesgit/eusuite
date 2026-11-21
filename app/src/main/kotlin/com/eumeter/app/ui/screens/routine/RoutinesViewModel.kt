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

    init { refresh() }

    fun refresh() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { _choices.value = catalog.choices() }
            runCatching { _surveys.value = catalog.surveys() }
        }
        viewModelScope.launch(Dispatchers.IO) {
            // asked side by side: each absent or slow app costs at most the seam's timeout, once
            val apps = com.eumeter.common.EuApps.ALL.filter { it != com.eumeter.common.EuApps.EUMETER && it.androidPackage != null }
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
