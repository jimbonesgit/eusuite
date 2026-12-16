"""A slide with a coloured box off each side of it, one half on, and one well inside (the control). deck.py out.pptx"""
import sys
from pptx import Presentation
from pptx.util import Inches
from pptx.dml.color import RGBColor
p = Presentation(); p.slide_width, p.slide_height = Inches(13.333), Inches(7.5)
s = p.slides.add_slide(p.slide_layouts[6])
for name, rgb, x, y in [("left", "E03030", -4, 3), ("above", "30B030", 5, -2.5), ("right", "3050E0", 15, 3), ("below", "C030C0", 5, 8.5), ("half", "E0A020", -1, 0.5), ("inside", "20B0B0", 8, 3)]:
    b = s.shapes.add_shape(1, Inches(x), Inches(y), Inches(2), Inches(1.5)); b.name = name
    b.fill.solid(); b.fill.fore_color.rgb = RGBColor.from_string(rgb); b.line.fill.background()
p.slides.add_slide(p.slide_layouts[6])
p.save(sys.argv[1])
