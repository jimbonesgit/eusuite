#!/usr/bin/env python3
"""The line under each phone app's mark on its opening screen (Jim, 2026-11-26: "on other apps splash screens
beside eumeter, which says know thyself, it can playfully say things like know thy weather, know thy mail").

    scripts/family_splash.py            writes <module>/src/main/res/drawable-xxhdpi/splash_branding.png
    scripts/family_splash.py --check    says which app has none, or one that is not its motto's; exit 1

The words are EuApps' `motto`, the one list. Drawn as eumeter's own (thin, spaced, quiet white) into Android's slot
for it (windowSplashScreenBrandingImage, 200 x 80 dp, Android 12 on). The marks are not touched. eumeter's is its own
file. The layer apps (eubrowser, eumail, euoffice, eutube) keep theirs in their layer folder; their apply.py lays it and
names it in the upstream's opening theme.
"""
import re, sys
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent.parent
MODULES = {"eusync": "eusync", "euhome": "euhome", "eumaps": "eumaps/android", "euview": "euview", "eufiles": "eufiles",
           "euweather": "euweather", "eumessages": "eumessages", "eusafe": "eusafe", "eutime": "eutime", "eubooks": "eubooks",
           "eucalendar": "eucalendar", "eustudio": "eustudio", "eureferences": "eureferences", "eumusic": "eumusic",
           "euinstaller": "euinstaller"}
LAYERS = {"eubrowser": "eubrowser/android/layer/splash", "eumail": "eumail/android/layer/splash",
          "euoffice": "euoffice/android/splash", "eutube": "eutube/android/layer/eutubephone/src/main/res/drawable-xxhdpi"}
W, H, INK = 600, 240, (255, 255, 255, 120)

def mottos():
    src = (ROOT / "eu-common/src/main/kotlin/com/eumeter/common/EuApps.kt").read_text()
    return dict(re.findall(r'App\("(\w+)".*?motto = "([^"]+)"', src))

def drawn(words):
    for size, gap in ((40, 12), (38, 9), (36, 6), (32, 4), (28, 3)):
        font = ImageFont.truetype(str(ROOT / "desktop/src/main/resources/fonts/NotoSans-Light.ttf"), size)
        wide = sum(font.getlength(c) + gap for c in words) - gap
        if wide <= W - 24: break
    else: sys.exit(f"'{words}' does not fit")
    im = Image.new("RGBA", (W, H), (255, 255, 255, 0)); d = ImageDraw.Draw(im); x = (W - wide) / 2
    for c in words: d.text((x, 40), c, font=font, fill=INK); x += font.getlength(c) + gap
    return im

said, bad = {"eutube": "know thy screen"} | mottos(), 0   # eutube is not in EuApps (it has no seam)
for app, folder in LAYERS.items():
    out = ROOT / folder / "splash_branding.png"; im = drawn(said[app])
    if "--check" in sys.argv:
        ok = out.exists() and Image.open(out).convert("RGBA").tobytes() == im.tobytes()
        bad += not ok; print(f"{'ok  ' if ok else 'MISSING'} {app}: {said[app]}")
    else: out.parent.mkdir(parents=True, exist_ok=True); im.save(out, optimize=True)
for app, module in MODULES.items():
    res = ROOT / module / "src/main/res"; out = res / "drawable-xxhdpi/splash_branding.png"; im = drawn(said[app])
    if "--check" in sys.argv:
        theme = res / "values-v31/themes.xml"
        ok = out.exists() and Image.open(out).convert("RGBA").tobytes() == im.tobytes() and theme.exists() and "@drawable/splash_branding" in theme.read_text()
        bad += not ok; print(f"{'ok  ' if ok else 'MISSING'} {app}: {said[app]}")
    else: out.parent.mkdir(exist_ok=True); im.save(out, optimize=True)
sys.exit(1 if bad else 0)
