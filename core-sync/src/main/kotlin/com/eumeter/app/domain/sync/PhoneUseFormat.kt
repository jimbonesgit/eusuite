package com.eumeter.app.domain.sync

import org.json.JSONObject

/**
 * PHONE USE ON DISK AND IN THE RECORD — one definition for both apps
 * (2026-10-22, Jim: "the right architecture for sustainable").
 *
 * Raw usage events live OUTSIDE the main record's entries: on the phone in
 * their own table, in the folder as SEALED DAILY FILES
 *
 *     phone-use/<writerId>/<yyyy-MM-dd>.csv
 *
 * written once when the day is over and never changed — nothing to merge,
 * nothing re-sent; eusync's daily pass carries each new file once. Main
 * record only: never under rooms/. A file is plain CSV, one event a line:
 *
 *     kind,app,start,end,tzOffsetMin,tzId
 *
 * start/end are epoch ms (an unlock has start == end); tzOffsetMin and tzId
 * are where it happened — the record's own convention, so these events
 * line up with every other entry by the clock they were lived on, travel
 * included. A file holds the events whose START falls on that date BY
 * THEIR OWN CLOCK.
 *
 * The METRICS are ordinary rows of the record (archived until brought to
 * home), marked by config key [CONFIG_KEY]: "screen", "unlocks" or
 * "app:<package>". Their entries are not stored anywhere — they are these
 * events, read where a view needs them.
 */
object PhoneUseFormat {
    const val DIR = "phone-use"
    const val CONFIG_KEY = "phoneUse"
    const val HEADER = "kind,app,start,end,tzOffsetMin,tzId"

    /** Which events a metric stands for: (event kind, package or ""). */
    data class Key(val kind: String, val pkg: String)

    fun keyOf(config: String?): Key? {
        val v = runCatching { JSONObject(config ?: "{}").optString(CONFIG_KEY, "") }.getOrDefault("")
        return when {
            v == "screen" -> Key("screen", "")
            v == "unlocks" -> Key("unlock", "")
            v.startsWith("app:") -> Key("app", v.removePrefix("app:"))
            else -> null
        }
    }

    fun configValue(kind: String, pkg: String): String = when (kind) {
        "screen" -> "screen"
        "unlock" -> "unlocks"
        else -> "app:$pkg"
    }

    data class Event(
        val kind: String, val pkg: String, val start: Long, val end: Long,
        val tzOffsetMin: Int? = null, val tzId: String? = null,
    ) {
        /** "yyyy-MM-dd" of [start] on the clock where it happened. */
        val localDate: String get() {
            val local = start + (tzOffsetMin ?: 0) * 60_000L
            val c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = local }
            return "%04d-%02d-%02d".format(c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH))
        }
        /** The entry it reads as: a duration in seconds, or one unlock. */
        val value: Long get() = if (kind == "unlock") 1L else (end - start) / 1000L
        /** Stable identity, the same on every device that reads it. */
        val uid: String get() = SyncStamp.importUid("phone-use", kind, pkg, start.toString())
    }

    fun line(e: Event): String = "${e.kind},${e.pkg},${e.start},${e.end},${e.tzOffsetMin ?: ""},${e.tzId ?: ""}"

    fun parse(text: String): List<Event> = text.lineSequence().mapNotNull { l ->
        if (l.isBlank() || l == HEADER) return@mapNotNull null
        val p = l.split(',')
        if (p.size < 4) return@mapNotNull null
        Event(
            p[0], p[1], p[2].toLongOrNull() ?: return@mapNotNull null, p[3].toLongOrNull() ?: return@mapNotNull null,
            tzOffsetMin = p.getOrNull(4)?.toIntOrNull(), tzId = p.getOrNull(5)?.takeIf { it.isNotBlank() },
        )
    }.toList()

    fun fileName(date: String) = "$date.csv"
    fun dateOfFile(name: String): String? = name.removeSuffix(".csv").takeIf { Regex("\\d{4}-\\d{2}-\\d{2}").matches(it) }
}
