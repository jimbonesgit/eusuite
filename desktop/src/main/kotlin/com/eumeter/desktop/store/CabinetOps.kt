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

    /**
     * Where a note is filed, read off its config blob — CACHED BY ROW.
     * Every door count, every cabinet listing and every repair pass parses
     * this for every note in the record, several times per revision; on a
     * vault of hundreds of notes that was thousands of JSON parses per
     * repaint. Rows are immutable once in the store (edits copy), so the
     * row instance is a sound key; weak, so dropped rows take their entry
     * with them.
     */
    private val drawerUidCache: MutableMap<JSONObject, java.util.Optional<String>> =
        java.util.Collections.synchronizedMap(java.util.WeakHashMap())

    fun drawerUidOf(metricRow: JSONObject): String? =
        drawerUidCache.getOrPut(metricRow) {
            java.util.Optional.ofNullable(
                runCatching { JSONObject(metricRow.strOrNull("config") ?: "{}").optString("drawerUid", "") }
                    .getOrDefault("").takeIf { it.isNotBlank() },
            )
        }.orElse(null)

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

    /**
     * Show one of eufiles' tracked folders in this cabinet (or none): the
     * synced `folderLink` field — JSON {deviceId, folderUid, name}. The
     * phone's DrawerEntity.folderLink is the same field.
     */
    fun setFolderLink(store: DesktopStore, uid: String, link: String?) {
        store.editRow(T.DRAWERS, uid) { put("folderLink", link ?: JSONObject.NULL) }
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

    /**
     * AN EMPTY CABINET WITH NO DOOR LEFT IS A TRACE, NOT A CABINET (Jim,
     * 2026-11-06: an accidental cabinet, door removed at once, "leaves a
     * disproportional trace on the record and search"). Called after a door
     * comes off: if the cabinet holds nothing — no live metric filed in it
     * or below, no child cabinet — and no door to it stands anywhere in this
     * layout, the row goes, as the row menu's Delete does for an empty one.
     * Unsorted never goes.
     */
    fun dropTrace(store: DesktopStore, uid: String) {
        if (!isEmptyTrace(store, uid)) return
        val doorsLeft = PanelOps.panelsOf(store.ownLayoutOrRoom()).any { p ->
            runCatching { JSONObject(p.optString("displayConfig", "{}")).optString("drawerDoorFor", "") }.getOrDefault("") == uid
        }
        if (doorsLeft) return
        deleteDrawer(store, uid)
    }

    /**
     * Nothing at all in the cabinet (the phone's DrawerAdminUseCase.isEmptyTrace):
     * not Unsorted, no child cabinet, no metric filed there — ARCHIVED
     * included, since "bring back" needs its cabinet — and no panel on its
     * surface at all (a widget, an app tile, a room door, a drawer count).
     */
    fun isEmptyTrace(store: DesktopStore, uid: String): Boolean {
        val drawers = drawersLive(store)
        val row = drawers.firstOrNull { it.optString("uid") == uid } ?: return false
        if (SyncStamp.isUnsortedUid(uid, row.strOrNull("roomUid"))) return false
        if (drawers.any { it.strOrNull("parentUid") == uid }) return false
        if (store.rows(T.METRICS).any { it.isLive && drawerUidOf(it) == uid }) return false
        return PanelOps.panelsOf(store.ownLayoutOrRoom()).none { it.optString("drawerUid", "") == uid }
    }

    /**
     * Is [panelId] the ONLY door to an EMPTY cabinet? Then removing it is
     * ambiguous — off the grid, or gone for good — and the UI asks (Jim,
     * 2026-11-07). Returns (cabinet uid, name), or null.
     */
    fun emptyCabinetBehind(store: DesktopStore, panelId: Long): Pair<String, String>? {
        val panels = PanelOps.panelsOf(store.ownLayoutOrRoom())
        val p = panels.firstOrNull { it.optLong("id") == panelId } ?: return null
        val uid = runCatching { JSONObject(p.optString("displayConfig", "{}")).optString("drawerDoorFor", "") }.getOrDefault("")
            .takeIf { it.isNotBlank() } ?: return null
        // A bare door: no metrics, nothing nested.
        val links = store.ownLayoutOrRoom()?.optJSONArray("panelMetrics")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
        if (links.any { it.optLong("panelId") == panelId }) return null
        if (panels.any { (it.opt("parentPanelId") as? Number)?.toLong() == panelId }) return null
        val otherDoors = panels.any { q ->
            q.optLong("id") != panelId &&
                runCatching { JSONObject(q.optString("displayConfig", "{}")).optString("drawerDoorFor", "") }.getOrDefault("") == uid
        }
        if (otherDoors || !isEmptyTrace(store, uid)) return null
        val name = drawersLive(store).firstOrNull { it.optString("uid") == uid }?.optString("name") ?: "cabinet"
        return uid to name
    }

    /** Delete a drawer: what is filed in it is archived (history kept; notes and every other kind, as the phone does), children go too, doors and interiors removed. */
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
        store.rows(T.METRICS).filter { it.isLive && drawerUidOf(it) in doomedSet }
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

    /**
     * File a note in [drawerUid] (same record only; null = AT HOME, §16);
     * its filing panel follows — the first top-level panel that holds only
     * this note on the old surface — and every window stays.
     */
    fun moveNoteToDrawer(store: DesktopStore, metricUid: String, drawerUid: String?) {
        val metric = store.rows(T.METRICS).firstOrNull { it.optString("uid") == metricUid } ?: return
        val old = drawerUidOf(metric)
        if (old == drawerUid) return
        store.editRow(T.METRICS, metricUid) {
            val cfg = runCatching { JSONObject(optString("config", "{}")) }.getOrDefault(JSONObject())
            if (drawerUid != null) cfg.put("drawerUid", drawerUid) else cfg.remove("drawerUid")
            cfg.remove("lastDrawerUid")
            put("config", cfg.toString())
        }
        var carried = false
        store.editOwnLayout {
            val panels = PanelOps.panelsOf(this)
            val links = optJSONArray("panelMetrics")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
            val holders = links.filter { it.optString("metricUid") == metricUid }.map { it.optLong("panelId") }.toSet()
            val alreadyThere = panels.any { p ->
                p.optLong("id") in holders && p.isNull("parentPanelId") &&
                    p.optString("drawerUid", "") == (drawerUid ?: "")
            }
            val filing = if (alreadyThere) null else panels.firstOrNull { p ->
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
                if (drawerUid != null) filing.put("drawerUid", drawerUid) else filing.remove("drawerUid")
                filing.put("gridPage", 0).put("gridCol", col).put("gridRow", row)
                put("panels", panels.toArray())
                carried = true
            } else carried = alreadyThere
        }
        // A home note must be visible somewhere: the drawer repair only
        // supplies filing panels for drawers.
        if (!carried && drawerUid == null) {
            PanelOps.addPanelForMetric(store, metricUid, metric.optLong("id"))
        }
        ensure(store)
    }

    // ── Search, recents and the row menu (FILING_CABINET_SPEC.md "Next: search") ──

    /** Every drawer under [uid], itself excluded, parents before children. */
    fun subtree(uid: String, drawers: List<JSONObject>): List<JSONObject> {
        val byParent = drawers.groupBy { it.strOrNull("parentUid") }
        val out = mutableListOf<JSONObject>()
        val queue = ArrayDeque(listOf(uid))
        var hops = 0
        while (queue.isNotEmpty() && hops++ < 10_000) {
            val u = queue.removeFirst()
            byParent[u].orEmpty().forEach { out += it; queue.addLast(it.optString("uid")) }
        }
        return out
    }

    /** "Cabinet › Drawer" for a filing, "Home" for none — the place line under a search hit. */
    fun placeOf(drawerUid: String?, drawers: List<JSONObject>): String =
        if (drawerUid == null) "Home"
        else chain(drawerUid, drawers).joinToString(" › ") { it.optString("name") }.ifBlank { "Home" }

    /** What a note is called on screen: its display name when it has one, else its name. */
    fun noteName(metricRow: JSONObject): String =
        runCatching { JSONObject(metricRow.strOrNull("config") ?: "{}").optString("displayName", "") }
            .getOrDefault("").ifBlank { metricRow.optString("name") }

    /** The newest live version of a note — its current text (a reset is an empty page, not a version). */
    fun latestVersion(store: DesktopStore, metricUid: String): JSONObject? =
        store.entriesOf(metricUid)
            .filter { !it.optBoolean("isReset") && !it.optBoolean("isSummary") }
            .maxByOrNull { it.optLong("timestamp") }

    /**
     * Everything under [drawerUid] as search entries: its drawers (all the
     * way down), the notes filed in any of them WITH their current text,
     * and the files of this drawer's own folder. The shared engine matches.
     */
    fun searchEntries(
        store: DesktopStore,
        drawerUid: String,
        files: List<CabinetFiles.Entry>,
    ): List<com.eumeter.ui.cabinet.SearchEntry> {
        val drawers = drawersLive(store)
        val inside = subtree(drawerUid, drawers)
        val uids = inside.map { it.optString("uid") }.toSet() + drawerUid
        return buildList {
            inside.forEach { d ->
                add(com.eumeter.ui.cabinet.SearchEntry(
                    key = "drawer:${d.optString("uid")}",
                    kind = if (d.isNull("parentUid")) com.eumeter.ui.cabinet.DrawerListItem.Kind.CABINET
                    else com.eumeter.ui.cabinet.DrawerListItem.Kind.DRAWER,
                    name = d.optString("name"),
                    place = placeOf(d.strOrNull("parentUid"), drawers),
                    modifiedAt = d.optLong("updatedAt").takeIf { it > 0L },
                ))
            }
            store.rows(T.METRICS)
                .filter { it.isLive && !it.optBoolean("isArchived") && drawerUidOf(it) in uids }
                .forEach { m -> add(metricSearchEntry(store, m, drawers)) }
            files.forEach { f ->
                add(com.eumeter.ui.cabinet.SearchEntry(
                    key = "file:${f.file.absolutePath}", kind = com.eumeter.ui.cabinet.DrawerListItem.Kind.FILE,
                    name = f.name, place = placeOf(drawerUid, drawers),
                    modifiedAt = f.file.lastModified().takeIf { it > 0L },
                ))
            }
        }
    }

    /** A housed thing as a search entry: a note with its text, any other metric by name (§17). */
    private fun metricSearchEntry(store: DesktopStore, m: JSONObject, drawers: List<JSONObject>): com.eumeter.ui.cabinet.SearchEntry {
        val uid = m.optString("uid")
        return if (isNote(m)) {
            val v = latestVersion(store, uid)
            com.eumeter.ui.cabinet.SearchEntry(
                key = "note:$uid", kind = com.eumeter.ui.cabinet.DrawerListItem.Kind.NOTE,
                name = noteName(m), text = v?.strOrNull("valueText"),
                place = placeOf(drawerUidOf(m), drawers),
                modifiedAt = v?.optLong("timestamp") ?: m.optLong("createdAt").takeIf { it > 0L },
            )
        } else com.eumeter.ui.cabinet.SearchEntry(
            key = "metric:$uid", kind = com.eumeter.ui.cabinet.DrawerListItem.Kind.PANEL,
            name = m.metricLabel(), place = placeOf(drawerUidOf(m), drawers),
            modifiedAt = m.optLong("createdAt").takeIf { it > 0L },
        )
    }

    /**
     * HOME AS A CABINET (§17.6): the whole record as search entries — every
     * cabinet of it, every note with its text, every other metric by name.
     */
    fun searchHomeEntries(store: DesktopStore): List<com.eumeter.ui.cabinet.SearchEntry> {
        val drawers = drawersLive(store)
        val roomUid = store.roomUid.takeIf { store.roomMode && it.isNotBlank() }
        val inRecord = drawers.filter { cabinetOf(it.optString("uid"), drawers)?.strOrNull("roomUid") == roomUid }
        val uids = inRecord.map { it.optString("uid") }.toSet()
        return buildList {
            inRecord.forEach { d ->
                add(com.eumeter.ui.cabinet.SearchEntry(
                    key = "drawer:${d.optString("uid")}",
                    kind = if (d.isNull("parentUid")) com.eumeter.ui.cabinet.DrawerListItem.Kind.CABINET
                    else com.eumeter.ui.cabinet.DrawerListItem.Kind.DRAWER,
                    name = d.optString("name"),
                    place = placeOf(d.strOrNull("parentUid"), drawers),
                    modifiedAt = d.optLong("updatedAt").takeIf { it > 0L },
                ))
            }
            // The store is one record already (room mode holds the room's
            // record), so every live metric of it is in scope: housed ones
            // through a cabinet of this record, the rest on the floor.
            store.rows(T.METRICS)
                .filter { m ->
                    m.isLive && !m.optBoolean("isArchived") &&
                        m.optString("inputType") != "SPACER" && m.optString("inputType") != "WIDGET" && m.optString("inputType") != "ROOM" &&
                        (drawerUidOf(m)?.let { it in uids } ?: true)
                }
                .forEach { m -> add(metricSearchEntry(store, m, drawers)) }
        }
    }

    /** The notes this device opened lately, newest first — the Opened column's own ledger (Prefs). */
    fun recentNotes(store: DesktopStore, limit: Int = 30): List<com.eumeter.ui.cabinet.RecentNote> {
        val drawers = drawersLive(store)
        val byUid = store.rows(T.METRICS)
            .filter { it.isLive && !it.optBoolean("isArchived") && isNote(it) }
            .associateBy { it.optString("uid") }
        return Prefs.cabinetOpened().entries.asSequence()
            .filter { it.key.startsWith("note:") }
            .sortedByDescending { it.value }
            .mapNotNull { (k, at) ->
                byUid[k.removePrefix("note:")]?.let { m ->
                    com.eumeter.ui.cabinet.RecentNote(k, noteName(m), placeOf(drawerUidOf(m), drawers), at)
                }
            }
            .take(limit).toList()
    }

    /** An explicit rename: the name is the user's now, so auto-naming stops (§16). */
    fun renameNote(store: DesktopStore, metricUid: String, name: String) {
        val t = name.trim()
        if (t.isBlank()) return
        store.editRow(T.METRICS, metricUid) {
            put("name", t)
            val cfg = runCatching { JSONObject(optString("config", "{}")) }.getOrDefault(JSONObject())
            cfg.remove("untitled")
            cfg.remove(AUTO_NAME_KEY)
            if (cfg.has("displayName")) cfg.put("displayName", t)
            put("config", cfg.toString())
        }
    }

    /**
     * Re-parent a drawer (never a cabinet, never into itself or its own
     * descendant, never across records) and carry its door onto the new
     * parent's surface — the phone's HomeViewModel.moveDrawer, here.
     */
    fun moveDrawer(store: DesktopStore, uid: String, newParentUid: String) {
        val drawers = drawersLive(store)
        val d = drawers.firstOrNull { it.optString("uid") == uid } ?: return
        if (d.isNull("parentUid") || uid == newParentUid) return
        var cur: String? = newParentUid
        var hops = 0
        while (cur != null && hops++ < 32) {
            if (cur == uid) return
            cur = drawers.firstOrNull { it.optString("uid") == cur }?.strOrNull("parentUid")
        }
        val src = cabinetOf(uid, drawers) ?: return
        val dst = cabinetOf(newParentUid, drawers) ?: return
        if (src.strOrNull("roomUid") != dst.strOrNull("roomUid")) return
        store.editRow(T.DRAWERS, uid) { put("parentUid", newParentUid) }
        store.editOwnLayout {
            val panels = PanelOps.panelsOf(this)
            val door = panels.firstOrNull { p ->
                p.isNull("parentPanelId") &&
                    runCatching { JSONObject(p.optString("displayConfig", "{}")).optString("drawerDoorFor", "") }
                        .getOrDefault("") == uid
            } ?: return@editOwnLayout
            val (col, row) = PanelOps.freeSlot(
                panels.filter { it.optLong("id") != door.optLong("id") },
                newParentUid, page = 0,
                door.optInt("gridColSpan", 2), door.optInt("gridRowSpan", 2),
            )
            door.put("drawerUid", newParentUid).put("gridPage", 0).put("gridCol", col).put("gridRow", row)
            put("panels", panels.toArray())
        }
    }

    /**
     * A panel that is not a single thing — a drawer (compound), a spacer, a
     * room door — dropped on a cabinet door (§17.5): every metric it holds
     * is housed there and the panel slides onto the cabinet's surface.
     * Same record only; the caller checks that.
     */
    fun housePanelInDrawer(store: DesktopStore, panelId: Long, drawerUid: String, metricUids: List<String>) {
        for (uid in metricUids) {
            val row = store.rows(T.METRICS).firstOrNull { it.optString("uid") == uid && it.isLive } ?: continue
            if (drawerUidOf(row) == drawerUid) continue
            store.editRow(T.METRICS, uid) {
                val cfg = runCatching { JSONObject(optString("config", "{}")) }.getOrDefault(JSONObject())
                cfg.put("drawerUid", drawerUid); cfg.remove("lastDrawerUid")
                put("config", cfg.toString())
            }
        }
        store.editOwnLayout {
            val panels = PanelOps.panelsOf(this)
            val panel = panels.firstOrNull { it.optLong("id") == panelId && it.isNull("parentPanelId") } ?: return@editOwnLayout
            val (col, row) = PanelOps.freeSlot(
                panels.filter { it.optLong("id") != panelId },
                drawerUid, page = 0,
                panel.optInt("gridColSpan", 2), panel.optInt("gridRowSpan", 2),
            )
            panel.put("drawerUid", drawerUid).put("gridPage", 0).put("gridCol", col).put("gridRow", row)
            put("panels", panels.toArray())
        }
    }

    /**
     * Where a drawer can move: the drawers of its own record as a tree
     * (parentKey links, the picker folds them), minus itself, everything
     * under it, and Unsorted. Where it already is stays in the tree but
     * marked current — unpickable, and the tree opens on it. Empty for a
     * cabinet — it is the top.
     */
    fun drawerDestinations(store: DesktopStore, uid: String): List<com.eumeter.ui.cabinet.WindowDestination> {
        val drawers = drawersLive(store)
        val d = drawers.firstOrNull { it.optString("uid") == uid } ?: return emptyList()
        if (d.isNull("parentUid")) return emptyList()
        val parentUid = d.optString("parentUid")
        val excluded = subtree(uid, drawers).map { it.optString("uid") }.toSet() + uid
        val roomUid = cabinetOf(uid, drawers)?.strOrNull("roomUid")
        return drawers
            .filter { it.optString("uid") !in excluded && cabinetOf(it.optString("uid"), drawers)?.strOrNull("roomUid") == roomUid }
            .filter { it.optString("uid") == parentUid || !SyncStamp.isUnsortedUid(it.optString("uid"), it.strOrNull("roomUid")) }
            .sortedBy { it.optString("name").lowercase() }
            .map {
                com.eumeter.ui.cabinet.WindowDestination(
                    com.eumeter.ui.cabinet.FilingKeys.drawer(it.optString("uid")),
                    it.optString("name"),
                    if (it.isNull("parentUid")) "cabinet" else "drawer",
                    parentKey = it.strOrNull("parentUid")?.let { p -> com.eumeter.ui.cabinet.FilingKeys.drawer(p) },
                    current = it.optString("uid") == parentUid,
                )
            }
    }

    /** Notes and drawers under [uid] — 0 means it can go without a question. */
    fun drawerContents(store: DesktopStore, uid: String): Int {
        val drawers = drawersLive(store)
        val uids = subtree(uid, drawers).map { it.optString("uid") }.toSet() + uid
        val housed = store.rows(T.METRICS).count { it.isLive && !it.optBoolean("isArchived") && drawerUidOf(it) in uids }
        return housed + (uids.size - 1)
    }

    // ── Loose notes and filing from the editor (§16) ──────────────────────

    private const val UNTITLED_NAME = "Untitled note"
    /** The name the note gave itself (phone: Filing.AUTO_NAME_KEY) — while
     *  the stored name still equals it, a title set later becomes the name;
     *  a hand rename anywhere makes the name the person's and drops it. */
    private const val AUTO_NAME_KEY = "autoName"

    private fun isUntitled(metricRow: JSONObject): Boolean =
        runCatching { JSONObject(metricRow.strOrNull("config") ?: "{}").optBoolean("untitled", false) }.getOrDefault(false)

    private fun isAutoNamed(metricRow: JSONObject): Boolean = isUntitled(metricRow) ||
        runCatching { JSONObject(metricRow.strOrNull("config") ?: "{}").optString(AUTO_NAME_KEY, "").isNotBlank() }.getOrDefault(false)

    /** Resolve a FilingKeys key to a drawer uid (null = home), minting Unsorted on demand. */
    fun resolveDestination(store: DesktopStore, key: String): String? = when {
        key == com.eumeter.ui.cabinet.FilingKeys.HOME -> null
        key == com.eumeter.ui.cabinet.FilingKeys.UNSORTED -> ensureUnsorted(store).optString("uid")
        else -> com.eumeter.ui.cabinet.FilingKeys.drawerUidOf(key)
    }

    /**
     * THE COMPOSE BUTTON: a standing note without the form, born
     * "Untitled note", filed where loose notes go — the drawer you stand
     * in, else the record's "new notes go to" choice (a room's always its
     * Unsorted) — with its filing panel placed. Returns the metric row.
     */
    fun createLooseNote(store: DesktopStore, activeDrawerUid: String?): JSONObject {
        val drawers = drawersLive(store)
        val roomUid = store.roomUid.takeIf { store.roomMode && it.isNotBlank() }
        val dest: String? = activeDrawerUid ?: run {
            val key = if (roomUid == null) Prefs.newNotesGoTo() else com.eumeter.ui.cabinet.FilingKeys.UNSORTED
            val wanted = resolveDestination(store, key)
            if (key.startsWith(com.eumeter.ui.cabinet.FilingKeys.DRAWER_PREFIX) &&
                (wanted == null || drawers.none { it.optString("uid") == wanted } ||
                    cabinetOf(wanted, drawers)?.strOrNull("roomUid") != roomUid)
            ) resolveDestination(store, com.eumeter.ui.cabinet.FilingKeys.UNSORTED) else wanted
        }
        val taken = store.rows(T.METRICS).filter { it.isLive }.map { it.optString("name").lowercase() }.toSet()
        var name = UNTITLED_NAME
        var n = 2
        while (name.lowercase() in taken) name = "$UNTITLED_NAME ·${n++}"
        val metric = Ops.createMetric(store, name, "NOTE")
        store.editRow(T.METRICS, metric.optString("uid")) {
            put("config", JSONObject().apply { if (dest != null) put("drawerUid", dest) }.put("untitled", true).toString())
            put("editLockMode", "ALWAYS_EDITABLE")
        }
        PanelOps.addPanelForMetric(store, metric.optString("uid"), metric.optLong("id"), drawerUid = dest)
        return store.rows(T.METRICS).first { it.optString("uid") == metric.optString("uid") }
    }

    /**
     * A NEW PAGE, JOINED TO A NOTE — the phone's NewLooseNoteUseCase.createJoined:
     * a loose note in the ORIGINAL's cabinet of the same store (so a room's
     * page stays in the room's record), its config naming the original
     * (ui-core JoinedPages). Untitled like every compose-button note.
     */
    fun createJoined(store: DesktopStore, original: JSONObject): JSONObject {
        val dest = drawerUidOf(original)
        val taken = store.rows(T.METRICS).filter { it.isLive }.map { it.optString("name").lowercase() }.toSet()
        var name = UNTITLED_NAME
        var n = 2
        while (name.lowercase() in taken) name = "$UNTITLED_NAME ·${n++}"
        val type = if (original.optString("inputType") == "TODO") "TODO" else "NOTE"
        val metric = Ops.createMetric(store, name, type)
        store.editRow(T.METRICS, metric.optString("uid")) {
            put(
                "config",
                com.eumeter.ui.note.JoinedPages.join(
                    JSONObject().apply { if (dest != null) put("drawerUid", dest) }.put("untitled", true).toString(),
                    original.optString("uid"),
                ),
            )
            put("editLockMode", "ALWAYS_EDITABLE")
        }
        PanelOps.addPanelForMetric(store, metric.optString("uid"), metric.optLong("id"), drawerUid = dest)
        return store.rows(T.METRICS).first { it.optString("uid") == metric.optString("uid") }
    }

    /** The naming rule of [finishUntitled] over every live note; never deletes. */
    fun settleNames(store: DesktopStore) {
        store.rows(T.METRICS).filter { it.isLive && isNote(it) && !it.optBoolean("isArchived") }
            .forEach { m -> runCatching { finishUntitled(store, m.optString("uid"), deleteEmpty = false) } }
    }

    /**
     * Settle an untitled note on leaving its editor: empty is deleted
     * outright (metric, versions, lone panels — tombstoned, so it travels);
     * written is named from its text — title line, else first line —
     * once, and the flag comes off.
     */
    fun finishUntitled(store: DesktopStore, metricUid: String, deleteEmpty: Boolean = true) {
        val metric = store.rows(T.METRICS).firstOrNull { it.optString("uid") == metricUid && it.isLive } ?: return
        val cfg0 = runCatching { JSONObject(metric.strOrNull("config") ?: "{}") }.getOrDefault(JSONObject())
        val untitled = cfg0.optBoolean("untitled", false)
        val autoName = cfg0.optString(AUTO_NAME_KEY, "")
        val displayName = cfg0.optString("displayName", "")
        val current = metric.optString("name")
        val latest = store.entriesOf(metricUid)
            .filter { it.isLive && !it.optBoolean("isReset") && !it.optBoolean("isSummary") }
            .maxByOrNull { it.optLong("timestamp") }
        val text = latest?.optString("valueText").orEmpty()
        val title = com.eumeter.ui.cabinet.NoteNaming.fromText(latest?.strOrNull("note"), "")
        fun dedupe(base: String): String {
            val taken = store.rows(T.METRICS).filter { it.isLive && it.optString("uid") != metricUid }
                .map { it.optString("name").lowercase() }.toSet()
            var name = base
            var n = 2
            while (name.lowercase() in taken) name = "$base ·${n++}"
            return name
        }
        fun rename(name: String) {
            store.editRow(T.METRICS, metricUid) {
                put("name", name)
                val cfg = runCatching { JSONObject(optString("config", "{}")) }.getOrDefault(JSONObject())
                cfg.remove("untitled")
                cfg.put(AUTO_NAME_KEY, name)
                if (cfg.has("displayName")) cfg.put("displayName", name)
                put("config", cfg.toString())
            }
        }
        if (!isAutoNamed(metric)) {
            // NAMED BEFORE NAMES WERE REMEMBERED (no autoName mark). The name
            // still being the text's own first line says the note named
            // itself; a title set since is its name (Jim, 2026-11-06). A
            // display name of its own says a person named it.
            val t = title ?: return
            val firstLine = com.eumeter.ui.cabinet.NoteNaming.fromText(null, text) ?: return
            if (current != firstLine || t == current) return
            if (displayName.isNotBlank() && displayName != current) return
            val deduped = dedupe(t)
            if (deduped != current) rename(deduped)
            return
        }
        // NAMED BY HAND IN THE MEANTIME (the name plate, the settings form —
        // any path that writes the name without clearing the flag): the
        // name is the person's. Until 2026-11-06 the flag alone decided,
        // and a note named by hand was renamed AGAIN from its first line on
        // the way out (Jim: "named notes explicitly then later found them
        // named just by their first line"). A display name that differs
        // from the name is a hand name too.
        val renamedByHand = (untitled && !current.startsWith(UNTITLED_NAME)) ||
            (!untitled && autoName.isNotBlank() && current != autoName) ||
            (displayName.isNotBlank() && displayName != current)
        if (renamedByHand) {
            store.editRow(T.METRICS, metricUid) {
                val cfg = runCatching { JSONObject(optString("config", "{}")) }.getOrDefault(JSONObject())
                cfg.remove("untitled"); cfg.remove(AUTO_NAME_KEY)
                put("config", cfg.toString())
            }
            return
        }
        if (!untitled) {
            // Auto-named and never renamed: a TITLE on the latest version is
            // the name now, panels included (Jim). The first line is not
            // followed again. Compared AFTER dedup — a colliding title is
            // "Title ·2" already, and rewriting it on every leave would bump
            // updatedAt for nothing and could beat a peer's real rename.
            val t = title ?: return
            val deduped = dedupe(t)
            if (deduped == current) return
            rename(deduped)
            return
        }
        if (text.isBlank() && title == null) {
            // EMPTY means no words AND no title: a note with only a title is
            // a note (2026-11-23: a titled note with no body yet was deleted).
            // Only really leaving it deletes (App.kt), never a tab switch.
            if (!deleteEmpty) return
            Ops.deleteMetricPermanently(store, metric)
            return
        }
        val base = com.eumeter.ui.cabinet.NoteNaming.fromText(latest?.strOrNull("note"), text) ?: return
        rename(dedupe(base))
    }

    data class FilingLabel(val text: String, val loose: Boolean)

    /** "Home", "Unsorted", or the drawer chain — the editor's chip. */
    fun filingLabel(store: DesktopStore, metricRow: JSONObject): FilingLabel {
        val d = drawerUidOf(metricRow) ?: return FilingLabel(if (store.roomMode) "This room's home" else "Home", loose = false)
        val drawers = drawersLive(store)
        val ch = chain(d, drawers)
        if (ch.isEmpty()) return FilingLabel("Home", loose = false)
        val cab = ch.first()
        val loose = ch.size == 1 && SyncStamp.isUnsortedUid(cab.optString("uid"), cab.strOrNull("roomUid"))
        return FilingLabel(ch.joinToString(" › ") { it.optString("name") }, loose)
    }

    /**
     * Where a note of this record can be filed: Home, Unsorted (whether it
     * exists yet or not), then every cabinet with its drawers linked
     * beneath it by parentKey (the picker folds them), the few most
     * recently used lifted to the top as copies. [current] (null = filed
     * at home) stays in its place but marked, so the tree opens on it and
     * it cannot be picked; "" marks nothing (the settings row). The phone's
     * FileNoteUseCase.destinationsForRecord, row for row.
     */
    fun fileDestinations(store: DesktopStore, current: String?): List<com.eumeter.ui.cabinet.WindowDestination> {
        val drawers = drawersLive(store)
        val roomUid = store.roomUid.takeIf { store.roomMode && it.isNotBlank() }
        val unsortedUid = SyncStamp.unsortedUidFor(roomUid)
        // Unsorted is one node whether or not its row exists yet.
        fun keyOf(uid: String) = if (uid == unsortedUid) com.eumeter.ui.cabinet.FilingKeys.UNSORTED
                                 else com.eumeter.ui.cabinet.FilingKeys.drawer(uid)
        // The notes filed in each drawer, by name — shown under an opened
        // row for reference. The phone's, row for row.
        val notesIn: Map<String, List<String>> = store.rows(T.METRICS)
            .filter { it.isLive && it.optString("inputType") in setOf("NOTE", "TODO") }
            .mapNotNull { m -> drawerUidOf(m)?.let { it to m.optString("name") } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, names) -> names.sortedBy { it.lowercase() } }
        val all = mutableListOf<com.eumeter.ui.cabinet.WindowDestination>()
        all += com.eumeter.ui.cabinet.WindowDestination(
            com.eumeter.ui.cabinet.FilingKeys.HOME, if (store.roomMode) "This room's home" else "Home",
            "the top level — its tile sits on the home screen",
            current = current == null,
        )
        all += com.eumeter.ui.cabinet.WindowDestination(
            com.eumeter.ui.cabinet.FilingKeys.UNSORTED, SyncStamp.UNSORTED_CABINET_NAME, "loose notes, to sort later",
            current = current == unsortedUid,
            contents = notesIn[unsortedUid].orEmpty(),
        )
        drawers
            .filter { it.optString("uid") != unsortedUid }
            .filter { cabinetOf(it.optString("uid"), drawers)?.strOrNull("roomUid") == roomUid }
            .filter { d ->
                !(d.isNull("parentUid") && SyncStamp.isLegacyDefaultUid(d.optString("uid"), d.strOrNull("roomUid")) &&
                    drawers.none { it.strOrNull("parentUid") == d.optString("uid") })
            }
            .sortedBy { it.optString("name").lowercase() }
            .forEach { d ->
                all += com.eumeter.ui.cabinet.WindowDestination(
                    keyOf(d.optString("uid")), d.optString("name"),
                    "cabinet",
                    parentKey = d.strOrNull("parentUid")?.let { keyOf(it) },
                    current = d.optString("uid") == current,
                    contents = notesIn[d.optString("uid")].orEmpty(),
                )
            }
        // Recents first, in recency order, as a small group above the tree;
        // their tree rows stay put so the tree has no holes.
        val recent = com.eumeter.ui.cabinet.FilingRecents.recent(Prefs.filingRecents())
        val byKey = all.associateBy { it.key }
        val lifted = recent.mapNotNull { byKey[it] }.filter { !it.current }.map { it.copy(recent = true) }
        return lifted + all
    }

    /**
     * File [metricUid] at [key]; with [newDrawerName] a new drawer of that
     * name is made inside the destination first (at Home, a new cabinet).
     * Returns the label of where it went, or null if refused.
     */
    fun fileAt(store: DesktopStore, metricUid: String, key: String, newDrawerName: String? = null): String? {
        val metric = store.rows(T.METRICS).firstOrNull { it.optString("uid") == metricUid && it.isLive } ?: return null
        var target = resolveDestination(store, key)
        if (target != null) {
            val drawers = drawersLive(store)
            val roomUid = store.roomUid.takeIf { store.roomMode && it.isNotBlank() }
            val cab = cabinetOf(target, drawers) ?: return null
            if (cab.strOrNull("roomUid") != roomUid) return null
        }
        if (!newDrawerName.isNullOrBlank()) {
            val made = createDrawer(store, newDrawerName.trim(), target)
            PanelOps.addDoorPanel(store, doorConfig(made.optString("uid"), made.optString("name")), target)
            Prefs.markDrawersSeen(Prefs.seenDrawerUids() + made.optString("uid"))
            target = made.optString("uid")
        }
        Prefs.markFiledTo(if (newDrawerName.isNullOrBlank()) key else com.eumeter.ui.cabinet.FilingKeys.drawer(target!!))
        moveNoteToDrawer(store, metricUid, target)
        return filingLabel(store, store.rows(T.METRICS).first { it.optString("uid") == metricUid }).text
    }

    private fun isSystemCabinet(d: JSONObject): Boolean =
        d.isNull("parentUid") && (
            SyncStamp.isUnsortedUid(d.optString("uid"), d.strOrNull("roomUid")) ||
                SyncStamp.isLegacyDefaultUid(d.optString("uid"), d.strOrNull("roomUid"))
        )

    /**
     * The Unsorted cabinet of this record: the live row, a tombstoned one
     * REVIVED, or a fresh one under the derived uid — never re-minted (a
     * second row under the same uid resurrected the deletion on every
     * device forever; the phone's RepairCabinets learned this first).
     */
    fun ensureUnsorted(store: DesktopStore): JSONObject {
        val roomUid = store.roomUid.takeIf { store.roomMode && it.isNotBlank() }
        val uid = SyncStamp.unsortedUidFor(roomUid)
        store.rows(T.DRAWERS).firstOrNull { it.optString("uid") == uid }?.let { row ->
            if (row.isLive) return row
            store.editRow(T.DRAWERS, uid) { put("deletedAt", JSONObject.NULL) }
            return store.rows(T.DRAWERS).first { it.optString("uid") == uid }
        }
        return store.newRow(T.DRAWERS) {
            put("uid", uid)
            put("name", SyncStamp.UNSORTED_CABINET_NAME)
            put("parentUid", JSONObject.NULL)
            put("roomUid", roomUid ?: JSONObject.NULL)
            put("createdAt", System.currentTimeMillis())
        }
    }

    /**
     * THE ONE-TIME LIFT (§16), the phone's RepairCabinetsUseCase.liftLegacyDefaults
     * on this record: every note at a legacy "Standing notes" cabinet's root
     * goes back to home (its auto-placed filing panel there removed, a home
     * panel added when nothing else shows it), and a legacy cabinet left
     * with no drawers is tombstoned along with the door that was forced
     * onto home for it. Once per record per device, behind a marker —
     * never a standing rule.
     */
    private fun liftLegacyDefaults(store: DesktopStore) {
        val key = store.roomUid.takeIf { store.roomMode && it.isNotBlank() } ?: "home"
        if (Prefs.cabinetHomeTransitionDone(key)) return
        val drawers = drawersLive(store)
        val legacy = drawers.filter { it.isNull("parentUid") && SyncStamp.isLegacyDefaultUid(it.optString("uid"), it.strOrNull("roomUid")) }
        for (cab in legacy) {
            val cabUid = cab.optString("uid")
            val lifted = store.rows(T.METRICS).filter { it.isLive && isNote(it) && drawerUidOf(it) == cabUid }
            val liftedUids = lifted.map { it.optString("uid") }.toSet()
            lifted.forEach { m ->
                store.editRow(T.METRICS, m.optString("uid")) {
                    val cfg = runCatching { JSONObject(optString("config", "{}")) }.getOrDefault(JSONObject())
                    cfg.remove("drawerUid"); cfg.remove("lastDrawerUid")
                    put("config", cfg.toString())
                }
            }
            val hasChildren = drawers.any { it.strOrNull("parentUid") == cabUid }
            val own = store.ownLayoutOrRoom()
            if (own != null) {
                val panels = PanelOps.panelsOf(own)
                val links = own.optJSONArray("panelMetrics")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
                val holdersOf = links.groupBy({ it.optLong("panelId") }, { it.optString("metricUid") })
                val gone = panels.filter { p ->
                    val held = holdersOf[p.optLong("id")].orEmpty()
                    val filingOfLifted = p.isNull("parentPanelId") && p.optString("drawerUid", "") == cabUid &&
                        held.size == 1 && held.single() in liftedUids
                    val doorOfEmpty = !hasChildren && runCatching {
                        JSONObject(p.optString("displayConfig", "{}")).optString("drawerDoorFor", "")
                    }.getOrDefault("") == cabUid
                    filingOfLifted || doorOfEmpty
                }.map { it.optLong("id") }
                gone.forEach { PanelOps.removePanel(store, it) }
                // Nothing left showing a lifted note here: it is a home note now, so home shows it.
                val after = store.ownLayoutOrRoom()
                val heldNow = after?.optJSONArray("panelMetrics")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("metricUid") } }.orEmpty().toSet()
                lifted.filter { !it.optBoolean("isArchived") && it.optString("uid") !in heldNow }.forEach { m ->
                    PanelOps.addPanelForMetric(store, m.optString("uid"), m.optLong("id"))
                }
            }
            if (!hasChildren) store.tombstone(T.DRAWERS, cabUid)
        }
        Prefs.markCabinetHomeTransitionDone(key)
    }

    /**
     * THE ONE-TIME PULL-UP, the phone's RepairCabinetsUseCase step 1b on
     * this device's layout: displacement used to count every surface's
     * panels as a cabinet's occupancy, so a bumped panel landed rows below
     * the last real one and each filing went below that. Close the empty
     * rows of every cabinet surface once — columns and order untouched.
     * Once per record per device, behind a marker; never a standing rule.
     */
    private fun closeDrawerGaps(store: DesktopStore) {
        val key = store.roomUid.takeIf { store.roomMode && it.isNotBlank() } ?: "home"
        if (Prefs.cabinetGapsClosed(key)) return
        val own = store.ownLayoutOrRoom()
        if (own != null) {
            val moves = mutableMapOf<Long, Int>()
            PanelOps.panelsOf(own)
                .filter { it.isNull("parentPanelId") && it.optString("drawerUid", "").isNotBlank() }
                .groupBy { it.optString("drawerUid") to it.optInt("gridPage", 0) }
                .values.forEach { group ->
                    moves += com.eumeter.ui.grid.GridEdit.closeEmptyRows(
                        group.map {
                            com.eumeter.ui.grid.GridEdit.Box(
                                it.optLong("id"), it.optInt("gridCol"), it.optInt("gridRow"),
                                it.optInt("gridColSpan", 1), it.optInt("gridRowSpan", 1),
                            )
                        },
                    )
                }
            if (moves.isNotEmpty()) {
                store.editOwnLayout {
                    val panels = PanelOps.panelsOf(this)
                    panels.forEach { p -> moves[p.optLong("id")]?.let { p.put("gridRow", it) } }
                    put("panels", panels.toArray())
                }
            }
        }
        Prefs.markCabinetGapsClosed(key)
    }

    /**
     * Keep the cabinet whole on THIS device (§3, §16): every note filed in
     * a drawer has its filing panel on that drawer's surface in our own
     * layout, and every drawer first seen here gets a door — scoped by a
     * seen-set, so a door the user removed stays removed, and never for
     * Unsorted (no cabinet is forced onto home). Home is the top of the
     * tree: a note with no drawer is filed at home and nothing here files
     * it anywhere. The legacy default cabinet is lifted once, first.
     */
    /** What [ensure] last ran against, per store: the three tables it
     *  reads. Identity of the store's row lists (one list per table per
     *  change) — if none moved, the pass would find nothing to repair. */
    private val ensuredAgainst: MutableMap<DesktopStore, List<List<JSONObject>>> =
        java.util.Collections.synchronizedMap(java.util.WeakHashMap())

    fun ensure(store: DesktopStore) {
        // ONCE PER CHANGE, NOT PER REVISION. This runs from the home
        // screen on every revision and walks every note, every drawer and
        // every panel of the layout; a capture that touched none of them
        // still paid for the walk. The inputs are three tables — compare
        // their list identities and skip when nothing moved. A pass that
        // does repair something changes a table, so the next revision
        // re-checks and converges as before.
        val layoutTable = if (store.roomMode && store.roomUid.isNotBlank()) "roomLayouts" else "layouts"
        val inputs = listOf(store.rows(T.METRICS), store.rows(T.DRAWERS), store.rows(layoutTable))
        val last = ensuredAgainst[store]
        if (last != null && last.indices.all { last[it] === inputs[it] }) return
        ensuredAgainst[store] = inputs
        // EVERY NOTE'S NAME SETTLED (Jim, 2026-11-09; the phone's
        // settleAllNames): a title line written since — here or on another
        // device — names the note now, whether or not it is opened again.
        // Only when the metrics table itself moved: a layout edit is not a title.
        if (last == null || last[0] !== inputs[0]) runCatching { settleNames(store) }
        runCatching { liftLegacyDefaults(store) }
        runCatching { closeDrawerGaps(store) }
        val drawers = drawersLive(store)
        val drawerUids = drawers.map { it.optString("uid") }.toSet()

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
                // UNSORTED (and a legacy default) gets no door unasked —
                // cabinets are not forced onto home (Jim): "Door to an
                // existing cabinet" in Add puts one on.
                if (isSystemCabinet(d)) return@forEach
                if (cabinetOf(uid, drawers) == null) return@forEach
                PanelOps.addDoorPanel(store, doorConfig(uid, d.optString("name")), d.strOrNull("parentUid"))
            }
            Prefs.markDrawersSeen(seen + drawers.map { it.optString("uid") })
        }

        // Filing panels for everything housed (§17: any metric type), each
        // surface's first one starting a new row so the doors above keep a
        // band of their own. This only ever ADDS inside a cabinet (§17.3).
        // A panel taken off on purpose stays off (Prefs.unpanelledUids); a
        // mark whose metric has a panel again has done its job.
        val unpanelled = Prefs.unpanelledUids()
        if (unpanelled.isNotEmpty()) Prefs.clearUnpanelled(unpanelled.filter { surfacesOf.containsKey(it) })
        val startedRow = mutableSetOf<String>()
        store.rows(T.METRICS)
            .filter { it.isLive && !it.optBoolean("isArchived") && it.optString("uid") !in unpanelled }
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

    /** `home/<cabinet>/<drawer>/…` under the record folder for [drawerUid], or null if broken (the disk mirrors home, 2026-11-20). */
    fun folderFor(store: DesktopStore, drawerUid: String): java.io.File? =
        folderUnder(store, drawerUid, com.eumeter.app.domain.sync.CabinetPaths.ROOT)

    /** The same drawer's folder at the old root, `cabinets/…` — read for files still there, never written. */
    fun legacyFolderFor(store: DesktopStore, drawerUid: String): java.io.File? =
        folderUnder(store, drawerUid, com.eumeter.app.domain.sync.CabinetPaths.LEGACY_ROOT)

    private fun folderUnder(store: DesktopStore, drawerUid: String, root: String): java.io.File? {
        val drawers = CabinetOps.drawersLive(store)
        val chain = CabinetOps.chain(drawerUid, drawers)
        if (chain.isEmpty()) return null
        var dir = java.io.File(store.folder, root)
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

    /**
     * The drawer folder's own files — never the note projections, dot-files
     * or conflict copies. From its folder under home/ and, for files filed
     * before 2026-11-20 (never moved: they are the person's), the same
     * folder at the old root; one name once, home/'s first.
     */
    fun filesIn(store: DesktopStore, drawerUid: String): List<Entry> {
        fun own(dir: java.io.File?) = (dir?.listFiles() ?: emptyArray()).toList()
            .filter { it.isFile && !it.name.startsWith(".") && !it.name.endsWith(".md", true) && !it.name.contains(".conflict-") }
        return com.eumeter.common.RecordPaths.merged(own(folderFor(store, drawerUid)), own(legacyFolderFor(store, drawerUid))) { it.name }
            .sortedBy { it.name.lowercase() }
            .map { Entry(it.name, it, it.length()) }
    }

    /**
     * Remove one of a drawer's own files the way §8 says: moved to
     * `<cabinet>/.trash/<timestamp>/`, never a bare delete — a record is
     * somebody's notes, and "delete" from a menu should be recoverable
     * from the folder. Returns false when the move could not be made.
     */
    fun trash(store: DesktopStore, drawerUid: String, file: java.io.File): Boolean {
        val drawers = CabinetOps.drawersLive(store)
        val cab = CabinetOps.chain(drawerUid, drawers).firstOrNull() ?: return false
        // the cabinet's folder under the root the file is in (home/, or the old cabinets/ for a file filed before 2026-11-20)
        val legacyRoot = java.io.File(store.folder, com.eumeter.app.domain.sync.CabinetPaths.LEGACY_ROOT)
        val root = if (file.canonicalPath.startsWith(legacyRoot.canonicalPath + java.io.File.separator)) legacyRoot
            else java.io.File(store.folder, com.eumeter.app.domain.sync.CabinetPaths.ROOT)
        val cabDir = java.io.File(root, segmentFor(cab, drawers))
        val dst = java.io.File(java.io.File(cabDir, ".trash"), System.currentTimeMillis().toString())
        return runCatching {
            dst.mkdirs()
            java.nio.file.Files.move(file.toPath(), java.io.File(dst, file.name).toPath())
            true
        }.getOrDefault(false)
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
