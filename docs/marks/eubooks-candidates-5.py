"""eubooks mark candidates, round 5 (2026-12-27): B3e with a flat upright page. B3k to B3n, for Jim to choose from.

Jim, 2026-12-27, of round 4: "b3e, but b3e i want the right side with the dots to be a perfect rectangle like proper
right angles and vertical orientation, so its a flat page there and then paralelogram cover opening. show also with 2x3
dot grid please in addition to the 2x2 in now."

So: the right page is a true upright rectangle in outline (four right angles, upright sides, level top and bottom), as
wide as B3e's page and as high as its spine. The cover is a true parallelogram, solid: its inner edge stands at the
page's left edge and is as high as the page, its outer edge is the same height and upright, 17 units higher up, as
B3e's cover rose. Then the dots:
  B3k  two across, two down, as B3e has now.
  B3l  two across, three down, in the same page.
  B3m  three across, two down, in the same page: the page is too narrow for three dots of the aimed size, so they
       are smaller, and the sheet says so.
  B3n  two across, three down, the page a little higher (42 units and not 36) so the six dots keep their size and
       stand clear of the outline; the cover follows.
The aim, as before: dots 1.9 px across and 1.3 px apart at 24 px. The sheet says what each one measures.

  python3 docs/marks/eubooks-candidates-5.py    ->  eubooks-candidates-5.svg and .png

Sheet only. Nothing here touches any app's icon: B3a stays eubooks' mark until Jim picks. B3e is round 4's
(eubooks-candidates-4.py); the sheet, the measuring and the drawing of every tile by scripts/family_icons.py are
eubooks-candidates-3.py's.
"""
import importlib.util, os

HERE = os.path.dirname(os.path.abspath(__file__))
_s = importlib.util.spec_from_file_location('eubooks_4', os.path.join(HERE, 'eubooks-candidates-4.py'))
R4 = importlib.util.module_from_spec(_s); _s.loader.exec_module(R4)
S, M, FI, dot = R4.S, R4.M, R4.FI, R4.dot

X0, X1, W = 54.0, 84.0, 3.6        # the page's left and right edges and its outline, as B3e's
RISE, OUT = 17.0, 29.0             # how far the cover's outer edge stands above its inner one, and where


def book(h):
    """The page, an upright rectangle h high in outline; the cover, a parallelogram on its left edge."""
    top, bot = 56.0 - h / 2, 56.0 + h / 2
    page = M.line([(X0, top), (X1, top), (X1, bot), (X0, bot), (X0, top)], W)
    cover = M.poly([(X0 - 1.5, top), (OUT, top - RISE), (OUT, bot - RISE), (X0 - 1.5, bot)])
    return page + [cover]


def grid(across, down, r, px, py=None):
    """across x down dots in the middle of the page, px apart across and py down."""
    py = px if py is None else py
    cx, cy = (X0 + X1) / 2, 56.0
    return [dot(cx + (i - (across - 1) / 2) * px, cy + (j - (down - 1) / 2) * py, r) for j in range(down) for i in range(across)]


def b3k(): return book(36.0) + grid(2, 2, 3.7, 12.4)
def b3l(): return book(36.0) + grid(2, 3, 3.5, 11.6, 11.0)
def b3m(): return book(36.0) + grid(3, 2, 2.75, 8.7, 11.0)
def b3n(): return book(42.0) + grid(2, 3, 3.8, 12.6)
# Jim, 2026-12-27, of this sheet: B3n, the dots slightly smaller. This is eubooks' mark (eubooks/art/lay_mark.py).
def b3n2(): return book(42.0) + grid(2, 3, 3.5, 12.0, 13.3)


DESIGNS = {
    'B3e': ('Round 4, as it was', '', R4.b3e),
    'B3k': ('The page a true upright rectangle; 2 across, 2 down', '', b3k),
    'B3l': ('The same page; 2 across, 3 down', '', b3l),
    'B3m': ('The same page; 3 across, 2 down: smaller dots', '', b3m),
    'B3n': ('The page a little higher; 2 across, 3 down', '', b3n),
    'B3n2': ('B3n, the dots slightly smaller', '', b3n2),
}

if __name__ == '__main__':
    import re
    NOW = re.search(r'eubooks mark (\w+)', open(FI.src('eubooks'), encoding='utf-8').read()).group(1)   # as the vector itself says
    S.sheet(os.path.join(HERE, 'eubooks-candidates-5'), 'eubooks — B3e with a flat upright page, the cover a parallelogram',
            ['Jim, 2026-12-27: “b3e, but … the right side with the dots to be a perfect rectangle like proper right angles and vertical orientation … '
             'then paralelogram cover opening. show also with 2x3 dot grid”.',
             'B3k to B3n: the page has four right angles, the cover is a true parallelogram on its left edge. The aim is dots 1.9 px across and 1.3 px apart at 24 px.',
             'Six dots at 24 px: B3n reads as dots (2.0 px across, 1.3 apart, the page a sixth higher). B3l only just (1.9 px, but 1.1 apart downwards and close '
             'to the outline). B3m does not: its dots are 1.5 px and 0.9 apart, a lattice more than dots. B3k’s four are the clearest.',
             'B3n2 (Jim picked B3n with slightly smaller dots): 1.85 px across at 24 px, 1.3 apart within a line, 1.7 between the lines.'],
            ('now: ' + NOW, FI.src('eubooks'), 'The mark eubooks has today'), S.build(DESIGNS), 'eubooks',
            script='docs/marks/eubooks-candidates-5.py')
