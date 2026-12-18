# eusafe protects the family's data (design, 2026-11-18)

Jim, 2026-11-18: "want an easy way for eusafe to secure the record and
phone etc. … a backup system for all eu apps, eumeter being the main
priority … eumessages and such too … opt in to any specific apps and ask
again if a new one is installed, enable but don't force blanket accept …
easy to add new ones. eusync and eusafe of course work tightly together."

This builds on [EUSAFE.md](EUSAFE.md). Its rules stand: never forced,
manual until trusted, eusync never holds a content key, a lost key is lost
data. Stages P1–P3 are built (2026-11-18, §5), and P4's sealed carry for
eumessages (2026-12-19, §6); none of it has run on a real device yet.

## 1. What "protect" means here

There are two different things, and they shouldn't be confused:

1. **Sealed backups** (proposed first). eusafe keeps encrypted, versioned
   copies of each protected app's data, sealed with the key behind the
   24 words.
   - A lost phone, a broken laptop, a bad sync or a mistaken delete can then
     be undone, on any device, with the 24 words.
   - Nothing about how the apps work changes.
2. **Sealed at rest and in transit**: the data itself encrypted where it
   lives and wherever eusync carries it. That is EUSAFE.md's encrypted rooms
   and sealed carry folders, already planned room by room and app by app.
   - For the main record it would also lock out the person's own tools that
     read it (desktop, Obsidian, plain files). It stays a later, per-room
     choice.

## 2. Sealed backups

- **eusafe › Protect**: a list of the family apps installed on this device,
  each with a switch. Every switch starts off; there is no "protect
  everything" without seeing the list.
  - When a new family app is installed, eusafe shows it at the top of the
    list as "New: not protected yet" the next time it is opened.
  - eusafe never interrupts another app, and no other app prompts.
- **What each app gives**: a `backup` offer on its family door (phone seam,
  desktop socket) that returns its own export.
  - **eumeter**: the record (data.json, journals, rooms, cabinets, sealed use
    files), streamed rather than read whole into memory (data.json is
    around 12 MB, and a whole copy in memory has crashed the phone before).
  - **eumessages**: its database export.
  - **euweather**: places, settings and history.
  - **eusafe**: its vault already is sealed and carried.

  An app with no `backup` offer shows as "can't be protected yet".
- **Sealing**: each backup is sealed with a key derived from the vault (the
  24 words), using eusafe-core's existing sealing. eusync carries only the
  sealed files and can't open them.
- **Where**:
  - In `<record>/eusuite/eulock/backups/<app>/<device>/<date>.sealed`,
    carried by eusync like every carry file (EUSUITE.md).
  - And/or in a folder the person picks, such as a USB stick or a second
    cloud.
- **Versions**: daily for the last week, weekly for a month, monthly for a
  year, adjustable. Backups are cut into pieces so unchanged parts aren't
  sent again.
- **Restore**: on a new device, enter the 24 words in eusafe, choose an app
  and a date, and it is handed to the app through its family door, so the
  app writes its own data.
  - eumeter restores into a new folder, never over the live record, and the
    person then chooses it.
- **Tells the truth**: each app's row says when it was last protected and
  where. If a backup fails, the row says so plainly the next time eusafe is
  opened, and eusafe's tray icon on the desktop shows it.

## 3. Stages

| Stage | What |
|---|---|
| P1 | eusafe › Protect, eumeter's `backup` offer (streamed), sealed backups to a picked folder, restore into a new folder |
| P2 | Backups carried in `eusuite/eulock/backups` by eusync; versions kept by the schedule above |
| P3 | `backup` offers in eumessages, euweather, eufiles, eusync (settings, without its tokens) |
| P4 | Sealed carry for eumessages (built 2026-12-19, §6); encrypted rooms (EUSAFE.md, not built) |

## 4. Decided

Jim, 2026-11-18: sealed versioned backups first, including eumessages;
and the way to seal the record itself worked out and built, but not
deployed, behind a developer switch that is off and hidden
([RECORD_SEAL.md](RECORD_SEAL.md)).

Jim, 2026-11-19: backups must run without unlocking the whole vault
(so the backup keys stay on each device, as built). Old pieces left on the
remote are no worry: as with the record's journals, only what changed is
new — eusafe only seals and opens; otherwise it works like the record.

## 5. Built (2026-11-18) — tested on the JVM, not yet on a device

**The door (streaming, never a giant Bundle or socket line).**
- Phone (`eu-seam` `EuBackup`): eusafe opens
  `content://com.eumeter.<app>.family/backup` ("r"). The app's family door
  (`EuFamilyProvider.openFile`) returns the read end of a reliable pipe and
  writes its export into the other end on its own thread, as a plain tar
  (`eu-common` `EuTar`), through a 64 KB buffer. An export that fails
  half-way closes the pipe WITH the error, so eusafe's read fails too; the
  tar's end blocks make a cut-off stream evident besides. Restore is the
  same the other way (`…/restore`, "w"), then a `restoreStatus` call. Only
  eusafe (by the package Android names) is let in. An app offers it by
  answering `EuOffers.backup` / `restore`; hello lists them by itself.
- Desktop (`eu-desk` `DeskBackup`): eusafe makes a private work folder
  (`~/.cache/eusafe/work/<random>`, 0700) and asks
  `{"op":"backup","dir":…}` over the family socket; the app writes
  `backup.tar` there (temp name, renamed when whole) and answers
  `{ok,file,bytes}`; eusafe streams it into sealed pieces and deletes it.
  Ops are refused for any folder outside eusafe's work folder. Only running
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

**Sealing, pieces, versions** (`eusafe-core` `core/protect/`).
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
  desktop; never eumeter's record folder itself) and eusafe's carry folder
  `backups/` (phone `files/carry/backups` through `EuCarry`, desktop
  `~/.local/share/eusafe/carry/backups`), carried as `eusuite/eulock/backups/…`.
  Note: eusync's suite pass never deletes, so pruned files stay on the remote
  until it learns deletions.
- Runs: once a day per app, when eusafe opens, and on the phone every few
  hours in the background (`ProtectWorker`). Backups run while eusafe is
  LOCKED: the backup keys (not the vault's) are kept on the device —
  phone: sealed by a keystore key without fingerprint; desktop: a 0600 file.

**Restore.** Settings › Protect › Restore: every app found in the chosen
folder and eusync's, its versions (date, device, size). eumeter: into a NEW,
EMPTY folder the person chooses (eusafe writes the files; a non-empty folder
is refused), then they choose it in eumeter. Others: handed to the app
through its door. Every piece's seal, name and size and the whole stream's
keyed check are verified; nothing that fails is passed on.

**Tests**: `EuTarTest`, `DeskBackupTest`, `ProtectTest` (keys, content-defined
cutting, round trip over two stores, dedupe, tamper/move/other phrase,
pruning schedule, unreadable list stops pruning, a 96 MB stream piece by piece,
a failed export writes no version), `ProtectFlowTest` (desktop end to end),
eumessages desktop `BackupTest`.

**Not yet**: eusafe's tray icon showing a failure (the row and a notice on
opening say it); eusync's suite pass carrying eusafe's folder (carrier stage 8);
Recover.java opening backups; running on a real phone.

## 6. P4 built (2026-12-19): the phone's messages carried sealed (tested on the JVM, not yet on a device)

Jim, 2026-11-17: "messages from phone to desktop through eusync as a searchable record". Until now the phone's
history reached the computer only over the paired Bluetooth link; eusync's list said "waits until eusafe can seal
them" (EUSUITE.md rule 6). Now:

**What travels.** The phone's chats (every message eumessages writes down, calls aside, as the link sends them)
and its answer-later list, and their deletions. Nothing else of eumessages (settings, pictures, faces, drafts).

**The switches, both off until switched on.**
- Phone: eumessages › Settings › Computer › **Carry with eusync**. Shown only while eusync on the phone offers
  `carrier`. Off: nothing is written, the carry door answers nothing, the key is forgotten.
- Computer: eumessages › Settings › Phone › **Through eusync** ("Show the phone's messages carried by eusync").
  Off: no carry folder is made here (eusync keeps what it carried in its own folder), nothing is opened, the key is
  forgotten.

**Keys: where they live, who has them.**
- eusafe derives, at every unlock and from the words just opened, a root `HKDF(phrase, "eulock/v1", "carry-root")`
  and from it one key per app, `HKDF(root, "eulock/v1", "carry-key/<app>")` (eusafe-core `ProtectKeys.carryKey`),
  today for `eumessages` alone (eu-common `SealedCarry.KEYED_APPS`). Every device of the same words gets the same
  key, so **the 24 words are never typed for this**: eusafe has to be unlocked once on each device after the switch
  is on. The root is never kept: Protect's kept backup keys (`export`/`import`) carry none.
- eusafe hands it (`ProtectPlatform.handCarryKeys`, called from `ProtectModel.opened`) only to an app whose hello
  offers `carryKeyWanted` (the app says so while its switch is on and it holds no key) or, since the fresh review
  (R6), `carryKeyHas` (it holds one: handed again, so the key follows the words), by `carryKeyIn` through the
  app's own door: on the phone the family seam, after checking the provider is the app's own package and signed as
  eusafe is; on the computer the app's socket in the person's runtime folder. On the computer eumessages may also
  ask eusafe `carryKeyAsk`, which makes an open eusafe hand it again the same way (never in the answer).
- eumessages keeps it on the device, as Protect keeps its backup keys (decision of 2026-11-19): phone
  `files/carry-key.bin` sealed by a keystore key of eumessages' own (no fingerprint: the journal is written while
  the phone is locked); computer `~/.local/share/eumessages/carry.key`, 0600 in a 0700 folder. Never in the carry
  folder, never handed to eusync. **eusync never holds a key.**
- The key opens eumessages' carry only: from its 32 bytes, seal = HMAC(key, "eu-carry seal"‖1) for AES-256-GCM, and
  a public key id = HMAC(key, "eu-carry id"‖1)[0..8].

**Sealed with what, laid out how** (eu-common `SealedCarry`, eumessages `shared/ThreadCarry.kt`).
- One append-only journal per phone (`CarryJournal` lines: `{uid, at, by, data|gone}`), every line sealed:
  `EUC1 <keyId> <base64(nonce ‖ AES-256-GCM ‖ tag)>`, associated data `EUC1 <keyId> eumessages/threads/<device>`.
- Phone: `files/carry/threads/<device>.eucl`, then `<device>.2.eucl`, … of at most 256 KiB (only the last grows).
  eusync carries it as `eusuite/eumessages/threads/…`, and on the computer to `~/.local/share/eumessages/carry/threads/`.
- uids: `m:<epoch>:<row>` (the link's own store epoch and row: "Delete all" starts a new epoch, and every message
  of the old one gets a `gone` line), `l:<app>\0<key>` for the answer-later list. `at` only ever grows on a device.
- What the phone has carried (row → a hash of the message) is kept beside, in `files/carry-state/`, never in the
  carry folder: new rows are written as they come (the store's changes, debounced 20 s; and as eusync lists the
  folder), deletions by comparing row numbers every time, changed words every six hours, the later list every time.

**On the computer.** `DeskCarry` reads every minute while on: each file from where it was left
(`carry-read.properties`), whole lines only, and lands each message through the store's own `ingest` (history: never
news, never counted unread), so the dedupe is the Bluetooth link's own (same conversation by app and key, same
time, sender and words, or the three-minute twin): **one copy each**. The `carried` table keeps, per uid, the newest
`at` applied and the row it landed on; a changed message updates that row, a `gone` line deletes that row (only
that row: a message the computer alone heard stays). Mail follows the link's rule (only while mail shows by
itself). Everything lands in `messages.db`, so it is found by the same search as everything else.

**Deletions: decided.** A message or conversation deleted on the phone (or "Delete all") is deleted on the computer
too, by a `gone` line: the history is the phone's, and a deletion is the person's word about it. A deletion on the
computer is the computer's alone (nothing travels back to the phone).

### Attacks, and their answers (a cold re-read of the diff as an attacker, 2026-12-19)

| Who | Tries | Answer |
|---|---|---|
| The cloud holder / eusync | read the messages | Every line AES-256-GCM sealed; uids, times, senders, words inside the seal. Seen: a key id (one per person), a random device id, sizes, counts and times of writes (roughly how many messages, when). Test `eusyncSeesOnlySealedBytes` |
| The cloud holder | edit a line, cut one short, add one | Fails its tag and is left out, counted and said in Settings (`tamperedOrMovedLinesAreRefused`); a line cut off waits for its end. Making a valid line needs the key |
| The cloud holder | move a line into another device's file, another app's folder, another kind | The file's scope is in the associated data, and the opened line's `by` must be the file's device: refused |
| The cloud holder | put an older copy of a file back (rollback), replay old lines | The computer re-reads a shrunk file from its start; per uid only a line newer than the one applied counts, so a deleted message never comes back and an edit is never undone (`deletionCarriedAndAnOlderFilePutBackUndoesNothing`) |
| The cloud holder | withhold or delete files, overwrite the phone's own journal with an older one through eusync | Can't be stopped (as for every carry file): messages or deletions then don't arrive, and lines lost from the phone's own file are not written again until they change. Nothing wrong is shown; nothing is read |
| The cloud holder | a huge file to exhaust the computer's memory | A file longer than the phone's door hands (512 KB) is not read (`aLongMessageStillFitsTheDoorAndAnOversizedFileIsNotRead`); a long message is cut to 60 000 characters so the phone's own lines always fit |
| Another of the person's eusync devices | read | It is the person's: with eusafe unlocked there once, it can. A device revoked in eusync (revoked.json) that keeps reaching the remote keeps the key: there is no key rotation short of new words (below) |
| A non-family app on the phone | take the key, read the folder, plant a key | The folder is in eumessages' private files; the door answers only family-signed callers (FAMILY_SEAM), the carry methods only eusync, `carryKeyIn` only eusafe. An app squatting `com.eumeter.eumessages.family` while eumessages is not installed is refused by eusafe (provider package and signature checked; since the fresh review, R1, by every seam caller) |
| A stolen laptop, eusafe locked | read the history | The key file is 0600, but anyone with the disk has `messages.db`, where the carried messages are landed in plain, as everything eumessages keeps on a computer is: disk encryption is what protects it, as before. With the key and the person's cloud access a thief could also read lines carried later: revoke the device in eusync, and (until keys rotate) know that only new words cut it off |
| A same-user program on the computer | ask eusafe for the key, pose as eumessages | eusafe only ever hands the key to eumessages' own socket; a program squatting that socket while eumessages is not running would get it. (Since the fresh review, R6, a different key handed at the socket replaces the one held: a program that can write to the socket can write `carry.key` too.) On the computer the person's own programs are trusted as the person (the same holds for Protect's 0600 key file and for `messages.db`) |
| A room invite / a shared room | get the messages | `eusuite/` is never under `rooms/` and never in an invite (EUSUITE.md rule 7); eumessages' carry goes nowhere else. Only between the person's own devices |
| eusafe recovered with other words | old lines | Lines under another key are counted and said ("sealed under other recovery words"); the phone, given the new key, carries everything again under it |

**Files** (for a separate reader): `eu-common/src/main/kotlin/com/eumeter/common/SealedCarry.kt`;
`eusafe-core/src/main/kotlin/com/eumeter/keys/core/protect/ProtectKeys.kt` (`carryKey`);
`eusafe-ui/kotlin/com/eumeter/keys/ui/Protect.kt` (`handCarryKeys`, `giveCarryKey`),
`eusafe-ui/kotlin/com/eumeter/keys/ui/ProtectScreens.kt` (`opened` → `handCarryKeys`);
`eusafe/src/main/kotlin/com/eumeter/keys/AndroidProtect.kt` (`giveCarryKey`, provider check);
`eusafe-desktop/src/main/kotlin/com/eumeter/keys/desktop/DesktopProtect.kt`, `…/Main.kt` (`carryKeyAsk`);
`eumessages/src/main/kotlin/com/eumeter/eumessages/shared/ThreadCarry.kt` (writer and reader, both devices);
`eumessages/src/main/kotlin/com/eumeter/eumessages/PhoneCarry.kt`, `FamilyOffers.kt`, `Store.kt` (`carrySource`),
`App.kt`, `MainActivity.kt` (`CarrySettings`); `eumessages-desktop/src/main/kotlin/com/eumeter/eumessages/desktop/DeskCarry.kt`,
`Store.kt` (`carried`, `carrySink`, `ingest(history)`), `Main.kt` (socket, Settings), `Link.kt` (`carry`);
`eusync-core/src/main/kotlin/com/eumeter/eusync/core/WhatTravels.kt`.

**Tests**: eu-common `SealedCarryTest` (3), eusafe-core `CarryKeyTest` (3), eusync-core `WhatTravelsTest` (+1),
eumessages-desktop `CarryThroughEusyncTest` (10: round trip phone writer → sealed files → computer store, searched,
never unread; eusync sees only sealed bytes; tamper and moved lines refused; other key said; rollback/replay undoes
nothing; deletion and "Delete all" carried; one copy beside the Bluetooth link's; off until switched on; the key
wanted, taken, kept 0600, forgotten when off; long messages and oversized files).

### Fresh review, 2026-12-19 (a reader who did not write P4, as each attacker; Jim's rule of 2026-12-15)

Read from the code of b27d7bc6 and what it stands on (eu-seam, eu-desk's socket, eusync's carrier, eusafe-core),
not from the table above. Fixed where the answer was clear; each fix has a test that failed before it.

| # | Attacker | What went wrong, concretely | Severity | Now |
|---|---|---|---|---|
| R1 | A non-family app on the phone | **Older than P4, and wider than reported.** `EuSeam.call` and `EuBackup` reached whatever app answers at `com.eumeter.<name>.family`. Android keeps an authority unique, not reserved: while a family app isn't installed, any app may register it, even under that app's own package name (which is then in our `<queries>` and visible). It then received eusync's carried files for that app (`carryWrite`), fed eusync files of its choosing to carry to the person's other devices (`carryRead`), received **eusafe's opened backup stream** on a restore (`restoreInto`), the computer's messages from the Bluetooth link (`LinkFamily.IN`), and any other seam call's data. Only P4's `giveCarryKey` checked | High | Fixed in one place: `EuSeam.isFamilyDoor` (the provider must be declared by the app's own package, and that package signed as the caller is: `checkSignatures`, which matches across the family's v3 lineage debug → release, never one hard-coded certificate), checked by `EuSeam.call` for every call and by `EuBackup.openBackup` / `restoreInto`; `AndroidProtect.giveCarryKey` uses it too. eu-seam `FamilyDoorTest` |
| R2 | Another device holding the key (a second phone; one stood down in eusync, which keeps the key: it comes from the words) | Lines in its *own* file, for *this* phone's uids (`m:<epoch>:<row>`, epochs readable in the journal it can open): the computer kept uids without the device, so it could delete or rewrite this phone's messages on the computer, and a line dated `Long.MAX_VALUE` froze a uid so the phone's own later edits and deletions never applied again | Medium | Fixed: the computer keeps each uid under its writing device (`ThreadCarry.sinkUid`: `m:<device>:…`, `l:<device>:…`); a device's lines reach only its own. `anotherKeyHolderCantDeleteChangeOrFreezeThisPhonesMessages`. What remains: such a device can still add lines under its own name (made-up messages into a conversation); only new words cut it off, and with R6 the key now follows them |
| R3 | The person restoring eumessages from an eusafe backup (new phone, reinstall) | The backup held `files/carry-key.bin` (wrapped by a keystore that isn't on the new phone), `files/carry-state/`, `files/carry/` and the journal name (in prefs). Restored: the key file couldn't be opened but counted as held, so no key was ever wanted: **carrying stopped silently** while Settings still counted messages. Switched off and on beside the old phone: two phones wrote the same file with the same uids, and the computer overwrote one phone's messages with the other's | Medium | Fixed: the carry is left out of eumessages' backup (`ThreadCarry.keptOutOfBackup`), the journal name lives in `carry-state/` (no longer prefs), and a key file that can't be opened is dropped so a key is wanted again (`PhoneCarry.hasKey`). A restored phone starts as a device of its own; the computer keeps one copy of each message. `theCarryNeverGoesIntoABackup` |
| R4 | (integrity, no attacker needed) | The computer's `msg` numbers are used again (no AUTOINCREMENT). A carried uid pointed at its row for ever: the row deleted here and its number taken by a message heard here alone (any conversation), the phone's later deletion or edit of that uid deleted or rewrote that other message | Medium | Fixed: a trigger unlinks a carried uid from a row deleted by any path (`carried_unlink`). `aNumberTakenAgainHereIsNeverReachedByThePhonesLaterLines` |
| R5 | (integrity) | The same on the phone: the newest message deleted and the next one taking its number between two runs. No `gone` was written, the new message waited for the six-hourly look-over, and then the computer changed the old row's words **inside the old conversation** (a message shown in the wrong chat) | Low–medium | Fixed both ends: the writer compares the last 64 carried rows every run (`ThreadCarry.TAIL`); the computer, told a uid now belongs to another conversation, deletes the old row and lands the message where it belongs. `aPhoneRowsNumberUsedAgainLandsInItsOwnConversationAtOnce` |
| R6 | Someone who saw the old 24 words (the reason to recover eusafe with new ones) | eumessages never took a new key once it held one (phone and computer refused "has-key"), so after a recovery with new words the phone **went on sealing under the old words' key** until the switch was turned off and on, readable by whoever had the old words and the cloud. The table above said otherwise | Medium | Fixed: an app holding a key says `carryKeyHas` in hello, eusafe hands the key again at each unlock, and the app takes a different one in place of the old (the same one changes nothing); the writer then seals everything again under it, the computer reads everything again. On the phone only eusafe can hand it (signature-only door, package named by Android); on the computer whoever can write to the socket can already write `carry.key`. `aKeyFollowsTheWords`, eusafe-desktop `CarryKeyHandTest` |
| R7 | The cloud holder | A tiny file named `<phone>.999999.eucl` in the folder: eusync put it in the phone's carry folder, the writer went on at the number after it, `…1000000.eucl`, a name no reader (nor the writer) takes: the phone carried nothing readable again, silently | Low | Fixed: the writer continues only its own run from `.eucl` without a gap. `SealedCarryTest.aFilePutFarOnIsNotContinued` |
| R8 | (robustness) | A validly sealed line the store couldn't land (an exception in the sink) stopped that reading before its offsets were kept: every line after it, in every file, waited for ever | Low | Fixed: each line is landed on its own; one that fails is counted as refused. `oneLineThatCantBeLandedNeverStopsTheLinesAfterIt` |

Looked at and found sound (no change): AES-256-GCM with a fresh 96-bit random nonce per line (far below the 2³²
lines per key where random nonces would matter); seal and id keys separated by HMAC labels, and the carry key by its
own HKDF label from the vault's and the backups'; the key id is a keyed hash (says nothing of the key) and compared
in constant time; nothing is parsed before the tag but the three fields and base64; every file read whole is at most
512 KB, offsets are Longs; the scope (app, kind, device; device names `[A-Za-z0-9_-]`) is in the associated data
and the opened `by` must match; the worst line a phone can write still fits the door (`theLongestLineAPhoneCanWriteFitsTheDoor`;
the answer-later title and note are now cut too); carried history raises nothing (`ingest(history)`: no unread, no
unarchiving); eusafe's root never leaves it and isn't in the kept backup keys; the suite pass runs only for the main
record and stands down when this device is revoked; `eusuite/` never goes into a room.

Accepted, said plainly:
- **The person's own programs on the computer** (squatting `eumessages.sock` while eumessages isn't running, racing
  it, reading `carry.key`): same user, same trust, as for `messages.db` and Protect's key file. Not for us.
- **A stolen laptop**: `carry.key` is readable with the disk, as `messages.db` already is; disk encryption is what
  protects either. With the person's cloud access too, it reads later lines until new words (R6 now makes new words
  take effect at the next unlock on each device).
- **The cloud holder's availability attacks** (withhold, delete, truncate, roll back the phone's own journal through
  eusync, fill the folder): nothing false is shown and nothing is read, but lines can fail to arrive. Not
  preventable by sealing.
- **Other providers outside the family seam** (eumessages' `com.eumeter.app.messages`, euhome's `usage`/`notifs`/`widgets`):
  read-only bonuses (a squatter could show made-up chat shortcuts); left as they are, named here for the next pass.

**Not yet**: key rotation without new words (with new words the key now follows, R6); the phone app asking eusafe again while eusafe is already open (it
waits for the next unlock; the page says "unlock it once"); the computer's own messages going to the phone; pictures;
running on a real phone.

