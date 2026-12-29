package com.eumeter.eumessages

import com.eumeter.eumessages.ByApp.Order
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The home's places: each app for itself, the shared inbox by its switch, where a tap in it goes. The rules both apps share. */
class PlacesTest {
    private val wa = "com.whatsapp"; private val sig = "org.thoughtcrime.securesms"; private val old = "com.viber.voip"
    private val order = Order(listOf(wa, sig), listOf(old))

    @Test fun eachAppForItselfIsWhereItStartsNeverTheInboxUnasked() {
        assertEquals(wa, Places.at("", order, inbox = true))
        assertEquals(wa, Places.at("", order, inbox = false))
    }

    @Test fun itOpensWhereItWasLeftWhileThatStillExists() {
        assertEquals(sig, Places.at(sig, order, true))
        assertEquals(Places.INBOX, Places.at(Places.INBOX, order, true))
        assertEquals(Places.APPS, Places.at(Places.APPS, order, false))
        assertEquals(old, Places.at(old, order, true))                        // an app out of the strip, opened from All apps
        assertEquals(wa, Places.at("gone.app", order, true))
    }

    @Test fun theInboxSwitchedOffIsNoPlace() {
        assertEquals(wa, Places.at(Places.INBOX, order, inbox = false))
    }

    @Test fun withNoAppYetThereIsOnlyTheInboxPage() {
        assertEquals(Places.INBOX, Places.at(wa, Order(emptyList(), emptyList()), inbox = false))
        assertEquals(Places.APPS, Places.at("", Order(emptyList(), listOf(old)), inbox = true))   // only apps long unused: none is "the one used"
    }

    @Test fun theStripIsInboxThenAppsByUseThenAllApps() {
        fun row(p: String, unread: Int) = ByApp.Row(p, p, ByApp.Reach.REPLY, "", "", 0, unread)
        val rows = listOf(row(old, 2), row(sig, 0), row(wa, 3))
        val on = stripEntries(order, rows, wa, inbox = true, inboxUnread = 5)
        assertEquals(listOf(Places.INBOX, wa, sig, Places.APPS), on.map { it.place })
        assertEquals(listOf(5, 3, 0, 2), on.map { it.unread })                // All apps carries what the strip does not show
        assertTrue(on.first().quiet)                                         // the inbox's sum is no news of its own
        assertEquals(listOf(wa, sig, Places.APPS), stripEntries(order, rows, wa, inbox = false, inboxUnread = 5).map { it.place })
        // an app opened from All apps stands in the strip while it is the place
        assertEquals(listOf(wa, sig, old, Places.APPS), stripEntries(order, rows, old, false, 0).map { it.place })
        assertEquals(0, stripEntries(order, rows, old, false, 0).last().unread)
    }

    @Test fun anAppsPlaceSaysWhatIsNotHere() {
        assertTrue(ByApp.lacks("WhatsApp", ByApp.Reach.REPLY)!!.contains("what you write in WhatsApp itself"))
        assertTrue(ByApp.lacks("Slack", ByApp.Reach.READ)!!.startsWith("Not here: answering"))
        assertTrue(ByApp.lacks("Signal", ByApp.Reach.HERE, ByApp.Own.SIGNAL)!!.contains("writing to a Signal group"))
        assertNull(ByApp.lacks("WhatsApp", ByApp.Reach.HERE, ByApp.Own.PAGE))
    }

    @Test fun byAppIsNoLongerAViewOfTheInbox() {
        assertEquals(HomeView.LIST, HomeView.of(HomeView.BY_APP))
        assertEquals(HomeView.GRID, HomeView.of(HomeView.GRID))
    }
}
