package com.eumeter.eumessages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MailViewTest {
    private fun conv(id: Long, time: Long, pinned: Boolean = false, kind: Int = Rules.MESSAGES) = Hit(
        Conv(id, "p", "k$id", "T$id", false, time, "", "", false, 0, pinned, false, "", "", "", "", "", 0, 0, "", kind), null,
    )
    private fun thread(id: String, time: Long) = MailView.Thread(id, "a", "INBOX", "s", "f", "f@x", "", time, 0, 1)

    @Test fun defaultIsTwoSides() {
        assertEquals(MailView.Shows.TWO_SIDES, MailView.DEFAULT)
        assertEquals(MailView.Shows.TWO_SIDES, MailView.Shows.of(99))
    }

    @Test fun eachSideListsItsOwnKind() {
        assertNull(MailView.kindFor(MailView.Shows.ONE_PLACE, emailSide = false))
        assertEquals(Rules.MESSAGES, MailView.kindFor(MailView.Shows.TWO_SIDES, emailSide = false))
        assertEquals(Rules.EMAILS, MailView.kindFor(MailView.Shows.TWO_SIDES, emailSide = true))
        assertEquals(Rules.MESSAGES, MailView.kindFor(MailView.Shows.MAIL_ELSEWHERE, emailSide = true))
    }

    @Test fun onePlaceMixesNewestFirstPinnedOnTop() {
        val t = System.currentTimeMillis() - 1_000_000   // real times: one that cannot be counts as undated (MailTimeTest)
        val rows = MailView.mix(listOf(conv(1, t + 100), conv(2, t + 300), conv(3, t + 50, pinned = true)), listOf(thread("m1", t + 200), thread("m2", t + 400)))
        val order = rows.map { if (it is MailView.Row.Conv) "c" + it.item.conv.id else "m" + (it as MailView.Row.Mail).thread.id }
        assertEquals(listOf("c3", "mm2", "c2", "mm1", "c1"), order)
    }

    @Test fun readsTheSeamsJsonAndSkipsJunk() {
        val ts = MailView.threads("""[{"id":"7","account":"a","subject":"Hi","from":"Ann","time":5,"unread":2},{"subject":"no id"},3]""")
        assertEquals(1, ts.size); assertEquals("Hi", ts[0].subject); assertEquals(2, ts[0].unread); assertEquals(1, ts[0].count)
        assertTrue(MailView.threads("not json").isEmpty())
        assertTrue(MailView.threads(null).isEmpty())
    }

    @Test fun inboxesDefaultToEveryInboxAndDropGoneOnes() {
        val accts = MailView.accounts("""[{"id":"a","address":"a@x","folders":[{"id":"INBOX","name":"Inbox","inbox":true},{"id":"Work","name":"Work"}]},
            {"id":"b","name":"B","folders":[{"id":"INBOX","name":"Inbox","inbox":true}]}]""")
        assertEquals(listOf("a/INBOX", "b/INBOX"), MailView.chosen(accts, null).map { it.id })
        assertEquals(listOf("a/Work"), MailView.chosen(accts, setOf("a/Work", "gone/INBOX")).map { it.id })
        assertNull(MailView.only(null))
        assertEquals(listOf("a/Work", "b/INBOX"), MailView.only(setOf("b/INBOX", "a/Work")))
    }
}
