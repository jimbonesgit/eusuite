#!/usr/bin/env bash
# eukeyboard: the Japanese engine tried on this computer (no phone, no network): Mozc at the pinned commit with its
# open dictionary, asked through Mozc's own session tool what a phone would ask, in both ways Jim types Japanese
# (romaji on QWERTY, the 12 keys by flick and by repeated presses). The scenarios are tests/mozc/*.txt.
#
#   mozc_desk.sh        needs `mozc-build.sh --host` to have built the tool (../eukeyboard-mozc-out/host/)
#
# What it shows: this commit and this dictionary turn those keys into those words. What it cannot show: the
# keyboard, which does not speak to Mozc yet (docs/EUKEYBOARD.md §10).
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
OUT="${EUKEYBOARD_MOZC_OUT:-$(cd "$HERE/../../../.." && pwd)/eukeyboard-mozc-out}"
TOOL="$OUT/host/session_handler_main"
[ -x "$TOOL" ] || { echo "no $TOOL: run eukeyboard/android/mozc-build.sh --host" >&2; exit 1; }
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
bad=0
for s in "$HERE"/mozc/*.txt; do
  mkdir -p "$T/profile"
  if out="$("$TOOL" --test --input "$s" --profile "$T/profile" --dictionary oss 2>&1)" && ! grep -q "ERROR" <<<"$out"; then
    echo "  good: $(basename "$s") ($(grep -c '^EXPECT' "$s") expectations)"
  else
    echo "  FAILED: $(basename "$s")"; echo "$out" | tail -8; bad=1
  fi
  rm -rf "$T/profile"
done
[ "$bad" = 0 ] && echo "mozc desk test passed (Mozc $(cut -c1-10 "$OUT/PIN"))" || { echo "mozc desk test FAILED"; exit 1; }
