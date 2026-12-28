#!/usr/bin/env python3
"""The eu family's desktop icons, all from ONE standard, so no icon drifts.

Jim, 2026-11-23: "some being on black square backgrounds some transparent,
but also net size seems somehow imbalanced with some. please make sure all
very consistent in this regard." Settled the same day: every desktop
launcher, dock and window icon is the rounded #0D0A08 tile with the app's
mark on it (docs/FAMILY_UI.md §18, §19). docs/LAUNCHER_AND_ICONS.md §7 has
the measurements and the reasons for the numbers below.

Each mark is the app's phone vector (an Android <vector> in the 108-unit
adaptive-icon space), the same drawing the phone's launcher shows, never a
bitmap scaled up. Every icon is drawn by `tile()` / `tile_svg()` here:

    TILE        the tile fills the whole canvas (no margin), as eubrowser's
                and nine of eleven family icons already did
    RADIUS      corner radius, 22 % of the side (the family's corner)
    the tile    is the 72 units a phone launcher shows of the 108, so the
                desktop tile and the phone icon have the same proportions
    MARK_SPAN   the mark's visual size (mark_span: geometric mean of its box's
                sqrt(w * h) and its convex hull's sqrt(area)) is 63 % of the
                tile, whatever the mark's shape; never past the phone's safe
                zone (REACH) or BOX_MAX; the box's centre on the tile's centre

Commands:
    python3 scripts/family_icons.py lay [app …]   write every app's desktop icons in the repo
    python3 scripts/family_icons.py sizes APP DIR [--name N] [--sizes 16,32,…]
                                                  PNGs APP-<n>.png (+ APP.svg) into DIR
    python3 scripts/family_icons.py measure FILE… print each icon's geometry
    python3 scripts/family_icons.py phone [--write app,app]
                                                  each phone mark against the standard; --write
                                                  sizes those apps' vectors to it (an eu_standard group)
    python3 scripts/family_icons.py tiles      eumeter's home tiles, computer and phone: each phone mark as the
                                                  phone's eumeter draws it (ui-core/src/marks/family-marks/)
    python3 scripts/family_icons.py sheet OUT.png [--before DIR]
                                                  the comparison sheet

The renderer for paths is eumaps/art/build_icon.py's (the family's one).
"""
import os as _eu_os, sys as _eu_sys
# NEVER CHANGE A MARK WITHOUT JIM'S YES (2026-11-26/29): this script re-sizes and re-centres every app's mark; the
# 2026-11-23 run changed euweather's mark size without his approval and it was reverted. It refuses to write unless
# EU_ICONS_APPROVED names the approval (who and when), e.g. EU_ICONS_APPROVED="Jim 2026-12-01 euweather".
if 'write' in _eu_sys.argv and not _eu_os.environ.get('EU_ICONS_APPROVED'):
    _eu_sys.exit("family_icons.py: writing marks needs Jim's explicit approval (set EU_ICONS_APPROVED). Nothing written.")
import argparse
import math
import os
import re
import sys
import xml.etree.ElementTree as ET

REPO = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(REPO, "eumaps", "art"))
import cairo  # noqa: E402
import build_icon as B  # noqa: E402  (path_data, svg_arc, rounded_rect, hex_rgb)

GROUND_HEX = "#0D0A08"

# ── the standard ──────────────────────────────────────────────────────────
TILE = 1.0          # the tile's side, share of the canvas
RADIUS = 0.22       # the corner, share of the tile's side
MARK_SPAN = 0.63    # the mark's span (mark_span), share of the tile's side
REACH = 33 / 72     # no ink farther from the centre than the phone's safe zone (a 66 circle in 108)
BOX_MAX = 0.80      # nor a box wider or taller than this share of the tile
SIZES = (16, 24, 32, 48, 64, 128, 256, 512)

# Each app's mark: the vector its phone launcher draws (the 108-unit
# adaptive-icon space). eumeter's launcher foreground is a bitmap; its traced
# vector (ic_splash_mark.xml, the same drawing in the same place) is used.
MARKS = {
    "eumeter": "app/src/main/res/drawable/ic_splash_mark.xml",
    "eusync": "eusync/src/main/res/drawable/ic_launcher_foreground.xml",
    "euhome": "euhome/src/main/res/drawable/ic_launcher_foreground.xml",
    "eufiles": "eufiles/src/main/res/drawable/ic_launcher_foreground.xml",
    "euview": "euview/src/main/res/drawable/ic_launcher_foreground.xml",
    "euweather": "euweather/src/main/res/drawable/ic_launcher_foreground.xml",
    "eumessages": "eumessages/src/main/res/drawable/ic_launcher_foreground.xml",
    "eutime": "eutime/src/main/res/drawable/ic_launcher_foreground.xml",
    "eusafe": "eusafe/src/main/res/drawable/ic_launcher_foreground.xml",
    "eumaps": "eumaps/android/src/main/res/drawable/ic_launcher_foreground.xml",
    "eubrowser": "eubrowser/art/mark.xml",
    "eumail": "eumail/android/layer/res/drawable/eu_mark_placeholder.xml",   # M12 (eumail/art/mark-M12.xml) as the phone takes it
    "euoffice": "euoffice/branding/android/drawable/eu_mark.xml",
    "eubooks": "eubooks/src/main/res/drawable/ic_launcher_foreground.xml",   # B3n2 (Jim, 2026-12-27; was B3a)
    "eucalendar": "eucalendar/src/main/res/drawable/ic_launcher_foreground.xml",   # K2 (Jim, 2026-12-09)
    "eureferences": "docs/marks/eureferences/mark-R14.xml",                  # R14 (Jim, 2026-12-04)
    "eumusic": "eumusic/src/main/res/drawable/ic_launcher_foreground.xml",   # U1 stands in until Jim picks (docs/marks/eumusic-candidates.png); phone only
    "euinstaller": "euinstaller/src/main/res/drawable/ic_launcher_foreground.xml",   # I2e (Jim, 2026-12-18: I2, "just a light curve from the vertical"; docs/marks/euinstaller-candidates-3.png); phone
    "eustudio": "docs/marks/eustudio/mark-S6.xml",                           # S6 (Jim, 2026-12-04); desktop only so far, no phone vector yet
}

# Where each desktop app's icon lives in the repo (one 512 px PNG that the
# package build turns into /opt/<app>/lib/<app>.png and the window icon).
# eubrowser, eumail and euoffice are drawn at install time by their own
# scripts, which call `sizes` below; euhome and eumaps have no desktop app.
DESKTOP_PNGS = {
    "eumeter": "desktop/src/main/resources/eumeter-tile.png",
    "eusync": "eusync-desktop/src/main/resources/eusync-tile.png",
    "eufiles": "eufiles-desktop/src/main/resources/eufiles-icon.png",
    "euview": "euview-desktop/src/main/resources/euview-icon.png",
    "euweather": "euweather-desktop/src/main/resources/euweather-icon.png",
    "eumessages": "eumessages-desktop/src/main/resources/eumessages-icon.png",
    "eutime": "eutime-desktop/src/main/resources/eutime-icon.png",
    "eusafe": "eusafe-desktop/src/main/resources/eusafe-icon.png",
    "eubooks": "eubooks-desktop/src/main/resources/eubooks-icon.png",
    "eustudio": "eustudio-desktop/src/main/resources/eustudio-icon.png",
    "eucalendar": "eucalendar-desktop/src/main/resources/eucalendar-icon.png",
    "eureferences": "eureferences-desktop/src/main/resources/eureferences-icon.png",
}

def src(app):
    """The mark's vector file: an app's name (MARKS) or a path to any 108-unit Android vector."""
    return os.path.join(REPO, MARKS[app]) if app in MARKS else os.path.abspath(app)


ANDROID = "{http://schemas.android.com/apk/res/android}"
AAPT = "{http://schemas.android.com/aapt}"


# ── reading an Android vector ─────────────────────────────────────────────
def _a(el, k, d=None):
    return el.get(ANDROID + k, d)


def _group_matrix(g):
    """Android's group transform: about the pivot, scale then rotate, then translate."""
    px, py = float(_a(g, "pivotX", 0)), float(_a(g, "pivotY", 0))
    sx, sy = float(_a(g, "scaleX", 1)), float(_a(g, "scaleY", 1))
    rot = math.radians(float(_a(g, "rotation", 0)))
    tx, ty = float(_a(g, "translateX", 0)), float(_a(g, "translateY", 0))
    m = cairo.Matrix(1, 0, 0, 1, -px, -py)
    m = m.multiply(cairo.Matrix(sx, 0, 0, sy, 0, 0))
    m = m.multiply(cairo.Matrix(math.cos(rot), math.sin(rot), -math.sin(rot), math.cos(rot), 0, 0))
    m = m.multiply(cairo.Matrix(1, 0, 0, 1, tx + px, ty + py))
    return m


def _paint(p, kind):
    """('solid', rgb, alpha) | ('linear', (x0,y0,x1,y1), [(offset, rgb)], alpha) | None for fill/stroke."""
    alpha = float(_a(p, kind + "Alpha", "1"))
    for attr in p.findall(AAPT + "attr"):
        if attr.get("name") != "android:" + kind + "Color":
            continue
        g = attr.find("gradient")
        if g is None:
            continue
        stops = [(float(_a(it, "offset")), _a(it, "color")) for it in g.findall("item")]
        if not stops:
            stops = [(0.0, _a(g, "startColor"))]
            if _a(g, "centerColor"):
                stops.append((0.5, _a(g, "centerColor")))
            stops.append((1.0, _a(g, "endColor")))
        geo = tuple(float(_a(g, k)) for k in ("startX", "startY", "endX", "endY"))
        return ("linear", geo, stops, alpha)
    c = _a(p, kind + "Color")
    if c and not c.startswith("@"):
        h = c.lstrip("#")
        if len(h) == 8 and h[:2].lower() == "00":
            return None
        return ("solid", c, alpha)
    return None


STD_GROUP = "eu_standard"   # the group `phone --write` wraps a phone mark in (its size to the standard)


def load(xml_path, raw=False):
    """The vector as a flat list of paths: (matrix to 108 units, d, fill, stroke, stroke width,
    even-odd, cap, join). raw: the mark as drawn, without the eu_standard group's sizing."""
    root = ET.parse(xml_path).getroot()
    vw, vh = float(_a(root, "viewportWidth")), float(_a(root, "viewportHeight"))
    out = []

    def walk(el, m):
        for ch in el:
            if ch.tag == "group":
                walk(ch, m if raw and _a(ch, "name") == STD_GROUP else _group_matrix(ch).multiply(m))
            elif ch.tag == "path":
                out.append((m, _a(ch, "pathData"), _paint(ch, "fill"), _paint(ch, "stroke"),
                            float(_a(ch, "strokeWidth", "0")), _a(ch, "fillType") == "evenOdd",
                            _a(ch, "strokeLineCap", "butt"), _a(ch, "strokeLineJoin", "miter")))
    walk(root, cairo.Matrix(108 / vw, 0, 0, 108 / vh, 0, 0))
    return out


def _source(paint):
    if paint[0] == "solid":
        return cairo.SolidPattern(*B.hex_rgb(paint[1]), paint[2])
    _, (x0, y0, x1, y1), stops, alpha = paint
    g = cairo.LinearGradient(x0, y0, x1, y1)
    for off, col in stops:
        g.add_color_stop_rgba(off, *B.hex_rgb(col), alpha)
    return g


CAPS = {"butt": cairo.LINE_CAP_BUTT, "round": cairo.LINE_CAP_ROUND, "square": cairo.LINE_CAP_SQUARE}
JOINS = {"miter": cairo.LINE_JOIN_MITER, "round": cairo.LINE_JOIN_ROUND, "bevel": cairo.LINE_JOIN_BEVEL}


def draw(ctx, paths):
    """Draw the loaded vector in the context's current 108-unit space."""
    for m, d, fill, stroke, sw, eo, cap, join in paths:
        ctx.save()
        ctx.transform(m)
        ctx.new_path()
        B.path_data(ctx, d)
        if fill:
            ctx.set_fill_rule(cairo.FILL_RULE_EVEN_ODD if eo else cairo.FILL_RULE_WINDING)
            ctx.set_source(_source(fill))
            ctx.fill_preserve()
        if stroke and sw > 0:
            ctx.set_source(_source(stroke))
            ctx.set_line_width(sw)
            ctx.set_line_cap(CAPS.get(cap, cairo.LINE_CAP_BUTT))
            ctx.set_line_join(JOINS.get(join, cairo.LINE_JOIN_MITER))
            ctx.stroke_preserve()
        ctx.restore()


# ── the mark's size: what it covers, ground-coloured cut-outs excluded ───
_GEOM = {}


def mark_geom(app, raw=False):
    """The mark in the 108-unit space: ((x0, y0, x1, y1) box, convex hull area, reach = the farthest
    ink from the box's centre), of the pixels that are not the ground (rendered at 540 px)."""
    key = (src(app), raw)
    if key in _GEOM:
        return _GEOM[key]
    paths = load(src(app), raw)
    px = 540
    surf = cairo.ImageSurface(cairo.FORMAT_ARGB32, px, px)
    c = cairo.Context(surf)
    c.set_source_rgb(*B.hex_rgb(GROUND_HEX)); c.paint()
    c.scale(px / 108, px / 108)
    draw(c, paths)
    surf.flush()
    box, hull, reach = ink_geom(surf)
    k = 108 / px
    _GEOM[key] = (tuple(v * k for v in box), hull * k * k, reach * k)
    return _GEOM[key]


def mark_box(app, raw=False):
    return mark_geom(app, raw)[0]


def mark_span(app, raw=False):
    """The mark's visual size: the geometric mean of its box's sqrt(w * h) and its convex hull's
    sqrt(area). The box alone makes round and sparse marks read small (a disc fills π/4 of its box;
    Material's keylines give a circle 11 % more diameter than a square for the same weight); the
    hull alone over-corrects thin diagonal marks (a paper plane, a pin with its trail)."""
    (x0, y0, x1, y1), hull, _ = mark_geom(app, raw)
    return math.sqrt(math.sqrt((x1 - x0) * (y1 - y0)) * math.sqrt(hull))


def fit(app, raw=False):
    """(k, cx, cy): the mark is scaled by k about its box's centre (cx, cy), which goes to the
    tile's centre. In the phone's terms (the tile is the 72 units a launcher shows of the 108):
    span = MARK_SPAN of 72, unless that would take ink past the safe zone (REACH) or the box past
    BOX_MAX of the tile; then it is as large as those allow."""
    (x0, y0, x1, y1), _, reach = mark_geom(app, raw)
    k = min(MARK_SPAN * 72 / mark_span(app, raw), REACH * 72 / reach, BOX_MAX * 72 / max(x1 - x0, y1 - y0))
    return k, (x0 + x1) / 2, (y0 + y1) / 2


def placement(app):
    """(scale, cx, cy) to draw the 108-unit mark into a 108-unit desktop tile: the tile is the
    launcher's visible 72 units, so 108 / 72 times the phone's size."""
    k, cx, cy = fit(app)
    return k * 108 / 72 * TILE, cx, cy


def ink_geom(surf, thresh=40, ground=GROUND_HEX):
    """Box and convex-hull area (pixels) of the pixels visibly different from `ground`; a pixel
    on a clear ground counts when it is more than half opaque. ARGB32, premultiplied."""
    w, h, st = surf.get_width(), surf.get_height(), surf.get_stride()
    data = bytes(surf.get_data())
    g = tuple(int(ground[i:i + 2], 16) for i in (5, 3, 1))  # B, G, R
    ends = []
    for y in range(h):
        row = data[y * st:y * st + w * 4]
        lo = hi = -1
        for x in range(w):
            b, gg, r, a = row[4 * x], row[4 * x + 1], row[4 * x + 2], row[4 * x + 3]
            if a > 127 and abs(b - g[0]) + abs(gg - g[1]) + abs(r - g[2]) > thresh:
                if lo < 0: lo = x
                hi = x
        if lo >= 0:
            ends.append((y, lo, hi))
    if not ends:
        return (0, 0, 0, 0), 0.0, 0.0
    box = (min(e[1] for e in ends), ends[0][0], max(e[2] for e in ends) + 1, ends[-1][0] + 1)
    pts = sorted({(x, y) for y, lo, hi in ends for x in (lo, hi + 1)} | {(x, y + 1) for y, lo, hi in ends for x in (lo, hi + 1)})
    cx, cy = (box[0] + box[2]) / 2, (box[1] + box[3]) / 2
    reach = max(math.hypot(x - cx, y - cy) for x, y in pts)   # farthest ink from the box's centre
    return box, _hull_area(pts), reach


def _hull_area(pts):
    def cross(o, a, b):
        return (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0])
    lower, upper = [], []
    for p in pts:
        while len(lower) >= 2 and cross(lower[-2], lower[-1], p) <= 0: lower.pop()
        lower.append(p)
    for p in reversed(pts):
        while len(upper) >= 2 and cross(upper[-2], upper[-1], p) <= 0: upper.pop()
        upper.append(p)
    hull = lower[:-1] + upper[:-1]
    return abs(sum(hull[i][0] * hull[i - 1][1] - hull[i - 1][0] * hull[i][1] for i in range(len(hull)))) / 2


# ── drawing a tile ────────────────────────────────────────────────────────
def tile(app, px, ground=True, radius=RADIUS):
    """The app's desktop icon at px × px: the rounded dark tile, the mark on it to the standard.
    radius 0.5: the round icon older phones ask for."""
    surf = cairo.ImageSurface(cairo.FORMAT_ARGB32, px, px)
    c = cairo.Context(surf)
    side = px * TILE
    off = (px - side) / 2
    if ground:
        B.rounded_rect(c, off, off, side, side, side * radius)
        c.clip()
        c.set_source_rgb(*B.hex_rgb(GROUND_HEX)); c.paint()
    s, cx, cy = placement(app)
    c.translate(px / 2, px / 2)
    c.scale(px / 108 * s, px / 108 * s)
    c.translate(-cx, -cy)
    draw(c, load(src(app)))
    return surf


def _f(v):
    return f"{v:.4f}".rstrip("0").rstrip(".")


def _svg_paint(paint, ids, defs):
    if paint[0] == "solid":
        h = paint[1].lstrip("#")
        h = h[2:] if len(h) == 8 else h
        return f'#{h}', paint[2]
    _, (x0, y0, x1, y1), stops, alpha = paint
    gid = f"g{len(ids)}"; ids.append(gid)
    st = "".join(f'<stop offset="{_f(o)}" stop-color="#{c.lstrip("#")[-6:]}"/>' for o, c in stops)
    defs.append(f'<linearGradient id="{gid}" gradientUnits="userSpaceOnUse" x1="{_f(x0)}" y1="{_f(y0)}" x2="{_f(x1)}" y2="{_f(y1)}">{st}</linearGradient>')
    return f"url(#{gid})", alpha


def tile_svg(app):
    """The same icon as a scalable SVG (108 × 108 user units)."""
    s, cx, cy = placement(app)
    side = 108 * TILE
    off = (108 - side) / 2
    ids, defs, body = [], [], []
    for m, d, fill, stroke, sw, eo, cap, join in load(src(app)):
        attrs = []
        if fill:
            col, a = _svg_paint(fill, ids, defs)
            attrs.append(f'fill="{col}"')
            if a != 1: attrs.append(f'fill-opacity="{_f(a)}"')
            if eo: attrs.append('fill-rule="evenodd"')
        else:
            attrs.append('fill="none"')
        if stroke and sw > 0:
            col, a = _svg_paint(stroke, ids, defs)
            attrs.append(f'stroke="{col}" stroke-width="{_f(sw)}" stroke-linecap="{cap}" stroke-linejoin="{join}"')
            if a != 1: attrs.append(f'stroke-opacity="{_f(a)}"')
        mt = f'matrix({" ".join(_f(v) for v in tuple(m))})'
        body.append(f'<path transform="{mt}" d="{d}" {" ".join(attrs)}/>')
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="108" height="108" viewBox="0 0 108 108">'
            f'<defs>{"".join(defs)}</defs>'
            f'<rect x="{_f(off)}" y="{_f(off)}" width="{_f(side)}" height="{_f(side)}" rx="{_f(side * RADIUS)}" fill="{GROUND_HEX}"/>'
            f'<g transform="translate(54 54) scale({_f(s)}) translate({_f(-cx)} {_f(-cy)})">{"".join(body)}</g></svg>\n')


def write_sizes(app, out, name=None, sizes=SIZES, svg=True):
    name = name or app
    os.makedirs(out, exist_ok=True)
    for n in sizes:
        tile(app, n).write_to_png(os.path.join(out, f"{name}-{n}.png"))
    if svg:
        open(os.path.join(out, f"{name}.svg"), "w").write(tile_svg(app))


# ── the phone's launcher foreground, to the same standard ─────────────────
def phone_report(app):
    """How the phone vector as it stands compares with the standard (in its 72 visible units)."""
    (x0, y0, x1, y1), _, reach = mark_geom(app)
    k, cx, cy = fit(app)
    span = mark_span(app)
    return (f"{app:11s} span {span / 72 * 100:4.1f} % of the visible 72 (standard {k * span / 72 * 100:4.1f} %)  "
            f"box {(x1 - x0) / 72 * 100:3.0f} × {(y1 - y0) / 72 * 100:3.0f} %  centre {cx - 54:+5.1f},{cy - 54:+5.1f}  "
            f"reach {reach:4.1f}/33  → ×{k:.3f}")


def write_phone(app):
    """Wrap the app's phone vector in one group that sizes it to the standard (replacing an earlier
    one), so the launcher shows what the desktop tile shows. The drawing inside is untouched."""
    path = src(app)
    text = open(path, encoding="utf-8").read()
    text = re.sub(r'\n?<!-- eu_standard:[^>]*-->\n?<group android:name="eu_standard"[^>]*>\n?', "\n", text)
    if 'android:name="eu_standard"' in text:
        raise SystemExit(f"{path}: an eu_standard group this script did not write")
    text = re.sub(r"\n?</group>\n?<!-- /eu_standard -->", "", text)
    k, cx, cy = fit(app, raw=True)
    head = re.search(r"<vector\b[^>]*>", text)
    tail = text.rindex("</vector>")
    group = (f'\n<!-- eu_standard: the mark sized and centred to the family standard by scripts/family_icons.py '
             f'(docs/LAUNCHER_AND_ICONS.md §7); after changing the drawing, run: python3 scripts/family_icons.py phone, with write {app}. -->\n'
             f'<group android:name="eu_standard" android:pivotX="{_f(cx)}" android:pivotY="{_f(cy)}" '
             f'android:scaleX="{_f(k)}" android:scaleY="{_f(k)}" android:translateX="{_f(54 - cx)}" android:translateY="{_f(54 - cy)}">\n')
    body = text[head.end():tail].rstrip("\n")
    text = text[:head.end()] + group + body.lstrip("\n") + "\n</group>\n<!-- /eu_standard -->\n" + text[tail:]
    open(path, "w", encoding="utf-8").write(text)
    _GEOM.clear()
    return f"wrote {MARKS[app]}: ×{k:.3f} about ({cx:.1f}, {cy:.1f})"


def standard_square(xml_path, left, top, side):
    """A square given in the mark's own drawing units (as a layer's fixed box was measured, before
    the eu_standard group), mapped through that group: where the same ink sits now."""
    root = ET.parse(xml_path).getroot()
    g = next((e for e in root.iter("group") if _a(e, "name") == STD_GROUP), None)
    if g is None:
        return (left, top, side)
    k = float(_a(g, "scaleX", 1))
    x, y = _group_matrix(g).transform_point(left, top)
    return (round(x, 2), round(y, 2), round(side * k, 2))


DENSITIES = (("mdpi", 1), ("hdpi", 1.5), ("xhdpi", 2), ("xxhdpi", 3), ("xxxhdpi", 4))


def foreground(app, px):
    """The phone mark as a bitmap adaptive-icon foreground (all 108 units, clear ground), drawn
    from its vector as it stands (with its eu_standard group)."""
    surf = cairo.ImageSurface(cairo.FORMAT_ARGB32, px, px)
    c = cairo.Context(surf)
    c.scale(px / 108, px / 108)
    draw(c, load(src(app)))
    return surf


# eumeter's desktop home draws a family app's tile from exactly what the phone's eumeter draws (Jim, 2026-12-19: "same
# logos same grid same all that"): the adaptive icon's foreground alone, the middle 72 of its 108 units, no ground, at
# the phone's tile size (AndroidWidgets.iconOf, px 216). eutube has a phone mark of its own outside MARKS.
# One set for both: the computer reads it as resources, the phone as assets (its tiles for apps that are not on it).
TILE_MARKS_DIR = "ui-core/src/marks/family-marks"
# eukeyboard's is Q1, chosen by Jim 2026-12-22 (docs/marks/eukeyboard-candidates.png); a layer app like eutube.
TILE_EXTRA = {"eutube": "eutube/art/mark-T7.xml", "eukeyboard": "eukeyboard/art/mark-Q1.xml"}
TILE_PX = 216


def phone_tile(app, px=TILE_PX):
    surf = cairo.ImageSurface(cairo.FORMAT_ARGB32, px, px)
    c = cairo.Context(surf)
    c.scale(px / 72, px / 72)
    c.translate(-18, -18)
    draw(c, load(os.path.join(REPO, TILE_EXTRA[app]) if app in TILE_EXTRA else src(app)))
    return surf


def write_tiles():
    out = os.path.join(REPO, TILE_MARKS_DIR)
    os.makedirs(out, exist_ok=True)
    for app in list(MARKS) + list(TILE_EXTRA):
        phone_tile(app).write_to_png(os.path.join(out, f"{app}.png"))
        print("tile", app)


def _save(surf, path):
    if path.endswith(".webp"):
        import io
        from PIL import Image
        buf = io.BytesIO(); surf.write_to_png(buf); buf.seek(0)
        Image.open(buf).save(path, "WEBP", lossless=True)
    else:
        surf.write_to_png(path)


def write_mipmaps(app, res, fg=False, rnd=False, ext="png"):
    """An Android res folder's launcher bitmaps, drawn from the vector to the standard:
    ic_launcher (the tile, for phones older than adaptive icons), ic_launcher_round (the
    same, round) and, for an app whose adaptive foreground is a bitmap, ic_launcher_foreground."""
    out = []
    for d, k in DENSITIES:
        folder = os.path.join(res, f"mipmap-{d}"); os.makedirs(folder, exist_ok=True)
        jobs = [(f"ic_launcher.{ext}", tile(app, round(48 * k)))]
        if rnd:
            jobs.append((f"ic_launcher_round.{ext}", tile(app, round(48 * k), radius=0.5)))
        if fg:
            jobs.append((f"ic_launcher_foreground.{ext}", foreground(app, round(108 * k))))
        for name, surf in jobs:
            _save(surf, os.path.join(folder, name)); out.append(os.path.join(folder, name))
    return out


# ── measuring any icon file ───────────────────────────────────────────────
def measure(path):
    """Geometry of an icon PNG: tile box and corner, mark box/area/centre relative to the tile."""
    from PIL import Image
    im = Image.open(path).convert("RGBA")
    W, H = im.size
    px = im.load()
    gr = tuple(int(GROUND_HEX[i:i + 2], 16) for i in (1, 3, 5))
    opaque = [[px[x, y][3] > 127 for x in range(W)] for y in range(H)]
    # the ground: a tile if the pixels just inside the opaque box's edge-middles are ground-dark
    xs = [x for y in range(H) for x in range(W) if opaque[y][x]]
    ys = [y for y in range(H) for x in range(W) if opaque[y][x]]
    if not xs:
        return None
    bx0, bx1, by0, by1 = min(xs), max(xs) + 1, min(ys), max(ys) + 1

    def is_ground(p):
        return p[3] > 200 and sum(abs(p[i] - gr[i]) for i in range(3)) < 40
    probes = [px[bx0 + 1, (by0 + by1) // 2], px[bx1 - 2, (by0 + by1) // 2], px[(bx0 + bx1) // 2, by0 + 1], px[(bx0 + bx1) // 2, by1 - 2]]
    tiled = sum(is_ground(p) for p in probes) >= 3
    if tiled:
        tx0, ty0, tx1, ty1 = bx0, by0, bx1, by1
        # corner: along the diagonal from the top-left, the first opaque pixel at i → r = i / (1 - 1/√2)
        i = 0
        while i < (tx1 - tx0) // 2 and not opaque[ty0 + i][tx0 + i]:
            i += 1
        radius = i / (1 - 1 / math.sqrt(2)) / (tx1 - tx0)
        ink = lambda p: p[3] > 127 and sum(abs(p[k] - gr[k]) for k in range(3)) >= 40  # noqa: E731
    else:
        tx0, ty0, tx1, ty1 = 0, 0, W, H
        radius = None
        ink = lambda p: p[3] > 127 and sum(abs(p[k] - gr[k]) for k in range(3)) >= 40  # noqa: E731
    mx0, my0, mx1, my1, area = W, H, -1, -1, 0
    for y in range(ty0, ty1):
        for x in range(tx0, tx1):
            if ink(px[x, y]):
                area += 1
                mx0, mx1, my0, my1 = min(mx0, x), max(mx1, x), min(my0, y), max(my1, y)
    tw, th = tx1 - tx0, ty1 - ty0
    mw, mh = mx1 + 1 - mx0, my1 + 1 - my0
    return {
        "canvas": f"{W}x{H}",
        "ground": "tile" if tiled else "clear",
        "tile": (tw / W) if tiled else None,
        "radius": radius,
        "w": mw / tw, "h": mh / th, "span": math.sqrt(mw * mh) / tw,
        "area": area / (tw * th),
        "dx": ((mx0 + mx1 + 1) / 2 - (tx0 + tx1) / 2) / tw,
        "dy": ((my0 + my1 + 1) / 2 - (ty0 + ty1) / 2) / th,
    }


def fmt(r):
    if r is None:
        return "empty"
    pct = lambda v: "—" if v is None else f"{v * 100:.0f} %"  # noqa: E731
    return (f"{r['canvas']} | {r['ground']} | {pct(r['tile'])} | {pct(r['radius'])} | "
            f"{pct(r['w'])} × {pct(r['h'])} | {pct(r['span'])} | {pct(r['area'])} | "
            f"{r['dx'] * 100:+.1f}, {r['dy'] * 100:+.1f}")


# ── the comparison sheet ──────────────────────────────────────────────────
def phone_icon(app, n, raw):
    """The phone's launcher icon at n px under a round mask (the 72 visible units of 108).
    raw: the mark as it was drawn, before the eu_standard group."""
    surf = cairo.ImageSurface(cairo.FORMAT_ARGB32, n, n)
    c = cairo.Context(surf)
    c.arc(n / 2, n / 2, n / 2, 0, 2 * math.pi); c.clip()
    c.set_source_rgb(*B.hex_rgb(GROUND_HEX)); c.paint()
    c.translate(n / 2, n / 2); c.scale(n / 72, n / 72); c.translate(-54, -54)
    draw(c, load(src(app), raw))
    return surf


def sheet(out, before):
    """Desktop: before (files in `before`, named <app>.png) and after, at 48 and 128 px, on dark and
    light grounds. Phone: each launcher icon under a round mask, before and after, at 96 px."""
    apps = list(MARKS)
    col, label_w = 140, 170
    label_h, row_h = 26, 150
    W = label_w + col * len(apps)
    grounds = (("dark desktop", "#1E1E1E", "#E6E6E6"), ("light desktop", "#F2F2F2", "#222222"))
    rows = [(g, when, n) for g in grounds for when in ("before", "after") for n in (48, 128)]
    rows += [(("phone", "#3A3A3A", "#E6E6E6"), when, 96) for when in ("phone before", "phone after")]
    H = label_h + row_h * len(rows) + 40
    surf = cairo.ImageSurface(cairo.FORMAT_RGB24, W, H)
    c = cairo.Context(surf)
    c.set_source_rgb(1, 1, 1); c.paint()
    c.select_font_face("Sans", cairo.FONT_SLANT_NORMAL, cairo.FONT_WEIGHT_NORMAL)
    for ri, ((gname, ghex, thex), when, n) in enumerate(rows):
        y = label_h + ri * row_h
        c.set_source_rgb(*B.hex_rgb(ghex)); c.rectangle(0, y, W, row_h); c.fill()
        c.set_source_rgb(*B.hex_rgb(thex)); c.set_font_size(13)
        c.move_to(10, y + row_h / 2 - 8); c.show_text(f"{when}")
        c.move_to(10, y + row_h / 2 + 10); c.show_text(f"{n} px · {gname}")
        for ai, app in enumerate(apps):
            x = label_w + ai * col + (col - n) / 2
            yy = y + (row_h - n) / 2
            if when.startswith("phone"):
                img = phone_icon(app, n, raw=when == "phone before")
            elif app not in DESKTOP_PNGS and app not in ("eubrowser", "eumail", "euoffice"):
                continue   # no desktop app
            elif when == "after":
                img = tile(app, n)
            else:
                p = os.path.join(before, f"{app}.png")
                if not os.path.exists(p):
                    continue
                img = _scaled(p, n)
            c.set_source_surface(img, x, yy); c.paint()
    c.set_source_rgb(0.1, 0.1, 0.1); c.set_font_size(13)
    for ai, app in enumerate(apps):
        c.move_to(label_w + ai * col + col / 2 - 4 * len(app), 18); c.show_text(app)
    c.move_to(10, H - 14)
    c.show_text("eu family icons, 2026-11-23: desktop before = as installed on this computer; after = scripts/family_icons.py "
                f"(tile = the canvas, corner {RADIUS * 100:.0f} %, the mark's span {MARK_SPAN * 100:.0f} % of the tile, centred). "
                "Phone: the same standard (eumeter's 'before' drawn from its trace, which matches its old bitmap).")
    surf.write_to_png(out)


def _scaled(path, n):
    from PIL import Image
    im = Image.open(path).convert("RGBA").resize((n, n), Image.LANCZOS)
    surf = cairo.ImageSurface(cairo.FORMAT_ARGB32, n, n)
    st = surf.get_stride()
    buf = surf.get_data()
    p = im.load()
    for y in range(n):
        for x in range(n):
            r, g, b, a = p[x, y]
            i = y * st + 4 * x
            buf[i:i + 4] = bytes((b * a // 255, g * a // 255, r * a // 255, a))
    surf.mark_dirty()
    return surf


def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    s = sub.add_parser("lay"); s.add_argument("apps", nargs="*")
    sub.add_parser("tiles")
    s = sub.add_parser("sizes"); s.add_argument("app"); s.add_argument("out"); s.add_argument("--name")
    s.add_argument("--sizes", default=",".join(map(str, SIZES))); s.add_argument("--no-svg", action="store_true")
    s = sub.add_parser("measure"); s.add_argument("files", nargs="+")
    s = sub.add_parser("sheet"); s.add_argument("out"); s.add_argument("--before", required=True)
    s = sub.add_parser("phone"); s.add_argument("--write", default="", help="apps whose phone vector gets the eu_standard group")
    s = sub.add_parser("mipmaps"); s.add_argument("app"); s.add_argument("res")
    s.add_argument("--foreground", action="store_true", help="also mipmap-*/ic_launcher_foreground.png (a bitmap foreground)")
    s.add_argument("--round", action="store_true", help="also mipmap-*/ic_launcher_round.png")
    s.add_argument("--ext", default="png", choices=("png", "webp"))
    a = ap.parse_args()
    if a.cmd == "tiles":
        write_tiles()
    elif a.cmd == "lay":
        for app in a.apps or DESKTOP_PNGS:
            tile(app, 512).write_to_png(os.path.join(REPO, DESKTOP_PNGS[app]))
            print("laid", DESKTOP_PNGS[app])
    elif a.cmd == "sizes":
        write_sizes(a.app, a.out, a.name, tuple(int(v) for v in a.sizes.split(",")), not a.no_svg)
    elif a.cmd == "measure":
        for f in a.files:
            print(f"{f} | {fmt(measure(f))}")
    elif a.cmd == "sheet":
        sheet(a.out, a.before)
    elif a.cmd == "mipmaps":
        for f in write_mipmaps(a.app, a.res, a.foreground, a.round, a.ext):
            print("wrote", os.path.relpath(f, REPO))
    elif a.cmd == "phone":
        for app in MARKS:
            print(phone_report(app))
            if a.write and app in a.write.split(","):
                print("   ", write_phone(app))

if __name__ == "__main__":
    main()
