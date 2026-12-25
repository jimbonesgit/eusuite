#!/usr/bin/env python3
"""eubrowser carrying eusafe's known-breach question (docs/EUSAFE.md §14.9), in a real (headless) Firefox with
eubrowser's layer.

**This test never contacts api.pwnedpasswords.com, or any machine but this one.** The range server is a STAND-IN
started here on 127.0.0.1; eusafe is a stand-in on a socket in the test's own runtime folder; the real address is
only ever compared as text; and the test's profile sends every request that is not to 127.0.0.1 to a proxy that
does not exist, so that a fault in the layer or anything Firefox itself would fetch cannot leave the computer.
The stand-in's answers have the shape the service's documentation gives (suffix:count rows, CR LF, padding rows of
count 0): the real service's answers were never looked at.

What is checked:
  1. the one address: only https://api.pwnedpasswords.com/range/<five of 0-9 A-F> can be built; everything else is
     refused before any request; the stand-in can only be http://127.0.0.1:<port>;
  2. the request: GET, "Add-Padding: true", no cookie (also after the server set one), no referrer, no login, the
     browser's own User-Agent, nothing naming eusafe or eubrowser;
  3. answers: a redirect is an error and is not followed (the place it points to is never asked); an answer without
     end and one that says it is huge are dropped; a slow one is given up at its time; a 500 and bytes that are no
     text are errors in words;
  4. the layer's own loop: it asks the stand-in eusafe for work, fetches only what is five capital hex characters
     of what it was handed (the stand-in hands it hostile things too), and hands back each answer or error;
  5. a browser eusafe did not allow, and one with "No known-breach check for eusafe", never ask for work at all.

Lays the layer onto a COPY of the installed engine with temporary profiles (your eubrowser, its profile and your
eusafe are never touched or asked); the copy is deleted at the end.

    python3 eubrowser/desktop/tests/eulock_breach_test.py [--engine DIR] [--keep]

With --runtime DIR it talks to a REAL eusafe listening in DIR/eusafe/agent.sock instead of the stand-in
(eusafe-desktop's BreachFlowTest does this with EULOCK_E2E=1): the layer's loop then carries a real eusafe's check
against the stand-in range server here, which "knows" two of that test's passwords. DIR/breach.ready is written once
the browser has named the stand-in (the real eusafe switches its check on only then); the browser ends when
DIR/breach.done appears.
"""
import argparse, glob, hashlib, http.server, json, os, re, shutil, signal, socket, subprocess, sys, tempfile, threading, time
from own_home import start_engine, copy_engine

HERE = os.path.dirname(os.path.abspath(__file__))
LAYER = os.path.join(HERE, "..", "layer")
REAL = "https://api.pwnedpasswords.com/range/5BAA6"

def sha1(p): return hashlib.sha1(p.encode()).hexdigest().upper()

# What the stand-in "knows" in --runtime mode: two passwords of eusafe-desktop's BreachFlowTest, and how often seen.
KNOWN = {}

def rows(prefix, n=60):
    """A range answer for a prefix: made-up suffixes, some padding (count 0), and what the stand-in "knows" under it."""
    out = ["%s:%d" % (h[5:], c) for h, c in KNOWN.items() if h.startswith(prefix)]
    for i in range(n):
        h = hashlib.sha1(("%s-%d" % (prefix, i)).encode()).hexdigest().upper()[:35]
        out.append("%s:%d" % (h, 0 if i % 5 == 0 else i * 37 + 1))
    return "\r\n".join(out)

class StandIn:
    """The stand-in range server, and the place a redirect points to (which must never be asked). 127.0.0.1 only."""
    def __init__(self):
        self.seen, self.elsewhere = [], []
        outer = self
        class Other(http.server.BaseHTTPRequestHandler):
            def log_message(self, *a): pass
            def do_GET(self):
                outer.elsewhere.append(self.path)
                self.send_response(200); self.end_headers(); self.wfile.write(rows("00000").encode())
        self.other = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Other)
        class H(http.server.BaseHTTPRequestHandler):
            def log_message(self, *a): pass
            def do_GET(self):
                outer.seen.append({"method": self.command, "path": self.path, "headers": {k.lower(): v for k, v in self.headers.items()}})
                m = re.fullmatch(r"/range/([0-9A-F]{5})", self.path)
                if not m: self.send_response(404); self.end_headers(); return
                p = m.group(1)
                try:
                    if p == "AAAA1":
                        self.send_response(302); self.send_header("Location", "http://127.0.0.1:%d/range/AAAA1" % outer.other.server_address[1]); self.end_headers()
                    elif p == "AAAA2":                        # no end: written until the other side lets go (or 64 MB)
                        self.send_response(200); self.send_header("Content-Type", "text/plain"); self.end_headers()
                        line = (rows("AAAA2") + "\r\n").encode()
                        for _ in range(64 * 1024 * 1024 // len(line)): self.wfile.write(line)
                    elif p == "AAAA3":                        # says it is huge
                        self.send_response(200); self.send_header("Content-Length", str(50 * 1024 * 1024)); self.end_headers()
                        self.wfile.write(rows("AAAA3").encode())
                    elif p == "AAAA4":
                        time.sleep(8); self.send_response(200); self.end_headers(); self.wfile.write(rows(p).encode())
                    elif p == "AAAA5":
                        self.send_response(500); self.end_headers(); self.wfile.write(b"oops")
                    elif p == "AAAA6":
                        self.send_response(200); self.end_headers(); self.wfile.write(b"\xff\xfe\x00\xc3\x28 not text")
                    elif p == "AAAA7":
                        self.send_response(200); self.send_header("Set-Cookie", "who=you; Path=/; Max-Age=3600"); self.end_headers(); self.wfile.write(rows(p).encode())
                    elif p == "AAAA9":                        # exactly at the bound: taken
                        body = (rows(p, 7000) + "\r\n").encode()[:256 * 1024]
                        self.send_response(200); self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)
                    else:
                        body = rows(p).encode()
                        self.send_response(200); self.send_header("Content-Type", "text/plain"); self.send_header("Content-Length", str(len(body))); self.end_headers()
                        self.wfile.write(body)
                except (BrokenPipeError, ConnectionResetError): pass
        self.main = http.server.ThreadingHTTPServer(("127.0.0.1", 0), H)
        for s in (self.main, self.other): threading.Thread(target=s.serve_forever, daemon=True).start()
        self.origin = "http://127.0.0.1:%d" % self.main.server_address[1]
    def stop(self):
        for s in (self.main, self.other): s.shutdown()

# What the stand-in eusafe hands the loop: four real beginnings, and things eusafe would never send.
GOOD = [sha1(p)[:5] for p in ("password", "correct horse battery staple", "qwerty123", "Tr0ub4dor&3")]
HOSTILE = ["../../elsewhere", "5baa6", "AAAA1/../../x", "http://127.0.0.1:1/x", "https://evil.example/range/00000", "0000", "000000", "", 7, None, {"p": "00000"}]

class Eusafe(threading.Thread):
    """The stand-in eusafe: one JSON line in, one out, on a socket in the test's own runtime folder."""
    def __init__(self, path, paired, ready, done):
        super().__init__(daemon=True)
        self.heard, self.answers, self.paired, self.ready, self.done, self.handed = [], [], paired, ready, done, False
        os.makedirs(os.path.dirname(path), mode=0o700, exist_ok=True)
        self.s = socket.socket(socket.AF_UNIX); self.s.bind(path); self.s.listen(8)
    def run(self):
        while True:
            try: c, _ = self.s.accept()
            except OSError: return
            threading.Thread(target=self.serve, args=(c,), daemon=True).start()
    def serve(self, c):
        try:
            f = c.makefile("rwb"); line = f.readline()
            o = json.loads(line)
            f.write((json.dumps(self.answer(o)) + "\n").encode()); f.flush()
        except (ValueError, OSError): pass
        finally: c.close()
    def answer(self, o):
        op = o.get("op")
        self.heard.append({k: v for k, v in o.items() if k != "body"})
        if op == "status":
            return {"ok": True, "enabled": True, "locked": False, "paired": self.paired and o.get("token") == "test-token", "offerSave": True, "inline": True, "suggest": True, "forms": True, "breach": True}
        if o.get("token") != "test-token" or not self.paired: return {"ok": False, "error": "not-allowed"}
        if op == "breachWork":
            # (work is handed out only once the test inside the browser has named the stand-in server: see the self-test)
            if not os.path.exists(self.ready) or self.handed:
                time.sleep(0.3); return {"ok": True, "none": True}
            self.handed = True
            return {"ok": True, "job": "job-1", "prefixes": HOSTILE[:6] + GOOD + ["AAAA5"] + HOSTILE[6:]}
        if op == "breachAnswer":
            self.answers.append(o)
            if len(self.answers) == len(GOOD) + 1: open(self.done, "w").write("done")
            return {"ok": True, "taken": True}
        return {"ok": False, "error": "unknown"}

def run(engine, work, name, standin, paired=True, prefs=(), runtime=None):
    profile = os.path.join(work, "profile-" + name); os.makedirs(profile)
    home = os.path.join(work, "home-" + name); os.makedirs(home)
    result = os.path.join(work, name + ".json")
    if runtime:
        run_dir, agent = runtime, None
        ready, done = os.path.join(runtime, "breach.ready"), os.path.join(runtime, "breach.done")
    else:
        run_dir = tempfile.mkdtemp(prefix="r-", dir=work)
        ready, done = os.path.join(work, name + ".ready"), os.path.join(work, name + ".done")
        agent = Eusafe(os.path.join(run_dir, "eusafe", "agent.sock"), paired, ready, done); agent.start()
    with open(os.path.join(profile, "user.js"), "w") as f:
        for k, v in [("browser.aboutwelcome.enabled", "false"), ("browser.startup.upgradeDialog.enabled", "false"),
                     ("trailhead.firstrun.didSeeAboutWelcome", "true"), ("browser.startup.homepage_override.mstone", '"ignore"'),
                     ("startup.homepage_welcome_url", '""'), ("browser.startup.page", "0"), ("messaging-system.rsexperimentloader.enabled", "false"),
                     ("app.update.disabledForTesting", "true"), ("browser.shell.checkDefaultBrowser", "false"),
                     ("browser.search.update", "false"), ("extensions.update.enabled", "false"), ("extensions.getAddons.cache.enabled", "false"),
                     ("network.captive-portal-service.enabled", "false"), ("network.connectivity-service.enabled", "false"),
                     ("browser.safebrowsing.malware.enabled", "false"), ("browser.safebrowsing.phishing.enabled", "false"),
                     ("browser.safebrowsing.downloads.remote.enabled", "false"), ("services.settings.server", '"data:,#remote-settings-dummy/v1"'),
                     ("browser.region.network.url", '""'), ("browser.region.update.enabled", "false"),
                     ("network.dns.disablePrefetch", "true"), ("network.prefetch-next", "false"), ("network.http.speculative-parallel-limit", "0"),
                     ("devtools.console.stdout.chrome", "true"),
                     # NOTHING LEAVES THIS COMPUTER: every request that is not to 127.0.0.1 goes to a proxy that is not there
                     ("network.proxy.type", "1"), ("network.proxy.http", '"127.0.0.1"'), ("network.proxy.http_port", "9"),
                     ("network.proxy.ssl", '"127.0.0.1"'), ("network.proxy.ssl_port", "9"), ("network.proxy.socks", '""'),
                     ("network.proxy.no_proxies_on", '"127.0.0.1"'), ("network.proxy.allow_hijacking_localhost", "true"),
                     ("network.trr.mode", "5"), ("network.proxy.failover_direct", "false"),
                     ("eubrowser.eulock.fill", "true"), ("eubrowser.eulock.token", '"test-token"')] + list(prefs):
            f.write('user_pref("%s", %s);\n' % (k, v))
    # (who listens at eusafe's place is not looked at here: the stand-in is this test's Python, a real one a build of the caller's)
    env = dict(os.environ, EULOCK_SELFTEST_AGENT="*", EULOCK_BREACH_SELFTEST=result, EULOCK_BREACH_ORIGIN=standin.origin, EULOCK_BREACH_READY=ready, EULOCK_BREACH_DONE=done,
               EULOCK_BREACH_MODE=name if name in ("carry", "real") else "quiet", MOZ_HEADLESS="1", HOME=home, XDG_RUNTIME_DIR=run_dir,
               XDG_DATA_HOME=home + "/.local/share", XDG_CONFIG_HOME=home + "/.config", XDG_CACHE_HOME=home + "/.cache")
    for k in ("DBUS_SESSION_BUS_ADDRESS", "DISPLAY", "WAYLAND_DISPLAY", "EUBROWSER_LAUNCHER", "http_proxy", "https_proxy", "HTTP_PROXY", "HTTPS_PROXY", "all_proxy", "ALL_PROXY"): env.pop(k, None)
    p = start_engine(engine, profile, env, work, more=[("network.proxy.no_proxies_on", '"127.0.0.1"'), ("network.proxy.allow_hijacking_localhost", "true")], wait=False)
    try: said = p.communicate(timeout=240)[0]
    except subprocess.TimeoutExpired:
        os.killpg(p.pid, signal.SIGKILL); said = p.communicate()[0]
    if not os.path.exists(result):
        print(said.decode(errors="replace")[-6000:]); raise SystemExit("no result (%s): Firefox's output above" % name)
    r = json.load(open(result))
    if "error" in r: print(r["error"]); raise SystemExit(1)
    if os.environ.get("EULOCK_TEST_LOG"): print("\n".join(l for l in said.decode(errors="replace").splitlines() if "eusafe" in l.lower() or "Error" in l)[-4000:])
    return r, agent

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--engine", default=os.path.expanduser("~/.local/share/eubrowser/firefox"))
    ap.add_argument("--keep", action="store_true")
    ap.add_argument("--runtime", help="use the real eusafe listening in RUNTIME/eusafe/agent.sock")
    a = ap.parse_args()
    # copies left by earlier runs (each several hundred MB, in memory where /tmp is): those over two hours old go
    for old in glob.glob(os.path.join(tempfile.gettempdir(), "eulock-breach-test-*")):
        if time.time() - os.path.getmtime(old) > 7200: shutil.rmtree(old, ignore_errors=True)
    work = tempfile.mkdtemp(prefix="eulock-breach-test-")
    standin = StandIn()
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
        shutil.copy(os.path.join(HERE, "EulockBreachSelfTest.sys.mjs"), os.path.join(engine, "eubrowser-eulock"))
        pdf = os.path.join(HERE, "..", "..", "..", "scripts", "mozilla", "EuPdfSignatures.sys.mjs")
        if os.path.exists(pdf): shutil.copy(pdf, os.path.join(engine, "eubrowser-tabs"))
        open(os.path.join(engine, "eubrowser.cfg"), "w").write(open(os.path.join(LAYER, "eubrowser.cfg")).read() + """
// TEST ONLY (eulock_breach_test.py, on a copy of the engine).
(function () {
  try {
    var r = getenv("EULOCK_BREACH_SELFTEST");
    if (r) ChromeUtils.importESModule("resource://eubrowser-eulock/EulockBreachSelfTest.sys.mjs")
      .start(r, getenv("EULOCK_BREACH_ORIGIN"), getenv("EULOCK_BREACH_READY"), getenv("EULOCK_BREACH_DONE"), getenv("EULOCK_BREACH_MODE"));
  } catch (e) { Components.utils.reportError(e); }
})();
""")
        failures = []
        def check(ok, what):
            print(("  ok   " if ok else "  FAIL ") + what)
            if not ok: failures.append(what)

        if a.runtime:
            KNOWN.update({sha1("password"): 3861493, sha1("qwerty123"): 77})
            print("a real eusafe's check, carried by the layer's loop to the stand-in on this computer:")
            r, _ = run(engine, work, "real", standin, runtime=a.runtime)
            seen = standin.seen
            check(r.get("real") == REAL and r.get("standIn") == standin.origin + "/range/5BAA6", "the one address; the stand-in named before eusafe's check was on")
            check(r.get("loopDone") is True, "eusafe said it had its answers")
            check(bool(seen) and all(s["method"] == "GET" and re.fullmatch(r"/range/[0-9A-F]{5}", s["path"]) and s["headers"].get("add-padding") == "true"
                                     and "cookie" not in s["headers"] and "referer" not in s["headers"] for s in seen),
                  "the server was only asked GET /range/<five hex>, padded, with no cookie and no referrer (%s)" % [s["path"] for s in seen])
            print("FETCHED " + " ".join(s["path"][7:] for s in seen))
            print("PASS" if not failures else "FAILED: %d" % len(failures))
            sys.exit(1 if failures else 0)
        print("a paired eubrowser, the check on in (the stand-in) eusafe:")
        r, agent = run(engine, work, "carry", standin)
        check(r.get("host") == "api.pwnedpasswords.com" and r.get("real") == REAL and r.get("stillReal") == REAL,
              "the one address is %s, built from a constant (compared as text; never fetched)" % REAL)
        check(r.get("refusedShapes") is True, "whatever is not five capital hex characters gives no address at all")
        check(r.get("refusedOrigins") is True, "the test's stand-in can only be http://127.0.0.1:<port>: every other origin is refused and changes nothing")
        check(r.get("standIn") == standin.origin + "/range/5BAA6", "the stand-in on this computer was named (%s)" % r.get("standIn"))
        g = r.get("good") or {}
        check(g.get("ok") is True and g.get("size") == len(rows("00001")) and rows("00001").startswith(g.get("head", "x")), "a range answer comes back as the text it is (%s)" % g)
        rd = r.get("redirect") or {}
        check(rd.get("ok") is False and not standin.elsewhere, "a redirect is an error and the place it points to is never asked (%s; asked there: %s)" % (rd, standin.elsewhere))
        check((r.get("endless") or {}).get("ok") is False and "larger" in r["endless"].get("error", ""), "an answer without end is dropped at 256 KB (%s)" % r.get("endless"))
        check((r.get("hugeSaid") or {}).get("ok") is False and "larger" in r["hugeSaid"].get("error", ""), "an answer that says it is 50 MB is dropped unread (%s)" % r.get("hugeSaid"))
        check((r.get("slow") or {}).get("ok") is False and "did not answer" in r["slow"].get("error", "") and 1500 < r.get("slowMs", 0) < 6000,
              "a slow answer is given up at its time (%s after %s ms)" % (r.get("slow"), r.get("slowMs")))
        check((r.get("status500") or {}).get("error") == "the service answered 500", "a 500 is said as that (%s)" % r.get("status500"))
        check((r.get("notText") or {}).get("ok") is False and "not text" in r["notText"].get("error", ""), "bytes that are no text are refused (%s)" % r.get("notText"))
        ab = r.get("atBound") or {}
        check(ab.get("ok") is True and ab.get("size") == 256 * 1024 == r.get("maxBody"), "an answer of exactly 256 KB is taken (%s)" % {k: ab.get(k) for k in ("ok", "size", "error")})
        check(all("nothing was fetched" in x for x in r.get("notFetched") or ["x"]), "asked by hand for what is no beginning: nothing is fetched (%s)" % r.get("notFetched"))

        # every request the stand-in server saw, from the hand-made fetches and from the loop
        seen = standin.seen
        check(bool(seen) and all(s["method"] == "GET" and re.fullmatch(r"/range/[0-9A-F]{5}", s["path"]) for s in seen),
              "the server was only ever asked GET /range/<five hex> (%d requests; others: %s)" % (len(seen), [s["path"] for s in seen if not re.fullmatch(r"/range/[0-9A-F]{5}", s["path"])]))
        check(all(s["headers"].get("add-padding") == "true" for s in seen), "every request asks for padding")
        bad = [(s["path"], k) for s in seen for k in ("cookie", "referer", "authorization", "origin") if k in s["headers"]]
        check(not bad and r.get("cookies") == 0 and any(s["path"] == "/range/AAAA8" for s in seen),
              "no cookie (a cookie the server set is neither kept nor sent back), no referrer, no login (%s; cookies kept: %s)" % (bad, r.get("cookies")))
        uas = {s["headers"].get("user-agent", "") for s in seen}
        check(len(uas) == 1 and all(u.startswith("Mozilla/5.0") and "eusafe" not in u.lower() and "eubrowser" not in u.lower() for u in uas),
              "the User-Agent is the browser's own and names neither eusafe nor eubrowser (%s)" % uas)
        named = [s["path"] for s in seen if any("eusafe" in v.lower() or "eulock" in v.lower() for v in s["headers"].values())]
        check(not named, "no header names eusafe")
        check(r.get("inHistory") is False, "nothing of it is in the browser's history")
        extra = [p for p in r.get("prefs") or ["?"] if p not in ("breach", "fill", "token", "suggest", "forms", "paired", "formsOk", "stoodDown", "keepOwn", "passkeys", "lastSeen")]   # (the filling's own, not the check's)
        check(not extra, "and it left no setting of its own behind (eubrowser.eulock.*: %s)" % r.get("prefs"))

        # the loop
        work_asked = [h for h in agent.heard if h.get("op") == "breachWork"]
        check(r.get("loopDone") is True and len(work_asked) >= 1 and all(h.get("token") == "test-token" and h.get("wait") is True for h in work_asked),
              "the layer's loop asked the stand-in eusafe for work, with its token (%d askings)" % len(work_asked))
        ans = agent.answers
        check([x.get("prefix") for x in ans] == GOOD + ["AAAA5"] and all(x.get("job") == "job-1" for x in ans),
              "it answered exactly the five things that were five capital hex characters, in order; the eleven others were neither fetched nor answered (%s)" % [x.get("prefix") for x in ans])
        check(all(x.get("body") == rows(x["prefix"]) and "error" not in x for x in ans[:4]), "each answer handed back is what the server said, whole and unchanged")
        check(ans and ans[-1].get("error") == "the service answered 500" and "body" not in ans[-1], "what could not be fetched is handed back as words (%s)" % (ans[-1].get("error") if ans else None))
        loop_paths = [s["path"] for s in seen if s["path"] in ["/range/" + p for p in GOOD]]
        check(sorted(loop_paths) == sorted("/range/" + p for p in GOOD), "…and fetched each of the four once (%s)" % loop_paths)
        check(not [h for h in agent.heard if h.get("op") not in ("status", "breachWork", "breachAnswer")], "it asked eusafe nothing else")

        print("a browser eusafe did not allow:")
        before = len(standin.seen)
        r2, agent2 = run(engine, work, "unpaired", standin, paired=False)
        check(r2.get("real") == REAL and not [h for h in agent2.heard if h.get("op", "").startswith("breach")] and len(standin.seen) == before,
              "it never asks eusafe for work, and nothing is fetched (asked: %s)" % sorted({h.get("op") for h in agent2.heard}))

        print("\"No known-breach check for eusafe\":")
        r3, agent3 = run(engine, work, "switched-off", standin, prefs=[("eubrowser.eulock.breach", "false")])
        check(any(h.get("op") == "status" for h in agent3.heard) and not [h for h in agent3.heard if h.get("op", "").startswith("breach")] and len(standin.seen) == before,
              "paired and filling, it never asks eusafe for that work, and nothing is fetched (asked: %s)" % sorted({h.get("op") for h in agent3.heard}))

        print("PASS" if not failures else "FAILED: %d" % len(failures))
        sys.exit(1 if failures else 0)
    finally:
        standin.stop()
        if not a.keep: shutil.rmtree(work, ignore_errors=True)
        else: print("kept:", work)

if __name__ == "__main__":
    main()
