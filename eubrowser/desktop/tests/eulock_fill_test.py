#!/usr/bin/env python3
"""End-to-end test of eubrowser's eusafe filling, in a real (headless) Firefox.

Lays the layer onto a COPY of the installed engine (your eubrowser install
and profile are never touched), serves a test login page on 127.0.0.1, and
plays eusafe with a fake agent on the socket that answers the bridge
protocol (the real one is tested by eusafe-desktop's BridgeTest). Then:

  1. switch ON:  toolbar button + Ctrl+\\ exist, the list opens under the
     focused username box, choosing the login fills the page, and changing
     the password then signing in shows the save bar, whose Save reaches eusafe;
  2. suggested passwords (a sign-up page whose boxes take 16 characters):
     the suggestion shows under the new-password box, shaped by maxlength;
     Fill holds it in eusafe, fills the box and its "again" box, and the
     "Save it as a login?" bar shows right then; the list opened again shows
     the held password (said, and shown when asked), not a new one; "Make
     another", shorter, no symbols, Fill: held again, the same bar again,
     whose yes reaches eusafe with the username typed on the page;
  3. "No password suggestions from eusafe": logins as before, no suggestion;
  4. Firefox's own password manager stands down while eusafe's filling is in
     use (switch on AND paired): its offer to save, its filling, its own
     password suggestion and the Relay offer are off; a setting the person
     changes meanwhile is left theirs; unpaired, kept by choice, or switched
     off, each is back as it was (an earlier value of the person's included);
     a browser that is not paired never has them touched;
  5. switch OFF: no button, no key, no list — eubrowser is plain Firefox.

    python3 eubrowser/desktop/tests/eulock_fill_test.py [--engine DIR] [--keep]

With --runtime DIR it talks to a REAL eusafe listening in DIR/eusafe/agent.sock
instead of the fake (eusafe-desktop's EubrowserEndToEndTest does this), runs
only the switch-ON pass, and prints the page's URL so the caller can check
what eusafe now holds.
"""
import argparse, http.server, json, os, secrets, shutil, socket, string, subprocess, sys, tempfile, threading, time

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

# A sign-up: a username already typed, a new password and "again", each taking 16 characters at most.
# After the first fill the page takes the focus away and gives it back, as a person clicking back into the box.
SIGNUP = b"""<!doctype html><title>loading</title>
<form method="get" action="/done">
  <input id="user" name="username" autocomplete="username" value="newuser">
  <input id="new" name="new" type="password" autocomplete="new-password" maxlength="16">
  <input id="again" name="again" type="password" autocomplete="new-password" maxlength="16">
  <button>Create</button>
</form>
<script>
const n = document.getElementById("new"), a = document.getElementById("again");
let fills = 0;
function report() {
  if (!n.value || a.value !== n.value) return;
  fills++;
  document.title = "made" + fills + ":" + n.value + "|" + a.value;
  if (fills === 1) setTimeout(() => { n.blur(); setTimeout(() => n.focus(), 400); }, 2500);
}
n.addEventListener("input", report); a.addEventListener("input", report);
document.title = "ready";
setTimeout(() => n.focus(), 600);
</script>"""

SYMBOLS = "!#$%&*+-=?@^_~"

class Page(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        body = PAGE if self.path.startswith("/login") else SIGNUP if self.path.startswith("/signup") else b"<title>done</title>signed in"
        self.send_response(200); self.send_header("Content-Type", "text/html"); self.end_headers(); self.wfile.write(body)
    def log_message(self, *a): pass

def fake_agent(path, seen):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    s = socket.socket(socket.AF_UNIX); s.bind(path); s.listen(8)
    # A STAND-IN for eusafe's suggestions (the real rules are eusafe-core's, tested there and in BridgeTest):
    # it makes a password of the asked length inside the box's maxlength, and holds what "hold" names.
    made = {"cands": {}, "held": None, "earlier": 0}
    def suggest(req):
        a = {"ok": True, "host": "127.0.0.1"}
        h = made["held"]
        if h: a["held"] = {"id": h["id"], "at": h["at"], "length": len(h["password"]), "earlier": made["earlier"]}
        if not req.get("make"): return a
        top = req["max"] if isinstance(req.get("max"), int) and req["max"] > 0 else 64
        length = req.get("length", 20) if req.get("adjusted") else 20
        length = max(min(8, top), min(length, top))
        symbols = bool(req.get("symbols", True)) if req.get("adjusted") else True
        letters = string.ascii_letters + string.digits + (SYMBOLS if symbols else "")
        pw = "".join(secrets.choice(letters) for _ in range(length))
        if symbols: pw = pw[:-1] + "#"
        cid = "c%d" % (len(made["cands"]) + 1)
        made["cands"][cid] = pw
        a["candidate"] = {"id": cid, "password": pw, "length": length, "upper": True, "digits": True, "symbols": symbols,
                          "min": min(8, top), "max": top, "free": {"upper": True, "digits": True, "symbols": True},
                          "note": "This site takes at most %d characters." % top if top < 64 else "", "remembered": False}
        return a
    def hold(req):
        pw = made["cands"].get(req.get("id"))
        if pw is None: return {"ok": False, "error": "no-such-suggestion"}
        if made["held"] and made["held"]["password"] != pw: made["earlier"] += 1
        made["held"] = {"id": "h1", "password": pw, "at": int(time.time() * 1000)}
        return {"ok": True, "held": {"id": "h1", "at": made["held"]["at"], "length": len(pw)},
                "logins": [{"id": "e1", "title": "Test site", "user": "me", "totp": False, "matches": True}]}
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
            elif op == "status": a = {"ok": True, "enabled": True, "locked": False, "paired": req.get("token") == "test-token", "offerSave": True, "inline": True, "suggest": True}
            elif op == "logins": a = {"ok": True, "host": "127.0.0.1", "items": [{"id": "e1", "title": "Test site", "user": "me", "totp": False, "matches": True}]}
            elif op == "secret": a = {"ok": True, "user": "me", "password": "pw-123", "totp": ""}
            elif op == "check": a = {"ok": True, "update": "Test site"}
            elif op == "save": a = {"ok": True, "saved": "updated"}
            elif op == "suggest": a = suggest(req)
            elif op == "hold": a = hold(req)
            elif op == "held": a = {"ok": True, "password": made["held"]["password"], "at": made["held"]["at"]} if made["held"] and req.get("id") == "h1" else {"ok": False, "error": "no-such-password"}
            elif op == "keep": a = {"ok": True, "saved": "added"}
            else: a = {"ok": False, "error": "unknown"}
            c.sendall((json.dumps(a) + "\n").encode()); c.close()
    threading.Thread(target=serve, daemon=True).start()
    return s

def run(engine, work, on, real_runtime=None, port=0, suggest=True, token="test-token"):
    seen = []
    tag = on
    on = bool(on)
    if real_runtime:
        runtime, agent = real_runtime, None
    else:
        runtime = os.path.join(work, "run-%s" % tag); os.makedirs(runtime)
        agent = fake_agent(os.path.join(runtime, "eusafe", "agent.sock"), seen)
    srv = http.server.ThreadingHTTPServer(("127.0.0.1", port), Page)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    profile = os.path.join(work, "profile-%s" % tag); os.makedirs(profile)
    with open(os.path.join(profile, "user.js"), "w") as f:
        f.write('user_pref("eubrowser.eulock.fill", %s);\n' % ("true" if on else "false"))
        f.write('user_pref("eubrowser.eulock.token", "%s");\n' % token)
        # the person had switched Firefox's own password suggestion off before eusafe: an earlier value to put back
        f.write('user_pref("signon.generation.enabled", false);\n')
        if not suggest: f.write('user_pref("eubrowser.eulock.suggest", false);\n')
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
    result = os.path.join(work, "result-%s.json" % tag)
    env = dict(os.environ, XDG_RUNTIME_DIR=runtime, EULOCK_SELFTEST=result,
               EULOCK_SELFTEST_URL="http://127.0.0.1:%d/login" % srv.server_address[1], MOZ_HEADLESS="1",
               EULOCK_SELFTEST_MODE="unpaired" if token != "test-token" else "")
    p = subprocess.run([os.path.join(engine, "firefox"), "--headless", "--no-remote", "--profile", profile],
                       env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=300)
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
        # a staged engine update is left out of the COPY: applied at its start it replaces the folder, this
        # test's module with it, and the run hangs (as mirror_test.py and saved_pdf_test.py found, 2026-12-14)
        shutil.copytree(a.engine, engine, symlinks=True, ignore=lambda d, names: [n for n in names if d == a.engine and n in ("updated", "updates", "active-update.xml")])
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

        def split(title, n):
            """ "made<n>:<new>|<again>" -> (new, again) """
            head = "made%d:" % n
            if not (title or "").startswith(head): return None, None
            new, _, again = title[len(head):].partition("|")
            return new, again

        def check_suggest(r):
            """What both the stand-in and the real eusafe must show (the page's boxes take 16 characters)."""
            first = r.get("suggested") or ""
            check(r.get("suggestInline") and len(first) > 0, "a suggestion shows under the new-password box")
            check(len(first) == 16, "the box's maxlength shapes it: 16 characters, not the usual 20 (%d)" % len(first))
            check(r.get("controls") == {"fill": True, "copy": True, "another": True, "range": True, "shorter": True, "longer": True, "symbols": True, "more": True},
                  "it carries its controls: fill, copy, another, length, symbols, More (%s)" % r.get("controls"))
            check(r.get("moreSets") == ["upper", "digits"] or r.get("moreSets") == ["symbols", "upper", "digits"], "More opens capitals and digits (%s)" % r.get("moreSets"))
            new, again = split(r.get("made1"), 1)
            check(new == first and again == first, "Fill puts it in the box and in its \"again\" box (%s)" % r.get("made1"))
            check("Save it as a login" in (r.get("keepLabel1") or ""), "the offer to save shows right then (%r)" % r.get("keepLabel1"))
            check(r.get("heldInline"), "the list opened again shows the held password, not a new one")
            check(first not in (r.get("heldHidden") or first) and "\u2022" in (r.get("heldHidden") or ""), "hidden until asked for (%r)" % r.get("heldHidden"))
            check(r.get("heldShown") == first, "Show gives THAT password")
            another = r.get("another") or ""
            check(len(another) == 16 and another != first, "Make another makes another")
            adjusted = r.get("adjusted") or ""
            check(len(adjusted) == 14 and not any(c in SYMBOLS for c in adjusted), "shorter twice and symbols off: 14 characters, no symbols (%r)" % adjusted)
            check(r.get("adjustedLabel") == "14 characters", "the length is said (%r)" % r.get("adjustedLabel"))
            new, again = split(r.get("made2"), 2)
            check(new == adjusted and again == adjusted, "Fill puts the adjusted one in both boxes (%s)" % r.get("made2"))
            check("Save it as a login" in (r.get("keepLabel2") or ""), "the same offer, right then, for the adjusted one (%r)" % r.get("keepLabel2"))
            check(any("Save as a login" in b for b in r.get("keepButtons2") or []), "with its yes (%s)" % r.get("keepButtons2"))
            return first, adjusted

        def check_standing(r):
            if r.get("standError"): print(r["standError"])
            v = lambda o, k: (o or {}).get(k, {}).get("value")
            s = lambda o, k: (o or {}).get(k, {}).get("set")
            a = r.get("ownInUse")
            check(a and a["stood"] and v(a, "remember") is False and v(a, "autofill") is False and v(a, "generation") is False and v(a, "relay") == "disabled",
                  "in use (on and paired): its offer to save, filling, suggestion and Relay offer are off (%s)" % a)
            b = r.get("ownTheirs")
            check(b and v(b, "autofill") is True and v(b, "remember") is False, "a setting the person changes meanwhile is not set again")
            c = r.get("ownUnpaired")
            check(c and not c["stood"] and v(c, "remember") is True and not s(c, "remember") and v(c, "relay") == "available" and not s(c, "relay"),
                  "no longer paired: back as they were (%s)" % c)
            check(c and v(c, "generation") is False and s(c, "generation"), "an earlier value of the person's own is what comes back (their suggestion stays off)")
            check(c and v(c, "autofill") is True, "and what they changed meanwhile is left as they set it")
            d = r.get("ownAgain")
            check(d and d["stood"] and v(d, "remember") is False and v(d, "autofill") is False, "paired again: stands down again")
            e = r.get("ownKept")
            check(e and not e["stood"] and v(e, "remember") is True and v(e, "generation") is False and s(e, "generation"), "\"Keep eubrowser's own password saving too\": back as they were")
            f = r.get("ownAgain2")
            check(f and f["stood"] and v(f, "remember") is False, "that choice undone: stands down again")
            g = r.get("ownOff")
            check(g and not g["stood"] and v(g, "remember") is True and not s(g, "remember") and v(g, "generation") is False and s(g, "generation")
                  and v(g, "relay") == "available", "the filling switched off: back as they were (%s)" % g)

        if a.runtime:
            r, _ = run(engine, work, True, a.runtime, a.port)
            if "error" in r: print(r["error"]); raise SystemExit(1)
            check(r.get("widgetLater") and r.get("keyLater"), "toolbar button and Ctrl+\\ are there")
            check(r.get("inline"), "the list opens under the focused username box")
            check(any("Test site" in x for x in r.get("rows", [])), "the menu lists eusafe's login (%s)" % r.get("rows"))
            check(r.get("filledTitle") == "filled:me|pw-123", "choosing it fills the page (%s)" % r.get("filledTitle"))
            check("eusafe" in (r.get("saveLabel") or ""), "the save bar shows (%r)" % r.get("saveLabel"))
            if r.get("suggestError"): print(r["suggestError"])
            first, adjusted = check_suggest(r)
            check_standing(r)
            print("MADE %s %s" % (first, adjusted))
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

        print("suggested passwords:")
        if r.get("suggestError"): print(r["suggestError"])
        first, adjusted = check_suggest(r)
        holds = [q for q in seen if q.get("op") == "hold"]
        asks = [q for q in seen if q.get("op") == "suggest" and q.get("make")]
        check(len(holds) == 2 and holds[0].get("id") != holds[1].get("id"), "each Fill is held in eusafe (%s)" % [h.get("id") for h in holds])
        fill_at = [i for i, q in enumerate(seen) if q.get("op") == "hold"]
        check(all(q.get("max") == 16 for q in asks), "eusafe is told what the box takes (maxlength 16)")
        check(any(q.get("adjusted") and q.get("length") == 14 and q.get("symbols") is False for q in asks), "and what was set on the suggestion")
        check(not any(q.get("op") == "held" for q in seen[:fill_at[0]] if fill_at) and sum(1 for q in seen if q.get("op") == "held") == 1,
              "the held password travels only when asked for (Show)")
        keeps = [q for q in seen if q.get("op") == "keep"]
        check(len(keeps) == 1 and keeps[0].get("id") == "h1" and keeps[0].get("user") == "newuser" and not keeps[0].get("into"),
              "its yes reaches eusafe with the username on the page (%s)" % keeps)
        check(not any(first and first in json.dumps(q) or adjusted and adjusted in json.dumps(q) for q in seen if q.get("op") != "check" and q.get("op") != "save"),
              "the browser never sends a suggested password back: eusafe is told which, by its id")

        print("Firefox's own password manager stands down:")
        check_standing(r)
        r2, seen2 = run(engine, work, "unpaired", token="another-token")
        if "error" in r2: print(r2["error"]); raise SystemExit(1)
        o = r2.get("own") or {}
        check(any(q.get("op") == "status" for q in seen2) and o and not o["stood"] and o["remember"] == {"value": True, "set": False} and o["autofill"] == {"value": True, "set": False}
              and o["generation"] == {"value": False, "set": True} and o["relay"] == {"value": "available", "set": False},
              "a browser that is not paired never has them touched (%s)" % o)

        print("\"No password suggestions from eusafe\":")
        r, seen = run(engine, work, "nosuggest", suggest=False)
        if "error" in r: print(r["error"]); raise SystemExit(1)
        check(r.get("filledTitle") == "filled:me|pw-123", "logins are filled as before (%s)" % r.get("filledTitle"))
        check(not r.get("suggestInline") and not r.get("suggested"), "no suggestion under the new-password box")
        check(not any(q.get("op") in ("hold", "held", "keep") or (q.get("op") == "suggest" and q.get("make")) for q in seen),
              "eusafe is never asked to make one (only whether it holds one for the site)")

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
