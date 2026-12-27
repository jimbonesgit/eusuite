"""euoffice mark candidates, round 3 (2026-12-27): E13 turned right round, so the trail is behind the clip.

Jim, 2026-12-27, of round 2: "euoffice e13 is good but rotate 180, so its like a trail behind the paperclip launched
up not crashing down left."

E13r is E13 turned 180 degrees and nothing else: the paperclip is the head, up and to the right, and its three equal
dots trail behind it, below and to the left. Two close variants only: E13s, the dots very slightly smaller the farther
they are from the clip; E13t, the clip leaning 30 degrees and not 45. E13 as it was stands beside them.

  python3 docs/marks/euoffice-candidates-3.py    ->  euoffice-candidates-3.svg and .png

Sheet only. Nothing here touches any app's icon: E3 stays euoffice's mark until Jim picks. The clip and its trail are
euoffice-candidates-2.py's, the sheet eubooks-candidates-3.py's.
"""
import importlib.util, os

HERE = os.path.dirname(os.path.abspath(__file__))
_s = importlib.util.spec_from_file_location('euoffice_2', os.path.join(HERE, 'euoffice-candidates-2.py'))
R2 = importlib.util.module_from_spec(_s); _s.loader.exec_module(R2)
S, FI = R2.S, R2.FI


def e13r(): return R2.outer_trail(225, [4.0] * 3)
def e13s(): return R2.outer_trail(225, [4.2, 3.9, 3.6])
def e13t(): return R2.outer_trail(210, [4.0] * 3)


DESIGNS = {
    'E13r': ('E13 turned 180°: the clip launched up, its dots behind', '', e13r),
    'E13s': ('The same; the dots very slightly smaller away from the clip', '', e13s),
    'E13t': ('The same; the clip leaning 30° and not 45°', '', e13t),
    'E13': ('Round 2, as it was', '', R2.e13),
}

if __name__ == '__main__':
    S.sheet(os.path.join(HERE, 'euoffice-candidates-3'), 'euoffice — E13 turned round: the trail behind the paperclip',
            ['Jim, 2026-12-27: “e13 is good but rotate 180, so its like a trail behind the paperclip launched up not crashing down left.”',
             'E13r is E13 turned 180° and nothing else. E13s and E13t are the only variants; E13 as it was stands last.',
             'Dot sizes are measured from the icons as drawn: the other apps’ dots are {fam_lo} to {fam_hi} px across at 24 px; '
             'euoffice’s today are {now} px at the smallest. Every candidate’s are {cand} px or more.'],
            ('now: E3', FI.src('euoffice'), 'The mark euoffice has today'), S.build(DESIGNS), 'euoffice',
            script='docs/marks/euoffice-candidates-3.py')
