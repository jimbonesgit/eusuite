package com.eumeter.app.domain.usecase

import com.eumeter.app.domain.model.Metric
import com.eumeter.common.FamilyClock
import com.eumeter.ui.time.ClockConfig
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * MADE IN EUTIME ⇒ NO HOME TILE UNLESS ASKED (Jim, 2026-11-22). The clock
 * door makes eutime's timers with no tile; the "a live metric with no tile
 * gets one" repair (every start, every sync) then put each on the home as a
 * 2×2 slab, the quick timer included. It leaves them alone now — and still
 * gives a tile to what the person made in eumeter and to what arrives from
 * another device with none.
 */
class RepairOrphansTest {
    private fun metric(id: Long, type: Metric.InputType, config: String? = null) = Metric(id = id, name = "m$id", inputType = type, config = config)

    @Test fun `eutime's timers are not orphans, eumeter's own are`() {
        val kept = metric(1, Metric.InputType.TIMER, ClockConfig.newConfig(FamilyClock.Edit(kind = FamilyClock.Kind.TIMER, name = "Pasta", timerSecs = 600)))
        // a "Quick timer" metric left from before 2026-11-22 (none is made any more): still left alone
        val quick = metric(2, Metric.InputType.TIMER, """{"timerMode":"countdown","timerSecs":60,"${FamilyClock.QUICK_KEY}":true}""")
        val ownTimer = metric(3, Metric.InputType.TIMER, """{"timerMode":"countdown","timerSecs":300}""")
        val number = metric(4, Metric.InputType.NUMERIC)
        val app = metric(5, Metric.InputType.WIDGET)
        val takenOff = metric(6, Metric.InputType.TIMER, """{"timerMode":"countdown","timerSecs":300}""")
        val placed = metric(7, Metric.InputType.TIMER, kept.config)
        val orphans = RepairArchiveInvariantUseCase.orphansOf(
            active = listOf(kept, quick, ownTimer, number, app, takenOff, placed), onPanels = setOf(7L), unpanelled = setOf(6L),
        )
        assertEquals(listOf(3L, 4L), orphans.map { it.id })
    }

    /** Jim, 2026-11-22: "also wait for put on home when new." */
    @Test fun `an alarm and a reminder made in eutime get no tile either, eumeter's own still do`() {
        val alarm = metric(1, Metric.InputType.ALARM, ClockConfig.newConfig(FamilyClock.Edit(kind = FamilyClock.Kind.ALARM, times = listOf(FamilyClock.Time(7, 30)))))
        val reminder = metric(2, Metric.InputType.REMINDER, ClockConfig.newConfig(FamilyClock.Edit(kind = FamilyClock.Kind.REMINDER, text = "Call the bank")))
        // changed from eutime since (switched off, reworded): the mark is still there
        val alarmOff = metric(3, Metric.InputType.ALARM, ClockConfig.applyEdit(alarm.config, FamilyClock.Edit(uid = "a", kind = FamilyClock.Kind.ALARM, armed = false)))
        val ownAlarm = metric(4, Metric.InputType.ALARM, """{"alarms":[{"anchor":"07:30"}],"alarmsOn":true}""")
        val ownReminder = metric(5, Metric.InputType.REMINDER, """{"reminders":[{"text":"x","anchor":"17:00"}],"reminderMode":"single"}""")
        val orphans = RepairArchiveInvariantUseCase.orphansOf(listOf(alarm, reminder, alarmOff, ownAlarm, ownReminder), onPanels = emptySet(), unpanelled = emptySet())
        assertEquals(listOf(4L, 5L), orphans.map { it.id })
    }
}
