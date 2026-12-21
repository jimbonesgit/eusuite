#!/usr/bin/env python3
"""Headless test of eumail desktop's composer pane (layer/ui/EumailCompose.sys.mjs; Jim 2026-12-03: arrow keys,
To/Cc/Bcc suggestions, the choice of From) on a COPY of the engine with a throwaway HOME and profile (as ui_test.py;
never your install), over a small made-up mailbox (Inbox + Sent) indexed by Thunderbird's own index.

    python3 eumail/desktop/tests/compose_test.py <thunderbird folder>
"""
import json, os, shutil, signal, subprocess, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import family_door_test as D

ME = "Robin Hale <robin@hale.invalid>"
# (from, to, subject, days ago): Sarah Chen often and lately; Sarah Old once, long ago; Sam a few; Anna and Annika;
# Tom only in the Sent folder (the person wrote to him)
INBOX = ([("Sarah Chen <sarah.chen@north.invalid>", ME, f"Plans {i}", i * 3) for i in range(12)]
         + [("Sarah Old <sarah.old@past.invalid>", ME, "Long ago", 700)]
         + [("Sam Ward <sam@ward.invalid>", ME, f"Sam {i}", 40 + i) for i in range(3)]
         + [("Anna Berg <anna@berg.invalid>", ME, f"Anna {i}", 5 + i) for i in range(5)]
         + [("Annika Lund <annika@lund.invalid>", ME, "Hej", 300)]
         # Dana Moor: forty mails at an address left three years ago, two this week at the one in use
         + [("Dana Moor <dana@old-job.invalid>", ME, f"Old {i}", 1100 + i * 5) for i in range(40)]
         + [("Dana Moor <dana@now.invalid>", ME, f"New {i}", 2 + i) for i in range(2)])
PNG = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg=="


def gmail(sig, text="Hi."):
    """A mail as Gmail's page writes it: text and HTML, the signature in its gmail_signature div after Gmail's "-- ";
    a quoted mail before it carries someone else's signature, which must not be taken."""
    return ("multipart/alternative; boundary=\"b1\"",
            f"--b1\nContent-Type: text/plain; charset=UTF-8\n\n{text}\n\n-- \nsignature\n"
            f"--b1\nContent-Type: text/html; charset=UTF-8\n\n<div dir=\"ltr\">{text}<br><blockquote class=\"gmail_quote\">"
            f"<div class=\"gmail_signature\" data-smartmail=\"gmail_signature\">Someone Else, quoted</div></blockquote>"
            f"<span class=\"gmail_signature_prefix\">-- </span><br><div dir=\"ltr\" class=\"gmail_signature\" data-smartmail=\"gmail_signature\">"
            f"{sig}</div></div>\n--b1--\n")


SIG = (f'<b>Robin Sig</b><br>Office line<script>alert(1)</script><img src="https://pics.invalid/logo.png" alt="Logo">'
       f'<img src="data:image/png;base64,{PNG}" alt="dot"><a href="javascript:alert(2)">bad link</a> <a href="https://hale.invalid/">site</a>'
       f'<span onclick="alert(3)" style="color:#c60">orange</span><span style="background:url(https://pics.invalid/bg.png)">ground</span>')
DASH = ("text/plain; charset=UTF-8", "Hi.\n\n-- \nRobin Dash\n+1 555 0100\n")
SENT = [(ME, "Tom Reed <tom@reed.invalid>", f"To Tom {i}", 2 + i) + ((gmail("Robin Hale<br>Main line"),) if i == 0 else ()) for i in range(4)]
# signatures (2026-12-18): sig@ as Gmail writes them (the newest wins, cleaned), dash@ a plain "-- " block (a reply's quote
# after it in the newest), club@ none
SENT += [("Robin Sig <sig@hale.invalid>", "a@b.invalid", "Sig new", 1, gmail(SIG)), ("Robin Sig <sig@hale.invalid>", "a@b.invalid", "Sig old", 50, gmail("Old signature"))]
SENT += [("Robin Dash <dash@hale.invalid>", "a@b.invalid", "Dash 0", 3, ("text/plain; charset=UTF-8", DASH[1] + "\nOn Mon, 1 Dec 2026, Ann <a@b.invalid> wrote:\n> quoted\n> -- \n> Ann\n"))]
SENT += [("Robin Dash <dash@hale.invalid>", "a@b.invalid", f"Dash {i}", 3 + i, DASH) for i in (1, 2)]
# sent from other addresses of the person's own: one with two names over time, one used less, one with no name
SENT += [("R. Hale <office@hale.invalid>", "a@b.invalid", f"Office old {i}", 400 + i) for i in range(3)]
SENT += [('"Hale, Robin (Office)" <Office@hale.invalid>', "a@b.invalid", f"Office {i}", 5 + i) for i in range(3)]
SENT += [("club@hale.invalid", "a@b.invalid", f"Club {i}", 30 + i) for i in range(2)]


def mbox(path, mails, tag):
    import email.utils, time
    with open(path, "w") as f:
        for n, (frm, to, subj, ago, *rest) in enumerate(mails):
            date = email.utils.formatdate(time.time() - ago * 86400)
            kind, body = rest[0] if rest else ("text/plain; charset=UTF-8", "Hello.\n")
            f.write(f"From - Thu Nov 19 10:00:00 2026\nFrom: {frm}\nTo: {to}\nSubject: {subj}\nDate: {date}\n"
                    f"Message-ID: <{tag}{n}@test.invalid>\nMIME-Version: 1.0\nContent-Type: {kind}\n"
                    f"X-Mozilla-Status: 0001\nX-Mozilla-Status2: 00000000\n\n{body}\n")


def main():
    if len(sys.argv) < 2 or not os.path.isfile(os.path.join(sys.argv[1], "thunderbird")): print(__doc__); sys.exit(2)
    engine = os.path.abspath(sys.argv[1])
    # copies left by earlier runs (each ~350 MB, in memory where /tmp is): those over two hours old go
    for _old in __import__("glob").glob(os.path.join(tempfile.gettempdir(), "eumail-compose-test-*")):
        if __import__("time").time() - os.path.getmtime(_old) > 7200: __import__("shutil").rmtree(_old, ignore_errors=True)
    root = tempfile.mkdtemp(prefix="eumail-compose-test-"); home = os.path.join(root, "home"); app = os.path.join(home, ".local/share/eumail")
    run = tempfile.mkdtemp(prefix="eu-", dir=os.environ.get("EUMAIL_TEST_RUN", "/tmp"))
    os.makedirs(app); D.copy_engine(engine, os.path.join(app, "thunderbird"))
    env = dict(os.environ, HOME=home, XDG_RUNTIME_DIR=run, EUMAIL_HOME=app, XDG_DATA_HOME=home + "/.local/share", XDG_CONFIG_HOME=home + "/.config", XDG_CACHE_HOME=home + "/.cache", MOZ_CRASHREPORTER_DISABLE="1")
    for k in ("DBUS_SESSION_BUS_ADDRESS", "DISPLAY", "WAYLAND_DISPLAY"): env.pop(k, None)
    # a stand-in eufiles for Attach… (eufiles-desktop PickMode's answer: the paths into --out, NUL after each; 4 = closed)
    picks = os.path.join(home, "Picks"); os.makedirs(picks); os.makedirs(os.path.join(home, ".config/eufiles"))
    for n in ("Notes one.txt", "Scan of the lease.pdf"): open(os.path.join(picks, n), "w").write("x\n")
    open(os.path.join(home, ".config/eufiles/system-role.json"), "w").write('{"on": true}')
    standin = os.path.join(root, "eufiles-standin")
    open(standin, "w").write("#!/bin/sh\nprintf '%s\\n' \"$@\" > \"$0.args\"\n[ -n \"$EUFILES_STANDIN_CANCEL\" ] && exit 4\n"
                             "for a; do case \"$a\" in --out=*) o=\"${a#--out=}\";; esac; done\n"
                             f"printf '%s\\0%s\\0' '{picks}/Notes one.txt' '{picks}/Scan of the lease.pdf' > \"$o\"\n")
    os.chmod(standin, 0o755); env["EUMAIL_EUFILES"] = standin
    subprocess.run([os.path.join(D.DESKTOP, "install.sh")], env=env, check=True, stdout=subprocess.DEVNULL)
    with open(os.path.join(app, "layer", "eumail.cfg"), "a") as f: f.write(open(os.path.join(HERE, "compose_selftest.js")).read())
    profile = os.path.join(app, "profile"); box = os.path.join(profile, "Mail", "pop.compose.invalid")
    os.makedirs(box); os.makedirs(os.path.join(profile, "Mail", "Local Folders"))
    mbox(os.path.join(box, "Inbox"), INBOX, "in"); mbox(os.path.join(box, "Sent"), SENT, "sent")
    prefs = dict(D.PREFS)
    for k in list(prefs):
        if k.startswith("mail.server.server1.") or k.startswith("mail.identity.id1."): del prefs[k]
    prefs.update({"mail.identity.id1.fullName": "Robin Hale", "mail.identity.id1.useremail": "robin@hale.invalid", "mail.identity.id1.valid": True,
        "mail.identity.id1.fcc_folder": "mailbox://robin@pop.compose.invalid/Sent", "mail.identity.id1.compose_html": True,
        "mail.server.server1.type": "pop3", "mail.server.server1.hostname": "pop.compose.invalid", "mail.server.server1.userName": "robin",
        "mail.server.server1.name": "Robin (made up)", "mail.server.server1.directory-rel": "[ProfD]Mail/pop.compose.invalid",
        "mail.server.server1.login_at_startup": False, "mail.server.server1.check_new_mail": False,
        "network.proxy.type": 1, "network.proxy.http": "127.0.0.1", "network.proxy.http_port": 9, "network.proxy.ssl": "127.0.0.1", "network.proxy.ssl_port": 9,
        "eumail.test.count": len(INBOX) + len(SENT)})
    with open(os.path.join(profile, "user.js"), "w") as f:
        for k, v in prefs.items(): f.write(f"user_pref({json.dumps(k)}, {json.dumps(v)});\n")
    log = open(os.path.join(root, "thunderbird.log"), "w")
    tb = subprocess.Popen([os.path.join(home, ".local/bin/eumail"), "--headless"], env=env, stdout=log, stderr=log, start_new_session=True)
    path = os.path.join(profile, "eumail-test-compose.json")
    def done():
        try: return json.load(open(path)).get("stage") == "done"
        except (OSError, ValueError): return False
    D.until(done, 240)
    try: os.kill(tb.pid, signal.SIGTERM); tb.wait(20)
    except Exception: os.killpg(tb.pid, signal.SIGKILL)
    log.close()
    try: r = json.load(open(path))
    except (OSError, ValueError): r = {}
    print(json.dumps(r, indent=1))
    fails = []
    def check(name, ok, got=None):
        print(("ok   " if ok else "FAIL ") + name + ("" if ok else f"   got: {got}"))
        if not ok: fails.append(name)
    check("ran without an error", bool(r) and not r.get("errors"), r.get("errors"))
    at = r.get("attach") or {}
    check("Attach… asks eufiles, when it stands in for GNOME Files, and attaches what it hands back",
          at.get("names") == ["Notes one.txt", "Scan of the lease.pdf"] and "--pick" in (at.get("asked") or "") and "--multiple" in (at.get("asked") or ""), at)
    check("eufiles closed without a choice attaches nothing, and the system's chooser is not opened instead", at.get("afterCancel") == 2, at)
    k = r.get("keys") or {}
    for f in ("to", "cc", "bcc", "subject"):
        x = k.get(f) or {}
        check(f"arrows in {f}: ← ← → Home End move the caret", x.get("focused") and [x.get("afterLeft"), x.get("afterLeft2"), x.get("afterRight"), x.get("afterHome"), x.get("afterEnd")] == [5, 4, 5, 0, 6], x)
    e = k.get("editor") or {}
    check("arrows in the text: ← ↑ → ↓ move the caret", e.get("focused") and e.get("start") == [2, 5] and e.get("afterLeft") == [2, 4] and (e.get("afterUp") or [9])[0] == 1
          and e.get("afterRight") == [1, e["afterUp"][1] + 1] and (e.get("afterDown") or [9])[0] == 2, e)
    check("arrows in the text: Home, End, Ctrl+Home", e.get("afterHome") == [2, 0] and e.get("afterEnd") == [2, 10] and e.get("afterCtrlHome") == [0, 0], e)
    check("arrows in the text: the keyboard stays in the text (it went to the side bar's button)", e.get("focusLeft") and e.get("focusUp") and e.get("focusEnd") and e.get("focusAll"), e)
    check("Shift+End still selects", e.get("shiftEnd") == "first line", e.get("shiftEnd"))
    f = e.get("fmt") or {}
    check("Ctrl+B, Ctrl+I, Ctrl+U format the selection and leave it selected, the keyboard in the text",
          f.get("bold") is True and f.get("italic") is True and f.get("underline") is True and f.get("stillSelected") == "first line" and f.get("focus") is True, f)
    check("Ctrl+B again takes bold off; Caps Lock makes no difference", f.get("boldOff") is True and f.get("capsLock") is True, f)
    check("Ctrl+Z undoes a format, Ctrl+Shift+Z brings it back", f.get("undo") is True and f.get("redo") is True, f)
    check("formats taken off again leave plain text", f.get("plainAgain") is True, f)
    k = e.get("keys") or {}
    k = {n: (v.replace("\xa0", " ") if isinstance(v, str) else v) for n, v in k.items()}  # the editor keeps a leading space as a hard one
    check("Ctrl+A takes the whole text; Ctrl+Shift+→ a word", k.get("all") is True and k.get("wordSel") == "first", k)
    check("Ctrl+X, Ctrl+V cut and paste; Ctrl+Backspace and Ctrl+Delete take a word; Ctrl+Z gives it back",
          k.get("cut") == " line" and k.get("paste") == "first line" and k.get("wordBack") == " line" and k.get("undoType") == "first line"
          and k.get("wordDel") == "first" and k.get("end") == "first line" and k.get("focus") is True, k)
    check("Ctrl+V keeps a web page's form without its colours and typeface; Ctrl+Shift+V pastes the words alone; undo takes either back",
          "<b" in (k.get("richPaste") or "") and "color" not in (k.get("richPaste") or "") and "Comic" not in (k.get("richPaste") or "") and k.get("plainPaste") == "PASTEDfirst line" and k.get("afterPaste") == "first line", k)
    sc = e.get("scroll") or {}
    check("the long text scrolls", sc.get("scrolls") is True, sc)
    check("an arrow with the caret in sight leaves the scroll alone", sc.get("moved") and all(m == 0 for m in sc["moved"]), sc.get("moved"))
    check("arrows that take the caret out of sight bring it back", sc.get("followsDown") is True and sc.get("followsUp") is True
          and sc.get("downScrolled", 0) > sc.get("upScrolled", 0), sc)
    s = r.get("suggest") or {}
    first = (s.get("sa") or [{}])[0].get("text", "")
    check("To: 'sa' suggests Sarah Chen first (most and newest), with her address", first.startswith("Sarah Chen") and "sarah.chen@north.invalid" in first, s.get("sa"))
    check("To: Sarah Old and Sam are offered too", any("sarah.old" in x["text"] for x in s.get("sa", [])) and any("sam@ward" in x["text"] for x in s.get("sa", [])), s.get("sa"))
    check("To: ↓ ↑ move the choice", s.get("afterDown") == 1 and s.get("afterUp") == 0, [s.get("afterDown"), s.get("afterUp")])
    check("To: Enter takes it", s.get("picked") == "Sarah Chen <sarah.chen@north.invalid>, ", s.get("picked"))
    check("To: after the comma, 'ann' offers Anna (recent) before Annika", [x["text"][:4] for x in s.get("afterComma", [])][:2] == ["Anna", "Anni"], s.get("afterComma"))
    check("To: Tab takes it", s.get("picked2") == "Sarah Chen <sarah.chen@north.invalid>, Anna Berg <anna@berg.invalid>, ", s.get("picked2"))
    check("To: nothing for 'zz'", s.get("none") == 0, s.get("none"))
    check("To: an address-book card is offered", any("bob@book.invalid" in x["text"] for x in s.get("book", [])), s.get("book"))
    check("To: Esc closes the list", s.get("escClosed") is True, s.get("escClosed"))
    dn = s.get("dana") or []
    check("one person with two addresses: the one in use comes first, the one long left after it", len(dn) >= 2 and "dana@now.invalid" in dn[0] and "dana@old-job.invalid" in dn[1], dn)
    check("Cc: Tom (only written to, from Sent) is offered", any("tom@reed.invalid" in x for x in s.get("cc", [])), s.get("cc"))
    fr = r.get("from") or {}
    check("From: one address, no row", fr.get("oneHidden") is True, fr)
    check("From: ⋯ offers another address to send from", "Send from another address…" in (fr.get("menu") or []), fr.get("menu"))
    check("From: ⋯ lists the addresses the sent mail shows, the most used first, with the name last used", (fr.get("found") or [])[:5] == [
        "Hale, Robin (Office) <Office@hale.invalid> (6 sent)", "Robin Dash <dash@hale.invalid> (3 sent)", "Robin Sig <sig@hale.invalid> (2 sent)",
        "club@hale.invalid (2 sent)", "All 4 of them"], fr.get("found"))
    check("From: eumail's settings page lists them too", fr.get("page") == fr.get("found"), fr.get("page"))
    check("From: one click sets it up and writes from it, its name on it, the account's signature not", fr.get("added") == ["Office@hale.invalid", "Hale, Robin (Office)", "", True], fr.get("added"))
    check("From: what is set up is no longer offered", fr.get("left") == ["Robin Dash <dash@hale.invalid> (3 sent)", "Robin Sig <sig@hale.invalid> (2 sent)",
        "club@hale.invalid (2 sent)", "All 3 of them"], fr.get("left"))
    check("From: that opens Thunderbird's identities of the account", fr.get("settingsTab") and fr.get("identitiesList"), fr)
    check("From: a second address → the row in the open pane and in a new one", fr.get("twoShown") and fr.get("newPaneShown") and len(fr.get("options") or []) == 2, fr)
    check("From: choosing it sends from it", fr.get("chosen") == "robin.alias@hale.invalid", fr.get("chosen"))
    sg = r.get("sig") or {}
    check("signatures: ran without an error", not sg.get("error"), sg.get("error"))
    h = (sg.get("html") or ["", None])
    check("signatures: an address added takes Gmail's signature from its newest mail, as HTML", h[1] is True and "<b>Robin Sig</b><br>Office line" in (h[0] or "")
          and "Old signature" not in h[0] and "Someone Else" not in h[0], h)
    check("signatures: what came is cleaned (no script, no handler, no javascript: link, no remote picture or ground; its alt text, the inline picture, the plain link and colour kept)",
          all(x not in (h[0] or "x<script") for x in ("<script", "alert", "onclick", "javascript:", "pics.invalid", "url("))
          and "Logo" in h[0] and f"data:image/png;base64,{PNG}" in h[0] and 'href="https://hale.invalid/"' in h[0] and "color:#c60" in h[0].replace(" ", ""), h[0])
    ps = (sg.get("paneSig") or "").replace(" ", "")
    check("signatures: the pane writing from it shows it at once, its colour and inline picture with it, nothing remote",
          sg.get("paneFrom") == "sig@hale.invalid" and "RobinSig" in ps and "data:image/png" in ps and "color:#c60" in ps and "pics.invalid" not in ps, [sg.get("paneFrom"), sg.get("paneSig")])
    check("signatures: a plain '-- ' signature the same in the newest mails comes as plain text, the quote after it left", sg.get("plain") == ["Robin Dash\n+1 555 0100", False], sg.get("plain"))
    check("signatures: an address with none gets none", sg.get("none") == ["", False], sg.get("none"))
    off = sg.get("offered") or []
    check("signatures: the address set up from the start is offered the one found on the settings page, and only it",
          len(off) == 1 and off[0].startswith("Signature found for robin@hale.invalid") and "Robin Hale\nMain line" in off[0] and off[0].endswith("| Take it"), off)
    check("signatures: nothing changed before the click", sg.get("untouched") == ["", False], sg.get("untouched"))
    check("signatures: the click takes it", (sg.get("taken") or [""])[0] == "Robin Hale<br>Main line" and sg["taken"][1] is True, sg.get("taken"))
    check("signatures: once taken, not offered again", sg.get("afterTaken") == [], sg.get("afterTaken"))
    dif = sg.get("differs") or []
    check("signatures: one of the person's own that differs is offered to replace, and kept until clicked",
          len(dif) == 1 and "Use it instead of yours" in dif[0] and sg.get("keptOwn") == ["My own words", False], [dif, sg.get("keptOwn")])
    import re as _re
    ln = r.get("lines") or {}
    mails = {}
    for part in _re.split(r"(?m)^From - ", ln.get("raw") or "")[1:]:
        head, _, body = part.partition("\r\n\r\n")
        m = _re.search(r"Subject: (.*)", head)
        if m: mails[m.group(1).strip()] = (head, body)
    WANT = "Hello Anna,\r\n\r\nFirst paragraph.\r\nSecond line.\r\n\r\nRobin"
    check("lines: the three mails were queued, none sent anywhere", ln.get("queued") == 3 and not ln.get("error"), [ln.get("queued"), ln.get("error")])
    h, b = mails.get("Lines plain", ("", ""))
    check("lines: a mail with no formatting goes out as plain text with every line and blank line as typed", "text/plain" in h and b.rstrip("\r\n") == WANT, b)
    h, b = mails.get("Lines rich", ("", ""))
    check("lines: a mail with bold in it carries the same lines in its plain half, and the HTML", "multipart/alternative" in h and WANT + "*bold*" in b and "<div>First paragraph.</div><div>Second line.</div>" in b, b[:600])
    h, b = mails.get("Lines chosen plain", ("", ""))
    check("lines: with 'Plain text only' chosen, the same", ln.get("chosenPlain") is True and "text/plain" in h and b.rstrip("\r\n") == WANT, b)
    check("lines: the pane's own plain text has one break a line, a blank line once", ln.get("text") == WANT.replace("\r\n", "\n") and ln.get("chosenPlainText") == WANT.replace("\r\n", "\n"), [ln.get("text"), ln.get("chosenPlainText")])
    sp = r.get("spell") or {}
    check("spelling: a misspelt word in the text is marked", (sp.get("underlined") or 0) >= 1, sp)
    check("spelling: a right click on it opens a menu with suggestions, Add to dictionary and the editing commands",
          sp.get("opened") and "misspelled" in (sp.get("items") or []) and all(x in sp["items"] for x in ("Add to dictionary", "Ignore this word", "Cut", "Copy", "Paste", "Select all")), sp.get("items"))
    check("spelling: choosing a suggestion replaces the word", sp.get("after") == "The quick brown fox is misspelled today", sp.get("after"))
    check("PDF attachments: eumail's hand-over to eubrowser is in place (Thunderbird's AttachmentInfo as expected)", r.get("pdfWrapped") is True, r.get("pdfWrapped"))
    print(f"\n{len(fails)} failed" if fails else "\nall passed", "  (log:", os.path.join(root, "thunderbird.log") + ")")
    shutil.rmtree(run, ignore_errors=True)
    sys.exit(1 if fails else 0)

if __name__ == "__main__":
    main()
