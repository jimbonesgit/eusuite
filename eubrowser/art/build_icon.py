#!/usr/bin/env python3
"""eubrowser icons from ONE mark (an Android vector in the 108-unit
adaptive-icon space), so the desktop icon and the Android launcher
foreground are always the same drawing.

    python3 build_icon.py [mark.xml] [--out DIR] [--name eubrowser]

mark.xml defaults to ./mark.xml — the chosen mark. Writes
    DIR/eubrowser-<size>.png   16…512, rounded tile on the deep ground
    DIR/ic_launcher_foreground.xml  (the mark, copied) for the Android app
The renderer is eumaps/art/build_icon.py's (the family's one renderer).
"""
import argparse, os, shutil, sys
here = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(here, "..", "..", "eumaps", "art"))
import cairo, build_icon as B

SIZES = (16, 32, 48, 64, 128, 256, 512)
ZOOM = 1.42   # a launcher shows the middle 72 of the 108 units; a desktop tile should fill the same way

def tile(mark, px):
    surf = cairo.ImageSurface(cairo.FORMAT_ARGB32, px, px); c = cairo.Context(surf)
    B.rounded_rect(c, 0, 0, px, px, px * 0.22); c.clip()
    c.set_source_rgb(*B.hex_rgb(B.GROUND_HEX)); c.paint()
    c.translate(px / 2, px / 2); c.scale(px / 108 * ZOOM, px / 108 * ZOOM); c.translate(-54, -54)
    B.draw_android_vector(c, mark)
    return surf

if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("mark", nargs="?", default=os.path.join(here, "mark.xml"))
    ap.add_argument("--out", default=os.path.join(here, "out"))
    ap.add_argument("--name", default="eubrowser", help="file prefix: eumail/desktop/install.sh draws eumail's mark with this too")
    a = ap.parse_args()
    os.makedirs(a.out, exist_ok=True)
    for s in SIZES:
        tile(a.mark, s).write_to_png(os.path.join(a.out, f"{a.name}-{s}.png"))
    shutil.copyfile(a.mark, os.path.join(a.out, "ic_launcher_foreground.xml"))
    print("icons from", os.path.relpath(a.mark), "->", os.path.relpath(a.out))
