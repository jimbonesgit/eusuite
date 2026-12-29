#!/usr/bin/env bash
# HOW LONG A DESKTOP APP TAKES TO START, measured (Jim, 2026-12-28: "eufiles, eusafe, others are really really slow to
# load and start"): from the command to its window drawn, and to the screen standing still, on an invisible desktop of
# its own.
#   scripts/desktop-runtime/start-time.sh <folder for what it writes> <name>=<folder with bin/<app>>…
#     e.g.  start-time.sh /tmp/t installed=/opt/eufiles new=$HOME/.cache/eu-speed/stage/new/eufiles
# The home in there is EMPTY and in memory, with made-up things of a lived-in size (start_time.py); no network; it all
# ends with the command. Judged alone: it takes the machine's whole turn (eu-run --alone), minutes only.
#   RUNS=5: how many starts of each are measured (the middle one is given).
#   EU_VAULT, EU_RECORD: a made-up eusafe home and a made-up eumeter record, copied in (start_time.py says how they are made).
#   EU_SCALE=2: a dense screen as Jim's.   ST_ONLY="eufiles eusafe": only those apps (or names).
#   EU_DETAIL=1: one more start of each with Java telling which classes it read from where (classes-<name>.txt).
#   EU_STACKS=1: what the app's threads were doing, every 15 ms (in its .log).
#   EU_MAX=1: the windows were left as large as the screen (else moved and left there).
#   EU_LOOK=1: what the screen showed from the window made on, picture after picture (look/<start>/<ms>.png; its times are no figures).
#   EU_REST=10: what the window costs once it stands and nobody touches it, over so many seconds, in front and put away.
#   EU_SOFT=1: the app draws without the graphics card (else it may use the computer's, through the invisible desktop).
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; REPO="$(cd "$HERE/../.." && pwd)"
if [ -z "${EU_JOB:-}" ]; then exec "$REPO/scripts/eu-run" --alone --mem 7G --hours 1 start-time -- "$0" "$@"; fi
if [ -z "${ST_IN:-}" ]; then
  OUT="$(realpath -m "$1")"; mkdir -p "$OUT"; shift
  binds=()
  for a in "$@"; do
    n="${a%%=*}"; d="$(realpath "${a#*=}")"; [ -x "$d/bin/$(basename "$d")" ] || { echo "$d has no bin/$(basename "$d")" >&2; exit 2; }
    # (never under /opt in there: the computer's updater takes a program under /opt/<app>/ for the installed one, running)
    binds+=(--ro-bind "$d" "/tmp/opt/$n/$(basename "$d")")
  done
  for v in EU_VAULT EU_RECORD; do [ -z "${!v:-}" ] || binds+=(--ro-bind "$(realpath "${!v}")" "/tmp/in/$v"); done
  [ -d /opt/euruntime ] && binds+=(--ro-bind /opt/euruntime /opt/euruntime)
  env -i PATH=/usr/bin:/bin LANG=C.UTF-8 EU_JOB=1 ST_IN=1 RUNS="${RUNS:-5}" EU_DETAIL="${EU_DETAIL:-}" ST_ONLY="${ST_ONLY:-}" EU_LOOK="${EU_LOOK:-}" EU_STACKS="${EU_STACKS:-}" EU_MAX="${EU_MAX:-}" EU_REST="${EU_REST:-}" ${EU_SOFT:+LIBGL_ALWAYS_SOFTWARE=1} ${EU_SCALE:+EU_SCALE=$EU_SCALE} USER="$USER" HOME="$HOME" \
    unshare --user --map-current-user --keep-caps --net \
    sh -c 'ip link set lo up; exec setpriv --ambient-caps=-all --inh-caps=-all bwrap "$@"' _ --unshare-pid --die-with-parent --bind / / --dev-bind /dev /dev --proc /proc --tmpfs "$HOME" --tmpfs /tmp --tmpfs "/run/user/$(id -u)" --tmpfs /run/dbus --tmpfs /run/systemd --tmpfs /var/lib/dpkg --tmpfs /opt \
      --ro-bind "$REPO" "$REPO" --bind "$OUT" /tmp/out "${binds[@]}" \
      --setenv XDG_RUNTIME_DIR "/run/user/$(id -u)" --chdir / dbus-run-session -- "$HERE/start-time.sh"; exit
fi
chmod 700 "$XDG_RUNTIME_DIR"
# a system bus of its own, with nobody on it: the computer itself is out of reach from in here
dbus-daemon --session --fork --nopidfile --address=unix:path=/run/dbus/system_bus_socket >/dev/null 2>&1
mkdir -p "$HOME/.config/glib-2.0/settings"
printf "[org/gnome/shell]\nwelcome-dialog-last-shown-version='99'\n" > "$HOME/.config/glib-2.0/settings/keyfile"
export GSETTINGS_BACKEND=keyfile XDG_SESSION_TYPE=wayland XDG_CURRENT_DESKTOP=GNOME
S="${EU_SCALE:-1}"
[ "$S" = 1 ] || printf "[org/gnome/mutter]\nexperimental-features=['scale-monitor-framebuffer', 'xwayland-native-scaling']\n" >> "$HOME/.config/glib-2.0/settings/keyfile"
gnome-shell --headless --wayland --unsafe-mode --virtual-monitor "$((1600 * S))x$((1000 * S))" --wayland-display eu-t > /tmp/out/shell.log 2>&1 &
sleep 7
[ "$S" = 1 ] || { python3 "$REPO/eufiles-desktop/tests/set_scale.py" "$S"; sleep 3; }
export WAYLAND_DISPLAY=eu-t DISPLAY="$(sed -n 's/.*public X11 display \(:[0-9]*\).*/\1/p' /tmp/out/shell.log | head -1)"
export XAUTHORITY="$(ls "$XDG_RUNTIME_DIR"/.mutter-Xwaylandauth.* | head -1)"
[ "$S" = 1 ] || { /usr/libexec/gsd-xsettings >/tmp/out/xsettings.log 2>&1 & sleep 4; }
python3 -I "$HERE/start_time.py"
