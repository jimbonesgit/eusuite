package com.eumeter.eumessages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The picker's faces are bounded by count and by weight, the one unused longest going first. */
class FaceCacheTest {
    private fun cache(count: Int = 3, bytes: Long = 1_000) = FaceCache<String, ByteArray>(count, bytes) { it.size.toLong() }

    @Test fun itNeverHoldsMoreThanItsCount() {
        val c = cache(count = 3)
        for (i in 1..50) c["k$i"] = ByteArray(10)
        assertEquals(3, c.size); assertEquals(30L, c.heldBytes)
        assertNull(c["k47"]); assertNotNull(c["k48"]); assertNotNull(c["k50"])
    }

    @Test fun itNeverHoldsMoreThanItsWeight() {
        val c = cache(count = 100, bytes = 1_000)
        for (i in 1..50) c["k$i"] = ByteArray(300)
        assertEquals(3, c.size); assertTrue(c.heldBytes <= 1_000)
    }

    @Test fun theOneUnusedLongestGoesFirst() {
        val c = cache(count = 3)
        c["a"] = ByteArray(1); c["b"] = ByteArray(1); c["c"] = ByteArray(1)
        assertNotNull(c["a"])                      // looked at again: now the newest
        c["d"] = ByteArray(1)
        assertNull(c["b"]); assertNotNull(c["a"]); assertNotNull(c["c"]); assertNotNull(c["d"])
    }

    @Test fun aFacePutAgainIsWeighedOnce() {
        val c = cache()
        c["a"] = ByteArray(400); c["a"] = ByteArray(100)
        assertEquals(1, c.size); assertEquals(100L, c.heldBytes)
    }

    @Test fun aFaceHeavierThanTheWholeBoundIsStillShown() {
        val c = cache(bytes = 1_000)
        c["a"] = ByteArray(10); c["big"] = ByteArray(5_000)
        assertNotNull(c["big"]); assertNull(c["a"]); assertEquals(1, c.size)
        c["b"] = ByteArray(10)
        assertNull(c["big"]); assertNotNull(c["b"]); assertEquals(10L, c.heldBytes)
    }

    @Test fun manyThreadsAtOnceKeepItWhole() {
        val c = cache(count = 8, bytes = 10_000)
        val ts = (1..8).map { t -> Thread { for (i in 1..2_000) { c["t$t-$i"] = ByteArray(7); c["t$t-${i - 1}"] } } }
        ts.forEach { it.start() }; ts.forEach { it.join() }
        assertTrue(c.size <= 8); assertEquals(c.size * 7L, c.heldBytes)
    }
}
