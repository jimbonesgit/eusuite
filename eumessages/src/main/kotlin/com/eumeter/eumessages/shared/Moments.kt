package com.eumeter.eumessages

import java.util.Calendar
import java.util.TimeZone

/**
 * THE MOMENTS "LATER" MEANS, one rule for the phone and the computer (both
 * compile this file): the usual ones offered for "Answer later" and "Send
 * later", and the next time a clock time comes round.
 */
object Moments {
    /** The usual moments for "later", from [now]: only the ones still ahead. */
    fun later(now: Long = System.currentTimeMillis(), zone: TimeZone = TimeZone.getDefault()): List<Pair<String, Long>> {
        fun at(daysAhead: Int, hour: Int, weekday: Int? = null): Long = Calendar.getInstance(zone).run {
            timeInMillis = now
            if (weekday != null) { while (get(Calendar.DAY_OF_WEEK) != weekday || timeInMillis <= now) add(Calendar.DAY_OF_YEAR, 1) } else add(Calendar.DAY_OF_YEAR, daysAhead)
            set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            timeInMillis
        }
        return listOfNotNull(
            "In an hour" to now + 3600_000L,
            ("This evening" to at(0, 19)).takeIf { it.second - now > 3600_000L },
            "Tomorrow morning" to at(1, 8),
            "At the weekend" to at(0, 10, Calendar.SATURDAY),
        )
    }

    /** The next moment the clock reads [hour]:[minute]: today if that is still ahead, else tomorrow. */
    fun next(hour: Int, minute: Int, now: Long = System.currentTimeMillis(), zone: TimeZone = TimeZone.getDefault()): Long =
        Calendar.getInstance(zone).run {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= now) add(Calendar.DAY_OF_YEAR, 1)
            timeInMillis
        }

    /**
     * A time of day as a person types it where there is no clock to turn (the computer): "8:30", "08.30", "830",
     * "19", "7pm", "7:15 pm". Null = not a time.
     */
    fun clock(typed: String): Pair<Int, Int>? {
        val t = typed.trim().lowercase()
        val half = when { t.endsWith("pm") || t.endsWith("p.m.") -> 12; t.endsWith("am") || t.endsWith("a.m.") -> 0; else -> -1 }
        val digits = t.trimEnd('a', 'p', 'm', '.', ' ')
        val (h, m) = when {
            Regex("""\d{1,2}[:.h]\d{2}""").matches(digits) -> digits.split(':', '.', 'h').let { it[0].toInt() to it[1].toInt() }
            Regex("""\d{3,4}""").matches(digits) -> digits.dropLast(2).toInt() to digits.takeLast(2).toInt()
            Regex("""\d{1,2}""").matches(digits) -> digits.toInt() to 0
            else -> return null
        }
        val hour = when { half < 0 -> h; h !in 1..12 -> return null; else -> h % 12 + half }
        return if (hour in 0..23 && m in 0..59) hour to m else null
    }
}

/**
 * ROUNDS: messages reach the person at the times they chose, not at the
 * sender's ("08:30,13:00,18:30"). The arithmetic, shared by the phone's
 * Later and the computer's.
 */
object Rounds {
    /** How long after a round's time still counts as that round (a timer can be late; a computer can have slept). */
    const val LATE_MINUTES = 15
    const val THREE_A_DAY = "08:30,13:00,18:30"

    fun times(rounds: String): List<Pair<Int, Int>> = rounds.split(',').mapNotNull { t ->
        val p = t.trim().split(':'); if (p.size != 2) null else (p[0].toIntOrNull() ?: return@mapNotNull null) to (p[1].toIntOrNull() ?: return@mapNotNull null)
    }.filter { it.first in 0..23 && it.second in 0..59 }.sortedBy { it.first * 60 + it.second }

    /** The times as they are kept: each once, in the day's order, two digits each. */
    fun write(times: List<Pair<Int, Int>>): String = times.distinct().sortedBy { it.first * 60 + it.second }.joinToString(",") { "%02d:%02d".format(it.first, it.second) }

    /** The next round after [now], or null when there are no rounds. */
    fun next(rounds: String, now: Long, zone: TimeZone = TimeZone.getDefault()): Long? {
        val ts = times(rounds).ifEmpty { return null }
        val cal = Calendar.getInstance(zone)
        for (day in 0..1) for ((h, m) in ts) {
            cal.timeInMillis = now; cal.add(Calendar.DAY_OF_YEAR, day)
            cal.set(Calendar.HOUR_OF_DAY, h); cal.set(Calendar.MINUTE, m); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
            if (cal.timeInMillis > now) return cal.timeInMillis
        }
        return null
    }

    /** Is [now] within [LATE_MINUTES] after one of the rounds? */
    fun due(rounds: String, now: Long, zone: TimeZone = TimeZone.getDefault()): Boolean {
        val cal = Calendar.getInstance(zone).apply { timeInMillis = now }
        val minute = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return times(rounds).any { (h, m) -> minute - (h * 60 + m) in 0..LATE_MINUTES }
    }

    /** What a round brings, in one notification's words: (title, text). */
    fun brought(messages: Int, people: Int): Pair<String, String> =
        (if (messages == 1) "1 message" else "$messages messages") to
            (if (people == 1) "from one conversation, held for this round" else "from $people conversations, held for this round")
}

/**
 * THE WORDS of what waits and what is quiet, said the same on the phone and
 * the computer: answering later, a message going later, a conversation's
 * notifications.
 */
object LaterWords {
    const val ANSWER_LATER = "Answer later…"
    const val TITLE = "Answer later"
    const val NOTE_HINT = "A word to yourself (optional)"
    const val PICK = "Pick a time…"
    const val IN_EUMETER = "Also in eumeter's reminders"
    const val DEALT_WITH = "Dealt with"
    const val SEND_LATER = "Send later"
    const val WAITED = "Its time came, and it could not go from here"
    /** The settings' words for the moment in which a message can be taken back. */
    const val SENDING_TITLE = "Sending"
    const val SENDING_ABOUT = "Hold every message a few seconds before it goes, with Undo. To send one at a chosen time instead, use the clock beside Send."
    val HOLDS = listOf("At once" to 0, "5 s" to 5, "10 s" to 10, "30 s" to 30)

    /** What the person is told when a conversation they put off comes back. */
    fun meantTo(note: String) = if (note.isBlank()) "You meant to answer this." else "You meant to answer this: $note"
    /** …and when a message's time came and nothing could take it. */
    fun couldNotGo(app: String) = "Ready to send, but it could not go from here: open it to send it in $app."

    /** Under a message that waits: how long still, by the seconds left ([left] < 90) or its moment ([at], already worded). */
    fun goes(waiting: Boolean, left: Long, at: String) = when { waiting -> WAITED; left < 90 -> "Goes in $left s"; else -> "Goes $at" }

    /** The line under a conversation's row and in its thread. */
    fun toAnswer(at: String, note: String, sep: String = " · ") = listOf(at, note).filter { it.isNotBlank() }.joinToString(sep)

    /** A conversation's notifications: (state, name, what it does), in the menu's order. */
    val NOTIFY = listOf(
        Triple(0, "As usual", "Notified like everything else: at once, or at the next round if you keep rounds."),
        Triple(2, "Always through", "Notified at once, even between rounds, and while notifications show only in eumeter's bell (a room, a session, or always)."),
        Triple(1, "Muted", "Its messages arrive and wait in the inbox, counted in grey. eumessages raises nothing for them."),
    )

    /**
     * What muting does and does not silence, for the line under Mute. [own] = eumessages carries this conversation
     * itself (texts as the SMS app, a linked Signal one-to-one): nothing else announces it. [takenDown] = eumessages
     * delivers the notifications and takes the apps' own down.
     */
    fun mute(muted: Boolean, app: String, own: Boolean, takenDown: Boolean): String = when {
        muted -> "Muted: counted in grey, nothing raised"
        own -> "No sound, no notification; a grey count"
        takenDown -> "eumessages stays silent. $app's own sound comes first: mute it there too"
        else -> "eumessages stays silent. $app itself may still sound: mute it there too"
    }
}
