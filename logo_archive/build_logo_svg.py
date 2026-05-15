#!/usr/bin/env python3
"""Build SVG reproducing logo_newidea.png geometry.

All coordinates are in the 248x248 pixel space of logo_newidea.png.

Measurements:
  Image: 248x248

  E-circle:
    centre: (126, 96)
    stroke: inner r≈15, outer r≈37 → centre-line r≈26, width≈22px
    gap: 105°–125° (standard math angles, East=0°, CCW positive)
    crossbar: horizontal line y=96

  Dots (7 total):
    (62.2, 114.5) r≈6
    (72.5, 89.0)  r≈6
    (94,   70)    r≈5.5
    (123,  64)    r≈5
    (153,  70)    r≈5.5
    (175.9,89.2)  r≈5
    (183.4,114.6) r≈6

  U arc (double concentric arcs, bottom semicircle 180°→360°):
    Inner arc: at x=124, band y≈169-179, half-width≈5.5
               at left edge (x=40→170°), band y≈149-180 (arms of U go up to y≈149)
    Outer arc: at x=124, band y≈193-216, half-width≈12
               outer boundary: circle centre≈(122, 113.6), R≈104 → but this seems off

  For SVG, model as two stroked arcs (semicircles, 180°→360°):
    Both centred at x=122:
    Inner arc: passes through (122, 174) at bottom, and (40, 164.5) at left edge
               → circle centre (122, cy_i) with R_i such that:
                  (40-122)^2 + (164.5-cy_i)^2 = R_i^2
                  and (122-122)^2 + (174-cy_i)^2 = R_i^2
                  From bottom: R_i = 174 - cy_i
                  From left: (82)^2 + (164.5-cy_i)^2 = (174-cy_i)^2
                  6724 + 164.5^2 - 329*cy_i + cy_i^2 = 174^2 - 348*cy_i + cy_i^2
                  6724 + 27060.25 - 329*cy_i = 30276 - 348*cy_i
                  33784.25 - 329*cy_i = 30276 - 348*cy_i
                  33784.25 - 30276 = 329*cy_i - 348*cy_i
                  3508.25 = -19*cy_i
                  cy_i = -184.6 ← nonsensical (below image!)
                  
    That means the inner arc centre is at y = -184.6 → R_i = 174 - (-184.6) = 358.6
    That's a huge circle! Let me try a different approach.
"""

# The inner arms of the U go up to y≈149 at x=40 (outer edge) with width ~31px
# Stroke centre at left arm: x=(40+40+31)/2 ~ let's say 55.5, y at top≈164.5 (midpoint of y=149-180)
# Actually let me just use stroke-based SVG arcs with known stroke widths

# At x=40 (outer left):
#   Inner arc occupies y=149-180 → centre_y=164.5, half-width=15.5
#   Outer arc would be... does the outer arc also appear at x=40?
#   From x=40 scan: orange only y=149-180 (31px wide). Just ONE band.
#   So at x=40 there's only ONE arc, width 31px

# At x=124 (centre):
#   Inner arc: y=169-179 (10px wide)
#   Outer arc: y=193-216 (24px wide)
# These are TWO separate arcs

# The "outer left arm" at y=149-180 (width 31px) is actually BOTH arcs together where they haven't separated yet?
# At x=70 let me check
from PIL import Image
import math

img = Image.open("logo_newidea.png").convert("RGBA")
px = img.load()

print("Vertical scan at x=70:")
for y in range(140, 225):
    r,g,b,a=px[70,y]
    if a > 50:
        print(f"  y={y}: a={a} r={r}")

print("\nVertical scan at x=50:")
for y in range(140, 225):
    r,g,b,a=px[50,y]
    if a > 50:
        print(f"  y={y}: a={a} r={r}")
