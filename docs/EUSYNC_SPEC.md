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
