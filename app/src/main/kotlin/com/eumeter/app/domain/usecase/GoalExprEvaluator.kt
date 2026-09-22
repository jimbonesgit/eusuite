package com.eumeter.app.domain.usecase

import com.eumeter.app.domain.model.ExcludeFilter
import com.eumeter.app.domain.model.GoalExpr
import com.eumeter.app.domain.model.GoalPeriod
import com.eumeter.app.domain.model.GoalResult
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.model.SubPeriodUnit
import com.eumeter.app.domain.periodAnchorMs
import com.eumeter.ui.time.wallClockMs
import java.time.DayOfWeek
import java.time.Instant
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
            val latest = history
                .filter { !it.isSummary && !it.isReset && w.contains(it) }
                .maxByOrNull { it.timestamp }
            val met = latest?.valueBool == expr.target
            val dimState = if (met) {
                !history.any {
                    !it.isSummary && !it.isReset
                        && ctx.ownerWindow().contains(it)
                        && it.valueBool == expr.target
                }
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
            val slices = sliceWindow(w.start, w.end, expr.subPeriod, expr.subPeriodAnchor)
            val filtered = applyExcludeFilter(slices, expr.excludeFilter)
            val qualCount = filtered.count { (sStart, sEnd) ->
                history
                    .filter { !it.isSummary && !it.isReset && inSlice(it, sStart, sEnd) }
                    .maxByOrNull { it.timestamp }
                    ?.valueBool == expr.target
            }
            val saturation = (qualCount.toFloat() / expr.count).coerceIn(0f, 1f)
            val met = qualCount >= expr.count
            val dimState = if (met) {
                val currentSlice = slices.lastOrNull { (sStart, _) -> sStart <= ctx.now }
                val doneThisReset = currentSlice?.let { (sStart, sEnd) ->
                    history.filter {
                        !it.isSummary && !it.isReset
                            && inSlice(it, sStart, minOf(sEnd, ctx.now))
                    }.maxByOrNull { it.timestamp }?.valueBool == expr.target
                } ?: false
                !doneThisReset
            } else false
            GoalResult(saturation, met, dimState)
        }

        // ── NUMERIC / INTEGER ─────────────────────────────────────────────────

        is GoalExpr.NumLatest -> {
            val w = resolveWindow(expr.period, ctx)
            val latest = history
                .filter { !it.isSummary && !it.isReset && w.contains(it) }
                .maxByOrNull { it.timestamp }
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
            val sum = history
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
            val values = history
                .filter { !it.isSummary && !it.isReset && w.contains(it) }
                .mapNotNull { it.valueNumeric ?: it.valueInt?.toDouble() }
            if (values.isEmpty()) return GoalResult.UNMET
            val avg = values.average()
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
            val latest = history
                .filter { !it.isSummary && !it.isReset && w.contains(it) }
                .maxByOrNull { it.timestamp }
            val met = latest?.valueText in expr.values
            val dimState = if (met) {
                !history.any {
                    !it.isSummary && !it.isReset
                        && ctx.ownerWindow().contains(it)
                        && it.valueText in expr.values
                }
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
            evaluate(expr.check, metricHistory, ctx)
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
        val slices = sliceWindow(w.start, w.end, subPeriod, subPeriodAnchor)
        val filtered = applyExcludeFilter(slices, excludeFilter)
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
            null                   -> Window(ctx.now - ctx.defaultWindowMs, ctx.now, ctx.defaultWindowByWallClock)
            GoalPeriod.Reset       -> ctx.ownerWindow()
            // Slices are calendar pieces (days, weeks, months) or hour chunks;
            // an entry sits in the slice its own wall clock says — see inSlice.
            GoalPeriod.SubPeriod   -> Window(ctx.subPeriodStart, ctx.subPeriodEnd, byWallClock = true)
            is GoalPeriod.Rolling  -> Window(ctx.now - (period.hours * 3_600_000.0).toLong(), ctx.now, byWallClock = false)
            is GoalPeriod.Fixed    -> Window(periodAnchorMs(period.anchor, ctx.now), ctx.now, byWallClock = true)
        }

    /**
     * A goal window and how entries are measured against it: a fixed anchor
     * or calendar slice by the entry's recorded WALL CLOCK, a rolling span by
     * elapsed time (see [PeriodStart]).
     */
    private class Window(val start: Long, val end: Long, val byWallClock: Boolean) {
        fun contains(e: MetricEntry): Boolean {
            val t = if (byWallClock) wallClockMs(e.timestamp, e.tzOffsetMin) else e.timestamp
            return t in start..end
        }
    }

    private fun EvalContext.ownerWindow() = Window(ownerResetStart, now, ownerResetByWallClock)

    /** Calendar slices hold what the entry's own clock filed there. */
    private fun inSlice(e: MetricEntry, sStart: Long, sEnd: Long): Boolean =
        wallClockMs(e.timestamp, e.tzOffsetMin) in sStart..sEnd

    /**
     * Divide [windowStart, windowEnd) into fully-covered sub-period slices.
     * Edge slices that are not fully contained within the window are excluded (§1.5).
     *
     * For calendar units (Day, Week, Month) boundaries are DST-aware via [zone].
     * For `Hours(n)`, slices are built by stepping backward from [windowEnd] in
     * `n × 3_600_000 ms` chunks; only those entirely within the window are included.
     */
    private fun sliceWindow(
        windowStart: Long,
        windowEnd:   Long,
        subPeriod:   SubPeriodUnit,
        anchor:      String?,
    ): List<Pair<Long, Long>> = when (subPeriod) {

        SubPeriodUnit.Day -> {
            val slices = mutableListOf<Pair<Long, Long>>()
            var day = Instant.ofEpochMilli(windowStart).atZone(zone).toLocalDate()
            val endDay = Instant.ofEpochMilli(windowEnd).atZone(zone).toLocalDate()
            while (!day.isAfter(endDay)) {
                val sStart = day.atStartOfDay(zone).toInstant().toEpochMilli()
                val sEnd   = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                if (sStart >= windowStart && sEnd <= windowEnd) slices.add(sStart to sEnd)
                day = day.plusDays(1)
            }
            slices
        }

        SubPeriodUnit.Week -> {
            val slices = mutableListOf<Pair<Long, Long>>()
            val startDt = Instant.ofEpochMilli(windowStart).atZone(zone)
            // ISO week starts Monday; slide to the Monday on or before windowStart
            var weekStart = startDt.toLocalDate()
                .with(java.time.temporal.TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                .atStartOfDay(zone)
            while (weekStart.toInstant().toEpochMilli() < windowEnd) {
                val sStart = weekStart.toInstant().toEpochMilli()
                val sEnd   = weekStart.plusWeeks(1).toInstant().toEpochMilli()
                if (sStart >= windowStart && sEnd <= windowEnd) slices.add(sStart to sEnd)
                weekStart = weekStart.plusWeeks(1)
            }
            slices
        }

        SubPeriodUnit.Month -> {
            val slices = mutableListOf<Pair<Long, Long>>()
            var month = YearMonth.from(Instant.ofEpochMilli(windowStart).atZone(zone))
            val endMonth = YearMonth.from(Instant.ofEpochMilli(windowEnd).atZone(zone))
            while (!month.isAfter(endMonth)) {
                val sStart = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
                val sEnd   = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
                if (sStart >= windowStart && sEnd <= windowEnd) slices.add(sStart to sEnd)
                month = month.plusMonths(1)
            }
            slices
        }

        is SubPeriodUnit.Hours -> {
            val chunkMs = (subPeriod.n * 3_600_000.0).toLong().coerceAtLeast(1L)
            val slices = mutableListOf<Pair<Long, Long>>()
            var sliceEnd = windowEnd
            while (sliceEnd > windowStart) {
                val sliceStart = sliceEnd - chunkMs
                if (sliceStart >= windowStart) slices.add(0, sliceStart to sliceEnd)
                sliceEnd = sliceStart
            }
            slices
        }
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
