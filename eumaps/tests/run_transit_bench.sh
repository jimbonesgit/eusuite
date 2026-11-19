#!/usr/bin/env bash
# Times the REAL baked timetables (the shelf bake/timetables/transit/) in headless Chrome on real time
# (not virtual time): load, journeys, arrive-by, a list's worth of rows. Bake first:
# bake/bake_transit.py (docs/TRANSIT_PLAN.md › Built). Every outside host is unresolvable for the
# browser; nothing leaves the machine.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PORT="${PORT:-8767}"; CDP=9347
CHROME="$(command -v google-chrome || command -v chromium || command -v chromium-browser || true)"
[ -z "$CHROME" ] && { echo "no chrome/chromium found"; exit 2; }
python3 -m http.server "$PORT" --bind 127.0.0.1 --directory "$ROOT" >/dev/null 2>&1 &
SERVER=$!
PROFILE="$(mktemp -d)"
"$CHROME" --headless=new --user-data-dir="$PROFILE" --disable-gpu --no-sandbox --no-first-run --disable-extensions \
  --host-resolver-rules="MAP * ~NOTFOUND, EXCLUDE 127.0.0.1" --enable-precise-memory-info \
  --remote-debugging-port=$CDP "http://127.0.0.1:$PORT/tests/transit.bench.html" >/dev/null 2>&1 &
BR=$!
trap 'kill $SERVER $BR 2>/dev/null || true; sleep 0.3; rm -rf "$PROFILE"' EXIT
for _ in $(seq 1 40); do curl -s -o /dev/null http://127.0.0.1:$CDP/json && break; sleep 0.25; done
for _ in $(seq 1 240); do
  T="$(CDP_PORT=$CDP CDP_MATCH=transit.bench python3 "$ROOT/tests/cdp.py" 'document.title' 2>/dev/null || true)"
  case "$T" in PASS*|FAIL*) break;; esac; sleep 0.5
done
CDP_PORT=$CDP CDP_MATCH=transit.bench python3 "$ROOT/tests/cdp.py" "document.getElementById('out').textContent"
echo "$T"
