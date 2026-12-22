#!/usr/bin/env bash
# eumail: checks the phone's "the quote at a mail's end starts closed" (layer/kotlin/EumailQuoteFoldCore.kt) on this
# computer against the made-up mails of eumail/desktop/tests/quotes, each first taken through upstream's own
# plain-text conversion and sanitiser (compiled here from the source beside the repo, read only). No phone, no
# Android, no Gradle run, no network. Needs a JDK, the Kotlin compiler and jsoup Gradle fetched for eumail's build.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
LAYER="$HERE/../layer"
SRC="${EUMAIL_THUNDERBIRD:-$(cd "$HERE/../../../.." && pwd)/eumail-thunderbird}/src"
[ -d "$SRC/library/html-cleaner" ] || { echo "no Thunderbird source at $SRC (eumail/fetch.sh)" >&2; exit 1; }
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
# the jsoup upstream builds with (gradle/libs.versions.toml)
JV="$(sed -n 's/^jsoup = "\(.*\)"/\1/p' "$SRC/gradle/libs.versions.toml" | head -1)"
JSOUP="$(pick org.jsoup jsoup "$JV")"; NOTES="$(jar org.jetbrains annotations)"
[ -n "$JSOUP" ] || { echo "no jsoup $JV in Gradle's cache; build eumail once first" >&2; exit 1; }
HTML="$SRC/legacy/core/src/main/java/com/fsck/k9/message/html"
# upstream's files are compiled from the tree as it stands: laid or not, these are not ones the layer edits
OUT="$(mktemp -d)"; trap 'rm -rf "$OUT"' EXIT
"$JAVA" -Xmx900m -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -nowarn -cp "$STDLIB:$JSOUP:$NOTES" -d "$OUT" \
  "$LAYER/kotlin/EumailQuoteFoldCore.kt" "$HERE/QuotesTest.kt" "$HERE/QuotesStubs.kt" "$HERE/QuotesStubsCss.kt" \
  "$SRC"/library/html-cleaner/src/main/kotlin/app/k9mail/html/cleaner/*.kt \
  "$HTML/EmailTextToHtml.kt" "$HTML/EmailSection.kt" "$HTML/EmailSectionExtractor.kt" "$HTML/TextToHtml.kt" "$HTML/HtmlModification.kt" \
  "$HTML/UriLinkifier.kt" "$HTML/UriMatcher.kt" "$HTML/UriMatch.kt" "$HTML/UriParser.kt" "$HTML/GenericUriParser.kt" "$HTML/HttpUriParser.kt" \
  "$HTML/DividerReplacer.kt" "$HTML/HTMLTag.kt" "$HTML/SignatureWrapper.kt"
"$JAVA" -Xmx700m -cp "$OUT:$STDLIB:$JSOUP" QuotesTestKt "$HERE/../../desktop/tests/quotes"
