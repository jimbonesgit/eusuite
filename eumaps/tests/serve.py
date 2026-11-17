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
        # /web-offline/ is web/ for a machine with no network: the page names the MapLibre
        # bundled for the Android build (the same bytes its integrity hashes check) instead
        # of unpkg, and there is NO food layer (tests bring their own fixture).
        if p.startswith('/web-offline/vendor/'):
            return os.path.join(ROOT, 'android', 'vendor-assets', 'vendor', *p[len('/web-offline/vendor/'):].split('/'))
        if p.startswith('/web-offline/food/'):  # EUMAPS_OFFLINE_FOOD=1: the baked layer, for looking at the app with real places
            return os.path.join(ROOT, 'bake', 'out', 'food', *p[len('/web-offline/food/'):].split('/')) if os.environ.get('EUMAPS_OFFLINE_FOOD') else os.path.join(ROOT, 'no-such-dir')
        if p.startswith('/web-offline/'):
            return os.path.join(ROOT, 'web', *p[len('/web-offline/'):].split('/'))
        return super().translate_path(path)
    def do_GET(self):
        p = self.path.split('?', 1)[0].split('#', 1)[0]
        if p in ('/web-offline/', '/web-offline/index.html'):
            body = open(os.path.join(ROOT, 'web', 'index.html'), encoding='utf-8').read().replace('https://unpkg.com/', 'vendor/').encode()
            self.send_response(200); self.send_header('Content-Type', 'text/html; charset=utf-8'); self.send_header('Content-Length', str(len(body))); self.end_headers(); self.wfile.write(body)
            return
        super().do_GET()
    def log_message(self, *a): pass
    def end_headers(self):
        self.send_header('Cache-Control', 'no-store'); super().end_headers()
os.chdir(ROOT)
http.server.ThreadingHTTPServer(('127.0.0.1', int(sys.argv[1]) if len(sys.argv) > 1 else 8770), H).serve_forever()
