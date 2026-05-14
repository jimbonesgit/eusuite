# eumeter — UI Design

## Design Principles

1. **Speed first** — the most common action (check-in) must take ≤ 3 taps from any screen.
2. **Calm, not clinical** — soft palette, generous spacing, no aggressive notifications.
3. **Flexible but not overwhelming** — power features (survey builder, analysis) are discoverable, not in the way.
4. **Honest data** — no gamification, streaks, or guilt-based nudges.

---

## Navigation Structure

```
Bottom Navigation Bar (4 tabs)
├── Home        — quick check-in + today's trackers at a glance
├── Log         — full history of all entries
├── Surveys     — survey library (list, create, fill)
└── Insights    — charts and analysis (Phase 2)
```

Floating Action Button (FAB) is persistent on Home and Log — always opens the quick check-in sheet.

---

## Screens

---

### 1. Home Screen

**Purpose:** Frictionless daily entry point.

**Layout (top to bottom):**
- Greeting header (time-aware: "Good morning", etc.) + today's date
- **Quick Check-In card** — large, prominent
  - Label: "How are you feeling?"
  - Single full-width slider 1–100 with gradient fill (cool → warm)
  - Current value displayed large (e.g. "72")
  - Emotion label zones (e.g. 1–20 "rough", 21–40 "low", 41–60 "okay", 61–80 "good", 81–100 "great") — subtle, not prescriptive
  - Optional note field (collapsed by default, tap to expand)
  - "Log it" button
- **Today's Trackers** — horizontal scroll strip of tracker cards
  - Each card: icon, name, quick-entry control (toggle for YES_NO, +/– for COUNT, tap to open bottom sheet for others)
  - "Add tracker" chip at end of strip
- **Due Surveys** — compact list of surveys the user hasn't filled today / this week
  - Tap → goes directly to fill screen

---

### 2. Log Screen

**Purpose:** Browse and review all historical entries.

**Layout:**
- Segmented filter: All / Check-ins / Trackers / Surveys
- Date-grouped list (sticky date headers, newest first)
  - Check-in row: timestamp, score badge (colored by value range), note snippet
  - Tracker row: icon, name, value + unit, timestamp
  - Survey row: survey title, "X answers", timestamp
- Pull-to-refresh (for future sync; no-op in Phase 1)
- Tap any row → Entry Detail screen

**Entry Detail screen:**
- Full entry view with edit capability
- For survey responses: shows each question and answer
- Delete button (with confirmation dialog)

---

### 3. Surveys Screen

**Purpose:** Manage and fill custom surveys.

**Layout:**
- List of surveys (active first, archived below fold)
  - Survey card: title, question count, last filled date, quick "Fill now" button
  - Long-press or swipe → archive / delete
- FAB: "New Survey"

**Survey Fill screen:**
- One question per screen (paginated) or scrollable — user preference in settings
- Progress bar across top
- Question types render their own input widget:
  - **LIKERT** → 5 or 7 labeled radio buttons in a row
  - **SLIDER** → labeled numeric slider with current value display
  - **MULTIPLE_CHOICE** → checkbox or radio chips
  - **TEXT** → multi-line text field
- "Next" / "Done" button at bottom, "Back" at top
- Save as draft on back-press (not yet implemented in phase 1)

**Survey Editor screen:**
- Survey title + optional description fields
- Reorderable question list (drag handle)
- "+ Add Question" button → bottom sheet to choose question type, then inline editor
- Each question has: prompt field, type selector, type-specific config fields, required toggle
- "Save" button (floating, bottom right)

---

### 4. Insights Screen *(Phase 2 placeholder)*

**Layout (Phase 2):**
- Date range picker (7d / 30d / 90d / custom)
- Check-in trend chart (line chart with Vico)
- Tracker charts (bar / line per tracker)
- Survey response summaries (per question, over time)
- Correlation view (e.g. sleep duration vs check-in score)

**Phase 1 state:** Shows a "Coming soon" illustration and brief description of what analysis will look like.

---

### 5. Settings Screen *(accessible via top-bar icon)*

- Display preferences (dark/light/system theme)
- Survey fill style (paginated vs scrollable)
- Check-in reminder notification (time picker + toggle)
- Export data (CSV / JSON) — Phase 1 stub, Phase 2 implementation
- About / version

---

## Component Library (to build in `ui/components/`)

| Component             | Description                                                  |
|-----------------------|--------------------------------------------------------------|
| `CheckInSlider`       | 1–100 gradient slider with value label and zone hints        |
| `ScoreBadge`          | Colored circle/pill displaying a numeric score               |
| `TrackerCard`         | Compact card with inline quick-entry for each tracker type   |
| `SurveyCard`          | Survey list item with fill CTA                               |
| `QuestionWidget`      | Renders the correct input for a question type                |
| `LikertRow`           | Row of 5 or 7 labeled selectable buttons                     |
| `MultiChoiceGroup`    | Chips/checkboxes for multiple choice                         |
| `DateStickyHeader`    | Sticky section header used in Log                            |
| `EmptyStateCard`      | Illustrated empty state with call-to-action                  |
| `ConfirmDeleteDialog` | Standard destructive action confirmation                     |

---

## Bottom Sheet Patterns

- **Quick Check-In Sheet** — triggered by FAB; full-screen height on small phones, 60% on large
- **Tracker Entry Sheet** — for trackers that need more than a quick tap (duration, pages, notes)
- **Question Type Picker** — picker sheet in the survey editor

---

## Color & Theme Notes

See `docs/design-system/DESIGN_SYSTEM.md` for palette. Summary:
- Primary: soft teal/blue (calm, trustworthy)
- Score gradient: blue (low) → green (mid) → amber (high) — deliberately non-alarming
- Surface: near-white in light, near-black in dark — no harsh pure white/black
- Typography: clean sans-serif (default Material3 / Roboto)

---

## Wireframe Files

Wireframes (low-fidelity ASCII / Figma references) in `docs/wireframes/`.
