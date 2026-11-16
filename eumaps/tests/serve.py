#!/usr/bin/env python3
"""Static server for tests: serves eumaps/ and maps /web/food/ to bake/out/food/, so the
web app finds the baked food layer at ./food/ exactly as the Android build does.
usage: tests/serve.py [port]"""
import http.server, os, sys
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
class H(http.server.SimpleHTTPRequestHandler):
    def translate_path(self, path):
        p = path.split('?', 1)[0].split('#', 1)[0]
        if p.startswith('/web/food/'):
            return os.path.join(ROOT, 'bake', 'out', 'food', *p[len('/web/food/'):].split('/'))
        return super().translate_path(path)
    def log_message(self, *a): pass
    def end_headers(self):
        self.send_header('Cache-Control', 'no-store'); super().end_headers()
os.chdir(ROOT)
http.server.ThreadingHTTPServer(('127.0.0.1', int(sys.argv[1]) if len(sys.argv) > 1 else 8770), H).serve_forever()
