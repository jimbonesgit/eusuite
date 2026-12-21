#!/usr/bin/env bash
# The family's version number only rises (scripts/release/eu-version.py), on a copy of the file: nothing is changed.
set -u
cd "$(dirname "$0")/../.."
T=$(mktemp -d "${TMPDIR:-/tmp}/eu-version.XXXXXX"); trap 'rm -rf "$T"' EXIT
printf '# kept\ncode=2026122100\nname=2026-12-21\n' > "$T/v"
V=(python3 -I scripts/release/eu-version.py --file "$T/v")
pass=0; fail=0
is() { if [ "$2" = "$3" ]; then pass=$((pass+1)); else fail=$((fail+1)); echo "  FAIL $1: got '$2', wanted '$3'"; fi; }
is "as it stands"                 "$("${V[@]}")"                        "2026122100 2026-12-21"
is "the day's first"              "$("${V[@]}" next --day 2026-12-21)"  "2026122101 2026-12-21"
is "the day's second"             "$("${V[@]}" next --day 2026-12-21)"  "2026122102 2026-12-21.2"
is "the next day begins again"    "$("${V[@]}" next --day 2026-12-22)"  "2026122201 2026-12-22"
is "a clock set back still rises" "$("${V[@]}" next --day 2026-12-01)"  "2026122202 2026-12-22.2"
is "the code alone"               "$("${V[@]}" code)"                   "2026122202"
is "the name alone"               "$("${V[@]}" name)"                   "2026-12-22.2"
is "the file keeps its notes"     "$(head -1 "$T/v")"                   "# kept"
printf 'code=2026122299\nname=x\n' > "$T/v"
"${V[@]}" next --day 2026-12-22 >/dev/null 2>&1; is "a hundred in a day is refused" "$?" "1"
is "  and nothing is written"     "$("${V[@]}" code)"                   "2026122299"
"${V[@]}" next --day 2100-01-01 >/dev/null 2>&1; is "past Android's ceiling is refused" "$?" "1"
# the repository's own file: a number of this kind, under the ceiling, and its name a day
c=$(python3 -I scripts/release/eu-version.py code); n=$(python3 -I scripts/release/eu-version.py name)
[ "$c" -ge 2026122100 ] && [ "$c" -lt 2100000000 ]; is "the family's number is in range ($c)" "$?" "0"
[[ "$n" =~ ^20[0-9]{2}-[0-9]{2}-[0-9]{2}(\.[0-9]+)?$ ]]; is "its name is a day ($n)" "$?" "0"
echo "$pass passed, $fail failed"; [ "$fail" = 0 ]
