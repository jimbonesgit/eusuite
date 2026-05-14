# eumeter — Roadmap

## Phase 0 — Workspace & Design  ✅ complete
- [x] Git init, .gitignore, folder structure
- [x] Gradle build system (AGP 8.5, Compose, Hilt, Room, Vico)
- [x] Architecture doc
- [x] Data model doc
- [x] UI design doc
- [x] Design system doc (direction confirmed; exact palette TBD)
- [x] Low-fidelity wireframes (ASCII — home + Pulse gesture confirmed)
- [ ] Material3 theme tokens (Color.kt, Type.kt, Shape.kt) — placeholder warm-dark values; swap when palette confirmed

---

## Phase 1 — Data Collection  ← current

### 1a — Core Infrastructure
- [ ] Room database setup (`EumeterDatabase`, `AppModule`)
- [ ] All Room entities: `Pulse`, `Metric`, `MetricEntry`, `Panel`, `PanelMetric`
- [ ] Survey scaffolding entities only (no UI): `Survey`, `Question`, `SurveyResponse`, `Answer`
- [ ] DAOs for all entities above
- [ ] Repository interfaces (domain) + implementations (data)
- [ ] Hilt wiring
- [ ] Unit tests for DAOs and repositories

### 1b — Navigation Shell
- [ ] `MainActivity` root scaffold: Pulse overlay layer above `EumeterNavHost`
- [ ] `EumeterNavHost` wiring (no bottom nav — corner icon → secondary screens)
- [ ] Screen placeholder composables: Home, Log/History, Manage, Settings
- [ ] Edge-to-edge + Material3 theme applied globally

### 1c — Pulse Gesture
- [ ] `PulseButton` composable — always-visible, glowing, bottom centre
- [ ] Arc overlay — expands full-screen on press, drag-to-value (1–100), arc color shift, large value number
- [ ] Post-pulse chip — appears near button, persists for grace window, opens note/tag fields on tap
- [ ] `PulseViewModel` + `LogPulseUseCase`
- [ ] Grace window enforcement: entries are lazily locked on next app open if window has elapsed

### 1d — Home Screen & Panel Grid
- [ ] 4-column custom `Layout` composable (supports colSpan + rowSpan, vertically scrolling)
- [ ] Corner drag resize — panels push neighbours on resize
- [ ] Long-press edit mode — reposition, resize, remove (spatial; no metric config here)
- [ ] Empty home state — welcome/prompt to create first panel
- [ ] `HomeViewModel` observing all panels + their latest Metric state

### 1e — Metrics & Panels (creation flow)
- [ ] Create Metric + Panel in a single flow (both records saved separately)
- [ ] Support all implemented types: BOOLEAN, NUMERIC, INTEGER, STRING, MULTIPLE_CHOICE
- [ ] Per-Metric config: name, type, unit, icon, accent color, tap increment, goal/goalDirection/goalCheckMode, periodMode, editLockMode
- [ ] Per-Panel config: grid size, show/hide value, value mode (latest/total), boolean colors, satisfactionMode (compound)

### 1f — Panel Input Controls
- [ ] **BOOLEAN** — tap toggle; split-tap mode (left=false, right=true); state modes (timestamped, daily-reset, persist-until-changed)
- [ ] **NUMERIC / INTEGER** — tap = configurable increment; hold → slider overlay (expands above grid, no reflow); slider edge = numeric keypad; release = logs
- [ ] **STRING** — tap → text input overlay
- [ ] **MULTIPLE_CHOICE** — hold-and-slide; options displayed as vertical list rising from panel; release = logs; manual entry always available
- [ ] Compound panel — horizontal swipe between Metrics within a panel; explicit `nestedScrollConnection` for gesture conflict with vertical grid scroll
- [ ] Value visibility: hidden panels illuminate-then-fade on log to confirm
- [ ] Goal indicator: panel fill/color animates toward goal; `goalCheckMode: latest|total` respected

### 1g — Manage Screen
- [ ] List of all Metrics (name, type, last logged, archived status)
- [ ] Tap a Metric to edit its config (name, type settings, goal, period, edit-lock mode)
- [ ] Archive / unarchive
- [ ] Add new Metric + Panel from here as alternative to home flow

### 1h — Log / History Screen
- [ ] Date-grouped list of all Pulses and MetricEntries
- [ ] Filter by type (Pulse / Metric / specific Metric)
- [ ] Entry detail view
- [ ] Edit within grace window; locked edit requires explicit warning confirmation
- [ ] Delete with confirmation

### 1i — Settings Screen
- [ ] Pulse grace window duration
- [ ] Default Metric edit-lock mode
- [ ] Theme (dark / light / system — dark default)
- [ ] Notification / reminder model (design TBD)

---

## Phase 2 — Analysis & Insights

### 2a — Pulse Trends
- [ ] Line chart of Pulse score over time (Vico)
- [ ] 7d / 30d / 90d / custom date range picker
- [ ] Daily average + rolling average overlay

### 2b — Metric Analysis
- [ ] Per-Metric charts: bar (BOOLEAN/INTEGER counts), line (NUMERIC over time)
- [ ] Running totals and rolling averages
- [ ] Streak display (no gamification pressure)

### 2c — Correlation View
- [ ] Select any two Metrics (or Metric + Pulse) → scatter plot + Pearson r
- [ ] e.g. "sleep duration vs Pulse score"

### 2d — Export
- [ ] Export all data as CSV (one file per entity type)
- [ ] Export as JSON (full structured snapshot)
- [ ] Share sheet integration

### 2e — Survey System *(separate dedicated phase within Phase 2)*
- [ ] Survey builder — create/edit/reorder questions (LIKERT, SLIDER, MULTIPLE_CHOICE, TEXT)
- [ ] Survey fill flow — paginated question progression, partial completion handling, required field validation
- [ ] `SurveyResponse` + `Answer` storage (entities already scaffolded in 1a)
- [ ] SURVEY-type Metric fully wired to fill flow
- [ ] Per-question aggregate charts (Likert distribution, slider histogram, free-response list)

---

## Phase 3 — Polish & Release

- [ ] App icon + splash screen
- [ ] Accessibility audit (TalkBack, font scaling up to 1.5×, contrast)
- [ ] Performance profiling (Compose recomposition, DB query latency)
- [ ] ProGuard rules finalized
- [ ] Play Store listing assets
- [ ] Signed release build

---

## Future / Stretch
- Android system overlay (`TYPE_APPLICATION_OVERLAY`) — Pulse invokable from any app, chat-heads model
- Home screen widgets (4-column grid alignment already anticipates this)
- Tags on Pulses and MetricEntries (data model Phase 2+ note already exists)
- Backend sync / multi-device (privacy-preserving; not in current scope)

---

## Out of Scope (explicitly deferred)
- Cloud sync / account system
- Social / sharing features
- Apple/iOS version
- Wearable integration
