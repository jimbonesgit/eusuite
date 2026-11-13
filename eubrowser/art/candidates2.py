"""eubrowser mark, round 2 (2026-11-13). Jim: B (the swing-by round a wire
globe) and D (a planet with the dots in orbit) are both excellent — more
versions of each. Round 1's D let the front dots merge into the disc; here
a dot crossing the disc sits in its own cut-out, and a dot that would
straddle the rim is left out (the orbit visibly passes the limb).

    python3 candidates2.py
    python3 ../../euview/art/family_sheet.py <repo> <this dir> B2,B3,B4,B5,B6 family-sheet-2b.png
    python3 ../../euview/art/family_sheet.py <repo> <this dir> D2,D3,D4,D5,D6 family-sheet-2d.png
"""
import math, os, importlib.util, contextlib, io
here = os.path.dirname(os.path.abspath(__file__))
def load(n, d=here):
    spec = importlib.util.spec_from_file_location(n, os.path.join(d, n + ".py")); m = importlib.util.module_from_spec(spec)
    with contextlib.redirect_stdout(io.StringIO()): spec.loader.exec_module(m)
    return m
c1 = load("candidates"); c4 = c1.c4
grad, wrap, dot, ell, globe, on_circle = c1.grad, c1.wrap, c1.dot, c1.ell, c1.globe, c1.on_circle

def orbit(cx, cy, R, rx, ry, tilt, n, back=1.7, front=2.7, phase=0.0, grow=False, front_only=False, a_from=0.0, a_to=360.0):
    """Dots on a tilted ellipse about (cx,cy). Returns (dots, halos): a front
    dot over the disc gets a halo (a hole cut in the disc); back dots hidden
    by the disc and dots straddling its rim are dropped. grow: the dots swell
    along the path (takeoff) instead of by depth."""
    dots, halos = [], []; t = math.radians(tilt); gap = 1.5
    for i in range(n):
        f = (i + phase) / n; a = math.radians(a_from + (a_to - a_from) * f)
        u, v = rx * math.cos(a), ry * math.sin(a)
        x, y = cx + u * math.cos(t) - v * math.sin(t), cy + u * math.sin(t) + v * math.cos(t)
        is_front = math.sin(a) > 0
        if front_only and not is_front: continue
        rad = (back + (front - back) * i / (n - 1)) if grow else (front if is_front else back)
        d = math.hypot(x - cx, y - cy)
        if d - rad > R + gap * 0.6: dots.append(dot(x, y, rad)); continue      # clear of the disc
        if not is_front: continue                                              # behind it
        if R > 0 and d + rad + gap < R: dots.append(dot(x, y, rad)); halos.append(ell(x, y, rad + gap, rad + gap, 8))
    return dots, halos
def planet(cx, cy, R, **o):
    dots, halos = orbit(cx, cy, R, **o)
    return grad(ell(cx, cy, R, R) + " " + " ".join(halos), cx - R, cx + R) + "\n" + "\n".join(dots)

V = {}
# ── B: the swing-by ──
# B2 — fewer, larger dots (they carry at launcher size).
V['B2'] = wrap(globe(54, 54, 17.5) + "\n" + "\n".join(on_circle(54, 54, 27.5, 165, -30, 6, 1.7, 3.6)))
# B3 — the globe with its parallels, the swing-by longer: nearly all the way round.
V['B3'] = wrap(globe(54, 54, 16.5, 3.2, lats=True) + "\n" + "\n".join(on_circle(54, 54, 27, 235, -40, 10, 1.4, 3.2)))
# B4 — a spiral: the dots leave the globe's rim and wind outward as they grow.
def spiral(cx, cy, r0, r1, a0, a1, n, d0, d1):
    out = []
    for i in range(n):
        f = i / (n - 1); a = math.radians(a0 + (a1 - a0) * f); r = r0 + (r1 - r0) * f
        out.append(dot(cx + r * math.cos(a), cy + r * math.sin(a), d0 + (d1 - d0) * f))
    return out
V['B4'] = wrap(globe(52, 56, 16) + "\n" + "\n".join(spiral(52, 56, 21, 30, 150, -45, 7, 1.5, 3.3)))
# B5 — the swing-by over the TOP instead (in from the left, over, away down-right): the dial's arc, set in motion.
V['B5'] = wrap(globe(54, 56, 17.5) + "\n" + "\n".join(on_circle(54, 56, 27.5, 190, 388, 8, 1.5, 3.2)))
# B6 — heavier globe, three big dots only: the quietest telling.
V['B6'] = wrap(globe(52, 55, 18, 4.4) + "\n" + "\n".join(on_circle(52, 55, 29, 80, -25, 4, 2.0, 3.8)))

# ── D: the planet ──
# D2 — round 1's D, clean: front dots in their own cut-outs, depth by size.
V['D2'] = wrap(planet(54, 54, 15.5, rx=30, ry=10.5, tilt=-22, n=16, phase=0.5))
# D3 — fewer, bigger dots; steeper tilt.
V['D3'] = wrap(planet(54, 54, 16, rx=29.5, ry=11.5, tilt=-30, n=11, back=2.0, front=3.2, phase=0.5))
# D4 — the takeoff as an orbit: the dots GROW the whole way round, from behind the planet to the front.
V['D4'] = wrap(planet(54, 54, 15.5, rx=30, ry=11, tilt=-24, n=13, back=1.3, front=3.3, grow=True, a_from=200, a_to=520))
# D5 — the wire globe as the planet (B and D together): nothing hidden but what the globe's rim covers.
d5, _ = orbit(54, 54, 15.5, rx=30, ry=10.5, tilt=-22, n=14, back=1.8, front=2.8, phase=0.5)
V['D5'] = wrap(globe(54, 54, 15.5, 3.3) + "\n" + "\n".join(d5))
# D6 — a bigger planet, the orbit only in FRONT: a band of dots across its face and out past both limbs.
V['D6'] = wrap(planet(54, 54, 19, rx=30.5, ry=9, tilt=-20, n=18, front=2.6, phase=0.5, front_only=True))

for k, v in V.items():
    cen = c4._centre(v); r = c4._reach(v, cen); xml = c4._scale(v, min(1.0, 31.5 / r), cen)
    open(os.path.join(here, f"mark-{k}.xml"), "w").write(xml); print(k, "reach", round(r, 1), "->", round(c4._reach(xml), 1))
