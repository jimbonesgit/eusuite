"""What a saved deck holds of its pictures: name, crop, size and stripes of the image kept."""
import io, sys
from PIL import Image
from pptx import Presentation
from pptx.oxml.ns import qn
for s in Presentation(sys.argv[1]).slides:
    for g in s.shapes:
        blip = next(g._element.iter(qn("a:blip")), None)
        if blip is None: print(g.name, "no picture"); continue
        im = Image.open(io.BytesIO(s.part.related_part(blip.get(qn("r:embed"))).blob)).convert("RGB")
        r = next(g._element.iter(qn("a:srcRect")), None)
        row = [im.getpixel((x, im.height // 2)) for x in range(im.width)]
        print(g.name, "crop", {k: int(v) for k, v in r.attrib.items()} if r is not None else {}, "image", im.size, "colours", 1 + sum(a != b for a, b in zip(row, row[1:])),
              "at", round(g.left / 914400, 2), round(g.top / 914400, 2), round(g.width / 914400, 2), round(g.height / 914400, 2), "turned", round(g.rotation))
