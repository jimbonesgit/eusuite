# 2026-12-08 (Jim: "why the cloud got the thick black outline ... shouldn't need black outlined for any app
# logos"): the SHIPPED mark (euweather/src/main/res/drawable/ic_launcher_foreground.xml) no longer has the 'halo'
# this file draws. There the sun's disc is cut to a plain shape with a 1.6 gap round the cloud, so the surface
# shows through. Do NOT copy mark-A.xml from here over the shipped file: it would bring the black outline back.
"""euweather mark candidates. Family parts only: LogoOrange -> LogoAmber,
the dial's dots, flat on the deep ground, inside the adaptive safe zone.

  python3 candidates.py            writes candidates.svg (+ mark-<name>.xml each)
Render the sheet with any SVG renderer that honours gradients (headless
Chrome does; ImageMagick's built-in one does not).
"""
import math, os
O = (0xFD, 0x5F, 0x3A); A = (0xFB, 0xB8, 0x2E); G = '#0D0A08'
X0, X1 = 26.0, 82.0          # the gradient's run, in viewport units
SAFE = 31.5                  # of the adaptive mask's 33

def col(x):
    t = max(0.0, min(1.0, (x - X0) / (X1 - X0)))
    return '#%02X%02X%02X' % tuple(round(O[i] + (A[i] - O[i]) * t) for i in range(3))

def cloud(dx, dy, halo=True):
    """Three bumps on a flat base. halo = a ring of ground round it, so it
    reads as IN FRONT of whatever is behind (eumaps' pin-hole colour)."""
    parts = [('c', 40 + dx, 65 + dy, 9), ('c', 52 + dx, 58 + dy, 12), ('c', 65 + dx, 64 + dy, 10),
             ('r', 40 + dx, 62 + dy, 25, 12)]
    out = []
    if halo: out += [p + ('halo',) for p in parts]
    return out + [p + ('grad',) for p in parts]

def sun(cx, cy, disc=True, angles=(170, 140, 110, 80, 50, 20, -10), ring=18, r=2.4):
    out = [('c', cx, cy, 10, 'grad')] if disc else []
    for a in angles:
        out.append(('d', cx + ring * math.cos(math.radians(a)), cy - ring * math.sin(math.radians(a)), r))
    return out

def drops(pts): return [('d', x, y, r) for (x, y, r) in pts]

MARKS = {
    # A — the dial as a sun behind a cloud (Jim, 2026-11-13: the favourite).
    'A': sun(60, 50) + cloud(-2, 4),
    # B — the cloud raining the dial's dots (the other contender).
    'B': cloud(2, -12, halo=False) + drops([(62, 70, 2.6), (56, 76, 2.2), (50.5, 81.5, 1.8),
                                            (48, 70, 2.6), (42, 76, 2.2), (36.5, 81.5, 1.8)]),
    # AB1 — A lifted, with B's rain under the whole cloud.
    'AB1': sun(60, 44) + cloud(-2, -2) + drops([(39, 77.5, 2.4), (51, 77.5, 2.4), (63, 77.5, 2.4),
                                                (47, 82.5, 2.0), (59, 82.5, 2.0)]),
    # AB2 — no sun disc: the dots alone are the rays above and the rain below.
    'AB2': sun(60, 46, disc=False, angles=(150, 120, 90, 60, 30, 0), ring=17) + cloud(-2, 0)
           + drops([(41, 79.5, 2.4), (52, 79.5, 2.4), (63, 79.5, 2.4)]),
    # AB3 — sun upper right, shower lower left: one diagonal.
    'AB3': sun(61, 45) + cloud(-1, -1) + drops([(42, 78.5, 2.6), (37.5, 83.5, 2.0), (53, 78.5, 2.6), (48.5, 83.5, 2.0)]),
}

def reach(m):
    far = 0.0
    for p in m:
        if p[0] in 'cd': far = max(far, math.hypot(p[1] - 54, p[2] - 54) + p[3])
        else:
            for (x, y) in ((p[1], p[2]), (p[1] + p[3], p[2]), (p[1], p[2] + p[4]), (p[1] + p[3], p[2] + p[4])):
                far = max(far, math.hypot(x - 54, y - 54))
    return far

def fit(m):
    """Shrink a mark about the icon's centre until it sits inside SAFE."""
    k = min(1.0, SAFE / reach(m))
    if k == 1.0: return m
    f = lambda v: 54 + (v - 54) * k
    return [(p[0], f(p[1]), f(p[2]), round(p[3] * k, 2)) + ((round(p[4] * k, 2),) if p[0] == 'r' else ()) + ((p[-1],) if p[0] != 'd' else ())
            for p in m]

def svg(m):
    s = ''
    for p in m:
        kind = p[-1] if p[0] != 'd' else 'dot'
        fill = {'grad': 'url(#g)', 'halo': G, 'dot': col(p[1])}[kind]
        extra = f' stroke="{G}" stroke-width="5"' if kind == 'halo' else ''
        if p[0] == 'r': s += f'<rect x="{p[1]}" y="{p[2]}" width="{p[3]}" height="{p[4]}" fill="{fill}"{extra}/>'
        else: s += f'<circle cx="{p[1]:.2f}" cy="{p[2]:.2f}" r="{p[3]}" fill="{fill}"{extra}/>'
    return s

def xml(name, m):
    grad = (f'<aapt:attr name="android:fillColor"><gradient android:type="linear" android:startX="{X0}" android:startY="54" '
            f'android:endX="{X1}" android:endY="54" android:startColor="#FD5F3A" android:endColor="#FBB82E" /></aapt:attr>')
    out = ['<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt" '
           'android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">']
    for p in m:
        kind = p[-1] if p[0] != 'd' else 'dot'
        if p[0] == 'r': d = f'M {p[1]},{p[2]} h {p[3]} v {p[4]} h {-p[3]} Z'
        else: d = f'M {p[1] - p[3]:.2f},{p[2]:.2f} a {p[3]},{p[3]} 0 1,0 {2 * p[3]},0 a {p[3]},{p[3]} 0 1,0 {-2 * p[3]},0 Z'
        if kind == 'grad': out.append(f'<path android:pathData="{d}">{grad}</path>')
        elif kind == 'halo': out.append(f'<path android:fillColor="{G}" android:strokeColor="{G}" android:strokeWidth="5" android:pathData="{d}" />')
        else: out.append(f'<path android:fillColor="{col(p[1])}" android:pathData="{d}" />')
    return '\n'.join(out) + '\n</vector>\n'

if __name__ == '__main__':
    here = os.path.dirname(os.path.abspath(__file__))
    n = len(MARKS)
    s = (f'<svg xmlns="http://www.w3.org/2000/svg" width="{n * 300}" height="340" viewBox="0 0 {n * 108} 122">'
         f'<defs><linearGradient id="g" gradientUnits="userSpaceOnUse" x1="{X0}" y1="0" x2="{X1}" y2="0">'
         '<stop offset="0" stop-color="#FD5F3A"/><stop offset="1" stop-color="#FBB82E"/></linearGradient>'
         '<clipPath id="c"><circle cx="54" cy="54" r="36"/></clipPath></defs>'
         f'<rect width="{n * 108}" height="122" fill="#2a2420"/>')
    for i, (name, m) in enumerate(MARKS.items()):
        m = fit(m); r = reach(m)
        print(f'{name}: reach {r:.1f}', '' if r <= SAFE + 0.01 else '  <-- OUTSIDE the safe zone')
        s += (f'<g transform="translate({i * 108},2)"><circle cx="54" cy="54" r="36" fill="{G}"/><g clip-path="url(#c)">{svg(m)}</g>'
              f'<text x="54" y="108" fill="#B8AC9F" font-family="sans-serif" font-size="8" text-anchor="middle">{name}</text></g>')
        open(os.path.join(here, f'mark-{name}.xml'), 'w').write(xml(name, m))
    open(os.path.join(here, 'candidates.svg'), 'w').write(s + '</svg>')
