#!/usr/bin/env bash
# PLAYBACK ERRORS CAN BE READ: the look on an emulator, offline (docs/EUTUBE.md, "Playback errors can be read").
#   scripts/eu-run --alone --mem 9G --hours 1 eutube_errors_walk -- eutube/android/tests/errors_walk.sh <a debug build of eutube> <folder for what it sees>
# The phone's page empty and with an error kept, its text selected and copied; the TV player's line while it tries
# again; the note when subtitles went; the TV's page in Settings, About. Nothing leaves the machine: airplane mode is
# proved first, and the one made-up source (errors_walk_serve.py) reaches the phone through adb only. NO VIDEO PLAYS.
set -uo pipefail
T="$(cd "$(dirname "$0")" && pwd)"; WT="$(cd "$T/../../.." && pwd)"
APK=${1:?a debug build of eutube (android/build.sh)}; O=$(realpath -m "${2:?a folder for the pictures}"); mkdir -p "$O"
[ -f "$APK" ] || { echo "NOT RUN: no $APK"; exit 2; }
cd "$WT"
SDK=${ANDROID_HOME:-$HOME/Android/Sdk}; PORT=${EU_EMU_PORT:-5614}; WEB=8771; A="$SDK/platform-tools/adb -s emulator-$PORT"; PKG=com.eumeter.eutube
JDB=$(ls -d "$HOME"/.gradle/jdks/*17*/bin/jdb 2>/dev/null | head -1)
EMU=""; SRV=""
cleanup() {
  [ -n "$SRV" ] && kill "$SRV" 2>/dev/null
  if [ -n "$EMU" ]; then $A logcat -d > "$O/logcat.txt" 2>&1; $A emu kill >/dev/null 2>&1; sleep 3; kill "$EMU" 2>/dev/null; fi
}
trap cleanup EXIT
python3 -I "$T/errors_walk_serve.py" "$WEB" "$O/serve.log" > "$O/serve.out" 2>&1 & SRV=$!
"$SDK/emulator/emulator" -avd "${EU_AVD:-Pixel_8}" -memory 4096 -no-window -no-audio -no-boot-anim -no-snapshot -read-only -gpu swiftshader_indirect -port "$PORT" >"$O/emu.log" 2>&1 & EMU=$!
timeout 240 $A wait-for-device || { echo "NOT RUN: the emulator did not start"; exit 2; }
for i in $(seq 1 200); do [ "$($A shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done
scripts/emu-offline.sh "emulator-$PORT" || exit 1
$A shell "settings put global package_verifier_enable 0; settings put global verifier_verify_adb_installs 0; settings put global hide_error_dialogs 1; settings put system screen_off_timeout 1800000; settings put system accelerometer_rotation 0; for s in window_animation_scale transition_animation_scale animator_duration_scale; do settings put global \$s 0; done; pm disable-user --user 0 com.android.vending" >/dev/null 2>&1
echo "Android $($A shell getprop ro.build.version.release | tr -d '\r'), airplane mode proved; the stand-in source reaches the phone through adb only"
$A reverse "tcp:$WEB" "tcp:$WEB" >/dev/null || { echo "NOT RUN: adb reverse"; exit 2; }
grep -q ready "$O/serve.out" || { echo "NOT RUN: the stand-in source did not start"; cat "$O/serve.out"; exit 2; }
# the home screen stands and answers before anything is put on (a launcher that is not answering is ended, never pressed)
n=0; for i in $(seq 60); do f=$($A shell dumpsys window | tr -d '\r' | grep -m1 mCurrentFocus)
  case "$f" in *"Not Responding: com.google.android.apps.nexuslauncher"*) $A shell am force-stop com.google.android.apps.nexuslauncher; n=0 ;; *nexuslauncher/*) n=$((n+1)) ;; *) n=0 ;; esac
  [ $n = 3 ] && break; sleep 5; done
[ $n = 3 ] || { echo "NOT RUN: the emulator's home screen never stood still ($f)"; exit 1; }
$A uninstall $PKG >/dev/null 2>&1
out=$($A install "$APK" 2>&1 | tail -1); [ "$out" = Success ] || { echo "NOT RUN: the build would not go on ($out)"; exit 2; }
$A shell dumpsys package $PKG | grep -q "pkgFlags=\[.*DEBUGGABLE" || { echo "NOT RUN: this walk reads the app's own store, so it needs a debug build"; exit 2; }
$A shell input keyevent KEYCODE_WAKEUP; $A shell wm dismiss-keyguard >/dev/null 2>&1
python3 -I "$T/errors_walk.py" "emulator-$PORT" "$O" "$WT" "$WEB" "$JDB"; code=$?
echo "walk ended with $code"
exit $code
