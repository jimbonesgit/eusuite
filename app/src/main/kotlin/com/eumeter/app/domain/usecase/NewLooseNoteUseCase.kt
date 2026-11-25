package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.data.local.dao.DrawerDao
import com.eumeter.app.data.local.dao.PanelDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.domain.model.Filing
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.Panel
import com.eumeter.app.domain.model.allMetricIds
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
     * A NEW PAGE, JOINED TO A NOTE (ui-core JoinedPages;
     * docs/SESSIONS_ACROSS_DEVICES.md §3): a loose note filed in the
     * ORIGINAL's cabinet — so it lives in the same record, a room's page in
     * the room — whose config names the original. Born untitled like the
     * compose button's notes: named from its first line on leaving, or gone
     * if nothing was written. Returns the new metric id.
     */
    suspend fun createJoined(originalId: Long): Long? {
        val orig = metricRepository.getMetricById(originalId) ?: return null
        val origUid = metricRepository.getMetricUid(originalId)?.takeIf { it.isNotBlank() } ?: return null
        val dest = Filing.drawerUidOf(orig.config)
        val roomId: Long? = if (dest != null) {
            val roomUid = RoomSyncSupport.cabinetOf(dest, drawerDao.getLive())?.roomUid
            roomUid?.let { u -> roomDao.observeRooms().first().firstOrNull { it.uid == u }?.id }
        } else {
            // On a floor: the room of the original's own tile, if any.
            panelRepository.observePanelsWithMetrics().first()
                .firstOrNull { pwm -> orig.id in pwm.allMetricIds() }?.panel?.roomId
        }
        var name = Filing.UNTITLED_NAME
        var n = 2
        while (nameScope.nameTaken(name, roomId)) name = "${Filing.UNTITLED_NAME} \u00B7${n++}"
        val config = com.eumeter.ui.note.JoinedPages.join(
            Filing.withUntitled(if (dest == null) Filing.fileAtHome("{}") else Filing.file("{}", dest), untitled = true),
            origUid,
        )
        val id = metricRepository.insertMetric(
            Metric(
                name = name,
                inputType = orig.inputType.takeIf { it == Metric.InputType.TODO } ?: Metric.InputType.NOTE,
                config = config,
                editLockMode = Metric.EditLockMode.ALWAYS_EDITABLE,
                createdAt = System.currentTimeMillis(),
            ),
        )
        val (col, row) = freeCell(roomId, dest, 0)
        panelRepository.insertPanel(
            Panel(gridCol = col, gridRow = row, gridColSpan = 2, gridRowSpan = 2, gridPage = 0, roomId = roomId, drawerUid = dest),
            listOf(id),
        )
        return id
    }

    /**
     * Settle an untitled note on leaving its editor. Deletes an empty one
     * (metric, its versions and its lone panels — a tombstone, so the
     * deletion travels); names one with text and clears the flag.
     */
    suspend fun finish(metricId: Long, deleteEmpty: Boolean = true) {
        val metric = metricRepository.getMetricById(metricId) ?: return
        val cfg = runCatching { org.json.JSONObject(metric.config ?: "{}") }.getOrDefault(org.json.JSONObject())
        val untitled = cfg.optBoolean(Filing.UNTITLED_KEY, false)
        val autoName = cfg.optString(Filing.AUTO_NAME_KEY, "")
        val displayName = cfg.optString("displayName", "")
        val latest = metricRepository.getLatestEntry(metricId)?.takeIf { !it.isReset }
        val text = latest?.valueText.orEmpty()
        val title = NoteNaming.fromText(latest?.note, "")
        if (!Filing.isAutoNamed(metric.config)) {
            // NAMED BEFORE NAMES WERE REMEMBERED (no autoName mark, flag long
            // gone). The name still being the text's own first line says the
            // note named itself; a title set since is its name (Jim,
            // 2026-11-06). A display name of its own says a person named it.
            val t = title ?: return
            val firstLine = NoteNaming.fromText(null, text) ?: return
            if (metric.name != firstLine || t == metric.name) return
            if (displayName.isNotBlank() && displayName != metric.name) return
            val deduped = dedupe(metric, t)
            if (deduped != metric.name) rename(metric, deduped)
            return
        }
        // NAMED BY HAND IN THE MEANTIME — the name plate, File-in, the
        // settings form, any path: the name is the person's. Until
        // 2026-11-06 a flagged note renamed by hand was renamed AGAIN here
        // from its first line on the way out (Jim: "named notes explicitly
        // then later found them named just by their first line"). A display
        // name that differs from the name is a hand name too.
        val renamedByHand = (untitled && !metric.name.startsWith(Filing.UNTITLED_NAME)) ||
            (!untitled && autoName.isNotBlank() && metric.name != autoName) ||
            (displayName.isNotBlank() && displayName != metric.name)
        if (renamedByHand) {
            cfg.remove(Filing.UNTITLED_KEY); cfg.remove(Filing.AUTO_NAME_KEY)
            metricRepository.updateMetric(metric.copy(config = cfg.toString()))
            return
        }
        if (!untitled) {
            // Auto-named and never renamed: a TITLE on the latest version is
            // the name now — "in all ways including panels". The first line
            // is not followed again: a long-lived note's opening words change.
            // Compared AFTER dedup: a title another metric already carries
            // lands as "Title ·2", which is then the name already — writing
            // it again on every leave would bump updatedAt for nothing and
            // could beat a peer's genuine rename.
            val t = title ?: return
            val deduped = dedupe(metric, t)
            if (deduped == metric.name) return
            rename(metric, deduped)
            return
        }
        if (text.isBlank() && title == null) {
            // EMPTY means no words AND no title: a titled note with no body yet
            // is a note (2026-11-23, desktop lost one this way).
            // Only the editor's own leave deletes an empty untitled note;
            // the sweep below must never take one someone is still writing.
            if (!deleteEmpty) return
            val tops = panelRepository.observePanelsWithMetrics().first()
            for (top in tops) {
                val sole = top.metrics.map { it.id } == listOf(metricId) && top.childPanels.isEmpty()
                if (sole) panelRepository.deletePanel(top.panel)
            }
            metricRepository.deleteMetric(metricId)
            return
        }
        val base = NoteNaming.fromText(latest?.note, text) ?: return
        rename(metric, dedupe(metric, base))
    }

    /**
     * EVERY NOTE'S NAME SETTLED, not only the one just left (Jim,
     * 2026-11-09: notes "retaining the first text line" although a title
     * line was written — "if I hadn't opened it, would it have updated?" —
     * it would not have: the rule ran only on leaving the editor). The same
     * rule as [finish], over every live note, at start and after a sync
     * brings titles from another device. Never deletes.
     */
    suspend fun settleAllNames() {
        metricRepository.observeAll().first()
            .filter { !it.isArchived && it.inputType.isNoteLike }
            .forEach { m -> runCatching { finish(m.id, deleteEmpty = false) } }
    }

    /** [base], or "[base] ·n" when another metric in the note's scope has it. */
    private suspend fun dedupe(metric: Metric, base: String): String {
        val roomId = nameScope.scopeRoomIdOf(metric.id)
        var name = base
        var n = 2
        while (nameScope.nameTaken(name, roomId, exceptId = metric.id)) name = "$base ·${n++}"
        return name
    }

    /** The note's own naming: flag off, the (deduped) name remembered as its own. */
    private suspend fun rename(metric: Metric, name: String) {
        val cfg = runCatching { org.json.JSONObject(Filing.withUntitled(metric.config, untitled = false)) }.getOrDefault(org.json.JSONObject())
        cfg.put(Filing.AUTO_NAME_KEY, name)
        if (cfg.has("displayName")) cfg.put("displayName", name)
        metricRepository.updateMetric(metric.copy(name = name, config = cfg.toString()))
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

    /** The first free 2×2 cell on a surface page (also used by family captures). */
    internal suspend fun freeCell(roomId: Long?, drawerUid: String?, page: Int): Pair<Int, Int> {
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
