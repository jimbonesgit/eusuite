#!/usr/bin/env python3
"""Draws eutube's TV banner: its mark, T7 (Jim, 2026-12-04), and beside it the word "eutube",
lowercase, in plain type, on the ground every family mark sits on. Run by hand when the mark, the
tones or the type change; the two PNGs it writes into banner/ are what apply.py lays over
SmartTube's banners.

    python3 make_banner.py euinstaller <mark.xml> <out.png>
                                  the same for another app of the family that runs on a TV (one PNG, 640 wide;
                                  a longer word is set smaller so that the pair keeps off the edges)

    python3 make_banner.py        (needs Pillow, pycairo and Noto Sans; apply.py and the build need none)

The mark is ../art/mark-T7.xml, drawn by scripts/family_icons.py (the family's one renderer) with
no tile of its own: the banner is already its ground. Tones from eu-look's EuPalette.kt: the word
in OnSurfaceWarm. The logo's orange-to-amber is for the mark alone, so the word does not take it.
"""
import io, os, re, sys
from PIL import Image, ImageDraw, ImageFont

here = os.path.dirname(os.path.abspath(__file__))
repo = os.path.abspath(os.path.join(here, "..", ".."))
sys.path.insert(0, os.path.join(repo, "scripts"))
import family_icons as F  # noqa: E402

palette = open(os.path.join(repo, "eu-look", "kotlin", "com", "eumeter", "look", "EuPalette.kt"), encoding="utf-8").read()
tone = lambda name: "#" + re.search(rf"val {name} = Color\(0xFF([0-9A-Fa-f]{{6}})\)", palette).group(1)
GROUND = "#0D0A08"
FONT = "/usr/share/fonts/truetype/noto/NotoSans-Regular.ttf"
WORD, MARK = "eutube", os.path.join(here, "..", "art", "mark-T7.xml")
OUT = None
if len(sys.argv) == 4: WORD, MARK, OUT = sys.argv[1:]


def mark(px):
    """The mark alone on a clear square of px: on a tile that size it would be the family's icon."""
    buf = io.BytesIO(); F.tile(MARK, px, ground=False).write_to_png(buf); buf.seek(0)
    return Image.open(buf).convert("RGBA")


for width, height in (((640, 360),) if OUT else ((640, 360), (320, 180))):
    image = Image.new("RGBA", (width, height), GROUND)
    draw = ImageDraw.Draw(image)
    size = round(height * 0.26)
    font = ImageFont.truetype(FONT, size)
    word = draw.textlength(WORD, font=font)
    if OUT:                                          # (eutube's own stays exactly as it was)
        while word > width * 0.48: size -= 1; font = ImageFont.truetype(FONT, size); word = draw.textlength(WORD, font=font)
    side = round(height * 0.84)                      # the square the mark is drawn in; its ink is about 60 % of that
    picture = mark(side)
    box = picture.getbbox()                          # the ink itself: the pair is centred by what is seen
    ink = box[2] - box[0]
    gap = round(height * 0.10)
    left = round((width - (ink + gap + word)) / 2)
    image.alpha_composite(picture, (left - box[0], round((height - (box[1] + box[3])) / 2)))
    draw.text((left + ink + gap, height / 2), WORD, font=font, fill=tone("OnSurfaceWarm"), anchor="lm")
    out = OUT or os.path.join(here, "banner", f"app_banner_{width}.png")
    image.convert("RGB").save(out, optimize=True)
    print(out)
