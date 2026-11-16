#!/usr/bin/env bash
# Installs ALL the phone apps (eumeter, eusync, euhome, eumaps, euweather, euview, eufiles) in one go — never depends on which run
# configuration Android Studio happens to have selected. Builds first, then
# installs over ADB (USB or wireless debugging).
#
# eumeter goes on as the FAST build by default (2026-10-30): release code,
# not debuggable, so Android compiles it — a cold home in ~0.3–0.6 s with no
# stall, against 1.4–2.3 s + a 4 s stall for debug. Same app, same data,
# same debug key. Pass --debug when actually debugging (debugger, layout
# inspector, `adb run-as` to pull freeze.log); the fast build takes a few
# minutes longer to build. eusync, euhome and eumaps are debug either way.
set -e
cd "$(dirname "$0")"
APP_VARIANT=fast
for arg in "$@"; do
  case "$arg" in
    --debug) APP_VARIANT=debug ;;
    *) echo "Unknown option: $arg (only --debug)" >&2; exit 2 ;;
  esac
done
APP_TASK=":app:assemble${APP_VARIANT^}"
JBR=/home/jim/Downloads/android-studio-panda4-patch1-linux/android-studio/jbr
ADB=/home/jim/Android/Sdk/platform-tools/adb

# WHICH PHONE. Wireless debugging routinely leaves the SAME phone listed
# twice (two _adb-tls-connect transports), and a bare `adb install` then
# fails with "more than one device" — which, under `set -e`, aborted this
# script AFTER a successful build. The build looked fine, nothing was
# installed, and the phone kept running the old code: exactly the false
# "I sent it to the phone" that cost an afternoon of debugging a bug that
# was already fixed. So: pick one device explicitly and say which.
# Parse by STRIPPING the trailing state, not by field number: an mDNS
# wireless serial contains spaces ("adb-XXX (2)._adb-tls-connect._tcp"), so
# splitting on whitespace truncates it to "adb-XXX" — a serial that matches
# no device, which read as "No device" with the phone plainly connected.
mapfile -t SERIALS < <(
  "$ADB" devices | sed -n 's/[[:space:]]*device$//p' | grep -v '^List of devices'
)
if [ "${#SERIALS[@]}" -eq 0 ]; then
  echo "=============================================" >&2
  echo "NOTHING INSTALLED — adb sees no phone." >&2
  echo "Plug in USB (check the phone is in file-transfer / debugging mode," >&2
  echo "not charge-only), or reconnect wireless debugging, then rerun." >&2
  echo "=============================================" >&2
  exit 1
fi
TARGET="${SERIALS[0]}"
if [ "${#SERIALS[@]}" -gt 1 ]; then
  echo "${#SERIALS[@]} transports listed (usually one phone twice over wireless)."
  echo "Installing to: $TARGET"
fi

# Check the phone BEFORE the minute-long build. A "No device" line after a
# wall of Gradle output ending in BUILD SUCCESSFUL reads as success — that is
# exactly how a 2026-10-11 run "installed" nothing. Fail first, fail loudly.
echo "Device: $TARGET"
echo "eumeter build: $APP_VARIANT"

java -cp gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain \
  -Dorg.gradle.java.home="$JBR" $APP_TASK :eusync:assembleDebug :euhome:assembleDebug :eumaps:assembleDebug :euweather:assembleDebug :euview:assembleDebug :eufiles:assembleDebug :eumessages:assembleDebug


install_to() {
  # An install can fail for reasons a rebuild won't fix — a signature clash
  # with an existing build, or no space. Say which, instead of a bare exit.
  if ! out=$("$ADB" -s "$TARGET" install -r "$1" 2>&1); then
    echo "$out" >&2
    case "$out" in
      *INSTALL_FAILED_UPDATE_INCOMPATIBLE*|*signatures*)
        echo "→ Signed with a different key than what's installed. Uninstall first:" >&2
        echo "   $ADB -s $TARGET uninstall $2" >&2 ;;
      *INSTALL_FAILED_INSUFFICIENT_STORAGE*)
        echo "→ Not enough space on the phone." >&2 ;;
    esac
    exit 1
  fi
  echo "$out" | tail -1
}

install_to "app/build/outputs/apk/$APP_VARIANT/app-$APP_VARIANT.apk" com.eumeter.app
# Compile it NOW from its profile: left alone, Android does that only when
# the phone is idle and charging, and until then the fast build runs JIT.
if [ "$APP_VARIANT" = fast ]; then
  "$ADB" -s "$TARGET" shell cmd package compile -m speed-profile com.eumeter.app >/dev/null 2>&1 \
    && echo "eumeter compiled (speed-profile)" || echo "eumeter compile skipped — it will happen when the phone is idle"
fi
install_to eusync/build/outputs/apk/debug/eusync-debug.apk com.eumeter.eusync
install_to euhome/build/outputs/apk/debug/euhome-debug.apk com.eumeter.eulock
install_to eumaps/android/build/outputs/apk/debug/eumaps-debug.apk com.eumeter.eumaps
install_to euweather/build/outputs/apk/debug/euweather-debug.apk com.eumeter.euweather
install_to euview/build/outputs/apk/debug/euview-debug.apk com.eumeter.euview
install_to eufiles/build/outputs/apk/debug/eufiles-debug.apk com.eumeter.eufiles
install_to eumessages/build/outputs/apk/debug/eumessages-debug.apk com.eumeter.eumessages

# PROOF, not hope: print what the phone now actually carries. A silent
# success that left the old build on the device is the failure this whole
# script exists to prevent.
echo "installed: eumeter ($APP_VARIANT) + eusync + euhome + eumaps + euweather + euview + eufiles + eumessages"
for pkg in com.eumeter.app com.eumeter.eusync com.eumeter.eulock com.eumeter.eumaps com.eumeter.euweather com.eumeter.euview com.eumeter.eufiles com.eumeter.eumessages; do
  stamp=$("$ADB" -s "$TARGET" shell dumpsys package "$pkg" 2>/dev/null \
    | awk -F= '/lastUpdateTime/ { print $2; exit }')
  echo "  $pkg  updated ${stamp:-unknown}"
done

# eubrowser is NOT a Gradle module of this repo (see eubrowser/CLAUDE.md):
# it is built by eubrowser/android/build.sh, which takes ~20 minutes, so it
# is never rebuilt here — this installs the app that script last built, and
# says how old that build is. Last, so its failure cannot stop the others.
EUBROWSER_APK=eubrowser/android/out/eubrowser.apk
if [ -f "$EUBROWSER_APK" ]; then
  echo "eubrowser: installing the build of $(date -r "$EUBROWSER_APK" '+%Y-%m-%d %H:%M') (rebuild: eubrowser/android/build.sh)"
  install_to "$EUBROWSER_APK" com.eumeter.eubrowser
  stamp=$("$ADB" -s "$TARGET" shell dumpsys package com.eumeter.eubrowser 2>/dev/null \
    | awk -F= '/lastUpdateTime/ { print $2; exit }')
  echo "  com.eumeter.eubrowser  updated ${stamp:-unknown}"
else
  echo "eubrowser: NOT installed — no build yet. Run eubrowser/android/build.sh, then this again."
fi
