#!/usr/bin/env bash
# euinstaller from end to end on an emulator (docs/EUINSTALLER.md, "Tests"). Nothing is asked of GitHub: the list is
# made and signed here with the family's real list key and served to the emulator from this computer (10.0.2.2), which
# only a debug build of euinstaller may read (src/debug).
#
#   scripts/eu-run --mem 10G --hours 1 euinstaller-e2e -- euinstaller/tests/e2e.sh
#
# Needs: the emulator Pixel_8, eu-index-key.pem, keystore.properties, and these builds:
#   euinstaller-debug, eumusic-debug, eumusic-release, eutime-debug (scripts/gb :<app>:assembleDebug …).
# What it shows:
#   1. a phone holding eumusic built with the debug key (as install-phone.sh put them on before 2026-12-18) sees
#      "a newer build" and "Get" for an app it has not;
#   2. Update: Android asks once (the shell installed it), and the family-signed build goes on over the debug one,
#      euinstaller now its installer;
#   3. a newer list, the daily check: the next build goes on by itself, with no question;
#   4. Get: a new app goes on after Android's question;
#   6. an app the computer put on naming euinstaller (install-phone.sh's way, `adb install -i`): its first update
#      through euinstaller already goes on with no question, and adb still installs over euinstaller's with none.
#   7. a newer list naming a build with a LOWER version number (an earlier release's eumusic, from ~/eusuite-release or
#      $EU_E2E_OLD_APK) is not offered and not put on. The builds above must carry one number (build them together).
# Every question Android puts is printed with its words, and the Android it ran on. Play Protect is switched off for
# the run (below): what Google asks is NOT seen here.
# The emulator is ended at the end, however the script ends.
set -uo pipefail
cd "$(dirname "$0")/../.."
SDK=~/Android/Sdk; ADB=$SDK/platform-tools/adb; PORT=8765
T=$(mktemp -d "${TMPDIR:-/tmp}/euinstaller-e2e.XXXXXX"); REL=$T/rel; mkdir -p "$REL"
EMU=""; WEB=""
cleanup() {
  [ -n "$WEB" ] && kill "$WEB" 2>/dev/null
  if [ -n "$EMU" ]; then "$ADB" -s emulator-5580 emu kill >/dev/null 2>&1; sleep 3; kill "$EMU" 2>/dev/null; fi
  rm -rf "$T"
}
trap cleanup EXIT
pass=0; fail=0
ok()  { echo "  ok   $*"; pass=$((pass+1)); }
bad() { echo "  FAIL $*"; fail=$((fail+1)); }
for f in euinstaller/build/outputs/apk/debug/euinstaller-debug.apk eumusic/build/outputs/apk/debug/eumusic-debug.apk \
         eumusic/build/outputs/apk/release/eumusic-release.apk eutime/build/outputs/apk/debug/eutime-debug.apk; do
  [ -f "$f" ] || { echo "NOT RUN: no $f"; exit 1; }
done

AAPT=$(ls -d "$SDK"/build-tools/*/aapt2 | sort -V | tail -1)
code_of() { "$AAPT" dump badging "$1" 2>/dev/null | sed -n "s/^package:.* versionCode='\([0-9]*\)'.*/\1/p" | head -1; }
[ "$(code_of eumusic/build/outputs/apk/release/eumusic-release.apk)" -ge "$(code_of eumusic/build/outputs/apk/debug/eumusic-debug.apk)" ] \
  || { echo "NOT RUN: eumusic's release build has a lower version number than its debug build; build both again"; exit 1; }
# ---- the release, as publish-release.sh makes one
DAY=$(date +%F)
scripts/release/family-sign.sh eumusic/build/outputs/apk/debug/eumusic-debug.apk "$REL/eumusic-$DAY.apk"
scripts/release/family-sign.sh eutime/build/outputs/apk/debug/eutime-debug.apk "$REL/eutime-$DAY.apk"
scripts/release/family-sign.sh euinstaller/build/outputs/apk/debug/euinstaller-debug.apk "$T/euinstaller.apk"
touch -d '+10 minutes' "$REL"/*.apk    # built after the phone installed what it has
scripts/release/make-index.py "$REL" test --base "http://10.0.2.2:$PORT/" || { echo "NOT RUN: the list could not be made"; exit 1; }
python3 -m http.server "$PORT" --bind 127.0.0.1 --directory "$REL" >"$T/web.log" 2>&1 & WEB=$!

# ---- the phone
# 6 GB for Android (the AVD keeps its own 2 GB setting): with 2 GB, and even 4, Android 15 and its Google apps left so
# little that its low-memory killer ended euinstaller and Android's installer screen (2026-12-18). Google Play is switched
# off for this session too (its app checks were the biggest; -read-only keeps nothing of it).
"$SDK/emulator/emulator" -avd Pixel_8 -memory 6144 -no-window -no-audio -no-boot-anim -no-snapshot-save -read-only -port 5580 >"$T/emu.log" 2>&1 & EMU=$!
export ANDROID_SERIAL=emulator-5580
"$ADB" wait-for-device
for i in $(seq 1 150); do [ "$("$ADB" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done
"$ADB" shell settings put global package_verifier_enable 0 >/dev/null 2>&1
"$ADB" shell settings put global verifier_verify_adb_installs 0 >/dev/null 2>&1
"$ADB" shell pm disable-user --user 0 com.android.vending >/dev/null 2>&1
for p in com.eumeter.eumusic com.eumeter.euclock com.eumeter.euinstaller; do "$ADB" uninstall $p >/dev/null 2>&1; done
"$ADB" install eumusic/build/outputs/apk/debug/eumusic-debug.apk >/dev/null && "$ADB" install "$T/euinstaller.apk" >/dev/null \
  || { echo "NOT RUN: could not install the starting apps"; exit 1; }
"$ADB" shell appops set com.eumeter.euinstaller REQUEST_INSTALL_PACKAGES allow
"$ADB" shell am broadcast -n com.eumeter.euinstaller/.TestList --es url "http://10.0.2.2:$PORT/eu-index.json" --ez auto false >/dev/null

ui() { "$ADB" shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; "$ADB" shell cat /sdcard/ui.xml 2>/dev/null; }
# tap <text> [nth]: presses the middle of the first (or nth) element showing exactly that text
tap() {
  local xy; xy=$(ui | python3 -c '
import re, sys
want, nth = sys.argv[1], int(sys.argv[2])
hits = [m for m in re.finditer(r"<node [^>]*?text=\"([^\"]*)\"[^>]*?bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", sys.stdin.read()) if m.group(1) == want]
if len(hits) >= nth:
    m = hits[nth - 1]; print((int(m.group(2)) + int(m.group(4))) // 2, (int(m.group(3)) + int(m.group(5))) // 2)' "$1" "${2:-1}")
  [ -n "$xy" ] && "$ADB" shell input tap $xy
}
wait_text() { local n=0; until ui | grep -q "$1"; do n=$((n+1)); [ $n -gt "${2:-30}" ] && return 1; sleep 1; done; }
updated() { "$ADB" shell dumpsys package "$1" | sed -n 's/.*lastUpdateTime=//p' | head -1 | tr -d '\r'; }
installer_of() { "$ADB" shell dumpsys package "$1" | sed -n 's/.*installerPackageName=//p' | head -1 | tr -d '\r'; }
sum_on_phone() { local p; p=$("$ADB" shell pm path "$1" | head -1 | tr -d '\r' | sed 's/^package://'); "$ADB" shell sha256sum "$p" | cut -d' ' -f1; }
allow_android() { # Android's own question ("Update this app?" / "Do you want to install this app?"): its last button
  local n=0 x
  while [ $n -lt 30 ]; do
    x=$(ui)
    if grep -q -E 'text="(Update this app\?|Do you want to install this app\?|Install this app\?)"' <<<"$x"; then
      echo "       Android's question: $(grep -o 'text="[^"]\+"' <<<"$x" | sed 's/^text="//; s/"$//' | paste -sd'|' | cut -c1-300)"
      for w in Update Install; do
        k=$(grep -o "text=\"$w\"" <<<"$x" | wc -l); [ "$k" -gt 0 ] && { tap "$w" "$k"; return 0; }
      done
    fi
    n=$((n+1)); sleep 1
  done
  return 1
}

echo "Android $("$ADB" shell getprop ro.build.version.release | tr -d '\r') (level $("$ADB" shell getprop ro.build.version.sdk | tr -d '\r')), $("$ADB" shell getprop ro.product.model | tr -d '\r'); Play Protect switched off for the run"
source_of() { "$ADB" shell dumpsys package "$1" | sed -n 's/.*packageSource=//p' | head -1 | tr -d '\r'; }
echo "== 1. what the page shows"
"$ADB" shell am start -n com.eumeter.euinstaller/.MainActivity >/dev/null
if wait_text "Update of " 40; then ok "eumusic (debug key on the phone) shows its update"; else bad "eumusic shows its update"; fi
if ui | grep -q 'text="Get"'; then ok "eutime, not on the phone, can be got"; else bad "eutime can be got"; fi

echo "== 2. Update, the first time"
before=$(updated com.eumeter.eumusic)
tap "Update" 1; sleep 4
allow_android && ok "Android asked once, and was answered" || bad "Android's question was found"
n=0; until [ "$(updated com.eumeter.eumusic)" != "$before" ]; do n=$((n+1)); [ $n -gt 60 ] && break; sleep 1; done
[ "$(updated com.eumeter.eumusic)" != "$before" ] && ok "eumusic was updated in place" || bad "eumusic was updated"
[ "$(sum_on_phone com.eumeter.eumusic)" = "$(sha256sum "$REL/eumusic-$DAY.apk" | cut -d' ' -f1)" ] && ok "  with the list's file" || bad "  with the list's file"
"$ADB" shell dumpsys package com.eumeter.eumusic | grep -q -E "past signatures:\[[0-9a-f]+ flags: [0-9]+, [0-9a-f]+ flags" && ok "  carrying the move from the debug key" || bad "  carrying the key move"
[ "$(installer_of com.eumeter.eumusic)" = com.eumeter.euinstaller ] && ok "  euinstaller is now its installer" || bad "  installer is $(installer_of com.eumeter.eumusic)"
[ "$(source_of com.eumeter.eumusic)" = 2 ] && ok "  Android keeps it as put on by a store (package source 2)" || bad "  package source is $(source_of com.eumeter.eumusic), not a store's (2)"
wait_text "Android asks once for each app" 20 && ok "  why Android asked is said, once" || bad "  why Android asked is said"
tap "Updates"; sleep 2
ui | grep -q 'text="eumusic updated, ' && ok "  Lately: eumusic updated, with the time" || bad "  Lately says eumusic was updated"

echo "== 3. a newer build, the daily check, no question"
rm -f "$REL/eumusic-$DAY.apk"
scripts/release/family-sign.sh eumusic/build/outputs/apk/release/eumusic-release.apk "$REL/eumusic-$DAY.apk"
touch -d '+20 minutes' "$REL/eumusic-$DAY.apk"; sleep 1
scripts/release/make-index.py "$REL" test --base "http://10.0.2.2:$PORT/" >/dev/null
"$ADB" shell input keyevent KEYCODE_HOME
"$ADB" shell am broadcast -n com.eumeter.euinstaller/.TestList --es url "http://10.0.2.2:$PORT/eu-index.json" --ez auto true >/dev/null
before=$(updated com.eumeter.eumusic)
"$ADB" shell cmd jobscheduler run -f com.eumeter.euinstaller 1 >/dev/null
n=0; until [ "$(updated com.eumeter.eumusic)" != "$before" ]; do n=$((n+1)); [ $n -gt 90 ] && break; sleep 1; done
[ "$(updated com.eumeter.eumusic)" != "$before" ] && ok "the newer build went on by itself" || bad "the newer build went on by itself"
[ "$(sum_on_phone com.eumeter.eumusic)" = "$(sha256sum "$REL/eumusic-$DAY.apk" | cut -d' ' -f1)" ] && ok "  the list's file" || bad "  the list's file"
"$ADB" shell dumpsys package com.eumeter.eumusic | grep -q "pkgFlags=\[.*DEBUGGABLE" && bad "  (still the debug build)" || ok "  (the release build, not debuggable)"

"$ADB" shell am broadcast -n com.eumeter.euinstaller/.TestList --es url "http://10.0.2.2:$PORT/eu-index.json" --ez auto false >/dev/null
"$ADB" shell am start -n com.eumeter.euinstaller/.MainActivity >/dev/null
wait_text 'text="Lately"' 30; sleep 1
ui | grep -q 'text="eumusic updated by itself, ' && ok "  Lately: eumusic updated by itself, with the time" || bad "  Lately says eumusic was updated by itself"
ui | grep -q "Android asks once for each app" && bad "  (the line said once is said again)" || ok "  the line said once is not said again"
echo "== 4. Get"
"$ADB" shell am start -n com.eumeter.euinstaller/.MainActivity >/dev/null
tap "Apps"; sleep 2
wait_text 'text="Get"' 30
tap "Get"; sleep 4
allow_android && ok "Android asked about the new app" || bad "Android's question for a new app"
n=0; until "$ADB" shell pm path com.eumeter.euclock >/dev/null 2>&1; do n=$((n+1)); [ $n -gt 60 ] && break; sleep 1; done
"$ADB" shell pm path com.eumeter.euclock >/dev/null 2>&1 && ok "eutime is on the phone" || bad "eutime is on the phone"
"$ADB" shell dumpsys package com.eumeter.euclock | grep -q "FAMILY_SEAM: granted=true" && ok "  and holds the family's door permission" || bad "  the family's door permission"

echo "== 6. put on from the computer naming euinstaller (install-phone.sh), then updated with no question"
"$ADB" shell input keyevent KEYCODE_HOME
scripts/release/family-sign.sh eumusic/build/outputs/apk/debug/eumusic-debug.apk "$T/eumusic-own.apk"
# adb over an app euinstaller installed: no question, and without -i the app is no longer euinstaller's
out=$("$ADB" install -r "$T/eumusic-own.apk" 2>&1) && ok "adb installs over an app euinstaller put on, unasked" || bad "adb over euinstaller's app: $(tail -1 <<<"$out")"
[ "$(installer_of com.eumeter.eumusic)" != com.eumeter.euinstaller ] && ok "  (plain adb: its installer is now $(installer_of com.eumeter.eumusic))" || bad "  plain adb left euinstaller as installer"
out=$("$ADB" install -r -i com.eumeter.euinstaller "$T/eumusic-own.apk" 2>&1) && ok "adb install -i com.eumeter.euinstaller is taken" || bad "adb install -i: $(tail -1 <<<"$out")"
[ "$(installer_of com.eumeter.eumusic)" = com.eumeter.euinstaller ] && ok "  euinstaller is its installer of record" || bad "  installer is $(installer_of com.eumeter.eumusic)"
touch -d '+60 minutes' "$REL/eumusic-$DAY.apk"; sleep 1
scripts/release/make-index.py "$REL" test --base "http://10.0.2.2:$PORT/" >/dev/null
"$ADB" shell am broadcast -n com.eumeter.euinstaller/.TestList --es url "http://10.0.2.2:$PORT/eu-index.json" --ez auto true >/dev/null
before=$(updated com.eumeter.eumusic)
"$ADB" shell cmd jobscheduler run -f com.eumeter.euinstaller 1 >/dev/null
n=0; until [ "$(updated com.eumeter.eumusic)" != "$before" ]; do n=$((n+1)); [ $n -gt 90 ] && break; sleep 1; done
[ "$(updated com.eumeter.eumusic)" != "$before" ] && ok "its first update through euinstaller went on with no question" || bad "its first update through euinstaller went on with no question"
[ "$(sum_on_phone com.eumeter.eumusic)" = "$(sha256sum "$REL/eumusic-$DAY.apk" | cut -d' ' -f1)" ] && ok "  the list's file" || bad "  the list's file"
"$ADB" shell am broadcast -n com.eumeter.euinstaller/.TestList --es url "http://10.0.2.2:$PORT/eu-index.json" --ez auto false >/dev/null

echo "== 7. a list naming a build with a lower version number"
OLD=${EU_E2E_OLD_APK:-$(ls ~/eusuite-release/*/eumusic-*.apk 2>/dev/null | head -1)}
if [ -z "$OLD" ] || [ ! -f "$OLD" ] || [ "$(code_of "$OLD")" -ge "$(code_of eumusic/build/outputs/apk/release/eumusic-release.apk)" ]; then
  echo "  NOT RUN: no eumusic with a lower version number (an earlier release's, or EU_E2E_OLD_APK)"
else
  echo "       on the phone: number $(code_of eumusic/build/outputs/apk/release/eumusic-release.apk); the list will name number $(code_of "$OLD")"
  cp "$OLD" "$REL/eumusic-$DAY.apk"; touch -d '+90 minutes' "$REL/eumusic-$DAY.apk"; sleep 1
  scripts/release/make-index.py "$REL" test --base "http://10.0.2.2:$PORT/" >/dev/null
  "$ADB" shell am broadcast -n com.eumeter.euinstaller/.TestList --es url "http://10.0.2.2:$PORT/eu-index.json" --ez auto true >/dev/null
  before=$(updated com.eumeter.eumusic); sum=$(sum_on_phone com.eumeter.eumusic)
  "$ADB" shell cmd jobscheduler run -f com.eumeter.euinstaller 1 >/dev/null
  sleep 40
  [ "$(updated com.eumeter.eumusic)" = "$before" ] && [ "$(sum_on_phone com.eumeter.eumusic)" = "$sum" ] && ok "the daily check left the newer build alone" || bad "the older-numbered build went on"
  "$ADB" shell am broadcast -n com.eumeter.euinstaller/.TestList --es url "http://10.0.2.2:$PORT/eu-index.json" --ez auto false >/dev/null
  "$ADB" shell am force-stop com.eumeter.euinstaller
  "$ADB" shell am start -n com.eumeter.euinstaller/.MainActivity >/dev/null
  wait_text 'text="eumusic"' 40; sleep 3
  ui | grep -q 'text="Update of ' && bad "  it is offered as an update" || ok "  and it is not offered as an update"
fi

echo "== 5. a list with a changed byte is refused"
sed -i 's/"test"/"tEst"/' "$REL/eu-index.json"
"$ADB" shell am force-stop com.eumeter.euinstaller
"$ADB" shell am start -n com.eumeter.euinstaller/.MainActivity >/dev/null
wait_text "signature is not good" 30 && ok "said so: the list's signature is not good" || bad "a changed list was refused"

"$ADB" shell am broadcast -n com.eumeter.euinstaller/.TestList >/dev/null
echo; echo "$pass passed, $fail failed"
[ "$fail" = 0 ]
