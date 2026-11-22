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

Where they are managed: the gear on eumeter's home › **Manage routines**
(beside Manage surveys and Manage tags; Jim, 2026-11-22), and Settings ›
Routines; the same list. Called by anything, conditions and "Hide the
clock": §11.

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
- **eutime — "A stopwatch starts", "A stopwatch stops"**: the moment and
  the run's id only (never its name, tags or laps).

**Desktop (2026-11-20):** routines run on eumeter desktop too
(`DesktopRoutineEngine`): time triggers while it is open, family triggers from
desktop apps over its socket (eutime desktop offers its stopwatch triggers),
the same derived uids as the phone. The editor and list are the phone's
screens, shared from ui-core. Alarm triggers fire on the phone only.

**Open for Jim:**

1. eumaps' triggers only work while the map is open and following. True
   background arrival needs either Android's geofencing (Google Play
   services, a new dependency) or background location
   (`ACCESS_BACKGROUND_LOCATION`, a new permission for eumaps): both are his
   call.
2. Content-free triggers (eutime's) are sent whenever a routine uses them,
   with no switch in eutime; eumaps' carry place names, so they sit behind
   eumaps' own switch. Is a routine naming a trigger enough consent for
   content-free triggers?
3. Room-scoped routines (R3) will need the same matching with the room's
   scope; family triggers fire general routines only for now.


## 8. Block apps (built 2026-11-21)

Jim, 2026-11-21: "enabling through euhome … blocking certain apps for
certain time periods. People with app addictions … have started using apps
that do this … either fully make it not do anything besides emergency, or …
custom selection … generally that's just one element of the flexibility we
want built into routines." Built, compiled and unit-tested; **not run on a
phone**.

Jim's decisions, 2026-11-21 (built the same evening, §8.6): "keep settings
open, emergency end with a wait, can have phone calls or messages from
certain contacts or things be exceptions to blocks … including as groups,
like if i have a friend group or family group i can say these sets get
through or only family group".

### 8.1 The step

"Block apps" is a step in the same list as Record and Ask
(`RoutineStep.BlockApps`, stored `{"kind":"block", …}`), so a routine can
record, ask and block in any order. Older builds keep it as an unknown step
and skip it. Three parts, one small dialog (ui-core `RoutineBlockStep.kt`):

| Part | Choices |
|---|---|
| **What** | All but essentials · Block these · Allow only these. A list is picked from the launcher's own app list, each with a tick, with Select all / Deselect all in the family's selection bar (`EuSelectionBar`) and a search, in the folded chooser (`FoldedGroups`). |
| **For how long** | For a while (15 min, 30 min, 1 h, 2 h, 4 h or any number of minutes) from when the routine runs, or until a time (the next HH:mm after it runs). A day at most. |
| **How firm** | **Firm** (default): no way out until the end, except the emergency end on euhome's block screen, which counts down first: **Emergency end waits** 1 min (default), 5 min or 15 min, chips under Firm. The step's line names it only when it isn't 1 min ("…, firm, emergency end after 5 min"). **Gentle**: a pause screen; after 10 s "Open anyway" opens the app for 5 minutes; the block can be ended. |
| **Calls and messages** | **As usual** (default): the block only keeps apps closed. **Only from chosen people**: people and groups picked in the same kind of chooser (§8.6); everyone else's calls and messages wait quietly until the block ends. |

**Always open, in every mode, whatever was ticked** (eu-common
`AppBlocks.ALWAYS_OPEN` plus the phone's own, `Blocks.essentials`): calls
and emergency calls (the dialer, telecom, emergency info), texts (the
default SMS app), the clock and alarms (the default clock app, eumeter,
eutime), euhome, **Android's Settings** (Jim: "keep settings open"), the
system's shade and permission screens, every home screen and every
keyboard. Because Settings is open, a person can always switch euhome's
App blocking off under Accessibility, even during a firm block: a firm
block is a firm intention, not a lock the phone's owner cannot open. The chooser shows these in their own group,
untickable. Alarms ring regardless: eumeter's and eutime's ring screens
are in eumeter's and eutime's packages.

### 8.2 Who does what

- **eumeter** decides what and until when, and asks. It holds no access for
  this (no new permission). When a routine fires, the step becomes a block
  (`Routines.blockOf`) whose id is derived from the routine, the step and
  the firing, as Record's entry uids are, so the same firing twice is one
  block. It goes to euhome over the family seam:
  `block-start` / `block-stop` / `blocks` / `use` on euhome's door
  (`com.eumeter.euhome.family`, `EuhomeOffers`), answered to eumeter alone.
- **euhome** keeps the blocks in a small file (`blocks.json`, eu-common
  `AppBlocks.Book`) written on every change, so they hold through eumeter
  closing, euhome's process dying and a reboot, and end on time with
  nothing running. On boot, an update, a clock or zone change, and whenever
  its service is bound again, it settles the book (`reconcile`: a block
  that ended while the phone was off is finished at its own end time) and
  puts each running block's notification back.
- **Visible**: euhome's notification, "Blocking 12 apps until 18:30", with a
  countdown, gone by itself at the end (`setTimeoutAfter`); a gentle block
  has End on it. The routine's editor shows the same line under its name,
  with End for a gentle block. A firm block has no End anywhere in eumeter.
- **A firm block ends early** only from euhome's block screen:
  "Emergency: end this block" starts a visible countdown, "Ending
  “Evening” in 42 s", with "Keep the block" under it. Leaving the screen
  also cancels it. At zero the block ends, and the row says it ended in an
  emergency. The wait is the step's choice (Jim, 2026-11-21): 1, 5 or 15
  minutes, default 1 (`emergencyMin` in the step, `emergencyWaitS` on the
  block; a step from before reads as 1 minute). The countdown shows m:ss
  above a minute. euhome's book refuses an emergency end asked before the wait has
  run (`Book.stop(…, emergencyAskedAt)`), so the rule holds whatever
  screen asks.
- **No euhome**: the step says so in its dialog, with "Get euhome" (the
  phone's own store chooser, never forced). When the routine fires, a quiet
  notification says the apps weren't blocked; every other step runs.
  **euhome without the switch**: the dialog says "Turn on in euhome", which
  opens euhome's page at its App blocking section (explained there, one tap
  from Android's switch). Asked only once a Block apps step is being made.

### 8.3 How euhome keeps them closed — and why this way

An **accessibility service of its own** (`BlockService`, separate from the
lock service, so it is switched on by itself): Android tells it which
app's window came to the front — the package name only
(`typeWindowStateChanged`, no window content). When a running block names
that app it goes home and the calm block screen (`BlockedActivity`, family
look) says "Blocked by “Evening” until 18:30", with Home and Phone.

Chosen over **usage-stats polling plus an overlay** because:

1. It is told at once; polling asks every second or so, needs a
   foreground service running for the whole block, and still lets the app
   show for up to a poll.
2. Android keeps an accessibility service bound through process death and
   reboot for as long as the person leaves it on — the blocks survive
   without euhome keeping itself alive.
3. An accessibility service may open a screen from the background, so no
   second special access ("display over other apps") is needed.

The cost: it is an accessibility grant, which Android words strongly. It
has **no feedback type**, like the lock service, so Android does not list
it among "real" accessibility services and Compose apps stay off their
slow accessibility path (the 2026-10-28 stall) — **to check on the phone**.

### 8.4 What is recorded

One **raw row per block** (feedback: data, not summaries), a family use
stream like messages-use: `block-use/<writer>/<date>.csv`, sealed once a day
is over, main record only (eu-common `AppBlocks.rowOf`):

    kind     firm | gentle
    subject  routine=<uid>;what=essentials|block|allow;apps=12;ended=time|stopped|emergency;opened=<n>[;held=<n>]
    start    when it began
    end      when it actually ended
    value    opens it stopped

`held` is there only for a let-through block (§8.6): how many calls and
messages it held. Which apps a block named, and who called or wrote, never
leave euhome. eumeter makes one archived
metric, "Opens stopped by app blocks", for the person to put on home.
Room rules as for every family stream: main record only; a room's routine
never runs (§5.3), so it never blocks.

### 8.5 On the computer

Out of scope: blocking desktop programs isn't trivial (no single "which
window is in front" hook across X11 and Wayland, and no way to keep a
program from starting short of killing it). The desktop keeps the step,
shows it in the routine, and skips it when the routine runs there.

### 8.6 Let through: calls and messages from chosen people (built 2026-11-21)

**What the person sees.** The Block apps step has a fourth part, "Calls and
messages": **As usual** (default) or **Only from chosen people**. "Choose
people and groups…" opens the same chooser as the apps (`FoldedGroups`,
`EuSelectionBar` with Select all / Deselect all, a search): first
**Groups**, which are the person's own contact labels ("Family", "Friends",
each with how many people), then Starred contacts and, with eumessages
installed, "Always through in eumessages". Below them come **People**. Ticking
only Family is "only Family". The step reads "…, firm, lets Family and Mum
through". On with nobody ticked means everyone waits.

While such a block runs:

- **A call** from someone let through rings. Anyone else's call is
  **silenced, never rejected**: it still shows on screen to answer, and is
  in missed calls like any unanswered call. A second call from the same
  number within 15 minutes rings, whoever it is (Android's own "repeat
  callers" rule: someone calling twice may need you).
- **A message** (SMS, Signal, WhatsApp, anything drawn as a conversation)
  from someone let through sounds as usual. Anyone else's makes no sound,
  is kept in the bell and taken off the shade after a few seconds.
- **When the block ends** (on time, a gentle End, or an emergency end), one
  notification says what was held: "5 messages came during “Evening”",
  with the first few listed. A tap opens eumeter's bell, where each one
  opens where it came from.
- **Alarms always ring.** The quiet allows alarms, media and reminders, and
  nothing here touches a ring path.

**Who does what.** eumeter holds no new access: no contacts, nothing. The
chooser asks euhome over the family seam (`block-people`, eumeter only),
and euhome answers with **names and keys only, never a number**
(`LetThrough.Offer`). The step keeps the keys (`p:<contact lookup key>`,
`g:<label>`, `s:starred`, `x:eumessages`) and the names to show, and the
block carries the keys to euhome (`Block.through`; null = off). euhome
reads the contacts, matches each call and message, and keeps what it held
on the phone only, in its bell (message words never reach eumeter's
record). With two let-through blocks at once, a person gets through only if
both let them (the stricter wins, as with apps).

**What euhome asks for, and when.** Nothing until a step turns "only from
chosen people" on. The step then says what is missing and offers "Set up in
euhome", which opens euhome's page at "Let people through a block". Each
grant has its own explained button there, and none is asked again after a
no (the button then opens Android's own page for it):

| Grant | For | Without it |
|---|---|---|
| **Contacts** (new, runtime permission) | knowing whose call or message it is; the groups to choose from | nobody can be matched, so everyone's calls and messages wait |
| **Caller ID & spam / call screening** (new, the `ROLE_CALL_SCREENING` role) | silencing calls from everyone else | calls ring as usual |
| Do not disturb access (already asked for quick settings) | keeping the phone quiet | messages come as usual |
| Notification access (already asked for dots and the bell) | ringing let-through messages; holding the rest | messages come as usual |

euhome also declares `SCHEDULE_EXACT_ALARM` (no prompt: an app targeting
Android 12L gets it at install) to wake at each block's end and lift the
quiet on time with nothing running. The apps are blocked either way:
let-through is additional to blocking, never in its way.

**Why this way for calls: call screening, not do-not-disturb's callers.**
Android's do-not-disturb can let through only "starred", "contacts" or
"anyone". It cannot do "Family" or a hand-picked list. A call-screening app
(`CallGate`, a `CallScreeningService`) is handed every incoming call, with
its number, before the phone rings, and may answer "silence" (Android 10+),
so any choice works. It fails open: if anything is slow or unreadable, the
call rings (Android waits at most 5 s; euhome answers within 3.5). Android
binds a screening app for a contact's call only when the app may read
contacts (Telecom's `CallScreeningServiceFilter`), which is one more reason
contacts are asked for. The cost: only one app holds the role at a time, so
if another app screens calls now, euhome takes its place. Its page says so.

**Why this way for messages: euhome's own do-not-disturb rule, plus ringing
the chosen ones again.** No Android path lets an app stop another app's
notification from sounding except do-not-disturb (a listener sees it only
after it sounded). So while a let-through block runs, euhome switches on
its **own** automatic do-not-disturb rule, "Blocking apps (eumeter's
routines)" (`Quiet`, `AutomaticZenRule` + `ZenPolicy`). The person's own
do-not-disturb settings are never changed. The rule lets alarms, media,
reminders and repeat callers through, lets **calls from anyone** ring (the
screening decides per call), and silences messages and other notifications.
For a message from someone let through, euhome posts one notification of
its own with the same words, on a channel Android lets through
do-not-disturb (euhome holds that access; Android keeps "bypass" only for a
channel made while it does). A tap opens the message where it came from,
and the copy goes when the original goes. The rule is switched off as soon
as no let-through block runs. If the person's own do-not-disturb (or the
bell's "only in the bell") is on as well, Android applies the stricter of
the two, so a let-through call could then be silenced by their own rule.

**Settings stays open.** The quiet can always be switched off from the
shade, and euhome's accesses from Settings.

Code: eu-common `LetThrough` (keys, matching by contact link, number (last
nine digits) or a name only one contact has, repeat callers, fates, the
held book, the offer; `LetThroughTest`) and `AppBlocks` (`through`, `held`,
`EmergencyWait`, `quieting`, `nextEnd`; `AppBlocksTest`); euhome `People`
(contacts), `CallGate`, `Quiet`, `Bell.keepHeld/holdDown`, the page's
section; ui-core `RoutineBlockStep` (the section and `PeoplePickDialog`),
`Routine.kt` (`through`, `let`, `letNames`); eumeter `Euhome.people`.

**Not here:** the desktop keeps and skips the step as before. Missed-call
notifications are never taken down (a call is too important to hide).
Group chats are matched by the person who wrote last, not by the group's
name.

## 9. A routine on home (built 2026-11-21)

"+ › More › A routine" (phone and desktop) picks a routine (in the order
they were made) and puts a 2×1 tile on the current surface:
`WidgetKind.ROUTINE`, config `{"widget":"routine","routine":<uid>}`. A tap
runs it now through the engine's own "Run now" path; its face shows its
name and when it last ran here ("Ran 17:02", "Ran yesterday 07:30",
`RoutineRuns`, device-local, marked by every firing). Hold for edit mode as
on every tile; its gear (tile settings) has "Edit the routine". A tile whose
routine was deleted is ghosted.

## 10. More steps the same framework fits (proposals, not built)

Every step is one entry in the routine's ordered list, with its own JSON
kind, its own small dialog and a line in the list; older builds keep what
they don't know. These would slot in the same way:

| Step | What | Who would do it |
|---|---|---|
| Do not disturb | On for N minutes / until a time, priority only or total silence | euhome (it already holds the DND grant) |
| Start a timer | A countdown of N minutes, ringing like any timer | eumeter's timer engine (eutime's style when installed) |
| Open an app | Bring an app or a family link to the front at the end of the run | eumeter (only while in front) |
| Enter a focus room | Enter a room and start its session; leave it at the end | eumeter (rooms) |
| Quiet the bell | Notifications only in the bell for a while | euhome's bell |
| Brightness / grey screen | Dim, or night light, for a wind-down | euhome (WRITE_SETTINGS already granted) |
| Post a reminder | A plain notification with the routine's words (§4 "Tell") | eumeter |

A step with a duration (Block apps, DND, focus room) could later share one
"for how long" control; built once, it is the Block step's.

## 11. Called by anything; conditions; hide the clock (2026-11-22)

Jim, 2026-11-22: "routines once defined can be called by anything, a room
starting a session, location, weather, any routine can have defined actions
and defined triggers, including conditions and Boolean logic." And: "another
thing routines should be able to do, including options for rooms during
sessions, is hide clock. Ideally on lock screen, home, everywhere, notifs (if
not blocked also). Make it possible to use in limited way without knowledge
of time."

Part design, part built. What is built is marked **built**; it is compiled
and unit-tested and **has not run on a phone**.

### 11.1 The shape

A routine is a **named set of actions**. It does not belong to one trigger:
anything allowed to may start it.

```
Routine
  name, on/off
  actions     the ordered list of §4/§8 (Record, Ask, Block apps, Hide the clock…)
  started by  any number of triggers (below); none = by hand or by call only
  only if     one condition tree (§11.2); absent = always
```

Stored as today: one `settings` row per routine, unknown fields kept. The
new parts are additions an older build keeps and ignores:

```json
"triggers": [ {"kind":"time","at":"17:00"}, {"kind":"family","app":"euweather","trigger":"rain-soon"} ],
"onlyIf":   {"all":[ {"kind":"days","days":[1,2,3,4,5]},
                     {"any":[ {"kind":"metric","metric":"<uid>","is":"true"},
                              {"not":{"kind":"room","in":"any"}} ]} ]}
```

Today's single `"trigger"` stays the first of `triggers` (a build that only
knows `trigger` still fires that one). No new table, no schema change.

**Who can start a routine**

| Started by | Today | Needs |
|---|---|---|
| By hand: Run now, its home tile (§9) | **built** | nothing |
| A time | **built** (R1) | nothing |
| An alarm turned off | **built** (R1) | nothing |
| A room's session starting or ending | **built** (§11.3) | nothing |
| Another family app, over the seam: eutime's stopwatch, eumaps' arrive/leave | **built** (§7) | the app installed; eumaps' own switch |
| Another routine ("then run Evening") | design | eumeter alone: an action `{"kind":"run","routine":uid}`, depth-limited to 4, a routine never re-enters itself in one firing |
| A timer ending, a reminder marked done, a metric recorded or crossing a level | design (R3) | eumeter alone |
| Entering or leaving a room (no session) | design | eumeter alone |
| Weather: "rain in the next hour", "below 0°" | design | **euweather** must offer the trigger (§7's mechanism) and evaluate it itself: eumeter has no internet and never will. Each trigger used is a consent given in euweather |
| Location while the map is closed | design | **eumaps** and a decision of Jim's: background location or geofencing (§7, open point 1). eumeter takes no location permission |
| First unlock of the day, screen time over N | design | **euhome** offers it from the phone-use it already reads |

Location and weather never come from eumeter itself. They arrive as events
from the app that has the access, vetted at the door (§7), and eumeter only
matches them. Offline, a weather trigger simply does not arrive; nothing is
queued, and a firing older than 30 minutes is refused as today.

### 11.2 Conditions with and / or / not

**Data.** One tree. A node is `{"all":[…]}`, `{"any":[…]}`, `{"not":node}`
or a leaf. Leaves, all answerable by eumeter alone from what it already has:

| Leaf | Says |
|---|---|
| `days`, `between` | these weekdays; between 09:00 and 17:00 (may cross midnight) |
| `room` | in a given room / in any room / a session running |
| `metric` | a metric's latest value: is true, is false, `<`, `>`, `=`, "recorded today", "not yet today" |
| `ran` | this routine has / has not run today (once a day) |
| `family` | the last thing an app said: "eumaps: at Home", "euweather: raining". Kept from that app's last event with its time; **unknown counts as false**, and a value older than the leaf's `fresh` (default 30 min) is unknown |

**Evaluation order.** A trigger arrives → the routine is on → `onlyIf` is
evaluated once, at the firing's instant, left to right, stopping early
(`all` at the first false, `any` at the first true) → the actions run in
order. Conditions are checked once: a condition turning false later does
not undo an action. An unknown leaf kind (a later build's) is false, so an
old build never runs something it cannot judge.

**Offline** changes nothing for eumeter's own leaves. A `family` leaf is
answered from the last event that arrived; stale = unknown = false.

**The editor, without a programming language.** Under "Only if", one
sentence with a single switch: "Only if **all** / **any** of these", and a
list of plain lines, each made by the same small chooser the triggers use.
A line can be flipped with "not" from its own menu ("not in a room").
Mixing and/or is one level of grouping only, behind "More": "Add a group"
makes an indented block with its own all/any. Deeper trees that arrive from
elsewhere are kept and shown read-only as a sentence. No brackets, no
operators, no text to type.

Not built: the model above, `triggers` as a list, `onlyIf`, "run another
routine". They are contained (same row, same sync), but they change what a
routine means to every device, so they wait for Jim's word on §11.5.

### 11.3 A room calls a routine (built)

Room settings › "While a session runs" gains, when the record has at least
one routine: **"When a session starts, run …"** and **"When a session
ends, run …"**, each a button naming a routine or "nothing".

- **Where it is kept:** in the room's own house rules, beside its other
  session options (`houseRules.startRoutine` / `endRoutine`, a routine's
  uid; eu-common `HouseRules`). The room points at the routine; the routine
  knows nothing of the room. Never told to the family apps.
- **What runs:** the routine is an ordinary general one and runs exactly as
  from Run now: what it records goes to the **general record**, never into
  the room, and nothing of the room goes with it (§5.3 holds). It must be
  on, and present on the device; otherwise nothing runs.
- **Which device:** each device that **follows** the session (started or
  joined there; docs/SESSIONS_ACROSS_DEVICES.md). The slot is
  `r@<room>@<session>@start|end`, so two devices following one session
  record one row, as with a time slot.
- **When:** the start is called once, within 30 minutes of the session's
  start (a session joined later calls nothing). The end is called when the
  session is seen to have gone; one that ended while eumeter was not
  running calls nothing. The phone looks on every change; the computer
  every 30 seconds while eumeter is open, and only while some room names a
  routine.

An older build that saves the room's settings rewrites the house rules from
the ones it knows, so it drops these (and "Hide the clock"); from this
build on, a rule a build does not know is kept (`HouseRules.into`).

Code: ui-core `RoomCalls` (pure, `RoutineTest`), phone `RoutineEngine.onSessions`,
desktop `DesktopRoutineEngine.onSessions`, the editor in ui-core
`HouseRulesEditor`.

### 11.4 Hide the clock (built, as far as eumeter's own surfaces go)

Two ways in, either is enough:

- **A routine's step**, "+ Hide the clock": for a while or until a time,
  the Block step's own "for how long" control. Stored `{"kind":"hideClock",
  "length","minutes","until"}`; each device that runs the routine hides its
  own clock.
- **A room's session option**, "Hide the clock", beside "Hold notifications
  in the bell": in force while the room's session runs
  (`houseRules.hideClock`).

**While it is on** (ui-core `ClockHide`, one state for every surface):

| Surface | What happens |
|---|---|
| eumeter's clock tile and world clocks | the face stays in place and shows "–:–" |
| A routine's tile | "Ran today" instead of "Ran 17:02" |
| The bell | no "since 14:05", no "5 minutes ago" on what it holds |
| eumeter's reminder and routine notifications | no timestamp, and a reminder's line leaves out its time |
| euhome's block notification, block screen and page | "until its time is up" instead of "until 18:30" (it hears through the family context, `hideClock`) |

**Judgement calls, as built:** only the **time of day** is hidden. A running
timer still counts down and rings, the time *left* on a block still shows,
and a time the person set themselves (an alarm's 07:30, a reminder's due
time in its own editor) still reads as set. **Alarms and timers ring
exactly as before; no ring path was touched**, which also means the alarm
and timer notifications keep Android's timestamp.

**Never a trap:** the gear on home has "Show the clock" while it is hidden.
It ends a routine's step outright, and sets a room's rule aside until that
session ends.

**Not yet covered inside eumeter** (plain follow-up work, no access
needed): times printed on metric tiles ("last 14:05"), the log, session
views, euweather's and eutime's own screens.

**What Android does not let an app do**, and what each would take:

| Where the time shows | Whose it is | What would hide it |
|---|---|---|
| Status-bar clock while **eumeter's home** is in front | the system's | eumeter may hide the whole status bar over its own window (no permission; a swipe from the top brings it back for a moment). Not built: the last conditional status-bar change on home froze it (2026-09-16), so it needs a phone to test on |
| Status-bar clock **inside other apps** | the system's | nothing an ordinary app can do. An accessibility overlay drawn over the clock (euhome would need "display over other apps" or an accessibility grant used for drawing) covers it crudely and fails on some screens; ruled out for eumeter, Jim's call for euhome |
| **Lock-screen clock** | the system's | not replaceable since Android 5. Options: (a) euhome shows its own clockless screen **over** the lock screen after the screen turns on (full-screen activity, "show when locked": needs a foreground service or the accessibility grant to know the screen woke; the real clock flashes first and is one swipe away); (b) Android's own Always-on-display and lock-screen clock switched off by the person in Settings (free, manual); (c) device-owner mode, which means a factory reset to install, not for a personal phone |
| **Other apps' notification times** | each app's, drawn by the system | cannot be edited. With "Hold notifications in the bell" on (euhome's existing notification access) they are taken down as they come and listed in the bell without times, so a room with both options shows none |
| The shade's own clock and date, quick settings | the system's | nothing |
| A clock **widget** from another app on eumeter's home | that app's | eumeter can draw a hosted widget covered while the clock is hidden (it knows which tiles are hosted widgets, not which show a time, so it would be a per-tile choice). Not built |
| A computer's panel clock | the desktop's | not eumeter's; GNOME's own setting |

So "everywhere" is not reachable by any app on a stock phone. What is
reachable without new access: all of eumeter and euhome (built), the status
bar over eumeter's home (needs a phone), other apps' notifications through
the bell (built, as an option to combine). What needs Jim's decision:
anything drawn over other apps or over the lock screen, which is euhome's
accessibility or overlay access used for more than it is today.

### 11.5 Open for Jim

1. A room calling a general routine means that routine's Record steps write
   to the general record at a moment a room's session defines. The room's
   content stays put, but the timing is visible in the general record. Is
   that acceptable, or should a room only be able to call routines whose
   actions record nothing?
2. Conditions and several triggers per routine (§11.1–11.2): go ahead as
   designed? It needs no migration, but an older build fires only the first
   trigger and ignores `onlyIf`, so a guarded routine would run unguarded
   on a device not yet updated. Wait until every device has the build, or
   have a guarded routine refuse to run on builds that predate it (a
   `"needs": 2` field old builds cannot honour either)?
3. Hiding the status bar over eumeter's home while the clock is hidden:
   wanted? (No permission; needs a test on the phone.)
4. Lock screen and other apps: is euhome allowed to draw over them for this
   (its accessibility service, or "display over other apps")? Nothing of
   the kind was added.
