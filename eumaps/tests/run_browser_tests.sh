#!/usr/bin/env bash
# Runs tests/run.html in headless Chrome against a local static server.
# Usage: tests/run_browser_tests.sh            (from eumaps/ or anywhere)
# Needs: python3, google-chrome or chromium.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PORT="${PORT:-8765}"
CHROME="$(command -v google-chrome || command -v chromium || command -v chromium-browser || true)"
if [ -z "$CHROME" ]; then echo "no chrome/chromium found"; exit 2; fi

python3 -m http.server "$PORT" --bind 127.0.0.1 --directory "$ROOT" >/dev/null 2>&1 &
SERVER=$!
# A profile of the test's own, as the other runners here have (2026-12-22): without one, Chrome's headless mode is
# free to use the profile of whoever runs the test.
PROFILE="$(mktemp -d)"
trap 'kill $SERVER 2>/dev/null || true; rm -rf "$PROFILE"' EXIT
for _ in $(seq 1 30); do curl -s -o /dev/null "http://127.0.0.1:$PORT/tests/run.html" && break; sleep 0.2; done

OUT="$("$CHROME" --headless=new --user-data-dir="$PROFILE" --disable-gpu --no-sandbox --no-first-run --disable-extensions \
  --host-resolver-rules="MAP * ~NOTFOUND, EXCLUDE 127.0.0.1" \
  --virtual-time-budget=20000 --run-all-compositor-stages-before-draw \
  --dump-dom "http://127.0.0.1:$PORT/tests/run.html" 2>/dev/null)"

TITLE="$(printf '%s' "$OUT" | python3 -c 'import re,sys; m=re.search(r"<title>(.*?)</title>", sys.stdin.read(), re.S); print(m.group(1).strip() if m else "NO TITLE")')"
printf '%s' "$OUT" | python3 -c 'import re,html,sys; m=re.search(r"<pre id=\"out\">(.*?)</pre>", sys.stdin.read(), re.S); print(html.unescape(m.group(1)) if m else "(no output)")'
echo "$TITLE"
case "$TITLE" in PASS*) exit 0;; *) exit 1;; esac
