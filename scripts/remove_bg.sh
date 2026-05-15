#!/usr/bin/env bash
# Remove white/sandy background from logo.png and output a transparent PNG.
# Usage: ./scripts/remove_bg.sh [input.png] [output.png]
#
# Tweak FUZZ (0-100) if too much logo colour is cut (lower it)
# or background fringe remains (raise it).

set -euo pipefail

INPUT="${1:-logo.png}"
OUTPUT="${2:-logo_transparent.png}"
FUZZ="${FUZZ:-22}"   # % tolerance — covers off-white/sandy tones
BLUR="${BLUR:-1.2}"  # gaussian sigma for alpha-edge feathering (pixels)

if [[ ! -f "$INPUT" ]]; then
  echo "Error: '$INPUT' not found" >&2
  exit 1
fi

# Get dimensions so we can flood-fill from all four corners
# Supports both IM7 (magick) and IM6 (convert/identify)
if command -v magick &>/dev/null; then
  IM_IDENTIFY="magick identify"
  IM_CONVERT="magick"
else
  IM_IDENTIFY="identify"
  IM_CONVERT="convert"
fi

W=$($IM_IDENTIFY -format "%w" "$INPUT")
H=$($IM_IDENTIFY -format "%h" "$INPUT")

$IM_CONVERT "$INPUT" \
  -alpha set \
  -fuzz "${FUZZ}%" \
  -fill none \
  -draw "color 0,0 floodfill" \
  -draw "color 0,$((H-1)) floodfill" \
  -draw "color $((W-1)),0 floodfill" \
  -draw "color $((W-1)),$((H-1)) floodfill" \
  -channel Alpha -blur "0x${BLUR}" +channel \
  "$OUTPUT"

echo "Saved: $OUTPUT  (fuzz=${FUZZ}%, blur=${BLUR}px)"
echo "Tune: FUZZ=22 BLUR=1.2 bash scripts/remove_bg.sh"
