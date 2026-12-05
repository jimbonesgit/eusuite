package com.eumeter.ui.goal

import com.eumeter.ui.model.ExcludeFilter
import com.eumeter.ui.model.GoalExpr
import com.eumeter.ui.model.GoalPeriod
import com.eumeter.ui.model.NumericValueFilter
import com.eumeter.ui.model.StringValueFilter
import com.eumeter.ui.model.SubPeriodUnit

/*
 * A GOAL IN PLAIN WORDS (docs/GOAL_LOGIC_SPEC.md Part 10): the line under
 * the builder's title, the summary in a metric's settings, a row of Manage
 * goals. One sentence while the tree is at most three levels deep; past
 * that an outline, one condition a line, indented as the tree is. Pure:
 * the same tree always reads the same.
 */

/** One line of an outline: how far in, and the words. */
data class GoalLine(val indent: Int, val text: String)

/** A goal's words. [outline] is given only when one sentence would no longer be readable. */
data class GoalWords(
    /** Always there: the whole goal as one sentence (long, for a deep tree). */
    val sentence: String,
    val outline: List<GoalLine>? = null,
    /** Past five levels: said once, quietly; never a refusal. */
    val advice: String? = null,
)

object GoalEnglish {

    /** A sentence is kept up to this depth (root, one group, one nested condition). */
    const val SENTENCE_DEPTH = 3

    /** Past this the builder suggests splitting the goal. */
    const val DEEP = 5

    fun words(expr: GoalExpr?, owner: GoalOwner): GoalWords {
        if (expr == null) return GoalWords("No goal yet.")
        val depth = GoalTree.depth(expr)
        return GoalWords(
            sentence = sentence(expr, owner),
            outline = if (depth > SENTENCE_DEPTH) outline(expr, owner) else null,
            advice = if (depth > DEEP) "This goal is $depth levels deep. Two simpler goals may be easier to follow." else null,
        )
    }

    /** The whole goal as one sentence, capitalised, with its full stop. */
    fun sentence(expr: GoalExpr, owner: GoalOwner): String =
        phrase(expr, owner, owner.owner, inSub = null, top = true).replaceFirstChar { it.uppercase() } + "."

    /** One node's own words, without what is inside it: a card's or a drag's label. */
    fun label(expr: GoalExpr, owner: GoalOwner, about: GoalMetricInfo? = owner.owner, inSub: SubPeriodUnit? = null): String = when (expr) {
        is GoalExpr.And -> "All of ${expr.children.size}"
        is GoalExpr.Or -> "Any of ${expr.children.size}"
        else -> phrase(expr, owner, about, inSub, top = true).replaceFirstChar { it.uppercase() }
    }

    fun outline(expr: GoalExpr, owner: GoalOwner): List<GoalLine> {
        val out = ArrayList<GoalLine>()
        fun go(e: GoalExpr, indent: Int, about: GoalMetricInfo?, inSub: SubPeriodUnit?) {
            when (e) {
                is GoalExpr.And -> { out += GoalLine(indent, "All of:"); e.children.forEach { go(it, indent + 1, about, inSub) } }
                is GoalExpr.Or -> { out += GoalLine(indent, "Any of:"); e.children.forEach { go(it, indent + 1, about, inSub) } }
                is GoalExpr.NumSubPeriodFrequency -> {
                    out += GoalLine(indent, frequencyHead(e.count, e.subPeriod, e.period, e.excludeFilter, owner, inSub).cap() + ":")
                    go(e.subGoal, indent + 1, about, e.subPeriod)
                }
                is GoalExpr.StrSubPeriodFrequency -> {
                    out += GoalLine(indent, frequencyHead(e.count, e.subPeriod, e.period, e.excludeFilter, owner, inSub).cap() + ":")
                    go(e.subGoal, indent + 1, about, e.subPeriod)
                }
                is GoalExpr.RawCheck -> {
                    val m = owner.member(e.metricId)
                    if (e.check.kids().isEmpty()) out += GoalLine(indent, phrase(e, owner, about, inSub, top = true).cap())
                    else { out += GoalLine(indent, nameOf(e.metricId, owner) + ":"); go(e.check, indent + 1, m, inSub) }
                }
                else -> out += GoalLine(indent, phrase(e, owner, about, inSub, top = true).cap())
            }
        }
        go(expr, 0, owner.owner, null)
        return out
    }

    private fun String.cap() = replaceFirstChar { it.uppercase() }

    /**
     * [e] as a lower-case clause. [about] is the metric its values belong
     * to (for the unit); [inSub] the slice it is judged within, when it is
     * a frequency's inner condition; [top] false puts a group in brackets
     * so "a and (b or c)" cannot be misread.
     */
    private fun phrase(e: GoalExpr, owner: GoalOwner, about: GoalMetricInfo?, inSub: SubPeriodUnit?, top: Boolean): String = when (e) {
        is GoalExpr.And -> joined(e.children, " and ", owner, about, inSub, top)
        is GoalExpr.Or -> joined(e.children, " or ", owner, about, inSub, top)
        is GoalExpr.BoolInPeriod -> "latest entry is ${yn(e.target)}${period(e.period, owner, inSub)}"
        is GoalExpr.BoolCount -> "logged ${yn(e.target)} at least ${times(e.count)}${period(e.period, owner, inSub)}"
        is GoalExpr.BoolSubPeriodFrequency ->
            "${yn(e.target)} on at least ${slices(e.count, e.subPeriod)}${period(e.period, owner, inSub)}${excluding(e.excludeFilter)}"
        is GoalExpr.NumLatest -> "latest value ${dir(e.direction)} ${num(e.threshold, owner, about)}${period(e.period, owner, inSub)}"
        is GoalExpr.NumSum -> "total at least ${num(e.target, owner, about)}${period(e.period, owner, inSub)}"
        is GoalExpr.NumCount -> "logged at least ${times(e.count)}${period(e.period, owner, inSub)}${counting(e.valueFilter, owner, about)}"
        is GoalExpr.NumAverage -> "average ${dir(e.direction)} ${num(e.threshold, owner, about)}${period(e.period, owner, inSub)}"
        is GoalExpr.NumSubPeriodFrequency ->
            frequencyHead(e.count, e.subPeriod, e.period, e.excludeFilter, owner, inSub) + ": " + phrase(e.subGoal, owner, about, e.subPeriod, top = false)
        is GoalExpr.StrCount -> "logged at least ${times(e.count)}${period(e.period, owner, inSub)}${counting(e.valueFilter)}"
        is GoalExpr.StrLatestIs ->
            "latest entry is ${if (e.values.isEmpty()) "(no answer chosen)" else quoted(e.values, "or")}${period(e.period, owner, inSub)}"
        is GoalExpr.StrSubPeriodFrequency ->
            frequencyHead(e.count, e.subPeriod, e.period, e.excludeFilter, owner, inSub) + ": " + phrase(e.subGoal, owner, about, e.subPeriod, top = false)
        is GoalExpr.ConstituentSat -> "${nameOf(e.metricId, owner)} goal met"
        is GoalExpr.RawCheck -> "${nameOf(e.metricId, owner)}: " + phrase(e.check, owner, owner.member(e.metricId), inSub, top = false)
    }

    private fun joined(kids: List<GoalExpr>, word: String, owner: GoalOwner, about: GoalMetricInfo?, inSub: SubPeriodUnit?, top: Boolean): String {
        if (kids.isEmpty()) return "nothing yet"
        val text = kids.joinToString(word) { phrase(it, owner, about, inSub, top = false) }
        return if (top || kids.size == 1) text else "($text)"
    }

    private fun frequencyHead(count: Int, unit: SubPeriodUnit, p: GoalPeriod?, ex: ExcludeFilter?, owner: GoalOwner, inSub: SubPeriodUnit?): String =
        "on at least ${slices(count, unit)}${period(p, owner, inSub)}${excluding(ex)}"

    private fun nameOf(id: Long, owner: GoalOwner): String =
        owner.member(id)?.name?.takeIf { it.isNotBlank() } ?: owner.owner?.takeIf { it.id == id }?.name ?: "a metric no longer here"

    fun yn(b: Boolean): String = if (b) "Yes" else "No"

    /** The evaluator reads anything but "over" as "under"; so do the words. */
    fun dir(direction: String): String = if (direction == "over") "at least" else "at most"

    private fun times(n: Int): String = when (n) { 1 -> "once"; 2 -> "twice"; else -> "$n times" }

    /** "5 days", "1 week", "3 6-hour blocks". */
    fun slices(n: Int, unit: SubPeriodUnit): String = "$n " + sliceWord(unit, n != 1)

    fun sliceWord(unit: SubPeriodUnit, plural: Boolean): String = when (unit) {
        SubPeriodUnit.Day -> if (plural) "days" else "day"
        SubPeriodUnit.Week -> if (plural) "weeks" else "week"
        SubPeriodUnit.Month -> if (plural) "months" else "month"
        is SubPeriodUnit.Hours -> "${trim(unit.n)}-hour " + if (plural) "blocks" else "block"
    }

    /** A value in the person's unit: a duration's seconds read as minutes, the metric's unit after it. */
    fun num(v: Double, owner: GoalOwner, about: GoalMetricInfo?): String {
        val u = owner.unitOf(about)
        return trim(v / owner.scaleOf(about)) + if (u != null) " $u" else ""
    }

    /** 8000 not 8000.0; a real fraction as it is. */
    fun trim(v: Double): String = if (v == Math.floor(v) && Math.abs(v) < 1e15) v.toLong().toString() else v.toString()

    /**
     * When a condition looks, as the end of its clause (with its leading
     * space; empty when there is nothing to say).
     */
    fun period(p: GoalPeriod?, owner: GoalOwner, inSub: SubPeriodUnit? = null): String = " " + periodWords(p, owner, inSub)

    fun periodWords(p: GoalPeriod?, owner: GoalOwner, inSub: SubPeriodUnit? = null): String = when (p) {
        // The engine's two unnamed windows are named for what they are in each place: a
        // compound tile has no period, so its "reset" is everything and its default a day.
        null -> if (owner.compound) "in the last 24 hours" else "in the goal window"
        GoalPeriod.Reset -> if (owner.compound) "over all time" else "this period"
        GoalPeriod.SubPeriod -> if (inSub != null) "that " + sliceWord(inSub, plural = false) else "in each slice"
        is GoalPeriod.Rolling -> spanOf(p.hours).let { (n, u) -> if (n == 1.0) "in the last ${u.one}" else "in the last ${trim(n)} ${u.many}" }
        is GoalPeriod.Fixed -> "since " + anchorWords(p.anchor)
    }

    /** "04:00", "Monday 04:00", "the 1st or 15th, 04:00"; an anchor outside the grammar as it is written. */
    fun anchorWords(anchor: String): String {
        val a = GoalAnchor.parse(anchor) ?: return anchor
        return when (a.every) {
            GoalAnchor.Every.DAY -> a.time
            GoalAnchor.Every.WEEK -> list(GoalAnchor.WEEKDAYS.filter { it in a.weekdays }.map { dayName(it) }, "or") + " " + a.time
            GoalAnchor.Every.MONTH -> "the " + list(a.monthDays.distinct().sorted().map { ordinal(it) }, "or") + ", " + a.time
        }
    }

    private val DAY_NAMES = mapOf(
        "MON" to "Monday", "TUE" to "Tuesday", "WED" to "Wednesday", "THU" to "Thursday",
        "FRI" to "Friday", "SAT" to "Saturday", "SUN" to "Sunday",
    )
    fun dayName(code: String): String = DAY_NAMES[code] ?: code

    /** The exclude filter's days, numbered as the engine numbers them (0 = Sunday), named. */
    private val DOW = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")

    fun ordinal(n: Int): String {
        val a = Math.abs(n)
        val s = if (a % 100 in 11..13) "th" else when (a % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }
        return "$a$s"
    }

    private fun list(items: List<String>, last: String): String = when (items.size) {
        0 -> ""
        1 -> items[0]
        else -> items.dropLast(1).joinToString(", ") + " $last " + items.last()
    }

    private fun quoted(values: List<String>, last: String): String = list(values.map { "“$it”" }, last)

    /** ", not counting Saturdays and Sundays"; the slices skipped by number said too, since they are kept. */
    fun excluding(ex: ExcludeFilter?): String {
        if (ex == null) return ""
        // Monday first, as the chips stand; the engine's 0 is Sunday.
        val days = ex.daysOfWeek.distinct().sortedBy { (it + 6) % 7 }.mapNotNull { DOW.getOrNull(it) }.map { it + "s" }
        val nth = nthWords(ex)
        val parts = listOfNotNull(list(days, "and").takeIf { it.isNotEmpty() }, nth)
        return if (parts.isEmpty()) "" else ", not counting " + parts.joinToString(" and ")
    }

    /** The slices skipped by position ("the 1st and the last"), which have no control and are kept as they are. */
    fun nthWords(ex: ExcludeFilter?): String? {
        val nth = ex?.nthOccurrence.orEmpty().filter { it != 0 }
        if (nth.isEmpty()) return null
        return list(nth.map { if (it > 0) "the ${ordinal(it)}" else if (it == -1) "the last" else "the ${ordinal(it)} from last" }, "and")
    }

    fun counting(f: NumericValueFilter?, owner: GoalOwner, about: GoalMetricInfo?): String = when (f) {
        null -> ""
        is NumericValueFilter.Over -> ", counting only values over ${num(f.value, owner, about)}"
        is NumericValueFilter.Under -> ", counting only values under ${num(f.value, owner, about)}"
        is NumericValueFilter.Equals -> ", counting only values of ${num(f.value, owner, about)}"
        is NumericValueFilter.Between -> ", counting only values from ${trim(f.lo / owner.scaleOf(about))} to ${num(f.hi, owner, about)}"
    }

    fun counting(f: StringValueFilter?): String = when (f) {
        null -> ""
        is StringValueFilter.Is -> ", counting only “${f.value}”"
        is StringValueFilter.In -> if (f.values.isEmpty()) ", counting nothing yet" else ", counting only " + quoted(f.values, "or")
        is StringValueFilter.Not -> ", counting everything but “${f.value}”"
        is StringValueFilter.NotIn -> if (f.values.isEmpty()) "" else ", counting everything but " + quoted(f.values, "and")
    }
}
