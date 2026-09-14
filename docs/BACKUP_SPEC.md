# eumeter — backup: the folder contract

> **Status:** describes the IMPLEMENTED system as of v1.0 (2026-08-24). This
> replaces the pre-implementation draft that previously lived here (that draft
> described a `notes/` folder and overwrite-on-backup semantics that were never
> what shipped). Source of truth in code:
> `app/src/main/kotlin/com/eumeter/app/domain/usecase/BackupUseCase.kt`.
> The sync engine that extends this contract is specced in
> [SYNC_ENGINE_SPEC.md](SYNC_ENGINE_SPEC.md).

---

## Overview

The user picks one folder via SAF (Settings → Storage folder; tree URI
persisted in DataStore). The app has **no network permission** — if the folder
lives under Drive/Dropbox/Syncthing, the user's own client does the syncing.
The folder is a **file-first mirror** of the record: the GENERAL machine
record in JSON plus human-readable markdown/CSV projections — while each
room's folder holds that room's OWN complete record (full physical
separation, SYNC_ENGINE_SPEC.md §10.6: room content never sits in the main
data.json; an unshared room can opt back in explicitly). It is written by the app and
watched by cloud-sync clients; every design choice below serves the two
invariants that keep those clients calm:

1. **One canonical file per name, forever** — files are renamed, never
   recreated, so their sync identity survives.
2. **No write when nothing changed** — a steady-state backup writes 0 files.

## Folder layout

```
[user-chosen folder, canonically named "eumeter"]/
  data.json                    ← the GENERAL machine record + this user's room
                                 definitions (room CONTENT lives per room below)
  .eumeter-writer              ← this install's writer UUID (second-writer detection)
  quick-notes/
    2026-05-29_081500 first-line-slug.md   ← one .md per live quick note (FREE_NOTE)
    _all-quick-notes.md                    ← meta-file, all quick notes newest-first
  cabinets/                    ← the filing cabinets (FILING_CABINET_SPEC.md)
    <cabinet>/<drawer>/…/
      <metric name>.md         ← one .md per NOTE/TODO metric, WHERE IT IS FILED:
                                 frontmatter (metric/tags/updated), current text,
                                 then one block per completed reset period. Pruned
                                 only when the manifest says eumeter wrote it —
                                 the folders also hold files an import copied in.
                                 (standing-notes/ was the pre-cabinet home; it is
                                 emptied and removed on the first backup after.)
  exports/
    <metric name>.md | .csv    ← opt-in per metric ("exportAsFile" config flag):
                                 .md day-grouped log (STRING/MULTIPLE_CHOICE),
                                 .csv (NUMERIC/INTEGER/BOOLEAN, SURVEY)
  audio/
    2026-05-29_081500.m4a      ← written at record time (SAF-direct)
    2026-05-29_081500.md       ← sidecar when the recording has text/tags
  rooms/
    <room name>/               ← each room is a SUB-APP and the SOLE machine
      data.json                ←   record of that room: kind "eumeter-room-data"
                                   v2, main-schema array names filtered to the
                                   room (room row, sessions, its metrics +
                                   entries, captures, goal history, surveys +
                                   responses, annotations, writers) — a full
                                   sync surface with its own journal/
      journal/                 ←   per-writer journals for THIS room's participants
      sessions/                ←   ONLY when the room uses sessions: one readable .md per session + outside-sessions.md
      quick-notes/  cabinets/  exports/  audio/
  *.conflict-N.*               ← divergent copies preserved by healing, never deleted
```

App-private (NOT in the folder): `filesDir/backup-manifest-<folderhash>.json`
(file signatures + pinned SAF URIs — the arbiter of "already backed up" against
flaky provider listings) and `filesDir/backup-diagnostics.log` (forensic
per-run log; surfaced in Settings as the last-run report).

## data.json

`{version: 1, exportedAt, <arrays>}` with arrays: `pulses, notes,
audioRecordings, hues, metrics, metricEntries, tags, goalExprHistory,
panelGoalExprHistory, panels, panelMetrics, surveys, surveyQuestions,
surveyResponses, answers, rooms, roomSessions, annotations, surveyVersions`.

- Rows carry their DB fields including capture timezone (`tzOffsetMin`/`tzId`),
  room/session linkage, provenance flags, and **tombstones**: soft-deleted rows
  (`deletedAt != null`) are included so deletion propagates through the merge
  instead of being resurrected. File projections are generated from live rows
  only.
- `audioFile` is the path relative to the folder (`audio/<name>`), so the JSON
  is self-contained for any reader.

### Merge-retention (data.json is never overwritten wholesale)

Every run parses **every** present copy of data.json — canonical, same-named
siblings, `data.conflict-N.json` — and merges them into the fresh export:

- Identity per array = `id` + an immutable companion field (e.g. entries:
  `id+metricId+timestamp`) — id alone is not stable across reinstalls.
- Same identity on both sides → the **live database version wins** (edits
  propagate). Different identity → **both kept**. No entry that was ever backed
  up disappears.
- `panels`/`panelMetrics` are layout mirrors only — never merged.
- Corrupt canonical → conflict-renamed and preserved; unreadable canonical →
  the run aborts before writing (never write conclusions from a partial read).
  Parsed extra copies are deleted only after the merged write succeeds.
- The `exportedAt` line is ignored when deciding whether content changed, so an
  unchanged database never re-uploads.

## What gets backed up

Everything in the Room DB, via dedicated `getAll*ForBackup()` queries that
include tombstones. **Not covered:** the settings DataStore (theme, schedule,
grace windows, favourite colours, in-flight TimeKeeper runs, pending alarm
fires, install id), Glance widget state, and the backup manifest itself.

## Triggers, concurrency, safety

- Triggers: manual (Settings → Back up now), on fresh app open, or a daily
  WorkManager job — per the `backup_schedule` setting. All three entry points
  share one process-wide mutex.
- An initialized folder whose listing lacks data.json is treated as a provider
  error and the run aborts (retried with backoff) — partial listings, not empty
  folders, are the historical source of duplicated trees.
- Nothing is created off a single listing; a second fresh listing (and the
  manifest's pinned URIs) must agree the file is absent. Duplicates that do
  appear are healed: byte-identical (or volatile-line-variant) copies merged
  and removed, divergent copies preserved under `.conflict-N` names.
- Legacy layouts migrate by SAF **rename** (`notes/` → `quick-notes/`,
  epoch-named audio → readable names) so sync identity survives.

## Restore / import

There is **no restore path yet**. The format is restore-complete (data.json +
audio/ suffice to rebuild), and generic ingestion is stage 2 of
[SYNC_ENGINE_SPEC.md](SYNC_ENGINE_SPEC.md) — restore-onto-fresh-install is that
machinery pointed at an empty database. The only inbound flows today are
definition sharing (`.eumeter-room.json` room definitions, survey codes) —
explicitly definitions only, never data.
