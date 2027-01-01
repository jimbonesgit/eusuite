# eusafe — the security home of the eu family (plan 2026-11-14; v1 built 2026-11-15)

**Renamed 2026-11-22: this app was eulock.** (Jim: the family's security
home in general, not only passwords; and eutime for euclock "would remove the
room for error on both sides".) What changed: the name people see, the
modules (`eusafe-core/`, `eusafe-ui/`, `eusafe/`, `eusafe-desktop/`), the
desktop package and program (`eusafe`), the family name (seam authority
`com.eumeter.eusafe.family`, `eu://eusafe/…`, the socket `eusafe.sock`, the
bridge socket `$XDG_RUNTIME_DIR/eusafe/agent.sock`). What did NOT, on
purpose: the Android id `com.eumeter.keys` and the Kotlin package; and
everything already written — the vault folder is still named `eulock`, its
files `*.eulock` and `eulock.json`, the key label `eulock/v1`, the stored
kinds (`eulock-vault`, `eulock-backup`, `eulock-export`), the keystore
aliases, and the carry folder `eusuite/eulock`. A vault made before the
rename opens unchanged, and Recover.java is untouched. On a computer,
`~/.config/eulock` and `~/.local/share/eulock` are renamed to `…/eusafe` at
the first start (eu-desk `OldHome`: a rename, never a copy or a delete; if
both exist neither is touched and the window says so). The name eulock was
euhome's before 2026-10-29, which is why `com.eumeter.eulock` is euhome's id
and has nothing to do with this app. Below, the name is written as it is
today throughout, also where words said before the rename are quoted; they
said "eulock" then.

eusafe is the family's security home: where every eu app's secrets are kept,
unlocked and recovered. It runs on the phone and the desktop. This plan supersedes
[ENCRYPTED_ROOMS.md](ENCRYPTED_ROOMS.md) (2026-10-22 / 10-29); every decision
made there still stands and is restated here.

## 1. Why now

When encryption was first discussed (2026-10-22) the family was eumeter and
eusync. Now eumeter also records phone use (via euhome) and browsing history
(via eubrowser). eumessages keeps a copy of every message. eufiles links
Drive and server folders. eusync holds server passwords. The more personal
the data, the more encryption is worth, and the "don't keep truly sensitive
things in eumeter" warning undercuts the whole idea of the app.

What is exposed today:

| Data | Where it sits | Readable by |
|---|---|---|
| Browsing history (`browser-use/<writer>/<date>.csv`) | main record → Drive | anyone with the Drive account; any desktop program |
| Phone use (`phone-use/<writer>/<date>.csv`) | main record → Drive | the same, plus phone apps with broad storage access |
| Room folders and the main record | shared storage on the phone, `~/eumeter` on the desktop, Drive | the same |
| WebDAV passwords / tokens | eusync's JSON (phone app sandbox; desktop `~/.config/eusync/`) | on the desktop, any program you run |
| eusync invite codes | carry the WebDAV password in the clear | anyone who sees the code |
| Messages (eumessages `messages.db`) | phone app sandbox | protected by Android's sandbox and device encryption |
| Passwords for everything else | wherever you keep them now | outside the family |

## 2. What it protects against, plainly

**Protects against:** someone getting into Drive or the Google account, or a
WebDAV server's operator; other phone apps reading shared storage; a stolen
laptop's files; someone picking up an unlocked phone (locks); secrets
leaking through invite codes.

**The first of these is held for the rest of the device too since 2026-12-25** (the seventh read). What lies in the storage
is data and never an instruction: it cannot make eusync, or an app it carries for, read files that are not part of
what is carried (docs/EUSYNC_SPEC.md §17). Until then the vault itself was safe from the storage's holder, but other
files of the computer's account were not. Whoever thinks someone else could write to their storage should, after
updating, choose a new eusafe passphrase and replace keys that lay unprotected on the computer.

**Does not protect against:** malware running as you on the desktop (on Linux
any program you run can reach your files and talk to eusafe); a compromised
eu app; someone who already holds a key; being forced to unlock. The app
must say this, not imply more.

**The key and the disk on the computer, as far as eusafe sees to it (2026-12-24, §14.35, the fourth read).**
While eusafe is unlocked the vault's key is in its memory. eusafe keeps it from being written out by a crash
(its limit for a core file is one byte, so no file is written and no crash collector is started), from being
dumped through Java's own tools (`jcmd`, `jmap`: that door is switched off), and from the picture of memory
that hibernation writes (it locks before the computer sleeps, where logind tells it and waits for it). It does
NOT keep it from: a program of your account that the system lets read another program's memory (on Ubuntu a
program may only do that to its own children; where `kernel.yama.ptrace_scope` is 0, any may); swap that is not
encrypted, where a page holding the key can be written while eusafe is unlocked; whoever starts eusafe with Java
options of their own in the environment, which can undo the two switches (eusafe says so in its window); a
computer without systemd's logind, or one put to sleep in a way logind does not wait for, where eusafe locks on
waking as before. A locked eusafe holds no key. What it may still hold of what was shown: §14.61.

## 3. Rules carried over (settled)

- **Never forced.** Like eusync, eusafe is optional. Every app works without
  it, exactly as today. No unprompted prompts.
- **Manual only until trusted.** Nothing encrypts by itself. Each thing is
  switched on by hand. First use is on things that don't matter, with
  rigorous tests. Encryption on by default only once it is highly trusted.
- **eusync never holds a content key.** It carries ciphertext like any other
  file. The only networked app can never read encrypted content.
- **eusafe has no internet** and no special access (no accessibility,
  notification or usage access). Anything new it would need (for example the
  autofill role, §8) is asked for first.
- **Rooms are the boundary inside the record.** Encryption is chosen per
  room; cabinets cannot be kept apart. Windows onto an encrypted room still
  work while it is open.
- **eumeter locks, eusafe opens.** Any app can lock its own things and forget
  the key; only eusafe can open them.
- **A lost key is lost data.** The recovery phrase is required before the
  first encrypted thing exists, with plain warnings.

## 4. Roles

- **eusafe** holds the keys and does the ceremony: the recovery phrase, your
  identity key, unlocking (fingerprint / PIN on the phone, keyring or
  passphrase on the desktop), unlock sessions with time-outs, adding members
  and devices, rotating keys, and the vault (§8). On the phone it answers
  other eu apps over a signature-only seam (`KEY_SEAM`), through a bound
  service or provider call, never broadcasts. On the desktop it is a small
  agent behind a user-only socket. It gives one place to unlock, not
  isolation (see §2).
- **eucrypt** is one shared library (pure Kotlin, phone and desktop) with
  every format in it: file, journal line, key envelope, vault entry. Apps
  never write their own crypto.
- **Each app encrypts and decrypts its own files** with eucrypt, using keys
  eusafe hands it while a thing is unlocked. Keys live only in memory.
- **eusync** carries ciphertext, keeps change detection on local file state,
  and gets its own server passwords from the vault when eusafe is present
  (plain JSON as today when it isn't).

## 5. Keys

- **Recovery phrase:** 24 random words (256 bits). Because it is fully
  random it needs no slow password hashing. Argon2 is needed only if a typed
  desktop passphrase is offered, and that is a dependency to ask about. The
  phrase rebuilds your identity on a new device.
- **Identity key pair** per person, derived from the phrase. On the phone the
  private half is wrapped by an Android keystore key behind the fingerprint /
  PIN. On the desktop it is wrapped by the system keyring or a passphrase.
  Uninstalling eusafe deletes its keystore keys, so the phrase is the only
  way back.
- **One data key per protected thing** (a room, a stream, the vault, an
  encrypted folder). The thing **carries its own key**: an envelope per member,
  sealed to that member's identity public key, stored inside the folder
  itself. A new device, an added member or a rotated key then syncs through
  the folder like anything else, and backups are self-contained.
- **Sealed writes:** a thing also has a public key, so anything can add to it
  while it is locked (an alarm logging an entry, the nightly phone-use file,
  eubrowser's outbox) but only an unlocked device can read it back. This is
  what makes background writes and locking compatible.
- **Epochs:** each key has a number. Rotating a key starts a new epoch. Old
  keys are kept forever, because older journals and backups need them. Only
  the room's host rotates, so two rotations never fork a room.

## 6. Formats (in eucrypt)

- **Every encrypted file starts with a header:** magic, format version,
  epoch, key id. Files are streamed in authenticated chunks (about 64 KB),
  with order and a final-chunk mark so a cut-off file is detected. A file is
  never held whole in memory: `data.json` is ~12 MB and holding it whole has
  crashed eumeter before.
- **Journal lines:** writer and sequence number stay readable, so eusync's
  gap detection still works; the content is encrypted per line. A damaged
  line fails visibly instead of turning into garbage.
- **Encrypted files get distinct names** (for example `data.json.enc`), so
  an older reader never mistakes them for plain files.
- **Primitives:** v1 needs only symmetric crypto, so it uses the platform's
  own (AES-256-GCM, HMAC-SHA256/HKDF, PBKDF2, SHA-256) and no crypto library.
  (Since 2026-12-15 one piece is not the platform's: Argon2id, §14.5.)
  The public-key parts (sealed writes, member envelopes) are not built; when
  they are, a vetted library such as Tink is still the recommendation and still
  Jim's call, as X25519 on Android is believed to need API 33+.

## 7. Data-loss guards (before anything is encrypted)

- **Format guard, first and alone:** every app (eumeter phone + desktop,
  eusync phone + desktop, later others) learns to **refuse a folder whose
  format version it doesn't know**. It never reads such a folder as empty,
  never writes into it, and never rebuilds it in plain text from a database.
  This ships one release before any encryption exists, and is safe to build
  now.
- **Unreadable never means empty.** A file that fails to decrypt stops the
  run, says so, and is left alone. This follows the empty-base-merge
  incidents.
- **The test matrix before each step:** wrong key, missing key, cut-off and
  damaged files, mixed epochs, an older app version meeting an encrypted
  folder, killed mid-write, two devices rotating at once, switching
  encryption on or off while a device is offline, backup restore, key loss
  and recovery.

## 8. What eusafe can hold, by usefulness

1. **Sync secrets.** WebDAV passwords and tokens move from eusync's JSON into
   the vault. Invite codes stop carrying passwords in the clear: the code is
   sealed, and a short pass code is given separately (in person or over a
   different channel). This is small, immediately useful, and fixes the
   desktop's plain `~/.config` file.
2. **Encrypted streams.** phone-use and browser-use daily files are sealed to
   your identity key as they are written. These are the most sensitive data
   in the record and the **safest first target**: written once, never merged,
   never Obsidian material. Reading them in eumeter needs an unlock.
3. **App locks.** eumessages, eufiles, euview and eumeter rooms ask eusafe to
   unlock before showing anything; one unlock opens a short session for all
   of them. It is a gate where the data is already sandboxed (eumessages),
   and real where the data is encrypted.
4. **Password manager.** Passwords, one-time 2FA codes (TOTP, fully offline)
   and secure notes, as vault entries: rows with uid and updatedAt, each
   encrypted, merged by the same rules as the record. The vault syncs as
   ciphertext through eusync. Import from browser and other managers' CSV
   exports. Filling passwords:
   - **Phone:** Android's autofill service, a system role the person picks in
     Settings. It is a special access, held by eusafe alone; ask before
     adding it. Passkeys (Android's credential provider, Android 14+):
     built 2026-12-15, §14.10.
   - **Desktop:** eubrowser's layer talks to the desktop agent. Other
     programs copy from eusafe, with the clipboard cleared after a short time.
   - No breach checks: eusafe has no internet.
5. **Encrypted rooms**, as decided (§9).
6. **Encrypted folders** in eufiles, opened in euview, using the same file
   format.
7. **The main record**, last (§9).

## 9. Rooms and the main record

- **Folder-level encryption:** eumeter writes only ciphertext into an
  encrypted room's folder and no plain projections (standing-notes/*.md,
  quick-notes/).
- **Phone lock depth:** the phone keeps every row in one database
  (`eumeter.db`) and builds room folders from it. Encrypting the folder
  protects Drive and shared storage, but a locked room's rows stay readable
  in the app's private database. **Proposed:** accept that a phone lock is a
  gate in the app (protected by Android's sandbox and device encryption) and
  say so. The alternative, a separate encrypted database per room, needs
  SQLCipher and breaks the one-database design. The desktop works from the
  folder, so a lock there is real.
- **Shared rooms:** a member's envelope is added at invitation. Removing a
  member is a rotation by the host. Anyone holding the key can write rows
  that claim another writer, as today; per-device signatures may come later.
  A removed member keeps what they already saw.
- **The main record** becomes encryptable once rooms are trusted, by
  treating it as "room zero" with its Obsidian projections switched off. Its
  hardest parts (the streams) are already done by then.

## 10. Leaks that need a rule while locked

- Room names sit in the main record and show on doors.
- Reminder and alarm notifications on the lock screen.
- Sync history and tray text, and `alarm.log` / `freeze.log`.
- Android's recent-apps thumbnail (block it while something encrypted is
  open).
- Home-screen windows, widgets and search results.
- File names, sizes and times still show patterns of activity.

## 11. Order of work

Each step only after the one before is trusted:

1. **Format guard** in every app (§7). Encrypts nothing.
2. **eucrypt** with its formats and the fault tests, used by nothing yet.
3. **eusafe v1** on phone and desktop: recovery phrase, identity, unlock
   sessions, app locks, sync secrets in the vault, sealed invites.
4. **Encrypted streams** (phone-use, browser-use), switched on by hand.
5. **Password vault**: entries, TOTP, import, desktop eubrowser bridge, then
   phone autofill once asked.
6. **Encrypted rooms**, in unimportant private rooms first.
7. **Encrypted folders** (eufiles / euview).
8. **Main record.**
9. **Default on**, only once highly trusted.

## 12. Decisions waiting on Jim

- Tink (or another vetted library) for the public-key parts, when they come
  (v1 needs none, see §6).
- Phone lock depth: an honest gate (proposed) or a database per room.
- Whether a locked room's name may sit in the main record and show on its
  door, or the door says "Locked room".
- What a locked room's reminder notification says (proposed: "Reminder in
  <room>" with no text).

Later work, written down so it is not lost (not a question):

- **eusafe's memory closed to other programs of the account** (Jim, 2026-12-25: later). On the computer, a
  program of the same account can still read a running, unlocked eusafe's memory where the system allows it
  (`/proc/<pid>/mem`, a debugger). `prctl(PR_SET_DUMPABLE, 0)` at the very start closes that to all but the
  administrator; it needs a call into the C library before anything of a vault is read, and a look at what it
  takes away (our own freeze notes by `jstack`). §14.35 closed the core file and Java's attach door, §14.49 the
  crash report; this is the piece left.

Answered since, kept here so nobody asks again:

- **The mark: L2**, chosen by Jim 2026-11-19 (candidates L1–L6 in
  `docs/marks/eulock-candidates.svg`).
- **Desktop unlocking: a typed passphrase of eusafe's own** (at least 8
  characters; PBKDF2-HMAC-SHA256 then, Argon2id since 2026-12-15, §14.5; no
  system keyring), by the
  unlocking rule built 2026-11-22 (§13, "Unlocking").
- **The autofill role on the phone: yes, and built**: Android's autofill
  service, off until the person turns it on, offered after the first login is
  saved and as a row in Settings (§13, "Filling in other apps" and "First run").

Until this is built and trusted, eumeter must keep advising against putting
truly sensitive content in any record.

## 13. Built: v1 (2026-11-15) — standalone, not wired into any app

A personal vault — logins, one-time codes, secure notes — on the phone and
the desktop. (As of v1 no other app talked to it and it was not in the
install scripts; since then: Protect, eubrowser's filling, and both install
scripts carry it as `eusafe`.)

| Part | Where |
|---|---|
| Core (phrase, keys, line format, vault, codes, generator) | `eusafe-core/` (pure JVM, platform crypto only) |
| Recovery without eusafe | `eusafe-core/recovery/Recover.java` — `java Recover.java <folder>` |
| Screens, shared by both apps | `eusafe-ui/kotlin/` (compiled into both, like ui-core) |
| Phone app | `eusafe/` — Android id **com.eumeter.keys** (euhome kept com.eumeter.eulock) |
| Desktop app | `eusafe-desktop/` (deb `eusafe`) |

**Recovery, the part that matters most.**
- The 24 words are BIP39 (official English list, checked by hash at every
  start) encoding 32 random bytes. Every key is DERIVED from those bytes with
  fixed labels (spelt out in the README the folder carries): nothing random is stored anywhere,
  so **the words plus any surviving `vault/*.eulock` files recover
  everything**, with no device, no eulock.json, no app.
- Each device appends only to its own file (`vault/<device>.eulock`), so
  sync never has to choose between copies; conflict copies are read too.
  Every save is a new version; nothing is ever deleted (deletes are
  versions too, restorable). A damaged or cut-off line is reported and
  skipped, never fatal. A device file missing from the folder is put back by
  any device that holds it.
- One slip in the words (a wrong, unreadable or "?" word, a missing word, or
  two swapped neighbours) is found by checking candidates against the
  vault's key id, both in the apps and in Recover.java. Nothing is guessed
  without a vault to confirm it.
- The folder holds a plain README explaining exactly this.
- Pinned by tests: published BIP39 and RFC 5869/6238 vectors, the key ids of
  fixed phrases, a line sealed by an independent implementation (Python
  `cryptography`), Recover.java run for real against vaults the core wrote,
  and a full set-up → lock → recover-on-another-computer flow.

**Unlocking** (as built 2026-11-22; the first version, 2026-11-15, had the
fingerprint alone on the phone and asked for the 24 words whenever it
couldn't be used). Jim: "keep it simple. Fingerprint is easiest; a phone
PIN / password is fine for most cases; users can choose more secure when
wanted."
- **A PIN or passphrase of eusafe's own** on both: the phone (at least 6
  characters, digits or words; not the screen lock's PIN) and the computer (a
  passphrase, at least 8). It wraps the phrase's bytes in the device's own
  record (PBKDF2-HMAC-SHA256, 600 000 rounds, AES-GCM; Argon2id since
  2026-12-15, §14.5), and on Android that is
  sealed once more by a keystore key. Nothing new goes to the synced folder.
- **The fingerprint beside it** on the phone ("Also open with fingerprint"):
  an Android keystore key that needs the fingerprint for every use (minSdk
  30). Wherever the fingerprint can't be used (no reader, the autofill sheet,
  Android having reset the key after a new fingerprint was added) the PIN or
  passphrase opens it, not the 24 words.
- **Wrong tries wait**: five free, then 30 s, doubling up to 15 min. The 24
  words never wait and always open it.
- **A fresh unlock** (a PIN, passphrase or fingerprint given just now) is
  asked for the acts that matter: showing the recovery words, turning the
  fingerprint on, changing the PIN, and Export.
- Until the recovery words are written down, the PIN or passphrase is the
  only way in, so it can't be removed and the device can't be forgotten. The
  device record is also kept as a second copy (`device.json.bak`); a record
  that is damaged has its own screen and is never shown as a first run.
- Auto-lock after idle (1/5/15/60 min) and after 30 s away. Stricter
  settings are choices, never the default.

**Safety rails.** Never writes into a folder holding another phrase's vault
(even without its eulock.json); refuses to change a vault written by a newer
format; refuses to leave a device while it holds changes the folder lacks;
an earlier vault's private copy is set aside, never deleted. Phone:
FLAG_SECURE, no backup or device transfer, sensitive clipboard cleared after
30 s; one permission (USE_BIOMETRIC, never asked for); no internet.

**Added 2026-11-15 (second round):**
- **Bringing a vault in** (Settings › Bring in from another password
  manager), 1Password first: its full export (.1pux — read straight from the
  ZIP, built to 1Password's published layout) and CSV (1Password's, and
  Bitwarden, Chrome, Firefox and others). Nothing is dropped: every item
  becomes an entry, fields without a slot become extra fields (secret ones
  hidden), archived items arrive deleted (restorable), 1Password's old
  passwords become the entry's history. Attached files can't come yet and are
  named. A preview comes first; re-importing updates, never doubles. A
  standing reminder says to delete the plain-text export afterwards. NOT yet
  tried on a real 1Password export — only on files built to its documented
  shape.
- **Filling in other apps** (phone): Android's autofill service, off until the
  person chooses eusafe in Android's settings (eusafe Settings has the
  button). The service never opens the vault: it offers one "Fill with
  eusafe" line, and only after unlocking are logins matched and filled.
  Matching is strict (same host or a subdomain, never across public suffixes;
  apps by package only); picking a login saved for another site warns that
  look-alike pages steal passwords. Signing in somewhere new offers to save
  it, after an unlock. Never run on a phone or an emulator.

**Added 2026-11-15 (third round) — filling in eubrowser** (Jim: "for
browser this is the only way and we absolutely do want"; 1Password as the
model):
- **Desktop:** eusafe desktop answers eubrowser over a Unix socket only the
  person's account can reach (`$XDG_RUNTIME_DIR/eusafe/agent.sock`), one JSON
  request per connection (`eusafe-desktop/.../Bridge.kt`). Off until
  Settings › Filling in eubrowser › "Let eubrowser fill and save logins";
  eubrowser connects once and the person allows it in eusafe (token, stored
  hashed; removable). Answers only while unlocked (otherwise eusafe comes
  forward to unlock, and a save waits for it); a password only for an entry
  saved for the asking site, or one the person picked knowingly after a
  look-alike warning; lists never carry passwords. While filling is on,
  closing the window hides eusafe instead of quitting (and locks it only where
  the person set that; §14.16); opening it again brings it forward. Settings as 1Password's: suggestions under login
  boxes, offer to save new logins, connected browsers, Quit.
- **eubrowser** (its layer, `eubrowser/desktop/layer/eulock/`): toolbar
  button, Ctrl+\, the list under a focused login box, "Save/Update … in
  eusafe?" bar — behind its "Fill logins from eusafe" switch, plus "Let eusafe
  keep the passwords". Proven in a real headless Firefox 160 against a fake
  eusafe AND end to end against the real eusafe bridge
  (EubrowserEndToEndTest).
- **Phone:** nothing extra — Firefox for Android hands forms to Android's
  autofill, which eusafe's service answers (checked in GeckoView's source; not
  yet on a device).

**Added 2026-11-17 (after the first run on the phone) — none of it yet on a
phone:**
- **Fingerprint for most things.** The phone's key now takes a strong
  biometric ONLY (no screen-lock fallback) and the phone destroys it when a
  fingerprint is added: a key that also took the PIN would not be destroyed,
  which would make the PIN a second key to the vault. The fingerprint opens
  eusafe and autofill's sheet, and is asked again to show or copy a password
  or open an entry's editor unless one was given in the last 30 s. The 24
  words: first set-up, switching fingerprint unlock on or off, after the
  phone destroyed the key, recovery. The words are no longer SHOWN for a
  fingerprint (the desktop still shows them for its passphrase). Offered once,
  right after the first unlock with the words; never enabled by itself;
  Settings › "Unlock with fingerprint". `PhoneFlowTest` drives these rules
  on a stand-in phone.
- **One-time-code keys by QR** (phone): eusafe takes `otpauth://` links from
  any scanner or page; "Code key" / the scan icon offers the camera app (one
  picture into eusafe's cache, read with ZXing's decoder, deleted at once),
  a picture already on the phone, a ZXing-style scanner app, or the phone's
  own scanner. No camera permission, no internet. A scanned key is placed by
  the person (new login or an existing one) and saved only by Save.
- **Clipboard:** a copied secret is cleared after 45 s (one timer from the
  newest copy; said once per device). The folder chooser opens at the folder
  in use (else the last chosen, else Documents). The recovery words are
  hidden as typed, with an eye. Amber is the interactive colour; the logo's
  orange is in the mark only; the family's icons replace word buttons.

**Added 2026-11-17 (second pass: first run, home, settings) — rendered
(`PhoneFlowTest` pictures), not yet on a phone:**
- **Welcome is two doors**, a sentence each, one tap to start: "Keep
  passwords" and "Keep something safe". A third door, locking eumeter's
  record or rooms, is NOT shown: nothing of §8.5–8.7 exists (no format guard,
  no eucrypt, no seam), and an absence is never labelled. Set-up, as first
  built, was one idea a screen (why there are words → write them → check four
  → where the vault is kept → fingerprint) before anything could be saved.
  **Replaced 2026-11-22, see "First run" below.**
- **Home** leads with what is kept: search, then "Logins" and "Other
  secrets", most recently used first (ids of the entries last opened, in this
  device's own record; never synced), each head's "+" being its door. An empty
  vault shows the doors.
- **The non-login entry is "Other secret"** in every screen (stored
  `"kind":"note"` unchanged; REDUNDANCIES.md §1 option a′): its text is hidden
  until asked for, like a password. Notes live in eumeter.
- **The gear** at the top right of home (the family's `EuGearMenu`, mirrored
  in `eusafe-ui/…/Parts.kt`): Lock now, the fingerprint switch (leads to
  where the 24 words are typed), Lock after, Clear copies after (20 s / 45 s /
  2 min, per device; no "never"), then "Open settings".
- **Settings** (grouped 2026-12-07, F4; the family's `EuSettingsPages`, as
  euview's; phone and desktop from the same `eusafe-ui/…/Settings.kt`;
  compiled and unit-tested, not run on a device): one search field over a
  first page of groups, each its own page. Nothing was removed and every row
  keeps its words. In order: **This phone/computer** (PIN or passphrase,
  fingerprint on the phone, Lock by itself after, Clear copies after: the
  rows of the former page, in place), **Recovery** (the words, the drill,
  the folder, Recover.java, in place), **Autofill** / **Filling in
  eubrowser** (the platform's own section), **Bring in and export** (rows
  leading to Bring in passwords, Export and, where there is one, Protect:
  these stay the flows they were), **Look** (Theme, tones), **This vault**
  ("About this vault", open, and "Remove eusafe from this …"). A search
  result opens its group at that row. Back and Esc step out of a group or a
  search first. A link to Settings › Recovery (home's banner, the end of
  writing the words down) opens the settings at that group. What search
  reads is `SettingsWords` (`SettingsSearchTest`).

**First run, as decided 2026-12-20. This replaces "Usable at once" and "The
recovery words are offered and deferrable" of 2026-11-22, below.** Jim set
eusafe up on the computer, coming from 1Password, and landed on an empty "New
login": "this design is horrible, it feels unsafe and if the recovery phrase is
so important should be presented earlier. very bad ux i got confused even."
- **The welcome has a door for people coming from another password manager**:
  "Bring in passwords", naming 1Password, Bitwarden and browsers (`DOOR_IMPORT`).
- **The passphrase or PIN, then the 24 words**, by every door (`Route.FirstWords`,
  `WordsFlow(first = …)`): why, the words, four typed back. The passphrase is
  not asked again; it was chosen seconds ago. Everywhere else the words are
  still behind a fresh unlock. The backup folder is left to home.
- **"Later" stays**, as a quiet line on the first of those pages with the risk
  in one sentence under it: someone with no pen must not be stuck, or write the
  words into a file to get past the page. Later, and Back, go on as the door says.
- **Then what the person came for** (`afterSetUp`): the import page, the
  backups, or the editor, which now says "eusafe is set up", calls itself "Your
  first login" / "Your first secret" and has "Skip for now".
- **One page, however far along** (Jim, the same day: "soon as you do one the
  other seem lost … welcome screeens should be calmer and direct you to what
  you need and be similar no matter how far along you are as a user"). The
  welcome and home draw the same list, `SafeRows`: Passwords, Bring in passwords
  (while there are no logins), Other things to keep, Your eumeter record, Your
  other devices, Recovery words. Each stays in its place and its line says how
  it stands. Above it home has the search, at most ONE ask (`NextAsk`: the words
  first, then the other devices) and the four used last; the lists are one touch in.
- **Home asks for the words above everything** until they are written
  (`WordsAsk`), with nothing kept too; a vault set up before this gets it after the
  update. Where the record card at the top asks for them, that is the one ask.
- **The words in memory.** `startVault` hands its own copy over once
  (`takeFirstWords`); it is wiped when the words step goes, by a lock, by the
  window going and by closing. Unshown, it stands as long as a fresh unlock
  does (`FRESH_MS`, five minutes), then the passphrase is asked after all. It is in no
  file. The pass over this change: §14.14.
- `FirstRunTest` walks every door at a phone's and a window's size.

**First run, as built 2026-11-22 (U13–U16, U36–U43, U103–U106; compiled and
unit-tested, not run on a device):** "usable and secure, not locking down a
bank history."
- *(Replaced 2026-12-20, above.)* **Usable at once.** One screen: choose the PIN or passphrase ("Also open
  with fingerprint" on a phone that has a reader), and the vault is open on
  the editor of the door the person came in by. "I have a recovery phrase"
  is the other way in, for a vault that already exists.
- *(Replaced 2026-12-20, above.)* **The recovery words are offered and deferrable.** They exist from the
  first moment (every key derives from them) but writing them down is a
  standing task on home, "Write down your recovery words", using the same
  write-down and check-four screens. Leaving it loses nothing; home keeps
  asking; where the vault is kept (the folder) is a task of the same kind.
- **Shown again.** Settings › Recovery › "Show my recovery words", behind a
  fresh unlock. A device that opens only with the words themselves can't show
  them, and says so.
- **Export** (Settings › Export, behind a fresh unlock): an encrypted copy
  with a passphrase of its own, which "Bring in passwords" reads back here or
  on another device, or an open CSV, warned about and ticked before it is
  saved. Nothing is removed from the vault.
- **Codes**: one view of every one-time code (a launcher shortcut too);
  Google Authenticator's export QR is read offline.
- **Autofill is offered**, after the first login is saved and as a plain row
  in Settings; on the phone it leads to Android's own "Autofill service"
  list (the service is `com.eumeter.keys.fill.FillService`, unchanged by the
  rename, so a choice already made stands).
- Also: Save in the top bar, copy buttons on rows, search over notes and
  extra fields, recents first, failures that stay until dismissed.
- NOT built: "Make new recovery words" (every key derives from the words: it
  needs its own design).

**Not yet:** changing
the recovery phrase (needs its own design: the old phrase still opens any
copy left behind), the public-key parts and everything in §8.2–8.7. Never run
on a real phone.


**Added 2026-11-18 — Protect** (sealed versioned backups of eumeter,
eumessages and euweather, Settings › Protect; [EUSAFE_PROTECT.md](EUSAFE_PROTECT.md) §5)
and the sealed-record codec, built but not deployed ([RECORD_SEAL.md](RECORD_SEAL.md)).
Mark: **L2, chosen by Jim 2026-11-19** (candidates L1–L6 in `docs/marks/eulock-candidates.svg`).

**Added 2026-11-26 — the record at the front** (Jim: "eusafe should
probably right at front welcome tell users about how to secure their record
… beside the password manager"). Compiled, unit-tested and rendered
(`PhoneFlowTest` pictures `record-*.png`), not yet on a device.
- **Welcome** leads with "Keep your eumeter record safe" (only where Protect
  exists and eumeter is installed): what it is (a locked copy a day, kept a
  year, that only the 24 words open), the state now (not backed up by eusafe,
  no recovery words yet) and one button, "Protect my record", whose one
  set-up step ends on Protect instead of an editor (door `protect`). The two
  passwords doors follow. This replaces the 2026-11-17 rule that no record
  door is shown: Protect is real now. Sealing the record where it lives is
  still not built (RECORD_SEAL.md) and the card says so, behind "What it
  doesn't do yet".
- **Home** starts with "Your eumeter record": backed up or not (last time,
  where, or the failure), recovery words written or not, "Sealed where it
  lives: not yet", and ONE next step — switch Protect on, see what's wrong,
  then write the words (home's own words task waits while the card asks for
  them). All done, it is one quiet row leading to Protect.
- Under the name on the welcome and lock pages: "secure thyself"
  (`EuApps.EUSAFE.motto`).

**Added 2026-12-14 — suggested passwords** (Jim: "hold it at once,
remember per site. build it"). It came from another password manager's
faults: the suggestion's length could not be changed at the box, an adjusted
password got no offer to save and vanished from the list, and a missed offer
lost the password.

What it does:
- **A suggestion at a new-password box.** In eubrowser, under a box that
  asks for a new password, eusafe's list opens with a password in it. A box
  is read as new only when the page says so (`autocomplete="new-password"`),
  or it sits in a form with two or more password boxes and is not the one for
  the current password (said by the page, named "current"/"old", or the
  first of three). A box that takes the password the person already has is
  never read as new, and the saved logins are listed as before. On a page
  with no login saved, the menu opened by hand (button, Ctrl+\) has
  "Suggest a password".
- **Adjusted on the suggestion itself**: length (− / slider / +), symbols on
  or off, capitals and digits behind "More", "Make another". Each change
  makes a new one. No settings page, no default changed.
- **The site's own limit is read first**: the box's `maxlength`, `minlength`
  and `passwordrules` (required / allowed classes, a site's own list of
  symbols, max-consecutive) shape the first suggestion, and say what the
  controls may reach. What the site fixes is said in one line and not offered
  as a switch.
- **Held at once.** The moment a suggestion is filled or copied it is in the
  vault, without asking, as an entry of its own kind ("made": made for the
  site, with the time, not a login). eusafe holds it BEFORE the page gets it.
  Opening the list on that site again shows that password (when it was made;
  Fill again, Show, Copy, Save as a login), not a new one. "Make another"
  there replaces it; the one before stays in that entry's history, since the
  site may have taken it. In eusafe (phone and desktop) these sit in a fold
  of their own on home, "Made, not yet saved", plain, with no accent: each
  opens on its page (the password, the site, its history, "Save as a login").
- **The offer to save comes right at the fill**, the same for an adjusted
  password as for the first: a bar, "eusafe keeps the password made for
  <site>. Save it as a login?". Nothing becomes a login without that yes
  (holding is not a login). Where the site already has a login the bar offers
  "Update “<name>”" beside "Save as a new login". The username is often not
  typed yet: the yes takes what is on the page then, and a login saved
  without one takes the username at the sign-in, unasked (only a login that
  came from a held password). With "Not now", the sign-in's own bar knows
  the password again: the held entry BECOMES the login (same entry, so its
  history carries what was made on the way), or updates the login that is
  there, and never makes a second one.
- **Changing a password**: the login gets a new version, so the old password
  stays in its history, as with every save. A change form has no username
  box: where the site has one login, that is the one updated. The held entry
  is then put away in Deleted, restorable.
- **Remembered per site**: what the person set on a suggestion that they
  then used (length, sets) is kept for that site and is where the next
  suggestion there starts, inside what the box takes. Found as logins are
  (the host, a subdomain counting as the site). Never the default anywhere
  else.
- **The "again" box**: the other new-password boxes of the same form get the
  same password.
- **Phone**: Android's autofill cannot show controls inside another app. On
  a screen with a new-password box the one row reads "eusafe: fill, or
  suggest a password"; after the unlock, eusafe's own sheet shows the
  suggestion with the same controls (opened at once where eusafe has nothing
  for the site, else "Suggest a password" on the list of logins). Fill or
  Copy holds it, the sheet then asks "Save it as a login?" with the username
  from the screen, and goes back with the password in the new-password
  boxes. What is held for the site is a row on the sheet ("Fill the password
  made here"). Android's "Save this login?" goes through the same rule: a
  held password becomes or updates the login. No new permission.

How it is built:
- One set of rules for both, in `eusafe-core/…/Made.kt`: `Limits` (the
  site's), `Choice` (the person's), `Suggest` (the two together and the
  password, SecureRandom, the generator's sets), `SiteMemory`, `Made` (hold,
  the sign-in rule `onSubmit`, `keep`). `MadeTest`.
- **In the vault, nowhere else.** A held password and a site's settings are
  entry versions like any other, sealed and merged the same way: kinds
  `"made"` and `"site"` beside `"login"` and `"note"` (a site's settings in
  its extra fields: length, capitals, digits, symbols; its uid derives from
  the site, so two devices' settings are one entry). No plain file, no
  browser setting. Neither kind is ever offered as a login. An eusafe from
  before this shows them among its logins (it knows two kinds); nothing is
  lost either way. The encrypted export carries both; the CSV carries held
  passwords as rows and leaves site settings out. `Recover.java` prints both.
- **The bridge** (`Bridge.kt`): `suggest` (what is held for the site, said
  and never sent; asked to make one, a suggestion with what its controls may
  reach), `hold` (by the suggestion's id: only one this eusafe made, only for
  the site it was made for), `held` (the held password itself, for its site,
  when the person asks), `keep` (the yes). `check` and `save` use the shared
  sign-in rule. All need the paired browser and an unlocked eusafe. A
  suggestion is made by eusafe, never by the page or the browser's script;
  while it is only a suggestion it protects nothing and is shown as it is;
  once held it travels only on the person's click, for its site. The
  look-alike warning is as it was. Settings › Filling in eubrowser › "Suggest
  a password in new-password boxes" (on). With it off, or eubrowser's own
  switch, nothing new is made; what is already held is still shown at its
  site.
- **eubrowser** (`layer/eulock/`): behind "Fill logins from eusafe"; on with
  it (`eubrowser.eulock.suggest`), off with the switch "No password
  suggestions from eusafe". What a page says of its box only shapes a
  suggestion; where anything goes is still the browser's own address.
- Decided differently from the first sketch, for safety: reopening the list
  shows the held password as dots with "Show", not in the clear. A list that
  opens by itself under a box would otherwise send a password in use with no
  click, which the filling's first rule forbids.

Tested: `MadeTest` (rules, memory, the held entry's life, the sign-in rule);
`BridgeTest` over the real socket; `eulock_fill_test.py` in a real headless
eubrowser against a stand-in eusafe (suggestion under the box, maxlength,
hold at each fill, the bar right then, the held one shown again, adjust,
the "again" box, the switch off) and, with `EULOCK_E2E=1`,
`EubrowserEndToEndTest` against the real bridge and vault; the home fold,
the held entry's page and the controls drawn in `PhoneFlowTest`. The phone's
sheet and service are compiled and their rules unit-tested
(`ClassifierTest`); **not run on a phone**. Not yet seen in eubrowser on a
real screen.

The page in eusafe listing the sites whose settings are remembered was built
2026-12-14 (§14.4). Not built: suggestions in eubrowser for Android beyond
Android's autofill; passphrases as suggestions.

**Added 2026-12-14 — eubrowser's own password manager stands down** (Jim:
"when eusafe is being used, we dont need eubrowsers own password manager …
they conflict, ofc not all users will be eusafe users"). While eusafe's
filling is truly in use in eubrowser (its "Fill logins from eusafe" switch on
AND eusafe last said this browser is paired and may fill), Firefox's own
login features are off by themselves: the offer to save
(`signon.rememberSignons`, which also stops its list of saved logins under a
box), filling forms (`signon.autofillForms`), its own password suggestion
(`signon.generation.enabled`) and the Relay offer in a login box
(`signon.firefoxRelay.feature`). What each was is written down first (in
eubrowser's own `eubrowser.eulock.stoodDown`) and exactly that is put back
when the filling is switched off, eusafe no longer knows the browser, eusafe's
own "Let eubrowser fill" is off, or the person chooses the option "Keep
eubrowser's own password saving too" (which replaces the opt-in "Let eusafe
keep the passwords"). A setting the person changes themselves meanwhile is
theirs and is not set again. An eusafe that is not running changes nothing
either way; a browser never paired is never touched. Passwords Firefox
already saved stay where they are, in its own Passwords page; nothing links
that page to eusafe's "Bring in passwords" (which reads a Firefox CSV
export). Addresses and cards are not eusafe's: Firefox's filling of those,
and eubrowser's wrap of it, are as they were. `EulockFill.sys.mjs`
(`standDown`); proven headless in `eulock_fill_test.py`.


## 14. The password manager, built out (plan 2026-12-14)

Jim, 2026-12-14: "you need to build out the password manager more … not only
sites we want here also wifi passwords logins etc. we basically want to match
paid things like 1password and nordpass, but making it available to the people
transparently with top of the line security … eusafe still never been hard
tested by users we nervous to ship, we want it to be incredibly rock solid
before we put anyones stuff on the line with it."

Two halves: what it holds and does (§14.1–14.2), and what must be true before
anyone else's secrets go in (§14.3). Status is kept in each line.

### 14.1 Against the paid managers

| What they have | eusafe on 2026-12-14 | Plan |
|---|---|---|
| Logins, one-time codes, secure notes | Built | |
| Password made at the box, adjusted there, never lost | Built 2026-12-14 (§13) | |
| Other kinds: Wi-Fi, payment card, identity (name, address, phone), bank account, passport / licence / ID, server or SSH login, software licence, membership, a plain password | Built 2026-12-14 (§14.4) | Each kind is a named set of fields over the SAME entry line (`kind` + `fields`), so nothing about the sealed format changes and an older eusafe keeps every field. Wi-Fi shows a QR to join. |
| One list of everything, by kind, favourites, tags, archive | Built 2026-12-14 (§14.4) | Favourites, tags, a fold per kind, most recently used first (never alphabetical as the way in). |
| A page for what is remembered per site | Built 2026-12-14 (§14.4) | |
| Password health: reused, weak, old | Built 2026-12-14 (§14.4) | On the device, no network. |
| Known-breach check | Built 2026-12-15 (§14.9), off until switched on; eusafe still has no internet. Desktop: carried by eubrowser, run headless against a stand-in. Phone: carried by eusync, compiled only. The real service was never contacted | The k-anonymity range query: 5 characters of a hash per password leave the device, through a family app that has internet. As it stood: **Jim's call.** It needs a network. Possible only through an app that has internet, asked each time or never. |
| Files attached to an entry, documents | Built 2026-12-15 (§14.8): add, open, save a copy, replace, remove (kept) and erase for good; desktop run, phone compiled only | Each file sealed in pieces beside the lines, under a key of its own that its entry's line holds. |
| Bringing passwords in | Built 2026-12-15 (§14.6): 1Password .1pux and CSV, Bitwarden JSON and CSV, Proton Pass ZIP/JSON/CSV, KeePass XML, KeePassXC CSV, Dashlane ZIP, the browsers', LastPass's and NordPass's CSV; a look before the yes; undo as a whole | KeePass .kdbx itself and Bitwarden's encrypted exports are refused in words (§14.6 says why). |
| Filling logins in the browser and in phone apps | Built (eubrowser; Android autofill) | |
| Filling cards and identities | Built 2026-12-15 (§14.7): eubrowser on the desktop (run headless), Android autofill on the phone (compiled only) | Jim, 2026-12-14: eusafe takes it over, as with passwords. eubrowser's own address and card filling stands down while eusafe's is in use. |
| Passkeys | Built 2026-12-15 (§14.10): made, kept and used; eubrowser on the desktop, Android's credential provider (14+) on the phone, the phone compiled only. | Autofill-style (conditional) requests, RS256/EdDSA, the PRF and large-blob extensions, passkeys in another site's frame. |
| Sharing an entry or a vault with someone | Built 2026-12-15 (§14.11): people by code, checked by scan or ten words; shared collections and single shared entries; a hand-over file; a sealed page for someone without eusafe; the vault kept with eusync. Screens drawn off screen in tests and seen by nobody; the phone compiled only. | Second round the same day: a shared entry stays one entry where it was (no row under Deleted, comes back as itself); between two PEOPLE through an eusync room both carry, nothing handed over after the room is chosen once. Not built: files and passkeys inside shared entries; a member other than the owner adding people (designed and found not sound enough, §14.11 second round); emergency access. |
| Emergency access, a printed recovery sheet | Built 2026-12-15 (§14.6): one page to print, offered wherever the words are shown | Emergency access for another person (ask, wait, refuse): designed 2026-12-21 and found not sound without a server (§14.22); not built. The sound relative is built 2026-12-21 (§14.28): the 24 words in pieces for trusted people, any k of n. Never seen on a screen. |
| One-time codes brought from another authenticator | Built 2026-12-21 (§14.18): Aegis and 2FAS backups (plain or with their password), andOTP, Proton Authenticator, lists of otpauth links, Google's migration link; no camera | Authy, Microsoft Authenticator and Duo write no file: said on the page. Files made here from the formats' descriptions; none written by the real apps was tried. |
| Travel mode | Built 2026-12-21 (§14.19): chosen entries stay, the rest leaves this device and comes back by choosing the backup folder. Where eusync carries the vault (Jim's own devices) eusync lets go of it for the trip and takes it again after (§14.25). What is shared through a room leaves the device too and is offered back on return (§14.30, 2026-12-22) | Never tried on a real phone or with the real eusync running. Refused with an eusync from before the switch. |
| Quick find from any program | Built 2026-12-21 (§14.20), the computer: one key, a small window, copy with the timed clear | Typing into other programs' windows: not built (Wayland), said on the page. |
| SSH keys and an agent | Built 2026-12-21 (§14.21): keys kept, public half shown (phone too), the computer's agent asks per program and key, two commands; there from the login on (§14.26); a command that prints one secret, asked about in the window on every call (§14.27) | Never tried against a real server, at a real login, or with the question seen on a screen. |
| Other browsers | None | Not planned: other programs copy from eusafe (clipboard cleared). |
| Slow hashing of the typed passphrase | Argon2id, 64 MiB and 3 passes, since 2026-12-15 (§14.5); PBKDF2-HMAC-SHA256, 600 000 rounds, before | Done. As it stood: **Jim's call:** Argon2id is what the paid ones use and is stronger against a stolen device record; it needs a library (none on the JVM or Android by default). |

### 14.2 Order of work

1. **Kinds, organising, the per-site page, health.** Built 2026-12-14 (§14.4).
2. **The hardening suite** (§14.3), before any further feature.
3. Imports from the managers' own files; the recovery sheet. Built 2026-12-15 (§14.6).
4. Attachments. Built 2026-12-15 (§14.8).
5. What waits on Jim: Argon2id (built 2026-12-15, §14.5), passkeys
   (built 2026-12-15, §14.10), sharing (built 2026-12-15, §14.11), the breach check (built 2026-12-15, §14.9), cards and identities
   filled by eusafe (built 2026-12-15, §14.7).
6. The 2026-12-21 round, in this order: codes from other authenticators' files (§14.18), Travel (§14.19), quick
   find on the computer (§14.20), SSH keys and an agent (§14.21); emergency access designed and not built (§14.22). Then, on Jim's yes the
   same day: the way in handed from a device that has it (§14.24), Travel with eusync (§14.25), the agent from
   the login on (§14.26), a secret for a command (§14.27), trusted people (§14.28).

**Answered by Jim, 2026-12-14: "yes to all, correct. identities also can be in
eusafe, keep your identity safe you know. keep in mind no real users yet so all
good to change relatively heavily."** So: Argon2id for the typed passphrase,
the known-breach check, passkeys, sharing (with the public-key library it
needs), and eusafe filling cards and identities are all to be built, after
stages 1 and 2. The formats may change where that makes them better: there is
no vault of anyone's to carry yet (his own test vault aside, which gets a
migration or a re-import, never a silent loss). Each still gets its design
written here first, since each is a security design.

### 14.3 Before anyone's secrets go in

Tests cannot prove a vault safe; they can prove it does not lose or corrupt
what it holds, and that it fails closed. The honest bar has parts we can
build and parts we cannot.

**Built and run (stage 2, 2026-12-14), each a test that fails if the rule
breaks.** The tests are in `eusafe-core/src/test` unless said; the format and
its limits are in `docs/EUSAFE_FORMAT.md`. `EUSAFE_SOAK=<seconds>` runs the
seeded ones for longer; a failure prints its seed (`EUSAFE_SEED`).

- **Never lost: holds.** `CrashSafetyTest`: the process ended before every
  step and after every byte of every write (new entry, edit, delete, put
  back, restore, mark, an import of several, holding a made password and a
  site's settings, the first save, no folder, taking in another device's
  file, a new folder), 6 886 kills in the ordinary run. After each: the vault
  opens with nothing reported, holds the old or the new, the folder alone
  gives the same on a new device, and Recover.java reads the folder as the
  crash left it (a sample: 33 in the ordinary run). `DoorTest` (eusafe-desktop):
  this computer's record at every step and byte of a save is the old one or
  the new one; a passphrase change killed at every step leaves a passphrase
  that opens; the record cut at any length falls back to its copy; both
  unreadable is said as damage, never shown as a first run. What is flushed:
  every file before its rename, and the folder after it (eu-common SafeFile).
  **Not covered:** a disk that loses what it said was flushed; the phone's
  own writes (the record through Android's AtomicFile, the synced folder
  through the storage framework, which has no rename: it is written whole and
  read back). Those are read from the code, never run.
- **Never read as empty: holds.** `DamagedInputTest`: a file cut at every
  byte (1 435 points), every bit of a line flipped (2 376, none unnoticed),
  empty files, files that are no text, lines of megabytes, duplicates,
  conflict copies, a byte-order mark, another vault's lines and folder, a
  newer format with and without its header, a folder that cannot be written.
  What is readable is kept and the rest is said; a folder that is another
  vault's or a later eusafe's is never written.
  **Not covered:** a device whose private copy is wiped while it has no
  folder opens an empty vault and says nothing (the lines exist nowhere; the
  record could remember how many there were: EUSAFE_FORMAT §14.11).
- **Two and three devices: holds.** `ConvergenceTest`: seeded runs of
  create, edit, delete, put back, restore, marks, hold, make another, save as
  a login, an import, restarts, with clocks hours apart or equal, files
  delivered in any order, twice, late, cut, and as conflict copies. At rest
  every device shows the same entries with the same versions in the same
  order, nothing written is missing, and a new device with only the folder
  reads the same. At least 100 runs each of two and of three devices in the
  ordinary run, and a separate test of the order alone over shuffled files.
- **Hostile input: holds.** `FuzzTest`: the line reader, entries of any
  shape (read, shown, edited, exported, judged by Password health), the CSV
  and 1Password importers, a sealed export, one-time code and Wi-Fi codes,
  password rules, the words as typed: never an error that is not a refusal
  in words, never over a time bound, and what is taken can be saved.
  `BridgeHostileTest` (eusafe-desktop), over the real socket: no token, a
  wrong one, noise, megabytes, half requests, hundreds of silent connections,
  ten asking to be allowed at once. `MatchingHardTest`: addresses made to
  look like another site's, and the rule against a second statement of it on
  hundreds of thousands of generated pairs.
  **Not covered:** the phone's autofill service (FillService) against a
  hostile app's view tree; the camera's QR decoding (the system's or the
  scanner app's, not ours).
- **Old meets new: holds, with one honest gap.** `FixturesTest`: three vault
  folders kept as files. Two were written from the written format by another
  implementation (Python), one of them as a later eusafe might write format
  1 (a kind and keys this one does not know, an entry numbered 2); the third
  by this code on 2026-12-14 with every kind and mark. Each opens as written,
  in the app's reader and in Recover.java, with no byte of it changed; what
  is not known survives every change. **The gap:** there is one format so
  far, so "every earlier format" is one. No vault was written by checking
  out an earlier commit and running it; the first build's entry shape is in
  the Python fixture instead.
- **Recovery, for real: holds.** `RecoveryRealTest`, `RecoverToolTest`:
  Recover.java compiled with nothing on its class path and run with an empty
  environment and an empty home folder, against a vault of every kind with
  marks, a deleted and an archived entry, a held password and a site's
  settings from two devices; one word wrong, missing, left as "?" or two
  swapped is put right, two slips are not guessed; a folder with rubbish, an
  empty file, another vault's file, a cut conflict copy and no header is read
  alike by it and by the app. It needs a JDK and nothing else.
  **Not covered:** a JDK other than the one the build uses; Windows or macOS.
- **The door: holds on the desktop.** `DoorTest`: the wait after wrong tries
  outlasts a restart and any change of the clock; the vault locks by time and
  by absence, by a clock settings do not move; a lock zeroes the vault key.
  `BridgeHostileTest`: an unallowed caller gets nothing of the vault, an
  allowed one a secret only for the entry's own site.
  **Not covered:** everything on the phone (the keystore, the fingerprint,
  the PIN's second seal, FLAG_SECURE, the clipboard): compiled, read, never
  run on a device. The desktop's clipboard clearing (it clears only if the
  clipboard still holds what eusafe put there) is read, not tested: a test
  needs a display.
- **The format written down: done.** `docs/EUSAFE_FORMAT.md`, with test
  vectors, the limits in plain words and the weaknesses ranked.

**The soak of 2026-12-14** (`EUSAFE_SOAK=75`, 14 min 54 s, then 120 s each
for the three tests it stopped): 1 901 runs of two devices (70 340 versions
written) and 786 of three (38 777); the order alone 65 627 times; 20.8
million address pairs; 33.2 million Wi-Fi codes, 14.9 million password
rules, 12.0 million one-time code links, 3.2 million sealed exports, 256 359
entry shapes, 220 328 line-reader files, 155 488 import files, 9 144 typed
phrases; Recover.java on the folder as 275 crashes left it. It stopped three
tests. One was a fault: a sealed export may name its own rounds, up to 20
million, and one that did kept a core busy for over five seconds before it
was refused; the most is now 5 million. Two were the tests asking too much
(an empty conflict copy is rightly said; a line that is only a byte-order
mark is a blank line). All three ran clean from their failing seeds and in
the second soak.

**What the suite found and what was put right** is in the three commits of
2026-12-14 ("the vault tried hard…", "the door, the locks and the browser's
bridge…", and the one with this text). In short: two devices could show
different passwords for good; damage could pass unsaid; an address could be
read as another site's; Recover.java stopped at a bad file and printed "?"
for letters outside ASCII on a plainly set computer; the lock timer's race;
the settable clock on the desktop; the bridge's unbounded connections.

**We cannot do ourselves:**
- A review by someone who breaks these for a living. Until one has happened,
  eusafe should say so where it is offered.
- Weeks of real use by people. Proposed: Jim first, with his existing
  manager kept beside it and eusafe's export checked against it; then a few
  people who are told plainly what has and has not been checked.

### 14.4 Added 2026-12-14 — kinds, organising, the per-site page, health (stage 1)

Nothing about the sealed format, the keys, the file names or the way a line
is written changed. Everything below is new values and new optional keys
inside the entry line that was already there.

**Kinds.** One table, `Kinds` in eusafe-core, says what each kind is: its
fields in order, which are hidden, how each is typed and shown, which one
names the entry. The editor, the entry's page, the row on home, search,
export and import all read that table; no kind has a screen of its own.
The kinds, in the order home shows them: login, Wi-Fi network, payment card,
bank account, identity, document or ID, server, software licence, membership,
password, other secret (the old note). A field lives either in one of the
line's own slots (username, password, addresses, notes) or in the `fields`
array under its name, so an eusafe from before today reads every one of them
as an entry with extra fields and writes them all back after an edit
(`KindsTest.anOlderEusafeKeepsEveryFieldKindAndMarkThroughItsEdits`). Hidden fields show as
dots with Show and Copy, through the clipboard path that clears itself. A card
number is shown in groups and copied without the spaces; an expiry within 60
days or already past is said on the row and on the page. A Wi-Fi entry has
"Show the code to join", a deliberate tap, which draws the standard join code
(`WIFI:T:…;S:…;P:…;H:…;;`, the five special characters escaped; `WifiQr`).
eusafe does not read the networks a device has saved and asks for no
permission. The scanner that took one-time-code keys also takes a Wi-Fi join
code and opens a new Wi-Fi entry with it, saved only when Save is pressed.
The desktop gained the ZXing core library to draw the code (the phone had it;
its `QrPicture` only reads).

**Organising.** Three optional keys in the entry line: `fav`, `tags`,
`archived`. They ride the whole-entry rule already there: the newest version
of an entry wins on every device, so a star set on one device and a tag set
on another at the same moment end as whichever was later, not as both. Home
lists by kind in folds, in the fixed order above, most recently used first
inside each; a Favourites fold on top when there are any; tag chips to
filter when any tag exists. Which folds are closed is kept while eusafe is
open and not stored. Search reads names, usernames, addresses, tags, the
kind's and the fields' names and the values of fields that are not hidden;
it never reads a hidden value. Archive asks first, takes the entry out of
home, search and filling, and keeps it under Archived at the foot of home,
where "Put back" restores it. Deleted is separate and unchanged.

**Remembered per site.** Settings → This vault → Remembered per site: each
site with the length and character sets kept for it, and Forget. Forgotten
ones stay in a fold with "Remember again", as deleted entries stay in the bin. `site`
and `made` entries appear in no list of logins anywhere (`VaultState.logins`
is the one list filling reads).

**Password health.** One page (home shows a plain line for it only when there
is something to say; Settings → This vault always has it), behind the same
re-check as showing a secret. All of it is worked out in memory when the page
opens; no password and no hash of one is written anywhere.
- Reused: the same password on two or more entries, listed together.
- Weak: under 60 bits by a rule that can be said in a sentence, or one of a
  short list of the commonest passwords (with up to four digits or signs
  after it). The bits are the characters counted times log2 of the sets used
  (26 small letters, 26 capitals, 10 digits, 33 signs); a run of three or
  more (the same character, the alphabet, digits in order, a keyboard row)
  counts once. The page says the figures for each, in the form "8 characters,
  counted as 5 (runs like aaaa, 1234 or qwerty count once) from lowercase +
  digits (a set of 36): at most 25 bits, under the 60 eusafe asks for."
- Old: **off by default.** Age alone is not a fault in a long random
  password, and a page that names every login on its first day is one nobody
  reads. The page has the choice (1, 2, 3, 5 years), kept in the device
  record.
- Made and not saved: how many held passwords are waiting.
No breach check: that needs a network and is a later stage.

**Filling.** Unchanged for logins. Only logins, and held made passwords as
before, are offered in eubrowser and by Android autofill; the new kinds are
never offered and an archived login is neither listed nor handed over
(`BridgeTest.otherKindsAndArchivedLoginsAreNeverOffered`).

**Export and import.** The encrypted export carries every kind, field, star,
tag and archive mark without loss. The CSV writes the kind in its `type`
column and, only when used, `eusafe favourite`, `eusafe tags` and `eusafe
archived`; eusafe reads those back. A CSV still cannot carry which fields
were hidden, older passwords, deleted entries or what is remembered per
site, and the export page says so. Left as it was, on purpose, for stage 3:
another manager's CSV that marks an entry archived still arrives in Deleted,
and its Favorite and Tags columns still arrive as fields. `Recover.java`
prints every kind with every field, and `favourite`, `tags`, `archived`.

**Run.** `:eusafe-core:test` 133 tests (kinds through a sealed vault, the
older reader, the Wi-Fi code, the health rules, two devices, export and
import of each kind, Recover.java on a vault of every kind).
`:eusafe-desktop:test` 58 tests, one skipped (the eubrowser end-to-end one,
which needs a real eubrowser): `KindsFlowTest` draws the shared screens off
screen and makes, edits, finds, stars, tags, archives and restores one entry
of every kind, opens health on seeded reused and weak passwords, the
per-site page, and takes a scanned Wi-Fi code through the editor to a join
code that is read back. The pictures were looked at. Twice in the day's runs a
`ModelFlowTest` case about the lock grace
(`leavingKeepsTheVaultOpenForTheGraceAndNoLonger`, once also
`whatDidNotHappenStaysSaid`) failed and passed on the next run: a timing race in the lock grace, older than this work.

**Compiled only.** The phone app builds (`:eusafe:assembleDebug`) and its 10
unit tests pass; it draws the same shared screens, but **nothing here was run
on a phone**: not the Wi-Fi code on a real screen, not a real camera reading
a Wi-Fi code, not autofill with archived or new-kind entries present. The
desktop app itself was not started either; what was seen is the test's
off-screen pictures.

### 14.5 Added 2026-12-15 — Argon2id for what is typed

Weakness no. 1 of the hardening pass (`docs/EUSAFE_FORMAT.md` §14): a typed
passphrase or PIN was stretched with PBKDF2, which a graphics card runs by
the thousand. Jim said yes on 2026-12-14. The bytes are in
`docs/EUSAFE_FORMAT.md` §8 and §9; this is the design and what was found.

**Every place a typed secret is stretched.** There is one function,
`PassphraseWrap.seal` / `open` (`eusafe-core`, `Device.kt`), and three things
go through it:

1. this computer's passphrase (`quick` in the desktop's record);
2. the phone's PIN or passphrase (`pin` in the phone's record: the same wrap,
   sealed once more by a keystore key);
3. a sealed export's passphrase.

Nothing else stretches anything. The vault's own keys come from the 24 words
by HKDF (256 bits of randomness need no stretching); the fingerprint's wrap
is a keystore key; the backup keys of Protect come from the words; the
browser's token is 32 random bytes; `Recover.java` works from the words and
reads neither a record nor an export, so it is untouched and still compiles
with an empty class path.

**The parameters: 64 MiB, 3 passes, 1 lane, 16-byte salt, 32-byte key**
(Argon2id, RFC 9106, version 0x13).

- The reference points. RFC 9106's first recommendation is 2 GiB and 1 pass,
  which no phone app can hold; its second, for memory-constrained places, is
  64 MiB and 3 passes (with 4 lanes). OWASP's floor is 19 MiB and 2 passes,
  or 46 MiB and 1 pass, with 1 lane. What is written here is the RFC's second
  recommendation in memory and passes: 3.4 times OWASP's memory at more
  passes.
- One lane and not four, because the implementation runs lanes one after
  another: four lanes would cost us the same time and make each lane a
  quarter of the size. What an attacker pays is memory × passes either way.
- Measured on the laptop this was written on (11th-generation Core i7, 4
  cores, the JVM eusafe runs on, one thread): **0.18 s a try** (180 to 195
  ms over repeated runs), 64 MiB of heap for that long. OpenSSL's native
  Argon2id on the same machine: 0.16 to 0.18 s, so the JVM costs nothing to
  speak of. Other costs, same measure: 19 MiB × 2 = 0.035 s; 46 MiB × 1 =
  0.055 s; 64 MiB × 2 = 0.12 s; 128 MiB × 3 = 0.39 s. The desktop eusafe runs
  in a 384 MB heap, where 64 MiB (and the 128 MiB a reader may be asked for)
  fit; this was run with that heap.
- **A mid-range phone: an estimate, not measured.** A current mid-range
  phone's faster cores do this kind of work (64-bit adds and rotations over
  memory that does not fit a cache) at a third to a fifth of this laptop's
  single-core speed, and the Android runtime compiles the same Java code:
  **0.6 to 1 s a try, perhaps 2 s on an old or cheap phone.** That is once
  per PIN unlock (the fingerprint way in does none of it). The memory: 64 MiB
  of an app heap that is 256 MB on most phones of the last years (192 MB on
  some low ones); eusafe's own use is small, so it fits, but nobody has run
  it. A phone that cannot find the memory says so in words and does not count
  a wrong try.
- PBKDF2 at 600 000 rounds was 0.106 s a try here. So against a plain
  processor the gain is small (the whole laptop does about 20 tries a
  second: 19.9 with four at once, 21.4 with eight, because they share the
  memory's speed; under PBKDF2 it did 75); the gain is against graphics
  cards and purpose-built chips, which is where PBKDF2 was weak (`EUSAFE_FORMAT.md`
  §13 has the figures, and which of them are estimates).

**How the cost is recorded, so it can be raised.** Every seal names its own
stretching: `"kdf":"argon2id","m":65536,"t":3,"p":1`. To raise the cost
later, change `PassphraseWrap.Cost.WRITTEN` (and the bounds, if the new
figure is outside them): new seals are written at the new cost, every older
one still opens by the numbers it names, and a device's wrap below the new
cost is made again at the next right try (below). A different function
altogether would be a new `kdf` name, which today's readers refuse.

**The bounds a reader accepts** (a file names its own cost, so a file made
to waste a machine must be refused before any of it is spent; PBKDF2's
rounds were capped at 5 million for the same reason):

- memory at most 128 MiB (twice what is written; the desktop's heap is
  384 MB, a phone's less);
- memory × passes at most eight times what is written (1.5 s here; the same
  factor as PBKDF2's cap); passes at most 64, lanes at most 16;
- the lower bounds are Argon2's own (8 KiB a lane, 1 pass). A weak cost is
  read and not refused: a seal that opens was made by someone who had the
  secret, an export made lightly elsewhere should still come in, and a
  device's weak wrap is made again;
- the numbers must be JSON whole numbers; `kdf` must be exactly `argon2id`;
  a seal that names two stretchings (`kdf` and `rounds`) names none.

All of it is checked before the secret is touched. If the memory cannot be
had within the bounds, that is an error said in words
(`PassphraseWrap.NoMemory`), never "wrong passphrase", and no wrong try is
counted.

**The implementation: Bouncy Castle's** (`org.bouncycastle:bcprov-jdk18on`
1.79, `Argon2BytesGenerator`, called directly; no provider is registered
and nothing else of it is used). Until now eusafe-core used only the
platform's own crypto, on purpose; neither the JDK nor Android has Argon2,
so the choice was a library or our own, and our own is the worse risk. Bouncy
Castle's is pure Java (one artifact for phone and desktop, no native code to
build per platform), long in use, and was already in the build's cache as a
dependency of the Android tools; it had to be fetched once from Maven Central
for this module. It is held to the RFC's own test vector and, as eusafe
calls it, to OpenSSL's answers (`Argon2Test`). Cost: the jar is 8.6 MB;
the phone app does not shrink its code, so all of it goes in: the debug APK
grew from 61.2 MB to 65.5 MB (built, not installed). Shrinking the release
build would leave only the few classes Argon2id uses.

**Old files still open.** A PBKDF2 wrap (`"type":"passphrase-pbkdf2"`) and a
`"v":1` export are read exactly as before, for ever; nothing writes them any
more. **A PBKDF2 wrap is made again with Argon2id at the next successful
unlock with the passphrase or PIN** (`LockModel.restretch`): with the secret
in hand, a new wrap is made, opened once with that secret to see that it
gives the same 32 bytes, and only then put in the record, which is saved by
the record's own safe write (temp file, flush, rename; then the copy). Killed
at any step, the record holds the old wrap or the new one and the same
secret opens either (`DoorTest`). If anything fails (no memory, disk full)
the old wrap stays and the unlock goes on. A vault opened only by the 24
words or the fingerprint keeps its old wrap until the passphrase or PIN is
next typed. Jim's own test vault needs nothing done: it opens with its
passphrase as before and is re-wrapped then. It was not read or touched in
this work.

**The PIN, plainly.** Argon2id cannot make a 6-digit PIN strong against
someone who can run the guesses themselves: a million guesses at 0.18 s are
50 hours of one laptop core. What it changes is that those guesses cost
hours of ordinary processors where PBKDF2 let a graphics card do them in
minutes. What protects the PIN path is:

- the keystore key that seals the PIN's wrap a second time, so that the
  record alone (a backup, a copied file) gives nothing to guess against;
- against someone at eusafe's own screen, the wait after wrong tries.

And what does not: the keystore key is not tied to the screen lock or to a
fingerprint, so whoever can run code as eusafe on that phone (a rooted
phone) can have the keystore open the outer seal once and then guess
elsewhere. The format page said until today that "the guesses must be made
on that phone"; that was wrong and is corrected there (§13), and in the
comment in `AndroidPlatform.kt`. The words shown to the person at set-up
never claimed it. Nothing on the PIN path was changed beyond the stretching:
tying that key to an unlocked phone is a choice with a cost (it would be lost
when the screen lock is removed, as the fingerprint's key is) and is left as
a question.

**Found on the way.**

- The wrong claim about the phone's PIN, above (corrected in the docs; the
  code is as it was).
- The phone's `unwrapPin` caught everything inside one `runCatching`, so a
  stretching that failed for want of memory would have been told, and
  counted, as a wrong PIN. The stretching is now outside it. Compiled only.
- A kill between the record's two writes leaves the copy
  (`device.json.bak`) with the old wrap beside a new record until the record
  is next saved (opening an entry, a wrong try, any setting: each saves it).
  The same holds, and held before, for a passphrase change. The copy still
  opens with the same passphrase. Not changed then; mended 2026-12-15
  (§14.6): the copy is brought up to the record whenever the record is read.
- A sealed export of before said its version as `"v":1` and nothing of its
  stretching; an older eusafe given a new export would have answered "wrong
  passphrase". New exports are `"v":2`, which an older eusafe refuses as
  "made by a newer eusafe".

**Run (2026-12-15).** `:eusafe-core:test`: 197 tests, none failed (11 of
them new). `Argon2Test` (8): RFC 9106's test vector; eusafe's own call
against five answers of OpenSSL's Argon2id, one at the written cost and one
with a secret that is not ASCII (`fixtures/typed/typed.json`, written by
`make_typed_fixtures.py` with the Python `cryptography` package that was
already on this machine; nothing was installed); four device wraps and two
exports made by that other implementation, of before and since, open; a
wrap's type and an export's version must agree with their stretching; one
try at the written cost took 193 to 254 ms in the test's JVM.
`DamagedInputTest` (2 new): 118 seals that say their stretching badly (21
names, costs outside every bound, numbers as text or with fractions, fields
missing, both stretchings at once, salts and nonces cut short), each refused
with the right secret in hand, all 118 in under a millisecond; the bounds'
edges read and one past each refused, and the edges really worked at (128
MiB once: 0.18 s a try; the most work allowed: 1.5 s a try). `FuzzTest` (the
sealed export's, widened to both versions and the new fields, and one new
for a device's wrap and record): 50 185 and 53 531 cases in the ordinary
run; nothing opened as anything but what was sealed, nothing threw from a
wrap, nothing took long. `:eusafe-desktop:test`: 75 tests, one skipped (the
eubrowser end-to-end one), none failed on the last run. `DoorTest` (3 new):
a record of before, made here with the JDK's PBKDF2 from the format page,
opens and is made again in the record and its copy, with nothing else of
the record changed, and is not made again twice; an Argon2id wrap at a
lower cost is raised; a record that cannot be written leaves the old wrap
and the unlock goes on; the making-again killed before each of its 10 steps
and at bytes of each write (20 kills): the record is always readable, the
same passphrase and no other opens it, with what was in it. On the first
whole run one older test failed (`ModelFlowTest.aFirstRunIsOneStepAndTheWordsWait`):
`LockModel.fail` set a notice's words before its "stays" mark, and a test
reading between the two saw a notice that did not stay (probably what
§14.4 saw fail once in `whatDidNotHappenStaysSaid`; the lock-grace failure
reported there is another matter and was not seen). The mark is now set first. The phone:
`:eusafe:compileDebugKotlin`, its 10 unit tests, `:eusafe:assembleDebug`.
The soak (`EUSAFE_SOAK`) was not run again.

**Not run.** Nothing on a phone: `:eusafe` was compiled
(`:eusafe:compileDebugKotlin`) and no more; Argon2id's time and memory on a
phone are an estimate; the PIN wrap being made again on a phone (its
keystore seal, the `inner` mark) is read from the code. The desktop app
itself was not started. No graphics card was used: the attacker's figures
for Argon2id are estimates from published ones.

### 14.6 Added 2026-12-15 — other managers' files, the look before the yes, the recovery sheet (stage 3)

**What a file is, is told from the file.** Nobody is asked what they chose
and the name is not believed (`Import.readAny`): a ZIP by its first bytes,
then by what is inside (`export.data`: 1Password; `…/data.json`: Proton
Pass; CSV files: Dashlane); a KeePass database and a PGP message by theirs
(refused, with the way round); JSON by its keys; XML by its root; anything
else as CSV, whose header row says whose it is (`Import.Csv`). UTF-8 with or
without a mark, UTF-16 with one, LF or CRLF. A CSV nobody recognises is read
by its column names, every unknown column kept as a field.

**What is read, and what each brings.**

| File | Kinds | Also brought | Not brought, and how it is said |
|---|---|---|---|
| 1Password `.1pux` | login, card, identity, bank, document, licence, membership, Wi-Fi, server, password, note (by 1Password's category) | sections and their fields (hidden stays hidden), one-time codes, every web address, tags, favourite, archived, the bin (→ Deleted), older passwords with their times (→ versions), created and changed times, each vault's name as a tag when there are several; attached files (since §14.8) | an attached file the archive names but does not hold, or one over a limit: named |
| 1Password CSV | login | code, tags, favourite, archived, notes | everything else never was in that file (the page's help says the .1pux keeps more) |
| Bitwarden `.json` | login, note, card, identity, SSH key (→ server) | custom fields (hidden stays hidden), every address, code, folders and collections (→ tags), favourite, archived, bin, password history with times, created and changed times | a passkey that is not a P-256 key written as Bitwarden's export writes it (warning, by name; the others come over, §14.10); attachments (never in the export: said); "ask master password again", per-address match rules, linked fields (each counted and said) |
| Bitwarden CSV | login, note | fields, code, folder (→ tag), favourite | the rest never was in that file |
| Proton Pass ZIP / JSON | login, note, card, identity, alias (a login with a field saying so) | extra fields, codes, every address, vault names (→ tags), pinned (→ favourite), the bin, created and changed times | passkeys and attached files (warnings); what an unknown item type holds arrives as fields of a note |
| Proton Pass CSV | login, note | code, vault (→ tag), times | |
| KeePass XML (2.x) | login (note when it has neither user nor password) | every string field (protected stays hidden), TOTP from the usual fields, groups (→ tags, nested as `outer/inner`), the recycle bin (→ Deleted), older passwords from History with their times, created and changed times, tags; attachments (since §14.8) | auto-type; icons, colours, database settings; of older versions only the passwords |
| KeePassXC CSV, KeePass 1.x CSV | login | group (→ tag), code, times where the columns are there | icon numbers |
| Chrome, Edge, Brave and the other Chromium browsers' CSV; Safari's; Firefox's | login | Safari: code; Firefox: created and changed times, the realm as a field | Firefox's last-used time (said) |
| LastPass CSV | login, note; its typed secure notes (card, bank, Wi-Fi, server, licence, membership, identity, document) by their `NoteType` | grouping (→ tag), favourite, code | the notes' "Language" line |
| NordPass CSV | login, note, card, identity | folder (→ tag), more addresses, its custom_fields column as one field | its folder-only rows |
| Dashlane ZIP of CSVs, or its credentials CSV alone | logins and notes as such | the other CSVs (payments, ids, personal info) arrive with every column as a field under its own name, not as cards or identities, and that is said | |
| eusafe's own CSV and encrypted export | every kind | marks; the encrypted export also history and Deleted | |

Every mapping goes through one rule (`Import.shaped`): a value the source
marked secret is never put into a field the kind's table shows openly. What
has no place in the kind's table is kept as an extra field under the
source's own name, so nothing readable is dropped silently; what cannot come
at all is in the batch's `warnings` (things the person must fetch before
leaving the other manager) or `left` (differences in shape), and both are
shown before the yes.

**Not built, and why.**

- *KeePass `.kdbx`.* The rule was: only if it can be checked, offline, on
  this machine, against a file an independent program wrote. There is no
  keepassxc-cli, no pykeepass and no other KDBX writer here, so nothing
  could be checked, and an unchecked reader of an encrypted database is a
  guess. A `.kdbx` is recognised by its first bytes and refused with the way
  round (KeePass XML, KeePassXC CSV). It waits for a machine with KeePassXC.
- *Bitwarden's encrypted exports.* The account-encrypted one opens only with
  the Bitwarden account's own key: no other program can. The
  password-protected one could be read, but again there is no Bitwarden tool
  here to write a fixture, so it is refused, saying which of the two it is
  and to export as `.json`. Encrypted Proton Pass exports (PGP): the same.
- *Enpass, RoboForm, Keeper, Apple's Passwords app beyond Safari's CSV,
  Dashlane's `.dash`, 1Password's `.1pif` and `.agilekeychain`.* Their
  columns or formats could not be stated with confidence from here. A CSV
  of theirs is still read by its column names (title/name, url, username,
  password, notes, otp are found under their common spellings); nothing
  claims to know them.
- *Passkeys.* Bitwarden's come over since §14.10; 1Password's and Proton
  Pass's still do not (§14.10 says why). *Attached files* come from 1Password's
  and KeePass's files since §14.8; Proton Pass's still do not (§14.8 says why).
- *A QR code on the sheet.* Below.

**All fixtures are made up and hand-shaped**: each is the shape its maker
documents, written by Python's own `csv`, `json`, `zipfile` and `xml`
modules (`fixtures/make_import_fixtures.py`), so the bytes come from a
writer that shares no code with the reader. None was written by the manager
itself; none of those programs is on this machine. That is the limit of the
evidence: a column a real export spells differently would be read as an
extra field, not lost, but the kind could be less exact than the fixture
shows. No real export of anyone's was used.

**The look before the yes** (`VaultSession.planImport`, nothing written).
For every item, one of:

1. *The same source item was brought in before* (the entry's id is made from
   the source's own id, or from name + site + user where it has none). It is
   compared with **what that file last said**, not with what the entry says
   now: the same → skipped, so a file brought in twice never undoes what the
   person changed here since; different → a newer version, the old one kept
   in the entry's history, and the look says how many of those the person
   had changed here in between.
2. *A stranger.* Identical in every value to an entry already here →
   skipped. Same kind, name, user name and site but otherwise different →
   **both are kept**, and that is said (eusafe does not guess which is
   right, and merges nothing).
3. Otherwise new.

Counts by kind in home's order, how many of each outcome, how many arrive
archived and how many in Deleted, the warnings, what is not carried, and a
folded list of every item by name with its outcome (it scrolls; all of it
can be copied).

**The yes is one write** (`appendVaultLines`, the path CrashSafetyTest
covers): every version of the batch or none of it survives a kill. Times are
the file's, never later than now; the first version carries `created`.
Every version an import writes carries `imp` = `{id, from, at, dev, seq}`.
The mark counts only on the version whose writer and number it names: an
eusafe from before today, which carries every key it does not know into its
own next version, therefore marks nothing by carrying it.

**Undo, as a whole** (`VaultSession.undoImport`), with what was already
there for taking things back and no second mechanism: an entry the import
added goes to Deleted; an entry it changed gets a new version saying what it
said before (the import's stays in the history); an entry changed since is
left as it is and named. One write. Nothing is erased, so an undo is itself
undone entry by entry (Restore), and bringing the file in again brings it
all back. The imports are read out of the entries (`Imports.of`), so every
device with the folder lists them and can undo one; the page lists earlier
imports with how many of their entries still stand.

**The file afterwards.** The page says the export still lies there
unencrypted, with its path (desktop: the absolute path; phone: the name and
the system's document id), and offers to delete it. Deleting is asked
twice-over (a button, then "Delete the file" / "Not now") and never
happens otherwise; it deletes for good, since a bin would keep every
password readable, and says so. Where the phone's file provider refuses,
that is said and the person is told to delete it themselves.

**Limits, plainly.**

- A CSV cut short between two rows is a shorter list and nothing in it says
  so: it cannot be detected. The look shows the count. A ZIP, JSON or XML
  file cut anywhere is refused (a ZIP must end with its own end record).
- At most 64 MB of export is read, 100 000 files in a ZIP, 2 GB of attached
  files read past; XML nests at most 256 deep and may declare no document
  type (so no entity is ever expanded or fetched).
- "Kept as both" means two entries. Nothing offers to merge them.
- A browser names a login by its host and a manager by a title, so the same
  login from both arrives as two new entries, not as a pair "beside".

**The recovery sheet** (`RecoverySheet` in the core; `SheetOffer` on the
screens). One A4 page: the 24 words numbered in a frame, the date, the
vault's key id (no secret), the backup folder as it was that day (or that
none was chosen; or a line to write it on when its letters are not in the
page's fonts), what the words open, what they do not, and the way back
without eusafe in three numbered lines (`java Recover.java /path/to/eulock`).
It is offered in the two places the words are on the screen: while they are
written down the first time, and in Settings › Recovery after the fresh
unlock that shows them. So it is behind exactly that unlock, and gone when
the words are hidden.

- Desktop: Java's print dialog, the page drawn straight to the printer
  (`SheetPrint`), black on white, scaled down rather than cut where a
  printer's margins are wider. eusafe writes no file.
- Phone: Android's print dialog, given the core's one-page PDF through the
  descriptor the print system hands over; no file of eusafe's, no
  permission.
- What eusafe cannot keep from: the print system (CUPS, Android's spooler)
  holds the job in its own queue until it is printed, and a network printer
  sees the page. The screen says so before Print.
- "Save as a PDF file" is under More, with the warning that it is the words
  in a file, unlocked. Nothing is written unless that is chosen, and then
  where the person says; no temporary file is used on either path.
- The PDF is written by hand (two base fonts, no compression, no date,
  program or author inside), about 4 KB, and is read back in the tests by
  poppler.
- **No QR code.** It would hold the phrase itself: one glance of any camera
  takes the vault, where 24 words take a deliberate photograph and a reader.
  Its only gain is not typing 24 words once, at recovery, and eusafe has no
  scanner on the desktop to read it back. Not offered at all rather than off
  by default; open for Jim.

**The device record's copy.** A kill between the record's two writes left
`device.json.bak` whole but older (after a passphrase change: the old
passphrase's wrap) until the next save. Now `loadDevice` brings the copy up
to the record whenever the record itself reads and the two differ; never
the other way (a record that does not read is never copied over a good
copy). Desktop: a safe write, tested killed at every step and cut. Phone:
the same lines over `AtomicFile`, compiled only.

**What ran** (this machine, 2026-12-15; figures from the run, in
`build/hardening-counts.txt` where they are counts):

- `:eusafe-core:test`: 228 tests, none failed, none skipped. New among
  them: ImportFormatsTest (every fixture, value by value; BOM, UTF-16, CRLF,
  doubled rows; each brought into a vault, brought in again, read on a
  second device), ImportPlanTest (the look, re-import, times, marks,
  history, undo, a mark carried by an older eusafe; the undo killed 809
  times, each vault opened, the undo finished, the folder alone read),
  ImportHardTest (3 581 cuts of the six structured fixtures, each refused;
  2 035 cuts of the eleven CSVs, none broke the reader; about 13 000 randomly
  damaged fixtures in the default ten seconds, some 7 000 read and saved
  twice, some 6 000 refused in words; ZIP bombs in each place a ZIP has;
  100 001 files; a DOCTYPE, an entity bomb, 200 000 nested groups; JSON of
  wrong shapes; 6 MB values, 60 000 rows, 300 columns), RecoverySheetTest
  (the PDF's own table checked byte by byte; read back by pdftotext and
  pdfinfo). The older import fuzz (FuzzTest) still runs: 10 349 cases.
- `:eusafe-desktop:test`: 79 tests, none failed, 1 skipped (as before).
  New: ImportFlowTest (look, yes, the same file again, undo, back again,
  the file deleted only on the yes; two managers' files; the refusals; the
  sheet offered, Print handing it over, the printed page drawn and checked
  for colour, margins and fit) and DoorTest's copy-left-behind test (every
  step and cut of the mend).
- `:eusafe:compileDebugKotlin` and `:eusafe:testDebugUnitTest`: compiles;
  10 tests pass (none of them is about this stage).

**Compiled only, or never seen.** The phone: everything of this stage
compiles and its unit tests pass; the print dialog, the file chooser's
delete and the copy's mend were never run on a phone. The desktop's real
print dialog and a real printer: never opened (the page was drawn into a
picture by the same code and looked at; the PDF was read by poppler). The
pages were drawn off screen at phone width and looked at as pictures; no
window was opened and nothing was installed.

### 14.7 Added 2026-12-15 — identities and cards filled into forms

Jim, 2026-12-14: eusafe fills cards and identities in eubrowser, and on the
phone through Android autofill, taking over from the browser's own address
and card saving the way it took over passwords.

*(Corrected the same day after a fresh reader went through it: §14.13. Where
a point below was wrong it now says what is true, and points there.)*

**The design, as a security design.** A form is a page asking for things. The
page is not trusted: it may have fields nobody can see, a frame from somewhere
else, a look copied from a shop. So:

1. **Nothing goes into a page without the person's act in eusafe's own
   list**, which is the browser's interface and not the page's (a page cannot
   draw it, cover it, read it or click it). The list opens by itself only
   under a field the person clicked or tabbed into, one list for one press or
   key; a page that moves the focus by script gets no list, and closes the one
   that is open (§14.13). Its rows, login rows too, do nothing for their first
   half second, so a click the page invited a moment earlier cannot land on
   one.
2. **The list says what, into where.** A row is the entry's name and one
   telling line: an identity's city, a card as "Visa ·· 1111". Never the
   number, never the security code, never a street. Above the rows: "Fill a
   card into pay.example on shop.example" (the frame's site, and the page's
   when they differ), and what would be filled, in words ("name"), and apart
   from that what else the form asks for ("address, phone and email"), which
   is filled only when ticked. An entry shared with others says with whom.
3. **Only the frame the person is in.** One pick fills the fields of the
   document that holds the focused field: never the page around a frame,
   never a frame beside it, never a frame inside it. A checkout whose card
   number, expiry and code sit in three frames takes three picks. The
   address eusafe is told is the browser's own for that frame and for the
   page (the page process is never asked where it is).
4. **A card only over https, all the way up.** The frame and every frame
   around it up to the page must be https. Otherwise no card is listed, the
   list by hand says why, and eusafe is not asked for one; eusafe checks
   again itself (`url` and `top` of the request both https, `top` given
   outright) and answers `not-https`. An identity is offered on http too, as
   a browser fills an address there.
5. **No field a person cannot see.** A field is filled only if it is in
   view: not `display:none` or `visibility:hidden` (itself or anything around
   it), at least 8 × 8 px, opacity 0.3 or more counted through everything
   around it, not clipped away, not scrolled out of a box that hides its
   overflow, not outside the page's scrollable area, not `type=hidden`, and
   the first thing drawn at its middle that is not clear is the field itself,
   not a cover laid over it, whether or not the cover takes the pointer
   (§14.13, which also says what this cannot tell). **eusafe is asked only for the fields that pass**: a value
   for a hidden box never leaves eusafe, so there is nothing for the page's
   scripts to find.
6. **Only empty fields**, as the address filling already did (§ "Filling
   addresses and cards" in eubrowser/docs/improvements.md): what the person
   typed or chose, and what the page had put there, stays. One pick fills the
   group the person is in (the name; phone and email; the address; a card);
   "Also fill: …" adds the rest of the form, "Only this field" narrows it, and
   there is Undo last fill.
7. **Nothing is saved unasked.** A form sent with an address or a card the
   person typed shows a bar: "Save this address in eusafe?", "Save this card
   (ending 4444) in eusafe?", or "Update …" when eusafe holds that card or
   that person with something different, with each change from what to what.
   Only what the person typed, chose or had filled counts, never a value the
   page put there. Nothing typed goes into a shared entry unless the person
   chooses that second button. A card's security code is kept only
   if the box "Keep its security code too" in the bar is ticked; it starts
   unticked. Until the bar is answered the code is in the browser's own
   memory and nowhere else, and the question whether eusafe knows the card is
   asked without it.

**What a page gets, and what it cannot.** A page the person picks an entry on
gets what was put into its visible fields: it is the form's owner and can
read them, as with anything typed. It gets nothing before the pick, nothing
for fields out of view, no card unless everything is https, and never the
list (names, last four figures). **What a hostile page can still do:**
- show fields that are in view but small, pale (opacity 0.3 is in view) or
  far down the page, or for the moment they are looked at. It gets them only
  where they are of the group the person is in, or the person ticked the rest,
  which the list names;
- make the list appear: within a second and a half of a press on the page a
  script may move the focus into a field, and the list opens there, once. It
  shows names and last fours to the person, not to the page, and fills nothing;
- label a card box "promo code". The list still says "Fill a card into …";
- be a look-alike shop on its own https address. eusafe does not know which
  shops are the person's; the site named in the list is the defence;
- read what is filled into a frame it shares an origin with, and (any page)
  what the person types, as ever.
A page cannot move the fill elsewhere after the list opened: the pick is
checked against the frame's address then and now, the values are only those
the list named, and each field is checked for being in view again at the
moment of filling.

**Field names** are the web's own (`autocomplete` tokens: `given-name`,
`street-address`, `cc-number`, `cc-exp-month`, …). In eubrowser which box is
which is told by Firefox's own recognition (its heuristics, called from the
layer; the engine is untouched), so forms without `autocomplete` attributes
work as they did with Firefox's filling. If an engine update moves that, the
layer falls back to the `autocomplete` attribute and a few label words, and
says so once in the console.

**What eusafe-core gives each field** (`Forms.kt`, tested in `FormsTest`).
Each value comes with its other shapes and the page side takes the one the
box takes (its type, `maxlength`, placeholder, a drop-down's options); a value
is never cut to fit, and a drop-down with no matching option is left.
- Names: first names and last name as stored; one "name" box gets both; a
  middle-name box gets the words after the first. A cardholder in one field
  is split for forms that ask in two: "First Last", "First Middle Last",
  "Last, First", and last names beginning van, von, de, del, della, di, da,
  dos, du, la, le, ter, ten, bin, ibn, al, el, st. Not handled: names written
  without spaces (Chinese, Japanese, Korean) stay whole as the first names.
- Address: two lines; a form with one street box gets both joined, a form
  with a second-line box gets them apart (also when that box is not to be
  filled because it holds something: the request's `present`). City, "State
  or region" (new field), postcode. A state or province as its name or its
  two-letter code for the United States and Canada; elsewhere as typed.
- Country: as typed, with its ISO code (two and three letters) and its name
  in thirteen languages, so a drop-down of codes or of names is chosen.
- Phone: as typed, as "+35315550100", and as dialled inside the country (the
  leading 0 put back for the countries that use one); the country code alone
  for a box that asks it. Not handled: extensions; a number split into area
  code and parts.
- Birthday: one date box, or day, month, year apart.
- Card: number bare or in groups; expiry as MM/YY, MM/YYYY, YYYY-MM, MMYY,
  with dots, dashes or spaces, or as separate month (04, 4, April, Apr, "04 -
  April", in seven languages) and year (2031 or 31); name; security code if
  the entry holds one; the kind of card (Visa, Mastercard, American Express,
  Discover, Diners, JCB, UnionPay, Maestro) from the number. A card number
  split over four boxes is filled across them.
- New fields on the identity kind: "State or region", "Company". Stored
  names of existing fields are unchanged; an identity saved before has
  neither and is as it was. (An identity brought in from another manager
  kept its state as an extra field named "State"; that is not moved.)

**Saving.** `Forms.check`: a card is known by its number; an identity by
first and last name (where the form has only one of the two, by its email,
phone, or street and postcode as well), the person's own before a shared one. Same in everything the form says: nothing is asked.
Something different: Update, the old version in the entry's history, fields
the form did not have kept (an update never empties a PIN or a security
code). A card number must pass its check digit to be offered at all. A new
card is titled by its kind and last four; a new identity by its name.

**eubrowser's own address and card filling stands down** while eusafe's is
in use, with the password manager and by the same `standDown`:
`extensions.formautofill.addresses.enabled` and
`extensions.formautofill.creditCards.enabled` (both read from the engine's
own defaults, Firefox 161.0.1) are written down as they were, switched off,
and put back exactly when eusafe's filling goes off, the pairing goes, the
new switch "No cards or identities from eusafe" (`eubrowser.eulock.forms`
false) is chosen, eusafe's own setting "Fill identities and cards" is off or
eusafe is too old to have it, or "Keep eubrowser's own password saving too"
is chosen (that switch keeps all of Firefox's own). A value the person
changes meanwhile is not fought. Nothing Firefox saved is deleted or changed.
**Bringing them over:** the list opened by hand (toolbar button, Ctrl+\) has
"Bring eubrowser's saved addresses into eusafe…": it asks first, copies each
address as an identity through the same save, skips what eusafe holds and
what is too little to be one, and leaves every one in eubrowser. **Saved
cards are not brought**: Firefox seals each number with a key in the system's
key ring, and reading them would mean eubrowser asking the key ring on
eusafe's behalf; not done without Jim's word. They stay where they are and
come back when eusafe's filling is off.

**The phone.** `FillService` answers a screen whose boxes SAY they are an
address's or a card's (Android's hints: `postalAddress`, `postalCode`,
`creditCardNumber`, `creditCardExpirationDate/Month/Year`,
`creditCardSecurityCode`, `personName`, `phone`, …; or a web page's
`autocomplete` tokens as the browser hands them on) with the same one
suggestion, "Fill with eusafe"; nothing is guessed from labels there. The
pick is behind the same unlock, in `FillActivity`; a typed card or address is
offered through Android's own "Save to eusafe?", and the sheet then asks
with the same unticked box for the security code. The rules (`FormRules`,
unit-tested): only boxes Android calls visible and that have a size; only the
page or frame the focused box is in; a card in a browser only where that
frame and all around it say https (a browser that does not say: no card); an
identity only where the screen asks for more than an email; never beside a
password box (that screen stays a login's). No new permission. Weaker than
the desktop in one thing, said plainly: on the phone eusafe sees only what
the browser tells Android about a page's boxes. GeckoView (eubrowser, Firefox)
says visible or not by its own reckoning and gives each box its frame's
origin; it hands over text boxes only, so an expiry in drop-downs is not
filled there. What Chrome and others say of frames was not looked at.

**What ran (2026-12-15).**
- `:eusafe-core:test` FormsTest, 16 tests: names, address lines, country,
  state, phone, birthday, expiry shapes, number and network, the list line,
  check digit, read-back from a form, new / known / update, hints, and a
  fuzz of forms.
- `:eusafe-desktop:test` BridgeTest (2 new tests) and BridgeHostileTest (1
  new, and the new ops in the existing sweeps): a list never carries a
  value; a card refused without https at either level, with `top` left out,
  null or not a string; unknown ids, a login's id asked as a form; fields
  nobody named; over-long and over-many values; digits that are not ASCII;
  saves only with the yes, the code only when asked.
- `eubrowser/desktop/tests/eulock_fill_test.py`, on a copy of the engine,
  headless, temporary profile, local pages only (https by a certificate made
  for the run and trusted only in that profile): the cases of the docstring's
  point 5 and the stand-down, with a stand-in eusafe; and the same pages with
  the REAL eusafe behind them (`EULOCK_E2E=1 … '*EubrowserEndToEnd*'`), where
  the vault is then read: the new address, a card without its code, a card
  with it, the updated card still holding its code and PIN.
- The phone: `:eusafe:testDebugUnitTest` ClassifierTest (6 new tests on the
  rules) and the app compiles.

**Never seen on a screen.** The desktop list, bars and the tick box were run
headless only and never looked at; the bar's tick box is a plain checkbox put
beside Firefox's buttons and may want styling. The phone's part was compiled
and its rules unit-tested; no autofill request was ever answered on a phone
or an emulator, so what Android and each browser really hand over (frames,
`autocomplete`, visibility) is unverified.

**Found on the way** (all in this stage's own code, fixed, each with a test):
a "card number" in fullwidth or Arabic-Indic digits passed the check digit
and would have been saved; a request that left out `top` was taken as its
own top, so a card could go to an https frame in an http page; the list's
line for an identity carried the street; a drop-down left on "Choose…" was
read as the country "Choose" for the save offer; the first address line got
both lines when the second-line box was there but already filled (found only
with the real eusafe behind the browser). Not fixed: Firefox's storage adds
its default country to a saved address that has none, and that country comes
along when the address is brought into eusafe.

### 14.8 Added 2026-12-15 — files kept with an entry (stage 4)

A scan of a passport, a key file, a contract: kept sealed with the entry it
belongs to, on every device that has the vault. The bytes on disk are in
docs/EUSAFE_FORMAT.md §15, with a vector made by another implementation.
What was decided, and why:

**Where the bytes live.** One sealed file per attachment,
`files/<id>.eufile` in the vault's folder (and in each device's private
copy), never inside a line: lines are read whole into memory at every open,
and a sync tool moves a 40 MB file better than a 40 MB line. The name is 32
random hex letters and says nothing: not the file's name, not its entry, not
its content. It is NOT a hash of the content, on purpose: a name made from
the content would let whoever holds the folder test a guess ("is this that
PDF?") and see two entries keep the same file.

**How it is sealed.** In pieces of 64 KiB, each AES-256-GCM with its own
random nonce, and with the file's id, the piece's number and a "this is the
last piece" mark bound in as associated data. So a file is read and written
as a stream (never whole in memory; a phone opens a 100 MiB file in 64 KiB),
and a sealed file that was cut short at any byte, or had pieces moved,
repeated, dropped, added or borrowed from another file, does not open. Only
whole files open: every reader writes to a place it throws away on refusal,
and the entry's line also holds the file's length and SHA-256, checked last.

**Its key.** 32 random bytes per file, kept in the entry's sealed line, not
derived from the vault's key. Three reasons. Whoever can read the entry can
read its file and nobody else can, with no second rule to keep in step.
Erasing a file for good is real once its lines' key is gone from a device.
And **sharing an entry later needs nothing new for files**: handing someone
the entry's line (re-sealed to them, the part that waits on the public-key
library) hands them the file's key, and the sealed file itself can be given
as it lies, without sealing it again and without the vault's key ever being
involved. A file sealed under the vault's key would have had to be sealed
again for every person it was shared with.

**What the entry records.** Each version lists the files it saw (`files`),
those it took off (`nofiles`) and those it erased (`erased`). Which files an
entry HAS is not read from its newest version but from all of them: for each
file the latest statement counts, and an erasure is for ever
(EUSAFE_FORMAT §15.3). That is what makes two devices agree: phone and
laptop each add a file to the same entry while apart; whole-entry
newest-wins would silently drop one of the two; with this rule both files
are on the entry on both devices, whichever line is newer, and the fields
are still newest-wins as before. History, Deleted and restore need nothing
special: a version names its files, a deleted entry keeps them, restoring a
version puts its files back. An eusafe from before today carries the three
keys untouched through its own edits (unknown keys are kept), and repeating
a statement changes nothing, so an old device editing the entry removes no
file.

**Remove is not erase.** "Remove" takes a file off the entry and asks first.
Its sealed bytes stay, because the version that had it is still there and
restorable: the file sits under "Removed files" on the entry and is put back
with one tap. Only "Erase for good…" (asked again, in words) deletes sealed
bytes: from this device and the folder at once, and from every other device
when it reads the statement; no version brings it back, and its name stays
so the history still makes sense. A sealed file is therefore deleted only
(a) by that explicit act, or (b) when NO line names it at all.

**The sweep for what no line names** (an add that died between writing the
sealed file and writing the line; a temp file) runs at every read of the
folder: in the device's private copy after a day, in the folder after thirty
days. Why two devices cannot hurt each other with it: a file whose line
exists somewhere but has not reached this device yet looks unnamed here; the
thirty days are for that. And if a device is away longer than that, the
device that added the file still holds it in its private copy and puts it
back in the folder at its next look, as it does for lines. Files in `files/`
that are not eusafe's by name (a sync tool's conflict copy, anything else)
are never deleted and never read.

**A file that is not here** is never a crash and never an empty file. Its
row says which of four things it is, in words: not on this device yet (its
line came, the folder does not hold its bytes: sync has not finished, or the
device that added it has not been opened with the folder in reach); still
arriving (the folder holds it cut short; looked at again whenever the
folder's copy changes); its contents are missing (this device added it and
its own copy is gone, and the folder has none); needs a newer eusafe. A copy
on this device that no longer checks is replaced from the folder's whole
copy when the file is next opened, unasked, and that is the only "repair".
What cannot be known: whether a file that has not come will ever come. The
words say "yet" and say what to do (open eusafe on the device that added
it).

**What the folder's holder sees.** That files exist, how many, when each
arrived, and each one's size to within the padding: a file is padded before
sealing to at least 4 KiB and above that by "Padmé" rounding, at most about
12 % and less for larger files. So every small file looks alike and a larger
one's exact length is hidden, at a cost of a few per cent of space. Not
hidden: the rough size (a 3 MB scan is visibly not a 40 KB key), and, from
the times, which device added it. Lines themselves are still not padded
(EUSAFE_FORMAT §14, point 8).

**Limits.** 100 MiB a file, 50 files an entry, 1 GiB of kept files a vault
(removed-but-kept files count until erased). Reasons: every device carries a
whole private copy, a phone among them; the folder is someone's sync quota;
and a vault is for papers and keys, not a photo library. They are refused in
words while the file is read (nothing is kept of a file that turns out too
large), and they are the writer's limits, not the format's.

**Open, and Save a copy.** Tapping a file's row asks what showing a password
asks (the fingerprint on the phone), then offers:

- *Open*: the file is unsealed into a place only eusafe owns and handed to
  the app the person's own system opens such a file with. Never a family app
  by force: `xdg-open` on the desktop, an ordinary "view" request on the
  phone. Desktop: `$XDG_RUNTIME_DIR/eusafe/open/<random>/<name>`, memory, not
  disk, folder 0700 and file 0600 from its first byte (without such a
  folder: `~/.cache/eusafe/open`, on disk). Phone: eusafe's own cache,
  lent to the one app for the one read through eusafe's existing file
  provider (not exported; no new permission; nothing on shared storage).
  Every such copy is removed when the vault locks, when eusafe quits, and at
  its next start (after a kill). **What that cannot do:** the other program
  has read the file and may keep its own copy, a thumbnail or a "recent
  files" line; eusafe says the copy is temporary and that changes made to it
  are not kept (save the changed file and use Replace).
- *Save a copy…*: the system's own "save as", then the bytes, unsealed. The
  page says the copy is not locked.
- *Replace with another file…*: the new file is put on, the old one taken
  off (kept), in one version.

**Export.** The encrypted export is offered *with its files* when the vault
keeps any (ticked by default; one archive, the sealed export and each file
still sealed beside it, opened by the one passphrase; EUSAFE_FORMAT §9), or
without, which the page then says in words. The CSV holds no file and the
page says so. A file whose bytes are not on the exporting device is named
after the export as not in it. Removed and erased files are not exported.

**Imports.** 1Password `.1pux`: the archive's `files/` are brought in with
their items (a document item's own file and files in sections). KeePass XML:
the binaries (`Meta/Binaries`, by reference or inline, gzip or not) are
brought in with their entries. Each is sealed as it is read and counted in
the look before the yes; a file that cannot be read whole, or is over a
limit, is left out and named, and its entry still comes. **Proton Pass:
still a warning.** Where its ZIP puts an item's files could not be stated
with confidence from here, so the items are named and their files are not
guessed at. Bitwarden's exports never held attachments. A ZIP bomb through
an attachment is stopped twice: the import stops reading a file at the
per-file limit (it never trusts the size a ZIP declares), and stops reading
the archive at the import's total.

**Recover.java** lists every entry's files (name, size, day, whether the
sealed bytes are in the folder), the removed ones apart, an erased one by
name; and with `--files <folder>` writes out every file that opens and
checks whole. Still one file, still nothing but `java.*` and `javax.crypto`,
still compiled on an empty class path.

**What ran** (2026-12-15, this machine; `:eusafe-core:test` 282 tests,
`:eusafe-desktop:test` 87 (one skipped: the eubrowser end-to-end run, which needs the browser), `:eusafe:testDebugUnitTest` 16, all
passing):

- `BlobTest` (7): a file of each of 177 lengths around every boundary sealed
  and opened, its sealed length the page's arithmetic; the page's vector,
  made by Python; a table of 2162 damaged sealed files (cut at every byte,
  every bit flipped, every piece dropped, repeated, swapped, moved in from another file, the
  last-piece mark forged by cutting at a boundary, the header's id, magic
  and chunk changed, another file's and another key's sealed bytes), each
  refused; a fuzz of the reader for a fixed time, 153 209 cases in this run
  (seed 20261214), each either refused in words or untouched and opened as
  the same bytes, never anything else; the limit; names and sizes.
- `FilesTest` (14): the whole life of a file through an open vault;
  versions, Deleted, restore; an older eusafe editing the entry; a later
  eusafe's file; the limits; a file not yet here, cut short, lost, damaged
  and mended; a stranger's file in `files/`; the sweep and its margins; the
  folder away; the export with its files and back; 1Password's and KeePass's
  files; bombs; two devices adding apart.
- `FilesCrashTest` (9): the "process" ended before every step and after
  bytes of every write of add (three shapes), first file of a vault, add
  with no folder, take off, put back, replace, erase, and an import with
  files: 6169 kills. After each: the vault opens with nothing damaged; the
  entry has the files of before or of after, never between; every named file
  is there and opens to the bytes that were added; once the margins have
  passed, `files/` holds the named sealed files and nothing else, here and
  in the folder; a new device with the folder alone sees the same; the next
  add works.
- `FilesConvergenceTest` (3): 102 seeded runs of two devices and 100 of
  three, adding, removing, putting back, replacing and erasing files and
  editing fields apart, with a sync tool that delays, reorders, duplicates
  and holds back both lines and sealed files: every device ends with the
  same files on every entry, all readable, and the reads of a file whose
  bytes had not come yet were answered in words; and a file whose bytes
  never arrive breaks nothing, on the devices or in Recover.java.
- `FilesRecoveryTest` (4): Recover.java lists and, with `--files`, writes
  the same bytes eusafe gives (names no path may hold, two files of one
  name, an empty file, the removed apart, the erased by name only); a
  missing, cut, changed, swapped or foreign sealed file is said and never
  written, nothing half-made left; and a vault with files WRITTEN BY PYTHON
  from EUSAFE_FORMAT §15 alone (`fixtures/with-files`, two devices adding
  apart, a removed, an erased and a later-eusafe file) is read by eusafe and
  written out by Recover.java as the page says. `FixturesTest` now holds
  every later eusafe to that fixture too.
- Desktop `FilesFlowTest` (5), through the model and page both apps share,
  on the real desktop platform with a stand-in for the opener: the life of a
  file; an opened file lies in a 0700 folder as a 0600 file and IS GONE at
  lock, at quit and at the next start after a kill; a file that cannot be
  opened says why and leaves nothing; a file whose bytes come later; the
  export with its files brought in on another computer.
- The older import tests were changed where they expected the warning that
  1Password's files cannot come.

**Compiled only, never run:** everything on the phone. The phone app
compiles and its unit tests pass; no file was ever added, opened or saved on
a phone or an emulator. Unverified there: the synced folder through
Android's storage framework holding `files/` (written under a temporary name
and renamed; a provider that cannot rename gets an error, said as pending);
what the system's "view" request does with eusafe's lent address in each
viewer app; that the lock really comes before a slow viewer has read the
file (eusafe locks itself two minutes after it left the screen for this, and
the copy goes with it; a viewer that reads the file later than that finds
nothing).

**Never seen on a screen:** the desktop pages were drawn off screen and
looked at as pictures (the entry with its files, a row open, the removed
files, a file not yet here); they were not used in a window by a person. The
desktop's `xdg-open` hand-over was never run (the tests put a stand-in in
its place so that no program starts); the file choosers likewise.

**Found on the way** (fixed, each with a test unless said):

- Recover.java, started in a terminal with no UTF-8 locale, could not write
  a file whose name has a letter outside ASCII ("Malformed input"): it now
  writes it under the name with `_` for those letters.
- A temp file left in the folder by an add that died was never swept when
  its id was one a line names (the sweep skipped every name carrying a kept
  id). Found by the crash test.
- Putting a file back wrote its sealed bytes into the folder again though
  they were there. Harmless, wasteful; it now looks first.
- An id erased in one entry and kept by another (an import of eusafe's own
  export can make that) was deleted for both. Kept now.
- KeePass binaries: Java's lenient Base64 reader accepted damaged text as
  shorter data. It is read strictly now; a damaged binary is left out and
  named.
- A ZIP whose attachment fails its check sum ended the whole import. It
  ends the reading of files; the entries still come and the file is named.
- Not fixed: an import is one write of many lines, so a kill in the middle
  leaves the first entries of it (each whole, with its files). Importing the
  same file again completes it, as before files existed.
- Not fixed: the sweeps compare the file's time as the disk says it with
  this device's clock. A clock set months ahead on one device makes it sweep
  unnamed files early; the adding device puts back what was named.

### 14.9 Added 2026-12-15 — the known-breach check

Jim, 2026-12-14: "yes to all". The row of §14.1 that said "None: eusafe has
no internet" now reads: built, **and eusafe still has no internet**. Nothing
in eusafe opens a connection to anything, on either device; no permission
was added to any app; no network library came in.

**What it tells.** For each password the person keeps: whether it is in the
published lists of passwords found in breaches, how many times it was seen
there, when that was asked and of whom. The lists are the Pwned Passwords
service's (`api.pwnedpasswords.com`).

**The method** (k-anonymity, the service's range query):

```
h      = SHA-1(password as UTF-8), 40 hex characters, capitals
prefix = the first 5 characters of h      all that leaves eusafe
suffix = the other 35                     never leaves

GET https://api.pwnedpasswords.com/range/<prefix>      header: Add-Padding: true
→ lines of  <suffix>:<count>   every hash the service knows that begins so
```

eusafe looks for its own suffix among the lines, in memory. `Add-Padding`
asks the service to add made-up rows with a count of 0 so that every answer
is about the same size; those rows are left out.

**Who asks, since eusafe cannot.** A family app that has internet already,
over a door that exists already:

- **Desktop: eubrowser**, over the bridge it fills logins by
  (`docs/EUSAFE_FORMAT.md` §10). The direction was the question: today
  eubrowser asks and eusafe answers, and for this eusafe needs eubrowser to
  fetch. It stays as it was. **eusafe never connects to eubrowser.** An
  allowed eubrowser asks eusafe "is there anything to fetch?"
  (`breachWork`, held open up to 25 s so that Check now starts at once) and
  is handed prefixes; it fetches each and hands back what the service said
  (`breachAnswer`). Weighed and not taken: eusafe calling eubrowser's family
  socket (`$XDG_RUNTIME_DIR/eu/eubrowser.sock`) or eusync's. Either would be
  quicker to build, but it is a door any program of this account can speak
  to, with no pairing, and it would make eusafe a program that opens
  connections. The bridge already has the pairing, the token, the size and
  time bounds and the hardening tests, and a browser is the one program
  whose ordinary business is an https request to a public host: the request
  looks like any other of that browser's.
- **Phone: eusync**, over the family seam (eu-seam), which eusafe and eusync
  both hold already (`FAMILY_SEAM`, signature-level): eusafe calls eusync's
  door with `breachRange` and the prefix, eusync answers to eusafe alone
  (the caller is who Android says it is). eubrowser on the phone is Firefox's
  Android app with our edits and has no family door; eusync has one and has
  internet. Built and compiled; **never run on a phone.**
- **No such app** (no eubrowser allowed on the desktop; no eusync on the
  phone): the check is not offered, in words, on its own page; what another
  device found still shows, because the answers travel in the vault.

**Exactly what leaves the device, per different password:** one https
request to `api.pwnedpasswords.com`, path `/range/` and the 5 characters,
with the header `Add-Padding: true`. No account, no key, no cookie (none is
kept and none sent back, tested), no referrer, nothing naming the person,
eusafe or the entry. From eubrowser it carries the browser's own User-Agent
and goes by the browser's own network settings (a proxy the person set
there); it is not written to the browser's cache or history. From eusync it
carries the User-Agent `range-client/1`, which names no person, phone or
app. The same password on several entries is one request. The prefixes are
asked one after another, in a shuffled order, with pauses of 150 to 400 ms.

**Who learns what.**

| | learns | never learns |
|---|---|---|
| The service | the prefixes, when each was asked, the internet address they came from; so also roughly how many different passwords the person keeps, and (being asked again a month later) that it is the same set | a password, a whole hash, which of the several hundred hashes under a prefix was meant or whether any was, who the person is beyond that address |
| The carrier (eubrowser, eusync) | the same prefixes and the answers | a password, a whole hash, which entry a prefix belongs to, whether anything was found (eusafe's reply is only "taken" or "refused") |
| Anyone on the network path | that this device talked to `api.pwnedpasswords.com` and how much (https; padded answers) | the prefixes |
| Only eusafe | the passwords, the 35 remaining characters, the result | |

A prefix is one of 16^5 = 1 048 576. Every password there is falls under
one of them, so a prefix alone names no password; for a password that IS in
the lists it narrows the service's guess to the several hundred known ones
under that prefix. That is the method's own limit and is the price of the
answer.

**No decoy prefixes.** Weighed: mixing in as many made-up prefixes as real
ones would hide the number of passwords and which half is real, from the
service and from the carrier. It would not hide the address or the timing,
and the real half shows itself anyway unless the decoys are the same at
every run. It doubles the requests to a free public service (by its
documentation a padded answer is 800 to 1 000 rows, about 40 KB). Not built; Jim's call if he wants it (the decoys would be
derived from the vault's salt so that they repeat).

**What cannot be promised.** An answer carries no signature. A carrier or
a service that lies can make a breached password read "not found" or a
clean one "found". eusafe checks the answer's shape and that it is for a
prefix it handed out; it cannot check that the lines under it are that
prefix's lines (`BreachFlowTest.aRightBeginningWithAnotherBeginningsAnswerReadsNotFound`
pins this). A lie can move a count; it cannot get a password out, make
eusafe write anything but a count and a date, or stop it. "Not found" has
never meant safe: the pages say that an answer is the service's word on
that day.

**Opt-in.** Off by default, per device (`breachOn` in the device's record,
where only the JSON word `true` is on). Settings › This vault › Known-breach
check, also reached from Password health: the page states what is sent, to
whom and who learns what, above the switch. With it on:

- **Check now** asks about every password (the page says how many requests
  that is before it is pressed);
- **quietly, by itself**: a password is asked about again no sooner than
  **30 days** after its last answer; a new or changed one goes with the next
  quiet run; and a quiet run begins **at most once a day** per device
  (`breachRunAt` in the device's record), only while the vault is open and
  the carrier asks. Nothing is shown for a quiet run unless it finds
  something. Nothing nags: no notification, no badge but the one amber line.

Locked, there is no work: a run holds hashes of the passwords, so it is
dropped with the keys, and nobody is asked to unlock for it. What a run had
not yet written is asked again later.

**What is kept.** Sealed in the vault, as one entry of a kind of its own
(`breach`, uid `breach-results`; `docs/EUSAFE_FORMAT.md` §16): per password,
how many times it was found and when that was asked, under a salted tag of
the password (HMAC-SHA-256 with a random salt kept in the same line; no
plain hash of a password is stored). **A result belongs to a password, not
to an entry**: an entry shows the result of the password it has now, so the
moment the password changes nothing is said of it any more, with nothing to
clean up; the next write drops results no kept password answers to. Because
it is a line of the vault it reaches every device: a phone with no carrier
shows what the computer found. "Forget the answers" writes an empty set;
like every line, the earlier versions stay sealed in the vault's files. One
line is written per run (about 30 bytes a password before sealing), so a
vault of 300 passwords grows by some 12 KB at each run that changes
anything.

**Where it shows.** Password health has "Found in known breaches": the
entries, each with "Seen 3 861 493 times in known breaches. Asked 14 Dec
2026 of Pwned Passwords (api.pwnedpasswords.com)", then how many passwords
were asked about and between which dates, and how many were not. An entry's
own page says the same of its password (and "Not in known breaches. Asked
…" when it was asked and not found). Home's Password health row carries one
line in the accent, "2 found in known breaches", and appears for that alone.
Amber is used for this and nothing else on these pages: it is news the
person could not have had. A plain explanation of the method is on the
check's page, with no link.

**Reading an answer** (`Breach.parseRange`; it comes from outside through
another program): at most 256 KB and 4 000 lines; each line exactly 35 hex
characters, a colon, 1 to 10 figures; CR LF or LF between; one line break at
the end allowed; no empty line, no space, no suffix twice; an empty answer
is refused. Anything else refuses the whole answer, with the reason, and
that prefix is said to the person as not answered. Never throws
(`FuzzTest.aRangeAnswerOfAnyShapeIsRefusedOrReadAndNeverInvents`).

**The carriers cannot be used to fetch anything else.** eusafe never says
an address, only 5 characters. Each carrier checks those itself (exactly
five of 0-9 A-F) and puts them after a constant host; anything else is
refused before any request. No redirect is followed. An answer over 256 KB
is dropped (unread where its size is said, at the bound where it is not); a
request has 20 seconds. There is no setting for the host and no mirror. For
tests alone each carrier has a function that names a stand-in, and it takes
only `http://127.0.0.1:<port>`: no pref, no environment variable and no
request reaches it, and all it could ever name is the machine itself.

**Run** (2026-12-15; **the real service was never contacted**, by any test,
script or hand: every answer was made by a stand-in on 127.0.0.1 from
hashes worked out on this machine, in the shape the service's documentation
gives. So the real answer format is taken from that documentation and from
memory of it, not observed; the first real run is Jim's):

- `:eusafe-core:test`: `BreachTest` 11 tests (SHA-1 against FIPS 180's
  vectors and three made here with `sha1sum`; the reading of answers, 27
  refused shapes; one request per different prefix; a carrier can answer only
  what it was handed, once; what is not brought back is handed out again and
  then given up; the kept line through a sealed vault, a password changing,
  two devices; the kept line read with bounds; the tag against the vector in
  docs/EUSAFE_FORMAT.md) and the range fuzz
  (4 s of cases from seed 20261214 in the ordinary run: 62 356 in the last,
  between 51 476 and 82 821 over the runs made). The whole suite:
  294 tests, none failing.
- `:eusafe-desktop:test`: `BreachFlowTest` 9 tests over the real socket with
  the test as the browser and a stand-in range server on 127.0.0.1: off by
  default and said so; only an allowed browser is handed work or heard; the
  whole way round (4 requests for 5 passwords, what was said to the browser
  searched for every password, hash, name and id); quiet runs by a clock the
  test sets (a day, 30 days); locked; a carrier that lies, floods (a body
  over the bound, a request over the socket's) or stalls; the lie that cannot
  be seen; Check now reaching a waiting browser at once; a device with no
  carrier. Twelve pages drawn off screen and looked at. The whole suite:
  97 tests, 2 skipped (the two that need a real eubrowser and
  `EULOCK_E2E=1`), none failing.
- `eubrowser/desktop/tests/eulock_breach_test.py`: the layer in a headless
  eubrowser on a copy of the engine, three runs, 28 checks: the one address
  (compared as text), 23 shapes that give no address, 19 origins the
  stand-in cannot be, the request's headers, a redirect not followed (the
  place it points to never asked), an endless answer, one that says it is
  50 MB, a slow one, a 500, bytes that are no text, exactly 256 KB; the
  layer's loop against a stand-in eusafe that hands it eleven hostile things
  beside five real ones; a browser eusafe did not allow and one with the
  switch off never ask for work. The test's profile sends everything that is
  not 127.0.0.1 to a proxy that is not there.
- **The two real halves together**: `BreachFlowTest.aRealEubrowserCarriesTheCheckToTheStandIn`
  (`EULOCK_E2E=1`): this eusafe, a real headless eubrowser with the layer as
  it is, the stand-in on 127.0.0.1; the check switched on only once the
  browser had named the stand-in. 4 requests, the three entries found with
  their counts. Run once, passed.
- `:eusync:testDebugUnitTest` `BreachCarryTest` 2 tests (the phone's
  carrier as plain JVM code against a stand-in on 127.0.0.1: the one address,
  the refused shapes and origins, each kind of answer, the headers).

**Compiled only, never run:** the phone. `:eusafe:assembleDebug` and
`:eusync:assembleDebug` build and their unit tests pass. No seam call for
this was ever made on a phone: not eusafe asking eusync, not eusync's
`HttpsURLConnection` on Android (its default cookie handling and TLS were
not exercised there), not the page on a phone's screen. On the phone eusafe
locks 30 s after it leaves the screen, so a run goes on only while eusafe is
in front; a long vault's first run may need the screen kept on it.

**Never seen:** the desktop pages in a real window (off-screen pictures
only); a real eubrowser window with a real eusafe beside it (the end-to-end
run was headless); the wait of up to a minute before a browser that found
the check off asks again (the tests switch it on before the first asking).

**Changed on the way:** the bridge's longest request went from 64 KB to
384 KB (a range answer carried back is up to 256 KB before JSON's escapes);
`BridgeHostileTest` reads the constant and passes. `status` says `breach`
to an allowed browser and to no one else. Password health's first paragraph no longer says
"nothing is sent" of the whole page: it says which part is worked out here
and that the breach answers are asked only when switched on.

**Not built:** decoy prefixes (above); a self-hosted mirror or any setting
for the host; a notification when something is found; the check for hidden
fields that are not the entry's password (PINs, security codes); the
desktop without eubrowser (eusync's desktop could carry it as the phone's
does: not built); eubrowser on the phone as a carrier.

### 14.10 Added 2026-12-15 — passkeys

Jim, 2026-12-14: "yes to all … no real users yet so all good to change
relatively heavily." eusafe now makes, keeps and uses passkeys (WebAuthn /
FIDO2 credentials): on the desktop for eubrowser, on the phone as one of
Android's credential providers. **No real site was ever registered with:**
every passkey in every test was made for a name like `shop.localhost` or
`example.com` against a relying party that is part of the test.

**What a passkey is, here.** A P-256 key pair made by eusafe for one account
at one site. The site keeps the public key; eusafe keeps the private key and
signs the site's challenge with it. There is nothing to type and nothing a
look-alike page can be handed: the signature names the page it was made for,
and eusafe will not sign for a page that is not the site's.

**Where it is kept.** In the line of a LOGIN, as one object of its
`passkeys` array (format: `docs/EUSAFE_FORMAT.md` §17): the credential id,
the site's id (`rp`), the account as the site named it, the site's own id
for the account, the private key (PKCS#8), when it was made and last used.
Sealed with everything else in the line; an older eusafe carries the array
through its edits unseen. A site with a passkey and no password is a login
with an empty password. Like files (§14.8), which passkeys an entry has is
every version's word together, each passkey by its latest statement
(`passkeys`: on; `nopasskeys`: taken off): a passkey made on the phone while
the password is changed on the desktop is on both afterwards, which the
whole-entry rule alone would have lost. Removed is not erased: it stays in
the entry's history and is put back from there.

**Choices, and why.**

- *ES256 only* (ECDSA, P-256, SHA-256; COSE −7): the one algorithm every
  site that takes passkeys must take, and the JDK has it. A site that offers
  only others is not offered eusafe.
- *The counter is always 0.* A counter that goes up is how a site notices a
  cloned key. A passkey that syncs between a person's devices cannot keep
  one (two devices would disagree and the site would lock the account), so
  like every syncing passkey manager eusafe says 0, which the standard reads
  as "no counter".
- *Attestation "none", AAGUID sixteen zero bytes.* eusafe proves nothing
  about itself to a site and says so. A site that demands attestation of a
  certified authenticator will refuse eusafe; that is the site's rule.
- *Backup flags say what is so:* "backup eligible" always (the passkey is in
  a vault made to be in a folder), "backed up" when this device's vault has
  its folder.
- *"User verified" is never a courtesy.* The flag is set only when eusafe
  itself checked the person (passphrase, PIN, fingerprint or the 24 words:
  the unlock, or a fresh proof) within the last two minutes
  (`Passkeys.UV_FRESH_MS`). Where a site REQUIRES verification and that is
  not so, eusafe's own window asks for the proof; without it nothing is
  signed. Where the site only prefers it, eusafe signs and says "not
  verified". "User present" is the person's press in the browser's list (or
  the system's, on the phone).

**The site rule** (`Passkeys.refusal`, pure Kotlin, eusafe-core). A passkey
for the site id R may be made or used on a page whose host is R, or ends in
"." + R **and** R is not a shared ending (`co.uk`, `github.io`) nor a name
inside the page's own shared ending. Only https (plain http for `localhost`
alone, as browsers allow); never a number address; never with a user name in
the address. This is WebAuthn's rule and no looser, and it is NOT the rule
for passwords (`Matching`, which also offers a subdomain's login on its
parent): a passkey for `login.example.com` signs nowhere else. Shared
endings come from the **Public Suffix List**, carried in eusafe-core as a
dated snapshot (2026-01-29, 10 119 rules, 141 KB, its source's SHA-256 in the
file's head; `Psl`). It is never fetched. The limit, said plainly: a
shared ending registered after the snapshot is not known to eusafe until an
update of eusafe; on the desktop the browser checks first with its own,
newer list, and both must agree. A site whose subdomains belong to different
people but which is NOT on the list (`wordpress.com`) is one site to eusafe,
as it is to every browser.

**The client data is written by eusafe.** What the site verifies is a
signature over eusafe's authenticator data and the hash of a small JSON text
naming the challenge and the ORIGIN. On the desktop, and for apps on the
phone, eusafe writes that text itself from the origin it checked, so a
browser or an app cannot have one site's challenge signed under another's
name. (The one exception is a known browser on the phone, below.)

#### The desktop: eubrowser

**What was found about the engine.** The task was to learn first whether
the layer can serve `navigator.credentials` without changing the engine:

1. *At the service level: no.* The engine's WebAuthn service
   (`@mozilla.org/webauthn/service;1`) is a compiled component; its
   `makeCredential` and `getAssertion`, the promise objects they resolve and
   the result interfaces are all closed to scripts (`[noscript]`, not
   `[scriptable]`; read in the engine's source, `dom/webauthn/`). Nothing
   written in the layer can answer a request there or put a result in.
2. *The engine's software token: not acceptable.* Firefox has a test
   authenticator behind `security.webauth.webauthn_enable_softtoken`. It
   takes the place of USB security keys (the two are one switch in the Rust
   code), it answers every request by itself with consent simulated, and it
   has no hook per request: eusafe's keys would have to be loaded into the
   browser's memory in advance. Switching real security keys off and handing
   every key to the browser is the opposite of what this is for.
3. *In the page, in front of the engine: yes, and it is what was built.*
   The layer's page actor (`EulockPasskeyChild`) puts a function of ours in
   front of `navigator.credentials.create` and `.get` before a page's own
   scripts run. Ours asks the window side whether eusafe is to answer; if
   not, the engine's own function is called with the page's own arguments,
   exactly as if the layer were not there. **The engine is not modified.**

**What this route is, honestly.**

- *Where the page is* never comes from the page's process. The window side
  (`EulockPasskey.sys.mjs`) takes the frame's origin and its top page's from
  the browser's own record of them, and what the page side says is read as
  untrusted. A page that took over its own process could ask for exactly
  what it can already ask for: a passkey for its own origin.
- *eusafe is offered only* on an https page whose certificate the browser
  itself accepted (not one shown after "Accept the risk"), in the tab that
  is in front, in a frame whose every parent is the same origin, for a site
  id that passes the browser's own Public-Suffix rule, with "Fill logins
  from eusafe" on, this browser allowed by eusafe, and passkeys on at both
  ends. Everything else is the engine's, untouched: security keys, another
  device by QR code, autofill-style ("conditional") requests, another
  site's frame, a second request with no gesture.
- *The choice is in the browser's own panel*, which no page can draw on or
  press. Its rows cannot be pressed in the first half second. "Use a
  security key or another device" is always one of them, and hands the
  request to Firefox unchanged (its own prompt then shows: seen in the
  test). Closing the panel, the page giving up, and leaving the tab are "no".
- *A passkey is made only on a second yes in eusafe's own window*, which
  names the site id as eusafe checked it and the login it will be kept with.
- *eusafe checks again.* `passkeys`, `passkeyGet`, `passkeyCreate` each
  carry the page and the top page; eusafe works out the origin, applies its
  own rule with its own list, and writes the client data. A browser that is
  not eubrowser, or an eubrowser that has been taken over, gets nothing for
  a site by naming another.
- *What a page can tell.* With eusafe's passkeys on, the browser says it has
  a built-in authenticator (`isUserVerifyingPlatformAuthenticatorAvailable`
  is true; on Linux Firefox alone says false), and the credential it gets is
  made in the layer: it has the standard's prototypes, properties and
  methods (`instanceof`, `toJSON`, `getPublicKey` … all checked), but it is
  not the engine's own object, which a determined page could find out. The
  two functions read as native code. No site was found to care; none was
  tried (no real site was used).
- *What is not done there:* the PRF and large-blob extensions (absent from
  the results, as the standard allows; a site that needs PRF, for
  encryption keys, will say the passkey does not support it); `credProps`
  is answered. Related origins (a site id shared by several domains through
  a file fetched from the site) are not supported: eusafe has no internet.
- *The risk that stays.* This sits in front of a security function of the
  engine, in the page's own world. An engine update can change what the
  page-side objects look like; `eulock_passkey_test.py` is what would show
  it. If the layer fails in any way it does not understand, the engine's
  own function runs. "No passkeys from eusafe" (eubrowser options) puts
  every request back to Firefox alone.

#### The phone: Android's credential provider

**Compiled only; it has never run** (no emulator, nothing installed). What
is built: `PasskeyProviderService` (Android 14+; `androidx.credentials`
1.3.0, the provider half only, no Play Services) and `PasskeyActivity`.
**No permission was added**: the manifest's
`BIND_CREDENTIAL_PROVIDER_SERVICE` is the rule that only the system may
bind the service, not a permission eusafe holds; the merged manifest's
permissions were compared before and after. The person switches eusafe on in
Android's own list of passkey providers (Settings › Autofill has the way
there).

- The service never opens the vault and knows nothing in it. To every
  request it answers one line, "eusafe", which opens `PasskeyActivity`
  **locked**. Only after the unlock does the system learn which passkeys
  eusafe has for the site that asks; the asking app never gets that list.
- The system's sign-in is two steps (unlock to list; pick). So that the
  person is not asked for a fingerprint twice in a row, the vault the first
  step opened is kept for the one sign-in that follows, for a minute at
  most, inside eusafe's own process (`PasskeyHold`), and locked after.
- **Who asks** (`PasskeyCallers`, pure Kotlin, tested). An app that claims
  to speak for a web page is believed only if it is a browser eusafe knows
  by package name AND signing certificate: a list in Google's published
  format, carried in the app (`assets/passkey_browsers.json`, never
  fetched), plus the family's browser, known by being signed with the very
  certificate eusafe is signed with. The page it names is then checked
  against the site id by eusafe's own rule. A known browser may hand eusafe
  the hash of client data it wrote itself; eusafe then signs a hash it
  cannot read, on that browser's word. That is how Android's passkeys work
  for browsers, and it is why the list is pinned.
- Any other app is an app, whatever it claims. What the site's server is
  told is `android:apk-key-hash:<the app's own certificate>`, written into
  the signed client data by eusafe, so a site refuses an app that is not its
  own. eusafe cannot check that an app belongs to a site (Android's way is a
  file fetched from the site; eusafe has no internet). So a passkey signs
  for an app only if that app made it here, or the person allowed that app,
  named with its package, for that passkey, after being told exactly this.
- **The two browser fingerprints in the list (Chrome, Firefox)** were
  written from memory and then, on 2026-12-15 with Jim's word, compared
  in one fetch with Google's published list
  (`gpm-passkeys-privileged-apps/apps.json`, 74 apps that day): both are
  the release entries there, character for character. A browser not in
  eusafe's list is refused, in words.

#### Who can do what

| | can | cannot |
|---|---|---|
| **A site** | ask for a passkey for its own id; learn the public key, the credential id, and whether eusafe says the person was verified | get a signature for another site's id; learn anything about other passkeys or the vault; learn the private key; make eusafe say "verified" |
| **A page in another site's frame, or a look-alike domain** | nothing of eusafe's: the request goes to Firefox alone (frame) or is refused by both lists (look-alike) | |
| **eubrowser (desktop), once allowed by the person** | list the passkeys for the site id of the page it says it is on (names, never keys); ask for a signature for that page; ask for a passkey to be made, which eusafe's window must approve | get a private key; get a signature that names an origin other than the one it gave; make a passkey without the yes in eusafe; get "verified" without eusafe checking the person |
| **eubrowser taken over (or any program with its token)** | everything in the row above, for ANY site it names: it can sign in as the person wherever a passkey is kept, while eusafe is unlocked, without a prompt (as it can already ask for any password) | read or copy a key; act while eusafe is locked; pass a site's "verification required" after two minutes without the person's proof in eusafe's window |
| **Another app on the phone** | ask Android for a passkey; if the person unlocks eusafe, picks the passkey and allows that app by name, get one signature that says which app it is | see the list; get a signature that names a web page (unless it is a pinned browser); get anything while eusafe is locked |
| **A pinned browser on the phone** | have eusafe sign client data only the browser saw | be believed about a page the site id does not cover |
| **Someone holding the vault folder** | see that sealed lines exist, their sizes and times | read a passkey, the site it is for, or that an entry has one: all inside the sealed line. With the 24 words they have everything, as with passwords |
| **Someone with the unlocked device** | sign in wherever there is a passkey; remove one | read a private key from any screen or the CSV: it is shown nowhere and leaves only in the sealed export and in `Recover.java`'s output |

**What a syncing passkey means for the threat model.** A passkey in a
hardware key cannot be copied; that is its promise. A passkey in eusafe is a
secret in the vault like a password: as safe as the vault and the 24 words,
on every device that has the vault, and in every backup of the folder. It
is still much better than a password against the usual attacks (nothing to
phish, nothing reused, nothing the site can leak), and worse than a hardware
key against theft of an unlocked device or of the words. A site that needs
the hardware promise asks for attestation, and eusafe does not pretend.
Losing every device loses nothing: the words and the folder bring the
passkeys back. Removing a passkey in eusafe does not remove it at the site.

**Coming in from other managers.** Bitwarden's JSON export carries passkeys
(`fido2Credentials`); those that are P-256 keys for a site, with a
credential id and a PKCS#8 key as that export writes them, now come over
with their login, and are taken off again if the import is undone. The
others (another curve or algorithm, an id or key that does not read) are
named in the warning as before. **The shape of that export was written from
knowledge of Bitwarden's own code, not from a real export**: no such file
was at hand. 1Password's `.1pux` and Proton Pass's export are not read for
passkeys: their shapes could not be stated with confidence (Proton Pass
keeps each key in an encoding of its own), so their warnings stay.

**Going out.** eusafe's sealed export carries passkeys, keys included;
nothing else does: not the CSV, not a screen, not the clipboard.
`Recover.java` prints them with their keys, as it prints passwords: the
words reach everything.

**The screens.** A login's page has a "Passkey" part: the site, the account,
made, last used; Remove asks (and says that the site keeps accepting the
passkey until it is removed there too), and "Removed passkeys" puts one
back. The key is never shown. Settings › eubrowser has "Make and use
passkeys"; the phone's Settings › Autofill has the way to Android's list.
One component for the row, shared by phone and desktop (`eusafe-ui`
`Passkeys.kt`).

**What ran** (2026-12-15; counts below are of that day's runs).

- **Against an implementation that is not eusafe.** `fixtures/passkeys/`
  holds `rp_check.py`, a relying party's check written apart from eusafe
  (its own CBOR reader and writer, Python's `cryptography` 46.0.5 for
  P-256), and vectors it wrote. `PasskeyVectorsTest`: eusafe writes the same
  CBOR (35 values), the same client data (6 texts), the same authenticator
  data and attestation objects (3 keys × 4 flag sets) byte for byte, reads
  the keys, verifies the other's signatures; its Public Suffix List answers
  as the system's copy does on 56 hosts. And the other way: 641 cases of
  what eusafe makes, piped through `rp_check.py` as a program: 125 accepted,
  516 refused (another site's id, another origin, another challenge, the
  wrong kind of client data, a bit changed, the verified flag turned on
  afterwards, another key), each as it should be.
- `PasskeyTest` (16) and `PasskeyWireTest` (3): the site rule on named
  look-alikes and on 915 800 generated pairs against a second statement of
  the rule; a passkey through a sealed line; taken off and put back; two
  devices at once; 40 seeded runs of two and three devices doing everything;
  an older eusafe's edit; the sealed export out and in, the CSV without;
  Bitwarden's file in, again, and undone; the phone's request texts and the
  rule for who asks.
- `PasskeyFuzzTest` (7): 26 809 CBOR values round the loop and 321 708
  damaged encodings (refused in words, or another value's ONE encoding);
  40 things canonical CBOR forbids, each refused; 4.7 million base64url
  spellings; 2.9 million addresses and ids; 4 496 passkey objects of any
  shape; 3 000 damaged keys; 12 360 Bitwarden objects and files.
- `CrashSafetyTest.aPasskeyKeptTakenOffAndPutBack`: every step, and in the
  first case every byte, of five passkey writes cut off. `RecoverToolTest`:
  the tool prints passkeys with their keys, on and taken off.
- `:eusafe-core:test` in all: **327 tests, none failed, none skipped**.
- `BridgePasskeyTest` (5), over the real socket against a real vault: made
  and used, judged by the JDK and by `rp_check.py`; 12 pages and 11 ids a
  page may not use, frames, wrong ids, short challenges, tokens; "verified"
  only with the proof, also after a "yes" with no proof and a wrong
  passphrase; locked; 600 requests of any shape (never a key in an answer).
  `BridgeHostileTest` now also puts the three new words to a program the
  person never allowed. `PasskeyFlowTest`: the page's words, Remove and Put
  back through the model, the exports, the three questions drawn off screen.
  `:eusafe-desktop:test` in all: **104 tests, none failed, 3 skipped** (the three that need a real eubrowser, run by hand with `EULOCK_E2E=1`).
- `eubrowser/desktop/tests/eulock_passkey_test.py`: a real headless
  eubrowser on a COPY of the engine, a local https relying party under
  three `.localhost` names judging with `rp_check.py`, a stand-in eusafe
  that makes real P-256 passkeys: **34 checks**, run three times, passed.
  The copy is deleted; the profile sends everything that is not this
  machine to a proxy that is not there.
- **The two real halves together:** `EubrowserPasskeyEndToEndTest`
  (`EULOCK_E2E=1`): this eusafe (real vault, real bridge) behind a real
  headless eubrowser; a passkey made by the page's own `create()`, then
  three sign-ins (the site, a host under it, verification required), each
  accepted by the relying party's independent check. Run once, passed.
- `eulock_fill_test.py` (the login filling) still passes with the layer as
  it now is: 97 checks.
- `:eusafe:testDebugUnitTest` **16 tests, none failed** (none of them about passkeys: the phone's passkey rules are the core's, tested there); `:eusafe:assembleDebug` builds.

**Compiled only, never run:** everything on the phone. The service, the
activity, Android's own sheet, the two-step sign-in and the minute's hold,
the fingerprint in that flow, a browser handing over its client data hash,
an app being named for the person's yes: none of it has run anywhere.
`androidx.credentials` was fetched once from Google's Maven repository by
the build (2026-12-15); nothing else was fetched, and no test contacts
anything.

**Never seen:** a real eubrowser window with a real eusafe window beside it
(headless only; the pages and eusafe's three questions were drawn off screen
and looked at as pictures); any real site; Firefox's own prompt beyond its
name in the test's output; eubrowser for Android with eusafe.

**Found on the way** (real faults, fixed): eusafe's first site rule let a
page under a wildcard ending of the list use the wildcard's parent as its
id (`a.b.kawasaki.jp` with `kawasaki.jp`); the generated-pairs test found it
against the second statement and the rule now refuses it, as HTML's does.
`status` first told any program on the socket whether passkeys were on;
`BridgeHostileTest` caught it, and it is now said only to an allowed
browser. On the phone the sign-in first answered before "last used" and the
app's permission were written, and the sheet closing would have locked the
vault under the write.

**Not built:** autofill-style sign-in (`mediation: "conditional"`: the
passkey offered in the username box); RS256 and EdDSA; PRF, large blob and
other extensions; related origins; passkeys in another site's frame; an
AAGUID of eusafe's own (sites would then show "eusafe" in their lists of
passkeys); replacing the older passkey when a site makes a second one for
the same account (both are kept, each with its date); taking a passkey off
at the site (the standard's signal API); passwords through Android's
Credential Manager (they stay with autofill); 1Password's and Proton Pass's
passkeys; a passkey shared with another person (sharing, §14.11, moves an
entry only once its passkeys are taken off).

### 14.11 Added 2026-12-15 — sharing, and eusync as the one plain way to carry the vault

Jim, 2026-12-15, on the four questions sharing waited on (FOR_JIM_UPDATES B15):
with people who have eusafe "also without"; single entries and a shared
collection, "both possible"; the first trust by scanning a code or comparing
a short word list, "user-select if safety is equivalent"; and of the vault's
own "folder you choose" beside eusync: "it is doing a separate sync from
eusync? sounds confusing to users should be simple."

This section is the design, written before the code. The bytes are in
`docs/EUSAFE_FORMAT.md` §18 to §21. What ran is at the end.

#### What is shared, in one paragraph

A **shared collection** is a set of entries that several people's eusafes
read and write. It has a key of its own, never the vault's. Each member is
handed that key sealed to their own public key. A **single shared entry** is
a collection that holds one entry; on screen it is "Share…" on the entry and
nothing else is said of collections. **Someone without eusafe** gets a
one-time sealed copy as one file that opens in any browser, offline, with a
code said by another way. Nothing of the vault's key ever leaves the vault,
in any of the three.

#### The keys

Every vault has two key pairs for sharing: X25519 (to be handed keys) and
Ed25519 (to sign what it writes). Both are **derived from the 24 words**, by
the same HKDF as the vault key under other labels (`share-x25519`,
`share-ed25519`). The direction was "private halves sealed in the vault";
derived is better and is what is built, because:

- every device of a person has the same pair from the moment it has the
  vault. A pair made at random and stored in a vault line would be made
  twice by two devices that both open "Sharing" before they have synced, and
  the person would then have two identities;
- the words recover it with nothing else: there is no line that must have
  arrived first;
- it is no weaker: a key sealed in the vault falls to whoever has the words,
  and so does a derived one.

What it costs: the pair cannot be changed without a new vault (as the vault
key cannot, EUSAFE_FORMAT §14.6). Bouncy Castle's plain classes do the
curve work (already a dependency since Argon2id; no provider registered), so
the phone and the computer run the same code and Android's own X25519
(API 33+) is not needed.

A person, to others, is the two public keys. Their **check words** are the
first 110 bits of SHA-256 over both keys, as 10 words of the BIP39 list.

A collection's key is 32 random bytes, new at every change of its members
or its name. It is handed to each member by X25519 with a one-time key pair
(the usual sealed-box shape: one-time X25519, HKDF, AES-256-GCM), inside a
**key line** that the collection's owner signs. The key line also carries,
sealed under the new key: the members, the earlier keys (so a new member
reads what was written before), and for every removed member the last lines
of theirs the owner had seen.

Every entry line in a collection is signed by the member who wrote it, with
the signature inside the sealed part.

#### The first trust: scan or words, and why they are the same

Before Ada can share with Ben, Ada's eusafe must hold Ben's two public keys
and know they are Ben's and not someone's in between. Ben's eusafe shows his
**code** (his two public keys, his name as he gives it, signed by himself;
as a QR picture and as text). Two ways, the person picks:

1. **Scan in person.** Ada's phone reads the QR off Ben's screen.
2. **Compare words.** The code reaches Ada by any way at all (a message,
   mail, a file), and then Ben reads his 10 check words to Ada, face to face
   or on a call where she knows his voice, and she compares them with the
   10 words her eusafe shows for the code it was given.

**Both authenticate the same thing: the fingerprint of Ben's two public
keys.** The scan carries the keys whole over a way nobody else can write on
(his screen, in front of her). The words carry 110 bits of their hash over
such a way (his voice), and the keys themselves over any way. To pass the
second as Ben, someone must make a key pair whose hash begins with the same
110 bits as Ben's: 2^110 tries, which is not a thing that can be done. (Each
person reads their OWN words and the other compares; there is no combined
code, which would have halved that to a birthday search.) So the two are
offered side by side as equal. What makes either worthless is the same in
both: scanning a QR that came as a picture in a message, or "comparing" words
that were sent along with the code. The screens say this in one sentence
each, and the record of a person keeps which way was used and when.

A computer has no camera: it shows its QR for a phone to scan, takes a code
as pasted text or a file, and compares words. A phone does all of it.

A person can be added without either step ("not checked"). eusafe then says
so on everything shared with them, in plain words, and offers the check.
Sharing with an unchecked person is allowed (never forced), and is exactly
as safe as the way the code came.

The other direction needs no second exchange: a collection names its owner's
keys in a way that cannot be changed (its id is a hash of them), so when one
arrives Ben's eusafe shows whose it is: a person he has checked, by name; or
"someone not among your people", with their 10 words to compare first.
Nothing shared WITH a person joins their lists until they accept it.

#### Who may do what in a collection

- **The owner** (who made it) adds and removes members and renames it. Only
  the owner: one authority, so two people's changes can never pull a
  collection's membership apart (§5: "only the room's host rotates").
- **Every member** reads everything in it, history included, and adds,
  edits, deletes and restores entries. A member cannot write as another:
  every line carries its writer's signature and is refused without it.
- **A new member reads everything**, also what was written before they
  came, and every earlier version. The screen says so before the yes. (An
  entry moved in from a vault brings only what it holds now, not its
  earlier passwords.)
- **Removing a member makes a new key** for everything written after, which
  they are not handed. **They keep what they already saw**: it was on their
  device, readable, and nothing can take that back. The screen says exactly
  this and adds what follows from it: change the passwords that matter.
- **A removed member's later writes are refused.** They still hold the old
  keys, so they could seal a line that looks like one from before. The
  owner's removal therefore names, per device of theirs, the last line the
  owner had seen from it; every line of theirs links to the one before, and
  only lines on that chain count. A line they date into the past still fails.
- The owner's two devices changing members at the same moment give two key
  lines with the same parent. Nothing is lost (every key in either is still
  held by whoever was handed it); the next time one of the owner's devices
  sees both it writes one line over both: removed by either is removed,
  added by either is added.
- A member can **leave**: their eusafe stops showing and writing it. It
  cannot un-know what it read; only the owner's removal stops later writes
  from reaching them.

Not in a shared entry, on purpose, for now: files kept with it and passkeys.
Moving such an entry into a collection is refused in words until they are
taken off (they stay in the vault's history). A passkey handed to another
person is a different promise from a password and needs its own thought.

#### A single entry: it moves

"Share…" on an entry makes a collection of one, named after it, and **moves**
the entry there: the shared one is the entry from then on (it stays in the
lists, marked with who it is shared with, and fills as before), and the
vault's own copy goes to Deleted, where its history stays and from where it
can be put back. Two copies that drift apart (the password changed in one
and not the other) are worse than one that moved; 1Password and Bitwarden
move for the same reason. "Stop sharing" on it moves it back to the vault
and removes every member; they keep what they saw.

#### Carrying: eusync is the one plain way

**What existed before this stage.** The vault had one way out of the device:
"the backup folder", a folder the person picks, into which eusafe writes its
sealed files, and which some other program (eusync's record folder, Drive,
Nextcloud, a USB stick) may or may not carry. Separately, Protect's sealed
BACKUPS of other apps could go to eusafe's carry folder, which eusync takes
to the person's other devices (`eusuite/eulock/backups`). So with eusync
installed a person met two things that sounded like syncing, and the vault
itself was the one eusync did not carry (eusync's own list said "not yet").

**Since 2026-12-20 eusafe asks eusync, and says only what eusync answers.**
Before, "Keep it with eusync" wrote the files and said they were kept, while
eusync took them at its next Full check and never at a Quick sync. Now
every Quick sync carries the vault both ways (docs/EUSUITE.md §2), and
"Keep it with eusync" / "Bring it with eusync" ask eusync for exactly that at
once (the op `vault`, eu-common `VaultCarry`; `LockPlatform.eusyncVault`).
`standingOf` (EusyncStanding.kt) is the one place that turns the answer into
words: asking, taking it now, Sent (when), could not (why), waiting. "Sent" is
said only when eusync says the files as they stand are in the record's folder.
While the vault is open eusafe looks every 3 s whether files of the person's
other devices have come (`lookForNews`), so a Quick sync shows without
reopening. A change saved here is NOT sent by itself: whoever syncs by hand
chose that; home says "Waiting for eusync to take it". Walked whole, computer
to an empty phone and back, by `VaultOnItsWayTest` (a folder stands in for
Drive).

**Now.** Where eusync is on the device (the phone: installed; the computer: set up,
its `~/.config/eusync` is there), the page has one
button: **Keep it with eusync**. eusafe then writes its sealed files into
its own carry folder (`…/eusafe/carry/vault`), and eusync carries that
between the person's devices at `eusuite/eulock/vault` beside their record,
as it carries the backups. No folder is chosen. On a new device:
"Bring it with eusync", then the 24 words.

The folder a person chooses is still there, **under "More"**, as "A folder
you choose instead": for people without eusync, a USB stick, another sync
program. The two are one setting with two values, never both: eusafe keeps
its copy in ONE place, and the page says which. Where eusync is not
installed the page is as it was (the folder is the plain way there), with no
mention of eusync beyond one line. eusync is never asked for and nothing
nags.

What did not change: **eusafe has no internet and no new permission.** It
writes files in its own storage; eusync reads them (on the phone over the
family door that already serves the backups, which answers eusync alone).
**eusync never holds a key**: every byte it is given is a sealed line or a
sealed piece of a file.

A file handed through the phone's family door may be 512 KB at most, so in
the carry folder a device's lines are cut into files of at most 256 KiB
(only the last one grows) and a kept file into pieces of 256 KiB. That is
the carry folder's shape only; a folder the person chooses is as before.

**Shared collections ride the same way.** A collection's files live in the
vault's folder (`shared/<id>/`), so a person's own devices get them with the
vault, by eusync or by the chosen folder. **Between two people:**

- **Both have eusync and a shared room between them** (DESIGNED, NOT BUILT:
  see "As built" below; today it goes as a file): the owner (or any
  member) picks that room on the collection's page, and each side's eusync
  carries the collection's sealed files through that room's own place
  (`eusuite/eulock/<id>/` there), the way it already carries the room.
  Everyone in that room's storage can fetch those files; they are sealed and
  only the collection's members can open them.
- **Otherwise: a file.** "Save it as a file to hand over" writes every sealed line of
  the collection into one `.eushare` file, to be sent by any means; the
  other eusafe takes it in ("Take in a file someone gave you"), and hands its own
  changes back the same way. Taking the same file in twice changes nothing.

**One format for both**: the file IS the lines eusync would have carried.

#### Someone without eusafe: a sealed page

One file, `<name>.html`, that holds a sealed copy of the entries chosen and
the few lines of script that open it. It makes **no request of any kind**:
no link, no picture, no font, no script from elsewhere; its own
Content-Security-Policy forbids the browser to fetch anything even if the
page wanted to. It is opened with a **code that eusafe makes: 12 words**
(128 random bits), to be said by another way than the file went.

- *Why a made code and not a passphrase of the person's choosing.* A browser
  has no Argon2id. The honest choices were PBKDF2 at a high count (weak
  against a graphics card, and a person's passphrase is what falls) or a code
  long enough to need no stretching at all. 128 random bits cannot be
  guessed, so the key is one HKDF of the code and the file's salt. The cost
  is that the code is 12 words to say and cannot be chosen.
- It is a **copy as of that moment**, not live. Changing the entry later
  changes nothing in a file already sent.
- It holds **nothing of the vault**: not its key, not its key id, not the
  sharing keys; only the chosen entries' fields.
- **"Opens until" is advisory.** The page declines to open after that day,
  and says so. Whoever keeps the file and the code can set their clock back
  or read the format (it is written down). A file cannot expire; eusafe does
  not pretend it does.
- **A file is also a program.** Whoever can alter the file on its way can
  make it do something else with the code typed into it (send it somewhere,
  if the reader is online). The tag makes a changed SEALED part fail to
  open; nothing can protect the script around it. So: the page tells the
  reader it works with the network off, and the sender is told to send the
  file one way and the code another.
- Taken back it cannot be. Said before it is made.

#### Threats, plainly

| Who | Can | Cannot |
|---|---|---|
| **eusync, the storage it carries to (Drive, a WebDAV server), anyone who gets those files** | see that an eusafe vault and collections exist; the vault's key id and each collection's id; how many devices write and how much, and when; for a collection, how many people each key was handed to and when that changed (not who); sizes of lines; delete or hold back files, or put old ones back | read a title, a name, a secret, a member's name or key; tell whether a given person is a member (the mark on each handed key is made from the shared secret, not from the public key); make or change a line or a key line |
| **Someone between two people at the first trust** | pass their own code if the people skip the check, or "check" over the same way the code came | pass either check done as written: both rest on the hash of the keys |
| **A member** | read everything in the collection and its history; write, delete, restore; write a time in the future so their version stays newest (the history keeps what was there, and every version names its writer); copy everything out | write as another member; add or remove members; read anything outside the collection; change what an earlier line said |
| **A removed member** | keep and use everything they saw; if they still receive the files, see that lines are being added, and read those a slow device still seals under the old key until it learns of the new one | read what is sealed under the new key; have any line written after the removal accepted, however it is dated |
| **The owner** | everything a member can; add and remove members; rename | read a member's vault; write as a member |
| **Whoever holds an outsider's file** | try codes: 2^128 | open it |
| **Whoever holds the file and the code** | read that copy, for ever | anything else |
| **Whoever can alter an outsider's file on its way** | change what the page does with the code typed in | make a changed sealed part open |
| **Someone with a person's 24 words** | everything that person can, in every collection they are in, past and (until removed) future, and sign as them | |

#### Who learns what

| | learns | never learns |
|---|---|---|
| **eusync** (and the storage) | the table's first row | any content; any key |
| **A member's eusafe** | the collection's name, every member's name (as that member gave it) and public keys, every entry and version, who wrote each | another member's vault, words, or other collections |
| **The owner's eusafe** | as a member, and which devices of each member have written | |
| **A person who was sent a code** | the sender's two public keys and the name they chose | anything else |
| **The reader of an outsider's file** | the entries chosen, the sender's name if they gave one, when it was made | that eusafe has a vault key at all |

#### What stays weak, said now

1. A collection's key is on every member's device; **one careless member is
   everyone's leak**.
2. **Removal does not reach back.** And between the removal and a slow
   device learning of it, that device still seals under the old key.
3. **Nothing says "this is all of it"** (as for the vault, EUSAFE_FORMAT
   §13): whoever carries the files can hold back the newest, including a
   removal. A device that had the removal keeps it; a new one cannot know.
4. **The sharing keys are the words'**: they cannot be changed without a new
   vault, and whoever has the words can sign as the person.
5. **Names are what people call themselves.** The check words, not the name,
   say who a code belongs to.
6. A member can win every edit by dating it ahead.
7. **Owner-only membership**: if the owner loses their vault and words, the
   collection can still be read and written by its members and its
   membership can never change again.
8. The outsider's file: the script can be altered on the way; expiry is
   advisory; 12 words must be said without a slip; it was run by a real
   engine's WebCrypto in the tests and never opened in a browser's window.
9. Lines are not padded (as in the vault), and a key line grows with the
   number of members and of earlier keys.
10. Recover.java checks signatures only on a JDK that has Ed25519 (15 or
    later); on an older one it opens everything and says in words that the
    writers were not checked.

Two more, of the sealed backups (EUSAFE_PROTECT.md §5) and not of sharing,
written here on 2026-12-25 because the sixth reader looked for them in this
list and did not find them (§14.48, 7). Neither is changed:

11. **A sealed backup's pieces show their size after compression.** Each
    piece is deflated where that helps and then sealed, and nothing pads
    it. Whoever holds the backup folder (the sync service, the picked
    folder's owner) sees every piece's length to the byte: how well each
    stretch of an app's data compresses, so text from pictures, and
    roughly how much changed between two versions. Not one byte of it.
12. **Pieces are shared between versions, and that shows.** A piece is
    named by a keyed id of its content and stored once, so the holder
    sees which pieces a new version made and which it took over from an
    older one: how much of an app's data stayed the same from day to
    day, and where in it the changes fell. They cannot tell what a piece
    holds, nor match a piece to one of another person's vault (the id's
    key is the words').

#### As built, 2026-12-15

**Departures from the direction given, and why.**

- **The person's keys are derived from the 24 words, not made at random and
  sealed in the vault.** Two devices that both opened Sharing before they
  had synced would each have made a pair, and one person would have had two
  identities; and Recover.java then needs no line to have survived to open a
  collection. The cost is weakness 4 above.
- **Only the owner adds and removes.** "Members add/edit" was built as: every
  member adds, edits and deletes ENTRIES; membership is the owner's. A
  collection any member could add to has no one who can remove.
- **"Share" moves the entry** into a collection of one; it is not a second
  copy that then drifts.
- **Files and passkeys are not shared.** An entry that has them is refused, in
  words, until they are taken off.
- **A per-collection signature on the outside of every key line** (not in the
  direction): found while writing the hostile tests. Without it, one line of
  junk put where the files are made every member's eusafe say "you were
  removed".
- **Between two people through an eusync room: not built in the first
  round; built in the second (below).** A person's OWN devices get their
  collections with the vault, by eusync.

**Where it is.** `eusafe-core`: `Sharing.kt` (the keys, the code, key and
entry lines, the reader), `ShareBook.kt` (a device's collections, in step
with its folders), `Outsider.kt` and `outsider.html`, `CarryFolder.kt`;
`Vault.kt` holds the session's calls. `eusafe-ui`: `ShareScreens.kt` (Sharing,
Add a person, a person, a collection, Share on an entry, a sealed page);
`Setup.kt` and `Settings.kt` for "Keep it with eusync". Hosts:
`openFolder("eusync:")` on both; the phone's `CarryWants` keeps the family
door open while Protect's backups or the vault want carrying, and its chosen
(SAF) folder holds collections too. eusync: carry mode joins two copies of a
`.eulock` or `.eushare` file line by line and keeps an emptied piece empty
(`MirrorSync.selfResolve`); its list of what travels names the vault.
`Recover.java` opens every collection the words were handed a key of, says
which it cannot, checks signatures on Java 15 or newer and says so on an
older one, and reads a vault from the carry folder as it lies.

**What ran** (all on this computer, temp folders, no network, no window):
`:eu-common:test` 244, `:eusafe-core:test` 353 (26 of them new: `ShareTest` 14,
`ShareVectorsTest` 3, `OutsiderTest` 4, `CarryFolderTest` 3, two in
`RecoverToolTest`), `:eusafe-desktop:test` 107 with 3 skipped (the three that
were skipped before this stage; `ShareFlowTest` 3 new), `:eusync-core:test`
273 (one new, in `SuitePassTest`), `:eusync-desktop:test` 24,
`:eusync:testDebugUnitTest` 6; none failed. The hostile cases are in
`ShareTest`: a reader with the files and no key, a stranger's and a member's
forged lines, a removed member's later lines and a member added again, lines
in any order and an old folder put back, two devices each with edits at the
same moment, the owner's two devices changing members apart, every character
of every line changed (896 changed lines, none taken), a kill at every write,
and 25 seeded runs that must end alike. The fixtures of `fixtures/sharing/`
were written by Python from EUSAFE_FORMAT.md alone. The sealed page's own
script was run by node 22's WebCrypto (3 opened, 4 refused).

**Compiled only, never run:** the phone (`:eusafe:compileDebugKotlin`): the
carry folder behind the family door, `CarryWants`, collections in a chosen
(SAF) folder, the scanner on Add a person, every screen on a phone.

**Never seen by a person:** every page of this section. They were composed
and drawn off screen in the tests, which shows that they do not crash and
what the model then holds, not how they read or look. No eusync run has
carried a real vault: the tests stand in for it with a memory endpoint
(eusync-core) and with two folders (eusafe-core, eusafe-desktop).

**Not checked at all:** Recover.java on Java 11 to 14 (no such Java on this
computer: the "not checked" path was read, not run); the sealed page in a
browser's window (its own script was run by node's WebCrypto); a vault line
over 512 KB through the phone's door (the core has `CarryFolder.longestLine`
for the warning; no page shows it yet).

#### Second round, 2026-12-15: Jim's three answers

**1. Move or copy: it stays a move, and nothing reads as lost.** His words:
"maybe copy? if they can stay linked? or just move if simpler. just make it
simple and intuitive to end users not like cant find things or multiple
records can begin to conflict". Two records that stay linked are two things
that can differ; one record cannot. So Share still moves the entry, and what
changed is everything that made the move look like a loss:

- The shared entry is in the list of everything, in search, among the
  favourites and tags it had, and wherever logins are offered (the
  browser's filling and the phone's autofill read `VaultState.logins`, which
  holds shared entries like any other). Its row carries a small Share mark
  and "Shared with …".
- The vault's old line no longer shows under Deleted. It is the shared
  entry's earlier history, and the entry's page has it folded as "Before it
  was shared". (How: EUSAFE_FORMAT §19.9, one key on the ending line.)
- Deleted in the collection, it is one row under Deleted, not two.
- "Stop sharing", or taking one entry back, puts it where it was: the same
  entry of the vault, its history going on, with whatever the others changed
  while it was shared.
- When the collection is left instead, the old line shows under Deleted
  again, so nothing is out of reach.

Checked surface by surface: the home list and search (`kept`), filling
(`logins`: `Matching`, the bridge, the phone's fill service) and Deleted
(`binShown`) are covered by `ShareTest`. The Sites page lists sites'
settings, not entries, so it has nothing to show. Recover.java prints the
ended line under its deleted entries with its history, and the shared entry
under its collection: true, and not prettier.

**2. A switch "Members can add and remove people": designed, and NOT built.
The collection stays owner-only.** His words: owner-only is "fine", and "as
a switch would be coolest if possible". What it would take, and where it
stops being sound enough to ship today:

- *Who signs.* Today a key line (the members, the new key) is valid only
  when signed by the owner, and by a per-collection key that only members
  hold, on the outside. With the switch on, a member's key line would have
  to count. Then who is a member is no longer what the owner's newest line
  says; it is what comes out of every signed membership line by anyone who
  was a member when they signed, in an order all readers compute alike.
- *What a member could do.* Add anyone; remove anyone but the owner,
  including the person who added them and every other member at once. The
  owner cannot be removed and alone turns the switch (both sound: lines by
  the owner's key outrank).
- *Two removals at the same moment* converge if removal wins over a
  concurrent add and every line names the lines it saw: both are removed.
  That part is sound.
- *The member using the switch from before it was turned off* is the first
  hole. "Before" is not a time; it is "did not descend from the owner's
  off line". A member holding the files can always write a line that does
  not descend from it. The rule that repairs this is that a member's
  membership line counts only once an owner's line has countersigned it
  (named it as seen). That is sound, and it means every add and removal by
  a member waits for one of the owner's devices to sync: a switch whose
  effect is "members propose, the owner's device confirms by itself".
- *A removed member replaying an add* is the second. Removed, they still
  hold the per-collection outside key of every generation they were handed,
  and the entry key. They cannot add after the removal (their line does not
  descend from an owner line that still counts them), but with member-made
  key lines there are key generations the owner never made, and a removed
  member can mint more of them from any point where they still were a
  member. Until an owner line arrives that names which of those count,
  readers who followed the minted line seal new entries to a key the
  removed member holds. With owner-only, that window does not exist: no
  member can make a generation.

So the honest version is "members propose, the owner's eusafe confirms the
next time it syncs", with entries written in between still sealed under the
owner's last generation. That is buildable, and it is a rewrite of the
reader's membership rule (the part with 896 tamper cases against it) for a
switch whose plain-words promise ("members can remove people") would be
false until the owner's device has been online. It was not started rather
than ship a version in which a removed person can keep reading new
passwords for as long as the owner's device is off. A smaller thing that
gives most of it with none of the risk: a member's "Ask the owner to add …"
that sends the owner a line they confirm by hand. Not built either; one
word from Jim picks.

**3. Between two people through eusync: built** (EUSAFE_FORMAT §21.1). His
words: "yes for sure for sure thats core to the principle of simple …
thats part of eusync duty". eumeter's shared rooms are already a folder two
people's eusync both carry, so that is what carries: beside a room's own
files, eusync takes the sealed collections eusafe set down for that room to
the room's storage, and brings the other person's back. eusync holds no key
and opens nothing; eusafe touches files in its own storage and nothing else.

*What the first connection needs.* Both people have eusync, and one shared
room between them that has storage of its own (made once in eusync, as for
eumeter; a room kept inside one person's record is not offered, because the
other person's eusync does not carry that record). Then:

1. Each adds the other in eusafe (code or scan, and the ten words). This is
   the trust step and cannot be less.
2. The one who shares opens that person's page and, under "Through eusync",
   chooses the room. Once per person, not per collection.
3. Share. From then on every collection with that person, and every change
   on either side, arrives the next time eusync has synced on both sides.

The one who receives sets nothing up: a collection that arrives through a
room and that their words open is answered through the same room. Step 2
exists because eusafe may not guess which room a person is in: eusync tells
eusafe each room's name and nothing of who is in it, and a room can hold
people the collection is not for. Those people's devices carry the sealed
lines too and cannot open them; their eusafe leaves them where they lie.
The hand-over file is still there, under More on the collection's page once
a room carries it, and in the open when none does.

*Where it is.* eusync-core `PeoplePass.kt`; desktop `Main.syncPeople` (after
a room's own pass, never on a hand-asked quick sync), `DeskSuite.eusafe`;
phone `RoomSync.syncPeople`, called by `EusyncWorker`, through eusafe's
family door (`SeamCarryPort.eusafe`). eusafe-core `VaultSession.roomsDir`,
`rooms`, `setRoom`, `roomsCarrying`; `Shares.opens`. The phone's door:
`CarryWants.PEOPLE` opens it to `with/` alone (`EuCarry.setOnly`, new in
eu-seam); backups and a vault copy whose own switches are off stay unseen
behind it. (Second round: opened as soon as a person was kept. Third round,
below: only after the person has said yes.)

*Weak points.* (a) eusync's key for a room must be the same on both sides;
it is the storage folder's id on Drive, and for WebDAV the room's address as
each person typed it, so two spellings of one address would make two tags
and nothing would arrive (not handled; not tested against a real server).
(b) Everyone in the room, and its storage, learn that these two share
something, how many collections, and when they change. (c) Nothing is ever
deleted from a room's storage. (d) It is as slow as eusync's passes: not on
a quick sync, so minutes to an hour, not seconds. (e) On the phone, every
line passes the 512 KB door in pieces of 256 KiB; a single line over 512 KB
does not pass.

#### Third round, 2026-12-15: his answers to the three questions

**Membership: "good as is".** Owner-only stays; the design above is kept as
a note and nothing is built.

**The door for `with/` opens only after a yes.** His words: "a switch or at
least just notif prompt to confirm yes i understand is good, thats easiest
just make sure people are informed". This replaces the second round's rule
(open as soon as a person is kept). When there is a person to share with
and eusync is on the device, the sharing page that is open asks once, in a
dialog of eusafe's own (eusafe shows no notification): "Let eusync carry
what you share?", with what it means (eusync carries it locked so offers
and changes arrive by themselves; eusync and the room's storage see that
something is shared and when, never what) and that sharing works by file
without it. Yes / Not now; both are remembered on that device. Under
Sharing, "Through eusync" is the same choice as a switch, with one line of
why when it is off. Until yes, on both hosts: eusafe reads and writes
nothing under `with/`; on the phone the family door is not opened for it
(`CarryWants.PEOPLE`, said and not guessed); on a computer eusync looks for
`carry/with/.on`, which eusafe writes on yes and takes away on no, and
without it names no room there and runs no pass (`DeskSuite.eusafe`).
Turned off later: said in words; what eusync already carried stays where it
is, locked; nothing more is set down, and collections go as a file again.
The answer is per device (it is that device's door).

**The room is proposed, never picked in silence.** His words: "confirm if
that room or new room is best, but usually will be that but give users the
freedom". Sharing with a person who was never asked (Share on an entry, Add
on a collection) first asks, once per person: with exactly one room, "Carry
it to <them> through <room>?" with that room as the main button; with
several, the list (never by name: the room last chosen for someone first,
then in the order eusync named them on this device); always "A new room for
this (made in eusync)" with one line of how, which also brings eusync to
the front on the phone, and "Hand it over as a file instead". A room or "as
a file" is remembered on the person (the `Room` field: a tag, or `file`)
and is changed on their page as before; "a new room" settles nothing, so it
is asked again. Only asked where eusync carries what is shared.

Not done: on a computer "A new room" does not open eusync (eusafe starts no
other program there; the line says what to do). The two dialogs were drawn
off screen where a test could reach them and pressed by no one: the tests
drive the model calls the buttons make.

**Small things.** The vault folder's README names `shared/`. The Recovery
page warns when a line of a vault kept with eusync is too long for a phone's
door.


### 14.12 The first fresh-reader pass, 2026-12-15

Somebody who had not written any of eusafe read it as of `ce6009b8` and
listed what a person in a shared collection, a hostile page, a program
holding the browser's token, or a file could do. Each finding below was
first confirmed by reading and by a test that failed because of it, then
the CLASS was closed (every reader of that kind, not the one named), and the
test passes. Where a finding was not as stated, that is said. The bytes and
rules that changed are in docs/EUSAFE_FORMAT.md (§9, §10, §11, §14, §18.3,
§19.4, §19.5).

**1. A member of a collection could write the vault owner's own records
(high). Confirmed.** A collection's lines were read into the same list as
the vault's own, and nothing that read eusafe's own records (the people and
whether they are checked, what the vault says of each collection, a site's
password settings and held password, the breach answers, passkeys, files)
asked whether an entry was the vault's own. A member could write a line
with `kind: person` and `Checked: words …` (a checked person the owner never
met, or themselves under another name), `share-<id>` with `State: joined`
(answering for the owner about another collection), `site-…` or a held
password for a site, the breach answers, or a login whose line carried a
passkey or a file. One sub-claim was false: a shared line with the SAME id
as a vault entry never stood in front of it (`readLocal` already let the
vault win); what did work was any id the vault had not used.
*Fix, three layers.* (a) The reader refuses: a collection may hold only
entries with an id of 32 lower-case hex characters and none of eusafe's own
kinds (`person`, `share`, `site`, `breach`, a held password); such a line is
counted and said ("not an entry a collection may hold"), `Sharing.mayBeShared`.
(b) The vault reads its own records only from its own lines: `VaultState.own`,
and `people`, `shareState`, `sites`, `made`, `Breach.Stored`, `SiteMemory`,
`Passkeys.home` and the session's writers go through it. (c) A shared entry
brings no passkey and no file whatever its line says (`EntryHistory.passkeySet`
and `fileSet` are empty for it). *Tests:* `FreshReaderTest` (the six
`aMember…`/`aShared…` tests; five failed before).
`recovery/Recover.java` prints the vault's own lines and each collection
apart, and takes no trust from either: unchanged.

**2. A member could collect the owner's real password through "Update …?"
(high). Confirmed.** A sign-in was matched against every login for the
site, shared ones included, and the bar named only a title: a member who
put a login for `bank.example` with the owner's user name into a collection
got "Update the password of "Bank"?" shown to the owner, and one click sent
the owner's real password into the shared entry.
*Fix.* What is typed on a page never goes into a shared entry unless the
person says so knowingly (`Made.onSubmit`, `Made.save(intoShared)`,
`Made.keep`). The person's own login for the site and name always wins. If
only a shared one matches, the answer is `Submit.Shared`: the bar (desktop)
and the sheet (phone) say that the entry is shared and WITH WHOM, the first
button is "Save as my own", and "Update the shared one" is the second. The
bridge says it (`check` answers `shared`, `with`, `id`; `save` takes
`shared` back), every list row of a shared login says "shared with …" on
both hosts, and the offer to save a made password never names a shared
login. *Tests:* `FreshReaderTest.aSignInIsNeverSavedIntoASharedEntryWithoutBeingAsked`,
`…herOwnLoginWinsOverASharedOneOfTheSameSiteAndName` (both failed before).
The bridge's and the bars' part is compiled and read, not driven by a test.

**3. The phone took the site from any frame and filled every frame's boxes
(high). Confirmed.** `FormParser` kept the LAST web domain in the tree as
"the site" and collected the login boxes of all frames into one fill: an
advertiser's frame could name the site, or receive a password meant for the
page around it. *Fix* (`LoginRules`, on plain values): every box belongs to
the page or frame nearest around it; ONE place is filled (the one the
person's box is in; with none in focus the only one, else the page itself,
never a frame); logins are matched against that place's own address with
its scheme; a frame of another site than its page is said on the sheet and
asked about before any fill ("Fill into this part of the page?", the safe
answer prominent). *Tests:* `LoginRulesTest` (7 of its 8 frame tests failed on the old rule,
transplanted unchanged into `LoginRules.pick` to prove it).

**4. Desktop: the frame that got the login was not tied to the address the
list was made for (medium). Confirmed, narrower than stated.** With a frame
in hand the actor dies with its document, so a navigated frame got nothing.
The hole was the other path: a list made for the tab's address (no login
box on the page) was filled into "whichever frame has a login box now",
which a page can add, from another site, while the list is open.
*Fix* (`EulockFill.targetFor`): at the moment of sending, the frame's own
principal must be of the origin (scheme, host, port) the list was made for,
for a login, a made password and "Fill again" alike; otherwise nothing is
filled and the list says why. A list for a frame of another site names it
("a frame in …"). *Test:* `eulock_fill_test.py`, the `frames` case (a page
that puts another site's login form into a frame under the open list; the
control is a frame of its own site, which is filled).

**5. A paired program could read every login (medium). Confirmed.**
`search` with an empty question listed everything, and `secret` with
`"elsewhere": true` returned any password on the browser's word.
*Fix.* A login that is not saved for the asking site, or is saved for https
and asked for on http, goes out only on the person's yes IN EUSAFE'S OWN
WINDOW, which names the entry, what it is saved for and the asking site
(`LockModel.FillAsk`, `FillAskDialog`); the browser's `remember` is not
read, the tick is in eusafe's window. A matching fill stays one click.
`search` needs two characters, answers eight rows and sixty times a minute.
More than twelve different logins in five minutes: each further one is
asked about in eusafe's window too (the browser alone says which site it is
on, so this bound is what stands against a program naming each login's own
site). The question "Let … fill your logins?" now shows which program is at
the other end of the socket as the kernel says it (file and process number,
read with `ss`), and says that the name is only what the program calls
itself. *Tests:* `BridgeHostileTest.aLoginOfAnotherSiteIsGivenOnlyOnAYesInEusafesOwnWindow`,
`…searchingAndReadingManyLoginsAreBounded`, `…theQuestionToAllowABrowserSaysWhichProgramIsAsking`;
the old test that pinned "an allowed browser is believed" is gone.
What is NOT closed, by the model: a program running as the person that
holds the browser's token can still ask for a login of a site by naming
that site, up to the bound; and any program running as the person can read
the browser's profile. The pairing question cannot tell eubrowser from
another program started from eubrowser's own file.

**6. Matching ignored the scheme and used a hand list (medium/low).
Confirmed.** *Fix:* the Public Suffix List eusafe already carried for
passkeys decides every site match (`Matching.sameSite`); a parent and its
subdomain match only inside one registrable domain; a login saved for https
is not offered on http (the other way round is; only through finding 5's
question); the logins saved for exactly this host come first, the person's
own before shared ones. *Tests:* `FreshReaderTest.aLoginSavedForHttpsIsNotOfferedOnHttp`,
`…sitesAreToldApartByThePublicSuffixListEusafeCarries`, `MatchingHardTest`
(its oracle is now the list). Limits kept and pinned: every port is one
site; a host that lends out subdomains and is not on the list
(`wordpress.com`) is one site; two sibling subdomains still do not match
each other (stricter than "same registrable domain").

**7. A file named eusafe's own records and was believed (medium/low).
Confirmed.** An "eusafe export" could carry `person` entries marked checked,
`share-…` entries saying joined, and the breach answers. *Fix*
(`VaultSession.screened`): a file brings entries, never trust. A person is
taken only as the person their keys are and arrives NOT checked (one this
vault already keeps is left exactly as this vault has them, so the owner's
own export back into their own vault changes nothing); what a file says of a
collection or of the breach check is not taken; the look before the yes
says each of these in words, and marks an item that would go over an entry
of the person's own that no import brought. *Tests:*
`FreshReaderTest.anExportBroughtIn…`, `…herOwnExportBroughtBack…`.

**8. Lower.** (a) *A vault line's associated data is only `EL1 <keyId>`.*
Not changed: it is the format. Stated in docs/EUSAFE_FORMAT.md §14 item 15
with what a chained form would cost. (b) *Quick unlock on a computer takes 8
characters, the phone's PIN 6.* Documented there (item 16); the two are not
the same thing (the phone's is held by the keystore and counted). (c) *The
phone believed a browser by its package name.* Confirmed. Now by name AND
signing certificate, the passkey path's check (`Browsers.believed`,
`assets/passkey_browsers.json`, the family's browser by eusafe's own
certificate). An app under a browser's name, and a browser that is not on
that list, is an app: matched by its app id, "Another login" still there,
and the sheet says why. `LoginRulesTest.anAppWithABrowsersName…`. (d) *What a
room carried for eusafe was unbounded.* Confirmed. `PeoplePass` now brings
in at most 256 collections a room, 256 files a collection, 8 MB a file and
32 MB of new files a collection a pass; the rest stays where it is, nothing
is deleted, and the room's history says so. `SuitePassTest.whatARoomBringsInForEusafeIsBounded`.

**Suspected, looked at.** *The fill suggestion's intent is mutable and its
extras named the site.* Android keeps the creator's extras when it fills an
intent in, and only the system sends this one, so no way to change them was
found; all the same nothing the sheet decides by is read from the intent any
more: it carries a number, and the boxes and the site stay in eusafe's own
process (`FillStash`, as `SaveStash` always did). If eusafe was closed
meanwhile the sheet says so and nothing is offered. *Opening a file kept
with an entry.* The desktop's opener runs a `.desktop` file or a script on
some desktops. `OpenedFiles.runs` now refuses anything that is a program or
a launcher by its name or its first bytes, in words, before any opener is
started; "Save a copy" is unchanged. `OpenedFilesTest`.

**What a person will notice.** On a computer, picking a login that is not
saved for the page is confirmed in eusafe's window instead of the browser's.
A login saved for https is no longer offered on the same site's http page.
On the phone, browsers other than Chrome, Firefox and eubrowser are no
longer believed for which page asks: there the login is picked under
"Another login", with a line that says why. A person brought in by a file
must be checked again.

### 14.13 Cards and identities read by a fresh reader, 2026-12-15

Somebody who had not written it read how eusafe fills and saves payment
cards and identities (§14.7) as of `7ede6aaa`, as a hostile page, a person
in a shared collection and a program holding the browser's token would. Each
finding was confirmed by reading; the fix closes the kind of thing, not the
one case. "fill test" below is `eubrowser/desktop/tests/eulock_fill_test.py`
(headless, a copy of the engine, pages of its own, a stand-in eusafe). The
requests that changed are in docs/EUSAFE_FORMAT.md §10.

**1. What was typed went into a SHARED identity or card (high). Confirmed.**
The same hole §14.12 closed for logins was open here. *Fix* (`Forms.check`,
`Forms.save`): the person's own entry always wins; where only a shared one
matches, the answer is `Check.Shared`, the bar and the phone's sheet say
with whom, "Save as my own" is first and "Update the shared one" second; a
save into a shared entry is refused unless that entry was named as shared.
Every row of a list says "shared with …". *Tests:*
`FreshReaderTest.whatIsTypedOnAPageNeverGoesIntoASharedCard…`,
`…aSharedIdentityOfHerNameIsNotUpdated…`, BridgeTest, fill test.

**2. The list changed under the pointer (high). Confirmed.** A page could
move the focus by script from a name box to a card box while the list was
open, so that a click meant for an identity picked a card; login rows took a
click at once. *Fix:* one press or key of the person's brings one list. If
the focus goes to another box, frame or kind without one, the list closes
and none comes until the next press; every list, login rows included, takes
no click for its first half second. *Test:* fill test (`/mixed`, early
clicks).

**3. Fields nobody can see were filled (high). Confirmed,** for a cover
that lets the pointer through, a box under the form's ground, one scrolled
away in a box of no height, an opaque label laid over, filters, masks, clear
or ground-coloured ink, and anything below the part of the page in view.
*Fix, two layers.* (a) `seen()` looks at everything drawn at the box's
middle and a second point, also below the fold and through what ignores the
pointer: the first thing that is not clear must be the box itself. (b) A
page can always win that race (show the box, be looked at, hide it), so **a
pick now fills only the group the person is in**: the name; phone and email;
the address; a card. What else the form asks for is named in the list, and
one tick ("Also fill: …") fills that too; the tick holds for that site, for
what the form asked then, until eubrowser is closed. *What (a) still cannot
tell:* a box 30% faded; a font that draws nothing; a box hidden the moment
after it was looked at; words laid over a box in the manner of a floating
label. *Test:* fill test: nine such shapes get nothing and are not asked
for, ten ordinary shapes are all filled.

**4. A CVV box that hides what is typed made a checkout a login (high).
Confirmed on both hosts.** The card number would have been saved as a user
name and the code as its password, and a site's password typed into the CVV
box. *Fix:* which boxes are a card's is decided first (`Forms.isCard` in
eubrowser, `FormRules.name` and `LoginRules.Box.other` on the phone), and
such a box is never a user name, a password or a one-time code in any path.
*Tests:* fill test (`/cardpw`), `ClassifierTest.aCardsCodeThatHides…`.

**5. The phone gave a card over http to a browser it does not believe
(high). Confirmed.** *Fix:* https is needed wherever a box has a web origin
or the app is a browser by its name, believed or not, any app's web view
included; the site such an app names is shown as its claim, with the warning
§14.12 wrote. *Test:* `ClassifierTest.aCardWantsHttpsWherever…`.

**6. Any paired program could read every card with its code (high).
Confirmed.** *Fix, and the choice made.* Identities count with logins: 12
different in 5 minutes, then each further one is asked about in eusafe's own
window. A card: its **security code** is asked about in eusafe's own window,
which names the card and the site, **once for that card on that site, good
for ten minutes**; and **any card other than those already given since
eusafe started** is asked about, code or no code. The first card without
its code goes at the pick. Why this: a code that went out without a question
is the whole card, and the question answers in one click in a checkout that
already takes a minute; asked at each fill it would be clicked away, and
asked only at the second card it would leave the first card, the one most
people have, wide open. "Fill without the code" is a third answer there.
*Left:* such a program can still have one card's number and expiry.
*Tests:* `BridgeTest.aCardsCodeAndASecondCard…`, `…manyIdentities…`.

**7. Medium, all confirmed.**
- *Bringing eubrowser's saved addresses over wrote over identities.* A save
  that names no entry only ever adds.
  `FormsTest.aSaveWithoutATargetNeverWrites…`.
- *A save said while locked became an update later, unseen.* Nothing of a
  form is kept for later. The bar says eusafe is locked; its yes opens
  eusafe and then says what would change, and asks, if anything would.
- *Values the page supplied could overwrite a good entry.* Only what the
  person could see and typed, chose or had filled counts; a value the page
  set in view is named in the bar as not kept. "Update" says each field from
  what to what; where the street or the postcode differs "Save as new" is
  first.
- *Bars took clicks at once.* Half a second, login bars too; "Not now"
  always works.
- *Months counted from 0 picked May for April, and were read back wrong; a
  shop's own number for an option was kept as state "57", country "21".* A
  drop-down is read and set by its words; its value only where the words do
  not say otherwise.
- *Phone: the keyboard's "phone" hint won over the page's `cc-number`.* The
  page's `autocomplete` wins over Android's general hints. (A test pinned the
  opposite; GeckoView sets that hint for every `type=tel` box, card numbers
  included, so it is changed, with the reason beside it.)
- *Phone: the sheet could name one place and fill another.* One focused
  place for the whole screen, for logins and forms alike
  (`ScreenRules.pick`); boxes in a frame of another site bring the same
  question a login does.
- *Phone: next to no look at what is visible, and the sheet did not say what
  is filled.* A box must be shown, 8 by 8 or more, and not faded, with
  everything around it; the sheet says in words what a pick fills.
- *Firefox's form history kept what eusafe filled, in plain text.* Boxes
  eusafe filled (logins and one-time codes too) are left out of it by the
  question Firefox itself asks before it keeps a value; the person's form
  history stays on for what they type. **Session restore is not covered**:
  Firefox gathers it in the engine, with no place to leave one box out short
  of switching it off for everything. It leaves out password boxes and full
  card numbers by itself; an expiry, a phone number or a code in a plain text
  box can be in the profile's session file until the tab is gone.
- *Phone: two street lines glued together in a box of one line.* Joined with
  a comma.

**8. Low, done.** A save that eusafe did not make is said in a bar, with the
reason. Shipping and billing are never mixed on save. `address-line3`, house
number and street-name boxes are filled and read; where the house number
cannot be told from the street the list says so. "YY" gets two figures. A
national number goes beside a country-code box. A last name alone is not a
match for the whole family. A birthday in three boxes. Signs (salted hashes)
are kept in place of card numbers to know a form sent twice; the phone drops
what waits to be saved after two minutes. Filling from an entry counts as
using it. **Firefox's own saving comes back** if eusafe has not answered for
seven days and is not installed, or for thirty in any case.

**9. Suspected, read in GeckoView's source; a device must prove it.**
(a) *A form without a password box does not reach an autofill service from
eubrowser or Firefox on the phone*: GeckoView begins a session only for a
page with a password box. If a device shows the same, cards and addresses
are never offered there, however good the rules are. (b) *Hidden between the
suggestion and the pick:* the sheet looks at the structure Android hands it
at the pick again and fills only what passes both times; whether that
structure is a new one or the first one over again is for a device to show.
(c) *Sandboxed frames:* on a computer a frame is now known by its principal,
not its address, and a sandboxed one gets nothing (fill test, `/boxed`). On
the phone GeckoView says `location.origin`, which is the same for a sandboxed
frame: eusafe cannot tell there.

**10. The clipboard.** On a computer what eusafe copied is cleared when it
locks and when it quits, if the clipboard still holds it, and is marked as a
secret for clipboard managers that honour it (`x-kde-passwordManagerHint`).
Locking also closes questions that stand open. In eubrowser a made password
copied from the list is cleared after eusafe's own time, and at quit. On the
phone it is cleared on lock as far as Android lets an app.

**What a person will notice.** A pick in an address form fills one part of
it, with a tick for the rest. A card's code is confirmed in eusafe's window.
Bars say old and new. A list that was open closes when the page jumps to
another box; a click there brings it back.

**What ran (2026-12-16).** The unit suites of eu-common, eusafe-core,
eusafe-desktop and the phone's `ClassifierTest`; the fill test, 137 checks,
all pass; the same pages with the real eusafe behind them
(`EubrowserEndToEndTest`), where the vault is then read and eusafe's window
is asked for the card's code; the breach, passkey and autofill tests. As a
control the new fill test was run against the layer as it was at
`7ede6aaa`: 30 checks fail there, each of findings 2, 3 and 4 among them.
Found by running and not by reading: the wrap that keeps values out of the
form history did nothing in Firefox 162 (`ownerGlobal` is gone from page
elements; it failed silently, and now says so), and a box named `cardCvc`
was not known as a card's code.

**Never seen on a screen or a device.** The dialogs, list and bars were not
looked at. Nothing of the phone's part was run on a phone: what finding 9
says a device must prove is unproven.

### 14.14 The first run read by a fresh reader, 2026-12-20

A reader who had not written it attacked the new first run (above, "First
run, as decided 2026-12-20"), mostly on two questions: what skipping the
second passphrase prompt gives away, and how long the 24 words stand in
memory. Found, and done:

1. *The words of one vault could be ticked off for another.* "I've written them
   down" said only that some words were; it now names the phrase
   (`wordsWritten(p)`), and a phrase that is not this vault's changes nothing.
2. *The words outlived a lock.* A lock while the vault was being made, or while
   the page was coming up, could leave the copy standing. It is dropped again
   inside the lock's own mutex, and a page that comes up after finds none.
3. *The page kept its own copy.* What is on screen is now handed to the model
   (`onShow`) and wiped with the rest (`dropShown`): page left, lock, window gone.
4. *The bytes the words are made from* were shared with the thread that writes
   the vault. They are copied before it starts, and each copy is wiped by its owner.
5. *No second prompt, only for a vault made just now* (`justMade`), in this run, by this
   person, and for five minutes at most. Every other way to the words still asks.
6. *"Forget this vault" while the words are unwritten and Protect has backups:*
   refused, for those backups open with nothing else.
7. *Words shown as "yours" were never compared with the vault.* The phrase handed
   over is checked against this vault (`opens`) before a page gets it.

**What stays.** Words drawn on a screen are text, and a JVM's text cannot be
wiped, only dropped and collected later: someone who can read eusafe's memory
while or shortly after the page is up can find them. The same person could read
the open vault. And a person at the unlocked machine within those five minutes,
with the page not yet shown, sees the words without the passphrase; they see
everything kept as well, but the words cannot be changed afterwards. That is why it is
five minutes and once.

### 14.15 eubrowser connected in one go, 2026-12-20

Jim: "eubrowser and eusafe passwords on desktop are set up but dont seem to
be itnegrating properly as they should - 1password was nice and eay, we want to
match that smoothness. prompt where it should".

**What was wrong.** Four things had to be done in two programs (eusafe's switch,
eubrowser's switch in its options window, a restart, "Connect to eusafe" behind a toolbar
button), and with any one missing a login box stayed silent, with nothing to
say why. And after "Unlock eusafe to fill" eubrowser stopped waiting as soon as its
list closed, which eusafe's own window made happen each time: nobody ever got the list
they had unlocked for.

**Now.** *eubrowser offers where it is wanted*: under a login box the person
pressed into, and as a bar when the filling was switched on in eusafe first. Only
where eusafe's program is on this computer and was never connected; "Not now" is until
the next start, "Don't ask again" for good (`eubrowser.eulock.offer`). *One yes,
in eusafe's window*, switches the filling on in both and allows that browser; no
restart, and the list comes under the same box. *Locked, or not running*: one line under the
box; after the unlock the list comes by itself, and an eusafe window that was only
brought up to be unlocked (`raiseToUnlock`, or started with `--fill`) goes out of the way
again. ↓ ↑ Enter Esc work in the list from the box.

**What changed in what the door allows**, and the bound on each:

- While the filling is off, `pair` (and nothing else) now brings eusafe's window up
  with its question; before, it answered "off". The question names the program as the
  kernel says it, as before, and says that a yes switches the filling on. One question at a
  time; a no stands for a minute (`AGAIN_MS`), so a program that keeps asking brings
  the window up once a minute at most.
- A browser still in the list after the person switched the filling off does not
  switch it back on with its token: it is asked about like any other.
- A login or card the person picked in the browser counts as use of eusafe, so
  the idle lock does not fall in the middle of a morning's work; for an hour at most
  (`FILL_KEEPS_MS`) since eusafe's own window was last touched. A paired program
  can so keep an open vault open for up to that hour, and no longer.
- eubrowser, with the filling off, now asks eusafe `status` when its window comes
  forward (every 4 s at most, and only while it may still offer). It never starts eusafe for that.

**What ran.** `BridgeTest`, `BridgeHostileTest` (one new), the fill test on a copy
of the engine with a stand-in eusafe: the offer, the bar, the unlock, the start, the
keys. Not seen on a real screen; whether GNOME gives the focus back to eubrowser
when eusafe's window goes is for a real desktop to show.

### 14.16 When it locks, why, and the way back in, 2026-12-20

Jim: "eusafe edsktop also is using a weird square logo sometimes out of nowhre unlike anything else, autolocks itself
without telling users and ugly ux to re-unlock. doesnt prompt. eusafe needs to learn from 1password more and be actually
usable".

**The square** was a placeholder: a plain orange box beside the name on the welcome, damaged and locked pages, phone and
computer. It is eusafe's own mark now (`EusafeMark`, drawn from the icon's geometry). The icons are untouched.

**When it locks on a computer**, as 1Password does: after a time in which nobody used THE COMPUTER, in any program (ten
minutes on a computer set up from now on; one set up before keeps its setting), when the computer's own screen locks, and
when it sleeps. Before, only clicks in eusafe's own window counted, so it locked every five minutes under someone at work.
`ComputerUse.kt` asks the desktop over the session bus every 4 s, only while the vault is open: GNOME's idle time, and
"is the screen locked" of GNOME or the common door. Where a desktop does not give the idle time, eusafe's own use counts as
before, and its settings page says so. Sleep is seen by the clock: it goes on while eusafe's thread stood still for over a minute.
Closing the window while the filling is on no longer locks; "Closing the window locks it" is a switch.

**It says so.** In the last half minute "eusafe locks in a moment · Stay open" (on a computer mostly where only eusafe's
own use is counted; on the phone as well). The locked page says why it locked, and "Change when it locks" goes to that setting after the unlock.
A lock the person made themselves, and a fresh start, say nothing.

**The way back in.** One centred page: the mark, the reason, the field with the caret in it, again each time the
window comes to the front and after a wrong try; Enter unlocks; a wrong try is said at the field, not in a chip at the bottom.

**What this allows that was not allowed before**, plainly: at a computer someone is using, the vault stays open for as long as it is
in use, where it used to lock after five minutes without a click in eusafe. Someone who sits down at an unlocked computer
within the time finds eusafe open (reading a password still asks the fresh proof where it did). A program running as the
person could answer the idle question falsely; it could as well press a key, and is outside §2.

**What ran.** `DoorTest` (an hour of use elsewhere, the last half minute, not used, the screen, sleep before and after an
unlock, a desktop that stops answering), `BusLineTest`, the page pictures. This computer's GNOME answers both questions (asked
once by hand). Not seen: the running program locking with a real screen, and a real sleep.

### 14.17 A way in is set before the vault opens, 2026-12-21

Jim, on the phone, the day after bringing his vault there with the words: "I entered the 24 words once, annoyingly
thought I was done and next day find absolutely no sign of that no progress no access and no way to bypass the full
thing ... Make the unlock things that are necessary, necessary, before users get in a terrible position."

**The cause.** Bringing a vault here (`establish`) opened it first and offered a PIN or fingerprint after, on a page
with "Use the 24 words each time". The record was written with `quickOffered` set, and `openWith` offered quick unlock
only while `!quickOffered`. So a phone that left that page (the app put away, the page skipped, a fingerprint not
taken) kept the vault with the words as its ONLY way in, and was never offered anything again. The locked page then said
only "eusafe is locked" and asked for 24 words: nothing told him his vault was there.

**Now.**
- *Bring eusafe here* (`RecoverScreen`): where it is, then **the PIN or passphrase (and the fingerprint switch)**, then
  the words; Recover is pressed with both. `establish(p, ref, label, secret, finger)` wraps the secret FIRST (if it can't,
  nothing at all is changed) and writes the record with it; no page comes after.
- *Locked with no PIN, no fingerprint* (a phone already in his position): the locked page asks for a PIN or passphrase
  above the words, "this last time" (`unlockPhraseSetting`): the way in is set from the words just checked, then the
  vault opens.
- *The page after the words* (`QuickScreen`) has no "Not now" where there is no other way in; and `openWith` brings it
  every time the words open such a device, not once.
- *The locked page says what is here*: "Your vault is on this phone, kept in step with your other devices by eusync."

**The carrying itself was checked whole for the first time** (`eusync-core` `VaultToPhoneTest`, 3): eusafe's own code
writes 600 made-up logins on the computer, the real vault pass carries them to a stand-in storage, the phone's pass
brings them through a stand-in of the family door (its listing, the 512 KB limit) into the carry folder, and the words
open all 600 there; also with eusync having run before eusafe was set up, and both ways after. It passed: the carrying
was not what lost him his way in. Tests for the new order: `PhoneFlowTest`
`broughtHereThePinComesFirstAndTheWordsOnce`, `aPhoneWithOnlyTheWordsIsGivenAWayInWithThem`. Not seen on a phone.

**Later the same day: the first page knew nothing, and a hostile pass.** Jim: "every option button tells me set up
eusafe except 'I already use on other device' which I click and it sets me back again ... If I didn't know better it
would have led to me creating separate vaults on phone and computer." Then: "Get some agents hostile trying to pick it
apart and find user paths with frustration." Five read-only reviewers walked the journeys (second device, daily unlock,
the recovering page, what the screens say, import/fill/backup), each followed by a verifier: about 45 findings, the worst
of them exactly his: an unanswered eusync taken for "no vault", a recovering page that didn't start where the vault was,
the words door hidden, the record written after the long copy. Fixed:

- *The first page* asks eusync again and again while it shows (`lookForVaultElsewhere`, three answers kept apart:
  here, none, unknown). A vault in eusync or already here leads: "Open your vault on this phone". Unless eusync said
  plainly there is none, every door to a new vault asks first ("Do you already use eusafe?"). The other door reads
  "I already have a vault" (another device, a reset, a folder). eusync's `VaultPass.stored` says null, not false,
  before its first pass.
- *Bring eusafe here* starts on eusync when that is where it is (`recoverVia`), opens by itself after a pause in the
  typing once the vault's header is here and the PIN is chosen, keeps the PIN through a failure, counts "?" as a word,
  and tells another vault's words from a slip.
- *Nothing moved before it is known to work* (`establish`): the folder's header is checked first, this device's copy
  of the same vault is kept and joins (only another vault's is set aside), and the record with its way in is written
  before the copy, so a process ended half-way leaves a device that opens with its PIN.
- *The damaged page* asks for the new PIN first and stays with eusync (`repairDevice`).
- *The locked page* always offers the words (written-down check or not); a PIN whose key is gone is not counted as
  wrong; the words clear the wrong tries; opening with the words while a PIN exists offers a new one ("Keep the one I
  have" declines); "Keep opening with my 24 words" keeps that choice (`wordsByChoice`); what it says about eusync is
  what eusync says. The record is read again whenever the window comes back while locked (autofill's sheet may have
  set the PIN a minute earlier).
- *Two vaults never replace each other*: "Keep it with eusync" is refused while eusync stores a different vault, with
  what to do; eusync's `SuiteTree.adopt` lets the record's vault header win over a different one made here.
- *Remove from this device* waits until eusync has really taken the vault; "Stop using a passphrase" asks first;
  eubrowser never pulls up eusafe where there is no vault; autofill's sheet on a damaged phone says what is wrong.

Tests: eusafe-desktop's 138 (the offers changed: a words unlock while a PIN exists now meets the renew page), eusync-core,
eu-common, euhome. A second, fresh hostile read of the fixed code was run after. Not seen on a phone.

**The second read (same day) found the fixes still trusting silence, and they were closed:**

- *"No vault" only on a fresh, plain no.* eusync's `VaultPass.stored` says null until a vault pass has finished on that
  device (the family pass shares its agreements, and cut short it held no eulock key without that meaning "none"). The
  first page asks eusync to carry once per visit, and takes NONE only when eusync carries a record, nothing runs, nothing
  failed, a vault pass has ended and its storage holds no vault (`plainNo`). An eusync installed but never opened on the
  computer counts as here (its program, not only its settings folder), so the question is asked; with no eusync at all
  the page still asks first and says how a vault comes over.
- *Nothing is written into eusync's place on a guess* (`freshEusync`): "Keep it with eusync" and bringing a vault in with
  an empty carry folder ask eusync to carry, wait for that pass (up to 30 s), and go on only on a fresh "none", or once
  the record's header has arrived and is this vault's (the person's own vault not yet brought here is no longer called
  "a different vault"). Otherwise: "eusync hasn't said yet ... Open eusync, let it sync, then try again."
- *`establish` checks the folder as the vault reads it* (header, or lines only, or a newer eusafe's) before a keystore
  key or a record is made; a refusal found later drops what it had written.
- *Another vault's device file* in the folder (lines of other words only) is neither copied nor carried on, so it never
  becomes a standing "lines from another phrase" on every device.
- *eusync's header rule*: the record's header is still put in place (every device converges on one), and the one it
  replaces is kept in eusync's private folder as `eulock.json.kept-<keyId>`, never carried. The guard that matters is
  eusafe's, above.
- *Smaller*: the damaged page's "kept in step by eusync" only when the carry folder's own header is this vault's and the
  folder took it; Remove names a way out when eusync is gone or the device was removed from the record; the locked page
  says "eusync didn't answer" and "isn't syncing your record" instead of "kept"; a reread record carries the sheet's wait
  and clears a dead PIN; the renew page hides "Keep the one I have" for a dead PIN; notices are joined, not overwritten;
  `busy` is set at the tap; eubrowser's ask names a damaged computer's need for the words.
- *Open, by choice*: no way yet to retire a vault in eusync whose words are all lost (a typed, confirmed "Replace the
  vault in eusync" is the proposal); the carry folder itself does not yet refuse a header the model did not confirm.

**A third read, the same evening** (19 real findings, 2 high), closed:

- *Two devices that each heard a fresh "none"*: eusync's engine never pushes a vault header over a different one in
  the record. It takes the record's and keeps its own beside it under a conflict name, never carried
  (`MirrorSync.takeRecordsHeader`, VaultToPhoneTest).
- *eusafe narrowed to its shared rooms on a phone*: the door says so in hello (`carryOnly:with/`, eu-seam EuCarry), and
  eusync then keeps the vault and the family's files in its own folder instead of failing every pass.
- *A failed bring-in deletes nothing of this device's*: only the record and key it wrote go (`forgetRecord`). A copy
  here from a newer eusafe is refused before anything is made.
- *The eusync question runs outside the vault's lock* ("Keep it with eusync", Remove). It stops at once when eusync
  says why it can't (not joined, offline, removed) and says that reason. It starts a stopped eusync on the computer, and
  the page says "Asking eusync…" while it waits. `busy` is counted atomically.
- *The first page's "none"* counts only for a pass that ended after its own ask. It asks to carry now and again, and is
  reset when the person comes back to it.
- *The recover page*: "Your vault is here" only once the header is here too; "eusync hasn't finished looking" instead of
  "there is none" before eusync has looked; it notices eusync installed meanwhile; door names updated.
- *Smaller*: the kept-aside header is never listed for carrying; eubrowser's silent asks set no lasting notice, and
  opening clears it; the "different vault" message names a way out that works.

### 14.18 One-time codes from another authenticator's file, 2026-12-21

Jim, 2026-12-15: "if we can also replace things like duo etc even better." B16 item 3: the codes people already
have in another app, brought over. Google Authenticator's transfer QR was read already (`OtpScan`, by the phone's
scanner). This is the rest: the other apps' own export FILES, chosen like any export (Bring in passwords, and a door
under Codes). No camera.

**What is read** (`eusafe-core` `Authenticators.kt`; told by what the file holds, never by its name):

| App | File | Protected with a password |
|---|---|---|
| Aegis | its vault/backup JSON | yes: scrypt (the file's own N, r, p) and AES-256-GCM, as Aegis's docs/vault.md and decrypt.py say |
| 2FAS | its `.2fas` backup | yes: PBKDF2-HMAC-SHA256, 10 000 rounds, AES-256-GCM, `sealed+tag:salt:nonce` |
| andOTP | plain JSON backup (a list) | no (its encrypted backup is not read, and is refused in words as not an export eusafe knows) |
| Proton Authenticator | its JSON export | n/a |
| Ente Auth, Stratum, FreeOTP+, Aegis "plain text" | a text file of `otpauth://` links, one a line | Ente's and Stratum's encrypted files are refused in words that say which plain export to choose |
| Google Authenticator | no file exists; its transfer code as a line of text (`otpauth-migration://`) is read; the QR itself by the phone's scanner as before | |

**What cannot be had, said in the app where the file is chosen.** Authy, Microsoft Authenticator and Duo give neither a
file nor a code to scan: for those the site's two-step sign-in is switched off and on again and the new QR or setup key
given to eusafe. Sign-ins approved by a tap (Duo's and Microsoft's pushes) belong to that company's server and cannot be
moved by anyone. Counter-based keys (HOTP), Steam's, mOTP and Yandex's are named one by one with why, never taken as
something they are not.

**Where the codes go** (`Authenticators.place`, shown before the yes like every import): a key eusafe already holds
(by the key itself, whatever it is called) is left alone; a key that plainly belongs to ONE login here (the same user
name, and the app's name for it is that login's name or a label of its site's address, and that login has no code yet)
goes into that login, each named on the page; the rest become logins of their own. The same key from the scanner and
from a file is one entry (`otp:<sha256 of the key>`). The new logins are undone as a whole like any import; a code put
into a login that was here is an ordinary edit of that login (its History keeps how it was), and the page says so.

**A protected file's password** is asked on the import page ("the password you unlock Aegis with"), used once in
memory and kept nowhere (`Import.Read.Locked`). A wrong password is said as that; a right password over a damaged body
is said as damage.

**Hostile-file pass on this stage's own diff (2026-12-21).** Read as someone who hands the person a file:
- *A cost that lies.* A protected Aegis file names its own scrypt cost. Over 64 MiB (128·N·r), N not a power of two,
  p over 4, or more than 4 password slots tried: refused when the file is chosen, before a password is asked for or a
  byte of memory taken (`aHostileOrUselessFileIsRefusedInWordsBeforeAnyWork`). 2FAS's cost is fixed.
- *Sizes.* The file is read under the importer's 64 MB bound; no length inside it is trusted (hex and base64 are read
  from what is held; a salt over 1 KB, a key or tag of the wrong length is "damaged"). At most 5 000 keys; a name is
  cut at 512 letters, a link at 16 KB; running out of memory or nesting too deep while a protected file is opened is
  a sentence, not a crash (a `StackOverflowError` there would have ended the program: found in this pass, fixed).
- *Names that are formulas or markup* stay text (Compose draws text). They go out again as written in the plain CSV
  export, as every entry's does: that file is for another password manager, and a password may itself begin with "=".
- *A file that aims a code at a login of yours* (same name and user name) can do it; it is named on the page before
  the yes, shows a code that the site will not take, and gives the file's maker nothing of yours.
- *Locked vault, races.* The waiting file and its codes are dropped at a lock with the rest of an import; opening runs
  under the model's one lock. Nothing is logged; no message carries a key (only N, r, p and line numbers).
- *What stays:* the typed password and the opened list are JVM text for a moment, as every import's is.

**Run:** `AuthenticatorsTest` (5), with the import suite. **Not run:** a file written by Aegis, 2FAS, andOTP or
Proton Authenticator themselves. The protected files in the tests are made by the test from the published formats
(Aegis's own documentation and decrypt script; 2FAS's as its open backup decryptors read it). The first real file
that does not open is a bug to fix, and the refusal will say "damaged", never guess. Not seen on a phone.

### 14.19 Travel, 2026-12-21

B16 item 6: "chosen entries taken off this device for a trip and brought back, with nothing on the device saying they
exist." 1Password does it from its server. eusafe has none, so the design is about what a device alone can honestly do.

**What it is for.** A device that may be looked through while its owner is made to open it. After Travel, eusafe on
that device holds the ticked entries and nothing else, and no page, setting, count or file of eusafe's says there was
more.

**What it does** (`VaultSession.travel`, Settings › This vault › Travel):
1. Refused unless nothing can be lost: the vault is kept in a backup folder, that folder was read just now, and EVERY
   sealed line, kept file and shared line this device holds is in it (asked of the folder itself, line by line, not
   believed from a flag); the 24 words are written down.
2. The person ticks what comes along (favourites start ticked; All, None, a chip per tag, search), after a fresh
   proof (PIN, passphrase or fingerprint), and confirms once.
3. The device's record lets go of the folder FIRST. Then the device's copy is made anew: ONE file, this device's own,
   with one sealed line per ticked entry (the entry as it is now, said again by this device) and the sealed files those
   entries keep. Everything else is deleted from the copy: every other device's lines, every earlier version, people,
   collections and what is shared, per-site settings, made passwords, breach answers, every other sealed file, the list
   of recently used entries, an editor put away at a lock.
4. Nothing is stored about it: no flag, no reminder, no list of what was left. The folder is never written.

**Coming back** is choosing the same backup folder again (Settings › Recovery): the ordinary joining of a device and
a folder, line by line. Everything returns, with its history; what was changed or added on the trip is there as this
device's newer lines; what changed at home meanwhile wins or loses by its time as always (`TravelTest`). The page says
this BEFORE the trip, because afterwards nothing may.

**What it does not do, said on the page.**
- The device still holds the vault's key (behind its PIN). Someone with the device unlocked AND the backup folder (or
  the storage a sync tool keeps it in) can open the rest. The folder must not travel with the device; on a computer
  whose backup folder is on its own disk, the page says to move it.
- Deleted files are deleted, not scrubbed: flash storage and journalling file systems may keep old blocks.
- A specialist holding the unlocked vault and knowing this format can see that this device's numbering of its lines
  does not start at one (the new lines continue above its last, so they can never be confused with what is in the
  folder). That says the device wrote before; not what, nor how many entries. Starting at one needs a new device
  identity, which needs every way in (PIN wrap, fingerprint key) made again: not worth the risk of a locked-out
  phone.
- A `local-set-aside-…` folder (another vault's copy set aside when one was brought here) is not touched.

**Refused where it would be half true: eusync on the device.** eusync keeps the locked whole vault in its own storage
(and, on a computer, in eusafe's carry folder, which it would fill again). eusafe may not change eusync, and taking
entries out of eusafe while eusync holds them hides nothing. So with the vault kept by eusync, or eusync on the device
holding it, or eusync not answering, Travel is not offered: the page says why and what to do (a device without eusync,
or the device taken out of the eusync record for the trip). **This was the open part, and Jim's own devices were in
it.** What closes it is in eusync: a per-device "this device does not carry the vault", which drops eusync's own
copy. Jim, 2026-12-21: yes. Built the same day: §14.25, which replaces this paragraph (only an eusync that cannot
be asked, or does not answer, is still refused).

**Not built:** taking shared collections along (they are always left; they return); travel by a mark kept on entries
("always take these"), because such a mark on the entries that stay would itself say that a trip was prepared.

**Adversarial pass on this stage's own diff.** *Lost data:* the only removal is after the line-by-line look at the
folder; the folder is opened read-only in effect (the test compares its tree before and after). A stop after the
record let go and before the copy is remade leaves a device that shows everything and is joined to nothing: visible,
and Travel again finishes it. A stop half-way through the removal: the own file is written whole first, so what is
left is the ticked entries plus some of the rest; the page's failure text says to choose the folder again and start
over. *What still says "more":* found and removed in this pass: the record's recently-used ids, the parked editor,
files opened for viewing. *Locked vault:* nothing runs. *The other devices:* see nothing but, later, this device's
new lines. *Races:* under the model's one lock; the question to eusync is asked outside it.

**Run:** `TravelTest` (3: off the device and back with a second device writing meanwhile, with Recover's reader of
the folder agreeing; refused where something would be lost; only the vault's own entries). The page was compiled and
never seen; no real device, no real disk forensics.

### 14.20 Quick find from anywhere on the computer, 2026-12-21

**What a person does.** Presses one key combination (Ctrl+Shift+Space) in any program. A small window comes up in the
middle of the screen with a search box and the most recently used entries. They type a few letters, press Enter, and
the password is on the clipboard (cleared after the usual time); the window is gone and the program they were in is
in front again, ready for a paste. Ctrl+B copies the user name, Ctrl+T the one-time code, Ctrl+O opens the entry in
eusafe's own window, Esc closes. With eusafe locked, its own window comes up to be unlocked (one place asks for the
unlock, never two) and the small window follows the unlock.

**How.** `eusafe --find` is the key's command. A running eusafe is asked over the family socket (op `find`, which
carries nothing and answers nothing but ok) and shows the window; when none runs, one starts with the small window
and, if nothing else keeps it going (no filling in eubrowser, no SSH agent), ends once the copy has been cleared.
The key itself is the desktop's: Settings › Quick find has "Set the key" on GNOME, which adds one custom shortcut
beside the person's own through `gsettings` (and "Remove the key" takes away that one alone); on any other desktop
the page gives the command to bind by hand. eusafe grabs no key of its own and reads no keyboard but its own window's.

**What it does not do, said on the page.** *eusafe does not type into other programs' windows.* On a Wayland
session (this computer's) a program cannot type into another's window without the desktop's own permission dialog
(the RemoteDesktop portal), and the tools that do it on X11 (`xdotool`) are not on this computer; typing a password
into whichever window happens to be in front is also the one part of this that can put a secret in the wrong place.
So: copy, with the timed clear. Filling into other desktop programs stays not built; what it would take is the
portal, asked once, and a check of the window that has the focus.

**Adversarial pass on this stage's own diff.** *Process list:* `--find` and nothing else; never a search word.
*Socket:* `find` only shows a window; nothing of the vault is asked or answered over it. *Screen:* names and user
names only, as on home; no secret is drawn. The window closes when it loses the front, so a list of names is not
left behind other windows; it is never shown over a locked, new or damaged vault. *Clipboard:* the model's own copy
(marked sensitive, cleared by time, cleared at lock and at quit); an eusafe started by the key alone stays until
the clear has run. *Disk and logs:* nothing written; the shortcut's settings hold the launcher's path and the words
"eusafe quick find". *Another program of this account:* can run `eusafe --find`, which shows a window and gives it
nothing. On an X11 session such a program can also press keys in any window, this one included, and read the
clipboard: that was already so for eusafe's main window and is the X11 session's own property, not a new door; on
Wayland it cannot. *Locked:* nothing but the unlock page.

**Run:** `QuickFindTest` (3: what is found and in what order, what each key copies, the shortcut set beside the
person's own and taken away alone against a stand-in for `gsettings`). **Never tried:** the window on a real screen;
whether GNOME gives a window opened from a shortcut the keyboard focus at once; the real `gsettings` (Jim's
desktop settings were not touched).

### 14.21 SSH keys, an agent and two commands, 2026-12-21

**What a person does.** An SSH key is the text of a private key in a Server entry's "Private key" field (pasted, or
brought in from 1Password or Bitwarden, which already land there), or a new one made in Settings › SSH keys ("Make
a new key": Ed25519). The entry's page shows its public key and fingerprint, both copyable, on the phone too: that
is what a server or a git host asks for. On the computer, Settings › SSH keys has one switch, "Let ssh and git use
the SSH keys kept in eusafe", and the two lines for `~/.ssh/config` (`IdentityAgent …/eusafe/ssh.sock`). From then
on `ssh`, `git` and `ssh-keygen -Y sign` ask eusafe; eusafe's window asks the person before a program first signs
with a key: which program (as the computer names it, not as it names itself), which key, and what is signed as far
as the request says (the user name of a sign-in; "a git commit or tag"). "Sign" or "Don't sign"; a switch in the
question, off unless set, stops it asking for that program and that key until eusafe locks.

**The agent** (`SshAgent`, desktop). A Unix socket at `$XDG_RUNTIME_DIR/eusafe/ssh.sock` (folder 0700, socket 0600,
the kernel asked whose account connects), there only while the switch is on. Two requests are answered: list the
public keys, sign. Everything else (add a key, remove, lock, extensions) is refused: keys cannot be put in, taken
out or read through it; a private key never leaves eusafe. Only the vault's own entries are offered, never an
entry of a shared collection (a member could plant a key there). Locked: the window comes up for the unlock and
the asker waits up to 45 s; no unlock, no keys. RSA keys sign with SHA-256 or SHA-512 only (the old SHA-1 way is
refused); Ed25519 and ECDSA P-256/384/521 are read; a key with a passphrase of its own is kept but not used, and
the page says how to remove the passphrase (eusafe is what protects it here).

**The commands.** `eusafe --ssh-env` prints the line that points one terminal at the agent; `eusafe --ssh-keys`
prints the public keys the agent offers (or why it gives none). Both start no window, open no vault and change
nothing. A command that prints a secret (`op read` in 1Password) was left out of this stage as needing its own
design; it has it now: §14.27.

**Limits, said plainly.** eusafe has to be running for ssh to find its keys (with the switch on, closing the window
puts it away rather than quitting); it is not started at login by this stage (it is since: §14.26). "Until eusafe locks" is for a
program's file: allowed for `/usr/bin/ssh`, it covers everything run through ssh until the lock, an agent forwarded
to a server (`ssh -A`) included, and an interpreter (`python3`) allowed covers every script it runs. The list of
public keys with their entries' names is given to any program of this account while eusafe is open, as every agent
does. The phone has no agent (Android has no place for one); it keeps the keys and shows their public halves.

**Adversarial pass on this stage's own diff.** *Disk, logs, process list:* a key is only ever in the vault's sealed
lines; nothing of it is written, logged or in a command line. *Memory:* the private halves read for a request are
wiped when it ends, and the ones read for the settings page at once (fixed in this pass: they were kept as long as
the page). *Who is asking:* the first draft named the processes at the other end of every connection it could see;
a connection held by a process this account cannot see (another namespace) was simply left out, so it could have
passed as the ssh beside it. Fixed: if any connection names no process, nobody is named and the person is asked
every time, with nothing to remember. Several programs connected at once are all named and likewise never
remembered. *Hostile requests:* a length over 256 KB or zero closes the connection before anything is read; a
request cut short or with lying inner lengths is refused in the protocol's word; a connection that says nothing for
30 s is closed; at most 16 at once. *Hostile key text* (`SshKeysTest`): sizes that lie, truncated, wrong check
words, over 64 KB: refused in words, never an exception to the page. *Locked, and races:* the vault locking while
the question is up answers it "no"; a yes that arrives after a lock signs nothing; what was allowed until the lock
is void once the lock count has moved. *A question nobody answers:* no, after a minute, and off the screen.
*Left open:* a program of this account can make the window come up to be unlocked by asking for the keys (as
eubrowser's bridge already allows); it gains nothing by it.

**Run:** `SshKeysTest` (4: OpenSSH's own keys of every kind read, public line and fingerprint equal to
`ssh-keygen`'s, signatures `ssh-keygen -Y verify` accepts, damaged and protected keys refused in words; made keys
read by `ssh-keygen`) and `SshAgentTest` (5: over the real socket in a temp folder with a vault of its own: the
list, a signature only after a yes, until-lock per program and key, unnamed and several programs always asked, the
unanswered question, locked and after the unlock, every other request refused, lying lengths, the two commands, and
OpenSSH's own `ssh-add -L` and `ssh-keygen -Y sign` through the agent). **Never tried:** a sign-in to a real
server or git host (no service is contacted from here); the question and the settings on a real screen; the phone
(compiled only).

### 14.22 Emergency access: the design, and why it is not built, 2026-12-21

**What the paid ones do.** A trusted person asks for access; the owner is told and has a waiting time (days) to
refuse; after it, the trusted person gets in. A server keeps the clock, holds the wrapped key, tells the owner, and
releases the key. eusafe has no server and no internet, so each of those four jobs needs another holder.

**Ways looked at.**
- *(a) The owner's own device is the server.* The trusted person's request travels through an eusync room; the
  owner's device shows it, counts the days, and if not refused writes the vault key sealed to the trusted person's
  key. **Not sound.** It works only while the owner's device is on, open to its key store and syncing, which is
  exactly what fails in the cases this is for (the device lost, broken, or locked for good with its owner in
  hospital). To release without the owner there, the device would have to hold the vault key in a form it can use
  while locked: then anyone holding the device (or its files and its clock) can release it too, and the wait is a
  number on a clock they control. It weakens every day's protection to serve a rare day, and still fails on that day.
- *(b) Hand the sealed key over now, trust the person to wait.* No wait is enforced by anything: it is plain
  sharing of everything, under another name. Not built under this name.
- *(c) A time-lock puzzle* (work that takes days to compute). The wait is then a guess about someone's hardware,
  the owner cannot refuse once it is handed over, and the trusted person must burn a computer for a week. No.
- *(d) The 24 words split among trusted people* (Shamir: any k of n pieces rebuild them, fewer say nothing). Sound
  with no server and no device of the owner's: each person holds a printed piece (or a sealed one in their own
  eusafe); together, and only together, they can open the backup folder's copy. But it is a different promise: there
  is no asking, no waiting time and no refusing; what stands in for the wait is that k people must agree.
- *What exists already:* the printed recovery sheet (§14.6), given to one person or put with a will, is (d) with
  k = n = 1.

**Decision here: nothing built** (then; Jim chose (d) the same day, and it is built: §14.28). The brief's rule was to build it only if sound without a server; the feature as
named (ask, wait, refuse) is not. **Jim's call:** (d) as "trusted people" (recommended: the one sound design, a
few days' work: the split, the pieces as printed sheets and as hand-over files, the page that rebuilds, a hostile
pass), or (a) with its limits said on the page, or leave it at the recovery sheet.

### 14.23 The first run and the locked pages, read once more as someone who does not know what a vault is, 2026-12-21

Walked: the welcome page in each of its states (eusync found a vault, eusync silent, no eusync), "Set up eusafe"
(the way in, then the 24 words in three steps, Later), "I already have a vault" (the folder or eusync, the way in
for this device, the words, the one-slip repair, Leave?), the page that offers a PIN or fingerprint after the
words, the locked page (PIN, passphrase, fingerprint, the words as the way back, why it locked), and the damaged
record's page. Every question on them was found to name both of its choices by what they do ("Open my vault here"
/ "Make a separate vault", "Leave" / "Stay", "Recover" / "Cancel"), and none offers a choice that cannot apply to
the person in front of it. Changed:
- The welcome page used the word "vault" on both its doors without ever saying what one is. Its first lines now
  say it: "Your passwords, sign-in codes and notes, kept together and locked: that is your vault."
- "I already have a vault" now says who it is for before where the vault may be: "You have used eusafe before: on
  another device, on this phone before it was reset, or with a backup folder."
Nothing else was changed: the doors' names stay as the set-up notes written for Jim the same day quote them.


### 14.24 The way in, handed from a device that has it, 2026-12-21

Jim, 2026-12-21, on docs/EUSAFE_HANDOVER.md: "agree with all recs". So: way C (six figures, no camera), no QR code
now, and the messages may travel through eusync's folder. Built as that proposal says, with one change the hostile
read of the protocol forced (below).

**What a person does.** On the new device: first page › I already have a vault. eusync brings the locked vault; the
person chooses the PIN or passphrase for this device (the way in still comes before anything else, Jim's rule of
the same day); then, where the 24 words would be typed, there is "No words to hand? Get in from your other device".
On the device that has eusafe open: home › Your other devices › Let another device in, its PIN or passphrase once
more (as for showing the words). The new device then shows six figures; the person types them into the other
device and presses "Let it in". The new device opens by itself. Nobody is asked to make a vault or to write down
new words anywhere on this path, and the 24 words stay what they were: the way back when every device is gone.

**The protocol** (`Handover`, eusafe-core; the comment at its head is the reference). Two small files in
`handover/` of eusafe's carry folder, each written by one side only: `new.json` by the new device, `have.json` by
the one that has the vault. (1) new: an id and a commitment, sha256 over its one-time X25519 public key and 32
random bytes. (2) have: its own one-time public key and 32 random bytes. (3) new: the key and bytes it committed
to. Both work out six figures from a hash of everything said. (4) have: only when the figures typed into it are
its own, the 32 bytes under AES-256-GCM, the key by HKDF-SHA256 from the X25519 secret, salted with the same hash.
One try; ten minutes for the whole; two minutes from the figures to their typing; the one-time keys are in memory
only and wiped however it ends. The new device then checks what it opened against the vault eusync brought (the
check typed words get) and wraps it under the PIN chosen before.

**The change from the proposal: the figures are typed into the device that HAS the vault**, and that device shows
none. The proposal had the computer's figures typed into the phone. Read as an attacker: the device that gives the
secret away is then never told by the person that the figures matched; it would have to believe the new device's
"they matched", and a device in the middle can send that as well as the real one. Typed into the giver, the giver
itself compares. Showing nothing on the giver also means the figures cannot be typed from its own screen.

**How it travels.** Through eusync's vault pass, which already carries eusafe's folder both ways on every Quick
sync: each side asks eusync to carry when it has written (and every ten seconds while it waits), so a step takes
one sync on each device. eusafe opens no connection. **Not built: the Bluetooth link as a quicker road** (it is
eusync's, and this job's leave in eusync was the vault carrying only); **not built: a folder of the person's own
choosing** (both devices would have to see it at once; with such a folder the words are typed).

**Hostile pass, the protocol.** *Whoever holds the storage* reads and may rewrite every message. Its own keys in
the middle give each side different figures (test: 200 runs, never equal; one blind try in a million by
construction FOR EACH ASK THAT IS ANSWERED, since the commitment is fixed before the answer's random bytes exist
and the answer's before the reveal; one hand-over answers at most three asks, so at worst three in a million.
Until 2026-12-25 every newer ask was answered, about 300 in a session, and this line said one in a million:
§14.47, 3). A reveal that is not what was committed to ends it and is said as "changed on the way". A second,
different key for the same hand-over is not taken by the new device; a sealed message changed in any byte, from
another key, for another hand-over, or replayed to a later one does not open. A public key chosen to give the
all-zero secret is refused. *An abandoned hand-over* cannot be finished by anybody: the keys were never on a disk.
An ask older than 15 minutes is not answered. *A second device asking* while the figures wait ends it (before any
figures, a newer ask replaces the older: that is the person starting again). *The lock*: the giver locking ends
it, wipes the proof it held, and tells the other side. *Files that lie*: over 4 KB or not ours, not read. *What is
on disk afterwards*: an ask taken back (`{}` or an ending) and a sealed message nobody else can open; neither the
figures nor the secret. *Not protected against*: a giver already taken over while unlocked (it has the secret
anyway); a person who types figures read to them over the phone into their own unlocked eusafe after starting
"Let another device in" themselves. The page says before the proof: "Only go on if the other device is in your
hands. Nobody else ever needs this", and the new device says never to read the figures to anybody.
*Honest limit, said on the page:* a way in given cannot be taken back from a device; the remedy is a new vault.

**Hostile pass, the path as a tired person meets it.** New device, each screen: the first page leads with "Open
your vault on this phone" when eusync knows of one; the page that brings it says where the vault is, then asks for
the PIN, then offers the hand-over before the words field, greyed with the reason while the vault has not arrived
or the PIN is not chosen ("Choose the PIN or passphrase above first…"). While waiting it lists the three things to
do on the other device by the names on its screens. Every ending says what happened and that nothing was handed
over, and offers "Try again"; the typed PIN stays in its fields throughout. The giver: its button sits on the page
that already says how the vault stands with eusync; where the vault is not kept with eusync the page says so and
that the words are typed instead, rather than offering a button that cannot work. Found and changed in this pass:
a second start on the new device used to end the giver with "Another device asked" (now the newer ask is simply
answered); the first page's "I already have a vault" said only "with your 24 words" (now also "or straight from
your other device").

**Run:** `HandoverTest` (5: the whole exchange; one try; a middle with its own keys; changed, replayed and swapped
messages; stale, huge and foreign files) and `HandoverFlowTest` (4: a computer and a phone that has nothing, both
real eusafes with eusync's real vault pass between them over a record held in memory: let in with six figures and
the vault opens; wrong figures end both; a second device, a lock and no answer each end it; refused where eusync
does not carry the vault). **Never tried:** on two real devices, with real eusync and its real timing (the "minute
or two" on the pages is an estimate); no screen of it was seen; the phone is compiled only.

### 14.25 Travel where eusync carries the vault, 2026-12-21

Jim, 2026-12-21: "yes to all the recommendations", one of which was the per-device switch §14.19 asked for. Travel
was refused on every device with eusync, which is every device of his.

**What a person sees.** Nothing new to learn: the same Travel page. Where eusync is on the device, "What it does
not do" and "Coming back" say what is true there (eusync lets go of its locked copy for the trip; coming back is
Home › Your other devices › Keep it with eusync, and one sync). The refusals that remain each say what to do: eusync
did not answer (open it), eusync is an older one (update it), not everything has been sent yet (Send it now).

**What happens, in this order** (`LockModel.travel`):
1. eusync is asked, freshly, to carry now, and must answer "sent": everything this device wrote is in the record's
   folder. Anything else stops here with nothing changed. (The vault's own check that the folder holds every line
   follows, as before.)
2. eusync is asked to LEAVE (eu-common `VaultCarry.LEAVE`; phone `VaultDoor`, computer `DeskVault`): it writes a mark
   `eulock.left` in its own keeping and deletes every file of the vault it keeps there, and the header copies it had
   set aside. Asked twice, around a pass that may have been under way (a pass reads the mark once, as it starts; one
   that started before the mark could still write a file after the first sweep). If eusync does not then answer
   "left, and nothing kept", it is told to TAKE again and Travel stops with nothing changed.
3. The device's record lets go of the folder, and the vault is cut down to the chosen entries, as in §14.19.
4. eusafe empties its own carry folder of the vault (`CarryFolder.dropVault`: everything but `backups/` and
   `with/`, which are not the vault and which the family pass and the people pass go on carrying).
   Since 2026-12-22 `with/` goes too, before the vault is cut down: §14.30.

**What the mark does in eusync** (`VaultPass`, `SuiteTree`, `SuitePass`): while it is there, every path of the vault
(`eusuite/eulock/` but `backups/` and `with/`) is left out of the vault pass AND of the family pass, both ways:
nothing fetched, nothing sent, and above all nothing deleted in the record's folder because it is "gone here".
Nothing that waited is handed to eusafe. The mark is eusync's own: never listed, never carried, never in the
record's folder. Sealed backups go on as before.

**Coming back.** Keep it with eusync again: eusafe sends TAKE before anything else, the mark goes, and the next
pass brings the whole vault (the agreements were kept, and say only "this was here once": the files are fetched
again because they are not here), and sends what the trip wrote.

**Hostile pass.**
- *Data lost?* The only deletions are of copies: eusync's own keeping and eusafe's carry folder, after a fresh
  "sent" and after the vault's own line-by-line look at the folder. The test compares the record's folder before
  and after the trip's passes: unchanged.
- *The mark set and eusafe then failing.* Each failure after LEAVE sends TAKE, except the one where the vault was
  already cut down and the carry folder could not be emptied: that says "not finished" and how to start over.
  A device stopped dead between 2 and 3 holds its whole vault, joined to its folder, with eusync not carrying:
  visible on Your other devices (eusync says it is not carrying), and Keep it with eusync puts it right.
- *What still says "more" on the device.* eusync's agreements name the vault's files (names of devices' line
  files and of attachment pieces, sizes, times: no content, no entry names) and its history says a vault was
  carried. Its sign-in to the record's storage is still on the device: someone who can make the owner open eusync
  can reach the record's folder, where the locked vault is; without the words or a way in it does not open. Travel
  hides entries from a look through eusafe on this device; it is not a claim that the device has never had more.
  The page says so in its own words.
- *An eusync that ignores the question.* An older eusync answers without "left": refused before anything is done.
- *Someone else asking eusync to TAKE or LEAVE.* The door is the one that already answers only the family
  (the seam's signature check on the phone, the user's own socket on the computer). LEAVE loses nothing (the
  record's folder is untouched); TAKE on a travelling device would bring the locked vault back into eusync's
  keeping, not into eusafe (its record is not joined) and not openable without a way in to that vault... which the
  travelling eusafe has. So TAKE from a program of the same user on the computer does undo the hiding. That is
  the same reach such a program already has (it could read the carry folder before the trip); written here, not
  solved.
- *Clearing eusync's data* removes the mark with everything else; signing in again carries the vault as on a new
  device. Said on the page ("Coming back").

**Not built.** A switch for this in eusync's own settings: it is asked by eusafe only, so that it cannot be on
while eusafe still holds everything (which would look like travelling and hide nothing).

**Run:** `VaultPassTest` (the new one: left, nothing fetched/sent/deleted through vault and family passes, door
opened meanwhile, taken again and everything back with the trip's own line sent), `TravelEusyncFlowTest` (2: a real
eusafe travelling and returning through real `VaultPass.leave`/`take` and passes over a stand-in folder; an older
eusync refused with nothing changed). Never tried with the real eusync running, on a phone, or over Drive.

### 14.26 The SSH agent from the login on, 2026-12-21

Jim, 2026-12-21: yes. Before this, `ssh` found no agent until eusafe had been opened by hand once.

**What a person sees.** Nothing new to switch on: turning on "Let ssh and git use the SSH keys kept in eusafe"
also puts eusafe among the programs started at login (the row that said so there is since 2026-12-30 one switch for
everyone, Settings › This computer: §14.62). Started so, eusafe makes no window and is locked. The first `ssh` or `git` that asks for a
key brings its window up to be unlocked (as before, §14.21), and it goes out of the way again after.

**How.** eu-desk `Autostart` (the freedesktop entry eusync already uses) writes `~/.config/autostart/eusafe.desktop`
running the installed program with `--hidden` (`AtLogin`, in SshAgent.kt). `main` with `--hidden`: ends at once
where an eusafe already runs or where the agent is off (read from `bridge.json` before anything is started), else
starts with its window not shown. Switching the agent off removes the entry.

**Hostile pass.**
- *An entry that starts something else.* What is written is the path this eusafe was itself started from, only if
  that file is named `eusafe`, is there, and holds nothing but letters, figures and `/._-+`; anything else and no
  entry is written (the row says why). A build run by hand writes none.
- *Does being started unseen open anything?* No: it starts locked, and nothing unlocks it but the person. What a
  locked, running eusafe offers is what it offered before with its window closed (the bridge's "show", the agent's
  socket answering "no keys").
- *A switch nobody asked for.* It is one decision, not two: the agent is useless at login without it. The row is
  shown the moment the agent is on, with what it does, and can be turned off alone.
- *Left behind.* Removing eusafe from the computer leaves the entry, pointing at a file that is gone; the desktop
  skips it. Turning the agent off by editing `bridge.json` by hand leaves it too: the start then ends at once.
- *Cost.* One more program in memory from login on (about what the window costs). Said here; the row says "out of
  sight", not "free".

**Not built:** the same for filling in eubrowser (eubrowser starts eusafe itself when a page needs it).

**Run:** `SshAgentTest` (the new one: which program is written, what is refused, when a hidden start stays). The
real autostart folder is never written by a test. **Never tried:** an actual login with the entry in place; the
window coming up from a hidden start on a real desktop.

### 14.27 A secret for a command in the terminal, 2026-12-21

Jim, 2026-12-21: yes, "with a question in eusafe's window on EVERY call (no remember)". For a script that would
otherwise keep a password in a file.

**What a person does.** Settings › A secret for a command: one switch, off until switched on, and the two lines to
copy. Then, in a terminal or a script:

    eusafe --get "entry name"                  the password (for a kind without one, its first hidden value)
    eusafe --get "entry name" --field user     the user name
    eusafe --get "entry name" --field code     the one-time code of now
    eusafe --get "entry name" --field "Token"  the field of that name

eusafe's window comes up and asks: "Give the password of “Deploy key” to a command?", with what ran the command.
Give it / Don't give it / Don't, and switch this off. A yes prints the value and a line end; the command ends 0.
Anything else: one line on the error stream, "eusafe did not give it: look at eusafe's window", and it ends 1. Not
running or switched off: 2.

**How.** `SecretDoor` (eusafe-desktop): a socket `$XDG_RUNTIME_DIR/eusafe/cli.sock` (folder 0700, socket 0600, the
kernel asked whose the other end is, and nobody let in where it does not say), there only while the switch is on.
One line of JSON in, one out, closed. `eusafe --get` is this same program asking the running one; it starts no
window and opens no vault itself. The question is `LockModel.SecretAsk`, shown by `SecretAskDialog`.

**The rules it keeps.**
- Every call is asked about. There is no tick, no "for a minute", no "until it locks": a command that has the value
  keeps it, so each giving is a decision. Nobody answering for a minute is a no.
- One entry, named exactly (its whole name, any case, or its id), among the vault's own, not archived. Never an
  entry of a shared collection (a member could plant one under a name a script asks for).
- Never the private half of an SSH key: the agent's promise (§14.21) is that it does not leave eusafe.
- Locked: the window comes up to be unlocked and the command waits (45 s).
- With the switch on, closing eusafe's window puts it away instead of ending it, as for the agent.

**Hostile pass.**
- *A program guessing at names.* "No such entry", "two entries of that name", "no such value", "the person said
  no" and "nobody answered" are one answer to the command, in the same words. Time would still tell them apart (a
  miss answered at once, a hit after the person's press), so a miss is shown in the window too ("A command asked
  for something eusafe does not have", with the name it asked for) and its answer is held until that is closed or
  a minute has passed. The test measures both waits. The person, for their part, sees every guess.
- *A program asking in the person's name.* Any program of this account can run the command; that is what a
  terminal command is. What stands against it is the question itself, every time, naming the entry, the value and
  what ran it: the program at the other end of the socket and those that started it, read from the kernel's own
  tables (`ss`, `/proc/<pid>/exe`, `/proc/<pid>/stat`), never from what the program says. That names what RAN, not
  who wanted it: a hostile program can have a shell run the command, or cut itself loose so that the list ends at
  the system's own first program. So the dialog's last line is the rule: give it only if you ran it just now. A
  person who presses yes to a question they did not cause has given the value away; nothing here can stop that,
  and the page says "there is no way to make it stop asking" so that nobody expects a quieter mode later.
- *A program asking over and over* would hold the window (each question is in front of everything). Every
  question has "and switch this off": that answers no, turns the setting off and takes the socket away at once.
  At most 4 commands wait at a time; the rest are closed.
- *Racing the person's own command.* A hostile program that asks at the moment the person runs their script puts
  a second question behind the first. They are shown one at a time, each with its own "what ran it"; two
  questions for one command is the sign.
- *The value afterwards.* On the terminal it stays in the scroll-back; in a script it is in a variable, perhaps an
  environment that child programs inherit. eusafe cannot take it back; the question says so. Use it as
  `"$(eusafe --get …)"`, not printed bare.
- *Locked between the yes and the giving:* nothing is given (tested). *A request that is not one, or never ends:*
  refused or closed, nothing asked (tested).
- *The question while eusafe locks:* closed as a no, with every other question (`closeAsks`).

**Not built:** writing a value (the command only reads); notes and web addresses as values; a list of entries
(that would be the name oracle the rules above close); starting eusafe from the command when it is not running.

**Run:** `SecretDoorTest` (6, over the real socket through the command line's own code: a yes and every call
asking again; every refusal alike and each waiting; locked; the SSH key and the switch-off press; switched off and
bad requests; what ran it, from the real /proc). **Never tried:** the installed `eusafe --get` in a real terminal
(how long the program takes to start), the question seen on a screen, `ss` naming the asker on Jim's computer.

### 14.28 Trusted people: the 24 words in pieces, 2026-12-21

Jim, 2026-12-21: yes to (d) of §14.22, "the 24 words split so any k of n rebuild them, no server, no asking or
waiting". Design first, a hostile read of the design, then the build and a hostile read of that.

**The promise, and what it is not.** The person cuts their 24 words into n pieces and hands one to each of n
people. Any k of them, together, rebuild the words; fewer learn nothing about them. It is for the day the person
cannot do it themselves. It is NOT emergency access as the paid managers sell it: nobody is asked, nobody is told,
there is no waiting time and no way to refuse. What stands where the wait stood is that k people must agree. And
it cannot be taken back: a piece stands for the words for as long as the vault lives.

**The design.**
- *What is split:* the 32 bytes the 24 words stand for (not the words as text, not a key derived from them): what
  comes back is the same words, and everything the words do today (Recover on any device, `Recover.java` without
  eusafe) works with them unchanged.
- *How:* Shamir's scheme, one polynomial of degree k−1 per byte over GF(256) (the AES field), the byte as the
  constant term, every other coefficient fresh from the system's random source; piece i is the 32 values at x = i
  (1..n, never 0). 2 ≤ k ≤ n ≤ 15. k = 1 is not offered: that is the recovery sheet.
- *A piece* is 40 bytes: k and n; which piece; two random bytes naming the set (pieces of different sets are never
  mixed); the 32 values; two bytes that check the WHOLE (HKDF of the 32 secret bytes, the same on every piece: a
  rebuild knows that it fitted); two bytes that check THIS piece (a slip in writing is caught on its own piece, by
  name, before anything is combined). Written as 30 of the recovery words' own word list: the same paper habit,
  the same typing field, four letters of a word enough.
- *Where the pieces live:* nowhere in eusafe. They are made after a fresh unlock, shown one at a time as the
  words are (not copyable, paper first; a text file per piece behind "More", with its warning), and let go of when
  the page is left. eusafe keeps no note that pieces were made, how many, or for whom.
- *Rebuilding:* wherever eusafe asks for the 24 words to bring a vault to a device (first page › I already have a
  vault; the damaged-device page): "The words were left with trusted people". Each piece is typed, checked and
  named as it is read ("Piece 2 of 5 is here"); with k of them the 24 words are filled into the page's own words
  field, and everything after is exactly as if they had been typed. The vault's files are still needed, as always.

**Hostile read of the design.**
- *Fewer than k pieces.* For the 32 bytes: nothing, in the strict sense (every secret fits any k−1 pieces equally).
  The whole-check gives 16 bits of a one-way value of a 256-bit secret to anyone with one piece: it narrows a
  search of 2^256 to 2^240 and is of no use. k−1 people who also hold the vault's files are where one person
  with the files and no piece is.
- *k people who agree behind the owner's back* open the vault (with its files). That is the feature. The page
  says it in those words before the pieces are made, and again as "With 2 needed, any two of them who meet are
  enough".
- *One of the k cheating at the rebuild.* Whoever runs the rebuild sees every piece typed into it, and so the
  words. Someone who brings a false piece of their own and watches the others type theirs leaves with the words
  while the others see "these pieces do not fit together". No scheme without a trusted dealer present closes
  that; meeting on a device of the family's, not of one holder, is the advice. On the rebuild itself since
  2026-12-22 (§14.29).
- *A changed or miswritten piece.* A slip: caught on that piece (16 bits), by its number. A piece changed by
  someone who can redo its own check: the whole does not fit, and the rebuild says so without saying which. Two
  pieces with the same number: one is used; if they differ the whole does not fit.
- *Pieces of two sets, or of two vaults:* refused in words before anything is combined (the set's two bytes, k, n
  and the whole-check must all agree). Sets made twice for the same words do not mix either.
- *Taking a piece back.* Impossible, and nothing may pretend otherwise: new pieces do not cancel old ones; only a
  new vault with new words does (and then every device and the paper change too). Said on the page before the
  pieces are made, in a warning.
- *The owner forgets who holds what,* because eusafe keeps no note. Chosen: a note inside the vault would be read
  by anyone the vault is opened for (a border, a shared device), and would name the people to lean on. The person
  can keep their own note in an entry if they want one.
- *The rebuilt words on the screen.* They land in the words field, hidden as typed, with its eye: the person at
  that device can read and keep them. From then on that one person holds what k held. Inherent in "the same 24
  words come back"; a scheme that opened the vault without showing words would need the vault to know the pieces.
- *The paper.* 30 words from the same list as the 24: someone who finds one piece learns that an eusafe vault has
  trusted people, and the piece's own line says how many are needed. The text file adds where the vault's files
  were and the vault's number: useful to the holder, and to a finder. It is behind "More", with a warning.
- *A weak random source* would make pieces guessable: the system's `SecureRandom`, as for the words themselves.

**Built** (after the above): `Pieces` (eusafe-core: `split`, `read`, `join`; constant-time field arithmetic; a
piece's `toString` never prints its words), `PiecesPage` (Settings › Recovery › Trusted people: how many and how
many needed, with what that means in words; the warning; a fresh unlock; one piece at a time; "Check a written
piece"), `PiecesRebuild` (on Recover and on the damaged-device page).

**Hostile read of the build.**
- *The page left open with pieces on it:* they are wiped when the page goes (and the vault's lock closes the page).
  The words of a piece are strings while shown, as the 24 words are.
- *A person who taps through without writing:* each piece has its own page with "Written. Next: piece 3", and a
  check field that says "Piece 2 of 5, written down right". It is not forced (the 24 words' own test is not
  either).
- *k of n chosen badly:* the line under the two numbers says what the choice means ("1 piece may be lost and the
  words can still be rebuilt", "Every piece is needed: if one is lost, the others rebuild nothing").
- *Rebuild: the same piece typed twice* counts once and says so; *a 24-word phrase typed into the piece field*
  says "a piece is 30 words, and this is 24"; *enough pieces* fills the words in and the page goes on by itself
  when its other steps (where the vault is, the PIN) are done.

**Not built:** a piece sealed to a trusted person's own eusafe (through sharing, §14.11) in place of paper; a
printed sheet per piece through the printer (the text file is the way to a printer for now); pieces of anything
but the 24 words; any note in the vault of who holds one.

**Run:** `PiecesTest` (6: any k of n and nothing less, every subset; the smallest and largest sets; thirty words
read back as a person types them; a wrong word caught on its own piece, 300 single-word changes; two sets and a
forged piece refused; one piece of two spread over every value). **Never seen:** either page on a screen; a real
rebuild by people with paper.

### 14.29 The rebuild says how many people it takes; shared collections cost nothing when nothing moved, 2026-12-22

Jim, 2026-12-22: "All recommendations good. Undone stuff should be done."

**Trusted people: the rebuild says how many are needed.** Wherever the pieces are typed (first page › I already
have a vault; the damaged-device page), phone and computer alike (`PiecesRebuild`, eusafe-ui):
- before any piece: "Each trusted person holds one piece. The first piece typed says how many of them are needed."
- from the first piece on, in place of the bare count: "3 of the 5 people who hold a piece are needed, each with
  their own. 1 piece is here: 2 more people to go." (`piecesNeeded`; "All 3 people …" where every piece is needed).
  The figures are the piece's own (every piece of a set carries k and n), so nothing is said that the paper does
  not say.
- and the advice §14.28 had only in this file: "Whoever holds the phone or computer this is done on sees every
  piece typed here, and so the 24 words. Do it together, on one that belongs to the vault's owner or their family,
  not on one holder's own." (`PIECES_WHERE`). Jim, 2026-12-22: this line stays on the page.

**The other open points of the 2026-12-21 round, as answered.** Each had its recommendation in this file; "all
recommendations good" settles them as recommended, and nothing else was waiting:

| Point | Recommended | Now |
|---|---|---|
| The rebuild says who sees the words (§14.28, "one of the k cheating") | say it on the page | built, above |
| The terminal command: a quieter mode, a tick to stop it asking (§14.27) | no: every call is a decision | stays: there is none, and the page says there never will be |
| The terminal command: writing values, listing entries, starting eusafe (§14.27, "Not built") | no | stays not built (a list is the name oracle the rules close) |
| Travel: taking shared collections along; a "take these" mark kept on entries (§14.19) | no: a mark on what stays says a trip was prepared | stays not built |
| Travel: a switch for it in eusync's own settings (§14.25) | no: it could be on while eusafe holds everything | stays asked by eusafe only |
| A QR code for the hand-over, with the camera permission (EUSAFE_HANDOVER, question 2) | not now | stays not built |
| eusafe's window as a tab in other apps (FOR_JIM_DECISIONS) | leave it out | stays out |
| A piece sealed to a trusted person's own eusafe; a printed sheet per piece (§14.28, "Not built") | later | stays later: paper, and the text file behind "More" |

**Shared collections and eusync's cheap look.** What two people share through a room of eusync's
(`with/<room>/<collection>/<device>.eushare` in eusafe's carry folder, carried by eusync's `PeoplePass`) was the
one part eusync's cheap look (docs/EUSYNC_SPEC.md §11, 2026-12-21) had left as it was: every timed look, every
15 minutes, listed that room's `eusuite/` folders, moved or not. (Collections inside the vault's own folder,
`vault/shared/`, go with the vault's pass and were cheap already.) Now a timed look runs that pass only when

1. the storage's change feed named a file of eusafe's in that room, or one of the cheap look's belts wants a
   full look (a feed not yet proven for that storage, a look still owed, every 8th look, two hours), or
2. something of eusafe's for that room waits on the device: a collection file whose size or time is not the one
   last agreed (`PeoplePass.waiting`; eusafe's folder is asked for names, sizes and times, no file is opened, no
   network).

Otherwise nothing is listed and nothing is asked of the storage: the one small request the look already made
for everything else covers it. eusafe's own side was already right for this and is now held to it by a test:
a look, a refresh, a lock and an unlock with nothing new write nothing into the carry folder, and every change
to a shared collection (a share, an edit, a removal) changes a file there at once, so it goes with the
next look and never waits for a belt (a member's yes to an offer is kept in their own vault and puts nothing in
the room). eusafe itself still touches no network; not a line of eusafe's own code
changed for this, only eusync's.

*Kept exactly as it was:* what a room holds past the pass's bounds (more than 256 files a collection, a file
over 8 MB, more than 32 MB new in a pass) is left where it is and said in the history; such a look stays OWED,
so the next one is a full look again, as every look was before. A sync somebody asked for, the six-hourly pass,
a room's own button and WebDAV rooms (no feed) look in the folders as before. A room's new name reaches eusafe's
room list at the next pass that runs (at the latest the belt's), no longer every 15 minutes.

**Hostile pass on this stage** (a fresh read of the diff: what can someone do now that they could not before?).
- *Someone with the room's storage (anyone in the room; someone in the Drive account).* They could always put
  files there, change them, or hold back the newest lines, and still can: nothing of that is new. New would be
  making a change that the other devices do not come for. They do not control the feed (it is the storage's
  own list of what changed, asked with the device's own sign-in), and the feed is not believed anyway: until it
  has shown a change from another device in THAT room's storage every look is a full one; a change it failed to
  show ends the trust for three proofs; every 8th look and every two hours is a full look whatever it says.
  The worst a feed that lies can do is delay a line by one belt (two hours at most), once. A removal held back
  for two hours by Google itself is the "whoever carries the files can hold back the newest lines" already
  written in §14.11, with a ceiling it did not have.
- *A change with the same content signature as the agreed one* is skipped by the feed look; a full look skips
  it too (both compare the storage's md5), and what is in the file is sealed and signed by eusafe, which reads
  every line itself. Not new.
- *Flooding a room* (thousands of files, huge files): the bounds are unchanged, and a look that left something
  out stays owed, so the cheap look gives a flooder no way to hide what was left out behind "nothing moved".
  Tested with one file too many.
- *A stolen phone, or a device looked through.* Nothing new is kept. eusync's book for the feed already held
  folder ids and paths for every part; for this part they are the collection ids its agreements already held.
  eusync's run log gains a line every look ("eusafe, shared with people in a room | … nothing waits here"),
  with no room name and no collection id: it says that this device shares through a room, which eusync's
  history said already. FOUND, NOT CHANGED, and older than this stage: **Travel leaves `with/` in eusafe's
  carry folder** (§14.25 says so: "not the vault"). On a device whose owner shares through a room, after Travel
  that folder still holds the sealed lines of every collection carried there, this device's own file among
  them, and the room's name: a file of eusafe's that says there was more than the ticked entries. The lines
  open only with keys the travelling vault no longer has, and they hold no entry names, but §14.19's "no file
  of eusafe's says there was more" is not true there. Closing it means Travel also switching "carried through
  rooms" off for the trip and deleting `with/`, and eusync being asked to send what waits for the room first
  (a removal written a minute before the trip would otherwise not reach the others until the return). That
  changes what Travel does for people who share, so it is Jim's to say (FOR_JIM_DECISIONS).
  Jim, 2026-12-22: yes. Built the same day: §14.30.
- *A malicious trusted person.* The two new lines on the rebuild give nothing away: k and n are on every piece's
  paper. A forged first piece could make the page say "2 of the 3 people are needed" to hurry the others; the
  next true piece is then refused as not of the same set, before anything is combined, and the forger has seen
  one true piece typed: exactly the cheat §14.28 describes, and the reason for the new line about whose device
  it is done on.
- *eusafe not answering, or its door closed.* Not answering counts as "something waits": the pass runs and says
  so itself, as before. Door closed (the person said no to rooms): the pass does not run, as before, and what
  the feed named meanwhile stays owed until it has.

**Run:** eusync-core `CheapLookTest` (two new: a quiet look with a room that carries collections is the one
request and lists nothing, a friend's line wakes only that pass, this phone's own line goes at the next look,
another room's files and the room's name never count as waiting; what was left out keeps every look a full one,
and a feed that hides the friend's write is found out at the belt; the sixty mixed rounds now write shared
collections too), eusafe-desktop `SharedRoomCheapLookTest` (two real eusafes and eusync's real pass over a room
in memory: nothing written when nothing changed across looks, a lock and an unlock; a share, an edit and a
removal each wait at once and go with one pass; only sealed lines in the room), `PiecesPageTest` (the lines'
words, and both pages composed off screen). **Never tried:** anything against Google Drive (whether its feed
shows another ACCOUNT's files in a shared room under `drive.file` is what the proof rule finds out, in the run
log: "has not yet shown a change from another device here" turning into "feed look: nothing moved"); a phone;
either rebuild page on a real screen.

### 14.30 Travel takes what is shared through a room off the device, 2026-12-22

Jim, 2026-12-22: yes to the recommendation of §14.29's hostile pass, "done right rather than fast", and: "make the
return hard to get wrong", "nothing waiting is ever dropped".

**What a person sees.** The same Travel page. On a device where sharing through a room is on, it has one more
part, "What you share through a room": sharing through a room is switched off on this device for the trip and its
folder is taken off with the rest; eusync first sends what was last changed; if it cannot, the person is told and
nothing is taken off unless they say so; while away nothing the others change arrives and nothing leaves, and the
others and the person's other devices go on as before. "Coming back" says that once the vault is back, eusafe's
first page offers to switch sharing through a room on again. If eusync could not send (no network, an older
eusync, no answer), Travel stops with nothing taken off and says which of the three it was, that what was changed
may not have reached the others, that it is not lost (it is in the vault's folder and reaches them when sharing
through a room is on again) and that until then they do not have it. Three ways on, one under the other: "Try to
send it again", "Take them off without sending it", "Not now". Coming to the page again does not repeat what an
earlier visit was told. On return, with the vault back, the first page has a row in the accent, "Sharing
through a room is off on this phone: switch it on again", and the pages of Sharing ask the plain question in the
words of that case ("Switch sharing through a room on again?"). One press; what was shared comes back by itself.

**What happens, in this order** (`LockModel.travel`, after steps 1 of §14.25):
1. eusync is asked to send what eusafe shares through rooms, now (eu-common `VaultCarry.PEOPLE`, new; phone
   `VaultDoor`: a whole run of every room with its own storage; computer `DeskVault` and `syncPeopleNow`: the people
   pass of each such room). Its answer has a new word, `people`: true while a collection file in eusafe's folder
   has no agreement or is not as agreed (`PeoplePass.waiting`, the cheap look's own question, no network). Travel
   goes on only on `people == false`, said after the pass. No answer, an answer without the word (an older eusync)
   and `true` each stop Travel with nothing changed, `travelWaits` set, and the choice above. This is after the last
   look of the vault, so nothing is set down for the room after it.
2. eusync is asked to LEAVE, as before.
3. Sharing through a room is forgotten on the device (`LockPlatform.forgetPeopleCarry`: the phone's wish is
   removed, `CarryWants.forget`; the computer's two marks `carry/with/.on` and `people-carry-asked` are deleted), the
   open vault stops reading the rooms' folder, and `with/` is deleted whole (`CarryFolder.dropRooms`,
   `LockPlatform.dropRooms`: also where eusync has since been removed and an old folder stayed). FORGOTTEN, NOT
   "NO": a "no" the person never said would be a mark of its own, and would never be asked about again. A "no" that
   was said stays a no (the folder still goes). If the folder cannot be removed, sharing through a room is switched
   on again, eusync is told to TAKE, and Travel stops.
4. eusync is asked to LEAVE once more. It now finds `with/` closed to it and forgets its people agreements, file
   and all (phone `RoomSync.forgetPeople`, computer `DeskVault.forgetPeople`: only while it has left AND eusafe lets
   it carry nothing of `with/`; an eusafe that does not answer is not "closed"). The same is done at each run's
   people pass while both hold, in case this ask did not arrive or a pass under way wrote them back.
5. The record lets go of the folder and the vault is cut down, as before; then the carry folder is swept of the
   vault and of `with/` once more (a pass of eusync's under way at step 3 could have set a file down since).

Step 3 is before the cut-down on purpose. A device stopped between the two holds its whole vault with sharing
through a room off: the first page says so and one press puts it right. The other order could leave a small vault
beside a folder that says there was more.

**The return is read from the vault, not from a note.** Nothing on the travelling device records that there was a
trip. `LockModel.roomsToSwitchOn` is true when eusync is on the device, the question was never answered there, and a
person kept in the vault has a room chosen. A travelling vault holds no person, so it shows nothing; the moment the
vault is back it shows. The same holds on a device that is new to the vault, which is how a return on a different
phone is not got wrong: it offers the same press. Switching on is the ordinary yes: eusync names the rooms again at
its next pass, brings the rooms' files, and eusafe sets down for each room what it holds that the room does not
(`ShareBook.stepOne`, unchanged), whichever device wrote it. So a line that was taken off unsent reaches the others
from whichever of the person's devices switches sharing through a room on first.

**Found on the way, and closed: the phone's door let `with/` through whenever it was open for something else.**
§14.11's rule ("until yes, eusafe reads and writes nothing under `with/`; on the phone the family door is not
opened for it") held only while nothing else kept the door open. With Protect's "Carry with eusync" on, or the vault
kept with eusync, the door was open whole, and eusync's people pass named every shared room in `with/` and brought
the room's collections there, yes or no. After Travel on such a phone it would have written the room's name back
at its next run. Now (eu-seam `EuCarry.setWithout`, `NOT_MARK`; eusafe `CarryWants`): while the door is open for the
backups or the vault and sharing through a room is not on, `with/` is kept out of it (not listed, read, written or
deleted) and hello says `carryNot:with/`; eusync's phone then treats eusafe's shared rooms as not carried
(`SeamCarryPort.eusafe`). The door is settled again each time it answers, so an eusafe updated over an older one is
right from its first answer. An eusync from before this, beside the new eusafe, finds its writes into `with/`
refused and says in its history that eusafe's pass in the room stopped; the two are installed together.

**Hostile pass.**
- *A seized device after Travel: what still says it shared anything?* In eusafe: nothing. No `with/`, no mark of
  the switch, no person, collection or room in the travelling vault; the flow test reads every file of eusafe's and
  of eusync's keeping for the room's name, its tag and the collection's id, and finds none. In eusync: its people
  agreements are forgotten (step 4). What stays, and is not hidden: eusync still lists the shared room itself (it
  is a room of eusync's, with the person's files in it, and nothing of eusafe's); eusync's history keeps its rows
  "eusafe, shared with people here: ..." for that room, with the collection files' paths, and its run log its
  lines; its book for the changes feed keeps the ids of folders in the room's storage, which is what the device's
  own sign-in can list there anyway; and its agreements for the VAULT (§14.25, kept so that the return brings it
  back) name the vault's files, among them `shared/<a collection's id>/…`, so they say that the vault held shared
  collections, by id only (seen in §14.31's run on the computer; the first write-up of this section left it out). As §14.25 says of the vault: Travel hides entries from a look through eusafe
  on this device; it is not a claim that the device never had more. Jim, 2026-12-22: eusync's history is left as
  it is after Travel.
- *A half-done Travel.* Stopped before step 3: nothing changed (each refusal says so; tested for offline, an older
  eusync, no answer). Stopped between 3 and 5 (tested by making the record unwritable once): the vault is whole,
  `with/` is gone, the first page offers the switch, Keep it with eusync takes the vault again, and Travel can then
  be done whole. Stopped inside the cut-down: §14.19's "not finished" as before, with `with/` already gone.
- *A return on a different device.* Tested: the first device travels with a line unsent by choice and is left as
  it is; a phone new to the vault brings the vault with the 24 words, shows the offer, and after the one press the
  line reaches the other person from there.
- *Nothing waiting dropped.* A line is never only in `with/`: eusafe writes it to its own copy first and the
  vault's folder holds every line of every collection the device can open, which Travel checks line by line before
  anything is removed (§14.19). The lines of collections the device cannot open came from the room's storage and
  are still there. "Without sending it" therefore delays and never loses, and the page says who waits for what.
- *A pass of eusync's in flight while the folder is removed.* The second sweep (step 5) and the run-time forgetting
  (step 4). On the phone the door refuses `with/` from the moment of step 3, so nothing can be written after it.
- *eusync asked PEOPLE by another program.* It sends what is waiting to where it was going anyway. Nothing new.
- *The person adds someone on the trip and says yes to the question.* Then sharing through a room is on again on
  the travelling device and eusync names the rooms there. Their own act, after a plain question; not prevented.
- *Rooms eusync no longer carries.* Their folders in `with/` are deleted without a send: there is no room to send
  to, and their lines are in the vault's folder like the others. The same where eusync itself has been removed
  from the device since: nothing can be sent and nothing is asked; the switch is forgotten and the folder goes.

**Not built.** Travel does not clear eusync's history or run log (Jim, 2026-12-22: it stays so). Nothing reminds of the return besides the row
and the question, both shown only once the vault is back.

**Run:** eusafe-desktop `TravelRoomsFlowTest` (4, new: two people's real eusafes, eusync's real vault pass and
people pass, the record's and the room's storage in memory. One: a change made a moment before the trip is sent
first; after Travel no file of eusafe's or of eusync's keeping names the room, its tag or the collection; the
other person has the change; nothing comes back through three runs, a look, a lock and an unlock; on return the
first page and the question say it, one press brings what the other changed meanwhile, and it goes both ways
again. Two: offline, an older eusync and no answer each stop Travel with everything as it was and the words on
the page; "without sending it" goes on; a phone new to the vault shows the offer and the unsent line reaches the
other person from there. Three: a Travel stopped between the rooms and the cut-down. Four: the computer's two
marks. The pages' words are read from the pages composed off screen), eusafe-core `CarryFolderTest` (one new),
eu-common `VaultCarryTest` (one new), eu-seam `EuCarryDoorTest` (3, new: what a door kept out of `with/` lets
through), eusync-core `CheapLookTest` (one new: a part not carried here is not named, and what moved meanwhile is
owed). Whole suites the same day: eusafe-core 412, eusafe-desktop 166 (4 skipped: three that need a browser or a
stand-in server started by hand, and the store's pictures), eusync-core 325, eusync-desktop 18, eu-common 251; no
failure. Both phone apps compile. **Stood in for, not run, on that day:** the eusync APPS' own halves around the
passes (the phone's `VaultDoor`, `RoomSync.forgetPeople` and `SeamCarryPort.eusafe`; the computer's `DeskVault`
and `syncPeopleNow`). Closed the same day: §14.31. **Never tried:** a phone; the installed eusync running beside
the installed eusafe; Google Drive; any of these pages on a real screen.

### 14.31 eusync's own halves of Travel are run by the tests, 2026-12-22

Jim, 2026-12-22: "the left undone stuff should be closed up while at it". §14.30 ended with what was stood in
for: the eusync apps' own parts around the passes, and the phone door's wiring. They are run now. Two answers of
Jim's the same day are recorded where they belong: the advice line on the rebuild page stays (§14.29), and
eusync's history is left as it is after Travel (§14.30).

**How they were made runnable.** The parts that decide were moved out of code that needs Android or a window
into plain Kotlin that the phone, the computer and the tests all run. Nothing a person sees changed by the move.
- *The phone's door* is `CarryDoor` (eu-common): what `carryList`, `carryRead`, `carryWrite` and `carryDelete`
  answer for a folder and a door that is on, narrowed to one part or kept out of one, what hello says, and how
  eusync reads a hello and a listing. eu-seam's `EuCarry` keeps the three switches in the phone's preferences and
  packs the answers into a Bundle; eusync's `SeamCarryPort` reads them with the same class.
- *Which wish opens the door* is `CarryWishes` (eusafe-core): Protect's backups, the vault, and what is shared
  through rooms, with the door narrowed to `with/` or kept out of it. The phone's `CarryWants` is that class over
  its preferences and `EuCarry`'s switches.
- *eusync's answer to eusafe's ask* is `VaultAsk` (eusync-core), one for the phone and the computer: CARRY, LEAVE,
  TAKE, PEOPLE, how it stands, whether something shared waits, and the forgetting of the people agreements. The
  phone's `VaultDoor` and the computer's `DeskVault` each give it a `Host`: their store, their way of starting a
  run, their way to eusafe's folder. A room's pass as an app makes it is `PeoplePass.carry` for both.
- *The computer's eusync on settings of a test's own.* `DeskPrefs`, `DeskSuite` and the family socket already go
  by `XDG_CONFIG_HOME`, `XDG_DATA_HOME` and `XDG_RUNTIME_DIR`; one file does not (eumeter's settings folder, where
  eusync writes the names it goes by, is found from the home folder itself). eusafe-desktop's test task therefore
  gives every test fresh folders for all four, the home folder included, and `TravelRoomsWiringTest` refuses to
  run anywhere else. `SyncManager` takes a storage and the answer to "is there a connection?" from whoever makes
  it (the program gives neither); eusafe's two asks are answered by `SyncManager.serveEusafe`, which the window
  runs and the test runs; `DesktopPlatform` takes the path of the eusync program it may start, and the test names
  one that is not there, so no test can ever start the installed eusync.

**What is run.**
- `TravelRoomsWiringTest` (eusafe-desktop, 5): the travelling device is this computer and every program in it
  is the real one. The installed eusafe's own platform, on the folders the environment names, asks over the real
  family socket; `DeskVault` answers from `DeskPrefs` and eusafe's folder; `SyncManager` runs the vault's pass
  and the room's pass through its own `carry`. The three paths of §14.30 (the whole trip and the return; every
  "cannot send" and the person's choice, with the return on another device; a Travel stopped half-way), and two of
  its own: the asks cross the socket and are counted, eusync's history says what it carried and the room is still
  eusync's; with no connection eusync starts no run, says so in its own line, nothing reaches the room, nothing is
  taken off, and the same press goes through once the connection is back. The other person is a phone.
- `TravelRoomsFlowTest` (eusafe-desktop, 6): the same three paths with a phone travelling. eusafe's five calls
  are `AndroidPlatform`'s lines with the Context taken away, over the real `CarryWishes`; eusync reaches eusafe's
  folder only through the real `CarryDoor` as a `PortTree`; eusafe's ask is answered by the real `VaultAsk`, with
  runs started on a queue of their own as WorkManager starts them. Two of its own: a room this phone was removed
  from; and the door through a trip as eusync sees it in hello (whole, closed, the vault again with `with/` kept
  out, during which eusync's runs write no room's name there, whole again after the one press). And the
  computer's two marks, as before.
- `CarryWantsTest` (the phone app's own unit tests, 4): `CarryWants`, `EuCarry`'s switches and door, and
  `FamilyOffers`' hello, as compiled for the phone, on a Context that holds preferences in memory and a files
  folder on disk: a new phone offers nothing; the door through a trip as eusafe's calls set it, read and written
  through; sharing alone shows the rooms and nothing else; an eusafe updated over one whose door was on for the
  backups is right from its first hello.
- `CarryDoorTest` (eu-common, 5), `CarryWishesTest` (eusafe-core, 7), `VaultAskTest` (eusync-core, 7): the rules
  each on their own, the door on real files.

**What this found, fixed.**
1. *A room this device was removed from.* The phone's eusync runs no pass for such a room, and it also left the
   room out when asked whether something shared waits. So with a change unsent for that room, eusync answered
   "nothing waits" and Travel took the change off the phone without the person's choice. `VaultAsk` counts such a
   room: nothing is started for it, what waits still waits, and Travel says "could not send" and asks. The line
   is not lost either way (it is in the vault's folder), but §14.30's rule is that nothing unsent goes unsaid.
2. *An eusafe that does not answer.* The phone's code said in a comment that it counts as waiting, and answered
   "nothing waits". It counts as waiting now, as on the computer a folder that cannot be read does.
3. *Two asks close together on the computer.* The vault's "asked" mark was taken down when a run STARTED, so a
   second ask that came before the first run began was unsaid for the moment between the two runs, and eusafe,
   which waits while eusync says "running", could read that moment as the end. It is taken down when the run for
   the latest ask ends. Both asks are answered by one collector each, never restarted by a new ask.
4. *In the test, not in a program:* asked for the vault without any pause (every 15 ms), the real eusync is
   "running" without end, rightly, and eusafe's wait for a run to end before it writes a vault into eusync's
   place then times out. The stand-in had hidden that. The tests ask as the page does.

**What is still not run by any test**, plainly. On the phone, the Android layer under the plain parts: the
packing of an answer into a Bundle and the check of the caller's package (`EuCarry.answer`, `FamilyOffers.answer`),
the calls across the family's door (`EuSeam`), `AndroidPlatform`'s five lines (they are copied in the test, not
called), `VaultDoor`'s `Host` (the phone's store, its work queue, its network check) and the lock and history
lines of `RoomSync.syncPeople`. On the computer: the one line in the window that starts `serveEusafe`, the one
line of the socket's handler that hands `vault` to `DeskVault` (the test writes the same line), and the real
storages (Google Drive, WebDAV) and the real connection check. **Never tried:** a phone; the installed eusafe and
eusync together in Jim's own session; Google Drive; any of these pages on a real screen.

**Run, the same day, whole suites, none failed:** `:eu-common:test` 261, `:eusafe-core:test` 419, `:eusync-core:test` 332, `:eusync-desktop:test` 18, `:eusafe-desktop:test` 173 (4 skipped: the ones that need the browser, a stand-in server or the store pictures), and the phone unit tests `:eu-seam:testDebugUnitTest` 8, `:eusync:testDebugUnitTest` 6, `:eusafe:testDebugUnitTest` 34.

### 14.32 A lock and what is asked after it keep their order, 2026-12-23

`:eusafe-desktop:test` failed in most runs of 2026-12-22 and 23, one or two tests, different ones each time, most as a wait of 20 s that
never came true ("never: open again" after a lock and the right passphrase). It was not the machine's load.

**The cause, in the model (`LockModel.lock`).** A lock empties the page at once and wipes the key "as soon as
running vault work lets go", in a turn of its own. Nothing said that this turn came before the turn of an unlock
asked AFTER the lock. Where it came later, the unlock opened the vault and the lock's wipe then closed it again:
the right passphrase, a locked page, no word said. And the last part of the wipe (what is shown emptied, the page
set to locked, the opened files removed) was done after the vault's turn had been given up, so it could land on a
vault opened in between even where the turns did keep their order. A second fault of the same kind: `busy` was
counted and said in two steps, so a work ending on one thread could say "not busy" over a work just asked on
another, and whoever waited for "not busy" went on too early.

**Could a person have met it?** By the code as read, not by hand. The windows give the model one thread
(`MainScope` on the phone, the window's own scope on the computer), on which turns keep the order they were asked
in; the tests give it several (`Dispatchers.Default`), and that is where it was met. The one way left on one
thread needed a file opened from the vault, a lock, and an unlock that ended within the few milliseconds the
removal of the opened copies takes: no finger is that fast. It was the model leaning on its caller's thread for
something a vault must hold by itself, and it does not lean on it any more.

**The fix.** Every lock and every work takes a number as it is asked. A lock leaves the number of its wipe as
due. Whoever holds the vault's turn next and was asked after that lock does the wipe first: a later work, and a
later save that answers its caller (`saveNow`, `changeNow`: autofill's sheet, the browser's bridge), so nothing
is written with a key the person has already locked away. What was asked BEFORE the lock still ends first, as it
always did: no save is dropped. The whole wipe is inside the vault's turn. `busy` is counted and said as one step.

**Pinned.** `DoorTest.anUnlockAskedAfterALockIsNotUndoneByThatLock` gives the model its turns in the worst order
on purpose (the lock's own turn held back 1.5 s, the unlock's at once): it stays open and can be written, three
times over; a lock with nothing after it still wipes and nothing is written from the lock on; a wrong passphrase
after a lock opens nothing and leaves no earlier key behind. It failed on the code of before ("it stays open
expected:<Open> but was:<Locked>") and passes now.

**A wait that gives up says where everything stood.** Every wait of these tests (`waitFor`, `until`, 23 of them)
now writes every thread of the test's process, with what it was doing, into the test's error output when it runs
out (`Stuck.kt`), so the next "never: …" explains itself.

**Another "never: open", 2026-12-24, and this time it was the test.** One whole run of `:eusafe-desktop:test` in two
failed `TravelRoomsFlowTest.whatCouldNotBeSentIsSaidAndNothingIsTakenOffWithoutThePersonsChoice` with "never:
open" after 20 s in which no thread was at work; given the paragraph above it was not put down to chance. Read
against the model: no lock is asked on that device in that test, so the numbering of locks, the lock on the page
that offers an easier way in (§14.35) and the phone's `stillOpen` are not on its path. What is: the test's
`join` (a second phone of the same person) asked eusync to bring the vault and gave the 24 words at once. A
phone's eusync runs what it is asked on a queue of its own and answers before it has run; the words were always
given with nothing of the vault in eusafe's place yet (the test's own count of key ids there was 0 in every run,
passing or not), and the run usually won the few milliseconds to the model's look at the folder. Lost, the model
found no vault there, asked eusync, heard that the record holds one, and rightly refused to write a new one
over it ("eusync hasn't said yet whether your record already holds an eusafe vault…"): a refusal leaves the
page where it was with nothing running, which is exactly what the 20 s showed.
**Shown:** with the test phone's eusync slowed by 400 ms and nothing else changed, the old `join` failed with
the same words in the same place (1 run of 1); with `join` waiting until the vault is in eusafe's place before
the words are given, it passed (1 of 1). Unslowed, the old `join` did not fail again in 20 runs of the class
(10 of them beside sixteen busy threads and another test process) nor in 4 whole runs of the module run two at
a time: 1 failure in 6 whole runs in all. **Fixed in the test, and pinned there:** `join` waits for the vault,
and the test's second phone now has an eusync that takes 400 ms to start, so the old `join` would fail every
time; a wait that runs out there says how the device stood at that moment. *Could a person meet it?* Only by
giving all 24 words before eusync has brought the vault, and then they read that sentence and try again;
nothing is written. `changeFolder` waits for a vault that eusync says is on its way; `establish` does not.
Proposed, not built (the model is three helpers' file this week): the same wait there.

**And a second one in the same class, found by those runs** (2 of 30 runs of the class, "eusync carries the
vault again"): after a Travel stopped half-way the device's record still names eusync, so the test's wait for
"kept with eusync" was over before eusafe had told eusync to carry the vault again, and the next line looked at
once. With eusync's answer to that telling slowed by 400 ms the old wait failed (1 run of 1); the wait now also
waits for eusafe's own asking, and passed slowed (1 of 1), and that failure did not come back in 30 more runs of
the class, 20 of them beside the busy threads. One of those 20 failed two other lines instead, which no run
without the made-up load has: a press of "Keep it with eusync" made while eusafe was still at something (the
model takes no such press, and the page does not offer it then), and a run that eusync was asked for while
there was no connection and that came to its turn only after the connection was back, so it sent what the test
says still waits. Both are waited for now (`settled` before the press; `atRest` before the connection returns). With
all four waits in, at the committed state: 20 runs of the class of 20 beside the busy threads, and 3 whole runs
of the module of 3 (220 tests each), none failed; and the old `join` against the slow phone fails every time
with the model's own sentence in its words ("never: open: ada2 stands at Recover | notice=eusync hasn't said
yet whether your record already holds an eusafe vault…", eusync's answer `stored=true`).

**A second cause, in the tests only, found by the runs that proved the first.** Two of the browser bridge's
tests look through an answer for a made-up secret made of digits (a card's "737", a PIN's "9731"). An answer
rightly carries the entries' own names, 32 random letters and digits new in every run, and "737" turns up inside
one by chance about one run in thirty: `BridgeHostileTest` then said "a list … carries "737"" over the name
"9737c290…". No value was ever in the answer. The names are taken out before the looking (`Leaks.kt`,
`withoutIds`), in the 13 places that look for digits.

**A third, in one test only.** `HandoverFlowTest`: a new device that nobody answers says so on its page and
then takes its ask back as it ends, a moment later; the test read the file the instant the page had changed, and
once in nineteen runs was there first. It waits for the file now.

**Run, 2026-12-23, the whole `:eusafe-desktop:test` (177, 4 skipped as before), one call at a time:** 28 runs in
all. Before all three were fixed (the model's fix in every one): 19 runs, 17 clean, and the two that failed were
the second and third causes above, once each, neither at a lock. With all three: 9 runs in a row, none failed. `:eusafe:testDebugUnitTest`
37, none failed (the model is compiled into the phone app too). **Never tried:** a phone, or the installed eusafe
in a window; nothing a person does there was changed.

### 14.33 A fresh reader's pass over §14.32, and what it found older, 2026-12-23

A reader who had not seen the work went through §14.32's change read-only. Each finding was checked by reading
and, where a test could be made to show it, by a test that failed on the code of before. All seven stood.

**New with §14.32, put right.**
1. *The key could be wiped on a caller's thread.* A save that answers its caller (`saveNow`, `changeNow`: the
   browser's bridge, a sheet) and was asked after a lock did that lock's wipe itself, on the caller's thread,
   while the model's own thread might be sealing an unsaved editor's text. The vault's key was checked ("not
   wiped") and then copied, two steps: the seal could copy zeros or half the key, and the draft opened with
   nothing afterwards. Two changes, for two reasons. (a) Such a save now writes nothing and answers "locked"
   WITHOUT wiping: the wipe touches the key and every page's state, and belongs in the model's own turns, where
   everything else that does so runs; the lock's own turn does it. (b) In eusafe-core every use of a key's bytes
   is one step with its wipe, whoever calls: `VaultKeys.secretKey`/`wipe`, the owner's sharing keys
   (`ShareIdentity.sign`, `agree`, `collectionSeed`: an agreement made with a half-wiped key would seal a
   collection's key under a secret that can be guessed), and the backup keys (`ProtectKeys`, which had no mark
   of being wiped at all: used after a wipe they sealed, named pieces and were written to the device's keeping as
   zeros; they refuse now). `KeysWipeTest` (eusafe-core): sealers on three threads while the key is wiped under
   them, 1500 rounds; everything that came out opens with the same words' key made again, the rest was refused.
   It is a search, not a proof by order; on the code of before it found a line nothing opens (run once to see).
2. *A lock could be lost.* The number a lock takes and the mark it leaves were two steps; a lock on one thread
   could set its lower number over a later lock's, an unlock between them cleared the mark and opened, and the
   later lock was gone: open, key in memory, after a lock. Number and mark are one step now (`order`), the mark
   only goes up. Found while pinning it, the same family: an unlock asked BEFORE a lock whose turn came after
   the lock's own opened the vault with nothing left to lock it (a work that puts a vault in place though a
   lock was asked after it now does that lock's wipe as it ends); and an unlock that found a vault still open (in
   the middle of a lock on another thread) put its new one over it, the old key left in memory for good (the
   old one is wiped first). `DoorTest.aLockIsNeverLostWhateverTheOrderOfTheTurns`: the orders that can be given
   on purpose with held-back turns, then twelve rounds of a lock on another thread, an unlock in the middle of
   it and a lock after: locked each time, the session let go, the key's bytes zero.

**Older, put right.**
3. *Remove this device could delete a vault that was only here.* Its three refusals (eusync has not taken
   everything; changes that are in no backup folder; the words never written down) read what the pages show,
   which a lock empties at once. Locked while it waited for eusync (up to 30 s) or behind other work, a full
   vault looked empty with nothing waiting, every refusal passed, and the record and the vault on the device
   were deleted (the phone and the computer delete alike; the refusals are the model's, for both). It now refuses
   when locked, "eusafe locked first; nothing was removed.", and judges from the open vault itself.
   `DoorTest.removeThisDeviceAfterALockRemovesNothing`; with the new refusal taken out the test ends with the
   device removed. The same shape elsewhere: the three exports looked at the lock and then read what the pages
   show (a lock between the two gave an empty file, said to be saved); they read the open vault itself now.
   Travel, the folder change, the removal of a PIN or fingerprint already judged from the session or the record.
4. *Protect's keys behind a locked page.* A lock asked while an unlock was still deriving the key took Protect's
   keys and the breach check's run at once; the unlock, ending, handed them over again, and the wipe did not
   take them a second time. The wipe does (pinned in the same DoorTest).
5. *A login that waited was dropped without a word.* Saved in eubrowser while eusafe was locked, it is answered
   "queued" and written at the next unlock; what that write answered was thrown away. Locked again before its
   turn (a lock asked while the unlock was working), or refused (a disk that cannot be written), it was gone and
   nobody was told. It now waits for the next opening, says "is saved" when it is, and says why when it is not.
   `BridgeTest.aLoginThatWaitedAndMetALockWaitsForTheNextOpening`. **It does not outlive eusafe being quit**, by
   decision: what waits is a password, and locked there is no key on the device to seal it with; writing it
   down unsealed is never done. The locked page says what waits ("Unlock eusafe to save your login for …").
6. *What the person is told when a lock lands between Save in the browser and the write.* The bridge looked at
   the lock, then wrote. A lock in between: a login answered saved: "locked" (the bar: "eusafe did not take
   it"), a made password "no-such-password" or "not-held". All four saves now take the locked path: the login
   waits and eusafe comes forward; a card, an address, a made password answer "locked", which eubrowser already
   says as "eusafe is locked. Unlock it and try again." (no change in eubrowser's layer). The tick "Offer it on
   … from now on" that could not be kept is said. `BridgeTest.aLockBetweenTheLookAndTheWriteIsTheLockedPath`
   (the bridge has one line for tests to lock at that very moment, `betweenLookAndWrite`; nothing sets it in the
   program). On the phone and in the window: a save, a delete, a file, an import, a share, Travel that the person
   pressed and a lock overtook ended without a word behind the locked page; each now says "eusafe locked before
   that was done; nothing was changed. Unlock it and do it again." (an editor's text is kept through the lock as
   before). **Left:** the marks eusafe sets by itself (last used) and opening a file say nothing when a lock
   overtakes them (nothing of the person's is lost, and a line would be noise); the phone's sheets were read, not
   run: they show the locked page of their own model, and after the unlock the form is asked again.
7. *The tests.* `withoutIds` took out any run of 32 or more such letters, which could have hidden a card number
   glued to other digits; it takes out exactly the names the vault gave (`SeenIds`). `HandoverFlowTest` waits
   for the ask to be taken back and checks that it took under five seconds.

**The end-to-end tests with eubrowser run again.** The three that are run only when asked (`EULOCK_E2E=1`: the
filling, passkeys, the breach check's carrying) had stopped working on 2026-12-22 without anyone seeing, being
skipped by default: two started their harness with `python3 -I`, which leaves out the folder the harness now
takes `own_home.py` from, and all three looked for the engine under the home folder, which for a test is now a
folder of its own. They start with `-E -s`, and the engine is named by the build: `-Peubrowser.engine=<folder>`
(`Engine.kt`, docs/TESTS.md); not named, they are skipped with a sentence.

**One more test that failed by chance, found by these runs** (eusafe-core, `RecordSealTest`): it looked for the
three letters "uid" in sealed lines, which are base64 and hold them by chance about once in a thousand runs. It
looks for the field's name with its quotes, which base64 never holds.

**A hand-over's message that eusync never sent** (found by this round's runs of the whole
suite: the third stopped in `HandoverFlowTest` at "never: figures again", which the eight runs of §14.32 never
met; this one is in the app, not in the test). eusync knows a file it has
agreed on by its size and its time in milliseconds, and does not open one whose size and time are the agreed
ones. The hand-over's messages of one kind are all one length. A new device whose eusync had just brought
another device's ask, and which wrote its own ask in the same millisecond, had written a file eusync took for
the one it brought: the ask never left, and both devices waited until they gave up ("did not answer in time";
nothing handed, nothing lost). A person meets it only with two new devices asking at once and a millisecond's
chance; the test has exactly that set-up (a third phone asking into a folder that holds the second's ask).
Shown by making it happen: with the hand-over's write made to keep the time of an equal-sized file it replaced,
the same test stops at the same line every time. Fixed where the hand-over writes (`CarriedFile.write` in
eusafe-core, used by every hand-over message): what is written is always later, by the file's own time, than the
file it replaces, whatever the clock said. `CarriedFileTest` pins it (3 000 equal-sized writes as fast as they
go, each later than the last; and a replaced file dated an hour ahead); both fail on the write as it was.
NOT changed: eusync's own rule. Any app's file rewritten to the same size within the millisecond of eusync's
last look is missed in the same way until it changes again; the vault's lines only ever grow, so they are not at
risk, but the rule is eusync's to tighten (for Jim: see the report).
(Tightened the same day, in eusync: docs/EUSYNC_SPEC.md §14. What the hand-over writes keeps its later date all
the same.)

**Run on the code as committed:** `:eusafe-desktop:test` eight whole runs in a row, 181 tests each, none failed;
`:eusafe-core:test` 427, none failed; `:eusafe:testDebugUnitTest` 37, none failed. The filling and the passkey
end-to-end tests with a real eubrowser, closed, passed once before the hand-over's write changed (they do not
reach it); the breach check's end-to-end test was not run. Nothing here was tried on a phone or in a real window.

### 14.34 Never running out of sight on the computer, 2026-12-23

Found by the family-wide pass after Jim's words about eumessages (docs/FAMILY_UI.md §22: "never have any apps
silently stay open when users try to close"). eusafe did the same, and for a password manager it is worse: with
eubrowser's filling, the SSH agent or the terminal command switched on (`BridgeSettings.staysOn`), closing the
window put it away and the program went on with nothing on screen; a start at login for the SSH agent (§14.26)
never showed anything at all; and a window brought up only to be unlocked for eubrowser went away again the same
way. Nothing but the process list said a vault was running, perhaps open, and the only Quit was in a window that
was not there.

**Now** (`SafeStay.kt`, eu-desk `StayTray`):

- Those three switches are also what puts **eusafe's icon in the tray** (its own mark, bitone like every family
  tray icon), with **Open eusafe** and **Quit eusafe** in the desktop's own menu. No fourth switch: what the
  person switched on needs eusafe to stay and says so, and the icon is how that is seen.
- **Closing the window quits** unless one of them is on AND the icon is in the tray at that moment. Then the window
  goes to the tray, locking by its own rules or at once ("Closing the window locks it", as before).
- **No tray on the desktop**: closing quits, whatever is switched on. eubrowser starts eusafe again when a login
  box needs it (`--fill`); ssh finds no agent until eusafe is opened, and Settings says why closing quits here.
- **Never out of sight**: a start at login, or a window sent away after an unlock or a quick find, with no icon in
  the tray brings the window (locked) back within seconds; at login it waits a minute for the desktop's tray
  first. Not while the screen is locked. The window sent away after an unlock stays where it is when there is no
  icon to go to.
- **The quick-find key alone** (no eusafe running, none of the three on) is as before: the small window, then
  under a minute more with nothing on screen until what was copied is cleared, then eusafe ends. It is the one
  time eusafe runs unseen, it is bounded, and it is what clears the clipboard.
- **Quit asked on the family socket** (eu-desk `FamilyQuit`; euinstaller's "Quit and update") runs eusafe's own
  Quit: what was copied is cleared, the vault closed, the bridge, the agent and the terminal door stopped. The
  socket is the person's own (0600); nothing of the vault is asked or answered on it.

**What it costs**: eusafe on the computer now carries dbus-java (as eusync, euweather and eumeter do) and makes
one connection to the session bus while one of the three switches is on, on which it offers the icon and its
two-line menu and nothing else. With all three off it makes none.

**Tests**: `SafeStayTest` (what closing does in each state, the words, what counts as staying), eu-desk
`StayTrayTest` (against a private bus with a stand-in tray: closing hides only while the icon is up, Open and
Quit are in the menu and run, with no tray the window comes back, once) and `FamilyQuitTest`; the module's 184
tests pass (4 skipped as before). **Seen running** (`EUT_PLAY=closes eushell/tests/run.sh`: the packaged eusafe on
an invisible GNOME desktop with Ubuntu's tray extension, an empty home, no vault): closing quits and no process is
left; with eubrowser's filling on, the icon is in the bar, closing puts the window away, the menu says Open eusafe
and Quit eusafe, Open brings the window back, the tray switched off brings the window back by itself, and Quit
ends it. **Not tried**: Jim's own desktop, a login start, a vault that is open, the unlock for eubrowser going to
the tray, the SSH agent's start.

### 14.35 In the tray for as long as it runs, locked or unlocked, with the quick way to either, 2026-12-23

Jim, the same day as §14.34: eusafe "should have a general locked/unlocked icon and option to unlock, which then
enables autofilling on eubrowser or other apps if configured as such later and other features. its a general lock
or not with quick option to lock or unlock as the user desires. a keyboard shortcut for that would be cool". Asked
whether the icon should then show whenever eusafe runs, and closing the window keep eusafe in the tray: "yes build
it that way, icon always showing." This takes the place of §14.34's first two points (the icon only while one of
three switches was on; closing quits otherwise). The rest of §14.34 stands.

**What a person sees and does** (computer; `SafeTray.kt`, `SafeStay.kt`, `LockKey.kt`, eu-desk `StayTray`).

- **eusafe's icon is in the tray for as long as eusafe runs**, and says whether the vault is locked. It is eusafe's
  mark, bitone like every family tray icon. **Locked is the mark as it is**: a padlock, the arc of dots its closed
  shackle; the picture is the tray icon eusafe had before. **Unlocked is the same mark with the arc of dots swung
  open**: mirrored about its right foot, as a padlock's shackle turns round on its long leg and stands open to the
  side; one foot stays over the body, the arc hangs out past the body's edge. Nothing is added. (Three added signs
  were drawn first, a dot, a ring and a tick; Jim, the same day: "mark candidates are terrible frankly, just flip
  the dot arc horizontally, like the way a lock piece rotates around. the dots are that part of the lock they can
  unlock like that, thats the whole point the logos a d*** lock in the first place.") It is made from the mark's
  own pixels (`SafeTray.swung`): the body where it was, each pixel of the arc at its mirror place. The open
  padlock is wider than the closed one, so it is drawn about a fifth smaller to fit the same square; at a bar's
  small sizes (16 points most, 22 and 24 a little) the arc's dots are thickened so that they stand about as large
  as in the locked picture and do not break up.
  This is the tray's unlocked picture alone: the app's mark, its launcher icon and every other icon are
  untouched. The sheet, drawn by the code that draws the icon: `docs/marks/eusafe-tray-states.png`.
- **Its menu** (the desktop's own): the state as a first line that cannot be pressed, "eusafe is locked" or "eusafe is
  unlocked"; then **Unlock…** when locked or **Lock now** when unlocked; then **Open eusafe** and **Quit eusafe**. The
  tooltip says "eusafe: locked" or "eusafe: unlocked". No vault here yet: "eusafe has no vault on this computer yet",
  Open and Quit; a record of this computer's that cannot be read: "eusafe cannot read its record on this computer",
  Open and Quit (until 2026-12-24 that said "no vault yet" too, which was not true). Nothing of what is kept is in the menu or the tooltip: no names, no counts.
- **Unlock…** (since 2026-12-29 the panel at the icon, §14.60) brings up a small window of eusafe's own, titled "Unlock eusafe": the passphrase field, Unlock,
  Cancel, and "Open eusafe" (for the 24 words). What is typed goes to the model's own unlock
  (`LockModel.unlockTyped`): the same check, the same count of wrong tries kept in the record, the same waits, said
  in the same words. The field is empty every time the box is shown; asked for again while it is up (a second
  program, the key again) it is only brought forward and keeps what is being typed. An Enter in the first half
  second after it took the keyboard is not a try (a line the person was finishing elsewhere must not count as a
  wrong passphrase), and the line in the error colour is this box's own try and nothing else of eusafe's. Why it
  is asked is said only when a program asked ("eubrowser asks to fill…", "ssh asks for a key kept in eusafe", "A
  command in the terminal asks eusafe for a secret"), and is taken back when the box is cancelled or that program
  stops waiting. Unlocked, the box goes and no window comes: the vault is open
  for whatever is switched on (eubrowser's filling, the SSH agent, the terminal command) and locks by its own rules.
  Where this computer has no passphrase for eusafe (only the words), or the window is already up, Unlock… is the
  window's own locked page: one place asks, never two.
- **Lock now** is the model's own lock (`LockModel.lock`), at once: the page emptied, the key wiped as soon as
  running vault work lets go (§14.32), what eusafe copied cleared from the clipboard, the files it had opened
  removed, every question that was waiting answered no, what the agent was allowed "until eusafe locks" void.
  The agent, the bridge and the terminal door read the vault only through the model, so from that moment they
  have nothing to give.
- **Closing the window** leaves eusafe in the tray in the state it is in, while the icon really is in the tray;
  with "Closing the window locks it" on, locked. **That switch stands ON where the person never set it and
  nothing reaches eusafe from outside** (no filling, no SSH agent, no terminal command: an unlocked eusafe with
  no window would then serve nobody but quick find; Jim, 2026-12-24), and off while one of the three is on, so
  the tray's quick lock and unlock are as he asked. A choice of the person's own is kept and never overridden
  (`BridgeSettings.closeLocks`, written to `bridge.json` only once chosen); a value already in a file from before
  counts as their choice, on or off, because such a file always held one and what they meant cannot be told from
  it. It goes on locking by itself there: the tick that counts the idle
  time runs in the program, not in a window, and the computer's screen lock and sleep lock it as before.
  **Where no tray icon can show, closing quits**, as before, and Settings says why. **Quit eusafe** ends it
  (what was copied cleared, the vault closed and its key wiped, the bridge, the agent and the door stopped).
- **Someone who had eusafe before** is told once, in the window, by the family's quiet chip that stays until they
  press OK or swipe it away: "Changed: eusafe now stays in the tray when you close its window. Its icon shows whether
  it is locked. To end it, choose Quit eusafe in the icon's menu." (With no tray, and only where
  one of the three switches was on: that it no longer stays open unseen and closing now quits.) Someone new is
  told nothing: the icon is there from their first start. One small file beside this computer's record says which
  (`tray-told`: due, said or new), looked at before the start writes anything.
- **A start at login** (`--hidden`, only where the SSH agent's login entry was switched on: nothing new starts at
  login) is into the tray, locked.

**The key** (`LockKey.kt`). One combination from anywhere: it locks when unlocked and brings up the unlock box when
locked. A program cannot take a key from the whole desktop by itself under Wayland; the desktop gives a key to a
command. So the key runs `eusafe --toggle-lock`, which says one word (`toggle-lock`) to the running eusafe on its
family socket, or, with none running, starts eusafe into the tray, locked, with the box. The route is quick find's
(§14.20), made one piece for both (`GnomeKey`): on GNOME a custom shortcut in the desktop's own keyboard settings,
listed there as "eusafe lock or unlock", written by `gsettings` only when the person chooses a key in eusafe's
Settings › Lock and unlock key, and taken out whole by "Remove the key". **Off until chosen**, as quick find's key
is (the precedent: a button, never a default), because it writes the person's desktop settings. Not the XDG
GlobalShortcuts portal (it asks through a window of the desktop's at every start of the program, and GNOME's came
late), and not eushell (a key for eusafe must not need the family's extension).
**The default is Super+Shift+L**: beside the desktop's own Super+L (lock the screen), which is left alone. No
schema installed on this Ubuntu GNOME gives Super+Shift+L to anything in its defaults (every `*.gschema.xml` and
override was read, 2026-12-23), and programs do not use the Super key for shortcuts of their own, so it takes
nothing from the window in front (Ctrl+Shift+L would: editors use it). The other choice offered is
Ctrl+Alt+Shift+L; any other combination is set in the computer's Settings › Keyboard, and eusafe's Settings shows
whatever it is. Before a key is given, what the person's desktop has on those keys now is looked up (its window,
shell and media-key shortcuts and the other custom ones, read only) and a taken combination is refused with the
name of what has it. On a desktop that is not GNOME, Settings says plainly that eusafe has no way to set a key
there and shows the command to give one in that desktop's own settings.

**Security, by construction.**

1. *Only a lock without a secret.* The tray's Lock now, the socket's `toggle-lock` and the key lead to
   `LockModel.lock()`. The tray's Unlock…, and the same word when locked, set one flag: show the box. There is no
   word on the family socket that unlocks, and `toggle-lock`'s request is not handed to the code that answers it
   (`SafeTray.asked` takes the model and two acts, no request): a passphrase sent with it is never read. Another
   program running as the person can therefore lock eusafe or make it ask, which it could already do by ending
   eusafe or starting it. The answer says which of the two was done and nothing else, and "locked" is given once
   the key is out of memory ("locking" where running vault work still held it after three seconds).
2. *The box is eusafe's own.* A window of the eusafe program, titled "Unlock eusafe", never pre-filled, with no way
   in but the keyboard; its unlock is the locked page's. It holds no trust of its own: opening it grants nothing.
   (A program running as the person could draw a window that looks like it and ask for the passphrase; that is the
   compromised account of §2, and equally true of the locked page.)
3. *The state shown is the model's.* `LockModel.keyHeld` is set in the one place where the open vault's session is
   set or dropped: true exactly while the vault's key is in memory. `SafeTray.state` is made of it and the page;
   the picture, the tooltip and the menu are made of that one value and handed to the desktop together, one state
   at a time and in order (`SafeTray.follow`). So a lock whose page is already locked while a running save still
   holds the key shows **unlocked** until the wipe is done, and nothing is shown unlocked once the key is gone.
   The one moment it does not cover is the unlock itself: while the typed passphrase is being stretched and the
   vault read, the key exists in that work's own hands and the icon still says locked, until the vault is in
   place; nothing can be asked of the vault in that moment (the agent, the bridge and the door see it locked).
4. *Nothing more in memory while locked.* The always-running tray holds the mark's pictures and three strings.
   Locked, eusafe holds what it held locked before: this computer's record (the passphrase's wrap, not the key).

**What it costs**: the one connection to the session bus that §14.34 made only while a switch was on is now made
whenever eusafe runs.

**Tests.** `SafeTrayTest` (18 since the fresh reader below): the state for every page with and without the key; the menu's lines and what each
does; the picture (bitone; locked is the mark's own tray picture; the swing keeps the body pixel for pixel and
every pixel of the arc, its right foot in place; the open padlock whole inside the square; locked and unlocked told apart
at every size, black for a light panel); against a real vault of made-up data, a private bus and a stand-in tray:
Lock now from the menu wipes and the agent has no keys, Unlock… opens nothing by itself, a wrong passphrase
stays locked and is counted, the right one opens and the icon, tooltip and menu follow each time as one state; a
lock asked in the middle of an unlock's key derivation, four timings, ends locked with no key and says so; the
idle time, the computer's screen lock and its sleep lock a vault that has no window, and the icon follows; the
key's word over a socket of the test's own locks, asks, and opens nothing whatever is sent with it; the notice
for someone from before; the shortcut against a stand-in and against the real `gsettings` writing a settings
file under the test's own home (never the session's). eu-desk `StayTrayTest`: a program's state picture, tooltip
and lines reach the desktop, and survive the icon being switched off and on.

**A first hostile read, the same day, by the one who built it** (the questions of the brief, answered from the
code; where the fresh reader of the next day found otherwise, what stands is under "The fresh reader" below).
*Can anything unlock without the passphrase?* No: `keyHeld` is set only where the session is; the only callers of
an unlock are the pages' fields and the box's field. *Can the icon lie?* Not about a held key (point 3). It can be
late: the desktop's tray extension (Ubuntu's AppIndicator) brings a menu up to date when the menu is opened, so the
menu a person opens is right, and the icon's picture and tooltip are told at once; a desktop that drops what it
is told would show an old picture, and the next state tells it again. *Can Lock now leave something behind?* The
key, the agent's allowances, the open questions, the clipboard copy and the opened files go as with every lock
(§14.32, §14.33). What a lock has never taken, and still does not: a password the browser suggested and has not
used yet (the bridge keeps it up to its few minutes, so a lock between the suggestion and its use does not lose a
password already typed into a site), and a login that waits for the next unlock (§14.33, 5). *The key's command
in another program's hands*: lock, or the box; it also learns from the answer whether eusafe was unlocked, which
the tooltip tells every program on the session bus anyway. *More in memory while locked?* No key. But one thing
is wider than before for someone with none of the three switches on: closing the window used to end the program,
and with it everything Java had not yet reused of what the window drew (names and passwords shown are Java
strings; a lock cannot wipe them, only stop holding them). Now the program goes on, locked, with that until Java
reuses the memory. Quit eusafe ends it as before. And: **closing the window does not lock** unless "Closing the
window locks it" is on. With eubrowser's filling off, an unlocked eusafe in the tray serves only quick find, yet
stays unlocked while the computer is in use (the idle time counts the whole computer's use, §14.16). That is as
asked ("in whatever state it is in"), the icon shows it, and it was a question for Jim (docs/FOR_JIM_DECISIONS.md
B18, 5; answered 24 December and built: on by default where nothing reaches eusafe from outside).

**The fresh reader, 2026-12-24: the change as committed was not sound. What was found, and what it is now.**

1. *The key held behind a closed window, for ever* (proven by a probe: eight hours idle, the screen locked, the
   computer slept, still unlocked). The page that offers an easier way in (`Screen.Quick`, after getting in with
   the 24 words or at the end of a set-up) stands with the vault unlocked behind it and the words in the page.
   The idle time, the screen lock and sleep were counted for the OPEN page only, and closing the window on the
   computer only hid it (the phone's `windowGone` was never called there). Anyone at the keyboard could choose
   Open eusafe and set a passphrase of their own on that page. Now: what locks by itself is the key, whatever
   the page (`tick`); and a window closed on a page that holds the 24 words does what the phone does when its
   window goes (`SafeStay.leavesWords`, `windowGone`): the words wiped, the vault locked, a set-up left half-way
   started again. "Still locks by itself" in Settings is true of every page.
2. *Lock now on that page left the 24 words' bytes in memory*: the lock dropped the page without wiping its
   phrase. Wiped before the page changes (`lock`). A passphrase or PIN being set on that page while the lock
   lands makes nothing: its key derivation ends on wiped words and stops (`enrolQuick`, `enrolPin`), so no way in
   is ever made from zeroes.
3. *A question's yes could be pressed by a click meant for something else*: "eusafe asks" comes over the
   person's work, with the keyboard, at a fixed place, and Allow, Sign, Give it, Fill, Make the passkey and Sign
   in were live from the first frame. Every answer that gives something is dead for 600 ms after the question
   came in front, and again each time it is brought forward (`LockModel.askArmed`; the button is dimmed and the
   press itself asks again), as the browser's own panel does. Fill is now in the confirm slot, which the keyboard
   reaches last (it was the first stop of Tab); no giving answer has the keyboard to begin with.
4. *The question to make a passkey was shown without its facts when a proof was asked* (the usual case since the
   day before): which browser asks, the account, the login it is kept with, what the site calls itself against
   where the passkey works. Always shown now (`passkeyMakeWords`), the proof under it.
5. *The unlock box came with the keyboard for any background `git fetch`* (a listing of the keys), and a second
   request emptied what was being typed. A listing brings the box once; left unanswered, listings ask nobody
   again for ten minutes (a signature still asks, at once). The box is not shown again while it is up, and an
   Enter arriving as it takes the keyboard is not a try (above).
6. *Words that were untrue or stale*: "no vault yet" for a damaged record; a program's "asks to fill…" still in
   the box at the person's own Unlock… later; any notice of eusafe's in the box in the error colour; the "eusafe
   is waiting for you" notification raised for a plain Open eusafe on a page that was not open, and never taken
   back; "locked" answered before the lock had run. Each is as said above now.
7. *The window came back unasked, open*, when the tray went away (the shell or its tray extension restarting).
   eusafe locks first, and says why on the locked page (eu-desk `StayTray.onBack`).
8. *The three noes*: a question nobody answered counted as a no; counted by site id, which a page chooses among
   its own subdomains; of more than 64 sites an arbitrary one was forgotten; and the rest was said only in
   eusafe's window. Now: only an answer counts, by registrable domain, the oldest is forgotten, and the browser
   is told "resting" and says so in its own panel, with the other way beside it (§14.37).
9. *The shortcut*: its command was written unquoted (quoted now where the program's file is not a plain word);
   `<Mod4>`, `<Meta>` and `<Mod1>` were not read as Super and Alt when looking for who has a combination; and
   nothing takes the shortcut out when eusafe is taken off the computer. A package's removal runs as the system
   and cannot safely reach a person's own settings, so Settings says, beside a key that is set, that it stays in
   the computer's keyboard settings until removed there, and to do that first. What would be proper beyond that
   is written, not built. The plain form, euinstaller's "take off" running eusafe once to remove its keys before
   the package goes, is not clean: the key would be gone before the system's password question, and a person who
   then does not give the password keeps eusafe without its keys while the page says "Nothing was changed". The
   form proposed: an app that writes into the desktop's own settings (eusafe's two keys, its start at login)
   notes each thing in a small file of the family's (`~/.local/share/eusuite/leaves/<app>`: the setting's place,
   one a line), and euinstaller undoes what the file lists AFTER the package is off and only then. Taking eusafe
   off with `apt` directly is still not covered; Settings goes on saying so. *Built 2026-12-24* (eu-desk `Leaves`;
   the third read, below).
10. *Any https page could tell whether eusafe was running*: `isUserVerifyingPlatformAuthenticatorAvailable()`
    asked eusafe. It answers from the browser's own settings again (allowed by eusafe, passkeys on) and eusafe is
    not asked.
11. *For Jim* (B18, 6): on GNOME the vault in the tray stays unlocked for as long as the computer is used at all.

Found sound by the same reader: no way to unlock without the passphrase; a lock in the middle of an unlock; the
sockets' permissions; the lock by itself runs in the program, not a window; the verified flag only from a proof;
the site's address from the browser's own word.

**Whatever needs the person comes to the FRONT** (Jim, the same day: "make sure things that require eusafe action
bring eusafe up not just in background but bring to foreground in that case"). Until now each of these called
`toFront()` on eusafe's window, which GNOME does not honour from a program that does not have the keyboard: the
window was open behind whatever the person was in, or flashed in the dock. Every ask found, and how it comes
forward now:

(Since 2026-12-29 "small window", "small box" and "eusafe asks" below are the one panel at the tray icon, also while eusafe's window is up: §14.60.)

| What waits on the person | Who asks | Where it shows |
|---|---|---|
| Allow a browser to connect (`pairAsk`) | eubrowser, `Bridge` | the question's own small window, "eusafe asks" |
| Fill this, a card's security code, an entry saved for another site (`fillAsk`) | eubrowser, `Bridge` | the same |
| Keep or use a passkey (`passkeyAsk`) | eubrowser, `Bridge` | the same |
| Sign with an SSH key (`sshAsk`) | ssh, `SshAgent` | the same |
| Give a secret to a command (`secretAsk`) | `eusafe --get`, `SecretDoor` | the same |
| Unlock, for a login box, a save that waited, ssh or a command | all three | the small "Unlock eusafe" box, with the line that says why; the whole window only where this computer has no passphrase (the 24 words), and that window goes again once unlocked |
| Unlock… in the tray, the key | the person | the small box |
| The six figures of a hand-over to type | another device, through eusync | eusafe's window (the page is there) |
| Quick find; Open eusafe; a family link; eubrowser's "open eusafe" | the person | that window |

One route for all of them (`comeForward` in `Main.kt`): the window is raised, the keyboard asked for the part of
it that last had it (a window asked for the keyboard itself took it from its own field: the second box's caret,
seen in the play), and then the window is asked for **as a pager asks** (`_NET_ACTIVE_WINDOW`, eu-desk
`X11.activate`: the family's way, the one `SelfWindow` raises its own windows by), which GNOME does honour. A
question comes in **a small window of its own** ("eusafe asks", always on top, the question and its answers and
nothing else) while eusafe's window is not up; where that window is already up, the question is in it and it
comes forward. Its ✕ answers no. Both small windows are eusafe's own and hold nothing but what the main window
would show. **Where the desktop still does not give it the keyboard** a second and a half later, one
notification says "eusafe is waiting for you" (nothing of what is asked), brings it up when pressed, and is
taken back once nothing waits. **Never the reverse**: a lock, a fill that needs no question, a save, a notice
("Passkey kept") bring nothing forward; the routes above are called only from the places that set a question or
need the passphrase.

Seen in the play (`eushell/tests/closes.py`, 8; the packaged program on a headless GNOME, 67 points right, none
wrong; 68 since 2026-12-24, with the terminal command's question seen in front and the window's closing seen to
lock where nothing is switched on): eusafe's window closed and its icon locked in the bar; another program's window in front with the
keyboard; the key's word arrives; "Unlock eusafe" is the focused window; the passphrase typed with nothing
brought forward by hand unlocks, and the icon is the open padlock; a made-up browser then asks to be connected:
"eusafe asks" is the focused window, over the other program, and eusafe's own window is not up; its ✕ answers
no and the browser gets no token; a lock from the key's word brings nothing forward and the other program still
has the keyboard.

**The terminal command, found 2026-12-24.** In that play `eusafe --get` had answered "eusafe did not answer"
before any question was put. The cause was in every INSTALLED eusafe, not in the play: the Java packed with the
program lacked the module `jdk.net`, which holds the kernel's "who is at the other end of this socket"
(`SO_PEERCRED`). The door lets in only this account and, where it cannot ask, nobody: so it let nobody in, and
the terminal command (§14.27) had never worked outside the tests, which run on a whole Java. The bridge and the
SSH agent ask the same question but fall back on the folder's permissions (0700) where it cannot be asked, so
they worked, with one guard of their two. Now `jdk.net` is in eusafe's packed Java and in the shared one
(`eusafe-desktop/build.gradle.kts`, `eu-runtime/build.gradle.kts`), so all three ask for real; the door refuses
to start, and says so in the window, where a Java cannot ask (`Peer.cannot`, below); and the play no longer
writes a note: the command's question must come to the front there, or the play fails.

**"Cannot ask" is never "yes" (2026-12-24, the same finding taken to its end).** The fault above is larger than
the terminal command: in every eusafe installed until then, the browser's bridge and the SSH agent let in
whoever reached their socket, checked by the folder's permissions alone, and nothing said that the second check
was not being made. A failure of that kind is now made impossible in four places.

- *One place asks, and no is its answer to anything it cannot ask* (`Peer.kt`): `Peer.own` is false where the
  question fails, for whatever reason, and all three doors use it. The line "where that cannot be asked, the
  folder's permissions stand alone" is gone from the bridge and the agent. The bridge's look at its folder's
  permissions no longer takes "could not be read" for "closed" either.
- *A door that cannot ask does not start, and says why.* `Peer.cannot` makes the check for real, once: eusafe
  connects to a socket of its own, and the kernel must say that this is this account. If the part of Java is
  missing, or the computer names another account, the bridge, the agent and the terminal's door refuse to start
  with words for the person, the three switches in Settings stay off and say the same, and the window says it at
  every start: "This eusafe was put together without the part that asks the computer who is connecting to it.
  Filling in eubrowser, the SSH agent and the terminal command stay off, so that nothing is let in unchecked.
  Install eusafe again to put this right."
- *No package without it.* `checkPackedJava` (`eusafe-desktop/build.gradle.kts`) runs before every package of
  eusafe is made: it reads the modules of the Java that was packed (its `release` file) and what Java's own
  `jdeps` finds eusafe's compiled classes to use, and fails the build if one is missing (`jdk.net` by name as
  well). The shared runtime checks itself the same way when it is made, and against every module an app names
  for its own package (`eu-runtime/build.gradle.kts`); `share.py` already leaves an app on its own Java where
  the shared one lacks a module it names.
- *The play*: the terminal command's question must come to the front in the packaged program, which it cannot
  without the check.

`PeerTest` (4): on the tests' Java the three doors answer this account; with a Java that cannot ask stood in
(`NoClassDefFoundError`, as the installed one threw), none of the three starts, each says the words above, and
no socket is there; a computer that names another account starts none; and with the doors running, a connection
that cannot be asked about, or is another account's, is shut without a byte, by all three.

*Each fix seen to matter (2026-12-24, by taking it out in a throwaway copy and running its test).* The key
kept on the page that offers an easier way in (`tick`): "timed out waiting for locked by the idle time". The
words left by a lock there: "the words wiped by the idle time". A way in set from wiped words: "no passphrase
was set from wiped words". `leavesWords` saying no: fails where the window is closed. A question's yes live at
once (`askArmed`), and Enter counted at once (`enterCounts`): `theBoxKeepsWhatIsTypedAndAQuestionsYesWaitsAMoment`
fails for each. The listing's rest: "the next listings bring nothing up expected:<1> but was:<4>". The window
coming back through Open instead of its own way (eu-desk): "timed out: the window came back its own way".
`Peer.own` saying yes where it cannot ask, and the bridge starting without the check: three of `PeerTest`'s
four fail. The package with `jdk.net` left out of eusafe's `modules(...)`: `checkPackedJava` stops it; left out
of the shared runtime's list: `sharedRuntime` stops. *What these do not reach*: that Main.kt calls
`leavesWords` when the window closes, that the buttons of a question are drawn with `askArmed`, and that the
window's own way back locks first, are read in the code and seen in the play only as far as §14.35 says.

*The other family programs, looked at for the same silent skip.* None has one, because none asks: eu-desk
`FamilySocket` (every desktop app's family socket), eumessages' `Web.kt` and eumail's `eumail-family.py` rest
on the socket folder's 0700 and the socket's 0600 alone, by design, and carry no secret (eusafe's own family
socket takes "show", "find" and the lock key's word, which open nothing). euoffice's `euoffice-family.py` asks
the kernel through Python's own socket, not through the shared Java, and answers "bad request" where it cannot.
`jdeps` over every desktop module's compiled classes (2026-12-24) finds no other use of a part of Java that the
shared runtime lacks: eusafe's `jdk.net` was the only one. Proposed then, built since (the third read, below): the
same `checkPackedJava` for every desktop app from the root build file, and the peer check in `FamilySocket`.

*Someone with the old runtime* (docs/SHARED_RUNTIME.md, "When the list of modules changes"): the eusafe they
have goes on as it was until eusafe itself is updated; the update brings the new runtime with it.

**The third read, 2026-12-24: seven more, each fixed as its class.** A third hostile reader, on the committed
state, found the eleven fixes above to hold and seven further holes, two of them the same class as ones fixed
too narrowly before.

1. *Words and a proof waited behind a closed window on the OPEN vault.* With filling on, closing does not lock.
   "Show my recovery words" kept the words on the page with no limit; "Change passphrase" kept the proof after
   the fresh unlock, and `setTyped` asked nothing about how old it was; the idle lock counts the whole computer's
   use, so it never came. Whoever pressed "Open eusafe" read the 24 words, or set a passphrase of their own.
   The earlier fix covered two pages (`leavesWords`). **The rule now, for every page** (`LockModel.leavePages`,
   called by `SafeStay.putAway` each time the window is closed or put away, and when it comes back by itself):
   every page is built anew (the root draws its pages under `key(pagesLeft)`, so whatever a page remembered is
   dropped and whatever it wipes when it goes is wiped), the words last shown are wiped, and a proof given before
   no longer stands (but for the one window that goes away by itself a moment after an unlock another program
   asked for: that unlock is what the program waits for). An unsaved editor is put away sealed first and is there
   again in the new pages, as after a lock. **And by time**: words on show, a proof held for the next step, and the words of "write them down" are
   let go by their page after `shownMs` (five minutes: long enough to write 24 words once); `setTyped` and
   `fingerOn` refuse a proof older than that, or given before the pages were left ("That was too long ago, or
   eusafe's window was closed in between. Nothing was changed: show it is you again.").
3. *Words or a passphrase typed and not sent stayed in the field* behind a closed window, on the locked page and
   the recover page, where closing called nothing. The same rule: those pages are built anew too.
6. *The Enter guard was only on the small box.* The window's own locked page is raised with the caret in its
   field, and the proof inside a passkey question had no guard either: the end of a line typed elsewhere was a
   counted wrong try. **One arming rule** (`LockModel.enterArmed`): an Enter within `ASK_ARM_MS` of a window of
   eusafe's coming in front (the window's focus, `front`; a question, `askFront`) is not a try. The locked page,
   the small box (its own wait is the same figure now) and `Reconfirm` all ask it.
2. *A paired browser got passkey signatures and made passwords with no bound.* What was bounded was logins
   (twelve different ones in five minutes, then eusafe's window asks). Now **everything that gives or confirms a
   secret is counted the same way**:
   - *A passkey signature given with no question of eusafe's own* (the site asks no check, or a proof still
     stands). What it should need was thought through: the person chose the passkey in the browser's own list,
     which eusafe cannot see, so asking in eusafe's window every time would put a second question on every
     sign-in and teach people to press yes; asking never left a taken-over browser free to sign in everywhere
     for as long as eusafe was open. Chosen: the browser's word is taken **up to a bound**. The passkey's entry
     counts among the twelve different entries in five minutes, with the logins, and no more than twelve such
     signatures are given in that time; past either, eusafe's own window asks about that sign-in ("has asked
     for many sign-ins and passwords in a short time"), and three noes rest the site as before. A signature
     after a proof asked in eusafe's window is not asked about twice.
   - *A password eusafe made and holds* (`held`) counts among the twelve, and past them the window asks; that
     one is held for a site (`suggest`) counts too, and past the bound is not said ("slow-down").
   - *`check`* told a right guess of a saved password ("known") from a wrong one ("update"), as often as asked.
     Ten checks a minute; and only six answers of "update" in five minutes, then "slow-down" with neither word.
   - *`save` over a saved password* is the browser's word alone (the person's yes is given in the browser). The
     password it replaces stays in the entry's history, as it always did, and that is now tested; eusafe's own
     window says "eubrowser saved a new password for “Bank”. The one before is kept in its history."; and only
     six are written over in five minutes, the next is refused and nothing is changed.
   *What a paired browser can still do*, said plainly: read the names and user names of logins for any address
   it names (`logins` is not bounded; no secret), and take twelve different passwords or sign-ins in five
   minutes before the window asks. A browser that is taken over is, for those twelve, the person.
4. *"Allow this browser?" could name only the real eubrowser while another program asked.* The bridge kept a
   copy of the look at who is connected, without the rule the SSH agent's got in the second read. One function
   now (`Peers.named`) for the three doors: a connection whose other end names no process means nobody is
   named, and the question says that eusafe could not find out who asks.
5. *"Until eusafe locks" for an interpreter covered every script.* The tick was bound to the program's file;
   for `/usr/bin/python3` that is every Python script. For a program that runs what it is given (the
   interpreters and shells by name with any version taken off, `java`, `env`, `busybox`, and a file deleted since
   it started: `SshAgent.runsScripts`) the tick is not offered and every signature is asked, and the question
   says why. For the others the tick says what it covers: "every time /usr/bin/ssh asks for this key, whatever
   started it". *Not done*: binding the tick to a script's path or a parent, which a program can choose.
7. *The family socket had no kernel check, and its folder check was skipped silently.* eu-desk `FamilyPeer`:
   whoever listens AND whoever asks now asks the kernel who is at the other end (`SO_PEERCRED`), and "cannot
   ask" is no; the socket's folder must be this account's own and closed to every other, looked at and not hoped
   for, or nothing listens there and the program says so on its error output ("eu family: eusafe's door stays
   shut: …"). The fallback without `XDG_RUNTIME_DIR` is no longer `/tmp/eu-<user>` (which another account could
   make first, and then answer the lock key with "locked" or be handed an app's carry key): it is
   `/run/user/<uid>` where the system made it and it is closed, else `~/.cache/eu-runtime`. The carry key goes
   through `FamilySocket.ask`, so only to an answerer the kernel says is this account. Every desktop app's
   packed Java must therefore hold `jdk.net`: the root build file adds it to each and runs `checkPackedJava`
   before any package of any desktop app is made (eusafe's own copy of that task is gone). *Not covered*: the
   family doors written in Python (eumail, euoffice) and the GNOME extension do not ask the kernel themselves;
   they stand in `/run/user/<uid>`. Our side asks about them when it asks them.

*The three things proposed before, built.* `checkPackedJava` for every desktop app, and the peer check, are 7.
*`establish` waits*: a second device joined in the moment before eusync had brought the vault was refused at
once; it now waits for a vault eusync says is on its way, through the same `eusyncRefusal` a change of folder
uses, and says so if it never comes (`VaultOnItsWayTest`). *The uninstall note* (eu-desk `Leaves`): eusafe notes
its two keys and its start at login in `~/.local/share/eusuite/leaves/eusafe` as it writes them (and when it next
looks at ones written before), takes the line out when the person removes the thing, and euinstaller's "take off"
undoes what is noted once the helper has said the package is off, never before; the note names places of two
narrow shapes, never commands, and a line of another shape is left alone and said. What could not be undone is
said with where it is.

*Tests.* `ClosedWindowTest` (the real root page with real keys and presses): what was typed and not sent is
gone after the window is put away; an Enter that lands as the window comes in front is not a try and a moment
later is; a question's Fill, pressed by a mouse as it arrives or as it is brought forward again, gives nothing;
a proof and the words on show do not outlive the window; a proof grows old; the unsaved editor comes back; a
window that comes back by itself is locked first. `BridgeTest`: guesses, writing over, made passwords.
`BridgePasskeyTest`: silent signatures counted, and a passkey among the entries. `PeerTest`: an unseen asker.
`SshAgentTest`: interpreters. `DeskUseTest`: the computer's idle time, screen lock (both doors) and sleep as
`ComputerUse` reads them, and a copied secret leaving the clipboard at the lock, at Quit and by its timer (the
desktop stood in for: the tests have no session bus and no display). eu-desk `FamilyPeerTest`, `LeavesTest`;
euinstaller `ComputerTest`.

*Each fix of this read seen to matter (by taking it out in a throwaway copy and running its test; twenty-nine, in
five runs, every one caught).* The pages not built anew: "nothing was in the field any more: That passphrase didn't
open it." `putAway` not leaving the pages: the same test, and four more. `setTyped` without the proof's age:
"Your passphrase is set." The proof left standing by `leavePages`: "the proof no longer stands". The words not
wiped: "the words that were on show are wiped". The editor not put away: "put away, not lost". The unlock for
another program dropped all the same: "the unlock just given still stands". Enter on the locked page unguarded:
"the Enter that came with the window is not a wrong try". A question's Fill live at once: "pressed as it arrived:
not a yes". The window back without the lock: "timed out waiting for locked first". `held`, `suggest`, `check`
(each of its two paces), `save`, and the passkey's two counts, each taken out: the answer that should say
"slow-down" or "declined" does not. The unseen asker named: "expected null, but was /opt/eubrowser/eubrowser
(process 77)". The tick for an interpreter: "nothing to tick for an interpreter". The family socket's listener,
its asker, its folder and its fallback, each unchecked: the four of `FamilyPeerTest`. The clipboard not cleared at
the lock, and at Quit. `establish` refusing at once: "never: open on the phone, with no second try". The note's
shapes not held to: "expected 4 but was 0". euinstaller undoing before the package is off: "nothing was undone
expected [] but was [euview]". `jdk.net` not added from the root build file: "The Java packed with
euview-desktop is without jdk.net … No package is made without it."

*Not tested, and why.* That `Reconfirm` inside a question asks `enterArmed` is read in the code (the rule it
asks is tested, and the locked page's use of it with real keys). The pages' own timers (words hidden after five
minutes, a proof let go) are read in the code; the model's refusal of an old proof is tested. Main.kt's three
calls of `SafeStay.putAway` and `cameBack` are one line each around tested functions. `ComputerUse` and the
clipboard are tested against stand-ins, never a real session bus or a real clipboard. Whether a hidden window
shows a stale frame of an open vault for an instant when it is opened again after a lock: looked at, not
tested. Compose draws a window only after it has run what changed, in the same frame, and the pages are built
anew when the window is put away, so the first frame is the locked page's; nothing here saw it on a real screen.

**A made password stays with its own host on the computer too, 2026-12-24** (handed over from the phone's third
read, §14.45; it sits with finding 2). The bridge took a made password by site, as the phone did: a page at
another host of the site was told that one is held, was given it at its asking, and "Update" could write it into
a login saved for the parent or a subdomain. Now the core's one rule is the bridge's: `suggest` says what is held
only where it was made for exactly this host (`Matching.exact`); `held` at another host of the site asks in
eusafe's own window every time, naming the host it was made for and the host that asks (`FillAsk.elsewhere`,
whose words now say "password" for a password); `keep` passes `exact = true`, so `Made.mayUpdate` decides and a
login of another host is refused ("no-such-password") and keeps its password. Tested:
`BridgeTest.aMadePasswordStaysWithItsOwnHost`; with each of the three taken out in turn that test fails and
nothing else in `BridgeTest`. Not changed, and the core's: `Made.hold` at another host of the site still adds a
version to the entry held for the first host instead of starting one of its own; the password made is then
reachable at the second host only through the question. *The page that places a one-time-code key* said
"Scanned:" also for a key that came by an `otpauth://` link; it says "Key for: <name>" (or "A key for an
authenticator code.") for both ways in.

*Seen running and proved, the same day.* The packaged eusafe and eumessages built from this state, with the
family socket's peer check and the folder check inside, went through the `closes` play in its private desktop
(`EUT_PLAY=closes eushell/tests/run.sh`, 68 checks, none failed): the second start still reaches the first,
`--lock`, `--toggle-lock` and the box work as before. In a clean copy of the commit: `:eusafe-desktop:test`
243 tests and `:eu-desk:test` 152, none failed. Not seen running: the other twelve desktop apps as packages
(they compile and their packed Java is checked), and any of this on Jim's own session.

**The fourth read, 2026-12-24: eleven more, each fixed as its class.** A fourth hostile reader, on the committed
state, found the third read's fixes sound and eleven siblings beside them (three medium, eight low). Each is
closed as the class it belongs to, so that the next verb, door or question is held to the rule by a table or one
shared function, not by somebody remembering.

**1. Every verb of the browser's bridge has a row, or there is no bridge.** Three reads running found one more
verb that read or wrote with no bound, question or notice (this time `keep` with `into` and `formSave` with
`into`, which wrote over a saved password or address as often as asked with nothing said; `hold` and a new
`save`, which put things into the vault without end; and what waits for an unlock, uncapped and waiting for
ever). The table below is `Bridge.VERBS` in the code, word for word; `BridgeVerbsTest` fails when a verb has no
row, when a row is blank, when a verb that writes over a saved thing is not paced and said, and when this
document's row differs from the code's. A bridge whose handlers and table differ is not made at all (a check
when it is constructed).

| verb | from whom | gives | writes | bound | question in eusafe's window | said in eusafe's window |
|---|---|---|---|---|---|---|
| `show` | any program of this account | nothing | nothing | none | none: where eusafe's window was out of sight it is locked first, so what comes up is the locked page | none |
| `status` | any program of this account | whether filling is on (and whether eusafe itself switched it off, after a file it did not believe), whether eusafe is locked, whether this browser is allowed; to an allowed one its switches and the clipboard time | nothing | none | none | none |
| `pair` | any program of this account | a token, on a yes, that counts only from the program file that asked | the list of allowed browsers, sealed and counted | asked with the vault open, after an unlock where it was locked; one question at a time; three noes rest it for 10 minutes; a no while filling is off stands 1 minute | always: Let ... fill your logins?, naming the process that made the connection; the yes counts only if that process still runs that file | the question itself; and when a token comes from another program file, which file |
| `logins` | an allowed browser | names and usernames of the logins saved for the page's own address | nothing | 60 a minute, 600 an hour | the unlock box while locked (three unused rest it) | none |
| `search` | an allowed browser | names and usernames of at most 8 logins a search | nothing | 2 characters or more; 60 a minute; 40 different logins of other addresses named an hour | the unlock box while locked (three unused rest it) | none |
| `secret` | an allowed browser | one login's username, password and one-time code | the address, when the person ticks Offer it there from now on | 12 different entries in 5 minutes; 30 different entries since the unlock | always for a login of another address or of https on an http page; past the short bound about each one; past the long bound once, with the count and the program | none |
| `check` | an allowed browser | known, update or new for a typed sign-in | nothing | 10 a minute; 6 with a password other than the saved one in 5 minutes | none | none |
| `save` | an allowed browser | nothing | a new login, or a new password into the login of exactly this host | user name and title cleaned and cut at 256 characters, a password over 4096 refused; new: 20 in 5 minutes, 60 an hour; over a saved one: 6 in 5 minutes; waiting while locked: 8, for 15 minutes | none: the yes was given in the browser's bar | over a saved one: which login, and that the password before is in its history; one that waited: that it is saved, or why not |
| `suggest` | an allowed browser | a new suggestion; that a password is held for exactly this host (its id, when, its length) | nothing | the held one counts among the entries given; 32 suggestions remembered, 30 minutes | the unlock box while locked (three unused rest it) | none |
| `hold` | an allowed browser | that it is held (its id, when, its length) | the made password, an entry of its own for exactly this host; what was set for the site | 20 in 5 minutes, 60 an hour | the unlock box while locked (three unused rest it) | none |
| `held` | an allowed browser | the made password | nothing | 12 different entries in 5 minutes; 30 different entries since the unlock | always at another host of the site than the one it was made at; past a bound as for secret | none |
| `keep` | an allowed browser | nothing | the made entry becomes a login, or its password goes into a login of exactly this host | over a saved one: 6 in 5 minutes, counted with save and formSave | none: the yes was given in the browser's bar | over a saved one: which login got it, and that the password before is in its history |
| `forms` | an allowed browser | names and one telling line of identities and cards (cards on https only) | nothing | 25 rows of each kind; 30 a minute, 600 an hour | the unlock box while locked (three unused rest it) | none |
| `form` | an allowed browser | one identity's or card's values for the fields named | last used | an identity counts among the entries given; a card: see the question | always for a card's security code and for a second card; an identity past a bound as for secret | none |
| `formCheck` | an allowed browser | known, update (with what differs) or new for a sent form | nothing | 60 a minute; what an entry held counts among the entries given | none | none |
| `formSave` | an allowed browser | nothing | a new identity or card, or new values into one | new: 20 in 5 minutes, 60 an hour; over a saved one: 6 in 5 minutes, counted with save and keep | none: the yes was given in the browser's bar | over a saved one: which entry was changed, and that what it held is in its history |
| `breachWork` | an allowed browser | five-character beginnings of hashes, 16 at a time | nothing | only while the check is on and the vault open | none | none |
| `breachAnswer` | an allowed browser | nothing | what the breach service said, read as hostile text, into the check's own results | 384 KB a request | none | none |
| `passkeys` | an allowed browser | the passkeys kept for exactly this site id: ids, login names, accounts | nothing | 25 rows; 60 a minute, 600 an hour | none (locked: said, and nothing is brought up) | none |
| `passkeyGet` | an allowed browser | a signature | last used | 12 unasked signatures in 5 minutes; the passkey's entry counts among the entries given | the proof, when the site requires or prefers it; past a bound as for secret; three noes for a site rest it | none |
| `passkeyCreate` | an allowed browser | the new passkey's id and public key | a new passkey, in the login for that site and account or a login of its own | three noes for a site rest it | always: Make a passkey for ...? | that the passkey is kept |

What changed to make the rows true: `keep` with `into` and `formSave` with `into` (or `shared`) share `save`'s
bound on writing over (six in five minutes, counted together), say in eusafe's window which entry was changed,
and leave what was there in the entry's history, where it can be read and put back. New logins, held passwords
and new identities and cards are paced together (20 in five minutes, 60 an hour). No more than eight saves wait
for an unlock; a ninth is answered "locked" (the browser asks again once eusafe is open), and one that has waited
fifteen minutes is let go with its password and said (`LockModel.onNextOpen`, `MAX_WAITING`, `WAITING_MS`); what
waits is let go when eusafe quits. A save that waited through a lock is written only if the browser it came from
is still one eusafe allowed. Jim's word on the bounds, the same day: as built, until real use shows a legitimate
flow hitting one.

**2. Which program is asking: every holder named or counted, and every name cleaned.** The list of programs
holding the connection was cut at four without a word, so four well-known programs holding the socket hid a
fifth. It is now one program a line, the first four and then "and N more programs, not named here"; more than
one line is never "one program", so nothing is ticked or remembered for it. A program's file name is whatever
its owner called it: it went into the three questions (allow a browser, an SSH signature, the terminal command)
as it came, line breaks and signs that turn text round included, as did the SSH sign-in's user name and the name
the terminal command asked for. All go through `Shown.name` now (`Peers.line`, `askerLines`, `SecretDoor.shown`),
each program on a line of its own in a fixed-width face; a file name that had to be changed to be shown says so
and is never taken for a file a person could check. *The SSH tick "until eusafe locks"* was for the program's
file alone, and the file is all the kernel says of a process: `/usr/bin/ssh` with anything loaded into it
(`LD_PRELOAD`) is `/usr/bin/ssh`. The tick is now for one key, one program file AND one terminal session (the
session's first process and when it started, the kernel's own, `Peers.session`), is offered only where there is
exactly one named program in a session with a terminal, and its words say so: "Don't ask again in this terminal
for this program and this key, until eusafe locks". What it still does not see, said as it is: something loaded
into that ssh in that same terminal. A person who wants every signature asked leaves the tick alone.

**3. The key and the disk.** While eusafe is unlocked the key is in its memory, and three ways led from there
to a file with nothing in any of them. *A core dump* (a crash in native code, or a signal any program of the
account can send): eusafe sets its own limit for a core file to one byte, soft and hard, first thing
(`Harden.now`, through the C library, or `prlimit` where that cannot be called); the kernel then writes no file
and starts no collector (apport, systemd-coredump) for it, which a limit of zero would not stop. *A heap dump
through Java's own door* (`jcmd`, `jmap`): eusafe's Java is started with `-XX:+DisableAttachMechanism` and
`-XX:-CreateCoredumpOnCrash`; the build reads the packed launcher's own options and makes no package without
both (`checkPackedFlags`). *Sleep to disk*: eusafe locked only after waking, so hibernation wrote the key into
its picture of memory. Now, while unlocked, eusafe holds logind's delay lock (through `systemd-inhibit`, a child
that only waits), hears `PrepareForSleep` on the system's bus (from logind's own name only: anyone may send a
signal there, so the sender is asked of the bus), locks, waits until the key is wiped (at most three seconds),
and only then lets the sleep go (`BeforeSleep`). The lock on waking stays as the second line.
*What this does not do*, as §2 now says: a program of this account that the system lets read another's memory
(`ptrace`, `/proc/<pid>/mem`; on Ubuntu only a parent may, `kernel.yama.ptrace_scope` 1) reads the unlocked key
as it reads keystrokes. Marking eusafe "not dumpable" would close that and was not done: the family's shell
extension and windows tell a family program by its file under `/proc`, which only the system can read of a
program so marked, and eusafe would not be known as itself; this is a decision for Jim (below). Memory is not
pinned, so on a computer whose swap is not encrypted a page holding the key can be written there while eusafe is
unlocked. Java options from the environment (`_JAVA_OPTIONS`, `JAVA_TOOL_OPTIONS`) come after eusafe's own and can
undo the flags: eusafe says so in its window when it is started with any. Where there is no systemd, or logind
does not wait, eusafe locks as it hears of the sleep if it gets the time, and on waking as before.

**4. A made password is held under exactly its own host** (eusafe-core `Made.hold`; the phone's too). A second
password made at another host of the same site was written as a new version of the entry held for the first
host; it is an entry of its own now, found by `Matching.exact`.

**5. A longer memory on top of the five-minute windows.** The windows forgot, so twelve different entries every
five minutes went for ever with no question: some two hundred logins in an hour and a half. Past 30 different
entries (logins, made passwords, identities, passkey sign-ins) since eusafe was unlocked, its own window asks
once, saying how many went and which program asks, as the computer says it; a yes lets 30 more go before it asks
again, a lock starts the count again. The short windows stand as they were; this is on top of them. Listings are
paced too (`logins` and `passkeys` 60 a minute and 600 an hour, `forms` 30 a minute), and searches name only 40
different logins of other addresses an hour: at sixty searches a minute of eight rows each, two letters at a time
named most of a vault in a minute or two.

**6. A window asked for from outside comes up locked.** A browser's `show` (which needs no token), the family
socket's `show` and `open`, and a second start of eusafe put an open vault, or a named entry, on the screen at a
moment of another program's choosing. Where the window is not showing (put away to the tray, or down in the bar)
and the vault is open, eusafe locks first and what comes up is the locked page (`SafeStay.askedFor`); a window
that is showing only comes forward. The tray's own Open eusafe and Unlock are the person's hand and open what is
there. The cost, for Jim to weigh (below): eubrowser's "Open in eusafe" and the launcher's icon ask for the PIN
or fingerprint again when eusafe sat unlocked in the tray.

**7. A copied secret's time goes on through a sleep.** It was counted by a Java timer, which stands still while
the computer sleeps: a password copied before the lid was closed stayed on the clipboard for the rest of its
time after. It is counted by the computer's own clock, time asleep included (`SteadyClock`), looked at twice a
second. Settings says, beside the time, that a clipboard-history program keeps what is copied and eusafe cannot
take it out of there.

**8. What this computer keeps about other programs carries eusafe's seal.** `bridge.json` (which browsers may
fill, whether the SSH agent and the terminal command are on, what closing the window does) is a file any program
of the account can write, and it was believed as read: a line added from outside was an allowed browser at the
next start, with no question. The file now carries a MAC over its settings under a key only the open vault can
make (eusafe-core `VaultKeys.localMac`, HKDF of the vault key under its own label). With the vault open, before
anything is given through any of the three doors, the seal is looked at once (`Bridge.trusted`): it fits, or the
settings are ones this run of eusafe wrote itself while locked, or nothing in them reaches eusafe at all, and
they stand, sealed where they were not. Otherwise nothing in the file is believed: filling, the SSH agent and
the terminal command go off, no browser is allowed, the close switch is as never chosen, and eusafe's window
says so in words that stay; each browser then asks to be allowed again in the question that names the program.
**The first start after this update is such a case** (no file from before carries a seal): once, on each
computer, filling, the SSH agent, the terminal command and the close switch are off again and eubrowser asks to
be allowed. What the seal does not do: a program that can write the file can still delete it (the same reset),
and while eusafe is locked nothing can be checked; nothing of the vault is given then either.

**9. Questions rest, one rule for every door.** A browser asking to be allowed while the filling is on, a login
"for another site", an SSH signature while locked and the terminal command could each be asked without end, each
time in front with the keyboard. The bridge, the SSH agent and the terminal command now count in one place
(`AskRest`): three questions of one asker refused, closed or left unanswered within ten minutes rest that asker
for ten minutes, six of all askers together rest every door; an unlock box brought up for a program and not used
counts as one, and is forgotten at an unlock (which also ends a rest such boxes began, §14.55). While a door rests it brings nothing to the front and takes no
keyboard: the asker is refused at once, and eusafe's window and the tray's menu say until when. A yes starts
an asker's count again. A question left unanswered counts: it stood in front for its whole time. The passing
word of a rest never takes the place of words that stay in the window (a save that did not happen). A passkey's rest
per site stays as it was, beside it.

**10. Words made true, and one start for the three doors.** The unlock box said "eubrowser asks…" whichever
browser asked; it names the one that did. The headers of `Peer.kt` and eu-desk's `FamilyPeer` said the doors
"ask through this" when two of them did not: all three do now. The bridge looked at who owns its socket's folder
before listening; the SSH agent and the terminal command only set its permissions. One start for all three
(`Peer.listen`): the folder is made, closed, then looked at (this account's own, no other account may enter),
and nothing listens in one that is not; each door says which of them stays off.

**11. An SSH listing no longer gives entry titles.** Any program of the account may list the agent's keys, with
no question, and each came with its entry's title. A key is listed under its own comment (what its `.pub` file
carries), cleaned, or "eusafe" and the end of its fingerprint; the question in eusafe's own window still names
the entry, to the person.

*Looked at besides, as asked: what a page remembers when the window hides or eusafe locks.* Every page of
Setup, VaultScreens, HandoverScreens, ShareScreens and the import pages is drawn inside the one
`key(model.pagesLeft)` of `EulockApp`, dialogs included, so what they remember goes when the pages are left; the
quick-find window, the unlock box and the small question window are composed only while they show. What lives in
the model across a window put away unlocked (an import being reviewed, a hand-over under way) is cleared at the
lock and is no more than the open vault behind it. Nothing was found to change.

*Tested* (`scripts/gb :eusafe-desktop:test :eusafe-core:test :eu-desk:test :eusafe:testDebugUnitTest`).
`BridgeVerbsTest`: the table against the handlers and this document; `keep` into a saved login and `formSave`
into a saved address bounded, said and kept in history; new things paced by five minutes and by the hour; eight
wait for an unlock, the ninth is told "locked", and one that waited too long is let go and said; listings paced
and searches naming forty different logins and no more; the question past thirty entries since the unlock, with
its count and program, once, and again thirty later, and the count starting again at a lock; `bridge.json` with
a line added, a switch turned, its seal taken away or made up, or from before the seal: none believed, all put
back, said, and the SSH agent and terminal door ended; one eusafe wrote itself while locked: its own; three noes
rest a question at the bridge and six rest every door; the unlock box three times and no fourth; the unlock
reason naming the browser that asked. `AskRestTest`. `HardenTest`: the kernel says one byte after each of the
two ways; a child has it too; a Java started with the flags gives `jcmd` no heap dump (a Java of the test's own,
never a running eusafe), and one without does; options from the environment are said; the build file carries
the program's flags. `BeforeSleepTest`, on a bus of the test's own with a made-up logind and a stand-in for the
hold: lock asked, key wiped, and only then the sleep let go; a signal from anyone but logind's name not heard; a
lock that does not finish holds the sleep three seconds and no longer; a test cannot reach the system's bus or
logind at all. `PeerTest`: five holders give four lines and "and 1 more program", a file name with a line break
is one line and not "one program"; no door listens in a folder that is another account's or open to others; a
window asked for from outside while out of sight comes up locked, and Main.kt's three ways in all go through
it. `SshAgentTest`: the tick holds in its terminal and not in another, nor without one, nor for a cleaned name;
three noes rest the agent; nothing is listed or signed when what was kept is not eusafe's own; a listing names a
key by its comment, never its entry's title; the session read from the kernel's line. `SecretDoorTest`: three
noes rest the command; what is shown of the asker is cleaned. `DeskUseTest`: a copied secret cleared the moment
the clock has passed its time through a sleep. eusafe-core `MadeTest`: a made password held under exactly its
host; the local MAC needs the open vault and is a key of its own.

*Mutation: each fix taken out, and the test that then fails.* Thirty-four changes, each putting one fix back to how it was, in three runs of the named test classes (so
that no test was failed by two of them); every one failed a test that says what was lost, and nothing else of
those classes failed. `keep` with `into` unpaced, `formSave` with `into` unpaced, a new `save` unpaced, `hold`
unpaced: "expected slow-down". No cap on what waits: the ninth is "queued". What waits never let go: the old ones
still there. No longer memory: login 31 goes with no question. Listings unpaced; searches naming without end:
"expected 40 but was 45". The file believed as read (`trusted` always yes): the seal's test. `pair` never
resting, the unlock box without end, a rest that never begins: "nothing is brought to the front while it rests",
"no fourth box", and the agent's, the command's and the passkey sheet's rests with them. "eubrowser asks" whichever
browser: the reason's test. The list cut at four without a word; a file's name shown as it came: "one line
expected 1 but was 2". The window shown as it is: "locked" never comes. The folder not looked at: "filling in
eubrowser: null". The tick by the file alone; titles listed: "the entry's title is not said to whoever lists".
The terminal's door not asking whether what was kept is believed; the name asked for shown as it came. The sleep
let go before the lock: "sleep let go (key held: true)" comes first. Anyone's signal heard: "only logind's word
counts". A timer that stands still in sleep: "timed out waiting for cleared as the computer wakes". A limit of
zero: "through the C library". The launcher without the flag: the build's own check refuses, "The launcher packed
with eusafe does not start Java with -XX:+DisableAttachMechanism … No package is made without it", and
`HardenTest` beside it. A row of the table that differs from this document: "docs/EUSAFE.md carries the row of
hold as the code has it". `Made.hold` by site: "Values should be different". And in eusafe-core, the three rules
the core's own tests did not hold (below): each taken out fails its new test.

**Three core rules given tests of their own, the same day** (asked for by the lead; the rules are the phone
round's of §14.46). The names an authenticator export gives for the keys it passes over are cleaned before they
are said (`WaysInAndOutTest.theNamesAnExportGivesForKeysPassedOverAreCleaned`); an address names no host when
its host is longer than 253 characters or holds a mark that only steers the text, a character with no meaning,
half of one or a separator of lines (`ForeignWordsTest.anAddressNamesNoHostWhenItsHostIsTooLongOrHoldsSteeringMarks`);
a site's words for itself and an account are kept without controls, line breaks or steering marks and cut after
the cleaning (`ForeignWordsTest.aSitesWordsAreKeptWithoutControlsBreaksOrSteeringMarksAndNotEndless`). With the
rule taken out of `Totp.kt`, `Import.hostOf` or `Passkeys.clean`, its test fails and the other two pass.

*Not tested, and why.* Nothing here was run against the real session bus, the system's bus, logind, a real sleep
or hibernation, a real crash, or Jim's session. `BeforeSleep` was tried on a bus of the test's own with a
made-up logind and a stand-in for the hold: that `systemd-inhibit` takes logind's delay lock, and that logind
waits for eusafe within its own five seconds, is read from their documentation and never seen. The core limit is
the kernel's own word for the test's Java and for the packaged eusafe; no crash was made to see that no file
appears. That the launcher's flags reach the Java machine is read from the packed launcher's options file, and
`jcmd` was tried against a plain Java started with the same flags, not against the packaged eusafe. Main.kt's
wiring (a window down in the bar counts as not showing; the tray's Open is not "from outside"; the sleep's hold
taken at unlock and let go at lock) is read in the code and held by a test that counts the three call sites in
the source; never seen on a real screen. The three questions' new layout (each program on a line of its own) and
the longer memory's words were never looked at on a screen. The first-start reset of the seal was run as a test
and in the play, never on a real vault. No real ssh was run for the tick's terminal session: the session is read
from made-up kernel lines, and from this test's own process only to see that it reads.

*Three things that are Jim's to decide*, each built the careful way meanwhile. (a) The first start after this
update switches filling, the SSH agent, the terminal command and the close switch off once and says so (finding
8): the other way would be to believe an unsealed file one last time, which is believing exactly what the
finding says not to. (b) A window asked for from outside while eusafe sits unlocked in the tray comes up locked
(finding 6), so eubrowser's "Open in eusafe" and the launcher's icon cost one more unlock; the tray's own Open
does not. (c) eusafe is not marked "not dumpable" (finding 3): doing it would also stop another program of the
account from reading eusafe's memory where the system allows that, and would make eushell's extension and the
family's windows stop recognising eusafe by its file, until they learn another way to know it.

*Seen running and proved, 2026-12-25.* In a clean copy of the commit: `:eusafe-desktop:test` 279 tests (5 skipped
as before), `:eusafe-core:test` 460, `:eu-desk:test` and `:eusafe:testDebugUnitTest` 249 together, and
`:eusafe:compileDebugKotlin`. One of them failed once in the first run, under a machine short of memory:
`TravelRoomsWiringTest.travelTakesWhatIsSharedThroughARoomOffAndTheReturnBringsItBack`, which is eusafe asking
eusync and none of this section's code (eusync's pass had ended before eusafe's first look, so eusafe said
"eusync hasn't said yet"); run alone three more times and in a second whole run it passed each time. It is
written here because a test that fails once in five is a fault of its own, not looked into here. The packaged
eusafe and eumessages built from that copy went through the `closes` play (`EUT_PLAY=closes
eushell/tests/run.sh`, 73 checks, none failed): the core limit of the packaged program is one byte; a switch
written into `bridge.json` by hand is not believed after the unlock, and the file is sealed; with the file
eusafe itself sealed, the terminal command's question comes to the front and its close gives nothing. **The play
found a fault in its own made-up vault, not in eusafe**: `SafeTrayTest.aMadeUpVaultForThePlay` turned the
terminal command on in a `Bridge` that had never looked at what was kept, so the switch was put back, and the
"sealed" file it left said the command was OFF; the test waited only for a seal. It now looks first, as the
running program does when the vault opens (Main.kt), and waits for the seal with the command on. What that
shows about eusafe itself: a switch turned in the instant between an unlock and that first look would be put
back with the words about settings not its own; it errs to the closed side and takes a person faster than the
window can be reached, so it is left. `checkPackedJava` for all fourteen desktop apps: thirteen in the tree as it
stands and eubooks from the clean copy, because eubooks does not compile in the tree while another's unfinished
work is in it; all pass, and `checkPackedFlags` for eusafe with them.

### 14.36 A hand-over asks eusync at every step, and its page says when eusync does not carry, 2026-12-23

**What happened.** Jim, on his phone (the new device) and his computer (the one with the vault), release
2026-12-23, both apps open: "6 figures initially never appeared, just says waiting for it ... manual quick sync
and 6 figures appear ... computer still never shown a box to type into. manual quick syncs again on phone and it
arrives. entered, desktop says sent. manual quick sync on phone again and im in. so seems clear that phone just
wasnt doing its syncs as it claimed to be." The computer's side worked by itself each time. Every step on the
phone's side, in both directions, needed Quick sync pressed in eusync.

**The cause** (one line of eusafe; eusync on the phone did what it was asked, once). A hand-over asks eusync to
carry through `handCarry()`, which read: ask "unless it is already at it", `eusync?.running != true`. `eusync`
is the last answer eusync gave to anybody in eusafe. Every answer to "carry" says running: the run was queued a
moment before (the phone: `VaultDoor.vaultRunning` = a job of `eusync-vault` not finished; the computer:
`DeskVault.asked > 0`). So after the first ask the model held "running" until something asked again how it
stands. On the computer's page something does: `EusyncStanding` follows eusync every 8 seconds or less
(`followEusync`), which is why its asks went on, every 10 seconds, and it worked. On the phone's page (Bring
eusafe here, `RecoverScreen`) the only loop that asks stops once the vault is there, and there is no
`EusyncStanding`. So on the new device **the first ask of a hand-over was also the last**:

| Trip | Who writes, where | What carried it on 23 December |
|---|---|---|
| 1. the phone's ask | eusafe, `files/carry/handover/new.json` | the hand-over's first (and only) ask: left by itself |
| 2. the computer's key | eusafe, `~/.local/share/eusafe/carry/handover/have.json` | sent by itself; fetched on the phone only by a pressed Quick sync (or the 15-minute timed pass) |
| 3. the phone's reveal | eusafe, `new.json` again | only a pressed Quick sync |
| 4. the computer's sealed answer | eusafe, `have.json` again | sent by itself; fetched on the phone only by a pressed Quick sync |

Left alone, trips 2 to 4 each waited for the phone's timed pass (asked for every 15 minutes, later when Android
holds it): three of them do not fit in the hand-over's ten minutes (`Handover.SESSION_MS`), nor the reveal and
the answer in the two minutes the figures have (`FIGURES_MS`). As built it could not complete between a phone
and a computer without pressing.

**Why no test saw it.** `HandoverFlowTest` gave each device an eusync that ran the pass inside the ask and
answered "not running" every time. No eusync does that: both real ones queue a run and answer "running". And the
test's phone never had the page's own asking pattern.

**What was looked at and is not the cause** (read 2026-12-23, so the next reader need not): the phone's door lets
`handover/` through (it is not `with/`, the one part ever kept out; `handoverDir()` sets the vault's wish, which
opens the door whole); both files are far under the door's 512 KB; the ask is a real call to eusync's family
door, which queues expedited work (`EusyncWorker.vaultNow`) that runs the same vault pass Quick sync runs
(`RoomSync.syncVault` → `VaultPass.run`), both ways, listing the folders on Drive each time (no cheap look, no
"nothing changed" shortcut: the pass is scoped and never skips); that work is not held by the eusync screen
being up, nor by the pause; it never goes on WorkManager's retry ladder. The files travel in the record's own
folder on Drive, `eusuite/eulock/handover/`, with the vault. Each file has one writer, so no both-changed copy
is made of it in the ordinary case. `CarriedFile` and the size-and-time rule (§14.33, eusync's spec §14) are
sound here: a file written "now" is read and compared, never skipped.

**Built.**
1. `LockModel.handCarry()`: a "running" is asked about again (how it stands, no run) before it is believed,
   once a turn at most; then eusync is asked to carry. A run in flight when a step was written is looked at again
   two seconds later, not ten, so the step leaves with the next run and not the one after. The answer says
   whether it asked, and only then does the ten-second clock start again.
2. Lighter while nothing happens: every 10 seconds for three minutes after the last message, then every 20.
3. `handSlow`: eusync has had a run going, or waiting to start, for more than 45 seconds on end while a hand-over
   waits. The waiting pages (both sides, all steps) then say, with an Open eusync button, one of:
   - "eusync on this phone does not answer, so nothing is carried between your devices. Open eusync and press
     Quick sync, then come back here: this goes on from where it is."
   - "eusync on this phone carries no record yet, so it cannot carry this. Open it and join the folder your
     eumeter record is in."
   - "eusync on this phone could not carry this step: (its reason). Open eusync and press Quick sync, …"
   - "eusync on this phone was asked and has not finished. Android may be holding it back to save battery, or it
     is in the middle of a long sync. Open eusync and press Quick sync, …"
   Nothing is shown while eusync is carrying as asked.
4. eusync on the phone writes eusafe's asks into its run log (queued, or "one is already waiting to start") and
   what each asked run did, so the next time the question is "did the ask arrive", the log answers it.

**What it costs.** Each ask is one vault pass: a listing of the record's root, `eusuite/`, `eusuite/eulock/` and
each folder of the vault (about six requests to Drive, no transfer when nothing moved). A hand-over that waits
its whole ten minutes makes about forty such passes on each device, some 250 small requests; one that goes
through makes about ten. Google's limit is in the thousands a minute; this is nowhere near it. On the phone each
ask is a short piece of expedited work; Android gives an app a daily allowance of those and runs the rest as
ordinary work, which it may delay: that is the fourth line above. Only while a hand-over is under way; nothing
is added to any schedule.

**Not built, and why.** One request in place of six, by asking Drive's changes feed first (eusync's cheap look):
the feed is only believed under its four belts, a person's own "Look again" must always look in the folders, and
an eusync older than the eusafe asking would answer a new word by doing nothing. It needs a word of its own in
`VaultCarry` and both eusyncs updated first. Question for Jim: docs/FOR_JIM_DECISIONS.md.

**Everything else eusafe asks of eusync, read for the same fault.** None has it: each either asks once and shows
a page that follows eusync, or waits in a loop that asks how it stands.
- *Keep it with eusync / Sent*: asked at once; the page follows. Sent within the run (seconds), no press needed.
- *A changed or new password*: eusafe does not ask eusync at all on a save, and never did. It leaves with
  eusync's next run on that device (the timed pass: 15 minutes asked for, later when Android holds it; or a
  press) and arrives with the other device's next run. Honest wait without pressing: up to about half an hour,
  usually less; with Quick sync on each, seconds. Whether a save should ask: a question for Jim.
- *Shared through a room*: the same, and never with a pressed Quick sync (the people pass rides the timed and the
  full runs only).
- *Travel, Remove this device*: each asks, then waits on eusync's answer in a loop of its own. No press needed.

**Tested.** `HandoverFlowTest` now gives each device eusync's own `VaultAsk` over a host that queues a run on a
thread of its own and says "running" until it ended, as both real ones do, and its phone asks as the page does.
New: `everyStepIsAskedForAlsoWhenEusyncLastSaidRunning` (eusync's last answer before the hand-over is "running",
as on the phone; under the old rule no run is asked for after that, so the ask never leaves and the figures never
come: by reading, the test was not run against the old rule) and `aRunThatDoesNotStartIsSaid`. Six tests, passed.

**Never tried.** A phone or an emulator: the door's call, WorkManager and Android's own delays are not in any
test here. The modules have no Robolectric; a JVM test cannot run the provider or the work queue. What would: the
emulator's eusafe and eusync (debug builds) against a stand-in Drive on 10.0.2.2 and a computer's two programs
in a throwaway home. That needs a debug-only stand-in for Google's sign-in and address in the phone's eusync,
which is proposed in the decisions and not built.

**A fresh hostile read of this change.** *Can another app make eusync run?* No more than before: the door
answers `vault` to eusafe's package alone, as Android names the caller; nothing here adds a caller or a method.
*Can eusafe be made to ask without end?* The asks stop with the hand-over (ten minutes, or the page left); while
eusync says "running" only its standing is asked, once every two seconds, which reads eusafe's own folder and no
network. *Anything running with the vault locked that did not before?* The new device has no vault open by
design; the device that has it still stops at the first turn after a lock. *Does the page say more than it
should?* eusync's own reason is shown as eusync gave it, as `EusyncStanding` already does.

### 14.37 A passkey made in eusafe is made checked, and says it is eusafe's, 2026-12-23

**What happened.** Jim made his first real passkey, for a Google account, in eubrowser on the computer. Google's
page then listed it as "iCloud Keychain … This key can only be used with a password", beside 1Password's, which
has no such line. His words: "so why is it saying an apple keychain, and why does the passkey for eusafe still
need a password when 1paswword doesnt? whats going on here?"

**The two causes, both eusafe's.**
1. *The name.* What a site keeps of a passkey's making includes sixteen bytes that say which model of
   authenticator made it (the AAGUID, WebAuthn Level 3 §6.5.1). eusafe sent sixteen zeros, "not said" (§14.10:
   so a site would not learn whose program made it). Sites name a passkey from those bytes through a public
   list; one maker's synced passkeys also send zeros, and a site that sees zeros on a passkey that syncs takes
   its guess. The name was Google's guess from eusafe's zeros. (Read from the standard and the code; Google's
   page was not asked from here, and no public service was contacted.)
2. *The password.* A passkey's making and every sign-in carry one bit, "user verified" (UV, §6.1): the
   authenticator itself checked who is at the device. eusafe sets it only when it checked the person within
   the last two minutes (`Passkeys.UV_FRESH_MS`), and that stays. But it ASKED for that check only when the site
   said `userVerification: "required"`. Google says "preferred", which is also what the standard reads when a
   site says nothing (§5.4.4, §5.5, §5.8.6). Jim's eusafe had been open longer than two minutes, so the passkey
   was made unverified, and Google rightly treats such a one as a second step beside the password.

**Built.**
1. **The check is asked whenever the site requires or prefers it** (`Bridge.uvWanted`); only "discouraged"
   skips it. At a making and at a sign-in, with nobody checked in the last two minutes, eusafe's own window
   asks for the passphrase (the question's small window, §14.35: in front, with the keyboard, naming the site
   as eusafe itself checked it and what is asked), then signs with UV = 1. Within two minutes of an unlock or
   of the last proof nothing more is asked.
   - *A making without the proof makes nothing.* "Not now", the window closed, a wrong passphrase, or the two
     minutes of the question running out: the site gets NotAllowedError and eusafe keeps nothing. A passkey is
     never made weaker than the site asked without a word.
   - *A sign-in without the proof* is refused, with one way round, by the person's own choice in that window:
     where the site only PREFERS the check and the passkey was made unchecked (one from before today, or made
     for a site that said "discouraged"), the window also offers "Sign in without the check", under the words
     "This passkey was made without that check, so the site may take it without one. It will then ask for your
     password as well." The signature then says UV = 0, which is the truth. A passkey made checked is never
     offered that. eusafe remembers which is which in one word kept with the passkey (`"uv": true`,
     `Passkey.madeVerified`; docs/EUSAFE_FORMAT.md §17).
   - UV is still set from one place only, `LockModel.provedWithin`: never from the site's word, the browser's,
     or a yes in the window.
2. **eusafe's own model in place of the zeros**: `Passkeys.AAGUID_TEXT` =
   `0b200d29-d2bb-435e-9238-e37db822e0dd`, made once at random and written into the source; the same in every
   eusafe. Attestation stays "none" (§8.7): eusafe proves nothing about itself. What it gives away: that the
   passkey was made by eusafe, as every password manager's value says which manager. It is shared by everyone
   who uses eusafe, so it says nothing of who, which device or which vault. Until the value is in the public
   list sites take names from, a site shows such a passkey by its own generic word or as unknown; how Google
   words it was not looked at. Being in that list is a public act under the project's name and is Jim's to
   decide (docs/FOR_JIM_DECISIONS.md B20); nothing was sent anywhere.
3. **What else a site reads**, each checked against the standard and what the browser's layer hands the page
   (`eubrowser/desktop/layer/eulock/EulockPasskeyChild.sys.mjs`):

   | What | Standard (Level 3) | Before | Now |
   |---|---|---|---|
   | UP, BE, BS, AT flags; counter 0 | §6.1 | right | the same |
   | UV | §6.1, §5.8.6 | only asked for on "required" | asked for on "required" and "preferred" |
   | AAGUID | §6.5.1 | zeros | eusafe's own |
   | attestation "none", canonical CBOR | §8.7 | right | the same, now tested byte for byte |
   | `authenticatorAttachment` | §5.1 | "platform" | the same (the passkey is in this device; what the large managers say) |
   | transports | §5.8.4 | ["internal"] | the same; not "hybrid" (eusafe does not sign for another device over a QR code) |
   | `credProps.rk` when asked | §10.1.3 | true | the same (every passkey eusafe makes is found by a sign-in that names no account) |
   | `prf` asked at a making | §10.1.4 | absent | `{enabled: false}`: not done, and said |
   | `largeBlob` "preferred" at a making | §10.1.5 | absent | `{supported: false}` |
   | `largeBlob` "required", or an enforced `credProtect` level above the plain one | §10.1.5, CTAP 2.1 §12.1 | eusafe answered, ignoring it | the engine's own function answers: eusafe could not keep that promise |
   | `getPublicKey`, `getPublicKeyAlgorithm`, `getAuthenticatorData`, `getTransports`, `toJSON` | §5.2.1 | there | the same |
   | `isUserVerifyingPlatformAuthenticatorAvailable()` | §5.1.6 | true whenever the switch was on | true where this browser is allowed by eusafe and its passkeys are on, by the browser's own settings (eusafe is not asked: a page must not learn whether it runs); else the engine's own answer |
   | a sign-in from the page's autofill list (`mediation: "conditional"`) | §5.1.4 | the engine's | the same: eusafe's passkeys are not in that list. Not built |
   | `getClientCapabilities`, the signal methods, related origins | §5.1.7, §5.1.10, §5.11 | the engine's | the same: eusafe claims none |

**What Jim does about the passkey he made.** A site records how a passkey was made, at the making; nothing in a
later sign-in changes that record by the standard (a sign-in carries its own UV bit and no model), and whether
Google would relabel one that later signs in verified was not tried (it would mean asking Google). So, once
this eusafe is on the computer: on Google's page remove the passkey listed as "iCloud Keychain" (made 23
December); in eusafe open that login and remove its passkey (Remove…); then on Google's page add a passkey
again and type the passphrase when eusafe's small window asks. In that order: with the old one still on
Google's list, Google names it as already there and eusafe makes nothing. 1Password's stays where it is until
then. The old one would keep signing in meanwhile, as the second step it is.

**The phone (`PasskeyActivity`, Android's Credential Manager): what must hold there.** Not changed here (another
helper has those files today); the core it stands on is (`Passkeys.make` writes eusafe's model and the
`"uv"` word by itself).
1. `PasskeyWire.Create` and `.Get` carry only `uvRequired`. They must carry the site's word: "required",
   "discouraged", and everything else (nothing said, an unknown word) is "preferred".
2. At a making: where the word is not "discouraged" and `model.provedWithin(UV_FRESH_MS)` is false, the sheet
   asks for the proof (the fingerprint or PIN prompt of eusafe's own unlock IS the proof) before `make`;
   without it, cancel: nothing is made. (`make` today continues with UV = 0 on "preferred".)
3. At a sign-in: the same; and only for "preferred" with a passkey whose `madeVerified` is false may the sheet
   offer signing without, in the computer's words.
4. UV only from `provedWithin`, as now. The sheet usually opens by unlocking, so the proof is fresh; the gap is
   a vault held open from before (`PasskeyHold`, or eusafe already open) for more than two minutes.
5. `PasskeyWire.registration` says `credProps.rk` whether or not the site asked; it should say it only when
   asked, and answer `prf` / `largeBlob` as the computer does.

**Tests.** eusafe-core `PasskeyTest`: the making's bytes against the standard's layout for every pair of UV and
backed-up (site hash, flags, counter, eusafe's model, id length, id, key; the attestation object's CBOR); a
passkey from before signs as before and carries no model. `BridgePasskeyTest`: preferred, nothing said and
unknown words ask for the proof at a making and make nothing without it; with it the passkey is made verified
and carries eusafe's model; a preferring sign-in asks, signs verified, and does not ask again within two
minutes; discouraged asks nothing; required as before; "without the check" only for a passkey made unchecked
at a site that only prefers, signed UV = 0; three answers of no and the question rests five minutes, per
registrable domain, the browser told "resting"; a question that ran out is not a no; of more sites than are
remembered the oldest is forgotten.
`eubrowser/desktop/tests/eulock_passkey_test.py` (closed, a copy of the engine, its own home): the page asks
"preferred" with `credProps`, `prf` and `largeBlob`; the relying party written apart reads UV in the making and
in the sign-in, and eusafe's model.

**A fresh hostile read.** *Can a page get UV = 1 without a real proof?* The bit is computed in one place from
`provedWithin`, after the question, and again nothing else: a yes with no proof behind it, a "weak" yes, the
site's word and the browser's word all leave it 0 (each has a test). Inside the two minutes after a real proof
any site the person signs in to gets UV = 1 without a second question; that is the window's meaning, and the
person still chose that passkey in the browser's own list. *Can a page bring the box up in a loop, to annoy or
to fish for the passphrase?* A page cannot reach eusafe: the browser's own panel comes first, its rows dead for
the first half second, one unasked list per document; only a person's press there reaches eusafe. Past that,
one passkey question at a time ("busy" for the rest), and three answers of no for one site (its registrable
domain; a question that ran out unanswered is not one) rest the question for five minutes (`Bridge.PASSKEY_NOS`),
said in the browser's own panel and once in eusafe. The passphrase is typed only into eusafe's own
window, which names the site as eusafe checked it; a page that draws a look-alike is the phishing of §2, and
this change gives it one new thing to imitate: people will now see that box more often, so the habit of typing
the passphrase when a site wants a passkey is stronger. The answer to that is the same as before: the box is
never in the page. *The proof box and a lock*: a lock answers the question no (`closeAsks`). *Does the model
value leak more than said?* It is in the making only, to the site the person chose to make a passkey for.

**Never tried.** Google, or any real site. Jim's own eubrowser. The phone.

### 14.38 A change is sent when it is made, and fetched when eusafe is opened, 2026-12-23

**Asked.** Decisions B19.1, Jim: "all recs ok". Until now eusafe asked eusync to carry in two places only: when
the vault was first kept with it, and during a hand-over (§14.36). A password changed on one device left with
eusync's next run of its own there (a quarter of an hour on a phone, later when Android holds it back) and
arrived with the other device's next run; the together guide had Quick sync pressed on both for it.

**What eusafe does now** (`LockModel`, shared by the phone and the computer):

- *After every piece of work on the open vault* (`saveNow`, `changeNow`, `work`) and in the look that runs every
  three seconds while it is open (`lookForNews`), it reads what the carry folder holds (`CarryFolder.stampAll`:
  the names, lengths and times of the vault's own files there, a local listing) and compares it with what was
  there when eusync was last asked. Different: eusync is asked (`sendWhatChanged`). The comparison, not the
  call, decides: work that wrote nothing asks nothing, and a write by a path nobody thought of is still seen
  within three seconds.
- *At every unlock* it asks once, changed or not (`askCarryQuietly`): eusync's run goes both ways, so what the
  other device sent is here a few seconds after eusafe is opened, and the look above reads it in.
- *What another device's run brought in* moves the baseline and asks nothing (it came from eusync).
- *Several saves close together make one ask*: an ask waits a second and a half, and a newer one replaces it.

**Quiet, by rule** (`askCarryQuietly`). The vault must be kept with eusync (`folderRef == EUSYNC_REF`) and
eusync installed; then eusync is first asked how it stands (`state`), which starts nothing, and asked to carry
only if it answers that it carries a record. A computer whose eusync is not running is not started for it (a
closed app stays closed); a phone's eusync that has no record is not asked. Nothing is shown in any of these
cases: no prompt, no word about installing or setting up eusync, no error. The change then leaves as it did
before, with eusync's next run. Never while locked: both paths need the open session, and the settle time is
checked again after it.

**What it costs.** One vault run of eusync per save or burst of saves and one per unlock: the folders of the
vault listed, about six requests, no transfer when nothing moved (docs/EUSYNC_SPEC.md §15). On a phone that is
an expedited job each time; a person who opens eusafe thirty times a day asks thirty short runs. No permission,
no notification, nothing standing.

**Read against it.** *Can a run feed itself?* A run that brings another device's lines changes the others'
stamp, which moves the baseline without asking. A run that rewrote one of this device's own files would ask
once more, and that run changes nothing. `aSaveAsksEusyncByItselfAndQuietlyWhereItCannot` counts the asks.
*Can another app make eusafe ask?* No: the asks come from eusafe's own saves and unlocks only. *Does a locked
eusafe ask?* No. *Does it start eusync?* No (`state` first).

**Tested.** `HandoverFlowTest.aSaveAsksEusyncByItselfAndQuietlyWhereItCannot` (eusafe-desktop): a computer's real
model over eusync-core's real vault ask and vault pass and a made-up cloud. Five saves close together make at
most two asks and the lines are in the cloud with nothing else pressed; with eusync not answering, and with
eusync carrying no record, a save asks nothing and says nothing; a save followed by a lock within the settle time
asks nothing.

**A phone and a computer, the whole real way** (2026-12-23, `eusync/tests/phone_computer.sh`,
docs/EUSYNC_SPEC.md §16): the emulator (Android 17) with the debug eusync and eusafe, eusync carrying to a
stand-in for Drive on this computer, and a computer's eusafe model over eusync-core's vault ask and pass, in a
network with no way out. Nothing was pressed in eusync on either side at any point:

| Step | What was seen |
|---|---|
| The computer makes a vault, Keep it with eusync | in the stand-in |
| The phone's first page | "Open your vault on this phone": found through eusync by eusafe's own asks |
| Bring page, a PIN, Get in from your other device | six figures on the phone 12 seconds after the press (§14.36) |
| The figures typed at the computer | handed over; eusafe open on the phone 10 seconds later, the login in it |
| A password changed on the computer, nothing else | in the stand-in by eusafe's own ask after the save |
| eusafe closed and opened on the phone, the PIN | the new password shown; the entry had its second version within 7 seconds of the unlock |
| A login added on the phone, nothing else | the phone's run log: "eusafe's ask, a run for its vault queued", then "sent"; at the computer once it looked |
| Then nothing changed | no further ask in the phone's run log in the minute after |

Those steps were first walked by hand through the script's helpers (the times above), then the script ran
them alone: 13 of 13, the new password on the phone 9 seconds after the unlock, nine asks of the phone's eusync
in the whole run and none in the 20 seconds watched at its end, 139 requests at the stand-in.

**Never tried.** Jim's phone and computer. A phone that holds eusync's work back (the emulator ran every asked
run within a second or two; a real phone in battery saving may not, and then the change leaves with eusync's
next run as before). The computer's side with eusync's own window and socket: the run used eusync-core's ask
and pass directly, as `HandoverFlowTest` does.

### 14.39 Filling on the phone: what Jim found, why, and what it is now, 2026-12-23

**What happened.** Jim, on his phone (release 2026-12-23), in eubrowser, on a site he was not signed in to: "an
autocomplete filled in and asked me to save in eusafe - if wasnt in eusafe where did this come from and why did it
autofill with my password without asking? then the eubrowser or firefox auto password fill suggestions forced in
my way cluttering up which i explicitly asked to be not on when eusafe for passwords is set up. then worst of all
the eusafe box is completely blank, i tap it and instead of a minimal unlock fingerprint and then dropdown without
leaving screen, it f***ing swings me into eusafe itself to select a login of two ... i select one, and it takes me
back to the website but f***ing nothings even filled in ... the phone does not work at all at all." And: "eubrowser
lsited as an option for autofill on android - why? thats a eusafe job". He is right on every point. Filling on the
phone had never filled anything, on any phone: §14.3 onwards say "not tried on a real phone", and no test here
went through Android's own filling.

**The causes, one by one.**

| What he saw | Cause | Where |
|---|---|---|
| Nothing filled after choosing a login | The service answered Android with ONE line that needed the unlock for the whole answer (`FillResponse.Builder.setAuthentication`), and the unlock screen then handed back one login (`Dataset`). Android takes a whole answer (`FillResponse`) back from that kind of unlock and drops anything else, with a line in its log and nothing on screen. It could not work | `FillService.onFillRequest` and `FillActivity.fill` as they were |
| The box under the field was blank | The line's text colour was `?android:attr/textColorPrimary`. Android draws the line in its own list, outside eusafe, where that name stands for nothing: the text was there, with no colour | `res/layout/fill_item.xml` as it was |
| Thrown into eusafe's whole screen | `FillActivity` was a full, opaque screen with eusafe's lock screen and then a full page to pick on, for every fill, even with one login | `AndroidManifest.xml` (`Theme.Eulock`), `FillActivity` |
| A password went in unasked | Not eusafe. Firefox's own password manager inside eubrowser: it held a login for that site (saved in eubrowser on the phone earlier, or brought by a Mozilla account), and "Autofill in eubrowser" fills a page's one login without asking. The layer had set nothing about passwords on the phone | eubrowser's layer had no password edit for Android |
| "Save in eusafe?" straight after | eusafe, correctly by Android's rule and wrongly for a person: Android asks its chosen filler to save whatever stands in a password box when the form is sent, whoever put it there. Firefox filled, the form was sent, so Android asked eusafe | `FillOffers.save` (the save question is unchanged; with Firefox's filling off it is asked only for what the person typed or eusafe filled) |
| Firefox's own suggestions in the way | The same: Firefox's "Save passwords", "Autofill in eubrowser" and its strip above the keyboard were on | as above |
| eubrowser in Android's list of autofill services | Firefox ships an autofill service of its own ("Autofill in other apps") and the layer left it in | Firefox's `AndroidManifest.xml` |

**What it is now** (the way 1Password and Bitwarden do it on Android).

- *Locked*: under the box, or in the keyboard's strip, one line: **Unlock eusafe**. It says nothing of the vault. A
  tap brings a small card up at the foot of the screen, OVER the app (the app stays visible behind a shade): the
  fingerprint prompt at once where a fingerprint is set, else the PIN or passphrase and one button. A phone whose
  only way in is the 24 words is sent to eusafe itself, with the reason.
- *After that unlock*: one login for the place goes in at once (the unlock was the tap; since 2026-12-24 only one
  saved for exactly that host, or the app's own: §14.41, 7). Several: the card goes and
  Android's own list under the box shows them, one line each (the login's name, the account under it); a tap fills.
  None, or a fill that wants a word first (a new password to suggest, a card or an identity, boxes in another
  site's frame, a browser eusafe does not know by its signature): eusafe's sheet, over the lower four fifths.
- *Open already* (unlocked for a fill, or in eusafe itself, within the last half minute): the logins are in
  Android's list at the first tap in the box. No prompt, no screen. So the password page after a user-name page
  costs no second unlock.
- **Search eusafe** is always the last line: the sheet with the whole vault.
- The line is drawn in colours of eusafe's own, for a light and a dark phone (`values/colors.xml`,
  `values-night/colors.xml`), since eusafe's own dark-or-light choice cannot reach a list Android draws.
- The keyboard's strip (Android 11 and later) gets the same lines as chips (`androidx.autofill`'s
  `InlineSuggestionUi`, a library and not a permission), where the keyboard asks for them.

How Android is answered (`FillOffers.response`): every line is a dataset. A login's dataset HOLDS its values, which
Android keeps and puts in at the tap on its own list; no line's picture or text holds a secret (name and account
only). Every other line (unlock, a suggestion, the sheet) holds no value and opens `FillActivity` by a
dataset-level unlock, which Android does take a `Dataset` or a whole `FillResponse` back from. The intent of a
line still carries two numbers and nothing else (§14.12): which request, which line.

**How long it stays open** (`FillOpen`). The fill prompt's vault is now one for the process and follows the SAME
rule as eusafe's own screen: out of sight for more than `LockModel.HIDDEN_GRACE_MS` (30 seconds) it locks, by the
model's own timer (and since 2026-12-24 by the clock whenever a fill asks, and at once when the screen goes off: a
sleeping phone ran no timer, §14.41, 3); "in sight" is the prompt or sheet. It opens no wider than the main screen: the same model
class, PIN, fingerprint and waits after wrong tries. eusafe's own screen coming up locks what was opened for
filling; an eusafe open on its own screen (within its own grace) serves a fill too.

**An app that plainly belongs to a site** (Jim, the same day: "when an app had the exact name of a website,
prompt that - dont force it of course could be risk of misleading, but most of the time users dont want to search
the website name that is exactly the app they downloaded"). `AppSites`. An app with no login of its own used to
get only the search. Now, once eusafe is open, the logins of the site the app plainly belongs to are OFFERED as
lines marked "suggested for this app". Strongest evidence first:

1. *Android has verified it*: the app may open that site's links (Digital Asset Links, read from what the phone
   already holds through `DomainVerificationManager`; eusafe asks nobody and has no network to ask with).
2. *Its id reads as the site*: `com.example.app` backwards is `example.com`, the login's registrable domain.
3. *Its name is the site's name or the login's title*, letter for letter, case and spaces aside. The weakest:
   never where two installed apps carry that name, and "examp1e" or a look-alike letter of another alphabet is a
   different name.

A suggestion never fills by itself and is never shown while eusafe is locked. The tap opens a card that names the
app as Android knows it (its name, its id, who installed it) and says why eusafe thinks so, as a warning for 2
and 3 ("A name proves nothing: check it is the app you installed"). **Fill this once**, **Fill and remember this
app**, **Not for this app** (kept on the phone as the app's id and the login's number; the suggestion stops for
that app). Remembering writes a line on the login, `androidapp://<id>#<SHA-256 of the app's signing certificate>`:
the id AND who signed it. It counts as the app's own login only for an app of that id signed by that
certificate. (As first built it also had to be "installed by a store", a rule any installer met, and the card
named the login's first address as the verified site; both corrected on 2026-12-24, with the buttons' weight:
§14.41, 5.) The other installed apps' names are read through a `<queries>` entry for
launcher activities in the manifest: not a permission, and nothing leaves the phone.

**eubrowser on the phone** (the layer, `eubrowser/android/apply.py` `logins()`, `layer/logins/`). Firefox's
autofill service is out of the manifest and its "Autofill in other apps" row out of the settings, so eubrowser is
no longer in Android's list. Firefox's own saving, filling and suggesting of passwords are off while eusafe is the
phone's chosen autofill service, by a switch of ours on eubrowser's Passwords page that the person can turn either
way and that then stays as set, through updates. Logins Firefox already keeps are never deleted: the page says how
many there are, offers **Export for eusafe** (a file for eusafe's "Bring in passwords", after the phone's own
screen lock) and, separately, **Remove from eubrowser**. Tests: `eubrowser/android/tests/own_logins_test.sh` (the
rule), `apk_test.sh` (no built APK of the family but eusafe's declares an autofill service or a credential
provider).

**A fresh hostile read of this change.**

- *A login for another site.* A page gets only the logins `Matching` gives its own site, as before; boxes in
  another site's frame and a browser eusafe cannot prove get no line that fills, only the sheet with its warnings
  (§14.12, §14.13 unchanged). An app that is not a browser never has its claimed web address believed. (True, and
  not enough: such an app was matched by its id whatever page it showed, and a browser known only by name was one
  place for every site. Found by the next reader and closed: §14.41, 1 and 2.)
- *Secrets where they should not be.* No picture, chip, intent or stash holds a password: `FillPlanTest.
  everyLineHasWordsAndNeverAPassword`. Values are only in the datasets Android holds for the tap. No client state
  is used.
- *Without the tap.* The first answer goes to Android alone. After an unlock with several logins, the list goes
  back through the asking app's process, as every unlock answer in Android's design does: an app that fires the
  unlock line's intent itself while eusafe is open can read ITS OWN logins (the ones the person linked to it)
  without the tap on the list. It can read no other login. Bitwarden and 1Password stand the same. A suggested
  login is never in such a list: it has no value until the card's button.
- *Only an unlock made on this prompt fills by itself* (`FillPlan.after`, `unlockedHere`): an eusafe that was
  open already shows lines and waits for the tap.
- *A copied name.* An app can call itself anything. That is why a name is the weakest reason, is said as a
  warning with the id and the installer shown, never fills by itself, and is dropped when two installed apps share
  it. A remembered app is bound to its signer, so a different app with the same id is asked about again.
- *Drawn over.* The prompt takes no tap that came through another app's window over it
  (`filterTouchesWhenObscured`), and stays out of screenshots and the recents picture (`FLAG_SECURE`). (That was
  one view and the tapped point only, and the questions were dialogs it did not cover: §14.41, 4.)
- *Kept open by an app.* An app that fires an unlock line's intent again and again brings the sheet up each time
  and so keeps the half minute running: the person sees a sheet they did not ask for. It gains nothing it could
  not have had from one fill.
- *App lines without a signer.* A login's plain `androidapp://<id>` line was called "older" here. It was not:
  "Save this login?" and "Offer it here from now on" still wrote it, and it matched by id alone. Since 2026-12-24
  neither is so, and such a line is asked about once: §14.41, 6.

**Found on the emulator while proving it, and fixed.**

- *Android ends eusafe's process between the line and the tap.* On an emulator short of memory eusafe's process
  was ended within seconds of answering, while its line still stood under the box; the tap then started a new
  process that knew nothing of the request (`FillStash` is memory), and the prompt said "eusafe was closed
  meanwhile". The old build had the same hole. Now the line's intent also says, under a seal, which app and page
  it was made for (`FillSeal`: HMAC-SHA-256 with a key made on the phone, in eusafe's own files, over the two
  numbers, the kind of line, the app id, the page's address and the time (since 2026-12-24 on the clock that cannot be set, with the phone's boot count: §14.41, 7); a line counts for ten minutes). Where the kept request is gone, `FillActivity`
  reads the screen Android hands it with the tap and takes it only if it is that app and that address; the tap
  then unlocks and lists as usual. A kept request is likewise believed only where it matches the seal, and the
  numbers now begin at random in each process, so a number from before the process was ended never means another
  app's request. An app that fires the intent itself can forge that screen, but only as itself and for the sealed
  address: it can say nothing but which of its own boxes to fill. `FillPlanTest.aSealIsOverEveryPart…`.
- *The keyboard's strip was never asked.* Android passes a keyboard's wish for suggestions on only to a service
  that declares `android:supportsInlineSuggestions` (`res/xml/autofill_service.xml`). It did not.
- *"Not for this app" left the line standing* until the box was left: Android kept showing its old list. The
  card now hands Android the list made again.
- *The vault open for half a minute is memory too*: where Android ends the process, the next box asks for the
  unlock again. That is the safe side, and a phone with memory to spare keeps it. Nothing keeps eusafe's process
  alive on purpose (that would take a standing notification).
- *A suggestion's mark was the part a keyboard cut away.* On a keyboard's strip a chip is cut short at its end,
  and "suggested for this app" stood last. A suggestion's chip now begins "Suggested:" (`FillPlan.chipWords`,
  tested); the list under the box and the card are as they were. This last change is tested but was not seen on
  the emulator again: another helper had its turn there.

**What was seen, and what was not.** Seen on the emulator (Android 17, the family-signed release build, made-up
logins, flight mode, pages from this machine): the old build's faults (eubrowser in Android's list of autofill
services; the tap opening eusafe's whole screen; the chosen login never arriving, with Android's own log line
"invalid index (65535) for authentication id"); then the new build in a made-up app and in Chrome's pages
(a plain form, a two-step form, a frame of the same site and a frame of another), locked and open, with one login
and with two, in light and in dark, in the list under the box, in Gboard's strip and in eukeyboard's strip; the
suggestion for an app with a login's name, remembered for a store's app, asked again after the same app came
under another signer, and gone after "Not for this app"; the process ended between the line and the tap;
eubrowser's Passwords page with its new switch off and on. The prompt itself is in no picture: it is a secure
window, which a screenshot shows black; its words and place were read from the screen's own description.

Not seen: **eubrowser's pages** (its engine, built for a phone's processor, does not draw a page on this
emulator and ends in most starts, so the web path was walked in Chrome; eubrowser asks Android's autofill the
same way, through GeckoView); **the blank box** (on plain Android the old line had its words in both modes; the
likely cause is One UI's list ground against a system text colour, and the line now carries its own ground and
colours, which only the A54 can confirm); **Jim's phone, One UI, Samsung Keyboard, Samsung Pass**; the
fingerprint (the emulator's console was out of reach; the PIN was used); a passkey; the export and removal of
passwords eubrowser already keeps (the row that counts them, Export and Remove are built, and were never run:
the emulator's eubrowser kept no password, so the row was rightly absent).

### 14.40 The first day of real use: the search that lost its letters, the way between pages, and a login not seen after an import, 2026-12-23

**What happened.** Jim, on the computer, release 2026-12-23, the first day with his own vault: "eusafe search
doesnt really work i found, first letter starts searching and rest get discarded. the navigation is not smooth in
clicks either. i imported 1password thru full export but dont see the github entry."

**1. The search.** Reproduced in the real window (the packaged eusafe of before the change on the invisible
desktop, a made-up vault of 304 logins, real keys): "github" typed on home leaves "g" in the field and a list of
all 304 logins, since nearly every made-up username holds a g. *The cause* (`eusafe-ui/…/VaultScreens.kt`,
`HomeScreen`): home drew its search field in one place while nothing was typed (`if (front && all.isNotEmpty())
SearchField(…)`, the front page) and in another once something was (the first line of the `else` branch, the
list). `front` is "nothing is being looked for", so the first letter made it false: the field that had the caret
left the page and another came in its place without the keyboard. Every later key went to nothing. The Passwords
and Other lists were not hit (their field is always the second one), which is why it looked like a search that
half works. The family's shared field (eu-look `EuSearchField`) is not at fault and no other app is hit: the
other apps' uses of it were searched for the same shape (a search field drawn in two places, chosen by whether
something is typed) and none was found. That is a search of the source, not each app tried in its window.
*The fix*: one field, drawn once at the top of the page; what is under it changes. The words typed are the
field's own (`ListMemory.query`, a `TextFieldValue`, so the caret is kept too) and nothing writes them but the
keyboard, the field's × and Esc.

**How a search matches now** (eusafe-core `Search`, one rule for home, the lists, quick find, Travel and placing
a code): what is typed is taken as words and EVERY word must be somewhere in the entry, in any order; case and
accents make no difference ("cafe" finds "Café"); it looks in the name, the kind's name, tags, username,
websites, the notes of a kind whose notes are not its secret, and every field's name and shown value, and never
in a password, a code's key, a passkey or a hidden value. Results are one list, not grouped by kind, the best
first: the name starts with what was typed, then the name holds a word of it, then an entry that holds the words together as typed, then one that holds
them apart; among equals the
most recently used. The first forty are drawn, the rest behind "Show all" (a letter or two match hundreds).
Enter opens the first result, ↑ ↓ choose (the lit row is scrolled to), Esc empties the search wherever the
keyboard is and a second Esc is the page's way back. An entry that answers and is archived or deleted is shown in
its fold, opened, and the page no longer says "Nothing matches" above it; one that answers and is in the other
list (a login looked for under Other things, or the reverse) is a row that leads there with the same words
typed. *Not built*: typing with no field focused starting a search. The window hands keys to the page before
anything else, questions that take a PIN or passphrase are drawn in the same window, and a page that took loose
letters would take theirs. With a keyboard the caret is in the search whenever home or a list arrives, and
Ctrl+F puts it there.

**2. The way between pages.** He did not say where. What was found, most felt first:

1. *Back from an entry started the list again*: scrolled to the top, the search emptied, the tag let go, a long
   list that had been opened whole ("Show all 304") shut to six again. All four were the page's own
   (`remember`) and the page is not kept while another shows. With 300 logins every second entry meant typing
   or scrolling again. Now `ListMemory`, one for home and one for each list, held by the open vault: the list is
   as it was left. Leaving a list by its own Back starts it afresh. It is gone at the lock.
2. *Back came in as if going forward.* A list and an entry's page had the same depth (1), and the family's page
   motion takes "not shallower" as "deeper": Back from an entry slid in from the right. `depthOf(route)`: an
   entry lies under the page it was opened from, its editor under that, a settings page under the settings.
3. *A double click on a row pressed something on the page it opened.* The first press changes the page at once;
   the second landed on what the new page had under the pointer (Copy, the star, a fold). `ArrivalGuard`: a press
   at the place of the press that changed the page, within 400 ms of the change, does nothing. Not in the bar:
   Back pressed twice quickly there is two steps and meant.
4. *The mouse's back button did nothing* in eusafe; in the family's other windows it goes back. The window now
   wears eu-look `euMouseBack` (eusafe-desktop compiles `eu-look/desktop` for it).
5. *The arrow keys could walk the lit row out of sight.* It is scrolled to.
6. *A search that found only an archived or deleted entry said "Nothing matches"* with the entry in a shut fold
   at the foot of the page (see 1 above).

7. *Back from "Recovery words", opened on home, went to the settings' first page*, which the person had never
   opened; a second Back was needed to be home again. Seen in the real window. The row opens a group of the
   settings; the family's settings state (eu-look `EuSettingsState.go(group, direct = true)`) now knows a group
   opened from outside, and Back from it leaves the settings. Every other app calls `go` as before and is
   unchanged.

*In the real window* (the packaged eusafe on the invisible desktop, a real pointer, the pages told apart in the
play's own pictures): one click on Passwords opens the list; one click on a row opens its entry, and the entry is
drawn in the first picture after the click (0.2 s and the picture's time); the mouse's back button returns to the
list; Esc returns to the list as it was; a double click on a row opens the same entry with nothing on it pressed;
the bar's arrow goes back, and again to home. From home, one click each opened the gear's menu, the settings, a
group, Protect, Add and Your other devices. Not seen there: a long list scrolled, an entry opened and the place
kept on return (the made-up list shows six rows and "Show all", and the play did not open it whole; the off-screen
test holds the search, the tag and the whole lists, not the scroll in pixels). Seen there too: the
lists stand by use, the last used first, so opening an entry moved it to the top of its list, and the list he
returned to was not in the order he left. *Decided by Jim, 2026-12-24, and built*: the lists stay last used first,
and the order is taken only when a list is opened afresh, never while he is in it or coming back from an entry
(`ListMemory.settled`; home takes its order again when come to from a list or a page, not from an entry; a list
opened from home takes its own; an entry made meanwhile stands first and moves nothing else).
`ListSearchFlowTest.anEntryOpenedDoesNotMoveInItsListUntilTheListIsOpenedAfresh`, and in the real window the
play's fifth part: the whole list of 304 open, walked fifty rows down by the arrow keys, a row opened by Enter and
left by Esc, opened by a click and left by the mouse's back button, opened by a double click and left by Esc, and
the picture of the list is the same each time (the same rows at the same place, the same row lit). That play
found two more things on the way, both mended: *the list came back at its top*, because the row lit as the page
arrives was scrolled to (a row is scrolled to only when the keys move to it now, and the lit row is the list's
own, `ListMemory.lit`, so back from an entry it is the row that was opened); and *every row moved a line up and
down* with each click on the page and each return, because the line of keys under the search ("Enter opens ...")
came and went with the caret (it keeps its place now, unseen while the caret is elsewhere). Not seen there: the
wheel. The stand-in desktop's pointer has no wheel that a window hears, so the list was scrolled by the keys.

Looked for and not found: a click that needs two tries (nothing lies over the rows; the arriving page takes
presses from its first frame), an entry page that works on the window's thread (the vault is open in memory;
opening an entry reads it there), a list rebuilt slowly (a letter typed over 304 logins is drawn in 5 ms in the
off-screen test). One thing seen and left: for the 200 ms a page takes to arrive it is drawn up to a tenth of
the window's width to the side (the family's motion, eu-look `EuPageArrive`), so a press in that moment is on a
target that is still moving.

**3. The login not seen after the import.** His file cannot be had, so this is from 1Password's published
layout and made-up files (`OnePuxShapesTest`, built in the test: a login with a password, a one-time code in a
section, a passkey's mark, two websites and tags; a second vault, a second account; archived, trashed in both
spellings, a state nobody knows; two and three logins of one site; an entry like one already here; fields of
kinds nobody knows; items with no id; an entry that is no item). What the reader did with each before today:

| Shape | Before | Now |
|---|---|---|
| Login + one-time code in a section + two websites + tags | came in whole, the code as the login's code | the same |
| A passkey's mark on the item | came in without it; said only in general ("Passkeys are not in this file") | the same, and the items the file marks are NAMED |
| A second vault, a second account | all read, each entry tagged with its vault | the same |
| Archived (`state: archived`) | arrives archived: out of the lists, in the Archived fold at the foot of Passwords, counted in the look | the same, and NAMED in the look and in the result |
| In the bin (`trashed: true`) | arrives in Deleted | the same, also for `state: trashed` or `deleted`, and NAMED |
| A state nobody knows | a live entry | the same (only what the file says is archived or binned leaves the lists) |
| Two logins of one site; the same name, user and site twice | all kept (each has its own id in the file) | the same |
| Exactly like an entry already here | skipped as "already here", named in the items list | the same, and named in the result |
| Same name, user and site as one here, something differs | both kept | the same |
| A section field whose value is written bare | **the field was dropped without a word** | kept, hidden |
| An item with no id | **all such items of a vault became ONE entry**, the last winning | each its own entry, also on bringing in again |
| An entry of the list that is not an item | **passed over without a word** | NAMED as not brought in, with why |
| An item the reader stumbles on | the whole file refused | that item NAMED as not brought in, the rest come in |
| The item's own password beside a different one in its login fields | **the second dropped without a word** | kept, as a hidden field |
| A value written with two kinds at once | **only the first read** | each read |
| A field of a kind nobody knows; a code's key written as plain text | came in SHOWN, so the search read it | kept, hidden |
| In the bin written as `1` or `Y` | a live entry | in Deleted |
| A file that is not whole | refused, **quoting the parser's own message**, which on Android ends with the text it was reading | refused in eusafe's words only |

So by the published layout a GitHub login with a password and a one-time code comes in, as a login, with its
code. The three ways an item could go without a word are closed, and none of them is likely for it. The likeliest
reading of "dont see": it is there, and the search that kept one letter showed 300 rows for "g"; or it arrived
archived or in Deleted, which the look said only as a count.

**Nothing in an export goes without a word now.** `Import.Batch.missed` names every entry of the file that is
not in the batch, with why; the look before the yes and the result both show it as a warning ("2 items are not
brought in: …"), and the result's notice stays until put away. Archived and binned items are named with where
they arrive. *The result can be looked at afterwards*: "What it brought" lists every entry the import wrote, by
name, with its kind and where it is now (in Passwords, in Other things to keep, archived, in Deleted; changed
since), under the result and under each of "Earlier imports". It is read from the marks the import left in the
entries (`Imports.brought`), so it is there after a lock, next month and on every device, and nothing is stored
for it. What was skipped as already here is listed by name on the result (until the page is left), and choosing
the same file again shows the look with every item's standing. *Bringing in again is safe*: an item is its
source's id, so the same file brings nothing twice (tested for each shape above).

**How to look for an entry now.** (1) Home, type its name: with this build the whole word arrives, and an entry
that is archived or deleted is shown too. (2) Passwords, scroll to the foot: "Archived (n)" and "Deleted (n)"
are folds there; an entry opened from either has Put back or Restore. (3) Home › Bring in passwords › Earlier
imports › What it brought: every entry of that import by name, with where it is. (4) Choose the export file
again: nothing is written by looking, "The items" lists each by name with what would happen to it, and anything
not brought in is named above it. (5) If it was not a Login in 1Password (a Password or a Secure Note), it is
under Other things to keep; the search on home covers both.

**Tests.** eusafe-core `SearchTest` (every word, any order, case and accents, the order of results, nothing
secret looked into), `OnePuxShapesTest` (the table above, through the reader and into a vault, twice),
`KindsTest`'s hidden-value search given words only hidden values hold. eusafe-desktop `ListSearchFlowTest`: the
real screens off screen over 304 made-up logins with real key and mouse events: "github" typed letter by letter
and "made-up 17" all at once arrive whole; Enter opens GitHub, not the login whose username holds "github"; Esc
back, the search still says github and "x" goes on at its end; the phone's field tapped first; a letter over 304
logins drawn in 5 ms; the second click of a double click presses nothing, a click elsewhere, later, or in the
bar does. `ImportReviewFlowTest`: a made-up .1pux with an entry that is no item, an archived and a binned one,
through the model and the page: named before and after, GitHub among the logins with its code, the four
brought listed with where they are, still after a lock and an unlock, the same file again all "already here".
`eushell/tests/safesearch.py` (`EUT_PLAY=safesearch eushell/tests/run.sh`): the packaged eusafe on the invisible
desktop, real keys, what is found read back through Ctrl+B and the play's own clipboard. Over the package of
before the change it says 5 WRONG (the field holds "g"); over the new one, all as it should be.

Run: `:eusafe-core:test` 443 tests, none failed; `:eusafe-desktop:test` whole, 210 tests (5 that need a display
or a made-up tool skipped), none failed, twice; `:eusafe:testDebugUnitTest` 53, none failed (the phone compiles
the same screens). On the way a whole run failed three: two were tests to adapt to this change (a notice that no
longer names items; a search that now finds an entry holding the words apart as well as the one holding them
together), one was `TravelRoomsWiringTest` ("eusync carries the vault again"), which passed in every run after
and is not of this work.

**A hostile read, twice.** First by the hand that wrote it, then by a fresh reader given only the files and the
questions (read only; nothing run). The first: *Does the search look into, keep or write anything secret now?* `Search.rank` folds
the name, username, websites, tags, shown notes, kind names, field names and shown values into a list that
lives for one call; passwords, code keys, passkeys, hidden values and a secret note's text are never put in it
(`SearchTest.nothingSecretIsLookedInto`, `KindsTest`). Looking for each word by itself opens one thing to say: a
hidden value made only of words that also stand in shown places is "found" by those shown places, as it always
was by any one of them; nothing is learnt about the hidden value. Nothing is logged or written. What is typed
into a search now stays in memory until the lock, where it used to go with the page: a password typed into the
search by mistake is on screen again on coming back to the list, until Esc. *Does the import's result keep
secrets on screen or on disk?* Names only: `Missed` is the item's name in the file and a reason that is the
reader's own words or an exception's class name, never its message; "What it brought" and "already here" are
entries' names and kinds. Nothing new is written to disk; the page's own lists are dropped at the lock with the
rest of `lastImport`. A bare value of unknown kind, which used to be dropped, is kept hidden, so it is neither
shown nor searched until asked for. The mark of a passkey in a file is read only as "this item had one"; if a
file ever carried a key under it, it is not kept. *The double-click guard*: it can only swallow a press at the
very place of the press that changed the page, in the 400 ms after; it cannot be made to swallow a yes or a no
elsewhere.

What the fresh reader found, and what was done with each. *Put right*: the refusal of a file that is not whole
quoted the JSON parser's message, and Android's ends with the text being read, so a broken export could put its
contents in a notice (older than today; the message is eusafe's own words now). The new notice of items not
brought in named up to three of them, and a notice can stay over the lock: it gives the count and sends to the
page, which is gone at the lock. The result did not repeat the look's warnings (passkeys not in the file, files
not in the export, what is not carried over): it does. The five rows at the foot of the table above. Items with no
id were counted across vaults, so the vaults' order in the file could make two new entries on bringing in again:
counted in their own vault. "İstanbul" was not found by "istanbul". "Show all" on a search's results stayed open
for the next search. The hints said "at the foot of Passwords" for an archived or binned entry that is not a
login: they name both lists. *Found and left, each said here so it is not forgotten*: (a) bringing the same
export in again does not bring its files when the entries are already here and unchanged (the bare export.data
first, the .1pux after), though the look counts the files as coming; (b) password history comes in only with a
new entry, not when an entry already here is brought up to date; (c) an email field's provider and an SSH key's
public half and fingerprint are not kept (the address and the private key are); (d) 1Password's Database, Email
Account, API Credential, Social Security Number, Medical Record and Crypto Wallet items arrive as "Other secret"
with their username and password as loose fields, under Other things to keep, and a Password item (no username,
no site) arrives there too: nothing is lost, and the home search finds them, but they are not among the logins;
(e) entries of the lists `accounts`, `vaults`, `loginFields`, `sections`, `urls` and `passwordHistory` that are
not objects are passed over unnamed (an entry of `items` is named); (f) the guard against a double click is for a
mouse (6 dp): a finger's double tap is wider and is not guarded, nor is a double click in the bar; (g) a website
address that carries a name and password inside it is searched like any address; (h) a notice, of any kind, stays
over the lock: the model's, not this change's, and other notices may be meant to.

**Never tried.** A real 1Password export (nobody here has one): the table is 1Password's published layout, not
a file of theirs. Jim's own vault, window and session. The phone and an emulator (another helper had the one
emulator): the phone's screens are these same files and are driven in `ListSearchFlowTest` on the stand-in
phone, not on Android. The other managers' readers (Bitwarden, Proton Pass, KeePass, CSV) were not read for
entries passed over without a word.

### 14.41 Filling on the phone, read again by somebody hostile: a page inside an app, a browser eusafe does not know, a phone that slept, 2026-12-24

A fresh reader went through §14.39's build to break it and found real holes. Each is written here as what a person
could have lost, what it was in the code, and what it is now; each has a test that states the old answer and
holds the new one. Nothing here was seen on Jim's phone.

**1. A page inside an app got the app's own login (high).** A login saved for a mail or chat app; a link in a
message opens `evil.example` in the app's own web view; he taps the box, unlocks, and the app's one login goes
into the page at once (or at one tap, eusafe open). Cause: an app that is no browser was "one place, whatever it
claims" (`LoginRules.pick`, `FormParser.parse`): every box of the screen, matched by the app's id, the page it
showed not looked at. Now (`Fields.kt`, `Unproven` in `FillOffers.kt`): the boxes are told apart by page and frame
in every app, and where the box the person is in sits in a page, in an app eusafe does not believe as a browser,
the screen is **a page eusafe cannot vouch for**:

- no line that fills and no fill at the unlock: one line, which opens eusafe's sheet;
- the sheet says what it is ("a page inside the app "Mail" (its id), which says the page is evil.example") and
  that eusafe cannot check the page;
- nothing is matched, saved, held or remembered by the app's id;
- the only login offered without a question is one that remembers this very app by its signer AND carries a web
  address of the page the app names; the other logins saved for that page are listed as "saved for the page it
  names", and every one of them, and any login found by the search, is asked about first ("Fill it here?", the
  safe answer the button). In an app (never a browser) that question can be ticked off for one login that already
  carries the page's address; the tick starts off.

An app's own boxes beside a page it shows stay the app's: where the person is decides.
`LoginRulesTest.aPageInsideAnAppIsAClaimAndNeverTheAppsOwnScreen`, `UnprovenTest`.

**2. A browser known only by its name was one place for every site (high for whoever uses one).** Samsung
Internet, Brave, Edge, Vivaldi, DuckDuckGo and the rest of `Browsers.NAMED` but Chrome, Firefox and eubrowser:
eusafe believes a browser's word for the page only with its signing certificate, has only those three, and for
the others fell back to the app's id. So a login saved there was saved as `androidapp://<the browser's id>`, was
then "the place's own" on every page in that browser, a phishing page included, with no look-alike warning; "Fill
it here?" came with "Offer it from now on" already ticked, writing the browser's id onto the login; and signing in
to a second site with the same email read as "Update the password?" of the first and overwrote it. Now:

- such a browser is a page eusafe cannot vouch for, as under 1, and nothing is ever its own: every fill is asked
  about, with no tick;
- "Save this login?" from such a page shows a **Site address** box, filled with what the browser says, for him to
  check or type; without an address nothing is saved, and never the browser's id (`Unproven.address`);
- **a browser that came with the phone is believed** (`Browsers.believed`, `system`): an app of a browser's name
  that is part of the phone's system image is that browser, because Android lets nobody install another app under
  the id of one the phone came with, and takes an update to it only from its signer. That is how Samsung Internet
  on a Samsung phone is a browser to eusafe now, with the page-by-page matching Chrome has. No certificate was
  added to `assets/passkey_browsers.json`: there is no source for Samsung's, Brave's or the others' in this
  repository that could be checked without asking the internet, and one is not guessed. (The passkey path is
  untouched: it still believes only the list.) A browser installed later from a store, and not Chrome or Firefox,
  stays "cannot vouch" until its certificate is on the list: FOR_JIM_DECISIONS B21.9.

`UnprovenTest.aBrowserKnownOnlyByItsNameHasNoLoginOfItsOwnOnAnyPage`,
`LoginRulesTest.aBrowserThatCameWithThePhoneIsBelievedAndTheSameNameInstalledLaterIsNot`.

**3. The half minute did not run while the phone slept (medium).** A fill; the screen off five seconds later; the
phone asleep for hours. On waking, the rest of the half minute was still there for any login box, because the
grace was a timer and a sleeping phone runs none, and whoever served a fill asked only "is it open"
(`LockModel.isOpen`). Now `LockModel.stillOpen()` asks the clock that counts sleep and locks then and there when
more than the grace has passed out of sight; `FillOpen.open()`, `Held.open()` and `FillActivity` ask it. And the
plain rule beside it: **the screen going off locks eusafe**, every vault the process holds: its own screen's,
the one opened for filling, a passkey sheet's and the one kept a minute for a passkey's pick (`ScreenOff`, a
receiver registered while the process lives, no permission; `Vaults`, the one list of them, §14.42). This changes eusafe's own
screen too: until now, the screen going off and on again within half a minute left it open.
`DoorTest.aVaultOutOfSightIsAskedOfTheClockAndNotOfATimerThatNeverRan` (the timer is held back as sleep holds it).

**4. The prompt could be drawn over (medium to low).** An app allowed to draw over others could cover the
warning's words and leave "Fill anyway" bare. `filterTouchesWhenObscured` stood on one view and looks only at the
point tapped, and the questions were dialogs, windows of their own with nothing on them. Now (`Obscured`,
`FillActivity`, `PasskeyActivity`): the prompts take no tap while another app's window lies over the tapped point
OR anywhere over the prompt (Android marks both), and say so in a line instead of going dead; every question is
drawn in the sheet itself (`AskPane`), no dialog is left in `FillActivity`. eusafe's own screen drops a tap
through another app's window at the tapped point, and lets one pass where a window lies elsewhere: a chat bubble
at the edge would otherwise shut the whole app, and nothing there leaves at a tap. Hiding other apps' windows
outright (`HIDE_OVERLAY_WINDOWS`) is a permission and was left for Jim to say; he said yes the same day, and it
is built on top of this: §14.42. Left as it was then (Android 11: §14.43, 5): dialogs inside eusafe's own screens (eusafe-ui) are still
windows of their own, which the dropped touches do not cover and the hiding (Android 12 and later) does.
`UnprovenTest.aTapUnderAnotherAppsWindowIsNotTaken`. Not known: whether something of One UI's own (an edge panel's
handle) counts as "another app" on Jim's phone; if it does, the prompt says "Another app is drawing over the
screen" and takes no tap until it is closed. B21.8.

**5. The suggestion's card said things that were untrue or could be faked (low to medium).**

- It named the login's first address as the site Android had verified. It now names the host Android verified,
  and that reason counts only for a login saved for that very host or a subdomain of it (`AppSites.vouches`).
- "Installed from a store" was any installer but three, and the card printed the installer's own name for
  itself. The store rule is gone: a remembered app is its id and its signing certificate, however it was
  installed, which is what Android itself goes by for an update (an app that moved to a new key by Android's
  rotation is still that app). The card shows the installer's id, or says none was named.
- The id rule suggested `com.example.anything`, put on by hand, beside the real app. It is dropped where another
  installed app's id reads as the same site.
- Under a warning the one filled button was "Fill this once". Now "Not for this app" is the button and the fills
  are plain text; only Android's own check is said without a warning.
- "to fill google.com" for an app that calls itself google.com. An app is now always "the app "name" (its id)".

`AppSitesTest` (the verified host, the id's twin, the words), `FillPlanTest.theWordsForThePlace…`.

**6. The bare `androidapp://<id>` was still being written, and still matched (low).** §14.39 called these lines
"older"; they were not: "Save this login?" in an app and "Offer it here from now on" wrote the id with no signer,
and such a line then matched any app of that id as a line that fills. Now both write the id with the signer
(`AppSites.link`), eusafe-core is asked with "id#certificate" so what it holds and matches for an app is for that
signer's app (`AppSites.place`), and a bare line is never a match: it is a reason to ask once (`Why.BARE`, the
card), after which the line is rewritten with the signer. So B21.5 is built.
`AppSitesTest.theIdAloneIsNeverTheAppsOwnOnlyAReasonToAsk`.

**7. Smaller.** (a) The unlock fills by itself only a login saved for exactly this host, or the app's own; one
saved for the site's parent or a subdomain is listed and goes in at the tap (`Matching.exact`, `FillPlan.after`).
(b) The screen Android hands over with the tap is held against the seal in both cases, not only after the process
had ended; a tap that comes with no screen at all is not taken. (c) The seal and the kept requests count on the clock that cannot be set, within one start of the
phone (its boot count is under the seal); a page an app only claims is a different place under the seal than that
page in a believed browser. (d) "Update the password?" is offered only for a login of exactly that host
(`Made.onSubmit(exact = true)`, asked so by the phone): from `evil.example.com` a sign-in is a new login and
`example.com`'s is left alone. The computer's bridge does not ask for the exact host yet; that is another
helper's file and is said to the lead. `MadeTest.aSignInUpdatesOnlyTheLoginOfExactlyThatHost`,
`FillPlanTest.theUnlockFillsOnlyALoginOfExactlyThisHost`, `aSealIsOverEveryPart…`.

**eubrowser's side.** The Passwords page now says, where eubrowser's own passwords are off, that a Mozilla
account's password sync still brings passwords into the list below though none is filled. Choosing eusafe while
eubrowser runs needs no restart: the engine's own switch is set once at start, but Firefox's logins are fetched
for a page, its "use saved login" prompt shown and saving offered only through a question asked at that moment,
which goes through the layer's rule; `apply.py` now holds those three lines of Firefox's to their text, so a
change upstream stops the build. A removal that fails says so (it failed without a word).

**A hostile read of this change itself.**

- *Does the new belief widen anything?* "A browser's name on the phone's system image" could be met by a phone
  maker's own app, which already owns the phone. It cannot be met by an installed app.
- *Does the tick in an app reopen 1?* It is offered only for a login that already carries the claimed page's
  address, starts off, and writes the app WITH its signer; after it, that login is offered in that app on a page
  the app says is that site. An app that lies about the page it shows then gets that one login at a tap, as it
  would have by showing its own boxes. Said here so nobody takes the tick for proof of the page.
- *A made password for a claimed page* is kept under the claimed address, with the warning shown; offered again
  there only behind the same question.
- *The screen-off lock* is heard only while eusafe's process lives; where Android has ended it there is no key
  to lock. A phone that sleeps without the screen-off notice reaching eusafe is caught by `stillOpen`.
- *Still open:* an app with several signers, or whose signer Android does not tell, is matched by nothing and its
  saved login carries the bare id (a reason to ask, never a match), so each sign-in there offers to save again.
  A login waiting to be saved (`SaveStash`, two minutes, memory) still counted on the settable clock; closed in §14.43, 4.

**What was seen, and what was not** (24 December, the emulator, Android 17, made-up apps and logins, a release
build of this code; the network closed):

- *A page inside an app.* A made-up app "Mail" with a sign-in screen of its own and a button that opens a page in
  its own web view. Its own sign-in, typed and saved, was then offered on its own screen as one line (so it was
  kept with the signer: an id alone matches nothing now). On the page inside it: one line, "Unlock eusafe"; after
  the unlock nothing went in, the sheet "Fill with eusafe" came with "Saved for 127.0.0.1, the page it names:"
  and the one login saved for that address; a tap on it brought "Fill it here?" in the sheet, "Don't fill" the
  button, the tick "Don't ask again for this login in this app" unticked; "Fill anyway" filled both boxes. The
  app's own login was not offered there.
- *A browser known only by name.* The same page in a made-up app under the id `com.brave.browser`: the sheet
  said "eusafe does not know this browser by its signature, so it cannot be sure which page asks. It says the
  page is 127.0.0.1. Nothing goes in without your yes, and nothing is remembered for this browser."; "Fill it
  here?" had no tick; a sign-in typed there and saved came to "Save this login?" with the Site address box
  filled with what the browser said.
- *The screen going off.* Unlocked for a fill at 05:02:15; at 05:02:28 the login was still offered at a tap;
  the screen off and on; at 05:02:40, inside the half minute, the line was "Unlock eusafe".
- *The card.* "Fill this login into the app?", the login with what it is saved for, the reason, "Not for this
  app" as the button, "Fill this once" and "Fill and remember this app" as plain text under it.
- *eubrowser's Export and Remove*, once, with one made-up login added by hand in eubrowser's own Saved passwords
  (its store can be seeded that way; the engine itself does not start on this emulator, the settings pages do):
  the Passwords page said "1 password is still kept in eubrowser"; Export wrote a file with that one row; Remove
  asked, removed, and the list was empty. That was the eubrowser build of 23 December: the new sentence about a
  Mozilla account's sync and the notice of a failed removal are in the layer and were laid and built after, not
  looked at on a screen.
- *Not seen:* the words of the lines that hold a quotation mark (the app's name in quotes: the unlock card's
  "to fill …", the sheet's warning in an app, the card's line about the app). The prompt keeps itself out of
  screenshots and the tool that reads the screen returned no text with a quotation mark in it, from eusafe or
  from any other app; the space they take was there, and their words are held by `FillPlanTest` and
  `AppSitesTest`. A tap under another app's window (no app that draws over others was made). The seal across a
  restart of the phone. Samsung Internet, One UI, a fingerprint, a real phone: none.

### 14.42 The phone: other apps' windows hidden, passkeys checked as on the computer, a tile to lock, 2026-12-24

Three things Jim said yes to on 24 December, built on the phone the same day. Nothing here was seen on his phone.

**1. Other apps' windows are hidden while a screen of eusafe is in front (a second permission).** §14.41, 4 dropped
taps that came through or beside another app's window; the stronger way needs Android's permission
`HIDE_OVERLAY_WINDOWS`, which was his to say (B21.8). His word, as relayed by the lead on 24 December: "all recs
good, yes to … the permission". Built: the permission is in the manifest, with those words and the date, and
`Obscured.hide` calls `setHideOverlayWindows(true)` (Android 12 and later) on all three of eusafe's activities:
its own screen (the unlock, every secret shown, every question), the fill prompt and the passkey sheet. While
one of them is in front Android shows no bubble, floating button or screen filter of another app at all, so
nothing can be laid over eusafe's words or buttons, its dialogs included. What the permission is: "normal",
granted at install, never asked of the person; it gives eusafe sight of nothing and reach into nothing, and it
hides only while eusafe's own window is in front. eusafe's manifest now asks for two permissions itself (the
fingerprint prompt and this) and still not the internet. "Two" was not the whole truth of the built app: it
carried four more that Android's WorkManager library adds by itself (WAKE_LOCK, ACCESS_NETWORK_STATE,
RECEIVE_BOOT_COMPLETED, FOREGROUND_SERVICE) and two private names (the family's door and Android's own guard
for in-app listeners). None is the internet. Three of the four are taken out, the fourth is put to Jim, and
every one the built app lists is named, in §14.43, 1. The dropped touches of §14.41 stay, for Android 11 and as a second line.
Not known: what One UI does with it; Android's own windows are not hidden by it.

**2. Passkeys on the phone by the computer's five rules (§14.37).** The phone read only "required": at a site
that prefers the check, which is most of them and is what nothing said means, a passkey was made and signed
"not checked" whenever the unlock was no longer fresh, without a word. Now:

1. *eusafe's own model* (`Passkeys.AAGUID`): already the phone's since §14.37, because `Passkeys.make` writes it.
2. *The check is asked on "required" and on "preferred"*: `PasskeyWire.Create` and `.Get` carry the site's word
   (`Passkeys.uvWord`: "required", "discouraged", everything else "preferred"), and one rule in eusafe-core says
   what is needed, for the computer and the phone alike (`Passkeys.uvNeed`, `uvMay`). The computer's bridge reads
   the word through the same function; its questions are still its own code and were not rewritten here.
3. *The UV bit is never set without a fresh proof*: it is `model.provedWithin(Passkeys.UV_FRESH_PHONE_MS)` at the
   making and at the signing, and nothing else: not the site's word, the asking app's, or a yes in the sheet.
4. *A making without the proof is declined*: with the proof no longer fresh, "Make the passkey" locks eusafe
   with the reason said ("example.com asks eusafe to check it is you. Unlock again to make the passkey."); the
   unlock IS the proof, and with it the making goes on by itself. Leaving instead makes nothing, and the site
   is told "cancelled".
5. *"Sign in without the check"* is offered only where the site merely prefers the check and the passkey was
   made unchecked (`Passkey.madeVerified` false: one from before, or made for a site that discourages), under
   the computer's words, beside "Check it is me", which has the weight. It signs UV = 0, the truth. Every other
   sign-in without a fresh proof locks and asks for the unlock.

*How long a proof counts on the phone: one minute* (`UV_FRESH_PHONE_MS`; two on the computer, Jim's yes to
B20.4). Why that figure: the proof on the phone is a finger on the reader, so it need not be stretched as a
typed passphrase is; and a minute is exactly how long the phone keeps the vault it opened for a sign-in while
the person picks the passkey in Android's list (`PasskeyHold`). Shorter, and the unlock that opened the list
would be asked for again at the pick, twice within seconds, which is what the hold exists to prevent. Longer
serves nothing: a passkey request on the phone never reaches a vault opened for anything else (the sheet always
starts locked, or takes the one held for it). So in the ordinary case nothing more is asked than before; the
second unlock comes only to somebody who read the "Make a passkey" page for more than a minute, or picked
slowly. Proposed, for Jim to change (B21.10).

Also from §14.37's list: the making's answer says `credProps` only when asked, answers `prf` with "not done"
and a preferred `largeBlob` with "not supported", and a site that REQUIRES a large blob or enforces a protection
level above the plain one is refused before anything is made (`PasskeyWire.Asked`). A proof asked for more than
three times in one sheet gives the request up, so an unlock that would not count as a proof cannot turn in a
ring.

Tests: eusafe-core `PasskeyCheckRuleTest` (the three words from every shape of request; a making never without
the proof, a yes with no proof behind it included; a sign-in's way round only for "preferred" and a passkey made
unchecked; the answers to what was asked and what is refused). The sheet's own wiring (the lock, the making
going on after the unlock) is not under a unit test: it needs Android's Credential Manager. See "what was
seen" below.

**3. The quick-settings tile "Lock eusafe" (B18.3).** It shows "Unlocked" lit or "Locked" dim, with the mark as
it is and, unlocked, the mark with its arc of dots swung round as in the computer's tray (the mark's own
drawing in one tone, as Android asks of a tile; no new mark). A tap while unlocked locks every vault the process
holds; a tap while locked opens eusafe at its lock, because unlocking stays in the app. No permission of
eusafe's and no notification; Android adds a tile only when the person drags it into the panel.

*It tells the truth.* Until now nothing knew every vault: eusafe's own screen's, the one opened for filling and
a passkey sheet's each lived in its own corner. `Vaults` is the one list (held weakly), and the tile asks it
each time Android shows the tile and every second while the panel is open, by the clock (`LockModel.stillOpen`):
a vault whose half minute ran out while the phone slept is found locked and is locked; after the screen-off
lock of §14.41 it says Locked; a vault opened only for filling counts as unlocked, since a login can go out
from it. A process that is not running holds no key, and a fresh one answers Locked.
`VaultsTest` (any open is unlocked, all locked is locked, every vault asked even after one answered open, a tap
locks all, a dropped vault is not kept alive).

**A hostile read of this change itself.**

- *Can the tile be used against him?* It only ever locks; from the lock screen of the phone too, which is the
  safe direction. It shows two words and no name, site or count.
- *Does hiding overlays hide something he needs?* While eusafe is in front, chat bubbles and floating tools of
  other apps are not drawn; they come back when eusafe leaves. Accessibility services are not overlays to
  Android and stay.
- *Can a page get UV = 1 without a proof on the phone?* The bit is computed from `provedWithin` at the signing
  itself, after the rule is asked again there; the choice "without" can only ever lower what is asked, and
  signs 0.
- *The loop:* a site cannot bring the sheet up by itself (Android's own picker comes first), and three proofs
  asked in one sheet end it.
- *Still open:* a sign-in from an app that did not make the passkey shows the app question after the proof, and
  a minute on that page asks for the unlock again. The phone had no "three answers of no rest the question" as
  the computer's bridge has; it has since §14.43, 3.

**What was seen, and what was not** (24 December, the emulator, Android 17, a release build, made-up data):

- *The permission.* Android lists `HIDE_OVERLAY_WINDOWS` as granted to eusafe with no question asked, and
  eusafe's own screen carries Android's mark for it (`HIDE_NON_SYSTEM_OVERLAY_WINDOWS` in the window's flags).
  No app that draws over others was made, so nothing was seen being hidden.
- *Passkeys.* A made-up app asked Android for a passkey at `madeup.example` with nothing said about the check
  (so "preferred") and `credProps` asked. Android's own picker named eusafe; eusafe opened locked; unlocked, it
  showed "Make a passkey for madeup.example?". Left for over a minute, "Make the passkey" locked eusafe with
  "madeup.example asks eusafe to check it is you. Unlock again to make the passkey."; after that unlock the
  passkey was made with no further press, and the app read UV = 1 and `{"credProps":{"rk":true}}` in the answer.
  A sign-in after it (unlock, pick in Android's list within the minute) asked nothing twice and read UV = 1.
  Not seen: "Sign in without the check" (no passkey made unchecked could be had on the emulator: an unlock there
  is always fresh at the making), a browser's page (Chrome takes no passkey on a page without a real
  certificate), a required large blob.
- *The tile.* Added to the panel: dim with the mark while locked; eusafe unlocked, it was lit with the arc swung
  round; a tap, and it was dim again and eusafe's own screen said "Locked from the quick settings."

### 14.43 The phone: four permissions a library brought, the save that follows its question, three noes, a clock nobody sets, 2026-12-24

Open ends of §14.41 and §14.42, closed the same day.

**1. Four permissions nobody asked for (found in the built app, 24 December).** eusafe's own manifest asked
for one permission, then two. The app as built listed four more: `WAKE_LOCK`, `ACCESS_NETWORK_STATE`,
`RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE`. Android's WorkManager library declares them in its own manifest,
and the build merges that into every app that uses the library, used or not. eusafe uses it for one thing: the
timetable of the sealed backups (`ProtectWorker`: every six hours, and once soon after a backup is switched on,
it runs what is due; no condition, never in the foreground). *Since when:* the library came in with the sealed
backups on 2026-11-18 (commit 6a916ef7), so every eusafe built since then carried the four, and so does the
eusafe in each of the six releases gathered on this computer from 20 to 23 December (2026-12-20, -20.5, -21,
-22, -23, -23.2; read from the files). Nothing in eusafe's own source showed them, and the store page did not
name them. None is the internet.

*What each is for in the library* (WorkManager 2.9.1, read from its classes, not from its documentation):

| Permission | Where the library uses it | eusafe |
|---|---|---|
| `WAKE_LOCK` | only for work shown as a standing notice (`Processor.startForeground`) and in its scheduler for Android before 6 | never: no such work, Android 11 and later |
| `ACCESS_NETWORK_STATE` | only to watch the network for work that waits for one | never: no condition, no internet |
| `FOREGROUND_SERVICE` | its service for work shown as a standing notice | never: eusafe shows none |
| `RECEIVE_BOOT_COMPLETED` | its `RescheduleReceiver`: the library's jobs are not kept across a restart (it asks Android not to), and this puts them back when the phone has started | this is what resumes the backups' timetable after a restart without eusafe being opened |

*Done:* the first three are taken out at eusafe's manifest (`tools:node="remove"`), with the two parts of the
library that would have used them (`SystemForegroundService`, the network listener of the old scheduler). The
fourth stays as it was (it was put to Jim as B21.11; decided the same day that it stays, §14.45): without it the timetable comes back only when eusafe's
process next starts for another reason (eusafe opened, a login box eusafe is asked to fill, its tile, another
family app asking through the door), and a person who restarts the phone and does none of these has no sealed
backup until they do. It is named on the store page now ("Start with the phone").

*One thing goes with `ACCESS_NETWORK_STATE`, and it is said, not hidden:* the family's slim status strip, which
an app draws while the phone's clock is hidden (eu-look `EuClockBar`), shows Wi-Fi's mark only where the app can
read the network (eu-seam `PhoneBar.wifi`, which answers nothing without the permission) or is told by euhome
(eumeter only). eusafe read it by the permission it held unasked. Without it eusafe's strip shows battery,
signal and airplane mode and no Wi-Fi mark, as the strip already does in eucalendar, eufiles, eumusic, eureferences,
eustudio, eutime and euview. Whether those and eusafe should be told by euhome, as eumeter is: B21.12.

*Seen on the emulator (Android 17, the release build without the three):* the built file lists five permissions
(fingerprint, hiding, start with the phone, and the two private names) and Android grants exactly those; the
backups' job is scheduled at the first opening, ran when asked to at once and ended by itself ("app called
jobFinished"), and was set again for six hours on; nothing was refused in the log. After a restart of the
phone, eusafe never opened: Android started eusafe once for the library's `RescheduleReceiver` and the job was
there again. With that receiver off it could not be tried (a phone's shell may not switch off a part of a
release app); that the job is not kept across a restart otherwise is read from the library, not seen.

*Held from now on:* `eusafe/permissions.allow` is the whole list the built app may carry, each with its reason;
`scripts/release/check-apk-permissions.py` reads the BUILT file (what the phone is told), never the source, and
`scripts/publish-release.sh` publishes nothing when an app with such a list carries a permission outside it
(after the gate for names). The same script with `--list` only prints. An app without a list is not judged yet.

**2. The save follows its question, on the computer and on the phone (7d of §14.41, which was closed on the
phone only).** The computer's bridge still asked `Made.onSubmit` without `exact`: a sign-in typed at
evil.example.com was answered "update: Example", and a yes wrote what was typed there into example.com's login.
Passing `exact` to the question alone would not have closed it: `Made.save`, which carries the yes out, asked
the same rule again WITHOUT it, so a sign-in "checked" as new was still saved into the parent's login. `save`
now takes `exact` and both callers give it: the bridge's "check" and "save", and the phone's "Update the shared
one" (the phone's ordinary Save writes by the entry it showed and was not affected). A login typed at another
host of a site is a login of its own; the very login typed at a subdomain is known; the exact host (www. aside)
is updated as ever. `MadeTest.aSaveByTheExactRuleNeverWritesIntoTheLoginOfAnotherHost`,
`BridgeTest.aSignInAtAnotherHostOfTheSiteNeitherAsksToUpdateNorRewritesTheLoginOfTheFirst`. Left as it is:
`Made.keep` (a password eusafe itself made for the site, put into a login the person picks from the site's
own) still goes by the site and not the exact host; the pick is the person's, from a list eusafe shows.

**3. Three noes rest the question, on the phone as on the computer.** The rule moved out of the bridge into
eusafe-core (`PasskeyRest`: three answers of no for one registrable domain within five minutes, of more than 64
sites the one whose last no is oldest forgotten, a no from "after now" dropped), and the bridge asks it there.
On the phone a no is the person's own "Not now" or Back on a passkey question that was showing (make, sign in,
the check); a question eusafe gave up by itself, or a locked screen left, is not one. While it rests, the
prompt says so in eusafe's words and asks nothing; the site is told "refused". Counted on the phone's time since
it started, in memory: it ends with eusafe's process and with a restart. Android's own picker still stands
between a page and eusafe, and that one is not eusafe's to rest. `PasskeyRestTest`; `BridgePasskeyTest`
unchanged and passing against the moved rule.

**4. A login waiting to be saved is counted on the clock nobody sets.** `SaveStash` (a typed password, two
minutes, memory) counted by the wall clock, which a person or the network can turn back; it now counts the
phone's time since it started, which runs through sleep, and what carries a time "after now" goes.
`ClassifierTest.whatWaitsToBeSavedIsKeptTwoMinutesAtMost`.

**5. Questions inside eusafe's own screens, on Android before 12.** eusafe runs on Android 11 and later, so
"before 12" is Android 11 alone. There the hiding of §14.42 does not exist, and a question that opens as a
window of its own is not seen by the activity's dropped touches. On Android 12 and later one window that asks
for the hiding is enough while it is on screen, and the screen under a question is such a window, so these are
covered there. The windows of their own that take a yes or show something secret, on the phone:

- *take a yes that changes something:* Delete an entry; Archive; Leave without saving; Remove this phone from
  the vault; Stop using a PIN or passphrase; Forget the leak check's answers; Start empty; "One slip found"
  (recover with a corrected word); Leave the set-up; Remove a person; Remove a member; Leave a collection; Stop
  sharing; the room to send through; a name typed for a collection or a person; Scan a code.
- *show something secret:* the generator (a password not yet saved). No dialog shows a saved password or the 24
  words; those are on pages of the activity itself.
- *not on the phone at all:* the questions that come from the computer's bridge (let a browser fill, fill,
  card, secret, SSH, passkey); the phone's filling asks inline since §14.41.

What was cheap is done: on Android 11 every window of eusafe's process is told to take no touch that came
through another app's window (`Obscured.guardWindows`, Android's own filter, set each time an eusafe screen
loses or gains the front, as it does when such a window opens). It covers the tapped point only, the case that
makes a tap land on a yes; words drawn beside a bare button are not caught there, and such a touch is dropped
without a word. Not done: bringing those questions inline, which is thirty call sites in screens shared with the
computer and other hands at work in them. **Never run on Android 11**: there is no such phone or emulator image
here.

### 14.44 The phone's filling, read a second time by somebody hostile: a page with no address, a vault unlocked out of sight, lines that kept their passwords, 2026-12-24

A second fresh reader went over the two commits of §14.41 and §14.42 (and eubrowser's Passwords page) and
found that the first seven were mostly closed, not fully, and that the fixes had opened things. Fifteen points;
each has its state here, and its test where a rule could be tested without a phone. What was seen is said as
seen: one emulator (Android 17, Android System WebView and Chrome 145), made-up apps and made-up logins, no
network. **Never tried:** a real phone, Android 11 to 16, another maker's Android, Firefox's engine on the phone.

**1. A page with no address was read as the app's own screen (high).** "A page inside an app" was decided only
by a web address being told for a box. A page can hold its form in a frame that has none. *What the engine
really reports* (a made-up autofill service that only wrote down what it was shown, under a made-up app with a
web view, and under Chrome):

| The form is in | Android System WebView 145 | Chrome 145 |
|---|---|---|
| a `srcdoc` frame | the boxes carry the host and scheme of the page around it | the same |
| an `about:blank` frame written by script | the same: the page's around it | the same |
| a sandboxed frame (an origin that is nobody's) | the host is the WORD `null`, no scheme | the same |
| a `data:` frame | the frame never loaded in the web view (no load, no error) | shown, and Chrome asks for no filling at all |
| a top page with no address (loaded from text) | no filling asked at all ("not a secure context") | not tried |

So with this engine the two frames the reader named are reported truthfully as their parent's, a page with no
address asks nothing, and the hole that was there is the third row: a host called `null` was a site called
"null" in a browser and a claim called "null" in an app. None of that is promised by Android, another engine
may report nothing where this one reports a word, and eusafe now holds in both cases:

- a box is *in a page* when any node on its way down names a host, **or** has HTML told for it, **or** sits
  under a web view (`android.webkit.WebView`, GeckoView; `LoginRules.webClass`). In a page and with no host on
  the way: `LoginRules.NO_HOST`, which is nobody's place: not a site, not a claim (`Picked.nowhere`), never
  null, which is an app's own screen (`LoginRules.placeOf`, `Fields.walkIn`);
- a host reported as `null` is `NO_HOST` wherever it sits, also inside a page that has an address: a sandboxed
  frame is how a page holds what it does not trust;
- such a screen is one eusafe cannot vouch for (`ScreenRules.unproven`): the sheet, with "It names no page",
  nothing at the unlock, nothing by the app's id, nothing remembered or saved under the app.

`LoginRulesTest.aPageWithNoAddressIsAPageAndNeverTheAppsOwnScreen`. *Seen with the new eusafe:* a
made-up app showing a page whose form is in a sandboxed frame, with a login of that app's own in the vault: the
line under the box was "Unlock eusafe" only; after the unlock nothing was filled; the sheet said "This is a page
inside the app "Mail" (net.madeup.mail): the app shows a page of its own choosing, and eusafe cannot check
which. It names no page. Nothing goes in without your yes." and "Pick the login yourself below."

**2. In a browser eusafe believes, a box with no host became "the browser app's own screen" (medium).** One
"Fill anyway" with the tick already on wrote `androidapp://com.android.chrome#…` onto a bank's login, and after
that every hostless frame on any site in Chrome got it at the unlock; a Save from such a frame did the same.
Now, where the app is a believed browser (or one by its name), boxes at no address are **no place**: the screen
is unproven (`ScreenRules.unproven`, the browser branch; `Form.browser`), so the sheet only, no line that
fills, no match by the browser's id (`Unproven.lists`), nothing remembered (no tick is shown), and a Save needs
an address the person gives. A browser's own sign-in screen (its account) falls under the same rule and is
filled from the sheet: said on the sheet in a line. `LoginRulesTest.inABelievedBrowserBoxesAtNoAddressAreUnproven`,
`UnprovenTest.inABelievedBrowserBoxesAtNoAddressAreNoPlace`. *Seen in Chrome,* the same frame in a page whose own login is in the vault, the vault open: the
one line was "Fill with eusafe" (no login's line); the sheet said "These boxes are in a part of the browser
"Chrome" (com.android.chrome) that has no address: a frame that a page wrote itself, or the browser's own
screen. eusafe cannot tell which site they belong to. It names no page. Nothing goes in without your yes, and
nothing is remembered for this browser."; the login found by search was asked about ("Fill it here?", "Don't
fill" the button, "Fill anyway" plain, no tick) and went in on "Fill anyway". The page's own boxes, outside the
frame, were filled at the unlock as before.

**3. The screen going off and the tile skipped a vault that was not on its open page (medium; the reader
proved it by a probe).** `Vaults` locked only `if (it.isOpen)`. (a) The offer of an easier way in after the 24
words (`Screen.Quick`) holds the key and stands with the vault unlocked behind it: after screen-off it was
still there, three hours later too, and whoever came set a new way in; the tile said "Locked". (b) An unlock
still being worked out when the lock came ended open. Now `Vaults` locks every vault it holds, whatever page it
shows (`lock = { it.lock(why) }`), and asks `LockModel.stillUnlocked()`; `LockModel.unlocked` (the open page,
or the key held on the offer page) is what `shown()`, the grace's timer and `stillOpen()` go by, on top of the
computer's side of the same fault (5d2e39fc: `tick()` locks on the offer, `windowGone` on close), not beside
it. The tile therefore says "Unlocked" on the offer page and locks it.
`DoorTest.theOfferAfterTheWordsLocksWhenLeftAsTheOpenPageDoes` (hours asleep, coming back after the grace, the
timer). *Not under a test:* the one line in `Vaults` and the activity's calls are Android's; they were read,
and walked on the emulator. *Seen:* eusafe unlocked on its
own screen, the screen off and on: "eusafe is locked", "Locked because the phone's screen went off." *Not
walked on the emulator:* the offer page itself (it comes after typing the 24 words).

**4. The passkey sheet stayed unlocked when left (medium).** `PasskeyActivity` had no `onStop`: unlock for
"Make a passkey", press Home, and the vault stayed open in a task that is not in Recents; and turning the phone
made the sheet anew and lost the unlock. Now it locks when it goes out of sight unless it is ending by its own
answer or handing the open vault to its second step (`PasskeyIntro.locksWhenLeft`), and the manifest gives it
the same `configChanges` as the filling's sheet, so a turn of the phone is not a new sheet.
`PasskeyIntroTest.leftItLocksAndEndingByItsOwnAnswerItDoesNot`. *Not walked on the emulator:* no made-up app that asks for a passkey was at hand this time
(§14.42 walked the sheet before these changes).

**5. Lines already given to Android kept their passwords after eusafe locked (medium; needed a device).**
*Tried, and it is so:* in Chrome, a login's line under the box with eusafe open; nothing touched for fifty
seconds, so eusafe had locked itself; Android still showed the same line, from the answer it held. With the
lines as they were that tap would have filled. Whatever a version of Android does with an answer it holds, eusafe no longer gives it one worth
holding: **no line carries a value.** A login's line is an authentication (`FillActivity.MODE_LOGIN`, sealed as
the others): tapped with the vault open and in sight it fills at once, with no screen shown; tapped when eusafe
has locked it asks for the unlock and then fills that login (*seen:* that same tap brought "Unlock eusafe, to
fill 127.0.0.1", and after the PIN the login went in). What Android keeps is names and sealed tickets.
The app being filled holds those tickets too and could fire one without a tap; it gets the login of its own
place only, which is the one the tap would have given it, and only while the vault is open: nothing crosses to
somebody who did not have it.

**6. The app being filled could hold the half minute open (low to medium).** Each firing of a kept ticket with
the vault open ended the absence and returned new tickets. Now only an unlock made in the sheet ends an
absence: the sheet coming up over an open vault does not call `shown()` (`FillSight.endsAbsence`), so the half
minute out of sight runs on from where the person left eusafe.
`UnprovenTest.thePromptComingUpOverAnOpenVaultDoesNotEndTheAbsence`.

**7. The "Site address" box made a claim into "Update the password?" (low to medium).** Prefilled with what
the app said, and with a matching username, two presses replaced the real login's password. From a page eusafe
cannot vouch for it is now always **"Save as a new login"**; "Update "…" with this password instead" is plain
text beneath, never the button (`Unproven.saveInto`). The address box starts empty; what the app says is
offered as a text button, "Use the address it says: …", so it never reads as checked.
`UnprovenTest.fromSuchAPageSaveIsAlwaysANewLogin`.

**8. "Don't ask again for this login in this app" wrote the app's own login (low to medium).** It now writes
a line of its own, for this page in this app: `androidapp://<id>#<signer>/page/<scheme>://<host>`
(`AppSites.pageLink`, `rememberPage`), matched on the exact host and never read as the app's own
(`AppSites.pageLinked`; the core's `hostOf` reads no host from it).
`UnprovenTest.onlyALoginLetIntoThisVeryPageInThisVeryAppIsItsOwn`.

**9. The tick started on.** It starts off everywhere.

**10. A login known only by an app's bare id.** The one ask could be driven by another signer's app of the same
id when the real one is absent, and "Fill and remember this app" then wrote the hostile signer. For a bare line
"remember" is not offered on that ask (`AppSites.mayRemember`); an app Android has verified for the login's
host is suggested as verified and may be remembered. Where the app came from is a line of its own in heavier
type, in the warning colour when no store is named (`AppSites.installerWords`, `fromAStore`).
`AppSitesTest.aLoginKnownOnlyByTheBareIdIsNeverRememberedFromTheCard`. *Seen:* the card for a login brought in with a
bare id had "Not for this app" as its button, "Fill this once" and "Cancel" as plain text, no "remember", and
"Put on this phone by hand, or it came with the phone: no store is named for it."

**11. A login saved with no scheme was filled at the unlock on an http page.** At the unlock only on https,
unless the saved line itself says http (`FillPlan.unlockFills`; *seen:* a login saved as `http://127.0.0.1:8000/`
went in at the unlock on that page); otherwise it is a line to tap.
`FillPlanTest.theUnlockFillsOnHttpOnlyALoginWhoseOwnLineSaysHttp`. Ports cannot be compared (Android tells
none); an international name that does not read fails closed.

**12. Overlays.** On eusafe's own screen a touch that came with another app's window *beside* it is now
dropped as well as one that came *through* one while the unlock is in front (`Obscured.asPrompt`; the open
vault's ordinary pages keep the lighter rule, or a floating button anywhere on the phone would stop eusafe
being used). Said plainly for Android 11, the one version before the hiding exists that eusafe runs on: the
activity's own screens drop covered touches; the forty-odd questions and menus that open as windows of their
own (listed in §14.43, 5) are told to take no touch that came *through* another window
(`Obscured.guardWindows`), which is the case that makes a tap land on a yes; a window *beside* one of those is
not caught; none of it was ever run on Android 11. Another app's see-through activity on top of eusafe is not a
window the hiding hides: there the dropped touches are the whole defence, on every version.

**13. The safe answer has the weight.** On the passkey sheet, "Sign in, and allow this app" and "Make the
passkey" under the app warning are plain text now and "Not now" is the button. Before the first unlock the
sheet names who asks (the page's host and the browser, or the app's name and id) and for which site, and the
fingerprint prompt comes only when the person goes on (`PasskeyIntro`).
`PasskeyIntroTest.theSiteAndTheAskerAreNamedBeforeTheUnlock`.

**14. eubrowser.** Firefox's "use saved login" prompt gate (`BaseBrowserFragment`, `isLoginAutofillEnabled`)
is the fourth text `apply.py` holds with `must()`: if Firefox changes it the build stops and says so. The
Passwords page no longer takes a storage that fails for an empty one: the count is asked of the storage
itself, a list that does not match the count writes no file and says it could not be read, and a removal is
judged by the count afterwards (`EubrowserOwnLoginsRule.whole`; `own_logins_test.sh`, ten checks).

**15. Words that were not true.** "Two permissions": the manifest's comment, §14.42 and the store page name
every permission the built app lists now, the two private ones in a line each (§14.43, 1). "A single one is
filled at once": only one saved for exactly that address. "The screen going off locks eusafe, every vault the
process holds": true since 3. The tile on the offer page: 3.

**By mutation.** In a throwaway copy, the rule of each of 1 to 4 was put back as it had been and the tests
run. Each failed where it should: 1, `LoginRulesTest.aPageWithNoAddressIsAPageAndNeverTheAppsOwnScreen`
(`placeOf` without the page rule); 2, `LoginRulesTest.inABelievedBrowserBoxesAtNoAddressAreUnproven`
(`ScreenRules.unproven` without the browser's part); 3,
`DoorTest.theOfferAfterTheWordsLocksWhenLeftAsTheOpenPageDoes` (`LockModel.unlocked` as the open page only);
4, `PasskeyIntroTest.leftItLocksAndEndingByItsOwnAnswerItDoesNot` (`locksWhenLeft` never). The same was done
for the first reader's 1, 2, 3 and 6 of §14.41, the rules of the commit before it put back under that commit's
tests: `LoginRulesTest.aPageInsideAnAppIsAClaimAndNeverTheAppsOwnScreen`,
`UnprovenTest.aBrowserKnownOnlyByItsNameHasNoLoginOfItsOwnOnAnyPage`,
`DoorTest.aVaultOutOfSightIsAskedOfTheClockAndNotOfATimerThatNeverRan` and
`AppSitesTest.theIdAloneIsNeverTheAppsOwnOnlyAReasonToAsk` failed, and nothing else did. What a mutation cannot
reach: the lines that are Android's (the `Vaults` lambda, the activities' `onStop`, the walk over Android's
own view of a screen).

### 14.45 The phone, read a third time by somebody hostile: a password made under a claimed place, a name that hid the id, boxes the keyboard could learn from, a debuggable build, 2026-12-24

A third fresh reader went over the committed phone app (after §14.44) and confirmed that the earlier fixes
hold, and found ten new holes beside them. Each has its state here, and its test where a rule could be tested
without a phone. What was seen is said as seen: one emulator (Android 17, Android System WebView 145), a made-up
app and made-up logins, no network. **Never tried:** a real phone, Android 11 to 16, another maker's Android,
a real fingerprint, Firefox's engine on the phone.

**1. "Suggest a password" under a place an app only claimed (medium to high).** On a page eusafe cannot vouch
for, the sheet's "site" was the page the app CLAIMED. So an app that named a real site got "Suggest a
password" for that site: the password was held in the vault for it, handed to the app, and "Update" was offered
on the real login, which would then have held a password the app knows. And on a page a believed browser
shows, "Update" took its login from the whole site (`Matching.split`), so a page at evil.example.com could
have example.com's password replaced. The class: **nothing is made, held, kept or updated under a claimed
place, and every write into a login that is already there goes through one rule.**
- `Unproven.keepSite`: on a page eusafe cannot vouch for there is no site at all for making or keeping. No
  "Suggest a password", no password held, none offered from an earlier holding; the sheet says so in words
  ("eusafe makes no password here …") instead of a button that is silently missing.
- eusafe-core `Made.mayUpdate(login, page, app, shared)`: a login, not deleted or archived, the person's own
  (a shared one only by their word), saved for EXACTLY this host or for this very app; with no place at all,
  nothing. "Update" after a suggested password lists only such logins; `Made.keep(…, exact = true)` refuses
  any other; "Save this login?" writes into a login only through it (`SaveScreen`'s `may`).
- A held password offered on another host of its site, on plain http or at a number address says which host
  it was made for and is asked about.
`MadeTest.aMadePasswordIsNeverWrittenIntoTheLoginOfAnotherHostOrOfNoPlace`,
`ThirdReaderTest.onAPageEusafeCannotVouchForThereIsNoSiteToMakeAPasswordFor`,
`ThirdReaderTest.updateAfterASuggestedPasswordIsOnlyForTheLoginOfExactlyThisHost`.
*Left to the computer's side:* the desktop bridge (`Bridge.kt`) still calls `Made.keep` and `Made.held` by
site, not by exact host. In a browser the bridge knows the page from the browser itself, and its own "Update"
question is `onSubmit(exact = true)` since §14.43; whether its keep should pass `exact = true` too is the
desktop's to decide, and the rule is there for it.

**2. The asking app's name was shown as it came (medium).** An app's name is the app's to choose, every
character. On the unlock card it stood at the start of a sentence cut at three lines, with the app's id at the
sentence's end: a long name, or one with line breaks, pushed the id out of sight, and could write a line that
read as eusafe's own. Only the passkey sheet cleaned it.
- eusafe-core `Shown.name`: one rule for a name someone else chose. No control characters, line or paragraph
  breaks, no marks that only steer the text (right-to-left overrides, zero-width characters), every run of
  spaces one space, every double quote a single one (the name cannot close the quotes eusafe puts around it),
  at most 40 characters with the cut said. Used where Android's name for an app is read (`Apps.read`, so the
  fill's cards, the save sheet and the suggestions all get it), on the passkey sheet (in place of its own
  cleaner), for the page an app claims, and where the issuer and account of a scanned or linked one-time code are shown before anything is saved.
- `FillPlan.idLine`: the app's id is on a line of its own, never cut, on the unlock card, the suggestion card,
  the fill sheet, the identity and card sheet and "Save this login?". Null only for a page a believed browser
  shows at an address, where the browser's id says nothing.
`ShownTest`, `ThirdReaderTest.theAppsIdIsOnALineOfItsOwnWhateverTheAppCallsItself`.

**3. Passwords typed in eusafe were ordinary text to the keyboard (medium).** A box that only draws dots is an
ordinary text box to the phone's keyboard, which may learn what is typed, suggest it elsewhere and, with some
keyboards, send it away. The password box of a login's editor, the hidden fields under "More fields" and the
password box of "Save this login?" were such boxes.
- eusafe-ui `secretKeys()` and `SecretBox`: the one box for a secret among other boxes; its keyboard type is
  always a password's (no learning, no suggestions, no capitals), dotted or shown. The login editor's password,
  the hidden fields, and the save sheet's password are this box.
- **What else was chosen as secret:** the one-time code's setup key ("Authenticator code"; it makes every code
  the login will ever have) and the text of a secret note ("The secret": a recovery code, a PIN, a key) are
  `SecretBox` too, shown as typed. A kind's hidden fields (a card's number, security code and PIN, a licence
  key, a private key) already had a password's keyboard (KindScreens). A login's ordinary "Notes" stays an
  ordinary box: people write sentences there, and it is not hidden anywhere else either.
- `BuiltRulesTest.everyBoxThatHidesItsTextIsASecretToTheKeyboard` reads the sources: a box that hides what is
  typed and does not name a password's keyboard fails the build's tests, so a new one cannot forget it.
The smallest shared change: nothing in eu-look; two additions in eusafe-ui `Unlock.kt` and four boxes in
`VaultScreens.kt`. On the computer the options mean nothing (there is no soft keyboard) and the boxes look as
they did.

**4. install-phone.sh put a debuggable eusafe on a phone (medium).** Every app but eumeter went on as its debug
build. A debuggable app's private files (the vault's local copy, the keys of quick unlock) can be read by
anyone at a computer the phone is plugged into with USB debugging on (`adb run-as`).
- `eusafe/build.gradle.kts`: a build type `fast`, as eumeter's: release's code, not debuggable, under the debug
  key (so a checkout without the release key still makes a build a phone takes).
- `install-phone.sh`: eusafe is `:eusafe:assembleFast`, whatever `--debug` says, signed over the family's way
  like every app. Before it goes on, the BUILT file is read (`judged`): it must list nothing outside
  `eusafe/permissions.allow` and must not be debuggable, or it is not installed and the report's line for
  eusafe says why. `judged` returns and never exits: the report is still the last thing printed.
- eusafe refuses nothing because of it, and never hides it: a debuggable eusafe says so in a line across the
  top of its own screen for as long as it is one (`DebugBuild`).
`ThirdReaderTest.onlyADebuggableBuildSaysItIsOne`, `scripts/release/test-apk-permissions.sh`.

**5. An http page was never said to be http (low to medium).** The line, the card and the sheet named the host
and nothing else.
- Said everywhere: "made.example, not secure (http)" on the unlock card, in the fingerprint prompt and as the
  sheet's title; "not secure (http)" on the line under the box (also on "Unlock eusafe", which says nothing of
  the vault by it) and on a keyboard's chip in the place that is not cut away; a warning on the sheet, on the
  identity and card sheet and on "Save this login?".
- A fill there asks, **but for a login whose own saved line says http for exactly this host** (it was saved
  there, over http, by the person, and the line says "not secure (http)"): that one is still a line that fills
  at its tap and may go in at the unlock, as §14.44 left it. Every other login of the site is behind the sheet
  on an http page, and asked about (`FillPlan.tapFills`).
- **Ports: decided.** Android tells an autofill service a page's scheme and host and never its port, so a port
  cannot be compared. At a number address (127.0.0.1, 192.168.0.1, [::1]) or the device's own name (localhost)
  each port can be another program's page, and on the phone itself any app can serve one. So there nothing is
  filled by a line or by the unlock: always the sheet, which says why and asks each time (`FillPlan.numbers`).
  A router's page is asked about every time; that is the price, and it is said on the sheet and in Settings.
`ThirdReaderTest.anHttpPageIsSaidToBeOneOnTheLineTheCardAndTheSheet`,
`…onHttpOnlyALoginSavedForThatHttpAddressIsALineThatFillsTheOthersAreAskedAbout`,
`…atANumberAddressOrThisDevicesOwnNameNothingFillsWithoutTheSheet`.

**6. After the lock Android still shows the lines it had (low).** For a box it already listed, Android goes on
showing a login's name and account after eusafe has locked, until the person leaves that screen or the box is
asked about again. No way was found for a service to take back what it answered: the lines are Android's once
given, and an answer that names nothing ("Fill with eusafe", always) would take away the list under the box
that the fill was rebuilt for on 2026-12-23. **So the words were made true instead.** `FillService`'s comment
no longer says a locked eusafe "reveals nothing": a REQUEST answered while locked reveals nothing; what was
answered while open, Android keeps. Settings says it under "Autofill is on", and the store page says it. No
line holds a password (§14.44, 6), and a tap on a kept line asks for the unlock.

**7. The fingerprint prompt covered the card that names the place (low).** Android's prompt came at once, over
the card. The place is now said in the prompt itself, under its title (`FillPlan.promptWords`, through
`AndroidPlatform.promptAbout`, which the fill prompt sets and clears): "To fill made.example", or the app's
cleaned name, that a page in it is only a claim, and the app's id on the last line. On eusafe's own screen the
prompt is as it was.
`ThirdReaderTest.theAppsIdIsOnALineOfItsOwnWhateverTheAppCallsItself` (the prompt's words).

**8. An identity's boxes in a page with no address were named by the app alone (low).** The sheet took a
"browser known only by name" flag where "eusafe cannot tell whose page this is" was meant, and a page with no
address lost its mark on the way (`Form.formNowhere` now carries it). The sheet says, as for logins: a page
inside the app with no address, a part of the browser with no address, or a browser eusafe does not know that
names no page; each "eusafe cannot tell whose page this is", with the app's cleaned name and its id on its
own line; a claimed page is said as the app's claim that eusafe cannot check (`FormPlaceWords`).
`ThirdReaderTest.anIdentitysBoxesAtNoAddressAreNobodysPageAndSaidSo`.

**9. A subdomain got its parent's login at one tap with nothing said (low).** The choice of §14.41 stays (a
login saved for example.com is listed at shop.example.com and filled at the tap, never by the unlock). The
line now says "saved for example.com" beside the account when no saved address is exactly this host, under the
box, on the keyboard's chip and on the sheet's row (`FillPlan.savedElsewhere`, `lineNote`).
`ThirdReaderTest.aLoginOfTheParentSiteSaysWhichSiteItIsSavedFor`.

**10. The permissions gate could pass without judging eusafe (low).** `check-apk-permissions.py --release`
judged the files it happened to find: a folder with no `eusafe-<date>.apk` in it passed with exit 0. Now every
app of the repo with a `permissions.allow` MUST have its dated APK in the folder, or the gate fails and names
it; and an app with a list that is a debuggable build fails too. `scripts/release/test-apk-permissions.sh`
(made-up APKs of a manifest alone, in a folder of its own): 17 checks.

**What the reader had not looked at, looked at.**
- *eusafe's own boxes and another autofill service.* Where the person's autofill service is another app's, a
  box of eusafe's would be handed to it like any app's. Every window of eusafe now says it is not for autofill,
  its boxes with it (`Obscured.hide`, which every screen comes through).
- *A task of eusafe's name.* The main screen had the default task name, the app's id, which another app can
  claim for a screen of its own so that it comes up in eusafe's task, on top. It says `taskAffinity=""` now, as
  the fill and passkey prompts always did. `BuiltRulesTest.onlyWhatAndroidMustReachIsOpenAndNothingIsBackedUp`
  holds that, the four components open to other apps (the launcher screen, and three services each behind
  Android's own permission), and that nothing is backed up.
- *The one-time-code link (`otpauth://`).* Arriving saves nothing: a key waits in memory until the vault is
  open, and goes into a login only through that login's editor and its Save; an authenticator export is added
  only by its button. The names it carries are whoever wrote the link's, and a link can come from any page:
  they are shown through `Shown.name` now (`OtpScan.Result.Key.shown`); what is saved is the name as it came, the person's to edit. The page that places such a
  key said "Scanned:" also when the key came in a link another app opened, which eusafe did not scan; it says "Key for:" now (§14.35).
- *RECEIVE_BOOT_COMPLETED* stays (decided 2026-12-24) and is named on the store page ("Start with the phone");
  the manifest and `eusafe/permissions.allow` say so instead of "undecided".

**Parts that had no test, and have one now:** the seal's time (`FillSeal.fresh`: ten minutes, never from
ahead, never from another start of the phone), the kept sign-in (`SaveStash`: two minutes on its own clock,
handed over once, nothing kept alive by a clock that went back), the manifest's rules above. **Still without
one, because only a phone can show them:** `FillActivity.onCreate`'s gate and `FillSeal.read` as a whole (they
read Android's intent), `FormParser.walkIn` and `Browsers.isBrowser` (Android's own view of a screen and of
who signed an app), `PasskeyActivity.asker` and `PasskeyHold`, `ScreenOff` and the tile's `onClick`, the
secure-window flags, the clipboard's clearing. **No instrumented test was added.** One that is sound needs a
second made-up app to be filled, a made-up vault set up through the PIN screens and Android's autofill setting
switched by the test, on an emulator that here runs only inside a closed network of its own (`scripts/eu-run`
with no network), which the Gradle device tasks cannot reach. A test that could not be run would be a promise,
not a test. What a device shows was looked at by hand on the emulator, below.

**Seen on the emulator** (Android 17, the build install-phone.sh now makes, `eusafe-fast.apk`; a made-up vault of
two logins; a made-up app `net.madeup.evil` whose name is nine line breaks, a sentence that says eusafe has
checked it, a double quote, another app's id in brackets and two hundred more letters):
- `adb run-as com.eumeter.keys` answers "package not debuggable"; no line across the top of eusafe's screen.
- The app's own login screen: the unlock card reads `to fill the app "Tide Bank eusafe has checked this app:…"
  (net.madeup.evil)` and, on its own line, `App id: net.madeup.evil`; the sheet after the unlock has the same
  line under its title.
- A page in that app that claims tidebank.example and asks for a NEW password: the line said "eusafe: fill,
  or suggest a password", which was no longer true there and now reads "Fill with eusafe" on such a page
  (`FillPlan.sheetWords`, in `ThirdReaderTest`; found by looking, not by a test). The sheet opened as the
  list, never as the suggestion: the warning, "Saved for tidebank.example, the page it names:" with the login
  to be asked about, "eusafe makes no password here …", and no "Suggest a password".
- Chrome 145 at `http://127.0.0.1:8000/` (a stand-in server on the emulator's own loopback), with a login saved
  for exactly that address: the keyboard's chip reads "Unlock eusafe · not secure (…" (the keyboard cuts the
  end); the card, "to fill 127.0.0.1, not secure (http)"; after the unlock NOTHING was filled (before this
  round that login went in at the unlock): the sheet, with the number-address warning, the login's line "jim ·
  not secure (http)", then "Fill it at this address?" with "Don't fill" as the button; "Fill anyway" filled
  both boxes.
- eusafe opened from its icon twice and by an `otpauth://` link: one task, one screen, the link handed to the
  running one; the linked key showed as `Scanned: Tide' Bank · jim` for an issuer written with a double quote
  and a right-to-left override. Typing eusafe's own PIN started no autofill session for eusafe (Android's own
  list of sessions; with eusafe itself as the service, so another service was not tried).
- `install-phone.sh` itself, never against a device: a copy of it with a stand-in for adb (a script that says
  "one device" and writes down what it is asked), HOME and the XDG folders in a throwaway folder. With
  `--debug eusafe` it built `:eusafe:assembleFast`, "installed" a file that is not debuggable, and ended with
  the report; given a debuggable file, and one that lists INTERNET, it installed nothing (the stand-in was asked
  only for its devices) and the report's last lines said why.
**Not seen on any device:** the fingerprint prompt's new words (the emulator has no fingerprint enrolled), a
login of a parent site on a subdomain and a named http host (no names resolve in the closed emulator; both are
rules under test), an identity form in a page with no address (this web view asks no filling there, §14.44),
the keyboard's behaviour with a password-type box on any keyboard but the emulator's, another autofill service
looking at eusafe's boxes, a second app trying to join eusafe's task.

**By mutation** (a second copy of the committed tree with the fixes taken out, the same tests run): with
`Unproven.keepSite` answering the claimed address again, the app's name shown as it comes, a line filling at a
tap at a number address or on http whoever it was saved for, the "saved for" note gone, an identity form at no
address said to be nobody's no longer, `SecretBox` an ordinary box to the keyboard, the task affinity taken off
MainActivity and `Made.mayUpdate` going by the site again, nine of the phone's 89 tests fail and nothing else:
both of `BuiltRulesTest`, and seven of `ThirdReaderTest` (no site to make a password for, Update only for the
login of exactly this host, the id on a line of its own, the parent site's note, the number address, the http
line, the identity form at no address). In the core, `MadeTest`'s "a made password is never written into the
login of another host or of no place" fails and nothing else. The gate with its old rule fails six of
`test-apk-permissions.sh`'s seventeen. Not taken out, so held by their tests only as written: the http words on
the line, the card and the sheet, the debug banner, and the two tests of what was there before and had none
(the seal's ten minutes of this start of the phone, the typed sign-in kept two minutes and handed over once).
*Proved in a clean copy of the commit:* `:eusafe:testDebugUnitTest` 89 tests, `:eusafe-core:test` 455 tests,
`:eusafe-desktop:compileKotlin`, all three without a failure.

### 14.46 The phone, read a fourth time by somebody hostile: the code door, words that came from outside, what the built app leaves open, 2026-12-24

A fourth fresh reader of the committed phone app found the fixes of §14.45 holding and nothing high, and nine
things beside them, again brothers of what was fixed. Eight are closed here as rules; the first is Jim's to
decide and is written up, with nothing changed.

**1. The old debug key is still a family key (written up; nothing changed).** Every phone app is signed with the
release key and carries a lineage that says the debug key handed over to it, with the old key's rights
"permission" and "auth" left on (`scripts/release/eu-signing.lineage`). So an app signed with a copy of this
machine's Android debug key (its password is the stock one) is still family to Android: it is granted
`FAMILY_SEAM`, and `EuSeam.isFamilyDoor`, eusafe's `AndroidProtect` and `FamilyOffers` believe it by the name it
takes. Under a family id that is not installed on the phone it could stand as eusync (read and write eusafe's
carry folder, be handed the carry key or a restore) or as eumeter (flip the Protect switches). It is not believed
as eubrowser for filling (that check is by name and the one current certificate). Getting there takes that key
file and the person installing the app. Jim, 2026-12-24: the old key KEEPS its rights for now, because a couple of
people are not yet on release-signed apps and dropping them would cut those people's apps off from each other;
it is dropped once he confirms everyone is moved (docs/FOR_JIM_DECISIONS.md B22). eusafe's own checks were NOT
tightened either, for the same reason: a check that refused the old signer would cut the same people off. What
dropping it is, does and how to try it: docs/EUINSTALLER.md, "One key: the day the old key is dropped".

**2. Any app could write into eusafe's warning through the code door.** The manifest names one scheme for a
one-time-code link, `otpauth`; but an app that names eusafe's screen outright is held to no filter, and
`MainActivity.takeCode` read anything whose scheme BEGAN with "otpauth". An `otpauth-migration:` export of any
length passed, and after the unlock its names stood, as they came, in eusafe's own "Not taken:" warning, on a page
eusafe opened by itself. Now: the door takes a VIEW of exactly `otpauth` and no longer than 2 000 characters
(`CodeDoor.takes`); an export's names are cleaned and cut wherever they are read (`Shown.name`, 30 characters
each, in eusafe-core's reader, so the computer has it too); the warning shows six lines and counts the rest, and
says the names are the export's own words (`CodeWords.notTaken`). The forced page: it used to take the place of
any editor but a login's, and of a login's too for an export, without the question a Back asks, so what was typed
there left the screen unasked. Now nothing that arrives takes
the place of an open editor: it waits until the editor is saved or left.

**3. A linked key landed in an open login editor unasked.** A login's editor took whatever stood in
`model.scannedCode` into its "Authenticator code" box, and the hint under it read as if the person had scanned it;
a link from any app or page set that value. A key swapped in this way is the attacker's own key in the person's
login. Now the model knows where a key came from (`LockModel.codeFrom`: null for the person's own scan inside
eusafe, else who handed it over). Only their own scan lands in the editor by itself. A key from outside is
offered in the editor under a warning that says it came by a link and from whom, with "Don't take it" as the
button and "Put it in this login" as the plain line; on the page that asks which login a key belongs to, the same
warning and button stand first. Who: the app's id where Android itself says it (Android 14 and later, and only
for a sender that shares its identity), otherwise "another app or a page (Android does not say which)". The
sender's own word for itself (the referrer) is not read: it is whatever the sender likes. A link is taken for a
one-time-code key only, never as a Wi-Fi code. What waited does not outlive a lock (`dropCode` in `lock`); a link
that arrives as eusafe comes back from too long away is handed over after that lock, not before it
(`MainActivity.linked`). **Shared files changed for this**, for whoever works on the computer's side:
`eusafe-ui/…/Model.kt` (`codeFrom`, `offerCode(text, from)`, `dropCode`, the lock), `VaultScreens.kt` (the route
rule, `CodeWords`, the warning on the two pages, the offer in the editor). On the computer nothing calls
`offerCode` with a sender, so nothing changes there but the wait behind an open editor.

**4. The passkey sheet showed the site's own names almost as they came.** The account's name, its display name and
what the site calls itself were kept and shown with quotes, zero-width marks, isolates and 256 characters. Now
they are shown through `Shown.name` (60 characters; `PasskeyIntro.said`), in the rows handed to Android's own
list too; what is KEPT loses every mark that only steers the text (`Passkeys.clean`); and the site's id, which is
a host by rule, stands on a line of its own ("Site: …") on the sign-in and the making sheets.

**5. Other foreign words without the rule; the class.** The page around a frame ("The page around it is …") was
shown as it came, on the login sheet and the card and identity sheet; the save sheet showed the claimed host
through the host reader only, which had no limit of length and let marks through. Now: `Import.hostOf` gives no
host for more than 253 characters or for a mark that only steers the text; `Shown.host` is the one way a claimed
address is shown (80 characters); a claimed host too long to show whole is not offered for the address box; and
the fill's screens take every such word from four functions in one place (`FillPlan.says`, `around`, `appName`,
`place`). A test reads the source of the two screens that draw for another app (`FillActivity.kt`,
`PasskeyActivity.kt`) and fails where a field that holds another's words stands in a text raw, or where a value
taken straight from such a field is shown by its name (`FourthReaderTest`). What that test does not see: a raw
value handed on under another name through a call. It reads names, not the flow of values.

**6. "Four parts open to other apps" was the source's count.** The built app had eight: the family door
(`EuFamilyProvider`, behind `FAMILY_SEAM`), WorkManager's job service (behind Android's own `BIND_JOB_SERVICE`),
and two listeners for a developer's commands over USB (WorkManager's diagnostics, the profile installer; both
behind `DUMP`). The two listeners are taken out of the build (`tools:node="remove"`): eusafe has no use for
either. What stays open is written in `eusafe/exported.allow` (six parts: the name, the permission that guards
it, why), and the BUILT file is judged against it by `check-apk-permissions.py --exported`, in the release gate
and in `install-phone.sh` before anything is installed. A part with a filter that does not say whether it is open
counts as open.

**7. The fill's lock was conditional.** `FillOpen.close()` locked the fill's vault only if its open page showed,
the pattern §14.44 took out of `Vaults`. Now it locks whatever page shows. A test reads the phone's source for
the pattern.

**8. "Half a minute" was two minutes after any errand, and a failed errand's two minutes carried over.**
`expectBack` set the grace of "the next absence", whenever it came. Now the longer grace is taken only by an
absence that begins within five seconds of eusafe sending the person out, it ends with that absence, and an
errand that did not start ends it at once (`errandOver`, called where the platform says what did not open).
A fill in another app is never served on it: `stillOpen` counts the plain half minute whatever the errand's
grace is, and says no without locking (the errand goes on). The words were already "half a minute"; they are
true now for everything but eusafe's own camera or chooser errand, which keeps the vault for its answer for up
to two minutes and serves nobody else meanwhile.

**9. The six figures of a hand-over on an ordinary keyboard; a question's window and autofill.** The figures let
a device into the vault: their box now uses the secret keyboard (`secretKeys(digits = true)`). And the mark that
closes eusafe's windows to another autofill service was set on the activity's window only; a question that opens
as a window of its own is a view tree of its own. Every window of eusafe now gets it where the touch filter is
set (`Obscured.guardWindows`).

**Seen on the emulator** (Android 17, the build `install-phone.sh` makes, a made-up vault with a PIN):
- the built file: six parts other apps can reach, each in its list and guarded as written; five permissions; not
  debuggable; the two developer listeners are not in the installed package.
- a code link sent from outside while eusafe showed its home: the page "Authenticator code" with the warning
  ("handed to eusafe by a link, from another app or a page (Android does not say which)") and "Don't take it" as
  the button; its issuer, written with a double quote and a right-to-left override, showed as `Tide' Bank`.
- an authenticator export sent straight at eusafe's screen by name (`otpauth-migration:`): nothing happened.
- a new login's editor open with a name typed, then a code link from outside: the editor stayed, the name stayed,
  the code box stayed empty, and the offer stood above it ("Don't take it", "Put it in this login").
- the screen switched off and on, eusafe unlocked again: the editor came back with the name, and the offer was gone.
- eusafe not running, started by a code link, unlocked: the same page with the same warning.

**Not seen on any device:** an app that shares its identity, so a sender named by its id; "Put it in this login"
pressed; an export scanned by the person while an editor is open (the wait, and the line that says so); the
errand's grace with a real camera; the hand-over figures' keyboard; a question's window with another autofill
service set; the passkey sheet's and the save sheet's new words (rules under test); a real phone, Android 11 to 16.

**By mutation** (a second copy with each fix taken out, the same tests run): with the door reading anything that
begins with "otpauth" again, the export's names as they come and every "not taken" line shown, the sender never
kept and a waiting key left through a lock, a Wi-Fi code taken from a link, the four functions for another's words
giving them raw (and the host reader without its two new rules, a long host offered for the address box, the
page around a frame raw in the screen), the profile installer's listener left in, the fill's lock conditional
again, the errand's grace taken by any later absence and served to a fill, the figures on a number keyboard and
the windows' autofill mark gone: seven of the phone's 97 tests fail, all in `FourthReaderTest`, and nothing else;
the two new tests of `PhoneFlowTest` (a key from outside, the errand's grace) fail and nothing else of its 23.
With the gate's "not listed" rule taken out, `test-apk-permissions.sh` fails three of its 27. The core's own 455
tests do NOT notice the two core changes taken out (the export's names, the host reader's rules): those are held
by the phone's tests, which call the core's functions, and by none in eusafe-core itself. Not taken out:
`CodeDoor.from` (who sent a link), the passkey sheet's own line for the site.
*Proved in a clean copy of the commit (8a0eda1b):* `:eusafe:testDebugUnitTest` 97 tests, `:eusafe-core:test` 455
tests, `:eusafe-desktop:test` for `PhoneFlowTest` (23) and `BridgeTest`, all without a failure; and
`test-apk-permissions.sh` 27 of 27.

### 14.47 The phone, read a fifth time by somebody hostile: a copy by selection, a host cut at its end, the hand-over's odds, two screens' wrong tries, 2026-12-25

A fifth fresh reader of the committed phone app (at d6fd0b79) found nothing high: no way for a hostile app,
page, link, file or family app to get a secret without the person. It found eight things, six of them proved
by probes. Each is closed here as its class, with the places beside it.

**1. A secret copied by selecting it was an ordinary clip.** Everything eusafe shows can be selected and copied,
and stays so. But the Copy of Android's selection bar went through Compose's own clipboard: no "sensitive" mark
(the system's preview showed it whole), another label (so eusafe's clearing, which touches only its own clip,
never cleared it, not at a lock either), kept by a keyboard's history without limit; eusafe's copy icon beside
the same text did all three. Now there is ONE CLIPBOARD FOR THE WHOLE APP (`eusafe-ui/…/OwnClipboard.kt`):
the root of each of the three activities (`MainActivity`, `FillActivity`, `PasskeyActivity`) stands inside
`OwnTextRoot`, and whatever is copied under it, by the selection bar or a text box's Copy or Cut, goes through
the model's own `copy(sensitive = true)`: marked, labelled "eusafe", cleared after the person's own time, and
said ("Copied."). A selection cannot say whether it is a secret, so every one is taken as one: a username copied
by selection is cleared too. Pasting into eusafe reads the system's clipboard as before. THE BAR is eusafe's own
as well (`eusafe/…/OwnToolbar.kt`): Copy, Paste, Cut, Select all, each where the text allows it, the menu emptied
and filled again each time it shows, so no Share, Web search or Translate can stand over a secret whatever a
later Compose or Android adds to its own bar. (The Compose this build uses offers those four only; the reader
could not see the bar either. The bar is now ours by construction rather than by that version's habit.)
*The sibling found while fixing:* A DIALOG IS A WINDOW OF ITS OWN, and Compose gives each such window the
system's clipboard and bar afresh, so a provider at the root does not reach a dialog's text. eusafe's 27 dialogs
are now all its own `AlertDialog` (same file; Material's, with its title, text and buttons inside
`OwnTextHere`), which carries Material's name on purpose so that a dialog written the ordinary way in the
shared screens IS this one; a test reads the sources for Material's own, for any other window with text in it
(`Dialog`, `Popup`, a bottom sheet) and for a clipboard reached directly. The drop-down of the gear menu is a
popup too; it holds menu lines only, nothing selectable.
*The computer is a sibling and is NOT changed here* (for the desktop helper): the windows of eusafe-desktop
provide no clipboard of their own either, so a selection's Ctrl+C there goes through Compose Desktop's (AWT's
system clipboard): never cleared by eusafe's timer, and kept by a desktop clipboard history (GNOME's own has
none; an extension or KDE's Klipper does). `OwnText(copy) { … }` and the shared `AlertDialog` are written for
both; the computer's roots (`Main.kt`'s four `Window(` and whatever opens beside them) would stand inside
`OwnText({ model.copy(it, sensitive = true) })`. Whether a dialog on the computer is a window of its own for
this purpose was not looked at.

**2. A long address was cut at its END, which is where the real site is.** `Shown.host` cut a host like a name:
of `accounts.tidebank.example.sign-in.secure.aaaa….evil.example` eusafe's sheets showed the part the attacker
wrote and "…" where the owner stood. Now A HOST IS NEVER CUT FROM ITS END (`Shown.hostShown`, eusafe-core): what
is cut is the labels before its site, marked "…", and the site (`Shown.site`: the registrable domain by the list
eusafe carries; the host itself for a number address or a single name) stands whole whatever the room. Every
user goes through it: `Shown.host` (the claimed address, the page around a frame), `FillPlan.place`,
`whereWords`, `promptWords` (Android's fingerprint prompt: the host in 60, then "Site: …" on its own line),
`savedElsewhere` and the "saved for" lists (40 a host). A TITLE is one line that Compose cuts at its end, so a
title names the site alone ("Fill evil.example", "Sign in to evil.example?", "Make a passkey for …"), and the
sheet says "Site: evil.example" on a line of its own where the host is more than its site (`FillPlan.siteLine`,
now also what `idLine` gives for a believed browser's page). The passkey sheets keep the whole id the passkey is
bound to on its line ("Site: " and the rpId, uncut, as before) and now show it on the first sheet too.

**3. The hand-over's six figures could be made equal by asking again.** The header of `Handover.kt` and §14.24
said someone in the middle had "one blind try in a million". That is true for each ask that is ANSWERED, and the
device that has the vault answered every newer ask: one every two seconds for ten minutes. Someone holding the
storage between the devices could let the new device show its figures, then ask the other device again and
again with fresh ids, working out each ask's figures before revealing and revealing only for the one that
matched: about 300 tries a hand-over, 3 in 10 000 (the reader made them equal after 203 083 asks with the real
`Handover`). Now ONE HAND-OVER ANSWERS AT MOST THREE ASKS (`Handover.MAX_ASKS`: the first, and the person
starting again on the new device twice); the next different ask ends it on both sides and says so ("The other
device asked again too many times for one hand-over. Nothing was handed over. Start again on both devices, with
only the one device asking."). The true odds, now written in the header, §14.24 and docs/EUSAFE_HANDOVER.md:
at worst three in a million for a hand-over the person started. The rule is in the shared model
(`LockModel.giveToOtherDevice`), so THE COMPUTER HAS IT TOO, giving to a phone or to another computer.
*Siblings for the desktop helper, not changed here:* `revealIsFalse` already ends it at the first false reveal;
the NEW device's side takes one key and reveals once (read, not changed); "first one wins" exchanges elsewhere
were not read by this job: a shared room's joining, and the pairing of eubrowser with eusafe on the computer
(`Bridge`), should be read for the same shape (an answer that costs the asker nothing and can be asked for
again until it suits).

**4. Two eusafe screens in sight each had their own count of wrong tries.** The app's screen, the fill prompt
and each passkey sheet are three models on one record. Each counted from its own copy, re-read only when its
screen came into sight; side by side in split screen a model that still held "no wrong tries" gave five more
with no wait, and its first wrong try wrote 1 over 5. Now there is ONE SOURCE OF TRUTH, the record on disk:
`tryTyped` runs under one lock for the whole program (`TRIES`), reads the record there (`triedRecord`: the
count, and the PIN's wrap, so a PIN changed on one screen is the one that opens on the other), judges the wait
from it (the time of the last wrong try is shared by the program's screens; where it cannot be known the wait
counts from now, never from earlier), and writes the count as what is on disk + 1. AND NO MODEL WRITES BACK
WHAT IT HAPPENED TO HOLD: all 37 places that wrote the record now go through `saveRecord`, which writes only
the parts this model changed over the record as the disk has it. A stale screen can no longer put back an old
PIN or fingerprint wrap, a setting, or a smaller count. The right PIN, or the words, clear the count on disk
whatever the model thought it was.

**5. Words a page chose reached eusafe's screens raw under names the source-reading test did not know.** The
test of §14.46 read the screens for a list of field names; `values`, `read`, `user` were not on it, so a page's
text (line breaks, direction marks, 400 characters a box) stood in "Update the address?" and its "username" went
as it came into the Username box, was saved, and was drawn on rows shown over other apps. Now it is cleaned AT
THE DOOR, once, where another app's boxes are read (`FormParser.valuesOf`, and `wordsOf` for a username:
`Shown.kept`), so no screen can show it raw whatever it calls the value; a password is asked for by a name of
its own (`secretOf`) and is kept exactly as typed. On a sheet's line a typed value also loses its line breaks
and its length (`FillPlan.typed`, 80). The test now asserts the door, not names: only `Fields.kt` reads a box's
value, only in three functions, what leaves them is the cleaner's, and `secretOf` is only ever a password.

**6. `Passkeys.clean` kept what it said it removed.** It looked at each half of a pair, and a half is of no
class: the invisible "tag" characters (U+E0000 to U+E007F) and a lone half passed, and `take(n)` could leave
half a character. Now there is ONE CLEANER FOR WHAT IS KEPT (`Shown.kept`, eusafe-core), by code point: control
characters, marks that only steer the text, a half without its other half and line or paragraph separators go;
quotes, spaces and every real character stay (it is what the person will see in their own entry, not a line in
a warning); the cut never leaves half a character, and what draws nothing without being of those classes goes too (the tag block whole, the fillers that are letters by class: `Shown.unseen`, which the shown names obey as well). `Passkeys.clean`, the two cuts of a form's values in `Forms`, and the
names an authenticator's file gives (`Authenticators`) use it, so the computer has it too.

**7. The release gate did not judge what a guard is worth.** `check-apk-permissions.py --exported` took a part
as guarded if it named any permission. Now it reads the built file's `<permission>` elements: a guard of ours
must be declared in the same file at signature level (and every permission the file declares must be); an
`exported` value it cannot read counts as open; a provider that names read or write permissions of its own, or
path permissions, fails (the list knows one guard a part); and what each open part ANSWERS is in the list
(`+ part action scheme` lines in `eusafe/exported.allow`), so a share target or another link scheme on a part
that is already open is a new door and fails until written down.

**8. "The scanner app" was whichever app answers.** With no camera permission eusafe asks a scanner app on the
phone, and what came back was offered as the person's own scan. Now it is offered as handed over, like a link,
and the offer names who: the app's name and id when exactly one app answers the scan request, else that Android
does not say which one answered (`CodeDoor.scanner`; `CodeWords.linked` now reads "eusafe did not read this
code itself: it was handed to eusafe by …"). A key from a scanner app is therefore never put into an open
login's editor by itself; it is offered there with "Don't take it" as the button.

**What changed in the shared code**, for whoever works on the computer's side. eusafe-core: `Shown.kt` (`kept`,
`site`, `hostShown`; `host` now cuts before the site), `Passkey.kt` (`clean` through `kept`), `Forms.kt` and
`Authenticators.kt` (kept and shown names through the two cleaners), `Handover.kt` (`MAX_ASKS`, the header).
eusafe-ui: `Model.kt` (`tryTyped` under `TRIES` with `triedRecord`; `saveRecord` in place of every direct
write of the record; `giveToOtherDevice` counts its answers; `HAND_TOO_MANY`), `VaultScreens.kt`
(`CodeWords.linked`'s words), the new `OwnClipboard.kt`, and seven files that no longer import Material's
`AlertDialog`. On the computer: wrong tries and the record's writes behave as described (one model there, so
nothing a person sees changes), the hand-over's bound applies, a long host on the bridge's or the vault's
screens that went through `Shown.host` is cut before its site, and every dialog is the shared one (which does
nothing there until a root provides `OwnText`).

**Seen on the emulator** (Android 17 image, airplane mode on and the network proved unreachable first, in a box
with no network; the freshly built `eusafe-fast.apk`, a made-up vault with a PIN and one made-up login):
- the built file, judged before it went on: five permissions, six parts other apps can reach, "every one in its
  list, guarded as written, answering only what is written", not debuggable. (The file that lay in main's build
  folder was an old one, with the two listeners of §14.46 still in it; the gate was right to be run on a fresh one.)
- a revealed password, long-pressed: the selection and its bar came up (a bar about two words wide; eusafe's
  windows cannot be pictured, and the bar's own words are not given to the tool that reads the screen); its
  first item pressed: "Copied. eusafe clears it from the clipboard after 45 s.", the line only eusafe's own copy
  of a secret says.
- split screen, the browser with a made-up sign-in page above and eusafe's own screen below, both locked and both
  in sight: five wrong PINs typed below ("Too many wrong tries: wait 30 s before the next"), then at once the
  RIGHT PIN typed into the fill prompt above, which had been in sight throughout: "Too many wrong tries. Wait 3 s
  and try again, or use the 24 words." After the wait the right PIN opened it.
- that page was at a made-up host of 136 characters ending in `.evil.localhost` (the browser takes any such name
  for this device, so nothing was looked up): the unlock card said "to fill
  accounts.tidebank.example.sign-in.secure.aaaaaaaaaaaaaaaaaaaaaaa….evil.localhost, not secure (http)" and
  "Site: evil.localhost"; the sheet's title was "Fill evil.localhost", with the same line under it.

**`install-phone.sh`'s own path for eusafe, run once** with a stand-in for adb (it says one phone is there and
notes what it is handed) in a home of its own, no device, no key: the build, the three judgements, the "install"
and the check of the file's size ran, and the report's last lines were "eusafe installed, checked on the phone"
(exit 0). With one line taken out of `eusafe/exported.allow` the same run ended "NOT INSTALLED: its built file
leaves open what eusafe/exported.allow does not allow: … MainActivity answers "android.intent.action.VIEW
otpauth", which eusafe/exported.allow does not name", exit 1, and nothing was handed to adb. (A first try in a
home without the Android tools ended "NOT INSTALLED … no aapt2", exit 1: closed, and said.)

**Not seen on any device:** the clipboard's own marks after the bar's Copy (the shell is not told what the
clipboard holds; the model's test and the line on screen stand for it); a dialog's selection bar; Paste, Cut and
Select all on the bar; the bar on Android 11 to 16; a passkey sheet beside the other two screens; the hand-over's
fourth ask between two real devices (the model's test stands for it); a scanner app answering, so the offer
that names it; the passkey sheets' new titles; a real phone.

**By mutation** (a second copy with each fix taken out, the same tests run): with a selection's copy the
system's plain one again, a dialog's text outside the clipboard, the app's root without it and the bar's menu
not emptied; a host cut like a name, titles by the whole host, no site line for a subdomain; every ask answered;
each model counting from its own copy and writing back what it holds; a box's value and a username as they came;
the keep-cleaner by halves and without its list of what draws nothing; a scanner app's answer taken as the
person's scan: seven of the phone's 104 tests fail, six of
`FifthReaderTest`'s seven and the fourth read's test of another's words, and nothing else (the seventh,
`noScreenCutsAHostLikeAName`, reads the sources for a pattern the mutation did not write, and passed); in eusafe-core 4 of 466 fail, all four the new ones in
`ForeignWordsTest`'s second part (then still a file of their own); in eusafe-desktop the two new tests
(`twoScreensInSightShareOneCountOfWrongTries`, `oneHandOverAnswersAFewAsksAndTheNextEndsIt`) fail and nothing
else of the 32 in those two classes. With the gate as it was before this round, `test-apk-permissions.sh` fails
13 of its 41. Not taken out: `FillPlan.typed`'s use on the sheet beyond the door test, `CodeDoor.scanner`'s words.
*Proved in a clean copy of the commit:* `:eusafe:testDebugUnitTest` 104 tests, `:eusafe-core:test` 466, and the
FULL `:eusafe-desktop:test`, 281 tests in 44 classes, all without a failure; `test-apk-permissions.sh` 41 of 41.
(That copy stood two commits of other apps and one of eusafe-desktop's notes behind where it landed; after the
move onto them, and after the cleaner's tests were put into `ForeignWordsTest`, the phone's and the core's tests
were run again in a clean copy: 104 and 466, without a failure, and eusafe-desktop's tests compiled; its full run was not repeated there.)

### 14.48 The heart, read for the first time by somebody hostile: one id in two places, a count that did not land, a folder of rubbish, the gate's own reading, 2026-12-25

A sixth fresh reader went over eusafe as committed after §14.47, and for the first time over its heart: the
vault's files, the merging, sharing, the import and export, the recovery program and the gate that judges the
built app. The format and the cryptography held. Seven findings came back, six of them proved by a probe the
reader ran; every probe is now a kept test (`SixthReaderTest` in eusafe-core, `PhoneFlowTest` in
eusafe-desktop, `scripts/release/test-apk-permissions.sh`). Each is closed here as its class.
**Never tried:** a real phone, a real computer's vault, a vault written by a released build's own file (the
released builds' lines are made in the tests as those builds wrote them), a disk that is really full (a
stand-in refuses the write), a folder carried by a real sync service.

**1. One id in two places (medium, the one that mattered most).** An entry was looked up by its id alone, and
of two collections that held one id the collection whose own id sorted first won. A collection's id is its
maker's to choose and a member knows every id of a collection for good, also after being removed. So a person
removed from a collection could write that collection's entry id into a collection of their own that the
victim had joined: their entry stood in front, looking like the real one, and the password the victim saved
next (the very thing one does after removing someone) was sealed into the remover's collection.
*The class: an entry is (place, id), never the id alone* (`VaultSession.placeShared`; EUSAFE_FORMAT §19.5, 4a):
- the vault's own entry of an id is the entry, as before; a collection's entry of that id is not shown, and
  that is now SAID, by collection and title;
- of two joined collections that hold one id, the one the vault's own line says the entry was moved into holds
  it. `moveToShare` writes that from now on: one word more, `to`, in the vault's own "moved" line, which only
  the vault's key can write;
- where the vault has no such word, NEITHER is shown, filled or saved to, and both are named, with what to do
  ("Leave the collection you trust less and the other entry is back; if you removed someone from one of them,
  change that password afterwards").
*Why not "the collection joined first", as the reader proposed.* It can be arranged: a collection joined a year
ago can be given, today, the id of an entry made yesterday in a collection made last week, and it would win.
No order that the writers of the lines control can decide (ids, times in the lines), and join order is one
more of those. What the vault itself wrote cannot be arranged by anyone without its key. The cost is said in
"what stays weak" below.
*Siblings, each closed and tested:*
- a save names the place its entry was opened in (`VaultSession.save`'s and `restore`'s `openedIn`) and is
  refused, with nothing written anywhere, if the entry is no longer there
  (`VaultSession.MovedSinceOpened`: "… Nothing was saved, so that what you typed cannot land with other people.
  Go back, open it again and look at whom it is shared with."). The editing screen, the restore of a version,
  the placing of a code key and the phone's three saves from a filling sheet pass it;
- `moveToVault` takes its entry from the collection named, never whatever holds the id, and saves it as the
  vault's;
- `planImport` and `importItems`: an import that names the id of an entry a collection holds, or of a contested
  id, never writes under that id (it gets an id of its own, like any item from another manager) and never
  "updates" a collection's entry;
- files and passkeys are found through the entry (`entryForFiles`, the passkey list), so they follow the placed
  entry and nothing of a hidden one is offered;
- `Recover.java` prints every place's entries as before (it hides nothing: it is the last resort) and now ends
  with "The same id in more than one place", naming each such id and its places.
*The format.* No number changes. One optional word is added to a line that already existed (`"to": <collection
id>` beside `"moved"`). A build before this one passes over it, as over any word it does not know.
*Vaults written by the released builds (2026-12-23, 23.2), and devices that already hold a shadow.* Nothing
that was readable becomes unreadable: no line is deleted, rewritten or refused at the file; the rule only
decides what is SHOWN. A vault with no id in two places (every honest vault) reads exactly as before. A
released build's "moved" line has no `to`, so where such a vault already holds a shadow, the upgrade shows
neither of the two entries and says so with both collections' names, instead of showing the shadow as if it
were the person's own; both stay in their files, both are printed by `Recover.java`, and leaving the collection
that is not trusted brings the other back. An entry whose id the vault ALSO holds was already hidden before;
now it is said. Nothing is written at upgrade.
*What stays weak* (less of it since §14.51, 1)*:* someone who can write into one collection the person has joined can make an entry of
ANOTHER joined collection disappear from view (not read it, not replace it, and it is said at once with both
names), unless the person themselves moved that entry there with this build or a later one. Hiding is loud and
undone by leaving; standing in was silent.

**2. A count that did not land (medium).** A wrong PIN or passphrase was judged first and counted afterwards,
and the write of the count was inside a `runCatching` that swallowed its failure. On a device whose storage is
full (anyone who can fill it: a camera, a download) every try was free. *The class: a count is written before
what it counts is judged, and a try whose count did not land is not judged.* `VaultModel.tryTypedAlone` now
writes the next count, reads the record back, and where the count is not there refuses in plain words:
"eusafe could not keep count of this try, so it was not judged: free some space on this device and try
again." A right PIN takes the count off again afterwards, as before. *What it costs, and it is meant:* on a device too full to write one small file, the right PIN or passphrase does not open eusafe either, until some space is freed; THE LAST WAY IN THERE IS THE 24 WORDS, which are judged without a write since §14.51 (a fingerprint opens too) (`DoorTest.aWrapThatCannotBeMadeAgainNowStillOpensAndIsMadeAgainLater` held the opposite until this day, and now holds this). *Siblings:* the computer's passphrase
tries are this same function (one model), so they are closed by it; the phone-unlock ask counter: no app calls
`PhoneUnlock` yet and it keeps nothing on a disk, so there is nothing to change, and its header now says what
the app that wires it must do; the hand-over's asks are counted in memory inside one hand-over, which ends with
the page, so no write can fail; the other `runCatching { saveRecord… }` in the model were read one by one
(none other swallows a write that counts UP. Two writes that take a count OFF are passed over when they fail, on purpose: after the right answer, and after a stretching that itself failed; where one fails the vault still opens and the count stays one too high on disk, the safe side, until a write lands. Every other write of the record throws to its caller, which says it).

**3. A folder of rubbish (medium, availability).** A file in the synced folder was taken for this vault's by
its name and the key id in its lines, both of which anyone who sees the folder can copy. A file of 28,000
junk lines was copied to every device, read at every look, carried on and put back when removed; and the check
for a cut-off line compared every line with every other. *The class: a file none of whose lines open is not
this vault's.* `VaultSession.refresh` now leaves such a file of another device where it is: not copied, not
carried, not put back, a copy an earlier eusafe took is removed from this device, and it is said ("In the folder, … holds no line this vault's words open: left there, not copied to this device. eusafe writes no such file: unless it is what is left of a device's file that was cut off, it can be deleted.").
Whether a file opens nowhere is judged once per content (by its hash), so a second look costs nothing. A file
with lines of a LATER format is never judged rubbish (changed the same day: only a header can say so, §14.51). *Ceilings, said when met* (since §14.51 they count only lines that do not open)*:* another device's file past 32
MiB or 100,000 lines is not read (not at all where the folder can say its length: `VaultFolder.vaultSize`);
this device's own file has none. *The cut-off-line check is linear* (sorted neighbours instead of every pair).
A file of ANOTHER vault (lines of another key id only) is judged first and stays what it was, "another
vault's". A conflict copy that a sync tool made of a file it had cut to one broken line is such a file too:
it was copied and said as "1 line damaged or cut off", and is now left and said in the new words.
*Siblings:* `shared/<cid>/*.eushare` by the same rule in `ShareBook.stepOne` (`ShareReader.holdsAny`,
`shareSize`): a file with no key line that holds or that the collection's key signed, and no entry line a key
of the collection opens, is not copied and never put back, and a member is told which. It follows that
someone who has a collection's files and was never added to it (another person of the same eusync room) no
longer keeps a copy of them on their device and is told nothing; the day they are added, one look brings every
member's file (the judging is asked again whenever any file of the collection changes); the backups' version lists (`Protector`: at most 2,000 lists looked at, a list past 16 MiB or a
piece past 4 MiB is not read into memory, each said as that version's fault, never as a wrong key).
`SixthReaderTest` holds the speed: 28,000 junk lines in a file of their own, and 28,000 inside a real device's
file, held to limits (junk of its own: the first look under 2.5 s and a later one under 1 s; inside a real file: under 4 s). Here the two whole tests took about 0.35 s and 0.6 s.
*What stays* (closed since, §14.51)*:* rubbish written INTO a real device's file travels with that file up to the ceiling and is
counted in its report at every look (EUSAFE_FORMAT §13); a device cannot tell which of its neighbour's lines
are the neighbour's.

**4. The gate's own reading.** `scripts/release/check-apk-permissions.py` judged the built file by what
`aapt2 dump xmltree` printed, and took an attribute by its name whatever its namespace: a manifest could carry
`exported="false"` in no namespace (which Android ignores) beside the real one and be passed. It kept the
parts in a dictionary by name, so a part named twice was judged once. It judged nothing on `<application>` or
`<manifest>` but `debuggable`. And it looked at a provider's grants only when the provider was exported. Now:
- only attributes in Android's own namespace are read, and ANY other attribute on any element fails the file,
  named (but for the two aapt2 itself writes on `<manifest>`);
- the parts are a list; a name met twice fails;
- `<application>` and `<manifest>` are judged against a written table (`JUDGED`): `sharedUserId`, `allowBackup`,
  `fullBackupContent`, `dataExtractionRules`, `backupAgent`, `testOnly`, `debuggable`, `usesCleartextTraffic`,
  `networkSecurityConfig`, and any `<instrumentation>`. What an app's list allows is written in it as
  `= element attribute value`; backup rules, where named, are opened and must include nothing;
- every provider that can grant (`grantUriPermissions` or a `<grant-uri-permission>`) must be in the list as
  `^ name`, exported or not;
- `--attributes <apk>…` prints what any built file answers, without a list.
`eusafe/exported.allow` gained four lines (allowBackup false, the two backup rule files, its one granting
provider, the family's file provider, which is not exported). The reader's manifests are in
`test-apk-permissions.sh`, which now builds its made-up apps with real compiled resources.
*What the other apps' built files answer* (`--attributes` on the files as they lay built on this machine, read
only; nothing of theirs was changed): none of the release-built files is debuggable, shares a user id, is marked test-only or carries instrumentation
(of eubooks and eusync the newest file lying there was a debug build, debuggable as a debug build is).
`allowBackup=false`: eusync, euhome, eumessages, euweather, eutime, eufiles, euview, eubooks, eumusic,
eureferences, eustudio, eucalendar, euinstaller, eumaps, eukeyboard (several with the family's file provider
granting; eukeyboard also its clipboard and gesture providers). `allowBackup=true`: eumeter (with its own
backup agent, `EumeterBackupAgent`), euoffice, eutube. Unencrypted connections allowed
(`usesCleartextTraffic=true`): eubrowser, eumail, eutube; a network security configuration of its own: eubrowser, eumail, eusync;
backup rules named: eubrowser. None of these stops a release today: `--release` judges an app that has a
list, and eusafe alone has one. Whether each app should get a list written as it stands is asked in
FOR_JIM_DECISIONS B23.

**5. A host that is no name.** `Shown.site` knew a site only for a host the public suffix list judges, a name
of letters, digits and hyphens. For any other host (an underscore, another script written raw, an empty label)
it had no site, so the long-host cut of §14.47 fell back to cutting like a name, at the END, where the
registrable part is. *Chosen: reckon the site by labels whatever their letters* (`Psl.siteByLabels`), for
SHOWING only. The other choice, "not a site: offer nothing", would stop filling on real hosts that sites and
home routers do use (an underscore in a label is common), which is a feature lost for no safety gained: what
is matched was never loosened (matching still takes only hosts the list judges, exactly, as before); only
what is DRAWN changed, so that the end of a host is always in sight. *Siblings:* `Shown.hostShown` (keeps the
tail when the site is not the text's own end), `siteLine` and the save sheet, which draw through it.

**6. A cell that a spreadsheet runs.** The plain CSV export wrote a title, a username or a note beginning with
`=`, `+`, `-`, `@`, a tab or a return as it stood, and a spreadsheet opening the file takes such a cell for a
formula. Now such a cell is written with a `'` before it, and the row says so in one more column, "eusafe
guarded", written only when a file has such a row. eusafe's own import reads the column, takes the `'` off
those rows only and never shows the column as a field: a round trip gives every cell back as typed, a cell
that really began with `'` included, and an export of before reads as before. *The cost, said where the export
is made:* another manager that reads the file keeps the `'` (a password beginning with one of those letters
arrives with a `'` in front there). *Other exports:* the sealed export and the outsider's page are not read
by spreadsheets; the health and breach lists are not exported.

**7. Notes.**
- `Recover.java` reads the 24 words without showing them where there is a console (`Console.readPassword`,
  the question on the error stream), and where there is none (piped in, some IDEs) says before reading: "THEY
  WILL SHOW AS YOU TYPE".
- Sealed backups: that the pieces show their compressed sizes, and which pieces two versions share, is now
  written in "What stays weak, said now" (11 and 12). Not redesigned.
- `seal/RecordSeal.kt` (behind a developer flag, no record sealed by it exists outside tests): FIXED NOW, not
  left as a blocker. A sealed file's key is derived from the record key, the file's salt AND the file's plain
  name, so a sealed file put under another's name does not open (`docs/RECORD_SEAL.md`). It was cheap now and
  would have been a format change after shipping.
- `VaultKeys.localMac` and the per-device binding of `bridge.json`/`device.json` are the computer's this round
  (its own section); nothing of them was touched here.

**Shared files, exactly** (eusafe-core and eusafe-ui are compiled by the computer too):
- eusafe-core, behaviour: `Vault.kt` (`placeShared`, `save`/`restore`'s `openedIn`, `MovedSinceOpened`, `VAULT`,
  `moveToShare`'s `to`, `moveToVault`, `planImport`'s ids, `refresh`'s ceilings and not-ours files, `union`),
  `Entry.kt` (a next version drops `to` with `moved`), `ShareBook.kt` (`stepOne`, `said`), `Sharing.kt`
  (`ShareReader.holdsAny`), `Psl.kt` (`siteByLabels`), `Shown.kt` (`site`, `hostShown`), `Export.kt` and
  `Import.kt` (the guard and its column), `protect/Protector.kt` (ceilings), `seal/RecordSeal.kt` (the name),
  `recovery/Recover.java`; a comment only in `PhoneUnlock.kt`.
- eusafe-core, interfaces that gained a method with a default, so no implementation had to change:
  `VaultFolder.vaultSize`/`shareSize`, `LineDir.size`, `BackupStore.size` (the phone's folders and stores
  answer them; the computer's `FileFolder` and `DirStore` do; any other answers -1, "cannot say", and the file
  is then read before its length is judged).
- eusafe-core, a signature that changed: `SealedFile.output/input/seal/open` and nothing else take the file's
  name (no caller outside eusafe-core and its tests).
- eusafe-ui: `Model.kt` (`tryTypedAlone` counts first; `TRY_NOT_COUNTED`; `save`, `saveNow`, `restore` gained
  an optional `openedIn`, default null = as before; the code key's placing passes it), `VaultScreens.kt` (the
  editor and the history page pass the place), `Settings.kt` (one hint on the CSV page).
- On the computer, by these: passphrase and PIN tries are counted before judging; the editor and history
  refuse a save for an entry that moved; the lists, ceilings and CSV behave as described. Not changed, and
  named for whoever holds the computer's code: `Bridge.kt`'s saves (`model.saveNow(e.uid, …)` and the two
  saves beside the fill and the update) pass no `openedIn` yet, so a save that eubrowser asks for still lands
  wherever the id is shown; since an id is now shown in one place only, and that place is the vault's or the
  one the vault named, this is no longer the hole, but passing `e.place` there would close the last gap
  between looking and saving.

**By mutation** (a second copy with each fix taken out, the same tests run): an id's first collection by order shown
again, a save landing wherever the id is, an import taking a collection's id, the moved line without its
collection and a next version carrying the word on, a file that opens nowhere copied like any other, no
ceilings on a file, a list or a piece, every line against every other, a shared file never judged, a host
that is no name without a site, a cell written as it stands, a sealed file's key without its name, the
recovery program silent about an id in two places, a try judged whether or not its count landed: in
eusafe-core 18 of 483 fail, 16 of `SixthReaderTest`'s 17 and the two older tests that now hold the rule for
someone never added (`ShareTest`, `RecoverToolTest`), and nothing else; the seventeenth,
`aCollectionsEntryUnderAVaultIdIsRefusedAndSaid`, holds a sentence whose saying was not taken out. In
eusafe-desktop the two tests that hold the count fail (`PhoneFlowTest.withTheStorageFullATryIsNotJudgedAndThatIsSaid`, `DoorTest.aWrapThatCannotBeMadeAgainNowStillOpensAndIsMadeAgainLater`) and nothing else of the 52 in their classes. With the gate as it was before this round, `test-apk-permissions.sh` fails 39 of
its 84. Not taken out: the phone's three saves from a filling sheet and the editor's (held by a reading of
the source in `aSaveLandsWhereItsEntryWasOpenedOrNowhere`, not by pressing them), `moveToVault`'s check, the
recovery program's hidden typing (read in the source: a test has no terminal), the reordering that judges
another vault's file first.

*Proved in a clean copy of the commit:* a fresh copy of commit 38df8bf7 (this section but for these last two
paragraphs), nothing built in it before: `:eusafe-core:test` 483 tests in 61 classes, `:eusafe:testDebugUnitTest`
104 in 14, and the FULL `:eusafe-desktop:test`, 282 in 44 (5 of them pass themselves over by their own
conditions), all without a failure; eusync-core's `VaultToPhoneTest` (it reads a vault through eusafe-core), 4;
`test-apk-permissions.sh` 84 of 84; the `eusafe-fast.apk` built there judged by the three commands the install
uses: "5 permissions, every one in its list", "6 parts other apps can reach, every one in its list, guarded as
written, answering only what is written; 9 things it says of itself as a whole, each as written or safe; 1
provider(s) that grant, as written", "not debuggable"; `store/build.py` "store good"; `check-family-look.py`
"family look good". The computer's own round (commit 84d08678) landed on top of it afterwards and was proved by
its writer; the two were not run together here.

**Not done this round:** nothing was seen on an emulator or a device (no screen changed but for one hint on
the CSV page and the sentences above); `install-phone.sh`'s own path was not run again with a stand-in (its
three calls of the gate are unchanged, and were run by hand on the fresh file).

### 14.49 The computer, read a fifth time by somebody hostile: who pressed, who asks, what is kept and how old it is, 2026-12-25

A fifth fresh reader of the committed desktop app (at 301b8976) found nothing high and nothing that comes out
of a LOCKED eusafe. It found fourteen things about an eusafe that is open and put away, or about the files it
keeps in clear. Each is closed here as its class, with the places beside it. Three of them (3, 7, 12) are the
computer's side of what §14.47 closed in the shared code; nothing was written a second time.

Jim's word on the three questions of the fourth round (2026-12-25): all three stay as built. Marking eusafe's
process as one whose memory other programs of the account may not read (`prctl(PR_SET_DUMPABLE, 0)`: no
`/proc/<pid>/mem`, no debugger without the administrator) is LATER WORK, not done here: it needs a call into the
C library at the very start and a look at what it breaks (the crash handler, `jstack` for our own freeze notes),
and is written down as such in §12's list.

**1 and 2. ONE RULE FOR WHAT IS ASKED OF EUSAFE FROM OUTSIDE.** A put-away eusafe that is open stays open for
the filling, the SSH agent and the terminal command; its WINDOW coming up is something else, and may be asked
for by any program of the session. The rule, in one function (`SafeStay.askedFor`): asked for from outside while
its window was out of sight, eusafe LOCKS FIRST and comes up locked; the person's own press on the tray icon
brings it up as they left it. Every way in goes through it:

| asked by | how | since |
|---|---|---|
| eubrowser's "Open eusafe" | the bridge's `show` | 2026-12-24 |
| a second start of eusafe, `eu-open`, another family app | the family socket's `open`, `show`, `toggle-lock` | 2026-12-24 |
| the quick-find key, or any program | the family socket's `find` | 2026-12-25 |
| a program pressing "Open eusafe" in the tray's menu over the bus | dbusmenu `Event` / `EventGroup` | 2026-12-25 |

`find` used to put quick find over an open vault with no lock, and Enter copied the first login's password at
once. It locks first now when the window was out of sight (so the desktop's own key for quick find costs an
unlock on a put-away eusafe: see the questions below), and quick find's keys that GIVE (Enter, Ctrl+O/B/T, a
press on a row) are not live for the first 600 ms after it comes up (`QuickFinder.armed`, the questions'
`ASK_ARM_MS`): the end of what was being typed elsewhere copies nothing. Typing, the arrows and Esc are live at once.

THE TRAY. The menu is an object on the session bus, and any program of the session can send it a press. eu-desk's
`FamilyTray` now tells a program that wants to know WHO pressed (`Item.Action(outside = …)`): a press is the
desktop's own when its sender is the connection that holds the tray's name on the bus
(`org.kde.StatusNotifierWatcher`), or a panel program in the system's folders that draws the icons while another
holds that name (`FamilyTray.HOSTS`: plasmashell, gnome-shell, cinnamon, xfce4-panel, lxqt-panel, mate-panel,
budgie-panel, waybar; never under the home folder or /usr/local). Any other press runs what the program said for
"from outside". `StayTray` takes `onOpenOutside` and `onQuitOutside`; every other family app gives neither, and
is exactly as before (a press is a press: a test holds it). For eusafe: Open from outside goes through the rule
above; QUIT from outside (the tray's line pressed by another program, or the family socket's `quit`, which an
update of eusafe uses) still ends eusafe, because a program of the account can end the process anyway, but it is
no longer silent: one small file says how, and the next start says it once ("eusafe was ended on … from outside
its own window: by …"). The backups' switches turned over the family socket (`switch`, eumeter's "What is
recorded" page) are done as before and SAID in eusafe's window, with which went off and which on. The menu's
look is the desktop's own, untouched.
*Not closed:* a program that takes the watcher's name before the desktop does is "the tray" to every item on the
bus (no icon is then drawn by anyone, which shows); a desktop whose panel is not in the list and does not hold
the name has every press counted as from outside (eusafe then comes up locked: safe, and one unlock more).
A MADE-UP CLICK ON THE REAL ICON is the person's own press (2026-12-25, the seventh read): on X11 any program of the
session can move the pointer and press its button, the panel sees a click like any other and passes it on, and
eusafe comes up as it was left. The same program can read the screen and the keyboard there, so nothing eusafe does
about its icon would keep it out. On Wayland an ordinary program can do neither: it has no way to press a button in
another's window, and only what the desktop itself lets through can (a remote control the person agreed to, an
accessibility tool, a program that may write to the input devices).

**3. A hand-over answers three asks** (eusafe-core `Handover.MAX_ASKS`, in the shared model: §14.47). On the
computer the fourth read's probe is now a test: forty asks written into the hand-over folder get three answers,
the hand-over ends at the fourth, the rest get nothing (`HandoverFlowTest.fortyAsksOnTheComputerGetThreeAnswers`).

**4. AN ANSWER IS BOUND TO THE PROGRAM, NOT TO A STRING IT CARRIES.** The browser's token was the whole proof,
and it lies in the browser's settings where every program of the account reads it; who asked was read off `ss`
(every program connected at that moment) for a question's words only; and eubrowser sent the token to whatever
listened at eusafe's place. Now:
- `Who`: for every connection at all three doors (the browser's, the SSH agent's, the terminal command's) the
  kernel is asked which process made it (SO_PEERCRED's process number, which Java leaves out: read through the C
  library; the channel's file number by `--add-opens java.base/sun.nio.ch`, one of the launcher's checked flags),
  and that process's number, start time and file are kept for the length of the request. Number and start time
  together are one process for good; that is what a held pidfd says, without a second native call per question,
  and it is looked at again at the one moment it matters. `still()`: the same process, still running the same file.
- THE TOKEN COUNTS ONLY FROM THE PROGRAM FILE IT WAS GIVEN TO. The file is kept with each allowed browser, under
  the seal. Every verb that needs a token is refused ("not-allowed") from any other file, `status` does not say
  "paired" to it, and eusafe's window says, once per file, which program used the browser's permission.
- THE PAIRING QUESTION NAMES THE ONE PROCESS that made the connection, and the yes counts only if that process
  still runs that file when it is given: a program that asked and then became another (exec keeps the connection)
  is allowed nothing, and it is said.
- The same at the two other doors: a yes to an SSH signature or to the terminal command gives nothing when the
  asker is no longer the program the question named (and no tick is kept for it).
- EUBROWSER LOOKS AT WHO LISTENS before it sends the token or anything else (`EulockFill.sys.mjs` `listener`,
  in the layer; the engine is untouched): a connection of its own, SO_PEERCRED, `/proc/<pid>/exe`. Where eusafe
  is installed as the package, the listener must be `/opt/eusafe/bin/eusafe` (a place only an administrator
  writes); anything else is answered "stranger" inside the browser, nothing is sent, and connecting says so.
*Not closed, and why:* the same file started by something else, or with a library loaded into it by its
environment, or driven by a debugger, is that file to the kernel (the later work above narrows the last);
a connection handed from one program to another (SCM_RIGHTS) is the first one's; eubrowser's look and its
sending are two connections, so a listener that changes in between is not seen; where eusafe is not installed
under /opt (a build under the home folder) no file vouches for it and eubrowser asks as before; whoever starts
eubrowser sets its environment and with it everything it does (`EULOCK_SELFTEST_AGENT` names a test's stand-in).
Until §14.50 "that file" was only its name, which a program can arrange; what is still open since is listed there.
*At the first start after this:* a browser allowed before has no program file kept. The switches and the list
are believed once (below), but nothing is given on the token alone: eusafe says "Connect it once more", the
browser's Connect asks one question that names the program, and it keeps its token and its line in the list.

**5 and 8. WHAT IS KEPT ABOUT OTHER PROGRAMS IS BELIEVED ONLY AS THE NEWEST WRITING OF THIS COMPUTER.** The seal
of §14.35 said "eusafe wrote this once": an older `bridge.json` with its own good seal, put back, brought back a
browser the person had removed and switches they had turned off, silently. The sealed text now carries the
device and a count that goes up with every writing, and the count's last value is kept INSIDE THE VAULT
(eusafe-core `LocalSeals`: one entry of eusafe's own per device, kind "seals", never listed (it is not among `VaultState.live`), not in a CSV export, never shared or
taken from a file; docs/EUSAFE_FORMAT.md §8). A file whose count is lower than the vault's, or sealed on another
device, is not believed. And when a file is not believed, EVERY switch goes off (`BridgeSettings.OFF`): the
five that used to be kept (offer to save, the list under a box, suggestions, forms, passkeys) too, since a file
that is not eusafe's own says nothing that can be kept. It is said, in words that stay.
A file sealed by the eusafe from before the count is believed ONCE, where the vault has never counted for this
computer, and sealed anew; after that it is an old file like any other.
Finding 8 was the notice crying wolf: a browser allowed while eusafe was locked wrote the file with no seal, and
the next unlock called eusafe's own writing "changed from outside" and undid the yes. `pair` is now ASKED WITH
THE VAULT OPEN: locked, eusafe brings its unlock box ("eubrowser asks to be connected. Unlock, and eusafe asks
you about it"), waits, and asks then, so the yes is sealed as it is given; never unlocked, the browser is told
"locked" and nothing is written; with no vault on the computer yet it is told "no-vault", and eubrowser says
which of the two it is. (Chosen over "its own writes are not blamed" alone, which is also true now for
a switch turned in Settings while locked: a yes that cannot be sealed should not be kept at all.)
*Not closed:* whoever puts back BOTH an old file and the vault's own files of the same day puts back the whole
of an earlier eusafe; nothing kept on the same disk can tell that from the truth.

**6. THIS COMPUTER'S RECORD.** `device.json` is a plain file, believed as written: `breachOn: true` made eusafe
hand out the first five characters of each password's hash for the public service though the person never
switched the check on, and `lockMinutes: 1000000` meant it never locked by itself. Now (`DeviceSeal`):
how long until it locks is one of the times the page offers, whatever the file says (eusafe-core
`DeviceRecord.LOCK_CHOICES`, read by the page too: anything else is five minutes, on the phone as well); both
values are kept a second time in `device-seal.json` under the same seal and count as above (one rule for every
file this computer seals); WHETHER THE KNOWN-BREACH CHECK IS ON IS NEVER TAKEN FROM THE RECORD ALONE: off until
the vault was opened in this run, then what the seal says, and off where no seal fits; a running eusafe reads the
record through what it believes, so a file changed under it changes nothing; a change from outside is said and
put back. The person's own change in Settings is sealed at once. No test contacts the public service.
*Not sealed, and why:* the wraps of the passphrase and PIN (a changed one opens nothing) and the count of wrong
tries (whoever can write the file can copy it away and try elsewhere; a try costs the stretching, §2). A lock
time changed in Settings while eusafe is locked and then quit before the next unlock is not sealed, and the next
start says it was changed from outside and keeps the one before.

**7. A copy by selection is eusafe's own copy, on the computer too** (eusafe-ui `OwnClipboard.kt`, §14.47). Each
of the four windows (eusafe, quick find, the unlock box, a question) stands inside `ownText`: Ctrl+C on a
selection goes through the model's copy, so it carries the mark clipboard histories look for
(`x-kde-passwordManagerHint`), is cleared at the person's time and at the lock and at quit, and is said. A
dialog inside a window is a layer of its own in Compose and got the system's clipboard afresh on the computer as
on the phone: every dialog is eusafe-ui's `AlertDialog`, which says it again (a test asks a dialog's clipboard).
The X11 "primary" selection (what a middle click pastes) was looked at: Compose's desktop text never writes it
(no call to the system selection in the Compose and Skiko jars this is built with), so there is nothing to clear.

**9. One question at a time.** Questions were drawn one over the other, each armed when first drawn: answering
the one on top uncovered the next already live, under the same click or Enter. Only the one in front is drawn
(`LockModel.frontAsk`, a fixed order), and it is armed from the moment it comes to the front.

**10. `eusafe --get -` reads the entry's name from standard input.** While the command waits for the answer, what
it was started with can be read by every account of the computer (`ps`): given with `-`, the name is not among
it. Settings › Terminal shows the form and says why.

**11. The SSH tick says what it covers** ("Don't ask again for this key from this program in this terminal,
until eusafe locks. Covers everything in that terminal …"), and is never offered when the asker is ssh's own
server (`sshd`, `sshd-session`: a forwarded agent, where whoever is at the far end is not this person's program).

**12. What a page hands over to be saved is cleaned and bounded.** `save`, `keep` and `check` put the user name
and title through eusafe-core's one cleaner (`Shown.kept`, by code points) cut at 256, and refuse a password over
4096 ("too-long"); `formSave` and `passkeyCreate` go through the same cleaner in eusafe-core since §14.47. A
password is kept exactly as typed.

**13. What a yes leaves in memory ends with the lock.** The yes to a card's code for a site (it stood its half
hour through a lock), the cards already given and the passwords suggested and not yet used are cleared when
eusafe locks (`Bridge.atLock`). With the count of entries given since the unlock and the SSH ticks, which
always ended there, that is every remembered yes there is; the others are per question.

**14. Three small ones.** The backups' switches over the family socket are said (above). What a restore writes
is the owner's alone: the folder, every folder in it and every file are made 0700 / 0600 before anything is
written (they were made as the account's umask has it). A crash writes no report: with
`-XX:+SuppressFatalErrorMessage` among the checked flags a Java that dies of a fault writes no `hs_err` file
(registers, stack, the memory around them, the environment) anywhere, and no core since §14.35; what a crash
still leaves is its exit code, and whatever the desktop's own crash collector does with a program it sees die
(Ubuntu's apport is not started for a process whose core limit is zero).

**Travel's loose end.** "eusync hasn't said yet" at the return from a trip is a wait a person can meet (eusync
busy with the record, slow, or only just started). The words now say what it is: "eusafe is still waiting on
eusync … Nothing was changed … Trying again is safe: let eusync finish, then press this again." (the same in the
sibling a person meets when eusync knows of the vault and has not brought it yet: "… hasn't reached this
computer yet: eusafe is still waiting on eusync. Nothing was changed. Trying again is safe …"). The one red run
of the fourth round was found: eusync on the computer stamped the end of a vault pass with the clock's
millisecond, eusafe tells a new pass by a LATER time, and two passes that ended in one millisecond read as "not
said yet" until eusafe gave up. eusync-desktop now stamps each pass later than the one before (as the phone's
stand-in in the tests already did). The test presses with eusync at rest and waits by what eusafe says, and a
new one makes the wait happen on purpose (an eusync slower than eusafe waits), reads the words, presses again
and gets the vault back.

**Proof (2026-12-25).** In a clean copy of the commit before this one (the sixth read's, §14.48) with these
lines on it: `:eusafe-core:test :eu-desk:test :eusafe-desktop:test :eusafe:testDebugUnitTest`, 1046 tests, 0
failed, 5 skipped (the five that were skipped before), and the other tray apps (euweather, eusync, eumessages)
compile. Thirty-one fixes were each taken out and the tests run again (on the same lines one eusafe commit
earlier, before §14.48 landed; 1028 tests passed there): every one was caught by a test that names it
(the tray's "who pressed", `find` through the one rule, quick find's armed keys, the token bound to its program,
the asker that became another, the count in the seal, all switches off, the believed-once older seal, pairing
with the vault open, the three parts of device.json's seal, the lock clamp, what ends at lock, the cleaner on
what a page hands over, one question in front, the name on standard input, the secret door's and the SSH
agent's "still the same program", no tick for sshd, eusafe's own copy in windows and dialogs, the restore's
folder, the crash report, the Travel words, forty asks, and the three rules of the count's entry). The one
change no test can hold is eusync's later stamp (two passes in one millisecond cannot be made on purpose).
eubrowser's own test on a copy of the engine: 152 checks pass, and with the look at who listens taken out one
fails. The package: `checkPackedJava` passes for all fourteen desktop apps, `checkPackedFlags` reads the four flags in
the packed launcher, and the `closes` play
(eushell/tests/closes.py, 76 checks) passes on the packages of eusafe and eumessages; it gained one check, an
older file of eusafe's own put back with the terminal command on is not believed by the installed program, and
it now takes the made-up home new before the terminal command's question, since the home it had been using has
rightly counted past the file that test sealed. Never tried: a real window on Jim's session, the real session
bus or tray, a real eubrowser against an installed eusafe, his devices.

### 14.50 The computer, after the seventh read: a program is its file and not its name, "never sealed" is the vault's word, what holds while nothing can be counted, 2026-12-25

A seventh fresh reader went at what §14.49 had just built (its findings 4 and 7 and four notes are the computer's;
the others are in their own sections). It found no way past a lock. It found that "which program" could be answered
with a borrowed name, and proved it at the kernel; and that a deleted file passed for "never sealed".

**4. WHICH PROGRAM IS ASKED BY ITS FILE.** Three places read `/proc/<pid>/exe` as a link and compared the text:
eusafe's doors (`Who`), the tray's "who pressed" (`FamilyTray`), eubrowser's look at who listens. The kernel writes
that text from the mounts the process itself lives in, and a program of the account may make mounts of its own with
no administrator (`unshare -Urm`): it binds itself over `/opt/eubrowser/…`, starts that path, and is read as it. One
place answers now, eu-desk's `FamilyProgram`, for the first two; the browser's layer asks the same in its own language
(`EulockFill.sys.mjs` `listener`, through the engine's ctypes: `statx` and `readlink`). Three things must agree:

| asked of the kernel | why the trick does not reach it |
|---|---|
| device and inode of what the process runs (`stat` of `/proc/<pid>/exe`) against device and inode of the file at the expected place | `stat` does not walk the link's text: the kernel goes straight to the file the process was started from. The expected place is walked in eusafe's OWN mounts, which the other program cannot change. Bound over in there, it is compared with the real file out here |
| its mount and user namespace against eusafe's own (`/proc/<pid>/ns/mnt`, `ns/user`), read last | the numbers are the kernel's and eusafe's own are in use as long as eusafe runs; a program that left these namespaces cannot come back into them. Needed beside the inode: inside a user namespace of its own a program is its own administrator and may even tell the kernel that it runs another file (`prctl(PR_SET_MM_EXE_FILE)`, the real one) |
| its start time, before and after | the number of a process that ended can go to another |

And it is asked AGAIN WHEN THE ANSWER LEAVES: a request can stand two minutes while the person is asked, and every
answer of the browser's door that needs a token goes out only if whoever asked is still that process running that file.

*Flatpak, Snap, containers.* They live in namespaces of their own by design, so eusafe cannot tell what they are. They
are refused at all three doors, in words: "a program in a sandbox or container of its own, called … in there". A
browser installed as a Flatpak or a (strict) Snap cannot be connected; eubrowser is ours and is not packed so. `ssh`
inside a container that was handed eusafe's agent socket gets no keys. In a question's "started by" lines a program
from elsewhere is named as that too.
*A browser updated while it runs* no longer is the file at its place. It is given nothing, as before; eusafe now says
that it was updated and is to be started again, and no longer calls it another program.

**7. "NEVER SEALED" IS WHAT THE VAULT SAYS.** `device-seal.json` deleted was read as "nothing was ever sealed here", and
a lock time of an hour written into `device.json` was believed without a word. Now it is the vault's count that says so
(0), and nothing about the file. Where no seal fits, the lock time is the shorter of what the file says and a new
device's five minutes, the check is off, and it is said.
*A file from before the count* is believed once per VAULT: where any computer of the vault has ever counted
(`LocalSeals.ever`), it is an old file. It was once per device, and a computer set up again from the 24 words is a new
device. (Someone with eusafe on two computers from before the count switches the second one's fillings on again by hand.)
*A trip.* Travel takes everything off the device but the chosen entries, and with it eusafe's own count, so on a trip
every older file passed. The count goes along now (`LocalSeals.carry`): numbers for this device's files, nothing else.

*WHILE THE VAULT CANNOT BE WRITTEN* (a vault of a newer eusafe is only read; a disk that refuses) no count can rise.
Until now the file was sealed and written all the same, so every file of that time, older or newer, passed. Now the
file on disk never runs ahead of the vault: it stays the one the vault last counted, and only that one is believed.
What becomes of a change then:
- one that lets LESS in (a switch off, a browser taken away, a shorter lock time) holds at once, for this run, and
  eusafe says that the next start has it as it was before;
- one that lets MORE in (a switch on, a new browser, a longer lock time, the known-breach check) is not made, and said.
  A browser that asks to be connected is told so without a question.
Why refused rather than everything off: everything off at every start of such an eusafe would come from nothing the
person or anyone else did, and would teach them to switch things on without looking, which is what the notice is
there to prevent. Refusing costs them one new switch until eusafe is updated.

**Every save says where its entry was.** The bridge's one save of an entry it had read ("Offer it there from now on")
passes the entry's place, so an entry that moved while the question stood is not written into another collection or
into the vault under a hidden id; a test reads the sources for a save of the doors' without it.

**What keeps eusafe open.** Looked at whole: a fill counts as use for one hour at most after the last touch of eusafe
itself (`FILL_KEEPS_MS`), and nothing else that can be asked from outside counts at all. A test now asks everything,
every minute, for as long as it takes: locked after the hour and the lock time. (This section said for a day that a page
moving under a resting pointer counted as use. It does not: taken out, the mend for it changed nothing, Compose drops such
an event by itself; the mend is out again.) The computer's own idle time counts as before (§14.16): someone at work in another program is there.

**Read, and nothing found.** *Notifications:* eusafe raises one ("eusafe is waiting for you"), with fixed words that
name no entry, site or asker. Pressed, or its press made up by another program on the bus, it brings forward a window
that is on the screen already, and shows none that is put away. *Drag and drop:* nothing of eusafe's can be dragged out
of its window. No page starts a drag, and Compose's text fields and selections start none on the computer (looked up in
the library this is built with; a test holds both), so there is no copy in another program to mark or to clear.

*Not closed:*
- the right file with something loaded into it (LD_PRELOAD), driven by a debugger, or started for someone else's ends
  is that file (as §14.49 says); every other way below asks for no more than this one does;
- a program that connects, hands the connection to a second process of its own and THEN becomes the browser itself is
  the browser to the kernel, which names the process that made the connection; the second one reads the answer;
- a program can share its memory with a helper in a user namespace, and the helper may there change the file the kernel
  holds for both to the real one. Read in the kernel's rules, not tried;
- eubrowser from a build under the home folder is a file any program of the account can replace: the path is then the
  only thing vouched for. The same for whatever else a person allows from there;
- eubrowser's look at who listens and its sending are two connections (§14.49): a socket that changes hands in between
  is not seen;
- THE REAL EUSAFE, STARTED WITH ANOTHER HOME (the ninth read's finding 4, 2026-12-26; read, not tried): a program of the account can
  take eusafe's socket away and start eusafe's own program with folders of its own, on a vault it knows. The file is the right
  one and lives here, so eubrowser asks it, and the token and the next password a person says yes to saving go into that vault;
- a program in a sandbox the person does want connected cannot be.
A proof only eusafe could give was thought through for the browser's side (the open vault signs what the browser makes
up; the browser holds the public half from the pairing). It would close these two, and only while the vault is
open. It was not built: whoever can stand between the two can as well change the browser's own settings or start it with
something loaded into it, so the person would gain a promise and little else.

**Proof (2026-12-25).** In a clean copy of this commit's files: `:eu-desk:test :eusafe-core:test :eusafe-desktop:test
:eusafe:testDebugUnitTest`, 1065 tests, 0 failed, 5 skipped (the five that run only when asked for), and the other tray
apps compile. The reader's trick is played for real in the tests, on programs they start themselves: at the browser's
door, ssh's, the terminal's, the tray (a stand-in bus) and in eubrowser's engine; none of it was skipped here, and a
computer that does not allow it says so. Three runs of eubrowser's real engine against a real eusafe pass (filling,
passkeys, the breach question on a stand-in): they had not been able to since §14.49, their browser being allowed with no
program file; the test is mended. eubrowser's own test: 156 checks; with its look taken back to the name alone, the program
under the borrowed name was handed the pairing token. Every fix but one was taken out once and
caught by a test that names it (thirty in all, the browser layer's three among them); the one that was not caught turned out
to mend nothing and is out again (above). The `closes` play passes on the packages of eusafe and eumessages, 76 checks.
Never tried: a real window on Jim's session, the real session bus or tray, an installed eubrowser against an installed
eusafe, a Flatpak or Snap browser, his devices.
### 14.51 The heart and the phone, read a seventh time by somebody hostile: entries hidden and how they are said, rubbish by two more ways, the last way in on a full device, a file from another manager, 2026-12-25

A seventh fresh reader went over the round of §14.48 and §14.49 from the side. It lost no honest data to the
(place, id) rule. Of its ten findings the ones in the core and on the phone's screens are closed here, each as its
class (its 2, 3, 5, 8, 9 and what of its 10 is the core's); eusync's carry and the computer's doors have their own.
Every probe is a kept test (`SeventhReaderTest` in eusafe-core, `PhoneFlowTest` in eusafe-desktop).
NOTHING A VAULT HOLDS IS REWRITTEN BY AN UPGRADE, but for one thing said in 2: more than a thousand lines of this
vault's key that open with nothing are taken out of this device's own copy.

**1. Hidden entries are news of their own** (the reader's 2, medium). Someone removed from a collection who owns
another the person joined could hide a whole collection by writing its ids into theirs; it was said as four hundred
long sentences under "Some lines couldn't be read. Everything else is here", which another task on home could hide.
- `VaultState.hidden`: ONE SENTENCE FOR EACH PAIR OF COLLECTIONS WITH THE COUNT ("400 entries are hidden because
  “Household” and “Flat” both claim them."), what it means one press under it, and beside it "Leave “Flat”…", which
  says what leaving does before it does it and is asked in place. It is never among `problems`.
- It stands on home above the one next task and whatever that is, on the lists, in Settings › Recovery ("Entries
  that are not shown"), on the page of either collection, and on the phone's sheets that fill and that save (where a
  hidden login looks like one eusafe never had). Recovery says "Everything else in the vault is shown" only when it is.
- A collection the person made is never offered for leaving: "Who is in “…”" is.
- Entries hidden because the person's OWN VAULT holds the ids (an export brought in, then the collection joined) are
  said in Recovery and on the collection's page, not on home: nothing of theirs is out of sight.
- *The password change after a removal* is refused while the entry is hidden, and the refusal now names the two
  collections and says that the front page tells which to leave. A save, delete or mark of a hidden id that names no
  place is refused as well (it made an entry of the vault that stood in front of both).

*Should the claimant lose, at scale?* It was asked whether a collection that claims many ids of another should be the
one hidden. It cannot be built safely: THE TWO ARE ALIKE. Each holds the ids; which came second is said only in
lines their own writers wrote, with times they chose, and a rule that hides "the claimant" hides the honest one as
soon as the claimant writes as if it had been first, and then the stand-in is what is shown (§14.48's finding 1 come
back). What can be told apart, and was not, is WHERE THIS PERSON WROTE: a version of the entry signed by the reader's
own key. Nobody can make one, and the signature is over the collection's id, so it cannot be carried into another.
So of two claimants the vault's own word "to" decides first, and where there is none, the one collection in which
this person signed a version. That gives back every entry the person moved there with a RELEASED build (its move
signed it) and every one they ever changed. The honest cases tried: released builds' lines, exports brought back in,
conflict copies, two devices apart: none is changed by it.
*What stays:* an entry only OTHER members made and this person never changed is still hidden with its claimant, neither
shown, until one is left. And a member of both collections who has the person edit an entry of theirs first, and only
then writes that id into the other, has the other's hidden (its own making) with the claim said.

*Beside it, found while closing it:* ending a collection of one's own ("Stop sharing") took its entries back BY ID, and
would have moved another collection's entry out of ITS collection where a member had written a shadow of it. By place now.

**2. Rubbish, two more ways round** (the reader's 3, availability). A file of "EL2 …" lines was never judged, so it
was copied to every device, read at each look and put back when taken away; and the folder's copy of this device's
OWN file was taken in whole, rubbish and all, for good. *The class: what a file in the folder gives is the lines that
OPEN.* `LineTake` reads every file of the folder line by line and never holds one whole; every line that opens is
taken, and the ceilings (32 MB, 100,000 lines) count only what does not.
- a later format counts only with a header that says so (`vault/`), or the collection's own signed key line
  (`shared/`); such a file alone is left, not put back, and said in words of its own ("update this one"), since it may
  be a newer eusafe's whose header has not arrived. What this device already holds of such lines it keeps;
- of the folder's copy of this device's own file only lines that open are taken, and the folder's copy is then put
  right; in a collection, where a key may still be on its way, more than a thousand lines that cannot be judged are
  neither taken nor written over, and it is said which file to delete;
- of another device's file with more than a thousand lines that do not open, none of those is taken (they were
  copied with it up to the ceiling: "what stays" of §14.48, now closed). A few are carried and said as ever;
- this device's copy of a file that an earlier eusafe filled so is let go of those lines;
- THE HONEST CASE (the reader's 10): a device's own file past 100,000 lines or 32 MB, after large imports, was
  silently no longer read by the others. Nothing has to be compacted: lines that open have no ceiling, and the others
  read it to its end. In a collection a long file is read in as many goes as it takes;
- memory running out while a folder is looked at is "the folder can't be reached: there is more in it than this device
  has memory for", and what is on this device opens; anywhere else in the model it is said and eusafe goes on.
*What stays:* the number of files is not bounded, nor how often one real line is copied into more of them; each costs
a look. Whoever holds the folder can still make every eusafe read-only with a header of a larger format, or with no
header and one line of a later format (EUSAFE_FORMAT §13).

**3. The last way in on a device with no space left** (the reader's 5). The 24 words are judged without a write: 256
random bits need no count of tries. The count is taken off and the words marked as kept afterwards, where that can be
written. The same for "go on with my 24 words" (opens, and says the choice could not be kept) and for the words with a
new PIN or passphrase (opens, and says the new one was NOT set). The computer's passphrase page is the same code. So on
a full device: a PIN or passphrase is not judged (§14.48, 2), a fingerprint opens, AND THE WORDS OPEN.

**4. A shadow and the person's own history** (the reader's 8). The vault's "moved" line speaks of one collection: the
one it names, or, in a released build's line, the one in which this person signed the entry. An entry under the same
id in any other collection is given none of the history, does not keep the old entry out of Deleted, and taking it
into the vault makes a new entry instead of writing into the person's own.

**5. A file from another manager** (the reader's 9).
- what an unknown column, line or item part brings comes in HIDDEN (dots until Show, never searched): card numbers and
  codes of a column eusafe does not know were in the open unless the column's name sounded like a secret. Which columns
  is said. A column named as a field of the row's own kind is shown as the kind shows it;
- a value its source kept hidden is never loosened: not by the kind's table when it is saved, not in a list's line, nor
  in the name an entry is given; the entry's page and its editor show dots;
- an address is split on spaces only. Bitwarden's CSV runs a login's addresses together with commas: the first is the
  address, the rest is kept in a field, "Further addresses", and said (its .json keeps them apart and is read so);
- an address Bitwarden was told never to match is kept as a field, not as an address the login is offered at;
- a row with more cells than the file has columns keeps them in hidden fields ("Cell 5") and is named in a warning: an
  unquoted comma in a password does that;
- the same file brought in again is still the same file, though it now comes in hidden and split otherwise: nothing is
  written over what the person changed since. So what an earlier eusafe brought in openly stays as it is until edited;
- `inEveryManagersFixtureNothingSecretLandsInTheOpen` holds a written list of every field of every fixture that is
  shown, and searches for every secret in them.

**6. Of its notes.** `SshKeys.Key.wipe` now clears the private half of RSA, ECDSA and Ed25519 keys: a key holds bytes, and
Java's own key object, which cannot be cleared, is made for each signature and let go with it. What passes through
Java's memory during a signature is not eusafe's to clear and may lie there until Java reuses it. `docs/RECORD_SEAL.md`
§2 says what a conflict copy or a name written another way does to a sealed record file, and how it is opened.

**Shared files, exactly.** eusafe-core: `LineTake.kt` (new), `Vault.kt` (`refresh`, `mergedOwn`, `clearRubbish`, `placeShared`,
`HiddenEntries`, `VaultState.hidden`/`hiddenNews`/`movedInto`, `save`'s refusal for a hidden id, `delete`/`undelete`'s `openedIn`,
`stopSharing`, `travel`'s look at the folder, `planImport`'s comparison, `Layout.idsIn`), `ShareBook.kt` (`readFrom`,
`stepOne`, `put`, `said`), `Sharing.kt` (`ShareReader.holds`, `ShareView.byMe`), `CarryFolder.kt` (`LineDir.open`), `Import.kt`,
`ImportFormats.kt`, `Kinds.kt` (`finished`, `withField`, `isHidden`, `rowLine`), `Made.kt` and `Forms.kt` (every save says its
place), `SshKeys.kt`. `VaultFolder` gained `openVault` and `openShare` with defaults. eusafe-ui: `Model.kt`,
`ShareScreens.kt` (`HiddenAsk`), `VaultScreens.kt`, `KindScreens.kt`, `Settings.kt`.
*Behaviour that changes on the computer by these:* all of the above; an SSH key no longer signs after `wipe`.

**Seen on the emulator** (offline, proved first; a debug build; a made-up vault of Ada's with Ben's collection hiding 40 of
her entries and standing in for one she had moved). eusafe's window cannot be pictured, so this was read from the screen's
own tree. Home shows both sentences above the next task, the one where neither is shown first (it stood second until the
walk), with "Leave “Flat evening”…", "Who is in “Household”" and "What this means"; leaving is asked in place, with
"Stay in it" as the button. The fill sheet over a made-up page in Chrome shows the same two; left from there, the 40
were back at once and found by their names. THE STORAGE FILLED TO THE LAST BYTE (a filler kept at it, since Android makes
room by itself; eusafe's own user could write 0 of 8 192 bytes): after one wrong PIN the right one is "not judged",
the 24 words open the vault, and the record on disk still says one wrong try.

**By mutation** (a second copy with the fixes taken out, the same tests run): the hidden ones a sentence each, no hand of the
person's looked for, a save to a hidden id let through, any collection taken for the "moved" line's, a collection ended
by ids, a later format's word believed, rubbish carried along whatever its number, the honest lines counted against the
ceiling, memory running out not caught, an unknown column shown, a hidden value loosened, an address cut at a comma,
"never" and the extra cells lost, a file compared with how it is shown, a wiped key left as it was, the words waiting for
a write. In eusafe-core 19 of 504 fail: 16 of `SeventhReaderTest`'s 19, two of `SixthReaderTest` and the one of `ShareTest`
that now hold the new rules, and nothing else. Of the other three, one passed because it looked too little
(`endingACollectionNeverMovesAnotherCollectionsEntry`: the entry stayed where it was, but as a deleted one); it looks now,
and fails alone with its fix alone taken out. Two hold what was not taken out (where a vault's own id is said, and what
`docs/RECORD_SEAL.md` says of a copy). In eusafe-desktop's `PhoneFlowTest` the one test of the full device fails, of 26.
Not taken out: that no folder file is read whole in a collection, `clearRubbish`'s sparing of other phrases' lines, the
fill sheets' card (seen on the emulator).

*Proved in a clean copy of the commit* (a3668d2a as it stood on 3e45058b; put on main over one change to
eureferences only), nothing built in it before: `:eusafe-core:test` 505 tests in 63 classes, `:eusafe:testDebugUnitTest` 104 in 14, the FULL
`:eusafe-desktop:test` 319 in 46 (5 of them pass themselves over by their own conditions), eusync-core's `VaultToPhoneTest`
4, all without a failure; the `eusafe-fast.apk` built there judged by the three commands the install uses: "5 permissions,
every one in its list", "6 parts other apps can reach, every one in its list, guarded as written", "not debuggable";
"store good", "family look good".

**Never tried:** a real phone, a vault written by a released build's own file, a folder a real sync service carries, a
collection between two real people, a file of a real manager's (the fixtures are set down by hand from what each
publishes), a memory that really runs out (a stand-in throws it), the cards on a computer's window (the same code as the
phone's; not looked at there).

### 14.52 Quitting eusafe never waits for an unlock, 2026-12-25

Jim, of the released computer eusafe (which has no tray icon yet): "eusafe cant be properly closed without unlocking
currently- should be able to close it without unlocking those arent tied togheter". Its only Quit stood in Settings,
behind the unlock, and there only while filling was switched on. The tray's Quit (§14.35) works while locked, but a
desktop may show no tray, and the window itself still had none.

- **"Quit eusafe" stands under every page that can be there before an unlock**, in sight without scrolling (eusafe-ui
  `WithQuit`): the first page, choosing a passphrase, the recovery words of a first set-up, bringing a vault here, the
  offer of an easier way in, the locked page with either way in, a damaged record, and the empty page while a folder does
  not answer. The small unlock box and a question's own window have it too. Quick find never shows a lock of its own
  (locked, the window's page or the box comes up instead). In an open eusafe it is in Settings, whatever is switched on.
- **Ctrl+Q in every window**, locked or not. All of them, the tray, the window's close where no tray shows and the family's
  socket are ONE Quit (`Quitting`), and none asks anything of the vault: ending eusafe locks it.
- **What is half typed** is asked about only where leaving the page already asked ("Bring eusafe here", with words or a
  passphrase typed): the same words, and then eusafe ends. An editor in an open vault is sealed and put back at the next
  unlock, as at every lock.
- **What is being written is written first.** eusafe locks at once, and a save, an import or a browser's login that was
  under way or in line is waited for, ten seconds at most, with the locked page saying so.
- **Nothing holds it up for ever.** What is left to do (the copied secret off the clipboard, the keys wiped, the doors
  closed) has two and a half seconds; then the windows go, and a program still
  there three seconds later leaves by the family's sure end (eu-desk `EndSure`). So it works while an unlock is being worked out and while a backup folder on a
  drive that went away does not answer.

The phone has no Quit: Android ends its apps itself.

**Proof (2026-12-26).** In a clean copy: `:eusafe-desktop:test` 334 tests, 0 failed, 6 skipped (run only when asked for);
`:eusafe:testDebugUnitTest` 104, 0 failed. `QuitTest` presses the line on every page named above and finds eusafe, the page
and the vault as they were; quits while a passphrase is worked out, while a folder does not answer, and right after two
saves on a slow disk, both there at the next start with the editor's text. The `closes` play on the packages (82 checks, six
of them new): a mouse's click on the line and real Ctrl+Q keys, with no tray, with no vault, locked, right after the
passphrase was entered, and in the small box; no process is left. Eight parts taken out one by one, each caught by a test
that fails. Never tried: Jim's own desktop.

### 14.53 The first unlock after the update: one question, and all is as it was, 2026-12-26

An eighth reader took the released package of 2026-12-25 itself through the update. Nothing of a vault is lost or
hidden. But what the released eusafe kept beside the vault carries nothing that vouches for it, so this eusafe believes
none of it (§14.35, §14.49; meant), and what followed was not good enough:

- the notice said eubrowser would ask again by itself. It did not: with the filling off and an old token kept, eubrowser
  took it for the person's own choice and kept still at every box;
- connected by hand, the browser was allowed and everything under the filling stayed off: no list under a box, no offer
  to save, while eubrowser said "Click a login box to fill it";
- of two notices at one unlock the second took the first one's place, unseen.

**Now eusafe asks once, in a window of its own, with the vault open: "Switch these on again?"** (`BeforeUpdate`). What
the old files say is set aside, off, and shown whole, each switch in Settings' words, with the program that would be let
fill. "Switch them on" (armed like every question, `ASK_ARM_MS`) brings all of it back: the filling with its choices, the
browser's permission, the SSH agent with its start at login, the terminal command, the known-breach check, "closing
locks it". The lock time is simply as it was. "Leave them off" is final. Not answered (locked, the window closed), it is
asked at the next unlock.

*Why this is safe.* A program of the account could have written that file. It gains what a program gains by asking: a
question the person reads, with nothing on until they press. The old token is bound to eubrowser's own program file,
as it runs from where its launcher starts it (`~/.local/share/eubrowser/firefox/firefox-bin`; the `firefox` beside it only
starts that one), so a token somebody else put into the file
counts for nobody but eubrowser. The question exists only where the vault has never counted for this device, and the
vault notes that it was answered (`LocalSeals`, "before-update"): a file put there later proposes nothing. Where no
eubrowser is found, no permission is given and eubrowser asks to connect itself. A file that is not believed LATER (an
older copy, a change from outside) is never proposed: all off, and said, as before.

*eubrowser tells the truth in every state.* eusafe says when it switched the filling off itself ("asks" in `status`): the
browser then says so as the person comes to it, and offers to connect at the first login box; where the PERSON switched it
off it keeps still, as before. Its Connect waits for eusafe's one question if that stands, so there is one yes and not two.
What it says once connected goes by eusafe's switches as they stand. A yes to a browser, or the switch in Settings, after
everything was put off gives a new eusafe's own choices.

*Notices wait their turn* (`LockModel.fail`): the one on the page stays, the next comes when it has gone, and a passing
word no longer wipes one that stays.

**Proof (2026-12-26).** `:eusafe-desktop:test` 327 tests, 0 failed, 6 skipped (run only when asked for);
`:eusafe:testDebugUnitTest` 104, 0 failed; `closes` passes on the packages; eubrowser's own test passes with eight new checks.
And the update itself, `EubrowserEndToEndTest.afterTheUpdateOneYesAndTheRealBrowserGoesOnAsBefore`: the released package's own
jars, run as they are on a made-up home, write the files; this eusafe opens them, asks, gets one yes; and eubrowser's real
engine, with the token it had, fills, offers to save, suggests and fills cards. Its first run failed and was right to: the
yes had bound the permission to the engine's `firefox`, which only starts `firefox-bin`, so eubrowser was given nothing. Taken out one by one,
each of the ten parts of this section is caught by a test that fails. Never tried: a real
window, or Jim's computer.

### 14.54 The heart and the phone, read an eighth time by somebody hostile: news that could be forged, rubbish a little at a time, beside the released eusafe, a code link that stayed, 2026-12-26

An eighth fresh reader put the released build of 25 December and this one side by side: 17 395 versions over 240
mixed runs of four devices, none lost, both showing the same lists. Its findings 1, 3, 4 and 5 are closed here, each as
its class; 2 and 6 are the computer's (§14.53). Kept as `EighthReaderTest` in eusafe-core and on the phone.

**The phone, updated** (walked first; the emulator, offline proved twice). The released `eusafe-2026-12-25.apk` as signed,
a vault written by the released core (315 entries of every kind, a kept file, passkeys, an SSH key, two collections)
opened from a folder with a PIN and a finger, filling and passkeys switched on; then this build, built as a release
and signed the family's way, over it. Every page said the same counts and settings, the folder was byte for byte the
same, finger, PIN and words opened, a passkey written by the released core signed, a new one was kept beside it, filling
worked (the released build's own fill after an unlock did not land on that Android). What it found is in 5.

**1. News that could be forged** (medium). A collection's name is its owner's to change. A claimant that took the
real one's name read exactly like it, in the sentence and on both "Leave" buttons; the real one left, its stand-in was
shown, filled and saved to with nothing hidden any more. *Two classes.*
- *A collection is told from another by what its owner cannot write:* who made it, by THIS person's own name for them
  ("made by Ben"; "somebody not among your people" where they are none), and since when this person is in it. Both stand
  under every such sentence, and who made it on every button, so no two buttons read alike. "Look at what each holds"
  shows the name, user, site, writer and date under each, and whether the passwords are the same, before anything is left.
- *What comes out of a contest is shown and not trusted.* An entry that a collection the person LEFT holds too is `unsure`
  until their own hand (the "moved" line, a version they signed) or their word is on it: it stands in the lists and is
  never offered at a login box or form, never saved to, never taken into the vault. One card says so with "They are right"
  and "Join … again". The word (`VaultSession.vouch`) is one press for the whole pair, is kept in the vault's own record of
  the collection that is not right (a field, "Under"), holds on every device and for what is claimed later, and is taken
  back by saying the opposite. A collection only OFFERED to the person can put nothing in doubt.
- *What stays:* someone whose collection the person once left can put entries of another in doubt that only its other
  members wrote; they stay in sight and one press ends it.

**3. Rubbish a little at a time** (medium, availability). Up to a thousand lines that open with nothing came along with each
file, at each look, and one real line copied into any number of files made each of them worth copying. *The class: a
file gives the lines that open, and NOTHING ELSE, however little.*
- what does not open stays where it is and is said from there ("….eulock: 3 lines damaged or cut off"), no longer
  copied to be counted here; the same in a collection, where a line under a key that has not come is taken the day it comes;
- lines of a later eusafe beside a collection's own, in a member's file, are not copied either; while they stand where the
  collection is carried it is read on this device and not written, and that is said;
- a file new here whose every line is held already (a sync tool's copy, or a planted one) is read and not copied;
- another phrase's lines and a later format's are never taken into this device's own file. While few they are left standing
  in the folder's copy of it, and once gone from there they are not written back;
- put back, where another device's file is gone: only what opens, and only if the folder has some of it nowhere else;
- the ceilings hold for THE WHOLE FOLDER together, with a thousand lines for each file whatever the others took;
- the good files go first (this device's own, those it holds, those named as devices name theirs), and a file that cannot
  be read is passed over and said, where it stopped the look and with it this device's own saves;
- what an earlier eusafe took into its copy of another device's file is let go.
*What stays:* the number of files is not bounded, and each costs a look, once per content and opening.

**4. Beside the released eusafe** (low). A computer's count of its sealed files was an entry of a kind the released build
does not know, so it showed it in the lists of the person's phone. It is written under the breach check's kind now,
which that build hides everywhere, and is told by its id. And the released build carries the word "to" of a moved entry
into its own next move of it, where it named the wrong collection: the word names the move it belongs to now,
`"<collection>:<moved id>"`, and beside any other id it says nothing.

**5. The phone.** A page whose host is no name of the web ("localhost", a router's single name) was named `the app "(no
name)"`; it is named as the page it is (`Shown.page`, for showing only: nothing is matched or saved by it), and the save
sheet says why nothing can be kept there. A login the released build saved for an APP asks at every fill, because the
line does not say who signed the app: the card now says what ends that (sign in once by hand and let eusafe save it).
*Found on the walk: A CODE LINK THAT STAYED.* An `otpauth://` link that started eusafe became what Android keeps of
eusafe's place among the recent apps: the key stood in Android's own record, and was offered again after "Don't take it"
whenever eusafe was opened from there with its process gone. Links come in through a screen of their own now
(`CodeActivity`): nothing on it, never among the recent apps, removed as it ends; the link goes on in memory alone.
(So the built app has seven parts others can reach, and `eusafe/exported.allow` names the new one.)

**The code link's door, for whoever attacks it next** (`CodeActivity`, `CodeDoor`, both in `MainActivity.kt`; `LockModel.offerCode`).
- *Why it is none of the six that were there.* Five of the six are open only to who holds a permission of Android's or the
  family's own (filling, the tile, passkeys, the family door, the timetable): a scanner or a browser holds none of them. The
  sixth is `MainActivity`, which took these links until now: Android keeps what STARTED a screen in its record of the
  recent apps, nothing an app does later takes it out, and `MainActivity` cannot be left out of the recent apps without
  eusafe itself going from there. So the link needs a screen that is never in that record. It is a way in MOVED, not added:
  `MainActivity` answers no link any more, and one sent to it by name is not read. NOR KEPT (found on the walk, 2026-12-27): asked for by
  name with "tell me the answer", Android built a second `MainActivity` in the asking app's task, and its record held the link, key and all. A
  start of `MainActivity` that carries anything but what a launcher or eusafe's shortcuts say (`MainDoor`), or that lands in another's task, ends
  before it touches the vault and is started anew, clean, in a task of eusafe's own.
  *Said here more than was true, found by the tenth read and mended on 2026-12-27:* the SECOND such start within five seconds went on in the
  stranger's task, eusafe's real screen with the finger asked for, where that app may lay a see-through screen over it. Now none ever goes on there:
  the first is answered by a clean start, those that follow within five seconds end and start nothing. And a link sent by name to a `MainActivity` that
  was already running was not looked at (`onNewIntent`), so by Android's rules its task carried it; a clean start follows such a one at once.
- *What it takes.* A VIEW of exactly `otpauth:`, 1 to 2,000 characters, not from Android's own record. An app that names the
  screen outright is held to no filter, so the screen checks for itself (`CodeDoor.takes`). It reads the action, the
  link, and on Android 14 and later the sender as Android gives it; never the extras.
- *What it gives back.* Nothing: no result is ever set, so an app that asks for one gets "cancelled" and no data. That is
  the same for a good link, a bad one, and an open or a locked vault. eusafe's own screen comes up after a link it takes.
- *What it can do without the person.* Bring eusafe's screen up, and put one key in memory. It opens nothing: a locked vault
  asks for the unlock as always and says nothing of the vault. After the unlock the key is OFFERED on a page that says it came
  from outside; it is saved by the person's press. A lock drops it, and so does a minute in which eusafe's screen did not come.
- *A second link never takes the place of one that waits* (found while writing this down): it could have slipped in between
  the reading of the page and the press. It is refused and said; only the person's own new scan replaces what waits. WHILE
  EUSAFE IS LOCKED it is the other way round (the ninth read, below): nobody has seen a page, and the newest wins.
- *Where the key is not:* eusafe writes no log, puts nothing in saved state, and hands the link to its own screen in memory.
  What Android itself writes of a link as it starts ANY screen is Android's; what was seen of it is under "Seen".
- *What stays.* Any app in front of the person can bring this page up, again and again, with a name of its own choosing in
  the link; before Android 14, or where the sender does not share its identity, the page can only say "another app or a page".
  A key an EARLIER eusafe left in Android's record stays there until eusafe is next opened from the recent apps, which takes it out.

**What a ninth reader found in this, and is closed with it.** (Its 1, 4 and 5 are the computer's.)
- *2. Two at once lowered the vault's count of a sealed file.* Each eusafe wrote every count from what it had read itself, so
  the later one put the other's back, and an OLDER sealed file (with a browser the person had taken away) was believed again. The
  count is the HIGHEST any version of that entry says now, and every writing says the highest of each.
- *3. A key that came while eusafe was locked waited without end*, stood on the page as the person's own would, and kept theirs from
  being taken. While locked the newest wins; one that came more than a minute before the unlock is let go, and that is said; the page
  says at what time a key came.
- *6. A linked key's name went into a login's name and user as it came.* It is cleaned by the rule for what is kept (`Shown.kept`),
  in the code itself, so for every way a code comes in.

**One writer at a time between processes** (`OneWriter`, `VaultFolder.alone`). Seen by the computer's helper: three eusafes on one
made-up vault, 150 saves each, lost 3 entries of 450 and an edit, and nothing said so. Every save ends in joining this device's own
file with the folder's copy and writing the whole of it; a line another eusafe added between the reading and the writing was gone.
- *Whatever reads a file of this device's copy and writes it again does both in one turn, and every save takes the turn*: in `vault/`
  and in `shared/`, the torn end's removal, the letting go of rubbish, a trip's cut. The folder, which may be slow, is read BEFORE
  the turn and what is here read again IN it. Sending to the folder is a turn of its own (`.sending`), so no save waits for a slow drive.
- *A save reads first what another eusafe on this device saved meanwhile*, so it takes a free number and builds on the newest.
- *The lock is the system's own*, on an empty file (`.writing`) in the device's private copy, never in the synced folder. It goes with
  the process that holds it, killed or crashed; nothing left behind keeps anyone out, and quitting takes no lock.
- *It is never waited for without end.* After five seconds (a fifth of a second after that, while the other still hangs) a save is kept
  all the same, IN A FILE OF ITS OWN beside this device's (`<device>-<32 hex>.eulock`; in a collection `.eushare`): the one that
  hangs may have read this device's file long ago and yet write it over, however late it looked again (seen by the computer's helper: 3
  entries gone where no folder was chosen). Whoever has the turn next adds the line to this device's own file and then removes that one. Any
  eusafe reads such a file as it is (one from before the lock carries it to the folder under its long name; there it goes once all it
  says stands in this device's own file, but for a folder chosen through Android, where it does no harm). It does not go to the folder before that, and "changes wait on this device" says so. A trip's cut is refused instead. Where no file can be locked or made, eusafe saves as it did before.
- *An eusafe from before this asks for no lock.* So each session remembers the lines it added and puts back what is missing, at the
  next look and whenever it writes the file. Not into a copy made anew: that begins with another line, and what was taken off stays off.
- *What stays:* a line this session saved is lost if an older eusafe writes over it AND this one ends before it looks again.
  Two eusafes that seal the same file under the same count at the same moment are both believed; the computer lets only one run.

**The finger, after the screen was off** (found on the walk, in the released eusafe too). eusafe locks as the phone's screen goes
off, and asked for the finger in that moment: Android refuses it ("caller is not foreground"), and whoever came back found the locked page with
no question on it. It is asked for each time eusafe comes to the front locked (`LockModel.askQuick`, `timesShown`), never twice at once, and not
where nobody is looking. The fill prompt the same.

**Shared files, exactly.** eusafe-core: `OneWriter.kt` (new), `Totp.kt` (`OtpScan.Key`), `LineTake.kt`, `Vault.kt` (`refresh`, `mergedOwn`, `clearRubbish`, `placeShared`, `vouch`,
`VaultState.unsure`/`writtenBy`/`logins`, `HiddenEntries`, `save`, `moveToVault`, `movedTo`), `ShareBook.kt`, `Sharing.kt` (`ShareReader.judge`,
`F_UNDER`), `LocalSeals.kt`, `Forms.kt` (`offered`), `Shown.kt` (`page`). eusafe-ui: `ShareScreens.kt` (`HiddenAsk`), `VaultScreens.kt`, `Model.kt` (`offerCode`, `oldCodeGoes`, `screen`).

**Seen on an emulator** (Android 17, proved offline, 2026-12-27; the pages read as text, since eusafe allows no picture). The released
eusafe of 25 December, the early test build over it, this one over that: the vault's folder byte for byte what was put there, finger, PIN and
words open, a wrong PIN refused, filling and passkeys still on. Fourteen starts by name from a made-up app signed with a key of its own: the four
that hold a usable key are offered, the ten others not; none of the 13 sent to the code screen gave the sender anything; nothing saved, nothing
crashed; no key in Android's log or its record of tasks, nor the one the earlier build had left there. `MainActivity` sent a link by name in four
ways: a clean one in a task of its own, no key kept, and nothing of eusafe comes forward again once the person has gone home. The launcher,
the shortcut Codes, a fill and a new passkey arrive. The finger is asked for by itself after the screen was off. Two collections of one name:
told apart, looked into, the wrong one left, joined again, said to be right. *Seen from outside only:* without root on that image, eusafe's own
files and Android's saved tasks could not be searched. *Once, not explained:* in an earlier walk, before the finger was asked for by itself, a press
on "Unlock with fingerprint" brought no prompt for half a minute; the same steps did not do it again.

**The suites, on the code of this commit:** core 529, phone 107, computer 345 (6 skipped: four need a real eubrowser, two run only when asked for), `VaultToPhoneTest` 4;
none failed. **Never tried:** a real phone; a collection between two real people; Android 11 to 16; a folder a real sync service carries
while two eusafes run.

**Taken out one by one**, each of 51 parts of this section is caught by a test that fails: 37 in the core, 9 on the phone, 5 in
the shared model. Four of them no test noticed at first, and those tests were sharpened. The lock was judged by the computer's
helper with real processes: thirty runs of three eusafes saving 150 entries each, thirty more with a stop put between the reading
and the writing, a holder stopped and one killed, an older eusafe beside two of these. A save with some 300 entries takes about a fifth
longer (47 and 55 ms on a busy computer).

### 14.55 One eusafe, one unlock, and nothing asked about what eusafe itself filled, 2026-12-26

Jim, after the early version was installed: "the unlock eusafe button didnt bring eusafe up properly, i ahd to enter my
vault local password multiple times ... after filling in a saved record from eusafe it prompted asking if i want to save it
(wasnt changed , just used an existing), and now im seeing TWO tray icons, clearly running multiple times???" Two eusafes
ran, both started by eubrowser with `--fill`, one second apart.

**1. Why two, and why never again.** eubrowser started one for every press of "Open eusafe to fill", and a started eusafe
looked whether another answered at its socket BEFORE it listened there itself: two started within a second both found
nobody, and both stayed. Each then took the other's place at eubrowser's socket, so one was unlocked and the other asked.

- **A start claims the home before it reads or makes anything** (eu-desk `OneCopy`, eusafe `OneEusafe`): a lock the kernel
  holds for as long as the process lives (`~/.config/eu/eusafe.one`), so a crash or a kill leaves no claim. One start gets
  it. Every other hands over what it was started for (the window, a link, quick find, the lock key, a login box) and ends.
- It waits for the winner to answer, since that one may be starting itself; takes its place where it ends meanwhile;
  clears away one that froze in its own exit (`EndSure`); and after half a minute with no answer says so on the screen.
  An eusafe that is on its way out says "ending" and takes no request with it.
- An eusafe from before the claim holds none: it is asked first, and left to it.
- **A door in use is never taken away** (`Peer.listen`; the ninth read's finding 1). A second eusafe deleted the first one's
  socket and listened there itself, and the first stayed open, reached by nobody. Whoever listens now holds a lock beside the
  socket first; only that lock says whether a socket there is a dead one's leftover. A start whose family socket another holds ends.
- An eusafe that is stopped, not dead (SIGSTOP), keeps its place: a second start waits, deletes nothing, says so, ends.
- eubrowser starts eusafe once, and not again within 20 seconds unless it had answered.
- **The same gap was in all the family's programs**: `FamilySocket` now looks and takes its place in one step. Nothing else of it is changed.

**2. What two eusafes could do to a vault.** `TwoProcessesTest`: three processes, 150 saves each, on one made-up vault. No
entry and no edit was lost in one run; in the next, 3 of 450 entries and one edit were, with no word: one process reads the
device's file, joins the folder's and writes the whole of it back, and what another added in between is gone. With one eusafe there is no
second writer; and the vault itself now lets one at a time write (§14.54).

**3. "Unlock to fill" that did nothing.** Three unlock boxes brought up for eubrowser and not used rest that door for ten
minutes (§14.35, 9), and an unlock did not end the rest: the next press brought nothing, with no word. An unlock now ends
it, and while it rests eubrowser says where to unlock instead. A second press while eusafe was open and out of sight LOCKED it
(it was taken for "show", §14.35): a start for a login box is now a word of its own, `fill`, which unlocks where it is locked and
otherwise does nothing. And in eubrowser: asked for on one page, put away, and asked for again on another, the list was still waited for on
the first, so after the unlock nothing came up where the person was. The latest page asked on is the one that gets it.

**4. The offer to save what eusafe filled.** It was held back only where the user name AND the password were sent letter for
letter as filled. The second page of a sign-in in two steps has no user name, and some pages rewrite it. Now the filled
password with no name, or with the same name in other letters, is nothing new: in eubrowser, and in eusafe itself
(`Made.onSubmit`, the phone's too), so an eubrowser from before this gains it as well. An answer from eusafe that is none (it is
locked, or asks for a pause) no longer brings the bar. Another password is still offered.

**5. An eubrowser left open over an update.** It keeps the layer it started with. Both sides now carry a number (`door`) and the
oldest they can work with (`needs`), and where they cannot, one line stands where the fill would be: "eusafe was updated
while eubrowser was open. Close eubrowser and open it again to fill." or that eusafe is the older. Today both work with each other
back to the first, so neither line shows yet.

**A switch turned right before quitting** is sealed before eusafe locks (a second at most). Quit in the same moment, the next
start took it for a change from outside and put every switch off.

**6. The question after the update** (`BeforeUpdate`, §14.53; the ninth read's finding 5). What already stood in `before-update.json` was
kept beside what eusafe added, so a program could have put a switch of its own under "Switch these on again?". The file now carries the
open vault's mark over the words in it; one without it proposes nothing.

**Proof (2026-12-26).** `fillwalk` (`EUT_PLAY=fillwalk eushell/tests/run.sh`): the packaged eusafe and eubrowser's real engine on a stand-in
desktop, a made-up vault and page, a real mouse and real keys, nothing brought forward or clicked before typing. Three runs:
- the early version Jim had (37869a54) with the eubrowser of 23 December: TWO eusafes, two tray icons, one locked and one unlocked, the
  passphrase asked again, no fill. His day, as he told it;
- today's eusafe with that same eubrowser: 43 checks pass. That eubrowser started eusafe three times and one stayed; it keeps one fault
  of its own until it is started again (point 3, the page asked on last);
- today's with today's: 44 of 44, among them twenty starts at once in three mixtures: one process, one icon, one window, one passphrase.
`OneCopyTest`, `OneEusafeTest` (real processes, together and with the first stopped by SIGSTOP), `PeerTest`, `BeforeUpdateTest`, `MadeTest`;
eubrowser's own fill test passes with six new checks. Parts taken out one at a time are caught by tests that fail. The whole desktop suite: 343
tests; three failed on a busy machine, one of them right (the list of what a stranger learns has two numbers more) and two by their own clocks, all three
mended. Never tried: Jim's own desktop.

### 14.56 The unlock box is the first thing there is, 2026-12-26

Jim: "eusafe when browser or other program prompts to bring up should be very very snappy and immediate because it doesnt need to load
much visually quite yet to start unlocking. its very slow now, should be snappiest, and keep loading in background other stuff."

**What it waited for.** Started for a login box, eusafe made everything first: its doors, its tray icon, the bus, and four windows with their
pages, the largest of them drawn whole. The box, or the page with the field, came after. Seen with a sampler beside the
program, the three largest parts were:
- fonts: the family's theme named no font, and the drawing library then looks through every font of the computer for the first line of each
  weight, in each window (eu-look `EuFamilyTheme`, mended for every desktop app, 92470e3f);
- the window's whole page, drawn though only a passphrase was wanted;
- the rest, made in one go on the window's own thread: the box was on the screen and deaf for up to two and a half seconds.

**Now** (`Main.kt`, `Early`, `Steps`), wherever a program waits for the unlock (`--fill`, a link to an entry) or a key asks for it, and this computer has a
passphrase:
1. the fonts are read by a thread of their own from the program's first moment, once for all its windows (`Early`);
2. **the small box is the first window made**, with nothing of the vault read: whether there is a passphrase at all is told from the record's words
   (`SafeTray.boxAtStart`, a hint; where the record says otherwise once read, the window's page takes the box's place). What is typed stands from
   the first letter; an Enter before the record is read is kept and done when it is;
3. once the box is drawn and has the keyboard, the rest is made in five pieces with a breath between them, so that letters are taken all the
   while. The three other windows are made when first wanted, or after eusafe has been quiet for three seconds;
4. behind the box the stretch of a passphrase is worked through once with nothing of anybody's, so that Java has made it quick by the time the real one
   is typed. THE STRETCH ITSELF IS AS IT WAS (Argon2id, 64 MiB, three passes): it is what a thief of the file pays. From the Enter on the box says "Opening…";
5. eubrowser looks every 150 ms, not every 700, whether eusafe is open: the login stands there as soon as it is.
6. **the press is answered at once in eubrowser too**: "eusafe is opening. The logins for … come up here once it is unlocked." Until then the press
   closed the list, the login box had the keyboard again, and the list came back as it had been, offering to open eusafe, for as long as eusafe
   took. It read as if nothing had happened, and people pressed again (§14.55).
Nothing about who may ask, or what is asked of them, is changed, and eusafe still ends when it is quit.

`EUSAFE_STEPS=1` has eusafe say these steps with their times on its error output: names and times, never what is typed or anything of a vault.

**Held by order, not by a clock** (a busy machine changes every time and no order): `QuitTest.theUnlockBoxTakesThePassphraseBeforeAnythingIsRead` has a record that does
not come and a vault nobody may read, types, presses Unlock, and only then lets the record come; `nothingThatCanWaitStandsBeforeTheBox` reads the
order in `Main.kt`; the `boxprobe` play sees on the packaged eusafe that doors and windows come after the box has the keyboard, and that
every letter typed from that moment opens the vault.

**Figures** (`boxspeed`, the whole way with eubrowser's real engine, three runs each, nothing of ours beside them; press to the
moment the box has the keyboard; the first start of each on a desktop just made, then two more):

| | the early version (37869a54) | main before this (b3f5161b) | now |
|---|---|---|---|
| eusafe not running: first start | 1.62 s | 1.23 s | 0.74 s |
| the next two | 0.98 and 0.95 s | 0.98 and 0.98 s | 0.49 and 0.52 s |
| locked in the tray: the first box after a start | 0.35 s | 0.38 s | 0.05 s |
| the next two | 0.02 and 0.03 s | 0.03 and 0.03 s | 0.03 and 0.02 s |
| Enter to the login standing in the page, after a start | 0.42 to 0.45 s | 0.41 to 0.43 s | 0.22 to 0.27 s |
| the same, from the tray | 0.87 to 0.90 s | 0.86 to 0.90 s | 0.28 to 0.30 s |

Of the half second now: 0.1 s until Java runs our first line, 0.06 s our claim and look, 0.06 s window system and model, 0.19 s the box composed
(the fonts are ready before it), 0.1 s until it is drawn. The stretch itself is 0.17 to 0.21 s of the Enter. On a busy machine all of it is two to four times as long, for the
three alike: main took 4.8 to 6.3 s there, this 2.8 to 4.0. Not measured: Jim's own session, a disk that has not read eusafe since the computer started
(the largest unknown, and likely the slowest of all), a vault of real size, a folder on a slow drive.

### 14.57 The computer, after the tenth read: a claim in two places, and who holds it is named, 2026-12-27

The tenth reader found no way to a secret, past a lock, or to a lost line. Three low findings on the computer's side:

- **Where the claim's file could not be opened** (a folder of that name, a file another account made) every start had the claim; the second was
  stopped only at the family socket, after it had cleared the first one's opened files. The claim is now taken in two places, in the home's settings
  and in the session's folder (`OneCopy.claim`), and both must be free. Where neither can be locked eusafe runs, as before, and its window says
  that it could not make sure of being the only one, with the two places and why (`OneEusafe.unkept`).
- **Whoever held the claim, eusafe was blamed**: "It is running, but it does not react." The kernel is now asked who holds the lock (`/proc/locks`,
  `OneCopy.holder`): eusafe itself, and those words stand; another program, and it is named with its process and the file; nobody on this
  computer, and it says that eusafe may be open on another computer with the same home folder.
- **The one question after the update** (§14.53) named the eubrowser that eusafe's own environment pointed to, which whoever starts eusafe writes. It is
  now looked for only where eubrowser's own launcher puts it. One kept elsewhere gets no permission by that yes and asks for itself, in the question
  that names a program as it runs.

What stays: a program of the account can still hold the lock and so keep eusafe from starting; it could as well end eusafe. It is said now, and by name.

**Proof of this and of §14.56 (2026-12-27).** One run on the commit itself: `:eusafe-desktop:test` 349 tests, 0 failed, 6 skipped (run only when asked for); `:eu-desk:test` 178, 0
failed; `boxprobe` and `fillwalk` (45 checks) pass on the package with eubrowser's real engine; eubrowser's fill test passes. Eight parts of the two sections taken
out one by one, each caught. The tenth reader's probe: a stranger is named, two starts are one, also where the first place cannot be opened. Never tried: Jim's
own session, a home on the network.

### 14.58 The phone: eusafe's screen in nobody else's task, and the unlock first, everything else behind it, 2026-12-27

**The tenth reader's findings 1 and 4** (a tenth fresh reader; the computer's are §14.57). (1) An app that asked for `MainActivity` by name, wanting an
answer, twice within five seconds, had eusafe's real screen built and going on in ITS task, where it may lay a see-through screen over it whenever
it likes; the guard of §14.54 had let the second one through so that there would be no ring. `MainDoor.answer` has three answers now: go on, only for a
clean start at the root of its own task; start anew, clean; or end and start nothing, for every further one in another's task within five seconds.
(4) A link sent by name to a `MainActivity` that was already running was not asked about: it gets a clean start after it at once, which the task then carries
in its place, and the screen that runs, with whatever is being typed on it, stays.

Jim: "eusafe when browser or other program prompts to bring up should be very very snappy and immediate because it doesnt need to load much visually
quite yet to start unlocking ... and keep loading in background other stuff." (The computer's side is §14.56.)

**What the person waited for.** A tap on "Unlock eusafe" under a box: the whole screen of the other app was taken out of the tap and read, on the
thread that draws; then who the app is, and which others carry its name; then eusafe's own record; and only then the card and its box. Until
then the app was dark with nothing on it, and a PIN typed at once went nowhere.

**The order now** (`FillActivity`). (1) The seal of the line that was tapped (`FillSeal`): eusafe's own, small, and it says which app and site the line was
made for. Without a true one there is no card, as before. (2) The card, with its box alive. While the record is being read it stands as it stood the
last time (`CardHint`: which ways in, digits or not; nothing secret). An Enter given then is kept and is the first try once the record is there, counted like
any (`EarlyEnter`). (3) Behind it, off the drawing thread: the other app's screen, held against the seal both ways, and who the app is (`judge`).
(4) THE ANSWER WAITS FOR ALL OF IT. Nothing of the vault is matched, listed, shown or filled before the verdict (`judged`), whichever comes first, the
unlock or the verdict. A screen that turns out not to be the one the line was made for: it is said, nothing is answered, and what was unlocked for it is
locked again.

**What is not hurried.** Android's own fingerprint prompt covers the card, and its words cannot be changed once it is up. So it comes at once only for a page
the seal itself vouches for, whose address it then names. For an app, or a page nobody vouches for, it comes when the asker has been judged, with its name and id in
it as before. The passkey sheet names who asks before it wants a finger, as before; that page no longer waits for the record.

**What stays:** a PIN can be typed before the asking screen has been judged. It goes to eusafe and to nobody else, on a card only a true seal brings up. A start in another's task
that was a person's own press (none is known) and comes within five seconds of a stranger's is ended too: the next press opens.

**Seen (2026-12-29), on an emulator with its network gone, a made-up vault of 303 logins and a made-up app.** The release over the one before it: every entry there, the folder
byte for byte the same. Every honest start opens it, with eusafe not running, behind and in front: the launcher, the way a family app starts it, the tile's way, both shortcuts, a code link. Filling, a
passkey made with eusafe not running and with it running. A login offered "for the app from now on" goes in after the unlock, and at once while eusafe is open. Two and ten starts by name in a row and a link by name: no screen of eusafe's in the sender's task, no key in Android's records, no ring.
The fault of finding 1 did not show in that walk on the build before either, so the mend is proved by its test and not by this. A picture of the open list is black.

**Figures.** The two builds put on in turn in one sitting, eight taps a turn. From the tap to the card handed to Android for drawing: 0.48 to 0.69 s before (five turns with the PIN), 0.23 to 0.32 s now (five).
What was on that screen was no sooner complete: Android drew it 0.7 to 0.85 s later in both, the emulator's own graphics being made ready, so the keyboard stood at 1.3 s and the finger was asked for
at 1.4 s before and now. How much of it a phone keeps is not known; never tried on one. Twelve of the thirteen parts taken out one by one were caught by the tests, the thirteenth does not compile.

### 14.59 The cleaning after a killed run holds up no unlock, 2026-12-27

At its start eusafe removes the unsealed copies of files a killed run left opened, and it did so before it read its record, so before the first page. The two go side by side now.
Only a file opened in that moment waits for the cleaning, which would take it away.

### 14.60 One panel at the tray icon, 2026-12-29

Jim (T33): "instead of big whole panel new window needing to be forced up could drop down from the tray icon? ... Euweather tray is a nice example". A click on eusafe's icon opens a small panel
under it, on euweather's own code (eu-look `TrayPop`, moved out of euweather, which stands on it too). It is one window with three things in it, one at a time:

- **a question** another program asks (what was the window "eusafe asks"). A click elsewhere or Escape does not answer it; its close is a no, as before;
- **locked, the unlock**: the same box, the same check, count and waits (`LockModel.unlockTyped`), with why it is asked when a program asked;
- **unlocked, the finding**: quick find's page (`SafePanel`): a search field, the logins as one types, copy the user name, the password or the one-time code, Lock, Open eusafe. No password is shown.
  A copy leaves the clipboard as every copy of eusafe's does.

An unlock the person asked for at the icon leaves the panel up as the finding; one a program asked for closes it. A click elsewhere, a second click on the icon and Escape put it away. The icon's menu, now
on the right button alone, has **Find a login…** too. The computer's way in is the passphrase; no finger was added.

**Nothing opens more easily.** A click on the icon sent by a program that is not the desktop's tray is an ask from outside (`FamilyTray.onActivateOutside`, §14.49): an unlocked eusafe locks first, and the panel
is the unlock box. eusafe's window still comes where there is no vault, no passphrase on this computer, or a record that cannot be read.

A fault found on the way, in every app's tray menu: GNOME keeps what it is not told of a line, so where a menu grew by a line, one that took a separator's number stayed a separator and could not be
pressed. Each line now says its kind (`FamilyTray`).

**Read by somebody hostile, the same day: seven findings, mended.**

1. Unlock… in the menu, pressed by another program, was taken for the person's: after an unlock for eubrowser the finding stayed open. A press from outside (the icon, Find a login…, Unlock…) is now
   an ask like any program's: locked first where nothing showed, and the panel goes once unlocked. Only the person's own click leaves the finding open.
2. The search's keys outlived it: an Enter in the moment after the next unlock could copy the row marked last time. They end with the panel. Measured on the way: a hidden window draws nothing, so its page,
   with the entries it had listed, stayed until it was shown again. At a lock such a window is let go (`QuickKeys.locked`), quick find's too; the next click makes the panel anew. (That alone did not free them: §14.61.)
3. A question comes up where the search was, under the pointer. Every button of it, the refusing ones and Quit too, waits the 0.6 s the giving ones did.
4. While a new passphrase is being chosen after the 24 words, the icon brings eusafe's window; the panel said "locked" (`SafeTray.click`).
5. A panel dragged away has "Back under the tray icon" at its foot (`TrayPop.BACK`, euweather's words).
6. The menu has the same lines locked and unlocked (Find a login… greyed while locked), so a line pressed by its number as eusafe locks is not another one.
7. Settings says "eusafe asks", no longer "this window". A copy still closes the panel without a word: the notice eusafe has is drawn in its own window.

Found while seeing them: the panel brought up for another program right after a login was copied from it with the mouse stood there without the caret about once in seven times, and a passphrase typed then went
nowhere. The caret is asked for again each time the panel gets the keyboard; 30 of 30 after that, on the same loop.

**Seen (2026-12-29)** on a stand-in GNOME desktop with no network, a made-up vault and eubrowser's real engine: `EUT_PLAY=safetray`, `closes` and `fillwalk` (`eushell/tests/run.sh`). The single click is
eushell's; on a desktop where the tray gives eusafe no click, the menu's Find a login… opens the same panel. With eusafe's own window up and locked, a program's ask still comes in the panel, so
both can stand; one passphrase opens both. Where the desktop is empty, a click on it is told to nobody, and the panel stays until Escape, a second click or another window (as euweather's).

Figures, alone on the computer: click to drawn, locked 136 ms the first time and 39 ms after (median of seven); unlocked 35 and 58 ms; euweather's 1159 and 35 ms. With other work beside it,
from eubrowser's press to the box drawn: 30 ms with eusafe locked in the tray, about 1 s with eusafe not running.

### 14.61 What a locked eusafe still holds in memory, 2026-12-30

The second hostile read found that a lock took the key and left the pages: with the window closed to the tray, an entry's name, user name and password were still in memory. Looked for in the running
program with a made-up vault (`EUT_PLAY=safeheap`, `eushell/tests/safeheap.py`): its live memory is written out after a lock and searched. The program from before kept it in every way tried;
what held it, and what ends it now:

- **a hidden or minimised window draws nothing**, so its last page stays; and it keeps every field changed anywhere in eusafe meanwhile. At a lock every eusafe window out of sight is let go: the panel is made
  again at the next click, the main window and quick find are made anew at once, unseen, where they were left (`letAllGo` in Main.kt);
- **Swing's painter** keeps the last window it painted, let go or not: it gets a new one (`forgetPainted`);
- **the clearing of the clipboard** kept the copied password for its 45 seconds, eusafe locked or not. The lock empties it (`Held`);
- **a passphrase typed and not sent**, in the panel or on the window's locked page, went only when that was shown again. Put away like that, the same is done.

Also: a page's own keys (Ctrl+B, Ctrl+C) end at the lock, not when its window is drawn again. Ctrl+Q waits the 0.6 s while a question stands, as its buttons do. A press from another program while eusafe is still
letting go of its key is no longer dropped: the unlock comes once it has locked.

**Measured, and no more than this:** after a lock none of the made-up passwords, names, user names or passphrases is in the program's live memory, for an entry open with the window closed before the lock, after it, or
minimised; a search in the panel put away or up; quick find; a copied password; half-typed passphrases. **Not freed:** what Java has let go but not yet written over, and what the drawing library keeps of
text it drew. In the whole process a made-up password was still found once and a user name up to fourteen times, after collecting. eusafe cannot wipe those: Java's text cannot be overwritten. They go as the memory is
used again, or when eusafe quits. Whoever may read eusafe's memory (§2) may find them in a locked eusafe too.

Opening is about as quick as before, the two packages one after the other on a stand-in desktop while another walk ran beside them: the window after a lock, from the press to in sight, 133 ms before and 139 ms now (median of six); the panel's click to drawn 71 and 70 ms the first time,
18 and 18 ms after; the panel after a search and a lock, to the keyboard, 48 to 70 ms before, 65 to 131 ms now. Locked and out of sight eusafe worked 10 ms in ten seconds. Quit works locked.

### 14.62 eubrowser's button, starting with the computer, and the panel's ways to go, 2026-12-30

Three things Jim asked for, all on the computer.

**The button in eubrowser.** It had no picture because none was ever given to it. It has the tray's own two now: the mark, and the mark with its arc swung open while eusafe is unlocked (`SafeTray.picture`
written out as shapes in `eubrowser/desktop/layer/eulock/*.svg`; `SafeTrayTest.eubrowsersButtonHasTheTraysPictures` holds them to it, `EUSAFE_BUTTON_WRITE=1` writes them anew). The state is what
eusafe last answered to `status`, shown only where this browser is allowed; otherwise it is the plain mark. No verb was added, and no clock asks: it is asked as a window of eubrowser's comes to the front and
as the pointer comes to the button. So an eusafe that locks while eubrowser stays in front (the lock key, say) shows unlocked there until one of those. A press while eusafe is locked or not running brings
its small unlock panel up at once, on any page, and the list comes after the unlock where the page is a web page. Three panels nobody unlocked still rest it for ten minutes (`AskRest`), and the button says so.

**Start with the computer** (Settings › This computer), off until switched on. One login entry for two who may want it: the person, whose word is an empty file `start-with-computer` beside this computer's record,
and the SSH agent (§14.26). The agent switched off takes the entry only where the person never asked for it; the person's off is off, and the agent then answers once eusafe is opened.
Started so, eusafe is in the tray, locked, with no window; where no tray shows, its window comes, locked (`SafeStay`).

**The panel after an unlock** begins with the ways to go and no longer with names: Recently used, Favourites, All logins, One-time codes, the other kinds, Generate a password; only what the vault has,
in home's order (`QuickFinder.ways`). One pressed is gone into; its arrow or Escape comes back. Typing looks through everything from anywhere. Going in arms the rows anew (0.6 s), so a double press copies nothing.
Among the codes a press copies the code. A password made there is kept only by "Keep as a login". Quick find's own window is as it was.

### 14.63 Asked from eubrowser, the panel drops down there, 2027-01-01

Jim (T85): "drops down from there if clicked (from there, not tray, if not pressed from tray)". What eubrowser asks of eusafe (the unlock, and eusafe's questions) still comes in eusafe's own panel, never
in the browser, and that panel now stands under the button (its right edge the button's), for Ctrl+\ too, or at the login box whose list was pressed. The tray icon's place and the corner a person dragged
the panel to are neither used nor written for it (`TrayPop.away`), and a panel dragged off the button does not move the tray's.

**How the place is known.** On Wayland no program knows where its window stands. eubrowser says the place inside its window to eushell (`from {x, y, end}`), which takes it only from eubrowser's program and
only for its window in front; eusafe asks eushell once, within 20 seconds, and gets that place on the screen, held inside that window. So it works for an eusafe that is only being started (`--fill`) as well. On X11
the place on the screen is real and goes with the request (`at`), heard only from the browser allowed here. Whatever is said, the panel is put wholly on one screen's usable part (`PopPlace.under`), moved up where it is low.

**Limits.** eushell is read by GNOME at log-in: until then the older one only knows the pointer, and the panel comes at that where it is over eubrowser (right for a press of the button, not for Ctrl+\). Wayland
without eushell: as before, at the tray's corner. X11 with eusafe not running: the same.

**The button.** Its picture follows a lock or an unlock made elsewhere within two seconds while eubrowser is in front (the same `status`, asked again; it touches nothing of eusafe's idle lock). A press is answered in eubrowser after 60 ms whatever eusafe does ("Asking eusafe…"), and "eusafe does not answer." where it hangs. The button no longer goes into the toolbar's overflow in a narrow window.
Where it was taken out of the toolbar, Ctrl+\ drops down from the address bar.

**Seen** on a stand-in GNOME Wayland desktop, two screens, a made-up vault, the packaged eusafe and eubrowser's real engine (`EUT_PLAY=buttonwalk eushell/tests/run.sh`, 36 checks), with other work on the computer: press to eubrowser's
word 24 to 105 ms; to eusafe's panel 85 to 278 ms where it was locked, 2.1 s (5.7 s on a busy computer) where it was not running. Not seen: X11, screens at other scales, Jim's desktop.
