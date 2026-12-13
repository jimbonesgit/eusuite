package com.eumeter.ui.goal

import com.eumeter.ui.model.GoalExpr
import com.eumeter.ui.model.GoalPeriod
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.SubPeriodUnit

/*
 * THE CONDITIONS A GOAL IS BUILT FROM: every atom the evaluator computes
 * (GoalExprEvaluator), named, described in one line, and shelved in groups.
 *
 * Nothing is withheld by the metric's type (Jim, 2026-12-04: "freedom to
 * compose all the ingredients in any way that they might like"): a number
 * condition may sit in a yes/no metric's goal and the engine evaluates it
 * as it stands. The type only decides which group is offered FIRST. The
 * one real limit is the engine's: "that metric's own goal" and a check on
 * another metric are computed for a compound tile only, so the shelf has
 * them only there.
 */

/** One metric as the builder needs to know it. */
data class GoalMetricInfo(
    val id: Long,
    val name: String,
    val type: PanelInputType,
    /** A multiple-choice metric's options, in its own order. */
    val options: List<String> = emptyList(),
    val unit: String? = null,
)

/**
 * What the goal belongs to. [owner] is the metric whose `goalExpr` this
 * is; null means a compound tile's `panelGoalExpr`, whose leaves look at
 * its [members] (in the tile's own order, never A to Z).
 */
data class GoalOwner(
    val title: String,
    val owner: GoalMetricInfo? = null,
    val members: List<GoalMetricInfo> = emptyList(),
    /** The owner's reset in words ("since 04:00"), for the "This period" choice; null when it never resets. */
    val resetWords: String? = null,
) {
    val compound: Boolean get() = owner == null

    fun member(id: Long): GoalMetricInfo? = members.firstOrNull { it.id == id }

    /**
     * Values are stored in the engine's unit and shown in the person's:
     * a duration is stored in seconds and read in minutes, as the metric's
     * own goal fields do.
     */
    fun scaleOf(m: GoalMetricInfo?): Double = if (m?.type == PanelInputType.DURATION) 60.0 else 1.0
    fun unitOf(m: GoalMetricInfo?): String? = if (m?.type == PanelInputType.DURATION) "min" else m?.unit?.takeIf { it.isNotBlank() }
}

/** The shelf's groups, in the order they stand when the type gives no reason for another. */
enum class GoalShelfGroup(val title: String) {
    MEMBERS("This tile's metrics"),
    BOOL("Yes / No"),
    NUMBER("Number"),
    TEXT("Text and choices"),
}

/** Every kind of leaf, with its words. [group] is its shelf; a compound's two leaves are [GoalShelfGroup.MEMBERS]. */
enum class GoalAtomKind(val group: GoalShelfGroup, val label: String, val about: String) {
    BOOL_LATEST(GoalShelfGroup.BOOL, "Latest is Yes or No", "The newest entry in the period is the answer you choose"),
    BOOL_COUNT(GoalShelfGroup.BOOL, "Yes or No, a number of times", "Logged as Yes (or No) at least so many times"),
    BOOL_FREQUENCY(GoalShelfGroup.BOOL, "Yes or No on enough days", "Counts the days, weeks or months that ended on your answer"),
    NUM_LATEST(GoalShelfGroup.NUMBER, "Latest value", "The newest value is at least, or at most, a number"),
    NUM_SUM(GoalShelfGroup.NUMBER, "Total", "Everything logged in the period adds up to a number"),
    NUM_COUNT(GoalShelfGroup.NUMBER, "Number of entries", "Logged at least so many times; can count only some values"),
    NUM_AVERAGE(GoalShelfGroup.NUMBER, "Average", "The average of the period is at least, or at most, a number"),
    NUM_FREQUENCY(GoalShelfGroup.NUMBER, "A number goal on enough days", "A condition of its own, met on so many days, weeks or months"),
    STR_COUNT(GoalShelfGroup.TEXT, "Number of entries", "Logged at least so many times; can count only some answers"),
    STR_LATEST(GoalShelfGroup.TEXT, "Latest answer", "The newest entry is one of the answers you choose"),
    STR_FREQUENCY(GoalShelfGroup.TEXT, "An answer goal on enough days", "A condition of its own, met on so many days, weeks or months"),
    MEMBER_GOAL(GoalShelfGroup.MEMBERS, "A metric's own goal", "Met when that metric's goal is met"),
    MEMBER_CHECK(GoalShelfGroup.MEMBERS, "A check on one metric", "Any condition, looked for in one metric's entries");

    companion object {
        fun of(e: GoalExpr): GoalAtomKind? = when (e) {
            is GoalExpr.BoolInPeriod -> BOOL_LATEST
            is GoalExpr.BoolCount -> BOOL_COUNT
            is GoalExpr.BoolSubPeriodFrequency -> BOOL_FREQUENCY
            is GoalExpr.NumLatest -> NUM_LATEST
            is GoalExpr.NumSum -> NUM_SUM
            is GoalExpr.NumCount -> NUM_COUNT
            is GoalExpr.NumAverage -> NUM_AVERAGE
            is GoalExpr.NumSubPeriodFrequency -> NUM_FREQUENCY
            is GoalExpr.StrCount -> STR_COUNT
            is GoalExpr.StrLatestIs -> STR_LATEST
            is GoalExpr.StrSubPeriodFrequency -> STR_FREQUENCY
            is GoalExpr.ConstituentSat -> MEMBER_GOAL
            is GoalExpr.RawCheck -> MEMBER_CHECK
            is GoalExpr.And, is GoalExpr.Or -> null
        }
    }
}

object GoalAtoms {

    /** The shelf group a metric of [type] reaches for first. */
    fun homeGroup(type: PanelInputType?): GoalShelfGroup = when (type) {
        PanelInputType.BOOLEAN -> GoalShelfGroup.BOOL
        PanelInputType.NUMERIC, PanelInputType.INTEGER, PanelInputType.DURATION -> GoalShelfGroup.NUMBER
        null -> GoalShelfGroup.MEMBERS
        else -> GoalShelfGroup.TEXT
    }

    /**
     * The shelf for [owner], in order: the owner's own group first, then
     * the others as they stand. The compound's leaves only where the
     * engine computes them.
     */
    fun shelf(owner: GoalOwner): List<Pair<GoalShelfGroup, List<GoalAtomKind>>> {
        val first = homeGroup(owner.owner?.type)
        val groups = listOf(first) + GoalShelfGroup.entries.filter { it != first }
        return groups
            .filter { it != GoalShelfGroup.MEMBERS || owner.compound }
            .map { g -> g to GoalAtomKind.entries.filter { it.group == g } }
    }

    /**
     * The period a new condition starts with. A metric's goal looks at its
     * own current period. A compound tile has no period of its own in the
     * engine (its "reset" is the whole record), so a check made there
     * starts on the record's day (its day-change time, which is what most
     * tiles reset by; "04:00" was written here whatever the record said,
     * until 2026-12-07).
     */
    fun startPeriod(owner: GoalOwner, inSubPeriod: Boolean): GoalPeriod = when {
        inSubPeriod -> GoalPeriod.SubPeriod
        owner.compound -> GoalPeriod.Fixed(com.eumeter.ui.time.DayStart.anchor)
        else -> GoalPeriod.Reset
    }

    private val WEEK = GoalPeriod.Rolling(168.0)

    /**
     * A new condition of [kind], valid at once (Part 10: "sensible defaults
     * so a new atom is valid at once"). [about] is the metric it will look
     * at: the owner, or a compound's member.
     */
    fun make(kind: GoalAtomKind, owner: GoalOwner, about: GoalMetricInfo? = owner.owner, inSubPeriod: Boolean = false): GoalExpr {
        val p = startPeriod(owner, inSubPeriod)
        val scale = owner.scaleOf(about)
        return when (kind) {
            GoalAtomKind.BOOL_LATEST -> GoalExpr.BoolInPeriod(true, p)
            GoalAtomKind.BOOL_COUNT -> GoalExpr.BoolCount(true, 1, p)
            GoalAtomKind.BOOL_FREQUENCY -> GoalExpr.BoolSubPeriodFrequency(true, 5, SubPeriodUnit.Day, period = WEEK)
            GoalAtomKind.NUM_LATEST -> GoalExpr.NumLatest(1.0 * scale, "over", p)
            GoalAtomKind.NUM_SUM -> GoalExpr.NumSum(1.0 * scale, p)
            GoalAtomKind.NUM_COUNT -> GoalExpr.NumCount(1, p)
            GoalAtomKind.NUM_AVERAGE -> GoalExpr.NumAverage(1.0 * scale, "over", p)
            GoalAtomKind.NUM_FREQUENCY -> GoalExpr.NumSubPeriodFrequency(
                count = 3, subPeriod = SubPeriodUnit.Day, period = WEEK,
                subGoal = GoalExpr.NumCount(1, GoalPeriod.SubPeriod),
            )
            GoalAtomKind.STR_COUNT -> GoalExpr.StrCount(1, p)
            // A choice metric starts on its first option, so the condition means something at once.
            GoalAtomKind.STR_LATEST -> GoalExpr.StrLatestIs(about?.options.orEmpty().take(1), p)
            GoalAtomKind.STR_FREQUENCY -> GoalExpr.StrSubPeriodFrequency(
                count = 3, subPeriod = SubPeriodUnit.Day, period = WEEK,
                subGoal = GoalExpr.StrCount(1, GoalPeriod.SubPeriod),
            )
            GoalAtomKind.MEMBER_GOAL -> GoalExpr.ConstituentSat((about ?: owner.members.firstOrNull())?.id ?: 0L)
            GoalAtomKind.MEMBER_CHECK -> {
                val m = about ?: owner.members.firstOrNull()
                GoalExpr.RawCheck(m?.id ?: 0L, simplest(owner, m, inSubPeriod))
            }
        }
    }

    /** The plainest condition that says something about [m]: what a check on it, or a day of it, starts as. */
    fun simplest(owner: GoalOwner, m: GoalMetricInfo?, inSubPeriod: Boolean = false): GoalExpr = when (homeGroup(m?.type ?: PanelInputType.NUMERIC)) {
        GoalShelfGroup.BOOL -> make(GoalAtomKind.BOOL_LATEST, owner, m, inSubPeriod)
        GoalShelfGroup.TEXT -> make(GoalAtomKind.STR_COUNT, owner, m, inSubPeriod)
        else -> make(GoalAtomKind.NUM_COUNT, owner, m, inSubPeriod)
    }

    /** The goal a builder opened on nothing starts with: one condition, the owner's plainest. */
    fun starter(owner: GoalOwner): GoalExpr =
        if (owner.compound) {
            val goals = owner.members.map { GoalExpr.ConstituentSat(it.id) }
            if (goals.size == 1) goals[0] else if (goals.isEmpty()) make(GoalAtomKind.MEMBER_GOAL, owner) else GoalExpr.And(goals)
        } else simplest(owner, owner.owner)

    /**
     * The same condition as another [kind], keeping what the two share (the
     * period, the count, the answer), so changing one's mind does not start
     * over.
     */
    fun convert(from: GoalExpr, kind: GoalAtomKind, owner: GoalOwner, about: GoalMetricInfo?, inSubPeriod: Boolean): GoalExpr {
        if (GoalAtomKind.of(from) == kind) return from
        val fresh = make(kind, owner, about, inSubPeriod)
        // A leaf with no period of its own (a metric's goal) has none to hand on.
        val period = if (from is GoalExpr.ConstituentSat || from is GoalExpr.RawCheck) periodOf(fresh) else periodOf(from)
        val count = countOf(from)
        val target = (from as? GoalExpr.BoolInPeriod)?.target ?: (from as? GoalExpr.BoolCount)?.target
            ?: (from as? GoalExpr.BoolSubPeriodFrequency)?.target
        fun <T> T?.or(d: T): T = this ?: d
        return when (fresh) {
            is GoalExpr.BoolInPeriod -> fresh.copy(target = target.or(fresh.target), period = period)
            is GoalExpr.BoolCount -> fresh.copy(target = target.or(fresh.target), count = count.or(fresh.count), period = period)
            is GoalExpr.BoolSubPeriodFrequency -> fresh.copy(target = target.or(fresh.target), count = count.or(fresh.count))
            is GoalExpr.NumLatest -> fresh.copy(period = period)
            is GoalExpr.NumSum -> fresh.copy(period = period)
            is GoalExpr.NumCount -> fresh.copy(count = count.or(fresh.count), period = period)
            is GoalExpr.NumAverage -> fresh.copy(period = period)
            is GoalExpr.NumSubPeriodFrequency -> fresh.copy(count = count.or(fresh.count))
            is GoalExpr.StrCount -> fresh.copy(count = count.or(fresh.count), period = period)
            is GoalExpr.StrLatestIs -> fresh.copy(period = period)
            is GoalExpr.StrSubPeriodFrequency -> fresh.copy(count = count.or(fresh.count))
            else -> fresh
        }
    }

    fun periodOf(e: GoalExpr): GoalPeriod? = when (e) {
        is GoalExpr.BoolInPeriod -> e.period
        is GoalExpr.BoolCount -> e.period
        is GoalExpr.BoolSubPeriodFrequency -> e.period
        is GoalExpr.NumLatest -> e.period
        is GoalExpr.NumSum -> e.period
        is GoalExpr.NumCount -> e.period
        is GoalExpr.NumAverage -> e.period
        is GoalExpr.NumSubPeriodFrequency -> e.period
        is GoalExpr.StrCount -> e.period
        is GoalExpr.StrLatestIs -> e.period
        is GoalExpr.StrSubPeriodFrequency -> e.period
        else -> null
    }

    fun withPeriod(e: GoalExpr, p: GoalPeriod?): GoalExpr = when (e) {
        is GoalExpr.BoolInPeriod -> e.copy(period = p)
        is GoalExpr.BoolCount -> e.copy(period = p)
        is GoalExpr.BoolSubPeriodFrequency -> e.copy(period = p)
        is GoalExpr.NumLatest -> e.copy(period = p)
        is GoalExpr.NumSum -> e.copy(period = p)
        is GoalExpr.NumCount -> e.copy(period = p)
        is GoalExpr.NumAverage -> e.copy(period = p)
        is GoalExpr.NumSubPeriodFrequency -> e.copy(period = p)
        is GoalExpr.StrCount -> e.copy(period = p)
        is GoalExpr.StrLatestIs -> e.copy(period = p)
        is GoalExpr.StrSubPeriodFrequency -> e.copy(period = p)
        else -> e
    }

    private fun countOf(e: GoalExpr): Int? = when (e) {
        is GoalExpr.BoolCount -> e.count
        is GoalExpr.BoolSubPeriodFrequency -> e.count
        is GoalExpr.NumCount -> e.count
        is GoalExpr.NumSubPeriodFrequency -> e.count
        is GoalExpr.StrCount -> e.count
        is GoalExpr.StrSubPeriodFrequency -> e.count
        else -> null
    }

    /**
     * What the person should still look at, per node; nothing here stops a
     * save (the engine evaluates all of it, as "not met").
     */
    fun note(e: GoalExpr, owner: GoalOwner): String? = when (e) {
        is GoalExpr.StrLatestIs -> if (e.values.isEmpty()) "Choose at least one answer" else null
        is GoalExpr.ConstituentSat ->
            if (!owner.compound) "Another metric's goal is only followed in a compound tile's goal"
            else if (owner.member(e.metricId) == null) "This metric is no longer in the tile" else null
        is GoalExpr.RawCheck ->
            if (!owner.compound) "A check on another metric is only followed in a compound tile's goal"
            else if (owner.member(e.metricId) == null) "This metric is no longer in the tile" else null
        else -> null
    }
}

// ── Periods, as the pickers hold them ───────────────────────────────────────

/** The units a rolling period is given in. */
enum class GoalSpanUnit(val hours: Double, val one: String, val many: String) {
    HOURS(1.0, "hour", "hours"), DAYS(24.0, "day", "days"), WEEKS(168.0, "week", "weeks"),
}

/** Hours as the largest unit that holds them exactly ("168" is 1 week, "36" stays 36 hours). */
fun spanOf(hours: Double): Pair<Double, GoalSpanUnit> = when {
    hours >= 168.0 && hours % 168.0 == 0.0 -> hours / 168.0 to GoalSpanUnit.WEEKS
    hours >= 24.0 && hours % 24.0 == 0.0 -> hours / 24.0 to GoalSpanUnit.DAYS
    else -> hours to GoalSpanUnit.HOURS
}

/**
 * A fixed period's anchor taken apart, in the grammar the reset period has
 * always used (time/PeriodUtils.periodAnchorMs): "04:00" every day,
 * "MON,THU 04:00" on weekdays, "1,15 04:00" on days of the month.
 */
data class GoalAnchor(
    val every: Every = Every.DAY,
    val weekdays: List<String> = listOf("MON"),
    val monthDays: List<Int> = listOf(1),
    val time: String = "04:00",
) {
    enum class Every(val label: String) { DAY("Every day"), WEEK("Every week"), MONTH("Every month") }

    fun text(): String = when (every) {
        Every.DAY -> time
        Every.WEEK -> WEEKDAYS.filter { it in weekdays }.ifEmpty { listOf("MON") }.joinToString(",") + " " + time
        Every.MONTH -> monthDays.distinct().sorted().ifEmpty { listOf(1) }.joinToString(",") + " " + time
    }

    companion object {
        val WEEKDAYS = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")

        /** Null when [anchor] is not in the grammar: it is then shown as written and left alone. */
        fun parse(anchor: String): GoalAnchor? {
            val parts = anchor.trim().split(" ").filter { it.isNotBlank() }
            val time = parts.lastOrNull()?.takeIf { validTime(it) } ?: return null
            if (parts.size == 1) return GoalAnchor(Every.DAY, time = time)
            if (parts.size != 2) return null
            val heads = parts[0].split(",").map { it.trim().uppercase() }
            return when {
                heads.all { it in WEEKDAYS } -> GoalAnchor(Every.WEEK, weekdays = heads, time = time)
                heads.all { h -> h.toIntOrNull()?.let { it in 1..31 } == true } -> GoalAnchor(Every.MONTH, monthDays = heads.map { it.toInt() }, time = time)
                else -> null
            }
        }

        fun validTime(t: String): Boolean {
            val p = t.split(":")
            if (p.size != 2) return false
            val h = p[0].toIntOrNull() ?: return false
            val m = p[1].toIntOrNull() ?: return false
            return h in 0..23 && m in 0..59 && p[1].length == 2
        }
    }
}
