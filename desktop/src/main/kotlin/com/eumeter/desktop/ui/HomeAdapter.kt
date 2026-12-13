package com.eumeter.desktop.ui

import com.eumeter.desktop.model.metricLabel
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.lngOrNull
import com.eumeter.desktop.model.renderId
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.model.timestampMs
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.ui.model.PanelBox
import com.eumeter.ui.goal.followingTileGoals
import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.model.PanelWithContent
import com.eumeter.ui.model.enrichPanels
import com.eumeter.ui.model.RoomDoorInfo
import org.json.JSONObject

/**
 * Builds the shared home models from the folder's export rows.
 *
 * This is the whole desktop side of the home surface: read the rows,
 * produce [PanelWithContent], hand it to the SAME renderer the phone uses.
 * The desktop deliberately owns no display rules of its own — every
 * question of what to show (resets, archived panels, spacers, pages) is
 * answered in :ui-core, because answering them here a second time is
 * precisely how the two screens drifted apart.
 *
 * Ids: the shared models are id-keyed (Long) while the sync record is
 * uid-keyed (String). Layout rows already carry the phone's numeric panel
 * and metric ids, so those are used directly and metric uids are mapped
 * onto their row ids — the mapping is local to rendering and never written
 * back, so nothing here can disturb sync identity.
 */
class HomeAdapter(
    private val store: DesktopStore,
    /** Where ROOM rows come from. A room's own record holds only its own
     *  row (RoomScope), so inside a room the doors to NESTED rooms resolve
     *  against the main record, which holds every room. */
    private val roomsStore: DesktopStore = store,
) {

    private fun inputTypeOf(raw: String?): PanelInputType =
        runCatching { PanelInputType.valueOf((raw ?: "").uppercase()) }
            .getOrDefault(PanelInputType.STRING)

    /** Live metric rows by uid, and the id each uid renders under —
     *  rebuilt only when the metrics table changes (RowsMemo). */
    private val metricsMemo = com.eumeter.desktop.store.RowsMemo(store, listOf(T.METRICS)) { buildMetrics() }
    private fun metrics(): Pair<Map<String, PanelMetric>, Map<String, Long>> = metricsMemo.get()

    private fun buildMetrics(): Pair<Map<String, PanelMetric>, Map<String, Long>> {
        val byUid = mutableMapOf<String, PanelMetric>()
        val idOf = mutableMapOf<String, Long>()
        store.rows(T.METRICS).filter { it.isLive }.forEachIndexed { index, row ->
            val uid = row.optString("uid").ifBlank { return@forEachIndexed }
            // The uid-derived render id (Rows.renderId); a row that predates
            // both ids and uids still renders under a synthetic one.
            val id = row.renderId.takeIf { it != 0L } ?: (index + 1).toLong()
            idOf[uid] = id
            byUid[uid] = PanelMetric(
                id = id,
                uid = uid,
                name = row.metricLabel(),
                inputType = inputTypeOf(row.strOrNull("inputType")),
                surveyId = row.lngOrNull("surveyId"),
                config = row.strOrNull("config"),
                unit = row.strOrNull("unit"),
                icon = row.strOrNull("icon"),
                completeColorHex = row.strOrNull("completeColorHex"),
                incompleteColorHex = row.strOrNull("incompleteColorHex"),
                description = row.strOrNull("description"),
                groupTag = row.strOrNull("groupTag"),
                tags = row.strOrNull("tags"),
                isArchived = row.optBoolean("isArchived"),
            )
        }
        return byUid to idOf
    }

    /**
     * EVERY entry, resets and summaries included.
     *
     * The value engine needs history, not just the newest row: whether a
     * daily-reset metric has anything to show depends on which PERIOD its
     * last entry falls in, and goal saturation depends on the entries across
     * the goal window. Narrowing this to the latest row per metric is what
     * left cleared metrics presenting yesterday's content as current.
     */
    private val entriesMemo = com.eumeter.desktop.store.RowsMemo(store, listOf(T.ENTRIES, T.METRICS)) {
        buildEntries(metrics().second)
    }

    /** Memoised on the entries AND metrics tables: the id map comes from
     *  the latter. Converting every entry row was the single largest cost
     *  of a home repaint on a real record, and it ran per revision. */
    private fun allEntries(): List<PanelEntry> = entriesMemo.get() + phoneUseEntries()

    // PHONE USE on home: only for its metrics, each as far back as its own
    // period reaches in the sealed files, recomputed when a new day file lands.
    private var phoneSig: String? = null
    private var phoneCache: List<PanelEntry> = emptyList()
    /**
     * The oldest day file a use metric's home tile reads (null = every file):
     * where its own period begins, by the rule the phone asks too (ui-core
     * useReadSince). Phone use and the family streams read 8 days whatever the
     * tile, and a browser tile with a fixed reset the same, so a monthly tile
     * or one that never resets showed 8 days as its whole period and not the
     * phone's figure (2026-12-08).
     */
    private fun useSince(m: org.json.JSONObject, now: Long): String? =
        com.eumeter.ui.data.useReadSince(m.optString("config"), now)?.let { com.eumeter.desktop.store.PhoneUseFiles.dateOf(it) }

    /** The oldest of [dates] (null = every file, and one null makes it so); [none] when there are no dates. */
    private fun oldest(dates: List<String?>, none: String?): String? =
        if (dates.isEmpty()) none else if (dates.any { it == null }) null else dates.filterNotNull().min()

    private fun phoneUseEntries(): List<PanelEntry> {
        val now = System.currentTimeMillis()
        val since = com.eumeter.desktop.store.PhoneUseFiles.dateDaysAgo(8)
        // …and BROWSER USE the same way (BrowserUseFiles): its metrics' entries
        // are eubrowser's rows, sealed days from the record and today's from the outbox.
        val phoneMetrics = store.rows(T.METRICS).filter {
            it.isLive && (com.eumeter.app.domain.sync.PhoneUseFormat.keyOf(it.optString("config")) != null ||
                com.eumeter.app.domain.sync.BrowserUseFormat.keyOf(it.optString("config")) != null ||
                com.eumeter.desktop.store.FamilyUseFiles.keyOf(it.optString("config")) != null)
        }
        if (phoneMetrics.isEmpty()) return emptyList()
        // each kind's files as far back as the longest-reaching of its tiles needs: every file only if one counts "all"
        fun reach(of: (String) -> Boolean) = oldest(phoneMetrics.filter { of(it.optString("config")) }.map { useSince(it, now) }, since)
        val sig = com.eumeter.desktop.store.PhoneUseFiles.signature(store.folder,
                reach { com.eumeter.app.domain.sync.PhoneUseFormat.keyOf(it) != null }) + "#" + phoneMetrics.size +
            "#" + com.eumeter.desktop.store.BrowserUseFiles.signature(store.folder,
                reach { com.eumeter.app.domain.sync.BrowserUseFormat.keyOf(it) != null }) +
            "#" + com.eumeter.desktop.store.FamilyUseFiles.signature(store.folder,
                reach { com.eumeter.desktop.store.FamilyUseFiles.keyOf(it) != null }) +
            "#" + phoneMetrics.joinToString(",") { it.optString("uid") + ":" + it.optString("updatedAt") + ":" + useSince(it, now) }
        if (sig == phoneSig) return phoneCache
        val idOf = metrics().second
        phoneCache = phoneMetrics.flatMap { m ->
            val id = idOf[m.optString("uid")] ?: return@flatMap emptyList()
            val from = useSince(m, now)
            (com.eumeter.desktop.store.PhoneUseFiles.entryRows(store.folder, m, from)
                ?: com.eumeter.desktop.store.FamilyUseFiles.entryRows(store.folder, m, from)
                ?: com.eumeter.desktop.store.BrowserUseFiles.entryRows(store.folder, m, from)).orEmpty().map { r ->
                PanelEntry(
                    metricId = id,
                    timestamp = r.optLong("timestamp"),
                    // A family stream's figure with decimals (the weather's) comes as valueNumeric; it was read as a
                    // whole number that is not there, and the tile stood at 0 (2026-12-08).
                    valueNumeric = if (r.has("valueNumeric")) r.optDouble("valueNumeric") else null,
                    valueInt = if (r.has("valueNumeric")) null else r.optLong("valueInt"),
                    isBackfill = true,
                    tzOffsetMin = if (r.has("tzOffsetMin")) r.optInt("tzOffsetMin") else null,
                    uid = r.optString("uid"),
                )
            }
        }
        phoneSig = sig
        return phoneCache
    }

    private fun buildEntries(idOf: Map<String, Long>): List<PanelEntry> =
        store.rows(T.ENTRIES)
            .filter { it.isLive }
            .mapNotNull { row ->
                val id = idOf[row.strOrNull("metricUid") ?: return@mapNotNull null]
                    ?: return@mapNotNull null
                PanelEntry(
                    metricId = id,
                    timestamp = row.timestampMs,
                    valueNumeric = row.opt("valueNumeric")?.takeIf { !row.isNull("valueNumeric") }
                        ?.let { (it as? Number)?.toDouble() },
                    valueInt = row.lngOrNull("valueInt"),
                    valueBool = row.opt("valueBool")?.takeIf { !row.isNull("valueBool") } as? Boolean,
                    valueText = row.strOrNull("valueText"),
                    note = row.strOrNull("note"),
                    isSummary = row.optBoolean("isSummary"),
                    isReset = row.optBoolean("isReset"),
                    isBackfill = row.optBoolean("isBackfill"),
                    tags = row.strOrNull("tags"),
                    sessionId = row.lngOrNull("sessionId"),
                    tzOffsetMin = row.optInt("tzOffsetMin").takeIf { !row.isNull("tzOffsetMin") },
                    uid = row.strOrNull("uid"),
                )
            }

    /**
     * Re-point a door panel at THIS record's room row.
     *
     * The export deliberately rewrites `roomDoorFor` (a device-local id)
     * into `doorRoomUid` (portable) so layouts survive the trip between
     * devices. The shared renderer reads `roomDoorFor`, so the trip back
     * has to happen here — mirroring the phone's own import (RoomLayoutUseCase
     * .remapDoor), including its final rule: a door to a room this install
     * cannot reach is DROPPED rather than drawn as a dead panel.
     */
    private fun remapDoor(displayConfig: String, panel: JSONObject, roomIdOf: Map<String, Long>): String {
        val doorUid = panel.strOrNull("doorRoomUid") ?: return displayConfig
        val cfg = runCatching { JSONObject(displayConfig) }.getOrDefault(JSONObject())
        val local = roomIdOf[doorUid]
        if (local == null) cfg.remove("roomDoorFor") else cfg.put("roomDoorFor", local)
        return cfg.toString()
    }

    private fun box(p: JSONObject, roomIdOf: Map<String, Long>, metricIdMap: Map<Long, Long> = emptyMap()): PanelBox = PanelBox(
        id = p.optLong("id"),
        gridCol = p.optInt("gridCol"),
        gridRow = p.optInt("gridRow"),
        gridColSpan = p.optInt("gridColSpan", 1).coerceAtLeast(1),
        gridRowSpan = p.optInt("gridRowSpan", 1).coerceAtLeast(1),
        gridPage = p.optInt("gridPage"),
        // Doors point at THIS record's room row; compound rules and goal
        // expressions point at THIS device's metric ids (DisplayConfigIds)
        // — both are device-local references the writer left in its own
        // terms.
        displayConfig = com.eumeter.ui.model.DisplayConfigIds.remap(
            remapDoor(p.optString("displayConfig", "{}"), p, roomIdOf), metricIdMap,
        ),
        sortOrder = p.optInt("sortOrder"),
        parentPanelId = p.lngOrNull("parentPanelId"),
        positionInParent = p.optInt("positionInParent"),
        // Same story as the door: the record carries roomUid, the renderer
        // wants the local id, so a room panel lands on the right surface.
        roomId = p.strOrNull("roomUid")?.let { roomIdOf[it] } ?: p.lngOrNull("roomId"),
        // A drawer surface is keyed by uid on every device — no remap.
        drawerUid = p.strOrNull("drawerUid"),
    )

    /**
     * Every panel in [layout], assembled with its metrics and children.
     *
     * Returns TOP-LEVEL panels only; children hang off their parents. Which
     * of these actually reach the screen — surface, archive state, page — is
     * the shared rules' call, not this adapter's.
     */
    fun panels(layout: JSONObject?): List<PanelWithContent> {
        if (layout == null) return emptyList()
        val (metricsByUid, idOf) = metrics()
        val entries = allEntries()

        val roomIdOf = roomIds()
        // The writer's metric ids → the ids these metrics render under
        // here, read off the layout's own (metricId, metricUid) pairs.
        val metricIdMap = com.eumeter.ui.model.DisplayConfigIds.mapOf(
            layout.optJSONArray("panelMetrics"),
        ) { uid -> idOf[uid] }
        val boxes = buildList {
            val arr = layout.optJSONArray("panels") ?: return@buildList
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { add(box(it, roomIdOf, metricIdMap)) }
        }

        // panelId -> its metrics, in the order the phone placed them.
        val metricsFor = mutableMapOf<Long, MutableList<Pair<Int, PanelMetric>>>()
        layout.optJSONArray("panelMetrics")?.let { arr ->
            for (i in 0 until arr.length()) {
                val pm = arr.optJSONObject(i) ?: continue
                val metric = metricsByUid[pm.strOrNull("metricUid") ?: continue] ?: continue
                metricsFor.getOrPut(pm.optLong("panelId")) { mutableListOf() }
                    .add(pm.optInt("position") to metric)
            }
        }

        val childrenOf = boxes.filter { it.parentPanelId != null }.groupBy { it.parentPanelId!! }

        fun build(b: PanelBox): PanelWithContent {
            val ordered = metricsFor[b.id].orEmpty().sortedBy { it.first }
            val mine = ordered.map { it.second }
            return PanelWithContent(
                panel = b,
                metrics = mine,
                metricPositions = ordered.associate { (position, metric) -> metric.id to position },
                childPanels = childrenOf[b.id].orEmpty()
                    .sortedBy { it.positionInParent }
                    .map { build(it) },
            )
        }

        // Displayable values, goal satisfaction, saturation and
        // active-this-period all come from the SHARED engine — the same
        // computation the phone runs. Leaving these at their defaults is
        // what made every compound panel render as unsatisfied grey.
        // A compound tile with a built goal is drawn by it (followingTileGoals):
        // the engine works it out beside the rule and leaves the choice here.
        return enrichPanels(
            boxes.filter { it.parentPanelId == null }.map { build(it) },
            allEntries = entries,
            // Every metric of the record, in the record's own order: a tile's look may follow one that is on no tile.
            others = metricsByUid.values.toList(),
        ).followingTileGoals()
    }

    /**
     * One metric as the tiles see it, with the entries the engine judges it
     * on: for asking "is this goal met right now" where no tile is drawn
     * (the goal builder, Manage goals).
     */
    fun metricWithEntries(uid: String): Pair<PanelMetric, List<PanelEntry>>? {
        val m = metrics().first[uid] ?: return null
        return m to allEntries().filter { it.metricId == m.id }
    }

    /** Every entry the engine judges tiles on, for the same purpose with a compound tile. */
    fun entriesForGoals(): List<PanelEntry> = allEntries()

    private val roomIdsMemo = com.eumeter.desktop.store.RowsMemo(roomsStore, listOf(T.ROOMS)) { buildRoomIds() }

    /** roomUid -> the id that room renders under. */
    private fun roomIds(): Map<String, Long> = roomIdsMemo.get()

    private fun buildRoomIds(): Map<String, Long> =
        roomsStore.rows(T.ROOMS).filter { it.isLive }
            .mapIndexedNotNull { index, row ->
                val uid = row.optString("uid").ifBlank { return@mapIndexedNotNull null }
                uid to (row.lngOrNull("id") ?: (index + 1).toLong())
            }.toMap()

    /**
     * One panel per metric, for the metrics list.
     *
     * The panel already knows the right input for a metric — the user chose
     * it — and already shows the value that stands. So the metrics screen is
     * simply those panels in a list rather than a second, worse set of
     * controls invented alongside them.
     *
     * Each metric gets a single-metric panel of its own, enriched by the
     * same value engine the home grid uses, so the reset rules, goal
     * saturation and colours are identical in both places.
     */
    fun metricPanels(): List<PanelWithContent> {
        val (metricsByUid, _) = metrics()
        val entries = allEntries()
        val live = metricsByUid.values
            .filter { !it.isArchived }
            .filter {
                // Spacers and room doors hold no data; a surveys panel needs
                // the survey machinery the desktop does not have yet.
                it.inputType != PanelInputType.SPACER && it.inputType != PanelInputType.WIDGET &&
                    it.inputType != PanelInputType.ROOM
            }
            // STANDING NOTES ARE NOT METRICS HERE (Jim) — the phone's
            // Manage metrics leaves them out for the same reason: they live
            // in cabinets and drawers, and every note of a vault listed as a
            // "metric" buried the actual metrics.
            .filter { !it.inputType.isNoteLike }
            .sortedBy { it.name.lowercase() }

        return enrichPanels(
            live.mapIndexed { index, metric ->
                PanelWithContent(
                    // A 1x1 box: the list gives it its width, so only the
                    // row position matters.
                    panel = PanelBox(
                        id = -(index + 1L),   // synthetic: never written back
                        gridCol = 0,
                        gridRow = index,
                        gridColSpan = 1,
                        gridRowSpan = 1,
                    ),
                    metrics = listOf(metric),
                    metricPositions = mapOf(metric.id to 0),
                )
            },
            allEntries = entries,
            // The metrics list is not the home: what the look editor offers stays the home's.
            publishChoices = false,
        )
    }

    /**
     * Rendering id -> sync uid, both directions of the same mapping used to
     * build the models. The grid speaks ids because the shared renderer
     * does; acting on a panel (entering its room, opening its note) means
     * naming the row, which is a uid.
     */
    fun roomUidById(): Map<Long, String> =
        roomIds().entries.associate { (uid, id) -> id to uid }

    fun metricUidById(): Map<Long, String> =
        metrics().second.entries.associate { (uid, id) -> id to uid }

    /** Drawer-door identity: names and counts for every live drawer (FILING_CABINET_SPEC.md §10). */
    fun drawerDoorInfo(): Map<String, com.eumeter.ui.model.DrawerDoorInfo> {
        val drawers = store.rows(T.DRAWERS).filter { it.isLive }
        // Everything housed counts (§17), not only notes.
        val notes = store.rows(T.METRICS)
            .filter { it.isLive && !it.optBoolean("isArchived") }
            .groupingBy { com.eumeter.desktop.store.CabinetOps.drawerUidOf(it) ?: "" }.eachCount()
        val children = drawers.groupingBy { it.strOrNull("parentUid") ?: "" }.eachCount()
        return drawers.associate { d ->
            val uid = d.optString("uid")
            uid to com.eumeter.ui.model.DrawerDoorInfo(
                name = d.optString("name").ifBlank { "Cabinet" },
                count = (notes[uid] ?: 0) + (children[uid] ?: 0),
                isCabinet = d.isNull("parentUid"),
            )
        }
    }

    /** Door-panel identity, for rooms the record still holds. [running]:
     *  room uid → its running session, read from the room folders
     *  (SessionsHere.runningByRoom) — a room's sessions live only there, so
     *  the main store alone never showed one started on the phone. */
    fun roomDoorInfo(running: Map<String, JSONObject> = emptyMap()): Map<Long, RoomDoorInfo> {
        val sessions = store.rows(T.SESSIONS).filter { it.isLive && it.isNull("endedAt") }
            .mapNotNull { it.strOrNull("roomUid") }.toSet()
        return roomsStore.rows(T.ROOMS)
            .filter { it.isLive && !it.optBoolean("isArchived") }
            .mapIndexedNotNull { index, row ->
                val id = row.lngOrNull("id") ?: (index + 1).toLong()
                id to RoomDoorInfo(
                    // A ROOM's name is its name — metricLabel() belongs to
                    // metrics and strips a de-dupe suffix rooms never have.
                    name = row.optString("name").ifBlank { "Room" },
                    // The colour lives inside the room's CONFIG blob, not as
                    // a column. Reading a top-level field found nothing, so
                    // every door drew in the default instead of its own
                    // colour, however many times the record had it.
                    bannerColorHex = runCatching {
                        JSONObject(row.strOrNull("config") ?: "{}")
                            .optString("bannerColorHex").takeIf { it.isNotBlank() }
                    }.getOrNull(),
                    // the person's OWN session; other people's (shared rooms) are counted beside it, view only
                    sessionActive = row.optString("uid") in sessions ||
                        running[row.optString("uid")]?.optBoolean(com.eumeter.desktop.store.SessionsHere.MINE, true) == true,
                    sessionPaused = running[row.optString("uid")]?.let {
                        it.optBoolean(com.eumeter.desktop.store.SessionsHere.MINE, true) && it.has("pauseStartedAt") && !it.isNull("pauseStartedAt")
                    } == true,
                    othersRunning = running[row.optString("uid")]?.optInt(com.eumeter.desktop.store.SessionsHere.OTHERS_RUNNING, 0) ?: 0,
                )
            }.toMap()
    }
}
