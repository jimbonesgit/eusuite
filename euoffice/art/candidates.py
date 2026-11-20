"""euoffice mark candidates (set-up round, 2026-11-20). Family parts only:
LogoOrange -> LogoAmber on the deep ground #0D0A08 and the dial's dots, here
telling a document: a page with its corner folded, its lines written in dots,
a sheet's grid of dots, a slide's columns of dots rising like the dial.
Nothing borrowed from Collabora's, LibreOffice's or Microsoft's marks (all
trademarks: no coloured document stack, no "L"/"C", no tile of four squares).
Fill-only shapes in the 108-unit adaptive-icon space, inside the safe zone
(radius 31.5 of 33). Drawing helpers, the family row, the sheet and the
safe-zone measure are eumail's (eumail/art/candidates.py), imported, not copied.

  python3 euoffice/art/candidates.py

writes
  euoffice/art/mark-candidates.svg   the sheet: the family as it is (eumail's M12
                                     included), then E1..E8 large and at launcher
                                     size (48, 32, 24 px), then each beside the family
  euoffice/art/mark-candidates.png   the sheet rendered by headless Chrome
  euoffice/art/mark-<name>.xml       each candidate as a vector drawable
  euoffice/art/mark-<name>-512.png   each candidate as a 512 px tile (cairo)
The pick is copied by hand over euoffice/branding/android/drawable/eu_mark.xml
(the launcher foreground, phone) and turned into the desktop icons by
euoffice/desktop/build_icons.py. Until then the placeholder there is E1.
"""
import importlib.util, math, os, shutil, subprocess, sys

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.abspath(os.path.join(HERE, '..', '..'))


def _eumail():
    spec = importlib.util.spec_from_file_location('eumail_candidates', os.path.join(REPO, 'eumail', 'art', 'candidates.py'))
    mod = importlib.util.module_from_spec(spec); spec.loader.exec_module(mod)
    return mod


E = _eumail()
_EUMAIL_FAMILY = E.family
dot, rrect, rframe, bar, poly, f2, col, lerp, graduated, inset = (
    E.dot, E.rrect, E.rframe, E.bar, E.poly, E.f2, E.col, E.lerp, E.graduated, E.inset)
G, C, SAFE = E.G, E.C, E.SAFE

# ── the page: a rectangle whose top-right corner is folded ─────────────────
PX0, PY0, PX1, PY1, FOLD = 37.0, 29.0, 71.0, 79.0, 11.0


def page_pts(x0=PX0, y0=PY0, x1=PX1, y1=PY1, fold=FOLD):
    """Clockwise on screen: top-left, the fold's two ends, bottom-right, bottom-left."""
    return [(x0, y0), (x1 - fold, y0), (x1, y0 + fold), (x1, y1), (x0, y1)]


def path(pts):
    return 'M ' + ' L '.join(f'{f2(x)},{f2(y)}' for x, y in pts) + ' Z'


def page_solid(**kw):
    return dict(d=path(page_pts(**kw)), fill='grad')


def page_outline(t=4.0, **kw):
    pts = page_pts(**kw)
    return dict(d=path(pts) + ' ' + path(inset(pts, t)), fill='grad', rule='evenOdd')


def ear(x1=PX1, y0=PY0, fold=FOLD, fill='grad'):
    """The folded-over corner: a small triangle tucked under the cut."""
    return poly([(x1 - fold, y0), (x1 - fold, y0 + fold), (x1, y0 + fold)], fill)


def run(a, b, n, r, fill=None):
    return [dot(*lerp(a, b, i / (n - 1)), r, fill) for i in range(n)]


# ── the candidates ─────────────────────────────────────────────────────────

def e1():
    """Outlined page, corner folded; three lines of text in equal dots, the last line short."""
    out = [page_outline(), ear()]
    r, xl = 1.9, PX0 + 8.5
    for y, n in ((50.0, 5), (59.0, 5), (68.0, 3)):
        out += run((xl, y), (xl + 4.6 * (n - 1), y), n, r)
    return out


def e2():
    """Solid page, corner folded back in dark; the text lines cut into it as dark dots."""
    out = [page_solid(), ear(fill=G), bar((PX1 - FOLD, PY0), (PX1, PY0 + FOLD), 1.6, G)]
    r, xl = 2.0, PX0 + 7.0
    for y, n in ((46.0, 5), (54.5, 5), (63.0, 5), (71.5, 3)):
        out += run((xl, y), (xl + 5.0 * (n - 1), y), n, r, G)
    return out


def e3():
    """Outlined page; a sheet's grid of 3 x 3 dots in it, the dots growing down and right as the dial grows."""
    out = [page_outline(), ear()]
    sizes = graduated(5, 1.8, 3.2)
    for i in range(3):
        for j in range(3):
            out.append(dot(PX0 + 10.0 + 7.5 * j, 48.0 + 9.5 * i, sizes[i + j]))
    return out


def e4():
    """Outlined slide (landscape) on a stand; inside, three columns of dots rising like a chart, the dial's growth."""
    x0, y0, w, h = 30.0, 32.0, 48.0, 34.0
    out = [rframe(x0, y0, w, h, 5.0, 4.0), bar((C, y0 + h), (C, 78.0), 4.0, 'grad'), bar((46.0, 78.0), (62.0, 78.0), 4.0, 'grad')]
    for k, n in enumerate((2, 3, 4)):
        x = 42.0 + 12.0 * k
        for i in range(n):
            out.append(dot(x, 59.5 - 6.5 * i, 2.0 + 0.3 * k))
    return out


def e5():
    """Outlined page; the lines of text in dots growing left to right, ragged as a paragraph is."""
    out = [page_outline(), ear()]
    xl = PX0 + 8.5
    for y, n in ((48.0, 4), (56.5, 4), (65.0, 4), (73.0, 2)):
        sizes = graduated(4, 1.5, 2.9)[:n]
        for i in range(n):
            out.append(dot(xl + 6.2 * i, y, sizes[i]))
    return out


def e6():
    """Three pages fanned behind one another (writing, sheet, slide): outlines, each a dot on its corner."""
    out = []
    for k, dx in enumerate((-7.0, 0.0, 7.0)):
        x0, x1 = 35.0 + dx, 59.0 + dx
        y0, y1 = 34.0 + abs(dx) * 0.5, 74.0 - abs(dx) * 0.2
        if k < 2:
            out.append(rframe(x0, y0, x1 - x0, y1 - y0, 3.5, 3.4))
            out.append(rrect(x0 + 3.4, y0 + 3.4, x1 - x0 - 6.8, y1 - y0 - 6.8, 1.0, G))
        else:
            out.append(page_outline(t=3.6, x0=x0, y0=y0, x1=x1, y1=y1, fold=9.0))
            out.append(ear(x1=x1, y0=y0, fold=9.0))
    for y in (50.0, 58.0, 66.0):
        out += run((x0 + 6.0, y), (x0 + 16.0, y), 3, 1.8)
    return out


def e7():
    """A lowercase e drawn in the dial's dots round a ring, its bar a line of dots: the family's letter."""
    out = []
    R, n = 21.0, 12
    sizes = graduated(n, 3.4, 1.6)
    for i in range(n):
        ang = math.radians(300 * i / (n - 1))                 # from the bar's right end, up over the top, round to the tail
        out.append(dot(C + R * math.cos(ang), C - R * math.sin(ang), sizes[i]))
    out += run((C - 14.0, C), (C + 14.0, C), 5, 2.6)[:-1]
    return out


def e8():
    """Solid page whose folded corner is one big dot (as eumail's mail-waiting), text in three dark lines."""
    x0, y0, x1, y1 = 36.0, 32.0, 72.0, 77.0
    out = [rrect(x0, y0, x1 - x0, y1 - y0, 4.0), dot(x1 - 3.0, y0 + 3.0, 10.0, G), dot(x1 - 3.0, y0 + 3.0, 6.3, col(x1))]
    for y, a in ((52.0, 29.0), (61.0, 29.0), (70.0, 20.0)):
        out.append(bar((x0 + 6.5, y), (x0 + 6.5 + a - 6.0, y), 3.6, G))
    return out


MARKS = {
    'E1': ('Outlined page, corner folded; three lines of text in equal dots', e1()),
    'E2': ('Solid page, folded corner; text cut in as dark dots', e2()),
    'E3': ('Outlined page holding a sheet\'s 3 x 3 grid of growing dots', e3()),
    'E4': ('A slide on its stand; columns of dots rising like a chart', e4()),
    'E5': ('Outlined page; text lines of dots growing left to right', e5()),
    'E6': ('Three pages fanned: writing, sheet, slide', e6()),
    'E7': ('A lowercase e in the dial\'s dots, its bar a line of dots', e7()),
    'E8': ('Solid page, its corner one big dot; three dark lines', e8()),
}


def mark_xml(desc, shapes):
    return E.mark_xml(desc, shapes).replace('eumail mark candidate', 'euoffice mark candidate').replace(
        'eumail/art/candidates.py', 'euoffice/art/candidates.py')


def family():
    """eumail's family row, and eumail itself (its chosen mark, M12)."""
    fam = _EUMAIL_FAMILY()
    m12 = os.path.join(REPO, 'eumail', 'android', 'layer', 'res', 'drawable', 'eu_mark_placeholder.xml')
    if os.path.exists(m12):
        fam.append(('eumail', E._euclock().vector_to_svg(m12, 'feumail')))
    return fam


def render(name, marks, title, subtitle, **kw):
    E.family = family                       # the sheet draws the family through this name
    s, W, H = E.sheet(marks, title, subtitle, **kw)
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
    for k, (desc, shapes) in MARKS.items():
        r = E.reach(shapes)
        print(f'{k}: reach {r:.1f} of {SAFE}', '' if r <= SAFE + 0.01 else '  <-- OUTSIDE the safe zone')
        open(os.path.join(HERE, f'mark-{k}.xml'), 'w').write(mark_xml(desc, shapes))
        E.tile_png(shapes, 512, os.path.join(HERE, f'mark-{k}-512.png'))
    render('mark-candidates', [(k, d, sh) for k, (d, sh) in MARKS.items()], 'euoffice — candidate marks',
           'A document told with the dial\'s dots, LogoOrange → LogoAmber on #0D0A08. '
           'E1 is laid as a placeholder until Jim picks.')
