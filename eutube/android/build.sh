#!/usr/bin/env bash
# Builds eutube for Android: SmartTube at the pinned commit + eutube's layer
# (apply.py), with SmartTube's own Gradle wrapper. A DEBUG build of
# SmartTube's F-Droid flavour (no updater, no crash reporting), signed with
# Android's standard debug key, the key the rest of the family's debug builds
# carry.
#
#   build.sh         lay the layer, run the phone interface's JVM tests, build
#                    → eutube/android/out/eutube-*.apk
#   EUTUBE_TESTS_ONLY=1 build.sh
#                    lay the layer and run the JVM tests only (this compiles the whole
#                    phone interface); no APK is built and out/ is left as it is
#
# ONE BUILD AT A TIME ON THIS MACHINE (scripts/gb): this script takes the
# machine-wide lock itself and waits its turn, however long another session's
# build takes. Never run Gradle in the SmartTube tree by hand outside it. If
# the caller already holds the lock (flock … build.sh), say so with
# EU_BUILD_LOCK_HELD=1 or the two would wait on each other for ever.
# Nothing stays in memory afterwards: no Gradle daemon, two workers.
#
# Needs SmartTube's tree beside this repo (eutube/fetch.sh), JDK 17 and the
# Android SDK. It installs nothing on any device.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
if [ -z "${EU_BUILD_LOCK_HELD:-}" ]; then
  EU_BUILD_LOCK_HELD=1 exec nice -n 10 flock "${EU_BUILD_LOCK:-/tmp/eu-build.lock}" "$0" "$@"
fi
REPO="$(cd "$HERE/../.." && pwd)"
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
TASKS=":smarttubetv:assembleStfdroidDebug"
[ "${EUTUBE_PHONE:-1}" = 0 ] || TASKS=":eutubephone:testStfdroidDebugUnitTest $TASKS"

[ -z "${EUTUBE_TESTS_ONLY:-}" ] || TASKS=":eutubephone:testStfdroidDebugUnitTest"

cd "$SRC"
./gradlew --no-daemon --max-workers="${EU_GB_WORKERS:-2}" \
  -Dorg.gradle.java.home="$JDK" -Pkotlin.compiler.execution.strategy=in-process \
  $TASKS

[ -z "${EUTUBE_TESTS_ONLY:-}" ] || { echo "tests passed; no APK built (EUTUBE_TESTS_ONLY)"; exit 0; }

APK_DIR="$SRC/smarttubetv/build/outputs/apk/stfdroid/debug"
ls "$APK_DIR"/eutube_*_universal.apk >/dev/null 2>&1 || { echo "no apk under $APK_DIR:" >&2; ls "$APK_DIR" >&2 || true; exit 1; }
mkdir -p "$HERE/out"
rm -f "$HERE/out"/eutube*.apk
for f in "$APK_DIR"/eutube_*.apk; do
  arch="${f##*_}"; arch="${arch%.apk}"
  cp "$f" "$HERE/out/eutube-$arch.apk"
done
echo "built:"; ls -l "$HERE/out"/eutube-*.apk
