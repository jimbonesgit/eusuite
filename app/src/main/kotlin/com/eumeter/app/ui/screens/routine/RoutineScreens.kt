package com.eumeter.app.ui.screens.routine

import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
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

/**
 * BLOCK APPS on this phone (docs/ROUTINES.md §8): the launcher's app list,
 * and euhome — which holds the access and keeps the blocks — over the
 * family seam. eumeter itself holds nothing for it.
 */
private class PhoneBlocking(private val context: android.content.Context) : com.eumeter.ui.routine.RoutineBlocking {
    override suspend fun apps() = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        com.eumeter.app.ui.widgets.launchableApps(context).map { com.eumeter.ui.routine.RoutineApp(it.packageName, it.label) }
    }
    override fun essentials(): Set<String> = buildSet {
        runCatching { context.getSystemService(android.telecom.TelecomManager::class.java)?.defaultDialerPackage?.let(::add) }
        runCatching { android.provider.Telephony.Sms.getDefaultSmsPackage(context)?.let(::add) }
        runCatching {
            context.packageManager.queryIntentActivities(
                android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME), 0,
            ).forEach { add(it.activityInfo.packageName) }
        }
        add("com.eumeter.eulock")
        // Android's Settings, always open (Jim, 2026-11-21)
        runCatching {
            context.packageManager.queryIntentActivities(android.content.Intent(android.provider.Settings.ACTION_SETTINGS), 0)
                .forEach { add(it.activityInfo.packageName) }
        }
    }
    override fun readiness() = when {
        !com.eumeter.app.data.launcher.Euhome.installed(context) -> com.eumeter.ui.routine.BlockReadiness.NO_EUHOME
        !com.eumeter.app.data.launcher.Euhome.blockingOn(context) -> com.eumeter.ui.routine.BlockReadiness.NEEDS_ACCESS
        else -> com.eumeter.ui.routine.BlockReadiness.READY
    }
    override fun setUp() = com.eumeter.app.data.launcher.Euhome.setUpBlocking(context)
    override suspend fun active(routineUid: String) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val now = System.currentTimeMillis()
        com.eumeter.app.data.launcher.Euhome.blocks(context).filter { it.routineUid == routineUid && it.live(now) }
    }
    override suspend fun people() = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        com.eumeter.app.data.launcher.Euhome.people(context)
    }
    override fun setUpThrough() { com.eumeter.app.data.launcher.Euhome.askQuickGrant(context, "through") }
    override fun end(blockId: String) {
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            com.eumeter.app.data.launcher.Euhome.stopBlock(context, blockId)
        }
    }
}

private class PhoneRoutineHost(private val vm: RoutinesViewModel, context: android.content.Context) : RoutineHost {
    override val blocking = PhoneBlocking(context.applicationContext)
    override val device = "this phone"
    override val alarmNote = "Fires on this phone once the alarm is turned off — never while it rings, never on a snooze."
    override val askNote = "Asked with its own input: a notification when the routine fires, or straight away when eumeter is open."
    override fun save(r: Routine) = vm.save(r)
    override fun delete(uid: String) = vm.delete(uid)
    override suspend fun entryLive(uid: String) = vm.entryLive(uid)
    override fun undo(entryUid: String, done: () -> Unit) = vm.undo(entryUid, done)
    override fun runNow(r: Routine) = vm.runNow(r)
    override fun setRoomCall(roomUid: String, start: Boolean, routineUid: String, on: Boolean) = vm.setRoomCall(roomUid, start, routineUid, on)
    override suspend fun conditionHolds(r: Routine) = vm.conditionHolds(r)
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
    val rooms by viewModel.rooms.collectAsStateWithLifecycle()
    com.eumeter.ui.routine.RoutinesScreen(
        routines, shared, onBack, onOpen, onNew, Screen, onRunNow = viewModel::runNow,
        rooms = rooms, notRunNote = viewModel::notRunNote,
    )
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
    val routines by viewModel.routines.collectAsStateWithLifecycle()
    val rooms by viewModel.rooms.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    val host = remember(viewModel) { PhoneRoutineHost(viewModel, context) }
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
        routines = remember(routines) { routines.filter { it.isGeneral } },
        rooms = rooms,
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
