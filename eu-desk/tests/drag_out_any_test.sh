#!/usr/bin/env bash
# THE FAMILY'S ONE DRAG OUT OF A WINDOW, IN A PROGRAM THAT IS NOT EUFILES (Jim, 2026-12-21: "its an issue with all
# eufiles dragdrops", and every family app after it): a plain window that only uses eu-desk DragOut (DragOutProbe, among
# eu-desk's tests) drags a file and then words into a Wayland program of its own (GTK 4), on the invisible desktop
# eufiles' drag test makes. EU_SCALE=2 is the dense screen on which a drag found nothing.
#   scripts/gb :eu-desk:testClasses        first (the probe is compiled there)
#   EU_SCALE=2 EUFILES=<folder with bin/eufiles> eu-desk/tests/drag_out_any_test.sh [folder for what it writes]
# The libraries are that eufiles' own (a family program as packaged), the Java the family's shared one or the computer's;
# the home in there is empty, no network.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; REPO="$(cd "$HERE/../.." && pwd)"
[ -d "$REPO/eu-desk/build/classes/kotlin/test/com/eumeter/desk" ] || { echo "run scripts/gb :eu-desk:testClasses first"; exit 2; }
DROP_PY="$HERE/drag_out_any.py" exec "$REPO/eufiles-desktop/tests/drag_out_test.sh" "$@"
