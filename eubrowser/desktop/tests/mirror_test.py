#!/usr/bin/env python3
"""The family's mirror (an owner's own tabs as tabs of eubrowser's strip; EubrowserTabs.sys.mjs `mirror`) in a real
(headless) Firefox: the owner closing the tab that is in view here leaves the person in the owner's app, on its open
tab, not on whatever site stood to the right (2026-12-14: eumail's composer written in a tab, and Send).

Lays the layer onto a COPY of the installed engine with a temporary profile (your eubrowser and its profile are never
touched). Nothing is fetched from anywhere.

    python3 eubrowser/desktop/tests/mirror_test.py [--engine DIR] [--keep]
"""
import argparse, json, os, shutil, signal, subprocess, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
LAYER = os.path.join(HERE, "..", "layer")

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--engine", default=os.path.expanduser("~/.local/share/eubrowser/firefox"))
    ap.add_argument("--keep", action="store_true")
    a = ap.parse_args()
    # copies left by earlier runs (each ~350 MB, in memory where /tmp is): those over two hours old go
    for _old in __import__("glob").glob(os.path.join(tempfile.gettempdir(), "eubrowser-mirror-test-*")):
        if __import__("time").time() - os.path.getmtime(_old) > 7200: __import__("shutil").rmtree(_old, ignore_errors=True)
    work = tempfile.mkdtemp(prefix="eubrowser-mirror-test-")
    try:
        engine = os.path.join(work, "firefox")
        shutil.copytree(a.engine, engine, symlinks=True)
        # an engine update the install has staged and not yet applied would be applied by the COPY at its start, and
        # replace the folder (this test's module and cfg with it): the copy runs the engine as it stands
        for name in ("updated", "updates", "active-update.xml"):
            x = os.path.join(engine, name)
            if os.path.isdir(x): shutil.rmtree(x, ignore_errors=True)
            elif os.path.exists(x): os.remove(x)
        shutil.copy(os.path.join(LAYER, "autoconfig.js"), os.path.join(engine, "defaults", "pref", "autoconfig.js"))
        # the layer's module folders, as the install lays them: layer/<name>/ → <engine>/eubrowser-<name>/
        for name in os.listdir(LAYER):
            src = os.path.join(LAYER, name)
            if os.path.isdir(src):
                shutil.copytree(src, os.path.join(engine, "eubrowser-" + name), dirs_exist_ok=True)
        shutil.copy(os.path.join(HERE, "MirrorSelfTest.sys.mjs"), os.path.join(engine, "eubrowser-tabs"))
        shutil.copy(os.path.join(HERE, "..", "..", "..", "scripts", "mozilla", "EuPdfSignatures.sys.mjs"), os.path.join(engine, "eubrowser-tabs"))
        cfg = open(os.path.join(LAYER, "eubrowser.cfg")).read() + """
// TEST ONLY (mirror_test.py, on a copy of the engine).
(function () {
  try {
    var r = getenv("EUBROWSER_MIRROR_SELFTEST");
    if (r) ChromeUtils.importESModule("resource://eubrowser-tabs/MirrorSelfTest.sys.mjs").start(r);
  } catch (e) { Components.utils.reportError(e); }
})();
"""
        open(os.path.join(engine, "eubrowser.cfg"), "w").write(cfg)
        profile = os.path.join(work, "profile"); os.makedirs(profile)
        home = os.path.join(work, "home"); os.makedirs(home)
        with open(os.path.join(profile, "user.js"), "w") as f:
            for k, v in [("browser.aboutwelcome.enabled", "false"), ("browser.startup.upgradeDialog.enabled", "false"),
                         ("trailhead.firstrun.didSeeAboutWelcome", "true"), ("browser.startup.homepage_override.mstone", '"ignore"'),
                         ("startup.homepage_welcome_url", '""'), ("browser.startup.page", "0"),
                         ("messaging-system.rsexperimentloader.enabled", "false"),
                         ("app.update.disabledForTesting", "true"), ("browser.shell.checkDefaultBrowser", "false"),
                         ("browser.search.update", "false"), ("extensions.update.enabled", "false"), ("extensions.getAddons.cache.enabled", "false"),
                         ("network.captive-portal-service.enabled", "false"), ("network.connectivity-service.enabled", "false"),
                         ("browser.safebrowsing.malware.enabled", "false"), ("browser.safebrowsing.phishing.enabled", "false"),
                         ("browser.safebrowsing.downloads.remote.enabled", "false"), ("services.settings.server", '"data:,#remote-settings-dummy/v1"'),
                         ("browser.region.network.url", '""'), ("browser.region.update.enabled", "false"),
                         ("network.dns.disablePrefetch", "true"), ("network.prefetch-next", "false"), ("network.http.speculative-parallel-limit", "0"),
                         ("devtools.console.stdout.chrome", "true")]:
                f.write('user_pref("%s", %s);\n' % (k, v))
        result = os.path.join(work, "result.json")
        run = tempfile.mkdtemp(prefix="eu-", dir=work)
        env = dict(os.environ, EUBROWSER_MIRROR_SELFTEST=result, MOZ_HEADLESS="1", HOME=home, XDG_RUNTIME_DIR=run,
                   XDG_DATA_HOME=home + "/.local/share", XDG_CONFIG_HOME=home + "/.config", XDG_CACHE_HOME=home + "/.cache")
        for k in ("EUBROWSER_LAUNCHER", "DBUS_SESSION_BUS_ADDRESS", "DISPLAY", "WAYLAND_DISPLAY"): env.pop(k, None)
        p = subprocess.Popen([os.path.join(engine, "firefox"), "--headless", "--no-remote", "--profile", profile],
                             env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, start_new_session=True)
        try: said = p.communicate(timeout=150)[0]
        except subprocess.TimeoutExpired:
            os.killpg(p.pid, signal.SIGKILL); said = p.communicate()[0]
        if not os.path.exists(result):
            print(said.decode(errors="replace")[-6000:]); raise SystemExit("no result: Firefox's output above")
        r = json.load(open(result))
        if "error" in r: print(r["error"]); raise SystemExit(1)
        failures = []
        def check(ok, what):
            print(("  ok   " if ok else "  FAIL ") + what)
            if not ok: failures.append(what)
        check(r.get("firefoxAlone") == "right", "the premise: Firefox, removing the tab in view, chooses the tab to its right (%s)" % r.get("firefoxAlone"))
        oc = r.get("ownerClosedOpen") or {}
        check(oc.get("chosen") == "owner's" and oc.get("returned") is True and oc.get("bGone") is True and oc.get("siteKept") is True,
              "the owner closed its tab that was in view here: its open tab is in view, not the site to the right (%s)" % oc)
        check(r.get("otherInView") is True, "another tab in view while one of the owner's goes: it stays in view")
        aw = r.get("awayStays") or {}
        check(aw == {"away": True, "inView": True, "there": True, "letGo": True}, "a tab away on another page is only let go: the person stays on that page (%s)" % aw)
        print("PASS" if not failures else "FAILED: %d" % len(failures))
        sys.exit(1 if failures else 0)
    finally:
        if not a.keep: shutil.rmtree(work, ignore_errors=True)
        else: print("kept:", work)

if __name__ == "__main__":
    main()
