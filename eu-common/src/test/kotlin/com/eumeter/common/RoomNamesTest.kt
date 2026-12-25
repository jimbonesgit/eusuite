package com.eumeter.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When two rooms have one name ([RoomNames]). */
class RoomNamesTest {
    private val rooms = listOf(RoomNames.Room("h", "Health"), RoomNames.Room("w", "Work"), RoomNames.Room("n", "Notes", "w"), RoomNames.Room("o", "Orphan", "gone"))

    @Test fun `one name is what one folder would be`() {
        for (n in listOf("Health", "health ", "HEALTH", "Health.", "He:alth".replace(":", ""), "  Health  ", "Ｈealth")) assertEquals(n, "h", RoomNames.taken(n, null, null, rooms)?.uid)
        assertTrue(RoomNames.same("a/b", "a b")); assertTrue(RoomNames.same("a?", "a")); assertTrue(RoomNames.same("Café", "CAFE\u0301"))
        for (n in listOf("Healthy", "Health 2", "Café", "", "  ")) assertNull(n, RoomNames.taken(n, null, null, rooms))
        assertFalse(RoomNames.same("Cafe", "Café"))
    }

    @Test fun `beside each other is what counts, and a room keeps its own name`() {
        assertNull("inside another room", RoomNames.taken("Notes", null, null, rooms)); assertEquals("n", RoomNames.taken("notes", null, "w", rooms)?.uid)
        assertEquals("its outer room is not here: it stands at the top", "o", RoomNames.taken("Orphan", null, null, rooms)?.uid)
        assertNull(RoomNames.taken("HEALTH", "h", null, rooms)); assertEquals("h", RoomNames.taken("Health", "w", null, rooms)?.uid)
        val two = rooms + RoomNames.Room("h2", "Health"); assertNull("two of one name already: its settings can still be saved", RoomNames.taken("Health", "h2", null, two, was = "Health"))
        assertEquals("h", RoomNames.taken("Health", "w", null, two, was = "Work")?.uid)
    }

    @Test fun `a room that arrives whole gets a free name`() {
        assertEquals("Garden", RoomNames.free("Garden", null, null, rooms)); assertEquals("Health (2)", RoomNames.free("Health", null, null, rooms))
        assertEquals("Health (3)", RoomNames.free("Health", null, null, rooms + RoomNames.Room("x", "health (2)")))
        assertTrue("“Health”" in RoomNames.words(rooms[0]))
    }
}
