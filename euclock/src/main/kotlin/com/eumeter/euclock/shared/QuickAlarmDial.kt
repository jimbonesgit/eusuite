package com.eumeter.euclock

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.eumeter.common.FamilyClock
import com.eumeter.euclock.core.QuickAlarm
import com.eumeter.look.EuChips
import com.eumeter.ui.time.TimePickerDialog
import kotlinx.coroutines.launch

/** What the quick dial was opened with: nothing (the "+"), or what the system asked for (a time, a name, days 1 = Mon … 7 = Sun). */
data class QuickAsk(val hhmm: String? = null, val label: String = "", val days: List<Int> = emptyList())

/**
 * THE QUICK ALARM (usability U20; core/QuickAlarm): "+" opens EUMETER'S OWN
 * DIAL (ui-core TimePickerDialog, with its "Type instead" — figures on a
 * number keyboard) at once, on a likely time. OK keeps a one-off alarm, armed,
 * and the list is back with a word saying when it rings and an **Edit** door
 * for repeat, sound and the rest. "Alarm at 7:00" from the list: +, 7, 00, OK.
 *
 * The save is [Clocks.save], the editor's own: through eumeter's door when
 * eumeter is here, into euclock's own book when it isn't. A save that didn't
 * take is said, in words that stay until read.
 *
 * Always composed by the shell ([ask] null = nothing showing), so the save
 * outlives the dial that started it.
 */
@Composable
fun QuickAlarmDial(
    ask: QuickAsk?,
    clocks: Clocks,
    chips: EuChips,
    /** Opens the editor on the alarm just made (the chip's Edit). */
    onEdit: (FamilyClock.Item) -> Unit,
    onClose: () -> Unit,
    /** An alarm was just kept (the phone asks for notifications the first time: a ring shows through one). */
    onSaved: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    if (ask == null) return
    val opensOn = remember(ask) { ask.hhmm?.takeIf { QuickAlarm.parse(it) != null } ?: QuickAlarm.suggest(System.currentTimeMillis()) }
    TimePickerDialog(
        value = opensOn,
        onPick = { hhmm ->
            val edit = QuickAlarm.edit(hhmm, ask.label, ask.days)
            scope.launch {
                val known = clocks.listing.value?.items.orEmpty().map { it.uid }.toSet()
                if (edit == null || !clocks.save(edit)) {
                    chips.say(if (clocks.eumeter.value == true) "The alarm for $hhmm wasn't kept: eumeter didn't take it. Try again, or set it in eumeter."
                        else "The alarm for $hhmm wasn't kept. Try again.")
                    return@launch
                }
                onSaved()
                val now = System.currentTimeMillis()
                val made = clocks.listing.value?.items?.firstOrNull { it.kind == FamilyClock.Kind.ALARM && it.uid !in known }
                val at = made?.next ?: QuickAlarm.nextAt(hhmm, now)
                val words = at?.let { QuickAlarm.ringsIn(it, now) } ?: "Alarm set for $hhmm"
                if (made != null) chips.offer(words, action = "Edit") { onEdit(made) } else chips.say(words)
            }
        },
        onDismiss = onClose,
    )
}
