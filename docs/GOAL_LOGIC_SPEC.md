# eumeter — Goal Logic Specification


> **Status:** Parts 1–9 and 11 fully implemented. Part 10 (GoalBuilder UI) built 2026-12-04, shared by phone and desktop in `ui-core/…/goal/` — see the status note at Part 10.
>
> **Implementation summary (as of 2026-05-29):**
> - Parts 1–3 (`GoalExpr` model, `GoalResult`, all atoms, composites, serializer): ✅ `domain/model/GoalExpr.kt`
> - Part 4 (single-metric evaluation, `GoalExprEvaluator`): ✅ `domain/usecase/GoalExprEvaluator.kt`
> - Part 5 (compound two-goal layers, `constituentSat`, `rawCheck`, `panelGoalExpr`): ✅ `ObservePanelsWithLatestEntriesUseCase.kt`
> - Part 6 (visual encoding — lerp color, slot arc-fill, dim-state full circle, value-hidden gating): ✅ `PanelCard.kt`, all content composables
> - Part 7 (backward compat — legacy keys still work, GoalExpr takes precedence): ✅
> - Part 8 (config JSON schema): ✅ `MetricConfigBridge.kt`
> - Part 9 (implementation touch points): ✅ all touch points complete
> - **Part 10 (GoalBuilder UI)**: built 2026-12-04, one shared implementation in `ui-core/…/goal/` (not yet tried on a device). See the status note at Part 10.
> - Part 11 (goal-expression history tables): ✅ `MetricGoalExprHistoryEntity`, `PanelGoalExprHistoryEntity`, DAO, DB migration
>
> Does not supersede existing saturation rules; backward-compatible.

---

## Quick Reference: Defaults

| Area | Default |
|---|---|
| **Reset period** | Configured per metric/panel. System default: daily at **04:00 local**. |
| **Goal window** | `"same"` — equals the metric's own reset period. Widen via `goalPeriodMode` / `goalPeriodHours` / `goalPeriodAnchor` (no `goalExpr` needed for this). |
| **Boolean goal** | `boolInPeriod`, `target: true`, `period: "reset"` — met if logged as true in the current reset period. |
| **Numeric goal** | `numLatest`, `direction: "over"`, `period: "reset"` — met if latest entry ≥ threshold in the current reset period. |
| **String / multiple-choice goal** | `strCount`, `count: 1`, `period: "reset"` — met if at least one entry exists in the current reset period. |
| **Compound front face (simple mode)** | `compoundMode: "all"` — front-face saturation = min of all constituent saturations. Each constituent evaluates against **its own** goal window independently; the compound aggregates. |
| **Changing a constituent's goal period** | Only affects that metric's saturation. The compound re-aggregates automatically. No extra compound config needed unless the front-face question itself must change (see Tier 3). |
| **Compound DIM_FACTOR (simple mode)** | Not present on the compound front face in simple mode. Sub-slots show each metric's own DIM_FACTOR state. |
| **`panelGoalExpr`** | Not set. Only needed when the compound front face must ask a question that is structurally different from aggregating constituent goal saturations (Tier 3). |
| **`ExcludeFilter` / sub-period slicing** | Not used unless frequency goals are configured. |

**Omitting any field uses the above defaults.**

---

## Goal System Tiers

Three levels of increasing complexity. Stop at whichever tier meets the need.

### Tier 1 — Simple goals, simple compound

Standard goal fields (goal value, direction, reset period, frequency count) write to legacy keys. Compound panels use `compoundMode: "any"` or `"all"`. No `goalExpr` or `panelGoalExpr` config is involved.

- **`any`**: compound saturation = max of constituent saturations — lights up fully once the best-performing constituent meets its goal.
- **`all`** (default): compound saturation = min — all constituents must meet their goals.
- Each constituent is evaluated against **its own** goal window and anchor, which are independent of each other and of the compound's reset period. The compound front face just aggregates whichever float saturations they produce.
- Sub-slots in the compound summary page show each metric's own saturation and DIM_FACTOR state.
- The compound front face has no DIM_FACTOR of its own in this mode — it is a continuous [0.0, 1.0] value.

### Tier 2 — Per-metric goal window customization

Change a constituent metric's `goalPeriodMode` from `"same"` (matches its reset period) to `"rolling"` (wider rolling window) or `"fixed"` (calendar anchor). Done in the metric's standard config; no GoalBuilder needed.

**Effect on the compound:** the metric's saturation now reflects progress over its new window. `compoundMode: any/all` re-aggregates the changed saturation automatically. Nothing about the compound itself changes — it still aggregates whatever each constituent produces.

Example: Metric A has a weekly rolling goal, Metric B has a per-reset goal. With `compoundMode: "any"`, the compound lights up as soon as either meets its own goal on its own timeline. The two goal windows do not need to align.

If the reset period and the goal window diverge (e.g. the metric resets daily but measures goal progress weekly), DIM_FACTOR applies to the individual metric's sub-slot: the weekly goal may be met, but the most recent reset period is not yet contributing, so the sub-slot shows the dimmed "done but not fresh" state. The compound front face simply receives that constituent's saturation (which is DIM_FACTOR × 1.0 = 0.85) and aggregates it as a float — no special compound logic required.

### Tier 3 — GoalExpr and panelGoalExpr (power-user)

Use `goalExpr` on a metric to express multi-condition or nested sub-period goals that cannot be expressed by legacy keys (Parts 2–4).

Use `panelGoalExpr` on a compound when the front-face question is structurally different from aggregating constituent saturations — for example, "did any metric actually get a new entry in the compound's own reset period?" rather than "is any constituent's long-running goal currently met?" (Parts 5.3–5.5).

Access via the GoalBuilder UI (Part 10). Users never see raw JSON.

---

## Motivation

The existing goal system (`SATURATION_SPEC.md`) supports one goal condition per metric and simple `any`/`all`/`custom` aggregation for compound panels. Three gaps require a richer model:

1. **Nested goals within a single metric** — e.g. "3 days with ≥ 4 entries per day, OR 4 days with ≥ 2 entries per day, excluding Saturdays" (see Example A, Part 4).
2. **Compound panel dual-goal problem** — a metric's *constituent goal* (its own goal window and schedule) is not the same question as *"did a new entry occur in the compound's own reset period?"* Both must be expressible independently.
3. **Compound summary visual encoding** — boolean slots in a summary page need their own visual language (full/unlit circles) reflecting constituent saturation state including DIM_FACTOR.

The solution is a composable **GoalExpr** tree attachable at the metric level and at the compound panel level.

---

## Part 1 — Core Concepts

### 1.1 GoalResult

Every GoalExpr evaluation produces:

```
GoalResult(
    saturation:    Float,   // [0.0, 1.0] — how far toward met
    met:           Boolean, // saturation >= 1.0
    dimState:      Boolean  // met across the goal window but NOT in the current
                            // reset period of the owning metric/panel
                            // (boolean-shaped atoms only; false for progress-style atoms)
)
```

`dimState` is a **UI-only** signal. It drives the DIM_FACTOR visual on panels and summary circles and is **never persisted** and **never used as an analytic signal** (see Part 11). Its semantics match the existing `goalMet && !doneThisReset` case in `SATURATION_SPEC.md`.

### 1.2 GoalExpr tree

A GoalExpr is either:
- A **GoalAtom** — a primitive measurement predicate
- A **GoalComposite** — `AND` or `OR` of child GoalExprs

Saturation composition:

| Composite | saturation | met | dimState |
|---|---|---|---|
| `AND` | `min(children.saturation)` | all children `met` | `met && any(child.dimState where child.met)` |
| `OR`  | `max(children.saturation)` | any child `met`    | `met && any(child.dimState where child.met)` |

The `dimState` rule is identical for AND and OR: a composite is dim only when it is itself `met` and at least one of the children that contributed to that decision is dim. A non-met composite is never dim.

**Empty `children`** is rejected at config time. Evaluators must treat a missing or empty list as a validation error rather than computing `min(∅)`/`max(∅)`.

### 1.3 Period context

Every atom names a period. Available period specifiers:

| Specifier | Window |
|---|---|
| `"reset"` | The **owning** metric or panel's current reset period (`[resetStart, now]`). "Owning" means: in a metric-level `goalExpr`, the metric's own reset; in a compound `panelGoalExpr`, the compound's own reset (Part 5). When the owning metric has `resetMode: "none"` (no scheduled reset), `"reset"` falls through to the metric's `goalPeriodMode`/`goalPeriodHours`/`goalPeriodAnchor`; if those are also absent, the window is all-time (`[0, now]`). |
| `"rolling:Nh"` | Rolling last N hours (`[now − Nh, now]`). Wall-clock; see §1.5 for DST notes. |
| `"fixed:ANCHOR"` | Hard-reset at the calendar anchor (same format as `periodResetAnchor`). |
| `"subPeriod"` | Only valid inside a `*SubPeriodFrequency` atom's `subGoal` — refers to the sub-period currently being evaluated. |

If a period specifier is omitted from an atom, it falls back to the owning metric/panel's own `goalPeriodMode`/`goalPeriodHours`/`goalPeriodAnchor` (existing SATURATION_SPEC.md keys).

**Per-metric independence.** Each metric configures its own reset period length *and* anchor independently. Two metrics with the same period length can still have different anchors (e.g. one weekly metric resets Monday 00:00 local, another resets Sunday 18:00 local). A compound panel has its own independent reset period and anchor. Examples in this spec that say "today", "daily", "this week" etc. are illustrations of one valid configuration — they are not properties of the goal system. "Reset period" is whatever the owning metric or panel has been configured with.

### 1.4 ExcludeFilter

An optional filter applied to sub-period slicing in frequency atoms. Matching sub-periods are skipped entirely (not counted toward the denominator *or* the numerator).

```json
{
  "daysOfWeek": [0, 6],     // 0 = Sunday … 6 = Saturday, local time
  "nthOccurrence": [5, -1]  // positive: Nth sub-period counted from the goal
                            //   window's anchor start (1 = first), stable under
                            //   rolling windows because anchored, not relative-to-now
                            // negative: Nth from the most recent sub-period
                            //   (-1 = current/last, -2 = previous, ...) — these
                            //   ARE relative-to-now and shift as time advances
}
```

Both keys are optional; omit to apply no filtering.

**Constraints (validated at config time):**
- `daysOfWeek` requires sub-periods that align to local calendar days. That means `subPeriod` must be `"day"` (or `"hours:24"` with an anchor that places boundaries at local midnight). Other configurations are rejected.
- `nthOccurrence` with positive indices requires the goal window to have a defined anchor start (i.e. `period` is `"fixed:..."` or the atom inherits a fixed-mode period). With a `rolling:Nh` window there is no stable anchor, so only negative indices are accepted.

### 1.5 Sub-period slicing, time zones, and DST

`*SubPeriodFrequency` atoms divide the goal window into sub-periods. Two questions must be answered explicitly: what *size* is a sub-period, and *where* do its boundaries fall?

**Sub-period size.** Specified by the `subPeriod` field, which is one of:

| Form | Meaning |
|---|---|
| `"day"` | One day of the record, from one day boundary to the next (DST-aware: 23h or 25h on transition days). The boundary is the time of day given below, not midnight. |
| `"week"` | Seven such days, beginning on the weekday given below. |
| `"month"` | One calendar month, beginning on the 1st at the day boundary. |
| `"hours:N"` | Fixed wall-clock duration of N hours (Double allowed). Not calendar-aware; DST transitions cause one slice per year to be 1h shorter/longer in wall-clock terms. |

**Sub-period anchor.** Boundaries are aligned by `subPeriodAnchor` (optional, same format as `periodResetAnchor`). If omitted:
- the **day boundary** is the time of day of the owning metric's fixed reset anchor when it has one, else the record's day-change time (Settings; 04:00 by default). A goal's day is then the tile's day: with a 04:00 day change an entry made at 01:30 belongs to the previous day in both;
- a **week** begins on the weekday `subPeriodAnchor` names (`"SUN 18:00"`), else on the record's week-start day, at the day boundary;
- a **month** begins on the 1st at the day boundary;
- a caller that tells the evaluator nothing gets midnight and Monday (`EvalContext.dayStartMinute`, `weekStart`);
- `hours:N` aligns to the goal window's anchor start when the period is `"fixed:..."`, and to `now` (sliding backward in N-hour chunks) when the period is `"rolling:..."`.

**Edge slices.** The two edges of the goal window are treated differently (changed 2026-12-07; both used to be excluded).

- The **leading** slice, the one the window's start cuts through, is **excluded** from numerator and denominator. Part of it lies outside the window, and what happened there is not the goal's business.
- The **trailing** slice, the one that contains `now`, **is a slice**, clipped to `now`. A day in progress in which the thing was done is a day it was done. While it was excluded, today's Yes counted only after the day ended, "7 days in the last week" could never be met (a rolling 168 h holds 6 whole days plus two partial ones) and "1 day in the last day" was always 0. Counting it keeps the ratio monotonic: a running slice that does not qualify yet can only come to qualify, it never takes a qualifying slice away.
- A slice with a real end is half-open, `[start, end)` on the entry's recorded wall clock: an entry on the boundary belongs to the slice that begins there. The running slice ends at `now` as an instant (§1.6).
- `dimState` ("met, but not yet in the current slice") reads the trailing slice, which is now always the running one.
- `hours:N` slices are stepped back from `now`, so the last of them always ends at `now` and there is no partial trailing slice; the partial leading one is excluded.

**DST and time zones.** All calendar units resolve in the device's current local time zone. A goal evaluated in one zone and re-evaluated in another may produce different sub-period boundaries; this is intentional but must be considered by analytics (Part 11).

**Backward-compat shorthand.** The earlier `subPeriodHours: Double` key is accepted and is equivalent to `subPeriod: "hours:N"` with no anchor. New configs should prefer `subPeriod`.

### 1.6 States and events, and windows that end now (2026-12-07)

**A state stands; an event happens.** A metric whose entry semantics are `state` (a value that holds until changed) is true for as long as the value stands, not only at the moment an entry was made: an entry is a change point. A window or slice with no entry is not empty for such a metric; whatever stood, stood. A metric whose semantics are `event` is the opposite: only entries are facts and an empty period is zero. The evaluator is told which it is reading (`EvalContext.owner.holds`, and per metric for `rawCheck` leaves in `EvalContext.metricFacts`); told nothing, it reads events.

For a state metric:

- The **value of a window or slice** (`boolInPeriod`, `numLatest`, `strLatestIs`, each slice of `boolSubPeriodFrequency`, and a sub-goal's latest-value atom on `subPeriod`) is the newest entry inside it; failing that, the newest entry before it, provided that value still stood at some moment inside: not cleared by the metric's own reset before the window began (a fixed anchor, or a rolling window running out; the shared `standsUntil` rule) and not cleared by a reset row written after it. A Yes set on Monday and left alone is a Yes on every day since, until something changes or clears it.
- **What a reset leaves.** A yes/no state with a fixed reset shows a value on its tile in a period nobody has touched: the reset row's value, or No where no row is written yet. Where nothing stands in a window, that is the window's value, so a goal of "No" is met when the tile shows No. For a past slice this applies only once the metric has a row; days before the metric was used have no value. Every other metric shows nothing in an untouched period, and nothing is made up for it.
- `numSum` does not add values that do not add (a weight entered twice): it reads the value standing in the window.
- `numAverage` weighs each value by how long it stood inside the window, from its entry (or the window's start, for the value carried in) to the next entry, the metric's reset, or the window's end.
- Counting atoms (`boolCount`, `numCount`, `strCount`) count entries for every metric, as before.
- **The old-style frequency goal on a metric with no reset** (2026-12-08, second pass). "Yes in at least N periods" counts the metric's own periods, and a metric with no reset has none: the window is one stretch, so N > 1 could never be met. For N > 1 the periods are the record's days (the day-change time), a value that holds counting on every day it stood, and the goal reads "Yes on at least N days". N = 1 keeps the one stretch (what stands now, or the last answer). The same legacy numeric goal ("latest value over/under X" with a goal window wider than the reset) reads a held value still standing on the tile when the window holds no entry.

**A window that ends at now** (`reset`, `rolling:Nh`, `fixed:ANCHOR`, the default, and the running slice) has its lower bound measured as before (the entry's recorded wall clock for a fixed anchor or a calendar slice, the instant for a rolling span) and its upper bound on the entry's **instant**: `timestamp <= now`. The upper bound used to be the wall clock too, so an entry logged at 20:00 in Tokyo and read at 12:00 in London was outside every goal window until 20:00 London, while the tile showed it.

---

## Part 2 — Atomic Predicates

### 2.1 Boolean atoms

These apply to metrics of type `BOOLEAN`. The metric's `resetMode` and `entryBehavior` config values affect which atom makes semantic sense per use case but do not restrict which atoms are valid. A `BOOLEAN` with `resetMode: "fixed"` or `"rolling"` resets on a schedule; one with `resetMode: "none"` is either `entryBehavior: "until-changed"` (current value persists) or `entryBehavior: "timestamped"` (each tap is a discrete event). See `METRIC_ENTRY_SEMANTICS.md §3` for the full schema.

---

#### `boolInPeriod`

*Is the latest qualifying entry in the period equal to `target`?*

```json
{
  "op": "boolInPeriod",
  "target": true,
  "period": "reset"
}
```

| Field | Type | Default |
|---|---|---|
| `target` | Boolean | `true` |
| `period` | Period | metric's own goal period |

**Saturation:** `0.0` or `1.0` (binary).  
**DIM_FACTOR:** if `period = "reset"` and `target` was met in a wider `goalWindow` but not in the current reset period → `dimState = true`, `saturation = DIM_FACTOR`.

---

#### `boolCount`

*Were there at least `count` entries with value = `target` in the period?*

```json
{
  "op": "boolCount",
  "target": true,
  "count": 3,
  "period": "rolling:168h"
}
```

| Field | Type | Default |
|---|---|---|
| `target` | Boolean | `true` |
| `count` | Int ≥ 1 | required |
| `period` | Period | metric's own goal period |

**Saturation:** `clamp(n / count, 0, 1)` where `n` = number of qualifying entries.  
**DIM_FACTOR:** none (progress-style atom, not binary).

Useful for boolean metrics in `timestamped` mode where each press is a distinct event (e.g. "logged 3 exercise sessions this week").

---

#### `boolSubPeriodFrequency`

*In at least `count` sub-periods within the goal window, did the latest entry equal `target`?*

```json
{
  "op": "boolSubPeriodFrequency",
  "target": true,
  "count": 5,
  "subPeriod": "day",
  "period": "rolling:168h",
  "excludeFilter": { "daysOfWeek": [0, 6] }
}
```

| Field | Type | Default |
|---|---|---|
| `target` | Boolean | `true` |
| `count` | Int ≥ 1 | required |
| `subPeriod` | SubPeriod (§1.5) | the owning metric's reset period expressed as a SubPeriod |
| `subPeriodAnchor` | Anchor | see §1.5 |
| `period` | Period | owning metric's goal period |
| `excludeFilter` | ExcludeFilter | none |

**Saturation:** `clamp(qualifyingSubPeriods / count, 0, 1)`.  
**DIM_FACTOR:** applies when `saturation = 1.0` (goal met) but the owning metric's current reset period does not itself qualify → `dimState = true`, visual = DIM_FACTOR.

---

### 2.2 Numeric / Integer atoms

These apply to `NUMERIC` and `INTEGER` metrics. All existing goal modes from `SATURATION_SPEC.md` map to atoms here.

---

#### `numLatest`

*Is the latest entry in the period ≥ / ≤ the threshold?*

```json
{
  "op": "numLatest",
  "threshold": 10000,
  "direction": "over",
  "period": "reset"
}
```

Maps to: `goalValue + goalDirection + accumulate:false` (existing keys).

**Saturation:** as per existing latest-value formula in `SATURATION_SPEC.md`.  
**DIM_FACTOR:** none.

---

#### `numSum`

*Does the sum of entries in the period reach `target`?*

```json
{
  "op": "numSum",
  "target": 10000,
  "period": "rolling:24h"
}
```

Maps to: `goalValue + accumulate:true` (existing keys).

**Saturation:** `clamp(sum / target, 0, 1)`.  
**DIM_FACTOR:** none.

---

#### `numCount`

*Are there at least `count` entries in the period?* Optionally filtered by value condition.

```json
{
  "op": "numCount",
  "count": 3,
  "period": "rolling:168h",
  "valueFilter": { "over": 0 }
}
```

`valueFilter` shapes (all optional; omit = count all entries):

```json
{ "over":    N }   // entry > N
{ "under":   N }   // entry < N
{ "equals":  N }   // entry == N
{ "between": [lo, hi] }  // lo ≤ entry ≤ hi
```

Maps to: `goalCount` (existing key, no valueFilter).

**Saturation:** `clamp(n / count, 0, 1)`.  
**DIM_FACTOR:** none.

---

#### `numAverage`

*Is the rolling average of entries in the period ≥ / ≤ the threshold?*

```json
{
  "op": "numAverage",
  "threshold": 7.5,
  "direction": "over",
  "period": "rolling:168h"
}
```

**Saturation:**
- `"over"`: if `threshold <= 0`, `saturation = 1.0` when `avg >= threshold` else `0.0` (degenerate target). Otherwise `clamp(avg / threshold, 0, 1)` with `avg` treated as `0` when `avg < 0`.
- `"under"`: `met` iff `avg <= threshold`. `saturation = 1.0` when met; otherwise `clamp(threshold / avg, 0, 1)` when `avg > 0`, and `1.0` when `avg <= 0` (already under any non-negative threshold).

**DIM_FACTOR:** none.  
**Empty period:** `saturation = 0.0` regardless of direction. No entries means no evidence of meeting the goal.  
**Domain note:** For metrics with negative values, use `numLatest` or a `valueFilter`-shaped count, not `numAverage`.

---

#### `numSubPeriodFrequency`

*In at least `count` sub-periods within the goal window, does `subGoal` evaluate to `met = true`?*

```json
{
  "op": "numSubPeriodFrequency",
  "count": 3,
  "subPeriod": "day",
  "period": "rolling:168h",
  "excludeFilter": { "daysOfWeek": [6] },
  "subGoal": {
    "op": "numCount",
    "count": 4,
    "period": "subPeriod"
  }
}
```

The `subGoal` uses `"period": "subPeriod"` to refer to the slice being evaluated. Any GoalExpr is valid as `subGoal`, including nested composites.

**Saturation:** `clamp(qualifyingSubPeriods / count, 0, 1)`.  
**DIM_FACTOR:** none (progress-style).



---

### 2.3 String / Multiple Choice atoms

These apply to `STRING` and `MULTIPLE_CHOICE` metrics.

---

#### `strCount`

*Are there at least `count` entries in the period?* Optionally filtered by value.

```json
{
  "op": "strCount",
  "count": 5,
  "period": "rolling:168h",
  "valueFilter": { "in": ["Done", "Partial"] }
}
```

`valueFilter` shapes:

```json
{ "is":    "X" }            // exactly equals X
{ "in":    ["X","Y","Z"] }  // is one of the set
{ "not":   "X" }            // is not X
{ "notIn": ["X","Y"] }      // is not any of the set
```

Maps to: `satisfactionCount` (existing key, no valueFilter).

**Saturation:** `clamp(n / count, 0, 1)`.  
**DIM_FACTOR:** none.

---

#### `strLatestIs`

*Is the latest entry in the period one of the given values?*

```json
{
  "op": "strLatestIs",
  "values": ["Done", "Partial"],
  "period": "reset"
}
```

**Saturation:** `0.0` or `1.0` (binary).  
**DIM_FACTOR:** same rule as `boolInPeriod` — if met in a wider goal window but not in reset period → `dimState = true`.

---

#### `strSubPeriodFrequency`

*In at least `count` sub-periods, does `subGoal` evaluate to `met = true`?*

```json
{
  "op": "strSubPeriodFrequency",
  "count": 4,
  "subPeriod": "day",
  "period": "rolling:168h",
  "subGoal": {
    "op": "strCount",
    "count": 2,
    "period": "subPeriod",
    "valueFilter": { "not": "Skip" }
  }
}
```

Same structure as `numSubPeriodFrequency`.

---

## Part 3 — Composite Expressions

### 3.1 AND

```json
{
  "op": "and",
  "children": [ <GoalExpr>, <GoalExpr>, ... ]
}
```

- `saturation` = `min(children.saturation)`
- `met` = all children `met`
- `dimState` = `met && any(child.dimState where child.met)`

### 3.2 OR

```json
{
  "op": "or",
  "children": [ <GoalExpr>, <GoalExpr>, ... ]
}
```

- `saturation` = `max(children.saturation)`
- `met` = any child `met`
- `dimState` = `met && any(child.dimState where child.met)`

`children` must be non-empty (§1.2). Evaluators reject empty composites at config time.

### 3.3 Saturation semantics under AND/OR

AND and OR follow the same principle as `SatRule.evaluateFloat` (already in `SATURATION_SPEC.md`). This is the same logic, extended down to the atom level. No new combinatorics — just a recursive tree.

The `dimState` rule is uniform: a composite is dim only when it is itself `met` *and* at least one of its `met` children is dim. A composite that is not yet met is never dim, regardless of children. This matches the user mental model: "dim" means "already done across the window, but the current reset slot is not contributing" — a concept that only exists once the overall goal has been reached.

---

## Part 4 — Single-Metric Nested Goal Examples

### Example A: "3 days with ≥ 4 answers per day OR 4 days with ≥ 2 completions per day, not counting Saturdays" (STRING metric)

```json
{
  "goalExpr": {
    "op": "or",
    "children": [
      {
        "op": "strSubPeriodFrequency",
        "count": 3,
        "subPeriod": "day",
        "period": "rolling:168h",
        "excludeFilter": { "daysOfWeek": [6] },
        "subGoal": { "op": "strCount", "count": 4, "period": "subPeriod" }
      },
      {
        "op": "strSubPeriodFrequency",
        "count": 4,
        "subPeriod": "day",
        "period": "rolling:168h",
        "excludeFilter": { "daysOfWeek": [6] },
        "subGoal": { "op": "strCount", "count": 2, "period": "subPeriod" }
      }
    ]
  }
}
```

Saturation = `max` of two branches. Whichever condition is closer to being met drives the colour.

---


### Example B: "Log steps ≥ 8 000 in one reset AND weigh in at least once in another" (two NUMERIC metrics — compound, but same idea applies within a compound's constituent goal config per metric)

Each metric has its own independent `goalExpr`; the compound aggregates them. No change needed at this level.

---

### Example C: "Mood ≥ 7 on average this week AND logged at least 5 times" (NUMERIC metric)

```json
{
  "goalExpr": {
    "op": "and",
    "children": [
      { "op": "numAverage", "threshold": 7, "direction": "over", "period": "rolling:168h" },
      { "op": "numCount", "count": 5, "period": "rolling:168h" }
    ]
  }
}
```

Saturation = min of the two. Both conditions must be met before the panel goes fully lit.

---

## Part 5 — Compound Panels: Two Goal Layers

### 5.1 The problem

A compound panel contains multiple metrics, each with its own goal schedule, reset period length, and reset anchor — these may all differ between metrics in the same compound and from the compound itself.

In **Tiers 1–2** (simple mode), the compound front face answers one question: what is the aggregate of constituent goal saturations? Each constituent evaluates against its own goal window; the compound takes the min, max, or custom combination.

In **Tier 3** (`panelGoalExpr`), a second, independent question can be asked of the compound's front face — for example, *"did at least one constituent actually receive a new entry in the compound's own reset period?"* — which is structurally different from *"is any constituent's long-running goal currently met?"* and cannot be expressed by aggregating constituent saturations alone. The compound's reset period for this purpose is configured independently of all constituent reset periods.

### 5.2 Layer 1: Constituent goal display (Tiers 1–3)

Each metric slot in the compound evaluates its **own** goal — via legacy keys or `goalExpr` — against its **own** goal window. The resulting `GoalResult` (saturation + dimState) drives the sub-slot visual in the compound's summary page.

This is unchanged from the existing per-metric saturation system. The compound does not re-evaluate constituent goals; it only reads their results.

**Compound front face in simple mode (Tiers 1–2):** the front-face saturation is computed directly from constituent `GoalResult.saturation` values:

```
compoundSaturation = when (compoundMode) {
    "any"    →  max(constituentSaturations)
    "all"    →  min(constituentSaturations)   // default
    "custom" →  SatRule.evaluateFloat(constituentSaturations)
}
```

This aggregation is purely over the constituent saturations as-computed — each constituent's goal window, anchor, and reset are its own business. If a constituent has a weekly goal and another has a per-reset goal, the compound simply takes whatever float each produces at the moment of evaluation. The compound has no dimState of its own in this mode.

### 5.3 Layer 2: Panel-level goal (`panelGoalExpr`) — Tier 3 only

The compound panel gains an optional `panelGoalExpr` key (stored in the compound's own config JSON). This is a GoalExpr that is evaluated using the compound's reset period as the base context.

Within `panelGoalExpr`, leaf atoms come in two forms:

#### `constituentSat`

Use the constituent metric's own goal `GoalResult` (Layer 1) as a leaf value.

```json
{ "op": "constituentSat", "metricId": 42 }
```

- `saturation` = constituent's `GoalResult.saturation`
- `met` = constituent's `GoalResult.met`
- `dimState` = constituent's `GoalResult.dimState` (passes through, so the panel composite can go dim when a constituent does)

#### `rawCheck`

Evaluate a fresh GoalExpr directly against the named metric's entry history, using the **compound panel's** reset/period context rather than the metric's own.

```json
{
  "op": "rawCheck",
  "metricId": 42,
  "check": {
    "op": "boolInPeriod",
    "target": true,
    "period": "reset"
  }
}
```

`rawCheck` asks: *"ignoring this metric's own wider goal — did a qualifying entry occur in the compound's reset window?"*

**Resolution rules inside `check`:**
- `"reset"` resolves to the **compound panel's** current reset period (set by `panelGoalPeriodMode`/`Hours`/`Anchor`, or by the compound's reset period if those are absent), never to metric `42`'s reset.
- An omitted `period` defaults to that same compound-panel period.
- Other period forms (`"rolling:Nh"`, `"fixed:..."`) work as usual.

**Typing:** `check` may be any GoalExpr (atom or composite), but every atom inside must be valid for the referenced metric's base type (e.g. a `numCount` is only valid when `metricId` points to a NUMERIC/INTEGER metric). Validated at config time and again at evaluation time; invalid combinations are rejected, not silently treated as `saturation = 0`.

---

### 5.4 Example: mixed-cadence routine compound

> Example user configuration (one of many possible): "I track two habits: **meditate** (a once-per-day goal that resets at local midnight) and **call family** (a once-per-week goal that resets Sunday 18:00). They're grouped into a compound 'Routines' panel whose own reset is daily at local midnight.
> - Inside the compound: show each metric's own progress against its own schedule.
> - Front face: light up if at least one was done in the compound's current reset period."

Note how all three reset windows in this example are independent: meditate's, call-family's, and the panel's. The spec does not assume they align.

**Meditate metric config:**
```json
{
  "goalExpr": {
    "op": "boolSubPeriodFrequency",
    "target": true, "count": 1,
    "subPeriod": "day", "period": "rolling:24h"
  }
}
```

**Call family metric config:**
```json
{
  "goalExpr": {
    "op": "boolSubPeriodFrequency",
    "target": true, "count": 1,
    "subPeriod": "day", "period": "rolling:168h"
  }
}
```

**Compound panel config — `panelGoalExpr`:**
```json
{
  "panelGoalExpr": {
    "op": "or",
    "children": [
      { "op": "rawCheck", "metricId": 1, "check": { "op": "boolInPeriod", "target": true, "period": "reset" } },
      { "op": "rawCheck", "metricId": 2, "check": { "op": "boolInPeriod", "target": true, "period": "reset" } }
    ]
  }
}
```

Result:
- **Call family** sub-slot inside the compound: if the call happened earlier in the metric's weekly goal window but not in its current reset period → DIM_FACTOR state (met across window, not in current reset).
- **Front face**: 0.0 in the compound's current reset period if neither metric has been logged in it; 1.0 the moment either is logged in that window.
- **Meditate** sub-slot: 1.0 if done in meditate's current reset period, 0.0 if not.

---

### 5.5 Compound's own independent goal schedule

The compound panel can also specify `panelGoalPeriodMode`, `panelGoalPeriodHours`, `panelGoalPeriodAnchor` (same format as metric goal period keys). This sets the period for `"reset"` within `panelGoalExpr` atoms, independently of both the compound's reset period and any constituent metric's schedule. When these are absent, `"reset"` inside `panelGoalExpr` resolves to the compound's reset period.

Example (one possible configuration): a compound's reset period is daily, but its front-face goal checks whether "at least one happened in the last 168 hours":

```json
{
  "panelGoalExpr": {
    "op": "or",
    "children": [
      { "op": "rawCheck", "metricId": 1, "check": { "op": "boolInPeriod", "target": true, "period": "rolling:168h" } },
      { "op": "rawCheck", "metricId": 2, "check": { "op": "boolInPeriod", "target": true, "period": "rolling:168h" } }
    ]
  }
}
```

Or use `panelGoalPeriodMode: "rolling"` + `panelGoalPeriodHours: 168` to set a compound-wide goal window and reference `"reset"` in atoms.

---

### 5.6 Backward compatibility for existing compound modes

When no `panelGoalExpr` is present, compound behaviour falls back to the current `compoundMode` (`any`/`all`/`custom`) as specified in `SATURATION_SPEC.md`. No changes required to existing data.

Shorthands that translate directly:
- `"compoundMode": "any"` ≡ `{ "op": "or", "children": [{ "op": "constituentSat", "metricId": N }, ...] }`
- `"compoundMode": "all"` ≡ `{ "op": "and", "children": [...] }`

---

## Part 6 — Visual Encoding

**Value-hidden rule (applies everywhere in this part).** If a metric is configured to hide its value, its slot is blank in all visual contexts — compound summary sub-slot, home data column, everywhere. No arc, no circle, no indicator of any kind. This is absolute: goal state for a hidden metric is never visually exposed, regardless of whether the metric still contributes to a compound's saturation calculation behind the scenes.

### 6.1 Slot indicator by type (compound summary)

| Metric type | Indicator shape | State mapping |
|---|---|---|
| `BOOLEAN` | Filled / unfilled circle | See §6.2 |
| `NUMERIC` / `INTEGER` | Partial fill arc (like a small pie) | saturation → fill level |
| `STRING` / `MULTIPLE_CHOICE` | Partial fill arc | saturation → fill level |

### 6.2 Boolean slot states

Four discrete states, mirroring the subpanel's own colour:

| State | Visual | Condition |
|---|---|---|
| **Complete + fresh** | Fully lit circle (metric's `completeColor`) | `met = true` AND `dimState = false` |
| **Complete + dim** | Filled circle in DIM_FACTOR shade (faded `completeColor`) | `met = true` AND `dimState = true` |
| **In progress** | Partially lit circle (arc fill ∝ saturation) | `met = false` AND `saturation > 0` |
| **Not started** | Unlit circle (metric's `incompleteColor`) | `saturation = 0` |

The colour of each slot circle is derived from the constituent metric's own `completeColor` / `incompleteColor`. The slot's visual always reflects Layer 1 (constituent goal result) regardless of the compound's front-face `panelGoalExpr`.

*In progress* state uses a partial arc fill on the circle (0–100% of the circle's circumference) proportional to saturation, matching the same lerp that drives the subpanel's own colour.

### 6.3 Non-boolean slot states

| State | Visual | Condition |
|---|---|---|
| **Null** | Unlit circle (`incompleteColor`) | No entry since reset (`saturation = 0`, no entries). Visually identical to §6.2 "not started". |
| **In progress** | Partial fill arc (∝ saturation) | `saturation > 0`, `met = false` |
| **Complete** | Full arc (`completeColor`) | `met = true` |

Colour lerps from `incompleteColor` to `completeColor` proportional to saturation, exactly as on the subpanel face. The unlit circle for the null state (no entries at all) is visually the same as saturation = 0 with entries — they are the same goal state from the compound's perspective.

### 6.4 Compound front face

The compound's front face colour is driven by `panelGoalExpr.saturation` (Layer 2) when `panelGoalExpr` is defined, or by the existing `compoundSaturation` fallback (§5.6). DIM_FACTOR on the front face applies when `dimState = true` in the `panelGoalExpr` result.

### 6.5 Home data column

The data cell shown next to each metric in the main home list. Value-hidden metrics show a blank slot per the rule at the top of Part 6.

| Condition | Visual |
|---|---|
| **Has goal** | Goal indicator (arc / circle at saturation level) + value alongside for non-boolean when entry exists in the current reset period. See rendering by type below. |
| **No goal, no entry since reset** | Incomplete circle (`incompleteColor`) |
| **No goal, entry exists** | Value displayed |

**Has-goal rendering by type:**

| Type | Value display | Goal indicator |
|---|---|---|
| `BOOLEAN` | — (indicator *is* the display) | 4-state circle per §6.2 |
| `NUMERIC` / `INTEGER` | Latest entry value when present, nothing when absent | Progress arc proportional to saturation |
| `STRING` / `MULTIPLE_CHOICE` | Latest entry when present, nothing when absent | Progress arc proportional to saturation |

For goal-bearing metrics the arc at `saturation = 0` already looks like the incomplete circle — no separate null check is needed or applied. `saturation = 0` covers both "no entry this reset period" and "entry that doesn't meet the goal"; both are goal-unsatisfied and look the same.

**Divergence when goal window ≠ reset period.** When a metric's goal window is wider than its reset period (Tier 2), the arc reflects the wider window while the value shown is from the current reset period. No entry in the current reset period → no value shown, but the arc may be non-zero (progress from earlier in the goal window is real). This is correct — the arc answers "how is the goal going?" and the value answers "what was logged this reset period?" — but it should be surfaced clearly in the UI (see §10.5 PeriodPicker tooltip).

The incomplete circle for no-goal / no-entry metrics signals "this metric would show something here but nothing has been logged yet this reset period."

---

## Part 7 — Backward Compatibility

All existing metric config keys remain supported. When `goalExpr` is absent, the existing key-based logic applies unchanged (see `SATURATION_SPEC.md`). When `goalExpr` is present, it takes precedence over all legacy keys for that metric.

Legacy key → GoalAtom equivalences:

| Legacy keys | Equivalent GoalAtom |
|---|---|
| `goalValue` (BOOLEAN) | `boolInPeriod { target: goalValue, period: goalWindow }` |
| `goalFrequencyCount` + `goalFrequencyTarget` | `boolSubPeriodFrequency { target, count: goalFrequencyCount, subPeriod: "hours:N", period: goalWindow }` where N comes from `periodHours` (rolling) or is derived from the fixed anchor period. Calendar-unit equivalent when the metric's reset is calendar-aligned. |
| `goalValue` + `goalDirection: "over"` + `accumulate: false` | `numLatest { threshold: goalValue, direction: "over", period: goalWindow }` |
| `goalValue` + `goalDirection: "under"` + `accumulate: false` | `numLatest { threshold: goalValue, direction: "under", period: goalWindow }` |
| `goalValue` + `accumulate: true` | `numSum { target: goalValue, period: goalWindow }` |
| `goalCount` (NUMERIC/INTEGER) | `numCount { count: goalCount, period: goalWindow }` |
| `satisfactionCount` (STRING/MULTIPLE_CHOICE) | `strCount { count: satisfactionCount, period: goalWindow }` |

`goalWindow` above = the resolved goal period from `goalPeriodMode`/`goalPeriodHours`/`goalPeriodAnchor` (existing keys, unchanged).

**Notes on frequency goals:**
- The legacy `goalFrequencyCount` key was BOOLEAN-only. NUMERIC and STRING/MULTIPLE_CHOICE types express frequency goals exclusively via `*SubPeriodFrequency` atoms in `goalExpr`.
- `goalFrequencyCount` requires `effectiveResetMode(cfg, inputType) != "none"`. The legacy implementation uses `isReset=true` DB entries as sub-period delimiters; a metric with no reset never writes these entries, so `countQualifyingSubPeriods()` would treat the entire history as one period. Validated at config save time. (See `METRIC_ENTRY_SEMANTICS.md §11`.)
- New `*SubPeriodFrequency` GoalAtoms use pure calendar-time sub-period slicing and do **not** require `resetMode != "none"` — they work correctly via their explicit `period` and `subPeriod` parameters regardless of the metric's reset configuration.

---

## Part 8 — Config JSON Schema Summary

### Metric config additions

```json
{
  "goalExpr": <GoalExpr>   // takes precedence over all legacy goal keys
}
```

All legacy goal-evaluation keys (`goalValue`, `goalDirection`, `goalCount`, `satisfactionCount`, `goalFrequencyCount`, `goalFrequencyTarget`, `goalPeriodMode`, `goalPeriodHours`, `goalPeriodAnchor`) remain valid when `goalExpr` is absent.

The metric's reset/behavior config keys (`resetMode`, `entryBehavior`, `periodHours`, `periodResetAnchor`, `accumulate`) are **orthogonal** to goal evaluation — they describe how the metric stores and displays data, not what the goal condition is. They remain valid and in force regardless of whether `goalExpr` is present. `accumulate` in particular is still a current metric-config key (controlling summation for NUMERIC/INTEGER with `resetMode != "none"`), not a legacy goal key; it is listed in the legacy mapping table only because it was historically used as a discriminator to infer which goal type the user intended.

### Compound panel config additions

```json
{
  "panelGoalExpr":         <GoalExpr>,   // front-face goal (§5.3)
  "panelGoalPeriodMode":   "same" | "rolling" | "fixed",
  "panelGoalPeriodHours":  Double,
  "panelGoalPeriodAnchor": String
}
```

Existing `compoundMode` (`any`/`all`/`custom`) and `satRule` keys remain the fallback when `panelGoalExpr` is absent.

### GoalExpr node shapes

```
GoalExpr =
    | { "op": "boolInPeriod",            "target"?: Boolean, "period"?: Period }
    | { "op": "boolCount",               "target"?: Boolean, "count": Int, "period"?: Period }
    | { "op": "boolSubPeriodFrequency",  "target"?: Boolean, "count": Int,
        "subPeriod": SubPeriod, "subPeriodAnchor"?: String,
        "period"?: Period, "excludeFilter"?: ExcludeFilter }
    | { "op": "numLatest",               "threshold": Double, "direction": "over"|"under", "period"?: Period }
    | { "op": "numSum",                  "target": Double, "period"?: Period }
    | { "op": "numCount",                "count": Int, "period"?: Period, "valueFilter"?: NumericValueFilter }
    | { "op": "numAverage",              "threshold": Double, "direction": "over"|"under", "period"?: Period }
    | { "op": "numSubPeriodFrequency",   "count": Int,
        "subPeriod": SubPeriod, "subPeriodAnchor"?: String,
        "period"?: Period, "excludeFilter"?: ExcludeFilter, "subGoal": GoalExpr }
    | { "op": "strCount",                "count": Int, "period"?: Period, "valueFilter"?: StringValueFilter }
    | { "op": "strLatestIs",             "values": [String], "period"?: Period }
    | { "op": "strSubPeriodFrequency",   "count": Int,
        "subPeriod": SubPeriod, "subPeriodAnchor"?: String,
        "period"?: Period, "excludeFilter"?: ExcludeFilter, "subGoal": GoalExpr }
    | { "op": "and",                     "children": [GoalExpr, ...] }   // children non-empty
    | { "op": "or",                      "children": [GoalExpr, ...] }   // children non-empty
    | { "op": "constituentSat",          "metricId": Long }                  // compound panelGoalExpr only
    | { "op": "rawCheck",                "metricId": Long, "check": GoalExpr }  // compound panelGoalExpr only

Period    = "reset" | "subPeriod" | "rolling:Nh" | "fixed:ANCHOR"
SubPeriod = "day" | "week" | "month" | "hours:N"     // see §1.5
ExcludeFilter = { "daysOfWeek"?: [Int], "nthOccurrence"?: [Int] }

// Value filters are tagged unions — exactly one key from the chosen variant.
// Configs with multiple keys set are rejected at load time.
NumericValueFilter =
    | { "kind": "over",    "value": Double }
    | { "kind": "under",   "value": Double }
    | { "kind": "equals",  "value": Double }
    | { "kind": "between", "value": [Double, Double] }
StringValueFilter =
    | { "kind": "is",    "value": String }
    | { "kind": "in",    "value": [String] }
    | { "kind": "not",   "value": String }
    | { "kind": "notIn", "value": [String] }

// Backward-compat: the previous bare-key forms
//   { "over": N }, { "in": [...] }, etc.
// are accepted on input and normalised to the tagged form. Bare-key configs
// with more than one filter key set are rejected.
```

**Backward-compat keys.** Older configs using `subPeriodHours: Double` are accepted and treated as `subPeriod: "hours:N"` with no `subPeriodAnchor`. New configs and the GoalBuilder write the new shape.

---

## Part 9 — Implementation Touch Points

These extend (not replace) the touch points in `SATURATION_SPEC.md §Implementation Touch Points`.

1. **`GoalExpr` sealed class hierarchy** (`domain/model/`) — one sealed class per node shape; `GoalResult` data class; `SubPeriod` and `*ValueFilter` sealed classes. Serialization via a new `GoalExprSerializer` (JSON ↔ sealed class; lives in data layer). Serializer enforces non-empty composite children, tagged-union filter shapes, and `subPeriod`/`excludeFilter` compatibility (§1.4, §1.5).

2. **`GoalExprEvaluator`** (`domain/usecase/`) — pure function `evaluate(expr: GoalExpr, history: List<MetricEntry>, now: Long, ownerResetStart: Long, ownerResetEnd: Long, zoneId: ZoneId): GoalResult`. Recursive; handles all atoms and composites. The `owner*` parameters resolve `"reset"` for whichever context (metric or compound panel) owns this expression; `zoneId` is used for calendar-aligned `SubPeriod` slicing. Replaces the per-type inline saturation formulas in `ObservePanelsWithLatestEntriesUseCase` for metrics with `goalExpr` present.

3. **`GoalExprEvaluator` for compound panels** — an overload that takes a `Map<Long, List<MetricEntry>>` (constituent metric histories) and a `Map<Long, GoalResult>` (constituent saturations, for `constituentSat` leaves). Evaluates `panelGoalExpr`.

4. **`ObservePanelsWithLatestEntriesUseCase`** — after computing constituent `GoalResult`s (Layer 1), compute `panelGoalResult` (Layer 2) using the compound overload when `panelGoalExpr` is present. Populate new `PanelWithMetrics.panelGoalResult` field.

5. **Compound summary composable** — new composable rendering the summary grid. Boolean slots: circle with four visual states (§6.2). Non-boolean: mini arc. Each slot reads from `PanelWithMetrics.metricSaturation[id]` and `metricDimState[id]`.

6. **`PanelWithMetrics`** — add `metricDimState: Map<Long, Boolean>` (default `emptyMap()`) and `panelGoalResult: GoalResult?` (null = no `panelGoalExpr`, falls back to `compoundSaturation`).

7. **UI config surface** — `panelGoalExpr` and `goalExpr` are power-user only. Not surfaced in the standard per-panel config sheet. Access via a dedicated **"Advanced goal"** section that opens the **GoalBuilder** composable (see Part 10). No raw JSON editor required — all atoms and composites are composed through structured building blocks.

8. **Cross-metric type validation for `rawCheck`** — at config save and at evaluation, verify that every atom inside `rawCheck.check` is valid for the referenced metric's base type. Reject invalid configurations; do not silently coerce to `saturation = 0`.

9. **Goal-expression history table** (see Part 11) — append-only `metric_goal_expr_history(metric_id, expr_json, effective_from)` and `panel_goal_expr_history(panel_id, expr_json, effective_from)`. Writes happen whenever a `goalExpr` / `panelGoalExpr` is created or changed. No analytics code path is added in the initial release, but the table is populated from day one so historical reconstruction is possible later.

---

## Part 10 — Goal Builder UI

> **Status**: built 2026-12-04 as ONE shared implementation in `ui-core/src/main/kotlin/com/eumeter/ui/goal/` (compiled by phone and desktop), not in `app/` as `GOALBUILDER_SPEC.md` placed it. Drawn and driven off-screen only (`desktop/src/test/…/GoalBuilderPreviewTest.kt`); not yet tried on a device.
>
> - **Model, pure and unit-tested** (`ui-core/src/test/…/goal/`): `GoalTree.kt` (the tree edited as the engine's own `GoalExpr`, so everything `fromJson` reads round-trips; a goal with a part this build cannot read is never opened for editing, only kept), `GoalAtoms.kt` (every atom with its words and defaults), `GoalEnglish.kt` (the preview: one sentence to depth 3, an outline beyond), `GoalDrag.kt` (where a carried card lands), `GoalRecord.kt` (simple goal and tile rule in words and as trees, "met right now" through `enrichPanels`, the rows of Manage goals).
> - **Screens**: `GoalBuilder.kt` (cards, drag and drop with a menu equivalent for every drag, live result), `GoalShelf.kt` (the conditions in folded groups, with search and a sortable list), `GoalParams.kt`, `GoalEntry.kt` (`GoalBuilderDialog`, and the goal row of §10.9 for a metric and for a compound tile), `ManageGoals.kt`.
> - **Reached from**: the metric editors (desktop `MetricEditorScreen.kt`, phone `ManageScreen.kt`), the compound tile's "Goal state" (desktop `PanelSettingsDialog.kt`, phone `PanelEditSheet.kt`), and **Manage goals** (desktop: the "Goals" rail tab, `GoalsScreen.kt`; phone: Settings and the home gear menu, `ManageGoalsScreen.kt`).
> - **Differences from the design below**: nothing is withheld by metric type (any atom can go in any metric's goal; the type only decides which shelf group is first); in a compound tile a bare atom arrives as a `RawCheck` on a member; the "+ Add" shelf is always visible under (phone) or beside (desktop) the tree; validation never blocks Done (a card says what it still needs); a compound's "This period" is all time and its default window 24 hours, because that is what the engine computes for a tile (§5.5's period defaults are not what `enrichPanels` does), so a new check there starts as "since 04:00".
> - A compound tile now DRAWS its built goal: `followingTileGoals()` puts `panelGoalResult` into what the tiles read (it was computed and shown nowhere).
>
> The UX design below remains the reference for component behaviour.

The GoalBuilder is a structured composer for GoalExpr trees. It is opened from the "Advanced goal" entry point in the metric config sheet or the compound panel config sheet. It never shows raw JSON to the user.

The builder is designed around progressive disclosure: a single simple condition looks simple; adding AND/OR groups and sub-period nesting reveals additional controls naturally without overwhelming the default view.

**Plain-English preview fallback.** The live preview line generates a one-sentence summary for trees up to depth 3 (root + one composite + one nested `subGoal`). At greater depth it falls back to a structured outline rendered with indented bullet points immediately below the header instead of a single sentence. The builder warns when a tree exceeds depth 5 and recommends splitting into separate goals.

---

### 10.1 Entry point and container

The GoalBuilder opens as a full-screen modal sheet (same pattern as the metric create/edit flow). It has:

- A header row showing the metric name (or "Compound goal" for panel-level goals) and a **Done** button.
- A live **preview line** below the header — a one-sentence plain-English summary of the current expression, e.g. *"True at least 5 days in the last 7, excluding weekends"* or *"Average ≥ 7 over last 7 days AND logged at least 5 times"*. This updates in real time as the user edits.
- The **rule tree** composable (§10.2) fills the rest of the sheet.

---

### 10.2 Rule tree composable

The root of the tree is a single **RuleCard**. A RuleCard can be either an **AtomCard** or a **GroupCard**.

**AtomCard** — a single condition row:

```
┌──────────────────────────────────────────────┐
│  [condition type ▼]  [parameters...]   [⋮]   │
└──────────────────────────────────────────────┘
```

**GroupCard** — an AND / OR group containing child RuleCards:

```
┌──────────────────────────────────────────────┐
│  ┌─ [ALL OF ▼] ──────────────────────────┐   │
│  │  <RuleCard>                            │   │
│  │  <RuleCard>                            │   │
│  │  [+ Add condition]                     │   │
│  └────────────────────────────────────────┘   │
│                                          [⋮]  │
└──────────────────────────────────────────┘
```

The `[ALL OF ▼]` / `[ANY OF ▼]` chip is a toggle — tapping it flips between AND and OR.

**Overflow menu `[⋮]`** on any RuleCard:
- *Wrap in group* — wraps this card in a new AND group (making it a child), so the user can add siblings.
- *Duplicate*
- *Delete*

When there is only one root AtomCard and the user taps **"+ Add condition"** (which appears below the root), the root is automatically promoted into a GroupCard (AND by default) containing the original atom and the new one.

---

### 10.3 Condition type picker

Tapping the **[condition type ▼]** dropdown on an AtomCard opens a categorised picker:

**Boolean metric:**
| Label | Atom |
|---|---|
| Was logged as [value] | `boolInPeriod` |
| Logged as [value] N times | `boolCount` |
| Done on N days / periods | `boolSubPeriodFrequency` |

**Numeric / Integer metric:**
| Label | Atom |
|---|---|
| Latest value [≥ / ≤] target | `numLatest` |
| Total reaches target | `numSum` |
| Logged at least N times | `numCount` |
| Average [≥ / ≤] target | `numAverage` |
| Met on N days / periods | `numSubPeriodFrequency` |

**String / Multiple Choice metric:**
| Label | Atom |
|---|---|
| Logged at least N times | `strCount` |
| Latest entry is [value] | `strLatestIs` |
| Qualifying entry on N days / periods | `strSubPeriodFrequency` |

Only the categories valid for the current metric type are shown.

---

### 10.4 Atom parameter controls

Each condition type expands into a compact inline form within the AtomCard. Forms use steppers (±), segmented buttons, toggles, and chip groups — no free-text fields except where a numeric value is genuinely required (shown as a numeric keyboard input, not a text field).

---

#### Boolean: "Was logged as [value]"

```
Was logged as  [TRUE | FALSE]  in  [PeriodPicker]
```

- Value: two-chip toggle (TRUE / FALSE).
- Period: PeriodPicker component (§10.5).

---

#### Boolean: "Logged as [value] N times"

```
Logged as  [TRUE | FALSE]  at least  [— 3 +]  times  in  [PeriodPicker]
```

---

#### Boolean / Numeric / String: "Met on N sub-periods"  (`*SubPeriodFrequency`)

This is the most complex atom form. It uses vertical stacking with progressive reveal:

```
At least  [— 5 +]  [days ▼]  in  [PeriodPicker]
[Excluding: Mon Tue Wed Thu Fri  ☑Sat  ☑Sun]     ← ExcludeFilter (§10.6)

Where each [day]:
┌──────────────────────────────────────────┐
│  <nested RuleCard (subGoal)>             │  ← same GoalBuilder, recursively
└──────────────────────────────────────────┘
```

The sub-period unit picker offers: **day** (local calendar day, the default), **week** (local calendar week), **month**, **hours: N** (fixed wall-clock chunk). Picker default is "day" because it's the most common; the label "days" in the row updates to match the chosen unit ("weeks", "months", "N-hour blocks"). Calendar units (day/week/month) align to local calendar boundaries; "hours: N" requires no anchor in rolling mode (slides back from now) and uses the goal window's anchor in fixed mode (see §1.5).

The `[Excluding…]` chip only appears when the chosen sub-period unit is **day** (the only configuration where day-of-week exclusion is well-defined per §1.4).

The nested RuleCard defaults to the simplest valid atom for the metric type (e.g. "Was logged as TRUE" for boolean). It can itself be promoted to a group.

---

#### Numeric: "Latest value [≥ / ≤] target"

```
Latest value  [≥ | ≤]  [10 000]  in  [PeriodPicker]
```

- Direction: two-chip toggle (≥ / ≤).
- Target: numeric keyboard input.

---

#### Numeric: "Total reaches target"

```
Total  ≥  [10 000]  in  [PeriodPicker]
```

---

#### Numeric: "Logged at least N times"

```
Logged at least  [— 3 +]  times  in  [PeriodPicker]
[Only counting entries]  [any ▼]
```

The `[any ▼]` chip expands to a value filter (§10.7) if the user wants to count only entries meeting a numeric condition.

---

#### Numeric: "Average [≥ / ≤] target"

```
Average  [≥ | ≤]  [7.5]  in  [PeriodPicker]
```

---

#### String: "Logged at least N times"

```
Logged at least  [— 3 +]  times  in  [PeriodPicker]
[Only counting entries]  [any ▼]
```

The `[any ▼]` chip expands to the string value filter (§10.7).

---

#### String: "Latest entry is [value]"

For `MULTIPLE_CHOICE` metrics: a chip grid of the defined options (tap to select one or more).  
For `STRING` metrics: a text input for a literal match value.

```
Latest entry is  [Option A] [Option B ✓] [Option C]   in  [PeriodPicker]
```

---

### 10.5 PeriodPicker component

A compact segmented control or bottom-sheet picker used in every atom form.

**Segments:**

| Label | Maps to | Notes |
|---|---|---|
| Current period | `"reset"` | Resolves to whichever owning context the atom sits in (owning metric, or compound panel for `panelGoalExpr` atoms). The label is intentionally neutral — it is *not* always "today". |
| Last N [unit] | `"rolling:Nh"` | Wall-clock; see §1.5. |
| This [week / month / custom] | `"fixed:ANCHOR"` | Calendar-aligned. |
| This sub-period | `"subPeriod"` | Only available inside a `*SubPeriodFrequency` `subGoal`. |

When **"Last N [unit]"** is selected, an inline `[— N +]` stepper and a `[hours / days / weeks ▼]` unit picker appear.

When **"This [week / month / custom]"** is selected, an anchor picker appears (same format as the existing `periodResetAnchor` — day-of-week + time for weekly, day + time for monthly, custom for fixed). The picker makes it explicit that the anchor is **per-metric / per-panel**: two metrics on the same screen can legitimately have different anchors for the same period length.

A tooltip on **"Current period"** spells out which entity owns the resolution ("resolves to this metric's reset period, which is currently: weekly, Monday 00:00 local") so the user is never guessing.

---

### 10.6 ExcludeFilter component

A row of day-of-week chips (Mon / Tue / Wed / Thu / Fri / Sat / Sun). Tapped chips are marked as excluded (visually dimmed/crossed). Appears only on `*SubPeriodFrequency` atoms, collapsed behind an **"Excluding days…"** expand chip by default.

```
[Excluding days…  ▼]
→ expands to:
[Mon] [Tue] [Wed] [Thu] [Fri] [☒ Sat] [☒ Sun]
```

---

### 10.7 Value filter component

Appears as an expandable inline section on `numCount` and `strCount` atoms.

**Numeric value filter:**

```
[any ▼]
→ options: any / greater than [N] / less than [N] / equals [N] / between [lo] and [hi]
```

**String value filter (MULTIPLE_CHOICE):**

```
[any ▼]
→ options: any / is one of [chip grid of options] / is not [chip grid]
```

**String value filter (STRING):**

```
[any ▼]
→ options: any / equals [text input] / is not [text input]
```

---

### 10.8 Compound panel GoalBuilder variant

When opened from a compound panel's "Advanced front-face goal" section, the GoalBuilder shows the same rule tree but the condition type picker has two additional leaf types:

**Metric goal met:**

```
[Metric: Meditate ▼]  goal is met
```

Maps to `constituentSat`. The metric picker lists the compound's constituent metrics by name.

**Metric logged in period:**

```
[Metric: Meditate ▼]  [condition type ▼]  [parameters...]  in  [PeriodPicker]
```

Maps to `rawCheck`. The condition type picker is limited to atoms appropriate for that metric's type. The period defaults to the compound's reset period ("Current period").

---

### 10.9 Relationship between standard goal config and GoalBuilder

The standard per-metric goal settings (the simple goal fields shown to all users — goal value, direction, reset period, frequency count) write to the legacy config keys and do **not** interact with `goalExpr`. If a user has configured a `goalExpr` via the GoalBuilder, the standard goal fields are replaced in the config sheet with a read-only summary line and an **"Edit advanced goal →"** link that re-opens the GoalBuilder. The two systems are mutually exclusive per metric: legacy keys take effect only when `goalExpr` is absent.

**Reducibility back to simple form.** When the current `goalExpr` is structurally equivalent to a configuration that the legacy keys can express (e.g. a single `boolSubPeriodFrequency` atom with no exclude filter), the config sheet additionally offers a **"Convert to simple goal"** action that translates the tree back into legacy keys and clears `goalExpr`. Conversion is offered only when round-tripping is lossless; in all other cases the standard fields remain hidden behind the advanced summary line.

---

## Part 11 — Versioning, Persistence, and Data Analysis

This section spells out what is stored, what is recomputed, and what historical questions can and cannot be answered.

### 11.1 What is persisted

| Item | Storage | Notes |
|---|---|---|
| Raw entries (`MetricEntry`) | Existing per-metric table | Source of truth. Goal evaluation is always derived from these. |
| Current `goalExpr` / `panelGoalExpr` | `Metric.config` / compound panel config JSON | Mutable. |
| **Goal-expression history** | `metric_goal_expr_history`, `panel_goal_expr_history` (new, append-only) | Each row: `(owner_id, expr_json, effective_from_epoch_ms)`. Written on every create/edit/delete of a `goalExpr` / `panelGoalExpr`. |
| `GoalResult.saturation` / `met` | **Not persisted.** Computed on demand. | |
| `GoalResult.dimState` | **Not persisted.** UI-only signal. | Never used as an analytic feature. |

### 11.2 What analytics can ask

Because raw entries are immutable and goal expressions are versioned with effective-from timestamps, the following are answerable at any `evaluationTime T`:

- **Honest historical replay.** "Was the goal met at time T, judged by the goal expression that was in force at T?" — look up the active expression for time T in the history table, evaluate it against entries up to T.
- **Counterfactual replay.** "What if my *current* goal expression had been in force the whole time?" — evaluate the current expression at every T of interest.
- **Streak / consistency series.** Computable by sweeping `evaluationTime` across the period of interest using either historical or counterfactual replay above. Document which mode the analytic uses; the two will diverge whenever the user has changed the expression.

The following are **not** directly answerable and must not be inferred:

- "What was the saturation displayed in the UI at exact moment T?" — saturation is recomputed each observation, and the time-zone the user was in at T is not recorded. Use historical replay against the current zone as a best-effort proxy and flag the caveat.
- Any analytic over `dimState` history — `dimState` is a UI-only momentary signal.

### 11.3 Frame-dependence caveats for analytics

A small number of constructs are intrinsically frame-dependent. Analytics built on them must declare the evaluation frame explicitly:

- **`rolling:Nh` periods.** The window endpoint is `now`. When sweeping `evaluationTime` for a time series, the analytic chooses `now = T` at each step — this is well-defined but distinct from "the value that was on screen at T".
- **`excludeFilter.nthOccurrence` with negative indices.** Counted from the most recent sub-period at evaluation time, so the identity of the excluded slice slides with `T`. Positive indices are stable (anchored to the goal window's anchor start) and require fixed-mode periods (§1.4).
- **Sub-period boundaries near time-zone or DST changes.** Re-evaluations across zones can produce different slicings; replay always uses the device's current zone, which may differ from the zone in force when the entries were originally logged.

### 11.4 Independence of constituent / compound questions

For any metric M that is a constituent of a compound C, there are now two distinct "did M satisfy something" time series:

1. M's own `goalExpr` result (Layer 1) — driven by M's own reset period and anchor.
2. The `rawCheck` of M inside C's `panelGoalExpr` (Layer 2) — driven by C's reset period and anchor.

Analytics must select between them explicitly. They will commonly disagree (that disagreement is the *point* of having two layers; see §5.1).

If M is referenced from N compounds, there are N + 1 such series. The data model already supports this; just be aware when designing dashboards.

---

## Appendix — All Logical Possibilities Reference

The full space of goal boolean determinations, compressed:

### What can be asked about any metric in any period

| Question type | Atoms that answer it |
|---|---|
| Did a specific value appear? | `boolInPeriod`, `strLatestIs` |
| Did a value appear N times? | `boolCount`, `numCount`, `strCount` |
| Did a value meeting a condition appear N times? | `numCount` with `valueFilter`, `strCount` with `valueFilter` |
| Is the latest value above/below a threshold? | `numLatest` |
| Does the cumulative total reach a target? | `numSum` |
| Is the rolling average above/below a threshold? | `numAverage` |
| On how many sub-periods did [condition] hold? | `boolSubPeriodFrequency`, `numSubPeriodFrequency`, `strSubPeriodFrequency` |
| On how many sub-periods did [complex condition] hold? | Any of the above with nested `subGoal` as a composite |

### How they can relate

| Relation | Operator |
|---|---|
| All of the above must be true | `AND` → saturation = min |
| Any of the above suffices | `OR` → saturation = max |
| Nested (sub-period must itself meet a complex goal) | Recursive `subGoal: GoalExpr` inside a `*SubPeriodFrequency` atom |
| Some sub-periods excluded | `excludeFilter` on any `*SubPeriodFrequency` atom |
| Two conditions with different weights | Not a first-class operator; approximate with asymmetric goal windows |

### Compound-specific question layer

| Question | Mechanism |
|---|---|
| Is constituent N meeting its own goal? | `constituentSat { metricId: N }` |
| Did constituent N actually log in the panel's current reset period? | `rawCheck { metricId: N, check: boolInPeriod / numCount / strCount ... }` |
| Did any constituent log in the panel's current reset period? | `OR` of `rawCheck` leaves |
| Did all constituents meet their own goals across their own goal windows? | `AND` of `constituentSat` leaves |
| Did any constituent log in the panel's current reset period AND all meet their own goals? | `AND(OR(rawChecks), AND(constituentSats))` |


