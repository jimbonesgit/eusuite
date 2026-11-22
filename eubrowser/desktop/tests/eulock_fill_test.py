#!/usr/bin/env python3
"""End-to-end test of eubrowser's eusafe filling, in a real (headless) Firefox.

Lays the layer onto a COPY of the installed engine (your eubrowser install
and profile are never touched), serves a test login page on 127.0.0.1, and
plays eusafe with a fake agent on the socket that answers the bridge
protocol (the real one is tested by eusafe-desktop's BridgeTest). Then:

  1. switch ON:  toolbar button + Ctrl+\\ exist, the list opens under the
     focused username box, choosing the login fills the page, and changing
     the password then signing in shows the save bar, whose Save reaches eusafe;
  2. switch OFF: no button, no key, no list — eubrowser is plain Firefox.

    python3 eubrowser/desktop/tests/eulock_fill_test.py [--engine DIR] [--keep]

With --runtime DIR it talks to a REAL eusafe listening in DIR/eusafe/agent.sock
instead of the fake (eusafe-desktop's EubrowserEndToEndTest does this), runs
only the switch-ON pass, and prints the page's URL so the caller can check
what eusafe now holds.
"""
import argparse, http.server, json, os, shutil, socket, subprocess, sys, tempfile, threading, time

HERE = os.path.dirname(os.path.abspath(__file__))
LAYER = os.path.join(HERE, "..", "layer")

PAGE = b"""<!doctype html><title>loading</title>
<form method="get" action="/done">
  <input id="user" name="username" autocomplete="username" autofocus>
  <input id="pass" name="password" type="password" autocomplete="current-password">
  <button>Sign in</button>
</form>
<script>
const u = document.getElementById("user"), p = document.getElementById("pass");
document.title = "ready";
u.addEventListener("focus", () => { if (document.title === "ready") document.title = "ready (focused)"; });
setTimeout(() => u.focus(), 600);
p.addEventListener("input", () => {
  if (u.value && p.value) {
    document.title = "filled:" + u.value + "|" + p.value;
    // Then the person changes the password and signs in.
    setTimeout(() => { p.value = "changed-pw"; document.forms[0].requestSubmit(); }, 1200);
  }
});
</script>"""

class Page(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        body = PAGE if self.path.startswith("/login") else b"<title>done</title>signed in"
        self.send_response(200); self.send_header("Content-Type", "text/html"); self.end_headers(); self.wfile.write(body)
    def log_message(self, *a): pass

def fake_agent(path, seen):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    s = socket.socket(socket.AF_UNIX); s.bind(path); s.listen(8)
    def serve():
        while True:
            try: c, _ = s.accept()
            except OSError: return
            data = b""
            while not data.endswith(b"\n"):
                chunk = c.recv(4096)
                if not chunk: break
                data += chunk
            req = json.loads(data or b"{}"); seen.append(req)
            op = req.get("op")
            if req.get("token") != "test-token" and op not in ("status", "show"):
                a = {"ok": False, "error": "not-allowed"}
            elif op == "status": a = {"ok": True, "enabled": True, "locked": False, "paired": req.get("token") == "test-token", "offerSave": True, "inline": True}
            elif op == "logins": a = {"ok": True, "host": "127.0.0.1", "items": [{"id": "e1", "title": "Test site", "user": "me", "totp": False, "matches": True}]}
            elif op == "secret": a = {"ok": True, "user": "me", "password": "pw-123", "totp": ""}
            elif op == "check": a = {"ok": True, "update": "Test site"}
            elif op == "save": a = {"ok": True, "saved": "updated"}
            else: a = {"ok": False, "error": "unknown"}
            c.sendall((json.dumps(a) + "\n").encode()); c.close()
    threading.Thread(target=serve, daemon=True).start()
    return s

def run(engine, work, on, real_runtime=None, port=0):
    seen = []
    if real_runtime:
        runtime, agent = real_runtime, None
    else:
        runtime = os.path.join(work, "run-%s" % on); os.makedirs(runtime)
        agent = fake_agent(os.path.join(runtime, "eusafe", "agent.sock"), seen)
    srv = http.server.ThreadingHTTPServer(("127.0.0.1", port), Page)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    profile = os.path.join(work, "profile-%s" % on); os.makedirs(profile)
    with open(os.path.join(profile, "user.js"), "w") as f:
        f.write('user_pref("eubrowser.eulock.fill", %s);\n' % ("true" if on else "false"))
        f.write('user_pref("eubrowser.eulock.token", "test-token");\n')
        # A brand-new profile opens Firefox's first-run screens over the page
        # (a "spotlight" dialog that takes the focus); a real profile has none.
        for k, v in [("browser.aboutwelcome.enabled", "false"), ("browser.startup.upgradeDialog.enabled", "false"),
                     ("trailhead.firstrun.didSeeAboutWelcome", "true"), ("browser.startup.homepage_override.mstone", '"ignore"'),
                     ("startup.homepage_welcome_url", '""'), ("browser.startup.page", "0"),
                     ("browser.newtabpage.activity-stream.asrouter.providers.onboarding", '""'),
                     ("browser.newtabpage.activity-stream.asrouter.providers.message-groups", '""'),
                     ("messaging-system.rsexperimentloader.enabled", "false")]:
            f.write('user_pref("%s", %s);\n' % (k, v))
        f.write('user_pref("devtools.console.stdout.chrome", true);\n')
        f.write('user_pref("devtools.console.stdout.content", true);\n')
        for p in ["app.update.disabledForTesting", "browser.shell.checkDefaultBrowser"]:
            f.write('user_pref("%s", %s);\n' % (p, "true" if p.startswith("app") else "false"))
    result = os.path.join(work, "result-%s.json" % on)
    env = dict(os.environ, XDG_RUNTIME_DIR=runtime, EULOCK_SELFTEST=result,
               EULOCK_SELFTEST_URL="http://127.0.0.1:%d/login" % srv.server_address[1], MOZ_HEADLESS="1")
    p = subprocess.run([os.path.join(engine, "firefox"), "--headless", "--no-remote", "--profile", profile],
                       env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=180)
    if agent: agent.close()
    srv.shutdown()
    if os.environ.get("EULOCK_TEST_LOG"):
        print("\n".join(l for l in p.stdout.decode(errors="replace").splitlines() if "eusafe" in l.lower() or "Error" in l)[-6000:])
    if not os.path.exists(result):
        print(p.stdout.decode(errors="replace")[-4000:]); raise SystemExit("no result — Firefox output above")
    return json.load(open(result)), seen

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--engine", default=os.path.expanduser("~/.local/share/eubrowser/firefox"))
    ap.add_argument("--keep", action="store_true")
    ap.add_argument("--runtime", help="use the real eusafe listening in RUNTIME/eusafe/agent.sock")
    ap.add_argument("--port", type=int, default=0)
    a = ap.parse_args()
    work = tempfile.mkdtemp(prefix="eulock-fill-test-")
    try:
        engine = os.path.join(work, "firefox")
        shutil.copytree(a.engine, engine, symlinks=True)
        shutil.copy(os.path.join(LAYER, "autoconfig.js"), os.path.join(engine, "defaults", "pref", "autoconfig.js"))
        mod = os.path.join(engine, "eubrowser-eulock"); os.makedirs(mod, exist_ok=True)
        for n in os.listdir(os.path.join(LAYER, "eulock")):
            shutil.copy(os.path.join(LAYER, "eulock", n), mod)
        shutil.copy(os.path.join(HERE, "EulockSelfTest.sys.mjs"), mod)
        cfg = open(os.path.join(LAYER, "eubrowser.cfg")).read() + """
// TEST ONLY (eulock_fill_test.py, on a copy of the engine).
(function () {
  try {
    var r = getenv("EULOCK_SELFTEST");
    if (r) ChromeUtils.importESModule("resource://eubrowser-eulock/EulockSelfTest.sys.mjs").start(r, getenv("EULOCK_SELFTEST_URL"));
  } catch (e) { Components.utils.reportError(e); }
})();
"""
        open(os.path.join(engine, "eubrowser.cfg"), "w").write(cfg)

        failures = []
        def check(ok, what):
            print(("  ok   " if ok else "  FAIL ") + what)
            if not ok: failures.append(what)

        if a.runtime:
            r, _ = run(engine, work, True, a.runtime, a.port)
            if "error" in r: print(r["error"]); raise SystemExit(1)
            check(r.get("widgetLater") and r.get("keyLater"), "toolbar button and Ctrl+\\ are there")
            check(r.get("inline"), "the list opens under the focused username box")
            check(any("Test site" in x for x in r.get("rows", [])), "the menu lists eusafe's login (%s)" % r.get("rows"))
            check(r.get("filledTitle") == "filled:me|pw-123", "choosing it fills the page (%s)" % r.get("filledTitle"))
            check("eusafe" in (r.get("saveLabel") or ""), "the save bar shows (%r)" % r.get("saveLabel"))
            print("PASS" if not failures else "FAILED: %d" % len(failures))
            sys.exit(1 if failures else 0)

        print("switch ON:")
        r, seen = run(engine, work, True)
        if "error" in r: print(r["error"]); print("requests:", [q.get("op") for q in seen]); raise SystemExit(1)
        ops = [q.get("op") for q in seen]
        check(r.get("widgetLater") and r.get("keyLater"), "toolbar button and Ctrl+\\ are there")
        check(r.get("inline"), "the list opens under the focused username box")
        check(any("Test site" in x for x in r.get("rows", [])), "the menu lists the login eusafe offered")
        check(r.get("filledTitle") == "filled:me|pw-123", "choosing it fills username and password (%s)" % r.get("filledTitle"))
        check("eusafe" in (r.get("saveLabel") or ""), "signing in with a changed password shows the save bar (%r)" % r.get("saveLabel"))
        saves = [q for q in seen if q.get("op") == "save"]
        check(len(saves) == 1 and saves[0].get("password") == "changed-pw" and saves[0].get("user") == "me",
              "Save hands eusafe the new login (%s)" % saves)
        check(all(q.get("token") == "test-token" for q in seen if q.get("op") not in ("status",)), "every request carries the pairing token")
        print("    requests:", ops)

        print("switch OFF:")
        r, seen = run(engine, work, False)
        check(not r.get("widgetLater") and not r.get("keyLater"), "no button, no key")
        check(not r.get("inline"), "no list under the login box")
        check(not seen, "eusafe is never even asked (%s)" % [q.get("op") for q in seen])
        print("PASS" if not failures else "FAILED: %d" % len(failures))
        sys.exit(1 if failures else 0)
    finally:
        if not a.keep: shutil.rmtree(work, ignore_errors=True)
        else: print("kept:", work)

if __name__ == "__main__":
    main()
