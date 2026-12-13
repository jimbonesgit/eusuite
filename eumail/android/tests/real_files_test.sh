#!/usr/bin/env bash
# eumail: the phone translator's parts against Mozilla's REAL lists and files, WITHOUT asking any server:
# the files are the ones the desktop's one real run kept (eumail/desktop/tests/translate_real_test.py prints
# the folder; the kept files are in <that>/home/.local/share/eumail/profile/eumail-translate).
#
#   eumail/android/tests/real_files_test.sh <that eumail-translate folder>
#
# Checks: the phone reads Mozilla's real lists and picks the very files the desktop engine picked; its own
# unpacker (EumailZstd.kt) gives exactly the bytes Mozilla's list names (decompressedHash) and the `zstd`
# program gives; Mozilla's translator, started by the phone's worker.js with those bytes, turns German into
# English (in node: not Android's web view).
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
KEPT="${1:?the folder of kept files}"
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
"$JAVA" -Xmx700m -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -nowarn -cp "$STDLIB" -d "$OUT/classes" \
  "$LAYER/kotlin/EumailTranslateCore.kt" "$LAYER/kotlin/EumailZstd.kt" "$HERE/RealFilesTest.kt"
"$JAVA" -Xmx700m -cp "$OUT/classes:$STDLIB" RealFilesTestKt "$KEPT" "$OUT/raw"
python3 - "$KEPT" "$OUT/raw" <<'PY'
import json, sys, os, subprocess, hashlib
kept, raw = sys.argv[1:]
recs = {}
for n in ("translations-models-v2.json", "translations-wasm-v2.json"):
    for r in json.load(open(os.path.join(kept, n)))["data"]: recs[r["id"]] = r
bad = 0
for t in ("model", "vocab", "wasm"):
    rid, sha, name = open(os.path.join(raw, t + ".info")).read().split("\n")[:3]
    r = recs[rid]; f = os.path.join(kept, rid + "-" + r["attachment"]["hash"][:16])
    theirs = hashlib.sha256(subprocess.run(["zstd", "-d", "-c", f], capture_output=True, check=True).stdout).hexdigest()
    ok = sha == r["decompressedHash"] == theirs and os.path.getsize(os.path.join(raw, t + ".raw")) == r["decompressedSize"]
    print(("  ok    " if ok else "  FAIL  ") + f"{t} ({name}): the phone's unpacker gives the bytes Mozilla names, and the zstd program's" + ("" if ok else f"   got: {sha} / {r['decompressedHash']} / {theirs}"))
    bad += not ok
sys.exit(1 if bad else 0)
PY
node "$HERE/real_worker_test.js" "$LAYER/assets/eumail-translate" "$OUT/raw"
echo "PASSED"
