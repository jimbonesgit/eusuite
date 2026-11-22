package com.eumeter.common

import org.json.JSONObject

/**
 * CAPTURE INTO EUMETER (docs/INTEGRATION.md §3.3) — one family app hands
 * eumeter something to add to the record, and eumeter decides: the first time
 * it shows what and where and asks, with "without asking" per app. The
 * names are the phone's CaptureActivity extras, so both doors read one
 * shape. On the phone it is an activity started for a result (Android names
 * the caller); on a computer it is [OP] on eumeter's family socket, the
 * reply waiting while the person answers.
 *
 *  - kind [KIND_ENTRY]: a length of time ([KEY_SECS] > 0) for a DURATION
 *    metric — eutime's stopwatch run or lap. [KEY_AT] = when it ended (the
 *    entry's time), [KEY_START] for the note's line, [KEY_METRIC] = a uid
 *    eumeter gave before, [KEY_NAME] = what a new metric would be called,
 *    [KEY_NOTE]. Reply: `{ok, metric, metricName}`.
 *  - kind absent ([KIND_REMINDER]): [KEY_TEXT] (required), [KEY_AT] (ms;
 *    absent = no time), [KEY_LINK] (eu://…) → a reminder in a reminders tile.
 */
object FamilyCapture {
    const val OP = "capture"

    const val KEY_APP = "app"
    const val KEY_KIND = "kind"
    const val KIND_ENTRY = "entry"
    const val KIND_REMINDER = "reminder"
    const val KEY_TEXT = "text"
    const val KEY_AT = "at"
    const val KEY_LINK = "link"
    const val KEY_SECS = "secs"
    const val KEY_START = "start"
    const val KEY_METRIC = "metric"
    const val KEY_NAME = "name"
    const val KEY_NOTE = "note"
    const val KEY_METRIC_NAME = "metricName"
    /** An entry's tags (a JSON array of words): this run's own, kept on the entry. */
    const val KEY_TAGS = "tags"
    /** For a NUMBER metric: what one of its numbers is — [UNIT_SECONDS], [UNIT_MINUTES] or [UNIT_HOURS]. */
    const val KEY_UNIT = "unit"
    /** The entry's own uid when the caller keeps one ([entryUid]): the same uid again CHANGES that entry, never adds a second. */
    const val KEY_ENTRY = "entry"

    const val UNIT_SECONDS = "s"
    const val UNIT_MINUTES = "min"
    const val UNIT_HOURS = "h"
    val UNITS = listOf(UNIT_MINUTES, UNIT_SECONDS, UNIT_HOURS)

    /** How many seconds one [unit] is (anything unknown: minutes). */
    fun unitSecs(unit: String?): Long = when (unit) { UNIT_SECONDS -> 1L; UNIT_HOURS -> 3600L; else -> 60L }

    /** [secs] as a number of [unit]s, to two decimals (a NUMBER metric's value): 754 s → 12.57 min. */
    fun asNumber(secs: Long, unit: String?): Double = Math.round(secs * 100.0 / unitSecs(unit)) / 100.0

    /** [secs] as a WHOLE number of [unit]s (an INTEGER metric's value), rounded to the nearest. */
    fun asWhole(secs: Long, unit: String?): Long = Math.round(secs.toDouble() / unitSecs(unit))

    /**
     * THE UID OF THE ENTRY A RUN BECOMES in [metricUid] — worked out from the
     * run and the metric, so sending a run twice is one entry, the app that
     * wrote it can change or delete exactly that entry later, and eumeter can
     * tell (by [ENTRY_PREFIX]) that an entry is one a family app wrote.
     */
    fun entryUid(app: String, runId: String, metricUid: String): String = "$app-$runId@$metricUid"

    /** True when [entryUid] is one [app] wrote ([entryUid]): the only entries it may change or delete. */
    fun wroteEntry(app: String, entryUid: String?): Boolean = entryUid != null && entryUid.startsWith("$app-") && '@' in entryUid

    /** How long a computer's caller waits for the person (the ask stays open that long). */
    const val ASK_WAIT_MS = 10 * 60_000L

    data class Entry(
        val secs: Long,
        val at: Long,
        val start: Long? = null,
        val metricUid: String? = null,
        /**
         * What the thing timed is called. Only the capture ASK (eumeter's own dialog, which no family app
         * calls since 2026-11-21) offers a new metric of this name, and only when the person picks that
         * line; `clock-entry` never makes a metric.
         */
        val name: String = "Stopwatch",
        val note: String? = null,
        val tags: List<String> = emptyList(),
        /** A NUMBER metric's unit ([UNITS]); null for a duration metric. */
        val unit: String? = null,
        /** [entryUid]: set, the same uid again changes that entry. */
        val entry: String? = null,
    ) {
        fun toJson(app: String): JSONObject = JSONObject().put(KEY_APP, app).put(KEY_KIND, KIND_ENTRY)
            .put(KEY_SECS, secs).put(KEY_AT, at).put(KEY_NAME, name).apply {
                start?.let { put(KEY_START, it) }
                metricUid?.let { put(KEY_METRIC, it) }
                note?.let { put(KEY_NOTE, it) }
                if (tags.isNotEmpty()) put(KEY_TAGS, org.json.JSONArray(tags))
                unit?.let { put(KEY_UNIT, it) }
                entry?.let { put(KEY_ENTRY, it) }
            }

        /** The tags as eumeter keeps them on an entry (comma-separated), or null for none. */
        val tagsText: String? get() = tags.joinToString(", ").ifBlank { null }

        companion object {
            /** A request as it arrived; null when it isn't a usable entry. Clipped as the phone clips. */
            fun parse(o: JSONObject, now: Long = System.currentTimeMillis()): Entry? {
                if (o.optString(KEY_KIND) != KIND_ENTRY) return null
                val secs = o.optLong(KEY_SECS, 0L).takeIf { it > 0 } ?: return null
                return Entry(
                    secs = secs,
                    at = o.optLong(KEY_AT, 0L).takeIf { it > 0 } ?: now,
                    start = o.optLong(KEY_START, 0L).takeIf { it > 0 },
                    metricUid = o.optString(KEY_METRIC).takeIf { it.isNotBlank() },
                    name = o.optString(KEY_NAME).trim().take(80).ifBlank { "Stopwatch" },
                    note = o.optString(KEY_NOTE).trim().take(300).ifBlank { null },
                    tags = o.optJSONArray(KEY_TAGS)?.let { a -> (0 until a.length()).map { a.optString(it).replace(',', ' ').trim().take(60) }.filter { it.isNotBlank() }.take(30) }.orEmpty(),
                    unit = o.optString(KEY_UNIT).takeIf { it in UNITS },
                    entry = o.optString(KEY_ENTRY).trim().take(200).ifBlank { null },
                )
            }
        }
    }

    data class Reminder(val text: String, val at: Long? = null, val link: String = "") {
        fun toJson(app: String): JSONObject = JSONObject().put(KEY_APP, app).put(KEY_KIND, KIND_REMINDER).put(KEY_TEXT, text)
            .apply { at?.let { put(KEY_AT, it) }; if (link.isNotBlank()) put(KEY_LINK, link) }

        companion object {
            fun parse(o: JSONObject): Reminder? {
                val kind = o.optString(KEY_KIND)
                if (kind.isNotBlank() && kind != KIND_REMINDER) return null
                val text = o.optString(KEY_TEXT).trim().take(500).ifBlank { return null }
                return Reminder(text, o.optLong(KEY_AT, 0L).takeIf { it > 0 },
                    o.optString(KEY_LINK).takeIf { EuLink.parse(it) != null }.orEmpty())
            }
        }
    }

    /**
     * A reminder item in a reminders tile's config: a one-off at [at] (its
     * local day and time), or no time. The phone's CaptureActivity.itemJson.
     */
    fun reminderItem(r: Reminder, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): JSONObject = JSONObject().apply {
        put("text", r.text)
        if (r.at == null) put("none", true)
        else {
            val c = java.util.Calendar.getInstance(zone).apply { timeInMillis = r.at }
            put("anchor", "%02d:%02d".format(c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE)))
            put("once", true)
            put("date", "%04d-%02d-%02d".format(c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH)))
        }
        put("armed", true)
        if (r.link.isNotBlank()) put("link", r.link)
    }
}
