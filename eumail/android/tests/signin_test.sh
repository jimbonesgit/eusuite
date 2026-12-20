#!/usr/bin/env bash
# eumail: checks the plain part of the phone's "Couldn't sign in" notice on this computer (no phone, no Android,
# no Gradle run): layer/kotlin/EumailSignInFacts.kt — which servers do not take the usual password (Google,
# Microsoft, the app-password providers), the words shown for a failure, what is kept per account.
# NOTHING is asked of any mail provider or other server.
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
  "$LAYER/kotlin/EumailSignInFacts.kt" "$HERE/SignInTest.kt"
"$JAVA" -Xmx300m -cp "$OUT:$STDLIB" SignInTestKt
# an account brought in by QR code or file can be signed in to (EumailImportSignIn; upstream's ValidatedSettings as it is)
TB="${EUMAIL_THUNDERBIRD:-$(cd "$HERE/../../../.." && pwd)/eumail-thunderbird}/src"; mkdir "$OUT/2"
cat > "$OUT/Standins.kt" <<'K'
package app.k9mail.legacy.di
object DI { fun <T> get(c: Class<T>): T = error("no app here") }
K
cat > "$OUT/Standins2.kt" <<'K'
package net.thunderbird.core.common.oauth
interface OAuthConfigurationProvider { fun getConfiguration(hostname: String): Any? }
K
"$JAVA" -Xmx700m -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -nowarn -cp "$STDLIB" -d "$OUT/2" \
  "$LAYER/kotlin/EumailImportSignIn.kt" "$HERE/ImportSignInTest.kt" "$OUT/Standins.kt" "$OUT/Standins2.kt" \
  "$TB/legacy/core/src/main/java/com/fsck/k9/preferences/ValidatedSettings.kt"
"$JAVA" -Xmx300m -cp "$OUT/2:$STDLIB" com.fsck.k9.preferences.ImportSignInTestKt
