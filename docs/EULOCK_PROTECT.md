# eulock protects the family's data (design, 2026-11-18)

Jim, 2026-11-18: "want an easy way for eulock to secure the record and
phone etc. … a backup system for all eu apps, eumeter being the main
priority … eumessages and such too … opt in to any specific apps and ask
again if a new one is installed, enable but don't force blanket accept …
easy to add new ones. eusync and eulock of course work tightly together."

This builds on [EULOCK.md](EULOCK.md). Its rules stand: never forced,
manual until trusted, eusync never holds a content key, a lost key is lost
data. Stages P1–P3 are built (2026-11-18, §5); none of it has run on a
real device yet.

## 1. What "protect" means here

There are two different things, and they shouldn't be confused:

1. **Sealed backups** (proposed first). eulock keeps encrypted, versioned
   copies of each protected app's data, sealed with the key behind the
   24 words.
   - A lost phone, a broken laptop, a bad sync or a mistaken delete can then
     be undone, on any device, with the 24 words.
   - Nothing about how the apps work changes.
2. **Sealed at rest and in transit**: the data itself encrypted where it
   lives and wherever eusync carries it. That is EULOCK.md's encrypted rooms
   and sealed carry folders, already planned room by room and app by app.
   - For the main record it would also lock out the person's own tools that
     read it (desktop, Obsidian, plain files). It stays a later, per-room
     choice.

## 2. Sealed backups

- **eulock › Protect**: a list of the family apps installed on this device,
  each with a switch. Every switch starts off; there is no "protect
  everything" without seeing the list.
  - When a new family app is installed, eulock shows it at the top of the
    list as "New: not protected yet" the next time it is opened.
  - eulock never interrupts another app, and no other app prompts.
- **What each app gives**: a `backup` offer on its family door (phone seam,
  desktop socket) that returns its own export.
  - **eumeter**: the record (data.json, journals, rooms, cabinets, sealed use
    files), streamed rather than read whole into memory (data.json is
    around 12 MB, and a whole copy in memory has crashed the phone before).
  - **eumessages**: its database export.
  - **euweather**: places, settings and history.
  - **eulock**: its vault already is sealed and carried.

  An app with no `backup` offer shows as "can't be protected yet".
- **Sealing**: each backup is sealed with a key derived from the vault (the
  24 words), using eulock-core's existing sealing. eusync carries only the
  sealed files and can't open them.
- **Where**:
  - In `<record>/eusuite/eulock/backups/<app>/<device>/<date>.sealed`,
    carried by eusync like every carry file (EUSUITE.md).
  - And/or in a folder the person picks, such as a USB stick or a second
    cloud.
- **Versions**: daily for the last week, weekly for a month, monthly for a
  year, adjustable. Backups are cut into pieces so unchanged parts aren't
  sent again.
- **Restore**: on a new device, enter the 24 words in eulock, choose an app
  and a date, and it is handed to the app through its family door, so the
  app writes its own data.
  - eumeter restores into a new folder, never over the live record, and the
    person then chooses it.
- **Tells the truth**: each app's row says when it was last protected and
  where. If a backup fails, the row says so plainly the next time eulock is
  opened, and eulock's tray icon on the desktop shows it.

## 3. Stages

| Stage | What |
|---|---|
| P1 | eulock › Protect, eumeter's `backup` offer (streamed), sealed backups to a picked folder, restore into a new folder |
| P2 | Backups carried in `eusuite/eulock/backups` by eusync; versions kept by the schedule above |
| P3 | `backup` offers in eumessages, euweather, eufiles, eusync (settings, without its tokens) |
| P4 | Sealed carry for eumessages; encrypted rooms (EULOCK.md) |

## 4. Decided

Jim, 2026-11-18: sealed versioned backups first, including eumessages;
and the way to seal the record itself worked out and built, but not
deployed, behind a developer switch that is off and hidden
([RECORD_SEAL.md](RECORD_SEAL.md)).

Jim, 2026-11-19: backups must run without unlocking the whole vault
(so the backup keys stay on each device, as built). Old pieces left on the
remote are no worry: as with the record's journals, only what changed is
new — eulock only seals and opens; otherwise it works like the record.

## 5. Built (2026-11-18) — tested on the JVM, not yet on a device

**The door (streaming, never a giant Bundle or socket line).**
- Phone (`eu-seam` `EuBackup`): eulock opens
  `content://com.eumeter.<app>.family/backup` ("r"). The app's family door
  (`EuFamilyProvider.openFile`) returns the read end of a reliable pipe and
  writes its export into the other end on its own thread, as a plain tar
  (`eu-common` `EuTar`), through a 64 KB buffer. An export that fails
  half-way closes the pipe WITH the error, so eulock's read fails too; the
  tar's end blocks make a cut-off stream evident besides. Restore is the
  same the other way (`…/restore`, "w"), then a `restoreStatus` call. Only
  eulock (by the package Android names) is let in. An app offers it by
  answering `EuOffers.backup` / `restore`; hello lists them by itself.
- Desktop (`eu-desk` `DeskBackup`): eulock makes a private work folder
  (`~/.cache/eulock/work/<random>`, 0700) and asks
  `{"op":"backup","dir":…}` over the family socket; the app writes
  `backup.tar` there (temp name, renamed when whole) and answers
  `{ok,file,bytes}`; eulock streams it into sealed pieces and deletes it.
  Ops are refused for any folder outside eulock's work folder. Only running
  apps can answer; one that isn't is said so on its row.

**Who offers it.**

| App | Phone | Desktop | What |
|---|---|---|---|
| eumeter | `RecordBackup` | `FamilyDoor` `backup` | the record folder as it stands, file by file (DocumentsContract walk, one query per folder; sizes from the opened file); not `eusuite/`, dot-names, temp files |
| eumessages | `FamilyOffers` | `Store.writeBackup` | messages.db by VACUUM INTO (a consistent snapshot; older phones: a copy under an exclusive lock, log folded in), media, faces, settings |
| euweather | `FamilyOffers` | — | places and settings (preferences), history, carry folder; not the forecast caches |
| others | — | — | "can't be protected yet" |

App-data restore (eumessages, euweather) is staged beside the data and put in
place when the app next starts (`App.onCreate` / eumessages desktop's main),
the data it replaces set aside (`eu-restore/before-<time>/`), never deleted.

**Sealing, pieces, versions** (`eulock-core` `core/protect/`).
- Keys from the words by the vault's own HKDF rule, one per purpose:
  `backup-key` (AES-256-GCM), `backup-chunk-id` (HMAC names), `backup-chunker`
  (the cutting table). The vault key never opens a backup.
- Cut by content (a gear rolling hash: 32 KB min, ~128 KB average, 256 KB
  max, under eusync's 512 KB carry limit after sealing), so an edit only
  makes new the pieces around it; fixed-size pieces would all shift after an
  insert. Each piece is deflated if that helps, sealed (`EUB1`, bound to its
  name), stored once as `<app>/<device>/chunks/<keyed id>.euc`; the version's
  sealed list (`versions/<UTC stamp>-<rand>.eum`) is written LAST. Every file
  is written once under a unique name: nothing for eusync to merge or choose.
- Kept: the newest version of each of 7 days, 4 weeks, 12 months (that have
  one; adjustable 7/4/12 · 14/8/24 · 3/2/6). Pruning removes lists not kept,
  then pieces no kept list needs — and no piece at all if any list there
  can't be opened.
- Destinations: a picked folder's `backups/` (SAF on the phone, a path on the
  desktop; never eumeter's record folder itself) and eulock's carry folder
  `backups/` (phone `files/carry/backups` through `EuCarry`, desktop
  `~/.local/share/eulock/carry/backups`), carried as `eusuite/eulock/backups/…`.
  Note: eusync's suite pass never deletes, so pruned files stay on the remote
  until it learns deletions.
- Runs: once a day per app, when eulock opens, and on the phone every few
  hours in the background (`ProtectWorker`). Backups run while eulock is
  LOCKED: the backup keys (not the vault's) are kept on the device —
  phone: sealed by a keystore key without fingerprint; desktop: a 0600 file.

**Restore.** Settings › Protect › Restore: every app found in the chosen
folder and eusync's, its versions (date, device, size). eumeter: into a NEW,
EMPTY folder the person chooses (eulock writes the files; a non-empty folder
is refused), then they choose it in eumeter. Others: handed to the app
through its door. Every piece's seal, name and size and the whole stream's
keyed check are verified; nothing that fails is passed on.

**Tests**: `EuTarTest`, `DeskBackupTest`, `ProtectTest` (keys, content-defined
cutting, round trip over two stores, dedupe, tamper/move/other phrase,
pruning schedule, unreadable list stops pruning, a 96 MB stream piece by piece,
a failed export writes no version), `ProtectFlowTest` (desktop end to end),
eumessages desktop `BackupTest`.

**Not yet**: eulock's tray icon showing a failure (the row and a notice on
opening say it); eusync's suite pass carrying eulock's folder (carrier stage 8);
Recover.java opening backups; running on a real phone.
