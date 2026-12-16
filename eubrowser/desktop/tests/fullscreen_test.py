#!/usr/bin/env python3
"""A page in full screen fits the screen (Jim, 2026-11-30: a Google Doc in full screen "has horizontal scrolling like
zoomed in to not all fit"). The layer is laid onto a COPY of the installed engine with a temporary profile, thirty tabs
are opened, and a page of this test's own (served on 127.0.0.1) is measured: ordinary window, F11, and the page's own
full screen. Nothing is fetched from anywhere else; Google's page itself is not tried.

    scripts/eu-run eubrowser-fullscreen -- python3 eubrowser/desktop/tests/fullscreen_test.py [--engine DIR]
"""
import argparse, http.server, json, os, shutil, signal, subprocess, sys, tempfile, threading, time

HERE = os.path.dirname(os.path.abspath(__file__))
LAYER = os.path.join(HERE, "..", "layer")
PAGE = b"""<!doctype html><title>doc</title><style>body{margin:0}#ed{position:absolute;inset:0;overflow:auto}#paper{width:816px;height:3000px;margin:20px auto;background:#eee}#bar{position:fixed;top:0;left:0;right:0;height:40px}</style>
<div id=bar></div><div id=ed><div id=paper></div></div>"""
class Page(http.server.BaseHTTPRequestHandler):
    def do_GET(self): self.send_response(200); self.send_header("Content-Type", "text/html"); self.end_headers(); self.wfile.write(PAGE)
    def log_message(self, *a): pass

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--engine", default=os.path.expanduser("~/.local/share/eubrowser/firefox"))
    ap.add_argument("--keep", action="store_true")
    a = ap.parse_args()
    # copies left by earlier runs (each ~350 MB, in memory where /tmp is): those over two hours old go
    for _old in __import__("glob").glob(os.path.join(tempfile.gettempdir(), "eubrowser-fullscreen-test-*")):
        if time.time() - os.path.getmtime(_old) > 7200: shutil.rmtree(_old, ignore_errors=True)
    work = tempfile.mkdtemp(prefix="eubrowser-fullscreen-test-")
    try:
        engine = os.path.join(work, "firefox")
        shutil.copytree(a.engine, engine, symlinks=True)
        # a staged engine update would be applied by the COPY at its start and replace the folder (mirror_test.py)
        for name in ("updated", "updates", "active-update.xml"):
            x = os.path.join(engine, name)
            if os.path.isdir(x): shutil.rmtree(x, ignore_errors=True)
            elif os.path.exists(x): os.remove(x)
        shutil.copy(os.path.join(LAYER, "autoconfig.js"), os.path.join(engine, "defaults", "pref", "autoconfig.js"))
        for name in os.listdir(LAYER):
            src = os.path.join(LAYER, name)
            if os.path.isdir(src): shutil.copytree(src, os.path.join(engine, "eubrowser-" + name), dirs_exist_ok=True)
        shutil.copy(os.path.join(HERE, "FullscreenSelfTest.sys.mjs"), os.path.join(engine, "eubrowser-tabs"))
        shutil.copy(os.path.join(HERE, "EuFullscreenTestChild.sys.mjs"), os.path.join(engine, "eubrowser-tabs"))
        shutil.copy(os.path.join(HERE, "..", "..", "..", "scripts", "mozilla", "EuPdfSignatures.sys.mjs"), os.path.join(engine, "eubrowser-tabs"))
        cfg = open(os.path.join(LAYER, "eubrowser.cfg")).read() + """
// TEST ONLY (fullscreen_test.py, on a copy of the engine).
(function () {
  try {
    var r = getenv("EUBROWSER_FULLSCREEN_SELFTEST");
    if (r) { ChromeUtils.registerWindowActor("EuFullscreenTest", { child: { esModuleURI: "resource://eubrowser-tabs/EuFullscreenTestChild.sys.mjs" }, safeForUntrustedWebProcess: true, matches: ["http://127.0.0.1/*"] }); ChromeUtils.importESModule("resource://eubrowser-tabs/FullscreenSelfTest.sys.mjs").start(r, getenv("EUBROWSER_FULLSCREEN_URL")); }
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
        # (a short path: a socket's name has a limit)
        run = tempfile.mkdtemp(prefix="eu-", dir=work)
        os.makedirs(os.path.join(run, "eu"), mode=0o700)
        srv = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Page); threading.Thread(target=srv.serve_forever, daemon=True).start()
        env = dict(os.environ, EUBROWSER_FULLSCREEN_SELFTEST=result, EUBROWSER_FULLSCREEN_URL="http://127.0.0.1:%d/" % srv.server_address[1], MOZ_HEADLESS="1", HOME=home, XDG_RUNTIME_DIR=run,
                   XDG_DATA_HOME=home + "/.local/share", XDG_CONFIG_HOME=home + "/.config", XDG_CACHE_HOME=home + "/.cache")
        for k in ("DBUS_SESSION_BUS_ADDRESS", "DISPLAY", "WAYLAND_DISPLAY"): env.pop(k, None)
        # the family's door is only served in a window the launcher started: said so here, naming no real launcher
        env["EUBROWSER_LAUNCHER"] = os.path.join(work, "no-launcher")
        p = subprocess.Popen([os.path.join(engine, "firefox"), "--headless", "--no-remote", "--profile", profile],
                             env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, start_new_session=True)
        try: said = p.communicate(timeout=240)[0]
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
        check(r.pop("pinched") > 1.2, "the test's pinch enlarges the page")
        for name, m in r.items():
            print("  ", name, m)
            check(m["left"] == 0 and m["width"] == m["window"][0] == m["innerWidth"], name + ": the page is as wide as the window")
            check(m["scrollWidth"] == m["clientWidth"] and m["pinch"] == 1 and m["zoom"] == 1, name + ": nothing to scroll sideways, no zoom")
        check(r["F11"]["window"][0] == r["F11"]["screen"], "F11 fills the screen"); check(r["the page's own"]["full"], "the page's own full screen was on")
        print("PASS" if not failures else "FAILED: %d" % len(failures))
        sys.exit(1 if failures else 0)
    finally:
        if not a.keep: shutil.rmtree(work, ignore_errors=True)
        else: print("kept:", work)

if __name__ == "__main__":
    main()
