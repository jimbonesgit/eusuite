#!/usr/bin/env bash
# eubrowser: checks the phone's tide on this computer (no phone, no Android, no Gradle run, nothing fetched):
#  - layer/tide/EubrowserTide.kt (the Compose screens) answers exactly as the family's recipe, eu-look's EuTide.kt, at
#    every hour and step; on Firefox's own palette (read from the tree beside the repo by tide_palette.py, which also
#    fails if Firefox's Compose and View palettes drift apart) only the grounds move, midday lighter than night, text
#    kept at 4.5 : 1 (TideTest.kt);
#  - layer/tide/eubrowser_tide_styles.xml + EubrowserTideStyles.kt (the View screens' overlays) are what EuTide itself
#    makes from that palette today (TideGen.kt). With --write, (re)writes them instead of failing.
#
# Needs: a JDK (JAVA_HOME, else ~/.gradle/jdks), the Kotlin compiler and kotlinx-coroutines already in Gradle's cache
# (any family build fetched them), and Firefox's source beside the repo (../eubrowser-firefox/src).
# Compiles with eumail's plain-Kotlin stand-ins for the few Compose names the recipe uses (eumail/android/tests/TideStubs*.kt).
set -euo pipefail
WRITE=0; [ "${1:-}" = "--write" ] && WRITE=1
HERE="$(cd "$(dirname "$0")" && pwd)"
ANDROID="$(cd "$HERE/.." && pwd)"
REPO="$(cd "$ANDROID/../.." && pwd)"
LAYER="$ANDROID/layer"
STUBS="$REPO/eumail/android/tests"
SRC="${EUBROWSER_FIREFOX:-$(cd "$REPO/.." && pwd)/eubrowser-firefox}/src"
[ -d "$SRC/mobile/android/fenix" ] || { echo "no Firefox source at $SRC (eubrowser/CLAUDE.md)" >&2; exit 1; }
CACHE="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1"
JAVA="${JAVA_HOME:-$(ls -d "$HOME"/.gradle/jdks/*21*/ 2>/dev/null | head -1)}"; JAVA="${JAVA%/}/bin/java"
[ -x "$JAVA" ] || JAVA="$(command -v java)"
jar() { ls "$CACHE/$1/$2"/${3:-*}/*/"$2"-*.jar 2>/dev/null | grep -v -e '-sources' -e '-javadoc' | sort -V | tail -1; }
KV="$(ls "$CACHE/org.jetbrains.kotlin/kotlin-compiler-embeddable" | sort -V | tail -1)"
pick() { ls "$CACHE/$1/$2/$3"/*/"$2-$3.jar" 2>/dev/null | head -1; }
CP="$(pick org.jetbrains.kotlin kotlin-compiler-embeddable "$KV")"
STDLIB="$(pick org.jetbrains.kotlin kotlin-stdlib "$KV")"
for j in "$STDLIB" "$(pick org.jetbrains.kotlin kotlin-script-runtime "$KV")" "$(pick org.jetbrains.kotlin kotlin-daemon-embeddable "$KV")" \
         "$(jar org.jetbrains.kotlin kotlin-reflect)" "$(jar org.jetbrains.kotlinx kotlinx-coroutines-core-jvm)" \
         "$(jar org.jetbrains.intellij.deps trove4j)" "$(jar org.jetbrains annotations)"; do
  [ -n "$j" ] && CP="$CP:$j"
done
[ -n "$STDLIB" ] || { echo "no Kotlin compiler in Gradle's cache ($CACHE)" >&2; exit 1; }
CO="$(jar org.jetbrains.kotlinx kotlinx-coroutines-core-jvm)"
[ -n "$CO" ] || { echo "kotlinx-coroutines not in Gradle's cache" >&2; exit 1; }
LIBS="$STDLIB:$CO"
OUT="$(mktemp -d)"; trap 'rm -rf "$OUT"' EXIT

python3 -I "$HERE/tide_palette.py" "$SRC" > "$OUT/palette.txt"

"$JAVA" -Xmx900m -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -nowarn -cp "$LIBS" -d "$OUT/c" \
  "$STUBS/TideStubs.kt" "$STUBS/TideStubsRuntime.kt" "$STUBS/TideStubsMaterial.kt" \
  "$REPO/eu-look/kotlin/com/eumeter/look/EuTide.kt" "$LAYER/tide/EubrowserTide.kt" "$HERE/TideGen.kt" "$HERE/TideTest.kt"

"$JAVA" -Xmx300m -cp "$OUT/c:$LIBS" TideTestKt "$OUT/palette.txt"
"$JAVA" -Xmx300m -cp "$OUT/c:$LIBS" TideGenKt "$OUT/palette.txt" "$OUT/eubrowser_tide_styles.xml" "$OUT/EubrowserTideStyles.kt"
if [ "$WRITE" = 1 ]; then
  cp "$OUT/eubrowser_tide_styles.xml" "$OUT/EubrowserTideStyles.kt" "$LAYER/tide/"
  echo "tide overlays written to $LAYER/tide/"
else
  for f in eubrowser_tide_styles.xml EubrowserTideStyles.kt; do
    cmp -s "$OUT/$f" "$LAYER/tide/$f" || { echo "FAIL: layer/tide/$f is not what EuTide makes today: run tests/tide_test.sh --write" >&2; exit 1; }
  done
  echo "tide overlays: as EuTide makes them"
fi
