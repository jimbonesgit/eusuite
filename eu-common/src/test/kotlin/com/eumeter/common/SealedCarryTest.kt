package com.eumeter.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.SecureRandom

/** A family app's carry lines, sealed (SealedCarry; docs/EUSAFE_PROTECT.md P4). Made-up keys and words only. */
class SealedCarryTest {
    @get:Rule val tmp = TemporaryFolder()
    private val rnd = SecureRandom()
    private val key = SealedCarry.Key.of(ByteArray(32) { it.toByte() })!!
    private val scope = SealedCarry.scope("eumessages", "threads", "phoneA")

    @Test fun roundTripAndNothingReadable() {
        val line = SealedCarry.seal(key, scope, """{"uid":"m:e:1","text":"lunch at noon?"}""", rnd)
        assertFalse(line.contains("lunch")); assertFalse(line.contains("m:e:1"))
        assertTrue(line.startsWith("EUC1 ${key.id} "))
        assertEquals("""{"uid":"m:e:1","text":"lunch at noon?"}""", (SealedCarry.open(key, scope, line) as SealedCarry.Opened.Ok).plain)
        // the same words twice never seal alike (a fresh nonce each time)
        assertNotEquals(line, SealedCarry.seal(key, scope, """{"uid":"m:e:1","text":"lunch at noon?"}""", rnd))
    }

    @Test fun boundToItsFileAndKey() {
        val line = SealedCarry.seal(key, scope, "hello", rnd)
        assertEquals(SealedCarry.Opened.Damaged, SealedCarry.open(key, SealedCarry.scope("eumessages", "threads", "phoneB"), line))
        assertEquals(SealedCarry.Opened.Damaged, SealedCarry.open(key, SealedCarry.scope("euweather", "threads", "phoneA"), line))
        val other = SealedCarry.Key.of(ByteArray(32) { 9 })!!
        assertTrue(SealedCarry.open(other, scope, line) is SealedCarry.Opened.OtherKey)
        // one character changed anywhere in the sealed part fails the check
        val body = line.substringAfterLast(' ')
        val i = body.length / 2
        val flipped = line.substringBeforeLast(' ') + " " + body.substring(0, i) + (if (body[i] == 'A') 'B' else 'A') + body.substring(i + 1)
        assertEquals(SealedCarry.Opened.Damaged, SealedCarry.open(key, scope, flipped))
        assertEquals(SealedCarry.Opened.Foreign, SealedCarry.open(key, scope, "{\"uid\":\"plain\"}"))
        assertNull(SealedCarry.Key.of(ByteArray(16)))
    }

    @Test fun piecesCloseAtTheLimitAndOnlyTheLastGrows() {
        val dir = tmp.newFolder("threads")
        val lines = (1..40).map { SealedCarry.seal(key, scope, "line $it " + "x".repeat(60), rnd) }
        SealedCarry.append(dir, "phoneA", lines.take(20), max = 1024)
        val first = SealedCarry.pieces(dir)["phoneA"]!!.map { it.name to it.readText() }
        SealedCarry.append(dir, "phoneA", lines.drop(20), max = 1024)
        val after = SealedCarry.pieces(dir)["phoneA"]!!
        assertTrue(after.size > 2)
        assertTrue(after.all { it.length() <= 1024 })
        // every closed file is as it was
        for ((name, text) in first.dropLast(1)) assertEquals(text, after.first { it.name == name }.readText())
        assertEquals(lines, after.flatMap { it.readLines() })
        assertEquals("phoneA" to 1, SealedCarry.pieceOf("phoneA.eucl")); assertEquals("phoneA" to 3, SealedCarry.pieceOf("phoneA.3.eucl"))
        assertNull(SealedCarry.pieceOf("../x.eucl")); assertNull(SealedCarry.pieceOf("phoneA.1.eucl"))
    }

    @Test fun aFilePutFarOnIsNotContinued() {
        // fresh review 2026-12-19: someone with the cloud folder puts a file numbered at the name's limit; before, the
        // writer went on at the number after it, a name no reader takes, and the phone carried nothing readable again
        val dir = tmp.newFolder("threads2")
        java.io.File(dir, "phoneA.999999.eucl").writeText("x".repeat(2000) + "\n")
        val lines = (1..5).map { SealedCarry.seal(key, scope, "line $it", rnd) }
        SealedCarry.append(dir, "phoneA", lines, max = 1024)
        assertEquals(lines, java.io.File(dir, "phoneA.eucl").readLines())
        assertTrue(dir.list()!!.all { SealedCarry.pieceOf(it) != null })
    }
}
