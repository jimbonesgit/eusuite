"""Pictures of eight coloured stripes, cropped to the middle four: plain, with round corners, round and turned, round and mirrored. deck.py out.pptx"""
import io, sys
from PIL import Image
from pptx import Presentation
from pptx.oxml.ns import qn
from pptx.util import Inches
from pptx.enum.shapes import MSO_SHAPE
STRIPES = ["E03030", "30B030", "3050E0", "C030C0", "20B0B0", "E0A020", "804020", "101060"]
im = Image.new("RGB", (800, 400))
for i, c in enumerate(STRIPES): im.paste(tuple(bytes.fromhex(c)), (i * 100, 0, i * 100 + 100, 400))
p = Presentation(); p.slide_width, p.slide_height = Inches(13.333), Inches(7.5)
for name, shape, turn in [("plain", None, 0), ("round", MSO_SHAPE.ROUNDED_RECTANGLE, 0), ("turned", MSO_SHAPE.ROUNDED_RECTANGLE, 30), ("mirrored", MSO_SHAPE.ROUNDED_RECTANGLE, 0)]:
    s = p.slides.add_slide(p.slide_layouts[6]); b = io.BytesIO(); im.save(b, "png"); b.seek(0)
    g = s.shapes.add_picture(b, Inches(4), Inches(2), Inches(4), Inches(4)); g.name = name
    g.crop_left = g.crop_right = 0.25; g.rotation = turn
    if name == "mirrored": g._element.spPr.find(qn("a:xfrm")).set("flipH", "1")
    if shape: g.auto_shape_type = shape
p.save(sys.argv[1])
