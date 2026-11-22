#!/usr/bin/env python3
"""The browser side of eubrowser's own new tab, in a real (headless) Firefox.

Lays the layer onto a COPY of the installed engine with a temporary profile
(your eubrowser install and profile are never touched), then:

  1. switch ON ("Arrange the new tab"): a new tab opens the layer's page, in a
     web page process, with the address bar empty and focused; the page gets
     its answer from the browser and draws the suggested arrangement; a
     private window keeps about:privatebrowsing; the default home page follows;
  2. switch OFF: the new tab and the home page are Firefox's own.

    python3 eubrowser/desktop/tests/newtab_browser_test.py [--engine DIR] [--keep]

The page's own drawing and arranging are tested without a browser of ours by
newtab_page_test.sh, and the arrangement rules by newtab_grid_test.mjs.
"""
import argparse, json, os, shutil, subprocess, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
LAYER = os.path.join(HERE, "..", "layer")
PAGE = "resource://eubrowser-newtab/newtab.html"

def run(engine, work, on):
    profile = os.path.join(work, "profile-%s" % on); os.makedirs(profile)
    with open(os.path.join(profile, "user.js"), "w") as f:
        f.write('user_pref("eubrowser.newtab.grid", %s);\n' % ("true" if on else "false"))
        # A brand-new profile opens Firefox's first-run screens; a real one has none.
        for k, v in [("browser.aboutwelcome.enabled", "false"), ("browser.startup.upgradeDialog.enabled", "false"),
                     ("trailhead.firstrun.didSeeAboutWelcome", "true"), ("browser.startup.homepage_override.mstone", '"ignore"'),
                     ("startup.homepage_welcome_url", '""'), ("browser.startup.page", "0"),
                     ("browser.newtabpage.activity-stream.asrouter.providers.onboarding", '""'),
                     ("browser.newtabpage.activity-stream.asrouter.providers.message-groups", '""'),
                     ("messaging-system.rsexperimentloader.enabled", "false"),
                     ("app.update.disabledForTesting", "true"), ("browser.shell.checkDefaultBrowser", "false"),
                     # Nothing of Firefox's new tab asks the network for anything during the test.
                     ("browser.newtabpage.activity-stream.feeds.section.topstories", "false"),
                     ("browser.newtabpage.activity-stream.showWeather", "false"),
                     ("browser.newtabpage.activity-stream.feeds.system.topstories", "false"),
                     ("devtools.console.stdout.chrome", "true"), ("devtools.console.stdout.content", "true")]:
            f.write('user_pref("%s", %s);\n' % (k, v))
    result = os.path.join(work, "result-%s.json" % on)
    env = dict(os.environ, EUBROWSER_NEWTAB_SELFTEST=result, MOZ_HEADLESS="1")
    env.pop("EUBROWSER_LAUNCHER", None)
    p = subprocess.run([os.path.join(engine, "firefox"), "--headless", "--no-remote", "--profile", profile],
                       env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=180)
    if os.environ.get("EUBROWSER_TEST_LOG"):
        print("\n".join(l for l in p.stdout.decode(errors="replace").splitlines() if "newtab" in l.lower() or "Error" in l)[-6000:])
    if not os.path.exists(result):
        print(p.stdout.decode(errors="replace")[-4000:]); raise SystemExit("no result — Firefox output above")
    return json.load(open(result))

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--engine", default=os.path.expanduser("~/.local/share/eubrowser/firefox"))
    ap.add_argument("--keep", action="store_true")
    a = ap.parse_args()
    work = tempfile.mkdtemp(prefix="eubrowser-newtab-test-")
    try:
        engine = os.path.join(work, "firefox")
        shutil.copytree(a.engine, engine, symlinks=True)
        shutil.copy(os.path.join(LAYER, "autoconfig.js"), os.path.join(engine, "defaults", "pref", "autoconfig.js"))
        mod = os.path.join(engine, "eubrowser-newtab"); os.makedirs(mod, exist_ok=True)
        for n in os.listdir(os.path.join(LAYER, "newtab")):
            shutil.copy(os.path.join(LAYER, "newtab", n), mod)
        shutil.copy(os.path.join(HERE, "NewtabSelfTest.sys.mjs"), mod)
        cfg = open(os.path.join(LAYER, "eubrowser.cfg")).read() + """
// TEST ONLY (newtab_browser_test.py, on a copy of the engine).
(function () {
  try {
    var r = getenv("EUBROWSER_NEWTAB_SELFTEST");
    if (r) ChromeUtils.importESModule("resource://eubrowser-newtab/NewtabSelfTest.sys.mjs").start(r);
  } catch (e) { Components.utils.reportError(e); }
})();
"""
        open(os.path.join(engine, "eubrowser.cfg"), "w").write(cfg)

        failures = []
        def check(ok, what):
            print(("  ok   " if ok else "  FAIL ") + what)
            if not ok: failures.append(what)

        print("switch ON:")
        r = run(engine, work, True)
        if "error" in r: print(r["error"]); raise SystemExit(1)
        check(r.get("newTabURL") == PAGE and r.get("windowNewTabURL") == PAGE, "the new tab is the layer's page (%s)" % r.get("newTabURL"))
        check(r.get("loaded") == PAGE, "a new tab loads it (%s)" % r.get("loaded"))
        check((r.get("remoteType") or "").startswith("web"), "in a web page process (%r)" % r.get("remoteType"))
        check(r.get("principal") == "resource://eubrowser-newtab", "as an ordinary page of its own site (%s)" % r.get("principal"))
        check(r.get("urlbarValue") == "", "the address bar is empty (%r)" % r.get("urlbarValue"))
        check(r.get("urlbarHoldsFocus") is True, "and typing goes to it (focus is on %s)" % r.get("focusedTag"))
        check(r.get("live", 0) >= 1, "the page reached the browser (%s)" % r.get("live"))
        seen = r.get("seen") or {}
        check(sorted(seen.get("tiles", [])) == ["mark", "search", "shortcuts"], "it draws the suggested arrangement (%s)" % seen.get("tiles"))
        check(seen.get("bar") is False, "not arranging until asked")
        check(r.get("privateNewTabURL") == "about:privatebrowsing", "a private window keeps Firefox's page (%s)" % r.get("privateNewTabURL"))
        check(r.get("homeDefault") == PAGE, "the default home page follows (%s)" % r.get("homeDefault"))
        want = min(8, r.get("firefoxShortcuts") or 0)
        check(seen.get("shortcuts") == want, "it shows the shortcuts Firefox has, one row of them (%s drawn, Firefox has %s; a new profile has none)" % (seen.get("shortcuts"), r.get("firefoxShortcuts")))
        print("    tab title %r" % r.get("tabTitle"))

        print("switch OFF:")
        r = run(engine, work, False)
        if "error" in r: print(r["error"]); raise SystemExit(1)
        check(r.get("newTabURL") == "about:newtab" and r.get("loaded") == "about:newtab", "the new tab is Firefox's own (%s)" % r.get("loaded"))
        check(r.get("homeDefault") == "about:home", "so is the home page (%s)" % r.get("homeDefault"))
        # The control for the focus check above: the same steps on Firefox's own page.
        check(r.get("urlbarHoldsFocus") is True, "typing goes to the address bar there too (focus is on %s)" % r.get("focusedTag"))
        check(r.get("live", 0) == 0, "our page is never opened")
        check(r.get("privateNewTabURL") == "about:privatebrowsing", "private windows as before")
        print("PASS" if not failures else "FAILED: %d" % len(failures))
        sys.exit(1 if failures else 0)
    finally:
        if not a.keep: shutil.rmtree(work, ignore_errors=True)
        else: print("kept:", work)

if __name__ == "__main__":
    main()
