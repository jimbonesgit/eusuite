package com.eumeter.keys.core

import com.eumeter.common.SealedCarry
import com.eumeter.keys.core.protect.ProtectKeys
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom

/** The key eusafe hands eumessages for its sealed carry (docs/EUSAFE_PROTECT.md P4). Made-up words only. */
class CarryKeyTest {
    private val words = Phrase(ByteArray(32) { it.toByte() })

    @Test fun theSameOnEveryDeviceOfTheSameWordsAndNothingElse() {
        val here = ProtectKeys.of(words).carryKey("eumessages")!!
        val there = ProtectKeys.of(Phrase(ByteArray(32) { it.toByte() })).carryKey("eumessages")!!
        assertArrayEquals(here, there)
        val otherWords = ProtectKeys.of(Phrase(ByteArray(32) { (it + 1).toByte() })).carryKey("eumessages")!!
        assertFalse(here.contentEquals(otherWords))
        // only the apps named in SealedCarry.KEYED_APPS are given one
        assertNull(ProtectKeys.of(words).carryKey("euweather"))
        assertNull(ProtectKeys.of(words).carryKey("eumessages/../eusafe"))
    }

    @Test fun neverFromWhatADeviceKeeps() {
        // Protect's backup keys kept on a device (export/import) carry no root: a stolen copy of them yields no carry key
        val kept = ProtectKeys.import(ProtectKeys.of(words).export())!!
        assertNull(kept.carryKey("eumessages"))
        // (wiped keys refuse, 2026-12-23; until then they handed out a key made from zeros, which this line only checked was not the real one)
        val k = ProtectKeys.of(words); k.wipe(); org.junit.Assert.assertTrue(runCatching { k.carryKey("eumessages") }.exceptionOrNull() is IllegalStateException)
    }

    @Test fun opensItsCarryAndNotTheVault() {
        val raw = ProtectKeys.of(words).carryKey("eumessages")!!
        val vault = VaultKeys.of(words)
        // a carry line sealed with the handed key: the vault's key id is not its id, and the vault's sealing doesn't open it
        val key = SealedCarry.Key.of(raw)!!
        assertTrue(key.id != vault.keyId)
        val line = SealedCarry.seal(key, "eumessages/threads/p", "x", SecureRandom())
        assertNotNull(line)
        assertTrue(Seal.open(vault, line) !is Seal.Opened.Ok)
        assertEquals(32, raw.size)
    }
}
