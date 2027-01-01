#!/usr/bin/env bash
# eubrowser: one empty tab at most, always the last, on Firefox's own tab store with its Undo. Runs the classes the
# last phone build left (obj/gradle/build); no phone, no Gradle run.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
FX="${EUBROWSER_FIREFOX:-$(cd "$HERE/../../../.." && pwd)/eubrowser-firefox}"
B="$FX/obj/gradle/build/mobile/android"; K="intermediates/built_in_kotlinc/release/compileReleaseKotlin/classes"
[ -d "$B/fenix/app/$K/org/mozilla/fenix/home/eubrowser" ] || { echo "no phone build in $FX/obj: build eubrowser once first" >&2; exit 1; }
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
LIB="$STDLIB:$(jar org.jetbrains.kotlinx kotlinx-coroutines-core-jvm):$(jar org.json json)"
for d in "$B"/android-components/components/*/*/"$K"; do LIB="$LIB:$d"; done
mkdir "$OUT/layer"; cp -r --parents -t "$OUT/layer" "$B/fenix/app/$K/org/mozilla/fenix/home/eubrowser"
LIB="$LIB:$OUT/layer$B/fenix/app/$K:$(ls -d "$FX"/mozbuild/android-sdk-linux/platforms/*/android.jar | sort -V | tail -1)"
awk -v d="$OUT" '/^\/\/\/\/ /{f=d "/" $2 ".kt"; next} f{print > f}' "$HERE/OneEmptyTabStoreTest.kt"
"$JAVA" -Xmx900m -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -nowarn -Xskip-metadata-version-check -jvm-target 17 -cp "$LIB" -d "$OUT" "$OUT"/*.kt
"$JAVA" -Xmx700m -cp "$OUT:$LIB" TestKt
