#!/usr/bin/env bash
# eumail: the phone's search of every account, timed on this computer against stand-in mail servers on 127.0.0.1 that answer
# as far away and as slowly as real ones (docs/EUMAIL.md §27). No phone, no Gradle run, nothing leaves the machine.
#   scripts/eu-run --mem 3G --hours 1 eumail_bench -- eumail/android/tests/search_bench.sh [round trip ms] [megabits a second]
#   … search_bench.sh bad [300] [1]   when things go wrong: a poor line, a slow server, a dead one, one that lets few in (§30)
# Compiles the layer's search with Thunderbird's own IMAP code out of the source beside the repo (EUMAIL_THUNDERBIRD: another
# place), which has the layer laid on it (apply.py) and was built once (its jars).
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; REPO="$(cd "$HERE/../../.." && pwd)"
SRC="${EUMAIL_THUNDERBIRD:-$(cd "$REPO/.." && pwd)/eumail-thunderbird}/src"; K="$HERE/../layer/kotlin"
CACHE="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1"
JAVA="$(find "$HOME"/.gradle/jdks/*21* -path '*bin/java' 2>/dev/null | head -1)"; [ -x "$JAVA" ] || JAVA="$(command -v java)"
jar() { ls "$CACHE/$1/$2"/*/*/"$2"-*.jar 2>/dev/null | grep -v -e '-sources' -e '-javadoc' | sort -V | tail -1; }
KV="$(ls "$CACHE/org.jetbrains.kotlin/kotlin-compiler-embeddable" | sort -V | tail -1)"
pick() { ls "$CACHE/$1/$2/$3"/*/"$2-$3.jar" 2>/dev/null | head -1; }
CP="$(pick org.jetbrains.kotlin kotlin-compiler-embeddable "$KV")"; STDLIB="$(pick org.jetbrains.kotlin kotlin-stdlib "$KV")"
for j in "$STDLIB" "$(pick org.jetbrains.kotlin kotlin-script-runtime "$KV")" "$(pick org.jetbrains.kotlin kotlin-daemon-embeddable "$KV")" "$(jar org.jetbrains.kotlin kotlin-reflect)" \
         "$(jar org.jetbrains.kotlinx kotlinx-coroutines-core-jvm)" "$(jar org.jetbrains.intellij.deps trove4j)" "$(jar org.jetbrains annotations)"; do [ -n "$j" ] && CP="$CP:$j"; done
IMAP="$SRC/mail/protocols/imap/build/libs/mail.protocols.imap.jar"; API="$SRC/backend/api/build/libs/backend.api.jar"; BACK="$SRC/backend/imap/build/libs/backend.imap.jar"
LIBS="$STDLIB:$IMAP:$API:$BACK"
for j in "$SRC"/mail/common/build/libs/mail.common.jar "$SRC"/core/common/build/libs/common-jvm.jar "$SRC"/legacy/logging/build/libs/logging-jvm.jar "$SRC"/core/logging/api/build/libs/api-jvm.jar \
         "$SRC"/feature/mail/folder/api/build/libs/api-jvm.jar "$SRC"/feature/account/api/build/libs/api-jvm.jar "$(jar org.jetbrains.kotlinx kotlinx-coroutines-core-jvm)" "$(jar com.jcraft jzlib)" "$(jar com.beetstra.jutf7 jutf7)" "$(jar commons-io commons-io)" \
         "$(jar com.squareup.okio okio-jvm)" "$(jar androidx.annotation annotation-jvm)" "$(jar org.apache.jim apache-mime4j-core)" "$(jar org.apache.jim apache-mime4j-dom)" "$(jar org.slf4j slf4j-api)" "$(jar org.jsoup jsoup)"; do
  [ -n "$j" ] && LIBS="$LIBS:$j"; done
OUT="$(mktemp -d)"; SRV=""; trap '[ -n "$SRV" ] && kill $SRV 2>/dev/null; rm -rf "$OUT"' EXIT
"$JAVA" -Xmx1500m -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -nowarn -jvm-target 11 -Xfriend-paths="$IMAP,$BACK" -cp "$LIBS" -d "$OUT/c" \
  "$SRC/mail/protocols/imap/src/main/java" "$SRC"/backend/api/src/main/java/com/fsck/k9/backend/api/{Backend,EumailHeader}.kt "$K/EumailHeaders.kt" "$K/EumailPeopleCore.kt" "$K/EumailSearchCore.kt" "$K/EumailFind.kt" "$HERE/SearchBench.kt"
BAD=""; if [ "${1:-}" = bad ]; then BAD=bad; shift; set -- "${1:-300}" "${2:-1}"; fi
PORT="${EUMAIL_BENCH_PORT:-20243}"
python3 -I "$HERE/search_serve.py" "$PORT" "$OUT/truth.json" "${1:-80}" "${2:-8}" > "$OUT/serve.log" 2>&1 & SRV=$!
for _ in $(seq 100); do grep -q ready "$OUT/serve.log" && break; sleep 0.1; done; cat "$OUT/serve.log"
"$JAVA" -Xmx700m -cp "$OUT/c:$LIBS" SearchBenchKt "$PORT" "$OUT/truth.json" $BAD || { [ -n "${EUMAIL_BENCH_LOG:-}" ] && cp "$OUT/truth.json.log" "$EUMAIL_BENCH_LOG" || true; exit 1; }
[ -n "${EUMAIL_BENCH_LOG:-}" ] && cp "$OUT/truth.json.log" "$EUMAIL_BENCH_LOG" || true; exit 0
