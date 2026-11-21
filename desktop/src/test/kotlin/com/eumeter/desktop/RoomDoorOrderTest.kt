package com.eumeter.desktop

import com.eumeter.desktop.store.RoomDoors
import com.eumeter.ui.room.roomsInDoorOrder
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The desktop's rooms come out in DOOR order — the shared ui-core order the
 * phone's Manage › Rooms uses — read off the desktop's layout rows: never
 * the folders' A–Z.
 */
class RoomDoorOrderTest {

    private fun panel(id: Long, page: Int, row: Int, col: Int, door: String? = null, legacyId: Long? = null) =
        JSONObject().put("id", id).put("gridPage", page).put("gridRow", row).put("gridCol", col)
            .put("displayConfig", JSONObject().apply { legacyId?.let { put("roomDoorFor", it) } }.toString())
            .apply { door?.let { put("doorRoomUid", it) } }

    private data class Room(val uid: String, val name: String, val parent: String? = null)

    @Test
    fun roomsFollowTheirDoorsThenNestingThenDoorlessByName() {
        val main = JSONObject().put("panels", JSONArray()
            // "Zoo" stands first on page 1; "Attic" further along; "Lab" on page 2.
            .put(panel(1, 0, 0, 0, door = "zoo"))
            .put(panel(2, 0, 2, 1, door = "attic"))
            .put(panel(3, 1, 0, 0, legacyId = 7))
            // A door inside a drawer is not where a room lives.
            .put(panel(4, 0, 0, 0, door = "beta").put("drawerUid", "d1")))
        // Inside Zoo's own home: "Beta" before "Alpha".
        val zooRecord = JSONObject().put("roomLayouts", JSONArray().put(
            JSONObject().put("roomUid", "zoo").put("writerId", "me").put("panels", JSONArray()
                .put(panel(1, 0, 1, 0, door = "alpha"))
                .put(panel(2, 0, 0, 0, door = "beta"))),
        ))
        val ids = mapOf(7L to "lab")
        val doors = RoomDoors.spotsIn(main, null, ids) +
            RoomDoors.spotsInRoomRecord(zooRecord, "zoo", "me", ids)
        val rooms = listOf(
            Room("alpha", "Alpha", "zoo"), Room("attic", "Attic"), Room("beta", "Beta", "zoo"),
            Room("lab", "Lab"), Room("cellar", "Cellar"), Room("zoo", "Zoo"), Room("annex", "Annex"),
        )
        val ordered = roomsInDoorOrder(rooms, { it.uid }, { it.parent }, { it.name }, doors)
        assertEquals(
            listOf("Zoo", "Zoo › Beta", "Zoo › Alpha", "Attic", "Lab", "Annex", "Cellar"),
            ordered.map { it.second },
        )
    }
}
