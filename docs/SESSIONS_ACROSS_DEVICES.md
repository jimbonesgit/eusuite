# Sessions across devices (2026-11-20)

Jim, 2026-11-20: "a running session on phone should be shown on desktop as
running, and sessions are acute timespan so sync might not catch a note up,
right that fast at least, and it should be workable … just better awareness
that time is going in both sessions … and so should provide nice tools
accordingly for hassle-free work on both."

Built on the phone (`:app`) and the desktop (`:desktop`), with the rules in
`:ui-core` and `:core-sync` so both read them the same way. Not yet run on
hardware.

## 1. One session, every device

A session is one row in its room's record (`roomSessions`). Every device
that has the row shows it as running, with its clock counted from the row's
start. Any device may pause, resume, end or discard it. The row is
last-write-wins like every row, with one exception:

- **An end is sticky** (`core-sync SessionEnd`). Ended on the desktop at
  10:00, paused on the phone at 10:01 before the end arrived: plain LWW would
  let the phone's newer row win and the session would run again. Nothing in
  the app can un-end a session, so whichever device holds both versions
  keeps the end and writes it again with a fresh stamp, and that write
  travels. Phone: `SyncIngestUseCase` (the session update path). Desktop:
  `DesktopStore.keepSessionEnds()` after every load.
- Pause and resume on the phone now push at once (`quickPush`), like end
  and discard already did. The desktop's every write already pokes eusync.

**What was wrong before.** Since full physical separation, a room's sessions
live only in the room's folder. The desktop's room doors read the main
record, so a session started on the phone showed nowhere on the desktop
until you went into the room. The doors now read every room folder's
sessions (`SessionsHere.runningByRoom`: the room's data.json and journals,
newest version of each row, re-read only when a file has changed, in the
background every 15 s).

### What each device follows

What stays per device is **following** a session:
- the Home key going into its room (phone);
- its house rules holding notifications (both; the desktop now holds them
  with no room open too, like the phone's "hold until session ends").

A device follows the sessions **it started** and the ones it **joined**.
That list is kept on the device (phone: `OwnSessions`, SharedPreferences
`rooms-local/followed-sessions`; desktop: `Prefs.followedSessions`), never
in the record. It cannot come from the row: the row's `writerId` is the
device that touched it last, so pausing on the desktop would otherwise have
moved the phone's Home. The first run of this build seeds the list from the
old rule (running sessions this device wrote last), so a session already
running keeps behaving as it did.

### How it shows

| The session is | Banner says | Offers |
|---|---|---|
| followed here | `session active · 0:12:03` (as before) | — |
| the person's, on another device | `session active · 0:12:03 · on Pixel` | **Join on this phone / computer** |
| another person's (shared room) | `session active · 0:12:03 · Anna's` | nothing; it never drives this device |

The device name comes from the writers registry (eusync's device names); if
it is not known, "on another device". The phone's home strip says the same
("Lab · session active on Desktop — tap to return"). The rule is
`ui-core SessionsAcross.whose`: followed means here; a writer whose user is
someone else means theirs; an unknown writer is the person's own in a
personal room and someone else's in a shared one.

## 2. Awareness of the gap

While a session runs elsewhere and this device's last sync is more than
2 minutes old, the banner adds a quiet line: **"Last synced 3 min ago · Sync
now"**. Sync now is the room's existing quick sync (phone: the `SYNC_NOW`
broadcast with `room_name`; desktop: `EusyncCall.requestRoomSync`). The time
is eusync's last carry of that room, else of the personal record. When
eusync has never carried anything, nothing is shown: using eumeter on one
device only is normal, and the app never suggests eusync.

## 3. Notes during a session on a second device

On opening a note, the editor asks once, as a quiet strip above the page
(never a dialog; the editor works underneath), **only when** a session of
the person's is running on another device **and** that device has written
this note since the session started (`ui-core NoteElsewhere.decide`). Every
other note just opens. Edits by other people (shared rooms) are ordinary
co-editing and do not trigger it. Once answered for a note, it is not asked
again for that session.

> Also open in a session on Pixel (written 3 min ago) · last synced 5 min ago
> **Sync first** · **Write here, merge later** · **New page, joined to it**

- **Sync first**: a quick exchange. A clean editor takes what arrives; text
  already typed is never replaced, because the three-way merge folds the
  arrival in (the existing machinery). The strip leaves once something
  arrives, or after a minute.
- **Write here, merge later**: the editor as it is. When the other device's
  version arrives, the existing three-way merge combines it, or offers it
  for review if both changed the same lines.
- **New page, joined to it**: a new note beside the original, filed in the
  same cabinet. Its config holds `joinedTo = <original uid>`
  (`ui-core JoinedPages`). The binding is part of the record and travels
  with the note. Because the page sits in the original's cabinet, it stays
  in the same record, so a room's page stays in the room. Both editors show
  the pair: the original lists "Joined page "…" · Open · Merge in", and the
  page shows "Joined to "…" · Open". **Merge in** sits in the original's
  editor. It adds the page's words at the end of the original as an ordinary
  edit saved on that editor's own chain, then archives the page with
  `mergedInto`, so every word stays in its history. An untitled page left
  empty is deleted on leaving, like every compose-button note.

## 4. How a local device link would shorten the gap

Everything above works around a delay: a session's minutes against a sync
that takes seconds to minutes through Drive or WebDAV. The planned device
link (`docs/DEVICE_LINK.md`, owned by eusync) would shrink that delay when
the phone and computer are near each other:

- **A `session` frame on the link** (start, pause, resume, end, join) would
  move the session row in about a second. The banner, the doors and the
  Home key would follow almost at once, and the "Last synced" line would
  rarely appear. The row would still go into the record as now. The link is
  only a faster way to carry it.
- **Note heads on L5 `sync`.** With the link as an eusync remote, a note's
  new versions would reach the other device a few seconds after the
  editor's 2-second autosave. The "touched elsewhere" strip would then show
  in the rare real case only: both devices writing in the same minute.
  Merge on arrival would already be holding the other side's words.
- **"Sync first" would become instant** near the other device: one exchange
  over the link instead of a cloud round trip.
- **Presence.** The link knows when the other device is in reach. The strip
  could then say "open on Pixel now" instead of "written 3 min ago". That
  needs the `hello` identity proof (DEVICE_LINK §3, "Trust, later") before
  it means anything.

Nothing in §1 to §3 depends on the link. The link only shortens the time
these tools have to cover.

## 5. Decisions for Jim

1. **Which device the banner names.** The row records only the device that
   last touched it. "on Pixel" names that device, which is usually the one
   running the session. To name the device that *started* it in every case,
   the row would need a `startedBy` field, which means a phone DB migration.
   That was left out on purpose. Say if you want it.
2. **Other people's sessions in shared rooms** — DECIDED 2026-11-20 (Jim:
   "other peoples sessions are definitely view only 100%, multiple people can
   record a session simultaneously in the same room, the sessions dont
   conflict, interfere or compete at all"). See §6.
3. **No "stop following here".** Following ends when the session ends. Kept
   sleek until asked for.
4. **The desktop has no session strip on Home** (the phone has one). The
   desktop's doors show the session instead. Not ported, so that nothing is
   added unasked.

## 6. Several people, one room (2026-11-20)

- **View only.** Another person's session (`Whose.SOMEONE_ELSE`) shows as a
  quiet line under the person's own — "Anna’s session · 0:12:03 · view only"
  — with no controls (`SessionsAcross.canControl`, `othersLine`). Nothing
  recorded here is stamped into it, and it never opens the session gate.
- **The person's own session** is what every acting path picks
  (`SessionsAcross.mine`: followed here, then theirs on another device;
  running before paused; newest). Phone: `MySessions.active` replaces the
  DAO's old one-row pick for start's refusal, pause, resume, end, discard,
  the gate and every capture stamp; `HomeViewModel.activeSessions` holds only
  the person's own, `othersSessions` the rest. Desktop: `Ops.activeSession`
  (judged in the room's own store by `SessionsHere.whoseIn`), and Ops'
  pause/resume/end/discard refuse a session that is not the person's.
- **Simultaneous sessions.** Start is refused only by the person's OWN
  running session, so two people each run theirs. The merge keeps both (rows
  differ by uid; core-sync `ConcurrentSessionsTest`). The phone's start-up
  repair (`RepairDuplicateSessionsUseCase`, planned by core-sync
  `SessionTwins`) only ever touches rows this phone wrote, per room and
  writer — it used to end later "twins" across everyone's rows. (It also
  measured a room's first session against `Long.MIN_VALUE`, which
  overflowed and took that session for a twin; fixed.)
- **Clean slate** (the reset rows written at start, end and discard) is
  skipped while another person's session runs in the room: the desk is
  shared, so one person's start or end never clears the other's.
- **Doors and banner**, mine first: the door says "session active · +1
  other" or "2 others’ sessions" (`SessionsAcross.doorLine`); the banner
  shows the person's own controls, then one line per other session.
- Ownership is read from the row's writer plus the device's follow list
  (there is still no `startedBy`, §5.1). Now that nobody else writes a
  person's session, its writer stays one of theirs; the sticky-end restamp
  only ever writes an already-ended row.
