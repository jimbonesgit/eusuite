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
  keeps today's behaviour. A double-tap (or the tile's menu) opens euclock
  at that item.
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
| C3 | The alarm, timer and reminder list from eumeter's engine; edit through the seam; double-tap from eumeter's tiles |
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

Also in eumeter: a tile's **double-tap** on an alarm, timer or reminder opens
euclock at that item (`family/Euclock.kt`, through `onViewMetricLog`; other
tiles, or no euclock, go to the data page as before) — Settings › "Open alarms,
timers and reminders in euclock" (on, shown only with euclock installed) turns
it off; the metric editor has **"In euclock"**; `eu://eumeter/metric/<uid>?do=edit`
opens eumeter's own editor (`do=reminders` the reminder manager); capture took
an **`entry`** kind (`CaptureActivity`: a length of time for a DURATION metric,
chooser + one ask the first time, "without asking" per app in Settings ›
Family; logged through LogMetricEntryUseCase, which decides the room); and
**clock-use** is a stream eumeter seals like messages-use (`FamilyUseImportUseCase`).
Not done: a double-tap *menu item* in edit mode (the double-tap itself is the way in).

| §1 / §4 item | Status |
|---|---|
| Stopwatches, laps, notification each, history, tags (C1) | built before; kept |
| Assign a run or any lap to an eumeter metric, during or after (C2) | built: during = chosen while it runs, sent when stopped from the screen (a stop from the notification leaves it "waiting", one tap on the run sends it); after = from the run page, per run or per lap |
| `clock-use` rows, one per run and per lap | built (eu-common `ClockUse`; euclock `use` op behind "Let eumeter record these", off by default) |
| Its own data page on shared code | built: figures from `ClockUse.summary` over the same rows, the week drawn by eu-look `EuWeekHours`; alarm answers from eumeter (`clock-answers`) or from the own engine's rows; export as CSV |
| One list of everything that rings, next ring first | built (Alarms tab; `EuSortButton` Next ring / Name) |
| The day ahead as a strip | built (Alarms tab) |
| Edit through eumeter's editor, or euclock's richer one | built: euclock's editor (several times, days or once, words, snoozes, on) writes through eumeter; "Edit in eumeter" / "Manage in eumeter" / "Data in eumeter" open eumeter |
| Double-tap / menu from eumeter's tiles opens euclock | double-tap built; editor button built; edit-mode menu item not built |
| Timers: several at once, presets, countdowns that ring (C4) | built (Timers tab: presets, other length + keep as preset, pause / +1 min / stop / Off); with eumeter they are eumeter TIMER metrics ringing through its alarm path |
| Standalone plain alarm and timer engine | built (`OwnEngine`, `RingService`, `RingActivity`, `BootReceiver`): exact `setAlarmClock`, foreground ring service with a sound chain to a generated tone, volume lift, vibration, 1 h cap then missed, guard signal + screen restart a silent ring, Off/Snooze stop the service first, boot restore, `alarm.log` (Settings › Share alarm log). Stands aside (schedules nothing) when eumeter answers, and hands its alarms and running countdowns over |
| Clock face in the family look, other time zones | built (Clock tab) |
| Desktop (C5) | not started |

Open: the mark C2 is still the launcher icon from C0; the own engine has no
sound picker (it rings the phone's default alarm sound).
