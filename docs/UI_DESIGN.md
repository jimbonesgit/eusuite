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
| Boolean panel | State modes: timestamped event, daily reset, or persist-until-changed. Optional split-tap (left = false, right = true) vs toggle |
| Counter mode | Optional on NUMERIC or INTEGER Metrics: tap = +1; hold = direct entry |
| Numeric panel | Hold = initiates slider; slide to value; release to log. Release on manual entry icon (at slider edge) = opens text entry instead. Counter mode: tap = +1, hold = direct entry |
| Multiple choice panel | Hold-and-slide-release to select; manual entry always an option |
| Value visibility | Configurable on all panels — all types. Hidden panels illuminate then fade on any log to confirm |
| Goal/threshold | Per Metric config: BOOLEAN = user-defined true/false goal; NUMERIC/INTEGER = numeric threshold with over/under direction; STRING/MULTIPLE_CHOICE/SURVEY = frequency-based. Panel fill/color animates toward goal |
| Period reset | All Metrics: configurable rolling window (last N hours) or fixed reset at a custom time (e.g. 06:00 daily, Monday weekly). Defaults to rolling 24h |
| Compound satisfaction | Compound panels: any / all / proportion of Metrics satisfied for goal indicator |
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
| **BOOLEAN** | boolean | Tap = toggle (default) or split-tap (left = false, right = true). State modes: timestamped, daily-reset, persist-until-changed. | tapMode?: toggle\|split; stateMode?: timestamped\|daily-reset\|persist; goalValue?: true\|false |
| **NUMERIC** | numeric | Hold = initiates slider; slide to value; release = logs. Release on manual entry icon at slider edge = opens manual text entry. No action on bare tap (counter mode: tap = +1, hold = direct entry). Stopwatch and/or countdown optionally add in-app widget alongside. | min?, max?, step?, enableCounter?, enableStopwatch?, enableCountdown?, targetSeconds?, goalValue?, goalDirection?: over\|under, satisfactionCount?, periodMode?: rolling\|fixed, periodHours?, periodResetAnchor? |
| **INTEGER** | integer | Hold = initiates slider; release = logs; release on manual entry icon = manual text entry. No action on bare tap (counter mode: tap = +1, hold = direct entry). | min?, max?, enableCounter?, goalValue?, goalDirection?: over\|under, satisfactionCount?, periodMode?, periodHours?, periodResetAnchor? |
| **STRING** | string | Tap → text input overlay. | satisfactionCount?, periodMode?: rolling\|fixed, periodHours?, periodResetAnchor? |
| **MULTIPLE_CHOICE** | string | Hold-and-slide-release to select option. Stores selected label. Manual entry always an option. | options: [string], satisfactionCount?, periodMode?: rolling\|fixed, periodHours?, periodResetAnchor? |
| **SURVEY** | — | Tap → survey fill flow → `SurveyResponse`. No `MetricEntry` produced. | satisfactionCount?, periodMode?: rolling\|fixed, periodHours?, periodResetAnchor? (uses Metric.surveyId FK) |

---

### Panel Interaction Model ✅

**Tap:**
- BOOLEAN (toggle mode): toggles state
- BOOLEAN (split mode): left zone = false, right zone = true
- NUMERIC / INTEGER (default): no action on bare tap
- NUMERIC / INTEGER (counter mode): immediately logs +1 with timestamp
- STRING: opens text input overlay
- SURVEY: opens survey fill flow

**Hold-and-slide-release (primary entry for NUMERIC / INTEGER):**
- NUMERIC / INTEGER (default): hold initiates slider; slide to value; release = logs. Release on the manual entry icon at the slider edge = opens text entry instead.
- MULTIPLE_CHOICE: slide to desired option, release = logs selection. Manual entry always available alongside.

**Tap-and-hold:**
- NUMERIC / INTEGER (counter mode): opens direct number entry

**Period reset (all Metric types):**
- `periodMode: rolling` — satisfaction window is a rolling window of the last N hours (e.g. last 24h, always current)
- `periodMode: fixed` — window resets at a user-set anchor time (e.g. 06:00 daily, Monday 00:00 weekly)
- Defaults to rolling 24h if not configured.

**Value visibility (all panels):**
- Configurable per panel for all types. When hidden: panel briefly illuminates then fades on any log — confirms without persistent display.
- When visible: shows today’s latest value or today’s running total (user’s choice).
- For NUMERIC/INTEGER with a goal: panel fill/color animates toward the goal as running total approaches.

---

### Goal & Satisfaction ✅

Each Metric can have an optional goal in its config. The goal is always user-defined.

| Type | Goal config | Satisfied when |
|------|-------------|----------------|
| BOOLEAN | `goalValue: true\|false` | Latest/any entry in the period matches the user-set value |
| NUMERIC / INTEGER | `goalValue` + `goalDirection: over\|under` | Running total or latest meets the condition (over = reach/exceed, under = keep below) |
| STRING | `satisfactionCount`, `satisfactionPeriodHours` | `satisfactionCount` entries logged within the period |
| MULTIPLE_CHOICE | same | same |
| SURVEY | same | `satisfactionCount` SurveyResponses completed within the period |

Periods reset on the configured schedule. `periodMode: rolling` = last N hours always; `periodMode: fixed` = resets at a user-set anchor time (e.g. 06:00 daily). All Metric types support this. Defaults to rolling 24h.

**Compound panel satisfaction display** — set per panel, applies when a panel has multiple Metrics:
- `any` — satisfied indicator if any Metric in the panel is satisfied
- `all` — satisfied only when every Metric in the panel is satisfied
- `proportion` — fill/gradient reflects what fraction of the panel’s Metrics are satisfied

---

### Boolean Color States ✅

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
- Goal indicator on the panel uses the panel’s `satisfactionMode` (any / all / proportion) to reflect how many of its Metrics are satisfied.
- Use case: one "Exercise" panel containing Running, Cycling, Swimming — no extra taps to switch between them.

---

### Panel Display Config ✅

Stored per Panel:

| Setting | Options |
|---|---|
| Grid size | 1×1, 2×1, 1×2, 2×2 (and more) |
| Show current value | On / Off (applies to all types; hidden panels illuminate-then-fade on log to confirm) |
| Value mode | Latest single entry / Today's running total |
| False color | Custom hex or default grey |
| True color (BOOLEAN) | Custom hex or Metric color |
| Satisfaction mode | (compound panels only) any / all / proportion |

---

### Panel Visual States ⚠ (direction confirmed, exact treatment TBD)
- Empty (nothing logged today) vs logged must be visually distinct.
- For BOOLEAN: grey → accent color is the primary state change.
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


