package com.eumeter.desktop

import com.eumeter.app.domain.sync.SessionPauses
import com.eumeter.desktop.model.T
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * A session's pauses with their times (core-sync SessionPauses) through the
 * desktop's real files: written, read back by another writer, merged twice
 * to the same row, and never lost to a row held from before a sync.
 */
class SessionPausesDeskTest {

    private lateinit var folder: File

    @Before fun setUp() { folder = Files.createTempDirectory("eumeter-pauses-test").toFile() }
    @After fun tearDown() { folder.deleteRecursively() }

    private fun store(writer: String) = DesktopStore(folder, writer).also { it.load() }
    private fun DesktopStore.session(uid: String) = row(T.SESSIONS, uid)!!
    private fun pausesOf(row: JSONObject) = SessionPauses.parse(row.optString("pauses").ifBlank { null })

    private fun pausedTwiceAndEnded(a: DesktopStore): String {
        val uid = Ops.startSession(a, "room-1").getString("uid")
        repeat(2) {
            Ops.pauseSession(a, a.session(uid))
            Thread.sleep(3)
            Ops.resumeSession(a, a.session(uid))
        }
        Ops.pauseSession(a, a.session(uid))
        Thread.sleep(3)
        Ops.endSession(a, a.session(uid))        // ended while paused: that pause is written down too
        return uid
    }

    @Test fun `pauses are written with their times and another writer reads them back`() {
        val a = store("writer-a")
        val uid = pausedTwiceAndEnded(a)
        val mine = a.session(uid)
        val pauses = pausesOf(mine)
        assertEquals(3, pauses.size)
        assertEquals("the total is the pauses' own sum", pauses.sumOf { it.second - it.first }, mine.getLong("pausedAccumMs"))
        assertTrue(mine.isNull("pauseStartedAt"))

        val b = store("writer-b")
        assertEquals(mine.toString(), b.session(uid).toString())
        // From the snapshot alone, as after a journal has been rolled away.
        File(folder, "journal").deleteRecursively()
        assertEquals(mine.toString(), store("writer-c").session(uid).toString())
    }

    @Test fun `loading and saving again changes nothing`() {
        val a = store("writer-a")
        val uid = pausedTwiceAndEnded(a)
        val before = a.session(uid).toString()
        val b = store("writer-b")
        b.load(); b.save(); b.flushSnapshot()
        a.load(); a.load()
        assertEquals(before, a.session(uid).toString())
        assertEquals(before, b.session(uid).toString())
    }

    @Test fun `an end kept over a later pause keeps the pauses before it, and keeping it again changes nothing`() {
        val a = store("writer-a")
        val uid = Ops.startSession(a, "room-1").getString("uid")
        Ops.pauseSession(a, a.session(uid)); Thread.sleep(3); Ops.resumeSession(a, a.session(uid))
        val b = store("writer-b")
        val seenByB = b.session(uid)
        Ops.endSession(a, a.session(uid))
        // B has not seen the end: it pauses and resumes, a newer write.
        Thread.sleep(3)
        b.editRow(T.SESSIONS, uid) { put("pauseStartedAt", System.currentTimeMillis()) }
        Thread.sleep(3)
        b.editRow(T.SESSIONS, uid) {
            val at = getLong("pauseStartedAt"); val now = System.currentTimeMillis()
            put("pauseStartedAt", JSONObject.NULL)
            put("pausedAccumMs", seenByB.optLong("pausedAccumMs") + (now - at))
            put("pauses", SessionPauses.closed(seenByB.optString("pauses"), at, now))
        }
        a.load()
        val kept = a.session(uid)
        assertTrue("still ended", !kept.isNull("endedAt"))
        // the second was made after the end: no part of the session (2027-01-01; it was counted, and made it shorter)
        assertEquals(1, pausesOf(kept).size)
        assertEquals(pausesOf(kept).sumOf { it.second - it.first }, kept.getLong("pausedAccumMs"))
        a.load(); b.load(); a.load()
        assertEquals(kept.toString(), a.session(uid).toString())
        assertEquals(kept.toString(), b.session(uid).toString())
    }

    @Test fun `resuming from a row held since before a sync keeps the pauses that arrived meanwhile`() {
        val a = store("writer-a")
        val uid = Ops.startSession(a, "room-1").getString("uid")
        Ops.pauseSession(a, a.session(uid))
        val held = a.session(uid)                 // what a screen still holds
        Thread.sleep(3)
        Ops.resumeSession(a, a.session(uid))      // resumed (as another device's resume arriving would read)
        Ops.pauseSession(a, a.session(uid)); Thread.sleep(3)
        Ops.resumeSession(a, held)                // the screen's old row resumes the pause running now
        val row = a.session(uid)
        val pauses = pausesOf(row)
        assertEquals("both pauses are there", 2, pauses.size)
        assertEquals(pauses.sumOf { it.second - it.first }, row.getLong("pausedAccumMs"))

        // And a row that says "paused" when the session no longer is: nothing to resume, nothing written.
        val before = a.session(uid).toString()
        Ops.resumeSession(a, held)
        assertEquals(before, a.session(uid).toString())
    }

    @Test fun `a session paused on two devices before they met keeps both pauses`() {
        val a = store("writer-a")
        val uid = Ops.startSession(a, "room-1").getString("uid")
        val b = store("writer-b")
        // Each pauses and resumes without having seen the other's.
        Ops.pauseSession(a, a.session(uid)); Thread.sleep(3); Ops.resumeSession(a, a.session(uid))
        Thread.sleep(3)
        b.editRow(T.SESSIONS, uid) { put("pauseStartedAt", System.currentTimeMillis()) }
        Thread.sleep(3)
        b.editRow(T.SESSIONS, uid) {
            val at = getLong("pauseStartedAt"); val now = System.currentTimeMillis()
            put("pauseStartedAt", JSONObject.NULL)
            put("pausedAccumMs", now - at)
            put("pauses", SessionPauses.closed(null, at, now))
        }
        a.load()
        val kept = a.session(uid)
        val pauses = pausesOf(kept)
        assertEquals(2, pauses.size)
        assertEquals(pauses.sumOf { it.second - it.first }, kept.getLong("pausedAccumMs"))
        // Settled: the other writer takes it, and nobody writes it again.
        b.load(); a.load(); b.load()
        assertEquals(kept.toString(), a.session(uid).toString())
        assertEquals(kept.toString(), b.session(uid).toString())
        assertEquals(kept.toString(), store("writer-c").session(uid).toString())
    }
}
