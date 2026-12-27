#!/bin/bash
# The core of a released version, compiled apart, so that a device of that version can meet one of this version in
# FirstMeetingTest ("a device of the released version loses nothing when it meets this one"; docs/EUREFERENCES.md,
# "The first meeting").
#
#   eureferences-core/older-version.sh <commit> <folder>
#
# leaves the classes of eureferences-core as they were at <commit> in <folder>. The test finds them by
# -Deurefs.old=<folder>; without that it says it was not run. The sources come from this repository's own history,
# nothing is fetched. It needs kotlinc (KOTLINC, or on the PATH) and the Kotlin standard library (KOTLIN_STDLIB, a jar).
# A compiler is a program that grows: run this through scripts/eu-run --light, as CLAUDE.md says.
set -eu
[ $# -eq 2 ] || { echo "usage: $0 <commit> <folder>" >&2; exit 2; }
commit=$1; out=$2; here=$(cd "$(dirname "$0")/.." && pwd)
kc=${KOTLINC:-$(command -v kotlinc || true)}; [ -n "$kc" ] || { echo "kotlinc was not found: set KOTLINC" >&2; exit 1; }
std=${KOTLIN_STDLIB:-}; [ -f "$std" ] || { echo "set KOTLIN_STDLIB to the Kotlin standard library's jar" >&2; exit 1; }
src=$(mktemp -d); trap 'rm -rf "$src"' EXIT
git -C "$here" archive "$commit" eureferences-core/src/main/kotlin | tar -x -C "$src"
rm -rf "$out"; mkdir -p "$out"
"$kc" -nowarn -jvm-target 17 -module-name eureferences-core $(find "$src" -name '*.kt') -cp "$std" -d "$out"
echo "the core of $commit is in $out"
