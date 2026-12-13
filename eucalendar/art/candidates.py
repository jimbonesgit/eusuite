"""eucalendar mark candidates (2026-12-08). Family parts only: LogoOrange -> LogoAmber
on the deep ground #0D0A08 and the dial's dots, here telling days: a month as a
grid of dots with today lit, a calendar's page, a week, the year's twelve
months round the dial, an event lying across its days. One icon element and
dots, as every family mark. No other product's mark. Fill-only shapes in the
108-unit adaptive-icon space, sized and centred to the family standard
(docs/marks/marks_common.py, eumail's helpers).

  python3 eucalendar/art/candidates.py

writes
  eucalendar/art/mark-candidates.svg / .png   the sheet: the family as it is, then K1..K8 large and small
  eucalendar/art/mark-<name>.xml              each candidate as a vector drawable
  eucalendar/art/mark-<name>-512.png          each candidate as a 512 px tile (cairo)

THE MARK IS K2 (Jim, 2026-12-09). It was first worn
as a placeholder (copied by hand into the phone's and the desktop's resources;
nothing here writes into any app, and no other app's icon is touched).
"""
import importlib.util, math, os

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.abspath(os.path.join(HERE, '..', '..'))
_spec = importlib.util.spec_from_file_location('marks_common', os.path.join(REPO, 'docs', 'marks', 'marks_common.py'))
M = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(M)
dot, bar, poly, rrect, rframe, ring, G = M.dot, M.bar, M.poly, M.rrect, M.rframe, M.ring, M.G


def k1():
    """A month: five weeks of seven dots, and today the one large dot."""
    out = []
    for row in range(5):
        for c in range(7):
            x, y = 24.0 + 10.0 * c, 34.0 + 10.0 * row
            if (row, c) == (2, 4):
                out.append(dot(x, y, 5.6))
            else:
                out.append(dot(x, y, 2.3))
    return out


def k2():
    """A calendar's page: its frame, the two rings it hangs by, and the days inside as dots, today large."""
    out = [rframe(26.0, 30.0, 56.0, 52.0, 9.0, 4.4)]
    out += [bar((40.0, 23.0), (40.0, 34.0), 4.4), bar((68.0, 23.0), (68.0, 34.0), 4.4)]
    for row in range(3):
        for c in range(4):
            x, y = 37.5 + 11.0 * c, 47.0 + 10.5 * row
            out.append(dot(x, y, 4.6 if (row, c) == (1, 2) else 2.2))
    return out


def k3():
    """A page off the block: the solid band of the month on top, one day below, as a single large dot."""
    out = [rrect(28.0, 26.0, 52.0, 56.0, 9.0)]
    # the band stays solid; the rest of the page is cut back to a frame
    out.append(rrect(32.2, 42.0, 43.6, 35.8, 5.5, G))
    out.append(dot(54.0, 60.0, 8.2))
    out += [dot(41.0, 34.0, 2.1, G), dot(67.0, 34.0, 2.1, G)]
    return out


def k4():
    """A week: seven dots in a row, growing toward today, which wears a ring."""
    out = []
    xs = [22.0 + 10.4 * i for i in range(7)]
    rs = M.graduated(7, 2.0, 3.6)
    for i, (x, r) in enumerate(zip(xs, rs)):
        if i == 4:
            out.append(ring(x, 54.0, 8.6, 5.9))
            out.append(dot(x, 54.0, 3.4))
        else:
            out.append(dot(x, 54.0, r))
    return out


def k5():
    """The year round the dial: twelve dots for the months, the one it is now large, and the day in the middle."""
    out = []
    for i in range(12):
        a = math.radians(30 * i)
        x, y = 54.0 + 27.0 * math.sin(a), 54.0 - 27.0 * math.cos(a)
        out.append(dot(x, y, 5.4 if i == 11 else 2.6))
    out.append(rframe(43.0, 43.0, 22.0, 22.0, 5.0, 3.6))
    out.append(dot(54.0, 54.0, 2.8))
    return out


def k6():
    """An event across its days: a week of dots, and one round bar lying over three of them."""
    out = []
    for row, y in enumerate((38.0, 54.0, 70.0)):
        for c in range(5):
            x = 30.0 + 12.0 * c
            if row == 1 and c in (1, 2, 3):
                continue
            out.append(dot(x, y, 2.6))
    out.append(bar((42.0, 54.0), (66.0, 54.0), 9.6, 'grad'))
    return out


def k7():
    """A page turning: the frame of the day, its corner lifted, and the days to come as dots beneath the fold."""
    out = [rframe(27.0, 27.0, 54.0, 54.0, 9.0, 4.4)]
    # the lifted corner: the frame's bottom right cut away and a fold drawn across it
    out.append(poly([(62.0, 84.0), (84.0, 62.0), (84.0, 84.0)], G))
    out.append(bar((63.5, 80.0), (80.0, 63.5), 4.4, 'grad'))
    for i, (x, y) in enumerate(((40.0, 41.0), (54.0, 41.0), (68.0, 41.0), (40.0, 54.0), (54.0, 54.0), (40.0, 67.0))):
        out.append(dot(x, y, 4.4 if i == 4 else 2.3))
    return out


def k8():
    """Today in its month: a ring round one day, the days before it small, the days after it growing."""
    out = []
    cells = [(c, r) for r in range(4) for c in range(4)]
    for i, (c, r) in enumerate(cells):
        x, y = 33.0 + 14.0 * c, 33.0 + 14.0 * r
        if i == 9:
            out.append(ring(x, y, 7.6, 5.0))
            out.append(dot(x, y, 2.9))
        else:
            out.append(dot(x, y, 2.0 if i < 9 else 3.0))
    return out


DESIGNS = {
    'K1': ('A month: five weeks of seven dots, today the large one', k1),
    'K2': ('A calendar page on its two rings, the days inside as dots', k2),
    'K3': ('A page off the block: the month\'s band, one day as a dot', k3),
    'K4': ('A week: seven dots growing toward today, which wears a ring', k4),
    'K5': ('The year round the dial: twelve months, the day in the middle', k5),
    'K6': ('An event lying across its days', k6),
    'K7': ('A page turning: today, and the days to come', k7),
    'K8': ('Today ringed in its month; the days ahead growing', k8),
}
MARKS = [(k, d, M.fitted(f)) for k, (d, f) in DESIGNS.items()]
TITLE = 'eucalendar — candidate marks'
SUB = ('Days, told with the dial\'s dots, LogoOrange → LogoAmber on #0D0A08. '
       'Nothing chosen: the app wears K2 as a placeholder until Jim picks.')



def png(svg_path, png_path, W, H):
    """The sheet as a picture: headless Chrome, as every earlier sheet (marks_common.png), here with its own
    background traffic switched off and every address but the local file sent nowhere: nothing leaves the machine."""
    import shutil, subprocess, tempfile
    chrome = shutil.which('google-chrome') or shutil.which('chromium')
    if not chrome:
        print('NO CHROME: svg only'); return
    with tempfile.TemporaryDirectory() as prof:
        subprocess.run([chrome, '--headless', '--disable-gpu', '--hide-scrollbars', '--no-first-run',
                        '--disable-background-networking', '--disable-component-update', '--disable-sync', '--no-pings',
                        '--disable-default-apps', '--proxy-server=http://127.0.0.1:9',
                        f'--user-data-dir={prof}', f'--screenshot={png_path}',
                        f'--window-size={W},{H}', 'file://' + svg_path], check=False,
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


if __name__ == '__main__':
    M.write_marks(MARKS, HERE, 'eucalendar', 'eucalendar/art/candidates.py')
    s, W, H = M.E.sheet(MARKS, TITLE, SUB)
    base = os.path.join(HERE, 'mark-candidates')
    open(base + '.svg', 'w').write(s)
    png(base + '.svg', base + '.png', W, H)
    print(f'eucalendar/art/mark-candidates {W}x{H}')
