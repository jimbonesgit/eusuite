package com.eumeter.keys.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom

class KeysSealTest {

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }

    @Test fun hkdfMatchesRfc5869() {
        val ikm = ByteArray(22) { 0x0b }
        assertEquals(
            "3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865",
            Hkdf.derive(ikm, ByteArray(13) { it.toByte() }, ByteArray(10) { (0xf0 + it).toByte() }, 42).toHex(),
        )
        assertEquals(
            "8da4e775a563c18f715f802a063c5a31b8a11f5c5ee1879ec3454e5f3c738d2d9d201395faa4b61a96c8",
            Hkdf.derive(ikm, ByteArray(0), ByteArray(0), 42).toHex(),
        )
    }

    /** PINNED FOREVER: changing the derivation would orphan every phrase ever written down. */
    @Test fun keyIdsArePinned() {
        assertEquals("c60998f8c158339e", VaultKeys.keyIdOf(ByteArray(32)))
        assertEquals("a85b1cc58c8c556e", VaultKeys.keyIdOf(hex("68a79eaca2324873eacc50cb9c6eca8cc68ea5d936f98787c60c7ebc74e6ce7c")))
    }

    /** A line sealed by an independent implementation (Python `cryptography`) opens. */
    @Test fun opensALineSealedElsewhere() {
        val keys = VaultKeys.of(hex("68a79eaca2324873eacc50cb9c6eca8cc68ea5d936f98787c60c7ebc74e6ce7c"))
        val o = Seal.open(keys, GOLDEN_LINE)
        assertTrue(o.toString(), o is Seal.Opened.Ok)
        val j = JSONObject(String((o as Seal.Opened.Ok).plain, Charsets.UTF_8))
        assertEquals("Golden", j.getString("title"))
        assertEquals("correct horse", j.getString("password"))
    }

    @Test fun sealsAndOpens() {
        val keys = VaultKeys.of(Phrase.generate())
        val line = Seal.seal(keys, "hello".toByteArray(), SecureRandom())
        assertTrue(line.startsWith("EL1 ${keys.keyId} "))
        assertEquals("hello", String((Seal.open(keys, line) as Seal.Opened.Ok).plain))
    }

    @Test fun everyAlteredCharacterIsCaught() {
        val keys = VaultKeys.of(Phrase.generate())
        val line = Seal.seal(keys, "a secret worth keeping".toByteArray(), SecureRandom())
        val body = line.lastIndexOf(' ') + 1
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        // The last base64 group can carry unused bits, so stop before it.
        for (i in body until line.length - 4) {
            val swapped = alphabet[(alphabet.indexOf(line[i]) + 1) % alphabet.length]
            val bad = line.substring(0, i) + swapped + line.substring(i + 1)
            val o = Seal.open(keys, bad)
            assertTrue("altered char $i opened", o !is Seal.Opened.Ok)
        }
    }

    @Test fun cutOffLinesAreDamagedNotFatal() {
        val keys = VaultKeys.of(Phrase.generate())
        val line = Seal.seal(keys, "x".repeat(200).toByteArray(), SecureRandom())
        for (n in listOf(line.length - 1, line.length - 10, 30, 22)) {
            assertEquals(Seal.Opened.Damaged, Seal.open(keys, line.take(n)))
        }
    }

    @Test fun recognisesOtherPhrasesAndNewerFormats() {
        val a = VaultKeys.of(Phrase.generate()); val b = VaultKeys.of(Phrase.generate())
        val line = Seal.seal(a, "x".toByteArray(), SecureRandom())
        assertEquals(Seal.Opened.OtherKey(a.keyId), Seal.open(b, line))
        assertEquals(Seal.Opened.NewerFormat("EL2"), Seal.open(a, line.replaceFirst("EL1", "EL2")))
        assertEquals(Seal.Opened.NotALine, Seal.open(a, ""))
        assertEquals(Seal.Opened.Damaged, Seal.open(a, "hello there"))   // said, not passed over (2026-12-14)
    }

    @Test fun theKeyIdCannotBeMovedToAnotherLine() {
        // Same key, different claimed id → refused (the id is bound into the tag).
        val keys = VaultKeys.of(Phrase.generate())
        val line = Seal.seal(keys, "x".toByteArray(), SecureRandom())
        val forged = line.replace(keys.keyId, "0000000000000000")
        assertTrue(Seal.open(keys, forged) is Seal.Opened.OtherKey)
    }

    /** What a secret's holder says of itself when printed (an error's words, a log someone adds one day) is never the secret. */
    @Test fun whatIsPrintedOfASecretsHolderIsNeverTheSecret() {
        val e = ByteArray(32) { (it + 1).toByte() }
        val phrase = Phrase(e)
        val keys = VaultKeys.of(e)
        val draft = EntryDraft(title = "TITLE-x", user = "USER-x", password = "PASSWORD-x", urls = listOf("https://URL-x.example"), notes = "NOTES-x", totp = "TOTP-x",
            fields = listOf(EntryVersion.Field("PIN", "FIELD-x", true)))
        val parked = ParkedEditor("u", draft, 1)
        val printed = listOf(phrase, keys, draft, draft.fields[0], parked, listOf(draft), Import.Item("k", draft, category = "Login")).joinToString("\n") { it.toString() }
        for (secret in listOf("PASSWORD-x", "NOTES-x", "TOTP-x", "FIELD-x", "USER-x") + phrase.words().filter { it.length > 4 } + e.toHex() + Hkdf.derive(e, "eulock/v1".toByteArray(), "vault-key".toByteArray(), 32).toHex())
            assertFalse("\"$secret\" in: $printed", printed.contains(secret))
    }

    companion object {
        const val GOLDEN_LINE = "EL1 a85b1cc58c8c556e AQIDBAUGBwgJCgsMmluAwtY1UwOrdmesHVfSx9P6yulfbzy4uxyraUCqJysP9vGMapTpauMgpeKeBE/dNl7t0VPJvgpnQ7IWWu8Yg4HjizjGJ0NDz7tkz5QkzZhfGDMkSo47ysJ/gYqLPCZ3XAy70U/FjqZ+WFVnJAZt3+7PCQGmn7Y1uPyflRYVDoSV+GrjN9EBAyvWSp7rU3RTsatUReqyanMDZQ3cdCfYc9hef4/o0iEvhug4H240ZJbrwaTd7RAs4A6VQgOD2sIsMCJ/PoTRVUWBBp8DAOYzIFqxzI0HVovA76YpCvHdTNX5frdGNUOjDhGwvBbzfaB6BIS/6cTJlY/s92J2DSQFPggHJ8qeIgU="
    }
}
