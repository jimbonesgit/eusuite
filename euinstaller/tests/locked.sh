#!/usr/bin/env bash
# An update goes on with the screen locked (docs/EUINSTALLER.md, "With the screen locked"), on an emulator in airplane
# mode, the list and the file over `adb reverse`. The file comes slowly (some 40 s) and its connection is cut once.
#   scripts/eu-run --alone --mem 9G --hours 1 euinstaller-locked -- euinstaller/tests/locked.sh
# Needs: scripts/gb :euinstaller:assembleDebug :eumusic:assembleDebug :eumusic:assembleRelease (built together).
# NOT seen here: Android starting the job by itself. The job waits for a network and airplane mode has none, so it is
# looked at as Android keeps it, then started by hand (`cmd jobscheduler run -f`).
set -uo pipefail
cd "$(dirname "$0")/../.."
S=emulator-5594; A="$HOME/Android/Sdk/platform-tools/adb -s $S"; PORT=8767; ME=com.eumeter.euinstaller; APP=com.eumeter.eumusic
T=$(mktemp -d "${TMPDIR:-/tmp}/euinstaller-locked.XXXXXX"); REL=$T/rel; mkdir -p "$REL"; EMU=""; WEB=""
cleanup() { [ -n "$WEB" ] && kill "$WEB" 2>/dev/null; [ -n "$EMU" ] && { $A emu kill >/dev/null 2>&1; sleep 3; kill "$EMU" 2>/dev/null; }; rm -rf "$T"; }
trap cleanup EXIT
fail=0; ok() { echo "  ok   $*"; }; bad() { echo "  FAIL $*"; fail=1; }
O=build/outputs/apk; DAY=$(date +%F)
scripts/release/family-sign.sh euinstaller/$O/debug/euinstaller-debug.apk "$T/euinstaller.apk" >/dev/null
scripts/release/family-sign.sh eumusic/$O/debug/eumusic-debug.apk "$T/old.apk" >/dev/null
scripts/release/family-sign.sh eumusic/$O/release/eumusic-release.apk "$REL/eumusic-$DAY.apk" >/dev/null
touch -d '+10 minutes' "$REL"/*.apk
scripts/release/make-index.py "$REL" test --base "http://127.0.0.1:$PORT/" >/dev/null || { echo "NOT RUN: no list"; exit 1; }
cat > "$T/slow.py" <<'P'
import http.server, os, sys, time
root, cut = sys.argv[2], [True]
class H(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        p = os.path.join(root, os.path.basename(self.path))
        if not os.path.isfile(p): self.send_error(404); return
        d = open(p, 'rb').read(); r = self.headers.get('Range'); a = int(r[6:-1]) if r else 0
        self.send_response(206 if r else 200); self.send_header('Content-Length', str(len(d) - a)); self.end_headers()
        if not p.endswith('.apk'): self.wfile.write(d); return
        print(time.strftime('%T'), 'asked from', a, flush=True)
        step = len(d) // 40 + 1
        for i in range(a, len(d), step):
            if cut[0] and i > len(d) * 0.4: cut[0] = False; print(time.strftime('%T'), 'cut at', i, flush=True); self.connection.close(); return
            self.wfile.write(d[i:i + step]); self.wfile.flush(); time.sleep(1)
        print(time.strftime('%T'), 'sent to its end', flush=True)
http.server.ThreadingHTTPServer(('127.0.0.1', int(sys.argv[1])), H).serve_forever()
P
python3 "$T/slow.py" $PORT "$REL" > "$T/web.log" 2>/dev/null & WEB=$!
~/Android/Sdk/emulator/emulator -avd Pixel_8 -read-only -no-window -no-audio -no-boot-anim -no-snapshot -memory 4096 -dns-server 127.0.0.1 -port 5594 > "$T/emu.log" 2>&1 & EMU=$!
$A wait-for-device; for i in $(seq 150); do [ "$($A shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done
scripts/emu-offline.sh $S || exit 1
for p in $APP $ME; do $A uninstall $p >/dev/null 2>&1; done
$A reverse tcp:$PORT tcp:$PORT >/dev/null
$A install "$T/euinstaller.apk" >/dev/null && $A install -i $ME "$T/old.apk" >/dev/null || { echo "NOT RUN: the starting apps"; exit 1; }
$A shell appops set $ME REQUEST_INSTALL_PACKAGES allow
$A shell am broadcast -n $ME/.TestList --es url "http://127.0.0.1:$PORT/eu-index.json" --ez auto false >/dev/null
ui() { $A shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; $A shell cat /sdcard/ui.xml 2>/dev/null; }
at() { ui | python3 -c '
import re, sys
m = re.search(r"text=\"" + sys.argv[1] + r"\"[^>]*?bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", sys.stdin.read())
if m: print((int(m[1]) + int(m[3])) // 2, (int(m[2]) + int(m[4])) // 2)' "$1"; }
stamp() { $A shell dumpsys package $APP | sed -n 's/.*lastUpdateTime=//p' | head -1 | tr -d '\r'; }
$A shell am start -n $ME/.MainActivity >/dev/null
xy=""; for i in $(seq 40); do xy=$(at Update); [ -n "$xy" ] && break; sleep 1; done
[ -n "$xy" ] || { echo "NOT RUN: no Update on the page"; $A exec-out screencap -p > /tmp/eu-locked.png; exit 1; }
before=$(stamp)
scripts/emu-front.sh $S $ME 30 || exit 1
$A shell input tap $xy
for i in $(seq 20); do grep -q "asked from 0" "$T/web.log" && break; sleep 1; done
J=$($A shell dumpsys jobscheduler $ME | tr -d '\r')
grep -q "$ME/.CheckJob" <<<"$J" && grep -q "/3:" <<<"$J" && ok "the job stands beside the work" || bad "the job stands beside the work"
grep -A40 "/3:" <<<"$J" | grep -m1 -iE "expedited|flags=" | sed 's/^ */       /'
$A shell cmd jobscheduler run -f $ME 3
$A shell input keyevent KEYCODE_SLEEP; sleep 2
echo "       screen: $($A shell dumpsys power | grep -m1 mWakefulness= | tr -d '\r ')"
echo "       locked at $(date +%T)"
for i in $(seq 90); do [ "$(stamp)" != "$before" ] && break; sleep 1; done
[ "$(stamp)" != "$before" ] && ok "the update went on, the screen still dark ($($A shell dumpsys power | grep -m1 mWakefulness= | tr -d '\r '))" || bad "the update went on with the screen dark"
sed 's/^/       /' "$T/web.log"
grep -q "asked from [1-9]" "$T/web.log" && ok "the cut download went on from where it was" || bad "the cut download went on from where it was"
sleep 3; $A shell dumpsys jobscheduler $ME | tr -d '\r' | sed -n '/Registered/,/^$/p' | grep -q "/3:.*$ME" && bad "the job ended with the work" || ok "the job ended with the work"
$A logcat -d | grep -E "FATAL|AndroidRuntime.*eumeter" | head -5
exit $fail
