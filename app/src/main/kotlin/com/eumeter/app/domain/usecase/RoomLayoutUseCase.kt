package com.eumeter.app.domain.usecase

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.eumeter.app.data.local.dao.MetricDao
import com.eumeter.app.data.local.dao.PanelDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.data.local.entity.PanelEntity
import com.eumeter.app.data.local.entity.PanelMetricEntity
import com.eumeter.app.domain.sync.MergeCore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * ROOM LAYOUTS ACROSS PEOPLE (Jim): the same way a new device can adopt
 * another device's home grid, a participant in a shared room can adopt how
 * someone else arranged THAT room.
 *
 * Two modes, chosen per room by its "follow" switch (config `followLayout`,
 * absent = ON):
 *
 * - FOLLOWING (default): the room looks the same for everyone in it. The
 *   newest arrangement from ANY participant wins and every device adopts
 *   it automatically on sync, in both directions — see [followNewest].
 * - OFF: arrangements are personal copies. A room can have MANY
 *   participants, so there is no "the" layout; every offer is named by
 *   who arranged it and when, and taking one is a one-time copy, chosen
 *   by hand ([offersFor] + [adopt]). From then on they drift apart, which
 *   is a legitimate way to use the same shared data differently.
 */
@Singleton
class RoomLayoutUseCase @Inject constructor(
    @ApplicationContext private val context: Context,
    private val panelDao: PanelDao,
    private val metricDao: MetricDao,
    private val roomDao: RoomDao,
    private val sharedRoomSync: SharedRoomSyncUseCase,
    private val settings: com.eumeter.app.data.local.SettingsDataStore,
) {

    /** One participant's arrangement of one room, as offered in its folder. */
    data class Offer(
        val writerId: String,
        val roomUid: String,
        val updatedAt: Long,
        /** Display name of whoever arranged it, when the registry knows. */
        val by: String?,
        val panelCount: Int,
        /** True when this arrangement is one of YOUR OWN devices'. Adoption
         *  can be silent then — there is no ambiguity about whose it is.
         *  Another person's is always an explicit choice. */
        val isOwnDevice: Boolean,
        private val row: JSONObject,
    ) {
        internal fun raw(): JSONObject = row
    }

    /**
     * The layouts on offer for [roomId], newest first, excluding this
     * device's own. Read from the room's folder — its own record is where a
     * shared room's participants meet.
     */
    suspend fun offersFor(roomId: Long, knownWriters: String): List<Offer> {
        val room = roomDao.getRoomById(roomId) ?: return emptyList()
        val record = readRoomRecord(room.uid) ?: return emptyList()
        return offersFrom(record, room.uid, knownWriters)
    }

    /** The offers in an already-read room record — see [offersFor]. */
    private suspend fun offersFrom(record: JSONObject, roomUid: String, knownWriters: String): List<Offer> {
        val arr = record.optJSONArray("roomLayouts") ?: return emptyList()
        val known = runCatching { JSONObject(knownWriters) }.getOrDefault(JSONObject())
        val own = com.eumeter.app.domain.sync.SyncStamp.writerId
        val ownUserUid = settings.getOrCreateUserUid()
        return (0 until arr.length()).mapNotNull { i ->
            val row = arr.optJSONObject(i) ?: return@mapNotNull null
            val writer = row.optString("writerId").takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            if (writer == own) return@mapNotNull null
            if (row.optString("roomUid") != roomUid) return@mapNotNull null
            Offer(
                writerId = writer,
                roomUid = roomUid,
                updatedAt = MergeCore.stampOf(row),
                by = RoomSyncSupport.writerDisplay(known, writer),
                panelCount = row.optJSONArray("panels")?.length() ?: 0,
                isOwnDevice = known.optJSONObject(writer)?.optString("userUid")
                    ?.takeIf { it.isNotBlank() } == ownUserUid,
                row = row,
            )
        }.sortedByDescending { it.updatedAt }
    }

    /**
     * Replaces this device's arrangement of the room with [offer]'s — a
     * COPY taken now. From this moment the two drift independently: the
     * person you took it from rearranging never touches yours again.
     *
     * Only panels are replaced. Nothing recorded in the room is touched:
     * a layout is a view, and adopting a view must never risk data.
     * Metrics the offer references that this device does not have are
     * skipped rather than guessed at.
     */
    suspend fun adopt(roomId: Long, offer: Offer): Int {
        val row = offer.raw()
        val panelsArr = row.optJSONArray("panels") ?: return 0
        val metricsByUid = metricDao.getAllForBackup()
            .filter { it.deletedAt == null }
            .associateBy { it.uid }
        val roomsByUid = roomDao.getAllRoomsForBackup()
            .filter { it.deletedAt == null }
            .associateBy { it.uid }
        // The writer's metric ids → ours, from the row's own
        // (metricId, metricUid) pairs — what makes a compound's custom
        // rule mean the same metrics here as where it was written.
        val metricIdMap = com.eumeter.ui.model.DisplayConfigIds.mapOf(
            row.optJSONArray("panelMetrics"),
        ) { uid -> metricsByUid[uid]?.id }

        // Out with this device's current arrangement of THIS room only.
        val existing = panelDao.getAllPanelsSuspend().filter { it.roomId == roomId }
        existing.forEach { panelDao.deletePanel(it) }

        // In with the offered one. Foreign panel ids are meaningless here,
        // so they are re-minted and the parent/child links remapped.
        val idMap = mutableMapOf<Long, Long>()
        val ordered = (0 until panelsArr.length()).mapNotNull { panelsArr.optJSONObject(it) }
            .sortedBy { if (it.isNull("parentPanelId")) 0 else 1 }
        var placed = 0
        for (p in ordered) {
            val foreignId = p.optLong("id")
            val parentForeign = if (p.isNull("parentPanelId")) null else p.optLong("parentPanelId")
            // A door panel must point at the room as THIS device knows it —
            // and a compound rule at the metrics as this device knows them.
            val display = com.eumeter.ui.model.DisplayConfigIds.remap(
                remapDoor(p.optString("displayConfig", "{}"), p, roomsByUid), metricIdMap,
            )
            val newId = panelDao.insertPanel(
                PanelEntity(
                    gridCol = p.optInt("gridCol"),
                    gridRow = p.optInt("gridRow"),
                    gridColSpan = p.optInt("gridColSpan", 1).coerceAtLeast(1),
                    gridRowSpan = p.optInt("gridRowSpan", 1).coerceAtLeast(1),
                    gridPage = p.optInt("gridPage"),
                    displayConfig = display,
                    sortOrder = p.optInt("sortOrder"),
                    parentPanelId = parentForeign?.let { idMap[it] },
                    positionInParent = p.optInt("positionInParent"),
                    roomId = roomId,
                    drawerUid = if (p.isNull("drawerUid")) null else p.optString("drawerUid").takeIf { it.isNotBlank() },
                ),
            )
            idMap[foreignId] = newId
            placed++
        }

        // Metric placements, by uid — anything this device doesn't have is
        // skipped, never guessed.
        row.optJSONArray("panelMetrics")?.let { pmArr ->
            for (i in 0 until pmArr.length()) {
                val pm = pmArr.optJSONObject(i) ?: continue
                val panelId = idMap[pm.optLong("panelId")] ?: continue
                val metric = pm.optString("metricUid").takeIf { it.isNotBlank() }
                    ?.let { metricsByUid[it] } ?: continue
                runCatching {
                    panelDao.insertPanelMetric(
                        PanelMetricEntity(
                            panelId = panelId,
                            metricId = metric.id,
                            position = pm.optInt("position"),
                        ),
                    )
                }
            }
        }
        return placed
    }

    // ── THE HOME GRID, across devices ────────────────────────────────────
    // The same offer-never-impose rule, one level out. The desktop has had
    // this since it shipped ("Import layout" on its home header); the phone
    // EXPORTED its layout row every backup and could never read anyone
    // else's, so a new phone started on an empty grid with no hint that the
    // arrangement it wanted was already in the record.

    /**
     * Home-grid layouts on offer, newest first, excluding this device's own.
     *
     * Read from the MAIN record — the home grid is a device's own view of
     * your general space, and the devices that hold one meet in data.json.
     */
    /**
     * FOLLOW THE NEWEST ARRANGEMENT — home from your other devices, every
     * room from ANY participant — when the setting is on. Called after
     * every run that read the folder (BackupUseCase), whether or not the
     * ingest changed a row: layout rows are not ingested tables, so a run
     * that only pulled someone's rearrangement used to count as "nothing
     * changed" and never got here (2026-09-21).
     *
     * AUTOMATIC AND BIDIRECTIONAL. With a room's switch on (absent = on)
     * nobody has to do anything: whoever rearranged last wins by stamp
     * (LWW on updatedAt), and every other participant's device adopts it
     * on its next sync — then re-exports the same arrangement under its
     * own row, which is how the change reaches participants who only see
     * that device's row. Three guards keep that from looping:
     * (a) newer than this device's own row, (b) a DIFFERENT arrangement
     * (LayoutFingerprint) from the one this device last adopted, and (c) a
     * different arrangement from what this device already has — the
     * desktop's rule (HomeScreen), so the originator does not re-adopt its
     * own layout when a follower's copy comes back with a newer stamp.
     *
     * [mainRecord] is the already-parsed main data.json when the caller
     * has one (the ingest does) — the record is ~12 MB and must not be
     * read twice in one run. [home]/[rooms] let the two ingest passes each
     * follow the surface whose folder they just read.
     */
    suspend fun followNewest(
        home: Boolean = true,
        rooms: Boolean = true,
        mainRecord: JSONObject? = null,
    ): Int {
        val known = settings.knownWriters.first()
        val sigs = runCatching { JSONObject(settings.followedLayoutSigs.first()) }.getOrDefault(JSONObject())
        val ownStamp = settings.layoutSnapshotStamp.first()
        var adopted = 0
        // FOLLOWING IS THE DEFAULT (Jim, 2026-09-15): the home screen by
        // the Settings switch, each room by its own "followLayout" in room
        // settings (absent = on) — the same look wherever the change came from.
        val homeFollows = home && settings.followLayouts.first()
        // Home.
        if (homeFollows) {
            val record = mainRecord ?: readMainRecord()
            if (record != null) homeOffersFrom(record, known).firstOrNull { it.isOwnDevice }?.let { offer ->
                val sig = com.eumeter.app.domain.sync.LayoutFingerprint.of(offer.raw())
                if (offer.updatedAt > ownStamp && sig != sigs.optString("home")) {
                    adoptHome(offer)
                    settings.setFollowedLayoutSig("home", sig)
                    adopted++
                }
            }
        }
        // Rooms.
        if (rooms) for (room in roomDao.getAllRoomsForBackup().filter { it.deletedAt == null }) {
            val follows = runCatching { JSONObject(room.config).optBoolean("followLayout", true) }.getOrDefault(true)
            if (!follows) continue
            // One read of the room's record for both questions below.
            val record = readRoomRecord(room.uid) ?: continue
            // ANY PARTICIPANT, newest first (offers are sorted so) — not just
            // your own devices: a shared room looks the same for everyone in
            // it, wherever the change came from (Jim).
            val offer = offersFrom(record, room.uid, known).firstOrNull() ?: continue
            val sig = com.eumeter.app.domain.sync.LayoutFingerprint.of(offer.raw())
            if (sig == sigs.optString(room.uid)) continue
            // Own row in the room's record: its stamp, and what it looks like.
            val mineRow = record.optJSONArray("roomLayouts")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                    .firstOrNull { it.optString("writerId") == com.eumeter.app.domain.sync.SyncStamp.writerId }
            }
            val mine = mineRow?.let { MergeCore.stampOf(it) } ?: 0L
            if (offer.updatedAt <= mine) continue
            if (mineRow != null && com.eumeter.app.domain.sync.LayoutFingerprint.of(mineRow) == sig) {
                // Already looks like this — a follower's copy of OUR
                // arrangement coming back newer. Remember it, adopt nothing.
                settings.setFollowedLayoutSig(room.uid, sig)
                continue
            }
            adopt(room.id, offer)
            settings.setFollowedLayoutSig(room.uid, sig)
            adopted++
        }
        return adopted
    }

    suspend fun homeOffersFor(knownWriters: String): List<Offer> {
        val record = readMainRecord() ?: return emptyList()
        return homeOffersFrom(record, knownWriters)
    }

    /** The home-grid offers in an already-parsed main record. */
    private suspend fun homeOffersFrom(record: JSONObject, knownWriters: String): List<Offer> {
        val arr = record.optJSONArray("layouts") ?: return emptyList()
        val known = runCatching { JSONObject(knownWriters) }.getOrDefault(JSONObject())
        val own = com.eumeter.app.domain.sync.SyncStamp.writerId
        val ownUserUid = settings.getOrCreateUserUid()
        return (0 until arr.length()).mapNotNull { i ->
            val row = arr.optJSONObject(i) ?: return@mapNotNull null
            val writer = row.optString("writerId").takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            if (writer == own) return@mapNotNull null
            Offer(
                writerId = writer,
                roomUid = "",
                updatedAt = MergeCore.stampOf(row),
                by = RoomSyncSupport.writerDisplay(known, writer),
                panelCount = row.optJSONArray("panels")?.length() ?: 0,
                isOwnDevice = known.optJSONObject(writer)?.optString("userUid")
                    ?.takeIf { it.isNotBlank() } == ownUserUid,
                row = row,
            )
        }
            .filter { it.panelCount > 0 }
            .sortedByDescending { it.updatedAt }
    }

    /**
     * Adopt [offer] as THIS device's home grid — a one-time copy, exactly
     * like the room version and like the desktop's adoptLayout.
     *
     * Only the MAIN grid is replaced: panels that belong to a room are left
     * alone, because a home layout says nothing about a room's interior and
     * silently wiping room arrangements would be a data-shaped surprise from
     * something the user asked to change their home screen.
     */
    suspend fun adoptHome(offer: Offer): Int {
        val row = offer.raw()
        val panelsArr = row.optJSONArray("panels") ?: return 0
        val metricsByUid = metricDao.getAllForBackup()
            .filter { it.deletedAt == null }
            .associateBy { it.uid }
        val roomsByUid = roomDao.getAllRoomsForBackup()
            .filter { it.deletedAt == null }
            .associateBy { it.uid }
        // The writer's metric ids → ours, from the row's own
        // (metricId, metricUid) pairs — what makes a compound's custom
        // rule mean the same metrics here as where it was written.
        val metricIdMap = com.eumeter.ui.model.DisplayConfigIds.mapOf(
            row.optJSONArray("panelMetrics"),
        ) { uid -> metricsByUid[uid]?.id }

        // Out with this device's current MAIN grid only (roomId == null).
        panelDao.getAllPanelsSuspend().filter { it.roomId == null }
            .forEach { panelDao.deletePanel(it) }

        val idMap = mutableMapOf<Long, Long>()
        // Parents before children, so a child's remapped parent id exists.
        val ordered = (0 until panelsArr.length()).mapNotNull { panelsArr.optJSONObject(it) }
            .sortedBy { if (it.isNull("parentPanelId")) 0 else 1 }
        var placed = 0
        for (p in ordered) {
            // A layout row carries EVERY panel this device had, rooms
            // included. Only the main grid is being replaced, so anything
            // belonging to a room is skipped rather than dragged onto home.
            //
            // BOTH markers are checked. roomUid is the portable one, but a
            // room whose uid the exporter could not resolve writes null
            // there while still carrying roomId — and a room panel that slid
            // onto the home grid would put room data on the general surface,
            // which is the one thing separation forbids.
            val foreignRoomUid = if (p.isNull("roomUid")) "" else p.optString("roomUid")
            val foreignRoomId = if (p.isNull("roomId")) 0L else p.optLong("roomId")
            if (foreignRoomUid.isNotBlank() || foreignRoomId > 0L) continue
            val foreignId = p.optLong("id")
            val parentForeign = if (p.isNull("parentPanelId")) null else p.optLong("parentPanelId")
            val display = com.eumeter.ui.model.DisplayConfigIds.remap(
                remapDoor(p.optString("displayConfig", "{}"), p, roomsByUid), metricIdMap,
            )
            val newId = panelDao.insertPanel(
                PanelEntity(
                    gridCol = p.optInt("gridCol"),
                    gridRow = p.optInt("gridRow"),
                    gridColSpan = p.optInt("gridColSpan", 1).coerceAtLeast(1),
                    gridRowSpan = p.optInt("gridRowSpan", 1).coerceAtLeast(1),
                    gridPage = p.optInt("gridPage"),
                    displayConfig = display,
                    sortOrder = p.optInt("sortOrder"),
                    parentPanelId = parentForeign?.let { idMap[it] },
                    positionInParent = p.optInt("positionInParent"),
                    roomId = null,
                    // Drawer surfaces of home travel with home's layout;
                    // the surface key is a uid, so it needs no remap.
                    drawerUid = if (p.isNull("drawerUid")) null else p.optString("drawerUid").takeIf { it.isNotBlank() },
                ),
            )
            idMap[foreignId] = newId
            placed++
        }

        row.optJSONArray("panelMetrics")?.let { pmArr ->
            for (i in 0 until pmArr.length()) {
                val pm = pmArr.optJSONObject(i) ?: continue
                val panelId = idMap[pm.optLong("panelId")] ?: continue
                val metric = pm.optString("metricUid").takeIf { it.isNotBlank() }
                    ?.let { metricsByUid[it] } ?: continue
                runCatching {
                    panelDao.insertPanelMetric(
                        PanelMetricEntity(
                            panelId = panelId,
                            metricId = metric.id,
                            position = pm.optInt("position"),
                        ),
                    )
                }
            }
        }
        return placed
    }

    /** The main record, wherever this device writes it. */
    private suspend fun readMainRecord(): JSONObject? {
        val folder = settings.storageFolderUri.first() ?: return null
        val dir = runCatching { DocumentFile.fromTreeUri(context, Uri.parse(folder)) }
            .getOrNull() ?: return null
        val file = dir.listFiles().firstOrNull { !it.isDirectory && it.name == "data.json" }
            ?: return null
        return runCatching {
            context.contentResolver.openInputStream(file.uri)
                ?.use { it.readBytes().toString(Charsets.UTF_8) }
                ?.let { JSONObject(it) }
        }.getOrNull()
    }

    /** A door in someone else's layout names its room by uid; point it at
     *  the local row for that room, or drop the door if this device has no
     *  such room (they may be in a nested room we are not). */
    private fun remapDoor(
        displayConfig: String,
        panel: JSONObject,
        roomsByUid: Map<String, com.eumeter.app.data.local.entity.RoomEntity>,
    ): String {
        val doorUid = panel.optString("doorRoomUid").takeIf { it.isNotBlank() }
            ?: return displayConfig
        val cfg = runCatching { JSONObject(displayConfig) }.getOrDefault(JSONObject())
        val local = roomsByUid[doorUid]
        if (local == null) cfg.remove("roomDoorFor") else cfg.put("roomDoorFor", local.id)
        return cfg.toString()
    }

    /**
     * The room's own record, from wherever this device reaches that room.
     *
     * TWO PLACES a room folder can be. A JOINED room's folder is a linked
     * SAF tree (sharedRoomSync.links()). Every other room this device holds
     * — including one the owner shared IN PLACE (config `sharedLive`, an
     * eusync carry of `rooms/<name>/`) — lives inside the record folder at
     * `rooms/<name>/` (nested: `rooms/A/rooms/B/`), the same path
     * BackupUseCase writes (RoomSyncSupport.roomDirPath). Until 2026-09-21
     * only the first was resolved, so the OWNER of a shared room saw "Only
     * your own arrangement so far" forever and never followed anyone —
     * while the joiners followed the owner. Following has to be
     * bidirectional, so both places are read.
     */
    private suspend fun readRoomRecord(roomUid: String): JSONObject? {
        val linked = sharedRoomSync.links().firstOrNull { it.roomUid == roomUid }
            ?.let { link ->
                runCatching { DocumentFile.fromTreeUri(context, Uri.parse(link.uri)) }.getOrNull()
            }
        val dir = linked ?: inRecordRoomDir(roomUid) ?: return null
        val file = dir.listFiles().firstOrNull { !it.isDirectory && it.name == "data.json" }
            ?: return null
        return runCatching {
            context.contentResolver.openInputStream(file.uri)
                ?.use { it.readBytes().toString(Charsets.UTF_8) }
                ?.let { JSONObject(it) }
                ?.takeIf { it.optString("kind") == "eumeter-room-data" }
        }.getOrNull()
    }

    /** `rooms/<a>/rooms/<b>/…` under the record folder, READ-ONLY — never
     *  created here; a room with no folder yet simply has no offers. */
    private suspend fun inRecordRoomDir(roomUid: String): DocumentFile? {
        val folder = settings.storageFolderUri.first() ?: return null
        val root = runCatching { DocumentFile.fromTreeUri(context, Uri.parse(folder)) }
            .getOrNull() ?: return null
        val liveRooms = roomDao.getAllRoomsForBackup().filter { it.deletedAt == null }
        val room = liveRooms.firstOrNull { it.uid == roomUid } ?: return null
        val segments = RoomSyncSupport.roomDirPath(room.id, liveRooms)
        if (segments.isEmpty()) return null
        fun DocumentFile.sub(name: String): DocumentFile? =
            runCatching { listFiles() }.getOrDefault(emptyArray())
                .firstOrNull { it.isDirectory && it.name == name }
        var dir: DocumentFile = root.sub("rooms") ?: return null
        segments.forEachIndexed { i, seg ->
            dir = dir.sub(seg) ?: return null
            if (i < segments.lastIndex) dir = dir.sub("rooms") ?: return null
        }
        return dir
    }
}
