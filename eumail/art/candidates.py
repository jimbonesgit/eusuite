"""eumail mark candidates (Jim, 2026-11-20: "eumail logo is where?" — only a
placeholder of three dots so far). Family parts only: LogoOrange -> LogoAmber
on the deep ground #0D0A08 and the dial's dots, here telling a letter: an
envelope traced, perforated or flapped in dots, an @ of dots, a stamp's
perforations. Nothing borrowed from Thunderbird's bird-round-an-envelope or
Gmail's coloured M (both trademarks); no paper plane either (that is eusync).
Fill-only shapes in the 108-unit adaptive-icon space, inside the safe zone
(radius 31.5 of 33). Method, colours, family row and safe-zone measure follow
euclock/art/candidates.py and eulock/art/candidates.py (whose launcher reader
is reused from euclock's script, not copied).

  python3 eumail/art/candidates.py

writes
  eumail/art/mark-candidates.svg   the sheet: the family as it is, then M1..M8
                                   large and at launcher size (48, 32, 24 px),
                                   then each one on a row of the family
  eumail/art/mark-candidates.png   the sheet rendered by headless Chrome
                                   (ImageMagick's SVG renderer drops gradients)
  eumail/art/mark-<name>.xml       each candidate as a vector drawable
  eumail/art/mark-<name>-512.png   each candidate as a 512 px tile (cairo)
The pick is copied by hand over eumail/android/layer/res/drawable/eu_mark_placeholder.xml
(apply.py lays it as the launcher foreground). Until then nothing here is wired in.
"""
import importlib.util, math, os, shutil, subprocess, sys

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.abspath(os.path.join(HERE, '..', '..'))
O = (0xFD, 0x5F, 0x3A); A = (0xFB, 0xB8, 0x2E); G = '#0D0A08'   # eu-look EuPalette.LogoOrange / LogoAmber, ground
SAFE = 31.5
C = 54.0
X0, X1 = 26.0, 82.0          # the gradient's run, as euclock's, euweather's and euview's marks


def f2(v): return f'{v:.2f}'


def mix(t):
    t = max(0.0, min(1.0, t))
    return '#%02X%02X%02X' % tuple(round(O[i] + (A[i] - O[i]) * t) for i in range(3))


def col(x): return mix((x - X0) / (X1 - X0))


# ── shapes: dict(d, fill[, rule]) — fill 'grad' | '#RRGGBB'; G = a cut into what lies beneath ──

def dot(x, y, r, fill=None):
    d = f'M {f2(x - r)},{f2(y)} a {f2(r)},{f2(r)} 0 1,0 {f2(2 * r)},0 a {f2(r)},{f2(r)} 0 1,0 {f2(-2 * r)},0 Z'
    return dict(d=d, fill=fill or col(x))


def rrect_d(x, y, w, h, r):
    return (f'M {f2(x + r)},{f2(y)} L {f2(x + w - r)},{f2(y)} A {r},{r} 0 0,1 {f2(x + w)},{f2(y + r)} '
            f'L {f2(x + w)},{f2(y + h - r)} A {r},{r} 0 0,1 {f2(x + w - r)},{f2(y + h)} L {f2(x + r)},{f2(y + h)} '
            f'A {r},{r} 0 0,1 {f2(x)},{f2(y + h - r)} L {f2(x)},{f2(y + r)} A {r},{r} 0 0,1 {f2(x + r)},{f2(y)} Z')


def rrect(x, y, w, h, r, fill='grad'):
    return dict(d=rrect_d(x, y, w, h, r), fill=fill)


def rframe(x, y, w, h, r, t, fill='grad'):
    """A rounded-rectangle outline of thickness t (even-odd), as eumessages' bubble is drawn."""
    return dict(d=rrect_d(x, y, w, h, r) + ' ' + rrect_d(x + t, y + t, w - 2 * t, h - 2 * t, max(0.5, r - t)),
                fill=fill, rule='evenOdd')


def bar(p, q, w, fill=G):
    """A round-ended bar from p to q."""
    h = w / 2
    dx, dy = q[0] - p[0], q[1] - p[1]
    L = math.hypot(dx, dy); ux, uy = dx / L, dy / L; nx, ny = -uy, ux
    d = (f'M {f2(p[0] + nx * h)},{f2(p[1] + ny * h)} L {f2(q[0] + nx * h)},{f2(q[1] + ny * h)} '
         f'A {h},{h} 0 0,0 {f2(q[0] - nx * h)},{f2(q[1] - ny * h)} L {f2(p[0] - nx * h)},{f2(p[1] - ny * h)} '
         f'A {h},{h} 0 0,0 {f2(p[0] + nx * h)},{f2(p[1] + ny * h)} Z')
    return dict(d=d, fill=fill)


def poly(pts, fill='grad'):
    return dict(d='M ' + ' L '.join(f'{f2(x)},{f2(y)}' for x, y in pts) + ' Z', fill=fill)


def ring(cx, cy, ro, ri, fill='grad'):
    d = (f'M {f2(cx - ro)},{f2(cy)} a {ro},{ro} 0 1,0 {f2(2 * ro)},0 a {ro},{ro} 0 1,0 {f2(-2 * ro)},0 Z '
         f'M {f2(cx - ri)},{f2(cy)} a {ri},{ri} 0 1,0 {f2(2 * ri)},0 a {ri},{ri} 0 1,0 {f2(-2 * ri)},0 Z')
    return dict(d=d, fill=fill, rule='evenOdd')


def lerp(p, q, t): return (p[0] + (q[0] - p[0]) * t, p[1] + (q[1] - p[1]) * t)


def chevron(x0, y0, x1, apex_y, w, fill=G):
    """The envelope's flap: a V from the two top corners down to the middle."""
    a = ((x0 + x1) / 2, apex_y)
    return [bar((x0, y0), a, w, fill), bar(a, (x1, y0), w, fill)]


def graduated(n, lo, hi): return [lo + (hi - lo) * i / (n - 1) for i in range(n)]


# ── the candidates ─────────────────────────────────────────────────────────

def m1():
    """The envelope traced in dots: its outline in dots every 11 units, the flap a V of dots (closed top: an open top reads as an M, too near Gmail)."""
    x0, y0, x1, y1, r = 32.0, 37.5, 76.0, 70.5, 3.0
    out = []
    for i in range(5):
        x = x0 + (x1 - x0) * i / 4
        out += [dot(x, y0, r), dot(x, y1, r)]
    for j in (1, 2):
        y = y0 + (y1 - y0) * j / 3
        out += [dot(x0, y, r), dot(x1, y, r)]
    apex = (C, 61.0)
    for t in (1 / 3, 2 / 3, 1.0):
        out.append(dot(*lerp((x0, y0), apex, t), r))
        if t < 1: out.append(dot(*lerp((x1, y0), apex, t), r))
    return out


def m2():
    """A solid envelope coming in from the left behind three dots that shrink away (eumaps' trail grammar)."""
    x0, y0, w, h = 45.0, 41.0, 37.0, 26.0
    return ([rrect(x0, y0, w, h, 4.0)] + chevron(x0 + 3.4, y0 + 3.4, x0 + w - 3.4, y0 + 14.5, 3.0) +
            [dot(38.5, 54, 3.1), dot(31.5, 54, 2.35), dot(25.8, 54, 1.65)])


def m3():
    """A solid envelope whose flap is a perforation of dark dots, growing to the point like the dial."""
    x0, y0, w, h = 30.0, 37.0, 48.0, 34.0
    out = [rrect(x0, y0, w, h, 5.0)]
    a, b, apex = (x0 + 4.5, y0 + 4.0), (x0 + w - 4.5, y0 + 4.0), (C, y0 + 20.5)
    sizes = graduated(5, 1.3, 2.4)
    for i in range(5):
        t = i / 4
        out.append(dot(*lerp(a, apex, t), sizes[i], G))
        if i < 4: out.append(dot(*lerp(b, apex, t), sizes[i], G))
    return out


def m4():
    """An open envelope (pocket with a V top) and the dial's dots rising out of it as a fan, growing to the middle."""
    x0, x1, top, bot, notch = 31.0, 77.0, 52.0, 74.0, 63.0
    r = 4.5
    pocket = dict(d=(f'M {f2(x0)},{f2(top)} L {f2(C)},{f2(notch)} L {f2(x1)},{f2(top)} '
                     f'L {f2(x1)},{f2(bot - r)} A {r},{r} 0 0,1 {f2(x1 - r)},{f2(bot)} L {f2(x0 + r)},{f2(bot)} '
                     f'A {r},{r} 0 0,1 {f2(x0)},{f2(bot - r)} Z'), fill='grad')
    out = [pocket]
    sizes = [2.3, 2.9, 3.5, 2.9, 2.3]
    for i, ang in enumerate((-64, -32, 0, 32, 64)):
        a = math.radians(ang)
        out.append(dot(C + 20 * math.sin(a), 56 - 20 * math.cos(a), sizes[i]))
    return out


def m5():
    """An @ — the inner a solid, its tail a spiral of the dial's dots growing round from the stem."""
    out = [ring(51.5, 54, 10.2, 5.0), bar((61.7, 45.5), (61.7, 57.0), 5.0, 'grad')]
    R, n = 24.0, 11
    sizes = graduated(n, 3.3, 1.7)
    # from just under the stem (clock 100°) round anticlockwise over the top to 145°
    for i in range(n):
        ang = math.radians(100 - (315 * i / (n - 1)))
        x, y = C + R * math.sin(ang), C - R * math.cos(ang)
        out.append(dot(x, y, sizes[i]))
    return out


def m6():
    """A solid envelope with one big dot on its corner: a letter waiting (dark gap round the dot)."""
    x0, y0, w, h = 29.0, 41.0, 46.0, 32.0
    bx, by = 72.5, 41.5
    return ([rrect(x0, y0, w, h, 5.0)] + chevron(x0 + 3.6, y0 + 3.6, x0 + w - 3.6, y0 + 18.0, 3.2) +
            [dot(bx, by, 9.6, G), dot(bx, by, 6.6, col(bx))])


def m7():
    """A stamp: its perforated edge bitten by dark dots, the flap's V cut across it."""
    x0, y0, w, h = 32.0, 35.0, 44.0, 38.0
    out = [rrect(x0, y0, w, h, 1.2)]
    r, nx, ny = 2.2, 6, 5
    for i in range(nx + 1):
        x = x0 + w * i / nx
        out += [dot(x, y0, r, G), dot(x, y0 + h, r, G)]
    for j in range(1, ny):
        y = y0 + h * j / ny
        out += [dot(x0, y, r, G), dot(x0 + w, y, r, G)]
    out += [rframe(x0 + 6.5, y0 + 7.5, w - 13, h - 15, 2.0, 2.4, G)]
    out += chevron(x0 + 9.5, y0 + 10.5, x0 + w - 9.5, y0 + 21.0, 2.4)
    return out


def m8():
    """An outlined envelope, as eumessages' bubble is outlined, its flap a V of dots growing to the point."""
    x0, y0, w, h = 30.0, 37.0, 48.0, 34.0
    out = [rframe(x0, y0, w, h, 6.0, 4.2)]
    a, b, apex = (x0 + 8.0, y0 + 9.0), (x0 + w - 8.0, y0 + 9.0), (C, y0 + 21.0)
    sizes = graduated(4, 1.8, 3.2)
    for i in range(4):
        t = i / 3
        out.append(dot(*lerp(a, apex, t), sizes[i]))
        if i < 3: out.append(dot(*lerp(b, apex, t), sizes[i]))
    return out


MARKS = {
    'M1': ('The envelope traced in dots, the flap a V of dots', m1()),
    'M2': ('Solid envelope arriving behind a trail of three dots', m2()),
    'M3': ('Solid envelope, the flap a perforation of dark dots', m3()),
    'M4': ('Open envelope, a fan of the dial\'s dots rising out', m4()),
    'M5': ('An @: solid a, the tail a spiral of dots', m5()),
    'M6': ('Solid envelope, one big dot on its corner: mail waiting', m6()),
    'M7': ('A stamp: edge bitten by dots, an envelope inside', m7()),
    'M8': ('Outlined envelope (as eumessages), the flap in dots', m8()),
}


# ── round 2 (Jim, 2026-11-20: "m4 and m8 are best. m8 i like the solid
#    rectangle outline and dots as the flap. want to see version with flap open
#    like m4 still angled, and m8 but with smaller more regular dots") ──

def run(a, b, n, r):
    """n equal dots of radius r, evenly from a to b (both ends included)."""
    return [dot(*lerp(a, b, i / (n - 1)), r) for i in range(n)]


def m8_closed(n, r, depth=21.0, inset=8.0):
    """M8's outline; the flap a V of n equal, evenly spaced dots per side (the point shared)."""
    x0, y0, w, h = 30.0, 37.0, 48.0, 34.0
    apex = (C, y0 + depth)
    return ([rframe(x0, y0, w, h, 6.0, 4.2)] + run((x0 + inset, y0 + inset + 1), apex, n, r) +
            run((x0 + w - inset, y0 + inset + 1), apex, n, r)[:-1])


def m8_open(rise, n, r=None, sizes=None, w=44.0, h=26.0):
    """M8's outline lowered to make room; the flap thrown open above it as a rising
    line of dots from the top corners to a point `rise` above the top edge (M4's angle).
    Equal dots (r) or growing to the point (sizes, as M8)."""
    t = 4.2
    total = rise + h
    y0 = C - total / 2 + rise                 # the frame's top edge; the whole centred
    x0 = C - w / 2
    a, b = (x0 + 3.0, y0 - 3.5), (x0 + w - 3.0, y0 - 3.5)
    apex = (C, y0 - rise)
    out = [rframe(x0, y0, w, h, 5.5, t)]
    for i in range(n):
        rr = sizes[i] if sizes else r
        out.append(dot(*lerp(a, apex, i / (n - 1)), rr))
        if i < n - 1: out.append(dot(*lerp(b, apex, i / (n - 1)), rr))
    return out


def inset(pts, t):
    """A simple polygon (clockwise on screen) moved inward by t: each edge shifted, neighbours intersected."""
    n, out = len(pts), []
    def shifted(i):
        (ax, ay), (bx, by) = pts[i], pts[(i + 1) % n]
        dx, dy = bx - ax, by - ay; L = math.hypot(dx, dy)
        nx, ny = -dy / L * t, dx / L * t          # inward for a clockwise (screen) polygon
        return (ax + nx, ay + ny), (bx + nx, by + ny)
    for i in range(n):
        (p1, p2), (p3, p4) = shifted(i - 1), shifted(i)
        d = (p1[0] - p2[0]) * (p3[1] - p4[1]) - (p1[1] - p2[1]) * (p3[0] - p4[0])
        a, b = p1[0] * p2[1] - p1[1] * p2[0], p3[0] * p4[1] - p3[1] * p4[0]
        out.append(((a * (p3[0] - p4[0]) - (p1[0] - p2[0]) * b) / d, (a * (p3[1] - p4[1]) - (p1[1] - p2[1]) * b) / d))
    return out


def m8_pocket(rise, n, r, w=44.0, h=28.0, notch=11.0):
    """M4's open envelope drawn as M8 draws: the pocket (its top dipping in a V) as a solid
    outline, the flap thrown open above it as a line of equal dots."""
    t = 4.2
    y0 = C - (rise + h) / 2 + rise
    x0, x1, y1 = C - w / 2, C + w / 2, C - (rise + h) / 2 + rise + h
    outer = [(x0, y0), (C, y0 + notch), (x1, y0), (x1, y1), (x0, y1)]
    ring_ = dict(d='M ' + ' L '.join(f'{f2(x)},{f2(y)}' for x, y in outer) + ' Z M ' +
                 ' L '.join(f'{f2(x)},{f2(y)}' for x, y in inset(outer, t)) + ' Z', fill='grad', rule='evenOdd')
    a, b, apex = (x0 + 2.5, y0 - 3.8), (x1 - 2.5, y0 - 3.8), (C, y0 - rise)
    return [ring_] + run(a, apex, n, r) + run(b, apex, n, r)[:-1]


MARKS2 = {
    'M9': ('Open flap, low (rises 13): equal dots, 4 a side', m8_open(13.0, 4, r=2.4)),
    'M10': ('Open flap, middle (rises 17): equal dots, 5 a side', m8_open(17.0, 5, r=2.2)),
    'M11': ('Open flap, tall (rises 21): dots growing to the point, as M8', m8_open(21.0, 5, sizes=graduated(5, 1.8, 3.2))),
    'M12': ('Closed flap: 4 equal dots a side, r 2.4', m8_closed(4, 2.4)),
    'M13': ('Closed flap: 5 equal dots a side, r 2.0', m8_closed(5, 2.0)),
    'M14': ('Closed flap: 7 small equal dots a side, r 1.5', m8_closed(7, 1.5)),
    'M15': ('Both: open flap (rises 17) in 7 small equal dots a side', m8_open(17.0, 7, r=1.6)),
    'M16': ('Extra: M4\'s V-topped pocket as M8\'s outline, open flap of 5 equal dots', m8_pocket(16.0, 5, 2.1)),
}


def reach(shapes):
    """How far from the centre the mark really reaches: drawn with cairo (the
    eumaps icon builder's path reader) and measured pixel by pixel."""
    sys.path.insert(0, os.path.join(REPO, 'eumaps', 'art'))
    import cairo, build_icon
    k = 6
    surf = cairo.ImageSurface(cairo.FORMAT_A8, 108 * k, 108 * k)
    ctx = cairo.Context(surf); ctx.scale(k, k)
    for sh in shapes:
        if sh['fill'] == G: continue               # cuts go inward, never reach out
        ctx.new_path(); build_icon.path_data(ctx, sh['d'])
        ctx.set_fill_rule(cairo.FILL_RULE_EVEN_ODD if sh.get('rule') == 'evenOdd' else cairo.FILL_RULE_WINDING)
        ctx.fill()
    surf.flush()
    data, stride, far = surf.get_data(), surf.get_stride(), 0.0
    for y in range(108 * k):
        row = data[y * stride:y * stride + 108 * k]
        for x, v in enumerate(row):
            if v > 127: far = max(far, math.hypot((x + 0.5) / k - C, (y + 0.5) / k - C))
    return far


ZOOM = 1.42      # a desktop tile fills as a launcher shows the middle 72 units (eulock, eubrowser)


def tile_png(shapes, px, path):
    sys.path.insert(0, os.path.join(REPO, 'eumaps', 'art'))
    import cairo, build_icon
    surf = cairo.ImageSurface(cairo.FORMAT_ARGB32, px, px); c = cairo.Context(surf)
    build_icon.rounded_rect(c, 0, 0, px, px, px * 0.2); c.clip()
    c.set_source_rgb(0x0D / 255, 0x0A / 255, 0x08 / 255); c.paint()
    c.translate(px / 2, px / 2); c.scale(px / 108 * ZOOM, px / 108 * ZOOM); c.translate(-54, -54)
    for sh in shapes:
        c.new_path(); build_icon.path_data(c, sh['d'])
        c.set_fill_rule(cairo.FILL_RULE_EVEN_ODD if sh.get('rule') == 'evenOdd' else cairo.FILL_RULE_WINDING)
        if sh['fill'] == 'grad':
            lg = cairo.LinearGradient(X0, 54, X1, 54)
            lg.add_color_stop_rgb(0, *(v / 255 for v in O)); lg.add_color_stop_rgb(1, *(v / 255 for v in A))
            c.set_source(lg)
        else:
            h = sh['fill'].lstrip('#'); c.set_source_rgb(*(int(h[i:i + 2], 16) / 255 for i in (0, 2, 4)))
        c.fill()
    surf.write_to_png(path)


def mark_svg(shapes, gid):
    out = [f'<linearGradient id="{gid}" gradientUnits="userSpaceOnUse" x1="{X0}" y1="54" x2="{X1}" y2="54">'
           f'<stop offset="0" stop-color="#FD5F3A"/><stop offset="1" stop-color="#FBB82E"/></linearGradient>']
    for s in shapes:
        fill = f'url(#{gid})' if s['fill'] == 'grad' else s['fill']
        extra = ' fill-rule="evenodd"' if s.get('rule') == 'evenOdd' else ''
        out.append(f'<path d="{s["d"]}" fill="{fill}"{extra}/>')
    return ''.join(out)


def mark_xml(desc, shapes):
    grad = (f'<aapt:attr name="android:fillColor"><gradient android:type="linear" android:startX="{X0:g}" android:startY="54" '
            f'android:endX="{X1:g}" android:endY="54" android:startColor="#FD5F3A" android:endColor="#FBB82E" /></aapt:attr>')
    out = ['<?xml version="1.0" encoding="utf-8"?>',
           f'<!-- eumail mark candidate: {desc}. Generated by eumail/art/candidates.py. -->',
           '<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt" '
           'android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">']
    for s in shapes:
        attrs = f'android:pathData="{s["d"]}"'
        if s.get('rule') == 'evenOdd': attrs += ' android:fillType="evenOdd"'
        if s['fill'] == 'grad': out.append(f'<path {attrs}>{grad}</path>')
        else: out.append(f'<path android:fillColor="{s["fill"]}" {attrs} />')
    return '\n'.join(out) + '\n</vector>\n'


# ── the family, from each app's live launcher source (euclock's reader) ──

def _euclock():
    spec = importlib.util.spec_from_file_location('euclock_candidates', os.path.join(REPO, 'euclock', 'art', 'candidates.py'))
    mod = importlib.util.module_from_spec(spec); spec.loader.exec_module(mod)
    return mod


def family():
    import base64
    vector_to_svg = _euclock().vector_to_svg
    res = lambda app, *p: os.path.join(REPO, app, 'src', 'main', 'res', *p)
    fg = lambda app: res(app, 'drawable', 'ic_launcher_foreground.xml')
    out = []
    png = res('app', 'mipmap-xxxhdpi', 'ic_launcher_foreground.png')
    out.append(('eumeter', f'<image href="data:image/png;base64,{base64.b64encode(open(png, "rb").read()).decode()}" '
                           f'x="0" y="0" width="108" height="108"/>'))
    for name, path in [('eusync', fg('eusync')), ('euhome', fg('euhome')),
                       ('eumaps', os.path.join(REPO, 'eumaps', 'android', 'src', 'main', 'res', 'drawable', 'ic_launcher_foreground.xml')),
                       ('euview', fg('euview')), ('eufiles', fg('eufiles')), ('euweather', fg('euweather')),
                       ('eumessages', fg('eumessages')), ('euclock', fg('euclock')), ('eulock', fg('eulock')),
                       ('eubrowser', os.path.join(REPO, 'eubrowser', 'art', 'out', 'ic_launcher_foreground.xml'))]:
        if os.path.exists(path): out.append((name, vector_to_svg(path, f'f{name}')))
    return out


# ── the sheet ──────────────────────────────────────────────────────────────
BG, INK, MUTED = '#1C1815', '#E4DACD', '#9A8878'


def tile(x, y, size, inner, uid):
    r = size * 0.22
    return (f'<g transform="translate({x},{y})"><clipPath id="t{uid}"><rect width="{size}" height="{size}" rx="{r}"/></clipPath>'
            f'<g clip-path="url(#t{uid})"><rect width="{size}" height="{size}" fill="{G}"/>'
            f'<g transform="scale({size / 108})">{inner}</g></g></g>')


def text(x, y, s, size=14, fill=INK, anchor='middle', weight=400):
    s = s.replace('&', '&amp;').replace('<', '&lt;')
    return (f'<text x="{x}" y="{y}" fill="{fill}" font-family="Noto Sans, DejaVu Sans, sans-serif" font-size="{size}" '
            f'font-weight="{weight}" text-anchor="{anchor}">{s}</text>')


def sheet(marks, title, subtitle, cols=4, note=None):
    fam = family()
    pad = 40
    fs, fg_ = 92, 26
    W = max(1400, int(2 * pad + len(fam) * (fs + fg_)))
    out, uid = [], [0]

    def nid(): uid[0] += 1; return uid[0]

    y = pad
    out.append(text(pad, y + 22, title, 26, anchor='start', weight=600))
    out.append(text(pad, y + 48, subtitle, 14, MUTED, 'start'))
    y += 80
    out.append(text(pad, y + 14, 'The family today', 15, MUTED, 'start', 600)); y += 28
    for i, (name, inner) in enumerate(fam):
        x = pad + i * (fs + fg_)
        out.append(tile(x, y, fs, inner, nid()))
        out.append(text(x + fs / 2, y + fs + 20, name, 13, MUTED))
    y += fs + 50

    out.append(text(pad, y + 14, 'Candidates (large · launcher size 48, 32 and 24 px)', 15, MUTED, 'start', 600)); y += 30
    big = 180
    cw = (W - 2 * pad) / cols
    for row in range((len(marks) + cols - 1) // cols):
        for colm in range(cols):
            if row * cols + colm >= len(marks): break
            k, desc, shapes = marks[row * cols + colm]
            x = pad + colm * cw
            out.append(tile(x, y, big, mark_svg(shapes, f'g{k}'), nid()))
            out.append(tile(x + big + 16, y + big - 48 - 20, 48, mark_svg(shapes, f'g{k}m'), nid()))
            out.append(tile(x + big + 16 + 56, y + big - 32 - 20, 32, mark_svg(shapes, f'g{k}s'), nid()))
            out.append(tile(x + big + 16 + 96, y + big - 24 - 20, 24, mark_svg(shapes, f'g{k}t'), nid()))
            out.append(text(x, y + big + 30, k + (f' ({note[k]})' if note and k in note else ''), 17, INK, 'start', 600))
            out.append(text(x, y + big + 50, desc, 12.5, MUTED, 'start'))
        y += big + 80

    out.append(text(pad, y + 14, 'Each beside the family, as on a home screen (52 px)', 15, MUTED, 'start', 600)); y += 30
    hs, hg = 52, 14
    for k, desc, shapes in marks:
        out.append(text(pad, y + hs / 2 + 6, k, 15, INK, 'start', 600))
        x0 = pad + 44
        for i, (name, inner) in enumerate(fam):
            out.append(tile(x0 + i * (hs + hg), y, hs, inner, nid()))
        out.append(tile(x0 + len(fam) * (hs + hg) + 10, y, hs, mark_svg(shapes, f'h{k}'), nid()))
        y += hs + 14
    H = int(y + pad)
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{W}" height="{H}" viewBox="0 0 {W} {H}">'
            f'<rect width="{W}" height="{H}" fill="{BG}"/>' + ''.join(out) + '</svg>'), W, H


def render(name, marks, title, subtitle, **kw):
    s, W, H = sheet(marks, title, subtitle, **kw)
    svg = os.path.join(HERE, f'{name}.svg')
    open(svg, 'w').write(s)
    chrome = shutil.which('google-chrome') or shutil.which('chromium')
    if chrome:
        subprocess.run([chrome, '--headless', '--disable-gpu', '--hide-scrollbars',
                        f'--screenshot={os.path.join(HERE, name + ".png")}',
                        f'--window-size={W},{H}', 'file://' + svg], check=False,
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    print(f'{name} {W}x{H}')


if __name__ == '__main__':
    for k, (desc, shapes) in list(MARKS.items()) + list(MARKS2.items()):
        r = reach(shapes)
        print(f'{k}: reach {r:.1f} of {SAFE}', '' if r <= SAFE + 0.01 else '  <-- OUTSIDE the safe zone')
        open(os.path.join(HERE, f'mark-{k}.xml'), 'w').write(mark_xml(desc, shapes))
        tile_png(shapes, 512, os.path.join(HERE, f'mark-{k}-512.png'))
    first = [(k, d, sh) for k, (d, sh) in MARKS.items()]
    render('mark-candidates', first, 'eumail — candidate marks',
           'A letter told with the dial\'s dots, LogoOrange → LogoAmber on #0D0A08. '
           'Nothing wired in yet (the module carries a three-dot placeholder). Jim picks.')
    second = [(k, d, sh) for k, (d, sh) in MARKS.items() if k in ('M4', 'M8')] + \
             [(k, d, sh) for k, (d, sh) in MARKS2.items()]
    render('mark-candidates-2', second, 'eumail — candidate marks, round 2',
           'Around M4 and M8 (Jim\'s best): M8\'s solid outline with its flap thrown open as M4\'s, '
           'and with smaller, equal, evenly spaced dots. Jim picks.',
           cols=3, note={'M4': 'round 1', 'M8': 'round 1'})
