#!/usr/bin/env bash
# Does each of the family's phone apps START? On an EMULATOR only, never a phone.
#
#   scripts/phone-smoke.sh                 # every app whose APK is built
#   scripts/phone-smoke.sh eufiles euview  # only those
#
# Why (2026-12-13): eufiles on the phone stopped at every start for a week (Android's
# verifier refused one very large function; the computer's Java runs it without a
# word) and nothing here could have said so: unit tests and a compiling build do not
# load an app's classes on Android. This does the one thing that would have: puts
# each built APK on an emulator, starts it, and reads the crash log.
#
# It installs the APKs ALREADY BUILT (the same files install-phone.sh would put on
# the phone; their places and ids are read from that script, not kept twice) and
# builds nothing. The emulator's network is off while it runs, so no app started
# here reaches any service, and is put back as it was after.
#
# For each app it also asks Android to verify EVERY class (not only the first
# screen's) and names each function Android refuses.
#
# Ends with one line per app: started / CRASHED (the exception's first line) /
# started but Android refuses N functions / no APK built / not installed.
# Exit 1 if any app crashed, has a refused function or could not be put on.
#
# The emulator must be running already, e.g.:
#   ~/Android/Sdk/emulator/emulator -avd Pixel_8 -no-window -no-audio -no-boot-anim -no-snapshot-save -read-only
set -u
cd "$(dirname "$0")/.."
ADB=${ADB:-/home/jim/Android/Sdk/platform-tools/adb}
ALL_APPS=(eumeter eusync euhome eumaps euweather euview eufiles eumessages eusafe eutime eubooks eucalendar eustudio eureferences eumusic eubrowser eumail euoffice eutube)
WAIT=${EU_SMOKE_WAIT:-8}

APPS=()
for arg in "$@"; do
  case "$arg" in
    eulock)  APPS+=(eusafe) ;;
    euclock) APPS+=(eutime) ;;
    *) found=no; for a in "${ALL_APPS[@]}"; do [ "$a" = "$arg" ] && found=yes; done
       [ "$found" = yes ] || { echo "Unknown: $arg (apps: ${ALL_APPS[*]})" >&2; exit 2; }
       APPS+=("$arg") ;;
  esac
done
[ "${#APPS[@]}" -eq 0 ] && APPS=("${ALL_APPS[@]}")

# AN EMULATOR, AND ONLY ONE: a serial that does not begin "emulator-" is a real device and is never touched.
mapfile -t EMUS < <("$ADB" devices | sed -n 's/[[:space:]]*device$//p' | grep '^emulator-')
if [ "${#EMUS[@]}" -eq 0 ]; then
  echo "NOTHING CHECKED: no emulator is running (a phone, if one is connected, is left alone)." >&2
  echo "Start one first, e.g.: ~/Android/Sdk/emulator/emulator -avd Pixel_8 -no-window -no-audio -no-boot-anim -no-snapshot-save -read-only" >&2
  exit 1
fi
TARGET=${EMUS[0]}
case "$TARGET" in emulator-*) ;; *) echo "NOTHING CHECKED: $TARGET is not an emulator." >&2; exit 1 ;; esac
adb() { "$ADB" -s "$TARGET" "$@"; }

# install-phone.sh's own table: which APK each app is, and the id Android knows it by
APP_VARIANT=fast
eval "$(sed -n '/^apk_of() {$/,/^}$/p; /^pkg_of() {$/,/^}$/p' install-phone.sh)"
declare -F apk_of >/dev/null && declare -F pkg_of >/dev/null || { echo "NOTHING CHECKED: install-phone.sh no longer has apk_of / pkg_of to read." >&2; exit 1; }
# eumeter is built fast or debug: whichever is there, the newer first
eumeter_apk() { ls -t app/build/outputs/apk/fast/app-fast.apk app/build/outputs/apk/debug/app-debug.apk 2>/dev/null | head -1; }

# no network while the apps are started; back as it was afterwards, however this ends
WIFI=$(adb shell settings get global wifi_on 2>/dev/null | tr -d '\r')
DATA=$(adb shell settings get global mobile_data 2>/dev/null | tr -d '\r')
net_back() { [ "$WIFI" = 0 ] || adb shell svc wifi enable >/dev/null 2>&1; [ "$DATA" = 0 ] || adb shell svc data enable >/dev/null 2>&1; }
LINES=(); REMOVED=()
finish() {
  net_back
  echo
  echo "Phone apps on the emulator ($TARGET):"
  if [ "${#LINES[@]}" -eq 0 ]; then echo "  nothing was checked"; else printf '  %s\n' "${LINES[@]}"; fi
  [ "${#REMOVED[@]}" -eq 0 ] || echo "  (the emulator had no room for them all: after their check, taken off it again: ${REMOVED[*]})"
}
trap finish EXIT
adb shell svc wifi disable >/dev/null 2>&1; adb shell svc data disable >/dev/null 2>&1

bad=0; checked=0; DONE=(); REMOVED=()
for app in "${APPS[@]}"; do
  if [ "$app" = eumeter ]; then apk=$(eumeter_apk); else apk=$(apk_of "$app"); fi
  pkg=$(pkg_of "$app")
  if [ -z "$apk" ] || [ ! -f "$apk" ]; then LINES+=("$app: no APK built"); continue; fi
  built=$(date -r "$apk" '+%Y-%m-%d %H:%M')
  out=$(adb install -r -d "$apk" 2>&1)
  if ! echo "$out" | grep -q "^Success"; then
    # signed otherwise than what is on the emulator (a build of another day): take the old one off, once, and try again
    if echo "$out" | grep -q "INSTALL_FAILED_UPDATE_INCOMPATIBLE"; then adb uninstall "$pkg" >/dev/null 2>&1; out=$(adb install -r -d "$apk" 2>&1); fi
    # NO ROOM (an emulator's storage is small and the family is large): the apps this run has already checked are
    # taken off the emulator one by one until this one fits. They are named at the end.
    while echo "$out" | grep -qE "INSTALL_FAILED_INSUFFICIENT_STORAGE|not enough space" && [ "${#DONE[@]}" -gt 0 ]; do
      gone=${DONE[0]}; DONE=("${DONE[@]:1}")
      adb uninstall "$(pkg_of "$gone")" >/dev/null 2>&1 && REMOVED+=("$gone")
      out=$(adb install -r -d "$apk" 2>&1)
    done
  fi
  if ! echo "$out" | grep -q "^Success"; then
    why=$(echo "$out" | grep -o "Failure \[[^]]*" | head -1 | cut -c10-150)
    [ -n "$why" ] || why=$(echo "$out" | grep -m1 -iE "exception: |error: " | sed 's/^.*[Ee]xception: //' | cut -c1-150)
    [ -n "$why" ] || why=$(echo "$out" | grep -v '^[[:space:]]*$' | tail -1 | cut -c1-150)
    LINES+=("$app: NOT INSTALLED on the emulator ($why) [built $built]"); bad=1; continue
  fi
  # EVERY CLASS OF IT, NOT ONLY THE FIRST SCREEN'S: Android is asked to verify the whole app now, and names each
  # function it refuses (such a function stops the app the moment its screen is opened, wherever that is).
  adb logcat -c >/dev/null 2>&1
  adb shell cmd package compile -m verify -f "$pkg" >/dev/null 2>&1
  sleep 1
  refused=$(adb logcat -d 2>/dev/null | sed -n 's/^.*dex2oat[0-9]*: Verification error in [a-zA-Z0-9_.$<>\[\]]* \([^(]*\)(.*$/\1/p' | sort -u)
  adb shell am force-stop "$pkg" >/dev/null 2>&1
  adb logcat -c >/dev/null 2>&1
  adb shell monkey -p "$pkg" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  # a slow emulator may take a while to bring the process up: wait for it (30 s at most), then the time it must stay up
  for _ in $(seq 30); do [ -n "$(adb shell pidof "$pkg" 2>/dev/null | tr -d '\r')" ] && break; adb logcat -d -b crash 2>/dev/null | grep -q "Process: $pkg" && break; sleep 1; done
  sleep "$WAIT"
  checked=$((checked + 1))
  crash=$(adb logcat -d -b crash 2>/dev/null | grep -A2 "FATAL EXCEPTION" | grep -A1 "Process: $pkg" | tail -1 | sed 's/^.*AndroidRuntime: //' | cut -c1-220)
  if [ -n "$crash" ]; then LINES+=("$app: CRASHED at start: $crash [built $built]"); bad=1
  elif [ -n "$refused" ]; then LINES+=("$app: started, but ANDROID REFUSES $(echo "$refused" | wc -l) of its functions (their screens will crash): $(echo "$refused" | tr '\n' ' ' | cut -c1-400) [built $built]"); bad=1
  elif [ -z "$(adb shell pidof "$pkg" 2>/dev/null | tr -d '\r')" ]; then LINES+=("$app: NOT RUNNING after its start (no crash logged) [built $built]"); bad=1
  else LINES+=("$app: started [built $built]"); fi
  adb shell am force-stop "$pkg" >/dev/null 2>&1
  DONE+=("$app")
done
[ "$checked" -eq 0 ] && LINES+=("(no app could be started: nothing was checked)") && bad=1
exit $bad
