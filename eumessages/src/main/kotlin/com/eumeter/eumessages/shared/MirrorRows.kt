package com.eumeter.eumessages

import java.util.Calendar
import java.util.TimeZone

/** One message that reached the person: when, through which app, in which conversation. Never what it said. */
data class Arrival(val time: Long, val pkg: String, val conv: Long, val title: String)

/**
 * THE ROWS BEHIND A FIGURE of the mirror (Jim, 2026-12-06, of eutime's data
 * page and then "do the same for the other apps' data pages": a figure with
 * nothing behind it is "completely frustrating and uninteractable"). Every
 * sentence, square and bar of the mirror opens one of these: what it is, how
 * it was counted, and the arrivals it was counted from, newest first; or, for
 * "in N conversations", those conversations with how many reached the person
 * in each. Plain and tested: each choice uses the same rule the mirror counts
 * by, so the rows shown add up to the figure tapped. Compiled by the phone and the
 * computer (shared/MirrorView.kt draws it on both); `device` is the word for where it was counted.
 */
data class MirrorBehind(
    val title: String,
    val how: String,
    val arrivals: List<Arrival> = emptyList(),
    /** For "in N conversations": (conversation, its title, its app, arrivals in it), most first. */
    val conversations: List<Conversation> = emptyList(),
) {
    data class Conversation(val conv: Long, val title: String, val pkg: String, val count: Int, val latest: Long)
    val count: Int get() = if (conversations.isNotEmpty()) conversations.size else arrivals.size
}

object MirrorRows {
    /** Monday = 0, and the hour on this device's clock: the mirror's own rule for its squares. */
    fun weekHour(time: Long, zone: TimeZone = TimeZone.getDefault()): Pair<Int, Int> {
        val cal = Calendar.getInstance(zone).apply { timeInMillis = time }
        return (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7 to cal.get(Calendar.HOUR_OF_DAY)
    }

    private val DAYS = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
    private fun List<Arrival>.newest() = sortedByDescending { it.time }

    fun all(rows: List<Arrival>, weeks: Int, device: String = "phone") = MirrorBehind("Messages that reached you",
        "Every message that arrived on this $device in the last $weeks weeks, through any app eumessages reads. What you sent is not counted.", rows.newest())

    fun conversations(rows: List<Arrival>, weeks: Int) = MirrorBehind("Conversations",
        "The conversations at least one message arrived in during the last $weeks weeks, with how many arrived in each.",
        conversations = rows.groupBy { it.conv }.map { (id, a) -> MirrorBehind.Conversation(id, a.maxBy { it.time }.title, a.first().pkg, a.size, a.maxOf { it.time }) }
            .sortedWith(compareByDescending<MirrorBehind.Conversation> { it.count }.thenByDescending { it.latest }))

    fun hour(rows: List<Arrival>, day: Int, hour: Int, zone: TimeZone = TimeZone.getDefault(), device: String = "phone") = MirrorBehind(
        "${DAYS[day.coerceIn(0, 6)]}s, ${hour}:00 to ${(hour + 1) % 24}:00",
        "The messages that arrived in this hour of the week, on this $device's clock. The square is fuller the more arrived in it.",
        rows.filter { weekHour(it.time, zone) == (day to hour) }.newest())

    fun night(rows: List<Arrival>, zone: TimeZone = TimeZone.getDefault(), device: String = "phone") = MirrorBehind("Between midnight and six",
        "The messages that arrived from 0:00 up to 6:00 on this $device's clock, on any day.", rows.filter { weekHour(it.time, zone).second < 6 }.newest())

    fun through(rows: List<Arrival>, pkg: String, appName: String) = MirrorBehind("Through $appName",
        "The messages that arrived through $appName.", rows.filter { it.pkg == pkg }.newest())
}
