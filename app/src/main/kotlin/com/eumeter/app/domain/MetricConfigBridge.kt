package com.eumeter.app.domain

import com.eumeter.app.domain.model.Metric
import org.json.JSONObject

/**
 * Migration bridge: translates the legacy config schema to the target "resetMode /
 * entryBehavior" model on the fly. New metrics written after the schema update carry the
 * new keys directly; old metrics are translated transparently here so callers never need
 * to know which format they are reading.
 *
 * See docs/METRIC_ENTRY_SEMANTICS.md §7 for the full spec.
 */

/**
 * Returns `"none"`, `"fixed"`, or `"rolling"` regardless of whether the config was
 * written with old or new keys.
 *
 * New key (`resetMode`) is trusted when present. Otherwise the legacy type-specific
 * `stateMode` / `periodMode` / `accumulate` combo is translated on the fly.
 */
fun effectiveResetMode(cfg: JSONObject, inputType: Metric.InputType): String {
    // New key — if present, trust it.
    cfg.optString("resetMode", "").takeIf { it.isNotEmpty() }?.let { return it }

    // Legacy translation
    return when (inputType) {
        Metric.InputType.BOOLEAN -> when (cfg.optString("stateMode", "timestamped")) {
            "daily-reset" -> cfg.optString("periodMode", "fixed").let {
                if (it == "never") "none" else it
            }
            else -> "none"  // timestamped or persist-until-changed
        }

        Metric.InputType.NUMERIC, Metric.InputType.INTEGER -> when {
            cfg.optBoolean("accumulate", true) ->
                cfg.optString("periodMode", "fixed").let { if (it == "never") "none" else it }
            cfg.optString("stateMode", "") == "reset" ->
                cfg.optString("periodMode", "fixed").let { if (it == "never") "none" else it }
            else -> "none"
        }

        Metric.InputType.STRING, Metric.InputType.MULTIPLE_CHOICE, Metric.InputType.SURVEY ->
            if (cfg.optString("stateMode", "") == "reset")
                cfg.optString("periodMode", "fixed").let { if (it == "never") "none" else it }
            else "none"

        else -> "none"
    }
}

/**
 * Returns `"until-changed"` or `"timestamped"`. Only meaningful when
 * [effectiveResetMode] returns `"none"`.
 *
 * New key (`entryBehavior`) is trusted when present. Otherwise the legacy `stateMode`
 * is translated.
 */
fun effectiveEntryBehavior(cfg: JSONObject, inputType: Metric.InputType): String {
    // New key — if present, trust it.
    cfg.optString("entryBehavior", "").takeIf { it.isNotEmpty() }?.let { return it }

    // Legacy translation
    return when (inputType) {
        Metric.InputType.BOOLEAN -> when (cfg.optString("stateMode", "timestamped")) {
            "timestamped"           -> "timestamped"
            "persist-until-changed" -> "until-changed"
            else                    -> "until-changed"  // daily-reset → not applicable; default
        }

        Metric.InputType.NUMERIC, Metric.InputType.INTEGER ->
            if (cfg.optBoolean("accumulate", true)) "until-changed"
            else when (cfg.optString("stateMode", "persist-until-changed")) {
                "reset" -> "until-changed"  // not applicable (has reset); default
                else    -> "until-changed"  // persist-until-changed
            }

        // STRING / MC / SURVEY default was always until-changed
        else -> "until-changed"
    }
}

/**
 * Returns `"state"` or `"event"`.
 *
 * - Event: an occurrence (exercise, tap, meal). Always timestamped. Entries accumulate within a
 *   period. Rolling reset is NOT valid — events don't have a stale value to expire.
 * - State: a current value (mood, weight, pain). Persists until changed or expires via rolling
 *   window. One "active" value at a time. Rolling reset IS valid.
 *
 * New key (`entrySemantics`) is trusted when present. Otherwise inferred from legacy keys.
 */
/**
 * True when illumination must stay OFF despite entries existing: NO reset
 * period AND timestamped (event) entries — moments happened, but nothing is
 * standing "active". Until-changed metrics keep their lit state (an active
 * entry stands until changed); any reset period lights on the period's first
 * entry; a goal always overrides. The "all time" window is not a sensible
 * active-indicator for timestamped entries.
 *
 * NOTE: checked via entryBehavior for STRING/MULTIPLE_CHOICE/BOOLEAN (their
 * entrySemantics is hardcoded "state", which silently defeated this rule).
 */
fun eventNeverResets(config: String?, inputType: Metric.InputType): Boolean = runCatching {
    val cfg = JSONObject(config ?: "{}")
    effectiveResetMode(cfg, inputType) == "none" &&
        effectiveEntrySemantics(cfg, inputType) == "event"
}.getOrDefault(false)

fun effectiveEntrySemantics(cfg: JSONObject, inputType: Metric.InputType): String {
    cfg.optString("entrySemantics", "").takeIf { it.isNotEmpty() }?.let { return it }
    return when (inputType) {
        Metric.InputType.BOOLEAN ->
            if (effectiveEntryBehavior(cfg, inputType) == "timestamped") "event" else "state"
        Metric.InputType.NUMERIC, Metric.InputType.INTEGER, Metric.InputType.DURATION ->
            if (cfg.optBoolean("accumulate", true)) "event" else "state"
        // Every alarm ring is an event by nature.
        Metric.InputType.ALARM, Metric.InputType.TIMER -> "event"
        // Text/choice follow their entry behaviour: timestamped entries are
        // point EVENTS (no share-of-time, no staleness — a point never goes
        // stale); until-changed entries are standing STATES. The old
        // hardcoded "state" mislabeled timestamped text app-wide (stats,
        // illumination, reset handling).
        Metric.InputType.STRING, Metric.InputType.MULTIPLE_CHOICE ->
            if (effectiveEntryBehavior(cfg, inputType) == "timestamped") "event" else "state"
        else -> "state"  // SURVEY, NOTE — standing by nature
    }
}

/**
 * THE YES/NO ANSWER THAT STANDS NOW, for a tap that flips it: [latest] is the
 * metric's newest row. A reset clears the answer whether or not its row is
 * written yet (a rolling reset never writes one, a fixed one waits for the
 * app to look), so a newest row older than the metric's own reset is no
 * answer at all. Null: nothing stands, and the tap answers Yes. Flipping the
 * newest row instead logged a No nobody gave, on the tile and on the widget
 * (audit, 2026-12-07).
 */
fun answerStandingNow(metric: Metric?, latest: com.eumeter.app.domain.model.MetricEntry?, now: Long = System.currentTimeMillis()): Boolean? {
    if (latest == null) return null
    val lapsed = metric != null && runCatching {
        val cfg = JSONObject(metric.config ?: "{}")
        com.eumeter.ui.data.standsUntil(latest.timestamp, com.eumeter.ui.data.periodInfoOf(metric.config, effectiveResetMode(cfg, metric.inputType))) <= now
    }.getOrDefault(false)
    return if (lapsed) null else latest.valueBool
}
