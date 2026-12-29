#!/usr/bin/env python3
"""A first-time person's walk through eumail desktop's folder list with FIVE made-up accounts (docs/EUMAIL.md §24.7):
every figure shown is right, nothing is listed twice, the unified folders of the ⋯ menu work, the switch off gives
Thunderbird's two sections back, and an account taken away leaves the others their colours. On a COPY of the engine
with a throwaway HOME and profile (as home_test.py; never your install, your profile or your mail).

    python3 eumail/desktop/tests/home_walk_test.py <thunderbird folder> [--look FOLDER]

The three accounts of home_test.py (kept on this computer), and two on stand-in mail servers of this machine
(imap_standin.py, 127.0.0.1): "Quay office", whose server says which folder is its junk (a folder NAMED Quarantine,
40 unread), and "Gull", a Gmail-shaped tree ([Gmail]/All Mail 30 unread, Spam 20, Important 1). Nothing leaves the
machine. --look also draws the window into FOLDER (five pictures). ~2 min.
"""
import glob, json, os, shutil, signal, subprocess, sys, tempfile, time
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import family_door_test as D
import home_test as T
import imap_standin
from conversation_test import mail

SERVERS = {  # account → (its name, the address, {mailbox: (what the server says it is, unread, read)})
    "quay": ("Quay office", "robin@quay.invalid", {"INBOX": ("", 2, 1), "Drafts": ("\\Drafts", 0, 0), "Sent": ("\\Sent", 0, 1), "Trash": ("\\Trash", 3, 0),
                                                   "Quarantine": ("\\Junk", 40, 0), "Projects": ("", 1, 2)}),
    "gull": ("Gull", "robin.hale@gull.invalid", {"INBOX": ("", 1, 2), "[Gmail]": (None, 0, 0), "[Gmail]/All Mail": ("\\All", 30, 5), "[Gmail]/Spam": ("\\Junk", 20, 0),
                                                 "[Gmail]/Important": ("\\Important", 1, 0), "[Gmail]/Sent Mail": ("\\Sent", 0, 2), "[Gmail]/Trash": ("\\Trash", 2, 0),
                                                 "[Gmail]/Drafts": ("\\Drafts", 1, 0), "Receipts": ("", 2, 0)}),
}
INBOXES = 6 + 2 + 1          # the three of home_test.py, Quay, Gull


def fill(store, me, boxes):
    n = 0
    for name, (kind, unread, read) in boxes.items():
        box = store.box(name)
        if kind is None: store.noselect.add(name); continue
        if kind: store.special[name] = kind
        for i in range(unread + read):
            n += 1
            text = mail(f"{me.split('@')[1]}-{n}", f"Sender {n} <s{n}@post.invalid>", me, f"{name.split('/')[-1]} {i + 1}", f"Mon, {1 + n % 27} Dec 2026 09:{n % 60:02d}:00 +0000", "Hello.")
            body = text.split("\n", 1)[1] if text.startswith("From ") else text      # the mail without the mbox line
            box.msgs.append([box.next, set() if i < unread else {"\\Seen"}, body.replace("\r\n", "\n").replace("\n", "\r\n").encode()]); box.next += 1


def main():
    if len(sys.argv) < 2 or not os.path.isfile(os.path.join(sys.argv[1], "thunderbird")): print(__doc__); sys.exit(2)
    engine = os.path.abspath(sys.argv[1])
    look = os.path.abspath(sys.argv[sys.argv.index("--look") + 1]) if "--look" in sys.argv else None
    for old in glob.glob(os.path.join(tempfile.gettempdir(), "eumail-walk-test-*")):
        if time.time() - os.path.getmtime(old) > 7200: shutil.rmtree(old, ignore_errors=True)
    root = tempfile.mkdtemp(prefix="eumail-walk-test-"); home = os.path.join(root, "home"); app = os.path.join(home, ".local/share/eumail")
    run = tempfile.mkdtemp(prefix="eu-", dir=os.environ.get("EUMAIL_TEST_RUN", "/tmp"))
    ok_all = False
    try:
        os.makedirs(app); D.copy_engine(engine, os.path.join(app, "thunderbird"))
        env = dict(os.environ, HOME=home, XDG_RUNTIME_DIR=run, EUMAIL_HOME=app, XDG_DATA_HOME=home + "/.local/share", XDG_CONFIG_HOME=home + "/.config", XDG_CACHE_HOME=home + "/.cache", MOZ_CRASHREPORTER_DISABLE="1")
        for k in ("DBUS_SESSION_BUS_ADDRESS", "DISPLAY", "WAYLAND_DISPLAY"): env.pop(k, None)
        subprocess.run([os.path.join(D.DESKTOP, "install.sh")], env=env, check=True, stdout=subprocess.DEVNULL)
        with open(os.path.join(app, "layer", "eumail.cfg"), "a") as f: f.write(open(os.path.join(HERE, "home_walk_selftest.js")).read())
        profile = os.path.join(app, "profile"); os.makedirs(os.path.join(profile, "Mail", "Local Folders"))
        prefs = {k: v for k, v in D.PREFS.items() if not k.startswith(("mail.server.server1.", "mail.identity.id1.", "mail.account.account1."))}
        prefs.update({"mail.accountmanager.accounts": "account1,account3,account4,account5,account6,account2", "mail.rights.version": 99, "layout.css.devPixelsPerPx": "1.0",
                      "eumail.test.look": bool(look), "eumail.test.spam": T.SPAM})
        for i, (host, name, full, me) in zip((1, 3, 4), T.ACCOUNTS):
            box = os.path.join(profile, "Mail", f"pop.{host}.invalid"); os.makedirs(box)
            for n, text in T.boxes(me).items(): open(os.path.join(box, n), "w").write(text)
            prefs.update({f"mail.account.account{i}.identities": f"id{i}", f"mail.account.account{i}.server": f"server{i}",
                          f"mail.identity.id{i}.fullName": full, f"mail.identity.id{i}.useremail": me, f"mail.identity.id{i}.valid": True,
                          f"mail.server.server{i}.type": "pop3", f"mail.server.server{i}.hostname": f"pop.{host}.invalid", f"mail.server.server{i}.userName": "me",
                          f"mail.server.server{i}.name": name, f"mail.server.server{i}.directory-rel": f"[ProfD]Mail/pop.{host}.invalid",
                          f"mail.server.server{i}.login_at_startup": False, f"mail.server.server{i}.check_new_mail": False})
        stores = {}
        for i, (key, (name, me, boxes)) in zip((5, 6), SERVERS.items()):
            srv, store = imap_standin.start(); fill(store, me, boxes); stores[key] = store
            prefs.update({f"mail.account.account{i}.identities": f"id{i}", f"mail.account.account{i}.server": f"server{i}",
                          f"mail.identity.id{i}.fullName": "Robin Hale", f"mail.identity.id{i}.useremail": me, f"mail.identity.id{i}.valid": True,
                          f"mail.server.server{i}.type": "imap", f"mail.server.server{i}.hostname": "127.0.0.1", f"mail.server.server{i}.port": srv.server_address[1],
                          f"mail.server.server{i}.userName": key, f"mail.server.server{i}.name": name, f"mail.server.server{i}.socketType": 0, f"mail.server.server{i}.authMethod": 3,
                          f"mail.server.server{i}.login_at_startup": False, f"mail.server.server{i}.check_new_mail": False, f"mail.server.server{i}.offline_download": False,
                          f"mail.server.server{i}.directory-rel": f"[ProfD]ImapMail/{key}"})
        prefs["eumail.test.want"] = json.dumps({key: {n: u for n, (k, u, r) in boxes.items() if k is not None} for key, (name, me, boxes) in SERVERS.items()})
        with open(os.path.join(profile, "user.js"), "w") as f:
            for k, v in prefs.items(): f.write(f"user_pref({json.dumps(k)}, {json.dumps(v)});\n")
        # any name and password are let in by the stand-in: one is kept so that nobody is asked
        out = os.path.join(profile, "eumail-test-walk.json")
        log = open(os.path.join(root, "thunderbird.log"), "a")
        tb = subprocess.Popen([os.path.join(home, ".local/bin/eumail"), "--headless"], env=env, stdout=log, stderr=log, start_new_session=True)
        def stage(name):
            try: return json.load(open(out)).get("stage") == name
            except (OSError, ValueError): return False
        door = None
        try:
            D.until(lambda: stage("door") or stage("done"), 240)
            # the family door, asked as eumessages asks it, while every account is there
            door = D.until(lambda: (lambda r: r if r and r.get("ok") else None)(D.ask(os.path.join(run, "eu", "eumail.sock"), {"op": "inbox", "max": 5}, 5)), 40)
            open(os.path.join(profile, "eumail-test-walk.go"), "w").write("go")
            D.until(lambda: stage("fresh") or stage("done"), 120)
            time.sleep(4)                     # the walk has put every "new" away by now
            for key, name in (("quay", "Trash"), ("quay", "Quarantine"), ("gull", "[Gmail]/Important"), ("gull", "INBOX")):
                with imap_standin.LOCK:
                    box = stores[key].box(name)
                    box.msgs.append([box.next, set(), f"From: Late Post <late@post.invalid>\r\nTo: robin@{key}.invalid\r\nSubject: Just in ({name})\r\nMessage-ID: <late-{key}-{box.next}@post.invalid>\r\nDate: Wed, 23 Dec 2026 10:00:00 +0000\r\n\r\nHello.\r\n".encode()]); box.next += 1
            open(os.path.join(profile, "eumail-test-walk.go2"), "w").write("go")
            D.until(lambda: stage("done"), 260)
        finally:
            try: os.killpg(tb.pid, signal.SIGTERM); tb.wait(20)
            except Exception:
                try: os.killpg(tb.pid, signal.SIGKILL); tb.wait(5)
                except Exception: pass
        try: r = json.load(open(out))
        except (OSError, ValueError): r = None
        if not r: print(open(os.path.join(root, "thunderbird.log")).read()[-3000:]); sys.exit("no result")
        if look:
            os.makedirs(look, exist_ok=True)
            for n in os.listdir(profile):
                if n.startswith("eumail-walk") and n.endswith(".png"): shutil.copy(os.path.join(profile, n), look)
        print(json.dumps(r, indent=1, ensure_ascii=False))
        bad = []
        def check(name, ok, got=None):
            print(("ok   " if ok else "FAIL ") + name + ("" if ok else f"   got: {got}"))
            if not ok: bad.append(name)
        check("the self-test ran without an error", not r.get("errors") and r.get("stage") == "done", [r.get("stage"), r.get("errors")])
        CHECKS(r, door, check)
        ok_all = not bad
        print("PASSED" if ok_all else f"FAILED: {bad}")
    finally:
        shutil.rmtree(run, ignore_errors=True)
        if ok_all or "--keep" not in sys.argv: shutil.rmtree(root, ignore_errors=True)
        else: print("     logs:", root)
    sys.exit(0 if ok_all else 1)


def CHECKS(r, door, check):
    AMBER = "rgb(212, 134, 10)"
    names = lambda rows: [x["name"] for x in rows]
    figs = lambda rows: {x["name"]: x["count"] for x in rows}
    ACCTS = ["Harbour mail", "Orchard", "Lantern workshop", "Quay office", "Gull"]
    k = r.get("known") or {}
    check("the servers' folders are all there and counted as the servers have them (Quarantine 40, All Mail 30, Gmail's Spam 20, Important 1)",
          k.get("ok") is True, k)
    f = r.get("flags") or {}
    check("the server's word is taken: Quarantine and Gmail's Spam are junk by flag, All Mail an archive; Important is one of Gmail's copies",
          [f.get("quarantine"), f.get("gspam"), f.get("allmail"), f.get("important"), f.get("receipts"), f.get("projects")] == ["junk", "junk", "archive", "copies", "", ""], f)
    rows = r.get("rows") or []
    check("at a start: the one Inbox, then five accounts once each, Local Folders, no section names",
          names(rows) == ["Inbox"] + ACCTS + ["Local Folders"] and r.get("headers") == 0 and all(x["mode"] == "all" for x in rows), [names(rows), r.get("headers")])
    check(f"the one Inbox says {INBOXES}: every inbox's unread mail and nothing else", figs(rows).get("Inbox") == str(INBOXES) and r.get("inboxRows", {}).get("unread") == INBOXES, [figs(rows), r.get("inboxRows")])
    check("folded, each account says its news alone: Harbour 3, Orchard 1, Lantern 3, Quay 3 (inbox 2 + Projects 1), Gull 3 (inbox 1 + Receipts 2)",
          [figs(rows).get(a) for a in ACCTS] == ["3", "1", "3", "3", "3"], figs(rows))
    check("…where Thunderbird's own sums were 11, 476, 12, 46 and 57", r.get("theirs") == [11, T.SPAM + 1, 12, 46, 57], r.get("theirs"))
    op = r.get("opened") or []
    under = lambda a: {x["name"]: x for x in op if x["under"] == a}
    check("opened out: nothing is listed twice", r.get("twice") == [] and sum(1 for x in op if x["type"] == "inbox") == 6, [r.get("twice"), names(op)])
    q = under("Quay office"); g = under("Gull")
    check("Quay: Inbox 2 in amber, Projects 1, Quarantine 40 as plain figures with the junk look, Trash 3 plain",
          q.get("Inbox", {}).get("count") == "2" and q["Inbox"].get("pill") == AMBER and q.get("Projects", {}).get("count") == "1"
          and q.get("Quarantine", {}).get("count") == "40" and q["Quarantine"].get("pill") == "" and q["Quarantine"].get("type") == "junk" and q.get("Trash", {}).get("pill") == "", q)
    gm = {x["name"]: x for x in op if x["gmail"]}
    check("Gull: Inbox 1 in amber, Receipts 2; under [Gmail], All Mail 30, Spam 20, Important 1, Trash 2 and Drafts 1 all plain figures, and [Gmail] folded says nothing",
          g.get("Inbox", {}).get("count") == "1" and g["Inbox"].get("pill") == AMBER and g.get("Receipts", {}).get("count") == "2"
          and [gm.get(n, {}).get("count") for n in ("All Mail", "Spam", "Important", "Trash", "Drafts")] == ["30", "20", "1", "2", "1"]
          and all(gm.get(n, {}).get("pill") == "" for n in ("All Mail", "Spam", "Important", "Trash", "Drafts")) and r.get("gmailFolded") == "", [g, gm, r.get("gmailFolded")])
    check("only inboxes and folded accounts wear the amber figure, anywhere in the list",
          all((x["pill"] == AMBER) == (x["type"] == "inbox" or bool(x["server"])) for x in rows + op if x["count"]), [(x["name"], x["count"], x["pill"]) for x in op if x["count"]])
    t = r.get("tile") or []
    check("the Unread tile lists inboxes and the person's own folders, no spam, bin, drafts or copy",
          r.get("tilePressed") == [True, True] and bool(t) and not any(w in " | ".join(t) for w in ("Spam", "Quarantine", "Bulk", "All Mail", "Important", "Trash", "Drafts", "Junk"))
          and any("Projects" in x for x in t) and any("Receipts" in x for x in t) and any("Choir" in x for x in t), t)
    check(f"the family door says {INBOXES} unread, as eumessages would be told", bool(door) and door.get("unread") == INBOXES, door and door.get("unread"))
    fr = r.get("fresh") or {}; th = fr.get("theirs") or {}
    check("new mail came (one each to Quay's bin and Quarantine, Gmail's Important, Gull's inbox), and Thunderbird holds both accounts and those folders as having new mail",
          fr.get("took") is True and fr.get("before") == [] and [th.get(k) for k in ("quay", "gull", "trash", "important")] == [True, True, True, True], [fr.get("took"), fr.get("before"), th])
    fq = (fr.get("folded") or {}).get("quay") or {}; fg = (fr.get("folded") or {}).get("gull") or {}
    check("folded, Quay's name is NOT in the colour of news (its new mail went to the bin and the spam) and its figure is still 3; Gull's is (its inbox took one), figure 4",
          fq.get("fresh") is False and fq.get("ink") != AMBER and fq.get("count") == "3" and fg.get("fresh") is True and fg.get("ink") == AMBER and fg.get("count") == "4", [fq, fg])
    fo = {n: (f, ink) for n, f, ink in fr.get("opened") or []}
    check("opened, only Gull's Inbox says new: not the bin, Quarantine or Important",
          [n for n, (f, ink) in fo.items() if f or ink == AMBER] == ["Inbox"] or sorted(n for n, (f, ink) in fo.items() if f or ink == AMBER) == ["Inbox"], fo)
    qa = fr.get("quarantine") or {}; bn = fr.get("bin") or {}; ib = fr.get("inbox") or {}
    check("the mail list: the mail just fetched into Quarantine, and the one in the bin, wear no spark of new mail; the one in Gull's inbox does",
          qa.get("aside") is True and qa.get("fresh", 0) >= 1 and qa.get("spark") == 0 and bn.get("aside") is True and bn.get("fresh", 0) >= 1 and bn.get("spark") == 0
          and ib.get("aside") is False and ib.get("fresh", 0) >= 1 and ib.get("spark") == ib.get("fresh"), [qa, bn, ib])
    m = r.get("more") or {}
    check("the ⋯ menu's one more thing: Drafts, Templates, Sent, Archives, Spam and Trash of every account under the Inbox, the accounts after, nothing twice",
          names(m.get("rows") or [])[:7] == ["Inbox", "Drafts", "Templates", "Sent", "Archives", "Spam", "Trash"] and names(m.get("rows") or [])[7:] == ACCTS + ["Local Folders"]
          and m.get("viaMenu") is True and all(x["pill"] == "" for x in (m.get("rows") or [])[1:7]), [names(m.get("rows") or []), m.get("viaMenu")])
    check("the unified Spam opens and holds the junk of every account that the server or Thunderbird flags (Harbour 6, Quay 40 and the one just in, Gull 20)",
          m.get("spam", {}).get("shown") is True and m["spam"].get("mails") == 67, m.get("spam"))
    check("…and its row says, when pointed at, which spam folders are not in it and why",
          m.get("says") == "Not in here: Spam of Orchard, Bulk Mail of Lantern workshop. The mail service does not mark them as spam, so they stay under their account.", m.get("says"))
    # Gull's [Gmail]/Trash is not in it: Thunderbird knows an IMAP account's bin by the name in its settings ("Trash"),
    # and takes Gmail's own only from a real Gmail server. Its row under the account is still plain figures.
    check("the unified Trash (Harbour 1, Quay 3 and the one just in) and Sent (5 mails of four accounts) open too",
          m.get("trash", {}).get("shown") is True and m["trash"].get("mails") == 1 + 3 + 1 and m.get("sent", {}).get("shown") is True and m["sent"].get("mails") == 5, [m.get("trash"), m.get("sent")])
    quiet = [x for x in op + (m.get("rows") or []) if x["name"] in ("Spam", "Quarantine", "Bulk Mail", "Trash", "Drafts", "Sent", "Sent Mail", "Archives", "All Mail", "Important", "Templates") and not x.get("selected")]
    check("no folder that is put aside has its name in amber or bold or is marked as having new mail, though the servers' folders had just been read",
          len(quiet) > 20 and not any(x["fresh"] for x in quiet) and all(x["ink"] != AMBER and x["bold"] == "400" for x in quiet), [(x["name"], x["ink"], x["bold"], x["fresh"]) for x in quiet if x["ink"] == AMBER or x["bold"] != "400" or x["fresh"]])
    o = r.get("off") or {}
    check("the switch off: Thunderbird's two sections, with their names, every account in both; on again, the one list",
          o.get("modes") == ["smart", "all"] and o.get("headers") == 2 and o.get("accountsShown") == 10 and o.get("on") == ["Inbox"] + ACCTS + ["Local Folders"], o)
    c = r.get("colours") or {}
    eight = {"rgb(%d, %d, %d)" % (int(v[0:2], 16), int(v[2:4], 16), int(v[4:6], 16)) for v in ("2E8F82", "4A7DD6", "9060CC", "4F8F2B", "CC5088", "2A8AAB", "6A72D8", "A855BC")}
    check("five accounts, each in the colour its address gives (one of the eight), none amber; the Outbox's icon is quiet too",
          len(c.get("before") or []) == 5 and set(c.get("before") or []) <= eight and c.get("outbox") not in (AMBER, None), c)
    check("Orchard taken away: the four that stay keep their colours, and the list shows it gone",
          c.get("after") == [x for i, x in enumerate(c.get("before") or []) if i != 1] and c.get("rowsAfter") == ["Inbox"] + [a for a in ACCTS if a != "Orchard"] + ["Local Folders"]
          and c.get("inboxAfter") == str(INBOXES) and c.get("inboxAfterMails") == INBOXES, c)   # Orchard's 1 gone, Gull's late one in
    z = c.get("sizes") or {}
    check("…and the window is whole after it (the tab fills it)", z.get("panels", 0) > 300 and z.get("panels") == z.get("browser") == z.get("body") and f"folderPane {z.get('body')}" in (z.get("panes") or []), z)


if __name__ == "__main__": main()
