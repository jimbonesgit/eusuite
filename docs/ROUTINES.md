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
family app are built as well (§7); eumeter's own events as triggers (a timer
ends, a reminder is marked done, something is recorded: §11.1a, 2026-12-06)
are built on the phone and the desktop, and so are a level crossed, anything
recorded, a room entered or left, and euweather's notices (§11.1b,
2026-12-07). Compiled and unit-tested; none of it has run on a phone yet.

Where they are managed: the gear on eumeter's home › **Manage routines**
(beside Manage surveys and Manage tags; Jim, 2026-11-22), and Settings ›
Routines; the same list. Called by anything, several triggers, conditions,
"run another routine" and "Hide the clock": §11.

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
| R3 | Room, metric, timer and reminder triggers; guards. **Built:** a room's session calling a routine (§11.3), guards as "Only if" (§11.2), a timer ending, a reminder marked done, a metric recorded (§11.1a), and a value crossing a level, anything recorded, a room entered or left without a session (§11.1b). **Not built:** a boolean turning true and a goal met or missed as triggers of their own |
| R4 | Family triggers and faces. **Built:** euweather's notices (rain, frost, a weather to look out for beginning: §11.1b). **Not built:** euhome's first unlock (§11.1b says what it needs), eumessages' waiting count; later places and calendar |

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
  with **End…** for a gentle block. A firm block has no End anywhere in eumeter.
- **One way to end a gentle block** (Jim, 2026-12-07; compiled and
  unit-tested, never on a phone). eumeter's End used to end a gentle block
  at once, while every door of euhome's asks first ("End “Evening” now?")
  and holds its action through the same 10 s pause as "Open anyway"
  (`EndGentleAsk`). Now eumeter's **End…** opens euhome's page on that very
  ask, exactly as End on the block's notification does
  (`Euhome.askEndBlock` → `MainActivity.EXTRA_END`): one behaviour, one
  piece of code, nothing copied into eumeter. And nothing sent over the
  seam ends a running block any more: `block-stop` answers "ask" for a
  gentle block as it always answered "firm" for a firm one
  (`AppBlocks.seamStopRefusal`), so the rule holds whatever asks. A firm
  block is exactly as it was. A build of eumeter from before this, beside
  an euhome from after, finds its End does nothing; the notification's End
  still works.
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

Built, on the phone and the computer from the same code (ui-core
`routine/`); compiled and unit-tested, and **not run on a phone**. Jim,
2026-11-22, on whether to build conditions now: "devices with old builds
dont have routines, nows the time to have conditions made right before it
goes out to more users." So nothing here is spent on older builds beyond
not breaking on what they do not know.

### 11.1 The shape (built)

A routine is a **named set of actions**. It does not belong to one trigger:
anything allowed to may start it.

```
Routine
  name, on/off
  actions     the ordered list of §4/§8 (Record, Ask, Block apps, Hide the clock, Run a routine)
  started by  any number of triggers (below); none = by hand or by call only
  only if     one condition tree (§11.2); absent = always
```

**Stored** in the routine's one `settings` row, inside its JSON value; no
table, no schema change, no new merge rule (the row is still last writer
wins as a whole):

```json
"trigger":  {"kind":"time","at":"17:00","days":[1,2,3,4,5,6,7]},
"triggers": [ {"kind":"time","at":"17:00","days":[1,2,3,4,5,6,7]},
              {"kind":"alarm","alarm":"*","on":"off"},
              {"kind":"family","app":"eutime","trigger":"stop","params":{}},
              {"kind":"timer","timer":"<uid>","on":"end"},
              {"kind":"reminder","reminder":"*","on":"done"},
              {"kind":"metric","metric":"<uid>","on":"record"},
              {"kind":"metric","metric":"*","on":"record"},
              {"kind":"metric","metric":"<uid>","on":"cross","dir":"above","level":7,"of":"latest"},
              {"kind":"room","room":"<uid>","on":"enter"} ],
"onlyIf":   {"all":[ {"kind":"days","days":[1,2,3,4,5]},
                     {"any":[ {"kind":"metric","metric":"<uid>","of":"latest","is":"true"},
                              {"not":{"kind":"session","room":"any"}} ]} ]},
"steps":    [ … , {"id":"…","kind":"run","routine":"<uid>"} ]
```

- `triggers` is the whole list and is what a routine is read from.
  `trigger` repeats its first (a routine written before the list has only
  `trigger`, and reads as that one). A routine nothing starts by itself has
  `"triggers": []` and `"trigger": {"kind":"hand"}`.
- **What a build does not know is kept**, at every level: the routine, each
  trigger, each step, and every node of the condition remember the JSON
  they were read from and write their own fields over a copy of it. A
  trigger kind, step kind or condition leaf this build does not know stays
  in its place, is shown as such, and is written back untouched.

**Who can start a routine**

| Started by | State | Where it is kept |
|---|---|---|
| By hand: Run now, its home tile (§9) | **built** | nowhere: always possible |
| A time; several times | **built** | the routine's `triggers` |
| An alarm turned off | **built** | the routine's `triggers` |
| Another family app, over the seam: eutime's stopwatch, eumaps' arrive/leave (§7) | **built** | the routine's `triggers` |
| A room's session starting or ending | **built** (§11.3) | the **room's** house rules |
| Another routine ("then run Evening") | **built** | the **other routine's** step `{"kind":"run","routine":uid}` |
| A timer ending: one timer, or any (§11.1a) | **built** 2026-12-06 | the routine's `triggers` |
| A reminder marked done: one list of reminders, or any (§11.1a) | **built** 2026-12-06 | the routine's `triggers` |
| A metric recorded (§11.1a) | **built** 2026-12-06 | the routine's `triggers` |
| A metric crossing a level: goes above / goes below a number (§11.1b) | **built** 2026-12-07 | the routine's `triggers` |
| Anything recorded (§11.1b) | **built** 2026-12-07 | the routine's `triggers` |
| Entering or leaving a room, no session needed (§11.1b) | **built** 2026-12-07 | the routine's `triggers` |
| Weather: rain within two hours, frost tonight, a weather to look out for beginning (a temperature level is one) (§11.1b) | **built** 2026-12-07 | the routine's `triggers`, as a family trigger of **euweather**'s, which judges it itself: eumeter has no internet and never will |
| A boolean turning true, a goal met or missed | not built as triggers. "Recorded" + "Only if … is yes" (§11.2) covers the first | |
| Location while the map is closed | not built | **eumaps** and a decision of Jim's: background location or geofencing (§7, open point 1). eumeter takes no location permission |
| First unlock of the day, screen time over N | not built (§11.1b says why and what it would take) | **euhome** would offer it |

Each fact is kept in ONE place and shown in both. A room's call lives in
the room; a "run" lives in the routine that does the running. The routine
that is started only *shows* them, among the things that start it, and can
add or remove them from its own side: that writes the room's house rule,
or the other routine's step, never a second copy.

**Several triggers.** Every time trigger has its own slots
(`t@<date>@<HH:mm>`, as R1); two triggers naming the same minute of the
same day are one slot, so one firing and one row. An alarm or a family
firing starts the routine when any of its triggers names it
(`Routines.timeSlots`, `startedByAlarm`, `matchesFire`). A cycling text
(§4) counts the firing days of the routine's one time trigger as before;
with several triggers, or none, it counts calendar days.

**11.1a eumeter's own events (built 2026-12-06; compiled and unit-tested,
never on a device).** Three triggers for things that happen inside eumeter.
Each names its item by uid, chosen in the family's chooser (one fold per
place, in the order tiles live, with search; never A–Z):

| Trigger | Stored | Starts the routine when | Slot (what its rows' uids derive from) |
|---|---|---|---|
| When a timer ends | `{"kind":"timer","timer":"<uid>"\|"*","on":"end"}` | that timer's countdown (or any timer's) reaches zero. Not a countdown stopped early, not a stopwatch | `tm@<timer uid>@<the instant it was due>` |
| When a reminder is marked done | `{"kind":"reminder","reminder":"<uid>"\|"*","on":"done"}` | a reminder kept in that list (or any) is marked done: the manager's check, or Done on its notification when that takes it out of the set | `rd@<the completion row's uid>` |
| When something is recorded | `{"kind":"metric","metric":"<uid>","on":"record"}` | a new entry of that metric is written on this device, by hand or by a routine. Yes/no, number, text, multiple choice, survey and duration metrics; not a note or to-do list (every save of the text is a row), not an alarm, timer or reminder (they have their own triggers) | `m@<the entry's uid>` |

- **Where they fire.** On the device where the thing happens: the phone's
  `RoutineEvents` is told by the timer engine, the reminder engine and the
  one use case every live capture goes through; the desktop's
  `DesktopRoutineEvents` by its timers, its reminder manager's Done and
  `Ops.logEntry`. An entry that arrives by sync starts nothing (the device
  where it was written already ran the routine, and what the routine
  recorded syncs like any row). A backfilled entry starts nothing, nor one
  dated more than half an hour away from now, nor a timer whose end is told
  more than half an hour late.
- **Same path as every firing** (`fire`): "Only if" is judged once, after the
  entry is in the record, so *"and its value is at least N"* is the
  routine's condition on that metric's latest value (§11.2), with nothing
  new stored; "has not run today" makes it once a day at most. Only general
  routines and general items (§5.3).
- **It cannot loop.** A routine's own Record step writes an entry, and that
  entry may start routines too ("when Awake is recorded → …" should work
  whoever recorded it). It does so *inside the same firing*, carrying the
  firing's callers exactly as "Run another routine" does: an entry a routine
  wrote starts only routines that are not already running in this firing and
  no deeper than 4 (`Routines.startedByRecordIn`, `mayRun`). So "when Water
  is recorded, record Water" runs once per entry made by hand, and a ring
  (A records Y, B on Y records X, A on X …) stops where it would close. The
  row's uid is derived, so the same event told twice is still one row.
  Started by a metric, a routine's Ask for that same metric is skipped
  (`Routines.askSkipped`): the answer would start it again.
- **An older build.** Its reader knows `time`, `alarm`, `hand` and `family`;
  any other kind is kept as it came, shown as "A trigger this version can't
  run", never fired, and written back untouched when the routine is edited
  there (the rule above, tested: `RoutineEventTriggersTest`). The same is
  done here for a later build's *moment* of a known kind (`"on":"start"`,
  `"on":"cross"`): it is not read as the moment this build knows.
- **Not built:** these events in a room's own routines (routines are
  general). "Anything recorded" and a level crossing as a trigger of its
  own came the next day: §11.1b.

**11.1b More triggers (Jim, 2026-12-07: "build ahead"; compiled and
unit-tested, never on a device).** Each has its row in the trigger chooser
(the chips of "When", and "Also when…"), its own words, and the rules of
§11.1a: it fires on the device where the thing happened, never for an entry
arriving by sync, through the one firing path, and the loop guard covers it.

| Trigger | Stored | Starts the routine when | Slot |
|---|---|---|---|
| When a level is crossed | `{"kind":"metric","metric":"<uid>","on":"cross","dir":"above"\|"below","level":n,"of":"latest"\|"today"}` | a new entry of that metric, written on this device, takes its value (or today's total) past the level, and before that entry it was not past it | `m@<the entry's uid>` |
| When anything is recorded | `{"kind":"metric","metric":"*","on":"record"}` | a new entry of any general metric that counts as "recorded" (§11.1a's kinds) is written on this device | `m@<the entry's uid>` |
| When a room is entered / left | `{"kind":"room","room":"<uid>"\|"*","on":"enter"\|"leave"}` | the person walks into that room (or any) on this device, or out of it; no session needed | `rw@<room uid>@<the instant>@enter\|leave` |
| euweather's notices | a family trigger (§7): `{"kind":"family","app":"euweather","trigger":"rain"\|"frost"\|"condition","params":{"condition":"<id>"}}` | euweather tells the notice on this device | `f@euweather@<trigger>@<the event's key>` |

- **A level: the crossing, not the state.** The chooser asks for the metric
  (numbers only), then "Goes above" / "Goes below", the level, and "Its
  value" (default) or "Today's total". It fires on the entry that crosses
  and not on the entries beyond it; it can fire again once the value has
  come back (`Routines.crossed`). Strict, as the goals' "over" and "under"
  are: exactly at the level is not past it. *Its value*: the metric's
  latest value before the entry against the entry's; a summary row is never
  a value; with no value before (a first entry, the first after the
  period's reset) the first entry past the level is a crossing. *Today's
  total*: the sum of the person's own day (`FamilyDay`, §11.2) without the
  entry against the sum with it; it starts each day at 0, so "above 2000"
  fires once a day, on the entry that takes the total over. Both are read
  as "Only if" reads a metric (`MetricFact`), and only when some routine
  watches a level of that metric. An entry a routine writes can cross a
  level too, inside the same firing. A routine with both "recorded" and a
  level of one metric is still one firing per entry (one slot).
- **Anything recorded.** The first row of the "When what is recorded?"
  chooser, "Anything that is recorded", above the folds. It fires often;
  its note says so, and that "Only if" ("has not run today", a time of day)
  keeps it to what is wanted. The loop guard is §11.1a's own: what the
  routine records starts it never again in that firing. **Started this way
  a routine's Ask steps are skipped** (`Routines.askSkipped`, `byAny`):
  every answer, to any Ask, is an entry that would start it again. By hand,
  by a time, or by a trigger that names the metric, it asks as ever.
- **A room entered or left.** One chip, "When a room is entered or left":
  the room (the rooms in the order their doors stand, "Any room" first) and
  "Entered" / "Left". Kept in the routine's own `triggers`, not in the
  room's house rules: a room's house rules travel with a shared room to
  people who do not have the routine, and "any room" belongs to no room. A
  session's start and end stay the room's own calls (§11.3), untouched.
  *What tells it:* the state each app already has for where the person is:
  the phone's `ActiveRoomStore` (the room being in changed), the desktop's
  open room; no new watcher. The room the app was in when it started is
  where the person already was, so it starts nothing. A door inside a room
  leaves the outer room and enters the inner one. Each walk is its own
  slot, so coming back fires again ("has not run today" makes it once). The
  routine is a general one: what it records goes to the general record,
  never into the room (§5.3).
- **Weather, from euweather only.** euweather already works out three
  notices from the forecast it holds (its More › Notify me: rain within two
  hours, frost tonight, and each "weather to look out for" set to notify,
  which is where a temperature level lives). It now offers them as triggers
  by §7's mechanism, phone and desktop (`core/Triggers.kt`
  `WeatherTriggerOffers`; the phone's `FamilyOffers`, the desktop's
  socket), and sends a firing at the moment it tells a notice
  (`Telling.tell`, `DeskTelling.tell`), only while a routine uses that
  trigger. What crosses: the kind, a condition's id and name, the moment,
  the notice's title. No place, no forecast. Nothing new is fetched or
  judged, no permission was added anywhere, and eumeter got no code for
  weather at all: it is the "From an app" chooser's euweather fold. It
  fires only for notices euweather tells, so the switch in euweather has to
  be on (and its notifications allowed); the trigger's note says so.
- **Not built: euhome's first unlock of the day.** euhome does not tell
  eumeter of unlocks. What exists is the other way round: eumeter *asks*
  euhome's usage provider for stretches and unlock moments when it imports
  phone use (at eumeter's start, throttled, only with Phone use on and
  euhome's usage access granted), reading Android's log after the fact. An
  unlock would reach a routine hours late or never, and the half-hour late
  limit would drop it. A true trigger needs one of: euhome listening for
  Android's "user present" broadcast in a component that is running anyway
  (it does so today only inside the clock cover, while a hide is on) and
  offering "first unlock of the day" through §7, judged against
  `FamilyDay`; or eumeter asking the provider each time it comes to the
  front. The first is a new watcher in euhome, the second a new habit of
  reading the usage log: neither was added. No permission would be needed
  for the first.
- **An older build** keeps each of these as "A trigger this version can't
  run" (§11.1a's rule: `"metric":"*"`, `"on":"cross"` and `"kind":"room"`
  all go down its unknown branch), and this build does the same for what
  it cannot read whole: a level with no number or direction, a basis or a
  moment from a later build.

Code: ui-core `Routine.kt` (`AnyRecorded`, `Crossed`, `Room`,
`startedByRecord`, `crossed`, `startedByRoom`, `roomWalks`),
`RoutineScreens.kt` (`TriggerFields`); the phone's `RoutineEngine`
(`crossJudge`, `onRoomChanged`), the desktop's `DesktopRoutineEngine`
(`crossJudge`, `onRoom`) and `App.kt`; euweather `core/Triggers.kt`. Tests:
ui-core `RoutineMoreTriggersTest`, desktop `DesktopRoutineMoreTriggersTest`,
euweather `WeatherTriggersTest`.

**Location and weather** never come from eumeter itself. When they are
built they arrive as triggers from the app that has the access, vetted at
the door as today (§7): nothing was added to eumeter for them, no
receiving hook, no permission. A "last thing an app said" **condition**
(§11.2 as first designed) is not built either: what an app would say, under
which name and for how long it holds, has no settled shape yet, so no kind
was declared for it. A leaf of that kind arriving from a later build is
kept and judged unknown.

**Run another routine** (a step, "+ Run a routine"). The routine named runs
in that place of the order, if it is on, general, on this device, and its
own "Only if" holds. It runs under the **same firing's slot**, so what it
records has uids derived from itself, its step and that slot: two devices
firing the slot write the same rows.

- *The editor refuses a loop and says why.* A routine cannot run itself,
  directly or through others (`Routines.wouldCycle`, judged over the saved
  routines with the one on screen as it stands). In the chooser such a
  routine is ghosted, with the reason under it: "It runs this routine
  (itself or through another), so the two would run each other without
  end."
- *The engines guard again when it runs*, since a loop can still arrive by
  sync (two devices editing at once): a routine already running in this
  firing is never entered again, and a chain goes at most **4** deep below
  the routine a trigger started (`Routines.mayRun`, `MAX_RUN_DEPTH`).
  Beyond that the step is skipped, silently.

### 11.2 Conditions with and / or / not (built)

**Data.** One tree in `onlyIf`. A node is `{"all":[…]}`, `{"any":[…]}`,
`{"not":node}` or a leaf. Every leaf is answered by eumeter alone, offline,
from the record and the clock:

| Leaf | Stored | Says |
|---|---|---|
| Days | `{"kind":"days","days":[1..7]}` | the firing's local day is one of these (1 = Monday) |
| Time of day | `{"kind":"between","from":"09:00","to":"17:00"}` | from `from` up to, not including, `to`; `to` before `from` crosses midnight |
| A room's session | `{"kind":"session","room":"<uid>"\|"any"}` | a session is running in that room, or in any room (paused counts). The record's running sessions, whichever device started them |
| A metric | `{"kind":"metric","metric":"<uid>","of":"latest"\|"today","is":…}` | `"is":"true"` / `"false"`: its latest value is yes / no. `"is":{"kind":"over"\|"under"\|"equals","value":n}` (or `"between"`, `[lo,hi]`): its latest value, or today's total, compared with a number. `"is":"recorded"`: something was recorded today |
| A routine ran | `{"kind":"ran"}` / `{"kind":"ran","routine":"<uid>"}` | this routine, or that one, has run today: on this device, or on any device by what it recorded (below). With "not": once a day at most |
| The clock | `{"kind":"clockHidden"}` | eumeter's clock is hidden right now (§11.4) |

**"Today" is the person's own day** (Jim, 2026-11-22: "follow eumeter
custom times, default 4:00-4:00, whenever possible"). It turns at the
record's day-change setting (the synced `dayChangeTime` row, 04:00 unless
set), in the zone of the device that judges: at 02:00, what happened at
23:00 was today. This holds for every "today" in routines: today's total,
"recorded today", "has run today", "Not run today", and the tile's "Ran
23:00" / "Ran yesterday". The rule is in one place for the whole family,
eu-common `FamilyDay` (which day an instant belongs to, and when that day
starts and ends, on 23- and 25-hour days too); ui-core's `dayLabelOf`
(random alarms' day) now reads it instead of holding its own copy.

Two things deliberately did **not** move:

- **A firing's slot** stays named after the calendar date and time of its
  trigger (`t@2026-11-20@17:00`). The slot is an identity: every row a
  firing writes derives its uid from it. Renaming slots would give the same
  firing two names on two builds (two rows for one slot on the day it
  ships), and the reset-identity lesson stands: an identity never follows
  a setting that can change. Nothing about "today" needs it to move.
- **The Days leaf and a time trigger's days** are the weekday of the clock
  moment itself (01:00 on Saturday is Saturday), so that a trigger "01:00
  on Saturdays" and a condition "on Saturdays" mean the same day.

**"Has run today", across devices, with no new synced data.** It is true
when this device's own list says the routine ran today, **or the record
already holds a row that routine's firing wrote today**, from any device:
an entry in one of its Record steps' metrics, in today's span, whose uid is
a routine firing's (`SyncStamp.isRoutineUid`) and is this routine's. "This
routine's" is exact for a time slot (the uid its slot derives) and by the
note it writes ("↻ Evening") for a firing whose slot cannot be listed (by
hand, an alarm, a room, another app or routine). An undone row no longer
counts. A routine with **no Record step** leaves nothing in the record, so
it stays known per device; the "Only if" chooser says so in one quiet line
when such a routine is chosen (`Routines.firedInRecord`).

**The comparison is the goals' own**: a number is compared by ui-core
`NumericValueFilter`, the filter goals and reports already use and store
(over and under are strict, equals exact, between inclusive), and it is
stored in that filter's own JSON. Values are read as goals read them: a
summary row is never a value; the value is `valueNumeric`, else `valueInt`;
today's total is the sum of the day's ordinary entries, as a goal's sum.

**Three values, not two.** A leaf is true, false or **unknown**:

| Case | Judged |
|---|---|
| A metric that has **never had an entry**, asked for its latest value or a total | unknown |
| A metric that is not in the general record here (deleted, archived, a room's) | unknown, whatever is asked |
| A metric whose newest row is its **period's reset** | it holds no value now: "is yes", "is no" and every comparison of its latest value are **false** (known). So "Awake isn't yes" holds on a new morning |
| "Recorded today", nothing recorded | false (known), also for a metric with no entry at all: "not yet today" works from the first day |
| Today's total, nothing recorded today | 0 (known), compared as a number |
| A Yes/No asked of a number, or the reverse | unknown |
| A routine that has never run here, asked "has run today" | false (known) |
| Which rooms have a session cannot be read | unknown |
| A leaf kind this build does not know; a node it cannot read | unknown |

Unknown is never turned into yes: **"not unknown" is still unknown**, "all"
with an unknown and no false is unknown, "any" with an unknown and no true
is unknown. A routine runs **only when the whole condition is true**. So a
build that cannot judge a condition never runs the routine on a guess, and
a metric nobody has filled in yet starts nothing.

**Evaluation order.** A trigger arrives → the routine is on → `onlyIf` is
judged once, at the firing's instant, left to right, stopping early ("all"
at the first false, "any" at the first true; an unknown does not stop
either) → the actions run in order. A condition turning false later undoes
nothing. A routine another routine runs is judged the same way when it is
reached.

**By hand runs regardless.** Run now, and a tap on its tile, run the
routine whatever "Only if" says: the press is the person's own word. The
editor says so. (Judgement call: see §11.5.)

**One row per firing; a routine that did not run records nothing.** No row,
no mark, no "skipped" entry. What is *said* is worked out when it is shown,
never stored: a routine with a condition that has not run on this device
today, and whose condition does not hold right now, reads **"Not run today:
condition not met"** on its home tile and in the routines list
(`Routines.notRunNote`).

**Across devices.** A time slot is judged on each device that fires it.
Record, metric and session leaves read the synced record, so devices that
are in sync agree. "Has run today" follows the record for a routine that records (above);
"the clock is hidden" is each device's own. Where two devices disagree, the one whose condition holds
writes the slot's row and the other writes nothing: the record has the row
once.

**The editor.** A routine with one trigger and no condition looks as it
did; under its trigger there is one quiet **More**. More shows:

- the further triggers, each a line with ✕ ("Also: 07:30 weekends"), and
  **Also when…**: at a time, when an alarm is turned off, from an app, when
  a room's session starts / ends (the room chooser, rooms in the order
  their doors stand), after another routine;
- "Only by hand" as a fourth choice for the first trigger;
- one row, **Only if…**, whose second line is the whole condition as a
  sentence ("All of: on weekdays; Mood is over 4; any of (Awake isn't yes,
  no session is running in Work)"), with ✕ to remove it.

More is open by itself once the routine has any of these.

"Only if" opens one scrolling dialog: lines, each with ✕, and **Add** (days
of the week, a time of day, a room's session, a metric, a routine has run
today, the clock is hidden). With two lines the choice appears: **All of
these / Any of these**. A line opens its own small chooser (the metric
chooser is the editor's own: by surface, page and grid, never A–Z), with
**Not** to turn it round, and shows the sentence it will make ("Only if
Awake isn't yes"). **A group…** adds one indented block with its own all /
any: that is the one level of mixing, two levels in all. A deeper tree that
arrives from elsewhere is kept, read out as a sentence, and can only be
removed. No brackets, no operators, nothing to type but a number.

Code: ui-core `routine/RoutineCondition.kt` (the tree, its JSON, the
judging, the words), `RoutineOnlyIf.kt` (the editor), `Routine.kt`
(triggers, the run step, the guards), `RoutineScreens.kt`; the phone's
`RoutineEngine.facts`, the desktop's `DesktopRoutineEngine.facts`. Tests:
ui-core `RoutineConditionTest`, desktop `DesktopRoutineConditionsTest`.

### 11.3 A room calls a routine (built)

Room settings › "While a session runs" gains, when the record has at least
one routine: **"When a session starts, run …"** and **"When a session
ends, run …"**, each a button naming a routine or "nothing".

- **Where it is kept:** in the room's own house rules, beside its other
  session options (`houseRules.startRoutine` / `endRoutine`, a routine's
  uid; eu-common `HouseRules`). The room points at the routine; nothing
  about the room is stored in the routine. Never told to the family apps.
- **Any number of routines** (Jim, 2026-11-22: "routines are triggered
  by anything including rooms starting ending sessions"). A session's start
  and its end may each call several, in the order they were added. Stored
  in the same house rules as a list, with the first repeated in the single
  field from before the list:
  `"startRoutine":"<uid>","startRoutines":["<uid>","<uid>"]` (and
  `endRoutine` / `endRoutines`). The list is what is read; a room set
  before the list (the single field alone) reads as a list of one. A change
  inside the room's own config JSON: no schema change, no merge rule.
- **Shown from both sides, one list:** the room's settings ("When a session
  starts, run": a button naming the routines, whose menu ticks any number)
  and each routine's editor ("Also: when a session of Lab starts", under
  More, with ✕) show and edit the same list (`HouseRules.withStart` /
  `withEnd`, `RoutineHost.setRoomCall`). The routine's room chooser says
  what a room already runs ("Also runs “Morning”").
- **Each called routine fires once per session and event**, across devices:
  its rows derive from itself and the session's slot.
- **Its condition counts:** the routine's "Only if" (§11.2) is judged when
  the room calls it, as for any trigger.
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

### 11.4 Hide the clock (built: every family app's own surfaces and status bar, and euhome's cover in other apps; none of it tried on a phone yet)

Two ways in, either is enough:

- **A routine's step**, "+ Hide the clock": for a while or until a time,
  the Block step's own "for how long" control. Stored `{"kind":"hideClock",
  "length","minutes","until"}`, plus `"outside":true` when it also says "and
  in other apps"; each device that runs the routine hides its own clock.
- **A room's session option**, "Hide the clock", beside "Hold notifications
  in the bell": in force while the room's session runs
  (`houseRules.hideClock`, and `houseRules.hideClockOutside`).

**"Hide the clock" means every family app's own surfaces** (Jim,
2026-11-22: "hidden across all apps, all all"): eumeter, euhome, eutime,
eumessages, euweather, eufiles, euview, eusafe and eusync, on the phone and
on the desktop, through one rule and one helper (docs/FAMILY_UI.md §15;
eu-common `HiddenClock`, eu-look `EuClock`). Each learns it from eumeter's
family context, with no setting of its own. Under it, only on a phone that
has euhome, sits one more plain choice: **"…and in other apps (euhome)"**
(ui-core `ClockHideOutsideRow`). There is no further switch of ours: the
only other step is Android's own grant screen (below).

**While it is on** (ui-core `ClockHide`, one state for every surface):

| Surface | What happens |
|---|---|
| eumeter's clock tile and world clocks | the face stays in place and shows "–:–" |
| A routine's tile | "Ran today" instead of "Ran 17:02" |
| The bell | no "since 14:05", no "5 minutes ago" on what it holds |
| eumeter's reminder and routine notifications | no timestamp, and a reminder's line leaves out its time |
| euhome's block notification, block screen and page | "until its time is up" instead of "until 18:30" (it hears through the family context, `hideClock`) |
| An alarm's or reminder's time on its tile or in a list; "Rings at…", "in 2 h" | "–:–", or left out: a set time is hidden where it is merely listed, and shown in the field where it is set |
| The log, session views, notes' and to-dos' histories, data pages, surveys | the date alone, or "–:–" where the time has a column of its own; lengths stay. Nothing recorded changes |
| eumeter's alarm and snooze notifications | "Alarm", "Snoozed": the words lose the time; how and when they ring is untouched |
| eutime | the clock and world clocks read "–:–" and the face loses its hands; alarm rows, "rings at", "started 14:05" and the next-24-hours strip go; stopwatches and timers still count |
| eumessages | no time under a message or in the inbox ("Today" stands for today's time); its notifications carry no timestamp |
| euweather | every clock time reads "–:–" (the sentence, sunrise and sunset, "updated"), the graph keeps its shape and days but not its hour labels |
| eufiles, euview, eusafe, eusync | "modified", "last opened", "last changed", "last carried": the date alone; a video's position and a one-time code's seconds stay |
| **Android's status bar over any family app** | hidden; the app draws the family's slim bar in its place: mobile signal, Wi-Fi, battery. No time, no notification icons (Jim, answer 14). It says "Clock hidden", and a tap offers "Show the clock" |

**The family's own status bar** (eu-look/android `EuClockBar`, the one host
every phone app's screen is wrapped in; eu-look `EuStatusStrip`; eu-seam
`PhoneBar`). Android cannot take only the clock out of its bar, so each
family app hides the whole bar over its own window (no permission) and
draws the family's. An app that holds the network-state permission reads
Wi-Fi itself; eumeter holds none and asks euhome. What it can show with no permission in eumeter: battery
level and charging (Android's sticky broadcast), airplane mode (a public
setting), the mobile signal's level 0–4 (`TelephonyManager.getSignalStrength`
asks for none). Wi-Fi's level comes from euhome over the seam (`quick`
provider, `bar`; euhome already holds the network-state permission); without
euhome the bar shows no Wi-Fi mark. Not shown, because each takes a
permission nobody holds for this: operator, 4G/5G, Bluetooth, an alarm mark.
A swipe down from the top edge still brings Android's bar back for a few
seconds, with its clock: that gesture is the system's, and is the way to the
shade. The bar is one box above the whole app whose height is "the status
bar's full height minus what of it shows now": no insets modifier is added,
removed or made conditional (the 2026-09-16 freeze). With Android's bar gone
a camera cut-out would still push a "safe drawing" screen down under our
bar, so while our bar is drawn the cut-out's top inset is taken out of what
the screen below is told (at the window's content view, Android 11+: values
only). euview draws no bar over a full-screen video. **Not tried on a
phone.**

**In other apps: euhome's cover** (euhome `ClockCoverService`, `ClockCover`,
`ClockHiding`; Jim, answer 15). What Android allows, from its own
documentation:

- "Display over other apps" (`TYPE_APPLICATION_OVERLAY`) is documented as
  shown "below critical system windows like the status bar": it cannot cover
  the clock, so that access is **not** asked for.
- Only an accessibility service's window (`TYPE_ACCESSIBILITY_OVERLAY`) is
  placed above the status bar, the shade and the lock screen. So the cover is
  a third, separate accessibility service of euhome's, "euhome · Hide the
  clock", beside the lock and App blocking ones, which keep seeing nothing.
- The clock's place is **asked, not guessed**: the service asks Android's
  own system bar (never an app's window) for the views it names `clock`
  (status bar, and the pulled-down shade's header) and its lock-screen clock
  names, and reads whether each shows and where. It reads no text. That makes
  left, centre and right clocks, cut-outs and landscape the same case. A
  phone whose system bar does not answer gets a cover **placed by hand** on
  euhome's page (left / middle / right, narrower / wider, "…and the icons
  beside it"), over the status bar only, and only while a status bar shows (not over a full-screen app,
  the shade or the lock screen).
- A box too large to be a clock is never covered (some phones give the name
  to a container): at most 35% of the screen's height and a fifth of its
  area.

How the service keeps to its purpose, in code: while no hide is active it
asks Android for no events and no windows and draws nothing. While one is,
it asks for `TYPE_WINDOWS_CHANGED` only (it says that windows changed, with
no content) and looks again every 2 s while the screen is on, because the
system bar moves its clock without any window changing. Nothing is logged or
kept beyond "this phone has named its clock"; euhome has no internet
permission. The cover takes no touch.

**Consent** (Jim: "just ask users when it would be of use and make clear
what for"). euhome asks only when the person turns "…and in other apps
(euhome)" on and the access is still off: eumeter opens euhome's page at
"Hide the clock in other apps", which says what it is for, that the access
itself can see the screen and what euhome does with it, and leads to
Android's switch. Refused, the option stays on and eumeter says under it
that nothing is covered in other apps; everything else works. Switching it
off again is on the same page. A shared room's "…and in other apps" covers
on a participant's phone only if that person has switched their own euhome's
access on.

**Limits, as built and said in the app:**

| Where | What happens |
|---|---|
| Status bar in other apps | one plain patch from the clock across the notification icons beside it (Jim: "notification icons from other apps also dont want"); signal, Wi-Fi and battery stay. The system bar is asked where its icon area and its status icons are, and the patch is cut back from any status icon (`ClockCover.barCover`); where the phone names no status icons the patch keeps to the clock's half of the bar. Black in dark mode and on the lock screen, white otherwise (Jim: plain patches are acceptable) |
| Times inside other apps' own screens | **not covered**, the layer apps included (eubrowser's history, eumail's timestamps, a clock in an euoffice document): the option says so |
| Full-screen apps | no status bar, no cover; it returns with the bar, up to half a second later |
| The pulled-down shade | its header clock is covered where the phone names it. **Notification times in the shade are not covered** (a patch per row would half-cover them): "Hold notifications in the bell" takes those notifications down |
| Lock screen | the clock is covered where the phone names it, looked for as the screen goes dark so the cover is there on waking; otherwise the real clock shows first. Whether this phone names its lock-screen clock is shown on euhome's page |
| Always-on display | cannot be covered by any app; euhome's page says so once, with the way to Android's setting |
| A clock an app draws itself (a clock widget, a game) | not covered |
| Anything moving in the system bar | the cover follows within about half a second (a window change) or two seconds (anything else) |

**Judgement calls, as built:** only the **time of day** is hidden. A running
timer still counts down and rings, the time *left* on a block still shows,
and a time the person set themselves (an alarm's 07:30, a reminder's due
time in its own editor) still reads as set. **Alarms and timers ring
exactly as before; no ring path was touched**, which also means the alarm
and timer notifications keep Android's timestamp, and the alarm's own ring
screen keeps Android's status bar.

**Never a trap:** the gear on home has "Show the clock" while it is hidden,
and so does every family app: on the phone the family's bar says "Clock
hidden" and a tap offers it; on the desktop a slim line above the window
does. Any of them asks eumeter (`show-clock`, family apps only), which
brings the time back everywhere.
It ends a routine's step outright, and sets a room's rule aside until that
session ends. While euhome covers the clock its own notification has "Show
the clock" too: the cover lifts at once, in euhome, and eumeter is told
(`show-clock`, euhome alone), so its own screens show the time again. A
routine's step also tells euhome its end, so the cover goes on time even if
eumeter is not running.

**Judged and left as they are:** a time the person is setting (an alarm's
dial and time field, an entry's time button, eumessages' "later" chooser,
the confirmation right after setting a quick alarm); a metric whose *value*
is a time of day (what was recorded is content, not the clock); the alarm's
ring screen, which is its own activity and keeps Android's status bar.

**Not yet following:** eumaps (its Android shell learns the state, but the
map is a web page: opening hours and arrival times would need the state
passed into it); home-screen widgets redraw on their own schedule, so a
widget can show a time for a while after the clock is hidden; a desktop's
own panel clock is the system's.

**Still out of reach for any app on a stock phone:** the always-on display,
other apps' notification times (other than taking the notifications down),
the shade's date and quick settings, a clock widget from another app on
eumeter's home (a per-tile cover could be built), a computer's panel clock.
Device-owner mode would reach more and means a factory reset: not for a
personal phone.

**Google Play:** an accessibility service must be declared and justified
there; what that would take is noted in
`docs/play-store/euhome-accessibility.md`. euhome is sideloaded today.

Code: ui-core `ClockHide` (+ `ClockHideTest`), `ClockHideOutsideRow`;
eu-common `HouseRules.hideClockOutside`, `FamilyContext.hideClockOutside`
(+ `FamilyContextTest`); app `FamilyAnnouncer`,
`EumeterOffers.OP_SHOW_CLOCK`; eu-common `HiddenClock` (+ `HiddenClockTest`),
eu-look `EuClock`, `EuStatusStrip`, eu-look/android `EuClockBar`, eu-seam
`ClockFollow`, `PhoneBar`, eu-desk `DeskClock`; euhome `ClockCover` (pure, `ClockCoverTest`),
`ClockCoverService`, `ClockHiding`, `ClockShowReceiver`.

### 11.5 Open for Jim

1. ANSWERED (Jim, 2026-11-22: "acceptable."): a room calling a general
   routine writes that routine's Record steps to the general record at a
   moment the room's session set.
2. ANSWERED (Jim, 2026-11-22: build conditions now, before routines reach
   more users): built, §11.1–11.2. The four points it left, and his answers
   the same evening ("run now overrides only if. 2 not sure what you mean
   but routines are triggered by anything including rooms starting ending
   sessions. 3. follow eumeter custom times, default 4:00-4:00, whenever
   possible so yes including euweather. 4 unclear question use your
   judgement."):
   - **Run now with a condition:** ANSWERED, as built: by hand overrides
     "Only if".
   - **One routine per room and end of session:** ANSWERED: a session is
     one more trigger for any number of routines. Built (§11.3).
   - **"Today":** ANSWERED: eumeter's day, 04:00 to 04:00 unless set.
     Built for routines (§11.2) and as the family's one rule (eu-common
     `FamilyDay`; eumeter tells the family its day change in
     `FamilyContext.dayChangeMinute`). euweather: its sentence's "tomorrow"
     follows it; what its day rows would take is in euweather's README.
   - **"Has run today" across devices:** left to judgement: read from the
     record's own rows, no new synced data (§11.2). A routine that records
     nothing stays per device.
3. Hiding the status bar over eumeter's home while the clock is hidden:
   wanted? (No permission; needs a test on the phone.)
4. Lock screen and other apps: is euhome allowed to draw over them for this
   (its accessibility service, or "display over other apps")? Nothing of
   the kind was added.
