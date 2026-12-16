#!/usr/bin/env bash
# euoffice's door to Zotero: who gets an answer (docs/EUOFFICE.md §4.2). A closed network of its own, the stand-in Zotero.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
[ -n "${EU_JOB:-}" ] || exec "$HERE/../../../scripts/eu-run" --mem 1G --hours 1 euoffice-door -- "$0"
[ -n "${IN:-}" ] || exec env IN=1 unshare -rn "$0"
ip link set lo up; R="$(mktemp -d)"; trap 'rm -rf "$R"' EXIT
mkdir -p "$R/Zotero/styles"; cp "$HERE/apa.csl" "$R/Zotero/styles/"; echo secret > "$R/Zotero/zotero.csl"
node "$HERE/fake.mjs" >/dev/null & HOME="$R" XDG_RUNTIME_DIR="$R" python3 -I "$HERE/../../desktop/layer/euoffice-family.py" & sleep 1.5
ask() { curl -s -o "$R/o" -w '%{http_code}' -A 'Mozilla/5.0' "$@"; }
want() { [ "$2" = "$3" ] && echo "ok   $1" || { echo "FAIL $1: $2, not $3"; exit 1; }; }
U=http://localhost:23129/api/users/0/items
want "the editor's page is answered" "$(ask -H 'Origin: file://' $U)" 200; grep -q 'slow archive' "$R/o"
want "a website is not" "$(ask -H 'Origin: https://example.org' $U)" 403; [ ! -s "$R/o" ]
want "nor a page without an address" "$(ask -H 'Origin: null' $U)" 403
want "nor one that says nothing" "$(ask $U)" 403
want "nor a rebound name" "$(ask -H 'Origin: file://' -H 'Host: evil.example:23129' $U)" 403
want "only the library's reading part" "$(ask -H 'Origin: file://' http://localhost:23129/connector/ping)" 403
want "nothing can be written" "$(ask -X POST -H 'Origin: file://' $U)" 501
S=http://localhost:23129/styles
want "a style Zotero has here" "$(ask -H 'Origin: file://' $S/apa)" 200; grep -q 'author-date' "$R/o"
want "one it has not" "$(ask -H 'Origin: file://' $S/nature)" 404
want "nothing outside the styles" "$(ask --path-as-is -H 'Origin: file://' $S/../zotero)" 404
want "nor written another way" "$(ask --path-as-is -H 'Origin: file://' $S/..%2Fzotero)" 404
want "a website gets no style" "$(ask -H 'Origin: https://example.org' $S/apa)" 403
want "the list of them" "$(ask -H 'Origin: file://' http://localhost:23129/styles-files/styles.json)" 200; grep -q '"title": "Stand-in author & date"' "$R/o"
