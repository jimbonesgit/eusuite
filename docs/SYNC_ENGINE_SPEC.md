# eumeter — sync engine specification

> **Status:** APPROVED 2026-08-24 — Jim signed off on all §12 defaults, with
> one adjustment: history is not deferred wholesale; a minimal concrete form
> ships with the schema work (see §4a) so the thought cannot be lost.
> Remaining ⚠️ marks are historical context for why a default was chosen.
>
> Companion docs: [SYNC_AND_INTERFACES.md](SYNC_AND_INTERFACES.md) (direction &
> security stance — its constraints are hard), [BACKUP_SPEC.md](BACKUP_SPEC.md)
> (the current on-disk folder contract this engine extends).

---

## 1. Goal and non-negotiables

**Goal.** Multiple devices (and later, multiple people in shared rooms) edit the
same eumeter record: offline-first, no avoidable loss, conflicts resolved by
per-type policy rather than file-level newest-wins.

**Non-negotiables** (carried from SYNC_AND_INTERFACES.md and the backup work):

1. **No server of ours, no accounts, no network permission.** Transport is the
   user's own channel (Drive/Syncthing/rsync) moving files in the backup folder.
2. **The merge engine is the protocol.** Every writer — second phone, desktop
   app, Obsidian write-back — goes through the same entry-merge. Never
   file-level "newest wins".
3. **No avoidable loss.** Nothing that was ever recorded is silently discarded.
   When two versions genuinely compete, the loser is retained somewhere
   recoverable, not deleted.
4. **Sync-idempotent.** A run with no changes writes zero files. (The existing
   backup already honours this; sync must too.)
5. **The folder stays human-readable.** data.json, markdown projections, and
   per-room folders remain exactly as valuable to outside tools as today.

## 2. Where we start (implemented today)

- One-way export with a real merge: `BackupUseCase` regenerates the record and
  merges it against every copy of `data.json` found in the folder
  (`mergeRetainedEntries` + `MERGE_IDENTITY`): per-array identity keys
  (id + immutable companion), fresh-DB-wins on identity match, retain-forever
  otherwise, `.conflict-N` preservation, duplicate healing, manifest-arbitrated
  idempotent writes.
- Soft-delete tombstones (`deletedAt`) on all data entities; tombstones travel
  through the merge so deletion propagates instead of resurrecting.
- Per-install writer UUID (`install_id`) + `.eumeter-writer` marker: second
  writers are already *detected* (today: warned about; tomorrow: supported).
- Per-room mirror: `rooms/<name>/data.json` (`kind: "eumeter-room-data"`) — a
  complete, self-contained record of one room in the main schema.
- Definition sharing (RoomCodec/SurveyCodec) with the settled privacy scope:
  personal tags and data never travel with a shared definition.

**What is missing** (the whole reason for this spec):

- **G1 — No read path.** Nothing ingests the folder back into the DB. Two
  devices produce a correct union *in the file* while their databases diverge.
- **G2 — No stable identity.** Every PK is a device-local autoincrement.
  Identity keys were built to survive *reinstalls*, not concurrent creators.
- **G3 — No edit versioning.** Only `annotations` has `updatedAt`.
  "Fresh DB wins" is only correct with a single writer.

## 3. Identity — `uid` (G2)

Every **synced row** gains a `uid: String` — UUIDv4, lowercase, generated at
insert, immutable, never reused. Exported in data.json alongside the legacy
`id`. The merge and ingestion treat `uid` as *the* identity; the legacy
`MERGE_IDENTITY` compound keys remain only as a fallback for rows written by
pre-uid versions of the app.

Synced entities (get `uid`): pulses, notes, hues, audio_recordings, metrics,
metric_entries, surveys, questions, survey_responses, answers, survey_versions,
rooms, room_sessions, annotations, metric_goal_expr_history,
panel_goal_expr_history.

**uid format:** 32 lowercase hex chars, 128 random bits, no dashes — trivially
generated both in Kotlin (`SyncStamp.newUid()`) and in migration SQL
(`lower(hex(randomblob(16)))`). Opaque; no ordering semantics.

Not synced (no `uid`): `panels`, `panel_metrics` (layout is device-local — see
§7 for the door-panel exception), `tag_list` (tags merge by name — the name IS
the identity; per-row tags stay free-text CSV as today).

**Backfill.** The migration assigns random uids to all existing rows. Two
devices that already share a folder will thus hold different uids for rows that
are "the same" through the legacy identity keys. Ingestion resolves this:
when a foreign row's uid is unknown but its legacy identity key matches a local
row that has no foreign-known uid, they are the same row — adopt the
lexically-smaller uid on both sides (deterministic, both devices converge
without coordination). This is a one-time seam; new rows are born with one uid.

**References.** Foreign keys travel as uid references in the export
(`metricUid`, `roomUid`, `sessionUid`, …) alongside legacy ids. On ingest, uid
refs are remapped to local autoincrement ids. The **full reference inventory**
that ingestion must remap — including the ones with no SQL FK:

| Reference | Where |
|---|---|
| `metricId` | metric_entries, panels(panel_metrics), survey_responses.metricId, metric_goal_expr_history, rooms' start-survey metric |
| `surveyId` | metrics.surveyId, questions, survey_responses, survey_versions |
| `roomId` | room_sessions, panels.roomId, captures (pulses/notes/hues/audio) |
| `sessionId` | captures + metric_entries |
| `responseId`, `questionId` | answers |
| `panelId` | panel_goal_expr_history, panel_metrics |
| `parentPanelId` | panels (compound nesting) |
| `(entryKind, entryId)` | annotations — polymorphic, remap by kind |
| **JSON-embedded** | `metrics.config` / `rooms.config` (`startSurveyId`), `panels.displayConfig` (`roomDoorFor`, `superRoom`), `room_sessions.paramsJson` (`startSurveyResponseId`) |

JSON-embedded and plain-id references get uid twins **at export time**: the
exporter resolves each reference against the live DB and emits explicit sibling
fields on the exported row (`metricUid`, `roomUid`, `sessionUid`,
`startSurveyUid`, …). This keeps stored config strings untouched — no rewrite
risk, no per-save-site work — and ingestion still never has to guess.

## 4. Versioning — `updatedAt` + `writerId` (G3)

Mutable synced entities gain `updatedAt: Long` and `writerId: String` (the
install UUID), stamped on **every** insert and update. Stamping lives in the
write path (repositories/DAO default methods — see §9 build notes), never in UI
code.

**Clock rule (HLC-lite).** `updatedAt` is wall-clock ms, but monotonic per
device: if the wall clock reads ≤ the largest `updatedAt` this device has ever
seen (own writes *or* ingested), stamp `maxSeen + 1` instead. Cheap, no schema
difference, immune to clock regressions. ⚠️ *Alternative: raw wall clock
(simpler, breaks under clock skew). Default is HLC-lite unless overruled.*

**Conflict rule (row-level LWW with retention).** For the same uid on two
sides: higher `updatedAt` wins the row; ties break by `writerId` (lexical).
`deletedAt` is an ordinary versioned edit — a tombstone with a later
`updatedAt` beats an edit, and an un-delete (restore) with a later `updatedAt`
beats the tombstone. The losing version is **not destroyed**: it remains in the
folder's history (§5) and can be surfaced later by a history/conflict UI.

### 4a. History — minimal now, richer later (Jim, sign-off adjustment)

A `sync_history` table ships with the stage-1 schema: one row per superseded
version — `{uid, entityKind, snapshotJson, reason, recordedAt, writerId}`.
Three writers feed it over time:

1. **Stage 1 (now):** the funneled edit paths record the pre-edit row before a
   stamped update where cheaply possible — local edit history exists from day
   one.
2. **Stage 2:** every LWW-losing version at ingestion is recorded
   (`reason = "lww-loss"`) — nothing a conflict discards is ever more than one
   table away.
3. Journal archives (§5) remain the deep history; `sync_history` is the
   near-at-hand layer a future history UI reads first.

Surfacing now is deliberately minimal — a count in the sync/backup report — so
the mechanism exists and accumulates; the dedicated UI is stage 3.

### 4b. Standing-note forks — DETECTED and SURFACED (built 2026-08-24)

Append-only version rows guarantee no loss, but not awareness: two offline
edits leave the losing branch buried in history with the current text silently
missing it. Fixed with ANCESTRY (DB v33): every version row records
`basedOnUids` — the uid(s) of the version(s) it descends from — making history
a DAG (`VersionGraph` in :core-sync). Two children of one parent = a fork; the
branch tip the current text does not descend from is shown in BOTH editors as
a banner ("Parallel edit from <device> — merge what you want to keep, then
save") with the buried text. A save made while a fork is visible lists both
tips as parents — a merge node — which resolves the fork structurally on every
device, no flags or extra state. Legacy parentless rows are chain roots and
never false-alarm. Per-type review: captures/counters append (concurrent
creates are distinct observations — correct by construction); definition edits
are row-LWW with the loser in sync_history and survey_versions/goalExprHistory
as audits; sessions are single-device timing; layout is device-local — standing
notes were the one type needing ancestry, and TODO metrics share it (same
editor path).

**Device names**: a `writers` array in data.json (uid = writerId, LWW on
rename, stamped only when the name changes so it never churns) — each device
publishes its own row (phone default: Build.MODEL; desktop default: hostname;
both editable in Settings). Attribution everywhere uses these names, never ids.

**Per-type policy** (the "merge options"):

| Type | Policy |
|---|---|
| Observations (pulses, entries, hues, captures) | Append-only creation — concurrent creates never conflict (distinct uids). Edits to note/tags/value: row LWW. |
| Standing notes (NOTE/TODO metrics) | Already version-rows — concurrent edits *both append*; no LWW ever discards text. Same rule as Obsidian write-back. |
| Metric / room / survey definitions | Row LWW on the definition row; structural children (questions) by uid. |
| Tombstones | Versioned edits (above). |
| Panels / layout | Not synced (§7). |

## 5. Transport format — per-writer journals ⚠️

**This is the key open decision.** Two candidate shapes:

**(A) Status quo extended:** every device merge-rewrites the single
`data.json`. Works — the merge already parses all copies and conflict-heals —
but two live writers rewriting one growing file guarantees recurring
provider-level conflict copies, growing rewrite churn, and a permanent race
window.

**(B) Per-writer journals + derived snapshot (RECOMMENDED):**

```
[folder]/
  data.json                    ← unchanged: complete merged snapshot (any device may rewrite)
  journal/
    <writerId>.jsonl           ← append-only; ONLY its own writer ever writes it
  ...everything else as today
```

- Each device appends change records to **its own** journal only:
  `{seq, uid, entity, op: upsert|tombstone, row: {...}, updatedAt, writerId}`.
  `seq` is a per-writer monotonic counter (persisted locally). No two writers
  ever write the same file → same-file races are structurally impossible.
- `data.json` remains the complete human/tool-readable snapshot and the restore
  surface. It records per-writer watermarks (`journalWatermarks:
  {writerId: seq}`) stating which journal entries its content already includes.
- Ingestion = read snapshot + all journals, apply what's new (§6).
- **Compaction:** a writer may truncate its own journal up to the canonical
  snapshot's watermark for its id — those effects are provably in the snapshot,
  which travels in the same folder. Nothing is ever dropped that isn't
  somewhere else in the same folder. Journal history *before* truncation is
  what preserves LWW-losing versions (§4); truncation folds them into history
  files only if we later decide to keep them (⚠️ minor open decision: retain a
  `journal/archive/` of compacted segments, or let compaction discard
  superseded versions — default: retain, disk is cheap and loss is the enemy).

Default is **(B)**. It reuses the snapshot machinery unchanged and adds only
appends; (A) requires nothing new but carries the race forever.

## 6. Ingestion (G1)

A sync run becomes **ingest → apply → export**, replacing today's export-only
run (same triggers: manual / on-open / daily; same process-wide mutex):

1. **Read** the snapshot (all copies, as the merge already does) and all
   journals. Build the foreign state: rows by uid with their `updatedAt`.
2. **Diff** against the local DB: unknown uid → insert (after legacy
   identity-key adoption, §3); known uid with newer `updatedAt` → update;
   tombstone likewise. Per-type policy from §4 applied here.
3. **Apply** inside a single Room transaction, in dependency order:
   metrics/surveys → questions → rooms → room_sessions → survey_responses →
   answers → entries/captures → goal history → annotations. All refs remapped
   uid→local-id; JSON-embedded refs rewritten from their uid twins.
4. **Repair invariants** — the existing startup `Repair*UseCase`s (archive ⇔
   no-home-panel, door panels) run after apply; plus door-panel derivation (§7).
5. **Export** exactly as today (the merge now keyed by uid first). The snapshot
   the run writes includes everything just ingested, and advances watermarks.

Applied-state bookkeeping: the device records per-writer applied watermarks
locally (DataStore), so step 2 is incremental, and re-reading old journal
entries is a no-op by construction (idempotent apply: same uid + same
`updatedAt` → skip).

Failure stance mirrors the backup's: unreadable inputs → skip that source this
run, never write conclusions derived from a partial read; corrupt journal lines
→ preserve the file under a conflict name, ingest the parseable prefix.

## 7. Layout, panels, and door panels

Panels stay device-local: grid layout is a per-screen concern and merging it
would fight the user's hands. Two derived rules replace panel sync:

- **New metric arrives** with no panel here → it appears in Manage (and the
  room's interior if room-owned), not on the home grid. The existing archive ⇔
  no-home-panel invariant governs; an unarchived foreign metric with no panel
  gets the standard "bring back" affordance rather than silent placement.
  ⚠️ *Alternative: auto-place new foreign panels at grid bottom. Default:
  no silent placement on the home grid; room interiors DO auto-place (a room is
  a shared canvas — see below).*
- **New room arrives** → create its door panel locally (doors must exist;
  they are never auto-hidden). Interior panels of a synced room are recreated
  from the room's own record on first entry (simple flow layout), then owned
  locally.

### 7a. Layout snapshots + adoption (built 2026-08-24)

Layout stays device-local, but a NEW device should START from a familiar
grid (Jim: "almost all users would prefer the default the first time they
set up a new device would be from familiar layout"). Mechanism: a `layouts`
array in data.json — one row per writer (uid = writerId, LWW, journaled,
stamped only when the layout content changed), holding that device's panels +
panelMetrics with uid twins (`metricUid`, `roomUid`, `doorRoomUid`) so the
snapshot is portable; internal panel ids only link rows within one snapshot.
**Adoption is a one-time copy, never a live link**: the desktop's Home grid
auto-adopts the most recent other device's layout on first run, renders it
(pages, doors, compounds, click-to-log), and offers "Layout ▾ → Import from
<device>" for explicit re-imports; from the moment of adoption the grids
diverge freely. Phone-side adopt (for a fresh phone) is a small follow-up:
the same copy semantics, but replacing local panels must first re-home
panel_goal_expr_history rows (FK CASCADE would destroy them) — deferred until
that preservation step is designed.

## 8. Writer identity hardening

`install_id` currently lives in the settings DataStore, and
`android:allowBackup="true"` lets Android clone it to a new device — two
devices, one writer id, silent corruption of second-writer detection and
(worse) per-writer journals.

Fix, in stage 1: move `install_id` to a file in `noBackupFilesDir` (migrating
the existing value once, so current installs keep their identity), and add
`dataExtractionRules` excluding it as belt-and-braces. A restored clone then
mints a fresh id on first run and is simply a new writer — safe by
construction.

## 9. Build notes (stamping, funneling)

Writes are funneled per-aggregate, not big-bang: the five existing repositories
(pulse, metric, panel, survey, tag) and `LogMetricEntryUseCase` get stamping
added; the DAO-direct aggregates (notes, hues, audio, annotations,
rooms/sessions) each get a thin repository added *when their entity gains
sync columns* — stamping must be impossible to bypass for synced entities.
UI code never stamps.

The merge/ingest core is **pure Kotlin** (org.json + stdlib only, no Android
imports) in `domain/sync/`, unit-tested on the JVM with simulated multi-device
histories. Properties that must hold in tests before any of this ships:
**convergence** (all devices reach identical state after quiescent sync),
**no-loss** (every version ever written is in DB, snapshot, or journal
history), **idempotence** (re-running any sync is a no-op), and the legacy
seams (uid adoption, pre-uid rows). The same core is what the desktop app
(Compose Multiplatform) later embeds.

## 10. Shared rooms (stage 4 — APPROVED 2026-08-24, building)

A shared room = a room whose folder is reachable by more than one *person*.
Rooms are THE mechanism for cross-person sharing (Jim): the room folder is
the shared repository, the merge engine is the protocol, and everything from
stages 1–3 (uid identity, HLC stamps, per-writer journals, LWW + retention,
fork surfacing, writer names) applies to the smaller surface unchanged.

**Jim's rulings (2026-08-24):**

- **Leave = delete the room from your own homescreen.** Data recorded while a
  member stays on your devices, tied to the room you left (§10.6, "A deleted
  room keeps what it holds"), never in your general record; no new data flows
  after leaving; the room row is tombstoned LOCALLY. The tombstone must never reach the shared folder —
  leaving severs the link first, so one person's leave can never kill the room
  for everyone. There is no "delete for everyone": the room dies when everyone
  has left and the folder's owner removes the folder in their own storage.
- **Tags travel on shared rows.** Row tags are annotations of shared data;
  participants do as they want. (Definition-sharing's "personal tags never
  travel" rule is unchanged — it covers *definitions*, not room-scoped rows.)
- **Read-only participants are supported.** Someone with view-only folder
  access ingests everything but their writes into the folder fail; the app
  detects this, keeps their changes local, and says so plainly
  ("view-only — your changes stay on this device"), never pretends.
- **User identity, distinct from device.** Every edit already carries a
  `writerId` (the edit id). A new person-level `userUid` (+ `userName`) maps
  writers to people: the writers registry rows gain `userUid`/`userName`, so
  any row's recorder resolves writerId → user. One person's devices converge
  to one userUid through their MAIN folder (min-uid adoption, same trick as
  row uids); a room folder never changes your own userUid (other people live
  there). Attribution shows the person, with the device as detail
  ("Jim · phone").

### 10.1 The room record becomes bidirectional (format v2)

`rooms/<name>/data.json` upgrades from a one-way projection to a full sync
surface — `"kind": "eumeter-room-data"`, `"version": 2`, and the SAME array
names as the main record (`rooms` [one row], `roomSessions`, `metrics`,
`metricEntries`, `pulses`, `notes`, `hues`, `audioRecordings`,
`goalExprHistory`, `surveys`, `surveyQuestions`, `surveyVersions`,
`surveyResponses`, `answers`, `annotations`, `writers`, `journalWatermarks`).
A room record is literally a filtered main record, so MergeCore,
IngestPlanner and the journal format work on it verbatim. Scoping is the pure
`RoomScope.filterRecord` (core-sync, JVM-tested). Annotations on in-room rows
now travel with the room. Layouts do NOT travel (interiors auto-place, §10.4).

Each shared room folder also carries `journal/<writerId>.jsonl` per
participant — room-scoped rows only, same format, same single-writer no-race
property, same compaction to `journal/archive/`, watermarked in the room
record.

### 10.2 Hosting, joining, membership

- **Hosting:** "Share this room" marks a room's uid as shared. Its folder
  (`rooms/<name>/` inside the host's main folder) starts being merged instead
  of overwritten, gains the host's room journal, and is the thing the host
  shares through their own channel (Drive shared folder / Syncthing share).
- **Joining:** "Link shared room" → pick the shared folder (second SAF tree) →
  the app reads the room record, ingests it (room + door + interior placement),
  and registers roomUid → folder URI in the linked-rooms registry
  (device-local, like the storage URI). Membership IS filesystem access — no
  accounts, no server, consistent with §1.
- **Leaving:** deleting the room locally is detected on the next run — the
  link is dropped (joined) or the shared mark removed (host) BEFORE any export,
  so the tombstone stays private. The shared folder is never deleted.
  Someone else's folder (a room you JOINED) is never written again. A room
  you HOSTED keeps its folder under your own `rooms/`, and your copy of
  what the room holds goes on being kept there (§10.6); the room's row in
  that folder is never touched by your delete. Rejoining later = linking
  again.
- **Invites (thought through, camera work deferred):** the folder share happens
  in the user's channel; eumeter's part is a small invite token
  (RoomCodec-style text: roomUid, room name, inviter's userName) the host can
  send alongside, which the join flow can verify against the picked folder.
  A QR rendering of the same token — ideally one-time/temporary by embedding
  a short-lived nonce the host's next export publishes — is the natural later
  packaging; scanning needs camera+ML deps, so v1 joins by folder pick alone
  (the folder's room record is self-describing).

### 10.3 The scope guard (both directions)

Export into a room folder: only what `RoomScope.filterRecord` selects — the
room row, its sessions, room-owned metrics + their entries/goal history,
session- or room-linked captures, the surveys those reference, annotations on
included rows. Nothing else ever leaves the device toward a shared folder.

Ingest from a room folder is guarded row-by-row (`RoomScope.guardForeign`):
a row is accepted only if it is structurally in the room's scope (references
chain to the room), and REJECTED if its uid already exists locally OUTSIDE
the room's scope — so a buggy or malicious peer's folder can never LWW-clobber
your general record. Rejections are diagnosed, never silent.

### 10.4 Interior auto-place

Metrics arriving through a shared room are placed as panels INSIDE that room
(decision 4's carve-out: room interiors auto-place; only the home grid is
sacred). This runs in the shared-room ingest path before the archive
invariant would home-place them.

### 10.5 Battery & freshness

Linked/shared room folders join the sync fingerprint (file metadata only), so
the three-tier scheme extends: event nudges → fingerprint fast path → daily
full pass. Opening a room fires the same `SyncCheckUseCase` nudge as opening
a standing note.

### 10.6 FULL PHYSICAL SEPARATION (Jim, 2026-08-25 — supersedes the old
"main data.json is the single complete record" balance)

Jim's ruling on review: room content must not sit in the main record at
all — "rooms are for sharing… without worrying about it getting entangled
with personal data and vice versa." As built:

- **Each room folder is the SOLE machine record of its room** — and therefore
  EVERY room folder is a full sync surface (merge-not-overwrite, per-writer
  journals, watermarks, guarded ingest). There is no shared-vs-unshared
  special case in the engine any more: *sharing is nothing but letting
  someone reach the folder*. The "Share live" mark is a user-facing label
  (rides room config as "sharedLive"), not an engine switch.
- **Main data.json = the user's GENERAL record** plus their own room
  DEFINITIONS (rooms rows incl. tombstones — how a deletion propagates
  between their own devices; joined rooms' rows never appear). The
  separation strip (`RoomScope.stripRoomScope`, pure, tested) runs after the
  retention merge, using the just-built room records as the closures so
  export and strip can never disagree. "Both"-scope captures stay in main
  too (the user chose both).
- **A deleted room keeps what it holds (Jim, 2026-12-14: "tied to dead
  room and restorable"). Nothing reverts to the general record.** Deleting
  or leaving a room does four things and no more: ends your own running
  session there, takes its door away, tombstones its row, severs the share
  or link (phone: `LeaveRoomUseCase`, the one function behind every delete
  path; desktop: `RoomOps.deleteRoom`). Its tiles, cabinets, metrics, notes,
  entries and sessions are not touched, archived or moved. Every notion of
  "which room owns this" therefore runs over every room that has a ROW,
  deleted ones included (`RoomSyncSupport.scopeRooms`): ownership
  (`roomOwned`), the room records cut for the strip, the folders, the quick
  push. Only what a person can enter, pick or join is live-only.
  - The deleted room's record goes on being written to its own folder under
    `rooms/`, without the room's own row: the tombstone is the person's own,
    travels in main, and never reaches a folder others may sync. The
    readable projections in that folder (home/, exports/, sessions/) are
    left as they were at the delete.
  - Folder names: live rooms are named exactly as before, from the live
    rooms alone, so no live room's folder is ever renamed or moved by a
    deletion. A deleted room keeps its name unless another room has it,
    then `<name>-<id>`; a nested one resolves through its parent, deleted or
    not.
  - `personalRecord` keeps its meaning for a deleted unshared room (its
    content stays in the personal file, by the person's own choice) but its
    things are in no general view. A room that was shared when it went
    (config `leftShared`, written at the delete) never reads as opted in.
  - Restore (Manage › Rooms › Deleted rooms, both apps): the tombstone is
    lifted under a newer stamp, the door returns, the inside is as it was.
    A room that was shared comes back unshared. A tombstone or a restore
    arriving by sync does what the local act does.
  - Rooms deleted before this rule: once per room, what the old delete let
    go is tied back where it is certain (captures the release stamped after
    the delete in a room-scoped kind; metrics the room's folder record lists
    that the delete archived and that stand on no tile). A metric that
    stands on a home tile is never moved; it is counted in the diagnostics.
  - A capture is released to the general record only when its room has no
    row at all (`RepairOrphanRoomCapturesUseCase`).
- **The balance (Jim, 2026-08-25): an UNSHARED room may explicitly opt
  back into the personal record** — "Store in personal data", a toggle on
  the create-room form and in room settings (config `personalRecord`, rides
  the definition row so all the user's devices agree). Sectioned off stays
  the default — it is fundamental to trust in the system, e.g. recording
  for someone else's research study on the same phone as one's most
  personal data. **A shared room can never opt in**: "Share live" revokes
  the flag, the settings toggle is replaced by "kept fully apart from your
  personal record" on shared/joined rooms, and the engine (phone AND
  desktop strip) ignores the flag whenever a shared mark or link exists —
  enforcement does not rely on the UI.
- **Foreign-authored rows never enter the main record** (second net,
  writer→userUid); their only file home is the room folder they came
  through. Journals may transiently carry room rows between one person's
  own devices (transport); records never do.
- Self-healing both ways: a room folder deleted in the cloud is rebuilt from
  any device's database; a main record carrying room content from before
  this change (or re-learned from old journal lines) converges on the next
  save — the desktop applies the same strip using the folder's room records
  (`SeparationTest` proves the transition on real files).
- Everything from the first stage-4 build stands: `RoomScope`
  filterRecord/guardForeign + round-trip proofs, `SharedRoomSyncUseCase`
  (links, guarded ingest of EVERY rooms/ subfolder + linked folders,
  interior placement, leave sweep), user identity (userUid/userName,
  min-uid adoption from the main folder only), attribution, view-only
  detection, join/leave UX, room-open sync nudges, fingerprint coverage of
  all room folders.
- Desktop: general record + strip today; reading/writing room folders
  directly is the next small step (it already speaks the format). QR/invite
  tokens and per-entry attribution chips remain deferred.

### 10.7 DESIGN, not built: the phone finds a room's folder by its uid (2026-12-25)

To be built after the test round with Jim, not before. Today the phone names every room's folder from the room's NAME
(`RoomSyncSupport.roomDirNames`, `scopeDirPaths`): two live rooms with one name become `Health-5` and `Health-9` (local
ids, so different on each phone), a renamed room gets a new folder and its old one stays, and the sweep that reads
`rooms/` takes a folder for the room that has its name before it looks at the record inside.

**The rule.** One map, made once a run from ONE listing of `rooms/` at every depth: uid in the folder's `data.json` →
folder. Every place that asks for a room's folder asks that map (`roomDirOf`, the sweep, `BackgroundRepository.roomDir`,
`RoomLayoutUseCase`, `HomeViewModel`'s open-folder), and none builds a path from a name.
1. A folder whose record says the room's uid is the room's, whatever it is called. It is not renamed when the room is.
2. No such folder: a new one, under the room's name if that is free, else `<name> (2)`, `(3)`. Never a local id.
3. A folder with a name and no readable record is nobody's: not read as a room, not written into.
4. The sweep goes by the record inside first; the name only where a folder holds a room's journals and no record yet
   AND no other live room has that name.

**Every existing phone's folders stay found.** Before the first run with the rule, each live room's folder by today's
names is looked up as today. If its record says the room's uid, it is the folder. If it says another's, it is not, and
the room's own is looked for by uid. Several folders of one uid (left by renames and by numbers): the one today's rule
gives is kept as the home, because that is where the room has been written; the others are READ (merged by uid, as any
copy is) and never written, moved or deleted. Which was chosen is kept on the phone (uid → document), so a listing that
misses it for a moment does not make a new one: a remembered folder that is not listed ends the room's part of the run.

**What could go wrong.**
- A flaky listing read as "no folder" makes a second one: the memory above, and the second look every create has.
- A record too large or torn to read: the room is left out of this run, never given a new folder.
- Two devices choose different homes for one uid: harmless to the data (both are read), but shared rooms must go where
  eusync carries: a folder eusync names as a shared room's home (it knows uid and folder) wins over the rest.
- Files a person put into an old folder by hand stay where they are; the app must show them (the folder is still the room's).
- The pruning of readable copies (`pruneStaleProjections`) goes by label: with folders by uid it must go by folder, or
  it would remove copies in one that is no longer the home.
- Time: one `data.json` read a room at every run. Keep uid by document and size and time.

**A name that arrives by sync and makes two rooms of one name** (the host's rename, two devices apart): with folders by uid nothing
moves and nothing stops. eumeter then says it to the person once, at the first look after it arrived ("Two rooms are called
“Health” now: yours, and the one shared by Ann"), with Rename on it, and keeps which pairs it has said. Not built now, because
a word without the folders put right would only repeat what eusync's card says (docs/EUSYNC_SPEC.md §18).

**Then** eusync gives a joined room whose name is taken a folder of its own, and the refusal in docs/EUSYNC_SPEC.md §18
goes. eumeter shows which room is whose where two have one name (the host's name beside the shared one).

**Tests.** A folder stand-in over real files, run through the whole backup: a phone of today with renamed, numbered,
nested, deleted, joined and archived rooms before and after (every row, every file still there, no new folder on the
second and third run); two rooms of one name, made in either order, one joined; a rename each way and back; the host's
rename; a listing that misses a folder once; a torn record; a record that says another room; two devices with different
homes; the same folder on a phone with the old and one with the new version in turn.

## 10a. Stage-2 implementation notes (as built, 2026-08-24)

Decisions made at implementation time, all within the approved defaults:

- **updatedAt IS the journal sequence.** SyncStamp.now() is strictly monotonic
  per writer, so journal lines need no separate `seq`; `journalWatermarks` in
  data.json maps writerId → highest included stamp.
- **No op field.** A journal line is `{"table", "row"}` with the row's FULL
  state — tombstones are just `deletedAt`; LWW resolves everything.
- **Local mirror, whole-file rewrite.** SAF append is unreliable, so each
  device appends to `filesDir/sync-journal-<folder>.jsonl` and rewrites its
  cloud journal from it (single-writer file: no races; self-heals divergence).
  Compaction (>384KB): archived wholesale to `journal/archive/` (retained,
  decision 2) only after the archive write verifiably lands.
- **Ingest before export**, inside the backup run and mutex: apply foreign
  state → run repairs → query → export → merge → journal. The merge is now
  uid-first with LWW on same-uid rows (pre-uid duplicates converge away by
  legacy key).
- **Layout derivation via the existing repairs**: RepairArchiveInvariant
  already auto-places 2×2 panels for unarchived panel-less metrics — ingested
  metrics ride that convention (resolves §7's tension with no sync echo); new
  RepairMissingDoorsUseCase creates door panels for arrived rooms (and any
  past door residue) at startup and post-ingest.
- **Not ingested, by design:** `panel_goal_expr_history` (parent panels are
  device-local — export-only); uid-less foreign rows (pre-stage-1 snapshots —
  the live rows carry uids after any stage-1 device's first backup, and the
  uid-less file copies converge away in the merge); audio `filePath` (device-
  local content URI — metadata syncs; cross-device media playback from the
  folder is stage 3, and a foreign row stores the folder-relative
  `audio/<name>`). Interior panel auto-place for synced rooms lands with
  stage 4's room-record recreation.
- **Collision policies:** concurrent same-name metrics keep both, the arriving
  one suffixed " ·N"; concurrent annotations on the same observation collapse
  to one via LWW under the smaller uid (the one-per-entry rule).

## 11. Sequencing

| Stage | Delivers | Depends on |
|---|---|---|
| 0. Spec sign-off + merge-core extraction & JVM test harness | trusted, portable engine; regression net for the backup | — |
| 1. Schema groundwork (DB v32): uid, updatedAt, writerId, stamping, backfill; install-id hardening (§8); uid twins in config JSON; uids in export | forward-compatible record; no behavior change | 0 |
| 2. Journals (write side) + ingestion | **bidirectional within-account cross-device sync** | 1 |
| 3. Multi-editor polish: conflict/history UI, device names, sync status screen | trustable multi-device UX | 2 |
| 4. Shared rooms — BUILT 2026-08-25 (§10.6) | cross-person rooms | 2 (+ §10) |
| 5. Desktop (Compose Multiplatform), read-only first | big-screen access | 0 (engine), 2 (write-back) |

Obsidian standing-note write-back (SYNC_AND_INTERFACES phase 2) falls out of
stage 2's generic ingestion as a special case.

## 12. Decisions — RESOLVED 2026-08-24 (Jim)

| # | Decision | Resolution |
|---|---|---|
| 1 | Transport shape (§5) | **B — per-writer journals + derived snapshot** |
| 2 | Compacted journal history (§5) | **retain archive** |
| 3 | Clock rule (§4) | **HLC-lite** |
| 4 | Foreign new metrics on home (§7) | **no silent placement** (room interiors auto-place) |
| 5 | uid scheme | **128-bit random hex-32** (UUIDv4-equivalent, no ordering semantics) |
| 6 | Losing-version surfacing (§4) | **minimal history NOW** (§4a: `sync_history` table + report count in stage 1/2; dedicated UI stage 3) — per Jim: "some basic form of history seems worthwhile already … lay out where it can go" |

## Record-wide settings — the `settings` array (2026-09-16)

Day change time and week start are the RECORD's calendar, not a device's:
every by-day / by-week view on every device must split at the same places.
They travel in `data.json` as a `settings` array — one row per key,
`uid = key`, `{ key, value, updatedAt, writerId }` — merged by
`MERGE_IDENTITY["settings"] = ["key"]` with the newer `updatedAt` winning,
the writers registry's shape. Main record only (never in a room folder).
Not a DB table on either side:

- **Phone** keeps each value in DataStore with a stamp of when the person
  chose it (`dayChangeTimeUpdatedAt`, `weekStartDayUpdatedAt`; 0 = never
  chosen here). `BackupUseCase.settingsRows()` exports them stamped;
  `harvestRecordSettings` reads every copy's and every journal's rows on
  ingest and applies a row only when newer than the local choice.
- **Desktop** loads/journals/snapshots the array like `layouts`
  (`TABLE_KEYS`); `RecordSettings` reads the row (falling back to the Prefs
  mirror) and writes it on change (`newRow`/`editRow` stamp it). Settings
  offers "Week starts on" exactly as the phone does.

Keys: `dayChangeTime` ("HH:mm"), `weekStartDay` ("MON".."SUN"). A device
that never chose a value exports stamp 0 and so never outvotes one that did.
