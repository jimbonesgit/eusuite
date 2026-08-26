package com.eumeter.app.domain.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncStampTest {

    @Test
    fun `uid is 32 lowercase hex chars and unique`() {
        val uids = List(1000) { SyncStamp.newUid() }
        uids.forEach { assertTrue(it, it.matches(Regex("^[0-9a-f]{32}$"))) }
        assertEquals(uids.size, uids.toSet().size)
    }

    @Test
    fun `now is strictly monotonic within a process`() {
        val stamps = List(500) { SyncStamp.now() }
        stamps.zipWithNext().forEach { (a, b) -> assertTrue("$a !< $b", a < b) }
    }

    @Test
    fun `observe raises the clock floor so a regressed wall clock cannot go under it`() {
        val future = System.currentTimeMillis() + 60_000
        SyncStamp.observe(future)
        assertTrue(SyncStamp.now() > future)
    }
}
