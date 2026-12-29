#!/usr/bin/env python3
"""eubrowser's "Find an archived version", in a real (headless) Firefox, against a stand-in.

Lays the layer onto a COPY of the installed engine with a temporary profile (your eubrowser install and profile
are never touched), serves a made-up page and a made-up "archive" from 127.0.0.1, and presses the button in the
app menu: the new tab is given <archive>/web/2/<the page's address>, beside the page; nothing was asked of the
archive before the press; on a page that is not a web page the button is greyed and a press opens nothing.

    python3 eubrowser/desktop/tests/archive_test.py [--engine DIR] [--keep]

web.archive.org is never contacted: the module takes the stand-in in its place (testOrigin, 127.0.0.1 only), and
whatever else the browser asks for goes to a proxy that is not there (own_home.no_way_out).
"""
import argparse, json, os, shutil, sys, tempfile, threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from own_home import start_engine, copy_engine, still_laid

HERE = os.path.dirname(os.path.abspath(__file__))
LAYER = os.path.join(HERE, "..", "layer")
SEEN = []

class StandIn(BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def do_GET(self):
        if self.path == "/seen": body, kind = json.dumps(SEEN).encode(), "application/json"
        else:
            SEEN.append(self.path)
            if self.path.startswith("/web/"): body = b"<!doctype html><title>made-up archive</title><p>the newest copy, made up</p>"
            elif self.path.startswith("/page.html"): body = b"<!doctype html><title>a made-up page</title><p>hello</p>"
            else: self.send_response(404); self.end_headers(); return
            kind = "text/html; charset=utf-8"
        self.send_response(200); self.send_header("Content-Type", kind); self.send_header("Content-Length", str(len(body)))
        self.send_header("Access-Control-Allow-Origin", "*"); self.end_headers(); self.wfile.write(body)

def run(engine, work, stand_in):
    profile = os.path.join(work, "profile"); os.makedirs(profile)
    with open(os.path.join(profile, "user.js"), "w") as f:
        for k, v in [("browser.aboutwelcome.enabled", "false"), ("browser.startup.upgradeDialog.enabled", "false"),
                     ("trailhead.firstrun.didSeeAboutWelcome", "true"), ("browser.startup.homepage_override.mstone", '"ignore"'),
                     ("startup.homepage_welcome_url", '""'), ("browser.startup.page", "0"),
                     ("browser.newtabpage.activity-stream.asrouter.providers.onboarding", '""'),
                     ("browser.newtabpage.activity-stream.asrouter.providers.message-groups", '""'),
                     ("messaging-system.rsexperimentloader.enabled", "false"),
                     ("app.update.disabledForTesting", "true"), ("browser.shell.checkDefaultBrowser", "false"),
                     ("browser.search.update", "false"), ("extensions.update.enabled", "false"), ("extensions.getAddons.cache.enabled", "false"),
                     ("network.captive-portal-service.enabled", "false"), ("network.connectivity-service.enabled", "false"),
                     ("browser.safebrowsing.malware.enabled", "false"), ("browser.safebrowsing.phishing.enabled", "false"),
                     ("browser.safebrowsing.downloads.remote.enabled", "false"), ("services.settings.server", '"data:,#remote-settings-dummy/v1"'),
                     ("browser.region.network.url", '""'), ("browser.region.update.enabled", "false"),
                     ("network.dns.disablePrefetch", "true"), ("network.prefetch-next", "false"), ("network.http.speculative-parallel-limit", "0"),
                     ("browser.urlbar.speculativeConnect.enabled", "false"), ("browser.places.speculativeConnect.enabled", "false"),
                     ("devtools.console.stdout.chrome", "true"), ("devtools.console.stdout.content", "true")]:
            f.write('user_pref("%s", %s);\n' % (k, v))
    result = os.path.join(work, "result.json")
    # the layer's menu module starts only when eubrowser's launcher started the browser: any file that exists stands in
    env = dict(os.environ, EUBROWSER_ARCHIVE_SELFTEST=result, EUBROWSER_ARCHIVE_STANDIN=stand_in, EUBROWSER_LAUNCHER=os.path.abspath(__file__),
               LANG="en_US.UTF-8", LANGUAGE="en_US")
    p = start_engine(engine, profile, env, work, timeout=300)
    if os.environ.get("EUBROWSER_TEST_LOG"):
        print("\n".join(l for l in p.stdout.decode(errors="replace").splitlines() if "archive" in l.lower() or "Error" in l)[-6000:])
    if not os.path.exists(result):
        print(p.stdout.decode(errors="replace")[-4000:]); raise SystemExit("no result: Firefox output above")
    return json.load(open(result))

def lay(engine):
    shutil.copy(os.path.join(LAYER, "autoconfig.js"), os.path.join(engine, "defaults", "pref", "autoconfig.js"))
    mod = os.path.join(engine, "eubrowser-menu"); shutil.rmtree(mod, ignore_errors=True); os.makedirs(mod)
    for n in os.listdir(os.path.join(LAYER, "menu")): shutil.copy(os.path.join(LAYER, "menu", n), mod)
    shutil.copy(os.path.join(HERE, "ArchiveSelfTest.sys.mjs"), mod)
    cfg = open(os.path.join(LAYER, "eubrowser.cfg")).read() + """
// TEST ONLY (archive_test.py, on a copy of the engine).
(function () {
  try {
    var r = getenv("EUBROWSER_ARCHIVE_SELFTEST");
    if (r) ChromeUtils.importESModule("resource://eubrowser-menu/ArchiveSelfTest.sys.mjs").start(r);
  } catch (e) { Components.utils.reportError(e); }
})();
"""
    open(os.path.join(engine, "eubrowser.cfg"), "w").write(cfg)

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--engine", default=os.path.expanduser("~/.local/share/eubrowser/firefox"))
    ap.add_argument("--keep", action="store_true")
    a = ap.parse_args()
    # on the disk, not in /tmp (memory on this machine): the copy of the engine is a third of a gigabyte
    base = os.path.expanduser("~/.cache/eubrowser-tests"); os.makedirs(base, exist_ok=True)
    work = tempfile.mkdtemp(prefix="archive-", dir=base)
    failures = []
    def check(ok, what):
        print(("  ok   " if ok else "  FAIL ") + what)
        if not ok: failures.append(what)
    server = ThreadingHTTPServer(("127.0.0.1", 0), StandIn)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    stand_in = "http://127.0.0.1:%d" % server.server_address[1]
    try:
        engine = os.path.join(work, "firefox")
        copy_engine(a.engine, engine)
        lay(engine)
        r = run(engine, work, stand_in)
        still_laid(engine, "eubrowser-menu", ["EubrowserArchive.sys.mjs"])
        if "error" in r: print(r["error"]); raise SystemExit(1)
        rule = r["rule"]
        W = "https://web.archive.org/web/2/"
        print("the rule:")
        check(rule["https"] == W + "https://example.org/a/b?c=d&e=f#g", "an https page: the Wayback Machine's newest copy of that very address (%s)" % rule["https"])
        check(rule["http"] == W + "http://example.org/", "an http page too (%s)" % rule["http"])
        check(rule["secret"] == W + "https://example.org/x", "a name and password written in the address are not sent along (%s)" % rule["secret"])
        for k in ("about", "file", "data", "js", "empty", "none", "ext", "viewSource"):
            check(rule[k] is None, "not a web page, no address: %s" % k)
        check(r["standInOnly"] is True, "the host can be swapped only for a stand-in on 127.0.0.1")
        print("in the app menu, on a web page:")
        w = r["web"]
        check(w.get("there") and w.get("label") == "Find an archived version" and w.get("shown"), "the button is there and drawn (%s)" % w)
        check(w.get("under") == "appMenu-translate-button", "right under Translate page (%s)" % w.get("under"))
        check(w.get("off") is False, "and can be pressed")
        check(r["askedBeforePress"] == [], "nothing was asked of the archive before the press, the menu opened or not (%s)" % r["askedBeforePress"])
        check(r["opened"] == r["wanted"], "the press gives a new tab the newest copy's address (%s)" % r["opened"])
        check(r["beside"] is True and r["title"] == "made-up archive", "beside the page, in front, loaded (%s)" % r["title"])
        check(r["askedAfterPress"] == ["/web/2/" + stand_in + "/page.html?word=made-up&n=1"], "the archive was asked once, for that page (%s)" % r["askedAfterPress"])
        print("on a page that is not a web page:")
        n = r["notWeb"]
        check(n.get("there") and n.get("off") is True, "the button is greyed (%s)" % n)
        check(n.get("tip") == "Only web pages have archived copies.", "and says why (%s)" % n.get("tip"))
        check(r["notWebOpened"] == 0, "a press opens nothing")
        t = r["tools"]
        check(t["there"] and t["label"] == "Find an archived version" and t["offOnAbout"] is True and t["offOnWeb"] is False, "the Tools menu's item follows the same rule (%s)" % t)
        check(r["askedAtEnd"] == r["askedAfterPress"], "and nothing more was asked of the archive by the end")
        print("PASS" if not failures else "FAILED: %d" % len(failures))
        sys.exit(1 if failures else 0)
    finally:
        server.shutdown()
        if not a.keep: shutil.rmtree(work, ignore_errors=True)
        else: print("kept:", work)

if __name__ == "__main__":
    main()
