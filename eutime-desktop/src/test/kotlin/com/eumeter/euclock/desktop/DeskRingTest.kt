package com.eumeter.euclock.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.eumeter.common.ClockUse
import com.eumeter.common.FamilyClock
import com.eumeter.euclock.core.Beat
import com.eumeter.euclock.core.QuickAlarm
import com.eumeter.euclock.timersOf
import com.eumeter.look.EuFamily
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/**
 * AN ALARM RINGS ON THE COMPUTER (2026-12-28: alarms must ring): an own alarm or timer that comes due sounds until Off, whether
 * or not notifications are shown; a timer that rang out is written down as a run and rests on its tile.
 * The sound output is a counter here: nothing is played on this machine.
 */
class DeskRingTest {
    private val rounds = AtomicInteger()
    /** Each test starts with an empty book (the test home is this build's own: root build.gradle.kts). */
    @org.junit.Before fun empty() { DeskFiles.dir.listFiles()?.forEach { it.deleteRecursively() } }
    private val player: (ShortArray, () -> Boolean) -> Unit = { _, going -> while (going()) { rounds.incrementAndGet(); Thread.sleep(5) } }
    private fun clocks() = DeskClocks(CoroutineScope(Job()), DeskPrefs().also { it.notifications = false }, player)
    private fun until(what: () -> Boolean) { val end = System.currentTimeMillis() + 5_000; while (!what() && System.currentTimeMillis() < end) Thread.sleep(10) }

    @Test fun `an own alarm that comes due rings until Off, with notifications switched off too`(): Unit = runBlocking {
        val c = clocks()
        assertTrue(c.save(QuickAlarm.edit("07:00", "Up")!!))
        val at = c.listing.value!!.items.single { it.kind == FamilyClock.Kind.ALARM }.next!!
        // not yet due: silent
        c.look(at - 10_000, at - 5_000)
        assertNull(c.ring.ringing.value); assertEquals(0, rounds.get())
        c.look(at - 5_000, at + 1_000)
        assertEquals("Up · Alarm · 07:00", c.ring.ringing.value)
        until { rounds.get() > 3 }
        assertTrue("the sound goes on while it rings", rounds.get() > 3)
        c.ring.off()
        assertNull(c.ring.ringing.value)
        Thread.sleep(60); val after = rounds.get(); Thread.sleep(60)
        assertEquals("Off is silence", after, rounds.get())
        // a one-off alarm switched itself off: it does not ring again tomorrow
        c.look(at + 1_000, at + 86_400_000L + 1_000)
        assertNull(c.ring.ringing.value)
    }

    @Test fun `a timer that runs out rings, is counted as a run, and rests on its tile`(): Unit = runBlocking {
        val c = clocks()
        val uid = c.keepOnGrid(60, "Tea")!!
        assertTrue(c.timer(FamilyClock.Act.START, uid))
        val due = timersOf(c.listing.value).single().run!!.dueAt!!
        assertTrue(c.look(due - 5_000, due + 1_000))
        assertEquals("Tea · Timer done", c.ring.ringing.value)
        val row = c.events.value.single()
        assertEquals(ClockUse.TIMER, row.kind); assertEquals(60L, row.value); assertEquals("Tea", row.label)
        // written where the Data page and eumeter's `use` read it
        assertTrue(DeskFiles.read(DeskClocks.EVENTS_FILE)!!.contains("Tea"))
        c.refresh()
        val tile = timersOf(c.listing.value).single()
        assertEquals(uid, tile.uid); assertNull(tile.run)
        c.ring.off()
    }

    @Test fun `a timer reset early is counted as a run of the time it ran, and nothing rings`(): Unit = runBlocking {
        val c = clocks()
        val uid = c.keepOnGrid(600, null)!!
        c.timer(FamilyClock.Act.START, uid); delay(1_100)
        c.timer(FamilyClock.Act.DISCARD, uid)
        assertEquals(1, c.events.value.size)
        assertNull(c.ring.ringing.value)
        assertEquals(listOf(uid), timersOf(c.listing.value).map { it.uid })
    }

    @Test fun `one round of the ring is four loud beeps and a rest, ending in silence`() {
        val r = DeskRing.ROUND
        assertEquals(Beat.RATE * 12 / 10, r.size)
        assertTrue("near full scale", r.maxOf { abs(it.toInt()) } > 30_000)
        for (k in 0 until 4) assertTrue("beep $k", (0 until Beat.RATE * 5 / 100).any { abs(r[k * Beat.RATE * 14 / 100 + it].toInt()) > 20_000 })
        assertTrue("a rest", (Beat.RATE * 7 / 10 until r.size).all { r[it].toInt() == 0 })
    }

    /** The window as a person sees it while an alarm rings (EUTIME_SHOTS=<folder> keeps the pictures). */
    @Test fun `the window shows what rings with its Off, and the list says when an own alarm rings`(): Unit = runBlocking(Dispatchers.Swing) {
        val prefs = DeskPrefs().also { it.notifications = false; it.tab = "alarms" }
        val c = DeskClocks(CoroutineScope(Job()), prefs, player)
        c.save(QuickAlarm.edit("07:00", "Up")!!)
        val at = c.listing.value!!.items.single().next!!
        val store = DeskStore(prefs, c)
        val shots = System.getenv("EUTIME_SHOTS")?.let(::File)?.apply { mkdirs() }
        val s = ImageComposeScene(560, 780, Density(1f), coroutineContext = Dispatchers.Swing) {
            EuFamily(true) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { ClockDesktop(c, store, prefs, ThemeMode.DARK) {} } }
        }
        suspend fun settle(ms: Long) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { s.render(System.nanoTime()).close(); delay(8) } }
        fun shot(name: String) = shots?.let { File(it, name).writeBytes(s.render(System.nanoTime()).use { i -> i.encodeToData()!!.bytes }) }
        try {
            settle(1_200); shot("alarms-quiet.png")
            c.look(at - 5_000, at + 1_000)
            settle(600); shot("alarms-ringing.png")
            assertEquals("Up · Alarm · 07:00", c.ring.ringing.value)
            c.ring.off()
            settle(400); shot("alarms-off.png")
        } finally { s.close() }
    }

    /** The Timers page as it is drawn: a timer at rest, running (Pause, +1 min, Reset on its tile), and at rest again after Reset. */
    @Test fun `the timers page keeps a timer through Start and Reset`(): Unit = runBlocking(Dispatchers.Swing) {
        val prefs = DeskPrefs().also { it.notifications = false; it.tab = "timers" }
        val c = DeskClocks(CoroutineScope(Job()), prefs, player)
        val uid = c.keepOnGrid(300, "Tea")!!
        val store = DeskStore(prefs, c)
        val shots = System.getenv("EUTIME_SHOTS")?.let(::File)?.apply { mkdirs() }
        val s = ImageComposeScene(560, 780, Density(1f), coroutineContext = Dispatchers.Swing) {
            EuFamily(true) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { ClockDesktop(c, store, prefs, ThemeMode.DARK) {} } }
        }
        suspend fun settle(ms: Long) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { s.render(System.nanoTime()).close(); delay(8) } }
        fun shot(name: String) = shots?.let { File(it, name).writeBytes(s.render(System.nanoTime()).use { i -> i.encodeToData()!!.bytes }) }
        try {
            settle(1_200); shot("timers-rest.png")
            assertTrue(c.timer(FamilyClock.Act.START, uid))
            settle(1_200); shot("timers-running.png")
            assertTrue(c.timer(FamilyClock.Act.DISCARD, uid))
            settle(800); shot("timers-reset.png")
            assertEquals(listOf(uid), timersOf(c.listing.value).map { it.uid })
        } finally { s.close() }
    }
}
