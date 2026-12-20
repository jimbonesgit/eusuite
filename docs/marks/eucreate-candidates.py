"""eucreate mark candidates, round 1 (2026-12-20): C1 to C8, for Jim to choose from.

eucreate draws and paints by hand (docs/EUCREATE.md). One plain thing each, solid, and the dial's dots a part of it
that would be missed. Not used: the pencil that draws a wave (eustudio's S14), another product's brush and swirl.
Family parts only, LogoOrange -> LogoAmber on #0D0A08.

  python3 docs/marks/eucreate-candidates.py      ->  eucreate-candidates.svg/.png, eucreate/mark-<name>.xml and -512.png
"""
import importlib.util, math, os

HERE = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location('marks_common', os.path.join(HERE, 'marks_common.py'))
M = importlib.util.module_from_spec(spec); spec.loader.exec_module(M)
dot, bar, poly, rrect, rframe, ring, arc_pts, quad, G = M.dot, M.bar, M.poly, M.rrect, M.rframe, M.ring, M.arc_pts, M.quad, M.G


def along(p0, c, p1, n, a, b):
    return [dot(*quad(p0, c, p1, i / (n - 1)), a + (b - a) * i / (n - 1)) for i in range(n)]


def slanted(pts, at, deg):
    """pts drawn upright with the tip at 0,0, turned by deg and put at `at`."""
    r = math.radians(deg); s, c = math.sin(r), math.cos(r)
    return [(at[0] + x * c - y * s, at[1] + x * s + y * c) for x, y in pts]


def brush(at, deg, k=1.0):
    """A round brush: the hairs a drop, the ferrule, a handle that thins upwards."""
    S = lambda pts: poly(slanted([(x * k, y * k) for x, y in pts], at, deg))
    hair = [quad((0, 0), (-9.5, -9), (-5.5, -19), i / 14) for i in range(15)] + [quad((5.5, -19), (9.5, -9), (0, 0), i / 14) for i in range(15)]
    return [S(hair), S([(-5.5, -21), (5.5, -21), (5.0, -28), (-5.0, -28)]), S([(-4.6, -30), (4.6, -30), (2.2, -60), (-2.2, -60)])]


def c1():
    """A brush; the stroke it has made, in dots growing towards it."""
    return brush((50.0, 68.0), 40) + along((18.0, 62.0), (30.0, 92.0), (46.0, 75.0), 7, 2.0, 4.6)


def c2():
    """A brush upright; the dial's arc over it, its colours."""
    return brush((54.0, 86.0), 0, 0.95) + [dot(x, y, 2.4 + 2.0 * i / 8) for i, (x, y) in enumerate(arc_pts(54.0, 56.0, 30.0, -100.0, 100.0, 8)) if abs(i - 4) > 0.5]


def c3():
    """A fingertip; the line it leaves, in dots: drawn by hand."""
    out = [bar((62.0, 52.0), (78.0, 26.0), 17.0)]
    return out + along((20.0, 60.0), (34.0, 92.0), (56.0, 66.0), 7, 2.2, 5.0)


def c4():
    """A palette, solid; its paints are the dots."""
    pts = [(54 + (31 + 2 * math.cos(2 * t)) * math.cos(t), 54 + 26 * math.sin(t)) for t in (2 * math.pi * i / 90 for i in range(90))]
    out = [poly(pts), dot(66.0, 67.0, 6.2, G)]
    return out + [dot(x, y, r, G) for x, y, r in ((33.0, 56.0, 3.2), (39.0, 43.5, 3.7), (52.0, 38.0, 4.2), (66.0, 41.0, 4.7))]


def c5():
    """A canvas, its frame solid; the picture on it in dots: a hill and a sun."""
    out = [rframe(24.0, 28.0, 60.0, 50.0, 6.0, 5.0)]
    out += [dot(x, y, 2.6) for x, y in ((34.0, 66.0), (41.0, 59.0), (48.0, 53.0), (55.0, 59.0), (62.0, 64.0), (69.0, 60.0), (75.0, 66.0))]
    return out + [dot(66.0, 44.0, 5.0)]


def c6():
    """Sheets laid over one another: the upper solid, the ones under it in dots."""
    def sheet(dy): return [(54.0, 26.0 + dy), (84.0, 41.0 + dy), (54.0, 56.0 + dy), (24.0, 41.0 + dy)]
    out = [poly(sheet(0))]
    for k, dy in enumerate((15.0, 28.0)):
        r = 3.0 - 0.6 * k
        for i in range(9):
            t = i / 8; x = 24 + 60 * t; y = 41 + dy + 15 * (1 - abs(2 * t - 1))
            out.append(dot(x, y, r))
    return out


def c7():
    """A pen's nib, solid; the line it writes in dots."""
    nib = [(0, 0), (-11, -20), (-8, -38), (8, -38), (11, -20)]
    hole = slanted([(0, -21)], (46.0, 70.0), 40)[0]
    a, b = slanted([(0, -3), (0, -19)], (46.0, 70.0), 40)
    return [poly(slanted(nib, (46.0, 70.0), 40)), bar(a, b, 1.8, G), dot(*hole, 3.2, G)] + [dot(24.0 + 10.0 * i, 80.0, 2.2 + 0.5 * i) for i in range(6)]


def c8():
    """A drop of paint, solid; what it splashes, in dots."""
    drop = [quad((54, 20), (34, 44), (36, 55), i / 16) for i in range(17)] + arc_pts(54.0, 56.0, 18.0, 270.0, 90.0, 40) + [quad((72, 55), (74, 44), (54, 20), i / 16) for i in range(17)]
    return [poly(drop)] + [dot(x, y, 2.4 + 0.45 * (4 - abs(i - 4))) for i, (x, y) in enumerate(arc_pts(54.0, 56.0, 28.0, 100.0, 260.0, 8))]


DESIGNS = {
    'C1': ('A brush; its stroke in dots', c1),
    'C2': ('A brush upright; its colours the dial\'s arc', c2),
    'C3': ('A fingertip; the line it leaves in dots', c3),
    'C4': ('A palette; its paints are the dots', c4),
    'C5': ('A canvas; the picture on it in dots', c5),
    'C6': ('Layers: the upper solid, those under it in dots', c6),
    'C7': ('A nib; the line it writes in dots', c7),
    'C8': ('A drop of paint; its splash in dots', c8),
}
MARKS = [(k, d, M.fitted(f)) for k, (d, f) in DESIGNS.items()]

if __name__ == '__main__':
    M.write_marks(MARKS, os.path.join(HERE, 'eucreate'), 'eucreate', 'docs/marks/eucreate-candidates.py')
    M.render(os.path.join(HERE, 'eucreate-candidates'), MARKS, 'eucreate — candidate marks',
             'One plain thing from drawing each, the dial\'s dots what it makes. LogoOrange → LogoAmber on #0D0A08. Jim picks.', cols=4)
