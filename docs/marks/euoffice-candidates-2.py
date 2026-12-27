"""euoffice mark candidates, round 2 (2026-12-27): E9 to E17, a paperclip whose dots leave the end of its wire.

Jim, 2026-12-27: "To ensure euoffice looks sufficiently distinct, we can make it a paperclip-based logo just using dots
as a trail at the end of the clip as if its launching away".

One clean paperclip each: flat, one even wire, the family's tone, LogoOrange -> LogoAmber on #0D0A08. The dial's dots are
the trail: they go on from the END of the wire, a little wider apart than eumaps' so they stay apart at 24 px. What
varies: three or four dots; equal or shrinking away; straight on or bending a little upwards; the clip upright, leaning
30 or 45 degrees; the trail from the outer end of the wire or from the inner one (where the wire itself turns to dots).
E1 to E8 were round 1 (euoffice/art/); these go on from E9.

Thrown out: five dots (equal or shrinking, tried at 45 degrees): to fit they come to 1.5 px across and 1.1 px apart at
24 px and read as a dashed line, the very thing Jim's eubooks comment is about. And a short thick clip, which read as
the letter e. The inner end is shut in by the clip's own turn, so its trail stays inside the clip: E17 shows it.

  python3 docs/marks/euoffice-candidates-2.py    ->  euoffice-candidates-2.svg and .png

Sheet only. Nothing here touches any app's icon: E3 stays euoffice's mark until Jim picks. The sheet, the measuring
and the drawing of every tile by scripts/family_icons.py are eubooks-candidates-3.py's.
"""
import importlib.util, math, os

HERE = os.path.dirname(os.path.abspath(__file__))
_s = importlib.util.spec_from_file_location('eubooks_3', os.path.join(HERE, 'eubooks-candidates-3.py'))
S = importlib.util.module_from_spec(_s); _s.loader.exec_module(S)
M, FI, dot = S.M, S.FI, S.dot


def turned(p, deg):
    """A point of the upright clip, leaning deg to the right about the middle of the tile."""
    a = math.radians(deg)
    return (54 + p[0] * math.cos(a) - p[1] * math.sin(a), 54 + p[0] * math.sin(a) + p[1] * math.cos(a))


def half(cx, cy, r, a0, a1, n=40):
    """Points round (cx, cy); the angle a in degrees, 0 to the right, 90 downwards on the screen."""
    return [(cx + r * math.cos(math.radians(a0 + (a1 - a0) * i / n)), cy + r * math.sin(math.radians(a0 + (a1 - a0) * i / n))) for i in range(n + 1)]


W = 5.6      # the wire


def clip(deg, w=W, R1=11.5, R2=7.0, top=-17.0, bottom=15.0, outer=-4.0, inner=12.0, R3=None, last=-6.0):
    """The paperclip, upright: its outer end top right, pointing up; down the right side, round the bottom, up the
    left side, round the top (the smaller turn), down the middle to the inner end. R3: one more turn, back up, as an
    office clip has. Returns (shapes, outer end, inner end, the way the inner end points)."""
    x2 = -R1 + 2 * R2
    pts = [(R1, outer)] + half(0, bottom, R1, 0, 180) + half(-R1 + R2, top, R2, 180, 360)
    if R3 is None:
        pts.append((x2, inner)); end, way = (x2, inner), (0, 1)
    else:
        pts += half(x2 - R3, inner, R3, 0, 180) + [(x2 - 2 * R3, last)]; end, way = (x2 - 2 * R3, last), (0, -1)
    return M.stroke([turned(q, deg) for q in pts], w), (R1, outer), end, way


def trail(deg, start, way, radii, w=W, bend=0.0, room=1.65):
    """The dots going on from the wire's end at start, the way it points: the first a dot's room off the wire's round
    end, the next each a little more than eumaps' rule on (centres room x the two radii apart; eumaps has 1.5, which
    closes up at 24 px). bend: how far the trail leans
    aside for each unit it travels squared (to the left of its way, which is upwards once the clip leans right)."""
    out, s, prev = [], w / 2, None
    for r in radii:
        s += (2 * r + r) if prev is None else room * (prev + r)
        side = bend * (s - w / 2) ** 2
        p = (start[0] + way[0] * s + way[1] * side, start[1] + way[1] * s - way[0] * side)
        out.append(dot(*turned(p, deg), r)); prev = r
    return out


def outer_trail(deg, radii, bend=0.0, room=1.65, **kw):
    shapes, o, _, _ = clip(deg, **kw)
    return shapes + trail(deg, o, (0, -1), radii, kw.get('w', W), bend, room)


def inner_trail(deg, radii, room=1.65, **kw):
    """The wire stops soon after its last turn and goes on as dots, inside the clip."""
    shapes, _, e, way = clip(deg, **kw)
    return shapes + trail(deg, e, way, radii, kw.get('w', W), 0.0, room)


UP = dict(top=-15.0, bottom=13.0, outer=3.0, inner=10.0)     # upright, the trail runs up beside the clip: a shorter clip keeps both large


def e9(): return outer_trail(0, [4.0] * 3, **UP)
def e10(): return outer_trail(0, [4.3, 4.0, 3.7, 3.4], **UP)
def e11(): return outer_trail(30, [4.0] * 3)
def e12(): return outer_trail(30, [4.3, 4.0, 3.7, 3.4], bend=0.005)
def e13(): return outer_trail(45, [4.0] * 3)
def e14(): return outer_trail(45, [4.6, 4.0, 3.4])
def e15(): return outer_trail(45, [4.3, 4.0, 3.7, 3.4], bend=0.005)
def e16(): return outer_trail(45, [3.8] * 3, w=4.6, R1=12.5, R2=8.4, R3=4.2, top=-13.0, bottom=12.0, inner=10.0, last=-9.0, outer=-2.0)
def e17(): return inner_trail(45, [3.8, 3.3, 2.8], inner=-14.0, outer=-14.0, room=1.6)


DESIGNS = {
    'E9': ('Upright; three equal dots straight up from the outer end', '', e9),
    'E10': ('Upright; four dots shrinking away, outer end', '', e10),
    'E11': ('Leaning 30°; three equal dots straight on, outer end', '', e11),
    'E12': ('Leaning 30°; four shrinking, bending a little upwards', '', e12),
    'E13': ('Leaning 45°; three equal dots straight on, outer end', '', e13),
    'E14': ('Leaning 45°; three dots shrinking away, straight on', '', e14),
    'E15': ('Leaning 45°; four shrinking, bending a little upwards', '', e15),
    'E16': ('Leaning 45°; an office clip’s extra turn, three equal dots', '', e16),
    'E17': ('Leaning 45°; the inner end turns to three shrinking dots', '', e17),
}

if __name__ == '__main__':
    S.sheet(os.path.join(HERE, 'euoffice-candidates-2'), 'euoffice — candidate marks, round 2: a paperclip, its dots a trail',
            ['Jim, 2026-12-27: “we can make it a paperclip-based logo just using dots as a trail at the end of the clip as if its launching away”.',
             'One flat paperclip, one even wire; the dots go on from the end of the wire. Every tile is drawn by the '
             'family’s own icon renderer, sized to the family standard.',
             'Dot sizes are measured from the icons as drawn: the other apps’ dots are {fam_lo} to {fam_hi} px across at 24 px (each one’s figure is '
             'under its name below); euoffice’s today are {now} px at the smallest. Every candidate’s are {cand} px or more.'],
            ('now: E3', FI.src('euoffice'), 'The mark euoffice has today'), S.build(DESIGNS), 'euoffice',
            script='docs/marks/euoffice-candidates-2.py')
