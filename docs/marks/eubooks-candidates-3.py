"""eubooks mark candidates, round 3 (2026-12-27): B9 to B17, flat, straight, the dots large. For Jim to choose from.

Jim, 2026-12-27: "eubooks logo I think dots need to be bigger they look too small becoming lines maybe, and I think
lines should be straight not curved other logos don't have 3d texturing in the same way all are quite flat so should
be flat for consistency. Maybe symmetrical is better."

So: no curl, no perspective, no shading; straight edges; every dot at least as large as the family's other dots (the
script measures them, and says each candidate's on the sheet); five of them symmetrical, four not, for contrast.
B1 to B8 and B3a to B3d were rounds 1 and 2 (eubooks/art/); these go on from B9.

Thrown out after looking at them at 24 px: an open book as one outline with a dotted spine (it came too near eumail's
and eumessages' marks), two solid pages with four dots cut out of each (a pair of dice), a title of two dots (a face),
and every version whose dots stood less than about 1.3 px apart.

  python3 docs/marks/eubooks-candidates-3.py    ->  eubooks-candidates-3.svg and .png

Sheet only. Nothing here touches any app's icon: B3a stays eubooks' mark until Jim picks.

Every tile on the sheet, the family's and the candidates', is drawn by scripts/family_icons.py, the one renderer the
real icons come from, sized and centred to the family standard; the 48 px and 24 px tiles are its own bitmaps, pixel
for pixel, and the 24 px one is shown again with each pixel four across. The PNG is the SVG read by librsvg (GdkPixbuf),
so no browser is started. docs/marks/euoffice-candidates-2.py uses the sheet from here.
"""
import base64, importlib.util, io, math, os, re, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.abspath(os.path.join(HERE, '..', '..'))


def _load(name, path):
    s = importlib.util.spec_from_file_location(name, path); m = importlib.util.module_from_spec(s); s.loader.exec_module(m); return m


M = _load('marks_common', os.path.join(HERE, 'marks_common.py'))
E = M.E
FI = _load('family_icons', os.path.join(REPO, 'scripts', 'family_icons.py'))
import cairo  # noqa: E402  (family_icons has put the family's path reader on the path)

G = M.G
DOTS = []          # the dots of the design being drawn: (x, y, r) as drawn


def dot(x, y, r, fill=None):
    DOTS.append((M.T((x, y)), r * M.K))
    return M.dot(x, y, r, fill)


def box(x0, y0, x1, y1, r=2.0, fill='grad'): return M.rrect(x0, y0, x1 - x0, y1 - y0, r, fill)
def frame(x0, y0, x1, y1, t, r=2.5): return M.rframe(x0, y0, x1 - x0, y1 - y0, r, t)


# ── the candidates ─────────────────────────────────────────────────────────

def b9():
    """An open book seen straight on: two pages in outline, the spine a column of dots."""
    return [frame(20, 35, 46, 73, 4.6), frame(62, 35, 88, 73, 4.6)] + [dot(54, 41 + i * 13, 3.9) for i in range(3)]


def b10():
    """Two pages, two plain rectangles; the spine three large dots between them."""
    return [box(20, 35, 45, 73), box(63, 35, 88, 73)] + [dot(54, 41 + i * 13, 4.2) for i in range(3)]


def b11():
    """An open book in outline, the spine a solid line; on each page four dots, two lines of text."""
    out = [frame(18, 34, 90, 74, 4.6), M.bar((54, 36), (54, 72), 4.6)]
    for cx in (37.15, 70.85):
        out += [dot(cx + dx, 54 + dy, 3.5) for dy in (-6.2, 6.2) for dx in (-6.2, 6.2)]
    return out


def b12():
    """An open book, solid, its top and bottom edges straight to the spine; the spine three dots cut out."""
    out = [M.poly([(20, 34), (54, 42), (88, 34), (88, 72), (54, 80), (20, 72)])]
    return out + [dot(54, 49 + i * 12, 3.6, G) for i in range(3)]


def b13():
    """A closed book, solid; its ribbon a column of dots down the cover and out below."""
    out = [box(33, 24, 75, 66, 3.0)]
    out += [dot(54, 33 + i * 12, 3.6, G) for i in range(3)]
    return out + [dot(54, 74, 3.6), dot(54, 86, 3.6)]


def b14():
    """A closed book in outline, its spine solid; the title three ragged lines of dots."""
    out = [frame(28, 28, 80, 80, 4.6, 3.0), box(28, 28, 39.5, 80, 3.0)]
    for j, n in enumerate((2, 2, 1)):
        out += [dot(51.3 + i * 12.5, 41.5 + j * 12.5, 3.7) for i in range(n)]
    return out


def b15():
    """A closed book, solid, the spine a cut line; the title a row of three dots cut out."""
    out = [box(31, 28, 79, 80, 3.0), M.bar((41.5, 29), (41.5, 79), 2.6, G)]
    return out + [dot(50.5 + i * 11.0, 45, 3.3, G) for i in range(3)]


def b16():
    """Books on a shelf: three spines, solid, straight; the shelf a row of dots."""
    out = [box(29, 30, 43, 74), box(47, 38, 61, 74), box(65, 33, 79, 74)]
    return out + [dot(32.5 + i * 14.33, 84, 3.9) for i in range(4)]


def b17():
    """The page read turns to dots: the left page solid, the right one six dots."""
    out = [box(22, 33, 50, 75)]
    return out + [dot(63 + i * 13.5, 39 + j * 15, 4.0) for j in range(3) for i in range(2)]


DESIGNS = {
    'B9': ('Open book, two pages in outline; the spine in dots', 'symmetrical', b9),
    'B10': ('Two plain pages; the spine three large dots', 'symmetrical', b10),
    'B11': ('Open book in outline; two lines of dots a page', 'symmetrical', b11),
    'B12': ('Open book, solid, straight edges; the spine dots cut out', 'symmetrical', b12),
    'B13': ('Closed book, solid; its ribbon a column of dots', 'symmetrical', b13),
    'B14': ('Closed book in outline, solid spine; the title in dots', 'not symmetrical', b14),
    'B15': ('Closed book, solid; the title three dots cut out', 'not symmetrical', b15),
    'B16': ('Three spines on a shelf of dots', 'not symmetrical', b16),
    'B17': ('The page read turns to dots', 'not symmetrical', b17),
}


def build(designs):
    """[(label, description, shapes, dots as drawn)], each sized and centred as marks_common does."""
    out = []
    for k, (desc, kind, f) in designs.items():
        def draw(f=f):
            del DOTS[:]
            return f()
        shapes = M.fitted(draw)
        out.append((k, desc, shapes, list(DOTS), kind))
    return out


# ── measuring dots ─────────────────────────────────────────────────────────

def family_paths():
    """Every app's current mark, the file its icon is drawn from (scripts/family_icons.py)."""
    return [(a, os.path.join(REPO, FI.TILE_EXTRA[a]) if a in FI.TILE_EXTRA else FI.src(a)) for a in list(FI.MARKS) + list(FI.TILE_EXTRA)]


def drawn_dots(path, px=432):
    """Dots found in the icon as it is drawn: every separate part of the mark that is round. Their widths as shares
    of the tile. (Dots that touch another part, or are cut out of one, are not found this way.)"""
    s = FI.tile(path, px, ground=False); s.flush()
    data, st = bytes(s.get_data()), s.get_stride()
    on = [[data[y * st + x * 4 + 3] > 100 for x in range(px)] for y in range(px)]
    out = []
    for y in range(px):
        for x in range(px):
            if not on[y][x]: continue
            on[y][x] = False; stack = [(x, y)]; x0 = x1 = x; y0 = y1 = y; area = 0
            while stack:
                cx, cy = stack.pop(); area += 1
                x0, x1, y0, y1 = min(x0, cx), max(x1, cx), min(y0, cy), max(y1, cy)
                for nx, ny in ((cx + 1, cy), (cx - 1, cy), (cx, cy + 1), (cx, cy - 1)):
                    if 0 <= nx < px and 0 <= ny < px and on[ny][nx]:
                        on[ny][nx] = False; stack.append((nx, ny))
            w, h = x1 - x0 + 1, y1 - y0 + 1
            if abs(w - h) <= max(2, 0.07 * w) and abs(area / (w * h) - math.pi / 4) < 0.04:
                out.append((w + h) / 2 / px)
    return out


def candidate_dots(path, dots):
    """(smallest width, largest width, least clear space between two) of a candidate's dots, as shares of the tile:
    from the radii as drawn and the size family_icons.py gives the mark."""
    s = FI.placement(path)[0] / 108
    gap = min((math.hypot(a[0] - b[0], a[1] - b[1]) - ra - rb for i, (a, ra) in enumerate(dots) for b, rb in dots[i + 1:]), default=0)
    return min(2 * r for _, r in dots) * s, max(2 * r for _, r in dots) * s, gap * s


# ── the sheet ──────────────────────────────────────────────────────────────

def _png_uri(surf):
    b = io.BytesIO(); surf.write_to_png(b)
    return 'data:image/png;base64,' + base64.b64encode(b.getvalue()).decode()


def bitmap(path, px, x, y, times=1):
    """The icon as family_icons.py draws it at px, placed pixel for pixel (times: each pixel that many across)."""
    s = FI.tile(path, px)
    if times > 1:
        big = cairo.ImageSurface(cairo.FORMAT_ARGB32, px * times, px * times); c = cairo.Context(big)
        c.scale(times, times); c.set_source_surface(s, 0, 0); c.get_source().set_filter(cairo.FILTER_NEAREST); c.paint()
        s = big
    return f'<image href="{_png_uri(s)}" x="{x}" y="{y}" width="{px * times}" height="{px * times}"/>'


_N = [0]


def vector(path, x, y, size):
    """The same icon as a drawing (family_icons.py's tile_svg), at any size."""
    _N[0] += 1; p = f'v{_N[0]}_'
    s = FI.tile_svg(path)
    s = s[s.index('>') + 1:s.rindex('</svg>')]
    s = re.sub(r'id="g(\d+)"', rf'id="{p}\1"', s); s = re.sub(r'url\(#g(\d+)\)', rf'url(#{p}\1)', s)
    return f'<g transform="translate({x},{y}) scale({size / 108})">{s}</g>'


def px24(v): return f'{v * 24:.1f}'


def sheet(base, title, lines, now, marks, app, cols=4, script=''):
    """now: (label, path, description). marks: build()'s list. Writes base.svg and base.png."""
    tmp = tempfile.mkdtemp(prefix='eu-marks-')
    cells = []
    fam = family_paths()
    fam_dots = {a: drawn_dots(p) for a, p in fam}
    d = fam_dots[app]
    cells.append((now[0], now[2], now[1], f'dots {px24(min(d))} px across at 24 px ({min(d) * 100:.1f} % of the tile)' if d else '', ''))
    least = []
    for k, desc, shapes, dots, kind in marks:
        p = os.path.join(tmp, f'mark-{k}.xml')
        open(p, 'w').write(E.mark_xml(desc, shapes))
        lo, hi, gap = candidate_dots(p, dots)
        size = px24(lo) if hi - lo < 0.004 else f'{px24(lo)} to {px24(hi)}'
        cells.append((k, desc, p, f'dots {size} px across, {px24(gap)} px apart at 24 px ({lo * 100:.1f} % of the tile)', kind))
        least.append(lo)
        print(f'{k}: dots {lo * 100:.1f}..{hi * 100:.1f} % of the tile = {px24(lo)}..{px24(hi)} px at 24, {px24(gap)} px apart')

    T, INK, MUTED, BG = E.text, E.INK, E.MUTED, E.BG
    pad, W = 40, 1560
    out = []
    y = pad
    out.append(T(pad, y + 22, title, 26, anchor='start', weight=600))
    others = [v for a, dd in fam_dots.items() if a != app for v in dd]
    lines = [ln.format(fam_lo=px24(min(others)), fam_hi=px24(max(others)), now=px24(min(d)), cand=px24(min(least))) for ln in lines]
    for i, ln in enumerate(lines):
        out.append(T(pad, y + 50 + i * 21, ln, 14, MUTED, 'start'))
    y += 50 + len(lines) * 21 + 14

    out.append(T(pad, y + 14, 'Now, then the candidates: large, then 48 px and 24 px as the icon is really drawn, and the 24 px one with each pixel four across',
                 15, MUTED, 'start', 600)); y += 32
    big = 176
    cw = (W - 2 * pad) / cols
    for i, (k, desc, p, fig, kind) in enumerate(cells):
        x = pad + (i % cols) * cw
        if i and i % cols == 0: y += big + 92
        out.append(vector(p, x, y, big))
        sx = int(x + big + 18)
        out.append(bitmap(p, 48, sx, y))
        out.append(bitmap(p, 24, sx + 62, y + 24))
        out.append(bitmap(p, 24, sx, y + big - 96, times=4))
        out.append(T(sx + 104, y + big - 6, '24 px ×4', 10.5, MUTED, 'start'))
        out.append(T(x, y + big + 28, k, 18, INK, 'start', 600))
        if kind: out.append(T(x + 14 + 11 * len(k), y + big + 28, kind, 12.5, MUTED, 'start'))
        out.append(T(x, y + big + 48, desc, 12.5, MUTED, 'start'))
        out.append(T(x, y + big + 66, fig, 12, INK if i else '#FBB82E', 'start'))
    y += big + 100

    out.append(T(pad, y + 14, 'The family today at 48 px; under each name, how wide its dots are at 24 px', 15, MUTED, 'start', 600)); y += 30
    fs, fg_ = 48, 22
    for i, (a, p) in enumerate(fam):
        x = pad + i * (fs + fg_)
        out.append(bitmap(p, 48, x, y))
        out.append(T(x + fs / 2, y + fs + 16, a, 10, MUTED))
        dd = fam_dots[a]
        if dd: out.append(T(x + fs / 2, y + fs + 31, px24(min(dd)) if max(dd) - min(dd) < 0.004 else f'{px24(min(dd))}–{px24(max(dd))}', 10.5, INK))
    y += fs + 52

    out.append(T(pad, y + 14, 'At 24 px: the family, then the candidates', 15, MUTED, 'start', 600)); y += 30
    for i, (a, p) in enumerate(fam):
        out.append(bitmap(p, 24, pad + i * 40, y))
    y += 24 + 16
    for i, (k, desc, p, fig, kind) in enumerate(cells):
        out.append(bitmap(p, 24, pad + i * 64, y))
        out.append(T(pad + i * 64 + 12, y + 24 + 15, k, 10.5, MUTED))
    y += 24 + 30
    if script: out.append(T(pad, y + 12, f'Made by {script}. Sheet only: no icon is changed until Jim picks.', 12, MUTED, 'start')); y += 20
    H = int(y + pad)
    svg = (f'<svg xmlns="http://www.w3.org/2000/svg" width="{W}" height="{H}" viewBox="0 0 {W} {H}">'
           f'<rect width="{W}" height="{H}" fill="{BG}"/>' + ''.join(out) + '</svg>\n')
    open(base + '.svg', 'w').write(svg)
    import gi
    gi.require_version('GdkPixbuf', '2.0')
    from gi.repository import GdkPixbuf
    GdkPixbuf.Pixbuf.new_from_file(base + '.svg').savev(base + '.png', 'png', [], [])
    for f in os.listdir(tmp): os.remove(os.path.join(tmp, f))
    os.rmdir(tmp)
    print(f'{os.path.relpath(base, REPO)} {W}x{H}')
    return fam_dots


if __name__ == '__main__':
    sheet(os.path.join(HERE, 'eubooks-candidates-3'), 'eubooks — candidate marks, round 3: flat, straight, larger dots',
          ['Jim, 2026-12-27: “dots need to be bigger they look too small becoming lines maybe … lines should be straight not curved … '
           'should be flat for consistency. Maybe symmetrical is better.”',
           'No curl, no perspective, no shading. The first five are symmetrical, the last four are not. Every tile is drawn by the family’s '
           'own icon renderer, sized to the family standard.',
           'Dot sizes are measured from the icons as drawn: the other apps’ dots are {fam_lo} to {fam_hi} px across at 24 px (each one’s figure is '
           'under its name below); eubooks’ are {now} px and touch. Every candidate’s are {cand} px or more.'],
          ('now: B3a', FI.src('eubooks'), 'The mark eubooks has today'), build(DESIGNS), 'eubooks',
          script='docs/marks/eubooks-candidates-3.py')
