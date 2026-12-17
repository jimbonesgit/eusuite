# eufiles and eumeter's folder: what eufiles may do, and what it asks eumeter

2026-11-18. Jim: eufiles must be able to manage eumeter's things too, all
the way up to deleting whole rooms, with every deletion confirmed. It has to
work alongside eumeter, not against it.

eufiles never deletes, renames or moves eumeter's things as files. It works
out what each thing is, deletes the person's own files the normal way, and
**asks eumeter** to delete a note, a cabinet or a room. eumeter shows its own
confirmation and does the deletion itself: tombstones that travel to the other
devices, and the room's record closed properly. If a room's folder were
deleted behind eumeter's back, its record would break on every device.

Code: `ui-core/.../files/core/RecordParts.kt` (what a path is),
`RecordRefs.kt` (path → uid), `EumeterAsks.kt` (op names, shared with
eumeter because ui-core is compiled into eumeter),
`filesmanager/RecordRoles.kt` (the UI glue).

## 1. What a path in eumeter's folder is (RecordParts)

| Path | Part | Delete |
|---|---|---|
| `""` (the folder) | FOLDER_ITSELF | never |
| `data.json`, `data.*`, `revoked.json`, `*.jsonl`, `*.tmp`, `*.conflict*`, any dot-name, `journal/**` | RECORD | never |
| `rooms/` | ROOMS | never |
| `rooms/<room>/` | ROOM | **ask eumeter** (`delete-room`) |
| `rooms/<room>/data.json`, `…/journal/**` | RECORD | never |
| `rooms/<room>/<anything else, not cabinets>` | ROOM_PART | never |
| `cabinets/` (main or room) | CABINETS | never |
| `cabinets/**/` (folder) | CABINET | **ask eumeter** (`delete-cabinet`) |
| `cabinets/**/*.md` | NOTE_COPY | **ask eumeter** (`delete-note`) |
| `cabinets/**/<other file>` | CABINET_FILE | as a file, after a confirmation that names the cabinet |
| `quick-notes/`, `standing-notes/`, `exports/`, `sessions/` | COPIES | never (eumeter writes them again) |
| `audio/**` | RECORDINGS | never (listed in the record) |
| `eufiles/**` | EUFILES | never (eufiles' Recover manages its backups) |
| `eusuite/`, `phone-use/`, `messages/`, other family app names | FAMILY | never |
| anything else | USER | as a file; the confirmation says eusync carries the deletion |

Rules that apply to all of these:

- Rename and Cut follow the same rule as delete: only RAW parts can be renamed or moved.
- Copying something out of eumeter's folder is always allowed.
- Nothing can be made or pasted inside eumeter's machinery. The top of the folder, USER folders and cabinet folders take new things.
- For a "never" part, the Delete action is still shown (never hidden). It opens a dialog that says why the thing stays and where to do it instead.

## 2. From file to uid (RecordRefs)

- **Note.** The copy carries no uid. eufiles finds the drawer by walking the
  folder names down the scope's `drawers` table. A folder name is
  `segment(name)`, or `segment(name)-<uid8>` when two drawers clash. eufiles
  then takes the live NOTE/TODO rows from the scope's `metrics` table (not
  archived, not deleted, `drawerUid` = that drawer, null at the top). It
  matches the file name with eumeter's own naming rule
  (`BackupUseCase.projectionFilename`): `<name>.md`, or `<name>-<uid8>.md`.
  **If the name is ambiguous there is no answer, so nothing is offered.** A
  delete is never aimed at a guess.
- **Room.** The single live row of the `rooms` table in `rooms/<folder>/data.json`.
- **Cabinet.** The drawer the folder path walks to.
- eufiles streams these tables out of data.json (`JsonScan`), applies the
  journals' newer rows (a change is there first) and caches them until either
  changes. It never loads the whole record.
- **What eumeter deleted is not listed** (2026-12-17): a deleted room's folder
  (eumeter keeps it for Deleted rooms, and its own row still reads as live),
  a deleted or archived note's old copy, a gone cabinet's folder holding only
  such copies. They are on the disk, so "Show hidden files" shows them.

## 3. The ops (eumeter must add these)

Status 2026-11-18: built on eumeter's side. Phone: `EumeterOffers` lists
them, `MainActivity` checks `do=delete` before the open path and shows the
confirmation, `app/…/family/FamilyDeletes.kt` finds and deletes. Computer:
`FamilyDoor` offers and answers them, `App.kt` confirms and deletes, and
`--link=` is accepted at start-up.

**Since 2026-12-17 these three are the older form of one ask.** Both devices
turn them into the record navigator's `delete` (`FamilyDeleteAsk.asRecordAsk`,
§5.1), so there is one prompt and one way of deleting; eufiles itself sends
only that one now.

eufiles asks only for ops that eumeter lists in its `hello` offers. An older
eumeter is never asked, and the actions just aren't offered.

| op | args | meaning |
|---|---|---|
| `delete-note` | `note` (uid), `room` (room uid, `""` = main record), `name` | delete that standing note or to-do |
| `delete-room` | `room` (uid), `name` | delete the room; for a room shared *with* you, leave it |
| `delete-cabinet` | `cabinet` (drawer uid), `room`, `name` | delete the cabinet or drawer, following eumeter's own rule for what it holds |
| `open` (exists already) | `link` = `eu://eumeter/note/<uid>` | open the note in its editor ("Edit in eumeter") |

Every ask also carries `from: "eufiles"`. That field is for information only
and is never trusted.

**What eumeter must do for every delete op:**

1. Come forward.
2. Find the thing by uid.
3. Show its own confirmation, worded as it would word it. For a room, that means the room's whole record.
4. Only on the person's yes, delete it exactly as its own Delete does.

It must never act without that confirmation. `name` is only a fallback label:
eumeter shows its own name for the thing.

### Computer: the family socket (`$XDG_RUNTIME_DIR/eu/eumeter.sock`, FamilyDoor)

- Add `"delete-note"`, `"delete-room"`, `"delete-cabinet"` to the socket's `offers`.
- Request: `{"op":"delete-room","room":"<uid>","name":"Band","from":"eufiles"}`.
- Reply **at once**, because asks time out after 3 s:
  - `{"ok":true}` means the confirmation is now showing.
  - `{"ok":false,"error":"not-found"}` means there is no such live thing.
  - `{"ok":false,"error":"busy"}` means eumeter can't show it now.
  - Any other `error` is shown as is.
- The outcome is not reported back. eufiles' listing follows the record: it
  looks at the sizes and times of data.json and the journals every two
  seconds while one of eumeter's places is open, so the row goes after a yes
  and stays after a no, with nothing pressed.
- **2026-12-17, the answer was wrong at every ask.** `App.kt` ended both
  handlers with `find()?.let { show(it); null } ?: "not-found"`: the null that
  meant "asking" fell through, so eumeter put its prompt up and told eufiles
  it had no such thing. One place answers now (`FamilyAsking.answer`), and
  `FamilyAskingTest` holds the real door, the real plan and eufiles' own
  reading of a made-up record together.
- "not-found" is said only when no record on this computer holds the thing
  (the named one, then the main one, then each room's; a room known only by
  its folder is found there). eufiles then reads the record again: gone means
  the row goes, with no error; still there means it says so.
- `open` must return `{"ok":false,"error":"not-found"}` when the uid isn't
  found. Today's FamilyDoor already does this.
- Optional: accept `--link=eu://eumeter/…` at start-up, so "Edit in eumeter"
  can start eumeter when it isn't running. Today eufiles says "eumeter isn't
  running — open it, then try again".

### Phone: the seam advertises, a link carries the ask

- `EumeterOffers.offers()` adds `"delete-note"`, `"delete-room"`, `"delete-cabinet"`.
  This is the capability check eufiles makes with `EuSeam.hello`.
- eufiles then starts eumeter's activity with an explicit VIEW intent sent to
  `com.eumeter.app` (`EuSeam.open`). eufiles is in front, so this start is
  allowed. A content provider can't open a window from the background, which
  is why the ask goes as a link and not as a seam call:
  - `eu://eumeter/note/<uid>?label=<name>&do=delete&from=eufiles&room=<roomUid>`
  - `eu://eumeter/room/<uid>?label=<name>&do=delete&from=eufiles`
  - `eu://eumeter/cabinet/<uid>?label=<name>&do=delete&from=eufiles&room=<roomUid>`
- `MainActivity`'s family-link handler must check `params["do"] == "delete"`
  **before** today's open-the-note path, then show the confirmation from
  "What eumeter must do". The `eu://eumeter` filter isn't BROWSABLE, but any
  app on the phone could still send this link. The confirmation is what makes
  that safe, and it must never be skipped.
- An eumeter without this change would read the link as "open". That is why
  eufiles checks `offers` first.
- "Edit in eumeter" sends the plain `eu://eumeter/note/<uid>`, which works today.
  A note in a room the phone doesn't hold opens nothing, so eumeter could say so.

## 4. In eufiles (the files view)

Since 2026-11-20 this is the *raw* view, one quiet step behind the record
navigator (§5: its ⋮ › Files). eufiles' home no longer lists "Cabinets" and
each room as folders; it has one row, **eumeter › Your record**.

- **Notes.** In eumeter's cabinet view, and when browsing eumeter's folder as files, a note copy offers:
  - **Edit in eumeter**, from the menu and from a pencil on its row;
  - **Delete in eumeter…**, which explains, then sends the ask.
- **Room or cabinet folders.** The folder's ⋮ menu offers **Delete in eumeter…** for the folder itself.
- **Notes at the top of a cabinets view.** Notes filed at home now show at the top of a cabinets view.
- **Mixed selection.** The person's own files go to the trash and eumeter's
  things go in one ask. Where one of them can't be asked about, a dialog says
  so and offers to delete the rest.

### 4.1 Deleting is gentle (2026-12-17)

Jim: "it jumps to full completely wipe delete, but we normally prefer
archiving and tombstones … can ask if users want true delete or like archiving
tombstone styl". One press asks at most one question.

- **A file or folder** goes to the trash at once, with Undo and no question
  (`filesmanager/GentleDelete.kt`, every door: key, menu, selection, the
  tracked folder's page, Duplicates, Replace). Computer: the home trash, or
  the drive's own (`DeskTrash`), both listed and restored in eufiles' Trash.
  Phone: eufiles' trash on each storage volume; for a folder reached through
  Android's picker, a copy in eufiles' own storage (`CopiedTrash`), made
  before the original goes.
- **Delete for good** is an entry of its own (Shift+Delete) and always asks.
  Where no trash can keep a thing, the ordinary delete says so and asks too.
  It never quietly becomes a wipe.
- **eumeter's things**: eufiles asks nothing; eumeter's one prompt has Archive
  and, beside it, Delete for good (§5.1).

## 5. The record navigator (2026-11-20)

Jim: "we want to navigate whole record, anything in it … why are cabinets
just as cabinets yet rooms are each room separately, and the cabinet top
layer has the notes that are on home … stuff is just lying about where it
is … long press on things to edit/move/delete, like old dead rooms with no
doors … let me delete them and clean up my record in this navigator."

The cause: eufiles showed eumeter's *folder*, where only notes have files
(the readable copies), and home-filed notes are projected at
`cabinets/<note>.md` because home is the top of the cabinet tree. So the
file layout misrepresented the house model, and every metric, entry and
room interior was invisible.

eufiles now shows the **record**, read the way eumeter reads it (house
model: rooms separate, cabinets house, home is the top, Unsorted is a
cabinet, a tile is where a thing is shown).

```
eumeter
  Home        things housed at home (no cabinet) — every kind, with its icon
  Cabinets    the record's cabinets, nested (cabinet › drawer › …)
  Unsorted
  Rooms       each room → its Home, Cabinets, Unsorted, Rooms (rooms nest)
  Tidy up     Archived · Removed tiles (30 days) · No tile anywhere ·
              Rooms with no door (archived, forgotten, a folder left behind) ·
              Empty cabinets · Leftovers (old "Standing notes" cabinets,
              untitled notes never written in, things filed in a cabinet that's gone)
```

Code: `ui-core/…/files/core/RecordScan.kt` (one streamed pass per data.json:
the small tables as text + a per-metric tally of `metricEntries` — count and
newest time — without holding that table), `RecordMap.kt` (the model; pure
`build`, cached `load`), `RecordNav.kt` (places, rows, what a selection can
do, move destinations), `RecordAsk.kt` (the ask, both sides), and the screen
`filesmanager/RecordScreen.kt`. Tests: `RecordMapTest` (fixture records only).

- **Where a thing lives.** Main record: a thing in a cabinet belongs to that
  cabinet's record (an in-record room's cabinet → that room); a thing on the
  floor whose every tile stands in one room belongs to that room (eumeter's
  roomOwned rule); otherwise the main record. A room folder's things are the
  room's. A room whose row the main record tombstoned keeps no things here:
  it is listed under Tidy up › Deleted rooms, where Restore asks eumeter for
  it back. (Its folder is where eumeter keeps what a deleted room holds.)
- **Order** (no-alphabetical rule): tiles on that surface first, by the
  newest layout's page, row, column (a tile inside a drawer takes its
  drawer's place); then the most recently changed; names only to break ties.
  Cabinets and rooms by their door's place, then recency.
- **Each row** says what it is (its kind), where it lives (in Tidy up and
  search), how many entries (versions, for notes), archived / no tile / no
  door, and when it last changed (the newer of its row's stamp and its
  newest entry).
- **Search** (the bar's magnifier) finds things, cabinets and rooms anywhere
  in the record by name, each with where it lives.
- **Acting.** A tap opens a place, or a thing in eumeter (`eu://eumeter/note/…`
  for notes and to-dos, `eu://eumeter/metric/…` otherwise). A long press
  selects (taps then add); every row has a ⋮ (and a right-click) with its
  actions; the selection bar acts on all selected with ONE eumeter
  confirmation. Actions: Open in eumeter · Rename… · Move to… · Archive ·
  Bring back from the archive · Delete in eumeter…
- **Move to** offers only the same record: Home, Unsorted, and the record's
  cabinet tree (a drawer never into itself or below itself, a cabinet stays a
  cabinet — only drawers move). The chooser says how to move into another
  room: in eumeter, by dropping the tile on the room's door — eumeter's own
  informed move, the only way content crosses between records.
- **Never done by eufiles.** Every act is an ask (§5.1). An eumeter that
  doesn't list the new ops is asked a single delete the old way (§3) where
  one fits; otherwise eufiles says to update eumeter.

### 5.1 The asks (`RecordAsk`)

| op | `items` | `to` | eumeter does (its own operation) |
|---|---|---|---|
| `rename` | exactly one | the new name | metric rename (stamped) · cabinet admin rename (doors follow) · room rename (main row + the room's own record; doors follow; the folder is never renamed) |
| `move` | things and/or drawers, one record | `home` · `unsorted` · a cabinet uid | the filing move (FileNoteUseCase / CabinetOps.moveNoteToDrawer: the filing tile follows, windows stay) · the drawer re-parent (door follows); Unsorted minted if needed |
| `archive` | things | — | the archive use case (tiles come off; device "no tile" mark lifts) |
| `unarchive` | things | — | out of the archive + a tile where it is housed (archive ⇔ no tile) |
| `delete` | any mix of things, cabinets, rooms (≤ 500) | — | **gentle first**: a thing is archived; a cabinet goes with its contents archived; a room goes to Deleted rooms (a room shared with you is left). The same prompt's **Delete for good** gives things Manage's delete instead (thing + entries tombstoned). A thing archived already can only go for good, and the prompt says so |
| `restore` | deleted rooms | — | out of Deleted rooms, with its door and everything in it |

`items` is a JSON array: `{"k":"thing|cabinet|room","u":"<uid>","r":"<room uid or empty>","n":"<name>"}`
(`r` is empty for a room). Carried as the socket op with args `items`, `to`,
`from` (computer), or `eu://eumeter/ask/<op>?items=…&to=…&from=eufiles` sent
to eumeter's package (phone). Both sides run `RecordAsk.vet`: a known op,
1–500 items, none twice; rename exactly one with a name ≤ 200; move with a
destination, no rooms, one record, no cabinet to Home, nothing into itself;
archive/unarchive things only, restore rooms only. Once done, eumeter says
what it did in one line, with Undo where it can take it back (archiving, a
room). A cabinet's own delete has no way back in eumeter: what was in it can
be brought back from the archive, the cabinet is made again by hand.

**eumeter's side.** Phone: `EumeterOffers` lists the ops;
`MainActivity` checks `RecordAsk.request(link)` before the open path, asks
`app/…/family/FamilyRecordOps.find` (which finds each item by uid, drops what
isn't there or doesn't apply, refuses a move whose destination or items are
in another record) and shows `EuConfirm` with eumeter's own words
(`RecordAsk.ask`: every name listed — 12 shown, then "and N more" — what
goes with each, how many named things are already gone, "on every device",
what Archive keeps and what Delete for good removes). Only on yes does `carryOut` run. Computer:
`FamilyDoor` offers the ops and hands them to `App.kt`, which plans them with
`desktop/…/store/FamilyRecordDesk.plan` against the right store (the main
record or the room's) and confirms the same way. Socket replies as §3
(`ok` = the confirmation is showing; `not-found`; `busy`).

## 6. Should the readable copies move? (recommendation, not done)

Home-filed notes are projected at `cabinets/<note>.md`, beside the cabinet
folders. In the files view that reads as "notes lying in the cabinets
folder". The navigator (§5) no longer depends on it, so **leave the
projection as it is for now**. If Jim wants the folder itself to read
right, the change would be: home notes at `home/<note>.md` (rooms:
`rooms/<room>/home/…`), cabinets unchanged. It is not a local change:

- both apps' projection writers (phone BackupUseCase projection,
  desktop CabinetFiles / CabinetPaths in core-sync) must move together,
  because the prune is manifest-driven and one app would otherwise keep
  re-creating what the other moves (the same lockstep rule as the v3.3 lift);
- the manifest has to carry the move, so the old `cabinets/<note>.md` files
  are pruned exactly once and never re-created by an older build;
- eusync carries the move as a delete + add on every device (fine, but one
  big change set on a large record);
- an Obsidian vault pointed at the folder sees every home note move;
- eufiles' `RecordParts` / `RecordRefs` learn `home/` as a NOTE_COPY place.

Recommended only together with the next projection change, behind Jim's
sign-off (where data appears on disk is his call).

## 7. Redesign, 2026-11-21: a file manager that works

Jim, after using eufiles on his phone: Back closed the app instead of
going up a level; the record's list opened with tiny Bluetooth-style tiles
burying everything meaningful; the grid was the same order wrapped; a note
in a room "opened a new version of it" with no session going; Back from it
"closes everything and drops me at home". And: "i go from hamburger menu to
like pictures, but then the 'up' button i cant even get back to home/top
without going through multiple sublevels i never previously went through."

### 7.1 Why each of those happened

| What Jim hit | Cause |
|---|---|
| Back closed the app | A place opened from outside — a folder tile on eumeter's home, the bookmarks widget, another app's "open folder" — became the **first and only** screen of the history ("so Back returns to the app that asked"), so the first Back left. A second such open while eufiles was running started **another** EufilesActivity on top (standard launch mode) with its own one-screen history, so Back finished it and showed whatever the older one had. And Back was split over six handlers (app, drawer, home, folder, record, archive) whose priority was their composition order — correct only as long as every screen composed in the expected order. |
| The arrow climbed sublevels never visited | The bar's arrow in a folder was **Up** (the parent folder), not Back: from Pictures, reached from the drawer, it walked storage › 0 › … one level at a time. The crumbs always started at the device root. |
| Bluetooth tiles first in the record | The record's places listed *home's* order: tiles by page, row, column. eumeter's home usually starts with controls (quick settings, apps), so those led. |
| The grid was the list wrapped | It flowed the same rows into four small tiles a row: nothing a grid can show that a list can't. |
| "A new version" on opening a note | Opening wrote: the editor's dirty check compared the stored text with the text rebuilt from its pages (`parsePages` → `buildDoc`), and the two differ for any note with `## ` pages whose blank lines don't match the rebuilt form (the desktop writes one). An untouched note was therefore "dirty", and leaving it saved a new version, stamped with the room's session. |
| Back from the note dropped him on eumeter's home | The link opened in eumeter's MainActivity — the launcher's own task (eumeter is the home app). Back from the editor popped to eumeter's home in that task; eufiles' task was behind it. |

### 7.2 The navigation model

- **One history per pane** (`NavStack`). Every move between screens is a
  step: into a folder, a crumb, the drawer, a search hit, a link.
- **Back is the history, everywhere**: the system's Back (gesture and
  button), the bar's top-left arrow, Alt+Left, the mouse's back button. It
  first puts away what lies over the screen (the drawer, a typed path,
  arranging), then the selection, then the search, then goes to the
  previous screen, then closes an extra tab; only at eufiles' top does it
  leave. One handler per window runs that chain (`backStep`), so nothing
  depends on the order screens happen to compose in.
- **Up is the crumbs' job.** Every folder and record place shows its path
  as crumbs, starting with ⌂ (eufiles' top, always one tap away). Tapping a
  crumb returns to it: if it is in your history you go back to it (the
  screens above it are dropped, as several Backs would); otherwise it is a
  step. Alt+Up and Backspace still go to the parent folder.
- **A jump starts the crumbs where you landed.** A place reached by a jump
  (drawer, a home row, a bookmark, Recent, a link) is the crumbs' anchor:
  Pictures shows "⌂ › … › Pictures › 2024"; the "…" unfolds the full path
  (storage › 0 › Pictures) on request.
- **Opened from outside**, the history begins at eufiles' top with the
  place on it: Back goes to the top, then leaves. A second open while
  eufiles is running lands in the running window as a step
  (`singleTop` + `onNewIntent`), never as a second eufiles underneath.
- **Scroll is kept** for every screen you return to (folders, the top,
  record places).

### 7.3 The record: a list grouped by kind

A record place (the top, a room, a cabinet) lists by **kind**, each kind
under a plain header, in this order:

1. **Cabinets** (inside a cabinet: Drawers) — cabinets and Unsorted;
2. **Rooms**;
3. **Notes & to-dos**;
4. **Tracking** — counters, yes/no, numbers, durations, text, surveys;
5. **Alarms, timers & reminders**;
6. **On home only** — apps, quick-settings tiles, spacers: things that do
   something on a device and hold no record. Folded and closed at the end.
7. **Tidy up** (the top only), last.

Why this order: a file manager shows the ways deeper first (folders), and
there are few of them, so they never bury the rest; then what the person
writes and tracks. Home-only controls are kept (they are in the record and
can be archived or deleted from here) but out of the way: they say nothing
about what you keep. A kind with nothing in it shows no header; a place
with one kind shows no header at all (sleek until asked).

Inside a kind the order is eumeter's (no alphabetical navigation): where
the tile or door stands on that place's surface (page, row, column), then
the most recently changed, names only to break a tie.

Each row: a real-sized icon, the name, and one quiet line with what matters
for its kind — "12 versions · edited yesterday", "340 entries · last
today", "2 drawers, 14 things", "24 things"; "archived", "no tile",
"no door" when true.

### 7.4 The record's grid: the house, with what's inside

The grid is the same kinds in the same order, as large tiles (two to a row
on a phone, more on a wide window), and each tile shows what a list row
can't: a cabinet's tile lists the first things inside it (its drawers and
notes by name), a room's tile is a door with what it holds, a note's tile
its versions and when it was last edited. Browsing the house is then one
look per cabinet instead of a step into each. It is the family's grid
(`PagedTileGrid`), never edited here (eumeter arranges its home).

### 7.5 Opening a note, its versions, and coming back

- A tap on a note opens it in eumeter's editor; on the phone in eumeter's
  **link window** (`FamilyLinkActivity`, the work task's rules: it shows the
  one thing, and backing out of it ends it), launched **into eufiles' own
  task**. Back from the note returns to eufiles. eumeter's home, its task
  and its launcher role are untouched.
- The row menu has **Versions**: eumeter's log narrowed to that note —
  every version, each with Edit (`eu://eumeter/note/<uid>?do=versions`).
- **Opening is looking.** The editor is dirty only when what it would save
  differs from the stored text *as the editor reads it* (both through the
  same page rebuild), so an untouched note is never saved again. A merge of
  two devices' versions at open is unchanged (that resolves a real fork).
- eufiles never writes the record: every act is still an ask (§5.1).

## 8. Rooms with sessions (2026-11-26)

Jim: "for notes in rooms with sessions … it's showing as just a bunch of
versions but no awareness like no session active so currently empty, and
past entries are distinct files in the same category over sessions."

eufiles now tells a room's things the way eumeter keeps them
(`RecordMap.Session`, `RecordNav` places `sessions:` / `session:` / `per:`;
tests `RecordSessionsTest`, pictures `eufiles-desktop RecordPicturesTest`
with `EUFILES_SHOTS=<folder>`, synthetic records only):

- **A room with sessions** (on, and used at least once) leads with one line:
  "Session open now · since … · 42 min so far · on Desk", or "No session open
  now · its notes and counts are empty until the next one starts" (that part
  only when the room's sessions start clean). Then **Sessions**: every
  sitting, newest first, with how long it ran, pauses, who started it (the
  writers registry), and how many things were written in it.
- **A session** lists what was written in it, by name and kind: "Lab notes —
  2 versions in this session".
- **A note (or any tracked thing) in such a room** says how many sessions
  it was written in, its versions, and what it holds now: "empty now — no
  session open", "this session: 1 version", "empty in this session so far".
  A tap shows its sessions in eufiles (its versions grouped by the session
  they were written in, plus "Outside sessions"); "Open in eumeter" and
  "Versions" stay in its menu. eumeter's editor would only show what is
  there now — blank between sessions.
- **Resets are not versions.** A clean-slate session writes a blank row at
  its start and end; those are counted apart (`RecordScan.Tally.resets`), and
  "empty now" means the newest row is one of them.
- **Fresh from the journals.** eumeter writes a change to
  `<folder>/journal/<writer>.jsonl` at once and into data.json later, so a
  session started minutes ago exists only there. The navigator reads each
  folder's journals (core-sync `Journal.parseLine`, newest copy by uid,
  `MergeCore.stampOf`) for the small tables, the sessions, the writers and
  the entries' tally. Read line by line; nothing is ever written.
- A room that never held a session says nothing of sessions.
