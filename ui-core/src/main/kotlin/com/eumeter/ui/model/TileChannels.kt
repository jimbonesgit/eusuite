package com.eumeter.ui.model

import com.eumeter.ui.time.PeriodStart
import com.eumeter.ui.time.nextAnchorMs
import com.eumeter.ui.time.periodAnchorMs
import org.json.JSONArray
import org.json.JSONObject

/**
 * TILE COLOUR AS SEPARATE CHANNELS (docs/TILE_COLOUR_CHANNELS.md; Jim,
 * 2026-12-04: "enable both saturation and/or fill as separate components one
 * can choose for any metric, according to any criteria").
 *
 * A tile has CHANNELS, the ways it can show a number from 0 to 1:
 *
 *  - saturation: the tile's colour between its incomplete and complete slots;
 *  - fill: the tile body painted from one edge to that fraction (the tile is
 *    the bar; there is no bar widget).
 *
 * and INGREDIENTS ([TileSource]), the numbers worth showing. Any ingredient
 * may drive any channel on any kind of metric, alone or combined; nothing
 * here asks what type the metric is before allowing a pairing.
 *
 * THE UNTOUCHED TILE DOES NOT CHANGE. All of this lives under one key,
 * `tileChannels`, in the metric's config. A metric without the key takes none
 * of these paths: its saturation is the engine's goal saturation exactly as
 * before and it has no fill.
 *
 *   "tileChannels": {
 *     "saturation": { "on": true,  "follow": <source> },
 *     "fill":       { "on": true,  "follow": <source>, "from": "left" }
 *   }
 *
 * A channel that is absent keeps its default (saturation: follows the goal as
 * today; fill: off). Saturation switched off draws the tile in its complete
 * colour steadily, so a fill has a body to be painted in.
 */

// FillFrom, TileFill and TileLook live in PanelModels.kt: the apps that compile that one file alone need them.

/**
 * An ingredient: something about the metric that comes out as a number from
 * 0 to 1. Serialised as `{ "is": "<kind>", … }`. An unknown kind reads as
 * null and the channel falls back to its default, so a record written by a
 * newer version never breaks an older one.
 */
sealed class TileSource {
    // ── About the goal ───────────────────────────────────────────────────────
    /** The goal's progress, as the tile's colour shows it today. */
    object Goal : TileSource()
    /** The goal reached or not: nothing in between. */
    object GoalMet : TileSource()
    /** Any goal expression (GOAL_LOGIC_SPEC.md), evaluated on this metric's entries. */
    data class Expr(val expr: GoalExpr) : TileSource()

    // ── About time ───────────────────────────────────────────────────────────
    /** How much of the metric's period has passed. */
    object PeriodPassed : TileSource()
    /** Full at the last entry, emptying over [hours]. */
    data class Fresh(val hours: Double) : TileSource()

    // ── About the value ──────────────────────────────────────────────────────
    /** The latest value placed between [lo] and [hi]. */
    data class Value(val lo: Double, val hi: Double) : TileSource()
    /** This period's total against [target]. */
    data class Total(val target: Double) : TileSource()
    /** This period's number of entries against [target]. */
    data class Count(val target: Double) : TileSource()

    // ── About activity ───────────────────────────────────────────────────────
    /** Something was logged this period, or not. */
    object Active : TileSource()

    // ── Fixed ────────────────────────────────────────────────────────────────
    object Full : TileSource()

    // ── About another metric ─────────────────────────────────────────────────
    /**
     * Any ingredient, read on ANOTHER metric: "that tile's goal progress",
     * "that reading's freshness". The metric is named by its uid, the one
     * name that is the same on every device (a numeric id is not).
     */
    data class Of(val metricUid: String, val of: TileSource) : TileSource()

    // ── Putting ingredients together ─────────────────────────────────────────
    /** All of them: the weakest decides (as AND does for goals). */
    data class AllOf(val of: List<TileSource>) : TileSource()
    /** Any of them: the strongest decides (as OR does for goals). */
    data class AnyOf(val of: List<TileSource>) : TileSource()
    /** Their average. */
    data class Mean(val of: List<TileSource>) : TileSource()
    /** One scaled by the others (multiplied). */
    data class Times(val of: List<TileSource>) : TileSource()
    /** Turned round: full becomes empty. "Time left" is PeriodPassed turned round. */
    data class Reversed(val of: TileSource) : TileSource()

    fun toJson(): JSONObject = when (this) {
        Goal         -> kind("goal")
        GoalMet      -> kind("met")
        is Expr      -> kind("expr").put("expr", expr.toJson())
        PeriodPassed -> kind("period")
        is Fresh     -> kind("fresh").put("hours", hours)
        is Value     -> kind("value").put("lo", lo).put("hi", hi)
        is Total     -> kind("total").put("target", target)
        is Count     -> kind("count").put("target", target)
        Active       -> kind("active")
        Full         -> kind("full")
        is Of        -> kind("of").put("metric", metricUid).put("of", of.toJson())
        is AllOf     -> kind("all").put("of", list(of))
        is AnyOf     -> kind("any").put("of", list(of))
        is Mean      -> kind("mean").put("of", list(of))
        is Times     -> kind("times").put("of", list(of))
        is Reversed  -> kind("not").put("of", of.toJson())
    }

    /** One plain line for what this ingredient is, as the composer and the settings say it. */
    fun describe(unit: String? = null, nameOf: (String) -> String? = { null }): String {
        fun n(v: Double) = if (v == Math.floor(v) && Math.abs(v) < 1e15) v.toLong().toString() else v.toString()
        val u = unit?.takeIf { it.isNotBlank() }?.let { " $it" } ?: ""
        return when (this) {
            Goal         -> "Goal progress"
            GoalMet      -> "Goal reached"
            is Expr      -> "A goal of its own"
            PeriodPassed -> "Time passed this period"
            is Fresh     -> "Freshness over ${n(hours)} h"
            is Value     -> "Value from ${n(lo)} to ${n(hi)}$u"
            is Total     -> "Total toward ${n(target)}$u"
            is Count     -> "Entries toward ${n(target)}"
            Active       -> "Logged this period"
            Full         -> "Always full"
            // The other metric's unit is not this one's, so none is printed.
            is Of        -> (nameOf(metricUid) ?: "Another tile") + ": " + of.describe(null, nameOf).replaceFirstChar { it.lowercase() }
            is AllOf     -> of.joinToString(" and ") { inner(it, unit, nameOf) }.ifEmpty { "Nothing" }
            is AnyOf     -> of.joinToString(" or ") { inner(it, unit, nameOf) }.ifEmpty { "Nothing" }
            is Mean      -> "Average of " + of.joinToString(", ") { inner(it, unit, nameOf) }
            is Times     -> of.joinToString(" × ") { inner(it, unit, nameOf) }.ifEmpty { "Nothing" }
            is Reversed  -> when (of) {
                PeriodPassed -> "Time left this period"
                is Fresh     -> "Staleness over ${n(of.hours)} h"
                else         -> "Opposite of: " + of.describe(unit, nameOf)
            }
        }
    }

    companion object {
        /** A group inside a group is said in brackets, so "a and (b or c)" cannot be read another way. */
        private fun inner(s: TileSource, unit: String?, nameOf: (String) -> String?): String =
            s.describe(unit, nameOf).let { if (s is AllOf || s is AnyOf || s is Mean || s is Times) "($it)" else it }

        private fun kind(k: String) = JSONObject().put("is", k)
        private fun list(of: List<TileSource>) = JSONArray().also { a -> of.forEach { a.put(it.toJson()) } }
        private fun parseList(j: JSONObject): List<TileSource> {
            val a = j.optJSONArray("of") ?: return emptyList()
            return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let(::fromJson) }
        }

        fun fromJson(j: JSONObject): TileSource? = when (j.optString("is")) {
            "goal"   -> Goal
            "met"    -> GoalMet
            "expr"   -> j.optJSONObject("expr")?.let { GoalExpr.fromJson(it) }?.let { Expr(it) }
            "period" -> PeriodPassed
            "fresh"  -> Fresh(j.optDouble("hours", 24.0).takeIf { it > 0 } ?: 24.0)
            "value"  -> Value(j.optDouble("lo", 0.0), j.optDouble("hi", 10.0))
            "total"  -> Total(j.optDouble("target", 1.0))
            "count"  -> Count(j.optDouble("target", 1.0))
            "active" -> Active
            "full"   -> Full
            "of"     -> j.optString("metric").takeIf { it.isNotBlank() }?.let { uid ->
                j.optJSONObject("of")?.let(::fromJson)?.let { Of(uid, it) }
            }
            "all"    -> AllOf(parseList(j))
            "any"    -> AnyOf(parseList(j))
            "mean"   -> Mean(parseList(j))
            "times"  -> Times(parseList(j))
            "not"    -> j.optJSONObject("of")?.let(::fromJson)?.let { Reversed(it) }
            else     -> null
        }
    }
}

/** One channel's setting: on or off, what it follows, and (for a fill) from which edge. */
data class TileChannel(
    val on: Boolean = true,
    val follow: TileSource = TileSource.Goal,
    val from: FillFrom = FillFrom.LEFT,
) {
    fun toJson(withFrom: Boolean): JSONObject = JSONObject().put("on", on).put("follow", follow.toJson())
        .also { if (withFrom) it.put("from", from.key) }

    companion object {
        fun fromJson(j: JSONObject): TileChannel = TileChannel(
            on     = j.optBoolean("on", true),
            follow = j.optJSONObject("follow")?.let { TileSource.fromJson(it) } ?: TileSource.Goal,
            from   = FillFrom.of(j.optString("from", "")),
        )
    }
}

/**
 * A metric's channels as the person set them. Null members are channels left
 * at their default. [DEFAULT] (both null) is today's tile and is never written.
 */
data class TileChannels(
    val saturation: TileChannel? = null,
    val fill: TileChannel? = null,
) {
    /** Nothing differs from an untouched tile. */
    val isDefault: Boolean
        get() = (saturation == null || saturation == TileChannel()) && (fill == null || !fill.on)

    fun toJson(): JSONObject = JSONObject().also { j ->
        saturation?.let { j.put("saturation", it.toJson(withFrom = false)) }
        fill?.let { j.put("fill", it.toJson(withFrom = true)) }
    }

    companion object {
        const val KEY = "tileChannels"
        val DEFAULT = TileChannels()

        fun fromJson(j: JSONObject?): TileChannels = if (j == null) DEFAULT else TileChannels(
            saturation = j.optJSONObject("saturation")?.let { TileChannel.fromJson(it) },
            fill       = j.optJSONObject("fill")?.let { TileChannel.fromJson(it) },
        )

        /** The channels in a metric's config; [DEFAULT] when it has none. */
        fun of(config: String?): TileChannels =
            fromJson(ConfigCache.parse(config).optJSONObject(KEY))

        /**
         * [config] with [channels] written into it. Default channels REMOVE
         * the key, so a tile put back to how it was is byte-for-byte a tile
         * that was never touched.
         */
        fun write(config: String?, channels: TileChannels): String {
            val j = try { JSONObject(config?.takeIf { it.isNotBlank() } ?: "{}") } catch (_: Exception) { JSONObject() }
            if (channels.isDefault) j.remove(KEY) else j.put(KEY, channels.toJson())
            return j.toString()
        }

        /** Whether any of [channels]' ingredients moves with the clock alone (so the tile needs a slow redraw). */
        fun movesWithTime(channels: TileChannels): Boolean {
            fun t(s: TileSource): Boolean = when (s) {
                TileSource.PeriodPassed, is TileSource.Fresh -> true
                is TileSource.AllOf -> s.of.any(::t)
                is TileSource.AnyOf -> s.of.any(::t)
                is TileSource.Mean -> s.of.any(::t)
                is TileSource.Times -> s.of.any(::t)
                is TileSource.Reversed -> t(s.of)
                is TileSource.Of -> t(s.of)
                else -> false
            }
            return listOfNotNull(channels.saturation, channels.fill).any { it.on && t(it.follow) }
        }

        /** The uids of every other metric [channels] reads something on, however deep. */
        fun followed(channels: TileChannels, into: MutableSet<String>) {
            fun t(s: TileSource) {
                when (s) {
                    is TileSource.Of -> { into += s.metricUid; t(s.of) }
                    is TileSource.AllOf -> s.of.forEach(::t)
                    is TileSource.AnyOf -> s.of.forEach(::t)
                    is TileSource.Mean -> s.of.forEach(::t)
                    is TileSource.Times -> s.of.forEach(::t)
                    is TileSource.Reversed -> t(s.of)
                    else -> Unit
                }
            }
            listOfNotNull(channels.saturation, channels.fill).forEach { if (it.on) t(it.follow) }
        }
    }
}

/**
 * What the engine already knows about the metric's goal, handed to the
 * channels so "goal progress" here is the same number the tile shows today,
 * dim state and all, on both platforms' engines.
 */
data class TileGoalBase(
    /** Render-ready goal saturation (a COLOUR: dimmed when met but not yet done this period); null when the metric has no goal. */
    val saturation: Float?,
    val met: Boolean,
    val activeThisPeriod: Boolean,
    /**
     * The goal's progress as it is, without the dim. "Goal progress" as an
     * ingredient is this number wherever it is drawn as a length or printed;
     * only the colour channel reads the dimmed one (2026-12-08: a met goal's
     * bar stood at 85% and the editor said "Now at 85%").
     */
    val progress: Float? = saturation,
)

/**
 * EVERY METRIC THE TILES CAN SEE, for an ingredient read on another metric
 * ([TileSource.Of]). Built once per pass from what the engine has already
 * worked out, so "that tile's goal progress" is the number that tile shows.
 */
class TileWorld(
    val metricOfUid: (String) -> PanelMetric?,
    val entriesOf: (Long) -> List<PanelEntry>,
    val baseOf: (Long) -> TileGoalBase?,
)

/**
 * THE METRICS OF THE RECORD THAT SIT ON NO TILE, for a look that follows one
 * of them. The engine that knows how a metric's goal is judged hands over
 * [enrich] (the metric as a one-tile panel, enriched as any tile is), and it
 * is only called for a metric some look actually reads, once per pass.
 */
class TileOthers(
    val metrics: List<PanelMetric>,
    val enrich: (PanelMetric) -> PanelWithContent?,
)


/**
 * The channel values for [metric] now, or null when it has no channel
 * settings (the common case, decided by one cached lookup).
 *
 * [entries] is the metric's whole history, any order.
 */
fun tileLook(
    metric: PanelMetric,
    entries: List<PanelEntry>,
    base: TileGoalBase,
    now: Long,
    goalExprEvaluator: GoalExprEvaluator = GoalExprEvaluator(),
    world: TileWorld? = null,
): TileLook? {
    val cfg = ConfigCache.parse(metric.config)
    val raw = cfg.optJSONObject(TileChannels.KEY) ?: return null
    val channels = TileChannels.fromJson(raw)
    if (channels.saturation == null && channels.fill == null) return null
    return lookOf(channels, TileEval(metric, cfg, entries, base, now, goalExprEvaluator, world))
}

private fun lookOf(channels: TileChannels, eval: TileEval): TileLook? {
    val saturation: Float? = channels.saturation?.let { ch ->
        when {
            // Off: the tile keeps its own (complete) colour steadily.
            !ch.on -> 1f
            // Following the goal is the engine's own value, "no goal" included
            // (the tile's activity colour), so this setting is exactly today.
            ch.follow == TileSource.Goal -> null
            else -> eval.of(ch.follow, colour = true)
        }
    }
    val fill = channels.fill?.takeIf { it.on }?.let { TileFill(eval.of(it.follow), it.from) }
    if (saturation == null && fill == null) return null
    // The colour's level without the dim, where the dim changed it: the figure an information tile prints.
    val progress = channels.saturation?.takeIf { it.on && it.follow != TileSource.Goal }
        ?.let { eval.of(it.follow) }?.takeIf { it != saturation }
    return TileLook(saturation = saturation, fill = fill, progress = progress)
}

private class TileEval(
    val metric: PanelMetric,
    val cfg: JSONObject,
    val entries: List<PanelEntry>,
    val base: TileGoalBase,
    val now: Long,
    val evaluator: GoalExprEvaluator,
    val world: TileWorld? = null,
) {
    private val user: List<PanelEntry> by lazy { entries.filter { !it.isSummary && !it.isReset } }
    private val latest: PanelEntry? by lazy { user.maxWithOrNull(compareBy<PanelEntry> { it.timestamp }.thenBy { it.id }) }
    private val period: PeriodStart by lazy { tilePeriodStart(cfg, now) }
    private val inPeriod: List<PanelEntry> by lazy { user.filter { period.contains(it.timestamp, it.tzOffsetMin) } }

    /**
     * What the ingredient reads now. [colour] is said only by the colour
     * channel: there "goal progress" keeps the goal's dim, as the tile's own
     * colour does; everywhere else (the bar, a printed figure) it is the
     * progress itself (2026-12-08).
     */
    fun of(s: TileSource, colour: Boolean = false): Float = when (s) {
        TileSource.Goal         -> (if (colour) base.saturation else base.progress) ?: if (base.activeThisPeriod) 1f else 0f
        TileSource.GoalMet      -> if (base.met) 1f else 0f
        is TileSource.Expr      -> expr(s.expr)
        TileSource.PeriodPassed -> periodPassed()
        is TileSource.Fresh     -> latest?.let { 1f - ((now - it.timestamp) / (s.hours * 3_600_000.0)).toFloat() } ?: 0f
        is TileSource.Value     -> value(s.lo, s.hi)
        is TileSource.Total     -> ratio(inPeriod.sumOf { it.valueNumeric ?: it.valueInt?.toDouble() ?: 0.0 }, s.target)
        is TileSource.Count     -> ratio(inPeriod.size.toDouble(), s.target)
        TileSource.Active       -> if (inPeriod.isNotEmpty()) 1f else 0f
        TileSource.Full         -> 1f
        is TileSource.Of        -> other(s, colour)
        is TileSource.AllOf     -> s.of.minOfOrNull { of(it, colour) } ?: 0f
        is TileSource.AnyOf     -> s.of.maxOfOrNull { of(it, colour) } ?: 0f
        is TileSource.Mean      -> if (s.of.isEmpty()) 0f else s.of.sumOf { of(it, colour).toDouble() }.toFloat() / s.of.size
        is TileSource.Times     -> if (s.of.isEmpty()) 0f else s.of.fold(1f) { acc, x -> acc * of(x, colour) }
        is TileSource.Reversed  -> 1f - of(s.of, colour)
    }.let { if (it.isNaN()) 0f else it.coerceIn(0f, 1f) }

    /**
     * The ingredient read on the other metric, with that metric's own
     * config, entries and goal. A metric this device cannot see (not on any
     * tile here, deleted) reads as empty rather than guessed.
     */
    private fun other(s: TileSource.Of, colour: Boolean): Float {
        val w = world ?: return 0f
        val m = w.metricOfUid(s.metricUid) ?: return 0f
        val base = w.baseOf(m.id) ?: TileGoalBase(null, met = false, activeThisPeriod = false)
        return TileEval(m, ConfigCache.parse(m.config), w.entriesOf(m.id), base, now, evaluator, w).of(s.of, colour)
    }

    private fun ratio(v: Double, target: Double): Float =
        if (target == 0.0) 0f else (v / target).toFloat()

    /** The latest value still standing in the current period, between lo and hi. Yes/no reads as hi/lo; text as present/absent. */
    private fun value(lo: Double, hi: Double): Float {
        val e = latest?.takeIf { isEntryInCurrentPeriod(metric.config, metric.inputType, it.timestamp, now, it.tzOffsetMin) }
            ?: return 0f
        val v = e.valueNumeric ?: e.valueInt?.toDouble()
        return when {
            v != null -> if (hi == lo) (if (v >= hi) 1f else 0f) else ((v - lo) / (hi - lo)).toFloat()
            e.valueBool != null -> if (e.valueBool) 1f else 0f
            else -> if (e.valueText.isNullOrBlank()) 0f else 1f
        }
    }

    /**
     * How far through the period now is. A fixed reset runs from its last
     * anchor to its next; a rolling window has no start of its own, so it is
     * measured from the last entry; a metric that never resets is measured
     * over the record's day (its day-change time; "04:00" was written here
     * whatever the record said, until 2026-12-07).
     */
    private fun periodPassed(): Float {
        val mode = cfg.optString("resetMode", "").ifEmpty { cfg.optString("periodMode", "fixed") }
        return when (mode) {
            "fixed", "none", "never" -> {
                val anchor = if (mode == "fixed") cfg.optString("periodResetAnchor", "04:00") else com.eumeter.ui.time.DayStart.anchor
                val start = periodAnchorMs(anchor, now)
                val end = nextAnchorMs(anchor, now) ?: (start + 86_400_000L)
                if (end <= start) 0f else ((now - start).toDouble() / (end - start)).toFloat()
            }
            else -> {
                val windowMs = cfg.optDouble("periodHours", 24.0) * 3_600_000.0
                latest?.let { ((now - it.timestamp) / windowMs).toFloat() } ?: 1f
            }
        }
    }

    private fun expr(expr: GoalExpr): Float {
        val reset = when (effectiveResetMode(cfg, metric.inputType)) {
            "fixed" -> PeriodStart.fixed(cfg.optString("periodResetAnchor", "04:00"), now)
            "rolling" -> period
            else -> PeriodStart(0L, byWallClock = false)
        }
        val window = tileGoalPeriodStart(cfg, now)
        val ctx = GoalExprEvaluator.EvalContext(
            now = now,
            ownerResetStart = reset.cutoff,
            defaultWindowMs = now - window.cutoff,
            ownerResetByWallClock = reset.byWallClock,
            defaultWindowByWallClock = window.byWallClock,
            // The metric's own facts and the record's day and week, as the
            // engine gives them to the goal itself (2026-12-07).
            owner = goalFactsOf(cfg, metric.config, metric.inputType, entries, now),
            dayStartMinute = com.eumeter.ui.time.DayStart.minuteOfDay,
            weekStart = com.eumeter.ui.time.DayStart.weekStart,
        )
        return evaluator.evaluate(expr, entries, ctx).saturation
    }
}

/** Where the metric's current period starts: the engine's own rule (PanelValueEngine.periodStart). */
internal fun tilePeriodStart(cfg: JSONObject, now: Long): PeriodStart {
    val mode = cfg.optString("resetMode", "").ifEmpty { cfg.optString("periodMode", "fixed") }
    return when (mode) {
        "fixed" -> PeriodStart.fixed(cfg.optString("periodResetAnchor", "04:00"), now)
        "none", "never" -> PeriodStart(0L, byWallClock = false)
        else -> PeriodStart.rolling((cfg.optDouble("periodHours", 24.0) * 3_600_000.0).toLong(), now)
    }
}

/** Where the goal window starts: the engine's own rule (PanelValueEngine.goalPeriodStart). */
internal fun tileGoalPeriodStart(cfg: JSONObject, now: Long): PeriodStart =
    when (cfg.optString("goalPeriodMode", "same")) {
        "rolling" -> PeriodStart.rolling(
            (cfg.optDouble("goalPeriodHours", cfg.optDouble("periodHours", 24.0)) * 3_600_000.0).toLong(), now)
        "fixed" -> PeriodStart.fixed(
            cfg.optString("goalPeriodAnchor", cfg.optString("periodResetAnchor", "04:00")), now)
        else -> tilePeriodStart(cfg, now)
    }

// ── A compound tile's own look ───────────────────────────────────────────────

/**
 * A COMPOUND TILE AS SOMETHING THE INGREDIENTS CAN BE READ ON. Its channels
 * are stored under the same key, `tileChannels`, in the panel's displayConfig
 * (beside `panelGoalExpr`), and every ingredient means on it what it means on
 * a metric, taken over everything the tile holds:
 *
 *  - goal progress / goal reached: the tile's own goal (its built goal when
 *    it has one, else its rule), the numbers its face is drawn from today;
 *  - logged this period: the tile's own "active this period";
 *  - freshness, the latest value, totals and entry counts: the entries of
 *    every metric it holds (and of the tiles inside it), read together, over
 *    the period in the tile's own config (the day when it sets none);
 *  - another metric (one member's progress included): [TileSource.Of].
 *
 * The stand-in metric below is never shown, stored or logged to.
 */
private fun panelAsMetric(p: PanelWithContent): PanelMetric =
    PanelMetric(id = Long.MIN_VALUE, name = "", inputType = PanelInputType.NUMERIC, config = p.panel.displayConfig)

private fun panelBase(p: PanelWithContent): TileGoalBase {
    val goal = com.eumeter.ui.goal.GoalNow.read(p)
    // The progress without the dim (2026-12-08): a built goal gives it beside its dim; a rule's is the
    // members' colours put together, so a rule that is met with a dimmed member reads as what it is, met.
    val progress = p.panelGoalResult?.saturation
        ?: if (goal.met && goal.saturation < 1f && p.metricProgress.isNotEmpty()) 1f else goal.saturation
    return TileGoalBase(saturation = goal.saturation, met = goal.met, activeThisPeriod = p.compoundActiveThisPeriod, progress = progress)
}

private fun panelEntries(p: PanelWithContent, entriesOf: (Long) -> List<PanelEntry>): List<PanelEntry> =
    p.allMetricIds().flatMap(entriesOf)

/** Whether [p] carries a look of its own (a compound tile whose person set one). */
private fun hasOwnLook(p: PanelWithContent): Boolean = p.panel.displayConfig.contains(TileChannels.KEY)

/**
 * The channel values for the compound tile [p] now, or null when it has no
 * channel settings: its face is then drawn exactly as it always was.
 */
fun tilePanelLook(
    p: PanelWithContent,
    entriesOf: (Long) -> List<PanelEntry>,
    now: Long,
    goalExprEvaluator: GoalExprEvaluator = GoalExprEvaluator(),
    world: TileWorld? = null,
): TileLook? {
    if (!hasOwnLook(p)) return null
    val cfg = ConfigCache.parse(p.panel.displayConfig)
    val raw = cfg.optJSONObject(TileChannels.KEY) ?: return null
    val channels = TileChannels.fromJson(raw)
    if (channels.saturation == null && channels.fill == null) return null
    return lookOf(channels, TileEval(panelAsMetric(p), cfg, panelEntries(p, entriesOf), panelBase(p), now, goalExprEvaluator, world))
}

/**
 * Every metric the looks can read, by id and by uid, with its goal as the
 * engine left it: those on the tiles, and (asked for one at a time, only when
 * a look reads it) those of the record that sit on no tile.
 */
private class TileIndex(
    panels: List<PanelWithContent>,
    val entriesOf: (Long) -> List<PanelEntry>,
    uidOf: (PanelMetric) -> String?,
    others: TileOthers?,
) {
    val metrics = HashMap<Long, PanelMetric>()
    val bases = HashMap<Long, TileGoalBase>()
    val panelsById = HashMap<Long, PanelWithContent>()

    private fun take(p: PanelWithContent) {
        panelsById[p.panel.id] = p
        p.metrics.forEach { m ->
            metrics[m.id] = m
            bases[m.id] = TileGoalBase(
                saturation = p.metricSaturation[m.id],
                met = p.metricSatisfied[m.id] == true,
                activeThisPeriod = p.metricActiveThisPeriod[m.id] == true,
                progress = p.progressOf(m.id),
            )
        }
        p.childPanels.forEach(::take)
    }

    init { panels.forEach(::take) }

    private val byUid: Map<String, PanelMetric> by lazy {
        HashMap<String, PanelMetric>().also { out -> metrics.values.forEach { m -> uidOf(m)?.let { out[it] = m } } }
    }
    private val othersByUid: Map<String, PanelMetric> by lazy {
        HashMap<String, PanelMetric>().also { out -> others?.metrics?.forEach { m -> uidOf(m)?.let { out[it] = m } } }
    }
    private val otherBases = HashMap<Long, TileGoalBase?>()

    val world = TileWorld(
        // A metric on a tile is read as its tile shows it; one on no tile is read from the record.
        metricOfUid = { byUid[it] ?: othersByUid[it] },
        entriesOf = entriesOf,
        baseOf = { id ->
            bases[id] ?: otherBases.getOrPut(id) {
                val m = others?.metrics?.firstOrNull { it.id == id } ?: return@getOrPut null
                val p = runCatching { others.enrich(m) }.getOrNull() ?: return@getOrPut null
                TileGoalBase(p.metricSaturation[id], p.metricSatisfied[id] == true, p.metricActiveThisPeriod[id] == true, p.progressOf(id))
            }
        },
    )
}

/**
 * THE LOOKS OF EVERY TILE, applied to panels the engine has enriched.
 *
 * A second pass on purpose: an ingredient may be read on another metric, so
 * every metric's goal must be known before any look is worked out. Only
 * metrics (and compound tiles) that carry `tileChannels` are touched; with
 * none, the list comes back as it went in.
 *
 * [uidOf] names a metric portably where [PanelMetric.uid] is not filled in
 * (the phone, whose metrics carry Room ids). [others] are the record's
 * metrics that sit on no tile, for a look that follows one of them.
 */
fun applyTileLooks(
    panels: List<PanelWithContent>,
    entriesOf: (Long) -> List<PanelEntry>,
    now: Long,
    goalExprEvaluator: GoalExprEvaluator = GoalExprEvaluator(),
    uidOf: (PanelMetric) -> String? = { it.uid },
    others: TileOthers? = null,
): List<PanelWithContent> {
    fun any(p: PanelWithContent): Boolean =
        hasOwnLook(p) || p.metrics.any { it.config?.contains(TileChannels.KEY) == true } || p.childPanels.any(::any)
    if (panels.none(::any)) return panels

    val index = TileIndex(panels, entriesOf, uidOf, others)
    val bases = index.bases
    val world = index.world

    fun apply(p: PanelWithContent): PanelWithContent {
        val children = if (p.childPanels.any(::any)) p.childPanels.map(::apply) else p.childPanels
        var saturation: MutableMap<Long, Float>? = null
        var progress: MutableMap<Long, Float>? = null
        var fills: MutableMap<Long, TileFill>? = null
        p.metrics.forEach { m ->
            if (m.config?.contains(TileChannels.KEY) != true) return@forEach
            val base = bases[m.id] ?: return@forEach
            val look = tileLook(m, entriesOf(m.id), base, now, goalExprEvaluator, world) ?: return@forEach
            look.saturation?.let { v ->
                (saturation ?: p.metricSaturation.toMutableMap().also { saturation = it })[m.id] = v
                // The colour is now the look's, so the figure beside it is the look's too: the goal's own no longer applies.
                val pr = progress ?: p.metricProgress.toMutableMap().also { progress = it }
                if (look.progress != null) pr[m.id] = look.progress else pr.remove(m.id)
            }
            look.fill?.let { v -> (fills ?: HashMap<Long, TileFill>().also { fills = it })[m.id] = v }
        }
        // The compound tile's own look, from the goal's numbers (never from its members' looks).
        val own = tilePanelLook(p, entriesOf, now, goalExprEvaluator, world)
        if (saturation == null && fills == null && own == null && children === p.childPanels) return p
        return p.copy(
            metricSaturation = saturation ?: p.metricSaturation,
            metricProgress = progress ?: p.metricProgress,
            metricFill = fills ?: p.metricFill,
            tileLook = own,
            childPanels = children,
        )
    }
    return panels.map(::apply)
}

/**
 * Whether some look of [panels] follows a metric that is on none of them: the
 * engine then has the record's other metrics to hand over ([TileOthers]). It
 * is asked first so the usual pass loads nothing.
 */
fun tilesFollowOffTile(panels: List<PanelWithContent>, uidOf: (PanelMetric) -> String? = { it.uid }): Boolean {
    val followed = HashSet<String>()
    val onTile = HashSet<String>()
    fun take(p: PanelWithContent) {
        if (hasOwnLook(p)) TileChannels.followed(TileChannels.of(p.panel.displayConfig), followed)
        p.metrics.forEach { m ->
            uidOf(m)?.let { onTile += it }
            if (m.config?.contains(TileChannels.KEY) == true) TileChannels.followed(TileChannels.of(m.config), followed)
        }
        p.childPanels.forEach(::take)
    }
    panels.forEach(::take)
    return followed.any { it !in onTile }
}

// ── A tile's ingredients as they stand now (the composer's live tile) ────────

/**
 * ONE METRIC'S INGREDIENTS, WITH ITS REAL ENTRIES, for the composer: what
 * any ingredient reads right now, and what a set of channels not yet saved
 * would draw. Made by [tileLiveOf] from the engine's last pass, so the
 * numbers are the ones the home shows.
 */
class TileLive internal constructor(
    private val metric: PanelMetric,
    private val entries: List<PanelEntry>,
    private val base: TileGoalBase,
    private val evaluator: GoalExprEvaluator,
    private val world: TileWorld?,
) {
    /** The latest entry's value in plain words, for the tile's face; null when there is none. */
    val latestWords: String? by lazy {
        val e = entries.filter { !it.isSummary && !it.isReset }.maxWithOrNull(compareBy<PanelEntry> { it.timestamp }.thenBy { it.id })
        when {
            e == null -> null
            metric.inputType == PanelInputType.REMINDER -> com.eumeter.ui.reminder.reminderRowText(e.valueText, e.valueInt, e.note)
            e.valueNumeric != null -> e.valueNumeric.let { v -> if (v == Math.floor(v) && Math.abs(v) < 1e15) v.toLong().toString() else v.toString() }
            e.valueInt != null -> e.valueInt.toString()
            e.valueBool != null -> if (e.valueBool) "Yes" else "No"
            else -> e.valueText?.takeIf { it.isNotBlank() }?.lineSequence()?.firstOrNull()?.take(40)
        }
    }

    /** Reads any ingredient at [now]. */
    fun reader(now: Long): (TileSource) -> Float {
        val eval = TileEval(metric, ConfigCache.parse(metric.config), entries, base, now, evaluator, world)
        return { eval.of(it) }
    }

    /** What [channels] would draw at [now]: the colour's level (always a number here) and the bar, if on. */
    fun look(channels: TileChannels, now: Long): TileLook {
        val eval = TileEval(metric, ConfigCache.parse(metric.config), entries, base, now, evaluator, world)
        val read: (TileSource) -> Float = { eval.of(it) }
        val colour: (TileSource) -> Float = { eval.of(it, colour = true) }
        val sat = channels.saturation
        val saturation = when {
            sat != null && !sat.on -> 1f
            sat == null || sat.follow == TileSource.Goal -> base.saturation ?: 1f
            else -> colour(sat.follow)
        }
        return TileLook(saturation, channels.fill?.takeIf { it.on }?.let { TileFill(read(it.follow), it.from) })
    }
}

/**
 * A way to ask for any metric's [TileLive], over panels the engine has
 * enriched but NOT yet given their looks (so "goal progress" is the goal's).
 * Nothing is worked out until it is asked.
 */
fun tileLiveOf(
    panels: List<PanelWithContent>,
    entriesOf: (Long) -> List<PanelEntry>,
    goalExprEvaluator: GoalExprEvaluator = GoalExprEvaluator(),
    others: TileOthers? = null,
    uidOf: (PanelMetric) -> String? = { it.uid },
): (Long) -> TileLive? {
    val index by lazy { TileIndex(panels, entriesOf, uidOf, others) }
    return { id ->
        index.metrics[id]?.let { m ->
            TileLive(m, entriesOf(id), index.bases[id] ?: TileGoalBase(null, false, false), goalExprEvaluator, index.world)
        }
    }
}

/** The same for a compound tile, asked by its panel's id: its own goal, and the entries of everything it holds. */
fun tilePanelLiveOf(
    panels: List<PanelWithContent>,
    entriesOf: (Long) -> List<PanelEntry>,
    goalExprEvaluator: GoalExprEvaluator = GoalExprEvaluator(),
    others: TileOthers? = null,
    uidOf: (PanelMetric) -> String? = { it.uid },
): (Long) -> TileLive? {
    val index by lazy { TileIndex(panels, entriesOf, uidOf, others) }
    return { id ->
        index.panelsById[id]?.let { p ->
            TileLive(panelAsMetric(p), panelEntries(p, entriesOf), panelBase(p), goalExprEvaluator, index.world)
        }
    }
}

// ── Other tiles, as ingredients ──────────────────────────────────────────────

/**
 * A metric another tile's look may follow: its portable uid, its name, and
 * where it sits. [onTile] false = a metric of the record that is on no tile
 * of the home being shown.
 */
data class TileChoice(
    val uid: String,
    val name: String,
    val place: String,
    val onTile: Boolean = true,
    /** What it is where that is not a plain metric: "Note" or "To-do list"; blank otherwise. */
    val what: String = "",
    /** What of it a look follows when it is first picked ([tileChoiceFirst]); changed after choosing, as ever. */
    val first: TileSource = TileSource.Goal,
)

/** How many hours a note takes to go from just edited to empty, when a look first follows it. */
const val NOTE_FRESH_HOURS = 24.0

/**
 * What a look follows of [m] when it is first picked. A standing note has
 * versions, not values: what a channel can read of it is how lately it was
 * edited (full at an edit, emptying over a day), so that is where it starts.
 * A to-do list has progress, and everything else a goal: their goal.
 */
fun tileChoiceFirst(m: PanelMetric): TileSource =
    if (m.inputType == PanelInputType.NOTE) TileSource.Fresh(NOTE_FRESH_HOURS) else TileSource.Goal

private fun tileChoiceWhat(m: PanelMetric): String = when (m.inputType) {
    PanelInputType.NOTE -> "Note"
    PanelInputType.TODO -> "To-do list"
    else -> ""
}

/**
 * The metrics a look may follow. First those on the tiles of the home being
 * shown, IN PLACE ORDER (home before cabinets, then page, row, column; never
 * by name); then the record's metrics that are on no tile, in the record's
 * own order (as the host hands them over; never sorted by name here). Each app's engine leaves its latest here; the look editor asks
 * when it is opened.
 */
object TileChoices {
    @Volatile var source: (suspend () -> List<TileChoice>)? = null

    /** A metric (by its id on this device) as it stands now, for the composer's live tile; null = not on a tile here. */
    @Volatile var live: (suspend (Long) -> TileLive?)? = null

    /** A compound tile (by its panel's id on this device) as it stands now, for the composer's live tile. */
    @Volatile var livePanel: (suspend (Long) -> TileLive?)? = null
}

/** Where the "not on a tile" choices are said to be. */
const val TILE_PLACE_NONE = "Not on a tile"

fun tileChoicesOf(
    panels: List<PanelWithContent>,
    /** Every metric of the record; those already on a tile are skipped here, and so are archived ones and tiles that record nothing. */
    others: List<PanelMetric> = emptyList(),
    uidOf: (PanelMetric) -> String? = { it.uid },
): List<TileChoice> {
    val out = ArrayList<TileChoice>()
    val seen = HashSet<String>()
    fun follows(m: PanelMetric) =
        m.inputType != PanelInputType.SPACER && m.inputType != PanelInputType.WIDGET && m.inputType != PanelInputType.ROOM
    fun take(p: PanelWithContent, place: String) {
        p.metrics.forEach { m ->
            if (!follows(m)) return@forEach
            val uid = uidOf(m)?.takeIf { it.isNotBlank() } ?: return@forEach
            if (seen.add(uid)) out += TileChoice(uid, m.name, place, what = tileChoiceWhat(m), first = tileChoiceFirst(m))
        }
        p.childPanels.forEach { take(it, place) }
    }
    panels.sortedWith(compareBy({ if (it.panel.drawerUid == null) 0 else 1 }, { it.panel.drawerUid ?: "" }, { it.panel.gridPage }, { it.panel.gridRow }, { it.panel.gridCol }))
        .forEach { p -> take(p, if (p.panel.drawerUid == null) "Page ${p.panel.gridPage + 1}" else "In a cabinet") }
    // Standing notes and to-do lists are offered too (Jim, 2026-12-07), AFTER the metrics, each run in the
    // record's own order: a vault of notes then never buries the metrics, and the group's search finds either.
    val loose = others.filter { follows(it) && !it.isArchived }
    (loose.filter { !it.inputType.isNoteLike } + loose.filter { it.inputType.isNoteLike }).forEach { m ->
        val uid = uidOf(m)?.takeIf { it.isNotBlank() } ?: return@forEach
        if (seen.add(uid)) out += TileChoice(uid, m.name, TILE_PLACE_NONE, onTile = false, what = tileChoiceWhat(m), first = tileChoiceFirst(m))
    }
    return out
}

/** Whether any tile of [panels] has a look that moves with the clock alone. */
fun tilesMoveWithTime(panels: List<PanelWithContent>): Boolean = panels.any { p ->
    (hasOwnLook(p) && TileChannels.movesWithTime(TileChannels.of(p.panel.displayConfig))) ||
        p.metrics.any { m -> m.config?.contains(TileChannels.KEY) == true && TileChannels.movesWithTime(TileChannels.of(m.config)) } ||
        tilesMoveWithTime(p.childPanels)
}

/**
 * A FILL AS A STRIP OF CELLS, for a surface that cannot draw a rectangle to a
 * fraction (the Android home-screen widget paints a small picture stretched
 * over the tile's body). [n] cells along the way the fill grows; true = the
 * filled part. Left and top start at cell 0, right and bottom end at the last.
 */
fun tileFillStrip(fill: TileFill, n: Int = 400): BooleanArray {
    val f = fill.fraction.let { if (it.isNaN()) 0f else it.coerceIn(0f, 1f) }
    val filled = Math.round(f * n)
    val fromStart = fill.from == FillFrom.LEFT || fill.from == FillFrom.TOP
    return BooleanArray(n) { i -> if (fromStart) i < filled else i >= n - filled }
}

/** Whether a fill grows across (left, right) and not up or down. */
val FillFrom.isHorizontal: Boolean get() = this == FillFrom.LEFT || this == FillFrom.RIGHT
