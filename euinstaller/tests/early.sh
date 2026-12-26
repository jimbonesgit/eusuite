#!/usr/bin/env bash
# "Try early builds" on an emulator in airplane mode (docs/EUINSTALLER.md, "Early builds"). Both lists are made here, signed
# with the family's real list key, and reach the emulator over adb alone (adb reverse); only a debug build of euinstaller
# reads such an address (src/debug). The switch is pressed on the screen, as a person does.
#
#   scripts/eu-run --heavy --mem 9G --hours 1 euinstaller-early -- euinstaller/tests/early.sh [<folder for pictures>]
#
# Needs: the emulator Pixel_8, eu-index-key.pem (or EU_LIST_KEY), the debug build of euinstaller, and three releases' family-signed
# eumusic with rising version numbers (EU_OLD, EU_PUBLIC, EU_EARLY; those in ~/eusuite-release unless named).
set -uo pipefail
cd "$(dirname "$0")/../.."
SDK=~/Android/Sdk; ADB=$SDK/platform-tools/adb; PORT=8767; KEY=${EU_LIST_KEY:-eu-index-key.pem}; PICS=${1:-}
R=~/eusuite-release; OLD=${EU_OLD:-$R/2026-12-22/eumusic-2026-12-22.apk}; PUB=${EU_PUBLIC:-$R/2026-12-23.2/eumusic-2026-12-23.apk}; NEW=${EU_EARLY:-$R/2026-12-25/eumusic-2026-12-25.apk}
APP=euinstaller/build/outputs/apk/debug/euinstaller-debug.apk; M=com.eumeter.eumusic; I=com.eumeter.euinstaller
for f in "$OLD" "$PUB" "$NEW" "$APP" "$KEY"; do [ -f "$f" ] || { echo "NOT RUN: no $f"; exit 1; }; done
T=$(mktemp -d "${TMPDIR:-/tmp}/euinstaller-early.XXXXXX"); W=$T/w; mkdir -p "$W/public" "$W/early" "$W/next"; EMU=""; WEB=""
export ANDROID_SERIAL=emulator-5584
cleanup() {
  [ -n "$WEB" ] && kill "$WEB" 2>/dev/null
  if [ -n "$EMU" ]; then "$ADB" emu kill >/dev/null 2>&1; sleep 3; kill "$EMU" 2>/dev/null; fi
  rm -rf "$T"
}
trap cleanup EXIT
pass=0; fail=0
ok()  { echo "  ok   $*"; pass=$((pass+1)); }
bad() { echo "  FAIL $*"; fail=$((fail+1)); }
AAPT=$(ls -d "$SDK"/build-tools/*/aapt2 | sort -V | tail -1)
code_of() { "$AAPT" dump badging "$1" 2>/dev/null | sed -n "s/^package:.* versionCode='\([0-9]*\)'.*/\1/p" | head -1; }
A=$(code_of "$OLD"); B=$(code_of "$PUB"); C=$(code_of "$NEW"); [ "$A" -lt "$B" ] && [ "$B" -lt "$C" ] || { echo "NOT RUN: the numbers do not rise ($A $B $C)"; exit 1; }

DAY=$(date +%F); mk() { python3 -I scripts/release/make-index.py "$@" --key "$KEY" >/dev/null || { echo "NOT RUN: a list could not be made"; exit 1; }; }
# (the public one as if built after the phone got its copy; the early one before it: its higher number alone must do)
cp "$PUB" "$W/public/eumusic-$DAY.apk"; touch -d '+30 minutes' "$W/public/eumusic-$DAY.apk"; mk "$W/public" test --base "http://127.0.0.1:$PORT/public/"
cp "$NEW" "$W/early/eumusic-$DAY.apk"; mk "$W/early" "early-$DAY" --early --base "http://127.0.0.1:$PORT/early/"
serve() { cp "$W/public/eu-index.json"* "$W/"; cp "$W/early/eu-early.json"* "$W/"; }; serve
python3 -I -m http.server "$PORT" --bind 127.0.0.1 --directory "$W" >"$T/web.log" 2>&1 & WEB=$!

"$SDK/emulator/emulator" -avd Pixel_8 -memory 6144 -no-window -no-audio -no-boot-anim -no-snapshot-save -read-only -port 5584 >"$T/emu.log" 2>&1 & EMU=$!
"$ADB" wait-for-device
for i in $(seq 1 200); do [ "$("$ADB" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done
# NO NETWORK, PROVED, before anything is installed or pressed (it ends the emulator itself when it cannot prove it)
scripts/emu-offline.sh "$ANDROID_SERIAL" || exit 1
"$ADB" reverse "tcp:$PORT" "tcp:$PORT" >/dev/null
"$ADB" shell settings put global package_verifier_enable 0 >/dev/null 2>&1; "$ADB" shell settings put global verifier_verify_adb_installs 0 >/dev/null 2>&1
# (a slow emulator says its own launcher does not answer, in a box over everything that takes every press: 2026-12-26)
"$ADB" shell settings put global hide_error_dialogs 1 >/dev/null 2>&1
"$ADB" shell pm disable-user --user 0 com.android.vending >/dev/null 2>&1
for p in $M $I; do "$ADB" uninstall $p >/dev/null 2>&1; done
"$ADB" install "$APP" >/dev/null && "$ADB" install -i $I "$OLD" >/dev/null || { echo "NOT RUN: could not install the starting apps"; exit 1; }
"$ADB" shell appops set $I REQUEST_INSTALL_PACKAGES allow
list() { "$ADB" shell am broadcast -n $I/.TestList --es url "http://127.0.0.1:$PORT/eu-index.json" --ez auto "$1" >/dev/null; }
list false

page() { "$ADB" shell rm -f /sdcard/ui.xml; "$ADB" shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; "$ADB" shell cat /sdcard/ui.xml 2>/dev/null; }
ui() { # what is on the screen; a "does not answer" box is told to wait first
  local x at; x=$(page)
  if grep -q "isn.t responding" <<<"$x"; then
    at=$(grep -o 'text="Wait"[^>]*bounds="[^"]*"' <<<"$x" | sed -E 's/.*\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\].*/\1 \2 \3 \4/' | head -1)
    [ -n "$at" ] && { set -- $at; "$ADB" shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2)); sleep 2; x=$(page); }
  fi
  printf '%s' "$x"
}
tap() { # presses the middle of the first thing showing exactly that text
  local xy; xy=$(ui | python3 -I -c '
import re, sys
for m in re.finditer(r"<node [^>]*?text=\"([^\"]*)\"[^>]*?bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", sys.stdin.read()):
    if m.group(1) == sys.argv[1]: print((int(m.group(2)) + int(m.group(4))) // 2, (int(m.group(3)) + int(m.group(5))) // 2); break' "$1")
  [ -n "$xy" ] && "$ADB" shell input tap $xy
}
sees() { local n=0; until ui | grep -q -F -- "$1"; do n=$((n+1)); [ $n -gt "${2:-30}" ] && return 1; sleep 1; done; }
shot() { [ -z "$PICS" ] || { mkdir -p "$PICS"; "$ADB" exec-out screencap -p > "$PICS/$1.png"; }; }
here() { "$ADB" shell dumpsys package $M | sed -n 's/.*versionCode=\([0-9]*\).*/\1/p' | head -1; }
becomes() { local n=0; until [ "$(here)" = "$1" ]; do n=$((n+1)); [ $n -gt 60 ] && return 1; sleep 1; done; }
start() { "$ADB" shell am force-stop $I; "$ADB" shell am start -n $I/.MainActivity >/dev/null; sees 'text="eumusic"' 40; sleep 2; }
is() { if eval "$2"; then ok "$1"; else bad "$1"; fi; }

echo "== off, as everyone has it"
start; is "the public build is offered" 'sees "Update of "'; is "  and nothing is called early" '! ui | grep -q "early build"'
is "  the early list was not even asked for" '! grep -q eu-early "$T/web.log"'
tap Settings; is "Settings has the switch" 'sees "Try early builds"'; is "  with what it means" 'ui | grep -q "less tested and may have faults"'; shot off
echo "== switched on, by a press"
tap "Try early builds"; is "it says what happens when it is switched off again" 'sees "nothing goes back by itself" 20'; sleep 3; shot on
tap Apps; is "the early build is offered, and said to be one" 'sees ", early build" 30'; shot row
tap Update; is "it goes on (number $C)" "becomes $C"
is "  and the row says what is here" 'sees "Up to date, early build" 30'
echo "== switched off again"
tap Settings; sees "Try early builds"; is "Settings names the app on an early build" 'ui | grep -q "On an early build here: eumusic"'
tap "Try early builds"; sleep 5; shot off-again; is "  still said with the switch off" 'ui | grep -q "On an early build here: eumusic"'
"$ADB" shell input keyevent KEYCODE_HOME; before=$(grep -c 'GET /eu-index.json ' "$T/web.log"); list true; "$ADB" shell cmd jobscheduler run -f $I 1 >/dev/null; sleep 30
is "the daily check looked" '[ "$(grep -c "GET /eu-index.json " "$T/web.log")" -gt "$before" ]'
is "  and leaves it: number $C stays" "[ \"\$(here)\" = $C ]"; list false
start; is "  and the older one is not offered" '! ui | grep -q "Update of "'
echo "== the lists in each other's place"
cp "$W/early/eu-early.json" "$W/eu-index.json"; cp "$W/early/eu-early.json.sig" "$W/eu-index.json.sig"
start; is "an early list at the public address is refused" 'sees "is the early one, not the public one" 30'
serve; cp "$W/public/eu-index.json" "$W/eu-early.json"; cp "$W/public/eu-index.json.sig" "$W/eu-early.json.sig"; list false
start; tap Settings; sees "Try early builds"; tap "Try early builds"; is "a public list at the early address is refused" 'sees "is the public one, not the early one" 30'
tap "Try early builds"; sleep 3; serve
echo "== nothing but the switch sets it"
"$ADB" shell am start -n $I/.MainActivity --ez early true --es place settings >/dev/null; sleep 3
"$ADB" shell am start -a android.intent.action.VIEW -d "eu://euinstaller/early/on" >/dev/null 2>&1; sleep 2
is "neither a start with words nor a link" '! "$ADB" shell run-as $I ls no_backup | grep -q early-builds'
echo; echo "$pass passed, $fail failed"
[ "$fail" = 0 ]
