package com.eumeter.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** What a name from outside may be ([CarryNames]), and an app's door against it ([CarryDoor]; docs/EUSYNC_SPEC.md §17). */
class CarryNamesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val h = "0123456789abcdef0123456789abcdef"

    @Test fun `a carried file's name is a plain path, and every name the family writes is one`() {
        for (p in listOf("eulock.json", "vault/a.eulock", "vault/a.eulock.0002", "files/$h.eufile.0001", "files/$h.00000", "backups/README.txt", "with/$h/room.json", "notes/ab_c-1.000.jsonl",
            "log/abcd2345.00001.jsonl", "threads/x.jsonl", "eulock.json.conflict-2", "Ünïcode/日本.jsonl", "a b/c d")) assertTrue(p, CarryNames.carried(p))
        for (p in listOf("", "/a", "a/", "a//b", "..", "../a", "a/../b", "a/./b", ".", ".lent", ".want", "with/.on", "a/.lent", ".x/a", "a.part", "a.part/b", ".a.part", "a\\b", "..\\a", "a\tb", "a\nb", "a\u0000", "n".repeat(300), "é".repeat(130)))
            assertFalse(p, CarryNames.carried(p))
        // a record is the person's own folder: what is asked of it is that nothing steps out
        for (p in listOf(".obsidian/x", "a\\b", "home/A note.md")) assertTrue(p, CarryNames.stays(p))
        for (p in listOf("", "/a", "../a", "a/../../b", "a//b", ".", "a\u0000")) assertFalse(p, CarryNames.stays(p))
        assertEquals("0123abcd", CarryNames.word("0123abcd")); for (w in listOf(null, "", "a/b", "..", "a.b", "a b")) assertNull(w, CarryNames.word(w))
    }

    @Test fun `a door takes, reads, lists and deletes no name that is the app's own word`() {
        val root = tmp.newFolder("carry"); File(root, "with").mkdirs(); File(root, "with/.on").writeText("on"); File(root, ".want").writeText("w"); File(root, "a.jsonl").writeText("{}")
        val d = CarryDoor(root, on = true)
        assertEquals(setOf("a.jsonl"), CarryDoor.parse(d.list()!!.files, d.list()!!.lent).keys)
        for (n in listOf(".lent", "with/.on", ".want", "x/.lent", "a.part", ".x/y")) { assertFalse(n, d.write(n, "x".toByteArray())); assertNull(n, d.read(n)); d.delete(n) }
        assertEquals("on", File(root, "with/.on").readText()); assertEquals("w", File(root, ".want").readText()); assertFalse(File(root, ".lent").exists())
    }

    @Test fun `eubooks' door on a phone reads out of its library and nothing else of the app's private files`() {
        val files = tmp.newFolder("files"); val root = File(files, "carry").apply { mkdirs() }; val books = File(files, "books").apply { mkdirs() }
        val book = File(books, "x.epub").apply { writeBytes(ByteArray(700_000) { it.toByte() }) }; val prefs = File(files, "keys.xml").apply { writeText("made up") }
        val list = "files/$h\t${book.length()}\t0\t${book.path}\nfiles/${"1".repeat(32)}\t${prefs.length()}\t0\t${prefs.path}\nfiles/${"2".repeat(32)}\t9223372036854775807\t1\t\n"
        File(root, ".lent").writeText(list)
        val d = CarryDoor(root, on = true, lends = CarryLent.From.onPhone("com.eumeter.eubooks", files))
        assertNull(d.read("files/${"1".repeat(32)}.00000"))
        assertEquals(setOf("files/$h.00000", "files/$h.00001"), CarryDoor.parse(d.list()!!.files, d.list()!!.lent).keys)
        assertEquals(book.length().toInt(), d.read("files/$h.00000")!!.size + d.read("files/$h.00001")!!.size)
        assertEquals("only the app's own line is left", listOf("files/$h"), CarryLent.read(root).map { it.path })
        // any other app lends nothing on a phone
        File(root, ".lent").writeText(list)
        for (p in listOf("com.eumeter.keys", "com.eumeter.eureferences", "com.eumeter.euweather")) { val o = CarryDoor(root, on = true, lends = CarryLent.From.onPhone(p, files)); assertNull(o.read("files/$h.00000")); assertNull(o.list()!!.lent); File(root, ".lent").writeText(list) }
        assertEquals("made up", prefs.readText())
    }
}
