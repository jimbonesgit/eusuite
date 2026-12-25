# Where `eusuite/` lives (design, 2026-11-18)

`eusuite/` is where eusync carries the family apps' own data between the
person's devices: euweather's places, eusafe's vault, the family's shared
settings, and later eumessages, people, location. Its job is to make the
apps work as one family across devices. Jim asked for its place to be
thought through and chosen; this is the choice and the reasons.

**Decision: inside the record, at `<record>/eusuite/`, on the remote side
only.** eumeter's existing files stay exactly where they are.

## 1. The three options

| | Inside the record (`<record>/eusuite/`) | Record tidied first (eumeter's files moved under `eumeter/`) | Beside the record (`<parent>/eusuite/`) |
|---|---|---|---|
| Folders to choose on a new device | one | one | two |
| Recovery ("install, enter the 24 words, point eusync at the folder") | one folder brings every app back | the same | two folders, or a half-recovery |
| Drive with the limited `drive.file` access | fine: eusync creates it inside a folder it already reaches | fine | eusync can't create a sibling inside a parent it was never given, so the person picks or makes a second folder |
| WebDAV / server | one path | one path | two paths to keep in step |
| Risk to eumeter's record | none: no eumeter file moves | high: every path in the phone, desktop and eusync code, on devices running older versions, moves at once | none |
| Shared rooms | not affected: rooms are shared as their own folders (`rooms/…`), and `eusuite/` is never inside one | the same | not affected |
| Revocation, conflicts, history | the record's `revoked.json` and digest cover it in the same run | the same | needs its own copy of each |

Tidying the record first would buy only looks, at the price of the riskiest
migration the record could have. Putting it beside the record turns the
family's single folder into two everywhere it shows: setup, recovery,
Drive access, the server. So it goes inside the record.

## 2. The shape

```
<record>/                     ← the folder eusync already carries
  data.json, journal/, rooms/, cabinets/, phone-use/, messages-use/, …   eumeter's, untouched
  revoked.json                 devices no longer welcome: applies to eusuite too
  eusuite/
    README.txt                 what this folder is, in plain words, for anyone who opens it
    family/                    shared by every app, carry journals per device
      devices/<device>.jsonl   each device's name, set once, shown the same everywhere
      look/<device>.jsonl      theme and accent, when an app follows the family's
    euweather/places/<device>.jsonl
    eulock/vault/<device>.eulock
    <app>/…                    each app writes only its own folder
```

Rules:

1. **Remote only.** On a phone, each app's part lives in its own private
   sandbox and reaches eusync through the seam (`EuCarry`). On a computer it
   lives in `~/.local/share/<app>/carry`. **eumeter's local record folder
   never holds `eusuite/`**, so eumeter stays the only writer of what it
   reads, and no eumeter loader, backup or cabinet walk ever meets another
   app's files.
2. **The record's pass leaves `eusuite/` out.** The suite gets a pass of its
   own: `MirrorSync` scoped to `eusuite/` (the same scoping rooms use), with
   `SuiteTree` as the local side.
3. **Same run, its own agreements.** The suite pass runs after the record's,
   in the same run and on the same schedule and connection. If it fails, the
   record's pass still counts. It keeps its own agreements key, so a suite
   change never makes the record walk again.
   **eusafe's vault goes with EVERY run, Quick sync included** (Jim,
   2026-12-20: "the vault SHOULD be synced with quick sync"; before, a Quick
   sync asked for by hand never took the family's part, and a new vault could
   wait an hour with nothing said). `VaultPass` looks at `eusuite/eulock/`
   alone (the header, `vault/`, `files/`, `shared/`; not `backups/`, not
   `with/`), asks the remote folder itself each time, and moves only what
   differs: with nothing new that is 5 listings and no file. Protect's
   backups and the rest of `eusuite/` stay with the full check and the hourly
   pass. A run whose vault could not be carried says so and is not shown as
   plain success. eusafe can ask for it, and asks how it stands, through the
   op `vault` (eu-common `VaultCarry`): the family's door on the phone
   (eusafe alone is answered), the family socket on the computer.
4. **Files that can't conflict.** Every carry file is one append-only
   journal per device (`CarryJournal`), the way the record's journals and
   eusafe's vault work. Nobody is ever asked to arbitrate a carry file.
5. **Apps not on this device keep their files.** They wait in eusync's own
   private folder (`SuiteTree.elsewhere`) and are handed over when the app
   is installed. A file the app has meanwhile written itself is JOINED with
   the waiting one, line by line (2026-12-20: the waiting one used to be
   dropped, and its news with it).
6. **Sealed when sensitive.** An app whose data is sensitive seals its files
   before handing them to eusync. eumessages does since 2026-12-19
   (EUSAFE_PROTECT.md §6): every line of its journal sealed by eu-common
   `SealedCarry` with a key eusafe hands it (one per app, derived from the
   24 words, so every device of the person's has it after one unlock);
   eusync carries `eusuite/eumessages/threads/` and never holds the key.
   Location history will be sealed the same way.
7. **Never in a room.** `eusuite/` is the person's own. It is never under
   `rooms/`, and a shared room's invite never includes it.

8. **Large files are lent, in pieces, in a pass of their own** (2026-12-20, eubooks' books). An app writes `.lent` into its carry
   folder: "this file of mine stands for those pieces" (eu-common `CarryLent`, 500 KB each). eusync lists and reads the pieces out
   of the app's own file; on the phone through `EuCarry` as everything else. What arrives is written as ordinary pieces; the app puts
   them together, checks them, lends its own file and deletes them. A piece's standing is its size alone (its path names its
   content), so nothing is sent back. Taken away everywhere = the pieces go on **empty**, and an empty one wins over a full one when
   both changed. `BooksPass` looks at `eusuite/eubooks/` alone: at once when something waits here, otherwise every 14 minutes;
   lines before pieces; three minutes a run (twenty in a full check), then the next run goes on. A device without eubooks takes none.
9. **What comes from the storage is data, never an instruction** (2026-12-25, docs/EUSYNC_SPEC.md §17). A name that begins with a dot
   is an app's own word on its device: it is never carried, and refused from the storage and at every app's door (`CarryNames`). `.lent`
   is believed only for eubooks (files of its library folder) and eureferences on a computer (PDFs that are what their pieces are named by).

## 3. What changes in code when it is wired

- **eusync (phone and desktop):**
  - Offer `carrier`.
  - Build the `SuiteTree` from each family app's `EuCarry` port (phone) or
    folder (desktop).
  - Run `adopt()`, then the scoped mirror, after the record pass.
  - Keep `eusuite/` out of the record pass's listing on both sides.
  - Name what moved per app in the sync history, using the existing digest.
- **euweather:** nothing more. Its "Carry places with eusync" switch appears
  once eusync offers `carrier`.
- **Later users:** `family/devices` (one device name everywhere), then
  eusafe's vault, then shared places for eumaps and euweather.
