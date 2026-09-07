# eumeter — filing cabinet specification

> **Status:** DRAFT v3.1 2026-09-08 — direction agreed in conversation; §15
> defaults await Jim's sign-off before build. Supersedes the Obsidian
> section of [SYNC_AND_INTERFACES.md](SYNC_AND_INTERFACES.md).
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
- A **cabinet** is a top-level file system of a record. The general record
  has cabinets; every room has its own. A record may hold several (one per
  imported vault, say); the first one is created for the user and holds all
  their existing standing notes.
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
drawers: uid, name, parentUid (null = this is a cabinet), roomUid (only on
         cabinets; null = general record), updatedAt, writerId, deletedAt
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
from where its panels sit (a super-room panel being a window that keeps the
metric general). For filed notes, **the drawer decides**: a note's room is
its cabinet's `roomUid`. Placement is made to agree rather than compete:
placing a note panel inside room R files the note in R's default cabinet
(ownership follows placement, as today, and filing follows ownership);
filing a note into R's cabinet from the cabinet screen re-homes any panel
of it into R. Non-note metrics keep today's placement rule untouched.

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

**The archive invariant, amended.** "Archived ⇔ no home panel" guaranteed
nothing becomes unreachable. A filed note is reachable through its drawer,
so for NOTE/TODO the rule becomes **archived ⇔ not filed**:
`RepairArchiveInvariantUseCase` never auto-places filed notes; archiving a
note clears `drawerUid`; "bring back" re-files it in its last drawer (kept
as `lastDrawerUid` in config) or the default cabinet if that drawer is gone.
Deleting a drawer that still holds notes asks, then archives them.
Non-note metrics keep today's rule.

## 4. On-disk layout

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

One shared implementation in `:ui-core` (`ui-core/.../cabinet/`), fed a
`CabinetSource` by each platform as the log engine is fed a `LogSource`.
A drawer's contents are the union of **notes whose `drawerUid` is this
drawer** and **child drawers** (both from the record) and **non-note
files in its directory** (from the tree).

**Entry points.** Phone: `Screen.Cabinet` route (`cabinet/{drawerUid}`) in
`Screen.kt` + `EumeterNavHost.kt`, from the Home corner menu. Desktop:
`Tab.CABINET` in `App.kt`'s `Tab` enum + the visible-rail list + the
`when (tab)` dispatch. Inside a room, the screen shows that room's
cabinets. Desktop's "Standing notes" tab becomes the cabinet's classic view
filtered to notes.

**Cabinet chooser.** One cabinet opens directly; several show a row of
cabinet tiles at the top with "New cabinet" and "Import…".

**Two views, one toggle, remembered per device.**

- *Spatial (default)* — `PanelGridLayout` with drawers and notes as items.
  A drawer is a distinct tile (closed-drawer motif, name, count) that opens
  in place; a breadcrumb sits above the grid; Back pops one level. A note
  tile *is* `NotePanelContent`, so a drawer reads like a home page of
  notes. Tap opens the real editor by metric id.
- *Classic* — name / modified / size, sort by any, drawers first.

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

- **v1: deterministic auto-pack.** Drawers first, then notes, then other
  files, each by name; drawers 2×2, notes 2×2 with preview, others 2×1.
- **v2: `<drawer>/.eumeter-drawer.json`** — `{ version, items: [{uid | name,
  col, row, colSpan, rowSpan}] }` (uid for notes and drawers, name for
  files), written only when the user drags; travels with the drawer.
  Concurrent drags give a `.conflict-N` copy of a tiny file; the viewer
  takes the newer and offers "restore other device's arrangement".

## 10. Panels

**Notes need no new panel kind.** A pinned note is a NOTE/TODO panel on a
filed metric — the existing panel, editor, autosave and version graph. The
panel references the metric (id locally, uid in the export), never a path,
so **moving a note between drawers or cabinets never touches its panel**;
pinning before or after moving is the same thing.

**One new kind: DRAWER**, patterned on door panels (no metric, pointer in
`displayConfig`): `{ "drawerUid": "<uid>", "panelName": … }`.
`PanelInputType` gains `DRAWER`; `PanelAdapters.kt` / `HomeAdapter.kt` map
it field-for-field. Tap opens the cabinet screen at that drawer, pushing
onto the cabinet's breadcrumb, never onto `ActiveRoomStore`. A renamed or
re-parented drawer keeps its panel. A *deleted* drawer's panel shows "no
longer in the cabinet" with Remove; never auto-removed (the door rule).
Repairs that place or create panels treat DRAWER like doors. A DRAWER
panel in a room may only point into that room's cabinets.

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

- The note's home panels move with it: a general-home panel is removed and
  the note auto-placed on the room's interior (or the reverse). A note
  cannot appear on two records' surfaces, because a record is the sole
  holder of its content. (A "window into a room" panel — the inverse of
  today's super-room window — is a possible later extension and needs its
  own sign-off; not assumed here.)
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
| 1. Filing | `drawers` table (DB migration, export/ingest, merge identity); `drawerUid` on NOTE/TODO config; default cabinets with derived uids; ownership from drawer in `roomOwned` + placement agreement; projection writer relocated with manifest-only pruner; `standing-notes/` retired; archive invariant amended; desktop reads the new rows | invisible to a light user except the folder move |
| 2. The cabinet | `:tree-android`, `children()` on `LocalTree`, cabinet screen (both views, both platforms), non-note preview + open externally, hidden-file rule, actions incl. move to room, DRAWER panel, importer (cabinet / room / top-level drawers as rooms) with size guidance, make room from drawer, desktop watch + digest names | **the switch from Obsidian is complete here** |
| 3. Growth | version thinning, `.eumeter-drawer.json` hand layout, inline images, wikilink resolution by name, text-only "export for Obsidian" | |
| Deferred | outside-edit ingestion (two-way editing), backlinks/graph + `note_links` index, window-into-room panels, remote servers in-app, health/other-app integrations, generic FILE panel | explicitly later |

## 15. Decisions — defaults for sign-off

| # | Decision | Default |
|---|---|---|
| 1 | Notes vs files | one kind: every NOTE/TODO metric is filed; the `.md` is a projection, never read back |
| 2 | Outside edits | unsupported; projections regenerate; Settings says so in one line |
| 3 | Drawers | synced entities (`drawers` table, cabinet = parentless drawer); notes carry `drawerUid`; paths derived |
| 4 | References | uids only — note, drawer, room; no stored paths anywhere |
| 5 | Ownership | a note's record is its drawer's record; placing inside a room files the note there; filing into a room re-homes its panels |
| 6 | Layout | `cabinets/<name>/` per record; default cabinet "Standing notes" with a fixed uid; rooms get `rooms/<r>/cabinets/`; `standing-notes/` retired |
| 7 | Import destination | a meaning, not a size: cabinet in home (default) / a room / top-level drawers as rooms |
| 8 | Size rule | soft ceiling 16 MB of note text per record (recommend a split), hard 64 MB (require one); user decides, importer informs |
| 9 | Import | one-time copy; `.md` → note (verbatim text, `tags:` seeds tags), dirs → drawers, other files copied, dot-dirs skipped; re-run safe |
| 10 | Foreign folders | never linked; no new permissions |
| 11 | Archive invariant for notes | archived ⇔ not filed; repair never auto-places filed notes |
| 12 | Cross-record moves | ownership change under the scope guard; panels follow into the destination; shared-room moves are labelled as sharing |
| 13 | Panels | NOTE panels are the note panels; one new DRAWER kind referencing `drawerUid` |
| 14 | Default view | spatial; toggle remembered per device; v1 auto-pack, v2 per-drawer JSON |
| 15 | Version thinning | step 3, rule as §12; not assumed by the import |

---

## Next, once this is built: search

The first thing both personas will reach for after the switch is search —
across cabinets first (note names, drawer names, note text), and at that
point across the whole record (quick notes, log, tags) since the same index
serves all of it. It is deliberately not in this spec; it gets its own once
the cabinet exists to search. The uid groundwork of §11a is also what a
search result needs to open the right thing.
