package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.dao.DrawerDao
import com.eumeter.app.data.local.dao.PanelDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.domain.model.Filing
import com.eumeter.app.domain.model.Panel
import com.eumeter.app.domain.model.allMetricIds
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * One-shot repair: enforces the "archived ⇔ no panel" invariant on
 * existing data. Generous direction only — non-archived metrics with no
 * panel anywhere get a fresh 2×2 panel. Archived metrics are left alone (any
 * stale join rows are already hidden by PanelRepositoryImpl's display filter).
 *
 * FILED NOTES (FILING_CABINET_SPEC.md §3) are placed on their DRAWER's
 * surface — their filing panel — never on home: a vault import must not
 * spill thousands of tiles onto the home grid. Everything else lands on
 * home as before.
 */
class RepairArchiveInvariantUseCase @Inject constructor(
    private val metricRepository: MetricRepository,
    private val panelRepository: PanelRepository,
    private val panelDao: PanelDao,
    private val drawerDao: DrawerDao,
    private val roomDao: RoomDao,
    private val settings: com.eumeter.app.data.local.SettingsDataStore,
) {
    companion object {
        /** The live metrics this repair gives a tile: on no panel, not left so on purpose, not an app, not eutime's own. */
        fun orphansOf(
            active: List<com.eumeter.app.domain.model.Metric>, onPanels: Set<Long>, unpanelled: Set<Long>,
        ): List<com.eumeter.app.domain.model.Metric> = active.filter {
            it.id !in onPanels && it.id !in unpanelled &&
                it.inputType != com.eumeter.app.domain.model.Metric.InputType.WIDGET &&
                !com.eumeter.common.FamilyClock.homeUnasked(it.config)
        }
    }

    suspend operator fun invoke() {
        val activeMetrics = metricRepository.observeActive().first()
        if (activeMetrics.isEmpty()) return
        val panels = panelRepository.observePanelsWithMetrics().first()
        val onHome = panels.allMetricIds()
        // LEFT WITHOUT A PANEL ON PURPOSE (Jim, 2026-11-07): a panel the
        // person took off stays off — "no panel" is a state now, listed
        // under the gear's "No panel here", not a hole for this to fill.
        // A mark whose metric has a panel again has done its job.
        val unpanelled = settings.unpanelledMetricIds.first()
        settings.clearUnpanelled(unpanelled.filter { it in onHome })
        // NEVER AN APP (Jim, 2026-11-09: twelve apps whose drawer a bug
        // had lost came back as twelve 2×2 slabs across home — "a mess").
        // An app is still in the app drawer; a panel-less one is listed
        // under the gear's "No panel here" to be put back by hand.
        // NEVER A TIMER MADE IN EUTIME (Jim, 2026-11-22: "eutime timers and
        // stopwatches on its own grid shouldn't automatically be forced on
        // home"). The clock door makes those with no tile on purpose, and
        // this repair then gave each one — every kept timer, and the "Quick
        // timer" a preset runs on — a 2×2 slab at the next start or sync.
        // They carry their mark in the config (FamilyClock.homeUnasked), on
        // whichever device they were made.
        val orphans = orphansOf(activeMetrics, onHome, unpanelled)
        if (orphans.isEmpty()) return

        val drawers = drawerDao.getLive()
        // Every room with a row: a note filed in a DELETED room's cabinet
        // gets its tile on that cabinet's surface inside the deleted room,
        // never one that reads as home's. (A deleted room's metrics are not
        // in observeActive at all: MetricRepositoryImpl.)
        val roomIdByUid = RoomSyncSupport.scopeRooms(roomDao.getAllRoomsForBackup()).associate { it.uid to it.id }
        val placement = SurfacePlacement(panelDao.getAllPanelsSuspend())
        orphans.forEach { metric ->
            val drawerUid = Filing.drawerUidOf(metric.config)
            val cabinet = drawerUid?.let { RoomSyncSupport.cabinetOf(it, drawers) }
            val surface = if (drawerUid != null && cabinet != null) {
                Surface(cabinet.roomUid?.let { roomIdByUid[it] }, drawerUid)
            } else Surface.HOME
            val (col, row) = placement.claim2x2(surface)
            panelRepository.insertPanel(
                Panel(
                    gridCol = col, gridRow = row, gridColSpan = 2, gridRowSpan = 2,
                    roomId = surface.roomId, drawerUid = surface.drawerUid,
                ),
                listOf(metric.id),
            )
        }
    }
}
