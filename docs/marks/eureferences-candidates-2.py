"""eureferences mark candidates, round 2 (2026-12-04): R9 to R16.

Jim on round 1 (R1 to R8), none of which he took: "note that all logos use the colour
tone but also a balance of the dots and icons. always some icon element, some dots
playing a role. my picks just now were based on the same." (He had just picked eutube's
T7, a set whose aerials are dots, and eustudio's S6, notes on a grid of dots.) Round 1
was either a glyph with no dots in it (quotation marks, [1], a shelf) or dots with no
picture (the caret, the two ends joined).

So each mark here is ONE plain picture anybody can name, drawn solid, AND the dial's
dots doing a part of that picture that would be missed if they were taken away:
the tick, the other link, the columns, the tassel, the line being read, the way from
the quotation to its entry. Family parts only: LogoOrange -> LogoAmber on #0D0A08.
No other product's mark (no Zotero Z, no Mendeley or EndNote shapes, no asterisk burst),
no page and no open book (euoffice's and eubooks').

  python3 docs/marks/eureferences-candidates-2.py

writes
  docs/marks/eureferences-candidates-2.svg / .png   the sheet
  docs/marks/eureferences/mark-<name>.xml           each candidate as a vector drawable
  docs/marks/eureferences/mark-<name>-512.png       each candidate as a 512 px tile (cairo)
Nothing here is wired in until Jim picks.
"""
import importlib.util, math, os

HERE = os.path.dirname(os.path.abspath(__file__))


def _load(name, file):
    spec = importlib.util.spec_from_file_location(name, os.path.join(HERE, file))
    mod = importlib.util.module_from_spec(spec); spec.loader.exec_module(mod)
    return mod


R1 = _load('eureferences_round1', 'eureferences-candidates.py')   # its quotation mark, not a copy of it
M = R1.M
dot, bar, poly, rrect, rframe, ring, line, arc_pts, stroke, qfill, quad, G = (
    M.dot, M.bar, M.poly, M.rrect, M.rframe, M.ring, M.line, M.arc_pts, M.stroke, M.qfill, M.quad, M.G)
quote = R1.quote


def r9():
    """Quotation marks on the dial: the marks solid, the dial's arc of dots under them, growing."""
    out = quote(42.5, 55.0, 0.86) + quote(65.5, 55.0, 0.86)
    pts = arc_pts(54.0, 44.0, 35.0, 243.0, 117.0, 7)
    out += [dot(x, y, 1.7 + 1.9 * i / 7) for i, (x, y) in enumerate(pts)]
    return out


def r10():
    """A citation checked: the square brackets solid, and between them a tick made of the dial's dots."""
    w = 5.0
    out = line([(40.0, 30.0), (30.0, 30.0), (30.0, 78.0), (40.0, 78.0)], w)
    out += line([(68.0, 30.0), (78.0, 30.0), (78.0, 78.0), (68.0, 78.0)], w)
    out += [dot(42.5, 55.5, 2.3), dot(48.5, 62.5, 2.7), dot(54.0, 55.6, 3.0), dot(59.5, 48.4, 3.3), dot(65.2, 40.8, 3.6)]
    return out


def _pill(cx, cy, a, r, ang, n=96):
    """A closed stadium (straight half-length a, end radius r) turned by ang degrees."""
    per = 4 * a + 2 * math.pi * r
    ca, sa = math.cos(math.radians(ang)), math.sin(math.radians(ang))
    out = []
    for i in range(n + 1):
        s = per * i / n
        if s < 2 * a: x, y = -a + s, -r
        elif s < 2 * a + math.pi * r:
            t = (s - 2 * a) / r; x, y = a + r * math.sin(t), -r * math.cos(t)
        elif s < 4 * a + math.pi * r: x, y = a - (s - 2 * a - math.pi * r), r
        else:
            t = (s - 4 * a - math.pi * r) / r; x, y = -a - r * math.sin(t), r * math.cos(t)
        out.append((cx + x * ca - y * sa, cy + x * sa + y * ca))
    return out


def r11():
    """Matched: a chain's link, solid, and the link it holds, in the dial's dots."""
    a, r, w, ang, off, rd = 6.0, 9.2, 5.4, -45.0, 14.0, 2.5
    ux, uy = math.cos(math.radians(ang)), math.sin(math.radians(ang))
    sx, sy = 54.0 - off * ux, 54.0 - off * uy
    solid = _pill(sx, sy, a, r, ang)
    out = stroke(solid + solid[1:4], w, caps=False)      # run on past the start, so the ring closes without a seam
    for x, y in _pill(54.0 + off * ux, 54.0 + off * uy, a, r, ang, 14)[:-1]:
        # only where the dotted link is clear of the solid one (it passes behind it, and no dot is left in its eye)
        along, across = (x - sx) * ux + (y - sy) * uy, -(x - sx) * uy + (y - sy) * ux
        if math.hypot(along - max(-a, min(a, along)), across) < r + w / 2 + rd + 0.9: continue
        out.append(dot(x, y, rd))
    return out


def r12():
    """The library: its roof and its step solid, its columns in the dial's dots."""
    top = [(54.0, 28.5), (80.0, 43.0), (28.0, 43.0)]
    out = [poly(top)] + line(top + top[:1], 4.0)
    out.append(bar((28.0, 79.0), (80.0, 79.0), 5.0))
    for x in (33.0, 47.0, 61.0, 75.0):
        out += [dot(x, y, 2.9) for y in (53.0, 61.7, 70.4)]
    return out


def r13():
    """Found in the list: a glass, solid, on a line of dots; the one under the glass is the big one."""
    out = [ring(59.0, 47.0, 19.0, 14.2), bar((73.5, 61.5), (83.0, 71.0), 6.4)]
    out.append(dot(59.0, 47.0, 6.4))
    out += [dot(24.0, 47.0, 2.2), dot(31.5, 47.0, 2.4)]
    for y in (32.0, 62.0):
        out += [dot(24.0, y, 2.2), dot(31.5, y, 2.4), dot(39.0, y, 2.6)]
    return out


def r14():
    """Scholarship: the mortarboard solid, its tassel in the dial's dots. The cap under the board is the deeper tone
    (eufiles' back of the folder), touching it: until 2026-12-20 a black band stood between them (Jim: "black
    outlines no others do ugly and inconsistent please remove")."""
    body = qfill([((38.0, 49.0), (38.0, 56.0), (38.0, 63.0)), ((38.0, 63.0), (54.0, 76.0), (70.0, 63.0)),
                  ((70.0, 63.0), (70.0, 56.0), (70.0, 49.0)), ((70.0, 49.0), (54.0, 40.0), (38.0, 49.0))], '#C9502F')
    board = [(54.0, 29.0), (84.0, 42.5), (54.0, 56.0), (24.0, 42.5)]
    out = [body, poly(board)] + line(board + board[:1], 3.0)
    out += [dot(82.5, 51.5, 1.9), dot(82.5, 58.5, 2.3), dot(82.5, 66.8, 3.4)]
    return out


def r15():
    """From the words to the work: quotation marks, the dial's dots leading round, the entry they belong to."""
    w = 4.8
    out = quote(34.5, 52.0, 0.78) + quote(52.5, 52.0, 0.78)
    for i in range(5):
        x, y = quad((63.5, 39.0), (80.5, 38.0), (80.0, 59.5), i / 4)
        out.append(dot(x, y, 1.7 + 0.28 * i))
    out += [bar((28.5, 69.5), (80.0, 69.5), w), bar((39.0, 80.0), (66.0, 80.0), w)]
    return out


def r16():
    """Put right: the lines of a list in the dial's dots, and the pencil, solid, at the end of the last one."""
    out = [dot(27.0 + 9.2 * i, 43.0, 2.7) for i in range(4)]
    out += [dot(27.0 + 9.2 * i, 58.5, 2.7) for i in range(3)]
    out += [dot(27.0 + 9.2 * i, 74.0, 2.7) for i in range(2)]
    tip, ux, uy = (51.5, 76.0), 0.608, -0.794      # the pencil's point, and the way it leans
    nx, ny, h = -uy, ux, 5.6
    at = lambda d, s=0.0: (tip[0] + ux * d + nx * s, tip[1] + uy * d + ny * s)
    out.append(poly([tip, at(12.0, h), at(12.0, -h)]))
    out.append(poly([at(14.6, h), at(42.0, h), at(42.0, -h), at(14.6, -h)]))
    out.append(poly([at(44.6, h), at(49.0, h), at(49.0, -h), at(44.6, -h)]))
    return out


DESIGNS = {
    'R9': ('Quotation marks, solid, on the dial\'s arc of dots', r9),
    'R10': ('A citation checked: brackets solid, the tick in dots', r10),
    'R11': ('Matched: one link solid, the link it holds in dots', r11),
    'R12': ('The library: roof and step solid, columns in dots', r12),
    'R13': ('Found: a glass on lines of dots, the one under it big', r13),
    'R14': ('Scholarship: the mortarboard, its tassel in dots', r14),
    'R15': ('Quotation to entry: the dots lead from one to the other', r15),
    'R16': ('Put right: lines in dots, the pencil at the last', r16),
}
MARKS = [(k, d, M.fitted(f)) for k, (d, f) in DESIGNS.items()]
TITLE = 'eureferences — candidate marks, round 2'
SUB = ('Each a plain picture with the dial\'s dots doing part of it (as T7\'s aerials, S6\'s grid), '
       'LogoOrange → LogoAmber on #0D0A08. Nothing wired in. Jim picks.')

if __name__ == '__main__':
    M.write_marks(MARKS, os.path.join(HERE, 'eureferences'), 'eureferences', 'docs/marks/eureferences-candidates-2.py')
    M.render(os.path.join(HERE, 'eureferences-candidates-2'), MARKS, TITLE, SUB)
