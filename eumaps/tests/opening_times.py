#!/usr/bin/env python3
"""HOW LONG UNTIL THE PERSON IS SEEN (T81): opens the real app as the Android app opens it (location allowed and on)
with the processor slowed as a phone's is, and times each step: the person's place on the screen, the map made,
its style there. Nothing leaves the machine: every host but 127.0.0.1 is unresolvable, and the map's style is a
stand-in answered from here after a wait ("never": no network at all).
usage: scripts/eu-run --light --mem 3G times -- python3 eumaps/tests/opening_times.py [--slow 6] [--shots DIR]
"""
import base64, importlib.util, json, os, shutil, subprocess, sys, tempfile, time, urllib.request
HERE = os.path.dirname(os.path.abspath(__file__)); ROOT = os.path.dirname(HERE)
arg = lambda n, d: sys.argv[sys.argv.index(n) + 1] if n in sys.argv else d
SLOW, SHOTS = float(arg('--slow', '6')), arg('--shots', '')
PORT, DBG = 8768, 9335
# the websocket client of cdp.py, without its command line
src = open(os.path.join(HERE, 'cdp.py')).read().split("pages = json.load")[0]
ws = {}; exec(compile(src, 'cdp.py', 'exec'), ws)

STUB = '''
Object.defineProperty(navigator, 'userAgent', { value: navigator.userAgent + ' eumaps-android/0' });
window.__seen = {};
const __place = %s;
const __json = () => JSON.stringify({ ...__place, at: Date.now() - __place.ageMs });
window.EumapsAndroid = { remember() {}, lastPlace: () => (__place ? __json() : '{}'), locateNow() { if (__place) setTimeout(() => window.__eumapsFix && window.__eumapsFix(JSON.parse(__json())), 30); } };
Object.defineProperty(navigator, 'geolocation', { value: { getCurrentPosition() {}, watchPosition: () => 1, clearWatch() {} } });
const __look = () => {
  const s = window.__seen, t = Math.round(performance.now()), E = window.__eumaps, m = E?.app?.map;
  if (s.person == null) {
    let on = !!document.querySelector('.me-first b')?.getBoundingClientRect().width;
    try { on = on || !!m?.queryRenderedFeatures({ layers: ['eumaps-me'] }).length; } catch {}
    if (on) s.person = t;
  }
  if (s.ready == null && E) s.ready = t;
  if (s.style == null && m?.getStyle?.()) s.style = t;
  requestAnimationFrame(__look);
};
requestAnimationFrame(__look);
'''

def style():
    return json.dumps({'version': 8, 'name': 'stand-in', 'sources': {}, 'layers': [{'id': 'bg', 'type': 'background', 'paint': {'background-color': '#1C1815'}}]})

class Tab:
    def __init__(self):
        for _ in range(60):
            try: pages = json.load(urllib.request.urlopen(f'http://127.0.0.1:{DBG}/json')); break
            except Exception: time.sleep(0.25)
        self.s = ws['connect'](next(p for p in pages if p['type'] == 'page')['webSocketDebuggerUrl']); self.n = 0; self.held = []; self.wait = 0
    def pump(self, until=None, upto=None):
        self.s.settimeout(0.02)
        while True:
            now = time.time()
            for h in [h for h in self.held if h[0] <= now]:
                self.held.remove(h); self.post('Fetch.fulfillRequest', requestId=h[1], responseCode=200, responseHeaders=[{'name': 'Access-Control-Allow-Origin', 'value': '*'}, {'name': 'Content-Type', 'value': 'application/json'}], body=base64.b64encode(style().encode()).decode())
            if upto and now > upto: return None
            try: self.s.setblocking(True); self.s.settimeout(0.02); first = self.s.recv(1, 2)
            except (TimeoutError, OSError): continue
            self.s.settimeout(20); m = json.loads(ws['recv'](self.s))
            if m.get('method') == 'Fetch.requestPaused':
                if self.wait is None: self.post('Fetch.failRequest', requestId=m['params']['requestId'], errorReason='InternetDisconnected')
                else: self.hits = getattr(self, 'hits', 0) + 1; print('   style asked for', file=sys.stderr); self.held.append((time.time() + self.wait, m['params']['requestId']))
            if until and m.get('id') == until: return m.get('result')
    def post(self, method, **p): self.n += 1; ws['send'](self.s, json.dumps({'id': self.n, 'method': method, 'params': p})); return self.n
    def do(self, method, **p): return self.pump(until=self.post(method, **p))
    def js(self, e): return self.do('Runtime.evaluate', expression=e, returnByValue=True)['result'].get('value')

def main():
    prof = tempfile.mkdtemp()
    srv = subprocess.Popen([sys.executable, os.path.join(HERE, 'serve.py'), str(PORT)])
    chrome = shutil.which('google-chrome') or shutil.which('chromium')
    br = subprocess.Popen([chrome, '--headless=new', f'--user-data-dir={prof}', '--enable-unsafe-swiftshader', '--no-sandbox', '--no-first-run', '--disable-extensions', '--disable-background-networking', '--disable-component-update', '--disable-sync', '--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1', '--window-size=412,915', f'--remote-debugging-port={DBG}', 'about:blank'], stderr=subprocess.DEVNULL)
    try:
        t = Tab(); t.do('Page.enable'); t.do('Runtime.enable'); t.do('Emulation.setCPUThrottlingRate', rate=SLOW)
        t.do('Fetch.enable', patterns=[{'urlPattern': '*tiles.openfreemap.org/styles/*'}])
        here = {'lat': 13.7563, 'lon': 100.5018, 'accuracy': 60, 'ageMs': 5 * 60000}
        print(f'processor slowed {SLOW:g} times; ms from the page being opened\n{"":46}person seen   style there   page ready')
        for name, wait, place in [('the map server answers after 0.3 s', .3, here), ('after 3 s', 3, here), ('no network at all', None, here), ('0.3 s, the phone knows no last place', .3, None)]:
            t.wait = wait; t.held = []
            sid = t.do('Page.addScriptToEvaluateOnNewDocument', source=STUB % json.dumps(place))['identifier']
            t.do('Page.navigate', url=f'http://127.0.0.1:{PORT}/web-offline/index.html?{time.time()}#v=-12.0464,-77.0428,15.2&start=cold&here=1')
            end, shot = time.time() + 25, False
            while time.time() < end:
                s = json.loads(t.js('JSON.stringify(window.__seen||{})') or '{}')
                if SHOTS and not shot and s.get('person') is not None:
                    shot = True; os.makedirs(SHOTS, exist_ok=True)
                    open(os.path.join(SHOTS, f'{name[:24].strip().replace(" ", "-")}.png'), 'wb').write(base64.b64decode(t.do('Page.captureScreenshot', format='png')['data']))
                if s.get('ready') and (s.get('style') or wait is None) and (s.get('person') is not None or not place): break
                t.pump(upto=time.time() + .1)
            f = lambda k: str(s.get(k, 'not')).rjust(11)
            print(f'  {name:44}{f("person")}   {f("style")}  {f("ready")}   ({getattr(t, "hits", 0)} style asks)', flush=True)
            t.do('Page.removeScriptToEvaluateOnNewDocument', identifier=sid)
    finally:
        br.terminate(); srv.terminate(); br.wait(10); srv.wait(10); shutil.rmtree(prof, ignore_errors=True)
main()
