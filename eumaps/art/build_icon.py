#!/usr/bin/env python3
# 2026-12-08 (Jim: "hole in pin ... should be transparent or background shade instead of pure black"): in the
# SHIPPED mark (eumaps/android/src/main/res/drawable/ic_launcher_foreground.xml) the pin's hole is a real hole
# (the pin path with fillType evenOdd), not the GROUND_HEX disc pin() draws here. Keep that when regenerating.
"""eumaps mark — built from the family's parts.

The family: eumeter's dial (an arc with the dial's dots over it), eusync's
paper plane with a dot trail, euhome's house with the dial's dots over the
roof. eumaps is a pin with a short trail of the dial's dots leading up into
its tip — eusync's trail grammar, told as a route to a place. The dots sit
at equal spacing on one smooth path and run dark (orange) far away to light
(amber) at the pin's tip (Jim, 2026-10-30, reversing the earlier
light-to-dark). Chosen 2026-10-30 (variant R-short); the earlier candidates
stay behind --sheet.

Everything is drawn in the 108-unit adaptive-icon space (safe zone: a 66
circle centred on 54) from ONE list of shapes, so the PNGs, the SVG and the
Android vector always agree.

    python3 build_icon.py [--variant R-short] [--out DIR] [--web DIR] [--sheet FILE]

Outputs (to --out, default: this folder):
    eumaps-icon.png            1024px, on the deep ground
    eumaps-icon-masked.png     1024px, rounded-square mask (store preview)
    eumaps-mark.svg            the mark alone, transparent
    ic_launcher_foreground.xml Android adaptive-icon foreground
    family-preview.png         eumeter · eusync · euhome · eumaps, each sibling
                               drawn from its CURRENT launcher source in the repo
    --web DIR                  icon-192/512, maskable-512, apple-touch, favicon, mark.svg
    --sheet FILE [--only A,B]  candidate variants side by side
"""
import argparse
import math
import os
import re
import xml.etree.ElementTree as ET

import cairo

GROUND_HEX = "#0D0A08"
ORANGE_HEX = "#FD5F3A"
AMBER_HEX = "#FBB82E"


def hex_rgb(h):
    h = h.lstrip("#")
    if len(h) == 8:  # Android AARRGGBB
        h = h[2:]
    return tuple(int(h[i:i + 2], 16) / 255 for i in (0, 2, 4))


def mix(a, b, t):
    ra, rb = hex_rgb(a), hex_rgb(b)
    return "#" + "".join(f"{round((ra[i] + (rb[i] - ra[i]) * t) * 255):02X}" for i in range(3))


# ── the mark as shapes ────────────────────────────────────────────────────
# ('poly', [(x,y)…], fill, alpha)   ('circle', cx, cy, r, fill, alpha)
# fill: 'grad' (brand gradient, horizontal across the mark) | '#RRGGBB'

def trifold(x0=34.0, x3=74.0, top_hi=52.0, top_lo=56.0, height=24.0):
    """Three panels zig-zagging like a folded map: top corners alternate low/high."""
    w = (x3 - x0) / 3
    xs = [x0 + i * w for i in range(4)]
    tops = [top_lo, top_hi, top_lo, top_hi]
    return xs, tops, height


def dial_dots(cx=54.0, cy=58.0, r=27.0, n=7, a0=200.0, a1=340.0, rad=2.4):
    """The dial's dots on an arc above (cx, cy), orange → amber, left → right."""
    out = []
    for i in range(n):
        a = math.radians(a0 + (a1 - a0) * i / (n - 1))
        out.append(("circle", cx + r * math.cos(a), cy + r * math.sin(a), rad, mix(ORANGE_HEX, AMBER_HEX, i / (n - 1)), 1.0))
    return out


def panels(xs, tops, h, shade=0.30):
    shapes = []
    for i in range(3):
        quad = [(xs[i], tops[i]), (xs[i + 1], tops[i + 1]), (xs[i + 1], tops[i + 1] + h), (xs[i], tops[i] + h)]
        shapes.append(("poly", quad, "grad", 1.0))
        if i == 1:  # the middle panel sits in the fold's shadow
            shapes.append(("poly", quad, GROUND_HEX, shade))
    return shapes


def y_on(xs, tops, x, frac, h):
    """A point on the folded paper at horizontal x, `frac` of the way down the panel."""
    for i in range(3):
        if xs[i] <= x <= xs[i + 1] + 1e-9:
            t = (x - xs[i]) / (xs[i + 1] - xs[i])
            return tops[i] + (tops[i + 1] - tops[i]) * t + frac * h
    return tops[0] + frac * h


def route(xs, tops, h, pts, rad=1.9, end_ring=True):
    """Dots cut out of the paper along (x, frac) points; the last is a ring — the place."""
    shapes = []
    for j, (x, frac) in enumerate(pts):
        y = y_on(xs, tops, x, frac, h)
        if j == len(pts) - 1 and end_ring:
            shapes.append(("circle", x, y, 3.6, GROUND_HEX, 1.0))
            shapes.append(("circle", x, y, 1.6, "grad", 1.0))
        else:
            shapes.append(("circle", x, y, rad, GROUND_HEX, 1.0))
    return shapes


def dot_map(xs, tops, h, cols=4, rows=5, rad=1.45, fold_alpha=0.5):
    """The folded map drawn only in dots: a grid on each panel, the middle panel dimmer."""
    out = []
    for i in range(3):
        for c in range(cols):
            x = xs[i] + (xs[i + 1] - xs[i]) * (c + 0.5) / cols
            for r in range(rows):
                y = y_on(xs, tops, x, (r + 0.5) / rows, h)
                col = mix(ORANGE_HEX, AMBER_HEX, (x - xs[0]) / (xs[3] - xs[0]))
                out.append(("circle", x, y, rad, col, fold_alpha if i == 1 else 1.0))
    return out


PAPER_HEX = "#2A2019"      # the map's paper when the dots carry the colour
PAPER_FOLD_HEX = "#1D1712"


def grad_at(t):
    return mix(ORANGE_HEX, AMBER_HEX, max(0.0, min(1.0, t)))


def dark_panels(xs, tops, h):
    """The folded map in dark paper, so dots in the brand colours sit IN it."""
    out = []
    for i in range(3):
        quad = [(xs[i], tops[i]), (xs[i + 1], tops[i + 1]), (xs[i + 1], tops[i + 1] + h), (xs[i], tops[i] + h)]
        out.append(("poly", quad, PAPER_FOLD_HEX if i == 1 else PAPER_HEX, 1.0))
    return out


def outline_panels(xs, tops, h, w=2.2):
    """Each panel as a gradient outline: the gradient quad with a ground quad inset by w."""
    out = []
    for i in range(3):
        xa, xb = xs[i], xs[i + 1]
        quad = [(xa, tops[i]), (xb, tops[i + 1]), (xb, tops[i + 1] + h), (xa, tops[i] + h)]
        out.append(("poly", quad, "grad", 1.0))
        ia, ib = xa + w, xb - w
        ta, tb = y_on(xs, tops, ia, 0, h), y_on(xs, tops, ib, 0, h)
        inner = [(ia, ta + w * 1.1), (ib, tb + w * 1.1), (ib, tb + h - w * 1.1), (ia, ta + h - w * 1.1)]
        out.append(("poly", inner, GROUND_HEX, 1.0))
        if i == 1:
            out.append(("poly", inner, PAPER_FOLD_HEX, 1.0))
    return out


def colour_route(xs, tops, h, pts, rad=2.2, ring=True):
    """Route dots in the dial's colours, orange → amber along the way; the last a ring."""
    out = []
    n = len(pts)
    for j, (x, frac) in enumerate(pts):
        y = y_on(xs, tops, x, frac, h)
        col = grad_at(j / (n - 1))
        if j == n - 1 and ring:
            out.append(("circle", x, y, 3.9, col, 1.0))
            out.append(("circle", x, y, 1.9, PAPER_HEX, 1.0))
        else:
            out.append(("circle", x, y, rad, col, 1.0))
    return out


def street_grid(cx=54.0, cy=54.0, step=6.2, n=6, rad=1.25, path=None, r_safe=31.0):
    """A city drawn in dots: a dim grid of street corners inside the safe circle, and a
    route through it in the dial's colours that turns corners and ends in a ring."""
    path = path or []
    lit = {p: k for k, p in enumerate(path)}
    out = []
    half = (n - 1) / 2
    for gx in range(n):
        for gy in range(n):
            x, y = cx + (gx - half) * step, cy + (gy - half) * step
            if (x - cx) ** 2 + (y - cy) ** 2 > r_safe ** 2:
                continue
            if (gx, gy) in lit:
                continue
            out.append(("circle", x, y, rad, "#3B2F26", 1.0))
    for k, (gx, gy) in enumerate(path):
        x, y = cx + (gx - half) * step, cy + (gy - half) * step
        col = grad_at(k / (len(path) - 1))
        if k == len(path) - 1:
            out.append(("circle", x, y, 4.0, col, 1.0))
            out.append(("circle", x, y, 2.0, GROUND_HEX, 1.0))
        else:
            out.append(("circle", x, y, 2.3, col, 1.0))
    return out


def contours(cx=56.0, cy=56.0, rings=((9, 6, 7), (17, 12, 12), (25, 18, 17)), rad=1.7):
    """A height map in dots: rings of the dial's dots around a summit ring (the place)."""
    out = []
    for k, (rx, ry, n) in enumerate(rings):
        for i in range(n):
            a = 2 * math.pi * i / n + k * 0.35
            x, y = cx + rx * math.cos(a), cy + ry * math.sin(a)
            out.append(("circle", x, y, rad * (1 - 0.12 * k), grad_at((x - (cx - 25)) / 50), 1.0 - 0.22 * k))
    out.append(("circle", cx, cy, 3.6, grad_at(0.5), 1.0))
    out.append(("circle", cx, cy, 1.7, GROUND_HEX, 1.0))
    return out


def pin_poly(cx, cy, r, d, n=48):
    """A map pin: a round head of radius r centred (cx, cy), tip d below the centre."""
    phi = math.acos(r / d)
    a0, a1 = math.pi / 2 + phi, math.pi / 2 - phi + 2 * math.pi
    pts = [(cx + r * math.cos(a0 + (a1 - a0) * k / n), cy + r * math.sin(a0 + (a1 - a0) * k / n)) for k in range(n + 1)]
    return pts + [(cx, cy + d)]


def pin(tx, ty, r=7.0, d=13.0, hole=0.42, halo=1.8, hole_fill=GROUND_HEX, fill="grad"):
    """A pin whose tip sits on (tx, ty); a ground halo separates it from what it stands on."""
    cx, cy = tx, ty - d
    out = []
    if halo:
        out.append(("poly", pin_poly(cx, cy - halo * 0.2, r + halo, d + halo * 0.9), GROUND_HEX, 1.0))
    out.append(("poly", pin_poly(cx, cy, r, d), fill, 1.0))
    out.append(("circle", cx, cy, r * hole, hole_fill, 1.0))
    return out


def inside(pts, x, y):
    c = False
    j = len(pts) - 1
    for i in range(len(pts)):
        xi, yi = pts[i]; xj, yj = pts[j]
        if (yi > y) != (yj > y) and x < (xj - xi) * (y - yi) / (yj - yi) + xi:
            c = not c
        j = i
    return c


def dot_pin(cx=54.0, cy=42.0, r=19.0, d=38.0, step=4.3, rad=1.45):
    """A pin made only of dots in the dial's colours, its hole left empty, on a dotted ground."""
    poly = pin_poly(cx, cy, r, d)
    out = []
    y = cy - r + step / 2
    while y < cy + d:
        x = cx - r + step / 2
        while x < cx + r:
            if inside(poly, x, y) and (x - cx) ** 2 + (y - cy) ** 2 > (r * 0.42) ** 2:
                out.append(("circle", x, y, rad, grad_at((x - (cx - r)) / (2 * r)), 1.0))
            x += step
        y += step
    for k in range(10):   # the ground it stands on: an ellipse of dim dots
        a = 2 * math.pi * k / 10
        out.append(("circle", cx + 14 * math.cos(a), cy + d + 1 + 3.6 * math.sin(a), 1.0, "#4A3A2E", 1.0))
    return out


def spline(points, per=40):
    """Catmull-Rom through the points (ends doubled): a dense smooth polyline."""
    P = [points[0]] + list(points) + [points[-1]]
    out = []
    for i in range(1, len(P) - 2):
        p0, p1, p2, p3 = P[i - 1], P[i], P[i + 1], P[i + 2]
        for k in range(per):
            t = k / per
            t2, t3 = t * t, t * t * t
            out.append(tuple(0.5 * ((2 * p1[j]) + (-p0[j] + p2[j]) * t + (2 * p0[j] - 5 * p1[j] + 4 * p2[j] - p3[j]) * t2
                                    + (-p0[j] + 3 * p1[j] - 3 * p2[j] + p3[j]) * t3) for j in (0, 1)))
    out.append(points[-1])
    return out


def trail_to(points, spacing=7.2, lead=7.0, rad=2.2, max_dots=None):
    """eusync's rule: dots at EQUAL distances along one smooth path, counted back from its
    end (the pin's tip), so the last dot leads straight into it. One size, the dial's colours."""
    line = spline(points)
    cum = [0.0]
    for a, b in zip(line, line[1:]):
        cum.append(cum[-1] + math.dist(a, b))
    L = cum[-1]
    stops = []
    s = L - lead
    while s >= 0:
        stops.append(s)
        s -= spacing
        if max_dots and len(stops) >= max_dots:
            break
    stops.reverse()
    out = []
    j = 0
    for k, s in enumerate(stops):
        while cum[j + 1] < s:
            j += 1
        t = (s - cum[j]) / (cum[j + 1] - cum[j])
        x = line[j][0] + (line[j + 1][0] - line[j][0]) * t
        y = line[j][1] + (line[j + 1][1] - line[j][1]) * t
        out.append(("circle", x, y, rad, grad_at(k / max(1, len(stops) - 1)), 1.0))
    return out


def recentre(shapes, cx=54.0, cy=54.0):
    """Shift a mark so its bounding box is centred on (cx, cy)."""
    x0, y0, x1, y1 = bounds(shapes)
    dx, dy = cx - (x0 + x1) / 2, cy - (y0 + y1) / 2
    out = []
    for sh in shapes:
        if sh[0] == "poly":
            out.append(("poly", [(x + dx, y + dy) for x, y in sh[1]], sh[2], sh[3]))
        else:
            out.append(("circle", sh[1] + dx, sh[2] + dy, sh[3], sh[4], sh[5]))
    return out


ROUTE = [(39, 0.78), (45, 0.62), (51, 0.52), (57, 0.50), (63, 0.40), (69, 0.30)]


def variant_shapes(v):
    # Sized like euhome's house under its arc: the map rises into the arc, the arc's ends flank it.
    xs, tops, h = trifold(x0=35.5, x3=72.5, top_hi=46.0, top_lo=50.5, height=27.0)
    arc = dial_dots(cx=54.0, cy=56.0, r=27.0)
    if v == "A":   # folded map, the dial's dots over it (euhome's grammar), a dotted route through it
        return arc + panels(xs, tops, h) + route(xs, tops, h, [(40, 0.80), (45.5, 0.63), (51, 0.53), (57, 0.50), (62.5, 0.40), (68, 0.30)])
    if v == "B":   # folded map made only of dots, the dial's dots over it
        return arc + dot_map(xs, tops, h, rows=6)
    if v == "C":   # bigger folded map with a dotted route; no arc
        xs, tops, h = trifold(x0=31, x3=77, top_hi=40, top_lo=45, height=30)
        return panels(xs, tops, h) + route(xs, tops, h, [(36, 0.80), (42, 0.64), (48, 0.54), (54, 0.50), (60, 0.42), (66, 0.32), (72, 0.22)], rad=2.1)
    if v == "D":   # bigger folded map made only of dots; the route picked out in bright dots
        xs, tops, h = trifold(x0=31, x3=77, top_hi=40, top_lo=45, height=30)
        out = dot_map(xs, tops, h, cols=4, rows=6, rad=1.6, fold_alpha=0.45)
        return out
    big = trifold(x0=31, x3=77, top_hi=40, top_lo=45, height=30)
    big_route = [(36, 0.80), (42, 0.64), (48, 0.54), (54, 0.50), (60, 0.42), (66, 0.32), (72, 0.22)]
    if v == "E":   # C's map as gradient outlines; the route inside in the dial's colours
        xs, tops, h = big
        return outline_panels(xs, tops, h) + colour_route(xs, tops, h, [(37, 0.76), (43, 0.62), (49.5, 0.54), (54, 0.50), (58.5, 0.44), (65, 0.34), (71, 0.24)], rad=1.9)
    if v == "F":   # dark paper; the dial's seven dots laid across it as the road, arcing like the dial
        xs, tops, h = big
        pts = []
        for i in range(7):
            x = 36 + i * 6
            t = (x - 54) / 18
            pts.append((x, 0.78 - 0.42 * (1 - t * t)))
        return dark_panels(xs, tops, h) + colour_route(xs, tops, h, pts, rad=2.4, ring=False)
    if v == "G":   # C's paper in the gradient, the folds drawn as dots: the map is stitched by the dial
        xs, tops, h = big
        out = panels(xs, tops, h, shade=0.30) + route(xs, tops, h, big_route, rad=2.1)
        for i in (1, 2):   # dotted crease lines in ground colour
            for r in range(5):
                out.append(("circle", xs[i], y_on(xs, tops, xs[i], (r + 0.5) / 5, h), 0.9, GROUND_HEX, 0.9))
        return out
    if v == "H":   # a city in dots; the route turns corners in the dial's colours
        return street_grid(path=[(0, 4), (1, 4), (2, 4), (2, 3), (2, 2), (3, 2), (4, 2), (4, 1)])
    if v == "I":   # a height map in dots around the place
        return contours()
    pin_map = trifold(x0=27, x3=71, top_hi=50, top_lo=55, height=26)
    pin_route = [(32, 0.80), (38, 0.66), (44, 0.56), (50, 0.52), (56, 0.46), (62, 0.36)]
    if v == "J":   # C's map; the dotted route leads to a pin standing at its end
        xs, tops, h = pin_map
        tx, ty = 67.5, y_on(xs, tops, 67.5, 0.24, h)
        return panels(xs, tops, h) + route(xs, tops, h, pin_route, rad=2.0, end_ring=False) + pin(tx, ty, r=8.5, d=16)
    if v == "K":   # E's outline map; the route in the dial's colours leads to a gradient pin
        xs, tops, h = pin_map
        tx, ty = 67.5, y_on(xs, tops, 67.5, 0.24, h)
        return outline_panels(xs, tops, h) + colour_route(xs, tops, h, pin_route, rad=2.0, ring=False) + pin(tx, ty, r=8.5, d=16)
    if v == "L":   # a pin made only of dots
        return dot_pin()
    if v == "M":   # eumeter's composition: the pin sits in a bowl of the dial's seven dots
        out = []
        for i in range(7):
            a = math.radians(160 - 140 * i / 6)
            out.append(("circle", 54 + 27 * math.cos(a), 50 + 22 * math.sin(a), 2.6, grad_at(i / 6), 1.0))
        return out + pin(54, 66, r=11, d=21, halo=0)
    if v == "N":   # eusync's grammar: a trail of the dial's dots, growing, leads to the pin
        out = []
        p0, c, p1 = (25.0, 80.0), (40.0, 86.0), (56.0, 71.0)
        n = 6
        for i in range(n):
            t = i / (n - 1)
            x = (1 - t) ** 2 * p0[0] + 2 * (1 - t) * t * c[0] + t * t * p1[0]
            y = (1 - t) ** 2 * p0[1] + 2 * (1 - t) * t * c[1] + t * t * p1[1]
            out.append(("circle", x, y, 1.5 + 1.4 * t, grad_at(t), 1.0))
        return out + pin(65, 68, r=12, d=23, halo=0)
    if v in ("R", "S"):   # N's trail meandering like the map's route: climb, level, climb
        if v == "R":   # the map's route shape (A/C), lifted off the paper
            pts = [(21, 87), (27, 80), (34, 77), (41, 77.5), (48, 75), (53, 69.5), (58, 66)]
        else:          # a looser wander that swings below and back
            pts = []
            for i in range(7):
                t = i / 6
                pts.append((20 + 38 * t, 80 - 13 * t + 6.5 * math.sin(2 * math.pi * 1.15 * t)))
        n = len(pts)
        out = [("circle", x, y, 1.5 + 1.3 * k / (n - 1), grad_at(k / (n - 1)), 1.0) for k, (x, y) in enumerate(pts)]
        return out + pin(66, 66, r=12, d=23, halo=0)
    if "-" in v:   # half the dots: "-sparse" doubles the spacing, "-short" keeps only the last stretch
        base, mode = v.split("-")
        tip = {"N": (65.0, 68.0), "R": (65.0, 66.0)}.get(base, (65.0, 67.0))
        way = {
            "N": [(25, 80), (36, 84.5), (48, 80), tip],
            "R": [(21, 87), (27, 80), (34, 77), (41, 77.5), (48, 75), (55, 71), tip],
            "T": [(16, 70), (24, 79), (35, 82), (46, 82), (56, 78), tip],
            "U": [(15, 80), (22, 72), (31, 71), (39, 78), (48, 84), (57, 80), tip],
        }[base]
        full = len(trail_to(way, lead=6.5))
        if mode == "sparse":
            dots = trail_to(way, spacing=12.5, lead=7.5, rad=2.4)
        else:
            dots = trail_to(way, lead=6.5, rad=2.4, max_dots=max(3, (full + 1) // 2))
        return recentre(dots + pin(tip[0], tip[1], r=12, d=23, halo=0))
    if v in ("T", "U"):   # R made smooth and a bit windier, evenly spaced into the pin's tip
        tip = (65.0, 67.0)
        if v == "T":   # one easy sag, then up into the tip
            way = [(16, 70), (24, 79), (35, 82), (46, 82), (56, 78), tip]
        else:          # a rise, a sag, then up into the tip
            way = [(15, 80), (22, 72), (31, 71), (39, 78), (48, 84), (57, 80), tip]
        return trail_to(way, lead=6.5) + pin(tip[0], tip[1], r=12, d=23, halo=0)
    if v == "O":   # K, with every dot kept clear of the folds (two per panel, centred in it)
        xs, tops, h = pin_map
        tx, ty = 67.5, y_on(xs, tops, 67.5, 0.24, h)
        pts = [(31.8, 0.80), (36.6, 0.70), (47.0, 0.60), (51.2, 0.52), (61.3, 0.42)]
        return outline_panels(xs, tops, h) + colour_route(xs, tops, h, pts, rad=1.8, ring=False) + pin(tx, ty, r=8.5, d=16)
    if v in ("P", "Q"):   # the dial's dots ring the pin's drop point; the pin hides the back of the ring
        tx, ty, rx, ry, n, rad = (54.0, 68.0, 25.0, 9.5, 8, 2.5) if v == "P" else (54.0, 65.0, 22.0, 16.0, 13, 2.2)
        out = []
        for i in range(n):
            a = math.pi / 2 + 2 * math.pi * i / n
            x, y = tx + rx * math.cos(a), ty + ry * math.sin(a)
            out.append(("circle", x, y, rad, grad_at((x - (tx - rx)) / (2 * rx)), 1.0))
        return out + pin(tx, ty, r=11, d=21, halo=2.2)
    raise SystemExit(f"unknown variant {v}")


VARIANTS = ["A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K", "L", "M", "N", "O", "P", "Q", "R", "S", "T", "U"]


def extent(shapes):
    xs = []
    for s in shapes:
        if s[0] == "poly":
            xs += [p[0] for p in s[1]]
        else:
            xs += [s[1] - s[3], s[1] + s[3]]
    return min(xs), max(xs)


# ── cairo ─────────────────────────────────────────────────────────────────
def brand_gradient(x0, x1, y=54):
    g = cairo.LinearGradient(x0, y, x1, y)
    g.add_color_stop_rgb(0.0, *hex_rgb(ORANGE_HEX))
    g.add_color_stop_rgb(0.55, *hex_rgb("#FD7838"))
    g.add_color_stop_rgb(1.0, *hex_rgb(AMBER_HEX))
    return g


def draw_shapes(ctx, shapes):
    gx0, gx1 = extent(shapes)
    for s in shapes:
        ctx.new_path()
        if s[0] == "poly":
            _, pts, fill, alpha = s
            ctx.move_to(*pts[0])
            for p in pts[1:]:
                ctx.line_to(*p)
            ctx.close_path()
        else:
            _, cx, cy, r, fill, alpha = s
            ctx.arc(cx, cy, r, 0, 2 * math.pi)
        if fill == "grad":
            ctx.save()
            ctx.clip()
            ctx.set_source(brand_gradient(gx0, gx1))
            ctx.paint_with_alpha(alpha)
            ctx.restore()
        else:
            ctx.set_source_rgba(*hex_rgb(fill), alpha)
            ctx.fill()


def rounded_rect(ctx, x, y, w, h, r):
    ctx.new_sub_path()
    ctx.arc(x + w - r, y + r, r, -math.pi / 2, 0)
    ctx.arc(x + w - r, y + h - r, r, 0, math.pi / 2)
    ctx.arc(x + r, y + h - r, r, math.pi / 2, math.pi)
    ctx.arc(x + r, y + r, r, math.pi, 3 * math.pi / 2)
    ctx.close_path()


def render(shapes, px, ground=True, rounded=0.0, zoom=1.0):
    surf = cairo.ImageSurface(cairo.FORMAT_ARGB32, px, px)
    ctx = cairo.Context(surf)
    if ground:
        if rounded > 0:
            rounded_rect(ctx, 0, 0, px, px, px * rounded)
            ctx.clip()
        ctx.set_source_rgb(*hex_rgb(GROUND_HEX))
        ctx.paint()
    s = px / 108.0 * zoom  # zoom > 1 for web icons, which have no adaptive-icon safe zone
    ctx.translate(px / 2, px / 2)
    ctx.scale(s, s)
    ctx.translate(-54, -54)
    draw_shapes(ctx, shapes)
    return surf


# ── SVG + Android vector from the same shapes ─────────────────────────────
def f(v):
    return f"{v:.2f}"


def shape_path(s):
    if s[0] == "poly":
        return "M" + " L".join(f"{f(x)},{f(y)}" for x, y in s[1]) + " Z"
    cx, cy, r = s[1], s[2], s[3]
    return f"M{f(cx - r)},{f(cy)} a{f(r)},{f(r)} 0 1,0 {f(2 * r)},0 a{f(r)},{f(r)} 0 1,0 -{f(2 * r)},0 Z"


def fill_alpha(s):
    return (s[2], s[3]) if s[0] == "poly" else (s[4], s[5])


def bounds(shapes):
    xs, ys = [], []
    for s in shapes:
        if s[0] == "poly":
            xs += [p[0] for p in s[1]]; ys += [p[1] for p in s[1]]
        else:
            xs += [s[1] - s[3], s[1] + s[3]]; ys += [s[2] - s[3], s[2] + s[3]]
    return min(xs), min(ys), max(xs), max(ys)


def write_svg(path, shapes, tight=False):
    """tight=True crops the viewBox to the mark (a square with a small margin) for small UI uses."""
    gx0, gx1 = extent(shapes)
    vb = "0 0 108 108"
    if tight:
        x0, y0, x1, y1 = bounds(shapes)
        side = max(x1 - x0, y1 - y0) * 1.08
        cx, cy = (x0 + x1) / 2, (y0 + y1) / 2
        vb = f"{f(cx - side / 2)} {f(cy - side / 2)} {f(side)} {f(side)}"
    body = []
    for s in shapes:
        fill, alpha = fill_alpha(s)
        op = f' fill-opacity="{alpha:.2f}"' if alpha < 1 else ""
        body.append(f'  <path d="{shape_path(s)}" fill="{"url(#g)" if fill == "grad" else fill}"{op}/>')
    svg = f"""<?xml version="1.0" encoding="UTF-8"?>
<!-- eumaps mark: a pin with a trail of the dial's dots leading into its tip. Brand gradient LogoOrange → LogoAmber;
     108-unit adaptive-icon space. Built by art/build_icon.py -->
<svg xmlns="http://www.w3.org/2000/svg" viewBox="{vb}" width="108" height="108">
  <defs>
    <linearGradient id="g" gradientUnits="userSpaceOnUse" x1="{f(gx0)}" y1="54" x2="{f(gx1)}" y2="54">
      <stop offset="0" stop-color="{ORANGE_HEX}"/>
      <stop offset="0.55" stop-color="#FD7838"/>
      <stop offset="1" stop-color="{AMBER_HEX}"/>
    </linearGradient>
  </defs>
{chr(10).join(body)}
</svg>
"""
    with open(path, "w") as fh:
        fh.write(svg)


def write_android_vector(path, shapes):
    gx0, gx1 = extent(shapes)
    parts = []
    for s in shapes:
        fill, alpha = fill_alpha(s)
        a = f'\n        android:fillAlpha="{alpha:.2f}"' if alpha < 1 else ""
        if fill == "grad":
            parts.append(f"""    <path android:pathData="{shape_path(s)}"{a}>
        <aapt:attr name="android:fillColor">
            <gradient android:type="linear"
                android:startX="{f(gx0)}" android:startY="54" android:endX="{f(gx1)}" android:endY="54"
                android:startColor="{ORANGE_HEX}" android:endColor="{AMBER_HEX}" />
        </aapt:attr>
    </path>""")
        else:
            parts.append(f'    <path android:fillColor="{fill}"{a}\n        android:pathData="{shape_path(s)}" />')
    xml = f"""<?xml version="1.0" encoding="utf-8"?>
<!-- The eumaps mark, in the family's parts: a pin in the brand gradient
     (LogoOrange → LogoAmber) with a trail of the dial's dots leading into its
     tip, eusync's trail grammar. Built by
     eumaps/art/build_icon.py — also the launcher mark of eumaps for Android. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
{chr(10).join(parts)}
</vector>
"""
    with open(path, "w") as fh:
        fh.write(xml)


# ── drawing a sibling's CURRENT Android vector foreground ─────────────────
ANDROID = "{http://schemas.android.com/apk/res/android}"
AAPT = "{http://schemas.android.com/aapt}"
TOKEN_RE = re.compile(r"[MmLlHhVvAaZzCcQq]|[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?")


def svg_arc(ctx, x1, y1, rx, ry, phi, large, sweep, x2, y2):
    """SVG elliptical arc (endpoint form) → cairo."""
    if rx == 0 or ry == 0:
        ctx.line_to(x2, y2)
        return
    phi = math.radians(phi)
    cp, sp = math.cos(phi), math.sin(phi)
    dx, dy = (x1 - x2) / 2, (y1 - y2) / 2
    x1p, y1p = cp * dx + sp * dy, -sp * dx + cp * dy
    rx, ry = abs(rx), abs(ry)
    lam = x1p ** 2 / rx ** 2 + y1p ** 2 / ry ** 2
    if lam > 1:
        rx, ry = rx * math.sqrt(lam), ry * math.sqrt(lam)
    num = rx ** 2 * ry ** 2 - rx ** 2 * y1p ** 2 - ry ** 2 * x1p ** 2
    den = rx ** 2 * y1p ** 2 + ry ** 2 * x1p ** 2
    co = math.sqrt(max(0.0, num / den)) if den else 0.0
    if large == sweep:
        co = -co
    cxp, cyp = co * rx * y1p / ry, -co * ry * x1p / rx
    cx = cp * cxp - sp * cyp + (x1 + x2) / 2
    cy = sp * cxp + cp * cyp + (y1 + y2) / 2

    def ang(ux, uy, vx, vy):
        return math.atan2(ux * vy - uy * vx, ux * vx + uy * vy)

    t1 = ang(1, 0, (x1p - cxp) / rx, (y1p - cyp) / ry)
    dt = ang((x1p - cxp) / rx, (y1p - cyp) / ry, (-x1p - cxp) / rx, (-y1p - cyp) / ry)
    if not sweep and dt > 0:
        dt -= 2 * math.pi
    elif sweep and dt < 0:
        dt += 2 * math.pi
    ctx.save()
    ctx.translate(cx, cy)
    ctx.rotate(phi)
    ctx.scale(rx, ry)
    (ctx.arc if dt > 0 else ctx.arc_negative)(0, 0, 1, t1, t1 + dt)
    ctx.restore()


def path_data(ctx, d):
    toks = TOKEN_RE.findall(d)
    i, cmd = 0, None
    x = y = sx = sy = 0.0

    def num():
        nonlocal i
        v = float(toks[i])
        i += 1
        return v

    while i < len(toks):
        if re.match(r"[A-Za-z]", toks[i]):
            cmd = toks[i]
            i += 1
            if cmd in "Zz":
                ctx.close_path()
                x, y = sx, sy
                continue
        rel, c = cmd.islower(), cmd.upper()
        if c == "M":
            nx, ny = num(), num()
            x, y = (x + nx, y + ny) if rel else (nx, ny)
            ctx.move_to(x, y)
            sx, sy = x, y
            cmd = "l" if rel else "L"
        elif c == "L":
            nx, ny = num(), num()
            x, y = (x + nx, y + ny) if rel else (nx, ny)
            ctx.line_to(x, y)
        elif c == "H":
            nx = num()
            x = x + nx if rel else nx
            ctx.line_to(x, y)
        elif c == "V":
            ny = num()
            y = y + ny if rel else ny
            ctx.line_to(x, y)
        elif c == "A":
            rx, ry, phi, la, sw, nx, ny = (num() for _ in range(7))
            ex, ey = (x + nx, y + ny) if rel else (nx, ny)
            svg_arc(ctx, x, y, rx, ry, phi, int(la), int(sw), ex, ey)
            x, y = ex, ey
        elif c == "C":
            a = [num() for _ in range(6)]
            if rel:
                a = [a[k] + (x if k % 2 == 0 else y) for k in range(6)]
            ctx.curve_to(*a)
            x, y = a[4], a[5]
        elif c == "Q":
            qx, qy, nx, ny = (num() for _ in range(4))
            if rel:
                qx, qy, nx, ny = qx + x, qy + y, nx + x, ny + y
            ctx.curve_to(x + 2 / 3 * (qx - x), y + 2 / 3 * (qy - y), nx + 2 / 3 * (qx - nx), ny + 2 / 3 * (qy - ny), nx, ny)
            x, y = nx, ny
        else:
            raise ValueError(f"path command {cmd} not supported")


def draw_android_vector(ctx, xml_path):
    """Draw an Android <vector> (paths, solid or linear-gradient fills) scaled to 108 units."""
    root = ET.parse(xml_path).getroot()
    vw, vh = float(root.get(ANDROID + "viewportWidth")), float(root.get(ANDROID + "viewportHeight"))
    ctx.save()
    ctx.scale(108 / vw, 108 / vh)
    for p in root.iter("path"):
        ctx.new_path()
        path_data(ctx, p.get(ANDROID + "pathData"))
        ctx.set_fill_rule(cairo.FILL_RULE_EVEN_ODD if p.get(ANDROID + "fillType") == "evenOdd" else cairo.FILL_RULE_WINDING)
        alpha = float(p.get(ANDROID + "fillAlpha", "1"))
        source = None
        for attr in p.iter(AAPT + "attr"):
            g = attr.find("gradient")
            if g is not None:
                source = cairo.LinearGradient(*(float(g.get(ANDROID + k)) for k in ("startX", "startY", "endX", "endY")))
                source.add_color_stop_rgba(0, *hex_rgb(g.get(ANDROID + "startColor")), alpha)
                if g.get(ANDROID + "centerColor"):
                    source.add_color_stop_rgba(0.5, *hex_rgb(g.get(ANDROID + "centerColor")), alpha)
                source.add_color_stop_rgba(1, *hex_rgb(g.get(ANDROID + "endColor")), alpha)
        if source is None and p.get(ANDROID + "fillColor"):
            source = cairo.SolidPattern(*hex_rgb(p.get(ANDROID + "fillColor")), alpha)
        if source is None:
            continue
        ctx.set_source(source)
        ctx.fill()
    ctx.restore()


def sibling_sources(repo_root):
    """Each sibling's live launcher foreground (108-unit space), in family order."""
    res = lambda app, *p: os.path.join(repo_root, app, "src", "main", "res", *p)
    return [
        ("eumeter", res("app", "mipmap-xxxhdpi", "ic_launcher_foreground.png")),
        ("eusync", res("eusync", "drawable", "ic_launcher_foreground.xml")),
        ("euhome", res("euhome", "drawable", "ic_launcher_foreground.xml")),
    ]


def draw_tile(ctx, x, y, tile, source=None, shapes=None):
    """A launcher tile: deep ground, rounded, the 108-unit foreground filling it."""
    ctx.save()
    rounded_rect(ctx, x, y, tile, tile, tile * 0.22)
    ctx.clip()
    ctx.set_source_rgb(*hex_rgb(GROUND_HEX))
    ctx.paint()
    ctx.translate(x, y)
    ctx.scale(tile / 108, tile / 108)
    if shapes is not None:
        draw_shapes(ctx, shapes)
    elif source and source.endswith(".xml") and os.path.exists(source):
        draw_android_vector(ctx, source)
    elif source and os.path.exists(source):
        img = cairo.ImageSurface.create_from_png(source)
        ctx.scale(108 / img.get_width(), 108 / img.get_height())
        ctx.set_source_surface(img, 0, 0)
        ctx.paint()
    ctx.restore()


def family_preview(out, shapes, repo_root):
    tile, gap, pad = 300, 40, 40
    sibs = sibling_sources(repo_root)
    n = len(sibs) + 1
    surf = cairo.ImageSurface(cairo.FORMAT_ARGB32, pad * 2 + tile * n + gap * (n - 1), pad * 2 + tile)
    ctx = cairo.Context(surf)
    ctx.set_source_rgb(*hex_rgb("#1C1815"))
    ctx.paint()
    x = pad
    for _, src in sibs:
        draw_tile(ctx, x, pad, tile, source=src)
        x += tile + gap
    draw_tile(ctx, x, pad, tile, shapes=shapes)
    surf.write_to_png(out)


def sheet(out, repo_root, variants=None, cols=5):
    """Every candidate large, then at launcher size beside the live euhome tile; wraps into rows."""
    variants = variants or VARIANTS
    big, small, gap = 260, 72, 30
    cell_h = big + gap + small + 28 + gap
    cols = min(cols, len(variants))
    rows = (len(variants) + cols - 1) // cols
    W = gap + (big + gap) * cols
    H = gap + cell_h * rows
    surf = cairo.ImageSurface(cairo.FORMAT_ARGB32, W, H)
    ctx = cairo.Context(surf)
    ctx.set_source_rgb(*hex_rgb("#1C1815"))
    ctx.paint()
    euhome = sibling_sources(repo_root)[2][1]
    for i, v in enumerate(variants):
        x = gap + (i % cols) * (big + gap)
        y = gap + (i // cols) * cell_h
        draw_tile(ctx, x, y, big, shapes=variant_shapes(v))
        draw_tile(ctx, x + big / 2 - small - 6, y + big + gap, small, shapes=variant_shapes(v))
        draw_tile(ctx, x + big / 2 + 6, y + big + gap, small, source=euhome)
        ctx.set_source_rgb(*hex_rgb("#9A8878"))
        ctx.set_font_size(20)
        ext = ctx.text_extents(v)
        ctx.move_to(x + big / 2 - ext.width / 2, y + big + gap + small + 24)
        ctx.show_text(v)
    surf.write_to_png(out)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--variant", default="R-short")  # chosen 2026-10-30
    ap.add_argument("--out", default=os.path.dirname(os.path.abspath(__file__)))
    ap.add_argument("--web", default=None)
    ap.add_argument("--sheet", default=None)
    ap.add_argument("--only", default=None)  # e.g. K,N,O,M,P,Q
    args = ap.parse_args()
    here = os.path.dirname(os.path.abspath(__file__))
    repo_root = os.path.abspath(os.path.join(here, "..", ".."))
    if args.sheet:
        sheet(args.sheet, repo_root, args.only.split(",") if args.only else None)
        print("sheet:", args.sheet)
        return
    shapes = variant_shapes(args.variant)
    os.makedirs(args.out, exist_ok=True)
    render(shapes, 1024).write_to_png(os.path.join(args.out, "eumaps-icon.png"))
    render(shapes, 1024, rounded=0.18).write_to_png(os.path.join(args.out, "eumaps-icon-masked.png"))
    write_svg(os.path.join(args.out, "eumaps-mark.svg"), shapes)
    write_android_vector(os.path.join(args.out, "ic_launcher_foreground.xml"), shapes)
    app_res = os.path.join(repo_root, "eumaps", "android", "src", "main", "res", "drawable")
    if os.path.isdir(app_res):   # the Android app's launcher mark is this same vector
        write_android_vector(os.path.join(app_res, "ic_launcher_foreground.xml"), shapes)
    family_preview(os.path.join(args.out, "family-preview.png"), shapes, repo_root)
    if args.web:
        os.makedirs(args.web, exist_ok=True)
        render(shapes, 512).write_to_png(os.path.join(args.web, "maskable-512.png"))
        render(shapes, 512, rounded=0.18, zoom=1.25).write_to_png(os.path.join(args.web, "icon-512.png"))
        render(shapes, 192, rounded=0.18, zoom=1.25).write_to_png(os.path.join(args.web, "icon-192.png"))
        render(shapes, 180, zoom=1.25).write_to_png(os.path.join(args.web, "apple-touch-icon.png"))
        render(shapes, 64, rounded=0.22, zoom=1.35).write_to_png(os.path.join(args.web, "favicon-64.png"))
        write_svg(os.path.join(args.web, "mark.svg"), shapes, tight=True)
    print("wrote", args.out)


if __name__ == "__main__":
    main()
