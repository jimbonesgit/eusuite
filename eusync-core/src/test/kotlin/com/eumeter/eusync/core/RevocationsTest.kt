package com.eumeter.eusync.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RevocationsTest {

    private fun e(id: String, at: Long = 100, wipe: Boolean = false, ack: Long = 0) =
        Revocations.Entry(writerId = id, at = at, wipeLocal = wipe, acknowledgedAt = ack)

    @Test fun `round trips through the file format`() {
        val list = listOf(e("aaa", at = 5, wipe = true), e("bbb", at = 9))
        val back = Revocations.parse(Revocations.render(list))
        assertEquals(2, back.size)
        assertEquals(5L, back.first { it.writerId == "aaa" }.at)
        assertTrue(back.first { it.writerId == "aaa" }.wipeLocal)
    }

    @Test fun `a missing or broken file revokes nobody`() {
        // Failing OPEN is the only safe default: a corrupt file must never
        // lock every device out of its own record.
        assertTrue(Revocations.parse(null).isEmpty())
        assertTrue(Revocations.parse("").isEmpty())
        assertTrue(Revocations.parse("not json").isEmpty())
        assertTrue(Revocations.parse("""{"kind":"x"}""").isEmpty())
    }

    @Test fun `a device recognises itself in the list`() {
        val list = listOf(e("aaa"), e("bbb"))
        assertEquals("aaa", Revocations.entryFor(list, "aaa")?.writerId)
        assertNull("an unlisted device is welcome", Revocations.entryFor(list, "ccc"))
        assertNull("an unknown self id cannot be revoked", Revocations.entryFor(list, null))
        assertNull(Revocations.entryFor(list, ""))
    }

    @Test fun `merging never drops a revocation`() {
        // Two devices revoking different people at once. Losing either
        // means a device that quietly keeps syncing.
        val fromA = listOf(e("aaa", at = 10))
        val fromB = listOf(e("bbb", at = 20))
        val merged = Revocations.merge(fromA, fromB)
        assertEquals(setOf("aaa", "bbb"), merged.map { it.writerId }.toSet())
    }

    @Test fun `merging keeps the richer record per device`() {
        val older = listOf(e("aaa", at = 10))
        val newer = listOf(e("aaa", at = 50, wipe = true))
        val merged = Revocations.merge(older, newer).single()
        assertEquals(50L, merged.at)
        assertTrue("a wipe request from either side survives", merged.wipeLocal)
    }

    @Test fun `an acknowledgement survives a merge with an un-acked copy`() {
        // The revoked device wrote its ack; another device's older copy
        // has none. The ack is information and must not be erased.
        val acked = listOf(e("aaa", at = 10, ack = 999))
        val plain = listOf(e("aaa", at = 10))
        assertEquals(999L, Revocations.merge(acked, plain).single().acknowledgedAt)
        assertEquals(999L, Revocations.merge(plain, acked).single().acknowledgedAt)
    }

    @Test fun `merge is order independent for the fields that matter`() {
        val x = listOf(e("aaa", at = 10, wipe = true))
        val y = listOf(e("aaa", at = 50))
        val ab = Revocations.merge(x, y).single()
        val ba = Revocations.merge(y, x).single()
        assertEquals(ab.at, ba.at)
        assertEquals(ab.wipeLocal, ba.wipeLocal)
    }

    @Test fun `a device cannot revoke itself`() {
        // Otherwise a mis-tap locks you out of your own record, and a
        // revoked device could "un-revoke" by rewriting the list.
        assertFalse(Revocations.canRevoke("aaa", "aaa"))
        assertTrue(Revocations.canRevoke("aaa", "bbb"))
        assertFalse("a blank target is not a device", Revocations.canRevoke("aaa", ""))
    }

    @Test fun `an unknown self id can still revoke others`() {
        // A device that has not yet learned its own id must not be blocked
        // from removing a lost phone.
        assertTrue(Revocations.canRevoke(null, "bbb"))
    }
}
