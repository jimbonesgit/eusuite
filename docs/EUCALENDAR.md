# eucalendar: the family's calendar (v1 built 2026-12-08)

Jim, 2026-12-08: "eucalendar - linking to dropdown calendar in eumeter when you tap top bar. keep it simple. can
build from open source. reminders and managers and alarms and such already provide a solid basis. we want within same
framework, flesh out more complexity but we want basic framework there. in eu style ideally can import gcal and outlook
and any other narrow specific calendar service into a shared space, the eu way. i think already buildable?"

Status in one line: **v1 is written, compiles on phone and desktop, and its core is tested (68 tests; the person's day of §11 added 2026-12-21). Nothing has been
run on a phone or seen in a window yet.** Mark: **K2** (Jim, 2026-12-09).

## 1. What it is

One shared space of calendars, each with a dot and a switch, in the person's own order:

- **Yours**: calendars made here. Events are added, changed and deleted here.
- **From calendar files**: any `.ics` file. Google Calendar, Outlook, Apple, Proton, a school or a club all export one.
  Read-only here; importing a newer export of the same calendar updates it (matched by UID, nothing doubles).
- **On this phone** (phone only): the calendars other apps already keep in Android's calendar store, which is where a
  Google or Outlook account syncs to. Read where they are, never copied, never written.
- **eumeter**: its alarms and reminders on their days, as one quiet layer. Tapping one opens it in its home.

**No internet in v1.** The manifest has no INTERNET permission. Nothing is fetched: the services' own apps do the
syncing, or the person exports a file.

Not built from an open-source app: the format is small enough that our own reader and writer (about 500 lines, tested)
was less than fitting someone else's app into the family's look and seam. No library was added.

## 2. Where things are kept

Plain files in eucalendar's own folder (phone: the app's private files, `shelf/`; computer: `~/.local/share/eucalendar`),
written with the family's safe write:

    calendars.json     the calendars in order, their dots and switches, and the settings
    cal/<id>.ics       one calendar file per calendar (own-1.ics, file-2.ics, …)

A calendar file with no row in `calendars.json` is found again at start, never orphaned. Lines and components the
reader does not know are kept and written back.

## 3. Modules

| Where | What |
|---|---|
| `eucalendar/src/main/kotlin/…/core/` | Plain Kotlin: `Ical.kt` (reader, writer), `Event.kt`, `Recurrence.kt` (repeats, occurrences), `Shelf.kt` (the files, re-import), `Agenda.kt` (rows for the screens, the glance's days, a reminder's words) |
| `eucalendar/src/main/kotlin/…/shared/` | Compose, nothing of Android: `App.kt` (month, day), `EventScreens.kt` (an event's page, the editor), `CalendarsScreens.kt` (calendars, settings), `Store.kt`, `Host.kt` (what differs per device; `reminderAbout`, the one line on who reminds) |
| `eucalendar/src/main/kotlin/…/` | Phone: `MainActivity`, `Phone.kt` (host, Android's calendars, eumeter through the seam, `shelfDir`), `FamilyOffers.kt` |
| `eucalendar-desktop/` | `Main.kt`: the window, the socket, file dialogs. Compiles `core/` and `shared/` as source |
| `eu-common` | `FamilyCalendar.kt`: the `events` op's shape and the two links; `EuApps.EUCALENDAR` |
| `ui-core` | `time/CalendarGlance.kt`: `GlanceEvents` (optional) |

The day and time pickers, the segmented chooser and the weekday row in the editor are eumeter's own (ui-core `time/`,
compiled as source the way eutime takes them). The month grid is the glance's `monthGrid`.

### What the reader takes

VEVENT with DTSTART, DTEND or DURATION; dates, UTC times, TZID times (IANA names, path-prefixed names, Windows names
such as "W. Europe Standard Time") and floating times; SUMMARY, LOCATION, DESCRIPTION, UID, STATUS; RRULE with FREQ
DAILY, WEEKLY, MONTHLY, YEARLY and INTERVAL, COUNT, UNTIL, BYDAY (with ordinals: 2TU, -1FR), BYMONTHDAY, BYMONTH,
BYSETPOS, WKST; EXDATE, RDATE; RECURRENCE-ID (one occurrence changed); the first VALARM as "minutes before"; line
unfolding and escaped text. A file that is not a calendar is said not to be one, and nothing is added. An event that cannot be read is left out
and counted; the rest of the file still comes in. A repeat rule it cannot read (FREQ=HOURLY, BYWEEKNO…) is kept as
written and the event is shown once, with a line saying so.

## 4. With eumeter (basics alone, richer together)

**eumeter's dropdown calendar.** The card a tap on eumeter's greeting opens (`CalendarGlance`) takes an optional
`GlanceEvents`. With eucalendar installed, days with events wear a small dot, a tapped day names its events under the
month (five, then "and N more"), and one row says "Open eucalendar" and opens it at that day. Without eucalendar the
parameter is null and the card is exactly as it was.

- Phone: `app/…/family/CalendarLink.kt` calls eucalendar's door (`com.eumeter.eucalendar.family`, op `events`, arg
  `from..to`, at most 62 days). eucalendar answers eumeter alone (the caller as Android names it, signed alike), and
  only while Settings › With eumeter › "Show my events in eumeter's calendar" is on (on by default).
- Computer: `desktop/…/CalendarLink.kt` asks eucalendar's family socket. The dots and titles appear only while
  eucalendar is running; the "Open eucalendar" row is there whenever it is installed.
- eumeter keeps nothing of it: no row, no file, no cache. It is asked each time the card opens.

**What eumeter gained:** no permission, no internet. Its manifest file is unchanged. Through eu-seam's shared manifest
every family app, eumeter included, gained one `<queries>` line naming `com.eumeter.eucalendar` (so it can see that the
app is installed). One read was widened: eumeter's `clock-list` (what rings and when) was answered to eutime alone and
is now also answered to eucalendar (`ClockDoor.mayList`); every other clock op stays eutime's alone.

**eumeter's alarms and reminders in eucalendar.** Read with `clock-list` each time a month or day is shown, never
kept. Switchable in Calendars and in Settings.

- **A reminder opens here, with its content** (2026-12-20; Jim: "i tap it … NONE of the … CONTENT"): its words in full,
  when it comes next, its repeat, its note; Done, Later, Edit, its switch; then every reminder of the same set and what
  came of the past ones. No other app comes forward. `shared/EumeterPages.kt` draws ui-core's `FamilyReminderPage`, the
  same page eutime has, over eumeter's op `clock-reminders`: eumeter writes, eucalendar keeps nothing. "Open in eumeter"
  stands at the foot. An eumeter older than that op: the old way (the item opens in eutime, else eumeter).
- An alarm opens in eutime where it is installed, else in eumeter.

**Reminders.** eucalendar shows no notification and arms no alarm of its own, on the phone or the computer (the
question put to Jim on 2026-12-14, "Remove it, or keep it as a quiet fallback?": "remove"). Until then the phone armed
Android's inexact alarm and showed a plain notification, and the computer showed a desktop notification while
eucalendar ran. Gone with it: `Reminders.kt`, both receivers, POST_NOTIFICATIONS and RECEIVE_BOOT_COMPLETED (the
manifest now asks for READ_CALENDAR alone), the permission ask on save, `DeskReminders`, and the planning in
`ReminderPlan` with its tests. A phone that had the earlier build loses the "Event reminders" channel at the next start.

- **The reminder itself stays.** It is part of the event and of its file (VALARM): read, shown on the event's page,
  set in the editor (and as the default for a new event in Settings), written back unchanged (`ReminderChoices` holds
  the choices and their words).
- **eumeter delivers it, with no button (2026-12-28; the rule below 2026-12-30).** Saving an own event that has a
  reminder hands it to eumeter, whose own engine reminds. eumeter asks the person which tile, once for all ("without
  asking" stands on in that question, since every save would ask again).
- **One rule: every coming time of an event that has a reminder is in eumeter** (`core/Handover`, eu-common
  `FamilyCapture.ReminderSet.change`). An event every N days or weeks goes over as a repeat and never ends (after a
  day taken out or changed, from the day after it, the ones before as single times). Any other goes over as its times
  of the coming 366 days, or the next one when that is further away. There is no other limit.
- **What is known of an event's reminder is kept with it, in the tile (2026-12-30, after two readings found the rules
  wrong).** The tile's config has `events` beside `reminders`: for each event how it stood, a mark of the reminder as
  it was put there, the zone its times are written in, the last single time given, and whether the person removed or
  switched it off. It is synced with the reminders, so the phone and the computer read the same facts and neither has
  to ask the other. Each device keeps for itself only which events its own eucalendar handed (it may take back no
  others), when, and "Not now". An older eumeter reads the reminders as before and carries `events` along untouched.
- **A write that was lost is made again.** The tile is one value and the newer one wins whole, so what eucalendar put
  there can be undone by a tile the other device wrote without having heard of it. eucalendar's calendars are not
  synced, so nobody but the device the event is on knows better: at the next hand-over an event made or moved is put
  there again, and one that is gone taken away again (a device remembers an event it handed for a year after it is
  gone). What the person removed or switched off on the other device after the change stays so; it is noted with its
  time. (Only between two devices that have not been in touch is that time compared across their
  clocks: said within the minutes the clocks differ by, it can be taken for before the change, and the reminder is
  there again, or for after it, and it stays away; the event's page then says so.)
- **When it is handed.** The whole set, after every save, at every start and each time the window is looked at again,
  with no question on the screen (op `capture-set`); only something new that has no tile yet brings the question. On
  the phone eumeter also asks eucalendar for the set by itself (op `reminders-wanted`, answered to eumeter alone, no
  permission): after one of its reminders rang or was done, and when eumeter starts, at most once a day. On the
  computer nothing asks, so there the times are topped up only when eucalendar is opened: a list of single times
  ends after a year without it, a yearly event after its next time; the repeats go on.
- **Done, a tick and Later are about one time.** Done on a ring answers that ring. A tick in eumeter's list answers
  the ring that waits (one less than a day old, or nearer than the next time); with none waiting, the next time, which
  then does not ring. The event's other times stay, on every device, and Undo brings that one time back. Later adds
  one reminder at the later time beside the event's own, which goes on following its event; the
  later time stays where it was put, and goes with the event's own when the event is deleted (of
  an event with nothing else to come it is all there is: it stays, and rings that once). With nothing else to come
  the whole reminder is done, as any other. One that rang and is not done stays, overdue: it is never taken back.
- **What the person changed or removed in eumeter stays as they left it** until the event itself is changed. A changed
  copy stands for its event while it has a time to come; what is switched off stays off. What the person made
  themselves is never touched, and an event only the other device's eucalendar knows is left to it. A calendar that
  could not be read withdraws nothing.
- **Travel.** An event's times are written in the event's own zone and read as the moments they are, so a reminder
  comes at the same moment wherever a device stands, a computer left on at home included, and nothing has to be asked
  after a flight. The clock in its words is the event's; the notification says it on the device's own clock. A date
  and an event with no zone keep their clock time everywhere, as before. A repeat keeps its clock time too: a reminder
  set hours ahead of an event in the night the clocks change is an hour off that once. A moment that falls in the hour
  a clock shows twice (the night it goes back, where the device stands) is reminded of the second time it shows.
- **When eucalendar is uninstalled** its reminders stay in eumeter and ring; they are the person's to remove there.
- **"eumeter reminds you."** is said on an event's page only when eumeter answered that it does. Otherwise the page
  says it does not and has the button **Remind me in eumeter**, which also brings back what was deleted, switched off
  or refused. After "Not now" nothing is asked again until a reminder is set or changed, or the button is pressed.
- **An eumeter from before 2026-12-30** takes no quiet set: the button hands it the event's next time as one reminder,
  as in the release of 2026-12-27, and the page says that a later change does not follow it.
- **Without eumeter** (not installed, or not answering): one muted line where the reminder is set and shown, saying
  eucalendar does not remind by itself and eumeter does, and that nothing will ring. It is handed as soon as
  eucalendar sees eumeter again.
- **eutime alone cannot take it.** eutime has no door for another app's dated reminder: its family door offers
  triggers and switches, and Android's SET_ALARM (which it answers) carries a time of day and weekdays, not a date,
  and needs a permission in the caller. Nothing was built for it.
- Imported calendars and the phone's are reminded by where they came from, as before.

## 5. Screens

- **Month**: the glance's grid as a page. Each day shows a few of its events (dots only when the cell is small). Today
  is a lit disc; the chevrons, a sideways drag and "Today" move it. In a wide window the day is beside the month,
  otherwise under it.
- **Day**: the selected day's rows in order, "Add", and each row's time, place and calendar. On a phone it sits under
  the month with a bar between, as eumaps' list sits under its map (Jim, 2026-12-17: "should be able to move schedule
  down … see full calendar view since some people most days is blank"): drag the bar to size it, down to the day's name
  alone for the whole month, or tap it to fold and bring it back. Kept in the settings file (`dayShare`).
- **An event**: title, day, time (in the device's zone, with the event's own zone noted when it differs), repeat in
  words, place, note, its calendar and where that came from, its reminder. Own events have Edit and Delete; deleting
  a repeating one asks "This day" or "Every day". Everything is selectable.
- **Editor**: title, all day or start and end, place, note, repeat (none, daily, weekly with weekdays, monthly, yearly;
  every N; ends never, on a day, after N times), reminder, and which of your calendars. A repeat the editor cannot show
  (the 2nd Tuesday) is kept as it is unless another kind is picked.
- **Calendars**: the four sections of §1, each calendar with its dot and switch; tap one for its name, colour, order,
  export, update from a newer file, remove (asked first, with Undo). Import a calendar file; export everything.
- **Settings**: Look (theme, tones); The calendar (week start, "My day ends at" (§11), the reminder a new event
  begins with); With eumeter (the two switches); About (no internet, where the files are).

A calendar file opened with or shared to eucalendar from another app is read and put before the person on the
Calendars page; nothing is added unasked.

## 6. Not built

- **Subscribing to a calendar's web address** (the "secret address in iCal format" Google and Outlook give). It needs
  the internet permission. See the first question below.
- **Writing to the phone's calendars** (adding an event to a Google calendar from here). Read-only in v1.
- **Changing one occurrence** of a repeating event by itself. One day can be deleted; a change edits the whole event.
  (Files that carry a changed occurrence are read and shown correctly.)
- **VTIMEZONE** blocks are not written for own events: times carry an IANA zone name, which every current calendar
  reads. Imported files keep their own.
- Attendees, invitations, free/busy, tasks (VTODO is kept in the file, not shown).
- **Reminders joined one by one between devices.** The reminders tile is one row and the newer one wins whole: a
  reminder the person adds, or a tick, a removal or a switch, on a computer that is offline is lost, with nothing said,
  when the phone writes the same tile afterwards (a ring is enough). Older than the hand-over, but a tile with events
  is written more often. An event's times are put right at the next hand-over; what the person said of them in the
  tile that lost is not, nor is a reminder of their own. It needs a merge by reminder in eusync's own rules: a piece
  of work of its own.
- Dragging a block to move it or change its length (§12); search; a home-screen widget; eusafe backup and eusync carrying of eucalendar's folder.
- Registering the app's icon with eumeter's and euhome's family icon lists (waits for the mark).

## 7. The mark: K2 (Jim, 2026-12-09)

Eight candidates, K1 to K8, built from the family's parts (the dial's dots, LogoOrange to LogoAmber on `#0D0A08`):
`eucalendar/art/mark-candidates.png` (the sheet, beside the family), `mark-K1.xml` … `mark-K8.xml`, 512 px PNGs, and
`candidates.py`, which draws them. **K2 is the mark** ("k2 is best mark yes"): the launcher icon, and the desktop icon
laid from it by `scripts/family_icons.py lay eucalendar`, which now lists it. No other app's icon was touched.

Decided the same day: **no internet of its own and no alarms of its own** ("dont think we need eucalendar to have its
own internet or alarms, it coordinates with other apps"). So no subscribing by web address, and no exact-alarm
permission; what rings is eumeter's and eutime's.

## 8. Checked, and not

- Run: the core's 56 unit tests (reader and writer round trips, zones, every repeat kind, exceptions, re-import,
  rows, the glance's days, a reminder's words; 60 until the notification's planning went, 2026-12-14); eu-common's tests with `FamilyCalendar`'s; ui-core's tests.
- Only compiled: every screen, the phone shell, the desktop shell, both eumeter hosts of the glance.
- Not done at all: running on a phone or emulator, opening the desktop window, a real exported file from Google or
  Outlook (the test files are made up, written in those services' styles).

Read-through of 2026-12-13 (core tests, nothing seen on a device):

- **A calendar file that cannot be read is never written over.** It read as an empty calendar, so the next
  event saved replaced the file. Now it is marked unreadable (`IcalFile.unreadable`), shown empty with one line
  saying where its file is, `Shelf.write` refuses, and removing the calendar sets the file aside
  (`cal/<id>.ics.unreadable`) instead of deleting it. An index that cannot be read is copied to
  `calendars.json.unreadable` before the next save writes it anew.
- **A reminder more than 62 days ahead** and **the computer waking** were two fixes to eucalendar's own notification.
  That notification was removed on 2026-12-14 (§4, Reminders), and both went with it.

**The phone's movement and edges (2026-12-17; Jim: "no animations on swipes and just jerky transitions and the view
going edge to edge").** The month, the week and the day follow the finger and settle (eu-look `EuEndlessPager`); a page
opened slides in and back out (`EuPageMotion`); touching the month's name opens a small sheet to jump to any month and
year; every screen keeps clear of the status bar and the phone's buttons. Driven and looked at without a phone by
`eucalendar-desktop` `SwipeTest`; not seen on a phone.

## 9. For Jim

1. **Web subscription.** A calendar's private web address, fetched every few hours, is the only way a Google or
   Outlook calendar stays current on a computer without exporting by hand. It means INTERNET for eucalendar (never for
   eumeter). Wanted? On the phone the "On this phone" section already gives a live view without it.
2. **The mark**: pick from K1 to K8, or ask for another round.
3. **"Show my events in eumeter's calendar" is on by default** (an installed eucalendar shows in eumeter's dropdown at
   once). Off by default instead?
4. **Re-import keeps what the new file lacks** (an export of "this year" does not delete last year) and says how many
   were kept. Should an event removed at the service disappear here instead?
5. **Week start** is eucalendar's own setting; eumeter's is in its record. Tie them (eucalendar follows eumeter when it
   is there)?
6. (Answered 2026-12-14: eucalendar's own notification is removed; the question of exact alarms went with it.)
7. eucalendar reads eumeter's `clock-list` (see §4). Fine, or should that be a switch in eumeter?

## 10. Getting about (2026-12-20)

Jim: "tapping an appointment or reminder from calendar then back button, is horribly unintuitive". An event of any
calendar, and eumeter's alarms and reminders, open in one tap on a page of their own; Back returns to the same day. From
there "Edit in eumeter" and "Data in eumeter" go on, and Back comes back step by step. What eumeter lends is read again on
the way back. A reminder for one day only stands on the day it will ring, not on the first day of the weeks shown.

## 11. The calendar's day is the person's day (2026-12-21)

Jim, 2026-12-21: "eucalendar should use user-set days for where to show things. this is part of the appeal. a 1am
flight is really kind of part of the day before, can be misleading. 'saturday night' goes until 4am sunday by the
average persons manner of speech. where/how things are shown should reflect this in calendars."

**The rule is the family's one rule**, eu-common `FamilyDay` (2026-11-22: "follow eumeter custom times, default
4:00-4:00, whenever possible"): a day is named after the date it starts on, and a clock time before the day's end
belongs to the date before. eucalendar had been the exception (its settings said so in a note). It is not any more.

**Which time.**

- **With eumeter on the device: eumeter's "Day change time"**, the record's own setting (04:00 unless changed). One
  setting, changed in eumeter. eucalendar asks eumeter's `context` word (phone: the seam, `Phone.kt eumeterDayChange`;
  computer: eumeter's socket, else the `context.json` it writes for the family) at start, whenever its window comes
  back, and on the phone each time eumeter asks for the days. What it heard is kept in `calendars.json`
  (`eumeterDay`), so the days stand the same with no screen open and while eumeter is not running.
- **Alone: eucalendar's own "My day ends at"** (`dayEnd`), set with the family's time dial. **Midnight until the
  person chooses**, so nobody's calendar changes unasked. Nothing asks about it: it is a setting (until 2026-12-28 the day's
  pane asked "Up after midnight?" once; nobody had asked for that, and it is gone).
- eumeter removed from the device: its last word becomes eucalendar's own setting, so nothing moves.
- Settings › The calendar › **My day ends at**: one wording. In the day's pane a day that ends after midnight says
  "Ends Sun 04:00" under its name; a press there opens the setting.

**Where it is applied** (`core/Recurrence.kt Occurrences.one`, `core/Agenda.kt`, `Phone.kt PhoneCalendars.rows`):
every timed row's days, from every layer: own and imported calendars, the phone's calendars, eumeter's alarms and
reminders; the month's cells, the day's list and its order, "Today" (the lit day, the "Today" button, the day the
app opens on), a link's day, and the days lent to eumeter's glance. An event that crosses the person's day boundary
is split there ("from 20:00" / "until 10:00"), not at midnight; one that ends as the day ends does not touch the next.
Days are cut on the wall clock, so the two nights a year the clocks move are 23 and 25 hours long with no gap and no
overlap. **All-day events are dates and do not move.**

**What is written never changes.** No file is touched by the setting: DTSTART, UID and RRULE stay as they were (a
weekly "Saturday night" event at 00:30 is every Sunday 00:30 in the file and sits on Saturdays here). A reminder
handed to eumeter is for the real moment.

**The real clock is always said** (the risk is a missed flight). A time on another calendar date than the day it is
shown under is never written bare: it carries that date's short weekday (`FamilyCalendar.dayMark`, one wording here
and in eumeter's glance).

| Where | A 01:00–03:10 Sunday flight, day ending 04:00 |
|---|---|
| Day list, under "Saturday 2026/12/26 · Ends Sun 04:00" | `Sun 01:00 – 03:10` (a moment: `Sun 01:00`; a party: `22:00 – Sun 03:00`; a long night: `from Sun 01:00`) |
| Month cell of the 26th | its dot is a ring, not a disc; in a wide cell `Sun` stands before the title |
| The event's page | `Sunday 2026/12/27`, `01:00 – 03:10`, then "Shown under Saturday 2026/12/26: your day ends at 04:00." |
| The editor | the fields hold Sunday's date; under them "This is Sunday 2026/12/27 at 01:00 on the clock, and is written so. It is shown in Saturday's night, because your day ends at 04:00." |
| eumeter's glance, under the 26th | `Sun 01:00–03:10  Flight to Lisbon` |
| "Delete only … ?" of a repeating one | names the real date |

**Adding to a late hour.** A new event is added to the person's day looked at: a start time before the day's end
takes the next calendar date (01:00 added on Saturday is written Sunday 01:00), the date field shows that date, and
the line above says so before saving. Once the person picks a date by hand, the date is theirs and no longer follows.

**eumeter's side.** `FamilyCalendar.Row` gained `startOn` / `endOn` (the real date, only when it is not the day
the row stands under) and `span` writes the weekday from them; an eumeter built before this shows the bare time, so
the two go out together. ui-core `CalendarGlance` lights the person's today (`dayLabelOf` with the record's day
change) where it lit the clock's date: at 01:00 both apps now light the same day.

**Checked.** Core: `PersonDayTest` (12 tests: the late night and its words, midnight unchanged, the split, all-day,
the weekly repeat and its file, both clock-change nights and a year of days meeting, zones and floating times,
eumeter's rows and window, the glance over the seam, a new event's date, today, the setting kept). Screens, drawn
off screen with a stand-in for eumeter: `PersonDayScenesTest` (with eumeter and alone; month, day, the event's page,
the editor, at a phone's size and a window's; eumeter changing its time; eumeter leaving). eu-common:
`FamilyCalendarTest`.

**Not tried.** Nothing of this was run on a phone or seen in a real window: not the seam's `context` ask from
eucalendar's provider while eumeter asks for the days, not a real eumeter desktop's socket and `context.json`, not
the dial. The clock's hiding (eumeter's "Hide the clock") covers the marked times as it covers the bare ones.

**For Jim.**

8. With eumeter installed the day's end can only be changed in eumeter (one setting). Should eucalendar's own
   settings also be able to change eumeter's "Day change time" from here? Recommended: no, show it and say where it
   is set, as now; a second place to set a record-wide setting is a second place to get it wrong.
9. In a narrow month cell (a phone) a late-night row is told from the date's own only by its ring-shaped dot; the
   weekday is written in wide cells. Enough, or a clearer mark on phones? Recommended: keep; the day's list under
   the month always says "Sun 01:00".
10. eumeter's glance now lights the person's today (before the day change it is still yesterday's date). Right for
    eumeter's own greeting calendar too? Recommended: yes, it is what the rest of eumeter already does.
11. (Gone 2026-12-28 with the prompt it was about: alone, the day view says nothing about the day's end; Settings has it.)
12. (Built the same day: §12.)

## 12. The week and the day as columns of hours (2026-12-21/22)

The lead's call within Jim's words of §11 ("where/how things are shown should reflect this"): a week page and a day
page, each day a column that runs **from the person's day start to the next** (04:00 to 04:00 when the day ends at
04:00), so a late night is one unbroken block under the evening it belongs to.

- **Three views, one control.** Month (the month with the day's list, as it was), Week, Day: eu-look `EuViewPick`, three
  glyphs in one pill, the chosen one lit, in that order (the widest first, never by name). In a bar 720 dp wide or more
  it stands in the top bar; in a narrower one (a phone) it is the gear's first row. The view is kept (`view` in
  `calendars.json`). The bar's arrows step by what is shown (a month, a week, a day), a sideways drag turns the page
  (`EuEndlessPager`), "Today" comes back, and a press on a day's name in the week looks at that day alone.
- **Real elapsed time** (`core/Hours.kt`): an hour of the column is an hour that passes, 44 dp. So the night the
  clocks go forward is a column of 23 hours with no 02:00, and the night they go back one of 25 with 02:00 twice. In
  the day page its head says so ("25 hours long: the clocks go back."); in the week, a column whose hours are not the
  scale's writes its own over its lines.
- **The scale is the real clock** (… 22, 23, **00**, 01, 02, 03), and **where the clock's date turns is said on the
  line itself**: a stronger line at 00:00 with a small mark on it, "Sun 27", over everything in the column, in every
  column. A block's own words are the day list's ("Sun 01:00 – 03:10"), shown where the block is wide and tall enough
  to read them; a slim block (a phone's week) shows what fits of its title on one line, and opens its page on a press.
- **All day on top**: each day's all-day rows, and the timed ones that fill the whole day, in a strip over the
  columns (two, then "+n").
- **Overlapping rows side by side**: rows that touch form a group, each takes the first free lane, all of a group
  are as wide as the group needs. A thing with no length (a reminder, an alarm of eumeter's) is given half an hour of
  room. A row that began before the day or goes on after it runs to the column's edge.
- **eumeter's alarms and reminders** stand in the columns as in the other views, quieter, and open their own page.
- **A press on an empty half hour adds an event there**, written on the date the clock has at that hour: 02:30
  pressed in Saturday's column opens the editor on Sunday 02:30, with its line ("This is Sunday … on the clock, and
  is written so. It is shown in Saturday's night …") before Save.
- **It opens on the morning** (07:00), or an hour and a half before now when today is on show; the small hours are a
  scroll away. Now is a line across today's column (not while eumeter hides the clock).
- **Not built: dragging a block to move it or resize it.** Done properly it needs a hold to pick up (so the
  column still scrolls and the page still turns under a finger), snapping to the quarter hour, the real date said
  while it moves, the choice "this day or every day" for a repeat, and Undo. Left out rather than done by halves.

**The editor's date follows its time** is now a plain thing of its own (`core EditWhen`: `fresh`, `withStartTime`,
`withStartDate`, `shownUnder`), which the editor calls and `HoursTest` drives step by step: added on Saturday at
22:00, moved to 01:00 (Sunday, the end with it), to 04:00 (Saturday again), a date picked by hand (it no longer
follows), an existing event (never moves), all day (nothing to follow).

**Checked.** `HoursTest` (9 tests: the scale and its date turn, both clock-change nights, the late night as one
block, lanes, moments and cuts and the strip, a press's half hour and date, the week's days, the editor's date).
`PersonDayScenesTest` draws the week and the day at a phone's size and a window's, the week the clocks go forward
and the day they go back, and presses an empty half hour of Saturday's small hours and Save: the event written is
Sunday 02:30 and stands in Saturday's column. The pictures were looked at; two faults they showed were put right
(titles broken letter by letter in a phone's slim blocks; a clock-change column's own hours hidden under a block).

**Not tried.** A phone, an emulator, a real window. The time dial itself was not pressed in a test (the function
under it is driven). The scenes run in this computer's zone; the clock-change pictures show a change only where the
zone has one. A finger's scroll against the page's sideways drag was not felt on glass.

**For Jim.**

13. On a phone the view control is in the gear (the bar has no room beside the month's name and the arrows). Move
    the two month arrows into the gear on a phone instead, so the three glyphs can stand in the bar? Recommended:
    keep as built until it is felt on the phone; a sideways drag already turns the page there.
14. Dragging a block to move or resize it: wanted? Recommended: yes, later, as its own piece with the hold, the
    snapping, the repeat's question and Undo named above.
15. In a phone's week a slim block shows only the start of its title, and its times on its page. Enough?
    Recommended: yes; the day page is one press on the day's name away.

