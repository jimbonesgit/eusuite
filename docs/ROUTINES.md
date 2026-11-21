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
euclock), euhome, **Android's Settings** (Jim: "keep settings open"), the
system's shade and permission screens, every home screen and every
keyboard. Because Settings is open, a person can always switch euhome's
App blocking off under Accessibility, even during a firm block: a firm
block is a firm intention, not a lock the phone's owner cannot open. The chooser shows these in their own group,
untickable. Alarms ring regardless: eumeter's and euclock's ring screens
are in eumeter's and euclock's packages.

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
| Start a timer | A countdown of N minutes, ringing like any timer | eumeter's timer engine (euclock's style when installed) |
| Open an app | Bring an app or a family link to the front at the end of the run | eumeter (only while in front) |
| Enter a focus room | Enter a room and start its session; leave it at the end | eumeter (rooms) |
| Quiet the bell | Notifications only in the bell for a while | euhome's bell |
| Brightness / grey screen | Dim, or night light, for a wind-down | euhome (WRITE_SETTINGS already granted) |
| Post a reminder | A plain notification with the routine's words (§4 "Tell") | eumeter |

A step with a duration (Block apps, DND, focus room) could later share one
"for how long" control; built once, it is the Block step's.
