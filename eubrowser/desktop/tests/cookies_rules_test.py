#!/usr/bin/env python3
"""No packed cookie rule presses an accept (cookies_rules.py), and none can be packed again. No browser, no clone: a second.

    python3 eubrowser/desktop/tests/cookies_rules_test.py
"""
import json, os, re, sys, tempfile
sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, ".."))
import cookies_rules as C

failures = []
def check(ok, what):
    print(("  ok   " if ok else "  FAIL ") + what)
    if not ok: failures.append(what)

print("what a press is:")
for s in (".gdpr .btn-agree button", "#acceptCookies", ".consentOk", "#dsgvoOK", "[onclick*='acceptLGPD']", ".cookies .btnAcceptCookies", ".x .cookie-consent-accept .elementor-button",
          "#a .btn_agree, #a #btn_agree", "xpath///div[@id='c']//button[contains(., 'Got it')]", "a[href*='/cookielaw/optIn']", ["shadow-host", "button.accept-all"]):
    check(C.accepts(s), "an accept: %s" % s)
for s in ("#accept-necessary", ".accept-cookies .cookies-reject", "#notAllowCookiesButton", "button[data-allow-cookies=false]", "button:not(.accept-all)", "#btn_donotaccept", "#cookie-agree .close",
          "div:has(.accept) > button.second", "#acceptricsRejectAllBtn", ".button-yes + button.button-no", ".lnk-disagree", "#cookie-accept-all + button", "tws-accept-cookies #cookieSettingsButton"):
    check(not C.accepts(s), "not one: %s" % s)

print("what ships:")
rules, snippets, commit = C.packed()
bad = [(r["name"], C.first_accepts(r)) for r in rules if C.first_accepts(r)]
check(len(rules) > 2000 and not bad, "%d packed rules, none of which presses an accept first (%s)" % (len(rules), bad))
by = {r["name"]: r for r in rules}
named = ("cnnbrasil", "asahi-interactive", "globo-lgpd", "orion.ch", "heyzine", "worldbank", "odia.ig.com.br", "kenstechtips", "nyu-langone", "wwdjapan.com", "imobie", "pharmasave")
check(all(n not in by or (by[n].get("hides") and not C.presses(by[n]["refuse"])) for n in named), "the twelve found on 2026-12-30 only hide their box, or are gone")

print("packing a made-up clone:")
B, A = "#cookie-box", "#cookie-box .btn-accept"
def rule(name, out, into=None, showing=B, **more): return dict({"name": name, "detectCmp": [{"exists": B}], "detectPopup": [{"visible": showing}], "optOut": out, "optIn": into or [{"click": A}]}, **more)
made = [rule("refuses", [{"click": B + " .btn-reject"}]),
        rule("accepts", [{"click": A}]),
        rule("accepts-nobox", [{"click": A}], showing=A),
        rule("same-as-accept", [{"waitForThenClick": B + " .b1"}], [{"click": B + " .b1"}]),
        rule("same-cosmetic", [{"click": B + " .b1"}], [{"click": B + " .b1"}], cosmetic=True),
        rule("branch", [{"if": {"exists": B + " .btn-reject"}, "then": [{"click": B + " .btn-reject"}], "else": [{"click": A}]}]),
        rule("switches-off", [{"click": B + " input:checked", "all": True}, {"click": A}])]
with tempfile.TemporaryDirectory() as d:
    for f in ("rules/autoconsent", "rules/generated", "lib"): os.makedirs(os.path.join(d, f))
    for r in made: json.dump(r, open(os.path.join(d, "rules/autoconsent", r["name"] + ".json"), "w"))
    open(os.path.join(d, "lib/eval-snippets.ts"), "w").write("export const snippets = {\n" + "".join("    %s: () => true,\n" % n for n in C.ALSO) + "};\n")
    got, left, _ = C.pack(d)
got = {r["name"]: r for r in got}
hide = [{"hide": B}]
check(got["refuses"]["refuse"] == made[0]["optOut"] and "hides" not in got["refuses"], "a refusal is packed as it is")
check(got["accepts"]["refuse"] == hide and got["accepts"]["hides"], "one that presses the accept hides the box")
check("accepts-nobox" not in got, "and is left out where it names no box")
check(got["same-as-accept"]["refuse"] == hide and got["same-cosmetic"]["refuse"] == hide, "so does one that presses for no what it presses for yes, whatever the button is called")
check(got["branch"]["refuse"][0]["then"] == made[5]["optOut"][0]["then"] and got["branch"]["refuse"][0]["else"] == hide, "a rule that accepts only where there is no refusal hides there and refuses elsewhere")
check(got["switches-off"]["refuse"] == made[6]["optOut"], "saving with everything switched off is a refusal, whatever that button is called")
print("PASS" if not failures else "FAILED: %d" % len(failures))
sys.exit(1 if failures else 0)
