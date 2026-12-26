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
# an early build from main, then a release from a branch beside main (as release-2026-12-25 was): always higher
R="$T/repo"; mkdir -p "$R/gradle"; g() { git -C "$R" -c user.name=t -c user.email=t@example.invalid "$@" >/dev/null 2>&1; }
printf 'code=2026122501\nname=2026-12-25\n' > "$R/gradle/eu-version.properties"
g init -b main; g add -A; g commit -m one; g branch release
W=(python3 -I scripts/release/eu-version.py --repo "$R" --file "$R/gradle/eu-version.properties")
is "the early build's number"     "$("${W[@]}" next --day 2026-12-26)"  "2026122601 2026-12-26"
g worktree add "$T/rel" release
X=(python3 -I scripts/release/eu-version.py --repo "$T/rel" --file "$T/rel/gradle/eu-version.properties")
is "  the branch still has the old one" "$("${X[@]}" code)"             "2026122501"
is "the release from the branch the same day is above it, though nothing was committed" "$("${X[@]}" next --day 2026-12-26)" "2026122602 2026-12-26.2"
g add -A; g commit -m two; rm -f "$R/.git/eu-version-last"; git -C "$T/rel" checkout -q -- gradle
is "with the kept number lost, a branch's commit still counts" "$("${X[@]}" next --day 2026-12-26)" "2026122602 2026-12-26.2"
is "and a clock a week back does not go under it" "$("${W[@]}" next --day 2026-12-19)" "2026122603 2026-12-26.3"
# the repository's own file: a number of this kind, under the ceiling, and its name a day
c=$(python3 -I scripts/release/eu-version.py code); n=$(python3 -I scripts/release/eu-version.py name)
[ "$c" -ge 2026122100 ] && [ "$c" -lt 2100000000 ]; is "the family's number is in range ($c)" "$?" "0"
[[ "$n" =~ ^20[0-9]{2}-[0-9]{2}-[0-9]{2}(\.[0-9]+)?$ ]]; is "its name is a day ($n)" "$?" "0"
echo "$pass passed, $fail failed"; [ "$fail" = 0 ]
