# eutime: the family's home for time (recommendation and plan, 2026-11-18)

**Renamed 2026-11-22: this app was euclock** (Jim: "eutime for euclock too
would remove the room for error on both sides", beside eulock → eusafe). What
changed: the name people see, the modules (`eutime/`, `eutime-desktop/`), the
desktop package and program (`eutime`), the family name (seam authority
`com.eumeter.eutime.family`, `eu://eutime/…`, the socket `eutime.sock`). What
did NOT, on purpose: the Android application id, namespace and Kotlin package
`com.eumeter.euclock` (the phone sees an update of the same app, with its
alarms and stopwatches), the phone's prefs file `euclock`, the desktop
settings file name `euclock.properties`, and the `euclockQuick` key in
eumeter's record. Old names still read: `eu://euclock/…` links open here, a
routine or consent kept under "euclock" is eutime's (`EuApps.FORMER_NAMES`),
and on a computer `~/.config/euclock` and `~/.local/share/euclock` are
renamed to `…/eutime` at the first start (eu-desk `OldHome`). Below, the name
is written as it is today throughout, also where words said before the
rename are quoted; they said "euclock" then.

Jim, 2026-11-18: "Should alarms and stopwatches be a new euclock app? …
the richness couldn't really be done in tiles, and eumeter loses nothing
if the apps talk well to each other, so I think I'm sold on euclock getting
separated."

**Recommendation: yes, build eutime, with one line drawn carefully.**

- **eutime owns** the *time-keeping you do*: stopwatches (several at once,
  laps), quick timers, a clock face, and one place that shows every alarm,
  timer and reminder.
- **eumeter keeps** the *ringing engine* for its ALARM, TIMER and REMINDER
  metrics. That engine was hard-won (the silent-alarm incident of
  2026-10-27: exact alarms, the ring service, boot safety). An alarm must
  ring regardless, and moving that engine buys nothing. eutime creates and
  edits alarms through eumeter when eumeter is installed, and reaches its
  ringing through the seam.
- **Standalone first** (INTEGRATION.md §10.1): without eumeter, eutime
  keeps a plain alarm and timer of its own, so it works alone. With
  eumeter, its own plain one steps aside and eumeter's engine does the
  ringing. There is never a second ringing engine on a phone that has both.
  *(Narrowed 2026-11-22, §11: a timer started once is rung by eutime's own
  engine in both cases, so that it makes nothing in eumeter's record. Each
  thing is still rung by exactly one engine.)*

## 1. What eutime does

| Area | What |
|---|---|
| **Stopwatches** | Start one with a tap; start more while others run. Each counts up, takes laps without stopping, and can be paused or ended. A running one has its own notification with its buttons (§9.7). |
| **Assign, during or after** | *Replaced by §8 (2026-11-21) and corrected by §9 (2026-11-22):* a stopwatch is linked to any of the person's duration or number metrics, the link changed or removed at any time; **Record** puts a run there, **Reset** never does; a recorded run can be changed, moved, taken out or deleted. *(§8's words:)* a stopwatch is tied to an eumeter metric at any time, for good; each run goes in at Reset ("Record"). The general stopwatch records one run, also after the fact. |
| **Timers** | Several at once, with quick presets. With eumeter installed, a timer can also be one of eumeter's TIMER metrics. |
| **Alarms and reminders** | One list of everything that will ring, from eumeter's engine: next ring first, and the day ahead drawn as a strip. Editing opens the same quick-alarm editor, through the seam. |
| **Clock** | A large face in the family look; other time zones if wanted. |
| **Its own data page** (the Mirror principle, §10.6) | When you start and stop things, time per tag or metric, laps per run, alarm answers and snoozes over the weeks. The same rows are offered to eumeter as a `clock-use` stream, so the in-app view and eumeter's are one view. |

## 2. How it fits with eumeter

- eumeter's clock face, alarm and timer tiles **stay as they are**. A tap
  keeps today's behaviour, and a double-tap still opens the item's history
  (Jim, 2026-11-20: "double tapping an alarm shouldnt open eutime but
  history as it did before"). The way into eutime is the editor's "In
  eutime".
- Assigning a run to a metric goes through capture (§3.3): a new `entry` kind
  carries a duration and start time. The first time an app adds entries, it
  is asked once, as reminders are today.
- Raw rows only: one row per run and one per lap. Views summarise.
- Rooms stay separate: a run assigned while a room's session is running goes
  into that room's record, decided by eumeter.

## 3. The mark

A clock face drawn from the family's parts: the dial's dots as the twelve
hour ticks, LogoOrange → LogoAmber on `#0D0A08`, and two hands. As for every
new app, Jim picks from a candidate sheet shown beside the existing
family.

## 4. Stages

| Stage | What |
|---|---|
| C0 | Candidate marks for Jim; the module skeleton (phone first); the family look; the seam door |
| C1 | Stopwatches: several at once, laps, a notification each, history, assign to tags |
| C2 | Assign to eumeter metrics (capture `entry` with a duration); `clock-use` rows; the data page |
| C3 | The alarm, timer and reminder list from eumeter's engine; edit through the seam; "In eutime" from eumeter's editor |
| C4 | Timers (own, or eumeter's TIMER metrics); eutime's plain standalone alarm for phones without eumeter |
| C5 | Desktop |

## 5. Decisions for Jim

1. The line above: eumeter keeps the ringing engine, and eutime is the
   home and the editor. (Recommended.)
2. The name "eutime", and its mark: **C2 chosen by Jim, 2026-11-18** (twelve dial dots as ticks, the four quarter dots larger, two gradient hands; `docs/marks/euclock-candidates.png`).

## 6. Built (2026-11-20) — honest status

Jim, 2026-11-20: "eumeter should be able to do alarms and stuff as before,
but installing eutime makes it work in eutime style and provides more
options." C1 had been built alone; C2–C4 are now built, phone only. **Nothing
below has run on a device.** Verified: everything compiles (`:eutime:assembleDebug`,
`:app:compileFastKotlin`) and the unit tests pass (`:eu-common:test`,
`:eutime:testDebugUnitTest`, `:app:testFastUnitTest`).

**The line, as built.** eumeter alone: its ALARM / TIMER / REMINDER metrics and
tiles behave exactly as before; its engine (exact scheduling, ring service,
snooze, boot) was not changed. With eutime installed: the same items are
listed, edited and started in eutime, through new seam ops on eumeter's door
(eu-common `FamilyClock`; eumeter `family/ClockDoor.kt`, answered to eutime
alone). A change is a patch of the metric's config (`family/ClockConfig.kt`,
every other key and every richer time kept), after which eumeter's engines
re-arm from the saved row as after any save. One ringing engine per phone:
eumeter's. Uninstalling eutime leaves eumeter's items as they are.

| Op | What |
|---|---|
| `clock-list` | every live alarm, timer, reminder: next ring, rings in a window (the strip), plain times + count of richer ones, snoozes, words, timer run, reminder lines, ringing |
| `clock-edit` | create (alarm/reminder get a tile on the main home's first page; timers none, and marked `eutimeGrid` so no repair gives them one: §10) or change |
| `clock-arm` | the switch (a reminder line by index, through ReminderEngine.setArmed) |
| `clock-delete` | ARCHIVES in eumeter (ArchiveNoteUseCase: back from the archive with history); eutime asks first |
| `clock-timer` | start / pause / resume / stop / discard / extend through TimerEngine; `quick` = one of eutime's quick timers, a TIMER metric marked `euclockQuick` with no tile (the mark keeps eumeter's repair off it too: §10), reused when idle |
| `clock-answers` | each alarm ring in a window from eumeter's alarm entries (outcome, latency, snoozes from the ring's note) |

Also in eumeter: a tile's double-tap opens the item's history, as before
(the double-tap into eutime was built, then taken out at Jim's word,
2026-11-20); the metric editor has **"In eutime"** (`family/Euclock.kt`); `eu://eumeter/metric/<uid>?do=edit`
opens eumeter's own editor (`do=reminders` the reminder manager); capture took
an **`entry`** kind (`CaptureActivity`: a length of time for a DURATION metric,
chooser + one ask the first time, "without asking" per app in Settings ›
Family; logged through LogMetricEntryUseCase, which decides the room); and
**clock-use** is a stream eumeter seals like messages-use (`FamilyUseImportUseCase`).

| §1 / §4 item | Status |
|---|---|
| Stopwatches, laps, notification each, history, tags (C1) | built before; kept |
| Assign a run or any lap to an eumeter metric, during or after (C2) | built: during = chosen while it runs, sent when stopped from the screen (a stop from the notification leaves it "waiting", one tap on the run sends it); after = from the run page, per run or per lap |
| `clock-use` rows, one per run and per lap | built (eu-common `ClockUse`; eutime `use` op behind "Let eumeter record these", off by default) |
| Its own data page on shared code | built: figures from `ClockUse.summary` over the same rows, the week drawn by eu-look `EuWeekHours`; alarm answers from eumeter (`clock-answers`) or from the own engine's rows; export as CSV |
| One list of everything that rings, next ring first | built (Alarms tab; `EuSortButton` Next ring / Name) |
| The day ahead as a strip | built (Alarms tab) |
| Edit through eumeter's editor, or eutime's richer one | built: eutime's alarm and timer editor IS eumeter's (the shared fields below), writes through eumeter, plus the On switch; "Edit in eumeter" / "Manage in eumeter" / "Data in eumeter" open eumeter. A single reminder: words + one time in eutime; a set: eumeter's manager |
| Way in from eumeter | editor's "In eutime" (double-tap stays history, Jim 2026-11-20) |
| Timers: several at once, presets, countdowns that ring (C4) | built (Timers tab: presets, other length + keep as preset, pause / +1 min / stop / Off); with eumeter they are eumeter TIMER metrics ringing through its alarm path |
| Standalone plain alarm and timer engine | built (`OwnEngine`, `RingService`, `RingActivity`, `BootReceiver`): exact `setAlarmClock`, foreground ring service with a sound chain to a generated tone, volume lift, vibration (Settings › "Vibrate when ringing", on unless switched off; 2026-12-06, U114), 1 h cap then missed, guard signal + screen restart a silent ring, Off/Snooze stop the service first, boot restore, `alarm.log` (Settings › Share alarm log). Stands aside (schedules nothing) when eumeter answers, and hands its alarms and running countdowns over |
| Clock face in the family look, other time zones | built (Clock tab) |
| Desktop (C5) | built 2026-11-20, compiled, never run: `eutime-desktop/` (see §7) |

The launcher icon is the mark C2 (`eutime/src/main/res/drawable/ic_launcher_foreground.xml`; the candidates stay in `eutime/art/`).

### 6.1 One alarm, one editor, one sound (2026-11-20)

Jim: "sound picker of course we want in eutime, with the random option
like eumeter. alarms should be well integrated and not confusing between the
two apps. they are shared and the same. if eutime installed its a manager of
the eumeter ones, if eumeter not installed stands alone, but dont want
duplicating work." **Compiled and unit-tested; nothing has run on a device.**

**Shared now (one copy each):**

| What | Where | Used by |
|---|---|---|
| The ring-sound picker (Random first, the phone's default alarm, its alarm-sound library with a preview on each pick, a file) | `ui-core/src/phone/.../phone/RingSounds.kt` `RingSoundRow` — moved unchanged from eumeter's ManageScreen | eumeter's alarm and timer fields (previews still through its own AlarmSoundPlayer); eutime's editor (via `LocalRingSoundRow`, provided in MainActivity) and its standalone timer sound in Settings |
| The sound vocabulary and the per-ring pick (`""` random each ring, never the same twice running; `"system"`; a URI) | same file, `AlarmSounds` / `alarmSoundUri` — **moved byte-for-byte** out of eumeter's `AlarmEngine.kt`; the engine imports it and calls exactly what it called | eumeter's AlarmEngine (unchanged behaviour); eutime's OwnEngine |
| The alarm's fields (name, times with every repeat kind, Message on ring, Ring sound, Snooze switch + minutes) | `ui-core/.../time/AlarmFormFields.kt` `AlarmFormFields` — moved from eumeter's ManageScreen `AlarmTypeFields` | eumeter's metric editor; eutime's editor |
| The timer's fields with its sound | same file, `TimerFormWithSound` (from ManageScreen `TimerTypeFields`) | both |
| The patch of eumeter's config, the listing item, the words | `ui-core/.../time/ClockConfig.kt` (`applyEdit`, `withAlarms`, `soundOf`, `itemOf`, `alarmWords`) | eumeter's ClockDoor; eutime's own engine (an own alarm IS an eumeter alarm config) |

`ui-core/src/phone/kotlin` is phone-only shared source: ui-core's own jar
(and so the desktop) never compiles it; `:app` and `:eutime` add it as a
source dir. eutime also compiles ui-core `time/` and `reminder/` and the one
file `util/AlarmConfig.kt` (its neighbours need the whole home surface), the
way eufiles takes ui-core `files/`.

**The seam** (eu-common `FamilyClock`): `Item` carries `alarms` (the stored
array, every kind of time) and `sound`; `Edit` takes `alarms` (replaces the
whole array, wins over `times`) and `sound` (`""` = back to random). Stored
exactly where eumeter's editor stores them (`alarms`, `alarmSound`).

**eutime's editor vs eumeter's, for the same alarm:** the same composable,
so the same: name, several times, each Once / dated / Daily / Weekly /
Monthly / every N minutes, hours, days or weeks / a seeded random window,
Message on ring, Ring sound with Random, Snooze on/off and its minutes;
eumeter's own checks on save (`alarmItemsProblem`) and its auto-name ("Alarm
07:30"). eutime adds On (eumeter's tile does that on its home). Timers:
name, countdown / stopwatch, length, Ring sound. Nothing that eumeter's alarm
editor has is out of reach in eutime. **The ring sound is in view** (U116,
2026-12-06; compiled and unit-tested, never on a device): one quiet row
("Ring sound" and the sound's name, Random until chosen) in the plain form
of an alarm and of a countdown, in both apps, where it used to wait behind
"More"; the message still does. A reminder SET is still edited in
eumeter's manager (eutime arms its lines).

**Standalone** (no eumeter): an own alarm is now eumeter's config (`alarms`,
`alarmsOn`, `alarmMessage`, `alarmSound`, `snoozeMinutes`), rung by eumeter's
own rules (`parseAlarmSpecs` / `nextAlarmAt`; eutime's copy of the anchor
rules, OwnTimes, is gone), patched by `ClockConfig.applyEdit`; old own alarms
are read into that shape. Each ring's sound is picked once by
`AlarmSounds.resolve` (kept on the ring, so snoozes and restarts play the
same), and `RingService` tries it first, then its old chain down to a
generated tone. Own countdowns ring the sound set in Settings › What rings ›
Timers (random by default). The hand-over to eumeter copies the whole array
and the sound.

**Not confusing:** the same words and order (they are the same fields); the
lists say each alarm's times in eumeter's words (`scheduleSummary`: "Daily
at 07:30", "Weekly Mo, Fr at 06:00"); the editor says at the top whose alarm
it is ("In eumeter's record — the same alarm eumeter shows. eumeter rings
it." / "eutime's own: eumeter isn't on this phone"), as the Alarms tab and
Settings already did; eutime looks again at eumeter on every return to it
(not only every 30 s), so a change made in eumeter is there at once; eumeter
reads its record live, so a change made in eutime is there at once. Icons
were already eumeter's (Alarm / AlarmOff, Timer).

### 6.2 Custom sounds live with the app that rings (2026-11-20)

Jim: "store them in shared place where both access or copy it if needed
to the app that doesnt have it, i dont see any reason why custom sounds
should be the roadblock … they can talk to each other and share the audio."
**Compiled and unit-tested; nothing has run on a device.**

A custom file picked in either app is **copied** into the app that rings it,
never kept as the picker's URI plus a read grant (which only the picking
app held, and which can be lost). The alarm's config keeps
`alarmSound = "eusound:<sha-256>.<ext>"`.

| Part | Where |
|---|---|
| The store: `files/sounds/<sha-256>.<ext>` + `.<sha-256>.name`, one file per sound (same bytes = same file), seam copies checked against their hash, the `eusound:` reference, `aliases.json` for the lazy migration | eu-common `SoundStore` (JVM-tested: `SoundStoreTest`) |
| Reading a picked URI into it; what the ring opens (`forRing`); the lazy migration (`adopt`) | `ui-core/src/phone/.../phone/RingSoundStore.kt` |
| The picker: lists the kept sounds (with a preview each), copies a picked file (falls back to the old URI + grant only when it can't be read now), copies an old URI when an alarm is opened for editing | `RingSoundRow` + `RingSoundLibrary` (`OwnRingSounds` by default) |
| The seam: `clock-sound` (`list`, `has`) and the audio piped through eumeter's door, `content://com.eumeter.eumeter.family/sound/<hash>.<ext>` ("w" in, kept only if it hashes right; "r" out) | eu-common `FamilyClock.OP_SOUND` (tested); eu-seam `EuPipe` + `EuOffers.openFile`; eumeter `ClockDoor.sound` / `openSound`, eutime alone |
| eutime: always its own copy; with eumeter, each picked sound handed to eumeter before the alarm is saved (`carry`), eumeter's library listed with its own, eumeter's sounds fetched to preview; the hand-over of own alarms carries the audio (an alarm whose sound eumeter didn't take stays here, ringing) | eutime `ClockSounds`, `Eumeter.giveSound/fetchSound`, `Ringing.save`, `OwnEngine.handOverIfEumeter` |

**The ring path is unchanged.** `AlarmSounds.resolve` hands it the app's
own file (`file://…/files/sounds/…`) for a stored sound, or the copy of an
old picker URI; the services' chains (chosen → default alarm → ringtone →
notification → generated tone) are as they were. A stored sound not on this
phone (the record synced from another phone) resolves to the phone's default
alarm, where the chain would have landed for that phone's picker URI anyway;
anything the new code can't place resolves exactly as before.

**Lazy migration.** Old picker URIs are copied at arm time (eumeter's
`rescheduleAll`, eutime's own `reschedule`; on a thread of their own, after
arming; config untouched, tried once per run) and at edit time (the form
takes the reference, saved with the edit). Unreadable ones are left as they
are.

Not built: the audio does not travel between phones with the record (each
phone keeps its own copies), and eumeter does not fetch from eutime (only
eutime asks).

## 7. Desktop (C5, 2026-11-20) — honest status

Built and compiled (`:eutime-desktop:compileKotlin`, `:desktop:compileKotlin`);
**never launched**. Clock · Alarms · Timers · Stopwatch on the phone's own
code: `core/` and `shared/` (the tabs, the stopwatch pieces, the `Clocks`
interface the screens talk to) are compiled by both modules as source.
With eumeter desktop running, eutime lists and edits eumeter's items over
eumeter's family socket with the phone's ops (answered by
`desktop/store/ClockDesk.kt` through ui-core `ClockConfig`, the code the
phone's ClockDoor uses). One engine: eumeter desktop's ReminderTicker and
DesktopTimers notify (the phone rings); eutime desktop notifies only for
its own plain alarms and timers, and only while eumeter isn't running, and
hands them over when it is. `install-desktop.sh eutime`.

**Same code, both (2026-11-20, later):** the editor (`shared/Editor.kt`:
ui-core `AlarmFormFields` / `TimerFormWithSound`, eumeter's checks, On,
the reminder's time, delete) and the data page (`shared/ClockData.kt`:
`ClockUse.summary`, `EuWeekHours`, answers, the switch, CSV) are one file
each, compiled by both modules. `EditorPlace` holds the only differences:
the "whose alarm" line (phone: "… eumeter rings it." / "eutime's own:
eumeter isn't on this phone, so eutime rings it."; desktop: "… eumeter
notifies for it here; the phone rings it." / "eutime's own: eumeter isn't
running, so eutime notifies for it while eutime is open."), 12/24 h, and
how eumeter's pages open. No ring sound row on the desktop (none provided:
the desktop doesn't ring); the alarm's sound is kept. Runs and laps are
given to eumeter metrics (`DeskGive.kt`). **`clock-use`:** eutime desktop
answers `use` on its socket while "Let eumeter record these" is on (off by
default; `DeskUse`); eumeter desktop asks hourly, a day at a time, and
seals the phone's files (`clock-use/<writer>/<date>.csv`, same metrics and
uids; `desktop/store/DesktopFamilyUse.kt`). eumeter desktop's `open`
follows `do=edit` (its own editor for the item) and `do=reminders` (a
reminder's manager), as the phone does (`desktop/ui/HomeScreen.kt`).

## 8. Redesign (2026-11-21): things you keep, not runs you file

Jim, 2026-11-21, after using it on his phone: "why would anyone ever want
time data without the thing it refers to??? … i start a clock running, say
assign to eumeter, nothing comes up until it ends and then i cant resume it
… let me choose the metric while its still running, let it live
permanently there. the stop button can reset to 0 … dont need history of
every stopwatch and timer by default, let stopwatches persist over time like
timers can". Not edge-trimming: the model changed.

**The new model, in plain words.**

1. **Names travel with the data.** eumeter is the person's private store;
   nothing of theirs is too private for it. Every row eutime gives eumeter
   says what it refers to: a run's entry carries the stopwatch's name (and
   its span, laps and tags) in its note; every `clock-use` row carries the
   stopwatch's, timer's or alarm's name in a `label` column (eu-common
   `UseRows`, optional, so the other streams' files are unchanged), and
   eumeter shows it as the entry's note. The rule "times and tags only,
   never names" is gone from the code, the switch's words and these docs.
2. **A stopwatch is a thing you keep**, like a timer: "Reading" lives on
   the Stopwatch page's grid and is used again and again. There is always
   one general, unnamed **Stopwatch** for "start now, decide later".
   - Start, **Pause and Resume** always work; **Lap** while it runs.
   - **Reset** (the old Stop) ends the run and brings it back to 0 — the
     stopwatch stays. The run is kept on the stopwatch as its **last run**,
     with its laps, and goes nowhere else. *Corrected 2026-11-22 (§9): Reset
     on a linked stopwatch used to BE the record; it never records now.*
   - **No history of every run by default.** eutime keeps each
     stopwatch's last run only. The record lives in eumeter when the
     stopwatch is tied. "Keep every run here too" (Settings, off) keeps all
     of them, as before. Runs kept before this change stay, as **Earlier
     runs** (nothing on the phone is lost).
3. *(Superseded by §9, 2026-11-22: the link is changed and removed freely,
   Record is its own act, any duration or number metric can be picked, and
   nothing is ever made from the picker. Kept here as what was built on
   2026-11-21.)*
   **Tied to an eumeter metric, at any time, for good.** On any stopwatch,
   running or not, **Record into eumeter…** opens the family's metric
   picker right then (FoldedGroups: groups by where things live — home page
   by page, then cabinets, then no tile; search; never A–Z) with **New
   duration metric "Reading"** on top. The tie is the stopwatch's and stays:
   every run, at **Reset**, becomes one duration entry in that metric (its
   end as the time, its length, and its name, span and laps as the note).
   The tie is shown on the stopwatch ("Into Reading"), changed or removed
   from the same place. The general stopwatch records **one run at a time**
   ("Record this run into…", after the fact). A run reset while eumeter
   can't be reached waits on the stopwatch ("waiting for eumeter") and goes
   the next time it can — never lost, never asked again. Without eumeter
   none of this is shown: eutime is a complete stopwatch app alone.
   *Why Reset records (not a separate Record button):* one button, one
   meaning — "this run is over". The button says what it will do: **Reset**
   on an untied stopwatch, **Record** on a tied one (it records, then reads
   0).
   *How entries reach eumeter:* the person chose the metric in eutime's
   picker, so that choice is the consent; the entry is the capture `entry`
   kind's shape (eu-common `FamilyCapture.Entry`) sent through eumeter's
   clock door, `clock-entry` (phone: the seam, eutime alone; desktop:
   eumeter's socket), and logged by eumeter's own entry path, which decides
   the room as for any live entry. `clock-metrics` lists the duration
   metrics in place order and makes a new one.
4. **Timers: eutime's own grid of timers.** The Timers page is eutime's
   organised grid, standalone or not; "eumeter's timers" as a separate list
   is gone. A timer is a thing kept on the grid (name, length, sound);
   **+ New timer** opens one sheet with the presets inside it (they fill the
   length), **Add** keeps it on the grid, **Start once** runs a one-off that
   leaves when it is done. Presets show on the page itself only while there
   are no timers yet. With eumeter installed each timer is one of eumeter's
   TIMER metrics (so eumeter's engine rings it, the one engine rule), and
   **Put on home** gives it a tile there — the tile is then a widget
   of the same timer, never a second set. *(How, and why nothing reaches
   the home unasked: §10.)* Without eumeter eutime keeps the
   timers itself and rings them with its own engine; when eumeter arrives
   they are handed to it. Stopwatches and timers are one design: the same
   grid (ui-core's `PagedTileGrid`, hold to arrange, eumeter's edit mode),
   the same tile, a tap opens the item. *(The tile's face: §9.)*
5. **Next is the next thing that will happen**, never a container: "Next:
   Take pills · 18:00". A reminder manager is a group; its lines are the
   entries (core `Upcoming`). The Alarms list draws a manager as a group
   header over its lines, and the day strip names lines, not managers.
6. **The clock face is drawn crisp**: vector at the real size, sixty minute
   ticks, hands placed from the millisecond and a sweeping seconds hand
   (it moved once a second before, a dot on the rim), so it reads sharp.
7. **Arrangements** (where tiles stand on the two grids) are this device's,
   kept in eutime's settings, never in eumeter's record.

**Migration** (core `WatchMigration`, tested): on the first start, the old
book becomes stopwatches — each live stopwatch keeps its run (running or
paused, laps and all); the first unnamed one is the general stopwatch;
every name used in the old history becomes a stopwatch with its most recent
run as its last run, tied to the metric its last run was given to; a run
"waiting" for a metric goes to that stopwatch's queue for eumeter. The old
runs and laps stay in their files as Earlier runs; timer presets and every
setting stay as they were.

**Built (2026-11-21), compiled and unit-tested, never run on a device:**
core `Watches.kt` (the model, the queue, `EntryNote`, `WatchMigration`),
`WatchKeeper.kt` (one keeper for the phone's ClockStore and the desktop's
DeskStore), `TimerShelf.kt` (own kept timers), `Upcoming.kt` (Next and the
strip); shared `ClockGrid.kt` (the adapter onto ui-core's PagedTileGrid and
FolderLayout), `Watches.kt` (grid, stopwatch page, picker, earlier runs),
`TimersTab.kt` (grid, new-timer sheet, timer page), `ClockTab.kt` (the face,
Next), `AlarmsTab.kt` (sets as groups); eu-common `FamilyClock` (`clock-metrics`,
`clock-entry`, `Item.tile`, `Edit.tile`) and `UseRows` (`label`); eumeter
`ClockDoor` and desktop `ClockDesk` answer the new ops; `FamilyUseLive` /
`FamilyUseFiles` show a row's name as the entry's note. Tests:
`WatchBookTest`, `WatchKeeperTest`, `WatchMigrationTest`, `UpcomingTest`
(eutime, also run by eutime-desktop), `FamilyClockTest` (eu-common),
`ClockDeskTieTest` (desktop). Gone: `Give.kt`, `DeskGive.kt` (the
capture-activity round trip), the desktop's own stopwatch screens (one set
in shared/ now). No ring path changed; the own engine's clock-use rows gained
the name (`OwnEngine.row`, written after the sound has stopped, as before).

## 9. Corrections (2026-11-22): the acts are on the tile; the link is the person's

Jim, 2026-11-22, after using the phone build: "these tiles have none of the
features I keep asking for … what good is a panel when nothing is at all
useful unless you click it"; "you can't change what a metric was? Misclicks
ever happen?"; "now I have a stopwatch metric that eutime forced on me,
couldn't undo … then even worse it just adds 'stopwatch 2' again"; "why are
tags for a whole metric but can't for any given run? Or delete or change
history?"; "stopwatch on notif area has resume and record but not cancel";
"seems like can't cancel at all until delinking from a metric". Each was a
choice made in §8, not a constraint. What changed:

1. **A tile carries its acts on its face** (shared `ClockTile`, `TileActs`).
   A stopwatch: Start / Pause / Resume, **Lap**, **Record** (linked) or
   **Record into…** (opens the picker right there), **Reset**; at rest,
   **Record last** while its last run is recorded nowhere. A timer: Start /
   Pause / Resume, **+1 min**, **Stop** (with eumeter, which keeps the run),
   **Reset**. By size, as eumeter's own tiles come down: every act by its
   word when they fit (two rows on a tall tile), by its icon when they don't
   (the usual half-width tile holds all four), the most used kept when even
   the icons don't (start/pause, Reset, Record, Lap, in that order); a
   two-row tile puts them beside the time; a one-row tile is the time alone
   and a tap is the switch. One list per kind (`WatchActs`, `TimerActs`,
   plain and tested) is read by the tile, the page and the notification, so
   none lacks what another has. Opening a tile is for depth only.
2. **Reset never records; Record is its own act.** Until now a linked
   stopwatch had no Reset at all: the one button said "Record", so a run
   could not be let go without unlinking first (on the tile, the page and the
   notification alike). `WatchBook.reset` ends the run into the stopwatch's
   last run and nothing else; `WatchBook.record` also queues it for the
   linked metric. A Reset meant as a Record is one tap from put right
   ("Record last" on the tile, "Record into <metric>" under Last run).
3. **The link is set, changed and removed freely.** "Record into…" lists ANY
   of the person's duration or number metrics (`clock-metrics` now carries
   each one's type). A duration metric takes the length; a number metric
   asks one thing more — minutes, seconds or hours — showing what the number
   would be (`Tie.unit`; eumeter converts: two decimals into a NUMERIC
   metric, a whole number into an INTEGER one). **Change** and **Remove**
   stand beside the link (Remove asks nothing: nothing in eumeter changes).
   The picker's **Don't record** is the way out that isn't another metric.
4. **Nothing is ever made from eutime.** The picker's first row used to be
   *New duration metric "<stopwatch's name>"*: one tap made a DURATION metric
   in eumeter through `clock-metrics {do:"new"}`, named "Stopwatch" for the
   general stopwatch, with no ask and no undo; a second tap made "Stopwatch
   (2)" (eumeter's `freeName`), because the door made a new one each time
   rather than look for the first. That ask is gone from eu-common
   (`MetricsAsk` only lists; a "new" from an older eutime gets no answer),
   from eumeter's `ClockDoor` and from desktop `ClockDesk`. **New metric in
   eumeter…** opens eumeter's own create form (`eu://eumeter/metric/new?do=new`;
   desktop: its add chooser): the person makes it the normal way, with their
   name and every field, and it then stands on top of the picker ("Just
   made"). When a linked metric is archived or deleted in eumeter, the next
   record gets "gone": every stopwatch linked there is unlinked, the run
   stays as the last run, nothing is made in its place.
5. **A run is the person's to change.** Each run has ITS OWN tags (sent as
   the entry's tags, eumeter's own field; no longer words in the note; the
   stopwatch's tags are what a new run starts with). **Change this run**
   (its length, when it began — ui-core's `EntryTimeField` — its tags) and
   **Delete it** stand on a stopwatch's last run and on every kept run
   (Earlier runs). Where the run is recorded: **Move…** to another metric,
   **Take out** of eumeter again.
6. **Changes reach eumeter's entries.** A run's entry is written under a uid
   worked out from the run and the metric (`FamilyCapture.entryUid`:
   `eutime-<run>@<metric uid>`), so: sending a run twice is one entry;
   `clock-entry` with that uid again CHANGES the entry (value, time, note,
   tags; a deleted one comes back); the new `clock-entry-delete` removes it —
   and only an entry of that shape can be named, so eutime can change or
   delete nothing it did not write. Removals wait for eumeter like runs do
   (`WatchBook.removals`, kept in `watches.json`). eutime shows "Record
   into…" only to an eumeter that offers `clock-entry-delete`, so an older
   one is never sent a run it would misread. **Limit, said on the screen:** a
   run recorded before 2026-11-22 has an entry with a uid eutime does not
   know; it is changed or deleted in eumeter, and eutime says so.
7. **Notifications.** A stopwatch's: Pause/Resume · Record (linked) · Reset —
   Android shows three, so on a linked running stopwatch Lap is on the tile
   and the page. An own timer's (eumeter absent) had no buttons: Pause /
   Resume · Cancel. eumeter's own running-timer notification (TimerEngine,
   when eumeter rings) is unchanged: see the open question below.
8. **The start screen's mark.** eutime named no start-screen icon, so
   Android 12+ took the launcher icon through its icon factory (a bitmap at
   launcher size, shown larger). `values-v31/themes.xml` names the vector
   mark itself (`windowSplashScreenAnimatedIcon`), drawn at the size shown.

**Open (for Jim):** (a) eumeter's own timer notification has Pause and
"Stop" / "Stop and record" but no Discard; adding it is in eumeter's
TimerEngine, left alone under "do not change the ring path". (b) Runs older
than a stopwatch's last one are in eutime only while "Keep every run here" is
on (off by default, §8.2); with it off they are changed in eumeter's own data
page. (c) eumeter's capture ask (`CaptureActivity` / `DesktopCapture`, no
family app calls its `entry` kind any more) still offers "A new duration
metric “<name>”" as a line the person can pick.

**Built (2026-11-22), compiled and unit-tested, never run on a device:**
eu-common `FamilyCapture` (entry tags, unit, uid), `FamilyClock`
(`clock-entry-delete`, `MetricChoice.type`, `MetricsAsk` lists only);
eumeter `ClockDoor`, `MainActivity` (the `do=new` link), desktop `ClockDesk`,
`HomeScreen` (the same link); eutime core `Watches.kt` (`Tie.unit`,
reset/record, `recordLast` as a move, `unrecordLast`, `editLast`,
`deleteLast`, `removals`, `RunEntry`), `WatchKeeper.kt` (`record`, `editRun`,
`unrecord`, `deleteRun`, the removal queue), `Book.kt` (`RunEdit`, `Assigned`
unit + entry); shared `Watches.kt`, `TimersTab.kt`, `Clocks.kt`; phone
`Notifier`, `ActionReceiver`, `OwnEngine.showTimers`, `Ringing`, `Eumeter`,
`ClockStore`; desktop `DeskStore`, `DeskClocks`, `Main`. Tests:
`WatchBookTest`, `WatchKeeperTest`, `TileActsTest` (eutime, also run by
eutime-desktop), `FamilyClockTest`, `ClockDeskTieTest`. The alarm and timer
ring path is unchanged.

## 10. Nothing of eutime's is on eumeter's home unasked (2026-11-22)

Jim, 2026-11-22: "eutime timers and stopwatches on its own grid shouldn't
automatically be forced on home, just like how eumessage works can have its
own grid and add those to eumeter home grid if desired or not".

**What forced them there.** Not the clock door: `clock-edit` has made a
timer with no tile since §8, and a quick timer never had one. It was
eumeter's own repair on the phone, `RepairArchiveInvariantUseCase` ("a live
metric on no tile gets a 2×2 one on the home"), which runs at every start of
eumeter and after every sync ingest. It skipped only metrics the person had
taken a tile off on that phone (the device's "no tile" marks) and apps. A
timer made in eutime — on the phone, or on the desktop and then synced — and
the "Quick timer" a preset runs on were each just "a live metric on no tile",
so each got a slab on the home the next time eumeter started or synced. The
desktop has no such repair; it got the tiles when it followed the phone's
arrangement.

**What changed.**

1. **The mark.** A timer made through the clock door carries `eutimeGrid`
   in its config (`FamilyClock.OWN_GRID_KEY`, set by ui-core
   `ClockConfig.newConfig`); a quick timer already carried `euclockQuick`.
   `FamilyClock.homeUnasked(config)` reads either, and the repair's choice of
   what to give a tile (`RepairArchiveInvariantUseCase.orphansOf`, plain and
   tested) leaves those out. The mark is in the metric, so it syncs: a timer
   made in eutime on one device gets no tile on any other. Configs are
   patched, never rebuilt (the door's `applyEdit`, eumeter's own timer form),
   so the mark stays. A timer made in eumeter itself has no mark and keeps
   its tile, as does everything else.
2. **"Put on home" is the family's ask**, the one eumessages (a thread's
   menu), eufiles and euweather make, in the same words — the same code, not
   a copy: on the phone eu-seam `EuPin.request` (Android's pin request to the
   home app; eumeter's `PinShortcutActivity` asks "Add to your home?"); on
   the desktop `pin` on eumeter's family socket (the same question in its
   window). In eutime it stands on a timer's page and on a stopwatch's page
   (shared `PutOnHome`, through `Clocks.canPutOnHome` / `putOnHome`), shown
   only where a home takes the ask: a phone whose home app takes pin
   requests, a computer where eumeter is running.
   - **A timer that is one of eumeter's** (`eu://eutime/item/<uid>`,
     `FamilyClock.itemLink`): eumeter, having been told yes, puts THAT
     TIMER'S OWN TILE on the page being looked at — its acts on its face, the
     same timer, never a second one (phone `HomeViewModel.placePinned`,
     desktop `ClockDesk.placePinned`; `FamilyClock.pinnedItem` reads the
     link). Inside a room it is a link tile instead: a tile of the metric
     there would move a personal thing into the room.
   - **A stopwatch** (eutime's own; no metric) and a timer eumeter doesn't
     hold (`eu://eutime/watch/<id>`, `FamilyClock.watchLink`): a link tile,
     as for an eumessages thread; a tap opens it in eutime (phone
     `MainActivity.takeLink`, desktop the door's `open`). One deleted since
     opens the Stopwatch page.
   - `Edit.tile` (the old "Put on eumeter's home", which placed a tile on
     the first page without eumeter asking) is no longer sent; the doors
     still answer it for an older eutime.
3. **Taking it off again deletes nothing.** In eumeter a tile is removed in
   edit mode like any other; the metric is neither archived nor deleted
   ("panel removal never archives") and is listed under the gear's **No tile
   here**, with Put here / Archive / Delete. The timer stays on eutime's
   grid, and rings.

**The ring does not need a tile** (checked in code, nothing changed there).
Phone: `TimerEngine` looks its run's metric up by id and stops only when the
metric is gone, archived or no longer a TIMER, then rings through
`AlarmEngine.ringTimer`; neither reads panels. Desktop: `DesktopTimers` keeps
runs by metric and notifies; it never reads the layout.

**Tiles already forced there (nothing is removed automatically).**
- "Quick timer" tiles: tellable by their mark (`euclockQuick`); none was ever
  placed by hand unless through "No tile here › Put here".
- Kept timers made in eutime before today: NOT tellable from a timer made in
  eumeter — same type, no mark, and the repair's 2×2 tile is what "Put here"
  makes too. (They gain no mark now either: a tile once taken off stays off
  by the device's own "no tile" mark.)
- The "Stopwatch" / "Stopwatch (2)" DURATION metrics of §9.4: ordinary
  metrics with ordinary tiles; nothing marks them.
- To clear one: hold a tile on eumeter's home (edit mode) and remove it. It
  goes to **No tile here** on that device, the timer stays in eutime.

**Open (for Jim):** an ALARM or REMINDER made in eutime still gets a tile
on eumeter's home at once (`ClockDoor.edit` / `ClockDesk.edit`, as built in
C2). His words were timers and stopwatches, and alarms are a list in eutime,
not a grid; left as it was until he says.

**Built (2026-11-22), compiled and unit-tested, never run on a device:**
eu-common `FamilyClock` (`OWN_GRID_KEY`, `homeUnasked`, `itemLink`,
`watchLink`, `pinnedItem`); ui-core `ClockConfig.newConfig`; eumeter
`RepairArchiveInvariantUseCase`, `PinInbox`, `PinShortcutActivity`,
`HomeViewModel.placePinned`, `HomeScreen`; desktop `ClockDesk.placePinned`,
`HomeScreen` (the pin's Add); eutime shared `Clocks`, `TimersTab`
(`PutOnHome`), `Watches`; phone `Ringing`, `MainActivity`, `App`; desktop
`DeskClocks`, `Main`. Tests: `FamilyClockTest`, `ClockConfigTest`,
`RepairOrphansTest` (app), `ClockDeskHomeTest` (desktop).

## 11. Second round of 2026-11-22: Jim's answers, built

His answers are in `docs/QUESTIONS_2026-11-22.md` (16–21, 26–28), in his
words. What each became:

1. **Discard on eumeter's running-timer notification** ("a discard button for
   timers and stopwatches running is useful yes"). eumeter's notification for
   a run in flight (phone `TimerEngine.showRunning`) has **Discard** beside
   Pause / Resume and Stop: it sends `TIMER_DISCARD` to `TimeSignalReceiver`,
   which calls `TimerEngine.discard` — the very act of the tile's own
   discard (and of eutime's Reset through the door). Nothing else in the
   engine's ring, schedule or fire code changed. eutime's own notifications
   already had it (a stopwatch's Reset, an own timer's Cancel). eumeter
   desktop shows no running-timer notification (only "Timer done"), so there
   is nothing to add there.
2. **A quick timer makes nothing in the person's record** ("it sounds like
   the same offence to me"). "Start once" used to ask eumeter's door for a
   `quick` timer, and the door made a TIMER metric called "Quick timer" (one
   per one-off running at once) so that eumeter's engine rang it.
   - Now a one-off ALWAYS runs on eutime's own engine, eumeter installed or
     not (`ownTimerAct`, asked by the phone's `Ringing` and the desktop's
     `DeskClocks`). The door's `quick` is refused on both devices and the
     code that made the metric is gone; a countdown is no longer handed to
     eumeter when eumeter arrives.
   - **How it rings on the phone** (screen off, eutime in the background):
     `OwnEngine.startTimer` writes the countdown to `files/clock/own.json`
     at once and sets an exact alarm-clock signal for its due moment
     (`AlarmManager.setAlarmClock`; eutime holds `USE_EXACT_ALARM`), the kind
     Android delivers in doze and that lets a foreground service start from
     the background. The signal reaches `SignalReceiver` → `OwnEngine.onSignal`
     → `RingService` (a foreground service on the alarm stream, with the
     full-screen ring notification) and `RingActivity` over the lock screen;
     a guard signal 30 s later (then every minute) restarts a ring that is
     not sounding; `BootReceiver` puts the signals back after a restart. It
     is the path that has always rung every timer on a phone without eumeter
     (C4), not a new one, and it does not ask whether eumeter is there. With
     eumeter present `OwnEngine.reschedule` still hands ALARMS over first
     and then arms whatever is in its book, which now always includes the
     countdowns.
   - It is listed beside eumeter's timers as a one-off ("Once"), with its
     acts, and leaves the grid when it is done. The Timers tab shows the
     ring-health banner (notifications refused, exact alarms refused, …) in
     both modes now, since eutime itself rings there in both.
   - The desktop: a one-off is eutime-desktop's own countdown in both modes
     and is announced by its own loop ("Timer done"), as before only while
     eutime runs.
   - "Quick timer" metrics already in a record are left alone (Jim removes
     them by hand). They stay off eutime's grid while idle and get no tile.
3. **Timers are linked to a metric exactly as stopwatches are** ("of course.
   thats the whole d*** point here."). On a timer's page: **Into <metric>**
   with **Change** and **Remove**, or **Record into…** — the stopwatch's own
   picker (any duration or number metric, minutes / seconds / hours for a
   number metric, "Don't record", "New metric in eumeter…"). On the tile:
   **Record** when linked, **Record into…** when not (`TimerActs`).
   - ONE MECHANISM PER TIMER, never two: a timer eumeter keeps is linked by
     eumeter's own `timerLink` — the link eumeter's timer tile already shows
     and uses — carried by the seam (`Item.link` / `linkName` / `linkUnit`,
     `Edit.link` / `linkUnit`). So the tile on eumeter's home and the tile
     in eutime are the same timer with the same link. `timerLink` could only
     name a duration metric; it now also names a number metric, with the
     unit beside it (`timerLinkUnit`, ui-core `timerLinkValue`; phone
     `TimerEngine.record` and desktop `DesktopTimers.record`).
   - A countdown of eutime's own (a one-off, always) carries its link on its
     run (`OwnTimer.tie`) and its run goes by the stopwatches' outbox
     (`WatchKeeper.send`): the same entry, the same `eutime-<run>@<metric>`
     uid, waiting if eumeter can't be reached.
   - **When a run is recorded:** on **Record** (for a timer of eumeter's
     this is its Stop, worded Record while it is linked — also on eumeter's
     notification), and when a countdown that ran to its end is turned off.
     **Reset never records.** This is how eumeter's linked timers have
     behaved since 2026-11-14; the page says it in one line. *(Decision for
     Jim, below: a finished timer records by itself, where a stopwatch
     only records on Record.)*
4. **The run history of a linked stopwatch or timer is read from eumeter**
   ("default should be linking to eumeter. eutime can read eumeter."). Under
   a linked stopwatch's or timer's page: **In <metric> in eumeter**, that
   metric's entries newest first, a page at a time (`clock-entries`), each
   with **change** (its value, when, tags, note) and **delete** (`clock-row`).
   - Entries eutime wrote keep their uid rule and their own ops.
   - Entries eutime did NOT write can be changed or deleted **only as one
     shown row acted on by the person**, and only in a metric a link can
     point at: the door takes `clock-row` when the entry belongs to the
     metric named and that metric is a live duration or number metric; an
     entry eumeter has locked stays locked. `clock-entry` and
     `clock-entry-delete` still take eutime's own entries only. *(Limit, for
     Jim below: the door cannot know which metrics eutime has linked.)*
   - "Keep every run here" is unchanged (off by default): the standalone
     store.
5. **The capture ask no longer offers a new metric** ("yes"). "A new
   duration metric “Stopwatch”" is gone from eumeter's ask on the phone
   (`CaptureActivity`) and the desktop (`CaptureAskHost`, `DesktopCapture.addEntry`).
   With no duration metric at all the ask says so and Add is off.
6. **Alarms and reminders made in eutime wait for "Put on home" too** ("also
   wait for put on home when new."). `clock-edit` gives nothing it makes a
   tile; `ClockConfig.newConfig` puts the `eutimeGrid` mark on all three
   kinds, so `RepairArchiveInvariantUseCase` skips them on every device (the
   mark is in the metric's config, which syncs, and eumeter's own editor
   carries unknown keys through). "Put on home" stands in the alarm's and
   the reminder's editor in eutime, and gives it its own tile (an alarm one
   row tall). **Ringing and reminding need no tile** (checked, unchanged):
   the door calls `AlarmEngine.rescheduleAll` and `ReminderEngine.rescheduleAll`
   after the save, and both arm from the metrics, never from panels; on the
   desktop `ReminderTicker` reads metrics. Things made in eumeter itself are
   as they were.
7. **Two routes when eumeter is not the home app** ("eu apps should always
   get a direct route to grid."). eu-seam `EuPin.ways`: eumeter is the home
   app, or isn't installed → one **Put on home**, as before. eumeter is
   installed and another launcher is the home → **Add to eumeter** and
   **Add to home**. "Add to eumeter" starts eumeter's own ask
   (`PinLinkActivity`, guarded by the family's signature permission; "Add to
   eumeter?"), and on a yes the tile is placed by the same code as a pin
   (`PinInbox` → `HomeViewModel.placePinned`), then eumeter opens so the
   tile is seen to land. eutime, eumessages, euweather and eufiles all list
   `EuPin.ways`. On a computer there is one home, eumeter's: "Put on home".

**Nothing is cleaned up** (16, 28: Jim removes the forced "Stopwatch"
metrics, "Quick timer" metrics and forced tiles by hand).

**For Jim.**
- (a) *A finished linked timer records itself.* A stopwatch records only on
  Record. A countdown that runs to its end has no such moment, and eumeter's
  own linked timers have always logged at the end, so a linked timer does
  too (turning it off after it rang is the record; Reset before the end lets
  it go). If a finished timer should instead only OFFER "Record last", that
  is a change to eumeter's timer link itself.
- (b) *The read and the row act trust eutime about which metric is linked.*
  The door limits them to duration and number metrics and to one named
  entry of the named metric, but eutime's stopwatch links live in eutime, so
  the door cannot check that the metric is one eutime has linked. Tighter
  would be: eutime tells eumeter its links and the door refuses any other
  metric.
- (c) *Two things can now sound at once*: an alarm of eumeter's and a
  one-off timer of eutime's are rung by two apps. Each stops by its own Off.
- (d) *An older eutime with this eumeter* cannot start a one-off (the door
  says no and eutime says so); the family is installed together, so this is
  only a half-updated phone.
- (e) eumeter's own timer tile names a link only when it is to a duration
  metric (its own picker lists those); a number-metric link set in eutime
  works and is kept, but that tile's line doesn't name it yet.

**Built (2026-11-22, evening), compiled and unit-tested, never run on a
device:** eu-common `FamilyClock` (`clock-entries`, `clock-row`, `Item.link`,
`Edit.link`), `FamilyCapture`; ui-core `Timers.kt` (`timerLinkUnit`,
`timerLinkValue`), `ClockConfig`, `filesmanager/FilesHost` + `BrowseScreen`
(the two routes); eu-seam `EuPin`; eumeter `ClockDoor`, `TimerEngine`
(notification actions; the linked value), `TimeSignalReceiver`,
`CaptureActivity`, `PinLinkActivity` (new) + manifest; desktop `ClockDesk`,
`DesktopTimers`, `DesktopCapture`, `CaptureAskHost`; eutime core `Own.kt`
(`OwnTimer.tie`, `runRow`), `TimerShelf`, `WatchKeeper.send`; shared
`Clocks`, `TimersTab`, `LinkedRuns.kt` (new), `Watches`, `Editor`; phone
`Ringing`, `OwnEngine`, `ActionReceiver`, `Eumeter`, `App`; desktop
`DeskClocks`, `Main`; eumessages `MainActivity`, euweather `PhoneHost`,
eufiles `EufilesActivity` (the menu items only). Tests: `FamilyClockTest`,
`ClockConfigTest`, `EuPinTest` (new), `TimerLinkTest` (new, eutime and
eutime-desktop), `LeftoverTest`, `RepairOrphansTest`, `ClockDeskHomeTest`,
`ClockDeskRowsTest` (new).

## 12. A timer on the grid stays (2026-11-26)

Jim, 2026-11-26: "I add a timer to the grid but as soon as I reset it's
f***in gone? … What good is a grid of timers that resets itself every time a
timer ends? — same point … for all places it's relevant."

**Cause.** The row of lengths on the Timers page ("Start once 5 min…") and
the sheet's "Start once" ran a ONE-OFF countdown (§11: eutime's own engine,
nothing in eumeter). It showed as a tile on the grid while it ran
(`timersOf`: a quick item only while it has a run), and Reset, Off after the
ring, or Stop ended the run and dropped it from the own book, so the tile
went. A timer made with **Add** (kept) never went; the one-off was the
default way to start one, and nothing on the grid told them apart but a small
"Once". Two lesser causes of "my grid rearranges itself": a kept own timer
running beside eumeter was listed under its RUN's id (so its tile moved and,
reset, came back as another), and every write of the arrangement kept only
the tiles on screen (a tile missing for a moment — every eumeter timer on
the desktop while eumeter desktop is closed — lost its place for good).

**The rule now: a tile on a grid is the person's and stays until they delete
it.** Ending, ringing out, Off and Reset bring it back to rest at its length.

- **A length started on the Timers page is kept on the grid** (`Clocks.
  startOnGrid`): the timer of that length (and name) resting on the grid
  starts (`TimerShelf.resting`), so a second tap on "5 min" starts the same
  tile, not another; with none at rest, a new one is kept (`keepOnGrid`,
  `TimerDef.here`) and starts. It is eutime's OWN, eumeter there or not, so a
  tap still makes nothing in the person's record (§11), and it is never
  handed over (`TimerShelf.toHandOver`). The row reads "Start"; the sheet's
  buttons are **Add** (kept, at rest) and **Start** (kept, running).
- **Removing:** Delete on the timer's page, or Remove in the grid's
  arranging mode (asked first). Its place is forgotten with it.
- **Still a one-off:** only a timer started from OUTSIDE the page — the
  system's "set a timer" (`SystemDoors`, `Act.QUICK`). Its tile says "Once"
  and goes when it is done; its page says so and offers **Keep on this page**
  (the running one-off becomes a kept timer, run and all).
- **The arrangement keeps absent tiles' places** (`ClockGrid.keptWith`), for
  timers and stopwatches alike; a one-off's place is never written unless it
  is moved by hand, and is dropped once it has gone.
- **Old "Quick timer" metrics** (eumeter TIMER metrics eutime made before
  2026-11-22): listed as one-offs, they were hidden from eutime's grid while
  at rest and could be neither edited nor deleted there. ui-core
  `ClockConfig.itemOf` no longer marks them quick: they show as ordinary
  timers, to keep or delete. Their `euclockQuick` mark still keeps them off
  eumeter's home.

**Checked, unchanged (they never deleted on reset):** eumeter's own timer
tiles (phone `TimerEngine` / desktop `DesktopTimers`: Stop, Discard and Off
end the run, the metric and its tile stay; only an archived metric's run is
dropped); kept timers eumeter holds (the door's `discard` ends the run
only); stopwatches (Reset keeps the stopwatch, core `WatchBook.reset`);
alarms (a one-shot disarms and stays); reminders (a passed single reminder
is archived only when its "clear when passed" option was switched on, off by
default); euhome hosts no timer tiles.

**Not recoverable:** one-off tiles that already went were never stored as
timers; nothing of them is left to restore. Their places in the
arrangement were already dropped by the old writes, so nothing half-deleted
is left there either.

**Built (2026-11-26), compiled and unit-tested, never run on a device:**
eutime core `TimerShelf` (`here`, `keptHere`, `toHandOver`, `resting`);
shared `Clocks` (`keepOnGrid`, `startOnGrid`, `withOwnLeftovers(kept)`),
`ClockGrid` (`keptWith`, `onRemove`, `fleeting`), `TimersTab`; phone
`Ringing`, desktop `DeskClocks`; ui-core `ClockConfig.itemOf`. Tests:
`KeptOnGridTest` (new; eutime and eutime-desktop), `ClockConfigTest`.

## Round of 2026-12-06 (Jim, from the phone)

Compiled and unit-tested (`:eutime:testDebugUnitTest` 129, `:eutime-desktop:test`), never on a device.

- **"data tab completely frustrating and uninteractable, curious about stuff it's saying and no way to get yet more
  info".** Every figure, tag bar, square of the week, laps line and week line on the data page now opens **the rows
  behind it**: what the figure is, a sentence on how it was worked out, how many rows and their total, then each row
  (what it was called, what it was, when, its tags). A kept run opens its own page from there; the share button exports
  just those rows. Phone and desktop (shared `ClockData.kt`); the choice of rows is plain and tested against the page's
  own arithmetic (`core/Behind.kt`, `BehindTest`). The week drawing took a tap through eu-look's `EuWeekHours(onHour =)`,
  off unless asked for, so eumeter's and eumessages' drawings are unchanged (and can take the same later).
- **"metronome word goes off screen edge".** The tab words are drawn a step smaller until they fit their tab, never cut
  or wrapped (`App.kt` `FitLabel`).
- **"metronome needs to be way louder … on max it's drowned out by music at any volume".** A sample cannot pass full
  scale, so the tick itself was rebuilt (`core/Metronome.kt` `Beat.tick`): 2, 3 and 4 kHz where the ear is keenest
  instead of a lone 1.2 kHz, driven into a soft limit so its first hundredths of a second sit at full scale, 60 ms long
  instead of 30: about thirty times the energy at the same slider, on the phone and the desktop. Beside it, on the phone,
  a switch **Lower other sound while it ticks** (off by default: his first words for it were "over other sound without
  pausing or quietening it"), which asks Android's other players to go quieter while it runs.
  (2026-12-25, Jim: "only works if you turn it on with music playing". The ask held only for what was playing when it
  was made; a player started later ended it. It is asked again once such a player has the sound: core `Quietening`. Not
  heard on a phone yet.)
  Not heard yet: whether the new tick is loud enough, and whether it is too harsh.

## Round of 2026-12-08 (Jim, from the phone): sounds

- **"alarms and timers shouldn't be same sounds? Android default distinguishes, use these."** Both rang with a random
  one of the phone's alarm sounds. Android keeps no timer sound for apps to use (its Clock app carries its own inside
  it), so the family makes one: **Timer beeps**, four short high beeps and a rest, made by arithmetic and written once
  into the app's files (ui-core/src/phone `TimerBeeps`; nothing shipped as a file, nothing fetched). A TIMER whose
  sound was never chosen now rings with it, in eumeter's engine (`ringTimer`) and in eutime's own (`OwnEngine.soundOf`);
  an alarm's default is still Random. The setting's words gained two: `timer` (the beeps, which an alarm may choose
  too) and `random` (Random said outright, for a timer, whose blank now means the beeps); `AlarmSounds.effective`
  reads them. The picker (`RingSoundRow`) offers the default first: for a timer "Timer beeps" then "Random", for an
  alarm "Random" then "Timer beeps"; the timer form tells it which it is (`LocalRingForTimer`). An older build that
  meets `timer` or `random` cannot open it as a sound and falls down the ring chain to the phone's default alarm.
- **"should be able to customize sounds for timers but also for metronome, fixed at one sound only."** Timers: the
  picker above (each eumeter timer its own; eutime alone, one for its timers in Settings). The metronome: five ticks
  to choose from on its page, phone and desktop (`TickSound`: Woodblock as it was, Click, Beep, Low knock, Bell; all
  made in `Beat.tick`, kept as the device's setting `metronomeSound`, changing from the next tick while it runs).
- Compiled and unit-tested (MetronomeTest). **Not heard**: none of the new sounds has been listened to on a phone.

## Read-through of 2026-12-13 (time and alarms)

- **A ring left in the book past its hour no longer holds its alarm back.** With two unanswered at once (two
  alarms for one minute, a countdown ending under an alarm) the ring service wrote off only the one it was
  sounding; the other stayed, and its alarm was never signalled again until a restart. `OwnRing.live`,
  `OwnBook.signals` / `staleRings`; the guard and the arming write such a ring off as missed (OwnTest).
- **The hand-over to eumeter is one at a time** (phone and computer, alarms and kept timers): a screen's refresh
  and the arming, side by side, each made the alarm in eumeter, and it rang twice. Read, not reproduced.
- **Computer: an own alarm eumeter did not take is announced** while eumeter runs, as on the phone (it sat in the
  list as on and said nothing).
- **eumeter arms everything again when the zone changes or the time is set** (`app/…/data/time/ClockChangeReceiver`):
  it never had, so its alarms rang by the old zone's clock after a flight. eutime's own engine always did.
- **eumeter, reminders:** a signal that is late is neither replaced by the next time when something arms again
  meanwhile, nor does it skip what came due while it was on its way (`reminderSignalAwaited`,
  `reminderRearmFloor`, ReminderLateSignalTest). **Timers:** the stored runs are in before `loaded` says so.
- **Own engine, later the same day: an alarm whose time passed without its signal is judged by eumeter's rule**
  (ui-core `LateFire.kt`, moved there from eumeter's AlarmEngine so the two cannot differ): the phone was off
  then, or it is more than half an hour ago, and it is written down as did not ring, said in a notification,
  and a one-off is switched off (it used to ring a day late); a running phone that lost the signal rings late.
  `OwnBook.lostAlarms`, `OwnEngine.settleLost`. **Answering one ring leaves the other sounding**: Off and Snooze
  stop the one ring service whole, on purpose, and with two rings at once the other fell silent until its guard
  came round; it is started again at once (`OwnBook.soundingBeside`). One ring signalled twice is one ring.
- **eumeter, routines:** a slot due and not yet fired keeps its signal when something arms again meanwhile
  (`Routines.signalAt`), as reminders do.
- Nothing of this was run on a phone.

## "Every N days" counts from a chosen day (2026-12-14)

The question put to Jim: "'Every N days' alarms count their days from a fixed date [1970-01-01], not from when the
alarm was made. Count from its making?" His answer: "let users choose clearly, as long as users have freedom to choose
and its transparent. maybe default to from when its made with a 'from' option defaulting to today but settable to
custom whatever one likes even in the future".

- **Stored**: `"from":"YYYY-MM-DD"` beside `every` / `unit` (`days` or `weeks`) / `time`, in an alarm's `alarms` and
  a reminder's `reminders` (its `also` times too). It is part of the config, so it syncs as the rest does.
- **The rule** (ui-core `AlarmSpecs.kt`, `nextIntervalDaysAt`): it rings on that day and every N days after it, at
  the time, and never before it. A start still ahead rings nothing until that day. Calendar days of the device's own
  calendar are counted from the stored day, so a clock change between two rings moves nothing and the phone and the
  computer get the same days in any zone. Weeks are N × 7 days.
- **One rule, three engines**: eumeter's phone engines, its desktop reminders and eutime's own engine all ring by
  `AlarmSpec.nextAt`; nothing else works out an every-N-days.
- **The editor** (ui-core `IntervalFields`, the one both editors draw, in eumeter and in eutime, phone and
  computer): a "From" row under "At time", with the calendar a one-off's day uses. Switching to days or weeks sets
  it to today; any day, past or to come, can be picked. The line under it says what it does, and "Nothing before
  it." while the start is ahead.
- **Stored before this, with no `from`**: counted from 1970-01-01 as it was, ringing on exactly the days it did
  (the test compares fourteen months of asks, in five zones, against the rule as it was written). The editor shows
  such an alarm the day its count is in fact on (the most recent one, `intervalDaysCountedFrom`), and that day is
  written only when the person saves; counting from it moves no ring.
- **In words** (`scheduleSummary`: lists, tiles' lines, eutime's lists): a start still ahead is said, "Every 3
  days at 08:00 from Sun 20 Dec"; one already running reads as before.
- **One difference from before, on one night a year**: a time inside the hour a clock change skips (02:30 on the
  spring night) rang an hour early when the alarm was armed the day before and an hour late when armed that day.
  It now rings the hour late, whichever. The day is the same.
- eutime's plain times (`FamilyClock.Time`) do not carry every-N-days; such a time stays eumeter's shape, kept
  whole through eutime's edits, as before. Tests: ui-core `IntervalDaysFromTest` (16). Nothing was seen on a device.

## Round of 2026-12-20

- **A stopwatch or timer can be linked to a metric for good** (Jim: "permanently link to metric not just run by [r]un"):
  its settings, or the line at the end of a run, "Linked to a metric"; every run after that is recorded there by itself.
  "New metric" opens eumeter's own page with Duration chosen (not locked), and the new metric then stands here to pick.
- **A clock hidden until tapped** (eumeter's home › + › New widget › Hidden clock, or a clock tile's settings): a tap
  shows it, a tap hides it, and it is hidden again whenever home is left.
- Words on small tiles are shown whole or not at all; nothing is cut through the middle of a letter.
- Seen on the emulator with a made-up metric. Not tried on a real phone.
- **A reminder's page shows the reminder** (Jim: "just a screen with the name of it and a button to manage in
  eumeter"): the words, when, the repeat, the note, Done / Later / Edit, its set and its history, all here
  (`RingPage.ReminderHere` → ui-core `reminder/FamilyReminders.kt`; eumeter's op `clock-reminders`). Putting it on home
  and deleting the set stand under it.
- **History in words** (ui-core `reminder/ReminderHistory.kt`, `ReminderHistoryView.kt`, for eumeter, eutime and
  eucalendar alike): by day, the reminder's own words first, then the time and what came of it ("Answered 12 min later",
  "Not answered", "Done"); one that rang many times in a day is one line, opened by a tap. The stored row is unchanged
  (the words in `valueText`, the seconds an answer took in `valueInt`, the engine's stamp in the note's first line);
  `ui/data/SaidEntry.kt` is the one place that turns any such row into words, and the log, a session, the data page, a
  report and a tile ask it. Cause of rows with no words: eumeter's entry sheet showed the seconds in "Value" and saved
  them over the words. Mended; words already lost cannot come back, and such a row says "Reminder".

## Made plain, 2026-12-28

- **The computer rings.** An alarm or timer of eutime's own now sounds on the computer until Off is pressed in the bar
  at the top of the window (`DeskRing`, one hour at most as on the phone), whether notifications are on or off. It
  rings only while eutime is open: closing the window ends the program and nothing is kept running, so the editor says
  where the alarm is set that with eutime closed it does not ring (`EditorPlace.OWN_ON_DESKTOP`).
- **A timer has Start, Pause and Reset**, with +1 min while it runs and Off while it rings. The tile's Stop, Record and
  Link are gone and so is the paragraph that explained them; linking stays on the timer's page, a linked timer records
  itself when it finishes, and Reset never records (§9.2, §11.3 stand).
- **Every timer stays** (§12 without its exception): the system's "set a timer" starts a kept timer on the grid
  (`startOnGrid`), so "Once" and "Keep on this page" are gone.
- **The Data page counts on the computer too**: each run of an own timer is a row there as on the phone
  (`own-events.csv`). Runs of a timer that eumeter keeps are still eumeter's and are not in the figure; its sentence
  says so.
