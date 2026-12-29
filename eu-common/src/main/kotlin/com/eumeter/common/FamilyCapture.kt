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
 *    eumeter gave before, [KEY_NAME] = what was timed (no metric is made from it),
 *    [KEY_NOTE]. Reply: `{ok, metric, metricName}`.
 *  - kind absent ([KIND_REMINDER]): [KEY_TEXT] (required), [KEY_AT] (ms;
 *    absent = no time), [KEY_LINK] (eu://…) → a reminder in a reminders tile.
 *  - kind [KIND_SET]: EVERY reminder the app keeps in eumeter, as it is now
 *    ([KEY_ITEMS]; [ReminderSet]): eucalendar's events that have a reminder.
 *    eumeter puts the set in the place of what that app handed it before ON
 *    THIS DEVICE, so a changed event's reminder is replaced and a deleted
 *    event's is withdrawn. A reminder the person made or changed is theirs.
 */
object FamilyCapture {
    const val OP = "capture"

    const val KEY_APP = "app"
    const val KEY_KIND = "kind"
    const val KIND_ENTRY = "entry"
    const val KIND_REMINDER = "reminder"
    const val KIND_SET = "reminders"
    /** [KIND_SET]: a JSON array of reminder items (as text on the phone, where it travels as an extra). */
    const val KEY_ITEMS = "items"
    /** An item of a set: what it is for, as it stands (an event before and after it is changed are two). Not kept in the tile. */
    const val KEY_OF = "of"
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
         * What the thing timed is called (the note's first word). NO METRIC IS EVER MADE FROM IT: the capture
         * ask's "A new duration metric “<name>”" line went on 2026-11-22, and `clock-entry` never made one.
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

    // ── an app's whole set of reminders (KIND_SET) ───────────────────────

    /** One time of a reminder, in a reminders tile's own grammar: once, on the local day and at the local time of [at]. */
    fun onceAt(at: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): JSONObject = reminderItem(Reminder("x", at), zone).apply { remove("text"); remove("armed") }

    /** One time of a reminder that repeats: every [n] days or weeks ([unit]) at [time] ("HH:mm"), counted from the day [from] ("YYYY-MM-DD") and never before it. */
    fun everyFrom(n: Int, unit: String, time: String, from: String): JSONObject = JSONObject().put("every", n).put("unit", unit).put("time", time).put("from", from)

    /** One reminder of a set: [text], the [link] of what it is for, and its [times] ([onceAt], [everyFrom]); null with no time. [of]: [KEY_OF]. */
    fun setItem(text: String, link: String, times: List<JSONObject>, of: String = ""): JSONObject? {
        val first = times.firstOrNull() ?: return null
        return JSONObject(first.toString()).put("text", text).put("link", link).put("armed", true).apply {
            if (times.size > 1) put("also", org.json.JSONArray().apply { times.drop(1).forEach { put(JSONObject(it.toString()).put("armed", true)) } })
            if (of.isNotBlank()) put(KEY_OF, of)
        }
    }

    /**
     * EVERY REMINDER [app] KEEPS IN EUMETER NOW. Only what a reminder item is made of is taken ([TIME_KEYS]), and only
     * items whose link is the app's own: an app replaces and withdraws its own reminders and no one else's.
     */
    class ReminderSet(val items: List<JSONObject>) {
        fun toJson(app: String): JSONObject = JSONObject().put(KEY_APP, app).put(KEY_KIND, KIND_SET).put(KEY_ITEMS, itemsText())
        fun itemsText(): String = org.json.JSONArray().apply { items.forEach { put(it) } }.toString()

        companion object {
            private val TIME_KEYS = listOf("anchor", "once", "date", "every", "unit", "time", "from")

            /** The set in [itemsText] as [app] may hand it; null when it is not a list. */
            fun parse(app: String, itemsText: String?): ReminderSet? {
                val a = runCatching { org.json.JSONArray(itemsText ?: return null) }.getOrNull() ?: return null
                return ReminderSet((0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { clean(app, it) })
            }

            private fun time(o: JSONObject): JSONObject? = JSONObject().apply { for (k in TIME_KEYS) if (o.has(k)) put(k, o.get(k)) }.takeIf { it.length() > 0 }

            private fun clean(app: String, o: JSONObject): JSONObject? {
                val text = o.optString(KEY_TEXT).trim().take(500).ifBlank { return null }
                val link = o.optString(KEY_LINK).takeIf { isOf(app, it) } ?: return null
                val also = o.optJSONArray("also")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull(::time) }.orEmpty()
                return setItem(text, link, listOf(time(o) ?: return null) + also, o.optString(KEY_OF))
            }

            /** Is [link] one of [app]'s own (under any name it had)? */
            fun isOf(app: String, link: String?): Boolean = EuLink.parse(link)?.app?.let { it in EuApps.everNamed(app) } == true

            /** What makes two items the same reminder: the words, the link and every time. Switches are not part of it. */
            fun same(o: JSONObject): String = buildString {
                append(o.optString(KEY_TEXT).trim()).append('|').append(o.optString(KEY_LINK))
                fun times(t: JSONObject) { for (k in TIME_KEYS) append('|').append(if (t.has(k)) t.get(k).toString() else "") }
                times(o)
                o.optJSONArray("also")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { append("+"); times(it) } }
            }

            /**
             * What a set changes: the tiles' new [configs] (only those that change), what is new and still to [add]
             * (through [added]), and what to keep as "handed on this device": [handed] until [add] is written, [all] once it is.
             */
            class Change(val configs: Map<String, String>, val add: List<JSONObject>, val handed: String, val all: String)

            /**
             * [set] IN THE PLACE OF WHAT [app] HANDED BEFORE on this device ([before]: the last [Change.all]), over
             * the reminders [tiles] (key to config).
             *
             * Goes: a reminder handed before, still as it was handed, that the set no longer has. Nothing else ever
             * goes: not one the person made or changed, not one another device's app handed (the record is synced,
             * what was handed is not). Stays as it stands: one the set still has. Added: the rest, but not where the
             * person has changed, deleted or done the reminder and what it is for ([KEY_OF]) is the same as then.
             */
            fun change(app: String, set: ReminderSet, tiles: Map<String, String?>, before: String?): Change {
                val was = runCatching { org.json.JSONArray(before ?: "[]") }.getOrDefault(org.json.JSONArray())
                    .let { a -> (0 until a.length()).mapNotNull { a.optJSONArray(it) }.map { it.optString(0) to it.optString(1) } }
                val wasFor = was.map { it.first }.toSet(); val wasHanded = was.map { it.second }.toSet()
                val wanted = set.items.map(::same).toSet()
                val held = HashSet<String>(); val gone = HashMap<String, JSONObject>(); val configs = LinkedHashMap<String, String>()
                for ((tile, config) in tiles) {
                    val cfg = runCatching { JSONObject(config ?: "{}") }.getOrNull() ?: continue
                    val arr = cfg.optJSONArray("reminders") ?: org.json.JSONArray()
                    val kept = org.json.JSONArray()
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i)
                        val s = o?.takeIf { isOf(app, it.optString(KEY_LINK)) }?.let(::same)
                        if (s != null && s in wanted) held += s
                        else if (s != null && s in wasHanded) { gone[o.optString(KEY_LINK)] = o; continue }
                        kept.put(arr.get(i))
                    }
                    cfg.optJSONArray("doneReminders")?.let { d -> for (i in 0 until d.length()) d.optJSONObject(i)?.let(::same)?.takeIf { it in wanted }?.let(held::add) }
                    if (kept.length() != arr.length()) configs[tile] = cfg.put("reminders", kept).toString()
                }
                val add = set.items.filter { same(it) !in held && (it.optString(KEY_LINK) in gone || whatFor(it) !in wasFor) }
                fun list(items: List<JSONObject>) = org.json.JSONArray().apply { items.forEach { put(org.json.JSONArray().put(whatFor(it)).put(same(it))) } }.toString()
                return Change(configs, add.map { switchedAs(it, gone[it.optString(KEY_LINK)]) }, list(set.items - add.toSet()), list(set.items))
            }

            private fun whatFor(o: JSONObject) = o.optString(KEY_OF).ifBlank { same(o) }

            /** [o]'s times, each with its own switch. */
            private fun times(o: JSONObject): List<Pair<String, Boolean>> = listOf(time(o).toString() to o.optBoolean("mainArmed", true)) +
                (o.optJSONArray("also")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { time(it).toString() to it.optBoolean("armed", true) } }.orEmpty())

            /** [o] in the place of [old]: a time both have keeps the switch the person gave it. */
            private fun switchedAs(o: JSONObject, old: JSONObject?): JSONObject {
                val was = times(old ?: return o).toMap(); val now = times(o)
                if (now.none { it.first in was }) return o
                return JSONObject(o.toString()).apply {
                    if (!old.optBoolean("armed", true)) put("armed", false)
                    if (was[now.first().first] == false) put("mainArmed", false)
                    now.drop(1).forEachIndexed { i, t -> if (was[t.first] == false) getJSONArray("also").getJSONObject(i).put("armed", false) }
                }
            }

            /** [config] with [add] at the end of its reminders. */
            fun added(config: String?, add: List<JSONObject>): String {
                val cfg = runCatching { JSONObject(config ?: "{}") }.getOrDefault(JSONObject())
                val arr = cfg.optJSONArray("reminders") ?: org.json.JSONArray()
                add.forEach { arr.put(JSONObject(it.toString()).apply { remove(KEY_OF) }) }
                return cfg.put("reminders", arr).toString()
            }
        }
    }
}
