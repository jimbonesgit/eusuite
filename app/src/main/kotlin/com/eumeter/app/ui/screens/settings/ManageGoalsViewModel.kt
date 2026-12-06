package com.eumeter.app.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.data.local.dao.DrawerDao
import com.eumeter.app.data.routine.RoutineCatalog
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import com.eumeter.app.domain.usecase.ObservePanelsWithLatestEntriesUseCase
import com.eumeter.app.domain.usecase.RoomSyncSupport
import com.eumeter.app.ui.toPanelEntry
import com.eumeter.app.ui.toPanelMetric
import com.eumeter.app.ui.toPanelWithContent
import com.eumeter.ui.goal.GoalRow
import com.eumeter.ui.goal.PANEL_GOAL_KEY
import com.eumeter.ui.goal.goalRows
import com.eumeter.ui.goal.withStoredGoal
import com.eumeter.ui.model.GoalExpr
import com.eumeter.ui.model.PanelBox
import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.PanelWithContent
import com.eumeter.ui.model.enrichPanels
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * MANAGE GOALS on the phone (Jim, 2026-12-04): every goal in the record,
 * for the shared list (ui-core goal/ManageGoals). The tiles come from the
 * same pipeline the home grid draws, so "met right now" here is what the
 * tiles show; they are put in the order they LIVE, as a routine's metric
 * picker puts them (RoutineCatalog): home page by page, then each general
 * cabinet, then what has no tile. A room's tiles are the room's and are
 * not listed here.
 */
@HiltViewModel
class ManageGoalsViewModel @Inject constructor(
    observePanels: ObservePanelsWithLatestEntriesUseCase,
    private val metricRepository: MetricRepository,
    private val panelRepository: PanelRepository,
    private val catalog: RoutineCatalog,
    drawerDao: DrawerDao,
) : ViewModel() {

    class State(
        val tiles: List<Pair<PanelWithContent, String>>,
        val rows: List<GoalRow>,
        /** Every entry, for judging a goal that is still being built. */
        val entries: List<PanelEntry>,
    )

    val state: StateFlow<State?> = combine(
        observePanels(), drawerDao.observeLive(), metricRepository.observeAllEntriesLite(),
    ) { panels, drawers, entries ->
        val shared = entries.map { it.toPanelEntry() }
        val drawerByUid = drawers.associateBy { it.uid }
        fun chain(uid: String): String {
            val names = ArrayList<String>(); var cur = drawerByUid[uid]; var hops = 0
            while (cur != null && hops++ < 32) { names.add(0, cur.name.ifBlank { "Cabinet" }); cur = cur.parentUid?.let { drawerByUid[it] } }
            return names.joinToString(" › ")
        }
        val tops = panels.filter { it.panel.parentPanelId == null && it.panel.roomId == null }
        val out = ArrayList<Pair<PanelWithContent, String>>()
        tops.filter { it.panel.drawerUid == null }
            .sortedWith(compareBy({ it.panel.gridPage }, { it.panel.gridRow }, { it.panel.gridCol }))
            .forEach { out += it.toPanelWithContent() to "Home · page ${it.panel.gridPage + 1}" }
        tops.filter { it.panel.drawerUid != null && drawerByUid.containsKey(it.panel.drawerUid) }
            .filter { RoomSyncSupport.cabinetOf(it.panel.drawerUid!!, drawers)?.roomUid == null }
            .sortedWith(compareBy(
                { drawerByUid[it.panel.drawerUid]?.createdAt ?: Long.MAX_VALUE }, { it.panel.drawerUid },
                { it.panel.gridPage }, { it.panel.gridRow }, { it.panel.gridCol },
            ))
            .forEach { out += it.toPanelWithContent() to chain(it.panel.drawerUid!!) }
        // Metrics on no tile still have goals: each on a tile of its own, judged by the shared engine.
        val loose = catalog.choices().filter { it.place == "No tile" }
        val looseTiles = enrichPanels(
            loose.mapIndexed { i, c ->
                val m = c.metric.toPanelMetric()
                PanelWithContent(PanelBox(id = -(i + 1L), gridCol = 0, gridRow = i), listOf(m), metricPositions = mapOf(m.id to 0))
            },
            shared,
            // Not the home's pass: what the tile look editor offers stays the home's.
            publishChoices = false,
        )
        looseTiles.forEach { out += it to "No tile" }
        State(out, goalRows(out), shared)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** A metric's built goal, saved through the repository, which writes the goal's history as the editor's save does. */
    fun saveMetricGoal(metricId: Long, expr: GoalExpr?) {
        viewModelScope.launch {
            val m = metricRepository.getMetricById(metricId) ?: return@launch
            metricRepository.updateMetric(m.copy(config = withStoredGoal(m.config, expr)))
        }
    }

    fun saveTileGoal(panelId: Long, expr: GoalExpr?) {
        viewModelScope.launch {
            val p = panelRepository.getPanelById(panelId) ?: return@launch
            panelRepository.updatePanel(p.copy(displayConfig = withStoredGoal(p.displayConfig, expr, PANEL_GOAL_KEY)))
        }
    }
}
