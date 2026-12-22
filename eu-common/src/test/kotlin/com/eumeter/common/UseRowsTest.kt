package com.eumeter.common

import org.junit.Assert.assertEquals
import org.junit.Test

class UseRowsTest {

    /** The rule phone-use and browser-use used until 2026-11-18, kept here to prove the shared one agrees. */
    private fun oldLocalDate(start: Long, tz: Int?): String {
        val local = start + (tz ?: 0) * 60_000L
        val c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = local }
        return "%04d-%02d-%02d".format(c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH))
    }

    @Test fun localDateMatchesTheOldRuleEverywhere() {
        val r = java.util.Random(7)
        repeat(20_000) {
            val t = 1_500_000_000_000L + (r.nextDouble() * 400_000_000_000L).toLong()
            val tz = listOf(null, 0, 60, -300, 330, 840, -720)[r.nextInt(7)]
            assertEquals(oldLocalDate(t, tz), UseRows.localDate(t, tz))
        }
        // the edges of a day
        assertEquals("2026-11-18", UseRows.localDate(java.time.Instant.parse("2026-11-18T23:59:59Z").toEpochMilli(), 0))
        assertEquals("2026-11-19", UseRows.localDate(java.time.Instant.parse("2026-11-18T23:30:00Z").toEpochMilli(), 60))
        assertEquals("2026-11-17", UseRows.localDate(java.time.Instant.parse("2026-11-18T03:00:00Z").toEpochMilli(), -300))
    }

    @Test fun rowsRoundTripWithQuotedSubjects() {
        val rows = listOf(
            UseRows.Row("arrival", "com.whatsapp", 1_763_000_000_000, 1_763_000_000_000, 60, "Europe/Berlin"),
            UseRows.Row("hour", "rain, light", 1_763_000_100_000, 1_763_003_700_000, null, null, 42),
        )
        assertEquals(rows, UseRows.parse(UseRows.file(rows)))
        assertEquals(UseRows.HEADER, UseRows.file(rows).lineSequence().first())
    }

    @Test fun onlyFinishedUnsealedDaysAreSealed() {
        fun at(iso: String) = java.time.Instant.parse(iso).toEpochMilli()
        val rows = listOf("2026-11-15T10:00:00Z", "2026-11-16T10:00:00Z", "2026-11-17T10:00:00Z", "2026-11-18T10:00:00Z")
            .map { UseRows.Row("arrival", "x", at(it), at(it), 0, null) }
        assertEquals(listOf("2026-11-16", "2026-11-17"), UseRows.daysToSeal(rows, today = "2026-11-18", sealedThrough = "2026-11-15").keys.toList())
        assertEquals(listOf("2026-11-15", "2026-11-16", "2026-11-17"), UseRows.daysToSeal(rows, "2026-11-18", "").keys.toList())
    }

    // ── one message heard on two devices is one (made-up rows) ──────────────

    private val T = 1_790_000_000_000L
    private fun arrival(app: String, at: Long) = UseRows.Row("arrival", app, at, at, 60, "Europe/Paris")
    private fun fold(vararg w: Pair<String, List<UseRows.Row>>) = UseRows.folded(UseRows.MESSAGES, w.toMap())

    @Test fun aMessageThatReachedThePhoneAndTheComputerIsCountedOnce() {
        val phone = listOf(arrival("com.whatsapp", T), arrival("org.thoughtcrime.securesms", T + 600_000))
        val computer = listOf(arrival("com.whatsapp", T + 4_000), arrival("org.thoughtcrime.securesms", T + 600_000 - 50_000))
        val got = fold("phone" to phone, "computer" to computer)
        assertEquals(2, got.size)
        assertEquals("the row of the first writer by id stands", listOf(T + 4_000, T + 600_000 - 50_000), got.map { it.start })
        // nothing is taken out of what was given: the raw rows are the caller's, as they were
        assertEquals(2, phone.size); assertEquals(2, computer.size)
    }

    @Test fun twoMessagesInOneMinuteHeardOnBothAreTwoAndOneDeviceAloneFoldsNothing() {
        val phone = listOf(arrival("com.whatsapp", T), arrival("com.whatsapp", T + 20_000))
        assertEquals("one writer: what it heard", 2, fold("phone" to phone).size)
        assertEquals(2, fold("phone" to phone, "computer" to listOf(arrival("com.whatsapp", T + 1_000), arrival("com.whatsapp", T + 21_000))).size)
        assertEquals("the computer heard one of the two", 2, fold("phone" to phone, "computer" to listOf(arrival("com.whatsapp", T + 21_000))).size)
        assertEquals("a third that only the computer heard", 3, fold("phone" to phone, "computer" to listOf(arrival("com.whatsapp", T + 1_000), arrival("com.whatsapp", T + 21_000), arrival("com.whatsapp", T + 40_000))).size)
    }

    @Test fun anotherProgramOrALongerGapIsAnotherMessage() {
        assertEquals(2, fold("a" to listOf(arrival("com.whatsapp", T)), "b" to listOf(arrival("org.thoughtcrime.securesms", T))).size)
        assertEquals(1, fold("a" to listOf(arrival("com.whatsapp", T)), "b" to listOf(arrival("com.whatsapp", T + UseRows.SAME_ARRIVAL_MS))).size)
        assertEquals(1, fold("a" to listOf(arrival("com.whatsapp", T)), "b" to listOf(arrival("com.whatsapp", T - UseRows.SAME_ARRIVAL_MS))).size)
        assertEquals(2, fold("a" to listOf(arrival("com.whatsapp", T)), "b" to listOf(arrival("com.whatsapp", T + UseRows.SAME_ARRIVAL_MS + 1))).size)
        // the same day asked for twice by one writer is the same rows
        assertEquals(1, fold("a" to listOf(arrival("com.whatsapp", T), arrival("com.whatsapp", T))).size)
    }

    @Test fun everyDeviceArrivesAtTheSameAnswerWhateverOrderTheRowsCameIn() {
        val r = java.util.Random(11)
        repeat(200) {
            // made-up messages, each heard by some of three devices, each on its own clock
            val writers = listOf("phone", "computer", "tablet").associateWith { ArrayList<UseRows.Row>() }
            repeat(1 + r.nextInt(40)) {
                val at = T + r.nextInt(3_600_000)
                val app = listOf("com.whatsapp", "org.thoughtcrime.securesms")[r.nextInt(2)]
                for (w in writers.values) if (r.nextInt(3) > 0) w += arrival(app, at + r.nextInt(30_000))
            }
            val one = UseRows.folded(UseRows.MESSAGES, writers)
            val again = UseRows.folded(UseRows.MESSAGES, writers.entries.shuffled(r).associate { it.key to it.value.shuffled(r) })
            assertEquals(one, again)
            // never more than was heard in all, never fewer than the device that heard most
            assert(one.size <= writers.values.sumOf { it.size } && one.size >= writers.values.maxOf { w -> w.distinctBy { it.subject to it.start }.size })
        }
    }

    @Test fun otherStreamsAreLeftAsTheyAre() {
        val a = listOf(UseRows.Row("stopwatch", "", T, T + 5_000, 0, null, 5))
        val b = listOf(UseRows.Row("stopwatch", "", T + 1_000, T + 6_000, 0, null, 5))
        assertEquals(a + b, UseRows.folded(UseRows.CLOCK, mapOf("b" to b, "a" to a)))
    }
}
