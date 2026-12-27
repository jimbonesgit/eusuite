"""eubooks mark candidates, round 4 (2026-12-27): B3a itself, mended. B3e to B3j, for Jim to choose from.

Jim, 2026-12-27, of round 3: "you did too much for eubooks, b3a was nearly good just straight lines and bigger dots
is all."

So nothing new here: B3a's open book seen the same way, the cover opening on the left (solid), the first page on the
right in outline with the spine, the same corners and the same tone. Two things change.
  Straight: every edge of B3a that was a curve is a straight line between the same corners. The page's top and bottom
  edges, which bowed, run straight from the spine to the outer corners. The cover, whose three free edges bowed, is a
  flat four-cornered shape on B3a's own corners (B3e to B3h); in B3i its outer edge is upright, so it is a true
  parallelogram; in B3j the cover and the page are two plain upright rectangles.
  Bigger dots: B3a has 24 dots 0.6 px across at 24 px, touching. Dots 1.9 px across and 1.3 px apart at 24 px are
  the aim (the sheet says each one's figures).
What the page has room for: with the cover as tall as B3a's, the page is about 7 px wide and 8 px high inside its
outline at 24 px. Two dots of 1.9 px with 1.3 px between them fit across and two down, no more: so B3e (two lines of
two), B3f (two and one, the last line shorter as now) and B3i meet the figures. Three lines, or three dots a line, only
fit by making the dots smaller: B3g (1.7 px, 1.0 apart) and B3h (1.5 px, 0.9 apart) are on the sheet to show what that
costs, and say so. Three rows of four was thrown out unseen: it needs 11 px. In B3j the cover is no taller than the
page, the whole mark is drawn larger, and three lines fit.
Labels go on from B3e: B3b, B3c and B3d were round 2 (eubooks/art/mark-candidates-2.png).

  python3 docs/marks/eubooks-candidates-4.py    ->  eubooks-candidates-4.svg and .png

Sheet only. Nothing here touches any app's icon: B3a stays eubooks' mark until Jim picks. The sheet, the measuring
and the drawing of every tile by scripts/family_icons.py are eubooks-candidates-3.py's.
"""
import importlib.util, os

HERE = os.path.dirname(os.path.abspath(__file__))
_s = importlib.util.spec_from_file_location('eubooks_3', os.path.join(HERE, 'eubooks-candidates-3.py'))
S = importlib.util.module_from_spec(_s); _s.loader.exec_module(S)
M, FI, dot = S.M, S.FI, S.dot

# B3a's own corners (eubooks/art/candidates.py): the spine from (54, 40) to (54, 76), the page's outer edge at 84
# from 35 to 72, its outline 3.6 wide; the cover from the spine out to (29, 21) and (28, 62).
C, SY, SB, OX, TOP, BOT, W = 54.0, 40.0, 76.0, 84.0, 35.0, 72.0, 3.6
MID = 69.0          # the middle of the page's inside, across


def page(top=TOP, bot=BOT):
    """The right page and the spine in outline, straight from corner to corner."""
    return M.line([(C, SY), (OX, top), (OX, bot), (C, SB), (C, SY)], W)


def cover(a=(29.0, 21.0), b=(28.0, 62.0)):
    """The cover, solid and flat: the spine's two ends and its two outer corners, joined straight."""
    return [M.poly([(C - 1.5, SY), a, b, (C - 1.5, SB)])]


def text(rows, r, pitch, y0=None):
    """Lines of dots on the page, each line starting at the same place on the left as writing does."""
    n = max(rows)
    x0 = MID - (n - 1) * pitch / 2
    y0 = 55.9 - (len(rows) - 1) * pitch / 2 if y0 is None else y0
    return [dot(x0 + i * pitch, y0 + j * pitch, r) for j, k in enumerate(rows) for i in range(k)]


def b3e(): return page() + cover() + text((2, 2), 3.7, 12.4)
def b3f(): return page() + cover() + text((2, 1), 3.7, 12.4)
def b3g(): return page() + cover() + text((2, 2, 1), 3.1, 9.7)
def b3h(): return page() + cover() + text((3, 3, 2), 2.75, 8.6)
def b3i(): return page() + cover((29.0, 21.0), (29.0, 57.0)) + text((2, 2), 3.7, 12.4)
def b3j(): return page(SY, SB) + cover((24.0, SY), (24.0, SB)) + text((2, 2, 1), 3.3, 10.9, 47.1)


DESIGNS = {
    'B3e': ('B3a with straight edges; two lines of two dots', '', b3e),
    'B3f': ('B3a straight; two dots, then one: the last line shorter', '', b3f),
    'B3g': ('To compare: three lines (2, 2, 1). Dots under the aim', '', b3g),
    'B3h': ('To compare: three lines (3, 3, 2). Dots under the aim', '', b3h),
    'B3i': ('The cover a true parallelogram; two lines of two', '', b3i),
    'B3j': ('Cover and page two plain upright rectangles; 2, 2, 1', '', b3j),
}

if __name__ == '__main__':
    S.sheet(os.path.join(HERE, 'eubooks-candidates-4'), 'eubooks — B3a mended: straight edges, bigger dots',
            ['Jim, 2026-12-27: “b3a was nearly good just straight lines and bigger dots is all.”',
             'The same book seen the same way. Every curved edge is a straight line between B3a’s own corners; the cover is flat. '
             'B3i makes the cover a true parallelogram, B3j makes both halves plain upright rectangles.',
             'Dot sizes are measured from the icons as drawn: the other apps’ dots are {fam_lo} to {fam_hi} px across at 24 px; '
             'eubooks’ today are {now} px and touch. The aim is 1.9 px across and 1.3 px apart: B3g and B3h are under it, shown to compare.'],
            ('now: B3a', FI.src('eubooks'), 'The mark eubooks has today'), S.build(DESIGNS), 'eubooks',
            script='docs/marks/eubooks-candidates-4.py')
