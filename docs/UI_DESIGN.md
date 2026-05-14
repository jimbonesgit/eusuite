# eumeter — UI Design

> **Status:** Home screen, check-in gesture, and panel model confirmed with user.
> Secondary screens (log, settings, survey builder, analysis) are intentionally undesigned — TBD.

---

## Design Principles

1. **Gestures over taps** — smooth, thumb-native interactions that integrate into flow rather than interrupt it.
2. **Always available** — the check-in action is never more than a thumb-press away, on any screen.
3. **Custom surface** — the home screen is shaped by the user's own panels, not a fixed app layout.
4. **Calm, not clinical** — soft palette, no aggressive nudges, no gamification.
5. **Honest data** — once recorded, entries become progressively harder to change; the data is trusted.

---

## Navigation Model

The app is **not tab-based.** The home screen is the app.

- **Home** — the entire primary surface: greeting + scrollable panel grid + check-in button.
- **Corner icon** (small, top-right) — reveals nav to secondary areas: log history, panel management, survey builder, settings, analysis (Phase 2). These are tucked away; the user doesn't need them for daily use.

No bottom navigation bar. The only persistent bottom element is the check-in button.

---

## The Check-In Button

**Always present, on every screen, at the bottom center.**

> The name "check-in" and what the central concept is called in-app are **not locked.** Name TBD.

### Interaction

1. User presses and holds the large glowing button at the bottom.
2. A **circular arc expands outward** from the button on press.
3. User **drags around the arc** — position on the arc maps to a value (1–100 or equivalent scale).
4. **Releasing the finger** registers the value. No confirm step.
5. The arc collapses. Entry is saved.

### Post-Registration

- A brief fade-in of **optional note and tag fields** appears near the button.
- If untouched, they **fade out after a few seconds**.
- Within a **few-minute window**, the user can tap the entry in the log to re-open and add note/tags freely.
- After that window closes, the entry is **locked**. Any edit requires a prominent, explicit warning before proceeding.

### Visual Character *(exact style TBD — to be defined in component/theme phase)*

- The button should feel **glowing / alive** — a soft ambient glow suggesting it's always ready.
- The arc expands outward from the button origin; dragging around it changes the value.
- The current value is displayed somewhere during the drag (exact placement TBD).
- Arc color, thickness, and value markers are TBD.

---

## Home Screen

### Layout

```
┌─────────────────────────────────────┐
│  Good morning, Wednesday        [⚙] │  ← time-aware greeting + corner nav icon
├─────────────────────────────────────┤
│                                     │
│  ┌──────┐  ┌───────────────────┐    │
│  │      │  │                   │    │
│  │      │  │                   │    │
│  └──────┘  └───────────────────┘    │
│                                     │  ← scrollable panel grid
│  ┌───────────────────┐  ┌──────┐    │     panels variable size
│  │                   │  │      │    │     order fully custom
│  └───────────────────┘  └──────┘    │
│                                     │
│  ┌──────┐  ┌──────┐  ┌──────┐       │
│  │      │  │      │  │      │       │
│  └──────┘  └──────┘  └──────┘       │
│                                     │
│  ...scrolls...                      │
│                                     │
├─────────────────────────────────────┤
│              ( ● )                  │  ← check-in button, always visible
└─────────────────────────────────────┘
```

### Greeting
Time-aware text ("Good morning", "Good evening", etc.) + date. Minimal — does not compete for attention.

### Panel Grid

- A **scrollable grid** of user-defined panels.
- Each panel is **one thing** the user wants to track or interact with: an activity, a measure, a survey, etc.
- Panels have **variable grid sizing** — a simple yes/no might be a small square; a richer input might span wider.
- The grid **order and sizing are fully customizable** by the user.

#### Panel Types *(confirmed so far)*

| Type | Interaction |
|------|-------------|
| **Yes / No** | Tap once to mark done for the day; tap again to undo. |
| **Numeric / Slider** | Tap opens an inline or sheet-based input. |
| **Survey** | Tap opens the survey fill flow for that survey. |
| **Pending / Task list** | Shows a short checklist inline; tap to check off. *(Phase TBD)* |
| *(more TBD)* | Panel types grow with the data model. |

Panel visual: icon + label at minimum. A logged/completed state should be visually distinct from empty (exact style TBD — to be defined in design-system phase).

### Check-In Button
Fixed at the bottom of home, visible even while scrolling the panel grid. Described in full above.

---

## Secondary Screens *(behind the corner icon — not yet designed)*

Rough intent only — no layout decisions made:

- **Log / History** — browse all past entries across check-ins and panels.
- **Manage Panels** — add, remove, resize, reorder panels on the home grid.
- **Survey Builder** — create and edit question sets used by survey-type panels.
- **Settings** — theme, edit-lock window duration, notifications, export. (TBD)
- **Analysis / Insights** — Phase 2.

---

## What Is Not Decided Yet

- What the central check-in concept is called in-app
- Visual design of the check-in arc (color, thickness, value display during drag)
- Panel add/resize/reorder UX (edit mode? long-press?)
- Whether panels can show recent history inline (e.g. a small sparkline or last value)
- Notification / reminder model
- Onboarding (first launch, adding first panels)
- Full list of panel input types beyond the four above
- All secondary screen layouts
- Color & motion specifics (see `docs/design-system/DESIGN_SYSTEM.md` for current draft — also subject to revision)
