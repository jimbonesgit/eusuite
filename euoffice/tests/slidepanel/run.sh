#!/usr/bin/env bash
# run.sh — the slide panel's checks (docs/EUOFFICE.md §18), about ten seconds, no build:
#   1. autoscroll.test.js: the drag scroll's arithmetic, read from the laid editor file, under the
#      tree's own mocha (both trees when both are there);
#   2. slideclip.py: cut/copy/paste/move of slides in the engine built on this machine, headless,
#      the way the editor drives them (a small client built against the engine's headers).
#   3. dragsim.py: the drag of three selected slides in headless Chrome on the laid file (the tree's
#      CSS), the pointer held still near the panel's ends, past them, and with no animation frames.
# Never beside an engine build (rules: one heavy job at a time); the run itself is light.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../../.." && pwd)"
ROOT="${EUOFFICE_COLLABORA:-$(cd "$REPO/.." && pwd)/euoffice-collabora}"
MOCHA="$ROOT/src/browser/node_modules/mocha/bin/mocha"
for tree in "$ROOT/src" "$ROOT/android"; do
  [ -f "$tree/browser/src/control/Control.PartsPreview.js" ] || continue
  echo "== drag scroll, $(basename "$tree") tree"
  EUOFFICE_TREE="$tree" node "$MOCHA" --reporter dot "$HERE/autoscroll.test.js"
done
echo "== engine"
mkdir -p "$ROOT/slidepanel"
python3 "$HERE/slideclip.py" "$ROOT/src/engine/instdir/program" "$ROOT/slidepanel"
echo "== drag in headless Chrome (the laid file; then upstream's, for comparison)"
python3 "$HERE/dragsim.py" "$ROOT/src"
python3 "$HERE/dragsim.py" "$ROOT/src" --upstream
