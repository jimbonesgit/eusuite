package com.eumeter.eumessages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * THE RULES AND WORDS THE PHONE NOW SHARES WITH THE COMPUTER (2026-12-22): how a thread reads further back, the
 * picture viewer's wheel, the line a handed file leaves, the Messages switch, and what an import says and makes.
 * One copy, compiled by both; every name here is made up.
 */
class SharedWithTheComputerTest {
    @Test fun aThreadReadsFurtherBackOnlyNearItsOldestAndOnlyOnce() {
        assertEquals(80, ThreadPages.FIRST); assertEquals(200, ThreadPages.MORE)
        assertEquals(80, ThreadPages.toReach(80, 12))
        assertEquals("a message far back: read to it and a little past", 320, ThreadPages.toReach(80, 300))
        assertTrue(ThreadPages.due(more = true, asked = 80, wanted = 80, rowsFromOldest = 3))
        assertFalse(ThreadPages.due(true, 80, 80, ThreadPages.NEAR + 1))
        assertFalse(ThreadPages.due(false, 80, 80, 0))
        assertFalse("the page asked for is still being read", ThreadPages.due(true, 80, 280, 0))
    }

    @Test fun theWheelZoomsInOneWayAndBackTheOther() {
        assertEquals(PictureZoom.NOTCH, PictureZoom.wheel(-1f), 0f)
        assertEquals(1f, PictureZoom.wheel(-1f) * PictureZoom.wheel(1f), 0.0001f)
    }

    @Test fun aHandedFileLeavesItsNameNeverSaidToBeSent() {
        assertEquals("[file: map.pdf]", Handing.line(listOf("map.pdf"), " "))
        assertEquals("[3 files]\nfor Sunday", Handing.line(listOf("a", "b", "c"), "for Sunday"))
        assertEquals("“map.pdf”", Handing.what(listOf("map.pdf"))); assertEquals("2 files", Handing.what(listOf("a", "b")))
    }

    @Test fun eachKindHasItsOwnSwitchAndItsOwnReason() {
        assertTrue(KindSwitch.taken(KindSwitch.MESSAGES, messagesOn = true, emailsOn = false))
        assertFalse(KindSwitch.taken(KindSwitch.MESSAGES, messagesOn = false, emailsOn = true))
        assertTrue(KindSwitch.taken(KindSwitch.EMAILS, messagesOn = false, emailsOn = true))
        assertEquals("Messages are switched off.", KindSwitch.offReason(KindSwitch.MESSAGES))
        assertEquals("Emails are switched off.", KindSwitch.offReason(KindSwitch.EMAILS))
        for (t in listOf(KindSwitch.ABOUT, KindSwitch.SWITCH_ABOUT, KindSwitch.PASSED_ABOUT, KindSwitch.passedNone("an app"))) assertFalse(t, '—' in t)
    }

    private fun export(title: String?, signal: Boolean = false, vararg m: ExportMsg) = ChatExport(title, m.map { it.sender }.distinct(), m.toList(), signal)

    @Test fun anImportKnowsWhoThePersonIsOnlyWhereTheFileSaysSo() {
        val two = export("Ana", false, ExportMsg("Ana", "hi", 1_767_300_000_000, null), ExportMsg("Ben", "hello", 1_767_300_060_000, "IMG-1.jpg"))
        assertEquals("of two, the one the chat is not named after", "Ben", ImportWords.me(two))
        assertNull(ImportWords.me(two.copy(title = "Walkers")))
        assertEquals("You", ImportWords.me(export("Ana", true, ExportMsg("You", "hi", 1, null), ExportMsg("Ana", "yes", 2, null))))
        assertTrue(ImportWords.summary(two, 0).startsWith("2 messages, ")); assertTrue(ImportWords.summary(two, 3).endsWith(", 3 pictures."))
        val used = HashSet<String>()
        val made = ImportWords.messages(two, "Ben", mapOf("IMG-1.jpg" to "kept1", "IMG-2.jpg" to "kept2"), used) { s, t, time, out, media -> Incoming(s, t, time, out, media) }
        assertEquals(listOf("Ana", ""), made.map { it.sender }); assertEquals(listOf(false, true), made.map { it.out })
        assertEquals("kept1", made[1].media); assertEquals("only the pictures a message carries are marked", setOf("kept1"), used)
        assertTrue(ImportWords.messages(two, ImportWords.NOBODY, emptyMap(), used) { _, _, _, out, _ -> out }.none { it })
    }

    @Test fun whatBringingInSignalsHistorySays() {
        assertEquals("Nothing readable was found in that file.", ImportWords.signalSaid(null))
        assertEquals("Nothing readable was found in that file.", ImportWords.signalSaid(Imported(0, 0)))
        assertEquals("Brought in 12 new messages across 3 conversations.", ImportWords.signalSaid(Imported(3, 12)))
    }
}
