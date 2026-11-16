package com.eumeter.desktop

import com.eumeter.desktop.model.T
import com.eumeter.desktop.store.DesktopStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * THE REVISION IS NEVER BUMPED WITH A STORE LOCK HELD.
 *
 * 2026-11-16: `:desktop:test` sat for 26 minutes in a Java-level deadlock.
 * The note editor's leave-save held the store monitor and bumped the
 * revision; the bump resumed a collector INLINE (Compose's dispatcher over
 * an unconfined scope), which needed that dispatcher's run lock; the
 * editor's autosave was running under that run lock and needed the store
 * monitor. Two locks, two orders.
 *
 * The collectors here run unconfined, exactly as in that hang: whatever
 * they do happens on the thread that set the revision, inside the setter.
 */
class RevisionOutsideLockTest {

    private lateinit var folder: File
    private lateinit var store: DesktopStore
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    @Before
    fun setUp() {
        folder = Files.createTempDirectory("revision-lock-test").toFile()
        store = DesktopStore(folder, "me", "this computer", 1L)
        store.load()
    }

    @After
    fun tearDown() {
        scope.cancel()
        folder.deleteRecursively()
    }

    private fun entry(name: String) = store.newRow(T.ENTRIES) {
        put("metricUid", "m"); put("valueText", name); put("timestamp", 1_700_000_000_000L)
    }

    /** The hang itself, with the two lock orders forced to meet. */
    @Test(timeout = 60_000)
    fun `a save and a reader under the collector's lock do not deadlock`() {
        // Stands in for the dispatcher's run lock: collectors run under it,
        // and so does other code that reads the store.
        val runLock = Any()
        scope.launch { store.revision.collect { synchronized(runLock) { } } }

        val writerInMonitor = CountDownLatch(1)
        val readerHoldsRunLock = CountDownLatch(1)

        val writer = Thread({
            store.newRow(T.ENTRIES) {
                // Inside newRow's build: the store monitor is held.
                put("metricUid", "m"); put("valueText", "typed text")
                writerInMonitor.countDown()
                readerHoldsRunLock.await()
                // Let the reader get as far as waiting for the monitor.
                Thread.sleep(200)
            }
        }, "writer").apply { isDaemon = true }

        val reader = Thread({
            writerInMonitor.await()
            synchronized(runLock) {
                readerHoldsRunLock.countDown()
                store.entriesOf("m")
            }
        }, "reader").apply { isDaemon = true }

        writer.start(); reader.start()
        writer.join(20_000); reader.join(20_000)
        assertFalse("the writer is stuck: revision bumped under the store monitor", writer.isAlive)
        assertFalse("the reader is stuck", reader.isAlive)
        assertEquals("the row is in the store", 1, store.entriesOf("m").size)
    }

    /** Every write path: the bump arrives, synchronously, and never with
     *  the store monitor held by the thread that delivers it. */
    @Test(timeout = 60_000)
    fun `every bump is delivered after the monitor is released`() {
        val heldAt = CopyOnWriteArrayList<Boolean>()
        scope.launch { store.revision.collect { heldAt += Thread.holdsLock(store) } }

        fun bumps(what: String, act: () -> Unit) {
            val before = store.revision.value
            act()
            assertTrue("$what bumps the revision before it returns", store.revision.value > before)
        }

        var uid = ""
        bumps("newRow") { uid = entry("one").getString("uid") }
        bumps("editRow") { store.editRow(T.ENTRIES, uid) { put("valueText", "two") } }
        bumps("tombstone") { store.tombstone(T.ENTRIES, uid) }
        bumps("addTag") { store.addTag("alpha") }
        bumps("deleteTag") { store.deleteTag("alpha") }
        bumps("re-adding a deleted tag") { store.addTag("alpha") }
        bumps("bulk") { store.bulk { entry("three"); entry("four") } }
        bumps("atomically") {
            store.atomically {
                val row = entry("five")
                store.editRow(T.ENTRIES, row.getString("uid")) { put("valueText", "six") }
            }
        }
        bumps("putRow") {
            store.putRow(T.ENTRIES, org.json.JSONObject().put("uid", "put-1").put("updatedAt", 5L).put("metricUid", "m"))
        }
        bumps("save") { store.save() }
        store.flushSnapshot()

        // Another writer's row arrives in the folder: load() bumps too.
        val other = DesktopStore(folder, "other", "another computer", 2L)
        other.load()
        other.newRow(T.ENTRIES) { put("metricUid", "m"); put("valueText", "from elsewhere") }
        bumps("load") { store.load() }

        assertTrue("the collector saw the bumps", heldAt.size > 5)
        assertTrue("a bump was delivered with the store monitor held", heldAt.none { it })
    }

    /** A caller that takes the monitor itself (not through atomically) must
     *  neither get the bump under its lock nor lose it. */
    @Test(timeout = 60_000)
    fun `a raw outer lock still gets its bump, outside the lock`() {
        val heldAt = CopyOnWriteArrayList<Boolean>()
        val arrived = CountDownLatch(1)
        val before = store.revision.value
        scope.launch {
            store.revision.collect {
                heldAt += Thread.holdsLock(store)
                if (it > before) arrived.countDown()
            }
        }
        synchronized(store) { entry("held from outside") }
        assertTrue("the bump was lost", arrived.await(10, TimeUnit.SECONDS))
        assertTrue("a bump was delivered with the store monitor held", heldAt.none { it })
    }
}
