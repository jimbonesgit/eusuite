#!/usr/bin/env python3
"""Headless test of eumail desktop's conversation view (layer/ui/EumailConversation.sys.mjs) on a
COPY of the engine with a throwaway HOME and profile (as ui_test.py; never your install).

    python3 eumail/desktop/tests/conversation_test.py <thunderbird folder>
"""
import http.server, json, os, shutil, signal, subprocess, sys, tempfile, threading
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import family_door_test as D

ME = "Test Person <me@example.invalid>"
def mail(mid, frm, to, subj, date, body, refs=(), html=False, read=True):
    h = (f"From - Thu Nov 19 10:00:00 2026\nX-Mozilla-Status: {'0001' if read else '0000'}\nX-Mozilla-Status2: 00000000\nFrom: {frm}\nTo: {to}\nSubject: {subj}\n"
         f"Date: {date}\nMessage-ID: <{mid}@example.invalid>\n")
    if refs: h += f"In-Reply-To: <{refs[-1]}@example.invalid>\nReferences: " + " ".join(f"<{r}@example.invalid>" for r in refs) + "\n"
    h += "MIME-Version: 1.0\nContent-Type: text/%s; charset=utf-8\n" % ("html" if html else "plain")
    return h + "\n" + body + "\n\n"

def main():
    if len(sys.argv) < 2 or not os.path.isfile(os.path.join(sys.argv[1], "thunderbird")): print(__doc__); sys.exit(2)
    engine = os.path.abspath(sys.argv[1])
    # copies left by earlier runs (each ~350 MB, in memory where /tmp is): those over two hours old go
    for _old in __import__("glob").glob(os.path.join(tempfile.gettempdir(), "eumail-conv-test-*")):
        if __import__("time").time() - os.path.getmtime(_old) > 7200: __import__("shutil").rmtree(_old, ignore_errors=True)
    root = tempfile.mkdtemp(prefix="eumail-conv-test-"); home = os.path.join(root, "home"); app = os.path.join(home, ".local/share/eumail")
    run = tempfile.mkdtemp(prefix="eu-", dir=os.environ.get("EUMAIL_TEST_RUN", "/tmp"))
    os.makedirs(app); D.copy_engine(engine, os.path.join(app, "thunderbird"))
    env = dict(os.environ, HOME=home, XDG_RUNTIME_DIR=run, EUMAIL_HOME=app, XDG_DATA_HOME=home + "/.local/share", XDG_CONFIG_HOME=home + "/.config", XDG_CACHE_HOME=home + "/.cache", MOZ_CRASHREPORTER_DISABLE="1")
    for k in ("DBUS_SESSION_BUS_ADDRESS", "DISPLAY", "WAYLAND_DISPLAY"): env.pop(k, None)
    subprocess.run([os.path.join(D.DESKTOP, "install.sh")], env=env, check=True, stdout=subprocess.DEVNULL)
    hits = []
    class H(http.server.BaseHTTPRequestHandler):   # would a mail's picture be fetched? it must not
        def do_GET(self): hits.append(self.path); self.send_response(404); self.end_headers()
        def log_message(self, *a): pass
    srv = http.server.ThreadingHTTPServer(("127.0.0.1", 0), H); threading.Thread(target=srv.serve_forever, daemon=True).start()
    url = "http://127.0.0.1:%d/pixel.png" % srv.server_address[1]
    with open(os.path.join(app, "layer", "eumail.cfg"), "a") as f: f.write(open(os.path.join(HERE, "conversation_selftest.js")).read())
    profile = os.path.join(app, "profile"); box = os.path.join(profile, "Mail", "pop.example.invalid")
    os.makedirs(box); os.makedirs(os.path.join(profile, "Mail", "Local Folders"))
    A, B = "Anna <anna@example.invalid>", "Ben <ben@example.invalid>"
    fill = "\n".join("A line of the mail, number %d." % i for i in range(30))
    inbox = [
        mail("g1", A, ME, "Garden plan", "Thu, 19 Nov 2026 10:00:00 +0000", "First of the garden.\n" + fill),
        mail("g3", B, ME, "Re: Garden plan", "Thu, 19 Nov 2026 12:00:00 +0000", "Ben here.\n\nOn Thursday, me wrote:\n> My own answer", ["g1", "g2"]),
        mail("g4", A, ME, "Re: Garden plan", "Thu, 19 Nov 2026 13:00:00 +0000", "Newest.\n\n" + fill + "\n\nOn Thursday, Ben wrote:\n> Ben here.\n> more of it", ["g1", "g2", "g3"], read=False),
        mail("l1", A, ME, "Lunch", "Thu, 19 Nov 2026 14:00:00 +0000", "Lunch?").replace("Status: 0001", "Status: 0003"),
        mail("a1", B, ME, "Alone", "Thu, 19 Nov 2026 15:00:00 +0000", "Nothing else."),
        mail("e1", B, ME, "Evil", "Thu, 19 Nov 2026 16:00:00 +0000", "<b>bold</b> <script>1</script> plain words", html=False),
        mail("e2", B, ME, "Re: Evil", "Thu, 19 Nov 2026 17:00:00 +0000",
             "<html><body onload=\"document.documentElement.setAttribute('data-ran','1')\"><p>Hello</p><img src=\"%s\" onerror=\"document.documentElement.setAttribute('data-ran','2')\">"
             "<script>document.documentElement.setAttribute('data-ran','3'); top.evilRan = 1;</script><iframe src=\"%s?frame\"></iframe></body></html>" % (url, url), ["e1"], html=True),
        mail("i1", B, ME, "Inline", "Thu, 19 Nov 2026 18:00:00 +0000", "Two questions."),
        mail("i2", A, ME, "Re: Inline", "Thu, 19 Nov 2026 19:00:00 +0000", "Hi\n> first\nAnswer one.\n> second\nAnswer two.", ["i1"]),
    ]
    inbox += [mail("f1", A, ME, "Far", "Thu, 19 Nov 2026 20:00:00 +0000", "One."), mail("f2", B, ME, "Re: Far", "Thu, 19 Nov 2026 20:10:00 +0000", "Two.", ["f1"])]
    open(os.path.join(box, "Projects"), "w").write(mail("f3", A, ME, "Re: Far", "Thu, 19 Nov 2026 20:20:00 +0000", "Three, filed.", ["f1", "f2"]))
    sent = [mail("g2", ME, A, "Re: Garden plan", "Thu, 19 Nov 2026 11:00:00 +0000", "My own answer.", ["g1"]),
            mail("l2", ME, A, "Re: Lunch", "Thu, 19 Nov 2026 14:30:00 +0000", "Yes!", ["l1"])]
    open(os.path.join(box, "Inbox"), "w").write("".join(inbox)); open(os.path.join(box, "Sent"), "w").write("".join(sent))
    prefs = dict(D.PREFS); prefs.update({"mail.identity.id1.fcc_folder": "mailbox://me@pop.example.invalid/Sent",
        "mail.identity.id1.archive_folder": "mailbox://me@pop.example.invalid/Archives", "mail.identity.id1.archive_enabled": True})
    if "--no-index" in sys.argv: prefs["mailnews.database.global.indexer.enabled"] = False
    with open(os.path.join(profile, "user.js"), "w") as f:
        for k, v in prefs.items(): f.write(f"user_pref({json.dumps(k)}, {json.dumps(v)});\n")
    log = open(os.path.join(root, "thunderbird.log"), "w")
    tb = subprocess.Popen([os.path.join(home, ".local/bin/eumail"), "--headless"], env=env, stdout=log, stderr=log, start_new_session=True)
    path = os.path.join(profile, "eumail-test-conversation.json")
    def done():
        try: return json.load(open(path)).get("stage") == "done"
        except (OSError, ValueError): return False
    D.until(done, 110)
    try: os.kill(tb.pid, signal.SIGTERM); tb.wait(15)
    except Exception: os.killpg(tb.pid, signal.SIGKILL)
    try: r = json.load(open(path))
    except (OSError, ValueError): print(open(os.path.join(root, "thunderbird.log")).read()[-3000:]); sys.exit("no result")
    print(json.dumps(r, indent=1))
    bad = []
    def check(name, ok, got=None):
        print(("ok   " if ok else "FAIL ") + name + ("" if ok else f"   got: {got}"))
        if not ok: bad.append(name)
    check("ran without an error", not r["errors"] and not r.get("console"), [r["errors"], r.get("console")])
    dt = r.get("dates", {}); own = dt.get("own", {}); ca = dt.get("cards", {}).get("rows", {}); ta = dt.get("table", {}).get("rows", {})
    import re as _re
    check("the list's dates are the family's: 2026/11/19 and the time", len(own) == 11 and all(_re.match(r"2026/11/19, \d", v or "") for v in own.values()), own)
    newest = {"Garden plan": "g4", "Evil": "e2", "Inline": "i2", "Far": "f2", "Lunch": "l1", "Alone": "a1"}
    for what, rows in (("cards", ca), ("table", ta)):
        check(f"a conversation's row carries its newest mail's date ({what})", {k: (v or [0, 0])[1] for k, v in rows.items()} == {k: own.get(v) for k, v in newest.items()}, [rows, own])
    check("and the rows stand in that order, newest first", dt.get("cards", {}).get("order") == ["f1", "i1", "e1", "a1", "l1", "g1"], dt.get("cards", {}).get("order"))
    t = r.get("thread", {})
    check("a thread is one page: all its mails, mine from Sent in its place", t.get("visible") and t.get("ids") == "g1,g2,g3,g4" and t.get("me") == "Me", t)
    check("the newest open, the older folded with their first words; Thunderbird's panes away", t.get("open") == "g4" and "First of the garden" in t.get("sub", "") and t.get("stock"), t)
    check("the subject and how many", t.get("title", "").endswith("Garden plan") and t.get("count") == "4 mails", t)
    check("the mail shown is marked read by Thunderbird", r.get("read") and all(r["read"]), r.get("read"))
    h = r.get("height", {}); check("an open mail is as tall as it is (no scrolling inside)", h.get("box", 0) > 300 and h.get("inner"), h)
    q = r.get("quote", {}); check("the quote at the end is folded, a click opens it and the page grows", q.get("there") and q.get("hidden") and q.get("open") and q.get("grew"), q)
    check("an older mail opens in place", r.get("older", {}).get("open") == "g1,g4" and r["older"].get("text"), r.get("older"))
    R, RA, FI = 6, 2, 4   # nsIMsgCompType (ReplyToSender, ReplyAll, ForwardInline), checked below by id only
    check("Reply on an older mail answers that mail", (r.get("replyOld") or [0, ""])[1].startswith("g1@"), r.get("replyOld"))
    check("Reply and Forward at the end act on the newest", (r.get("replyFoot") or [0, ""])[1].startswith("g4@") and (r.get("forwardFoot") or [0, ""])[1].startswith("g4@"), [r.get("replyFoot"), r.get("forwardFoot")])
    check("an open mail's own Reply all is for it", (r.get("replyInside") or [0, ""])[1].startswith("g1@"), r.get("replyInside"))
    check("the window's Reply (toolbar, Ctrl+R, r) is for the mail being read", (r.get("replyWindow") or [0, ""])[1].startswith("g4@"), r.get("replyWindow"))
    d = r.get("deleted", {}); check("Delete inside one mail deletes that one only", d.get("ids") == "g1,g2,g4" and d.get("inbox") == 1 and d.get("still"), d)
    check("a star on one mail is on that one", r.get("star") == [True, False, True], r.get("star"))
    check("a mail of another folder opens in the page", r.get("sentOpen", {}).get("text") and r["sentOpen"].get("folder") == "Sent", r.get("sentOpen"))
    check("one mail with my answer only in Sent is a conversation", r.get("sentOnly", {}).get("visible") and r["sentOnly"]["ids"] == "l1,l2", r.get("sentOnly"))
    check("a mail alone is Thunderbird's own view", r.get("alone") == {"visible": False, "stock": True}, r.get("alone"))
    e = r.get("evil", {}); check("a hostile mail: no script ran, nothing of it in our page", e.get("visible") and e.get("script") is None and e.get("top") == "" and e.get("ours") is False, e)
    check("remote pictures not fetched, Thunderbird's bar says so", not hits and e.get("bar") is True, [hits, e])
    check("an answer between quotes is left whole", r.get("inline") == {"toggle": False, "visible": True}, r.get("inline"))
    if "--no-index" not in sys.argv: check("a mail filed in another folder joins, with the folder's name", r.get("far") == {"ids": "f1,f2,f3", "place": "Projects"}, r.get("far"))
    check("the switch gives the plain view, and back", r.get("off") == {"visible": False, "multi": True} and r.get("onAgain") is True, [r.get("off"), r.get("onAgain")])
    check("the wheel over a mail scrolls the page", r.get("scrollable", 0) > 100 and r.get("wheel", 0) > 50, [r.get("scrollable"), r.get("wheel")])
    c = r.get("closed", {}); check("closed: nothing selected, every page let go", c == {"visible": False, "sel": 0, "pages": 0}, c)
    a = r.get("archived", {}); check("Archive takes the folder's mails of it, not my sent one", a.get("inbox") == [False, False] and a.get("sent") is True, a)
    print("PASSED" if not bad else f"FAILED: {bad}")
    if not bad: shutil.rmtree(root, ignore_errors=True)
    else: print("     logs:", root)
    sys.exit(1 if bad else 0)

if __name__ == "__main__": main()
