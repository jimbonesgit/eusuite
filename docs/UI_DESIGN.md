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
| Counter mode | Tap = +1 on all NUMERIC and INTEGER panels |
| Numeric panel | Tap = +1; hold = initiates slider; slide to value; release = logs. Release on manual entry icon at slider edge = opens text entry instead |
| Multiple choice panel | Hold-and-slide-release to select; manual entry always an option |
| Value visibility | Configurable on all panels — all types. Hidden panels illuminate then fade on any log to confirm |
| Goal/threshold | Per Metric config: BOOLEAN = user-defined true/false goal; NUMERIC/INTEGER = numeric threshold with over/under direction; STRING/MULTIPLE_CHOICE/SURVEY = frequency-based. Panel fill/color animates toward goal |
| Period reset | All Metrics: configurable rolling window (last N hours) or fixed reset at a custom time (e.g. 06:00 daily, Monday weekly). Defaults to rolling 24h |
| Compound satisfaction | Compound panels: any / all / custom AND/OR rule tree for goal indicator |
| Slider panel expand | Panel expands as overlay above grid (no reflow) |
| Compound panel | **Folders at heart.** A panel containing multiple Metrics. Front panel optionally shows summary/aggregate info (the folder's cover). Two navigation modes: (1) **swipe** — horizontal swipe to move between Metrics in place; (2) **tap mode** — tap the front panel to open folder-style, expanding each Metric for direct access. Mode is per-panel config. |
| Panel management | Long-press on home to edit/remove + unified Manage screen from corner icon |
| Panel config | Grid size + position; show/hide value; value mode (latest or today's total); goal; boolean color states |
| Boolean colors | False = grey (or custom); True = Metric color (or custom). Both configurable |
| Theme direction | Dark-first. Warm bioluminescent — "alternate planet deep sea". Warm, not blue |
| Spacing grid | 8dp base unit |
| Accessibility | WCAG AA, 48dp touch targets minimum |
| Panel grid column count | 4 columns — matches Android home screen standard; enables smoother future home screen widget integration |
| Pulse overlay architecture | Root-level Compose overlay in `MainActivity`, above `NavHost`. Arc expands as full-screen z-ordered layer. Long-term goal: Android system overlay (`TYPE_APPLICATION_OVERLAY`) — floating widget invokable from any app, chat-heads model |
| Panel resize gesture | Corner drag to resize; neighbouring panels are pushed; home is a vertically scrolling grid |
| Tap increment | Always configurable per Metric; default = 1 for all NUMERIC and INTEGER panels |
| Goal check mode (NUMERIC/INTEGER) | Both modes available; user-configured per Metric via `goalCheckMode`: **`latest`** = last single entry vs goal; **`total`** = running period total vs goal |
| SURVEY type | Data model placeholder only — full survey system explicitly deferred to a future dedicated phase |
| Post-Pulse annotation affordance | A chip near the Pulse button remains tappable for the full grace window; tap to add/edit note and tags; fades when window closes |
| Grace window enforcement | Lazy: entries past grace window are marked locked on next app open. No background job required for Phase 1 |
| Boolean persist-until-changed display | `persist-until-changed` panels query the **last entry regardless of period** for both display and goal check (not period-bounded) |
| Empty home state | When no panels exist, home shows a welcome/prompt screen directing user to create their first panel — no blank grid |
| Long-press vs Manage screen scope | Long-press on home = on-screen reposition, resize (corner drag), remove — spatial only. Manage screen = list-based per-Metric config (name, type, config, archive) |
| Compound swipe vs grid scroll | Horizontal swipe within a compound panel (swipe mode) is prioritised (consumed by panel's pager); vertical scroll handled by outer grid. Requires explicit gesture handling — in scope. Tap mode avoids this conflict entirely — tap opens the folder, no swipe interception needed. |

---

## ⚠ PROPOSAL — Drafted, Not Yet Confirmed

These are placeholders. Do not build against them.

- Secondary screen layouts (log history, manage panels, survey builder, settings, analysis)
- Exact color palette (theme direction confirmed, specific hex values not)
- Pulse arc visual detail (bloom radius, arc width, animation timing, glow feel)
- Panel visual states (empty vs logged — exact treatment TBD)
- Survey fill UX inside the panel/overlay flow — **DEFERRED**: SURVEY is a data model placeholder only; full survey system is a separate dedicated future phase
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

- Immediately after logging, a **small chip** appears near the Pulse button. It stays visible and tappable for the full duration of the grace window.
- Tapping the chip opens note and tag fields inline.
- If the chip is never tapped, it fades out when the grace window closes.
- After the grace window: entry is **locked**. Editing requires a prominent explicit warning.

### Overlay Architecture

The Pulse button and arc live as a root-level overlay in `MainActivity`, rendered above the `NavHost` and all navigation content. The arc expands as a full-screen z-ordered composable layer. This guarantees the Pulse is always present regardless of the active screen.

**Long-term goal:** Android system overlay (`TYPE_APPLICATION_OVERLAY` permission) — a floating widget the user can invoke from any app, following the Facebook Messenger chat-heads model. Out of scope for the initial release; architecture should not actively prevent it.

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

### Empty State
When the user has no panels yet, the home grid is replaced with a welcome prompt directing them to create their first panel. No blank grid is shown.

---

## Panels ✅

Panels are **view widgets on the home grid** pointing at one or more **Metric** entities.

- A Metric and its first Panel are **created in a single flow** — but stored as separate records.
- **Grid column count** — 4 columns, matching the Android home screen standard. Enables smoother future home screen widget integration.
- **Variable grid size** — user-set per panel (e.g. 1×1, 2×1, 1×2, 2×2 within the 4-column grid).
- **Order fully customizable.**
- **Resize gesture** — corner drag to resize a panel; neighbours are pushed. Home is a vertically scrolling grid.
- **Compound panels** — a single panel can contain multiple Metrics. **Mental model: a folder.** The front panel is the folder cover — it can optionally display summary/aggregate info about its contents (e.g. a combined goal indicator, a count of satisfied metrics). Navigation is either by horizontal swipe within the panel, or by tap-to-open (folder mode) where tapping the front panel opens each Metric for direct access. Managed via homescreen-folder interaction in edit mode (see below).
- **Long-press on home** — enters edit mode for on-screen reposition, resize (corner drag), and remove. Scope is spatial/layout only.
- **Manage screen (corner icon)** — list-based view of all Metrics: rename, reconfigure type/config, archive. Overlapping in surface but distinct in scope from long-press.
- **Archive ↔ homescreen are tightly coupled** — archiving a Metric immediately removes its panel from the homescreen. Unarchiving restores it. The panel entity is never deleted by archival; the homescreen simply filters out panels whose every Metric is archived. For compound panels, only the archived Metric's slot is removed; the panel stays visible as long as at least one Metric remains active.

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
| **NUMERIC** | numeric | Tap = +1 (configurable increment). Hold = initiates slider; slide to value; release = logs. Release on manual entry icon at slider edge = opens numeric keypad. Stopwatch and/or countdown optionally add in-app widget alongside. | min?, max?, step?, tapIncrement?, sliderDefault?, enableStopwatch?, enableCountdown?, targetSeconds?, goalValue?, goalDirection?: over\|under, goalCheckMode?: latest\|total, satisfactionCount?, periodMode?: rolling\|fixed, periodHours?, periodResetAnchor? |
| **INTEGER** | integer | Tap = +1 (configurable increment). Hold = initiates slider; release = logs. Release on manual entry icon = numeric keypad. | min?, max?, tapIncrement?, sliderDefault?, goalValue?, goalDirection?: over\|under, goalCheckMode?: latest\|total, satisfactionCount?, periodMode?, periodHours?, periodResetAnchor? |
| **STRING** | string | Tap → text input overlay. | satisfactionCount?, periodMode?: rolling\|fixed, periodHours?, periodResetAnchor? |
| **MULTIPLE_CHOICE** | string | Hold-and-slide-release to select option. Stores selected label. Manual entry always an option. | options: [string], satisfactionCount?, periodMode?: rolling\|fixed, periodHours?, periodResetAnchor? |
| **SURVEY** | — | **Deferred — placeholder only.** Future metric type; full survey system is a dedicated future phase. Data model entries exist as forward scaffolding. | satisfactionCount?, periodMode?: rolling\|fixed, periodHours?, periodResetAnchor? (uses Metric.surveyId FK) |

---

### Panel Interaction Model ✅

**Tap:**
- BOOLEAN (toggle mode): toggles state
- BOOLEAN (split mode): left zone = false, right zone = true
- NUMERIC / INTEGER: logs +1 with timestamp
- STRING: opens text input overlay
- SURVEY: opens survey fill flow

**Hold-and-slide-release (NUMERIC / INTEGER / MULTIPLE_CHOICE):**
- NUMERIC / INTEGER: hold initiates slider; slide to value; release = logs. Release on the manual entry icon at the slider edge = opens **numeric keypad** (not full keyboard). Default tap increment and initial slider scale are both configurable per Metric.
- MULTIPLE_CHOICE: slide to desired option, release = logs selection. Options display as a **vertical list rising from the panel**. Manual entry always available alongside.

**Tap-and-hold:**
- (no distinct tap-and-hold actions — hold immediately initiates the slider)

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
| NUMERIC / INTEGER | `goalValue` + `goalDirection: over\|under` + `goalCheckMode: latest\|total` | User-configured: `latest` checks the most recent single entry; `total` checks the running period total. Direction: `over` = reach/exceed, `under` = keep below |
| STRING | `satisfactionCount`, `satisfactionPeriodHours` | `satisfactionCount` entries logged within the period |
| MULTIPLE_CHOICE | same | same |
| SURVEY | same | `satisfactionCount` SurveyResponses completed within the period |

Periods reset on the configured schedule. `periodMode: rolling` = last N hours always; `periodMode: fixed` = resets at a user-set anchor time (e.g. 06:00 daily). All Metric types support this. Defaults to rolling 24h.

**Compound panel satisfaction display** — set per panel, applies when a panel has multiple Metrics:
- `any` — satisfied if any Metric in the panel is satisfied (flat OR shortcut)
- `all` — satisfied only when every Metric is satisfied (flat AND shortcut)
- `custom` — arbitrary AND/OR rule tree; UI exposes a nested rule builder where each group has an AND/OR toggle and children can be individual metrics or further nested groups

---

### Boolean Color States ✅

| State | Default | Configurable? |
|-------|---------|---------------|
| False | Grey | Yes — custom color |
| True | Metric's accent color | Yes — custom color |

Both true and false colors are independently customizable per panel.

---

### Compound Panel ✅

> **Core mental model: a folder.** A compound panel is essentially a folder of Metrics. The front panel is the folder cover — it exists to give you access to its contents, and optionally to summarise them. The summary (goal indicator, aggregate value, combined state) is front matter on the folder: useful, but secondary to the folder's primary purpose of grouping and providing access. Keeping this model in mind prevents compound panels from becoming confusing — they are folders first, dashboards second.

A Panel pointing at multiple Metrics:
- Displays the front panel (folder cover) by default. The front panel can show a summary/aggregate of its Metrics (goal indicator, count of satisfied, a representative value) — all optional and configurable.
- Each Metric in the panel follows its own interaction model (tap/hold rules above).
- Goal indicator on the panel uses the panel's `satisfactionMode` (any / all / custom) to determine when the panel is considered satisfied.
- Use case: one "Exercise" panel containing Running, Cycling, Swimming.

#### Navigation Modes

Two modes for moving between the Metrics inside a compound panel, configured per panel:

**Swipe mode** (existing)
- Horizontal swipe within the panel reveals the next Metric's input in place.
- Pager model — Metrics are pages; swipe left/right to cycle.
- Front panel is Metric 1 (or a dedicated summary page if configured).
- **Gesture conflict:** horizontal swipe consumed by the panel's pager; vertical scroll handled by outer grid. Requires explicit `nestedScrollConnection` / gesture priority — in scope, analogous to Android home screen widgets with horizontal scroll.

**Tap mode (folder open)**
- Tapping the front panel of the compound panel **opens it like a folder**: the panel expands to reveal each contained Metric as a directly accessible item.
- Each Metric is presented inline, ready for its normal interaction (tap/hold/slide).
- Mirrors the homescreen folder open animation — opens in-place from the panel's position.
- Close: tap anywhere outside the open compound panel, or press Back, to collapse back to the front panel.
- Use case: when the user wants a single tap to reach any Metric inside without swiping past others.

#### Compound Panel Edit Mode — Homescreen Folder Model

> The edit-mode interactions below are deliberately consistent with the folder mental model: compound panels behave like folders not just conceptually but in their spatial/gestural vocabulary. Creating, opening, and reorganising compound panels should feel exactly like working with folders on a home screen.

Managing which Metrics belong to a compound panel uses the same mental model as Android homescreen folders:

**Creating a compound panel:**
- In edit mode, drag one panel on top of another → they merge into a compound panel. The dragged panel's Metric is added to the target; the dragged panel is removed.
- Immediately after merge, a small **"Undo"** button appears **overlaid on the compound panel itself** (not in a global snackbar). It is transient — disappears automatically after ~3 seconds, or immediately on any further interaction with the grid. Tapping it reverses the merge: the panels return to their previous positions and sizes.

**Entering a compound panel:**
- In edit mode, tap a compound panel → the panel **opens in-place**, expanding to reveal its contained Metrics as individual draggable sub-cards arranged inside the panel boundary. The rest of the grid dims.

**Removing a Metric from a compound panel:**
- With the compound panel open, drag a sub-card out beyond the panel boundary → it is extracted and placed on the grid as a new standalone panel. No slide-to-remove; no popup.

**Adding a Metric to an open compound panel:**
- Drag any standalone panel from the grid into the open compound panel → its Metric is merged in.

**Closing the compound panel:**
- Tap anywhere outside the open compound panel boundary, or press Back, to collapse it back to its normal view.

**Compound panel with only one Metric remaining:**
- If the last extraction would leave zero Metrics the gesture is rejected (sub-card snaps back). If extraction leaves exactly one Metric it becomes a regular (non-compound) panel automatically.

**Other settings (size, colours, display config):**
- Still accessed via the settings gear icon that appears on panels in edit mode — this opens the `PanelEditSheet` bottom sheet. That sheet no longer includes the compound metric picker (managed spatially instead).

---

### Panel Display Config ✅

Stored per Panel:

| Setting | Options |
|---|---|
| Grid size | 1×1, 2×1, 1×2, 2×2 (and more) |
| Show current value | On / Off (applies to all types; hidden panels illuminate-then-fade on log to confirm) |
| Value mode | Latest single entry / Today's running total. For `persist-until-changed` BOOLEAN panels: always shows the last recorded entry regardless of period |
| False color | Custom hex or default grey |
| True color (BOOLEAN) | Custom hex or Metric color |
| Satisfaction mode | (compound panels only) any / all / custom (AND/OR tree) |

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
- **Survey Builder** — create and edit question sets. **Deferred**: SURVEY is a data model placeholder only; full survey system is a dedicated future phase.
- **Settings** — theme, edit-lock durations, notifications, export.
- **Analysis / Insights** — Phase 2.


