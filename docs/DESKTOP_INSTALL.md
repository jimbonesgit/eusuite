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

— it builds both debs and installs them (one sudo prompt). Quit and relaunch
any app that was already running. The manual way, if you prefer:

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
