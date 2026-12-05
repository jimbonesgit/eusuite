"""eutube mark candidates (2026-12-04). Family parts only: LogoOrange -> LogoAmber
on the deep ground #0D0A08 and the dial's dots, here telling video: a screen,
a play triangle, a strip of film, a home grid of tiles, a line of what is
next. Nothing borrowed: no rounded slab with a play triangle cut in it
(YouTube's), no flat monitor on a stand bar with a letter (SmartTube's).
Fill-only shapes in the 108-unit adaptive-icon space, sized and centred to the
family standard. Helpers, family row and sheet: docs/marks/marks_common.py
(eumail's, imported).

  python3 eutube/art/candidates.py

writes
  docs/marks/eutube-candidates.svg / .png   the sheet: the family as it is, T1..T8 large and at
                                            launcher size, then each beside the family
  eutube/art/mark-<name>.xml                each candidate as a vector drawable
  eutube/art/mark-<name>-512.png            each candidate as a 512 px tile (cairo)
Nothing here is wired in until Jim picks.
"""
import importlib.util, math, os

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.abspath(os.path.join(HERE, '..', '..'))
_spec = importlib.util.spec_from_file_location('marks_common', os.path.join(REPO, 'docs', 'marks', 'marks_common.py'))
M = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(M)
dot, bar, poly, rrect, rframe, run, line, arc_pts, stroke, graduated, G = (
    M.dot, M.bar, M.poly, M.rrect, M.rframe, M.run, M.line, M.arc_pts, M.stroke, M.graduated, M.G)


def tri(x0, x1, cy, h, fill='grad', soft=0.0):
    """A play triangle pointing right; soft > 0 rounds its corners (drawn as a hull of three dots)."""
    if not soft: return [poly([(x0, cy - h), (x1, cy), (x0, cy + h)], fill)]
    a, b, c = (x0 + soft, cy - h + soft * 1.7), (x1 - soft * 2, cy), (x0 + soft, cy + h - soft * 1.7)
    return [poly([a, b, c], fill)] + [bar(p, q, 2 * soft, fill) for p, q in ((a, b), (b, c), (c, a))]


def t1():
    """A play triangle built of the dial's dots: four, three, two, one."""
    out, dx, dy, r = [], 11.4, 13.0, 4.5
    for i, n in enumerate((4, 3, 2, 1)):
        for j in range(n):
            out.append(dot(34 + i * dx, 54 + (j - (n - 1) / 2) * dy, r))
    return out


def t2():
    """The home grid: four video tiles, one lit, and the dots of more pages beneath."""
    w, h, g, x0, y0 = 23.0, 15.5, 5.0, 28.0, 30.0
    out = [rrect(x0, y0, w, h, 3.4)]
    for cx, cy in ((1, 0), (0, 1), (1, 1)):
        out.append(rframe(x0 + cx * (w + g), y0 + cy * (h + g), w, h, 3.4, 3.2))
    sizes = graduated(4, 1.7, 2.9)
    out += [dot(40.0 + 9.3 * i, 75.5, sizes[i]) for i in range(4)]
    return out


def t3():
    """A screen in outline (as eumessages' bubble is outlined); inside it the scrub line: played, the playhead, what is left in dots."""
    x0, y0, w, h = 26.0, 34.0, 56.0, 40.0
    out = [rframe(x0, y0, w, h, 7.0, 4.2)]
    y = 62.5
    out.append(bar((35.0, y), (47.0, y), 3.4))
    out.append(dot(52.5, y, 4.4))
    out += [dot(x, y, 1.6) for x in (60.5, 66.5, 72.5)]
    out += tri(47.5, 60.5, 47.5, 6.6, soft=1.3)
    return out


def t4():
    """A strip of film: its sprocket holes are dots, two frames cut in it."""
    x0, y0, w, h = 25.0, 35.0, 58.0, 38.0
    out = [rrect(x0, y0, w, h, 3.5)]
    for i in range(7):
        x = x0 + 5.0 + (w - 10.0) * i / 6
        out += [dot(x, y0 + 5.2, 2.0, G), dot(x, y0 + h - 5.2, 2.0, G)]
    for fx in (x0 + 4.5, x0 + w / 2 + 2.0):
        out.append(rrect(fx, y0 + 10.8, w / 2 - 6.5, h - 21.6, 2.2, G))
    return out


def t5():
    """A clapperboard: the board solid with two lines written on it, the clap stick lifted, striped."""
    out = [rrect(29.0, 48.0, 50.0, 28.0, 4.5)]
    a, b = (31.5, 40.5), (76.5, 29.5)
    out.append(bar(a, b, 8.6))
    L = math.hypot(b[0] - a[0], b[1] - a[1]); ux, uy = (b[0] - a[0]) / L, (b[1] - a[1]) / L
    for t in (0.2, 0.5, 0.8):
        cx, cy = a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t
        p = (cx - 2.2 * ux + 5.2 * uy, cy - 2.2 * uy - 5.2 * ux)
        q = (cx + 2.2 * ux - 5.2 * uy, cy + 2.2 * uy + 5.2 * ux)
        out.append(bar(p, q, 2.6, G))
    out += [bar((38.0, 58.5), (70.0, 58.5), 3.0, G), bar((38.0, 66.5), (56.0, 66.5), 3.0, G)]
    return out


def t6():
    """A solid play triangle; round it the dial's dots growing: how far the video has played."""
    out = tri(45.5, 67.5, 54.0, 13.5, soft=2.0)
    n = 11; sizes = graduated(n, 1.5, 3.7)
    for i in range(n):
        a = math.radians(205 + 290 * i / (n - 1))
        out.append(dot(54 + 27.0 * math.sin(a), 54 - 27.0 * math.cos(a), sizes[i]))
    return out


def t7():
    """The tube itself: an old set in outline, its two aerials lines of dots, play on the screen."""
    x0, y0, w, h = 28.0, 44.0, 52.0, 34.0
    out = [rframe(x0, y0, w, h, 9.0, 4.2)]
    for s in (-1, 1):
        sizes = graduated(3, 2.5, 1.6)
        for i in range(3):
            out.append(dot(54 + s * (4.0 + 6.5 * i), 38.5 - 6.0 * i, sizes[i]))
    out += tri(49.0, 61.5, 61.0, 6.8, soft=1.3)
    return out


def t8():
    """What plays next: a solid play triangle and the queue beside it, three lines."""
    out = tri(27.0, 51.0, 54.0, 15.5, soft=2.0)
    for y, x1 in ((41.5, 81.0), (54.0, 81.0), (66.5, 72.0)):
        out.append(bar((60.0, y), (x1, y), 4.6))
    return out


DESIGNS = {
    'T1': ('A play triangle built of the dial\'s dots', t1, (1.0, 0.0)),
    'T2': ('The home grid: four video tiles, one lit, more pages in dots', t2, (0, 0)),
    'T3': ('A screen in outline; the scrub line and its playhead inside', t3, (0, 0)),
    'T4': ('A strip of film: sprocket holes in dots, two frames', t4, (0, 0)),
    'T5': ('A clapperboard, the stick lifted', t5, (0, 0)),
    'T6': ('Play, and the dial\'s dots growing round it: how far it has played', t6, (0, 0)),
    'T7': ('The tube itself: an old set, its aerials in dots', t7, (0, 0)),
    'T8': ('What plays next: play, and the queue beside it', t8, (0, 0)),
}
MARKS = [(k, d, M.fitted(f, n)) for k, (d, f, n) in DESIGNS.items()]
TITLE = 'eutube — candidate marks'
SUB = ('Video told with the dial\'s dots, LogoOrange → LogoAmber on #0D0A08. Nothing of YouTube\'s or SmartTube\'s marks. '
       'Nothing wired in. Jim picks.')

if __name__ == '__main__':
    M.write_marks(MARKS, HERE, 'eutube', 'eutube/art/candidates.py')
    M.render(os.path.join(REPO, 'docs', 'marks', 'eutube-candidates'), MARKS, TITLE, SUB)
