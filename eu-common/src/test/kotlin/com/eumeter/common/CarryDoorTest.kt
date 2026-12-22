package com.eumeter.common

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * THE PHONE'S CARRY DOOR, its four answers run on real files ([CarryDoor]; docs/EUSAFE.md §14.31). eusafe's folder
 * holds three things with a switch each: the sealed backups, the vault, and what is shared through rooms (`with/`).
 */
class CarryDoorTest {
    @get:Rule val tmp = TemporaryFolder()
    private val room = "with/0123456789abcdef01234567"

    private fun folder(): File = tmp.newFolder().also { r ->
        for (p in listOf("eulock.json", "vault/a.eulock", "backups/one.eubak", "$room/room.json", "$room/c1/d1.eushare"))
            File(r, p).apply { parentFile.mkdirs() }.writeText("made-up $p")
    }
    private fun names(d: CarryDoor) = CarryDoor.parse(d.list()!!.files, d.list()!!.lent).keys

    @Test fun `a door that is off answers nothing and offers nothing`() {
        val d = CarryDoor(folder(), on = false)
        assertEquals(emptyList<String>(), d.offers())
        assertNull(d.list()); assertNull(d.read("eulock.json"))
        assertFalse(d.write("x", byteArrayOf(1))); assertFalse(d.delete("eulock.json"))
        assertTrue("nothing was deleted", File(d.root, "eulock.json").isFile)
    }

    @Test fun `a whole door shows, reads, writes and deletes everything, and never outside the folder`() {
        val d = CarryDoor(folder(), on = true)
        assertEquals(CarryDoor.METHODS, d.offers())
        assertTrue(CarryDoor.whole(d.offers())); assertTrue(CarryDoor.carries(d.offers(), "with/"))
        assertEquals(setOf("eulock.json", "vault/a.eulock", "backups/one.eubak", "$room/room.json", "$room/c1/d1.eushare"), names(d))
        assertArrayEquals("made-up eulock.json".toByteArray(), d.read("eulock.json"))
        assertTrue(d.write("$room/c1/d2.eushare", "new".toByteArray())); assertEquals("new", File(d.root, "$room/c1/d2.eushare").readText())
        assertTrue(d.delete("$room/c1/d2.eushare")); assertFalse(File(d.root, "$room/c1/d2.eushare").exists())
        for (bad in listOf("../outside", "/etc/passwd", "vault/../../outside", "", "a//b")) {
            assertFalse(bad, d.write(bad, byteArrayOf(1))); assertNull(bad, d.read(bad))
        }
        assertFalse("more than a call carries", d.write("big", ByteArray(CarryDoor.MAX_BYTES + 1)))
        assertFalse(d.write("nothing", null))
    }

    @Test fun `a door kept out of the rooms folder says so, and shows, reads, writes and deletes nothing of it`() {
        val d = CarryDoor(folder(), on = true, without = "with/")
        assertEquals(CarryDoor.METHODS + "carryNot:with/", d.offers())
        assertTrue("the vault and the backups pass", CarryDoor.whole(d.offers()))
        assertFalse("eusync runs no pass for the rooms", CarryDoor.carries(d.offers(), "with/"))
        assertEquals(setOf("eulock.json", "vault/a.eulock", "backups/one.eubak"), names(d))
        assertNull(d.read("$room/room.json"))
        assertFalse(d.write("$room/room.json", "{}".toByteArray())); assertEquals("made-up $room/room.json", File(d.root, "$room/room.json").readText())
        assertFalse(d.write("with/new/room.json", "{}".toByteArray())); assertFalse(File(d.root, "with/new").exists())
        assertFalse(d.delete("$room/c1/d1.eushare")); assertTrue(File(d.root, "$room/c1/d1.eushare").isFile)
        assertTrue(d.write("vault/b.eulock", "v".toByteArray()))
    }

    @Test fun `a door narrowed to the rooms folder shows only that, and the vault does not pass`() {
        val d = CarryDoor(folder(), on = true, only = "with/")
        assertEquals(CarryDoor.METHODS + "carryOnly:with/", d.offers())
        assertFalse(CarryDoor.whole(d.offers())); assertTrue(CarryDoor.carries(d.offers(), "with/"))
        assertEquals(setOf("$room/room.json", "$room/c1/d1.eushare"), names(d))
        assertNull(d.read("eulock.json")); assertFalse(d.write("vault/b.eulock", "v".toByteArray())); assertFalse(d.delete("eulock.json"))
        assertTrue(File(d.root, "eulock.json").isFile)
        assertArrayEquals("made-up $room/room.json".toByteArray(), d.read("$room/room.json"))
    }

    @Test fun `a hello without the carry methods carries nothing`() {
        assertFalse(CarryDoor.whole(emptyList())); assertFalse(CarryDoor.carries(emptyList(), "with/"))
        assertFalse(CarryDoor.carries(listOf("switches"), "with/"))
    }
}
