#!/usr/bin/env python3
"""Headless test of eumail desktop's search and in-place opening (layer/ui/EumailSearch.sys.mjs, docs/EUMAIL.md §12)
on a COPY of the engine with a throwaway HOME and profile (as ui_test.py; never your install), over a made-up mailbox
of ~3300 mails (search_corpus.py: 50 people, four Sarahs, three Toms, three Alexes, newsletters naming them, an old long
thread quoting "Sarah" again and again). Prints Thunderbird's own ranking against eumail's.

    python3 eumail/desktop/tests/search_test.py <thunderbird folder>
"""
import json, os, shutil, signal, statistics, subprocess, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import family_door_test as D

def main():
    if len(sys.argv) < 2 or not os.path.isfile(os.path.join(sys.argv[1], "thunderbird")): print(__doc__); sys.exit(2)
    engine = os.path.abspath(sys.argv[1])
    # copies left by earlier runs (each ~350 MB, in memory where /tmp is): those over two hours old go
    for _old in __import__("glob").glob(os.path.join(tempfile.gettempdir(), "eumail-search-test-*")):
        if __import__("time").time() - os.path.getmtime(_old) > 7200: __import__("shutil").rmtree(_old, ignore_errors=True)
    root = tempfile.mkdtemp(prefix="eumail-search-test-"); home = os.path.join(root, "home"); app = os.path.join(home, ".local/share/eumail")
    run = tempfile.mkdtemp(prefix="eu-", dir=os.environ.get("EUMAIL_TEST_RUN", "/tmp"))
    os.makedirs(app); D.copy_engine(engine, os.path.join(app, "thunderbird"))
    env = dict(os.environ, HOME=home, XDG_RUNTIME_DIR=run, EUMAIL_HOME=app, XDG_DATA_HOME=home + "/.local/share", XDG_CONFIG_HOME=home + "/.config", XDG_CACHE_HOME=home + "/.cache", MOZ_CRASHREPORTER_DISABLE="1")
    for k in ("DBUS_SESSION_BUS_ADDRESS", "DISPLAY", "WAYLAND_DISPLAY"): env.pop(k, None)
    subprocess.run([os.path.join(D.DESKTOP, "install.sh")], env=env, check=True, stdout=subprocess.DEVNULL)
    with open(os.path.join(app, "layer", "eumail.cfg"), "a") as f: f.write(open(os.path.join(HERE, "search_selftest.js")).read())
    profile = os.path.join(app, "profile"); box = os.path.join(profile, "Mail", "pop.corpus.invalid")
    os.makedirs(box); os.makedirs(os.path.join(profile, "Mail", "Local Folders"))
    subprocess.run([sys.executable, os.path.join(HERE, "search_corpus.py"), box], check=True, stdout=subprocess.DEVNULL)
    truth = os.path.join(profile, "Mail", "truth.json")
    n = sum(json.load(open(truth))["counts"].values())
    prefs = dict(D.PREFS)
    for k in list(prefs):
        if k.startswith("mail.server.server1.") or k.startswith("mail.identity.id1."): del prefs[k]
    prefs.update({"mail.identity.id1.fullName": "Robin Hale", "mail.identity.id1.useremail": "robin@hale.invalid", "mail.identity.id1.valid": True,
        "mail.identity.id1.fcc_folder": "mailbox://robin@pop.corpus.invalid/Sent",
        "mail.server.server1.type": "pop3", "mail.server.server1.hostname": "pop.corpus.invalid", "mail.server.server1.userName": "robin",
        "mail.server.server1.name": "Robin (made up)", "mail.server.server1.directory-rel": "[ProfD]Mail/pop.corpus.invalid",
        "mail.server.server1.login_at_startup": False, "mail.server.server1.check_new_mail": False,
        "network.proxy.type": 1, "network.proxy.http": "127.0.0.1", "network.proxy.http_port": 9, "network.proxy.ssl": "127.0.0.1", "network.proxy.ssl_port": 9,
        "eumail.test.truth": truth, "eumail.test.count": n})
    with open(os.path.join(profile, "user.js"), "w") as f:
        for k, v in prefs.items(): f.write(f"user_pref({json.dumps(k)}, {json.dumps(v)});\n")
    log = open(os.path.join(root, "thunderbird.log"), "w")
    tb = subprocess.Popen([os.path.join(home, ".local/bin/eumail"), "--headless"], env=env, stdout=log, stderr=log, start_new_session=True)
    path = os.path.join(profile, "eumail-test-search.json")
    def done():
        try: return json.load(open(path)).get("stage") == "done"
        except (OSError, ValueError): return False
    D.until(done, 300)
    try: os.kill(tb.pid, signal.SIGTERM); tb.wait(15)
    except Exception: os.killpg(tb.pid, signal.SIGKILL)
    try: r = json.load(open(path))
    except (OSError, ValueError): print(open(os.path.join(root, "thunderbird.log")).read()[-3000:]); sys.exit("no result")
    bad = []
    def check(name, ok, got=None):
        print(("ok   " if ok else "FAIL ") + name + ("" if ok else f"   got: {got}"))
        if not ok: bad.append(name)
    check("ran without an error", not r["errors"] and not r.get("console"), [r["errors"], r.get("console")])
    check("the whole mailbox indexed", r.get("indexed") == n, [r.get("indexed"), n])
    top = lambda xs, k: sum(1 for x in xs if (x[k] or 9999) <= 3)
    for kind in ["full name", "surname", "first name"]:
        xs = [x for x in r.get("rank", []) if x["kind"] == kind]
        if not xs: check(kind, False, "no questions"); continue
        med = lambda k: statistics.median([x[k] or 9999 for x in xs])
        print(f"     {kind:10s} n={len(xs)}: newest mail with the person in the top 3 — Thunderbird {top(xs, 'before')}, "
              f"eumail best match {top(xs, 'best')}, newest first {top(xs, 'newest')}; median rank {med('before'):g} / {med('best'):g} / {med('newest'):g}")
        check(f"{kind}: best match puts the person's newest mail in the top 3 (at least 95 %)", top(xs, "best") >= 0.95 * len(xs), top(xs, "best"))
        check(f"{kind}: better than Thunderbird's own", top(xs, "best") > top(xs, "before"), [top(xs, "best"), top(xs, "before")])
    ms = [x["ms"] for x in r.get("suggest", [])]
    print("     suggestions (ms):", [(x["q"], x["ms"]) for x in r.get("suggest", [])])
    check("suggestions within ~100 ms (median under 60, none over 150)", ms and statistics.median(ms) < 60 and max(ms) < 150, ms)
    s = {x["q"]: x for x in r.get("suggest", [])}
    check("'sarah' suggests the four Sarahs", sorted(s.get("sarah", {}).get("people", [])) == ["Sarah Chen", "Sarah Miller", "Sarah Okafor", "Sarah Patel"], s.get("sarah"))
    check("'sarah o' narrows to Sarah Okafor", s.get("sarah o", {}).get("people") == ["Sarah Okafor"], s.get("sarah o"))
    nm = r.get("names", {}); NOW, OLD, REG = "wquill@work.invalid", "wanda.quill@oldmail.invalid", "wanda.r@club.invalid"
    for q in ("wanda", "wan"):
        b = nm.get(q, {}).get("box", []); t = [x[0] for x in nm.get(q, {}).get("to", [])]
        for where, xs in (("the search box", b), ("To", t)):
            check(f"'{q}' in {where}: the address in use and the regular before the dead one", set(xs[:2]) == {NOW, REG} and xs[2:] == [OLD, "noreply@bookings.invalid"], xs)
    for q in ("wanda quill", "quill"): check(f"'{q}': the address in use first, the dead one after", nm.get(q, {}).get("box") == [NOW, OLD], nm.get(q))
    check("shown under the name its mails give", ["wquill@work.invalid", "Quill, Wanda"] in nm.get("wanda", {}).get("to", []), nm.get("wanda"))
    for q in ("zoe", "zoë"): check(f"'{q}' finds Zoë, first seen as ztern", "ztern@uni.invalid" in nm.get(q, {}).get("box", []), nm.get(q))
    for q in ("beatrix", "beatrix vance"): check(f"'{q}': a name only ever in a To line", nm.get(q, {}).get("box") == ["bvance@uni.invalid"], nm.get(q))
    check("searching the first name brings the mails from the address in use", any(NOW in a for a in r.get("namesSearch", [])[:5]), r.get("namesSearch"))
    check("a noreply address with many names shows the one asked for", nm.get("pension alder 42", {}).get("to") == [["noreply@bookings.invalid", "Pension Alder 42"]], nm.get("pension alder 42"))
    check("searching one property brings its mail, not every booking", r.get("hotel") == 1, r.get("hotel"))
    print("     mails the index gives for '42':", r.get("tiny"))
    check("a two-letter first name finds its person and both their mails", r.get("bo") == [["blind@uni.invalid"], 2], r.get("bo"))
    check("which addresses are noreply", r.get("auto") == [True] * 5 + [False] * 3, r.get("auto"))
    check("names read from a line", [(x["name"], x["addr"]) for x in r.get("namesIn", [])] == [("Doe, Jane", "j@x.y"), ("Roe, R.", "r@x.y"), ("Ann", "a@x.y")], r.get("namesIn"))
    f = r.get("flow", {})
    one = lambda st: st and st.get("tabs") == 1
    check("a search shows its results in this tab", f.get("search", {}).get("search") == "okafor" and one(f.get("search")) and r.get("flowRows", 0) > 0, [f.get("search"), r.get("flowRows")])
    check("each result names who is in it, the words marked, the line they were found in", r.get("dressed", {}).get("line") and r["dressed"].get("hits", 0) > 0 and r["dressed"].get("bar"), r.get("dressed"))
    check("Back: the folder before; Forward: the results", f.get("back", {}).get("folder") == "Inbox" and f.get("forward", {}).get("search") == "okafor", [f.get("back"), f.get("forward")])
    check("a folder chosen from the results, then Back: the results", f.get("folderChosen", {}).get("folder") == "Sent" and f.get("backToResults", {}).get("search") == "okafor", [f.get("folderChosen"), f.get("backToResults")])
    check("double click: the mail read whole in this tab; Esc: the list again", f.get("doubleClick", {}).get("reading") and one(f["doubleClick"]) and f.get("escape", {}).get("reading") is False, [f.get("doubleClick"), f.get("escape")])
    check("double click on a folded conversation in a folder: read here, no tab per mail", f.get("doubleClickConversation", {}).get("reading") and one(f["doubleClickConversation"]) and f.get("backToResultsAgain", {}).get("search") == "okafor", [f.get("doubleClickConversation"), f.get("backToResultsAgain")])
    check("the address book's 'search messages' in this tab", one(f.get("addressBook")) and "sarah.chen" in (f.get("addressBook", {}).get("search") or ""), f.get("addressBook"))
    check("'Open message in conversation' in this tab, Back leaves it", one(f.get("conversation")) and f["conversation"].get("synthetic") and f.get("backAgain", {}).get("search"), [f.get("conversation"), f.get("backAgain")])
    check("Best match keeps eumail's order", r.get("bestInOrder") is True, r.get("bestInOrder"))
    pb = r.get("personBox") or {}
    check("a person chosen: the search box says the name and the address (Jim, 2026-12-14: 'only the name remains')",
          bool(pb.get("addr")) and pb.get("addr") in (pb.get("box") or "") and (pb.get("name") or "") in (pb.get("box") or ""), pb)
    hv = r.get("hover") or {}
    check("the mail list: a row's hover names its people with their addresses", hv.get("n", 0) > 0 and hv.get("withAddress") == hv.get("n"), hv)
    check("a tab when asked (middle click before): Thunderbird's own results tab", f.get("asked", {}).get("tabs") == 2 and f["asked"].get("mode") == "glodaFacet", f.get("asked"))
    check("Alt+Enter: the results in a new tab", f.get("altEnter", {}).get("tabs") == 2 and f["altEnter"].get("newTabSearch") == "patel", f.get("altEnter"))
    check("a mail picked from the suggestions: in its folder, in this tab", f.get("mailPicked", {}).get("folder") == "Inbox" and f["mailPicked"].get("sel") == "Saturday" and one(f["mailPicked"]), f.get("mailPicked"))
    check("switched off: Thunderbird's own double click (a tab)", f.get("offDoubleClick", {}).get("tabs", 0) > r.get("tabsBeforeOff", 9), [f.get("offDoubleClick"), r.get("tabsBeforeOff")])
    print("PASSED" if not bad else f"FAILED: {bad}")
    if not bad: shutil.rmtree(root, ignore_errors=True)
    else: print("     logs:", root)
    shutil.rmtree(run, ignore_errors=True)
    sys.exit(1 if bad else 0)

if __name__ == "__main__": main()
