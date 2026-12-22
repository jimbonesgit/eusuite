#!/usr/bin/env bash
# HOW LONG EUFILES TAKES TO OPEN A FOLDER, measured (Jim, 2026-12-21: "opens quite slowly in many cases, like opening a
# download location from eubrowser"): from the ask to the folder's rows being drawn, on an invisible desktop of its own.
#   eufiles-desktop/tests/open_time_test.sh <folder for what it writes> <folder with bin/eufiles>…   (default: /opt/eufiles)
# Each copy of eufiles named is started the ways it is really started: by its command with a folder, and by the bus for
# another program's "Show in folder" (org.freedesktop.FileManager1, as eubrowser asks), with no eufiles running (cold) and
# with a window already open (warm). The home in there is EMPTY and in memory, with a made-up Downloads of 3000 files;
# no network; it all ends with the command. Builds with EUFILES_MARKS say each moment of their start (StartMarks).
#   EU_SCALE=2: a dense screen as Jim's.   RUNS=5: how many times each is measured (the middle one is given).
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; REPO="$(cd "$HERE/../.." && pwd)"
if [ -z "${EU_JOB:-}" ]; then exec "$REPO/scripts/eu-run" --heavy --mem 6G --hours 1 eufiles-open -- "$0" "$@"; fi
if [ -z "${OPEN_IN:-}" ]; then
  OUT="$(realpath -m "${1:-$(mktemp -d)}")"; mkdir -p "$OUT"; shift || true
  [ $# -gt 0 ] || set -- /opt/eufiles
  binds=(); n=0
  for a in "$@"; do n=$((n + 1)); binds+=(--ro-bind "$(realpath "$a")" "/tmp/app/$n-$(basename "$(realpath "$a")")"); done
  env -i PATH=/usr/bin:/bin LANG=C.UTF-8 EU_JOB=1 OPEN_IN=1 RUNS="${RUNS:-5}" ${EU_SCALE:+EU_SCALE=$EU_SCALE} USER="$USER" HOME="$HOME" \
    unshare --user --map-current-user --keep-caps --net \
    sh -c 'ip link set lo up; exec setpriv --ambient-caps=-all --inh-caps=-all bwrap "$@"' _ --unshare-pid --die-with-parent --bind / / --dev-bind /dev /dev --proc /proc --tmpfs "$HOME" --tmpfs /tmp --tmpfs "/run/user/$(id -u)" --tmpfs /run/dbus --tmpfs /run/systemd \
      --ro-bind "$REPO" "$REPO" --bind "$OUT" /tmp/out "${binds[@]}" \
      --setenv XDG_RUNTIME_DIR "/run/user/$(id -u)" --chdir / dbus-run-session -- "$HERE/open_time_test.sh"; exit
fi
chmod 700 "$XDG_RUNTIME_DIR"
dbus-daemon --session --fork --nopidfile --address=unix:path=/run/dbus/system_bus_socket >/dev/null 2>&1
mkdir -p "$HOME/.config/glib-2.0/settings"
printf "[org/gnome/shell]\nwelcome-dialog-last-shown-version='99'\n" > "$HOME/.config/glib-2.0/settings/keyfile"
S="${EU_SCALE:-1}"
[ "$S" = 1 ] || printf "[org/gnome/mutter]\nexperimental-features=['scale-monitor-framebuffer', 'xwayland-native-scaling']\n" >> "$HOME/.config/glib-2.0/settings/keyfile"
export GSETTINGS_BACKEND=keyfile XDG_SESSION_TYPE=wayland XDG_CURRENT_DESKTOP=GNOME
gnome-shell --headless --wayland --unsafe-mode --virtual-monitor "$((1600 * S))x$((1000 * S))" --wayland-display eu-t > /tmp/out/shell.log 2>&1 &
sleep 7
[ "$S" = 1 ] || { python3 "$HERE/set_scale.py" "$S"; sleep 3; }
export WAYLAND_DISPLAY=eu-t DISPLAY="$(sed -n 's/.*public X11 display \(:[0-9]*\).*/\1/p' /tmp/out/shell.log | head -1)"
export XAUTHORITY="$(ls "$XDG_RUNTIME_DIR"/.mutter-Xwaylandauth.* | head -1)"
[ "$S" = 1 ] || { /usr/libexec/gsd-xsettings >/tmp/out/xsettings.log 2>&1 & sleep 4; }
python3 "$HERE/open_time.py"
