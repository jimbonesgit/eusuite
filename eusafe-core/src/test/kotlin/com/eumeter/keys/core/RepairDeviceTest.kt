package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom

class RepairDeviceTest {

    private fun found(r: PhraseRepair.Result, p: Phrase): String {
        assertTrue("not repaired: $r", r is PhraseRepair.Result.Found)
        assertEquals(p, (r as PhraseRepair.Result.Found).phrase)
        return r.change
    }

    @Test fun findsOneWrongRealWord() {
        val p = Phrase.generate(); val id = setOf(VaultKeys.of(p).keyId)
        val w = p.words().toMutableList(); w[9] = if (w[9] == "zoo") "zone" else "zoo"
        assertTrue(found(PhraseRepair.repair(w.joinToString(" "), id), p).contains("word 10"))
    }

    @Test fun findsOneUnrecognisableOrQuestionedWord() {
        val p = Phrase.generate(); val id = setOf(VaultKeys.of(p).keyId)
        val w = p.words().toMutableList(); w[0] = "xqzv"
        found(PhraseRepair.repair(w.joinToString(" "), id), p)
        w[0] = "?"
        found(PhraseRepair.repair(w.joinToString(" "), id), p)
    }

    @Test fun findsAMissingWord() {
        val p = Phrase.generate(); val id = setOf(VaultKeys.of(p).keyId)
        val w = p.words().toMutableList(); w.removeAt(17)
        assertTrue(found(PhraseRepair.repair(w.joinToString(" "), id), p).contains("missing"))
    }

    @Test fun findsTwoSwappedNeighbours() {
        var p: Phrase
        do { p = Phrase.generate() } while (p.words()[4] == p.words()[5])
        val w = p.words().toMutableList(); val t = w[4]; w[4] = w[5]; w[5] = t
        found(PhraseRepair.repair(w.joinToString(" "), setOf(VaultKeys.of(p).keyId)), p)
    }

    @Test fun neverGuessesWithoutAVaultToConfirm() {
        val p = Phrase.generate()
        val w = p.words().toMutableList(); w[3] = "?"
        assertEquals(PhraseRepair.Result.NotFound, PhraseRepair.repair(w.joinToString(" "), emptySet()))
    }

    @Test fun twoMistakesAreNotGuessed() {
        val p = Phrase.generate(); val id = setOf(VaultKeys.of(p).keyId)
        val w = p.words().toMutableList(); w[1] = "?"; w[2] = "?"
        assertEquals(PhraseRepair.Result.NotFound, PhraseRepair.repair(w.joinToString(" "), id))
    }

    @Test fun deviceRecordRoundTrips() {
        val d = DeviceRecord("0011223344556677", "a85b1cc58c8c556e", "content://x", "Drive/eumeter/eulock", null, 30)
        assertEquals(d.toString(), DeviceRecord.parse(d.toJson()).toString())
        val told = d.copy(quickOffered = true, clipTold = true)
        assertEquals(told.toString(), DeviceRecord.parse(told.toJson()).toString())
        // A record written before these existed: nothing offered yet, unless quick unlock is already on.
        val old = """{"deviceId":"0011223344556677","keyId":"a85b1cc58c8c556e","quick":null,"lockMinutes":5}"""
        assertEquals(false, DeviceRecord.parse(old)!!.quickOffered)
        assertEquals(true, DeviceRecord.parse(old.replace("null", """{"type":"x"}"""))!!.quickOffered)
        assertNull(DeviceRecord.parse("{}"))
        assertNull(DeviceRecord.parse("not json"))
    }

    @Test fun passphraseWrapOpensOnlyWithTheRightPassphraseAndDevice() {
        val e = Phrase.generate().entropy()
        val blob = PassphraseWrap.wrap(e, "this computer".toCharArray(), "dev1", SecureRandom(), cost = Hard.LIGHT)
        assertEquals(e.toHex(), PassphraseWrap.unwrap(blob, "this computer".toCharArray(), "dev1")!!.toHex())
        assertNull(PassphraseWrap.unwrap(blob, "this computeR".toCharArray(), "dev1"))
        assertNull(PassphraseWrap.unwrap(blob, "this computer".toCharArray(), "dev2"))
    }

    @Test fun passphraseWrapDefaultsToStrongStretching() {
        val blob = PassphraseWrap.wrap(ByteArray(32), "x".toCharArray(), "d")
        assertEquals("passphrase-argon2id", blob.getString("type"))
        assertEquals("argon2id", blob.getString("kdf"))
        assertEquals("64 MiB", 65_536, blob.getInt("m")); assertEquals(3, blob.getInt("t")); assertEquals(1, blob.getInt("p"))
        assertFalse("PBKDF2's field is not written", blob.has("rounds"))
        assertEquals(16, java.util.Base64.getDecoder().decode(blob.getString("salt")).size)
        assertFalse("what is written now is not stale", PassphraseWrap.stale(blob))
    }
}
