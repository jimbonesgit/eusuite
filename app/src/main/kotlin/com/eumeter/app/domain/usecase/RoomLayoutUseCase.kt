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
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * ROOM LAYOUTS ACROSS PEOPLE (Jim): the same way a new device can adopt
 * another device's home grid, a participant in a shared room can adopt how
 * someone else arranged THAT room — a one-time copy, never a live link.
 *
 * The difference from the home grid, and the whole reason this needs an
 * explicit choice: a room can have MANY participants, so there is no
 * sensible "the" layout to adopt. Every offer is named by who arranged it
 * and when; nothing is ever applied without being asked for.
 *
 * Two people using one shared room with completely different arrangements
 * is a legitimate, expected way to work — the data is shared, the view is
 * personal. Adoption exists for when you WANT to see it their way.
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
        val arr = record.optJSONArray("roomLayouts") ?: return emptyList()
        val known = runCatching { JSONObject(knownWriters) }.getOrDefault(JSONObject())
        val own = com.eumeter.app.domain.sync.SyncStamp.writerId
        val ownUserUid = settings.getOrCreateUserUid()
        return (0 until arr.length()).mapNotNull { i ->
            val row = arr.optJSONObject(i) ?: return@mapNotNull null
            val writer = row.optString("writerId").takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            if (writer == own) return@mapNotNull null
            if (row.optString("roomUid") != room.uid) return@mapNotNull null
            Offer(
                writerId = writer,
                roomUid = room.uid,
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
            // A door panel must point at the room as THIS device knows it.
            val display = remapDoor(p.optString("displayConfig", "{}"), p, roomsByUid)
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

    /** The room's own record, from wherever this device reaches that room. */
    private suspend fun readRoomRecord(roomUid: String): JSONObject? {
        val dir = sharedRoomSync.links().firstOrNull { it.roomUid == roomUid }
            ?.let { link ->
                runCatching { DocumentFile.fromTreeUri(context, Uri.parse(link.uri)) }.getOrNull()
            } ?: return null
        val file = dir.listFiles().firstOrNull { !it.isDirectory && it.name == "data.json" }
            ?: return null
        return runCatching {
            context.contentResolver.openInputStream(file.uri)
                ?.use { it.readBytes().toString(Charsets.UTF_8) }
                ?.let { JSONObject(it) }
                ?.takeIf { it.optString("kind") == "eumeter-room-data" }
        }.getOrNull()
    }
}
