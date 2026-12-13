package com.eumeter.ui.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionUseTest {
    private val m = 60_000L

    @Test fun clipsStretchesToTheSpan() {
        val ev = listOf(
            SessionUse.Event("screen", "", 0, 30 * m),            // half inside
            SessionUse.Event("app", "a", 10 * m, 25 * m),         // 10 min inside
            SessionUse.Event("app", "b", 20 * m, 21 * m),         // all inside
            SessionUse.Event("app", "b", 90 * m, 95 * m),         // outside
            SessionUse.Event("unlock", "", 16 * m, 16 * m),
            SessionUse.Event("unlock", "", 60 * m, 60 * m),       // outside (end is exclusive)
        )
        val s = SessionUse.summarise(ev, 15 * m, 60 * m, messages = null)
        assertEquals(15 * m, s.screenMs)
        assertEquals(1, s.unlocks)
        assertEquals(listOf("a" to 10 * m, "b" to 1 * m), s.apps)
        assertNull(s.messages)
    }

    @Test fun countsMessagesByApp() {
        val msgs = listOf(SessionUse.Event("arrival", "wa", 5 * m, 5 * m), SessionUse.Event("arrival", "wa", 6 * m, 6 * m),
            SessionUse.Event("arrival", "sig", 7 * m, 7 * m), SessionUse.Event("arrival", "wa", 99 * m, 99 * m))
        val s = SessionUse.summarise(emptyList(), 0, 60 * m, msgs)
        assertEquals(mapOf("wa" to 2, "sig" to 1), s.messages)
        assertEquals(3, s.messageCount)
        assertTrue(!s.isEmpty)
        assertTrue(SessionUse.summarise(emptyList(), 0, 60 * m, emptyList()).isEmpty)
    }

    // ── The rows behind each figure of "During it" ──────────────────────────

    private val from = 15 * m
    private val to = 60 * m
    private val events = listOf(
        SessionUse.Event("screen", "", 0, 30 * m),            // 15 min inside, began before
        SessionUse.Event("screen", "", 40 * m, 45 * m),       // 5 min, all inside
        SessionUse.Event("screen", "", 61 * m, 70 * m),       // after: not a row
        SessionUse.Event("app", "a", 10 * m, 25 * m),
        SessionUse.Event("app", "a", 41 * m, 42 * m),
        SessionUse.Event("app", "b", 20 * m, 21 * m),
        SessionUse.Event("app", "b", 90 * m, 95 * m),
        SessionUse.Event("unlock", "", 16 * m, 16 * m),
        SessionUse.Event("unlock", "", 41 * m, 41 * m),
        SessionUse.Event("unlock", "", 60 * m, 60 * m),       // the end is not included
    )
    private val arrivals = listOf(
        SessionUse.Event("arrival", "wa", 20 * m, 20 * m), SessionUse.Event("arrival", "wa", 30 * m, 30 * m),
        SessionUse.Event("arrival", "sig", 50 * m, 50 * m), SessionUse.Event("arrival", "wa", 5 * m, 5 * m),
    )
    private val summary = SessionUse.summarise(events, from, to, arrivals)
    private fun behind(kind: SessionUse.FigureKind, subject: String = "") =
        SessionUse.behind(SessionUse.Figure(kind, subject), summary.window!!, { "app-$it" }, { "t${it / m}" })

    @Test fun `every figure's rows are the ones it was counted from and add up to it`() {
        val screen = behind(SessionUse.FigureKind.SCREEN)
        assertEquals(summary.screenMs.toDouble(), screen.figure!!, 0.0)
        assertEquals(listOf(40 * m, 0L), screen.rows.map { it.entry.timestamp })          // newest first; the one after is not there
        assertEquals("2 stretches · total 20m", screen.tally)
        // the stretch that began before the session says what part counted, and of what
        assertEquals("15m inside the session, of a stretch from t0 to t30 (30m)", screen.rows[1].extra)
        assertEquals("5m", screen.rows[0].extra)

        val unlocks = behind(SessionUse.FigureKind.UNLOCKS)
        assertEquals(summary.unlocks, unlocks.rows.size)
        assertEquals(listOf(41 * m, 16 * m), unlocks.rows.map { it.entry.timestamp })
        assertEquals("2 unlocks", unlocks.tally)

        // each app of the list under More
        summary.apps.forEach { (pkg, ms) ->
            val app = behind(SessionUse.FigureKind.APP, pkg)
            assertEquals(ms.toDouble(), app.figure!!, 0.0)
            assertEquals("app-$pkg", app.title)
            assertTrue(app.rows.all { it.entry.valueText == "app-$pkg" })
        }
        assertEquals(2, behind(SessionUse.FigureKind.APP, "a").rows.size)
        assertEquals(1, behind(SessionUse.FigureKind.APP, "b").rows.size)                 // b's later stretch is outside
    }

    @Test fun `messages are the arrivals inside the session, by app, most first`() {
        val all = behind(SessionUse.FigureKind.MESSAGES)
        assertEquals(summary.messageCount, all.rows.size)
        assertEquals(summary.messageCount.toDouble(), all.figure!!, 0.0)
        assertEquals(listOf("app-wa", "app-sig"), all.groups.map { it.label })
        assertEquals(listOf(2, 1), all.groups.map { it.rows.size })
        assertEquals("3 messages · 2 apps", all.tally)
        summary.messages!!.forEach { (pkg, n) -> assertEquals(n, behind(SessionUse.FigureKind.MESSAGES_FROM, pkg).rows.size) }
        // nothing is said of who or what: a row is the app and the moment
        assertTrue(all.rows.all { it.entry.note == null && it.extra == null })
    }

    @Test fun `the line's figures are the summary's, each with its door, and lengths are written to the second`() {
        val figs = sessionDuringFigures(summary)
        assertEquals(listOf("screen on 20m", "2 unlocks", "3 messages arrived"), figs.map { it.first })
        assertEquals(listOf(SessionUse.FigureKind.SCREEN, SessionUse.FigureKind.UNLOCKS, SessionUse.FigureKind.MESSAGES), figs.map { it.second.kind })
        assertEquals("40s", SessionUse.span(40_000))
        assertEquals("5m 12s", SessionUse.span(312_000))
        assertEquals("5m", SessionUse.span(300_000))
        assertEquals("1h 02m", SessionUse.span(3_750_000))
        // a summary made before windows were kept has no doors, and still reads
        assertNull(SessionUse.Summary(0, 0, emptyList(), null).window)
    }
}
