"""Makes raised-figures.pdf by Pango (python3 raised.py <out.pdf>): notes whose numbers are the font's own raised figures, as
most presses set them. The file writes them as plain figures; only their drawing says that they are small and high.
Every sentence is made up."""
import sys, ctypes, cairo, gi
gi.require_version('Pango', '1.0'); gi.require_version('PangoCairo', '1.0')
from gi.repository import Pango, PangoCairo
lib = ctypes.CDLL('libpangocairo-1.0.so.0')
lib.pango_cairo_show_layout_line.argtypes = [ctypes.c_void_p] * 2; lib.pango_cairo_show_layout_line.restype = None
cx = PangoCairo.FontMap.get_default().create_context(); PangoCairo.context_set_resolution(cx, 72)
sf = cairo.PDFSurface(sys.argv[1], 420, 600); sf.set_metadata(cairo.PDFMetadata.TITLE, 'Notes of the Harbour'); sf.set_metadata(cairo.PDFMetadata.AUTHOR, 'Ada Example')
cr = cairo.Context(sf); ptr = ctypes.c_void_p.from_address(id(cr) + 16).value
words = "the ferry left before the morning bell and nobody on the quay looked up because rain had started again over the lower town where a baker carried his boards inside and a clerk with a torn umbrella counted the steps to the office".split()
def prose(k, n): return ' '.join(words[(k * 7 + i * (1 + k % 3)) % len(words)] for i in range(n)).capitalize() + f' by way {k}.'
def up(n): return f'<span font_features="sups">{n}</span>'
keep = []
def put(t, x, y, w, size, indent=0):
    l = Pango.Layout.new(cx); l.set_font_description(Pango.FontDescription(f'Linux Libertine O {size}')); l.set_width(int(w * 1024)); l.set_justify(True); l.set_indent(int(indent * 1024)); l.set_markup(t, -1); keep.append(l)
    for i in range(l.get_line_count()):
        cr.move_to(x + (indent if i == 0 else 0), y); lib.pango_cairo_show_layout_line(ptr, hash(l.get_line_readonly(i))); y += size * 1.3
    return y
n = 0
for page in range(6):
    x = 50 if page % 2 else 70; y = 80
    for p in range(3):
        n += 1; a = prose(n, 30)[:-1]
        y = put(f'{a} in 18{n + 10},{up(n)} and {prose(n + 40, 30).lower()}', x, y, 300, 11, 14 if p else 0)
    cr.set_line_width(.5); cr.move_to(x, 515); cr.line_to(x + 50, 515); cr.stroke()
    put(f'{up(n - 2)} Said by the keeper of lamp {n - 2}, who had counted all of them twice before the winter and once after it.', x, 528, 300, 8.5)
    # two short notes on one line
    put(f'{up(n - 1)} Lamp {n - 1}.', x, 554, 140, 8.5); put(f'{up(n)} The second book, p. {n}.', x + 90, 554, 200, 8.5)
    cr.show_page()
sf.finish()
