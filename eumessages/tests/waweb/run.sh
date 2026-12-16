#!/usr/bin/env bash
# The script eumessages puts into WhatsApp's web page (src/main/assets/waweb.js), driven against a STAND-IN page
# (page.html) in a private headless Chrome of a phone's width. Contacts nobody; run it through scripts/eu-run:
#   scripts/eu-run waweb -- eumessages/tests/waweb/run.sh
# It proves the rules (never the wrong chat, never twice, one pane at a time), NOT that WhatsApp's page has this
# shape today: that is only seen with a linked account.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
CHROME="$(command -v google-chrome || command -v chromium || command -v chromium-browser)" || { echo "no Chrome to run the page in" >&2; exit 2; }
PROFILE="$(mktemp -d)"; trap 'rm -rf "$PROFILE"' EXIT
out="$("$CHROME" --headless=new --user-data-dir="$PROFILE" --no-first-run --disable-extensions --disable-gpu --disable-background-networking \
  --host-resolver-rules="MAP * ~NOTFOUND" --window-size=500,900 --virtual-time-budget=60000 --dump-dom "file://$HERE/page.html" 2>/dev/null)"
printf '%s' "$out" | python3 -c 'import sys,re,html; m=re.search(r"<pre id=\"result\">(.*?)</pre>", sys.stdin.read(), re.S); t=html.unescape(m.group(1)) if m else ""; print(t or "FAIL the page never finished"); sys.exit(0 if t.endswith("PASS") else 1)'
