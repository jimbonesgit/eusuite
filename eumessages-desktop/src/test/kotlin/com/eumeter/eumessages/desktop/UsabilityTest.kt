package com.eumeter.eumessages.desktop

import com.eumeter.look.EuChips
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.sql.DriverManager

/**
 * The usability pass of 2026-11-22 (docs/USABILITY_2026-11-21.md U8, U24,
 * U27, U94): how a message written here stands is kept with its row, a
 * search lands on the message it found, a delete can be taken back until its
 * chip has gone, and a conversation can be started here.
 */
class UsabilityTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun ada(store: Store): Long =
        store.ingest(Sources.SIGNAL, Parsed("sig-ada", "Ada", false, true, listOf(Incoming("Ada", "see you at 7", 1_000, false), Incoming("Ada", "bring the map", 2_000, false)))).conv

    // ── U8: sending → sent, or not sent; a hand-off is never "sent" ─────────

    @Test fun aHandOffIsKeptAsHandedAndIsNotTheLastWord() {
        val home = tmp.newFolder(); val store = Store(home); val id = ada(store)
        store.setDraft(id, "on my way")
        val row = store.addOutgoing(id, "on my way", 3_000, SendState.HANDED, "Handed to Signal")
        val c = store.conv(id)!!
        assertEquals("bring the map", c.lastText); assertFalse(c.lastOut)          // the inbox does not say "You: on my way"
        assertEquals("", c.draft)                                                  // the hand-off opened something: the box is empty
        // kept with the row: another start of eumessages reads the same
        val again = Store(home).messages(id).last()
        assertEquals(row, again.id); assertEquals(SendState.HANDED, again.state); assertEquals("Handed to Signal", again.note)
    }

    @Test fun theProgramShowingItBackIsWhatMakesAHandOffSent() {
        val store = Store(tmp.newFolder()); val id = ada(store)
        val now = System.currentTimeMillis()
        store.addOutgoing(id, "on my way", now, SendState.HANDED, "Handed to Signal")
        // Signal's own notification (or the phone) tells of the person's message moments later
        store.ingest(Sources.SIGNAL, Parsed("sig-ada", "Ada", false, true, listOf(Incoming("", "on my way", now + 4_000, true))))
        val msgs = store.messages(id)
        assertEquals(3, msgs.size)                                                 // still one message, not two
        assertEquals(SendState.SENT, msgs.last().state); assertEquals("", msgs.last().note)
        assertEquals("on my way", store.conv(id)!!.lastText); assertTrue(store.conv(id)!!.lastOut)
    }

    @Test fun notSentStaysWithItsReasonAcrossARestartAndRetryReplacesIt() {
        val home = tmp.newFolder(); val store = Store(home); val id = ada(store)
        val row = store.addOutgoing(id, "are you there?", 3_000, SendState.SENDING)
        assertEquals("are you there?", store.conv(id)!!.lastText)                  // going: shown as the last line
        store.setSendState(row, SendState.FAILED, "The phone did not answer.")
        assertEquals("bring the map", store.conv(id)!!.lastText)                   // did not go: not the last word
        assertEquals(mapOf(id to "are you there?"), store.notSent())               // the inbox row says so
        val later = Store(home)
        later.messages(id).last().let { assertEquals(SendState.FAILED, it.state); assertEquals("The phone did not answer.", it.note) }
        // Retry: the bubble that did not go gives way to a new try
        assertNotNull(later.deleteMsg(row))
        val retry = later.addOutgoing(id, "are you there?", 4_000, SendState.SENDING)
        later.setSendState(retry, SendState.SENT)
        assertEquals(listOf(SendState.SENT, SendState.SENT, SendState.SENT), later.messages(id).map { it.state })
        assertTrue(later.notSent().isEmpty())
    }

    @Test fun aSendCutShortByClosingSaysSoAtTheNextStart() {
        val home = tmp.newFolder(); val store = Store(home); val id = ada(store)
        store.addOutgoing(id, "half way", 3_000, SendState.SENDING)
        // a second start that only asks the first to show its window opens the folder too: it changes nothing
        assertEquals(SendState.SENDING, Store(home).messages(id).last().state)
        val next = Store(home).apply { resume() }
        next.messages(id).last().let { assertEquals(SendState.FAILED, it.state); assertEquals(Store.CUT_SHORT, it.note) }
        assertEquals("bring the map", next.conv(id)!!.lastText)
    }

    @Test fun aStoreFromBeforeIsStillRead() {
        val home = tmp.newFolder()
        // the msg table as it was before send states (version 7), with a row in it
        DriverManager.getConnection("jdbc:sqlite:" + File(home, "messages.db").absolutePath).use { db ->
            db.createStatement().use { st ->
                st.execute("CREATE TABLE conv(id INTEGER PRIMARY KEY, pkg TEXT NOT NULL, key TEXT NOT NULL, title TEXT NOT NULL, grp INTEGER NOT NULL DEFAULT 0, last_time INTEGER NOT NULL DEFAULT 0, last_text TEXT NOT NULL DEFAULT '', " +
                    "last_sender TEXT NOT NULL DEFAULT '', last_out INTEGER NOT NULL DEFAULT 0, unread INTEGER NOT NULL DEFAULT 0, pinned INTEGER NOT NULL DEFAULT 0, archived INTEGER NOT NULL DEFAULT 0, draft TEXT NOT NULL DEFAULT '', " +
                    "addr TEXT NOT NULL DEFAULT '', context TEXT NOT NULL DEFAULT '', space TEXT NOT NULL DEFAULT '', raw TEXT NOT NULL DEFAULT '', color TEXT NOT NULL DEFAULT '', notify INTEGER NOT NULL DEFAULT 0, " +
                    "remind_at INTEGER NOT NULL DEFAULT 0, remind_note TEXT NOT NULL DEFAULT '', UNIQUE(pkg, key))")
                st.execute("CREATE TABLE msg(id INTEGER PRIMARY KEY, conv INTEGER NOT NULL, sender TEXT NOT NULL, text TEXT NOT NULL, time INTEGER NOT NULL, out INTEGER NOT NULL DEFAULT 0, media TEXT, star INTEGER NOT NULL DEFAULT 0, react TEXT, react_to INTEGER)")
                st.execute("INSERT INTO conv(id, pkg, key, title, last_time, last_text, last_out) VALUES(1, '${Sources.SIGNAL}', 'sig-ada', 'Ada', 2000, 'ok', 1)")
                st.execute("INSERT INTO msg(conv, sender, text, time, out) VALUES(1, 'Ada', 'hello', 1000, 0), (1, '', 'ok', 2000, 1)")
            }
        }
        val store = Store(home).apply { resume() }
        assertEquals(listOf("hello", "ok"), store.messages(1).map { it.text })
        assertEquals(listOf(SendState.SENT, SendState.SENT), store.messages(1).map { it.state })   // what was written back then reads as it always did
        assertEquals("ok", store.conv(1)!!.lastText)
        store.setSendState(store.addOutgoing(1, "new", 3_000, SendState.SENDING), SendState.FAILED, "why")
        assertEquals(SendState.FAILED, store.messages(1).last().state)
    }

    // ── U24: a hit opens at the message; next and previous ──────────────────

    private fun msg(id: Long, text: String) = Msg(id, "Ada", text, id * 1_000, false, null)

    @Test fun findingStandsOnTheNewestMatchAndStepsRoundTheEnds() {
        val msgs = listOf(msg(1, "dinner on Tuesday?"), msg(2, "bring the 50% voucher"), msg(3, "Tuesday works for dinner"), msg(4, "see you"), msg(5, "DINNER moved to tuesday night"))
        val found = Finding.matches(msgs, "tuesday  dinner")
        assertEquals(listOf(1L, 3L, 5L), found)                                    // every word, any order, any case; oldest first
        val at = Finding.start(found, null)
        assertEquals(5L, at)                                                       // the newest: the one the inbox's line showed
        assertEquals("3 of 3", Finding.count(found, at, "tuesday dinner"))
        assertEquals(3L, Finding.step(found, at, -1)); assertEquals(1L, Finding.step(found, 3L, -1))
        assertEquals(5L, Finding.step(found, 1L, -1))                              // previous from the oldest: round to the newest
        assertEquals(1L, Finding.step(found, 5L, 1))                               // next from the newest: round to the oldest
        // typing on keeps the place while it still matches; otherwise the newest of what does
        assertEquals(3L, Finding.start(Finding.matches(msgs, "works"), 3L))
        assertEquals(2L, Finding.start(Finding.matches(msgs, "voucher"), 3L))
    }

    @Test fun findingFallsBackToAnyWordAndSaysWhenThereIsNothing() {
        val msgs = listOf(msg(1, "dinner"), msg(2, "the voucher"), msg(3, "see you"))
        assertEquals(listOf(1L, 2L), Finding.matches(msgs, "dinner voucher"))      // no message holds both: those holding either
        assertEquals(emptyList<Long>(), Finding.matches(msgs, "breakfast"))
        assertEquals("No matches", Finding.count(emptyList(), null, "breakfast"))
        assertEquals("", Finding.count(emptyList(), null, " "))
        assertNull(Finding.step(emptyList(), null, 1))
        assertEquals(emptyList<Long>(), Finding.matches(msgs, ""))
    }

    @Test fun findingMarksWhereTheWordsStand() {
        assertEquals(listOf(0..5, 10..16), Finding.ranges("Dinner on Tuesday?", "tuesday dinner"))
        assertEquals(listOf(0..3), Finding.ranges("anna", "an na"))                // touching words are one mark
        assertEquals(emptyList<IntRange>(), Finding.ranges("see you", "dinner"))
    }

    // ── U94: delete, with a way back ────────────────────────────────────────

    @Test fun aDeletedConversationComesBackWholeUntilItIsFinal() {
        val store = Store(tmp.newFolder()); val id = ada(store)
        store.setPinned(id, true); store.setColor(id, "#4D9DE0"); store.setDraft(id, "half a thought")
        store.avatarFile(id).writeBytes(byteArrayOf(1, 2, 3))
        store.deleteConv(id)
        assertNull(store.conv(id)); assertTrue(store.messages(id).isEmpty())
        assertTrue(store.conversations(null, "", false, false).isEmpty()); assertTrue(store.conversations(null, "map", false, false).isEmpty())
        assertFalse(store.avatarFile(id).exists())
        assertEquals(id, store.restoreConv(id))
        val c = store.conv(id)!!
        assertTrue(c.pinned); assertEquals("#4D9DE0", c.color); assertEquals("half a thought", c.draft); assertEquals(2, c.unread)
        assertEquals(listOf("see you at 7", "bring the map"), store.messages(id).map { it.text })
        assertTrue(store.avatarFile(id).exists())
        // final: nothing to bring back, nothing left behind
        store.deleteConv(id); store.purgeConv(id)
        assertNull(store.restoreConv(id)); assertNull(store.conv(id))
    }

    @Test fun newsThatCameMeanwhileJoinsTheRestoredConversation() {
        val store = Store(tmp.newFolder()); val id = ada(store)
        store.deleteConv(id)
        // Ada writes again before Undo: a fresh conversation starts (and may be given the same number)
        val fresh = store.ingest(Sources.SIGNAL, Parsed("sig-ada", "Ada", false, true, listOf(Incoming("Ada", "are you coming?", 9_000, false)))).conv
        // …and another conversation may take the old number meanwhile
        val bo = store.ingest(Sources.SIGNAL, Parsed("sig-bo", "Bo", false, true, listOf(Incoming("Bo", "hi", 9_500, false)))).conv
        val back = store.restoreConv(id)!!
        assertEquals(listOf("see you at 7", "bring the map", "are you coming?"), store.messages(back).map { it.text })
        assertEquals("are you coming?", store.conv(back)!!.lastText)
        assertEquals(listOf("hi"), store.messages(bo).map { it.text })             // nobody else's messages moved
        assertEquals(2, store.conversations(null, "", false, false).size)
        if (fresh != back) assertNull(store.conv(fresh))
    }

    @Test fun undoOnTheChipBringsItBackAndAfterTheChipItIsFinal() {
        val store = Store(tmp.newFolder()); val chips = EuChips()
        val id = ada(store)
        Deleting.delete(store, chips, listOf(store.conv(id)!!), holdMs = 60_000)
        assertNull(store.conv(id))
        val chip = chips.notes.single()
        assertEquals("Deleted Ada", chip.text); assertEquals("Undo", chip.action)
        chips.take(chip.id)
        waitFor { store.conv(id) != null }
        assertEquals(2, store.messages(id).size)
        // not undone: once the chip's time (and a breath) has passed, it cannot come back
        Deleting.delete(store, chips, listOf(store.conv(id)!!), holdMs = 50, graceMs = 50)
        Thread.sleep(700)
        assertNull(store.restoreConv(id)); assertNull(store.conv(id))
        // …nor at the next start, for one still aside when eumessages ended
        val home = tmp.newFolder(); val first = Store(home); val other = ada(first)
        first.deleteConv(other)
        val next = Store(home).apply { resume() }
        assertNull(next.restoreConv(other)); assertNull(next.conv(other))
    }

    @Test fun oneMessageDeletedIsPutBackAsItWas() {
        val store = Store(tmp.newFolder()); val id = ada(store)
        val last = store.messages(id).last()
        store.setStar(last.id, true)
        val gone = store.deleteMsg(last.id)!!
        assertEquals(listOf("see you at 7"), store.messages(id).map { it.text }); assertEquals("see you at 7", store.conv(id)!!.lastText)
        assertTrue(store.restoreMsg(gone))
        store.messages(id).last().let { assertEquals(last.id, it.id); assertEquals("bring the map", it.text); assertTrue(it.star) }
        assertEquals("bring the map", store.conv(id)!!.lastText)
    }

    // ── U27: starting a conversation ────────────────────────────────────────

    @Test fun aConversationIsStartedOnceAndFoundAgain() {
        val store = Store(tmp.newFolder()); ada(store)
        val bo = store.startConv(Sources.WHATSAPP, "Bo", "+44 7700 900123")
        val c = store.conv(bo)!!
        assertEquals("Bo", c.title); assertEquals("+44 7700 900123", c.addr); assertEquals(Sources.WHATSAPP, c.pkg); assertEquals("", c.lastText)
        assertEquals("Bo", store.conversations(null, "", false, false).first().conv.title)      // at the top, to write in
        // the same person again — by number however spaced, or by name — is the same conversation
        assertEquals(bo, store.startConv(Sources.WHATSAPP, "", "+447700900123"))
        assertEquals(bo, store.startConv(Sources.WHATSAPP, "bo", ""))
        // the program's own notification for them later joins it
        assertEquals(bo, store.ingest(Sources.WHATSAPP, Parsed("t:Bo", "Bo", false, false, listOf(Incoming("Bo", "hello", 5_000, false)))).conv)
        // a number alone is its own name
        assertEquals("+49 30 1234567", store.conv(store.startConv(Sources.SIGNAL, " ", "+49 30 1234567"))!!.title)
    }

    @Test fun theNewFormOffersAppsByRecencyAndWhatFits() {
        val apps = NewChat.apps(listOf(Source("org.telegram.messenger", true, 9, 0), Source("desktop:thunderbird", true, 8, 0), Source(Sources.WHATSAPP, true, 5, 0), Source("com.discord", false, 4, 0)))
        assertEquals(listOf("org.telegram.messenger", Sources.WHATSAPP, Sources.SIGNAL), apps)  // heard-from first, mail and switched-off ones left out, Signal always offered
        assertTrue(NewChat.ready(Sources.SIGNAL, "Ada", "")); assertTrue(NewChat.ready(Sources.SIGNAL, "", "+44 7700 900123"))
        assertFalse(NewChat.ready(Sources.SIGNAL, " ", "12")); assertFalse(NewChat.ready("", "Ada", ""))
        val store = Store(tmp.newFolder()); val id = ada(store); store.setAddr(id, "+44 7700 900123")
        val known = store.conversations(Sources.SIGNAL, "", false, false).map { it.conv }
        assertEquals(listOf(id), NewChat.fits(known, "ad", "").map { it.id })
        assertEquals(listOf(id), NewChat.fits(known, "", "7700 9").map { it.id })
        assertTrue(NewChat.fits(known, "a", "").isEmpty())
    }

    @Test fun whatIsTypedIsKeptWithoutRedrawingEveryList() {
        val home = tmp.newFolder(); val store = Store(home)
        val before = store.version.value
        store.setPrefQuiet("ui.search", "dinner"); store.setPrefQuiet(NewChat.NAME, "Bo")
        assertEquals(before, store.version.value)
        Store(home).let { assertEquals("dinner", it.pref("ui.search")); assertEquals("Bo", it.pref(NewChat.NAME)) }
    }

    private fun waitFor(what: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!what() && System.currentTimeMillis() < end) Thread.sleep(20)
        assertTrue(what())
    }
}
