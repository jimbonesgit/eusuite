package com.eumeter.eumessages.desktop

import com.eumeter.eumessages.ByApp
import com.eumeter.eumessages.HomeView
import com.eumeter.eumessages.Kinds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.sql.DriverManager

/** By app, Sent, Reactions and communities against real SQLite (the rules alone: ByAppTest on the phone's side). */
class HomeTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = System.currentTimeMillis()
    private fun ago(days: Int, m: Int = 0) = now - days * ByApp.DAY - m * 60_000L
    private val viber = "com.viber.voip"; private val tg = "org.telegram.messenger"

    private fun Store.says(pkg: String, title: String, text: String, time: Long, group: Boolean = false, who: String = title, out: Boolean = false, context: String = "") =
        ingest(pkg, Parsed("t:$title", title, group, true, listOf(Incoming(if (out) "" else who, text, time, out)), context = context)).conv

    private fun order(s: Store) = ByApp.order(s.uses(s.lastByApp().map { it.pkg to it.time }), s.byAppHand)

    @Test fun theOrderIsWhatWasAnsweredAndOpenedNotWhatIsLoud() {
        val s = Store(tmp.newFolder())
        for (d in 0..5) s.says(tg, "Choir", "note $d", ago(d, 5), group = true, who = "Tom")     // loud, only received
        s.says(Sources.SIGNAL, "Ana", "hello", ago(3)); s.says(Sources.SIGNAL, "Ana", "hi back", ago(3, -1), out = true)   // answered
        s.says(viber, "Tom", "old", ago(60))
        assertEquals(ByApp.Order(listOf(Sources.SIGNAL, tg), listOf(viber)), order(s))
        // opened on two days weighs more than one answer
        val g = s.says(Sources.WHATSAPP, "Grandma", "call me", ago(2))
        s.noteUse(g, ByApp.OPENED, ago(1)); s.noteUse(g, ByApp.OPENED, ago(2))
        assertEquals(listOf(Sources.WHATSAPP, Sources.SIGNAL, tg), order(s).shown)
        // a place by hand wins, and is kept
        s.byAppHand = ByApp.moved(order(s).shown, s.byAppHand, 2, 0)
        assertEquals(tg, order(Store(s.home)).shown.first())
    }

    @Test fun anAppsRowSaysWhoWroteLastItsUnreadAndWhatCanBeDone() {
        val s = Store(tmp.newFolder())
        s.says(tg, "Choir", "Friday at six", ago(0, 5), group = true, who = "Tom")
        val r = DeskApps.rows(s, null) { true }.single()
        assertEquals("Tom in Choir", r.who); assertEquals("Friday at six", r.line); assertEquals(1, r.unread); assertEquals(ByApp.Reach.READ, r.reach)
        assertFalse(r.linkable)
    }

    @Test fun sentIsEverythingOfMineNewestFirst() {
        val s = Store(tmp.newFolder())
        val ana = s.says(Sources.SIGNAL, "Ana", "hello", ago(2)); s.says(Sources.SIGNAL, "Ana", "hi back", ago(1), out = true)
        s.addOutgoing(ana, "on my way", now, SendState.FAILED, "no phone")
        s.says(Sources.WHATSAPP, "Choir", "I'll bring the keys", ago(0, 9), group = true, out = true)
        val sent = s.sent(50)
        assertEquals(listOf("on my way", "I'll bring the keys", "hi back"), sent.map { it.text })
        assertEquals(listOf("Ana", "Choir", "Ana"), sent.map { it.to }); assertEquals("Not sent", sent[0].note)
        assertEquals(listOf("I'll bring the keys"), s.sent(50, Sources.WHATSAPP).map { it.text })
    }

    @Test fun aReactionWhoseMessageIsNotHeldIsStillThere() {
        val s = Store(tmp.newFolder())
        val ana = s.says(Sources.WHATSAPP, "Ana", "hello", ago(2)); s.says(Sources.WHATSAPP, "Ana", "See you at six", ago(1), out = true)
        s.says(Sources.WHATSAPP, "Ana", "Reacted 👍 to \"See you at six\"", ago(0, 9))
        s.says(Sources.WHATSAPP, "Tom", "Reacted ❤️ to \"a message from long ago\"", ago(0, 3))
        val (lost, held) = s.reactions(50)
        assertEquals("See you at six", held.about); assertEquals("Ana reacted 👍", held.says); assertEquals(s.messages(ana)[1].id, held.at)
        assertNull(lost.about); assertEquals("Reacted ❤️ to \"a message from long ago\"", lost.of); assertEquals(lost.id, lost.at)
        // neither is listed as something sent
        assertEquals(listOf("See you at six"), s.sent(50).map { it.text })
        assertTrue(s.contentKinds().containsAll(listOf(Kinds.SENT, Kinds.REACTIONS)))
    }

    @Test fun communitiesFromTheTitleTheLineUnderItAndThePhone() {
        val s = Store(tmp.newFolder())
        s.says(Sources.WHATSAPP, "Elm Street: Parking", "free again", ago(0, 9), group = true, who = "Tom")
        s.says(Sources.WHATSAPP, "Elm Street: Announcements", "Meeting", ago(0, 8), group = true, who = "Ana")
        s.says(Sources.WHATSAPP, "Gardening", "seeds", ago(0, 7), group = true, who = "Ana", context = "Elm Street")
        s.says(Sources.WHATSAPP, "Choir", "hi", ago(0, 6), group = true, who = "Tom")
        fun filed() = s.conversations(null, "", false, false).associate { it.conv.title to it.conv.space.takeIf { _ -> it.conv.community } }
        assertEquals(mapOf("Elm Street: Parking" to "Elm Street", "Elm Street: Announcements" to "Elm Street", "Gardening" to "Elm Street", "Choir" to null), filed())
        assertTrue(s.hasCommunities())
        // findable by the community's name
        assertEquals(3, s.conversations(null, "elm street", false, false).size)
        // the phone says where the choir belongs; it stops saying it, and the choir comes out
        val choir = Sources.WHATSAPP to "t:Choir"
        s.fileFromPhone(mapOf(choir to "School"), emptySet()); assertEquals("School", filed()["Choir"])
        s.fileFromPhone(emptyMap(), setOf(choir)); assertNull(filed()["Choir"])
        // by hand stays by hand
        s.setSpace(s.convByKey(choir.first, choir.second)!!.id, "Friends")
        s.fileFromPhone(mapOf(choir to "School"), emptySet())
        assertEquals("Friends", s.convByKey(choir.first, choir.second)!!.space); assertEquals(listOf("Friends"), s.spaces(own = true))
    }

    @Test fun whatWasHeldBeforeThisVersionIsFiledAtTheUpgrade() {
        val home = tmp.newFolder()
        Store(home).apply {
            says(Sources.WHATSAPP, "Gardening", "seeds", ago(1), group = true, who = "Ana"); says(Sources.WHATSAPP, "Choir", "hi", ago(1), group = true, who = "Tom")
        }
        DriverManager.getConnection("jdbc:sqlite:" + File(home, "messages.db").absolutePath).use { db ->
            db.createStatement().use {
                it.execute("DROP TABLE IF EXISTS gone_conv"); it.execute("DROP TABLE used")
                it.execute("UPDATE conv SET context='Elm Street' WHERE title='Gardening'"); it.execute("UPDATE conv SET space='Friends' WHERE title='Choir'")
                it.execute("ALTER TABLE conv DROP COLUMN space_auto"); it.execute("PRAGMA user_version=10")
            }
        }
        val s = Store(home)
        val by = s.conversations(null, "", false, false).associate { it.conv.title to it.conv }
        assertEquals("Elm Street", by.getValue("Gardening").space); assertTrue(by.getValue("Gardening").community)
        assertEquals("Friends", by.getValue("Choir").space); assertFalse(by.getValue("Choir").community)      // grouped by hand: left alone
    }

    @Test fun theOldSwitchAndTheOldThirdViewAreNotKept() {
        // each app for itself is everyone's home now (shared Places): the inbox has the list, and it is on
        val s = Store(tmp.newFolder()); s.setPref("frame", "1"); s.setPref("look.home", "2")
        try { Look.load(s); assertEquals(HomeView.LIST, Look.state.value.home); assertTrue(Look.state.value.inbox); assertEquals("", s.pref("frame")) }
        finally { Look.set(s) { it.copy(home = HomeView.LIST) } }
    }

    @Test fun thePlaceAndTheInboxSwitchAreKept() {
        val home = tmp.newFolder(); val s = Store(home)
        try {
            Look.load(s); Look.set(s) { it.copy(inbox = false) }; s.place = Sources.SIGNAL
            val again = Store(home); Look.load(again)
            assertFalse(Look.state.value.inbox); assertEquals(Sources.SIGNAL, again.place)
            // the place kept is honoured only while it exists; the inbox switched off is no place
            val order = ByApp.Order(listOf(Sources.WHATSAPP, Sources.SIGNAL), emptyList())
            assertEquals(Sources.SIGNAL, com.eumeter.eumessages.Places.at(again.place, order, Look.state.value.inbox))
            assertEquals(Sources.WHATSAPP, com.eumeter.eumessages.Places.at(com.eumeter.eumessages.Places.INBOX, order, Look.state.value.inbox))
        } finally { Look.set(s) { it.copy(inbox = true) } }
    }
}
