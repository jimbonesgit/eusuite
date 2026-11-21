package com.eumeter.desktop.store

import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.lngOrNull
import com.eumeter.desktop.model.strOrNull
import com.eumeter.ui.room.RoomDoorSpot
import org.json.JSONObject

/**
 * The desktop's edge to ui-core's [com.eumeter.ui.room.roomsInDoorOrder]:
 * where each room's door stands, read off the desktop's layout rows. The
 * ordering itself is the shared one the phone uses — never A–Z (Jim,
 * "navigation should never by default be alphabetical"); this only says
 * where the doors are, keyed by room uid.
 */
object RoomDoors {

    /** The main home's arrangement: this device's own, else the newest
     *  other device's — the one the person sees here. */
    fun mainLayout(store: DesktopStore): JSONObject? =
        store.ownLayout() ?: store.otherLayouts().maxByOrNull { it.optLong("updatedAt") }

    /** Device-local room ids (a door's `roomDoorFor`) → the room's uid. */
    fun roomUidById(store: DesktopStore): Map<Long, String> =
        store.rows(T.ROOMS).filter { it.isLive }
            .mapIndexedNotNull { index, row ->
                val uid = row.strOrNull("uid") ?: return@mapIndexedNotNull null
                (row.lngOrNull("id") ?: (index + 1).toLong()) to uid
            }.toMap()

    /**
     * The room doors standing on [layout]'s surfaces — top-level panels
     * only, never one inside a drawer. [surface] is the room whose home a
     * ROOM layout arranges; null for the main layout, whose panels say
     * themselves when they stand in a room (`roomUid`, or a legacy id).
     */
    fun spotsIn(
        layout: JSONObject?,
        surface: String?,
        roomUidById: Map<Long, String>,
    ): List<RoomDoorSpot<String>> {
        val arr = layout?.optJSONArray("panels") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val p = arr.optJSONObject(i) ?: return@mapNotNull null
            if (p.lngOrNull("parentPanelId") != null || p.strOrNull("drawerUid") != null) return@mapNotNull null
            val cfg = runCatching { JSONObject(p.optString("displayConfig", "{}")) }.getOrDefault(JSONObject())
            val doorFor = p.strOrNull("doorRoomUid")
                ?: cfg.optLong("roomDoorFor", -1L).takeIf { it > 0 }?.let { roomUidById[it] }
                ?: return@mapNotNull null
            RoomDoorSpot(
                doorFor = doorFor,
                onRoom = surface ?: p.strOrNull("roomUid") ?: p.lngOrNull("roomId")?.let { roomUidById[it] },
                page = p.optInt("gridPage"),
                row = p.optInt("gridRow"),
                col = p.optInt("gridCol"),
                tie = cfg.optString("panelName"),
                id = p.optLong("id"),
            )
        }
    }

    /**
     * The doors on a room's OWN home, from its folder's record ([record] is
     * that folder's data.json, already parsed): this device's arrangement of
     * the room, else the newest one anyone made.
     */
    fun spotsInRoomRecord(
        record: JSONObject,
        roomUid: String,
        writerId: String,
        roomUidById: Map<Long, String>,
    ): List<RoomDoorSpot<String>> {
        val layouts = record.optJSONArray("roomLayouts") ?: return emptyList()
        val mine = (0 until layouts.length()).mapNotNull { layouts.optJSONObject(it) }
            .filter { it.isLive && it.optString("roomUid") == roomUid }
        val layout = mine.firstOrNull { it.optString("writerId") == writerId }
            ?: mine.maxByOrNull { it.optLong("updatedAt") }
        return spotsIn(layout, roomUid, roomUidById)
    }
}
