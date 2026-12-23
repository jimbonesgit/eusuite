#!/usr/bin/env bash
# A PHONE AND A COMPUTER, the whole real way, with nothing of Google's (docs/EUSYNC_SPEC.md §16, docs/EUSAFE.md §14.38).
#
#   scripts/eu-run --heavy --mem 12G --hours 1 safe-e2e -- eusync/tests/phone_computer.sh
#
# or, where builds are queued and the lock should not be held for the whole run, with the test classes built before
# (scripts/gb :eusafe-desktop:testClasses) and their class path in a file (sourceSets.test.runtimeClasspath.asPath):
#   EU_E2E_CP=<that file> scripts/eu-run --mem 12G --hours 1 safe-e2e -- eusync/tests/phone_computer.sh
# The computer's half then runs as plain Java with JUnit, in a home of its own, and no build runs.
#
# The phone: the emulator Pixel_8 with the debug builds of eusync and eusafe, eusync told (debug builds only,
# src/debug/…/TestDrive.kt) to carry with a stand-in for Google Drive on this computer (eusync/tests/standin_drive.py,
# 10.0.2.2 from the emulator). The computer: eusafe's real model with eusync's real vault ask and vault pass behind it,
# in a throwaway home (eusafe-desktop/src/test/…/PhoneAndComputerRun.kt), carrying to the same stand-in.
# Everything runs in a network of its own with no way out (bwrap --unshare-net): the emulator's Android cannot reach
# Google either, and nothing here can reach anything but this script's own stand-in.
#
# What it shows, with nothing pressed in eusync on either side, ever:
#   1. the computer makes a vault and keeps it with eusync; the phone's eusafe finds it;
#   2. the phone gets in without the 24 words: a PIN, "Get in from your other device", six figures typed at the computer;
#   3. a password changed on the computer is on the phone after eusafe is closed and opened there;
#   4. a login added on the phone reaches the computer.
# Needs: the emulator Pixel_8 and no other emulator running; eusync-debug.apk and eusafe-debug.apk
#   (scripts/gb :eusync:assembleDebug, then :eusafe:assembleDebug). It takes the build lock (--heavy): the computer's
#   half runs under Gradle. The emulator is ended at the end, however the script ends.
# EU_E2E_HOLD=<folder>: after the phone is ready, does nothing itself and runs each <folder>/cmd.N (bash, with the
#   helpers below) into <folder>/out.N until <folder>/stop is there: for working out a page's words by hand.
#   With EU_E2E_COMPUTER=1 the computer's half runs beside it.
# EU_E2E_KEEP=<folder>: what the run wrote (the computer's log, the stand-in's requests) is copied there at the end.
set -uo pipefail
cd "$(dirname "$0")/../.."
if [ -z "${EU_E2E_INSIDE:-}" ]; then
  # one emulator at a time on this machine; EU_E2E_WAIT=<minutes> waits its turn for that long
  n=0; while pgrep -f 'qemu-system-|emulator.* -avd ' >/dev/null; do
    [ $n -ge $(( ${EU_E2E_WAIT:-0} * 12 )) ] && { echo "NOT RUN: another emulator is running; one at a time"; exit 1; }
    n=$((n+1)); sleep 5
  done
  exec env EU_E2E_INSIDE=1 bwrap --unshare-net --dev-bind / / "$0" "$@"
fi
SDK=~/Android/Sdk; ADB=$SDK/platform-tools/adb; PORT=8791; EPORT=5584
T=$(mktemp -d "${TMPDIR:-/tmp}/phone-computer.XXXXXX"); D=$T/e2e; mkdir -p "$D"
EMU=""; WEB=""; GB=""
cleanup() {
  touch "$D/stop"
  [ -n "$GB" ] && { for i in $(seq 1 20); do kill -0 "$GB" 2>/dev/null || break; sleep 1; done; kill "$GB" 2>/dev/null; }
  if [ -n "$EMU" ]; then "$ADB" -s emulator-$EPORT emu kill >/dev/null 2>&1; sleep 3; kill "$EMU" 2>/dev/null; fi
  "$ADB" kill-server >/dev/null 2>&1
  [ -n "$WEB" ] && kill "$WEB" 2>/dev/null
  [ -n "${EU_E2E_KEEP:-}" ] && { mkdir -p "$EU_E2E_KEEP"; cp -r "$D" "$T"/*.log "$EU_E2E_KEEP"/ 2>/dev/null; }
  rm -rf "$T"
}
trap cleanup EXIT
pass=0; fail=0
ok()  { echo "  ok   $*"; pass=$((pass+1)); }
bad() { echo "  FAIL $*"; fail=$((fail+1)); }
SYNC=eusync/build/outputs/apk/debug/eusync-debug.apk; SAFE=eusafe/build/outputs/apk/debug/eusafe-debug.apk
for f in "$SYNC" "$SAFE"; do [ -f "$f" ] || { echo "NOT RUN: no $f"; exit 1; }; done

python3 -I eusync/tests/standin_drive.py "$PORT" "$T/drive.log" & WEB=$!
if [ -z "${EU_E2E_HOLD:-}" ] || [ -n "${EU_E2E_COMPUTER:-}" ]; then
  if [ -n "${EU_E2E_CP:-}" ]; then
    H=$T/home; mkdir -p "$H/.config" "$H/.local/share" "$H/.local/state" "$H/.cache" "$H/run"
    # (a test never sees the real home, docs/TESTS.md: as the root build does it for Gradle's tests)
    env -u DISPLAY -u WAYLAND_DISPLAY -u DBUS_SESSION_BUS_ADDRESS HOME="$H" XDG_CONFIG_HOME="$H/.config" XDG_DATA_HOME="$H/.local/share" \
      XDG_STATE_HOME="$H/.local/state" XDG_CACHE_HOME="$H/.cache" XDG_RUNTIME_DIR="$H/run" \
      EU_E2E_DRIVE="http://127.0.0.1:$PORT" EU_E2E_DIR="$D" \
      "${EU_JBR:-/home/jim/Downloads/android-studio-panda4-patch1-linux/android-studio/jbr}/bin/java" -Xmx1g -Duser.home="$H" -Djava.io.tmpdir="$T" -Djava.awt.headless=true \
      -cp "$(cat "$EU_E2E_CP")" org.junit.runner.JUnitCore com.eumeter.keys.desktop.PhoneAndComputerRun >"$T/gradle.log" 2>&1 & GB=$!
  else
    EU_E2E_DRIVE="http://127.0.0.1:$PORT" EU_E2E_DIR="$D" scripts/gb :eusafe-desktop:test --tests '*PhoneAndComputerRun*' --rerun --offline >"$T/gradle.log" 2>&1 & GB=$!
  fi
fi

"$ADB" start-server >/dev/null 2>&1
"$SDK/emulator/emulator" -avd Pixel_8 -memory 4096 -no-window -no-audio -no-boot-anim -no-snapshot -read-only -gpu swiftshader_indirect -no-metrics -port $EPORT >"$T/emu.log" 2>&1 & EMU=$!
export ANDROID_SERIAL=emulator-$EPORT
"$ADB" wait-for-device
for i in $(seq 1 200); do [ "$("$ADB" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done
[ "$("$ADB" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] || { echo "NOT RUN: the emulator did not start"; tail -5 "$T/emu.log"; exit 1; }
# never anything but the emulator this script started: what follows takes apps off
case "$("$ADB" shell getprop ro.hardware | tr -d '\r')" in ranchu|goldfish) ;; *) echo "NOT RUN: $ANDROID_SERIAL is not an emulator"; exit 1 ;; esac
"$ADB" shell settings put global package_verifier_enable 0 >/dev/null 2>&1
"$ADB" shell settings put global verifier_verify_adb_installs 0 >/dev/null 2>&1
"$ADB" shell settings put secure show_ime_with_hard_keyboard 0 >/dev/null 2>&1
# Android holds work that needs a network until it has checked the network against Google; there is no Google here,
# so it is told not to check (a setting of the emulator, not of eusync), and the network is taken up again
"$ADB" shell settings put global captive_portal_mode 0 >/dev/null 2>&1
"$ADB" shell svc wifi disable >/dev/null 2>&1; "$ADB" shell svc data disable >/dev/null 2>&1; sleep 2
"$ADB" shell svc wifi enable >/dev/null 2>&1; "$ADB" shell svc data enable >/dev/null 2>&1; sleep 6
# every family app the emulator's picture holds comes off for this session (-read-only: the picture keeps them): one
# signed with another key owns the family's permissions, and eusync could not be put on beside it
for p in $("$ADB" shell pm list packages com.eumeter | tr -d '\r' | sed 's/^package://'); do "$ADB" uninstall "$p" >/dev/null 2>&1; done
"$ADB" install "$SYNC" >/dev/null && "$ADB" install "$SAFE" >/dev/null || { echo "NOT RUN: could not install eusync and eusafe"; exit 1; }
"$ADB" shell pm grant com.eumeter.eusync android.permission.POST_NOTIFICATIONS >/dev/null 2>&1
said=$("$ADB" shell am broadcast -n com.eumeter.eusync/.TestDrive --es url "http://10.0.2.2:$PORT" --es folder made-up-record | tr -d '\r' | tr '\n' ' ')
echo "Android $("$ADB" shell getprop ro.build.version.release | tr -d '\r'), $("$ADB" shell getprop ro.product.model | tr -d '\r'); eusync's stand-in: ${said##*data=}"
grep -q "10.0.2.2:$PORT" <<<"$said" || { echo "NOT RUN: eusync did not take the stand-in"; exit 1; }

ui() { "$ADB" shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; "$ADB" shell cat /sdcard/ui.xml 2>/dev/null; }
texts() { ui | grep -o 'text="[^"]\+"' | sed 's/^text="//; s/"$//' | paste -sd'|' | cut -c1-"${1:-900}"; }
# tap <text> [nth]: the middle of the first (or nth) element whose text is exactly that, or starts with it when it ends in *
tap() {
  local xy; xy=$(ui | python3 -I -c '
import re, sys
want, nth = sys.argv[1], int(sys.argv[2])
def fits(t): return t.startswith(want[:-1]) if want.endswith("*") else t == want
hits = [m for m in re.finditer(r"<node [^>]*?text=\"([^\"]*)\"[^>]*?bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", sys.stdin.read()) if fits(m.group(1))]
if len(hits) >= nth:
    m = hits[nth - 1]; print((int(m.group(2)) + int(m.group(4))) // 2, (int(m.group(3)) + int(m.group(5))) // 2)' "$1" "${2:-1}")
  [ -n "$xy" ] && "$ADB" shell input tap $xy
}
wait_text() { local n=0; until ui | grep -q "$1"; do n=$((n+1)); [ $n -gt "${2:-30}" ] && return 1; sleep 1; done; }
up() { "$ADB" shell input swipe 540 1700 540 "${1:-700}" 300; sleep 1; }       # the page moves up: what is below shows
# the keyboard goes away with Back, pressed only while it shows (Back with no keyboard would leave the page)
keys_away() { "$ADB" shell dumpsys input_method | grep -q 'mInputShown=true' && { "$ADB" shell input keyevent 4; sleep 2; }; return 0; }
# tapd <description>: the same for an icon, by what it is called
tapd() { local xy; xy=$(ui | python3 -I -c '
import re, sys
for m in re.finditer(r"<node [^>]*?content-desc=\"([^\"]*)\"[^>]*?bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", sys.stdin.read()):
    if m.group(1) == sys.argv[1]: print((int(m.group(2)) + int(m.group(4))) // 2, (int(m.group(3)) + int(m.group(5))) // 2); break' "$1"); [ -n "$xy" ] && "$ADB" shell input tap $xy; }
# Android's own "System UI isn't responding" (a slow emulator): Wait
calm() { ui | grep -q 'text="Wait"' && { tap "Wait"; sleep 3; }; return 0; }
runs_log() { "$ADB" shell run-as com.eumeter.eusync cat files/eusync-runs.log 2>/dev/null | tr -d '\r'; }
type_in() { tap "$1" "${3:-1}" && sleep 1 && "$ADB" shell input text "$2" && sleep 1; }
# find <text> : swipes up until it shows (at most 8 times)
find_text() { local n=0; until ui | grep -q "text=\"$1"; do n=$((n+1)); [ $n -gt 8 ] && return 1; up; done; }
wait_file() { local n=0; until [ -f "$D/$1" ]; do n=$((n+1)); [ $n -gt "${2:-120}" ] && return 1; [ -n "$GB" ] && ! kill -0 "$GB" 2>/dev/null && return 1; sleep 1; done; }
tree() { python3 -I -c 'import sys, urllib.request; print(urllib.request.urlopen(urllib.request.Request("http://127.0.0.1:%s/standin/tree" % sys.argv[1], headers={"Authorization": "Bearer the-test-itself"}), timeout=5).read().decode())' "$PORT"; }

if [ -n "${EU_E2E_HOLD:-}" ]; then
  mkdir -p "$EU_E2E_HOLD"; echo ready >"$EU_E2E_HOLD/ready"; n=0
  until [ -f "$EU_E2E_HOLD/stop" ]; do
    for c in "$EU_E2E_HOLD"/cmd.*; do
      [ -f "$c" ] || continue
      ( . "$c" ) >"$EU_E2E_HOLD/out.${c##*.}.part" 2>&1; mv "$EU_E2E_HOLD/out.${c##*.}.part" "$EU_E2E_HOLD/out.${c##*.}"; rm -f "$c"
    done
    sleep 1; n=$((n+1)); [ $n -gt 3000 ] && break
  done
  exit 0
fi

PIN=527194
echo "== 1. the computer makes a vault and keeps it with eusync"
if wait_file computer.sent 1500; then ok "the computer's vault is in the stand-in ($(tree | grep -o '": [0-9]' | wc -l) files of it)"; else bad "the computer's vault is in the stand-in"; tail -30 "$T/gradle.log"; cat "$D/computer.log" 2>/dev/null; exit 1; fi

echo "== 2. the phone gets in without the 24 words"
"$ADB" shell am start -n com.eumeter.keys/.MainActivity >/dev/null
sleep 5; calm
if wait_text 'text="Open your vault on this phone"' 90; then ok "the phone's first page found the vault in eusync by itself"; tap "Open your vault on this phone"
else bad "the first page found the vault by itself (it shows: $(texts 300))"; tap "I already have a vault"; fi
wait_text 'text="Bring eusafe here"' 20 || bad "the Bring page ($(texts 300))"
ui | grep -q 'text="Bring it with eusync"' && tap "Bring it with eusync"
if wait_text 'text="Your vault is here' 120; then ok "eusync brought the vault to the phone, asked by eusafe alone"; else bad "eusync brought the vault ($(texts 500))"; fi
type_in "PIN or passphrase for eusafe" $PIN; type_in "The same again" $PIN; keys_away
find_text "No words to hand" && tap "No words to hand? Get in from your other device" || bad "the way in without the words is offered ($(texts 600))"
FIG=""
for i in $(seq 1 300); do
  x=$(ui); FIG=$(grep -o 'text="[0-9]\{3\} [0-9]\{3\}"' <<<"$x" | head -1 | tr -cd 0-9)
  [ -n "$FIG" ] && break
  grep -q 'text="Try again"' <<<"$x" && { echo "       the phone said: $(grep -o 'text="[^"]\+"' <<<"$x" | sed 's/^text="//; s/"$//' | paste -sd'|' | cut -c1-400)"; tap "Try again"; }
  sleep 2
done
if [ -n "$FIG" ]; then ok "six figures showed on the phone, with nothing pressed in eusync"; else bad "six figures showed on the phone ($(texts 600))"; fi
wait_file computer.typing 200 && ok "the computer asks for them" || bad "the computer asks for the figures"
echo "$FIG" >"$D/figures"
wait_file computer.done 120 && ok "the computer handed the way in over" || bad "the computer handed over"
if wait_text 'text="Mail"' 240; then ok "eusafe is open on the phone, with the computer's login in it"; else bad "eusafe is open on the phone ($(texts 600))"; fi

echo "== 3. a password changed on the computer, nothing pressed there or in eusync"
echo "two-$RANDOM" >"$D/change"; NEW=$(cat "$D/change")
wait_file computer.changed 120 && ok "the change left the computer by itself (eusafe's own ask after the save)" || bad "the change left the computer by itself"
"$ADB" shell am force-stop com.eumeter.keys; sleep 1
"$ADB" shell am start -n com.eumeter.keys/.MainActivity >/dev/null
sleep 3; calm
wait_text 'password="true"' 30 || bad "the phone's locked page ($(texts 300))"
"$ADB" shell input text $PIN; "$ADB" shell input keyevent 66
wait_text 'text="Mail"' 40 || bad "the phone opened with its PIN ($(texts 300))"
keys_away; got=0; t0=$(date +%s)
for i in $(seq 1 30); do
  tap "Mail"; sleep 2; tapd "Show"; sleep 1
  ui | grep -q "text=\"$NEW\"" && { got=1; break; }
  "$ADB" shell input keyevent 4; sleep 3
done
[ $got = 1 ] && ok "the phone shows the new password $(( $(date +%s) - t0 )) s after it was unlocked, no Quick sync" || bad "the phone shows the new password ($(texts 600))"
"$ADB" shell input keyevent 4; sleep 2

echo "== 4. a login added on the phone, nothing else pressed"
keys_away; before=$(runs_log | grep -c "a run for its vault queued")
tap "Passwords"; sleep 3
if tap "Add a login"; then :; else bad "Add a login is offered ($(texts 500))"; fi
sleep 3
type_in "Name" "Bank" && type_in "Username or email" "ada" && type_in "Password" "three-33" || bad "the new login's fields ($(texts 500))"
keys_away; tap "Save"; sleep 3
echo "Bank" >"$D/expect"
wait_file computer.got 180 && ok "the computer has the phone's new login" || bad "the computer has the phone's new login ($(texts 400))"
[ "$(runs_log | grep -c "a run for its vault queued")" -gt "$before" ] && ok "  the phone's eusync was asked by the save itself (its run log)" || bad "  the phone's eusync was asked by the save"
sleep 20; n=$(runs_log | grep -c "a run for its vault queued"); sleep 20
[ "$(runs_log | grep -c "a run for its vault queued")" = "$n" ] && ok "  and the asks stop: none in 20 quiet seconds ($n in the whole run)" || bad "  the asks stop once nothing changes"

touch "$D/stop"; [ -n "$GB" ] && wait "$GB"; GB=""
grep -q -E "BUILD SUCCESSFUL|^OK \(1 test\)" "$T/gradle.log" && ok "the computer's half ended well" || { bad "the computer's half ended well"; grep -E "FAILED|never:|Exception" "$T/gradle.log" | head -10; }
echo "-- what the computer's half wrote"; sed 's/^/   /' "$D/computer.log" 2>/dev/null | tail -40
echo "-- the phone's eusync, its own run log"; runs_log | tail -30 | sed 's/^/   /'
echo "-- the stand-in: $(grep -c . "$T/drive.log" 2>/dev/null) requests; a request to anything else was not possible (no network)"
echo; echo "$pass ok, $fail failed"
[ "$fail" = 0 ]
