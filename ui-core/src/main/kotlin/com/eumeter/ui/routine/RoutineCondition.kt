package com.eumeter.ui.routine

import com.eumeter.ui.model.NumericValueFilter
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId

/*
 * ONLY IF (docs/ROUTINES.md §11.2; Jim, 2026-11-22: "conditions and
 * Boolean logic"). One small tree per routine: and / or / not over things
 * eumeter can judge BY ITSELF, offline, from the record and the clock.
 *
 * This file is the pure half, shared as source by the phone and the
 * desktop: the tree, its JSON, how it is judged, its words. Each app's
 * engine only gathers the facts ([ConditionFacts]).
 *
 * THREE VALUES, NOT TWO. A leaf can be UNKNOWN: a metric that has no entry
 * at all, a leaf kind this build does not know, a fact the device cannot
 * read. Unknown is never turned into "yes": "not unknown" is still unknown,
 * and a routine runs only when its whole condition is TRUE. So a build that
 * cannot judge a condition never runs the routine on a guess.
 *
 * UNKNOWN FIELDS ARE KEPT, as everywhere in a routine: every node remembers
 * the JSON it was read from and writes its own fields over a copy of it.
 */

sealed class RoutineCondition {
    abstract val raw: String?

    /** "all of these". */
    data class All(val of: List<RoutineCondition>, override val raw: String? = null) : RoutineCondition()
    /** "any of these". */
    data class AnyOf(val of: List<RoutineCondition>, override val raw: String? = null) : RoutineCondition()
    data class Not(val of: RoutineCondition, override val raw: String? = null) : RoutineCondition()

    /** The firing's local day is one of [days]. */
    data class Days(val days: Set<DayOfWeek>, override val raw: String? = null) : RoutineCondition()

    /** The firing's local time of day is from [from] up to (not including) [to], HH:mm; [to] before [from] crosses midnight. */
    data class Between(val from: String, val to: String, override val raw: String? = null) : RoutineCondition()

    /** A session is running in the room [roomUid], or in any room when null. */
    data class Session(val roomUid: String?, override val raw: String? = null) : RoutineCondition()

    /** The metric [metricUid]'s [of] (latest value, or today's total) passes [test]. */
    data class Metric(
        val metricUid: String,
        val of: MetricOf = MetricOf.LATEST,
        val test: MetricTest = MetricTest.Recorded,
        override val raw: String? = null,
    ) : RoutineCondition()

    /** The routine [routineUid] (this one when null) has run today: on this device, or on any by what it recorded. */
    data class Ran(val routineUid: String?, override val raw: String? = null) : RoutineCondition()

    /** eumeter's clock is hidden right now (ui-core ClockHide). */
    data class ClockHidden(override val raw: String? = null) : RoutineCondition()

    /** A leaf this build does not know (a later build's, or another app's): kept, judged UNKNOWN. */
    data class Unknown(override val raw: String) : RoutineCondition()
}

enum class MetricOf(val key: String) {
    LATEST("latest"), TODAY("today");
    companion object { fun of(k: String?): MetricOf = values().firstOrNull { it.key == k } ?: LATEST }
}

/** What a metric leaf asks of the value. Numbers are compared by the goals' own [NumericValueFilter]. */
sealed class MetricTest {
    /** The latest value is yes. */
    object IsTrue : MetricTest()
    /** The latest value is no. */
    object IsFalse : MetricTest()
    /** Something was recorded today. */
    object Recorded : MetricTest()
    /** The number is over / under / exactly / between: the comparison goals and reports use. */
    data class Number(val filter: NumericValueFilter) : MetricTest()
}

enum class Tri { TRUE, FALSE, UNKNOWN }

/**
 * WHAT IS KNOWN OF ONE METRIC when a condition is judged.
 *
 * [state]: NONE = it has never had an entry (or is not in the general
 * record here): everything asked of its latest value is UNKNOWN. CLEARED =
 * its newest row is a period reset: it has no current value, so "is yes",
 * "is no" and every comparison are FALSE (known: nothing stands). VALUE =
 * [bool] / [number] are the newest entry's.
 *
 * [todayTotal] / [todayCount]: the ordinary entries (no reset, no summary)
 * of the firing's local calendar day, summed as a goal's sum does
 * (valueNumeric, else valueInt, else 0).
 */
data class MetricFact(
    val state: State,
    val bool: Boolean? = null,
    val number: Double? = null,
    val todayTotal: Double = 0.0,
    val todayCount: Int = 0,
) {
    enum class State { NONE, CLEARED, VALUE }

    /** One entry as the facts need it. */
    data class Entry(val at: Long, val numeric: Double?, val int: Long?, val bool: Boolean?, val isReset: Boolean, val isSummary: Boolean)

    companion object {
        val NONE = MetricFact(State.NONE)

        /**
         * From a metric's entries (any order): the newest non-summary row is
         * its state now, resets included (ui-core HomeRules.liveEntry: a
         * reset IS the current state); today's are those in [dayStart, dayEnd).
         */
        fun of(
            entries: Iterable<Entry>, dayStart: Long, dayEnd: Long,
            /** The metric's config and stored type name, and the instant judged: with them a value its reset has cleared reads CLEARED. */
            config: String? = null, typeName: String? = null, at: Long? = null,
        ): MetricFact {
            var newest: Entry? = null
            var total = 0.0; var count = 0
            for (e in entries) {
                if (e.isSummary) continue
                if (newest == null || e.at > newest.at) newest = e
                if (!e.isReset && e.at >= dayStart && e.at < dayEnd) { total += e.numeric ?: e.int?.toDouble() ?: 0.0; count++ }
            }
            val n = newest ?: return NONE
            // A RESET CLEARS THE VALUE WHETHER OR NOT ITS ROW IS WRITTEN YET. A rolling reset never writes a row and a
            // fixed one is written when the app next looks, so "is yes" stayed TRUE for days after the tile had gone
            // empty, and a routine ran on it (audit, 2026-12-07). The reset is worked out from the metric's own period.
            val lapsed = at != null && config != null && typeName != null && runCatching {
                val type = com.eumeter.ui.model.PanelInputType.valueOf(typeName)
                val mode = com.eumeter.ui.model.effectiveResetMode(org.json.JSONObject(config), type)
                com.eumeter.ui.data.standsUntil(n.at, com.eumeter.ui.data.periodInfoOf(config, mode)) <= at
            }.getOrDefault(false)
            return if (n.isReset || lapsed) MetricFact(State.CLEARED, todayTotal = total, todayCount = count)
            else MetricFact(State.VALUE, n.bool, n.numeric ?: n.int?.toDouble(), total, count)
        }
    }
}

/**
 * THE FACTS a condition is judged from, gathered by each app at the firing's
 * instant. Anything null is "this device cannot say" and judges UNKNOWN.
 */
class ConditionFacts(
    /** The firing's instant and zone: days, time of day, "today". */
    val at: Long,
    val zone: ZoneId,
    /** The routine being judged ("has run today" with no routine named). */
    val selfUid: String,
    /** Uids of the rooms with a session running; null = not known. */
    val runningRooms: Set<String>? = null,
    /** The metrics the tree names ([Conditions.metricUids]) that are in the general record here; one that is absent judges UNKNOWN. */
    val metrics: Map<String, MetricFact> = emptyMap(),
    /** When a routine last ran on this device (RoutineRuns), or null. */
    val lastRun: (String) -> Long? = { null },
    val clockHidden: Boolean? = null,
    /** When the person's day turns (the record's day-change setting; eu-common FamilyDay): what "today" means. */
    val dayChangeMinute: Int = com.eumeter.common.FamilyDay.DEFAULT_MINUTE,
    /**
     * The routines the RECORD shows ran today, on any device: one of their
     * Record steps' rows is there ([Routines.firedInRecord]). A routine
     * that records nothing can only be known from [lastRun], per device.
     */
    val ranInRecord: Set<String> = emptySet(),
)

object Conditions {
    /**
     * The person's day [at] falls in, as [start, end): "today" for every
     * condition. Their day turns at the record's day-change time (04:00
     * unless they set another), not at midnight: eu-common FamilyDay.
     */
    fun dayOf(at: Long, zone: ZoneId, dayChangeMinute: Int = com.eumeter.common.FamilyDay.DEFAULT_MINUTE): Pair<Long, Long> =
        com.eumeter.common.FamilyDay.boundsAt(at, zone, dayChangeMinute)

    // ── Judging ───────────────────────────────────────────────────────────

    /** Does the routine run? Only on TRUE; no condition at all = always. */
    fun holds(c: RoutineCondition?, facts: ConditionFacts): Boolean = c == null || eval(c, facts) == Tri.TRUE

    /**
     * Left to right, stopping early: "all" at its first FALSE, "any" at its
     * first TRUE. An UNKNOWN does not stop either (a later FALSE still makes
     * "all" FALSE, a later TRUE still makes "any" TRUE); with none, the
     * group is UNKNOWN if anything in it was. An empty group holds nothing
     * back: "all of nothing" is TRUE, "any of nothing" is FALSE.
     */
    fun eval(c: RoutineCondition, f: ConditionFacts): Tri = when (c) {
        is RoutineCondition.All -> {
            var unknown = false
            var out: Tri? = null
            for (x in c.of) when (eval(x, f)) { Tri.FALSE -> { out = Tri.FALSE; break }; Tri.UNKNOWN -> unknown = true; Tri.TRUE -> Unit }
            out ?: if (unknown) Tri.UNKNOWN else Tri.TRUE
        }
        is RoutineCondition.AnyOf -> {
            var unknown = false
            var out: Tri? = null
            for (x in c.of) when (eval(x, f)) { Tri.TRUE -> { out = Tri.TRUE; break }; Tri.UNKNOWN -> unknown = true; Tri.FALSE -> Unit }
            out ?: if (unknown) Tri.UNKNOWN else Tri.FALSE
        }
        is RoutineCondition.Not -> when (eval(c.of, f)) { Tri.TRUE -> Tri.FALSE; Tri.FALSE -> Tri.TRUE; Tri.UNKNOWN -> Tri.UNKNOWN }
        is RoutineCondition.Days -> tri(Instant.ofEpochMilli(f.at).atZone(f.zone).dayOfWeek in c.days)
        is RoutineCondition.Between -> {
            val from = Routines.parseHhmm(c.from)?.let { it.first * 60 + it.second }
            val to = Routines.parseHhmm(c.to)?.let { it.first * 60 + it.second }
            if (from == null || to == null) Tri.UNKNOWN
            else {
                val z = Instant.ofEpochMilli(f.at).atZone(f.zone)
                val m = z.hour * 60 + z.minute
                // the same two times = the whole day
                tri(if (from == to) true else if (from < to) m in from until to else m >= from || m < to)
            }
        }
        is RoutineCondition.Session -> f.runningRooms?.let { tri(if (c.roomUid == null) it.isNotEmpty() else c.roomUid in it) } ?: Tri.UNKNOWN
        // a metric that is not in the general record here (deleted, archived, a room's) cannot be judged at all
        is RoutineCondition.Metric -> f.metrics[c.metricUid]?.let { metric(c, it) } ?: Tri.UNKNOWN
        is RoutineCondition.Ran -> {
            val uid = c.routineUid ?: f.selfUid
            val last = f.lastRun(uid)
            val (start, end) = dayOf(f.at, f.zone, f.dayChangeMinute)
            // here, by this device's own list; or anywhere, by what it recorded today
            tri((last != null && last >= start && last < end) || uid in f.ranInRecord)
        }
        is RoutineCondition.ClockHidden -> f.clockHidden?.let(::tri) ?: Tri.UNKNOWN
        is RoutineCondition.Unknown -> Tri.UNKNOWN
    }

    private fun tri(b: Boolean) = if (b) Tri.TRUE else Tri.FALSE

    private fun metric(c: RoutineCondition.Metric, m: MetricFact): Tri = when (val t = c.test) {
        // "recorded today" is always known: nothing recorded is a plain no
        MetricTest.Recorded -> tri(m.todayCount > 0)
        MetricTest.IsTrue, MetricTest.IsFalse -> when (m.state) {
            MetricFact.State.NONE -> Tri.UNKNOWN
            MetricFact.State.CLEARED -> Tri.FALSE
            MetricFact.State.VALUE -> m.bool?.let { tri(it == (t == MetricTest.IsTrue)) } ?: Tri.UNKNOWN
        }
        is MetricTest.Number -> when (c.of) {
            // today's total is known even with nothing recorded today: it is 0 (a goal's sum)
            MetricOf.TODAY -> if (m.state == MetricFact.State.NONE) Tri.UNKNOWN else tri(t.filter.matches(m.todayTotal))
            MetricOf.LATEST -> when (m.state) {
                MetricFact.State.NONE -> Tri.UNKNOWN
                MetricFact.State.CLEARED -> Tri.FALSE
                MetricFact.State.VALUE -> m.number?.let { tri(t.filter.matches(it)) } ?: Tri.UNKNOWN
            }
        }
    }

    /** Does anything in the tree ask whether a session is running? (The engines look only then.) */
    fun asksSessions(c: RoutineCondition?): Boolean = when (c) {
        null -> false
        is RoutineCondition.All -> c.of.any { asksSessions(it) }
        is RoutineCondition.AnyOf -> c.of.any { asksSessions(it) }
        is RoutineCondition.Not -> asksSessions(c.of)
        is RoutineCondition.Session -> true
        else -> false
    }

    /** Every metric the tree names: what the engine must look up. */
    fun metricUids(c: RoutineCondition?): Set<String> = when (c) {
        null -> emptySet()
        is RoutineCondition.All -> c.of.flatMap { metricUids(it) }.toSet()
        is RoutineCondition.AnyOf -> c.of.flatMap { metricUids(it) }.toSet()
        is RoutineCondition.Not -> metricUids(c.of)
        is RoutineCondition.Metric -> setOf(c.metricUid)
        else -> emptySet()
    }

    /** The routines the tree asks "ran today" of (null = the routine itself). */
    fun ranUids(c: RoutineCondition?): Set<String?> = when (c) {
        null -> emptySet()
        is RoutineCondition.All -> c.of.flatMap { ranUids(it) }.toSet()
        is RoutineCondition.AnyOf -> c.of.flatMap { ranUids(it) }.toSet()
        is RoutineCondition.Not -> ranUids(c.of)
        is RoutineCondition.Ran -> setOf(c.routineUid)
        else -> emptySet()
    }

    // ── Shape (the editor builds two levels; deeper ones are kept and read out) ──

    fun isGroup(c: RoutineCondition): Boolean = c is RoutineCondition.All || c is RoutineCondition.AnyOf
    fun childrenOf(c: RoutineCondition): List<RoutineCondition> = when (c) {
        is RoutineCondition.All -> c.of
        is RoutineCondition.AnyOf -> c.of
        else -> emptyList()
    }

    /** A plain line: one leaf, or "not" one leaf. */
    fun isLine(c: RoutineCondition): Boolean = when (c) {
        is RoutineCondition.Not -> !isGroup(c.of) && c.of !is RoutineCondition.Not
        else -> !isGroup(c)
    }

    /** A group the editor can open: only plain lines inside. */
    fun isFlatGroup(c: RoutineCondition): Boolean = isGroup(c) && childrenOf(c).all(::isLine)

    /**
     * The tree as the editor holds it: always a group on top. A condition
     * that came as a single line is "all of" that one line.
     */
    fun asGroup(c: RoutineCondition?): RoutineCondition = when {
        c == null -> RoutineCondition.All(emptyList())
        isGroup(c) -> c
        else -> RoutineCondition.All(listOf(c))
    }

    /** What the editor hands back: nothing left in it = no condition at all. */
    fun tidy(c: RoutineCondition?): RoutineCondition? = when {
        c == null -> null
        isGroup(c) && childrenOf(c).isEmpty() -> null
        isGroup(c) -> withChildren(c, childrenOf(c).mapNotNull { if (isGroup(it)) tidy(it) else it }).takeIf { childrenOf(it).isNotEmpty() }
        else -> c
    }

    fun withChildren(c: RoutineCondition, of: List<RoutineCondition>): RoutineCondition = when (c) {
        is RoutineCondition.All -> c.copy(of = of)
        is RoutineCondition.AnyOf -> c.copy(of = of)
        else -> c
    }

    /** The same lines under the other word: all ⇄ any (unknown fields of the group are not carried across). */
    fun asAll(c: RoutineCondition, all: Boolean): RoutineCondition =
        if (all) (c as? RoutineCondition.All ?: RoutineCondition.All(childrenOf(c)))
        else (c as? RoutineCondition.AnyOf ?: RoutineCondition.AnyOf(childrenOf(c)))

    // ── JSON ──────────────────────────────────────────────────────────────

    private fun obj(raw: String?): JSONObject = raw?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()

    /** A node from what a routine's "onlyIf" (or a group's list) holds; null when there is nothing. */
    fun fromJson(v: Any?): RoutineCondition? {
        val o = v as? JSONObject ?: return null
        val raw = o.toString()
        fun list(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).mapNotNull { fromJson(a.opt(it)) } }
        // exactly one of all / any / not makes a group; anything else that claims to be one is kept, unjudged
        val groupKeys = listOf("all", "any", "not").count { o.has(it) }
        if (groupKeys > 1) return RoutineCondition.Unknown(raw)
        if (o.has("all")) return list("all")?.let { RoutineCondition.All(it, raw) } ?: RoutineCondition.Unknown(raw)
        if (o.has("any")) return list("any")?.let { RoutineCondition.AnyOf(it, raw) } ?: RoutineCondition.Unknown(raw)
        if (o.has("not")) return fromJson(o.opt("not"))?.let { RoutineCondition.Not(it, raw) } ?: RoutineCondition.Unknown(raw)
        return when (o.optString("kind")) {
            "days" -> {
                val days = o.optJSONArray("days")?.let { a ->
                    (0 until a.length()).mapNotNull { i -> a.optInt(i, 0).takeIf { it in 1..7 }?.let { DayOfWeek.of(it) } }.toSet()
                }
                if (days == null) RoutineCondition.Unknown(raw) else RoutineCondition.Days(days, raw)
            }
            "between" -> {
                val from = o.optString("from"); val to = o.optString("to")
                if (Routines.parseHhmm(from) == null || Routines.parseHhmm(to) == null) RoutineCondition.Unknown(raw)
                else RoutineCondition.Between(from.trim(), to.trim(), raw)
            }
            "session" -> RoutineCondition.Session((o.opt("room") as? String)?.takeIf { it.isNotBlank() && it != ANY_ROOM }, raw)
            "metric" -> {
                val uid = (o.opt("metric") as? String)?.takeIf { it.isNotBlank() }
                val test = testFrom(o.opt("is"))
                if (uid == null || test == null) RoutineCondition.Unknown(raw)
                else RoutineCondition.Metric(uid, MetricOf.of(o.optString("of")), test, raw)
            }
            "ran" -> RoutineCondition.Ran((o.opt("routine") as? String)?.takeIf { it.isNotBlank() }, raw)
            "clockHidden" -> RoutineCondition.ClockHidden(raw)
            else -> RoutineCondition.Unknown(raw)
        }
    }

    private const val ANY_ROOM = "any"

    private fun testFrom(v: Any?): MetricTest? = when (v) {
        "true" -> MetricTest.IsTrue
        "false" -> MetricTest.IsFalse
        "recorded" -> MetricTest.Recorded
        is JSONObject -> runCatching { NumericValueFilter.fromJson(v) }.getOrNull()?.let { MetricTest.Number(it) }
        else -> null
    }

    fun toJson(c: RoutineCondition): JSONObject = when (c) {
        is RoutineCondition.All -> obj(c.raw).apply { remove("any"); remove("not"); put("all", JSONArray().also { a -> c.of.forEach { a.put(toJson(it)) } }) }
        is RoutineCondition.AnyOf -> obj(c.raw).apply { remove("all"); remove("not"); put("any", JSONArray().also { a -> c.of.forEach { a.put(toJson(it)) } }) }
        is RoutineCondition.Not -> obj(c.raw).apply { remove("all"); remove("any"); put("not", toJson(c.of)) }
        is RoutineCondition.Days -> obj(c.raw).apply {
            put("kind", "days")
            put("days", JSONArray().also { a -> c.days.sortedBy { it.value }.forEach { a.put(it.value) } })
        }
        is RoutineCondition.Between -> obj(c.raw).apply { put("kind", "between"); put("from", c.from); put("to", c.to) }
        is RoutineCondition.Session -> obj(c.raw).apply { put("kind", "session"); put("room", c.roomUid ?: ANY_ROOM) }
        is RoutineCondition.Metric -> obj(c.raw).apply {
            put("kind", "metric")
            put("metric", c.metricUid)
            put("of", c.of.key)
            when (val t = c.test) {
                MetricTest.IsTrue -> put("is", "true")
                MetricTest.IsFalse -> put("is", "false")
                MetricTest.Recorded -> put("is", "recorded")
                is MetricTest.Number -> put("is", t.filter.toJson())
            }
        }
        is RoutineCondition.Ran -> obj(c.raw).apply {
            put("kind", "ran")
            if (c.routineUid != null) put("routine", c.routineUid) else remove("routine")
        }
        is RoutineCondition.ClockHidden -> obj(c.raw).apply { put("kind", "clockHidden") }
        is RoutineCondition.Unknown -> obj(c.raw)
    }

    // ── Words ─────────────────────────────────────────────────────────────

    /** The names a sentence needs; each null = "not on this device". */
    class Names(
        val metric: (String) -> String? = { null },
        val room: (String) -> String? = { null },
        val routine: (String) -> String? = { null },
    )

    private fun num(d: Double): String = RoutineValues.fmt(d)

    /** One leaf as words: "on weekdays", "Mood is over 4", "a session is running in Work". */
    fun line(c: RoutineCondition, names: Names): String = when (c) {
        is RoutineCondition.Not -> notLine(c.of, names)
        is RoutineCondition.Days -> if (c.days.isEmpty()) "on no day" else if (c.days.size == 7) "on any day" else "on " + Routines.daysLabel(c.days)
        is RoutineCondition.Between -> "between ${c.from} and ${c.to}"
        is RoutineCondition.Session -> "a session is running" + (c.roomUid?.let { " in " + (names.room(it) ?: "a room that isn't here") } ?: "")
        is RoutineCondition.Metric -> {
            val m = names.metric(c.metricUid) ?: "a metric that isn't here"
            when (val t = c.test) {
                MetricTest.IsTrue -> "$m is yes"
                MetricTest.IsFalse -> "$m is no"
                MetricTest.Recorded -> "$m was recorded today"
                is MetricTest.Number -> (if (c.of == MetricOf.TODAY) "$m today is " else "$m is ") + when (val x = t.filter) {
                    is NumericValueFilter.Over -> "over " + num(x.value)
                    is NumericValueFilter.Under -> "under " + num(x.value)
                    is NumericValueFilter.Equals -> "exactly " + num(x.value)
                    is NumericValueFilter.Between -> "from " + num(x.lo) + " to " + num(x.hi)
                }
            }
        }
        is RoutineCondition.Ran -> (c.routineUid?.let { names.routine(it) ?: "a routine that isn't here" } ?: "this routine") + " has run today"
        is RoutineCondition.ClockHidden -> "the clock is hidden"
        is RoutineCondition.Unknown -> "something this version can't judge"
        is RoutineCondition.All, is RoutineCondition.AnyOf -> sentence(c, names)
    }

    /** "not" in plain words where there are some; "not: …" otherwise. */
    private fun notLine(c: RoutineCondition, names: Names): String = when (c) {
        is RoutineCondition.Days -> "not " + line(c, names)
        is RoutineCondition.Between -> "not " + line(c, names)
        is RoutineCondition.Session -> "no session is running" + (c.roomUid?.let { " in " + (names.room(it) ?: "a room that isn't here") } ?: "")
        is RoutineCondition.Metric -> {
            val m = names.metric(c.metricUid) ?: "a metric that isn't here"
            when (c.test) {
                MetricTest.IsTrue -> "$m isn't yes"
                MetricTest.IsFalse -> "$m isn't no"
                MetricTest.Recorded -> "$m wasn't recorded today"
                is MetricTest.Number -> "not: " + line(c, names)
            }
        }
        is RoutineCondition.Ran -> (c.routineUid?.let { names.routine(it) ?: "a routine that isn't here" } ?: "this routine") + " hasn't run today"
        is RoutineCondition.ClockHidden -> "the clock is showing"
        else -> "not: " + line(c, names)
    }

    /**
     * The whole condition as one sentence, without the leading "Only if":
     * "all of: on weekdays; Mood is over 4; any of (a session is running,
     * the clock is hidden)". One line alone is just that line.
     */
    fun sentence(c: RoutineCondition, names: Names): String = when (c) {
        is RoutineCondition.All, is RoutineCondition.AnyOf -> {
            val of = childrenOf(c)
            val word = if (c is RoutineCondition.All) "all of" else "any of"
            when (of.size) {
                0 -> if (c is RoutineCondition.All) "always" else "never"
                1 -> inner(of[0], names)
                else -> "$word: " + of.joinToString("; ") { inner(it, names) }
            }
        }
        else -> line(c, names)
    }

    private fun inner(c: RoutineCondition, names: Names): String = when {
        isGroup(c) && childrenOf(c).size > 1 ->
            (if (c is RoutineCondition.All) "all of (" else "any of (") + childrenOf(c).joinToString(", ") { inner(it, names) } + ")"
        isGroup(c) -> sentence(c, names)
        else -> line(c, names)
    }
}
