# eumeter — Roadmap

## Phase 0 — Workspace & Design  ← current
- [x] Git init, .gitignore, folder structure
- [x] Gradle build system (AGP 8.5, Compose, Hilt, Room, Vico)
- [x] Architecture doc
- [x] Data model doc
- [x] UI design doc + component inventory
- [x] Design system doc
- [ ] Low-fidelity wireframes (Figma or ASCII)
- [ ] Material3 theme tokens (Color.kt, Type.kt, Shape.kt)

---

## Phase 1 — Data Collection

### 1a — Core Infrastructure
- [ ] Room database setup (`EumeterDatabase`, `AppModule`)
- [ ] All Room entities + DAOs (CheckIn, Survey, Question, SurveyResponse, Answer, Tracker, TrackerEntry)
- [ ] Repository interfaces (domain) + implementations (data)
- [ ] Hilt wiring
- [ ] Unit tests for DAOs and repositories

### 1b — Navigation Shell
- [ ] `EumeterNavHost` with bottom nav bar
- [ ] Screen placeholder composables (Home, Log, Surveys, Insights, Settings)
- [ ] Edge-to-edge + theme applied globally

### 1c — Quick Check-In
- [ ] `CheckInSlider` component
- [ ] `CheckInViewModel` + `LogCheckInUseCase`
- [ ] Home screen — check-in card
- [ ] FAB triggering bottom sheet check-in

### 1d — Trackers
- [ ] Tracker list on Home (horizontal scroll)
- [ ] Quick-entry controls for each tracker type
- [ ] `TrackerEntrySheet` bottom sheet
- [ ] `TrackerViewModel`
- [ ] Add / edit / archive tracker flow

### 1e — Surveys
- [ ] Survey list screen
- [ ] Survey editor (create / edit / reorder questions)
- [ ] All four question type widgets
- [ ] Survey fill screen (paginated + scrollable modes)
- [ ] Survey response storage
- [ ] Validation (required fields)

### 1f — Log
- [ ] Full history list (date-grouped)
- [ ] Filter by type
- [ ] Entry detail + edit
- [ ] Delete with confirmation

### 1g — Settings
- [ ] Theme toggle (light / dark / system)
- [ ] Survey fill style preference
- [ ] Check-in reminder notification (exact alarm, POST_NOTIFICATIONS permission)

---

## Phase 2 — Analysis & Insights

### 2a — Check-In Trends
- [ ] Line chart of score over time (Vico)
- [ ] 7d / 30d / 90d / custom date range picker
- [ ] Daily average + rolling average overlay

### 2b — Tracker Analysis
- [ ] Per-tracker charts (bar for YES_NO/COUNT, line for numeric)
- [ ] Completion streaks (display only, no gamification pressure)

### 2c — Survey Analysis
- [ ] Per-question aggregate charts (Likert distribution, slider histogram)
- [ ] Free-response list view over time

### 2d — Correlation View
- [ ] Select two metrics → scatter plot + Pearson r
- [ ] e.g. "sleep duration vs check-in score"

### 2e — Export
- [ ] Export all data as CSV (one file per entity type)
- [ ] Export as JSON (full structured snapshot)
- [ ] Share sheet integration

---

## Phase 3 — Polish & Release

- [ ] Onboarding flow (first-launch walkthrough)
- [ ] App icon + splash screen
- [ ] Accessibility audit (TalkBack, font scaling, contrast)
- [ ] Performance profiling (Compose recomposition, DB query latency)
- [ ] ProGuard rules finalized
- [ ] Play Store listing assets
- [ ] Signed release build

---

## Out of Scope (explicitly deferred)
- Cloud sync / account system
- Social / sharing features
- Apple/iOS version
- Wearable integration
