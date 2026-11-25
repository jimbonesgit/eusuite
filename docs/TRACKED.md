# What is recorded (FAM-8, 2026-11-23)

Jim: "somewhere either eumeter eusync or both there should be an easily
available what's being tracked manager that shows and has switches for all
the data across apps, location to weather to all."

**Where it is.** eumeter › Settings, first row: **What is recorded**. The
same page on the phone and the computer (ui-core `tracked/Tracked.kt`, the
rows from `app/…/settings/TrackedScreen.kt` and
`desktop/…/store/DesktopTracked.kt`). Also found by home search ("tracked",
"privacy", "location", "weather"…), opened by the family link
`eu://eumeter/page/tracked`, and eusync's phone Settings has a row to it.

**What it is not.** It owns no setting and changes no default. Every switch on
it is the very switch in the app that keeps it ("the switch flipped IS
consent"; no second opt-in). A switch it cannot really turn is never drawn as
a switch: it shows how it stands (when that can be read) and opens the app.
Rows for apps not installed are not there. Grouped by kind of data, in a fixed
order, never by app, never by the alphabet.

## 1. Every kind of data, and the switch that governs it

"Record" = eumeter's record folder (the one eusync may carry). "Default" is
the state on a fresh install.

### Where you are

| Kind | App | Kept where | Leaves the device, to whom | Switch today (file · key) | Default |
|---|---|---|---|---|---|
| A line of where you go | eumaps (phone) | eumaps, on the phone only | no | eumaps prefs `location_record` · `on` (Settings › Record where I go) | off |
| Arriving at / leaving saved places | eumaps → eumeter routines | place id + name + moment only, in eumeter's routine run | no | eumaps prefs `family_places` · `on` (Settings › Saved places for eumeter's routines) | off |
| "Here" follows the phone (open app) | euweather | euweather prefs, rough place (~1 km) | yes, see Weather below | euweather prefs `here_follows` | on (asked by Android on first use) |
| Rough place with the app closed | euweather (phone) | euweather | yes, see Weather | euweather prefs `history_follow` (Settings › Weather history) | off |

eumeter itself records no location (it holds no location permission).

### Phone / computer and app use

| Kind | App | Kept where | Leaves | Switch | Default |
|---|---|---|---|---|---|
| Screen-on stretches, unlocks, time per app | eumeter, read through euhome's usage access | record `phone-use/<writer>/<date>.csv` | only with the record (eusync / Android backup) | eumeter DataStore `phone_use_enabled` (Settings › Record phone use) + Android "Usage access" for euhome | off |
| Phone use shown in a room's sessions | eumeter | nothing written into the room | no | the room's `HouseRules.sessionWindow` (room config) | off |
| App blocks a routine started | euhome → eumeter | record rows | with the record | Android Accessibility grant for euhome (read: `Euhome.blockingOn`) | off |
| Pages visited, downloads, bookmarks, time open, trackers blocked | eubrowser → eumeter (desktop) | record `browser-use/` | with the record | eumeter desktop `BrowserUseFiles` choice (`~/.local/share/eubrowser/eumeter/request.json`; Settings › eubrowser) | off |
| Apps allowed to add entries/reminders without asking | eumeter | eumeter prefs `family-capture` (phone), `family-capture.json` (desktop) | no | revoke per app (Settings › Family) | none allowed |
| Audio recordings | eumeter | record | with the record | none: each recording is started by hand | — |
| Sessions (rooms) | eumeter | the room's folder | with the room if shared | none: started by hand | — |

### Messages and notifications

| Kind | App | Kept where | Leaves | Switch | Default |
|---|---|---|---|---|---|
| Every notification held in the bell | eumeter's switch; euhome (phone) / eumessages (desktop) listens | on the device, two weeks at most | no | phone prefs `family-bell` (`TrayBellModel`); desktop `bell.json` (`DesktopBell`) · `always` | off |
| A copy of what arrives, kept in the bell | same | same | no | same file · `keep` (none / conversations / all), a choice not a switch: the page shows it and opens Settings | none |
| Held during a room's sessions | eumeter | — | no | the room's `HouseRules.onlyInBell` | off |
| Which apps have a notification (dots) | euhome | in memory, names of apps only | no | Android "Notification access" for euhome | off |
| Chats and texts | eumessages | eumessages' own store | yes: through the services linked there | Android "Notification access" for eumessages; its own clients linked one by one | off |
| When messages arrive (time + app, never who/what) | eumessages → eumeter | record `messages-use/` | with the record | eumessages prefs `shareWithEumeter` (Settings › Mirror › Let eumeter record these) | off |

### Weather

| Kind | App | Kept where | Leaves | Switch | Default |
|---|---|---|---|---|---|
| The weather you lived through (hourly, no coordinates) | euweather | euweather | no | euweather prefs `history_keep` | off |
| The same hours in eumeter | euweather → eumeter | record `weather-use/` | with the record | euweather prefs `history_offer` (needs `history_keep`) | off |

### Time

| Kind | App | Kept where | Leaves | Switch | Default |
|---|---|---|---|---|---|
| Stopwatch runs, laps, timers (with names) | eutime → eumeter | record `clock-use/` | with the record | eutime prefs `euclock` · `shareWithEumeter` (Data › Let eumeter record these) | off |

### Files

| Kind | App | Kept where | Leaves | Switch | Default |
|---|---|---|---|---|---|
| Lists of linked folders (names, sizes, dates) | eufiles | record `eufiles/inventory/` | with the record | connecting eumeter's folder in eufiles (no single switch) | not connected |
| Files you opened (recents) | euview | euview, on the device only | no | euview prefs `keep_recents` (phone); desktop `Session.keepRecents` | on |

### Sync and backups

| Kind | App | Kept where | Leaves | Switch | Default |
|---|---|---|---|---|---|
| Your record and shared rooms | eusync | the Drive / server chosen in eusync | yes, to that Drive or server | eusync's room registry (`rooms.json`, kind `main`); read by eumeter through eusync's `carrier` offer (phone) / `EusyncCarried` (desktop) | not set up |
| Saved weather places carried | euweather | `<record>/eusuite/` carry folder | with eusync | euweather `carryEnabled` (Settings › Your other devices) | off |
| Android device backup of the record | eumeter | the Google account's device backup | yes, to Google | eumeter prefs `android_backup` · `cloud_ok` | off |
| Sealed backups of family apps | eusafe | the folder chosen in eusafe | wherever that folder is | eusafe Settings › Protect (per app) | none |

### What leaves this device

| What | App | To whom | Switch |
|---|---|---|---|
| Nothing | eumeter | — (no INTERNET permission) | — |
| A place's coordinates, rounded to ~1 km, per forecast | euweather | Open-Meteo (no account); map, radar, satellite from OpenFreeMap, RainViewer, NASA | none beyond choosing places |
| Map areas looked at, searches | eumaps | OpenFreeMap tiles, OpenStreetMap search servers; routes/transit only to servers agreed in its settings | per-server agreements in eumaps |
| Messages sent and received | eumessages | the linked services (Signal, the carrier for SMS; WhatsApp Web on desktop); the paired computer over Bluetooth | linking each one |
| Mail | eumail | the person's own mail providers | accounts set up there |
| Browsing | eubrowser | the sites visited | — |
| The record | eusync / Android backup | as above | as above |

## 2. The page's rows

Phone rows: `TrackedViewModel.rows()`; computer rows: `DesktopTracked.load()`.
Each row is one of:

- **Switch** — eumeter's own setting, turned through the same call Settings
  uses (phone use, bell hold, room rules, capture consents, Android backup,
  eubrowser's choices on desktop), or another app's switch turned through the
  family door when that app offers it (§3).
- **Elsewhere** — how it stands, when readable, and "Open <app>". Used for
  Android-granted accesses (eumeter may not grant them), for choices that are
  not on/off, and for app switches not yet offered over the door.

The page reads every row again after each flip and whenever eumeter comes
back to the front (another app may have turned one meanwhile).

## 3. The family op for an app's own switches

eu-common `FamilySwitches`, eu-seam `EuSwitches` (phone provider methods),
eu-desk `DeskSwitches` (desktop socket ops):

- `switches` → `[{"id":"…","on":true}, …]`, every switch the app lets eumeter see.
- `switch` with `id=on|off` → turns one, answers the list again.

Phone: answered only to eumeter's package. Desktop: the person's own socket
(0700/0600), as every other op. An app that doesn't answer is shown as
**Elsewhere** — never a dead switch.

## 4. Each app's switches over the door

Each app adds `EuSwitches.OPS` to its offers and answers with
`EuSwitches.answer(method, arg, caller, offers)` (phone) /
`DeskSwitches.answer(op, req, offers)` (desktop), each `Offer` wired to the
getter and setter its own settings screen uses. A switch one per app or per
program carries its own `name` (`FamilySwitches.State.name`), since eumeter
can't know those ids beforehand. Answered since 2026-11-23 (second pass;
compiled and tested, not yet on hardware):

| App | id | Its setting | State |
|---|---|---|---|
| eumaps (phone) | `location_record` | `LocationRecorder.setWanted` (starts/stops the recorder, as its own switch) | live (`MapsSwitches`). Turned on from eumeter it records once Android allows location "all the time"; eumaps' Settings says what is missing |
| eumaps (phone) | `routine_places` | `PlaceTriggers.on` — kept by the page (`web/src/family.js`) | live: turned on the phone side at once (`PlaceTriggers.setFromFamily`), the page takes it when it next opens or comes to the front (`followFamilyPlaces`); until then the page's older value is not handed back over it |
| euweather (phone) | `here_follows` | `Store.hereFollows` (`Store.useHereFollows`, new: off stops following and keeps the page; the app's own way off is removing "Here") | live |
| euweather (phone) | `history_follow` | `Store.useHistoryFollows` | live (the background location grant stays euweather's to ask) |
| euweather | `history_keep` | `Store.useKeepingHistory` | live, phone and desktop (`WeatherSwitches`) |
| euweather | `history_offer` | `Store.useOfferingHistory` | live, phone and desktop |
| euweather | `carry` | `Store.useCarrying` | live, phone and desktop |
| eumessages (phone) | `use` | `Store.shareWithEumeter` | live |
| eumessages (desktop) | `from:<source>` (named) | Settings › Messages come from (`Store.setIncluded`) | live (`DeskSwitchOffers`); one row per source on eumeter's computer page |
| eumessages (desktop) | `other:<program>` (named) | Settings › Other programs that notify (`on.desktop:<program>`) | live; one row per program heard |
| eutime | `use` | `Prefs.shareWithEumeter` (phone), `DeskPrefs.shareWithEumeter` (desktop) | live, both |
| euview | `keep_recents` | `Library.changeKeepRecents` (phone; euview's door opened for this), `Session.changeKeepRecents` (desktop) | live, both; turned on the open window's own library, so a list it held can't be written back |
| eusafe | `<app>` (named, one per app that offers a backup) | Settings › Protect, per app (`ProtectRunner.update`, `ProtectSwitches`) | live, both. On only when eusafe's backup keys are on the device (eusafe unlocked once with Protect in use); else it stays off. The first backup follows soon (phone: a one-off ProtectWorker; desktop: what is due) |
| eusafe | `carry` | Protect › Carry with eusync | live, both |
| eusync | `runs` | Settings › Runs on its own (`paused`, inverted) | live, both; a new row "eusync runs on its own" (shown only when eusync answers). Carrying the record itself is set up in eusync (account, folder) and stays "Elsewhere" |
| eufiles | — | — | not a switch: writing folder lists is governed by connecting eumeter's folder, which also governs backing up with eusync and browsing the record; a separate "share folder lists" switch would be a new eufiles setting (question for Jim, §5). The row stays "Elsewhere" |
| euhome | — | — | nothing: its accesses are Android's grants; eumeter can only open the list |

Until an app answers (an older install), its rows show the state where it
can be read and open the app (`Tracked.theirs`: a switch only when the app
answered). On the desktop only a running program answers.

## 5. Open questions

- eufiles: a switch of its own for "share folder lists through eumeter's
  folder" (default on, today's behaviour), apart from connecting the folder?
  Not made: it would be a new eufiles setting.
- euweather `here_follows` turned off from eumeter keeps the "Here" page
  (it just stops moving); in euweather the way off is removing "Here".

- eusync desktop has no Settings rows list (its settings are a fold on the
  main window); a line there pointing to eumeter's page is left for that app's
  owner.
- Should the page also offer the record-wide synced settings (home layout
  across devices)? Left out: layout is not data about the person.
