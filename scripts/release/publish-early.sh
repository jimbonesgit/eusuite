#!/usr/bin/env bash
# Puts a gathered early release on GitHub (docs/EUINSTALLER.md, "Early builds"). Run by
# scripts/publish-release.sh --early --go; by hand only to finish one that stopped half-way (it says so, and how):
#
#   scripts/release/publish-early.sh ~/eusuite-release/early-<date> early-<date>
#
# Two things, in this order:
#   1. the PRE-release early-<date> with every file. A pre-release is never GitHub's "latest": the public addresses
#      (…/releases/latest/download/…), which everybody's euinstaller reads, do not see it;
#   2. the POINTER: one fixed pre-release named "early", whose two files eu-early.json and .sig are replaced by this
#      one's. Its address never changes (…/releases/download/early/eu-early.json), and the list there names the
#      dated release's files. While the two are being replaced (seconds) a reader may find one of them missing or not
#      matching: it then keeps what it had and looks again next time.
# Before either: the list must be good and early, and newer than the newest public release and than the early list there now.
set -uo pipefail
cd "$(dirname "$0")/../.."
OUT="${1:-}"; TAG="${2:-}"; R="${GH_OWNER_REPO:-jimbonesgit/eusuite}"; POINTER=early
no() { echo "NOT PUBLISHED: $*"; exit 1; }
[[ "$TAG" =~ ^early-20[0-9]{2}-[0-9]{2}-[0-9]{2}(\.[0-9]+)?$ ]] || no "publish-early.sh <folder> early-<date>"
[ -f "$OUT/eu-early.json" ] && [ -f "$OUT/eu-early.json.sig" ] || no "no early list in $OUT"
[ ! -e "$OUT/eu-index.json" ] || no "$OUT holds a public list"
python3 -I scripts/release/make-index.py --verify "$OUT" --early || no "the early list in $OUT is not good (above)"
if [ -z "${GH_TOKEN:-}" ]; then GH_TOKEN=$(gh auth token -u "${R%%/*}" 2>/dev/null || true); export GH_TOKEN; fi
[ "$(gh api user -q .login 2>/dev/null)" = "${R%%/*}" ] || no "gh has no sign-in for ${R%%/*}"

T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
# "<the family's number> <when the list was made> <its release>": the highest version number of its phone apps
facts() { python3 -I -c 'import json, sys
d = json.load(open(sys.argv[1])); print(max([e.get("versionCode", 0) for e in d.get("phone", [])] or [0]), d["published"], d["release"])' "$1"; }
read -r num made rel <<<"$(facts "$OUT/eu-early.json")"
[ "$rel" = "$TAG" ] || no "the list in $OUT is for $rel, not $TAG"

if gh release view --repo "$R" >/dev/null 2>&1; then   # (no tag: GitHub's latest)
  gh release download --repo "$R" --pattern eu-index.json --dir "$T" >/dev/null 2>&1 && read -r pnum _ prel <<<"$(facts "$T/eu-index.json")" \
    || no "the newest public release's list could not be read, so it is not known whether these builds are newer. Try again."
  [ "$num" -gt "$pnum" ] || no "these builds are number $num, and the public release $prel is number $pnum: nobody would be offered them. Build first (scripts/publish-release.sh build), then again."
fi
there=0
if gh release view "$POINTER" --repo "$R" >/dev/null 2>&1; then
  there=1
  if gh release download "$POINTER" --repo "$R" --pattern eu-early.json --dir "$T" >/dev/null 2>&1; then
    read -r enum emade erel <<<"$(facts "$T/eu-early.json")"
    [[ ! "$made" < "$emade" ]] && [ "$num" -ge "$enum" ] || no "the early list out now ($erel, number $enum, made $emade) is newer than this one (number $num, made $made)"
  fi
fi

if gh release view "$TAG" --repo "$R" >/dev/null 2>&1; then echo "$TAG is there already: only the pointer is left to do."
else
  gh release create "$TAG" "$OUT"/* --repo "$R" --target main --prerelease --latest=false --title "eusuite $TAG (early, may have faults)" --notes-file "$OUT/NOTES.md" \
    || no "the early release could not be made (above). Run scripts/publish-release.sh --early --go again."
fi
[ "$(gh release view "$TAG" --repo "$R" --json isPrerelease -q .isPrerelease)" = true ] \
  || { echo "NOT FINISHED: $TAG is on GitHub but not as a pre-release. On its page: Edit, tick \"Set as a pre-release\". Then run: scripts/release/publish-early.sh $OUT $TAG"; exit 1; }

if [ "$there" = 1 ]; then gh release upload "$POINTER" "$OUT/eu-early.json" "$OUT/eu-early.json.sig" --repo "$R" --clobber
else gh release create "$POINTER" "$OUT/eu-early.json" "$OUT/eu-early.json.sig" --repo "$R" --target main --prerelease --latest=false \
  --title "Early builds: where euinstaller looks" --notes "Not something to download. euinstaller reads the list here when \"Try early builds\" is switched on in its settings; the newest early builds are the newest early-… release."
fi || { echo "NOT FINISHED: $TAG is on GitHub, but the list euinstaller reads was not replaced, so nobody is offered it yet. Run: scripts/release/publish-early.sh $OUT $TAG"; exit 1; }
echo "PUBLISHED as early builds: https://github.com/$R/releases/tag/$TAG (number $num). Only an euinstaller with \"Try early builds\" on sees them."
