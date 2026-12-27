# Desktop updates: installed when the app next closes

Jim, 2026-12-01: *"all install pieces should be able to work while the app
is open and just install new version when it next closes … same as other
apps that find out about update then actually install the update next time
the app is closed."*

**Where a new version comes from** (2026-12-18): from `./install-desktop.sh` (a build made here), or from the public
releases, which `eu-apply-updates fetch` reads once a day (`eu-updates-fetch.timer`; and when a family app that starts
finds the last good look a day old, `eu-updates-nudge.socket`, EUINSTALLER.md "A nudge from the family"): euinstaller's part on the
computer, with the signed list and its rules in [EUINSTALLER.md](EUINSTALLER.md). Either way it is staged here and goes
on as below.

`./install-desktop.sh` never stops an app any more. Per app it ends with one
of:

```
Desktop apps:
  eumeter     installed now (1.5.31-1)
  eusync      will update when it next closes (1.16.13-1)
  euoffice    NOT updated: the install failed, the version you had still works. Log: /var/lib/eu-updates/failed/euoffice.log
```

## The .deb apps (every Compose app, and euoffice)

Root is needed for `dpkg`, and the moment an app closes is not a moment to
ask for a password. So the password is used where it always was, at the
start of `install-desktop.sh`, and a small root service does the rest later.

| Piece | Where | What it does |
|---|---|---|
| `eu-apply-updates` | `/usr/local/sbin/` (from `scripts/desktop-updates/`) | `stage <deb>`: copies the .deb to `pending/<package>.deb` (root only). `run`: the service loop. `status`: what each app's update is doing (anyone). |
| `eu-updates.path` | `/etc/systemd/system/` | Starts the service when a `.deb` is in `pending/`, and at boot if one still waits. |
| `eu-updates.service` | `/etc/systemd/system/` | Runs `eu-apply-updates run` while something is pending; exits when nothing is. |
| staging | `/var/lib/eu-updates/` (root, 0755) | `pending/` waiting, `work/` being installed, `current/` the last .deb installed (to go back to), `failed/` a failed .deb + its log, `log/` every attempt, `status/` one line per app. |

**The loop.** Every 2 s, for each pending app: does any process run from
`/opt/<app>/` (its program file, or a command line naming a file there,
e.g. euoffice's `python3 -I /opt/euoffice/lib/…`)? If yes it waits (status
`waiting`; euinstaller's row then says what is still running and can ask it to quit, docs/EUINSTALLER.md "An
update that waits for its app"). If no, `dpkg -i`. Closing a window, Quit in the tray, logging
out, a crash: whichever way the process ends, the update follows within
seconds. eusync, which normally lives in the tray all session, therefore
updates at logout or the next boot.

**A start during the update** gets the new version, never a half-unpacked
one. While `dpkg` runs, each program in `/opt/<app>/bin/` is a small waiting
script (the shim, originals in `keep/<app>/`): a start from the menu, tray
or a link waits, then runs whatever is there once the update has finished.
The shim re-runs itself under another name, so a waiting start is never
mistaken for the app running.

**Newest wins.** Staging again replaces `pending/<app>.deb`; a .deb staged
while an older one is being installed is installed right after it.

**A failure** (dpkg error, a failing maintainer script): the version that
was there is installed again from `current/<app>.deb`; the new .deb and its
log go to `failed/`; the app still starts. It is not retried by itself (a
loop of failing installs is worse than one clear message); the next
`install-desktop.sh` stages it again and says so. "dpkg is busy" (the
system's own updates) is not a failure: it waits and tries again. What a
package needs that the computer lacks (euoffice: Qt6 WebEngine) is put on
first with `apt-get satisfy --no-remove`.

**Reboot / power cut.** A pending update is applied at the next boot, before
anyone logs in. An update cut off half way leaves shims and a .deb in
`work/`: the next run puts the originals back, then installs again (`dpkg
-i` over a half-installed package finishes it). Until then a start says "is
being updated, try again in a moment" rather than loop. A shutdown during an
update waits for it to finish (`KillMode=mixed`: only the helper gets TERM,
never dpkg; `TimeoutStopSec=600`).

**A renamed app** (eulock → eusafe) is staged with `--also-remove eulock`:
the old package is removed (`dpkg -r`, never `--purge`) together with the
install, once neither copy is running.

**Why this is not a general passwordless root.** Nothing new is granted to
anyone: the helper installs only `.deb`s that root itself put in a
root-owned folder (staging needs `sudo`, as `dpkg -i` always did), only
packages named `eu…` in a file of that name, owned by root.

**The Java they share** (docs/SHARED_RUNTIME.md) is a package too, `euruntime<id>`: it goes on before the apps that need
it, is never written again once there, and is taken off when no app needs it any more.

## eubrowser and eumail

No root involved (everything under `~/.local/share/<app>`). `install.sh`
builds the new layer, helpers, family door and, with `--engine`, a fresh
engine into `<app>/next.new`, keeps only what differs from what is installed,
and moves it into `<app>/next` (newest wins). It then runs `<app>
--apply-pending`. The **launcher** puts `next/` in place at a start when
nothing of the app runs: no process whose program or script is under
`~/.local/share/<app>/` (for eubrowser that includes eumessages' unseen
instance, which runs the same engine) and no other start still laying
files (a shared lock each start holds until it becomes the engine). So the
first start after closing is the new version; a link handed to an open
window leaves it waiting. The launcher itself, icons and menu entry are
replaced at once (renamed over; nothing running reads them again).
Firefox's and Thunderbird's own engine updates are untouched (they already
stage and swap at the next start).

## The phone

Nothing built. `adb install` (what `install-phone.sh` uses) always stops a
running app. Android 14 (API 34) has the real thing for installer apps:
`PackageInstaller.commitSessionAfterInstallConstraintsAreMet` with
`InstallConstraints` (`setAppNotForegroundRequired`,
`setAppNotInteractingRequired`, …), and since Android 12 an installer that
installed an app may update it with no prompt
(`USER_ACTION_NOT_REQUIRED`). Using it would need a family installer app on
the phone that installs every app once itself (to be their installer of
record) and is handed the APKs (e.g. `adb push`). Possible, not small.

## Tests

`scripts/desktop-updates/test.sh` runs the helper on a throwaway tree as an
ordinary user (its own dpkg database via `dpkg --root`, its own `/opt`,
staging and `/run`, made-up `eut…` packages): installed at once, waits while
running, newest of two wins, a start during dpkg gets the new version, failed
configure rolled back, unpack conflict, dpkg lock busy, power cut then boot,
TERM during an update, a process known by its program file only, renamed
package, refusals. `scripts/desktop-updates/test_layers.sh` runs eubrowser's
and eumail's real `install.sh` and launcher on copies, in a private HOME,
with a stand-in engine. Neither needs root or touches the real apps. Not
tested live: the systemd units starting the helper (checked with
`systemd-analyze verify` only) and a real jpackage/euoffice .deb going
through it.
