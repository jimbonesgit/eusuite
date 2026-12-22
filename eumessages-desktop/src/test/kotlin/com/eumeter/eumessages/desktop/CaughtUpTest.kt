package com.eumeter.eumessages.desktop

import com.eumeter.common.FamilyClock
import com.eumeter.common.UseRows
import com.eumeter.desk.EuShell
import com.eumeter.desk.TabWire
import com.eumeter.eumessages.Handing
import com.eumeter.eumessages.KindSwitch
import com.eumeter.eumessages.ThreadPages
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * WHAT THE COMPUTER GAINED IN ITS SECOND ROUND (2026-12-22): a long conversation read by pages, files handed
 * over, the Messages switch and what is passed over, eumeter over the family socket, earlier messages from a
 * file, the picture behind, and a conversation's program held in the window. Made-up people in folders thrown
 * away; no clipboard, no program, no socket and no desktop is touched: each is a stand-in.
 */
class CaughtUpTest {
    @get:Rule val tmp = TemporaryFolder()
    private val T = 1_790_000_000_000L
    private val signal = "/opt/Signal/signal-desktop"

    private fun Store.says(pkg: String, title: String, text: String, at: Long, out: Boolean = false) =
        ingest(pkg, Parsed("t:$title", title, false, true, listOf(Incoming(title, text, at, out)))).conv
    private fun Store.c(id: Long) = conv(id)!!

    // ── a long conversation, by pages ───────────────────────────────────────

    @Test fun aPageIsTheNewestAndSaysWhetherOlderOnesAreLeft() {
        val s = Store(tmp.newFolder())
        var ana = 0L
        for (i in 1..200) ana = s.says(Sources.SIGNAL, "Ana", "line $i", T + i * 1000L)
        val first = s.page(ana, ThreadPages.FIRST)
        assertEquals(ThreadPages.FIRST, first.msgs.size); assertTrue(first.more); assertEquals(ThreadPages.FIRST, first.asked)
        assertEquals("oldest first, ending at the newest", "line 121" to "line 200", first.msgs.first().text to first.msgs.last().text)
        val all = s.page(ana, 200)
        assertEquals(200, all.msgs.size); assertFalse("exactly as many as there are: nothing older", all.more)
        assertEquals(s.messages(ana).map { it.id }, all.msgs.map { it.id })
        assertTrue(s.page(ana + 99, 10).msgs.isEmpty())
    }

    @Test fun aReactionComesWithItsMessageAndIsNeverCountedAsABubble() {
        val s = Store(tmp.newFolder())
        var ana = s.says(Sources.WHATSAPP, "Ana", "See you at six", T)
        for (i in 1..5) ana = s.says(Sources.WHATSAPP, "Ana", "later $i", T + i * 1000L)
        s.says(Sources.WHATSAPP, "Ana", "Reacted 👍 to \"later 4\"", T + 9_000)
        s.says(Sources.WHATSAPP, "Ana", "Reacted ❤️ to \"See you at six\"", T + 10_000)
        val p = s.page(ana, 3)
        val bubbles = p.msgs.filter { it.react == null }
        assertEquals(listOf("later 3", "later 4", "later 5"), bubbles.map { it.text })
        assertTrue(p.more)
        assertEquals("the reaction to a message on the page is with it; one to an older message is not", listOf("👍"), p.msgs.mapNotNull { it.react })
        assertEquals(bubbles[1].id, p.msgs.single { it.react != null }.reactTo)
    }

    @Test fun aThreadOpenedAtAMessageReadsFarEnoughBackToHoldIt() {
        val s = Store(tmp.newFolder())
        var ana = 0L
        for (i in 1..300) ana = s.says(Sources.SIGNAL, "Ana", "line $i", T + i * 1000L)
        val target = s.messages(ana)[49]
        val need = s.countFrom(ana, target.id)
        assertEquals(251, need)
        val wanted = ThreadPages.toReach(ThreadPages.FIRST, need)
        assertTrue(s.page(ana, wanted).msgs.any { it.id == target.id })
        assertEquals("already within the page: nothing more is read", ThreadPages.FIRST, ThreadPages.toReach(ThreadPages.FIRST, 10))
    }

    @Test fun olderOnesAreAskedForOnlyNearTheOldestShownAndOnlyOnce() {
        assertTrue(ThreadPages.due(more = true, asked = 80, wanted = 80, rowsFromOldest = ThreadPages.NEAR))
        assertFalse("not near the top", ThreadPages.due(true, 80, 80, ThreadPages.NEAR + 1))
        assertFalse("nothing older", ThreadPages.due(false, 80, 80, 0))
        assertFalse("the page asked for has not come yet", ThreadPages.due(true, 80, 280, 0))
    }

    // ── files ───────────────────────────────────────────────────────────────

    @Test fun aFileIsHandedOnlyWhenItIsCopiedAndTheProgramCameForward() {
        val s = Store(tmp.newFolder())
        val ana = s.c(s.says(Sources.SIGNAL, "Ana", "Send me the map", T))
        val f = tmp.newFile("map.pdf")
        var copied: List<File>? = null
        val no = DeskFiles.handOff(s, ana, listOf(f), T + 1, copy = { false }, open = { error("never opened") })
        assertFalse(no.opened); assertTrue(no.words, "clipboard" in no.words)
        val shut = DeskFiles.handOff(s, ana, listOf(f), T + 1, copy = { true }, open = { false })
        assertFalse(shut.opened); assertTrue("says the file is still copied", "is copied" in shut.words)
        assertEquals("nothing is written down for a hand-over that did not happen", 1, s.messages(ana.id).size)
        val ok = DeskFiles.handOff(s, ana, listOf(f), T + 2, copy = { copied = it; true }, open = { true })
        assertTrue(ok.opened); assertEquals(listOf(f), copied)
        val line = s.messages(ana.id).last()
        assertEquals("[file: map.pdf]", line.text); assertTrue(line.out)
        assertEquals("handed, never said to be sent", SendState.HANDED, line.state)
        assertFalse(DeskFiles.handOff(s, ana, emptyList(), T + 3, copy = { true }, open = { true }).opened)
    }

    @Test fun theWordsBeforeAHandOverSayWhatWillHappen() {
        val (title, words) = DeskFiles.asks("Signal", listOf("map.pdf"), hasWords = true)
        assertEquals("Send “map.pdf” in Signal?", title)
        assertTrue("paste" in words && "words only" in words && words.endsWith("Your words stay in the box here."))
        assertEquals("Send 3 files in WhatsApp?", DeskFiles.asks("WhatsApp", listOf("a", "b", "c"), false).first)
        assertEquals("[2 files]\nfor Sunday", Handing.line(listOf("a", "b"), "for Sunday"))
        for (t in listOf(title, words)) assertFalse('—' in t)
    }

    @Test fun whatIsDroppedOrSharedInWaitsForItsConversation() {
        val f = tmp.newFile("notes.txt"); val dir = tmp.newFolder("album")
        assertEquals("folders and files that are not there are left out", listOf(f), DeskFiles.readable(listOf(f.path, dir.path, File(dir, "gone.jpg").path)))
        assertTrue(DeskFiles.SharedIn().empty); assertTrue(DeskFiles.SharedIn(text = "  ").empty)
        assertTrue("its own program" in DeskFiles.SharedIn(files = listOf(f)).pickNote())
        assertTrue("into its box" in DeskFiles.SharedIn(text = "see this").pickNote())
    }

    @Test fun aKeptPictureIsNamedByItsBytesAndOpenedByThePersonsOwnProgram() {
        assertEquals("jpg", DeskFiles.extensionOf(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())))
        assertEquals("png", DeskFiles.extensionOf(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte())))
        assertEquals("gif", DeskFiles.extensionOf("GIF89a".toByteArray()))
        assertEquals("webp", DeskFiles.extensionOf("RIFF0000WEBP".toByteArray()))
        assertEquals("img", DeskFiles.extensionOf(ByteArray(0)))
        val from = tmp.newFile("kept").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val to = File(tmp.newFolder(), "picture.jpg")
        assertEquals("Saved as ${to.path}", DeskFiles.copyTo(from, to)); assertEquals(3L, to.length())
        assertTrue(DeskFiles.copyTo(File(from.path + ".gone"), to).startsWith("The picture wasn't saved"))
        var ran: List<String>? = null
        assertNull(DeskFiles.openOutside(from) { ran = it; true })
        assertEquals("the system's own chooser of programs, none of ours named", listOf("xdg-open", from.path), ran)
        assertNotNull(DeskFiles.openOutside(from) { false })
    }

    // ── the Messages switch, and what is passed over ────────────────────────

    @Test fun messagesOffRecordsNothingHidesEarlierOnesAndFillsNothingIn() {
        val s = Store(tmp.newFolder()); val bus = Bus(s)
        bus.take(Note("Signal", "Ada", "see you at 7", ":1.5", 1, exe = signal))
        assertEquals(1, s.conversations(null, "", false, false).size)
        s.showMessages = false
        assertFalse(s.records(Sources.SIGNAL))
        assertTrue("earlier ones are hidden", s.conversations(null, "", false, false).isEmpty()); assertEquals(0, s.unreadCount())
        bus.take(Note("Signal", "Ada", "a secret nobody keeps", ":1.5", 2, exe = signal))
        val passed = s.skipped().single()
        assertEquals(Sources.SIGNAL, passed.pkg); assertEquals(KindSwitch.offReason(KindSwitch.MESSAGES), passed.why)
        assertFalse("its words are never kept", "secret" in passed.what); assertTrue("text: 21 characters" in passed.what)
        s.showMessages = true
        val ada = s.conversations(null, "", false, false).single().conv
        assertEquals("kept, and nothing filled in", listOf("see you at 7"), s.messages(ada.id).map { it.text })
    }

    @Test fun passedOverKeepsFortyWithoutRepeatsAndSaysThemPlainly() {
        val s = Store(tmp.newFolder())
        assertEquals(KindSwitch.passedNone("a program"), passedText(s.skipped()))
        for (i in 1..45) s.noteSkipped(Sources.SIGNAL, Parse.NOT_A_MESSAGE, "title: n$i", T + i)
        s.noteSkipped(Sources.SIGNAL, Parse.NOT_A_MESSAGE, "title: n45", T + 99)
        val kept = s.skipped()
        assertEquals(40, kept.size); assertEquals("title: n45", kept.first().what); assertEquals("title: n6", kept.last().what)
        val said = passedText(kept.take(1))
        assertTrue(said, said.startsWith("Signal · ") && Parse.NOT_A_MESSAGE in said && said.endsWith("title: n45"))
        s.deleteAll(); assertTrue(s.skipped().isEmpty())
    }

    @Test fun aNotificationIsDescribedWithoutItsWords() {
        val d = Parse.describe(Note("Signal", "Ada", "the words themselves", ":1.5", 1, entry = "signal-desktop", exe = signal))
        assertEquals("program: Signal\ndesktop entry: signal-desktop\ntitle: Ada\ntext: 20 characters", d)
    }

    // ── eumeter, over the family socket ─────────────────────────────────────

    @Test fun eumeterIsToldWhenAMessageArrivedAndFromWhereNeverWhoOrWhat() {
        val s = Store(tmp.newFolder())
        s.says(Sources.SIGNAL, "Ana", "Shall we walk after lunch?", T)
        s.says(Sources.WHATSAPP, "Tom", "Can I borrow the ladder?", T + 5_000)
        s.says(Sources.SIGNAL, "Ana", "my own answer", T + 6_000, out = true)
        val req = JSONObject().put("op", DeskUse.OP).put("arg", FamilyClock.window(T - 1, T + 60_000))
        assertTrue(DeskUse.offers(s).isEmpty())
        assertEquals("off until switched on", "off", DeskUse.answer(s, req).optString("error"))
        DeskUse.switch(s).set(true)
        assertTrue(s.shareWithEumeter); assertEquals(listOf(DeskUse.OP), DeskUse.offers(s))
        val a = DeskUse.answer(s, req, TimeZone.getTimeZone("Europe/Paris"), now = T + 10_000)
        assertTrue(a.optBoolean("ok")); assertEquals("only as far as the clock has come", T + 10_000, a.getLong("through"))
        val rows = UseRows.parse(a.getString("rows"))
        assertEquals("what arrived, not what was sent", listOf(Sources.SIGNAL to T, Sources.WHATSAPP to T + 5_000), rows.map { it.subject to it.start })
        assertTrue(rows.all { it.kind == "arrival" && it.tzId == "Europe/Paris" })
        assertEquals("Signal", a.getJSONObject("names").getString(Sources.SIGNAL))
        val whole = a.toString()
        for (never in listOf("Ana", "Tom", "ladder", "walk")) assertFalse(never, never in whole)
        assertEquals("bad-window", DeskUse.answer(s, JSONObject().put("arg", "soon")).optString("error"))
        assertTrue(UseRows.parse(DeskUse.answer(s, JSONObject().put("arg", FamilyClock.window(T + 1, T + 2))).getString("rows")).isEmpty())
    }

    @Test fun answerLaterAlsoInEumetersRemindersWorksAloneWhenEumeterIsAbsent() {
        val s = Store(tmp.newFolder())
        val ana = s.c(s.says(Sources.SIGNAL, "Ana", "Shall we walk after lunch?", T))
        val r = DeskEumeter.reminder(ana, " about Sunday ", T + 3_600_000)
        assertEquals("capture", r.getString("op"))
        assertTrue("the phone's words", "Answer Ana: about Sunday" in r.toString())
        assertTrue("the link opens the thread here", "eu://eumessages/thread/" in r.toString().replace("\\/", "/"))
        assertTrue("Answer Ana\"" in DeskEumeter.reminder(ana, "", T).toString())
        var asked: JSONObject? = null
        assertNull(DeskEumeter.add(ana, "x", T) { asked = it; JSONObject().put("ok", true) })
        assertEquals("capture", asked!!.getString("op"))
        assertTrue("eumeter closed: said, and eumessages' own stands", "eumessages only" in DeskEumeter.add(ana, "x", T) { null }!!)
        assertTrue("not allowed" in DeskEumeter.add(ana, "x", T) { JSONObject().put("ok", false).put("error", "declined") }!!)
        assertTrue("busy" in DeskEumeter.add(ana, "x", T) { JSONObject().put("ok", false).put("error", "busy") }!!)
        assertNotNull(DeskEumeter.add(ana, "x", T) { error("the socket broke") })
    }

    // ── earlier messages, from a file ───────────────────────────────────────

    private val chat = """
        01/02/2024, 09:00 - Ana: Happy new month
        01/02/2024, 09:01 - Ben: And to you
        01/02/2024, 09:03 - Ana: IMG-20240201-WA0003.jpg (file attached)
        01/02/2024, 09:04 - Ben: lovely
    """.trimIndent()

    @Test fun aChatExportLandsOnceWithItsPicturesAndAgainAddsNothing() {
        val s = Store(tmp.newFolder())
        val zip = File(tmp.newFolder(), "WhatsApp Chat with Ana.zip")
        ZipOutputStream(zip.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("WhatsApp Chat with Ana.txt")); z.write(chat.toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("IMG-20240201-WA0003.jpg")); z.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2)); z.closeEntry()
            z.putNextEntry(ZipEntry("IMG-unused.jpg")); z.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 9)); z.closeEntry()
        }
        assertTrue(DeskImport.mayBeExport(listOf(zip))); assertFalse(DeskImport.mayBeExport(listOf(File("holiday.jpg"))))
        val read = DeskImport.read(s, listOf(zip), dayFirst = true)!!
        assertEquals("Ana", read.export.title); assertEquals(listOf("Ana", "Ben"), read.export.participants.sorted()); assertEquals(2, read.pictures.size)
        val conv = DeskImport.land(s, read, me = "Ben", title = "Ana")
        val got = s.messages(conv)
        assertEquals(4, got.size); assertEquals(listOf(false, true, false, true), got.map { it.out })
        assertEquals(Sources.WHATSAPP, s.c(conv).pkg); assertEquals("history makes nothing unread", 0, s.c(conv).unread)
        val media = got[2].media!!
        assertTrue(File(s.mediaDir, media).exists())
        assertEquals("a picture no message carries is not kept", listOf(media), s.mediaDir.list()!!.filter { it.startsWith("imp_") })
        assertEquals("the same file again", conv, DeskImport.land(s, DeskImport.read(s, listOf(zip), true)!!, "Ben", "Ana"))
        assertEquals(4, s.messages(conv).size)
        assertTrue(File(s.mediaDir, media).exists())
    }

    @Test fun aFileThatIsNoChatIsRefusedAndLeavesNothing() {
        val s = Store(tmp.newFolder())
        val note = tmp.newFile("shopping.txt").apply { writeText("eggs\nmilk\n") }
        val pic = tmp.newFile("IMG-1.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        assertNull(DeskImport.read(s, listOf(note, pic), true))
        assertTrue(s.mediaDir.list()!!.none { it.startsWith("imp_") })
    }

    @Test fun aDateIsReadTheWayThisComputerWritesOne() {
        assertTrue(DeskImport.dayFirst(Locale.UK)); assertTrue(DeskImport.dayFirst(Locale.FRANCE)); assertTrue(DeskImport.dayFirst(Locale.GERMANY))
        assertFalse(DeskImport.dayFirst(Locale.US))
        assertFalse("year first: the month comes before the day", DeskImport.dayFirst(Locale.JAPAN))
    }

    @Test fun signalsWholeHistoryLandsInItsConversations() {
        val s = Store(tmp.newFolder())
        val f = tmp.newFile("main.jsonl").apply {
            writeText(listOf(
                """{"version":"1","backupTimeMs":"1767400000000"}""",
                """{"recipient":{"id":"1","self":{}}}""",
                """{"recipient":{"id":"2","contact":{"e164":"447700900123","profileGivenName":"Ana","profileFamilyName":"Lopez"}}}""",
                """{"chat":{"id":"10","recipientId":"2"}}""",
                """{"chatItem":{"chatId":"10","authorId":"2","dateSent":"1767300000000","incoming":{},"standardMessage":{"text":{"body":"hello"}}}}""",
                """{"chatItem":{"chatId":"10","authorId":"1","dateSent":"1767300060000","outgoing":{},"standardMessage":{"text":{"body":"hi Ana"}}}}""",
                "not json at all",
            ).joinToString("\n"))
        }
        val r = DeskImport.signal(s, f)
        assertEquals(1, r.conversations); assertEquals(2, r.messages)
        val ana = s.conversations(Sources.SIGNAL, "", false, false).single().conv
        assertEquals("Ana Lopez", ana.title); assertEquals(listOf("hello", "hi Ana"), s.messages(ana.id).map { it.text })
        assertEquals("read again, nothing is doubled", 0, DeskImport.signal(s, f).messages)
    }

    // ── the picture behind, and motion ──────────────────────────────────────

    @Test fun thePictureBehindIsKeptAsEumessagesOwnCopyAndOnlyIfItIsAPicture() {
        val s = Store(tmp.newFolder())
        val img = java.awt.image.BufferedImage(4000, 1000, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val from = File(tmp.newFolder(), "hills.png").also { javax.imageio.ImageIO.write(img, "png", it) }
        assertTrue(Wallpaper.keep(s, from))
        val kept = javax.imageio.ImageIO.read(Wallpaper.file(s))
        assertEquals("no larger than a screen needs, same shape", 2600 to 650, kept.width to kept.height)
        assertTrue("the person's own file is left alone", from.exists())
        val before = Wallpaper.file(s).length()
        assertFalse(Wallpaper.keep(s, tmp.newFile("letter.txt").apply { writeText("not a picture") }))
        assertEquals("a refusal leaves the one there", before, Wallpaper.file(s).length())
    }

    @Test fun motionAndThePictureBehindAreRemembered() {
        val s = Store(tmp.newFolder())
        val was = Look.state.value
        try {
            Look.load(s)
            assertTrue("moving unless switched to classic", Look.state.value.motion); assertEquals(0L, Look.state.value.wallpaperAt)
            Look.set(s) { it.copy(motion = false, wallpaperAt = 42, wallpaperDim = 0.5f) }
            Look.set(s) { it.copy(motion = true) }; Look.load(s)
            assertTrue(Look.state.value.motion)
            Look.set(s) { it.copy(motion = false) }; Look.load(s)
            val l = Look.state.value
            assertFalse(l.motion); assertEquals(42L, l.wallpaperAt); assertEquals(0.5f, l.wallpaperDim, 0.001f)
        } finally { Look.set(s) { was } }
    }

    // ── a conversation's program, held in the window ────────────────────────

    /** A made-up desktop: the windows it says are open, and what it was asked to do. */
    private class StandIn(var here: Boolean = true) : WindowShell {
        val windows = ArrayList<EuShell.Other>()
        val adopted = LinkedHashMap<String, String>()
        val placed = ArrayList<Triple<String, TabWire.Place, Boolean>>()
        val back = ArrayList<String>()
        var refuse = false
        override fun others(): List<EuShell.Other>? = if (here) windows.toList() else null
        override fun adopt(key: String, id: String): EuShell.Other? = if (refuse) null else windows.firstOrNull { it.id == id }?.also { adopted[key] = id }
        override fun alive(key: String) = key in adopted
        override fun host(key: String, at: TabWire.Place, focus: Boolean) { placed += Triple(key, at, focus) }
        override fun giveBack(key: String) { back += key; adopted.remove(key) }
    }
    private fun standInWindow(id: String) = EuShell.Other(id, "Stand-in · Ana", "Signal", "signal-desktop.desktop", "", guest = false)

    @Test fun holdingTakesTheSwitchAndEushellAndAsksEushellOnlyWhenWanted() {
        var asked = 0
        assertFalse(ProgramHold.holds(false) { asked++; true }); assertEquals("off: eushell is not even asked", 0, asked)
        assertTrue(ProgramHold.holds(true) { true }); assertFalse(ProgramHold.holds(true) { false })
        val s = Store(tmp.newFolder())
        assertTrue("on unless switched off", s.holdPrograms); s.holdPrograms = false; assertFalse(s.holdPrograms)
        assertTrue("says why, and where the program is", "its own window" in ProgramHold.cannot("Signal") && "eushell" in ProgramHold.cannot("Signal"))
        for (t in listOf(ProgramHold.ABOUT, ProgramHold.TITLE, ProgramHold.cannot("Signal"))) assertFalse('—' in t)
    }

    @Test fun aProgramsWindowIsHeldPlacedAndGivenBackAsItWas() {
        val s = Store(tmp.newFolder()); s.noteExe(Sources.SIGNAL, signal)
        val desk = StandIn().apply { windows += EuShell.Other("w7", "Notes", "Text Editor", "org.example.Editor.desktop", "", false); windows += standInWindow("w9") }
        val started = ArrayList<List<String>>()
        val w = AppWindows(s, desk, raise = { error("never raised while it can be held") }, launch = { started += it; true })
        val held = w.bring(Sources.SIGNAL) as AppWindows.Brought.Held
        assertEquals("its own window, not the other program's", "w9", desk.adopted[held.key]); assertTrue("already open: nothing is started", started.isEmpty())
        assertEquals("asked again, the same one", held, w.bring(Sources.SIGNAL))
        w.place(11L, 320, 48, Sources.SIGNAL, inView = true)
        val (key, at, focus) = desk.placed.single()
        assertEquals(held.key, key); assertTrue(focus); assertEquals(TabWire.Place(11L, 320, 48, 0, 0, true), at)
        w.place(11L, 320, 48, Sources.WHATSAPP, inView = true)
        assertFalse("another pane showing: out of sight, still held", desk.placed.last().third)
        w.giveBack()
        assertEquals(listOf(held.key), desk.back); assertTrue(desk.adopted.isEmpty())
    }

    @Test fun withoutEushellTheProgramComesForwardInItsOwnWindow() {
        val s = Store(tmp.newFolder()); s.noteExe(Sources.SIGNAL, signal)
        val desk = StandIn(here = false)
        var raised: String? = null
        val w = AppWindows(s, desk, raise = { raised = it; true }, launch = { error("it is open: only brought forward") })
        assertEquals(AppWindows.Brought.OwnWindow(true), w.bring(Sources.SIGNAL))
        assertEquals(signal, raised); assertTrue(desk.adopted.isEmpty())
        // eushell there, but it will not take the window: the same honest way, never a blank pane
        val shy = StandIn().apply { windows += standInWindow("w9"); refuse = true }
        assertEquals(AppWindows.Brought.OwnWindow(true), AppWindows(s, shy, raise = { true }, launch = { true }).bring(Sources.SIGNAL))
    }

    @Test fun aProgramNotOpenIsStartedAndWaitedForAndOneNeverSeenIsNotGuessed() {
        val s = Store(tmp.newFolder()); s.noteExe(Sources.SIGNAL, signal)
        val desk = StandIn()
        val w = AppWindows(s, desk, raise = { false }, launch = { desk.windows += standInWindow("w3"); true })
        assertTrue(w.bring(Sources.SIGNAL, waitMs = 3_000) is AppWindows.Brought.Held)
        val never = AppWindows(s, StandIn(), raise = { false }, launch = { true }).bring(Sources.SIGNAL, waitMs = 500)
        assertTrue("started, but no window showed", (never as AppWindows.Brought.Nothing).why.contains("no window"))
        val unknown = AppWindows(Store(tmp.newFolder()), StandIn(), raise = { false }, launch = { error("nothing to start") }).bring("org.example.unknown", 100)
        assertTrue(unknown is AppWindows.Brought.Nothing)
    }
}
