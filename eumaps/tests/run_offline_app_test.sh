#!/usr/bin/env bash
# Runs a UI test page (default tests/app.test.html) against the REAL app with NO network:
#  - tests/serve.py serves the app at /web-offline/ with the MapLibre bundled for Android;
#  - Chrome is started with every host but 127.0.0.1 unresolvable, so nothing can leave
#    the machine — no tile host, no Overpass, no CDN, whatever the page asks for.
# The map then has no style and draws its dots on the plain ground (the app's own offline
# path); everything else — search, list, card, gestures — is the real thing.
# Usage: tests/run_offline_app_test.sh [page]      Needs: python3, google-chrome or chromium.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PAGE="${1:-tests/app.test.html}"
PORT="${PORT:-8767}"
DBG="${DBG:-9334}"
CHROME="$(command -v google-chrome || command -v chromium || command -v chromium-browser || true)"
if [ -z "$CHROME" ]; then echo "no chrome/chromium found"; exit 2; fi
PROFILE="$(mktemp -d)"

python3 "$ROOT/tests/serve.py" "$PORT" &
SERVER=$!
"$CHROME" --headless=new --user-data-dir="$PROFILE" --enable-unsafe-swiftshader --no-sandbox --no-first-run \
  --disable-extensions --disable-background-networking --disable-component-update --disable-sync --disable-default-apps \
  --host-resolver-rules="MAP * ~NOTFOUND, EXCLUDE 127.0.0.1" \
  --window-size=${WIN:-1000,1100} --remote-debugging-port="$DBG" "http://127.0.0.1:$PORT/$PAGE?base=/web-offline/" >/dev/null 2>&1 &
BROWSER=$!
trap 'kill $SERVER $BROWSER 2>/dev/null || true; sleep 0.3; rm -rf "$PROFILE" 2>/dev/null || true' EXIT

NAME="$(basename "$PAGE")"
TITLE=""
for _ in $(seq 1 ${POLLS:-240}); do
  sleep 0.5
  TITLE="$( (curl -s "http://127.0.0.1:$DBG/json" || true) | NAME="$NAME" python3 -c 'import json,os,sys
try:
    ts=[t["title"] for t in json.load(sys.stdin) if t.get("type")=="page" and os.environ["NAME"] in t.get("url","")]
    print(ts[0] if ts else "")
except Exception: print("")')"
  case "$TITLE" in PASS*|FAIL*) break;; esac
done
if [ -n "${SHOW:-}" ]; then CDP_PORT="$DBG" CDP_MATCH="$NAME" python3 "$ROOT/tests/cdp.py" 'document.getElementById("out").textContent' || true; fi
if [ -n "${SHOT:-}" ]; then CDP_PORT="$DBG" CDP_MATCH="$NAME" python3 "$ROOT/tests/cdp.py" --shot "$SHOT" || true; fi
echo "${TITLE:-NO RESULT (timed out)}" | sed 's/ || /\n  /g; s/ :: /\n  /'
case "$TITLE" in PASS*) exit 0;; *) exit 1;; esac
