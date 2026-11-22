#!/usr/bin/env bash
# The new tab's page (layer/newtab), driven in a headless Chrome/Chromium with a
# stand-in for eubrowser (tests/newtab_page_test.html). eubrowser itself is
# neither needed nor started. Serves this folder on 127.0.0.1 only.
#
#   tests/newtab_page_test.sh                 run the checks
#   tests/newtab_page_test.sh shot OUT.png ['show&all&arranging'] [dark]   a picture of the page
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
CHROME="$(command -v google-chrome || command -v chromium || command -v chromium-browser)" || { echo "no Chrome/Chromium to run the page in" >&2; exit 2; }
# A port nobody is using (a fixed one once belonged to another test running at the same time,
# and this then "tested" that test's server).
PORT="$(python3 -c 'import socket; s = socket.socket(); s.bind(("127.0.0.1", 0)); print(s.getsockname()[1])')"
python3 -m http.server "$PORT" --bind 127.0.0.1 --directory "$ROOT" >/dev/null 2>&1 & SRV=$!
PROFILE="$(mktemp -d)"
trap 'kill $SRV 2>/dev/null; rm -rf "$PROFILE"' EXIT
for _ in $(seq 1 40); do curl -s -o /dev/null "http://127.0.0.1:$PORT/" && break; sleep 0.1; done
kill -0 "$SRV" 2>/dev/null && curl -sf -o /dev/null "http://127.0.0.1:$PORT/tests/newtab_page_test.html" || { echo "could not serve $ROOT on 127.0.0.1:$PORT" >&2; exit 2; }
URL="http://127.0.0.1:$PORT/tests/newtab_page_test.html"
common=(--headless=new --user-data-dir="$PROFILE" --no-first-run --disable-extensions --disable-gpu --window-size=1280,900)

if [ "${1:-}" = "shot" ]; then
  [ "${4:-}" = "dark" ] && common+=(--force-dark-mode --blink-settings=preferredColorScheme=0)
  "$CHROME" "${common[@]}" --virtual-time-budget=3000 --screenshot="$2" "$URL?${3:-show}" >/dev/null 2>&1
  echo "$2"; exit 0
fi

out="$("$CHROME" "${common[@]}" --virtual-time-budget=20000 --dump-dom "$URL" 2>/dev/null)"
result="$(printf '%s' "$out" | python3 -c 'import sys,re,html; m=re.search(r"<pre id=\"result\">(.*?)</pre>", sys.stdin.read(), re.S); print(html.unescape(m.group(1)) if m else "FAIL the page never finished")')"
printf '%s\n' "$result" | sed 's/^/  /'
printf '%s' "$result" | tail -1 | grep -q '^PASS$'
