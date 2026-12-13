package com.eumeter.ui.time

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** "Every N hours" is one steady chain, the same whenever it is asked (found 2026-12-08: a 7 h alarm's
 *  next ring was 04:00 when asked at 22:00 and 07:00 when asked after midnight). */
class IntervalChainTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int, zone: ZoneId = berlin) = LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant().toEpochMilli()
    private fun wall(ms: Long, zone: ZoneId = berlin) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDateTime().toString()

    /** Every ring from [from] until [until], asking again at each ring as the engines do. */
    private fun walk(minutes: Int, from: Long, until: Long, zone: ZoneId = berlin): List<Long> {
        val out = ArrayList<Long>(); var now = from
        while (true) { val n = nextIntervalAt(minutes, now, zone)!!; if (n > until) break; out += n; now = n }
        return out
    }

    @Test fun `seven hours - every gap is seven hours across five midnights`() {
        val rings = walk(420, at(2026, 12, 1, 0, 0), at(2026, 12, 6, 0, 0))
        assertTrue(rings.size >= 17)
        rings.zipWithNext().forEach { (a, b) -> assertEquals(420 * 60_000L, b - a) }
    }

    @Test fun `the answer does not depend on when it is asked`() {
        val rings = walk(420, at(2026, 12, 1, 0, 0), at(2026, 12, 4, 0, 0))
        // asked every 13 minutes through the three days: always the next ring of the one chain
        var t = at(2026, 12, 1, 0, 0)
        while (t < rings.last()) {
            assertEquals(rings.first { it > t }, nextIntervalAt(420, t, berlin))
            t += 13 * 60_000L
        }
    }

    @Test fun `an interval that divides the day rings when it always did`() {
        assertEquals(listOf("2026-12-01T06:00", "2026-12-01T12:00", "2026-12-01T18:00", "2026-12-02T00:00", "2026-12-02T06:00"),
            walk(360, at(2026, 12, 1, 0, 0), at(2026, 12, 2, 6, 0)).map { wall(it) })
        assertEquals("2026-12-01T10:30", wall(nextIntervalAt(30, at(2026, 12, 1, 10, 1), berlin)!!))
        assertEquals("2026-12-02T00:00", wall(nextIntervalAt(120, at(2026, 12, 1, 23, 59), berlin)!!))
    }

    @Test fun `clocks forward - nothing skipped, the wall pattern holds`() {
        // 2026-03-29 02:00 -> 03:00 in Berlin
        val rings = walk(360, at(2026, 3, 28, 12, 0), at(2026, 3, 30, 0, 0))
        assertEquals(listOf("2026-03-28T18:00", "2026-03-29T00:00", "2026-03-29T06:00", "2026-03-29T12:00", "2026-03-29T18:00", "2026-03-30T00:00"), rings.map { wall(it) })
        // every half hour through the missing hour: strictly rising, never more than an hour and a half apart
        val half = walk(30, at(2026, 3, 29, 0, 0), at(2026, 3, 29, 6, 0))
        half.zipWithNext().forEach { (a, b) -> assertTrue(b > a); assertTrue(b - a <= 90 * 60_000L) }
        assertEquals("2026-03-29T06:00", wall(half.last()))
    }

    @Test fun `clocks back - always after now, never stuck, never a gap over the step plus the hour`() {
        // 2026-10-25 03:00 -> 02:00 in Berlin
        var now = at(2026, 10, 24, 20, 0)
        val end = at(2026, 10, 25, 12, 0)
        var last = now
        while (now < end) {
            val n = nextIntervalAt(420, now, berlin)!!
            assertTrue(n > now)
            now += 7 * 60_000L
            if (n <= now) { assertTrue(n - last <= (420 + 60) * 60_000L); last = n }
        }
        val seven = walk(45, at(2026, 10, 25, 0, 0), at(2026, 10, 25, 8, 0))
        seven.zipWithNext().forEach { (a, b) -> assertTrue(b > a); assertTrue(b - a <= (45 + 60) * 60_000L) }
    }

    @Test fun `a zone without clock changes and a nonsense step`() {
        val tokyo = ZoneId.of("Asia/Tokyo")
        walk(420, at(2026, 6, 1, 0, 0, tokyo), at(2026, 6, 4, 0, 0, tokyo), tokyo).zipWithNext().forEach { (a, b) -> assertEquals(420 * 60_000L, b - a) }
        assertEquals(null, nextIntervalAt(0, 0L, tokyo))
    }
}
