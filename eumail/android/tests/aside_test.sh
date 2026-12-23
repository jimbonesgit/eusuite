#!/usr/bin/env bash
# eumail: checks the plain part of "spam is not unread mail" and of the accounts' colours on this computer (no phone,
# no Android, no Gradle run): layer/kotlin/EumailAsideCore.kt (which folders are put aside; the words are compared
# with the computer's, desktop/layer/ui/EumailHomeRules.sys.mjs) and EumailAccountColours.kt (far from amber, readable
# on both grounds, what an install that already has accounts keeps). docs/EUMAIL.md §24. NOTHING is asked of any server.
#
# Needs: a JDK (JAVA_HOME, else ~/.gradle/jdks) and the Kotlin compiler Gradle already fetched for Thunderbird's
# build (~/.gradle/caches; nothing is downloaded).
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
LAYER="$HERE/../layer"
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
[ -n "$STDLIB" ] || { echo "no Kotlin compiler in Gradle's cache ($CACHE); build eumail once first" >&2; exit 1; }
OUT="$(mktemp -d)"; trap 'rm -rf "$OUT"' EXIT
"$JAVA" -Xmx700m -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -nowarn -cp "$STDLIB" -d "$OUT" \
  "$LAYER/kotlin/EumailAsideCore.kt" "$LAYER/kotlin/EumailAccountColours.kt" "$HERE/AsideTest.kt"
"$JAVA" -Xmx300m -cp "$OUT:$STDLIB" AsideTestKt "$HERE/../../desktop/layer/ui/EumailHomeRules.sys.mjs"
