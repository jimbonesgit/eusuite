package com.eumeter.ui.time

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** U116: the ring sound is in the alarm's plain form, so "More" holds the message alone and never the sound. */
class AlarmFormMoreTest {
    @Test fun `a fresh alarm offers only the message under More`() {
        val revealed = alarmFormRevealed(message = "")
        assertTrue(revealed.isEmpty())
        assertEquals(listOf("message" to "Message on ring"), alarmFormMore(revealed))
    }

    @Test fun `an alarm with a message shows it and More has nothing left`() {
        val revealed = alarmFormRevealed(message = "Take the bread out")
        assertEquals(setOf("message"), revealed)
        assertTrue(alarmFormMore(revealed).isEmpty())
    }

    @Test fun `the ring sound is never behind More`() {
        assertTrue(alarmFormMore(emptySet()).none { it.second == "Ring sound" })
    }
}
