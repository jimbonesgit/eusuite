#!/usr/bin/env bash
# A stand-in for the installed `eureferences --editor`: eureferences' own helper from the core's jar (scripts/gb
# :eureferences-core:jar), with the library folder the test gives in EUREF_DATA. Nothing of the person's is read.
REPO="$(cd "$(dirname "$0")/../../.." && pwd)"
said() { [ -n "${EUR:-}" ] && echo "$(date +%T.%N | cut -c1-12) $1" >> "$EUR/helper.log"; true; }   # when it was asked for and when its Java began: read by panel.mjs
said "asked for"
STD="$(find "$HOME/.gradle/caches/modules-2" "${EUREF_GRADLE_HOME:-/nonexistent}" -name 'kotlin-stdlib-2.0.21.jar' -print -quit 2>/dev/null)"
said "its Java begins ($STD)"
exec java -Xmx256m -Deureferences.data="$EUREF_DATA" -cp "$REPO/eureferences-core/build/libs/eureferences-core.jar:$STD" com.eumeter.eureferences.EditorHelperKt
