# lintjs.py: the laid text of every .js file layer_mouse touches (whole edit list), through the tree's eslint
import sys, subprocess, os
sys.path.insert(0, os.path.expanduser('~/Documents/GitHub/measure/euoffice'))
sys.argv = ['x']
import layer, layer_mouse
src = os.path.expanduser('~/Documents/GitHub/euoffice-collabora/src')
class Dry(layer.Tree):
    def write(self, rel, text): self.out[rel] = text
t = Dry(src); t.out = {}; t.extra = layer_mouse.EDITS
import importlib.util
spec = importlib.util.spec_from_file_location('apply', os.path.expanduser('~/Documents/GitHub/measure/euoffice/desktop/apply.py'))
ap = importlib.util.module_from_spec(spec); spec.loader.exec_module(ap)
real = layer.Tree
layer.Tree = lambda s: t
try: ap.main(src)
finally: layer.Tree = real
bad = 0
for rel, text in t.out.items():
    if rel not in layer_mouse.EDITS or not rel.startswith('browser/src') or not (rel.endswith('.js') or rel.endswith('.ts')): continue
    r = subprocess.run(['npx', 'eslint', '--stdin', '--stdin-filename', rel[len('browser/'):]], input=text.encode(), cwd=os.path.join(src, 'browser'), capture_output=True)
    print(rel, 'OK' if r.returncode == 0 else 'FAIL'); bad |= r.returncode != 0
    if r.returncode: print(r.stdout.decode()[-1500:], r.stderr.decode()[-500:])
sys.exit(bad)
