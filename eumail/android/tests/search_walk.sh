#!/usr/bin/env bash
# The phone walk of searching (docs/EUMAIL.md §27): a search of four accounts, left and come back to, a found mail opened
# and swiped both ways, the list of them all. Offline, made-up accounts, stand-in servers as slow as real ones (search_serve.py).
#   scripts/eu-run --alone --mem 9G --hours 1 eumail_search_walk -- eumail/android/tests/search_walk.sh <folder for what it sees>
# It needs eumail/android/out/eumail.apk (eumail/android/build.sh); its last part, translating, a build whose translator is a
# stand-in (standin_translator.js) and whose lists come from 127.0.0.1:20180; it says so where there is none. Nothing leaves the machine: airplane mode is proved
# first, and the made-up accounts (search_walk_accounts.k9s) reach servers on 127.0.0.1 through adb only.
set -uo pipefail
T="$(cd "$(dirname "$0")" && pwd)"; WT="$(cd "$T/../../.." && pwd)"
[ -n "${1:-}" ] || { echo "say the folder for what the walk sees (a new one, not in the repo)"; exit 2; }
APK="$WT/eumail/android/out/eumail.apk"
[ -f "$APK" ] || { echo "NOT RUN: no $APK (the build has not come through)"; exit 2; }
cd "$WT"
SDK=${ANDROID_HOME:-$HOME/Android/Sdk}; PORT=5626; A="$SDK/platform-tools/adb -s emulator-$PORT"
O="$1"; mkdir -p "$O"
EMU=""; SRV=""
cleanup() {
  [ -n "$SRV" ] && kill "$SRV" 2>/dev/null
  if [ -n "$EMU" ]; then $A logcat -d > "$O/logcat.txt" 2>&1; $A emu kill >/dev/null 2>&1; sleep 3; kill "$EMU" 2>/dev/null; fi
}
trap cleanup EXIT
python3 -I "$T/search_serve.py" 20243 "$O/truth.txt" 80 8 20180 > "$O/serve.log" 2>&1 & SRV=$!
"$SDK/emulator/emulator" -avd "${EU_AVD:-Pixel_8}" -memory 4096 -no-window -no-audio -no-boot-anim -no-snapshot -read-only -gpu swiftshader_indirect -port "$PORT" >"$O/emu.log" 2>&1 & EMU=$!
timeout 240 $A wait-for-device || { echo "NOT RUN: the emulator did not start"; exit 2; }
for i in $(seq 1 200); do [ "$($A shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done
scripts/emu-offline.sh "emulator-$PORT" || exit 1
$A shell "settings put global package_verifier_enable 0; settings put global verifier_verify_adb_installs 0; settings put global hide_error_dialogs 1; settings put system screen_off_timeout 1800000; settings put system accelerometer_rotation 0; for s in window_animation_scale transition_animation_scale animator_duration_scale; do settings put global \$s 0; done; pm disable-user --user 0 com.android.vending" >/dev/null 2>&1
echo "Android $($A shell getprop ro.build.version.release | tr -d '\r'), airplane mode proved; the stand-in servers reach the phone through adb only"
for p in 20243 20244 20245 20246 20180; do $A reverse tcp:$p tcp:$p >/dev/null || { echo "NOT RUN: adb reverse $p"; exit 2; }; done
grep -q "ready" "$O/serve.log" || { echo "NOT RUN: the stand-in servers did not start"; cat "$O/serve.log"; exit 2; }
$A uninstall com.eumeter.eumail >/dev/null 2>&1
$A install "$APK" 2>&1 | tail -1
$A push "$T/search_walk_accounts.k9s" /sdcard/Download/eumail-walk.k9s >/dev/null
$A shell "am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/eumail-walk.k9s" >/dev/null 2>&1
$A shell input keyevent KEYCODE_WAKEUP; $A shell wm dismiss-keyguard >/dev/null 2>&1
# nothing is pressed until the phone has settled: just started, it may end programs of its own accord (the sixth run lost
# eumail and the launcher to it). Settled: both still the same processes after a minute.
both() { echo "$($A shell pidof com.eumeter.eumail | tr -d '\r') $($A shell pidof com.google.android.apps.nexuslauncher | tr -d '\r')"; }
settled=""
for i in 1 2 3 4 5 6; do
  $A shell monkey -p com.eumeter.eumail -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 5
  was="$(both)"; sleep 60; now="$(both)"; echo "settling $i: eumail and the launcher were [$was], a minute later [$now]"
  case "$was" in [0-9]*" "[0-9]*) [ "$was" = "$now" ] && { settled=1; break; } ;; esac
done
[ -n "$settled" ] || { echo "NOT RUN: the phone did not settle in six minutes"; exit 2; }
python3 -I "$T/search_walk.py" "emulator-$PORT" "$O" "$O/truth.txt" "$WT" "$APK" /nowhere; code=$?
echo "walk ended with $code"
exit $code
