"""eustudio mark candidates (2026-12-04). Family parts only: LogoOrange -> LogoAmber
on the deep ground #0D0A08 and the dial's dots, here telling music made from
nothing: a wave drawn by hand, a waveform, a microphone, keys, notes, the
editor's roll of notes, a mixer's faders, sound leaving a point. No other
product's mark. Fill-only shapes in the 108-unit adaptive-icon space, sized
and centred to the family standard (marks_common.py, eumail's helpers).

  python3 docs/marks/eustudio-candidates.py

writes
  docs/marks/eustudio-candidates.svg / .png   the sheet
  docs/marks/eustudio/mark-<name>.xml         each candidate as a vector drawable
  docs/marks/eustudio/mark-<name>-512.png     each candidate as a 512 px tile (cairo)
Nothing here is wired in until Jim picks.
"""
import importlib.util, math, os

HERE = os.path.dirname(os.path.abspath(__file__))
_spec = importlib.util.spec_from_file_location('marks_common', os.path.join(HERE, 'marks_common.py'))
M = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(M)
dot, bar, poly, rrect, rframe, run, line, arc_pts, stroke, graduated, G = (
    M.dot, M.bar, M.poly, M.rrect, M.rframe, M.run, M.line, M.arc_pts, M.stroke, M.graduated, M.G)


def s1():
    """A soundwave drawn by hand: one line, and the point of the pen that is drawing it."""
    pts = []
    for i in range(121):
        t = i / 120
        x = 26.0 + 44.0 * t
        pts.append((x, 54.0 - 16.0 * math.sin(t * 3 * math.pi) * (0.55 + 0.45 * t)))
    return stroke(pts, 4.6) + [dot(80.0, 54.0, 5.2)]


def s2():
    """A waveform: seven round bars, loud and quiet."""
    out = []
    for i, hh in enumerate((5.0, 13.0, 21.0, 9.0, 17.0, 24.0, 7.0)):
        x = 29.0 + 8.4 * i
        out.append(bar((x, 54.0 - hh), (x, 54.0 + hh), 5.0))
    return out


def s3():
    """A microphone: the head solid with a grille of dots, the cradle and stand in line."""
    out = [rrect(45.0, 24.0, 18.0, 34.0, 9.0)]
    out += [dot(x, y, 1.5, G) for y in (33.0, 39.0, 45.0) for x in (51.0, 57.0)]
    out += stroke(arc_pts(54.0, 49.0, 16.0, 90, 270), 4.0)
    out += [bar((54.0, 65.0), (54.0, 77.5), 4.0), bar((45.5, 79.0), (62.5, 79.0), 4.0)]
    return out


def s4():
    """Keys, and above them the notes played, in dots."""
    x0, y0, w, h = 26.0, 42.0, 56.0, 36.0
    out = [rrect(x0, y0, w, h, 4.0)]
    step = w / 5
    for i in range(1, 5):
        x = x0 + step * i
        out.append(poly([(x - 0.9, y0 + 3), (x + 0.9, y0 + 3), (x + 0.9, y0 + h), (x - 0.9, y0 + h)], G))
    for i in (1, 2, 4):
        x = x0 + step * i
        out.append(poly([(x - 3.6, y0), (x + 3.6, y0), (x + 3.6, y0 + 21), (x - 3.6, y0 + 21)], G))
    sizes = graduated(5, 2.2, 3.4)
    for i, y in enumerate((33.0, 28.0, 34.0, 26.0, 31.0)):
        out.append(dot(x0 + step * (i + 0.5), y, sizes[i]))
    return out


def s5():
    """Two notes joined: their heads are the dial's dots."""
    out = [dot(37.0, 71.0, 7.2), dot(65.0, 65.0, 7.2)]
    out += [bar((42.4, 71.0), (42.4, 36.0), 3.8), bar((70.4, 65.0), (70.4, 30.0), 3.8)]
    out.append(poly([(40.5, 33.0), (72.3, 26.2), (72.3, 36.0), (40.5, 42.8)]))
    return out


def s6():
    """The editor's roll: a grid of dots, and notes laid on it as bars."""
    out = []
    xs = [28.0 + 10.4 * i for i in range(6)]; ys = [35.0 + 12.6 * j for j in range(4)]
    notes = {0: (3, 5), 1: (1, 2), 2: (0, 1), 3: (2, 4)}     # row: first and last column
    for j, y in enumerate(ys):
        a, b = notes[j]
        for i, x in enumerate(xs):
            if not a <= i <= b: out.append(dot(x, y, 1.5))
        out.append(bar((xs[a], y), (xs[b], y), 6.4))
    return out


def s7():
    """A mixer: three faders at three heights."""
    out = []
    for x, y in ((35.0, 43.0), (54.0, 64.0), (73.0, 37.0)):
        out.append(bar((x, 28.0), (x, 80.0), 3.4))
        out.append(rrect(x - 9.2, y - 6.6, 18.4, 13.2, 4.0, G))
        out.append(rrect(x - 7.0, y - 4.4, 14.0, 8.8, 3.0))
    return out


def s8():
    """From a point to sound: one dot, and rings of dots spreading from it, growing."""
    cx, cy = 30.0, 54.0
    out = [dot(cx, cy, 6.6)]
    for R, n, r in ((15.5, 3, 2.4), (28.0, 4, 3.0), (41.0, 5, 3.6)):
        for i in range(n):
            a = math.radians(90 - 40 + 80 * i / (n - 1))
            out.append(dot(cx + R * math.sin(a), cy - R * math.cos(a), r))
    return out


DESIGNS = {
    'S1': ('A soundwave drawn by hand, and the point of the pen', s1),
    'S2': ('A waveform: seven round bars, loud and quiet', s2),
    'S3': ('A microphone, its grille in dots', s3),
    'S4': ('Keys, and the notes played above them in dots', s4),
    'S5': ('Two notes joined; their heads are the dial\'s dots', s5),
    'S6': ('The editor\'s roll: notes laid on a grid of dots', s6),
    'S7': ('A mixer: three faders at three heights', s7),
    'S8': ('From a point to sound: rings of dots spreading, growing', s8),
}
MARKS = [(k, d, M.fitted(f)) for k, (d, f) in DESIGNS.items()]
TITLE = 'eustudio — candidate marks'
SUB = ('Music made from nothing, told with the dial\'s dots, LogoOrange → LogoAmber on #0D0A08. '
       'Nothing wired in. Jim picks.')

if __name__ == '__main__':
    M.write_marks(MARKS, os.path.join(HERE, 'eustudio'), 'eustudio', 'docs/marks/eustudio-candidates.py')
    M.render(os.path.join(HERE, 'eustudio-candidates'), MARKS, TITLE, SUB)
