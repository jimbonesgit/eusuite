#!/usr/bin/env bash
# run.sh [--fonts bare|system|layer] [OUT] — the whole PPTX fidelity harness, docs/EUOFFICE.md §17.
#   corpus.py writes the decks; probe.py opens each in the engine built on this machine (headless,
#   one at a time, about a minute in all), saves it again as PPTX and draws both; report.py judges.
# --fonts bare   (default) only the engine's own fonts (+ DejaVu as generic fallback): what euoffice
#                draws on a machine without Office fonts (the phone; a fresh desktop). Reproducible.
# --fonts layer  bare + the fonts the layer adds (fonts/fetch_fonts.sh) and the layer's aliases
#                (engine/fc_euoffice.snippet) as they are NOW in the repo: shows a font change before
#                any engine build.
# --fonts system this machine's own fonts (the person's installed Office fonts would win).
# Then slideshow.py: the slideshow's layers of every deck (slideshow/slideshow.md beside the report).
# EUFID_EMULATE=obj_as_content,next_master,master_styles  measures what the laid "new slide" engine patches would do
#                (applied through the API to the slide just made), before an engine build.
# Never beside an engine build (rules: one heavy job at a time); the run itself is light.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../../.." && pwd)"
ROOT="${EUOFFICE_COLLABORA:-$(cd "$REPO/.." && pwd)/euoffice-collabora}"
PROG="$ROOT/src/engine/instdir/program"
FONTS=bare
if [ "${1:-}" = --fonts ]; then FONTS="$2"; shift 2; fi
OUT="${1:-$ROOT/fidelity/$FONTS}"
WORK="$ROOT/fidelity"
mkdir -p "$WORK/fc/cache" "$OUT"
python3 "$HERE/corpus.py" "$WORK/corpus" "$PROG/../share/fonts/truetype"
conf="$WORK/fc/$FONTS.conf"
{
  echo '<?xml version="1.0"?><!DOCTYPE fontconfig SYSTEM "fonts.dtd"><fontconfig>'
  echo "<cachedir>$WORK/fc/cache</cachedir>"
  if [ "$FONTS" = layer ]; then
    echo "<dir>$ROOT/fonts</dir>"
    sed -e '/^<!--/,/-->$/d' "$REPO/euoffice/engine/fc_euoffice.snippet"
  fi
  echo '<alias><family>sans-serif</family><prefer><family>DejaVu Sans</family></prefer></alias>'
  echo '<alias><family>serif</family><prefer><family>DejaVu Serif</family></prefer></alias>'
  echo '<alias><family>monospace</family><prefer><family>DejaVu Sans Mono</family></prefer></alias>'
  echo '</fontconfig>'
} > "$conf"
rm -rf "$OUT"/*.json "$OUT"/*.pdf "$OUT"/*.png "$OUT"/*.rt.pptx "$OUT"/*.error "$WORK/profile-$FONTS"
if [ "$FONTS" = system ]; then
  timeout 1800 "$PROG/python" "$HERE/probe.py" "$PROG" "$WORK/profile-$FONTS" "$WORK/corpus" "$OUT"
else
  FONTCONFIG_FILE="$conf" timeout 1800 "$PROG/python" "$HERE/probe.py" "$PROG" "$WORK/profile-$FONTS" "$WORK/corpus" "$OUT"
fi 2>/dev/null
python3 "$HERE/report.py" "$WORK/corpus" "$OUT" --label "fonts: $FONTS" >/dev/null
echo "report: $OUT/report.md"
# the slideshow's own layers (docs/EUOFFICE.md §17.8): every deck as the app's slideshow draws it
if [ "$FONTS" = system ]; then
  python3 "$HERE/slideshow.py" "$PROG" "$OUT" "$OUT/slideshow" "$WORK"/corpus/*.pptx 2>/dev/null | tail -1
else
  FONTCONFIG_FILE="$conf" python3 "$HERE/slideshow.py" "$PROG" "$OUT" "$OUT/slideshow" "$WORK"/corpus/*.pptx 2>/dev/null | tail -1
fi
