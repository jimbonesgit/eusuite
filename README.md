# eumeter

A personal data collection and analysis app for Android.

**Status:** v1.1 — bidirectional sync + SHARED ROOMS shipped (phone & desktop), with the eusync transport apps ([roadmap](docs/ROADMAP.md), [EUSYNC_SPEC](docs/EUSYNC_SPEC.md))  
**Minimum SDK:** Android 8.0 (API 26)  
**Language:** Kotlin · Jetpack Compose · Material3  
**Motto:** know thyself

---

## What it is

eumeter lets you track anything self-related, on your terms:

- **Quick check-in** — a 1–100 feeling scale, available from any screen in ≤ 3 taps
- **Custom trackers** — yes/no, duration, count, pages, or free text — for whatever you want to measure
- **Custom surveys** — build your own with Likert, numeric slider, multiple choice, or free response questions
- **Full history log** — browse, filter, and review everything you've logged
- **Analysis** *(Phase 2)* — charts, trends, and correlations across all your data

All data stays in your hands. No accounts, no server of ours, no network
permission — the app mirrors everything into a folder you choose
([the folder contract](docs/BACKUP_SPEC.md)), and any syncing is done by your
own channel (Drive, Syncthing, …). Multi-device sync is being built on exactly
that surface ([sync engine spec](docs/SYNC_ENGINE_SPEC.md)).

---

## Verify the claims

This source is public so the privacy claims are checkable, not takeable on
faith. The load-bearing facts and where to see them:

- **eumeter cannot touch the internet.** Its manifest
  ([app/src/main/AndroidManifest.xml](app/src/main/AndroidManifest.xml))
  declares no `INTERNET` permission — Android itself enforces that the app
  has no network access. Not a policy; a capability it does not have.
- **eusync only reaches storage you configure.** The only endpoints are the
  Google Drive REST calls in
  [eusync-core/…/DriveRest.kt](eusync-core/src/main/kotlin/com/eumeter/eusync/core/DriveRest.kt)
  and the WebDAV client beside it — both aimed at the folder/server you set.
  The Drive scope is `drive.file` (see `DRIVE_SCOPE` in DriveRest.kt): it can
  only see files it created, never the rest of your Drive.
- **No analytics, no trackers.** The full dependency lists live in each
  module's `build.gradle.kts` — grep them for any analytics/ads SDK and find
  none.
- **Your record is a folder of readable JSON** you can open without any of
  these apps ([the folder contract](docs/BACKUP_SPEC.md)).

---

## Docs

| Document | Description |
|---|---|
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Tech stack, layer diagram, package structure |
| [docs/DATA_MODEL.md](docs/DATA_MODEL.md) | All entities, fields, and relationships |
| [docs/UI_DESIGN.md](docs/UI_DESIGN.md) | Screen-by-screen design spec + component inventory |
| [docs/ROADMAP.md](docs/ROADMAP.md) | Shipped state + stage plan for the active goal |
| [docs/BACKUP_SPEC.md](docs/BACKUP_SPEC.md) | The backup folder contract (implemented) |
| [docs/SYNC_ENGINE_SPEC.md](docs/SYNC_ENGINE_SPEC.md) | Bidirectional sync engine design (draft) |
| [docs/SYNC_AND_INTERFACES.md](docs/SYNC_AND_INTERFACES.md) | Direction & security stance for sync/interfaces |
| [docs/design-system/DESIGN_SYSTEM.md](docs/design-system/DESIGN_SYSTEM.md) | Colors, typography, spacing, motion |
| [docs/wireframes/WIREFRAMES.md](docs/wireframes/WIREFRAMES.md) | ASCII wireframes for all key screens |

---

## Project Structure

```
measure/
├── app/                      — the Android app
│   └── src/main/kotlin/com/eumeter/app/
│       ├── ui/               — Compose screens, components, theme, navigation
│       ├── domain/           — Pure Kotlin models + use cases
│       ├── data/             — Room DB, DAOs, repository implementations
│       └── di/               — Hilt modules
├── core-sync/                — the portable sync engine (pure Kotlin):
│                               merge, identity, journals, ingest planning
├── eusync/                   — Android transport app (the ONLY module with the
│                               network permission): carries shared room folders
├── eusync-core/              — pure-JVM transport core (Drive REST, WebDAV,
│                               mirror sync, invite codec) shared by both eusyncs
├── eusync-desktop/           — Linux tray app: background room sync, same invites
├── desktop/                  — the Linux desktop app (Compose Desktop):
│                               file-first over the same backup folder
├── gradle/
│   ├── libs.versions.toml    — version catalog (single source of truth)
│   └── wrapper/
├── docs/                     — design & architecture documentation
├── scripts/                  — helper shell scripts
├── build.gradle.kts
├── settings.gradle.kts
└── .gitignore
```

**Desktop (Linux):** run with `./gradlew :desktop:run` (or
`:desktop:packageDeb` for an installer). On first launch, link the same
folder your phone backs up to — synced to this machine by your own channel
(Drive client, Syncthing, rclone). The desktop app is another sync writer
over that folder: no server, no accounts, no network access of its own.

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
