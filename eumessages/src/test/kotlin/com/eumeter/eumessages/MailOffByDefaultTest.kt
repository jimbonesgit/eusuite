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
        assertTrue(MailView.sameSender(MailView.Captured("Annie", "ANN@x.org", ""), t))
        assertFalse("another address is another sender, whatever the name", MailView.sameSender(MailView.Captured("Ann Lee", "ann@other.org", ""), t))
        assertTrue(MailView.sameSender(MailView.Captured("ann lee", "", ""), t))
        assertTrue("a notification that names only the address", MailView.sameSender(MailView.Captured("ann@x.org", "", ""), t))
        assertFalse(MailView.sameSender(MailView.Captured("", "", ""), t))
    }

    @Test fun noClockInTheRuleSoALateFetchIsNeverADuplicate() {
        // Jim, 2026-11-22: no duplicates. eumail lists Ann's thread; her mail was announced days after it was
        // sent (a mail app that had not fetched): still the one row, eumail's. Conv's time plays no part.
        val threads = listOf(thread("Ann Lee", "ann@x.org", "Invoice 12", 10 * hour))
        for (announced in listOf(10 * hour, 13 * hour, 300 * hour)) {
            val ann = conv(1, "Ann Lee", "ann@x.org", "Invoice 12", announced)
            assertTrue(MailView.withoutDoubles(listOf(ann), threads) { MailView.captured(it) }.isEmpty())
        }
        // nobody of that name or address in eumail's list: the notification's row is the only one, and stays
        assertFalse(MailView.doubled(MailView.Captured("Bob", "bob@x.org", "Lunch?"), threads))
    }

    @Test fun aMailToAnAccountEumailDoesNotHoldStaysVisible() {
        val threads = listOf(thread("Ann Lee", "ann@x.org", "Holiday", 10 * hour))
        val held = setOf("me@home.org")
        // the mail app says which account the mail came to, and eumail has no such account: eumail cannot show it
        assertFalse(MailView.doubled(MailView.Captured("Ann Lee", "ann@x.org", "Invoice 12", account = "me@work.org"), threads, held))
        // to an account eumail holds, however the notification writes it
        assertTrue(MailView.doubled(MailView.Captured("Ann Lee", "ann@x.org", "Invoice 12", account = "Me@Home.org"), threads, held))
        assertTrue(MailView.doubled(MailView.Captured("Ann Lee", "ann@x.org", "Invoice 12", account = "Home <me@home.org>"), threads, held))
        // no account named (or a name, not an address), or eumail did not say which it holds: the sender decides
        assertTrue(MailView.doubled(MailView.Captured("Ann Lee", "ann@x.org", "Invoice 12"), threads, held))
        assertTrue(MailView.doubled(MailView.Captured("Ann Lee", "ann@x.org", "Invoice 12", account = "Work"), threads, held))
        assertTrue(MailView.doubled(MailView.Captured("Ann Lee", "ann@x.org", "Invoice 12", account = "me@work.org"), threads, held = null))
        // a conversation carries the account its notification named
        val c = conv(1, "Ann Lee", "ann@x.org", "Invoice 12", 0).copy(context = "me@work.org")
        assertEquals(listOf(c), MailView.withoutDoubles(listOf(c), threads, held) { MailView.captured(it) })
    }

    @Test fun theAccountsEumailShowsAreThoseOfTheChosenInboxes() {
        val accts = MailView.accounts("""[{"id":"a","address":"Me@Home.org","folders":[{"id":"INBOX","name":"Inbox","inbox":true}]},
            {"id":"b","address":"me@work.org","folders":[{"id":"INBOX","name":"Inbox","inbox":true}]}]""")
        assertEquals(setOf("me@home.org", "me@work.org"), MailView.heldAddresses(accts, null))
        assertEquals(setOf("me@work.org"), MailView.heldAddresses(accts, setOf("b/INBOX")))
        assertEquals("eumail silent: not known, which is not the same as none", null, MailView.heldAddresses(emptyList(), null))
        assertEquals(null, MailView.heldAddresses(null, null))
    }

    @Test fun theSubjectIsASecondWayToTheSameMail() {
        val threads = listOf(thread("Ann Lee", "ann@x.org", "Weekly minutes", 10 * hour))
        // the phone's contacts call her "Mum" and the notification gives no address: the subject in its words tells
        assertTrue(MailView.doubled(MailView.Captured("Mum", "", "Re: Weekly Minutes — see attached"), threads))
        // another writer in the same thread: eumail's row is that thread
        assertTrue(MailView.doubled(MailView.Captured("Bob", "", "Re: weekly minutes"), threads))
        // a subject too short to tell one mail from another is nobody's
        assertFalse(MailView.doubled(MailView.Captured("Mum", "", "Hi there"), listOf(thread("Ann Lee", "ann@x.org", "Hi", 0))))
        // two different addresses are two senders, whatever the subject
        assertFalse(MailView.doubled(MailView.Captured("Bob", "bob@y.org", "Weekly minutes"), threads))
    }

    // ── stop showing mail; who is told once ─────────────────────────────────

    @Test fun onlyWhoseMailWasAlreadyShowingIsToldOnce() {
        assertFalse("a new install, or one that never had mail: nothing to say", MailView.keptHintDue(alone = false, fromEumail = false))
        assertTrue(MailView.keptHintDue(alone = true, fromEumail = false))
        assertTrue(MailView.keptHintDue(alone = false, fromEumail = true))
    }

    @Test fun stoppingSaysWhereItIsTurnedBackOn() {
        assertEquals("Stop showing mail here", MailView.STOP_TITLE)
        assertTrue(MailView.SETTINGS_TITLE in MailView.STOP_DONE && "Settings" in MailView.STOP_DONE)
        // both switches off is messages only, whatever was chosen: what the one act leaves
        assertEquals(MailView.Shows.MAIL_ELSEWHERE, MailView.inForce(alone = false, fromEumail = false, chosen = MailView.Shows.ONE_PLACE))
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
