#!/usr/bin/env python3
"""eubrowser's "Translate to" is always filled with the person's own language, in a real (headless) Firefox.

Lays the layer onto a COPY of the installed engine with a temporary profile (your eubrowser install and
profile are never touched) and opens the translate panel on two pages of the test's own: one the browser
takes to be in the person's language, one whose language cannot be told. Run twice: with the layer's
EubrowserTranslate (the "to" list holds the person's language both times) and without it (the control:
Firefox leaves "to" at "Choose a language" on the first).

    python3 eubrowser/desktop/tests/translate_browser_test.py [--engine DIR] [--keep]

Nothing is fetched from anywhere and nothing is translated: the pages are files the test writes, the list of
languages is a made-up one handed to the translator (TranslateModelsStandIn.sys.mjs: Firefox would ask Mozilla
for it), and whatever else the browser asks for goes to a proxy that is not there (own_home.no_way_out).
"""
import argparse, json, os, shutil, subprocess, sys, tempfile
from own_home import own_home, copy_engine, no_way_out, still_laid

HERE = os.path.dirname(os.path.abspath(__file__))
LAYER = os.path.join(HERE, "..", "layer")

def run(engine, work, name):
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
                     ("devtools.console.stdout.chrome", "true"), ("devtools.console.stdout.content", "true")] + no_way_out():
            f.write('user_pref("%s", %s);\n' % (k, v))
    result = os.path.join(work, "result-%s.json" % name)
    # the layer's menu module starts only when eubrowser's launcher started the browser: any file that exists stands in
    env = dict(os.environ, EUBROWSER_TRANSLATE_SELFTEST=result, MOZ_HEADLESS="1", EUBROWSER_LAUNCHER=os.path.abspath(__file__), EUBROWSER_TRANSLATE_PAGES=profile, LANG="en_US.UTF-8", LANGUAGE="en_US")
    own_home(env, work)
    p = subprocess.run([os.path.join(engine, "firefox"), "--headless", "--no-remote", "--profile", profile],
                       env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=300)
    if os.environ.get("EUBROWSER_TEST_LOG"):
        print("\n".join(l for l in p.stdout.decode(errors="replace").splitlines() if "translat" in l.lower() or "Error" in l)[-6000:])
    if not os.path.exists(result):
        print(p.stdout.decode(errors="replace")[-4000:]); raise SystemExit("no result — Firefox output above")
    return json.load(open(result))

def lay(engine, with_ours):
    shutil.copy(os.path.join(LAYER, "autoconfig.js"), os.path.join(engine, "defaults", "pref", "autoconfig.js"))
    mod = os.path.join(engine, "eubrowser-menu"); shutil.rmtree(mod, ignore_errors=True); os.makedirs(mod)
    for n in os.listdir(os.path.join(LAYER, "menu")):
        if with_ours or n != "EubrowserTranslate.sys.mjs":
            shutil.copy(os.path.join(LAYER, "menu", n), mod)
    shutil.copy(os.path.join(HERE, "TranslateSelfTest.sys.mjs"), mod); shutil.copy(os.path.join(HERE, "TranslateModelsStandIn.sys.mjs"), mod)
    cfg = open(os.path.join(LAYER, "eubrowser.cfg")).read() + """
// TEST ONLY (translate_browser_test.py, on a copy of the engine).
(function () {
  try {
    var r = getenv("EUBROWSER_TRANSLATE_SELFTEST");
    if (r) ChromeUtils.importESModule("resource://eubrowser-menu/TranslateSelfTest.sys.mjs").start(r);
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
    work = tempfile.mkdtemp(prefix="translate-", dir=base)
    failures = []
    def check(ok, what):
        print(("  ok   " if ok else "  FAIL ") + what)
        if not ok: failures.append(what)
    lang = lambda v: (v or "").split(",")[0]
    try:
        engine = os.path.join(work, "firefox")
        copy_engine(a.engine, engine)

        print("Firefox by itself (the control):")
        lay(engine, False)
        c = run(engine, work, "control")
        if "error" in c: print(c["error"]); raise SystemExit(1)
        print("    the person's language: %s; a page in it: %s; a page not told: %s" % (c.get("own"), c.get("own_language"), c.get("untold")))
        check((c.get("own_language") or {}).get("choices", 0) > 5, "the list of languages is there without the network (%s)" % (c.get("own_language") or {}).get("choices"))
        check(lang(c["own_language"]["to"]) == "", "on a page it takes to be in the person's language, Firefox leaves \"to\" at Choose a language (%r)" % c["own_language"]["to"])

        print("with eubrowser's layer:")
        lay(engine, True)
        r = run(engine, work, "ours")
        still_laid(engine, "eubrowser-menu", ["EubrowserTranslate.sys.mjs"])
        if "error" in r: print(r["error"]); raise SystemExit(1)
        own = lang(r.get("own"))
        print("    the person's language: %s; a page in it: %s; a page not told: %s" % (r.get("own"), r.get("own_language"), r.get("untold")))
        one, two = r["own_language"], r["untold"]
        check(own != "" and lang(one["to"]) == own, "a page taken to be in the person's language: \"to\" is that language (%r)" % one["to"])
        check(lang(one["from"]) != own, "and \"from\" is left to choose, never the same language twice (%r)" % one["from"])
        ap_ = one.get("afterPick") or {}
        check(lang(ap_.get("to")) == own and ap_.get("translateOff") is False, "once \"from\" is chosen (%s) the panel is ready to translate into it (%s)" % (one.get("picked"), ap_))
        check(lang(two["to"]) == own, "a page whose language cannot be told: \"to\" is the person's language (%r)" % two["to"])
        print("PASS" if not failures else "FAILED: %d" % len(failures))
        sys.exit(1 if failures else 0)
    finally:
        if not a.keep: shutil.rmtree(work, ignore_errors=True)
        else: print("kept:", work)

if __name__ == "__main__":
    main()
