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
- eufiles streams these tables out of data.json (`JsonScan`) and caches them
  until data.json changes. It never loads the whole record.

## 3. The ops (eumeter must add these)

Status 2026-11-18: built on eumeter's side. Phone: `EumeterOffers` lists
them, `MainActivity` checks `do=delete` before the open path and shows the
confirmation, `app/…/family/FamilyDeletes.kt` finds and deletes. Computer:
`FamilyDoor` offers and answers them, `App.kt` confirms and deletes, and
`--link=` is accepted at start-up. The words of every confirmation are
shared: `ui-core/…/files/core/FamilyDeleteAsk.kt`.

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
- The outcome is not reported back. eufiles' listing follows the folder.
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

## 4. In eufiles

- **Notes.** In eumeter's cabinet view, and when browsing eumeter's folder as files, a note copy offers:
  - **Edit in eumeter**, from the menu and from a pencil on its row;
  - **Delete in eumeter…**, which explains, then sends the ask.
- **Room or cabinet folders.** The folder's ⋮ menu offers **Delete in eumeter…** for the folder itself.
- **Notes at the top of a cabinets view.** Notes filed at home now show at the top of a cabinets view.
- **Mixed selection.** If a selection mixes the person's files with eumeter's,
  eumeter's are kept and the rest can be deleted. Ask eumeter about its things
  one at a time.
