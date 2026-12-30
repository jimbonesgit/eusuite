package com.eumeter.eureferences.desktop

import com.eumeter.common.FreshStart
import com.eumeter.eureferences.MadeUpZotero
import com.eumeter.eureferences.ZoteroFetch
import com.eumeter.eureferences.shared.*
import com.eumeter.eusync.core.CarryFolderTree
import com.eumeter.eusync.core.Digest
import com.eumeter.eusync.core.Endpoint
import com.eumeter.eusync.core.FileState
import com.eumeter.eusync.core.FileTree
import com.eumeter.eusync.core.RefsPass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Executor

/**
 * "Start again with an empty library" (Jim, 2026-12-30), on the real stores of made-up devices, with eusync's own pass
 * between them, one folder standing in for the Drive and a made-up Zotero: blank on every device, nothing old ever back,
 * and the same Zotero read again gives everything as on the first day.
 */
class StartAgainTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = Executor { it.run() }
    private val never = ZoteroFetch { throw AssertionError("asked $it") }
    private val home by lazy { File(tmp.root, "home").also { MadeUpZotero(it).build() } }
    private val drive by lazy { tmp.newFolder("drive") }

    private inner class Device(val name: String, val isPhone: Boolean) {
        val root: File = tmp.newFolder(name); val dir = File(root, "library"); val carryDir = if (isPhone) File(root, "carry") else File(dir, "carry")
        val state = HashMap<String, FileState>(); private val elsewhere = FileTree(File(root, "elsewhere").apply { mkdirs() })
        val side = object : Side {
            override val phone = isPhone; override val deviceName = name
            override fun pickFiles(title: String, several: Boolean, done: (List<File>) -> Unit) = done(emptyList())
            override fun saveFile(title: String, suggested: File, done: (File?) -> Unit) = done(null)
            override fun copy(plain: String, html: String?) {}
            override fun open(address: String) {}
            override fun worker(name: String) = now
            override val zoteroHome = if (isPhone) null else home
            override val pdfs = if (!isPhone) null else object : PdfDoor { override val carry get() = carryDir; override val keep get() = File(root, "pdf"); override fun ready(): String? = null; override var allowed = false }
        }
        lateinit var s: Store
        fun open(on: Boolean? = true): Device { s = Store(dir, side, now, now, never).also { it.next = { said -> open(null); s.chips.say(said) } }; if (on == true) s.carry(true); return this }
        fun pass(): Boolean { val o = RefsPass.run(CarryFolderTree(carryDir), emptyMap(), elsewhere, Folder(drive), state); o.books.pass.error?.let { throw it }; return o.books.moved }
        fun sync() { s.carryLook(); s.carryLook(); pass(); s.carryLook(); s.carryLook() }
        fun works() = s.rows.map { it.work.title }.sorted()
        fun folders() = s.arrangement.folders.map { s.arrangement.path(it.id).joinToString("/") }.sorted()
    }
    private class Folder(private val root: File) : Endpoint {
        override val rootRef = ""
        private fun f(ref: String) = if (ref.isEmpty()) root else File(root, ref)
        private fun ref(d: String, n: String) = if (d.isEmpty()) n else "$d/$n"
        override fun list(dirRef: String) = f(dirRef).listFiles().orEmpty().map { Endpoint.Entry(ref(dirRef, it.name), it.name, it.isDirectory, if (it.isDirectory) null else Digest.md5(it.readBytes())) }
        override fun download(ref: String) = f(ref).readBytes()
        override fun uploadNew(dirRef: String, name: String, bytes: ByteArray): Pair<String, String?> { f(ref(dirRef, name)).writeBytes(bytes); return ref(dirRef, name) to Digest.md5(bytes) }
        override fun uploadUpdate(ref: String, bytes: ByteArray): String? { f(ref).writeBytes(bytes); return Digest.md5(bytes) }
        override fun createDir(parentRef: String, name: String) = ref(parentRef, name).also { f(it).mkdirs() }
        override fun delete(ref: String) { f(ref).delete() }
    }
    private fun rounds(vararg d: Device, n: Int = 4) = repeat(n) { d.forEach { it.sync() } }
    private fun ids(d: Device, vararg t: String) = d.s.rows.filter { it.work.title in t }.map { it.id }.toSet()

    /** The library read from Zotero on the computer, on the phone too, and one work removed for good on the phone. */
    private fun first(c: Device, p: Device): Pair<List<String>, List<String>> {
        c.open(); c.s.readZotero(); p.open(); rounds(c, p)
        assertEquals(10, c.works().size); assertEquals(c.works(), p.works()); val was = c.works() to c.folders()
        val gone = p.s.rows.first { it.work.title == "Tidal memory in estuarine sediments" }.id
        p.s.remove(setOf(gone)); p.s.emptyBin(); p.s.newTag(p, "old tag"); rounds(c, p)
        assertEquals(9, c.works().size); assertEquals(9, p.works().size)
        return was
    }
    private fun Store.newTag(d: Device, t: String) = tag(setOf(d.s.rows.first().id), t)
    private fun asOnTheFirstDay(was: Pair<List<String>, List<String>>, c: Device, vararg all: Device) {
        c.s.readZotero(); rounds(*all)
        for (d in all) { assertEquals(d.name, was.first, d.works()); assertEquals(d.name, was.second, d.folders()); assertTrue(d.name, d.s.rows.none { r -> r.about.tags.any { it.name == "old tag" } }) }
    }
    private fun blank(d: Device) { assertEquals(d.name, emptyList<String>(), d.works()); assertEquals(d.name, emptyList<String>(), d.folders()); assertTrue(d.name, d.s.bin.isEmpty()) }

    @Test fun `blank on both, and the same Zotero gives everything again`() {
        val c = Device("Computer", false); val p = Device("Phone", true); val was = first(c, p)
        val zotero = File(home, "Zotero").walkTopDown().filter { it.isFile }.map { "$it ${it.length()} ${it.lastModified()}" }.toList()
        File(p.root, "pdf").mkdirs(); File(p.root, "pdf/0123456789abcdef0123456789abcdef.pdf").writeText("a pdf")
        c.s.startAgain(); blank(c); assertTrue(c.s.carrying)
        assertTrue(File(c.s.asides.single(), "library.json").readText().contains("The slow archive"))
        assertTrue(c.s.chips.notes.any { it.text == "Your library is empty here, and will be on your other devices" })
        rounds(c, p); blank(c); blank(p); assertTrue(File(p.s.asides.single(), "PDFs/0123456789abcdef0123456789abcdef.pdf").isFile)
        assertTrue("the carried folder holds nothing of before", File(drive, "eusuite/eureferences").walk().filter { it.isFile }.none { "The slow archive" in it.readText() })
        c.open(null); blank(c); assertTrue("Zotero is not read by itself", c.s.zoteroReadAt.isEmpty())
        c.pass(); p.pass(); c.pass(); assertFalse(p.pass() || c.pass())
        asOnTheFirstDay(was, c, c, p)
        assertEquals("Zotero's folder is only read", zotero, File(home, "Zotero").walkTopDown().filter { it.isFile }.map { "$it ${it.length()} ${it.lastModified()}" }.toList())
        // an ordinary library: a change goes over; and begun again a second time, on the phone
        p.s.tag(setOf(p.s.rows.first().id), "new"); rounds(c, p); assertEquals(1, c.s.rows.count { r -> r.about.tags.any { it.name == "new" } })
        p.s.startAgain(); rounds(p, c); blank(p); blank(c); assertEquals(2, c.s.asides.size); asOnTheFirstDay(was, c, c, p)
    }

    @Test fun `a device that was away comes back blank and refills nobody`() {
        val c = Device("Computer", false); val p = Device("Phone", true); val t = Device("Tablet", true); val was = first(c, p); t.open(); rounds(c, p, t); assertEquals(9, t.works().size)
        t.s.tag(setOf(t.s.rows.first().id), "old tag"); t.s.fromText("@book{x, title={Made while away}, author={Roe, Ann}, year={2001}}"); t.s.brought = null; t.s.carryLook(); assertEquals(10, t.works().size)
        c.s.startAgain(); rounds(c, p); asOnTheFirstDay(was, c, c, p)
        rounds(t, c, p)
        for (d in listOf(c, p, t)) { assertEquals(d.name, was.first, d.works()); assertTrue(d.s.rows.none { r -> r.about.tags.any { it.name == "old tag" } }) }
        assertTrue(File(t.s.asides.single(), "library.json").readText().contains("Made while away"))
    }

    @Test fun `a device that is writing or reading waits, and one that first carries afterwards keeps its library`() {
        val c = Device("Computer", false); val p = Device("Phone", true); first(c, p); c.s.pasted = "half a list"
        p.s.startAgain(); rounds(p, c); assertEquals("not under what is half written", 9, c.works().size); blank(p)
        c.s.pasted = ""; rounds(c, p); blank(c); Thread.sleep(5)
        val t = Device("Tablet", true).open(false); t.s.fromText("@book{x, title={Mine}, author={Roe, Ann}, year={2001}}"); t.s.brought = null; t.s.carry(true)
        rounds(t, c, p); for (d in listOf(t, c, p)) assertEquals(d.name, listOf("Mine"), d.works()); assertTrue(t.s.asides.isEmpty())
    }

    @Test fun `with nothing carried only this device is blank, and a stop in the middle is finished at the next start`() {
        val c = Device("Computer", false).open(false); c.s.readZotero(); val was = c.works() to c.folders(); assertEquals(10, was.first.size)
        c.s.startAgain(); blank(c); assertFalse(File(c.carryDir, "fresh").exists()); asOnTheFirstDay(was, c, c)
        StartAgain.ask(File(c.dir, "settings.json"), ""); val into = File(c.dir, "Set aside 2026-12-30x"); into.mkdirs()
        File(c.dir, "settings.json").let { f -> f.writeText(f.readText().trimEnd().removeSuffix("}") + ", \"again-into\": \"${into.name}\"}") }; File(c.dir, "library.json").renameTo(File(into, "library.json"))
        c.open(null); blank(c); assertTrue(File(into, "arrangement.json").isFile); asOnTheFirstDay(was, c, c)
    }

    /** An eureferences from before this reads and writes the files of `log/` itself, and no folder in it. */
    @Test fun `an older eureferences on another device loses nothing and gives nothing`() {
        val c = Device("Computer", false); val p = Device("Phone", true); val was = first(c, p)
        c.s.startAgain(); c.sync()
        fun lines() = File(p.carryDir, "log").listFiles()!!.filter { it.isFile }.associate { it.name to it.readText() }
        val had = lines(); assertTrue(had.values.any { "The slow archive" in it }); repeat(3) { p.pass(); c.sync() }
        assertEquals("nothing was emptied under it", had, lines()); blank(c); assertEquals(9, p.works().size)
        val own = File(p.carryDir, "log").listFiles()!!.first { it.isFile && it.name.startsWith(StartAgain.carried(p.dir)!!.first) }; own.appendText(own.readLines().last() + "\n")
        repeat(2) { p.pass(); c.sync() }; blank(c); c.pass(); p.pass(); assertFalse("nothing goes round and round", c.pass() || p.pass())
        asOnTheFirstDay(was, c, c); assertEquals(9, p.works().size)
        rounds(p, c); assertEquals(was.first, p.works())
    }

    @Test fun `it is pressed once in Settings and asked once`() {
        val c = Device("Computer", false).open(false); c.s.readZotero(); c.s.brought = null; val before = c.s
        Screen(c.s, 1280, 2000).use {
            pump(); press("Quick settings"); pump(); press("Open settings"); pump(); press("Your library"); pump()
            assertTrue("${words().map { it.first }}", has("Start again with an empty library")); press("Start again with an empty library"); pump()
            assertTrue(has("Start again with an empty library?")); shot("70-start-again"); press("Cancel"); pump(); assertEquals(10, c.works().size)
            press("Start again with an empty library"); pump(); press("Start again", 1); pump()
        }
        assertNotEquals(before, c.s); blank(c)
    }
}
