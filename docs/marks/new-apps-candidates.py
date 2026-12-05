"""All three 2026-12-04 rounds on one sheet: the family as it is, then eutube's T1..T8,
eustudio's S1..S8 and eureferences' R1..R8, each large and at 48 and 24 px.
The marks are the ones drawn by eutube/art/candidates.py, eustudio-candidates.py
and eureferences-candidates.py (imported, not copied); tiles, colours and type
are eumail's sheet's. Candidates only; nothing is wired in.

  python3 docs/marks/new-apps-candidates.py   ->  new-apps-candidates-2026-12-04.svg / .png
"""
import importlib.util, os

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.abspath(os.path.join(HERE, '..', '..'))


def load(name, *p):
    spec = importlib.util.spec_from_file_location(name, os.path.join(REPO, *p))
    mod = importlib.util.module_from_spec(spec); spec.loader.exec_module(mod)
    return mod


M = load('marks_common', 'docs', 'marks', 'marks_common.py')
E = M.E
ROWS = [('eutube', 'video, on SmartTube; a home grid of creators and what is recommended', load('t', 'eutube', 'art', 'candidates.py').MARKS),
        ('eustudio', 'making music from nothing: drawn soundwaves, microphone, MIDI', load('s', 'docs', 'marks', 'eustudio-candidates.py').MARKS),
        ('eureferences', 'citations matched to a bibliography and corrected', load('r', 'docs', 'marks', 'eureferences-candidates.py').MARKS)]


def sheet():
    fam = M.family()
    pad, fs, fg = 40, 92, 26
    W = int(2 * pad + len(fam) * (fs + fg))
    out, uid = [], [0]

    def nid(): uid[0] += 1; return uid[0]

    y = pad
    out.append(E.text(pad, y + 22, 'eutube, eustudio, eureferences — candidate marks', 26, anchor='start', weight=600))
    out.append(E.text(pad, y + 48, 'Three new apps beside the family: the dial\'s dots, LogoOrange → LogoAmber on #0D0A08. '
                      'Eight each (large · 48 and 24 px). Nothing wired in. Jim picks.', 14, E.MUTED, 'start'))
    y += 80
    out.append(E.text(pad, y + 14, 'The family today', 15, E.MUTED, 'start', 600)); y += 28
    for i, (name, inner) in enumerate(fam):
        x = pad + i * (fs + fg)
        out.append(E.tile(x, y, fs, inner, nid()))
        out.append(E.text(x + fs / 2, y + fs + 20, name, 13, E.MUTED))
    y += fs + 56
    big, cw = 132, (W - 2 * pad) / 8
    for app, what, marks in ROWS:
        out.append(E.text(pad, y + 14, app, 17, E.INK, 'start', 600))
        out.append(E.text(pad + 12 + 9.6 * len(app), y + 14, what, 13, E.MUTED, 'start')); y += 30
        for i, (k, desc, shapes) in enumerate(marks):
            x = pad + i * cw
            out.append(E.tile(x, y, big, E.mark_svg(shapes, f'c{k}'), nid()))
            out.append(E.tile(x + big + 10, y + big - 48, 48, E.mark_svg(shapes, f'c{k}m'), nid()))
            out.append(E.tile(x + big + 10, y + big - 48 - 10 - 24, 24, E.mark_svg(shapes, f'c{k}t'), nid()))
            out.append(E.text(x, y + big + 24, k, 16, E.INK, 'start', 600))
        y += big + 54
    out.append(E.text(pad, y + 14, 'Each row beside the family, as on a home screen (52 px)', 15, E.MUTED, 'start', 600)); y += 30
    hs, hg = 52, 14
    for app, what, marks in ROWS:
        x0 = pad
        for i, (name, inner) in enumerate(fam[:6]):
            out.append(E.tile(x0 + i * (hs + hg), y, hs, inner, nid()))
        x0 += 6 * (hs + hg) + 14
        for i, (k, desc, shapes) in enumerate(marks):
            out.append(E.tile(x0 + i * (hs + hg), y, hs, E.mark_svg(shapes, f'h{k}'), nid()))
            out.append(E.text(x0 + i * (hs + hg) + hs / 2, y + hs + 15, k, 11.5, E.MUTED))
        x0 += 8 * (hs + hg) + 14
        for i, (name, inner) in enumerate(fam[6:]):
            out.append(E.tile(x0 + i * (hs + hg), y, hs, inner, nid()))
        y += hs + 34
    H = int(y + pad - 10)
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{W}" height="{H}" viewBox="0 0 {W} {H}">'
            f'<rect width="{W}" height="{H}" fill="{E.BG}"/>' + ''.join(out) + '</svg>'), W, H


if __name__ == '__main__':
    s, W, H = sheet()
    base = os.path.join(HERE, 'new-apps-candidates-2026-12-04')
    open(base + '.svg', 'w').write(s)
    M.png(base + '.svg', base + '.png', W, H)
    print(f'new-apps-candidates-2026-12-04 {W}x{H}')
