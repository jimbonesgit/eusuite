#!/usr/bin/env bash
# euoffice as built (desktop/out/stage) with a stand-in Zotero, in a network of its own: neither the person's Zotero
# nor any other computer can be reached from it. Private home, buses and an invisible GNOME; nothing is installed.
#   EUZ_DIST=folder: another built page in place of the packaged one
#   EUZ_TIME=seconds: how long the script may take (120)
#   euoffice/tests/zotero/run.sh <script.mjs> [document]      the script drives the page over DevTools (../live/cdp.mjs)
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; REPO="$(cd "$HERE/../../.." && pwd)"
if [ -z "${EU_JOB:-}" ]; then exec "$REPO/scripts/eu-run" --mem 5G --hours 1 euoffice-zotero -- "$0" "$@"; fi
if [ -z "${EUZ_NET:-}" ]; then
  export EUZ_NET=1 EUZ="$(mktemp -d "${TMPDIR:-/tmp}/euz.XXXXXX")"
  trap 'rm -rf "$EUZ"' EXIT
  mkdir -p "$EUZ"/{home/Zotero/styles,run,tmp}; cp "$HERE/apa.csl" "$EUZ/home/Zotero/styles/"; chmod 700 "$EUZ/run"; [ -n "${2:-}" ] && cp "$2" "$EUZ/home/doc.${2##*.}"
  env -u DBUS_SESSION_BUS_ADDRESS -u DISPLAY -u WAYLAND_DISPLAY -u XAUTHORITY \
    HOME="$EUZ/home" XDG_RUNTIME_DIR="$EUZ/run" XDG_CONFIG_HOME="$EUZ/home/.config" XDG_DATA_HOME="$EUZ/home/.local/share" XDG_CACHE_HOME="$EUZ/home/.cache" XDG_STATE_HOME="$EUZ/home/.local/state" \
    unshare --user --map-current-user --keep-caps --net dbus-run-session -- "$0" "$@"
  exit
fi
ip link set lo up
node "$HERE/fake.mjs" > "$EUZ/zotero.log" & 
gnome-shell --headless --wayland --no-x11 --virtual-monitor 1600x1000 --wayland-display eu-z > "$EUZ/shell.log" 2>&1 &
sleep 6
export WAYLAND_DISPLAY=eu-z QT_QPA_PLATFORM=wayland QTWEBENGINE_REMOTE_DEBUGGING=9333 COOL_NO_AUTOSAVE=1 SAL_LOG=-INFO-WARN TMPDIR="$EUZ/tmp"
setpriv --ambient-caps=-all --inh-caps=-all bwrap --bind / / --dev-bind /dev /dev --proc /proc --bind "$REPO/euoffice/desktop/out/stage/opt/euoffice" /opt/euoffice ${EUZ_DIST:+--bind "$EUZ_DIST" /opt/euoffice/share/coolwsd/browser/dist} \
  /opt/euoffice/bin/euoffice "$EUZ/home/doc.${2##*.}" > "$EUZ/app.log" 2>&1 &
sleep "${EUZ_WAIT:-22}"
export EUZ_DOC="$EUZ/home/doc.${2##*.}"
timeout "${EUZ_TIME:-120}" node "$1" || { echo "--- app"; tail -5 "$EUZ/app.log"; }
[ -z "${EUZ_LOG:-}" ] || cp "$EUZ/app.log" "$EUZ_LOG"
echo "--- what Zotero was asked"; cat "$EUZ/zotero.log"
