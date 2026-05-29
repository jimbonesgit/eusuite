# Co-Creator Feedback — May 2026

Feedback received from a co-creator on a slightly outdated build. Items still requiring work are at the top. Resolved items are at the bottom.

---

## Open Items

---

### 1. Goal state not reflecting actual satisfaction (e.g. weekly reset done days ago)

**Feedback:** A weekly-reset metric that was satisfied days ago shows no visual indication of being satisfied.

**Status: Likely resolved by fix below — check on next build. May have a second independent cause.**

The primary cause was the hide-value/colour coupling bug (see Resolved §1): if "show value" was toggled off, goal colour was unconditionally suppressed to neutral. That is now fixed.

If the panel still shows incorrect colour with "show value" on: please provide the metric type, what `goalPeriodMode` is set to, and when the last qualifying entry was logged relative to the current reset boundary. There may be a second bug in the goal-period evaluation logic.

---

### 2. Completion circles — visible only in compound summary, not confirmed elsewhere

**Feedback:** The spec describes completion circles (slot arcs reflecting goal saturation). Claimed implemented but not visible.

**Status: Implemented for compound summary rows — confirm location on next build.**

The 8dp arc-fill circles are drawn in the compound panel's **front-face summary list** (the rows of metric names visible on the compound card). They are not on individual single-metric home grid cards. If you were looking for them on single-metric panels, that explains the mismatch.

If they are still not visible after confirming location, more detail is needed (device, build, which panel type).

---

### 3. Rolling vs fixed goal period illuminate differently

**Feedback:** Two metrics, both with daily reset. One has a weekly fixed goal reset, the other a rolling goal. Both completed yesterday. Visual indication differs; not clear why.

**Status: Needs clarification — may be partially explained by the hide-value fix, may be a separate bug.**

The two window modes:

- **Fixed** (`goalPeriodMode: "fixed"`, weekly anchor): window is `[last anchor, now]`. The anchor is a specific calendar point. Early in the week the window may be only 1–2 days wide; yesterday's entry is still inside it. If the weekly anchor has just passed, the window resets and the entry drops out.
- **Rolling** (`goalPeriodMode: "rolling"`, `goalPeriodHours: 168`): window is always `[now − 168h, now]`. Yesterday's entry is always inside.

Both should produce `goalMet = true` but `doneThisReset = false` (no entry in today's daily period) → DIM_FACTOR (0.85 saturation, slightly dimmer). If one appears noticeably different from the other in the same build after the hide-value fix, please share the exact config values for both metrics.

---

## Resolved

---

### R1. "Hide value" was suppressing goal colour

**Feedback:** Hiding the current value should not suppress the panel's goal-state colour. Colour should unconditionally track goal state whenever a goal is configured.

**Fixed.** In `NumericPanelContent` and `BooleanPanelContent` the `!showValue` branch was evaluated before `goalSaturation`, unconditionally returning neutral colour regardless of goal state. Priority has been reordered: `goalSaturation` is now checked first; `!showValue` only applies when no goal is configured. The value text continues to be hidden via `valueAlpha` as before.

---

### R2. Colour bar removed

**Feedback:** There is a bar of colour at the bottom of some panels. Never requested, purpose unclear, inconsistently applied.

**Fixed.** The 3dp progress bar has been removed from all panel types:
- `NumericPanelContent` / `IntegerPanelContent` — goal bar removed
- `StringPanelContent` — goal progress bar removed
- `MultipleChoicePanelContent` — goal progress bar removed
- `CompoundFrontFace` (`PanelCard`) — satisfaction bar removed

Goal state is now communicated solely through the full-panel background colour lerp (which was already present and correct). The compound front-face uses `effectiveCompoundSat` for its background lerp exactly as before.

---

### R3. "Always met / Always unmet" not in create/edit metric

**Feedback:** Cannot see "Always met / Always unmet" in create metric or edit metric. Single-metric panels should have the same goal override options as compound panels.

**Fixed.** Two separate problems, both resolved:

#### 3a. Now in create/edit metric flows

A three-chip "Goal state" selector (Natural / Always met / Always unmet) has been added to `MetricTypeFields` in `ManageScreen.kt`, visible for all non-spacer metric types. It is wired to a new `goalAlwaysState: String = "natural"` field in `CreateMetricUiState`, persisted to metric `config` JSON under `goalAlwaysState` in both `CreateMetricViewModel.buildConfig()` and `MetricDetailViewModel.buildConfig()`, and loaded back in `MetricDetailViewModel.toUiState()`.

The setting travels with the metric (not the panel), so it persists across panel reconfigurations.

#### 3b. Now wired to single-metric panel rendering

In `ObservePanelsWithLatestEntriesUseCase`, immediately after `metricDimState` is computed, an override pass now applies before `compoundSaturation` is calculated. Panel-level `satisfactionMode` (existing, set via panel sheet) takes precedence; per-metric `goalAlwaysState` applies otherwise. Both override `metricSaturation` to 1f/0f and `metricSatisfied` to true/false, so `SingleMetricPanel`'s background lerp responds correctly. The overridden values are also used for compound aggregation and `panelGoalResult` for consistency.

#### 3c. Broader goal parity — future work

Making all compound goal options (any/all/custom rule tree, separate goal window) equally reachable on single-metric panels is not addressed here. Noted as a future parity goal.

