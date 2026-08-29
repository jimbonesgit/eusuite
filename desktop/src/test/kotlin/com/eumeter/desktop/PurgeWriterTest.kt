package com.eumeter.desktop

import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.store.DesktopStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * REMOVING EVERYTHING ONE DEVICE WROTE — the desktop end of the phone's
 * PurgeWriterUseCase, reached from eusync's Devices list.
 *
 * This is the most destructive thing either app can do, so the rules it must
 * obey are pinned here rather than trusted: tombstones so the removal
 * TRAVELS, other writers untouched, and never a device erasing itself.
 */
class PurgeWriterTest {

    private lateinit var folder: File
    private lateinit var store: DesktopStore

    @Before
    fun setUp() {
        folder = Files.createTempDirectory("purge-test").toFile()
        store = DesktopStore(folder, "me", "this computer", 1L)
        store.load()
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    /**
     * Write a row that claims to come from [writer].
     *
     * Built through a store whose OWN writerId is that device, because both
     * newRow and editRow stamp the acting store's id — which is right in
     * production and means a foreign row can only be made by a foreign
     * writer. Reloading afterwards brings it into the store under test the
     * same way a sync would.
     */
    private fun rowBy(table: String, writer: String, name: String): String {
        val other = DesktopStore(folder, writer, writer, 1L)
        other.load()
        val uid = other.newRow(table) { put("name", name) }.optString("uid")
        store.load()
        return uid
    }

    private fun liveCount(table: String, writer: String) =
        store.rows(table).count { it.isLive && it.optString("writerId") == writer }

    @Test
    fun `purging a writer tombstones its rows rather than dropping them`() {
        val uid = rowBy(T.METRICS, "them", "theirs")

        store.purgeWriter("them")

        val row = store.rows(T.METRICS).firstOrNull { it.optString("uid") == uid }
        assertTrue("the row must still exist — a hard delete would sync back", row != null)
        assertFalse("but it must be tombstoned", row!!.isLive)
    }

    /** A tombstone has to be AUTHORED by a device still trusted, or the
     *  removal itself looks like more of the revoked device's work. */
    @Test
    fun `the tombstone is authored by this device, not the purged one`() {
        val uid = rowBy(T.NOTES, "them", "theirs")

        store.purgeWriter("them")

        val row = store.rows(T.NOTES).first { it.optString("uid") == uid }
        assertEquals("me", row.optString("writerId"))
    }

    @Test
    fun `other writers are untouched`() {
        rowBy(T.METRICS, "them", "theirs")
        rowBy(T.METRICS, "me", "mine")
        rowBy(T.METRICS, "someone-else", "a third device")

        store.purgeWriter("them")

        assertEquals(0, liveCount(T.METRICS, "them"))
        assertEquals(1, liveCount(T.METRICS, "me"))
        assertEquals(1, liveCount(T.METRICS, "someone-else"))
    }

    /** Not recovery — erasing your own record. No confirmation on the way in
     *  makes that the thing the user meant. */
    @Test
    fun `a device can never purge itself`() {
        rowBy(T.METRICS, "me", "mine")

        val affected = store.purgeWriter("me")

        assertTrue("nothing should be touched", affected.isEmpty())
        assertEquals(1, liveCount(T.METRICS, "me"))
    }

    @Test
    fun `a blank writer id purges nothing`() {
        rowBy(T.METRICS, "them", "theirs")

        assertTrue(store.purgeWriter("").isEmpty())
        assertEquals(1, liveCount(T.METRICS, "them"))
    }

    @Test
    fun `the purge reaches every table that records a writer`() {
        rowBy(T.METRICS, "them", "a metric")
        rowBy(T.NOTES, "them", "a note")
        rowBy(T.PULSES, "them", "a pulse")
        rowBy(T.TAGS, "them", "a tag")

        val affected = store.purgeWriter("them")

        assertEquals(
            setOf(T.METRICS, T.NOTES, T.PULSES, T.TAGS),
            affected.keys,
        )
        assertTrue(affected.values.all { it == 1 })
    }

    /** The preview is what the confirmation dialog promises, so it must
     *  agree with what the purge actually does. */
    @Test
    fun `preview counts match what the purge removes`() {
        rowBy(T.METRICS, "them", "one")
        rowBy(T.METRICS, "them", "two")
        rowBy(T.NOTES, "them", "a note")

        val preview = store.purgePreview("them")
        val affected = store.purgeWriter("them")

        assertEquals(mapOf(T.METRICS to 2, T.NOTES to 1), preview)
        assertEquals(preview, affected)
    }

    /** Purging twice must not resurrect or re-count anything. */
    @Test
    fun `purging again finds nothing left`() {
        rowBy(T.METRICS, "them", "theirs")

        store.purgeWriter("them")

        assertTrue(store.purgeWriter("them").isEmpty())
        assertTrue(store.purgePreview("them").isEmpty())
    }
}
