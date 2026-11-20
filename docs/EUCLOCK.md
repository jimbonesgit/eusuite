# euclock: the family's home for time (recommendation and plan, 2026-11-18)

Jim, 2026-11-18: "Should alarms and stopwatches be a new euclock app? …
the richness couldn't really be done in tiles, and eumeter loses nothing
if the apps talk well to each other, so I think I'm sold on euclock getting
separated."

**Recommendation: yes, build euclock, with one line drawn carefully.**

- **euclock owns** the *time-keeping you do*: stopwatches (several at once,
  laps), quick timers, a clock face, and one place that shows every alarm,
  timer and reminder.
- **eumeter keeps** the *ringing engine* for its ALARM, TIMER and REMINDER
  metrics. That engine was hard-won (the silent-alarm incident of
  2026-10-27: exact alarms, the ring service, boot safety). An alarm must
  ring regardless, and moving that engine buys nothing. euclock creates and
  edits alarms through eumeter when eumeter is installed, and reaches its
  ringing through the seam.
- **Standalone first** (INTEGRATION.md §10.1): without eumeter, euclock
  keeps a plain alarm and timer of its own, so it works alone. With
  eumeter, its own plain one steps aside and eumeter's engine does the
  ringing. There is never a second ringing engine on a phone that has both.

## 1. What euclock does

| Area | What |
|---|---|
| **Stopwatches** | Start one with a tap; start more while others run. Each counts up, takes laps without stopping, and can be paused or ended. A running one has its own notification with Lap and Stop. |
| **Assign, during or after** | A stopwatch run, or any lap, can be given to an eumeter metric (a duration entry), given tags, or left unassigned. Unassigned runs stay in euclock's history. "Start now, decide later" is the point. |
| **Timers** | Several at once, with quick presets. With eumeter installed, a timer can also be one of eumeter's TIMER metrics. |
| **Alarms and reminders** | One list of everything that will ring, from eumeter's engine: next ring first, and the day ahead drawn as a strip. Editing opens the same quick-alarm editor, through the seam. |
| **Clock** | A large face in the family look; other time zones if wanted. |
| **Its own data page** (the Mirror principle, §10.6) | When you start and stop things, time per tag or metric, laps per run, alarm answers and snoozes over the weeks. The same rows are offered to eumeter as a `clock-use` stream, so the in-app view and eumeter's are one view. |

## 2. How it fits with eumeter

- eumeter's clock face, alarm and timer tiles **stay as they are**. A tap
  keeps today's behaviour, and a double-tap still opens the item's history
  (Jim, 2026-11-20: "double tapping an alarm shouldnt open euclock but
  history as it did before"). The way into euclock is the editor's "In
  euclock".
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
| C3 | The alarm, timer and reminder list from eumeter's engine; edit through the seam; "In euclock" from eumeter's editor |
| C4 | Timers (own, or eumeter's TIMER metrics); euclock's plain standalone alarm for phones without eumeter |
| C5 | Desktop |

## 5. Decisions for Jim

1. The line above: eumeter keeps the ringing engine, and euclock is the
   home and the editor. (Recommended.)
2. The name "euclock", and its mark: **C2 chosen by Jim, 2026-11-18** (twelve dial dots as ticks, the four quarter dots larger, two gradient hands; `docs/marks/euclock-candidates.png`).

## 6. Built (2026-11-20) — honest status

Jim, 2026-11-20: "eumeter should be able to do alarms and stuff as before,
but installing euclock makes it work in euclock style and provides more
options." C1 had been built alone; C2–C4 are now built, phone only. **Nothing
below has run on a device.** Verified: everything compiles (`:euclock:assembleDebug`,
`:app:compileFastKotlin`) and the unit tests pass (`:eu-common:test`,
`:euclock:testDebugUnitTest`, `:app:testFastUnitTest`).

**The line, as built.** eumeter alone: its ALARM / TIMER / REMINDER metrics and
tiles behave exactly as before; its engine (exact scheduling, ring service,
snooze, boot) was not changed. With euclock installed: the same items are
listed, edited and started in euclock, through new seam ops on eumeter's door
(eu-common `FamilyClock`; eumeter `family/ClockDoor.kt`, answered to euclock
alone). A change is a patch of the metric's config (`family/ClockConfig.kt`,
every other key and every richer time kept), after which eumeter's engines
re-arm from the saved row as after any save. One ringing engine per phone:
eumeter's. Uninstalling euclock leaves eumeter's items as they are.

| Op | What |
|---|---|
| `clock-list` | every live alarm, timer, reminder: next ring, rings in a window (the strip), plain times + count of richer ones, snoozes, words, timer run, reminder lines, ringing |
| `clock-edit` | create (alarm/reminder get a tile on the main home's first page; timers none) or change |
| `clock-arm` | the switch (a reminder line by index, through ReminderEngine.setArmed) |
| `clock-delete` | ARCHIVES in eumeter (ArchiveNoteUseCase: back from the archive with history); euclock asks first |
| `clock-timer` | start / pause / resume / stop / discard / extend through TimerEngine; `quick` = one of euclock's quick timers, a TIMER metric marked `euclockQuick` with no tile, reused when idle |
| `clock-answers` | each alarm ring in a window from eumeter's alarm entries (outcome, latency, snoozes from the ring's note) |

Also in eumeter: a tile's double-tap opens the item's history, as before
(the double-tap into euclock was built, then taken out at Jim's word,
2026-11-20); the metric editor has **"In euclock"** (`family/Euclock.kt`); `eu://eumeter/metric/<uid>?do=edit`
opens eumeter's own editor (`do=reminders` the reminder manager); capture took
an **`entry`** kind (`CaptureActivity`: a length of time for a DURATION metric,
chooser + one ask the first time, "without asking" per app in Settings ›
Family; logged through LogMetricEntryUseCase, which decides the room); and
**clock-use** is a stream eumeter seals like messages-use (`FamilyUseImportUseCase`).

| §1 / §4 item | Status |
|---|---|
| Stopwatches, laps, notification each, history, tags (C1) | built before; kept |
| Assign a run or any lap to an eumeter metric, during or after (C2) | built: during = chosen while it runs, sent when stopped from the screen (a stop from the notification leaves it "waiting", one tap on the run sends it); after = from the run page, per run or per lap |
| `clock-use` rows, one per run and per lap | built (eu-common `ClockUse`; euclock `use` op behind "Let eumeter record these", off by default) |
| Its own data page on shared code | built: figures from `ClockUse.summary` over the same rows, the week drawn by eu-look `EuWeekHours`; alarm answers from eumeter (`clock-answers`) or from the own engine's rows; export as CSV |
| One list of everything that rings, next ring first | built (Alarms tab; `EuSortButton` Next ring / Name) |
| The day ahead as a strip | built (Alarms tab) |
| Edit through eumeter's editor, or euclock's richer one | built: euclock's alarm and timer editor IS eumeter's (the shared fields below), writes through eumeter, plus the On switch; "Edit in eumeter" / "Manage in eumeter" / "Data in eumeter" open eumeter. A single reminder: words + one time in euclock; a set: eumeter's manager |
| Way in from eumeter | editor's "In euclock" (double-tap stays history, Jim 2026-11-20) |
| Timers: several at once, presets, countdowns that ring (C4) | built (Timers tab: presets, other length + keep as preset, pause / +1 min / stop / Off); with eumeter they are eumeter TIMER metrics ringing through its alarm path |
| Standalone plain alarm and timer engine | built (`OwnEngine`, `RingService`, `RingActivity`, `BootReceiver`): exact `setAlarmClock`, foreground ring service with a sound chain to a generated tone, volume lift, vibration, 1 h cap then missed, guard signal + screen restart a silent ring, Off/Snooze stop the service first, boot restore, `alarm.log` (Settings › Share alarm log). Stands aside (schedules nothing) when eumeter answers, and hands its alarms and running countdowns over |
| Clock face in the family look, other time zones | built (Clock tab) |
| Desktop (C5) | built 2026-11-20, compiled, never run: `euclock-desktop/` (see §7) |

Open: the mark C2 is still the launcher icon from C0.

### 6.1 One alarm, one editor, one sound (2026-11-20)

Jim: "sound picker of course we want in euclock, with the random option
like eumeter. alarms should be well integrated and not confusing between the
two apps. they are shared and the same. if euclock installed its a manager of
the eumeter ones, if eumeter not installed stands alone, but dont want
duplicating work." **Compiled and unit-tested; nothing has run on a device.**

**Shared now (one copy each):**

| What | Where | Used by |
|---|---|---|
| The ring-sound picker (Random first, the phone's default alarm, its alarm-sound library with a preview on each pick, a file) | `ui-core/src/phone/.../phone/RingSounds.kt` `RingSoundRow` — moved unchanged from eumeter's ManageScreen | eumeter's alarm and timer fields (previews still through its own AlarmSoundPlayer); euclock's editor (via `LocalRingSoundRow`, provided in MainActivity) and its standalone timer sound in Settings |
| The sound vocabulary and the per-ring pick (`""` random each ring, never the same twice running; `"system"`; a URI) | same file, `AlarmSounds` / `alarmSoundUri` — **moved byte-for-byte** out of eumeter's `AlarmEngine.kt`; the engine imports it and calls exactly what it called | eumeter's AlarmEngine (unchanged behaviour); euclock's OwnEngine |
| The alarm's fields (name, times with every repeat kind, Message on ring, Ring sound, Snooze switch + minutes) | `ui-core/.../time/AlarmFormFields.kt` `AlarmFormFields` — moved from eumeter's ManageScreen `AlarmTypeFields` | eumeter's metric editor; euclock's editor |
| The timer's fields with its sound | same file, `TimerFormWithSound` (from ManageScreen `TimerTypeFields`) | both |
| The patch of eumeter's config, the listing item, the words | `ui-core/.../time/ClockConfig.kt` (`applyEdit`, `withAlarms`, `soundOf`, `itemOf`, `alarmWords`) | eumeter's ClockDoor; euclock's own engine (an own alarm IS an eumeter alarm config) |

`ui-core/src/phone/kotlin` is phone-only shared source: ui-core's own jar
(and so the desktop) never compiles it; `:app` and `:euclock` add it as a
source dir. euclock also compiles ui-core `time/` and `reminder/` and the one
file `util/AlarmConfig.kt` (its neighbours need the whole home surface), the
way eufiles takes ui-core `files/`.

**The seam** (eu-common `FamilyClock`): `Item` carries `alarms` (the stored
array, every kind of time) and `sound`; `Edit` takes `alarms` (replaces the
whole array, wins over `times`) and `sound` (`""` = back to random). Stored
exactly where eumeter's editor stores them (`alarms`, `alarmSound`).

**euclock's editor vs eumeter's, for the same alarm:** the same composable,
so the same: name, several times, each Once / dated / Daily / Weekly /
Monthly / every N minutes, hours, days or weeks / a seeded random window,
Message on ring, Ring sound with Random, Snooze on/off and its minutes;
eumeter's own checks on save (`alarmItemsProblem`) and its auto-name ("Alarm
07:30"). euclock adds On (eumeter's tile does that on its home). Timers:
name, countdown / stopwatch, length, Ring sound. Nothing that eumeter's alarm
editor has is out of reach in euclock. A reminder SET is still edited in
eumeter's manager (euclock arms its lines).

**Standalone** (no eumeter): an own alarm is now eumeter's config (`alarms`,
`alarmsOn`, `alarmMessage`, `alarmSound`, `snoozeMinutes`), rung by eumeter's
own rules (`parseAlarmSpecs` / `nextAlarmAt`; euclock's copy of the anchor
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
it." / "euclock's own: eumeter isn't on this phone"), as the Alarms tab and
Settings already did; euclock looks again at eumeter on every return to it
(not only every 30 s), so a change made in eumeter is there at once; eumeter
reads its record live, so a change made in euclock is there at once. Icons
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
| The seam: `clock-sound` (`list`, `has`) and the audio piped through eumeter's door, `content://com.eumeter.eumeter.family/sound/<hash>.<ext>` ("w" in, kept only if it hashes right; "r" out) | eu-common `FamilyClock.OP_SOUND` (tested); eu-seam `EuPipe` + `EuOffers.openFile`; eumeter `ClockDoor.sound` / `openSound`, euclock alone |
| euclock: always its own copy; with eumeter, each picked sound handed to eumeter before the alarm is saved (`carry`), eumeter's library listed with its own, eumeter's sounds fetched to preview; the hand-over of own alarms carries the audio (an alarm whose sound eumeter didn't take stays here, ringing) | euclock `ClockSounds`, `Eumeter.giveSound/fetchSound`, `Ringing.save`, `OwnEngine.handOverIfEumeter` |

**The ring path is unchanged.** `AlarmSounds.resolve` hands it the app's
own file (`file://…/files/sounds/…`) for a stored sound, or the copy of an
old picker URI; the services' chains (chosen → default alarm → ringtone →
notification → generated tone) are as they were. A stored sound not on this
phone (the record synced from another phone) resolves to the phone's default
alarm, where the chain would have landed for that phone's picker URI anyway;
anything the new code can't place resolves exactly as before.

**Lazy migration.** Old picker URIs are copied at arm time (eumeter's
`rescheduleAll`, euclock's own `reschedule`; on a thread of their own, after
arming; config untouched, tried once per run) and at edit time (the form
takes the reference, saved with the edit). Unreadable ones are left as they
are.

Not built: the audio does not travel between phones with the record (each
phone keeps its own copies), and eumeter does not fetch from euclock (only
euclock asks).

## 7. Desktop (C5, 2026-11-20) — honest status

Built and compiled (`:euclock-desktop:compileKotlin`, `:desktop:compileKotlin`);
**never launched**. Clock · Alarms · Timers · Stopwatch on the phone's own
code: `core/` and `shared/` (the tabs, the stopwatch pieces, the `Clocks`
interface the screens talk to) are compiled by both modules as source.
With eumeter desktop running, euclock lists and edits eumeter's items over
eumeter's family socket with the phone's ops (answered by
`desktop/store/ClockDesk.kt` through ui-core `ClockConfig`, the code the
phone's ClockDoor uses). One engine: eumeter desktop's ReminderTicker and
DesktopTimers notify (the phone rings); euclock desktop notifies only for
its own plain alarms and timers, and only while eumeter isn't running, and
hands them over when it is. `install-desktop.sh euclock`.

**Same code, both (2026-11-20, later):** the editor (`shared/Editor.kt`:
ui-core `AlarmFormFields` / `TimerFormWithSound`, eumeter's checks, On,
the reminder's time, delete) and the data page (`shared/ClockData.kt`:
`ClockUse.summary`, `EuWeekHours`, answers, the switch, CSV) are one file
each, compiled by both modules. `EditorPlace` holds the only differences:
the "whose alarm" line (phone: "… eumeter rings it." / "euclock's own:
eumeter isn't on this phone, so euclock rings it."; desktop: "… eumeter
notifies for it here; the phone rings it." / "euclock's own: eumeter isn't
running, so euclock notifies for it while euclock is open."), 12/24 h, and
how eumeter's pages open. No ring sound row on the desktop (none provided:
the desktop doesn't ring); the alarm's sound is kept. Runs and laps are
given to eumeter metrics (`DeskGive.kt`). **`clock-use`:** euclock desktop
answers `use` on its socket while "Let eumeter record these" is on (off by
default; `DeskUse`); eumeter desktop asks hourly, a day at a time, and
seals the phone's files (`clock-use/<writer>/<date>.csv`, same metrics and
uids; `desktop/store/DesktopFamilyUse.kt`). Left: eumeter desktop's `open`
ignores `do=reminders` / `do=edit` (it shows the item); see
`docs/DESKTOP_PARITY.md`.
