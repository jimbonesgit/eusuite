package com.eumeter.eumessages

import org.junit.Assert.assertEquals
import org.junit.Test

/** Jim, 2026-11-21: the unread count follows Messages / Email / one place; Mark all read undoes exactly. */
class UnreadBySideTest {
    private fun thread(id: String, unread: Int) = MailView.Thread(id, "a", "INBOX", "s", "f", "f@x", "", 0, unread, 1)

    /** eumessages' own unread conversations: 3 messages, 2 mails announced by mail apps. */
    private val held: (Int?) -> Int = { kind -> when (kind) { Rules.MESSAGES -> 3; Rules.EMAILS -> 2; else -> 5 } }
    private val eumail = listOf(thread("a", 2), thread("b", 0), thread("c", 1))

    @Test fun messagesSideCountsMessagesOnly() {
        assertEquals(3, MailView.unreadShown(MailView.Shows.TWO_SIDES, emailSide = false, held, eumail))
    }

    @Test fun emailSideCountsMailHeldAndEumailsUnreadThreads() {
        assertEquals(2 + 2, MailView.unreadShown(MailView.Shows.TWO_SIDES, emailSide = true, held, eumail))
    }

    @Test fun onePlaceCountsBoth() {
        assertEquals(5 + 2, MailView.unreadShown(MailView.Shows.ONE_PLACE, emailSide = false, held, eumail))
    }

    @Test fun mailKeptInEumailCountsMessagesOnly() {
        assertEquals(3, MailView.unreadShown(MailView.Shows.MAIL_ELSEWHERE, emailSide = false, held, eumail))
        assertEquals(3, MailView.unreadShown(MailView.Shows.MAIL_ELSEWHERE, emailSide = true, held, eumail))
    }

    @Test fun widgetSaysWhatItCounts() {
        assertEquals("unread in Messages", widgetSide(4, Rules.MESSAGES))
        assertEquals("unread conversations", widgetSide(4, null))
        assertEquals("unread conversation", widgetSide(1, null))
        // mail off: the app has no side called "Messages", so the widget says the plain thing (Jim, 2026-11-22)
        assertEquals("unread conversations", widgetSide(4, Rules.MESSAGES, sides = false))
        assertEquals("unread conversation", widgetSide(1, Rules.MESSAGES, sides = false))
    }

    @Test fun snapshotKeepsOnlyWhatWasUnreadWithItsCount() {
        val s = ReadSnapshot.of(listOf(1L to 3, 2L to 0, 3L to 1))
        assertEquals(mapOf(1L to 3, 3L to 1), s.counts)
        assertEquals(2, s.size)
    }

    @Test fun undoPutsEachCountBackExactly() {
        val s = ReadSnapshot.of(listOf(1L to 3, 3L to 1))
        assertEquals(mapOf(1L to 3, 3L to 1), s.toRestore(mapOf(1L to 0, 3L to 0)))
    }

    @Test fun undoAddsWhatArrivedSinceAndSkipsWhatIsGone() {
        val s = ReadSnapshot.of(listOf(1L to 3, 3L to 1))
        // conversation 1 had one new message since; conversation 3 was deleted
        assertEquals(mapOf(1L to 4), s.toRestore(mapOf(1L to 1)))
    }

    @Test fun chipSaysWhereTheReadsWent() {
        assertEquals("12 marked read", ReadReach.chip(12, emptyList(), emptyList()))
        assertEquals("12 marked read · also in Text messages, Signal, eumail",
            ReadReach.chip(12, listOf("Text messages", "Signal", "Signal", "eumail"), emptyList()))
        assertEquals("3 marked read · also in Signal · WhatsApp stays unread there",
            ReadReach.chip(3, listOf("Signal"), listOf("WhatsApp", "WhatsApp")))
        assertEquals("5 marked read · WhatsApp, Telegram stay unread there", ReadReach.chip(5, emptyList(), listOf("WhatsApp", "Telegram")))
        assertEquals("5 marked read · WhatsApp +2 stay unread there", ReadReach.chip(5, emptyList(), listOf("WhatsApp", "Telegram", "Slack")))
        // the desktop: a place is "on", an app "in"
        assertEquals("4 marked read · also on the phone, in eumail", ReadReach.chip(4, listOf("the phone", "eumail"), emptyList()))
    }

    @Test fun anOlderEumailIsSaidPlainly() {
        assertEquals("3 marked read · also in Signal · this eumail can't mark mail yet", ReadReach.chip(3, listOf("Signal"), emptyList(), mailCant = true))
        assertEquals("Also in eumail", ReadReach.mailLine(true))
        assertEquals("This eumail can't mark mail yet", ReadReach.mailLine(false))
    }

    @Test fun aConversationsMenuSaysWhereItGoes() {
        assertEquals("Also in Signal", ReadReach.readLine("Signal", null))
        assertEquals("Here only · WhatsApp stays unread there", ReadReach.readLine(null, "WhatsApp"))
        assertEquals("Also on the phone", ReadReach.readLine("the phone", null))
        assertEquals("Also in Text messages", ReadReach.unreadLine("Text messages"))
        assertEquals("Here only", ReadReach.unreadLine(null))
    }

    @Test fun eachSourceHasOneRoute() {
        // own clients are always told; another app only by its button and the person's rule; else here only
        assertEquals(Reading.Route.SMS, Reading.route(Sms.PKG, "k", smsApp = true, signalOwns = false, tellApp = false, appHasButton = false))
        assertEquals(Reading.Route.HERE_ONLY, Reading.route(Sms.PKG, "k", smsApp = false, signalOwns = false, tellApp = true, appHasButton = true))
        assertEquals(Reading.Route.SIGNAL, Reading.route(SIGNAL, "aci:x", smsApp = false, signalOwns = true, tellApp = false, appHasButton = false))
        assertEquals(Reading.Route.HERE_ONLY, Reading.route("com.whatsapp", "k", smsApp = false, signalOwns = false, tellApp = false, appHasButton = true))
        assertEquals(Reading.Route.APP_BUTTON, Reading.route("com.whatsapp", "k", smsApp = false, signalOwns = false, tellApp = true, appHasButton = true))
        assertEquals(Reading.Route.HERE_ONLY, Reading.route("com.whatsapp", "k", smsApp = false, signalOwns = false, tellApp = true, appHasButton = false))
    }
}
