package com.eumeter.app.data.time

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * THE SILENT SNOOZE (James, 2026-11-17): the morning alarm rang, was
 * snoozed, and never rang again — and the history wrote it down as
 * "snoozed … no response", as if it had rung and been slept through.
 *
 * These pin the rules that came out of it: a ring that was due and never
 * sounded is never called "no response"; a snooze whose own signal did
 * not arrive is rung by the guard; an armed alarm whose time passed with
 * no signal is found.
 */
class AlarmSafetyNetTest {

    private val minute = 60_000L
    private val t0 = 1_800_000_000_000L          // the first ring
    private val snoozePress = t0 + 1 * minute
    private val snoozeEnds = snoozePress + 10 * minute
    private val hhmm: (Long) -> String = { "T+" + ((it - t0) / minute) }

    /** Rang at t0 (sound confirmed), snoozed a minute later for ten. */
    private val snoozed = AlarmEngine.PendingFire(
        metricId = 7, firedAt = t0, timeLabel = "07:00",
        snoozeTimes = listOf(snoozePress), snoozedUntil = snoozeEnds,
        ringingSince = t0, heardAt = t0 + 300,
    )

    // ── What gets written down ──────────────────────────────────────────────

    @Test
    fun `THE BUG - a snooze that never came back is did not ring, never no response`() {
        // Found hours later, still marked snoozed: the ring never returned.
        val found = snoozeEnds + 90 * minute
        val outcome = unansweredOutcome(snoozed, found)
        assertEquals(Unanswered.DidNotRing(snoozeEnds, afterSnooze = true), outcome)
        val note = unansweredNote(snoozed, outcome, hhmm)
        assertEquals("⏰ rang 07:00 · snoozed T+1 · did not ring again at T+11", note)
        assertFalse(note.contains("no response"))
    }

    @Test
    fun `a snooze whose signal arrived but whose sound never started is did not ring`() {
        // onSnoozeRing ran (snooze cleared, due from now) — and no sound was confirmed after.
        val back = snoozed.copy(snoozedUntil = null, ringingSince = snoozeEnds)
        val outcome = unansweredOutcome(back, snoozeEnds + 5 * minute)
        assertEquals(Unanswered.DidNotRing(snoozeEnds, afterSnooze = true), outcome)
    }

    @Test
    fun `a snooze ring that did sound and went unanswered is no response`() {
        val rang = snoozed.copy(snoozedUntil = null, ringingSince = snoozeEnds, heardAt = snoozeEnds + 200)
        val outcome = unansweredOutcome(rang, snoozeEnds + 61 * minute)
        assertEquals(Unanswered.NoResponse, outcome)
        assertEquals("⏰ rang 07:00 · snoozed T+1 · no response", unansweredNote(rang, outcome, hhmm))
    }

    @Test
    fun `written off by hand while the snooze is still running is no response`() {
        assertEquals(Unanswered.NoResponse, unansweredOutcome(snoozed, snoozePress + 2 * minute))
    }

    @Test
    fun `a first ring whose sound never started is did not ring`() {
        val silent = AlarmEngine.PendingFire(metricId = 7, firedAt = t0, timeLabel = "07:00")
        val outcome = unansweredOutcome(silent, t0 + 5 * minute)
        assertEquals(Unanswered.DidNotRing(t0, afterSnooze = false), outcome)
        assertEquals("⏰ due 07:00 · did not ring", unansweredNote(silent, outcome, hhmm))
    }

    @Test
    fun `a first ring that sounded and was never answered is no response`() {
        val rang = AlarmEngine.PendingFire(metricId = 7, firedAt = t0, timeLabel = "07:00", heardAt = t0 + 250)
        assertEquals(Unanswered.NoResponse, unansweredOutcome(rang, t0 + 61 * minute))
    }

    // ── Whether sound was heard survives the process ────────────────────────

    @Test
    fun `heard and never-heard both round-trip`() {
        val never = AlarmEngine.PendingFire(metricId = 7, firedAt = t0, timeLabel = "07:00")
        val back = pendingFiresFromJson(pendingFiresToJson(listOf(never, snoozed.copy(metricId = 8))))
        assertNull(back.getValue(7).heardAt)
        assertEquals(t0 + 300, back.getValue(8).heardAt)
        assertEquals(snoozeEnds, back.getValue(8).snoozedUntil)
    }

    @Test
    fun `a ring stored before sound was recorded is taken to have sounded`() {
        // The update must not turn yesterday's pending ring into "did not ring".
        val old = pendingFiresFromJson("""[{"metricId":7,"firedAt":$t0,"timeLabel":"07:00","ringingSince":$t0}]""").getValue(7)
        assertEquals(Unanswered.NoResponse, unansweredOutcome(old, t0 + 61 * minute))
    }

    // ── The guard: the snooze's second, independent signal ──────────────────

    @Test
    fun `the guard rings a snooze that ended without its ring`() {
        GUARD_LADDER_MS.forEach { assertEquals(GuardVerdict.SNOOZE_OVERDUE, guardVerdict(snoozed, snoozeEnds + it)) }
        assertEquals(GuardVerdict.SNOOZE_OVERDUE, guardVerdict(snoozed, snoozeEnds))
    }

    @Test
    fun `the guard waits while the snooze is running, and never rings into it`() {
        assertEquals(GuardVerdict.SNOOZE_WAITING, guardVerdict(snoozed, snoozePress + 1))
        assertEquals(GuardVerdict.SNOOZE_WAITING, guardVerdict(snoozed, snoozeEnds - 1))
    }

    @Test
    fun `the guard checks the sound of a ring that is due, until the hour is up`() {
        val ringing = snoozed.copy(snoozedUntil = null, ringingSince = snoozeEnds)
        assertEquals(GuardVerdict.CHECK_SOUND, guardVerdict(ringing, snoozeEnds + 30_000L))
        assertEquals(GuardVerdict.CHECK_SOUND, guardVerdict(ringing, snoozeEnds + AlarmRingService.MAX_RING_MS))
        assertEquals(GuardVerdict.PAST_CAP, guardVerdict(ringing, snoozeEnds + AlarmRingService.MAX_RING_MS + 1))
    }

    @Test
    fun `the guard stands down for an answered alarm`() {
        assertEquals(GuardVerdict.ANSWERED, guardVerdict(null, t0))
    }

    @Test
    fun `the backup lands inside the window where a late snooze still rings`() {
        // The guard's look must come while the snooze is DUE, not LAPSED.
        GUARD_LADDER_MS.forEach { assertEquals(SnoozeStanding.DUE, snoozeStanding(snoozeEnds, snoozeEnds + it)) }
        // Several looks, the first within half a minute, and more than one:
        // a single look is a single point of failure, which is what a snooze had.
        assertTrue(GUARD_LADDER_MS.size >= 3)
        assertTrue(GUARD_LADDER_MS.first() <= 30_000L)
        assertTrue(GUARD_LADDER_MS.toList() == GUARD_LADDER_MS.sorted())
        assertTrue(OVERDUE_SNOOZE_MS > GUARD_LADDER_MS.first())
        assertTrue(OVERDUE_SNOOZE_MS < SNOOZE_LATE_RING_MS)
    }

    // ── An armed alarm whose signal never came ──────────────────────────────

    @Test
    fun `an armed alarm past its time with no signal is found, after a grace`() {
        val armed = mapOf(7L to t0, 8L to t0 + 24 * 60 * minute)
        assertTrue(overdueArmed(armed, t0 + FIRE_GRACE_MS).isEmpty())           // the signal may still be landing
        assertEquals(mapOf(7L to t0), overdueArmed(armed, t0 + FIRE_GRACE_MS + 1))
        assertTrue(overdueArmed(armed, t0 - minute).isEmpty())                  // not due yet
    }

    // ── Phone off at the alarm's time: a notice on boot, never a late ring ──

    @Test
    fun `a phone that was off at the alarm's time never rings late on boot`() {
        // Off overnight, due 07:00, switched on 07:10; the boot receiver runs 40 s after boot.
        val now = t0 + 10 * minute + 40_000L
        assertEquals(LateFire.PHONE_WAS_OFF, lateFireVerdict(t0, now, upForMs = 40_000L))
        // …and however soon after the alarm the phone comes on: seconds, not minutes.
        assertEquals(LateFire.PHONE_WAS_OFF, lateFireVerdict(t0, t0 + 20_000L, upForMs = 15_000L))
        // …and found later still (the check on open, an hour after boot): the same answer.
        assertEquals(LateFire.PHONE_WAS_OFF, lateFireVerdict(t0, now + 60 * minute, upForMs = 40_000L + 60 * minute))
        // …and when it boots hours later.
        assertEquals(LateFire.PHONE_WAS_OFF, lateFireVerdict(t0, t0 + 5 * 60 * minute, upForMs = 2 * minute))
    }

    @Test
    fun `a phone that was running and lost the signal still rings late, within half an hour`() {
        val upSinceYesterday = 20 * 60 * minute
        // the guard's looks, the process killed, the check on open
        GUARD_LADDER_MS.forEach { assertEquals(LateFire.RING_LATE, lateFireVerdict(t0, t0 + FIRE_GRACE_MS + it, upSinceYesterday)) }
        assertEquals(LateFire.RING_LATE, lateFireVerdict(t0, t0 + LATE_FIRE_RING_MS, upSinceYesterday))
        assertEquals(LateFire.TOO_LATE, lateFireVerdict(t0, t0 + LATE_FIRE_RING_MS + 1, upSinceYesterday))
        // Restarted BEFORE the alarm's time and running at it: the phone was on.
        assertEquals(LateFire.RING_LATE, lateFireVerdict(t0, t0 + 5 * minute, upForMs = 6 * minute))
        // An app update or a killed process is not a boot: the phone's own clock decides, not the process's.
        assertFalse(phoneWasOffAt(t0, t0 + 2 * minute, upForMs = upSinceYesterday))
    }

    @Test
    fun `an alarm armed for before the boot is found at once, without the grace`() {
        val bootedAt = t0 + 10 * minute
        val now = bootedAt + 30_000L
        val armed = mapOf(7L to t0, 8L to bootedAt + 20_000L, 9L to now + 60 * minute, 10L to bootedAt - 1)
        // 7 and 10 were due while the phone was off: their signals died with the restart.
        // 8 was due since the boot, ten seconds ago: its signal may still be landing.
        assertEquals(setOf(7L, 10L), overdueArmed(armed, now, bootedAt).keys)
        // Booted long ago: only the grace decides, as before.
        assertTrue(overdueArmed(mapOf(7L to t0), t0 + FIRE_GRACE_MS, bootedAt = t0 - 60 * minute).isEmpty())
    }

    @Test
    fun `the history says did not ring, and that the phone was off`() {
        assertEquals("⏰ due 07:00 · did not ring · phone was off", neverFiredNote("07:00", phoneWasOff = true))
        assertEquals("⏰ due 07:00 · did not ring", neverFiredNote("07:00", phoneWasOff = false))
    }

    @Test
    fun `a snooze that ended while the phone was off is not rung late either`() {
        // Snoozed until T+11, phone off at T+5, on again at T+20: inside the hour a late snooze rings in.
        val now = snoozeEnds + 9 * minute + 30_000L
        assertEquals(SnoozeStanding.DUE, snoozeStanding(snoozeEnds, now))
        assertTrue(phoneWasOffAt(snoozeEnds, now, upForMs = 30_000L))
        // The phone running all along: it rings, as before.
        assertFalse(phoneWasOffAt(snoozeEnds, now, upForMs = 3 * 60 * minute))
        val outcome = unansweredOutcome(snoozed, now)
        assertEquals("⏰ rang 07:00 · snoozed T+1 · did not ring again at T+11" + PHONE_WAS_OFF_NOTE, unansweredNote(snoozed, outcome, hhmm) + PHONE_WAS_OFF_NOTE)
    }

    @Test
    fun `armed alarms round-trip, and anything unreadable is none`() {
        val armed = mapOf(7L to t0, 123456789012L to t0 + 5)
        assertEquals(armed, armedAlarmsFromJson(armedAlarmsToJson(armed)))
        assertTrue(armedAlarmsFromJson(null).isEmpty())
        assertTrue(armedAlarmsFromJson("not json").isEmpty())
    }
}
