"""euclock mark candidates (C0, docs/EUCLOCK.md §3). Family parts only:
LogoOrange -> LogoAmber on the deep ground #0D0A08, the dial's dots — here
as the clock's twelve hour ticks — and two hands. Fill-only shapes in the
108-unit adaptive-icon space, inside the safe zone (radius 31.5 of 33).

  python3 euclock/art/candidates.py

writes
  docs/marks/euclock-candidates.svg   the sheet: the family as it is, then C1..C8
                                      large and at launcher size, then each one
                                      on a row of the family (self-contained)
  euclock/art/mark-<name>.xml         each candidate as a vector drawable
Render the sheet to PNG with headless Chrome (ImageMagick's own SVG renderer
drops the gradients):
  google-chrome --headless --disable-gpu --screenshot=docs/marks/euclock-candidates.png \
      --window-size=W,H docs/marks/euclock-candidates.svg
"""
import base64, math, os, re
import xml.etree.ElementTree as ET

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.abspath(os.path.join(HERE, '..', '..'))
O = (0xFD, 0x5F, 0x3A); A = (0xFB, 0xB8, 0x2E); G = '#0D0A08'
X0, X1 = 26.0, 82.0          # the gradient's run, as euweather's and euview's marks
SAFE = 31.5
C = 54.0                     # the face's centre


def col(x):
    t = max(0.0, min(1.0, (x - X0) / (X1 - X0)))
    return '#%02X%02X%02X' % tuple(round(O[i] + (A[i] - O[i]) * t) for i in range(3))


# ── shapes: (d, fill, fillRule) — fill 'grad' | '#RRGGBB'; ('alpha', a) optional ──

def f2(v): return f'{v:.2f}'


def dot(x, y, r, fill=None):
    d = f'M {f2(x - r)},{f2(y)} a {r},{r} 0 1,0 {f2(2 * r)},0 a {r},{r} 0 1,0 {f2(-2 * r)},0 Z'
    return dict(d=d, fill=fill or col(x), reach=math.hypot(x - C, y - C) + r)


def at(angle_deg, radius, cx=C, cy=C):
    """Clock angle: 0 = twelve o'clock, clockwise."""
    a = math.radians(angle_deg)
    return cx + radius * math.sin(a), cy - radius * math.cos(a)


def capsule(angle_deg, length, width, tail=0.0, fill='grad', cx=C, cy=C):
    """A hand: a rounded bar from the centre (back by `tail`) out to `length`."""
    h = width / 2
    a = math.radians(angle_deg)
    ux, uy = math.sin(a), -math.cos(a)          # along the hand
    nx, ny = -uy, ux                            # across it
    sx, sy = cx - ux * tail, cy - uy * tail
    ex, ey = cx + ux * length, cy + uy * length
    d = (f'M {f2(sx + nx * h)},{f2(sy + ny * h)} L {f2(ex + nx * h)},{f2(ey + ny * h)} '
         f'A {h},{h} 0 0,0 {f2(ex - nx * h)},{f2(ey - ny * h)} L {f2(sx - nx * h)},{f2(sy - ny * h)} '
         f'A {h},{h} 0 0,0 {f2(sx + nx * h)},{f2(sy + ny * h)} Z')
    return dict(d=d, fill=fill, reach=max(length, tail) + h)


def ring(r_out, r_in, fill='grad', cx=C, cy=C):
    d = (f'M {f2(cx - r_out)},{f2(cy)} a {r_out},{r_out} 0 1,0 {f2(2 * r_out)},0 a {r_out},{r_out} 0 1,0 {f2(-2 * r_out)},0 Z '
         f'M {f2(cx - r_in)},{f2(cy)} a {r_in},{r_in} 0 1,0 {f2(2 * r_in)},0 a {r_in},{r_in} 0 1,0 {f2(-2 * r_in)},0 Z')
    return dict(d=d, fill=fill, rule='evenOdd', reach=r_out)


def band(a0, a1, r_out, r_in, fill='grad', cx=C, cy=C):
    """An arc band from clock angle a0 to a1 (clockwise), round-ended like eumeter's bowl."""
    p0o, p1o = at(a0, r_out, cx, cy), at(a1, r_out, cx, cy)
    p1i, p0i = at(a1, r_in, cx, cy), at(a0, r_in, cx, cy)
    large = 1 if (a1 - a0) % 360 > 180 else 0
    cap = (r_out - r_in) / 2
    d = (f'M {f2(p0o[0])},{f2(p0o[1])} A {r_out},{r_out} 0 {large},1 {f2(p1o[0])},{f2(p1o[1])} '
         f'A {cap},{cap} 0 0,1 {f2(p1i[0])},{f2(p1i[1])} A {r_in},{r_in} 0 {large},0 {f2(p0i[0])},{f2(p0i[1])} '
         f'A {cap},{cap} 0 0,1 {f2(p0o[0])},{f2(p0o[1])} Z')
    return dict(d=d, fill=fill, reach=r_out)


def wedge(a0, a1, r, fill='grad', alpha=1.0, cx=C, cy=C):
    p0, p1 = at(a0, r, cx, cy), at(a1, r, cx, cy)
    large = 1 if (a1 - a0) % 360 > 180 else 0
    d = f'M {f2(cx)},{f2(cy)} L {f2(p0[0])},{f2(p0[1])} A {r},{r} 0 {large},1 {f2(p1[0])},{f2(p1[1])} Z'
    return dict(d=d, fill=fill, alpha=alpha, reach=r)


def rrect(x, y, w, h, r, fill=None):
    d = (f'M {f2(x + r)},{f2(y)} L {f2(x + w - r)},{f2(y)} A {r},{r} 0 0,1 {f2(x + w)},{f2(y + r)} '
         f'L {f2(x + w)},{f2(y + h - r)} A {r},{r} 0 0,1 {f2(x + w - r)},{f2(y + h)} L {f2(x + r)},{f2(y + h)} '
         f'A {r},{r} 0 0,1 {f2(x)},{f2(y + h - r)} L {f2(x)},{f2(y + r)} A {r},{r} 0 0,1 {f2(x + r)},{f2(y)} Z')
    far = max(math.hypot(px - C, py - C) for px in (x, x + w) for py in (y, y + h))
    return dict(d=d, fill=fill or col(x + w / 2), reach=far)


def ticks(radius=26.0, r=3.0, quarter=None, sizes=None, skip=()):
    """The dial's dots as the twelve hour ticks, each coloured by where it stands (orange left → amber right)."""
    out = []
    for h in range(12):
        if h in skip: continue
        x, y = at(h * 30, radius)
        rr = sizes[h] if sizes else (quarter if (quarter and h % 3 == 0) else r)
        out.append(dot(x, y, rr))
    return out


def hands(hour=305, minute=60, hl=13.0, ml=19.5, w=6.0, hub=4.2, tail=0.0, fill='grad', hub_fill=None):
    return [capsule(hour, hl, w, tail, fill), capsule(minute, ml, w, tail, fill)] + \
           ([dot(C, C, hub, hub_fill)] if hub else [])


# ── the candidates ─────────────────────────────────────────────────────────
MARKS = {
    # C1 — the plain face: twelve dial dots, two hands at ten past ten, a hub.
    'C1': ('Twelve dots, two hands at ten past ten', ticks() + hands()),
    # C2 — the quarters a step larger, so the face reads at launcher size.
    'C2': ('Quarter dots larger (12 · 3 · 6 · 9)', ticks(quarter=4.1) + hands()),
    # C3 — eumeter's grammar: its bowl under the face, the dots arcing over it.
    'C3': ("eumeter's bowl beneath, the dots round the top",
           [band(118, 242, 30.0, 23.6)] + ticks(radius=24.0, r=2.9, skip=(4, 5, 6, 7, 8)) +
           hands(hl=11.0, ml=16.5, w=5.4, hub=3.6)),
    # C4 — time passing: the dots grow clockwise from twelve.
    'C4': ('Dots grow clockwise from twelve: time going by',
           ticks(sizes=[1.7 + 2.1 * (h / 11) for h in range(12)]) + hands()),
    # C5 — the stopwatch: a crown on top, one long hand and a short one.
    'C5': ('Stopwatch: a crown above, the dots as its ticks',
           [rrect(50.5, 21.0, 7.0, 5.0, 1.6, fill=col(54)), rrect(52.3, 25.5, 3.4, 4.0, 0.8, fill=col(54))] +
           ticks(radius=22.5, r=2.8, skip=(0,)) +
           [capsule(40, 16.0, 5.6, 4.0), dot(C, C, 4.2, col(54))], 5.5),
    # C6 — the elapsed sector between the hands, softly filled.
    'C6': ('The time between the hands, softly filled',
           [wedge(305, 420, 21.0, alpha=0.30)] + ticks() + hands()),
    # C7 — a solid disc, hands cut into it, the dots outside as the ticks.
    'C7': ('A gradient disc, hands cut in, dots around it',
           [dot(C, C, 20.5, 'grad')] + ticks(radius=28.0, r=2.4) +
           hands(hl=10.5, ml=15.5, w=4.8, hub=3.2, fill=G, hub_fill=G)),
    # C8 — eumeter's open ring with a needle, inside the twelve dots.
    'C8': ("eumeter's open dial ring inside the twelve dots",
           [band(28, 332, 18.0, 12.8)] + ticks(radius=26.5, r=2.9) +
           [capsule(305, 10.5, 5.2, 0.0), capsule(28, 20.0, 5.6, 0.0), dot(C, C, 3.6, col(54))]),
}
PICK = 'C2'


def norm(entry):
    name_desc, shapes = entry[0], entry[1]
    dy = entry[2] if len(entry) > 2 else 0.0
    return name_desc, shapes, dy


def reach(shapes, dy=0.0):
    """How far from the centre the mark really reaches: drawn with cairo (the
    eumaps icon builder's path reader) and measured pixel by pixel."""
    import sys
    sys.path.insert(0, os.path.join(REPO, 'eumaps', 'art'))
    import cairo, build_icon
    k = 6
    surf = cairo.ImageSurface(cairo.FORMAT_A8, 108 * k, 108 * k)
    ctx = cairo.Context(surf); ctx.scale(k, k); ctx.translate(0, dy)
    for sh in shapes:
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


def grad_svg(gid, x0=X0, x1=X1):
    return (f'<linearGradient id="{gid}" gradientUnits="userSpaceOnUse" x1="{x0}" y1="54" x2="{x1}" y2="54">'
            f'<stop offset="0" stop-color="#FD5F3A"/><stop offset="1" stop-color="#FBB82E"/></linearGradient>')


def mark_svg(shapes, gid, dy=0.0):
    out = [grad_svg(gid)]
    if dy: out.append(f'<g transform="translate(0,{dy})">')
    for s in shapes:
        fill = f'url(#{gid})' if s['fill'] == 'grad' else s['fill']
        extra = ' fill-rule="evenodd"' if s.get('rule') == 'evenOdd' else ''
        if s.get('alpha', 1.0) != 1.0: extra += f' fill-opacity="{s["alpha"]}"'
        out.append(f'<path d="{s["d"]}" fill="{fill}"{extra}/>')
    if dy: out.append('</g>')
    return ''.join(out)


def mark_xml(desc, shapes, dy=0.0):
    grad = ('<aapt:attr name="android:fillColor"><gradient android:type="linear" android:startX="26" android:startY="54" '
            'android:endX="82" android:endY="54" android:startColor="#FD5F3A" android:endColor="#FBB82E" /></aapt:attr>')
    out = ['<?xml version="1.0" encoding="utf-8"?>',
           f'<!-- euclock mark candidate: {desc}. Generated by euclock/art/candidates.py. -->',
           '<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt" '
           'android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">']
    if dy: out.append(f'<group android:translateY="{dy}">')
    for s in shapes:
        attrs = f'android:pathData="{s["d"]}"'
        if s.get('rule') == 'evenOdd': attrs += ' android:fillType="evenOdd"'
        if s.get('alpha', 1.0) != 1.0: attrs += f' android:fillAlpha="{s["alpha"]}"'
        if s['fill'] == 'grad': out.append(f'<path {attrs}>{grad}</path>')
        else: out.append(f'<path android:fillColor="{s["fill"]}" {attrs} />')
    if dy: out.append('</group>')
    return '\n'.join(out) + '\n</vector>\n'


# ── the family, from each app's live launcher source, as SVG ───────────────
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
    res = lambda app, *p: os.path.join(REPO, app, 'src', 'main', 'res', *p)
    fg = lambda app: res(app, 'drawable', 'ic_launcher_foreground.xml')
    out = []
    png = res('app', 'mipmap-xxxhdpi', 'ic_launcher_foreground.png')
    b64 = base64.b64encode(open(png, 'rb').read()).decode()
    out.append(('eumeter', f'<image href="data:image/png;base64,{b64}" x="0" y="0" width="108" height="108"/>'))
    for name, path in [('eusync', fg('eusync')), ('euhome', fg('euhome')), ('eumaps', os.path.join(REPO, 'eumaps', 'android', 'src', 'main', 'res', 'drawable', 'ic_launcher_foreground.xml')),
                       ('euview', fg('euview')), ('eufiles', fg('eufiles')), ('euweather', fg('euweather')),
                       ('eumessages', fg('eumessages')), ('eulock', fg('eulock')),
                       ('eubrowser', os.path.join(REPO, 'eubrowser', 'art', 'out', 'ic_launcher_foreground.xml'))]:
        if os.path.exists(path): out.append((name, vector_to_svg(path, f'f{name}')))
    return out


# ── the sheet ──────────────────────────────────────────────────────────────
BG, INK, MUTED = '#1C1815', '#E4DACD', '#9A8878'


def tile(x, y, size, inner, uid):
    """A launcher tile: the deep ground, rounded, the 108-unit foreground filling it."""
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
    marks = [(k,) + norm(v) for k, v in MARKS.items()]
    pad, W = 40, 1240
    out, uid = [], [0]

    def nid(): uid[0] += 1; return uid[0]

    y = pad
    out.append(text(pad, y + 22, 'euclock — candidate marks', 26, anchor='start', weight=600))
    out.append(text(pad, y + 48, 'The dial\'s dots as the twelve hour ticks, two hands, LogoOrange → LogoAmber on #0D0A08. '
                                 f'Placeholder in the module for now: {PICK}. Jim picks.', 14, MUTED, 'start'))
    y += 80
    out.append(text(pad, y + 14, 'The family today', 15, MUTED, 'start', 600)); y += 28
    fs, fg_ = 92, 26
    for i, (name, inner) in enumerate(fam):
        x = pad + i * (fs + fg_)
        out.append(tile(x, y, fs, inner, nid()))
        out.append(text(x + fs / 2, y + fs + 20, name, 13, MUTED))
    y += fs + 50

    out.append(text(pad, y + 14, 'Candidates (large · launcher size 48 and 32 px)', 15, MUTED, 'start', 600)); y += 30
    big, cw = 220, (W - 2 * pad) / 4
    for row in range(2):
        for colm in range(4):
            k, desc, shapes, dy = marks[row * 4 + colm]
            gid = f'g{k}'
            inner = mark_svg(shapes, gid, dy)
            x = pad + colm * cw
            out.append(tile(x, y, big, inner, nid()))
            out.append(tile(x + big - 80 - 8 + 40 + 20, y + big + 14, 48, mark_svg(shapes, gid + 'm', dy), nid()))
            out.append(tile(x + big - 80 - 8 + 40 + 20 + 56, y + big + 22, 32, mark_svg(shapes, gid + 's', dy), nid()))
            out.append(text(x, y + big + 34, k + (' (placeholder)' if k == PICK else ''), 17, INK, 'start', 600))
            words = desc.split(' ')
            lines, cur = [], ''
            for w_ in words:
                if len(cur) + len(w_) > 26: lines.append(cur.strip()); cur = ''
                cur += w_ + ' '
            lines.append(cur.strip())
            for j, ln in enumerate(lines):
                out.append(text(x, y + big + 54 + j * 17, ln, 12.5, MUTED, 'start'))
        y += big + 110

    out.append(text(pad, y + 14, 'Each beside the family, as on a home screen (52 px)', 15, MUTED, 'start', 600)); y += 30
    hs, hg = 52, 14
    for k, desc, shapes, dy in marks:
        out.append(text(pad, y + hs / 2 + 6, k, 15, INK, 'start', 600))
        x0 = pad + 44
        for i, (name, inner) in enumerate(fam):
            out.append(tile(x0 + i * (hs + hg), y, hs, inner, nid()))
        out.append(tile(x0 + len(fam) * (hs + hg) + 10, y, hs, mark_svg(shapes, f'h{k}', dy), nid()))
        y += hs + 14
    H = y + pad
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{W}" height="{H}" viewBox="0 0 {W} {H}">'
            f'<rect width="{W}" height="{H}" fill="{BG}"/>' + ''.join(out) + '</svg>'), W, H


if __name__ == '__main__':
    for k, v in MARKS.items():
        desc, shapes, dy = norm(v)
        r = reach(shapes, dy)
        print(f'{k}: reach {r:.1f}', '' if r <= SAFE + 0.01 else '  <-- OUTSIDE the safe zone')
        open(os.path.join(HERE, f'mark-{k}.xml'), 'w').write(mark_xml(desc, shapes, dy))
    s, W, H = sheet()
    os.makedirs(os.path.join(REPO, 'docs', 'marks'), exist_ok=True)
    open(os.path.join(REPO, 'docs', 'marks', 'euclock-candidates.svg'), 'w').write(s)
    print(f'sheet {W}x{H}')
