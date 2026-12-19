#!/usr/bin/env bash
# euoffice's door to eureferences (docs/EUREFERENCES.md "In euoffice"): who is answered, and that the rules answer.
# A closed network of its own, a made-up library in a throwaway folder; the helper is the core's own (helper.sh).
#   scripts/gb :eureferences-core:jar   first
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
[ -n "${EU_JOB:-}" ] || exec "$HERE/../../../scripts/eu-run" --mem 2G --hours 1 euoffice-refdoor -- "$0"
[ -n "${IN:-}" ] || exec env IN=1 EUREF_GRADLE_HOME="$HOME/.gradle" unshare -rn "$0"
ip link set lo up; R="$(mktemp -d)"; trap 'kill $(jobs -p) 2>/dev/null; rm -rf "$R"' EXIT
mkdir -p "$R/data"
cat > "$R/data/library.json" <<'J'
[{"id":"tanaka2018","type":"book","title":"The slow archive","publisher":"Harbour Lane Press","author":[{"family":"Tanaka","given":"Hiro"}],"issued":{"date-parts":[[2018]]}},
 {"id":"okafor2019","type":"article-journal","title":"Tidal memory in estuarine sediments","container-title":"Journal of Coastal Studies","volume":"12","issue":"3","page":"45-67","author":[{"family":"Okafor","given":"Jane A."},{"family":"Lindqvist","given":"Bo"},{"family":"Marchetti","given":"Carla"}],"issued":{"date-parts":[[2019]]}}]
J
before="$(sha256sum "$R/data/library.json")"
want() { [ "$2" = "$3" ] && echo "ok   $1" || { echo "FAIL $1: $2, not $3"; cat "$R/o" 2>/dev/null; exit 1; }; }
ask() { curl -s -o "$R/o" -w '%{http_code}' -A 'Mozilla/5.0' "$@"; }
U=http://localhost:23129/eureferences

# without eureferences on the computer: the page is told so, and nothing is started
HOME="$R" XDG_RUNTIME_DIR="$R" EUOFFICE_EUREFERENCES="$R/none" python3 -I "$HERE/../../desktop/layer/euoffice-family.py" & D=$!; sleep 1.2
want "absent: the page hears so" "$(ask -H 'Origin: file://' $U/hello)" 200; grep -q '"there": false' "$R/o"
want "absent: a question gets no rules" "$(ask -H 'Origin: file://' -H 'Content-Type: text/plain' --data '{"op":"hello"}' $U/ask)" 200; grep -q '"absent"' "$R/o"
kill $D; wait $D 2>/dev/null || true; sleep 0.3

HOME="$R" XDG_RUNTIME_DIR="$R" EUREF_DATA="$R/data" EUOFFICE_EUREFERENCES="$HERE/helper.sh" python3 -I "$HERE/../../desktop/layer/euoffice-family.py" & D=$!; sleep 1.2
want "installed: the page hears so" "$(ask -H 'Origin: file://' $U/hello)" 200; grep -q '"there": true' "$R/o"
want "a website is not answered" "$(ask -H 'Origin: https://example.org' --data '{"op":"hello"}' $U/ask)" 403; [ ! -s "$R/o" ]
want "nor a page without an address" "$(ask -H 'Origin: null' --data '{"op":"hello"}' $U/ask)" 403
want "nor a rebound name" "$(ask -H 'Origin: file://' -H 'Host: evil.example:23129' --data '{"op":"hello"}' $U/ask)" 403
want "nor a word it does not know" "$(ask -H 'Origin: file://' --data '{"op":"shell"}' $U/ask)" 400
want "nor a file that is not an open document" "$(ask -H 'Origin: file://' --data "{\"op\":\"check\",\"path\":\"$R/data/library.json\"}" $U/ask)" 403
want "the rules answer the editor's page" "$(ask -H 'Origin: file://' -H 'Content-Type: text/plain' --data '{"op":"search","q":"slow archive"}' $U/ask)" 200
grep -q '"line": "Tanaka, H. (2018). The slow archive. Harbour Lane Press."' "$R/o" || { echo "FAIL search: $(cat "$R/o")"; exit 1; }
want "a check, from the editor's Markdown" "$(ask -H 'Origin: file://' --data '{"op":"check","md":"Rain (Okafor et al., 2019) and (Tanaka, 2017)\\.\n\n# References\n\nTanaka, H\\. (2018)\\. *The slow archive*\\. Harbour Lane Press\\."}' $U/ask)" 200
grep -q '"YEAR_MISMATCH"' "$R/o" && grep -q '"CITED_NOT_LISTED"' "$R/o" || { echo "FAIL check: $(cat "$R/o")"; exit 1; }
echo "ok   the check reads the year and the missing entry"
pgrep -f EditorHelperKt >/dev/null && echo "ok   one helper while asked" || { echo "FAIL no helper"; exit 1; }
kill $D; wait $D 2>/dev/null || true; sleep 1.5
pgrep -f "eureferences.data=$R/data" >/dev/null && { echo "FAIL the helper outlived the door"; exit 1; } || echo "ok   the helper leaves with the door"
[ "$(sha256sum "$R/data/library.json")" = "$before" ] && [ "$(ls "$R/data")" = "library.json" ] && echo "ok   the library is never written" || { echo "FAIL the library changed"; exit 1; }
echo "door to eureferences: ok"
