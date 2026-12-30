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
 *    This kind may put a question on the screen; [OP_SET] hands the same set
 *    with none, and says whether there is something to ask about.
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
    /**
     * THE SAME SET, HANDED QUIETLY (at every start of the app, and by itself when an event is saved): eumeter does
     * everything that needs no yes, and answers which events it reminds of and whether something new waits for one
     * ([SetReply], under [FamilyCalendar.KEY_JSON] on the phone and "json" on the socket). Named in eumeter's offers:
     * an eumeter without it (before 2026-12-30) takes single reminders only.
     */
    const val OP_SET = "capture-set"
    /** Asked OF eucalendar by eumeter (after a ring, a journey, once a day): its set as it is now, [KEY_ITEMS] as text. */
    const val OP_WANTED = "reminders-wanted"
    /** [KIND_SET], [OP_SET]: the link of one event the person asks to be reminded of now, whatever was said before. */
    const val KEY_NOW = "now"

    /** What eumeter says to a set: the events it reminds of now ([ReminderSet.eventOf]), and whether a question waits. */
    data class SetReply(val reminded: Set<String>, val ask: Boolean) {
        fun toJson(): String = JSONObject().put("reminded", org.json.JSONArray(reminded.toList())).put("ask", ask).toString()
        companion object {
            fun parse(text: String?): SetReply? = runCatching {
                val o = JSONObject(text ?: return null); val a = o.getJSONArray("reminded")
                SetReply((0 until a.length()).map { a.getString(it) }.toSet(), o.optBoolean("ask"))
            }.getOrNull()
        }
    }

    /** The argument of [OP_SET]: the set, and the one event asked for by hand ([KEY_NOW]). */
    fun setArg(itemsText: String, now: String? = null): String = JSONObject().put(KEY_ITEMS, itemsText).apply { now?.let { put(KEY_NOW, it) } }.toString()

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

    /** One time of a reminder that comes every month: on [day] at [time]. */
    fun everyMonth(day: Int, time: String): JSONObject = JSONObject().put("anchor", "$day $time")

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
        /** The set as text; packed when it is long (a socket's line and an Android extra both have an end). */
        fun itemsText(): String = org.json.JSONArray().apply { items.forEach { put(it) } }.toString().let { if (it.length <= LONG) it else pack(it) }

        companion object {
            private val TIME_KEYS = listOf("anchor", "once", "date", "every", "unit", "time", "from")

            private const val LONG = 16_000
            private const val PACKED = "gz:"
            private const val UNPACKED_MOST = 8 * 1024 * 1024
            private fun pack(text: String): String = PACKED + java.util.Base64.getEncoder().encodeToString(
                java.io.ByteArrayOutputStream().also { out -> java.util.zip.GZIPOutputStream(out).use { it.write(text.toByteArray()) } }.toByteArray())
            private fun unpack(text: String): String {
                if (!text.startsWith(PACKED)) return text
                val out = java.io.ByteArrayOutputStream(); val part = ByteArray(16_384)
                java.util.zip.GZIPInputStream(java.util.Base64.getDecoder().decode(text.removePrefix(PACKED)).inputStream()).use { while (true) { val n = it.read(part); if (n < 0) break; out.write(part, 0, n); require(out.size() <= UNPACKED_MOST) } }
                return out.toString("UTF-8")
            }

            /** The set in [itemsText] as [app] may hand it; null when it is not a list. */
            fun parse(app: String, itemsText: String?): ReminderSet? {
                val a = runCatching { org.json.JSONArray(unpack(itemsText ?: return null)) }.getOrNull() ?: return null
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

            /** The event an item is for: its link without the words it carries. */
            fun eventOf(link: String?): String? = EuLink.parse(link)?.let { it.app + "/" + it.kind + "/" + it.id }

            /** One time of an item. [at]: a single time's moment; null for one that repeats (always still to come). */
            private class Time(val json: JSONObject, val key: String, val at: Long?, val on: Boolean) {
                fun coming(now: Long) = at == null || at > now
            }

            private fun timeOf(o: JSONObject, on: Boolean, zone: java.time.ZoneId): Time? {
                val j = time(o) ?: return null
                val date = runCatching { java.time.LocalDate.parse(j.optString("date")) }.getOrNull()
                val clock = runCatching { java.time.LocalTime.parse(j.optString("anchor").padStart(5, '0')) }.getOrNull()
                if (j.optBoolean("once") && date != null && clock != null) {
                    val at = date.atTime(clock).atZone(zone).toInstant().toEpochMilli()
                    return Time(j, "$at", at, on)
                }
                val from = runCatching { java.time.LocalDate.parse(j.optString("from")) }.getOrNull()
                val days = j.optInt("every") * (if (j.optString("unit") == "weeks") 7 else 1)
                // the same days counted from an earlier or a later one of them are the same repeat
                if (from != null && days > 0) return Time(j, "every $days ${Math.floorMod(from.toEpochDay(), days.toLong())} ${j.optString("time")}", null, on)
                return Time(j, TIME_KEYS.joinToString("|") { k -> if (j.has(k)) j.get(k).toString() else "" }, null, on)
            }

            private fun timesOf(o: JSONObject, zone: java.time.ZoneId): List<Time> = listOfNotNull(timeOf(o, o.optBoolean("mainArmed", true) || o.optJSONArray("also") == null, zone)) +
                (o.optJSONArray("also")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { timeOf(it, it.optBoolean("armed", true), zone) } }.orEmpty())

            /** Is [t] one of [all], or a day one of its repeats falls on? */
            private fun within(t: Time, all: List<Time>, zone: java.time.ZoneId): Boolean = all.any { w ->
                if (w.key == t.key) return@any true
                val at = java.time.Instant.ofEpochMilli(t.at ?: return@any false).atZone(zone); val clock = "%02d:%02d".format(at.hour, at.minute)
                val from = runCatching { java.time.LocalDate.parse(w.json.optString("from")) }.getOrNull()
                if (from != null) w.key == "every ${w.key.split(' ')[1]} ${Math.floorMod(at.toLocalDate().toEpochDay(), w.key.split(' ')[1].toLong())} $clock" && at.toLocalDate() >= from
                else w.at == null && w.json.optString("anchor") == "${at.dayOfMonth} $clock"
            }

            /**
             * What a set changes: the tiles' new [configs] (only those that change) and what is new and needs the
             * person's yes the first time ([add], through [added]). [ask]: some of it was not said "Not now" to.
             * What to keep as "handed on this device": [handed] while [add] is not written, [all] once it is,
             * [refused] after "Not now".
             */
            class Change(val configs: Map<String, String>, val add: List<JSONObject>, val ask: Boolean, val handed: String, val all: String, val refused: String)

            /** What this device handed of one event: as it stood ([of]), the items it went as, every time of it, and whether the person deleted it or said "Not now". */
            private data class Handed(val of: String, val items: List<String> = emptyList(), val times: Set<String> = emptySet(), val gone: Boolean = false, val no: Boolean = false)

            private fun readHanded(before: String?): Pair<Map<String, Handed>, Set<String>> {
                val o = runCatching { JSONObject(before ?: "") }.getOrNull()
                    // the list of 2026-12-29: [what for, the item] pairs
                    ?: return emptyMap<String, Handed>() to runCatching { org.json.JSONArray(before ?: "[]") }.getOrDefault(org.json.JSONArray())
                        .let { a -> (0 until a.length()).mapNotNull { a.optJSONArray(it)?.optString(1) }.toSet() }
                fun words(a: org.json.JSONArray?) = a?.let { (0 until it.length()).map { i -> it.optString(i) } }.orEmpty()
                return o.keys().asSequence().associateWith { k -> o.getJSONObject(k).let { Handed(it.optString("of"), words(it.optJSONArray("items")), words(it.optJSONArray("times")).toSet(), it.optBoolean("gone"), it.optBoolean("no")) } } to emptySet()
            }

            private fun written(m: Map<String, Handed>): String = JSONObject().apply {
                for ((k, h) in m) put(k, JSONObject().put("of", h.of).put("items", org.json.JSONArray(h.items)).put("times", org.json.JSONArray(h.times.toList())).apply { if (h.gone) put("gone", true); if (h.no) put("no", true) })
            }.toString()

            private class Row(val tile: String, val o: JSONObject, val event: String, val times: List<Time>, val mine: Boolean) {
                var now: JSONObject? = o
                fun coming(ms: Long) = times.any { it.coming(ms) }
            }

            /**
             * [set] IN THE PLACE OF WHAT [app] HANDED BEFORE on this device ([before]: what the last [Change] said to
             * keep), over the reminders [tiles] (key to config).
             *
             * ONE RULE: every coming time of an event that has a reminder is in eumeter. From it:
             *  - the app's own reminder, untouched and with times to come, follows its event where it stands: new times,
             *    or gone when the event is. A time switched off stays off;
             *  - one with nothing left to come is never taken back: it is overdue until the person marks it done;
             *  - a time the person answered is answered for that time only: the event's other times are there again;
             *  - what the person changed stays as they left it and stands for the event while it has a time to come;
             *    what they deleted with times to come stays deleted. Both until the event itself is changed;
             *  - nothing without this app's own link, and nothing another device handed, is ever touched.
             *
             * [byHand]: the link of an event the person asks for now (its button): given whatever was deleted or refused.
             */
            fun change(
                app: String, set: ReminderSet, tiles: Map<String, String?>, before: String?,
                now: Long = System.currentTimeMillis(), zone: java.time.ZoneId = java.time.ZoneId.systemDefault(), byHand: String? = null,
            ): Change {
                val (was, wasList) = readHanded(before)
                val want = LinkedHashMap<String, JSONObject>().apply { for (i in set.items) eventOf(i.optString(KEY_LINK))?.let { putIfAbsent(it, i) } }
                val hand = eventOf(byHand); val day = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toString()
                val parsed = tiles.mapNotNull { (k, c) -> runCatching { JSONObject(c ?: "{}") }.getOrNull()?.let { k to it } }.toMap()
                val rows = parsed.flatMap { (tile, cfg) ->
                    val a = cfg.optJSONArray("reminders") ?: org.json.JSONArray()
                    (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { isOf(app, it.optString(KEY_LINK)) }.mapNotNull { o ->
                        val event = eventOf(o.optString(KEY_LINK)) ?: return@mapNotNull null
                        val times = timesOf(o, zone); val s = same(o); val w = want[event]
                        val mine = s in was[event]?.items.orEmpty() || s in wasList ||
                            // nothing is known of this event here (eumeter put back, its data cleared): the very words and times are what was handed
                            (was[event] == null && w != null && o.optString(KEY_TEXT).trim() == w.optString(KEY_TEXT).trim() &&
                                times.filter { it.coming(now) }.let { c -> c.isNotEmpty() && c.all { within(it, timesOf(w, zone), zone) } })
                        Row(tile, o, event, times, mine)
                    }
                }.groupBy { it.event }
                val done = parsed.values.flatMap { cfg -> cfg.optJSONArray("doneReminders")?.let { d -> (0 until d.length()).mapNotNull { d.optJSONObject(it) } }.orEmpty() }
                    .filter { isOf(app, it.optString(KEY_LINK)) }.groupBy { eventOf(it.optString(KEY_LINK)) }

                val kept = LinkedHashMap<String, Handed>(); val all = LinkedHashMap<String, Handed>(); val add = ArrayList<JSONObject>(); var ask = false
                for (event in rows.keys + want.keys) {
                    val w = want[event]; val here = rows[event].orEmpty(); val own = here.filter { it.mine && it.coming(now) }
                    if (w == null) { own.forEach { it.now = null }; continue }
                    val h = was[event]; val asked = event == hand; val as_ = h != null && h.of == whatFor(w) && !asked
                    // what was answered, and what was only taken along with it: a reminder ticked off with times to come
                    val answered = HashSet<String>(); val open = HashSet<String>()
                    for (d in done[event].orEmpty()) {
                        val at = d.optLong("doneAt"); val t = timesOf(d, zone)
                        val early = if (t.any { it.at != null && it.at <= at }) null else t.filter { it.at != null }.minByOrNull { it.at!! }
                        for (one in t) if (one === early || (one.at != null && one.at <= at)) answered += one.key else open += one.key
                    }
                    // a time ticked off ahead of its hour is answered: it is not asked for again
                    val wanted = timesOf(w, zone).filter { asked || it.key !in answered }
                    if (own.isNotEmpty()) {
                        own.drop(1).forEach { it.now = null }
                        if (wanted.isEmpty()) { own.first().now = null; val n = Handed(whatFor(w), h?.items.orEmpty()); kept[event] = n; all[event] = n; continue }
                        val r = own.first(); val held = r.times.map { it.key }.toSet()
                        val asItIs = !asked && r.o.optString(KEY_TEXT).trim() == w.optString(KEY_TEXT).trim() && r.o.optString(KEY_LINK) == w.optString(KEY_LINK) &&
                            wanted.all { it.key in held } && r.times.filter { it.coming(now) }.let { c -> c.all { t -> wanted.any { it.key == t.key && maxOf(it.json.optString("from"), day) == maxOf(t.json.optString("from"), day) } } }
                        if (!asItIs) r.now = renewed(setItem(w.optString(KEY_TEXT), w.optString(KEY_LINK), wanted.map { it.json }, w.optString(KEY_OF))!!, r, now, zone, keepOff = !asked)
                        val n = Handed(whatFor(w), (h?.items.orEmpty() + same(r.o) + same(r.now!!)).distinct().takeLast(12), wanted.map { it.key }.toSet() + (if (as_) h!!.times else emptySet()))
                        kept[event] = n; all[event] = n
                        continue
                    }
                    // the person's own copy stands for the event as long as it has a time to come
                    if (as_ && here.any { it.coming(now) }) { kept[event] = h!!; all[event] = h; continue }
                    val left = as_ && here.isEmpty() && (h!!.gone || h.times.any { k -> (k.toLongOrNull()?.let { it > now } ?: true) && k !in open && k !in answered })
                    if (left) { val n = h!!.copy(gone = true); kept[event] = n; all[event] = n; continue }
                    val held = here.flatMap { r -> r.times.filter { !asked || (it.on && r.o.optBoolean("armed", true)) } }.map { it.key }.toSet()
                    val new = wanted.filter { asked && it.key !in held || it.key !in held && it.key !in answered && (!as_ || it.key !in h!!.times || it.key in open) }
                    if (new.isEmpty()) { val n = h?.takeIf { as_ } ?: Handed(whatFor(w), times = wanted.map { it.key }.toSet()); kept[event] = n; all[event] = n; continue }
                    val item = setItem(w.optString(KEY_TEXT), w.optString(KEY_LINK), new.map { it.json }, w.optString(KEY_OF))!!
                    add += item
                    if (h?.no != true || !as_) ask = true
                    if (as_) kept[event] = h!!
                    all[event] = Handed(whatFor(w), (h?.items.orEmpty() + same(item)).takeLast(12), wanted.map { it.key }.toSet() + (if (as_) h!!.times else emptySet()))
                }
                val configs = LinkedHashMap<String, String>()
                for ((tile, cfg) in parsed) {
                    val mine = rows.values.flatten().filter { it.tile == tile && it.now !== it.o }.takeIf { it.isNotEmpty() } ?: continue
                    val a = cfg.getJSONArray("reminders"); val out = org.json.JSONArray()
                    for (i in 0 until a.length()) { val r = mine.firstOrNull { it.o === a.opt(i) }; if (r == null) out.put(a.get(i)) else r.now?.let { out.put(it.apply { remove(KEY_OF) }) } }
                    configs[tile] = cfg.put("reminders", out).toString()
                }
                val refused = kept + add.associate { a -> eventOf(a.optString(KEY_LINK))!!.let { k -> k to (kept[k]?.copy(no = true) ?: Handed(whatFor(a), no = true)) } }
                return Change(configs, add, ask, written(kept), written(all), written(refused))
            }

            /** The events [tiles] remind of: those with a reminder of [app]'s, handed or the person's, that is switched on with a time to come. */
            fun reminded(app: String, tiles: Collection<String?>, now: Long = System.currentTimeMillis(), zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): Set<String> =
                tiles.flatMap { c -> runCatching { JSONObject(c ?: "{}").optJSONArray("reminders") }.getOrNull()?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty() }
                    .filter { o -> o.optBoolean("armed", true) && isOf(app, o.optString(KEY_LINK)) && timesOf(o, zone).any { it.on && it.coming(now) } }
                    .mapNotNull { eventOf(it.optString(KEY_LINK)) }.toSet()

            private fun whatFor(o: JSONObject) = o.optString(KEY_OF).ifBlank { same(o) }

            /**
             * [w] in the place of the reminder in [r]: a time both have keeps the switch the person gave it. The last
             * time that has passed stays with it, so a tick right after its ring answers that ring and no other.
             */
            private fun renewed(w: JSONObject, r: Row, now: Long, zone: java.time.ZoneId, keepOff: Boolean): JSONObject {
                val old = r.times.associateBy { it.key }; val times = timesOf(w, zone)
                val last = r.times.filter { it.at != null && it.at <= now }.maxByOrNull { it.at!! }?.takeIf { it.key !in times.map { t -> t.key } }
                return setItem(w.optString(KEY_TEXT), w.optString(KEY_LINK), times.map { it.json } + listOfNotNull(last?.json))!!.apply {
                    val also = optJSONArray("also")
                    if (keepOff) {
                        if (!r.o.optBoolean("armed", true) && times.any { it.key in old }) put("armed", false)
                        if (also != null && old[times.first().key]?.on == false) put("mainArmed", false)
                        times.drop(1).forEachIndexed { i, t -> if (old[t.key]?.on == false) also!!.getJSONObject(i).put("armed", false) }
                    }
                    if (last != null) also!!.getJSONObject(also.length() - 1).put("armed", last.on)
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
