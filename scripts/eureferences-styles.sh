#!/usr/bin/env bash
# scripts/eureferences-styles.sh — every public citation style into eureferences (about 10,000: the journals' own
# styles that Zotero's style list offers), for a person who wants them all. Run by hand, by the person; no program of
# the family calls it, and eureferences itself has no internet.
#
#   scripts/eureferences-styles.sh            asks first, then fetches https://github.com/citation-style-language/styles
#   scripts/eureferences-styles.sh FOLDER     takes the .csl files from a folder you already have; nothing is fetched
#
# The files go unchanged into ~/.local/share/eureferences/styles (or EUREF_DIR/styles), where the window lists them
# beside its own. One that is there already is left as it is, so your changes stay. Yours in styles/mine are never
# touched. Licence of the styles: CC BY-SA 3.0, their makers named in each.
set -euo pipefail
TO="${EUREF_DIR:-${XDG_DATA_HOME:-$HOME/.local/share}/eureferences}/styles"
FROM="${1:-}"; TMP=""
trap '[ -z "$TMP" ] || rm -rf "$TMP"' EXIT
if [ -z "$FROM" ]; then
  read -r -p "Fetch the public citation styles from GitHub (about 100 MB on disk while it works)? [y/N] " a
  case "$a" in y|Y|yes) ;; *) echo "Nothing fetched."; exit 0 ;; esac
  TMP="$(mktemp -d)"; git clone --quiet --depth 1 https://github.com/citation-style-language/styles "$TMP/styles"; FROM="$TMP/styles"
fi
[ -d "$FROM" ] || { echo "eureferences-styles: no folder $FROM" >&2; exit 2; }
mkdir -p "$TO"; new=0; had=0
while IFS= read -r -d '' f; do
  n="$(basename "$f")"
  if [ -e "$TO/$n" ]; then had=$((had + 1)); else cp "$f" "$TO/$n"; new=$((new + 1)); fi
done < <(find "$FROM" -maxdepth 2 -name '*.csl' -not -path '*/spec/*' -print0)
echo "$new styles added to $TO, $had were there already."
