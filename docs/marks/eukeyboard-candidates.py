"""eukeyboard mark candidates, round 1 (2026-12-21): Q1 to Q6, for Jim to choose from.

eukeyboard is the family's keyboard: it learns his words on the phone, swipe typing first, and what it learns is his.
His rule for marks: "always some icon element, some dots playing a role." One plain thing each, solid, and the dial's
dots a part of it that would be missed. Family parts only, LogoOrange -> LogoAmber on #0D0A08. No other product's mark.
Q, for the first key of the top row (K is eucalendar's letter).

  python3 docs/marks/eukeyboard-candidates.py

writes the sheet (eukeyboard-candidates.svg/.png) and eukeyboard/mark-<name>.xml and -512.png. Q1 IS CHOSEN (Jim, 2026-12-22):
it is the launcher icon (eukeyboard/art/mark-Q1.xml, a copy), the one that stood in until then. The sheet is kept as
it was shown to him, its line "Jim picks; Q1 stands in." with it.
"""
import importlib.util, math, os

HERE = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location('marks_common', os.path.join(HERE, 'marks_common.py'))
M = importlib.util.module_from_spec(spec); spec.loader.exec_module(M)
dot, bar, poly, rrect, rframe, ring, arc_pts, stroke = M.dot, M.bar, M.poly, M.rrect, M.rframe, M.ring, M.arc_pts, M.stroke


def grow(pts, a, b):
    n = len(pts) - 1
    return [dot(x, y, a + (b - a) * i / n) for i, (x, y) in enumerate(pts)]


def keys(rows, x0=26.0, y0=34.0, pitch=11.2, r=3.3, skip=()):
    """Rows of keys as dots, each row set in half a key, as a keyboard's are."""
    out = []
    for j, n in enumerate(rows):
        for i in range(n):
            if (j, i) in skip: continue
            out.append(dot(x0 + (max(rows) - n) * pitch / 2 + i * pitch, y0 + j * pitch, r))
    return out


def q1():
    """A keyboard: three rows of keys in dots, the space bar solid beneath them."""
    return keys((6, 5, 6), x0=26.0, y0=33.0, pitch=11.2, r=3.3) + [rrect(34.0, 66.0, 40.0, 9.0, 4.5)]


def q2():
    """A swipe: the keys in dots, the finger's path across them solid."""
    out = keys((6, 5, 6), x0=26.0, y0=36.0, pitch=11.2, r=2.4)
    pts = [(26.0 + 56.0 * i / 96, 47.2 - 13.5 * math.sin(2 * math.pi * 1.5 * i / 96) * (0.75 + 0.25 * i / 96)) for i in range(97)]
    return out + stroke(pts, 4.6)


def q3():
    """One key: its cap a solid frame, and on it the dial's arc of dots, a word being learnt."""
    return [rframe(30.0, 30.0, 48.0, 48.0, 11.0, 5.2)] + grow(arc_pts(54.0, 60.0, 14.0, 295.0, 425.0, 6), 2.0, 3.6)


def q4():
    """The place where the next letter goes: the caret solid, the words before it in dots."""
    out = [bar((66.0, 32.0), (66.0, 76.0), 5.0), bar((59.0, 32.0), (73.0, 32.0), 4.4), bar((59.0, 76.0), (73.0, 76.0), 4.4)]
    for j, n in enumerate((3, 5, 4)):
        for i in range(n):
            out.append(dot(54.0 - i * 8.6, 42.0 + j * 12.0, 2.2 + 0.28 * (n - i)))
    return out


def q5():
    """A word kept: the key solid, the dots that rise from it the ones it has learnt."""
    return [rrect(31.0, 58.0, 46.0, 20.0, 7.0)] + grow(arc_pts(54.0, 66.0, 27.0, 300.0, 420.0, 7), 2.2, 4.0)


def q6():
    """Two rows of keys, solid; the row being typed, above them, in dots that grow."""
    out = [rrect(28.0 + i * 13.6, 56.0, 10.6, 10.6, 3.0) for i in range(4)]
    out += [rrect(34.8 + i * 13.6, 69.6, 10.6, 10.6, 3.0) for i in range(3)]
    return out + grow([(33.3 + i * 10.4, 42.0 - 1.2 * i) for i in range(5)], 2.4, 4.4)


DESIGNS = {
    'Q1': ('A keyboard: the keys in dots, the space bar solid', q1),
    'Q2': ('A swipe: the keys in dots, the path across them solid', q2),
    'Q3': ('One key, solid; on it the dial\'s arc, a word being learnt', q3),
    'Q4': ('The caret, solid; the words before it in dots', q4),
    'Q5': ('A key, solid; the words it has learnt rising from it in dots', q5),
    'Q6': ('Keys, solid; the row being typed above them in dots', q6),
}
MARKS = [(k, d, M.fitted(f)) for k, (d, f) in DESIGNS.items()]

if __name__ == '__main__':
    M.write_marks(MARKS, os.path.join(HERE, 'eukeyboard'), 'eukeyboard', 'docs/marks/eukeyboard-candidates.py')
    M.render(os.path.join(HERE, 'eukeyboard-candidates'), MARKS, 'eukeyboard — candidate marks',
             'One plain thing each, the dial\'s dots a part of it. LogoOrange → LogoAmber on #0D0A08. Jim picks; Q1 stands in.', cols=3)
