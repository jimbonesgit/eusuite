"""euinstaller mark candidates, round 1 (2026-12-18): I1 to I8, for Jim to choose from.

euinstaller puts the family's apps on a phone and keeps them up to date (docs/EUINSTALLER.md). His rule for marks:
"always some icon element, some dots playing a role." One plain thing each, solid, and the dial's dots a part of it
that would be missed. Not used: two arrows round (eusync), a padlock or key (eusafe), a folder (eufiles).
Family parts only, LogoOrange -> LogoAmber on #0D0A08. No other product's mark.

  python3 docs/marks/euinstaller-candidates.py

writes the sheets (euinstaller-candidates.svg/.png, round 2 euinstaller-candidates-2.*, round 3 euinstaller-candidates-3.*) and euinstaller/mark-<name>.xml and -512.png.
On the phone: I2e (round 3, Jim 2026-12-18: I2 as it was, the column only lightly curved; round 2's I2a was overdone).
"""
import importlib.util, math, os

HERE = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location('marks_common', os.path.join(HERE, 'marks_common.py'))
M = importlib.util.module_from_spec(spec); spec.loader.exec_module(M)
dot, bar, poly, rrect, rframe, ring, arc_pts, G = M.dot, M.bar, M.poly, M.rrect, M.rframe, M.ring, M.arc_pts, M.G


def fall(x, y0, y1, n, a, b):
    return [dot(x, y0 + (y1 - y0) * i / (n - 1), a + (b - a) * i / (n - 1)) for i in range(n)]


def i1():
    """An arrow down, its head solid; the shaft the dots, growing as they come."""
    return fall(54.0, 24.0, 50.0, 4, 2.2, 4.0) + [poly([(36.0, 56.0), (72.0, 56.0), (54.0, 80.0)])]


def i2():
    """A tray, solid; what comes into it, a column of dots."""
    return [bar((28.0, 60.0), (28.0, 80.0), 6.0), bar((28.0, 80.0), (80.0, 80.0), 6.0), bar((80.0, 80.0), (80.0, 60.0), 6.0)] \
        + fall(54.0, 26.0, 66.0, 5, 2.4, 4.4)


def i3():
    """A box, solid; the dial's arc of dots round it: kept new."""
    return [rrect(38.0, 40.0, 32.0, 30.0, 4.0)] + [dot(x, y, 2.0 + 2.0 * i / 9)
                                                     for i, (x, y) in enumerate(arc_pts(54.0, 55.0, 29.0, 120.0, 400.0, 10))]


def i4():
    """A shelf of apps: three blocks solid, the fourth arriving in dots."""
    out = [bar((22.0, 78.0), (86.0, 78.0), 4.0)] + [rrect(24.0 + 16.0 * i, 56.0, 12.0, 18.0, 3.0) for i in range(3)]
    return out + [dot(78.0 + dx, y, 2.3 + 0.5 * k) for k, (dx, y) in enumerate(((0.0, 30.0), (0.0, 40.0), (0.0, 50.0), (0.0, 62.0)))]


def i5():
    """A phone, its frame solid; the arrow into it in dots."""
    return [rframe(34.0, 22.0, 40.0, 64.0, 7.0, 4.6)] + fall(54.0, 32.0, 58.0, 4, 2.0, 3.6) \
        + [poly([(44.0, 62.0), (64.0, 62.0), (54.0, 74.0)])]


def i6():
    """Planted: the ground solid; what grows from it, the dots rising and opening."""
    out = [bar((24.0, 80.0), (84.0, 80.0), 5.0)]
    out += fall(54.0, 72.0, 46.0, 4, 2.4, 3.6)
    return out + [dot(44.0, 38.0, 4.0), dot(64.0, 38.0, 4.0), dot(54.0, 30.0, 4.6)]


def i7():
    """A stack of three, solid; the next one falling onto it as dots."""
    out = [rrect(30.0, 72.0, 48.0, 8.0, 3.0), rrect(30.0, 60.0, 48.0, 8.0, 3.0), rrect(30.0, 48.0, 48.0, 8.0, 3.0)]
    return out + [dot(36.0 + 9.0 * i, 34.0, 2.2 + 0.45 * i) for i in range(5)]


def i8():
    """An open hand of dots holding one solid square: given, not taken."""
    out = [rrect(42.0, 30.0, 24.0, 24.0, 4.0)]
    return out + [dot(x, y, 2.2 + 1.8 * abs(i - 4.5) / 4.5) for i, (x, y) in enumerate(arc_pts(54.0, 46.0, 26.0, 105.0, 255.0, 10))]


def curve(p0, c, p1, n, a, b):
    """n dots along a quadratic curve from p0 (small) to p1 (large), bent towards c."""
    out = []
    for i in range(n):
        t = i / (n - 1)
        x = (1 - t) ** 2 * p0[0] + 2 * (1 - t) * t * c[0] + t * t * p1[0]
        y = (1 - t) ** 2 * p0[1] + 2 * (1 - t) * t * c[1] + t * t * p1[1]
        out.append(dot(x, y, a + (b - a) * t))
    return out


def tray():
    """I2's tray, drawn bolder than in round 1 so it holds its own beside the family's solid shapes."""
    return [bar((27.0, 58.0), (27.0, 80.0), 9.0), bar((27.0, 80.0), (81.0, 80.0), 9.0), bar((81.0, 80.0), (81.0, 58.0), 9.0)]


def i2a():
    """I2, round 2: the dots come in from the upper left on a curve and drop into the tray."""
    return tray() + curve((24.0, 30.0), (54.0, 16.0), (54.0, 64.0), 6, 2.4, 5.0)


def i2b():
    """I2, round 2: the same from the upper right, as eufiles' dots arrive."""
    return tray() + curve((84.0, 30.0), (54.0, 16.0), (54.0, 64.0), 6, 2.4, 5.0)


def i2c():
    """I2, round 2: a lazy S of dots, swinging in and settling in the tray."""
    out = tray()
    for i in range(7):
        t = i / 6
        out.append(dot(54.0 + 13.0 * math.sin(t * math.pi * 1.25), 22.0 + 42.0 * t, 2.4 + 2.6 * t))
    return out


def i2d():
    """I2, round 2: a high arc over the tray's rim, the last dot landing inside."""
    return tray() + curve((18.0, 48.0), (34.0, 2.0), (56.0, 64.0), 7, 2.3, 5.0)


def i2e():
    """I2 as it was (its tray, its dot sizes), the column only bent a little from the vertical: no hook, no depth."""
    out = [bar((28.0, 60.0), (28.0, 80.0), 6.0), bar((28.0, 80.0), (80.0, 80.0), 6.0), bar((80.0, 80.0), (80.0, 60.0), 6.0)]
    return out + curve((45.0, 27.0), (52.0, 42.0), (54.0, 66.0), 5, 2.4, 4.4)


DESIGNS3 = {
    'I2': ('I2 as chosen, the column straight', i2),
    'I2e': ('I2, the column bent lightly from the vertical', i2e),
}

DESIGNS2 = {
    'I2a': ('I2, the dots curving in from the upper left', i2a),
    'I2b': ('I2, the dots curving in from the upper right', i2b),
    'I2c': ('I2, a lazy S of dots settling in', i2c),
    'I2d': ('I2, a high arc over the rim, landing inside', i2d),
}

DESIGNS = {
    'I1': ('An arrow down: the head solid, the shaft the dots', i1),
    'I2': ('A tray, solid; what comes into it in dots', i2),
    'I3': ('A box, solid; the dial\'s arc round it: kept new', i3),
    'I4': ('A shelf: three apps solid, the fourth arriving in dots', i4),
    'I5': ('A phone, solid; the arrow into it in dots', i5),
    'I6': ('Planted: the ground solid, what grows in dots', i6),
    'I7': ('A stack of three, the next falling onto it in dots', i7),
    'I8': ('A square held in a hand of dots: given, not taken', i8),
}
MARKS = [(k, d, M.fitted(f)) for k, (d, f) in DESIGNS.items()]

MARKS2 = [(k, d, M.fitted(f)) for k, (d, f) in DESIGNS2.items()]
MARKS3 = [(k, d, M.fitted(f)) for k, (d, f) in DESIGNS3.items()]

if __name__ == '__main__':
    M.write_marks(MARKS + MARKS2 + MARKS3[1:], os.path.join(HERE, 'euinstaller'), 'euinstaller', 'docs/marks/euinstaller-candidates.py')
    M.render(os.path.join(HERE, 'euinstaller-candidates-3'), MARKS3, 'euinstaller — round 3: I2, lightly curved',
             'Jim, 2026-12-18: "not 3d and not a hook ... just a light curve from the vertical it was at".', cols=2)
    M.render(os.path.join(HERE, 'euinstaller-candidates-2'), MARKS2, 'euinstaller — round 2: I2 with the dots curving in',
             'Jim, 2026-12-18: "i2 is better there, but dots can be a bit curved coming in for more playful vibe".', cols=4)
    M.render(os.path.join(HERE, 'euinstaller-candidates'), MARKS, 'euinstaller — candidate marks',
             'One plain thing each, the dial\'s dots a part of it. LogoOrange → LogoAmber on #0D0A08. Jim picks.', cols=4)
