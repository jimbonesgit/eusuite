package com.eumeter.eureferences.desktop

import androidx.compose.ui.graphics.toComposeImageBitmap
import com.eumeter.eureferences.ZoteroFetch
import com.eumeter.eureferences.shared.PdfDoor
import com.eumeter.eureferences.shared.Side
import com.eumeter.eureferences.shared.Store
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Executor

/**
 * The same library on a computer and a phone, on their screens (docs/EUREFERENCES.md "The same library on every
 * device"). Two windows with a folder each; a few lines stand in for eusync and copy each one's own files to the other.
 * Made-up works; nothing is fetched and eusync is never started.
 */
class CarryTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = Executor { it.run() }
    private val never = ZoteroFetch { throw AssertionError("asked $it") }
    private val bib = "@article{okafor2019, author = {Okafor, Jane A.}, title = {Tidal memory in estuarine sediments}, journal = {Journal of Coastal Studies}, year = {2019}}\n@book{berg2014, author = {Berg, Ada}, title = {Mud}, year = {2014}}"
    private open inner class Desk : Side {
        override fun pickFiles(title: String, several: Boolean, done: (List<File>) -> Unit) = done(emptyList())
        override fun saveFile(title: String, suggested: File, done: (File?) -> Unit) = done(null)
        override fun copy(plain: String, html: String?) {}
        override fun open(address: String) {}
        override fun picture(bytes: ByteArray) = org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
        override fun worker(name: String) = now
    }
    /** A phone: its carry folder is the one eusync is let into, and eusync says what it can do. */
    private inner class Phone(val carryDir: File, var eusync: String? = null) : Desk() {
        override val phone = true
        override val deviceName = "Phone (made up)"
        var pokes = 0
        override val pdfs = object : PdfDoor {
            override val carry get() = carryDir
            override val keep get() = File(carryDir.parentFile, "pdf")
            override fun ready(): String? = null
            override fun libraryReady(): String? = eusync
            override var allowed = false
            override fun poke() { pokes++ }
        }
    }
    private fun carry(a: File, b: File) { for ((from, to) in listOf(a to b, b to a)) File(from, "log").listFiles().orEmpty().forEach { f -> File(to, "log/${f.name}").let { t -> if (!t.exists() || t.length() < f.length()) f.copyTo(t, overwrite = true) } } }

    @Test fun `switched on on both, a change on one is on the other, and the page says who has what`() {
        val cDir = File(tmp.root, "computer"); val pDir = File(tmp.root, "phone/library"); val pCarry = File(tmp.root, "phone/carry")
        val c = Store(cDir, Desk(), now, now, never); val phone = Phone(pCarry, "This eusync cannot carry the library yet. Update eusync, then turn this on again."); val p = Store(pDir, phone, now, now, never)
        c.fromText(bib); c.brought = null
        assertFalse("off until the person says so", c.carrying); assertFalse(File(cDir, "carry/log").exists())
        c.carry(true); assertTrue(c.carrying); assertTrue("the computer wrote its library for the others", File(cDir, "carry/log").list()!!.isNotEmpty())
        // an eusync that cannot carry it is said, and nothing is switched on
        p.carry(true); assertFalse(p.carrying); assertEquals("This eusync cannot carry the library yet. Update eusync, then turn this on again.", p.carrySaid); assertFalse(phone.pdfs.allowed)
        phone.eusync = null; p.carry(true); assertTrue(p.carrying); assertTrue("eusync is let into the folder", phone.pdfs.allowed)
        carry(File(cDir, "carry"), pCarry); p.carryLook()
        assertEquals(listOf("Mud", "Tidal memory in estuarine sediments"), p.rows.map { it.work.title }.sorted())
        carry(File(cDir, "carry"), pCarry); c.carryLook()
        assertEquals(listOf("Phone (made up)"), c.carryDevices.map { it.name }); assertEquals(0, c.carryDevices.single().waiting)
        // a tag on the phone, a note on the computer
        val id = p.rows.first { it.work.title == "Mud" }.id
        p.tag(setOf(id), "wet"); c.note(id, null, "Ask about the cores")
        assertEquals("not yet carried: the phone has not said it has it", 1, c.also { it.carryLook() }.carryDevices.single().waiting)
        carry(File(cDir, "carry"), pCarry); p.carryLook(); c.carryLook(); carry(File(cDir, "carry"), pCarry); p.carryLook(); c.carryLook()
        assertEquals(listOf("wet"), c.row(id)!!.about.tags.map { it.name }); assertEquals(listOf("Ask about the cores"), p.row(id)!!.about.notes.map { it.text })
        assertEquals(0, c.carryDevices.single().waiting); assertTrue(c.carryNews!!.lines.joinToString(), "1 work changed on Phone (made up)." in c.carryNews!!.lines)
        // the same field changed on both before either knew: shown on both, settled on one for both
        // (the later of the two is kept, by the millisecond; two changes in the SAME millisecond are settled by the devices' names, which are
        // drawn by chance, so this test once in a while kept the computer's: the phone's change is made plainly later)
        c.keep(id, c.row(id)!!.work.copy(title = "Mud, second edition")) {}; Thread.sleep(8); p.keep(id, p.row(id)!!.work.copy(title = "Mud and silt")) {}
        repeat(2) { carry(File(cDir, "carry"), pCarry); p.carryLook(); c.carryLook() }
        assertEquals("Mud and silt", c.row(id)!!.work.title); assertEquals(1, c.carryDiffers.size); assertEquals(1, p.carryDiffers.size)
        Screen(c, 1280, 900).use {
            pump(); press("Quick settings"); pump(); press("Open settings"); pump(); press("Your library"); pump()
            assertTrue(has("The same library on your devices")); assertTrue("${words().map { it.first }}", has("1 field stands one way and was another"))
            assertTrue(words().any { it.first.startsWith("Phone (made up): has everything you changed here.") }); shot("65-carry")
        }
        c.settle(c.carryDiffers, true)
        repeat(2) { carry(File(cDir, "carry"), pCarry); p.carryLook(); c.carryLook() }
        assertEquals("Mud, second edition", p.row(id)!!.work.title); assertTrue(c.carryDiffers.isEmpty() && p.carryDiffers.isEmpty())
        // switched off: nothing more is written, and the library stays as it is
        val n = File(cDir, "carry/log").listFiles()!!.sumOf { it.length() }
        c.carry(false); c.note(id, null, "Not carried"); c.carryLook(); assertEquals(n, File(cDir, "carry/log").listFiles()!!.sumOf { it.length() }); assertEquals(2, c.rows.size)
    }

    @Test fun `the first page of a phone says nothing of an eusync that is not there or does not answer, and Bring in says why`() {
        val why = "eusync did not answer. Open it once, then turn this on again."
        val p = Store(File(tmp.root, "phone/library"), Phone(File(tmp.root, "phone/carry"), why), now, now, never)
        Screen(p, 420, 900).use {
            pump(); assertTrue("${words().map { it.first }}", has("Bring in your library")); assertFalse("nobody asked for eusync yet", has(why))
            press("Bring in your library"); pump(); assertTrue("${words().map { it.first }}", has(why))
        }
    }

    @Test fun `a device no longer used is forgotten from the page, nothing of the library changes, and it is back when it is used again`() {
        val cDir = File(tmp.root, "computer"); val pDir = File(tmp.root, "phone/library"); val pCarry = File(tmp.root, "phone/carry")
        val c = Store(cDir, Desk(), now, now, never); val p = Store(pDir, Phone(pCarry), now, now, never)
        fun round() = repeat(2) { carry(File(cDir, "carry"), pCarry); p.carryLook(); c.carryLook() }
        c.fromText(bib); c.brought = null; c.carry(true); p.carry(true); round()
        val id = p.rows.first { it.work.title == "Mud" }.id
        p.tag(setOf(id), "wet"); round()
        assertEquals(listOf("Phone (made up)"), c.carryDevices.map { it.name }); assertEquals(listOf("wet"), c.row(id)!!.about.tags.map { it.name })
        val before = c.rows.map { it.work.title to it.about.tags.map { t -> t.name } }
        Screen(c, 1280, 900).use {
            pump(); press("Quick settings"); pump(); press("Open settings"); pump(); press("Your library"); pump()
            assertTrue("${words().map { it.first }}", has("Forget this device"))
            press("Forget this device"); pump()
            // asked once, in words that say what it does and what it does not
            assertTrue(has("Forget Phone (made up)?"))
            val said = words().map { it.first }.first { it.startsWith("For a device you no longer use.") }
            assertTrue(said, "Nothing in your library changes" in said && "comes back to the list by itself" in said && "not yet sent comes with it" in said)
            shot("66-forget")
            press("Cancel"); pump(); assertEquals("Cancel forgets nobody", listOf("Phone (made up)"), c.carryDevices.map { it.name })
            press("Forget this device"); pump(); press("Forget"); pump()
            assertTrue(c.carryDevices.isEmpty()); assertFalse(has("Forget this device"))
            assertTrue("${words().map { it.first }}", words().any { it.first.startsWith("No other device carries this library yet.") })
        }
        assertEquals("the library is as it was, the phone's tag too", before, c.rows.map { it.work.title to it.about.tags.map { t -> t.name } })
        c.carryLook(); assertTrue("still forgotten at the next look", c.carryDevices.isEmpty())
        // the computer goes on, and the phone is not waited for
        c.note(id, null, "Ask about the cores"); c.carryLook(); assertTrue(c.carryDevices.isEmpty())
        // the phone is used again: it takes what the computer did, is told, and is back on the computer's list
        round()
        assertEquals(listOf("Ask about the cores"), p.row(id)!!.about.notes.map { it.text })
        assertTrue(p.carryNews!!.lines.joinToString(), p.carryNews!!.lines.any { it.startsWith("This device had been taken off the list of devices on") })
        assertEquals(listOf("Phone (made up)"), c.carryDevices.map { it.name }); assertEquals(0, c.carryDevices.single().waiting)
    }
}
