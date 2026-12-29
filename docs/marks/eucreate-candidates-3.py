"""eucreate's mark, round 3 (2026-12-29): C1's own brush with C1c's dots.

Jim, 2026-12-27: "c1c dots are good, the brush shouldnt have changed from c1". So the brush is round 1's, untouched
(its two dark gaps too, which round 2 had closed), and the dots are round 2's C1c.

  python3 docs/marks/eucreate-candidates-3.py    ->  eucreate-candidates-3.svg/.png, eucreate/mark-C1e.xml and -512.png
"""
import importlib.util, os

HERE = os.path.dirname(os.path.abspath(__file__))
s = importlib.util.spec_from_file_location('eucreate_2', os.path.join(HERE, 'eucreate-candidates-2.py'))
R2 = importlib.util.module_from_spec(s); s.loader.exec_module(R2)
R1, M = R2.R1, R2.M


def c1e(): return R1.brush(R2.TIP, 40) + R2.trail([3.7, 3.3, 2.9, 2.5, 2.1])


DESIGNS = {
    'C1': ('Round 1: the brush', R1.c1),
    'C1c': ('Round 2: the dots', R2.c1c),
    'C1e': ("C1's brush, C1c's dots", c1e),
}
MARKS = [(k, d, M.fitted(f)) for k, (d, f) in DESIGNS.items()]

if __name__ == '__main__':
    M.write_marks([m for m in MARKS if m[0] == 'C1e'], os.path.join(HERE, 'eucreate'), 'eucreate', 'docs/marks/eucreate-candidates-3.py')
    M.render(os.path.join(HERE, 'eucreate-candidates-3'), MARKS, 'eucreate — the brush of C1 with the dots of C1c',
             "The brush as it was in round 1, the dots as they were in round 2.", cols=3)
