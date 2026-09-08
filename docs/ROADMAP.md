# eumeter — Roadmap

> Refreshed 2026-08-24 (v1.0). The previous revision of this file still
> described Phase 1 as "current" long after it shipped; it now records what
> exists and what is actually next. History of the build-out lives in git and
> the per-feature specs in docs/.

---

## Shipped (through v1.0)

- **Capture** — Pulse gesture, hues, quick notes, audio recording (SAF-direct,
  foreground service), tags, timezone-stamped entries, edit-lock grace windows.
- **Metrics & panels** — all input types (BOOLEAN, NUMERIC, INTEGER, STRING,
  MULTIPLE_CHOICE, SURVEY, NOTE, TODO, ROOM, DURATION, ALARM, SPACER),
  compound panels, goal expressions with history (goal-change honesty),
  saturation rendering, home grid with resize/reposition, widgets.
- **Standing notes** — versioned note documents per NOTE/TODO metric with
  period reset blocks; quick notes as files.
- **Rooms** — enter-able session homescreens: door panels, sessions
  (pause/resume), session-linked captures, room-scoped data contexts,
  shareable room definitions (`.eumeter-room.json`), start surveys.
- **Surveys** — builder, versioned definitions, fill flow, responses; shareable
  survey definitions.
- **Time machinery** — TimeKeeper wall-clock runs (persisted, survive process
  death), background countdown completion, alarms with entry-method logging.
- **Backup** — file-first mirror of everything into a user-chosen SAF folder
  with merge-retention, tombstones, conflict healing, idempotent writes, and
  per-room mirrors. Contract: [BACKUP_SPEC.md](BACKUP_SPEC.md).
- **Log / history, Manage, Settings, analysis views** (Vico charts).

---

## Active — bidirectional sync & shared rooms  ← current major goal

Design: [SYNC_ENGINE_SPEC.md](SYNC_ENGINE_SPEC.md) (stages summarized):

- [x] **Stage 0** — spec signed off (2026-08-24); merge core extracted to pure
      Kotlin (`domain/sync/MergeCore`) with a JVM multi-device test harness
- [x] **Stage 1** — schema groundwork (DB v32, 2026-08-24): `uid` /
      `updatedAt` / `writerId` on all synced entities, DAO-boundary write
      wrappers (uid carry + HLC-lite stamping + `sync_history` edit
      versions), install-id hardening (allowBackup clone fix), uid refs in
      the export — code-complete; verify on device before release
- [x] **Stage 2** — per-writer journals + ingestion (2026-08-24) →
      **within-account cross-device editing** (offline-first, no server,
      user's own transport) — code-complete; convergence/no-loss/idempotence
      proven by 38 JVM tests INCLUDING a two-writer round-trip over real
      files (desktop TwoWriterSyncTest). Remaining gate: one phone↔desktop
      exchange over the real folder (see SYNC_ENGINE_SPEC.md §10a)
- [x] **Stage 3 (partial)** — fork surfacing with device names, sync report
      lines, three-tier sync cadence (2026-08-24); dedicated history UI still open
- [x] **Stage 4 — SHARED ROOMS + FULL PHYSICAL SEPARATION** (2026-08-25):
      every room folder is the SOLE record of its room and a full sync
      surface (merge + per-writer journals + guarded ingest); main
      data.json = general record + own room definitions; share/join/leave,
      user identity (userUid), attribution, view-only detection; unshared
      rooms may opt into the personal record explicitly (never shared ones)
- [x] **eusync** (2026-08-25): the transport family — Android app
      (`:eusync`, Drive share-in-place + invite window/grants + WebDAV,
      QR/text invites), pure core (`:eusync-core`), desktop tray app
      (`:eusync-desktop`, background sync, tray status, Drive loopback
      OAuth). eumeter itself never gains network permission
- [x] **Desktop rooms** (2026-08-25): create/enter rooms on desktop — data
      tabs become the room's workspace; link shared room folders; room
      records written/merged with journals like any participant
- [ ] **Stage 4** — shared rooms across people (per-room folder as the shared
      unit; own spec before build)
- [x] **Stage 5 v1** — desktop app (2026-08-24, pulled forward): Compose
      Desktop Linux app in `:desktop` — file-first over the SAME folder (the
      folder IS its database; it is simply another sync writer). Ships: log
      timeline with edit/delete, quick notes, standing notes (append-only
      versions), metric capture (BOOLEAN/NUMERIC/INTEGER/STRING/CHOICE),
      pulse, rooms (read-only), folder watch/auto-refresh. Sync core shared
      verbatim via `:core-sync`. Run: `:desktop:run`; installer:
      `:desktop:packageDeb`
- [x] **Stage 5 v2a** — desktop Home grid + layout adoption (2026-08-24):
      per-device layout snapshots travel in the folder; the desktop
      auto-adopts the phone's layout on first run (familiar-by-default),
      renders the grid (pages, doors, compounds, click-to-log), and
      re-imports on demand — grids diverge freely after adoption
- [ ] **Stage 5 v2b** — desktop parity growth: audio playback from the
      folder, hues capture, charts, drag-editing the desktop grid;
      phone-side layout adopt (needs panel goal-history re-homing first)

- [x] **Filing cabinet** ([FILING_CABINET_SPEC.md](FILING_CABINET_SPEC.md),
      built 2026-09-08 — steps 1+2; DB v37): a file explorer inside the record (`cabinet/`),
      spatial or classic view, markdown viewer/editor, import-by-copy of an
      Obsidian vault (a one-time, one-way switch), and ONE kind of note:
      every standing note is filed in a cabinet; the `.md` stays a
      projection, never read back. DRAWER panels, drawer→room conversion.
      Supersedes the Obsidian write-back idea. Search is the item after.

---

## Future / Stretch

- System overlay Pulse (invokable from any app)
- Restore-onto-fresh-install UI (Stage 2 machinery pointed at an empty DB)
- WebDAV/Dropbox one-tap transport — only if demand is real; must reuse the
  merge engine (see SYNC_AND_INTERFACES.md)
- Correlation analysis expansion

---

## Out of Scope (explicitly)

- Any server of ours, accounts, or hosted web interface — the security stance
  in [SYNC_AND_INTERFACES.md](SYNC_AND_INTERFACES.md) is a hard constraint;
  sync is file-first over the user's own channel
- Social features beyond shared rooms
- Apple/iOS version
- Wearable integration
