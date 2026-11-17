package com.eumeter.app.data.time

import org.junit.Assert.assertEquals
import org.junit.Test

/** The shared alarm log leads with the newest line (2026-11-17: a share cut two weeks short). */
class AlarmLogShareTest {
    @Test fun `newest line comes first and only the last lines are kept`() {
        val log = (1..10).joinToString("\n") { "line $it" } + "\n"
        assertEquals("line 10\nline 9\nline 8", AlarmLog.newestFirst(log, 3))
    }

    @Test fun `blank lines are dropped and a short log is returned whole`() {
        assertEquals("b\na", AlarmLog.newestFirst("a\n\nb\n", 400))
        assertEquals("", AlarmLog.newestFirst("", 400))
    }
}
