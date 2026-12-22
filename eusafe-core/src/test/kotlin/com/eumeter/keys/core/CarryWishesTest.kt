package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The phone's door as eusafe's three wishes set it ([CarryWishes]; docs/EUSAFE.md §14.30, §14.31). */
class CarryWishesTest {
    private class Phone(doorOn: Boolean = false, vararg was: Pair<String, Boolean>) {
        val prefs = HashMap<String, Boolean>().apply { putAll(was) }
        var writes = 0
        val door = object : CarryWishes.Door {
            override var on = doorOn
                set(v) { field = v; writes++ }
            override var only: String? = null
                set(v) { field = v; writes++ }
            override var without: String? = null
                set(v) { field = v; writes++ }
        }
        val wishes = CarryWishes(object : CarryWishes.Said {
            override fun get(who: String) = prefs[who]
            override fun put(who: String, on: Boolean?) { if (on == null) prefs.remove(who) else prefs[who] = on }
        }, door)
        fun stands() = Triple(door.on, door.only, door.without)
    }

    @Test fun `closed until something is wanted`() {
        val p = Phone(); p.wishes.settle()
        assertEquals(Triple(false, "with/", null), p.stands())
        assertNull(p.wishes.said(CarryWishes.PEOPLE))
    }

    @Test fun `sharing through a room alone narrows the door to the rooms folder`() {
        val p = Phone(); p.wishes.set(CarryWishes.PEOPLE, true)
        assertEquals(Triple(true, "with/", null), p.stands())
    }

    @Test fun `the backups or the vault alone keep the rooms folder out`() {
        for (who in listOf(CarryWishes.PROTECT, CarryWishes.VAULT)) {
            val p = Phone(); p.wishes.set(who, true)
            assertEquals(who, Triple(true, null, "with/"), p.stands())
            // a no to sharing through a room changes nothing of that
            p.wishes.set(CarryWishes.PEOPLE, false); assertEquals(who, Triple(true, null, "with/"), p.stands())
            assertEquals(false, p.wishes.said(CarryWishes.PEOPLE))
        }
    }

    @Test fun `with both the door is whole, and Travel's forgetting keeps the rooms folder out again and leaves no no behind`() {
        val p = Phone(); p.wishes.set(CarryWishes.VAULT, true); p.wishes.set(CarryWishes.PEOPLE, true)
        assertEquals(Triple(true, null, null), p.stands())
        p.wishes.forget(CarryWishes.PEOPLE)
        assertNull("never asked, not a no", p.wishes.said(CarryWishes.PEOPLE))
        assertEquals(Triple(true, null, "with/"), p.stands())
        // the vault leaves too (Travel): closed
        p.wishes.set(CarryWishes.VAULT, false)
        assertFalse(p.door.on)
        // home again: the vault first, then the one press
        p.wishes.set(CarryWishes.VAULT, true); assertEquals(Triple(true, null, "with/"), p.stands())
        p.wishes.set(CarryWishes.PEOPLE, true); assertEquals(Triple(true, null, null), p.stands())
    }

    @Test fun `switching one off never stops another`() {
        val p = Phone(); for (w in listOf(CarryWishes.PROTECT, CarryWishes.VAULT, CarryWishes.PEOPLE)) p.wishes.set(w, true)
        p.wishes.set(CarryWishes.PROTECT, false); assertEquals(Triple(true, null, null), p.stands())
        p.wishes.set(CarryWishes.VAULT, false); assertEquals(Triple(true, "with/", null), p.stands())
        p.wishes.set(CarryWishes.PEOPLE, false); assertFalse(p.door.on)
    }

    @Test fun `an eusafe from before the vault could be carried, its door on for Protect, keeps Protect's wish and gains the keeping out`() {
        val p = Phone(doorOn = true); p.wishes.settle()
        assertEquals(true, p.wishes.said(CarryWishes.PROTECT))
        assertEquals(Triple(true, null, "with/"), p.stands())
        // and one whose door was on for the vault alone does not invent a wish of Protect's
        val v = Phone(true, CarryWishes.VAULT to true); v.wishes.settle()
        assertEquals(false, v.wishes.said(CarryWishes.PROTECT)); assertEquals(Triple(true, null, "with/"), v.stands())
    }

    @Test fun `a door that already stands right is not written again`() {
        val p = Phone(); p.wishes.set(CarryWishes.VAULT, true)
        val before = p.writes
        repeat(5) { p.wishes.settle(); p.wishes.set(CarryWishes.VAULT, true) }
        assertEquals(before, p.writes)
        assertTrue(p.door.on)
    }
}
