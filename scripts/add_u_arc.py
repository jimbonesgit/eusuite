#!/usr/bin/env python3
"""
Add the 'u' arc — a circular arc beneath the dot crown — to logo_rotated.png,
completing the 'eu' letterform.

The arc follows the circle fitted to the 7 dot centres:
  centre=(624, 638), radius=315
It spans clockwise from the last dot (344°) through the bottom to the first (197°).
No end-caps are drawn — the existing endpoint dots serve as natural terminations.

Usage:
    python3 scripts/add_u_arc.py [input] [output]
    ORBIT_R=315 STROKE_W=59 python3 scripts/add_u_arc.py   (tune)

Defaults:
    INPUT        = logo_rotated.png
    OUTPUT       = logo_eu.png
    FIT_CX/CY    = 624 / 638   (circle fitted through 7 dot centres)
    ORBIT_R      = 315          (fitted orbit radius)
    STROKE_W     = 59           (matches measured e-stroke width)
    DOT_START    = 197          (angle of first dot, image coords 0=right CW)
    DOT_END      = 344          (angle of last dot)
"""

import sys, os, math
import PIL.ImageChops as IC
from PIL import Image, ImageDraw

INPUT     = sys.argv[1] if len(sys.argv) > 1 else os.getenv("INPUT",  "logo_rotated.png")
OUTPUT    = sys.argv[2] if len(sys.argv) > 2 else os.getenv("OUTPUT", "logo_eu.png")
FIT_CX    = int(os.getenv("FIT_CX",   "624"))
FIT_CY    = int(os.getenv("FIT_CY",   "638"))
ORBIT_R   = int(os.getenv("ORBIT_R",  "315"))
STROKE_W  = int(os.getenv("STROKE_W",  "59"))
DOT_START = float(os.getenv("DOT_START", "197"))  # degrees (image coords: 0=right, CW)
DOT_END   = float(os.getenv("DOT_END",   "344"))

# Orange → Amber  (from LogoOrange / LogoAmber in Color.kt)
COLOR_L = (224, 90,  34,  255)   # #E05A22
COLOR_R = (255, 191, 26,  255)   # #FFBF1A

def lerp_color(cl, cr, t):
    return tuple(int(cl[i] + (cr[i] - cl[i]) * t) for i in range(4))

base = Image.open(INPUT).convert("RGBA")
W, H = base.size

# ── 1. Arc mask ───────────────────────────────────────────────────────────────
# Arc goes clockwise from DOT_END (344°) through 0°/90°/180° to DOT_START (197°).
# PIL: arc(bbox, start, end) draws clockwise. To wrap past 360° use end = start+span.
# Span clockwise from 344° to 197°+360°=557° is 557-344=213°.
mask = Image.new("L", (W, H), 0)
mdraw = ImageDraw.Draw(mask)
bbox = [FIT_CX - ORBIT_R, FIT_CY - ORBIT_R,
        FIT_CX + ORBIT_R, FIT_CY + ORBIT_R]
mdraw.arc(bbox, start=DOT_END, end=DOT_START + 360, fill=255, width=STROKE_W)

# ── 2. Horizontal gradient ────────────────────────────────────────────────────
grad = Image.new("RGBA", (W, H), (0, 0, 0, 0))
gpix = grad.load()
grad_left  = FIT_CX - ORBIT_R
grad_right = FIT_CX + ORBIT_R
for y in range(H):
    for x in range(W):
        t = max(0.0, min(1.0, (x - grad_left) / (grad_right - grad_left)))
        gpix[x, y] = lerp_color(COLOR_L, COLOR_R, t)

# ── 4. Clip arc to only paint where original is transparent ──────────────────
# This lets the existing endpoint dots serve as natural end-caps without
# the arc overwriting their shadow/fringe pixels.
orig_alpha = base.split()[3]   # alpha channel of original
# Invert: 255 where original is empty, 0 where original has content
import PIL.ImageChops as IC
clip_mask = IC.invert(orig_alpha)
# Combine: only keep arc pixels where original was transparent
combined_mask = Image.new("L", (W, H), 0)
cpix = combined_mask.load()
amask_pix  = mask.load()
clip_pix   = clip_mask.load()
for y in range(H):
    for x in range(W):
        cpix[x, y] = min(amask_pix[x, y], clip_pix[x, y])

arc_layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
arc_layer.paste(grad, mask=combined_mask)

# ── 5. Verify overlap gone ────────────────────────────────────────────────────
orig_px = base.load()
arc_px  = arc_layer.load()
overlap = 0
for y in range(H):
    for x in range(W):
        if arc_px[x,y][3] > 60 and orig_px[x,y][3] > 60:
            overlap += 1
print(f"Overlap with existing pixels: {overlap}")

# ── 5. Composite ─────────────────────────────────────────────────────────────
result = Image.alpha_composite(base, arc_layer)
result.save(OUTPUT)

print(f"Saved: {OUTPUT}")
print(f"  centre=({FIT_CX},{FIT_CY})  orbit_r={ORBIT_R}  stroke_w={STROKE_W}")
print(f"  arc: {DOT_END:.0f}°→{DOT_START:.0f}° CW through bottom")
print(f"Tune:  FIT_CX=624 FIT_CY=638 ORBIT_R=315 STROKE_W=59 DOT_START=197 DOT_END=344 python3 scripts/add_u_arc.py")
