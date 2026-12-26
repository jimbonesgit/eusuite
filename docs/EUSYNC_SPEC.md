# eusync — design spec

> Named **eusync** 2026-08-25 (Jim: eu-branding for the whole family); "courier" in older notes refers to this app.

> Status: BUILT 2026-08-25 across the family — `:eusync` (Android: Drive
> share-in-place + invite window/email grants/evictions + WebDAV, QR/text
> invites), `:eusync-core` (pure-JVM recipes + mirror sync + invite codec),
> `:eusync-desktop` (tray app: background timer sync, tray status icons,
> same invites, Drive via desktop loopback OAuth). See eusync/README.md for
> the one-time Google Cloud registration (Android client + Desktop client)
> and current scope. Still open per the sections below: invite-window
> auto-conversion to named grants, QR scanning, phone sync automation
> (intent ping), S3 recipe, per-room E2E.

## 1. What it is

A **separate, tiny app** whose only job is moving room folders between a
device and an endpoint the room's host chooses. It exists so that:

- **eumeter never gets network permission.** The data app physically cannot
  send anything, ever. That guarantee is the trust story and it never bends.
- **The room stays the unit of network exposure.** eusync only ever
  touches room folders — which, by the full-separation architecture, contain
  exactly and only what was built to be shared. It is never granted the main
  folder. The personal record cannot transit eusync even by bug, because
  it never enters a room folder in the first place.

To eumeter, eusync is invisible — just another "thing that syncs a
folder," the same contract Drive and Syncthing fulfil. **Zero
courier-specific code in eumeter.** eusync keeps each room as a real,
human-readable folder (e.g. `Documents/eumeter-rooms/<room>/`); eumeter links
it through the normal folder picker like any other room folder.

## 2. Why store-and-forward, not P2P

P2P (Syncthing-style) needs discovery/relay infrastructure — someone must run
it, which violates "no server of ours" — and needs both ends online at once,
which is wrong for casual participants. Store-and-forward against a dumb
file endpoint gives: nobody online simultaneously, N participants the same
as two (the endpoint fans out), and no infrastructure of ours, ever. The
project never runs user-data servers; the HOST brings the endpoint.

**Endpoints are pluggable RECIPES, and the first recipe is the storage naive
users already own.** Hosting needs *some* reachable storage — that's physics
— but it must never need a techy friend. Recipe order:

1. **Google Drive** (first, because it's what a naive host already has):
   sign into eusync with the Google account they already use, tap
   "share this room," and eusync does everything the current manual
   flow makes people do by hand — creates/binds the room folder via the
   Drive API, manages sharing, and joiners address the folder directly by
   id (no "add shortcut to My Drive" dance, ever). A host who backs up to
   Drive, locally, or anywhere else can use this — eusync's Drive use
   is scoped to room folders only. Joiners on a Drive-recipe room need a
   Google login (which this audience has) and nothing else.
2. **WebDAV** (Nextcloud + commodity providers): the accountless recipe —
   joiners need literally nothing but the invite. For self-hosters, studies
   with their own infrastructure, and anyone avoiding Google.
3. S3-compatible later if demand appears. Deliberately boring protocols
   throughout.

The recipe is per room: one host can run a Drive room with family and a
WebDAV room with a research group.

## 3. eusync is dumb because the merge engine is smart

eusync does NOT understand eumeter data. It lists, pulls, and pushes
files. All conflict handling lives ABOVE it in the engine that already
exists: per-writer journals cannot conflict by construction, and data.json
collisions become conflict copies the engine heals. Courier rules:

- Pull before push; conditional writes (ETag/If-Match) to avoid clobbering;
  on mismatch, save the remote version as a conflict copy and move on — the
  engine merges it.
- Never delete remotely except the same healing deletions the engine
  performs locally (consumed conflict copies).
- A failed sync is just staleness, never loss.

This is what keeps it genuinely tiny — a stated design goal is that the
whole app stays small enough to audit in an afternoon. Open source, of
course.

## 4. Two kinds of users, one app — the layered UX

**Level 0 — joiner (the tech-hater's entire experience):** scan one QR.
eusync configures itself, pulls the room, and hands off; the room
appears in eumeter. No account, no server knowledge, no settings. Ever.

**Level 1 — host, easy path:** "share this room" → pick where it lives.
For the naive host that's the **Drive recipe**: sign in with the Google
account they already have and eusync does all the fiddly parts
(folder, sharing, invite window). No server, no techy friend, no new
vocabulary — they keep using the storage they already use. Other recipes
(Nextcloud/WebDAV via a provider signup + pasted app-password) sit right
beside it for those who want them.

**Level 2 — the customizer:** raw endpoint config per room — URL, auth,
path, sync cadence, cellular policy, read-only invite minting, and later
E2E. All of it lives behind an "advanced" panel that Level 0/1 users never
see. Flexibility is built in; it is never in the way.

Only hosts ever think about endpoints, and most sharing has a natural
organizer (the study, the techier partner). Two tech-averse friends need one
provider signup between them — the recipes make that a form, not a project.

## 5. Invites — SHORT-LIVED by design; membership is separate

**An invite is not membership.** The QR (or code) is a short-lived
door-knock that gets someone in the door once; joining converts it into
standing, individually-revocable access. A QR found on a table a month
later opens nothing. "It just works by ownership" (Jim): owning the
storage IS the access control; eusync only translates that ownership
into invites and grants — no accounts of ours anywhere.

- **Payload** (versioned): `{ v, roomUid, roomName, recipe, endpointRef,
  inviteToken, expiry, e2eKey? }`.
- **Expiry is the default, not an option.** Invites die after a short
  window (default: hours, or first N uses). Enforcement per recipe:
  Nextcloud/WebDAV share links support native expiry + passwords; on
  Drive the host's courier opens an *invite window* (link-access on),
  each joiner's courier drops a tiny hello file, the host's courier
  converts each hello into an explicit per-account grant, and the window
  closes (link-access off) — automatically. Where a provider can't expire
  server-side, the host's courier revokes on its next run after the
  window; "revoke invites now" is always one tap regardless.
- **Membership after joining** = per-participant standing access (a grant
  or token each). The host sees the participant list (grants + the
  writers registry names) and can evict one person without disturbing the
  others — eviction revokes access; what the evicted person recorded
  while a member stays theirs, same as leaving.
- **Read-only invites:** a read-only grant/token. eumeter already detects
  refused writes and shows "view-only — your changes stay on this
  device," so permission tiers cost zero new UX.
- **QR is just the rendering.** The same invite travels as a short text
  code (RoomCodec-style — paste it in any messenger) or a tiny file;
  scan, paste, or open, identical result. eumeter itself can scan/accept
  one (camera and clipboard need no network) and hand it to eusync
  by explicit intent — smoothest join; eusync also accepts them
  standalone.
- **Anonymity where the recipe allows:** WebDAV-recipe participants are
  tokens, not accounts; in-room identity is only the name they chose in
  eumeter. Drive-recipe participants are visible to the host as Google
  accounts (that is Drive's nature — stated, not hidden).

## 5a. Integration with normal backups — share IN PLACE, never mint copies

eusync's prime efficiency rule: **when the room folder already lives on
the recipe's storage, eusync shares it in place and moves zero bytes.**
The canonical case — host backs up everything to Drive, shares a room via
the Drive recipe — costs nothing new: the room folder (`eumeter/rooms/
<name>/`) already exists in Drive because eumeter's normal backup writes it
there; eusync only flips permissions on that existing folder and runs
the invite flow. The host's phone gains no second copy, no second upload
path, and eumeter's ordinary sync runs (which already read every room
folder back) ingest the colleague's changes with no courier involvement on
the host's device at all.

eusync maintains a synced mirror ONLY where a device doesn't otherwise
have the folder: the joiner's device (their working copy — inherent, that's
what syncing means), or a host whose backup lives elsewhere (local-only /
Syncthing) sharing to a cloud recipe — and even then it syncs the room
subfolder of the existing backup tree directly rather than staging a copy.
Every copy that exists is a REPLICA of one record, never a duplicate:
identity is per-row uid, so however many folders hold a row, the merge
converges them — replication is the resilience, duplication cannot happen.

Known honest double-carry: a JOINER's own main backup also keeps their
private mirror of the room (`rooms/<name>/` in their own folder — their
record of their membership, kept on leave/eviction). If their main backup
is cloud-synced, the room's small files travel on two channels. Deliberate
redundancy; an opt-out could be added if it ever matters.

## 6. Sync triggering — no background wars

No persistent background service fighting Doze and OEM killers. eusync
syncs on: (a) an explicit intent ping from eumeter ("room folder
opened/changed" — intents are not network and keep eumeter clean), (b) its
own app-open, (c) an optional coarse periodic check (WorkManager, default
gentle). This matches eumeter's own sync rhythm and keeps the battery story
honest.

## 7. Honest limits, stated up front

- The endpoint's operator sees ciphertext-free room files (unless E2E is on)
  and participants' IPs. The host chooses whom to trust with that.
- **E2E encryption per room** is a natural later extension (clients encrypt
  file contents; any dumb storage becomes trustless) but it trades away the
  human-readable folder — so it must be a per-room choice, never a silent
  default.
- Maintaining eusync is a small but permanent commitment (a second
  app: releases, provider quirks). That cost is the reason for the build
  trigger above rather than building now.
- Desktop: BUILT 2026-08-25 — `:eusync-desktop`, a Compose tray app
  sharing `:eusync-core` (Endpoint recipes, MirrorSync over a LocalTree
  abstraction, invite codec). Background timer sync (no Doze wars), tray
  menu, same invite codes; Drive via standard loopback OAuth
  (desktop-type client), WebDAV with zero setup. rclone/anything still
  works as a plain-folder alternative — file-first holds.

## 8. Migration & failure

The folder IS the record, so rooms are movable: host points eusync at a
new endpoint, re-QRs, done — nothing about the data changes. A dead endpoint
loses nothing: every participant's device holds the room, and any of them
can re-host.

## 9. Conflict copies stay local; walks are rationed (2026-09-16)

**Conflict copies never travel.** `x.conflict-N.ext` is one device's record
of a version it could not merge, written beside the file at the moment of
the clash — a question for that device's Conflicts screen. Carried like a
file it reached every device and outlived its resolution (resolve here,
still listed there; wipe a state, pulled straight back). The engine now
never pushes or pulls a conflict-named path (walk and quick push alike), and
a copy already sitting on an endpoint is deleted on the next walk — it
duplicates a version the device that made it still holds or chose to drop.
`data.conflict-N.json` copies are still merged locally by each eumeter and
then deleted (the desktop store now deletes the copies it consumed, as the
phone always did).

**Walks are rationed on the phone.** A declined quick exchange, a named file
that cannot be carried alone, and the daily backstop all asked for the full
walk; a walk that died partway settled nothing and was asked for again on
the next 15-minute tick. `EusyncStore.lastWalkAttemptAt` records every
attempt; `RoomSync.WALK_RETRY_MS` (6 h) is the shortest interval between
attempts. Hand-pressed Full check is never throttled. The daily cadence
(`WalkSchedule`) is unchanged.

**The phone's conflict notice list** is rebuilt from the folder on every run,
including when the folder holds no conflict copy at all.

## 10. A run says what it did not take; books never hold the record (2026-12-21)

Jim, 2026-12-21: entries made on the computer were not on the phone more than
an hour and several quick syncs later. The diagnosis, every way a change can
wait, and what to look at on the phone are in
`docs/EUSYNC_LATE_ARRIVAL_2026-12-21.md`. The rules that came of it:

- **After a run that says it is in step, nothing that was in the folder when
  it looked is still untaken here.** A run that could not take something, or
  could not look, names it (`MirrorSync.Result.untaken`, `lookFailed`), never
  says "nothing had changed", and looks again within minutes (`retrySoon`:
  the phone's catch-up lane, the computer's `lookAgainSoon`).
  `LateArrivalTest` holds the engine to it.
- **Every quick run looks.** It lists `journal/` (and each room's) and
  compares checksums; no cheap check decides whether to look.
- **eubooks' library has its own lane** on the phone (`EusyncWorker.booksSoon`)
  and gives way before every piece to anything that asks (`RoomSync.giveWay`,
  `BooksPass.giveWay`). A run that came for the record gives books
  `BooksPass.BUDGET_ALONGSIDE_MS`.
- **What eusync brings is owed to eumeter until eumeter says it read it**
  (`EusyncStore.owe`, answered by eumeter's `BackupRunner`).
- **Looked, took, sent** are three times under every record and room
  (`SyncNote.stampsLine`), and every run is one plain line: `RunLog` on the
  phone (Sync history, Every run), `eusync.log` on the computer.

Not tried on a phone: the worker's lanes compile and were read through; only
the engine (`eusync-core`) is under test.

- Second round, same day: the look asks another device's live journal by its
  id when the listing says it is unchanged (`Endpoint.sigNow`, at most
  `MirrorSync.SIG_NOW_MAX` a look); an overdue look (35 min) goes at once on
  any word from eumeter (`EusyncWorker.lookOverdueMs`); the history shows a
  folded row's span, keeps a quiet row's words (`SyncNote.shown`) and writes a
  gap row (`SyncNote.gapNote`); eumeter's hourly pass at open waits for
  eusync's report. docs/EUSYNC_LATE_ARRIVAL_2026-12-21.md, "Second round".
- **Explained, 2026-12-22.** Jim confirmed that the phone's battery was low on
  2026-12-21 between 18:00 and 19:39. The timed pass was asked for with
  "battery not low", so no 15-minute look ran in that time and what the
  computer had sent waited for a press. Commit 75f919be took that condition
  off the 15-minute look (it needs the network only); the six-hourly pass and
  the books' lane keep it. The same note, "Answered".

## 11. The cheap look: one small request when nothing moved (2026-12-21)

Jim, 2026-12-21: "pings of yes/no any changes waiting should be very
battery-light usage wise right? i think this is key, most of the checks a lil
ping no changes and its done, then if theres something the quick sync gets it
together nicely. but we want low cost checking. books/passwords/record all
going, references structure will too before long".

### What a quiet timed look cost until now (counted from the code)

A timed look that finds nothing still listed every folder it is responsible
for. Requests, phone and computer alike (the engine is shared):

| Part | When | Requests when nothing moved |
|---|---|---|
| The record | every look | 1 (the record's folder) + 1 (`journal/`) + 1 for each other device's live journal, at most 4 (asked by id since the morning of 2026-12-21) + if there are rooms inside the record: 1 (`rooms/`) + 2 for each room (the room, its `journal/`), to a ceiling of about 48 |
| eusafe's vault | every look | 1 (the record's folder) + 1 (`eusuite/`) + 1 (`eusuite/eulock/`) + 1 for every folder inside it |
| eubooks | every look that comes 14 minutes or more after its last, so every 15-minute look | 1 + 1 + 1 (`eusuite/eubooks/`) + 1 for every folder inside it |
| The rest of the family | once an hour | 1 + 1 + 1 for every folder anywhere under `eusuite/` |
| A room with its own storage | every look | the record's sum for that folder, and eusafe's shared collections there: 1 + 1 for every folder under its `eusuite/` |

For the made-up record of the test (`CheapLookTest`, "what a quiet look cost
before": one other device, one room inside the record, a vault with one
folder, books with one folder, one other app) that is 6 + 4 + 4 = **14
requests every 15 minutes, and 21 on the look that also carries the family**;
about 60 an hour, each a connection of its own. Bytes were not measured: a
listing's answer is some 150 to 200 bytes an entry, and the saving is in
connections and in how long the radio is up, not in bytes.

### After

**One request**: Drive's changes feed, asked "what moved since this token?",
for everything this account's eusync carries at once. When it says nothing, no
folder is listed and nothing else is asked. When it names a file, only the part
that file belongs to (the record with its rooms, the vault, eubooks, the rest
of the family, a room's own storage) has its folders looked into, by the same
code as before. What this device has to send still goes at once: that was
never a listing (a local size and time against the last agreement).

Seven looks of eight are that one request. The eighth is a full look as before
plus the one request (the belt, below): in the test's record 1,1,1,1,1,1,1,22
where it was 14 or 21 every time.

### What Google's documentation says, and what it does not

Read on 2026-12-21 (the reference of `changes.list`, of the Change resource,
and the guide "Retrieve changes"); nothing was asked of the service itself.

Said there:
- `changes.list` is allowed with the scope eusync has (`drive.file` is in its
  list of scopes).
- "The page token doesn't expire", for `nextPageToken` and for
  `newStartPageToken`.
- Entries are "in chronological order (the oldest changes appear first)".
  A page holds at most 1000.
- A change names the file (`fileId`), carries its present state (`file`,
  "present if the type is file and the file has not been removed from this
  list of changes") and `removed`: "whether the file or shared drive has been
  removed from this list of changes, for example by deletion or loss of
  access".
- The changes collection can "detect all file changes, including those shared
  with a user"; `restrictToMyDrive` would leave those out (eusync does not set
  it), `includeRemoved` asks for removals (eusync sets it).

NOT said there, so not relied on:
- What the feed shows **under `drive.file`** for a file another install of
  eusync made (the computer's journal, seen from the phone), or for a room
  owned by another account that was given through the Picker. `files.list`
  under this scope is known to answer an empty list without an error for what
  the app was not given; the feed may do the same.
- How soon after a write the change is in the feed.
- What is answered for a token it does not take, and how long the log reaches
  back.

### So the feed is never simply believed (`eusync-core` `CheapLook`)

1. **Proof, per storage folder.** A record's folder, and each room with its own
   storage, relies on the feed only after the feed has SHOWN a change that came
   from another device there. Every file any run takes (timed, pressed,
   eumeter's) must be in the feed: announced before the look, or in the next
   answer. Until the first such proof every timed look is a full one, at the
   old cost plus one request. A change the feed failed to show (after a minute
   to settle) ends the trust, and three proofs are wanted before it returns.
   What this device itself sends is checked the same way and can only count
   against the feed. This is what answers the `drive.file` question on the
   real account, in the run log, without anybody having to test it by hand:
   "the changes feed has not yet shown a change from another device here".
2. **The belt.** Every 8th look of a part, and at the latest 2 hours after its
   last, is a full look whatever the feed says (`BELT_LOOKS`, `BELT_MS`). A
   change the feed never shows waits at most that long, once; after it, rule 1
   has every look full again.
3. **Owed.** A part the feed named stays owed until a look of it has ended
   well. A look that failed (no network, a fetch that did not come) is not
   forgotten because the token has moved on. The book is saved before the look
   starts.
4. **Anything unclear is a full look of everything:** a first token, a refused
   one (any answer in the 400s that is not about signing in or the rate; a new
   token is taken first, then the folders are listed), more than three pages
   of changes, a change in a folder this device has never seen, a listing that
   was behind the file last time, a feed that could not be asked.
5. **Only the timed look uses it.** A press, eumeter's ask, a full check, a
   catch-up, a room's own button, the vault's and the books' own lanes look in
   the folders as before, and tell `CheapLook.done` what they took and sent.

A removal is passed on as "moved" for a file this device has agreed on, and
ignored for one it never had. The token is one per Google account (a book kept
for another sign-in is not used). WebDAV has no feed: such a storage keeps the
present look, every time.

**eusafe's shared collections in a room with its own storage** (`PeoplePass`)
were left out on 2026-12-21 and listed that room's `eusuite/` on every timed
look. Since 2026-12-22 they are a part like the others ("people", on the
room's own surface): the pass runs on a timed look only when the feed named
something of eusafe's in that room, a belt asks for a full look, or something
waits on the device. "Waits" is `PeoplePass.waiting`: a collection file of that
room in eusafe's carry folder (`with/<room>/<collection>/<file>`) with no
agreement, or whose size or time is not the agreed one; eusafe's folder is
asked for names, sizes and times only, and an eusafe that does not answer
counts as waiting. When the pass ran, the feed is told what it took and sent
(`CheapLook.done`). What the room holds past the pass's bounds (too many
files, too large, more than a pass brings) keeps the look OWED, so the next
one is a full look again, as every look was before. A room's new name reaches
eusafe at the next pass that runs, no longer every 15 minutes. The six-hourly
pass, the nightly walk and every asked run are unchanged.

**A part that carries nothing here** (2026-12-22). Where eusafe is not on the
device, or lets eusync carry nothing of what it shares through rooms (never
said yes to, switched off, or taken off for a trip), the "people" part has no
folder to look into. Until then the look's line named it among the "folders
looked into" whenever a belt or the feed asked for it, though the pass then
did nothing. A part now says whether it is carried here (`CheapLook.Part.here`;
the computer: `carry/with/.on`, the phone: eusafe's door, with `carryNot:with/`
in its hello counting as closed). One that is not is left out of the line's
list, `Plan.kind` answers "not carried here" for it, and what was asked of it
stays owed, so its first look once it is carried here is a full one.

**eusafe's Travel** (docs/EUSAFE.md §14.30). eusafe may ask, through the door
that already carries LEAVE and TAKE, for what it shares through rooms to be
sent now (`VaultCarry.PEOPLE`): the people pass of every room with its own
storage, looked into fully. The answer says `people`: whether a collection
file in eusafe's folder still waits (`PeoplePass.waiting`, no network). Once
eusync has left the vault AND eusafe carries nothing of `with/` any more, the
people agreements of every room are forgotten, file and all (asked at LEAVE,
and at each run's people pass): they named the collection files this device
held. Back from the trip the pass finds nothing here and brings everything
from the room; carry mode never deletes for being absent.

The answer to eusafe's ask is one piece of plain Kotlin for the phone and the
computer (`eusync-core` `VaultAsk`; the phone's `VaultDoor` and the computer's
`DeskVault` give it their store, their way of starting a run and their way to
eusafe's folder), and a room's pass as an app makes it is `PeoplePass.carry`
for both. So the tests run what the apps run (docs/EUSAFE.md §14.31):
`VaultAskTest` for the rules, and eusafe-desktop's `TravelRoomsFlowTest` and
`TravelRoomsWiringTest` for the whole trip, the second with eusync-desktop's
own `DeskVault`, `DeskPrefs` and `SyncManager` asked over the family socket in
a home of the test's own. For that, `SyncManager` takes a storage and the
answer to "is there a connection?" from whoever makes it (the program gives
neither, and so uses WebDAV or Drive and its own check), and eusafe's two asks
are answered by `SyncManager.serveEusafe`, one conflated collector each.
A room this device was removed from is not sent to, and what waits for it
counts as waiting (it said "nothing waits" until 2026-12-22, so Travel took
unsent lines off without asking). eusync's history is left as it is by Travel
(Jim, 2026-12-22).

### The run line

Every timed look writes one line for the feed and one per part that ran:

    timed pass | look | changes feed asked: nothing moved, 1 request(s) | no folder needs looking into
    timed pass quick | record | feed look: nothing moved (3 of 7 before the next full look) | looked in the folder | took 0 | sent 0 | 0 listings ...
    timed pass | look | changes feed asked: 1 change(s), 1 request(s) | folders looked into for: record
    timed pass quick | record | full look (the changes feed says it moved) | looked in the folder | took 1 (journal/…) ...

### A new app with a folder of its own (eureferences)

`CheapLook.OWN_PASS` maps a folder under `eusuite/` to a part with its own
pass: `eubooks` to "books" today. An app's folder that is not listed there
belongs to the family's hourly pass ("suite"), so a change under
`eusuite/eureferences/` already wakes that pass and nothing else. When
eureferences gets its own pass, one line there, a part of that name on the
record's surface with the pass's agreements, and the pass gated as books' is.

### Tested, and not

`CheapLookTest` (a stand-in storage with ids that say nothing about paths, a
changes feed, a count of every request, and switches for a feed that hides
other installs' writes, lags, refuses its token or has too much): a quiet look
is 1 request and lists nothing; the old cost counted; a change in the
computer's journal, a room inside the record, a room with its own storage, the
vault, a book's highlights, another app, and new files in known and in new
folders each wake only their part; what the phone sends wakes nothing; a feed
that has shown nothing is not relied on; a feed that hides another device's
write is found out at the belt and not relied on until three proofs; a room
that carries eusafe's shared collections is quiet at one request, a friend's
line there wakes only that pass, this phone's own line goes at the next look,
and what was left out by the pass's bounds keeps every look a full one; a refused
token and an overflow fall back; a failed look stays owed; the belt at the 8th
look and after 2 hours; an asked sync does not ask the feed and is checked
against it; 60 mixed rounds with every fault never leave anything untaken past
the belt.

Not tried: anything against Google Drive itself, and nothing on a phone. The
phone's worker and the computer's loop compile; whether the real feed shows
another install's files under `drive.file` will be read from the run log of
the first days ("has not yet shown" turning into "feed look: nothing moved").

## 12. eureferences' PDFs, one at a time (2026-12-22)

Jim, 2026-12-21: "phone app doesnt need to store whole pdf library, keep it
available to download not downloaded everything all at once instantly its too
many pdfs for that", and "we'll move zotero pdfs to gdrive storage that
eureferences can access". eureferences' side and the brief are in
docs/EUREFERENCES.md ("What eusync must do"); this is eusync's half.

- **A pass of its own** (`eusync-core` `RefsPass`), built on the books'
  carrying: `eusuite/eureferences/` is left out of the family's hourly pass on
  the phone and on the computer (before this, the hourly pass would have taken
  every lent PDF to every device, into eusync's own keeping where eureferences
  is not installed). It has the books' limits on time, gives way to the record
  before every piece, and shares the books' lane on the phone.
- **The computer** reads `<data>/eureferences/carry/.lent` with eu-common's
  `CarryLent` and sends the pieces, full or hollow, to
  `<record>/eusuite/eureferences/files/`. It takes a piece only if its file is
  named in `<carry>/.want`, which no computer writes today: it takes none.
- **The phone** reads eureferences' want list in the same `carryList` answer as
  its files (`want`, lines `files/<hash>⇥<size>`). Under `files/` only the
  pieces of a wanted file are brought; a piece already there in its size is
  not brought again; what eureferences deletes there is neither brought again
  nor deleted or sent back. Hollow pieces of a wanted file come too, empty.
  Everything else in its carry folder goes both ways as any app's.
- **Now:** the seam method `carryNow` (arg = the app's name, answered only to
  that app, eureferences today) queues a run for its pieces alone at once
  (`EusyncWorker.refsNow`), which waits its turn instead of stepping aside and
  goes on in further runs until the file is whole.
- **Said in hello:** `carryWant` and `carryNow`, while eusync carries a record.
- **Not asked for in a circle:** a wanted file that a whole pass did not find
  in the folder is looked for again only when the folder is looked into anyway
  (the cheap look says eureferences' folder moved, or its belt) or when
  eureferences asks again.
- **The cheap look** has a part for it (`CheapLook.REFERENCES`,
  `eusuite/eureferences`): a quiet timed look costs it nothing.
- **History:** "1 PDF brought for eureferences (3.2 MB)" when a file's last
  piece has come; nothing per piece.

Tested (`RefsPassTest`, eureferences' own stand-in for eusync done by the real
pass, made-up files): three lent files become six pieces in the folder and none
is written into the computer's folder; nothing comes by itself, and nothing is
kept for an app that is not there; one wanted file of three pieces comes alone,
byte for byte, and not twice; a second without the first being touched; pieces
the phone deleted are not brought again, nothing is deleted in the folder, and
asked for again it comes again; a file no longer lent comes empty; a long file
gives way and goes on; the family's pass leaves the folder alone.

Not tried: on a phone or the emulator (the door's `want`, `carryNow`, the
lane); with eureferences' real windows on both sides; thousands of PDFs (the
first pass sends every lent PDF once, in turns of at most three minutes; how
long that takes was not measured). A second computer cannot fetch yet: nothing
writes `.want` there.

## 13. eureferences' library, the same on every device (2026-12-22)

Jim, 2026-12-21: "references structure will too [sync] before long". The
design, the merge and its tests are eureferences' (docs/EUREFERENCES.md "The
same library on every device"); eusync's part is small on purpose.

- **Nothing new is merged here.** Each device's eureferences writes what it
  changed as lines into files of its own in its carry folder,
  `log/<device>.<n>.jsonl`, closed at 300 KB (under the 512 KB one file may
  have through the phone's door), and reads the other devices'. A file has one
  writer, so there is never a version to choose between. `RefsPass` (§12)
  already carries everything in that folder but unwanted PDF pieces, both
  ways; the lines travel by it as they are, to
  `<record>/eusuite/eureferences/log/`.
- **The record never waits for it**: it is the same pass, in the same turn of
  its own, with the same budget and the same giving way as §12.
- **The cheap look** already has the part (`CheapLook.REFERENCES`): another
  device's new lines move the folder, the look says so, and a quiet look costs
  nothing more than before.
- **When it runs** is unchanged: when lines of this device wait
  (`RefsPass.waiting`), when eureferences on the phone says `carryNow` (eight
  seconds after the last change there, not at every letter), when the look
  says the folder moved.
- **History** in words a person reads: "3 works changed for eureferences"
  (the works the lines brought are about, counted once each);
  "eureferences: changes to your folders, tags or notes brought";
  "eureferences: what you changed in your library sent". A device's own row
  (its name, how far it has read the others) travels at every round and is no
  news: nothing is said for it.
- **Hello** offers `carryLibrary` beside `carrier`, `carryWant` and
  `carryNow`. eureferences on the phone asks for it before it opens its folder,
  so an eusync without it is told "Update eusync" and carries nothing of the
  library, not half of it.

Tested (`RefsPassTest`): made-up lines in eureferences' form go both ways, a
file that grew counts only what is new, a file is on the far side exactly as
its writer wrote it, a quiet round moves nothing and says nothing; and
`twoLibrariesOfEureferencesBecomeOneThroughThePass`, with eureferences' own
`Shelf` and `LibrarySync` on both ends (a test-only dependency of eusync-core
on eureferences-core) and this pass between them over a folder standing in
for Drive: 40 works over, changes both ways, a field changed on both shown on
both and settled, nothing waiting at the end.

Not tried: a phone or the emulator (hello's `carryLibrary`, the door, the
poke); a real Drive; eusync and eureferences running together as programs;
how long a change takes from one device to the other at eusync's real rhythm.

## 14. When a file's size and time may be believed (2026-12-23)

eusync does not open a file to know it is unchanged: it compares the file's
size and time with the ones it recorded when it last agreed the file
(`FileState.localStat`). That is what makes a look cost what changed and not
what exists (§9, §11). It had a hole, the one git's index has and closes: a
file rewritten **with the same length inside the same tick of its clock as
eusync's look** has the same size and the same time afterwards, and looked
untouched for ever. Not for a day: the nightly walk used the same comparison.

Found 2026-12-23 by a run of eusafe's tests (docs/EUSAFE.md §14.33): eusync
brought a hand-over message, eusafe wrote its own of the same length over it
in the same millisecond, and it was never sent. eusafe was mended that day
where it writes; this is the rule itself, for every app's files and the
record.

**The rule** (`eusync-core` `StatTrust`). With each recorded size and time
eusync now keeps the moment it looked (`FileState.statAt`, this device's
clock, taken before the look). A matching size and time is believed only
when the file's time is older than that moment by more than the clock's
grain: every write after the look then carries a later time, and shows.
Otherwise the file is compared once more. If it is what was agreed, the look
is recorded anew, and from then on, the tick having passed, it is believed
without reading. If it is not, it is a change like any other.

**Compared means hashed as a stream** against the hash the agreement already
holds (`FileState.localMd5`; `LocalTree.md5`, 64 KB at a time): never a
second copy, never the file held whole, one file at a time. The record's
data.json is 12 MB and a recording far more, and a phone that loads one to
learn it did not change can run out of memory doing nothing. The computer's
folders and the phone's record folder stream. Through the phone's carry door
a file is 512 KB at most and is read as before. A piece of a lent book or
PDF is never compared at all (it has no time, see below). What is still
loaded whole is what always was: a file that really changed, to be sent.

- **What eusync wrote itself** (a file it brought, a journal it joined)
  starts unbelieved: another program can write it again between eusync's
  write and eusync's look at what it wrote. Read once more, then believed.
- **The grain is read from the time itself.** A time with milliseconds in it
  comes from a clock that keeps them: 100 ms, which also covers the kernel's
  clock running a tick behind the program's. A time on a whole second may
  come from storage that keeps seconds, or pairs of seconds (FAT on an SD
  card): 3 s. On the computer the times have milliseconds (seen in the
  tests). What a phone's storage hands out through Android was not measured:
  either way is covered, because the rule asks the time, not the device.
- **A time of 0 is no time** (a piece of a lent file is named by its length
  only, eu-common `CarryLent`): as before. So is storage that reports no time
  at all: size alone, as before, no worse.
- **A time ahead of the clock** is believed while it stays ahead by more than
  the grain (a write now could not carry it); **a clock set back** behind the
  look is not believed until the file has been read again.
- **Agreements saved before this** have no moment (`StatTrust.BEFORE`).
  Reading a whole library once to make up for that is too much for what it
  would find, so only the files the found case can be are compared once:
  **small ones (under 1 MB) that a program rewrites in place** (settings,
  places, a hand-over's message). Believed as they always were: a file of
  1 MB or more; a file that by its name only ever grows or is written once
  (`.jsonl` journals, recordings, pictures, video, PDFs and books); a
  generated cabinet note, which is never sent anyway. Each of the small ones
  is hashed by the first look that reaches it, sent only if it differs, and
  believed from then on; it is saved as it goes (for certain every 200
  files), so a worker ended in the middle does not start over.
  **What this leaves:** a change the old rule missed before the update, to a
  file of 1 MB or more or of one of those kinds, stays unsent until that
  file changes again (a journal's next line, the record's next save). A
  recording or a picture replaced by another of exactly the same length in
  the tick of an old look would be such a file.

**Where it is asked.** Every place that took "same size, same time" for
"unchanged": the ordinary run (`pushLocalChanges`), the walk, the walk's
whole-run skip (`settled`: the skip is taken only when every such file, read,
is the agreed one), one named file (`syncOnePath`), the computer's quick
pass, and the questions "does something wait here?" that decide whether a
family pass runs at all and that eusafe's "everything is sent" and Remove
this device rest on (`VaultPass.waiting`, `PeoplePass.waiting`,
`BooksPass.waiting`, `RefsPass.waiting`, `CheapLook.waiting`,
`vaultWaiting`). Those questions cannot record anything, so they would hash
a file they cannot believe each time they are asked. So a family pass ends
by looking once more at every agreement it recorded that cannot be believed
yet (`MirrorSync.settle`), the tick waited out first: a tenth of a second
where times have milliseconds, up to three seconds on storage that keeps
whole seconds. After a pass the questions open nothing. A pass that recorded
nothing of the kind lists nothing more and waits for nothing.

**What it costs.** Nothing on a quiet look: a file last looked at after its
tick is judged from the listing as before, and no byte is read. One more
streamed hash of a file that was brought, or that was sent within its own
tick (on a computer: within a tenth of a second of being written; on storage
that keeps whole seconds: within three): for the record at the next look,
for a family app's files as their pass ends, which on whole-second storage
makes that pass up to three seconds longer when it moved something. Never a
request: the comparison is with the agreed hash, on the device. Nothing is
sent that did not change, so nothing goes round between devices.

The first look after the update, measured on this computer with a made-up
record (a 12 MB data.json, 300 journals, 70 recordings and pictures, 300
cabinet notes, 500 small files): the 500 small files hashed, 985 KB in all,
nothing loaded, no listing, no upload, 25 ms. Two gigabytes of lent books
and PDFs beside it (4 196 pieces): none opened. On a phone the same 500
files are 500 openings through Android's document provider; if an opening
takes 5 to 20 ms there (my assumption, not a measurement) that is 3 to 10
seconds, once. Until a family app's first pass after
the update (at the latest two hours, the cheap look's belt), each question
about it hashes its small files again.

**What no size-and-time rule sees:** a program that rewrites a file with the
same length and then sets its time back to the old one by hand, or that
prepares a file and moves it into place long after writing it, the old one
having been written in the same tick. A clock stepped back by more than the
grain between eusync's look and the write. And a file on a folder that
another computer serves is judged by that computer's clock against this
one's.

Tested (`StatTrustTest`, made-up files in temp folders, the storage a map in
memory, the clock the test's): the same length in the same millisecond after
a look, through the ordinary run, the walk, the walk's skip and one named
file; a file rewritten in the tick eusync brought it, through each of those
and after the quick pull; times kept to two seconds; an unchanged file read
at most once more and then never, and never sent; agreements from before the
rule; two devices and nothing going round; a time ahead, a clock set back;
the waiting questions; a family pass and an app that answers in the very
tick its file lands (eusafe's case, at eusync's level). Thirteen of those
fifteen failed on the rule of before. Six more: a 300 MB stream hashed 64 KB
at a time; a 24 MB file that cannot be believed yet hashed and never loaded
through the ordinary run, the walk, its skip and the question; the first
look after the update on the made-up record above; the same look ended in
the middle and taken up from what was saved; two gigabytes of lent files
that cost nothing; and storage that keeps pairs of seconds, where the pass
waits the tick out and the question then opens nothing, three times over.
`SyncStateFormatTest` (eusync-desktop): the moment is saved, and a file of
agreements without it still reads, as "from before the rule".

Not tried: a phone or an emulator (which grain its storage hands out, how
long the first look after the update takes there, the phone's streamed hash
itself, which is compiled and not run); an SD
card; a real Drive or WebDAV server; eusync and an app running together as
programs.

## 15. An app's ask is answered "running"; the one who asks must ask again (2026-12-23)

eusafe's `vault` op (eu-common `VaultCarry`, answered by `VaultAsk` on both devices) with `carry` queues a run
and returns at once: the phone's door queues expedited work (`EusyncWorker.vaultNow`, one waiting at most), the
computer's socket bumps `DeskVault.vaultRequests` for the window's collector. The answer therefore says
`running: true`, every time. It is a statement about that moment. A caller that keeps it and reads it later
("unless it is already at it") never asks again: that was eusafe's hand-over on a phone, 2026-12-23
(docs/EUSAFE.md §14.36). The rule for any caller: `running` is believed only from an answer to `state` taken
just now.

What an asked vault run is: the vault pass and nothing else (`VaultPass.run`), both ways, the folders listed
every time (the record's root, `eusuite/`, `eusuite/eulock/`, the vault's folders; about six requests, no
transfer when nothing moved). It asks no changes feed and takes no skip. On the phone it is not held by the open
screen or the pause, waits out a run in flight, and never retries on its own lane. Since 2026-12-23 the phone's
run log says each ask ("a run for its vault queued", or "not queued: one is already waiting to start") and what
each asked run did.

Not tried: the phone's half of this on a phone or an emulator. No test here runs the door's call or the work
queue; `HandoverFlowTest` (eusafe-desktop) runs `VaultAsk` itself over a host that queues and says "running" as
the real ones do.

## 16. A stand-in for Google on the phone, in debug builds only (2026-12-23)

Decisions B19.3 (Jim: "all recs ok"). The phone's eusync had never been run against anything: carrying needs a
Google sign-in and Google's address, and nothing here may use either. So every path between a phone and a
computer was tested as two computers. This is the missing piece, and nothing more than it.

**In every build** (`eusync/src/main/…/GoogleStandIn.kt`): one nullable address, `GoogleStandIn.base`. Nothing
in `src/main` sets it. While it is null, which is always in a release, the four places that read it do what they
did: the worker's account is the signed-in one (`EusyncWorker`, `Looks`), `DriveClient` opens Google's address
over the network it judged usable, with Google's token. While it is set, the worker's runs take a made-up
account (never asked of Google's sign-in library), every Drive request goes to the same path at the stand-in,
the token is a made-up word, a token is never invalidated at Google, and the "no usable network" judgment is
skipped (the emulator's network is not the question).

**In a debug build only** (`eusync/src/debug/`, not compiled into a release; publish-release.sh builds
`assembleRelease`):

- `TestDrive`, a receiver that only the shell may call (`android:permission="android.permission.DUMP"`):
  `adb shell am broadcast -n com.eumeter.eusync/.TestDrive --es url http://10.0.2.2:<port> --es folder <id>`.
  It takes only the emulator's name for its own computer (`http://10.0.2.2:`); with `folder` it puts a made-up
  main record in eusync's list, carried in that folder; with no `url` it takes both away again.
- It refuses, and says why, unless the device is an emulator (`Build.HARDWARE` ranchu or goldfish), no Google
  account is signed in and eusync has no record but the made-up one. install-phone.sh puts debug builds on a
  person's own phone: there a record pointed at an empty stand-in would be compared with nothing. `TestDriveStart`
  (a provider, so that it runs before anything else of the process) puts the choice back at each start, on an
  emulator only.
- `res/xml/test_network.xml`: plain http to 10.0.2.2 and nowhere else.

The made-up record has no folder of eumeter's behind it, so a run of the record itself fails and says so. What
the stand-in is for needs none: an app's ask through the family door (eusafe's vault, §15) leaves the record
alone and carries the app's folder, the whole real way: the seam's call, `VaultDoor`, the expedited work,
`RoomSync.syncVault`, `SeamCarry`, `DriveRest`.

**The stand-in** (`eusync/tests/standin_drive.py <port> [log]`): Drive v3 as eusync uses it, in memory, on
127.0.0.1: list by parent, make a folder, multipart upload, media update, metadata, `alt=media`, trash, move,
delete, the changes feed, and `/standin/tree` for a test to read. One folder to start with, id `made-up-record`.

**The run** (`eusync/tests/phone_computer.sh`, through `scripts/eu-run --heavy`): the emulator with the debug
eusync and eusafe, and a computer's eusafe (the real model, `PhoneAndComputerRun` in eusafe-desktop's tests)
over eusync-core's real vault ask and vault pass, both carrying to the stand-in. All of it runs in a network of
its own with no way out (`bwrap --unshare-net`), so the emulator's Android reaches nothing of Google's either.
Android holds work that needs a network until it has checked the network against Google, so the script tells
the emulator not to check (`captive_portal_mode 0`); and it takes the family apps the emulator's picture already
holds off for the session, since one signed with another key owns the family's permissions.

**Tested** (2026-12-23, Android 17 emulator): the script, 13 of 13, with nothing pressed in eusync: the phone's
eusafe finds the computer's vault through eusync, gets in without the 24 words, shows a password changed on the
computer after an unlock, and a login added on the phone reaches the computer (docs/EUSAFE.md §14.38 has the
steps and times). The phone's run log names each of eusafe's asks and what its run did. A release compile
(`:eusync:compileReleaseKotlin`, `processReleaseMainManifest`) holds `GoogleStandIn` and no `TestDrive`, in
classes and manifest; the debug ones hold both. On the emulator, `TestDrive` given another address
(`http://192.168.1.5:80`) answered "Google" and kept nothing.

**Not tried.** The refusal on a real phone (it is three plain checks; no real phone was touched). A record's own
run against the stand-in: the made-up record has no folder behind it, on purpose. eusync's screens, which still
show Google's sign-in. A phone that holds expedited work back.

## 17. What comes from the storage is data, never an instruction (2026-12-25)

**Why.** eusafe's seventh read, by somebody set on breaking it, proved this against release 2026-12-23.3: whoever can write the
storage a record is carried through put one file there, an app's list of lent files (`.lent`, docs/EUSUITE.md rule 8). It came
down like any other, eusync on the computer went by it, and sent any file of the account whose length could be guessed. On a
phone the same list made the app's own door read any file of that app. Closed as a class in release 2026-12-25.

**The rule, for every pass and every app:**

1. *A name is judged before it is a path* (eu-common `CarryNames`). In a record: nothing that steps out of the folder
   (`..`, an empty part, a leading `/`, a NUL). In the family's carry (`eusuite/`) also no part that begins with a dot or
   ends in `.part`, no backslash, no control character, nothing too long to write. Asked in `MirrorSync.inScope` of BOTH
   sides, so such a file is neither fetched, sent nor deleted; again in `SuiteTree`, `CarryFolderTree` and `PortTree`;
   and by the phone apps' own door (`CarryDoor`). eukeyboard's door is its own and has always taken only
   `words/`, `mistakes/` and `japanese/<device>.jsonl`.
2. *A dot-name is the app's own word on this device* (`.lent`, `.want`, `with/.on`). None is carried, in either direction.
3. *A lent file is where that app's files are* (`CarryLent.From`), asked when the list is written, when it is read and at
   every read of bytes, by its real path (no link out, no `..`). eubooks: its library folder, on the computer and on the
   phone. eureferences on a computer lends PDFs from wherever the person linked them, so no folder holds them: the file
   must BE a PDF and its content must be what its pieces are named by. Every other app lends nothing.
4. *A list that is not the app's own is removed* as its folder is opened: `CarryFolderTree.mended` on the computer (said in
   eusync's history), `CarryDoor.list` in the phone's apps. What an older eusync kept in `eusuite-elsewhere` for an app
   that was not here is let go, never handed over.
5. *A word out of a carried file that becomes part of a file's name is a plain word* (`CarryNames.word`): the vault
   header's `keyId`, by which `SuiteTree.adopt` names the header it keeps aside.
6. *Inside means inside*: `FileTree` compares with the separator (a folder beside the root whose name begins with the root's is not inside it).

**A file linked on another device.** eureferences carries its library, and a linked file is a path that may have been
written elsewhere. It keeps a list of its own (`links-elsewhere.txt`, beside the library, never carried) of the paths
that came from other devices (`LinksFromElsewhere`): such a file is read out only when it is a PDF whose content the
link already names, so the other side learns nothing. Not even its hash is written into the library.
A library that was carried before the list existed starts it from who wrote each link.

**A recording's place.** eumeter's backup on the phone copies, renames or moves a recording only by a path that is one of
the places every version of eumeter has kept recordings in (`OwnRecordings`), and of several rows naming one recording
only the one that was here first has it. A row's path that is none of these is left as it came.

**What a shared room brings.** `PeoplePass` looks at `eusuite/eulock/<collection>/<file>.eushare` and nothing else, refuses
before fetching, keeps 256 MB a room at most (beside the bounds of docs/EUSAFE.md §14.12), and keeps nothing in
`people-elsewhere`: nothing of one room can go on into another. A room's name that is only dots is no folder's name.

**Travel's leave** left the vault's file names, sizes and hashes in eusync's agreements and history. They go with the vault
(`VaultPass.forget`, `VaultAsk.Host.forgetVault`), also at each run while it is left. When the vault was last carried goes too, so
that eusafe hears "cannot say yet" until a whole pass has looked, never "the record holds none".

**An older eusync or app beside a new one.** Nothing changes in what honest devices send: no app of the family writes a
carried name the rule refuses. A new eusync hands no refused name to an older app, and on a phone it hears of lent files from
eubooks alone (`SeamCarryPort`). An older eusync beside a newer phone app can stop its family pass with "the app didn't
take" where the storage holds a refused name, until it is updated; the record itself is carried as before. What is
refused is left in the storage where it is. The full protection is both eusyncs, eubooks and eumeter on the phone, and
eureferences on the computer, updated together.

Tests: `FromOutsideTest` (every point above),
`CarryNamesTest`, `DeskSuiteTest`, `LinkFromElsewhereTest`, `OwnRecordingsTest`, `PeopleBoundTest`, `VaultAskTest`.

## 18. A room is its uid, never its name (2026-12-25)

A joined room is kept in a folder under `rooms/`, and a folder of one room must never become another's. Which room a folder
is used to be judged by less than it should. `RoomFolder` (eusync-core, the phone and the computer alike) asks the uid in
the room's own `data.json`.

**Before a join** (`place`, and §19 for a room this device has already): the room's own folder, wherever in `rooms/` it is and whatever it is called (a second device,
joining again after leaving, a room renamed since); else an empty or a new one, under the name in the room's RECORD, since
eumeter goes by that and the invite may be older; and where the name is taken by anything else, nothing. Taken means one
name to a person or to a phone's storage: letters' case, how an accent is written, wide letters, a dot or space at the
end. A folder with something in it and no record that can be read counts as another room. The words name both rooms.

**Before every pass** (`check`), before anything goes either way: what is here and what is in the storage must still be
that room. If eumeter wrote another room into the folder, or the storage holds another, the room stops being carried, its
card says so, and nothing is deleted on either side; put right, it goes on by itself. It costs one listing, and the record
only when that changed; nothing where the change feed says nothing moved. A row of another room that the storage already
held when the room was joined stops nobody (else any member could stop every other by writing one); one that only this
device has does.

**Two rooms in one folder already.** Such a room stops at the next pass, by its record's two rows or by the copy eusync kept
beside it. Its card, and one row in the history, say that two rooms are in one folder, that nothing more goes either way and
nothing was deleted, that what was sent cannot be called back, and what to do: remove the shared room (files stay), have
its host rename it and sync once, and use the same invite again. The history row names, under "Sent up", every file of the
folder that is in the shared room's storage too, from eusync's own agreements (`alsoThere`; the first 200, all of them in
eusync's log). It cannot tell whose each was: the shared room's own files are among them.

**Why the step is the host's rename, and not the person's own.** Renaming one's own room does not free the name: on the
computer a room's folder keeps its first name, and on the phone eumeter makes a new folder and leaves the old one. Moving
the old folder aside is not safe either: the record's own carry never takes a journal away (§3), so the old room's
journals would come back into the folder that is now the shared room's, and go on to its members. A second folder
("Health (2)") would be right on the computer and wrong on the phone, where eumeter finds a room's folder by its name
(docs/SYNC_ENGINE_SPEC.md §10.7 is the design that ends that).

**The other way in.** eumeter refuses to make a room, or to rename one, to the name another live room beside it has, in the
name field as it is typed (phone and computer; eu-common `RoomNames`, the same rule as above), and in what eufiles asks of
it; a room that arrives whole (a file, a vault brought in, a deleted room brought back) gets "name (2)". A name that
arrives by sync cannot be refused: the host renames their room to the name of one of yours, or two of your devices do it
apart. On the computer nothing comes of it (folders keep their names). On the phone eumeter gives both rooms new folders with a
number; both keep all their content, but the shared one is no longer written where it is carried from. eusync on the phone sees that
folder (`writtenElsewhere`) and says it on the room's card for as long as it is so, with what to do; once one of the two has
another name, eumeter goes back to the folder and what was recorded meanwhile goes with it. eumeter saying it itself
belongs to docs/SYNC_ENGINE_SPEC.md §10.7.

**Hosting on a server** still takes the folder of the name given, since there the person shares a room of their own on
purpose; the question before every pass is asked there too.

Tests: `RoomFolderTest` (eusync-core), `RoomNamesTest` (eu-common), `JoinRoomFolderTest` (eusync-desktop, through the real join).

## 19. An invite to a room this device already has (2026-12-26)

A uid says which room a record claims to be; it proves nothing. Anybody who was ever in a room, or has a copy of its folder,
can write that uid into a storage of their own and invite somebody to it. What tells the room from a copy is **where it is**: Drive's
own id of the folder, or the server's address (`sameAddress`: a name in any case, the usual port, a slash at the end; another
path, port or a server without the lock is another place). So an invite to a room that is here already joins at once only at
the address the room is shared through here, or was last (`roomhome-<uid>`, noted when a shared room is removed). From
anywhere else (`RoomFolder.elsewhere`):

| The room here | What happens |
|---|---|
| is shared now, through another place (its own folder, or in place as its host) | Not joined, whatever the invite leads to. The words name both places. If the room really moved, the person removes the shared room first (files stay) and uses the invite again |
| is only kept: it was left, came with the person's own record, or was never shared | What the invite leads to must hold at least half of the things kept here, by uid (the room's own row counts for nothing); else not joined. If it does, the person is asked: which room, where the invite leads (on Drive also whose folder it is), where the room was last, how much of it is there and from when to when what is missing was written. "Keep them apart" is what the keyboard and Back do. The yes is the question handed back, so it counts only while the answer would be the same |

**A copy taken once looks like the room.** The comparison refuses whoever knows only the uid; it cannot refuse a former member's whole
copy of a room this person has left. That is said in the question. While the room is shared here, a copy never comes in.

**The storage may not name a kept room by a side door either.** eumeter knows a room's folder by the first room in its record, so every
row counts, one inside another and a deleted one too (`Id.all`): before a join, before a pass when the storage names a room it did not
before (`Kept`; asked once, `Known.inside`), and once more as a record is written here (`Guarded`), for the storage that answers
differently the second time, for conflict copies, and for a room's folder further inside (`rooms/<x>/data.json`). A record that
cannot be read as a room's is not taken for "nothing yet".

**Mixed versions.** Nothing new is written to a storage, a record or an invite. A device of the person's with an eusync from before this
still joins as it did; this one asks or refuses for itself whatever the other did. Rooms shared before this need nothing: their address
is on their card. Of a room left before this no address is known, and the question says so.

Tests: `RoomFolderTest`, `JoinRoomFolderTest`.

## 20. Nobody should notice it (2026-12-26)

Jim: "eusync also seems to bringing itself up to front on every unlock recently, please fix, eusync is meant to be nicest
oepration when you dont even need to notice it it just works".

**The cause, on the computer.** GNOME takes its tray away at every screen lock and gives it back at the unlock. eusync took
that for a desktop with no tray, and a program whose icon cannot show gets its window back (docs/FAMILY_UI.md §22). `DeskTray`
waited 5 seconds (90 when started at login) and never asked whether the screen was locked, though euweather, eumessages and
eusafe do. So since `a0d62da5` (2026-12-20, the family's own tray icon) the window stood open at the unlock: after any lock
of more than 5 seconds where eusync had been started by hand, as after an install, and of more than 90 where it came at login.
Only time with the screen unlocked counts now (eu-desk `TrayGone`), and 20 seconds of it once the icon has been there.

**Two more ways it could come by itself**, found beside it and closed:
- eusync's own port took silence, or a word it did not know, for "show me the window". A caller slow to speak, as after
  sleep, raised it. The word is `show` now; a bare connect closed without a word still means it (eumeter's "Open eusync").
- A phone never paired asks for a code at every return into reach, and the window came for each, at most once a minute. It
  comes for the first alone (`LinkHome.codeRaised`, kept over a restart) until the person does something about it: confirms,
  chooses, forgets, switches Nearby. The notice still comes each time.

**The rule, held by tests.** A change is told once by a quiet notice, never by a window.

| The window comes forward for | |
|---|---|
| eusync started again; eumeter's "Open eusync", "Share with eusync"; a family app's tile, link or Open; its tab sent home; the tray's Show / hide window | a person's press |
| the six digits of a first link | not a press: the one question that waits on the person now, asked for on the phone. Once |
| no icon of eusync's can show anywhere, for 20 seconds with the screen unlocked | not a press: without the window it would run unseen |

`Forward` is that list in the program; every raise goes through `Front.come`, which writes the reason to eusync.log
("window | comes forward: …"). `ForwardTest` reads the source and fails on any other way. `TrayAtTheLockTest`: the real
tray code on a bus of its own, the tray taken away and given back three times under a locked screen. On the phone
`NothingComesForwardTest` holds that a screen is started only from eusync's own screens or the quick-settings tile, never from
a service, receiver, worker or the link, and that eusync neither hears the unlock nor may draw over others.

**The phone** was read for the same and nothing in eusync starts a screen by itself. eumeter can: when the record has gone
three days written and not carried, it opens eusync (at most once a day) to wake it, and eusync closes again before it draws
anything (`EusyncRevivalUseCase`).
