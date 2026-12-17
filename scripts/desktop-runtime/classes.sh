#!/usr/bin/env bash
# The list of classes the shared runtime keeps ready (classes.txt; docs/SHARED_RUNTIME.md): what the family's apps load of
# Java and of the common libraries as they start. Made again when the libraries change; never needed for a build to work.
#   scripts/desktop-runtime/classes.sh <app.deb>…
# Each app runs for a moment as packaged, on an invisible screen, with an EMPTY home in memory and no network: nothing of
# the person's is seen.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; REPO="$(cd "$HERE/../.." && pwd)"
if [ -z "${EU_JOB:-}" ]; then exec "$REPO/scripts/eu-run" --heavy --mem 5G --hours 1 eu-classes -- "$0" "$@"; fi
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT; mkdir "$T/out"
for deb in "$@"; do
  app="$(dpkg-deb -f "$deb" Package)"; rm -rf "$T/in"; dpkg-deb -x "$deb" "$T/in"
  bwrap --bind / / --dev-bind /dev /dev --proc /proc --tmpfs "$HOME" --tmpfs /tmp --tmpfs "/run/user/$(id -u)" --tmpfs /run/dbus --tmpfs /run/systemd --tmpfs /opt --ro-bind "$T/in/opt/$app" "/opt/$app" \
    --bind "$T/out" /mnt --unshare-net --unshare-pid --die-with-parent --clearenv --setenv PATH /usr/bin:/bin --setenv HOME "$HOME" --setenv USER "$USER" --setenv LANG C.UTF-8 \
    --setenv XDG_RUNTIME_DIR "/run/user/$(id -u)" --setenv APP "$app" --chdir / dbus-run-session -- bash -c '
      chmod 700 "$XDG_RUNTIME_DIR"
      # a system bus of its own, with nobody on it: the computer itself is out of reach from in here
      dbus-daemon --session --fork --nopidfile --address=unix:path=/run/dbus/system_bus_socket >/dev/null 2>&1
      GSETTINGS_BACKEND=memory XDG_SESSION_TYPE=wayland XDG_CURRENT_DESKTOP=GNOME gnome-shell --headless --wayland --virtual-monitor 1400x900 --wayland-display eu-c >/tmp/shell.log 2>&1 &
      sleep 6
      cp /tmp/shell.log /mnt/; export DISPLAY="$(sed -n "s/.*public X11 display \(:[0-9]*\).*/\1/p" /tmp/shell.log | head -1)" XAUTHORITY="$(ls "$XDG_RUNTIME_DIR"/.mutter-Xwaylandauth.* | head -1)"
      JAVA_TOOL_OPTIONS="-Xshare:off -XX:DumpLoadedClassList=/mnt/$APP.txt" timeout 25 "/opt/$APP/bin/$APP" >"/mnt/$APP.log" 2>&1; true' 2>/dev/null || true
  [ -s "$T/out/$app.txt" ] || { echo "$app said nothing: $(tail -n 5 "$T/out/$app.log" 2>/dev/null)" >&2; exit 1; }
  [ -z "${KEEP:-}" ] || cp "$T/out/"*.log "$KEEP/"
  echo "$app $(wc -l < "$T/out/$app.txt")"
done
# Ours are left out (they change with every build), and so are the marks one run alone has.
python3 -I - "$T/out" "$HERE/classes.txt" <<'PY'
import glob, sys
seen, out = set(), []
for f in sorted(glob.glob(sys.argv[1] + "/*.txt")):
    for l in open(f, encoding="utf-8"):
        l = l.rstrip("\n")
        if l.startswith("#") or "eumeter" in l or " id: " in l: continue
        if l not in seen: seen.add(l); out.append(l)
open(sys.argv[2], "w", encoding="utf-8").write("# made by classes.sh\n" + "\n".join(out) + "\n")
print("classes.txt", len(out))
PY
