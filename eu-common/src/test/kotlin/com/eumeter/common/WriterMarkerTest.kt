package com.eumeter.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** One marker in the record's folder, by whatever name the phone's storage gave it ([WriterMarker]). */
class WriterMarkerTest {
    private val me = "3f1b2c4d-0000-4000-8000-00000000000a"; private val other = "3f1b2c4d-0000-4000-8000-00000000000b"

    /** The phone's own storage as Android has it: a text file gets ".txt" when its name does not say so, and a taken name a number. */
    private class Phone(val addsTxt: Boolean = true) : WriterMarker.Folder {
        val files = LinkedHashMap<String, String?>(); var made = 0
        override fun read(name: String) = files[name]
        override fun remove(name: String) { files.remove(name) }
        override fun create(name: String, text: String) {
            made++; val ext = if (addsTxt) ".txt" else ""
            files[generateSequence(0) { it + 1 }.map { if (it == 0) name + ext else "$name ($it)$ext" }.first { it !in files }] = text
        }
        fun backup(id: String) = WriterMarker.settle(files.keys.toList(), id, this)
    }

    @Test fun `ten backups leave one marker, whether the storage adds a name's end or not`() {
        for (adds in listOf(true, false)) { val f = Phone(adds); repeat(10) { f.backup(me) }; assertEquals(1, f.made); assertEquals(listOf(WriterMarker.NAME + if (adds) ".txt" else ""), f.files.keys.toList()) }
    }

    @Test fun `what years of backups left goes, but for one, and for anything that is not only an id`() {
        val f = Phone(); f.files["data.json"] = "{}"; repeat(40) { f.create(WriterMarker.NAME, me) }; f.made = 0
        f.files[".eumeter-writer (3).txt"] = "$me\nand a line somebody wrote"; f.files[".eumeter-writer (4).txt"] = null; f.files[".eumeter-writer (5).txt"] = ""; f.files[".eumeter-writer (6).txt"] = other + "\n"
        f.files["my .eumeter-writer.txt"] = me; f.files[".eumeter-writer.md"] = me
        f.backup(me)
        assertEquals(setOf("data.json", ".eumeter-writer.txt", ".eumeter-writer (3).txt", ".eumeter-writer (4).txt", ".eumeter-writer (5).txt", "my .eumeter-writer.txt", ".eumeter-writer.md"), f.files.keys)
        assertEquals(0, f.made)
    }

    @Test fun `the plain name is the one kept, and another device's id in it is left as it is`() {
        val f = Phone(); f.files[".eumeter-writer.txt"] = me; f.files[".eumeter-writer"] = other
        f.backup(me); assertEquals(mapOf<String, String?>(".eumeter-writer" to other), f.files)
        f.backup(me); assertEquals(mapOf<String, String?>(".eumeter-writer" to other), f.files)
    }

    @Test fun `a listing that missed the marker makes no second one`() {
        val f = Phone(); f.create(WriterMarker.NAME, me)
        WriterMarker.settle(listOf("data.json"), me, f) { f.files.keys }
        assertEquals(1, f.made)
    }

    @Test fun `either name is a marker's`() {
        for (n in listOf(".eumeter-writer", ".eumeter-writer.txt", ".eumeter-writer (12).txt", ".eumeter-writer.txt (1)", ".eumeter-writer (1)")) assertTrue(n, WriterMarker.isMarker(n))
        for (n in listOf(null, "", "eumeter-writer", ".eumeter-writer.json", ".eumeter-writer-old", ".eumeter-writer (x).txt")) assertFalse("$n", WriterMarker.isMarker(n))
    }
}
