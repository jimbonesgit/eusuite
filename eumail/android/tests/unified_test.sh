#!/usr/bin/env bash
# eumail: checks "every account's Starred, Drafts, Sent, Archive, Spam and Trash together" on this computer (no
# phone, no Android, no Gradle run; docs/EUMAIL.md §25): layer/kotlin/EumailUnified.kt compiled with Thunderbird's
# own search classes, what it asks of each of three made-up accounts turned into SQL by Thunderbird's own
# SqlWhereClause, and that SQL put into Thunderbird's own questions against made-up mail stores (unified_test.py).
# NOTHING is asked of any server.
#
#   unified_test.sh [thunderbird-android source]   default: ../eumail-thunderbird/src beside the repo
#   unified_test.sh --takeouts [source]            each rule taken out in turn: the test must fail every time
#
# Needs: a JDK (JAVA_HOME, else ~/.gradle/jdks), the Kotlin compiler and kotlinx-serialization Gradle already
# fetched for Thunderbird's build (~/.gradle/caches; nothing is downloaded), python3.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
LAYER="$HERE/../layer"
TAKEOUTS=0; [ "${1:-}" = --takeouts ] && { TAKEOUTS=1; shift; }
SRC="${1:-$(cd "$HERE/../../../.." && pwd)/eumail-thunderbird/src}"
SEARCH="$SRC/feature/search/impl-legacy/src/commonMain/kotlin/net/thunderbird/feature/search/legacy"
[ -f "$SEARCH/LocalMessageSearch.kt" ] || { echo "no Thunderbird source at $SRC (eumail/fetch.sh)" >&2; exit 1; }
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
SER="$(jar org.jetbrains.kotlinx kotlinx-serialization-core-jvm)"
for j in "$STDLIB" "$(pick org.jetbrains.kotlin kotlin-script-runtime "$KV")" "$(pick org.jetbrains.kotlin kotlin-daemon-embeddable "$KV")" \
         "$(jar org.jetbrains.kotlin kotlin-reflect)" "$(jar org.jetbrains.kotlinx kotlinx-coroutines-core-jvm)" \
         "$(jar org.jetbrains.intellij.deps trove4j)" "$(jar org.jetbrains annotations)"; do
  [ -n "$j" ] && CP="$CP:$j"
done
[ -n "$STDLIB" ] && [ -n "$SER" ] || { echo "no Kotlin compiler or kotlinx-serialization in Gradle's cache ($CACHE); build eumail once first" >&2; exit 1; }
OUT="$(mktemp -d)"; trap 'rm -rf "$OUT"' EXIT

# the three made-up accounts of unified_test.py: name, then the folder each names as drafts sent archive spam trash
printf '%s\n' "harbour 2 3 4 5 6" "quay 4 1 - 6 3" "gull 2 - - - -" > "$OUT/accounts"

run() { # $1 = the rules file to judge; the judge's words on stdout, its verdict as the exit code
  rm -rf "$OUT/classes"; mkdir -p "$OUT/classes"
  "$JAVA" -Xmx700m -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -nowarn -cp "$STDLIB:$SER" -d "$OUT/classes" \
    "$SEARCH/LocalMessageSearch.kt" "$SEARCH/SearchConditionTreeNode.kt" "$SEARCH/sql/SqlWhereClause.kt" \
    "$SEARCH/api/MessageSearchField.kt" "$SEARCH/api/MessageSearchSpecification.kt" "$SEARCH/api/SearchAttribute.kt" \
    "$SEARCH/api/SearchCondition.kt" "$SEARCH/api/SearchField.kt" "$SEARCH/api/SearchFieldType.kt" \
    "$1" "$HERE/UnifiedTest.kt" || return 2
  "$JAVA" -Xmx300m -cp "$OUT/classes:$STDLIB:$SER" UnifiedTestKt "$OUT/accounts" > "$OUT/said" || return 2
  python3 -I "$HERE/unified_test.py" "$OUT/said" "$OUT/accounts" "$SRC"
}

RULES="$LAYER/kotlin/EumailUnified.kt"
if [ "$TAKEOUTS" = 0 ]; then run "$RULES"; exit $?; fi

# Each rule taken out of a copy of the rules, one at a time: the test must then fail (and must pass untouched).
run "$RULES" > "$OUT/whole" || { cat "$OUT/whole"; echo "the untouched rules do not pass: no take-out means anything" >&2; exit 1; }
tail -1 "$OUT/whole"
bad=0
takeout() { # $1 = what is taken out, $2 = the exact text, $3 = what stands in its place
  python3 -I - "$RULES" "$OUT/Taken.kt" "$2" "$3" <<'PY' || { echo "take-out '$1': its text is not in the rules exactly once; mend this script" >&2; exit 1; }
import sys
src, dst, old, new = sys.argv[1:5]
t = open(src, encoding="utf-8").read()
sys.exit(1) if t.count(old) != 1 else open(dst, "w", encoding="utf-8").write(t.replace(old, new))
PY
  if run "$OUT/Taken.kt" > "$OUT/taken" 2>&1; then echo "TAKE-OUT NOT CAUGHT: $1"; bad=1
  else echo "caught ($(grep -c '^FAILED' "$OUT/taken" || true) checks fail): $1"; fi
}
takeout "Sent is asked of the folder the account names as Sent" \
  "EumailUnifiedKind.SENT -> folders.sent" "EumailUnifiedKind.SENT -> folders.drafts"
takeout "Archive is the account's own archive" \
  "EumailUnifiedKind.ARCHIVE -> folders.archive" "EumailUnifiedKind.ARCHIVE -> folders.sent"
takeout "a starred mail that was binned or is spam is not among the starred" \
  "for (aside in listOfNotNull(folders.trash, folders.spam)) {" "for (aside in emptyList<Long>()) {"
takeout "an account that names no folder for a kind gives nothing" \
  "if (folderId == null) nothing() else and(" "if (folderId == null) Unit else and("
takeout "what is asked of an account is asked of that account alone" \
  "        search.addAccountUuid(accountUuid)
" ""
takeout "the search handed around finds nothing by itself" \
  "        id = kind.id
        nothing()" "        id = kind.id"
takeout "one account: nothing is added" "accounts >= 2" "accounts >= 1"
takeout "the order is by use" \
  "    STARRED(\"eumail_unified_starred\"),
    DRAFTS(\"eumail_unified_drafts\")," "    DRAFTS(\"eumail_unified_drafts\"),
    STARRED(\"eumail_unified_starred\"),"
takeout "Starred says no figure" "kind != EumailUnifiedKind.STARRED" "true"
takeout "a kind's row number is no folder's" "-(kind.ordinal + 1L)" "(kind.ordinal + 1L)"
takeout "a kind is found again by its id" "order.firstOrNull { it.id == searchId }" "order.firstOrNull { it.name == searchId }"
[ $bad = 0 ] && echo "unified take-outs: every one caught" || { echo "unified take-outs: NOT every one caught" >&2; exit 1; }
