#!/usr/bin/env python3
"""eubrowser icons from ONE mark (an Android vector in the 108-unit
adaptive-icon space), so the desktop icon and the Android launcher
foreground are always the same drawing.

    python3 build_icon.py [mark.xml] [--out DIR] [--name eubrowser]

mark.xml defaults to ./mark.xml — the chosen mark. Writes
    DIR/eubrowser-<size>.png   16…512, rounded tile on the deep ground
    DIR/ic_launcher_foreground.xml  (the mark, copied) for the Android app
The tile, its corner and the mark's size on it are the family's one standard
(scripts/family_icons.py, docs/LAUNCHER_AND_ICONS.md §7; 2026-11-23), so this
icon sits with every other family icon at the same size.
"""
import argparse, os, shutil, sys
here = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(here, "..", "..", "scripts"))
import family_icons as F

SIZES = (16, 32, 48, 64, 128, 256, 512)

def tile(mark, px):
    return F.tile(mark, px)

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
