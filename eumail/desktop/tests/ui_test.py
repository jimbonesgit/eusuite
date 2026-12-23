#!/usr/bin/env python3
"""Headless test of eumail desktop's own touches (layer/ui: the name and mark, the first
window's size, the side bar off, the gear, the ✕ over a mail, empty folders, the start page,
the tab and conversation defaults) — on a COPY of the engine, a throwaway HOME and profile
(never your install, your profile or ~/.thunderbird), exactly as family_door_test.py runs.

    python3 eumail/desktop/tests/ui_test.py <thunderbird folder>

It starts eumail three times: the second start shows that the size given to the window in the
first is the size it opens at; the third has eumail lent to a stand-in host (as into eubrowser's
tab, with a stand-in eushell) and an account whose Drafts and Sent are on a mail server
(imap_standin.py, on this machine), for what one Send shows and says.
"""
import json, os, re, signal, socket, socketserver, stat, subprocess, sys, tempfile, threading, time
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import family_door_test as D
import imap_standin


class Smtp(socketserver.StreamRequestHandler):
    """A stand-in mail server on 127.0.0.1 (TEST ONLY): takes every mail and writes it to a file."""
    out = None

    def handle(self):
        w = lambda line: self.wfile.write((line + "\r\n").encode())
        w("220 test ESMTP")
        while True:
            line = self.rfile.readline()
            if not line:
                return
            cmd = line.decode("utf-8", "replace").strip().upper()
            if cmd.startswith("EHLO"):
                self.wfile.write(b"250-test\r\n250-8BITMIME\r\n250 SIZE 10000000\r\n")
            elif cmd.startswith("HELO") or cmd.startswith("MAIL") or cmd.startswith("RCPT") or cmd.startswith("RSET") or cmd.startswith("NOOP"):
                w("250 ok")
            elif cmd == "DATA":
                w("354 go on")
                data = b""
                while not data.endswith(b"\r\n.\r\n"):
                    chunk = self.rfile.readline()
                    if not chunk:
                        return
                    data += chunk
                n = len(os.listdir(Smtp.out))
                with open(os.path.join(Smtp.out, f"{n:02d}.eml"), "wb") as f:
                    f.write(data[:-5])
                w("250 queued")
            elif cmd == "QUIT":
                w("221 bye")
                return
            else:
                w("250 ok")


def fake_eumeter(path, got):
    """A stand-in for eumeter's family socket (TEST ONLY): notes each question, answers ok."""
    os.makedirs(os.path.dirname(path), exist_ok=True)
    os.chmod(os.path.dirname(path), stat.S_IRWXU)
    srv = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
    srv.bind(path); srv.listen(4)

    def serve():
        while True:
            try:
                c, _ = srv.accept()
            except OSError:
                return
            with c:
                line = c.makefile().readline()
                try:
                    got.append(json.loads(line))
                except ValueError:
                    got.append(line)
                c.sendall(b'{"ok": true}\n')
    threading.Thread(target=serve, daemon=True).start()
    return srv


# TEST ONLY (the third start): an account whose Drafts and Sent are on a mail server, the stand-in on this machine
IMAP_PREFS = {
    "mail.accountmanager.accounts": "account1,account2,account3", "mail.account.account3.identities": "id3", "mail.account.account3.server": "server3",
    "mail.identity.id3.fullName": "Server Person", "mail.identity.id3.useremail": "server@example.invalid", "mail.identity.id3.valid": True,
    "mail.identity.id3.smtpServer": "smtp1", "mail.identity.id3.compose_html": True,
    "mail.identity.id3.draft_folder": "imap://me@127.0.0.1/Drafts", "mail.identity.id3.drafts_folder_picker_mode": "1",
    "mail.identity.id3.fcc": True, "mail.identity.id3.fcc_folder": "imap://me@127.0.0.1/Sent", "mail.identity.id3.fcc_folder_picker_mode": "1",
    "mail.server.server3.type": "imap", "mail.server.server3.hostname": "127.0.0.1", "mail.server.server3.userName": "me",
    "mail.server.server3.name": "Server account", "mail.server.server3.socketType": 0, "mail.server.server3.authMethod": 3,
    "mail.server.server3.login_at_startup": False, "mail.server.server3.check_new_mail": False,
    "mail.server.server3.directory-rel": "[ProfD]ImapMail/127.0.0.1",
}


def stand_in_shell(path, heard):
    """TEST ONLY: what eumail says to eushell (the family's GNOME extension), each line answered ok."""
    srv = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM); srv.bind(path); srv.listen(8)
    def one(c):
        f = c.makefile("rwb")
        try:
            for line in f:
                try: o = json.loads(line)
                except ValueError: o = {"raw": line.decode("utf-8", "replace")}
                heard.append((time.time() * 1000, "eushell", o if isinstance(o, dict) else {"raw": o}))
                f.write(b'{"ok": true}\n'); f.flush()
        except OSError: pass
    def serve():
        while True:
            try: c, _ = srv.accept()
            except OSError: return
            threading.Thread(target=one, args=(c,), daemon=True).start()
    threading.Thread(target=serve, daemon=True).start()
    return srv


def stand_in_host(path, heard):
    """TEST ONLY: a host (as eubrowser) that asks for eumail in a tab of its own, mirrored, and notes what it is told."""
    c = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM); c.connect(path)
    f = c.makefile("rwb")
    f.write(json.dumps({"op": "tab", "act": "lend", "host": "eubrowser", "mirror": True}).encode() + b"\n"); f.flush()
    def read():
        try:
            for line in f:
                try: o = json.loads(line)
                except ValueError: o = {"raw": line.decode("utf-8", "replace")}
                heard.append((time.time() * 1000, "host", o if isinstance(o, dict) else {"raw": o}))
            heard.append((time.time() * 1000, "host", {"line": "ended"}))
        except (OSError, ValueError): pass
    threading.Thread(target=read, daemon=True).start()
    return c


def main():
    if len(sys.argv) < 2 or not os.path.isfile(os.path.join(sys.argv[1], "thunderbird")):
        print(__doc__); sys.exit(2)
    engine = os.path.abspath(sys.argv[1])
    # copies left by earlier runs (each ~350 MB, in memory where /tmp is): those over two hours old go
    for _old in __import__("glob").glob(os.path.join(tempfile.gettempdir(), "eumail-ui-test-*")):
        if __import__("time").time() - os.path.getmtime(_old) > 7200: __import__("shutil").rmtree(_old, ignore_errors=True)
    root = tempfile.mkdtemp(prefix="eumail-ui-test-")
    home = os.path.join(root, "home")
    run = tempfile.mkdtemp(prefix="eu-", dir=os.environ.get("EUMAIL_TEST_RUN", "/tmp"))
    app = os.path.join(home, ".local/share/eumail")
    os.makedirs(app)
    D.copy_engine(engine, os.path.join(app, "thunderbird"))
    env = dict(os.environ, HOME=home, XDG_RUNTIME_DIR=run, EUMAIL_HOME=app,
               XDG_DATA_HOME=os.path.join(home, ".local/share"), XDG_CONFIG_HOME=os.path.join(home, ".config"),
               XDG_CACHE_HOME=os.path.join(home, ".cache"), MOZ_CRASHREPORTER_DISABLE="1")
    env.pop("DBUS_SESSION_BUS_ADDRESS", None)
    subprocess.run([os.path.join(D.DESKTOP, "install.sh")], env=env, check=True, stdout=subprocess.DEVNULL)
    with open(os.path.join(app, "layer", "eumail.cfg"), "a") as f:   # TEST ONLY, in the throwaway copy
        f.write(open(os.path.join(HERE, "ui_selftest.js")).read())

    profile = os.path.join(app, "profile")
    box = os.path.join(profile, "Mail", "pop.example.invalid")
    os.makedirs(box, exist_ok=True); os.makedirs(os.path.join(profile, "Mail", "Local Folders"), exist_ok=True)
    with open(os.path.join(box, "Inbox"), "w") as f:
        for frm, subj, mid, date in D.MAILS:
            f.write(f"From - Thu Nov 19 10:00:00 2026\nFrom: {frm}\nTo: me@example.invalid\nSubject: {subj}\n"
                    f"Date: {date}\nMessage-ID: <{mid}>\nX-Mozilla-Status: 0000\nX-Mozilla-Status2: 00000000\n\nHello.\n\n")
    open(os.path.join(box, "Receipts"), "w").close()          # a folder with nothing in it
    with open(os.path.join(box, "Kept"), "w") as f:            # a folder with one mail
        f.write("From - Thu Nov 19 10:00:00 2026\nFrom: Dora <dora@example.invalid>\nTo: me@example.invalid\nSubject: Kept\n"
                "Date: Thu, 19 Nov 2026 09:00:00 +0000\nMessage-ID: <kept@example.invalid>\nX-Mozilla-Status: 0001\nX-Mozilla-Status2: 00000000\n\nHello.\n\n")
    prefs = dict(D.PREFS); prefs.pop("mailnews.start_page.enabled", None)
    # TEST ONLY: a mail server on this machine for the composer's sends (nothing leaves it)
    Smtp.out = os.path.join(root, "smtp"); os.makedirs(Smtp.out)
    smtp = socketserver.ThreadingTCPServer(("127.0.0.1", 0), Smtp); smtp.daemon_threads = True
    threading.Thread(target=smtp.serve_forever, daemon=True).start()
    prefs.update({"mail.smtpservers": "smtp1", "mail.smtp.defaultserver": "smtp1", "mail.smtpserver.smtp1.hostname": "127.0.0.1",
                  "mail.smtpserver.smtp1.port": smtp.server_address[1], "mail.smtpserver.smtp1.authMethod": 1,
                  "mail.smtpserver.smtp1.try_ssl": 0, "mail.smtpserver.smtp1.username": "", "mail.identity.id1.smtpServer": "smtp1",
                  "mail.identity.id1.compose_html": True})
    # TEST ONLY: a stand-in eumeter on the family socket, and a program that says it opens text files
    asked = []
    eumeter = fake_eumeter(os.path.join(run, "eu", "eumeter.sock"), asked)
    marker = os.path.join(root, "opened-with.txt")
    viewer = os.path.join(root, "test-viewer.sh")
    with open(viewer, "w") as f:
        f.write(f"#!/bin/sh\ncp \"$1\" {json.dumps(marker)}\n")
    os.chmod(viewer, 0o755)
    apps = os.path.join(home, ".local/share/applications"); os.makedirs(apps, exist_ok=True)
    with open(os.path.join(apps, "test-viewer.desktop"), "w") as f:
        f.write(f"[Desktop Entry]\nType=Application\nName=Test viewer\nExec={viewer} %f\nMimeType=text/plain;\n")
    look = os.path.abspath(sys.argv[sys.argv.index("--look") + 1]) if "--look" in sys.argv else None   # pictures of the gear and the settings page, kept there
    if look: prefs["eumail.test.look"] = True
    with open(os.path.join(profile, "user.js"), "w") as f:
        for k, v in prefs.items():
            f.write(f"user_pref({json.dumps(k)}, {json.dumps(v)});\n")

    failures = []

    def check(name, ok, got=None):
        print(("ok   " if ok else "FAIL ") + name + ("" if ok else f"   got: {got}"))
        if not ok: failures.append(name)

    def start(no, wait=90, at=None):
        """One start of eumail; `at` maps a stage the self-test writes to what the test does then (once)."""
        at = dict(at or {})
        log = open(os.path.join(root, f"thunderbird-{no}.log"), "w")
        tb = subprocess.Popen([os.path.join(home, ".local/bin/eumail"), "--headless"], env=dict(env, EUMAIL_TEST_RUN_NO=str(no)),
                              stdout=log, stderr=log, start_new_session=True)
        path = os.path.join(profile, f"eumail-test-ui-{no}.json")
        def done():
            try: stage = json.load(open(path)).get("stage")
            except (OSError, ValueError): return False
            if stage in at: at.pop(stage)()
            return stage == "done"
        D.until(done, wait)
        try:
            os.kill(tb.pid, signal.SIGTERM); tb.wait(20)
        except Exception:
            os.killpg(tb.pid, signal.SIGKILL)
        log.close()
        try: return json.load(open(path))
        except (OSError, ValueError): return {}

    r = start(1, wait=150)
    if look:
        os.makedirs(look, exist_ok=True)
        for n in os.listdir(profile):
            if n.startswith("look-"): __import__("shutil").copy(os.path.join(profile, n), look)
    print("     first start:", json.dumps(r, indent=1))
    check("the self-test ran without an error", bool(r) and not r.get("errors"), r.get("errors"))
    check("name: the window's title says eumail, not Thunderbird", "eumail" in r.get("title", "") and "Thunderbird" not in r.get("title", ""), r.get("title"))
    check("name: Thunderbird's older texts", r.get("brandProps") == "eumail", r.get("brandProps"))
    check("name: Thunderbird's newer texts, and the line that says what eumail is", "eumail is Mozilla Thunderbird" in (r.get("brandFluent") or ""), r.get("brandFluent"))
    check("name: About's title", "eumail" in (r.get("aboutTitle") or ""), r.get("aboutTitle"))
    check("mark: the logo asked of Thunderbird is ours", "eumail-ui/brand/icon48.png" in r.get("logo", "") and "eumail-ui/brand/about-logo.svg" in r.get("logoSvg", ""), [r.get("logo"), r.get("logoSvg")])
    check("first window: an ordinary size, not maximised", r.get("stored", {}).get("sizemode") == "normal" and 0 < int(r.get("stored", {}).get("width") or 0) <= 1180, r.get("stored"))
    check("side bar hidden at first", r.get("spacesHidden") is True, r.get("spacesHidden"))
    mo = r.get("mailOnly") or {}
    check("mail only: no calendar, tasks, chat or address book side bar, button, today pane or menus; their keys do nothing",
          bool(mo.get("on")) and not any(v for v in mo["on"].values()) and mo.get("keyOff") is True, mo)
    check("mail only switched off in the gear: the side bar's button and the menus come back (and go again)",
          (mo.get("off") or {}).get("spacesPinnedButton") is not False and (mo.get("off") or {}).get("tasksMenu") is not False
          and mo.get("keyBack") is True and not any(v for v in (mo.get("again") or {}).values()), mo)
    t = r.get("tones") or {}
    rgb = lambda h: "rgb(%d, %d, %d)" % tuple(int(h[i:i + 2], 16) for i in (1, 3, 5))
    check("tones: the grounds stand where the hour and the season put them, in the folder list too", bool(t) and t.get("now") == t.get("want") and t.get("list") == rgb(t["want0"]), t)
    check("tones: switched off, the plain palette; kept where eumeter's switch for every app keeps it; and on again", t.get("off") == "" and t.get("file") == "off" and t.get("again") == t.get("want") and t.get("file2") == "on", t)
    check("gear at the top right, before Thunderbird's menu button", bool(r.get("gear") and r.get("gearBeforeAppMenu")), r)
    menu = r.get("gearMenu") or []
    check("gear: short, in the family's order, eumail's settings then Thunderbird's last",
          menu == ["Dark", "Light", "As the device", "-", "Conversation view", "Show empty folders", "Arrange tiles", "-", "Scheduled mails", "How new mail arrives", "-",
                   "Open eumail's settings", "Open Thunderbird's settings"], menu)
    check("gear: How new mail arrives, an account a line, Account settings at its end",
          r.get("gearArrives") == ["Test account: only when you ask (Get Messages)", "-", "Account settings"], r.get("gearArrives"))
    sp = r.get("settings") or {}
    want = {  # every line the gear had before 2026-12-20 that is not in it now, and the group it went to
        "Look": ["Colours", "Dark", "Light", "As the device", "Tones follow the day and seasons", "The family's tabs", "Tiles where no mail is open"],
        "Reading": ["Conversation view", "Quoted text starts closed", "Show empty folders", "eumeter on a mail's menu", "“Open with” on attachments", "Attachments open by what the file is"],
        "Writing and sending": ["Write in the main window", "Replies and forwards there too", "Undo send", "Send later", "Pasted text drops the page's colours and typefaces", "Sent mail is always read"],
        "Search": ["People, suggestions, best results", "Searches and opened mails in the same tab"],
        "Conversations in the list": ["One entry per conversation, everyone in it named", "Conversations opened out, a row per mail", "Each mail separately, no conversations"],
        "Other languages": ["Translate them, on this computer", "Offer to translate", "Leave them as they are"],
        "New mail and accounts": ["Test account", "Your other addresses (send as)", "All of this account's server settings", "Account settings"],
        "From Gmail": ["Coming from Gmail", "Gmail's keys", "Gmail labels under a mail", "Edit Gmail labels from a mail"],
        "Thunderbird's own parts": ["Thunderbird's calendar, tasks, chat and address book", "Side bar: contacts, calendar, tasks, chat", "Thunderbird's settings"],
    }
    gr = sp.get("groups") or {}
    check("settings page: opens in a tab from the gear, eumail's own address", sp.get("opened") is True and sp.get("url") == "chrome://eumail/content/settings.html" and sp.get("tabTitle") == "eumail's settings", [sp.get("url"), sp.get("tabTitle")])
    check("settings page: every line the gear had, in its group, the groups in order", list(gr) == list(want) and all(x in gr[g] for g in want for x in want[g]), gr)
    check("settings page: no em dash in its words", "—" not in (sp.get("says") or "—"), sp.get("says"))
    check("settings page: a switch turns the setting; the setting changed elsewhere turns the switch", sp.get("live") == [False, True, False], sp.get("live"))
    flips = {"Tones follow the day and seasons": "eu.tones", "The family's tabs": "eumail.familyTabs", "Two-line mail list": "eumail.layout.gmail", "Tiles where no mail is open": "eumail.grid",
             "Conversation view": "eumail.conversation", "Quoted text starts closed": "eumail.quotes.fold", "Show empty folders": "eumail.folders.show_empty", "eumeter on a mail's menu": "eumail.family.menu", "“Open with” on attachments": "eumail.attachments.open_with",
             "Attachments open by what the file is": "eumail.attachments.kind_by_file", "Write in the main window": "eumail.compose.pane", "Replies and forwards there too": "eumail.compose.pane_replies",
             "Send later": "eumail.compose.send_later", "Pasted text drops the page's colours and typefaces": "eumail.compose.cleanPaste", "Sent mail is always read": "eumail.sent.read",
             "People, suggestions, best results": "eumail.search", "Searches and opened mails in the same tab": "eumail.inPlace", "Gmail's keys": "eumail.keys.gmail", "Gmail labels under a mail": "eumail.labels.show",
             "Edit Gmail labels from a mail": "eumail.labels.edit", "One inbox for every account": "eumail.unified", "Attach with eufiles": "eumail.attach.eufiles",
             "Your name on mail is the one your sent mail carries": "eumail.names.fromSent", "Read a new account's sent mail list for it": "eumail.names.readSent", "Thunderbird's calendar, tasks, chat and address book": "eumail.mailOnly",
             "Each inbox once in the folder list": "eumail.home.once", "Drafts, sent, spam and bin of every account together": "eumail.home.more",
             "Unread figures leave out spam, bin, drafts and sent": "eumail.home.news", "Accounts take colours that are not amber": "eumail.home.colours"}
    check("settings page: each switch turns its own setting, only that, and back", sp.get("flips") == {k: [v] for k, v in flips.items()}, sp.get("flips"))
    check("settings page: replies there too waits for writing in the main window", sp.get("needs") == [True, False], sp.get("needs"))
    check("settings page: undo send, conversations in the list, other languages, the colours", sp.get("undo") == [0, 10] and sp.get("threads") == ["separate", "conversation"] and sp.get("translate") == "ask" and sp.get("light") and sp.get("dark"), [sp.get(k) for k in ("undo", "threads", "translate", "light", "dark")])
    check("settings page: how an account's new mail arrives, changed there and said", sp.get("arrives") == ["New mail arrives every 15 minutes.", "New mail arrives only when you ask (Get Messages)."], sp.get("arrives"))
    check("settings page: it scrolls, nothing sideways, its words can be selected", sp.get("scrolls") is True and sp.get("wide") is True and sp.get("select") == "text", [sp.get("scrolls"), sp.get("wide"), sp.get("select")])
    check("settings page: the search leaves the lines that say it; none says so", sp.get("find") == ["Gmail labels under a mail", "Edit Gmail labels from a mail"] and (sp.get("findNone") or [1])[0] == 0 and "zebra" in sp["findNone"][1]
          and sp.get("findAll") == sum(len(v) for v in gr.values()), [sp.get("find"), sp.get("findNone"), sp.get("findAll")])
    check("settings page: opened again, the same tab", sp.get("tabs") == 1 and sp.get("there") is True, [sp.get("tabs"), sp.get("there")])
    check("gear: Arrange tiles arranges the empty mail area, from any tab", sp.get("arranging") is True, sp.get("arranging"))
    check("checking said in words", r.get("checked") == ["Test account: only when you ask (Get Messages)"], r.get("checked"))
    check("start page is eumail's own file", r.get("startPage", "").startswith("file://") and r.get("startPage", "").endswith("/eumail-ui/start.html"), r.get("startPage"))
    check("tab bar always shown; a mail opens in a tab", r.get("autoHide") is False and r.get("openBehavior") == 2, [r.get("autoHide"), r.get("openBehavior")])
    check("conversation view on", r.get("conversation") is True, r.get("conversation"))
    fo = r.get("folders") or {}
    check("folders: the empty one is left out", bool(fo.get("Receipts", {}).get("hidden")) and fo.get("Receipts", {}).get("display") == "none", fo)
    check("folders: Inbox, Bin and a folder with mail stay", all(k in fo and not fo[k]["hidden"] for k in ("Inbox", "Kept")) and not any(v["hidden"] for k, v in fo.items() if k in ("Trash", "Sent", "Drafts")), fo)
    check("folders: Show empty folders shows all", r.get("foldersShownAll") is True, r.get("foldersShownAll"))
    check("✕: not there with no mail open", r.get("closeBar") is True and r.get("closeBarBefore") == "none", [r.get("closeBar"), r.get("closeBarBefore")])
    check("✕: there while a mail is shown", r.get("mailShown") is True and (r.get("closeBarWhileShown") == "flex" or r.get("conversationShown")), [r.get("mailShown"), r.get("closeBarWhileShown"), r.get("conversationShown")])
    ac = r.get("afterClose") or {}
    check("✕: nothing selected, a plain area", ac.get("selected") == 0 and ac.get("message") and ac.get("multi") and ac.get("web") and ac.get("bar") == "none", ac)
    ar = r.get("afterResize") or {}
    check("a size given to the window is written down", str(ar.get("width")) == "940" and str(ar.get("height")) == "640", ar)

    en = r.get("exportNote") or {}
    check("Export for Mobile: what the phone will ask for, above Export; no way to Thunderbird on Google Play",
          en.get("seen") is True and en.get("aboveExport") is True and en.get("store") is True and "app password" in (en.get("text") or ""), en)
    d = r.get("defaults") or {}
    check("defaults: reply above the quote, signature above it, one archive folder",
          d.get("replyOnTop") == 1 and d.get("sigBottom") is False and d.get("archive") == 0, d)
    check("defaults: two-line mail list, three when the gear says so", d.get("rows") == 2 and d.get("rowsOff") == 3, d)
    check("dark by default (Thunderbird's dark theme; the look is dark)", d.get("theme") == "thunderbird-compact-dark@mozilla.org" and r.get("dark") is True, [d.get("theme"), r.get("dark")])
    check("no policy (no \"managed by an organization\"); the profile's extensions are looked at, not held",
          d.get("managed") is False and d.get("scan") == 5 and d.get("autoDisable") == 14, d)
    cn = r.get("counts") or []
    check("folders: only the inbox's count is the amber pill", any(c["type"] == "inbox" for c in cn) and any(c["type"] != "inbox" for c in cn)
          and all(c["plain"] == (c["type"] != "inbox") for c in cn), cn)
    check("keys: j goes to the next mail and junks nothing", (r.get("keyJ") or {}).get("index") == 1 and (r.get("keyJ") or {}).get("junked") is False
          and (r.get("keyJ") or {}).get("rows") == (r.get("keyJ") or {}).get("rowsBefore"), r.get("keyJ"))
    check("keys: k goes back, s stars", r.get("keyK") == 0 and r.get("keyS") is True, [r.get("keyK"), r.get("keyS")])
    check("keys: turned off, Thunderbird's own keys act (f = next)", r.get("keysOff") == 1, r.get("keysOff"))
    check("keys: Gmail's map; Shift+letter left to Thunderbird",
          r.get("keyMap") == ["cmd_nextMsg", "cmd_previousMsg", "cmd_archive", "cmd_delete", "cmd_reply", "cmd_replyall", "cmd_newMessage", "cmd_markAsFlagged", "search", "close"]
          and r.get("keyShiftLetter") is None, [r.get("keyMap"), r.get("keyShiftLetter")])
    sa, sb = r.get("snoozeAway") or {}, r.get("snoozeBack") or {}
    check("snooze: the mail leaves the Inbox for Snoozed", sa.get("inInbox") is False and sa.get("inSnoozed") is True, sa)
    check("snooze: back in the Inbox, unread, when its time comes", r.get("snoozeWoke") == 1 and sb.get("inInbox") and sb.get("unread") and not sb.get("inSnoozed"), [r.get("snoozeWoke"), sb])
    check("snooze: Gmail's choices on a Monday morning", len(r.get("snoozeTimes") or []) == 4, r.get("snoozeTimes"))
    lb = r.get("labels") or {}
    check("labels: a Gmail mail's labels under its header", lb.get("text") == "Labels: Inbox · Work · Important" and lb.get("hidden") is False, lb)
    check("labels: names read from Gmail's form", r.get("labelNames") == ["Inbox", "My label", "Starred"], r.get("labelNames"))
    se = r.get("search") or {}
    check("search: Gmail's words are told apart from plain words", se.get("words") is True, se)
    check("search: from:, subject:, a word with from:, has:attachment, in:",
          se.get("fromAnna") == 1 and se.get("subject") == 1 and se.get("plain") == 1 and se.get("attachment") == 0 and se.get("inKept") == 1 and se.get("folder") == "Search", se)
    check("search: typed into the search box at the top", se.get("box") is True and se.get("fromBox") == 1, se)
    un = r.get("undo") or {}
    check("undo send: the mail waits, the strip says so", un.get("held") is True and "Undo test" in (un.get("bar") or ""), un)
    check("undo send: Undo brings the window back, nothing sent", (un.get("afterUndo") or {}).get("open") is True and (un.get("afterUndo") or {}).get("bar") is False
          and (un.get("afterUndo") or {}).get("sending") is False, un)
    check("the Coming from Gmail page is laid beside the engine", os.path.isfile(os.path.join(app, "thunderbird", "eumail-ui", "gmail.html")))

    cm = r.get("compose") or {}
    check("compose: Thunderbird's compose kinds come to eumail; the command line too", cm.get("dock") is True and cm.get("routed") is True and bool(cm.get("commandLine")), cm)
    check("compose: Write opens a pane in the main window, no window", cm.get("opened") is True and cm.get("noWindow") is True and cm.get("parent") == "eumail-compose-dock", cm)
    co = cm.get("corner") or {}
    check("compose: at the bottom right, over the mail area", 0 <= co.get("right", -1) <= 40 and 0 <= co.get("gapBottom", -1) <= 40 and co.get("overMail") is True, co)
    check("compose: typing in it writes, and the mail list does not move (no single keys)", cm.get("typed") == "jk" and cm.get("listStill") is True, cm)
    check("compose: the bar says “Pane test, to Anna”; folds to a bar", cm.get("title") == "Pane test, to Anna" and cm.get("folded") is True, cm)
    t = cm.get("tab") or {}
    check("compose: into a tab (never a window) and back to the corner", t.get("mode") == "eumailCompose" and t.get("title") == "Pane test, to Anna" and t.get("inside") is True
          and t.get("windows") is True and cm.get("back") is True, [t, cm.get("back")])
    check("compose: saved in Drafts, saved again = one copy", cm.get("draft1") == 1 and cm.get("draft2") == 1, [cm.get("draft1"), cm.get("draft2")])
    check("compose: a second pane stands to the left; Discard removes it", cm.get("stacked") is True and cm.get("afterDiscard") == 1, cm)
    check("compose: Send waits for Undo; Undo brings it back", (cm.get("held") or {}).get("hidden") is True and "Pane test" in ((cm.get("held") or {}).get("bar") or "") and cm.get("undone") is True, cm)
    se = cm.get("sent") or {}
    check("compose: sent by Thunderbird, a Sent copy kept, the draft gone", se.get("sentFlag") is True and se.get("sentCopy") == 1 and se.get("drafts") == 0, [se, cm.get("sendNote")])
    mails = {}
    for n in sorted(os.listdir(Smtp.out)):
        raw = open(os.path.join(Smtp.out, n), "rb").read().decode("utf-8", "replace")
        subj = next((l[9:].strip() for l in raw.split("\r\n") if l.lower().startswith("subject: ")), "")
        mails[subj] = raw
    print("     mails the test's server got:", list(mails))
    # What a receiver's server sees (Jim 2026-12-07: "sent mail from eumail wont be identified as weird by
    # receivers in any way"): every mail the composer sent must read as an ordinary Thunderbird mail.
    import email, email.policy
    odd = []
    for subj, raw in mails.items():
        m = email.message_from_bytes(raw.encode("utf-8", "surrogateescape"), policy=email.policy.compat32)
        names = [k.lower() for k in m.keys()]
        for need in ("from", "to", "subject", "date", "message-id", "mime-version", "content-type"):
            if names.count(need) != 1: odd.append((subj, "header %s x%d" % (need, names.count(need))))
        if not re.fullmatch(r"<[^<>@\s]+@example\.invalid>", (m.get("Message-ID") or "").strip()): odd.append((subj, "Message-ID " + str(m.get("Message-ID"))))
        try:
            late = abs(time.time() - email.utils.parsedate_to_datetime(m.get("Date")).timestamp())
            if late > 900: odd.append((subj, "Date %s is %d s from now" % (m.get("Date"), late)))
        except Exception as e: odd.append((subj, "Date unreadable: %r" % m.get("Date")))
        for k, v in m.items():
            if "eumail" in k.lower() or "eumail" in str(v).lower() or k.lower() in ("x-identity-key", "x-account-key", "x-mozilla-draft-info", "fcc", "bcc", "x-mozilla-status", "x-mozilla-status2", "x-mozilla-keys"):
                odd.append((subj, "header %s: %s" % (k, str(v)[:80])))
        if (m.get("User-Agent") or "").strip() != "Mozilla Thunderbird": odd.append((subj, "User-Agent: %s" % m.get("User-Agent")))
        if any(len(l) > 998 for l in raw.split("\r\n")): odd.append((subj, "a line over 998 characters"))
        kinds = [p.get_content_type() for p in m.walk()]
        if "text/html" in kinds and "text/plain" not in kinds: odd.append((subj, "HTML with no plain text beside it: %s" % kinds))
        for p in m.walk():
            if p.get_content_type() == "text/html":
                h = (p.get_payload(decode=True) or b"").decode("utf-8", "replace")
                for bad in ("contenteditable", "class=\"ec-", "eumail", "<script", "chrome://", "moz-extension", "\u200b", "spellcheck"):
                    if bad in h: odd.append((subj, "in the HTML: %r" % bad))
    one = next(iter(mails.values()), "")
    print("     one mail's headers as sent:\n       " + one.split("\r\n\r\n")[0].replace("\r\n", "\n       "))
    kl = r.get("keysLent") or {}
    check("lent to another program: the key c does nothing until eumail was touched, then writes", kl.get("untouched") == 0 and kl.get("touched") == 1, kl)
    sp = r.get("split") or {}
    near = lambda d, k, v: abs(((sp.get(d) or {}).get(k) or 0) - v) < 0.03
    check("the split: Thunderbird's pixels from a large window do not crush the list in a smaller one", (sp.get("noShare") or {}).get("list", 0) >= 0.2 and (sp.get("noShare") or {}).get("inside") is True, sp.get("noShare"))
    check("the split: the person's shares (folders 15 %, mail 40 %) hold at 1300, 1000 and 1150", all(near(d, "folders", 0.15) and near(d, "mail", 0.4) and (sp.get(d) or {}).get("inside") is True for d in ("at1300", "at1000", "at1150")), [sp.get("layout"), sp.get("at1300"), sp.get("at1000"), sp.get("at1150")])
    check("the split: a splitter let go is kept as shares and laid in another size", abs((sp.get("kept") or {}).get("mail", 0) - 0.55) < 0.03 and near("afterDrag", "mail", 0.55), [sp.get("kept"), sp.get("afterDrag")])
    check("sent mails read as ordinary Thunderbird mails (headers whole and once, date now, nothing of eumail's, plain text beside HTML)", mails and not odd, odd)
    pt = mails.get("Pane test", "")
    check("compose: the mail as sent: from the identity, to Anna, the text, the file", "To: Anna <anna@example.invalid>" in pt and "From: Test Person <me@example.invalid>" in pt
          and "Hello from the pane." in pt and "notes.txt" in pt, pt[:1500])
    lw = mails.get("Lines on the wire", "")
    check("compose: typed lines and blank lines arrive as typed (a plain mail through the real send)",
          cm.get("linesSent") is True and "\r\n\r\nHello Anna,\r\n\r\nFirst paragraph.\r\nSecond line.\r\n\r\nRobin" in lw, [cm.get("linesSent"), lw[-600:]])
    check("compose: the lines of a mail with a file arrive as typed too", "Hello from the pane.\r\nSecond line." in pt, pt[:1500])
    rp = cm.get("reply") or {}
    check("reply (Gmail's r): to the sender, Re:, quote folded under the text, in a pane",
          rp.get("to") == "Carla <carla@example.invalid>" and rp.get("subject") == "Re: The plan for the garden" and rp.get("quote") is True
          and rp.get("quoteBtn") is True and rp.get("windows") is True, rp)
    rm = mails.get("Re: The plan for the garden", "")
    check("reply: In-Reply-To and References name the mail; the quote is in it; the mail is marked replied",
          "In-Reply-To: <garden@example.invalid>" in rm and "References: <garden@example.invalid>" in rm and "wrote:" in rm and "Sounds good." in rm and rp.get("replied") is True, [rp, rm[:1500]])
    fw = cm.get("forward") or {}
    check("forward (Gmail's f): Fwd:, the mail under the text, To empty", fw.get("subject") == "Fwd: The plan for the garden" and fw.get("body") is True and fw.get("to") == "", fw)
    ro = cm.get("reopened") or {}
    check("a draft opened from Drafts comes back into a pane; Discard takes it out of Drafts",
          ro.get("subject") == "Draft again" and "ben@example.invalid" in (ro.get("to") or "") and ro.get("text") is True and ro.get("windows") is True and ro.get("draftsAfterDiscard") == 0, ro)
    check("mailto: and -compose read", cm.get("mailto") == ["anna@example.invalid", "Hi there", "ben@example.invalid", "Line 1"] and cm.get("composeArg") == ["carla@example.invalid", "Dinner tonight?"], cm)
    fo = cm.get("fromOutside")
    check("eumail -compose (eu://eumail/compose) opens a pane, not a window", fo is None or (fo.get("to") == "dora@example.invalid" and fo.get("subject") == "From outside" and fo.get("prevented") is True and fo.get("windows") is True), fo)
    check("templates: saved from a pane, put into another (subject and text)", cm.get("template") == {"found": True, "subject": "Canned answer", "text": True}, cm.get("template"))
    check("compose: its setting turns it off; Shift and templates go to Thunderbird's window", cm.get("offTakes") is False and cm.get("takes") == [True, False, False], cm)
    sl = r.get("later") or {}
    check("send later: Gmail's choices (tomorrow morning, afternoon, Monday morning)", sl.get("times") == ["Tomorrow morning 2 8", "Tomorrow afternoon 2 13", "Monday morning 1 8"], sl.get("times"))
    check("send later: listed, kept in Drafts, the pane closed; nothing sent early", sl.get("listed") == ["Scheduled test"] and sl.get("inDrafts") == 1 and sl.get("paneGone") is True and sl.get("early") == 0, sl)
    check("send later: sent at its time, off the list, out of Drafts, a Sent copy", sl.get("sent") == 1 and sl.get("after") == 0 and sl.get("draftsAfter") == 0 and sl.get("sentCopy") == 1 and "Scheduled test" in mails, [sl, list(mails)])
    check("send later: cancelled = not sent, still in Drafts", sl.get("cancelled") == {"sent": 0, "list": 0, "drafts": 1} and "Cancelled test" not in mails, sl.get("cancelled"))
    le = r.get("labelEdit") or {}
    check("labels: the choices are Inbox and the person's folders, not the Bin", (le.get("choices") or [])[:1] == ["Inbox"] and "Receipts" in (le.get("choices") or []) and "Trash" not in (le.get("choices") or []), le)
    check("labels: adding copies the mail into the label; removing takes only that copy", (le.get("added") or {}).get("inReceipts") is True and (le.get("added") or {}).get("inInbox") is True
          and '"Receipts"' in ((le.get("added") or {}).get("labels") or "") and (le.get("removed") or {}).get("inReceipts") is False and (le.get("removed") or {}).get("inInbox") is True
          and "Receipts" not in ((le.get("removed") or {}).get("labels") or ""), le)
    check("labels: Thunderbird's copy of the labels written back", le.get("withLabel") == ['"\\\\Inbox"', '"\\\\Inbox" "My label"', '"\\\\Inbox"'], le.get("withLabel"))
    fm = r.get("family") or {}
    check("eumeter: the mail's link", fm.get("link") == "eu://eumail/thread/lunch1%40example.invalid", fm)
    cap = next((a for a in asked if isinstance(a, dict) and a.get("op") == "capture"), None)
    check("eumeter: Remind me sends eumeter's capture (reminder, text, time, link) and says it was taken",
          bool(cap) and cap.get("app") == "eumail" and cap.get("kind") == "reminder" and cap.get("text", "") == "Lunch on Friday? (Anna)"
          and cap.get("link") == "eu://eumail/thread/lunch1%40example.invalid" and isinstance(cap.get("at"), int) and "eumeter has the reminder" in (fm.get("reply") or ""), [asked, fm])
    check("eumeter / labels: on a mail's menu", fm.get("menu") == [True, True, True, True], fm.get("menu"))
    ow = r.get("openWith") or {}
    check("attachments: the kind is the file's own, the sender's label only when the name says nothing",
          ow.get("kinds") == ["text/csv", "text/markdown", "application/zip", "application/octet-stream", "message/rfc822", "image/png", "image/png", "application/octet-stream"], ow.get("kinds"))
    check("attachments: Thunderbird's own Open is asked with the file's kind, and the label is put back",
          ow.get("wrapped") is True and ow.get("live") == ow.get("asked") and ow.get("asked") not in (None, "application/vnd.ms-excel") and ow.get("after") == "application/vnd.ms-excel", [ow.get("live"), ow.get("asked"), ow.get("after")])
    check("open with: the programs that open the kind are listed", "Test viewer" in (ow.get("apps") or []) and ow.get("menu") is True, ow)
    D.until(lambda: os.path.exists(marker), 15)
    check("open with: the attachment opened with the program chosen", ow.get("attachment") == "notes.txt" and os.path.exists(marker) and open(marker).read() == "eumail notes\n", ow)

    r2 = start(2)
    print("     second start:", json.dumps(r2))
    check("second start: opens at the size it was given", r2.get("outer") == [940, 640] and r2.get("stored", {}).get("width") == "940", r2)
    check("second start: the first-run size is not applied again", r2.get("stored", {}).get("sizemode") in ("normal", ""), r2.get("stored"))
    check("nothing under ~/.thunderbird", not os.path.exists(os.path.join(home, ".thunderbird")), "~/.thunderbird was made")

    # The third start (Jim, 2026-12-14: "when i hit send, eumail was in browser tab, got glitchy jumped out full
    # screened appeared in drafts and deleted and again then finally in sent"): eumail lent to a stand-in host with a
    # stand-in eushell, and an account whose Drafts and Sent are on a mail server (imap_standin.py, this machine only).
    imap, store = imap_standin.start()
    # a mail something else left unread in the server's Sent (the provider's own copy, another program)
    planted = store.box("Sent"); planted.msgs.append([planted.next, set(), b"From: server@example.invalid\r\nTo: anna@example.invalid\r\nSubject: Sent elsewhere\r\nMessage-ID: <elsewhere@example.invalid>\r\nDate: Mon, 14 Dec 2026 09:00:00 +0000\r\n\r\nHello.\r\n"])
    planted_uid = planted.next; planted.next += 1
    with open(os.path.join(profile, "user.js"), "a") as f:
        for k, v in dict(IMAP_PREFS, **{"mail.server.server3.port": imap.server_address[1]}).items():
            f.write(f"user_pref({json.dumps(k)}, {json.dumps(v)});\n")
    heard = []                                   # (ms, "eushell" | "host", what was said)
    os.makedirs(os.path.join(run, "eu"), exist_ok=True)
    shell = stand_in_shell(os.path.join(run, "eu", "eushell.sock"), heard)
    hosts = []
    r3 = start(3, 200, {"lend-me": lambda: hosts.append(stand_in_host(os.path.join(run, "eu", "eumail-tabs.sock"), heard)),
                        "slow-drafts": lambda: store.slow.update({"Drafts": 3})})
    print("     third start:", json.dumps(r3))
    check("third start: ran without an error", bool(r3) and not r3.get("errors"), r3.get("errors"))
    L = r3.get("lent") or {}
    check("lent: eumail is in the host's tab", L.get("lent") is True, L)
    during = [(who, o) for ms, who, o in heard if L.get("t0", 0) <= ms <= L.get("t1", 0)]
    said = [(who, o) for who, o in during if not (who == "eushell" and o.get("op") == "strip") and not (who == "host" and o.get("act") == "badge")]
    check("lent: Send in the docked pane sends the mail", L.get("sent") is True, L)
    check("lent: Send in the docked pane says nothing to the host or to eushell about the window, and eumail stays lent",
          L.get("sent") is True and said == [] and L.get("stillLent") is True and L.get("state0") == L.get("state1"), [said, L])
    u = L.get("undo") or {}
    check("lent: Send from a tab of its own, then Undo: the mail is back in its tab, to be written on",
          L.get("inTab") is True and u.get("hidden") is False and u.get("gone") is False and u.get("connected") is True and u.get("tab") is True and u.get("width", 0) > 100, [L.get("inTab"), u])
    uc = r.get("undoClose") or {}
    check("Ctrl+Shift+T is Thunderbird's own reopen-closed-tab, untouched by the layer", (uc.get("key") or ["", ""])[0].upper() == "T" and "shift" in (uc.get("key") or ["", ""])[1] and "accel" in (uc.get("key") or ["", ""])[1], uc.get("key"))
    check("Ctrl+Shift+T: a closed tab of eumail's comes back at its place", uc.get("opened") == 2 and uc.get("closed") == 1 and uc.get("back") == 2 and uc.get("atItsPlace") is True and uc.get("kind") == "mail3PaneTab", uc)
    check("Ctrl+Shift+T: a tab that held another program's window is not kept to come back as an empty page", uc.get("windowTab") == {"gone": True, "kept": 0}, uc.get("windowTab"))
    V = r3.get("server") or {}
    seen, gone = V.get("seen") or {}, V.get("gone") or {}
    check("server Drafts: the mail is written from the server's account and kept in its Drafts", V.get("found") is True and V.get("from") == "server@example.invalid" and len(seen) >= 3, V)
    check("server Drafts: each copy kept there is listed once and gone once: none comes back after it went (Jim: 'appeared in drafts and deleted and again')",
          len(seen) >= 3 and all(n == 1 for n in seen.values()) and all(n == 1 for n in gone.values()) and set(gone) == set(seen), V.get("order"))
    check("server Drafts: one copy while the mail is written, still there while Send can be undone, none after",
          len(V.get("beforeSend") or []) == 1 and V.get("heldListed") == V.get("beforeSend") and V.get("afterSend") == [], [V.get("beforeSend"), V.get("heldListed"), V.get("afterSend")])
    check("server Drafts: sent, with its copy in the server's Sent and nothing left in the server's Drafts",
          V.get("sent") is True and store.subjects("Sent").count("Server mail") == 1 and "Server mail" not in store.subjects("Drafts"), [store.subjects("Sent"), store.subjects("Drafts")])
    check("server Drafts: Send while a save is on its way to a slow server leaves no draft behind",
          V.get("slowSaving") is True and V.get("slowSent") is True and V.get("slowListed") == 0 and "Slow mail" not in store.subjects("Drafts") and "Slow mail" in store.subjects("Sent"),
          [V.get("slowSaving"), V.get("slowSent"), V.get("slowListed"), store.subjects("Drafts"), store.subjects("Sent")])
    read = lambda name: [("\\Seen" in f or (name, n) in store.marked) for box, n, f in store.appended if box == name]
    check("server Drafts: every copy is kept as read (Jim, 2026-12-14: 'i wrote them they arent unread at all')",
          len(read("Drafts")) >= 3 and all(read("Drafts")), [store.appended, sorted(store.marked)])
    check("server Sent: the copy is kept as read", len(read("Sent")) >= 1 and all(read("Sent")), store.appended)
    check("server Sent: a mail left unread there by something else is marked read (Jim: 'its not d*** unread if i am the one who sent it')",
          ("Sent", planted_uid) in store.marked, sorted(store.marked))
    for h in hosts: h.close()
    shell.close(); imap.shutdown()
    smtp.shutdown(); eumeter.close()
    print("     logs:", root)
    print("PASSED" if not failures else f"FAILED: {failures}")
    sys.exit(1 if failures else 0)


if __name__ == "__main__":
    main()
