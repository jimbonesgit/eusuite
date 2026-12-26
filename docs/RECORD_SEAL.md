# Sealing the record (design + codec, 2026-11-18) — BUILT, NOT DEPLOYED

**Reviewed 2026-12-21:** [RECORD_SEAL_REVIEW_2026-12-21.md](RECORD_SEAL_REVIEW_2026-12-21.md), 48 findings, none refuted: not ready to deploy.

Jim, 2026-11-18: sealed versioned backups first ([EUSAFE_PROTECT.md](EUSAFE_PROTECT.md)),
and "work in how to seal the record, built but not deployed — behind a
developer/testing switch that is off and hidden". This is that: the format,
the codec and its fault tests in `eusafe-core` (`core/seal/RecordSeal.kt`,
`RecordSealTest`). **No app reads or writes a sealed record.** Nothing in
eumeter's storage, eusync or any screen calls it.

It builds on [EUSAFE.md](EUSAFE.md) §5–§9 and keeps every rule there: never
forced, manual until trusted, eusync never holds a content key, a lost key
is lost data.

## 1. What is sealed

| | Sealed? | Why |
|---|---|---|
| File contents (data.json, standing notes, room files, cabinets, use CSVs, audio) | yes, as `<name>.enc` | the content is the point |
| Journal rows (`journal/<writer>.jsonl`) | yes, line by line (`ER1 …`) | append-only must stay append-only |
| Journal header line | no (plain JSON, marked `"seal":"ER1"`, key id) | an older app must refuse the file, not read it as empty |
| Writer ids and row stamps in journal lines | no | eusync's gap detection and the watermarks work without a key |
| File and folder names, sizes, times | no | a sync tool needs them; they show activity patterns (EUSAFE.md §10) |
| Room folder names | no (they are uids) | the room's NAME is a row inside, sealed |

Distinct names (`.enc`, `ER1`) mean an older reader never mistakes a sealed
file for a plain one.

## 2. Formats

**A file** (`SealedFile`): a 32-byte plain header (`EUS1`, version, segment
size, key id, a random 16-byte salt), then 64 KB segments, each AES-256-GCM
with its tag. Per-file key = HKDF(record key, salt, "eus1 file" ‖ 0 ‖ the
file's plain name as its folder knows it, UTF-8), so a sealed file put
under another's name does not open (bound 2026-12-25, before anything
depends on the format: until then whoever carried the folder could swap two
sealed files of one record and both opened); nonce =
segment number + a last-segment flag (the STREAM construction); AAD = the
header. A cut, reordered, repeated, extended or bit-flipped file fails;
it is never read as a shorter one. Streamed both ways, never whole in memory.

**What the bound name means for copies and renames** (2026-12-25, docs/EUSAFE.md
§14.51). The name is bound byte for byte, so a sealed file opens under the
name it was sealed with and no other:

- **A sync tool's conflict copy** ("data (conflicted copy).json.enc",
  "data.sync-conflict-….json.enc") does not open under the name it now has.
  Nothing is wrong with it and nothing is lost: it opens under the original's
  name, "data.json", which is what whoever reads it must ask with
  (`SealedFile.input(…, name = "data.json")`), or it is renamed back. The
  error is the same as for a damaged file, because a wrong name cannot be told
  from damage. So before this is deployed the reader of a record must, for a
  file that looks sealed and does not open, try the name the copy was made
  from, and say "a copy of data.json" rather than "damaged".
- **A name written another way** ("é" as one letter or as e and an accent,
  which some disks and sync tools change) is another name, and does not open
  until it is asked for as it was sealed. The record's own names are plain
  ASCII (`data.json`, a room's uid, a writer's id), so this meets only a file
  named by a person. Before deployment such names are to be normalised (NFC)
  on both sides, in the format and not in the reader; `SeventhReaderTest`
  holds the behaviour as it is today.
- **A renamed or moved file** is sealed again under its new name; moving the
  `.enc` file alone is not enough.

**A journal line** (`SealedJournal`):
`ER1 <keyId> <stamp> <base64(nonce ‖ AES-256-GCM(row JSON) ‖ tag)>`, AAD
`"ER1 <keyId> <writer> <stamp>"`. A line moved into another writer's journal
fails; a damaged or torn line fails alone and is counted.

**Primitives**: the platform's AES-GCM and HKDF-SHA256, as the vault and
the backups use. Nothing new.

## 3. Keys

All derived from the phrase, as every eusafe key (salt `eulock/v1`):

- main record ("room zero"): info `record-key`;
- a **personal** room: info `room-key/<roomUid>`, so each room has its own key
  and one room's key opens nothing else;
- a **shared** room: a random key wrapped to each member (envelopes). This
  needs the public-key parts (EUSAFE.md §5–6, Tink, Jim's call). It is
  **not built**; `RecordKey.forSharedRoom` is where it plugs in.

Keys live in memory only, handed to eumeter by eusafe while a thing is
unlocked ("eumeter locks, eusafe opens"). The handing over (phone seam
`KEY_SEAM`, desktop agent socket) is **not built**.

## 4. How eumeter would read and write through it

Sealing sits **at the storage boundary, in the process**: decrypt on read,
seal on write (`SealedFolder`). Above it, everything is plaintext exactly as
today, so:

- **Loading** streams `data.json.enc` through `SealedFile.input`: still never
  a whole-record String (the OOM rule).
- **Merge** (MergeCore, three-way notes, IngestPlanner) needs plaintext and
  gets it: it runs on rows after they are opened, unchanged.
- **Journals** stay one append-only file per writer; each new row is one
  sealed line appended (`SealedFolder.appendRows`), never a rewrite. Rolling
  into segments works as today: lines move whole.
- **Safe writes**: sealed into a temp file, flushed, renamed over — the
  family's SafeFile rule.
- **The phone** keeps every row in `eumeter.db` (app sandbox) and projects
  the folder. Sealing protects the folder (Drive, shared storage); the
  database stays a gate in the app (EUSAFE.md §9, "phone lock depth").
- **Projections** (standing-notes/*.md, quick-notes/) are switched off in a
  sealed record or room: they would be plain copies.

## 5. eusync carries ciphertext only

eusync never holds a content key — a rule, not a setting. It lists, hashes,
uploads and downloads `.enc` files and `ER1` lines like any others; its
change detection stays on local file state; gap detection reads the visible
stamps; it merges `.jsonl` by lines, which works for sealed lines (each line
stands alone). Conflict copies of `.enc` files are kept, and open under the
name they were copied from (§2), not under their own.

## 6. Threat model

**Protects**: someone in the Drive/Google account or on the WebDAV server;
other phone apps reading shared storage; a stolen laptop's disk (with the
desktop record sealed and eusafe locked); a backup or USB copy of the folder.

**Does not protect**: malware running as the person on an unlocked desktop;
a compromised eu app; someone holding the 24 words or an unlocked device;
being forced to unlock; patterns shown by names, sizes and times; the
phone's private database (a gate, see §4).

## 7. Migration

- **Plain → sealed** (`migrateIn`): file by file; each sealed copy is written
  whole, read back and compared before its plain file is removed. Journals:
  the live journal starts a new sealed segment; old plain segments are sealed
  the same way. The folder gets a format mark first (EUSAFE.md §7), so every
  older app refuses it rather than reading it as empty.
- **Sealed → plain** (`migrateOut`): the reverse, plain copy first.
- **While a device is offline**: it meets a folder whose format it doesn't
  know and refuses it (the format guard) until updated; it never writes
  plain files back into a sealed folder.

## 8. Failure modes, plainly

- **A lost key is lost data.** Lose the 24 words and every device that holds
  them, and the sealed record cannot be read, by anyone. The sealed backups
  are sealed with the same words: they don't help then either.
- A damaged file or line fails its check and **stops the run, said
  plainly**; it is left alone, never read as empty, never overwritten.
- A wrong phrase is recognised at once by the key id in each header and line.
- A device that doesn't know sealing refuses the folder (format guard).

## 9. The developer switch

`RecordSealDev.enabled()`: true only when the JVM property
`eu.recordSeal.dev=on` is set **and** the file `~/.config/eusafe/record-seal-dev`
exists. No screen, no default, and no app reads it yet. It is the one place a
test build would turn sealing on, for a throwaway folder only.

## 10. What remains before it could be deployed

1. **Format guard in every app** (EUSAFE.md §7, step 1): eumeter phone and
   desktop, eusync phone and desktop refuse a folder with an unknown format
   mark — shipped one release before anything is sealed.
2. **Key handover**: eusafe ⇄ eumeter (phone `KEY_SEAM` call, desktop agent
   socket), unlock sessions with time-outs, keys in memory only.
3. **eumeter's storage**: route the desktop's folder reads/writes
   (`DesktopStore`, the journal writer, standing notes, rooms) and the phone's
   projection (`BackupUseCase`, ingest) through `SealedFolder` when a folder
   or room is sealed; switch projections off there.
4. **Sealed writes while locked** (alarms, nightly phone-use files): a public
   key per thing — needs the public-key library decision.
5. **Shared rooms**: member envelopes, rotation by the host.
6. **eusync**: carry `.enc` / `ER1` untouched (it already treats them as
   bytes; to be proven in its sync suite), name sealed rows in its digest as
   "sealed" without opening them.
7. **The test matrix** of EUSAFE.md §7 (wrong key, cut-off, mixed epochs,
   older app meets a sealed folder, killed mid-write, offline switch), then
   first use in an unimportant private room, by hand.
8. Recover.java learns `.enc` and `ER1`, so the words + folder still recover
   everything without eusafe.
