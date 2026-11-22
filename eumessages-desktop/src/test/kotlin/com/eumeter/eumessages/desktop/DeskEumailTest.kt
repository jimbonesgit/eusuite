package com.eumeter.eumessages.desktop

import com.eumeter.desk.FamilySocket
import com.eumeter.eumessages.MailSort
import com.eumeter.eumessages.MailView
import com.eumeter.eumessages.sortThreads
import com.eumeter.look.EuSort
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * eumessages desktop reading eumail through its family door. A FAKE eumail
 * answers on a socket in a temporary folder with made-up mail; nobody's real
 * mail is ever read.
 */
class DeskEumailTest {
    private lateinit var dir: File
    private lateinit var store: Store
    private lateinit var door: File
    private val asked = mutableListOf<JSONObject>()
    private val ran = mutableListOf<List<String>>()
    private var fake: FamilySocket? = null
    private val launcher = File("/opt/fake/eumail")

    private val threadsJson = JSONArray()
        .put(JSONObject().put("id", "<b@x>").put("account", "a1").put("folder", "INBOX").put("subject", "Zebra crossing").put("from", "Ann").put("address", "ann@x").put("preview", "").put("time", 200).put("unread", 1).put("count", 2))
        .put(JSONObject().put("id", "<a@x>").put("account", "a1").put("folder", "INBOX").put("subject", "apples").put("from", "bob").put("address", "bob@x").put("preview", "").put("time", 100).put("unread", 0).put("count", 1))
        .toString()

    @Before fun setUp() {
        // short path: a Unix socket's name has a length limit
        dir = Files.createTempDirectory("eum").toFile()
        store = Store(File(dir, "home").apply { mkdirs() })
        door = File(dir, "eumail.sock")
        // the door's tests are of a person who switched "Show mail from eumail" on (off by default: see the tests below)
        store.setPref("mailFromEumail", "1")
    }

    @After fun tearDown() { fake?.stop(); dir.deleteRecursively() }

    private fun openEumail() {
        fake = FamilySocket("eumail", file = door) { op, req ->
            synchronized(asked) { asked += req }
            when (op) {
                "accounts" -> JSONObject().put("ok", true).put("json", """[{"id":"a1","name":"Me","address":"me@x","folders":[{"id":"INBOX","name":"Inbox","inbox":true},{"id":"Work","name":"Work"}]}]""")
                "inbox" -> JSONObject().put("ok", true).put("unread", 1).put("json", threadsJson)
                "search" -> JSONObject().put("ok", true).put("json", threadsJson)
                "show" -> JSONObject().put("ok", true)
                else -> null
            }
        }.also { assertTrue(it.start()) }
    }

    private fun eumail(installed: Boolean = true) =
        DeskEumail(store, door, launcher = { if (installed) launcher else null }, run = { ran += it; true }, timeoutMs = 3_000)

    @Test fun inboxIsReadThroughTheDoorWithTheChosenInboxes() {
        openEumail()
        val m = eumail()
        assertTrue(m.running())
        val (ts, unread) = m.inbox()!!
        assertEquals(listOf("<b@x>", "<a@x>"), ts.map { it.id })
        assertEquals(1, unread)
        val req = asked.last { it.optString("op") == "inbox" }
        assertEquals(DeskEumail.MAX, req.getInt("max"))
        assertFalse("no choice = eumail's own default, every Inbox", req.has("only"))

        m.setPicked(setOf("a1/Work", "a1/INBOX"))
        assertEquals(setOf("a1/Work", "a1/INBOX"), m.picked())
        m.inbox()
        val only = asked.last { it.optString("op") == "inbox" }.getJSONArray("only")
        assertEquals(listOf("a1/INBOX", "a1/Work"), (0 until only.length()).map { only.getString(it) })

        m.setPicked(null)
        assertNull(m.picked())
    }

    @Test fun searchAndAccountsUseTheDoorsShapes() {
        openEumail()
        val m = eumail()
        assertEquals(2, m.search("  zebra ")!!.size)
        val req = asked.last { it.optString("op") == "search" }
        assertEquals("zebra", req.getString("words"))
        assertEquals(DeskEumail.MAX, req.getInt("max"))
        assertTrue(m.search(" ")!!.isEmpty())
        val accts = m.accounts()!!
        assertEquals(listOf("a1/INBOX", "a1/Work"), accts.single().folders.map { it.id })
    }

    @Test fun closedEumailIsAbsentNotAnError() {
        val m = eumail()
        assertFalse(m.running())
        assertNull(m.inbox())
        assertNull(m.search("x"))
        assertNull(m.accounts())
        // Open: the door doesn't answer, so eumail's launcher starts it
        assertTrue(m.openEumail())
        assertEquals(listOf(launcher.path), ran.single())
    }

    @Test fun openReplyComposeAreLinksToEumailsLauncher() {
        val m = eumail()
        val t = MailView.Thread("<b@x>", "a1", "INBOX", "Hi there", "Ann", "ann@x", "", 1, 0, 1)
        m.open(t); m.reply(t); m.compose("ann@x"); m.compose()
        assertEquals(
            listOf(
                listOf(launcher.path, "--link=eu://eumail/thread/%3Cb%40x%3E?label=Hi%20there"),
                listOf(launcher.path, "--link=eu://eumail/reply/%3Cb%40x%3E?label=Hi%20there"),
                listOf(launcher.path, "--link=eu://eumail/compose?to=ann%40x"),
                listOf(launcher.path, "--link=eu://eumail/compose"),
            ),
            ran,
        )
        // without eumail nothing is started
        val none = eumail(installed = false)
        assertFalse(none.open(t))
    }

    @Test fun theChoiceAppliesOnlyWithEumailInstalled() {
        assertEquals(MailView.Shows.MAIL_ELSEWHERE, eumail(installed = false).effective())
        val m = eumail()
        assertEquals(MailView.Shows.TWO_SIDES, m.effective())
        m.setShows(MailView.Shows.ONE_PLACE)
        assertEquals(MailView.Shows.ONE_PLACE, eumail().effective())
        assertEquals("the phone's key", "0", store.pref("mailShows"))
    }

    // ── Jim, 2026-11-22: mail is off until asked for ──────────────────────

    private fun fresh() = Store(File(dir, "fresh").apply { mkdirs() })
    private fun eumailOf(s: Store) = DeskEumail(s, door, launcher = { launcher }, run = { ran += it; true }, timeoutMs = 3_000)

    @Test fun outOfTheBoxNoMailShowsAndEumailIsNotAsked() {
        openEumail()
        val s = fresh(); val m = eumailOf(s)
        assertFalse(s.mailAlone); assertFalse(m.fromEumail()); assertFalse(m.on())
        assertEquals(MailView.Shows.MAIL_ELSEWHERE, m.effective())
        asked.clear()
        assertEquals(emptyList<MailView.Thread>(), m.inbox()!!.first)
        assertEquals(emptyList<MailView.Thread>(), m.search("zebra"))
        assertTrue("eumail was asked for mail with its switch off: $asked", asked.none { it.optString("op") in setOf("inbox", "search") })
    }

    @Test fun eachSwitchIsItsOwnConsent() {
        val s = fresh(); val m = eumailOf(s)
        m.setFromEumail(true)
        assertTrue(m.on()); assertFalse(s.mailAlone)
        assertEquals(MailView.Shows.TWO_SIDES, m.effective())
        m.setFromEumail(false); s.mailAlone = true
        assertFalse(m.on())
        assertEquals(MailView.Shows.TWO_SIDES, m.effective())
        // the switch for eumail does nothing where eumail is not
        val none = DeskEumail(s, door, launcher = { null }, run = { true })
        none.setFromEumail(true)
        assertFalse(none.on())
    }

    @Test fun whoPickedHowEumailsMailShowsKeepsIt() {
        val s = fresh()
        s.setPref("mailShows", MailView.Shows.ONE_PLACE.key.toString())   // picked before the switches existed
        assertTrue(eumailOf(s).on())
        assertEquals(MailView.Shows.ONE_PLACE, eumailOf(s).effective())
        val t = Store(File(dir, "inboxes").apply { mkdirs() })
        t.setPref("mailPicked", "1"); t.setPref("mailInboxes", "a1/INBOX")
        assertTrue(eumailOf(t).on())
        // and it is written down once: switching it off afterwards holds
        eumailOf(t).setFromEumail(false)
        assertFalse(eumailOf(t).on())
    }

    @Test fun mailProgramsNotificationsAreNotRecordedUntilSwitchedOnAndNothingKeptIsDeleted() {
        val s = fresh(); val bus = Bus(s)
        fun tb(body: String, cookie: Long) = Note("Thunderbird", "Grace Hopper", body, ":1.9", cookie, exe = "/snap/thunderbird/1312/thunderbird")
        bus.take(Note("Signal", "Ada", "see you at 7", ":1.5", 1, exe = "/opt/Signal/signal-desktop"))
        bus.take(tb("Minutes from Tuesday attached", 2))
        assertEquals("off: only the chat", listOf("Ada"), s.conversations(null, "", false, false).map { it.conv.title })
        assertEquals(listOf(Sources.SIGNAL), s.sources().map { it.pkg })
        s.mailAlone = true
        assertEquals("nothing is filled in afterwards", listOf("Ada"), s.conversations(null, "", false, false).map { it.conv.title })
        bus.take(tb("Agenda for Friday", 3))
        assertEquals(setOf("Ada", "Grace Hopper"), s.conversations(null, "", false, false).map { it.conv.title }.toSet())
        assertEquals(2, s.unreadCount())
        // switched off again: hidden from the lists and the counts, kept in the store
        s.mailAlone = false
        assertEquals(listOf("Ada"), s.conversations(null, "", false, false).map { it.conv.title })
        assertEquals(1, s.unreadCount()); assertEquals(listOf(Sources.SIGNAL), s.unreadSources())
        assertTrue(s.conversations(null, "Agenda", false, false).isEmpty())
        s.mailAlone = true
        assertEquals(1, s.conversations(null, "Agenda", false, false).size)
    }

    @Test fun sayingABrowserIsAMailSiteWasSettingMailUp() {
        val s = fresh()
        s.setPref("browser.Firefox", "com.google.android.gm")
        assertTrue(s.mailAlone)
        val t = Store(File(dir, "wa").apply { mkdirs() })
        t.setPref("browser.Firefox", Sources.WHATSAPP)
        assertFalse(t.mailAlone)
    }

    @Test fun withBothOnAMailShowsOnceAsEumails() {
        val s = fresh(); val bus = Bus(s)
        s.mailAlone = true
        bus.take(Note("Thunderbird", "Ann", "Zebra crossing — are you coming?", ":1.9", 1, exe = "/usr/bin/thunderbird"))
        bus.take(Note("Thunderbird", "Carol", "Budget", ":1.9", 2, exe = "/usr/bin/thunderbird"))
        bus.take(Note("Signal", "Ann", "hi", ":1.5", 3, exe = "/opt/Signal/signal-desktop"))
        val convs = s.conversations(null, "", false, false).map { it.conv }
        // eumail lists Ann's thread (the fake's mail is from long ago, the notification from now: no clock in the rule)
        val left = MailView.withoutDoubles(convs, MailView.threads(threadsJson), captured = DeskEumail::captured)
        assertEquals(setOf("Carol" to "desktop:thunderbird", "Ann" to Sources.SIGNAL), left.map { it.title to it.pkg }.toSet())
    }

    @Test fun stopShowingMailTurnsBothOffKeepsEverythingAndUndoes() {
        val s = fresh(); val bus = Bus(s); val m = eumailOf(s)
        s.mailAlone = true; m.setFromEumail(true)
        bus.take(Note("Thunderbird", "Carol", "Budget", ":1.9", 2, exe = "/usr/bin/thunderbird"))
        assertEquals(1, s.conversations(null, "", false, false).size)
        val back = m.stopShowing()
        assertFalse(s.mailAlone); assertFalse(m.on()); assertEquals(MailView.Shows.MAIL_ELSEWHERE, m.effective())
        assertTrue("hidden, not deleted", s.conversations(null, "", false, false).isEmpty())
        back()
        assertTrue(s.mailAlone); assertTrue(m.on())
        assertEquals("what was kept shows again", 1, s.conversations(null, "", false, false).size)
        // only what was on comes back: a person with eumail's side alone does not get the other switched on by Undo
        s.mailAlone = false
        m.stopShowing()()
        assertFalse(s.mailAlone); assertTrue(m.on())
    }

    @Test fun noCopyOfMailIsKept() {
        openEumail()
        val m = eumail()
        m.inbox(); m.search("zebra")
        val leaked = dir.resolve("home").walkTopDown().filter { it.isFile }.filter { f ->
            runCatching { String(f.readBytes(), Charsets.ISO_8859_1) }.getOrDefault("").let { "Zebra crossing" in it || "ann@x" in it }
        }.toList()
        assertTrue("mail written down in $leaked", leaked.isEmpty())
    }

    @Test fun mailSidesOwnTheMailProgramsNotifications() {
        assertTrue(DeskEumail.isMailSource("desktop:thunderbird"))
        assertFalse(DeskEumail.isMailSource(Sources.SIGNAL))
    }

    @Test fun theEmailSideSortsByTheFamilysRule() {
        val ts = MailView.threads(threadsJson)
        assertEquals(listOf("<b@x>", "<a@x>"), sortThreads(ts, EuSort(MailSort.TIME, false)).map { it.id })
        assertEquals(listOf("<a@x>", "<b@x>"), sortThreads(ts, EuSort(MailSort.SUBJECT, true)).map { it.id })
        assertEquals(listOf("<a@x>", "<b@x>"), sortThreads(ts, EuSort(MailSort.FROM, false)).map { it.id })
    }

    @Test fun unreadCountFollowsTheSide() {
        // the app of each unread conversation: two chats, one mail program's
        val sources = listOf(Sources.SIGNAL, "org.telegram.messenger", "desktop:thunderbird")
        val threads = listOf(
            MailView.Thread("<a@x>", "1", "INBOX", "s", "f", "f@x", "", 0, 2, 1),
            MailView.Thread("<b@x>", "1", "INBOX", "s", "f", "f@x", "", 0, 0, 1),
        )
        assertEquals(2, DeskEumail.sideUnread(MailView.Shows.TWO_SIDES, emailSide = false, sources, threads))
        assertEquals(1 + 1, DeskEumail.sideUnread(MailView.Shows.TWO_SIDES, emailSide = true, sources, threads))
        assertEquals(3 + 1, DeskEumail.sideUnread(MailView.Shows.ONE_PLACE, emailSide = false, sources, threads))
        assertEquals(2, DeskEumail.sideUnread(MailView.Shows.MAIL_ELSEWHERE, emailSide = false, sources, threads))
    }
}
