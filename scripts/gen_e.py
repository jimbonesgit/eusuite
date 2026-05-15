#!/usr/bin/env python3
"""Generate a lowercase 'e' as a thick-stroked arc with gradient, matching the eumeter logo style."""
import math
import cairo

SIZE = 1080
surface = cairo.ImageSurface(cairo.FORMAT_ARGB32, SIZE, SIZE)
ctx = cairo.Context(surface)

# White background
ctx.set_source_rgb(1, 1, 1)
ctx.paint()

cx, cy = SIZE / 2, SIZE / 2
R = SIZE * 0.27
stroke_w = SIZE * 0.075

ctx.set_line_width(stroke_w)
ctx.set_line_cap(cairo.LINE_CAP_ROUND)

# Gradient: orange-red (lower-left) → golden yellow (upper-right)
grad = cairo.LinearGradient(cx - R * 1.1, cy + R * 0.4, cx + R * 1.1, cy - R * 0.4)
grad.add_color_stop_rgb(0.0, 0.97, 0.33, 0.12)
grad.add_color_stop_rgb(1.0, 1.00, 0.80, 0.08)
ctx.set_source(grad)

arc_top    = -0.12
arc_bottom =  0.42
ctx.arc_negative(cx, cy, R, arc_top, arc_bottom)
ctx.stroke()

# --- Crossbar ---
ctx.move_to(cx + R, cy)
ctx.line_to(cx - R * 0.08, cy)
ctx.stroke()

out_path = "/home/jim/Documents/GitHub/measure/e_test.png"
surface.write_to_png(out_path)
print(f"Saved to {out_path}")
