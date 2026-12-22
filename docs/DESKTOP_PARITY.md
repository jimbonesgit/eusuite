# Desktop parity: what the desktop has, app by app (2026-11-20)

Jim, 2026-11-20: "desktop version of course should be built but really
much less important for this app [eutime], but of course consistency
should have both always for all apps. make sure desktop in general across
apps seeing the updates and changes."

This page checks every app of the family, phone against desktop, for the
features that landed since 2026-11-14 (`git log --since=2026-11-14`,
`docs/ROUND_2026-11-17.md`, `docs/ROUND_2026-11-18.md`). Where something
is phone only on purpose, the reason is given. The last section is the
remaining work, ranked, with sizes.

**How this was checked.** By reading the code and the commits. Nothing
here has been run on hardware. "Same code" means the desktop compiles the
very files the phone does (ui-core, eu-look, eusafe-ui, eutime's
`core/` and `shared/`), so the two cannot drift apart.

**Grids** (FAMILY_UI.md §13, one grid everywhere) has its own column: does
every tile grid in the app's desktop program show with ui-core's
`PanelGridLayout` and arrange with `EditTileGrid` through a thin adapter?

## Summary

| App | Desktop program | Shares the phone's code | Grids (§13) | Recent phone work missing on desktop |
|---|---|---|---|---|
| eumeter | yes (`desktop/`) | ui-core, eu-look, core-sync | yes: `PanelGridLayout` + `EditTileGrid` (HomeEditGrid) | none of the ranked gaps left (routines, bell, capture door closed 2026-11-20) |
| eusync | yes (`eusync-desktop/`) | eusync-core | no tile grid | none found |
| euhome | no, on purpose | – | – | phone launcher (see below) |
| eumaps | no program; the web app runs in a browser | the web app is one code | no tile grid | Android-only background location |
| euview | inside eufiles desktop | ui-core `files/` viewers | – | Media3 player is Android's (desktop opens other media with the system's player) |
| eufiles | yes (`eufiles-desktop/`) | ui-core `filesmanager/` (all screens) | arranging: `EditTileGrid` yes; showing: own lazy band layout (`ArrangedGrid`), not `PanelGridLayout`, on both platforms | none: record navigator, nav drawer, Home-not-Cabinets, shared sort/view are the same files |
| euweather | **yes, new 2026-11-20** (`euweather-desktop/`) | euweather `core/` + `shared/` (every screen, the store), eu-look | no tile grid | the map (Explore), "Here" and location, widgets, telling while closed (see below) |
| eumessages | yes (`eumessages-desktop/`) | eu-common, eu-look | being redone by the eumessages agent | read state, multi-select, mark all read (in hand by the eumessages agent); SMS and Signal clients |
| eubrowser | yes (Firefox + our layer) | the layer | – | none known (see `eubrowser/CLAUDE.md`) |
| eumail | **yes, new 2026-11-20** (Thunderbird desktop + our layer, `eumail/desktop/`) | the layer's approach and the seam's shapes (the engine is Thunderbird on each side); eumessages' mail rules and screens (`eumessages/…/shared/`) | – | thread links aren't portable phone ⇄ computer |
| eusafe | yes (`eusafe-desktop/`) | eusafe-core, eusafe-ui (all screens) | no tile grid (the 24 words are a table, not tiles) | none: backups (Protect) are on the desktop and back up every running app that offers `backup` |
| eutime | **yes, new today** (`eutime-desktop/`) | eutime `core/` + `shared/` (tabs, stopwatch pieces, the editor, the data page), ui-core `ClockConfig` + `AlarmFormFields` | no tile grid | none but the ring itself (see below) |

## eumeter

| Feature (commit) | Phone | Desktop | Notes |
|---|---|---|---|
| Other people's sessions view only; several sessions in one room (cd076bd) | yes | yes | desktop `Ops.mayControl`, `SessionsHere`, RoomModeHeader in the same commit |
| Room banner New note; prepare the session survey before starting (5948c63) | yes | yes | desktop `RoomModeHeader`, `SurveyOps`, shared `ui-core/room/PreparedStartSurvey` |
| Icons, not words: log views, home and cabinet view toggles, drawer front page (ae75677) | yes | yes | desktop Home, Log, MetricData, PanelSettingsDialog in the same commit; `LogViewPick` shared |
| One family sort/view control (eb7cb30, FAMILY_UI §12) | yes | yes | `EuSortButton`/`EuViewToggle` in desktop Cabinets, Home, Quick notes; no bespoke sort control left in any desktop module |
| One edit mode, `EditTileGrid` (1e4885f, 3093707) | yes | yes | desktop `HomeEditGrid` is the thin adapter |
| Tones per app, "apply to all" (203c73f) | yes | yes | eu-desk `TonesPref`; every desktop app answers `tones` on its socket |
| Search ranks by fit and use; desktop history shows edits (c889fd2) | yes | yes | |
| Sealed backups for eusafe (6f5670e) | yes | yes | `backup` op on eumeter's socket (`DeskBackup`) |
| eufiles' record navigator asks (9c69e7d) | yes | yes | `FamilyRecordDesk` answers rename/move/archive/delete after eumeter's own confirmation |
| eutime's clock ops (d0ea45f) | yes | **yes, added today** | `desktop/store/ClockDesk.kt`; same patching code as the phone (ui-core `ClockConfig`, moved there from `app/` today) |
| "In eutime" in the metric editor (d0ea45f) | yes | **yes, added today** | MetricEditorScreen; opens `eu://eutime/item/<uid>` over eutime's socket or starts it with `--link=` |
| `clock-use` / `messages-use` / `weather-use` streams | yes | yes | desktop `FamilyUseFiles.STREAMS` reads all three |
| Routines R1 (352b075) and family triggers R2 (9bd6b04) | yes | **yes, added 2026-11-20** | Settings › Routines and the editor are the phone's screens, moved to ui-core `routine/RoutineScreens.kt` (+ `RoutineValues.kt`); `DesktopRoutineEngine` fires time slots (every 30 s while open, none older than 30 min) and family firings through the door, with the phone's derived entry uids; Ask steps notify and wait in the window (`RoutineAskHost`). Alarm triggers fire on the phone only (desktop alarms are a notification, never answered). eutime desktop offers its stopwatch triggers too (`core/Triggers.kt`, shared with the phone) |
| "Only in the bell", "always through" (c5de133, fc0baa7, 8941732) | yes (bell in euhome, switches in eumeter) | **yes, added 2026-11-20** | the listener is eumessages desktop (`Bell.kt`, it already watches the notification bus): keeps by eumeter's switches, closes takeable notifications the moment the desktop names them while only-in-the-bell (always, or a room's rule via `context.json`), holds its own deliveries, one "N came while you were in X" at the end. Every switch is eumeter desktop's (Settings › Notifications, `DesktopBell`), the bell is in its top bar; view and settings section are ui-core `bell/Bell.kt`, which the phone's TrayBell now uses too; rules eu-common `NotifBell`, history `BellBook`, wire `DeskBell`. **Closed 2026-11-20 (third pass):** "always through" per conversation in eumessages desktop (conversation menu › Notifications…, the phone's chooser word for word, and the multi-select bar), honoured by the desktop bell through `NotifBell.Through` (by key, or "t:" + name, so a conversation the phone carries matches what the computer's own program shows) and never held; one choice on both ends over the phone link (`notify` lines). While only in the bell holds, the desktop's do-not-disturb is on (`DndHold`: GNOME `show-banners`, prior value written before it changes, put back at the end, at exit and at the next start after a crash; no change on other desktops), and what must still show is posted critical (eumeter's alarms and reminders, eumessages' own for an always-through conversation). The bell is in the room banner too. **On purpose:** family programs' own notifications (eumeter's alarms and reminders) are kept in the bell but never closed: an alarm must always show (Bell.kt says so) |
| Capture `entry` from other apps (8c1cfba) | yes | **yes, added 2026-11-20** | `capture` on the door (eu-common `FamilyCapture`, the phone's extras): `entry` and `reminder`, asked in eumeter's window the first time (`CaptureAskHost`), "without asking" per app, listed and turned off in Settings › Family (`DesktopCapture`); the caller waits for the answer up to 10 min. **Rooms follow the phone's rule** (LogMetricEntryUseCase; closed 2026-11-20): while the room in view runs the person's own session, its metrics are offered too ("· in <room>") and an entry into one goes into that room's own store, stamped with the session, never the main record; a general metric stays general recording |
| Alarm ring sound picker (in progress by another agent) | yes | not needed | on purpose: on the desktop an alarm is one quiet notification and the phone rings (Jim, 2026-09-24) |

On purpose phone only: exact alarms and the ring service (the phone rings,
the desktop notifies), phone-use storage (Android usage stats), hosted
widgets and the launcher (euhome), the notification listener.

### A metric's data page: every figure opens the entries behind it (2026-12-06)

Jim, of eutime's data page and then "the other apps' data pages": "curious
about stuff it's saying and no way to get yet more info". eutime's pattern
(`core/Behind.kt`, `BehindPage`), for eumeter's entries, on the phone and the
desktop from one set of files. **Compiled and unit-tested, drawn off screen,
never on a device.**

- **Where:** the choice of entries is plain Kotlin, ui-core
  `data/DataBehind.kt` (`dataBehind(figure, input)`, tested by
  `DataBehindTest`: for every view the entries add up to, or are, the
  figure). It takes them with the functions the view draws from
  (`numericEntries`, `bucketEntries`, `periodFigures`, `holds`, the alarm
  rule). The views (`MetricDataViews.kt`) name what was tapped
  (`onFigure`); one page shows it on both (`DataBehindPage.kt`). The hosts
  keep what was tapped, not the answer, so an entry edited from the list is
  at once the entry shown.
- **The page:** the figure's name, a sentence or two on how it was worked
  out, "N entries · total / average as fits", then the entries newest first
  as the list under the views writes one (when, value, note, annotation,
  tags), each with what the figure took from it: how long it held, the
  running total after it, met goal or not, when the ring was turned off.
  Period figures list their periods as headings ("Nov 5 · sum 8 · met
  goal"). A row's time or pencil opens the host's own entry editor (not for
  alarm rings, as in the list). Copy puts the whole page on the clipboard.
  Back on the phone and Escape or the back button on the desktop close it
  first; the data page is where it was left.
- **Untouched until tapped:** one line is new, "Tap any figure, bar or
  square to see the entries behind it."

| View | What opens what |
|---|---|
| Alarm | rings: every ring. answered / missed: those rings. avg response: the answered rings with a response time (missed ones left out). The typical turn-off line: each answered ring with its turn-off moment (ring + response); the sentence says it is a plain average of clock times |
| Event number, each entry | entries, total, avg/entry: every numbered entry (a reset is none of them). largest: the entry or entries that are it. The line and "running total": the entries it draws (the newest 120), each with the total after it. A week square: the entries logged in that hour of the week, on the clock of where each was logged |
| Number that holds, each entry | latest: the newest entry. avg over time: every entry with how long it held (value × time ÷ whole time). min / max: the entries that are it. met goal: every entry marked met or not (it counts entries, not time). The line and "last 90 entries": the entries it draws |
| Number by period / day / week / month | a bar, and the first and last date under the chart: that period's entries (the bar is the chosen Sum / Avg / Last / Min / Max of them). periods, x/period, met goal: every period as a heading with its figure and its entries. highest: the period or periods that are it. The sentence says that a period with nothing logged is left out, not counted as zero |
| Yes/no that holds | time yes / time no: those entries with how long each held, and the share of the whole time. switches: the entries that changed the answer. yes for / no for: the run of the standing answer, from the entry that last changed it to the newest (since 2026-12-07; the sentence says which entry it counts from and how many only repeated the answer). A stretch of the band: its entry. The caption: every entry with its time |
| Yes/no as events | yes, no: those entries. yes rate: all of them. current run: the newest entries with the same answer. The dots: the newest 30 answers |
| Yes/no by period | a bar: that period's entries (the bar counts the yes ones). periods, met goal / periods with a yes: every period marked. yes total: the yes entries, period by period |
| Text that holds | a value's row: its entries with how long each held and the share. The caption: every entry with its time |
| Text as events | a value's row: its entries. "+ N more values": the values the list leaves out, each with its entries |
| Text by period | a bar: that period's entries. periods, entries, met goal: every period with its entries |

Two things came up while writing the sentences. **"Last" was the period's
oldest entry**: both hosts hand the views their entries newest first and the
bucket read the last of that list; a bucket now puts its entries in time
order itself (`bucketEntries`, tested). **"yes for / no for" counted from the
newest entry**, so an entry repeating the standing answer restarted it.
**T5, built 2026-12-07:** it counts from when the answer last CHANGED, the
first entry of the unbroken run of the newest answer (`standingSince` in
`MetricData.kt`; the chip and the rows behind it read the same start). The
rows behind it are the whole run, newest first, and their held times add up
to the figure. The data page is the only place that shows this length: a
tile's "freshness" ingredient is a different thing (time since the newest
entry, whatever it said) and is unchanged, and no tile or widget writes
"yes for".

Covered by the same work, being metric data pages: the phone-use,
messages-use, clock-use and browser-use metrics (on the desktop their
entries are read from the sealed day files, as for the list under the views).

**T7, built 2026-12-07** (compiled, unit-tested, drawn and clicked off
screen; never on a device): the same for a session's "During it" line and
for the period reports.

*During it* (ui-core `data/SessionUse.kt` `behind`, `SessionDuringLine.kt`;
phone `SessionDetailScreen`, desktop `LogScreen`). The summary keeps the
events it was counted from, and every figure is a door, in the accent:

| Figure | What opens |
|---|---|
| screen on | each stretch the screen was on with a part inside the session, with that part; a stretch reaching outside says its whole span too. Total to the second (the line shows whole minutes) |
| N unlocks | each unlock from the start up to, not including, the end |
| N messages arrived | each arrival, by app, most first: the app and the moment only |
| an app under More | that app's stretches, as for the screen |
| an app's messages under More | that app's arrivals |

The rows are phone-use events, not entries, so no row opens an editor.
Moments are written on the session's own clock. More stays as it was left
when coming back.

*Period reports* (ui-core `data/ReportBehind.kt`, `PeriodReportView.kt`;
phone `PeriodReportsScreen`, desktop `LogScreen`). A report is stored text;
each metric's bold figure ("Total: …", "N / M yes", "N entries") is now a
door. The entries are chosen as the report writer chose them: the metric's
entries from the period's start (the anchor's last occurrence at or before
the report's stamp) to the stamp, both included, resets and summaries left
out. The figure is worked out again from the entries as the record holds
them now; where it no longer matches the written one (an entry added,
changed or removed since) the sentence says both. The metric is found by
the heading as written (name and unit); of several written alike, one that
still has the report's anchor. A figure stays plain text when nothing can
be shown: a report from before anchors were kept (its period is unknown), or
a metric that no longer exists. On the phone the report's dialog is as it
was (now selectable) and Back from the entries lands on it. On the desktop
a period report's log row gains **Open**: the whole report as a page, where
the row shows three lines; the row's own click (edit) is unchanged. Not
done: the phone log's inline expansion of a report stays plain text; the
doors are in Period reports.

## eusync

Desktop exists. The carrier for `eusuite/` (55d1d7b) was wired into both
runs. No grids, no list controls in question. No gap found.

## euhome — phone only, on purpose

euhome is the Android launcher side of eumeter: home-screen accesses, the
bell, quick settings, hosted widgets, the brightness switch. A desktop
already has its own shell; eumeter desktop's home and its tray are the
desktop's equivalent. The one thing that should cross over is the bell's
"only in the bell" (see eumeter above).

## eumaps

The web app (`eumaps/`) is the desktop version: it runs in any browser,
eubrowser included. The Android app wraps the same web code. Phone only on
purpose: background location for "record where I go" (444d7b3, 25eff48)
and starting again after a restart are Android services.

## euview

On the desktop, euview's viewers live inside eufiles desktop (ui-core
`files/FileViewers`, `FormatViewers`), as `EuApps.EUFILES` says. The
Media3 video player (d6778a8) is Android's; the desktop hands media to
the system's player. `docs/EUVIEW.md` says what is built.

## eufiles

Everything on the desktop is the phone's own screens (ui-core
`filesmanager/`), so the record navigator (9c69e7d), the nav drawer, Home
notes shown under Home (99db1df), the shared sort/view, and arranging with
`EditTileGrid` (1e4885f) are all there by construction. eumeter desktop
answers the navigator's asks (`FamilyRecordDesk`).

**Grid gap (both platforms).** `ArrangedGrid` arranges with `EditTileGrid`
but SHOWS a folder with its own lazy layout of row bands, not
`PanelGridLayout`. It was made lazy because a folder can hold thousands of
files, which `PanelGridLayout` (one Layout, every child measured) doesn't
handle. Under §13 the two should be one; this needs either a lazy mode in
`PanelGridLayout` or Jim's word that a folder view may stay lazy. Not
changed here: `filesmanager/BrowseScreen.kt` was being edited by another
agent today.

## euweather

**Desktop built 2026-11-20** (`euweather-desktop/`), on the phone's code:
`core/` (parsing, graph, tables, explorer, plots) as before, and every
screen moved from the phone module into `euweather/…/shared/` — the
forecast page with its graph, chips and days, the folds, Climate, Explore
(Data with its tables and plots, Climate, Models, Around), Places, Add a
place, Settings, Source and numbers, the models' scores — plus the `Store`.
Both compile that folder. What the platforms do differently is one
interface, `shared/Host.kt` (`WeatherHost`), given at the root: the phone's
`PhoneHost` (location and its permissions, notifications and the
background job, widgets, the map's WebView, the share sheet and the
system's file picker, Back) and the desktop's `DeskHost` (Escape for Back,
the save dialog, the desktop's notifications). The store's settings go
through `StorePrefs` (the phone hands SharedPreferences over as they are;
the desktop keeps the same keys in `~/.local/share/euweather/euweather.properties`,
beside the kept answers in the phone's file names). The phone's JVM tests
run on the desktop module too, against the same captured answers.

| Feature | Phone | Desktop | Notes |
|---|---|---|---|
| Forecast graph, model lines and chips, days and day detail, every fold | yes | yes | same files |
| Climate, the models' scores (reanalysis or a thermometer), Around, Source | yes | yes | same files |
| Explore › Data: sortable, filterable tables, compare places, custom plots, CSV | yes | yes | CSV: copy, or save through the system's save dialog; no share sheet on the desktop |
| Places (drag to order), add by name | yes | yes | |
| Fetching: same services, caches, manners | yes | yes | the same code: kept answer per place, renewed past 30 min, never twice within a minute by hand, extras only while their line is on. "Coming back" = the window gaining focus, and once an hour while left open |
| Your conditions; Tell me (rain, frost, a window) | yes (also while closed) | while open | worked out from each fresh forecast (`alertsDue`, told-once memory shared), said by the desktop's own notification (gdbus, as eutime's) |
| Weather history + "Let eumeter record these" | yes | yes | `use` on the desktop socket behind the same two switches (`DeskUse`); kept only from what the open app fetches |
| Carry places with eusync | yes | yes | `~/.local/share/euweather/carry/`, which eusync desktop picks up (`DeskSuite`); the switch shows when eusync desktop is installed |
| Backups for eusafe | yes | yes | `backup`/`restore` on the socket (DeskBackup); the folder whole (settings included), less the service's own answers, as on the phone |
| Tones, theme | yes | yes | eu-desk `TonesPref`, Settings › Appearance |
| Family link `eu://euweather/place/<spot>` | yes | yes | `open` on the socket, or `--link=` at start |
| Turning pages | swipe | the page marks in the bar, Ctrl+PageUp/PageDown | |
| Explore's map (radar, satellite, hold a spot) | yes | **no** | the phone's map is a WebView over eumaps' base; Compose Desktop has none. Explore opens on Data |
| "Here" / Use my location | yes | no, on purpose | a computer has no position worth asking for; places are added by name |
| Home-screen widgets, "Put on home screen" | yes | no, on purpose | phone launcher things |
| Telling while closed, history while closed | yes | no, on purpose | no background job on the desktop |

eumeter desktop's `DesktopFamilyUse` asks euweather desktop's `use` as it
asks eutime's (one list of streams, `SOURCES`): the same sealed
`weather-use/<writer>/<date>.csv` files and the same metrics and uids as
the phone; euweather not running or its switches off writes nothing.

## eumessages

Desktop exists (the notification bus inbox, sending through windowless
eubrowser and the own messengers). The eumessages agent is doing read
state, multi-select, mark all read and the tile grid on both, so this
audit leaves eumessages alone. On purpose phone only: being the default
SMS app (Android telephony), and the Signal linked device for now.

**2026-12-22, the computer caught up:** Answer later, Send later and the wait
with Undo, rounds, the mirror, the phone's menu and Appearance words, "Also
in", people first in a search (both). The side-by-side list, what is shared,
what the computer still lacks and what was never tried in a real window:
docs/EUMESSAGES_CLIENTS.md, "The computer caught up with the phone".

**Second round, the same day:** a long conversation by pages, a picture full
size, a file attached and files or words dropped or shared in, "Also in
eumeter's reminders", the Messages switch, Notifications passed over, "Let
eumeter record these" (eumeter's desktop reads `messages-use` now), Earlier
messages from a file, the picture behind and classic motion, and a
conversation's program held in the window through eushell (Jim: "desktop can
hold windows of other apps just like how mobile can in app specific views").
Not built because the computer has no source or client for them: Edited /
Deleted marks, suggested replies, sending a reaction, the linked Signal
device's doors. The table is in the same section.

## eubrowser

Firefox plus our layer on both. Governed by `eubrowser/CLAUDE.md`; no gap
found from the recent rounds.

## eumail

Thunderbird plus our layer on both (`docs/EUMAIL.md` §9, `eumail/CLAUDE.md`).
The desktop (2026-11-20) is built like eubrowser desktop: Mozilla's build
untouched, own profile/name/icon, family colours, quiet defaults, and the
family door `eumail.sock` (`accounts`, `inbox`, `search`, `show`, `open`:
the phone seam's shapes) through a MailExtension + native messaging.
Headless end-to-end test passes on Thunderbird 160.0; never on Jim's
screen. **eumessages desktop shows its mail** (2026-11-20, was #8): see
EUMAIL.md §9. Left: desktop thread ids are Message-IDs, phone ids are
Thunderbird-for-Android references, so a thread link only opens on the
side that made it.

## eusafe

The desktop runs the phone's screens (eusafe-ui) over the same core.
Backups (Protect, 6f5670e, ded87ae) are on the desktop: `DesktopProtect`
asks every running family app that offers `backup` over its socket
(eumeter, eumessages today). Phone only on purpose: the Android autofill
service (the desktop fills through eubrowser's bridge instead).

## eutime

**Built today (stage C5).** `eutime-desktop/`: Clock · Alarms · Timers ·
Stopwatch, in the phone's order, on the phone's code:

- `eutime/src/main/kotlin/com/eumeter/euclock/core/` (time maths, laps,
  pauses, own alarms, file formats) and `…/shared/` (the Clock, Alarms and
  Timers tabs, the stopwatch card, lap lines, name-and-tags dialog,
  history) are compiled by the phone module AND by eutime-desktop as
  source. Moved there from the phone's files today, not copied. The
  screens reach "everything that rings" through one interface, `Clocks`
  (the phone's `Ringing` answers it, and the desktop's `DeskClocks`).
- With eumeter desktop running, every alarm, timer and reminder is
  eumeter's, listed and changed over eumeter's family socket with the
  phone's ops (`clock-list`, `clock-edit`, `clock-arm`, `clock-delete`,
  `clock-timer`, `clock-answers`), answered by `desktop/store/ClockDesk.kt`
  with the same ui-core `ClockConfig` the phone's ClockDoor uses.
- **One engine.** eumeter desktop already notifies for its alarms and
  reminders (ReminderTicker: one native notification each, the phone
  rings) and counts its timers (DesktopTimers). eutime desktop notifies
  for nothing of eumeter's. Without eumeter running, eutime keeps its own
  plain alarms and timers (the phone's `own.json` format) and notifies for
  them while it is open; when eumeter starts they are handed over to it,
  as on the phone.
- Stopwatches keep the phone's two clocks: the wall clock and the kernel's
  boot time (`/proc/uptime`, which counts through suspend), told apart by
  the boot id.
- `install-desktop.sh eutime`; a menu entry (`eutime.desktop`, WM class
  pinned like its siblings); mark C2 rendered from the launcher drawable to
  `eutime-desktop/src/main/resources/eutime-icon.png`.
- `eu://eutime/item/<uid>` opens an item's editor (eumeter desktop's "In
  eutime").

Missing on the desktop, compared with the phone:

| What | Why | Size |
|---|---|---|
| Ring sound row in the editor | on purpose: the desktop has no ring (no `LocalRingSoundRow` provided, so the shared fields draw no "Ring sound"); an alarm's sound is kept as it is | – |
| "Manage in eumeter" opens the reminder manager | eumeter desktop's `open` ignores `do=` today and shows the item's history/data | S |
| A ring that snoozes | on purpose: on the desktop alarms are one notification, the phone rings | – |

## Pickers, edit modes, list controls: the whole family

- **Sort and view:** every list control found in the family is
  `EuListControls` (eumeter phone and desktop, ui-core cabinets and
  filesmanager, eutime, eumessages). No bespoke sort bar was found in any
  desktop module.
- **Edit modes:** eumeter phone, eumeter desktop and eufiles (both) arrange
  with `EditTileGrid`. No other app arranges tiles.
- **Choosers:** `FoldedGroups` is used by eumeter phone (log, organise,
  routines), eumeter desktop (backfill) and ui-core's `ExistingItemPicker`.

## Remaining work, ranked

| # | What | Apps | Size |
|---|---|---|---|
| 4 | `ArrangedGrid`'s showing mode onto `PanelGridLayout` (needs a lazy mode, or Jim's word that folders stay lazy) | ui-core (eufiles both) | M |
| 9 | euweather desktop: Explore's map (needs a web view in Compose Desktop, or the map drawn natively) | euweather | L |

## Fixed in this pass (2026-11-20)

Fourth pass (was #8; compiled and unit-tested against a fake eumail door, never on Jim's screen):

- **eumessages desktop shows eumail's mail**, as the phone does. One copy of the rules and screens: `eumessages/…/eumessages/shared/` (`MailView.kt`: the three choices, the door's shapes, the mix, the links, the words; `MailParts.kt`: a thread's row, Settings › Mail's choices, "Which inboxes") is compiled by the phone as part of its sources and by `:eumessages-desktop` as a source folder; the phone-only side rules (which kind of the phone's store a side lists) are `MailSides.kt`. The desktop's `DeskEumail.kt` asks `eumail.sock` (`accounts`, `inbox` with `max`/`only`, `search` with `words`/`max`, `show`) off the window's thread, again on any change, a paused search, and each minute; nothing is written down (a test checks the folder). Settings › Mail (shown once eumail is on the computer): how mail shows (one place / two sides / mail stays in eumail) and which inboxes, under the phone's pref names. Two sides = the phone's Messages | Email tabs; the Email side lists eumail's threads, then mail programs' own notifications ("From mail apps' notifications"), with the family's sort control (Date, From, Subject: shared `MailSortBar` on eu-look `EuListBar`, which the phone's Email side now has too). Search reaches eumail too ("In eumail"). A click opens the thread in eumail, a right click offers Reply and Write to; the top bar's pen writes a new mail — all `eumail --link=eu://eumail/…`. eumail closed: "eumail is closed — Open". Without eumail the inbox is as before (one list, mail programs' notifications in it).

Third pass (what the second left; compiled and unit-tested, nothing on hardware):

- **"Always through" on eumessages desktop** (was #1): the setting, the bell honouring it, carried phone ⇄ computer over the link. Matching: the phone's conversations reach the computer under the phone's own (pkg, key), so the same row is meant; a conversation the computer alone hears is keyed "t:" + its name, and the bell matches by name too. A conversation only one side knows keeps its own setting.
- **Captures follow the room rules**: `DesktopCapture` + `FamilyDoor.captureRoom` (set by the room banner); `DesktopCaptureTest`.
- **No flash while only in the bell**: GNOME do-not-disturb held and put back (`eumessages-desktop/…/Dnd.kt`); `DeskBell.DND_HELD_FILE` tells eumeter desktop to post its alarms critical meanwhile. Not tried on a live GNOME session: that critical banners show through do-not-disturb is GNOME's documented behaviour, unverified here.
- **The bell in the room banner** (ui-core `BellButton` through `DesktopTrayBell`), beside the gear, as on the phone.
- **eutime desktop backups carry `~/.config/eutime`** under `settings/` (eu-desk `DeskBackup.stage/applyPending` take an optional settings folder; older backups still restore).

Third pass (was #6; compiled and unit-tested, nothing on hardware):

- **eutime's editor is one file** (`eutime/…/shared/Editor.kt`): the phone's
  editor on ui-core `AlarmFormFields` / `TimerFormWithSound`, eumeter's own
  checks and auto-names, the On switch, the reminder's one time, the delete
  ask. Only `EditorPlace` differs per platform: the "whose alarm" line
  ("In eumeter's record — … eumeter notifies for it here; the phone rings
  it." / "eutime's own: eumeter isn't running …"), 12/24 h, how eumeter's
  pages open (seam link / family socket). `DeskEditor.kt` is gone.
- **The data page is one file** (`shared/ClockData.kt`, `ClockDataPage`):
  `ClockUse.summary`, `EuWeekHours`, alarm answers, "Let eumeter record
  these", CSV export (phone: share sheet; desktop: the system save dialog).
- **`clock-use` from the desktop:** eutime desktop answers `use` on its
  socket while the switch is on (`DeskUse`, off by default; runs and laps,
  the desktop's own engine only notifies); eumeter desktop asks hourly, a
  day at a time, and seals `clock-use/<writer>/<date>.csv` with the phone's
  rule, metrics and uids (`desktop/store/DesktopFamilyUse.kt`, tested), read
  by `FamilyUseFiles` as before.

Second pass (the four ranked gaps; compiled and unit-tested, nothing on hardware):

- **Routines on eumeter desktop** (was #1): shared screens + engine, above.
- **The bell on the desktop** (was #2): eumessages desktop listens, eumeter desktop holds the switches and shows it; the phone's TrayBell draws with the same ui-core view.
- **Capture door** (was #3): `capture` on eumeter desktop's socket; **eutime desktop "Give to an eumeter metric"** for runs, laps and "when it stops" (`DeskGive.kt`), as on the phone.
- **eutime backups** (was #7): phone `FamilyOffers.backup/restore` (EuBackup, staged, applied in the new `EuclockApp`), desktop `backup`/`restore` on its socket (DeskBackup, applied at start). eusafe's Protect now reaches eutime on both.

First pass:

- eutime desktop built (above).
- eumeter desktop answers eutime's clock ops, with the phone's code.
- ui-core `ClockConfig`: the phone's ClockDoor and the desktop's ClockDesk
  build each item, each new item and each quick timer from one place
  (`itemOf`, `newConfig`, `newName`, `quickConfig`, `answerOutcome`).
- eumeter desktop's metric editor has "In eutime" for alarms, timers and
  reminders, as the phone's has.
- `EuApps.EUTIME` names its desktop program, so eumeter desktop's family
  tiles and the tones "apply to all" reach it.
