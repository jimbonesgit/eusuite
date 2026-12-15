#!/usr/bin/env bash
# The phone's editor, checked without a phone (docs/EUOFFICE.md §19). About a minute; no build, no
# engine, nothing fetched, nothing installed.
#
#   ./run.sh [TREE]          TREE: the phone tree (default ../euoffice-collabora/android)
#   ./run.sh --apk [APK]     the page inside a built APK (default android/out/euoffice.apk)
#
# What runs: the tree's BUILT editor page (android/lib/src/release/assets/dist, written by
# android/build.sh; after a change to the layer's CSS or script alone:
#   python3 -I euoffice/android/apply.py && scripts/eu-run --heavy euoffice -- make -C TREE/browser \
#       DIST_FOLDER=TREE/android/lib/src/release/assets/dist BUNDLE=RELEASE      (a minute and a half)
# ) in a private headless Chrome set up as a phone, with a made-up kit in place of the engine
# (mock.mjs): phone.mjs (every control on the screen and touchable, looking and editing; comments
# listed, added to, resolved), pinch.mjs (the page follows two fingers and keeps their place), and
# insets.py (the laid Java keeps the page clear of the system's bars: read, not run).
# NOT covered: Android itself (the bars, the keyboard, the web view's own touch handling) and
# anything the engine draws. Only a phone shows those.
set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
TREE="$(cd "$HERE/../../../.." && pwd)/euoffice-collabora/android"
TMP="$(mktemp -d)"; DIST=""
if [ "${1:-}" = "--apk" ]; then
  APK="${2:-$HERE/../../android/out/euoffice.apk}"
  unzip -q "$APK" 'assets/dist/*' -d "$TMP/apk" || exit 1
  DIST="$TMP/apk/assets/dist"; echo "the page inside $APK"
else
  [ -n "${1:-}" ] && TREE="$(cd "$1" && pwd)"
  DIST="$TREE/android/lib/src/release/assets/dist"; echo "the page built in $TREE"
fi
[ -f "$DIST/cool.html" ] || { echo "no built page at $DIST (android/build.sh makes it)" >&2; exit 1; }
CHROME="$(command -v google-chrome || command -v chromium || command -v chromium-browser)" || { echo "no Chrome or Chromium to run the page in" >&2; exit 1; }
export CDP_PORT="${CDP_PORT:-9391}"
"$CHROME" --headless=new --no-first-run --disable-gpu --disable-extensions --disable-background-networking --disable-component-update \
  --disable-sync --allow-file-access-from-files --user-data-dir="$TMP/profile" --remote-debugging-port="$CDP_PORT" about:blank >"$TMP/chrome.log" 2>&1 &
PID=$!
trap 'kill $PID 2>/dev/null; wait $PID 2>/dev/null; rm -rf "$TMP"' EXIT
bad=0
node "$HERE/phone.mjs" "$DIST" || bad=1
node "$HERE/pinch.mjs" "$DIST" || bad=1
if [ "${1:-}" != "--apk" ]; then python3 -I "$HERE/insets.py" "$TREE" || bad=1; fi
[ $bad = 0 ] && echo "phone checks: all passed" || echo "phone checks: FAILED"
exit $bad
