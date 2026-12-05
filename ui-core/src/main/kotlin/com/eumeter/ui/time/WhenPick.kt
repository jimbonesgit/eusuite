package com.eumeter.ui.time

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import java.util.Calendar

/**
 * TIME, THEN DAY — one flow, not two errands (Jim, 2026-11-26: "should
 * prompt date after you've entered time. usually if its one its both. if
 * not, can close it, but put the extra tap at the rarer type").
 *
 * Where a moment is set with a separate day button and time button (the
 * past-entry sheet on both platforms), confirming a CHANGED value opens the
 * other picker at once, set to what is already there. Changing both is one
 * flow; wanting only one costs a single close (Cancel, Esc, a tap outside,
 * or OK unchanged), and what was just picked stays. A value confirmed
 * unchanged opens nothing, and a follow-up never chains on again, so the
 * pair is at most two dialogs.
 *
 * Not used where the day is already in view beside the time (the six-wheel
 * [EntryTimeField]), nor for alarms, whose day is usually the assumed "next
 * time the clock reads it": there the common case is time alone, and a day
 * prompt would put the extra tap on the frequent side. REMINDERS DO ASK
 * (Jim, 2026-11-30: "date prompts immediately upon selecting a time in a
 * reminder or reminder manager"): QuietScheduleFields' `promptDay`, and
 * eutime's reminder editor.
 */
enum class WhenPicker { NONE, DATE, TIME }

data class WhenPick(
    val open: WhenPicker = WhenPicker.NONE,
    /** This dialog was opened BY the other one; it never opens a third. */
    val followUp: Boolean = false,
) {
    /** The person pressed the day button. */
    fun openDate() = WhenPick(WhenPicker.DATE)

    /** The person pressed the time button. */
    fun openTime() = WhenPick(WhenPicker.TIME)

    /** OK on the open picker; [changed] = the value differs from before. */
    fun confirmed(changed: Boolean): WhenPick = when {
        open == WhenPicker.NONE || !changed || followUp -> WhenPick()
        open == WhenPicker.TIME -> WhenPick(WhenPicker.DATE, followUp = true)
        else -> WhenPick(WhenPicker.TIME, followUp = true)
    }

    /** Cancel / Esc / outside: just close; anything already picked stays. */
    fun dismissed() = WhenPick()
}

/**
 * The pair of dialogs for [pick]: the shared calendar ([DatePickDialog]) and
 * the shared dial ([TimePickerDialog], with "Type instead"), wired through
 * [WhenPick]. [date] is "YYYY-MM-DD", [time] "HH:mm"; [onDate]/[onTime]
 * receive the same forms, and [onPickChange] the next flow state.
 */
@Composable
fun WhenPickerDialogs(
    pick        : WhenPick,
    onPickChange: (WhenPick) -> Unit,
    date        : String,
    time        : String,
    onDate      : (String) -> Unit,
    onTime      : (String) -> Unit,
) {
    // The shared dialogs call onPick and then onDismiss in the same click;
    // the pick decides where the flow goes, so it is held for that dismiss.
    val next = remember { arrayOfNulls<WhenPick>(1) }
    fun dismiss() {
        onPickChange(next[0] ?: pick.dismissed())
        next[0] = null
    }
    when (pick.open) {
        WhenPicker.TIME -> TimePickerDialog(
            value = time,
            onPick = { v -> onTime(v); next[0] = pick.confirmed(v != time) },
            onDismiss = ::dismiss,
        )
        WhenPicker.DATE -> DatePickDialog(
            value = date,
            onPick = { v -> onDate(v); next[0] = pick.confirmed(v != date) },
            onDismiss = ::dismiss,
        )
        WhenPicker.NONE -> {}
    }
}

/** A local moment's day as "YYYY-MM-DD". */
fun localIsoDate(ms: Long): String = Calendar.getInstance().apply { timeInMillis = ms }.let {
    "%04d-%02d-%02d".format(it.get(Calendar.YEAR), it.get(Calendar.MONTH) + 1, it.get(Calendar.DAY_OF_MONTH))
}

/** Local noon of "YYYY-MM-DD" (noon: no DST edge can tip it into another day). */
fun localNoonOf(iso: String): Long? = runCatching {
    val p = iso.trim().split("-").map { it.toInt() }
    Calendar.getInstance().apply { clear(); set(p[0], p[1] - 1, p[2], 12, 0, 0) }.timeInMillis
}.getOrNull()
