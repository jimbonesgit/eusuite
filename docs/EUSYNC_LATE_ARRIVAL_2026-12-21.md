# eusync: a change that was an hour late on the phone (2026-12-21)

Jim, 2026-12-21 about 19:40: entries made on the computer (a text entry
metric and some numeric accumulates, "seemed general") were not on the phone
more than an hour later, "with both doing quick syncs regularly". No Full check
was pressed. Quick sync pressed by hand on the phone brought them, and it took
two presses.

This note says what each kind of run does, every way a change can wait, which
ways fit what is known, what was changed, and what to look at on the phone.
**The cause is not proven.** No phone was connected and the phone keeps the
only record of its own runs. What follows ranks the ways; the phone's history
(last section) settles it.

**Since 2026-12-22 it is explained** (the section "Answered" near the end):
Jim confirmed that the phone's battery was low that evening, and the timed
look then asked for a battery that is not low.

## What is known

From the computer's own history (`~/.config/eusync/sync-log.json`; times,
counts and file names only were read, never the record):

- The computer uploaded promptly: its journal went up at 18:06:17, 18:06:28,
  18:11:40 and 18:36:20, each run about 9 s. So from 18:36:20 at the latest
  everything was in the folder.
- The phone's journal last arrived on the computer at 17:32. From then until
  at least 19:40 the phone sent nothing. Earlier that day it had sent about
  every 15 minutes (14:15, 14:45, 15:00, 15:15, 15:31), with gaps of 46 and 59
  minutes later in the afternoon (15:31 to 16:17, 16:17 to 17:16).
- The computer's eusync was the build of 2026-12-19 (started 18:24 that day and
  not restarted). The phone's was newer (through euinstaller, 2026-12-20): it
  carries eusafe's vault with every run and has the books' pass.

## What each run on the phone does

All of them end in the same exchange (`RoomSync.syncLocked`, then
`MirrorSync.pullRecentChanges`):

| Run | Started by | Sends | Looks in the folder |
|---|---|---|---|
| Timed pass | WorkManager, every 15 min, needs network and a battery that is not low | asks eumeter to write what it has, waits 3 s, sends this phone's journals | yes |
| eumeter's ask | eumeter on open, on close, after a capture or a note, every 3 min in front; starts 12 s later, not expedited | the journal eumeter named | yes |
| Quick sync by hand | the button in eusync, or eumeter's home arrow; expedited, starts now | this phone's journals | yes |
| Full check | the button; expedited | quick exchange first, then every file compared | yes, everything |
| Six-hourly pass | WorkManager | as the timed pass, or the nightly walk when one is due | yes |

**No quick run only sends, and none decides from a cheap check whether to
look.** This was weighed first. Every quick run lists the folder's top level
and its `journal/` folder (and each room's), and compares every other device's
journal there with the one it holds, by Drive's checksum of the file. "nothing
had changed here or in the folder" is said after that listing, not instead of
it. There is no changes token, no remembered listing, no time comparison, no
clock involved. The computer appending to its journal changes the file's
checksum in the listing; a new segment is a new name in it. The one run that
sends a named file and does not look (a named file without `quick`) is never
asked for by eumeter today. The full pass's own skip ("nothing changed, do not
walk") also lists `journal/` with checksums before it skips.

So a run that started, reached the folder and said "nothing had changed" had
really compared the journals, with two exceptions that were real faults
(below, C).

## Every way a change can wait on the phone

**A. No run happens.** Nothing in eusync runs between runs, so nothing notices.
1. Android holds the timed pass back: Doze while the phone lies still, battery
   saver, a low battery (the timed pass asks for "battery not low"), and the
   allowance of background time Android gives an app that is not charging
   (about ten minutes of jobs in two hours for an app in its "working set",
   less for one opened rarely; an app set to Unrestricted battery has no such
   limit). eumeter's own asks are ordinary jobs too and fall under the same
   allowance. A press is expedited and does not.
2. The eusync screen is up: the timed pass steps aside, eumeter's asks hold up
   to 8 minutes (deliberate: opening is looking).
3. Paused, signed out, no usable network: each is said in the history.

**B. A run is going and holds the one sync lock.** The timed pass that finds a
run going steps aside until its next turn; eumeter's ask and a press wait
behind it.
4. **The books' pass (new on the phone since 2026-12-20).** While any piece of
   a library waited to cross, every run that came for the record went on to
   carry books for up to three minutes (one piece is 500 KB, a library is
   hundreds or thousands), holding the lock. That is three minutes in every
   fifteen, on every timed pass, every ask of eumeter's and every press, for
   as long as the library takes: hours to days. A timed pass that met it was
   skipped. A press queued behind it. And the minutes counted against the
   allowance in A1: about 40 s of jobs an hour became 12 minutes or more, which
   is past what Android allows an app off the charger, after which it holds
   every job back, the record's passes included. **A real fault, fixed.**
5. A long walk or a large upload on a slow link (the 33 MB run at 16:18 was the
   computer's).

**C. A run looks and does not take.** Both were silent, both **real faults,
fixed**:
6. The journal had moved in the folder and its download failed (a timeout, a
   server error). The pull passed over it without a word and the run read
   "nothing had changed here or in the folder".
7. The folder could not be listed for other devices' changes while this
   phone's own journal went up fine: the run was recorded as a quiet success.
   The same for a room's journal folder that could not be listed.
8. The other device's journal differs here from what was agreed (it should
   not on a phone): left for the full check, and not counted anywhere. Now
   named.

**D. eusync takes it and eumeter does not read it.** eusync puts the lines in
the folder; eumeter reads them when eusync's report says "pulled".
9. That report was sent once, by the run that brought the lines. If it found
   eumeter frozen in the background, or eumeter's read was cut short, nothing
   said it again: every later run found the folder in step and reported
   "pulled 0", and the lines waited for eumeter's own pass, which opening and
   closing start at most once an hour. **A real fault, fixed.**
10. Opening eumeter after an hour starts its hourly full pass 4 s after asking
    eusync to look, but eusync's run for that ask starts 12 s later. The full
    pass therefore begins before the lines arrive and the read of them queues
    behind it (a minute or more on a large record). Not changed here (it is in
    eumeter's `MainActivity`); listed for Jim below.

**E. The lane is wedged** (the faults of 2026-09-24 and 2026-10-12): checked
again, no run returns `Result.retry()`, a waiting run blocks only automatic
asks, a press replaces what waits. Not found.

**F. The two builds disagree** (older computer, newer phone): the record's
journals, their names and the folder's layout are unchanged between them; the
vault and books live under `eusuite/`, which the record's pull never lists.
Not a cause.

## The two questions

**Why did the phone's automatic runs not take it for over an hour?** Every
automatic run that reaches the folder looks, so one of three things happened,
in the order I think likely:

1. *They did not run, or ran late* (A1 with B4). This is the only reading the
   computer's history supports directly: the phone sent nothing at all from
   17:32 to past 19:40, and a phone whose timed passes run sends something on
   most of them. The books' pass is the change of the day before that makes
   this likely where it had been working well: it multiplied the phone's
   background time. Whether a library was crossing that evening is not known
   here.
2. *They ran, took the lines, and eumeter did not read them* (D9). Fits "more
   than an hour" exactly (eumeter's own pass is hourly), and fits quick syncs
   not helping.
3. *They ran and the fetch failed silently* (C6, C7). Possible on a poor
   connection, unlikely for a whole hour.

**Why did the first press not bring it and the second did?** Two readings:

- The first press did take it. eusync brought the lines into the folder and
  told eumeter, and eumeter's read is a separate step that takes from a few
  seconds to a minute or more (D10 when the app had just been opened after an
  hour). The second press found nothing new and coincided with the read
  finishing. The phone's history shows this as "1 down" on the first press and
  "nothing had changed" on the second.
- The first press waited behind a run holding the lock (B4: up to three
  minutes of books) or its fetch failed silently (C6), and the second ran
  after it. The history shows "nothing had changed" or nothing for the first
  and "1 down" for the second.

I cannot tell these apart from here. With what was built today the phone can.

## What was changed

In `eusync-core`, `eusync`, `eusync-desktop`, and one small addition in
eumeter (`BackupRunner`). No merge rule was touched, nothing is re-sent, no
quick run lists more than it did.

- **A run says what it saw and did not take** (`MirrorSync.Result.untaken`,
  `lookFailed`, `retrySoon`, `tookAll`). A download that failed, a folder that
  could not be listed, a file that moved on both sides: named in the result,
  in the history's words ("1 in the folder not taken yet", "could not look in
  the folder for other devices' changes, trying again soon"), never "nothing
  had changed". Phone: such a run queues a catch-up (1, 2, 4, 8, then 15
  minutes, waits for the network). Computer: one more look after 1, 2 and 4
  minutes.
- **The rule, tested** (`LateArrivalTest`): after any look that says it took
  all, every other device's journal that was in the folder is here, byte for
  byte, over 60 rounds of appends, rolled segments, a second device and
  failing fetches; a look that did not take all names every file it left.
- **Books never hold the record up.** A run that came for the record gives
  books 10 s (places and highlights go first). A library that is still
  crossing has a lane of its own on the phone (`EusyncWorker.booksSoon`):
  three minutes at a time with 30 s between on the charger, two minutes an
  hour off it. Every books pass gives way before each piece as soon as
  anything else asks (`RoomSync.giveWay`), and a timed pass that meets one
  waits that moment instead of stepping aside. On the computer a hand-asked
  quick sync gives books 10 s and the timed pass gives way the same. Full
  check keeps its long turn (20 minutes): it is the person asking for
  everything.
- **What eusync brings is owed to eumeter until eumeter says it read it**
  (`EusyncStore.owe`). Every report repeats the count; eumeter answers when a
  run of its own that began afterwards ended well (`BackupRunner`). An eumeter
  that never answers is told on three runs and then left alone.
- **Three times instead of one.** Under each record and room, phone and
  computer: "Looked in the folder 4 min ago · took something 2 h ago · sent
  something just now" (`SyncNote.stampsLine`).
- **Every run, one plain line** (`RunLog`, phone: Sync history, Every run;
  copy or Send). Kind of run, whether it looked, what it took and sent (file
  names and counts only), how long, and also what the history cannot show: a
  timed pass that came late and by how many minutes, a run that stepped aside
  and for what, an ask that was not queued because one was waiting, a run
  Android stopped and the reason it gave. The computer writes the same line
  per run into `~/.config/eusync/eusync.log`.

## Not done, and not tried

- **Nothing here ran on a phone.** The unit tests cover the engine
  (`eusync-core`); the phone's worker, lanes and the books' lane compile and
  were read through, no more.
- Android's allowance figures are from its documentation, not measured on this
  phone. The books' lane timings (two minutes an hour off the charger) are a
  first setting.
- D10 (eumeter's hourly pass starting before eusync's look lands) was unchanged
  in the first round; it is changed in the second, below.
- The quick pull still stops looking at rooms after 48 listings; rooms past
  that wait for the nightly walk, as before.
- The computer's eusync must be restarted to run any of this (it was still the
  build of 2026-12-19).

## Second round: what the phone showed (Jim, 2026-12-21)

Jim, 2026-12-21: in Sync history under "your eumeter record" there is nothing
from 18:00 until 19:39, when it says "1 down", and that is when the entries
arrived. No eubooks rows at all. Battery for eusync is already Unrestricted.

That rules out two of the ways above: a library crossing (B4) and Android's
battery restriction (A1). It leaves the question the history was supposed to
answer: did the timed passes not run for about 100 minutes, or did they run and
write nothing a person sees?

### Proven from the code: the history could not tell the two apart

- A run that finds nothing does write to the history (`EusyncStore.addSyncEvent`),
  but consecutive quiet runs of one record with the same words fold into ONE row
  (a count and the time of the last one), and the list showed only the time of
  the FIRST. Seven quiet passes between 17:45 and 19:30 read as one row dated
  17:45, which looks exactly like "nothing from 18:00".
- A quiet row that said something else was shown as "nothing had changed here
  or in the folder": the row's words were thrown away and rebuilt from its
  counts (`displayNote`). The row a run writes when it is waiting for the network
  ("waiting for the network, nothing carried") was therefore never readable in
  the list.

So "nothing from 18:00 to 19:39" fits passes that ran and saw nothing, passes
that ran and were waiting for the network, and passes that did not run. Which
it was on that evening is NOT known and cannot be recovered from that phone's
history as it was written.

### Chased: a look that does not show what the computer sent

Read through `DriveRest.listChildren` and the pull:

- The query is `'<folder id>' in parents and trashed=false`, by folder id,
  ordered by creation time, 1000 a page and every page followed
  (`nextPageToken`). No page is dropped, no name search is used.
- No HTTP response cache is installed and none of our own: every look is a
  fresh request. No changes token, no clock, no cheap check gates the look.
- A journal counts as changed when its md5 in the listing differs from the
  agreement kept from the last exchange. The agreement is only written after
  the lines are taken.

What the code cannot rule out: a listing is a search over the folder, and a
search may answer from an index that has not yet caught up with an upload a
moment old, giving the journal's OLD md5. One stale listing is one late pass;
six in a row over an hour would be unusual and is a guess, not a finding. It is
closed all the same, because it is cheap: when the listing says another
device's live journal is unchanged, the look now asks that file itself by its
id (`Endpoint.sigNow`, Drive: a get, not a search), at most four files a look
(`MirrorSync.SIG_NOW_MAX`), and believes the file. When they differ, the run
line says "THE FOLDER'S LISTING WAS BEHIND for ..." so the next time it is
seen, not guessed. Test: `a listing that is behind the file does not hide what
the computer sent`.

### If the passes did not run

With battery Unrestricted, what can still keep the 15-minute pass from running:

1. **A low battery.** The timed passes are asked for with "battery not low"
   (`NET_IDLE`), and Unrestricted does not lift a constraint the app set itself.
   Below about 15 to 20 per cent and not charging, no timed pass runs. This is
   the one cause left that needs no fault anywhere. Whether the phone was low
   that evening only Jim knows.
2. **No usable network, as Android judges it** (the same constraint), or the
   run's own check (`Net.problem`): the run ends with a quiet "waiting" row,
   which the list hid (above), and a catch-up follows when the network is back.
3. **The eusync screen up**: a timed pass steps aside while it is.
4. Android's own batching while the phone lies still (Doze): Unrestricted
   exempts the app from it, so this should not apply.

The schedule itself was read again: both timed lanes are re-asserted when the
app opens and on every word from eumeter, with UPDATE; no run
returns retry; nothing cancels the timed lanes.

### What is new in the second round

- **A self-check for an overdue look** (`EusyncWorker.lookOverdueMs`). The timed
  pass is Android's to run; when Android does not run it nothing in eusync is
  awake to notice. Now every word from eumeter (a change, its acknowledgement
  after reading) asks whether the record's last look is older than 35 minutes
  (twice the period and a little), and if so a quick sync starts at once,
  expedited, without the 12 s grace. Not when paused. The run line says "starts
  now: the last look in the folder was N min ago".
- **The history shows the gap itself.** A run that begins more than 35 minutes
  after the record's last look writes a quiet row first: "no look in the folder
  for 1 h 52 min before this one" (`SyncNote.gapNote`). It is in the ordinary
  list, not only in Every run.
- **A folded row shows its span**: "18:02 to 19:31 (x7)" instead of the first
  time alone, on the phone and on the computer.
- **A quiet row keeps its words** (`SyncNote.shown`): "waiting for the network"
  is readable in the list. Test: `a history row keeps the words that say more
  than its counts`.
- **A late timed pass says what could have held it**: the LATE line in Every run
  now carries the battery level, whether it was charging, and whether the
  battery setting is Unrestricted.
- **eusync says when it is not Unrestricted**, on the record card, with a button
  to Android's page for eusync (the plain application details page; no new
  permission, and not the system's "ignore battery optimisations" request).
  Shown only when it applies.
- **eumeter waits for eusync's look before its hourly pass at open (D10).** It
  asks eusync, waits until eusync's report is newer than the ask (up to 45 s,
  when eusync is absent it goes on after that), then reads. What eusync just
  brought is read in the same pass instead of an hour later.

### Not tried, second round

- Nothing ran on a phone: the self-check, the gap row, the battery line, the
  wait at open and the listing check on real Drive are compiled and read
  through; the engine parts are unit-tested against a made-up folder.
- Whether Drive's listing ever is behind the file was not measured (no request
  is made to a public service from tests).
- The gap row is the phone's; the computer has the span and the kept words but
  no gap row.

## Answered: the battery was low (Jim, 2026-12-22)

Jim, 2026-12-22: the phone's battery was low on 2026-12-21 between 18:00 and
19:39.

That is the first cause under "If the passes did not run", the one that needs
no fault anywhere. The timed pass was asked for with "battery not low", a
condition eusync set itself, and Unrestricted does not lift it. With the
battery low and the phone off the charger, Android started no 15-minute look
at all. What the computer had sent between 18:06 and 18:36 waited in the
folder until the press at 19:39. It fits everything that is known: nothing
from the phone reached the computer after 17:32, the phone's history has no
row from 18:00, and the row at 19:39 says "1 down".

The condition is gone from the 15-minute look since the same evening (commit
75f919be, "the look every 15 minutes does not wait for a charged battery"):
that look is two small requests and now needs the network only. The six-hourly
pass and the books' lane still wait for a battery that is not low.

What this is and is not: it is Jim's word on the battery, joined to what the
code did. Nothing was measured on the phone, because the build it had could
not show a pass that did not run. The builds since can (the gap row, and the
LATE line with the battery level). The other faults found on the way were real
and stay fixed; none of them is needed to explain that evening.

## What to look at on the phone now

1. **eusync, the gear, Sync history**, under "your eumeter record": the rows
   between 18:00 and 19:45 on 2026/12/21. A row that folds quiet runs shows its
   first and last time and a count.
   - No rows, or one row an hour apart: the passes did not run (A).
   - A row "1 down" between 18:06 and 19:30: eusync took it in time and eumeter
     did not read it (D).
   - Rows "nothing had changed" all through, then "1 down" at the press: a
     look that failed silently (C), or the first press reading above.
   - Rows under "family apps" saying "eubooks: part of your books carried; the
     next run carries on": a library was crossing (B4).
2. **Android Settings, Apps, eusync, Battery**: Unrestricted, Optimised or
   Restricted. Under Optimised, A1 applies.
3. **eumeter, Settings, Backup**: the last report line and its time.
4. After the phone has the new build: **Sync history, Every run, Send**. That
   list is the thing to send the next time anything is late.
5. After the new build, in the ordinary list: a row "no look in the folder for
   ... before this one" names a gap by itself, and a folded row shows from when
   to when. In Every run, a line with LATE carries the battery level; a line
   with "THE FOLDER'S LISTING WAS BEHIND" means the listing check caught what it
   was added for.
