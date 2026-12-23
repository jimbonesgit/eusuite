#!/usr/bin/env python3
"""A site translated once stays translated, in a real (headless) eubrowser.

A COPY of the installed engine, a temporary profile, pages from a server on this computer under made-up names.
The translating itself is stood in for (its engine would have to be fetched): what is checked is WHICH pages the
browser is asked to translate, and from and to what. Run twice: Firefox alone (the control: only the page the person
translated) and with the layer.

    scripts/eu-run translate-test -- python3 eubrowser/desktop/tests/translate_site_test.py [--engine DIR]

Nothing is fetched from anywhere: the languages the translator knows are a made-up list handed to it
(TranslateModelsStandIn.sys.mjs: Firefox would ask Mozilla for them), and whatever else the browser asks for goes
to a proxy that is not there (own_home.no_way_out). Until 2026-12-23 neither was so: the browser asked Mozilla for
the languages and for an engine update, and an update staged during the control run makes the run with the layer
start as a copy of the control (own_home.still_laid says so now, should it ever happen again).
"""
import argparse, http.server, json, os, shutil, subprocess, sys, tempfile, threading
from own_home import own_home, copy_engine, no_way_out, still_laid

HERE = os.path.dirname(os.path.abspath(__file__))
LAYER = os.path.join(HERE, "..", "layer")
NAMES = ["www.gasthof.example", "zimmer.gasthof.example", "nachbar.example", "voisin.example", "english.example", "wrong.example"]

DE = "Der schnelle braune Fuchs springt über den faulen Hund. Diese Seite ist in ganzen deutschen Sätzen geschrieben, damit man ihre Sprache erkennen kann. " * 8
EN = "The quick brown fox jumps over the lazy dog. This page is written in plain English, in whole sentences, so that its language can be told. " * 8
FR = "Le renard brun saute par-dessus le chien paresseux. Cette page est écrite en français, avec des phrases entières, pour que sa langue soit reconnue. " * 8

def page(path):
    if path.startswith("/de"): return "de", DE
    if path.startswith("/fr"): return "fr", FR
    if path.startswith("/en"): return "en", EN
    if path.startswith("/wrong"): return "en", "123 456"   # says English, and has no words to tell by
    return None, "123 456 789"                             # nothing to tell by

class H(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        lang, words = page(self.path)
        port = self.server.server_address[1]
        links = "".join('<p><a id="l%d" href="http://%s:%d%s"%s>.</a></p>' % (i, host, port, p, extra) for i, (host, p, extra) in enumerate([
            ("www.gasthof.example", "/de2", ""), ("nachbar.example", "/de", ""), ("voisin.example", "/fr", ""),
            ("nachbar.example", "/de-hidden", ' rel="noreferrer" target="_blank"')]))
        body = ("<!doctype html><html%s><meta charset=utf-8><title>%s</title><p>%s</p>%s</html>" % (' lang="%s"' % lang if lang else "", self.path, words, links)).encode()
        self.send_response(200); self.send_header("Content-Type", "text/html; charset=utf-8"); self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)
    def log_message(self, *a): pass

def run(engine, work, name, port):
    profile = os.path.join(work, "profile-%s" % name); os.makedirs(profile)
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
                     ("intl.accept_languages", '"en-US, en"'),
                     ("network.dns.localDomains", '"%s"' % ",".join(NAMES)), ("dom.security.https_first", "false"), ("dom.security.https_first_schemeless", "false"),
                     ("devtools.console.stdout.chrome", "true"), ("devtools.console.stdout.content", "true")] + no_way_out(NAMES):
            f.write('user_pref("%s", %s);\n' % (k, v))
    result = os.path.join(work, "result-%s.json" % name)
    env = dict(os.environ, EUBROWSER_TRANSLATE_SITE_SELFTEST=result, EUBROWSER_TEST_PORT=str(port), MOZ_HEADLESS="1",
               EUBROWSER_LAUNCHER=os.path.abspath(__file__), LANG="en_US.UTF-8", LANGUAGE="en_US")
    own_home(env, work)
    p = subprocess.run([os.path.join(engine, "firefox"), "--headless", "--no-remote", "--profile", profile],
                       env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=400)
    if os.environ.get("EUBROWSER_TEST_LOG"): print(p.stdout.decode(errors="replace")[-9000:])
    if not os.path.exists(result):
        print(p.stdout.decode(errors="replace")[-4000:]); raise SystemExit("no result — Firefox output above")
    return json.load(open(result))

def lay(engine, with_ours):
    shutil.copy(os.path.join(LAYER, "autoconfig.js"), os.path.join(engine, "defaults", "pref", "autoconfig.js"))
    mod = os.path.join(engine, "eubrowser-menu"); shutil.rmtree(mod, ignore_errors=True); os.makedirs(mod)
    for n in os.listdir(os.path.join(LAYER, "menu")):
        if with_ours or n != "EubrowserTranslateSites.sys.mjs": shutil.copy(os.path.join(LAYER, "menu", n), mod)
    shutil.copy(os.path.join(HERE, "TranslateSiteSelfTest.sys.mjs"), mod); shutil.copy(os.path.join(HERE, "TranslateModelsStandIn.sys.mjs"), mod); shutil.copy(os.path.join(HERE, "TranslateSiteHandChild.sys.mjs"), mod)
    open(os.path.join(engine, "eubrowser.cfg"), "w").write(open(os.path.join(LAYER, "eubrowser.cfg")).read() + """
// TEST ONLY (translate_site_test.py, on a copy of the engine).
(function () {
  try {
    var r = getenv("EUBROWSER_TRANSLATE_SITE_SELFTEST");
    if (r) ChromeUtils.importESModule("resource://eubrowser-menu/TranslateSiteSelfTest.sys.mjs").start(r);
  } catch (e) { Components.utils.reportError(e); }
})();
""")

# what each step should find: [from, to] or None
WANT = [
    ("person", "the page the person translates", ["de", "en"], ["de", "en"]),
    ("next", "the next page, by a link in the same tab", ["de", "en"], None),
    ("background", "a page of the site opened in a background tab, before it is looked at", ["de", "en"], None),
    ("subdomain", "another part of the site (zimmer.)", ["de", "en"], None),
    ("untold", "a page of the site whose language Firefox cannot tell", ["de", "en"], None),
    ("french", "a page of the site in a third language", ["fr", "en"], None),
    ("english", "a page of the site already in English is left alone", None, None),
    ("neighbour", "a link to another site in the same language", ["de", "en"], None),
    ("neighbour_hidden", "the same, from a link that hides where it came from", ["de", "en"], None),
    ("neighbour_typed", "that other site typed by hand later is left alone", None, None),
    ("foreign", "a link to another site in another language is left alone", None, None),
    ("offered", "no offer pops up on a page translated by itself", [], None),
    ("restored", "Show original shows the original", None, None),
    ("after_restore", "and the site's next page stays as it is", None, None),
    ("misnamed_before", "a site that says English and is not: nothing by itself", None, None),
    ("misnamed_after", "once the person has translated it, its next page too", ["de", "en"], None),
    ("private", "a private window goes on from what the person translated there", ["de", "en"], None),
    ("private_kept", "and nothing of it is written down", False, None),
    ("after_clear", "clearing the history clears the list", "{}", None),
]

def main():
    ap = argparse.ArgumentParser(); ap.add_argument("--engine", default=os.path.expanduser("~/.local/share/eubrowser/firefox")); a = ap.parse_args()
    base = os.path.expanduser("~/.cache/eubrowser-tests"); os.makedirs(base, exist_ok=True)
    work = tempfile.mkdtemp(prefix="translate-site-", dir=base); bad = 0
    srv = http.server.ThreadingHTTPServer(("127.0.0.1", 0), H); threading.Thread(target=srv.serve_forever, daemon=True).start()
    try:
        engine = os.path.join(work, "firefox"); copy_engine(a.engine, engine)
        for d in ("updated", "updates"): shutil.rmtree(os.path.join(engine, d), ignore_errors=True)
        for ours in (False, True):
            print("with eubrowser's layer:" if ours else "Firefox by itself (the control):")
            lay(engine, ours)
            r = run(engine, work, "ours" if ours else "control", srv.server_address[1])
            if ours: still_laid(engine, "eubrowser-menu", ["EubrowserTranslateSites.sys.mjs"])
            if "error" in r: print(json.dumps(r, indent=1)); raise SystemExit(1)
            print("    languages the translator was handed: %s" % r.get("languages"))
            for key, what, want, alone in WANT:
                if not ours and key not in ("person", "next", "background"): continue
                w = want if ours else alone
                ok = r.get(key) == w; bad += not ok
                print("  %s %s (%s)%s" % ("ok  " if ok else "FAIL", what, r.get(key), "" if ok else " wanted %s" % (w,)))
        print("PASS" if not bad else "FAILED: %d" % bad); sys.exit(1 if bad else 0)
    finally:
        srv.shutdown(); shutil.rmtree(work, ignore_errors=True)

if __name__ == "__main__":
    main()
