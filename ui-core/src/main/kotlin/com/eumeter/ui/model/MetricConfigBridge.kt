package com.eumeter.ui.model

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
fun effectiveResetMode(cfg: JSONObject, inputType: PanelInputType): String {
    // New key — if present, trust it.
    cfg.optString("resetMode", "").takeIf { it.isNotEmpty() }?.let { return it }

    // Legacy translation
    return when (inputType) {
        PanelInputType.BOOLEAN -> when (cfg.optString("stateMode", "timestamped")) {
            "daily-reset" -> cfg.optString("periodMode", "fixed").let {
                if (it == "never") "none" else it
            }
            else -> "none"  // timestamped or persist-until-changed
        }

        PanelInputType.NUMERIC, PanelInputType.INTEGER -> when {
            cfg.optBoolean("accumulate", true) ->
                cfg.optString("periodMode", "fixed").let { if (it == "never") "none" else it }
            cfg.optString("stateMode", "") == "reset" ->
                cfg.optString("periodMode", "fixed").let { if (it == "never") "none" else it }
            else -> "none"
        }

        PanelInputType.STRING, PanelInputType.MULTIPLE_CHOICE, PanelInputType.SURVEY ->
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
fun effectiveEntryBehavior(cfg: JSONObject, inputType: PanelInputType): String {
    // New key — if present, trust it.
    cfg.optString("entryBehavior", "").takeIf { it.isNotEmpty() }?.let { return it }

    // Legacy translation
    return when (inputType) {
        PanelInputType.BOOLEAN -> when (cfg.optString("stateMode", "timestamped")) {
            "timestamped"           -> "timestamped"
            "persist-until-changed" -> "until-changed"
            else                    -> "until-changed"  // daily-reset → not applicable; default
        }

        PanelInputType.NUMERIC, PanelInputType.INTEGER ->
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
fun eventNeverResets(config: String?, inputType: PanelInputType): Boolean = runCatching {
    val cfg = JSONObject(config ?: "{}")
    effectiveResetMode(cfg, inputType) == "none" &&
        effectiveEntrySemantics(cfg, inputType) == "event"
}.getOrDefault(false)

fun effectiveEntrySemantics(cfg: JSONObject, inputType: PanelInputType): String {
    cfg.optString("entrySemantics", "").takeIf { it.isNotEmpty() }?.let { return it }
    return when (inputType) {
        PanelInputType.BOOLEAN ->
            if (effectiveEntryBehavior(cfg, inputType) == "timestamped") "event" else "state"
        PanelInputType.NUMERIC, PanelInputType.INTEGER, PanelInputType.DURATION ->
            if (cfg.optBoolean("accumulate", true)) "event" else "state"
        // Every alarm ring is an event by nature.
        PanelInputType.ALARM, PanelInputType.TIMER -> "event"
        // Text/choice follow their entry behaviour: timestamped entries are
        // point EVENTS (no share-of-time, no staleness — a point never goes
        // stale); until-changed entries are standing STATES. The old
        // hardcoded "state" mislabeled timestamped text app-wide (stats,
        // illumination, reset handling).
        PanelInputType.STRING, PanelInputType.MULTIPLE_CHOICE ->
            if (effectiveEntryBehavior(cfg, inputType) == "timestamped") "event" else "state"
        else -> "state"  // SURVEY, NOTE — standing by nature
    }
}
