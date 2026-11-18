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

Nothing here is built yet.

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
