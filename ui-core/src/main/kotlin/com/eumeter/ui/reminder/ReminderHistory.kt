package com.eumeter.ui.reminder

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

// WHAT CAME OF A REMINDER, IN WORDS (Jim, 2026-12-20: "uninterpretable.
// what even are these opaque numbers and codes … just zeros and numbers and
// checkmarks from nowhere"). A reminder's row in the record keeps the
// reminder's words (valueText), the seconds until it was answered (valueInt,
// 0 when it was checked off by hand) and the engine's stamp in the first
// line of the note ("🔔 09:00 · seen 09:04", "✓ done 09:10"). Every list
// that shows a row of any metric showed the number and the stamp as they
// are stored: "0", "35120", "✓ done 09:10". Read here, once, for all of
// them: WHAT the reminder said, WHAT CAME OF IT, and the person's own note.

/** One past ring (or completion) of a reminder, as it is said. */
data class ReminderHappened(
    /** The reminder's own words; "" when the row holds none. */
    val words: String,
    /** "Done", "Answered 12 min later", "Not answered". */
    val outcome: String,
    val answered: Boolean,
    /** The person's own note on it, never the engine's stamp. */
    val note: String,
)

/** A reminder's row read into words: [secs] is the row's valueInt, [note] its whole stored note. */
fun reminderHappened(words: String?, secs: Long?, note: String?): ReminderHappened {
    val stamp = reminderNoteStamp(note)
    val outcome = when {
        stamp.startsWith("✓") -> "Done"
        secs == null && stamp.isEmpty() -> ""          // written by hand or brought in: nothing more is known
        secs == null -> "Not answered"
        stamp.isEmpty() && secs == 0L -> "Done"
        else -> "Answered " + answeredAfter(secs)
    }
    // The phone's entry editor once put the seconds in the words' box and saved them over the words (mended 2026-12-20):
    // such a row's words are gone, and the number in their place is never shown as if the person had written it.
    val said = words.orEmpty().trim().let { if (secs != null && it == secs.toString()) "" else it }
    return ReminderHappened(said, outcome, secs != null, reminderNoteText(note))
}

/** "right away", "12 min later", "3 h later", "2 days later": as coarse as it matters. */
private fun answeredAfter(secs: Long): String = when {
    secs < 90 -> "right away"
    secs < 90 * 60 -> "${(secs + 30) / 60} min later"
    secs < 36 * 3600 -> "${(secs + 1800) / 3600} h later"
    else -> "${(secs + 43_200) / 86_400} days later"
}

/** One line for a log or a data page that shows any metric's row: "Take the bins out · Done". */
fun reminderRowText(words: String?, secs: Long?, note: String?): String =
    reminderHappened(words, secs, note).let { h -> listOf(h.words.ifBlank { "Reminder" }, h.outcome).filter { it.isNotBlank() }.joinToString(" · ") }

/**
 * A DAY OF THE HISTORY: the same reminder ringing many times in a day
 * ("every 30 minutes") is one line with how many of them were answered,
 * opened by a tap; everything else is a line of its own.
 */
data class ReminderDay(val day: Long, val title: String, val lines: List<ReminderLineOfDay>)
data class ReminderLineOfDay(val words: String, val firings: List<ReminderFiring>) {
    val many: Boolean get() = firings.size > 1
    val summary: String get() = firings.count { it.answered }.let { n ->
        "${firings.size} times, " + when (n) { 0 -> "none answered"; firings.size -> "all answered"; else -> "$n answered" }
    }
}

/** [history] (newest first) by day, newest day first. From [manyFrom] rings of one reminder in a day on, they share a line. */
fun reminderDays(history: List<ReminderFiring>, now: Long, zone: TimeZone = TimeZone.getDefault(), manyFrom: Int = 3): List<ReminderDay> {
    fun midnight(ms: Long) = Calendar.getInstance(zone).apply {
        timeInMillis = ms; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    val today = midnight(now).timeInMillis
    val yesterday = midnight(now).apply { add(Calendar.DAY_OF_YEAR, -1) }.timeInMillis
    val fmt = SimpleDateFormat("EEEE yyyy/MM/dd", Locale.getDefault()).apply { timeZone = zone }
    return history.sortedByDescending { it.at }.groupBy { midnight(it.at).timeInMillis }.map { (day, rows) ->
        val lines = ArrayList<ReminderLineOfDay>()
        val counts = rows.filter { !it.restorable && it.note.isBlank() }.groupBy { it.text }
        val told = HashSet<String>()
        for (f in rows) {
            val same = counts[f.text].orEmpty()
            if (same.size >= manyFrom && f in same) { if (told.add(f.text)) lines += ReminderLineOfDay(f.text, same) }
            else lines += ReminderLineOfDay(f.text, listOf(f))
        }
        ReminderDay(day, when (day) { today -> "Today"; yesterday -> "Yesterday"; else -> fmt.format(Date(day)) }, lines)
    }
}
