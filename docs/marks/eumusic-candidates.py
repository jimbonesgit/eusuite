"""eumusic mark candidates, round 1 (2026-12-16): U1 to U8, for Jim to choose from.

eumusic plays nothing itself: it is the one place every player is seen and steered from, and the gate between them.
His rule for marks: "always some icon element, some dots playing a role." One plain thing each, solid, and the dial's
dots a part of it that would be missed. Not used: the play triangle in a frame (eutube), the grid of bars (eustudio).
Family parts only, LogoOrange -> LogoAmber on #0D0A08. No other product's mark.

  python3 docs/marks/eumusic-candidates.py

writes the sheet (eumusic-candidates.svg/.png) and eumusic/mark-<name>.xml and -512.png.
"""
import importlib.util, math, os

HERE = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location('marks_common', os.path.join(HERE, 'marks_common.py'))
M = importlib.util.module_from_spec(spec); spec.loader.exec_module(M)
dot, bar, poly, rrect, ring, arc_pts, arc, G = M.dot, M.bar, M.poly, M.rrect, M.ring, M.arc_pts, M.arc, M.G


def grow(pts, a, b):
    n = len(pts) - 1
    return [dot(x, y, a + (b - a) * i / n) for i, (x, y) in enumerate(pts)]


def u1():
    """Headphones: the two cups solid, the band between them the dial's arc."""
    return [rrect(22.0, 52.0, 15.0, 29.0, 6.0), rrect(71.0, 52.0, 15.0, 29.0, 6.0)] + grow(arc_pts(54.0, 50.0, 25.0, 282.0, 438.0, 8), 2.2, 3.8)


def u2():
    """A record: the disc solid, the music leaving it in dots."""
    return [ring(46.0, 60.0, 24.0, 7.0), dot(46.0, 60.0, 2.8)] + grow(arc_pts(46.0, 60.0, 33.0, 0.0, 90.0, 6), 2.2, 4.0)


def u3():
    """Two notes, one beam: heads and stems solid, the beam that joins them in dots."""
    def head(cx, cy):
        c, s = math.cos(math.radians(-22)), math.sin(math.radians(-22))
        return poly([(cx + 9.4 * math.cos(t) * c - 6.9 * math.sin(t) * s, cy + 9.4 * math.cos(t) * s + 6.9 * math.sin(t) * c) for t in (2 * math.pi * i / 64 for i in range(64))])
    out = [head(33.0, 76.0), head(66.0, 70.0), bar((40.3, 74.0), (40.3, 41.0), 4.4), bar((73.3, 68.0), (73.3, 35.0), 4.4)]
    return out + [dot(40.3 + 33.0 * i / 4, 33.5 - 6.0 * i / 4, 2.7 + 0.4 * i) for i in range(5)]


def u4():
    """The gate: pause, solid; and play, in dots, ready on the other side of it."""
    out = [rrect(24.0, 33.0, 10.0, 42.0, 3.4), rrect(40.0, 33.0, 10.0, 42.0, 3.4)]
    for c, n in enumerate((5, 3, 1)):
        for r in range(n):
            out.append(dot(62.0 + 11.0 * c, 54.0 + (r - (n - 1) / 2) * 9.6, 3.2 + 0.5 * c))
    return out


def u5():
    """A loudspeaker, solid; what it says, two arcs of dots."""
    out = [rrect(20.0, 44.0, 14.0, 20.0, 3.5), poly([(31.0, 46.0), (48.0, 32.0), (48.0, 76.0), (31.0, 62.0)])]
    out += [dot(x, y, 2.6) for x, y in arc_pts(45.0, 54.0, 16.0, 50.0, 130.0, 2)]
    return out + grow(arc_pts(45.0, 54.0, 29.0, 35.0, 145.0, 5), 2.8, 4.0)


def u6():
    """One open, the others waiting: three faders, their tracks solid, each one's place a dot, one of them up."""
    out = []
    for i, (y, r) in enumerate(((66.0, 5.2), (38.0, 7.6), (66.0, 5.2))):
        x = 33.0 + 21.0 * i
        out += [bar((x, 28.0), (x, 80.0), 4.0), dot(x, y, r + 3.0, G), dot(x, y, r)]
    return out


def u7():
    """A turntable: the arm solid, and the record under it the dial itself, in dots."""
    out = grow(arc_pts(47.0, 57.0, 24.0, 60.0, 360.0, 11), 2.0, 3.8) + [dot(47.0, 57.0, 5.4)]
    return out + [dot(80.0, 31.0, 6.0), bar((80.0, 31.0), (78.0, 62.0), 4.2), bar((78.0, 62.0), (64.0, 72.0), 4.2)]


def u8():
    """Many in, one out: what plays comes in as dots from three sides; one bar of sound goes on."""
    out = [bar((56.0, 54.0), (86.0, 54.0), 7.0), poly([(74.0, 40.0), (90.0, 54.0), (74.0, 68.0)])]
    for a in (-34.0, 0.0, 34.0):
        for i in range(4):
            t = 12.0 + 9.4 * (3 - i)
            out.append(dot(56.0 - t * math.cos(math.radians(a)), 54.0 + t * math.sin(math.radians(a)), 2.1 + 0.5 * i))
    return out


DESIGNS = {
    'U1': ('Headphones: the cups solid, the band between them the dial\'s arc', u1),
    'U2': ('A record, solid; the music leaving it in dots', u2),
    'U3': ('Two notes, solid; the beam that joins them in dots', u3),
    'U4': ('The gate: pause solid, play in dots, ready beside it', u4),
    'U5': ('A loudspeaker, solid; what it says in two arcs of dots', u5),
    'U6': ('Three faders: one up, the others waiting', u6),
    'U7': ('A turntable: the arm solid, the record the dial itself', u7),
    'U8': ('Many in, one out: the players in dots, one sound', u8),
}
MARKS = [(k, d, M.fitted(f)) for k, (d, f) in DESIGNS.items()]

if __name__ == '__main__':
    M.write_marks(MARKS, os.path.join(HERE, 'eumusic'), 'eumusic', 'docs/marks/eumusic-candidates.py')
    M.render(os.path.join(HERE, 'eumusic-candidates'), MARKS, 'eumusic — candidate marks',
             'One plain thing each, the dial\'s dots a part of it. LogoOrange → LogoAmber on #0D0A08. Jim picks.', cols=4)
