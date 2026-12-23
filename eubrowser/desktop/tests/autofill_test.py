#!/usr/bin/env python3
"""End-to-end test of eubrowser's gentler form filling (layer/autofill), in a real headless
Firefox, on a COPY of the engine with a temporary profile (never your install or profile).
Runs twice: with the layer on, and with "Firefox's own form filling" (the control, which
shows the overwriting the layer is for). A third run takes one hook away: stock filling, logged.

    python3 eubrowser/desktop/tests/autofill_test.py [--engine DIR] [--keep]
"""
import argparse, http.server, json, os, shutil, subprocess, sys, tempfile, threading
from own_home import own_home, no_way_out
HERE = os.path.dirname(os.path.abspath(__file__)); LAYER = os.path.join(HERE, "..", "layer")

def page(mirror):
    return ("""<!doctype html><meta charset=utf-8><title>loading</title><form>
<input id=name autocomplete=name><input id=street autocomplete=street-address>
<input id=city autocomplete=address-level2><input id=zip autocomplete=postal-code>
<select id=country autocomplete=country><option value=US>United States<option value=FR>France<option value=DE>Germany</select>
<input id=tel autocomplete=tel><input id=mail autocomplete=email></form><script>
if (%s) document.addEventListener("input", e => e.target.setAttribute("value", e.target.value));
document.title = "ready";</script>""" % ("true" if mirror else "false")).encode()

class H(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        b = page("mirror" in self.path)
        self.send_response(200); self.send_header("Content-Type", "text/html"); self.end_headers(); self.wfile.write(b)
    def log_message(self, *a): pass

def run(engine, work, name, gentle=True, broken=False):
    srv = http.server.ThreadingHTTPServer(("127.0.0.1", 0), H)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    prof = os.path.join(work, "p-" + name); os.makedirs(prof)
    prefs = {"eubrowser.autofill.gentle": gentle, "extensions.formautofill.addresses.supported": "on",
             "extensions.formautofill.addresses.enabled": True, "browser.aboutwelcome.enabled": False,
             "browser.startup.upgradeDialog.enabled": False, "trailhead.firstrun.didSeeAboutWelcome": True,
             "browser.startup.homepage_override.mstone": "ignore", "startup.homepage_welcome_url": "", "browser.startup.page": 0,
             "browser.newtabpage.activity-stream.asrouter.providers.onboarding": "", "messaging-system.rsexperimentloader.enabled": False,
             "app.update.disabledForTesting": True, "browser.shell.checkDefaultBrowser": False, "ui.popup.disable_autohide": True,
             "devtools.console.stdout.chrome": True, "devtools.console.stdout.content": True, "security.notification_enable_delay": 0}
    with open(os.path.join(prof, "user.js"), "w") as f:
        for k, v in prefs.items(): f.write("user_pref(%s, %s);\n" % (json.dumps(k), json.dumps(v)))
        for k, v in no_way_out(): f.write('user_pref("%s", %s);\n' % (k, v))
    child = os.path.join(engine, "eubrowser-autofill", "EubrowserAutofillChild.sys.mjs")
    src = open(os.path.join(LAYER, "autofill", "EubrowserAutofillChild.sys.mjs")).read()
    open(child, "w").write(src.replace('"previewFields", "getField', '"previewFieldsGone", "getField') if broken else src)
    result = os.path.join(work, name + ".json")
    env = dict(os.environ, HOME=os.path.join(work, "home"), AUTOFILL_SELFTEST=result, MOZ_HEADLESS="1", TMPDIR=work,
               AUTOFILL_SELFTEST_URL="http://127.0.0.1:%d" % srv.server_address[1])
    os.makedirs(env["HOME"], exist_ok=True)
    own_home(env, work)
    env.pop("EUBROWSER_LAUNCHER", None)
    p = subprocess.run([os.path.join(engine, "firefox"), "--headless", "--no-remote", "--profile", prof], env=env,
                       stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=240)
    srv.shutdown()
    log = p.stdout.decode(errors="replace")
    if not os.path.exists(result): print(log[-4000:]); raise SystemExit("no result")
    r = json.load(open(result)); r["log"] = log
    if os.environ.get("AUTOFILL_TEST_LOG"): print(json.dumps({k: v for k, v in r.items() if k != "log"}, indent=1)); print("\n".join(l for l in log.splitlines() if "eubrowser" in l)[-3000:])
    return r

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--engine", default=os.path.expanduser("~/.local/share/eubrowser/firefox"))
    ap.add_argument("--keep", action="store_true")
    a = ap.parse_args()
    # copies left by earlier runs (each ~350 MB, in memory where /tmp is): those over two hours old go
    for _old in __import__("glob").glob(os.path.join(tempfile.gettempdir(), "autofill-test-*")):
        if __import__("time").time() - os.path.getmtime(_old) > 7200: __import__("shutil").rmtree(_old, ignore_errors=True)
    work = tempfile.mkdtemp(prefix="autofill-test-")
    fails = []
    def check(ok, what):
        print(("  ok   " if ok else "  FAIL ") + what)
        if not ok: fails.append(what)
    try:
        engine = os.path.join(work, "firefox")
        # a staged engine update is left out of the COPY: applied at its start it replaces the folder, this
        # test's module with it, and the run ends with no result (as eulock_fill_test.py; found here 2026-12-15)
        shutil.copytree(a.engine, engine, symlinks=True, ignore=lambda d, names: [n for n in names if d == a.engine and n in ("updated", "updates", "active-update.xml")])
        shutil.copy(os.path.join(LAYER, "autoconfig.js"), os.path.join(engine, "defaults", "pref", "autoconfig.js"))
        mod = os.path.join(engine, "eubrowser-autofill"); shutil.rmtree(mod, ignore_errors=True); shutil.copytree(os.path.join(LAYER, "autofill"), mod)
        shutil.copy(os.path.join(HERE, "AutofillSelfTest.sys.mjs"), mod)
        open(os.path.join(engine, "eubrowser.cfg"), "w").write(open(os.path.join(LAYER, "eubrowser.cfg")).read() + """
(function () { try { var r = getenv("AUTOFILL_SELFTEST");
  if (r) ChromeUtils.importESModule("resource://eubrowser-autofill/AutofillSelfTest.sys.mjs").start(r, getenv("AUTOFILL_SELFTEST_URL"));
} catch (e) { Components.utils.reportError(e); } })();
""")
        print("layer on:")
        r = run(engine, work, "on")
        if "error" in r: print(r["error"]); fails.append("error")
        p = r.get("plain", {})
        check(any("Only the address" in x for x in r.get("rows", [])) and any("Only this field" in x for x in r["rows"]) and any(x.startswith("● Everything empty") for x in r["rows"]), "the list offers how much to fill (%s)" % r.get("rows"))
        check(p.get("name") == "Someone Else", "a typed name stays (%s)" % p.get("name"))
        check(p.get("country") == "DE", "a drop-down the person set stays (%s)" % p.get("country"))
        check(p.get("street") == "9 Beta Street" and p.get("city") == "Lyon" and p.get("zip") == "69001" and p.get("mail") == "john@example.org", "the empty fields are filled")
        check("name" not in r.get("previewPlain", {"name": 1}) and "city" in r.get("previewPlain", {}), "the preview shows what will be filled, no more (%s)" % r.get("previewPlain"))
        check(any("Undo" in x for x in r.get("rowsFilled", [])), "a filled field offers Undo (%s)" % r.get("rowsFilled"))
        u = r.get("undone", {})
        check(u and u["name"] == "Someone Else" and u["country"] == "DE" and not any(u[k] for k in ("street", "city", "zip", "tel", "mail")), "Undo puts every field back (%s)" % u)
        check(r.get("mirror", {}).get("name") == "Someone Else" and r["mirror"]["city"] == "Lyon", "a typed name stays on a page that mirrors value= (%s)" % r.get("mirror"))
        check(r.get("first", {}).get("city") == "Paris", "first fill")
        s = r.get("second", {})
        check(s.get("name") == "Jane Doe" and s.get("mail") == "jane@example.org" and s.get("street") == "9 Beta Street" and s.get("city") == "Lyon", "another address replaces the address only (%s)" % s)
        g = r.get("group", {})
        check(g and g["street"] and g["city"] == "Lyon" and not g["name"] and not g["mail"], "only the address (%s)" % g)
        f = r.get("field", {})
        check(f and f["street"] and not f["city"] and not f["name"], "only this field (%s)" % f)
        check(r.get("reopened_group") and r.get("reopened_field"), "the list comes back after choosing how much")
        print("Firefox's own (control):")
        c = run(engine, work, "off", gentle=False)
        check("error" not in c and not any("Only" in x or "Undo" in x for x in c.get("rows", []) + c.get("rowsFilled", [])), "no rows of ours")
        check(c.get("mirror", {}).get("name") == "John Roe", "stock really overwrites the typed name on a mirroring page (%s)" % c.get("mirror", {}).get("name"))
        check(c.get("second", {}).get("name") == "John Roe", "stock really overwrites the first fill's name (%s)" % c.get("second", {}).get("name"))
        print("a hook gone (as after an update):")
        b = run(engine, work, "broken", broken=True)
        check("error" not in b and b.get("plain", {}).get("street") == "9 Beta Street" and not any("Only" in x for x in b.get("rows", [])), "stock filling")
        check("form filling is Firefox's own" in b["log"], "and a line saying so")
        print("PASS" if not fails else "FAILED: %d" % len(fails))
        sys.exit(1 if fails else 0)
    finally:
        if not a.keep: shutil.rmtree(work, ignore_errors=True)
        else: print("kept:", work)

if __name__ == "__main__": main()
