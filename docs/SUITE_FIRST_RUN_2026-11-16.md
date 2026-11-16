# The eu suite's first run on a phone — 2026-11-16

What each app did the first time it ran on Jim's phone (Galaxy A54,
Android 15), what was fixed the same evening, and what each app should get
next to be practically useful. Written by the session that did the
installing and testing; the judgements about priorities are that session's,
not decisions.

Desktop was not tested hands-on in this round: packages were built, not
installed (see "Left for Jim").

## 1. Ranking: how complete each app is for its stated aim

Most complete first. "Aim" is the one-line purpose in the root `CLAUDE.md`
and each app's own notes. eumeter is the baseline the others are measured
beside, so it is listed apart.

| # | App | For its aim, today | The gap that matters most |
|---|---|---|---|
| 1 | **euweather** | Does the whole job: forecast as one graph, climate, model scores, map, own conditions. Real data, no crash in two passes. | Not on the home screen yet (no widget placed, no eumeter panel). |
| 2 | **eumaps** | Finds food well where a baked layer exists (Saxony, Ontario); search, hours, sheets and hand-off all work. | Useful only inside baked regions; elsewhere it depends on Overpass, which refuses Jim's connection. |
| 3 | **euview** | Opens and shows every kind tried (text, markdown, JSON, CSV, image, PDF, audio); edits and saves text. | Not yet anyone's default opener; depth per kind (PDF text, big files, image zoom) unproven. |
| 4 | **eubrowser** | It is Firefox, so browsing is complete; on Android it now presents as eubrowser from the first start. Desktop layer not re-tested this round. | The family parts (carry-over, eulock filling, data for eumeter) have never been used for real on either device. |
| 5 | **eufiles** | A sound file manager inside a linked folder: browse, open, copy, move, rename, delete, zip, search, tabs. | Its real aims — the whole phone, backup through eusync, one tree across devices — were not exercised at all. |
| 6 | **eulock** | The core is right and proven: vault, logins, notes, one-time codes, lock, recovery from 24 words + folder with the standalone tool. | Cannot stand in for a password manager yet: filling in apps, import, fingerprint unlock and two-device use are all unverified. |
| 7 | **eumessages** | Every screen opens and reads well. | Nothing real has passed through it: no notification access was granted, so parsing, replying and delivery are unverified on real traffic; the desktop link has never run. |

**eumeter** (baseline): updated in place (DB v40 → v41) with home intact.
The rebuilt timer works: created from "+", counts down, rings through the
alarm path with alarm audio, Off stops it. Not tested: ringing with the
screen locked, stopwatch mode, the link to a duration metric.

## 2. What to build next, per app

In order of practical value within each app.

### euweather
1. **Be on the home screen.** More › Widget is hidden when eumeter is the
   launcher, because eumeter does not answer Android's "pin a widget"
   request. Either let eumeter's own widget chooser place euweather's
   widget, or give eumeter a small weather panel fed by euweather. Until
   then the app is only seen when opened.
2. **A place that follows the phone.** Today a place is picked or located
   once. A "here" entry that refreshes on open (coarse, on tap of consent
   once) is what a travelling person expects.
3. **Prove "Tell me" over days.** Rain-in-two-hours, frost and condition
   windows were switched on only briefly; they need a week on a real phone
   (timing, repeats, battery).
4. **Official warnings** (stage 5 of its plan) for the countries in use.
5. **Name a held spot.** The map's hold-a-spot answer shows bare
   coordinates; a nearest-town name would read better.

### eumaps
1. **Coverage.** Bake the regions Jim and the first users are actually
   in, and settle where a hosted layer lives (https), so a new city is not
   an empty map.
2. **A first-run that says what it has.** Outside baked coverage, say so
   plainly and offer what works there.
3. **Places kept**: been-there / want-to-go marks, later handed to eumeter
   through a seam like the others.
4. **The Google path** (proxy, key, caps) only after the above; the OSM
   path already answers most searches.

### euview
1. **Depth where files are really opened**: PDF text selection and find,
   pinch-zoom and rotate on images, a JSON tree, markdown tables. Test each
   with large real files (10 MB+ text, 200-page PDF).
2. **Be offered as the opener** from eumeter's cabinets and eufiles
   everywhere (already the case from eufiles), then, when trusted, as the
   system default for text kinds first.
3. **Editing guard rails seen working**: the refusals (too big, not UTF-8,
   read-only) and a changed-underneath warning.

### eubrowser
1. **Carry-over on Android**: sign in to the Mozilla account and confirm
   bookmarks/logins arrive, since that is the stated transition.
2. **Desktop: look at it.** The options window, the carry-over ask and the
   eulock filling have only ever run headless.
3. **eulock filling on Android** through the system autofill service.
4. A pass over what still says or looks like Firefox deeper in (settings
   pages, About, the home page's blue ground).
5. The signed extension (time on site, send-to-eumeter) needs Jim's
   add-on developer account.

### eufiles
1. **Whole-phone mode.** Grant all-files access once and repeat this
   round's checks there: it is the mode that has a real trash (in a
   picker-linked folder delete is for good), categories and storage view.
2. **Backup through eusync, end to end**: one folder, phone → eumeter
   folder → desktop sees it; then versions, the Removed shelf, a conflict.
3. **Other devices in the tree**: connect the eumeter folder and check the
   inventories from desktop appear and stay light.
4. **Desktop twin** installed and used beside the system file manager.
5. Only then offer it as the default file manager.

### eulock
1. **Fingerprint / screen-lock unlock** — needs Jim's finger; typing 24
   words is not a daily unlock.
2. **Filling in real apps and in eubrowser** (Android autofill service;
   desktop bridge). This is what makes it a password manager and not a
   vault.
3. **Import from the current manager** with a real export, on a copy;
   compare counts and a sample of entries by hand.
4. **Two devices on one vault folder** through a synced folder: add on
   each, see both, delete on one; then the same after a conflict copy.
5. **Missing kinds** before it can replace anything: passkeys, cards and
   identities, attachments; clipboard clearing after a copy; a QR scan for
   one-time-code keys.
6. The recovery-phrase field on the lock screen shows the words as typed —
   decide whether it hides by default.

### eumessages
1. **Run on real traffic for a week, reading only.** Grant notification
   access with delivery and take-over off; check how WhatsApp and Signal
   name people and groups, what is missed, and that nothing is doubled.
2. **Replying**: how long a conversation stays answerable, and what the
   person sees when it is not.
3. **Then** eumessages' own notifications and rounds.
4. **Computer link** over Bluetooth: its first real connection.
5. History import with real export files.

### eumeter
1. **Alarms and timers with the screen locked** — the one check this round
   could not do, and the one that matters most.
2. **Desktop update**, with the store-lock change (§3) in it, before a
   cabinet is ever linked to a folder: the installed desktop predates the
   `folderLink` field. The lock change is in the save path — worth a
   deliberate first hour of use (edit a standing note, leave it, sync).
3. **Timer follow-ups Jim named**: the clock/timer manager panel; a
   duration metric hosting a timer.
4. See a new panel come into view when created (§3), and extend that to
   the paths it does not cover yet (New drawer, New cabinet, Put on home).

## 3. Found and fixed in this round

| App | Seen on the phone | State |
|---|---|---|
| euweather | Every day drew the same rain glyph (it used the day's worst hour); map attribution unreadable and zoom control stock white; search left the keyboard up; map label could differ from the main figure | Fixed, verified on the phone |
| euweather | A window already over was named under Today while the open one was not; a day row named one window of several | Fixed, verified |
| euview | Fenced code blocks not rendered; header size stale after save; Edit gave no caret | Fixed, verified |
| eufiles | Status bar pushed the screen down under the finger; clipboard bar stayed after paste; "1 selec ted" title; red alert mark on every row; "1 items"; no sign a folder was linked; bluish stock menus and dialogs | Fixed, verified |
| eumaps | A place closed all day today read "hours?"; literal "null" in the no-match message | Fixed, verified (closed-day) |
| eulock | "1 entries, 1 versions" | Fixed |
| eulock | Back on the vault list exited and the vault was locked at once, against the stated 30 s; Back inside a page left the app | Fixed, verified (open within 30 s, locked after) |
| eubrowser (Android) | "Welcome to Firefox", fox, Firefox wordmark on home, default-browser prompt on first Continue, text saying data is sent | Fixed, verified: a fresh start opens on its own home with the eubrowser name and mark, no cards, no prompt |
| eumeter (phone) | Timer length field raised the letter keyboard; dialogs, menus and tonal buttons were stock bluish | Fixed, verified |
| eumeter (phone) | A new panel lands out of sight (the test timer went below the fold) | Fixed in code (home scrolls to it on return); NOT seen on the phone, and only for panels made from the add chooser's New … forms |
| eumeter (desktop) | `:desktop:test` hung 26 min on a deadlock: the store bumped its observed revision while holding its lock, against editor code that touches the store under Compose's dispatcher lock. Analysis says the installed app cannot complete that cycle as wired today (its window dispatcher only queues), so the hang was the test scene's — but the store was safe only by that accident | Fixed: the bump is emitted after the locks are released; regression test added; full suite 267 tests green. Not run in the real app |
| install scripts | All-or-nothing; no eulock; desktop script relaunched eumeter from the installing shell | Fixed: take app names, eulock added, nothing relaunched |

## 4. Across the suite

- **Two accents.** eumeter, euview, eufiles and eumaps lead with amber
  (`#D4860A`); euweather, eumessages and eulock lead with the logo's orange
  (`#FD5F3A`). Side by side they read as two families. One of them should
  be the family's interactive colour; the other stays in marks and
  gradients. Jim's call.
- **Five copies of the palette.** Each app carries its own theme file, and
  three of them had the same gap (Material's surface roles left at stock
  bluish). One shared theme source would have fixed it once.
- **Shared small parts** are being re-made per app: the fold, count
  wording, bottom status bar, folder-picker flows.
- **The folder picker opens at the root every time**; eulock and eufiles
  could start it at the eumeter folder they already know.
- **Builds must run one at a time.** eubrowser's build beside eumeter's
  release build ran the machine out of memory and took the session down.
  The scratch wrapper used this evening (a file lock around every Gradle
  call) is worth making permanent in `scripts/`.
- **A device round is cheap to repeat.** The helper used here (screenshot,
  tap by visible text, read the screen as text) fits in a 30-line script;
  kept under `scripts/` it would make the next round start in minutes.
- **eulock blocks screenshots** (rightly), so its look was never seen by
  the tester: Jim should eyeball it.
- **Everything but eumeter is a debug build.** Before the early community
  gets any of it: release builds, versions that rise, and one way to hand
  over an update.

## 5. Left for Jim

- **Desktop installs** (need sudo; all four packages are built, eumeter's
  with the store-lock change): `./install-desktop.sh eufiles`, then
  `eumessages`, `eulock`, `eumeter`, one at a time. Rollback copies of the
  earlier eumeter and eusync packages and phone builds are in
  `~/eu-rollback-2026-11-16/`.
- **Lock-screen ring test** for an alarm and a timer.
- **Grants only he should give**: eumessages' notification access;
  eufiles' all-files access; eulock's fingerprint and autofill.
- **Decisions**: the family accent; whether the recovery phrase hides as
  typed; eulock's mark (still the placeholder).

## 6. What the round left on the phone

Installed and kept: euweather (with Leipzig as its place and that place's
climate record), euview, eufiles, eumaps, eumessages, eulock, eubrowser, and
the updated eumeter. Firefox is still the default browser; no default,
autofill service or special access was changed or granted.

Removed again: the scratch folder `Download/eutest`; the throwaway eulock
vault (its phrase was typed in a test session — never reuse it); eufiles'
link to the scratch folder; eubrowser's test tab; euweather's test condition
and compared models; the "eutest timer" metric and its one run in eumeter
(its removed-panel snapshot may still sit under gear › Removed panels). The
screen-stays-on-while-plugged-in setting is back to off.
