#!/usr/bin/env bash
# eubrowser: the swipes on the bar work on a new tab as on a page. Compiles Firefox's own two handlers, as
# apply.py left it in the Firefox tree, against stand-ins: no phone, no Android, no Gradle run.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
FX="${EUBROWSER_FIREFOX:-$(cd "$HERE/../../../.." && pwd)/eubrowser-firefox}"
GESTURES="$FX/src/mobile/android/fenix/app/src/main/java/org/mozilla/fenix/components/toolbar/gestures"
grep -q "addEmptyTab" "$GESTURES/ToolbarHorizontalGesturesHandler.kt" || { echo "the layer is not laid: run android/apply.py on $FX/src first" >&2; exit 1; }
CACHE="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1"
JAVA="${JAVA_HOME:-$(ls -d "$HOME"/.gradle/jdks/*21*/ 2>/dev/null | head -1)}"; JAVA="${JAVA%/}/bin/java"
[ -x "$JAVA" ] || JAVA="$(command -v java)"
jar() { # the newest cached jar of group $1, module $2
  ls "$CACHE/$1/$2"/*/*/"$2"-*.jar 2>/dev/null | grep -v -e '-sources' -e '-javadoc' | sort -V | tail -1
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
[ -n "$STDLIB" ] || { echo "no Kotlin compiler in Gradle's cache ($CACHE); build eubrowser once first" >&2; exit 1; }
OUT="$(mktemp -d)"; trap 'rm -rf "$OUT"' EXIT
awk -v d="$OUT" '/^\/\/\/\/ /{f=d "/" $2 ".kt"; next} f{print > f}' "$HERE/NewTabSwipeTest.kt"
"$JAVA" -Xmx700m -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -nowarn -cp "$STDLIB" -d "$OUT" \
  "$GESTURES/ToolbarHorizontalGesturesHandler.kt" "$GESTURES/ToolbarVerticalGesturesHandler.kt" "$HERE/../layer/home/EubrowserOneEmptyTab.kt" "$OUT"/*.kt
"$JAVA" -Xmx700m -cp "$OUT:$STDLIB" TestKt
