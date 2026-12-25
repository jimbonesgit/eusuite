package com.eumeter.desktop

import com.eumeter.common.RoomNames
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.RoomOps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Two rooms beside each other never get one name by hand on the computer (eu-common RoomNames; docs/EUSYNC_SPEC.md §18). Made-up rooms. */
class RoomNameTakenTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun store() = DesktopStore(tmp.newFolder(), "desk-writer", "Desk").also { it.load() }

    @Test fun `rooms of the record and rooms that are here only as folders both have their names`() {
        val s = store(); val (row, dir) = RoomOps.createRoom(s, "Health"); val uid = row.optString("uid")
        RoomOps.createRoom(s, "Notes", parent = uid to dir)
        File(s.folder, "rooms/Choir").mkdirs(); File(s.folder, "rooms/Choir/data.json").writeText("""{"kind":"eumeter-room-data","rooms":[{"uid":"t","name":"Choir on Mondays"}]}""")
        val all = RoomOps.named(s); assertEquals(setOf("Health", "Notes", "Choir on Mondays"), all.map { it.name }.toSet())
        assertEquals(uid, RoomNames.taken("HEALTH ", null, null, all)?.uid); assertEquals("t", RoomNames.taken("choir on mondays", null, null, all)?.uid)
        assertNull("inside another room", RoomNames.taken("Notes", null, null, all)); assertNotNull(RoomNames.taken("Notes", null, uid, all))
    }

    @Test fun `a room brought back beside one that took its name gets a name of its own`() {
        val s = store(); val uid = RoomOps.createRoom(s, "Health").first.optString("uid"); RoomOps.deleteRoom(s, uid)
        RoomOps.createRoom(s, "health"); assertTrue(RoomOps.restoreRoom(s, uid)); assertEquals("Health (2)", RoomOps.named(s).first { it.uid == uid }.name)
        // nobody took it: it comes back as it was
        RoomOps.deleteRoom(s, uid); assertTrue(RoomOps.restoreRoom(s, uid)); assertEquals("Health (2)", RoomOps.named(s).first { it.uid == uid }.name)
    }
}
