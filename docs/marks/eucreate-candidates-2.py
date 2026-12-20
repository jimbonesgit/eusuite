"""eucreate mark candidates, round 2 (2026-12-20): C1 with room between its dots.

Jim, 2026-12-20: "option 1 is best so far but dots are too close together, can be spaced a bit more like similar spacing
to other apps like eumaps for example". eumaps' trail: the clear space between two dots is one dot across (centres 1.5 x
the two radii's sum apart), and the last dot stands the same way off the pin's tip. The same rule here.

  python3 docs/marks/eucreate-candidates-2.py    ->  eucreate-candidates-2.svg/.png, eucreate/mark-<name>.xml and -512.png
"""
import importlib.util, math, os

HERE = os.path.dirname(os.path.abspath(__file__))
def load(name, f):
    s = importlib.util.spec_from_file_location(name, os.path.join(HERE, f)); m = importlib.util.module_from_spec(s); s.loader.exec_module(m); return m
R1 = load('eucreate_1', 'eucreate-candidates.py'); M = R1.M
dot, quad = M.dot, M.quad


def brush(at, deg, k=1.0):
    """Round 1's brush without the black rings between its parts (Jim, 2026-12-20, of eureferences' mark: "black
    outlines no others do ugly and inconsistent please remove. ensure not in eucreate either"): the ferrule is the
    family's deeper tone, and the parts touch."""
    S = lambda pts, *fill: M.poly(R1.slanted([(x * k, y * k) for x, y in pts], at, deg), *fill)
    hair = [quad((0, 0), (-9.5, -9), (-5.5, -19), i / 14) for i in range(15)] + [quad((5.5, -19), (9.5, -9), (0, 0), i / 14) for i in range(15)]
    return [S([(-5.5, -18), (5.5, -18), (4.8, -30), (-4.8, -30)], '#C9502F'), S(hair), S([(-4.8, -29), (4.8, -29), (2.2, -60), (-2.2, -60)])]


TIP = (50.0, 68.0)


def trail(radii, gap=1.5, end=(8.0, 58.0), c=(24.0, 96.0)):
    """Dots from the brush's tip backwards along a curve, the first the largest; centres gap x (r + r') apart."""
    pts = [quad(TIP, c, end, i / 400) for i in range(401)]
    out, want, gone, k = [], radii[0] * 2.4, 0.0, 0
    for a, b in zip(pts, pts[1:]):
        gone += math.hypot(b[0] - a[0], b[1] - a[1])
        if gone >= want:
            out.append(dot(*b, radii[k])); k += 1
            if k == len(radii): return out
            want += gap * (radii[k - 1] + radii[k])
    raise SystemExit('the curve is too short for these dots')


def c1a(): return brush(TIP, 40) + trail([3.3] * 4)
def c1b(): return brush(TIP, 40) + trail([4.2, 3.6, 3.0, 2.4])
def c1c(): return brush(TIP, 40) + trail([3.7, 3.3, 2.9, 2.5, 2.1])
def c1d(): return brush(TIP, 40, 1.12) + trail([3.3] * 4, end=(6.0, 72.0), c=(30.0, 90.0))


DESIGNS = {
    'C1': ('Round 1, as it was', R1.c1),
    'C1a': ("Four equal dots, eumaps' spacing", c1a),
    'C1b': ('Four, growing towards the brush', c1b),
    'C1c': ('Five, growing, a little finer', c1c),
    'C1d': ('Four equal, a flatter stroke, larger brush', c1d),
}
MARKS = [(k, d, M.fitted(f)) for k, (d, f) in DESIGNS.items()]

if __name__ == '__main__':
    M.write_marks([m for m in MARKS if m[0] != 'C1'], os.path.join(HERE, 'eucreate'), 'eucreate', 'docs/marks/eucreate-candidates-2.py')
    M.render(os.path.join(HERE, 'eucreate-candidates-2'), MARKS, 'eucreate — C1 with room between its dots',
             "The space between dots is one dot across, as in eumaps' trail. Jim picks.", cols=3)
