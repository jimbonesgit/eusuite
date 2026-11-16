#!/usr/bin/env bash
# Opens a page of the real app (served with the baked food layer) in headless Chrome
# and keeps it up for tests/cdp.py.   usage: tests/harness.sh start '<path#hash>' | stop
# e.g. tests/harness.sh start 'web/index.html#v=51.34,12.375,15'; CDP_PORT=9340 tests/cdp.py 'document.title'
ROOT="$(cd "$(dirname "$0")/.." && pwd)"; PIDF=/tmp/eumaps-harness.pids
case "$1" in
  start)
    "$0" stop >/dev/null 2>&1
    python3 "$ROOT/tests/serve.py" 8770 & SRV=$!
    CHROME="$(command -v google-chrome || command -v chromium || command -v chromium-browser)"
    PROFILE="$(mktemp -d)"
    "$CHROME" --headless=new --user-data-dir="$PROFILE" --enable-unsafe-swiftshader --no-sandbox --no-first-run --disable-extensions \
      --window-size=390,844 --remote-debugging-port=9340 "http://127.0.0.1:8770/${2:-web/index.html}" >/dev/null 2>&1 & BR=$!
    echo "$SRV $BR $PROFILE" > $PIDF
    for _ in $(seq 1 40); do curl -s -o /dev/null http://127.0.0.1:9340/json && break; sleep 0.25; done ;;
  stop) [ -f $PIDF ] && { read SRV BR PROFILE < $PIDF; kill $SRV $BR 2>/dev/null; sleep 0.3; rm -rf "$PROFILE" $PIDF; } ;;
esac
