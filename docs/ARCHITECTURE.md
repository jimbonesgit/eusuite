# eumeter — Architecture

## Overview

eumeter is a personal data collection and analysis app for Android. All data is stored **locally on device** using Room (SQLite). No backend, no accounts — privacy by design.

## Tech Stack

| Layer              | Technology                                  |
|--------------------|---------------------------------------------|
| Language           | Kotlin                                      |
| UI                 | Jetpack Compose + Material3                 |
| Navigation         | Jetpack Navigation Compose                  |
| Architecture       | MVVM + Clean Architecture (layered)         |
| DI                 | Hilt                                        |
| Local DB           | Room (SQLite)                               |
| Preferences        | Jetpack DataStore                           |
| Async              | Kotlin Coroutines + Flow                    |
| Charts             | Vico                                        |
| Min SDK            | 26 (Android 8.0)                            |

---

## Layer Diagram

```
┌─────────────────────────────────────────────────────┐
│                   UI Layer                          │
│  Compose screens + ViewModels (hilt-injected)       │
│  ui/screens/  ui/components/  ui/theme/  navigation │
├─────────────────────────────────────────────────────┤
│                  Domain Layer                       │
│  Pure Kotlin. No Android deps.                      │
│  domain/model/   domain/usecase/                    │
├─────────────────────────────────────────────────────┤
│                   Data Layer                        │
│  Room DAOs + Entities + Repositories                │
│  data/local/entity/  data/local/dao/                │
│  data/repository/                                   │
├─────────────────────────────────────────────────────┤
│                DI Module (Hilt)                     │
│  di/  — binds repositories, provides DB instance   │
└─────────────────────────────────────────────────────┘
```

---

## Data Flow

```
User action
    │
    ▼
Composable screen
    │  calls
    ▼
ViewModel (StateFlow / UiState)
    │  delegates to
    ▼
UseCase (domain logic, mapping)
    │  calls
    ▼
Repository interface (domain)
    │  implemented by
    ▼
RepositoryImpl (data layer)
    │  queries
    ▼
Room DAO → SQLite
```

---

## Package Structure

```
com.eumeter.app
├── EumeterApplication.kt      — Hilt app entry point
├── MainActivity.kt            — single activity
├── ui/
│   ├── screens/               — one file per screen
│   ├── components/            — shared Compose components
│   ├── theme/                 — Color, Type, Shape, Theme
│   └── navigation/
│       ├── Screen.kt          — sealed route definitions
│       └── EumeterNavHost.kt  — NavHost wiring
├── domain/
│   ├── model/                 — pure data classes (no Room annotations)
│   └── usecase/               — one class per use-case
├── data/
│   ├── local/
│   │   ├── EumeterDatabase.kt — @Database declaration
│   │   ├── entity/            — @Entity classes
│   │   └── dao/               — @Dao interfaces
│   └── repository/            — Repository implementations
└── di/
    └── AppModule.kt           — Hilt @Module
```

---

## Key Architectural Decisions

1. **Single activity** — Compose handles all navigation internally.  
2. **Pulse overlay lives at root** — The Pulse button and arc are rendered in `MainActivity` as a root-level composable layer, above `EumeterNavHost` and all navigation content. This ensures the Pulse is present on every screen without each screen knowing about it. Long-term goal: promote to a `TYPE_APPLICATION_OVERLAY` system window (separate future phase).  
3. **Repository pattern** — UI and domain layers never reference Room directly.  
4. **UiState sealed class per screen** — Loading / Success / Error states; no nullable ViewModel fields.  
5. **Flow everywhere** — DAOs return `Flow<>`, repositories pass it up, ViewModels collect as `StateFlow`.  
6. **No network layer in Phase 1** — All data is local. Export/sync can be added in a future phase.  
7. **Survey system deferred** — `Survey`, `Question`, `SurveyResponse`, and `Answer` entities exist in the data model as forward scaffolding. No survey UI is built in Phase 1.
