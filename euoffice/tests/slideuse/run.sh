#!/usr/bin/env bash
# The arrow keys, the wheel and the page keys in the slide editor, and ungrouping a group made in PowerPoint
# (slideuse.mjs), in the built program with a made-up deck (deck.py). About a minute and a half; nothing installed.
# Needs the desktop's staged build (desktop/out/stage); the page is the newest of that one and the tree's
# (`make -C <tree>/browser` after a change to the layer's script alone).
#   tests/slideuse/run.sh [folder for pictures]
#   EUOFFICE_DESKTOP_TREE=<tree>: where Collabora's source is, from a worktree elsewhere; EUZ_SEE=1: the view after each step
set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; OFFICE="$(cd "$HERE/../.." && pwd)"; TREE="${EUOFFICE_DESKTOP_TREE:-$(cd "$OFFICE/../.." && pwd)/euoffice-collabora/src}"
TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT; export OUT="${1:-}"
STAGED="$OFFICE/desktop/out/stage/opt/euoffice/share/coolwsd/browser/dist"
cp -r "$STAGED" "$TMP/dist"
B="$(ls -t "$STAGED/bundle.js" "$TREE/browser/dist/bundle.js" 2>/dev/null | head -1)"; cp "$B" "$TMP/dist/bundle.js"
python3 "$HERE/deck.py" "$TMP/deck.pptx" || exit 1
# the program runs in a home of its own: python-pptx is found where this home has it
export PYTHONPATH="$(python3 -c 'import pptx, os; print(os.path.dirname(os.path.dirname(pptx.__file__)))')"
# 40 s for the program to come up: 22 was too short twice, the first start after a build
EUZ_DIST="$TMP/dist" EUZ_TIME=240 EUZ_WAIT="${EUZ_WAIT:-40}" timeout 320 "$OFFICE/tests/zotero/run.sh" "$HERE/slideuse.mjs" "$TMP/deck.pptx" > "$TMP/log" 2>&1
grep -E "^(ok |WRONG|[0-9]+ WRONG|all ok|EXC|     )" "$TMP/log"
grep -q "^all ok" "$TMP/log" && echo "slide keys, wheel and ungroup: all passed" || { tail -5 "$TMP/log"; echo "slide keys, wheel and ungroup: FAILED"; exit 1; }
