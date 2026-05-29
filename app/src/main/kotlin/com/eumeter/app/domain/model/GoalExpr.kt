package com.eumeter.app.domain.model

import org.json.JSONArray
import org.json.JSONObject

// ── Supporting types ──────────────────────────────────────────────────────────

/**
 * Period specifier for [GoalExpr] atoms. See GOAL_LOGIC_SPEC.md §1.3.
 *
 * `null` on an atom means "fall back to the owning metric's goalPeriodMode /
 * goalPeriodHours / goalPeriodAnchor" — matching the existing behaviour when no
 * explicit period is specified.
 */
sealed class GoalPeriod {
    /** [resetStart, now] — the owning metric/panel's current reset period. */
    object Reset : GoalPeriod()

    /**
     * Only valid inside a `*SubPeriodFrequency` sub-goal — resolves to the
     * boundaries of the sub-period slice currently being evaluated.
     */
    object SubPeriod : GoalPeriod()

    /** Rolling last [hours] hours: [now − hours×3_600_000, now]. */
    data class Rolling(val hours: Double) : GoalPeriod()

    /** Hard-reset at calendar [anchor] (same format as `periodResetAnchor`). */
    data class Fixed(val anchor: String) : GoalPeriod()

    fun toJsonString(): String = when (this) {
        is Reset     -> "reset"
        is SubPeriod -> "subPeriod"
        is Rolling   -> "rolling:${hours}h"
        is Fixed     -> "fixed:$anchor"
    }

    companion object {
        fun fromString(s: String): GoalPeriod? = when {
            s == "reset"              -> Reset
            s == "subPeriod"          -> SubPeriod
            s.startsWith("rolling:") -> {
                val raw = s.removePrefix("rolling:").removeSuffix("h")
                raw.toDoubleOrNull()?.let { Rolling(it) }
            }
            s.startsWith("fixed:")   -> Fixed(s.removePrefix("fixed:"))
            else                     -> null
        }
    }
}

/** Sub-period unit for `*SubPeriodFrequency` atoms. See §1.5. */
sealed class SubPeriodUnit {
    object Day   : SubPeriodUnit()
    object Week  : SubPeriodUnit()
    object Month : SubPeriodUnit()
    data class Hours(val n: Double) : SubPeriodUnit()

    fun toJsonString(): String = when (this) {
        is Day   -> "day"
        is Week  -> "week"
        is Month -> "month"
        is Hours -> "hours:$n"
    }

    companion object {
        fun fromString(s: String): SubPeriodUnit? = when {
            s == "day"              -> Day
            s == "week"             -> Week
            s == "month"            -> Month
            s.startsWith("hours:") -> s.removePrefix("hours:").toDoubleOrNull()?.let { Hours(it) }
            else                   -> null
        }
    }
}

/**
 * Optional filter applied to sub-period slicing. See §1.4.
 *
 * @param daysOfWeek    0 = Sunday … 6 = Saturday. Only valid when subPeriod is `"day"`.
 * @param nthOccurrence Positive = Nth from anchor start; negative = Nth from end.
 */
data class ExcludeFilter(
    val daysOfWeek:    List<Int> = emptyList(),
    val nthOccurrence: List<Int> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject().apply {
        if (daysOfWeek.isNotEmpty())
            put("daysOfWeek", JSONArray().also { arr -> daysOfWeek.forEach { arr.put(it) } })
        if (nthOccurrence.isNotEmpty())
            put("nthOccurrence", JSONArray().also { arr -> nthOccurrence.forEach { arr.put(it) } })
    }

    companion object {
        fun fromJson(j: JSONObject): ExcludeFilter {
            val dow = j.optJSONArray("daysOfWeek")
                ?.let { arr -> (0 until arr.length()).map { arr.getInt(it) } }
                ?: emptyList()
            val nth = j.optJSONArray("nthOccurrence")
                ?.let { arr -> (0 until arr.length()).map { arr.getInt(it) } }
                ?: emptyList()
            return ExcludeFilter(dow, nth)
        }
    }
}

/** Numeric entry value filter. See §2.2. */
sealed class NumericValueFilter {
    data class Over(val value: Double)                 : NumericValueFilter()
    data class Under(val value: Double)                : NumericValueFilter()
    data class Equals(val value: Double)               : NumericValueFilter()
    data class Between(val lo: Double, val hi: Double) : NumericValueFilter()

    fun matches(v: Double): Boolean = when (this) {
        is Over    -> v > value
        is Under   -> v < value
        is Equals  -> v == value
        is Between -> v in lo..hi
    }

    fun toJson(): JSONObject = when (this) {
        is Over    -> JSONObject().put("kind", "over").put("value", value)
        is Under   -> JSONObject().put("kind", "under").put("value", value)
        is Equals  -> JSONObject().put("kind", "equals").put("value", value)
        is Between -> JSONObject().put("kind", "between")
            .put("value", JSONArray().put(lo).put(hi))
    }

    companion object {
        fun fromJson(j: JSONObject): NumericValueFilter? {
            val kind = j.optString("kind", "")
            if (kind.isNotEmpty()) return when (kind) {
                "over"    -> Over(j.getDouble("value"))
                "under"   -> Under(j.getDouble("value"))
                "equals"  -> Equals(j.getDouble("value"))
                "between" -> {
                    val arr = j.getJSONArray("value")
                    Between(arr.getDouble(0), arr.getDouble(1))
                }
                else -> null
            }
            // Legacy bare-key form: { "over": N }, { "under": N }, etc.
            return when {
                j.has("over")    -> Over(j.getDouble("over"))
                j.has("under")   -> Under(j.getDouble("under"))
                j.has("equals")  -> Equals(j.getDouble("equals"))
                j.has("between") -> {
                    val arr = j.getJSONArray("between")
                    Between(arr.getDouble(0), arr.getDouble(1))
                }
                else -> null
            }
        }
    }
}

/** String / multiple-choice entry value filter. See §2.3. */
sealed class StringValueFilter {
    data class Is(val value: String)           : StringValueFilter()
    data class In(val values: List<String>)    : StringValueFilter()
    data class Not(val value: String)          : StringValueFilter()
    data class NotIn(val values: List<String>) : StringValueFilter()

    fun matches(v: String): Boolean = when (this) {
        is Is    -> v == value
        is In    -> v in values
        is Not   -> v != value
        is NotIn -> v !in values
    }

    fun toJson(): JSONObject = when (this) {
        is Is    -> JSONObject().put("kind", "is").put("value", value)
        is In    -> JSONObject().put("kind", "in")
            .put("value", JSONArray().also { arr -> values.forEach { arr.put(it) } })
        is Not   -> JSONObject().put("kind", "not").put("value", value)
        is NotIn -> JSONObject().put("kind", "notIn")
            .put("value", JSONArray().also { arr -> values.forEach { arr.put(it) } })
    }

    companion object {
        fun fromJson(j: JSONObject): StringValueFilter? {
            val kind = j.optString("kind", "")
            if (kind.isNotEmpty()) return when (kind) {
                "is"    -> Is(j.getString("value"))
                "in"    -> {
                    val arr = j.getJSONArray("value")
                    In((0 until arr.length()).map { arr.getString(it) })
                }
                "not"   -> Not(j.getString("value"))
                "notIn" -> {
                    val arr = j.getJSONArray("value")
                    NotIn((0 until arr.length()).map { arr.getString(it) })
                }
                else -> null
            }
            // Legacy bare-key form
            return when {
                j.has("is")    -> Is(j.getString("is"))
                j.has("in")    -> {
                    val arr = j.getJSONArray("in")
                    In((0 until arr.length()).map { arr.getString(it) })
                }
                j.has("not")   -> Not(j.getString("not"))
                j.has("notIn") -> {
                    val arr = j.getJSONArray("notIn")
                    NotIn((0 until arr.length()).map { arr.getString(it) })
                }
                else -> null
            }
        }
    }
}

// ── GoalExpr ──────────────────────────────────────────────────────────────────

/**
 * Composable goal expression. See docs/GOAL_LOGIC_SPEC.md.
 *
 * Evaluation via [com.eumeter.app.domain.usecase.GoalExprEvaluator].
 * Serialization via [toJson] / [fromJson].
 */
sealed class GoalExpr {

    // ── BOOLEAN atoms ─────────────────────────────────────────────────────────

    data class BoolInPeriod(
        val target: Boolean    = true,
        val period: GoalPeriod? = null,
    ) : GoalExpr()

    data class BoolCount(
        val target: Boolean    = true,
        val count:  Int,
        val period: GoalPeriod? = null,
    ) : GoalExpr()

    data class BoolSubPeriodFrequency(
        val target:          Boolean        = true,
        val count:           Int,
        val subPeriod:       SubPeriodUnit,
        val subPeriodAnchor: String?        = null,
        val period:          GoalPeriod?    = null,
        val excludeFilter:   ExcludeFilter? = null,
    ) : GoalExpr()

    // ── NUMERIC / INTEGER atoms ───────────────────────────────────────────────

    data class NumLatest(
        val threshold: Double,
        val direction: String,           // "over" | "under"
        val period:    GoalPeriod? = null,
    ) : GoalExpr()

    data class NumSum(
        val target: Double,
        val period: GoalPeriod? = null,
    ) : GoalExpr()

    data class NumCount(
        val count:       Int,
        val period:      GoalPeriod?         = null,
        val valueFilter: NumericValueFilter? = null,
    ) : GoalExpr()

    data class NumAverage(
        val threshold: Double,
        val direction: String,           // "over" | "under"
        val period:    GoalPeriod? = null,
    ) : GoalExpr()

    data class NumSubPeriodFrequency(
        val count:           Int,
        val subPeriod:       SubPeriodUnit,
        val subPeriodAnchor: String?        = null,
        val period:          GoalPeriod?    = null,
        val excludeFilter:   ExcludeFilter? = null,
        val subGoal:         GoalExpr,
    ) : GoalExpr()

    // ── STRING / MULTIPLE_CHOICE atoms ────────────────────────────────────────

    data class StrCount(
        val count:       Int,
        val period:      GoalPeriod?        = null,
        val valueFilter: StringValueFilter? = null,
    ) : GoalExpr()

    data class StrLatestIs(
        val values: List<String>,
        val period: GoalPeriod? = null,
    ) : GoalExpr()

    data class StrSubPeriodFrequency(
        val count:           Int,
        val subPeriod:       SubPeriodUnit,
        val subPeriodAnchor: String?        = null,
        val period:          GoalPeriod?    = null,
        val excludeFilter:   ExcludeFilter? = null,
        val subGoal:         GoalExpr,
    ) : GoalExpr()

    // ── Composites ────────────────────────────────────────────────────────────

    data class And(val children: List<GoalExpr>) : GoalExpr()
    data class Or(val children:  List<GoalExpr>) : GoalExpr()

    // ── Compound panel only ───────────────────────────────────────────────────

    /** Use the constituent metric's own Layer-1 [GoalResult] as a leaf. */
    data class ConstituentSat(val metricId: Long) : GoalExpr()

    /** Evaluate [check] against [metricId]'s entry history in the panel's reset context. */
    data class RawCheck(val metricId: Long, val check: GoalExpr) : GoalExpr()

    // ── Serialization ─────────────────────────────────────────────────────────

    fun toJson(): JSONObject = when (this) {
        is BoolInPeriod -> JSONObject().apply {
            put("op", "boolInPeriod")
            put("target", target)
            period?.let { put("period", it.toJsonString()) }
        }
        is BoolCount -> JSONObject().apply {
            put("op", "boolCount")
            put("target", target)
            put("count", count)
            period?.let { put("period", it.toJsonString()) }
        }
        is BoolSubPeriodFrequency -> JSONObject().apply {
            put("op", "boolSubPeriodFrequency")
            put("target", target)
            put("count", count)
            put("subPeriod", subPeriod.toJsonString())
            subPeriodAnchor?.let { put("subPeriodAnchor", it) }
            period?.let { put("period", it.toJsonString()) }
            excludeFilter?.let { put("excludeFilter", it.toJson()) }
        }
        is NumLatest -> JSONObject().apply {
            put("op", "numLatest")
            put("threshold", threshold)
            put("direction", direction)
            period?.let { put("period", it.toJsonString()) }
        }
        is NumSum -> JSONObject().apply {
            put("op", "numSum")
            put("target", target)
            period?.let { put("period", it.toJsonString()) }
        }
        is NumCount -> JSONObject().apply {
            put("op", "numCount")
            put("count", count)
            period?.let { put("period", it.toJsonString()) }
            valueFilter?.let { put("valueFilter", it.toJson()) }
        }
        is NumAverage -> JSONObject().apply {
            put("op", "numAverage")
            put("threshold", threshold)
            put("direction", direction)
            period?.let { put("period", it.toJsonString()) }
        }
        is NumSubPeriodFrequency -> JSONObject().apply {
            put("op", "numSubPeriodFrequency")
            put("count", count)
            put("subPeriod", subPeriod.toJsonString())
            subPeriodAnchor?.let { put("subPeriodAnchor", it) }
            period?.let { put("period", it.toJsonString()) }
            excludeFilter?.let { put("excludeFilter", it.toJson()) }
            put("subGoal", subGoal.toJson())
        }
        is StrCount -> JSONObject().apply {
            put("op", "strCount")
            put("count", count)
            period?.let { put("period", it.toJsonString()) }
            valueFilter?.let { put("valueFilter", it.toJson()) }
        }
        is StrLatestIs -> JSONObject().apply {
            put("op", "strLatestIs")
            put("values", JSONArray().also { arr -> values.forEach { v -> arr.put(v) } })
            period?.let { put("period", it.toJsonString()) }
        }
        is StrSubPeriodFrequency -> JSONObject().apply {
            put("op", "strSubPeriodFrequency")
            put("count", count)
            put("subPeriod", subPeriod.toJsonString())
            subPeriodAnchor?.let { put("subPeriodAnchor", it) }
            period?.let { put("period", it.toJsonString()) }
            excludeFilter?.let { put("excludeFilter", it.toJson()) }
            put("subGoal", subGoal.toJson())
        }
        is And -> JSONObject().apply {
            put("op", "and")
            put("children", JSONArray().also { arr -> children.forEach { arr.put(it.toJson()) } })
        }
        is Or -> JSONObject().apply {
            put("op", "or")
            put("children", JSONArray().also { arr -> children.forEach { arr.put(it.toJson()) } })
        }
        is ConstituentSat -> JSONObject().apply {
            put("op", "constituentSat")
            put("metricId", metricId)
        }
        is RawCheck -> JSONObject().apply {
            put("op", "rawCheck")
            put("metricId", metricId)
            put("check", check.toJson())
        }
    }

    companion object {
        /**
         * Deserialise a [GoalExpr] from a [JSONObject].
         *
         * Accepts both the current tagged-union filter shape (`{ "kind": "over", "value": N }`)
         * and the legacy bare-key form (`{ "over": N }`). Also accepts `subPeriodHours: Double`
         * as a legacy alias for `subPeriod: "hours:N"`.
         *
         * Returns `null` if the object is malformed or has an unrecognised `op`.
         */
        fun fromJson(j: JSONObject): GoalExpr? = runCatching {
            val op = j.optString("op", "").ifEmpty { return null }
            val period = j.optString("period", "").ifEmpty { null }
                ?.let { GoalPeriod.fromString(it) }
            // subPeriod: new string form or legacy subPeriodHours
            val subPeriodStr = j.optString("subPeriod", "")
            val subPeriod: SubPeriodUnit? = if (subPeriodStr.isNotEmpty()) {
                SubPeriodUnit.fromString(subPeriodStr)
            } else {
                val legacyHours = j.optDouble("subPeriodHours", Double.NaN)
                if (!legacyHours.isNaN()) SubPeriodUnit.Hours(legacyHours) else null
            }
            val excludeFilter = j.optJSONObject("excludeFilter")
                ?.let { ExcludeFilter.fromJson(it) }
            val subPeriodAnchor = j.optString("subPeriodAnchor", "").ifEmpty { null }

            when (op) {
                "boolInPeriod" -> BoolInPeriod(
                    target = j.optBoolean("target", true),
                    period = period,
                )
                "boolCount" -> BoolCount(
                    target = j.optBoolean("target", true),
                    count  = j.getInt("count"),
                    period = period,
                )
                "boolSubPeriodFrequency" -> BoolSubPeriodFrequency(
                    target          = j.optBoolean("target", true),
                    count           = j.getInt("count"),
                    subPeriod       = subPeriod ?: return null,
                    subPeriodAnchor = subPeriodAnchor,
                    period          = period,
                    excludeFilter   = excludeFilter,
                )
                "numLatest" -> NumLatest(
                    threshold = j.getDouble("threshold"),
                    direction = j.optString("direction", "over"),
                    period    = period,
                )
                "numSum" -> NumSum(
                    target = j.getDouble("target"),
                    period = period,
                )
                "numCount" -> NumCount(
                    count       = j.getInt("count"),
                    period      = period,
                    valueFilter = j.optJSONObject("valueFilter")
                        ?.let { NumericValueFilter.fromJson(it) },
                )
                "numAverage" -> NumAverage(
                    threshold = j.getDouble("threshold"),
                    direction = j.optString("direction", "over"),
                    period    = period,
                )
                "numSubPeriodFrequency" -> NumSubPeriodFrequency(
                    count           = j.getInt("count"),
                    subPeriod       = subPeriod ?: return null,
                    subPeriodAnchor = subPeriodAnchor,
                    period          = period,
                    excludeFilter   = excludeFilter,
                    subGoal         = fromJson(j.getJSONObject("subGoal")) ?: return null,
                )
                "strCount" -> StrCount(
                    count       = j.getInt("count"),
                    period      = period,
                    valueFilter = j.optJSONObject("valueFilter")
                        ?.let { StringValueFilter.fromJson(it) },
                )
                "strLatestIs" -> StrLatestIs(
                    values = j.getJSONArray("values").let { arr ->
                        (0 until arr.length()).map { arr.getString(it) }
                    },
                    period = period,
                )
                "strSubPeriodFrequency" -> StrSubPeriodFrequency(
                    count           = j.getInt("count"),
                    subPeriod       = subPeriod ?: return null,
                    subPeriodAnchor = subPeriodAnchor,
                    period          = period,
                    excludeFilter   = excludeFilter,
                    subGoal         = fromJson(j.getJSONObject("subGoal")) ?: return null,
                )
                "and" -> {
                    val arr = j.getJSONArray("children")
                    val children = (0 until arr.length()).mapNotNull { fromJson(arr.getJSONObject(it)) }
                    if (children.isEmpty()) return null
                    And(children)
                }
                "or" -> {
                    val arr = j.getJSONArray("children")
                    val children = (0 until arr.length()).mapNotNull { fromJson(arr.getJSONObject(it)) }
                    if (children.isEmpty()) return null
                    Or(children)
                }
                "constituentSat" -> ConstituentSat(j.getLong("metricId"))
                "rawCheck" -> RawCheck(
                    metricId = j.getLong("metricId"),
                    check    = fromJson(j.getJSONObject("check")) ?: return null,
                )
                else -> null
            }
        }.getOrNull()

        fun fromJsonString(json: String): GoalExpr? =
            runCatching { fromJson(JSONObject(json)) }.getOrNull()
    }
}
