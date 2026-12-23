#!/usr/bin/env python3
"""Ctrl+Shift+T on a family app's tab (docs/SHARED_TABS.md §30) in a real (headless) Firefox with eubrowser's layer:

 - host: a guest tab (another family app's tab shown in eubrowser) closed here and brought back by Firefox's own
   "reopen closed tab" is asked of its owner again (`again`) and works in the same tab at its old place; one its owner
   cannot give again says so and offers "Open <app> here", and nothing else is opened;
 - owner: eubrowser's own door answers `again` for a web tab of its that was closed in another app: opened again from
   its address (http(s) only), and only for a link into eubrowser.

The owner is a STAND-IN eufiles: a socket in the test's own runtime folder, speaking the family's tab words. Lays the
layer onto a COPY of the installed engine with a temporary profile (your eubrowser, its profile and your real family
apps are never touched or asked). Nothing is fetched from anywhere.

    python3 eubrowser/desktop/tests/guest_reopen_test.py [--engine DIR] [--keep]
"""
import argparse, json, os, shutil, signal, socket, subprocess, sys, tempfile, threading, time, urllib.parse
from own_home import start_engine, copy_engine

HERE = os.path.dirname(os.path.abspath(__file__))
LAYER = os.path.join(HERE, "..", "layer")
KEY = lambda n: ("k%02d" % n) + "A" * 21

class Owner(threading.Thread):
    """The stand-in eufiles: one JSON line in, one out."""
    def __init__(self, path):
        super().__init__(daemon=True)
        self.heard, self.leases = [], {}
        self.s = socket.socket(socket.AF_UNIX); self.s.bind(path); self.s.listen(8)
    def run(self):
        while True:
            try: c, _ = self.s.accept()
            except OSError: return
            threading.Thread(target=self.serve, args=(c,), daemon=True).start()
    def serve(self, c):
        f = c.makefile("rwb")
        for line in f:
            try: o = json.loads(line)
            except ValueError: break
            f.write((json.dumps(self.answer(o)) + "\n").encode()); f.flush()
        c.close()
    def answer(self, o):
        if o.get("op") == "hello": return {"ok": True, "app": "eufiles", "offers": ["tab"]}
        if o.get("op") != "tab": return {"ok": False, "error": "unknown"}
        act = o.get("act")
        self.heard.append({k: o.get(k) for k in ("act", "tab", "ticket", "link", "title", "host", "close") if k in o})
        if act == "take":
            tab = {KEY(1): "t-docs", KEY(2): "t-gone", KEY(3): "t-docs-again"}.get(o.get("ticket"))
            if not tab: return {"ok": False, "error": "no ticket"}
            self.leases[tab] = KEY(10 + len(self.leases))
            return {"ok": True, "app": "eufiles", "tab": tab, "lease": self.leases[tab], "how": "link", "window": 0,
                    "title": "Docs" if tab.startswith("t-docs") else "Gone", "link": "eu://eufiles/folder/%s?label=x" % tab}
        if act == "again":
            # the folder it closed is opened again as a new tab of its own; the other is gone for good
            if o.get("tab") == "t-docs" and o.get("link") == "eu://eufiles/folder/t-docs?label=x" and o.get("host") == "eubrowser":
                return {"ok": True, "app": "eufiles", "drag": json.dumps({"v": 1, "owner": "eufiles", "tab": "t-docs-again", "ticket": KEY(3)})}
            return {"ok": False, "error": "closed"}
        if act in ("here", "place", "back", "pick", "seen"):
            return {"ok": True, "app": "eufiles"} if self.leases.get(o.get("tab")) == o.get("lease") else {"ok": False, "error": "no lease"}
        return {"ok": False, "error": "unknown"}

def ask(path, o, timeout=10):
    s = socket.socket(socket.AF_UNIX); s.settimeout(timeout); s.connect(path)
    s.sendall((json.dumps(o) + "\n").encode())
    buf = b""
    while not buf.endswith(b"\n"):
        d = s.recv(65536)
        if not d: break
        buf += d
    s.close()
    return json.loads(buf) if buf.strip() else None

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--engine", default=os.path.expanduser("~/.local/share/eubrowser/firefox"))
    ap.add_argument("--keep", action="store_true")
    a = ap.parse_args()
    # copies left by earlier runs (each ~350 MB, in memory where /tmp is): those over two hours old go
    for _old in __import__("glob").glob(os.path.join(tempfile.gettempdir(), "eubrowser-guestreopen-test-*")):
        if time.time() - os.path.getmtime(_old) > 7200: shutil.rmtree(_old, ignore_errors=True)
    work = tempfile.mkdtemp(prefix="eubrowser-guestreopen-test-")
    try:
        engine = os.path.join(work, "firefox")
        copy_engine(a.engine, engine)
        # a staged engine update would be applied by the COPY at its start and replace the folder (mirror_test.py)
        for name in ("updated", "updates", "active-update.xml"):
            x = os.path.join(engine, name)
            if os.path.isdir(x): shutil.rmtree(x, ignore_errors=True)
            elif os.path.exists(x): os.remove(x)
        shutil.copy(os.path.join(LAYER, "autoconfig.js"), os.path.join(engine, "defaults", "pref", "autoconfig.js"))
        for name in os.listdir(LAYER):
            src = os.path.join(LAYER, name)
            if os.path.isdir(src): shutil.copytree(src, os.path.join(engine, "eubrowser-" + name), dirs_exist_ok=True)
        shutil.copy(os.path.join(HERE, "GuestReopenSelfTest.sys.mjs"), os.path.join(engine, "eubrowser-tabs"))
        shutil.copy(os.path.join(HERE, "..", "..", "..", "scripts", "mozilla", "EuPdfSignatures.sys.mjs"), os.path.join(engine, "eubrowser-tabs"))
        cfg = open(os.path.join(LAYER, "eubrowser.cfg")).read() + """
// TEST ONLY (guest_reopen_test.py, on a copy of the engine).
(function () {
  try {
    var r = getenv("EUBROWSER_GUESTREOPEN_SELFTEST");
    if (r) ChromeUtils.importESModule("resource://eubrowser-tabs/GuestReopenSelfTest.sys.mjs").start(r);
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
        owner = Owner(os.path.join(run, "eu", "eufiles.sock")); owner.start()
        door = os.path.join(run, "eu", "eubrowser.sock")
        env = dict(os.environ, EUBROWSER_GUESTREOPEN_SELFTEST=result, MOZ_HEADLESS="1", HOME=home, XDG_RUNTIME_DIR=run,
                   XDG_DATA_HOME=home + "/.local/share", XDG_CONFIG_HOME=home + "/.config", XDG_CACHE_HOME=home + "/.cache")
        for k in ("DBUS_SESSION_BUS_ADDRESS", "DISPLAY", "WAYLAND_DISPLAY"): env.pop(k, None)
        # the family's door is only served in a window the launcher started: said so here, naming no real launcher
        env["EUBROWSER_LAUNCHER"] = os.path.join(work, "no-launcher")
        p = start_engine(engine, profile, env, work, wait=False)
        own = {}
        def drive():
            end = time.time() + 90
            while time.time() < end and not os.path.exists(door): time.sleep(0.3)
            time.sleep(4)      # its first window
            try:
                page = lambda u: "eu://eubrowser/page/" + urllib.parse.quote(u, safe="") + "?label=x"
                again = lambda link, host="eufiles": ask(door, {"op": "tab", "v": 1, "act": "again", "tab": "w-notthere0000000", "link": link, "title": "x", "host": host})
                # the owner's side first: a closed web tab opened again from its address, and nothing but one
                own["web"] = again(page("http://127.0.0.1:9/closed-page"))
                own["privileged"] = again(page("about:config"))
                own["script"] = again(page("javascript:alert(1)"))
                own["notOurs"] = again("eu://eufiles/folder/x")
                own["badHost"] = again(page("http://127.0.0.1:9/closed-page"), host="nobody")
                # then the host's: two tabs of the stand-in eufiles handed over, as a drop
                for n, tab in ((1, "t-docs"), (2, "t-gone")):
                    own["offer-" + tab] = ask(door, {"op": "tab", "v": 1, "act": "offer", "drag": json.dumps({"v": 1, "owner": "eufiles", "tab": tab, "ticket": KEY(n)})}, 20)
            except Exception as e: own["error"] = repr(e)
        threading.Thread(target=drive, daemon=True).start()
        try: said = p.communicate(timeout=240)[0]
        except subprocess.TimeoutExpired:
            os.killpg(p.pid, signal.SIGKILL); said = p.communicate()[0]
        if not os.path.exists(result):
            print(said.decode(errors="replace")[-6000:]); print(own, owner.heard); raise SystemExit("no result: Firefox's output above")
        r = json.load(open(result))
        if "error" in r: print(r["error"]); print(own, owner.heard); raise SystemExit(1)
        failures = []
        def check(ok, what):
            print(("  ok   " if ok else "  FAIL ") + what)
            if not ok: failures.append(what)
        log = said.decode(errors="replace")
        check("persistTabAttribute" not in log and '"eubrowser tabs: session"' not in log,
              "each window starts without asking Firefox's session for what it no longer has (persistTabAttribute, gone with 161)")
        d = None
        try: d = json.loads((own.get("web") or {}).get("drag") or "null")
        except ValueError: pass
        check(bool(own.get("web", {}).get("ok")) and bool(d) and d.get("owner") == "eubrowser" and len(d.get("ticket", "")) >= 16,
              "owner: a closed web tab asked for again is opened from its address and handed over by a ticket (%s)" % own.get("web"))
        check(all((own.get(k) or {}).get("ok") is False for k in ("privileged", "script", "notOurs", "badHost")),
              "owner: nothing for a privileged page, a script, another app's link or a host that is no family app (%s)" % {k: own.get(k) for k in ("privileged", "script", "notOurs", "badHost")})
        check(all((own.get("offer-" + t) or {}).get("ok") for t in ("t-docs", "t-gone")), "the stand-in's two tabs were taken as guests (%s)" % own.get("error"))
        # (the second ordinary tab is the web tab the owner's side opened again above, in the background)
        check(r.get("before") == ["-", "-", "docs", "a", "gone", "b"], "the strip before: each guest between ordinary tabs (%s)" % r.get("before"))
        check(r.get("closed") == {"tabs": -1, "guest": False} and any(h.get("act") == "back" and h.get("tab") == "t-docs" and h.get("close") for h in owner.heard),
              "closing a guest means what it meant: the tab goes and its owner is told it closed (%s)" % r.get("closed"))
        bk = r.get("back") or {}
        check(bk.get("came") is True and bk.get("at") is True and bk.get("tabs") == 0 and bk.get("guestsOfIt") == 1 and bk.get("chosen") is True,
              "Ctrl+Shift+T: the guest is back in one tab, at its old place, in view, lent again by its owner (%s)" % bk)
        check(bk.get("openOffered") is False and "shown here from eufiles" in (bk.get("says") or ""), "its page says it is shown here, with nothing to press (%s)" % bk.get("says"))
        asked = [h for h in owner.heard if h.get("act") == "again"]
        check(len(asked) == 2 and asked[0].get("tab") == "t-docs" and asked[0].get("host") == "eubrowser" and asked[1].get("tab") == "t-gone",
              "each owner was asked once, for that tab, by name (%s)" % asked)
        cn = r.get("cannot") or {}
        check(cn.get("there") is True and cn.get("at") is True and cn.get("lease") is False and cn.get("tabs") == 0 and cn.get("openOffered") is True and "not shown here now" in (cn.get("says") or ""),
              "one its owner cannot give again: its tab says so and offers Open eufiles here; nothing else is opened (%s)" % cn)
        print("PASS" if not failures else "FAILED: %d" % len(failures))
        sys.exit(1 if failures else 0)
    finally:
        if not a.keep: shutil.rmtree(work, ignore_errors=True)
        else: print("kept:", work)

if __name__ == "__main__":
    main()
