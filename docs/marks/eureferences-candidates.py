"""eureferences mark candidates (2026-12-04). Family parts only: LogoOrange -> LogoAmber
on the deep ground #0D0A08 and the dial's dots, here telling a citation
matched to its entry and put right: quotation marks, a numbered citation in
brackets, a mark in the text joined to its line in the list, a list with a
tick, two ends linked both ways, a shelf, a proofreader's caret. No other
product's mark (no Zotero Z, no Mendeley or EndNote shapes; no asterisk
burst). Fill-only shapes in the 108-unit adaptive-icon space, sized and
centred to the family standard (marks_common.py, eumail's helpers).

  python3 docs/marks/eureferences-candidates.py

writes
  docs/marks/eureferences-candidates.svg / .png   the sheet
  docs/marks/eureferences/mark-<name>.xml         each candidate as a vector drawable
  docs/marks/eureferences/mark-<name>-512.png     each candidate as a 512 px tile (cairo)
Nothing here is wired in until Jim picks.
"""
import importlib.util, math, os

HERE = os.path.dirname(os.path.abspath(__file__))
_spec = importlib.util.spec_from_file_location('marks_common', os.path.join(HERE, 'marks_common.py'))
M = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(M)
dot, bar, poly, rrect, rframe, run, line, arc_pts, stroke, graduated, qfill, G = (
    M.dot, M.bar, M.poly, M.rrect, M.rframe, M.run, M.line, M.arc_pts, M.stroke, M.graduated, M.qfill, M.G)


def quote(cx, cy, s=1.0):
    """One opening quotation mark: a dot and the tail that rises from it to the right."""
    p = lambda dx, dy: (cx + dx * s, cy + dy * s)
    tail = qfill([(p(-8.5, 0), p(-9.5, -17), p(6.5, -24)), (p(6.5, -24), p(8, -21.5), p(8.5, -18.5)),
                  (p(8.5, -18.5), p(-0.5, -14.5), p(0.5, -6.5)), (p(0.5, -6.5), p(-4, -3), p(-8.5, 0))])
    return [dot(cx, cy, 8.5 * s), tail]


def r1():
    """Quotation marks: two dots, each with its tail."""
    return quote(41.0, 63.0) + quote(67.0, 63.0)


def r2():
    """A numbered citation: [1], the brackets and the figure in line."""
    w = 4.8
    out = line([(39.0, 31.0), (30.0, 31.0), (30.0, 77.0), (39.0, 77.0)], w)
    out += line([(69.0, 31.0), (78.0, 31.0), (78.0, 77.0), (69.0, 77.0)], w)
    out += line([(47.5, 46.5), (55.5, 40.0), (55.5, 68.0)], 5.4)
    return out


def r3():
    """A citation matched: a mark in a line of text, a trail of dots, its entry in the list below."""
    w = 4.8
    out = [bar((27.0, 36.0), (40.0, 36.0), w), dot(51.0, 35.0, 5.6), bar((62.0, 36.0), (81.0, 36.0), w)]
    out += [dot(49.0, 46.5, 1.9), dot(44.0, 53.5, 1.9), dot(38.0, 59.0, 1.9)]
    out += [dot(31.0, 66.0, 5.6), bar((43.5, 66.0), (81.0, 66.0), w), bar((43.5, 77.0), (68.0, 77.0), w)]
    return out


def r4():
    """The list put right: entries in dots and lines, the last one ticked."""
    w = 5.0
    out = []
    for y in (36.0, 54.0):
        out += [dot(30.0, y, 3.6), bar((41.0, y), (79.0, y), w)]
    out += [dot(30.0, 72.0, 3.6), bar((41.0, 72.0), (52.0, 72.0), w)]
    out += line([(60.5, 71.0), (66.5, 77.0), (79.5, 63.5)], w)
    return out


def r5():
    """Both ways: a citation and its entry, two big dots, joined over and under by the dial's dots."""
    out = [dot(29.0, 54.0, 7.0), dot(79.0, 54.0, 7.0)]
    for s in (-1, 1):
        for i in range(1, 6):
            a = math.pi * i / 6
            out.append(dot(54.0 - 25.0 * math.cos(a), 54.0 + s * 20.0 * math.sin(a), 2.7))
    return out


def r6():
    """A shelf of works: three upright, one leaning, a dot on each spine."""
    out = [rrect(28.0, 36.0, 10.5, 40.0, 2.5), rrect(41.5, 29.0, 12.0, 47.0, 2.5), rrect(56.5, 40.0, 9.5, 36.0, 2.5)]
    a, b = (72.0, 71.5), (79.5, 39.0)
    out.append(bar(a, b, 9.0))
    out += [dot(33.25, 44.0, 1.9, G), dot(47.5, 37.5, 1.9, G), dot(61.25, 48.0, 1.9, G), dot(78.2, 44.5, 1.9, G)]
    return out


def r7():
    """The proofreader's caret: a line of dots, one missing, and the dot that belongs there being put in."""
    out = [dot(x, 57.0, 3.9) for x in (29.0, 41.5, 66.5, 79.0)]
    out += line([(45.5, 77.0), (54.0, 66.0), (62.5, 77.0)], 4.6)
    out.append(dot(54.0, 39.0, 6.0))
    return out


def r8():
    """What was written and what it refers to: a quotation mark, then the entry with its hanging indent."""
    w = 4.8
    out = quote(34.0, 47.0, 0.72) + quote(52.0, 47.0, 0.72)
    out += [dot(x, 45.0, r) for x, r in ((66.0, 2.2), (73.0, 2.6), (80.5, 3.0))]
    out += [bar((28.5, 61.0), (81.0, 61.0), w), bar((38.0, 71.0), (81.0, 71.0), w), bar((38.0, 81.0), (64.0, 81.0), w)]
    return out


DESIGNS = {
    'R1': ('Quotation marks: two dots, each with its tail', r1),
    'R2': ('A numbered citation: [1]', r2),
    'R3': ('Matched: a mark in the text, a trail of dots, its entry in the list', r3),
    'R4': ('The list put right: entries in dots and lines, one ticked', r4),
    'R5': ('Both ways: citation and entry joined by the dial\'s dots', r5),
    'R6': ('A shelf of works, one leaning', r6),
    'R7': ('The proofreader\'s caret: the missing dot being put in', r7),
    'R8': ('A quotation, and its entry with a hanging indent', r8),
}
MARKS = [(k, d, M.fitted(f)) for k, (d, f) in DESIGNS.items()]
TITLE = 'eureferences — candidate marks'
SUB = ('A citation matched and put right, told with the dial\'s dots, LogoOrange → LogoAmber on #0D0A08. '
       'Nothing wired in. Jim picks.')

if __name__ == '__main__':
    M.write_marks(MARKS, os.path.join(HERE, 'eureferences'), 'eureferences', 'docs/marks/eureferences-candidates.py')
    M.render(os.path.join(HERE, 'eureferences-candidates'), MARKS, TITLE, SUB)
