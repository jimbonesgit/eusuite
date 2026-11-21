# eumeter — filing cabinet specification

> **Status:** v4 2026-09-22 — §17 (the house model: rooms separate,
> cabinets house any metric type, drawers = compound panels, housing is
> a record fact not layout) APPROVED, UNBUILT. v3.3 2026-09-15 — §16 (home is the top of the tree, Unsorted,
> the compose button, File-in) APPROVED and BUILT; it supersedes the parts
> of §3 and §13 that forced a default cabinet. v3.2 2026-09-08 — steps 1
> and 2 built (see "As built" for the deviations). §15 records the settled
> defaults. Supersedes the Obsidian
> section of [SYNC_AND_INTERFACES.md](SYNC_AND_INTERFACES.md).
>
> v3.3 (Jim): **no forced cabinet**. Home is itself the top of the
> filing tree: a note made on home is filed *at home*, its home panel is
> its filing panel, and nothing is ever placed on home unasked. Loose
> notes from a one-tap compose button start in an **Unsorted** cabinet
> that has no door until the user adds one. Every editor carries a
> "Filed in …" chip that moves the note. (§16)
>
> v2 (Jim): a markdown file in a drawer and a standing note are **the
> same thing** — one kind of note, the cabinet is where notes live.
> v3 (Jim): the switch from Obsidian is **one-way and one-time**. Nothing
> is ever read back from a `.md`; today's projection writer is relocated
> and an importer added. No outside-edit ingestion, no file watchers.
> v3.1 (Jim): **permanent references**. Drawers and cabinets become
> entities with uids so panels, moves and future backlinks reference
> identity, never paths (§3, §11). Room vs cabinet, sharing and the "large
> vault" rule unpacked (§5, §12).
> v3.2 (Jim): **panels all the way down**. A cabinet or drawer interior
> is a panel surface like a room interior: every note in it has a panel
> there, every child drawer a door, and the user rearranges. The cabinet's
> door sits on home. A note panel anywhere else is a **window** onto the
> note — the room-window idea applied to cabinets (§8, §10).
>
> Companion docs: [BACKUP_SPEC.md](BACKUP_SPEC.md) (folder contract this
> extends), [SYNC_ENGINE_SPEC.md](SYNC_ENGINE_SPEC.md) (§3 uids, §4b
> standing-note forks, §10.6 physical separation), [EUSYNC_SPEC.md](EUSYNC_SPEC.md).

---

## 1. What it is

A **filing cabinet** is eumeter's name for a file explorer over a record's
own notes and files: standing notes arranged in drawers, plus any non-note
files (images, PDFs) that came in with them. It is browsed either
**spatially** (drawers and notes laid out on a grid like the home screen)
or **classically** (sorted list). Notes open in the standing-note editor.
Files eumeter cannot render open in an external app.

**Terminology** (used consistently in UI copy):

- A **record** is the unit of ownership, sync and sharing: the general
  record, or one room. This word is for this document; the UI says "home"
  or the room's name.
- A **cabinet** is a top-level file system *inside* a record. Home has
  cabinets; every room has its own. A record may hold several (one per
  imported vault, say); the first one is created for the user and holds all
  their existing standing notes. An imported vault is one cabinet; inside
  it are its drawers and notes all the way down.
- A **drawer** is a folder inside a cabinet. Drawers nest. Structurally a
  cabinet *is* a drawer with no parent (§3).
- A **note** in a drawer *is* a standing note (NOTE or TODO metric).
  "Standing note" remains the metric type's name; a note in the cabinet and
  a standing note are one thing seen from two places.
- "Folder" appears only in the classic view's path header.

**Why it exists.** To make the switch from Obsidian easy, for two people:

- **The newbie** with a few scattered notes wants them in eumeter without
  ceremony, then to spread them out on a grid and pin the ones that matter
  to home.
- **The power user** with many drawers and a structured system wants that
  structure to survive the move intact, to keep working in it, to pin notes
  from anywhere in it to home, and to turn the drawers that are really
  projects into rooms.

Both import a vault into a cabinet, organise it in space and drawers, and
make panels to standing notes anywhere in it. That is the whole objective.

**Not this build (deferred, explicitly):** sustained two-way editing with
Obsidian or any outside editor (§6); backlinks and graph view (`[[links]]`
are plain text and survive untouched; §11a lays the groundwork); an
Obsidian *export* (§4 notes it is nearly free); browsing remote servers
in-app; health/other-app integrations. **Search is the next item after
this ships** — see the note at the end.

## 2. Non-negotiables

1. **No new permissions.** Android stays Storage Access Framework (SAF)
   only. Cabinets live under the already-granted record folder.
2. **Import by copy, one time.** A vault is copied in with a one-shot
   `OpenDocumentTree`; no second persisted grant is ever held (§5).
3. **One kind of note.** Every NOTE/TODO metric is *filed* in exactly one
   drawer. The record is the note; the `.md` on disk is a human-readable
   projection, never read back.
4. **References are identity, never paths.** Panels, moves and (later)
   links point at uids — note uid, drawer uid, room uid. A path is derived
   for display and for the projection; nothing stores one.
5. **A note's record is its drawer's record.** Filing decides ownership.
   Physical separation (§10.6 of the sync spec) follows from that.
6. **The merge engine is the protocol.** Note edits merge exactly as
   standing notes do today. Drawers are ordinary synced rows.
7. **The pruner never deletes what it did not write.** Projection cleanup
   removes only files the manifest says eumeter generated.
8. **Sync-idempotent.** A run with no changes writes zero files.

## 3. One kind of note, in drawers that are entities

**Notes.** Today a standing note is a NOTE/TODO metric whose versions are
`metric_entries` rows (`valueText`, `basedOnUids`), and
`standing-notes/<name>.md` is a disposable projection `BackupUseCase`
regenerates each run. v3 keeps exactly that and adds a place: metric
config gains **`drawerUid`**. It is an ordinary config field (uid twin
convention, like `startSurveyUid`), travels in `metrics` rows through the
journal like a rename, and syncs with no new machinery. Every NOTE/TODO
metric has one; the migration files existing notes in the default cabinet.

**Drawers are synced rows** — a new `drawers` table with the stage-1
columns every synced table carries (the `tag_list` lesson):

```
drawers: uid, name, parentUid (null = this is a cabinet), roomUid (on cabinets:
         the room this cabinet is in; null = home), updatedAt, writerId, deletedAt
```

Why entities and not path strings: a rename touches one row instead of
rewriting a path on every note beneath it; a DRAWER panel on another
device keeps pointing at the right drawer after a rename here (panels are
device-local and never synced, so a path pointer would go stale exactly
where the user cannot see it); and every referenceable thing now has a uid,
which is the groundwork §11a needs. Cost: one migration, one export array,
one ingest branch — a well-trodden path (rooms, reminders, tags).

**Paths are derived**: walk `parentUid` to the cabinet; the projection
lands at `cabinets/<cabinet name>/<drawer>/…/<note name>.md`. Name
collisions among siblings (drawer in drawer, note in drawer) are refused at
edit time; concurrent creation on two devices keeps both, the arriving one
suffixed " ·2" (the metric collision policy).

**Default cabinets** get **derived uids** so two devices migrating
independently converge on one row: a fixed well-known uid for the general
record's "Standing notes" cabinet, and `hash("default-cabinet", roomUid)`
for each room's. The reset-identity trick.

**Ownership.** Today `RoomSyncSupport.roomOwned` derives a metric's room
from where its panels sit (a super-room panel being a window that keeps
the metric general). For filed notes **the drawer decides**: a note's room
is its cabinet's `roomUid`, and panels never change it. Non-note metrics
keep today's placement rule untouched.

**Surfaces (v3.2).** Panels gain a `drawerUid` surface column beside
`roomId`. A drawer's interior is the set of panels whose surface is that
drawer, rendered by the same grid, drag, resize and paging as home and room
interiors (`HomeViewModel`'s surface filter gains the drawer; the desktop's
`OpenRoomHandle` gets a drawer twin). Two repairs keep a surface complete,
on the door-repair pattern: every note filed in a drawer has a **filing
panel** on that drawer's surface (auto-placed if missing), and every child
drawer has a **door** there; every cabinet has a door on its record's home
surface. Doors are never auto-removed. Layout stays device-local and
unsynced; another device auto-places on arrival exactly as room interiors
do.

**Filing panel vs window.** A note panel whose surface is the note's own
drawer is its filing panel. A note panel on any other surface — home, a
room interior, another drawer — is a **window**: it shows and edits the
same note and owns nothing. Windows are derived, not flagged: `surface !=
note.drawerUid`. Removing a window never archives; removing a filing panel
is "archive this note" and asks. After the migration every existing
standing note is filed in the default cabinet (filing panel auto-placed
there) and its existing home panel becomes a window, so home looks exactly
as before.

**Filing operations** are row edits: rename note = metric rename; move
note = `drawerUid` change; rename drawer = one `drawers` row; move drawer =
`parentUid` change (drawers may re-parent, unlike rooms); move between
cabinets of the same record = `drawerUid` change; move into or out of a
room = ownership change (§11). Non-note files are keyed by path and move
physically: SAF `renameTo` on the directory, `DocumentsContract.moveDocument`
where the provider supports it, copy-then-delete otherwise; the mirror sees
delete + add, which is fine for the few files this concerns.

**Empty drawers** are real (a row), sync immediately, and appear on every
device; the directory on disk is created when something is projected into
it. This replaces v3's "device-local until filled" caveat.

**The archive invariant, unchanged in spirit.** "Archived ⇔ no panel" stays
true once drawer surfaces count as panels: a filed note always has its
filing panel, so it is never an orphan. `RepairArchiveInvariantUseCase`
places an orphan NOTE/TODO on its drawer's surface, not on home; a note
with no `drawerUid` and no panel is archived as today. Archiving clears
`drawerUid` (kept as `lastDrawerUid`); "bring back" re-files it there or
in the default cabinet if that drawer is gone. Deleting a drawer that
still holds notes asks, then archives them.

## 4. On-disk layout

> **Superseded 2026-11-20 — the disk mirrors home.** See §4a below for the
> layout as it is now; the diagram here is the original (v1) plan.

```
[record folder "eumeter"]/
  data.json  journal/  quick-notes/  exports/  audio/
  cabinets/
    standing-notes/              ← default cabinet; existing standing notes at its root
      <note>.md                  ← projection of the note (today's format, relocated)
      <drawer>/<note>.md
      <drawer>/.eumeter-drawer.json  ← v2 of this feature only: hand-arranged layout (§9)
    <another cabinet>/           ← e.g. an imported vault, named by the user
      <drawer>/<note>.md
      attachments/photo.png      ← non-note files: real files, mirrored, never pruned
  rooms/<room name>/
    data.json  journal/  sessions/  quick-notes/  exports/  audio/
    cabinets/<name>/…            ← the room's own cabinets; notes and drawers in ITS record
```

`standing-notes/` (top level and per room) is **retired**: after the
migration the backup run stops writing it and prunes it once, as
`notes/` → `quick-notes/` was retired. It held regenerated projections, so
nothing is lost. `drawers` rows export in `data.json` (general) and in
each room's `data.json` (that room's cabinets), following the room-scope
filter like every other row.

**Projection format** stays what `noteDocument()` writes today; nothing
reads it back, so it is free to change later. A clean text-only variant is
the "export for Obsidian" feature, one function away when wanted.

**Hidden by default in the viewer:** dot-files/dot-dirs, `.eumeter-*`, and
`*.conflict-N.*` siblings, with a "show hidden" toggle in the classic view.

## 4a. The disk mirrors home (2026-11-20)

Jim: "should not the disk storage and eufiles correspond? perhaps we
should store cabinets in home/ instead of a cabinets subfolder? differences
like this should be justifiable wherever possible." One projection root per
record, `home/`, laid out as home is:

```
[record folder "eumeter"]/
  data.json  journal/  quick-notes/  exports/  audio/
  home/
    <note>.md                    ← a note filed at home
    <Cabinet>/<note>.md          ← a note filed in a cabinet
    <Cabinet>/<Drawer>/…         ← drawers nest as they nest in eumeter
    Unsorted/<note>.md           ← Unsorted is a cabinet like any other
    <Cabinet>/scan.pdf           ← the person's own files filed in a cabinet (imports)
  rooms/<room>/
    data.json  journal/  …
    home/…                       ← the room's own home, the same layout
  cabinets/…                     ← the OLD root (until 2026-11-20): read, never written; emptied, then gone
```

**Rooms are not under `home/`, deliberately.** A room is a physically
separate record: its folder is the sole record of the room, and a shared
room's folder may live somewhere else entirely (a linked Drive folder). It
cannot be a sub-folder of the main record's home without making one record
part of another. eufiles still shows the rooms at the top level beside the
cabinets (as on home, where a room is a door); on disk each stays in
`rooms/<room>/`, with a `home/` of its own.

**Names** (unchanged from `cabinets/`, tested in core-sync
`HomeLayoutNamesTest`): a folder is the cabinet's name with `\ / : * ? " < > |`
made spaces, runs of space collapsed, trailing dots dropped; when an older
sibling (smaller uid) makes the same folder name, the younger gets
`-<first 8 letters/digits of its uid>` (`CabinetPaths.segmentForUid`). A
note's file is its name made safe + `.md`, suffixed the same way when a
name already taken in that folder is the same, case-blind
(`CabinetPaths.noteFileName`). A note "Plan" and a cabinet "Plan" side by
side are `Plan.md` and `Plan/`: nothing to settle.

**The move** (phone backup, `BackupUseCase.pruneStaleProjections`):
1. every copy is written at its new place under `home/`;
2. eusync-core (`ConflictSet.isCabinetNote` → `RecordPaths.isNoteCopy`:
   any `.md` under `home/` or `cabinets/` is a pull-only projection), every
   reader (eufiles' `RecordView`/`RecordRefs`/`RecordParts`, the desktop's
   drawer files, the phone's drawer files) and the clean-up know both roots
   in the same change;
3. a copy this app wrote at the old root (it is in the backup manifest)
   goes only once its new copy is confirmed (below); emptied folders of
   `cabinets/` are then removed — never a folder with a file in it.

**Moving safely — the guarantees (2026-11-21).** Jim approved the layout
on one condition: "be very very careful about not letting loss happen by
first copying then removing only after confirming." Every path that moves,
renames, retires or deletes a note file or folder follows one rule, in
eu-common `SafeRetire` (+ `EmptyFolderSweep`), tested with fake providers
that fail at every step (`SafeRetireTest`, `EmptyFolderSweepTest`,
eusync-core `ProjectionPushTest`):

1. **Copy** to the new place first.
2. **Confirm** it: read back through the same provider — the same bytes, or
   the hash the manifest recorded when it was written.
3. Only then **remove** the original, one file at a time.
4. A **folder** goes only when its provider, asked directly, confirms it is
   empty — never a recursive delete, never on a listing alone
   (`DocumentFile.listFiles()` answers a failed query with an empty array).

What that means, path by path:
- *Old root → `home/`* (`pruneStaleProjections`): the old copy goes only if
  it still hashes to what this app wrote there (so every word of it is in
  the record) AND its `home/` copy reads back as written. An old copy edited
  by hand since is the person's: kept for good, forgotten by the manifest.
- *Renamed / moved / archived notes*: the old file goes only while it still
  hashes to what was written, and only in a run where every projection
  folder could be written.
- *`standing-notes/`*: a file goes only if the manifest says this app wrote
  it, it is unchanged, and every `home/` copy of that name is confirmed;
  anything else stays (the folder too).
- *Duplicate folders* (`findOrCreateDirectory`, now incl. `home/` with its
  sub-folders): merged file by file at every depth — copy, confirm
  byte-identical, remove that file; a different file under a taken name is
  kept under a conflict name; the duplicate goes once confirmed empty.
- *Divergent same-named note copies* in `home/`/`cabinets/` are kept under a
  conflict name, never deleted (exports and sessions stay disposable).
- *Failures*: an unreadable file, a failed or ambiguous listing, a short
  write, a refused delete — the original stays and the next run retries.
- *eusync*: a walk never decides from a local listing with a hole in it
  (`LocalTree.listedFiles()` is null → the run stops, nothing changed); a
  deletion travels only after a second look finds the file really gone;
  and an old-root copy deleted here is NOT deleted on the far side unless
  the far side has its `home/` copy too — renderings are pull-only, so
  otherwise the old place would be the far side's only copy.
- *A vanished record folder* (drive not mounted, folder grant revoked, an
  empty mount point) on a device that has synced there before: every eusync
  run stops before reading or writing anything, and the status says "the
  record folder is missing — is the drive mounted? Nothing was changed."
  A first join (no agreements yet) still starts from an absent or empty
  folder (`RecordFolderMissingException`, eusync-core `RecordFolderMissingTest`).
- The record itself (data.json, journals, the database) is never touched by
  any of this: projections are renderings of it, never read back.

**The person's own files stay where they are.** An untouched original an
import copied in (not in the manifest: this app never wrote it) is kept at
the old root, marked kept (`PRISTINE_KEEP`): eumeter never moves a person's
file without them knowing. An import's attachments stay in `cabinets/<…>/`
too; readers list a drawer's folder under both roots, one name once, the
`home/` one first (`RecordPaths.merged`). New imports write under `home/`.

## 5. Import — the one-time switch

**Permissions decision: copy in, don't link.** The record folder is the
only surface eusync carries with a guaranteed read-write grant on both
platforms; the phone rejects cloud-provider folders on purpose
([SettingsScreen.kt](../app/src/main/kotlin/com/eumeter/app/ui/screens/settings/SettingsScreen.kt))
and most phone-side vaults are cloud-hosted; and a one-time switch has no
use for a standing grant. A one-shot copy from any provider is allowed
because nothing is retained. No new permissions.

**Destination — a meaning, not a size.** The importer asks where the
vault belongs:

- **A new cabinet in home** (default, named after the source folder). The
  vault is private to this account's devices and sits beside "Standing
  notes".
- **A new room.** Choose this when the vault *is* a project or a shared
  thing: rooms carry sessions, their own record and folder, and are the
  unit of sharing with other people. Everything in the vault becomes that
  room's, and pinning its notes puts them on the room's interior, not
  general home.
- **Top-level drawers as rooms.** For a structured vault (PARA-style:
  Projects / Areas / Resources / Archive) the importer can offer each
  top-level folder as its own room, with loose root notes going to a
  cabinet in home. Off by default; shown only when the vault has top-level
  folders and is over the size guidance below.

**Size guidance — what "large" means and who decides.** The user decides;
the importer informs. Every record is one `data.json` that the phone
parses and merges whole on each backup run, and every note version is a
full-text row, so a record's comfort is measured in **bytes of note text**,
not note count. Proposed constants, to tune on real data:

| Threshold | Proposed value | Effect |
|---|---|---|
| Soft ceiling per record | 16 MB of note text (current heads + retained versions) | importer shows the vault's text size against it and, above it, recommends splitting top-level drawers into rooms |
| Hard concern | 64 MB per record — the digest already refuses to read past this (`JournalDigest.MAX_RECORD_BYTES`) | importer refuses a single-record import above it and requires a split |

For scale: a 3,000-note vault averaging 2 KB is 6 MB, comfortably under the
soft ceiling as imported. Growth from editing is what §12's version
thinning bounds. Nothing about size is automatic; the numbers appear in the
confirm step ("214 notes, 31 drawers, 9 other files, 1.8 MB of text").

**Flow.** "Import…" → pick the folder → destination → confirm with the
counts (and "best on Wi-Fi and charging" when large) → runs under a
foreground notice with progress; resumable if interrupted.

**What happens to each file.**

| Source | Result |
|---|---|
| `*.md` | a NOTE metric filed in the drawer for its directory: name = filename stem, first version = file text **verbatim** (frontmatter included; a `tags:` key also seeds the metric's tags); TODO instead of NOTE when every non-blank line is a task line |
| directories | `drawers` rows, one per directory, parented to match |
| any other file | copied as-is to the same relative path (`copyRecordTree`, [RecordMoveFlow.kt](../app/src/main/kotlin/com/eumeter/app/ui/screens/settings/RecordMoveFlow.kt): idempotent, never overwrites, never touches the source) |
| dot-dirs (`.obsidian/`, `.trash/`) | skipped — Obsidian's own config has no meaning here |
| sibling name collisions | second `plan.md` in one drawer imports as `plan ·2`, reported at the end |

Rows are created in one transaction per drawer with ordinary stamping, so
they journal and sync like any burst of edits; the run pokes eusync once
at the end with no path so it costs one thorough pass. Desktop: the same
importer over `FileTree` with the canonical-path escape guard.

**Re-running an import** of the same folder is safe: files already present
are skipped, and a note whose name and drawer already exist is skipped and
counted, never duplicated or overwritten. The source vault is never
modified, so the user can change their mind at any point.

## 6. Merging and outside edits

**Notes merge as they do today** — version rows with `basedOnUids`,
ingestion through journals, `AutoMergeNotesUseCase`, forks surfaced in the
editor (§4b of the sync spec). **Drawers merge as rows**: LWW per uid with
retention, like every synced table.

**Nothing is read back from a `.md`.** If someone edits a projection in
Obsidian or a text editor, the next backup run regenerates it from the
record and their edit is gone — the same fate as editing `standing-notes/`
today. `ConflictSet`'s existing `regenerated` class is retargeted to
`cabinets/**/*.md` that the manifest generated, so mirror conflict copies
of projections resolve by regeneration as now. Settings says in one line:
"notes are edited in eumeter; files in cabinets are a read-only mirror".

**Non-note files** keep the plain mirror rule: `.conflict-N` copies
preserved, shown in the conflicts screen.

**Obsidian for reading** works for free: point it at
`eumeter/cabinets/<name>/` and it opens as a read-only-in-spirit vault.

## 7. Storage plumbing (shared, both platforms)

`LocalTree` ([MirrorSync.kt](../eusync-core/src/main/kotlin/com/eumeter/eusync/core/MirrorSync.kt))
with `SafTree` (Android, `internal` to `:eusync` today) and `FileTree`
(desktop) is the abstraction for the non-note side of a cabinet. Changes:

- **Lift `SafTree`** into a small shared Android library module
  (`:tree-android`) both `:app` and `:eusync` depend on. `FileTree` stays in
  `eusync-core`, which `:desktop` already sees.
- **Add lazy listing:** `fun children(relpath): List<Entry>` with
  `Entry(name, isDir, size, mtime)`.
- **SAF cost rule (documented lesson):** list a directory once per screen
  and cache it; never resolve a path from root per item.
- **Projection writer** stays in `BackupUseCase` (phone), path now derived
  from the drawer chain, pruner restricted to manifest-known files.
  Desktop writes no projections, as today; its cabinet reads the record.

## 8. Screens

The spatial view is the existing home surface with a different filter;
the classic view and the breadcrumb are shared in `:ui-core`
(`ui-core/.../cabinet/`), fed by each platform as the log engine is fed a
`LogSource`. A drawer's contents are its **surface panels** (filing panels
for notes whose `drawerUid` is this drawer, doors for child drawers) plus
**non-note files in its directory** (from the tree).

**Entry points.** Phone: `Screen.Cabinet` route (`cabinet/{drawerUid}`) in
`Screen.kt` + `EumeterNavHost.kt`, from the Home corner menu. Desktop:
`Tab.CABINET` in `App.kt`'s `Tab` enum + the visible-rail list + the
`when (tab)` dispatch. Inside a room, the screen shows that room's
cabinets. Desktop's "Standing notes" tab becomes the cabinet's classic view
filtered to notes.

**Cabinet chooser.** One cabinet opens directly; several show a row of
cabinet tiles at the top with "New cabinet" and "Import…".

**Two views, one toggle, remembered per device.**

- *Spatial (default)* — the drawer's panel surface, rendered by the home
  grid engine: drawer doors (closed-drawer motif, name, count) that enter
  the child surface, note filing panels (`NotePanelContent`, tap opens the
  editor), and non-note files as plain tiles placed after the panels. Drag,
  resize, pages and compounds work as on home. A breadcrumb sits above the
  grid; Back pops one surface (the `ActiveRoomStore` stack gains drawer
  frames).
- *Classic* — the same surface as a list: name / modified / size, sort by
  any, drawers first.

**Visually distinguished from home**: a subtle paper ground, squarer tile
corners, the breadcrumb bar. No new colour tokens.

**Non-note files.** Read-only text preview for text-like files, placeholder
tiles for the rest, and "Open externally": Android `ACTION_VIEW` on the SAF
document URI with a read grant (no FileProvider); desktop `xdg-open` then
`Desktop.open`.

**Actions.** Note: Open, Rename, Move to drawer…, Move to room…, Tags,
Pin to home, Archive. Non-note file: Open externally, Rename, Move, Delete.
Drawer: Open, Rename, Move to…, New drawer, New note, Pin drawer to home
(§10), **Make room from drawer** (§11), Delete (asks if non-empty, archives
its notes, moves files to `<cabinet>/.trash/<timestamp>/`). **Add to
cabinet** = the importer aimed at the current drawer.

## 9. Spatial layout persistence

Drawer surfaces are panels, so layout persists exactly as home does:
device-local rows, arranged by drag, auto-placed on arrival elsewhere,
adoptable through the existing §7a layout snapshots. The per-drawer JSON
file of earlier drafts is dropped; non-note files (which have no panel)
simply pack after the panels by name.

## 10. Panels

**Notes need no new panel kind.** A note panel is a NOTE/TODO panel on a
filed metric — the existing panel, editor, autosave and version graph. It
references the metric (id locally, uid in the export), never a path, so
**moving a note between drawers or cabinets never touches its panels**.
On its own drawer's surface it is the filing panel; anywhere else it is a
**window** (§3): home can hold a window onto a note three drawers deep in
a vault, and so can a room interior or another drawer. In this build
windows stay within a record (home ↔ home's cabinets, a room ↔ its own
cabinets); a window from home into a room's cabinet follows the super-room
precedent and is a later item (§14).

**One new kind: DOOR for drawers**, the room door applied to cabinets:
`{ "drawerDoorFor": "<drawer uid>", "panelName": … }` (`roomDoorFor` is
the existing twin). `PanelInputType` gains `DRAWER`; `PanelAdapters.kt` /
`HomeAdapter.kt` map it field-for-field. A cabinet's door lives on its
record's home surface — the vault door; a drawer's door lives on its
parent's surface. Tap enters the drawer surface (pushes a frame on the
surface stack). A renamed or re-parented drawer keeps its door (uid). A
deleted drawer's door shows "no longer in the cabinet" with Remove; never
auto-removed (the door rule). Repairs that place or create panels treat
drawer doors like room doors, and `RepairMissingDoorsUseCase` grows a
drawer twin.

## 11. Rooms, cabinets, sharing and moves

**The distinction in one line:** a room is a record — it owns data, has its
own folder and journal, hosts sessions, and is the unit of sharing with
other people; a cabinet is a file system *inside* a record and is never
shared on its own. Sharing a room shares its cabinets. The general record
is private to the account's devices and has cabinets too.

**Moving within a record** (drawer to drawer, cabinet to cabinet) is a row
edit; panels, history and tags are untouched.

**Moving between records** (home ↔ room, room ↔ room) is an ownership
change and behaves exactly as placing a metric inside a room does today:
the note's rows (metric, entries, annotations, goal history) re-home into
the destination record via the existing scope stripping, under the scope
guard. Consequences the UI states before confirming:

- The note's filing panel moves with it onto the destination cabinet's
  surface. Windows in the source record are removed (a record is the sole
  holder of its content; cross-record windows are a later item) and the
  UI says how many.
- Moving into a **shared** room shares the note with its members from the
  next sync. The action is labelled with that fact: "Move to Garden
  (shared with Anna)". Personal tags travel only if the user keeps them
  (the existing definition-sharing privacy stance applies to content moves
  too: strip personal tags by default, offer to keep).
- Moving out of a shared room does not un-share history other members
  already hold; the UI says so.

**Make room from drawer** — creates the room and a cabinet in it named
after the drawer, re-parents the drawer's children under that cabinet,
re-homes every note beneath it (one ownership move per note, one
transaction), moves non-note files, auto-places interior panels, and
removes the now-empty drawer. Sub-drawers survive with their uids, so
DRAWER panels on them keep working. **Import into a room** is the same
conversion applied at import.

**Move to room…** on a single note or drawer is the same operation without
creating a room.

Why drawers are not literally rooms: rooms carry sessions, journals, a
scoped record and door repair; a folder of notes needs none of that, and a
vault import would otherwise spawn hundreds of rooms.

### 11a. References — groundwork for links and backlinks

Every referenceable thing now has a stable uid: notes (metric uid), drawers
and cabinets (`drawers.uid`), rooms (room uid). Panels reference uids.
Moves and renames never invalidate a reference; only deletion does, and
deletion is a tombstone the referrer can still name ("no longer in the
cabinet").

For a future backlinks build this is the whole foundation: a `[[name]]` in
note text resolves *at render time* by name lookup within the note's
record (then across records) to a note uid; a derived `note_links`
index (from uid → to uid, rebuilt from text, never synced) gives
backlinks and a graph; renaming a note can rewrite `[[old]]` → `[[new]]`
in referrers as Obsidian does, because the text is ours. Nothing in this
spec has to change to add it, and nothing in this spec stores a path that
would have to be migrated away.

## 12. Sync and cost

**Correctness needs nothing new.** Notes and drawers travel as journal
rows; projections and non-note files travel as files through the main
mirror, which walks the whole tree recursively and understands files, not
eumeter data. Two small seams: the desktop change watch (`watchSignature`,
eusync-desktop `Main.kt`) gains `cabinets/`, and `ChangeSummary.describePath`
learns `cabinets/…` so the sync digest reads "cabinet: reading list".

**Freshness.** A note or drawer edit is a journal row: pushed by the
existing save-poke, pulled by the 15-minute quick pass. Projections and
attachments follow on the thorough pass or a poke; nothing waits on them.

| What | Cost |
|---|---|
| Quick pass, every 15 min | 2 list requests — unchanged, never grows |
| Thorough pass, every 6 h | 1 endpoint list request per drawer + 1 local listing per drawer; MD5 only where size+mtime changed |
| A note save | 1 journal push, no walk; its projection follows on the next backup run |
| A note edited elsewhere | pulled on the next quick pass via the journal |
| First import | 1 upload per file + one thorough pass; minutes to tens of minutes for thousands of notes — "best on Wi-Fi and charging" |

Steady-state cost scales with the number of drawers, not notes; battery is
the same two schedules as today.

**Record growth and version thinning.** Every version is a full-text row,
so a record grows in proportion to edits, not to notes: a power user saving
20 notes a day at 2 KB adds roughly 15 MB a year, which meets the §5 soft
ceiling within a year or two regardless of how the vault was split. The
control is **version thinning**, a standing-note improvement in its own
right, scheduled in step 3 rather than assumed: keep every version for 30
days; after that keep the last version of each calendar day; after a year
keep period heads and the head. Thinned versions keep their row (so
`basedOnUids` chains stay intact) but drop `valueText`, and the drop
travels as an ordinary versioned edit. Journal compaction past 384 KB
already archives old journal. Splitting a vault across rooms partitions
the cost; thinning bounds it.

## 13. The three people

**Existing eumeter user, no Obsidian.** Almost nothing changes. Their
standing notes gain a place — a cabinet called "Standing notes" with every
note at its root. Home, editor, versions, resets and sync behave as before.
On disk `standing-notes/` becomes `cabinets/standing-notes/` on the first
backup after the update. If they open the cabinet they can make drawers,
move notes into them and arrange them on a grid; they never have to.

**Obsidian user opening eumeter for the first time.** Set up the record
folder as any new user, tap Import, pick the vault, choose "a new cabinet
in home" (or a room, if the vault is a project). Each markdown file is now
a standing note in a drawer matching its old folder; other files came
along; Obsidian's config was skipped. They browse their old folders as
drawers on a grid or a list, edit notes in eumeter's editor, pin the ones
that matter to home, arrange drawers spatially, and turn project drawers
into rooms when they want sessions and metrics around them.

**User of both, making the full switch.** The same import into a new
cabinet beside "Standing notes", or into a room. Afterwards two cabinets
sit in home; they can merge them by moving notes and drawers between them,
a row edit that syncs. The vault on disk is untouched, so nothing is lost
if they change their mind. Obsidian pointed at the cabinet folder still
opens it for reading, but edits made there are overwritten on the next
backup: the switch is done and editing happens in eumeter from then on.

## 14. Sequencing

| Step | Delivers | Notes |
|---|---|---|
| 1. Filing | `drawers` table (DB migration, export/ingest, merge identity); `drawerUid` on NOTE/TODO config and as a panel surface; default cabinets with derived uids, their doors on home, filing panels for every existing note; ownership from drawer in `roomOwned`; projection writer relocated with manifest-only pruner; `standing-notes/` retired; archive repair places on drawer surfaces; desktop reads the new rows | home looks the same; a cabinet door appears |
| 2. The cabinet | drawer surfaces on the home engine (phone + desktop) with breadcrumb and surface stack, drawer doors + repairs, classic view, `:tree-android` + `children()` on `LocalTree`, non-note tiles + open externally, hidden-file rule, actions incl. move to room, importer (cabinet / room / top-level drawers as rooms) with size guidance, make room from drawer, desktop watch + digest names | **the switch from Obsidian is complete here** |
| 3. Growth | version thinning, cross-record windows (home → a room's cabinet), inline images, wikilink resolution by name, text-only "export for Obsidian" | |
| Deferred | outside-edit ingestion (two-way editing), backlinks/graph + `note_links` index, remote servers in-app, health/other-app integrations, generic FILE panel | explicitly later |

## 15. Decisions — defaults for sign-off

| # | Decision | Default |
|---|---|---|
| 1 | Notes vs files | one kind: every NOTE/TODO metric is filed; the `.md` is a projection, never read back |
| 2 | Outside edits | unsupported; projections regenerate; Settings says so in one line |
| 3 | Drawers | synced entities (`drawers` table, cabinet = parentless drawer); notes carry `drawerUid`; paths derived |
| 4 | References | uids only — note, drawer, room; no stored paths anywhere |
| 5 | Ownership | a note's record is its drawer's record; panels never change it |
| 6 | Layout | `cabinets/<name>/` per record; default cabinet "Standing notes" with a fixed uid; rooms get `rooms/<r>/cabinets/`; `standing-notes/` retired |
| 7 | Import destination | a meaning, not a size: cabinet in home (default) / a room / top-level drawers as rooms |
| 8 | Size rule | soft ceiling 16 MB of note text per record (recommend a split), hard 64 MB (require one); user decides, importer informs |
| 9 | Import | one-time copy; `.md` → note (verbatim text, `tags:` seeds tags), dirs → drawers, other files copied, dot-dirs skipped; re-run safe |
| 10 | Foreign folders | never linked; no new permissions |
| 11 | Archive invariant | unchanged: every filed note has a filing panel on its drawer surface; orphans are placed there, never on home |
| 12 | Cross-record moves | ownership change under the scope guard; the filing panel follows, source windows are removed; shared-room moves are labelled as sharing |
| 13 | Panels | surfaces all the way down: `drawerUid` on panels; filing panel vs derived window; DRAWER doors (`drawerDoorFor`) on the room-door pattern; cabinet door on home |
| 14 | Default view | spatial (the surface); classic list toggle remembered per device; layout is panel layout, device-local, adoptable |
| 15 | Version thinning | step 3, rule as §12; not assumed by the import |

---

## 16. Home is the top of the tree (v3.3, 2026-09-15)

**The problem v3.2 left.** Every standing note was filed in a forced
"Standing notes" cabinet, its home panel demoted to a window, and a door
for that cabinet sat on home whether or not the user wanted one. Two
things followed: the deliberately-made home notes and the loose ones
piled into the same root, and a new user's home carried a cabinet they
had never asked for. And there was no way to make a note *fast* — the
create form came first, then a panel, then the editor.

**The model.** Home is not outside the tree; it is the top of it.

- **Filed at home = no `drawerUid`.** A legal, primary filing. The note's
  home panel (or room-interior panel) is its filing panel — removing it
  asks to archive, as it did before cabinets existed. Ownership falls back
  to the placement rule non-note metrics use, so a room's home works the
  same for the room's notes. Nothing files an unfiled note anywhere; the
  archive invariant places a home note with no panel on home, as it does
  every other metric.
- **Unsorted** is a well-known cabinet per record — a fixed uid for home,
  a derived one per room (`SyncStamp.unsortedUidFor`), minted lazily the
  first time a loose note needs it and revived rather than re-minted if
  tombstoned. It has **no door unasked**. The user can add one ("Door to
  an existing cabinet or drawer"), and windows onto its notes anywhere.
- **No forced doors.** Repairs place doors only for drawers the user just
  made or that just arrived, never for Unsorted or a legacy default.
  Existing doors are never auto-removed (the door rule), with the one
  exception below.
- **The tree in every picker reads Home, then Unsorted, then the other
  cabinets**, each with its drawers beneath. File-in, Add a window, the
  desktop Standing notes tab and the phone cabinet screen show the same
  tree; the desktop's "cabinet floor" is exactly this.
- **Projection.** A home note projects at the top of `home/` —
  `home/<note>.md` beside the cabinet folders — because home is the
  record's root and its notes sit at the root. (Until 2026-11-20 this was
  the top of `cabinets/`; §4a.)

**The compose button.** A pencil icon first in the home header (phone and
desktop; desktop also Ctrl+N). One tap: the NOTE metric is made as
"Untitled note" (sibling-suffixed if taken), filed where loose notes go,
its filing panel placed, and the editor opened. No form.

- **Where it lands:** the drawer you stand in; else the record's **"New
  notes go to"** choice — Unsorted by default; Home, or any drawer of the
  record (a vault person points it at their own inbox). Device-local, in
  Settings › Notes on both platforms; a room's loose notes always start
  in that room's Unsorted.
- **Naming follows the text.** While still auto-named (config
  `untitled: true`), the note takes its name at the first save or close
  from its title line, else its first line, with markdown scaffolding
  stripped and cut at a word boundary (`NoteNaming`, shared). After that
  renaming is explicit. Sibling collisions get " ·2".
- **Empty means gone.** Leaving an untitled note with nothing written
  deletes it outright (metric, versions, its lone panels — a tombstone,
  so it travels). No "Untitled" litter.
- **Not a window on home.** Only the filing panel; a door on home for
  Unsorted carries the count if the user wants one, and "Add a window"
  in the editor is one tap.
- **Header order** (phone): + (add panel) furthest left, then the note,
  then sync, then the gear.

**File-in, from the editor.** A folder icon in the editor's top row
(note and to-do editors, both platforms; tinted when the note is loose in
Unsorted) — nothing on the page itself, since a chip under the title was
bulky (Jim). Tapping it opens the same picker as "Add a window", titled
"File in…", whose first line names where the note is now, listing the
record's tree with the **three
most recently used destinations first** (device-local ledger) and a
**"New drawer" field**: type a name, tap where it goes, and the drawer is
made and the note filed there in one flow. Picking runs the one move
(`FileNoteUseCase` on the phone, `CabinetOps.moveNoteToDrawer` on the
desktop — the same call the drop onto a door makes): a `drawerUid` edit,
the filing panel following the note, every window staying put. Same
record only; a move into or out of a room stays the drag's job (§11).

**The one-time transition** (`RepairCabinetsUseCase.liftLegacyDefaults`,
`CabinetOps.liftLegacyDefaults`), once per device behind a marker, never
a standing rule (a standing rule would lift a note deliberately filed
there later):

1. Every note at the root of a legacy default cabinet (home's fixed uid,
   each room's derived uid) is filed at home — `drawerUid` cleared.
   Deterministic across devices on purpose: panels are device-local, so
   a rule that looked at panels would diverge; this one looks only at
   filing, and both devices write the same value.
2. Its auto-placed filing panel on the cabinet surface is removed; the
   home window it always had is now the filing panel, and home placement
   supplies one where it is missing.
3. A legacy cabinet left with **no child drawers** was only ever forced on
   the user: it is tombstoned and its doors removed — the one exception
   to "doors are never auto-removed". A legacy cabinet the user built
   drawers inside survives as an ordinary cabinet named "Standing notes",
   to rename or fold at leisure.

Rooms follow the same rules with their own Unsorted. A vault imported *as
a room* becomes one cabinet named after the vault, not a forced default.

**Sequencing note.** Both platforms must carry v3.3 before either runs it
against a shared folder: an old build's repair files unfiled notes back
into the default cabinet, which a new build then lifts again, until both
are updated.

---

## Next, once this is built: search

The first thing both personas will reach for after the switch is search —
across cabinets first (note names, drawer names, note text), and at that
point across the whole record (quick notes, log, tags) since the same index
serves all of it. It is deliberately not in this spec; it gets its own once
the cabinet exists to search. The uid groundwork of §11a is also what a
search result needs to open the right thing.

---

## As built (2026-09-08)

Steps 1 and 2 of §14 shipped together. Where the build departed from the
text above:

- **No `:tree-android` module and no `children()` on `LocalTree`.** The
  drawer's own files are listed directly per platform (`DocumentFile` on
  the phone in `HomeViewModel.listDrawerFiles`, `java.io.File` on the
  desktop in `CabinetFiles`), one listing per drawer visit. The shared
  piece is `CabinetPaths` in `:core-sync`, so the projection writer, the
  listing and the importer resolve the same folder for the same drawer.
- **Filing repair, not a migration.** `MIGRATION_36_37` only creates the
  `drawers` table and `panels.drawerUid`. `RepairCabinetsUseCase` (phone,
  at startup before the archive invariant and after every ingest) and
  `CabinetOps.ensure` (desktop, on every revision) do the data work:
  default cabinet with the derived uid, file every unfiled note, filing
  panels, doors scoped to what was created or arrived.
- **Ownership:** `RoomSyncSupport.roomOwned` decides filed notes by their
  drawer first; `RoomScope.filterRecord` adds notes whose row-level
  `drawerUid` twin is in the room's drawers, and `scopeSkeleton` emits it.
- **Moves.** Drag a note panel onto a drawer door to file it there (phone
  and desktop edit mode); drag a drawer door onto another to re-parent.
  Cross-record moves via drag are refused on the desktop and, on the phone,
  remove the source record's windows as §11 says. A "Move to room…" menu
  action was not built — the drop does it.
- **Import.** Both platforms, two doors: inside a cabinet or drawer the
  add chooser offers "Import a folder of notes here" (make the cabinet,
  enter it, import into it — the smooth path, 2026-09-10); Settings keeps
  "Import a folder of notes…" for a fresh cabinet or room (2026-09-09:
  moved off the home add menu — a vault import is not adding a panel). Phone: one-shot folder pick →
  confirm with counts and destination (new cabinet / new room) → progress
  dialog; runs in `VaultImporter`'s own scope so leaving the screen never
  abandons it. Desktop: same, into a new cabinet of the record you are on
  (no "as a room" on the desktop; rooms there are folders the Rooms screen
  creates). Non-note files are copied only when the record folder is
  chosen; the count of files not copied is reported.
- **Classic view** (2026-09-09) is a file-manager list: columns Name /
  Kind / Modified / Opened / Size under a clickable sort header (sort chips
  when narrower than 560dp), drawers first, then the chosen attribute.
  "Modified" is a note's latest version, a drawer's own row, a file's mtime;
  "Opened" is a device-local ledger (`OpenedLedger`, phone DataStore /
  desktop Prefs — never in the record); "Size" is a note's text length, a
  file's bytes, a drawer's item count. The list ⇄ grid choice and the sort
  are ONE device preference: the last view chosen is the view every drawer
  opens in until switched (phone `SettingsDataStore.cabinetListView`,
  desktop `Prefs.cabinetListView`). Page dots are spatial-only.
- **Deferred as planned:** FILE panels, per-drawer layout JSON, cross-record
  windows, inline images, wikilinks, version thinning. Also deferred: hiding
  filed notes from the Manage/metric-picker lists (they appear as ordinary
  standing notes there).
- **Search** remains the next item.

## As built (2026-09-16): search, the row menu, recents, open aside

- **Search within a cabinet** — the breadcrumb's magnifier (phone and
  desktop) opens a field under it; the surface becomes the results for
  everything under the drawer you stand in: **name matches first**
  (drawers, notes, this drawer's files; exact, then prefix, then contains),
  **text matches below** (notes whose current text holds every term, newest
  edit first, with the passage). Shared engine `CabinetSearch` and views
  `CabinetSearchField` / `CabinetSearchResults` in `:ui-core/cabinet`; the
  phone reads note text with one bulk query (`MetricEntryDao.getLatestForMetrics`),
  the desktop from the entries index. Files searched are the current
  drawer's own listing only. Nothing typed shows **recently opened notes**.
- **Recent notes** — also behind the gear on both home headers ("Recent
  notes"), from the Opened ledger, device-local. Not a button of its own.
- **The row menu** — long-press (phone) / right-click (desktop) on a row of
  the classic list or a search hit: Open, Rename…, Move to…, Delete (drawer:
  gone at once when empty, asked when not; note: rename + file-in picker;
  file: delete — the desktop moves it to `<cabinet>/.trash/<timestamp>/`
  per §8, the phone deletes through SAF, which has no trash). Desktop gains
  `CabinetOps.moveDrawer` / `renameNote`. Spatial-view panels keep their
  gesture contract (hold / right-click = arrange).
- **Middle-click opens aside** (desktop): a note or door panel, a list row
  or a search hit opens in a NEW workspace tab at the end of the strip
  without leaving the current one (`openAside`, App.kt). Routed as
  `PanelGestureEvent.AltOpen` through the injected `LocalAltOpen`, so the
  shared panels carry no desktop parameter; touch never produces it.


## 17. The house model (v4, 2026-09-22) — cabinets house, rooms separate

**Status:** APPROVED by Jim 2026-09-22 after a design thread; UNBUILT.
This section supersedes the *words* "cabinet" and "drawer" as levels of
nesting (§3) and the note-only scope of filing (§3, §10). Rows, uids,
paths, ownership and the archive invariant are unchanged.

### 17.1 The problem

Home gets dense. The user needs to move things into containers to
organise, without changing whose data it is. Rooms are the wrong tool
for that: putting a metric inside a room claims it and its history into
the room's folder, hides it from the general log, and adds a sync
surface. Cabinets already do the right thing — for notes only — and the
cabinet/drawer split in the rows had become "a level of nesting at best,
confusion at worst".

### 17.2 Four words, three concepts

- **Room** is the ONLY data separation: a different record — its own
  file, folder, journal, log, audience and sessions. Personal or shared;
  sharing is a property of a room, not its definition. Unchanged.
- **Cabinet** is how a thing is HOUSED within a record. Housing is one
  field on the metric row (today's `drawerUid` in config, via `Filing`)
  plus small cabinet rows (today's `drawers` table: uid, name,
  parentUid, roomUid). A cabinet is NOT a boundary: same record, same
  log, same owner. **Cabinets nest** — a child row is simply a cabinet
  inside a cabinet; the chooser inside a cabinet says "New cabinet".
  **Every metric type can be housed**, not just NOTE/TODO.
- **Drawer** is the compound panel, renamed — it slides open. Nothing
  else about compounds changes. A drawer is not a navigable space and
  never houses anything.
- **Folder** is reserved for the generic and file-system sense ("import
  a folder of notes", "the room's folder"). Never an in-app level.

Tags remain the analytic grouping. *Rooms separate, cabinets house, tags
classify.*

### 17.3 Housing versus arrangement

Two things that both used to answer to "layout" are distinct:

- **Housing** — which cabinet a thing is in, and the cabinet tree itself —
  is a RECORD FACT, like a metric's name. It travels in the metric row
  through the journal, always, on every device and for every participant
  of the room the cabinet stands in. It drives the folder layout on disk
  (`cabinets/<cabinet>/…/<name>.md`, and housed metrics' export
  projections under the same path) and the scope of search, as a
  surplus. Analysis may read it later as a grouping.
- **Arrangement** — where panels sit, pages, sizes, which doors are out —
  is LAYOUT. The follow-layouts toggle governs it and nothing else.

Consequence: the toggle never decides whether a thing is in a cabinet,
only whether this device shows it *where the other device put its
panel*. Follow on: the adopted layout carries the panel into the cabinet
and off home, as it did there. Follow off: the thing is still housed in
the cabinet, its projection still lands under the cabinet's folder,
search still finds it there, and this device's own home panel of it is
a derived **window** (§3) — the user chose to keep their own arrangement.

**Repairs only add.** The cabinet repair places a housed thing's panel
inside its cabinet if one is missing, so every cabinet interior is
complete on every device. It NEVER removes a panel elsewhere: with follow
on the adopted layout already moved it; with follow off, removing it
would impose the other device's arrangement, which is exactly what "off"
means not to do.

### 17.4 Ownership (unchanged rule, stated for everything)

A thing housed in a cabinet belongs to the record its cabinet stands in
(`RoomSyncSupport.roomOwned` decides housed metrics by their cabinet
first; it is already type-agnostic). A plain panel of it inside a room
is a window. Things on the floor — no cabinet — keep the any-panel-in-a-
room rule. "Put it in a room" therefore always means the row moved,
never that a panel happened to land there.

### 17.5 Gestures and choosers

- **Drop on a cabinet door** = house it there. Same record: silent; the
  filing panel travels (first free slot), windows stay. Cross-record: the
  informed `AddToRoomDialog`, landing in the chosen cabinet on Move.
  Anywhere on the door's FACE is the drop (its footprint less a 20 %
  rim; `GridEdit.DOOR_FACE_MARGIN`); only a brush past its rim bumps the
  door aside. The compound centre rule (0.3 of a cell) stays for
  compounds, where a merge must be deliberate — on a 36 dp row it was an
  11 dp target, and the door drop mostly displaced the door instead
  (2026-09-23).
- **Drop on a room door** = the informed dialog, as today.
- **Drop on a drawer** = compound merge, as today.
- **Displacement inside a cabinet** counts ONE surface, ONE page — the
  cabinet's own panels — never home's or another cabinet's. It counted
  every top-level panel on that page number across every surface, so a
  bump inside a cabinet landed below everything on home and each filing
  went below that; a one-time pull-up per device closes the empty rows
  that left (`RepairCabinetsUseCase` step 1b, `CabinetOps.closeDrawerGaps`).
- **Add chooser**, in this order (Jim, 2026-09-23): New metric, New
  standing note, New to-do list, New reminder, New alarm, New drawer (an
  EMPTY compound — `DrawerPanel`'s flag keeps it a drawer while it holds
  nothing or one thing), New cabinet, New room, New window, New spacer,
  "Refile items here" (the housing row moves to the surface you stand on
  — a cabinet, a room's home, home; plain, because the stakes are low;
  into a room from outside it is the informed dialog), "Import a folder
  of notes here" (into this cabinet, or a new cabinet on this surface).
  Every entry on every surface. A window onto a cabinet IS its door: "New window" lists
  the record's cabinets alongside metrics and notes, and there is no
  separate "Door to an existing cabinet" entry. Windows carry a subtle
  mark; cross-record windows keep the hard-cut corners.
- **Row menu "Move to…"** works for housed metrics as it does for notes.

### 17.6 Home as a cabinet

Home is the top of the tree (§16), so it gets the cabinet's two views
without clutter: a **search** button on the home header (the useful one),
and **"View home as a list"** behind the gear beside "Recent notes". Both
reuse `CabinetSearchView` / `DrawerListView` with home as the root. Nothing
else is added to home.

### 17.7 What changes in code

- Remove the `isNoteLike` guards on housing: `RepairCabinetsUseCase`,
  `FileNoteUseCase`, `HomeViewModel.dropPanelOnDrawer` /
  `moveNoteToDrawer` / `searchEntries`, `CreateMetricViewModel` (a metric
  made inside a cabinet is housed there); desktop `CabinetOps` likewise.
- Housed metrics' export projections move under the cabinet path
  (regenerated, manifest-pruned — no migration).
- Wording: child rows read "cabinet" (no "drawer" in the storage tree);
  the compound panel reads "drawer". No sweep of the words users like.
- Home header search; gear "View home as a list".
- Rows, migrations, merge identities, on-disk root names: none.

### 17.8 Unsorted stays (Jim, 2026-09-22)

Unsorted is still hugely useful and §16's "filed at home by default" is
adjusted: **a note is Unsorted until it is put in a cabinet.** A note made
on a floor — home or a room's home, from the add chooser or the compose
button — goes where "New notes go to" says, and that setting defaults to
Unsorted; **Home is a valid destination, but a choice** (the setting, the
File-in chip, Move to…), never the default. A room's floor always means
the room's Unsorted. The note's floor panel is then a window and the
repair supplies its filing panel in Unsorted, which still has no door
unasked. Metrics of other types made on a floor simply live on the floor.

### 17.9 As built (2026-09-22, both platforms, uncommitted)

- Housing generalised: `RepairCabinetsUseCase` rule 1, `FileNoteUseCase`
  (label, fileAt, move), `HomeViewModel` (moveNoteToDrawer,
  dropPanelOnDrawer, searchEntries, drawerContents, isFilingPanel,
  drawerDoorInfos), `CreateMetricViewModel` (housed where made; floor
  notes per §17.8); desktop `CabinetOps` (searchEntries, drawerContents,
  fileAt, ensure, new `housePanelInDrawer`), `HomeAdapter.drawerDoorInfo`,
  the desktop save path.
- `dropPanelOnDrawer` takes the door panel id; a drop into a ROOM's
  cabinet from outside it opens `AddToRoomDialog` with
  `AddToRoomRequest.drawerUid`, and Move houses the metric there. The
  desktop store is one record, so its drop is always same-record.
- Home search: phone `HomeViewModel.searchHomeEntries`, desktop
  `CabinetOps.searchHomeEntries`; magnifier on the phone header and the
  desktop strip (`openSearch`). "View home as a list" behind the gear:
  `SettingsDataStore.homeListView` / `Prefs.homeListView`.
- Search hits and list rows for metrics carry keys `metric:<id|uid>`
  (kind PANEL); Open goes to the data view, the row menu offers Rename
  and Move to….
- Backup: housed metrics' `exportAsFile` projections land under their
  cabinet path (`cabinetTargetOf`), pruned by the manifest as notes are.
- Wording: the storage tree reads "cabinet" at every level; the compound
  panel reads "drawer" (Drawer, "Make a drawer of them"). Row names in
  code (`drawers`, `drawerUid`, `DrawerListView`) are unchanged on purpose.

### 17.9a As built (2026-11-06) — doors here, the drop asks, traces

- **"Something you have"** in the add chooser (was New window): cabinets,
  rooms, metrics and notes you already have; those housed here with no
  panel or door yet come first, the rest below as another window. One pick,
  a real door or panel (`addDoor` / `addRoomDoor` / `PanelOps.addDoorPanel`
  / `addDoorForRoom`). §17.5's "no separate door entry" stands: a window
  onto a cabinet IS its door.
- **Drop on a cabinet door ASKS** — Move in (the drop as it was; it says the
  thing will show there, not here) or Make a drawer (door and thing in one
  drawer where the door stood). A drawer holding a cabinet door offers
  "Into the drawer". Supersedes "same record: silent" above
  (`HomeViewModel.DrawerDropAsk`, desktop `DrawerDropAsk`).
- **The last door off an EMPTY cabinet ASKS** — "Remove door" (the cabinet
  stays in the record, out of view) or "Delete cabinet" (the row goes, as
  the row menu does). Empty means NOTHING in it or below: no metric filed
  there (archived included — "bring back" needs its cabinet), no child
  cabinet, no panel on its surfaces at all (a widget, an app tile, a room
  door, a drawer count); and no door anywhere else — otherwise the door
  simply goes and nothing is asked (`DrawerAdminUseCase.isEmptyTrace`,
  `CabinetOps.emptyCabinetBehind`). The removal's undo revives a deleted
  cabinet with its door. Unsorted never. Never silent: a deletion always
  confirms (Jim, 2026-11-07).
- **"Something you have"** is the add chooser's one entry for what exists
  (a door or window to a cabinet, room, metric or note); its picker opens on
  **"Here, no panel yet"** — whatever is housed on this surface with no
  panel or door on it — then "Another window" by place and kind, folding
  past 14 rows (`ExistingItemPicker`). Never one option per item.
- **Removing a panel never archives and never asks** (Jim, 2026-11-07):
  the thing stays housed where it is with NO PANEL — a state of its own,
  listed under the gear's **"No panel here"** (tap opens, + puts it back,
  the box archives). A device-local mark keeps the two repairs
  (RepairArchiveInvariant, the filing-panel supply) from putting a panel
  back; it lifts when a panel for the thing exists again. App tiles alone
  are archived quietly on removal.
- **List view is remembered per cabinet** (§8's "one toggle" is now the
  fallback for a cabinet never toggled).
- The cabinet bar carries only cabinet-level things (name chain, search
  here, grid ⇄ list, ⋮), styled as the record-wide header's icon group
  (same size, tint, nudge and pill over a picture); no Back, no Home.
- **A cabinet shows the background picture of the place it is housed in**
  — the main record's or its room's (`BackgroundFormat`: a write-once
  `background-<stamp>-<writer>.<ext>` at the root of that place's folder,
  synced; rooms are separate and never show home's). Cabinets have no
  picture of their own: no folder, no file.
- **Unsorted is reached, never made, from the gear** ("Unsorted notes" on
  home; the room header's ⋮ for a room's) — the entry exists only while
  the cabinet does.

### 17.10 Rejected along the way (do not re-propose)

Sweeping cabinet/drawer → "folder"; softening rooms into folders; the
cabinet as a data boundary ("reinventing rooms"); a layout-only "drawer"
space; "windows never inside a cabinet"; a residue rule removing former
filing panels on other devices; keeping a cabinet/drawer split in the rows.
