# eumeter

A personal data collection and analysis app for Android.

**Status:** Phase 0 — workspace setup & design  
**Minimum SDK:** Android 8.0 (API 26)  
**Language:** Kotlin · Jetpack Compose · Material3

---

## What it is

eumeter lets you track anything self-related, on your terms:

- **Quick check-in** — a 1–100 feeling scale, available from any screen in ≤ 3 taps
- **Custom trackers** — yes/no, duration, count, pages, or free text — for whatever you want to measure
- **Custom surveys** — build your own with Likert, numeric slider, multiple choice, or free response questions
- **Full history log** — browse, filter, and review everything you've logged
- **Analysis** *(Phase 2)* — charts, trends, and correlations across all your data

All data stays on your device. No accounts, no cloud, no sync.

---

## Docs

| Document | Description |
|---|---|
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Tech stack, layer diagram, package structure |
| [docs/DATA_MODEL.md](docs/DATA_MODEL.md) | All entities, fields, and relationships |
| [docs/UI_DESIGN.md](docs/UI_DESIGN.md) | Screen-by-screen design spec + component inventory |
| [docs/ROADMAP.md](docs/ROADMAP.md) | Phase-by-phase feature plan |
| [docs/design-system/DESIGN_SYSTEM.md](docs/design-system/DESIGN_SYSTEM.md) | Colors, typography, spacing, motion |
| [docs/wireframes/WIREFRAMES.md](docs/wireframes/WIREFRAMES.md) | ASCII wireframes for all key screens |

---

## Project Structure

```
measure/
├── app/
│   ├── src/main/
│   │   ├── kotlin/com/eumeter/app/
│   │   │   ├── ui/           — Compose screens, components, theme, navigation
│   │   │   ├── domain/       — Pure Kotlin models + use cases
│   │   │   ├── data/         — Room DB, DAOs, repository implementations
│   │   │   └── di/           — Hilt modules
│   │   ├── res/
│   │   └── AndroidManifest.xml
│   └── build.gradle.kts
├── gradle/
│   ├── libs.versions.toml    — version catalog (single source of truth)
│   └── wrapper/
├── docs/                     — design & architecture documentation
├── scripts/                  — helper shell scripts
├── build.gradle.kts
├── settings.gradle.kts
└── .gitignore
```

---

## Development Setup

**Requirements:**
- Android Studio Ladybug (2024.2.1) or newer
- JDK 17
- Android SDK with API 35 platform

**Open the project:**
1. Clone this repo
2. Open the `measure/` folder in Android Studio
3. Let Gradle sync complete
4. Run on an emulator or device (API 26+)

**Build from terminal:**
```bash
./gradlew assembleDebug          # debug APK
./gradlew test                   # unit tests
./gradlew connectedAndroidTest   # instrumented tests (device required)
```

---

## Tech Stack

| Concern | Library |
|---|---|
| UI | Jetpack Compose + Material3 |
| Navigation | Navigation Compose |
| DI | Hilt |
| Database | Room |
| Preferences | DataStore |
| Async | Kotlin Coroutines + Flow |
| Charts | Vico |

---

## Contributing / Development Notes

- Follow the MVVM + Clean Architecture pattern (see [ARCHITECTURE.md](docs/ARCHITECTURE.md))
- Never commit keystore files or `local.properties`
- Keep `libs.versions.toml` as the single version source — no hardcoded versions in `build.gradle.kts` files
