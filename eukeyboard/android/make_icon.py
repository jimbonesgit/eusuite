#!/usr/bin/env python3
"""Draws eukeyboard's launcher pictures from the mark that STANDS IN, Q1 (eukeyboard/CLAUDE.md: no mark is chosen;
Jim picks from docs/marks/eukeyboard-candidates.png). Run by hand when the mark's file changes; the PNGs it writes
into icon/ are what apply.py lays over HeliBoard's pictures of its logo (phones before Android 8 take these; from
Android 8 the launcher takes the adaptive icon, whose foreground apply.py writes from the same vector).

    python3 make_icon.py        (needs pycairo; apply.py and the build do not)

The one source is ../art/mark-Q1.xml, an Android vector in the launcher's 108-unit space, sized to the family
standard. The pictures are drawn by scripts/family_icons.py, as every family icon is.
"""
import os, sys

here = os.path.dirname(os.path.abspath(__file__))
repo = os.path.abspath(os.path.join(here, "..", ".."))
sys.path.insert(0, os.path.join(repo, "scripts"))
import family_icons as F  # noqa: E402

MARK = os.path.join(here, "..", "art", "mark-Q1.xml")

os.makedirs(os.path.join(here, "icon"), exist_ok=True)
for density, px in (("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)):
    for name, radius in (("ic_launcher.png", F.RADIUS), ("ic_launcher_round.png", 0.5)):
        out = os.path.join(here, "icon", f"{density}-{name}")
        F.tile(MARK, px, radius=radius).write_to_png(out)
        print(out)
