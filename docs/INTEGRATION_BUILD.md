# Integration: the build (plan 2026-11-17, built 2026-11-18)

The thinking is in [INTEGRATION.md](INTEGRATION.md): what should connect,
what is duplicated, and why. This page is the order of work and, since
2026-11-18, **what was built, how it was checked, and what is left**.

Nothing here has run on a real phone or been looked at on the desktop yet:
every stage was compiled, and the test suites named in §6 pass. §7 lists
what to try on hardware.

## 1. State at a glance

| Stage | State | Where |
|---|---|---|
| 0 Repairs | **built** | §5.0 |
| 1 `eu-common` | **built** (SafeFile, Csv, ConflictNames, Match, EuApps, EuLink, UseRows, FamilyContext + HouseRules, CarryJournal) | `eu-common/` |
| 2 `eu-look` | **built** (look moved out of ui-core; one palette; the week-by-hour drawing) | `eu-look/` |
| 3 `eu-seam`, `eu-desk` | **built**; every phone app has its door, every desktop app its socket | `eu-seam/`, `eu-desk/` |
| 4 Links + Put on home | **built** for eumessages (person), euweather (place), eufiles (folder), eumeter (note / metric); reminders carry a link | §5.4 |
| 5 Use streams | **two streams built** (messages-use, weather-use); one week-by-hour drawing for Mirror and eumeter's data pages | §5.5 |
| 6 Context out | **built**: house rules while a session runs (all off by default); eumeter's bell (euhome listens, eumeter's switches); Home returns to the session's room; "show what the phone did" per room, phone and desktop | §5.6 |
| 7 Capture in | **built**: share target; a family app adds a reminder (eumessages' answer-later), asked once | §5.7 |
| 8 Carrier | **built**: journal form, apps' carry folders, the suite tree and pass, wired into eusync's runs on phone and desktop; euweather's places first | §5.8 |
| 9 Shared grid, desktop faces | not started | §5.9 |
| From Jim's notes in INTEGRATION.md (2026-11-18) | weather history **built** (§5.5, recorded in the background, gaps filled); device link **planned** ([DEVICE_LINK.md](DEVICE_LINK.md), owner: eusync recommended); routines **R1 built; triggers from any family app built 2026-11-19** ([ROUTINES.md](ROUTINES.md) §7: eumaps arrive/leave a saved place, eutime stopwatch start/stop; not on a phone yet); `eusuite/` placement **decided** ([EUSUITE.md](EUSUITE.md)); location timeline: in eumaps, not started | INTEGRATION.md §5.1, §5.2, §5.5 |

A snapshot of the tree before any of it: `git stash list` → "pre-integration
snapshot 2026-11-18". Committed from 2026-11-18 on (Jim: "commit as you go").

## 2. What existed before (and was built on)

| Piece | Where | Used for |
|---|---|---|
| Family look | was `ui-core/…/ui/files/EuFamily*.kt`, now `eu-look/` | stage 2 |
| `eu-widget-kit` (one widget face) | `eu-widget-kit/` | phone "faces" (INTEGRATION §3.4) — no second mechanism added |
| `PinWidgetActivity` + `PinInbox` | `app/…/widget/` | the pattern `PinShortcutActivity` follows |
| `COLOUR_SEAM`, `FOLDER_SEAM`, … | eumeter's manifest | kept as they are |

## 3. The shared family module: four parts (built)

Code with Compose in it is shared as **source**; code without it as an
ordinary module (JetBrains Compose and AndroidX Compose jars collide).

| Part | Kind | Holds | Used by |
|---|---|---|---|
| `eu-common` | plain Kotlin module | `SafeFile` (the safe write), `Csv`, `ConflictNames`, `Match` (search), `EuApps` (the family listed once), `EuLink` (`eu://` links), `UseRows` (use streams), `FamilyContext` (rooms told to the family) | `core-sync` (`api`), `eusafe-core` (`api`), `eu-seam`, `eu-desk`, euview, eufiles, eufiles-desktop |
| `eu-look` | source folder, package `com.eumeter.look` | `EuPalette`, `EuFamilyTheme`, `EuFamilyParts`, `EuGlyphs` | ui-core, eumeter phone, euview, eufiles, eumessages, euhome, eusync, euweather, eusync-desktop, eusafe (both) |
| `eu-seam` | Android library | `FAMILY_SEAM`; the provider `com.eumeter.<name>.family` (`EuFamilyProvider`, answering `hello` itself and the rest through the app's `EuOffers`); the client `EuSeam.call` (null = absent, timeout 1.5 s); `EuSeam.open`; `EuPin` (Put on home) | all nine phone apps |
| `eu-desk` | plain Kotlin module | `FamilySocket` (socket + single instance), `X11` (windows), `SelfWindow`, `XdgPaths`, `EumeterDesktop` (eumeter's folder), `Autostart`, `DragOut` (a thing dragged out of a window into another program, the one way: docs/FILES_ROADMAP.md 10.6; a Compose window starts it with eu-look's `Modifier.dragOut`) | all five desktop apps |

Rules kept: `eu-common` depends on nothing in the repo; no part reads the
record; each old copy was removed (or made a one-line call) in the change
that replaced it.

## 4. Seam conventions (as built)

**Phone**

- `com.eumeter.permission.FAMILY_SEAM`, signature, declared and held by every
  app through `eu-seam`'s manifest. It reaches nothing but the family's own
  providers and receivers; no person is ever asked for it.
- One provider per app, authority `com.eumeter.<family name>.family`, set by
  `manifestPlaceholders["euFamilyName"]`. `hello` → `{version, app, offers}`.
  Other methods come from the class named by meta-data
  `com.eumeter.seam.offers` (found by name, because providers start before
  the application object; kept through R8 by `eu-seam/consumer-rules.pro`).
- A null, an exception, a missing app and a slow one all read as absent.
- Opening a thing is a VIEW of an `eu://` link sent to that app's package.
  Link filters are **not BROWSABLE**, so a web page can't fire them.
- eumeter's room context goes out as a broadcast guarded by FAMILY_SEAM both
  ways, and `context` answers an app that starts late.
- **Routine triggers** (2026-11-19, [ROUTINES.md](ROUTINES.md) §7; shape in
  eu-common `FamilyTriggers`, phone helper eu-seam `EuTriggers`, desktop
  eu-desk `DeskTriggers`): an app answers `triggers` (to eumeter only);
  eumeter answers `triggers-wanted` (to the calling app only) and takes
  `trigger`. Firings go through eumeter's door as a provider **call**, not a
  broadcast: a call is where Android names the caller, so eumeter can refuse
  a firing that isn't from the app it names (a broadcast's sender is known
  only from Android 14, and only when the sender opts in). An app sends a
  firing only when a routine wants it.

**Desktop**

- `$XDG_RUNTIME_DIR/eu/<app>.sock`, folder 0700, socket 0600, one JSON line
  each way (64 KB). Every app answers `hello`, `show`, `status`.
- A client that hasn't sent its line in 2 s is dropped; `ask` gives up after
  its timeout; an unknown op reads as absent; a dead copy's leftover socket
  is taken over (tests in `eu-desk`).
- The socket is the single-instance lock where an app had none (eumeter,
  eufiles). `-Deu.secondCopy=true` lets a development run sit beside the
  installed app.

## 5. Stages: what was built

### 5.0 Repairs

| Fix | What changed |
|---|---|
| **Any app could send eumeter "purge this writer", "leave this room", "stop sharing"** | The EUSYNC action moved to `EusyncEntryActivity`, which requires `SYNC_SEAM` and forwards with a token that exists only in eumeter's process; `MainActivity` drops those extras without it (it stays exported as the launcher). eusync unchanged. |
| **Any app could also log an alarm's or a reminder's response** (MainActivity's `respondAlarmMetricId` / `respondReminderUid`; the alarm one had no sender left in eumeter at all) | Honoured only with `OwnIntents`' key — kept in eumeter's private storage, carried only by its own notification intents, surviving a restart. A reminder notification posted by the old build, tapped after the update, opens eumeter without counting as the response. |
| eufiles' `OPEN_PLACE` open to any app | Now on an activity-alias requiring `FOLDER_SEAM`; eufiles honours the action only when it arrived through the alias. eumeter holds `FOLDER_SEAM`. |
| eufiles-desktop looked for eumeter's folder under `folderPath`; eumeter writes `folder` | Fixed, now through `EumeterDesktop.folder()`. |
| **eusync-desktop had the same wrong key** — it never found eumeter's folder, made `~/eumeter`, and put room mirrors there even when eumeter lived elsewhere | Fixed the same way; `folderPath` still read for configs eusync seeded; seeding is now a safe write under the right key. |
| eufiles-desktop's settings write | Already atomic when checked; now the shared safe write. |
| eubrowser's phone build signed with the release key while the family is debug-signed (no signature seam could reach it) | `build.sh` signs with the debug key by default, `--release` for the release key. **A phone holding the older eubrowser needs one uninstall** before the new build installs. |
| eumaps had no release signing | Added the family's block. |
| `isEuFamily` missed eumessages and eubrowser | Now `EuApps.isFamily`. |

### 5.1 `eu-common`

Copies retired: about a dozen safe writes (eusafe vault, eusafe desktop
device record and bridge settings, eumeter desktop prefs, eufiles desktop,
eusync desktop's prefs/rooms/state, browser-use's taken list) → `SafeFile`;
ui-core's `Csv` moved here; conflict-name rules from eusync, core-sync and
ui-core → `ConflictNames` (patterns unchanged); cabinet search and eufiles'
search → `Match` (eufiles now matches every word, so "tax 2026" finds
"2026 tax.pdf"); the local-date rule of phone-use and browser-use →
`UseRows.localDate` (proved equal on 20,000 random instants).

Left as it is on purpose: eumeter desktop's streaming write of `data.json`
(it reads the temp file back before the move), MirrorSync's `.part` write,
browser-use's own CSV reader (sealed files already on disk must read
byte-for-byte as before), eumessages' and eusafe's search (SQL `LIKE` and
site matching are different jobs).

### 5.2 `eu-look`

The three files moved to `eu-look/kotlin/com/eumeter/look/` (112 files
re-pointed); the five `sharedFamilyLook` copy tasks are gone. `EuPalette`
holds the colours once; eumeter's `Color.kt`, the family theme, eusafe's
theme, eusync's `EuColors` and eumessages' theme read it. Roles stay each
theme's own (FAMILY_UI.md says how they differ).

**Found, not changed:** eumessages-desktop's theme is a hand copy of the
phone's and has drifted (`Ground` `#0D0A08` there, `#14110E` on the phone).
It belongs to "eumessages' shared core" (Later).

### 5.3 `eu-seam` and `eu-desk`

Every phone app has its door (merged manifests checked: `com.eumeter.eumeter
.family`, `…euhome.family`, `…eusafe.family`, `…eumaps.family`, …).

Desktop: eumeter and eufiles are single-instance through their sockets
(before, a second eumeter launch wrote the same folder under the same writer
id). eumessages' "show" used to be a file polled every 400 ms for the life of
the process; it is the socket now (the file lock stays one release for an
older running copy). eusafe and eusync answer on the socket beside their own
mechanisms (eusync's lock and wedged-instance recovery stay; eusafe's bridge
stays for eubrowser). The two X11 copies (eumeter's tiles, eumessages) share
`eu-desk`'s plumbing; each keeps its own way of choosing a window.
eumessages' autostart is `Autostart`.

Not yet: eumeter's `EusyncCall` still uses eusync's TCP port; eusafe's bridge
and eumessages' web socket are not yet ops on the family socket.

### 5.4 Links and Put on home

- **Tile kinds** `LINK` (an `eu://` link + the app's package, so it wears that
  app's icon; ghosted where the app is absent) and `SHORTCUT` (any app's
  pinned shortcut, this phone only).
- **Phone:** `PinShortcutActivity` answers Android's "pin a shortcut" like
  `PinWidgetActivity` answers widgets: asks once, then `PinInbox`. A family
  app's shortcut carries its link (`EuPin`) — accepted as a family link only
  from that family app — and becomes a `LINK`; anyone else's a `SHORTCUT`.
- **Desktop:** the `pin` op on eumeter's socket asks there and places a
  `LINK`; a `LINK` click asks the app's socket to `open`, else starts the app
  with `--link=`. eumeter's file tiles hand the file to a running eufiles over
  its socket instead of starting a new JVM per click.
- **Offered from:** eumessages (thread menu › More › Put on home; link by the
  app's own key, `pkg|key`, so it finds the same person on another device;
  eumessages-desktop opens it too), euweather (Places › arrange › On home),
  eufiles on both devices (folder menu › Put on home; opens in a new tab on
  the desktop), eumeter's own notes and metrics (`eu://eumeter/note/<uid>`
  opens on both devices).
- **Reminders** carry a `link` (kept through every edit); the notification's
  tap also opens it.
- **In notes:** links of any scheme already opened; nothing new.

Not yet: eumaps (its pages are a web app; needs a bridge call), euview,
eusafe entries, eusync rooms; the ghosted look inside notes.

### 5.5 Use streams

- `UseRows` (eu-common): the common header
  `kind,subject,start,end,tzOffsetMin,tzId,value`, one day file, the
  sealing rule.
- **messages-use:** eumessages offers `use` (rows of its Mirror: arrival time
  and app — never who, never what) only while **Settings › Mirror › Let
  eumeter record these** is on. eumeter's `FamilyUseImportUseCase` seals each
  day that is over everywhere as `messages-use/<writer>/<date>.csv` (the
  phone-use rule), and makes archived metrics "Messages arrived" and one per
  app. On the phone, views read eumessages live (cached a minute; no table,
  no migration); on the desktop, `FamilyUseFiles` reads the sealed files
  (home tiles and the data page). eusync carries the folder as it is.

- **One week-by-hour drawing** (`eu-look` `EuWeekHours`): eumessages' Mirror
  draws its "When" with it, and eumeter's data page for count metrics
  (messages arrived, unlocks, any tally; 12 entries or more) shows the same
  grid, each entry on the clock it was recorded on.

- **weather-use** (Jim 2026-11-18: "euweather can similarly record weather
  history"): every forecast starts at the place's midnight, so its passed
  hours are the model's reading of the weather just gone. euweather keeps
  them (`core/History.kt`, `history/<yyyy-MM>.csv`, one line an hour; a later
  reading of the same hour replaces it; unfetched days stay empty) for
  "here", else the first saved place, with no coordinates. Its own page:
  More › Weather history (switch off by default; days with min–max, rain,
  cloud and how many of 24 hours are known; "Forget it all" behind a second
  tap). A second switch, "Let eumeter record these", offers `use`: one row
  per hour per quantity (`WeatherKind` in eu-common: temperature, feels like,
  rain, cloud, wind, pressure, humidity, as whole tenths). eumeter makes
  archived metrics "Weather: temperature" etc. in the quantity's unit (rain
  adds up over a period, the rest don't), reads them live on the phone and
  from the sealed `weather-use/` files on the desktop. `UseRows.matches` /
  `numeric` are the one rule both sides use for which rows a metric means.
  Kept in the background too (Jim: "a background constant weather
  recorder"):
  - Keeping history is a reason for euweather's background refresh, about
    every 6 hours when it is the only reason.
  - Missed days are filled from the service's recent past (`past_days`, up
    to 92) into the history files only.
  - The opt-in *Follow the phone in the background* (asks for background
    location only when switched on) moves "here" to the last coarse fix
    before a pass.

Not yet: eumessages-desktop's own arrivals (they would double-count what the
phone link already brings); re-seating phone-use and browser-use readers on
one registry.

### 5.6 Context out, house rules, the tray

- `FamilyAnnouncer` (phone) / `FamilyDoor.setContext` (desktop) tell the
  family which room (a **running session's room first**, else the one being
  looked at), whether a session runs, its **house rules** and whether they
  are **in force** (`rulesOn`, `since`). Only uid, name and rules leave
  eumeter. `FamilyContext` v2 in eu-common (still writes v1's two words for
  an older follower); rules are `HouseRules` (tested).
- **Rules are in force while the room's session runs** (paused counts) —
  Jim 2026-11-18, "hold until session ends"; in a room without sessions,
  while the person is in it.
- **Every rule is off in a new room** (Jim: a room is first a separate
  place; always opt-in). Room settings, both devices, one shared editor
  (`ui-core` `HouseRulesEditor`):
  - *Notifications only in the bell* (below);
  - *Show what the phone did*, which is eumeter's own: a session shows phone
    use and messages that arrived. It used to be always on; now it is off by
    default, per room.
- **Notifications: two settings, apart** (Jim 2026-11-18, replacing the
  earlier hold / bring / quiet). **One owner per part** (Jim 2026-11-20:
  "why is it being controlled in both eumessages and eumeter by different
  switches — that's exactly the nonsensical redundancy we are trying to
  trim"): **euhome is the bell's listener, eumeter holds every switch,
  eumessages is messages only.**
  - **Reworded 2026-11-22** (Jim: "this was supposed to be where they all
    go if you don't want them popping the screen just collected in common
    place … why are calls named as if they're so special"): the bell is the
    one quiet place every held-back notification collects, from any app, of
    any kind. Holding leads; no kind is named in the headline. The switches
    below are the same two, under their new words: **"Hold notifications in
    the bell"** (was "Notifications only in the bell") and, under it,
    **"Also keep a copy of what arrives as usual"**: None · Every
    notification · Only conversations (was "The bell keeps": Off · Messages
    · Everything), with "Emails count as conversations". Ringing calls and
    alarms are never held (as before); that is said once, under the hold
    switch, and is not an option. Stored values are unchanged.
  - The switches: eumeter › Settings › **Notifications**. Device
    behaviour, not the record: eumeter's `family-bell` prefs, never synced.
    eumeter pushes them to euhome's HOME_SEAM provider (`NotifProvider`
    `bellSettings`) on every change and again with every read of the bell
    (`bell`), so euhome holds the latest and acts while eumeter sleeps.
  - The rules are shared, tested and Android-free: eu-common `NotifBell`
    (message / email / other, keepable, takeable, the settings line).
    eumessages' `Rules.kind` reads messages and emails through it too.
  1. **What the bell keeps.** Off · Messages (with "Emails count as
     messages") · Everything (calls and alarms included; not media,
     navigation or progress).
     - It keeps a clearable history for two weeks, at most 1000 items, in
       euhome's private `bell.json` (owner-only).
     - It isn't tied to rooms, and keeping takes nothing away: notifications
       still arrive as usual. With the bell off and nothing only in the
       bell, euhome's listener reads presence only, as before.
  2. **Notifications only in the bell.** Each notification that may go is
     taken down (after 6 s), kept in the bell, and the phone is kept on
     do-not-disturb priority. euhome's listener asks for that with
     `requestInterruptionFilter` and puts it back only if euhome turned it
     on. On whenever any of these holds:
     - *always*, as its own switch in eumeter;
     - while a session started on this phone runs in a room set to it.
       euhome hears it from `FamilyAnnouncer`'s broadcast (and asks
       eumeter's `context` when its listener binds). There is no second
       "follow rooms" switch: the room's own is the consent.

     Never taken down: calls, alarms, timers, navigation, media, anything
     ongoing or full-screen. Nothing is re-posted at the end: when it ends
     and anything came, euhome posts ONE notification on its own channel
     ("7 notifications came while you were in Work"); a tap opens eumeter
     with the bell's drop-down open.
- **eumeter's bell** (`app/family/TrayBell.kt`): on the home header and in
  the room banner **only while in use** (Jim, 2026-11-22: "only show it
  when anything that might use it is on"; it was always there from
  2026-11-19). It takes no space at all unless it holds or keeps something
  by its settings, a room's session asks for it, or it still holds what
  came (ui-core `BellState.shows`). Switched on from Settings ›
  Notifications or a room's settings.
  - It shows a count of what came since the bell was last opened (only that
    moment is kept in eumeter).
  - A drop-down lists the items, with Clear.
  - It is a window on euhome's `bell`, read every 4 s while eumeter is in
    front. eumeter stores nothing and reads no notification itself.
  - **Watchdog:** eumeter asking makes euhome ask Android to bind its
    listener again if it was let go. While the bell is in use (or a room
    asks for it), the bell turns red when euhome is missing, too old, has
    no notification access or isn't hearing, and says so with the way to
    fix it (euhome's grant, or its screen).
- Opening an item hands it to euhome's `BellOpenActivity` (explicit,
  HOME_SEAM), which uses the app's own intent while euhome still holds it,
  and otherwise opens the app.
- eumessages kept the bell 2026-11-18..20. It lets it go on its first run:
  its line and channels, `tray.json`, its bell settings; a do-not-disturb
  it had turned on is put back when its listener binds. Its own messaging
  features (delivering, taking over, rounds) are unchanged.
- **Home goes to the running session's room** (Jim 2026-11-18): from
  anywhere in eumeter or another app, the Home key lands in the session's
  room (its main page if pressed while home is in front; where it was if
  already inside the room). Paused sessions don't count; several running =
  the one started last; only this phone's own sessions; a switch in
  Settings turns it off (§8 item 9). The in-app home button still leaves rooms.
- Desktop: `context` op and `$XDG_RUNTIME_DIR/eu/context.json`.
- The arithmetic of the session window is `ui-core`'s `SessionUse`
  (tested), ready for the desktop's session view.

The limits left: in *only in the bell*, a notification that the phone's
do-not-disturb settings let through (a starred contact, say) still sounds
before it is taken down; with eumessages delivering, its own notification
of a message is taken down too (its "always through" conversations no
longer pass the bell); euhome's one notification needs Android's
"allow notifications" for euhome (it asks on euhome's screen).

- **Desktop**: a visit opened in the log shows the same "During it" line
  (shared `SessionDuringLine`) for a room with *Show what the phone did*,
  read from the record's sealed `phone-use/` and `messages-use/` files.

Desktop bell (2026-11-20, DESKTOP_PARITY.md): eumessages desktop is the
listener (keeps, and closes what may go while only in the bell), eumeter
desktop holds every switch and shows the bell in its top bar. Desktop
capture: `capture` on eumeter desktop's socket (eu-common FamilyCapture).

### 5.7 Capture in

- **Share into eumeter** (phone): text shared from any app becomes a new note,
  opened at once (general record; "new notes go to" picks the drawer). Any
  family app's "note this" is a share.
- **A family app adds a reminder** (`app/family/CaptureActivity`): started by
  `startActivityForResult` (so Android names the caller), FAMILY_SEAM only.
  The first time an app asks, eumeter shows the reminder and asks where
  (an existing reminders tile, or a new one placed on the home) and whether
  to let that app add without asking from now on. Allowed apps are listed
  under Settings › Family (shown only when there are any) and can be turned
  off. The reminder is appended to the tile's config read fresh at the
  write; eumeter's reminder engine re-arms on the change as for any edit.
- eumessages' **Answer later** has "Also in eumeter's reminders" (shown when
  eumeter is installed; remembers the last choice): the reminder says
  "Answer <name>: <note>" and carries the thread's link, so tapping it opens
  the conversation. eumessages keeps its own answer-later as the floor.
- `EuOffers.answer` now also receives the caller's package as Android names
  it (`ContentProvider.getCallingPackage()`), for methods only one app may use.

### 5.8 The carrier — groundwork

Built and tested, changing no current sync behaviour:

- **The form** — `eu-common` `CarryJournal`: one append-only file per device
  and kind (`<kind>/<device>.jsonl`), latest line per uid wins (ties broken
  the same way everywhere), tombstones, compaction, a torn last line skipped.
  Two devices never write one file, so a carry never conflicts (tested).
- **An app's carry folder** — `eu-seam` `EuCarry`: `files/carry/` in the
  app's private files, listed/read/written/deleted over the family door by
  **eusync only** (by the package Android names), path-contained, 512 KB a
  file, off until the app's own switch.
- **The tree** — `eusync-core` `SuiteTree` (every app's part under `<app>/`;
  an absent app's files kept aside and handed over when it arrives) and
  `PortTree`/`CarryPort` (an app's folder as a `LocalTree`; a refused write
  stops the run). Tested end to end through the real `MirrorSync`: two
  devices, one without euweather, exchange places with no conflict copy and
  no repeated pulls.
- **eusync's phone half** — `eusync/SeamCarry.kt`: the ports and the suite
  over the seam. Not called by any run yet.
- **First app** — euweather: saved places (never "here") also kept as its
  journal (`core/CarryPlaces`, tested: additions from elsewhere come last,
  renames and removals apply, a removal never deletes a place that arrived
  after this device last looked). Taken in on opening and coming back.
  Its switch ("Your other devices › Carry places with eusync") appears only
  once eusync offers `carrier` — so not yet.

**Where `eusuite/` lives: decided 2026-11-18**, at `<record>/eusuite/`, on
the remote side only, with its own pass in the same run. Reasons and shape
are in [EUSUITE.md](EUSUITE.md). **Wired 2026-11-18:**
- The record's pass leaves `eusuite/` out both ways (`MirrorSync.isSuitePath`),
  and its skip check ignores it.
- `SuitePass` (eusync-core): `adopt()`, then a mirror scoped to `eusuite/`
  over the `SuiteTree`. Its agreements are kept under `"<record>#eusuite"`.
  - Carry files are never deleted for being missing on one side.
  - Two versions of a `.jsonl` merge line by line.
  - An app that stops answering ends only this pass, keeping agreements for
    what already moved.
- When it runs: after a successful whole record pass. Always on Full check;
  at most hourly on timers and eumeter's asks; never on a quick sync.
  History gets a "family apps" row only when something moved.
- Phone: `RoomSync.syncSuite`, apps over the seam, absent apps' files in
  `filesDir/eusuite-elsewhere`. eusync offers `carrier` while it carries a
  record, so euweather's "Carry places with eusync" switch appears.
- Desktop: `DeskSuite` over `~/.local/share/<app>/carry` folders (none
  exist yet); other apps' files wait in
  `~/.local/share/eusync/eusuite-elsewhere`.
- Tests: `SuitePassTest` (7), `DeskSuiteTest` (1). eusync-core 222,
  eusync-desktop 19.
- Not yet: `eusuite/README.txt`; non-`.jsonl` carry files (eusafe's vault)
  can still get a conflict copy the first time both sides change.

### 5.9 Shared grid and desktop faces — not started

As planned. eumessages' grid flows tiles in order while the shared grid
would place them; the recommendation stays to keep "flow" as an option of the
shared grid.

## 6. How it was checked

Every module that changed compiled (all nine phone apps including their
merged manifests, all five desktop apps, `eu-seam`, eumeter's R8 `fast`
build). Tests, all passing at the end:

| Suite | Tests |
|---|---|
| `:eu-common:test` | 42 (carry journal; house rules and context v2; safe write, conflict names, matcher, apps, links, use rows incl. the 20,000-instant date proof) |
| `:eu-desk:test` | 6 (hello/ops, missing app, slow app, second copy, dead copy's socket, a client that never finishes) |
| `:core-sync:test` | 207 |
| `:eusync-core:test` | 215 (incl. `SuiteTreeTest`: two devices through the real mirror) |
| `:eusafe-core:test` | 64 |
| `:ui-core:test` | 598 (incl. `SessionUseTest`) |
| `:desktop:test` | 270 |
| `:app:testDebugUnitTest` | 111 |
| `:eusync-desktop:test`, `:eusafe-desktop:test`, `:eumessages-desktop:test` | 18, 24, 13 |

## 7. To try on hardware (none of it has been)

1. Install the family (`./install-phone.sh`); eubrowser needs one uninstall
   first if an older build is on the phone (signing changed).
2. eusync's room actions still reach eumeter (leave / stop sharing / purge).
3. eumessages › a conversation › More › Put on home → eumeter asks → tile
   opens the conversation; the same tile on the desktop opens it in
   eumessages-desktop.
4. euweather › Places › arrange › On home; eufiles › folder › Put on home.
5. eumessages › Settings › Mirror › Let eumeter record these → next day a
   `messages-use/` file in the record folder; "Messages arrived" under
   Manage (archived) → bring to home.
6. A room with *Notifications only in the bell* (euhome with notification
   access): start a session → the phone goes
   on do-not-disturb, notifications are taken down after a few seconds and
   the bell counts them; tap one → it opens in its app; Home from another
   app → back in the room; end the session → do-not-disturb off, nothing
   re-posted, all of it still in the bell, one "N came while you were in …"
   notification from euhome. Calls and alarms still ring.
7. A room with *Show what the phone did* on: a past session shows
   "During it: …"; without it, nothing.
8. Share text from a browser → "New note in eumeter".
9. Desktop: start eumeter twice → one window comes forward. Click a file
   tile twice → one eufiles.
10. eumessages › a conversation › Answer later › "Also in eumeter's
    reminders" → eumeter asks once (where, and "without asking") → the
    reminder rings at the time and opens the conversation when tapped.
11. eumeter › Settings › Notifications › Also keep a copy of what arrives as usual › Every notification:
    notifications arrive as usual and are also in the bell on eumeter's
    home (count = new since last opened). Messages + "Emails count as
    messages" off: an email isn't kept. Turn off euhome's notification
    access → the bell turns red and says so; tap → euhome's grant.
12. A count metric with a dozen entries shows the week-by-hour grid on its
    data page; eumessages' Mirror looks as before.
13. Two rooms with sessions running: Home goes to the one started last;
    inside the other, Home from another app stays there. Settings › Home
    key returns… off: Home behaves as before.
15. eusync carrying a record + euweather › More › Your other devices ›
    Carry places with eusync, on two phones (or phone + reinstall): a
    place added on one shows on the other after a Full check; Drive shows
    `<record>/eusuite/euweather/places/<device>.jsonl`.
14. euweather › More › Weather history › Keep: after a fetch, today's
    passed hours are listed; Let eumeter record these → "Weather:
    temperature" etc. under Manage (archived) with today's hours; the
    next day a `weather-use/` file in the record folder.

## 8. Decisions taken without a sign-off (change any)

The §7 sign-offs of the plan were not answered before Jim said to go
ahead; these were taken as recommended:

1. The four parts and their names — as planned; the look's package is
   `com.eumeter.look`.
2. One `FAMILY_SEAM` for the new seams; the old SYNC/HOME/MESSAGES/COLOUR/
   FOLDER seams stay.
3. One signing key per build kind; eubrowser debug-signed by default.
4. A shared link from a non-family app is never taken as a family link.
5. A room's house rules sync with the room (shared rooms included); each
   person's own apps follow them only behind their own switch. Changed
   2026-11-18: only a session started **on this device** puts them in force
   here — another person's session in a shared room, or one left running on
   another device, never holds this phone's notifications (`OwnSessions`).
7. The bell's items carry notification text to eumeter's bell over the
   seam (shown, never stored). Keeping lives in euhome because it holds
   notification access; eumeter gets none (moved from eumessages
   2026-11-20; every switch in eumeter).
6. messages-use has one consent, on eumessages' side; eumeter adds no switch.
8. A captured reminder from a family app goes into a reminders tile the
   person picks (or a new one on the home); "without asking" is per app and
   per device, kept in eumeter's local settings, not the record.
9. Home goes to the running session's room by default. Jim 2026-11-18:
   it has a switch (Settings › "Home key returns to a session's room",
   per phone). Several running: the one started last; a running one beats
   a paused one for the rules too, so Home and the rules name one room.
   Coming back while inside a room whose own session runs stays there.
   Deleted or archived rooms are skipped. Paused sessions don't take Home.

## 9. The plan checked against the code (2026-11-18)

Every section of [INTEGRATION.md](INTEGRATION.md), and where it stands.
"Built" means compiled and unit-tested; nothing has run on hardware.

| Plan | State | Left |
|---|---|---|
| §1 small gaps: `isEuFamily`, open EUSYNC / OPEN_PLACE, no share target | **fixed** (§5.0, §5.7) | — |
| §2 rule 1, one "Connections" list at the bottom of each app's settings | partly: each new link is a switch, off by default, in its app's settings, but under the feature's own heading, not a shared "Connections" list | gather them when the shared settings parts exist |
| §2 rules 2–8 (direction, sole writer, raw rows, rooms separate, alarms ring, signature seams, ghost) | **kept** by everything built; checked again for weather-use (euweather offers, never reads) and routines (designed to run after the ring) | — |
| §3.1 links and Put on home | **built** for eumessages, euweather, eufiles, eumeter notes/metrics; reminders carry links | eumaps (web bridge), euview, eusafe entries, eusync rooms; ghosted look in notes |
| §3.2 use streams | **messages-use, weather-use built** | maps-use, files-use, keys-use, sync-use (§10.6); one registry for phone-use / browser-use readers |
| §3.3 capture in | share → note; family app → reminder (asked once per app) | todo items, metric entries, euweather condition window → reminder |
| §3.4 live faces | on the phone, the family widgets (`eu-widget-kit`, another session); no seam-level faces | faces provider, LINK tiles with a face (stage 9) |
| §3.5 context out | **built**, reworked 2026-11-18 into "only in the bell" + bell history (§5.6) + the end-of-session summary | eubrowser's per-room blocked sites; eusync deferring passes during a session |
| §4 carrier | **wired** into eusync on phone and desktop; `eusuite/` placed ([EUSUITE.md](EUSUITE.md)); euweather's places are the first thing carried | README in `eusuite/`; eusafe vault; family devices / look |
| §5.1 the morning | routines ([ROUTINES.md](ROUTINES.md)): R1 and family triggers built; Present / Change the home to come | R1–R4 |
| §5.2 places shared | euweather places carried (when the carrier is on); weather history **built, in the background** | family places list; eumaps saved places; location timeline in eumaps |
| §5.3 people | not started (open question 1) | |
| §5.4 verification codes | not started | rides the device link (L3) |
| §5.5 device link | **planned** ([DEVICE_LINK.md](DEVICE_LINK.md)); owner: eusync (Jim, 2026-11-18) | L0–L5 |
| §5.6–5.9 weather that acts, euview viewer, files that travel, reading | not started | capture and links are in place for them |
| §5.10 family search | not started | |
| §5.11 eusafe additions | not started (eusafe v1 stands alone) | |
| §5.12 housekeeping | `isEuFamily` and signatures **fixed**; one notification listener: open question 2 | |
| §10.2 concepts built twice | holding interruptions: **one owner now** (eumessages; euhome stopped following rooms); reminding: answer-later → eumeter reminder **built**; charts: one week-by-hour drawing **built** | people grid on the shared grid (stage 9), one device name (`eusuite/family/devices`), one theme setting |
| §10.3 plumbing | `eu-common` / `eu-desk` **built** (safe write, CSV, conflict names, matcher, single instance and socket) | moving every old copy onto them is gradual, done when each file is touched |
| §10.4 forks inside eumeter | checked 2026-11-18: **no phone/desktop result differs today**. Merged: `SatRule`, `PeriodUtils` (ui-core's was a strict superset) | `Filing`: move the app's object into ui-core so the desktop's hand-copied filing rules (`CabinetOps`) go; goal evaluator / `MetricConfigBridge` differ only by entry types; pulse button parts (the shared logo needs `LocalEumeterLogo` provided on the phone first) |
| §10.4 eumessages phone/desktop fork | not started | needed before eumessages is carried |
| §10.6 every app's own data page | eumessages Mirror, euweather history | the rest of the table |
