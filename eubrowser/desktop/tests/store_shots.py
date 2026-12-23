#!/usr/bin/env python3
"""Pictures of eubrowser for the store's page (store/README.md): a COPY of the engine, a temporary profile and made-up
sites this script serves itself (every address goes to it; nothing reaches the network). Your eubrowser is never touched.

    python3 eubrowser/desktop/tests/store_shots.py <folder for the pictures>
"""
import http.server, json, os, shutil, subprocess, sys, tempfile, threading
from own_home import own_home, copy_engine
from urllib.parse import urlsplit
HERE = os.path.dirname(os.path.abspath(__file__)); LAYER = os.path.join(HERE, "..", "layer")
ART = """<p>The last ferry leaves at ten, and after that the harbour belongs to the people who work there at night. There are more of them than you would think.</p>
<p>Edda repairs the lamps along the breakwater. She has a list of forty-one, and she knows which ones fail in wet weather and which ones only pretend to.</p><h2>The lamps that pretend</h2>
<p>A lamp that flickers is not always broken. Sometimes the wind moves the cable, and by the time she has rowed over it burns as if nothing had happened. She writes it down anyway.</p>
<p>Further along, the bakery lights its oven at two. By four the smell has reached the quay, and the first boats turn their engines over without a word.</p><p>At six the first ferry comes in, and the night crew goes home on it.</p>"""
PAGE = """<!doctype html><html lang=en><meta charset=utf-8><title>%s</title><link rel=icon href="/icon.svg"><style>body{margin:0;background:#f6efe4;color:#2b231b;font:20px/1.65 Georgia,serif}header{padding:26px 8%%;border-bottom:1px solid #d9cbb5;font:600 18px system-ui}article{max-width:720px;margin:40px auto;padding:0 24px}h1{font-size:42px;line-height:1.15}.pic{height:300px;border-radius:10px;background:linear-gradient(#22384a,#c9805a 70%%,#1b2730 71%%)}@media(prefers-color-scheme:dark){body{background:#171411;color:#e6dccd}header{border-color:#3a3128}}</style>
<header>%s</header><article><h1>%s</h1><div class=pic></div>%s</article></html>"""
SITES = [("harbourpost", "Harbour Post", "#c9805a", "Who keeps the harbour lit at night"), ("tramline", "Tramline", "#5a8fb0", "Timetable"), ("seedbank", "Seed Bank", "#7fa05c", "What to sow in January"), ("choir", "Choir", "#a878b0", "Winter songs"),
         ("openatlas", "Open Atlas", "#4fa39a", "Maps"), ("breadbook", "Bread Book", "#d8a24a", "Rye, slowly"), ("nightradio", "Night Radio", "#7a78c8", "On air"), ("library", "Library", "#b0685a", "Your loans"), ("tidetable", "Tide Table", "#4d86c0", "Today"), ("makers", "Makers", "#9a9a5a", "A lamp from a jar")]
BY = {n: (t, c, h) for n, t, c, h in SITES}
class Web(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        u = urlsplit(self.path); name, colour, head = BY.get((u.hostname or "").split(".")[0], ("A page", "#888", "A page"))
        if u.path.endswith((".svg", ".ico")): kind, body = "image/svg+xml", f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64"><rect width="64" height="64" rx="14" fill="{colour}"/><text x="32" y="45" font-family="sans-serif" font-size="38" font-weight="700" fill="#fff" text-anchor="middle">{name[0]}</text></svg>'
        else: kind, body = "text/html; charset=utf-8", PAGE % (head, name, head, ART)
        b = body.encode(); self.send_response(200); self.send_header("Content-Type", kind); self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b)
    def do_CONNECT(self): self.send_error(502)
    def log_message(self, *a): pass

def main():
    if len(sys.argv) < 2: print(__doc__); sys.exit(2)
    to = os.path.abspath(sys.argv[1]); os.makedirs(to, exist_ok=True)
    web = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Web); threading.Thread(target=web.serve_forever, daemon=True).start(); port = web.server_address[1]
    work = tempfile.mkdtemp(prefix="eubrowser-shots-")
    try:
        engine = os.path.join(work, "firefox"); copy_engine(os.path.expanduser("~/.local/share/eubrowser/firefox"), engine)
        shutil.copy(os.path.join(LAYER, "autoconfig.js"), os.path.join(engine, "defaults", "pref", "autoconfig.js"))
        mod = os.path.join(engine, "eubrowser-newtab"); os.makedirs(mod, exist_ok=True)
        for n in os.listdir(os.path.join(LAYER, "newtab")): shutil.copy(os.path.join(LAYER, "newtab", n), mod)
        shutil.copy(os.path.join(HERE, "StoreShots.sys.mjs"), mod)
        open(os.path.join(engine, "eubrowser.cfg"), "w").write(open(os.path.join(LAYER, "eubrowser.cfg")).read() + '\ntry { var s = getenv("EUBROWSER_SHOTS"); if (s) ChromeUtils.importESModule("resource://eubrowser-newtab/StoreShots.sys.mjs").start(s); } catch (e) { Components.utils.reportError(e); }\n')
        profile = os.path.join(work, "profile"); os.makedirs(os.path.join(profile, "chrome"))
        for n in os.listdir(os.path.join(LAYER, "chrome")): shutil.copy(os.path.join(LAYER, "chrome", n), os.path.join(profile, "chrome"))
        for f, n in (("userChrome.css", "eubrowser-chrome.css"), ("userContent.css", "eubrowser-content.css")): open(os.path.join(profile, "chrome", f), "w").write(f'@import url("{n}");\n')
        prefs = {"browser.aboutwelcome.enabled": False, "trailhead.firstrun.didSeeAboutWelcome": True, "browser.startup.homepage_override.mstone": "ignore", "browser.startup.page": 0, "startup.homepage_welcome_url": "", "datareporting.policy.dataSubmissionPolicyBypassNotification": True,
            "termsofuse.bypassNotification": True, "browser.preonboarding.enabled": False, "app.update.disabledForTesting": True, "browser.shell.checkDefaultBrowser": False, "network.proxy.type": 1, "network.proxy.http": "127.0.0.1", "network.proxy.http_port": port, "network.proxy.ssl": "127.0.0.1", "network.proxy.ssl_port": 9, "network.proxy.no_proxies_on": "",
            "network.captive-portal-service.enabled": False, "network.connectivity-service.enabled": False, "services.settings.server": "data:,#remote-settings-dummy/v1", "browser.search.update": False, "extensions.update.enabled": False, "extensions.getAddons.cache.enabled": False, "browser.region.network.url": "", "browser.region.update.enabled": False,
            "browser.safebrowsing.malware.enabled": False, "browser.safebrowsing.phishing.enabled": False, "browser.safebrowsing.downloads.remote.enabled": False, "dom.security.https_first": False, "dom.security.https_first_schemeless": False, "browser.fixup.domainsuffixwhitelist.invalid": True, "layout.css.prefers-color-scheme.content-override": 0, "ui.systemUsesDarkTheme": 1, "toolkit.legacyUserProfileCustomizations.stylesheets": True}
        open(os.path.join(profile, "user.js"), "w").write("".join(f"user_pref({json.dumps(k)}, {json.dumps(v)});\n" for k, v in prefs.items()))
        env = dict(os.environ, EUBROWSER_SHOTS=to, MOZ_HEADLESS="1", MOZ_HEADLESS_WIDTH="1680", MOZ_HEADLESS_HEIGHT="1050", EUBROWSER_SITES=json.dumps([[f"http://{n}.invalid/", t] for n, t, _, _ in SITES])); env.pop("EUBROWSER_LAUNCHER", None); own_home(env, work)
        p = subprocess.run([os.path.join(engine, "firefox"), "--headless", "--no-remote", "--profile", profile], env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=150)
        done = os.path.join(to, "done.json"); print(open(done).read() if os.path.exists(done) else p.stdout.decode(errors="replace")[-3000:]); os.path.exists(done) and os.remove(done)
    finally: shutil.rmtree(work, ignore_errors=True)
if __name__ == "__main__": main()
