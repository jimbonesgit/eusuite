# Files in eumeter — design + groundmap

> Revision 4, 2026-11-13: one file system (storage is a cabinet property),
> Drive access corrected (§2.1), cases walked through → device folders first
> (§2.5–2.7). Earlier revisions are withdrawn.
>
> **Status:** the viewers and euview are started (§7). The file-management
> model in §2–§4 is a proposal. It's an architectural placement decision,
> so nothing in it gets built until Jim signs it off.

---

## 1. What eumeter is for, with files

Jim's cases:

1. **"My Drive / my server already has my stuff."** I want to *navigate it
   through eumeter* and start building my system there. eumeter becomes the
   way I mainly work with Drive or my server. Copying it all in would be huge,
   and most files just sit there untouched.
2. **"I'm coming from Dropbox."** I have an organised Dropbox folder I want to
   drop in and *keep its organisation*. It should then live on Drive (or my
   server) and be reachable from eumeter. Beside it is a chaotic pile of old
   Drive collaborations and quick work.
3. **My own organisation.** People use eumeter as their file manager.
   **Cabinets are the folders** (the traditional folder style), **drawers are
   viewing tools** inside them, and **rooms** take part too. eusync knows about
   all of it.

The principle that follows: **Drive or the server already does the heavy
lifting, so eumeter shouldn't duplicate it.** eusync must not become a
second copy of somebody's whole Drive.

## 2. One file system: every cabinet has a home for its bytes

Jim (2026-11-13): *"would record files and Dropbox import be functionally
different? … once integrated these start to be overlapping."* They do
overlap, so there is **one kind of file and one kind of folder**. What
differs is a property of the **cabinet**: where its bytes live.

| a cabinet's storage | bytes live | eusync's job | typical |
|---|---|---|---|
| **record** | in the record folder, under the cabinet tree by name | carries them like everything else | photos taken in eumeter, a note's attachments, a room's files |
| **remote** (a Drive folder / a server path) | where they already are | keeps an index, fetches what you open, carries out your moves/renames there | existing libraries, a moved-over Dropbox tree |

Everything else is the same in both: the cabinet tree, filing, search,
tags/notes on a file, panels, drawers as viewing tools, rooms. Sub-cabinets
inherit their parent's storage. A file moved between cabinets with
different storage is a copy job (upload or download) that eusync does in
the background. To you it's just a move.

The Dropbox case is then just a remote cabinet: the organised folder moves to
Drive or the server and keeps its structure. Record storage is for what's
born in eumeter, or for things you deliberately want carried to every device.

### 2.1 Remote cabinets: what Drive actually allows (checked 2026-11-13)

**Correction.** Revision 2 said that picking a folder in Google's Picker gives
lasting access to everything inside it. That came from a project note
(2026-09-11), and **current evidence says it's false**:

- Google's own docs describe `drive.file` as covering files *the user opens
  with the app or shares with it through the Picker*. They don't say a
  picked folder covers its contents. The newest Picker guide is silent on
  children too.
- Developer tests and threads report that, under `drive.file`, a picked
  folder lets the app **create files in it, but not see files it didn't
  create**. Listing its children returns **an empty list** (HTTP 200).
  That's exactly the silent-empty behaviour already noted in the project's
  room work. A test posted this month found the same (32 files listed under
  `drive.readonly`, 0 under `drive.file`).

What that means:

- **Drive, keeping `drive.file`** (the privacy stance): eumeter can only see
  files the user **picks individually** (the Picker allows multi-select),
  plus files eusync itself created. A remote Drive cabinet would show what
  you picked, not the live folder, and new files added on the web wouldn't
  appear until picked. That's workable for "bring these files in" but not
  for "navigate my Drive".
- **Drive, live folder navigation** needs `drive.readonly` (read) or `drive`
  (organise). Both are restricted scopes: Google's security assessment, and a
  change to the published privacy claim. That's Jim's call, and it
  reverses the 2026-09-22 decision, so it isn't assumed here.
- **Phone, through the system file picker (SAF).** Android's Drive app can
  expose Drive to the system folder picker. eumeter used exactly that for
  its storage folder before eusync existed (with known flakiness). A folder
  granted that way is fully visible, and eumeter needs no network at all
  (Google's app does the networking). That's a phone-only path, though, and
  its reliability needs testing before anything leans on it.
- **Your own server (WebDAV):** full live access, no scope problem. This is
  the clean path for "navigate and organise through eumeter".

**This also touches shared rooms on Drive.** Joining one relies on the same
"pick the folder, see its contents" assumption. Whether a member can really
read the host's journals under `drive.file` should be checked on a real
join before more is built on it.

### 2.2 How a remote cabinet works (whichever access the source allows)

*This describes the eusync sources (server, Drive). A folder on this device needs none of it: eumeter indexes, opens and organises it directly (§2.5).*

- **Linking.** eumeter's *Link a folder* hands the request to eusync, the
  only networked app: Picker files (Drive, `drive.file`), a folder (Drive
  with a broader scope, or SAF on the phone), or a server path.
- **Index.** eusync lists what it can see and writes a compact index into the
  record: path, remote id, size, mime, modified time, hash when offered. It
  refreshes incrementally (Drive changes feed, WebDAV ETags). eumeter reads
  the index and never touches the network.
- **Open.** eumeter asks eusync to bring a file over the existing seam. It
  lands in a device cache that never syncs, and opens in the viewer. A file
  you never open never leaves the server.
- **Organise.** Moves, renames and new folders go into an operations journal,
  and eusync carries them out on the remote where the access allows it. On
  conflict the remote wins, and the operation reports back.
- **eumeter's own things** (notes, metrics, panels) can be filed into any
  cabinet. They stay record rows.

### 2.3 Record storage on disk

- No year folders. The disk follows the cabinet tree, under the record
  beside the existing `cabinet/` notes projection. A room's files go under
  its room folder (physical separation).
- Bytes are written once (a change is a new version). eusync should
  recognise a move (same hash, new path) so a renamed cabinet doesn't
  re-upload.

### 2.4 The house model

Cabinets are folders, whatever their storage. Drawers are viewing tools over
a cabinet's contents (gallery, list, recent). Rooms are the data boundary,
and a shared room could have a remote cabinet everyone in it reaches, subject
to the same Drive access question as above.

### 2.5 Where a remote cabinet's files come from (revised after walking the cases)

eumeter's founding rule (BACKUP_SPEC) already answers most of this:
**eumeter has no network; when a folder lives under Drive, Dropbox, a
server mount or a sync tool, the user's own client does the syncing.**
Applied to files, that gives three **sources**, in order of preference:

| source | how eumeter reaches it | who does the network work | organising (move/rename/new folder) |
|---|---|---|---|
| **1. A folder on this device** | Android's system folder picker (SAF tree); a path on the desktop | the user's own client (Dropbox app, Drive app, a server mount, a sync tool), or nothing for a plain local folder | **eumeter does it directly** in the folder, and the client syncs it |
| **2. Your server, through eusync** | WebDAV, for devices with no mount | eusync | eusync carries out eumeter's operations journal |
| **3. Google Drive, through eusync** | Picker-granted files (`drive.file`) | eusync | only on files eusync can see (see §2.1) |

Source 1 is the big simplification. eumeter indexes a local folder itself
(no eusync, no network), opens files straight from it, and organises it
with ordinary file operations. Google's Drive app, Dropbox or the server do
exactly the heavy lifting Jim wants them to do. eusync isn't involved at
all.

**One logical cabinet, a locator per device.** The same Dropbox folder sits
at a different place on the phone and the desktop. A device-folder cabinet
stores, per device, where it is found there. On a device that hasn't linked
it yet, the cabinet shows *"Not on this device — link it"*, with the
synced overlay (names, tags, notes) still visible. A second device finds the
folder once: eumeter suggests the match by folder name plus a few
relative paths and sizes, and the user confirms.

**eumeter's own layer on files it doesn't own** (a note, tags, being shown
through a panel elsewhere) is keyed by the file's path inside the source,
plus a fingerprint (size + modified time, a hash when cheap). That way it
survives renames done outside eumeter: the fingerprint re-finds the file.
A file lives in exactly one folder (its real location). Showing it in other
places is what windows/panels already do, so the house model needs no new
idea.

### 2.6 The cases, walked through

**Case 1: "My Drive (or server) already has my stuff. I want to navigate and
organise it through eumeter."**
- *Server user:* works fully. A mount → source 1. No mount → source 2 (eusync).
- *Drive user, phone:* works fully **if** the system folder picker offers
  the Drive app's folders. Google doesn't document that, and older reports
  say Drive doesn't support it. **It's the biggest single unknown and needs
  one try on the phone:** system folder picker → Drive → is "Use this
  folder" available?
- *Drive user, Linux desktop:* there's no Google client, so it works only if
  the user mounts Drive with a tool of their own choosing (source 1).
  Otherwise source 3, which is limited to picked files.
- **Verdict:** full Drive navigation everywhere needs either the OS to expose
  Drive as a folder on each device, or the restricted scope decision. The
  design is the same either way; only the source changes.

**Case 2: "An organised Dropbox folder, plus a chaotic pile on Drive."**
- *The Dropbox folder:* Dropbox has its own clients on Android and Linux, so
  it's **source 1 on every device, as it is**. Organisation is kept, it never
  has to move to Drive, and eumeter organises it in place. Moving it to Drive
  is still possible (Drive's web upload keeps folder structure), but then
  Case 1's Drive caveats apply. The recommendation is to leave it where it
  syncs best, since eumeter unifies the view anyway.
- *The chaotic Drive pile:* this is where `drive.file` is actually a good fit.
  Triage by picking the worthwhile files (multi-select). Each one can be
  filed into the organised cabinet: a copy to that cabinet's storage, then
  optionally deleted on Drive. **"Pull the good bits out of the mess"** is a
  flow worth designing on its own.

**Case 3: "eumeter as my file manager, my own organisation."**
- *Small and eumeter-born* (photos taken in eumeter, attachments, room
  files): record storage, carried by eusync. Fine.
- *A big personal library* (years of photos, documents): record storage
  would put the whole library on every device through eusync, which is the
  overload Jim wants to avoid. Recommendation: **the library's cabinet
  points at a folder the user's own client syncs** (source 1). It's still
  their organisation, still cabinets in eumeter, but the provider carries
  the bytes. If record storage is used at that size anyway, a per-device
  *keep here* policy is needed early, not late.
- *A phone-only user with no cloud:* record storage or a plain local folder.
  Both work.

**Case 4 (from the house model): working on files together in a room.**
- *Server:* works. Everyone reaches the same path.
- *A Dropbox or Drive shared folder each member already syncs:* source 1, one
  locator per member's device. Works without eusync seeing the files.
- *Drive through eusync:* blocked by `drive.file` (others' files are
  invisible). The same limit hits shared-room journals on Drive (§2.1).

### 2.7 Revised recommendation

1. **Build source 1 first: a folder on this device.** It serves Cases 1
   (server, maybe Drive), 2 and 3 with no network and no eusync work. It
   matches eumeter's founding rule, and eumeter both indexes and organises it
   itself.
2. **Record storage** for eumeter-born things, with the per-device keep
   policy planned in.
3. **eusync sources after that:** WebDAV for devices without a mount, and
   Drive picked-files as the *triage/import* flow.
4. **The Drive scope question becomes narrow:** it only matters for full Drive
   navigation on devices where the OS can't expose Drive as a folder.
5. **One device test** decides how far source 1 goes for Drive on the phone:
   does the system folder picker let you pick a Drive folder?

### 2.8 "Back up to eumeter": a device folder carried to your other devices

Jim (2026-11-13): a folder on this device should have an easy **Back up to
eumeter** checkbox, so it becomes available on your other eumeter devices.
That gives a clean split between what lives only here and what's carried
everywhere. The open parts are whether it's a move, and how versions work.

**It's a copy, not a move.** The checkbox keeps a **carried copy** in the
record (record storage, under the cabinet tree), and eusync takes it to your
other devices. The original stays where it is and stays the live file on
this device. A permanent move is a **separate, deliberate action**: *Move
into eumeter*. It copies into record storage, checks every file arrived
whole (hash), then removes the originals, with an undo window. One switch
for protection, one action for relocation, so nobody loses a folder by
ticking a box.

So a cabinet's storage is one of three: **this device only**, **this device
+ backed up**, or **eumeter (record)**. Backed up is just record storage
whose author is a device folder. It's the same machinery, and still one
file system.

**Versions (write-once, like everything carried):**
- The device that holds the folder is the **author**. When eumeter's index of
  the folder sees a file change (size/time, then hash), it writes a new
  version into the carried copy. Older versions move to the cabinet's
  hidden `.versions/` folder, and nothing is overwritten in place.
- **Keep policy** per cabinet: the latest always, plus older versions for
  *30 days* by default (alternatives: last *N*, or forever).
- **Deleted at the author:** the carried copy moves to a *Removed* shelf for
  30 days (like Removed panels), then goes. A backup has to survive an
  accidental delete.
- **Another device edits a carried file:** it saves as a new version marked
  *"edited on <device>"*. The author device then asks:
  - *Keep mine / Take theirs / Keep both* for binary files.
  - For **text kinds** (notes, code, CSV), the same three-way review notes
    already use, since one shared base makes that possible.
  - Nothing is silently replaced either way.
- **The same folder already syncs on the other device too** (Dropbox on both):
  that device opens the real folder, and the carried copy only serves as
  history. Matching by fingerprint keeps one file showing, not two.

**Costs, shown up front:**
- Ticking the box shows the folder's size first. Above a threshold
  (e.g. 1 GB) it suggests backing up only some sub-cabinets.
- Per-file *don't back up* is available.
- The carried copies use space on your eusync channel (Drive/server) and on
  each receiving device. A receiver's **keep here** choice is *everything* or
  *only what I open* (the second needs eusync's fetch-on-request).

**What it gives each case:**
- Case 2's Dropbox folder: there's no need to back it up, since Dropbox already
  carries it. The box stays off.
- Case 3's library: tick it for the folders that matter (*Documents*) and
  leave the bulky ones (*Videos*) only here.
- A phone-only folder of photos: tick it, and it's on the desktop too.

### 2.9 The same folder on every device (Dropbox, Drive, a git repo…)

**Yes, and it's the smooth path.** One cabinet, linked once per device, and
each device's own client (the Dropbox app, the Drive app, a sync tool, git)
keeps the bytes in step. eumeter only *views and organises* them. The
eumeter layer (notes, tags, panels showing a file, where the cabinet sits in
your tree) syncs through the record as usual.

- **Linking on the next device is offered, not hunted for.** When a device
  meets a folder cabinet it hasn't located, the cabinet shows *"On your other
  devices — find it here"*:
  - On the **phone**, one tap opens the system folder picker at the likeliest
    place (the eusync onboarding already does this).
  - On the **desktop**, eumeter looks in the obvious places (the Dropbox
    folder, home sub-folders) for a folder whose relative paths and file
    sizes match, and asks you to confirm.
- **Files are identified across devices** by their path inside the folder
  plus a fingerprint, never by device paths.
- **A git repository** is just a folder on the desktop, so it works the same
  way. eumeter never looks inside `.git/`, and it hides what `.gitignore`
  hides if you want. Renames and moves made in eumeter are ordinary file
  changes that git sees, and you commit them as usual. eumeter never commits
  or pushes: no network, and that's git's job. Phones rarely have a git
  client, so there the repo is reachable only through *Back up to eumeter*,
  with edits coming home as in §2.10.

### 2.10 An edit made elsewhere comes home (and back into Dropbox)

Jim's case: a Dropbox file is ticked *Back up to eumeter*, so it reaches a
device with no Dropbox. It's edited there. **Does the edit end up back in
Dropbox? Yes:**

1. The device without Dropbox saves the edit as a new version in the record,
   marked *edited on <device>* and noting which version it started from.
2. eusync carries the record to the author device, the one with the Dropbox
   folder.
3. The author device checks whether the Dropbox file is still the version the
   edit started from:
   - **unchanged:** eumeter writes the new version into the Dropbox folder by
     itself (fast-forward; a setting, on by default);
   - **changed since:** it asks: *keep mine / take theirs / keep both*, with the
     three-way review for text kinds.
4. The Dropbox client uploads it. It's back in Dropbox, on every Dropbox
   device, including ones without eumeter.

What it depends on, said plainly:
- It needs **a device that has both the folder and eumeter** to come on. Until
  then the editing device shows *"Goes back to Dropbox when your desktop is
  next on"*.
- **Only one device writes back** (the author), so Dropbox never sees two
  devices write the same file and make a conflict copy. If the author is gone
  for good, another device that has the folder can take over (*Write back
  from here*).
- **No echo:** when the author's index then sees the file change, the hash
  equals the version it just applied, so no duplicate version is made.

### 2.11 Edge cases to design for

**Duplicates and conflicts**
1. *Two devices both have the folder with backup on* (Dropbox on two
   computers): both see the same change. Versions are deduplicated by hash,
   and only the author writes versions and write-backs.
2. *The provider's own conflict copies* ("report (conflicted copy).docx",
   "report (1).docx"): recognised by their name patterns and shown *with*
   the original as a conflict to review, not as stray files.
3. *The same file edited on two devices at once:* resolved at the author by
   the base version, never by timestamps (clocks drift).

**Identity**
4. *Renamed or moved outside eumeter* (in Finder, Dropbox web, git): the
   fingerprint re-finds the file and the eumeter layer follows it. Identical
   twins (same size and time) are told apart by nearest path.
5. *The whole folder renamed or moved by the user:* the device's link breaks,
   and the cabinet says *"Can't find it here — find it again"*. Notes and tags
   are kept, and the folder is re-found by its contents.
6. *Access lost* (reinstall, SD card, revoked grant): same as 5. Nothing in
   the eumeter layer is lost.

**Scale and cost**
7. *Mass change at once* (a git branch switch, a restore, a re-sync): above a
   threshold, eumeter pauses versioning and write-back and asks: *"Lots changed
   at once. A branch switch or restore? Treat as normal edits / ignore this
   batch."*
8. *Online-only files* (Dropbox online-only, Drive streaming): opening one
   makes the provider download it, which is fine. Indexing must not: eumeter
   indexes by name, size and time, and hashes only when backing up, comparing
   or resolving a conflict. Ticking backup on an online-only folder means
   downloading all of it, and it says so first.
9. *A file still arriving* (the provider is mid-download): eumeter waits until
   size and time stop changing before reading, versioning or hashing.
10. *Very large folders* (tens of thousands of files): indexing runs in the
    background, a little at a time, and is incremental afterwards. The bare
    index is per device and never synced (§3).
11. *Battery and space on the phone:* hashing only on demand, receivers'
    *keep here* policy, and a clear message when a receiver is full.

**Names and file systems**
12. *Case and characters:* `Notes.md` and `notes.md` are one file on
    Windows, macOS and Drive but two on Linux and Android. Names with `:`,
    `?` and similar are illegal on some systems. Write-back adjusts the name
    for the target system, and the row keeps the real name.
13. *System clutter:* `.DS_Store`, `Thumbs.db`, `desktop.ini`, `.git/`, editor
    swap files and the providers' own hidden folders are ignored by default
    (editable list).

**Deleting and moving**
14. *Delete in a device folder:* on the desktop it goes to the system trash.
    On Android a SAF delete is permanent, so eumeter says *"Deletes it from
    Dropbox on all your devices"* (naming the provider) and asks. For backed-up
    cabinets the carried copy goes to the Removed shelf for 30 days anyway.
15. *Moving between storages* (a Dropbox cabinet → an eumeter cabinet): copy,
    verify, then delete the original. The confirm text says it leaves Dropbox
    everywhere.

**Opening in other apps**
16. *Edited in another app via Open with:*
    - Device-folder files are handed over with write access, so the app saves
      in place and the index notices.
    - A carried copy on a receiver is handed over too. When it comes back
      changed, that counts as an edit from this device (a new version, which
      comes home as in §2.10).
    - Re-check when eumeter returns to the foreground.

**Rooms and privacy**
17. *Room separation stays physical:* a folder linked inside a room is visible
    only in that room, and its backed-up copies go to the room's folder, never
    the main record.
18. *Encrypted rooms* (planned): carried copies of an encrypted room's files
    are ciphered like the rest of that room. Device folders are the user's own
    and untouched.

## 3. The model (needs sign-off)

- `cabinet` gains `storage`: `record` | `link:<linkUid>` | `link:<linkUid>+backup` (inherited by sub-cabinets), plus `keepVersions` (days / count / forever).
- `file_version` (synced): `fileUid`, version path, `sha256`, `size`, `authorWriterId`, `createdAt`; the latest is the `file_item` itself.
- `linked_source` (synced): `uid`, kind (device-folder / webdav / drive-picked), name, `roomUid?`; for device-folder a **per-device locator map** `{writerId → tree URI / path}` (never synced as meaningful elsewhere: each device resolves its own).
- `file_item` (synced, usual `uid`/`updatedAt`/`writerId`/tombstone): `drawerUid`
  (its cabinet), `path`, `remoteId?`, `name`, `mime`, `size`, `sha256?`,
  `modifiedAt`, `note`, `tags`. For remote cabinets, only files someone has
  annotated, tagged or filed get a row. The bare index stays a per-device
  cache, so a large Drive never turns into tens of thousands of synced rows.

## 4. Complexity, honestly

| piece | size | notes |
|---|---|---|
| Decide Drive access (§2.1) | — | the gate for everything Drive. WebDAV can go first |
| Link flow + index + refresh in eusync | L | incremental from day one |
| Remote cabinets in both apps' cabinet views | M | new cabinet source, same UI |
| Fetch-on-open + device cache | M | over the existing seam |
| Operations journal → remote | M–L | conflicts: the remote wins |
| Record storage under `cabinet/` + move detection | M | |
| Moves between storages (copy jobs) | M | |
| `file_item` sync + desktop parity | M | the usual checklist |

## 5. Viewers: euview and the shared viewer library

**Decided (Jim): two apps, two jobs** (2026-11-13), not one app per format: **euview** opens files, and **eufiles** organises them (§5.1).
The viewers are a library (`ui-core/files`, one implementation for phone and
desktop). euview is the system-wide host: any app's *Open with* or *Share*
can hand it a file. eumeter hosts the same viewers for its own and linked
files. euview has no internet and no permissions.

| # | element | state |
|---|---|---|
| V0 | file kinds (extension/mime → kind, viewer, text-like) | **built** |
| V1 | open with… (system chooser / xdg-open) | **built in euview** (excludes itself) |
| V2 | text / code / data, with wrap, "Tidy" for JSON, chunked for big files | **built** |
| V3 | markdown, rendered exactly like a note (shared renderer) | **built** |
| V4 | images: pinch/drag zoom, double-tap, bounded decode (≤4096 px) | **built** |
| V5 | tables (CSV/TSV): sniffed delimiter, header-row switch, tap-to-sort, numeric-aware | **built** |
| V9 | anything else: name, kind, size + open with | **built** |
| V6 | PDF: pages fit the width, page counter, tap a page to zoom. Android `PdfRenderer` in euview; desktop needs a renderer library (one decision) | **built (Android)** |
| V7 | audio: lift eumeter's player into `ui-core` + desktop playback | next |
| V5+ | table → *import as metric data* (HabitsImporter shape) | eumeter-specific, after V5 is used |
| V2+ | find-in-file, line numbers | after first use |
| V8 | video | last (desktop codecs are the heavy part) |

**Customisation** (the emphasis), planned for all viewers: theme colour
(`withAccent`), reading width, font and size, per-viewer light/dark, a default
viewer per kind (*euview* or *ask the system*), and per-kind defaults such as
wrap on/off. These come in a small euview settings screen once the basics
have been used.

### 5.1 eufiles: the file manager (not built yet)

Where files are **organised** across systems and devices, as opposed to
*opened* (that's euview's job):
- linking folders: a folder on this device (Dropbox, Drive, a server mount,
  a repo), and eusync's sources;
- the one cabinet tree across them, with moving and renaming;
- *Back up to eumeter* and *Move into eumeter*, versions, the Removed shelf;
- the next-device link offers, conflict review, the Drive triage flow.

Boundaries that keep the family clean:
- **eufiles has no internet, like eumeter.** Dropbox, Drive and servers
  reach it as folders their own clients keep in sync. Anything that does need
  the network (WebDAV, Drive picked files, fetch-on-open) is asked of
  **eusync**, the only networked app, over the same kind of seam eumeter uses.
- **One file system, several doors.** eufiles, eumeter's cabinets and the
  desktop all read and write the *same* record rows and the same folders,
  through one shared engine. The views are shared too, the way the log engine
  is. eufiles is the full-screen manager, and eumeter shows the same cabinets
  among your notes and metrics. No second copy of anything.
- **euview opens what eufiles (or eumeter, or any app) hands it.** Without
  euview installed, the system chooser takes its place.
- Mark: an open folder with the dial's dots taking off out of it
  (`euview/art/mark-J.xml`).

### 5.2 Built so far: eufiles 0.1 and euview 0.2 (2026-11-13; nothing run on a device yet)

**eufiles** (`eufiles/`, `com.eumeter.eufiles`, no permissions):
- **Linking:** any folder through the system picker. **"Your phone's folders"**
  lists Camera, Pictures, Documents, Movies, Music, Recordings and Podcasts,
  each opening the picker right on that folder (one tap). Android doesn't let
  any app pick the whole phone or Download itself, and the screen says so.
  Hidden (dot) files and Android's own `Android/` folder are skipped unless a
  folder turns on *Show hidden files*.
- **The inventory** (§2.5, "structure is cheap"): each device writes one small
  file per linked folder to `<eumeter folder>/eufiles/inventory/<device>/<folder>.jsonl`.
  It holds names, sizes and times, never contents, and is written only when
  something changed (or daily, for "last seen"). eusync carries it, so every
  device lists every device's folders. *Placement for Jim to confirm.*
- **Browsing:** this device's folders, live. Other devices' folders as of their
  last inventory. Search by name across everything. Breadcrumbs.
- **Marks** everywhere (folders, files, details): cloud (kept by
  Dropbox/Drive/…), eumeter backup, also on another device, or the red
  *only here*. A file can show several. Every folder has a strip that says it
  in words, and *What the marks mean* explains them.
- **Back up with eusync**, per folder:
  - The explanation changes with the folder. *Already kept by Dropbox — only
    needed for devices without it* versus *only on this phone — gone if it's
    lost*.
  - A size confirmation before turning it on.
  - eufiles itself copies new and changed files into
    `<eumeter folder>/eufiles/backup/<device>/<folder>/`, using the grants it
    already holds, and eusync carries them. So **eusync needs no new
    permission**.
  - It never deletes. A changed file's previous copy is kept as a hidden
    version; a deleted file's copy stays and is marked removed.
  - *Placement for Jim to confirm.*
- **Recovery:** *N deleted files are still in the backup → recover…*, restoring a
  copy into any folder. From a safe device, another device's backed-up files
  open directly, and whole folders can be *restored* here.
- **If lost…** for any device: safe (cloud / eumeter backup / other device)
  versus only-there, with files and sizes, and the only-there files listed
  largest first.
- **Operations** on this device: open (euview preferred), open with, share,
  copy to, move to (an instant move within one provider, otherwise copy,
  check, then delete), rename, delete. Deletes say exactly what's
  recoverable: *a copy stays in your eumeter backup* /
  *Dropbox may keep it in its deleted files* /
  *isn't kept anywhere else — can't be undone*.

**euview** gained audio and video (Android MediaPlayer, still no permissions),
find-in-text with highlights, Share, and a settings screen: theme, accent
colour, text size, wrapping code, and markdown reading width.

**Second pass (same day):**
- **Shared screens:** eufiles' UI now lives once in
  `ui-core/.../filesmanager/` (`FilesManager` over a `FilesHost` interface).
  The phone (`eufiles/`, a thin Android host) and the new **desktop app**
  (`eufiles-desktop/`, plain folders, `.deb` packaged as eufiles 0.1.0) both
  compile it, the same way eumeter's home and log are shared.
- **Desktop:**
  - Links any folder, using the native folder dialog, and offers the usual
    places in one click: Documents, Pictures, Music, Videos, Desktop,
    Downloads, and a Dropbox or Nextcloud folder if present.
  - Files open with xdg-open, and deletes go to the Trash (via `gio`).
  - Inventory and backup use the same format and layout as the phone, so
    each reads the other's, and a computer can be the safe device: browse,
    *If lost…*, open or restore backup copies.
- **Version pruning:** `.v<time>-` versions older than 30 days are removed.
  Deleted files' copies stay until the person clears them (*Clear these from
  the backup…*, confirmed).
- **Per-sub-folder backup:** a folder's menu has *Don't back up this folder*,
  and its files then show as not backed up.
- **Mass-change pause:** if more than max(200, 30% of the files) changed since
  the last backup, eufiles asks first: *back them up* or *skip this time*.
- **Conflict copies:** Dropbox/Nextcloud "conflicted copy", Syncthing
  ".sync-conflict-…" and Drive "(Conflict …)" files beside their original are
  marked *conflict copy of …*, and their details explain what happened.

**Third pass: eufiles as THE file manager** (Jim: "usable as only file
manager for both desktop and mobile, essentially replacing inbuilt file
managers"):
- **Browse anything, live** (shared `BrowseUi.kt` over `FilesHost.list/…`):
  - Sort by name, date, size or kind (folders first), with a hidden-files
    toggle.
  - Multi-select (long-press, then tap; select all).
  - Copy / cut, then paste in any other folder, through a clipboard bar that
    refuses to paste a folder into itself or move something to where it
    already is.
  - New folder, rename, details, share, open with, and *Keep track of this
    folder*.
  - Inside a tracked folder, every file carries its marks.
- **Phone:**
  - With **All-files access**, asked only from *Allow access to all files*
    with a plain explanation, eufiles browses phone storage and memory cards
    as plain paths, showing free space. Without it, it browses the linked
    folders through the system picker, and copies work across both kinds.
  - Deletes on storage go to **eufiles' own trash** (`.eufiles-trash` on each
    volume, emptied after 30 days, *Put back* from Trash). Picker-linked
    folders can only delete outright, and the confirmation says so.
  - Opening and sharing go through a FileProvider.
  - eufiles answers other apps' **"pick a file"** requests (GET_CONTENT) and
    "open folder" requests.
  - Folders can be tracked by plain path, and the backup reads from paths too.
- **Desktop:**
  - Browses Home, the whole computer and mounted drives.
  - Deletes go to the **system Trash**, which eufiles lists and restores from
    (freedesktop Trash).
  - The `.deb` declares `MimeType=inode/directory` and `Exec … %U`, and the
    app opens a folder given on its command line. So it can be made the
    default for folders (system settings, or
    `xdg-mime default eufiles.desktop inode/directory`).
- Tests: `LocalFsTest` covers walking, copy/move/inside checks, the phone
  trash (put back never overwrites, purge after 30 days) and freedesktop
  Trash parsing and restore.

**Not yet:**
- Per-file backup choices.
- eumeter's own cabinets and the desktop showing the same inventories.
- Hashing (matching is by name + size).

## 6. Order of work

1. ✅ V0–V6, V9 in `ui-core/files`; euview (Android) hosting them.
2. Jim signs off §2–§3.
3. Source 1, a folder on this device (§2.5): link (SAF tree / path) → eumeter's own index → cabinets in both apps → open in the viewers → organise in place.
4. Record storage + keep-here policy; then eusync sources (WebDAV; Drive picked-files triage); Drive scope only if still needed.
5. Record files under `cabinet/` + eusync move detection.
6. eumeter hosts the viewers (open a file row → viewer, in the work task on the phone).
7. V6 PDF, V7 audio lift, euview settings (customisation).
8. euview desktop (same viewers, xdg "Open with" registration).
9. Rooms linking shared remote folders.
10. Optional: eusync "bring a Dropbox folder over".
11. V8 video.

## 7. Built so far (2026-11-13)

- `ui-core/src/main/kotlin/com/eumeter/ui/files/`: `FileKinds.kt`,
  `FileSource.kt` (FileSource, FilePlatform injection, limits), `Csv.kt`,
  `FileViewers.kt` (`FileViewer` dispatcher + V2–V5, V9). Tests:
  `FileKindsTest`, `CsvTest` (16 total, green). This package is self-contained
  and compiles alone into euview.
- `euview/`: new Android app `com.eumeter.euview`. `ViewActivity` handles
  VIEW/SEND for text, images, JSON/XML/YAML. Opened by itself, it shows a
  picker; "Open with…" hands the file on (never back to euview). Mark chosen: a fan of photo, document and media cards with the dial's dots
  bowing up beneath them (`euview/art/mark-I4.xml`). `isEuFamily` knows euview.
  Not yet in eumaps' family-preview art script.

## 8. Open questions for Jim

1. **Device folders first (§2.7)**: does that match how you picture it?
   Then one phone test: can the system folder picker pick a Drive folder?
2. **Drive scope (§2.1)**: only relevant where Drive can't appear as a folder.
   Keep `drive.file` (picked files, a good fit for triage), or accept a
   restricted scope?
3. **Back up = copy, Move into eumeter = a separate action (§2.8)**: right
   split? Is 30 days of old versions a sensible default?
4. **Organising writes through** (moving in eumeter = moving in the folder /
   on the server) from day one, or read-only cabinets first?
5. **A note filed in a folder-backed cabinet:** also written there as a `.md`
   file, or eumeter-only?
6. **Rooms with a shared folder** each member syncs: wanted?
7. **Dropbox:** with device folders, it no longer needs to move to Drive.
   Does an eusync Dropbox connection still matter?
