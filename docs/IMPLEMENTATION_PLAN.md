# eumeter — Implementation Plan

> **Status:** DRAFT — awaiting user review and sign-off before any implementation begins.
>
> This document compares the design specification (ARCHITECTURE.md, DATA_MODEL.md, UI_DESIGN.md, ROADMAP.md) against what is actually built today, then defines the implementation work to close the gaps. Work is organised into numbered tracks that can be reviewed and approved independently.

---

## Gap Analysis — Current State vs Spec

### What is genuinely working
| Area | State |
|---|---|
| Room database, entities, DAOs, repositories | ✅ Built |
| Navigation shell (NavHost, all screen routes) | ✅ Built |
| Home screen grid layout (4-col, colSpan, rowSpan) | ✅ Built |
| Home empty state | ✅ Built |
| Blank-tap → create panel | ✅ Fixed this session |
| Pulse hold-to-activate (accidental tap prevention) | ✅ Fixed this session |
| Pulse arc overlay + angle-to-value mapping | ✅ Built |
| Pulse post-log chip (note input, grace window) | ✅ Built (minimal) |
| Panel long-press → PanelEditSheet bottom sheet | ✅ Built |
| Panel size stepper (colSpan × rowSpan) in sheet | ✅ Built |
| Compound panel picker in sheet | ✅ Built (to be removed — compound membership now managed via homescreen-folder drag interaction, not sheet) |
| BOOLEAN tap toggle + long-press edit sheet | ✅ Built |
| NUMERIC/INTEGER tap increment + scrubber bubble | ✅ Built (scrubber stays within panel, not popped out) |
| STRING tap → dialog | ✅ Built |
| MULTIPLE_CHOICE hold-and-slide overlay | ✅ Built (index fixed this session) |
| Log screen (date-grouped list of entries) | ✅ Built (basic) |
| Manage screen (list metrics, create, archive) | ✅ Built |
| Settings screen (grace window, theme) | ✅ Built |

### What is missing or broken vs the spec
| Area | Spec reference | Current state |
|---|---|---|
| Pulse: cancel mid-gesture by returning to centre | UI_DESIGN.md (implied by "drag around arc") | Only checks dist at release; no mid-gesture cancel |
| Pulse: note + colour icons in dead space beside button | This session's spec | Not built — only the post-chip exists |
| Panel gesture: gear-icon release target for settings | UI_DESIGN.md "release on manual entry icon / gear icon" | Not built — long press always opens edit sheet |
| Panel gesture: manual-entry icon release target for keypad | UI_DESIGN.md, DATA_MODEL.md | Not built |
| Panel slider: expands as overlay above grid (no reflow) | UI_DESIGN.md "Slider panel expand: above grid" | Scrubber is a small chip inside the panel only |
| Panel: global edit mode (all panels enter resize/move until saved) | UI_DESIGN.md, this session | Not built — sheet is per-panel only |
| Panel: drag-to-move (spatial reposition) | ROADMAP 1d, UI_DESIGN.md | Not built — no drag handles |
| Panel: corner-drag to resize | ROADMAP 1d, UI_DESIGN.md | Not built — only steppers in sheet |
| NUMERIC/INTEGER: unified as one type with optional counter/slider/stopwatch | This session's spec | Separate code paths; no unification |
| NUMERIC/INTEGER: stopwatch widget | DATA_MODEL.md `enableStopwatch` config key | Dead setting — nothing implemented |
| NUMERIC/INTEGER: countdown timer widget | DATA_MODEL.md `enableCountdown`, `targetSeconds` | Dead setting — nothing implemented |
| Goal indicator: panel fill/colour animating toward goal | ROADMAP 1f, UI_DESIGN.md | Not built |
| Value visibility: hidden panels illuminate-then-fade on log | UI_DESIGN.md "Hidden panels illuminate then fade" | Not built |
| BOOLEAN split-tap mode (left = false, right = true) | DATA_MODEL.md `tapMode: split` | Not built |
| BOOLEAN state modes (timestamped / daily-reset / persist-until-changed) | DATA_MODEL.md `stateMode` | Not built — always uses latest entry |
| Compound panel: homescreen-folder drag interaction | UI_DESIGN.md "Compound Panel Edit Mode" | Not built — currently a sheet FilterChip picker (to be replaced) |
| Compound panel: drag-merge to create | UI_DESIGN.md | Not built |
| Period reset logic (`periodMode`, `periodHours`, `periodResetAnchor`) | DATA_MODEL.md | Not built — period UI exists in sheet but no logic |
| Log screen: edit within grace window | ROADMAP 1h | Not built |
| Log screen: entry detail view | ROADMAP 1h | Not built (TODO comment in NavHost) |
| Post-pulse chip: locked-entry warning | UI_DESIGN.md "locked edit requires explicit warning" | Not built |
| Grace window lazy enforcement (lock entries on next open) | ROADMAP 1c | Not built |

---

## Track 1 — Pulse Gesture Fixes

### 1A. Mid-gesture cancel by returning to centre

**Current behaviour:** Gesture only checks accumulated distance at the moment of release. If you drag far out and then return to centre, the release still fires as "committed" (dist was large).

**Required behaviour:** The gesture is aborted — arc collapses, nothing logged — the moment the thumb returns within the centre dead zone (`ABORT_RADIUS_DP`) *during* the drag, not only at release. The user can recover and re-drag without lifting.

**Approach:**
- In `PulseButton.pointerInput`, on every `Move` event, compute current distance from initial touch point (not cumulative offset — point-to-point from `buttonCenter`).
- If `activated == true` and current distance drops below `ABORT_RADIUS_DP`, immediately fire `onGestureEnd(committed = false)` and mark the gesture as cancelled so the final release is a no-op.

**Files:** `PulseButton.kt`

---

### 1B. Persistent note + colour icons in Pulse dead space

**Spec:** The area flanking the Pulse button (left and right, always visible) has two small permanent icons:
- **Right:** note icon — tap to add/edit a note
- **Left:** colour/tag icon — tap to open a compact colour/tag picker

These are always rendered regardless of whether a pulse was recently logged. If tapped within the grace window of the last pulse, the note/colour is bound to that pulse. If tapped outside the grace window (or no pulse yet), it creates a standalone annotation (Phase 2 can wire this to tags).

**What needs building:**
- `PulseOverlay.kt`: Add two `IconButton` composables flanking `PulseButton` inside the bottom `Box`. Left = tag/colour, right = note.
- Show/hide a `ModalBottomSheet` for note entry (text field + submit).
- Show/hide a compact colour picker row (same swatches as `PanelEditSheet`) as a floating card.
- In `PulseViewModel`: add `addNoteToLastPulse(note: String)` and `addColourToLastPulse(hex: String)` — both check grace window before writing.
- `PostPulseChip` becomes simpler: it only needs to show confirmation that the note was added, not serve as the primary note-entry trigger (the side icon handles that now).

**Files:** `PulseOverlay.kt`, `PulseViewModel.kt`, new `PulseNoteSheet.kt`

---

## Track 2 — Unified Panel Gesture System

This is the largest and most impactful track. The current per-type gesture handling is fragmented. This track defines a consistent gesture vocabulary that applies to all panel types, then implements it.

### Gesture vocabulary (all panel types)

| Gesture | Action |
|---|---|
| **Tap** | Primary action: toggle (BOOLEAN), +increment (NUMERIC/INTEGER), show text dialog (STRING), show options (MULTIPLE_CHOICE) |
| **Hold ~180ms, no movement** | Enter global panel edit mode (see Track 3) |
| **Hold ~180ms + drag toward gear icon** | Open panel/metric settings sheet (`PanelEditSheet`) |
| **Hold + horizontal drag (NUMERIC/INTEGER only)** | Activate slider overlay (see 2B) |
| **Hold + drag to manual-entry icon (NUMERIC/INTEGER only)** | Open numeric keypad |

### 2A. Gear icon + manual-entry icon as release targets

When a NUMERIC, INTEGER, or any panel is held for ≥180ms, two icons fade in over the panel:
- **⚙ (gear)** — bottom-right corner of the panel
- **✎ (edit/keyboard)** — bottom-left corner (NUMERIC/INTEGER only)

The icons are overlaid on the panel via `Box` with `Alignment`. They appear with a short fade-in animation only after the hold threshold.

On finger release:
- If the release position is within the gear icon's hit area → open `PanelEditSheet`
- If the release position is within the manual-entry icon's hit area (NUMERIC/INTEGER only) → open numeric keypad dialog
- Otherwise → normal commit (tap action or slider value)

**Implementation approach:**
- Extract a shared `PanelGestureState` data class to track: `holdActivated`, `sliderActive`, `currentValue`, `releaseTarget`
- Add a `PanelGestureOverlay` composable that draws the gear/edit icons when `holdActivated == true`
- Wire release position check against icon bounding boxes using `onGloballyPositioned`
- Each panel type composes `PanelGestureOverlay` on top of its content

**Files:** New `PanelGestureOverlay.kt`, updated `NumericPanelContent.kt`, `IntegerPanelContent.kt`, `BooleanPanelContent.kt`, `MultipleChoicePanelContent.kt`, `StringPanelContent.kt`

---

### 2B. Slider overlay — pops out above grid

**Current behaviour:** When holding + dragging horizontally on a NUMERIC/INTEGER panel, a small chip shows the value inside the top of the panel. This is the scrubber-in-place design — not the spec.

**Required behaviour:** The slider expands as a full-screen overlay **above the grid** (no layout reflow). The panel itself stays in place. The overlay:
1. Fades in from the panel's screen position
2. Shows the current value large and centred
3. Shows the gear icon (top-right) and manual-entry icon (top-left) as release targets
4. The track spans the screen width
5. On release: if over gear → settings; if over manual-entry → keypad; otherwise → commit value and log

**Approach:**
- The slider overlay is a root-level `Box` in `HomeScreen` (or hoisted to `MainActivity`), like the Pulse arc. It is shown/hidden based on a `SliderOverlayState` hoisted to `HomeViewModel`.
- `NumericPanelContent` and `IntegerPanelContent` call `onSliderActivated(metricId, initialValue, screenPosition)` when hold+drag begins. `HomeScreen` renders `SliderOverlay` on top of everything.
- `SliderOverlay` receives the `panelScreenRect` to animate from.
- On commit, `SliderOverlay` calls back to `HomeViewModel.logNumericValue`.

**Files:** New `SliderOverlay.kt`, updated `NumericPanelContent.kt`, updated `HomeScreen.kt`, `HomeViewModel.kt`

---

### 2C. NUMERIC/INTEGER unification

**Spec (this session):** NUMERIC and INTEGER are "just both numeric — one and the same". They should share the same panel composable and the same gesture logic. The distinction is purely storage precision (`Double` vs `Long`) and optional display config (decimal places).

**Approach:**
- Merge `NumericPanelContent` and `IntegerPanelContent` into a single `NumericPanelContent` composable that branches on `metric.inputType` only where the value type differs (formatting, rounding).
- All gesture logic is shared.
- The panel config `tapIncrement` remains the unifying field — for INTEGER it rounds to nearest integer.

**Files:** Merge `NumericPanelContent.kt`, update `PanelCard.kt` routing

---

## Track 3 — Global Panel Edit Mode

### Current state
Long-pressing any panel opens `PanelEditSheet` — a bottom sheet with stepper controls for size and metric picker. There is no in-place drag-to-move or corner-drag-to-resize.

### Required behaviour
When a panel is held steadily (≥180ms, no drag toward gear icon):
1. ALL panels on the home grid enter **edit mode** simultaneously.
2. In edit mode, panels show:
   - A drag handle (subtle, top-center of each panel) for repositioning
   - Corner resize handles (bottom-right corner, 24dp target)
   - A small ✕ remove button (top-right corner)
3. Dragging a panel's drag handle moves it; the grid re-orders based on drop position.
4. Dragging the corner handle resizes it; `gridColSpan`/`gridRowSpan` update as you drag.
5. A floating **"Done"** button appears (top of screen or bottom above Pulse) to exit edit mode.
6. `PanelEditSheet` (metric config, display options, colour) is accessed via the gear icon release target (Track 2A), not via long press.

### Data flow
- `HomeViewModel` gains `editModeActive: StateFlow<Boolean>`
- `PanelGridLayout` receives `editModeActive` and `onPanelMove`, `onPanelResize`, `onPanelRemove` callbacks
- `HomePanelGrid` composable wraps each `PanelCard` in drag/resize gesture handling when edit mode is active
- On "Done": `HomeViewModel.exitEditMode()` saves all pending moves/resizes in a single batch

### Files
New `PanelEditModeOverlay.kt`, updated `PanelGridLayout.kt`, `HomeScreen.kt`, `HomeViewModel.kt`

---

## Track 4 — Stopwatch / Countdown Timer on Panels

### Spec
- NUMERIC metrics can have `enableStopwatch: true` or `enableCountdown: true` in their config.
- `targetSeconds` sets the countdown target.
- When enabled, the panel shows a timer display alongside the metric value.
- Stopping the stopwatch logs the elapsed duration as a NUMERIC entry (seconds or minutes, per `unit`).
- The countdown shows remaining time; when it reaches zero, it logs automatically.

### Current state
- Config keys `enableStopwatch`, `enableCountdown`, `targetSeconds` are defined in the data model but are not read anywhere. The PanelEditSheet section for this was removed this session (incorrectly — it should have been implemented, not removed).

### Required behaviour

**Panel display when stopwatch enabled:**
- Panel shows metric name + last value (as now)
- Below the value: a `00:00` timer display
- Tap on the timer starts/pauses the stopwatch
- Long tap on the timer resets it
- When stopped (pause → stopped), the elapsed seconds are logged as a NUMERIC entry

**Panel display when countdown enabled:**
- Shows remaining time counting down
- Tap starts/pauses
- When countdown reaches 00:00, it vibrates briefly and logs `targetSeconds` automatically
- Can configure whether it repeats or is one-shot

**ViewModel/state:**
- `HomeViewModel` gains a `Map<Long, TimerState>` where key = metricId
- `TimerState(isRunning, elapsedMs, targetMs?)` updated each second via a `ticker` flow
- Timer state is in-memory only (survives until app is killed) — no DB persistence for running state
- On log: `logMetricEntry` with the measured duration value

**Config creation:**
- `CreateMetricScreen` gets an "Enable stopwatch" and "Enable countdown" toggle for NUMERIC types
- `PanelEditSheet` gets this section restored and actually wired to the metric config (not just stored dead)

**Files:**
New `TimerState.kt` (data class), updated `HomeViewModel.kt`, updated `NumericPanelContent.kt`, updated `CreateMetricScreen.kt`, updated `PanelEditSheet.kt`

---

## Track 5 — BOOLEAN Panel Enhancements

### 5A. Split-tap mode
**Spec:** `tapMode: split` — left half of panel = log `false`, right half = log `true`.

**Approach:** When `tapMode == "split"`, divide the panel hit area into two `Modifier.pointerInput` regions side by side. Show a faint vertical divider. Left labels "✗", right labels "✓".

### 5B. State modes
**Spec:** `stateMode` controls how the "current" value is computed:
- `timestamped` (default): latest entry regardless of time. Already works.
- `daily-reset`: if the latest entry is from before today's `periodResetAnchor` (default 00:00), display as unset (null).
- `persist-until-changed`: always show the last entry regardless of period. Same as timestamped for display; goal checking ignores period.

**Approach:** Add `resolveCurrentValue(metric, entries): MetricEntry?` utility that applies state mode logic. `HomeViewModel` or the `ObservePanelsWithLatestEntriesUseCase` applies this.

### Files
Updated `BooleanPanelContent.kt`, updated `ObservePanelsWithLatestEntriesUseCase.kt` or new `ResolveDisplayValueUseCase.kt`

---

## Track 6 — Goal Indicators

### Spec
All metric types show a visual goal indicator on their panel. The indicator:
- For NUMERIC/INTEGER: a thin fill bar at the bottom of the panel that grows toward goal. Color shifts (e.g. dim → amber → bright) as the value approaches the goal.
- For BOOLEAN: panel tint changes to accent color when goal (`goalValue`) is met.
- For STRING/MULTIPLE_CHOICE: a small frequency dot row showing how many entries this period.

### Approach
- `ResolveGoalSatisfactionUseCase`: takes a `Metric` + list of recent entries → returns `GoalResult(satisfied: Boolean, progress: Float)` (0.0–1.0)
- `PanelCard` passes `GoalResult` down to content composables
- Each composable renders its indicator variant
- Period filtering: entries within the last `periodHours` hours (or since `periodResetAnchor` for fixed mode)

### Files
New `ResolveGoalSatisfactionUseCase.kt`, updated `PanelCard.kt`, updated all panel content composables

---

## Track 7 — Value Visibility & Confirmation Flash

### Spec
Panels can be configured to hide their value. When a hidden panel receives a log, it briefly illuminates (shows the value) then fades back to hidden. This confirms the log was received without permanently exposing the value.

### Approach
- `displayConfig` already has `showValue: Boolean`
- Add `recentlyLogged: Boolean` state per panel in `HomeViewModel` (set to true for 1.5 seconds after any log to that panel's metrics, then cleared)
- In each panel content composable: if `showValue == false` and `recentlyLogged == false` → hide value text. If `showValue == false` and `recentlyLogged == true` → show with fade-in/fade-out animation.

### Files
Updated `HomeViewModel.kt`, updated panel content composables

---

## Track 8 — Log Screen Improvements

### Current state
- Date-grouped list of entries exists
- No edit capability
- No entry detail view
- No filter

### Required behaviour (Roadmap 1h)
- **Grace window editing:** entries within their grace window show an "Edit" button. Tapping opens an inline editor appropriate to the type (toggle for BOOLEAN, number field for NUMERIC, text field for STRING, etc.).
- **Locked entry warning:** entries past their grace window show a "Locked" badge. Tapping shows a confirmation dialog ("This entry is locked. Are you sure you want to edit it?").
- **Entry detail:** tapping an entry row expands it in-place (or navigates to a detail screen) showing full timestamp, value, note, and edit controls.
- **Filter:** a filter chip row at the top: All / Pulses / [per Metric name].

### Files
Updated `LogScreen.kt`, updated `LogViewModel.kt`

---

## Track 9 — Grace Window Enforcement

### Spec
"Lazy: entries past grace window are marked locked on next app open."

### Current state
`editLockedAt` field exists in both `Pulse` and `MetricEntry`. Nothing writes to it.

### Approach
- On each app launch (`MainActivity.onCreate` or `EumeterApplication.onCreate`), run a coroutine:
  - Query all `Pulse` where `editLockedAt IS NULL AND timestamp < (now - graceMs)` → batch-update `editLockedAt = now`
  - Same for `MetricEntry` joined to `Metric` to get per-metric `editGraceMinutes`
- This is a single DB operation, fast, no background job needed.

### Files
Updated `EumeterApplication.kt` or new `EnforceGraceLockUseCase.kt`

---

## Track 10 — Post-Pulse Chip Cleanup

### Current state
The chip appears after a pulse and allows note entry. It is the only note-entry surface.

### After Track 1B (permanent side icons)
The chip's responsibility narrows: it is a confirmation nudge ("Pulse logged — 72 · tap to annotate") that appears briefly. The actual note input is the permanent side icon. The chip should:
- Show the score and a "·" separator
- Have a single tap target that opens the note sheet (same sheet as the permanent side icon)
- Auto-dismiss after `graceWindow / 3` seconds if untouched (not the full grace window — it's a nudge, not a persistent editor)

### Files
Updated `PostPulseChip.kt`, updated `PulseOverlay.kt`

---

## Sequence / Dependencies

```
Track 9 (grace lock)       — no dependencies, can go first
Track 5 (BOOLEAN modes)    — no dependencies
Track 7 (visibility flash) — no dependencies
Track 6 (goal indicators)  — needs Track 5 for BOOLEAN goal resolution
Track 10 (chip cleanup)    — no dependencies
Track 1A (pulse cancel)    — no dependencies
Track 1B (side icons)      — depends on Track 10 (chip narrowed first)
Track 2C (numeric unify)   — must go before 2A, 2B
Track 2A (gear icon)       — depends on Track 2C
Track 2B (slider overlay)  — depends on Track 2C, 2A
Track 4 (stopwatch/timer)  — depends on Track 2C (unified numeric content)
Track 3 (global edit mode) — depends on Tracks 2A, 2B complete
Track 8 (log improvements) — depends on Track 9 (grace lock state reliable)
```

---

## Questions / Decisions needed before implementation

1. **Permanent side icons — always visible or only post-pulse?**
   The spec says "permanently there". Do they show on the very first launch before any pulse is logged? What happens if tapped when no pulse has ever been logged — discard silently, or start a standalone note?

2. **Edit mode "Done" button location?**
   Two options: (a) floating button at top of screen; (b) replaces the Pulse button area temporarily. Preference?

3. **Stopwatch log unit — seconds or minutes?**
   Stopwatch elapsed time logged as integer seconds, or as decimal minutes? Should the user configure this per metric?

4. **Countdown auto-log on zero — always, or only when app is in foreground?**
   What happens if the timer hits zero while the app is backgrounded?

5. **BOOLEAN split-tap — same long-press gesture as standard mode?**
   Or does split-tap mode have no long-press (so the full panel area is split between the two halves)? If long-press triggers edit, does it matter which half the long press is on?

6. **Goal indicator visual style — confirm approach?**
   Thin fill bar at panel bottom for NUMERIC/INTEGER (grows left to right)? Or a different treatment (e.g. colour tint of the whole panel, border glow)?

7. **Period mode logic in display — rolling window computed client-side or DB query?**
   For `periodMode: rolling` with `periodHours: 24`, should we query entries with a `WHERE timestamp > ?` in the DAO, or load all and filter in-memory? (For goal progress tracking, a DB query is more correct.)
