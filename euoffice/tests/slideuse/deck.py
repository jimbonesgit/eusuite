"""Three slides; on the first a group of three boxes as PowerPoint writes one (p:grpSp), and a box by itself.
The second slide holds a tall box, the third nothing. deck.py out.pptx"""
import sys
from pptx import Presentation
from pptx.util import Inches
from pptx.dml.color import RGBColor
p = Presentation(); p.slide_width, p.slide_height = Inches(13.333), Inches(7.5)
def box(shapes, name, rgb, x, y, w=2, h=1.5):
    b = shapes.add_shape(1, Inches(x), Inches(y), Inches(w), Inches(h)); b.name = name
    b.fill.solid(); b.fill.fore_color.rgb = RGBColor.from_string(rgb); b.line.fill.background()
s = p.slides.add_slide(p.slide_layouts[6])
g = s.shapes.add_group_shape(); g.name = "group"
for name, rgb, x in [("one", "E03030", 2), ("two", "30B030", 5), ("three", "3050E0", 8)]:
    box(g.shapes, name, rgb, x, 2)
box(s.shapes, "alone", "E0A020", 5, 5)
s = p.slides.add_slide(p.slide_layouts[6]); box(s.shapes, "tall", "C030C0", 6, 0.5, 1.5, 6.5)
p.slides.add_slide(p.slide_layouts[6])
p.save(sys.argv[1])
