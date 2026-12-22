# Integration across the eu family (thinking, 2026-11-16)

Every eu app works alone, by design, and that stays true. This document is
about what the apps could do for each other when more than one is installed.
It records what connects today, the general seams that are missing, the
ideas those seams unlock, what each is worth, and an order of work.

Much of it was built on 2026-11-18 (stages 0–7, partly): what was built,
how it was checked and what is left is in
[INTEGRATION_BUILD.md](INTEGRATION_BUILD.md) — read that before assuming
anything below exists. Where a design choice is Jim's to make it is marked
**(sign-off)**.

Decided 2026-11-16: **eusync may carry any eu app's data**, not only
eumeter's folders. See §4.

The order of work, stage by stage, is in
[INTEGRATION_BUILD.md](INTEGRATION_BUILD.md). It also records what another
session built on 2026-11-16/17 that already answers parts of this page: on
the phone, "faces" (§3.4) are the family widgets of `eu-widget-kit`, and
"Put on home" (§3.1) exists for widgets.

## 1. What connects today

Every real connection is a one-off pair, and almost all of them end at
eumeter.

| Link | Platform | How | What crosses |
|---|---|---|---|
| eumeter ↔ eusync | phone | `SYNC_SEAM` broadcasts (signature) | sync now, flush, status, identity |
| eusync → eumeter | phone | `com.eumeter.app.action.EUSYNC` activity extras | add a room door, leave / unshare a room, purge a writer |
| eumeter ↔ eusync | desktop | loopback socket, one-line commands | sync, status, share a room |
| eumeter → euhome | phone | `HOME_SEAM` providers + receiver (signature) | lock, shade, quick settings, hosted widgets, notification presence, eumeter's bell (history + "only in the bell", 2026-11-20), usage stretches |
| eumessages → eumeter | phone | `MESSAGES_SEAM` provider (signature) | conversation shortcuts only the home app can see |
| eumeter → eufiles | both | `OPEN_PLACE` intent / `--place=` argument | open this folder |
| eufiles → euview | phone | VIEW / EDIT with a read grant | open this file |
| eubrowser → eumeter | desktop | outbox folder: request, daily CSV, taken | visits, downloads, bookmarks, sessions, blocked counts |
| eubrowser ↔ eusafe | desktop | Unix socket with a paired token | fill and save logins |
| eubrowser ↔ eumessages | desktop | Unix socket | send jobs typed into WhatsApp Web |
| eumessages phone ↔ desktop | both | Bluetooth link | the same app on two devices |

Islands: **euweather** (accepts nothing from outside), **eumaps** (only the
system `geo:` link, and it saves nothing), **eusafe on the phone** (autofill
only), **euview** (reachable only from eufiles).

Small gaps seen on the way:

- `isEuFamily` (ui-core `Widgets.kt`) does not match eumessages or eubrowser.
- The `EUSYNC` activity action and eufiles' `OPEN_PLACE` are open to any app
  on the phone, unlike the signature-protected seams.
- eumeter has no share target: nothing can be shared *into* it.
- The only outside path that puts anything on eumeter's grid is eusync's
  room door.

## 2. Rules every link must keep

1. **Standalone first.** A link is a switch in the app that offers it, off
   until turned on, silent when the other app is absent. No app prompts for
   another. Each app gets one "Connections" list at the bottom of its
   settings, in the neutral tone eusync already uses.
2. **Direction.** Apps with internet (eumaps, euweather, eubrowser, eusync)
   may hand data *toward* eumeter. They never read the record. Otherwise
   "eumeter has no internet" is true only on paper.
3. **eumeter is the only writer of its record.** Other apps offer rows;
   eumeter takes them and seals them, as it does for phone-use and
   browser-use.
4. **Raw rows, not summaries.** One row per occurrence; views summarise.
5. **Rooms stay physically separate.** Nothing in this document moves room
   content into the main record, or main-record data into a shared room.
6. **An alarm rings regardless.** Data from another app may add to an alarm
   (a line on the ring screen, an earlier extra ring). It may never delay,
   silence or cancel one.
7. **Signature-only seams** on the phone; user-only sockets and files with
   a paired token on the desktop, as eusafe's bridge does.
8. **Ghost, don't hide.** A link whose app is missing on this device shows
   ghosted with its label, like an APP tile does today.

## 3. The five general seams

Most ideas in §5 fall out of one of these. Building a seam once is worth
more than building any single pairing.

### 3.1 The family link, and "Put on home" from anywhere

**What:** one link form for a thing inside an app.

    eu://<app>/<kind>/<id>?label=<readable name>

The label travels with the link, so a note or tile still reads sensibly on
a device where the app is absent.

| App | Things worth linking |
|---|---|
| eumeter | a metric, a note, a room, a cabinet, a survey, a reminder |
| eumessages | a person / thread, a group, the held round |
| eumaps | a place, a search (its URL hash already is this) |
| euweather | a place's forecast, a condition window, the map at a spot |
| eufiles | a folder (already `OPEN_PLACE`), a file |
| euview | a file at a position (page, line, time in audio) |
| eusafe | an entry by name (opening it asks for the unlock) |
| eubrowser | a page (plain `https:` already serves) |
| eutime | an alarm, timer or reminder (`item`), a stopwatch (`watch`), an ended run (`run`) |
| eusync | a room's sync page, the conflicts page |

**How:** on the phone each app takes VIEW for scheme `eu` with its own host.
On the desktop each `.desktop` file registers the scheme and a small shared
dispatcher hands the link to the right program (raising its window first,
as eumeter's X11 code already does for APP tiles).

**Where links live:**

- **On the grid.** A new `PUT_ON_HOME` action that any family app can send
  to eumeter with a link, a label and an icon. eumeter then shows its own
  placement step; nothing lands silently. One new panel kind (LINK) beside
  APP and WEB, per-device ghosting as now.
  One pin is more than a link: eutime's link to an alarm, timer or reminder
  that is a metric of eumeter's own record gets THAT METRIC'S OWN TILE (the
  same timer, its acts on its face) once the person has said yes
  (docs/EUTIME.md §10). Nothing of eutime's is on the home any other way.
  **Two routes when eumeter is not the phone's home app** (Jim,
  2026-11-22: "eu apps should always get a direct route to grid"): every
  family app lists eu-seam `EuPin.ways` — one "Put on home" where eumeter is
  the home app or isn't installed; "Add to eumeter" (eumeter's own ask,
  `com.eumeter.app.family.PIN_LINK`, signed-alike callers only, then placed
  as a pin is) and "Add to home" (the launcher's shortcut) where eumeter is
  installed beside another launcher. A computer has the one home.
- **In notes.** A link in a standing note is tappable. This is the largest
  gain: "eat here", "answer Anna", "this PDF, page 12" become live.
- **On reminders and todos.** A reminder that opens the thing it is about.
- **In messages.** Sent as text; a recipient without the family sees the
  label.

**Value: high. Cost: medium.** The scheme itself is small; the work is the
entry point in each app (euweather has none at all) and the LINK panel.

### 3.2 Use-files for every app

**What:** the phone-use / browser-use pattern, generalised. An app that
knows something about your day offers raw rows; eumeter pulls them and
seals each finished day into `<stream>-use/<writer>/<date>.csv`.

| Stream | Rows | Why it matters |
|---|---|---|
| weather-use | hourly observed weather at the place marked "here": temperature, rain, cloud, wind, pressure, daylight | read mood, pulse, sleep and activity against the weather while eumeter stays offline |
| messages-use | one row per arrival and per reply: time, person, app. Never content | who you hear from and when, reply delay, how held rounds change the day |
| maps-use | place opened, search run | where you looked to eat; pairs with a "went there" todo |
| files-use | file opened in euview: kind, start, end | reading time; low value on its own |

**How:** one shared row shape in core-sync (kind, subject, start, end,
zone, value) so one importer and one data view serve every stream. On the
phone eumeter queries a signature-protected provider in the offering app,
as it queries euhome's `UsageProvider`. On the desktop the outbox folder
protocol eubrowser already speaks.

**Then:** the shared data views can lay any stream beside any metric, and
period reports gain a chapter per stream that is switched on.

**One message on two devices (2026-12-22).** eumessages records arrivals
on the computer too, so a message may be a row in two writers' files. The
files keep both; a view counts it once (`UseRows.folded`: different
writers, same program, within a minute and a half, one row for one), the
same on every device that holds the same files. The phone reads every
writer's sealed messages-use days for this (`FamilyUseSealed`), beside
its own eumessages' live rows.

**Value: high** (weather-use and messages-use especially; this is the
"know thyself" payoff). **Cost: small per stream** once the shared shape
exists, because the pattern is proven twice.

### 3.3 Capture in

**What:** one `CAPTURE_SEAM` into eumeter, plus a plain share target.

- **note**: text and an optional family link → a quick note, or filed where
  eumeter's own File-in chooser says.
- **reminder**: text, a time, an optional link → a real eumeter reminder.
- **todo**: text and a link → an item on a chosen todo.
- **entry**: a value for a metric. The metric is picked in eumeter's own
  chooser the first time, and the calling app keeps the returned uid.

**Uses:**

- eumessages "answer later" becomes an eumeter reminder that opens the
  thread, instead of a private `remindAt` nobody else can see.
- A euweather condition window ("dry daylight walk") raises a reminder when
  it opens.
- A page in eubrowser, a place in eumaps, selected text in euview become a
  quick note with the link back.
- "Places to try" is just a todo whose items are eumaps links.
- Share-to-eumeter from any app on the phone: text, a link, a file into a
  cabinet.

**Value: high. Cost: medium.** The internal use cases exist
(`NewLooseNoteUseCase`, `LogMetricEntryUseCase`, the reminder engine); the
seam is a thin front on them.

### 3.4 Live faces

**What:** a small signature-protected provider each app may offer, in the
shape of euhome's `QuickProvider`: for a given key, one line of text, one
count, one state, and a "changed" signal. On the desktop a watched file in
the app's runtime folder.

| App | Faces |
|---|---|
| euweather | now and next change ("14° · rain from 14:00") for a place |
| eumessages | unread count for a person, a group, or held in the round |
| eusync | state and last carry |
| eusafe | locked / unlocked, time left |
| eubrowser | time or visits today (visit counts already reach tiles) |
| eufiles | backup state of a linked folder |

A LINK tile (§3.1) with a face is a live tile: the weather tile behaves
like the clock face, a person tile shows who is waiting. eumessages' people
grid can then sit on the home without eumeter knowing anything about
messages.

**Value: medium-high. Cost: small** once LINK tiles exist.

### 3.5 Context out: rooms and other moments

**What:** eumeter announces moments it alone knows, under a signature
permission (and a runtime file on the desktop):

- room entered / left (uid, name), session paused / ended
- alarm ringing / answered, bedtime window open / closed
- timer running / ended

Each room gains "house rules" in its settings, and each other app has one
switch, "Follow eumeter rooms".

| App | What it does on entering a room that asks for it |
|---|---|
| eumessages | holds arrivals into a round; releases on leaving |
| euhome | do-not-disturb on, off on leaving |
| eubrowser | applies the room's blocked-site set |
| eusync | defers ordinary passes until the session ends |

**Attribution comes free.** Room sessions are already timed, so phone-use,
browser-use and messages-use rows can be shown per session by joining on
time. No row needs stamping and nothing moves between records.

Decided 2026-11-16: this is a **window only**. The room's session view may
look at the main record's use rows for the session's span and draw them;
nothing is written into the room's folder, so in a shared room no other
participant ever receives them. Storing such data in the room, or room
data in the main record, stays out.

The intent: a session *should* be able to know what happened on the device
while it ran (phone use, browsing, messages), for analysis and for the
person's own knowledge. Each room chooses which streams its sessions look
at; some rooms will want all of them, some none. Because every stream is
timed, this works after the fact for any past session too.

**The same seam serves sleep.** Messages held from bedtime are released as
one "morning round" when the alarm is answered.

**Value: high.** This is what makes the family feel like one thing rather
than ten. **Cost: medium**, spread thinly over several apps.

## 4. eusync as the family's carrier

Decided 2026-11-16: eusync may carry any eu app's data.

**Shape.** Each app that wants carrying keeps a **carry folder** and writes
it so that it cannot conflict: one append-only file per device, the way
journals and eusafe's `vault/<device>.eulock` already work. Journals
resolve themselves; nobody is asked to arbitrate.

**On the phone** the carry folder stays inside the app's sandbox and is
offered to eusync through a signature-only `CARRY_SEAM` provider, so
nothing sensitive sits in shared storage. **On the desktop** it is a plain
folder under the app's data directory.

| App | What would be carried | Notes |
|---|---|---|
| eusafe | the vault | already designed for a synced folder; sealed by construction |
| euweather | places, condition windows, units | small; ends "set it up again on each device" |
| eumessages | threads, groups, grid, answer-later | decided 2026-11-16: carried only once eusafe seals it; needs a journal form beside `messages.db` |
| eufiles | bookmarks, starred, linked-folder list | inventories already ride in the record |
| eumaps | saved places, once it has any (§5.2) | |
| family | appearance, places, people (§5) | one small shared folder |

**What this buys:**

- **One recovery story.** New device: install, enter the 24 words, point
  eusync at the folder, and every app comes back. Today that is true of
  eusafe only.
- **One appearance.** Theme and accent are set separately in several apps;
  a family settings file ends that.
- **eusync's history** can name what moved per app, using the digest it
  already builds for eumeter.

**Cost: medium** for the seam and the first two apps; eumessages is its own
piece of work and waits on eusafe.

## 5. Ideas, developed

### 5.1 The morning, as one moment

The alarm ring screen (and the first home after answering) shows today's
forecast line, the count of messages held overnight, and today's reminders.
Built from faces (§3.4) and context (§3.5); the alarm itself is untouched
(rule 6). **Value high, cost small** once the seams exist.

*can also have auto-metric recordings, like turn this boolean to true when alarm is turned off, record a text metric entry about the time and place, just routines to link
*relatedly, could have the routine prompt a survey
*could have a morning screen after alarms that provides quick info customized, like messages summary, weather outlook, any other info that would be useful for morning. have hue and notes and pulse buttons still available in morning screen certainly.
*could generalize to any time-based screens, or event-based triggered somehow. panels change as one likes, simpler or more, i dont think many users actually need this but its a concept one could use.

→ 2026-11-18, not built yet; proposed shape **(sign-off)**:

- **A routine on an alarm**: in the alarm's settings, "When it's turned off": record into a metric (a boolean set true, +1, or a text entry with the time and the alarm's name), and/or open a survey.
  - It runs only after the ring has stopped, never inside the ring path (rule 6).
  - "Place" needs care, because eumeter has no location. The candidates are the room the person is in, or euweather's place name if the person allows it.
- **A morning screen**: a page that comes up once the alarm is answered.
  - It holds tiles like any page (hue, notes, pulse buttons included) plus the family's faces: today's weather line, messages held overnight, today's reminders.
  - It is built as an ordinary drawer/page, so it can be as simple or as full as wanted.
- **Generalised later**: the same "page on a trigger" for a time of day or a room session's start/end. A general rules engine stays set aside (§9.6) until calendar, health and places exist to trigger on.
- **Decision needed**: does a routine live on each alarm's settings (simple, recommended), or in one list of routines?
→ Jim, later on 2026-11-18: routines are not tied to alarms. An alarm is only one trigger; a routine is a trigger condition plus consequences (record, ask, present, change the home). Designed in [ROUTINES.md](ROUTINES.md).


### 5.2 Places, shared

eumaps saves nothing and euweather keeps its own private list. One family
places list (name, coordinates, a note) carried by eusync:

- eumaps gains saved places for the first time.
- euweather shows the weather at any saved place; holding the weather map
  asks eumaps what is around that spot.
- A place links from notes, reminders and todos.
- eumaps can rank "eat outside" by the weather now.

*now eusafe getting in place, also recording location history. google takes your location data from you and if you dont want to share it with them cant track where youve been automatically, eumaps can fix that giving location data just to the user. 

→ 2026-11-18: agreed in direction, and it is §9.4 (location timeline). Not built, because it is the most sensitive stream in the family.
- It needs background location and battery care.
- Its daily files should be sealed by eusafe before eusync carries them.
- **Decision needed:** does eumaps hold the recorder, or a separate small recorder app? eumaps is a web app with an Android shell, so a native recorder inside its shell is the likely answer.
→ Jim: in eumaps, for sure.
*euweather showing saved places sounds great if its tucked behind saved places or an icon for not just cluttering the main area.

→ 2026-11-18: noted for when the shared places list exists: behind Places (or an icon), never on the main pages.
*euweather can similarly record weather history if not already doing so.

→ 2026-11-18: **built.** euweather › More › Weather history, off until turned on.
- It keeps each passed hour for "here" (or the first place) and lists the days, saying how many of the 24 hours are known.
- "Let eumeter record these" makes it the weather-use stream (INTEGRATION_BUILD.md §5.5).

**Value high for eumaps, medium elsewhere. Cost small.**

### 5.3 People, shared

A person is already a thread in eumessages, sometimes a tag in eumeter,
and a contact on the phone. One family people list would let:

- a person tile on the home show who is waiting (face) and open the thread;
- an eumeter metric or tag be tied to a person, so "time with" and "heard
  from" sit side by side;
- a reminder be about a person and open the thread.

**Value medium. Cost medium (sign-off: whether eumeter should know people
at all, or only hold links to them).**

### 5.4 Verification codes

eumessages sees one-time codes arrive as notifications. Offer the code to
whatever is asking: copy on the phone; on the desktop, send it over the
existing Bluetooth link to eumessages-desktop and on to eubrowser's fill,
beside eusafe's. This is the "code from my phone fills on my computer"
convenience people know from one vendor's ecosystem. **Value high, cost
small-medium**: every hop already exists.

### 5.5 The device link as a family asset

eumessages' phone ↔ desktop Bluetooth link is the only local, no-internet
channel the family has. Lifted into a shared piece it could carry:

- the clipboard and "open this on the other device";
- a file from eufiles to the other device without Drive;
- unlocking eusafe on the desktop with the phone's fingerprint;
- an eusync pass between two devices in the same room, no server at all.

**Value high, cost large.** Worth a plan of its own **(sign-off)**.

*very good idea, worth doing.

→ 2026-11-18: planned in [DEVICE_LINK.md](DEVICE_LINK.md): channels, stages L0–L5, and three decisions for Jim (who owns the link on each device; a clipboard that sends only what you choose; one computer or several).

### 5.6 Weather that acts

- A condition window opening raises an eumeter reminder (§3.3).
- An alarm may add an earlier ring when a chosen condition holds ("frost:
  20 minutes sooner"). It adds; it never removes (rule 6).
- A "walk" or "run" metric shows the condition windows beside its entries.

**Value medium-high. Cost medium.**

### 5.7 euview as the family's viewer

euview holds no permissions, which makes it the safe place to open
anything: eumessages media and attachments, eubrowser downloads, period
reports, eumeter audio. For files inside the record it opens **read-only**;
standing notes are edited only in eumeter, whose editor and sync rules
protect the text. **Value medium, cost small.**

### 5.8 Files that travel

- eumessages media: "save to" a eufiles place.
- A downloads tile: eubrowser's latest downloads as a folder face.
- An inventory row for a file on another device gains "fetch", which asks
  eusync to carry that one file.
- A file link in a note opens at the page or line (§3.1).

**Value medium. Cost small to medium** (fetch is the larger part).

### 5.9 Reading and browsing into the record

- "Read later" in eubrowser is a todo in eumeter whose items are page
  links; ticking one is an entry.
- A page becomes a note with the selected quote and the link.
- Time on site (already planned to replace visit counts) per room session.

**Value medium. Cost small** once capture exists; anything visible in the
browser stays a switch.

### 5.10 Family search

eumeter's home search asks each installed app for matches through a small
signature-protected provider: threads, files, places, bookmarks, vault
entry *names*. Results are family links. Each app decides what it answers;
eusafe answers names only, and only while unlocked. **Value medium-high,
cost medium.**

### 5.11 eusafe, beyond its own plan

`docs/EUSAFE.md` already plans `KEY_SEAM`, eusync's secrets, app locks,
sealed use-files and encrypted rooms. Additions from this document:

- sealing any carry folder (§4), eumessages' first;
- "move to the vault" for an eumeter note;
- the recovery phrase as the family's pairing identity, for eusync invites
  and the device link, so an invite code never has to carry a password;
- a lock-state face, and one unlock session visible on the home.

### 5.12 Housekeeping

- Teach `isEuFamily` the two missing apps.
- Put the `EUSYNC` action and `OPEN_PLACE` behind signature permissions
  when the new seams are added.
- euhome and eumessages each hold a notification listener; when eumessages
  is installed, eumeter's notification dots could come from it and euhome's
  listener could stay off.

## 6. What each is worth

Value is judged by how much it changes daily use and how much it serves
"know thyself". Cost is S / M / L. "Needs" names the seam it rests on.

| # | Idea | Value | Cost | Needs |
|---|---|---|---|---|
| 1 | Family link + Put on home (§3.1) | high | M | — |
| 2 | Room context, house rules (§3.5) | high | M | — |
| 3 | weather-use (§3.2) | high | S | shared use shape |
| 4 | messages-use (§3.2) | high | S | shared use shape |
| 5 | Capture in + share target (§3.3) | high | M | links help |
| 6 | Carrier: eusafe vault, euweather, family settings (§4) | high | M | — |
| 7 | Verification codes (§5.4) | high | S–M | — |
| 8 | The morning (§5.1) | high | S | faces, context |
| 9 | Live faces (§3.4) | medium-high | S | links |
| 10 | Shared places (§5.2) | medium-high | S | carrier |
| 11 | Family search (§5.10) | medium-high | M | links |
| 12 | Weather that acts (§5.6) | medium-high | M | capture |
| 13 | euview as family viewer (§5.7) | medium | S | — |
| 14 | Reading into the record (§5.9) | medium | S | capture |
| 15 | Files that travel (§5.8) | medium | S–M | links |
| 16 | Shared people (§5.3) | medium | M | carrier |
| 17 | Device link as family asset (§5.5) | high | L | own plan |
| 18 | eumessages carried and sealed (§4) | high | L | eusafe seam |

## 7. Suggested order

1. **Family link + Put on home**, with an entry point in every app. Every
   later idea produces or consumes links.
2. **Shared use shape, then weather-use and messages-use.** Cheapest new
   data, proven pattern.
3. **Context out**, with eumessages rounds and do-not-disturb as the first
   two followers.
4. **Capture in** and the share target.
5. **Carrier** for eusafe, euweather and family settings; shared places.
6. **Faces**, then the morning and person tiles.
7. Verification codes; family search; the rest as wanted.
8. The device link and sealed eumessages carry, each with its own plan.

New apps (§9) sit beside this order, not inside it: the health reader can
be built as soon as the shared use shape (step 2) exists; the calendar is
best started after links and capture (steps 1 and 4).

## 8. What people ask for elsewhere (online research, 2026-11-16)

A research pass looked for integrations people regularly wish for and
rarely get. How far to trust it: Reddit could not be searched, so the
evidence is forums, feedback boards, bug trackers, Hacker News and tech
press. The ordering is a judgment of how often a theme surfaced, not a
count. The fit column is our own reading.

| # | Wish | Source | Family's position |
|---|---|---|---|
| 1 | One private place for all my data, fed live from the phone, not by manual export | [Timelinize thread](https://hn.svelte.dev/item/45504973) | strong: this is eumeter + use-files (§3.2) |
| 2 | Data on my devices, readable files, my own sync, no subscription | [HN local-first thread](https://news.ycombinator.com/item?id=44473135) | strong: the whole family |
| 3 | Screen-time data out, to set against goals or mood | [Beeminder forum](https://forum.beeminder.com/t/using-android-digital-well-being-data-for-beeminding/6828) | built: phone-use |
| 4 | Health data (sleep, steps) out of its silo, locally | [Android Authority](https://www.androidauthority.com/health-connect-data-backup-3498985/): Health Connect has no local export | missing: §9.1 |
| 5 | Calendar events beside notes, tasks and the day | [Obsidian](https://forum.obsidian.md/t/full-calendar-remastered-the-local-first-foss-calendar-hub-caldav-google-calendar-sync-tasks-backlog-activity-tracking/114322), [Joplin](https://discourse.joplinapp.org/t/tasks-calendar-integration/3009) | partly: reminders and todo, no calendar: §9.2 |
| 6 | Notes and tasks usable from the home screen | [Obsidian](https://forum.obsidian.md/t/interactive-android-widget-with-task-management-and-formatted-notes-interface/116746), [Anytype](https://community.anytype.io/t/widgets-for-mobile-devices/1593?page=2) | built: the home screen is eumeter |
| 7 | One daily manager: habits, timers, tasks, notes | [Obsidian](https://forum.obsidian.md/t/make-obsidian-omnipotent-for-daily-management/72112) | built |
| 8 | A different home screen per focus mode | [Niagara](https://niagaralauncher.featurebase.app/p/different-homescreens-for-modes), [one sec](https://feedback.one-sec.app/p/android-focus-filters) | built: rooms. §3.5 extends it to the other apps |
| 9 | Notifications held and delivered in batches | [Bundel](https://github.com/rock3r/Bundel), an early open-source attempt | built: eumessages rounds |
| 10 | A unified inbox with no cloud in the middle | Beeper FAQ and a privacy critique (seen in search results only) | built: eumessages |
| 11 | Private location history with a timeline and no server | [Privacy Guides](https://discuss.privacyguides.net/t/location-history-app/11490) | partly: map and sync, no recorder: §9.4 |
| 12 | Phone-to-desktop clipboard that just works | [KDE bug 492614](https://bugs.kde.org/show_bug.cgi?id=492614) | partly: §5.5, §9.5 |
| 13 | Vault sync with no vendor and no merge accidents | [ctrl.blog](https://www.ctrl.blog/entry/keepass-file-conflicts-android.html), [KeePassDX #1800](https://github.com/Kunzisoft/KeePassDX/issues/1800) | strong once carried: eusafe's per-device append-only vault cannot be overwritten whole (§4) |
| 14 | Contacts and calendar sync without running a server | [Privacy Guides](https://discuss.privacyguides.net/t/alternatives-to-etesync-for-contacts-sync/7344) | partly: eusync could carry vCard and ICS files |
| 15 | One search across apps, people, messages, events, files | [Android Police](https://www.androidpolice.com/2021/06/09/with-better-search-on-ios-apple-keeps-beating-google-at-its-own-game/) | partly: §5.10 |

What this changes in the ranking of §6:

- **The family already answers seven of the fifteen** (3, 6, 7, 8, 9, 10
  and most of 2). The integration work is what turns separate answers into
  one.
- **Carrying eusafe's vault moves up.** The pain people report with other
  vaults is whole-file sync overwriting changes; eusafe's format avoids it
  by construction, but only shows once eusync carries it.
- **Family search moves up**: it is asked for by name and the family is
  unusually able to do it.
- **The two largest gaps are data the family does not hold at all**: health
  and calendar.
- The asks with the most cross-app value (per-mode home screens) draw few
  votes; the heavily supported asks are plain ones. Rooms are ahead of
  demand, not behind it.

Leads seen only in search summaries, unverified: expenses built from bank
notifications; a local music listening history; Digital Wellbeing keeping
only about ten days of history (if true, eumeter's raw rows are the only
long record).

## 9. New apps worth considering

Ranked by what each unlocks against what it costs. Names are placeholders;
marks are Jim's to choose.

### 9.1 euhealth (recommended first)

Decided 2026-11-16: its own app, named **euhealth**, kept deliberately
small. There are too many health apps already, and eumeter is itself where
people track their health by hand. euhealth must not repeat any of that:

- **It is a reader, not a tracker.** No metrics, goals, charts or logging
  of its own. Everything is seen and worked with in eumeter.
  *not no charts, just that anything for anlaytics built into it should be just as easily available for eumeter. eumessages' mirro was a good example of something developing for its own app that eumeter should have, users without eumeter still deserve it but those in euemeter ecosystem should have them in the eumeter shared spaces. graphs and such as anyway a future development of eumeter.

→ 2026-11-18: taken as the rule, the same as §10.1/§10.6.
- eumessages' Mirror "When" grid is now one shared drawing (`EuWeekHours`) that eumeter's data pages also use.
- euweather's weather history is offered to eumeter's metrics in the same way.
- euhealth may draw charts, but only from the shared data views, so the same chart also shows in eumeter.
- **It brings only what a person cannot enter by hand**: what sensors
  measured (sleep stages, steps, heart rate). Anything eumeter can already
  record with a tap stays eumeter's.
- **No doubling.** Where someone already keeps a sleep or steps metric in
  eumeter, the measured stream sits beside it as a source to compare, and
  is never made into a second metric of the same thing.
- Not to be developed beyond this until use shows what is missing.

**What:** reads sleep, steps, heart rate and exercise from Android's Health
Connect, on the device, and offers them to eumeter as a `health-use`
stream (§3.2). Health Connect has no local export of its own, so an
on-device reader is the only private way out.

- **Why first:** the biggest "know thyself" gap. Sleep and steps beside
  mood, phone use, weather and messages is the correlation people most
  want, and nothing in the family can supply it today.
- **Cost: small.** One reader, no screens beyond switches, nothing new on
  the desktop. It needs no internet.
- **Check before building:** how far back Health Connect lets a newly
  granted app read. Not verified.

### 9.2 Calendar (recommended second)

**What:** events as ICS files in a carried folder, plus reading the
phone's on-device calendar list. No server.

- **Unlocks:** an agenda face on the home; events in the morning (§5.1);
  time-in-events as raw rows; an event that opens a room when it starts;
  euweather's condition windows offered as free slots; reminders and
  alarms that hang on an event; events in family search. Shared calendars
  could ride shared rooms' sync.
- **Cost: medium.** Repeats, time zones and exceptions are the real work.
  eumeter's wall-clock period work and zone timeline are a head start.
- **Rule:** any network calendar account would be reached by eusync, never
  by the calendar app or eumeter.

### 9.3 People

**What:** one list of people (vCard files, the phone's contacts), shared
by the family (§5.3).

- **Unlocks:** "last heard from" and keep-in-touch reminders almost free,
  because eumessages already keeps per-person arrival statistics;
  birthdays as reminders; person tiles; people in search.
- **Cost: small to medium.** Possibly a page inside eumessages rather than
  an app **(sign-off)**. Evidence of demand was thin in this pass.

### 9.4 Location timeline

**What:** a recorder that writes where the phone was as daily files, drawn
as a timeline on eumaps' map.

- **Unlocks:** time-at-place rows for eumeter; "visited" for eumaps and
  the places-to-try todo; weather where you actually were; possibly a room
  that opens on arriving somewhere.
- **Cost: medium to large.** Background location, battery and telling a
  visit from a pass-by are hard. The most sensitive stream in the family:
  it should wait for eusafe's sealing.

### 9.5 Hand-off

**What:** send text, a link or a file to your other device. A share target
and a quick-settings tile on the phone, a tray entry on the desktop.

- **Cost: small** for explicit sends riding eusync as an outbox (slow but
  simple); **large** for a live link, which is §5.5.
- **Untested idea:** Android blocks clipboard reads for apps without
  focus, but the home app has focus whenever home shows, so eumeter as
  launcher may be able to offer "send clipboard" where others cannot.

### 9.6 Considered and set aside for now

- **Listening log:** better as a stream from the notification access
  eumessages or euhome already holds than as an app.
- **Expenses from notifications:** bank message formats vary too much.
- **Read-later / feeds:** §5.9 covers the useful part.
- **A rules engine** ("when this, do that" across the family): high value
  but open-ended. Context out (§3.5) and capture in (§3.3) are its two
  halves; a general engine is better judged once calendar, health and
  places exist to trigger on.

## 10. Redundancies: the flip side

Where two apps do the same thing, one of them should own it and the other
should reach it through a seam. Checked against the code 2026-11-16.

### 10.1 The rule for trimming

Corrected by Jim 2026-11-17. The thing to remove is **code and data
written twice**, not a good idea appearing in more than one app.

- **Shared code is not redundancy.** The same thing may appear in several
  apps when it is one framework, looks alike and really corresponds.
  eufiles, euview and eumeter's folder links are the model: one set of
  code in ui-core, used three ways.
- **Apps are spaces.** A grid of tiles you arrange is the family's manner,
  eumeter's above all. It is welcome in eumessages and in any other app
  where it fits. It must be the shared grid, not a rewrite.
- **Every app shows its own data.** Transparency and ownership are for
  everyone, including people who never install eumeter. So each app keeps
  its own view of what it knows (as Mirror does in eumessages), **and**
  offers the same rows to eumeter, where they can be measured beside
  everything else. The in-app view and eumeter's view are the same shared
  code over the same rows, so they agree.
- **One owner for things that act.** Where two apps would both *do*
  something (ring, remind, hold, sync, keep a secret), one owns it and the
  other reaches it through a seam, keeping a plain version of its own only
  so it works alone.
- **Basics alone, richer together** (Jim, 2026-11-20). eumeter does the
  basics of anything it touches with nothing else installed: alarms,
  timers, reminders and so on, as it always has. Installing the companion
  app (eutime for time, and the same for every other pair) makes those
  same things work in the companion's style, with more options and deeper
  integration: richer editors, more kinds, its own home and views. The
  record and the single engine that acts don't change hands. Uninstalling
  the companion falls back to the basics, and nothing is lost.
  *The clock seam as of 2026-11-22 (eu-common `FamilyClock`, docs/EUTIME.md
  §11):* `clock-list` / `-edit` / `-arm` / `-delete` / `-timer` / `-answers`
  / `-metrics` / `-entry` / `-entry-delete`, and two added that day:
  `clock-entries` (a page of one duration or number metric's entries: the
  run history of a stopwatch or timer linked to it) and `clock-row` (the
  person changes or deletes one row of that list; only an entry of the
  metric named). `clock-edit` carries a timer's link (eumeter's own
  `timerLink`) and makes nothing with a tile; `clock-timer`'s `quick` is
  refused (a one-off timer is the companion's own and writes nothing to the
  record). *Since 2026-12-20* `clock-reminders` (`FamilyClock.RemindersAct` →
  `RemindersPage`): one reminder metric whole, its reminders, what came of the
  past ones, and the acts of eumeter's own manager (change, switch, done,
  answer, bring back, note). Answered to eutime and to eucalendar, so both show
  and change a tapped reminder themselves.
- **Choice, not family first.** Where eumeter opens "the weather app" or
  "the browser", the person chooses which. A family app is one of the
  choices, never imposed.

### 10.2 Concepts built more than once

| Concept | Built where today | Owner | What the others become |
|---|---|---|---|
| **A grid of tiles** | eumeter's home; eumessages' people grid (`Grid.kt`, by its own comment "eumeter's panel grid, for people", written afresh, no ui-core) | the shared grid framework | the grid stays in eumessages and may appear in other apps; what goes is the rewrite. All use one grid (sizes, hold-and-drag, groups, colours) and look alike. People can *also* be tiles on eumeter's home (§3.1, §3.4) |
| **Reminding at a time** | eumeter's reminder and alarm engines (exact, boot-safe); eumessages `Later.kt` (one inexact alarm, re-armed when its listener connects) | eumeter | answer-later becomes an eumeter reminder when eumeter is present (§3.3); eumessages keeps its simple one as the floor. Delayed *send* stays eumessages': it is a send, not a reminder |
| **Analysis and charts** | eumeter's data views; eumessages Mirror (8-week heatmap, counts by app, night arrivals); euweather's own graphs. Three sets of chart code | the shared data views | Mirror stays and is wanted. What is missing is the other half: the same rows recorded by eumeter (§3.2). Every app gets both (§10.6), drawn by one shared set of views |
| **Saved places** | euweather only; eumaps has none; place lookup written twice for different ends | one family list (§5.2) | both read and add to it; neither keeps a private one |
| **People** | eumessages (contacts, faces); eusync also reads contact emails for invites; eumeter's contacts tile only opens the phone's app | eumessages, or a people list (§9.3) | eusync picks invitees from the same list |
| **Device name and id** | three ids (eumeter `writerId`, eufiles, eusafe) and three name sources (eusync, eufiles, the phone model in eumessages) | one family identity | name a device once; every app shows the same name. `writerId` is never changed, others adopt beside it |
| **Appearance** | the family theme copied about ten times (eusync's is older with different values); theme or accent settings kept separately in eumeter, euview, euweather, eumessages | one family theme, one carried setting (§4) | each app may still override |
| **Search** | six separate matchers (eumeter cabinets, eufiles, eumessages twice, eusafe, eumaps); the same files rank differently in eumeter and eufiles | one shared matcher, then family search (§5.10) | |
| **Weather, maps, messages, browser, files on the home** | eumeter's weather basic opens one vendor's app and shows nothing; euweather has its own widget, reachable only as a hosted widget | the person's choice | each basic lets the person pick which app it opens, as the browser basic does; the family app is listed among the others and never forced. If the chosen app offers a face (§3.4) the tile shows it. The Android widget stays for people using another home screen |
| **Logins in the browser** | eusafe's fill and Firefox's own password manager both on unless the "eusafe only" switch is set | eusafe | stays a switch ("custom is king"); the fill switch can point at it |
| **Web bookmarks** | imported once into eumeter as tiles, then held in both with no link | eubrowser | a tile is a link to a page, not a second bookmark store |
| **Holding interruptions** | eumeter's bell ("only in the bell", always or per room session), eumessages' rounds | eumeter holds every switch, the room decides; euhome's listener keeps the bell and takes down (2026-11-20, INTEGRATION_BUILD §5.6); eumessages' rounds are its own messages feature | no app grows a second "focus mode" |
| **Notification access** | euhome (dots, and eumeter's bell once turned on) and eumessages (content: the inbox). Different jobs, two grants | keep both | open question 2 |
| **"Lock"** | euhome locks the screen (its id is still `com.eumeter.eulock`, fixed by its grants); eusafe plans app locks | wording only | "lock the screen" is euhome, "app locks" and "vault lock" are eusafe |

Already clean, worth keeping so: one Drive / WebDAV client (eusync only;
eufiles' backup goes through it); file viewing (euview only); usage data
(euhome supplies, eumeter keeps); phone-use and browser-use do not double
count, since one is phone-only and the other desktop-only today. That
last will stop being true when eubrowser on the phone gains an outbox:
time in the browser would then arrive by both routes, and the views must
count one.

A guard for the new seams: they must not add redundancy of their own.
Capture hands a reminder to eumeter when it is there, instead of running a
second one beside it; an app's own data page and its use-file are two
readings of the same rows, never two counts; faces replace the need for
each app to grow a widget for eumeter.

### 10.3 Plumbing written more than once

There is no shared library for the family. Only ui-core, core-sync,
eusync-core, eusafe-core and eusafe-ui are shared, and eusync, euhome,
euweather, eumessages and eumaps use none of them. One small family module
would own:

| Piece | Copies today |
|---|---|
| Family theme | about ten |
| Safe file write (temp file, then move) | about twelve |
| Single instance, and a local socket to talk to a running app | three hand-made line protocols (eusync TCP, eusafe and eumessages Unix sockets) |
| Raising a window on X11 | two (eumessages copied eumeter's) |
| Autostart entry and XDG paths | three each |
| CSV reading and writing | six, one of them a naive comma split (`PhoneUseFormat`) |
| Zip reading | four |
| Telling a sync conflict copy by its name | three, plus eusafe's own |
| Posting a desktop notification | two |
| QR drawing | two |

The seams of §3 would be built on this module, which is the practical
reason to make it first: the family link dispatcher, faces and capture all
need "find the running app and speak to it".

### 10.4 Forks inside one app

- **eumessages phone and desktop are a full fork**: store, theme, link,
  conversation model and two hand-written database schemas, no shared
  core. The largest duplication in the family. It needs a shared core
  before eusync can carry it (§4), since both sides must agree on one
  journal form.
- **eusync** writes its Conflicts and Devices screens twice.
- **eumeter**: several classes exist both in `app/` and `ui-core/`, and
  both copies are compiled into the phone app. Some are identical; the
  goal expression code differs by a few lines; `PeriodUtils` and `Filing`
  have drifted apart. Drift in goal and period logic is the kind that
  shows up as phone and desktop disagreeing.
- Two models of a linked folder (phone and desktop eufiles).

### 10.5 Risks seen on the way (not fixed)

- ~~eufiles-desktop saves `desktop.properties` without the safe write~~ —
  fixed 2026-11-18 (eu-common `SafeFile.writeProperties`).
- ~~Whether eumeter's own reminders land in eumessages-desktop's inbox~~ —
  checked 2026-11-18: only programs the person switches on are taken, and
  family apps are now never taken even then.

### 10.6 Every app: its own data page, and the same rows in eumeter

The Mirror principle, applied to the whole family. Each app shows what it
knows about your use of it, in the app, with no need of eumeter. Each
offers the same raw rows to eumeter as a use-file (§3.2). Both are drawn
by the shared data views, so a figure read in the app and in eumeter is
the same figure.

| App | Its own data page | Rows offered to eumeter | Today |
|---|---|---|---|
| eumessages | Mirror: arrivals, replies, who, when | messages-use | page built with its own chart code; no rows offered |
| eubrowser | visits, time on site, downloads, blocked | browser-use | rows offered (desktop); no page of its own |
| euhome | phone use: screen, apps, unlocks | phone-use | rows offered; no page of its own |
| euweather | the weather you lived through at your place; how often your condition windows opened | weather-use | graphs for forecast and climate; neither of these |
| eumaps | searches run, places opened | maps-use | nothing kept |
| eufiles / euview | files opened, reading time, what was added or removed | files-use | nothing kept |
| eusync | what moved, when, how much, from which device | sync-use | plain-words history; not rows |
| eusafe | unlocks, fills, entries added or changed (never the secrets) | keys-use | nothing kept |
| euhealth | what the sensors measured | health-use | not built; a reader only (§9.1), so its page is the plainest |

Rules for these:

- Keeping the rows is each app's own switch, and so is offering them to
  eumeter. Neither is on unasked.
- Raw rows, one per occurrence, in the one shared shape.
- An app with internet still never reads the record; it only offers.
- The rows stay the person's: every page can export what it shows.

## 11. Open questions for Jim

Answered 2026-11-16:

- The link form `eu://app/kind/id` is accepted (no strong view; may change
  if building shows a better one).
- A room's session view may show main-record use rows as a window; nothing
  is stored in the room (§3.5).
- eumessages is carried by eusync only once eusafe seals it (§4).
- The health reader is its own app, euhealth, kept small (§9.1).

Still open:

1. Should eumeter know *people*, or only hold links to eumessages threads?
2. One notification listener (eumessages) feeding eumeter's dots when both
   are installed, or keep euhome's regardless?
3. The device link: lift it out of eumessages into a shared piece?
4. Calendar: wanted as a family app? And people: an app, or a page in
   eumessages?
5. A small shared family module (§10.3): agreed as the first piece of
   work, before any seam?

Answered 2026-11-17: the people grid and Mirror both stay (§10.1); basics
give a choice of app and never force a family one (§10.2).
