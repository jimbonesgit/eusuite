"""Shared by the 2026-12-04 candidate rounds (eutube, eustudio, eureferences).

Nothing new is invented here: colours, the 108-unit adaptive-icon space, the
safe zone (radius 31.5), the family row, the sheet layout, the vector-drawable
writer and the cairo tile are eumail's (eumail/art/candidates.py), imported as
eubooks/art/candidates.py imports them. Added: drawing through a fit (each
mark is centred on the tile and sized to the family standard of
scripts/family_icons.py), strokes along curves, the family row brought up to date (eumail
M12, euoffice E3, eubooks B3a), and writing a sheet to a named path.

Candidates only. Nothing here touches any app's icon.
"""
import importlib.util, math, os, shutil, subprocess, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.abspath(os.path.join(HERE, '..', '..'))


def load(name, *path):
    spec = importlib.util.spec_from_file_location(name, os.path.join(REPO, *path))
    mod = importlib.util.module_from_spec(spec); spec.loader.exec_module(mod)
    return mod


E = load('eumail_candidates', 'eumail', 'art', 'candidates.py')
_EUMAIL_FAMILY = E.family
f2, col, lerp, graduated = E.f2, E.col, E.lerp, E.graduated
G, C, SAFE = E.G, E.C, E.SAFE
FIT = 30.8

# the fit: every primitive below goes through T
K, DX, DY = 1.0, 0.0, 0.0


def T(p): return (C + (p[0] + DX - C) * K, C + (p[1] + DY - C) * K)


def _c(fill, x): return col(T((x, 0))[0]) if fill is None else fill
def dot(x, y, r, fill=None): return E.dot(*T((x, y)), r * K, fill)
def bar(p, q, w, fill='grad'): return E.bar(T(p), T(q), w * K, fill)
def poly(pts, fill='grad'): return E.poly([T(q) for q in pts], fill)
def rrect(x, y, w, h, r, fill='grad'): return E.rrect(*T((x, y)), w * K, h * K, round(r * K, 3), fill)
def rframe(x, y, w, h, r, t, fill='grad'): return E.rframe(*T((x, y)), w * K, h * K, round(r * K, 3), t * K, fill)
def ring(cx, cy, ro, ri, fill='grad'): return E.ring(*T((cx, cy)), round(ro * K, 3), round(ri * K, 3), fill)
def run(a, b, n, r, fill=None): return [dot(*lerp(a, b, i / (n - 1)), r, fill) for i in range(n)]
def path(*bars_): return [bar(a, b, w) for a, b, w in bars_]


def line(pts, w, fill='grad'):
    """Straight strokes joined round, through pts."""
    return [bar(a, b, w, fill) for a, b in zip(pts, pts[1:])]


def stroke(pts, w, fill='grad', caps=True):
    """A smooth curve through closely spaced pts, drawn w wide, round at both ends."""
    n = len(pts) - 1
    left, right = [], []
    for i, (x, y) in enumerate(pts):
        a, b = pts[max(0, i - 1)], pts[min(n, i + 1)]
        dx, dy = b[0] - a[0], b[1] - a[1]; L = math.hypot(dx, dy) or 1
        nx, ny = -dy / L * w / 2, dx / L * w / 2
        left.append((x + nx, y + ny)); right.append((x - nx, y - ny))
    out = [poly(left + right[::-1], fill)]
    if caps:
        for p in (pts[0], pts[-1]):
            out.append(dot(p[0], p[1], w / 2, fill if fill != 'grad' else None))
    return out


def arc_pts(cx, cy, R, a0, a1, n=64):
    """Points on a circle; angles in degrees clockwise from 12 o'clock, as a clock is read."""
    out = []
    for i in range(n + 1):
        a = math.radians(a0 + (a1 - a0) * i / n)
        out.append((cx + R * math.sin(a), cy - R * math.cos(a)))
    return out


def arc(cx, cy, R, a0, a1, w, fill='grad'): return stroke(arc_pts(cx, cy, R, a0, a1), w, fill)


def quad(p0, c, p1, t):
    u = 1 - t
    return (u * u * p0[0] + 2 * u * t * c[0] + t * t * p1[0], u * u * p0[1] + 2 * u * t * c[1] + t * t * p1[1])


def qfill(edges, fill='grad', n=48):
    pts = []
    for p0, c, p1 in edges:
        pts += [quad(p0, c, p1, i / n) for i in range(n)]
    return poly(pts, fill)


# ── measuring and fitting ──────────────────────────────────────────────────

def _ink(shapes, k=4):
    sys.path.insert(0, os.path.join(REPO, 'eumaps', 'art'))
    import cairo, build_icon
    surf = cairo.ImageSurface(cairo.FORMAT_A8, 108 * k, 108 * k)
    ctx = cairo.Context(surf); ctx.scale(k, k)
    for sh in shapes:
        if sh['fill'] == G: continue
        ctx.new_path(); build_icon.path_data(ctx, sh['d'])
        ctx.set_fill_rule(cairo.FILL_RULE_EVEN_ODD if sh.get('rule') == 'evenOdd' else cairo.FILL_RULE_WINDING)
        ctx.fill()
    surf.flush()
    data, stride, pts = surf.get_data(), surf.get_stride(), []
    for y in range(108 * k):
        row = bytes(data[y * stride:y * stride + 108 * k])
        xs = [x for x, v in enumerate(row) if v > 127]
        if xs: pts += [((xs[0] + 0.5) / k, (y + 0.5) / k), ((xs[-1] + 0.5) / k, (y + 0.5) / k)]
    return pts


def _hull_area(pts):
    pts = sorted(set(pts))
    def half(seq):
        h = []
        for p in seq:
            while len(h) >= 2 and (h[-1][0] - h[-2][0]) * (p[1] - h[-2][1]) - (h[-1][1] - h[-2][1]) * (p[0] - h[-2][0]) <= 0: h.pop()
            h.append(p)
        return h[:-1]
    h = half(pts) + half(pts[::-1])
    return abs(sum(h[i][0] * h[(i + 1) % len(h)][1] - h[(i + 1) % len(h)][0] * h[i][1] for i in range(len(h)))) / 2


def measure(shapes):
    """(reach from the centre, box, span) of what is really drawn (cairo, pixel by pixel). Span is
    scripts/family_icons.py's mark_span: the geometric mean of the box's and the convex hull's size."""
    pts = _ink(shapes)
    far = max(math.hypot(x - C, y - C) for x, y in pts)
    x0, x1 = min(p[0] for p in pts), max(p[0] for p in pts)
    y0, y1 = min(p[1] for p in pts), max(p[1] for p in pts)
    span = math.sqrt(math.sqrt((x1 - x0) * (y1 - y0)) * math.sqrt(_hull_area(pts)))
    return far, (x0, y0, x1, y1), span


# the family standard (scripts/family_icons.py, docs/LAUNCHER_AND_ICONS.md §7): the mark's span is 63 %
# of the 72 units a launcher shows, no ink past the safe zone, no box over 80 % of those 72; centred by its box
SPAN, BOX = 0.63 * 72, 0.80 * 72


def fitted(draw, nudge=(0.0, 0.0)):
    """The mark drawn, centred on the tile by its box and sized to the family standard, exactly as
    family_icons.py would size it once wired in. nudge moves it after centring (a play triangle sits
    by eye a little right of its box's centre)."""
    global K, DX, DY
    K, DX, DY = 1.0, 0.0, 0.0
    _, (x0, y0, x1, y1), _ = measure(draw())
    DX, DY = C - (x0 + x1) / 2 + nudge[0], C - (y0 + y1) / 2 + nudge[1]
    far, (x0, y0, x1, y1), span = measure(draw())
    K = min(SPAN / span, FIT / far, BOX / max(x1 - x0, y1 - y0))
    shapes = draw()
    K, DX, DY = 1.0, 0.0, 0.0
    return shapes


# ── the family as it is today ──────────────────────────────────────────────

def family():
    """eumail's family row, then the three chosen since: eumail (M12), euoffice (E3), eubooks (B3a)."""
    fam = _EUMAIL_FAMILY()
    vs = E._eutime().vector_to_svg
    for name, p in (('eumail', ('eumail', 'android', 'layer', 'res', 'drawable', 'eu_mark_placeholder.xml')),
                    ('euoffice', ('euoffice', 'art', 'mark-E3.xml')),
                    ('eubooks', ('eubooks', 'src', 'main', 'res', 'drawable', 'ic_launcher_foreground.xml'))):
        p = os.path.join(REPO, *p)
        if os.path.exists(p): fam.append((name, vs(p, f'f{name}')))
    return fam


E.family = family


def png(svg_path, png_path, W, H):
    """Headless Chrome, as every earlier sheet (ImageMagick's SVG renderer drops gradients)."""
    chrome = shutil.which('google-chrome') or shutil.which('chromium')
    if not chrome:
        print('NO CHROME: svg only'); return
    with tempfile.TemporaryDirectory() as prof:
        subprocess.run([chrome, '--headless', '--disable-gpu', '--hide-scrollbars', '--no-first-run',
                        f'--user-data-dir={prof}', f'--screenshot={png_path}',
                        f'--window-size={W},{H}', 'file://' + svg_path], check=False,
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def render(base, marks, title, subtitle, **kw):
    """eumail's sheet (family row, candidates large and at 48/32/24, each beside the family), written to base.svg/.png."""
    s, W, H = E.sheet(marks, title, subtitle, **kw)
    open(base + '.svg', 'w').write(s)
    png(base + '.svg', base + '.png', W, H)
    print(f'{os.path.relpath(base, REPO)} {W}x{H}')


def write_marks(marks, folder, app, script):
    """Each candidate as a vector drawable and a 512 px tile, as earlier rounds; reports the safe zone."""
    os.makedirs(folder, exist_ok=True)
    for k, desc, shapes in marks:
        r = measure(shapes)[0]
        print(f'{k}: reach {r:.1f} of {SAFE}', '' if r <= SAFE + 0.01 else '  <-- OUTSIDE the safe zone')
        xml = E.mark_xml(desc, shapes).replace('eumail mark candidate', f'{app} mark candidate').replace(
            'eumail/art/candidates.py', script)
        open(os.path.join(folder, f'mark-{k}.xml'), 'w').write(xml)
        E.tile_png(shapes, 512, os.path.join(folder, f'mark-{k}-512.png'))
