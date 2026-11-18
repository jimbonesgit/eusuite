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
