package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.dao.DrawerDao
import com.eumeter.app.domain.model.Filing
import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Renaming and deleting a cabinet — ONE implementation, reached from the
 * home grid (HomeViewModel) and from Settings › Manage cabinets, which
 * lists every cabinet including the empty ones a door no longer points at
 * (Jim, 2026-09-23: "can't find the dead/empty old cabinets to delete").
 */
@Singleton
class DrawerAdminUseCase @Inject constructor(
    private val drawerDao: DrawerDao,
    private val metricRepository: MetricRepository,
    private val panelRepository: PanelRepository,
) {
    /** Doors carry the name for the offline case; keep them honest. */
    suspend fun rename(drawerUid: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        val d = drawerDao.getByUid(drawerUid) ?: return
        drawerDao.update(d.copy(name = trimmed))
        panelRepository.observePanelsWithMetrics().first().forEach { top ->
            suspend fun walk(p: PanelWithMetrics) {
                val cfg = runCatching { JSONObject(p.panel.displayConfig) }.getOrNull()
                if (cfg != null && cfg.optString("drawerDoorFor", "") == drawerUid) {
                    panelRepository.updatePanel(p.panel.copy(displayConfig = cfg.put("panelName", trimmed).toString()))
                }
                p.childPanels.forEach { walk(it) }
            }
            walk(top)
        }
    }

    /**
     * Delete a drawer: its notes are archived (history kept, filing kept for
     * "bring back"), its child drawers go with it, its doors and interior
     * panels are removed. Returns every drawer uid that went.
     */
    suspend fun delete(drawerUid: String): Set<String> {
        val all = drawerDao.getLive()
        val byParent = all.groupBy { it.parentUid }
        val doomed = mutableListOf<com.eumeter.app.data.local.entity.DrawerEntity>()
        fun collect(uid: String) {
            val d = all.firstOrNull { it.uid == uid } ?: return
            doomed += d
            byParent[uid].orEmpty().forEach { collect(it.uid) }
        }
        collect(drawerUid)
        val doomedUids = doomed.map { it.uid }.toSet()
        if (doomedUids.isEmpty()) return emptySet()
        metricRepository.observeAll().first().forEach { m ->
            if (Filing.drawerUidOf(m.config) in doomedUids) metricRepository.setArchived(m.id, true)
        }
        panelRepository.observePanelsWithMetrics().first().forEach { top ->
            val door = runCatching { JSONObject(top.panel.displayConfig).optString("drawerDoorFor", "") }.getOrDefault("")
            if (top.panel.drawerUid in doomedUids || door in doomedUids) { panelRepository.deletePanel(top.panel); return@forEach }
            // A door tucked inside a drawer went on pointing at a cabinet that
            // was gone ("leads to a cabinet that is no longer…"): walk them.
            suspend fun walk(p: PanelWithMetrics) {
                p.childPanels.forEach { c ->
                    val d = runCatching { JSONObject(c.panel.displayConfig).optString("drawerDoorFor", "") }.getOrDefault("")
                    if (d in doomedUids) panelRepository.deletePanel(c.panel) else walk(c)
                }
            }
            walk(top)
        }
        doomed.forEach { drawerDao.softDelete(it.id) }
        return doomedUids
    }

    /**
     * Nothing at all in the cabinet or below — the test for dropping its
     * row when its last door goes (HomeViewModel.removePanel). Stricter
     * than [contents]: an ARCHIVED note filed here can still be brought
     * back and needs its cabinet, and a panel on the cabinet's own surface
     * with no filing (a widget, an app tile, a room door, a drawer) is
     * something in it too.
     */
    suspend fun isEmptyTrace(drawerUid: String): Boolean {
        val all = drawerDao.getLive()
        val byParent = all.groupBy { it.parentUid }
        val uids = mutableSetOf(drawerUid)
        fun collect(uid: String) { byParent[uid].orEmpty().forEach { uids += it.uid; collect(it.uid) } }
        collect(drawerUid)
        if (uids.size > 1) return false
        if (metricRepository.observeAll().first().any { Filing.drawerUidOf(it.config) in uids }) return false
        return panelRepository.observePanelsWithMetrics().first().none { it.panel.drawerUid in uids }
    }

    /** How much a drawer holds: notes and metrics filed in it or below, plus its child drawers. */
    suspend fun contents(drawerUid: String): Int {
        val all = drawerDao.getLive()
        val byParent = all.groupBy { it.parentUid }
        val uids = mutableSetOf(drawerUid)
        fun collect(uid: String) { byParent[uid].orEmpty().forEach { uids += it.uid; collect(it.uid) } }
        collect(drawerUid)
        val housed = metricRepository.observeAll().first().count { !it.isArchived && Filing.drawerUidOf(it.config) in uids }
        return housed + (uids.size - 1)
    }
}
