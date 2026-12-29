#!/usr/bin/env bash
# Files really dragged OUT of eufiles into other programs, on an invisible desktop of its own (Jim, 2026-12-18:
# "eufiles drag and drop to attach ? like i tried in a whatsapp doesnt work at all"): onto a web page in eubrowser
# (as WhatsApp's, which takes files dropped on it), and the same from GNOME's Files to compare.
#   eufiles-desktop/tests/drag_out_test.sh [pictures' folder]   (EUFILES=<folder with bin/eufiles>, default /opt/eufiles)
# eubrowser's installed engine is copied in with today's layer. The home in there is EMPTY and in memory, no network.
#   DROP_PY=<a file>: that is run in the private desktop instead of this test (eu-desk/tests/drag_out_any_test.sh;
#     eufiles-desktop/tests/chooser_walk.py).
#   DROP_HAND=1: instead of the test, runs each <folder>/cmd.py put there (to look into something by hand).
# (dpkg's list is hidden with EUFILES: the packager's launcher asks it where /opt/eufiles keeps its Java, and would be
#  told of the installed copy, which has none of its own; the package's own files for /usr/share stand beside it)
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; REPO="$(cd "$HERE/../.." && pwd)"
if [ -z "${EU_JOB:-}" ]; then exec "$REPO/scripts/eu-run" --heavy --mem 8G --hours 1 eufiles-drag -- "$0" "$@"; fi
if [ -z "${DROP_IN:-}" ]; then
  OUT="$(realpath -m "${1:-$(mktemp -d)}")"; mkdir -p "$OUT"
  SH="$HOME/.local/share"
  env -i PATH=/usr/bin:/bin LANG=C.UTF-8 EU_JOB=1 DROP_IN=1 EUFILES=/tmp/eufiles ${DROP_HAND:+DROP_HAND=1} ${EU_SCALE:+EU_SCALE=$EU_SCALE} ${DROP_PY:+DROP_PY=$DROP_PY} USER="$USER" HOME="$HOME" \
    unshare --user --map-current-user --keep-caps --net \
    sh -c 'ip link set lo up; exec setpriv --ambient-caps=-all --inh-caps=-all bwrap "$@"' _ --unshare-pid --die-with-parent --bind / / --dev-bind /dev /dev --proc /proc --tmpfs "$HOME" --tmpfs /tmp --tmpfs "/run/user/$(id -u)" --tmpfs /run/dbus --tmpfs /run/systemd \
      --ro-bind "$REPO" "$REPO" --bind "$OUT" /tmp/out --ro-bind "$SH/eubrowser/firefox" /tmp/engine-fx --ro-bind-try "$SH/eumail/thunderbird" /tmp/engine-tb --ro-bind "${EUFILES:-/opt/eufiles}" /tmp/eufiles ${EUFILES:+--ro-bind "$EUFILES" /opt/eufiles --tmpfs /var/lib/dpkg --ro-bind "$REPO/eufiles-desktop/package/usr/share" /tmp/eu-share --setenv XDG_DATA_DIRS /tmp/eu-share:/usr/local/share:/usr/share} \
      --setenv XDG_RUNTIME_DIR "/run/user/$(id -u)" --chdir / dbus-run-session -- "$HERE/drag_out_test.sh"; exit
fi
chmod 700 "$XDG_RUNTIME_DIR"
dbus-daemon --session --fork --nopidfile --address=unix:path=/run/dbus/system_bus_socket >/dev/null 2>&1
ext="$HOME/.local/share/gnome-shell/extensions/eushell@eumeter.com"; mkdir -p "$ext" "$HOME/.config/glib-2.0/settings"
cp "$REPO/eushell/eushell@eumeter.com/"* "$ext/"
printf "[org/gnome/shell]\nenabled-extensions=['eushell@eumeter.com']\ndisable-user-extensions=false\nwelcome-dialog-last-shown-version='99'\n" > "$HOME/.config/glib-2.0/settings/keyfile"
# EU_SCALE=2: A DENSE SCREEN, AS JIM'S (2880x1800 at 2, with the two settings his session has: programs that are not
# Wayland's own, eufiles among them, then draw at the screen's own pixels and count in them). The screen is twice as
# many pixels, so every place the test presses is where it is at 1.
S="${EU_SCALE:-1}"
[ "$S" = 1 ] || printf "[org/gnome/mutter]\nexperimental-features=['scale-monitor-framebuffer', 'xwayland-native-scaling']\n" >> "$HOME/.config/glib-2.0/settings/keyfile"
export GSETTINGS_BACKEND=keyfile XDG_SESSION_TYPE=wayland XDG_CURRENT_DESKTOP=GNOME
gnome-shell --headless --wayland --unsafe-mode --virtual-monitor "$((1600 * S))x$((1000 * S))" --wayland-display eu-t > /tmp/out/shell.log 2>&1 &
sleep 7
[ "$S" = 1 ] || { python3 "$HERE/set_scale.py" "$S"; sleep 3; }
export WAYLAND_DISPLAY=eu-t DISPLAY="$(sed -n 's/.*public X11 display \(:[0-9]*\).*/\1/p' /tmp/out/shell.log | head -1)"
export XAUTHORITY="$(ls "$XDG_RUNTIME_DIR"/.mutter-Xwaylandauth.* | head -1)"
# (at a scale, what tells X programs the scale in a real session: without it eufiles would draw at 1 and be half the size)
[ "$S" = 1 ] || { /usr/libexec/gsd-xsettings >/tmp/out/xsettings.log 2>&1 & sleep 4; }
python3 "${DROP_PY:-$HERE/drag_out.py}"
