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
# eusafe eutime eubooks eucalendar eustudio eureferences eumusic euinstaller eubrowser eumail euoffice eutube eukeyboard. Naming apps is how a new or risky one goes on by itself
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
# minutes longer to build. Every other app is a debug build either way, BUT EUSAFE:
#
# eusafe NEVER goes on as a debug build (2026-12-24, docs/EUSAFE.md §14.45), --debug or not: a debuggable vault's
# private files can be read by anyone at a computer with USB debugging (adb run-as). It is built as its own fast
# build (release code, not debuggable, eusafe/build.gradle.kts), and before it goes on the built file is READ: it
# must say it is not debuggable and list no permission outside eusafe/permissions.allow
# (scripts/release/check-apk-permissions.py), or it is not installed and the report says why.
#
# ONE KEY WITH EVERYONE (2026-12-18, docs/EUINSTALLER.md "One key"): each APK is signed the family's way before it
# goes on (scripts/release/family-sign.sh): the release key, carrying the move from the debug key. The first time,
# Android takes it as an ordinary update of the debug-signed app (nothing reinstalled, nothing lost); from then on this
# phone and everyone's take the same builds, so euinstaller can update this phone from the public releases too. After
# that move a build signed with the debug key alone is refused, which is why this needs keystore.properties; without
# it (someone else's checkout) the apps go on as built. With euinstaller on the phone it is named their installer
# (its updates then go on without a question), and told which source the builds came from (it offers no public build
# of that same source over them).
set -e
cd "$(dirname "$0")"
APP_VARIANT=fast
ALL_APPS=(euinstaller eumeter eusync euhome eumaps euweather euview eufiles eumessages eusafe eutime eubooks eucalendar eustudio eureferences eumusic eubrowser eumail euoffice eutube eukeyboard)
APPS=()
for arg in "$@"; do
  case "$arg" in
    --debug) APP_VARIANT=debug ;;
    eulock)  echo "eulock is now called eusafe: installing eusafe."; APPS+=(eusafe) ;;
    euclock) echo "euclock is now called eutime: installing eutime."; APPS+=(eutime) ;;
    eumeter|eusync|euhome|eumaps|euweather|euview|eufiles|eumessages|eusafe|eutime|eubooks|eucalendar|eustudio|eureferences|eumusic|euinstaller|eubrowser|eumail|euoffice|eutube|eukeyboard) APPS+=("$arg") ;;
    *) echo "Unknown: $arg (--debug, or apps: ${ALL_APPS[*]})" >&2; exit 2 ;;
  esac
done
[ "${#APPS[@]}" -eq 0 ] && APPS=("${ALL_APPS[@]}")
# From here on, however this script ends, its LAST lines say what happened to each app (scripts/eu-build-report.sh).
. scripts/eu-build-report.sh
eu_report_begin "Phone" "${APPS[@]}"

# One row per app: the Gradle task that builds it, the APK that makes, and
# the id Android knows it by. euhome's id is still com.eumeter.eulock (its
# grants hang on it), which is why eusafe — the keys app, itself called eulock
# for a while — is com.eumeter.keys. eutime's id is still com.eumeter.euclock:
# the app was renamed, and Android must see an update, not a second app.
task_of() {
  case "$1" in
    eumeter)    echo ":app:assemble${APP_VARIANT^}" ;;
    eumaps)     echo ":eumaps:assembleDebug" ;;
    eusafe)     echo ":eusafe:assembleFast" ;;   # never debuggable, whatever --debug says (the top of this script)
    eubrowser)  ;;   # not a Gradle module — see the end of this script
    eumail)     ;;   # nor this one (eumail/CLAUDE.md)
    euoffice)   ;;   # nor this one (euoffice/CLAUDE.md)
    eutube)     ;;   # nor this one (eutube/CLAUDE.md)
    eukeyboard) ;;   # nor this one (eukeyboard/CLAUDE.md)
    *)          echo ":$1:assembleDebug" ;;
  esac
}
apk_of() {
  case "$1" in
    eumeter)    echo "app/build/outputs/apk/$APP_VARIANT/app-$APP_VARIANT.apk" ;;
    eumaps)     echo "eumaps/android/build/outputs/apk/debug/eumaps-debug.apk" ;;
    eusafe)     echo "eusafe/build/outputs/apk/fast/eusafe-fast.apk" ;;
    eubrowser)  echo "eubrowser/android/out/eubrowser.apk" ;;
    eumail)     echo "eumail/android/out/eumail.apk" ;;
    euoffice)   echo "euoffice/android/out/euoffice.apk" ;;
    eukeyboard) echo "eukeyboard/android/out/eukeyboard.apk" ;;
    # eutube (Jim, 2026-12-07): its build makes one APK per kind of processor; the phone's own kind goes on,
    # else the one that fits every kind. The same APK is the TV's; this script installs to the phone it found.
    eutube)     abi=$("$ADB" -s "$TARGET" shell getprop ro.product.cpu.abi 2>/dev/null | tr -d '\r')
                if [ -n "$abi" ] && [ -f "eutube/android/out/eutube-$abi.apk" ]; then echo "eutube/android/out/eutube-$abi.apk"
                else echo "eutube/android/out/eutube-universal.apk"; fi ;;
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
  for app in "${APPS[@]}"; do eu_result "$app" no "adb sees no phone"; done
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
  # ONE build for all of them, but one app failing no longer stops the rest, a hung build is ended, and no
  # failure ends this script: each app's fate is read from the build's output below. Nothing is left in memory
  # after (no daemon, the compiler inside the build: 2026-12-01, idle daemons held 3.5 GB).
  eu_gradle "${TASKS[@]}" || echo "The build did not finish for every app; installing the ones it did finish."
fi

# THE FAMILY'S WAY of signing (scripts/release/family-sign.sh), when this checkout has the keys for it
FAMILY_SIGN=0
[ -f keystore.properties ] && [ -f ~/.android/debug.keystore ] && [ -f scripts/release/eu-signing.lineage ] && FAMILY_SIGN=1
[ "$FAMILY_SIGN" = 1 ] || echo "No keystore.properties here: the apps go on as built, signed with the debug key only."
SIGNED_DIR="$HOME/.cache/eu-build-tmp/family-signed"
FROM=""; git diff --quiet HEAD 2>/dev/null && FROM=$(git rev-parse HEAD)   # (a build with changes not committed is no commit's)
FROM_PKGS=()
has_installer() { "$ADB" -s "$TARGET" shell pm path com.eumeter.euinstaller >/dev/null 2>&1; }

# WHAT THE BUILT FILE SAYS, READ BEFORE IT GOES ON (2026-12-24): an app with a written list of permissions
# (<app>/permissions.allow; every app since 2026-12-26, docs/PERMISSIONS.md) is not installed if its APK lists one outside it, one with a written list of what
# other apps may reach (<app>/exported.allow; eusafe) not if its APK leaves more open, and eusafe not if its APK is a
# debuggable build. Says why in the report and returns 1; never ends the script.
judged() { # judged <app> <apk>
  local out dir="$1"
  [ "$1" = eumeter ] && dir=app   # (eumeter's module is app/: its list is app/permissions.allow)
  if [ -f "$dir/permissions.allow" ]; then
    if ! out=$(python3 -I scripts/release/check-apk-permissions.py "$2" "$dir/permissions.allow" 2>&1); then
      echo "$out" >&2
      eu_result "$1" no "its built file is not what $dir/permissions.allow allows: $(echo "$out" | grep -v '^(' | head -1 | cut -c1-160)"; return 1
    fi
  fi
  if [ -f "$1/exported.allow" ]; then
    if ! out=$(python3 -I scripts/release/check-apk-permissions.py --exported "$2" "$1/exported.allow" 2>&1); then
      echo "$out" >&2
      eu_result "$1" no "its built file leaves open what $1/exported.allow does not allow: $(echo "$out" | grep -v '^(' | head -1 | cut -c1-160)"; return 1
    fi
  fi
  if [ "$1" = eusafe ]; then
    if ! out=$(python3 -I scripts/release/check-apk-permissions.py --not-debuggable "$2" 2>&1); then
      echo "$out" >&2
      eu_result "$1" no "its built file is a debug build, which eusafe never goes on as: $(echo "$out" | head -1 | cut -c1-140)"; return 1
    fi
  fi
  return 0
}

# Installs one APK and PROVES it: the phone must afterwards hold a file of the APK's exact size. Says why not.
install_to() { # install_to <app> <apk> <package>
  local out mine theirs path apk="$2" by=()
  if [ "$FAMILY_SIGN" = 1 ]; then
    mkdir -p "$SIGNED_DIR"; apk="$SIGNED_DIR/$(basename "$2")"
    if ! out=$(scripts/release/family-sign.sh "$2" "$apk" 2>&1); then
      eu_result "$1" no "it could not be signed the family's way: $(echo "$out" | tail -1 | cut -c1-140)"; return 1
    fi
  fi
  has_installer && by=(-i com.eumeter.euinstaller)
  set -- "$1" "$apk" "$3"
  if ! out=$("$ADB" -s "$TARGET" install -r "${by[@]}" "$2" 2>&1); then
    echo "$out" >&2
    case "$out" in
      *INSTALL_FAILED_UPDATE_INCOMPATIBLE*|*signatures*)
        if [ "$FAMILY_SIGN" = 1 ]; then eu_result "$1" no "signed with a different key than the one on the phone. Uninstall first: $ADB -s $TARGET uninstall $3"
        else eu_result "$1" no "the phone's copy carries the family's key and this checkout has no keystore.properties to sign with it"; fi ;;
      *INSTALL_FAILED_VERSION_DOWNGRADE*)
        eu_result "$1" no "the phone holds a newer build than this checkout makes (a higher version number: gradle/eu-version.properties). Update the checkout, or take the phone's off first: $ADB -s $TARGET uninstall $3" ;;
      *INSTALL_FAILED_INSUFFICIENT_STORAGE*)
        eu_result "$1" no "not enough space on the phone" ;;
      *) eu_result "$1" no "the phone refused it: $(echo "$out" | tail -1 | cut -c1-140)" ;;
    esac
    return 1
  fi
  mine=$(stat -c %s "$2")
  path=$("$ADB" -s "$TARGET" shell pm path "$3" 2>/dev/null | head -1 | tr -d '\r' | sed 's/^package://')
  theirs=$("$ADB" -s "$TARGET" shell stat -c %s "$path" 2>/dev/null | tr -d '\r')
  if [ "$mine" != "$theirs" ]; then
    eu_result "$1" no "adb said Success but the phone holds a different file (${theirs:-none} bytes, this build is $mine)"
    return 1
  fi
  FROM_PKGS+=("$3")
  eu_result "$1" ok "installed, checked on the phone (the build of $(date -r "$2" '+%d %b %H:%M'))"
}

# eubrowser, eumail, euoffice, eutube and eukeyboard are NOT Gradle modules of this repo (their CLAUDE.md): each is built by
# <app>/android/build.sh, which takes from minutes to hours, so they are never rebuilt here. This installs the
# app that script last built and says how old that build is; with no build yet the report says so.
for app in "${APPS[@]}"; do
  apk=$(apk_of "$app"); task=$(task_of "$app")
  if [ -z "$task" ]; then
    if [ ! -f "$apk" ]; then eu_result "$app" no "no build yet. Run $app/android/build.sh, then this again"; continue; fi
  else
    case "$(eu_task_state "$task")" in
      ok) ;;
      *)  eu_result "$app" no "$(eu_build_why "${task%:*}")"; continue ;;
    esac
    if [ ! -f "$apk" ]; then eu_result "$app" no "its build finished but made no APK at $apk"; continue; fi
  fi
  judged "$app" "$apk" || continue
  install_to "$app" "$apk" "$(pkg_of "$app")" || continue
  [ -z "$task" ] && eu_result "$app" ok "${EU_REPORT_TEXT[$app]}; rebuild with $app/android/build.sh"
  # Compile eumeter NOW from its profile: left alone, Android does that only
  # when the phone is idle and charging, and until then the fast build runs JIT.
  if [ "$app" = eumeter ] && [ "$APP_VARIANT" = fast ]; then
    "$ADB" -s "$TARGET" shell cmd package compile -m speed-profile com.eumeter.app >/dev/null 2>&1 \
      && echo "eumeter compiled (speed-profile)" || echo "eumeter compile skipped — it will happen when the phone is idle"
  fi
done
rm -rf "$SIGNED_DIR"
# euinstaller is told which source these came from, so it offers no public build of the same source over them.
# Only the shell can tell it (its receiver asks for DUMP, which no app holds).
if [ -n "$FROM" ] && [ "${#FROM_PKGS[@]}" -gt 0 ] && has_installer; then
  pk=$(IFS=,; echo "${FROM_PKGS[*]}")
  "$ADB" -s "$TARGET" shell am broadcast -n com.eumeter.euinstaller/.BuiltFrom --es commit "$FROM" --es packages "$pk" >/dev/null 2>&1 \
    || echo "(euinstaller could not be told which source these came from: it may offer the public build of the same source)"
fi
# The report (scripts/eu-build-report.sh) is printed as the script ends: one line per app, and in capitals if
# any app is NOT on the phone.
