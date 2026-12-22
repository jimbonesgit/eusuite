#!/usr/bin/env python3
"""Headless test of the quote at a mail's end starting closed (layer/ui/EumailQuotes.sys.mjs), on a COPY of the
engine with a throwaway HOME and profile (as ui_test.py; never your install). The mails are made up: the shapes
Gmail, Outlook (web, desktop, phone), Apple Mail, Thunderbird, Yahoo and Proton write, and plain text
(tests/quotes/<name>.html|.txt|.flowed, each with what must show and what must be closed in <name>.expect).

    python3 eumail/desktop/tests/quotes_test.py <thunderbird folder>
"""
import glob, http.server, json, os, re, shutil, signal, subprocess, sys, tempfile, threading, time
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import family_door_test as D

ME = "Test Person <me@example.invalid>"
KIND = {"html": "text/html; charset=utf-8", "txt": "text/plain; charset=utf-8", "flowed": "text/plain; charset=utf-8; format=flowed"}

def cases():
    out = []
    for path in sorted(glob.glob(os.path.join(HERE, "quotes", "*.expect"))):
        name = os.path.basename(path)[:-7]
        body = next(p for p in glob.glob(os.path.join(HERE, "quotes", name + ".*")) if not p.endswith(".expect"))
        want = {"shown": [], "hidden": []}
        for line in open(path, encoding="utf-8").read().splitlines():
            k, v = line.split(": ", 1)
            if k in ("shown", "hidden"): want[k].append(v)
            else: want[k] = v
        out.append((name, body.rsplit(".", 1)[1], open(body, encoding="utf-8").read(), want))
    return out

def mail(mid, frm, subj, minute, kind, body, refs=()):
    h = (f"From - Thu Nov 19 10:00:00 2026\nX-Mozilla-Status: 0001\nX-Mozilla-Status2: 00000000\nFrom: {frm}\nTo: {ME}\nSubject: {subj}\n"
         f"Date: Thu, 19 Nov 2026 {10 + minute // 60:02d}:{minute % 60:02d}:00 +0000\nMessage-ID: <{mid}@example.invalid>\n")
    if refs: h += f"In-Reply-To: <{refs[-1]}@example.invalid>\nReferences: " + " ".join(f"<{r}@example.invalid>" for r in refs) + "\n"
    h += f"MIME-Version: 1.0\nContent-Type: {KIND[kind]}\nContent-Transfer-Encoding: 8bit\n"
    return h + "\n" + re.sub(r"(?m)^(>*From )", r">\1", body) + "\n\n"

def main():
    if len(sys.argv) < 2 or not os.path.isfile(os.path.join(sys.argv[1], "thunderbird")): print(__doc__); sys.exit(2)
    engine = os.path.abspath(sys.argv[1])
    for old in glob.glob(os.path.join(tempfile.gettempdir(), "eumail-quotes-test-*")):
        if time.time() - os.path.getmtime(old) > 7200: shutil.rmtree(old, ignore_errors=True)
    root = tempfile.mkdtemp(prefix="eumail-quotes-test-"); home = os.path.join(root, "home"); app = os.path.join(home, ".local/share/eumail")
    run = tempfile.mkdtemp(prefix="eu-", dir=os.environ.get("EUMAIL_TEST_RUN", "/tmp"))
    os.makedirs(app); D.copy_engine(engine, os.path.join(app, "thunderbird"))
    env = dict(os.environ, HOME=home, XDG_RUNTIME_DIR=run, EUMAIL_HOME=app, XDG_DATA_HOME=home + "/.local/share", XDG_CONFIG_HOME=home + "/.config", XDG_CACHE_HOME=home + "/.cache", MOZ_CRASHREPORTER_DISABLE="1")
    for k in ("DBUS_SESSION_BUS_ADDRESS", "DISPLAY", "WAYLAND_DISPLAY"): env.pop(k, None)
    subprocess.run([os.path.join(D.DESKTOP, "install.sh")], env=env, check=True, stdout=subprocess.DEVNULL)
    hits = []
    class H(http.server.BaseHTTPRequestHandler):   # would a quote's picture be fetched? it must not, closed or open
        def do_GET(self): hits.append(self.path); self.send_response(404); self.end_headers()
        def log_message(self, *a): pass
    srv = http.server.ThreadingHTTPServer(("127.0.0.1", 0), H); threading.Thread(target=srv.serve_forever, daemon=True).start()
    url = "http://127.0.0.1:%d/pixel.png" % srv.server_address[1]
    with open(os.path.join(app, "layer", "eumail.cfg"), "a") as f: f.write(open(os.path.join(HERE, "quotes_selftest.js")).read())
    profile = os.path.join(app, "profile"); box = os.path.join(profile, "Mail", "pop.example.invalid")
    os.makedirs(box); os.makedirs(os.path.join(profile, "Mail", "Local Folders"))
    A, B = "Anna Example <anna@example.invalid>", "Ben Example <ben@example.invalid>"
    all_cases = cases()
    inbox = [mail("q0", A, "Quotes", 0, "txt", "The first mail of the conversation.")]
    for i, (name, kind, body, want) in enumerate(all_cases):
        inbox.append(mail(name, B, "Re: Quotes", i + 1, kind, body.replace("@REMOTE@", url), ["q0"]))
    inbox.append(mail("solo", B, "Solo", 200, "html", next(b for n, k, b, w in all_cases if n == "gmail_reply"), ["gone"]))
    open(os.path.join(box, "Inbox"), "w", encoding="utf-8").write("".join(inbox))
    prefs = dict(D.PREFS); prefs["mailnews.database.global.indexer.enabled"] = False
    with open(os.path.join(profile, "user.js"), "w") as f:
        for k, v in prefs.items(): f.write(f"user_pref({json.dumps(k)}, {json.dumps(v)});\n")
    log = open(os.path.join(root, "thunderbird.log"), "w")
    tb = subprocess.Popen([os.path.join(home, ".local/bin/eumail"), "--headless"], env=env, stdout=log, stderr=log, start_new_session=True)
    path = os.path.join(profile, "eumail-test-quotes.json")
    def done():
        try: return json.load(open(path)).get("stage") == "done"
        except (OSError, ValueError): return False
    D.until(done, 170)
    try: os.kill(tb.pid, signal.SIGTERM); tb.wait(15)
    except Exception: os.killpg(tb.pid, signal.SIGKILL)
    try: r = json.load(open(path))
    except (OSError, ValueError): print(open(os.path.join(root, "thunderbird.log")).read()[-3000:]); sys.exit("no result")
    if "--show" in sys.argv: print(json.dumps(r, indent=1, ensure_ascii=False))
    bad = []
    def check(name, ok, got=None):
        print(("ok   " if ok else "FAIL ") + name + ("" if ok else f"   got: {got}"))
        if not ok: bad.append(name)
    flat = lambda s: re.sub(r"\s+", " ", s)
    check("ran without an error", not r["errors"] and not r.get("console"), [r["errors"], r.get("console")])
    cv = r.get("conversation", {})
    check("the conversation opens with its newest mail", cv.get("visible") and cv.get("mails") == len(all_cases) + 1 and cv.get("open") == all_cases[-1][0], cv)
    check("every earlier mail opens in place", r.get("allOpen") is True, r.get("allOpen"))
    WORDS = {"quote": ("Show quoted text", "Hide quoted text"), "forward": ("Show forwarded mail", "Hide forwarded mail")}
    for name, kind, body, want in all_cases:
        c = r.get("cases", {}).get(name)
        if not c: check(f"{name}: shown", False, "not opened"); continue
        if want["fold"] == "no":
            check(f"{name}: left whole, no control", c["toggles"] == 0 and c["quoted"] == 0 and all(flat(t) in c["closed"] for t in want["shown"]), c)
            continue
        show, hide_ = WORDS[want["label"]]
        if want.get("starts") == "open":
            ok = (c.get("starts") == "true" and c.get("startLabel") == hide_ and c.get("startShown") and c.get("hStart", 0) > c["hClosed"] + 8
                  and all(flat(t) in c.get("startText", "") for t in want["shown"] + want["hidden"]))
            check(f"{name}: a forward under a note starts open, with “{hide_}” to close it", ok, c)
        else:
            check(f"{name}: starts closed", c.get("starts") == "false", c.get("starts"))
        ok = (c["toggles"] == 1 and c.get("label") == show and c.get("expanded") == "false" and c.get("hiddenAll")
              and all(flat(t) in c["closed"] for t in want["shown"]) and not any(flat(t) in c["closed"] for t in want["hidden"]))
        check(f"{name}: the quote is closed behind “{show}”, the writer's own words stay", ok, c)
        ok = (c.get("labelOpen") == hide_ and c.get("expandedOpen") == "true" and c.get("shownAll") and c.get("hOpen", 0) > c["hClosed"] + 8
              and all(flat(t) in c.get("open", "") for t in want["shown"] + want["hidden"]))
        check(f"{name}: a press opens it in place and the page grows", ok, c)
        check(f"{name}: a second press closes it again", c.get("again", "").replace(hide_, show) == c["closed"] and abs(c.get("hAgain", 0) - c["hClosed"]) < 3, [c.get("again"), c["closed"], c.get("hAgain"), c["hClosed"]])
    g = r.get("cases", {}).get("gmail_reply", {})
    check("open: search in the mail and select + copy reach the quoted text (closed: search does not)", g.get("findOpen") is True and g.get("copyOpen") is True and g.get("findClosed") is False, g)
    f1, f2 = g.get("find1", {}), g.get("find2", {})
    check("closed: the find bar opens the quote for words that stand in it, and finds them there",
          f1.get("open") == "true" and f1.get("sel") == "Shall we meet" and f1.get("inQuote") is True and f1.get("status") != "notfound" and f1.get("h", 0) > g.get("hClosed", 0) + 8, f1)
    check("closed again by hand it stays closed", f1.get("byHand") is True, f1)
    check("a word above and inside: found above first, the quote opened, the next step is inside it",
          f2.get("open") == "true" and f2.get("first") == "Tuesday" and f2.get("firstInQuote") is False and f2.get("second") == "Tuesday" and f2.get("secondInQuote") is True, f2)
    check("words that are nowhere: not found, as before", g.get("find3", {}).get("status") == "notfound", g.get("find3"))
    check("print carries the whole mail and leaves the control out", g.get("print") == {"quoted": True, "control": True}, g.get("print"))
    check("Reply inside the mail is for that mail", (g.get("reply") or "").startswith("gmail_reply@"), g.get("reply"))
    look = g.get("look") or ["", "", "", ""]
    check("the control is quiet: the mail's own text colour thinned, no amber, small", "212, 134, 10" not in look[0] and look[2] == "12px" and look[3] == "inline-block", look)
    check("no picture of a quote was fetched, closed or open", not hits, hits)
    s = r.get("solo", {})
    check("a mail read on its own: the same control, closed", s.get("conversation") is False and s.get("stock") and s.get("toggle") and "Sounds good" in s.get("closed", "") and "Shall we meet" not in s.get("closed", ""), s)
    check("and it opens and closes there too", "Shall we meet" in s.get("open", "") and "Shall we meet" not in s.get("again", "x Shall we meet"), s)
    o = r.get("off", {})
    check("the setting off, while a mail is shown: whole, no control", o.get("toggle") is False and o.get("quoted") == 0 and "Shall we meet" in o.get("text", ""), o)
    oc = r.get("offConversation", {}); last = all_cases[-1]
    if last[3]["fold"] == "yes":
        check("off in a conversation too; on again closes it", oc.get("toggle") is False and r.get("onAgain", {}).get("toggle") is True, [oc, r.get("onAgain")])
    else:
        check("off in a conversation too", oc.get("toggle") is False, oc)
    print("PASSED" if not bad else f"FAILED: {bad}")
    if not bad: shutil.rmtree(root, ignore_errors=True)
    else: print("     logs:", root)
    shutil.rmtree(run, ignore_errors=True)
    sys.exit(1 if bad else 0)

if __name__ == "__main__": main()
