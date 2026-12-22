#!/usr/bin/env bash
# Builds eukeyboard for Android: HeliBoard at the pinned commit + eukeyboard's layer (apply.py), with HeliBoard's own
# Gradle wrapper. No library from outside the APK, no internet permission: both are checked on the built APK
# (tests/apk_test.py) and the build fails if either is not so.
#
#   build.sh            lay the layer, run the layer's JVM tests, build → eukeyboard/android/out/eukeyboard.apk:
#                       not debuggable, shrunk (HeliBoard's "nouserlib" kind), signed with Android's debug key
#   build.sh --release  the same, signed the family's one way (scripts/release/family-sign.sh: the release key,
#                       carrying the move from the debug key): what a public release and euinstaller carry
#                       It must hold the swipe model (eukeyboard/fetch.sh --model, once) and Mozc for Japanese
#                       (eukeyboard/fetch.sh --mozc, then mozc-build.sh), and stops without either. It carries
#                       Mozc for the two kinds of processor phones have; the other builds for the emulator's too
#   build.sh --debug    a debuggable build that is not shrunk (HeliBoard's "debugNoMinify"), debug key: for looking
#                       inside on an emulator. The same app id; never for typing on (it is slower)
#   EUKEYBOARD_TESTS_ONLY=1 build.sh
#                       lay the layer and run the JVM tests only; no APK is built and out/ is left as it is
#
# ONE BUILD AT A TIME ON THIS MACHINE (scripts/gb): this script takes the machine-wide lock itself, through
# scripts/eu-run, which also ends anything left running. Never run Gradle in the HeliBoard tree by hand.
# Needs HeliBoard's tree and the swipe engine's beside this repo (eukeyboard/fetch.sh), a JDK 17 or newer and the
# Android SDK with an NDK. It installs nothing on any device.
set -euo pipefail
KIND=nouserlib; RELEASE=0
for a in "$@"; do case "$a" in
  --release) RELEASE=1 ;;
  --debug) KIND=debugNoMinify ;;
  *) echo "what is $a? (build.sh [--release | --debug])" >&2; exit 2 ;;
esac; done
[ "$RELEASE" = 0 ] || [ "$KIND" = nouserlib ] || { echo "--release and --debug do not go together" >&2; exit 2; }
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"
# EUKEYBOARD_PACK_ONLY=1: no build; align, sign and check the APK Gradle last made (seconds, so it takes no turn)
PACK="${EUKEYBOARD_PACK_ONLY:-}"
[ -n "${EU_JOB:-}" ] || [ -n "$PACK" ] || exec nice -n 10 "$REPO/scripts/eu-run" --heavy --mem "${EU_JOB_MEM:-8G}" --hours 3 eukeyboard -- "$HERE/build.sh" "$@"
SRC="${EUKEYBOARD_HELIBOARD:-$(cd "$REPO/.." && pwd)/eukeyboard-heliboard}"
[ -x "$SRC/gradlew" ] || { echo "no HeliBoard source at $SRC: run eukeyboard/fetch.sh (eukeyboard/CLAUDE.md)" >&2; exit 1; }
JDK="${EUKEYBOARD_JDK:-$HOME/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2}"
[ -x "$JDK/bin/java" ] || JDK="$HOME/.gradle/jdks/eclipse_adoptium-17-amd64-linux.2"
[ -x "$JDK/bin/java" ] || { echo "no JDK at $JDK (set EUKEYBOARD_JDK)" >&2; exit 1; }
# said before the build, not after it (tests/apk_test.py checks the built APK for the same)
[ "$RELEASE" = 0 ] || [ -n "$PACK" ] || [ -f "${EUKEYBOARD_SWIPE_MODEL:-$(cd "$REPO/.." && pwd)/eukeyboard-swipe-model}/swipe-model.bin" ] \
  || { echo "a release build needs the swipe model: run eukeyboard/fetch.sh --model once (docs/EUKEYBOARD.md §8)" >&2; exit 1; }
# the same for Japanese: a release carries Mozc, built beside the repo (apply.py checks it is the pinned commit)
MOZC="${EUKEYBOARD_MOZC_OUT:-$(cd "$REPO/.." && pwd)/eukeyboard-mozc-out}"
[ "$RELEASE" = 0 ] || [ -n "$PACK" ] || [ -f "$MOZC/PIN" ] \
  || { echo "a release build needs Mozc: run eukeyboard/fetch.sh --mozc, then eukeyboard/android/mozc-build.sh (docs/EUKEYBOARD.md §10)" >&2; exit 1; }
[ "$RELEASE" = 0 ] || export EUKEYBOARD_RELEASE=1
export JAVA_HOME="$JDK"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
[ -d "$ANDROID_HOME" ] || { echo "no Android SDK at $ANDROID_HOME" >&2; exit 1; }

if [ -z "$PACK" ]; then
python3 -I "$HERE/apply.py" "$SRC"

# The layer's rules (the words store, the family door's checks) are tested on the JVM, with made-up words, before the
# app is put together; a failing test stops the build.
K="${KIND^}"
cd "$SRC"; set -f
gradle() {
  # shellcheck disable=SC2086
  ./gradlew --no-daemon --no-configuration-cache --max-workers="${EU_GB_WORKERS:-2}" --console=plain \
    -Dorg.gradle.java.home="$JDK" -Dorg.gradle.jvmargs="-Xmx${EUKEYBOARD_HEAP:-3g} -Dfile.encoding=UTF-8" \
    -Pandroid.onlyEnableUnitTestForTheTestedBuildType=false -Pkotlin.compiler.execution.strategy=in-process "$@"
}
TASKS=":app:assemble$K"
[ "$KIND" != nouserlib ] || TASKS="$TASKS -x lintVital$K -x lintVitalAnalyze$K -x lintVitalReport$K"
if [ -z "${EUKEYBOARD_NO_TESTS:-}" ]; then
  # Which kinds HeliBoard's build gives unit tests to has changed with the Android plugin: the one that is there is
  # asked for by name, HeliBoard's own test kind first.
  HAVE=$(gradle -q :app:tasks --all 2>/dev/null | grep -oE '^test[A-Za-z]+UnitTest' | sort -u | tr '\n' ' ' || true)
  TEST=""; for t in testRunTestsUnitTest testDebugNoMinifyUnitTest testDebugUnitTest; do case " $HAVE " in *" $t "*) TEST=$t; break ;; esac; done
  [ -n "$TEST" ] || { echo "HeliBoard's build offers no unit test task (found: ${HAVE:-none}); our tests cannot run" >&2; exit 1; }
  gradle ":app:$TEST" --tests 'com.eumeter.eukeyboard.*'
  echo "eukeyboard's own tests passed ($TEST)"
fi
[ -n "${EUKEYBOARD_TESTS_ONLY:-}" ] || gradle $TASKS
set +f
fi
cd "$REPO"; set +f

[ -z "${EUKEYBOARD_TESTS_ONLY:-}" ] || { echo "tests passed; no APK built (EUKEYBOARD_TESTS_ONLY)"; exit 0; }

BUILT="$SRC/app/build/outputs/apk/$KIND/eukeyboard-$KIND.apk"
[ -f "$BUILT" ] || BUILT="$(ls "$SRC/app/build/outputs/apk/$KIND"/*.apk 2>/dev/null | head -1 || true)"
[ -n "$BUILT" ] && [ -f "$BUILT" ] || { echo "no apk under $SRC/app/build/outputs/apk/$KIND" >&2; exit 1; }
BT="$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)"
mkdir -p "$HERE/out"
TMP="$HERE/out/.eukeyboard-aligned.apk"; OUT="$HERE/out/eukeyboard.apk"
NEUTRAL="$HERE/out/.eukeyboard-neutral.apk"
trap 'rm -f "$TMP" "$NEUTRAL" "$HERE/out"/*.idsig' EXIT
# no path of this machine goes out inside the APK (scripts/release/neutral-apk.py; Jim, 2026-12-21), before
# aligning and signing, as eubrowser's build does
python3 -I "$REPO/scripts/release/neutral-apk.py" "$BUILT" "$NEUTRAL"
"$BT/zipalign" -f -p 4 "$NEUTRAL" "$TMP"
if [ "$RELEASE" = 1 ]; then
  "$REPO/scripts/release/family-sign.sh" "$TMP" "$OUT"
else
  "$BT/apksigner" sign --ks "${ANDROID_DEBUG_KEYSTORE:-$HOME/.android/debug.keystore}" --ks-key-alias androiddebugkey \
    --ks-pass pass:android --key-pass pass:android --out "$OUT" "$TMP"
fi
"$BT/apksigner" verify "$OUT" >/dev/null 2>&1   # (its warnings about unsigned META-INF notes are of no account)
# what must never ship, read from the APK itself
[ "$RELEASE" = 0 ] || export EUKEYBOARD_NEEDS_MODEL=1   # what goes out to people swipes with the model
[ "$RELEASE" = 0 ] || export EUKEYBOARD_NEEDS_MOZC=1    # and converts Japanese
python3 -I "$HERE/tests/apk_test.py" "$OUT"
echo "built: $OUT ($KIND$([ "$RELEASE" = 1 ] && echo ', family-signed'))"
