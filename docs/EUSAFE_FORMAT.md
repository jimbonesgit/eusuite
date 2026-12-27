# eusafe: the format, written down

Everything eusafe writes, byte for byte, and every key it derives, so that
someone outside can check it, or read a vault, without reading the code.
Written 2026-12-14 with the hardening suite (docs/EUSAFE.md §14.3); §8, §9
and the figures of §13 changed 2026-12-15, when a typed secret's stretching
became Argon2id (docs/EUSAFE.md §14.5); §15 added the same day, with files
kept with entries (docs/EUSAFE.md §14.8), and §4, §5, §9, §12 and §13 say
what that changed; §17 added the same day, with passkeys (docs/EUSAFE.md
§14.10), and §5, §9, §10, §12, §13 and §14 say what that changed; §18 to §21
added the same day, with sharing (docs/EUSAFE.md §14.11). The code
is `eusafe-core/`; the tests named here hold the code to this page, and two of
the fixture vaults in `eusafe-core/src/test/resources/fixtures/` were written
from this page alone by another implementation (`make_fixtures.py`, Python),
as were the wraps and exports of `fixtures/typed/` (`make_typed_fixtures.py`)
and the vault with files of `fixtures/with-files/` (`make_files_fixture.py`),
and the passkey vectors of `fixtures/passkeys/` (`make_passkey_fixtures.py`),
and the people, the collection and the sealed box of `fixtures/sharing/`
(`make_share_fixtures.py`).

Names on disk still say `eulock` (the app's name until 2026-11-22). They are
part of the format and stay.

Contents: 1 the words · 2 the keys · 3 a sealed line · 4 the folder ·
5 an entry · 6 reading a vault · 7 writing · 8 this device's record ·
9 a sealed export · 10 the browser's bridge · 11 where a password may go ·
12 Recover.java · 13 known limits · 14 weaknesses, ranked ·
15 files kept with entries · 16 the known-breach check · 17 passkeys ·
18 sharing: a person's keys and code · 19 a shared collection ·
20 a sealed page for someone without eusafe · 21 the carry folder

## 1. The words

The vault's one secret is 32 random bytes (256 bits, `SecureRandom`). They are
shown as 24 words exactly as BIP39 shows 256 bits: the 32 bytes, then the
first 8 bits of their SHA-256, cut into 24 groups of 11 bits, each an index
into the BIP39 English list (2048 words; SHA-256 of the list, one word per
line with a newline after each, is
`2f5eed53a4727b4bf8880d8f3f199efc90e58503646d9ff8eff3a2ed3b24dbda`).

Only the word encoding is BIP39's. BIP39's seed derivation (PBKDF2 over the
sentence) is not used: the 32 bytes themselves are the input to §2. Words are
read case-blind, with anything that is not a letter as a separator; a word's
first four letters are enough where they name one word.

Test vectors:

| 32 bytes (hex) | words |
|---|---|
| `00…00` (32 zero bytes) | `abandon` × 23, then `art` |
| `00112233445566778899aabbccddeeff0f1e2d3c4b5a69788796a5b4c3d2e1f0` | abandon math mimic master filter design carbon crystal rookie group knife wrap vehicle bird van hero harvest service toss enter equip truly march basic |

## 2. The keys

HKDF-SHA256 (RFC 5869), extract then expand, from the 32 bytes:

```
PRK    = HMAC-SHA256(key = "eulock/v1", message = the 32 bytes)
key    = HKDF-Expand(PRK, info = "vault-key", 32 bytes)     AES-256 key of every vault line
keyId  = hex(HKDF-Expand(PRK, info = "key-id", 8 bytes))    16 lowercase hex letters, public
```

Salt and infos are the ASCII bytes of the strings shown. Nothing random is
stored: the words alone give both. The key id is written in front of every
line and in `eulock.json`; it says which vault a line belongs to and lets a
mistyped phrase be recognised (and one slip repaired, §12). It is 64 bits of
a one-way function of the phrase and gives nothing of the key.

| 32 bytes (hex) | keyId | key (hex) |
|---|---|---|
| 32 zero bytes | `c60998f8c158339e` | `764032bb61cdea99032bff4c9315cd59537c592121cfa2d50d8b31690ba7c01a` |
| `0011…e1f0` (above) | `912125bcc4f3aaba` | `30c6ddb3c9680b7612cd6f949ba4c5f5e867a079aeb20f217c04ced22f7e17e2` |

Sealed backups of other apps (eusafe › Protect) take further keys from the
same PRK under other infos; they are a format of their own
(`eusafe-core/.../protect/`) and not described here.

## 3. A sealed line

One version of one entry is one line of ASCII text:

```
EL1 <keyId> <base64>
```

three fields with one space between them, where base64 (standard alphabet,
`=` padding) encodes

```
nonce (12 bytes)  ‖  AES-256-GCM ciphertext  ‖  tag (16 bytes)
```

- cipher: AES-256-GCM with `key` of §2, tag 128 bits;
- nonce: 12 bytes from `SecureRandom`, new for every line;
- associated data: the ASCII bytes of `EL1 <keyId>` (the first two fields
  with their one space);
- plaintext: the entry version's JSON (§5), UTF-8, no padding.

`ELD1 <keyId> <base64>` is the same sealing with associated data
`ELD1 <keyId>`: an unsaved editor's text, kept only in the device's private
copy (file `unsaved-editor`), never in the synced folder. Because the tag is
in the associated data, a draft line never opens as a vault line or the other
way round.

A device's private copy may also hold two empty files, `.writing` and `.sending` (what two eusafes on one device lock
in turn), and for a while a file `<deviceId>-<32 hex>.eulock` (in a collection `.eushare`): one save's lines, written
while another eusafe held the turn. They are ordinary lines and are read like any other file's; the next writing puts them
into the device's own file and removes it. None of these is written to the synced folder (docs/EUSAFE.md §14.54).

A line opens as exactly one of: a version; another vault's (`<keyId>` is not
this vault's); a later format's (`EL<n>` with n > 1); damaged (anything else
that is not blank, including a line whose first letters are wrong). A
byte-order mark before the first line and `\r` at line ends are not part of a
line. A golden line and its phrase are in `KeysSealTest.GOLDEN_LINE`.

## 4. The folder

```
eulock/
  eulock.json                  {"kind":"eulock-vault","format":1,"keyId":"<keyId>","created":<ms>}
  README.txt                   what this is and how to recover, in plain words
  vault/
    <deviceId>.eulock          one per device: its sealed lines, one per line, "\n" after each
  files/
    <fileId>.eufile            one per file kept with an entry, sealed (§15); there only once a file was added
```

`<deviceId>` is 16 hex letters, random, new on every install. A device only
ever appends to its own file (§7). Every file in `vault/` whose name contains
`.eulock` and does not begin with a dot is read, whatever the rest of its
name: a sync tool's conflict copy (`… (conflicted copy).eulock`,
`….sync-conflict-….eulock`) is read like any other. A file's name carries no
meaning to the reader; everything is in the lines.

Each device also keeps a private copy of the whole folder (the same layout,
not synced: the phone's app storage, `~/.local/share/eusafe/local/` on the
desktop). The private copy is the device's authority: it reads from it, and
what it holds it puts back if the folder loses it (§7).

`format` in `eulock.json` is the folder's format number, 1. A folder whose
header says more, or whose header is gone and which holds `EL2…` lines, is a
later eusafe's: it is read as far as it can be and never written
(`DamagedInputTest.aNewerFormat…`).

## 5. An entry

The plaintext of a line is one JSON object, one version of one entry:

| key | type | meaning |
|---|---|---|
| `v` | number | the entry format, 1. A larger number (a later eusafe's) is kept as it is. |
| `uid` | string | the entry: 32 hex letters, random. Every version of an entry has the same. |
| `dev` | string | the device that wrote this version. |
| `seq` | number | that device's count of versions written, from 1, over all entries. |
| `at` | number | when, in ms since 1970 on the writer's clock, and never less than 1 + the `at` of the version it replaced. |
| `deleted` | boolean | this version is the entry's deletion (its content is that of the version before). |
| `kind` | string | what it is (below). Absent means `login`. |
| `title`, `user`, `password`, `notes`, `totp` | string | `totp` is a Base32 key or an `otpauth://` address. |
| `urls` | array of strings | web addresses, and `androidapp://<package>` for an app. |
| `fields` | array of `{"name","value","hidden"}` | extra fields, in order. |
| `fav`, `archived` | boolean | kept at the top of home; out of the lists and out of filling (not deleted). |
| `tags` | array of strings | |
| `created` | number, optional | when the entry was made where it came from (an import says so); `at` stays the version's own time. |
| `files`, `nofiles`, `erased` | arrays of objects, optional | the files kept with the entry, those taken off it, those erased for good (§15.2, §15.3). An eusafe that does not know them carries them like any unknown key, and that changes nothing. |
| `passkeys`, `nopasskeys` | arrays of objects, optional | the passkeys kept with a login and those taken off it (§17.1, §17.2). An eusafe that does not know them carries them like any unknown key, and that loses nothing. |
| `imp` | object, optional | `{"id","from","at","dev","seq"}`: this version was written by that import; with `"undo":true`, by its undoing. It counts only when `dev` and `seq` are the version's own, so a copy carried into a later version by an eusafe that does not know the key marks nothing. Not needed to read the vault. |

A version is valid when `uid` and `dev` are not blank, `seq` is a number ≥ 0
and `at` > 0. A line that opens but is not that is reported as damaged.

**Unknown keys are kept.** A new version starts from the JSON of the version
it replaces, so any key this eusafe does not know (top level, nested, or
inside an object of `fields`) is carried into every later version, and an
entry of a kind it does not know is shown with what can be shown, never
offered for filling, and survives marks, deletion, restore and edits whole
(`FixturesTest.whatALaterEusafeWroteSurvivesEveryChangeThisOneMakes`).

Kinds and where their values live:

| `kind` | values |
|---|---|
| `login` | `user`, `password`, `urls`, `totp`, `notes` |
| `note` | `notes` (shown as "Other secret") |
| `password` | `password`, `notes` |
| `wifi` | `password`; fields `Network name`, `Security`, `Hidden network`; `notes` |
| `card` | fields `Cardholder`, `Card number`, `Expires`, `Security code`, `PIN`, `Issuer`; `notes` |
| `bank` | fields `Bank`, `Account holder`, `IBAN or account number`, `BIC or sort code`, `PIN`; `notes` |
| `identity` | fields `First names`, `Last name`, `Birthday`, `Address line 1`, `Address line 2`, `City`, `Postcode`, `Country`, `Phone`, `Email`; `notes` |
| `document`, `server`, `licence`, `membership` | their fields by name (`Kinds.kt`); `server` also `user`, `password` |
| `made` | a password eusafe made for a site and filled or copied, not yet a login: `password`, `urls`, `title` |
| `site` | how passwords are made for one site: fields `Length`, `Capitals`, `Digits`, `Symbols`; `urls`. Holds no secret. |

## 6. Reading a vault

1. Take every line of every file of `vault/`. Blank lines are nothing.
2. Open each (§3). Lines of another vault, of a later format, and damaged
   lines are counted per file and reported, never fatal; an empty file is
   reported as empty.
3. A version's identity is `uid/dev/seq`. The same line in several files is
   one version. Two different lines with the same identity and the same
   content (as JSON, keys sorted) are one version: the line that sorts first
   as text is kept. Two lines with the same identity and **different**
   content are both kept (a device that lost the end of its file and wrote on
   numbered two versions alike; neither is thrown away).
4. An entry is all versions with its `uid`, ordered by `at`, then `dev` (as
   text), then `seq`, then the sealed line itself (as text). The last is the
   entry; the rest is its history. This order is total and the same on every
   device and in Recover.java, whatever order files and lines arrive in
   (`ConvergenceTest`).

Nothing else is state. There is no index, no counter and no file that must
agree with another: a vault is a set of lines.

## 7. Writing

A save appends one line to this device's own file in its private copy
(append, then flush to disk; a new file's folder is flushed too), then
replaces this device's file in the synced folder with the whole of it (a
temporary file `.<name>.part` beside it, flushed, renamed over, the folder
flushed). The private copy is written first: if the folder cannot be reached
the change waits there and is pushed at the next look.

On opening and on every look at the folder (`VaultSession.refresh`):

- the torn end of this device's own file (a last line that has no newline and
  does not open: a crash in the middle of an append) is taken off; an empty
  own file is removed;
- every file in the folder is read line by line, never whole
  (`LineTake`; 2026-12-25). EVERY LINE THAT OPENS IS TAKEN, however many
  there are: a device's honest file has no ceiling, for itself or for the
  devices that read it. The ceilings (32 MB and 100,000 lines:
  `Layout.MAX_FILE_BYTES`, `MAX_FILE_LINES`) count the rest, a line that
  does not open or that the same file held before; past either, reading
  that file stops. The ceilings are for the whole folder together, with
  1,000 lines (1 MB) for each file at least. A LINE THAT DOES NOT OPEN IS NOT
  TAKEN, however few there are (2026-12-26, `EighthReaderTest`): it stays in
  the folder and is counted and said from there;
- files are taken in this order: this device's own, those it holds a copy
  of, those named as a device names its own, the rest. One that cannot be
  read is passed over and said. One that is new here and holds only lines
  held already is not copied;
- of the folder's copy of this device's OWN file, a line with this vault's
  key id that does not open is never taken: this device did not write it.
  Nor is a line of another key id or a later format; up to 1,000 of those are
  left standing in the folder's copy, which is otherwise replaced, as below;
- a file of another device none of whose lines open is not this vault's,
  whatever key id its lines name: it is not copied, not carried on and not
  put back, a copy of it that an earlier eusafe took is removed from the
  private copy, and it is said in one sentence. Lines of a LATER FORMAT
  ("EL2 …") alone are no reason to take it either: a newer eusafe that wrote
  any says so in the header, and then nothing of this is reached. Such a
  file is said in words of its own, and a copy of it this device already
  has is kept here (and not put back). Until 2026-12-25 only a file naming
  ANOTHER key id was left alone, and the key id is in every line for
  anyone to copy;
- lines of this key id that do not open are taken out of the private copy of
  another device's file, and of this device's own where there are more than
  1,000 (an earlier eusafe took them);
- for every other file name in either copy, the private copy becomes the
  union of the two (a cut fragment that is the beginning of a whole line
  present is dropped; found among sorted neighbours, in one pass);
- this device's own file in the folder is replaced by the union when they
  differ; another device's file that is **missing** from the folder is put
  back from the private copy, what of it opens, where the folder lacks one of
  those lines; one that is present is never written (it is its
  owner's);
- lines of other devices' files that this device holds and the folder holds
  in no file (that file was cut short there, or an older copy of it came
  back) are appended to this device's own file, so the folder alone is the
  whole vault again.

A folder holding another vault (another key id, by header or by lines) or a
later format is never written (`DamagedInputTest`). Device ids are never
reused, so two installs never write the same file.

What a crash can leave, and what is done about it, is `CrashSafetyTest`: the
"process" is ended before every step and after every byte of every write.

## 8. This device's record

`device.json` (and a copy written after it, `device.json.bak`, read when the
first cannot be, and brought up to the record whenever the record is read
and the two differ), in the device's private storage (`~/.config/eusafe/`,
mode 0600 in a 0700 folder, on the desktop). JSON: `deviceId`, `keyId`,
`folderRef`, `folderLabel`, `quick`, `pin`, `lockMinutes`, `clipSeconds`,
`recent` (ids of entries last opened), `wordsKept`, `fails`, `quickOffered`,
`clipTold`, `fillAsked`, `healthOldYears`, `breachOn` (the known-breach check
is on for this device: only the JSON word `true` is on), `breachRunAt` (when
a run of it last began here, ms; §16). None of it is needed to recover.
`lockMinutes` is read only as one of 1, 5, 10, 15, 30, 60; anything else
reads as 5 (2026-12-25).

**What a computer seals (2026-12-25; docs/EUSAFE.md §14.35, §14.49).** Two
files the desktop keeps in clear decide something for safety, and any program
of the account can write them: `bridge.json` (the allowed browsers, each with
the program file it was allowed as, `exe`; the switches of the filling, the
SSH agent and the terminal command) and, of `device.json`, `lockMinutes` and
`breachOn`, kept a second time in `device-seal.json` (`lockMinutes`,
`breachOn`, `n`, `seal`). Each carries `seal`, 64 small hex characters, and
`n`, a count:

```
seal    = HMAC-SHA-256(key = HKDF(vault key, salt "eulock/v1", info "local-seal/<label>", 32 bytes), message = text)
label   = "bridge.json" | "device.json"
text    = "v2|device=<deviceId>|n=<n>|enabled=…|offerSave=…|inline=…|suggest=…|forms=…|passkeys=…|lockOnClose=…|sshAgent=…|terminal=…|" +
          each client as "<name>:<tokenHash>:<added>:<exe>", joined by ";"            (bridge.json)
          "v1|device=<deviceId>|n=<n>|lockMinutes=<minutes>|breachOn=<true|false>"   (device.json)
```

`n` goes up by one with every writing, and its last value is kept inside the
vault: one entry per device, uid `seals-<deviceId>`, `kind` that of the
breach check (`seals` in what was written on 25 December; both are read), an
ordinary sealed line (§3, §5) with one field per label whose value is the
count in decimal figures. A file is believed when its seal fits its own text
and its `n` is the vault's count, or higher and the vault then takes it as its
count (a stop between the two writings leaves the file one ahead); otherwise
everything in it that is sealed reads as off (the lock time: the shorter of
what is written and 5). While the vault cannot be written neither file is. The entry is eusafe's own like a site's settings: never listed,
exported, shared, or taken from an imported file, and Recover.java prints it
like any kind it does not know. A `bridge.json` sealed before the count
(`text` beginning `v1|enabled=`, no device, no `n`, no `exe`) is believed
once, where no device of the vault has ever counted one. A device that
travels keeps its own `seals` entry.

The words are never stored. What may be stored is the 32 bytes wrapped for
this device by a typed secret, in `quick` (desktop: a passphrase) or `pin`
(phone: a PIN or passphrase):

```
{"type":"passphrase-argon2id","kdf":"argon2id","m":65536,"t":3,"p":1,
 "salt":<base64 16 bytes>,"iv":<base64 12 bytes>,"blob":<base64>,"digits":<true when the secret is digits only>}

key  = Argon2id(secret as UTF-8, salt, m KiB of memory, t passes, p lanes, 32 bytes out)
blob = AES-256-GCM(key, iv, associated data = "eulock-device <deviceId>", the 32 bytes) ‖ tag (16 bytes)
```

**The stretching.** Argon2id as RFC 9106 defines it: version 0x13, type 2,
no secret key (K) and no associated data (X), tag length 32. `m` is the
memory in KiB (1024 bytes), `t` the number of passes, `p` the number of
lanes; all three are JSON whole numbers. The secret goes in as the UTF-8
bytes of what was typed, with no normalisation (the same characters typed
another way are another secret). eusafe writes `m` 65 536 (64 MiB), `t` 3,
`p` 1 and a 16-byte salt from `SecureRandom`. Test vectors (salt in hex; more
in `fixtures/typed/typed.json`, made with OpenSSL's Argon2id):

| secret | salt | m, t, p | key |
|---|---|---|---|
| `correct horse` | `3ad85d6c339b9dd14cbeb31c0d511560` | 65536, 3, 1 | `6097f8e5c440ac836981e771f9c4c7f04dd8d2fdb665a7d7a4f427dc5f5ada04` |
| `p` | `b6a7ef479cba2a34a2869b38b19944aa` | 8, 1, 1 | `7d92f1c342a58af259dbcf1a5efbac4442064826926a998bb0dfa030817b1dbb` |
| `six lanes` | `e8bd9a7e04bc30d559c7f3c31a9fb976` | 64, 2, 6 | `10dbada447ed572b0fd110c8b36eef0706956fa05842067153132a327fdbebf8` |

**A seal names its own stretching, and a reader refuses what it will not
do.** The cost is in the seal so that it can be raised: a later eusafe writes
larger numbers and every older seal still opens. A reader takes:

- `kdf` exactly the text `argon2id` (another version or variant of Argon2
  would be another name);
- `p` 1 to 16; `t` 1 to 64; `m` at least 8 × `p` (Argon2's own floor) and at
  most 131 072 (128 MiB, twice what is written); and `m` × `t` at most
  1 572 864 (eight times what is written: 1.5 s on the laptop of §13);
- a salt of 8 to 64 bytes, a 12-byte `iv`, a `blob` of 16 bytes or more;
- no `rounds` beside `kdf`.

Anything else (an unknown name, a number outside the bounds, a number
written as text or with a fraction, a field missing or of another type) is
refused before any stretching is done, with the right secret as with a wrong
one (`DamagedInputTest.aSealThatSaysItsStretchingBadly…`, `FuzzTest`). A cost
below what is written is read: only someone who knew the secret can have made
a seal that opens. The cost is not in the associated data and need not be: a
changed cost is another key, and the tag fails.

**Before 2026-12-15** the stretching was PBKDF2, and such a wrap is still
read, never written:

```
{"type":"passphrase-pbkdf2","rounds":600000,"salt":<base64 16 bytes>,"iv":<base64 12 bytes>,"blob":<base64>}

key  = PBKDF2-HMAC-SHA256(passphrase as UTF-8, salt, `rounds`, 32 bytes)
```

with `rounds` 1 to 5 000 000, no `kdf`, and none of `m`, `t`, `p`. A wrap's
`type` and its fields must agree (`passphrase-argon2id` has `kdf`,
`passphrase-pbkdf2` has not). **A wrap that was stretched with PBKDF2, or
with Argon2id at less memory or fewer passes than is written now, is made
again** with a new salt at the written cost the next time the right secret
is typed: the new wrap is opened once with that secret before it replaces
the old one, and the record is then saved as every save is (§8, below). If
that cannot be done (no memory, a disk that cannot be written) the old wrap
stays, still opens, and is tried again at the next unlock.

On the phone that JSON is sealed once more by an AES-GCM key held in the
Android keystore (alias `eulock.pin.<deviceId>`, not extractable):
`{"type":"android-pin","alias":…,"iv":…,"blob":…,"inner":"argon2id/65536/3/1"}`,
where `inner` says in the open how the wrap inside was stretched (absent on
a wrap of before; it only decides whether the wrap is made again). The
fingerprint way in is the 32 bytes sealed by a keystore key that needs the
fingerprint (alias `eulock.quick.<deviceId>`); nothing typed, nothing
stretched. A passphrase is at least 8 characters on the desktop, a PIN at
least 6 on the phone.

`fails` counts wrong tries in a row: none wait for the first 5, then 30 s
doubling to 15 minutes. The wait starts again from its whole length when
eusafe is started again, and is counted by a clock that settings do not move
(`DoorTest`). The 24 words are never made to wait.

## 9. A sealed export

```
{"kind":"eulock-export","v":2,"created":<ms>,"kdf":"argon2id","m":65536,"t":3,"p":1,"salt":…,"iv":…,"blob":…}
```

the same stretching and cipher as §8, with the same bounds, associated data
`eulock-export v1` (for both versions), and the plaintext `{"entries":[{uid, deleted, kind, title, user, password,
urls, notes, totp, fields, fav, tags, archived, history:[{at,password}]}]}`.
`"v":2` is Argon2id. `"v":1`, written until 2026-12-15, is PBKDF2
(`"rounds"`, 1 to 5 000 000, no `kdf`) and is still read. A version and a
stretching that do not go together, or a stretching outside §8's bounds, is
refused in words ("does not say how it was sealed"), never as a wrong
passphrase; a larger `v` is said to be a newer eusafe's. An eusafe of before
2026-12-15 says of a `"v":2` export that a newer eusafe made it. The plain CSV
export is plain: it is the person's choice and said as such where it is made.

**Files.** The export above names no file: its entries have no `files` key,
and the page that makes it says so when the vault keeps any. The export
*with its files* is a ZIP archive, nothing in it compressed:

```
eusafe-export.json           the sealed export above, whose entries then carry "files": the §15.2 objects, keys included
files/<fileId>.eufile        each file's sealed bytes, exactly as the vault holds them (§15.1)
```

**What a reader takes from an export's records of eusafe's own**
(2026-12-15, docs/EUSAFE.md §14.12). An export names `person`, `share`,
`site-…` and breach records as it names entries, and whoever made the file
wrote them. Read back in: a `person` is taken only under the id its two keys
give, never as checked and with no room, unless this vault already keeps
that person, who then stays exactly as this vault has them; a `share` record
and the breach answers are not taken (this vault's own stay); a `site`
record only under a `site-` id. An item whose `uid` names an entry of this
vault that no import brought is shown as going over it before the yes.

**Passkeys** (§17.5): an entry of the sealed export carries its `passkeys`
(the §17.1 objects, keys included, without `at` and `by`), in the plain sealed
export and in the one with files alike.

Nothing is sealed a second time: a file's key is inside the sealed export, so
the export's passphrase opens all of it and nothing else does. The archive
shows what the folder shows (§13: how many files, and their sizes to within
the padding). A file whose sealed bytes the exporting device did not hold is
named in the JSON and absent from `files/`; the exporter says which, and the
importer says so again. Read back in, a file is checked whole (§15.1) before
its entry is written; `files` taken off or erased are not exported. The CSV
holds no file, and says so.

## 10. The browser's bridge (desktop)

A Unix socket, `$XDG_RUNTIME_DIR/eusafe/agent.sock` (mode 0600 in a folder
made 0700; nothing listens if the folder cannot be closed to other accounts,
and the other end must run as this account). One request and one answer per
connection, each one line of JSON. A request has 10 seconds to arrive, may be
384 KB (64 KB until 2026-12-15: a range answer of §16 carried back is up to
256 KB of text before JSON's escapes), and 32 are served at once.

`{"op":"show"}` and `{"op":"status"}` are answered to anyone who can reach
the socket (status says: on or off, locked or not, whether the token is an
allowed one). Everything else needs the switch in Settings and a `token`: 32
random bytes in hex, given once when the person allows a browser in eusafe's
own window, of which eusafe keeps only the SHA-256
(`~/.config/eusafe/bridge.json`, 0600). Lists carry titles and usernames,
never a secret. `BridgeHostileTest`.

Logins (changed 2026-12-15, docs/EUSAFE.md §14.12):

| Request | Answer |
|---|---|
| `pair` `{name}` | After the person's yes in eusafe's own window: `token`. The window shows `name` (letters, figures and ` .-_`, 60 at most) as what the program calls itself, and, apart from it, which program holds the other end of the socket as the kernel says it: its file (`/proc/<pid>/exe`) and process number, read with `ss -Hxp`; or that this could not be told. Errors: `declined`, `busy` (another question is open). |
| `logins` `{url}` | `items: [{id, title, user, totp, matches: true, shared?}]`: the logins saved for the page (§11), those saved for exactly its host first, the person's own before shared ones. `shared` is there only for an entry of a shared collection (§19) and holds with whom, as the person named them (empty: with nobody else yet). |
| `search` `{url, query}` | The same rows with `matches` true or false, for logins whose title, username or address contains `query`. Fewer than 2 characters: no rows. At most 8 rows; at most 60 searches a minute, then the error `slow-down`. |
| `secret` `{url, id, elsewhere?}` | `user`, `password`, `totp` (the code now, or empty). At once only for a login saved for `url`'s site (§11). Otherwise `not-for-this-site`, unless `"elsewhere":true`: then EUSAFE'S OWN WINDOW asks, naming the entry, what it is saved for and the asking site (a login saved for https asked for on that site's http page is said as that), and the answer comes after the person's yes there; `declined` on no or after 120 s, `busy` while another such question is open. Whether the entry is offered on that site from now on is a tick in eusafe's window; `remember` in the request is not read. After 12 different logins have gone out within 5 minutes, each further one is asked about in the same window, matching or not. |
| `check` `{url, user, password}` | One of `known`, `new` (with `held` when the password is one eusafe made here), `complete`, `update` (the title of the person's own login for this site and name), or `shared` (a title) with `with` and `id`: only an entry shared with other people has this site and name. Never a secret. |
| `save` `{url, user, password, title, shared?}` | `saved`: `added`, `updated` or `known`; `queued` when locked. What was typed goes into an entry of a shared collection only when `shared` names that entry's id (the person chose "Update the shared one"); without it a new login of the person's own is made. |
| `keep` `{url, id, user, into?}` | A held password becomes a login, or updates `into`, which is never an entry of a shared collection. |

Identities and cards (2026-12-15; docs/EUSAFE.md §14.7). All four need the
token and eusafe's setting "Fill identities and cards" (`forms` in
`bridge.json`, on by default; `status` answers `"forms":true`, which an
older eusafe does not, and the browser then leaves its own filling alone).
To a paired browser `status` also says `clipSeconds`, after how long eusafe
clears a copied secret, so that the browser clears its own the same way.
Field names are the web's `autocomplete` tokens; a name eusafe does not know
is dropped, at most 40 are read, a value is cut to 400 characters.

| Request | Answer |
|---|---|
| `forms` `{url, top, kinds?: ["identity","card"]}` | `items: [{id, kind, title, line, shared?}]` (`shared` as for `logins`): `line` is an identity's city or a card as "Visa ·· 1111"; never a value. Cards only when `url` and `top` both begin `https://` (`top` must be there as text); else none, and `"cards":"not-https"`. |
| `form` `{url, top, id, fields: [names], present?: [names]}` | `kind`, `values: {name: {v, alt: [other shapes]}}` for the names in `fields` only. `present` names boxes the form has but that are not to be filled; they shape the answer (one street line or two) and get no value. A card: `not-https` unless both addresses are https. An id that is not a kept identity or card: `no-such-entry`. Asked about in eusafe's own window first (answer after the yes, `declined` on no or after 120 s, `busy` while another question is open): a card whose `cc-csc` is asked for, once per card, page and frame, good for 10 minutes (the person may also answer "without the code": then the rest comes without it); any card other than those already given since eusafe started; and an identity past the 12 different entries in 5 minutes it shares with `secret`. |
| `formCheck` `{url, kind, values: {name: text}}` | One of `nothing` (too little, or a card number that fails its check digit), `known`, `new`, `update` (the title of an entry of the person's own) with `id`, `changes` (field names) and `moved` (the street or postcode differs), or `shared` (a title) with `with`, `id` and `changes`: only an entry shared with other people matches. `was` and `now` say, by field name, what the entry holds and what the form says, never a card's number, a code or any hidden field; `was` is left out past the bound on different entries. At most 60 a minute, then `slow-down`. |
| `formSave` `{url, kind, values, into?, shared?, fresh?, code?}` | `saved`: `added`, `updated`, `known` or `nothing`. Locked: `locked`, and nothing is kept for later (until 2026-12-15 it was saved at the next unlock). `cc-csc` is kept only with `"code":true`. Without `into` or `shared` nothing that exists is ever changed. `into` names the entry of the person's own to update, `shared` the shared one; each refuses the other's (`nothing`). `fresh` makes a new identity where one of that name exists. |

The known-breach check (2026-12-15; §16; docs/EUSAFE.md §14.9). Both need
the token. `status` answers `"breach"` (true while the check is on) to an allowed
browser, and leaves the word out for anyone else. eusafe never names an address: the browser builds it from its
own constant host and the five characters, and refuses anything else.

| Request | Answer |
|---|---|
| `breachWork` `{wait?: true}` | `job` (text) and `prefixes`: up to 16 texts of exactly five characters 0-9 A-F, to fetch now; or `"none":true`. With `wait` the question is held up to 25 s for work to come. `breach-off` (an error, at once) while the check is off. Locked: `none`, and eusafe is not brought forward. A prefix handed out and not answered within 90 s is handed out again, three times in all. |
| `breachAnswer` `{job, prefix, body}` or `{job, prefix, error}` | `"taken":true`, or an error: `no-such-job` (the run ended or the vault locked), `not-a-prefix`, `not-asked` (not handed out, or answered already), `not-a-range` (`body` was not a range answer as §16 reads one: that prefix is then given up). `body` is the service's answer as text; without it the prefix counts as not fetched, `error` being why, in the browser's words. The reply never says what was found. |

## 11. Where a password may go

The host of an address is read as a browser reads it (`Import.hostOf`): after
`http://`, `https://`, `ftp://`, `ws://`, `wss://` or with no scheme; up to
the first `/`, `\`, `?` or `#`; after the last `@`; before `:`; one dot at
the end dropped; lowercase; a leading `www.` dropped. An address with any
other scheme (`data:`, `javascript:`, `blob:`, `file:`, …) has no host. A
host with a space, a control character, `%`, brackets, a leading dot or two
dots together has none; neither has one of a single label (`localhost`).

Two hosts are the same site when they are equal, or one ends in `.` + the
other, neither is a number address, and both have the SAME registrable
domain by the Public Suffix List eusafe carries (§17.3; since 2026-12-15,
docs/EUSAFE.md §14.12; until then a built-in list of 43 shared endings). An
ending anyone can register under (`co.uk`, `github.io`, `workers.dev`) has
no registrable domain and is nobody's parent or child. A name in another
alphabet is compared in its `xn--` form.

**The scheme.** A saved address that says `https://` (or `wss://`) does not
match a page whose address says `http://`. A saved address with `http://` or
with no scheme matches both. A login saved from a page keeps that page's
scheme (`Matching.here`).

An app matches only `androidapp://<its package>`. In a browser only the page
counts, never the browser's own package.

Among the logins for a site, those saved for exactly the asking host come
first, and at each step the person's own before one of a shared collection.

**On Android** a page's address is believed only from an app that is a
browser by package name AND signing certificate (`fill/Fields.kt` `Browsers`;
since 2026-12-15): the browsers of `assets/passkey_browsers.json` (§17.6) and
the family's browser, the app `com.eumeter.eubrowser` signed with eusafe's
own certificate. Any other app is matched by its app id. Of a screen with
several pages (a page and frames in it), one is filled: the one holding the
box in focus; with none in focus the only one, else the outermost. Only its
boxes are filled, and logins are matched against its own scheme and host
(`LoginRules`, `LoginRulesTest`).

Limits of that rule, pinned in `MatchingHardTest` (the tests named `limit…`)
and at the end of `BridgeHostileTest.anAllowedBrowserGetsASecretOnlyForTheEntrysOwnSite`:

- every port is one site;
- the list is a snapshot (its date is `Psl.DATE`). A site that lends out
  subdomains and is not on it is one site: a login saved for `wordpress.com`
  is offered on `anyone.wordpress.com`, and one saved for
  `someone.wordpress.com` on `wordpress.com` (never on
  `other.wordpress.com`);
- a parent matches its subdomains and a subdomain its parent inside one
  registrable domain: a login for `login.bank.com` is offered on `bank.com`
  and the other way round. Two subdomains of one site do not match each other;
- a login saved for `http://` is offered on `https://`.

Passkeys (2026-12-15; §17; docs/EUSAFE.md §14.10). All three need the token
and eusafe's setting "Make and use passkeys" (`passkeys` in `bridge.json`, on
by default; `status` answers `"passkeys"` to an allowed browser and leaves the
word out for anyone else). `url` is the frame's page and `top` the tab's;
eusafe takes the origin of each (§17.3), refuses `not-for-this-site` when
`url` has none or the site id fails the rule of §17.3, and `cross-origin` when
`top` is missing or another origin. `rpId` left out means the page's host.
Every binary value is base64url without padding.

| Request | Answer |
|---|---|
| `passkeys` `{url, top, rpId?, allow?: [ids]}` | `rpId`, `items: [{id, entry, title, user, name, created}]` for exactly that site id: with `allow`, those of its ids eusafe has; without, the discoverable ones. Never a key. Locked: `"locked":true` and nothing else, and eusafe is NOT brought forward. At most 25 rows; at most 256 ids read. |
| `passkeyGet` `{url, top, rpId?, id, challenge, uv?, allow?}` | `id`, `clientDataJSON`, `authenticatorData`, `signature`, `userHandle`, `uv`. The client data is written by eusafe (§17.4). `challenge` is 16 to 1024 bytes. With `"uv":"required"` and no proof of the person in the last 120 s, eusafe's window asks for one first. Errors: `no-such-passkey`, `declined`, `busy` (another question is open), `bad request`; locked: `"locked":true`, and eusafe comes forward. |
| `passkeyCreate` `{url, top, rpId?, rpName, userId, userName, displayName, challenge, algs: [numbers], exclude?: [ids], uv?}` | After the person's yes in eusafe's own window: `id`, `clientDataJSON`, `attestationObject`, `authenticatorData`, `publicKey` (SubjectPublicKeyInfo), `publicKeyAlgorithm` (−7), `transports` (`["internal"]`), `uv`. Errors: `no-algorithm` (−7 not among `algs`), `declined`, `already-there` (a passkey named in `exclude` is kept for this site id; said after the yes), `read-only`, `busy`. `userId` is 1 to 64 bytes. |

`BridgePasskeyTest`.

## 12. Recover.java

`eusafe-core/recovery/Recover.java`, one file, imports only `java.*` and
`javax.crypto` (it opens a vault from the 24 words and reads neither a
device's record nor a sealed export, so it has no need of Argon2id and of no
library; it is still compiled with an empty class path in the tests): `java Recover.java /path/to/eulock [--history] [--files <folder>]` with any JDK
11 or later, no network, no other file. It carries the word list (and checks
its SHA-256), reads every `.eulock` file under `vault/` as bytes, asks for
the words, repairs one slip (one word wrong or left as `?`, one word missing,
two neighbours swapped) only when exactly one candidate gives a key id found
in the files, derives §2, opens every line as §3, applies §6 with the same
rules as the app, and prints every entry: title and kind, marks, user,
password, addresses, one-time code key, every extra field, notes, and any key
it does not know as it stands; deleted entries under their own heading with
their last content; with `--history` every older version. Lines it cannot
read are counted per file at the end. Files kept with entries (§15) are
listed under their entry by name, size and day, with whether their sealed
bytes are in the folder; those taken off under their own heading; of one
erased for good, its name. It writes nothing, unless `--files <folder>` is
given: then each file that opens and checks whole (§15.1) is written there,
UNENCRYPTED, as `<entry's title>/<file's name>` (taken-off ones under
`<title>/taken off/`), for this account only where the disk knows such a
thing, through a temporary name so that a file that does not check leaves
nothing; a second file of the same name gets ` (2)`; characters a path
cannot hold become `_`. Nothing in the vault's folder is ever written. To a
file or a pipe it writes UTF-8; in a terminal that cannot show a letter it
says so. A login's passkeys (§17) are printed with it: site, account,
credential id, user handle and the private key, those taken off marked.

Shared collections (§19): from the same words it derives the X25519 key of
§18.1 (the JDK's own, Java 11 or newer), and for every `shared/<cid>/`
beside `vault/` it finds its slot in each key line, opens the keys and those
they carry in `old`, and reads the collection by §19.5: name, who made it,
who is in it, what this vault said of it (joined, declined, left, never
answered), every entry as above with who wrote its newest version, deleted
ones with their last content. It says how many lines were not taken, that a
newer key was not handed to these words (the person was removed), and it
names every collection none of whose keys these words were handed. Ed25519
signatures (the owner's on key lines, the collection's on their outside, the
writer's on entry lines) are checked with the JDK's own where it has them
(Java 15 or newer); on an older Java it prints, under its own heading, that
who wrote what was NOT checked. It does not read a hand-over file by itself
(put it in `shared/<cid>/` under any name ending `.eushare`) nor a sealed
page (§20 is enough to open one with its twelve words).

A vault kept with eusync (§21) is read from the carry folder as it lies:
every file with `.eulock` in its name, and a kept file from its pieces
`.0001`, `.0002`, … when the whole file is not there.
`RecoverToolTest`, `RecoveryRealTest`, `FilesRecoveryTest`,
`FixturesTest`, and `CrashSafetyTest` (the folder as each crash left it).

## 13. Known limits

Said plainly; none of these is hidden by a test.

**What someone with the synced folder (the sync service, anyone who gets the
files) can see.** Not one title, address, name or secret. They do see: that
it is an eusafe vault and its key id (the same for the life of the vault, so
two copies can be told to be the same vault); how many devices there are and
their ids (file names); how many saves each device has made (lines) and
roughly when (file times, and `created` in the header); the size of every
version to the byte (lines are not padded: a long note is visibly long, and a
password change of the same entry gives a line of nearly the same length).
Of files kept with entries (§15): how many there are; the size of each to
within the padding (about 12 % at most; every file under 4 KiB looks the
same); when each arrived (file times); and, by the growth of a device's
vault file at the same moment, which device added it. Not its name, its
type, its content, or which entry it belongs to; and not whether two files
are the same file (each has its own key and its own name in the folder). A
file erased for good is seen to go.

**What they can do.** They cannot read, alter or make a line (AES-GCM, 128-bit
tag). They can delete lines or files, or put an old copy back: a device that
held those lines puts them back or carries them (§7), but a device that
first meets the vault after that cannot know anything is missing. Nothing in
the format says "this is all of it": there is no count, chain or signature
over a file or the folder. They can put a line back that was there before (it
changes nothing: a vault is a set). They can make every device read-only by
writing a header with a larger format number (nothing is lost; it is said).
They can add rubbish, which is reported: rubbish is left where it is, in a
file of its own or among a real device's lines, but for a few lines (§7),
and costs each device one reading of it up to the ceilings, once per
content and opening of eusafe. The number of files is not bounded, nor how often
one real line may be copied into more of them: each such file is copied
with what of it opens.

**The associated data binds a line to its vault and to its purpose (entry or
draft), and to nothing else**: not to a file, a device, a position or a
moment. That is on purpose (conflict copies, files arriving in any order);
it is also why truncation and rollback are not detectable from the folder
alone.

**Nonces are random, 96 bits, under one key for the whole vault and all its
devices.** Two lines with the same nonce would break both. The chance among n
lines is about n² / 2⁹⁷: for a million lines about 2⁻⁵⁷; NIST's bound for
random nonces (2⁻³² at 2³² messages) is far beyond any vault. It rests on
each device's `SecureRandom`.

**One key.** Every device holds the same vault key; there are no per-device
keys and no way to shut one device out short of a new vault. Whoever has the
words, or an unlocked device, has everything, past and future.

**An unlocked device.** While the vault is open its entries are in memory as
ordinary strings (the JSON of every version, and whatever a screen shows);
they are not wiped when it locks, only dropped for the garbage collector. The
vault key's bytes are zeroed at lock (`DoorTest.aLockWipesTheKey…`); copies
the cipher made of it while working are not ours to zero. A program running
as the same account on the desktop can read eusafe's memory and its files,
type into it and talk to the bridge: the passphrase protects a stolen disk,
not a compromised account. A browser's token is kept by the browser in its
own profile; a program that can read that profile can ask as that browser
while eusafe is unlocked.

**A stolen device record (desktop).** `device.json` holds the 32 bytes under
Argon2id, 64 MiB and 3 passes. One guess takes 0.18 s and 64 MiB on one core
of the laptop this was written on (an 11th-generation Core i7, 4 cores;
measured 2026-12-15 with the code eusafe runs and with OpenSSL's, which
agree): 5.5 guesses a second on one core, and about 20 a second on all of
them together (measured: 19.9 with four at once, 21.4 with eight), because
the guesses share the memory's speed. What Argon2id changes is the
graphics card: every guess in flight needs its own 64 MiB, so a 24 GB card
holds a few hundred at once and is held back by how fast it moves memory,
where under PBKDF2 (until 2026-12-15: 0.106 s a guess here, and several
thousand a second on one card by published figures) it ran each guess in a
few hundred bytes. No figure for Argon2id on a card was measured here;
published attempts put one card at tens to a few hundred guesses a second at
this cost. That is an estimate. At 100 a second: every 8-digit number in
about 12 days on one card (it was under 6 hours); 8 random lowercase letters
in about 66 years on one card, months on a rented hundred (it was 8 months
and days). A passphrase of ordinary words or a reused password still falls
in the time a word list takes: a list of ten million in a day or two.
Argon2id multiplies the cost of every guess; it does not add to what the
passphrase itself is worth. The wait after wrong tries (§8) is eusafe's own
and means nothing to someone holding the file: `fails` is a number in a file
they can edit. Only the passphrase's own strength stands, times that cost.
A record written before 2026-12-15 holds the PBKDF2 wrap until the passphrase
is next typed into eusafe; a copy of the record taken before that (a backup
of the disk) holds it for ever, and changing the passphrase is the only
answer to that.

**A stolen phone.** The PIN wrap is sealed again by a keystore key that does
not leave the phone, so the file alone is not enough. (Until 2026-12-15 this
page went on: "the guesses must be made on that phone". That was wrong.)
Whoever can use eusafe's keystore key ONCE on that phone (the key is not tied
to the screen lock or to a fingerprint: a rooted phone, or code running as
eusafe) has the wrap inside and can take it away; the guessing is then
against Argon2id alone, anywhere. A 6-digit PIN is 10⁶ guesses: about 50
hours on one core of the laptop above, a few hours on a rented machine. No
stretching makes six digits strong against someone who can run the guesses
themselves; Argon2id makes them cost hours where PBKDF2 cost minutes on a
graphics card, and that is all it does. What protects a PIN is therefore the
keystore (as strong as that phone's: in its secure hardware where it has
one) and, against someone using eusafe's own screen, the wait. A passphrase
on the phone is as strong as the desktop's. None of this has been run on a
phone: it is read from the code.

**Passkeys** (§17; 2026-12-15). A passkey's private key is in the entry's
sealed line: it is exactly as safe as a password there, on every device that
has the vault and in every copy of the folder, and it can be copied by
whoever has the words, which a hardware key's cannot. The sign counter is
always 0, so a site cannot notice a second copy by it. The Public Suffix
List is a snapshot (2026-01-29) carried in eusafe and never fetched: an ending
made shared after that date is not known as one until eusafe is updated. A
vault line with a passkey is longer than one without (about 400 bytes), which
shows to someone holding the folder, as every line's size does. On the phone
a known browser hands eusafe a hash to sign whose text eusafe never sees;
and an app is believed about nothing, but eusafe cannot check that it belongs
to the site it names. None of the phone's passkey code has run.

**Sharing (§18 to §21), as built 2026-12-15.** The person's keys come from
the 24 words and cannot be changed without a new vault; whoever has the
words signs as the person. A removed member keeps what they saw, and a
device that has not yet learned of a removal goes on sealing under the old
key. Nothing says a collection's lines are all of them: whoever carries the
files can hold back the newest, a removal included. Only the owner changes
who is in a collection. Lines are not padded, and a key line grows with the
members and the earlier keys. Ed25519 is checked by Bouncy Castle in eusafe
and by the JDK in Recover.java (Java 15 or newer; older: not checked, and
said): the two agree on every signature eusafe makes; on malformed ones
(a non-canonical point) they have not been compared. Between two people a
collection travels through a room of eusync's that both carry (§21.1), or as
a file; everyone in that room, and its storage, hold the sealed lines and
see what §19.8 says. Nothing under `with/` is there for eusync until the
person has said yes on that device (a computer: the file `carry/with/.on`,
never carried; a phone: the family door, opened for `with/` alone unless the
vault or backups are carried too).

**Not built:** a second factor for the vault itself. (Passkeys, the check
against known breaches and sharing were built on 2026-12-15: §17, §16, §18.) No one outside has reviewed any
of this.

## 14. Weaknesses, ranked, with the change recommended

Nothing here was changed in the stage that found them; they are for the
stages after it (docs/EUSAFE.md §14.2), in the order they matter. The first
has since been done.

1. ~~**The typed passphrase is stretched with PBKDF2.**~~ **Changed
   2026-12-15: Argon2id** (64 MiB, 3 passes), the cost written in the seal,
   old records and exports still opened, an old wrap made again at the next
   unlock (§8, §9, §13; docs/EUSAFE.md §14.5). What is left of it: a short
   or guessable secret is still short or guessable (§13); the phone's PIN
   rests on the keystore key, which is not tied to the screen lock (change,
   if wanted: a key that can be used only while the phone is unlocked); a
   kill between the record's two writes leaves the copy with the old wrap
   until the record is next saved.
2. **Nothing detects a folder that lost its newest lines when no device that
   held them is left** (§13). Change: each device's file ends with a sealed
   "head" line naming, per device, the highest `seq` it has seen; a reader
   then knows when it holds less than was once written and says so. It needs
   no new key and old readers skip it if it is given a kind of its own.
3. **No Public Suffix List** (§11). Change: carry the list (it is public
   data, about 250 KB) and match on the registrable domain; let an entry say
   "this host only". Until then the built-in list of shared endings is the
   only guard. (2026-12-15: the list is now carried, as a dated snapshot, and
   PASSKEYS are matched by it, §17.3.) **Done 2026-12-15 for passwords too**
   (§11; docs/EUSAFE.md §14.12). Left: the list is a snapshot; an entry
   cannot yet say "this host only".
4. **The same login on `http` and `https`, and on a parent or child host**
   (§11). **Changed 2026-12-15:** a login saved for https is not offered on
   http, and goes there only on a yes in eusafe's own window (§10). A parent
   and its subdomain still match inside one registrable domain.
5. ~~**Android: browsers known by package name only**~~ **Changed
   2026-12-15** (§11): by name and signing certificate. Left: the list has
   two browsers and the family's; a browser not on it is treated as an app.
6. **One key for everything, for ever** (§13). Change: a key
   per vault generation, wrapped per device, so a device can be shut out and
   the key changed. A large design. Sharing (§19) has this for a COLLECTION
   (a new key at every change of members); the vault itself still has not.
7. **Secrets as strings in memory while open** (§13). Change: keep sealed
   lines in memory and open an entry only when shown or filled; char arrays
   wiped after. Worth doing where it is cheap; no JVM program can promise it.
8. **Line sizes show** (§13). Change: pad plaintext to a step (64 bytes).
   Cheap; a format change, so with the next one.
9. **The count of wrong tries is written after the try, in a file** (§8,
   §13). It cannot be made to matter against someone with the file; on the
   phone it could be kept by the keystore (a key that needs the screen lock
   after n failures). Low.
10. **The bridge believes an allowed browser's word for the page it is on**
    (§10). That is the model (1Password's too); the browser is eubrowser,
    ours. A program that steals the browser's token while eusafe is open has
    the same word. **Changed 2026-12-15** (docs/EUSAFE.md §14.12): "elsewhere"
    is no longer believed (eusafe's own window asks), a search is bounded,
    and past 12 different logins in 5 minutes every further one is asked
    about. Left: such a program can still name a login's own site and be
    handed that login, up to that bound, and can learn names by searching,
    eight at a time. Change, if wanted: eusafe's own confirmation for the
    first fill on each site.
11. **A device whose private copy is wiped while it has no folder opens an
    empty vault without a word** (the record is there, the lines are not).
    Change: the record keeps how many versions it last held; fewer is said.
12. **Identities and cards (2026-12-15): the same word believed for more**
    (§10; docs/EUSAFE.md §14.7). "This frame and its page are https", "these
    are the boxes in view" and "the person picked this entry" are the
    browser's word; eusafe checks only the two addresses it is given. A
    program holding the browser's token while eusafe is open can have ONE
    card's number and expiry and up to 12 different identities in 5 minutes
    unasked; a security code and every other card only after a yes in
    eusafe's own window (docs/EUSAFE.md §14.13). A page gets what is in view,
    of the group the person is in, and picked.

13. **The known-breach check (2026-12-15): an answer is believed** (§16;
    docs/EUSAFE.md §14.9). A range answer carries no signature, so the
    carrier (eubrowser, eusync) or the service can make a password read
    "not found" or "found"; eusafe checks only the answer's shape and that
    it was asked for. The service and the carrier also learn the five
    characters each password's hash begins with, their number and the times.
    Change, if wanted: decoy prefixes derived from the vault's salt (hides
    the number and which are real, at twice the requests); a second service
    asked for the same prefixes would only double what is learned.

14. **Passkeys (2026-12-15): the browser is believed for which page asks**
    (§10, §17). An allowed browser can have any passkey sign, for any site it
    names, while eusafe is unlocked and without a prompt in eusafe, as it can
    already ask for any password (item 10). What it cannot do is get a key,
    or a signature that names an origin other than the one it gave, or
    "verified" without the person's proof. Change, if wanted: a yes in
    eusafe's own window for every sign-in, or for the first on each site.
    The phone's list of browsers pins certificates (as passwords' now does,
    item 5); its two fingerprints are unchecked.

15. **A vault line is bound to its vault, not to its place** (§3; stated
    2026-12-15, docs/EUSAFE.md §14.12, not changed). The associated data of a
    line is `EL1 <keyId>` and nothing else: not the file it is in, not the
    line before it, not its entry. So somebody who can write the folder (the
    place it is synced to, another program of this account) and holds NO key
    can still: put an old line back (it is a valid version; versions are
    ordered by their own `at`, §6, so this changes what an entry is only
    together with removing its newer lines); remove lines (item 2: nothing notices when no device
    that held them is left); copy a line into another device's file (it
    reads the same: a line says its own `uid`, `dev` and `seq` inside the
    seal); repeat a line (read once). They cannot make a line, change one, or
    move a version from one entry to another. What a chained form would cost:
    associated data `EL2 <keyId> <device> <hash of the device's previous line>`
    makes removal and reordering inside one device's file detectable by any
    reader, but it is a new line format (old eusafes and `Recover.java` read
    such lines as "a later format" until updated), a device's file can then
    be appended only by a writer that read its last line (today two writers
    of one device, or a sync conflict copy, simply add lines; chained, the
    second writer's lines no longer verify and must be re-sealed), the union
    of two copies of a file (how eusync joins them, §21) stops being a valid
    file, and a damaged line makes every later line of that file unverifiable
    rather than only itself. Item 2's sealed head line gets most of the
    benefit (a reader knows it holds less than was written) without any of
    that, and is the change recommended.
16. **Quick unlock on a computer is 8 characters at least, the phone's PIN 6
    figures** (§8; stated 2026-12-15). They are not the same thing: the
    phone's PIN releases a key the phone's keystore holds and counts tries;
    the computer's quick passphrase is all that stands between a copy of
    `~/.config/eusafe` and the vault key, stretched with Argon2id (64 MiB, 3
    passes). Eight characters of a person's choosing can be few bits. Change,
    if wanted: a longer minimum on a computer, or the passphrase's strength
    said as it is typed.

## 15. Files kept with entries

Added 2026-12-15 (docs/EUSAFE.md §14.8 has the reasons). A file kept with an
entry is one sealed file in `files/`, and one object in the entry's line that
names it and holds its key. `Files.kt`; `BlobTest`, `FilesTest`,
`FilesCrashTest`, `FilesConvergenceTest`, `FilesRecoveryTest`.

### 15.1 One sealed file

`files/<fileId>.eufile`. `<fileId>` is 32 hex letters: 16 random bytes, made
when the file is added. It is not derived from the content: the same file
added twice gives two ids, two keys and two sealed files that have nothing
in common.

```
header  (24 bytes)   "EUF1" | fileId (16 bytes) | chunk (4 bytes, big-endian)
piece 0              nonce (12 bytes, random) | AES-256-GCM ciphertext | tag (16 bytes)
piece 1              …
```

- **Key**: 32 random bytes, made for this file alone, kept only in the
  entry's line (§15.2). Not derived from the vault's key.
- **chunk**: how many plaintext bytes each piece but the last holds. Written
  65 536; read from 1 to 1 048 576 (anything else: damaged).
- **Plaintext**: the file's bytes, then zero bytes up to the padded length
  (below), cut into pieces of `chunk` bytes. Every piece but the last is
  full; the last holds what is left, 0 to `chunk` bytes. There is always at
  least one piece.
- **Associated data of piece i** (33 bytes): `"EUF1" | fileId (16) | chunk
  (4, big-endian) | i (8, big-endian, from 0) | last (1 byte: 1 for the last
  piece, 0 otherwise)`.
- **Padded length** of a file of n bytes: with E = ⌊log2 n⌋ and
  S = ⌊log2 E⌋ + 1, n rounded up to a multiple of 2^(E−S) ("Padmé"), and
  never less than 4096. So 0 → 4096, 4097 → 4352, 5000 → 5120,
  65 537 → 67 584, 100 000 → 100 352, 1 000 000 → 1 015 808,
  1 048 577 → 1 081 344, 100 000 000 → 100 663 296. The sealed file is
  24 + padded + 28 × pieces bytes long.

**Opening** (`Blob.read`, and `openBlob` in Recover.java) takes the entry's
object and gives the file or refuses; it never gives part of one. In order:
the first four bytes are `EUF1` (`EUF2`…`EUF9`: a newer eusafe's, said so);
the header's id is the object's id (else: another file's sealed copy under
this name); every piece opens under its key and its associated data, the
last one being the one after which the file ends; the first `size` bytes of
what came out have the object's `sha256`, and there are at least `size` of
them. What follows `size` is not looked at: the reader does not hold the
writer to a padding rule. Because the piece's number and the last-piece mark
are in the associated data, a sealed file that is cut short (at any byte, a
piece boundary included), has pieces moved, repeated, dropped or added, or
has a piece of another file put in, does not open; because the id and the
key are the file's own, a whole sealed file of another entry or another
vault under this name does not open either. Whoever writes the bytes
somewhere writes to a place it throws away on refusal.

**A vector** (made by Python's `cryptography`, not by eusafe; `BlobTest.
thePagesVector`): key `000102…1e1f` (32 bytes), id
`a0a1a2a3a4a5a6a7a8a9aaabacadaeaf`, chunk 16, no floor to the padding, the
nonce of piece i being twelve bytes of value i, plaintext the 26 bytes
`eusafe keeps files sealed.` (SHA-256 `79a030943e6cce8d8660a45e9621df70ab212fd8a1fccf0a52586bea143469e4`;
26 pads to 26). The sealed file, 106 bytes:

```
45554631 a0a1a2a3a4a5a6a7a8a9aaabacadaeaf 00000010
000000000000000000000000 6bc9c6bfd349a3d66dcdd946384af8f5 8feb65d154db94506c7b3dd5889c39c0
010101010101010101010101 12b0c5460de40403b07a 49e21ccb77918f5d6db89b24c9bdc82b
```

### 15.2 What the entry's line says

```
"files":   [{"id":"<fileId>","name":"scan.pdf","size":70000,"type":"application/pdf","sha256":"<hex>",
             "key":"<base64 of the 32 bytes>","added":<ms>,"at":<ms>,"by":"<deviceId>"}, …]
"nofiles": [{"id":"<fileId>","at":<ms>,"by":"<deviceId>"}, …]
"erased":  [{"id":"<fileId>","at":<ms>}, …]
```

`files`: the files this version saw on the entry. `name` is the file's own
name, without a path; `size` and `sha256` are of the file, not of the sealed
file; `type` is a guess from the name and may be empty; `added` is when the
file was first added and never changes. `at` and `by` are the *statement*:
when, and by which device, this file was put on the entry (first, or again
after being taken off). A version that merely still has a file repeats its
object unchanged. `nofiles`: the files this version took off, each with when
and by whom. `erased`: the files this version erased for good.

An object in `files` with `"v"` above 1, or without a 32-byte `key`, was
attached by a later eusafe in a way this one does not read: it is kept,
carried, shown by name and never opened.

### 15.3 Which files an entry has

Not "what the newest version lists": two devices that each add a file to the
same entry, apart, write two versions, and the newer would drop the other's
file. Instead, over **all** versions of the entry (§6's merged set, tombstones
included):

1. for each file id, the **latest statement** counts, of all the `files`
   objects (by their `at`, `by`) and `nofiles` objects naming it: later `at`
   wins; at the same `at`, the larger `by`; at the same both, taking off
   wins. A statement without `at` or `by` takes its version's `at` and `dev`.
   The file is on the entry if that statement is a `files` object, taken off
   if it is a `nofiles` one;
2. an id in any version's `erased` is erased, whatever else is said, for ever.

This is the same on every device in whatever order the lines arrive, and
repeating a statement changes nothing, so an eusafe that does not know these
keys and carries them into its own versions does no harm. A deleted entry
keeps its files (they come back with it). Restoring an old version puts the
entry's files back to what that version listed (new statements, stamped now),
less the erased.

### 15.4 When a sealed file may go, and what a missing one means

A sealed file is **kept** while any version of any entry names it in `files`
and no version of that entry erases it (an id erased in one entry and named
by another, which only an import of an eusafe export can cause, is kept).
Taking a file off an entry therefore removes nothing: the version that had it
is still there, and can be restored.

- **Erased for good**: every device that reads the `erased` statement
  deletes that sealed file from its private copy and from the folder, and
  never puts it back. A device that has not read it yet may put the file
  back in the folder once (§7's "what the folder lost is put back"); it goes
  again when that device reads the statement.
- **No line names it** (an add that stopped before its line was written; a
  temp file `.<fileId>.eufile.part`): removed from the private copy once it
  is a day old, from the folder once it is thirty days old, by the file's
  own time. Thirty days in the folder because the line that names a file may
  still be on its way from a device that has been off; and a device that
  added a file holds it and puts it back if the folder lacks it, so a file
  swept too soon returns. A file with no time (0) is never swept. Only names
  of the two shapes above are ever touched in `files/`: a stranger's file or
  a sync tool's conflict copy is left alone (and never read).
- **Named and not here**, on a device: its line has come and its bytes have
  not (the folder does not hold it, or holds it cut short: both are "not yet"
  and are looked at again at every read of the folder); or this device added
  it and its copy is gone (said as lost, unless the folder still has it); or
  it is here and does not check (the folder's whole copy replaces it). In
  every case the entry opens, the file is listed by name with why it cannot
  be opened, and nothing is written in its place.

Limits, as written by eusafe (a reader need not hold them): a file at most
100 MiB; an entry at most 50 files; a vault's kept files at most 1 GiB
together.

## 16. The known-breach check

Nothing here is needed to read a vault. It is written down so that another
implementation shows the same answers, and so that what leaves a device is
stated in one place (the flow and who learns what: docs/EUSAFE.md §14.9).

**The question.** For a password, `h` = SHA-1 of its UTF-8 bytes (as stored:
no trimming, no normalising), written as 40 capital hex characters. The first
5 are the prefix, the other 35 the suffix. Vectors:

| password | SHA-1 |
|---|---|
| (empty; never asked) | `DA39A3EE5E6B4B0D3255BFEF95601890AFD80709` |
| `password` | `5BAA61E4C9B93F3F0682250B6CF8331B7EE68FD8` |
| `correct horse battery staple` | `ABF7AAD6438836DBE526AA231ABDE2D0EEF74D42` |
| `pässwörd✓` | `A5065DBEC31B78BF7AF7872C3458859762076CBB` |

The request, made by the carrier and never by eusafe:
`GET https://api.pwnedpasswords.com/range/<prefix>` with `Add-Padding: true`.

**The answer, as eusafe reads it** (stricter than the service needs; the
service's own shape was taken from its documentation and never observed from
here): at most 262 144 characters; lines of exactly 35 hex characters (small
letters are taken as capitals), `:`, 1 to 10 decimal figures; lines separated
by CR LF or LF; one line break after the last line allowed; at least one
line, at most 4 000; no suffix twice. A count of 0 is padding and is left
out. Anything else refuses the whole answer. The password was found `count`
times when its suffix is a line with a count above 0, and 0 times otherwise.

**What is kept.** One entry, uid `breach-results`, `kind` `breach`, an
ordinary sealed line (§3, §5) with three `fields`:

```
salt     32 small hex characters: 16 random bytes, made at the first write, kept after
results  "<tag>:<count>:<seconds>" joined by single spaces
source   "Pwned Passwords (api.pwnedpasswords.com)"      (not hidden)

tag     = the first 8 bytes of HMAC-SHA-256(key = the salt's 16 bytes, message = the password's UTF-8 bytes), 16 small hex characters
count   = how many times the service said it had seen that password (0: not found), 1 to 10 figures
seconds = when that was asked, Unix time
```

Vector: salt `01080f161d242b323940474e555c636a`, password `password`: tag
`fda46cdfdf5ce529` (made with another implementation).

A result belongs to a password, not to an entry. An entry shows the result
whose tag is the tag of the password it has now; none, when there is none.
A writer drops every result whose tag is the tag of no kept entry's password
(not archived, not deleted, not kind `made`, `site` or `breach`), and writes
nothing when nothing would change. Two devices writing at once: the newest
version of the entry wins whole, as for every entry; what the other had is
asked again. A reader passes over anything in `results` that is not such a
triple and reads at most 20 000. The entry is listed nowhere among the
person's entries, is not in the CSV export, is carried by a sealed export,
and is printed by Recover.java as it prints any entry (its two hidden fields
as they are: tags, counts and dates, no password and no hash of one).
An eusafe from before 2026-12-15 shows it among "other" entries, as it shows
any kind it does not know, and keeps it through an edit.

## 17. Passkeys

Added 2026-12-15 (docs/EUSAFE.md §14.10). A passkey is a WebAuthn credential:
a P-256 key pair for one account at one site. Everything a site is handed is
defined by WebAuthn (Level 3) and CTAP 2.1; this section says which of their
choices eusafe makes, byte for byte, so that another implementation makes the
same bytes from the same key. The vectors were written by
`fixtures/passkeys/make_passkey_fixtures.py` (Python, its own CBOR writer,
`cryptography` for P-256), not by eusafe; `PasskeyVectorsTest` holds eusafe to
them, and pipes what eusafe makes through `fixtures/passkeys/rp_check.py`, a
relying party's check written apart from eusafe.

### 17.1 What the entry's line says

A login's version may carry

```
"passkeys":   [{"id","rp","rpName","uh","user","name","alg":-7,"key","created","used","disc","uv","apps","at","by"}, …]
"nopasskeys": [{"id","at","by"}, …]
```

| Key | Type | |
|---|---|---|
| `id` | text | the credential id, base64url without padding (1 to 1023 bytes; eusafe makes 32 random ones). |
| `rp` | text | the site's id for itself: a host name, lower case. The only thing that says where the key may sign (§17.3). |
| `rpName` | text | what the site called itself; only shown. |
| `uh` | text | the site's id for the account (the user handle, 1 to 64 bytes), base64url; handed back at a sign-in that named no account. |
| `user`, `name` | text | the account as the site named it, and as it wants it shown. Control characters and direction marks are dropped, at most 256 characters. |
| `alg` | number | −7 (ES256), the only one eusafe makes or signs with. Another number: kept, shown as needing a newer eusafe, never used. |
| `key` | text | the private key: PKCS#8 (DER), base64url. Read only if it is a P-256 key (the curve's order is compared). |
| `created`, `used` | number | milliseconds; `used` is rewritten at most once in 24 hours, so that signing in does not write a line each time. |
| `disc` | boolean | a sign-in that names no account may find it. Absent means true. |
| `apps` | array, optional | `[{"pkg","cert"}]`: phone apps (not browsers) allowed to use it, by package name and the SHA-256 of the signing certificate, 64 hex characters (§17.6). |
| `at`, `by` | number, text | when this passkey was put on the entry, and by which device: its statement (§17.2). |

Base64url here is strict: the 64 characters of RFC 4648 §5, no padding, no
other character, and the spare bits of the last character zero, so that every
value has one spelling. Kind `login` only. A login may have several.

### 17.2 Which passkeys an entry has

As for files (§15.3), and for the same reason: over ALL versions of the
entry, not only the newest.

1. for each passkey id, the latest statement about it counts, among
   `passkeys` objects (by their `at`, `by`; a missing `at` or `by` is the
   version's) and `nopasskeys` objects naming it: later `at` wins, then the
   greater `by` as text, then taken off over put on;
2. the passkey is on the entry if that statement is a `passkeys` one, taken
   off if it is a `nopasskeys` one. One taken off is still in the history,
   key included, and is put back by a new `passkeys` statement.

A version written from the one before carries the passkeys it knew with their
statements unchanged; one put on or changed (its `used`, its `apps`) gets a
new `at` and `by`; `nopasskeys` names only what THAT version took off. There
is no "erased": a passkey holds no bytes outside the line. `PasskeyTest`
(two devices, 40 seeded runs).

### 17.3 Where a passkey may be used

The ORIGIN of a page: scheme, host, and the port when it is not the scheme's
own. Only `https`; `http` only when the host is exactly `localhost`. An
address with a user name, a host with a trailing dot, an empty label, a
character outside `a-z 0-9 -` (after lower-casing; other alphabets must
already be in their `xn--` form), or a port outside 1 to 65535 has no origin.

A passkey whose site id is R may be made or used on an origin with host H when

- R is a host name of that plain form whose last label is not all digits, and
  H's last label is not all digits; and
- H = R; or H ends in "." + R, and R is not a public suffix, and H's public
  suffix is neither R nor ends in "." + R.

The public suffix of a host is by the Public Suffix List's own algorithm
(the longest matching rule; a `*.` rule matches one more label; a `!` rule
wins and gives the rule minus its first label; no rule: the last label), over
the snapshot in `eusafe-core/src/main/resources/com/eumeter/keys/core/public_suffix_list.dat`
(the list of 2026-01-29, ICANN and private sections, 10 119 rules, as shipped
in Debian's `publicsuffix` 20260129.1928-1; the file's head gives its
source's SHA-256). Examples:

| page host | site id | |
|---|---|---|
| `login.example.co.uk` | `example.co.uk` | yes |
| `login.example.co.uk` | `login.example.co.uk` | yes |
| `example.co.uk` | `login.example.co.uk` | no: a parent may not use its child's |
| `a.example.co.uk` | `co.uk` | no: a public suffix |
| `someone.github.io` | `github.io` | no: a public suffix (private section) |
| `a.b.kawasaki.jp` | `kawasaki.jp` | no: inside the page's own suffix (`*.kawasaki.jp`) |
| `a.city.kawasaki.jp` | `city.kawasaki.jp` | yes (`!city.kawasaki.jp`) |
| `example.com.evil.net` | `example.com` | no |
| `192.168.0.1` | `192.168.0.1` | no: a number address |

This is not §11's rule: §11 is for passwords and is looser.

### 17.4 What a site is handed

**CBOR.** CTAP2's canonical form, and eusafe reads no other: every number
and length in its shortest form, no indefinite lengths, no tags, no floats,
map keys in order (shorter encoded key first, then bytewise) and never twice.

**The public key** (COSE_Key, 77 bytes): the map `{1: 2, 3: -7, -1: 1, -2: x,
-3: y}`, x and y the point's coordinates as 32 bytes each, big-endian.

**Authenticator data.**

```
SHA-256(site id as UTF-8)[32] | flags[1] | counter[4] = 00 00 00 00
at a creation, then:  AAGUID[16] | id length[2, big-endian] | id | COSE_Key
```

The AAGUID is eusafe's own, `0b200d29-d2bb-435e-9238-e37db822e0dd` (2026-12-23;
made once at random, the same in every eusafe). Before that day it was sixteen
zero bytes. A passkey made then keeps working: the value is read by the site
once, at the making, and is in no sign-in. A passkey made while the site was
told "user verified" carries `"uv": true` in what eusafe keeps of it; one made
before, or without, carries nothing.

Flags: `0x01` user present, always; `0x04` user verified, only when eusafe
checked the person within the last 120 s; `0x08` backup eligible, always;
`0x10` backed up, when this device's vault has its folder; `0x40` at a
creation. The counter is always 0.

**Attestation** (at a creation): the CBOR map `{"fmt": "none", "attStmt": {},
"authData": <the authenticator data>}`.

**Client data**: the JSON text of WebAuthn §5.8.1.1, exactly

```
{"type":"webauthn.create" or "webauthn.get","challenge":"<base64url>","origin":"<origin>","crossOrigin":false}
```

with `,"androidPackageName":"<package>"` before the closing brace for a phone
app (§17.6), and strings escaped as that section says (`"` and `\` with a
backslash, anything below U+0020 as `\u00xx`). eusafe writes it from the
origin it checked (§17.3).

**The signature** (at a sign-in): ECDSA with SHA-256 over
`authenticator data | SHA-256(client data)`, as ASN.1 DER. ECDSA signatures
differ each time; any implementation's verifies under the public key.

**Vectors** (`fixtures/passkeys/vectors.json`, first key). Private key
(PKCS#8, base64url):

```
MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQgc8UQUO-j2r1CDzY5ZeqTS-3ohyWZ896faNNr6VVBQIChRANC
AAS_ychDeaCXwSdMIGn9gM55iMzDzoMBwQBLk-VD43igYjUqGxTcvGH4N66qsEfxnp-15ugmaRlifznY9Xv0WoO0
```

x = `bfc9c84379a097c1274c2069fd80ce7988ccc3ce8301c1004b93e543e378a062`, y = `352a1b14dcbc61f837aeaab047f19e9fb5e6e8266919627f39d8f57bf45a83b4`. COSE_Key:

```
a5010203262001215820bfc9c84379a097c1274c2069fd80ce7988ccc3ce8301c1004b93e543e378a062225820352a1b
14dcbc61f837aeaab047f19e9fb5e6e8266919627f39d8f57bf45a83b4
```

Site id `example.com`, credential id (base64url) `AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8`. Authenticator
data at a creation, user verified and backed up (flags `0x5d`):

```
a379a6f6eeafb9a55e378c118034e2751e682fab9f2d30ab13d2125586ce19475d000000000000000000000000000000
00000000000020000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1fa50102032620012158
20bfc9c84379a097c1274c2069fd80ce7988ccc3ce8301c1004b93e543e378a062225820352a1b14dcbc61f837aeaab0
47f19e9fb5e6e8266919627f39d8f57bf45a83b4
```

The same, not verified and not backed up, differs only in the flags byte
(`0x49`). Its attestation object is `a363666d74646e6f6e656761747453746d74a068617574684461746158a4` then those 164 bytes.

At a sign-in, verified and backed up (flags `0x1d`), authenticator data:

```
a379a6f6eeafb9a55e378c118034e2751e682fab9f2d30ab13d2125586ce19471d00000000
```

with the client data

```
{"type":"webauthn.get","challenge":"vvpa2AKHSKqZmEZhGKRqsvO54BitkfPedov3CvqwOx8","origin":"https://example.com","crossOrigin":false}
```

and one valid signature over them:

```
3045022100fd69dd3f141fc3430843e8729d8393eba2a25039deb272003f916d113045c31402207b65801fc71a0dbf69
f8148d5e77535effc6c3b0e5c06c4fda8d83ddffba59df
```

Client data with characters that need escaping (the origin here is not one
eusafe would accept; the vector is for the text only):

```
{"type":"webauthn.get","challenge":"AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8","origin":"https://quote\".example\\x","crossOrigin":false}
```

### 17.5 What leaves the vault

The sealed export (§9) carries each entry's passkeys as on the entry (§17.1,
without `at` and `by`; taken-off ones are not exported). The CSV carries
none. `Recover.java` prints them with their keys, those taken off marked.
Nothing else shows or copies a key.

Coming in, Bitwarden's JSON: an item's `login.fido2Credentials[]` object is
taken when `keyType` is `public-key`, `keyAlgorithm` `ECDSA`, `keyCurve`
`P-256`; `credentialId` a UUID (its 16 bytes are the id) or `b64.` followed
by base64url; `keyValue` a PKCS#8 P-256 key in base64url; `rpId` a site id of
§17.3; `userHandle` base64url; `discoverable` the text `false` for no;
`creationDate` an ISO time. Anything else is named in the import's warning
and left where it is. This shape is from knowledge of Bitwarden's code, not
from a real export.

### 17.6 The phone

Android hands a credential provider the standard's JSON for a request
(`PublicKeyCredentialCreationOptionsJSON`, `…RequestOptionsJSON`) and takes
the standard's JSON for the answer (`RegistrationResponseJSON`,
`AuthenticationResponseJSON`); `PasskeyWire` reads and writes them, with the
bounds of §10 (64 KB of text; ids, challenge and user handle as there).

The asking app is known to eusafe by its package name and the SHA-256 of its
signing certificate. If it gives a web origin it must be in the list of
`assets/passkey_browsers.json` (Google's published format:
`{"apps":[{"type":"android","info":{"package_name","signatures":[{"cert_fingerprint_sha256":"AA:BB:…"}]}}]}`)
or be `com.eumeter.eubrowser` signed with the certificate eusafe itself is
signed with; the origin is then checked as in §17.3. Such a browser may give
a 32-byte hash of client data of its own, which is signed in place of the
hash of eusafe's. Any other app's origin is

```
android:apk-key-hash:<base64url, no padding, of the SHA-256 of its signing certificate>
```

and the client data, always eusafe's own, also says `androidPackageName`. A
passkey signs for such an app only when `apps` (§17.1) names it. Compiled
only.

## 18. Sharing: a person's keys and code

Added 2026-12-15 (docs/EUSAFE.md §14.11 has the design and the reasons).
`Sharing.kt`, `ShareBook.kt`; `ShareTest`, `ShareVectorsTest`.

### 18.1 The keys

From the PRK of §2 (so from the 24 words and nothing else):

```
xPriv = HKDF-Expand(PRK, info = "share-x25519", 32 bytes)    X25519 private key (RFC 7748; clamped as that says when used)
eSeed = HKDF-Expand(PRK, info = "share-ed25519", 32 bytes)   Ed25519 private key (RFC 8032's 32-byte seed)
xPub, ePub                                                    their public keys, 32 bytes each
personId = SHA-256("eusafe-person-id v1" ‖ 0x00 ‖ xPub ‖ ePub)
check words = the first 110 bits of personId, as 10 words of the BIP39 list (11 bits each, the first bits first)
```

For the 32 zero bytes of §1: xPub
`3e166a8d…086c`, ePub `ae16f021…03c0`, check words `loyal story bundle junior
change gold magic priority parrot autumn`. `fixtures/sharing/vectors.json`
(written by `make_share_fixtures.py`, Python's `cryptography`, not by eusafe)
has the keys, ids, words and codes of three phrases in full.

### 18.2 A person's code

One line of text, also what the QR picture holds:

```
eusafe-person:1:<b64u(xPub ‖ ePub)>:<b64u(sig)>:<b64u(name as UTF-8)>
sig = Ed25519(eSeed, "eusafe-person v1" ‖ 0x00 ‖ xPub ‖ ePub ‖ name as UTF-8)
```

`b64u` is base64url without padding, strict as in §17.1; every base64 text
of §18 and §19 is read strictly too (the standard alphabet, padded, and only
the one spelling of its bytes: a second spelling of a line would be a second
line). The name is what the
person calls themselves: at most 64 characters, control characters and
direction marks dropped; it may be empty. A code is taken only when the
signature holds under its own `ePub`: nobody can put their own `xPub` beside
someone else's `ePub`. A code proves nothing about who sent it; the check
words do (docs/EUSAFE.md §14.11).

### 18.3 What the vault keeps

Two kinds of ordinary entry (§5), so an eusafe of before carries them like
any kind it does not know, and Recover.java prints them:

| `kind` | uid | holds |
|---|---|---|
| `person` | `person-` + the first 32 hex characters of personId | `title`: the name the vault's owner gives them. Fields `Their name`, `Agreement key` (b64u of xPub), `Signing key` (b64u of ePub), `Checked`: empty, or `scan <ms>` or `words <ms>` (how and when). `Room` (absent: not said): the tag of the eusync room (§21) through which this vault's owner shares with them, or `file` (said: none, it goes as a file). None hidden: they are public. |
| `share` | `share-` + the collection's id | `title`: its name as last read. Field `State`: `joined`, `declined` or `left`. |

Neither is listed among the person's entries, exported to CSV or offered for
filling. A collection is shown and written only while its `share` entry says
`joined`.

**Only the vault's own lines say these** (2026-12-15, docs/EUSAFE.md §14.12).
A `person`, a `share`, a site's settings (`site-…`), a held password and the
breach answers (§16) are read from the vault's own files and from nowhere
else: never from a collection's lines (§19.5), and from an import only as
§9 says.

## 19. A shared collection

### 19.1 The folder

```
eulock/shared/<cid>/<deviceId>.eushare     one per device of any member: its lines, "\n" after each
```

`<cid>` is 32 hex characters (§19.2). As in `vault/`, a device appends only
to its own file, every file whose name contains `.eushare` and does not
begin with a dot is read, and a file's name means nothing: a collection is a
set of lines. Lines are of two kinds, `ESK1` (a key line) and `ESL1` (an
entry line). A first line `eusafe-share 1 <cid>` (the hand-over file, §19.7)
is passed over. `ESK<n>` or `ESL<n>` with n above 1 is a later eusafe's: it is
kept, carried and counted, and a collection that holds one is read as far as
it can be and not written by this eusafe. Anything else that is not blank is
damage, and is said.

The hash of a line is SHA-256 of its text (ASCII, without the line break),
64 hex characters.

### 19.2 A collection key and its id

```
K        32 random bytes, new for every key line
PRK_K    = HMAC-SHA256(key = "eusafe-share v1", message = K)
kid      = hex(HKDF-Expand(PRK_K, "key-id", 8 bytes))         public
lineKey  = HKDF-Expand(PRK_K, "line-key", 32 bytes)           seals entry lines
ctlKey   = HKDF-Expand(PRK_K, "control-key", 32 bytes)        seals the key line's own body

cid      = hex(first 16 bytes of SHA-256("eusafe-share id v1" ‖ 0x00 ‖ owner's ePub ‖ salt))    salt: 16 random bytes
cSeed    = HKDF-SHA256(ikm = owner's eSeed, salt = "eusafe-share v1", info = "collection-sign" ‖ salt, 32 bytes)
csign    = the Ed25519 public key of cSeed         this collection's own signing key, the owner's alone
```

The id is a hash of the owner's signing key: nobody else can make a key line
for it. `csign` signs the outside of every key line (§19.3), so that someone
who cannot open a key line can still tell the owner's from anyone's; it is a
key of this collection only, so it does not say whose collection it is.

### 19.3 A key line

```
ESK1 <cid> <kid> <base64(handed)> <base64(nonce[12] ‖ AES-256-GCM ciphertext ‖ tag[16])> <base64(outer[64])>
outer = Ed25519(cSeed, "eusafe-share outer v1" ‖ 0x00 ‖ the line's first five fields as ASCII, one space between)
```

six fields, one space between. `handed` is the key for each member:

```
handed = eph[32] ‖ slot ‖ slot ‖ …          1 to 64 slots of 68 bytes
slot   = mark[8] ‖ nonce[12] ‖ AES-256-GCM(wrapKey, nonce, aad = ASCII "ESK1 <cid> <kid>", K) ‖ tag[16]

eph: a one-time X25519 public key, new for every key line (its private half is thrown away)
s    = X25519(the one-time private key, the member's xPub)     = X25519(the member's xPriv, eph)
okm  = HKDF-SHA256(ikm = s, salt = "eusafe-share v1", info = "handed" ‖ cid as 16 bytes ‖ eph ‖ the member's xPub, 40 bytes)
wrapKey = okm[0..32)      mark = okm[32..40)
```

An `s` of 32 zero bytes is refused by writer and reader. A member finds their
slot by working out their own `mark`; nobody else can work it out, so the
line does not say who its members are. Slots are in random order.

The last field is sealed with `ctlKey`, associated data the ASCII text
`ESK1 <cid> <kid> <base64(handed)>` (the line's first four fields), and
opens to

```
sig[64] ‖ body
sig  = Ed25519(the owner's eSeed, "eusafe-share key v1" ‖ 0x00 ‖ ASCII "<cid> <kid> <base64(handed)>" ‖ 0x00 ‖ body)
body = one JSON object, UTF-8, signed as the bytes it is written in:
```

| key | type | |
|---|---|---|
| `v` | number | 1. Larger: a later eusafe's; the collection is then not written by this one. |
| `owner`, `salt` | b64u | the owner's ePub, and the 16 bytes that with it give `cid` (§19.2). |
| `csign` | b64u | the collection's signing key (§19.2). Members cannot work it out from `owner`; they take it from here. |
| `n` | number | the generation, from 1; one more than the largest among `prev`. |
| `prev` | array of line hashes | the key line(s) this one follows: none for the first, one usually, several when it joins lines that two of the owner's devices wrote apart. |
| `name` | text | the collection's name. |
| `single` | boolean | made by "Share…" on one entry; only how it is shown. |
| `members` | array of `{"x","e","name"}` | everyone handed this key, the owner among them (b64u keys; the name as in their code). |
| `old` | object `{kid: b64u K}` | every earlier key its writer held. |
| `closed` | array of `{"e","until","heads":{deviceId:[line hashes]}}` | for a member removed: their ePub, the largest generation whose key they were handed before that, and per device the last entry lines of theirs the owner had seen. Carried from line to line. |
| `at`, `dev` | number, text | when and on which of the owner's devices. |

A key line is **valid** to a reader who has its K (from a slot, or from
`old` of another valid key line) when: `kid` is K's; the body opens; `owner`
and `salt` give `cid`; the signature holds under `owner`; `n` ≥ 1; `owner` is
among `members`; `members` are 1 to 64, none twice; `outer` holds under the
body's `csign`. A key line whose K the reader has not is carried unread; it
is **the owner's, and not for this reader** when its `outer` holds under the
`csign` of a key line the reader found valid, and damage otherwise. A reader
who holds a valid key line and finds one of the owner's that is not for them
has been removed (or reads from before they were added): eusafe then writes
nothing more into the collection and says so. Without `outer`, anyone holding
the files could write a line that made every member look removed.

### 19.4 An entry line

```
ESL1 <cid> <kid> <base64(nonce[12] ‖ AES-256-GCM ciphertext ‖ tag[16])>
```

sealed with `lineKey` of the key `kid`, associated data ASCII `ESL1 <cid> <kid>`,
opening to

```
sig[64] ‖ JSON
sig = Ed25519(the writer's eSeed, "eusafe-share line v1" ‖ 0x00 ‖ ASCII "<cid> <kid>" ‖ 0x00 ‖ JSON)
```

The JSON is one version of one entry exactly as §5, with two more keys:
`by`, the writer's ePub (b64u), and `prev`, the hash of the entry line this
device wrote before this one in this collection (empty for its first).
`seq` counts this device's versions in this collection. No `files`, no
`passkeys`: eusafe does not write them here, and a reader takes none from a
collection's line whatever it says (2026-12-15; until then "carried if
found"). `uid` is 32 lower-case hex characters, and `kind` is none of
`person`, `share`, `site`, `breach` or a held password's.

### 19.5 Reading a collection

1. Every line of every file. The set of lines is all there is.
2. **Keys.** For each key line, work out the reader's `mark` and look for
   the slot; open K. For each valid key line, take its `old`. Repeat until
   nothing new opens (a key from `old` may open a key line the reader was
   never handed).
3. **Heads.** The valid key lines no other valid key line names in `prev`.
   The **tip** is the head with the largest `n`, then the largest hash. Its
   `name`, `members` and `closed` are the collection's. More than one head
   is said; one of the owner's devices then writes a line over all of them
   (§19.6).
4. **Entry lines.** One counts when: its `kid` is a valid key line's; it
   opens; the signature holds under `by`; `by` is among the `members` of
   THAT key line (the one that made `kid`); it is a valid version (§5); and,
   for every object of any valid key line's `closed` with `e` = `by` and
   `until` ≥ that key line's `n`: the line is one of its `heads` for the
   line's `dev`, or is reached from one by following `prev` through lines
   that themselves count for this object; and (2026-12-15) its `uid` and
   `kind` are a collection's to hold (§19.4): a member cannot write one of
   the reader's own records (§18.3). Everything else is refused and
   counted, with why.
4a. **An entry is (place, uid), never the uid alone** (2026-12-25). A uid
   is 128 random bits; one that two places hold was written to meet. An
   entry of a collection whose `uid` the reader's own vault also holds is
   not shown: the vault's own stands (as before), and it is now said. Of
   two JOINED collections that hold one `uid`, the one the vault's own
   `moved` line names in `to` (§19.9) holds it; without that word, the one
   in which THE READER signed a counting line of that `uid` (their own `by`,
   from any of their devices), if there is exactly one: a released build's
   move did sign it there, nobody else can, and the signature is over the
   collection's id, so it cannot be carried into another. Where the reader's
   hand is in none or in several, the one they SAID is right (`vouch`: a
   field `Under` in their own `share-<cid>` record of the other, holding the
   ids of the collections that are right over it), else neither is shown,
   filled or written to. An entry of a joined collection that one they LEFT
   holds too is shown, and until one of these three speaks for it neither
   filled nor written to (2026-12-26). It
   is told to the person as news of its own, one sentence for each pair of
   collections with the count (`VaultState.hidden`), never among the lines
   that could not be read. That one collection claims MANY uids of another
   decides nothing: which of the two came second is written only in lines
   their own writers wrote. No order decides: not the collections' ids (their makers choose
   them; until this date the first by id won), not the times in the lines
   (their writers'), not which was joined first. A save names the place its
   entry was opened in and is refused if the entry is not there
   (`VaultSession.save`'s `openedIn`); a save that names no place is refused
   for a uid held back like that. `SixthReaderTest`, `SeventhReaderTest`.
5. The versions become entries as in §6 (the same order, the same rule for
   two versions numbered alike).

### 19.6 Writing

An entry line is sealed under the tip's key. Only the owner writes key
lines, always with a new K and a new `eph`:

- **first**: `n` 1, no `prev`, the owner the one member;
- **a member added, or the name changed**: `prev` the tip, `members` as they
  are to be, `old` every key the owner holds, `closed` as the tip's (every earlier object stays: a person added again is
  a member of the NEW key, and the old objects still bound what they wrote
  under the old ones);
- **a member removed**: the same, and one more object in `closed`: their
  ePub, `until` the tip's `n`, and per device the entry lines of theirs that
  count and that no other counting line of that device names in `prev`;
- **several heads**: `prev` all of them; `members` those in every head, and
  those in any head that the newest key line all heads descend from did not
  have (added by one side); `closed` and `old` of all together.

The private copy, the folder and what is put back are as §7, per collection:
this device's own file is the union of both copies, another device's file is
written only when the folder lacks it, and lines this device holds that the
folder holds in no file are appended to this device's own.

As in §7 (2026-12-25): a file is read line by line; one that holds NO LINE
OF THE COLLECTION is not copied and never put back; of any other,
only the collection's lines are taken (what is new here is read up to the
ceilings at a time, and read on while it is the collection's); a line under a
key that is not here stays, and is judged again when any file changes. This device's own file in a folder, where
it holds that many, is not written over, because a line may be under a key
that is still on its way: it is said, with what to delete. A line of the collection is: a key line the reader holds as valid, or
one whose outer signature a collection key the reader knows made (a key line
written after the reader was removed); an entry line that a key of the
collection opens; a line of a later format, where the collection's own key
line says such a format is used (the word alone is anyone's to write). So a person who has the files
and holds no key (never added) keeps no copy of them. The judging is asked
again whenever any file of the collection changes, since a key may have come
in another file. A member is told which file was left; someone with no key
is told nothing.

### 19.7 The hand-over file

`<name>.eushare`, text: a first line `eusafe-share 1 <cid>`, then every line
of the collection the device holds, in any order. It is read exactly as a
device's file is. Taken in, its lines go into the taker's own file of that
collection (what it already holds is not added twice). A file may hold lines
of one collection only; lines naming another `cid` are damage.

### 19.8 Limits and what shows

At most 64 members. To whoever holds the files: the collection's id and
every `kid` (so how often its members or name changed, and when); how many
slots each key line has (how many members, not who); which device files
there are and how they grow; the size of every line. A slot's `mark` differs
in every key line, so a member cannot be followed from line to line by it.
Nothing says that a set of lines is complete (as §13).

### 19.9 Where a shared entry was before

An entry moved from the vault into a collection is written there under a new
uid, and the vault's own entry ends with one more ordinary line of §5:
`deleted: true`, and one key more, **`moved`**: the uid it has in the
collection; and, written since 2026-12-26, **`to`**: that collection's id, a
colon, and the same uid again (beside any other `moved` it says nothing: a
build that does not know it carries it on).
Both are that line's alone (a later line of the same uid never carries
them). `to` is the vault's own word for where the entry belongs, which only
the vault's key can write (§19.5, 4a); a line without it (every build to
2026-12-23.2) is read as before, and speaks of the one collection in which
the reader signed a line of that uid (§19.5, 4a). The line's `v` is unchanged: an older eusafe passes over
`to` as over any key it does not know, and carries nothing of it on. A reader that does not know it sees a deleted entry with its
whole history, which is true. eusafe reads it as: while an entry of that uid
is among the person's in THAT collection (never in another that holds an
entry under the same uid: such a one is given none of its history, and is never written into it), the ended entry is not
listed under Deleted; it is that shared entry's earlier history
(`VaultState.before`). Taken back into the vault by the same person, the
entry goes on under its first uid. `ShareTest`
(`aSharedEntryStaysOneEntryWhereItWasAndComesBackAsItself`).

## 20. A sealed page for someone without eusafe

`Outsider.kt`, `resources/…/outsider.html`; `OutsiderTest` (which opens what
eusafe seals with node's WebCrypto, running the page's own script).

```
code    = 16 random bytes as 12 words, exactly as BIP39 writes 128 bits (4 bits of SHA-256 as the check)
text    = the 12 words in small letters with one space between
key     = HKDF-SHA256(ikm = text as UTF-8, salt = 16 random bytes, info = "eusafe-outsider v1", 32 bytes)
head    = a JSON text: {"made":<ms>,"from":"<name, may be empty>","until":<ms, optional>}
box     = AES-256-GCM(key, iv = 12 random bytes, aad = "eusafe-outsider v1" ‖ 0x00 ‖ head as UTF-8, plain) ‖ tag[16]
plain   = {"entries":[{"kind","title","user","password","urls":[…],"notes","totp","fields":[{"name","value","hidden"}]}], "note":"…"} as UTF-8
```

In the page they are one JSON object in a `<script type="application/json"
id="sealed">` element: `{"kind":"eusafe-outsider","v":1,"salt":<base64>,
"iv":<base64>,"box":<base64>,"head":<the head text, as a JSON string>}`
(`<` written `<`). The reader's typing is made small letters, everything
that is not a letter a separator, joined with single spaces. `head` is
readable by anyone with the file and is authenticated: a changed `until`
does not open. `until` is advisory (docs/EUSAFE.md §14.11): the page declines
after it; the format does not. The page's policy is `default-src 'none'`
with inline script and style only; it sets no cookie, stores nothing and
asks for nothing.

Vector: `fixtures/sharing/vectors.json`, `outsider`.

## 21. The carry folder: the vault as eusync carries it

`CarryFolder.kt`; `CarryFolderTest`. Where the person keeps the vault with
eusync (docs/EUSAFE.md §14.11), the folder of §4 is `vault/` inside eusafe's
carry folder (`~/.local/share/eusafe/carry/vault` on a computer, the app's
`files/carry/vault` on a phone), carried by eusync at
`eusuite/eulock/vault/` beside the person's record. It is the folder of §4
with two differences, both because a file handed through the phone's family
door is at most 512 KB:

- **Lines in files of at most 256 KiB.** A device's lines are in
  `<deviceId>.eulock`, then `<deviceId>.2.eulock`, `<deviceId>.3.eulock`, …
  (and `.eushare` alike): a file is closed when the next line would take it
  past 262 144 bytes, and only the last one grows. A reader takes every such
  file as §4 says (the name means nothing). One line longer than that has a
  file to itself; a line over 512 KB cannot pass the phone's door, and the
  device that holds it says so.
- **A kept file in pieces.** `files/<fileId>.eufile` is
  `files/<fileId>.eufile.0001`, `.0002`, … of 262 144 bytes each (the last
  shorter), which joined in order are the sealed file of §15.1. A piece
  missing or short makes the join fail §15.1's check: "not here yet". A file
  erased for good has every piece replaced by an EMPTY file of the same
  name, because eusync never deletes a carried file for being absent
  somewhere; an empty piece means erased.

eusync joins two copies of a `.eulock` or `.eushare` file that differ by
taking every line of both (`MirrorSync`, carry mode), never by keeping a
second copy.

### 21.1 Between two people, through a room both carry (built 2026-12-15)

eusync-core `PeoplePass.kt`; `SuitePassTest`
(`aRoomCarriesWhatEusafeSharesBetweenItsPeopleAndNothingElse`); eusafe-core
`VaultSession.roomsDir`, `ShareTest`
(`aCollectionGoesToAPersonThroughARoomOfEusyncsWithNothingHandedOver`).

eusync already carries a shared room between the people in it. For every
such room that has storage of its own (not one kept inside a person's
record), there is a folder in eusafe's carry folder:

```
carry/with/.on                        empty; a computer only: eusafe's word that the person agreed. Never carried
carry/with/<tag>/room.json            {"name": "<the room's name>"}   written by eusync, never carried
carry/with/<tag>/<cid>/<deviceId>.eushare, .2.eushare, …              written by eusafe (and by eusync, arriving)
```

`<tag>` is the first 24 hex characters of SHA-256 over the UTF-8 bytes of
`eusafe-room v1`, one zero byte, and eusync's key for the room (its storage
folder's id or address): the same for everyone in the room, and nothing that
finds the room. eusync carries exactly the paths `<32 hex>/<one name>` under
`with/<tag>/` to `eusuite/eulock/<cid>/` IN THAT ROOM'S STORAGE and back, in
carry mode (above: lines joined, nothing deleted for being absent), with
agreements of its own. Anything else there is not taken in, and `room.json`
is not sent. The person's own record never carries `with/`.

eusafe decides what is in a room's folder: every collection the person has
joined that has a member whose person entry (§18) names that room in `Room`;
and every collection already there that this person's words open (so an
answer goes back the way the offer came, and the one who receives sets
nothing up). A collection there that the words do not open is left as it
lies: it is between other people of the room. Taking a room off a person
stops later collections going there; what was carried stays in the room's
storage (eusync never deletes a carried file), and only removing the member
(§19) stops them reading what is written after.

What the room's storage and everyone in the room see: §19.8, per collection,
and that those collections are carried by this room.
