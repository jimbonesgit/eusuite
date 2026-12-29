#!/usr/bin/env bash
# The References panel in euoffice as built (desktop/out/stage), with this tree's layer laid over it (branding.js,
# branding-references.js, the door) and eureferences' own rules from the core's jar (helper.sh), in a network of its
# own: no Zotero, no other computer. Private home, buses and an invisible GNOME; nothing is installed.
#   scripts/gb :eureferences-core:jar   first
#   euoffice/tests/references/run.sh [script.mjs]       default: panel.mjs
#   EUR_HAND=1 euoffice/tests/references/run.sh "$PWD/hand.mjs"   live citations, one with words typed into it in Word
#   EUR_LONG=1 euoffice/tests/references/run.sh "$PWD/long.mjs"   a paper past what the editor hands over at once
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; REPO="$(cd "$HERE/../../.." && pwd)"
STAGE="$REPO/euoffice/desktop/out/stage/opt/euoffice"
if [ -z "${EU_JOB:-}" ]; then exec "$REPO/scripts/eu-run" --mem 5G --hours 1 euoffice-references -- "$0" "$@"; fi
if [ -z "${EUR_NET:-}" ]; then
  export EUR_NET=1 EUR="$(mktemp -d "${TMPDIR:-/tmp}/eur.XXXXXX")" EUREF_GRADLE_HOME="$HOME/.gradle"
  trap 'rm -rf "$EUR"' EXIT
  mkdir -p "$EUR"/{home,run,tmp,data}; chmod 700 "$EUR/run"
  cp "$HERE/library.json" "$EUR/data/"; python3 -I "$HERE/mkdoc.py" "$EUR/home/paper.docx" ${EUR_LONG:+long} ${EUR_HAND:+hand}
  # the built page with this tree's layer in it (the built copy's appended gallery list kept); the stage is never written
  cp -a "$STAGE/share/coolwsd/browser/dist" "$EUR/dist"
  cp "$REPO/euoffice/branding/branding.js" "$EUR/dist/branding.js"; sed -n '/^\/\* euoffice build: /,$p' "$STAGE/share/coolwsd/browser/dist/branding.js" >> "$EUR/dist/branding.js"
  cp "$REPO/euoffice/branding/branding-references.js" "$REPO/euoffice/branding/branding.css" "$EUR/dist/"
  env -u DBUS_SESSION_BUS_ADDRESS -u DISPLAY -u WAYLAND_DISPLAY -u XAUTHORITY \
    HOME="$EUR/home" XDG_RUNTIME_DIR="$EUR/run" XDG_CONFIG_HOME="$EUR/home/.config" XDG_DATA_HOME="$EUR/home/.local/share" XDG_CACHE_HOME="$EUR/home/.cache" XDG_STATE_HOME="$EUR/home/.local/state" \
    unshare --user --map-current-user --keep-caps --net dbus-run-session -- "$0" "$@"
  exit
fi
ip link set lo up
# (each "|| true": under set -e a kill that finds nothing left to end made the whole run answer 1 after a green verdict)
trap 'kill $(jobs -p) 2>/dev/null || true; sleep 2; kill -9 $(jobs -p) 2>/dev/null || true' EXIT  # the shell and the editor end here, before the folder goes
gnome-shell --headless --wayland --no-x11 --virtual-monitor 1600x1000 --wayland-display eu-r > "$EUR/shell.log" 2>&1 &
sleep 6
export WAYLAND_DISPLAY=eu-r QT_QPA_PLATFORM=wayland QTWEBENGINE_REMOTE_DEBUGGING=9333 COOL_NO_AUTOSAVE=1 SAL_LOG=-INFO-WARN TMPDIR="$EUR/tmp"
export EUOFFICE_EUREFERENCES="$HERE/helper.sh" EUREF_DATA="$EUR/data" EUR_DOC="$EUR/home/paper.docx"
D=/opt/euoffice/share/coolwsd/browser/dist
setpriv --ambient-caps=-all --inh-caps=-all bwrap --bind / / --dev-bind /dev /dev --proc /proc --bind "$STAGE" /opt/euoffice \
  --bind "$EUR/dist" $D \
  --bind "$REPO/euoffice/desktop/layer/euoffice-family.py" /opt/euoffice/lib/euoffice/euoffice-family.py \
  /opt/euoffice/bin/euoffice "$EUR_DOC" > "$EUR/app.log" 2>&1 &
sleep "${EUR_WAIT:-22}"
timeout 360 node "${1:-$HERE/panel.mjs}" || { echo "--- app"; tail -5 "$EUR/app.log"; exit 1; }
