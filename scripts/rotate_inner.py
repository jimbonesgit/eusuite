#!/usr/bin/env python3
"""
Rotate the inner circle of the logo (the 'e' shape) independently of the
outer decorative dots.

The true geometric centre of the e-circle is offset from the image centre.
It was determined by fitting a circle to the outer edge of the e-stroke:
  centre = (615, 676), outer-edge radius ≈ 237 px
  dots start at r ≈ 310 from that centre

Usage:
    python3 scripts/rotate_inner.py [input] [output] [angle_ccw]

Defaults (tunable via env vars too):
    INPUT         = logo_transparent.png
    OUTPUT        = logo_rotated.png
    ANGLE         = 65      # degrees counter-clockwise
    INNER_CX      = 615     # x-centre of the e-circle (px)
    INNER_CY      = 676     # y-centre of the e-circle (px)
    INNER_RADIUS  = 260     # cut radius — outside e-edge(237), inside dots(~310)
    FEATHER       = 0       # px Gaussian blur on the mask edge
"""

import sys
import os
import math
from PIL import Image, ImageDraw, ImageFilter

INPUT        = sys.argv[1] if len(sys.argv) > 1 else os.getenv("INPUT",        "logo_transparent.png")
OUTPUT       = sys.argv[2] if len(sys.argv) > 2 else os.getenv("OUTPUT",       "logo_rotated.png")
ANGLE        = float(sys.argv[3]) if len(sys.argv) > 3 else float(os.getenv("ANGLE",        "65"))
INNER_CX     = int(os.getenv("INNER_CX",     "615"))
INNER_CY     = int(os.getenv("INNER_CY",     "676"))
INNER_RADIUS = int(os.getenv("INNER_RADIUS", "260"))
FEATHER      = int(os.getenv("FEATHER",        "0"))

img = Image.open(INPUT).convert("RGBA")
W, H = img.size
cx, cy = INNER_CX, INNER_CY

# --- Rotate a copy of the full image around its centre ---
rotated = img.rotate(ANGLE, center=(cx, cy), resample=Image.BICUBIC, expand=False)

# --- Build a radial mask: 255 inside INNER_RADIUS, 0 outside ---
# Then blur it to create a smooth feathered blend zone.
mask = Image.new("L", (W, H), 0)
draw = ImageDraw.Draw(mask)
draw.ellipse(
    [cx - INNER_RADIUS, cy - INNER_RADIUS,
     cx + INNER_RADIUS, cy + INNER_RADIUS],
    fill=255,
)
mask = mask.filter(ImageFilter.GaussianBlur(FEATHER))

# --- Composite: inner (rotated) over outer (original) ---
result = Image.composite(rotated, img, mask)
result.save(OUTPUT)

print(f"Saved: {OUTPUT}")
print(f"  angle={ANGLE}° CCW  centre=({cx},{cy})  inner_radius={INNER_RADIUS}px  feather={FEATHER}px")
print(f"Tune:  ANGLE=65 INNER_CX=615 INNER_CY=676 INNER_RADIUS=260 python3 scripts/rotate_inner.py")
