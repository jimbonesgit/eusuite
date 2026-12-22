package com.eumeter.eumessages.desktop

import com.eumeter.eumessages.LaterWords
import com.eumeter.eumessages.Rounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Calendar

/**
 * WHAT HAPPENS LATER ON THE COMPUTER (DeskLater, the phone's Later): a conversation to answer coming back, a message
 * going at its time or waiting when nothing can take it, the rounds. Made-up people in a folder thrown away; the
 * clock is the test's, nothing is sent and no notification is raised (both are stand-ins).
 */
class LaterTest {
    @get:Rule val tmp = TemporaryFolder()
    private val T = 1_790_000_000_000L
    private var clock = T
    private val sent = ArrayList<Pair<String, String>>()
    private val told = ArrayList<Pair<String, String>>()
    private var route = true

    private fun store(): Store = Store(tmp.newFolder()).apply {
        ingest(Sources.SIGNAL, Parsed("t:Ana", "Ana", false, true, listOf(Incoming("Ana", "Shall we walk after lunch?", T - 60_000, false)), addr = "+44 7700 900123"))
        ingest(Sources.WHATSAPP, Parsed("t:Ana", "Ana", false, true, listOf(Incoming("Ana", "The same Ana, here", T - 50_000, false)), addr = "07700 900123"))
        ingest(Sources.WHATSAPP, Parsed("t:Tom", "Tom", false, true, listOf(Incoming("Tom", "Can I borrow the ladder?", T - 40_000, false))))
    }
    private fun later(s: Store) = DeskLater(s, canSend = { route }, send = { c, t -> sent += c.title to t }, tell = { a, b, _ -> told += a to b }, now = { clock })
    private fun Store.id(pkg: String, title: String) = convByKey(pkg, "t:$title")!!.id

    @Test fun aConversationToAnswerComesBackUnreadWithItsWord() {
        val s = store(); val l = later(s); val ana = s.id(Sources.SIGNAL, "Ana")
        s.markRead(ana)
        s.setRemind(ana, T + 3_600_000, "about Sunday")
        assertEquals(1, s.laterCount()); assertEquals(T + 3_600_000, l.nextAt())
        l.run()
        assertEquals("not before its time", T + 3_600_000, s.conv(ana)!!.remindAt); assertTrue(told.isEmpty())
        clock = T + 3_600_001; l.run()
        assertEquals(0L, s.conv(ana)!!.remindAt); assertEquals("", s.conv(ana)!!.remindNote)
        assertEquals(1, s.conv(ana)!!.unread)
        assertEquals(listOf("Ana" to LaterWords.meantTo("about Sunday")), told)
        assertNull("nothing waits: no timer is kept", l.nextAt())
    }

    @Test fun answeringFromHereClearsIt() {
        val s = store(); val ana = s.id(Sources.SIGNAL, "Ana")
        s.setRemind(ana, T + 3_600_000, "x")
        s.addOutgoing(ana, "Yes, by the river", T)
        assertEquals(0L, s.conv(ana)!!.remindAt)
    }

    @Test fun aMessageGoesAtItsTimeOnce() {
        val s = store(); val l = later(s); val ana = s.id(Sources.SIGNAL, "Ana")
        val p = s.addPending(ana, "Happy birthday", T + 10_000)
        assertEquals("", s.conv(ana)!!.draft)
        l.run(); assertTrue(sent.isEmpty())
        clock = T + 10_000; l.run(); l.run()
        assertEquals(listOf("Ana" to "Happy birthday"), sent)
        assertTrue(s.pending().isEmpty())
        assertFalse("taken once only", s.removePending(p))
    }

    @Test fun withNoRouteItWaitsAndSaysSoNeverSentBlind() {
        val s = store(); val l = later(s); val tom = s.id(Sources.WHATSAPP, "Tom")
        route = false
        s.addPending(tom, "The ladder is in the shed", T + 5_000)
        clock = T + 6_000; l.run(); l.run()
        assertTrue(sent.isEmpty())
        assertEquals(listOf(true), s.pending(tom).map { it.waiting })
        assertEquals(listOf("Tom" to LaterWords.couldNotGo("WhatsApp")), told)   // once: a waiting message is not told again
        assertNull(l.nextAt())
    }

    @Test fun takenBackBeforeItsTimeNothingGoes() {
        val s = store(); val l = later(s); val ana = s.id(Sources.SIGNAL, "Ana")
        val p = s.addPending(ana, "Too hasty", T + 5_000)
        assertTrue(s.removePending(p))
        clock = T + 6_000; l.run()
        assertTrue(sent.isEmpty())
    }

    @Test fun roundsHoldAndBringInOneNotification() {
        val s = store(); val l = later(s); val bus = Bus(s).also { it.rounds = l }
        val ana = s.id(Sources.SIGNAL, "Ana"); val tom = s.id(Sources.WHATSAPP, "Tom")
        assertFalse("no rounds set", l.holding())
        s.rounds = "08:30,13:00"
        assertFalse("eumessages is not the one notifying", l.holding())
        s.deliver = true
        assertTrue(l.holding())
        // held, not raised (announce would otherwise post to the desktop)
        bus.announce(ana); bus.announce(ana); bus.announce(tom)
        assertEquals(3, s.held); assertEquals(2, s.heldPeople.size)
        // at a round's time: one notification, and holding starts afresh
        clock = Calendar.getInstance().apply { timeInMillis = T; set(Calendar.HOUR_OF_DAY, 13); set(Calendar.MINUTE, 3) }.timeInMillis
        l.run(); l.run()
        assertEquals(listOf(Rounds.brought(3, 2)), told)
        assertEquals(0, s.held)
        // switched off, the times are kept
        s.roundsOn = false
        assertFalse(l.holding()); assertEquals("08:30,13:00", s.roundTimes)
    }

    @Test fun theSamePersonInAnotherProgramByNumber() {
        val s = store()
        val sig = s.conv(s.id(Sources.SIGNAL, "Ana"))!!
        assertEquals(listOf(Sources.WHATSAPP), s.samePerson(sig).map { it.pkg })
        assertTrue("no number, nobody", s.samePerson(s.conv(s.id(Sources.WHATSAPP, "Tom"))!!).isEmpty())
    }

    @Test fun aSearchListsThePeopleFirst() {
        val s = store()
        // Tom wrote "ladder"; a conversation NAMED Ladder is older, and still stands first
        s.ingest(Sources.SIGNAL, Parsed("t:Ladder club", "Ladder club", true, true, listOf(Incoming("Eve", "Thursday as usual", T - 900_000, false))))
        assertEquals(listOf("Ladder club", "Tom"), s.conversations(null, "ladder", false, false).map { it.conv.title })
        assertEquals(listOf(null, "Can I borrow the ladder?"), s.conversations(null, "ladder", false, false).map { it.snippet })
    }

    @Test fun theMirrorCountsWhatArrivedNeverWhatWasSent() {
        val s = store(); val ana = s.id(Sources.SIGNAL, "Ana")
        s.addOutgoing(ana, "Yes", T)
        val rows = s.arrivalRows(T - 3_600_000)
        assertEquals(3, rows.size)
        assertEquals(setOf("Ana", "Tom"), rows.map { it.title }.toSet())
        assertTrue(s.arrivalRows(T + 1).isEmpty())
    }

    @Test fun theHoldIsKept() {
        val s = store()
        assertEquals(0, s.holdSeconds)
        s.holdSeconds = 10
        assertEquals(10, s.holdSeconds)
    }

    @Test fun aLaterMomentIsSaidAsThePhoneSaysIt() {
        val noon = Calendar.getInstance().apply { timeInMillis = T; set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0) }.timeInMillis
        assertEquals(clock(noon + 3_600_000), momentLabel(noon + 3_600_000, noon))
        assertEquals("tomorrow " + clock(noon + 86_400_000), momentLabel(noon + 86_400_000, noon))
        assertTrue(momentLabel(noon + 3 * 86_400_000L, noon).matches(Regex("""\w{3} \d{4}/\d{2}/\d{2} .+""")))
    }
}
