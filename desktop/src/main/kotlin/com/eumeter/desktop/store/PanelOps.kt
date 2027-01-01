package com.eumeter.desktop.store

import org.json.JSONArray
import com.eumeter.desktop.model.renderId
import com.eumeter.desktop.model.strOrNull
import org.json.JSONObject

/**
 * Rearranging the grid.
 *
 * Panels are not a data table — they live inside this device's own LAYOUT
 * row, which is why the desktop could always render a grid but never change
 * one. Editing that row is a local act by design: a layout is offered to
 * other devices and never imposed on them (DesktopStore.adoptLayout), so
 * resizing a panel here rearranges YOUR grid and leaves the phone's alone,
 * which is exactly what the phone does in the other direction.
 *
 * All of these go through [DesktopStore.editOwnLayout], so a room's grid is
 * edited in the room's own per-participant row rather than the main one.
 */
object PanelOps {

    private fun JSONArray.objects(): List<JSONObject> =
        (0 until length()).mapNotNull { optJSONObject(it) }

    internal fun List<JSONObject>.toArray(): JSONArray =
        JSONArray().also { arr -> forEach(arr::put) }

    /** The panel rows of a layout, or empty. */
    fun panelsOf(layout: JSONObject?): List<JSONObject> =
        layout?.optJSONArray("panels")?.objects().orEmpty()

    /** Next free numeric panel id in this layout. */
    private fun nextPanelId(layout: JSONObject): Long =
        (panelsOf(layout).maxOfOrNull { it.optLong("id") } ?: 0L) + 1L

    /**
     * The first free colSpan×rowSpan slot on one surface — reading order,
     * left to right then down. This is the phone's [SurfacePlacement.claim2x2]
     * verbatim, and it is why an imported cabinet now looks like a grid.
     *
     * It used to be "gridCol = 0, gridRow = max(row + rowSpan)": every panel
     * went to column 0 and columns 2..7 were never used at all, so an import
     * arrived as one tall left-hand column while the phone — packing the same
     * rows properly — showed a filled grid from the same data (Jim). Panel
     * geometry is stored, not computed at render, so the stack was written
     * into the record at import time.
     *
     * Two scoping rules matter as much as the search:
     *  - CHILD PANELS ARE NOT ON THE SURFACE. A child's gridRow is its slot
     *    inside its parent compound; counting it inflated the occupancy and
     *    left the blank bands that made the column look scattered.
     *  - A room's panels live in the room's OWN layout row (editOwnLayout),
     *    so the surface here is (drawerUid, gridPage) — the room dimension is
     *    already decided by which layout is being edited.
     */
    internal fun freeSlot(
        existing: List<JSONObject>,
        drawerUid: String?,
        page: Int,
        colSpan: Int = 2,
        rowSpan: Int = 2,
        /** Start below everything already placed rather than filling gaps
         *  beside it — how a new KIND of thing begins its own band. Drawers
         *  and loose notes get a row each this way, instead of the notes
         *  flowing into whatever space the last door left. */
        startNewRow: Boolean = false,
    ): Pair<Int, Int> {
        val occupied = mutableSetOf<Pair<Int, Int>>()
        existing.forEach { p ->
            if (p.opt("parentPanelId") is Number) return@forEach
            if (p.optInt("gridPage") != page) return@forEach
            if (p.optString("drawerUid", "") != (drawerUid ?: "")) return@forEach
            val c0 = p.optInt("gridCol")
            val r0 = p.optInt("gridRow")
            for (r in 0 until p.optInt("gridRowSpan", 1)) {
                for (c in 0 until p.optInt("gridColSpan", 1)) occupied += (c0 + c) to (r0 + r)
            }
        }
        val step = if (colSpan >= 2) 2 else 1
        val firstRow = if (!startNewRow) 0 else occupied.maxOfOrNull { it.second + 1 } ?: 0
        for (r in firstRow..9999) {
            for (c in 0..(com.eumeter.ui.grid.GRID_COLUMNS - colSpan) step step) {
                val fits = (0 until rowSpan).all { dr ->
                    (0 until colSpan).all { dc -> ((c + dc) to (r + dr)) !in occupied }
                }
                if (fits) return c to r
            }
        }
        return 0 to 0
    }

    // ── Geometry ────────────────────────────────────────────────────────────

    fun resize(store: DesktopStore, panelId: Long, colSpan: Int, rowSpan: Int): Boolean =
        store.editOwnLayout {
            val updated = panelsOf(this).map { p ->
                if (p.optLong("id") == panelId) {
                    JSONObject(p.toString())
                        .put("gridColSpan", colSpan.coerceIn(1, 4))
                        .put("gridRowSpan", rowSpan.coerceAtLeast(1))
                } else p
            }
            put("panels", updated.toArray())
        }

    fun move(store: DesktopStore, panelId: Long, col: Int, row: Int, page: Int? = null): Boolean =
        store.editOwnLayout {
            val updated = panelsOf(this).map { p ->
                if (p.optLong("id") == panelId) {
                    JSONObject(p.toString())
                        .put("gridCol", col.coerceAtLeast(0))
                        .put("gridRow", row.coerceAtLeast(0))
                        .apply { page?.let { put("gridPage", it) } }
                } else p
            }
            put("panels", updated.toArray())
        }

    /** Per-panel display settings (the renderer's `displayConfig` JSON). */
    fun setDisplayConfig(store: DesktopStore, panelId: Long, displayConfig: String): Boolean =
        store.editOwnLayout {
            // The dialog speaks render ids (what the grid was built with);
            // the layout row speaks whatever ids its panelMetrics pairs
            // say. Rewrite the compound rule / goal expression through
            // the reverse of the pairing HomeAdapter reads with, so the
            // phone — which resolves those same pairs — reads it back.
            val renderIdOfUid = store.rows(com.eumeter.desktop.model.T.METRICS)
                .associate { it.optString("uid") to it.renderId }
            val toLayoutId = HashMap<Long, Long>()
            optJSONArray("panelMetrics")?.objects().orEmpty().forEach { pm ->
                if (pm.isNull("metricId")) return@forEach
                val render = renderIdOfUid[pm.optString("metricUid")] ?: return@forEach
                if (render != 0L) toLayoutId.putIfAbsent(render, pm.optLong("metricId"))
            }
            val portable = com.eumeter.ui.model.DisplayConfigIds.remap(displayConfig, toLayoutId)
            val updated = panelsOf(this).map { p ->
                if (p.optLong("id") == panelId) {
                    JSONObject(p.toString()).put("displayConfig", portable)
                } else p
            }
            put("panels", updated.toArray())
        }

    // ── Which metrics a panel shows ─────────────────────────────────────────

    /**
     * Set a panel's metrics, in order.
     *
     * `panelMetrics` links by metric UID as well as id, because the layout
     * travels between devices where a numeric metric id means nothing. Writing
     * only the id is how a panel ends up showing a different metric after a
     * sync, so both are always written.
     */
    fun setMetrics(
        store: DesktopStore,
        panelId: Long,
        metricUidsInOrder: List<String>,
        idOfUid: Map<String, Long>,
    ): Boolean = store.editOwnLayout {
        val others = (optJSONArray("panelMetrics")?.objects().orEmpty())
            .filter { it.optLong("panelId") != panelId }
        val mine = metricUidsInOrder.mapIndexed { index, uid ->
            JSONObject()
                .put("panelId", panelId)
                .put("metricUid", uid)
                .put("position", index)
                .apply { idOfUid[uid]?.let { put("metricId", it) } }
        }
        put("panelMetrics", (others + mine).toArray())
    }

    // ── Adding and removing ─────────────────────────────────────────────────

    /**
     * Put a metric on the grid as its own panel.
     *
     * A metric with no panel is invisible — it exists in the record and
     * appears nowhere — so creating a metric on this device has to be able to
     * place it, or the desktop could define metrics it could never see.
     */
    fun addPanelForMetric(
        store: DesktopStore,
        metricUid: String,
        metricId: Long?,
        colSpan: Int = 2,
        rowSpan: Int = 2,
        page: Int = 0,
        /** Panel display config — "{}" for an ordinary panel; a room's
         *  super-room WINDOW passes {"superRoom":true}, which is what gives
         *  it the hard-cut corners and keeps its metric general. */
        displayConfig: String = "{}",
        /** The drawer surface to land on (FILING_CABINET_SPEC.md §3); null = this record's home. */
        drawerUid: String? = null,
        /** Begin a fresh row rather than filling a gap — see [freeSlot]. */
        startNewRow: Boolean = false,
    ): Boolean = store.editOwnLayout {
        val id = nextPanelId(this)
        val existing = panelsOf(this)
        // The first free slot on this surface, reading order — see [freeSlot].
        val (col, row) = freeSlot(existing, drawerUid, page, colSpan, rowSpan, startNewRow)
        val panel = JSONObject()
            .put("id", id)
            .put("gridCol", col)
            .put("gridRow", row)
            .put("gridColSpan", colSpan)
            .put("gridRowSpan", rowSpan)
            .put("gridPage", page)
            .put("displayConfig", displayConfig)
            .put("sortOrder", existing.size)
            .apply { drawerUid?.let { put("drawerUid", it) } }
        put("panels", (existing + panel).toArray())

        val links = optJSONArray("panelMetrics")?.objects().orEmpty()
        val link = JSONObject()
            .put("panelId", id)
            .put("metricUid", metricUid)
            .put("position", 0)
            .apply { metricId?.let { put("metricId", it) } }
        put("panelMetrics", (links + link).toArray())
    }

    /**
     * Take a panel off the grid.
     *
     * The METRIC is untouched: removing a panel is a display decision, and
     * deleting years of history because someone tidied their home screen would
     * be the worst possible reading of that gesture. Child panels go with
     * their parent, since a child with no parent has nowhere to be drawn.
     */
    /**
     * The metrics that would live NOWHERE on this device's grid once
     * [panelId] (and its nested compounds) is removed — their uids. The
     * phone asks before such a removal and archives them with it
     * (HomeViewModel.ArchiveAsk); the desktop does the same, so a note's
     * last panel never goes with the casual X (Jim, 2026-10-26).
     */
    fun orphansIfRemoved(store: DesktopStore, panelId: Long): List<String> {
        val layout = store.ownLayoutOrRoom() ?: return emptyList()
        val all = panelsOf(layout)
        val doomed = mutableSetOf(panelId)
        var changed = true
        while (changed) {
            changed = false
            all.forEach { p ->
                val parent = p.opt("parentPanelId")
                if (parent is Number && parent.toLong() in doomed && doomed.add(p.optLong("id"))) changed = true
            }
        }
        val links = layout.optJSONArray("panelMetrics")?.objects().orEmpty()
        return links.groupBy { it.optString("metricUid") }
            .filter { (uid, held) -> uid.isNotBlank() && held.all { it.optLong("panelId") in doomed } }
            .keys.toList()
    }

    /**
     * Remove a panel. [deleteEmptyCabinet] is the person's answer to the
     * last-door ask (CabinetOps.emptyCabinetBehind): true deletes the empty
     * cabinet with its door; false — the default, and the silent paths —
     * leaves the cabinet in the record, out of view. Never decided here.
     */
    fun removePanel(store: DesktopStore, panelId: Long, deleteEmptyCabinet: Boolean = false): Boolean {
        val doorUid = panelsOf(store.ownLayoutOrRoom()).firstOrNull { it.optLong("id") == panelId }?.let { p ->
            runCatching { JSONObject(p.optString("displayConfig", "{}")).optString("drawerDoorFor", "") }.getOrDefault("")
        }?.takeIf { it.isNotBlank() }
        val ok = removePanelRows(store, panelId)
        if (deleteEmptyCabinet && doorUid != null) CabinetOps.dropTrace(store, doorUid)
        return ok
    }

    private fun removePanelRows(store: DesktopStore, panelId: Long): Boolean = store.editOwnLayout {
        val all = panelsOf(this)
        val doomed = mutableSetOf(panelId)
        // Compound panels nest, so collect descendants before removing.
        var changed = true
        while (changed) {
            changed = false
            all.forEach { p ->
                val parent = p.opt("parentPanelId")
                if (parent is Number && parent.toLong() in doomed && doomed.add(p.optLong("id"))) {
                    changed = true
                }
            }
        }
        // NESTED DOORS ARE SACRED — they must never vanish as a side effect.
        // Any door in the doomed subtree, other than the panel explicitly
        // removed, detaches back onto the grid instead of dying with it.
        val links = optJSONArray("panelMetrics")?.objects().orEmpty()
        val root = all.firstOrNull { it.optLong("id") == panelId }
        val rootPage = root?.optInt("gridPage", 0) ?: 0
        val rootDrawer = root?.optString("drawerUid", "") ?: ""
        val savedDoors = all.filter { p ->
            val id = p.optLong("id")
            id in doomed && id != panelId &&
                isDoorRow(p, links.any { it.optLong("panelId") == id })
        }
        savedDoors.forEach { doomed.remove(it.optLong("id")) }
        val occupied = mutableSetOf<Pair<Int, Int>>()
        all.forEach { p ->
            if (p.optLong("id") in doomed) return@forEach
            if (p.opt("parentPanelId") is Number) return@forEach
            if (p.optInt("gridPage", 0) != rootPage) return@forEach
            if (p.optString("drawerUid", "") != rootDrawer) return@forEach
            for (r in 0 until p.optInt("gridRowSpan", 1))
                for (c in 0 until p.optInt("gridColSpan", 1))
                    occupied.add((p.optInt("gridCol") + c) to (p.optInt("gridRow") + r))
        }
        val rehomed = savedDoors.associate { p ->
            val cs = p.optInt("gridColSpan", 1)
            val rs = p.optInt("gridRowSpan", 1)
            val (fc, fr) = com.eumeter.ui.grid.GridEdit.nearestFreeCell(
                cs, rs, root?.optInt("gridCol") ?: 0, root?.optInt("gridRow") ?: 0, occupied,
            )
            for (r in 0 until rs) for (c in 0 until cs) occupied.add((fc + c) to (fr + r))
            p.optLong("id") to JSONObject(p.toString()).apply {
                remove("parentPanelId")
                remove("positionInParent")
                put("gridCol", fc)
                put("gridRow", fr)
                put("gridPage", rootPage)
                if (rootDrawer.isNotBlank()) put("drawerUid", rootDrawer) else remove("drawerUid")
            }
        }
        put(
            "panels",
            all.mapNotNull { p ->
                val id = p.optLong("id")
                when {
                    id in doomed -> null
                    id in rehomed -> rehomed[id]
                    else -> p
                }
            }.toArray(),
        )
        put(
            "panelMetrics",
            links.filter { it.optLong("panelId") !in doomed }.toArray(),
        )
    }

    /** A metric-less DOOR panel for a drawer or cabinet, on [surfaceDrawerUid]'s surface. */
    /**
     * A door to a room just made — the one place the door's shape lives.
     * `doorRoomUid` is a PANEL-LEVEL field (the portable form the export
     * writes and HomeAdapter.remapDoor reads back into roomDoorFor); the
     * display config carries only the name.
     */
    fun addDoorForRoom(store: DesktopStore, roomUid: String, name: String, surfaceDrawerUid: String?): Boolean =
        addDoorPanel(
            store,
            JSONObject().put("panelName", name).toString(),
            surfaceDrawerUid,
            doorRoomUid = roomUid,
        )

    fun addDoorPanel(
        store: DesktopStore,
        displayConfig: String,
        surfaceDrawerUid: String?,
        doorRoomUid: String? = null,
    ): Boolean =
        store.editOwnLayout {
            val id = nextPanelId(this)
            val existing = panelsOf(this)
            val (col, row) = freeSlot(existing, surfaceDrawerUid, page = 0)
            val panel = JSONObject()
                .put("id", id)
                .put("gridCol", col)
                .put("gridRow", row)
                .put("gridColSpan", 2)
                .put("gridRowSpan", 2)
                .put("gridPage", 0)
                .put("displayConfig", displayConfig)
                .put("sortOrder", existing.size)
                .apply {
                    surfaceDrawerUid?.let { put("drawerUid", it) }
                    doorRoomUid?.let { put("doorRoomUid", it) }
                }
            put("panels", (existing + panel).toArray())
        }

    /** Is this panel row a door (nothing but a room's or a drawer's door)? */
    private fun isDoorRow(p: JSONObject, hasMetrics: Boolean): Boolean =
        !hasMetrics && (
            runCatching { JSONObject(p.optString("displayConfig")) }
                .getOrDefault(JSONObject()).let {
                    it.optLong("roomDoorFor", -1L) > 0 || it.optString("drawerDoorFor", "").isNotBlank()
                } ||
                !p.optString("doorRoomUid").isNullOrBlank()
            )

    /** The TOP-LEVEL panels of ONE SURFACE AND PAGE — the one [likeId] is
     *  on — as GridEdit boxes, for the shared placement rules. Children
     *  live inside their parent, not on the grid; a compound holding a
     *  nested door child carries doorInside so its centre drop offers the
     *  room.
     *
     *  Same drawer, same page, nothing else: the layout holds every
     *  surface's panels (home's, each cabinet's, each page's) in one
     *  array, and counting them all as occupancy sent a panel bumped
     *  inside a cabinet to rows below everything on home (Jim). */
    fun boxesOf(store: DesktopStore, likeId: Long): List<com.eumeter.ui.grid.GridEdit.Box> {
        val layout = store.ownLayoutOrRoom()
        val all = panelsOf(layout)
        val like = all.firstOrNull { it.optLong("id") == likeId } ?: return emptyList()
        val drawerUid = like.optString("drawerUid", "")
        val page = like.optInt("gridPage", 0)
        val links = layout?.optJSONArray("panelMetrics")?.objects().orEmpty()
        fun hasMetrics(id: Long) = links.any { it.optLong("panelId") == id }
        fun holdsDoor(id: Long): Boolean = all.any { c ->
            (c.opt("parentPanelId") as? Number)?.toLong() == id &&
                (isDoorRow(c, hasMetrics(c.optLong("id"))) || holdsDoor(c.optLong("id")))
        }
        return all.filter {
            it.opt("parentPanelId") !is Number &&
                it.optString("drawerUid", "") == drawerUid &&
                it.optInt("gridPage", 0) == page
        }.map { p ->
            val id = p.optLong("id")
            val cfg = runCatching { JSONObject(p.optString("displayConfig")) }
                .getOrDefault(JSONObject())
            val hm = hasMetrics(id)
            com.eumeter.ui.grid.GridEdit.Box(
                id = id,
                col = p.optInt("gridCol"),
                row = p.optInt("gridRow"),
                colSpan = p.optInt("gridColSpan", 1),
                rowSpan = p.optInt("gridRowSpan", 1),
                isSpacer = !hm && cfg.optBoolean("spacer", false),
                isDoor = isDoorRow(p, hm),
                doorInside = holdsDoor(id),
            )
        }
    }

    /** Where [displacedId] lands when [movingId] is dropped at (newCol,
     *  newRow) — null when the drop is refused. ONE answer, asked twice:
     *  edit mode's live bump preview asks it while the drag is still in
     *  hand, [moveWithDisplacement] obeys it on release, so what is shown
     *  sliding aside is what the drop does. */
    fun displacementLanding(
        store: DesktopStore,
        movingId: Long, newCol: Int, newRow: Int,
        displacedId: Long,
    ): Pair<Int, Int>? {
        val boxes = boxesOf(store, movingId)
        val moving = boxes.firstOrNull { it.id == movingId } ?: return null
        return com.eumeter.ui.grid.GridEdit.displacementFor(
            movingId, newCol, newRow, moving.colSpan, moving.rowSpan, displacedId, boxes,
        )
    }

    /** Where EVERY panel a drop covers lands (GridEdit.displacementsFor) —
     *  asked by the live bump preview and obeyed by [moveWithDisplacement]. */
    fun displacementLandings(
        store: DesktopStore,
        movingId: Long, newCol: Int, newRow: Int,
    ): List<Triple<Long, Int, Int>> {
        val boxes = boxesOf(store, movingId)
        val moving = boxes.firstOrNull { it.id == movingId } ?: return emptyList()
        return com.eumeter.ui.grid.GridEdit.displacementsFor(
            movingId, newCol, newRow, moving.colSpan, moving.rowSpan, boxes,
        )
    }

    /** Move with the phone's displacement rule: every bumped panel lands on
     *  the free cell nearest it (GridEdit — shared, so both devices agree). */
    fun moveWithDisplacement(
        store: DesktopStore,
        movingId: Long, newCol: Int, newRow: Int,
    ): Boolean {
        val landing = displacementLandings(store, movingId, newCol, newRow)
            .associate { (id, c, r) -> id to (c to r) }
        return store.editOwnLayout {
            val all = panelsOf(this)
            put(
                "panels",
                all.map { p ->
                    val id = p.optLong("id")
                    when {
                        id == movingId -> JSONObject(p.toString())
                            .put("gridCol", newCol).put("gridRow", newRow)
                        id in landing -> JSONObject(p.toString())
                            .put("gridCol", landing.getValue(id).first)
                            .put("gridRow", landing.getValue(id).second)
                        else -> p
                    }
                }.toArray(),
            )
        }
    }

    /** Resize with the phone's push rule — overlapped panels move to the
     *  nearest free cells (GridEdit). */
    fun resizeWithPush(
        store: DesktopStore,
        panelId: Long, finCs: Int, finRs: Int,
    ): Boolean {
        val boxes = boxesOf(store, panelId)
        val me = boxes.firstOrNull { it.id == panelId } ?: return false
        val pushes = com.eumeter.ui.grid.GridEdit.resizePushesFor(
            panelId, me.col, me.row, finCs, finRs, boxes,
        )
        val landing = pushes.associate { (id, c, r) -> id to (c to r) }
        return store.editOwnLayout {
            val all = panelsOf(this)
            put(
                "panels",
                all.map { p ->
                    val id = p.optLong("id")
                    when {
                        id == panelId -> JSONObject(p.toString())
                            .put("gridColSpan", finCs).put("gridRowSpan", finRs)
                        id in landing -> JSONObject(p.toString())
                            .put("gridCol", landing.getValue(id).first)
                            .put("gridRow", landing.getValue(id).second)
                        else -> p
                    }
                }.toArray(),
            )
        }
    }

    /**
     * The phone's newDrawerWith: a new drawer panel where the FIRST of [ids]
     * stands (its cell, size, page and surface), and each of [ids] merged
     * into it — a door nests, a plain note flat-merges, a compound nests.
     * Returns the drawer panel's id, or null when nothing could be made.
     */
    fun newDrawerWith(store: DesktopStore, ids: List<Long>): Long? {
        var drawerId: Long? = null
        store.editOwnLayout {
            val all = panelsOf(this)
            val first = ids.firstNotNullOfOrNull { id -> all.firstOrNull { it.optLong("id") == id } } ?: return@editOwnLayout
            val id = nextPanelId(this)
            val drawer = JSONObject()
                .put("id", id)
                .put("gridCol", first.optInt("gridCol"))
                .put("gridRow", first.optInt("gridRow"))
                .put("gridColSpan", first.optInt("gridColSpan", 2))
                .put("gridRowSpan", first.optInt("gridRowSpan", 2))
                .put("gridPage", first.optInt("gridPage", 0))
                .put("displayConfig", com.eumeter.ui.model.DrawerPanel.config("Drawer"))
                .put("sortOrder", all.size)
                .apply {
                    first.strOrNull("drawerUid")?.let { put("drawerUid", it) }
                    first.strOrNull("doorRoomUid")?.let { put("doorRoomUid", it) }
                }
            put("panels", (all + drawer).toArray())
            drawerId = id
        }
        val d = drawerId ?: return null
        ids.forEach { mergePanelInto(store, it, d) }
        return d
    }

    /** The phone's centre-drop merge: the moving panel's metrics join the
     *  target and the moving panel goes — a compound is born. */
    fun mergePanelInto(store: DesktopStore, movingId: Long, targetId: Long): Boolean {
        if (movingId == targetId) return false
        var ok = false
        store.editOwnLayout {
            val all = panelsOf(this)
            val moving = all.firstOrNull { it.optLong("id") == movingId }
                ?: return@editOwnLayout
            // Never into itself or anything it holds (the phone's rule).
            val parentOf = all.associate { it.optLong("id") to (it.opt("parentPanelId") as? Number)?.toLong() }
            var up: Long? = targetId; var hops = 0
            while (up != null && hops++ < 64) { if (up == movingId) return@editOwnLayout; up = parentOf[up] }
            val links = optJSONArray("panelMetrics")?.objects().orEmpty()
            val movingLinks = links.filter { it.optLong("panelId") == movingId }
            // The phone's rule: a compound mover NESTS inside the target,
            // keeping its identity as a child panel — and so does a DOOR,
            // which the flat path would silently delete (no metrics to
            // carry over). Only a plain single-metric panel flat-merges.
            val movingIsDoor = isDoorRow(moving, movingLinks.isNotEmpty())
            val movingIsCompound = movingLinks.size > 1 || movingIsDoor ||
                com.eumeter.ui.model.DrawerPanel.isDrawer(moving.optString("displayConfig")) ||
                all.any { (it.opt("parentPanelId") as? Number)?.toLong() == movingId }
            // THE TARGET BECOMES A DRAWER, SAID SO (Jim, 2026-11-09; the
            // phone's mergeNow): a plain panel that takes something in wears
            // the drawer flag from now on, so it draws as one however its
            // contents come and go.
            val target = all.firstOrNull { it.optLong("id") == targetId }
            val targetPlain = target != null &&
                links.count { it.optLong("panelId") == targetId } <= 1 &&
                all.none { (it.opt("parentPanelId") as? Number)?.toLong() == targetId } &&
                !com.eumeter.ui.model.DrawerPanel.isDrawer(target.optString("displayConfig"))
            if (targetPlain) {
                val cfg = runCatching { JSONObject(target!!.optString("displayConfig", "{}").ifBlank { "{}" }) }.getOrDefault(JSONObject())
                cfg.put(com.eumeter.ui.model.DrawerPanel.KEY, true)
                if (!cfg.has("showFrontPage")) cfg.put("showFrontPage", true)
                target.put("displayConfig", cfg.toString())
            }
            if (movingIsCompound) {
                val position = links.count { it.optLong("panelId") == targetId } +
                    all.count { (it.opt("parentPanelId") as? Number)?.toLong() == targetId }
                put(
                    "panels",
                    all.map { p ->
                        if (p.optLong("id") == movingId) {
                            JSONObject(p.toString())
                                .put("parentPanelId", targetId)
                                .put("positionInParent", position)
                        } else p
                    }.toArray(),
                )
                ok = true
                return@editOwnLayout
            }
            if (movingLinks.isEmpty()) return@editOwnLayout
            val targetLinks = links.filter { it.optLong("panelId") == targetId }
            val others = links.filter {
                it.optLong("panelId") != movingId && it.optLong("panelId") != targetId
            }
            val combined = (targetLinks + movingLinks).mapIndexed { i, l ->
                JSONObject(l.toString()).put("panelId", targetId).put("position", i)
            }
            put("panelMetrics", (others + combined).toArray())
            put(
                "panels",
                panelsOf(this).filter { it.optLong("id") != movingId }.toArray(),
            )
            ok = true
        }
        return ok
    }

    /** The phone's duplicatePanel: the same metrics, another spot — a new
     *  panel with the same size, display config and metric links, dropped
     *  below everything on the source's page and surface. */
    fun duplicatePanel(store: DesktopStore, panelId: Long): Boolean = store.editOwnLayout {
        val all = panelsOf(this)
        val src = all.firstOrNull { it.optLong("id") == panelId } ?: return@editOwnLayout
        val id = nextPanelId(this)
        val page = src.optInt("gridPage", 0)
        val drawerUid = src.optString("drawerUid", "")
        val (col, row) = freeSlot(
            all, drawerUid.takeIf { it.isNotEmpty() }, page,
            src.optInt("gridColSpan", 2), src.optInt("gridRowSpan", 2),
        )
        val copy = JSONObject(src.toString()).apply {
            put("id", id)
            put("gridCol", col)
            put("gridRow", row)
            put("sortOrder", all.size)
            remove("parentPanelId")
            remove("positionInParent")
        }
        put("panels", (all + copy).toArray())
        val links = optJSONArray("panelMetrics")?.objects().orEmpty()
        val mine = links.filter { it.optLong("panelId") == panelId }
            .map { JSONObject(it.toString()).put("panelId", id) }
        put("panelMetrics", (links + mine).toArray())
    }

    /**
     * THE PANEL WITH EVERYTHING INSIDE IT (Jim, 2026-11-09), as a snapshot
     * [restoreSubtree] can put back: the panel row, every nested panel in
     * order (doors left out — they detach and survive a removal), and their
     * metric links. Taken BEFORE a removal; null if the panel is not here.
     */
    fun subtreeSnapshot(store: DesktopStore, panelId: Long): JSONObject? {
        val layout = store.ownLayoutOrRoom() ?: return null
        val all = panelsOf(layout)
        val links = layout.optJSONArray("panelMetrics")?.objects().orEmpty()
        val root = all.firstOrNull { it.optLong("id") == panelId } ?: return null
        val keep = mutableListOf(root)
        fun collect(parentId: Long) {
            all.filter { (it.opt("parentPanelId") as? Number)?.toLong() == parentId }
                .sortedBy { it.optInt("positionInParent", 0) }
                .forEach { c ->
                    val id = c.optLong("id")
                    if (isDoorRow(c, links.any { it.optLong("panelId") == id })) return@forEach
                    keep += c
                    collect(id)
                }
        }
        collect(panelId)
        val ids = keep.map { it.optLong("id") }.toSet()
        return JSONObject()
            .put("panels", keep.map { JSONObject(it.toString()) }.toArray())
            .put("links", links.filter { it.optLong("panelId") in ids }.map { JSONObject(it.toString()) }.toArray())
    }

    /**
     * Puts a [subtreeSnapshot] back: fresh ids, the same shape and order,
     * where it stood if those cells are still free, else the first free slot
     * on its surface. Links to metrics that no longer exist are dropped.
     */
    fun restoreSubtree(store: DesktopStore, snap: JSONObject): Boolean {
        val liveMetricUids = store.rows(com.eumeter.desktop.model.T.METRICS).map { it.optString("uid") }.toSet()
        return store.editOwnLayout {
            val all = panelsOf(this)
            val panels = snap.optJSONArray("panels")?.objects().orEmpty()
            val links = snap.optJSONArray("links")?.objects().orEmpty()
            if (panels.isEmpty()) return@editOwnLayout
            var next = nextPanelId(this)
            val idMap = panels.associate { it.optLong("id") to next++ }
            val root = panels.first()
            val page = root.optInt("gridPage", 0)
            val drawerUid = root.optString("drawerUid", "")
            val cs = root.optInt("gridColSpan", 1)
            val rs = root.optInt("gridRowSpan", 1)
            val occupied = mutableSetOf<Pair<Int, Int>>()
            all.forEach { p ->
                if (p.opt("parentPanelId") is Number) return@forEach
                if (p.optInt("gridPage", 0) != page || p.optString("drawerUid", "") != drawerUid) return@forEach
                for (r in 0 until p.optInt("gridRowSpan", 1)) for (c in 0 until p.optInt("gridColSpan", 1))
                    occupied += (p.optInt("gridCol") + c) to (p.optInt("gridRow") + r)
            }
            val wanted = (0 until rs).flatMap { r -> (0 until cs).map { c -> (root.optInt("gridCol") + c) to (root.optInt("gridRow") + r) } }
            val (col, row) = if (wanted.none { it in occupied }) root.optInt("gridCol") to root.optInt("gridRow")
            else freeSlot(all, drawerUid.takeIf { it.isNotEmpty() }, page, cs, rs)
            val copies = panels.mapIndexed { i, p ->
                JSONObject(p.toString()).apply {
                    put("id", idMap.getValue(p.optLong("id")))
                    val parent = (p.opt("parentPanelId") as? Number)?.toLong()?.let { idMap[it] }
                    if (parent != null && i > 0) put("parentPanelId", parent) else { remove("parentPanelId"); remove("positionInParent") }
                    if (i == 0) { put("gridCol", col); put("gridRow", row) }
                    put("sortOrder", all.size + i)
                }
            }
            val oldLinks = optJSONArray("panelMetrics")?.objects().orEmpty()
            val restored = links.filter { it.optString("metricUid") in liveMetricUids }
                .mapNotNull { l -> idMap[l.optLong("panelId")]?.let { JSONObject(l.toString()).put("panelId", it) } }
            // THE REPAIR'S SLABS GO (Jim, 2026-11-09): while the drawer was
            // missing, the phone's repair gave its panel-less things their
            // own panels, and this layout may have followed that. A loose
            // top-level panel on this surface holding exactly one restored
            // metric and nothing else is that duplicate.
            val restoredUids = restored.map { it.optString("metricUid") }.toSet()
            val linksByPanel = oldLinks.groupBy { it.optLong("panelId") }
            val slabs = all.filter { p ->
                val id = p.optLong("id")
                val mine = linksByPanel[id].orEmpty()
                p.opt("parentPanelId") !is Number && p.optString("drawerUid", "") == drawerUid &&
                    mine.size == 1 && mine[0].optString("metricUid") in restoredUids &&
                    all.none { (it.opt("parentPanelId") as? Number)?.toLong() == id } &&
                    !com.eumeter.ui.model.DrawerPanel.isDrawer(p.optString("displayConfig"))
            }.map { it.optLong("id") }.toSet()
            put("panels", (all.filter { it.optLong("id") !in slabs } + copies).toArray())
            put("panelMetrics", (oldLinks.filter { it.optLong("panelId") !in slabs } + restored).toArray())
        }
    }

    /**
     * "KEEP CONTENTS" (the phone's answerDrawerRemoveAsk): the drawer goes,
     * and what it held comes out onto its surface where it stood — each
     * metric as a 1×1 panel, each nested panel detached — in the drawer's
     * own order, packed from the drawer's cells outward.
     */
    fun spillContents(store: DesktopStore, panelId: Long): Boolean = store.editOwnLayout {
        val all = panelsOf(this)
        val src = all.firstOrNull { it.optLong("id") == panelId } ?: return@editOwnLayout
        val links = optJSONArray("panelMetrics")?.objects().orEmpty()
        val mine = links.filter { it.optLong("panelId") == panelId }
        val kids = all.filter { (it.opt("parentPanelId") as? Number)?.toLong() == panelId }
        val page = src.optInt("gridPage", 0)
        val drawerUid = src.optString("drawerUid", "")
        val occupied = mutableSetOf<Pair<Int, Int>>()
        all.forEach { p ->
            if (p.optLong("id") == panelId || p.opt("parentPanelId") is Number) return@forEach
            if (p.optInt("gridPage", 0) != page || p.optString("drawerUid", "") != drawerUid) return@forEach
            for (r in 0 until p.optInt("gridRowSpan", 1)) for (c in 0 until p.optInt("gridColSpan", 1))
                occupied += (p.optInt("gridCol") + c) to (p.optInt("gridRow") + r)
        }
        fun take(cs: Int, rs: Int): Pair<Int, Int> {
            val cell = com.eumeter.ui.grid.GridEdit.nearestFreeCell(cs, rs, src.optInt("gridCol"), src.optInt("gridRow"), occupied)
            for (r in 0 until rs) for (c in 0 until cs) occupied += (cell.first + c) to (cell.second + r)
            return cell
        }
        var next = nextPanelId(this)
        val kidIds = kids.map { it.optLong("id") }.toSet()
        val keptPanels = all.filter { it.optLong("id") != panelId && it.optLong("id") !in kidIds }.toMutableList()
        val keptLinks = links.filter { it.optLong("panelId") != panelId }.toMutableList()
        val order = mine.map { it.optInt("position", 0) to (it as Any) } + kids.map { it.optInt("positionInParent", 0) to (it as Any) }
        for ((_, thing) in order.sortedBy { it.first }) {
            val row = thing as JSONObject
            if (row.has("metricUid")) {
                val (c, r) = take(1, 1)
                val id = next++
                keptPanels += JSONObject().put("id", id).put("gridCol", c).put("gridRow", r)
                    .put("gridColSpan", 1).put("gridRowSpan", 1).put("gridPage", page)
                    .put("displayConfig", "{}").put("sortOrder", keptPanels.size)
                    .apply { if (drawerUid.isNotEmpty()) put("drawerUid", drawerUid) }
                keptLinks += JSONObject(row.toString()).put("panelId", id).put("position", 0)
            } else {
                val cs = row.optInt("gridColSpan", 1).coerceIn(1, 2)
                val rs = row.optInt("gridRowSpan", 1).coerceIn(1, 2)
                val (c, r) = take(cs, rs)
                keptPanels += JSONObject(row.toString()).apply {
                    remove("parentPanelId"); remove("positionInParent")
                    put("gridCol", c); put("gridRow", r); put("gridColSpan", cs); put("gridRowSpan", rs); put("gridPage", page)
                    if (drawerUid.isNotEmpty()) put("drawerUid", drawerUid) else remove("drawerUid")
                    put("sortOrder", keptPanels.size)
                }
            }
        }
        put("panels", keptPanels.toArray())
        put("panelMetrics", keptLinks.toArray())
    }

    // ── The layout undo (the phone's HomeViewModel.LayoutUndo) ───────────────

    /** Where one top-level panel stands: its cell, size and page. */
    data class Spot(val id: Long, val col: Int, val row: Int, val colSpan: Int, val rowSpan: Int, val page: Int)

    /**
     * WHERE EVERY PANEL OF ONE SURFACE STANDS — the surface (home's, a
     * cabinet's) that [likeId] is on, every page of it: what a layout change
     * there can disturb (a move bumps neighbours, a carry changes a page).
     * The phone's snapshotPagesOf, kept for [restoreSpots].
     */
    fun spotsOf(store: DesktopStore, likeId: Long): List<Spot> {
        val all = panelsOf(store.ownLayoutOrRoom())
        val like = all.firstOrNull { it.optLong("id") == likeId } ?: return emptyList()
        val drawerUid = like.optString("drawerUid", "")
        return all.filter { it.opt("parentPanelId") !is Number && it.optString("drawerUid", "") == drawerUid }.map { p ->
            Spot(p.optLong("id"), p.optInt("gridCol"), p.optInt("gridRow"), p.optInt("gridColSpan", 1), p.optInt("gridRowSpan", 1), p.optInt("gridPage", 0))
        }
    }

    /** The phone's undoLayout: every panel of [spots] back where it stood (one that is gone stays gone). */
    fun restoreSpots(store: DesktopStore, spots: List<Spot>): Boolean {
        val by = spots.associateBy { it.id }
        return store.editOwnLayout {
            put("panels", panelsOf(this).map { p ->
                val s = by[p.optLong("id")]
                if (s == null || (p.optInt("gridCol") == s.col && p.optInt("gridRow") == s.row && p.optInt("gridColSpan", 1) == s.colSpan &&
                        p.optInt("gridRowSpan", 1) == s.rowSpan && p.optInt("gridPage", 0) == s.page)) p
                else JSONObject(p.toString()).put("gridCol", s.col).put("gridRow", s.row)
                    .put("gridColSpan", s.colSpan).put("gridRowSpan", s.rowSpan).put("gridPage", s.page)
            }.toArray())
        }
    }

    /**
     * A LAYOUT CHANGE THAT CAN BE TAKEN BACK: [change] made, and — when it
     * moved anything — [offer] handed the words for its undo and the undo
     * itself (the surface as it stood). The desktop's moves, resizes, pick
     * bar sizes and page carries go through here, as the phone's do through
     * offerLayoutUndo; the chip is ui-core's (GridUndoState, UndoChip).
     */
    fun undoable(store: DesktopStore, likeId: Long, label: String, offer: (String, () -> Unit) -> Unit, change: () -> Unit) {
        val before = spotsOf(store, likeId)
        change()
        if (before.isNotEmpty() && spotsOf(store, likeId) != before) offer(label) { restoreSpots(store, before) }
    }

    // ── The anchored undos (the phone's merge / drawer-drop undos) ────────────

    /** The rows of some panels as they stood — their panel rows and their metric links — for [restoreRows]. */
    class RowsSnap(val ids: Set<Long>, val panels: List<JSONObject>, val links: List<JSONObject>)

    /** [ids]' panel rows and links, copied, before a merge or a drawer is made of them. */
    fun rowsSnapshot(store: DesktopStore, ids: Collection<Long>): RowsSnap {
        val layout = store.ownLayoutOrRoom()
        val set = ids.toSet()
        return RowsSnap(
            set,
            panelsOf(layout).filter { it.optLong("id") in set }.map { JSONObject(it.toString()) },
            layout?.optJSONArray("panelMetrics")?.objects().orEmpty().filter { it.optLong("panelId") in set }.map { JSONObject(it.toString()) },
        )
    }

    /**
     * THE PHONE'S undoLastMerge / undoDrawerDrop: every panel of [snap] back
     * as it was — its row (re-inserted if a flat merge took it away, its
     * parent as it was if it nested) and exactly its links — and the panels
     * of [drop] (a drawer the act made) gone. Anything else nested in a
     * dropped panel comes out onto the grid rather than vanishing.
     */
    fun restoreRows(store: DesktopStore, snap: RowsSnap, drop: Set<Long> = emptySet()): Boolean = store.editOwnLayout {
        val byId = snap.panels.associateBy { it.optLong("id") }
        val kept = panelsOf(this).filter { it.optLong("id") !in drop }.map { p ->
            val id = p.optLong("id")
            byId[id]?.let { JSONObject(it.toString()) }
                ?: if ((p.opt("parentPanelId") as? Number)?.toLong() in drop) JSONObject(p.toString()).apply { remove("parentPanelId"); remove("positionInParent") } else p
        }
        val keptIds = kept.map { it.optLong("id") }.toSet()
        val missing = snap.panels.filter { it.optLong("id") !in keptIds }.map { JSONObject(it.toString()) }
        put("panels", (kept + missing).toArray())
        val gone = snap.ids + drop
        val links = optJSONArray("panelMetrics")?.objects().orEmpty()
        put("panelMetrics", (links.filter { it.optLong("panelId") !in gone } + snap.links.map { JSONObject(it.toString()) }).toArray())
    }

    /** Where [id] stands on the grid, as the edit grid's undo chips anchor to it. */
    fun boxOf(store: DesktopStore, id: Long): com.eumeter.ui.grid.GridEdit.Box? =
        panelsOf(store.ownLayoutOrRoom()).firstOrNull { it.optLong("id") == id }?.let { p ->
            com.eumeter.ui.grid.GridEdit.Box(id, p.optInt("gridCol"), p.optInt("gridRow"), p.optInt("gridColSpan", 1), p.optInt("gridRowSpan", 1))
        }

    /** Move a panel to another page of the grid. */
    fun setPage(store: DesktopStore, panelId: Long, page: Int): Boolean =
        store.editOwnLayout {
            val updated = panelsOf(this).map { p ->
                if (p.optLong("id") == panelId) {
                    JSONObject(p.toString()).put("gridPage", page)
                } else p
            }
            put("panels", updated.toArray())
        }

    /**
     * Carry a panel to the page beside it, as the phone does (HomeViewModel.movePanelToAdjacentPage): the next page
     * of [pages] that exists, a new one only past the end, and there the first place it fits, never on another tile.
     * The page it went to, or null when it is not there to move.
     */
    fun carryToPage(store: DesktopStore, panelId: Long, pages: List<Int>, direction: Int): Int? {
        val all = panelsOf(store.ownLayoutOrRoom())
        val p = all.firstOrNull { it.optLong("id") == panelId } ?: return null
        val to = com.eumeter.ui.model.neighbourPage(pages, p.optInt("gridPage"), direction)
        val (c, r) = freeSlot(
            all.filter { it.optLong("id") != panelId },
            p.optString("drawerUid", "").takeIf { it.isNotBlank() }, to,
            p.optInt("gridColSpan", 1), p.optInt("gridRowSpan", 1),
        )
        return to.takeIf { move(store, panelId, c, r, to) }
    }

    /** Un-nest a child panel back onto the grid, at the nearest free cell
     *  on its parent's page — the phone's detachChildPanel. */
    fun detachChild(store: DesktopStore, childId: Long): Boolean = store.editOwnLayout {
        val all = panelsOf(this)
        val child = all.firstOrNull { it.optLong("id") == childId } ?: return@editOwnLayout
        val parentId = (child.opt("parentPanelId") as? Number)?.toLong() ?: return@editOwnLayout
        val parent = all.firstOrNull { it.optLong("id") == parentId }
        val page = parent?.optInt("gridPage", 0) ?: child.optInt("gridPage", 0)
        val occupied = mutableSetOf<Pair<Int, Int>>()
        all.forEach { p ->
            if (p.optLong("id") == childId) return@forEach
            if (p.opt("parentPanelId") is Number) return@forEach
            if (p.optInt("gridPage", 0) != page) return@forEach
            for (r in 0 until p.optInt("gridRowSpan", 1))
                for (c in 0 until p.optInt("gridColSpan", 1))
                    occupied.add((p.optInt("gridCol") + c) to (p.optInt("gridRow") + r))
        }
        val cs = child.optInt("gridColSpan", 1)
        val rs = child.optInt("gridRowSpan", 1)
        val (fc, fr) = com.eumeter.ui.grid.GridEdit.nearestFreeCell(
            cs, rs, parent?.optInt("gridCol") ?: 0, parent?.optInt("gridRow") ?: 0, occupied,
        )
        put(
            "panels",
            all.map { p ->
                if (p.optLong("id") == childId) {
                    JSONObject(p.toString()).apply {
                        remove("parentPanelId")
                        remove("positionInParent")
                        put("gridCol", fc)
                        put("gridRow", fr)
                        put("gridPage", page)
                    }
                } else p
            }.toArray(),
        )
    }

    /** Pull one metric out of a compound to its own panel — the phone's
     *  splitMetricFromPanel, including its refusal to empty the panel. */
    fun splitMetricOut(store: DesktopStore, panelId: Long, metricUid: String): Boolean {
        var ok = false
        store.editOwnLayout {
            val all = panelsOf(this)
            val src = all.firstOrNull { it.optLong("id") == panelId } ?: return@editOwnLayout
            val links = optJSONArray("panelMetrics")?.objects().orEmpty()
            val mine = links.filter { it.optLong("panelId") == panelId }
            val leaving = mine.firstOrNull { it.optString("metricUid") == metricUid }
                ?: return@editOwnLayout
            // Last metric: can't split — leave the panel as-is (phone rule).
            if (mine.size < 2) return@editOwnLayout
            val page = src.optInt("gridPage", 0)
            val occupied = mutableSetOf<Pair<Int, Int>>()
            all.forEach { p ->
                if (p.opt("parentPanelId") is Number) return@forEach
                if (p.optInt("gridPage", 0) != page) return@forEach
                for (r in 0 until p.optInt("gridRowSpan", 1))
                    for (c in 0 until p.optInt("gridColSpan", 1))
                        occupied.add((p.optInt("gridCol") + c) to (p.optInt("gridRow") + r))
            }
            val (fc, fr) = com.eumeter.ui.grid.GridEdit.nearestFreeCell(
                2, 2, src.optInt("gridCol"), src.optInt("gridRow"), occupied,
            )
            val id = nextPanelId(this)
            val panel = JSONObject()
                .put("id", id)
                .put("gridCol", fc)
                .put("gridRow", fr)
                .put("gridColSpan", 2)
                .put("gridRowSpan", 2)
                .put("gridPage", page)
                .put("displayConfig", "{}")
                .put("sortOrder", all.size)
            put("panels", (all + panel).toArray())
            val moved = JSONObject(leaving.toString()).put("panelId", id).put("position", 0)
            put(
                "panelMetrics",
                (links.filter { it !== leaving } + moved).toArray(),
            )
            ok = true
        }
        return ok
    }
}
