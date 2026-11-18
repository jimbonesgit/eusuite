"""eulock mark candidates (Jim, 2026-11-18: "it's not got the dots; I think
it can be a solid square then a semicircle of dots above to make a lock
symbol"). Family parts only: LogoOrange -> LogoAmber on the deep ground
#0D0A08, the dial's dots — here as the padlock's shackle, a semicircle of
dots standing on a solid rounded-square body. Fill-only shapes in the
108-unit adaptive-icon space, inside the safe zone (radius 31.5 of 33).
Method, colours, family row and safe-zone measure follow
euclock/art/candidates.py.

  python3 eulock/art/candidates.py

writes
  docs/marks/eulock-candidates.svg   the sheet: the family as it is, then L1..L6
                                     large and at launcher size, then each one on
                                     a row of the family (self-contained)
  docs/marks/eulock-candidates.png   the sheet rendered by headless Chrome
                                     (ImageMagick's SVG renderer drops gradients)
  eulock/art/mark-<name>.xml         each candidate as a vector drawable
  eulock/art/mark-<name>-512.png     each candidate as the desktop tile (cairo)
The pick is copied by hand to eulock/src/main/res/drawable/ic_launcher_foreground.xml
and its 512 tile to eulock-desktop/src/main/resources/eulock-icon.png.
"""
import base64, math, os, shutil, subprocess, sys
import xml.etree.ElementTree as ET

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.abspath(os.path.join(HERE, '..', '..'))
O = (0xFD, 0x5F, 0x3A); A = (0xFB, 0xB8, 0x2E); G = '#0D0A08'
SAFE = 31.5
C = 54.0
ZOOM = 1.42      # desktop tile fills as a launcher shows the middle 72 units (eubrowser's build_icon)


def f2(v): return f'{v:.2f}'


def mix(t):
    t = max(0.0, min(1.0, t))
    return '#%02X%02X%02X' % tuple(round(O[i] + (A[i] - O[i]) * t) for i in range(3))


class Grad:
    """A linear run orange -> amber from (x0,y0) to (x1,y1); a point's colour is its projection on the run."""
    def __init__(self, x0, y0, x1, y1):
        self.p = (x0, y0, x1, y1)

    def t(self, x, y):
        x0, y0, x1, y1 = self.p
        dx, dy = x1 - x0, y1 - y0
        return ((x - x0) * dx + (y - y0) * dy) / (dx * dx + dy * dy)

    def col(self, x, y): return mix(self.t(x, y))


# ── shapes: dict(d, fill) — fill 'grad' | '#RRGGBB' ──

def dot(x, y, r, fill):
    d = f'M {f2(x - r)},{f2(y)} a {f2(r)},{f2(r)} 0 1,0 {f2(2 * r)},0 a {f2(r)},{f2(r)} 0 1,0 {f2(-2 * r)},0 Z'
    return dict(d=d, fill=fill)


def rrect(x, y, w, h, r, fill='grad'):
    d = (f'M {f2(x + r)},{f2(y)} L {f2(x + w - r)},{f2(y)} A {r},{r} 0 0,1 {f2(x + w)},{f2(y + r)} '
         f'L {f2(x + w)},{f2(y + h - r)} A {r},{r} 0 0,1 {f2(x + w - r)},{f2(y + h)} L {f2(x + r)},{f2(y + h)} '
         f'A {r},{r} 0 0,1 {f2(x)},{f2(y + h - r)} L {f2(x)},{f2(y + r)} A {r},{r} 0 0,1 {f2(x + r)},{f2(y)} Z')
    return dict(d=d, fill=fill)


def keyhole_slot(cx, cy, r, slot_w, slot_h):
    """The classic keyhole as one outline: a round head, a slot widening a little below it."""
    hw, bw = slot_w / 2, slot_w / 2 + 0.6
    a = math.asin(hw / r)
    sx, sy = cx - hw, cy + r * math.cos(a)
    ex = cx + hw
    d = (f'M {f2(sx)},{f2(sy)} A {r},{r} 0 1,1 {f2(ex)},{f2(sy)} '
         f'L {f2(cx + bw)},{f2(cy + slot_h)} L {f2(cx - bw)},{f2(cy + slot_h)} Z')
    return dict(d=d, fill=G)


def lock(n=7, r=2.6, sizes=None, R=13.0, bw=34.0, bh=26.0, br=6.0, gap=1.8,
         grad='h', arc_colour=False, keyhole=None, s=1.17):
    """The padlock: body bw×bh (corner br), a semicircle of n dots (radius R) above it as the shackle.
    The whole is centred on the icon's middle. grad: 'h' | 'v' | 'd' over the mark's own box.
    arc_colour: the dots run orange -> amber along the arc (left foot to right foot) instead of by place.
    keyhole: None | 'dot' | 'slot'."""
    rs = [v * s for v in (sizes or [r] * n)]
    R, bw, bh, br, gap = R * s, bw * s, bh * s, br * s, gap * s
    rend = max(rs[0], rs[-1])
    top_extent = R + max(rs)                       # above the arc's centre
    H = top_extent + gap + rend + bh               # arc centre sits gap+rend above the body
    top = C - H / 2
    acy = top + top_extent
    by = acy + rend + gap
    bx = C - bw / 2
    x0, x1, y0, y1 = bx, bx + bw, top, by + bh
    g = {'h': Grad(x0, C, x1, C), 'v': Grad(C, y0, C, y1), 'd': Grad(x0, y0, x1, y1)}[grad]
    shapes = [rrect(bx, by, bw, bh, br)]
    for i, rr in enumerate(rs):
        ang = math.pi * i / (n - 1)                # 0 = left foot, π = right foot, over the top
        x, y = C - R * math.cos(ang), acy - R * math.sin(ang)
        shapes.append(dot(x, y, rr, mix(i / (n - 1)) if arc_colour else g.col(x, y)))
    ky = by + bh * 0.44
    if keyhole == 'dot':
        shapes.append(dot(C, ky + 1.0 * s, 3.6 * s, G))
    elif keyhole == 'slot':
        shapes.append(keyhole_slot(C, ky - 0.6 * s, 3.4 * s, 2.6 * s, 9.5 * s))
    return shapes, g


def graduated(n, lo, hi): return [lo + (hi - lo) * i / (n - 1) for i in range(n)]


MARKS = {
    'L1': ('Seven dots, solid body: the plain lock', lock()),
    'L2': ('Seven dots, keyhole (dot + slot) cut in', lock(keyhole='slot')),
    'L3': ('Nine dots growing like the dial, a dark keyhole dot',
           lock(n=9, sizes=graduated(9, 1.5, 2.6), keyhole='dot')),
    'L4': ('Five big dots, diagonal run, a dark keyhole dot',
           lock(n=5, r=3.3, R=13.0, grad='d', keyhole='dot')),
    'L5': ('Seven dots coloured along the arc, keyhole slot',
           lock(arc_colour=True, keyhole='slot')),
    'L6': ('Seven dots growing like the dial, vertical run, keyhole dot',
           lock(sizes=graduated(7, 1.9, 3.1), grad='v', keyhole='dot')),
}
PICK = 'L2'


def reach(shapes):
    """How far from the centre the mark really reaches: drawn with cairo (the
    eumaps icon builder's path reader) and measured pixel by pixel."""
    sys.path.insert(0, os.path.join(REPO, 'eumaps', 'art'))
    import cairo, build_icon
    k = 6
    surf = cairo.ImageSurface(cairo.FORMAT_A8, 108 * k, 108 * k)
    ctx = cairo.Context(surf); ctx.scale(k, k)
    for sh in shapes:
        if sh['fill'] == G: continue               # keyholes cut inward, never reach out
        ctx.new_path(); build_icon.path_data(ctx, sh['d']); ctx.fill()
    surf.flush()
    data, stride, far = surf.get_data(), surf.get_stride(), 0.0
    for y in range(108 * k):
        row = data[y * stride:y * stride + 108 * k]
        for x, v in enumerate(row):
            if v > 127: far = max(far, math.hypot((x + 0.5) / k - C, (y + 0.5) / k - C))
    return far


def tile_png(shapes, g, px, path):
    """The desktop tile: the deep ground on a rounded square (0.2 corner, as eumessages/eufiles), the mark zoomed."""
    sys.path.insert(0, os.path.join(REPO, 'eumaps', 'art'))
    import cairo, build_icon
    surf = cairo.ImageSurface(cairo.FORMAT_ARGB32, px, px); c = cairo.Context(surf)
    build_icon.rounded_rect(c, 0, 0, px, px, px * 0.2); c.clip()
    c.set_source_rgb(0x0D / 255, 0x0A / 255, 0x08 / 255); c.paint()
    c.translate(px / 2, px / 2); c.scale(px / 108 * ZOOM, px / 108 * ZOOM); c.translate(-54, -54)
    x0, y0, x1, y1 = g.p
    for sh in shapes:
        c.new_path(); build_icon.path_data(c, sh['d'])
        if sh['fill'] == 'grad':
            lg = cairo.LinearGradient(x0, y0, x1, y1)
            lg.add_color_stop_rgb(0, *(v / 255 for v in O)); lg.add_color_stop_rgb(1, *(v / 255 for v in A))
            c.set_source(lg)
        else:
            h = sh['fill'].lstrip('#'); c.set_source_rgb(*(int(h[i:i + 2], 16) / 255 for i in (0, 2, 4)))
        c.fill()
    surf.write_to_png(path)


def grad_svg(gid, g):
    x0, y0, x1, y1 = g.p
    return (f'<linearGradient id="{gid}" gradientUnits="userSpaceOnUse" x1="{f2(x0)}" y1="{f2(y0)}" x2="{f2(x1)}" y2="{f2(y1)}">'
            f'<stop offset="0" stop-color="#FD5F3A"/><stop offset="1" stop-color="#FBB82E"/></linearGradient>')


def mark_svg(shapes, g, gid):
    out = [grad_svg(gid, g)]
    for s in shapes:
        fill = f'url(#{gid})' if s['fill'] == 'grad' else s['fill']
        out.append(f'<path d="{s["d"]}" fill="{fill}"/>')
    return ''.join(out)


def mark_xml(desc, shapes, g):
    x0, y0, x1, y1 = g.p
    grad = (f'<aapt:attr name="android:fillColor"><gradient android:type="linear" android:startX="{f2(x0)}" android:startY="{f2(y0)}" '
            f'android:endX="{f2(x1)}" android:endY="{f2(y1)}" android:startColor="#FD5F3A" android:endColor="#FBB82E" /></aapt:attr>')
    out = ['<?xml version="1.0" encoding="utf-8"?>',
           f'<!-- eulock mark candidate: {desc}. Generated by eulock/art/candidates.py. -->',
           '<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt" '
           'android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">']
    for s in shapes:
        attrs = f'android:pathData="{s["d"]}"'
        if s['fill'] == 'grad': out.append(f'<path {attrs}>{grad}</path>')
        else: out.append(f'<path android:fillColor="{s["fill"]}" {attrs} />')
    return '\n'.join(out) + '\n</vector>\n'


# ── the family, from each app's live launcher source, as SVG (euclock's reader) ──
AN = '{http://schemas.android.com/apk/res/android}'
AAPT = '{http://schemas.android.com/aapt}'


def android_colour(h):
    h = h.lstrip('#')
    if len(h) == 8: return '#' + h[2:], int(h[:2], 16) / 255
    if len(h) == 4: return '#' + ''.join(c * 2 for c in h[1:]), int(h[0] * 2, 16) / 255
    if len(h) == 3: return '#' + ''.join(c * 2 for c in h), 1.0
    return '#' + h, 1.0


def vector_to_svg(path, prefix):
    root = ET.parse(path).getroot()
    vw = float(root.get(AN + 'viewportWidth')); vh = float(root.get(AN + 'viewportHeight'))
    defs, body, n = [], [], [0]

    def paint(el, which):
        for attr in el.findall(AAPT + 'attr'):
            if attr.get('name') == 'android:' + which:
                g = attr.find('gradient')
                n[0] += 1; gid = f'{prefix}{n[0]}'
                stops = [(0, g.get(AN + 'startColor'))]
                if g.get(AN + 'centerColor'): stops.append((0.5, g.get(AN + 'centerColor')))
                stops.append((1, g.get(AN + 'endColor')))
                st = ''.join(f'<stop offset="{o}" stop-color="{android_colour(c)[0]}" stop-opacity="{android_colour(c)[1]:.3f}"/>' for o, c in stops)
                defs.append(f'<linearGradient id="{gid}" gradientUnits="userSpaceOnUse" x1="{g.get(AN + "startX")}" y1="{g.get(AN + "startY")}" '
                            f'x2="{g.get(AN + "endX")}" y2="{g.get(AN + "endY")}">{st}</linearGradient>')
                return f'url(#{gid})', 1.0
        v = el.get(AN + which)
        if v is None: return 'none', 1.0
        c, a = android_colour(v)
        return (c, a) if a > 0 else ('none', 1.0)

    def walk(el, out):
        for ch in el:
            tag = ch.tag
            if tag == 'group':
                px = float(ch.get(AN + 'pivotX', 0)); py = float(ch.get(AN + 'pivotY', 0))
                tx = float(ch.get(AN + 'translateX', 0)); ty = float(ch.get(AN + 'translateY', 0))
                sx = float(ch.get(AN + 'scaleX', 1)); sy = float(ch.get(AN + 'scaleY', 1))
                rot = float(ch.get(AN + 'rotation', 0))
                out.append(f'<g transform="translate({px + tx},{py + ty}) rotate({rot}) scale({sx},{sy}) translate({-px},{-py})">')
                walk(ch, out); out.append('</g>')
            elif tag == 'path':
                fill, fa = paint(ch, 'fillColor')
                stroke, sa = paint(ch, 'strokeColor')
                fa *= float(ch.get(AN + 'fillAlpha', 1)); sa *= float(ch.get(AN + 'strokeAlpha', 1))
                a = f'd="{ch.get(AN + "pathData")}" fill="{fill}"'
                if fa != 1: a += f' fill-opacity="{fa:.3f}"'
                if ch.get(AN + 'fillType') == 'evenOdd': a += ' fill-rule="evenodd"'
                if stroke != 'none':
                    a += f' stroke="{stroke}" stroke-width="{ch.get(AN + "strokeWidth", "1")}"'
                    if sa != 1: a += f' stroke-opacity="{sa:.3f}"'
                    if ch.get(AN + 'strokeLineCap'): a += f' stroke-linecap="{ch.get(AN + "strokeLineCap")}"'
                    if ch.get(AN + 'strokeLineJoin'): a += f' stroke-linejoin="{ch.get(AN + "strokeLineJoin")}"'
                out.append(f'<path {a}/>')
    walk(root, body)
    return f'<g transform="scale({108 / vw},{108 / vh})">' + ''.join(defs) + ''.join(body) + '</g>'


def family():
    """The family as it stands, eulock left out (it is what the sheet chooses)."""
    res = lambda app, *p: os.path.join(REPO, app, 'src', 'main', 'res', *p)
    fg = lambda app: res(app, 'drawable', 'ic_launcher_foreground.xml')
    out = []
    png = res('app', 'mipmap-xxxhdpi', 'ic_launcher_foreground.png')
    b64 = base64.b64encode(open(png, 'rb').read()).decode()
    out.append(('eumeter', f'<image href="data:image/png;base64,{b64}" x="0" y="0" width="108" height="108"/>'))
    for name, path in [('eusync', fg('eusync')), ('euhome', fg('euhome')),
                       ('eumaps', os.path.join(REPO, 'eumaps', 'android', 'src', 'main', 'res', 'drawable', 'ic_launcher_foreground.xml')),
                       ('euview', fg('euview')), ('eufiles', fg('eufiles')), ('euweather', fg('euweather')),
                       ('eumessages', fg('eumessages')), ('euclock', fg('euclock')),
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


def sheet():
    fam = family()
    marks = [(k, desc, sh, g) for k, (desc, (sh, g)) in MARKS.items()]
    pad, W = 40, 1240
    out, uid = [], [0]

    def nid(): uid[0] += 1; return uid[0]

    y = pad
    out.append(text(pad, y + 22, 'eulock — candidate marks', 26, anchor='start', weight=600))
    out.append(text(pad, y + 48, 'A solid body and a semicircle of the dial\'s dots as the shackle, LogoOrange → LogoAmber on #0D0A08. '
                                 f'In the module for now: {PICK}. Jim picks.', 14, MUTED, 'start'))
    y += 80
    out.append(text(pad, y + 14, 'The family today', 15, MUTED, 'start', 600)); y += 28
    fs, fg_ = 92, 26
    for i, (name, inner) in enumerate(fam):
        x = pad + i * (fs + fg_)
        out.append(tile(x, y, fs, inner, nid()))
        out.append(text(x + fs / 2, y + fs + 20, name, 13, MUTED))
    y += fs + 50

    out.append(text(pad, y + 14, 'Candidates (large · launcher size 48, 32 and 24 px)', 15, MUTED, 'start', 600)); y += 30
    big, cols = 220, 3
    cw = (W - 2 * pad) / cols
    for row in range(2):
        for colm in range(cols):
            k, desc, shapes, g = marks[row * cols + colm]
            x = pad + colm * cw
            out.append(tile(x, y, big, mark_svg(shapes, g, f'g{k}'), nid()))
            out.append(tile(x + big + 20, y + big - 48 - 40, 48, mark_svg(shapes, g, f'g{k}m'), nid()))
            out.append(tile(x + big + 20 + 56, y + big - 32 - 40, 32, mark_svg(shapes, g, f'g{k}s'), nid()))
            out.append(tile(x + big + 20 + 96, y + big - 24 - 40, 24, mark_svg(shapes, g, f'g{k}t'), nid()))
            out.append(text(x, y + big + 30, k + (' (in the module)' if k == PICK else ''), 17, INK, 'start', 600))
            out.append(text(x, y + big + 50, desc, 12.5, MUTED, 'start'))
        y += big + 80

    out.append(text(pad, y + 14, 'Each beside the family, as on a home screen (52 px)', 15, MUTED, 'start', 600)); y += 30
    hs, hg = 52, 14
    for k, desc, shapes, g in marks:
        out.append(text(pad, y + hs / 2 + 6, k, 15, INK, 'start', 600))
        x0 = pad + 44
        for i, (name, inner) in enumerate(fam):
            out.append(tile(x0 + i * (hs + hg), y, hs, inner, nid()))
        out.append(tile(x0 + len(fam) * (hs + hg) + 10, y, hs, mark_svg(shapes, g, f'h{k}'), nid()))
        y += hs + 14
    H = int(y + pad)
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{W}" height="{H}" viewBox="0 0 {W} {H}">'
            f'<rect width="{W}" height="{H}" fill="{BG}"/>' + ''.join(out) + '</svg>'), W, H


if __name__ == '__main__':
    for k, (desc, (shapes, g)) in MARKS.items():
        r = reach(shapes)
        print(f'{k}: reach {r:.1f} of {SAFE}', '' if r <= SAFE + 0.01 else '  <-- OUTSIDE the safe zone')
        open(os.path.join(HERE, f'mark-{k}.xml'), 'w').write(mark_xml(desc, shapes, g))
        tile_png(shapes, g, 512, os.path.join(HERE, f'mark-{k}-512.png'))
    s, W, H = sheet()
    marks_dir = os.path.join(REPO, 'docs', 'marks')
    os.makedirs(marks_dir, exist_ok=True)
    svg = os.path.join(marks_dir, 'eulock-candidates.svg')
    open(svg, 'w').write(s)
    chrome = shutil.which('google-chrome') or shutil.which('chromium')
    if chrome:
        subprocess.run([chrome, '--headless', '--disable-gpu', '--hide-scrollbars',
                        f'--screenshot={os.path.join(marks_dir, "eulock-candidates.png")}',
                        f'--window-size={W},{H}', 'file://' + svg], check=False,
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    print(f'sheet {W}x{H}')
