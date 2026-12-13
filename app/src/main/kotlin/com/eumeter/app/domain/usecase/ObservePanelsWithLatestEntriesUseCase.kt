package com.eumeter.app.domain.usecase

import com.eumeter.app.domain.effectiveEntrySemantics
import com.eumeter.app.domain.effectiveResetMode
import com.eumeter.app.domain.model.GoalExpr
import com.eumeter.app.domain.model.GoalResult
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.ui.model.SatRule
import com.eumeter.app.ui.toPanelEntry
import com.eumeter.app.ui.toPanelWithContent
import com.eumeter.ui.time.PeriodStart
import com.eumeter.ui.time.isAutomaticResetUid
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import com.eumeter.app.ui.toPanelMetric
import com.eumeter.app.data.local.entity.asEntries
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.json.JSONObject
import javax.inject.Inject

class ObservePanelsWithLatestEntriesUseCase @Inject constructor(
    private val panelRepository: PanelRepository,
    private val metricRepository: MetricRepository,
    private val goalExprEvaluator: GoalExprEvaluator,
    private val phoneUseDao: com.eumeter.app.data.local.dao.PhoneUseDao,
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
) {
    private companion object {
        /** Boolean multi-period: shown when frequency goal met but current reset not yet completed. */
        const val DIM_FACTOR = com.eumeter.ui.model.GOAL_DIM
    }
    /** The shared evaluator the tile channels use for a goal expression of their own. */
    private val tileEvaluator = com.eumeter.ui.model.GoalExprEvaluator()

    /**
     * Tile channels (shared: ui-core TileChannels.kt), as the desktop's
     * engine applies them: a second pass, because an ingredient may be read
     * on another metric and every metric's goal must be known first. Only
     * when some metric carries the setting; otherwise nothing is converted
     * and the panels come back as they went in.
     */
    private suspend fun withTileLooks(
        enriched: List<PanelWithMetrics>,
        entriesByMetric: Map<Long, List<MetricEntry>>,
        now: Long,
        /** A metric that is on no tile, judged by this engine as a tile of its own would be. */
        enrichLoose: (Metric) -> PanelWithMetrics,
    ): List<PanelWithMetrics> {
        val key = com.eumeter.ui.model.TileChannels.KEY
        // A metric's look is in its config; a compound tile's own look is in its displayConfig.
        fun any(p: PanelWithMetrics): Boolean =
            p.panel.displayConfig.contains(key) || p.metrics.any { it.config?.contains(key) == true } || p.childPanels.any(::any)
        if (enriched.none(::any)) return enriched
        // A metric is named across devices by its uid; the domain model does not carry it.
        val uids = metricRepository.getMetricUids()
        val entryCache = HashMap<Long, List<com.eumeter.ui.model.PanelEntry>>()
        val shared = enriched.map { it.toPanelWithContent() }
        // The record's other metrics are read only when some look follows one that is on no tile.
        val others = if (com.eumeter.ui.model.tilesFollowOffTile(shared) { uids[it.id] }) tileOthers(enrichLoose, activeOnly = false) else null
        val looked = com.eumeter.ui.model.applyTileLooks(
            panels = shared,
            entriesOf = { id -> entryCache.getOrPut(id) { (entriesByMetric[id] ?: emptyList()).map { it.toPanelEntry() } } },
            now = now,
            goalExprEvaluator = tileEvaluator,
            uidOf = { uids[it.id] },
            others = others,
        )
        fun back(mine: PanelWithMetrics, theirs: com.eumeter.ui.model.PanelWithContent): PanelWithMetrics =
            if (theirs.metricFill.isEmpty() && theirs.tileLook == null && theirs.metricSaturation == mine.metricSaturation && theirs.metricProgress == mine.metricProgress && mine.childPanels.none(::any)) mine
            else mine.copy(
                metricSaturation = theirs.metricSaturation,
                metricProgress = theirs.metricProgress,
                metricFill = theirs.metricFill,
                tileLook = theirs.tileLook,
                childPanels = mine.childPanels.zip(theirs.childPanels).map { (m, t) -> back(m, t) },
            )
        return enriched.zip(looked).map { (m, t) -> back(m, t) }
    }

    /**
     * Every metric of the record in the order they were made, for a tile look
     * that follows one sitting on no tile (ui-core TileOthers). Each is judged
     * only when a look reads it, by this engine, as a tile of its own.
     */
    private suspend fun tileOthers(enrichLoose: (Metric) -> PanelWithMetrics, activeOnly: Boolean): com.eumeter.ui.model.TileOthers {
        val all = (if (activeOnly) metricRepository.observeActive() else metricRepository.observeAll()).first().sortedBy { it.id }
        val byId = all.associateBy { it.id }
        return com.eumeter.ui.model.TileOthers(all.map { it.toPanelMetric() }) { pm -> byId[pm.id]?.let { enrichLoose(it).toPanelWithContent() } }
    }

    /**
     * THE PHONE-USE ROWS THE HOME'S TILES READ, as entries of their metrics.
     *
     * Each tile's metric is asked for by its own key and from where its own
     * period begins (ui-core useReadSince; everything, for one that never
     * resets). Until 2026-12-08 this was every row of the last 8 days whatever
     * the tile: a monthly tile, a rolling 720 h or a never-resetting one showed
     * 8 days as its whole period, and the desktop's figures were another
     * window's. The reason for a window stands (PhoneUseEntity: a few hundred
     * rows a day, and every pass over them is paid for): nothing is read for a
     * key no tile shows, and a tile with a daily or weekly period reads no
     * more than it did. The start is cut to a whole day so the queries are not
     * made again each time the panels are.
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun phoneUseShown(): Flow<List<MetricEntry>> {
        data class Read(val metricId: Long, val kind: String, val pkg: String, val since: Long, val config: String?)
        val day = 86_400_000L
        return panelRepository.observePanelsWithMetrics().map { ps ->
            val now = System.currentTimeMillis()
            ps.flatMap { pwm -> pwm.metrics + pwm.childPanels.flatMap { it.metrics } }.mapNotNull { m ->
                com.eumeter.app.domain.sync.PhoneUseFormat.keyOf(m.config)?.let { k ->
                    Read(m.id, k.kind, k.pkg, com.eumeter.ui.data.useReadSince(m.config, now)?.let { it - Math.floorMod(it, day) } ?: 0L, m.config)
                }
            }.distinct()
        }.distinctUntilChanged().flatMapLatest { reads ->
            if (reads.isEmpty()) kotlinx.coroutines.flow.flowOf(emptyList<MetricEntry>())
            else combine(reads.map { r ->
                phoneUseDao.observeForSince(r.kind, r.pkg, r.since).map { rows -> rows.flatMap { it.asEntries(r.metricId, r.config) } }
            }) { parts -> parts.toList().flatten() }
        }
    }

    operator fun invoke(): Flow<List<PanelWithMetrics>> =
        combine(
            panelRepository.observePanelsWithMetrics(),
            // The LIGHT feed: every live row's numbers, flags and times, but
            // no note/to-do text. The old full feed rebuilt every saved
            // version of every note — megabytes of strings — on each write.
            // PHONE USE: its events live in their own table; a panel showing
            // one of its metrics reads them as that metric's entries, as far
            // back as that tile's own period reaches (phoneUseShown).
            combine(
                metricRepository.observeAllEntriesLite(),
                phoneUseShown(),
                panelRepository.observePanelsWithMetrics(),
            ) { lite, phone, ps ->
                val shown = ps.flatMap { pwm -> pwm.metrics + pwm.childPanels.flatMap { it.metrics } }
                // FAMILY USE (messages-use, weather-use): tiles on the home read their app live (cached a minute),
                // each stream as far back as the longest-reaching of its tiles needs (ui-core useReadSince; it was a
                // fortnight whatever the tile's period, 2026-12-08).
                val readAt = System.currentTimeMillis()
                val familyMetrics = shown.mapNotNull { m -> com.eumeter.app.domain.usecase.FamilyUseLive.keyOf(m.config)?.let { Triple(m.id, it, com.eumeter.ui.data.useReadSince(m.config, readAt) ?: 0L) } }
                val family = if (familyMetrics.isEmpty()) emptyList() else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    familyMetrics.groupBy { it.second.first }.flatMap { (stream, ms) ->
                        val rows = com.eumeter.app.domain.usecase.FamilyUseLive.recent(context, stream, since = ms.minOf { it.third })
                        ms.flatMap { (id, sk, _) -> com.eumeter.app.domain.usecase.FamilyUseLive.entries(stream, rows, sk.second, id) }
                    }
                }
                lite + family + phone
            },
            flow { while (true) { emit(Unit); delay(60_000L) } },
        ) { panels, liteEntries, _ ->
            val now = System.currentTimeMillis()

            val liteByMetric = liteEntries.groupBy { it.metricId }
            // Newest non-summary row per metric. Same-millisecond ties break
            // toward the row written later (the higher id), as the DAO's own
            // getLatestForMetric does — a note save racing a clean-slate
            // reset must not be a coin flip.
            val newestLite = liteByMetric.mapValues { (_, entries) ->
                entries.filter { !it.isSummary }
                    .maxWithOrNull(compareBy<MetricEntry> { it.timestamp }.thenBy { it.id })
            }
            // Only THOSE rows are fetched in full: the text a note tile
            // previews, the note/tags a panel may show. A row deleted between
            // the two reads simply keeps its light shape until the next
            // emission, which the delete itself triggers.
            val fullById = metricRepository
                .getEntriesByIds(newestLite.values.mapNotNull { it?.id })
                .associateBy { it.id }
            val latestByMetric  = newestLite.mapValues { (_, lite) -> lite?.let { fullById[it.id] ?: it } }
            val entriesByMetric = liteByMetric.mapValues { (_, entries) ->
                entries.map { e -> fullById[e.id] ?: e }
            }

            fun enrichPanel(pwm: PanelWithMetrics): PanelWithMetrics {
                val latestEntries = pwm.metrics.associate { metric ->
                    val raw = latestByMetric[metric.id]
                    // The newest USER entry, by instant — the wall-clock period test
                    // is made against this, never against a boundary row.
                    val user = (entriesByMetric[metric.id] ?: emptyList())
                        .filter { !it.isSummary && !it.isReset }
                        .maxWithOrNull(compareBy<MetricEntry> { it.timestamp }.thenBy { it.id })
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
                    val count = if (metric.inputType == Metric.InputType.STRING ||
                                    metric.inputType == Metric.InputType.MULTIPLE_CHOICE ||
                                    metric.inputType == Metric.InputType.SURVEY) {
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
                        Metric.InputType.NUMERIC, Metric.InputType.INTEGER -> when {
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
                                    metric.inputType == Metric.InputType.INTEGER || checkMode == "total")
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
                        Metric.InputType.STRING, Metric.InputType.MULTIPLE_CHOICE,
                        Metric.InputType.SURVEY -> {
                            // satisfactionCount is a minimum threshold: goal met when entry count ≥ required.
                            // required=0 (key absent) means no goal configured → always false.
                            val required = cfg.optInt("satisfactionCount", 0)
                            required > 0 && (goalPeriodCounts[metric.id] ?: 0) >= required
                        }
                        Metric.InputType.BOOLEAN -> {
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
                            Metric.InputType.NUMERIC, Metric.InputType.INTEGER -> when {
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
                                            metric.inputType == Metric.InputType.INTEGER || checkMode == "total")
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
                            Metric.InputType.STRING, Metric.InputType.MULTIPLE_CHOICE,
                            Metric.InputType.SURVEY -> {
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
                            Metric.InputType.BOOLEAN -> {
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

                val enrichedChildren = pwm.childPanels.map { enrichPanel(it) }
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

            val enriched = panels.map { pwm -> enrichPanel(pwm) }
            // What another tile's look may follow (the look editor asks when opened).
            val enrichLoose: (Metric) -> PanelWithMetrics = { m ->
                enrichPanel(PanelWithMetrics(
                    com.eumeter.app.domain.model.Panel(id = -1, gridCol = 0, gridRow = 0), listOf(m), metricPositions = mapOf(m.id to 0),
                ))
            }
            com.eumeter.ui.model.TileChoices.source = {
                val uids = metricRepository.getMetricUids()
                // The tiles in place order, then the record's live metrics that are on no tile.
                com.eumeter.ui.model.tileChoicesOf(
                    enriched.map { it.toPanelWithContent() },
                    metricRepository.observeActive().first().sortedBy { it.id }.map { it.toPanelMetric() },
                ) { uids[it.id] }
            }
            // A metric as it stands now, for the composer's live tile: nothing is
            // converted until a composer asks, and then only that metric's entries.
            com.eumeter.ui.model.TileChoices.live = { id ->
                val uids = metricRepository.getMetricUids()
                val cache = HashMap<Long, List<com.eumeter.ui.model.PanelEntry>>()
                com.eumeter.ui.model.tileLiveOf(
                    enriched.map { it.toPanelWithContent() },
                    { m -> cache.getOrPut(m) { (entriesByMetric[m] ?: emptyList()).map { it.toPanelEntry() } } },
                    tileEvaluator,
                    tileOthers(enrichLoose, activeOnly = false),
                ) { uids[it.id] }(id)
            }
            // The same for a compound tile, by its panel's id.
            com.eumeter.ui.model.TileChoices.livePanel = { id ->
                val uids = metricRepository.getMetricUids()
                val cache = HashMap<Long, List<com.eumeter.ui.model.PanelEntry>>()
                com.eumeter.ui.model.tilePanelLiveOf(
                    enriched.map { it.toPanelWithContent() },
                    { m -> cache.getOrPut(m) { (entriesByMetric[m] ?: emptyList()).map { it.toPanelEntry() } } },
                    tileEvaluator,
                    tileOthers(enrichLoose, activeOnly = false),
                ) { uids[it.id] }(id)
            }
            withTileLooks(enriched, entriesByMetric, now, enrichLoose)
        }
            // REUSE WHAT DID NOT CHANGE. Every emission is compared to the
            // last one twice — by the StateFlow it lands in and by Compose
            // when the grid recomposes — and a data-class compare of 600
            // panels with their latest entries (a standing note's whole
            // text each) ran on the MAIN thread for up to a second after
            // every sync (freeze.log, 2026-10-12). A panel equal to its
            // previous self is replaced by that previous INSTANCE, so the
            // downstream compares are identity hits; the one deep compare
            // happens here, off main.
            .let { flow ->
                var previous: Map<Long, PanelWithMetrics> = emptyMap()
                flow.map { fresh ->
                    val out = fresh.map { p -> previous[p.panel.id]?.takeIf { it == p } ?: p }
                    previous = out.associateBy { it.panel.id }
                    out
                }
            }
            // This transform is the heaviest computation in the app (full
            // entries table grouped + per-metric config parses + goal math),
            // and a combine body runs in its COLLECTOR's context — which was
            // Dispatchers.Main. Every DB write (and the 60s ticker) then
            // saturated the main thread; room exits, which recompose the
            // whole grid at the same moment, froze. Off main, always.
            .flowOn(kotlinx.coroutines.Dispatchers.Default)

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
        allInWindow : List<MetricEntry>,
        target      : Boolean,
        facts       : GoalExprEvaluator.MetricFacts,
        all         : List<MetricEntry>,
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
        entries    : List<MetricEntry>,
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
    private fun goalFactsOf(
        cfg       : JSONObject,
        config    : String?,
        inputType : Metric.InputType,
        entries   : List<MetricEntry>,
        now       : Long,
    ): GoalExprEvaluator.MetricFacts {
        val resetMode = effectiveResetMode(cfg, inputType)
        val holds = effectiveEntrySemantics(cfg, inputType) == "state"
        val anchor = cfg.optString("periodResetAnchor", "04:00")
        val emptyBool: Boolean? = if (inputType == Metric.InputType.BOOLEAN && resetMode == "fixed") {
            val rows = entries.filter { !it.isSummary }
            val raw  = rows.maxByOrNull { it.timestamp }
            val user = rows.filter { !it.isReset }
                .maxWithOrNull(compareBy<MetricEntry> { it.timestamp }.thenBy { it.id })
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
     * - `resetMode: "fixed"` — if a real [MetricEntry.isReset] entry exists and it is
     *   the latest, return it (null values = period not yet started). Otherwise apply the
     *   anchor cutoff and synthesise the reset value when the entry predates the period.
     * - `resetMode: "rolling"` — apply the sliding-window cutoff; return null if the
     *   latest entry is older than the window.
     */
    private fun applyStateMode(
        entry    : MetricEntry?,
        latestUser: MetricEntry?,
        config   : String?,
        inputType: Metric.InputType,
        now      : Long,
        metricId : Long = 0,
    ): MetricEntry? {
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


                if (inputType == Metric.InputType.BOOLEAN)


                    MetricEntry(metricId = metricId, timestamp = 0L, valueBool = false)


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

    private fun PeriodStart.contains(e: MetricEntry) = contains(e.timestamp, e.tzOffsetMin)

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

    // Shared, read-only parse (ConfigCache): this transform reads each
    // metric's config five or six times per emission and never writes to
    // it — effectivePeriodCfg copies before it merges.
    private fun safeCfg(config: String?): JSONObject = com.eumeter.ui.model.ConfigCache.parse(config)
}
