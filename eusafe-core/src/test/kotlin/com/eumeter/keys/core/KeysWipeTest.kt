package com.eumeter.keys.core

import com.eumeter.keys.core.protect.ProtectKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

/**
 * A KEY BEING WIPED IS NEVER HALF USED (2026-12-23). A lock wipes the vault's key on one thread while another may be
 * sealing with it: an unsaved editor's draft put away as eusafe locks, a save still running. The key's bytes were
 * checked ("not wiped") and then copied, two steps with nothing between them and the wipe. A seal that had passed the
 * check could take zeros, or half the key and half zeros, and what it sealed (the text someone was typing) opened
 * with nothing afterwards. Every use is now one step with the wipe: the real key, whole, or a refusal.
 */
class KeysWipeTest {
    private val random = SecureRandom()

    /**
     * Sealers run flat out on several threads while the key is wiped under them, many times over. Every line that
     * came out must open with the same words' key made again (the next unlock); the rest were refused. Not a proof
     * by order, a search by weight: on the code of before it found a line nothing opens within a few hundred rounds.
     */
    @Test fun whatWasSealedWhileTheKeyWasWipedOpensAtTheNextUnlock() {
        val words = ByteArray(Phrase.ENTROPY_BYTES) { (it * 7 + 3).toByte() }
        val text = "what was being typed when eusafe locked".toByteArray()
        var sealed = 0; var refused = 0
        repeat(1500) { round ->
            val keys = VaultKeys.of(words)
            val lines = ConcurrentLinkedQueue<String>(); val refusals = ConcurrentLinkedQueue<String>()
            val go = CountDownLatch(1)
            val sealers = List(3) {
                thread {
                    go.await()
                    while (true) try { lines += Seal.sealAs(Seal.DRAFT, keys, text, random) } catch (e: IllegalStateException) { refusals += e.message.orEmpty(); break }
                }
            }
            // (the wipe comes at once, or up to 120 millionths of a second into the sealing)
            val wiper = thread { go.await(); val until = System.nanoTime() + round % 7 * 20_000L; while (System.nanoTime() < until) Thread.onSpinWait(); keys.wipe() }
            go.countDown(); wiper.join(); sealers.forEach { it.join() }
            val again = VaultKeys.of(words)
            for (line in lines) assertNotNull("round $round: a draft sealed as the key was wiped opens with nothing", Seal.openAs(Seal.DRAFT, again, line))
            assertEquals("each sealer ended on a refusal that says why", List(3) { "the vault is locked" }, refusals.toList())
            sealed += lines.size; refused += refusals.size; again.wipe()
        }
        assertTrue("the rounds did seal while the wipe came ($sealed sealed, $refused refused)", sealed > 500)
    }

    /** The backup keys had no mark of being wiped: used after it, they sealed, named and were written out as zeros. */
    @Test fun wipedBackupKeysRefuseEveryUse() {
        val k = ProtectKeys.of(ByteArray(Phrase.ENTROPY_BYTES) { 9 })
        assertEquals(k.keyId.length + 32 + 32 + 8, k.export().size); k.streamMac(); k.chunkId(byteArrayOf(1, 2, 3))
        k.wipe()
        for ((what, use) in listOf<Pair<String, () -> Any?>>("export" to { k.export() }, "the stream's check" to { k.streamMac() }, "a piece's name" to { k.chunkId(byteArrayOf(1)) },
            "an app's carry key" to { k.carryKey(com.eumeter.common.SealedCarry.KEYED_APPS.first()) }, "sealing" to { com.eumeter.keys.core.protect.Box.seal(k, "x", byteArrayOf(1), random) })) {
            val r = runCatching(use)
            assertTrue("$what after a wipe: ${r.getOrNull()}", r.exceptionOrNull() is IllegalStateException)
        }
    }

    /** The owner's sharing keys, wiped with the vault's: an agreement made with zeros would be a secret anyone can make. */
    @Test fun wipedSharingKeysRefuseEveryUse() {
        val keys = VaultKeys.of(ByteArray(Phrase.ENTROPY_BYTES) { 5 }); val other = VaultKeys.of(ByteArray(Phrase.ENTROPY_BYTES) { 6 })
        assertNotNull(keys.share.agree(other.share.xPub)); keys.share.sign(byteArrayOf(1))
        keys.wipe()
        for (use in listOf<() -> Any?>({ keys.share.agree(other.share.xPub) }, { keys.share.sign(byteArrayOf(1)) }, { keys.share.collectionSeed(byteArrayOf(2)) }, { keys.secretKey() }))
            assertTrue(runCatching(use).exceptionOrNull() is IllegalStateException)
    }
}
