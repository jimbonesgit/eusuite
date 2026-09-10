# From Obsidian to eumeter

Bring your whole vault in, keep its folders, and carry on writing. Every
note becomes a standing note, every folder a drawer, and the notes you live
in can sit on your home screen. Your original vault is never touched.

(Shareable page version: published as an artifact; this file is the source
copy. Feature reference: FILING_CABINET_SPEC.md.)

## What actually happens

eumeter reads your vault folder once and copies it into its own record. It
is a one-way move: after the import you edit your notes in eumeter, and
Obsidian is no longer part of the loop. Nothing is deleted or changed in the
vault you pointed at.

- **Cabinet** — your imported vault becomes one cabinet, with a door on
  your home screen. You can have more than one.
- **Drawer** — every folder becomes a drawer inside that cabinet, nested as
  your folders were.
- **Standing note** — every markdown file becomes a standing note: a
  document you keep editing, with a full history of versions.

A few scattered notes: import, open the cabinet, spread the notes out, pin
the ones you use to home. A structured vault: the tree survives as drawers;
work inside it, pin notes from anywhere, turn project drawers into rooms.

## Before you start

1. **Get the vault onto the device.** Phone: a folder the phone can read
   (a cloud app folder available offline, a copy in Documents, USB).
   Desktop: any folder.
2. **Choose eumeter's record folder first (phone).** Settings › Backups &
   sync. Notes import either way; attachments are copied only when this
   folder exists.
3. **Large vault? Plug in and use Wi‑Fi.** The import keeps running if you
   leave the screen.

### What the importer does with each file (power users)

| In the vault | In eumeter |
|---|---|
| a `.md` file | a standing note named after the file, filed in the drawer for its folder; text verbatim, frontmatter included |
| a file that is only task lines | a to-do note with tappable checkboxes |
| `tags:` in the frontmatter | the note's tags, read once at import |
| a folder | a drawer |
| any other file | copied beside its notes into the record folder; listed in the drawer; opens in another app |
| `.obsidian/`, `.trash/`, dot-folders | skipped |
| two notes with the same name | names are unique across the record; the second becomes `name ·2` |
| running the import again | safe: existing notes skipped, files not re-copied |

## Importing on the phone

1. On home, tap **+** (or tap empty space on the grid).
2. Choose **Import a folder of notes…** and pick the vault in Android's
   folder picker. One-time permission for the copy; no lasting access.
3. Check the counts; leave **A new cabinet in home** selected (or see
   "Cabinets, rooms and size" for **A new room**); keep or change the name.
4. Tap **Import**. You can leave the screen; it continues and syncs onward.
5. Tap **Done**, then tap the new cabinet door on home.

## Importing on the desktop

1. Gear menu at the top right of the home grid.
2. **Import a folder of notes…**, pick the folder.
3. A line under the grid reports what came in; the cabinet door appears.

The desktop always imports into a new cabinet on the record you are on
(home or the open room). "New room" is phone-only.

## What you'll find inside

The cabinet opens as a grid like home. Drawers are closed-drawer tiles
with a count; notes are tiles showing their first lines. The bar at the top
shows the path (Vault › Projects › Garden), a back arrow, and a **list**
button that shows the same drawer as a sorted list. Attachments show as
chips under the bar and open in another app. Frontmatter is the first lines
of the note's text; `[[links]]` are kept as text and don't jump yet.

## Day to day

- **Writing.** Open, type, leave. Every save is a version; edits from two
  devices merge, and an unmergeable pair is shown in the editor.
- **A note on home.** + › **New panel for an existing metric** › pick the
  note. That is a window: it shows and edits the note, which stays filed
  in its drawer. Removing a window changes nothing.
- **Arranging.** Long-press to enter edit mode; drag, resize, carry to the
  next page. Works in every drawer; each device keeps its own arrangement.
- **Filing.** Drag a note tile onto a drawer door to move it there. Drag a
  drawer door onto another to move the drawer. + › **New standing note**
  inside a drawer files it there. + › **New drawer** (on home: **New
  cabinet**). Gear on a door: rename, delete (archives its notes), or
  remove just the door.

Removing a note's tile *inside its own drawer* archives the note (bring it
back from Manage). Removing a window elsewhere does nothing to the note.

### Filing panels, windows and the record (power users)

A note lives in exactly one drawer; the tile on that drawer's surface is
its filing panel, every other tile is a window (derived: any surface other
than the note's own drawer). The drawer decides the record: a cabinet in
home keeps notes in the general record, a cabinet in a room keeps them in
the room's record, which is what the room shares. Moving between records
moves the filing panel and removes windows left in the old record. Notes
keep their identity across moves; references are by identity, never path.

## What changes from Obsidian

| In Obsidian | In eumeter |
|---|---|
| Files in folders | Notes in drawers, same tree; also arrangeable in space and pinnable to home |
| Edit anywhere the file is | Edit in eumeter; the files on disk are a regenerated mirror, and outside edits are overwritten on the next backup |
| Backlinks and graph | Not yet; links stay as text. Search is next, then backlinks/graph |
| Plugins, themes, hotkeys | None carry over |
| Same name in different folders | Names unique across the record (`name ·2`) |
| Plain files | Version history, reset periods, cross-device merge |
| Obsidian Sync / cloud client | eusync, via your own cloud folder; each edit is a small change |

### Where things live on disk (power users)

```
cabinets/<cabinet>/<drawer>/…/<note>.md
rooms/<room>/cabinets/<cabinet>/…/<note>.md     (a room's own cabinets)
```

Regenerated on every backup, never read back. Attachments live in the same
folders and eumeter never deletes what it did not write. Obsidian can open
the folder read-only; nothing typed there survives the next backup.

## Cabinets, rooms and size

A cabinet is a file system inside a record; a room is a record of its own
(own folder, optional sessions, the unit you share). Choose **A new room** when
the vault is a project or something to share. The dialog shows the text
size: under about 16 MB is comfortable in one record; above that, a room
keeps the general record small. Attachments don't count toward that figure.

Power users: several vaults become several cabinets beside "Standing
notes"; merge by dragging between cabinets of the same record. A room's
cabinet appears inside the room and travels with it when shared. Versions
are stored in full, so growth follows edits (thinning is planned). Sync cost
scales with drawers, not notes.

## If something looks wrong

- **"Files not copied."** The record folder wasn't chosen yet. Choose it and
  import again; notes are skipped, files come in.
- **Cloud vault not in the picker.** Make it available offline or copy it
  to Documents.
- **A note has "·2".** Another note had that name; rename either.
- **A drawer looks empty right after import.** Leave and re-enter; tiles
  are placed as the import finishes.
- **An edit to a file in the cabinet folder vanished.** It's a mirror; edit
  in eumeter.
- **I want my vault back.** It never changed.
