#!/usr/bin/env bash
# Builds eutube for Android: SmartTube at the pinned commit + eutube's layer
# (apply.py), with SmartTube's own Gradle wrapper. SmartTube's F-Droid flavour
# (no updater, no crash reporting).
#
#   build.sh            lay the layer, run the phone interface's JVM tests, build
#                       → eutube/android/out/eutube-*.apk: a debug build, signed with
#                       Android's standard debug key
#   build.sh --release  the same as a release build (not debuggable), signed with the
#                       family's release key (keystore.properties): what a public
#                       release and euinstaller carry, on the phone and on a TV
#   Either ends by asking the built file whether it would keep, put on over the last release, everything
#   that one holds (tests/update_keeps.py against keeps.list), and fails if not.
#   EUTUBE_TESTS_ONLY=1 build.sh
#                    lay the layer and run the JVM tests only (this compiles the whole
#                    phone interface); no APK is built and out/ is left as it is
#
# ONE BUILD AT A TIME ON THIS MACHINE (scripts/gb): this script takes the
# machine-wide lock itself and waits its turn, however long another session's
# build takes. Never run Gradle in the SmartTube tree by hand outside it. It
# does so through scripts/eu-run, which also ends anything left running.
# Nothing stays in memory afterwards: no Gradle daemon, two workers.
#
# Needs SmartTube's tree beside this repo (eutube/fetch.sh), JDK 17 and the
# Android SDK. It installs nothing on any device.
set -euo pipefail
RELEASE=0
for a in "$@"; do case "$a" in --release) RELEASE=1 ;; *) echo "what is $a?" >&2; exit 2 ;; esac; done
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"
[ -n "${EU_JOB:-}" ] || exec nice -n 10 "$REPO/scripts/eu-run" --heavy --mem "${EU_JOB_MEM:-8G}" --hours 3 eutube -- "$HERE/build.sh" "$@"
SRC="${EUTUBE_SMARTTUBE:-$(cd "$REPO/.." && pwd)/eutube-smarttube}"
[ -x "$SRC/gradlew" ] || { echo "no SmartTube source at $SRC: run eutube/fetch.sh (eutube/CLAUDE.md)" >&2; exit 1; }
# SmartTube builds with Gradle 7.5 + Android Gradle Plugin 7.4.2: JDK 17 (their CI's), not newer.
JDK="${EUTUBE_JDK:-$HOME/.gradle/jdks/eclipse_adoptium-17-amd64-linux.2}"
[ -x "$JDK/bin/java" ] || { echo "no JDK 17 at $JDK (set EUTUBE_JDK)" >&2; exit 1; }
export JAVA_HOME="$JDK"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
[ -d "$ANDROID_HOME" ] || { echo "no Android SDK at $ANDROID_HOME" >&2; exit 1; }

python3 "$HERE/apply.py" "$SRC"

# The phone interface's rules are tested on the JVM with fakes (no device, no network) before the
# app is assembled; a failing test stops the build. EUTUBE_PHONE=0 builds the TV app alone.
KIND=debug; TASKS=":smarttubetv:assembleStfdroidDebug"
[ "$RELEASE" = 0 ] || { KIND=release; TASKS=":smarttubetv:assembleStfdroidRelease -x lintVitalStfdroidRelease"; }
[ "${EUTUBE_PHONE:-1}" = 0 ] || TASKS=":eutubephone:testStfdroidDebugUnitTest $TASKS"

[ -z "${EUTUBE_TESTS_ONLY:-}" ] || TASKS=":eutubephone:testStfdroidDebugUnitTest"

cd "$SRC"
./gradlew --no-daemon --max-workers="${EU_GB_WORKERS:-2}" \
  -Dorg.gradle.java.home="$JDK" -Pkotlin.compiler.execution.strategy=in-process \
  $TASKS

[ -z "${EUTUBE_TESTS_ONLY:-}" ] || { echo "tests passed; no APK built (EUTUBE_TESTS_ONLY)"; exit 0; }

APK_DIR="$SRC/smarttubetv/build/outputs/apk/stfdroid/$KIND"
ls "$APK_DIR"/eutube_*_universal.apk >/dev/null 2>&1 || { echo "no apk under $APK_DIR:" >&2; ls "$APK_DIR" >&2 || true; exit 1; }
mkdir -p "$HERE/out"
rm -f "$HERE/out"/eutube*.apk
if [ "$RELEASE" = 1 ]; then
  prop() { sed -n "s/^$1=//p" "$REPO/keystore.properties" | tail -1; }
  STORE="$(prop storeFile)"; case "$STORE" in /*) ;; *) STORE="$REPO/$STORE" ;; esac
  [ -f "$STORE" ] || { echo "no release key at $STORE (keystore.properties)" >&2; exit 1; }
  KS_PASS="$(prop storePassword)"; KEY_PASS="$(prop keyPassword)"; export KS_PASS KEY_PASS
  BT="$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)"
fi
for f in "$APK_DIR"/eutube_*.apk; do
  arch="${f##*_}"; arch="${arch%.apk}"
  if [ "$RELEASE" = 1 ]; then
    "$BT/zipalign" -f -p 4 "$f" "$HERE/out/.aligned.apk"
    "$BT/apksigner" sign --ks "$STORE" --ks-key-alias "$(prop keyAlias)" --ks-pass env:KS_PASS --key-pass env:KEY_PASS \
      --out "$HERE/out/eutube-$arch.apk" "$HERE/out/.aligned.apk"
    rm -f "$HERE/out/.aligned.apk" "$HERE/out"/*.idsig
    "$BT/apksigner" verify "$HERE/out/eutube-$arch.apk"
  else cp "$f" "$HERE/out/eutube-$arch.apk"; fi
done
echo "built:"; ls -l "$HERE/out"/eutube-*.apk
# WOULD IT KEEP WHAT THE LAST ONE LEARNT? (Jim, 2026-12-27; docs/EUTUBE.md, "What an update must keep".) Read from
# the built file against android/keeps.list, the layer and, where this computer has one, the last release's file:
# the same id, a key the installed one leads to, a number that is not lower, every store still under its name.
if [ "${EUTUBE_PHONE:-1}" = 0 ]; then echo "(built without the phone interface: not a build to put on over an earlier eutube, and not judged as one)"; exit 0; fi
python3 -I "$HERE/tests/update_keeps.py" "$HERE/out/eutube-universal.apk" \
  || { echo "NOT TO BE PUT ON OVER AN EARLIER eutube: see the lines above (eutube/android/tests/update_keeps.py)." >&2; exit 1; }
