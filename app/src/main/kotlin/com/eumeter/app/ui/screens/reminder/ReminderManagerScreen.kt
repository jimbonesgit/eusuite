package com.eumeter.app.ui.screens.reminder

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.eumeter.app.data.time.ReminderEngine
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.ui.reminder.ReminderFiring
import com.eumeter.ui.reminder.ReminderManagerContent
import com.eumeter.ui.util.ReminderEditItem
import com.eumeter.ui.util.parseReminderEditItems
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The reminder manager screen: what a tap on a reminder panel opens. The
 * whole set behind that panel — add, edit, remove, arm each — with the
 * shared [ReminderManagerContent] doing the drawing (the desktop shows the
 * same). Every valid change is written at once through the engine, so a
 * reminder added here is scheduled before the screen is left.
 */
@Composable
fun ReminderManagerScreen(
    onBack: () -> Unit,
    onOpenMetricSettings: (Long) -> Unit = {},
    viewModel: ReminderManagerViewModel = hiltViewModel(),
) {
    val metric by viewModel.metric.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val items = metric?.let { parseReminderEditItems(it.config) } ?: emptyList()
    // Which "done" rows still have their reminder waiting to come back.
    val restorable = metric?.let { com.eumeter.ui.time.doneReminderEntryUids(it.config) } ?: emptySet()
    Surface(Modifier.fillMaxSize()) {
        ReminderManagerContent(
            title         = metric?.name ?: "Reminders",
            items         = items,
            onItemsChange = { base, next -> viewModel.replaceItems(base, next) },
            onToggleArmed = { index, armed -> viewModel.setArmed(index, armed) },
            onDone        = { index -> viewModel.markDone(index) },
            onRestore     = { uid -> viewModel.restore(uid) },
            onBack        = onBack,
            onOpenSettings = { onOpenMetricSettings(viewModel.metricId) },
            history       = history.map { it.copy(restorable = it.uid in restorable) },
            draftKey      = "m:" + viewModel.metricId,
            modifier      = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
        )
    }
}

@HiltViewModel
class ReminderManagerViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    metricRepository: MetricRepository,
    private val reminderEngine: ReminderEngine,
) : ViewModel() {
    val metricId: Long = checkNotNull(savedStateHandle["metricId"])

    /** The live metric row — the manager follows the record (a sync can
     *  change the set under it), and every edit lands there. */
    val metric: StateFlow<Metric?> = metricRepository.observeActive()
        .map { list -> list.firstOrNull { it.id == metricId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Past firings of this set, newest first (the engine's rows). */
    val history: StateFlow<List<ReminderFiring>> = metricRepository.observeEntriesForMetric(metricId)
        .map { rows ->
            rows.filter { !it.isReset && !it.isSummary }
                .sortedByDescending { it.timestamp }
                .take(40)
                .map { ReminderFiring(it.timestamp, it.valueText.orEmpty(), it.valueInt != null, uid = it.uid.orEmpty()) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The completion row's uid, minted here so the screen has its Undo
     *  handle at once; the engine writes under it. */
    fun markDone(index: Int): String {
        val uid = com.eumeter.app.domain.sync.SyncStamp.newUid()
        viewModelScope.launch { reminderEngine.markDone(metricId, index, uid) }
        return uid
    }

    fun restore(entryUid: String) {
        viewModelScope.launch { reminderEngine.restoreDone(metricId, entryUid) }
    }

    fun replaceItems(base: List<ReminderEditItem>, items: List<ReminderEditItem>) {
        viewModelScope.launch { reminderEngine.replaceItems(metricId, base, items) }
    }

    fun setArmed(index: Int, armed: Boolean) {
        viewModelScope.launch { reminderEngine.setArmed(metricId, index, armed) }
    }
}
