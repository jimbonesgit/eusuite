#!/usr/bin/env python3
"""Headless test of eumail desktop's one inbox for every account (layer/ui/EumailUnified.sys.mjs) and of the name
receivers see (layer/ui/EumailNames.sys.mjs; docs/EUMAIL.md §21), on a COPY of the engine with a throwaway HOME and
profile (as ui_test.py; never your install, your profile or your mail).

    python3 eumail/desktop/tests/unified_test.py <thunderbird folder>

Two made-up accounts: a POP one on a .invalid host that is never checked, and one whose Inbox and Sent are on the
stand-in mail server of this machine (imap_standin.py), sending through the stand-in SMTP server of ui_test.py. The
server's Sent holds mails that went out as "Jim B" (as a provider's own pages wrote them) while the account was set up
here as "Robin Something Else". Nothing leaves the machine. ~1 min.
"""
import glob, json, os, shutil, signal, socketserver, subprocess, sys, tempfile, threading, time
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import family_door_test as D
import imap_standin
import ui_test as U

TYPED, SENT = "Robin Something Else", "Jim B"


def mail(frm, to, subj, date, mid, extra=""):
    return (f"From: {frm}\r\nTo: {to}\r\nSubject: {subj}\r\nDate: {date}\r\nMessage-ID: <{mid}>\r\n{extra}"
            f"MIME-Version: 1.0\r\nContent-Type: text/plain; charset=utf-8\r\n\r\nHello.\r\n").encode()


def main():
    if len(sys.argv) < 2 or not os.path.isfile(os.path.join(sys.argv[1], "thunderbird")): print(__doc__); sys.exit(2)
    engine = os.path.abspath(sys.argv[1])
    for old in glob.glob(os.path.join(tempfile.gettempdir(), "eumail-unified-test-*")):
        if time.time() - os.path.getmtime(old) > 7200: shutil.rmtree(old, ignore_errors=True)
    root = tempfile.mkdtemp(prefix="eumail-unified-test-"); home = os.path.join(root, "home"); app = os.path.join(home, ".local/share/eumail")
    run = tempfile.mkdtemp(prefix="eu-", dir=os.environ.get("EUMAIL_TEST_RUN", "/tmp"))
    ok_all = False
    try:
        os.makedirs(app); D.copy_engine(engine, os.path.join(app, "thunderbird"))
        env = dict(os.environ, HOME=home, XDG_RUNTIME_DIR=run, EUMAIL_HOME=app, XDG_DATA_HOME=home + "/.local/share", XDG_CONFIG_HOME=home + "/.config", XDG_CACHE_HOME=home + "/.cache", MOZ_CRASHREPORTER_DISABLE="1")
        for k in ("DBUS_SESSION_BUS_ADDRESS", "DISPLAY", "WAYLAND_DISPLAY"): env.pop(k, None)
        subprocess.run([os.path.join(D.DESKTOP, "install.sh")], env=env, check=True, stdout=subprocess.DEVNULL)
        with open(os.path.join(app, "layer", "eumail.cfg"), "a") as f: f.write(open(os.path.join(HERE, "unified_selftest.js")).read())
        profile = os.path.join(app, "profile"); box = os.path.join(profile, "Mail", "pop.example.invalid")
        os.makedirs(box); os.makedirs(os.path.join(profile, "Mail", "Local Folders"))
        with open(os.path.join(box, "Inbox"), "w") as f:      # the POP account's Inbox: three unread mails of 19 and 20 November
            for frm, subj, mid, date in D.MAILS:
                f.write(f"From - Thu Nov 19 10:00:00 2026\nFrom: {frm}\nTo: me@example.invalid\nSubject: {subj}\n"
                        f"Date: {date}\nMessage-ID: <{mid}>\nX-Mozilla-Status: 0000\nX-Mozilla-Status2: 00000000\n\nHello.\n\n")
        with open(os.path.join(box, "Kept"), "w") as f:       # a folder of the person's own with an unread mail: its count is plain
            f.write("From - Thu Nov 19 10:00:00 2026\nFrom: Dora <dora@example.invalid>\nTo: me@example.invalid\nSubject: Kept\n"
                    "Date: Thu, 19 Nov 2026 09:00:00 +0000\nMessage-ID: <kept@example.invalid>\nX-Mozilla-Status: 0000\nX-Mozilla-Status2: 00000000\n\nHello.\n\n")
        # TEST ONLY: the stand-in servers of this machine
        imap, store = imap_standin.start()
        jim = "jim@example.invalid"
        inbox = store.box("INBOX")
        for m in (mail("Fay <fay@example.invalid>", jim, "Hello Jim", "Thu, 19 Nov 2026 11:00:00 +0000", "hello@example.invalid"),
                  mail("Dora <dora@example.invalid>", jim, "Trip", "Fri, 20 Nov 2026 07:00:00 +0000", "trip1@example.invalid"),
                  mail("Eve <eve@example.invalid>", jim, "Re: Trip", "Tue, 01 Dec 2026 09:00:00 +0000", "trip2@example.invalid", "In-Reply-To: <trip1@example.invalid>\r\nReferences: <trip1@example.invalid>\r\n"),
                  mail("Gus <gus@example.invalid>", jim, "Oldest", "Mon, 02 Nov 2026 09:00:00 +0000", "oldest@example.invalid")):
            inbox.msgs.append([inbox.next, set(), m]); inbox.next += 1
        sent = store.box("Sent")
        for m in (mail(f"Jimmy <{jim}>", "anna@example.invalid", "An old name", "Mon, 05 Oct 2026 09:00:00 +0000", "CAold1@mail.gmail.invalid"),
                  mail(f"{SENT} <{jim}>", "anna@example.invalid", "As the provider's page sent it", "Mon, 09 Nov 2026 09:00:00 +0000", "CAnew1@mail.gmail.invalid"),
                  mail(f"{SENT} <{jim}>", "ben@example.invalid", "And again", "Tue, 10 Nov 2026 09:00:00 +0000", "CAnew2@mail.gmail.invalid"),
                  # written later by a Thunderbird (its Message-ID's form) under the typed name: says nothing of the name before
                  mail(f"{TYPED} <{jim}>", "ben@example.invalid", "From this program", "Wed, 11 Nov 2026 09:00:00 +0000", "0f8fad5b-d9cb-469f-a165-70867728950e@example.invalid")):
            sent.msgs.append([sent.next, {"\\Seen"}, m]); sent.next += 1
        U.Smtp.out = os.path.join(root, "smtp"); os.makedirs(U.Smtp.out)
        smtp = socketserver.ThreadingTCPServer(("127.0.0.1", 0), U.Smtp); smtp.daemon_threads = True
        threading.Thread(target=smtp.serve_forever, daemon=True).start()
        prefs = dict(D.PREFS)
        prefs.update({"mail.smtpservers": "smtp1", "mail.smtp.defaultserver": "smtp1", "mail.smtpserver.smtp1.hostname": "127.0.0.1",
                      "mail.smtpserver.smtp1.port": smtp.server_address[1], "mail.smtpserver.smtp1.authMethod": 1,
                      "mail.smtpserver.smtp1.try_ssl": 0, "mail.smtpserver.smtp1.username": "", "mail.identity.id1.smtpServer": "smtp1",
                      "mail.identity.id1.compose_html": True})
        prefs.update(U.IMAP_PREFS)
        prefs.update({"mail.server.server3.port": imap.server_address[1], "mail.identity.id3.fullName": TYPED, "mail.identity.id3.useremail": jim,
                      "mail.server.server3.login_at_startup": False, "mail.server.server3.check_new_mail": False,
                      "mail.server.server3.autosync_offline_stores": False, "mail.server.server3.offline_download": False})
        with open(os.path.join(profile, "user.js"), "w") as f:
            for k, v in prefs.items(): f.write(f"user_pref({json.dumps(k)}, {json.dumps(v)});\n")

        out = os.path.join(profile, "eumail-test-unified.json")
        log = open(os.path.join(root, "thunderbird.log"), "a")
        tb = subprocess.Popen([os.path.join(home, ".local/bin/eumail"), "--headless"], env=env, stdout=log, stderr=log, start_new_session=True)
        def done():
            try: return json.load(open(out)).get("stage") == "done"
            except (OSError, ValueError): return False
        D.until(done, 240)
        try: os.killpg(tb.pid, signal.SIGTERM); tb.wait(20)
        except Exception:
            try: os.killpg(tb.pid, signal.SIGKILL); tb.wait(5)
            except Exception: pass
        try: r = json.load(open(out))
        except (OSError, ValueError): r = None
        if not r: print(open(os.path.join(root, "thunderbird.log")).read()[-3000:]); sys.exit("no result")
        print(json.dumps(r, indent=1, ensure_ascii=False))
        bad = []
        def check(name, ok, got=None):
            print(("ok   " if ok else "FAIL ") + name + ("" if ok else f"   got: {got}"))
            if not ok: bad.append(name)
        check("the self-test ran without an error", not r.get("errors") and not r.get("console"), [r.get("errors"), r.get("console")])

        # ── one inbox for every account ──
        f = r.get("first") or {}
        check("two accounts: Thunderbird's Unified Folders are laid (under All Folders, out of sight: the one Inbox heads the one list, home_test.py), and kept where Thunderbird keeps the modes",
              f.get("accounts") == 2 and f.get("modes") == ["all", "smart"] and f.get("kept") == "all,smart" and f.get("on") is True, f)
        check("the one inbox is the first thing shown", bool(f.get("one")) and f.get("folder") == f.get("one"), f)
        rows = r.get("rows") or []
        subjects = [x["subject"] for x in rows]
        check("the one inbox lists both accounts' inbox mails", {x["server"] for x in rows} == {"pop3", "imap"} and
              subjects.count("Lunch on Friday?") == 2 and all(s in subjects for s in ("The plan for the garden", "Hello Jim", "Oldest")) and ("Trip" in subjects or "Re: Trip" in subjects), rows)
        check("…sorted by date, the newest first, whichever account a mail came to", len(rows) >= 6 and [x["newest"] for x in rows] == sorted((x["newest"] for x in rows), reverse=True)
              and rows[0]["subject"] in ("Trip", "Re: Trip") and rows[-1]["subject"] == "Oldest", [(x["subject"], x["newest"]) for x in rows])
        l = r.get("list") or {}
        check("conversations in the list there too: one row a conversation, everyone in it named, latest first",
              l.get("threaded") is True and l.get("mode") == "conversation" and l.get("newestFirst") == "1" and len(rows) == 6 and any(x["says"] == "Eve, Dora (2)" for x in rows), [l, [x["says"] for x in rows]])
        check("each account's own folders are still there, and its inbox under the one inbox", l.get("own") == [True, True] and l.get("unified") is True and l.get("under") == [True, True], l)
        check("the one inbox counts both accounts' unread mail", l.get("unread") == [7, 3, 4], l.get("unread"))
        cn = r.get("counts") or []
        check("unread counts: amber for the inboxes alone (the one inbox, each account's), plain figures elsewhere",
              any(c["type"] == "inbox" and c["mode"] == "smart" for c in cn) and any(c["type"] == "inbox" and c["mode"] == "all" for c in cn)
              and any(c["type"] != "inbox" for c in cn) and all(c["plain"] == (c["type"] != "inbox") for c in cn), cn)
        check("the tiles stand in the empty mail area there", l.get("tiles") is True, l)
        fr = r.get("from") or {}
        check("a reply written from the one inbox goes from the address the mail came to",
              (fr.get("server") or {}).get("from") == "jim@example.invalid" and (fr.get("server") or {}).get("subject") == "Re: Hello Jim"
              and (fr.get("pop") or {}).get("from") == "me@example.invalid" and fr.get("folder") is True, fr)
        check("a new mail there starts from the default account, every address to pick from", fr.get("fresh") == "me@example.invalid" and len(fr.get("choices") or []) == 2, fr)
        sw = r.get("switch") or {}
        check("settings: One inbox for every account, off takes it out of the folder list (the accounts' folders stay)",
              sw.get("was") is True and sw.get("off") == [["all"], False, False, False], sw)
        check("settings: on again, it is back at the head and shown", sw.get("on") == [["all", "smart"], True, True, True], sw)

        # ── the name receivers see ──
        b = r.get("before") or {}
        check("before Sent is on this computer: the typed name, and it is said that the sent mail's name will be used",
              b.get("name") == TYPED and b.get("label") == f"People see you as: {TYPED} <{jim}>" and "No sent mail of this address is on this computer yet" in (b.get("note") or "") and b.get("button") is None, b)
        n = r.get("names") or {}
        sent_asked = [what for box, what in store.fetched if box == "Sent"]
        whole = [w for w in sent_asked if "[]" in w or "[TEXT" in w.upper() or "RFC822)" in w.upper() or "RFC822 " in w.upper()]
        check("a new account's Sent list is read at once, unasked (its headers only), and not when that is switched off",
              n.get("readOff") == [TYPED, 0] and n.get("applied") is True and n.get("shown") is True
              and any(x[1] == "SELECT" and x[2] == "Sent" for x in store.log) and bool(sent_asked) and not whole, [n.get("readOff"), n.get("shown"), sent_asked])
        check("once Sent is read: the name its mails carried (the newest not written by Thunderbird), not the typed one",
              n.get("applied") is True and n.get("name") == SENT and n.get("kept") == [TYPED, SENT, "sent"], n)
        check("…said at once at the foot of the window, with one click to keep the typed name",
              n.get("bar") == f"People see you as: {SENT} <{jim}> (as your sent mail did)." and n.get("barButtons") == [f"Keep “{TYPED}”", "Settings", "✕"], [n.get("bar"), n.get("barButtons")])
        check("the other account's name is not touched", n.get("other") == "Test Person", n.get("other"))
        mails = {}
        for name in sorted(os.listdir(U.Smtp.out)):
            raw = open(os.path.join(U.Smtp.out, name), "rb").read().decode("utf-8", "replace")
            subj = next((x[9:].strip() for x in raw.split("\r\n") if x.lower().startswith("subject: ")), "")
            mails[subj] = raw
        frm = lambda s: next((x for x in mails.get(s, "").split("\r\n") if x.lower().startswith("from: ")), None)
        check("the next mail goes out as “Jim B”", n.get("sent1") is True and frm("Name from sent") == f"From: {SENT} <{jim}>", [n.get("sent1"), frm("Name from sent"), list(mails)])
        page = {x[0]: x for x in (n.get("page") or [])}
        mine = page.get(f"People see you as: {SENT} <{jim}>")
        check("settings page: each address says the name people see; the changed one says why and offers the typed name",
              bool(mine) and mine[1] == f"As your sent mail did. At setup you typed “{TYPED}”." and mine[2] == "Use the typed name"
              and f"People see you as: Test Person <me@example.invalid>" in page and page[f"People see you as: Test Person <me@example.invalid>"][2] is None
              and n.get("pageSelect") == "text", [n.get("page"), n.get("pageSelect")])
        check("one click keeps the typed name; it stays, whatever Sent says after", n.get("keepThere") is True and n.get("afterKeep") == [TYPED, "typed", False] and n.get("afterSweep") == TYPED, n)
        check("…and the mail after that goes out under it", n.get("sent2") is True and frm("Name kept typed") == f"From: {TYPED} <{jim}>", frm("Name kept typed"))
        kept = {x[0]: x for x in (n.get("pageKept") or [])}.get(f"People see you as: {TYPED} <{jim}>")
        check("settings page: with the typed name kept, the sent mail's name is offered", bool(kept) and kept[1] == f"Your sent mail said “{SENT}”." and kept[2] == f"Use “{SENT}”", n.get("pageKept"))
        check("settings page: taken there, the sent mail's name is used again", n.get("afterUse") == [SENT, "sent"] and n.get("sent3") is True and frm("Name from sent again") == f"From: {SENT} <{jim}>", [n.get("afterUse"), frm("Name from sent again")])
        ap = r.get("accountPage") or {}
        check("Thunderbird's account settings: the same words under Your Name", ap.get("afterName") == "identity.fullName" and (ap.get("text") or "").startswith(f"People see you as: {SENT} <{jim}>. As your sent mail did.") and ap.get("button") == "Use the typed name", ap)
        odd = [(s, k) for s, raw in mails.items() for k in raw.split("\r\n\r\n")[0].split("\r\n") if "eumail" in k.lower()]
        check("nothing of eumail's in the mails that left", bool(mails) and not odd, odd)
        errs = [x for x in store.log if x[1] == "ERROR"]
        check("the stand-in mail server understood everything it was asked", not errs, errs)
        ok_all = not bad
        print("PASSED" if ok_all else f"FAILED: {bad}")
    finally:
        shutil.rmtree(run, ignore_errors=True)
        if ok_all: shutil.rmtree(root, ignore_errors=True)
        else: print("     logs:", root)
    sys.exit(0 if ok_all else 1)


if __name__ == "__main__": main()
