package com.eumeter.euclock.core

import com.eumeter.euclock.core.Quietening.Companion.QUICK
import com.eumeter.euclock.core.Quietening.Companion.REST
import com.eumeter.euclock.core.Quietening.Companion.SETTLE
import com.eumeter.euclock.core.Quietening.Companion.WINDOW
import org.junit.Assert.assertEquals
import org.junit.Test

/** Music started while the metronome ticks is quietened too (2026-12-25). */
class QuieteningTest {
    @Test fun aPlayerStartedLaterIsAskedOnceItHasTheSound() {
        assertEquals(SETTLE, Quietening().again(5_000))
    }

    @Test fun songAfterSongOverALongPracticeIsAskedAtOnceEachTime() {
        val q = Quietening()
        repeat(50) { assertEquals(SETTLE, q.again(it * 180_000L)) }
    }

    @Test fun aPlayerThatKeepsTakingTheSoundBackIsLeftForAWhile() {
        val q = Quietening()
        repeat(QUICK) { assertEquals(SETTLE, q.again(it * 500L)) }
        assertEquals(REST, q.again(QUICK * 500L))
        assertEquals(SETTLE, q.again(QUICK * 500L + REST))
    }

    @Test fun oldAsksAreForgotten() {
        val q = Quietening()
        repeat(QUICK) { q.again(it * 100L) }
        assertEquals(SETTLE, q.again(WINDOW + QUICK * 100L))
    }
}
