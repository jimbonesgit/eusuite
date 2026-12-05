"""eustudio mark candidates, round 2 (2026-12-04): S9 to S16.

Jim took S6 from round 1 (the editor's roll: bars on a grid of dots), then, having
picked eureferences' R14 (a mortarboard whose tassel is three growing dots: "is
clever"), asked: "i also would like to see more options for eustudio now you get the
idea." His rule: "all logos use the colour tone but also a balance of the dots and
icons. always some icon element, some dots playing a role."

So each mark here is ONE plain thing from making music, drawn solid, and the dial's
dots ARE a part of that thing, the part that would be missed if they were taken away:
the microphone's cradle, the MIDI socket's five pins, the metronome's swing, the tune
between the headphones, the knob's scale, the wave the pencil is drawing, the meters'
peak lights, the note's flag. None of round 1 is repeated (S3's microphone had its
dots as a grille cut in the head; S5's notes had dots for heads). Family parts only:
LogoOrange -> LogoAmber on #0D0A08. No other product's mark.

  python3 docs/marks/eustudio-candidates-2.py

writes
  docs/marks/eustudio-candidates-2.svg / .png   the sheet (S6, the current pick, shown first)
  docs/marks/eustudio/mark-<name>.xml           each new candidate as a vector drawable
  docs/marks/eustudio/mark-<name>-512.png       each new candidate as a 512 px tile (cairo)
S6 stays the window's icon; its files are not rewritten. Nothing here is wired in.
"""
import importlib.util, math, os

HERE = os.path.dirname(os.path.abspath(__file__))


def _load(name, file):
    spec = importlib.util.spec_from_file_location(name, os.path.join(HERE, file))
    mod = importlib.util.module_from_spec(spec); spec.loader.exec_module(mod)
    return mod


R1 = _load('eustudio_round1', 'eustudio-candidates.py')   # for S6 as it stands, not a copy of it
M = R1.M
dot, bar, poly, rrect, rframe, ring, line, arc_pts, arc, stroke, G = (
    M.dot, M.bar, M.poly, M.rrect, M.rframe, M.ring, M.line, M.arc_pts, M.arc, M.stroke, M.G)


def s9():
    """A microphone: the head and the stand solid, and the cradle that holds it is the dial's arc of dots."""
    out = [rrect(44.0, 21.0, 20.0, 36.0, 10.0)]
    pts = arc_pts(54.0, 44.0, 21.0, 270.0, 90.0, 8)          # left, round under the head, to the right
    out += [dot(x, y, 2.0 + 1.3 * i / 8) for i, (x, y) in enumerate(pts)]
    out += [bar((54.0, 70.5), (54.0, 80.0), 4.2), bar((44.5, 81.5), (63.5, 81.5), 4.2)]
    return out


def s10():
    """MIDI: the socket's ring and key solid, its five pins the dial's dots."""
    out = [ring(54.0, 54.0, 30.0, 24.2), rrect(49.0, 70.5, 10.0, 9.0, 2.6)]
    pts = arc_pts(54.0, 55.0, 14.5, 270.0, 450.0, 4)
    out += [dot(x, y, 2.6 + 1.2 * i / 4) for i, (x, y) in enumerate(pts)]
    return out


def s11():
    """A metronome: the body solid, and the swing of its arm told in dots, the last and biggest its weight."""
    body = [(46.0, 42.0), (62.0, 42.0), (73.0, 80.0), (35.0, 80.0)]
    out = [poly(body)] + line(body + body[:1], 5.0)
    piv, L = (54.0, 73.0), 46.0
    at = lambda a, l=L: (piv[0] + l * math.sin(math.radians(a)), piv[1] - l * math.cos(math.radians(a)))
    tip = at(27.0)
    out += [bar(piv, at(27.0, L - 4), 7.4, G), bar(piv, at(27.0, L - 4), 3.2)]
    out.append(dot(tip[0], tip[1], 5.0))
    for a, r in ((9.0, 3.6), (-7.0, 2.9), (-22.0, 2.3)):
        x, y = at(a); out.append(dot(x, y, r))
    return out


def s12():
    """Hear it in your head: headphones solid, and between them the tune, three of the dial's dots, growing."""
    out = arc(54.0, 56.0, 27.0, 270.0, 450.0, 5.6)
    out += [rrect(20.0, 53.0, 13.0, 27.0, 5.5), rrect(75.0, 53.0, 13.0, 27.0, 5.5)]
    out += [dot(42.5, 72.5, 3.3), dot(53.5, 64.0, 4.1), dot(65.5, 54.5, 5.0)]
    return out


def s13():
    """A knob, solid, turned up: its scale is the dial's dots, growing."""
    cx, cy = 54.0, 56.0
    out = [dot(cx, cy, 17.5)]
    a = math.radians(48.0)
    out.append(bar((cx + 6.5 * math.sin(a), cy - 6.5 * math.cos(a)), (cx + 13.0 * math.sin(a), cy - 13.0 * math.cos(a)), 4.2, G))
    pts = arc_pts(cx, cy, 29.5, -135.0, 135.0, 8)
    out += [dot(x, y, 1.6 + 2.2 * i / 8) for i, (x, y) in enumerate(pts)]
    return out


def s14():
    """A soundwave drawn: the pencil solid, and the wave it has drawn so far in the dial's dots."""
    wave = [(16.0 + 44.0 * t, 62.0 - 11.5 * math.sin(2 * math.pi * t)) for t in (i / 400 for i in range(401))]
    acc = [0.0]
    for p, q in zip(wave, wave[1:]): acc.append(acc[-1] + math.hypot(q[0] - p[0], q[1] - p[1]))
    out, n = [], 9
    for i in range(n):                                       # evenly along the line, not along x
        s = acc[-1] * 0.93 * i / (n - 1)               # the last one just short of the pencil's point
        x, y = wave[min(range(len(acc)), key=lambda j: abs(acc[j] - s))]
        out.append(dot(x, y, 2.2 + 1.0 * i / (n - 1)))
    tip, ux, uy = (61.0, 62.5), 0.574, -0.819                # the pencil's point, and the way it leans
    nx, ny, h = -uy, ux, 5.8
    at = lambda d, s=0.0: (tip[0] + ux * d + nx * s, tip[1] + uy * d + ny * s)
    out.append(poly([tip, at(12.0, h), at(12.0, -h)]))
    out.append(poly([at(14.8, h), at(38.0, h), at(38.0, -h), at(14.8, -h)]))
    out.append(poly([at(40.8, h), at(45.5, h), at(45.5, -h), at(40.8, -h)]))
    return out


def s15():
    """Level meters: four bars solid, and over each the dot of its peak."""
    out = []
    for i, (top, peak) in enumerate(((63.0, 51.0), (47.0, 33.0), (56.0, 44.0), (40.0, 26.0))):
        x = 30.0 + 16.0 * i
        out.append(rrect(x - 4.8, top, 9.6, 81.0 - top, 3.2))
        out.append(dot(x, peak, 2.9 + 0.35 * i))
    return out


def s16():
    """A note: its head and stem solid, its flag flying off in the dial's dots."""
    ca, sa = math.cos(math.radians(-22.0)), math.sin(math.radians(-22.0))
    head = [(41.0 + 10.0 * math.cos(t) * ca - 7.4 * math.sin(t) * sa, 73.0 + 10.0 * math.cos(t) * sa + 7.4 * math.sin(t) * ca)
            for t in (2 * math.pi * i / 72 for i in range(72))]
    out = [poly(head), bar((48.6, 70.0), (48.6, 28.0), 4.4)]
    out += [dot(57.5, 31.5, 4.1), dot(66.0, 38.0, 3.5), dot(71.4, 46.6, 2.9), dot(73.0, 55.6, 2.3)]
    return out


DESIGNS = {
    'S9': ('A microphone, solid; the cradle that holds it is the dial\'s arc', s9),
    'S10': ('MIDI: the socket solid, its five pins in dots', s10),
    'S11': ('A metronome: the swing of its arm in dots, the last its weight', s11),
    'S12': ('Hear it in your head: headphones, the tune between in dots', s12),
    'S13': ('A knob turned up: its scale is the dial\'s dots', s13),
    'S14': ('A wave drawn: the pencil solid, its line so far in dots', s14),
    'S15': ('Level meters: bars solid, each one\'s peak a dot', s15),
    'S16': ('A note: head and stem solid, its flag in dots', s16),
}
NEW = [(k, d, M.fitted(f)) for k, (d, f) in DESIGNS.items()]
S6 = next(m for m in R1.MARKS if m[0] == 'S6')
MARKS = [S6] + NEW
TITLE = 'eustudio — candidate marks, round 2'
SUB = ('Each a plain thing from making music with the dial\'s dots as a part of it (as R14\'s tassel), '
       'LogoOrange → LogoAmber on #0D0A08. S6 stays wired until Jim picks.')

if __name__ == '__main__':
    M.write_marks(NEW, os.path.join(HERE, 'eustudio'), 'eustudio', 'docs/marks/eustudio-candidates-2.py')
    M.render(os.path.join(HERE, 'eustudio-candidates-2'), MARKS, TITLE, SUB, cols=3, note={'S6': 'the current pick'})
