#!/usr/bin/env python3
"""Draws eutube's launcher pictures from its mark, T7 (Jim, 2026-12-04: the tube set in outline,
its aerials in dots, play on the screen). Run by hand when the mark's file changes; the PNGs it
writes into icon/ are what apply.py lays over SmartTube's pictures of its logo.

    python3 make_icon.py        (needs pycairo; apply.py and the build do not)

The one source is ../art/mark-T7.xml, an Android vector in the launcher's 108-unit space, already
sized to the family standard. The pictures are drawn by scripts/family_icons.py, as every family
icon is: the mark on the rounded #0D0A08 tile (corner 22 %), its span 63 % of the tile.

    icon/app_icon_320.png            the launcher icon where there are no adaptive icons (before
                                     Android 8, and TV launchers that take the picture as it is)
    icon/generic_channels_300.png    the TV-channel picture: the same on a full square, no corner

From Android 8 the launcher takes the adaptive icon instead (layer/…/mipmap-anydpi-v26/app_icon.xml:
the ground, and the same vector as its foreground, laid by apply.py).
"""
import os, sys

here = os.path.dirname(os.path.abspath(__file__))
repo = os.path.abspath(os.path.join(here, "..", ".."))
sys.path.insert(0, os.path.join(repo, "scripts"))
import family_icons as F  # noqa: E402

MARK = os.path.join(here, "..", "art", "mark-T7.xml")

os.makedirs(os.path.join(here, "icon"), exist_ok=True)
for name, px, radius in (("app_icon_320.png", 320, F.RADIUS), ("generic_channels_300.png", 300, 0.0)):
    out = os.path.join(here, "icon", name)
    F.tile(MARK, px, radius=radius).write_to_png(out)
    print(out)
