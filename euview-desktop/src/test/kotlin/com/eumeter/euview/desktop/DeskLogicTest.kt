package com.eumeter.euview.desktop

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.json.JSONObject
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DeskLogicTest {
    private val tmp: File = Files.createTempDirectory("euview-test").toFile()

    // ── the command line ────────────────────────────────────────────────────

    @Test fun argsArePathsLinksAndFlags() {
        File(tmp, "sub").mkdirs()
        val ask = OpenArgs.parse(arrayOf("a.md", "--edit", "-Dsomething", "/abs/b c.png", "file:///home/x/d%20e.txt", "https://example.org/x.pdf", "sub", "a.md"), cwd = tmp)
        assertEquals(listOf(File(tmp, "a.md").path, "/abs/b c.png", "/home/x/d e.txt"), ask.files.map { it.path })   // in the order named, once each
        assertEquals(listOf(File(tmp, "sub").path), ask.folders.map { it.path })
        assertTrue(ask.edit)
    }

    @Test fun afterTwoDashesEverythingIsAFile() {
        val ask = OpenArgs.parse(arrayOf("--", "-notes.txt", "--edit"), cwd = tmp)
        assertEquals(listOf("-notes.txt", "--edit"), ask.files.map { it.name })
        assertFalse(ask.edit)
    }

    @Test fun relativePathsAreNormalised() {
        assertEquals(File(tmp, "x.txt").path, OpenArgs.fileOf("./y/../x.txt", tmp)!!.path)
        assertNull(OpenArgs.fileOf("eu://eufiles/folder/x", tmp))
    }

    @Test fun aFamilyLinkNamesAFile() {
        val link = com.eumeter.common.EuLink("euview", "file", "/home/x/my notes.md").format()
        assertEquals(listOf("/home/x/my notes.md"), OpenArgs.parse(arrayOf("--link=$link"), cwd = tmp).files.map { it.path })
        assertEquals(listOf("/home/x/my notes.md"), OpenArgs.parse(arrayOf(link), cwd = tmp).files.map { it.path })
        assertEquals(listOf("/home/x/my notes.md"), OpenArgs.handed(org.json.JSONObject().put("op", "open").put("link", link)).files.map { it.path })
        assertNull(OpenArgs.linkedFile("eu://eufiles/folder/x"))
    }

    @Test fun aSecondLaunchHandsItsFilesOver() {
        val none = OpenArgs.handOver(OpenAsk(emptyList(), emptyList(), false))
        assertEquals("show", none.single().getString("op"))
        val files = (1..40).map { File("/home/someone/a-rather-long-folder-name/file-$it.txt") }
        val asks = OpenArgs.handOver(OpenAsk(files, emptyList(), true), maxChars = 600)
        assertTrue(asks.size > 1)                                          // too many for one line: several asks
        assertTrue(asks.all { it.toString().length < 1200 && it.getString("op") == OpenArgs.OP_OPEN })
        val back = asks.flatMap { OpenArgs.handed(it).files }
        assertEquals(files, back)                                          // nothing lost, order kept
        assertTrue(OpenArgs.handed(asks.first()).edit)
    }

    /** The launcher that starts no Java (eu-open) sends the family's plain ask; it opens what a second start would have. */
    @Test fun theQuickLaunchersAskOpensTheSameFiles() {
        val a = File(tmp, "a.md").apply { writeText("a") }
        val sub = File(tmp, "sub").apply { mkdirs() }
        val ask = org.json.JSONObject().put("op", "open").put("path", a.path).put("paths", org.json.JSONArray(listOf(
            a.path, File(tmp, "sub/../a.md").path, sub.path, File(tmp, "not there.txt").path, File(tmp, "https:/example.org/x").path)))
        val got = OpenArgs.handed(ask)
        assertEquals(listOf(a.path, File(tmp, "not there.txt").path), got.files.map { it.path })   // twice named once; a web link left out
        assertEquals(listOf(sub.path), got.folders.map { it.path })
        assertEquals(false, got.edit)
        // what a second start would have opened from the same words
        val second = OpenArgs.parse(arrayOf(a.path, "sub/../a.md", "sub", "not there.txt", "https://example.org/x"), cwd = tmp)
        assertEquals(second.files, got.files); assertEquals(second.folders, got.folders)
        // one path alone, as an older launcher would send it
        assertEquals(listOf(a.path), OpenArgs.handed(org.json.JSONObject().put("op", "open").put("path", a.path)).files.map { it.path })
    }

    // ── recents ─────────────────────────────────────────────────────────────

    private fun r(path: String, at: Long) = DeskRecent(path, File(path).name, 10, at)

    @Test fun recentsAreMostRecentFirstNeverByName() {
        var list = emptyList<DeskRecent>()
        list = RecentRules.add(list, r("/d/zebra.txt", 1))
        list = RecentRules.add(list, r("/d/apple.txt", 2))
        list = RecentRules.add(list, r("/d/mango.txt", 3))
        assertEquals(listOf("mango.txt", "apple.txt", "zebra.txt"), list.map { it.name })
        // opened again: to the front, once
        list = RecentRules.add(list, r("/d/zebra.txt", 4))
        assertEquals(listOf("zebra.txt", "mango.txt", "apple.txt"), list.map { it.name })
        assertEquals(2, RecentRules.add(list, r("/d/new.txt", 5), cap = 2).size)
    }

    @Test fun searchKeepsTheOrderAndReadsNameAndFolder() {
        val list = listOf(r("/home/a/Reports/q3 notes.md", 3), r("/home/a/Photos/beach.jpg", 2), r("/home/a/Reports/q2.md", 1))
        assertEquals(list, RecentRules.search(list, "  "))
        assertEquals(listOf("q3 notes.md", "q2.md"), RecentRules.search(list, "reports").map { it.name })
        assertEquals(listOf("q3 notes.md"), RecentRules.search(list, "NOTES q3").map { it.name })
        assertTrue(RecentRules.search(list, "nothing-like-this").isEmpty())
    }

    @Test fun recentsSurviveTheDiskAndADamagedFile() {
        val store = RecentStore(File(tmp, "data/recents.json"))
        assertTrue(store.load().isEmpty())
        val list = listOf(r("/x/ü \"quoted\".txt", 5), DeskRecent("/x/b", "b", null, 4))
        store.save(list)
        assertEquals(list, store.load())
        File(tmp, "data/recents.json").writeText("{not json")
        assertTrue(store.load().isEmpty())
        assertTrue(RecentRules.decode("[{\"name\":\"no path\"},7]").isEmpty())
    }

    @Test fun whenARowWasOpened() {
        val zone = java.time.ZoneId.of("UTC")
        val now = java.time.ZonedDateTime.of(2026, 11, 22, 15, 0, 0, 0, zone).toInstant().toEpochMilli()
        val h = 3600_000L
        assertEquals("Today 14:00", RecentRules.whenLabel(now - h, now, zone))
        assertEquals("Yesterday 23:00", RecentRules.whenLabel(now - 16 * h, now, zone))
        assertEquals("2026/11/12", RecentRules.whenLabel(now - 10 * 24 * h, now, zone))
    }

    // ── the folder's pictures ───────────────────────────────────────────────

    @Test fun siblingsAreThePicturesNewestFirst() {
        val dir = File(tmp, "pics").apply { mkdirs() }
        fun make(name: String, at: Long) = File(dir, name).apply { writeText("x"); setLastModified(at) }
        val old = make("old.jpg", 1_000_000); val mid = make("mid.PNG", 2_000_000); val new = make("new.webp", 3_000_000)
        make("notes.txt", 4_000_000); make("drawing.svg", 5_000_000); File(dir, "folder.jpg").mkdirs()
        val list = FolderWalk.siblings(mid)!!
        assertEquals(listOf(new, mid, old), list)
        assertEquals("2 / 3", FolderWalk.place(list, mid))
        assertEquals(old, FolderWalk.step(list, mid, forward = true))
        assertEquals(new, FolderWalk.step(list, mid, forward = false))
        assertNull(FolderWalk.step(list, old, forward = true))             // the walk stops at the end
        assertNull(FolderWalk.step(list, new, forward = false))
        assertNull(FolderWalk.step(list, File(dir, "elsewhere.jpg"), forward = true))
        // one picture alone has nothing to walk to
        val alone = File(tmp, "alone").apply { mkdirs() }
        assertNull(FolderWalk.siblings(File(alone, "only.jpg").apply { writeText("x") }))
    }

    @Test fun sameMomentIsOrderedByNameAndDeletingMovesOn() {
        assertEquals(listOf("a", "B", "c"), FolderWalk.order(listOf(Triple("c", 5L, "c"), Triple("a", 5L, "a"), Triple("B", 5L, "B"))))
        val list = listOf(File("/p/1.jpg"), File("/p/2.jpg"), File("/p/3.jpg"))
        assertEquals(File("/p/3.jpg"), FolderWalk.afterRemoving(list, File("/p/2.jpg")))   // the one that took its place
        assertEquals(File("/p/2.jpg"), FolderWalk.afterRemoving(list, File("/p/3.jpg")))   // at the end: the one before
        assertNull(FolderWalk.afterRemoving(listOf(File("/p/1.jpg")), File("/p/1.jpg")))
    }

    // ── parked drafts ───────────────────────────────────────────────────────

    @Test fun aDraftIsParkedInTheDataFolderAndComesBack() {
        val dir = File(tmp, "share/euview/drafts")
        val store = DeskDraftStore(dir)
        assertNull(store.load("/home/a/notes.md", "text"))
        assertTrue(store.park("/home/a/notes.md", "text", "typed".toByteArray()))
        assertArrayEquals("typed".toByteArray(), store.load("/home/a/notes.md", "text"))
        // per file and per kind of work; the person's file name never shows in the folder
        assertNull(store.load("/home/a/other.md", "text"))
        assertNull(store.load("/home/a/notes.md", "docx"))
        assertTrue(dir.list()!!.none { it.contains("notes") })
        // a later park replaces it whole; no half-written file is left beside it
        assertTrue(store.park("/home/a/notes.md", "text", "typed more".toByteArray()))
        assertEquals("typed more", String(store.load("/home/a/notes.md", "text")!!))
        assertEquals(1, dir.list()!!.size)
        // saved or discarded: nothing is offered back
        assertTrue(store.park("/home/a/notes.md", "text", null))
        assertNull(store.load("/home/a/notes.md", "text"))
    }

    @Test fun discardTakesEveryKindAndPruneTheForgotten() {
        var now = 1_000_000_000_000L
        val dir = File(tmp, "drafts2")
        val store = DeskDraftStore(dir) { now }
        store.park("/a", "text", byteArrayOf(1)); store.park("/a", "docx", byteArrayOf(2)); store.park("/b", "text", byteArrayOf(3))
        store.discard("/a")
        assertNull(store.load("/a", "text")); assertNull(store.load("/a", "docx"))
        assertArrayEquals(byteArrayOf(3), store.load("/b", "text"))
        store.file("/b", "text").setLastModified(now)
        store.prune(maxAgeMs = 1000)
        assertArrayEquals(byteArrayOf(3), store.load("/b", "text"))        // still fresh
        now += 5000
        store.prune(maxAgeMs = 1000)
        assertNull(store.load("/b", "text"))
    }

    @Test fun aDraftThatCannotBeParkedSaysSoOnce() {
        val blocked = File(tmp, "a-file").apply { writeText("x") }            // a file where the folder should be
        val drafts = DeskDrafts(DeskDraftStore(File(blocked, "drafts")))
        val said = ArrayList<String>()
        drafts.onFailure = { said += it }
        val src = PathSource(File(tmp, "n.txt").apply { writeText("n") })
        drafts.park(src, "text", byteArrayOf(1)); drafts.park(src, "text", byteArrayOf(2))
        assertEquals(1, said.size)
        assertNull(drafts.load(src, "text"))
    }

    // ── files by path ───────────────────────────────────────────────────────

    @Test fun aFileIsReadUpToTheLimitAndWrittenWhole() {
        val f = File(tmp, "w.txt").apply { writeText("0123456789") }
        val src = PathSource(f)
        assertEquals("0123", String(src.read(4)))
        assertEquals(10L, src.size)
        assertTrue(src.writable)
        src.write("new".toByteArray())
        assertEquals("new", f.readText())
        assertEquals(3L, src.size)
        assertTrue(tmp.list()!!.none { it.endsWith(".part") })             // nothing left beside it
        // through a link: the file it points to is written, the link stays a link
        val link = File(tmp, "link.txt")
        Files.createSymbolicLink(link.toPath(), f.toPath())
        PathSource(link).write("via link".toByteArray())
        assertEquals("via link", f.readText())
        assertTrue(Files.isSymbolicLink(link.toPath()))
    }

    @Test fun aFileThatCannotBeWrittenSaysWhyInWords() {
        val gone = PathSource(File(tmp, "no-such-folder/x.txt"))
        val e = runCatching { gone.write(byteArrayOf(1)) }.exceptionOrNull()
        assertTrue(e is java.io.IOException && e.message!!.startsWith("Couldn't save x.txt"))
    }

    // ── a photo's own details ───────────────────────────────────────────────

    /** A smallest JPEG shell: SOI, optionally an EXIF segment with one orientation entry, EOI. */
    private fun jpeg(orientation: Int?, little: Boolean = false): ByteArray {
        val soi = byteArrayOf(0xFF.toByte(), 0xD8.toByte()); val eoi = byteArrayOf(0xFF.toByte(), 0xD9.toByte())
        if (orientation == null) return soi + byteArrayOf(0xFF.toByte(), 0xDB.toByte(), 0, 2) + eoi
        val tiff = if (little) byteArrayOf('I'.code.toByte(), 'I'.code.toByte(), 42, 0, 8, 0, 0, 0, 1, 0, 0x12, 0x01, 3, 0, 1, 0, 0, 0, orientation.toByte(), 0, 0, 0, 0, 0, 0, 0)
            else byteArrayOf('M'.code.toByte(), 'M'.code.toByte(), 0, 42, 0, 0, 0, 8, 0, 1, 0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, orientation.toByte(), 0, 0, 0, 0, 0, 0)
        val len = 2 + 6 + tiff.size
        return soi + byteArrayOf(0xFF.toByte(), 0xE1.toByte(), 0, len.toByte()) + "Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1) + tiff + eoi
    }

    @Test fun orientationIsReadInBothByteOrders() {
        assertEquals(6, Exif.read(jpeg(6)).orientation)
        assertEquals(8, Exif.read(jpeg(8, little = true)).orientation)
        assertEquals(1, Exif.read(jpeg(null)).orientation)
        assertEquals(1, Exif.read("not a picture".toByteArray()).orientation)
        assertEquals(1, Exif.read(ByteArray(0)).orientation)
    }

    @Test fun aQuarterTurnGoesRoundAndKeepsAMirror() {
        var o = 1
        val seen = ArrayList<Int>()
        repeat(4) { o = Exif.turned(o, clockwise = true); seen += o }
        assertEquals(listOf(6, 3, 8, 1), seen)
        assertEquals(8, Exif.turned(1, clockwise = false))
        for (m in listOf(2, 4, 5, 7)) {
            assertTrue(Exif.turned(m, true) in listOf(2, 4, 5, 7))
            assertEquals(m, Exif.turned(Exif.turned(m, true), false))
        }
    }

    @Test fun turningAJpegRewritesOnlyItsTag() {
        for (little in listOf(false, true)) {
            val before = jpeg(1, little)
            val after = Exif.turn(before, clockwise = true)
            assertEquals(before.size, after.size)
            assertEquals(6, Exif.read(after).orientation)
            assertEquals(1, before.indices.count { before[it] != after[it] })   // the tag's one byte that differs, nothing else
            assertEquals(1, Exif.read(Exif.turn(after, clockwise = false)).orientation)
        }
    }

    @Test fun aJpegWithNoDetailsGetsTheTagAndKeepsItsPicture() {
        val before = jpeg(null)
        val after = Exif.turn(before, clockwise = false)
        assertEquals(8, Exif.read(after).orientation)
        assertEquals("jpeg", Exif.format(after + ByteArray(8)))
        // the picture's own bytes follow untouched
        assertArrayEquals(before.copyOfRange(2, before.size), after.copyOfRange(after.size - (before.size - 2), after.size))
        assertEquals(1, Exif.read(Exif.turn(after, clockwise = true)).orientation)
        assertTrue(runCatching { Exif.turn("PNG?".toByteArray(), true) }.isFailure)
    }

    @Test fun whatIsAPictureAndWhatPlays() {
        assertTrue(FolderWalk.isPicture("a.png")); assertFalse(FolderWalk.isPicture("a.svg")); assertFalse(FolderWalk.isPicture("a.txt"))
        assertTrue(FolderWalk.isPlayed("song.mp3")); assertTrue(FolderWalk.isPlayed("clip.mkv")); assertFalse(FolderWalk.isPlayed("a.png"))
    }

    /** One editor in the family: which files go to euoffice where it is installed, and that none do where it is not. */
    @Test fun onlyAnOfficeFileOnThisComputerIsHandedToEuoffice() {
        val dir = Files.createTempDirectory("euview-office").toFile(); val euoffice = File(dir, "euoffice")
        fun src(name: String) = PathSource(File(dir, name))
        for (n in listOf("letter.docx", "notes.odt", "old.doc", "tides.xlsx", "tides.ods", "talk.pptx", "talk.odp")) assertEquals(n, euoffice, officeFor(src(n), euoffice))
        for (n in listOf("novel.epub", "page.html", "list.txt", "notes.md", "export.csv", "paper.pdf", "photo.png", "backup.zip")) assertNull(n, officeFor(src(n), euoffice))
        // not installed: nothing is handed over, whatever the file
        for (n in listOf("letter.docx", "tides.xlsx", "talk.pptx", "novel.epub")) assertNull(n, officeFor(src(n), null))
        // a file that is not a path on this computer (one inside an archive) has nothing to hand over
        assertNull(officeFor(com.eumeter.ui.files.BytesSource("letter.docx", "abc".toByteArray()), euoffice))
    }

    /** eubrowser's reader is offered only where eubrowser is, and only for a file with a path here. */
    @Test fun eubrowsersReaderIsOfferedOnlyWhereEubrowserIsAndOnlyForAFileHere() {
        val dir = Files.createTempDirectory("euview-reader").toFile(); val eubrowser = File(dir, "eubrowser")
        val pdf = File(dir, "lease.pdf").apply { writeText("%PDF-1.4 made up") }
        assertEquals(eubrowser, BrowserReader.offeredFor(PathSource(pdf), eubrowser))
        // eubrowser is not on this computer: nothing is offered
        assertNull(BrowserReader.offeredFor(PathSource(pdf), null))
        // a PDF that is not a file here (one inside an archive), or one that has gone: nothing to hand over
        assertNull(BrowserReader.offeredFor(com.eumeter.ui.files.BytesSource("lease.pdf", "%PDF-".toByteArray()), eubrowser))
        assertNull(BrowserReader.offeredFor(PathSource(File(dir, "gone.pdf")), eubrowser))
    }

    /** The hand-over: the door first, by the file's real place; eubrowser's program with the file when nobody takes it there. */
    @Test fun thePdfGoesToEubrowsersDoorAndToItsProgramWhenTheDoorDoesNotTakeIt() {
        val dir = Files.createTempDirectory("euview-reader").toFile().canonicalFile; val bin = File(dir, "eubrowser")
        val pdf = File(dir, "lease.pdf").apply { writeText("%PDF-1.4 made up") }
        val link = File(dir, "link to lease.pdf").also { Files.createSymbolicLink(it.toPath(), pdf.toPath()) }
        val asked = mutableListOf<String>(); val started = mutableListOf<List<String>>()
        fun open(f: File, answer: JSONObject?, starts: Boolean = true) =
            BrowserReader.open(f, bin, ask = { asked += it.toString(); answer }, start = { started += it; starts })

        // eubrowser runs and takes it: one line said, exactly this, and no program started
        assertEquals(BrowserReader.How.DOOR, open(pdf, JSONObject().put("ok", true).put("app", "eubrowser")))
        assertEquals(listOf(JSONObject().put("op", "pdf").put("path", pdf.path).toString()), asked)
        assertTrue(started.isEmpty())
        // a link to the file: eubrowser is told where the file really is (it takes no links)
        asked.clear()
        assertEquals(BrowserReader.How.DOOR, open(link, JSONObject().put("ok", true)))
        assertEquals(pdf.path, JSONObject(asked.single()).getString("path"))
        // not running (no answer), an older eubrowser ("unknown"), or it would not ("not opened"): its program, with the file
        for (answer in listOf(null, JSONObject().put("ok", false).put("error", "unknown"), JSONObject().put("ok", false).put("error", "not opened"))) {
            started.clear()
            assertEquals(BrowserReader.How.STARTED, open(pdf, answer))
            assertEquals(listOf(listOf(bin.absolutePath, pdf.path)), started)
        }
        // and when that will not start either, it is known (and said by the window)
        assertEquals(BrowserReader.How.FAILED, open(pdf, null, starts = false))
        // nothing was written or changed by any of it
        assertEquals("%PDF-1.4 made up", pdf.readText())
    }
}
