package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.data.local.dao.DrawerDao
import com.eumeter.app.data.local.dao.PanelDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.domain.model.Filing
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.Panel
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import com.eumeter.ui.cabinet.FilingKeys
import com.eumeter.ui.cabinet.NoteNaming
import com.eumeter.ui.grid.GRID_COLUMNS
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * THE COMPOSE BUTTON (FILING_CABINET_SPEC.md §16): a standing note made
 * without the form — one tap to typing. Born "Untitled note", filed where
 * loose notes go (the drawer you are standing in; else the record's
 * "new notes go to" choice, Unsorted by default), with its filing panel
 * placed and the editor opened on it.
 *
 * [finish] runs when the editor is left: a note with nothing written is
 * deleted outright (no "Untitled" litter), and one with text takes its
 * name from what was written — title line, else first line — once, while
 * it is still auto-named. After that renaming is explicit.
 */
@Singleton
class NewLooseNoteUseCase @Inject constructor(
    private val metricRepository: MetricRepository,
    private val panelRepository: PanelRepository,
    private val panelDao: PanelDao,
    private val drawerDao: DrawerDao,
    private val roomDao: RoomDao,
    private val nameScope: MetricNameScopeUseCase,
    private val fileNote: FileNoteUseCase,
    private val settings: SettingsDataStore,
) {
    /** Creates the note and its filing panel; returns the metric id to open. */
    suspend fun create(roomId: Long?, activeDrawerUid: String?, currentPage: Int): Long {
        val roomUid = roomId?.let { roomDao.getRoomById(it)?.takeIf { r -> r.deletedAt == null }?.uid }
        val dest: String? = activeDrawerUid ?: run {
            val key = if (roomUid == null) settings.newNotesGoTo.first() else FilingKeys.UNSORTED
            val live = drawerDao.getLive()
            val wanted = fileNote.resolve(key, roomUid)
            // A chosen drawer that is gone (or of another record) falls back to Unsorted.
            if (key.startsWith(FilingKeys.DRAWER_PREFIX) &&
                (wanted == null || live.none { it.uid == wanted } ||
                    RoomSyncSupport.cabinetOf(wanted, live)?.roomUid != roomUid)
            ) fileNote.resolve(FilingKeys.UNSORTED, roomUid) else wanted
        }
        var name = Filing.UNTITLED_NAME
        var n = 2
        while (nameScope.nameTaken(name, roomId)) name = "${Filing.UNTITLED_NAME} ·${n++}"
        val config = Filing.withUntitled(
            if (dest == null) Filing.fileAtHome("{}") else Filing.file("{}", dest),
            untitled = true,
        )
        val id = metricRepository.insertMetric(
            Metric(
                name = name,
                inputType = Metric.InputType.NOTE,
                config = config,
                editLockMode = Metric.EditLockMode.ALWAYS_EDITABLE,
                createdAt = System.currentTimeMillis(),
            ),
        )
        // The filing panel: on the page you are looking at when that is
        // home or the drawer you stand in; page 0 of a drawer chosen for
        // you.
        val page = if (dest == null || dest == activeDrawerUid) currentPage else 0
        val (col, row) = freeCell(roomId, dest, page)
        panelRepository.insertPanel(
            Panel(
                gridCol = col, gridRow = row, gridColSpan = 2, gridRowSpan = 2,
                gridPage = page, roomId = roomId, drawerUid = dest,
            ),
            listOf(id),
        )
        return id
    }

    /**
     * Settle an untitled note on leaving its editor. Deletes an empty one
     * (metric, its versions and its lone panels — a tombstone, so the
     * deletion travels); names one with text and clears the flag.
     */
    suspend fun finish(metricId: Long) {
        val metric = metricRepository.getMetricById(metricId) ?: return
        if (!Filing.isUntitled(metric.config)) return
        val latest = metricRepository.getLatestEntry(metricId)?.takeIf { !it.isReset }
        val text = latest?.valueText.orEmpty()
        if (text.isBlank()) {
            val tops = panelRepository.observePanelsWithMetrics().first()
            for (top in tops) {
                val sole = top.metrics.map { it.id } == listOf(metricId) && top.childPanels.isEmpty()
                if (sole) panelRepository.deletePanel(top.panel)
            }
            metricRepository.deleteMetric(metricId)
            return
        }
        val base = NoteNaming.fromText(latest?.note, text) ?: return
        val roomId = nameScope.scopeRoomIdOf(metricId)
        var name = base
        var n = 2
        while (nameScope.nameTaken(name, roomId, exceptId = metricId)) name = "$base ·${n++}"
        metricRepository.updateMetric(
            metric.copy(name = name, config = Filing.withUntitled(metric.config, untitled = false)),
        )
    }

    /** Discard an untitled note on purpose, text or not: the explicit way out. */
    suspend fun discard(metricId: Long) {
        val metric = metricRepository.getMetricById(metricId) ?: return
        if (!Filing.isUntitled(metric.config)) return
        val tops = panelRepository.observePanelsWithMetrics().first()
        for (top in tops) {
            val sole = top.metrics.map { it.id } == listOf(metricId) && top.childPanels.isEmpty()
            if (sole) panelRepository.deletePanel(top.panel)
        }
        metricRepository.deleteMetric(metricId)
    }

    private suspend fun freeCell(roomId: Long?, drawerUid: String?, page: Int): Pair<Int, Int> {
        val occupied = mutableSetOf<Pair<Int, Int>>()
        panelDao.getAllPanelsSuspend()
            .filter { it.parentPanelId == null && it.gridPage == page && it.roomId == roomId && it.drawerUid == drawerUid }
            .forEach { p ->
                for (r in 0 until p.gridRowSpan) for (c in 0 until p.gridColSpan) occupied += (p.gridCol + c) to (p.gridRow + r)
            }
        for (r in 0..9999) for (c in 0 until GRID_COLUMNS step 2) {
            if ((c to r) !in occupied && (c + 1 to r) !in occupied && (c to r + 1) !in occupied && (c + 1 to r + 1) !in occupied) return c to r
        }
        return 0 to 0
    }
}
