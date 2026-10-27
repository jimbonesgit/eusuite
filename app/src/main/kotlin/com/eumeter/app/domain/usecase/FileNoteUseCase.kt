package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.data.local.dao.DrawerDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.data.local.entity.DrawerEntity
import com.eumeter.app.domain.model.Filing
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.allMetricIds
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.ui.cabinet.FilingKeys
import com.eumeter.ui.cabinet.FilingRecents
import com.eumeter.ui.cabinet.WindowDestination
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * HOUSING a thing in a cabinet (FILING_CABINET_SPEC.md §16, §17): where it
 * can go — Home, Unsorted, then every cabinet of its record, the few most
 * recently used lifted to the top — and moving it there. The same
 * operation the drop-onto-a-door does (HomeViewModel.moveNoteToDrawer
 * delegates here): a `drawerUid` edit, with the filing panel following the
 * thing and every window left where it is. Any metric type (§17), not only
 * notes — the class keeps its name; "note" in it reads as "the thing".
 *
 * Same record only. Moving into or out of a room is an ownership change
 * (§11) and stays the drag's job.
 */
@Singleton
class FileNoteUseCase @Inject constructor(
    private val metricRepository: MetricRepository,
    private val panelRepository: PanelRepository,
    private val drawerDao: DrawerDao,
    private val roomDao: RoomDao,
    private val nameScope: MetricNameScopeUseCase,
    private val repairCabinets: RepairCabinetsUseCase,
    private val settings: SettingsDataStore,
) {
    /** The record a note belongs to: its drawer's cabinet's room, else where its panels say. */
    suspend fun recordRoomUidOf(metricId: Long): String? {
        val metric = metricRepository.getMetricById(metricId) ?: return null
        val drawers = drawerDao.getLive()
        Filing.drawerUidOf(metric.config)?.let { d ->
            RoomSyncSupport.cabinetOf(d, drawers)?.let { return it.roomUid }
        }
        val roomId = nameScope.scopeRoomIdOf(metricId) ?: return null
        return roomDao.getRoomById(roomId)?.takeIf { it.deletedAt == null }?.uid
    }

    /** "Home", "Unsorted", or the cabinet chain — what the editor's chip shows. Null = no such metric. */
    suspend fun label(metricId: Long): FilingLabel? {
        val metric = metricRepository.getMetricById(metricId) ?: return null
        val drawers = drawerDao.getLive()
        val d = Filing.drawerUidOf(metric.config) ?: return FilingLabel("Home", loose = false)
        val chain = RoomSyncSupport.drawerPath(d, drawers)
        if (chain.isEmpty()) return FilingLabel("Home", loose = false)
        val cabinet = chain.first()
        val loose = SyncStamp.isUnsortedUid(cabinet.uid, cabinet.roomUid) && chain.size == 1
        return FilingLabel(chain.joinToString(" › ") { it.name }, loose)
    }

    data class FilingLabel(val text: String, val loose: Boolean)

    /** Where [metricId] can be filed, recents first. */
    suspend fun destinations(metricId: Long): List<WindowDestination> {
        val roomUid = recordRoomUidOf(metricId)
        return destinationsForRecord(roomUid, current = metricRepository.getMetricById(metricId)
            ?.let { Filing.drawerUidOf(it.config) })
    }

    /**
     * The tree of one record as destinations: Home, Unsorted (whether or
     * not it exists yet), then every cabinet with its drawers linked
     * beneath it by [WindowDestination.parentKey] — the picker folds them.
     * [current] (null = filed at home) is kept in its place but marked, so
     * the tree opens on it and it cannot be picked — filing a note where
     * it already is means nothing. "" marks nothing (the settings row).
     */
    suspend fun destinationsForRecord(roomUid: String?, current: String? = null): List<WindowDestination> {
        val drawers = drawerDao.getLive()
        val unsortedUid = SyncStamp.unsortedUidFor(roomUid)
        // The notes filed in each drawer, by name — shown under an opened
        // row for reference (Jim, 2026-10-22).
        val notesIn: Map<String, List<String>> = metricRepository.observeActive().first()
            .filter { it.inputType == com.eumeter.app.domain.model.Metric.InputType.NOTE ||
                it.inputType == com.eumeter.app.domain.model.Metric.InputType.TODO }
            .mapNotNull { m -> com.eumeter.app.domain.model.Filing.drawerUidOf(m.config)?.let { it to m.name } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, names) -> names.sortedBy { it.lowercase() } }
        // Unsorted is one node whether or not its row exists yet.
        fun keyOf(uid: String) = if (uid == unsortedUid) FilingKeys.UNSORTED else FilingKeys.drawer(uid)
        val all = mutableListOf<WindowDestination>()
        all += WindowDestination(
            FilingKeys.HOME, if (roomUid == null) "Home" else "This room's home",
            "the top level — its panel sits on the home screen",
            current = current == null,
        )
        all += WindowDestination(
            FilingKeys.UNSORTED, SyncStamp.UNSORTED_CABINET_NAME, "loose notes, to sort later",
            current = current == unsortedUid,
            contents = notesIn[unsortedUid].orEmpty(),
        )
        drawers
            .filter { it.uid != unsortedUid }
            .filter { RoomSyncSupport.cabinetOf(it.uid, drawers)?.roomUid == roomUid }
            .filter { !(it.parentUid == null && SyncStamp.isLegacyDefaultUid(it.uid, it.roomUid) && drawers.none { c -> c.parentUid == it.uid }) }
            .sortedBy { it.name.lowercase() }
            .forEach { d ->
                all += WindowDestination(
                    keyOf(d.uid), d.name,
                    "cabinet",
                    parentKey = d.parentUid?.let { keyOf(it) },
                    current = d.uid == current,
                    contents = notesIn[d.uid].orEmpty(),
                )
            }
        // Recents first, in recency order, as a small group above the tree;
        // their tree rows stay put so the tree has no holes.
        val recent = FilingRecents.recent(settings.filingRecents.first())
        val byKey = all.associateBy { it.key }
        val lifted = recent.mapNotNull { byKey[it] }.filter { !it.current }.map { it.copy(recent = true) }
        return lifted + all
    }

    /** Resolve a destination key to a drawer uid (null = home), minting Unsorted on demand. */
    suspend fun resolve(key: String, roomUid: String?): String? = when {
        key == FilingKeys.HOME -> null
        key == FilingKeys.UNSORTED -> repairCabinets.ensureUnsorted(roomUid).uid
        else -> FilingKeys.drawerUidOf(key)
    }

    /**
     * File [metricId] at [key]; with [newDrawerName] a new drawer of that
     * name is made inside the destination first (at Home that is a new
     * cabinet). Returns the label of where it went, or null if refused.
     */
    suspend fun fileAt(metricId: Long, key: String, newDrawerName: String? = null): String? {
        val metric = metricRepository.getMetricById(metricId) ?: return null
        val roomUid = recordRoomUidOf(metricId)
        var target = resolve(key, roomUid)
        if (target != null) {
            val drawers = drawerDao.getLive()
            val cabinet = RoomSyncSupport.cabinetOf(target, drawers) ?: return null
            if (cabinet.roomUid != roomUid) return null   // cross-record: the drag's job
        }
        if (!newDrawerName.isNullOrBlank()) {
            target = createDrawer(newDrawerName.trim(), parentUid = target, roomUid = roomUid).uid
        }
        settings.markFiledTo(if (newDrawerName.isNullOrBlank()) key else FilingKeys.drawer(target!!))
        move(metric, target)
        return label(metricId)?.text
    }

    /** A drawer inside [parentUid], or a cabinet of the record when null; sibling names kept unique. */
    suspend fun createDrawer(name: String, parentUid: String?, roomUid: String?): DrawerEntity {
        val live = drawerDao.getLive()
        val siblings = live.filter {
            it.parentUid == parentUid && (parentUid != null || it.roomUid == roomUid)
        }
        var finalName = name
        var n = 2
        while (siblings.any { it.name.equals(finalName, ignoreCase = true) }) finalName = "$name ·${n++}"
        val id = drawerDao.insert(
            DrawerEntity(
                name = finalName, parentUid = parentUid, roomUid = if (parentUid == null) roomUid else null,
                createdAt = System.currentTimeMillis(),
            ),
        )
        val row = drawerDao.getById(id)!!
        // A brand-new drawer gets its door on its parent's surface (a new
        // cabinet's on home): the user asked for it by name.
        runCatching { repairCabinets(listOf(id)) }
        return row
    }

    /**
     * The move itself: `drawerUid` edit, then the FILING PANEL follows —
     * the first top-level panel that holds only this note on the OLD
     * surface (home for a home note). Windows stay. A note that had no
     * panel on the old surface gets one on the new from the repair.
     */
    suspend fun move(metric: Metric, newDrawerUid: String?) {
        val oldDrawer = Filing.drawerUidOf(metric.config)
        if (oldDrawer == newDrawerUid) return
        val drawers = drawerDao.getLive()
        val roomUid = newDrawerUid?.let { RoomSyncSupport.cabinetOf(it, drawers)?.roomUid }
            ?: oldDrawer?.let { RoomSyncSupport.cabinetOf(it, drawers)?.roomUid }
            ?: recordRoomUidOf(metric.id)
        val roomId = roomUid?.let { ru -> roomDao.getAllRoomsForBackup().firstOrNull { it.uid == ru && it.deletedAt == null }?.id }
        metricRepository.updateMetric(
            metric.copy(
                config = if (newDrawerUid == null) Filing.fileAtHome(metric.config)
                         else Filing.file(metric.config, newDrawerUid),
            ),
        )
        val surface = Surface(roomId, newDrawerUid)
        val tops = panelRepository.observePanelsWithMetrics().first()
        val onNewSurface = tops.any { top ->
            top.panel.parentPanelId == null && top.panel.roomId == surface.roomId &&
                top.panel.drawerUid == surface.drawerUid && metric.id in top.allMetricIds()
        }
        var moved = onNewSurface   // already has a panel there: nothing to carry
        // The FIRST FREE SLOT on the destination's page 0 (§17.5), the same
        // placement every other arrival gets. It used to be column 0 of a
        // fresh row under everything — a new band per filing, so a cabinet
        // filled as a left-hand column with dead space beside it.
        val occupied = com.eumeter.ui.grid.GridEdit.occupiedCells(
            tops.filter {
                it.panel.gridPage == 0 && it.panel.roomId == surface.roomId &&
                    it.panel.drawerUid == surface.drawerUid && it.panel.parentPanelId == null
            }.map { com.eumeter.ui.grid.GridEdit.Box(it.panel.id, it.panel.gridCol, it.panel.gridRow, it.panel.gridColSpan, it.panel.gridRowSpan) },
        )
        for (top in tops) {
            if (moved) break
            if (metric.id !in top.allMetricIds()) continue
            val soleHolder = top.metrics.map { it.id } == listOf(metric.id) && top.childPanels.isEmpty()
            if (!soleHolder || top.panel.parentPanelId != null) continue
            if (top.panel.drawerUid != oldDrawer || top.panel.roomId != roomId) continue
            val (col, row) = com.eumeter.ui.grid.GridEdit.firstFreeCell(top.panel.gridColSpan, top.panel.gridRowSpan, occupied)
            panelRepository.updatePanel(
                top.panel.copy(
                    gridCol = col, gridRow = row, gridPage = 0,
                    roomId = surface.roomId, drawerUid = surface.drawerUid,
                ),
            )
            moved = true
        }
        // Whatever was not movable, the repairs supply a fresh filing panel:
        // a drawer's from the cabinet repair; home's right here, since the
        // archive invariant only runs at startup.
        if (!moved && newDrawerUid == null) {
            val (col, row) = com.eumeter.ui.grid.GridEdit.firstFreeCell(2, 2, occupied)
            panelRepository.insertPanel(
                com.eumeter.app.domain.model.Panel(
                    gridCol = col, gridRow = row, gridColSpan = 2, gridRowSpan = 2,
                    gridPage = 0, roomId = roomId, drawerUid = null,
                ),
                listOf(metric.id),
            )
        }
        runCatching { repairCabinets() }
    }
}
