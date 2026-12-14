# Installing the laptop apps — eumeter + eusync

Two debs, both already built and patched (GNOME dock icons included):

- `desktop/build/compose/binaries/main/deb/eumeter_1.5.30-1_amd64.deb`
- `eusync-desktop/build/compose/binaries/main/deb/eusync_1.16.12-1_amd64.deb`

(Rebuild anytime: `:desktop:packageDeb` / `:eusync-desktop:packageDeb` with
the usual GradleWrapperMain command.)

## Install

Easiest: from the repo root, run

```bash
./install-desktop.sh
```

— it builds the debs and installs them (one sudo prompt). An app that is
running is left alone and gets its new version when it next closes
(docs/DESKTOP_UPDATES.md); the last lines say which. The manual way, if you prefer:

apt can't read debs from home directories (its sandbox user), so copy first:

```bash
cp desktop/build/compose/binaries/main/deb/eumeter_1.5.30-1_amd64.deb /tmp/
cp eusync-desktop/build/compose/binaries/main/deb/eusync_1.16.12-1_amd64.deb /tmp/
sudo apt install /tmp/eumeter_1.5.30-1_amd64.deb
sudo apt install /tmp/eusync_1.16.12-1_amd64.deb
```

Both appear in the app drawer with their proper icons. (apt silently skips
a deb whose version matches what's installed — versions here are bumped on
every user-facing change, but `sudo apt install --reinstall /tmp/<deb>`
forces it if numbers ever look stale.) eumeter keeps your
existing folder link and settings.

## On the phone

Both APKs matter this round — `app/build/outputs/apk/debug/app-debug.apk`
(door prompt + eusync companion intents live in eumeter) and
`eusync/build/outputs/apk/debug/eusync-debug.apk`. Install via Android
Studio as usual.

## What's new in eumeter desktop 1.4.0

**Full room support.** Rooms tab → *New room…* creates a room right on the
desktop (the phone grows its door on its next sync); *Enter* any room and the
Log / Quick notes / Standing notes / Metrics / Pulse tabs record INTO that
room (amber banner shows where you are; Exit returns to your general record).
*Link a shared room folder…* joins any room folder on disk — a share synced
by Drive/Syncthing, or a eusync mirror.

## eusync desktop — first run

1. Launch **eusync**. It lives in the tray — closing the window keeps it
   running (states described in step 6).
2. Background sync interval is in Settings (default 10 min); "Sync now" in
   the tray menu any time.
3. **WebDAV rooms need nothing else** — paste an invite, done.
4. **Drive rooms** need the one-time Google setup: in the same Cloud project
   as the Android client (eusync/README.md), create a second OAuth client of
   type **Desktop app**, paste its client id + secret into eusync's Google
   Drive card, press *Connect* — browser consent, done.
5. Autostart is a built-in toggle: eusync Settings → "Start in background
   at login" (starts hidden in the tray). eumeter's own Settings has "Open
   eumeter at login" and "Start eusync alongside eumeter" — flip whichever
   combination you want; nothing is forced.
6. Tray states are monochrome (matches system tray style): plane with all
   three trail dots = idle; dots filling one-by-one = syncing; exclamation
   in place of the trail = last sync failed (open the window for the why).

**eusync anchors on eumeter's home.** First run asks one question; "Sync my
eumeter on this computer" finds eumeter's folder if the app is set up here,
or CREATES `~/eumeter` (and points the eumeter app at it) if this machine is
new — then pulls your record from your phone's Drive folder or server. Rooms
live inside that folder (`rooms/<name>`), so shared rooms appear in the
eumeter app by themselves — there is no linking step.

## Cross-device / cross-user test plan (when you're ready)

Cast: phone (host) + laptop (second device and stand-in second user).

1. **Same-person, two devices:** phone creates a room, records a pulse +
   a standing-note edit → after phone sync + desktop refresh, enter the
   room on the desktop, confirm both; record a note ON the desktop, confirm
   it reaches the phone's room.
2. **Desktop-created room:** laptop Rooms → New room → record into it →
   confirm the phone grows the door and the content.
3. **Shared-room roundtrip via eusync (the real test):** phone hosts a
   Drive room, opens the invite window, copies the invite code; laptop
   eusync joins with the code → mirror appears → desktop eumeter links the
   mirror → record on both sides → sync both → confirm convergence and
   attribution names ("you · phone" vs "you · laptop" — set *Your name* on
   both first).
4. **Conflict:** edit the same standing note on both sides while eusync is
   NOT syncing, then sync — expect the fork banner with device names, then
   resolve and confirm the merge lands everywhere.
5. **Leave:** delete the room on one side — confirm it stays alive for the
   other, and the leaver keeps their history.
6. **View-only:** re-invite with the window closed / a read-only grant and
   confirm eumeter reports "view-only — your changes stay on this device."

## Memory budgets (every desktop app, 2026-11-20)

**Why.** A desktop JVM started with no `-Xmx` may grow its heap to a
quarter of RAM — 7.75 GB on the 30 GB laptop — and G1 returns almost none
of it. On 2026-11-20 the laptop kept hitting the OOM killer and the
biggest process was eusync at **3.4 GB RSS** (peak 3.8 GB). Its heap
was 4.0 GB committed, 3.9 GB "used"; one full GC brought it to **15 MB
live** and RSS to 347 MB. So it was nearly all garbage, never collected
because nothing forced a collection under an 8 GB ceiling. eumeter showed
the same thing: 145 MB used of 467 MB committed, but a **4.5 GB peak**.

**Where the garbage came from (eusync).** After every sync run the
desktop parsed the whole record (`JournalDigest.metricNames`: 27 MB of
`data.json` into a String and an org.json tree, a few hundred MB per
call) to name the metrics in the sync history. Now it streams
(`eusync-core` `RecordScan`): only the `metrics` array is built, one
metric at a time, and the rest of the file is skipped unread. The phone
already streamed this. It now uses the same shared reader, and its own
copy is gone. `DeskPrefs.roomUid` streams `rooms[0]` the same way.

**The rule.** Every desktop app's `compose.desktop` block takes
`rootProject.extra["euDesktopJvmArgs"]("<cap>")` (root `build.gradle.kts`):
`-Xmx<cap>`, G1, `-XX:G1PeriodicGCInterval=60000` (a collection once a
minute when idle, which also shrinks the heap),
`-XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=30` (a shrink actually
gives pages back), and `-XX:TrimNativeHeapInterval=30000` (memory the C
library kept after Skia, AWT and the JIT freed it goes back every 30 s;
added 2026-12-02, docs/MEMORY_2026-12.md). Resting RSS now tracks the live set, and a leak hits
a clear OutOfMemoryError instead of taking the whole machine down.

| App | Cap | Why that much |
|---|---|---|
| eumeter (`desktop/`) | 2 GB | Holds the record in memory (≈150 MB live for a 27 MB data.json). A reload or a conflict copy briefly needs two copies plus parse garbage, and the record is still growing. Running out would crash the main app, so it gets the most room. |
| eusync | 768 MB | 15 MB live at rest. A run carries whole files (data.json, 27 MB) and merges journals as text (two sides + union + output). 768 MB leaves room for a record twice today's size. |
| eufiles | 768 MB | Folder inventories (one `.jsonl` per device and folder) are read whole and can list a whole home folder. |
| eumessages | 512 MB | Inbox store + UI. The messengers themselves run in their own processes. |
| eutime | 384 MB | UI plus its own small store. eumeter's alarms come over the seam, never by reading the record. |
| eubooks | 512 MB | The open book's laid-out pages and its pictures (decoded once, kept while it is open); the library reads each book's package only. |
| eusafe | 384 MB | UI plus the vault, which is small. Checking the passphrase (Argon2id, docs/EUSAFE.md §14.5) takes 64 MB for a fifth of a second at each unlock, and at most 128 MB for a file that asks for more. |
| euweather | 512 MB | UI plus a place's kept answers. Thirty years of daily climate per place, and Explore › Data's tables of several places since 1940, are parsed and held while shown. |

A cap only takes effect when an app is reinstalled from a newly built `.deb`.

Not JVM apps, so no `-Xmx` and nothing in this table: **eubrowser**
(Firefox), **eumail** (Thunderbird) and **euoffice** (Collabora Office).
They manage their own memory as their upstream programs do; eumail's
family door (`eumail-family`, a small Python process alive while eumail
runs) holds no mail, only one answer at a time (64 KB at most).
