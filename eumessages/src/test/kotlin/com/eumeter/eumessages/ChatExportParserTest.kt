package com.eumeter.eumessages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class ChatExportParserTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int = 0) =
        Calendar.getInstance(utc).apply { clear(); set(y, mo - 1, d, h, mi, s) }.timeInMillis
    private fun parse(text: String, name: String? = null, dayFirst: Boolean = true) =
        ChatExportParser.parse(text.lineSequence(), name, dayFirst, utc)

    @Test fun androidDayFirstWithContinuationAndSystemLines() {
        val e = parse(
            """
            31/12/2023, 21:15 - Messages and calls are end-to-end encrypted. No one outside of this chat can read them.
            31/12/2023, 21:15 - Ana: Happy new year
            and a second line
            31/12/2023, 21:15 - Ben: You too: see you soon
            01/01/2024, 09:02 - Ana: <Media omitted>
            01/01/2024, 09:03 - Ben: IMG-20240101-WA0003.jpg (file attached)
            01/01/2024, 09:04 - Ana joined using this group's invite link
            """.trimIndent(), "WhatsApp Chat with Ana.txt",
        )!!
        assertEquals("Ana", e.title)
        assertEquals(listOf("Ana", "Ben"), e.participants)
        assertEquals(4, e.messages.size)
        assertEquals("Happy new year\nand a second line", e.messages[0].text)
        assertEquals(at(2023, 12, 31, 21, 15), e.messages[0].time)
        assertEquals("You too: see you soon", e.messages[1].text)
        assertEquals("same minute keeps order", at(2023, 12, 31, 21, 15) + 1, e.messages[1].time)
        assertEquals("[media]", e.messages[2].text)
        assertEquals("[picture]", e.messages[3].text)
        assertEquals("IMG-20240101-WA0003.jpg", e.messages[3].attachment)
    }

    @Test fun androidMonthFirstTwelveHour() {
        val e = parse("12/31/23, 9:15 PM - Ana: hi\n1/2/24, 12:05 AM - Ben: late", dayFirst = true)!!
        assertEquals(at(2023, 12, 31, 21, 15), e.messages[0].time)
        assertEquals("the 31 settles month-first for the whole file", at(2024, 1, 2, 0, 5), e.messages[1].time)
    }

    @Test fun iphoneBracketsWithSecondsAndDots() {
        val e = parse("‎[31.12.23, 21:15:07] Ana: hi\n[01.01.24, 08:00:00] Ben: ‎<attached: 00000012-PHOTO-2024-01-01-08-00-00.jpg>")!!
        assertEquals(at(2023, 12, 31, 21, 15, 7), e.messages[0].time)
        assertEquals("00000012-PHOTO-2024-01-01-08-00-00.jpg", e.messages[1].attachment)
    }

    @Test fun ambiguousDatesFollowThePhone() {
        assertEquals(at(2024, 4, 3, 10, 0), parse("3/4/24, 10:00 - Ana: x", dayFirst = true)!!.messages[0].time)
        assertEquals(at(2024, 3, 4, 10, 0), parse("3/4/24, 10:00 - Ana: x", dayFirst = false)!!.messages[0].time)
    }

    @Test fun yearFirst() {
        assertEquals(at(2024, 3, 4, 10, 0), parse("2024-03-04, 10:00 - Ana: x")!!.messages[0].time)
    }

    @Test fun signalPerChatExport() {
        val e = parse(
            """
            Chat export: Ana
            Exported on: 2026-01-03 09:00:00
            ====================
            [2026-01-02 10:00:00] Ana: hello
            [2026-01-02 10:01:00] You: [Image: media/2026-01-02-12.jpg] look at this
            --- 2026-01-02 10:02:00 Ana set disappearing messages to 1 week ---
            [2026-01-02 10:03:00] Ana: nice
            """.trimIndent(), "chat.txt",
        )!!
        assertTrue(e.signal)
        assertEquals("Ana", e.title)
        assertEquals(3, e.messages.size)
        assertEquals(at(2026, 1, 2, 10, 0), e.messages[0].time)
        assertEquals("2026-01-02-12.jpg", e.messages[1].attachment)
        assertEquals("look at this", e.messages[1].text)
        assertEquals("the event line is nobody's words and ends the message above it", "nice", e.messages[2].text)
        assertTrue("You" in e.participants)
    }

    @Test fun signalWholeHistoryJson() {
        val lines = listOf(
            """{"version":"1","backupTimeMs":"1767400000000"}""",
            """{"recipient":{"id":"1","self":{}}}""",
            """{"recipient":{"id":"2","contact":{"e164":"447700900123","profileGivenName":"Ana","profileFamilyName":"Lopez"}}}""",
            """{"recipient":{"id":"3","destination":{"group":{"snapshot":{"title":{"title":"Family"}}}}}}""",
            """{"chat":{"id":"10","recipientId":"2"}}""",
            """{"chat":{"id":"11","recipientId":"3"}}""",
            """{"chatItem":{"chatId":"10","authorId":"2","dateSent":"1767300000000","incoming":{},"standardMessage":{"text":{"body":"hello"}}}}""",
            """{"chatItem":{"chatId":"10","authorId":"1","dateSent":"1767300060000","outgoing":{},"standardMessage":{"text":{"body":"hi Ana"}}}}""",
            """{"chatItem":{"chatId":"11","authorId":"2","dateSent":"1767300120000","item":{"standardMessage":{"attachments":[{}]}}}}""",
            """{"chatItem":{"chatId":"11","authorId":"2","dateSent":"1767300180000","updateMessage":{}}}""",
            "not json at all",
        )
        val convs = ArrayList<Triple<String, Boolean, String>>()
        val landed = HashMap<Long, MutableList<Incoming>>()
        val r = SignalExport.import(
            lines.joinToString("\n").byteInputStream(),
            { t, g, a -> convs += Triple(t, g, a); convs.size.toLong() },
            { sender, text, time, out -> Incoming(sender, text, time, out) },
            { c, l -> landed.getOrPut(c) { ArrayList() } += l; l.size },
        )
        assertEquals(2, r.conversations); assertEquals(3, r.messages)
        assertEquals(Triple("Ana Lopez", false, "+447700900123"), convs[0])
        assertEquals(Triple("Family", true, ""), convs[1])
        assertEquals(listOf(false, true), landed[1L]!!.map { it.out })
        assertEquals("Ana Lopez", landed[1L]!![0].sender)
        assertEquals("[attachment]", landed[2L]!![0].text)
    }

    @Test fun ordinaryTextIsNotAnExport() {
        assertNull(parse("just a note I shared\nwith two lines"))
        assertTrue(ChatExportParser.isPicture("a.JPG"))
    }
}
