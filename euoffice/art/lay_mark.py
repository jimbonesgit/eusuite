"""Lays one mark (E1..E8 from candidates.py) everywhere euoffice shows it.

    python3 euoffice/art/lay_mark.py E1

writes (all inside euoffice/branding/, the folder Collabora's configure takes
as --with-app-branding, so nothing of upstream's is touched by it):
  android/drawable/eu_mark.xml         the phone launcher's foreground (vector)
  images/euoffice-mark.svg             the mark on its tile (About dialog, start screen)
  images/toolbar-bg-logo.svg           the same (upstream's Makefile requires this name)
  desktop/hicolor/<n>x<n>/apps/euoffice.png and scalable/apps/euoffice.svg
                                       the desktop menu / window icon (desktop/build.sh installs them)
Today's placeholder is E1 (set-up round 2026-11-20); Jim picks the real one.
"""
import os, sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import candidates as K  # noqa: E402

BR = os.path.join(os.path.dirname(HERE), 'branding')


def tile_svg(shapes, size=108):
    """The mark on the family ground, as a desktop tile (rounded, the middle 72 units shown as a launcher does)."""
    z = K.E.ZOOM
    inner = K.E.mark_svg(shapes, 'g')
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{size}" height="{size}" viewBox="0 0 108 108">'
            f'<rect width="108" height="108" rx="22" fill="{K.G}"/>'
            f'<g transform="translate(54 54) scale({z}) translate(-54 -54)">{inner}</g></svg>\n')


def main(name):
    desc, shapes = K.MARKS[name]
    xml = K.mark_xml(desc, shapes).replace('euoffice mark candidate: ', f'euoffice mark ({name}; placeholder until Jim picks): ')
    open(os.path.join(BR, 'android', 'drawable', 'eu_mark.xml'), 'w').write(xml)
    os.makedirs(os.path.join(BR, 'images'), exist_ok=True)
    svg = tile_svg(shapes)
    for f in ('euoffice-mark.svg', 'toolbar-bg-logo.svg'):
        open(os.path.join(BR, 'images', f), 'w').write(svg)
    hic = os.path.join(BR, 'desktop', 'hicolor')
    os.makedirs(os.path.join(hic, 'scalable', 'apps'), exist_ok=True)
    open(os.path.join(hic, 'scalable', 'apps', 'euoffice.svg'), 'w').write(svg)
    for px in (16, 24, 32, 48, 64, 128, 256, 512):
        d = os.path.join(hic, f'{px}x{px}', 'apps'); os.makedirs(d, exist_ok=True)
        K.E.tile_png(shapes, px, os.path.join(d, 'euoffice.png'))
    print(f'laid {name}: {desc}')


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else 'E1')
