import sys, os
repo, out_dir = sys.argv[1], sys.argv[2]
sys.path.insert(0, os.path.join(repo, "eumaps", "art"))
import cairo, build_icon as B
sibs = B.sibling_sources(repo) + [("eumaps", os.path.join(repo, "eumaps", "art", "ic_launcher_foreground.xml"))]
keys = sys.argv[3] if len(sys.argv) > 3 else "A,B,C,D"
cands = [(k, os.path.join(out_dir, f"mark-{k}.xml")) for k in keys.split(",")]
tile, gap, pad, lab = 220, 34, 40, 34
small = 96
cols = max(len(sibs), len(cands))
W = pad * 2 + cols * tile + (cols - 1) * gap
H = pad * 2 + 2 * (tile + lab) + small + gap * 2 + lab
surf = cairo.ImageSurface(cairo.FORMAT_ARGB32, W, H)
c = cairo.Context(surf)
c.set_source_rgb(*B.hex_rgb("#1C1815")); c.paint()
def label(x, y, t):
    c.set_source_rgb(0.85, 0.80, 0.74); c.select_font_face("Sans"); c.set_font_size(22)
    e = c.text_extents(t); c.move_to(x + tile / 2 - e.width / 2, y); c.show_text(t)
y = pad
for i, (n, s) in enumerate(sibs):
    x = pad + i * (tile + gap); B.draw_tile(c, x, y, tile, source=s); label(x, y + tile + 26, n)
y += tile + lab + gap
for i, (n, s) in enumerate(cands):
    x = pad + i * (tile + gap); B.draw_tile(c, x, y, tile, source=s); label(x, y + tile + 26, n)
y += tile + lab + gap // 2
# launcher-size row: each candidate beside euhome and eusync, small
for i, (n, s) in enumerate(cands):
    x = pad + i * (tile + gap)
    B.draw_tile(c, x, y, small // 1, source=sibs[2][1])
    B.draw_tile(c, x + small + 14, y, small, source=s)
surf.write_to_png(os.path.join(out_dir, sys.argv[4] if len(sys.argv) > 4 else "family-sheet.png"))
