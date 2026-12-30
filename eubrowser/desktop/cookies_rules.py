#!/usr/bin/env python3
"""Packs the consent-box rules eubrowser refuses by (layer/menu/EubrowserCookiesRules.sys.mjs) from a copy of
DuckDuckGo's autoconsent (github.com/duckduckgo/autoconsent, MPL-2.0) that is already on this computer.

    python3 eubrowser/desktop/cookies_rules.py <the clone> [--check]
    python3 eubrowser/desktop/cookies_rules.py --again      (no clone here: the packed file gone over once more)

Fetches nothing and runs nothing of the clone's: it reads rules/autoconsent/*.json and rules/generated/*.json as
data. Run by hand when the pin moves (Jim's word: the clone is fetched once, by hand); never by a build, an install
or the browser. --check writes nothing and fails if the packed file is not what this clone gives.

What is packed of each rule: its name, where it runs, "this box is here" (detectCmp), "this box is showing"
(detectPopup) and "refuse" (optOut). The "accept" part (optIn) is NOT packed: what ships cannot accept. A rule that
only hides its box, because the box offers no refusal, is packed with "hides" (Jim, 2026-12-28: he would rather not
see the box). Left out whole: rules that are a step of another (intermediate).
NEVER AN ACCEPT: a rule of theirs may "refuse" by pressing the box's accept, where the box has nothing else. Such a
press is not packed. It is an accept when the element pressed is named or worded so (`accepts`: accept, agree, allow,
ok, got it, confirm in its own part of the selector, and nothing there that lessens it: necessary, only, selected,
without) and nothing was pressed before it (after boxes are switched off, "accept" saves them switched off); or when
the rule presses for "refuse" exactly what it presses for "accept". The box is hidden instead where the rule names the
box itself (`box_of`); else the rule is left out. A button whose name says nothing cannot be told this way.
Some rules name a snippet of script that is run with the page's own rights (lib/eval-snippets.ts: mostly a consent
platform's own "refuse all" call). Only the snippets the packed parts name are packed, as text, cut out of that
file by their names; a rule whose snippet is not found there is left out. The snippets of the "accept" parts and of
the rules' own tests are therefore not in what ships. ALSO names the ones the platforms written for eubrowser use
(layer/menu/EubrowserCookiesPlatforms.sys.mjs).
The packed file stays under the MPL-2.0, as the rule files are; its head says so and names the commit.
"""
import json, os, re, shutil, subprocess, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "layer", "menu", "EubrowserCookiesRules.sys.mjs")
KNOWN = os.path.join(HERE, "..", "docs", "cookie-boxes-known.txt")
STEPS = 3   # the newest rule-step version the interpreter (EubrowserCookiesRun.sys.mjs) understands
ALSO = ["EVAL_COOKIEBOT_2", "EVAL_COOKIEBOT_3", "EVAL_COOKIEBOT_4", "EVAL_KLARO_TRY_API_OPT_OUT",
        "EVAL_CONSENTMANAGER_1", "EVAL_CONSENTMANAGER_3", "EVAL_CONSENTMANAGER_NO_PUR", "EVAL_CONSENTMANAGER_NO_CONTENTPASS"]
KEYS = {"eval", "exists", "visible", "check", "waitFor", "waitForVisible", "timeout", "click", "all", "waitForThenClick", "retry", "retryInterval",
        "wait", "hide", "method", "if", "then", "else", "any", "negated", "cookieContains", "removeClass", "setStyle", "addStyle", "selector",
        "stylesheet", "stylesheetId", "optional"}

def keys(x, into):
    if isinstance(x, dict):
        for k, v in x.items(): into.add(k); keys(v, into)
    elif isinstance(x, list):
        for i in x: keys(i, into)
    return into

def clean(x):
    if isinstance(x, dict): return {k: clean(v) for k, v in x.items() if k != "comment"}
    if isinstance(x, list): return [clean(i) for i in x]
    return x

def named(x, into):
    if isinstance(x, dict):
        if isinstance(x.get("eval"), str): into.add(x["eval"])
        for v in x.values(): named(v, into)
    elif isinstance(x, list):
        for i in x: named(i, into)
    return into

def snippets(clone):
    """The snippets of lib/eval-snippets.ts by name, each as the text of its function, cut at the next name."""
    lines = open(os.path.join(clone, "lib", "eval-snippets.ts"), encoding="utf-8").read().split("\n")
    out, name, body = {}, None, []
    def close():
        if name: out[name] = "\n".join(body).rstrip().rstrip(",").rstrip()
    for line in lines:
        m = re.match(r"^    (EVAL_[A-Za-z0-9_]+): (.*)$", line)
        if m: close(); name, body = m.group(1), [m.group(2)]
        elif name and (line.startswith("    //") or line.startswith("};")): close(); name = None
        elif name: body.append(line)
    close()
    return {k: v for k, v in out.items() if v.startswith("(") or v.startswith("async (")}

PRESSES = ("click", "waitForThenClick")
YES = re.compile(r"accept|acept|accett|aceit|akcept|akzept|aksept|agree|allow|approve|understand|acknowledg|zustimm|einverstand|godk|confirm(?!ation)"
                 r"|got-?\W?it|gotcha|gimme|(?<![a-z])(ok|okay|yes|aye|ja|oui|si)(?![a-z])|opt-?in(?![\w-])|同意|確認しました|принять|соглас")
LESS = re.compile(r"reject|refus|declin|den[yi]|disagree|disallow|(?<![a-z])(no|not|non|none|x|false|remove)(?![a-z])|notok|dont|donot|nothing|without|necess|needed"
                  r"|essential|required|mandator|functional|technical|tecnic|strict|minim|only|basic|core|partial|some|specific|webstat|select|choice|custom|preferenc|setting|manage"
                  r"|edit|close|dismiss|閉じる|nie pokazuj|checked|checkbox|ablehn")
PLAIN = re.compile(r"^(a|b|button|div|span)?([.#][\w-]*(btn|button)[\w-]*)*$", re.I)   # says it is a button and nothing more
BOX = re.compile(r"banner|box|container|modal|popup|dialog|notice|wrap|bar(?![a-z])")
OPENS = {"asrock"}   # looked at by hand: its first press is named "AcceptCookies2" and opens the settings, where every box is then switched off

def cut(s, at):
    """s cut at the characters of `at` that stand outside brackets, parentheses and quotes."""
    out, depth, quote, one, i = [], 0, None, "", 0
    while i < len(s):
        c = s[i]
        if c == "\\": one += s[i:i + 2]; i += 2; continue
        if quote: quote = None if c == quote else quote
        elif c in "\"'": quote = c
        elif c in "([": depth += 1
        elif c in ")]": depth -= 1
        elif depth == 0 and c in at: out.append(one); one = ""; i += 1; continue
        one += c; i += 1
    return [p for p in (x.strip() for x in out + [one]) if p]

def words(part):
    """One part of a selector as plain words: without what it is NOT (:not) or holds (:has), acceptAll as accept-all."""
    part = re.sub(r":(not|has)\((?:[^()]|\([^()]*\))*\)", "", part)
    return re.sub(r"(?<=[a-z])(?=[A-Z])", "-", part).lower()

def accepts(selector):
    """Is a press on this an accept? Read from the pressed element's own part of the selector (from what holds it, where that part says nothing)."""
    if isinstance(selector, list): selector = selector[-1]
    if selector.startswith("xpath/"): return bool(YES.search(words(selector))) and not LESS.search(words(selector))
    for one in cut(selector, ","):
        parts = cut(one, " >+~")
        what = words(parts[-1])
        if len(parts) > 1 and PLAIN.match(parts[-1]) and not YES.search(what) and not LESS.search(what) and not re.search(r"[+~]\s*\S+$", one) and not BOX.search(words(parts[-2])): what = words(parts[-2])
        if YES.search(what) and not LESS.search(what): return True
    return False

def presses(steps, before=False):
    """Every press and named snippet of these steps, in turn: (selector or name, was anything pressed or run before it)."""
    out = []
    for s in steps:
        was = before or bool(out)
        out += [(s[k], was) for k in PRESSES + ("eval",) if k in s]
        for part in (s.get("then"), s.get("else"), s.get("any")): out += presses(part or [], was)
    return out

def first_accepts(rule):
    """The presses of a rule that are an accept with nothing pressed before them: none may ship."""
    if rule["name"] in OPENS: return []
    return [p for p, was in presses(rule["refuse"]) if not was and not str(p).startswith("EVAL_") and accepts(p)]

def box_of(rule):
    """The box, as the rule names it: what it waits to see gone, else what it calls showing. None where that is only the button."""
    buttons = {cut(one, " >+~")[-1] for p, _ in presses(rule["refuse"]) if isinstance(p, str) for one in cut(p, ",")}
    gone = [s["waitForVisible"] for s in rule["refuse"] if s.get("check") == "none" and s.get("waitForVisible")]
    for sel in gone + [s.get("visible") or s.get("exists") for s in rule["showing"]]:
        if isinstance(sel, str) and not sel.startswith("xpath/") and not any(cut(one, " >+~")[-1] in buttons for one in cut(sel, ",")): return sel
    return None

def never_accept(rule, same=False):
    """The rule without its accept: the rule itself where it has none, with the box hidden in the accept's place, or None (left out).
    `same`: it presses for "refuse" what it presses for "accept"."""
    bad = first_accepts(rule)
    if not bad and not same: return rule
    box = box_of(rule)
    if not box: return None
    if same or len(bad) == len(presses(rule["refuse"])): return {**rule, "refuse": [{"hide": box}], "hides": True}
    def instead(steps):
        return [{"hide": box} if any(s.get(k) in bad for k in PRESSES) else {k: instead(v) if k in ("then", "else", "any") else v for k, v in s.items()} for s in steps]
    return {**rule, "refuse": instead(rule["refuse"])}

def gone_over(rules):
    """The packed rules once more, without a clone (so without what each presses to accept): (rules, names now hidden, names left out)."""
    out, hidden, left = [], [], []
    for r in rules:
        one = never_accept(r)
        if one is None: left.append(r["name"]); continue
        if one is not r: hidden.append(r["name"])
        out.append(one)
    return out, hidden, left

def packed(path=OUT):
    """What the packed file holds: (rules, snippets, commit)."""
    s = open(path, encoding="utf-8").read()
    def part(name):
        body = s[s.index("export const %s = " % name) + len("export const %s = " % name):]
        return json.JSONDecoder().raw_decode(body)[0]
    return part("RULES"), part("SNIPPETS"), part("COMMIT")

def pack(clone):
    have = snippets(clone)
    rules, left = [], {"its press is its accept and it names no box to hide": 0, "names a snippet that was not found": 0, "a step of another rule": 0, "newer than the interpreter": 0, "a step the interpreter does not know": 0}
    for folder in ("rules/autoconsent", "rules/generated"):
        d = os.path.join(clone, folder)
        for name in sorted(os.listdir(d)):
            if not name.endswith(".json"): continue
            r = json.load(open(os.path.join(d, name), encoding="utf-8"))
            parts = {p: clean(r.get(p) or []) for p in ("detectCmp", "detectPopup", "optOut")}
            used = keys(list(parts.values()), set())
            if r.get("intermediate"): left["a step of another rule"] += 1; continue
            if named(list(parts.values()), set()) - set(have): left["names a snippet that was not found"] += 1; continue
            if r.get("minimumRuleStepVersion", 1) > STEPS: left["newer than the interpreter"] += 1; continue
            if used - KEYS: left["a step the interpreter does not know"] += 1; continue
            asks = [p for p, _ in presses(parts["optOut"])]
            hides = bool(r.get("cosmetic")) or not asks
            if not parts["detectCmp"] or not parts["detectPopup"]: left["a step the interpreter does not know"] += 1; continue
            ctx = r.get("runContext") or {}
            one = {"name": r["name"], "here": parts["detectCmp"], "showing": parts["detectPopup"], "refuse": parts["optOut"]}
            if hides: one["hides"] = True
            if ctx.get("main") is False: one["main"] = False
            if ctx.get("frame"): one["frame"] = True
            if ctx.get("urlPattern"): one["url"] = ctx["urlPattern"]
            one = never_accept(one, same=bool(asks) and asks == [p for p, _ in presses(clean(r.get("optIn") or []))])
            if one is None: left["its press is its accept and it names no box to hide"] += 1; continue
            rules.append(one)
    want = sorted(named([[r["here"], r["showing"], r["refuse"]] for r in rules], set()) | set(ALSO))
    missing = [n for n in want if n not in have]
    if missing: sys.exit("snippets named and not found in lib/eval-snippets.ts: " + ", ".join(missing))
    return rules, left, {n: have[n] for n in want}

def sound(snips):
    """Each packed snippet is one whole function: looked at by node as text (--check), never run."""
    node = shutil.which("node")
    if not node: print("node is not here: the snippets' text was not checked"); return
    with tempfile.TemporaryDirectory() as d:
        for n, src in snips.items():
            f = os.path.join(d, "one.js"); open(f, "w", encoding="utf-8").write("const one = [\n" + src + "\n];\n")
            if subprocess.run([node, "--check", f], capture_output=True).returncode != 0: sys.exit("the snippet %s was not cut out whole" % n)

def text(commit, rules, snips):
    head = """/* This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * The consent-box rules of DuckDuckGo's autoconsent (https://github.com/duckduckgo/autoconsent, MPL-2.0), commit
 * %s, packed by eubrowser/desktop/cookies_rules.py: %d rules, each with its name,
 * where it runs, "here", "showing" and "refuse" ("hides": the box has no refusal and is only hidden; their detectCmp, detectPopup and optOut, unchanged but for comments
 * taken out, and for a press that is the box's accept: the box is hidden in its place). Their "accept" part (optIn) is not in this file. SNIPPETS: the %d snippets of its lib/eval-snippets.ts
 * that those parts (and eubrowser's own platform rules) name, as text. Made by that script; never edited by hand.
 */
export const COMMIT = "%s";
export const RULES = [
""" % (commit, len(rules), len(snips), commit)
    return (head + ",\n".join(json.dumps(r, ensure_ascii=True, separators=(",", ":")) for r in rules) + "\n];\nexport const SNIPPETS = {\n"
            + ",\n".join(json.dumps(n) + ":" + json.dumps(s, ensure_ascii=True) for n, s in snips.items()) + "\n};\n")

def main():
    if len(sys.argv) < 2: sys.exit(__doc__)
    if sys.argv[1] == "--again":
        rules, snips, commit = packed()
        rules, hidden, gone = gone_over(rules)
        left = {"its press is its accept and it names no box to hide": len(gone)}
        want = named([[r["here"], r["showing"], r["refuse"]] for r in rules], set()) | set(ALSO)
        snips = {n: s for n, s in snips.items() if n in want}
        print("now hidden (%d): %s\nleft out (%d): %s" % (len(hidden), ", ".join(hidden), len(gone), ", ".join(gone)))
    else:
        clone = sys.argv[1]
        rules, left, snips = pack(clone)
        commit = subprocess.run(["git", "-C", clone, "rev-parse", "HEAD"], capture_output=True, text=True, check=True).stdout.strip()
    sound(snips)
    out = text(commit, rules, snips)
    known = "The consent boxes eubrowser knows how to refuse (or, where a box has no refusal, to hide), by the name of their rule (eubrowser/desktop/cookies_rules.py).\nBeside these, written for eubrowser after the same source: see EubrowserCookiesPlatforms.sys.mjs.\n\n" + "\n".join(r["name"] + (" (hidden)" if r.get("hides") else "") for r in rules) + "\n"
    if "--check" in sys.argv:
        ok = open(OUT, encoding="utf-8").read() == out and open(KNOWN, encoding="utf-8").read() == known
        print("packed rules are what this clone gives" if ok else "NOT the same: run cookies_rules.py again"); sys.exit(0 if ok else 1)
    open(OUT, "w", encoding="utf-8").write(out); open(KNOWN, "w", encoding="utf-8").write(known)
    print("%d rules and %d snippets packed (%d kB); left out: %s" % (len(rules), len(snips), len(out) // 1024, ", ".join("%d %s" % (v, k) for k, v in left.items())))

if __name__ == "__main__":
    main()
