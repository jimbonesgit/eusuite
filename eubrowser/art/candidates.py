"""eubrowser mark, round 1 (2026-11-13). The browser of the family — built
on Firefox, so the mark must be the FAMILY's and nothing of Firefox's (no
fox, no flame round a globe: its name and logo are Mozilla's trademarks).
Family parts only: LogoOrange → LogoAmber, the dial's dots, flat on the
deep ground, inside the adaptive safe zone. Helpers from euview/art.

    python3 candidates.py
    python3 ../../euview/art/family_sheet.py <repo> <this dir> A,B,C,D,E family-sheet.png
"""
import math, os, importlib.util, contextlib, io
here = os.path.dirname(os.path.abspath(__file__))
art = os.path.join(here, "..", "..", "euview", "art")
def load(n):
    spec = importlib.util.spec_from_file_location(n, os.path.join(art, n + ".py")); m = importlib.util.module_from_spec(spec)
    with contextlib.redirect_stdout(io.StringIO()): spec.loader.exec_module(m)
    return m
c3 = load("candidates3"); c4 = load("candidates4")
solid, grad, wrap, dot, arcdots, takeoff = c3.solid, c3.grad, c3.wrap, c3.dot, c3.arcdots, c3.takeoff

def ell(cx, cy, rx, ry, n=12):
    """A closed ellipse in M/Q only (the fitting helpers read M, L, Q and a)."""
    k = 1 / math.cos(math.pi / n); d = f"M{cx + rx:.2f},{cy:.2f}"
    for i in range(n):
        m = (i + 0.5) * 2 * math.pi / n; e = (i + 1) * 2 * math.pi / n
        d += f" Q{cx + rx * k * math.cos(m):.2f},{cy + ry * k * math.sin(m):.2f} {cx + rx * math.cos(e):.2f},{cy + ry * math.sin(e):.2f}"
    return d + " Z"
def ring(cx, cy, rx, ry, w): return ell(cx, cy, rx, ry) + " " + ell(cx, cy, rx - w, ry - w)
def bar(x0, y0, x1, y1): return f"M{x0:.2f},{y0:.2f} L{x1:.2f},{y0:.2f} L{x1:.2f},{y1:.2f} L{x0:.2f},{y1:.2f} Z"
def rrect(x0, y0, x1, y1, r):
    return (f"M{x0 + r},{y0} L{x1 - r},{y0} Q{x1},{y0} {x1},{y0 + r} L{x1},{y1 - r} Q{x1},{y1} {x1 - r},{y1} "
            f"L{x0 + r},{y1} Q{x0},{y1} {x0},{y1 - r} L{x0},{y0 + r} Q{x0},{y0} {x0 + r},{y0} Z")

def globe(cx, cy, R, w=3.6, lats=False):
    """A wire globe: rim, one meridian, the equator (and two parallels) — each
    its own path on the SAME gradient, so the crossings stay filled."""
    g = lambda d: grad(d, cx - R, cx + R)
    parts = [g(ring(cx, cy, R, R, w)), g(ring(cx, cy, R * 0.46, R - w * 0.3, w * 0.9)), g(bar(cx - R + w / 2, cy - w * 0.45, cx + R - w / 2, cy + w * 0.45))]
    if lats:
        for s in (-1, 1):
            y = cy + s * R * 0.52; h = math.sqrt(R * R - (R * 0.52) ** 2) - w / 2
            parts.append(g(bar(cx - h, y - w * 0.36, cx + h, y + w * 0.36)))
    return "\n".join(parts)

def on_circle(cx, cy, r, a0, a1, n, r0, r1):
    out = []
    for i in range(n):
        a = math.radians(a0 + (a1 - a0) * i / (n - 1))
        out.append(dot(cx + r * math.cos(a), cy + r * math.sin(a), r0 + (r1 - r0) * i / (n - 1)))
    return out

V = {}
# A — the dial, become the world: a wire globe with the dial's dots in their arc over it (eumeter's own composition).
V['A'] = wrap(globe(54, 60, 19) + "\n" + "\n".join(arcdots(54, 60, 27.5, 205, 335, 7, 2.4)))
# B — a swing-by: the dots come in under the globe and leave up to the right, growing (eusync's takeoff, as an orbit).
V['B'] = wrap(globe(54, 54, 17.5) + "\n" + "\n".join(on_circle(54, 54, 27, 172, -28, 8, 1.5, 3.1)))
# C — a window: one page in the gradient with the address bar cut out of it, the dial's dots where a window keeps its buttons.
V['C'] = wrap(grad(rrect(27, 41, 81, 80, 6) + " " + rrect(33, 47, 75, 54, 3.5), 27, 81)
              + "\n" + "\n".join(dot(x, 33, 2.9) for x in (31, 40, 49)))
# D — a planet: a plain disc in the gradient, the dots in a tilted orbit round it, small behind and large in front.
def orbit(cx, cy, R, rx, ry, tilt, n):
    out = []; t = math.radians(tilt)
    for i in range(n):
        a = 2 * math.pi * i / n; u, v = rx * math.cos(a), ry * math.sin(a)
        x, y = cx + u * math.cos(t) - v * math.sin(t), cy + u * math.sin(t) + v * math.cos(t)
        front = math.sin(a) > 0
        if not front and math.hypot(x - cx, y - cy) < R + 2.6: continue      # behind the disc
        out.append(dot(x, y, 2.7 if front else 1.7))
    return out
V['D'] = wrap(grad(ell(54, 54, 15, 15), 39, 69) + "\n" + "\n".join(orbit(54, 54, 15, 30, 10.5, -22, 16)))
# E — looking things up: a lens whose glass is the globe, the dial's dots in an arc round its far side.
h = "M61.2,66.0 L66.0,61.2 L78.4,73.6 Q80.8,76.0 78.4,78.4 Q76.0,80.8 73.6,78.4 Z"
V['E'] = wrap(globe(49, 49, 17, 3.4) + "\n" + grad(h, 32, 80) + "\n" + "\n".join(arcdots(49, 49, 25.5, 172, 300, 6, 2.3)))

for k, v in V.items():
    cen = c4._centre(v); r = c4._reach(v, cen); xml = c4._scale(v, min(1.0, 31.5 / r), cen)
    open(os.path.join(here, f"mark-{k}.xml"), "w").write(xml); print(k, "reach", round(r, 1), "->", round(c4._reach(xml), 1))
