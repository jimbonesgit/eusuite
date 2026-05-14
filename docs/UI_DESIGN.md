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
| Pulse value display | Arc color shift + large number while dragging |
| Post-pulse | Note/tags fade in briefly; re-editable for a few minutes; locked after (warning to edit) |
| Panels are views | Panels point at separate Metric entities — not the same thing |
| Yes/No panel | Configurable per panel: daily reset OR timestamped event each log |
| Slider panel | Tapping the panel expands it **as an overlay** (floats above grid, no reflow) |
| Panel management | Unified Manage screen (from corner icon) + long-press a panel on home to edit/remove |
| Theme direction | Dark-first. Warm bioluminescent glow — "alternate planet deep sea" (not blue) |

---

## ⚠ PROPOSAL — Drafted, Not Yet Confirmed

These are placeholders. Do not build against them.

- Secondary screen layouts (log history, manage panels, survey builder, settings, analysis)
- Exact color palette (theme direction confirmed, specific values not)
- Pulse arc visual detail (bloom, glow radius, arc width, animation timing)
- Panel visual states (empty vs logged — exact treatment)
- Survey panel: how a survey fill works inside the panel/overlay flow
- Onboarding (first launch, adding first panels)
- Notification / reminder model
- Whether panels can show recent history inline (sparkline, last value, etc.)
- Full list of panel input types beyond yes/no, slider, survey
- Pulse scale — confirmed as 1–100 but not confirmed as final or whether it's labeled at all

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

## Panels ✅ (partially)

Panels are **view widgets on the home grid** pointing at an underlying **Metric** entity. Creating a panel is separate from creating the Metric it displays.

- **Variable grid size** — small square for simple types, wider for richer inputs. Sizes are user-set.
- **Order fully customizable.**
- **Management:** from the corner icon's Manage screen, or long-press a panel on home to edit/remove.

### Panel Types ✅

| Type | Interaction | Notes |
|------|-------------|-------|
| **Yes / No** | Tap toggles the panel. Reset mode configurable per panel (daily reset OR timestamped event). | |
| **Numeric / Slider** | Tap opens the panel **as an overlay** above the grid (no reflow). Input is inline in expanded panel. | |
| **Survey** | Tap opens the survey fill flow. | Exact fill UX ⚠ TBD |
| **Task list** | Short checklist inline in panel; tap to check off. | Phase TBD |
| *(more TBD)* | | |

### Panel Visual States ⚠ TBD
Empty (not logged today) vs logged — must be visually distinct. Exact treatment TBD in design-system phase.

---

## Secondary Screens ⚠ UNDESIGNED

Accessible from the corner icon. No layouts decided yet.

- **Log / History** — browse all past Pulses and Metric entries.
- **Manage** — unified screen: add/remove/resize/reorder panels; create/edit Metrics.
- **Survey Builder** — create and edit question sets (used by survey-type panels).
- **Settings** — theme, Pulse edit-lock duration, notifications, export.
- **Analysis / Insights** — Phase 2.

