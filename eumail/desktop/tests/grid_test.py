#!/usr/bin/env python3
"""Headless test of eumail desktop's empty mail area as tiles (layer/ui/EumailGrid.sys.mjs, docs/EUMAIL.md §10.4) on a
COPY of the engine with a throwaway HOME and profile and made-up local mail (as ui_test.py; never your install, your
profile or your mail). Nothing is asked of any server: one POP account on a .invalid host that is never checked.

    python3 eumail/desktop/tests/grid_test.py <thunderbird folder> [--look FOLDER]

--look: pictures of the window with the tiles (arranging, and after Done) into FOLDER.

Two starts: the first arranges (every way in, every tile, moving, resizing, undo, taking off, opening a mail and a
folder from a tile, a second tab) and leaves an arrangement; the second shows it is still there and that "Suggested
arrangement" makes the area plain again. ~2 min.
"""
import glob, json, os, shutil, signal, subprocess, sys, tempfile, time
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import family_door_test as D

ME = "Test Person <me@example.invalid>"
def mail(mid, frm, subj, date, body, read=True):
    return (f"From - Thu Nov 19 10:00:00 2026\nX-Mozilla-Status: {'0001' if read else '0000'}\nX-Mozilla-Status2: 00000000\nFrom: {frm}\nTo: {ME}\n"
            f"Subject: {subj}\nDate: {date}\nMessage-ID: <{mid}@example.invalid>\nMIME-Version: 1.0\nContent-Type: text/plain; charset=utf-8\n\n{body}\n\n")

def start(home, env, root, out, seconds=120):
    log = open(os.path.join(root, "thunderbird.log"), "a")
    tb = subprocess.Popen([os.path.join(home, ".local/bin/eumail"), "--headless"], env=env, stdout=log, stderr=log, start_new_session=True)
    def done():
        try: return json.load(open(out)).get("stage") == "done"
        except (OSError, ValueError): return False
    D.until(done, seconds)
    try: os.killpg(tb.pid, signal.SIGTERM); tb.wait(20)
    except Exception:
        try: os.killpg(tb.pid, signal.SIGKILL); tb.wait(5)
        except Exception: pass
    try: return json.load(open(out))
    except (OSError, ValueError): return None

def main():
    if len(sys.argv) < 2 or not os.path.isfile(os.path.join(sys.argv[1], "thunderbird")): print(__doc__); sys.exit(2)
    engine = os.path.abspath(sys.argv[1])
    for old in glob.glob(os.path.join(tempfile.gettempdir(), "eumail-grid-test-*")):
        if time.time() - os.path.getmtime(old) > 7200: shutil.rmtree(old, ignore_errors=True)
    root = tempfile.mkdtemp(prefix="eumail-grid-test-"); home = os.path.join(root, "home"); app = os.path.join(home, ".local/share/eumail")
    run = tempfile.mkdtemp(prefix="eu-", dir=os.environ.get("EUMAIL_TEST_RUN", "/tmp"))
    ok_all = False
    try:
        os.makedirs(app); D.copy_engine(engine, os.path.join(app, "thunderbird"))
        env = dict(os.environ, HOME=home, XDG_RUNTIME_DIR=run, EUMAIL_HOME=app, XDG_DATA_HOME=home + "/.local/share", XDG_CONFIG_HOME=home + "/.config", XDG_CACHE_HOME=home + "/.cache", MOZ_CRASHREPORTER_DISABLE="1")
        for k in ("DBUS_SESSION_BUS_ADDRESS", "DISPLAY", "WAYLAND_DISPLAY"): env.pop(k, None)
        subprocess.run([os.path.join(D.DESKTOP, "install.sh")], env=env, check=True, stdout=subprocess.DEVNULL)
        with open(os.path.join(app, "layer", "eumail.cfg"), "a") as f: f.write(open(os.path.join(HERE, "grid_selftest.js")).read())
        profile = os.path.join(app, "profile"); box = os.path.join(profile, "Mail", "pop.example.invalid")
        os.makedirs(box); os.makedirs(os.path.join(profile, "Mail", "Local Folders"))
        inbox = [
            mail("a1", "Anna <anna@example.invalid>", "Garden plan", "Thu, 19 Nov 2026 10:00:00 +0000", "The garden.", read=False),
            mail("b1", "Ben <ben@example.invalid>", "Lunch", "Thu, 19 Nov 2026 11:00:00 +0000", "Lunch?"),
            mail("n1", "Shop <noreply@shop.example.invalid>", "Your order", "Thu, 19 Nov 2026 12:00:00 +0000", "Bought.", read=False),
            mail("m1", ME, "Note to self", "Thu, 19 Nov 2026 13:00:00 +0000", "Mine."),
            mail("c1", "Carla <carla@example.invalid>", "<b>Tickets</b> & plans", "Thu, 19 Nov 2026 14:00:00 +0000", "Tickets.", read=False),
        ]
        open(os.path.join(box, "Inbox"), "w").write("".join(inbox))
        open(os.path.join(box, "Projects"), "w").write(mail("p1", "Dora <dora@example.invalid>", "Project start", "Thu, 19 Nov 2026 09:00:00 +0000", "Start.", read=False)
                                                       + mail("p2", "Ben <ben@example.invalid>", "Project end", "Thu, 19 Nov 2026 15:00:00 +0000", "End."))
        prefs = dict(D.PREFS); prefs["mailnews.start_page.enabled"] = True   # our start page: a file beside the engine, nothing fetched
        lookTo = sys.argv[sys.argv.index("--look") + 1] if "--look" in sys.argv else None
        if lookTo: prefs["eumail.test.look"] = True
        with open(os.path.join(profile, "user.js"), "w") as f:
            for k, v in prefs.items(): f.write(f"user_pref({json.dumps(k)}, {json.dumps(v)});\n")
        r1 = start(home, env, root, os.path.join(profile, "eumail-test-grid.json"))
        r2 = start(home, env, root, os.path.join(profile, "eumail-test-grid-2.json")) if r1 else None
        if lookTo:
            os.makedirs(lookTo, exist_ok=True)
            for n in ("grid-look-arranging.png", "grid-look.png"):
                if os.path.exists(os.path.join(profile, n)): shutil.copy(os.path.join(profile, n), lookTo)
        if not r1: print(open(os.path.join(root, "thunderbird.log")).read()[-3000:]); sys.exit("no result")
        print(json.dumps({"first": r1, "second": r2}, indent=1, ensure_ascii=False))
        bad = []
        def check(name, ok, got=None):
            print(("ok   " if ok else "FAIL ") + name + ("" if ok else f"   got: {got}"))
            if not ok: bad.append(name)
        r = r1
        check("ran without an error", not r["errors"] and not r.get("console"), [r["errors"], r.get("console")])
        p = r.get("plain", {})
        check("plain at first: shown over the empty area, no tile, not filled, only Arrange", p.get("shown") and p.get("tiles") == 0 and not p.get("filled") and p.get("arrange") and p.get("pref") is False, p)
        check("over our start page too", p.get("startPage") is True, p)
        check("a mail shown: the area gives way; closed: it is back", r.get("mailShown") is False and r.get("closedAgain") is True, [r.get("mailShown"), r.get("closedAgain")])
        b = r.get("bar", [])
        check("Arrange: the bar offers the tiles, a folder, Done", b == ["+ Unread", "+ Recent from people", "+ Search", "+ A folder", "Done"], b)
        check("three tiles and a folder added, and kept", r.get("added") == ["unread", "people", "search", "folder1"] and r.get("keptPref") == 4, [r.get("added"), r.get("keptPref")])
        u = r.get("unread", [])
        check("Unread: the account's Inbox with its 3 unread, then Projects with 1", u == [["Test account", "3"], ["Projects", "1"]], u)
        pe = r.get("people", [])
        check("Recent from people: newest first, no noreply sender, not me", pe == ["Carla", "Ben", "Anna"], pe)
        check("a subject is words, never markup", r.get("subject") == "<b>Tickets</b> & plans", r.get("subject"))
        check("the folder's tile: its name, unread count, newest mail first", r.get("folder") == {"name": "Projects", "count": "1", "rows": ["Ben", "Dora"]}, r.get("folder"))
        check("words on a tile can be selected and copied", r.get("selectable") == "text", r.get("selectable"))
        mv = r.get("moved", {})
        check("a tile dragged to the top: it stays there, what it covered goes down", mv.get("search") == [0, 0, 12, 1] and mv.get("unreadY") == 1 and mv.get("sound"), mv)
        check("Shift+→ makes the focused tile wider", r.get("wider") == 7, r.get("wider"))
        check("Undo takes the last step back", r.get("undone") == 6, r.get("undone"))
        check("Undo is a chip over the bar, not a button in it; none before a change", r.get("chipBefore") is True and r.get("chip") == {"shown": True, "text": "Undo", "overBar": True, "inBar": False}, [r.get("chipBefore"), r.get("chip")])
        check("the chip outlives Done, takes the change back, goes by itself after ten seconds", r.get("chipAfter") == {"gone": True, "shown": True, "back": True, "hidden": True, "left": 0}, r.get("chipAfter"))
        check("× takes a tile off, and + offers it again", r.get("away") == {"gone": True, "offered": True}, r.get("away"))
        check("Done: arranging ends, the arrangement stays", r.get("done") == {"arranging": False, "tiles": 4}, r.get("done"))
        check("a mail from a tile opens in this tab", r.get("openedMail") == {"shown": True, "subject": "Garden plan", "gridHidden": True}, r.get("openedMail"))
        check("a folder from a tile opens in this tab", r.get("openedFolder") == "Projects", r.get("openedFolder"))
        check("the mail opened from a tile is read: the count follows", r.get("countFollows") == "2", r.get("countFollows"))
        check("a hold on an empty part arranges; Esc is Done", r.get("hold") == [True, False], r.get("hold"))
        check("a right click: Arrange tiles, Add a tile", r.get("menu", [])[-2:] == ["Arrange tiles", "Add a tile"], r.get("menu"))
        check("a second tab shows the same tiles", r.get("secondTab") == ["search", "unread", "folder1"], r.get("secondTab"))
        check("the gear turns it off and on", r.get("gearOff") == {"hidden": True, "back": True}, r.get("gearOff"))
        s = r2 or {}
        check("second start: ran without an error", r2 is not None and not s.get("errors") and not s.get("console"), s and [s.get("errors"), s.get("console")])
        check("second start: the arrangement is still there", s.get("kept") == ["search", "unread", "folder1"], s.get("kept"))
        check("Suggested arrangement: plain again, nothing kept", s.get("suggested") == {"tiles": 0, "pref": False, "filled": False}, s.get("suggested"))
        ok_all = not bad
        print("PASSED" if ok_all else f"FAILED: {bad}")
    finally:
        shutil.rmtree(run, ignore_errors=True)
        if ok_all: shutil.rmtree(root, ignore_errors=True)
        else: print("     logs:", root)
    sys.exit(0 if ok_all else 1)

if __name__ == "__main__": main()
