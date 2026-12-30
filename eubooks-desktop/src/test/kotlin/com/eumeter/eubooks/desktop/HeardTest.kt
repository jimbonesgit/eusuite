package com.eumeter.eubooks.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import com.eumeter.eubooks.Heard
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.concurrent.thread

/** A page hears of everything a worker changes, though the window gathers what has changed at the same moment (Heard.kt). */
class HeardTest {
    private class Counts { var one by Heard(0); var two by Heard(0) }

    @Test fun whatAWorkerChangesIsAlwaysHeard() {
        val told = java.util.concurrent.atomic.AtomicInteger(); val watch = Snapshot.registerApplyObserver { changed, _ -> told.addAndGet(changed.size) }
        var on = true; val window = thread { while (on) Snapshot.sendApplyNotifications() }
        val n = 30_000
        try { repeat(n) { val c = Counts(); c.one++; c.two++; assertEquals(1 to 1, c.one to c.two) }; Snapshot.sendApplyNotifications() } finally { on = false; window.join(); watch.dispose() }
        assertEquals("changes heard of", n * 2, told.get())
    }

    @Test fun twoWorkersAtOnceBothSayTheirs() {
        val c = Counts(); val all = List(4) { k -> thread { repeat(5_000) { if (k % 2 == 0) c.one = it else c.two = it } } }; all.forEach { it.join() }
        assertEquals(4_999 to 4_999, c.one to c.two)
    }
}
