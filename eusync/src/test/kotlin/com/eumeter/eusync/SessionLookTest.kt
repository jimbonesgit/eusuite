package com.eumeter.eusync

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The look made every minute while a session runs (T87): what Drive's feed says decides; only where it cannot say are the folders looked into, and no oftener than before. */
class SessionLookTest {
    @Test fun `the feed decides, and without it every three minutes at most`() {
        assertTrue(EusyncWorker.peekGoesOn(true, 1_000))
        assertFalse(EusyncWorker.peekGoesOn(false, 3_600_000))
        assertFalse(EusyncWorker.peekGoesOn(null, 60_000))
        assertTrue(EusyncWorker.peekGoesOn(null, 180_000))
    }
}
