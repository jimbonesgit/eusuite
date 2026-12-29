#!/usr/bin/env python3
"""Headless test of what eumail desktop's folder list shows at a start with several accounts (docs/EUMAIL.md §24):
each inbox once, no unread figure that counts spam, no folder dressed in the colour of news. On a COPY of the engine
with a throwaway HOME and profile (as ui_test.py; never your install, your profile or your mail).

    python3 eumail/desktop/tests/home_test.py <thunderbird folder> [--look FOLDER]

Three made-up accounts, all kept on this computer (POP on .invalid hosts that are never checked): one with a folder
Thunderbird itself knows as junk, one whose spam folder is only NAMED so ("Spam", 475 unread mails in it), one with
"Bulk Mail". Nothing leaves the machine. --look also draws the window into FOLDER. ~1 min.
"""
import glob, json, os, shutil, signal, subprocess, sys, tempfile, time
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import family_door_test as D
from conversation_test import mail

ACCOUNTS = (("harbour", "Harbour mail", "Robin Hale", "robin@harbour.invalid"),
            ("orchard", "Orchard", "Robin Hale", "robin@orchard.invalid"),
            ("lantern", "Lantern workshop", "R. Hale", "r.hale@lantern.invalid"))
SPAM = 475
LANTERN_URI = "mailbox://me@pop.lantern.invalid"


def by_address(address):
    """The layer's one rule (EumailHomeRules colourOf, the phone's EumailAccountColours.of), as the page reports a colour."""
    palette = ("2E8F82", "4A7DD6", "9060CC", "4F8F2B", "CC5088", "2A8AAB", "6A72D8", "A855BC")
    h = 0
    for ch in address.strip().lower(): h = (h * 31 + ord(ch)) % 65536
    v = palette[h % 8]
    return "rgb(%d, %d, %d)" % (int(v[0:2], 16), int(v[2:4], 16), int(v[4:6], 16))


def boxes(me):
    n = [0]
    def m(frm, subj, day, read=True):
        n[0] += 1
        return mail(f"{me.split('@')[1]}-{n[0]}", frm, me, subj, f"{['Mon','Tue','Wed','Thu','Fri','Sat','Sun'][day % 7]}, {day} Dec 2026 09:{n[0] % 60:02d}:00 +0000", "Hello.", read=read)
    junk = lambda k: "".join(m(f"Prize Office {i} <win{i}@prizes.invalid>", f"You have won, number {i}", 1 + i % 20, read=False) for i in range(k))
    if "harbour" in me:
        return {"Inbox": m("Mia Laurent <mia@harbour.invalid>", "Weekend on the island", 14) + m("Ana Ruiz <ana@tram.invalid>", "Tram timetable draft", 15, False)
                         + m("Yuki Sato <yuki@lantern.invalid>", "Lantern workshop photos", 15, False),
                "Sent": m("Robin Hale <robin@harbour.invalid>", "Re: Weekend on the island", 14), "Drafts": m("Robin Hale <robin@harbour.invalid>", "Notes for Thursday", 16, False),
                "Trash": m("Paper & Ink <orders@paperink.invalid>", "Sale ends tonight", 12, False), "Junk": junk(6),
                "Choir": m("Harbour Choir <choir@harbour.invalid>", "Altos: bar 40", 10, False)}
    if "orchard" in me:
        return {"Inbox": m("Tom Okafor <tom@orchard.invalid>", "Apples, again", 13) + m("Tom Okafor <tom@orchard.invalid>", "Pruning day", 16, False),
                "Sent": m("Robin Hale <robin@orchard.invalid>", "Re: Apples, again", 13), "Trash": "", "Spam": junk(SPAM)}
    return {"Inbox": m("Klara Vogt <klara@lantern.invalid>", "Seating for January", 13, False) + m("Klara Vogt <klara@lantern.invalid>", "Glass paint", 9)
                     + m("Paper & Ink <orders@paperink.invalid>", "Your notebook is on its way", 12, False) + m("Yuki Sato <yuki@lantern.invalid>", "Saturday?", 16, False),
            "Sent": "", "Trash": "", "Bulk Mail": junk(9)}


def main():
    if len(sys.argv) < 2 or not os.path.isfile(os.path.join(sys.argv[1], "thunderbird")): print(__doc__); sys.exit(2)
    engine = os.path.abspath(sys.argv[1])
    look = os.path.abspath(sys.argv[sys.argv.index("--look") + 1]) if "--look" in sys.argv else None
    for old in glob.glob(os.path.join(tempfile.gettempdir(), "eumail-home-test-*")):
        if time.time() - os.path.getmtime(old) > 7200: shutil.rmtree(old, ignore_errors=True)
    root = tempfile.mkdtemp(prefix="eumail-home-test-"); home = os.path.join(root, "home"); app = os.path.join(home, ".local/share/eumail")
    run = tempfile.mkdtemp(prefix="eu-", dir=os.environ.get("EUMAIL_TEST_RUN", "/tmp"))
    ok_all = False
    try:
        os.makedirs(app); D.copy_engine(engine, os.path.join(app, "thunderbird"))
        env = dict(os.environ, HOME=home, XDG_RUNTIME_DIR=run, EUMAIL_HOME=app, XDG_DATA_HOME=home + "/.local/share", XDG_CONFIG_HOME=home + "/.config", XDG_CACHE_HOME=home + "/.cache", MOZ_CRASHREPORTER_DISABLE="1")
        for k in ("DBUS_SESSION_BUS_ADDRESS", "DISPLAY", "WAYLAND_DISPLAY"): env.pop(k, None)
        subprocess.run([os.path.join(D.DESKTOP, "install.sh")], env=env, check=True, stdout=subprocess.DEVNULL)
        with open(os.path.join(app, "layer", "eumail.cfg"), "a") as f: f.write(open(os.path.join(HERE, "home_selftest.js")).read())
        profile = os.path.join(app, "profile"); os.makedirs(os.path.join(profile, "Mail", "Local Folders"))
        prefs = {k: v for k, v in D.PREFS.items() if not k.startswith(("mail.server.server1.", "mail.identity.id1.", "mail.account.account1."))}
        prefs.update({"mail.accountmanager.accounts": "account1,account3,account4,account2", "mail.rights.version": 99, "layout.css.devPixelsPerPx": "1.0",
                      "eumail.test.look": bool(look), "eumail.test.spam": SPAM,
                      # the note of an eumail from before 2026-12-28 (it goes), and in Thunderbird's own store (below) a colour Lantern had
                      "eumail.home.colourOf": json.dumps({"server1": 0, "server4": 2})})
        for i, (host, name, full, me) in zip((1, 3, 4), ACCOUNTS):
            box = os.path.join(profile, "Mail", f"pop.{host}.invalid"); os.makedirs(box)
            for n, text in boxes(me).items(): open(os.path.join(box, n), "w").write(text)
            prefs.update({f"mail.account.account{i}.identities": f"id{i}", f"mail.account.account{i}.server": f"server{i}",
                          f"mail.identity.id{i}.fullName": full, f"mail.identity.id{i}.useremail": me, f"mail.identity.id{i}.valid": True,
                          f"mail.server.server{i}.type": "pop3", f"mail.server.server{i}.hostname": f"pop.{host}.invalid", f"mail.server.server{i}.userName": "me",
                          f"mail.server.server{i}.name": name, f"mail.server.server{i}.directory-rel": f"[ProfD]Mail/pop.{host}.invalid",
                          f"mail.server.server{i}.login_at_startup": False, f"mail.server.server{i}.check_new_mail": False})
        with open(os.path.join(profile, "folderTree.json"), "w") as f: json.dump({"colors": {LANTERN_URI: "#ff8800"}}, f)
        with open(os.path.join(profile, "user.js"), "w") as f:
            for k, v in prefs.items(): f.write(f"user_pref({json.dumps(k)}, {json.dumps(v)});\n")
        out = os.path.join(profile, "eumail-test-home.json")
        log = open(os.path.join(root, "thunderbird.log"), "a")
        tb = subprocess.Popen([os.path.join(home, ".local/bin/eumail"), "--headless"], env=env, stdout=log, stderr=log, start_new_session=True)
        def done():
            try: return json.load(open(out)).get("stage") == "done"
            except (OSError, ValueError): return False
        D.until(done, 200)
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
                if n.startswith("eumail-home") and n.endswith(".png"): shutil.copy(os.path.join(profile, n), look)
        print(json.dumps(r, indent=1, ensure_ascii=False))
        bad = []
        def check(name, ok, got=None):
            print(("ok   " if ok else "FAIL ") + name + ("" if ok else f"   got: {got}"))
            if not ok: bad.append(name)
        check("the self-test ran without an error", not r.get("errors"), r.get("errors"))
        CHECKS(r, check)
        ok_all = not bad
        print("PASSED" if ok_all else f"FAILED: {bad}")
    finally:
        shutil.rmtree(run, ignore_errors=True)
        if ok_all or "--keep" not in sys.argv: shutil.rmtree(root, ignore_errors=True)
        else: print("     logs:", root)
    sys.exit(0 if ok_all else 1)


def CHECKS(r, check):
    names = lambda rows: [x["name"] for x in rows]
    by = lambda rows, name, under="": next((x for x in rows if x["name"] == name and x["under"] == under), None) or {}
    AMBER = "rgb(212, 134, 10)"
    check("the rules' folder flags are Thunderbird's", r.get("flags") is True, r.get("flags"))
    rows = r.get("rows") or []
    # ── each inbox once ──
    check("at a start: one list, the one Inbox then each account once, no section names, nothing twice",
          names(rows) == ["Inbox", "Harbour mail", "Orchard", "Lantern workshop", "Local Folders"] and r.get("headers") == 0 and r.get("once") is True
          and all(x["mode"] == "all" for x in rows), [names(rows), r.get("headers"), r.get("once")])
    check("Thunderbird's Unified Folders stay switched on underneath (they keep the one Inbox over every inbox), below All Folders", r.get("modes") == ["all", "smart"], r.get("modes"))
    check("the one Inbox is what is shown, and its row in the list is the one chosen", "smart" in (r.get("shown") or "") and (r.get("selected") or {}).get("uri") == r.get("shown")
          and (r.get("selected") or {}).get("head") is True and (r.get("selected") or {}).get("inSight") is True, [r.get("shown"), r.get("selected")])
    check("the keyboard walks only the rows in sight", bool(r.get("keyboard")) and set(r.get("keyboard")) == {"all"} and len(r.get("keyboard")) == len(rows), r.get("keyboard"))
    opened = r.get("opened") or []
    check("opened out: each account's own folders under it, its Inbox first, every folder once",
          [x["name"] for x in opened if x["under"] == "Orchard"][:1] == ["Inbox"] and {x["name"] for x in opened if x["under"] == "Orchard"} >= {"Inbox", "Sent", "Spam"}
          and r.get("twice") == [] and sum(1 for x in opened if x["type"] == "inbox") == 4, [names(opened), r.get("twice")])
    # ── the figures ──
    check("the one Inbox counts every inbox's unread mail, in amber", by(rows, "Inbox").get("count") == "6" and by(rows, "Inbox").get("pill") == AMBER, by(rows, "Inbox"))
    check(f"a folded account with 1 unread mail and {SPAM} in a folder only named Spam says 1 (Thunderbird's own sum: {SPAM + 1})",
          by(rows, "Orchard").get("count") == "1" and (r.get("aside") or {}).get("theirs") == SPAM + 1 and (r.get("aside") or {}).get("flagged") is False, [by(rows, "Orchard"), r.get("aside")])
    check("a folded account counts its inbox and the person's own folders: no spam, bin or drafts (Harbour 2 + 1 of Choir; Lantern 3, not Bulk Mail's 9)",
          by(rows, "Harbour mail").get("count") == "3" and by(rows, "Lantern workshop").get("count") == "3" and (r.get("aside") or {}).get("figure") == [3, 1, 3], [by(rows, "Harbour mail"), by(rows, "Lantern workshop"), r.get("aside")])
    a = r.get("aside") or {}
    check("put aside: a folder named Spam, one named Bulk Mail, the one Thunderbird knows as junk; not an inbox, not a folder of the person's own",
          [a.get("spam"), a.get("bulk"), a.get("junk"), a.get("choir"), a.get("inbox")] == ["junk", "junk", "junk", "", ""], a)
    spam = by(opened, "Spam", "Orchard"); bulk = by(opened, "Bulk Mail", "Lantern workshop"); junk = next((x for x in opened if x["under"] == "Harbour mail" and x["uri"].endswith("/Junk")), {})
    check("a folder only named Spam looks as the junk folder does: its own figure as plain figures, not bold, no amber",
          spam.get("type") == "junk" and spam.get("count") == str(SPAM) and spam.get("pill") == "" and spam.get("bold") == "400"
          and bulk.get("type") == "junk" and bulk.get("pill") == "" and junk.get("type") == "junk" and junk.get("pill") == "", [spam, bulk, junk])
    check("only inboxes and folded accounts wear the amber figure", all((x["pill"] == AMBER) == (x["type"] == "inbox" or bool(x["server"])) for x in rows + opened if x["count"]), [(x["name"], x["pill"]) for x in opened if x["count"]])
    f = r.get("follows") or {}
    check("the figure follows the inbox (0 read, 2 unread) and never the spam folder (5 of its mails read: unchanged)",
          f.get("before") == "1" and f.get("none") == "" and f.get("two") == "2" and f.get("afterSpam") == "2" and f.get("spamNow") == SPAM - 5, f)
    check("new mail in a folder only named Spam raises no alert", (r.get("alert") or {}).get("wrapped") is True and (r.get("alert") or {}).get("spam") == 0, r.get("alert"))
    off = r.get("newsOff") or {}; on = r.get("newsOn") or {}
    check(f"settings: the figures' switch off gives Thunderbird's own sums ({SPAM + 1}) and its own look for the folder; on again, 1",
          off.get("orchard") == str(SPAM + 1) and off.get("aside") == "" and (off.get("spam") or {}).get("type") == "" and (on.get("spam") or {}).get("type") == "junk" and on.get("orchard") == "1", [off, on])
    # ── more ──
    m = r.get("menu") or {}; more = r.get("more") or []
    check("the folder list's ⋯ menu ends with the one more thing", m.get("there") is True and m.get("last") is True and m.get("label") == "Drafts, sent, spam and bin of every account together", m)
    check("More: the folders over every account stand under the one Inbox, each once, the accounts after",
          names(more)[:7] == ["Inbox", "Drafts", "Templates", "Sent", "Archives", "Spam", "Trash"] and names(more)[7:] == ["Harbour mail", "Orchard", "Lantern workshop", "Local Folders"]
          and all(x["head"] for x in more[:7]) and all(x["pill"] == "" for x in more[1:7]), names(more))
    check("…and what was chosen stays chosen", r.get("moreSelected") is True, r.get("moreSelected"))
    check("More off again while Sent of every account is shown: the one Inbox alone, and it is what is shown",
          r.get("moreOff") == ["Inbox"] and "Sent" in (r.get("moreSent") or "") and (r.get("moreOffShown") or [""])[0] == r.get("shown") and (r.get("moreOffShown") or [0, 0])[1] is True, [r.get("moreOff"), r.get("moreSent"), r.get("moreOffShown")])
    # ── off, on, the person's own choice ──
    o = r.get("off") or {}
    check("settings: Each inbox once off gives Thunderbird's two sections back as they were, names and all",
          o.get("modes") == ["smart", "all"] and o.get("kept") == "smart,all" and o.get("once") is False and o.get("headers") == 2 and o.get("heads") == 0 and o.get("smart", 0) >= 7 and o.get("keyboard") is True, o)
    n = r.get("on") or {}
    check("…and on again, the one list, with what was shown still chosen", n.get("modes") == ["all", "smart"] and n.get("once") is True and n.get("rows") == ["Inbox", "Harbour mail", "Orchard", "Lantern workshop", "Local Folders"] and n.get("selected") is True, n)
    t = r.get("theirs") or {}; b = r.get("back") or {}
    check("a choice of Folder Modes of the person's own (a third section) is left as Thunderbird shows it; back to the two, one list again",
          t.get("once") is False and t.get("heads") == 0 and t.get("smart", 0) >= 7 and b.get("once") is True and b.get("heads") == 1, [t, b])
    # ── colours ──
    c = r.get("colours") or {}
    # the test's profile carries what an older eumail and Thunderbird kept: a note of handed-out colours, and an orange
    # of Lantern's own. T36: ONCE, every account is brought to the colour its address gives; the mark says it was done.
    g = c.get("given") or [None] * 3
    want = [by_address(a[3]) for a in ACCOUNTS]
    check("at the first start every account is brought to the colour its address gives, as on the phone: the orange Lantern had and the older note are gone, the mark is set",
          g == want and c.get("kept") == [None] * 3 and c.get("note") is False and c.get("mark") is True and c.get("lanternWas") == "mailbox", c)
    check("Local Folders and the Inbox are the quiet tone; none amber", c.get("local") == c.get("inboxIcon") and c.get("local") not in g and AMBER not in g, c)
    check("the accounts' icons wear the same", c.get("icons") == g, c)
    check("in the one Inbox each mail's bar is its account's colour", set(c.get("bars") or []) == set(g), c.get("bars"))
    check("a colour the person chooses afterwards is drawn exactly as chosen, also a dark one (#123456), and kept; the list drawn again, as at a later start, moves nothing",
          c.get("chosen") == ["rgb(18, 52, 86)"] * 2 + [g[1]] and c.get("chosenKept") == "#123456" and c.get("again") == ["rgb(18, 52, 86)", "#123456", g[1], g[2]] and c.get("chosenSeen") == ["rgb(74, 144, 217)"] * 2, [c.get("chosen"), c.get("chosenKept"), c.get("again"), c.get("chosenSeen")])
    check("reset in Thunderbird's settings, the account is the colour its address gives again", c.get("reset") == [want[0]] * 2, c.get("reset"))


if __name__ == "__main__": main()
