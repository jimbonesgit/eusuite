# eumeter — Backup Specification

> **Status:** DRAFT — implementation not started. Decisions marked ⚠️ require sign-off before building.

---

## Overview

eumeter uses Android's **Storage Access Framework (SAF)** throughout — not just for backup, but as the primary storage model for audio recordings. The user chooses a folder once (in Settings), and audio recordings are written there directly at record time. Backup writes a single `data.json` file into that same folder; the audio files are already there.

The chosen destination can be local device storage, Google Drive, Dropbox, OneDrive, or any other provider the user has installed. The app never touches accounts, credentials, or network access — Android handles all of that at the OS level.

---

## Two distinct but related features

### 1. Storage folder (prerequisite for audio recording)
The user selects a folder once in Settings. The app persists the SAF tree URI in DataStore. All audio recordings are written directly into an `audio/` subfolder within this location. The user can navigate to this folder at any time in their file manager or Drive/Dropbox app and see their recordings.

### 2. Backup (snapshot of structured data)
Writes individual files into `notes/` and `data.json`.

- **`notes/`** — one `.md` file per free note. Open any individual note directly, without touching the JSON or any other entry. Each file contains the note text and its tags.
- **`data.json`** — the full structured data record: pulses, all note types, metrics, entries, tags, panels. For restore, analytics, or programmatic use.

Audio files are already in the folder at record time. If an audio recording has associated text or tags, backup writes a small sidecar `.md` alongside the `.m4a` in `audio/`.

---

## What the user's storage folder contains

```
[user-chosen folder]/
  audio/
    1748476800000_1.m4a       ← written at record time, always present
    1748476800000_1.md        ← sidecar, written on backup if recording has text or tags
    1748476900000_2.m4a
    ...
  notes/
    2026-05-29_0815.md        ← one file per free note, written on backup
    2026-05-28_2240.md
    ...
  data.json                   ← written on each backup; full structured data
```

Audio files land in `audio/` permanently the moment they are recorded. `notes/`, audio sidecars, and `data.json` are written (overwritten) each time the user runs a backup.

---

## What gets backed up

| Content | Where to find it |
|---|---|
| **Free notes** | **`notes/<timestamp>.md`** — one file each, open directly |
| Audio text/tags (if present) | **`audio/<timestamp>.md`** — sidecar alongside the `.m4a` |
| Audio files (binary) | `audio/<timestamp>_<id>.m4a` — always present from record time |
| All pulse entries + their text notes | `data.json` → `pulses[]` |
| Free notes (structured, with IDs) | `data.json` → `notes[]` where `type=FREE_NOTE` |
| Word notes | `data.json` → `notes[]` where `type=WORD` |
| All metric entries + their inline notes | `data.json` → `metricEntries[]` |
| Metric definitions | `data.json` → `metrics[]` |
| Tags | `data.json` → `tags[]` |
| Panels / home layout | `data.json` → `panels[]`, `panelMetrics[]` |
| Survey scaffolding (if any responses) | `data.json` → `surveys[]`, `surveyResponses[]`, `answers[]` |
| Audio metadata (duration, tags, timestamp, filename) | `data.json` → `audioRecordings[]` |

Nothing is omitted. A complete restore is possible from `notes/` + `audio/` + `data.json`.

---

## data.json shape

```json
{
  "version": 1,
  "exportedAt": 1748476800000,
  "pulses": [
    {
      "id": 1,
      "score": 72,
      "note": "felt groggy but coffee helped",
      "timestamp": 1748476800000,
      "tags": "morning,energy"
    }
  ],
  "notes": [
    {
      "id": 1,
      "text": "Started the day slowly. Good focus after 10am.",
      "type": "FREE_NOTE",
      "tags": "morning,focus",
      "timestamp": 1748476800000
    },
    {
      "id": 2,
      "text": "restless",
      "type": "WORD",
      "tags": null,
      "timestamp": 1748476820000
    }
  ],
  "audioRecordings": [
    {
      "id": 1,
      "durationMs": 3400,
      "tags": "morning",
      "timestamp": 1748476800000,
      "audioFile": "audio/1748476800000_1.m4a"
    }
  ],
  "metrics": [ ... ],
  "metricEntries": [ ... ],
  "tags": [ ... ],
  "panels": [ ... ],
  "panelMetrics": [ ... ]
}
```

`audioFile` is the relative path within the storage folder — always `audio/<filename>`. This means anyone reading the JSON can locate the corresponding audio file without knowing the absolute location of the folder.

---

## Where users find specific things

### Free notes
**`notes/`** subfolder — one `.md` file per note, named by date and time.

```
notes/
  2026-05-29_0815.md
  2026-05-28_2240.md
```

Each file contains just the note and its tags:

```markdown
tags: morning, focus

Started the day slowly. Good focus after 10am.
```

Tags are on the first line (omitted if none), then the note text. Open any individual note directly in any text editor or note app. Browse, search, copy — no JSON, no other entries in the way.

Free notes are also in `data.json` → `notes[]` (type `FREE_NOTE`) for restore and programmatic use.

### Audio recordings
**`audio/`** subfolder — one `.m4a` per recording, always present from the moment it was made. A backup is not required to access them.

If a recording has associated text or tags, a sidecar `.md` with the same timestamp prefix is written alongside it on backup:

```
audio/
  1748476800000_1.m4a
  1748476800000_1.md     ← only present if text or tags were added
```

Sidecar format:

```markdown
tags: morning
duration: 0:34

Remember to follow up on that conversation.
```

Audio metadata (duration, tags, `audioFile` path) is also in `data.json` → `audioRecordings[]`.

### Word notes
`data.json` → `notes[]`, filter where `"type": "WORD"`. Short focused entries — brief enough to live in the JSON only.

### Pulse entries + their notes
`data.json` → `pulses[]`. The `note` field on each pulse is the inline text attached at log time.

### Metric data
`data.json` → `metricEntries[]` joined on `metricId` → `metrics[]`. Each entry has its `note` field if the user added one.

---

## How audio recording changes

Currently `AudioSheet.kt` creates a `File` in `context.getExternalFilesDir(null)` and passes the absolute path string to `MediaRecorder.setOutputFile(String)`. This needs to change before release.

### New recording flow

1. App opens a new document in `[storage-folder]/audio/` via `DocumentFile.fromTreeUri().createFile("audio/mp4", filename)`
2. `contentResolver.openFileDescriptor(documentUri, "w")` returns a `ParcelFileDescriptor`
3. `MediaRecorder.setOutputFile(pfd.fileDescriptor)` — available since API 9; min SDK here is 26, no issue
4. `pfd` is kept open for the duration of recording, closed after `mr.stop()`
5. `AudioEntity` stores the document's content URI string (e.g. `content://com.google.android.apps.docs.storage/document/…`) rather than a filesystem path — the field name `filePath` still works semantically; no DB migration required since this is pre-release

### Playback
`contentResolver.openFileDescriptor(Uri.parse(entity.filePath), "r")` → feed to `MediaPlayer.setDataSource(FileDescriptor)`. Same pattern.

### If no storage folder is configured yet
⚠️ **Decision required** — see decision #4 below.

---

## Storage folder setup (Settings)

A new Settings entry: **Storage folder**. Shows the currently configured folder name (or "Not set"). Tapping it launches `ActivityResultContracts.OpenDocumentTree()`. The returned tree URI is persisted in `SettingsDataStore` as a `stringPreferencesKey("storage_folder_uri")`.

`contentResolver.takePersistableUriPermission(uri, READ | WRITE)` must be called immediately after the user picks the folder — this is what survives app restarts.

---

## Backup trigger (Settings)

A second Settings entry: **Back up now**. Tapping it:

1. Writes `data.json` into the configured storage folder (no folder picker — the folder was already chosen)
2. Shows progress, then success/failure confirmation

If no storage folder is configured, this entry either prompts the user to set one first, or is greyed out until one is set.

---

## Restore

⚠️ **Decision required: restore in this phase or later?**

Restore is a third Settings entry: **Restore from backup**. The user picks a `data.json` file (`ActivityResultContracts.OpenDocument`). The app reads and upserts all DB records. Audio files are already in the `audio/` subfolder alongside `data.json` — no file movement needed on the same device. On a new device, the user would need to grant access to the same folder.

Options:
- **Merge** (upsert by original `id` + `timestamp`) — safe, layering
- **Replace** (clear tables first) — deterministic, destructive

Restore is not required to launch backup. The format is restore-compatible regardless.

---

## Implementation — code locations

### `SettingsDataStore.kt` (existing)
Add one key:
```kotlin
private val storageFolderUriKey = stringPreferencesKey("storage_folder_uri")
val storageFolderUri: Flow<String?> = ...
suspend fun setStorageFolderUri(uri: String) = ...
```

### `AudioSheet.kt` (existing — pre-release change)
Replace `getExternalFilesDir` + `setOutputFile(String)` with `DocumentFile` + `setOutputFile(FileDescriptor)`. Requires the storage folder URI to be passed in (from ViewModel → Composable).

### `domain/usecase/BackupUseCase.kt` (new)
Injected with all DAOs + `SettingsDataStore`. Responsibilities:
- Query every table
- Write one `.md` file per `FREE_NOTE` entry into `notes/`
- Write one sidecar `.md` per audio recording that has text or tags into `audio/`
- Serialise everything to `data.json`
- Write `data.json` into the SAF tree (no audio `.m4a` copying)

### `ui/screens/settings/BackupViewModel.kt` (new)
- `StateFlow<BackupState>` — `Idle | InProgress | Success | Error(message)`
- Calls `BackupUseCase` in a coroutine
- Also handles storage folder URI persistence

### Settings screen (existing)
Two new entries: **Storage folder** (with `OpenDocumentTree` launcher) and **Back up now**.

### `AppModule.kt`
No changes required.

---

## Dependencies

One new dependency:

```toml
# libs.versions.toml
[versions]
documentfile = "1.0.1"

[libraries]
documentfile = { group = "androidx.documentfile", name = "documentfile", version.ref = "documentfile" }
```

`org.json` (bundled with Android) handles JSON serialisation — no additional dep needed.

---

## Open decisions

| # | Decision | Options | Notes |
|---|---|---|---|
| 1 | **Restore in this phase?** | Yes / No — backup only | Format is restore-compatible either way |
| 2 | **JSON serialisation library** | `org.json` (zero dep) / `kotlinx.serialization` (cleaner) | `org.json` is sufficient; `kotlinx.serialization` is worthwhile if used elsewhere too |
| 3 | **Audio file naming** | `<timestamp>_<id>.m4a` (proposed) / `<id>.m4a` | Timestamp prefix makes files human-readable without consulting `data.json` |
| 4 | **No storage folder configured — audio behaviour** | Block audio recording until folder is set (prompt in Settings) / Fall back to `getExternalFilesDir` silently / Prompt inline at first record attempt | Blocking until set is cleanest; fallback creates the exact hidden-path problem we're solving |
| 5 | **data.json placement** | Root of storage folder (overwrites on each backup) / Dated file (`data-2026-05-29.json`) / Dated subfolder (`eumeter-backup-2026-05-29/data.json`) | Root + overwrite is simplest; dated files keep history at cost of accumulation |
| 6 | **Backup on a schedule** | Manual only / periodic auto-backup in Settings | Manual only for Phase 1 |
