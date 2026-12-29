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
| V9 | (2026-11-17) anything else is now: text when it reads as text; else its kind by its first bytes, a hex view and its strings | **built** |
| V10 | web pages and SVG: drawn offline (scripts off, no network loads; euview's shut WebView) or as source, which is where they are edited. Without a platform engine the page is read as a document | **built** (never on a phone) |
| V11 | documents, decks, books: `.docx` `.odt` `.rtf` `.doc` (text only) `.pptx` `.odp` `.epub` → one document view (headings, emphasis, lists, tables, pictures, Find, "Save a copy" as text/markdown). `.docx`: the text of uniform paragraphs is editable, proved byte-safe before writing (`Docx.withEdits`) | **built** (never on a phone) |
| V12 | workbooks: `.xlsx` `.ods` → sheets as tabs over V5's table; dates, percentages, "Save as CSV" | **built** (never on a phone) |
| V13 | saved e-mail (`.eml`): headers, text (or the HTML part read as a document), attachments open in place | **built** (never on a phone) |
| V14 | calendar files and contact cards (`.ics` `.vcf`) as cards, or source | **built** (never on a phone) |
| V15 | archives (`.zip` `.tar` `.tar.gz` `.gz`): listed, an entry opened in place | **built** (never on a phone) |

V10–V15 parse with what the JDK and Android already have (`java.util.zip` and
a small XML reader of our own, `ui-core/files/formats/MiniXml.kt`): **no
dependency was added**. Not opened yet: `.xls`, `.ppt` (old binary formats —
named for what they are, with the hex/strings view and Open with), Apple's
`.pages` / `.numbers` / `.key`, `.7z` / `.rar` / `.bz2` / `.xz` / `.zst`.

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

**Fourth pass (the gaps):**
- **Zip archives** (`core/Archives.kt`, java.util.zip, so no dependency):
  - Tap a zip, jar, cbz or epub to look inside like a folder.
  - *Extract all* or just one file or folder; it always goes into a new folder
    named after the archive, never over anything.
  - *Compress into a .zip* from a selection.
  - Protected against archives naming paths outside their folder ("zip slip").
  - On the phone, picker-linked archives are read through a temporary copy and
    extracted via a staging folder. Compressing needs phone storage (all-files
    access).
- **Duplicates** (`core/Archives.kt` › `Duplicates`), in this device's tracked
  folders:
  - Files of equal size (≥ 1 KB) are compared by SHA-256 only when sizes
    collide.
  - Groups are shown biggest saving first, with *Show in its folder* and
    *Delete this copy*, which uses the usual recoverable delete.
- **Progress on large copies:** *"Copying 12 of 340 (1.2 GB) · name"*, counted
  before it starts. Copies into picker-linked folders count up as they go.
  Extract and compress report too.
- **Desktop drag and drop:** files dragged from other apps onto a folder in
  eufiles are copied in. Dragging *out* of eufiles isn't built yet.
- **euview edits text** (`files/TextEdit.kt`, `files/FileEditor.kt`; a `save`
  slot on FilePlatform; eumeter stays read-only because it doesn't supply one):
  - An *Edit* chip on text, code, data and markdown, with Save / Cancel.
  - A failed save keeps what you typed. Leaving with unsaved changes asks
    first.
  - Line endings, the final newline and a UTF-8 BOM are kept as they were, and
    an unchanged save writes the identical bytes.
  - euview takes ACTION_EDIT.
  - Refused on purpose: files cut short by the size limit or over 1 MiB, files
    that couldn't be fully read, non-UTF-8 text, and read-only grants (said
    plainly on Save).
  - Image rotate-and-save was deliberately left out: it would lose EXIF and
    could save a downsampled copy over the original.

**Fifth pass:**
- **Backup choice per file:** "Don't back up this file" (and back again) in a
  tracked folder's file menu, and "Don't back these up" for a selection while
  browsing.
- **tar, tar.gz/tgz and single .gz** in the archive engine (`core/Archives.kt`
  › `Tar`):
  - Reads ustar names, GNU long names and pax paths, and is tested against
    real archives made by the system's `tar`.
  - Links and devices are never recreated; the same "never outside its
    folder" guard as zip applies.
  - A `.gz` file unpacks beside itself. 7z needs a library and isn't done.
  - Uses only APIs available on Android 8+.
- **Content fingerprints:** the backup reads each file once through a
  SHA-256 digest (no extra read) and records it in the manifest. Files whose
  backup copy is current carry the hash in the shared folder list, so other
  devices tell true copies from namesakes (`Catalog.elsewhere` already
  respects hashes).
- **Desktop drag out:** files (or the whole selection) dragged from eufiles
  into other apps arrive as an ordinary file list, as a copy.
- **Install scripts:** `install-phone.sh` builds and installs euview and
  eufiles (and checks them afterwards). `install-desktop.sh` builds, stops
  and installs eufiles' deb alongside eumeter and eusync.

**Sixth pass (Jim: "both cabinets and rooms should be navigable within the
eufiles system. Adding a field to cabinets in the synced record is fine"):**
- **The record field:** `drawers.folderLink` (JSON `{deviceId, folderUid,
  name}`):
  - Phone DB **v41** (`MIGRATION_40_41`, one nullable column).
  - Read and written by `SyncRowCodec.drawer`, the main export
    (BackupUseCase) and the history snapshot.
  - Rooms carry it inside their own record, because room exports filter the
    main export.
  - Desktop sets it with `CabinetOps.setFolderLink`, editing the row in place.
- **eufiles shows eumeter** (`core/RecordView.kt`, `filesmanager/Virtual.kt`),
  as an *eumeter* section with *Cabinets* and each room:
  - Every cabinet, including empty ones, from the record's `drawers` table.
    It's scanned out of data.json as a stream (`JsonScan`), never loading
    the whole record, and re-read only when data.json changes.
  - Notes appear as their readable copies under `cabinets/`. They open
    read-only: euview gets a read grant only on the phone, and desktop
    opens a read-only temp copy, because eumeter never reads those copies
    back.
  - A cabinet's linked folder appears inside it, and any device's folder
    browses from its list.
  - These places are read-only in eufiles: no new folder, paste, rename,
    delete or drag.
- **eumeter shows the folder:**
  - Phone: the cabinet's "⋮" gets *Show a folder's files here… / Change the
    folder shown here…*.
  - Desktop: a folder button on the cabinet bar.
  - Shared `FolderLinkPicker` / `LinkedFolderStrip` / `LinkedFolderPanel`
    list every device's tracked folders and their files, with marks.
  - Tapping a file hands it to eufiles: on the phone the explicit
    `com.eumeter.eufiles.action.OPEN_PLACE` intent, on the desktop
    `eufiles --place=device:folder:path`. eufiles opens it if it's here,
    offers the backup copy, or says which device has it.
  - eumeter only reads its eumeter folder: no new permission, no file
    access. The phone manifest just gains package visibility for eufiles.
- Tests: `RecordViewTest` covers the stream scan around tricky strings and
  nesting, cabinets including empty ones (deleted ones dropped), the
  sanitised folder names, notes, rooms and link parsing.

**Seventh pass (2026-11-14/15): file panels, file search, and a design pass**
- **File search in eumeter:** eumeter's search shows a *Files · N* section
  after the record's own results (`CabinetSearchResults(files = …)` /
  `fileHits`).
  - From home it searches every device's files.
  - Inside a cabinet it searches only the folder that cabinet shows.
  - A hit opens through eufiles (`EFileKey`
    "efile:<device>:<folder>:<path>").
- **File panels:** a new widget kind `WidgetKind.FILE`, made from
  *+ › A file* on both apps.
  - `FilePickerFlow` picks the folder, then the file.
  - Its `url` is the EFileKey, so it syncs like any widget. A tap hands it to
    eufiles; the face shows a document glyph and the file's name.
  - Being a widget metric, it can't be swept as an empty panel.
- **Design pass, eumeter as the model:**
  - **One family look:** `files/EuFamilyTheme.kt` copies eumeter's palette
    value for value (warm dark grey `#14110E`, never black; amber accent;
    warm off-white), along with its type scale and 12 dp shapes. Both eufiles
    and euview use it. euview's accent choices start with eumeter's own amber,
    which is the default.
  - **eufiles home, sleek until asked:**
    - The title, a search icon (the field appears only when asked) and ⋮
      (look again, duplicates, trash, if-lost, the marks, settings).
    - *This phone/computer* first: storage, tracked folders with marks, then
      one quiet *Add a folder*. Then *eumeter* (cabinets and rooms), then each
      other device as a section with a quiet *If lost…*.
    - The cards became single quiet rows, and the redundant refresh button is
      gone.
  - **eumeter's section head everywhere:** small, bold, muted text over a
    hairline.
  - **Never label an absence:** empty-folder lines removed (search still
    says when nothing matches).
  - **Marks** are told apart by shape, then by tone: cloud warm white, backup
    amber, other device muted, only-here red, instead of three yellows.
  - **euview's header:** icons rather than words for *Open with* and *More*,
    drawn in-package (`EuGlyphs`) so euview still needs no icon library.
  - Without all-files access, linked folders were listed twice on the phone;
    now once.

**Eighth pass (2026-11-15): what every file manager has**
Checked against Nautilus and Dolphin (desktop) and Files by Google and
Material Files (Android), so eufiles can stand in for the built-in one.
Shared code is `filesmanager/BrowseScreen.kt` and `Basics.kt`; every new host
call has a default (`FilesHost`: `pref`, `quickPlaces`, `recent`,
`thumbnail`, `newFile`, `pathOf`, `locOfPath`, `changeStamp`,
`openTerminal`).
- **Navigation:**
  - Forward as well as back (Alt+←/→, and the mouse's back/forward buttons);
    Alt+Home goes home.
  - Alt+↑ or Backspace goes to the folder above.
  - Clicking the empty end of the path, Ctrl+L, or ⋮ › *Go to a path…* turns
    the crumbs into a typed path (`~` and file:// work; a file's path opens
    its folder).
  - **Sidebar on a wide window** (≥ 840 dp; the desktop now opens at
    1100 × 820 with no column cap): eufiles, Recent, Places (the standard
    folders and drives), Bookmarks (pinned, then tracked folders) and Trash.
    The current place is highlighted.
- **Standard folders:**
  - Desktop: read from `~/.config/user-dirs.dirs`, so renamed or translated
    ones are found.
  - Phone (with all-files access): Downloads, Camera, Pictures, Documents,
    Music and Videos.
  - On a narrow screen these show as tiles on home.
- **Recent:**
  - Desktop: the system's `recently-used.xbel`.
  - Phone: Android's media index (needs all-files access).
  - A strip of pictures at the top of home, with *See all*.
- **Bookmarks:** any folder (⋮, a right-click, or Ctrl+D). Kept on this
  device.
- **List or grid,** with pictures of images, videos, PDFs and album covers.
  - Desktop: the system's thumbnail cache first, otherwise the image read at
    reduced size.
  - Phone: Android's thumbnailer, with PdfRenderer for PDFs.
  - Ctrl+1 and Ctrl+2 switch between them.
- **Remembered:** the sort, its direction, hidden files and grid/list
  (`pref`, device-local).
- **Mouse:** right-click menus on an item (open, open with, terminal, show
  in its folder, cut/copy/share, rename, compress, copy path, bookmark, keep
  track, backup choice, details, delete) and on empty space (new folder, new
  file, paste, select all, hidden, look again, go to a path, copy path,
  terminal, bookmark, keep track). Ctrl-click and Shift-click select.
- **Keyboard:**
  - ↑ ↓ (and ← → in the grid), Home/End and PgUp/PgDn move; Enter opens;
    Space selects.
  - Shift extends the selection; Esc clears it, then closes the search.
  - Ctrl+A, Ctrl+C/X/V, Delete (asks first), F2 rename.
  - Ctrl+Shift+N new folder, Ctrl+H hidden, Ctrl+F search, F5 or Ctrl+R look
    again, Ctrl+I details.
  - Typing a name jumps to it.
- **Search in a folder:** filters as you type. *Subfolders* searches
  everything below, showing each hit's location, and stops at 20,000 folders
  or 500 hits (and says so).
- **New file** (the name is selected up to `.txt`). Rename selects the name
  up to its extension.
- **Details:** the full path (selectable, with *Copy path*), the MIME type,
  and a folder's size and file count, walked in the background.
- **Selection:** a check replaces the icon; the bar shows the count and
  total size.
- **Follows changes made elsewhere:** the open folder looks again when its
  modified time changes (checked every 2 s), and the old listing stays on
  screen while reloading.
- **Ninth pass, the rest (2026-11-15):**
  - **Tabs:**
    - Ctrl+T opens a tab at the current place; Ctrl+W closes it;
      Ctrl+Tab and Ctrl+PgUp/PgDn switch between tabs.
    - A middle-click on a folder, or *Open in new tab*, opens it in a tab;
      a middle-click on a tab closes it.
    - The strip shows only once there are two tabs.
  - **Split view:** F3 or ⋮ › *Split view*, on a wide window. Each pane has
    its own history; a press makes a pane active (marked by a thin amber
    line). Cut in one pane, paste in the other.
  - **Undo:** Ctrl+Z (up to 30 steps this session), and the bar offers
    *Undo* for 10 s after:
    - a rename;
    - a move (put back where it came from);
    - a copy (the copies go to the trash);
    - a new folder or file (it goes to the trash);
    - a delete (restored from the trash, matched by original path; only
      where the trash is recoverable).
    - Pastes into a folder that already has one of the names are not
      undoable, because the copies got new names. New files no longer take a
      free name, so undo can only ever remove what it made.
  - **Starred:** any file or folder (right-click › *Star*). A star shows in
    the list; *Starred* is in the sidebar or on home. Kept on this device.
  - **Android category views** (with all-files access): Images, Videos,
    Audio, Documents and Apps (APKs), from the media index, newest first
    (`cat:<kind>` places).
    - The files can be opened, shared, renamed, moved and deleted, but the
      view isn't a folder to put things into.
    - Each file shows its folder; tiles under *By kind* on home.
  - **Drives (desktop):**
    - Removable and hot-plugged drives come from `lsblk` every 3 s, so a
      stick appears by itself.
    - An unmounted one is listed dimmed; a click mounts it with `udisksctl`
      (which may ask for the password) and opens it.
    - ⏏ unmounts, and powers the drive off only when `lsblk` says it is
      removable.
  - **Network places (desktop):**
    - What the system has already connected: GVFS mounts in
      `/run/user/<uid>/gvfs` (smb/sftp/…, ejectable via `gio mount -u`), and
      cifs/nfs/sshfs/davfs/rclone mounts in `/proc/mounts`.
    - eufiles opens no network connection itself. A *Connect to server…* that
      calls `gio mount` is NOT built: it is Jim's call whether eufiles may
      start network connections, even through the system.
  - **Phone:** smb/sftp would need internet access, which eufiles doesn't
    have, so it is not built. Drives on the phone are the volumes Android
    mounts itself.

**Not yet:**
- 7z archives (needs a library).
- eumeter's own cabinets and the desktop showing the same inventories.
- Hashing (matching is by name + size).

### 5.3 Files inside eumeter's cabinets — A built (2026-11-13/14), B–C proposed

The last piece of the umbrella: eumeter's own cabinets showing files, as
§2.4 imagined. What makes it cheap: eumeter **already reads its eumeter
folder** (that's the record), and eufiles' folder lists
(`eufiles/inventory/…`) live there. So eumeter can show every device's files
**with no new permission and no file access at all**. It only lists; opening
and organising stay with eufiles and euview.

- **A. A cabinet that *is* a folder** (recommended first):
  - A cabinet's settings gain *Show a folder's files here*, which picks a
    tracked folder (any device's) from the folder lists.
  - The cabinet then shows, below its notes and metrics, that folder's
    sub-folders and files with the marks (cloud / backup / other device /
    only here).
  - Tapping a file hands it to eufiles (an explicit intent naming device,
    folder and path). eufiles opens it in euview when the file is on this
    device, or offers the backup copy or "it's on <device>" when it isn't.
  - eumeter never writes files; *Organise in eufiles* is one tap away.
  - Data: one field on the cabinet (`folderLink: {deviceId, folderUid}`),
    synced like the rest of the cabinet. *This is where the record changes,
    so it needs your sign-off.*
- **B. File panels** (BUILT, seventh pass): a window to one file on any surface, showing
  its kind, size, marks and, later, a thumbnail. Tapping opens it in euview.
  It uses the panel model's existing "window" idea.
- **C. Search** (BUILT, seventh pass): eumeter's cabinet search also finds files by name across
  all folder lists. It's the same engine as eufiles' search
  (`Catalog.search`).

Desktop eumeter gets all three at the same time (shared ui-core, as always).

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

## 9. eufiles beside GNOME's Files (2026-11-23)

Jim, 2026-11-23: "Gnomes file browser is pretty solid on most ways we just
want our own custom personalized eu-integrated version. Go through gnome files
app for missing features like this and UX optimisations for prettiness."

Written from the code (ui-core `filesmanager/`, `eufiles-desktop/`) against
GNOME Files (Nautilus) as documented; eufiles was not run for this. "Built
2026-11-23" = added in this round.

### 9.1 Have

| GNOME Files | eufiles |
|---|---|
| Sidebar: Home, Recent, Starred, the XDG folders, Trash, drives with eject, bookmarks | The same. Home is first; Starred is always there (it used to show only once something was starred); the order is the person's: a hold or right-click on a row › Arrange this list, drag, Back to the suggested order (built 2026-11-23) |
| Starred files and folders | ⋮ › Star, for one or several; Star this folder; the star shows on list rows (a tap unstars) and on grid tiles (extended 2026-11-23) |
| Bookmarks (Ctrl+D), removed from the sidebar's own menu | The same (the row's menu: Remove bookmark, built 2026-11-23) |
| Tabs: Ctrl+T, Ctrl+W, Ctrl+PageUp/PageDown, middle-click a folder, restore closed tab (Ctrl+Shift+T), Alt+1…9 | All of them (the last two built 2026-11-23); a middle click on a sidebar row or a home shortcut opens a tab too |
| One window: a folder handed in opens as a tab | Yes, and never a second window: a second launch with a folder, a family link, eumeter's file tile (the plain folder argument was dropped until 2026-11-23) |
| Path bar that becomes a typed path (Ctrl+L, click its empty end) | Yes |
| Back / forward / up (Alt+Left, Alt+Right, Alt+Up, Backspace, mouse buttons) | Yes |
| Type-ahead: typing a name jumps to it | Yes |
| Search this folder and below (Ctrl+F) | Yes, with a Subfolders switch; home searches the whole device |
| List and grid (Ctrl+1, Ctrl+2), thumbnails | Yes, per folder |
| Sort by name, modified, size, type; reversed | Yes — and **Custom**: the person's own arrangement of the folder's grid, kept when a sort is chosen and brought back exactly (built 2026-11-23) |
| Show hidden files (Ctrl+H) | Yes |
| New folder (Ctrl+Shift+N), rename (F2), delete to Trash (Delete), copy / cut / paste, select all (Ctrl+A) | Yes; a taken name is asked about (replace, keep both, skip) |
| Batch rename (F2 on a selection): find and replace, or a name and a number | Built 2026-11-23 (`BatchRename`): the new names are shown first, a clash says why, one Undo for the lot |
| Select items matching (Ctrl+S), invert selection (Ctrl+Shift+I) | Built 2026-11-23 |
| Undo (Ctrl+Z) of move, copy, rename, delete, new folder | Yes, the last thirty, with a chip for ten seconds — and Redo (Ctrl+Shift+Z), built 2026-11-23 |
| Trash with Restore and Empty | Yes (the system Trash on the desktop; eufiles' own, 30 days, on the phone) |
| Properties (Ctrl+I) | "Details": path, kind, size (a folder's is counted), changed, where it is kept |
| Open with… | Yes: the apps this computer has for the kind, the default marked |
| Compress, extract, look inside an archive | Yes: zip to make one; zip, tar, tar.gz and .gz to look inside and extract |
| Open in terminal, copy path | Yes |
| Drives: mount on a click, eject; network places the system connected | Yes |
| Drag files in from, and out to, other apps | Yes (desktop) |
| Refresh (F5, Ctrl+R); follows changes made elsewhere | Yes |
| Progress with Cancel for long copies | Yes |

Beyond GNOME's: split view (F3); the arranged grid with pages; **home as the
person's own grid** (tiles for any folder or file, the default parts movable
and removable, built 2026-11-23); the marks saying where a file is kept;
duplicates; eumeter's record; "Put on home".

### 9.2 Missing, small — states after the second pass (2026-11-23)

"Built" = compiles on phone and desktop and its plain logic is tested
(`GnomeFilesTest`, `DesktopGnomeTest`); nothing here has been run on a screen.

- **Redo** (Ctrl+Shift+Z, Ctrl+Y) — *built*. `UndoStack`: every file
  operation's Undo (move, copy, delete, rename, rename several, new folder or
  file, link, permissions) has a redo, as have arranging, home's shortcuts and
  bookmarks; after an Undo the chip offers Redo for ten seconds. A redone copy
  or move registers a fresh Undo from what really landed. Doing something new
  forgets what was undone.
- **Delete for good** (Shift+Delete) — *built*, phone and desktop: its own ask
  ("gone at once, no Undo"), the filled red button; also on the right-click
  menu. It never follows a link (the desktop's old no-Trash fallback used
  `deleteRecursively`, which empties the folder a link points at; replaced).
  eumeter's things are refused as for Delete.
- **Paste into this folder** on a folder's menu — *built* (says why when it
  can't). **Move to… / Copy to…** with a chooser — *built* 2026-12-06 (phone
  and desktop; compiled and unit-tested, never on a screen): on a row's menu
  and the selection's, beside Cut and Copy, which stay. A small window opens
  where the things are: the way there as crumbs (each a step up), "Places"
  (home, bookmarks, the usual places and drives, in the side list's own
  order as the person dragged it), the folders here in this folder's sort,
  and one button, "Move here" / "Copy here", with the reason when it can't
  ("Already here", "Not into itself", "Nothing can be put here"). What is
  chosen is handed to the window's `Paster` as a paste (`MoveTo.plan`), so
  the ask about names already there, the host's progress and Undo/Redo are
  the paste's own; the clipboard is not touched. No "New folder" inside the
  chooser yet.
- **Create a link** (Ctrl+M, right-click › Make a link) and a mark on links —
  *built*, desktop (symbolic links; the phone's storage has none): "Link to
  name", a chain mark on the picture, "→ target" under the name, "Link to …"
  in Details, "Show what it links to"; Undo removes the link only.
- **Rename a bookmark** (its row's menu › Rename…) — *built*, with Undo.
  **Drag a folder onto the side list** to bookmark it — *built* (desktop):
  dropped on the list's free space it becomes a bookmark; dropped on a place
  it goes into that place.
- **New document from a template** — *built*, desktop: the folder's menu ›
  New from a template… lists the files in the XDG templates folder
  (`~/Templates`); the one chosen is copied in and its name asked at once.
  Shown only where that folder exists (as GNOME does).
- **Properties: permissions** — *built*, desktop: Details shows owner, group,
  `rwxr-x---` (750) and nine switches (owner / group / everyone else × read,
  change, run — "open" for a folder; "run as a program" is the owner's Run),
  each change with Undo. Only the owner can change them; otherwise it says so.
- **Open with: make this the default** — not done (a choice for Jim).
- **Zoom** — *built*: Ctrl + / − / 0, Ctrl+wheel, and Bigger / Smaller on the
  folder's menu (so the phone has it). One zoom for the list (picture size
  24–72 dp) and one for the grid (tile size 1×2 … 4×6 of eumeter's cells), as
  GNOME keeps one per view. A tile resized by hand keeps its size, so a folder
  shown in its Custom order doesn't change with zoom.
- **Move a tab** — *built*: dragging was already there (EuTabStrip);
  Ctrl+Shift+PageUp/PageDown added. A tab dragged out of the strip does
  nothing (no new windows ever). **A tab's own menu** — *built* 2026-12-06
  (desktop; compiled and unit-tested, never on a screen): a right click on a
  tab already opened the family strip's menu ("Move to <app>", "Tabs in the
  title bar", "Bring in a window…"); it now begins with Duplicate tab, Close
  tab and, with more than one tab, Close other tabs (`TabActs`, filled by the
  manager, shown through eu-look's `StripExtras.ownMenu`). Closed tabs come
  back with Ctrl+Shift+T, and the note says so. No "Move to new window":
  eufiles has one window (§9.4).
- **Remove from Recent** — *built* 2026-12-06 (phone and desktop; compiled
  and unit-tested, never on a screen): a Recent row's menu › "Remove from
  Recent · Only from this list; the file stays", with Undo. Recent is the
  system's list (the desktop's recently-used file, the phone's media index),
  which eufiles reads and never writes, so the row is left out *in eufiles*
  (`RecentHidden`, kept on this device); GNOME's Files and other apps still
  list it. A file changed again afterwards shows again.
  **A crumb's menu**, **Shift+F10 / the Menu key** — built in the
  2026-11-30 round (docs/EUFILES_VS_NAUTILUS.md §2).

### 9.3 Missing, large — states after the second pass (2026-11-23)

- **Double click opens, single click selects** — not done: still a decision
  for Jim.
- **Rubber-band selection** — *built*, with a mouse: a drag from empty space
  draws a box and picks what it touches (Ctrl turns each over, Shift adds); a
  click on empty space puts the selection down. A hold that doesn't move is
  still the grid's (arranging). In the list the rows fill the width, so the
  box starts below the last row or between tiles; it picks only what is drawn
  (no scrolling while drawing).
- **List view with columns** — *built*, on a wide window (the phone keeps its
  two-line rows): Name, Size, Type, Modified; a heading's click sorts (again:
  the other way round, with its arrow); a heading's left edge drags its width
  (Name takes the rest); widths kept on this device. Switch with the grid as
  before (Ctrl+1 / Ctrl+2, the strip's icon). The tree that unfolds folders in
  place — not done.
- **Drag and drop inside eufiles** — *built*, desktop: drag files onto a
  folder's tile or row, a crumb, a tab (hover brings the tab forward after a
  moment; dropped on the tab, they go into its folder), a place in the side
  list, or the folder's own space. From eufiles it moves on the same drive and
  copies to another; Ctrl copies. From another app it copies. Never into
  itself; a move into the folder it is already in does nothing. The same ask
  for names already there, and the same Undo/Redo, as a paste (`Paster`, one
  per window). Dragged out to other apps as before, now offering a move as
  well as a copy (as GNOME's own drags do). Shift to force a move across
  drives isn't told apart by the desktop's drop (only Ctrl is). The phone:
  not done (a long press there selects).
- **Search by content** — *built*, phone and desktop: a "Contents" switch
  beside "Subfolders" in the search row; text files up to 4 MB are read off
  the main thread and every word must be in them (names still match too).
  **By kind and by date** — *built* 2026-12-06 (phone and desktop; compiled
  and unit-tested, never on a screen): a row of chips under the search
  field. What: Pictures, Documents, Audio, Video, Folders (any of those
  chosen). When: Today, This week (the device's own first day of the week),
  This month, This year, or "Dates…" with From and To typed as 2026-12-06.
  It narrows the same search (`NameSearch.run`'s `only`, `SearchNarrow`): in
  this folder as you type, below it with Subfolders, inside files with
  Contents; with a chip on, no words are needed ("every picture changed
  today, here and below"). A folder that doesn't pass is still gone into.
  The time is the file's last change, the only one every host gives.
- **Other archive kinds** — tar, tar.gz/tgz and .gz were already read
  (`Archives`; §9.1 said "zip only", wrongly). 7z, rar, xz, bz2 and
  password-protected zips need a library the build doesn't have — not done
  (a question for Jim).
- **File-conflict dialog that compares** — not done.

### 9.4 Not wanted

- **Another window** (Ctrl+N, "Open in new window"): tabs, always.
- **Connect to server / Other locations' address field**: eufiles has no
  network of its own; it shows what the system already connected.
- **Send to… / e-mail**, **Set as wallpaper**, **Scripts**, extensions.
- **Format a drive.**
- GNOME's bookmarks file and its Starred (the desktop indexer's) are not read
  or written: eufiles keeps its own on the device. (Reading the GTK bookmarks
  once, to begin with the person's, would be small: a question for Jim.)

### 9.5 The dock (2026-11-23)

"eufiles desktop can't be pinned to dock or moved around? Why?" The window's
class was never "eufiles". `Main.kt` pins it by reflection on the toolkit's
`awtAppClassName`, a field a stock JDK 17 keeps closed; eumeter's build opens
it (`--add-opens java.desktop/sun.awt.X11=ALL-UNNAMED`), eufiles' did not, and
the failure was swallowed. So the window kept the class
`com-eumeter-eufiles-desktop-MainKt`, GNOME matched it to no launcher, and
showed a nameless icon that cannot be pinned. The launcher entry itself
(`eufiles.desktop`, `StartupWMClass=eufiles`) was right. Fixed in
`eufiles-desktop/build.gradle.kts`; it takes a reinstall. The same line is
missing from eusafe, eutime, euweather, eumessages and euview's desktop
builds, which set the class the same way.

## 10. Opening, tabs, rename, ticks, drags (2026-12-21)

Jim, 2026-12-21: "also for eufiles-- opens quite slowly in many cases, like
opening a download location from eubrowser. tabs dont need to be remembered
thru closing and reopening. and rename should be in place in the line not a
pop up ideally." Then: "the tickbox area to select items needs to be visibly
there. i found it, but there no visual to tell me i can do that." And: "from
eufiles dragdrop atttachments never seems to work im trying in other programs
it just doesnt go … its an issue with all eufiles dragdrops."

### 10.1 Dragging out of eufiles on a dense screen: the cause, and what was done

**The cause, measured.** eufiles on the computer is an X program under
GNOME's Wayland. When an X program drags over a Wayland program, mutter maps
a small window of its own under the pointer for the drag to land on, and
hands the drop on. On Jim's session the screen is at 2 and the two mutter
settings `scale-monitor-framebuffer` and `xwayland-native-scaling` are on, so
X programs count in the screen's own pixels. Mutter (50.1 here) puts that
stand-in window at the Wayland program's place counted in the desktop's
units: with the pointer at 2486,1004 over a window at 1800,80 of 1380×1800,
the stand-in lay at 900,40 and was 690×900. The drag found nothing under the
pointer, the other program was never told a drag had come, and letting go
did nothing. It only ever worked near the screen's top left corner. At scale
1 the same drag works, which is why every earlier test passed.

Shown in a private Wayland desktop at scale 2 with those settings
(`EU_SCALE=2 eufiles-desktop/tests/drag_out_test.sh`): the installed eufiles
dragged three times into a GTK 4 window, which saw nothing, not even the
drag arriving.

**What was done** (`eu-desk` `X11.DropPeers`, used by `FileDrag`): as a drag
of eufiles' own moves, mutter's stand-in is looked at; where it is mapped and
the pointer is not in it, it is made to cover the screen. Mutter maps it only
while the pointer is over a Wayland program and takes it away itself, so that
is what it should have been. Where mutter is right nothing is touched. With
this the same three drags are taken, as `text/uri-list` (`file:///…`,
percent-encoded, CRLF).

What is offered did not change: `FILE_NAME`, `text/uri-list`,
`x-special/gnome-copied-files`, with copy, move and link, copy suggested
(Shift moves). No `text/plain`, on purpose: an editor or a page would take
the path as words instead of the file.

**The other way** (another program's files dropped into eufiles) was right
already at scale 2: onto a folder's row and onto the folder's own space, in
the same test.

**For when a drag still fails on somebody's screen:** every drag out and
every drop in leaves one line in `~/.local/share/eufiles/last-drags.txt`
(`DragNotes`): the time, how many things of which kinds, what was offered,
how often the drag came over something that takes drops, whether the
stand-in had to be put right, and how it ended. Never a name or a path; the
last forty lines.

**Proven where.** In the private desktop only, at scale 2 and at scale 1,
with today's build: three drags into the GTK 4 Wayland window, the browser's
page (the Firefox engine), a page in Chrome, a slow drag, a quick one, from
Home's recent strip and from the Trash, and GNOME's Files into eufiles: all
taken. Never tried: Jim's own session; a fractional scale (150%); two
screens at different scales; KDE.

**Not looked at:** running eufiles as a Wayland program of its own (the
family's Java is 17, which has no Wayland toolkit); a helper program that
starts the drag (a Wayland drag can only be started by the program that got
the press).

### 10.2 Tabs are not remembered through closing

A new start opens the folder asked for, or eufiles' home: one tab. The tabs
of a running window are as before, and the same window made again while
eufiles runs (its bar changed) keeps them. Settings › Opening › "Reopen last
time's tabs" brings the old way back for whoever wants it; it is off.
(`FilesHost.reopensTabs`; other programs' tabs kept in the strip follow the
same switch.)

Started by the bus for another program's "Show in folder", eufiles used to
open its home (and last time's tabs) and then the folder as one more tab. It
now waits for the ask and starts on that folder alone.

### 10.3 Rename in the line

Rename (F2, the row's pencil, the menu's "Rename…", a new file from a
template) turns the name into a field where it stands, in the list's rows
(with columns and without) and on a grid's tile, phone and computer. The name
is picked without its ending. Enter takes it. Escape, and the phone's Back,
leave it. A press anywhere else takes it too, and is only that: this is the
family's habit (what was typed is kept), and not the path bar's, which is not
an edit of anything. A name that is taken or cannot be one says so under the
field, in the line, and the field stays; left by a press elsewhere with such a
name, the old name stays and the reason is the quiet note at the bottom.

The dialog remains in three places: several things renamed together (find
and replace, or numbering: it shows every new name first); a grid tile so
small that it shows its picture alone, with no line for a name; and the two
renames that are not a file's name: a bookmark's own label in the side list
and a linked folder's entry in the record's screens. (`RenameInPlace`.)

### 10.4 Where a thing is ticked can be seen

Every row has an empty circle at its left edge and every tile one in its
corner, before anything is ticked and without the pointer near: thin, in the
muted ink. Under the pointer it is firmer; ticked it is filled in the accent
with its tick. The picture is no longer replaced by the tick, so what kind of
file it is stays visible. On the phone the same circle stands on every row
(18 dp more at the row's left); a hold still ticks as before. A press on the
circle, or anywhere left of the name, ticks; the name opens. (`TickCircle`.)

### 10.5 How fast it opens

**How eufiles is asked.** Where it stands in GNOME Files' place, a browser's
"Show in folder" is a call to `org.freedesktop.FileManager1` on the session
bus (`ShowItems`, with the file), and a folder opened by another program is
`xdg-open`, which runs eufiles' command with the folder. eufiles ends when
its window is closed, so the usual ask finds none running: the bus starts
`eufiles --file-manager1`, a whole Java program, for the one call.

**Measured** by `eufiles-desktop/tests/open_time_test.sh` (a private desktop,
GNOME on Wayland at 200%, an empty home, a made-up Downloads of 3,000 files,
150 pictures and 40 folders; five runs each, the middle one; an i7-1185G7
with nothing else running). From the ask to the folder's rows on the screen.
The installed copy says no moments of its own; for it the moment its program
read the folder is used (the rows came about 0.15 s after that in the copy
that says both), so its figures are that much on the low side.

| | installed 2026/12/20 (its own Java) | today's code, its own Java | today's code on the family's shared Java |
|---|---|---|---|
| none running, Show in folder | about 1.6 s (folder read at 1.47 s) | 1.63 s | 1.16 s |
| none running, by its command | about 1.85 s (folder read at 1.68 s) | 1.82 s | 1.31 s |
| one running, Show in folder | folder read at 0.05 s | 0.08 s; the file selected and in view at 0.10 s | 0.08 s; 0.11 s |
| one running, by its command | folder read at 0.46 s | 0.53 s | 0.49 s |

**Where the time goes** (today's code, its own Java, by its command): Java
itself to the program's first line 0.43 s; the family socket and the bus
0.02 s; the window (AWT, Compose, the drawing library) 0.63 s; the screens
composed for the first time 0.6 s; the first frame, which already has the
rows, 0.15 s. Reading the folder itself is 0.02 s and was never the cost.
"One running, by its command" is 0.5 s because the command is itself a Java
program that starts only to hand the folder to the one that runs.

**What was done here.**
- The folder is read from the program's first moment, beside the window's
  making (`EarlyListing`), not after the screens are composed: about 0.15 s.
- Started by the bus, eufiles opens on the folder asked for alone, not on its
  home, last time's tabs and then the folder (10.2). With many tabs kept, each
  a folder to read and draw, that was the slow case; with the two small tabs
  of the measurement it made little difference.
- The file named by "Show in folder" is selected and scrolled to (it was; now
  measured: 0.02 s after the rows).
- Nothing waits on the linked folders' walk (it starts four seconds later, as
  before), and the first frame drawn is the folder, not an empty window.

**What is not eufiles' code, and counts for more.**
- The installed eufiles (and eleven more of the family's programs on this
  computer) runs on its own copy of Java with no class archive; only eumeter
  and eusync run on the shared one (`/opt/euruntime`, docs/SHARED_RUNTIME.md).
  `share.py` takes today's eufiles package without complaint, so why the
  installed one is whole is not known from here (an install before the shared
  Java, or by another road). On the shared Java the same code opens 0.5 s
  sooner. This is the install scripts' and was not changed.
- A start is still a second or more because it is a Java program started for
  one call. The only way under half a second is a eufiles that stays: with one
  running, "Show in folder" has its rows in 0.08 s. That is Jim's decision
  (a program that stays uses memory: 367 MB resident for the eufiles that had
  been open through these runs; one that held no window until asked would hold
  less, not measured) and was not built.
- `xdg-open` of a folder while eufiles runs cost 0.5 s for a Java that only passed the folder on. **Done
  2026-12-22**: the package's `.desktop` entry runs `/opt/eufiles/bin/eufiles-open`, a few lines of sh and the
  python3 every desktop here has (`scripts/desktop-runtime/eu-open`, one file for any family program, named for the
  app by its own file name; only eufiles' package lays it so far). Where eufiles answers on its family socket and
  the ask is one of the plain ones a second start would make (nothing named, folders, `file://` addresses, an
  `eu://` link, `--link=`), it asks the socket itself and ends. Everything else is not looked at and goes to the
  program exactly as before: any other option (`--pick`, `--file-manager1`, `--place=`), no socket, a dead one, an
  answer that is not a plain yes, no python3. Measured the same way (scale 2, five runs, the middle one): the
  installed copy of 2026/12/20 read the folder 0.47 s after the ask (0.45 to 0.48); today's package 0.07 s (0.05 to
  0.09), its rows on the screen at 0.12 s. The launcher by itself is 0.02 s. `EuOpenScriptTest` (eu-desk) holds what
  it asks against `FamilyOpen.request` word for word, with a real family socket, and each way back to the program.
  The bus's start (`--file-manager1`) and other family programs' asks never went through the command and are
  unchanged. Not switched on for the other programs: each has options of its own to read first.
- **euview has it too (2026-12-22; Jim: one program at a time, euview first).** Its package lays the same file as
  `/opt/euview/bin/euview-open` and its entry runs that with `%F`, so "Open with euview" and a double click on a
  file while euview runs no longer start a Java to pass the file on. euview's own second start spoke `open {files,
  edit}`; the running euview now also reads the family's plain `open {path, paths}` that the launcher sends, as it
  reads a command line (paths made plain, the same file once, a folder told apart). `--edit` and every other
  option still go to the program itself. Held by `DeskLogicTest` (what the ask opens against what a second start
  opens) and `EuOpenScriptTest`. Not measured, and not tried on an installed package: the figures above are
  eufiles'.

**Measured and not taken:** Java's quick compiler alone
(`-XX:TieredStopAtLevel=1`) opens 0.07 to 0.13 s sooner and holds 40 MB less,
at the cost of slower code for as long as the program runs (a long list
scrolled, pictures made); without the limit of two compiler threads it is
0.05 s slower and holds 50 MB more. The options stay as they were.

**Not tried:** Jim's own session and his own Downloads (never read); a cold
disk after a restart (every run here had the program's files in memory, so
the first open after logging in is slower than these figures); a network
folder.

### 10.6 Dragging out of every family window (2026-12-22)

Jim's complaint was not only eufiles' ("its an issue with all eufiles dragdrops"), and every other family program on
the computer is the same kind of X program, so each would meet the same fault the day it drags anything out.

**What drags out today, looked for in every desktop module** (`dragAndDropSource`, `DragSource`, `startDrag`,
`Transferable`, a drag recogniser):

| Program | What can be dragged out of its window |
|---|---|
| eufiles | files and folders: a folder's rows and tiles, Home's recent strip, search results, the Trash (a copy) |
| every program with the family's tab strip (eumeter, eufiles, euhome, euview, eumessages, eutime, euweather, eubooks, eucalendar, eustudio, eureferences, euinstaller, eusync) | a tab, into another family window only (`application/x-eu-tab`, eu-look `tabDragOut`): no other program can take it, and with eushell it is not the desktop's drag at all (the tab is let go and eushell says whose window is under it) |
| eumeter | since 2026-12-22 (below): a cabinet's file and a recording. Before: nothing else |
| euview, eumessages, eubooks, eureferences, eusafe, eustudio, eucalendar, euweather, eutime, euhome, euinstaller, eusync | nothing else. (eubooks, eureferences and euview take files dropped IN; eureferences and eusafe put words on the clipboard, which is not a drag) |

So there was one drag out, eufiles', and nothing to move over. What was done is that the next one cannot be written
wrong:

- **eu-desk `DragOut`** is eufiles' way with nothing of eufiles in it: the stand-in put right on a dense screen
  (`X11.DropPeers`), copy suggested as GNOME's apps do (Shift moves, Ctrl+Shift links), the picture beside the
  pointer, the note of each drag in the app's own `~/.local/share/<app>/last-drags.txt` (kinds and counts only), and
  what is carried: `DragOut.files(…)` (`text/uri-list` as RFC 2483 has it, CRLF; `x-special/gnome-copied-files`; no
  plain text) and `DragOut.text(plain, html)` (words, and their HTML first where there is one; always a copy).
- **eu-look `Modifier.dragOut(app) { … }`** starts it in a Compose window, after 8 dp of travel; `DragOut.from(…)`
  in a plain AWT one.
- **eufiles is on it** and does what it did: `FileDrag` keeps only what is eufiles' own (which files its own drag
  carries and the keys held, for a drop inside eufiles; the card's drawing).

**eumeter is the second (2026-12-22, Jim: yes).** A cabinet's file goes out of the window from its row in the
cabinet's list and from its chip above the tiles, and a recording from its Play button in the log (the row's words
are selected by dragging, so the row is not the handle). Always a copy: the record keeps its own. Notes on the
computer hold no pictures or files of their own to drag; a tile is not a file. Compiled and its tests run; never
dragged in a real window.

**Proven** in the private desktop at scale 2 (and 1), with the GTK 4 Wayland window: eufiles' whole
`drag_out_test.sh` again after the move, and `eu-desk/tests/drag_out_any_test.sh`: a plain window that is not
eufiles and not Compose (`DragOutProbe`, among eu-desk's tests) drags a file twice and then words through `DragOut`
alone. Never tried: Jim's own session; a tab dragged between two family windows at scale 2 (it does not go through
the stand-in, and was not run here).


## 11. "Open with…": just this once, or always (Jim, 2026-12-27)

One menu on the computer for eufiles and euview (ui-core `OpenWithMenu`), with two chips: **Just this once** (lit to
begin with) and **Always**. Always makes the app pressed the desktop's own default for the kind, by the desktop's own
tool (`gio mime`, else `xdg-mime`; eu-desk `DesktopApps.setDefault`), so every program follows it. The phone has
Android's own Always / Just once. Tests: `DesktopAppsTest`, `OpenWithTest`; its pictures were looked at, never Jim's window.

## 12. Files are chosen in eufiles (Jim, 2026-12-27: "attach window opened by some apps still brings up nautilus")

**The family's apps** ask through one call on the computer, eu-desk `FilePick`: a file to open, bring in or attach is
chosen in eufiles (`eufiles --pick`, `PickMode`) where eufiles is installed and stands in GNOME Files' place (its
Settings), else in the system's chooser. A folder, and where to save, are still asked by the system's chooser.

**Other programs** have a switch of their own in eufiles' Settings, off: "Choose files for other programs"
(`PortalChooser`, `ChooserRole`). On, the desktop's own service (xdg-desktop-portal) asks `eufiles --portal`, which
shows the same chooser and ends by itself; a folder and a save are passed on to the chooser this desktop had before.
It counts from the next login. **eubrowser and eumail** follow the same switch: their layer
then has the engine ask the desktop (`widget.use-xdg-desktop-portal.file-picker`), read when they start.

**A family program starts another without its own launcher's words** (eu-desk `withoutOurLauncher`): the packager's
launcher leaves `_JPACKAGE_LAUNCHER` in its program's environment, and a second packaged program that inherits it never
starts. Found by this walk; the same held for a closed family app opened from another (a link, a tile, Open with).

**Seen** in real windows on the private desktop (`eufiles-desktop/tests/chooser_walk.py`): euview, a page's upload in eubrowser, eumail's Attach; `PortalChooserTest` runs the
real service on a bus of its own. Not tried: Jim's session.

**It cannot leave the desktop without a chooser.** What tells the desktop that eufiles can choose files, and how to
start it, are two files of eufiles' own package under `/usr/share` (`eufiles-desktop/package`), so they go with it. The
switch writes one line of the person's, a list: `org.freedesktop.impl.portal.FileChooser=eufiles;gnome;gtk;`, eufiles
first and then what this desktop's own `portals.conf` files say. With eufiles removed the service takes the next.
Until the next login the service that is already running still asks eufiles: a program then gets "no file", at once.

**Nothing but the file chooser changes.** The line stands in the file the service reads first: the person's own when
they keep one (`gnome-portals.conf` before `portals.conf`), else a copy of the system's under the same name, which the
switch deletes again. xdg-desktop-portal 1.21.1 would read on into the system's file by itself; the copy is for a
version that stops at the first. All of it is run with the real service on a private bus (`PortalChooserTest`).
