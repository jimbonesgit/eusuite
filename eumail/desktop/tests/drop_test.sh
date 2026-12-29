#!/usr/bin/env bash
# Files really dragged onto eumail's composer, from the programs people drag from, on an invisible desktop of its own
# (Jim, 2026-12-17: "dragging attachments still doesnt work … whether from eubrowsers downloads dropdown, or from files").
#   eumail/desktop/tests/drop_test.sh [pictures' folder]
# The installed engines (eumail's, eubrowser's) are copied in, with today's layers; eufiles is the installed one. The
# home folder in there is EMPTY and in memory, there is no network, and it all ends with the command.
#   DROP_PASTE=1: only the pasting of copied files.
#   DROP_HAND=1: instead of the test, runs each <folder>/cmd.py put there (to look into something by hand).
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; REPO="$(cd "$HERE/../../.." && pwd)"
if [ -z "${EU_JOB:-}" ]; then exec "$REPO/scripts/eu-run" --heavy --mem 8G --hours 1 eumail-drop -- "$0" "$@"; fi
if [ -z "${DROP_IN:-}" ]; then
  OUT="$(realpath -m "${1:-$(mktemp -d)}")"; mkdir -p "$OUT"
  SH="$HOME/.local/share"
  env -i PATH=/usr/bin:/bin LANG=C.UTF-8 EU_JOB=1 DROP_IN=1 ${DROP_HAND:+DROP_HAND=1} ${DROP_PASTE:+DROP_PASTE=1} USER="$USER" HOME="$HOME" \
    unshare --user --map-current-user --keep-caps --net \
    sh -c 'ip link set lo up; exec setpriv --ambient-caps=-all --inh-caps=-all bwrap "$@"' _ --unshare-pid --die-with-parent --bind / / --dev-bind /dev /dev --proc /proc --tmpfs "$HOME" --tmpfs /tmp --tmpfs "/run/user/$(id -u)" --tmpfs /run/dbus --tmpfs /run/systemd \
      --ro-bind "$REPO" "$REPO" --bind "$OUT" /tmp/out --ro-bind "$SH/eumail/thunderbird" /tmp/engine-tb --ro-bind "$SH/eubrowser/firefox" /tmp/engine-fx \
      --setenv XDG_RUNTIME_DIR "/run/user/$(id -u)" --chdir / dbus-run-session -- "$HERE/drop_test.sh"; exit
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
python3 "$HERE/drop_desktop.py"
