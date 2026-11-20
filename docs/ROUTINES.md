# Routines (design, 2026-11-18)

Jim, 2026-11-18: a routine is **a trigger condition and its
consequences**. Within those bounds it can be as flexible as anyone wants.
Alarms are only one possible trigger. Two examples:

- **Morning (the typical case).** The alarm is turned off → "awake" becomes
  true → the morning page shows today's reminders, the weather outlook and
  the messages that came in the night.
- **Evening.** 17:00 → the home changes layout → a text entry records the
  period as "evening" (cycling morning / afternoon / evening) → a health
  survey is asked → the day's business news is presented.

R1 (time and alarm triggers, Record and Ask) is built; triggers from any
family app are built as well (§7). Neither has run on a phone yet.

## 1. Shape

```
Routine
  name, on/off
  trigger      one of §2
  only if      optional guards (§3), all must hold
  then         an ordered list of consequences (§4)
  scope        the general record, or one room (rooms stay separate)
```

A routine is **record data**, like a metric. It syncs, has a uid, and is
edited the same way on phone and desktop. Firing it is a separate matter
(§5).

## 2. Triggers

| Kind | Examples | Comes from |
|---|---|---|
| Time | at 17:00; weekdays at 07:30; every 2 hours from 9 to 17; sunrise or sunset at a place | eumeter's clock (exact alarms) |
| Alarm | answered (turned off), snoozed, "no response" | eumeter's alarm engine, **after** the ring has stopped |
| Timer / reminder | a timer ends; a reminder is marked done | eumeter |
| Room | a session starts, pauses or ends; the person enters or leaves a room | eumeter |
| Metric | an entry is recorded; a value crosses a level; a boolean turns true; a goal is met or missed | eumeter |
| Phone | first unlock of the day; screen time passes N hours | euhome (phone-use) |
| Family | a weather condition window opens (euweather); N messages waiting (eumessages); later: arriving at a place (eumaps), an event starting (calendar) | the family's seams |
| By hand | a tile or a home button "Run Evening" | the person |

## 3. Guards ("only if")

- Days of the week, a window of time, or a date range.
- "Not yet today" (fire at most once a day), or "once per period" for a
  metric's period.
- In a room, or not in a room; a session running.
- A metric condition: "awake isn't true yet", "mood was below 4".

## 4. Consequences

| Category | What it can do |
|---|---|
| **Record** | Set a metric: a boolean true or false, a number, +N, or a text. Text can use the time, the date or the routine's name, and can **cycle** through a list ("morning → afternoon → evening") in order, or pick by time of day. Each entry is marked as written by the routine, and can be undone from the routine's history. |
| **Ask** | Ask for a metric's value, using that metric's own input. Start a survey. Ask one quick question that is saved as a text entry. |
| **Present** | Open a page that comes up on the trigger, built from tiles like any page: reminders due today, messages waiting (eumessages' face), the weather outlook (euweather's face), metric summaries, a note, a family link. The hue, notes and pulse buttons stay available on it. Anything from the internet, such as news, comes through a family app that has internet. eumeter only shows its face or link. |
| **Change the home** | Switch to another layout or arrangement; make a drawer the home for a while; enter a room and/or start its session; change the background or theme colour. |
| **Tell** | Post a reminder-style notification ("Evening: take the survey"). |

Consequences run in order. A Present page can show what the Record steps
just wrote.

## 5. Running one: the rules

1. **Alarms ring regardless** (INTEGRATION.md §2, rule 6). An alarm trigger
   runs only after the ring has stopped, outside the ring path. A routine
   never delays, silences or cancels an alarm.
2. **Where it fires.** Device triggers (alarm, unlock, a room entered here)
   fire on the device where they happen. Time triggers fire on every
   device that has the routine, but anything they record gets a uid derived
   from the routine, its local date and its slot. Two devices firing the
   same slot therefore write the same row, and the record keeps one. This
   is the same rule that makes resets converge.
3. **Rooms stay separate.** A room's routine records into that room. A
   general routine never writes into a room, and a room's never writes into
   the general record.
4. **Nothing destroys.** A routine adds entries, opens pages and changes
   which layout shows. It never deletes data.
5. **Plain until asked.** The common cases ("on this alarm", "at this
   time") take one screen. Guards and multi-step chains sit behind "More".

## 6. Stages

| Stage | What |
|---|---|
| R1 | Model and sync, the routine editor (Settings › Routines, plus "Make a routine" from an alarm's or metric's settings), time and alarm triggers, the Record and Ask consequences |
| R2 | Present (the morning page as an ordinary page on a trigger) and Change the home |
| R3 | Room, metric, timer and reminder triggers; guards |
| R4 | Family triggers and faces: euhome's first unlock, euweather's condition windows, eumessages' waiting count; later places and calendar |

R1 alone already covers the morning case: alarm off → "awake" true → the
survey asked.

## 7. Triggers from any family app (built 2026-11-19)

Jim, 2026-11-19: "eumaps can have place based routines, all apps in the
family can trigger routines." This pulls the family half of R4 forward; the
table's R2 (Present, Change the home) is still to come. Built, compiled and
unit-tested; **not run on a phone**.

**The mechanism** (one shape for every app: eu-common `FamilyTriggers`):

| Step | Phone (eu-seam `EuTriggers`) | Computer (eu-desk `DeskTriggers`) |
|---|---|---|
| An app offers triggers | answers `triggers` on its door, **to eumeter alone** (the caller as Android names it): `{app, triggers:[{id, label, note, params:[{key, label, any, choices:[{value, label}]}]}], note}` | `triggers` on its socket |
| eumeter says what routines use | answers `triggers-wanted` to the calling app: `[{trigger, params}]` | `triggers-wanted {app}` on eumeter's socket |
| An app fires | `EuTriggers.fire`: asks `triggers-wanted` first and sends `trigger` only when a routine wants it: `{app, trigger, params, at, fire, label}` | `DeskTriggers.fire`, the same two steps |

**What eumeter accepts** (`EumeterOffers` → `RoutineEngine.onFamilyFire`):
the caller is the package Android names, must be a family app in `EuApps`,
signed alike (FAMILY_SEAM on the door, and `checkSignatures` again), and the
firing must name that same app (`FamilyTriggers.vet`: no app can fire another
app's trigger). A firing older than 30 minutes (R1's late limit) or more than
5 minutes ahead is refused. Matching (`Routines.matchesFire`): the routine is
on and general, its trigger is `family` with the same app and trigger id, and
every parameter it names has the firing's value (none, or "*", = any).

**Convergence** as R1: the firing's slot is `f@<app>@<trigger>@<fire id>`,
and each Record step's entry uid is derived from routine, step and slot
(`SyncStamp.routineFireUid`). The same firing delivered twice, or seen on
two devices (a fire id the app derives from the event, e.g. a run's id),
writes one row. A ledger of firings already run (two days, on the device)
keeps a re-delivery from asking twice.

**Stored** as a routine trigger `{"kind":"family", "app", "trigger",
"params":{…}, "label", "paramLabels":{value: words}}` — the words are kept so
the routine reads well while the app is absent. Older builds keep it as an
unknown trigger and never fire it.

**The editor** (Settings › Routines › a routine): a third chip, "From an
app", appears only when an installed family app offers a trigger (or the
routine already has one). Its chooser is folded by app in the family's order
(`EuApps.ALL`), never A–Z; each parameter is one button with "any" first and
the app's choices in its own order; the app's note says when it fires.

**Providers built:**

- **eumaps — "Arrive at a place", "Leave a place"** for the person's saved
  places. eumaps has no background location and no geofencing access, and
  none was added: the fixes are the ones the map already receives while it
  follows the person (◎, app in front), so the triggers fire **only while
  that runs** — the editor says so. Arriving = within 100 m, leaving = beyond
  160 m, fixes vaguer than 150 m ignored, and a watch resumed after more than
  30 minutes starts again without events (eu-common `PlaceWatch`). Off until
  the person turns on eumaps › Settings › "Saved places for eumeter's
  routines"; off, the triggers are offered with no places and a line saying
  where to turn it on. Only a place's id and name cross; coordinates stay in
  eumaps.
- **euclock — "A stopwatch starts", "A stopwatch stops"**: the moment and
  the run's id only (never its name, tags or laps).

**Desktop (2026-11-20):** routines run on eumeter desktop too
(`DesktopRoutineEngine`): time triggers while it is open, family triggers from
desktop apps over its socket (euclock desktop offers its stopwatch triggers),
the same derived uids as the phone. The editor and list are the phone's
screens, shared from ui-core. Alarm triggers fire on the phone only.

**Open for Jim:**

1. eumaps' triggers only work while the map is open and following. True
   background arrival needs either Android's geofencing (Google Play
   services, a new dependency) or background location
   (`ACCESS_BACKGROUND_LOCATION`, a new permission for eumaps): both are his
   call.
2. Content-free triggers (euclock's) are sent whenever a routine uses them,
   with no switch in euclock; eumaps' carry place names, so they sit behind
   eumaps' own switch. Is a routine naming a trigger enough consent for
   content-free triggers?
3. Room-scoped routines (R3) will need the same matching with the room's
   scope; family triggers fire general routines only for now.

