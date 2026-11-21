package com.eumeter.app.ui.screens.routine

import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eumeter.app.data.routine.RoutineCatalog
import com.eumeter.app.data.routine.RoutineStore
import com.eumeter.app.data.routine.RoutineValues
import com.eumeter.ui.routine.Routine
import com.eumeter.ui.routine.RoutineAskMetric
import com.eumeter.ui.routine.RoutineChoice
import com.eumeter.ui.routine.RoutineHost
import com.eumeter.ui.routine.RoutineRecent
import com.eumeter.ui.routine.RoutineSurveyChoice

/*
 * The phone's routine screens: ui-core's shared ones (routine/RoutineScreens.kt,
 * also the desktop's), fed from this app's view model. Only the insets and the
 * domain types are the phone's.
 */

private val Screen = Modifier.statusBarsPadding().navigationBarsPadding().imePadding()

private fun RoutineCatalog.Choice.shared() = RoutineChoice(uid, name, RoutineValues.typeOf(type), place)
private fun RoutineCatalog.SurveyChoice.shared() = RoutineSurveyChoice(uid, title)
private fun RoutineStore.Recent.shared() = RoutineRecent(routineUid, entryUid, metricName, what, at)

private class PhoneRoutineHost(private val vm: RoutinesViewModel) : RoutineHost {
    override val device = "this phone"
    override val alarmNote = "Fires on this phone once the alarm is turned off — never while it rings, never on a snooze."
    override val askNote = "Asked with its own input: a notification when the routine fires, or straight away when eumeter is open."
    override fun save(r: Routine) = vm.save(r)
    override fun delete(uid: String) = vm.delete(uid)
    override suspend fun entryLive(uid: String) = vm.entryLive(uid)
    override fun undo(entryUid: String, done: () -> Unit) = vm.undo(entryUid, done)
    override fun runNow(r: Routine) = vm.runNow(r)
}

/** Settings › Routines. */
@Composable
fun RoutinesScreen(
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    viewModel: RoutinesViewModel = hiltViewModel(),
) {
    val routines by viewModel.routines.collectAsStateWithLifecycle()
    val choices by viewModel.choices.collectAsStateWithLifecycle()
    val shared = remember(choices) { choices.map { it.shared() } }
    com.eumeter.ui.routine.RoutinesScreen(routines, shared, onBack, onOpen, onNew, Screen, onRunNow = viewModel::runNow)
}

/** A routine's editor; from an alarm's settings, a new one on that alarm. */
@Composable
fun RoutineEditorScreen(
    uid: String?,
    alarmMetricId: Long?,
    onBack: () -> Unit,
    viewModel: RoutinesViewModel = hiltViewModel(),
) {
    val choices by viewModel.choices.collectAsStateWithLifecycle()
    val surveys by viewModel.surveys.collectAsStateWithLifecycle()
    val familyOffers by viewModel.familyOffers.collectAsStateWithLifecycle()
    val recentAll by viewModel.recent.collectAsStateWithLifecycle()
    val host = remember(viewModel) { PhoneRoutineHost(viewModel) }
    com.eumeter.ui.routine.RoutineEditorScreen(
        uid = uid,
        load = { uid?.let { viewModel.get(it) } ?: viewModel.newRoutine(alarmMetricId) },
        choices = remember(choices) { choices.map { it.shared() } },
        surveys = remember(surveys) { surveys.map { it.shared() } },
        familyOffers = familyOffers,
        recentAll = remember(recentAll) { recentAll.map { it.shared() } },
        host = host,
        onBack = onBack,
        modifier = Screen,
    )
}

/** What a routine asks, answered here (from its notification, or at once when eumeter was in front). */
@Composable
fun RoutineAskScreen(
    metricId: Long,
    routineUid: String?,
    onBack: () -> Unit,
    viewModel: RoutinesViewModel = hiltViewModel(),
) {
    val metric by produceState<RoutineAskMetric?>(null, metricId) {
        value = viewModel.metric(metricId)?.let { RoutineAskMetric(it.name, RoutineValues.typeOf(it.inputType), it.description, it.unit, it.config) }
    }
    val routine = remember(routineUid) { routineUid?.let { viewModel.get(it) } }
    com.eumeter.ui.routine.RoutineAskScreen(
        title = routine?.name.orEmpty(),
        metric = metric,
        onAnswer = { n, i, b, t -> viewModel.answer(metricId, numeric = n, int = i, bool = b, text = t, done = onBack) },
        onBack = onBack,
        modifier = Screen,
    )
}
