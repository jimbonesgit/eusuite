package com.eumeter.eumessages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Jim, 2026-11-22: eumessages is for messages; mail is off until one of
 * Settings › Mail's two switches is on, and with both on no mail shows twice.
 */
class MailOffByDefaultTest {
    private val hour = 60 * 60 * 1000L
    private fun thread(from: String, address: String, subject: String, time: Long, unread: Int = 1) =
        MailView.Thread("<$subject@$time>", "a", "INBOX", subject, from, address, "", time, unread, 1)
    private fun conv(id: Long, title: String, addr: String, text: String, time: Long, kind: Int = Rules.EMAILS) =
        Conv(id, "com.google.android.gm", "k$id", title, false, time, text, title, false, 1, false, false, "", addr, "", "", "", 0, 0, "", kind)

    // ── the default ─────────────────────────────────────────────────────────

    @Test fun nothingSwitchedOnIsMessagesOnlyWhateverWasChosenBefore() {
        for (chosen in MailView.Shows.entries) {
            val shows = MailView.inForce(alone = false, fromEumail = false, chosen = chosen)
            assertEquals(MailView.Shows.MAIL_ELSEWHERE, shows)
            // no Email tab's worth of anything: only messages are listed, and eumail's threads are not
            assertEquals(Rules.MESSAGES, MailView.kindFor(shows, emailSide = true))
            assertFalse(MailView.listsMail(shows, emailSide = true))
        }
    }

    @Test fun eitherSwitchAloneBringsMailInTheChosenWay() {
        assertEquals(MailView.Shows.TWO_SIDES, MailView.inForce(alone = true, fromEumail = false, chosen = MailView.DEFAULT))
        assertEquals(MailView.Shows.ONE_PLACE, MailView.inForce(alone = false, fromEumail = true, chosen = MailView.Shows.ONE_PLACE))
        assertEquals(MailView.Shows.ONE_PLACE, MailView.inForce(alone = true, fromEumail = true, chosen = MailView.Shows.ONE_PLACE))
    }

    @Test fun aSwitchOnIsTheWholeConsentEvenOverAnOldMailStaysInEumail() {
        assertEquals(MailView.DEFAULT, MailView.inForce(alone = false, fromEumail = true, chosen = MailView.Shows.MAIL_ELSEWHERE))
        assertFalse("whether mail shows is the switches' business, not a third choice", MailView.Shows.MAIL_ELSEWHERE in MailView.Shows.offered)
    }

    @Test fun onlyWhoSetEumailsMailUpOnPurposeKeepsIt() {
        // never touched: the new default, with or without eumail
        assertFalse(MailView.hadEumailOnPurpose(pickedShows = null, pickedInboxes = false, eumailHere = true))
        assertFalse(MailView.hadEumailOnPurpose(null, false, eumailHere = false))
        // picked how it shows, eumail here
        assertTrue(MailView.hadEumailOnPurpose(MailView.Shows.ONE_PLACE, false, eumailHere = true))
        assertTrue(MailView.hadEumailOnPurpose(MailView.Shows.TWO_SIDES, false, eumailHere = true))
        // picked "Mail stays in eumail": that was choosing not to see it here
        assertFalse(MailView.hadEumailOnPurpose(MailView.Shows.MAIL_ELSEWHERE, false, eumailHere = true))
        // picked how notification mail shows, with no eumail: says nothing about eumail
        assertFalse(MailView.hadEumailOnPurpose(MailView.Shows.ONE_PLACE, false, eumailHere = false))
        // picked which inboxes
        assertTrue(MailView.hadEumailOnPurpose(null, pickedInboxes = true, eumailHere = false))
    }

    // ── both on: no mail twice ──────────────────────────────────────────────

    @Test fun theSameMailShowsOnceAsEumails() {
        val now = 100 * hour
        val threads = listOf(thread("Ann Lee", "ann@x.org", "Minutes", now - 60_000))
        val ann = conv(1, "Ann Lee", "ann@x.org", "Minutes — see attached", now)
        val bob = conv(2, "Bob", "bob@x.org", "Lunch?", now)
        val chat = conv(3, "Ann Lee", "", "see you", now, kind = Rules.MESSAGES)
        val left = MailView.withoutDoubles(listOf(ann, bob, chat), threads) { MailView.captured(it) }
        assertEquals("eumail's row stands for Ann's mail; Bob's mail and Ann's chat stay", listOf(2L, 3L), left.map { it.id })
    }

    @Test fun withoutEumailsThreadsNothingStepsAside() {
        val convs = listOf(conv(1, "Ann Lee", "ann@x.org", "Minutes", 5 * hour))
        assertEquals(convs, MailView.withoutDoubles(convs, emptyList()) { MailView.captured(it) })
    }

    @Test fun sendersMatchByAddressWhenBothGiveOneElseByName() {
        val t = thread("Ann Lee", "ann@x.org", "Minutes", 10 * hour)
        assertTrue(MailView.sameSender(MailView.Captured("Annie", "ANN@x.org", "", 0), t))
        assertFalse("another address is another sender, whatever the name", MailView.sameSender(MailView.Captured("Ann Lee", "ann@other.org", "", 0), t))
        assertTrue(MailView.sameSender(MailView.Captured("ann lee", "", "", 0), t))
        assertTrue("a notification that names only the address", MailView.sameSender(MailView.Captured("ann@x.org", "", "", 0), t))
        assertFalse(MailView.sameSender(MailView.Captured("", "", "", 0), t))
    }

    @Test fun aMailEumailDoesNotHoldStaysVisible() {
        val now = 100 * hour
        // the same sender wrote days ago to an eumail account, and now to an account eumail doesn't hold
        val old = listOf(thread("Ann Lee", "ann@x.org", "Holiday", now - 72 * hour))
        assertFalse(MailView.doubled(MailView.Captured("Ann Lee", "ann@x.org", "Invoice 12", now), old))
        // …unless the notification's words carry that thread's subject: then it is that mail
        assertTrue(MailView.doubled(MailView.Captured("Ann Lee", "ann@x.org", "Re: Holiday — yes!", now), old))
        // a mail fetched a while after it was sent is still the same mail
        assertTrue(MailView.doubled(MailView.Captured("Ann Lee", "ann@x.org", "Invoice 12", now), listOf(thread("Ann Lee", "ann@x.org", "Invoice 12", now - hour))))
    }

    @Test fun theUnreadCountLeavesTheDoublesOut() {
        val held: (Int?) -> Int = { kind -> when (kind) { Rules.MESSAGES -> 3; Rules.EMAILS -> 2; else -> 5 } }
        val eumail = listOf(thread("Ann", "ann@x.org", "s", 0, unread = 1))
        // one of the two unread mail conversations is eumail's thread again: counted once
        assertEquals(1 + 1, MailView.unreadShown(MailView.Shows.TWO_SIDES, emailSide = true, held, eumail, doubles = 1))
        assertEquals(4 + 1, MailView.unreadShown(MailView.Shows.ONE_PLACE, emailSide = false, held, eumail, doubles = 1))
        // the Messages side never held them
        assertEquals(3, MailView.unreadShown(MailView.Shows.TWO_SIDES, emailSide = false, held, eumail, doubles = 1))
    }

    @Test fun theWordsSayWhatEachSwitchTurnsOnAndNeverPushEumail() {
        assertEquals("Mail", MailView.SETTINGS_TITLE)
        assertEquals("Show mail here by itself", MailView.ALONE_TITLE)
        assertEquals("Show mail from eumail", MailView.EUMAIL_TITLE)
        assertEquals("eumail is not on this phone.", MailView.eumailAbsent("phone"))
        assertFalse("install" in MailView.eumailAbsent("phone").lowercase())
        assertFalse("eumail" in MailView.EMPTY_ALONE)
    }
}
