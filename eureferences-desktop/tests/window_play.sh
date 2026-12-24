#!/usr/bin/env bash
# eureferences' real window, walked with a real pointer and real keys on an invisible desktop of its own, against a
# MADE-UP Zotero of five thousand works built there (window_play.py says what is walked). The home in there is empty
# and in memory and there is no network: nobody's Zotero, library or session is seen.
#   eureferences-desktop/tests/window_play.sh <folder with bin/eureferences> [pictures' folder]
# The folder is what `scripts/gb :eureferences-desktop:createDistributable` makes
# (eureferences-desktop/build/compose/binaries/main/app/eureferences); the core's test classes must be built too
# (`scripts/gb :eureferences-core:testClasses`), the made-up Zotero's builder being one of them.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
[ $# -ge 1 ] && [ -x "$1/bin/eureferences" ] || { sed -n 2,8p "$0" >&2; exit 2; }
APP="$(realpath "$1")"; shift
EUFILES="$APP" DROP_PY="$HERE/window_play.py" exec "$HERE/../../eufiles-desktop/tests/drag_out_test.sh" "$@"
