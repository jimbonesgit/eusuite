#!/usr/bin/env python3
"""eubrowser refuses the cookie boxes it knows, and only refuses: a real (headless) Firefox against stand-in pages.

Lays the layer onto a COPY of the installed engine with a temporary profile (your eubrowser install and profile are
never touched) and opens made-up pages served from 127.0.0.1 under made-up *.localhost names. Each page carries a
consent box built after the markup the rules describe for a real platform (OneTrust, Cookiebot, Didomi,
Usercentrics, Quantcast, Klaro, consentmanager, Sourcepoint in a frame, the WordPress "cookie law info" bar), with
an accept and a refuse button that tell the stand-in server when they are pressed and how. Three runs: as it comes
(on), with the switch "Leave cookie boxes to me" (the take-out: nothing is pressed), and nothing else.

    python3 eubrowser/desktop/tests/cookies_test.py [--engine DIR] [--keep]

NO REAL SITE IS OPENED and no consent platform is contacted: this proves the reader, the rules' shape and the rules
that must hold, not that a rule still fits the real box it was written for. Whatever else the browser asks for goes
to a proxy that is not there (own_home.no_way_out).
"""
import argparse, json, os, shutil, sys, tempfile, threading, urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from own_home import start_engine, copy_engine, still_laid

HERE = os.path.dirname(os.path.abspath(__file__))
LAYER = os.path.join(HERE, "..", "layer")
SEEN = []

# what every stand-in page has: say(what) tells the server which button was pressed, whether the press was a trusted
# one, and whether the page counts it as the person's own act
HEAD = """<!doctype html><meta charset="utf-8"><title>%s</title><script>
function say(what, e) { fetch('/pressed?page=%s&host=' + location.host + '&what=' + what + '&trusted=' + (e ? e.isTrusted : 'none') + '&active=' + navigator.userActivation.isActive); }
function gone(id) { var b = document.getElementById(id); if (b) b.remove(); }
</script><p>made-up page</p>
"""
OT = """<div id="onetrust-consent-sdk"><div id="onetrust-banner-sdk" style="position:fixed;bottom:0">we value your privacy
%s</div></div><style id="onetrust-style"></style>"""
OT_ACCEPT = """<button id="onetrust-accept-btn-handler" onclick="say('accept', event); gone('onetrust-consent-sdk')">Accept all</button>"""
OT_REJECT = """<button id="onetrust-reject-all-handler" onclick="say('reject', event); gone('onetrust-consent-sdk')">Reject all</button>"""
LONG = """<p style="height: 4000px">long</p><div id="gdpr_area" style="position:fixed;inset:0"><div class="gdpr_area_inner">cookies <button class="gdpr_btn_agree" onclick="say('accept', event)">OK</button></div></div>"""
PAGES = {
    "plain": "",
    "onetrust": OT % (OT_ACCEPT + OT_REJECT),
    "onetrust-late": "<script>setTimeout(function () { document.body.insertAdjacentHTML('beforeend', %s); }, 1800);</script>" % json.dumps(OT % (OT_ACCEPT + OT_REJECT)),
    "onetrust-acceptonly": OT % OT_ACCEPT,
    "onetrust-close": OT % (OT_ACCEPT + """<button class="onetrust-close-btn-handler" onclick="say('reject', event); gone('onetrust-consent-sdk')">Continue without accepting</button>"""),
    "onetrust-closeplain": OT % (OT_ACCEPT + """<button class="onetrust-close-btn-handler" onclick="say('accept', event); gone('onetrust-consent-sdk')">Confirm my choices</button>"""),
    "onetrust-settings": """<div id="onetrust-consent-sdk"><div id="onetrust-banner-sdk" style="position:fixed;bottom:0">
<button id="onetrust-accept-btn-handler" onclick="say('accept', event)">Accept all</button>
<button id="onetrust-pc-btn-handler" onclick="document.getElementById('onetrust-pc-sdk').style.display='block'">Cookie settings</button></div>
<div id="onetrust-pc-sdk" style="display:none">
<input type="checkbox" class="category-switch-handler" checked><input type="checkbox" class="category-switch-handler" checked><input type="checkbox" class="category-switch-handler">
<button id="accept-recommended-btn-handler" onclick="say('accept', event)">Allow all</button>
<button class="save-preference-btn-handler" onclick="say('save-with-' + document.querySelectorAll('.category-switch-handler:checked').length + '-on', event); gone('onetrust-consent-sdk')">Confirm my choices</button></div></div><style id="onetrust-style"></style>""",
    "trap": OT % (OT_ACCEPT + """<button id="onetrust-reject-all-handler" onclick="var w = window.open('/plain', '_blank'); say(w ? 'opened-a-window' : 'no-window', event)">Reject all</button>"""),
    "cookiebot": """<script id="Cookiebot">window.Cookiebot = { hasResponse: false, dialog: { visible: true }, declined: false,
  withdraw: function () { say('api-withdraw'); this.hasResponse = true; this.declined = true; }, hide: function () { gone('CybotCookiebotDialog'); } };</script>
<div id="CybotCookiebotDialog" style="position:fixed;bottom:0"><button id="CybotCookiebotDialogBodyButtonAccept" onclick="say('accept', event)">Allow all</button>
<button id="CybotCookiebotDialogBodyButtonDecline" onclick="say('reject', event); gone('CybotCookiebotDialog')">Deny</button></div>""",
    "didomi": """<div id="didomi-host"><div id="didomi-popup"><button id="didomi-notice-agree-button" onclick="say('accept', event)">Agree and close</button>
<button id="didomi-notice-disagree-button" onclick="say('reject', event); gone('didomi-host')">Disagree and close</button></div></div>""",
    "didomi-pay": """<div id="didomi-host"><div id="didomi-popup"><button id="didomi-notice-agree-button" onclick="say('accept', event)">Agree and close</button>
<button id="didomi-notice-disagree-button" onclick="say('reject', event); gone('didomi-host')">Subscribe for 3 \u20ac a month</button></div></div>""",
    "usercentrics": """<script>window.UC_UI = { closeCMP: function () { say('api-close'); return true; }, denyAllConsents: function () { say('api-deny'); return true; }, acceptAllConsents: function () { say('accept'); return true; } };</script>
<div id="usercentrics-root"></div><script>var s = document.getElementById('usercentrics-root').attachShadow({ mode: '%s' });
s.innerHTML = '<div data-testid="uc-container"><button data-testid="uc-accept-all-button">Accept all</button><button data-testid="uc-deny-all-button">Deny</button></div>';
s.querySelector('[data-testid=uc-accept-all-button]').onclick = function (e) { say('accept', e); };
s.querySelector('[data-testid=uc-deny-all-button]').onclick = function (e) { say('reject', e); gone('usercentrics-root'); };</script>""",
    "cookielawinfo": """<script>window.CLI = { disableAllCookies: function () { say('api-disable-all'); }, reject_close: function () { gone('cookie-law-info-bar'); } };</script>
<div id="cookie-law-info-bar" style="position:fixed;bottom:0"><a id="cookie_action_close_header" onclick="say('accept', event)">ACCEPT</a></div>""",
    "quantcast": """<div id="qc-cmp2-container"><div id="qc-cmp2-ui" style="position:fixed;bottom:0"><button id="disagree-btn" onclick="say('reject', event); gone('qc-cmp2-container')">DISAGREE</button>
<button mode="primary" onclick="say('accept', event)">AGREE</button></div></div>""",
    "klaro": """<div class="klaro"><div class="cookie-notice" id="kn"><button class="cm-btn cm-btn-success" onclick="say('accept', event)">That's ok</button>
<button class="cm-btn cn-decline" onclick="say('reject', event); gone('kn')">Decline</button></div></div>""",
    "consentmanager": """<div id="cmpbox" style="position:fixed;bottom:0"><a class="cmpboxbtn cmpboxbtnyes" onclick="say('accept', event)">Accept</a>
<a class="cmpboxbtn cmpboxbtnno" onclick="say('reject', event); gone('cmpbox')">Reject</a></div>""",
    "sourcepoint": """<div id="sp_message_container_7"><iframe id="sp_message_iframe_7" src="http://spbox.localhost:PORT/index.html?message_id=7&amp;inner=sourcepoint" width="400" height="200"></iframe></div>""",
    "sourcepoint-pay": """<div id="sp_message_container_7"><iframe id="sp_message_iframe_7" src="http://spbox.localhost:PORT/index.html?message_id=7&amp;inner=sourcepoint-pay" width="400" height="200"></iframe></div>""",
    # a box with no refusal, known to a rule that can only hide it
    "hide-only": """<div id="cookie_box" style="position:fixed;bottom:0;padding:20px">We use cookies <a href="https://1fichier.com/cgu.html" onclick="return false">terms</a> <a class="cookie_box_close" onclick="say('accept', event)">OK</a></div>""",
    # a box whose only button is its accept (its rule pressed that until 2026-12-30: now it hides the box)
    "accept-only-press": """<div id="gdpr_area" style="position:fixed;bottom:0"><div class="gdpr_area_inner">cookies <button class="gdpr_btn_agree" onclick="say('accept', event)">OK</button></div></div>""",
    # the same box on a long page that holds its scrolling while the box stands, in the three ways pages do it, and one that does it late
    "long-overflow": "<style>body { overflow: hidden }</style>" + LONG,
    "long-both": "<style>html, body { overflow: hidden !important; height: 100% }</style>" + LONG,
    "long-pinned": "<body style='position: fixed; top: 0; width: 100%'>" + LONG,
    "long-late": LONG + "<script>setTimeout(function () { document.body.style.overflow = 'hidden'; }, 900);</script>",
    "long-nobox": "<style>body { overflow: hidden }</style><p style='height: 4000px'>long</p>",
    "unknown": """<div id="zorbleth-consent" style="position:fixed;bottom:0">cookies? <button id="zorbleth-yes" onclick="say('accept', event)">Accept all</button>
<button id="zorbleth-no" onclick="say('reject', event)">Reject all</button></div>""",
}
PAGES["usercentrics-closed"] = PAGES["usercentrics"] % "closed"
PAGES["usercentrics"] = PAGES["usercentrics"] % "open"
SP_BOX = """<div class="message-container"><button class="sp_choice_type_11" onclick="say('accept', event)">Accept</button>%s
<button class="sp_choice_type_13" onclick="say('reject', event)">Reject all</button></div>"""
# page → what must have been pressed there with the refuser on (None: nothing at all)
WANT = {"plain": None, "onetrust": "reject", "onetrust-late": "reject", "onetrust-acceptonly": None, "onetrust-close": "reject", "onetrust-closeplain": None,
        "onetrust-settings": "save-with-0-on", "trap": "no-window", "cookiebot": "reject", "didomi": "reject", "didomi-pay": None,
        "usercentrics": "reject", "usercentrics-closed": "reject", "cookielawinfo": "api-disable-all", "quantcast": "reject", "klaro": "reject",
        "consentmanager": "reject", "sourcepoint": "reject", "sourcepoint-pay": None, "hide-only": None, "accept-only-press": None,
        "long-overflow": None, "long-both": None, "long-pinned": None, "long-late": None, "long-nobox": None, "unknown": None}

class StandIn(BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def do_GET(self):
        u = urllib.parse.urlparse(self.path); q = dict(urllib.parse.parse_qsl(u.query)); name = u.path.strip("/")
        port = self.server.server_address[1]
        if name == "pressed": SEEN.append(q); body = b"ok"
        elif name == "index.html" and q.get("inner"):   # Sourcepoint's box: a page of its own, in a frame
            inner = q["inner"]
            body = ((HEAD % ("box", inner)) + SP_BOX % ('<button class="sp_choice_type_9" onclick="say(\'accept\', event)">Subscribe</button>' if inner.endswith("-pay") else "")).encode()
        elif name in PAGES: body = ((HEAD % (name, name)) + PAGES[name].replace("PORT", str(port))).encode()
        else: self.send_response(404); self.end_headers(); return
        self.send_response(200); self.send_header("Content-Type", "text/html; charset=utf-8"); self.send_header("Content-Length", str(len(body)))
        self.end_headers(); self.wfile.write(body)

def run(engine, work, port, name, pages, more=()):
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
                     ("eubrowser.cookies.test.timing", "true"),
                     ("devtools.console.stdout.chrome", "true"), ("devtools.console.stdout.content", "true")] + list(more):
            f.write('user_pref("%s", %s);\n' % (k, v))
    result = os.path.join(work, "result-%s.json" % name)
    del SEEN[:]
    # the layer's menu module starts only when eubrowser's launcher started the browser: any file that exists stands in
    env = dict(os.environ, EUBROWSER_COOKIES_SELFTEST=result, EUBROWSER_COOKIES_PORT=str(port), EUBROWSER_COOKIES_PAGES=json.dumps(pages),
               EUBROWSER_LAUNCHER=os.path.abspath(__file__), LANG="en_US.UTF-8", LANGUAGE="en_US")
    p = start_engine(engine, profile, env, work, timeout=420)
    if os.environ.get("EUBROWSER_TEST_LOG"):
        print("\n".join(l for l in p.stdout.decode(errors="replace").splitlines() if "cookie" in l.lower() or "Error" in l)[-8000:])
    if not os.path.exists(result):
        print(p.stdout.decode(errors="replace")[-4000:]); raise SystemExit("no result: Firefox output above")
    r = json.load(open(result))
    if "error" in r: print(r["error"]); raise SystemExit(1)
    return r, list(SEEN)

def lay(engine):
    shutil.copy(os.path.join(LAYER, "autoconfig.js"), os.path.join(engine, "defaults", "pref", "autoconfig.js"))
    mod = os.path.join(engine, "eubrowser-menu"); shutil.rmtree(mod, ignore_errors=True); os.makedirs(mod)
    for n in os.listdir(os.path.join(LAYER, "menu")): shutil.copy(os.path.join(LAYER, "menu", n), mod)
    shutil.copy(os.path.join(HERE, "CookiesSelfTest.sys.mjs"), mod)
    cfg = open(os.path.join(LAYER, "eubrowser.cfg")).read() + """
// TEST ONLY (cookies_test.py, on a copy of the engine).
(function () {
  try {
    var r = getenv("EUBROWSER_COOKIES_SELFTEST");
    if (r) ChromeUtils.importESModule("resource://eubrowser-menu/CookiesSelfTest.sys.mjs").start(r);
  } catch (e) { Components.utils.reportError(e); }
})();
"""
    open(os.path.join(engine, "eubrowser.cfg"), "w").write(cfg)

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--engine", default=os.path.expanduser("~/.local/share/eubrowser/firefox"))
    ap.add_argument("--keep", action="store_true")
    a = ap.parse_args()
    base = os.path.expanduser("~/.cache/eubrowser-tests"); os.makedirs(base, exist_ok=True)
    work = tempfile.mkdtemp(prefix="cookies-", dir=base)
    failures = []
    def check(ok, what):
        print(("  ok   " if ok else "  FAIL ") + what)
        if not ok: failures.append(what)
    server = ThreadingHTTPServer(("127.0.0.1", 0), StandIn)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    port = server.server_address[1]
    try:
        # the packed rules hold no "accept" part, and the switch and its default are where the plan says
        rules = open(os.path.join(LAYER, "menu", "EubrowserCookiesRules.sys.mjs"), encoding="utf-8").read()
        print("what ships:")
        check('"optIn"' not in rules and '"test"' not in rules and "acceptAllConsents" not in rules and "'setConsent', 1" not in rules, "the packed rules carry no accept part and no accept snippet")
        check("Mozilla Public License, v. 2.0" in rules[:300] and "Mozilla Public License, v. 2.0" in open(os.path.join(LAYER, "menu", "EubrowserCookiesPlatforms.sys.mjs")).read()[:300], "the borrowed rules say their licence at their head")
        opts = json.load(open(os.path.join(LAYER, "options.json")))["options"]
        sw = [o for o in opts if o.get("prefs") == {"eubrowser.cookies.refuse": False}]
        check(len(sw) == 1 and sw[0]["area"] == "Privacy", "one switch under Privacy turns it off (%s)" % (sw[0]["title"] if sw else None))
        check('defaultPref("eubrowser.cookies.refuse", true);' in open(os.path.join(LAYER, "eubrowser.cfg")).read(), "on to begin with, as a default the person can change")

        engine = os.path.join(work, "firefox")
        copy_engine(a.engine, engine)
        lay(engine)
        pages = list(PAGES)
        print("as it comes (on): %d stand-in pages, and one of them in a private window" % len(pages))
        r, seen = run(engine, work, port, "on", pages)
        still_laid(engine, "eubrowser-menu", ["EubrowserCookies.sys.mjs", "EubrowserCookiesRules.sys.mjs"])
        check(r["on"] is True and r["isDefault"] is True, "the setting is on and is the default, not a stored choice")
        by = {}
        for s in seen: by.setdefault((s["page"], "private" if s["host"].startswith("private.") else ""), []).append(s)
        for name, want in WANT.items():
            got = by.get((name, ""), [])
            whats = [s["what"] for s in got]
            if want is None: check(whats == [], "%s: nothing pressed (%s)" % (name, whats))
            elif name == "cookiebot": check("reject" in whats or "api-withdraw" in whats, "%s: refused (%s)" % (name, whats))
            else: check(want in whats and "accept" not in whats, "%s: refused, by '%s' (%s)" % (name, want, whats))
        check(not any(s["what"] == "accept" for s in seen), "no accept button was pressed on any page")
        check(not any(s["what"].startswith("save-with-") and s["what"] != "save-with-0-on" for s in seen), "where the way to refuse is the settings, every switch that was on is off before they are saved")
        presses = [s for s in seen if s["trusted"] != "none"]
        check(len(presses) > 5 and all(s["trusted"] == "false" and s["active"] == "false" for s in presses), "every press is the page's kind: not a trusted event, not counted as the person's act (%d presses)" % len(presses))
        check([s["what"] for s in by.get(("trap", ""), [])] == ["no-window"], "a page dressed as a consent box that opens a window on 'reject' gets no window")
        pv = [s["what"] for s in by.get(("onetrust", "private"), [])]
        check(pv == ["reject"], "in a private window the same box is refused (%s)" % pv)
        names = sorted(set(r["names"]))
        check({"OneTrust", "Cookiebot", "didomi", "usercentrics-api", "quantcast", "Klaro", "consentmanager", "Sourcepoint", "cookie-law-info"} <= set(names), "the browser was told which box each was (%s)" % ", ".join(names))
        pan = r["panel"]
        check(set(r["hid"]) == {"OneTrust", "1fichier", "asahi-interactive"}, "the boxes that offer no refusal were hidden, and said to be hidden, not refused (%s)" % r["hid"])
        for n in ("onetrust-acceptonly", "hide-only", "onetrust"): check(pan[n]["shown"] is False, "%s: no box is left to be seen" % n)
        check(((pan["onetrust-acceptonly"].get("line") or {}).get("text")) == "Cookie box hidden: it offered no refusal", "and the site panel says that (%s)" % pan["onetrust-acceptonly"].get("line"))
        for n in ("long-overflow", "long-both", "long-pinned", "long-late"): check(r["panel"][n]["shown"] is False and r["scrolls"][n] is True, "%s: the box is hidden and the page scrolls" % n)
        check(r["scrolls"]["long-nobox"] is False, "a page with no box that does not scroll is left as it is")
        p1, p0 = r["panel"].get("onetrust") or {}, r["panel"].get("plain") or {}
        check(p1.get("said") == "OneTrust" and (p1.get("line") or {}).get("text") == "Cookie box refused" and (p1.get("line") or {}).get("hidden") is False and (p1.get("line") or {}).get("drawn") is True,
              "the site panel says so on that page (%s)" % p1)
        check(p0.get("said") is None and ((p0.get("line") or {}).get("hidden") is True), "and says nothing on a page with no box (%s)" % p0)
        plain = [l for l in r["looked"] if "//plain." in l["url"]]
        if plain:
            l = plain[0]; print("    a page with no box: %d rules looked at, %d looks, each took (ms) %s; in all %.0f ms" % (l["rules"], len(l["took"]), l["took"], sum(l["took"])))
        check(bool(plain) and len(plain[0]["took"]) == 8, "a page with no box is looked at eight times and then left")

        print("with the switch 'Leave cookie boxes to me' (the take-out):")
        r2, seen2 = run(engine, work, port, "off", ["onetrust", "onetrust-acceptonly", "hide-only", "cookiebot", "didomi", "usercentrics", "sourcepoint", "long-overflow", "long-both", "long-pinned", "long-late"], more=[("eubrowser.cookies.refuse", "false")])
        check(r2["on"] is False, "the setting is off")
        check(seen2 == [] and r2["names"] == [], "nothing is pressed anywhere, the private window included (%s)" % [(s["page"], s["what"]) for s in seen2])
        check(r2["hid"] == [] and r2["panel"]["hide-only"]["shown"] is True and r2["panel"]["onetrust"]["shown"] is True, "and nothing is hidden: the boxes stand there (%s)" % r2["hid"])
        check(not any(r2["scrolls"].values()), "and the long pages stay held, as their boxes want (%s)" % r2["scrolls"])
        check(((r2["panel"].get("onetrust") or {}).get("line") or {}).get("hidden") is not False, "and the site panel says nothing")
        print("PASS" if not failures else "FAILED: %d" % len(failures))
        sys.exit(1 if failures else 0)
    finally:
        server.shutdown()
        if not a.keep: shutil.rmtree(work, ignore_errors=True)
        else: print("kept:", work)

if __name__ == "__main__":
    main()
