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
    /** Asked OF eucalendar by eumeter (after a ring, and when it starts): its set as it is now, [KEY_ITEMS] as text. */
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
    /** The zone a set's item has its times written in (an event's own); absent: whatever clock a device shows. */
    const val KEY_ZONE = "zone"
    /** Beside a tile's reminders in its config: what is known of the events they are for ([ReminderSet]). */
    const val KEY_EVENTS = "events"
    /** On a done reminder of an event: the coming moment the tick answered (0: a time that had come). [KEY_PART]: only that time was done, the reminder stays. */
    const val KEY_BACK = "back"
    const val KEY_PART = "part"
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

    /** One reminder of a set: [text], the [link] of what it is for, and its [times] ([onceAt], [everyFrom]); null with no time. [of]: [KEY_OF]; [zone]: [KEY_ZONE]. */
    fun setItem(text: String, link: String, times: List<JSONObject>, of: String = "", zone: String = ""): JSONObject? {
        val first = times.firstOrNull() ?: return null
        return JSONObject(first.toString()).put("text", text).put("link", link).put("armed", true).apply {
            if (times.size > 1) put("also", org.json.JSONArray().apply { times.drop(1).forEach { put(JSONObject(it.toString()).put("armed", true)) } })
            if (of.isNotBlank()) put(KEY_OF, of)
            if (zone.isNotBlank()) put(KEY_ZONE, zone)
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
                return setItem(text, link, listOf(time(o) ?: return null) + also, o.optString(KEY_OF), o.optString(KEY_ZONE).takeIf { z -> runCatching { java.time.ZoneId.of(z) }.isSuccess }.orEmpty())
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

            // ── what is known of an event's reminder, kept WITH it in the tile's config ──────────────────────────
            //
            // KEY_EVENTS: { event -> { of, sig, zone, until, put, gone } }. It travels with the reminders, so every device
            // reads the same facts, and an eumeter that does not know the key carries it along untouched.
            //  of    the event as it stood when its reminder was put there ([KEY_OF])
            //  sig   the item as it was put there: while it matches, the item is the app's own; changed by the person it is theirs
            //  zone  the zone the item's times are written in: a time is a moment, wherever a device stands (absent: every clock's own)
            //  until the last single moment put there; put: when that was
            //  gone  the person removed it with times to come; off: they switched it off as a whole; said: when they did either
            //  later the times "Later" put beside it (their sig): each is the person's, and goes only when that is taken away

            private fun sig(o: JSONObject): String = java.security.MessageDigest.getInstance("SHA-256").digest(same(o).toByteArray()).take(6).joinToString("") { "%02x".format(it) }
            private fun record(cfg: JSONObject, link: String?): JSONObject? = cfg.optJSONObject(KEY_EVENTS)?.let { e -> eventOf(link)?.let(e::optJSONObject) }
            private fun zoneIn(o: JSONObject): java.time.ZoneId? = runCatching { java.time.ZoneId.of(o.optString(KEY_ZONE)) }.getOrNull()

            /** The record of [o], when it is the app's own reminder of its event as it was put there. */
            private fun ownRecord(cfg: JSONObject, o: JSONObject): JSONObject? = record(cfg, o.optString(KEY_LINK))?.takeIf { it.optString("sig") == sig(o) }

            /**
             * [o] (a reminder of [cfg]) AS THIS DEVICE READS IT: an event's times written in another zone, on this device's
             * clock. A repeat shows its time here and keeps what it is counted from in "there" (the days its zone's clock
             * changes are not this one's). [o] itself when there is nothing to turn.
             */
            fun here(cfg: JSONObject, o: JSONObject, zone: java.time.ZoneId = java.time.ZoneId.systemDefault(), now: Long = System.currentTimeMillis()): JSONObject {
                if (!cfg.has(KEY_EVENTS)) return o
                val there = record(cfg, o.optString(KEY_LINK))?.let(::zoneIn) ?: return o
                if (there == zone || ownRecord(cfg, o) == null) return o
                val out = JSONObject(o.toString())
                fun turn(j: JSONObject) {
                    val t = timeOf(j, true, there) ?: return
                    if (t.at != null) { val c = onceAt(t.at, java.util.TimeZone.getTimeZone(zone)); for (k in c.keys()) j.put(k, c.get(k)); return }
                    val at = java.time.Instant.ofEpochMilli(t.next(now) ?: return).atZone(zone)
                    j.put("there", JSONObject().put("time", j.optString("time")).put("from", j.optString("from")).put(KEY_ZONE, there.id))
                    j.put("time", "%02d:%02d".format(at.hour, at.minute)).put("from", at.toLocalDate().toString())
                }
                turn(out); out.optJSONArray("also")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let(::turn) }
                return out
            }

            /** The zone [o]'s times are written in, when that is not [zone]: for the clock its words may carry. */
            fun zoneOf(cfg: JSONObject, o: JSONObject, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String =
                if (!cfg.has(KEY_EVENTS)) "" else ownRecord(cfg, o)?.let(::zoneIn)?.takeIf { it != zone }?.id.orEmpty()

            /** One time of an item. [at]: a single time's moment; null for one that repeats (always still to come). */
            private class Time(val json: JSONObject, val key: String, val at: Long?, val on: Boolean, val days: Int, val zone: java.time.ZoneId) {
                fun coming(now: Long) = at == null || at > now
                private fun on(day: java.time.LocalDate) = day.atTime(java.time.LocalTime.parse(json.optString("time").padStart(5, '0'))).atZone(zone).withLaterOffsetAtOverlap().toInstant().toEpochMilli()
                /** Its next moment after [now]; null for a passed one, and for a repeat this file does not count itself (never one of an app's). */
                fun next(now: Long): Long? {
                    if (at != null) return at.takeIf { it > now }
                    val from = runCatching { java.time.LocalDate.parse(json.optString("from")) }.getOrNull()?.takeIf { days > 0 } ?: return null
                    val since = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toEpochDay() - from.toEpochDay()
                    var day = from.plusDays(maxOf(0L, Math.floorDiv(since, days.toLong())) * days)
                    while (on(day) <= now) day = day.plusDays(days.toLong())
                    return on(day)
                }
                /** With the coming moments [answered] left out: a repeat goes on after the last of them, and the ones before it are single times. */
                fun past(answered: Set<Long>, now: Long): List<Time> {
                    val last = if (at != null) null else answered.filter { next(it - 1) == it }.maxOrNull()
                    return if (last == null) listOf(this) else generateSequence(next(now)) { next(it) }.takeWhile { it < last }.filter { it !in answered }
                        .map { Time(onceAt(it, java.util.TimeZone.getTimeZone(zone)), "$it", it, true, 0, zone) }.toList() + after(last)
                }
                /** The same repeat, beginning after its time at [ms]. */
                fun after(ms: Long): Time = Time(JSONObject(json.toString()).put("from", java.time.Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().plusDays(days.toLong()).toString()), key, null, on, days, zone)
            }

            private fun timeOf(o: JSONObject, on: Boolean, zone: java.time.ZoneId): Time? {
                val j = time(o) ?: return null
                val date = runCatching { java.time.LocalDate.parse(j.optString("date")) }.getOrNull()
                val clock = runCatching { java.time.LocalTime.parse(j.optString("anchor").padStart(5, '0')) }.getOrNull()
                if (j.optBoolean("once") && date != null && clock != null) {
                    val at = date.atTime(clock).atZone(zone).toInstant().toEpochMilli()
                    return Time(j, "$at", at, on, 0, zone)
                }
                val from = runCatching { java.time.LocalDate.parse(j.optString("from")) }.getOrNull()
                val days = j.optInt("every") * (if (j.optString("unit") == "weeks") 7 else 1)
                // the same days counted from an earlier or a later one of them are the same repeat
                if (from != null && days > 0) return Time(j, "every $days ${Math.floorMod(from.toEpochDay(), days.toLong())} ${j.optString("time")} $zone", null, on, days, zone)
                return Time(j, TIME_KEYS.joinToString("|") { k -> if (j.has(k)) j.get(k).toString() else "" }, null, on, 0, zone)
            }

            private fun timesOf(o: JSONObject, zone: java.time.ZoneId): List<Time> = listOfNotNull(timeOf(o, o.optBoolean("mainArmed", true) || o.optJSONArray("also") == null, zone)) +
                (o.optJSONArray("also")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { timeOf(it, it.optBoolean("armed", true), zone) } }.orEmpty())

            /** Is [t] one of [all], or a day one of its repeats falls on? */
            private fun within(t: Time, all: List<Time>): Boolean = all.any { w -> w.key == t.key || t.at != null && w.at == null && w.next(t.at - 1) == t.at }

            private fun laters(r: JSONObject?): Set<String> = r?.optJSONArray("later")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty().toSet()

            /** The person switched [o] on or off as a whole: said of the event, so a time put there later is as quiet. */
            fun noteSwitched(cfg: JSONObject, o: JSONObject, now: Long = System.currentTimeMillis()) { ownRecord(cfg, o)?.let { if (o.optBoolean("armed", true)) it.remove("off") else it.put("off", true).put("said", now) } }

            // ── the person's answers, about one time of an event ─────────────────────────────────────────────────

            private const val DAY = 24 * 3_600_000L
            /** How long a device remembers an event that is gone: another device may have been away as long. */
            private const val KEPT_GONE = 366 * DAY

            /** The next moment of [o], when it is an app's own reminder with a time still to come; null for every other reminder. */
            private fun more(cfg: JSONObject, o: JSONObject, now: Long, zone: java.time.ZoneId): List<Time>? =
                ownRecord(cfg, o)?.let { r -> timesOf(o, zoneIn(r) ?: zone).filter { it.coming(now) }.takeIf { it.isNotEmpty() } }

            /**
             * WHICH RING A TICK ON [o] ANSWERS: of its [rings] nobody answered yet (row to moment), the last one, while it is
             * less than a day old or nearer than the next time. Null: the tick is about what comes ([tick]).
             */
            fun ringTicked(cfg: JSONObject, o: JSONObject, rings: List<Pair<String, Long>>, now: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): Pair<String, Long>? {
                val ahead = more(cfg, o, now, zone) ?: return null
                val last = rings.filter { it.second <= now }.maxByOrNull { it.second } ?: return null
                val next = ahead.filter { it.on }.mapNotNull { it.next(now) }.minOrNull()
                return last.takeIf { now - it.second <= DAY || next == null || now - it.second < next - now }
            }

            /**
             * [o] TICKED AHEAD OF ITS NEXT TIME: that one time is answered (a single one switched off, a repeat goes on from the
             * one after) and the others stay. Answers with a done copy of that time alone; null when it is no event's own
             * reminder, or this was the last of it: then the whole reminder is done, as any other.
             */
            fun tick(cfg: JSONObject, o: JSONObject, now: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): JSONObject? {
                val ahead = more(cfg, o, now, zone) ?: return null
                if (ahead.size == 1 && ahead[0].at != null) return null
                val t = ahead.filter { it.on }.minByOrNull { it.next(now) ?: Long.MAX_VALUE }
                val at = t?.next(now) ?: return part(o, now, zone).put(KEY_BACK, 0L)
                val i = timesOf(o, t.zone).indexOfFirst { it.key == t.key }
                val target = if (i == 0) o else timeObjects(o)[i]
                if (t.at != null) { if (i == 0) o.put("mainArmed", false) else target.put("armed", false) }
                else { target.put("from", t.after(at).json.getString("from")); record(cfg, o.optString(KEY_LINK))!!.put("sig", sig(o)) }
                return part(o, at, zone).put(KEY_BACK, at)
            }

            /** Every time object of [o], in [timesOf]'s order. */
            private fun timeObjects(o: JSONObject): List<JSONObject> = listOf(o).filter { time(it) != null } +
                (o.optJSONArray("also")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { time(it) != null } }.orEmpty())

            /** One time of [o] as a done copy ([KEY_PART]): switched off, for an eumeter that would put it back as a reminder of its own. */
            fun part(o: JSONObject, at: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): JSONObject =
                reminderItem(Reminder(o.optString(KEY_TEXT), at, o.optString(KEY_LINK)), java.util.TimeZone.getTimeZone(zone)).put("armed", false).put(KEY_PART, true)

            /** The done copy [part] of a time answered ahead taken back in [cfg]: that time reminds again. */
            fun restore(cfg: JSONObject, part: JSONObject, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()) {
                val at = part.optLong(KEY_BACK).takeIf { it > 0 } ?: return
                val a = cfg.optJSONArray("reminders") ?: return
                val o = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.firstOrNull { eventOf(it.optString(KEY_LINK)) == eventOf(part.optString(KEY_LINK)) && ownRecord(cfg, it) != null } ?: return
                val r = ownRecord(cfg, o)!!; val times = timesOf(o, zoneIn(r) ?: zone)
                times.forEachIndexed { i, t ->
                    val j = timeObjects(o)[i]
                    if (t.at == at) { if (i == 0) o.put("mainArmed", true) else j.put("armed", true); return }
                    if (t.at == null && t.days > 0 && t.after(at).json.optString("from") == j.optString("from")) {
                        val day = java.time.Instant.ofEpochMilli(at).atZone(t.zone).toLocalDate()
                        if (Time(JSONObject(t.json.toString()).put("from", "$day"), t.key, null, true, t.days, t.zone).next(at - 1) == at) { j.put("from", "$day"); r.put("sig", sig(o)); return }
                    }
                }
            }

            /**
             * The person's save of a tile's reminders: [after] is the config with what they left. An event's reminder they
             * removed with times to come is noted as removed, so that no device puts it back; one they switched, as switched.
             */
            fun noteSaved(before: JSONObject, after: JSONObject, now: Long = System.currentTimeMillis(), zone: java.time.ZoneId = java.time.ZoneId.systemDefault()) {
                val events = after.optJSONObject(KEY_EVENTS) ?: return
                fun of(cfg: JSONObject) = cfg.optJSONArray("reminders")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty().groupBy { eventOf(it.optString(KEY_LINK)) }
                val was = of(before); val are = of(after)
                for (event in events.keys().asSequence().toList()) {
                    val old = was[event].orEmpty(); val new = are[event].orEmpty(); val r = events.getJSONObject(event)
                    // off because it rang and stood down is not off by the person: only a switch this save moved
                    new.firstOrNull { ownRecord(after, it) != null }?.let { o -> if (old.any { ownRecord(before, it) != null && it.optBoolean("armed", true) != o.optBoolean("armed", true) }) noteSwitched(after, o, now) }
                    val own = old.firstOrNull { ownRecord(before, it) != null }; val stands = new.any { ownRecord(after, it) != null }
                    // "Later": a single time put beside the event's own, or in the place of such a one
                    val had = old.map(::sig); val late = laters(r); val still = new.map(::sig)
                    val moved = new.size > old.size && stands || late.any { it !in still }
                    val fresh = if (!moved) emptyList() else new.filter { o -> ownRecord(after, o) == null && sig(o) !in had && timesOf(o, zone).filter { it.coming(now) }.let { t -> t.isNotEmpty() && t.all { it.at != null } } }.map(::sig)
                    (late.filter { it in still } + fresh).let { if (it.isEmpty()) r.remove("later") else r.put("later", org.json.JSONArray(it)) }
                    if (new.size >= old.size || stands) continue
                    if (if (own != null) more(before, own, now, zone) != null else new.isEmpty() && old.any { o -> timesOf(o, zone).any { it.coming(now) } }) r.put("gone", true).put("said", now)
                }
            }

            // ── an app's whole set put in the place of the last ──────────────────────────────────────────────────

            /**
             * What a set changes: the tiles' new [configs] (only those that change) and what is new and needs the
             * person's yes the first time ([add], through [added]). [ask]: some of it was not said "Not now" to.
             * What to keep as "handed on this device": [handed] while [add] is not written, [all] once it is,
             * [refused] after "Not now".
             */
            class Change(val configs: Map<String, String>, val add: List<JSONObject>, val ask: Boolean, val handed: String, val all: String, val refused: String)

            /**
             * What THIS device's copy of the app last said of one event ([of]) and when it first did ([at]); whether the person
             * said "Not now" to it here; since when the event is [gone] from the app, kept so that a withdrawal another
             * device's older tile undoes is made again. [items]: as main of 2026-12-30 kept what it handed, before the tile did.
             */
            private data class Handed(val of: String, val at: Long, val no: Boolean = false, val gone: Long = 0, val items: List<String> = emptyList())

            private fun readHanded(before: String?): Map<String, Handed> = runCatching { JSONObject(before ?: "{}") }.getOrDefault(JSONObject())
                .let { o -> o.keys().asSequence().mapNotNull { k -> o.optJSONObject(k)?.let { h ->
                    k to Handed(h.optString("of"), h.optLong("at"), h.optBoolean("no"), h.optLong("gone"), h.optJSONArray("items")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty())
                } }.toMap() }

            private fun written(m: Map<String, Handed>): String = JSONObject().apply { for ((k, h) in m) put(k, JSONObject().put("of", h.of).put("at", h.at).apply {
                if (h.no) put("no", true); if (h.gone > 0) put("gone", h.gone); if (h.items.isNotEmpty()) put("items", org.json.JSONArray(h.items))
            }) }.toString()

            private class Row(val tile: String, val o: JSONObject, val own: Boolean, val later: Boolean, val times: List<Time>) {
                var now: JSONObject? = o
                fun coming(ms: Long) = times.any { it.coming(ms) }
            }

            /**
             * [set], EVERY EVENT OF [app]'S THAT REMINDS, over the reminders [tiles] (key to config). [before]: what the last
             * [Change] on this device said to keep.
             *
             * ONE RULE: every coming time of an event that has a reminder is in eumeter. From it:
             *  - the app's own reminder follows its event where it stands: new times, or gone when the event is. A time
             *    switched off or answered stays so;
             *  - one with nothing left to come is never taken back: it is overdue until the person marks it done, and what
             *    comes later is a new one beside it;
             *  - a time put beside it with "Later" goes with the event too, and with nothing else;
             *  - what the person changed stays as they left it and stands for the event while it has a time to come;
             *    what they removed with times to come stays away. Both until the event itself is changed;
             *  - nothing without this app's own link is ever touched, and an event only another device knows is left to it.
             *
             * [byHand]: the link of an event the person asks for now (its button): given whatever was removed or refused.
             */
            fun change(
                app: String, set: ReminderSet, tiles: Map<String, String?>, before: String?,
                now: Long = System.currentTimeMillis(), zone: java.time.ZoneId = java.time.ZoneId.systemDefault(), byHand: String? = null,
            ): Change {
                val was = readHanded(before)
                val want = LinkedHashMap<String, JSONObject>().apply { for (i in set.items) eventOf(i.optString(KEY_LINK))?.let { putIfAbsent(it, i) } }
                val hand = eventOf(byHand)
                val parsed = tiles.mapNotNull { (k, c) -> runCatching { JSONObject(c ?: "{}") }.getOrNull()?.let { k to it } }.toMap()
                val touched = LinkedHashSet<String>()
                fun objects(cfg: JSONObject, key: String) = cfg.optJSONArray(key)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty().filter { isOf(app, it.optString(KEY_LINK)) }
                val records = LinkedHashMap<String, MutableList<Pair<String, JSONObject>>>()
                for ((tile, cfg) in parsed) cfg.optJSONObject(KEY_EVENTS)?.let { e -> for (k in e.keys()) if (k.substringBefore('/') in EuApps.everNamed(app)) e.optJSONObject(k)?.let { records.getOrPut(k) { ArrayList() } += tile to it } }
                val rows = parsed.flatMap { (tile, cfg) ->
                    objects(cfg, "reminders").mapNotNull { o ->
                        val event = eventOf(o.optString(KEY_LINK)) ?: return@mapNotNull null
                        val r = ownRecord(cfg, o); val w = want[event]; val times = timesOf(o, r?.let(::zoneIn) ?: zone)
                        // nothing is known of this event: the very words, and no time but the event's, are what was handed
                        val same = event !in records && event !in was && w != null && o.optString(KEY_TEXT).trim() == w.optString(KEY_TEXT).trim() &&
                            times.filter { it.coming(now) }.let { c -> c.isNotEmpty() && c.all { within(it, timesOf(w, zoneIn(w) ?: zone)) } }
                        val earlier = event !in records && same(o) in was[event]?.items.orEmpty()
                        event to Row(tile, o, r != null || same || earlier, sig(o) in laters(record(cfg, o.optString(KEY_LINK))), times)
                    }
                }.groupBy({ it.first }, { it.second })
                val done = parsed.flatMap { (tile, cfg) -> objects(cfg, "doneReminders").map { tile to it } }.groupBy({ eventOf(it.second.optString(KEY_LINK)) }, { it })

                fun forget(event: String) = records[event].orEmpty().forEach { (tile, _) -> parsed.getValue(tile).getJSONObject(KEY_EVENTS).remove(event); touched += tile }

                val kept = LinkedHashMap<String, Handed>(); val all = LinkedHashMap<String, Handed>(); val add = ArrayList<JSONObject>(); var ask = false
                for (event in rows.keys + records.keys + want.keys + was.keys) {
                    val w = want[event]; val here = rows[event].orEmpty(); val own = here.filter { it.own && it.coming(now) }; val h = was[event]
                    if (w == null) {
                        // Its to take back: an own event is in one device's eucalendar only (calendars are not synced), whatever a tile
                        // written elsewhere holds of it. An event with nothing left to come is not in the set either: a later time
                        // goes only with an own one still to come.
                        if (h == null) continue
                        own.forEach { it.now = null }; if (own.isNotEmpty()) here.filter { it.later && it.coming(now) }.forEach { it.now = null }
                        val left = here.any { it.own && it.now != null }; if (!left) forget(event)
                        val since = if (h.gone > 0) h.gone else now
                        if (left || now - since < KEPT_GONE) h.copy(gone = since).let { kept[event] = it; all[event] = it }
                        continue
                    }
                    val asked = event == hand; val of = whatFor(w); val r = records[event]?.let { rs -> (rs.firstOrNull { (t, _) -> here.any { it.own && it.tile == t } } ?: rs.maxByOrNull { it.second.optLong("put") })?.second }
                    val asItWas = r != null && r.optString("of") == of
                    // The tile has the event as it stood before: what was handed here was lost to another device's newer tile, and is
                    // put there again. But what the person said of it SINCE it was handed here stands, though they saw the older one.
                    val heard = if (h != null && !h.no && h.of == of) h.copy(gone = 0, items = emptyList())
                        // what the tile already says came before this change, whatever the other device's clock made of it
                        else Handed(of, maxOf(now, r?.optLong("said") ?: 0L))
                    val stands = !asked && r != null && (asItWas || heard.at < r.optLong("said"))
                    if (asked) done[event].orEmpty().forEach { (tile, d) -> d.put(KEY_BACK, 0L); touched += tile }
                    val answered = if (asked) emptySet() else done[event].orEmpty().map { it.second.optLong(KEY_BACK) }.filter { it > now }.toSet()
                    val wanted = timesOf(w, zoneIn(w) ?: zone).flatMap { it.past(answered, now) }
                    if (own.isNotEmpty()) {
                        val row = own.first(); own.drop(1).forEach { it.now = null }
                        val next = put(w, wanted, answered, row, now, keepOff = !asked, off = stands && r!!.optBoolean("off"))
                        val old = row.times.filter { it.coming(now) }; val new = timesOf(next, zoneIn(w) ?: zone).filter { it.coming(now) }
                        fun said(o: JSONObject, t: List<Time>) = listOf(o.optString(KEY_TEXT).trim(), o.optString(KEY_LINK), o.optBoolean("armed", true)) + t.map { Triple(it.key, it.next(now), it.on) }.toSet()
                        val stays = said(row.o, old) == said(next, new)
                        if (!stays) row.now = next
                        if (!stays || !asItWas) { known(parsed.getValue(row.tile), w, row.now!!, wanted, now, answered, r); touched += row.tile }
                        kept[event] = heard; all[event] = heard
                        continue
                    }
                    var new = wanted.filter { it.at !in answered }
                    if (stands && r!!.optBoolean("gone")) new = emptyList()
                    else if (asItWas && !asked) {
                        // the person's own copy stands for the event as long as it has a time to come; what they removed stays away
                        val until = r!!.optLong("until"); fun later(t: Time) = t.at == null || t.at > until
                        // a tick took it whole (the last time there was, or an eumeter that knows nothing of events): what else comes is there again
                        val ticked = done[event].orEmpty().any { (_, d) -> !d.optBoolean(KEY_PART) && d.optLong("doneAt") >= r.optLong("put") }
                        if (here.any { it.coming(now) }) new = emptyList()
                        // removed by an eumeter that does not note it
                        else if (here.isEmpty() && !ticked && new.any { it.at == null || !later(it) }) { r.put("gone", true).put("said", now); records[event]!!.forEach { touched += it.first }; new = emptyList() }
                        else if (!ticked) new = new.filter(::later)
                    }
                    if (new.isEmpty()) { (h?.takeIf { it.no && it.of == of } ?: heard).let { kept[event] = it; all[event] = it }; continue }
                    add += setItem(w.optString(KEY_TEXT), w.optString(KEY_LINK), new.map { it.json }, of, w.optString(KEY_ZONE))!!.apply { if (stands && r!!.optBoolean("off")) put("armed", false) }
                    if (asked || h?.no != true || h.of != of) ask = true
                    h?.let { kept[event] = it }
                    all[event] = heard
                }
                for (row in rows.values.flatten()) if (row.now !== row.o) touched += row.tile
                val configs = LinkedHashMap<String, String>()
                for (tile in touched) {
                    val cfg = parsed.getValue(tile); val mine = rows.values.flatten().filter { it.tile == tile && it.now !== it.o }
                    cfg.optJSONArray("reminders")?.let { a ->
                        val out = org.json.JSONArray()
                        for (i in 0 until a.length()) { val r = mine.firstOrNull { it.o === a.opt(i) }; if (r == null) out.put(a.get(i)) else r.now?.let(out::put) }
                        cfg.put("reminders", out)
                    }
                    configs[tile] = cfg.toString()
                }
                val refused = kept + add.associate { a -> eventOf(a.optString(KEY_LINK))!! to Handed(whatFor(a), now, no = true) }
                return Change(configs, add, ask, written(kept), written(all), written(refused))
            }

            /** The events [tiles] remind of: those with a reminder of [app]'s, handed or the person's, that is switched on with a time to come. */
            fun reminded(app: String, tiles: Collection<String?>, now: Long = System.currentTimeMillis(), zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): Set<String> =
                tiles.mapNotNull { runCatching { JSONObject(it ?: "{}") }.getOrNull() }.flatMap { cfg ->
                    cfg.optJSONArray("reminders")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
                        .filter { o -> o.optBoolean("armed", true) && isOf(app, o.optString(KEY_LINK)) && timesOf(o, ownRecord(cfg, o)?.let(::zoneIn) ?: zone).any { it.on && it.coming(now) } }
                }.mapNotNull { eventOf(it.optString(KEY_LINK)) }.toSet()

            private fun whatFor(o: JSONObject) = o.optString(KEY_OF).ifBlank { same(o) }

            /**
             * [w] with its [wanted] times in the place of the reminder in [r]: a time both have keeps the switch the person
             * gave it. Times that have passed stay with it for a day, and the last one: one that never rang is still told.
             */
            private fun put(w: JSONObject, wanted: List<Time>, answered: Set<Long>, r: Row, now: Long, keepOff: Boolean, off: Boolean): JSONObject {
                val old = r.times.associateBy { it.key }; val on = r.o.optBoolean("armed", true); val keys = wanted.map { it.key }.toSet()
                val tz = java.util.TimeZone.getTimeZone(wanted.first().zone)
                val passed = r.times.filter { it.at != null && it.at <= now && it.key !in keys }.sortedBy { it.at }.let { p -> p.filter { on && it.on && now - it.at!! <= DAY }.ifEmpty { p.takeLast(1) } }
                return setItem(w.optString(KEY_TEXT), w.optString(KEY_LINK), wanted.map { it.json } + passed.map { onceAt(it.at!!, tz) })!!.apply {
                    // switched off whole by the person, not stood down after its last ring
                    if (keepOff && (off || !on && r.times.any { it.coming(now) && it.on && it.key in keys })) put("armed", false)
                    fun off(t: Time) = t.at in answered || keepOff && old[t.key]?.on == false
                    val also = optJSONArray("also")
                    if (off(wanted.first())) put(if (also == null) "armed" else "mainArmed", false)
                    if (also == null) return@apply
                    wanted.drop(1).forEachIndexed { i, t -> if (off(t)) also.getJSONObject(i).put("armed", false) }
                    passed.forEachIndexed { i, t -> also.getJSONObject(wanted.size - 1 + i).put("armed", on && t.on) }
                }
            }

            /** Notes in [cfg] that [item] is there for the event of [w], with [times]. */
            private fun known(cfg: JSONObject, w: JSONObject, item: JSONObject, times: List<Time>, now: Long, answered: Set<Long> = emptySet(), before: JSONObject? = null) {
                val events = cfg.optJSONObject(KEY_EVENTS) ?: JSONObject().also { cfg.put(KEY_EVENTS, it) }
                val late = record(cfg, w.optString(KEY_LINK))?.optJSONArray("later")
                events.put(eventOf(w.optString(KEY_LINK))!!, JSONObject().put(KEY_OF, whatFor(w)).put("sig", sig(item)).put("put", now).apply {
                    w.optString(KEY_ZONE).takeIf { it.isNotBlank() }?.let { put(KEY_ZONE, it) }
                    times.mapNotNull { it.at }.maxOrNull()?.let { put("until", it) }
                    // quiet only because its one time was answered ahead is not off by the person
                    if (!item.optBoolean("armed", true) && (before?.optBoolean("off") == true || times.singleOrNull()?.at !in answered)) put("off", true).put("said", before?.optLong("said") ?: now)
                    if (late != null) put("later", late)
                })
            }

            /** [config] with [add] at the end of its reminders. */
            fun added(config: String?, add: List<JSONObject>, now: Long = System.currentTimeMillis(), zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String {
                val cfg = runCatching { JSONObject(config ?: "{}") }.getOrDefault(JSONObject())
                val arr = cfg.optJSONArray("reminders") ?: org.json.JSONArray()
                for (a in add) {
                    val o = JSONObject(a.toString()).apply { remove(KEY_OF); remove(KEY_ZONE) }
                    arr.put(o)
                    if (a.has(KEY_OF)) known(cfg, a, o, timesOf(o, zoneIn(a) ?: zone), now)
                }
                return cfg.put("reminders", arr).toString()
            }
        }
    }
}
