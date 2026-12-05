"""eubooks mark candidates (2026-11-27). Family parts only: LogoOrange -> LogoAmber
on the deep ground #0D0A08 and the dial's dots, here telling a book: an open
book, a page in mid-turn (the curl is eubooks' own gesture), a ribbon
bookmark, a highlighted line. Nothing borrowed from Kindle's or Apple Books'
marks (trademarks: no reader under a tree, no white open book on orange).
Fill-only shapes in the 108-unit adaptive-icon space, inside the safe zone
(radius 31.5 of 33). Drawing helpers, the family row, the sheet and the
safe-zone measure are eumail's (eumail/art/candidates.py), imported, not copied.

  python3 eubooks/art/candidates.py

writes
  eubooks/art/mark-candidates.svg / .png   the sheet: the family as it is (eumail's M12 and
                                           euoffice's E3 included), B1..B8 large and at
                                           launcher size, then each beside the family
  eubooks/art/mark-<name>.xml              each candidate as a vector drawable
  eubooks/art/mark-<name>-512.png          each candidate as a 512 px tile (cairo)
Nothing here is wired in until Jim picks.
"""
import importlib.util, math, os, shutil, subprocess

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.abspath(os.path.join(HERE, '..', '..'))


def _load(name, *path):
    spec = importlib.util.spec_from_file_location(name, os.path.join(REPO, *path))
    mod = importlib.util.module_from_spec(spec); spec.loader.exec_module(mod)
    return mod


E = _load('eumail_candidates', 'eumail', 'art', 'candidates.py')
_EUMAIL_FAMILY = E.family
f2, col, lerp, graduated = E.f2, E.col, E.lerp, E.graduated
G, C, SAFE = E.G, E.C, E.SAFE

# Each mark is drawn in design units and then fitted: K scales about the centre so the
# whole mark reaches FIT of the safe zone's 31.5 (measured by eumail's reach()).
K = 1.0
FIT = 30.8


def T(p): return (C + (p[0] - C) * K, C + (p[1] - C) * K)
def dot(x, y, r, fill=None): return E.dot(*T((x, y)), r * K, fill)
def bar(p, q, w, fill=G): return E.bar(T(p), T(q), w * K, fill)
def poly(pts, fill='grad'): return E.poly([T(q) for q in pts], fill)
def ring_out(pts, t, fill='grad'):
    outer = [T(q) for q in pts]; inner = E.inset(outer, t * K)
    return dict(d='M ' + ' L '.join(f'{f2(x)},{f2(y)}' for x, y in outer) + ' Z M ' +
                ' L '.join(f'{f2(x)},{f2(y)}' for x, y in inner) + ' Z', fill=fill, rule='evenOdd')


# ── strokes along curves ───────────────────────────────────────────────────

def quad(p0, c, p1, t):
    u = 1 - t
    return (u * u * p0[0] + 2 * u * t * c[0] + t * t * p1[0], u * u * p0[1] + 2 * u * t * c[1] + t * t * p1[1])


def qstroke(p0, c, p1, w, fill='grad', n=96):
    """A quadratic curve drawn w wide, round at both ends."""
    pts = [quad(p0, c, p1, i / n) for i in range(n + 1)]
    left, right = [], []
    for i, (x, y) in enumerate(pts):
        a, b = pts[max(0, i - 1)], pts[min(n, i + 1)]
        dx, dy = b[0] - a[0], b[1] - a[1]; L = math.hypot(dx, dy) or 1
        nx, ny = -dy / L * w / 2, dx / L * w / 2
        left.append((x + nx, y + ny)); right.append((x - nx, y - ny))
    return [poly(left + right[::-1], fill), dot(*p0, w / 2, fill if fill != 'grad' else col(T(p0)[0])),
            dot(*p1, w / 2, fill if fill != 'grad' else col(T(p1)[0]))]


def qfill(edges, fill='grad', n=96):
    """A closed shape whose edges are quadratic curves [(p0, c, p1), ...] (each one's p1 the next one's p0)."""
    pts = []
    for p0, c, p1 in edges:
        pts += [quad(p0, c, p1, i / n) for i in range(n)]
    return poly(pts, fill)


def run(a, b, n, r, fill=None):
    return [dot(*lerp(a, b, i / (n - 1)), r, fill) for i in range(n)]


# ── the open book, seen from the front ─────────────────────────────────────
# pages' top edges rise from the spine (54, SY) to the outer corners; bottoms dip to the spine
SY, TOP, BOT, SB, OX = 40.0, 35.0, 72.0, 76.0, 24.0


def book_outline(w=3.6):
    out = []
    for s in (-1, 1):
        ox = C + s * (C - OX)
        out += qstroke((C, SY), (C + s * 12.0, SY - 7.0), (ox, TOP), w)      # top edge
        out += qstroke((ox, TOP), (ox, (TOP + BOT) / 2), (ox, BOT), w)      # outer edge
        out += qstroke((ox, BOT), (C + s * 12.0, BOT - 1.0), (C, SB), w)    # bottom edge
    out += qstroke((C, SY), (C, (SY + SB) / 2), (C, SB), w)                 # the spine
    return out


def book_solid(gap=2.2):
    out = []
    for s in (-1, 1):
        ox = C + s * (C - OX); sx = C + s * gap / 2
        e = [((sx, SY), (sx + s * 12.0, SY - 7.0), (ox, TOP)), ((ox, TOP), (ox, (TOP + BOT) / 2), (ox, BOT)),
             ((ox, BOT), (sx + s * 12.0, BOT - 1.0), (sx, SB)), ((sx, SB), (sx, (SY + SB) / 2), (sx, SY))]
        if s > 0: e = [(b, c, a) for a, c, b in reversed(e)]
        out.append(qfill(e))
    return out


def text_dots(rows=(48.0, 56.0, 64.0), per=3, r=1.9, grow=True, fill=None):
    """Lines of text on both pages, in dots; growing left to right across the spread as the dial grows."""
    xs = [30.5, 37.0, 43.5][:per] + [64.5, 71.0, 77.5][:per]
    sizes = graduated(len(xs), r * 0.8, r * 1.25) if grow else [r] * len(xs)
    out = []
    for y in rows:
        for x, rr in zip(xs, sizes):
            out.append(dot(x, y, rr, fill))
    return out


# ── the candidates ─────────────────────────────────────────────────────────

def b1():
    """Open book in outline; its lines of text in dots growing across the spread."""
    return book_outline() + text_dots()


def reflect(p, a, b):
    """p mirrored across the line through a and b."""
    dx, dy = b[0] - a[0], b[1] - a[1]; L2 = dx * dx + dy * dy
    t = ((p[0] - a[0]) * dx + (p[1] - a[1]) * dy) / L2
    fx, fy = a[0] + t * dx, a[1] + t * dy
    return (2 * fx - p[0], 2 * fy - p[1])


def page_edges(s, cut=None):
    """One page's outline as strokes; with cut=(top_y, bottom_x) its outer bottom corner is folded away."""
    ox = C + s * (C - OX)
    out = qstroke((C, SY), (C + s * 12.0, SY - 7.0), (ox, TOP), 3.6)
    if cut is None:
        out += qstroke((ox, TOP), (ox, (TOP + BOT) / 2), (ox, BOT), 3.6)
        out += qstroke((ox, BOT), (C + s * 12.0, BOT - 1.0), (C, SB), 3.6)
    else:
        a, bx = cut
        out += qstroke((ox, TOP), (ox, (TOP + a) / 2), (ox, a), 3.6)
        # the bottom edge only up to where the fold meets it
        out += qstroke((bx, quad((ox, BOT), (C + s * 12.0, BOT - 1.0), (C, SB), (abs(ox - bx)) / abs(ox - C))[1]),
                       (C + s * 6.0, SB - 1.5), (C, SB), 3.6)
    return out


def b2():
    """An open book whose right page's corner is curling up as a finger turns it; text in dots."""
    out = page_edges(-1) + qstroke((C, SY), (C, (SY + SB) / 2), (C, SB), 3.6)
    ox = C + (C - OX)
    a = (ox, 54.0)                                   # where the fold leaves the outer edge
    b = (66.0, quad((ox, BOT), (C + 12.0, BOT - 1.0), (C, SB), (ox - 66.0) / (ox - C))[1])
    out += page_edges(1, cut=(a[1], b[0]))
    tip = reflect((ox, BOT), a, b)
    mid = ((a[0] + b[0]) / 2, (a[1] + b[1]) / 2)
    # the lifted corner: solid, its free edges bowed as paper bends
    # the fold is a straight crease; the two free edges bow a little, as lifted paper does
    out.append(qfill([(a, mid, b),
                      (b, ((b[0] + tip[0]) / 2 - 1.2, (b[1] + tip[1]) / 2 - 0.4), tip),
                      (tip, ((tip[0] + a[0]) / 2 + 0.3, (tip[1] + a[1]) / 2 - 1.2), a)]))
    for y in (47.0, 55.0, 63.0):
        out += [dot(x, y, r) for x, r in ((30.5, 1.6), (37.0, 1.8), (43.5, 2.0))]
    for y, n in ((47.0, 3), (55.0, 2)):
        out += [dot(x, y, r) for x, r in ((64.5, 2.1), (71.0, 2.3), (77.5, 2.5))[:n]]
    return out


def b3():
    """An open book, its right page lifting off as it turns: the left page in outline, the turning one solid."""
    out = page_edges(-1) + qstroke((C, SY), (C, (SY + SB) / 2), (C, SB), 3.6)
    out.append(qfill([((C + 1.5, SY), (64.0, 24.0), (79.0, 21.0)),
                      ((79.0, 21.0), (84.0, 42.0), (80.0, 62.0)),
                      ((80.0, 62.0), (66.0, 66.0), (C + 1.5, SB)),
                      ((C + 1.5, SB), (C + 1.5, (SY + SB) / 2), (C + 1.5, SY))]))
    for y in (47.0, 55.0, 63.0):
        out += [dot(x, y, r) for x, r in ((30.5, 1.6), (37.0, 1.8), (43.5, 2.0))]
    return out


def b4():
    """A solid open book, a dark line where the pages meet, a ribbon bookmark hanging from the spine."""
    out = book_solid()
    out.append(poly([(C - 4.0, SY + 8.0), (C + 4.0, SY + 8.0), (C + 4.0, 86.0), (C, 81.5), (C - 4.0, 86.0)], G))
    out.append(poly([(C - 2.6, SY + 9.0), (C + 2.6, SY + 9.0), (C + 2.6, 82.5), (C, 79.5), (C - 2.6, 82.5)], 'grad'))
    for y in (50.0, 58.0, 66.0):
        out += run((30.5, y), (43.0, y), 3, 1.7, G) + run((65.0, y), (77.5, y), 3, 1.7, G)
    return out


def b5():
    """An open book in outline, and above it the dial's dots fanning up from the spine: pages turning."""
    global SY, TOP, BOT, SB
    keep = (SY, TOP, BOT, SB)
    SY, TOP, BOT, SB = 52.0, 48.0, 76.0, 80.0
    out = book_outline(3.4)
    SY, TOP, BOT, SB = keep
    n = 9; sizes = graduated(n, 1.5, 3.0)
    for i in range(n):
        a = math.radians(180 - 180 * i / (n - 1))
        out.append(dot(C + 24.0 * math.cos(a), 48.0 - 20.0 * math.sin(a), sizes[i]))
    return out


def b6():
    """Open book in outline; one line of text is a highlight — a solid bar — among lines of small dots."""
    out = book_outline()
    out += run((30.5, 49.0), (43.5, 49.0), 3, 1.6) + run((64.5, 49.0), (77.5, 49.0), 3, 1.6)
    out.append(bar((29.0, 57.5), (45.0, 57.5), 5.2, 'grad'))
    out.append(bar((63.0, 57.5), (72.0, 57.5), 5.2, 'grad'))
    out += run((30.5, 66.0), (43.5, 66.0), 3, 1.6) + run((64.5, 66.0), (71.0, 66.0), 2, 1.6)
    return out


def b7():
    """A ribbon bookmark in outline, notched at the foot, the dial's dots falling down it, growing."""
    x0, x1, y0, y1, notch = 40.0, 68.0, 24.0, 84.0, 10.0
    out = [ring_out([(x0, y0), (x1, y0), (x1, y1), (C, y1 - notch), (x0, y1)], 4.0)]
    sizes = graduated(4, 1.8, 3.4)
    for i in range(4):
        out.append(dot(C, 35.0 + 9.5 * i, sizes[i]))
    return out


def b8():
    """B3, with lines of text on the turning page too, cut into it as dark dots."""
    out = b3()
    for y, n in ((40.0, 3), (48.0, 3), (56.0, 2)):
        out += [dot(x, y, r, G) for x, r in ((63.0, 1.7), (69.5, 1.9), (76.0, 2.1))[:n]]
    return out


# ── round 2 (Jim, 2026-11-27): B3 the other way round — the cover opening on the left (solid), the first
# page on the right in outline, its text drawn to read as lines of writing, quieter than euoffice's dot grid ──

def mx(p): return (2 * C - p[0], p[1])


def opening():
    """B3 mirrored: the right page in outline, the spine, and the cover lifting off to the left, solid."""
    out = page_edges(1) + qstroke((C, SY), (C, (SY + SB) / 2), (C, SB), 3.6)
    leaf = [((C + 1.5, SY), (64.0, 24.0), (79.0, 21.0)), ((79.0, 21.0), (84.0, 42.0), (80.0, 62.0)),
            ((80.0, 62.0), (66.0, 66.0), (C + 1.5, SB)), ((C + 1.5, SB), (C + 1.5, (SY + SB) / 2), (C + 1.5, SY))]
    out.append(qfill([(mx(a), mx(c), mx(b)) for a, c, b in leaf]))
    return out


TX0, TX1 = 59.5, 78.5          # where the right page's writing may run
ROWS = (46.5, 52.5, 58.5, 64.5)


def text_fine_dots():
    """Small equal dots close together, lines of differing length, the first indented."""
    out, step, r = [], 2.85, 1.05
    for y, (skip, n) in zip(ROWS, ((1, 6), (0, 7), (0, 7), (0, 4))):
        out += [dot(TX0 + step * (skip + k), y, r) for k in range(n)]
    return out


FILL = (0.88, 1.0, 0.94, 0.56)     # each line's share of the page's width: ragged, as writing is


def text_words():
    """Each line a few rounded strokes of word length, as handwriting seen from afar."""
    out, t, gap = [], 2.1, 2.2
    for y, words, fill in zip(ROWS, ((5.0, 7.5, 3.0), (7.0, 2.5, 6.5), (3.5, 9.5, 3.0), (6.0, 3.5)), FILL):
        # the line's words scaled (never their gaps) to its share of the width
        # a stroke's round ends reach t/2 past its length on each side: the space between words allows for both
        room = (TX1 - TX0) * fill - (len(words) - 1) * (gap + t) - t
        k = room / sum(words)
        x = TX0 + t / 2
        for wd in words:
            out.append(bar((x, y), (x + wd * k, y), t, 'grad')); x += wd * k + gap + t
    return out


def text_dot_words():
    """Words made of tight little dots (almost touching), a space between words."""
    out, r = [], 0.95
    for y, words, fill in zip(ROWS, ((3, 4, 2), (4, 2, 3), (2, 5, 2), (3, 2)), FILL):
        # a word gap is two dot steps; the step is set so the line fills its share
        slots = sum(words) - 1 + 2 * (len(words) - 1)
        step = ((TX1 - TX0) * fill - 2 * r) / slots
        x = TX0 + r
        for n in words:
            out += [dot(x + step * k, y, r) for k in range(n)]; x += step * (n + 2)
    return out


def text_lines():
    """Plain thin lines of differing length: writing reduced to its rhythm."""
    out = []
    for y, l in zip(ROWS, (16.5, 19.0, 18.0, 10.5)):
        out.append(bar((TX0, y), (TX0 + l, y), 1.9, 'grad'))
    return out


def b3r(text):
    return lambda: opening() + text()


DESIGNS = {
    'B1': ('Open book in outline, its text in dots growing across', b1),
    'B2': ('Open book, the right page\'s corner curling up as it turns', b2),
    'B3': ('Open book, the right page lifting off as it turns (solid)', b3),
    'B4': ('Solid open book with a ribbon bookmark', b4),
    'B5': ('Open book with the dial\'s dots fanning up: pages turning', b5),
    'B6': ('Open book; one line highlighted, the rest in dots', b6),
    'B7': ('A ribbon bookmark in outline, dots falling down it', b7),
    'B8': ('B3, with text on the turning page as dark dots', b8),
}


ROUND2 = {
    'B3a': ('The cover opening; text as fine dots in ragged lines', b3r(text_fine_dots)),
    'B3b': ('The cover opening; text as word-length strokes', b3r(text_words)),
    'B3c': ('The cover opening; words of tight little dots', b3r(text_dot_words)),
    'B3d': ('The cover opening; text as plain thin lines', b3r(text_lines)),
}


def fitted(draw):
    """The mark drawn, then drawn again scaled so it reaches FIT of the safe zone (never enlarged)."""
    global K
    K = 1.0
    k = min(1.0, FIT / E.reach(draw()))
    K = k
    shapes = draw()
    K = 1.0
    return shapes


MARKS = {k: (d, fitted(f)) for k, (d, f) in DESIGNS.items()}
MARKS2 = {k: (d, fitted(f)) for k, (d, f) in ROUND2.items()}


def mark_xml(desc, shapes):
    return E.mark_xml(desc, shapes).replace('eumail mark candidate', 'eubooks mark candidate').replace(
        'eumail/art/candidates.py', 'eubooks/art/candidates.py')


def family():
    """eumail's family row, then eumail (M12) and euoffice (E3), the two chosen since."""
    fam = _EUMAIL_FAMILY()
    vs = E._eutime().vector_to_svg
    for name, path in (('eumail', os.path.join(REPO, 'eumail', 'android', 'layer', 'res', 'drawable', 'eu_mark_placeholder.xml')),
                       ('euoffice', os.path.join(REPO, 'euoffice', 'art', 'mark-E3.xml'))):
        if os.path.exists(path): fam.append((name, vs(path, f'f{name}')))
    return fam


def render(name, marks, title, subtitle, **kw):
    E.family = family
    s, W, H = E.sheet(marks, title, subtitle, **kw)
    svg = os.path.join(HERE, f'{name}.svg')
    open(svg, 'w').write(s)
    chrome = shutil.which('google-chrome') or shutil.which('chromium')
    if chrome:
        subprocess.run([chrome, '--headless', '--disable-gpu', '--hide-scrollbars',
                        f'--screenshot={os.path.join(HERE, name + ".png")}',
                        f'--window-size={W},{H}', 'file://' + svg], check=False,
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    print(f'{name} {W}x{H}', 'png by chrome' if chrome else 'NO CHROME: svg only')


if __name__ == '__main__':
    for k, (desc, shapes) in MARKS.items():
        r = E.reach(shapes)
        print(f'{k}: reach {r:.1f} of {SAFE}', '' if r <= SAFE + 0.01 else '  <-- OUTSIDE the safe zone')
        open(os.path.join(HERE, f'mark-{k}.xml'), 'w').write(mark_xml(desc, shapes))
        E.tile_png(shapes, 512, os.path.join(HERE, f'mark-{k}-512.png'))
    render('mark-candidates', [(k, d, sh) for k, (d, sh) in MARKS.items()], 'eubooks — candidate marks',
           'A book told with the dial\'s dots, LogoOrange → LogoAmber on #0D0A08. Jim picks.')
    for k, (desc, shapes) in MARKS2.items():
        r = E.reach(shapes)
        print(f'{k}: reach {r:.1f} of {SAFE}', '' if r <= SAFE + 0.01 else '  <-- OUTSIDE the safe zone')
        open(os.path.join(HERE, f'mark-{k}.xml'), 'w').write(mark_xml(desc, shapes))
        E.tile_png(shapes, 512, os.path.join(HERE, f'mark-{k}-512.png'))
    render('mark-candidates-2', [('B3', 'Round 1, for reference', MARKS['B3'][1])] +
           [(k, d, sh) for k, (d, sh) in MARKS2.items()], 'eubooks — candidate marks, round 2',
           'B3 the other way round (Jim, 2026-11-27): the cover opening on the left, the first page\'s text on the right, quieter than a grid.')
