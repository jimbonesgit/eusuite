# Goal Saturation Specification

> **Implementation status (as of 2026-05-29): ✅ Fully implemented.**
>
> All 6 touch points are complete:
> 1. `PanelWithMetrics` — `metricSaturation: Map<Long, Float>`, `compoundSaturation: Float` added ✅
> 2. `ObservePanelsWithLatestEntriesUseCase` — computes both fields; DIM_FACTOR baked into `metricSaturation` ✅
> 3. `SatRule.evaluateFloat()` — added ✅
> 4. All single-metric content composables (`BooleanPanelContent`, `NumericPanelContent`, `StringPanelContent`, `MultipleChoicePanelContent`) — `goalSaturation: Float?` param, `lerp(incompleteColor, completeColor, sat)` ✅
> 5. `CompoundFrontFace` — uses `compoundSaturation` float for background and progress bar ✅
> 6. Compound slot indicators — arc-fill Canvas; dim-state draws full circle at reduced opacity per §6.2 ✅

---

## Color Encoding

Panel/metric color is driven by a single continuous value `goalSaturation: Float` in [0.0, 1.0]:

```
panelColor = lerp(neutralColor, satisfiedColor, goalSaturation)
```

`neutralColor` = `metric.incompleteColor()` (default `BoolFalseDefault` warm grey).  
`satisfiedColor` = `metric.completeColor()` (default `AmberGlow`).

No goal configured → `goalSaturation = null`; renderer falls back to the existing
activity-based color (unchanged behavior).

---

## Key Terms

| Term | Meaning |
|---|---|
| **Reset period** | The time window governing "active in current period" — the existing `periodWindowMs`, set at panel level. |
| **Goal window** | The time range over which goal progress is measured. Equals the reset period in `"same"` mode; wider in `"rolling"` or `"fixed"` mode. |
| **progressFraction** | A type-specific ratio in [0.0, 1.0] (clamped) expressing how far through the goal the current data is. Computed per type below. |
| **goalMet** | `progressFraction >= 1.0` |
| **doneThisReset** | *Boolean metrics only.* True when the latest non-reset user entry in the current reset window has the target boolean value. |
| **DIM_FACTOR** | 0.85 (implementation constant). Applied to boolean saturation when a multi-period goal is met but the current reset period has not been completed. |
| **goalFrequencyCount** | *Boolean multi-period only.* Metric config key (Integer, ≥ 1) specifying how many qualifying sub-periods must be completed within the goal window. Absent → same-period mode. |
| **goalFrequencyTarget** | *Boolean multi-period only.* Metric config key (Boolean) specifying which value (`true` or `false`) qualifies a sub-period. Defaults to `true`. |
| **required** | In formulas: the target count for `progressFraction` to reach 1.0. Reads from `goalFrequencyCount` (boolean), `goalCount` (numeric count-based), or `satisfactionCount` (text / multiple-choice). |

---

## Saturation by Input Type

### Boolean

**Same-period goal** (goal window = reset window):

```
saturation = if (doneThisReset) 1.0f else 0.0f
```

The goal is binary per reset period. No progress fraction applies.

**Multi-period frequency goal** (N qualifying sub-periods within the goal window):

```
n                = countQualifyingSubPeriods(goalWindow)
    progressFraction = clamp(n.toFloat() / goalFrequencyCount, 0f, 1f)
saturation = when {
    goalMet && doneThisReset   ->  1.0f
    goalMet && !doneThisReset  ->  DIM_FACTOR
    else                       ->  progressFraction
}
```

`countQualifyingSubPeriods`: for each reset sub-period within the goal window, the latest
non-reset user entry in that sub-period must equal `goalFrequencyTarget` (defaults to `true`)
for that sub-period to qualify. Already implemented in
`ObservePanelsWithLatestEntriesUseCase`.

Notes:
- `doneThisReset` does **not** override when `!goalMet`. Completing today while at 1-of-3
  for the week shows `progressFraction` (0.33), not 1.0. The panel reflects honest progress
  toward the full goal.
- Rolling window: qualifying sub-periods that age out of the goal window decrease `n`
  naturally, reducing saturation without any separate decay logic.
- Same-period collapse: when the goal window equals one reset period and `goalFrequencyCount = 1`, this
  reduces to the simple same-period formula above (n=0 → 0.0; n=1 → goalMet → doneThisReset
  check → either 1.0 or DIM_FACTOR, but since same-period means doneThisReset ↔ goalMet,
  the result is always 1.0 or 0.0).

---

### Text / Multiple Choice

Count-based. Each entry in the goal window increments `n`.

```
progressFraction = clamp(count_in_goal_window.toFloat() / required, 0f, 1f)
saturation       = progressFraction
```

No per-reset-period freshness check. Saturation is purely the count ratio.

- Rolling window: entries aging out naturally reduce `count_in_goal_window` and therefore
  saturation. No separate decay mechanism needed.
- Same-period collapse: goal window = reset window; count resets at each period boundary.

---

### Numeric

Two sub-types depending on config.

**Accumulate** (`accumulate = true` in metric config — explicit opt-in for both `NUMERIC` and `INTEGER`):

```
progressFraction = clamp(total_in_goal_window / goalValue, 0f, 1f)
saturation       = progressFraction
```

`total_in_goal_window` = sum of all `valueNumeric` / `valueInt` entries within the goal
window. For rolling windows, entries aging out reduce the total and saturation continuously.

**Latest-value** (default for both `NUMERIC` and `INTEGER`; or `accumulate = false`):

```
// goalDirection = "over"  (e.g. "steps > 10 000"):
progressFraction = clamp(latestValue / goalValue, 0f, 1f)

// goalDirection = "under"  (e.g. "resting HR < 60"):
progressFraction = if (latestValue <= 0) 1.0f else clamp(goalValue / latestValue, 0f, 1f)
```

Only the most recent entry within the goal window is used. The window determines recency,
not accumulation — an entry outside the goal window is treated as absent (progressFraction = 0).

**Both numeric sub-types**: no `activeThisReset` check, no DIM_FACTOR.
Saturation is determined entirely by the value(s) in the goal window.

Config note: `accumulate` (Boolean) in metric config is the canonical key. The legacy
`goalCheckMode: "total" | "latest"` key is an alias — `"total"` maps to `accumulate = true`,
`"latest"` maps to `accumulate = false`. The use case must read both keys, with `accumulate`
taking precedence when present.

**Count-based** (`goalCount` set in metric config — satisfied by *number of entries*, not value):

```
progressFraction = clamp(count_in_goal_window.toFloat() / goalCount, 0f, 1f)
saturation       = progressFraction
```

Used for numeric metrics where what matters is logging frequency rather than the value
logged (e.g. "check blood pressure 3 times this week"). `count_in_goal_window` is the
number of non-reset, non-summary entries within the goal window. When `goalCount` is set
it takes precedence over `goalValue`-based modes.

---

## Goal Window Modes

| `goalPeriodMode` | Window | Boundary behavior |
|---|---|---|
| `"same"` | `[resetStart, now]` | Equals the reset period; goal and reset are the same window. |
| `"rolling"` | `[now − goalPeriodMs, now]` | Sliding window; entries age out continuously as time advances. |
| `"fixed"` | `[lastAnchor, now]` | Hard resets at each calendar anchor (`goalPeriodAnchor`). No intra-period fade. |

**Goal-window config keys** (metric config JSON; absent keys default to `"same"` mode):

| Key | Type | Meaning |
|---|---|---|
| `goalPeriodMode` | String | `"same"` \| `"rolling"` \| `"fixed"`. Absent → `"same"`. |
| `goalPeriodHours` | Double | Window duration in hours for `"rolling"` mode. Falls back to `periodHours` if absent. |
| `goalPeriodAnchor` | String | Anchor spec for `"fixed"` mode; same format as `periodResetAnchor`. Falls back to `periodResetAnchor` if absent. |

These keys live in the **metric** config JSON. The panel-level `periodMode` / `periodHours` /
`periodResetAnchor` govern the display reset period and are unchanged.

---

## Compound Panels

Replace the existing boolean `compoundSatisfied` with a float aggregation over individual
`goalSaturation` values:

```
compoundSaturation = when (compoundMode) {
    "any"    ->  metricSaturations.max()    // how close is the best-performing metric?
    "all"    ->  metricSaturations.min()    // bottleneck: weakest metric caps the whole
    "custom" ->  SatRule.evaluateFloat(metricSaturations)  // AND = min, OR = max
    else     ->  metricSaturations.min()    // default: all
}
```

`SatRule.evaluateFloat(saturations: Map<Long, Float>): Float` — a new overload required
alongside the existing `evaluate(Map<Long, Boolean>)`. AND-groups take `min()` of children;
OR-groups take `max()`. Leaf nodes look up the metric saturation, defaulting to `0f` if absent.

`compoundSatisfied: Boolean` (existing field) = `compoundSaturation >= 1.0f`. This preserves
the existing strict-satisfaction semantics. The `DIM_FACTOR` threshold must **not** be used
here — doing so would silently mark partially-met panels as satisfied.

---

## Implementation Touch Points

1. **`PanelWithMetrics`** — add `metricSaturation: Map<Long, Float>` (default `emptyMap()`) and
   `compoundSaturation: Float` (default `0f`) fields.
2. **`ObservePanelsWithLatestEntriesUseCase`** — compute `metricSaturation` and
   `compoundSaturation` per the rules above and populate the new `PanelWithMetrics` fields.
   (`countQualifyingSubPeriods` and `goalPeriodWindowMs` already exist.)
3. **`SatRule`** — add `evaluateFloat(saturations: Map<Long, Float>): Float` overload
   (AND = `min()`, OR = `max()`, leaf = lookup with default `0f`).
4. **Single-metric composables** (`BooleanPanelContent`, `NumericPanelContent`,
   `StringPanelContent`, `MultipleChoicePanelContent`) — replace boolean-driven color logic
   with `animateFloatAsState(goalSaturation)` → `lerp(neutralColor, satisfiedColor, sat)`.
5. **`CompoundFrontFace`** (in `PanelCard.kt`) — use `compoundSaturation` float instead of
   the boolean satisfaction count for the progress bar.
6. No `SaturationMode` enum required. There is one algorithm.

---

*Last updated: 2026-05-28*

---

## Noted for later: fill and saturation as two separable channels (2026-09-23)

Not implemented; not to be worried about now. Recorded so it is not forgotten.

A desktop width mockup drew a goal panel as a **hard-edged bar fill** — the
panel's own background painted from the left edge to the fraction of goal
reached, the remainder in the plain panel colour; the panel itself is the bar,
there is no bar widget. Jim liked it and pointed out what it gives us: the
existing **colour saturation** (`lerp(neutral, satisfied, goalSaturation)`)
and a **proportional fill** are two independent visual channels that can carry
two different things at once. Examples he raised:

- the fill runs toward completion while the saturation fades out (e.g. as the
  period runs down, or as the reading goes stale);
- or the fill is progress within the period and the saturation is the
  goal-expression result (an AND/OR over several metrics), so a compound can
  show "how far" and "whether" separately.

Whatever the pairing, the rule from the mockup is that the fill is a property
of the panel body, not an overlay: same radius, same padding, label and value
still bottom-left on top of it. The GoalBuilder (GOALBUILDER_SPEC.md) is the
natural place for a user to choose what each channel means, if that is ever
exposed at all; a fixed default pairing may be enough.

The same mockup's boolean panel was a **solid** satisfied-colour tile with the
ground colour as text — the state is the whole tile — which is close to what
`BooleanPanelContent` does already and is mentioned only for completeness.

**2026-12-04:** Jim asked for this to be opened up: saturation and/or fill
as separate components for any metric, following any
criteria, composed by drag and drop. The design note is
`docs/TILE_COLOUR_CHANNELS.md`.
