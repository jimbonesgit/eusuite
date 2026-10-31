#!/usr/bin/env bash
# Runs tests/app.test.html (the UI smoke test) in headless Chrome. That test is
# async and long, and --dump-dom returns at the load event, before it finishes —
# so Chrome runs with a debugging port and we poll the page title, where the
# test writes PASS/FAIL (and, on failure, the failing checks).
# Usage: tests/run_app_test.sh            Needs: python3, google-chrome or chromium.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PORT="${PORT:-8766}"
DBG="${DBG:-9333}"
CHROME="$(command -v google-chrome || command -v chromium || command -v chromium-browser || true)"
if [ -z "$CHROME" ]; then echo "no chrome/chromium found"; exit 2; fi
PROFILE="$(mktemp -d)"

python3 -m http.server "$PORT" --bind 127.0.0.1 --directory "$ROOT" >/dev/null 2>&1 &
SERVER=$!
"$CHROME" --headless=new --user-data-dir="$PROFILE" --enable-unsafe-swiftshader --no-sandbox --no-first-run \
  --disable-extensions --remote-debugging-port="$DBG" "http://127.0.0.1:$PORT/tests/app.test.html" >/dev/null 2>&1 &
BROWSER=$!
trap 'kill $SERVER $BROWSER 2>/dev/null || true; sleep 0.3; rm -rf "$PROFILE" 2>/dev/null || true' EXIT

TITLE=""
for _ in $(seq 1 ${POLLS:-120}); do
  sleep 0.5
  TITLE="$(curl -s "http://127.0.0.1:$DBG/json" | python3 -c 'import json,sys
try:
    ts=[t["title"] for t in json.load(sys.stdin) if t.get("type")=="page" and "app.test" in t.get("url","")]
    print(ts[0] if ts else "")
except Exception: print("")')"
  case "$TITLE" in PASS*|FAIL*) break;; esac
done
echo "${TITLE:-NO RESULT (timed out)}" | sed 's/ || /\n  /g; s/ :: /\n  /'
case "$TITLE" in PASS*) exit 0;; *) exit 1;; esac
