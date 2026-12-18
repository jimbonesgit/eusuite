#!/usr/bin/env bash
# eumail: checks the phone's tide on this computer (no phone, no Android, no Gradle run, nothing fetched):
#  - layer/tide/EumailTide.kt (the Compose screens) answers exactly as the family's recipe, eu-look's EuTide.kt, at
#    every hour and step; on Thunderbird's own ThemeColors.kt (as in the tree beside the repo) only the grounds move,
#    midday lighter than night, text kept at 4.5 : 1 (TideTest.kt);
#  - layer/tide/eumail_tide_styles.xml + EumailTideStyles.kt (the older screens' overlays) are what EuTide itself
#    makes from apply.py's palette today (TideGen.kt). With --write, (re)writes them instead of failing.
#
# Needs: a JDK (JAVA_HOME, else ~/.gradle/jdks), the Kotlin compiler and kotlinx-datetime Gradle already fetched for
# Thunderbird's build (~/.gradle/caches), and Thunderbird's source beside the repo (eumail/fetch.sh).
set -euo pipefail
WRITE=0; [ "${1:-}" = "--write" ] && WRITE=1
HERE="$(cd "$(dirname "$0")" && pwd)"
ANDROID="$(cd "$HERE/.." && pwd)"
REPO="$(cd "$ANDROID/../.." && pwd)"
LAYER="$ANDROID/layer"
SRC="${EUMAIL_THUNDERBIRD:-$(cd "$REPO/.." && pwd)/eumail-thunderbird}/src"
THEME="$SRC/components/ui/bolt/src/commonMain/kotlin/net/thunderbird/components/ui/bolt/theme"
[ -f "$THEME/ThemeColorScheme.kt" ] || { echo "no Thunderbird source at $SRC (eumail/fetch.sh)" >&2; exit 1; }
CACHE="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1"
JAVA="${JAVA_HOME:-$(ls -d "$HOME"/.gradle/jdks/*21*/ 2>/dev/null | head -1)}"; JAVA="${JAVA%/}/bin/java"
[ -x "$JAVA" ] || JAVA="$(command -v java)"
jar() { # the newest cached jar of group $1, module $2 (version $3 when given)
  ls "$CACHE/$1/$2"/${3:-*}/*/"$2"-*.jar 2>/dev/null | grep -v -e '-sources' -e '-javadoc' | sort -V | tail -1
}
KV="$(ls "$CACHE/org.jetbrains.kotlin/kotlin-compiler-embeddable" | sort -V | tail -1)"
pick() { ls "$CACHE/$1/$2/$3"/*/"$2-$3.jar" 2>/dev/null | head -1; }
CP="$(pick org.jetbrains.kotlin kotlin-compiler-embeddable "$KV")"
STDLIB="$(pick org.jetbrains.kotlin kotlin-stdlib "$KV")"
for j in "$STDLIB" "$(pick org.jetbrains.kotlin kotlin-script-runtime "$KV")" "$(pick org.jetbrains.kotlin kotlin-daemon-embeddable "$KV")" \
         "$(jar org.jetbrains.kotlin kotlin-reflect)" "$(jar org.jetbrains.kotlinx kotlinx-coroutines-core-jvm)" \
         "$(jar org.jetbrains.intellij.deps trove4j)" "$(jar org.jetbrains annotations)"; do
  [ -n "$j" ] && CP="$CP:$j"
done
[ -n "$STDLIB" ] || { echo "no Kotlin compiler in Gradle's cache ($CACHE); build eumail once first" >&2; exit 1; }
DT="$(jar org.jetbrains.kotlinx kotlinx-datetime-jvm 0.8.0)"
CO="$(jar org.jetbrains.kotlinx kotlinx-coroutines-core-jvm)"
[ -n "$DT" ] && [ -n "$CO" ] || { echo "kotlinx-datetime 0.8.0 / coroutines not in Gradle's cache; build eumail once first" >&2; exit 1; }
LIBS="$STDLIB:$DT:$CO"
OUT="$(mktemp -d)"; trap 'rm -rf "$OUT"' EXIT

# Thunderbird's ThemeColorScheme, the data class only (the rest of its file needs Compose itself)
{ echo "package net.thunderbird.components.ui.bolt.theme"; echo "import androidx.compose.ui.graphics.Color"
  sed -n '/^data class ThemeColorScheme(/,/^)/p' "$THEME/ThemeColorScheme.kt"; } > "$OUT/ThemeColorScheme.kt"
grep -q "^)" "$OUT/ThemeColorScheme.kt" || { echo "ThemeColorScheme's shape changed in $THEME; mend tide_test.sh" >&2; exit 1; }

# apply.py's palette (the family's colours), as lines "dark Surface #1C1815"
python3 -I - "$ANDROID" > "$OUT/palette.txt" <<'PY'
import sys; sys.path.insert(0, sys.argv[1]); import apply
for mode, p in (("dark", apply.DARK), ("light", apply.LIGHT)):
    for k, v in p.items(): print(mode, k, v)
PY

"$JAVA" -Xmx900m -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -nowarn -cp "$LIBS" -d "$OUT/c" \
  "$HERE/TideStubs.kt" "$HERE/TideStubsRuntime.kt" "$HERE/TideStubsMaterial.kt" "$OUT/ThemeColorScheme.kt" \
  "$THEME/thunderbird/ThemeColors.kt" "$REPO/eu-look/kotlin/com/eumeter/look/EuTide.kt" "$LAYER/tide/EumailTide.kt" \
  "$HERE/TideGen.kt" "$HERE/TideTest.kt"

"$JAVA" -Xmx300m -cp "$OUT/c:$LIBS" TideTestKt
"$JAVA" -Xmx300m -cp "$OUT/c:$LIBS" TideGenKt "$OUT/palette.txt" "$OUT/eumail_tide_styles.xml" "$OUT/EumailTideStyles.kt"
if [ "$WRITE" = 1 ]; then
  cp "$OUT/eumail_tide_styles.xml" "$OUT/EumailTideStyles.kt" "$LAYER/tide/"
  echo "tide overlays written to $LAYER/tide/"
else
  for f in eumail_tide_styles.xml EumailTideStyles.kt; do
    cmp -s "$OUT/$f" "$LAYER/tide/$f" || { echo "FAIL: layer/tide/$f is not what EuTide makes today: run tests/tide_test.sh --write" >&2; exit 1; }
  done
  echo "tide overlays: as EuTide makes them"
fi
