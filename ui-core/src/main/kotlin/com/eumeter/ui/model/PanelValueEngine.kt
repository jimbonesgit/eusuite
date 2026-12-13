package com.eumeter.ui.model

import com.eumeter.ui.time.PeriodStart
import com.eumeter.ui.time.isAutomaticResetUid
import org.json.JSONObject

/**
 * The home surface's VALUE engine: what each panel currently shows, and how
 * lit it is.
 *
 * Ported from the Android ObservePanelsWithLatestEntriesUseCase, minus its
 * Flow/DI wrapper — the computation was always pure, only its plumbing was
 * Android's. It answers the two questions a panel cannot answer for itself:
 *
 *  1. WHICH ENTRY COUNTS NOW. Not simply "the latest": a daily-reset metric
 *     whose last entry belongs to yesterday's period must show nothing, even
 *     when no reset row has been written yet. Reset rows are written lazily,
 *     so "is there an isReset entry?" is not the question — "is this entry
 *     inside the CURRENT period?" is. Getting this wrong is what made a
 *     cleared metric present stale content as if it were live.
 *
 *  2. HOW LIT THE PANEL IS. Goal satisfaction, saturation and
 *     active-this-period per metric, then aggregated for compound panels
 *     under the panel's satisfactionMode. Left at defaults, every compound
 *     panel renders as unsatisfied grey — which is exactly what it did.
 *
 * DIM_FACTOR, the anchor arithmetic and the aggregation rules are the
 * mobile values verbatim. This file is deliberately a port, not a redesign.
 */

/** Boolean multi-period: shown when frequency goal met but current reset not yet completed. */
private const val DIM_FACTOR = GOAL_DIM

/**
 * Does an entry at [timestamp] still belong to the metric's CURRENT period?
 *
 * The same judgement the home grid makes, exposed for the places that ask
 * it outside a panel — the standing-note editor most of all, where the
 * answer decides whether you are editing today's draft or silently
 * continuing a note the boundary already filed away.
 *
 * Reset rows are written lazily, so "is there an isReset row?" is the wrong
 * question; "is this inside the current window?" is the right one.
 */
fun isEntryInCurrentPeriod(
    metricConfig: String?,
    inputType: PanelInputType,
    timestamp: Long,
    now: Long = System.currentTimeMillis(),
    /** The entry's recorded UTC offset — a fixed period is judged by the
     *  entry's own wall clock (see [PeriodStart]). Null = no shift. */
    tzOffsetMin: Int? = null,
): Boolean {
    val cfg = safeCfg(metricConfig)
    return when (effectiveResetMode(cfg, inputType)) {
        "none" -> true
        "rolling" -> effectiveEntrySemantics(cfg, inputType) == "event" ||
            periodStart(cfg, now).contains(timestamp, tzOffsetMin)
        else -> periodStart(cfg, now).contains(timestamp, tzOffsetMin)
    }
}

/**
 * Enrich [panels] with displayable entries and goal/activity state.
 *
 * [allEntries] must be every entry for the metrics involved — the engine
 * needs history, not just the latest, to judge periods and goals.
 *
 * [others] is every metric of the record, for a tile look that follows a
 * metric sitting on no tile (TileSource.Of): such a metric is judged as a
 * tile of its own would be, only when a look reads it. [publishChoices] is
 * for the home's own pass alone: it leaves what the look editor offers
 * (TileChoices). A pass over anything else (one metric judged for a goal,
 * the metrics list) says false, or the editor would offer that instead.
 */
fun enrichPanels(
    panels: List<PanelWithContent>,
    allEntries: List<PanelEntry>,
    now: Long = System.currentTimeMillis(),
    goalExprEvaluator: GoalExprEvaluator = GoalExprEvaluator(),
    others: List<PanelMetric> = emptyList(),
    publishChoices: Boolean = true,
): List<PanelWithContent> {
    val entriesByMetric = allEntries.groupBy { it.metricId }
    val latestByMetric = entriesByMetric.mapValues { (_, entries) ->
        // of two rows on one instant the later-made one, as the phone's engine picks (2026-12-08, second pass)
        entries.filter { !it.isSummary }.maxWithOrNull(compareBy<PanelEntry> { it.timestamp }.thenBy { it.id })
    }
    val enriched = panels.map { enrichOne(it, now, entriesByMetric, latestByMetric, goalExprEvaluator) }
    // Tile channels (TileChannels.kt), LAST and only on what a single tile
    // draws: the compound aggregation and panel goals above keep the goal's
    // own saturation, so a look chosen for one tile never changes whether
    // another counts as done.
    val entriesOf: (Long) -> List<PanelEntry> = { entriesByMetric[it] ?: emptyList() }
    val loose = if (others.isEmpty()) null else TileOthers(others) { m ->
        enrichOne(
            PanelWithContent(PanelBox(-1, 0, 0), listOf(m), metricPositions = mapOf(m.id to 0)),
            now, entriesByMetric, latestByMetric, goalExprEvaluator,
        )
    }
    if (publishChoices) {
        TileChoices.source = { tileChoicesOf(enriched, others) }
        tileLiveOf(enriched, entriesOf, goalExprEvaluator, loose).let { live -> TileChoices.live = { live(it) } }
        tilePanelLiveOf(enriched, entriesOf, goalExprEvaluator, loose).let { live -> TileChoices.livePanel = { live(it) } }
    }
    return applyTileLooks(enriched, entriesOf, now, goalExprEvaluator, others = loose)
}

    private fun enrichOne(
    pwm: PanelWithContent,
    now: Long,
    entriesByMetric: Map<Long, List<PanelEntry>>,
    latestByMetric: Map<Long, PanelEntry?>,
    goalExprEvaluator: GoalExprEvaluator,
): PanelWithContent {
        val latestEntries = pwm.metrics.associate { metric ->
            val raw = latestByMetric[metric.id]
            // The newest USER entry, by instant — the wall-clock period test
            // is made against this, never against a boundary row.
            val user = (entriesByMetric[metric.id] ?: emptyList())
                .filter { !it.isSummary && !it.isReset }
                .maxWithOrNull(compareBy<PanelEntry> { it.timestamp }.thenBy { it.id })
            val effective = applyStateMode(raw, user, metric.config, metric.inputType, now, metric.id)
            metric.id to effective
        }

        val panelCfg = safeCfg(pwm.panel.displayConfig)

        val periodTotals = pwm.metrics.associate { metric ->
            val metricCfg = safeCfg(metric.config)
            // Metric's own periodMode always wins; panel config is a fallback for
            // metrics that pre-date periodMode storage (migration compatibility).
            val cfg       = if (metricCfg.has("periodMode") || metricCfg.has("resetMode")) metricCfg
                            else effectivePeriodCfg(panelCfg, metricCfg)
            val entries   = entriesByMetric[metric.id] ?: emptyList()
            val period  = periodStart(cfg, now)
            val total     = entries
                .filter { period.contains(it) && !it.isSummary && !it.isReset }
                .sumOf { it.valueNumeric ?: it.valueInt?.toDouble() ?: 0.0 }
            metric.id to total
        }

        // I4: count period entries for STRING/MC/SURVEY satisfaction
        val periodCounts = pwm.metrics.associate { metric ->
            val count = if (metric.inputType == PanelInputType.STRING ||
                            metric.inputType == PanelInputType.MULTIPLE_CHOICE ||
                            metric.inputType == PanelInputType.SURVEY) {
                val metricCfg = safeCfg(metric.config)
                val cfg       = if (metricCfg.has("periodMode") || metricCfg.has("resetMode")) metricCfg
                                else effectivePeriodCfg(panelCfg, metricCfg)
                val period  = periodStart(cfg, now)
                (entriesByMetric[metric.id] ?: emptyList()).count { period.contains(it) && !it.isSummary }
            } else 0
            metric.id to count
        }

        // Goal-period totals/counts — use a potentially wider window for satisfaction checks.
        // Defaults to "same" (= reset period) so existing behavior is preserved unchanged.
        val goalPeriodTotals = pwm.metrics.associate { metric ->
            val metricCfg = safeCfg(metric.config)
            val period = goalPeriodStart(metricCfg, now)
            val entries = entriesByMetric[metric.id] ?: emptyList()
            val total = entries
                .filter { period.contains(it) && !it.isSummary && !it.isReset }
                .sumOf { it.valueNumeric ?: it.valueInt?.toDouble() ?: 0.0 }
            metric.id to total
        }
        val goalPeriodCounts = pwm.metrics.associate { metric ->
            val metricCfg = safeCfg(metric.config)
            val period = goalPeriodStart(metricCfg, now)
            val count = (entriesByMetric[metric.id] ?: emptyList())
                .count { period.contains(it) && !it.isSummary && !it.isReset }
            metric.id to count
        }

        // What a goal must know about each metric it reads: does the value hold
        // until changed, what clears it, what the tile shows in an untouched
        // period (goalFactsOf). Until 2026-12-07 the goal code knew none of it and
        // read every metric as a list of events.
        val metricFacts: Map<Long, GoalExprEvaluator.MetricFacts> = pwm.metrics.associate { metric ->
            metric.id to goalFactsOf(safeCfg(metric.config), metric.config, metric.inputType,
                entriesByMetric[metric.id] ?: emptyList(), now)
        }

        // GoalExpr evaluation (§GOAL_LOGIC_SPEC): metrics with a `goalExpr` in their
        // config bypass all legacy goal keys. Results are cached here and consumed by
        // both metricSatisfied and metricSaturation below.
        val metricGoalResults: Map<Long, GoalResult> = buildMap {
            pwm.metrics.forEach { metric ->
                val cfg = safeCfg(metric.config)
                val exprJson = cfg.optJSONObject("goalExpr") ?: return@forEach
                val expr = GoalExpr.fromJson(exprJson) ?: return@forEach
                val entries = entriesByMetric[metric.id] ?: emptyList()
                val resetMode = effectiveResetMode(cfg, metric.inputType)
                val ownerReset: PeriodStart = when (resetMode) {
                    "fixed" -> PeriodStart.fixed(cfg.optString("periodResetAnchor", "04:00"), now)
                    "rolling" -> periodStart(cfg, now)
                    else -> PeriodStart(0L, byWallClock = false)  // "none"
                }
                val goalWindow = goalPeriodStart(cfg, now)
                val ctx = GoalExprEvaluator.EvalContext(
                    now             = now,
                    ownerResetStart = ownerReset.cutoff,
                    defaultWindowMs = now - goalWindow.cutoff,
                    ownerResetByWallClock    = ownerReset.byWallClock,
                    defaultWindowByWallClock = goalWindow.byWallClock,
                    owner           = metricFacts[metric.id] ?: GoalExprEvaluator.MetricFacts(),
                    // The record's own day and week, so a goal's days are the tile's days.
                    dayStartMinute  = com.eumeter.ui.time.DayStart.minuteOfDay,
                    weekStart       = com.eumeter.ui.time.DayStart.weekStart,
                )
                put(metric.id, goalExprEvaluator.evaluate(expr, entries, ctx))
            }
        }

        // I5: compound satisfaction for multi-metric panels
        val metricSatisfied: Map<Long, Boolean> = pwm.metrics.associate { metric ->
            val cfg = safeCfg(metric.config)
            // GoalExpr takes precedence over all legacy keys.
            val goalResult = metricGoalResults[metric.id]
            if (goalResult != null) return@associate metric.id to goalResult.met
            val sat = when (metric.inputType) {
                PanelInputType.NUMERIC, PanelInputType.INTEGER -> when {
                    cfg.has("goalCount") -> {
                        val required = cfg.optInt("goalCount", 0)
                        required > 0 && (goalPeriodCounts[metric.id] ?: 0) >= required
                    }
                    cfg.has("goalValue") -> {
                        val goalValue = cfg.optDouble("goalValue", Double.NaN)
                        val dir       = cfg.optString("goalDirection", "over")
                        val checkMode = cfg.optString("goalCheckMode", "latest")
                        // INTEGER defaults to accumulate (matches UI). NUMERIC does not.
                        // Legacy goalCheckMode="total" also enables accumulate.
                        val isAccum      = cfg.optBoolean("accumulate",
                            metric.inputType == PanelInputType.INTEGER || checkMode == "total")
                        val useGoalPeriod = cfg.optString("goalPeriodMode", "same") != "same"
                        val value     = when {
                            // A "total" goal on a value that HOLDS (accumulate off) added up
                            // figures that do not add: a weight entered twice was twice the
                            // weight. Such a metric is judged by its latest value (2026-12-07).
                            isAccum || (checkMode == "total" && metricFacts[metric.id]?.holds != true) -> goalPeriodTotals[metric.id] ?: 0.0
                            useGoalPeriod -> {
                                // Goal period wider than reset: bypass applyStateMode (which filters to
                                // the shorter reset period) and look up the latest entry in goal window.
                                val goalPeriod = goalPeriodStart(cfg, now)
                                (entriesByMetric[metric.id] ?: emptyList())
                                    .filter { goalPeriod.contains(it) && !it.isReset && !it.isSummary }
                                    .maxByOrNull { it.timestamp }
                                    // A value that HOLDS and still stands on the tile is the value in a window with no entry
                                    // (spec 1.6; the yes/no branch already read it so): 2026-12-08, second pass.
                                    .let { found -> found ?: latestEntries[metric.id].takeIf { metricFacts[metric.id]?.holds == true } }
                                    ?.let { it.valueNumeric ?: it.valueInt?.toDouble() } ?: Double.NaN
                            }
                            else -> latestEntries[metric.id]?.let {
                                it.valueNumeric ?: it.valueInt?.toDouble()
                            } ?: Double.NaN
                        }
                        if (value.isNaN()) false
                        // "over" = value ≥ goalValue (at-or-above, inclusive).
                        // "under" = value ≤ goalValue (at-or-below, inclusive).
                        else if (dir == "over") value >= goalValue else value <= goalValue
                    }
                    else -> false
                }
                // SURVEY counts completions ("survey entered" companion entries).
                PanelInputType.STRING, PanelInputType.MULTIPLE_CHOICE,
                PanelInputType.SURVEY -> {
                    // satisfactionCount is a minimum threshold: goal met when entry count ≥ required.
                    // required=0 (key absent) means no goal configured → always false.
                    val required = cfg.optInt("satisfactionCount", 0)
                    required > 0 && (goalPeriodCounts[metric.id] ?: 0) >= required
                }
                PanelInputType.BOOLEAN -> {
                    if (cfg.has("goalFrequencyCount")) {
                        // Frequency goal: satisfied when the metric was in the target state
                        // during at least N sub-periods within the goal window.
                        // Each isReset entry marks the boundary between sub-periods.
                        val required   = cfg.optInt("goalFrequencyCount", 0)
                        val target     = cfg.optBoolean("goalFrequencyTarget", true)
                        val goalPeriod = goalPeriodStart(cfg, now)
                        val allInWindow = (entriesByMetric[metric.id] ?: emptyList())
                            .filter { goalPeriod.contains(it) && !it.isSummary }
                            .sortedBy { it.timestamp }
                        val facts = metricFacts[metric.id] ?: GoalExprEvaluator.MetricFacts()
                        required > 0 && countQualifyingSubPeriods(allInWindow, target, facts,
                            entriesByMetric[metric.id] ?: emptyList(), goalPeriod, cfg, now) >= required
                    } else if (cfg.has("goalCount")) {
                        // Count goal: N taps within the goal period.
                        val required = cfg.optInt("goalCount", 0)
                        required > 0 && (goalPeriodCounts[metric.id] ?: 0) >= required
                    } else {
                        val goalValue = if (cfg.has("goalValue")) cfg.optBoolean("goalValue", true) else true
                        val hasGoal   = cfg.has("goalValue")
                        // Use raw entries when a goal is set and the metric has a reset (synthetic
                        // reset entries after the boundary would fail a goal with a longer window)
                        // or when a custom goal period is configured.
                        val hasReset  = effectiveResetMode(cfg, metric.inputType) != "none"
                        if (hasGoal && (hasReset ||
                                cfg.optString("goalPeriodMode", "same") != "same")) {
                            val goalPeriod = goalPeriodStart(cfg, now)
                            // Use the LATEST user entry in the goal window, not any entry.
                            // "any" was wrong: after logging false within the same period,
                            // the earlier true entry would keep the goal satisfied forever.
                            val latestInWindow = (entriesByMetric[metric.id] ?: emptyList())
                                .filter { goalPeriod.contains(it) && !it.isReset && !it.isSummary }
                                .maxByOrNull { it.timestamp }
                            // With no entry in the window, a goal of "No" was unmet while
                            // the tile showed the reset's No (null is not false). A value
                            // that holds is judged as the tile shows it; where the tile
                            // shows nothing, nothing is made up (2026-12-07).
                            (latestInWindow ?: latestEntries[metric.id].takeIf { metricFacts[metric.id]?.let { it.holds || it.emptyBool != null } == true })
                                ?.valueBool == goalValue
                        } else {
                            latestEntries[metric.id]?.valueBool == goalValue
                        }
                    }
                }
                else -> false
            }
            metric.id to sat
        }

        // Per-metric goal saturation (docs/SATURATION_SPEC.md). Only metrics with a
        // goal configured contribute an entry; absence means "no goal — fall back to
        // activity colour" for renderers.
        // THE DIM IS A COLOUR, NOT A FIGURE (2026-12-08). A goal met over its window but not yet done this
        // period is drawn at DIM_FACTOR of its colour, and that 0.85 was the only number kept, so the look
        // editor and the information tile printed a met goal as "85%". The progress as it is, is kept
        // beside the colour for every metric dimmed below; whatever prints a figure reads this.
        val metricProgress = HashMap<Long, Float>()
        fun dimmed(id: Long): Float { metricProgress[id] = 1f; return DIM_FACTOR }
        val metricSaturation: Map<Long, Float> = buildMap {
            pwm.metrics.forEach { metric ->
                val cfg = safeCfg(metric.config)
                // GoalExpr takes precedence over all legacy keys.
                val goalResult = metricGoalResults[metric.id]
                if (goalResult != null) {
                    // Apply DIM_FACTOR when dimState is true so that metricSaturation
                    // always carries the final render-ready value (UI does a plain lerp).
                    val renderSat = if (goalResult.dimState) goalResult.saturation * DIM_FACTOR
                                    else goalResult.saturation
                    if (goalResult.dimState) metricProgress[metric.id] = goalResult.saturation
                    put(metric.id, renderSat)
                    return@forEach
                }
                val sat: Float? = when (metric.inputType) {
                    PanelInputType.NUMERIC, PanelInputType.INTEGER -> when {
                        cfg.has("goalCount") -> {
                            val required = cfg.optInt("goalCount", 0)
                            if (required <= 0) null
                            else {
                                val progress = ((goalPeriodCounts[metric.id] ?: 0).toFloat() / required).coerceIn(0f, 1f)
                                // DIM when goal met via wider window but nothing logged in current reset period.
                                if (progress >= 1f && cfg.optString("goalPeriodMode", "same") != "same") {
                                    val resetPeriod = periodStart(cfg, now)
                                    val done = (entriesByMetric[metric.id] ?: emptyList())
                                        .any { resetPeriod.contains(it) && !it.isReset && !it.isSummary }
                                    if (done) 1f else dimmed(metric.id)
                                } else progress
                            }
                        }
                        cfg.has("goalValue") -> {
                            val goalValue = cfg.optDouble("goalValue", Double.NaN)
                            if (goalValue.isNaN() || goalValue == 0.0) null
                            else {
                                val dir       = cfg.optString("goalDirection", "over")
                                val checkMode = cfg.optString("goalCheckMode", "latest")
                                // INTEGER defaults to accumulate (matches UI). Legacy checkMode=total also enables it.
                                val isAccum      = cfg.optBoolean("accumulate",
                                    metric.inputType == PanelInputType.INTEGER || checkMode == "total")
                                val useGoalPeriod = cfg.optString("goalPeriodMode", "same") != "same"
                                val value     = when {
                                    // A "total" goal on a value that HOLDS (accumulate off) added up
                                    // figures that do not add: a weight entered twice was twice the
                                    // weight. Such a metric is judged by its latest value (2026-12-07).
                                    isAccum || (checkMode == "total" && metricFacts[metric.id]?.holds != true) -> goalPeriodTotals[metric.id] ?: 0.0
                                    useGoalPeriod -> {
                                        // Goal period wider than reset: bypass applyStateMode (which filters to
                                        // the shorter reset period) and look up the latest entry in goal window.
                                        val goalPeriod = goalPeriodStart(cfg, now)
                                        (entriesByMetric[metric.id] ?: emptyList())
                                            .filter { goalPeriod.contains(it) && !it.isReset && !it.isSummary }
                                            .maxByOrNull { it.timestamp }
                                            // A value that HOLDS and still stands on the tile is the value in a window with no entry
                                            // (spec 1.6; the yes/no branch already read it so): 2026-12-08, second pass.
                                            .let { found -> found ?: latestEntries[metric.id].takeIf { metricFacts[metric.id]?.holds == true } }
                                            ?.let { it.valueNumeric ?: it.valueInt?.toDouble() } ?: Double.NaN
                                    }
                                    else -> latestEntries[metric.id]?.let {
                                        it.valueNumeric ?: it.valueInt?.toDouble()
                                    } ?: Double.NaN
                                }
                                val progress = if (value.isNaN()) 0f
                                    else if (dir == "over") (value / goalValue).toFloat().coerceIn(0f, 1f)
                                    else if (value <= 0.0) 1f
                                    else (goalValue / value).toFloat().coerceIn(0f, 1f)
                                // DIM when goal met via wider window but nothing logged in current reset period.
                                if (progress >= 1f && useGoalPeriod) {
                                    val resetPeriod = periodStart(cfg, now)
                                    val done = (entriesByMetric[metric.id] ?: emptyList())
                                        .any { resetPeriod.contains(it) && !it.isReset && !it.isSummary }
                                    if (done) 1f else dimmed(metric.id)
                                } else progress
                            }
                        }
                        else -> null
                    }
                    PanelInputType.STRING, PanelInputType.MULTIPLE_CHOICE,
                    PanelInputType.SURVEY -> {
                        val required = cfg.optInt("satisfactionCount", 0)
                        if (required <= 0) null
                        else {
                            val progress = ((goalPeriodCounts[metric.id] ?: 0).toFloat() / required).coerceIn(0f, 1f)
                            // DIM when goal met via wider window but nothing logged in current reset period.
                            if (progress >= 1f && cfg.optString("goalPeriodMode", "same") != "same") {
                                val resetPeriod = periodStart(cfg, now)
                                val done = (entriesByMetric[metric.id] ?: emptyList())
                                    .any { resetPeriod.contains(it) && !it.isReset && !it.isSummary }
                                if (done) 1f else dimmed(metric.id)
                            } else progress
                        }
                    }
                    PanelInputType.BOOLEAN -> {
                        val hasFrequency = cfg.has("goalFrequencyCount")
                        val hasGoalValue = cfg.has("goalValue")
                        val hasGoalCount = cfg.has("goalCount")
                        if (!hasFrequency && !hasGoalValue && !hasGoalCount) null
                        else if (hasGoalCount) {
                            // Count goal: N taps within the goal period.
                            val required = cfg.optInt("goalCount", 0)
                            if (required <= 0) null
                            else {
                                val progress = ((goalPeriodCounts[metric.id] ?: 0).toFloat() / required).coerceIn(0f, 1f)
                                // DIM when goal met via wider window but nothing logged in current reset period.
                                if (progress >= 1f && cfg.optString("goalPeriodMode", "same") != "same") {
                                    val resetPeriod = periodStart(cfg, now)
                                    val done = (entriesByMetric[metric.id] ?: emptyList())
                                        .any { resetPeriod.contains(it) && !it.isReset && !it.isSummary }
                                    if (done) 1f else dimmed(metric.id)
                                } else progress
                            }
                        } else if (hasFrequency) {
                            val required = cfg.optInt("goalFrequencyCount", 0)
                            val target   = cfg.optBoolean("goalFrequencyTarget", true)
                            if (required <= 0) null
                            else {
                                val goalPeriod = goalPeriodStart(cfg, now)
                                val allInWindow = (entriesByMetric[metric.id] ?: emptyList())
                                    .filter { goalPeriod.contains(it) && !it.isSummary }
                                    .sortedBy { it.timestamp }
                                val facts = metricFacts[metric.id] ?: GoalExprEvaluator.MetricFacts()
                                val n = countQualifyingSubPeriods(allInWindow, target, facts,
                            entriesByMetric[metric.id] ?: emptyList(), goalPeriod, cfg, now)
                                val progress = (n.toFloat() / required).coerceIn(0f, 1f)
                                val goalMet = n >= required
                                // doneThisReset: latest non-reset entry in the metric's
                                // own reset period matches the target. Always use
                                // periodStart — the metric period is the only relevant
                                // boundary for "done this period?".
                                val resetPeriod = periodStart(cfg, now)
                                // For a value that holds, "done this period" is what the tile
                                // shows now (a reset's No is a No), not only an entry made
                                // inside the period (2026-12-07).
                                val doneThisReset = if (facts.holds || facts.emptyBool != null) latestEntries[metric.id]?.valueBool == target
                                else (entriesByMetric[metric.id] ?: emptyList())
                                    .filter { resetPeriod.contains(it) && !it.isReset && !it.isSummary }
                                    .maxByOrNull { it.timestamp }
                                    ?.valueBool == target
                                when {
                                    goalMet && doneThisReset  -> 1f
                                    goalMet && !doneThisReset -> dimmed(metric.id)
                                    else                      -> progress
                                }
                            }
                        } else {
                            // Boolean goal without frequency counting.
                            // Same-period: binary 1/0. Wider goal window: apply DIM when
                            // the goal is met in the wider window but the metric's own
                            // reset period has not yet been completed.
                            val goalMet = metricSatisfied[metric.id] == true
                            val goalPeriodIsSame = cfg.optString("goalPeriodMode", "same") == "same"
                            when {
                                !goalMet -> 0f
                                goalPeriodIsSame -> 1f
                                else -> {
                                    val goalValue = cfg.optBoolean("goalValue", true)
                                    val resetPeriod = periodStart(cfg, now)
                                    // As above: for a value that holds, what the tile shows now (2026-12-07).
                                    val doneThisReset = if (metricFacts[metric.id]?.let { it.holds || it.emptyBool != null } == true) latestEntries[metric.id]?.valueBool == goalValue
                                    else (entriesByMetric[metric.id] ?: emptyList())
                                        .filter { resetPeriod.contains(it) && !it.isReset && !it.isSummary }
                                        .maxByOrNull { it.timestamp }
                                        ?.valueBool == goalValue
                                    if (doneThisReset) 1f else dimmed(metric.id)
                                }
                            }
                        }
                    }
                    else -> null
                }
                if (sat != null) put(metric.id, sat)
            }
        }

        // Dim-state map: only includes metrics where GoalExpr reported dimState=true.
        val metricDimState: Map<Long, Boolean> = buildMap {
            metricGoalResults.forEach { (id, result) ->
                if (result.dimState) put(id, true)
            }
        }

        // always-true/false overrides apply only to compound-panel satisfaction logic
        // (does this metric count as done when summing the panel?). They must NOT touch
        // metricSaturation — visual color must always come from real data.
        // Panel-level satisfactionMode takes precedence over per-metric goalAlwaysState.
        val panelAlways = panelCfg.optString("satisfactionMode", "")
        val finalMetricSaturation: Map<Long, Float> = metricSaturation
        val finalMetricSatisfied: Map<Long, Boolean>
        if (panelAlways == "always-true" || panelAlways == "always-false") {
            val bool = panelAlways == "always-true"
            finalMetricSatisfied = pwm.metrics.associate { m -> m.id to bool }
        } else {
            val boolMut = metricSatisfied.toMutableMap()
            pwm.metrics.forEach { m ->
                when (safeCfg(m.config).optString("goalAlwaysState", "natural")) {
                    "always-true"  -> boolMut[m.id] = true
                    "always-false" -> boolMut[m.id] = false
                }
            }
            finalMetricSatisfied = boolMut
        }

        val compoundMode      = panelCfg.optString("satisfactionMode", "all")
        val satisfiedCount    = finalMetricSatisfied.values.count { it }
        val total             = pwm.metrics.size
        val compoundSatisfied = when {
            total == 0                     -> false
            compoundMode == "always-true"  -> true
            compoundMode == "always-false" -> false
            compoundMode == "any"          -> satisfiedCount >= 1
            compoundMode == "all"          -> satisfiedCount == total
            compoundMode == "custom" && panelCfg.has("satisfactionRule") -> {
                val rule = SatRule.fromJson(panelCfg.getJSONObject("satisfactionRule"))
                rule?.evaluate(finalMetricSatisfied) ?: (satisfiedCount == total)
            }
            else                           -> satisfiedCount == total  // default: all
        }

        // Aggregate saturation across the panel's metrics. Metrics without a goal
        // (absent from metricSaturation) contribute 0f. Empty panel → 0f.
        val saturationsForAgg: List<Float> = pwm.metrics.map { m -> finalMetricSaturation[m.id] ?: 0f }
        val compoundSaturation: Float = when {
            total == 0                     -> 0f
            compoundMode == "always-true"  -> 1f
            compoundMode == "always-false" -> 0f
            compoundMode == "any"          -> saturationsForAgg.max()
            compoundMode == "all"          -> saturationsForAgg.min()
            compoundMode == "custom" && panelCfg.has("satisfactionRule") -> {
                val rule = SatRule.fromJson(panelCfg.getJSONObject("satisfactionRule"))
                rule?.evaluateFloat(finalMetricSaturation) ?: saturationsForAgg.min()
            }
            else                           -> saturationsForAgg.min()
        }

        val metricActiveThisPeriod: Map<Long, Boolean> = pwm.metrics.associate { metric ->
            val metricCfg = safeCfg(metric.config)
            // Always use the metric's own config — never the panel-merged cfg.
            // effectivePeriodCfg can stamp a panel-level "none"/"never" onto legacy
            // accumulate metrics that have no explicit period keys, making cutoff = 0
            // and any historical entry keep the panel fully illuminated forever.
            val period = periodStart(metricCfg, now)
            val active = (entriesByMetric[metric.id] ?: emptyList())
                .any { period.contains(it) && !it.isSummary && !it.isReset }
            metric.id to active
        }
        val activeCount = metricActiveThisPeriod.values.count { it }
        val compoundActiveThisPeriod: Boolean = when {
            total == 0            -> true
            compoundMode == "any" -> activeCount >= 1
            compoundMode == "all" -> activeCount == total
            compoundMode == "custom" && panelCfg.has("satisfactionRule") -> {
                val rule = SatRule.fromJson(panelCfg.getJSONObject("satisfactionRule"))
                rule?.evaluate(metricActiveThisPeriod) ?: (activeCount == total)
            }
            else                  -> activeCount == total
        }

        // Panel-level GoalExpr (Layer 2): evaluated when `panelGoalExpr` is present
        // in displayConfig. Operates on ConstituentSat leaves (per-metric GoalResults)
        // and/or RawCheck leaves (raw entry histories).
        val panelGoalResult: GoalResult? = run {
            val exprJson = panelCfg.optJSONObject("panelGoalExpr") ?: return@run null
            val expr = GoalExpr.fromJson(exprJson) ?: return@run null
            // Merge GoalExpr-driven results with legacy-path results so that
            // ConstituentSat works for both new and old metric config styles.
            val constituentResults: Map<Long, GoalResult> = buildMap {
                pwm.metrics.forEach { m ->
                    val gr = metricGoalResults[m.id] ?: GoalResult(
                        // the progress and the dim apart, as a built goal gives them (2026-12-08)
                        saturation = metricProgress[m.id] ?: finalMetricSaturation[m.id] ?: 0f,
                        met        = finalMetricSatisfied[m.id] == true,
                        dimState   = m.id in metricProgress,
                    )
                    put(m.id, gr)
                }
            }
            val panelCtx = GoalExprEvaluator.EvalContext(
                now                = now,
                ownerResetStart    = 0L,
                defaultWindowMs    = 24L * 3_600_000L,
                constituentResults = constituentResults,
                metricHistories    = entriesByMetric,
                // A check on one of the tile's metrics is judged by that metric's
                // own facts (2026-12-07).
                metricFacts        = metricFacts,
                dayStartMinute     = com.eumeter.ui.time.DayStart.minuteOfDay,
                weekStart          = com.eumeter.ui.time.DayStart.weekStart,
            )
            goalExprEvaluator.evaluate(expr, emptyList(), panelCtx)
        }

        val enrichedChildren = pwm.childPanels.map { enrichOne(it, now, entriesByMetric, latestByMetric, goalExprEvaluator) }
        return pwm.copy(
            latestEntries            = latestEntries,
            periodTotals             = periodTotals,
            periodCounts             = periodCounts,
            metricSatisfied          = finalMetricSatisfied,
            compoundSatisfied        = compoundSatisfied,
            metricSaturation         = finalMetricSaturation,
            compoundSaturation       = compoundSaturation,
            metricActiveThisPeriod   = metricActiveThisPeriod,
            compoundActiveThisPeriod = compoundActiveThisPeriod,
            childPanels              = enrichedChildren,
            metricDimState           = metricDimState,
            metricProgress           = metricProgress,
            panelGoalResult          = panelGoalResult,
        )
    }


// NOTE: on Android this computation ran inside a combine{} whose collector
// context was Dispatchers.Main, and it is the heaviest work in the app —
// the full entries table grouped, a config parse per metric, and the goal
// maths. It was moved off the main thread there and callers here should do
// the same: enrichPanels is pure and safe to run on a background thread.

    /**
     * In how many of the metric's own periods inside the goal window the
     * yes/no was [target]: the "frequency" goal ("Yes in at least 5 periods").
     *
     * The periods used to be told apart by the reset ROWS among
     * [allInWindow], which are written late, one row however many periods
     * passed, so untouched periods ran together into one. They are now the
     * metric's own, from its config: the shared rule and its reasons are in
     * ui-core FrequencyPeriods.kt (qualifyingPeriods), which both engines
     * call (2026-12-08).
     *
     * [allInWindow] is sorted ascending by timestamp and holds reset rows as
     * well as entries; [all] is the metric's whole history.
     */
    private fun countQualifyingSubPeriods(
        allInWindow : List<PanelEntry>,
        target      : Boolean,
        facts       : GoalExprEvaluator.MetricFacts,
        all         : List<PanelEntry>,
        goalPeriod  : PeriodStart,
        cfg         : JSONObject,
        now         : Long,
    ): Int = com.eumeter.ui.model.qualifyingPeriods(
        rows        = allInWindow,
        at          = { it.timestamp },
        tzOffsetMin = { it.tzOffsetMin },
        isReset     = { it.isReset },
        isHandReset = { it.isReset && !isAutomaticResetUid(it.uid) },
        bool        = { it.valueBool },
        target      = target,
        holds       = facts.holds,
        opening     = openingValue(all, goalPeriod, facts),
        // what a fixed reset leaves, which the tile shows in a period nobody touched (goalFactsOf)
        leaves      = if (facts.emptyBool != null) cfg.optString("resetValue", "false") == "true" else null,
        period      = facts.period,
        windowStart = goalPeriod.cutoff,
        now         = now,
        usedBefore  = all.any { !it.isSummary && !goalPeriod.contains(it) },
        emptyNow    = facts.emptyBool,
        // no reset and more than one period asked: the periods are the record's days (2026-12-08, second pass)
        dayAnchor   = com.eumeter.ui.time.DayStart.anchor.takeIf { cfg.optInt("goalFrequencyCount", 0) > 1 },
    )

    /**
     * The yes/no a metric that holds stood at when [goalPeriod] began, for
     * [countQualifyingSubPeriods]: the newest row before the window, a reset
     * row giving the value it left, an entry its own value unless the
     * metric's reset cleared it first. Null for an event metric and where
     * nothing stood.
     */
    private fun openingValue(
        entries    : List<PanelEntry>,
        goalPeriod : PeriodStart,
        facts      : GoalExprEvaluator.MetricFacts,
    ): Boolean? {
        if (!facts.holds) return null
        val last = entries.filter { !it.isSummary && !goalPeriod.contains(it) }
            .maxByOrNull { it.timestamp } ?: return null
        if (last.isReset) return last.valueBool
        val at = if (goalPeriod.byWallClock) com.eumeter.ui.time.wallClockMs(last.timestamp, last.tzOffsetMin) else last.timestamp
        return if (com.eumeter.ui.data.standsUntil(at, facts.period) > goalPeriod.cutoff) last.valueBool else facts.emptyBool
    }

    /**
     * What the goal evaluator must know about a metric, from the metric's own
     * config ([GoalExprEvaluator.MetricFacts]).
     *
     * `emptyBool` is [applyStateMode]'s fixed branch read for a period nobody
     * has touched: a reset row written by hand is the state; otherwise the
     * boundary row carries the configured reset value, and where none is
     * written yet the tile shows No. When the current period HAS an entry the
     * tile shows that entry, and the figure serves only earlier untouched
     * periods: the value a reset leaves (`resetValue`, No by default). Every
     * yes/no that resets at a fixed time has one, whether it holds its value
     * or counts each answer as an event ("timestamped"): [applyStateMode]
     * shows No for both, and until 2026-12-08 only the one that holds was
     * given it here, so a goal of "No" on the other was unmet in an empty
     * period under a tile that showed No. Every other metric shows nothing
     * in an untouched period, and nothing is made up.
     */
    internal fun goalFactsOf(
        cfg       : JSONObject,
        config    : String?,
        inputType : PanelInputType,
        entries   : List<PanelEntry>,
        now       : Long,
    ): GoalExprEvaluator.MetricFacts {
        val resetMode = effectiveResetMode(cfg, inputType)
        val holds = effectiveEntrySemantics(cfg, inputType) == "state"
        val anchor = cfg.optString("periodResetAnchor", "04:00")
        val emptyBool: Boolean? = if (inputType == PanelInputType.BOOLEAN && resetMode == "fixed") {
            val rows = entries.filter { !it.isSummary }
            val raw  = rows.maxByOrNull { it.timestamp }
            val user = rows.filter { !it.isReset }
                .maxWithOrNull(compareBy<PanelEntry> { it.timestamp }.thenBy { it.id })
            when {
                raw?.isReset == true && !isAutomaticResetUid(raw.uid) -> raw.valueBool
                user != null && PeriodStart.fixed(anchor, now).contains(user) ->
                    cfg.optString("resetValue", "false") == "true"
                raw?.isReset == true -> raw.valueBool
                else -> false
            }
        } else null
        val dayAnchorMinute: Int? = if (resetMode == "fixed") {
            val tp = anchor.trim().split(" ").last().split(":")
            val h = tp.getOrNull(0)?.trim()?.toIntOrNull()
            val m = tp.getOrNull(1)?.trim()?.toIntOrNull() ?: 0
            if (h != null && h in 0..23 && m in 0..59) h * 60 + m else null
        } else null
        return GoalExprEvaluator.MetricFacts(
            holds           = holds,
            period          = com.eumeter.ui.data.periodInfoOf(config, resetMode),
            emptyBool       = emptyBool,
            dayAnchorMinute = dayAnchorMinute,
        )
    }

    // ── stateMode ─────────────────────────────────────────────────────────────

    /**
     * Returns the entry that should be displayed for a metric on the home screen,
     * applying the metric's reset semantics (via the migration bridge) to filter or
     * synthesise a value.
     *
     * - `resetMode: "none"` — always return the latest entry as-is (until-changed or
     *   timestamped; no cutoff applies).
     * - `resetMode: "fixed"` — if a real [PanelEntry.isReset] entry exists and it is
     *   the latest, return it (null values = period not yet started). Otherwise apply the
     *   anchor cutoff and synthesise the reset value when the entry predates the period.
     * - `resetMode: "rolling"` — apply the sliding-window cutoff; return null if the
     *   latest entry is older than the window.
     */
    private fun applyStateMode(
entry    : PanelEntry?,
latestUser: PanelEntry?,
config   : String?,
inputType: PanelInputType,
now      : Long,
metricId : Long = 0,
    ): PanelEntry? {
val cfg = safeCfg(config)
return when (effectiveResetMode(cfg, inputType)) {
    "none" -> entry  // until-changed or timestamped: always show latest as-is

    "fixed" -> {


        // A reset row written BY HAND — the note editor's "submit", which


        // logs the note and clears it — is the person's own act and is the


        // current state whatever the clock says.


        if (entry?.isReset == true && !isAutomaticResetUid(entry.uid)) return entry


        // Otherwise the question is whether the newest USER entry is inside


        // the current period — judged by WALL CLOCK (see PeriodStart), not


        // by whether an automatic boundary row happens to sit after it. A


        // boundary a travelling clock conjured after this morning's entries


        // must not hide them.


        val period = periodStart(cfg, now)


        if (latestUser != null && period.contains(latestUser)) return latestUser


        // Before the current period. The boundary row carries the configured


        // reset value when there is one; otherwise synthesise it.


        // BOOLEAN: false (the off/reset state). Others: null (no value shown).


        if (entry?.isReset == true) return entry


        if (inputType == PanelInputType.BOOLEAN)


            PanelEntry(metricId = metricId, timestamp = 0L, valueBool = false)


        else


            null


    }

    "rolling" -> {
        // Rolling reset is only meaningful for states (a stale value expires).
        // Event metrics (timestamped occurrences) have no stale value — return as-is.
        if (effectiveEntrySemantics(cfg, inputType) == "event") return entry
        // No DB reset entry exists for rolling metrics.
        // Boundary is purely now − windowMs, computed at read time.
        val period = periodStart(cfg, now)

        if (entry == null || !period.contains(entry)) null else entry
    }

    else -> entry
}
    }

    // ── Period window ─────────────────────────────────────────────────────────

    /**
     * Where the metric's current period starts — see [PeriodStart] for why a
     * fixed anchor is measured by wall clock and a rolling window by elapsed
     * time. Supports the new schema (resetMode) alongside legacy (periodMode).
     */
    private fun periodStart(cfg: JSONObject, now: Long): PeriodStart {
val mode = cfg.optString("resetMode", "").ifEmpty { cfg.optString("periodMode", "fixed") }
return when (mode) {
    "fixed" -> PeriodStart.fixed(cfg.optString("periodResetAnchor", "04:00"), now)
    "none", "never" -> PeriodStart(0L, byWallClock = false)  // no window: all entries pass
    else -> { // rolling
        val hours = cfg.optDouble("periodHours", 24.0)
        PeriodStart.rolling((hours * 3_600_000.0).toLong(), now)
    }
}
    }

    private fun PeriodStart.contains(e: PanelEntry) = contains(e.timestamp, e.tzOffsetMin)

    /**
     * Where the GOAL window starts. Identical to [periodStart] unless the metric has
     * a separate `goalPeriodMode` configured, in which case the goal window may differ from the
     * reset window (e.g. reset daily, goal window = 2 days rolling).
     */
    private fun goalPeriodStart(metricCfg: JSONObject, now: Long): PeriodStart =
when (metricCfg.optString("goalPeriodMode", "same")) {
    "rolling" -> {
        val hours = metricCfg.optDouble("goalPeriodHours",
            metricCfg.optDouble("periodHours", 24.0))
        PeriodStart.rolling((hours * 3_600_000.0).toLong(), now)
    }
    "fixed" -> PeriodStart.fixed(
        metricCfg.optString("goalPeriodAnchor", metricCfg.optString("periodResetAnchor", "04:00")), now)
    else -> periodStart(metricCfg, now)  // "same" → use reset period
}

    /** Merge period keys from [panelCfg] over [metricCfg] — panel config wins when present. */
    private fun effectivePeriodCfg(panelCfg: JSONObject, metricCfg: JSONObject): JSONObject {
if (!panelCfg.has("resetMode") && !panelCfg.has("periodMode") &&
    !panelCfg.has("periodHours") && !panelCfg.has("periodResetAnchor")) return metricCfg
val merged = JSONObject(metricCfg.toString())
// Copy panel's reset mode under the canonical key; fall back to legacy periodMode for old data.
val panelResetMode = panelCfg.optString("resetMode", "").ifEmpty { panelCfg.optString("periodMode", "") }
if (panelResetMode.isNotEmpty()) merged.put("resetMode", panelResetMode)
if (panelCfg.has("periodHours"))       merged.put("periodHours",       panelCfg.getInt("periodHours"))
if (panelCfg.has("periodResetAnchor")) merged.put("periodResetAnchor", panelCfg.getString("periodResetAnchor"))
return merged
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    // Shared read-only parse (ConfigCache): the engine reads a metric's
    // config five or six times per enrich, and never writes to it —
    // effectivePeriodCfg copies before it merges.
    private fun safeCfg(config: String?): JSONObject = ConfigCache.parse(config)
