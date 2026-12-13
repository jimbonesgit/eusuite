package com.eumeter.app.domain.usecase

import com.eumeter.app.domain.model.ExcludeFilter
import com.eumeter.app.domain.model.GoalExpr
import com.eumeter.app.domain.model.GoalPeriod
import com.eumeter.app.domain.model.GoalResult
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.model.SubPeriodUnit
import com.eumeter.ui.data.MetricPeriodInfo
import com.eumeter.ui.data.standsUntil
import com.eumeter.ui.time.periodAnchorMs
import com.eumeter.ui.time.wallClockMs
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Evaluates a [GoalExpr] tree against a history of [MetricEntry] values.
 *
 * Thread-safe and stateless beyond [zone]. Inject via Hilt as a `@Singleton` or
 * instantiate directly when needed.
 *
 * See docs/GOAL_LOGIC_SPEC.md for the full semantics.
 */
@Singleton
class GoalExprEvaluator @Inject constructor() {

    private val zone: ZoneId = ZoneId.systemDefault()

    /**
     * Evaluation context supplied by the caller.
     *
     * @param now               Current epoch millis.
     * @param ownerResetStart   Start of the owning metric/panel's current reset period
     *                          (epoch ms). `0L` when `resetMode = "none"`.
     * @param defaultWindowMs   Window used when an atom has no explicit [GoalPeriod].
     *                          Corresponds to `goalPeriodWindowMs` from the use-case layer.
     * @param subPeriodStart    Only valid inside a sub-goal call — start of the current slice.
     * @param subPeriodEnd      Only valid inside a sub-goal call — end of the current slice.
     * @param constituentResults Per-metric Layer-1 [GoalResult]s for `ConstituentSat` leaves.
     * @param metricHistories   Full entry histories keyed by metric ID for `RawCheck` leaves.
     * @param owner             What the evaluator must know about the metric the history belongs to.
     * @param metricFacts       The same, per metric, for `RawCheck` leaves.
     * @param dayStartMinute    The record's day-change time, as minutes after midnight.
     * @param weekStart         The record's first day of the week.
     */
    data class EvalContext(
        val now:             Long,
        val ownerResetStart: Long,
        val defaultWindowMs: Long,
        val subPeriodStart:  Long               = 0L,
        val subPeriodEnd:    Long               = Long.MAX_VALUE,
        /** Fixed-anchor periods are measured by the entry's recorded WALL
         *  CLOCK, rolling windows by elapsed time — see [PeriodStart]. */
        val ownerResetByWallClock:    Boolean   = false,
        val defaultWindowByWallClock: Boolean   = false,
        val constituentResults: Map<Long, GoalResult>       = emptyMap(),
        val metricHistories:    Map<Long, List<MetricEntry>> = emptyMap(),
        // Added 2026-12-07. Until then the evaluator knew nothing of the metric
        // it judged: every metric was read as a list of events, and a day was
        // midnight to midnight whatever the record said. The defaults are that
        // old reading (events, midnight, Monday) for a caller that supplies nothing.
        val owner:              MetricFacts              = MetricFacts(),
        val metricFacts:        Map<Long, MetricFacts>   = emptyMap(),
        val dayStartMinute:     Int                      = 0,
        val weekStart:          DayOfWeek                = DayOfWeek.MONDAY,
    )

    /**
     * What a goal needs to know about the metric whose entries it reads.
     *
     * @param holds           The metric is a STATE: a value holds until changed, an entry is a
     *                        change point, and a stretch with no entry still has the value that
     *                        stood. False = an EVENT metric: only entries are facts.
     * @param period          The metric's own reset, which clears a held value ([standsUntil]).
     *                        Null = never cleared.
     * @param emptyBool       For a yes/no with a fixed reset, whether it holds its value or
     *                        counts events: what the tile shows in a period nobody has touched
     *                        (the value the reset leaves). Null where the tile shows nothing.
     * @param dayAnchorMinute The time of day of the metric's fixed reset, when it has one: its
     *                        days begin there.
     */
    data class MetricFacts(
        val holds:           Boolean          = false,
        val period:          MetricPeriodInfo? = null,
        val emptyBool:       Boolean?         = null,
        val dayAnchorMinute: Int?             = null,
    )

    // ── Public entry point ────────────────────────────────────────────────────

    fun evaluate(
        expr:    GoalExpr,
        history: List<MetricEntry>,
        ctx:     EvalContext,
    ): GoalResult { return when (expr) {

        // ── BOOLEAN ──────────────────────────────────────────────────────────

        is GoalExpr.BoolInPeriod -> {
            val w = resolveWindow(expr.period, ctx)
            // Was the newest entry inside the window and nothing else, so a goal of
            // "No" on a yes/no with a fixed reset was unmet in an untouched period
            // while the tile showed No, and a held Yes older than the window was no
            // value at all. Now the value standing in the window (2026-12-07).
            val met = boolIn(history, w, ctx) == expr.target
            val dimState = if (met) {
                !(history.any {
                    !it.isSummary && !it.isReset
                        && ctx.ownerWindow().contains(it)
                        && it.valueBool == expr.target
                }
                    // what the tile shows in the current period, also for a yes/no of events whose fixed reset leaves a value (2026-12-08)
                    || ((ctx.owner.holds || ctx.owner.emptyBool != null) && boolIn(history, ctx.ownerWindow(), ctx) == expr.target))
            } else false
            GoalResult(if (met) 1f else 0f, met, dimState)
        }

        is GoalExpr.BoolCount -> {
            val w = resolveWindow(expr.period, ctx)
            val n = history.count {
                !it.isSummary && !it.isReset && w.contains(it)
                    && it.valueBool == expr.target
            }
            val saturation = (n.toFloat() / expr.count).coerceIn(0f, 1f)
            GoalResult(saturation, n >= expr.count, dimState = false)
        }

        is GoalExpr.BoolSubPeriodFrequency -> {
            val w = resolveWindow(expr.period, ctx)
            val slices = sliceWindow(w.start, w.end, expr.subPeriod, expr.subPeriodAnchor, ctx)
            val filtered = applyExcludeFilter(slices, expr.excludeFilter)
            // A slice qualified only when an entry INSIDE it had the target value, so
            // a Yes set on Monday and left standing was no day at all by Sunday. For
            // a metric that holds, a slice's value is the one standing in it; for an
            // event metric the rule is as it was (2026-12-07).
            val qualCount = filtered.count { (sStart, sEnd) ->
                boolIn(history, sliceOf(sStart, sEnd, ctx), ctx) == expr.target
            }
            val saturation = (qualCount.toFloat() / expr.count).coerceIn(0f, 1f)
            val met = qualCount >= expr.count
            val dimState = if (met) {
                val currentSlice = slices.lastOrNull { (sStart, _) -> sStart <= ctx.now }
                val doneThisReset = currentSlice?.let { (sStart, sEnd) ->
                    boolIn(history, sliceOf(sStart, minOf(sEnd, ctx.now), ctx), ctx) == expr.target
                } ?: false
                !doneThisReset
            } else false
            GoalResult(saturation, met, dimState)
        }

        // ── NUMERIC / INTEGER ─────────────────────────────────────────────────

        is GoalExpr.NumLatest -> {
            val w = resolveWindow(expr.period, ctx)
            // The value standing in the window, for a metric that holds (2026-12-07).
            val latest = standingIn(history, w, ctx)
            val value = latest?.let { it.valueNumeric ?: it.valueInt?.toDouble() }
            if (value == null) {
                GoalResult.UNMET
            } else {
                val (met, saturation) = directionSaturation(value, expr.threshold, expr.direction)
                GoalResult(saturation, met, dimState = false)
            }
        }

        is GoalExpr.NumSum -> {
            val w = resolveWindow(expr.period, ctx)
            // A held value does not add: a weight entered twice is not twice the
            // weight. For a metric that holds, the "total" of a period is the value
            // standing in it (2026-12-07). An event metric is summed as before.
            val sum = if (ctx.owner.holds) {
                standingIn(history, w, ctx)?.let { it.valueNumeric ?: it.valueInt?.toDouble() } ?: 0.0
            } else history
                .filter { !it.isSummary && !it.isReset && w.contains(it) }
                .sumOf { it.valueNumeric ?: it.valueInt?.toDouble() ?: 0.0 }
            val saturation = if (expr.target <= 0.0) 1f
            else (sum / expr.target).toFloat().coerceIn(0f, 1f)
            GoalResult(saturation, sum >= expr.target, dimState = false)
        }

        is GoalExpr.NumCount -> {
            val w = resolveWindow(expr.period, ctx)
            val n = history.count {
                if (it.isSummary || it.isReset || !w.contains(it)) return@count false
                val v = it.valueNumeric ?: it.valueInt?.toDouble() ?: return@count false
                expr.valueFilter == null || expr.valueFilter.matches(v)
            }
            val saturation = (n.toFloat() / expr.count).coerceIn(0f, 1f)
            GoalResult(saturation, n >= expr.count, dimState = false)
        }

        is GoalExpr.NumAverage -> {
            val w = resolveWindow(expr.period, ctx)
            // A plain mean of the entries, which for a held value weighs a figure
            // that stood a minute as much as one that stood a week. For a metric
            // that holds, each value now weighs as long as it stood (2026-12-07).
            val avg = if (ctx.owner.holds) {
                timeWeightedAverage(history, w, ctx) ?: return GoalResult.UNMET
            } else {
                val values = history
                    .filter { !it.isSummary && !it.isReset && w.contains(it) }
                    .mapNotNull { it.valueNumeric ?: it.valueInt?.toDouble() }
                if (values.isEmpty()) return GoalResult.UNMET
                values.average()
            }
            val (met, saturation) = directionSaturation(avg, expr.threshold, expr.direction)
            GoalResult(saturation, met, dimState = false)
        }

        is GoalExpr.NumSubPeriodFrequency -> {
            evaluateSubPeriodFrequency(
                count           = expr.count,
                subPeriod       = expr.subPeriod,
                subPeriodAnchor = expr.subPeriodAnchor,
                period          = expr.period,
                excludeFilter   = expr.excludeFilter,
                subGoal         = expr.subGoal,
                history         = history,
                ctx             = ctx,
            )
        }

        // ── STRING / MULTIPLE_CHOICE ──────────────────────────────────────────

        is GoalExpr.StrCount -> {
            val w = resolveWindow(expr.period, ctx)
            val n = history.count {
                if (it.isSummary || it.isReset || !w.contains(it)) return@count false
                val v = it.valueText ?: return@count false
                expr.valueFilter == null || expr.valueFilter.matches(v)
            }
            val saturation = (n.toFloat() / expr.count).coerceIn(0f, 1f)
            GoalResult(saturation, n >= expr.count, dimState = false)
        }

        is GoalExpr.StrLatestIs -> {
            val w = resolveWindow(expr.period, ctx)
            // The value standing in the window, for a metric that holds (2026-12-07).
            val latest = standingIn(history, w, ctx)
            val met = latest?.valueText in expr.values
            val dimState = if (met) {
                !(history.any {
                    !it.isSummary && !it.isReset
                        && ctx.ownerWindow().contains(it)
                        && it.valueText in expr.values
                } || (ctx.owner.holds && standingIn(history, ctx.ownerWindow(), ctx)?.valueText in expr.values))
            } else false
            GoalResult(if (met) 1f else 0f, met, dimState)
        }

        is GoalExpr.StrSubPeriodFrequency -> {
            evaluateSubPeriodFrequency(
                count           = expr.count,
                subPeriod       = expr.subPeriod,
                subPeriodAnchor = expr.subPeriodAnchor,
                period          = expr.period,
                excludeFilter   = expr.excludeFilter,
                subGoal         = expr.subGoal,
                history         = history,
                ctx             = ctx,
            )
        }

        // ── Composites ────────────────────────────────────────────────────────

        is GoalExpr.And -> {
            if (expr.children.isEmpty()) return GoalResult.UNMET
            val results = expr.children.map { evaluate(it, history, ctx) }
            val saturation = results.minOf { it.saturation }
            val met = results.all { it.met }
            val dimState = met && results.any { it.met && it.dimState }
            GoalResult(saturation, met, dimState)
        }

        is GoalExpr.Or -> {
            if (expr.children.isEmpty()) return GoalResult.UNMET
            val results = expr.children.map { evaluate(it, history, ctx) }
            val saturation = results.maxOf { it.saturation }
            val met = results.any { it.met }
            val dimState = met && results.any { it.met && it.dimState }
            GoalResult(saturation, met, dimState)
        }

        // ── Compound panel only ───────────────────────────────────────────────

        is GoalExpr.ConstituentSat ->
            ctx.constituentResults[expr.metricId] ?: GoalResult.UNMET

        is GoalExpr.RawCheck -> {
            val metricHistory = ctx.metricHistories[expr.metricId] ?: emptyList()
            // The check reads ANOTHER metric, so it is judged by that metric's own
            // facts (does it hold, what clears it), not the tile's. A metric the
            // caller told nothing about is read as events, as all were (2026-12-07).
            evaluate(expr.check, metricHistory, ctx.copy(owner = ctx.metricFacts[expr.metricId] ?: MetricFacts()))
        }
    } }

    // ── Private helpers ───────────────────────────────────────────────────────

    /**
     * Shared sub-period frequency evaluation for both Num and Str variants.
     * dimState = met AND the sub-period containing [EvalContext.now] did not qualify.
     */
    private fun evaluateSubPeriodFrequency(
        count:           Int,
        subPeriod:       SubPeriodUnit,
        subPeriodAnchor: String?,
        period:          GoalPeriod?,
        excludeFilter:   ExcludeFilter?,
        subGoal:         GoalExpr,
        history:         List<MetricEntry>,
        ctx:             EvalContext,
    ): GoalResult {
        val w = resolveWindow(period, ctx)
        val slices = sliceWindow(w.start, w.end, subPeriod, subPeriodAnchor, ctx)
        val filtered = applyExcludeFilter(slices, excludeFilter)
        // The sub-goal reads each slice through its own atom (latest value, count,
        // total), and the latest-value atoms take the value STANDING in the slice
        // for a metric that holds: see standingIn (2026-12-07).
        val qualCount = filtered.count { (sStart, sEnd) ->
            val subCtx = ctx.copy(subPeriodStart = sStart, subPeriodEnd = sEnd)
            evaluate(subGoal, history, subCtx).met
        }
        val saturation = (qualCount.toFloat() / count).coerceIn(0f, 1f)
        val met = qualCount >= count
        val dimState = if (met) {
            val currentSlice = slices.lastOrNull { (sStart, _) -> sStart <= ctx.now }
            val doneThisReset = currentSlice?.let { (sStart, sEnd) ->
                val subCtx = ctx.copy(subPeriodStart = sStart, subPeriodEnd = minOf(sEnd, ctx.now))
                evaluate(subGoal, history, subCtx).met
            } ?: false
            !doneThisReset
        } else false
        return GoalResult(saturation, met, dimState)
    }

    /**
     * Resolve a [GoalPeriod] to a [windowStart, windowEnd] pair in epoch millis.
     *
     * - `null`              → [now − defaultWindowMs, now]
     * - `Reset`             → [ownerResetStart, now]  (0L when resetMode = "none")
     * - `SubPeriod`         → [subPeriodStart, subPeriodEnd]  (only valid inside sub-goal eval)
     * - `Rolling(hours)`    → [now − hours×3_600_000, now]
     * - `Fixed(anchor)`     → [periodAnchorMs(anchor, now), now]
     */
    private fun resolveWindow(period: GoalPeriod?, ctx: EvalContext): Window =
        when (period) {
            null                   -> Window(ctx.now - ctx.defaultWindowMs, ctx.now, ctx.defaultWindowByWallClock, endsNow = true)
            GoalPeriod.Reset       -> ctx.ownerWindow()
            // Slices are calendar pieces (days, weeks, months) or hour chunks;
            // an entry sits in the slice its own wall clock says — see sliceOf.
            GoalPeriod.SubPeriod   -> sliceOf(ctx.subPeriodStart, ctx.subPeriodEnd, ctx)
            is GoalPeriod.Rolling  -> Window(ctx.now - (period.hours * 3_600_000.0).toLong(), ctx.now, byWallClock = false, endsNow = true)
            is GoalPeriod.Fixed    -> Window(periodAnchorMs(period.anchor, ctx.now), ctx.now, byWallClock = true, endsNow = true)
        }

    /**
     * A goal window and how entries are measured against it: a fixed anchor
     * or calendar slice by the entry's recorded WALL CLOCK, a rolling span by
     * elapsed time (see [PeriodStart]).
     *
     * A window that ENDS AT NOW has no upper edge on the wall clock: its end is
     * "everything so far", and that is a matter of instants. The end used to be
     * tested against the entry's wall clock, so an entry logged at 20:00 in
     * Tokyo and read at 12:00 in London was outside every goal window until
     * 20:00 London, while the tile (lower bound only) showed it (2026-12-07).
     * A slice with a real end keeps it on the wall clock, and is half-open: an
     * entry on the boundary belongs to the slice that begins there, not to both.
     */
    private class Window(val start: Long, val end: Long, val byWallClock: Boolean, val endsNow: Boolean) {
        /** Where the entry sits on this window's own measure. */
        fun at(e: MetricEntry): Long = if (byWallClock) wallClockMs(e.timestamp, e.tzOffsetMin) else e.timestamp
        fun contains(e: MetricEntry): Boolean =
            at(e) >= start && (if (endsNow) e.timestamp <= end else at(e) < end)
    }

    private fun EvalContext.ownerWindow() = Window(ownerResetStart, now, ownerResetByWallClock, endsNow = true)

    /** Calendar slices hold what the entry's own clock filed there; the running slice ends at now. */
    private fun sliceOf(sStart: Long, sEnd: Long, ctx: EvalContext) =
        Window(sStart, sEnd, byWallClock = true, endsNow = sEnd >= ctx.now)

    /**
     * THE MetricEntry WHOSE VALUE STANDS IN [w]. The newest entry inside the window;
     * and for a metric that holds ([MetricFacts.holds]), when the window has no
     * entry of its own, the newest entry before it, provided that value still
     * stood at some moment inside the window: not cleared by the metric's reset
     * before the window began ([standsUntil]) and not cleared by a reset row
     * written after it. A day with no entry is not an empty day for a state:
     * whatever stood, stood. For an event metric only entries are facts, and an
     * empty window has no value (the rule there was, for every metric, until
     * 2026-12-07).
     */
    private fun standingIn(history: List<MetricEntry>, w: Window, ctx: EvalContext): MetricEntry? =
        history.filter { !it.isSummary && !it.isReset && w.contains(it) }.maxByOrNull { it.timestamp }
            ?: carriedInto(history, w, ctx)

    /** The held value that was already standing when [w] began; null for an event metric. */
    private fun carriedInto(history: List<MetricEntry>, w: Window, ctx: EvalContext): MetricEntry? {
        if (!ctx.owner.holds) return null
        val prior = history
            .filter { !it.isSummary && !it.isReset && w.at(it) < w.start }
            .maxByOrNull { it.timestamp } ?: return null
        if (standsUntil(w.at(prior), ctx.owner.period) <= w.start) return null
        if (history.any { it.isReset && it.timestamp > prior.timestamp && w.at(it) <= w.start }) return null
        return prior
    }

    /**
     * The yes/no standing in [w]. Where nothing stands and the metric is a
     * yes/no whose fixed reset leaves a value, that value ([MetricFacts.emptyBool]):
     * it is what the tile shows in a period nobody has touched. A past slice
     * takes it only when the metric had a row by then, so no value is made up
     * for days before the metric was used.
     */
    private fun boolIn(history: List<MetricEntry>, w: Window, ctx: EvalContext): Boolean? {
        val e = standingIn(history, w, ctx)
        if (e != null) return e.valueBool
        val left = ctx.owner.emptyBool ?: return null
        return if (w.endsNow || history.any { !it.isSummary && w.at(it) < w.end }) left else null
    }

    /**
     * The mean of a held value over [w], each value weighed by how long it
     * stood inside the window: from its entry (or the window's start, for the
     * one carried in) to the next entry, the metric's reset, or the window's
     * end, whichever is first. Null when nothing stood. Values that stood for
     * no time at all (one entry made this instant) fall back to a plain mean.
     */
    private fun timeWeightedAverage(history: List<MetricEntry>, w: Window, ctx: EvalContext): Double? {
        val inside = history
            .filter { !it.isSummary && !it.isReset && w.contains(it) }
            .sortedBy { it.timestamp }
        val all = (listOfNotNull(carriedInto(history, w, ctx)) + inside)
            .mapNotNull { e -> (e.valueNumeric ?: e.valueInt?.toDouble())?.let { e to it } }
        if (all.isEmpty()) return null
        val end = minOf(w.end, ctx.now)
        var weighted = 0.0
        var stood = 0L
        all.forEachIndexed { i, (e, v) ->
            val at = w.at(e)
            val next = if (i < all.lastIndex) w.at(all[i + 1].first) else end
            val until = minOf(next, standsUntil(at, ctx.owner.period), end)
            val ms = (until - maxOf(at, w.start)).coerceAtLeast(0L)
            weighted += v * ms
            stood += ms
        }
        return if (stood > 0L) weighted / stood else all.map { it.second }.average()
    }

    /**
     * Divide [windowStart, windowEnd] into sub-period slices (§1.5).
     *
     * The LEADING slice, cut by the window's start, is left out. The slice
     * containing [windowEnd] (which is now) IS a slice, clipped to now: a day
     * in progress in which the thing was done is a day it was done. Until
     * 2026-12-07 that slice was left out too, so today's Yes counted only after
     * midnight, "7 days in the last week" could never be met (a rolling 168 h
     * holds 6 whole days) and "1 day in the last day" was always 0.
     *
     * Days begin at [anchor] when it is given, else at the owning metric's
     * fixed reset time, else at the record's day-change time; weeks on the
     * anchor's weekday, else the record's first day of the week, at that time;
     * months on the 1st at that time. Until 2026-12-07 the anchor was never
     * read: a day was midnight to midnight and a week began on Monday, so the
     * goal filed an 01:30 entry in the next day while the tile, resetting at
     * 04:00, filed it in the previous one.
     *
     * Calendar units step by the calendar in [zone], never by a count of
     * hours, so a slice is 23 h or 25 h on the day the clocks change. For
     * `Hours(n)`, slices are built by stepping backward from [windowEnd] in
     * `n × 3_600_000 ms` chunks; only those entirely within the window are included.
     */
    private fun sliceWindow(
        windowStart: Long,
        windowEnd:   Long,
        subPeriod:   SubPeriodUnit,
        anchor:      String?,
        ctx:         EvalContext,
    ): List<Pair<Long, Long>> {
        val (anchorDay, anchorMinute) = parseSliceAnchor(anchor)
        val minute = (anchorMinute ?: ctx.owner.dayAnchorMinute ?: ctx.dayStartMinute).coerceIn(0, 1439)
        fun boundary(d: LocalDate): Long =
            d.atTime(minute / 60, minute % 60).atZone(zone).toInstant().toEpochMilli()
        val slices = mutableListOf<Pair<Long, Long>>()
        fun take(sStart: Long, sEnd: Long) {
            if (sStart >= windowStart && sStart < windowEnd) slices.add(sStart to minOf(sEnd, windowEnd))
        }
        val startDay = Instant.ofEpochMilli(windowStart).atZone(zone).toLocalDate()
        when (subPeriod) {

            SubPeriodUnit.Day -> {
                var day = startDay
                while (boundary(day) < windowEnd) {
                    take(boundary(day), boundary(day.plusDays(1)))
                    day = day.plusDays(1)
                }
            }

            SubPeriodUnit.Week -> {
                var week = startDay.with(
                    java.time.temporal.TemporalAdjusters.previousOrSame(anchorDay ?: ctx.weekStart))
                while (boundary(week) < windowEnd) {
                    take(boundary(week), boundary(week.plusWeeks(1)))
                    week = week.plusWeeks(1)
                }
            }

            SubPeriodUnit.Month -> {
                var month = YearMonth.from(startDay)
                while (boundary(month.atDay(1)) < windowEnd) {
                    take(boundary(month.atDay(1)), boundary(month.plusMonths(1).atDay(1)))
                    month = month.plusMonths(1)
                }
            }

            is SubPeriodUnit.Hours -> {
                val chunkMs = (subPeriod.n * 3_600_000.0).toLong().coerceAtLeast(1L)
                var sliceEnd = windowEnd
                while (sliceEnd > windowStart) {
                    val sliceStart = sliceEnd - chunkMs
                    if (sliceStart >= windowStart) slices.add(0, sliceStart to sliceEnd)
                    sliceEnd = sliceStart
                }
            }
        }
        return slices
    }

    /**
     * The weekday and the time of day a slice anchor names: "04:00" is a time,
     * "SUN 18:00" a weekday and a time (the first weekday, where several are
     * listed). Either is null where the anchor does not say.
     */
    private fun parseSliceAnchor(anchor: String?): Pair<DayOfWeek?, Int?> {
        val parts = anchor?.trim()?.split(" ")?.filter { it.isNotBlank() }.orEmpty()
        val minute = parts.lastOrNull()?.split(":")?.let { tp ->
            val h = tp.getOrNull(0)?.trim()?.toIntOrNull() ?: return@let null
            val m = if (tp.size > 1) tp[1].trim().toIntOrNull() ?: return@let null else 0
            (h * 60 + m).takeIf { h in 0..23 && m in 0..59 }
        }
        val day = if (parts.size >= 2) parts[0].split(",").firstNotNullOfOrNull {
            when (it.trim().uppercase()) {
                "MON" -> DayOfWeek.MONDAY; "TUE" -> DayOfWeek.TUESDAY; "WED" -> DayOfWeek.WEDNESDAY
                "THU" -> DayOfWeek.THURSDAY; "FRI" -> DayOfWeek.FRIDAY; "SAT" -> DayOfWeek.SATURDAY
                "SUN" -> DayOfWeek.SUNDAY
                else -> null
            }
        } else null
        return day to minute
    }

    /**
     * Remove slices matching [filter]. Accepts `null` (no-op).
     *
     * - `daysOfWeek`: remove slices whose start day-of-week (0=Sun…6=Sat) is listed.
     * - `nthOccurrence`: positive = 1-based from start; negative = 1-based from end.
     */
    private fun applyExcludeFilter(
        slices: List<Pair<Long, Long>>,
        filter: ExcludeFilter?,
    ): List<Pair<Long, Long>> {
        if (filter == null) return slices
        val n = slices.size
        return slices.filterIndexed { idx, (sStart, _) ->
            val excludeByDow = filter.daysOfWeek.isNotEmpty().let {
                if (!it) false
                else {
                    val jDow = Instant.ofEpochMilli(sStart).atZone(zone).dayOfWeek
                    // java DayOfWeek: MON=1…SUN=7 → convert to SUN=0…SAT=6
                    val dow = if (jDow == DayOfWeek.SUNDAY) 0 else jDow.value
                    dow in filter.daysOfWeek
                }
            }
            val excludeByNth = filter.nthOccurrence.isNotEmpty().let {
                if (!it) false
                else {
                    val oneBased = idx + 1
                    val negBased = idx - n   // e.g. idx=n-1 → negBased = -1 (last)
                    filter.nthOccurrence.any { nth ->
                        if (nth > 0) nth == oneBased else nth == negBased
                    }
                }
            }
            !excludeByDow && !excludeByNth
        }
    }

    /**
     * Computes `(met, saturation)` for "over" / "under" directional goals.
     *
     * - over:  saturation = clamp(value / threshold, 0, 1). Degenerate (threshold ≤ 0): 1 if met else 0.
     * - under: saturation = 1 if met; clamp(threshold / value, 0, 1) if not (0 if value ≤ 0).
     */
    private fun directionSaturation(
        value:     Double,
        threshold: Double,
        direction: String,
    ): Pair<Boolean, Float> = when (direction) {
        "over" -> {
            val met = value >= threshold
            val sat = when {
                threshold <= 0 -> if (met) 1f else 0f
                else           -> (value / threshold).toFloat().coerceIn(0f, 1f)
            }
            met to sat
        }
        else -> { // "under"
            val met = value <= threshold
            val sat = when {
                met        -> 1f
                value <= 0 -> 1f
                else       -> (threshold / value).toFloat().coerceIn(0f, 1f)
            }
            met to sat
        }
    }
}
