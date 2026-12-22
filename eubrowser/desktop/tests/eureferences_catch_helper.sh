#!/usr/bin/env bash
# A stand-in for the installed `eureferences --catch` (eureferences_catch_test.py): eureferences' own helper from the
# core's jar (scripts/gb :eureferences-core:jar), on the made-up library folder the test gives in EUREF_DATA, with
# Crossref's, PubMed's and Open Library's addresses pointed at the test's stand-ins on 127.0.0.1. Nothing of the person's is read, nobody real asked.
REPO="$(cd "$(dirname "$0")/../../.." && pwd)"
STD="$(find "${EUREF_GRADLE_HOME:-/nonexistent}" -name 'kotlin-stdlib-2.0.21.jar' 2>/dev/null | head -1)"
exec java -Xmx256m -Deureferences.data="$EUREF_DATA" -Deureferences.catch.crossref="$EUREF_CROSSREF" -Deureferences.catch.pubmed="$EUREF_PUBMED" -Deureferences.catch.openlibrary="$EUREF_OPENLIBRARY" -cp "$REPO/eureferences-core/build/libs/eureferences-core.jar:$STD" com.eumeter.eureferences.CatchHelperKt
