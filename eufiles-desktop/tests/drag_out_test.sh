#!/usr/bin/env bash
# Files really dragged OUT of eufiles into other programs, on an invisible desktop of its own (Jim, 2026-12-18:
# "eufiles drag and drop to attach ? like i tried in a whatsapp doesnt work at all"): onto a web page in eubrowser
# (as WhatsApp's, which takes files dropped on it), and the same from GNOME's Files to compare.
#   eufiles-desktop/tests/drag_out_test.sh [pictures' folder]   (EUFILES=<folder with bin/eufiles>, default /opt/eufiles)
# eubrowser's installed engine is copied in with today's layer. The home in there is EMPTY and in memory, no network.
#   DROP_HAND=1: instead of the test, runs each <folder>/cmd.py put there (to look into something by hand).
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; REPO="$(cd "$HERE/../.." && pwd)"
if [ -z "${EU_JOB:-}" ]; then exec "$REPO/scripts/eu-run" --heavy --mem 8G --hours 1 eufiles-drag -- "$0" "$@"; fi
if [ -z "${DROP_IN:-}" ]; then
  OUT="$(realpath -m "${1:-$(mktemp -d)}")"; mkdir -p "$OUT"
  SH="$HOME/.local/share"
  env -i PATH=/usr/bin:/bin LANG=C.UTF-8 EU_JOB=1 DROP_IN=1 EUFILES=/tmp/eufiles ${DROP_HAND:+DROP_HAND=1} USER="$USER" HOME="$HOME" \
    unshare --user --map-current-user --keep-caps --net \
    sh -c 'ip link set lo up; exec setpriv --ambient-caps=-all --inh-caps=-all bwrap "$@"' _ --unshare-pid --die-with-parent --bind / / --dev-bind /dev /dev --proc /proc --tmpfs "$HOME" --tmpfs /tmp --tmpfs "/run/user/$(id -u)" --tmpfs /run/dbus --tmpfs /run/systemd \
      --ro-bind "$REPO" "$REPO" --bind "$OUT" /tmp/out --ro-bind "$SH/eubrowser/firefox" /tmp/engine-fx --ro-bind "${EUFILES:-/opt/eufiles}" /tmp/eufiles \
      --setenv XDG_RUNTIME_DIR "/run/user/$(id -u)" --chdir / dbus-run-session -- "$HERE/drag_out_test.sh"; exit
fi
chmod 700 "$XDG_RUNTIME_DIR"
dbus-daemon --session --fork --nopidfile --address=unix:path=/run/dbus/system_bus_socket >/dev/null 2>&1
ext="$HOME/.local/share/gnome-shell/extensions/eushell@eumeter.com"; mkdir -p "$ext" "$HOME/.config/glib-2.0/settings"
cp "$REPO/eushell/eushell@eumeter.com/"* "$ext/"
printf "[org/gnome/shell]\nenabled-extensions=['eushell@eumeter.com']\ndisable-user-extensions=false\nwelcome-dialog-last-shown-version='99'\n" > "$HOME/.config/glib-2.0/settings/keyfile"
export GSETTINGS_BACKEND=keyfile XDG_SESSION_TYPE=wayland XDG_CURRENT_DESKTOP=GNOME
gnome-shell --headless --wayland --unsafe-mode --virtual-monitor 1600x1000 --wayland-display eu-t > /tmp/out/shell.log 2>&1 &
sleep 7
export WAYLAND_DISPLAY=eu-t DISPLAY="$(sed -n 's/.*public X11 display \(:[0-9]*\).*/\1/p' /tmp/out/shell.log | head -1)"
export XAUTHORITY="$(ls "$XDG_RUNTIME_DIR"/.mutter-Xwaylandauth.* | head -1)"
python3 "$HERE/drag_out.py"
