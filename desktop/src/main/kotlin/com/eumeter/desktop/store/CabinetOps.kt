package com.eumeter.desktop.store

import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.metricLabel
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.strOrNull
import org.json.JSONObject
import com.eumeter.desktop.store.PanelOps.toArray

/**
 * The filing cabinet on the desktop (FILING_CABINET_SPEC.md §3, §10) — the
 * phone's RepairCabinetsUseCase and drawer operations over the record's
 * rows and this device's own layout row.
 */
object CabinetOps {

    private val NOTE_TYPES = setOf("NOTE", "TODO")

    fun drawersLive(store: DesktopStore): List<JSONObject> =
        store.rows(T.DRAWERS).filter { it.isLive }

    fun drawerUidOf(metricRow: JSONObject): String? =
        runCatching { JSONObject(metricRow.strOrNull("config") ?: "{}").optString("drawerUid", "") }
            .getOrDefault("").takeIf { it.isNotBlank() }

    fun isNote(metricRow: JSONObject): Boolean = metricRow.optString("inputType") in NOTE_TYPES

    /** The cabinet (parentless row) a drawer chains up to, or null if broken. */
    fun cabinetOf(uid: String, drawers: List<JSONObject>): JSONObject? {
        val byUid = drawers.associateBy { it.optString("uid") }
        var cur = byUid[uid] ?: return null
        var hops = 0
        while (true) {
            val parent = cur.strOrNull("parentUid") ?: return cur
            if (hops++ >= 32) return null
            cur = byUid[parent] ?: return null
        }
    }

    /** Cabinet → … → [uid], for a breadcrumb; empty if the chain is broken. */
    fun chain(uid: String, drawers: List<JSONObject>): List<JSONObject> {
        val byUid = drawers.associateBy { it.optString("uid") }
        val out = ArrayDeque<JSONObject>()
        var cur = byUid[uid] ?: return emptyList()
        var hops = 0
        while (true) {
            out.addFirst(cur)
            val parent = cur.strOrNull("parentUid") ?: return out.toList()
            if (hops++ >= 32) return emptyList()
            cur = byUid[parent] ?: return emptyList()
        }
    }

    fun doorConfig(drawerUid: String, name: String): String =
        JSONObject().put("drawerDoorFor", drawerUid).put("panelName", name).toString()

    /** A drawer inside [parentUid], or a cabinet of this record when null. */
    fun createDrawer(store: DesktopStore, name: String, parentUid: String?): JSONObject {
        val roomUid = if (parentUid == null && store.roomUid.isNotBlank()) store.roomUid else null
        val siblings = drawersLive(store).filter {
            it.strOrNull("parentUid") == parentUid && (parentUid != null || it.strOrNull("roomUid") == roomUid)
        }
        var finalName = name.trim()
        var n = 2
        while (siblings.any { it.optString("name").equals(finalName, ignoreCase = true) }) finalName = "${name.trim()} ·${n++}"
        return store.newRow(T.DRAWERS) {
            put("name", finalName)
            put("parentUid", parentUid ?: JSONObject.NULL)
            put("roomUid", roomUid ?: JSONObject.NULL)
            put("createdAt", System.currentTimeMillis())
        }
    }

    fun renameDrawer(store: DesktopStore, uid: String, name: String) {
        if (name.isBlank()) return
        store.editRow(T.DRAWERS, uid) { put("name", name.trim()) }
        store.editOwnLayout {
            val panels = PanelOps.panelsOf(this)
            panels.forEach { p ->
                val cfg = runCatching { JSONObject(p.optString("displayConfig", "{}")) }.getOrNull() ?: return@forEach
                if (cfg.optString("drawerDoorFor", "") == uid) {
                    p.put("displayConfig", cfg.put("panelName", name.trim()).toString())
                }
            }
            put("panels", panels.toArray())
        }
    }

    /** Delete a drawer: notes archived (history kept), children go too, doors and interiors removed. */
    fun deleteDrawer(store: DesktopStore, uid: String) {
        val drawers = drawersLive(store)
        val byParent = drawers.groupBy { it.strOrNull("parentUid") }
        val doomed = mutableListOf<String>()
        fun collect(u: String) {
            doomed += u
            byParent[u].orEmpty().forEach { collect(it.optString("uid")) }
        }
        collect(uid)
        val doomedSet = doomed.toSet()
        store.rows(T.METRICS).filter { it.isLive && isNote(it) && drawerUidOf(it) in doomedSet }
            .forEach { m -> store.editRow(T.METRICS, m.optString("uid")) { put("isArchived", true) } }
        store.editOwnLayout {
            val panels = PanelOps.panelsOf(this)
            val gone = panels.filter { p ->
                val door = runCatching { JSONObject(p.optString("displayConfig", "{}")).optString("drawerDoorFor", "") }
                    .getOrDefault("")
                p.optString("drawerUid", "") in doomedSet || door in doomedSet
            }.map { it.optLong("id") }.toSet()
            put("panels", panels.filter { it.optLong("id") !in gone }.toArray())
            val links = optJSONArray("panelMetrics")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
            put("panelMetrics", links.filter { it.optLong("panelId") !in gone }.toArray())
        }
        doomed.forEach { store.tombstone(T.DRAWERS, it) }
    }

    /** File a note in [drawerUid] (same record only); its filing panel follows. */
    fun moveNoteToDrawer(store: DesktopStore, metricUid: String, drawerUid: String) {
        val metric = store.rows(T.METRICS).firstOrNull { it.optString("uid") == metricUid } ?: return
        val old = drawerUidOf(metric)
        if (old == drawerUid) return
        store.editRow(T.METRICS, metricUid) {
            val cfg = runCatching { JSONObject(optString("config", "{}")) }.getOrDefault(JSONObject())
            cfg.put("drawerUid", drawerUid); cfg.remove("lastDrawerUid")
            put("config", cfg.toString())
        }
        store.editOwnLayout {
            val panels = PanelOps.panelsOf(this)
            val links = optJSONArray("panelMetrics")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
            val holders = links.filter { it.optString("metricUid") == metricUid }.map { it.optLong("panelId") }.toSet()
            val filing = panels.firstOrNull { p ->
                p.optLong("id") in holders && p.isNull("parentPanelId") &&
                    p.optString("drawerUid", "") == (old ?: "") &&
                    links.count { it.optLong("panelId") == p.optLong("id") } == 1
            }
            if (filing != null) {
                // The first free slot on the destination surface, not the
                // bottom of a column-0 stack — the same placement every other
                // panel gets (PanelOps.freeSlot). The moving panel itself is
                // still on its OLD surface in [panels], so it never blocks
                // its own landing slot.
                val (col, row) = PanelOps.freeSlot(
                    panels.filter { it.optLong("id") != filing.optLong("id") },
                    drawerUid, page = 0,
                    filing.optInt("gridColSpan", 2), filing.optInt("gridRowSpan", 2),
                )
                filing.put("drawerUid", drawerUid).put("gridPage", 0).put("gridCol", col).put("gridRow", row)
                put("panels", panels.toArray())
            }
        }
        ensure(store)
    }

    /**
     * Keep the cabinet whole on THIS device: the default cabinet row exists
     * (derived uid — converges with the phone), every live note is filed,
     * every filed note has its filing panel on its drawer's surface in our
     * own layout, and every drawer first seen here gets a door — scoped by
     * a seen-set, so a door the user removed stays removed.
     */
    fun ensure(store: DesktopStore) {
        val inRoom = store.roomUid.isNotBlank()
        val roomUid = if (inRoom) store.roomUid else null
        val defaultUid = if (inRoom) SyncStamp.defaultCabinetUid(store.roomUid) else SyncStamp.HOME_CABINET_UID
        var drawers = drawersLive(store)
        // A TOMBSTONED default cabinet is REVIVED, never re-minted: the
        // uid is derived, so a fresh row under it would resurrect the
        // deletion on every device forever (the phone's RepairCabinets
        // learned this first). The dialog no longer offers deleting it,
        // but an old record may carry the tombstone.
        val revived = if (drawers.none { it.optString("uid") == defaultUid }) {
            store.rows(T.DRAWERS).firstOrNull { it.optString("uid") == defaultUid && !it.isLive }
                ?.also { store.editRow(T.DRAWERS, defaultUid) { put("deletedAt", JSONObject.NULL) } }
        } else null
        if (revived != null) drawers = drawersLive(store)
        val cabinet = drawers.firstOrNull { it.optString("uid") == defaultUid }
            ?: drawers.firstOrNull { it.isNull("parentUid") && it.strOrNull("roomUid") == roomUid }
            ?: store.newRow(T.DRAWERS) {
                put("uid", defaultUid)
                put("name", SyncStamp.DEFAULT_CABINET_NAME)
                put("parentUid", JSONObject.NULL)
                put("roomUid", roomUid ?: JSONObject.NULL)
                put("createdAt", System.currentTimeMillis())
            }
        drawers = drawersLive(store)
        val drawerUids = drawers.map { it.optString("uid") }.toSet()

        // File every unfiled live note into the default cabinet.
        store.rows(T.METRICS)
            .filter { it.isLive && isNote(it) && !it.optBoolean("isArchived") && drawerUidOf(it) == null }
            .forEach { m ->
                store.editRow(T.METRICS, m.optString("uid")) {
                    val cfg = runCatching { JSONObject(optString("config", "{}")) }.getOrDefault(JSONObject())
                    put("config", cfg.put("drawerUid", cabinet.optString("uid")).toString())
                }
            }

        val own = store.ownLayoutOrRoom() ?: return
        // Filing panels.
        val panels = PanelOps.panelsOf(own)
        val links = own.optJSONArray("panelMetrics")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
        val byId = panels.associateBy { it.optLong("id") }
        fun topSurfaceOf(panelId: Long): String? {
            var cur = byId[panelId] ?: return null
            var hops = 0
            while (!cur.isNull("parentPanelId") && hops++ < 12) cur = byId[cur.optLong("parentPanelId")] ?: return null
            return cur.optString("drawerUid", "").takeIf { it.isNotBlank() }
        }
        val surfacesOf = links.groupBy({ it.optString("metricUid") }, { topSurfaceOf(it.optLong("panelId")) })

        // DRAWERS FIRST, THEN NOTES — and each kind in its own band.
        //
        // Doors used to be placed after the filing panels, so a drawer
        // landed in whatever gap the last note left and the two kinds
        // interleaved. A cabinet reads like a folder: the folders it holds
        // come first, the loose papers after, and the line between them is
        // a row (Jim). Doors are placed first here, and the notes then
        // begin on a fresh row rather than filling in beside them.
        val seen = Prefs.seenDrawerUids()
        val fresh = drawers.filter { it.optString("uid") !in seen }
        if (fresh.isNotEmpty()) {
            val doored = PanelOps.panelsOf(store.ownLayoutOrRoom() ?: own).mapNotNull { p ->
                runCatching { JSONObject(p.optString("displayConfig", "{}")).optString("drawerDoorFor", "") }
                    .getOrDefault("").takeIf { it.isNotBlank() }
            }.toSet()
            fresh.sortedBy { it.optString("name").lowercase() }.forEach { d ->
                val uid = d.optString("uid")
                if (uid in doored) return@forEach
                // The default cabinet gets no door unasked (the phone's
                // rule): "Door to an existing cabinet" in Add puts one on.
                if (uid == defaultUid) return@forEach
                if (cabinetOf(uid, drawers) == null) return@forEach
                PanelOps.addDoorPanel(store, doorConfig(uid, d.optString("name")), d.strOrNull("parentUid"))
            }
            Prefs.markDrawersSeen(seen + drawers.map { it.optString("uid") })
        }

        // Filing panels for the notes, each surface's first one starting a
        // new row so the doors above keep a band of their own.
        val startedRow = mutableSetOf<String>()
        store.rows(T.METRICS)
            .filter { it.isLive && isNote(it) && !it.optBoolean("isArchived") }
            .sortedBy { it.metricLabel().lowercase() }
            .forEach { m ->
                val d = drawerUidOf(m) ?: return@forEach
                if (d !in drawerUids) return@forEach
                if (d in surfacesOf[m.optString("uid")].orEmpty()) return@forEach
                PanelOps.addPanelForMetric(
                    store, m.optString("uid"), m.optLong("id"), drawerUid = d,
                    startNewRow = startedRow.add(d),
                )
            }
    }
}

/** The desktop's one-time switch and the drawer's own files (FILING_CABINET_SPEC.md §5, §8). */
object CabinetFiles {
    data class Entry(val name: String, val file: java.io.File, val size: Long)

    /** `cabinets/<cabinet>/<drawer>/…` under the record folder for [drawerUid], or null if broken. */
    fun folderFor(store: DesktopStore, drawerUid: String): java.io.File? {
        val drawers = CabinetOps.drawersLive(store)
        val chain = CabinetOps.chain(drawerUid, drawers)
        if (chain.isEmpty()) return null
        var dir = java.io.File(store.folder, com.eumeter.app.domain.sync.CabinetPaths.ROOT)
        for (d in chain) dir = java.io.File(dir, segmentFor(d, drawers))
        return dir
    }

    /** By UID on both sides — see CabinetFolders.segmentFor: a row id is
     *  per-device, so keying a folder name on one made two devices spell the
     *  same drawer differently and push each other's spelling forever. */
    fun segmentFor(d: JSONObject, drawers: List<JSONObject>): String =
        com.eumeter.app.domain.sync.CabinetPaths.segmentForUid(
            d.optString("name"), d.optString("uid"),
        ) { base ->
            drawers.any {
                it.optString("uid") != d.optString("uid") &&
                    it.optString("uid") < d.optString("uid") &&
                    it.strOrNull("parentUid") == d.strOrNull("parentUid") &&
                    (it.strOrNull("parentUid") != null || it.strOrNull("roomUid") == d.strOrNull("roomUid")) &&
                    com.eumeter.app.domain.sync.CabinetPaths.segment(it.optString("name")).equals(base, ignoreCase = true)
            }
        }

    /** The drawer folder's own files — never the note projections, dot-files or conflict copies. */
    fun filesIn(store: DesktopStore, drawerUid: String): List<Entry> {
        val dir = folderFor(store, drawerUid) ?: return emptyList()
        return (dir.listFiles() ?: return emptyList())
            .filter { it.isFile && !it.name.startsWith(".") && !it.name.endsWith(".md", true) && !it.name.contains(".conflict-") }
            .sortedBy { it.name.lowercase() }
            .map { Entry(it.name, it, it.length()) }
    }

    /** Open a file in whatever the desktop uses for it: xdg-open first, then AWT. */
    fun openExternally(file: java.io.File) {
        runCatching {
            ProcessBuilder("xdg-open", file.absolutePath).redirectErrorStream(true).start()
        }.onFailure {
            runCatching { java.awt.Desktop.getDesktop().open(file) }
        }
    }

    data class ImportResult(val notes: Int, val drawers: Int, val files: Int, val skippedNotes: Int)

    /**
     * Copy a folder of markdown into the record: every `.md` a standing note
     * filed in the drawer that mirrors its folder, every other file copied
     * beside it, dot-folders skipped, the source untouched. [parentUid] null
     * makes a new cabinet named after the folder in this record.
     */
    fun importFolder(store: DesktopStore, src: java.io.File, parentUid: String?): ImportResult =
        // ONE journal append for the whole vault. Row-at-a-time writes made
        // the import quadratic in journal bytes (see DesktopStore.bulk).
        store.bulk { importFolderInner(store, src, parentUid) }

    private fun importFolderInner(store: DesktopStore, src: java.io.File, parentUid: String?): ImportResult {
        var notes = 0; var drawers = 0; var files = 0; var skipped = 0
        val root = if (parentUid != null) {
            CabinetOps.drawersLive(store).firstOrNull { it.optString("uid") == parentUid } ?: return ImportResult(0, 0, 0, 0)
        } else {
            drawers++
            CabinetOps.createDrawer(store, src.name.ifBlank { "Vault" }, null)
        }
        val taken = store.rows(T.METRICS).filter { it.isLive }.map { it.optString("name").lowercase() }.toMutableSet()
        fun importDir(dir: java.io.File, drawer: JSONObject, depth: Int) {
            if (depth > 24) return
            val live = CabinetOps.drawersLive(store)
            val here = store.rows(T.METRICS).filter {
                it.isLive && CabinetOps.isNote(it) && !it.optBoolean("isArchived") && CabinetOps.drawerUidOf(it) == drawer.optString("uid")
            }.map { it.optString("name").lowercase() }.toSet()
            val dest by lazy { folderFor(store, drawer.optString("uid"))?.also { it.mkdirs() } }
            (dir.listFiles() ?: return).sortedBy { it.name.lowercase() }.forEach { child ->
                val name = child.name
                if (com.eumeter.app.domain.sync.VaultNotes.isHidden(name)) return@forEach
                when {
                    child.isDirectory -> {
                        val sub = live.firstOrNull {
                            it.strOrNull("parentUid") == drawer.optString("uid") && it.optString("name").equals(name, true)
                        } ?: CabinetOps.createDrawer(store, name, drawer.optString("uid")).also { drawers++ }
                        importDir(child, sub, depth + 1)
                    }
                    name.endsWith(".md", true) -> {
                        val noteName = com.eumeter.app.domain.sync.VaultNotes.noteName(name)
                        if (noteName.lowercase() in here) { skipped++; return@forEach }
                        val text = runCatching { child.readText() }.getOrDefault("")
                        var finalName = noteName.ifBlank { "note" }
                        var n = 2
                        while (finalName.lowercase() in taken) finalName = "$noteName ·${n++}"
                        taken += finalName.lowercase()
                        val type = if (com.eumeter.app.domain.sync.VaultNotes.isTodo(text)) "TODO" else "NOTE"
                        val metric = Ops.createMetric(store, finalName, type)
                        store.editRow(T.METRICS, metric.optString("uid")) {
                            put(
                                "config",
                                JSONObject()
                                    .put("drawerUid", drawer.optString("uid"))
                                    // WHAT WE READ, so an untouched note can
                                    // be recognised later and left alone —
                                    // the file the user imported IS its
                                    // projection until they edit it
                                    // (VaultNotes.isPristine).
                                    .put(
                                        com.eumeter.app.domain.sync.VaultNotes.IMPORTED_SIG_KEY,
                                        com.eumeter.app.domain.sync.VaultNotes.importSignature(text),
                                    )
                                    .toString(),
                            )
                            put("editLockMode", "ALWAYS_EDITABLE")
                            com.eumeter.app.domain.sync.VaultNotes.tagsCsv(text)?.let { put("tags", it) }
                        }
                        val row = store.rows(T.METRICS).first { it.optString("uid") == metric.optString("uid") }
                        Ops.appendStandingVersion(store, row, text)
                        // THE ORIGINAL FILE IS THE PROJECTION. Copied in
                        // verbatim — the same bytes the user handed us, no
                        // frontmatter, no re-rendering — and left untouched
                        // by every backup for as long as the note stays
                        // pristine. Without this the cabinet folder would
                        // hold nothing until some device regenerated it,
                        // which is the work this whole change removes.
                        dest?.let { d ->
                            val target = java.io.File(d, "$finalName.md")
                            if (!target.exists()) runCatching { target.writeText(text) }
                        }
                        notes++
                    }
                    else -> {
                        val d = dest ?: return@forEach
                        val target = java.io.File(d, name)
                        if (!target.exists()) runCatching { child.copyTo(target) }
                        files++
                    }
                }
            }
        }
        importDir(src, root, 0)
        CabinetOps.ensure(store)
        return ImportResult(notes, drawers, files, skipped)
    }
}
