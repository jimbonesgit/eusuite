package com.eumeter.app.domain.sync

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * THE CRASH THIS PREVENTS.
 *
 * `snapshotChanged` runs on every backup, against the whole record. The old
 * implementation stripped the volatile line by building a COPY of each side
 * first — and a Java string is UTF-16, so a real 11.8MB data.json needed a
 * ~24MB allocation per side, both alive at once. On a 256MB heap, with the
 * record already loaded twice over, that reliably died:
 *
 *   java.lang.OutOfMemoryError: Failed to allocate a 24105464 byte
 *   allocation with 9869632 free bytes and 9638KB until OOM
 *   at kotlin.text.Regex.replace(Regex.kt:178)
 *   at MergeCore.snapshotChanged(MergeCore.kt:167)
 *
 * — six times on 2026-09-11 alone, every one on the backup's dispatcher
 * thread. This test holds the fix in place: the comparison must stay
 * allocation-flat as the record grows, or the crash comes back the moment
 * someone's record gets big enough.
 */
class SnapshotMemoryTest {

    /** ~12MB of record, the size that was actually crashing the phone. */
    private fun bigRecord(stamp: Long): String = buildString(12_000_000) {
        append("""{"exportedAt": $stamp,"rows":[""")
        repeat(300_000) { append("""{"id":$it,"v":"row $it"},""") }
        append("""{"id":-1}]}""")
    }

    @Test
    fun `comparing a large record allocates almost nothing`() {
        val a = bigRecord(1_000L)
        val b = bigRecord(987_654_321L)
        val runtime = Runtime.getRuntime()

        System.gc()
        Thread.sleep(150)
        val before = runtime.totalMemory() - runtime.freeMemory()
        val changed = MergeCore.snapshotChanged(a, b)
        val grew = (runtime.totalMemory() - runtime.freeMemory()) - before

        assertFalse("only the volatile line differs", changed)
        // The copying version grew the heap by ~48MB here (two ~24MB
        // copies). Streaming should cost a few match objects. A generous
        // ceiling still catches any regression to materialising.
        assertTrue(
            "snapshotChanged allocated ${grew / 1_048_576}MB comparing a " +
                "${a.length * 2 / 1_048_576}MB record — it must not copy either side",
            grew < 8L * 1_048_576,
        )
    }

    @Test
    fun `a real edit in a large record is still caught`() {
        val a = bigRecord(1_000L)
        val b = bigRecord(1_000L).replace(""""v":"row 299999"""", """"v":"edited"""")
        assertTrue("a genuine change must never be missed", MergeCore.snapshotChanged(a, b))
    }
}
