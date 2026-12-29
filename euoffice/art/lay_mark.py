"""Lays one mark everywhere euoffice shows it: E1..E8 from candidates.py, or one of the later rounds
(E13r and its neighbours, drawn by docs/marks/euoffice-candidates-3.py and never redrawn here).

    python3 euoffice/art/lay_mark.py E13r

writes (all inside euoffice/branding/, the folder Collabora's configure takes
as --with-app-branding, so nothing of upstream's is touched by it):
  android/drawable/eu_mark.xml         the phone launcher's foreground (vector)
  images/euoffice-mark.svg             the mark on its tile (About dialog, start screen)
  images/toolbar-bg-logo.svg           the same (upstream's Makefile requires this name)
  images/collabora-office-white.svg    the same, in place of Collabora's logo (ENGINE below)
  engine/intro*.png, engine/*.svg      the engine's start picture and logos (ENGINE below)
  desktop/hicolor/<n>x<n>/apps/euoffice.png and scalable/apps/euoffice.svg
                                       the desktop menu / window icon (desktop/build.sh installs them)
The mark is E13r (Jim, 2026-12-27; it was E3 from 2026-11-20): `python3 euoffice/art/lay_mark.py E13r`, a flat
paperclip leaning 45 degrees, launched up and to the right, three equal dots trailing behind it. A later round's mark
is also written as art/mark-<name>.xml and art/mark-<name>-512.png, as candidates.py writes E1..E8.

What draws euoffice's mark anywhere else takes it from android/drawable/eu_mark.xml through scripts/family_icons.py:
after laying, run `python3 scripts/family_icons.py tiles` (the tiles of eumeter's home, phone and computer) and
`store/icons.sh` (the store's icon).

The desktop icon's ground (Jim 2026-11-23: "some logos have black box behind some are
transparent behind, should be consistent"): the family's one way, settled that day, is the mark on
the rounded #0D0A08 tile (eight of eleven apps had it; eumeter and eusync were moved to it), and
that is what this lays. `python3 euoffice/art/lay_mark.py E3 bare` lays the mark alone on a clear
ground instead, should the family ever go the other way; only the desktop icons differ.
"""
import os, sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import candidates as K  # noqa: E402

BR = os.path.join(os.path.dirname(HERE), 'branding')

CHOSEN = {'E3': '2026-11-20', 'E13r': '2026-12-27'}     # Jim's picks, and the day of each
LATER = os.path.join(K.REPO, 'docs', 'marks', 'euoffice-candidates-3.py')


def mark(name):
    """(description, shapes, the script that draws it). E1..E8 are candidates.py's; a later name is drawn by its
    own sheet's script, with that script's geometry and fit and nothing of ours."""
    if name in K.MARKS:
        return K.MARKS[name] + ('euoffice/art/candidates.py',)
    import importlib.util
    spec = importlib.util.spec_from_file_location('euoffice_3', LATER)
    r3 = importlib.util.module_from_spec(spec); spec.loader.exec_module(r3)
    for k, desc, shapes, _dots, _kind in r3.S.build({name: r3.DESIGNS[name]} if name in r3.DESIGNS else {}):
        return desc, shapes, os.path.relpath(LATER, K.REPO)
    sys.exit(f'lay_mark.py: no mark named {name} (E1..E8, {", ".join(r3.DESIGNS)})')


def tile_svg(shapes, size=108):
    """The mark on the family ground, as a desktop tile (rounded, the middle 72 units shown as a launcher does)."""
    z = K.E.ZOOM
    inner = K.E.mark_svg(shapes, 'g')
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{size}" height="{size}" viewBox="0 0 108 108">'
            f'<rect width="108" height="108" rx="22" fill="{K.G}"/>'
            f'<g transform="translate(54 54) scale({z}) translate(-54 -54)">{inner}</g></svg>\n')


BARE_FILL = 0.88   # the mark's larger side, as a share of the icon, when it stands alone


def _bare_scale(shapes):
    """How much the 108-unit mark is enlarged about the centre so it fills BARE_FILL of the icon."""
    sys.path.insert(0, os.path.join(K.REPO, 'eumaps', 'art'))
    import cairo, build_icon
    c = cairo.Context(cairo.ImageSurface(cairo.FORMAT_ARGB32, 108, 108))
    reach = 1.0
    for sh in shapes:
        c.new_path(); build_icon.path_data(c, sh['d'])
        reach = max([reach] + [abs(v - 54.0) for v in c.path_extents()])
    return BARE_FILL * 54.0 / reach


def bare_svg(shapes, size=108):
    """The mark alone on a clear ground (not the family's way: see the top of this file)."""
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{size}" height="{size}" viewBox="0 0 108 108">'
            f'<g transform="translate(54 54) scale({K.f2(_bare_scale(shapes))}) translate(-54 -54)">'
            f'{K.E.mark_svg(shapes, "g")}</g></svg>\n')


def bare_png(shapes, px, path):
    """bare_svg as a PNG: eumail's tile_png without the ground, the mark enlarged."""
    sys.path.insert(0, os.path.join(K.REPO, 'eumaps', 'art'))
    import cairo
    surf = cairo.ImageSurface(cairo.FORMAT_ARGB32, px, px); c = cairo.Context(surf)
    _draw(c, shapes, px / 2, px / 2, px / 108 * _bare_scale(shapes))
    surf.write_to_png(path)


def banner_png(shapes, w, h, path):
    """The mark alone on the family ground, w x h: the engine's start picture (see ENGINE below)."""
    sys.path.insert(0, os.path.join(K.REPO, 'eumaps', 'art'))
    import cairo
    surf = cairo.ImageSurface(cairo.FORMAT_RGB24, w, h); c = cairo.Context(surf)
    c.set_source_rgb(0x0D / 255, 0x0A / 255, 0x08 / 255); c.paint()
    _draw(c, shapes, w / 2, h / 2, h * 0.7 / 108 * _bare_scale(shapes))
    surf.write_to_png(path)


def _draw(c, shapes, cx, cy, z):
    """The 108-unit mark, centred on (cx, cy), z pixels to the unit."""
    import cairo, build_icon
    c.translate(cx, cy); c.scale(z, z); c.translate(-54, -54)
    for sh in shapes:
        c.new_path(); build_icon.path_data(c, sh['d'])
        c.set_fill_rule(cairo.FILL_RULE_EVEN_ODD if sh.get('rule') == 'evenOdd' else cairo.FILL_RULE_WINDING)
        if sh['fill'] == 'grad':
            lg = cairo.LinearGradient(K.E.X0, 54, K.E.X1, 54)
            lg.add_color_stop_rgb(0, *(v / 255 for v in K.E.O)); lg.add_color_stop_rgb(1, *(v / 255 for v in K.E.A))
            c.set_source(lg)
        else:
            h = sh['fill'].lstrip('#'); c.set_source_rgb(*(int(h[i:i + 2], 16) / 255 for i in (0, 2, 4)))
        c.fill()


# Collabora Office's own logos that would otherwise ride in our packages (euoffice/CLAUDE.md,
# Trademarks; Jim 2026-11-23: "make sure all use proper eu logos everywhere"):
# - images/collabora-office-white.svg: the editor's start-screen header logo. branding.css already
#   shows euoffice's mark there; upstream's branding hook copies branding/images/*.svg over the
#   editor's images, so this file of the same name takes the place of Collabora's in both packages.
# - engine/: the engine's start picture and logos (engine/program/intro*.png, program/shell/*.svg),
#   never shown by the apps (no engine splash, no engine About) but carried in the desktop package;
#   desktop/build.sh puts these in their place (the phone's package carries none of them).
ENGINE_SVGS = ('about.svg', 'logo.svg', 'logo_inverted.svg', 'logo-sc.svg', 'logo-sc_inverted.svg')
ENGINE_PNGS = (('intro.png', 500, 200), ('intro-highres.png', 640, 256))


def main(name, ground='tile'):
    desc, shapes, script = mark(name)
    raw = K.mark_xml(desc, shapes).replace('euoffice/art/candidates.py', script)
    if name not in K.MARKS:
        open(os.path.join(HERE, f'mark-{name}.xml'), 'w').write(raw)
        K.E.tile_png(shapes, 512, os.path.join(HERE, f'mark-{name}-512.png'))
    xml = raw.replace('euoffice mark candidate: ', f'euoffice mark ({name}, chosen by Jim {CHOSEN.get(name, "never: a trial")}): ')
    open(os.path.join(BR, 'android', 'drawable', 'eu_mark.xml'), 'w').write(xml)
    # The family's one icon standard (scripts/family_icons.py; docs/LAUNCHER_AND_ICONS.md §7): the phone mark
    # gets its eu_standard group (its size and centre on the launcher), and every tile below is drawn from it.
    sys.path.insert(0, os.path.join(K.REPO, 'scripts'))
    import family_icons as F
    eu_mark = os.path.join(BR, 'android', 'drawable', 'eu_mark.xml')
    F.write_phone('euoffice')
    os.makedirs(os.path.join(BR, 'images'), exist_ok=True)
    svg = F.tile_svg(eu_mark) if ground == 'tile' else tile_svg(shapes)
    for f in ('euoffice-mark.svg', 'toolbar-bg-logo.svg', 'collabora-office-white.svg'):
        open(os.path.join(BR, 'images', f), 'w').write(svg)
    eng = os.path.join(BR, 'engine'); os.makedirs(eng, exist_ok=True)
    for f in ENGINE_SVGS:
        open(os.path.join(eng, f), 'w').write(svg)
    for f, w, h in ENGINE_PNGS:
        banner_png(shapes, w, h, os.path.join(eng, f))
    hic = os.path.join(BR, 'desktop', 'hicolor')
    os.makedirs(os.path.join(hic, 'scalable', 'apps'), exist_ok=True)
    open(os.path.join(hic, 'scalable', 'apps', 'euoffice.svg'), 'w').write(svg if ground == 'tile' else bare_svg(shapes))
    for px in (16, 24, 32, 48, 64, 128, 256, 512):
        d = os.path.join(hic, f'{px}x{px}', 'apps'); os.makedirs(d, exist_ok=True)
        if ground == 'tile': F.tile(eu_mark, px).write_to_png(os.path.join(d, 'euoffice.png'))
        else: bare_png(shapes, px, os.path.join(d, 'euoffice.png'))
    print(f'laid {name}: {desc} (desktop icon: {"on the dark tile" if ground == "tile" else "the mark alone, clear ground"})')


if __name__ == '__main__':
    if len(sys.argv) > 3 or (len(sys.argv) == 3 and sys.argv[2] not in ('bare', 'tile')): sys.exit(__doc__)
    main(sys.argv[1] if len(sys.argv) > 1 else 'E13r', sys.argv[2] if len(sys.argv) == 3 else 'tile')
