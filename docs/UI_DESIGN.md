# eumeter — UI Design

---

## ✅ GREENLIT — Confirmed Design Decisions

These are locked and can be built against.

| Topic | Decision |
|---|---|
| Central gesture name | **Pulse** |
| Data entity name | **Metric** — the thing a panel points at |
| Home layout | Greeting (top) → scrollable panel grid → Pulse button (bottom, always present) |
| Navigation model | No tabs. Home is the app. Small corner icon → secondary screens |
| Pulse gesture | Press → arc expands outward → drag around arc → release registers |
| Pulse value display | Arc color shift + large number while dragging. Warm colors throughout — no blues |
| Post-pulse | Note/tags fade in briefly; re-editable for a configurable grace window; locked after (warning to edit) |
| Panels are views | Panels point at Metric entities — separate records. Metric + Panel created together in one flow |
| Every log = new row | Multiple entries per day always allowed; every log is a separate timestamped row |
| Edit locking | Pulse: configurable grace window. Metric entries: configurable per Metric (grace window or always editable) |
| Boolean panel | Configurable per Metric: daily reset OR timestamped event |
| Counter panel | Tap = +1; hold = direct number entry. Hidden face: illuminates then fades on tap |
| Numeric panel | Tap = direct entry; hold = slider |
| Goal/threshold | Panels can have a numeric goal; fill/color animates toward it as today's total approaches |
| Slider panel expand | Panel expands as overlay above grid (no reflow) |
| Compound panel | One Panel can contain multiple Metrics; swipe horizontally within the panel to navigate them |
| Panel management | Long-press on home to edit/remove + unified Manage screen from corner icon |
| Panel config | Grid size + position; show/hide value; value mode (latest or today's total); goal; boolean color states |
| Boolean colors | False = grey (or custom); True = Metric color (or custom). Both configurable |
| Theme direction | Dark-first. Warm bioluminescent — "alternate planet deep sea". Warm, not blue |
| Spacing grid | 8dp base unit |
| Accessibility | WCAG AA, 48dp touch targets minimum |

---

## ⚠ PROPOSAL — Drafted, Not Yet Confirmed

These are placeholders. Do not build against them.

- Secondary screen layouts (log history, manage panels, survey builder, settings, analysis)
- Exact color palette (theme direction confirmed, specific hex values not)
- Pulse arc visual detail (bloom radius, arc width, animation timing, glow feel)
- Panel visual states (empty vs logged — exact treatment TBD)
- Survey fill UX inside the panel/overlay flow
- Onboarding (first launch, adding first panels)
- Notification / reminder model
- Whether panels can show recent history inline (sparkline, last value — leaning yes but not confirmed)
- Pulse scale — confirmed 1–100 conceptually; whether it's labeled on the arc is TBD

---

## Design Principles

1. **Gestures over taps** — smooth, thumb-native interactions that integrate into flow rather than interrupt it.
2. **Always available** — the Pulse is never more than a thumb-press away, on any screen.
3. **Custom surface** — the home screen is shaped by the user's own panels, not a fixed app layout.
4. **Honest data** — once recorded, entries become progressively harder to change; the data is trusted.
5. **Calm presence** — dark, warm, alive — like something organic, not a dashboard.

---

## Navigation Model ✅

The app is **not tab-based.** The home screen is the app.

- **Home** — the entire primary surface: greeting + scrollable panel grid + Pulse button.
- **Corner icon** (small, top-right) — reveals nav to secondary areas: log history, panel management, survey builder, settings, analysis (Phase 2).

No bottom navigation bar. The only persistent bottom element is the Pulse button.

---

## Pulse ✅

**Always present, on every screen, at the bottom center.**

A Pulse is a timestamped 1–100 reading, optionally annotated.

### Gesture

1. User presses and holds the glowing Pulse button at the bottom.
2. A **circular arc expands outward** from the button.
3. User **drags around the arc** — position maps to a value (1–100).
4. While dragging: **arc shifts color** along its length + **large number** shows current value.
5. **Releasing the finger** registers the value. No confirm step. Arc collapses.

### Post-Pulse

- Optional note and tag fields **fade in briefly** near the button.
- If untouched, they fade out in a few seconds.
- Within a **few-minute window**, the entry can be tapped to add note/tags freely.
- After that window: entry is **locked**. Editing requires a prominent explicit warning.

### Visual Character *(palette TBD — see Design System)*

- The button is always glowing with a soft ambient bloom — alive and ready.
- Arc: warm bioluminescent glow, not blue. Exact colors TBD in design-system phase.
- Value number: large, floats above the arc during drag.

---

## Home Screen ✅

### Layout

```
┌─────────────────────────────────────┐
│  Good morning, Wednesday        [⚙] │  ← time-aware greeting + corner nav icon
├─────────────────────────────────────┤
│                                     │
│  ┌──────┐  ┌───────────────────┐    │
│  │      │  │                   │    │  ← panels, variable grid size
│  │      │  │                   │    │    fully customizable order
│  └──────┘  └───────────────────┘    │
│                                     │
│  ┌───────────────────┐  ┌──────┐    │
│  │                   │  │      │    │
│  └───────────────────┘  └──────┘    │
│                                     │
│  ┌──────┐  ┌──────┐  ┌──────┐       │
│  │      │  │      │  │      │       │
│  └──────┘  └──────┘  └──────┘       │
│                                     │
│  ...scrolls...                      │
│                                     │
├─────────────────────────────────────┤
│              ( ● )                  │  ← Pulse button, always visible
└─────────────────────────────────────┘
```

### Greeting
Time-aware text ("Good morning", "Good evening", etc.) + date. Minimal.

---

## Panels ✅

Panels are **view widgets on the home grid** pointing at one or more **Metric** entities.

- A Metric and its first Panel are **created in a single flow** — but stored as separate records.
- **Variable grid size** — user-set per panel.
- **Order fully customizable.**
- **Compound panels** — a single panel can contain multiple Metrics, navigated by horizontal swipe within the panel. No extra taps needed.
- **Management:** long-press a panel on home to edit/remove; or use the unified Manage screen from the corner icon.

---

### Metric Input Types ✅

Two-tier system. Base storage types (classic data types) define what MetricEntry holds. Metric input types are user-facing and built on top.

**Base storage types:**

| Base type | Field stored | Kotlin |
|-----------|--------------|--------|
| boolean   | `valueBool`  | Boolean? |
| numeric   | `valueNumeric` | Double? |
| integer   | `valueInt`   | Long? |
| string    | `valueText`  | String? |

**Metric types (user-facing):**

| Type | Base | Panel interaction | Config |
|------|------|------------------|--------|
| **BOOLEAN** | boolean | Tap = toggle. Configurable: daily reset or timestamped. | — |
| **NUMERIC** | numeric | Tap = direct entry. Hold = slider. Unit label shown. Manual entry always available. `enableStopwatch` and/or `enableCountdown` optionally add in-app timer widgets alongside manual — same data either way. | min?, max?, step?, enableStopwatch?, enableCountdown?, targetSeconds? |
| **INTEGER** | integer | Tap = direct number entry. Hold = direct entry. | min?, max? |
| **COUNTER** | integer | Tap = +1 immediately. Hold = direct number entry. Hidden face: illuminates then fades on tap. | — |
| **STRING** | string | Tap → text input overlay. | — |
| **MULTIPLE_CHOICE** | string | Tap → choice list overlay. Stores selected label. | options: [string] |
| **SURVEY** | — | Tap → survey fill flow → `SurveyResponse`. No `MetricEntry` produced. | — (uses Metric.surveyId FK) |

---

### Panel Interaction Model ✅

**Tap:**
- BOOLEAN: toggles
- COUNTER: immediately logs +1 with timestamp. If value is **hidden** on the panel face: panel briefly illuminates then fades — confirms the log without persistent display.
- NUMERIC / INTEGER: opens direct entry (or starts/stops timer if `inputMode` is stopwatch/countdown)
- MULTIPLE_CHOICE: opens choice list overlay
- TIMER: starts stopwatch if stopped; stops and logs elapsed if running
- SURVEY: opens survey fill flow

**Tap-and-hold:**
- COUNTER: opens direct number input
- NUMERIC: opens slider
- INTEGER: opens direct number input

**Hidden vs visible value:**
- Configurable per panel. When visible: shows today's latest value or today's total (user's choice).
- For numeric types with a **goal**: panel fill and/or color animates toward the goal as the running total grows.

---

### Boolean (YES_NO) Color States ✅

| State | Default | Configurable? |
|-------|---------|---------------|
| False | Grey | Yes — custom color |
| True | Metric's accent color | Yes — custom color |

Both true and false colors are independently customizable per panel.

---

### Compound Panel ✅

A Panel pointing at multiple Metrics:
- Displays the first Metric by default.
- **Horizontal swipe within the panel** reveals the next Metric's input.
- Each Metric in the panel follows its own interaction model (tap/hold rules above).
- Use case: one "Exercise" panel containing Running, Cycling, Swimming — no extra taps to switch between them.

---

### Panel Display Config ✅

Stored per Panel:

| Setting | Options |
|---|---|
| Grid size | 1×1, 2×1, 1×2, 2×2 (and more) |
| Show current value | On / Off |
| Value mode | Latest single entry / Today's running total |
| Goal / threshold | Optional numeric target; panel animates toward it |
| False color | Custom hex or default grey |
| True color (YES_NO) | Custom hex or Metric color |

---

### Panel Visual States ⚠ (direction confirmed, exact treatment TBD)
- Empty (nothing logged today) vs logged must be visually distinct.
- For YES_NO: grey → accent color is the primary state change.
- For numeric: panel fill toward goal is the primary indicator.
- Exact glow, fill, and animation details to be decided in design-system phase.

---

## Secondary Screens ⚠ UNDESIGNED

Accessible from the corner icon. No layouts decided yet.

- **Log / History** — browse all past Pulses and Metric entries.
- **Manage** — unified screen: add/remove/resize/reorder panels; create/edit Metrics and Surveys.
- **Survey Builder** — create and edit question sets (used by survey-type Metrics).
- **Settings** — theme, edit-lock durations, notifications, export.
- **Analysis / Insights** — Phase 2.


