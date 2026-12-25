#!/usr/bin/env bash
# The add-ons' checks (docs/EUREFERENCES.md "The add-ons"). A few minutes; nothing fetched, nothing installed.
#   eureferences/addins/tests/run.sh
#   1. build.sh (the rules compiled, both add-ons assembled), and once for https://localhost:3000/
#   2. rules.test.mjs  the compiled rules against the JVM's, the core's own made-up fixtures (needs
#                       `scripts/gb :eureferences-core:jar` first)
#   3. static_test.py  the manifest, the Docs project's scopes, the pages' addresses
#   4. panes.mjs       both panes in a headless Chrome with every address but this machine refused, against stand-ins
#                       for Word and Google Docs
# Runs inside scripts/eu-run (it puts itself there), so Chrome and the JVM helper end with it.
set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; ADD="$(dirname "$HERE")"; REPO="$(cd "$ADD/../.." && pwd)"
[ -n "${EU_JOB:-}" ] || exec "$REPO/scripts/eu-run" --mem 3G euref-addins-test -- "$0" "$@"
[ -f "$REPO/eureferences-core/build/libs/eureferences-core.jar" ] || { echo "run: scripts/gb :eureferences-core:jar first" >&2; exit 1; }
TMP="$(mktemp -d)"; PID=""
trap '[ -n "$PID" ] && kill $PID 2>/dev/null; wait 2>/dev/null; rm -rf "$TMP"' EXIT
bad=0
"$ADD/build.sh" "https://localhost:3000/" >/dev/null || { echo "build for localhost FAILED"; exit 1; }
python3 -I "$HERE/static_test.py" "$ADD/out" "https://localhost:3000/" || bad=1
"$ADD/build.sh" >/dev/null || { echo "build FAILED"; exit 1; }
python3 -I "$HERE/static_test.py" "$ADD/out" "https://jimbonesgit.github.io/eureferences/" || bad=1
node "$HERE/rules.test.mjs" "$REPO" || bad=1

# serve-local.sh: its own certificate (here in a throwaway folder), the pane and manifest served over https
SPORT=3917
EU_PORT=$SPORT EU_CERT_DIR="$TMP/cert" "$ADD/serve-local.sh" >"$TMP/serve.log" 2>&1 &
SPID=$!
ok=0
for i in $(seq 1 100); do
  if curl -s --max-time 2 --cacert "$TMP/cert/eureferences-local-ca.crt" -o "$TMP/pane.html" "https://localhost:$SPORT/taskpane.html" 2>/dev/null; then ok=1; break; fi
  sleep 0.3
done
# (the manifest goes to a file first: a grep that has found its line leaves, and under pipefail the curl it cut off would fail the check)
[ $ok = 1 ] && curl -s --max-time 10 --cacert "$TMP/cert/eureferences-local-ca.crt" -o "$TMP/manifest.xml" "https://localhost:$SPORT/manifest.xml"
if [ $ok = 1 ] && grep -q 'id="eu-pane"' "$TMP/pane.html" && grep -q "https://localhost:$SPORT/taskpane.html" "$TMP/manifest.xml"; then
  echo "serve-local: the pane and its manifest served over https, trusted through its own authority"
else echo "FAIL serve-local"; cat "$TMP/serve.log"; bad=1; fi
kill $SPID 2>/dev/null; wait $SPID 2>/dev/null
"$ADD/build.sh" >/dev/null || { echo "build FAILED"; exit 1; }

# the pages for the panes: the real files, the stand-ins in place of Office.js and of Apps Script
OUT="$ADD/out"; P="$TMP/pages"; mkdir -p "$P"
cp "$OUT/rules/eureferences.js" "$OUT/styles.js" "$ADD/pane/pane.js" "$ADD/pane/pane.css" "$ADD/word/word-host.js" "$HERE/fake-word.js" "$HERE/fake-docs.js" "$P/"
cp "$OUT/gdocs/Code.gs" "$P/Code.js"
cat > "$P/word.html" <<'HTML'
<!DOCTYPE html><html><head><meta charset="utf-8"><link rel="stylesheet" href="pane.css">
<script src="fake-word.js"></script><script src="eureferences.js"></script><script src="styles.js"></script><script src="word-host.js"></script></head>
<body><div id="eu-pane"></div><script src="pane.js"></script></body></html>
HTML
python3 - "$OUT/gdocs/Sidebar.html" "$P/docs.html" <<'PY'
import sys
s = open(sys.argv[1], encoding="utf-8").read()
assert s.count("<head>") == 1
open(sys.argv[2], "w", encoding="utf-8").write(s.replace("<head>", '<head><script src="fake-docs.js"></script><script src="Code.js"></script>', 1))
PY
MakeCsl() { "${EU_JAVA:-/home/jim/Downloads/android-studio-panda4-patch1-linux/android-studio/jbr/bin/java}" -cp "$REPO/eureferences-core/build/libs/eureferences-core.jar:$(ls ~/.gradle/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib/2.0.21/*/kotlin-stdlib-2.0.21.jar | head -1)" "$HERE/MakeCsl.java"; }
python3 - "$REPO" "$TMP/lib" <<'PY'
import re, sys
s = open(sys.argv[1] + "/eureferences-core/src/test/kotlin/com/eumeter/eureferences/Samples.kt", encoding="utf-8").read()
open(sys.argv[2] + ".bib", "w", encoding="utf-8").write(re.search(r'const val BIB = """(.*?)"""', s, re.S).group(1))
PY
mkdir -p "$TMP/libdir"; MakeCsl < "$TMP/lib.bib" | python3 -c "import sys; sys.stdout.write(sys.stdin.read().split('\0')[0])" > "$TMP/libdir/library.json"

CHROME="$(command -v google-chrome || command -v chromium || command -v chromium-browser)" || { echo "no Chrome or Chromium for the panes" >&2; exit 1; }
export CDP_PORT="${CDP_PORT:-9393}"
"$CHROME" --headless=new --no-first-run --disable-gpu --disable-extensions --disable-background-networking --disable-component-update \
  --disable-sync --allow-file-access-from-files --host-resolver-rules="MAP * ~NOTFOUND , EXCLUDE 127.0.0.1" \
  --user-data-dir="$TMP/profile" --remote-debugging-port="$CDP_PORT" about:blank >"$TMP/chrome.log" 2>&1 &
PID=$!
node "$HERE/panes.mjs" "$P" "$TMP/libdir/library.json" || bad=1
[ $bad = 0 ] && echo "add-on checks: all passed" || echo "add-on checks: FAILED"
exit $bad
