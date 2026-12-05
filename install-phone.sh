#!/usr/bin/env bash
# Installs the phone apps — never depends on which run configuration Android
# Studio happens to have selected. Builds first, then installs over ADB (USB
# or wireless debugging).
#
#   ./install-phone.sh                    every app of the family
#   ./install-phone.sh euweather          just that one
#   ./install-phone.sh eumeter eusafe     just those, in the order named
#
# Apps: eumeter eusync euhome eumaps euweather euview eufiles eumessages
# eusafe eutime eubooks eubrowser eumail euoffice. Naming apps is how a new or risky one goes on by itself
# (2026-11-16): only the named apps are built and touched; the rest of the
# phone stays exactly as it was.
#
# eusafe was eulock and eutime was euclock until 2026-11-22: the old words
# are still taken as arguments and mean the renamed apps. On the phone each
# is the SAME app as before (ids com.eumeter.keys and com.eumeter.euclock
# never changed), so installing updates it in place with everything it holds.
#
# eumeter goes on as the FAST build by default (2026-10-30): release code,
# not debuggable, so Android compiles it — a cold home in ~0.3–0.6 s with no
# stall, against 1.4–2.3 s + a 4 s stall for debug. Same app, same data,
# same debug key. Pass --debug when actually debugging (debugger, layout
# inspector, `adb run-as` to pull freeze.log); the fast build takes a few
# minutes longer to build. Every other app is a debug build either way.
set -e
cd "$(dirname "$0")"
APP_VARIANT=fast
ALL_APPS=(eumeter eusync euhome eumaps euweather euview eufiles eumessages eusafe eutime eubooks eubrowser eumail euoffice)
APPS=()
for arg in "$@"; do
  case "$arg" in
    --debug) APP_VARIANT=debug ;;
    eulock)  echo "eulock is now called eusafe: installing eusafe."; APPS+=(eusafe) ;;
    euclock) echo "euclock is now called eutime: installing eutime."; APPS+=(eutime) ;;
    eumeter|eusync|euhome|eumaps|euweather|euview|eufiles|eumessages|eusafe|eutime|eubooks|eubrowser|eumail|euoffice) APPS+=("$arg") ;;
    *) echo "Unknown: $arg (--debug, or apps: ${ALL_APPS[*]})" >&2; exit 2 ;;
  esac
done
[ "${#APPS[@]}" -eq 0 ] && APPS=("${ALL_APPS[@]}")

# One row per app: the Gradle task that builds it, the APK that makes, and
# the id Android knows it by. euhome's id is still com.eumeter.eulock (its
# grants hang on it), which is why eusafe — the keys app, itself called eulock
# for a while — is com.eumeter.keys. eutime's id is still com.eumeter.euclock:
# the app was renamed, and Android must see an update, not a second app.
task_of() {
  case "$1" in
    eumeter)    echo ":app:assemble${APP_VARIANT^}" ;;
    eumaps)     echo ":eumaps:assembleDebug" ;;
    eubrowser)  ;;   # not a Gradle module — see the end of this script
    eumail)     ;;   # nor this one (eumail/CLAUDE.md)
    euoffice)   ;;   # nor this one (euoffice/CLAUDE.md)
    *)          echo ":$1:assembleDebug" ;;
  esac
}
apk_of() {
  case "$1" in
    eumeter)    echo "app/build/outputs/apk/$APP_VARIANT/app-$APP_VARIANT.apk" ;;
    eumaps)     echo "eumaps/android/build/outputs/apk/debug/eumaps-debug.apk" ;;
    eubrowser)  echo "eubrowser/android/out/eubrowser.apk" ;;
    eumail)     echo "eumail/android/out/eumail.apk" ;;
    euoffice)   echo "euoffice/android/out/euoffice.apk" ;;
    *)          echo "$1/build/outputs/apk/debug/$1-debug.apk" ;;
  esac
}
pkg_of() {
  case "$1" in
    eumeter)    echo com.eumeter.app ;;
    euhome)     echo com.eumeter.eulock ;;
    eusafe)     echo com.eumeter.keys ;;
    eutime)     echo com.eumeter.euclock ;;
    *)          echo "com.eumeter.$1" ;;
  esac
}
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
echo "Apps: ${APPS[*]}"
case " ${APPS[*]} " in *" eumeter "*) echo "eumeter build: $APP_VARIANT" ;; esac

TASKS=()
for app in "${APPS[@]}"; do
  t=$(task_of "$app"); [ -n "$t" ] && TASKS+=("$t")
done
if [ "${#TASKS[@]}" -gt 0 ]; then
  # packaging works on the real disk: /tmp is in memory and ten apps at once filled it (2026-12-01: truncated .debs)
  EU_TMP="$HOME/.cache/eu-build-tmp"; mkdir -p "$EU_TMP"; export TMPDIR="$EU_TMP"
  java -cp gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain \
    -Dorg.gradle.java.home="$JBR" -Djava.io.tmpdir="$EU_TMP" -Dorg.gradle.daemon=false -Pkotlin.compiler.execution.strategy=in-process "${TASKS[@]}"  # nothing left in memory after (2026-12-01: idle daemons held 3.5 GB)
fi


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

# eubrowser is NOT a Gradle module of this repo (see eubrowser/CLAUDE.md):
# it is built by eubrowser/android/build.sh, which takes ~20 minutes, so it
# is never rebuilt here — this installs the app that script last built, and
# says how old that build is. With no build yet it is skipped, loudly, and
# the others still go on.
DONE=()
MISSED=()
for app in "${APPS[@]}"; do
  apk=$(apk_of "$app")
  # (eumail and euoffice are built the same way, by <app>/android/build.sh — their CLAUDE.md;
  #  euoffice's first build takes hours, so here it is only ever installed, never built)
  if [ "$app" = eubrowser ] || [ "$app" = eumail ] || [ "$app" = euoffice ]; then
    if [ ! -f "$apk" ]; then
      echo "$app: NOT installed — no build yet. Run $app/android/build.sh, then this again."
      MISSED+=("$app")
      continue
    fi
    echo "$app: installing the build of $(date -r "$apk" '+%Y-%m-%d %H:%M') (rebuild: $app/android/build.sh)"
  fi
  install_to "$apk" "$(pkg_of "$app")"
  DONE+=("$app")
  # Compile eumeter NOW from its profile: left alone, Android does that only
  # when the phone is idle and charging, and until then the fast build runs JIT.
  if [ "$app" = eumeter ] && [ "$APP_VARIANT" = fast ]; then
    "$ADB" -s "$TARGET" shell cmd package compile -m speed-profile com.eumeter.app >/dev/null 2>&1 \
      && echo "eumeter compiled (speed-profile)" || echo "eumeter compile skipped — it will happen when the phone is idle"
  fi
done

# PROOF, not hope: print what the phone now actually carries. A silent
# success that left the old build on the device is the failure this whole
# script exists to prevent.
echo "installed: ${DONE[*]}"
for app in "${DONE[@]}"; do
  pkg=$(pkg_of "$app")
  stamp=$("$ADB" -s "$TARGET" shell dumpsys package "$pkg" 2>/dev/null \
    | awk -F= '/lastUpdateTime/ { print $2; exit }')
  echo "  $pkg  updated ${stamp:-unknown}"
done
# …and what it does NOT carry, said last, where it is read: one line in the
# middle of the build's output was easy to miss, and the app then simply
# wasn't on the phone.
if [ "${#MISSED[@]}" -gt 0 ]; then
  echo "NOT installed (no build yet): ${MISSED[*]}"
  echo "  build each with <app>/android/build.sh, then run this again"
fi
