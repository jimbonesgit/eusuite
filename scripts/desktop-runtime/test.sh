#!/usr/bin/env bash
# Do the apps run on the Java they share, and what does it save? (docs/SHARED_RUNTIME.md)
#   scripts/desktop-runtime/test.sh <folder share.py wrote> [<the same apps' own .deb>…]
# The apps in the folder are started, FOUR at a time, as packaged, on an invisible desktop with an EMPTY home in memory, no
# network and no way to the computer's own controls (no system bus). Never beside a build. Each must be up with no error said, with the shared class archive in use. With the apps' own packages given too,
# the same is done with those, and the two are compared.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; REPO="$(cd "$HERE/../.." && pwd)"
if [ -z "${EU_JOB:-}" ]; then exec "$REPO/scripts/eu-run" --heavy --mem 5G --hours 1 eu-shared-java -- "$0" "$@"; fi
if [ -z "${EU_IN:-}" ]; then
  T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT; D="$1"; shift; bad=0
  one() { # one <name> <deb>…
    local n="$1"; shift; mkdir -p "$T/$n"; for d in "$@"; do dpkg-deb -x "$d" "$T/$n"; done
    echo "$n: $(du -sm "$T/$n" | cut -f1) MB on disk"
    bwrap --bind / / --dev-bind /dev /dev --proc /proc --tmpfs "$HOME" --tmpfs /tmp --tmpfs "/run/user/$(id -u)" --tmpfs /run/dbus --tmpfs /run/systemd --ro-bind "$REPO" "$REPO" --ro-bind "$T/$n/opt" /opt --unshare-net --unshare-pid --die-with-parent \
      --clearenv --setenv PATH /usr/bin:/bin --setenv HOME "$HOME" --setenv USER "$USER" --setenv LANG C.UTF-8 --setenv XDG_RUNTIME_DIR "/run/user/$(id -u)" --setenv EU_JOB 1 --setenv EU_SHELL_LOG "${EU_SHELL_LOG:-}" --setenv EU_IN "$n" --chdir / \
      dbus-run-session -- "$HERE/test.sh" 2>/dev/null || bad=1
    rm -rf "${T:?}/$n"
  }
  one shared "$D"/*.deb
  [ $# = 0 ] || one whole "$@"
  exit $bad
fi
chmod 700 "$XDG_RUNTIME_DIR"
# a system bus of its own, with nobody on it: the computer itself is out of reach from in here
dbus-daemon --session --fork --nopidfile --address=unix:path=/run/dbus/system_bus_socket >/dev/null 2>&1
GSETTINGS_BACKEND=memory XDG_SESSION_TYPE=wayland XDG_CURRENT_DESKTOP=GNOME gnome-shell --headless --wayland --virtual-monitor 1600x1000 --wayland-display eu-s >/tmp/shell.log 2>&1 &
sleep 6; [ -z "${EU_SHELL_LOG:-}" ] || tail -n 12 /tmp/shell.log >&2
export DISPLAY="$(sed -n 's/.*public X11 display \(:[0-9]*\).*/\1/p' /tmp/shell.log | head -1)" XAUTHORITY="$(ls "$XDG_RUNTIME_DIR"/.mutter-Xwaylandauth.* | head -1)"
python3 -I - <<'PY'
import glob, os, subprocess, sys, time
kind, up, bad = os.environ["EU_IN"], {}, 0
def cpu(pid): return sum(map(int, open(f"/proc/{pid}/stat").read().rsplit(")", 1)[1].split()[11:13])) / os.sysconf("SC_CLK_TCK")
apps = [b for b in sorted(glob.glob("/opt/*/bin/*")) if os.path.basename(b) == b.split("/")[2] != "euruntime"]
total = busy = 0
def group(some):
  global bad, total, busy
  up = {}
  for b in some:
    app = b.split("/")[2]
    log = open(f"/tmp/{app}.log", "w+"); p = subprocess.Popen([b], stdout=log, stderr=subprocess.STDOUT)
    # up once it has worked and then rested for a second and a half, however long the computer takes
    was, rest, began = 0, 0, time.time()
    while p.poll() is None and time.time() - began < 60 and rest < 3:
        time.sleep(0.5); now = cpu(p.pid); rest = rest + 1 if now > 1 and now - was < 0.1 else 0; was = now
    up[app] = (p, log, was)
  time.sleep(3)
  for app, (p, log, c) in up.items():
    log.seek(0); said = log.read(); on = p.poll() is None
    maps = open(f"/proc/{p.pid}/maps").read() if on else ""
    pss = sum(int(l.split()[1]) for l in open(f"/proc/{p.pid}/smaps_rollup") if l.startswith("Pss:")) // 1024 if on else 0
    wrong = [l for l in said.splitlines() if "Error" in l or "Exception" in l]
    ok = on and not wrong and (kind != "shared" or ("family.jsa" in maps and "/runtime/lib/" in maps and "/opt/euruntime/" in maps))
    bad |= not ok; total += pss; busy += c
    print(f"  {'ok  ' if ok else 'FAIL'} {app:12} {pss:4} MB, {c:.1f} s of work to start{'' if ok else ': ' + ('ended' if not on else 'archive not used' if not wrong else wrong[0][:200])}")
  for p, *_ in up.values(): p.terminate()
  for p, *_ in up.values(): p.wait()
for i in range(0, len(apps), 4): group(apps[i:i + 4])
print(f"  {kind}: {len(apps)} apps, {total} MB together, {busy:.0f} s of work to start them")
sys.exit(bad)
PY
