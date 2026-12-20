#!/usr/bin/env bash
# Comments on a phone, with the real engine (comments.mjs): text, sheet, slides. About three minutes; made-up documents,
# nothing installed. Needs the desktop's staged build (desktop/out/stage) for the engine and the phone's built page.
#   tests/phone/comments.sh [folder for pictures]
set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; OFFICE="$(cd "$HERE/../.." && pwd)"; TREE="$(cd "$OFFICE/../.." && pwd)/euoffice-collabora/android"
TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT; export OUT="${1:-}"; bad=0
cp -r "$OFFICE/desktop/out/stage/opt/euoffice/share/coolwsd/browser/dist" "$TMP/dist"
# the newest of the two: what the app was last built with, or what `make` in the tree made since
B="$(ls -t "$TREE/android/lib/src/release/assets/dist/bundle.js" "$TREE/browser/dist/bundle.js" 2>/dev/null | head -1)"; cp "$B" "$TMP/dist/bundle.js"
cp "$OFFICE/branding/"branding*.css "$TMP/dist/"
# the desktop's page, told it is a small touch screen
python3 -I - "$TMP/dist/global.js" <<'P' || exit 1
import re, sys
p = sys.argv[1]; s = open(p).read()
for a, b in ((r"isSmallScreenDevice:\s*function\s*\(\)\s*\{", "isSmallScreenDevice:function(){return true;"), (r"isDesktop:\s*function\s*\(\)\s*\{", "isDesktop:function(){return false;"), (r"(\w+)=(\S{0,12}typeof orientation)", r"\1=!0||\2")):
    s, n = re.subn(a, b, s); assert n == 1, (a, n)
open(p, "w").write(s)
P
FAR=1 python3 "$OFFICE/tests/live/mkcomments.py" "$TMP/c.docx" "Ada Example"
for k in xlsx pptx; do python3 "$OFFICE/tests/live/mkcomments_more.py" "$TMP/c.$k"; done
for k in ${KINDS:-docx xlsx pptx}; do
  echo "== $k"; EUZ_DIST="$TMP/dist" timeout 140 "$OFFICE/tests/zotero/run.sh" "$HERE/comments.mjs" "$TMP/c.$k" > "$TMP/log" 2>&1
  grep -E "^(ok |WRONG|[0-9]+ WRONG|all ok)" "$TMP/log"; grep -q "^all ok" "$TMP/log" || bad=1
done
[ $bad = 0 ] && echo "comments on a phone: all passed" || echo "comments on a phone: FAILED"; exit $bad
