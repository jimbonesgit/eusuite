package com.eumeter.ui.goal

import com.eumeter.ui.model.GoalExpr
import com.eumeter.ui.model.GoalPeriod
import com.eumeter.ui.model.GoalResult
import com.eumeter.ui.model.PanelBox
import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.model.PanelWithContent
import com.eumeter.ui.model.SatRule
import com.eumeter.ui.model.SubPeriodUnit
import com.eumeter.ui.model.effectiveResetMode
import com.eumeter.ui.model.enrichPanels
import com.eumeter.ui.util.label
import org.json.JSONObject

/*
 * GOALS AS THE RECORD HOLDS THEM, read for the builder and for Manage goals.
 *
 * A metric has a SIMPLE goal (the keys its settings have always written)
 * or a BUILT one (`goalExpr`, which the engine prefers when it is there).
 * A compound tile has its RULE (all / any / custom over its metrics' goals)
 * or a built goal of its own (`panelGoalExpr`). Everything here is pure:
 * config text in; words, trees and results out. "Met right now" is never
 * worked out a second time: it is asked of the same engine that colours
 * the tiles (model/PanelValueEngine).
 */

const val GOAL_KEY = "goalExpr"
const val PANEL_GOAL_KEY = "panelGoalExpr"

/** The kinds of metric a goal can be built for: those whose entries the engine can judge. */
fun goalBuilderApplies(type: PanelInputType): Boolean = when (type) {
    PanelInputType.BOOLEAN, PanelInputType.NUMERIC, PanelInputType.INTEGER, PanelInputType.DURATION,
    PanelInputType.STRING, PanelInputType.MULTIPLE_CHOICE, PanelInputType.SURVEY -> true
    else -> false
}

private fun cfgOf(config: String?): JSONObject = runCatching { JSONObject(config?.ifBlank { "{}" } ?: "{}") }.getOrDefault(JSONObject())

/** The stored built goal of a config (metric: [GOAL_KEY]; tile: [PANEL_GOAL_KEY]), as text; null when there is none. */
fun storedGoalJson(config: String?, key: String = GOAL_KEY): String? = cfgOf(config).optJSONObject(key)?.toString()

/** [config] with its built goal set to [expr], or taken out when null; every other key as it was. */
fun withStoredGoal(config: String?, expr: GoalExpr?, key: String = GOAL_KEY): String {
    val cfg = cfgOf(config)
    if (expr == null) cfg.remove(key) else cfg.put(key, expr.toJson())
    return cfg.toString()
}

/** A metric as the builder knows it. */
fun goalInfoOf(m: PanelMetric): GoalMetricInfo {
    val cfg = cfgOf(m.config)
    val options = cfg.optJSONArray("options")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } }.orEmpty()
    return GoalMetricInfo(m.id, m.label(), m.inputType, options, m.unit)
}

/** The owner of a metric's goal. */
fun goalOwnerOf(m: PanelMetric): GoalOwner =
    GoalOwner(title = m.label(), owner = goalInfoOf(m), resetWords = SimpleGoal.resetWords(cfgOf(m.config), m.inputType).ifBlank { null })

/** The owner of a compound tile's goal: its metrics in the tile's own order. */
fun goalOwnerOf(tile: PanelWithContent): GoalOwner {
    val members = tile.metrics.sortedBy { tile.metricPositions[it.id] ?: Int.MAX_VALUE }.map { goalInfoOf(it) }
    return GoalOwner(title = tileName(tile), owner = null, members = members)
}

/** A tile's name: the one it was given, else what it holds. */
fun tileName(tile: PanelWithContent): String {
    val given = cfgOf(tile.panel.displayConfig).optString("panelName", "")
    if (given.isNotBlank()) return given
    val names = tile.metrics.sortedBy { tile.metricPositions[it.id] ?: Int.MAX_VALUE }.map { it.label() }
    return when (names.size) {
        0 -> "Tile"
        1, 2 -> names.joinToString(", ")
        else -> names.take(2).joinToString(", ") + " and ${names.size - 2} more"
    }
}

// ── The simple goal ─────────────────────────────────────────────────────────

/** A metric's simple goal: the legacy keys, read the way the engine reads them. */
object SimpleGoal {

    private fun JSONObject.windowWords(type: PanelInputType): String = when (optString("goalPeriodMode", "same")) {
        "rolling" -> GoalEnglish.periodWords(GoalPeriod.Rolling(optDouble("goalPeriodHours", optDouble("periodHours", 24.0))), NO_OWNER)
        "fixed" -> "since " + GoalEnglish.anchorWords(optString("goalPeriodAnchor", optString("periodResetAnchor", "04:00")))
        else -> resetWords(this, type)
    }

    /** The reset period in words; blank when the metric never resets. */
    fun resetWords(cfg: JSONObject, type: PanelInputType): String = when (effectiveResetMode(cfg, type)) {
        "fixed" -> "since " + GoalEnglish.anchorWords(cfg.optString("periodResetAnchor", "04:00"))
        "none", "never" -> ""
        else -> GoalEnglish.periodWords(GoalPeriod.Rolling(cfg.optDouble("periodHours", 24.0)), NO_OWNER)
    }

    /** The goal window as an explicit period, so that a goal built on a simple one does not lean on settings it replaces. */
    private fun JSONObject.windowPeriod(): GoalPeriod = when (optString("goalPeriodMode", "same")) {
        "rolling" -> GoalPeriod.Rolling(optDouble("goalPeriodHours", optDouble("periodHours", 24.0)))
        "fixed" -> GoalPeriod.Fixed(optString("goalPeriodAnchor", optString("periodResetAnchor", "04:00")))
        else -> GoalPeriod.Reset
    }

    private val NO_OWNER = GoalOwner("")

    private fun times(n: Int) = when (n) { 1 -> "once"; 2 -> "twice"; else -> "$n times" }
    private fun String.tail(w: String) = if (w.isBlank()) this else "$this $w"

    private fun numeric(type: PanelInputType) =
        type == PanelInputType.NUMERIC || type == PanelInputType.INTEGER || type == PanelInputType.DURATION

    /** Whether the total is what a numeric threshold is held against (the engine's own test). */
    private fun totals(cfg: JSONObject, type: PanelInputType): Boolean {
        val check = cfg.optString("goalCheckMode", "latest")
        return cfg.optBoolean("accumulate", type == PanelInputType.INTEGER || check == "total") || check == "total"
    }

    /** The simple goal of a metric in one sentence; null when it has none. */
    fun words(type: PanelInputType, config: String?, unit: String? = null): String? {
        val cfg = cfgOf(config)
        val w = cfg.windowWords(type)
        val scale = if (type == PanelInputType.DURATION) 60.0 else 1.0
        val u = if (type == PanelInputType.DURATION) " min" else unit?.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty()
        val text = when {
            numeric(type) -> when {
                cfg.optString("goalType", "").startsWith("record-") ->
                    if (cfg.optString("goalType").endsWith("low")) "A new lowest value" else "A new highest value"
                cfg.has("goalCount") -> cfg.optInt("goalCount", 0).takeIf { it > 0 }?.let { "Logged at least ${times(it)}".tail(w) }
                cfg.has("goalValue") -> {
                    val v = cfg.optDouble("goalValue", Double.NaN)
                    if (v.isNaN()) null
                    else (if (totals(cfg, type)) "Total " else "Latest value ") +
                        (GoalEnglish.dir(cfg.optString("goalDirection", "over")) + " " + GoalEnglish.trim(v / scale) + u).tail(w)
                }
                else -> null
            }
            type == PanelInputType.STRING || type == PanelInputType.MULTIPLE_CHOICE || type == PanelInputType.SURVEY ->
                cfg.optInt("satisfactionCount", 0).takeIf { it > 0 }?.let {
                    (if (type == PanelInputType.SURVEY) "Completed at least ${times(it)}" else "Logged at least ${times(it)}").tail(w)
                }
            type == PanelInputType.BOOLEAN -> when {
                cfg.has("goalFrequencyCount") -> cfg.optInt("goalFrequencyCount", 0).takeIf { it > 0 }?.let {
                    // a metric with no reset has no periods: more than one is counted in days (FrequencyPeriods.kt; 2026-12-08, second pass)
                    if (it > 1 && effectiveResetMode(cfg, type) == "none") "${GoalEnglish.yn(cfg.optBoolean("goalFrequencyTarget", true))} on at least $it days".tail(w)
                    else "${GoalEnglish.yn(cfg.optBoolean("goalFrequencyTarget", true))} in at least $it ${if (it == 1) "period" else "periods"}".tail(w)
                }
                cfg.has("goalCount") -> cfg.optInt("goalCount", 0).takeIf { it > 0 }?.let { "Logged at least ${times(it)}".tail(w) }
                cfg.opt("goalValue") is Boolean -> "Latest entry is ${GoalEnglish.yn(cfg.optBoolean("goalValue", true))}".tail(w)
                else -> null
            }
            else -> null
        }
        return text?.let { "$it." }
    }

    /**
     * The simple goal as the tree that says the same thing, for "Build on
     * this"; null when the tree has no way to say it (a record to beat, a
     * total to stay under, a frequency over periods that are not days).
     * The engine counts a little differently in places (a simple count
     * takes any entry, a built one takes entries with a value), so the
     * builder shows the result live for the person to see.
     */
    fun asExpr(type: PanelInputType, config: String?): GoalExpr? {
        val cfg = cfgOf(config)
        val p = cfg.windowPeriod()
        return when {
            numeric(type) -> when {
                cfg.optString("goalType", "").startsWith("record-") -> null
                cfg.has("goalCount") -> cfg.optInt("goalCount", 0).takeIf { it > 0 }?.let { GoalExpr.NumCount(it, p) }
                cfg.has("goalValue") -> {
                    val v = cfg.optDouble("goalValue", Double.NaN)
                    val dir = cfg.optString("goalDirection", "over")
                    when {
                        v.isNaN() -> null
                        totals(cfg, type) -> if (dir == "over") GoalExpr.NumSum(v, p) else null
                        else -> GoalExpr.NumLatest(v, dir, p)
                    }
                }
                else -> null
            }
            type == PanelInputType.STRING || type == PanelInputType.MULTIPLE_CHOICE ->
                cfg.optInt("satisfactionCount", 0).takeIf { it > 0 }?.let { GoalExpr.StrCount(it, p) }
            type == PanelInputType.BOOLEAN -> when {
                cfg.has("goalFrequencyCount") -> {
                    val n = cfg.optInt("goalFrequencyCount", 0)
                    val daily = effectiveResetMode(cfg, type) == "fixed" &&
                        GoalAnchor.parse(cfg.optString("periodResetAnchor", "04:00"))?.every == GoalAnchor.Every.DAY
                    if (n > 0 && daily) GoalExpr.BoolSubPeriodFrequency(cfg.optBoolean("goalFrequencyTarget", true), n, SubPeriodUnit.Day, period = p) else null
                }
                cfg.has("goalCount") -> cfg.optInt("goalCount", 0).takeIf { it > 0 }?.let { GoalExpr.BoolCount(true, it, p) }
                cfg.opt("goalValue") is Boolean -> GoalExpr.BoolInPeriod(cfg.optBoolean("goalValue", true), p)
                else -> null
            }
            else -> null
        }
    }
}

// ── A compound tile's rule ──────────────────────────────────────────────────

object TileRule {
    fun mode(displayConfig: String?): String = cfgOf(displayConfig).optString("satisfactionMode", "all").ifBlank { "all" }

    /** The tile's rule in one sentence, in its metrics' names. */
    fun words(tile: PanelWithContent): String {
        val cfg = cfgOf(tile.panel.displayConfig)
        val owner = goalOwnerOf(tile)
        return when (mode(tile.panel.displayConfig)) {
            "always-true" -> "Always shown as met."
            "always-false" -> "Always shown as not met."
            else -> asExpr(tile)?.let { GoalEnglish.sentence(it, owner) }
                ?: if (cfg.optString("satisfactionMode") == "any") "Any of its goals met." else "All of its goals met."
        }
    }

    /** The rule as the tree that says the same thing; null for "always", which is not a goal. */
    fun asExpr(tile: PanelWithContent): GoalExpr? {
        val cfg = cfgOf(tile.panel.displayConfig)
        val ids = tile.metrics.sortedBy { tile.metricPositions[it.id] ?: Int.MAX_VALUE }.map { it.id }
        if (ids.isEmpty()) return null
        fun flat(any: Boolean): GoalExpr = ids.map { GoalExpr.ConstituentSat(it) }.let { if (it.size == 1) it[0] else if (any) GoalExpr.Or(it) else GoalExpr.And(it) }
        fun tree(r: SatRule): GoalExpr? = when (r) {
            is SatRule.Leaf -> GoalExpr.ConstituentSat(r.metricId)
            is SatRule.Group -> r.children.mapNotNull { tree(it) }.takeIf { it.isNotEmpty() }?.let { if (r.isAnd) GoalExpr.And(it) else GoalExpr.Or(it) }
        }
        return when (mode(tile.panel.displayConfig)) {
            "always-true", "always-false" -> null
            "any" -> flat(any = true)
            "custom" -> cfg.optJSONObject("satisfactionRule")?.let { SatRule.fromJson(it) }?.let { tree(it) } ?: flat(any = false)
            else -> flat(any = false)
        }
    }
}

// ── Met right now ───────────────────────────────────────────────────────────

/** The engine dims a goal met over its window but not yet this period; the same factor as the tiles'. */
private const val DIM = com.eumeter.ui.model.GOAL_DIM

object GoalNow {

    /**
     * What [expr] would come to as [metric]'s goal, on [entries], asked of
     * the tiles' own engine: the metric on a tile of its own, its config
     * carrying [expr]. Null when the engine has nothing to say.
     */
    fun ofMetric(metric: PanelMetric, entries: List<PanelEntry>, expr: GoalExpr?, now: Long = System.currentTimeMillis()): GoalResult? {
        val m = metric.copy(config = withStoredGoal(metric.config, expr))
        val tile = enrichPanels(listOf(PanelWithContent(PanelBox(-1, 0, 0), listOf(m), metricPositions = mapOf(m.id to 0))), entries, now, publishChoices = false).first()
        val sat = tile.metricSaturation[m.id] ?: return null
        return GoalResult(sat, tile.metricSatisfied[m.id] == true, tile.metricDimState[m.id] == true)
    }

    /** What [expr] would come to as [tile]'s own goal; with null, what its rule comes to. */
    fun ofTile(tile: PanelWithContent, entries: List<PanelEntry>, expr: GoalExpr?, now: Long = System.currentTimeMillis()): GoalResult? {
        val bare = PanelWithContent(
            panel = tile.panel.copy(displayConfig = withStoredGoal(tile.panel.displayConfig, expr, PANEL_GOAL_KEY)),
            metrics = tile.metrics, metricPositions = tile.metricPositions,
        )
        return read(enrichPanels(listOf(bare), entries, now, publishChoices = false).first())
    }

    /** A tile's goal as the engine left it: its built goal when it has one, else its rule. */
    fun read(tile: PanelWithContent): GoalResult =
        tile.panelGoalResult?.let { if (it.dimState) it.copy(saturation = it.saturation * DIM) else it }
            ?: GoalResult(tile.compoundSaturation, tile.compoundSatisfied, dimState = false)
}

/**
 * A COMPOUND TILE FOLLOWS ITS BUILT GOAL. The engine works the built goal
 * out beside the rule (`panelGoalResult`) and leaves the choosing to who
 * draws; the tiles draw `compoundSatisfied` and `compoundSaturation`. This
 * puts the built goal's result into those two wherever a tile has one, so
 * every drawer of tiles shows it without knowing there are two layers.
 * Hosts call it on what the engine returns.
 */
fun List<PanelWithContent>.followingTileGoals(): List<PanelWithContent> = map { it.followingTileGoal() }

fun PanelWithContent.followingTileGoal(): PanelWithContent {
    val kids = if (childPanels.any { it.panelGoalResult != null || it.childPanels.isNotEmpty() }) childPanels.map { it.followingTileGoal() } else childPanels
    if (panelGoalResult == null) return if (kids === childPanels) this else copy(childPanels = kids)
    val now = GoalNow.read(this)
    return copy(compoundSatisfied = now.met, compoundSaturation = now.saturation, childPanels = kids)
}

// ── Manage goals: every goal in the record ──────────────────────────────────

enum class GoalRowKind { SIMPLE, BUILT, TILE_RULE, TILE_GOAL }

/** One goal, as Manage goals lists it. */
data class GoalRow(
    val key: String,
    val kind: GoalRowKind,
    /** The metric's or the tile's name. */
    val name: String,
    /** The goal in one sentence. */
    val words: String,
    /** Met right now; null where the engine does not judge it (a record to beat). */
    val met: Boolean?,
    val saturation: Float?,
    /** Where it lives: "Home · page 1", a cabinet, "No tile". */
    val place: String,
    /** Its position in the host's order of places and tiles. */
    val order: Int,
    val metricId: Long? = null,
    val panelId: Long? = null,
    /** "Build on this" has a tree to start from. */
    val canBuildOn: Boolean = false,
    /** A built goal this build cannot read whole: listed and kept, not opened. */
    val unreadable: Boolean = false,
)

/**
 * Every goal in [tiles], in the order given: the host hands over each
 * top-level tile with its place, in the order things live (home page by
 * page and tile by tile, then cabinets, then a tile of its own for each
 * metric that has none, as "No tile"), already through the engine. A
 * metric on several tiles is listed where it is met first.
 */
fun goalRows(tiles: List<Pair<PanelWithContent, String>>): List<GoalRow> {
    val out = ArrayList<GoalRow>()
    val seen = HashSet<Long>()
    fun take(tile: PanelWithContent, place: String, depth: Int) {
        if (depth > 12) return
        val ordered = tile.metrics.sortedBy { tile.metricPositions[it.id] ?: Int.MAX_VALUE }
        // The tile's own goal stands before its metrics', as the tile stands before what is in it.
        if (tile.metrics.size > 1) {
            val built = storedGoalJson(tile.panel.displayConfig, PANEL_GOAL_KEY)
            val owner = goalOwnerOf(tile)
            val mode = TileRule.mode(tile.panel.displayConfig)
            val now = GoalNow.read(tile)
            if (built != null) {
                val expr = readableGoal(built)
                out += GoalRow(
                    "t:${tile.panel.id}", GoalRowKind.TILE_GOAL, owner.title,
                    expr?.let { GoalEnglish.sentence(it, owner) } ?: UNREADABLE,
                    now.met, now.saturation, place, out.size, panelId = tile.panel.id, unreadable = expr == null,
                )
            } else if (mode != "all" || ordered.any { hasGoal(it) }) {
                val judged = mode != "always-true" && mode != "always-false"
                out += GoalRow(
                    "t:${tile.panel.id}", GoalRowKind.TILE_RULE, owner.title, TileRule.words(tile),
                    now.met.takeIf { judged }, now.saturation.takeIf { judged }, place, out.size,
                    panelId = tile.panel.id, canBuildOn = TileRule.asExpr(tile) != null,
                )
            }
        }
        for (m in ordered) {
            if (m.isArchived || !seen.add(m.id)) continue
            val built = storedGoalJson(m.config)
            if (built != null) {
                val expr = readableGoal(built)
                // A stored goal the engine itself cannot read is not followed: the simple goal still is.
                if (expr != null || GoalExpr.fromJsonString(built) != null) {
                    out += GoalRow(
                        "m:${m.id}", GoalRowKind.BUILT, m.label(),
                        expr?.let { GoalEnglish.sentence(it, goalOwnerOf(m)) } ?: UNREADABLE,
                        tile.metricSatisfied[m.id], tile.metricSaturation[m.id], place, out.size, metricId = m.id, unreadable = expr == null,
                    )
                    continue
                }
            }
            val simple = SimpleGoal.words(m.inputType, m.config, m.unit) ?: continue
            val judged = m.id in tile.metricSaturation
            out += GoalRow(
                "m:${m.id}", GoalRowKind.SIMPLE, m.label(), simple,
                tile.metricSatisfied[m.id].takeIf { judged }, tile.metricSaturation[m.id], place, out.size,
                metricId = m.id, canBuildOn = SimpleGoal.asExpr(m.inputType, m.config) != null,
            )
        }
        tile.childPanels.sortedBy { it.panel.positionInParent }.forEach { take(it, place, depth + 1) }
    }
    tiles.forEach { (tile, place) -> take(tile, place, 0) }
    return out
}

private const val UNREADABLE = "A goal made by a newer eumeter. It is kept as it is."

private fun hasGoal(m: PanelMetric): Boolean =
    storedGoalJson(m.config) != null || SimpleGoal.words(m.inputType, m.config, m.unit) != null
