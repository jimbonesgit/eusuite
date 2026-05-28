package com.eumeter.app.domain.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * A boolean rule tree for compound-panel satisfaction logic.
 *
 * - [Leaf] is satisfied iff its metric is satisfied.
 * - [Group] combines its children with AND (isAnd = true) or OR (isAnd = false).
 *
 * Serialised as JSON:
 *   leaf  → { "metric": <Long> }
 *   group → { "op": "and"|"or", "children": [ ... ] }
 */
sealed class SatRule {

    data class Leaf(val metricId: Long) : SatRule()
    data class Group(val isAnd: Boolean, val children: List<SatRule>) : SatRule()

    /** Evaluate this rule against a map of metric ID → satisfied. */
    fun evaluate(satisfied: Map<Long, Boolean>): Boolean = when (this) {
        is Leaf  -> satisfied[metricId] ?: false
        is Group -> if (children.isEmpty()) false
                    else if (isAnd) children.all { it.evaluate(satisfied) }
                    else            children.any { it.evaluate(satisfied) }
    }

    /**
     * Float-domain evaluation for goal saturation (see docs/SATURATION_SPEC.md).
     *
     * - [Leaf] returns the metric's saturation, defaulting to `0f` if absent.
     * - AND-groups return `min()` of children (weakest caps the whole).
     * - OR-groups return `max()` of children (best-performing wins).
     * - Empty groups return `0f`.
     */
    fun evaluateFloat(saturations: Map<Long, Float>): Float = when (this) {
        is Leaf  -> saturations[metricId] ?: 0f
        is Group -> when {
            children.isEmpty() -> 0f
            isAnd              -> children.minOf { it.evaluateFloat(saturations) }
            else               -> children.maxOf { it.evaluateFloat(saturations) }
        }
    }

    fun toJson(): JSONObject = when (this) {
        is Leaf  -> JSONObject().put("metric", metricId)
        is Group -> JSONObject()
            .put("op", if (isAnd) "and" else "or")
            .put("children", JSONArray().also { arr ->
                children.forEach { arr.put(it.toJson()) }
            })
    }

    companion object {
        fun fromJson(j: JSONObject): SatRule? = runCatching {
            when {
                j.has("metric") -> Leaf(j.getLong("metric"))
                else -> {
                    val isAnd    = j.optString("op", "and") == "and"
                    val arr      = j.getJSONArray("children")
                    val children = (0 until arr.length()).mapNotNull { fromJson(arr.getJSONObject(it)) }
                    Group(isAnd, children)
                }
            }
        }.getOrNull()

        /** Flat AND over all supplied metric IDs — used as the default when "Custom" is first selected. */
        fun defaultFor(metricIds: List<Long>): Group =
            Group(isAnd = true, children = metricIds.map { Leaf(it) })
    }
}
