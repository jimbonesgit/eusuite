#!/usr/bin/env bash
# eumail: checks the phone translator's plain parts on this computer (no phone, no Android, no Gradle run):
#   layer/kotlin/EumailTranslateCore.kt  choosing Mozilla's records, the steps through English, when a mail is
#                                        left alone, the once-a-day rule, the size + SHA-256 check, the source
#   layer/kotlin/EumailZstd.kt           the unpacker, against the `zstd` program's own output
#   layer/assets/eumail-translate/*.js   their syntax (node --check); worker.js's messages against a stand-in for
#                                        Mozilla's translator (worker_selftest.js)
# Its servers are stand-ins on 127.0.0.1. NOTHING is asked of Mozilla or any other outside server, and so
# no real translation is run here.
#
# Needs: a JDK (JAVA_HOME, else ~/.gradle/jdks), the Kotlin compiler Gradle already fetched for Thunderbird's
# build (~/.gradle/caches; nothing is downloaded), `zstd`, and `node` for the syntax check.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
LAYER="$HERE/../layer"
CACHE="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1"
JAVA="${JAVA_HOME:-$(ls -d "$HOME"/.gradle/jdks/*21*/ 2>/dev/null | head -1)}"; JAVA="${JAVA%/}/bin/java"
[ -x "$JAVA" ] || JAVA="$(command -v java)"
command -v zstd >/dev/null || { echo "needs the zstd program (the unpacker is checked against it)" >&2; exit 1; }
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
# when another app's message is translated unasked: the very line of EumailTranslateLine.ask (an Android file), with stand-ins for what it reads
READY="$(sed -n '/internal fun ask(/,/^    }/s/^ *val ready = //p' "$LAYER/kotlin/EumailTranslateLine.kt")"
[ -n "$READY" ] || { echo "EumailTranslateLine.ask no longer says when it is ready" >&2; exit 1; }
cat > "$OUT/AskReady.kt" <<EOF
import $(sed -n 's/^package //p' "$LAYER/kotlin/EumailTranslateCore.kt").EumailTranslateCore
class AskFound(val plan: Any?, val toFetch: Long)
fun askReady(found: AskFound, mode: String, onMobile: Boolean): Boolean {
    val app = Unit
    fun metered(a: Unit) = onMobile
    return $READY
}
EOF
"$JAVA" -Xmx700m -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -nowarn -cp "$STDLIB" -d "$OUT" \
  "$LAYER/kotlin/EumailTranslateCore.kt" "$LAYER/kotlin/EumailZstd.kt" "$HERE/TranslateTest.kt" "$OUT/AskReady.kt"
"$JAVA" -Xmx700m -Djava.io.tmpdir="$OUT" -cp "$OUT:$STDLIB" TranslateTestKt
if command -v node >/dev/null; then
  for f in "$LAYER"/assets/eumail-translate/*.js; do node --check "$f" && echo "  ok    syntax: $(basename "$f")"; done
  node "$HERE/worker_selftest.js" "$LAYER/assets/eumail-translate/worker.js"
  node "$HERE/gemm_test.js"
fi
