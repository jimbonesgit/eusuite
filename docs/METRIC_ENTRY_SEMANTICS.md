# eumeter — Metric Entry Semantics

> **Purpose**: Authoritative reference for how metric entry behaviour is configured, stored,
> and interpreted. Covers the desired target model, the current (transitional) config schema,
> known bugs in the transition state, and what needs to change to reach the target.
>
> **Implementation status (as of 2026-05-29):**
> - §3 Target schema: ✅ implemented via `MetricConfigBridge` bridge functions (`effectiveResetMode`, `effectiveEntryBehavior`).
> - §7 Migration bridge: ✅ implemented in `domain/MetricConfigBridge.kt`.
> - §8 `needsResetEntries()`: ✅ implemented — `effectiveResetMode() == "fixed"` only.
> - §9 `applyStateMode()`: ✅ implemented — uses bridge functions.
> - §10 File changes: ✅ all files updated. `CreateMetricViewModel` / `MetricDetailViewModel` write new schema keys; `MetricDetailViewModel.toUiState()` uses bridge functions.
> - Bugs 1, 2, 3: ✅ fixed.
> - Bug 4 (`resetValue`): ✅ fixed — `resetValue` config key added; UI control in `PeriodResetFields`; `ResetMetricsUseCase` reads it.
> - Bug 5 (BOOLEAN daily-reset + never): ✅ fixed — `withTypeDefaults()` guards it.
> - Bug 6 (DATA_MODEL.md docs): ✅ fixed — `isReset` and `isSummary` documented in `DATA_MODEL.md`.
> - Bug 7 (rolling DB entries): ✅ fixed — `computeResetTimestamp()` has no rolling branch; `needsResetEntries()` returns true for `fixed` only.

---

## 1. The core question every metric must answer

Every metric — regardless of type — needs to answer the same two questions in order:

```
1. Does this metric reset on a schedule?
   ├─ Yes → Fixed reset (at a scheduled anchor time: daily, weekly, monthly, etc.)
   │         Rolling window (entries age out as time passes — always "last N hours")
   └─ No  → Do entries carry forward, or is each one standalone?
              ├─ Until changed — the current value stays until the user changes it
              └─ Timestamped  — each log is a discrete event; there is no "current value"
```

That's it. Four leaf outcomes: **fixed reset**, **rolling window**, **until changed**, **timestamped**.
(Four outcomes, two questions.)

**Why this matters for analysis:**
- `until-changed` and `timestamped` without a reset are fundamentally different data shapes.
  `until-changed` is a state machine — the metric has a current value at all times.
  `timestamped` is an event log — you have a series of discrete observations.
- With a reset, the metric always has state-like semantics within each period.

**Fixed vs rolling — key difference:**
- **Fixed reset** writes a real DB entry (`isReset=true`) at the scheduled boundary. The home
  screen updates because Room emits a change. The reset value (false, 0, null) is stored.
- **Rolling window** writes no DB entries at all. The boundary is always `now − windowMs`,
  computed at query time. Entries age out of the window silently. The home screen updates
  because `ObservePanelsWithLatestEntriesUseCase` runs on a timer and recomputes `now`.
  To a user the effect looks similar — old entries stop counting — but nothing is written.

**User-facing language:**
- "until changed" = keep current value until I change it
- "timestamped" = each log is a separate entry
- "resets daily / weekly / etc." = fixed reset
- "rolling window: last N hours" = rolling window

---

## 1b. Which period an entry is in: the wall-clock rule (2026-09-21)

A **fixed** reset ("resets at 04:00") is a time **on the clock**. The rule for
whether an entry is in the current period is the one a person would state:

> The reset is at 04:00. An entry is in today's period if the clock it was
> logged under had passed 04:00, and the clock where you are now has not
> passed the next 04:00. If you move to a zone whose clock is past 04:00,
> you've passed it; if it is before 04:00, you haven't.

Concretely: every entry stores `tzOffsetMin`, the offset of the place it was
logged. Membership compares the entry's **recorded local time** with the
anchor's local time (`PeriodStart` in `ui-core/.../time/PeriodUtils.kt`,
used by `PanelValueEngine`, `ObservePanelsWithLatestEntriesUseCase`,
`ResetMetricsUseCase`, desktop `ResetTicker`, and both `GoalExprEvaluator`s).

- Logged 09:00 at UTC+2, phone later set back to UTC−4 (reads 06:00, same
  date): still today's period. Setting a clock back never passes 04:00.
- Logged 02:00 at UTC−4, clock set forward to UTC+2 (reads 08:00): a new
  period. 02:00 → 08:00 crossed 04:00.
- Set back past the anchor (05:00 → 23:00 the day before): the entry keeps
  its own day, and when the clock reaches 04:00 again it is still that same
  day's period — no second reset for one calendar day.

A **rolling** window ("last 24 hours") is **elapsed time**: instants compare
directly, in any zone.

**Ordering is never a wall-clock question.** Which entry is newest is always
decided by instant; only period membership uses the recorded clock.

**Crossing by any means (2026-10-25).** Time passing, the clock set forward,
or the ZONE changing — whichever carries the clock past the anchor, the
period turns over and the day is new, separate from what came before. The
wall-clock rule already says so for membership. The one gap was the reset
row's *instant*: "today's 04:00" recomputed in a zone the phone had just
jumped into can be an instant BEFORE the entry it closes (logged 02:00 at
home, clock set four hours ahead: the new zone's 04:00 is 00:00 at home).
Anything ordering by instant — "newest entry", a non-accumulating tap's
base — then read yesterday's entry as today's, and one tap showed as two.
`resetInstantFor` (ui-core PeriodUtils) puts the row just after the entry
when the anchor instant does not already follow it; its identity is
unchanged (the uid labels the boundary's local date). Both reset engines use
it. A non-accumulating tap now builds only on an entry *inside the current
period* (HomeViewModel.latestEntryInPeriod), never on the newest row
overall. The data view's "by period" grouping judges by the entry's recorded
clock too (MetricData), so it agrees with the engine.

**Reset rows.** Automatic boundary rows (derived uid, `SyncStamp.resetUid`)
are written when the newest user entry's *wall clock* is before the current
anchor. The display trusts a hand-written reset (a note "submit") absolutely;
an automatic one is only as good as the boundary it claims, so the display
judges the period from the newest user entry instead. A boundary row that
separates nothing — its preceding user entry already belongs to the period
it opens — is retired as a tombstone on every device (same verdict from the
same recorded offsets, so it converges instead of ping-ponging).

The old code compared instants: "today's 04:00" recomputed in a new zone was
an instant later than the one the morning's entries had been measured
against, so a travel day's morning read as yesterday, a true switch showed
unlit, and the tap meant to confirm it logged a false.

Not yet converted: `LogPeriodSummariesUseCase` and `GeneratePeriodReportsUseCase`
still bucket by instant (they query the DB by range).

---

## 2. Additional dimension: accumulation within a reset period

When a metric has a fixed reset or rolling window, there is a second choice for **NUMERIC and INTEGER**
only: how do entries within the period combine?

```
accumulate: true  — entries sum from the reset value (e.g. steps today = sum of all step logs)
accumulate: false — each entry replaces the previous within the period (e.g. heart rate today)
```

This is NOT independent of reset — accumulation only has meaning within a reset period.
Without a reset, `accumulate: true` would mean a lifetime running total (unusual but technically
expressible; treat as an edge case).

The `resetValue` is the starting point after a reset:
- Default: `false` (BOOLEAN), `0` (NUMERIC/INTEGER, accumulate:true), `null` (everything else)
- User-configurable: a small input field lets the user override (e.g. reset a counter to 5)

---

## 3. Target config schema

One set of keys, same meaning across all types.

### Primary keys (all types)

| Key | Values | Notes |
|-----|--------|-------|
| `resetMode` | `"none"` \| `"fixed"` \| `"rolling"` | Replaces `stateMode` + `periodMode` + `accumulate` as the reset decision |
| `entryBehavior` | `"until-changed"` \| `"timestamped"` | **Only when `resetMode: "none"`**. Whether the current value persists or each log is standalone. |
| `resetValue` | type-specific | **Only when `resetMode != "none"`**. What the metric resets to. Optional; defaults below. |

### Period keys (when `resetMode != "none"`)

| Key | Values | Notes |
|-----|--------|-------|
| `periodHours` | Number | **Rolling only**: window size in hours. `now - (periodHours × 3 600 000ms)` = live boundary. |
| `periodResetAnchor` | String | **Fixed only**: `"HH:MM"` daily, `"DAY HH:MM"` weekly, `"D HH:MM"` monthly. |

> **Rolling writes no DB entries.** The boundary is computed at read time. Only fixed-reset
> metrics receive `isReset=true` entries in the database.

### NUMERIC/INTEGER secondary key (when `resetMode != "none"`)

| Key | Values | Notes |
|-----|--------|-------|
| `accumulate` | `true` \| `false` | Whether entries sum (true) or replace (false) within the period. Default: `true` for INTEGER, `false` for NUMERIC. |

### Default `resetValue` per type

| Type | Default reset value | Notes |
|------|---------------------|-------|
| BOOLEAN | `false` | The "off" state |
| NUMERIC | `0.0` (if accumulate), `null` (if !accumulate) | Null = no value shown until first entry |
| INTEGER | `0` (if accumulate), `null` (if !accumulate) | |
| STRING | `null` | Entry area cleared |
| MULTIPLE_CHOICE | `null` | Selection cleared |
| SURVEY | `null` | |

---

## 4. Current (legacy) config schema

This is what is currently written by `buildConfig()` in `CreateMetricViewModel`.
It is fragmented and inconsistent across types.

### BOOLEAN

```json
{
  "stateMode": "timestamped | daily-reset | persist-until-changed",
  "tapMode":   "toggle | split",
  "tapMeans":  "true | false",
  "periodMode": "fixed | rolling",         // only written when stateMode=daily-reset
  "periodHours": 24,                        // only written when stateMode=daily-reset + rolling
  "periodResetAnchor": "04:00"              // only written when stateMode=daily-reset + fixed
}
```

| Old value | Target meaning |
|-----------|----------------|
| `stateMode: timestamped` | `resetMode: none`, `entryBehavior: timestamped` |
| `stateMode: persist-until-changed` | `resetMode: none`, `entryBehavior: until-changed` |
| `stateMode: daily-reset` + `periodMode: fixed` | `resetMode: fixed`, `resetValue: false` |
| `stateMode: daily-reset` + `periodMode: rolling` | `resetMode: rolling`, `resetValue: false` |
| `stateMode: daily-reset` + `periodMode: never` | **BUG/REDUNDANCY** — equivalent to `resetMode: none, entryBehavior: until-changed`; should not be expressible |

### NUMERIC / INTEGER

```json
{
  "accumulate": true,
  "periodMode": "fixed | rolling | never",
  "periodHours": 24,
  "periodResetAnchor": "04:00",
  "stateMode": "reset",                     // only written when accumulate=false AND explicitly set
  "goalCheckMode": "latest | total",
  "goalValue": 100,
  "goalDirection": "over | under"
}
```

| Old config | Target meaning |
|------------|----------------|
| `accumulate: true`, `periodMode: fixed/rolling` | `resetMode: fixed/rolling`, `accumulate: true` |
| `accumulate: false`, no stateMode | `resetMode: none`, `entryBehavior: until-changed` |
| `accumulate: false`, `stateMode: reset` | `resetMode: fixed/rolling`, `accumulate: false` |
| `accumulate: true`, `periodMode: never` | **BUG/REDUNDANCY** — accumulate makes no sense with never; treat as `resetMode: none, entryBehavior: until-changed` |

### STRING / MULTIPLE_CHOICE / SURVEY

```json
{
  "periodMode": "fixed | rolling | never",
  "periodHours": 24,
  "periodResetAnchor": "04:00",
  "stateMode": "reset"                      // only written when explicitly set; default = persist-until-changed
}
```

| Old config | Target meaning |
|------------|----------------|
| `stateMode` absent, `periodMode: never/absent` | `resetMode: none`, `entryBehavior: until-changed` |
| `stateMode: reset`, `periodMode: fixed/rolling` | `resetMode: fixed/rolling`, `resetValue: null` |
| `stateMode` absent, `periodMode: fixed/rolling` | **AMBIGUOUS** — period is set but no stateMode; treated as until-changed in `applyStateMode` but period config is written. No reset entries are written. The period is only used for goal evaluation. |

---

## 5. Bugs in the current implementation

All relate to `ResetMetricsUseCase` writing (or failing to write) DB reset entries incorrectly
because `needsResetEntries()` is based on the fragmented legacy schema.

### Bug 1 — BOOLEAN `timestamped` incorrectly received reset entries
**Cause**: Original `needsResetEntries()` returned `true` for all BOOLEAN except
`persist-until-changed`. But `timestamped` means "each tap is a standalone event" — no reset
should ever be written.

**Status**: Fixed in current code (the `when` branch for BOOLEAN now requires `daily-reset`).

### Bug 2 — STRING / MC / SURVEY never received reset entries
**Cause**: Original `needsResetEntries()` returned `false` for all non-BOOLEAN/NUMERIC types.
But STRING/MC with `stateMode: reset` are supposed to get reset entries.

**Status**: Fixed in current code (the `when` branch for STRING/MC/SURVEY now checks `stateMode == "reset"`).

**Residual issue**: The fix depends on `stateMode: "reset"` being in the config. Under the
current UI, STRING/MC metrics do not easily expose this option. The new schema (`resetMode == "fixed"`)
is the clean path — once implemented, the condition becomes simply `resetMode == "fixed"`.

### Bug 3 — NUMERIC/INTEGER `accumulate: false` with default stateMode received reset entries
**Cause**: Original `needsResetEntries()` returned `true` for all NUMERIC/INTEGER.
But `accumulate: false` with no explicit `stateMode: reset` means "until-changed" — no reset needed.

**Status**: Fixed in current code.

### Bug 4 — `resetValue` is hardcoded and not user-configurable
**Cause**: `ResetMetricsUseCase` writes `valueBool = false` for BOOLEAN daily-reset, and
`null` for everything else. There is no `resetValue` in config.

**Status**: ✅ Fixed. `resetValue: String` added to `CreateMetricUiState`. `PeriodResetFields` shows a right-aligned power-user control (BOOLEAN: Yes/No dropdown; NUMERIC/INTEGER: numeric input; other types: shows "blank"). `buildConfig()` writes `"resetValue"` when non-blank and `resetMode != "none"`. `ResetMetricsUseCase` reads it when constructing the reset `MetricEntry`.

### Bug 5 — BOOLEAN `stateMode: daily-reset` + `periodMode: never` is expressible
**Cause**: UI does not prevent this combination. Result is a metric that behaves identically
to `persist-until-changed` but is stored differently. Creates analysis ambiguity.

**Status**: ✅ Fixed. `withTypeDefaults()` in `CreateMetricViewModel.kt` resets `resetMode` to `"fixed"` when switching to BOOLEAN if the current combination is `resetMode="none"` and `entryBehavior="until-changed"`.

### Bug 7 — Rolling-window metrics incorrectly receive DB reset entries
**Cause**: `ResetMetricsUseCase.computeResetTimestamp()` has a `"rolling"` branch that fires
at `lastUserEntry.timestamp + windowMs` — the moment the last entry exits the window. This
was a misinterpretation of rolling semantics. Rolling is a pure query-time sliding window;
no DB entry is ever needed. The `lastUserEntry + windowMs` logic was never intentional.

**Effect**: Rolling metrics accumulate spurious `isReset=true` entries in the database.
These are harmless to query correctness (they are excluded from sums and goal checks) but
waste storage and create false history.

**Status**: ✅ Fixed. `computeResetTimestamp()` only handles `"fixed"`; no rolling branch exists. `needsResetEntries()` returns `effectiveResetMode() == "fixed"`.

### Bug 6 — DATA_MODEL.md is missing `isReset` and `isSummary` fields on `MetricEntry`
The actual `MetricEntry` model has both flags; the docs do not mention them.

**Status**: ✅ Fixed. Both fields documented in `DATA_MODEL.md`.

---

## 6. Redundancies in the current schema

1. **`stateMode: persist-until-changed`** (BOOLEAN) and **`periodMode: never`** (NUMERIC/STRING)
   both mean "no reset" but are expressed differently across types. Target: `resetMode: "none"` for all.

2. **`stateMode: daily-reset`** (BOOLEAN) and **`stateMode: reset`** (non-BOOLEAN) and
   **`accumulate: true`** (NUMERIC) all mean "this metric resets at a boundary" but use different
   keys with different names. Target: `resetMode: "fixed" | "rolling"` for all.

3. **BOOLEAN `stateMode: timestamped`** and **NUMERIC `accumulate: false, stateMode: persist`**
   both describe metrics where entries are standalone events / the value doesn't accumulate, but
   expressed via completely different mechanisms. Target: `entryBehavior: "timestamped"` for all.

4. **`accumulate` is a NUMERIC-only key** that conflates two things: (a) whether entries combine
   by summing, and (b) implicitly whether a reset is needed. In the target schema, `resetMode`
   handles (b) explicitly, and `accumulate` is purely about (a) — how entries combine within a period.

5. **`periodMode`** currently serves double duty: it sets the reset schedule AND acts as a
   "never reset" flag (`periodMode: never`). In the target schema, `resetMode` replaces both.
   `periodMode` as a key is eliminated; its values live in `resetMode` + period detail keys.

---

## 7. Reading function: migration bridge

To avoid a DB migration and support existing metrics, all readers go through a bridge function
that translates old config to the target model on the fly. New metrics written after the
schema update will use the new keys directly.

```kotlin
/**
 * Returns "none", "fixed", or "rolling" regardless of whether the config
 * was written with old or new keys.
 */
fun effectiveResetMode(cfg: JSONObject, inputType: Metric.InputType): String {
    // New key — if present, trust it.
    cfg.optString("resetMode", "").takeIf { it.isNotEmpty() }?.let { return it }

    // Legacy translation
    return when (inputType) {
        BOOLEAN -> when (cfg.optString("stateMode", "timestamped")) {
            "daily-reset" -> cfg.optString("periodMode", "fixed").let {
                if (it == "never") "none" else it
            }
            else -> "none"  // timestamped or persist-until-changed
        }
        NUMERIC, INTEGER -> when {
            cfg.optBoolean("accumulate", true) ->
                cfg.optString("periodMode", "fixed").let { if (it == "never") "none" else it }
            cfg.optString("stateMode", "") == "reset" ->
                cfg.optString("periodMode", "fixed").let { if (it == "never") "none" else it }
            else -> "none"
        }
        STRING, MULTIPLE_CHOICE, SURVEY ->
            if (cfg.optString("stateMode", "") == "reset")
                cfg.optString("periodMode", "fixed").let { if (it == "never") "none" else it }
            else "none"
        else -> "none"
    }
}

/**
 * Returns "until-changed" or "timestamped". Only meaningful when effectiveResetMode == "none".
 */
fun effectiveEntryBehavior(cfg: JSONObject, inputType: Metric.InputType): String {
    // New key — if present, trust it.
    cfg.optString("entryBehavior", "").takeIf { it.isNotEmpty() }?.let { return it }

    // Legacy translation
    return when (inputType) {
        BOOLEAN -> when (cfg.optString("stateMode", "timestamped")) {
            "timestamped"           -> "timestamped"
            "persist-until-changed" -> "until-changed"
            else                    -> "until-changed"  // daily-reset → not applicable; default to until-changed
        }
        NUMERIC, INTEGER ->
            // Legacy: accumulate=false with no stateMode = until-changed (show latest)
            if (cfg.optBoolean("accumulate", true)) "until-changed"
            else when (cfg.optString("stateMode", "persist-until-changed")) {
                "reset" -> "until-changed"  // not applicable (has reset); default to until-changed
                else    -> "until-changed"  // persist-until-changed
            }
        // STRING/MC/SURVEY default was always until-changed
        else -> "until-changed"
    }
}
```

---

## 8. Impact on needsResetEntries()

After migration bridge is in place, `needsResetEntries()` collapses to:

```kotlin
private fun needsResetEntries(metric: Metric, cfg: JSONObject): Boolean =
    effectiveResetMode(cfg, metric.inputType) == "fixed"
```

Rolling window metrics return `false` — they never need DB entries.
No type-specific branches. Clean and correct for all types.

The `"rolling"` branch in `computeResetTimestamp()` is deleted entirely.

---

## 9. Impact on applyStateMode()

After migration bridge, the BOOLEAN-specific branch in `applyStateMode()` can also be
unified. The only remaining BOOLEAN special case is that its reset entry carries
`valueBool = false` (the reset value), while other types carry null values. This special
case disappears once `resetValue` is a real config key.

Target (simplified):

```kotlin
private fun applyStateMode(entry, config, inputType, now, metricId): MetricEntry? {
    val cfg = safeCfg(config)
    return when (effectiveResetMode(cfg, inputType)) {
        "none" -> entry  // until-changed or timestamped: always show latest as-is

        "fixed" -> {
            // A real isReset=true DB entry was written at the boundary — trust it.
            if (entry?.isReset == true) return entry
            val cutoff = now - periodWindowMs(cfg, now)   // time since last anchor
            if (entry == null || entry.timestamp < cutoff) {
                // Before current period. Synthesise the reset value for display.
                // BOOLEAN: false. Others: null until resetValue config key exists.
                if (inputType == BOOLEAN) MetricEntry(metricId = metricId, timestamp = 0L, valueBool = false)
                else null
            } else entry
        }

        "rolling" -> {
            // No DB reset entry. Boundary is purely now - windowMs.
            // isReset entries do not exist for rolling; skip the isReset check.
            val cutoff = now - periodWindowMs(cfg, now)   // hours × 3_600_000
            if (entry == null || entry.timestamp < cutoff) null else entry
        }

        else -> entry
    }
}
```

The BOOLEAN special case (`valueBool = false`) remains in the `"fixed"` branch until
`resetValue` is a config key, at which point the synthesis becomes type-agnostic.

---

## 10. Files that need to change

| File | What changes |
|------|-------------|
| `CreateMetricViewModel.kt` | `CreateMetricUiState`: replace `stateMode`, `accumulate` (for reset decision), `periodMode` with `resetMode`, `entryBehavior`, `resetValue`. `buildConfig()`: write new keys. |
| `CreateMetricScreen.kt` | UI: unified "does it reset?" picker for all types; "until changed / timestamped" picker when no reset; `resetValue` field when reset. Remove BOOLEAN-specific stateMode picker. |
| `MetricDetailViewModel.kt` | Edit screen: load existing config into new UI state fields via bridge functions. |
| `ObservePanelsWithLatestEntriesUseCase.kt` | `applyStateMode()`: use `effectiveResetMode()`. `periodWindowMs()`: rename/refactor to `resetWindowMs()`. |
| `ResetMetricsUseCase.kt` | `needsResetEntries()`: replace body with `effectiveResetMode() != "none"`. |
| `PanelCard.kt` | Any reads of `accumulate` or `stateMode` from config — go through bridge. |
| `DATA_MODEL.md` | Add `isReset`, `isSummary` to `MetricEntry` table. Update config key docs to target schema. |

---

## 11. Decisions on previously open questions

- **`resetValue` UI exposure**: Hidden by default, available as a power-user option — same
  pattern as log-scale sliders. Not prominent in the create/edit flow but technically accessible.

- **`accumulate: true` without reset**: Valid and supported. A lifetime running total
  (`resetMode: none`, `accumulate: true`) is a real use case. `periodWindowMs` needs a
  `"none"` case that returns `Long.MAX_VALUE` (or equivalent "all time") so the sum query
  includes all entries.

- **Frequency goals require reset boundaries — applies to ALL types**: Frequency goals
  (`goalFrequencyCount`) use `isReset=true` entries as sub-period delimiters in
  `countQualifyingSubPeriods()`. This is not just a BOOLEAN concern — **all metric types
  can have frequency goals** (entries are entries regardless of type). A metric with
  `resetMode: "none"` has no sub-period boundaries, so `countQualifyingSubPeriods()` would
  count everything as one period. Guard needed: if a metric has a frequency goal configured,
  `resetMode` must not be `"none"`. Enforce in validation (save-time) and note in UI.

- **SURVEY reset entries**: Written to `MetricEntry` (simplest, most consistent). SURVEY
  metrics do not normally produce `MetricEntry` rows (they produce `SurveyResponse`), but
  a reset entry with `isReset=true` and null values fits the existing pattern and requires
  no new table or special handling.

- **Existing `daily-reset + periodMode: never` metrics in DB**: No beta users have this
  combination. The bridge function returning `"none"` for it is a clean migration with no
  behavioural impact on real data.
