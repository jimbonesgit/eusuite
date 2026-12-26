"""Run by run.sh (EUT_PLAY=closesall) inside its private desktop: EVERY PROGRAM OF THE FAMILY ENDS WHEN IT IS CLOSED (docs/FAMILY_UI.md
§22). Jim, 2026-12-25: euinstaller, closed on the 23rd, was still a process two days later, frozen inside Java's own exit, and its
update waited for it. So each packaged program is closed in every way a person closes one, and its PROCESS must be gone within
seconds, or its icon be in the tray (only the ones that may stay there). EUT_ONE="eutime eubooks": only these. EUT_WAYS=…: only these ways.
  start    closed the moment its window is there        settled  closed after a while
  quit     asked to quit on its socket                   again    started a second time, then closed
  keys     started a second time while another window is in front: the keys work without a click
  asleep   closed while it could not run, then woken     lent     its tab in euhome's window, that window closed
  tab      its tab in euhome's window, the tab's own ✕   behind   its tab behind another in euhome, started again: something shows
  guest    another program's tab in its window           tray     with a tray: gone, or its icon there
  frozen   Java's exit never finishes (closes_frozen.c): the program ends all the same
  chosen   eumessages with its tray switch off, then on
  xerror   the X server's "no such window" met slowly as the program leaves: what froze euinstaller (closes_xerror.c)
  corpse   a leftover of itself, frozen in its exit: the next start clears it"""
import os, signal, sys
src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "tabs.py")).read()
exec(src[:src.index("\ndef inside(")])   # (check, ask, tab, shell, windows, until, shot: the same as the tabs' play)

APPS = "eumeter eusync euhome euview eufiles euweather eumessages eutime eusafe eubooks eustudio euinstaller eureferences eucalendar".split()
TRAY = {"eusync", "eusafe", "euweather", "eumessages"}
SECONDS = 12
EXT = "ubuntu-appindicators@ubuntu.com"
ICONS = "Object.entries(Main.panel.statusArea).filter(([k, v]) => k.startsWith('appindicator') && v._indicator).map(([k, v]) => String(v._indicator.id))"
icon = lambda app: any(app in i for i in shell(ICONS) or [])
seen = lambda app: [w for w in windows() if w["app"] == app and w["seen"]]
running = lambda app: subprocess.run(["pgrep", "-f", f"^{OPT}/{app}/"], capture_output=True, text=True).stdout.split()
table = {}


def start(app, *args, env=None):
    if not args: args = {"euview": (DOC,), "eufiles": (HOME + "/record",)}.get(app, ())
    return subprocess.Popen([f"{OPT}/{app}/bin/{app}", *args], stdout=open(f"{OUT}/{app}.log", "a"), stderr=subprocess.STDOUT, start_new_session=True, env={**os.environ, **(env or {})})


def close(app):
    """The window's own close, as its ✕ asks it."""
    for w in seen(app):
        shell(f"global.get_window_actors().map(a => a.meta_window).filter(w => w.get_pid() == {w['pid']}).forEach(w => w.delete(global.get_current_time()))")


def click(x, y):
    shell("global.eutMouse ??= global.stage.context.get_backend().get_default_seat().create_virtual_device(0)"); time.sleep(0.3)
    shell(f"global.eutMouse.notify_absolute_motion(GLib.get_monotonic_time(), {x}, {y})"); time.sleep(0.6)
    for down in (1, 0): shell(f"global.eutMouse.notify_button(GLib.get_monotonic_time(), 1, {down})"); time.sleep(0.1)


def look(app, way):
    """What a program that stayed is doing: its threads beside the pictures, in its own log what each does in Java."""
    shot(f"stays-{app}-{way}")
    for pid in running(app):
        names = sorted(open(f"/proc/{pid}/task/{t}/comm").read().strip() for t in os.listdir(f"/proc/{pid}/task"))
        open(f"{OUT}/stays-{app}-{way}.txt", "a").write("\n".join(names) + "\n")
        try: os.kill(int(pid), signal.SIGQUIT)
        except OSError: pass
    time.sleep(1)


def over(app, way, seconds=SECONDS):
    """[app] was closed in this way: is its process gone?"""
    t = time.time(); gone = until(lambda: not running(app), seconds); took = round(time.time() - t, 1)
    table.setdefault(app, {})[way] = f"{took}" if gone else "STAYS"
    if not check(f"{app}, {way}: its process is gone ({took} s)", gone, [running(app), windows()]): look(app, way)
    clear(app)
    return gone


def clear(*apps):
    for app in apps:
        for pid in running(app):
            try: os.kill(int(pid), signal.SIGKILL)
            except OSError: pass
        until(lambda: not running(app), 5)


def up(app, wait=3.0, **kw):
    p = start(app, **kw); ok = until(lambda: seen(app), 60); time.sleep(wait)
    return p if ok else (check(f"{app} shows its window", False, windows()), p)[1]


def lend(app, host):
    """[app]'s first tab given to [host], laid over its page."""
    if app == "euview":   # (it lists only what is lent; a file is asked for as a tab, as euhome and eufiles ask)
        d = until(lambda: ask(app, op="open", files=[DOC], into=host).get("drag"), 20)
        time.sleep(6)
        ok = d and tab(host, "offer", drag=ask(app, op="open", files=[DOC], into=host).get("drag") or d).get("ok")
        return "document" if ok and until(lambda: any(x.get("host") == host for x in tab(app, "list").get("tabs", [])), 20) else None
    t = until(lambda: ask(app, op="tab", v=1, act="list").get("tabs"), 20); time.sleep(6)      # (a program learns some seconds in that eushell is there)
    if not t: return None
    ok = tab(app, "give", tab=t[0]["tab"], host=host).get("ok")
    return t[0]["tab"] if ok and until(lambda: any(x.get("host") == host for x in tab(app, "list").get("tabs", [])), 20) else None


def way_start(app): up(app, 0); close(app); over(app, "start")
def way_settled(app): up(app, 12); close(app); over(app, "settled")


def way_quit(app):
    up(app); a = until(lambda: ask(app, op="quit"), 5)
    check(f"{app}, quit: it says yes", a.get("ok") is True, a); over(app, "quit")


def way_again(app):
    up(app); q = start(app)
    # (eustudio: a second one is another project's; both are closed)
    if app != "eustudio": check(f"{app}, again: the second start leaves", until(lambda: q.poll() is not None, 20))
    else: time.sleep(6)
    check(f"{app}, again: a window shows", seen(app)); close(app); time.sleep(1); close(app); over(app, "again")


def answers(app, name):
    """Does the page answer the keyboard? Tab moves the mark of what has it: the window is another picture after a few
    than before, what moves by itself (a clock, a caret) left out."""
    from PIL import Image, ImageChops, ImageFilter
    x, y, w, h = seen(app)[0]["at"]
    def look(k):
        shot(f"keys-{app}-{name}-{k}"); time.sleep(0.4)
        return Image.open(f"{OUT}/keys-{app}-{name}-{k}.png").convert("L").crop((max(x, 0), y, min(x + w, 1600), min(y + h, 1000)))
    still = [look(k) for k in range(3)]
    moving = ImageChops.lighter(ImageChops.difference(still[0], still[1]), ImageChops.difference(still[1], still[2])).point(lambda v: 255 if v > 6 else 0).filter(ImageFilter.MaxFilter(25))
    shell("global.eutKeys ??= global.stage.context.get_backend().get_default_seat().create_virtual_device(1)"); time.sleep(0.3)
    most = 0
    for k in range(3, 9):
        for down in (1, 0): shell(f"global.eutKeys.notify_keyval(GLib.get_monotonic_time(), 0xff09, {down})"); time.sleep(0.05)
        time.sleep(0.7)
        d = ImageChops.subtract(ImageChops.difference(still[2], look(k)).point(lambda v: 255 if v > 6 else 0), moving)
        most = max(most, d.histogram()[255])
    return most > 60, most


def way_keys(app):
    """Started again while its window is open (behind another window): it comes forward, and the keys work without a click (Jim's eureferences, 2026-12-26)."""
    front = lambda: shell("global.display.focus_window ? global.display.focus_window.get_pid() : 0")
    up(app, 8); shell("Main.overview.hide()"); time.sleep(1)
    before = answers(app, "before")
    o = "eucalendar" if app != "eucalendar" else "eutime"; up(o, 3)
    q = start(app); time.sleep(6)
    here = front() in [w["pid"] for w in seen(app)]   # (a second eustudio is another project's window)
    after = answers(app, "after")
    table.setdefault(app, {})["keys"] = ("live" if after[0] else "DEAD") + ("" if before[0] else " (before too)")
    check(f"{app}, keys: started again, its window is in front and the keys work", here and after[0], [here, before, after])
    clear(o)


def way_asleep(app):
    up(app)
    ps = [int(p) for p in running(app)]
    for p in ps: os.kill(p, signal.SIGSTOP)
    time.sleep(3); close(app); time.sleep(20)
    for p in ps: os.kill(p, signal.SIGCONT)
    over(app, "asleep")


def way_lent(app):
    if app in ("euhome", "eusafe"): return   # (euhome is the host; eusafe lends no tab and holds none)
    up("euhome", 1); up(app)
    if check(f"{app}, lent: its tab goes into euhome's window", lend(app, "euhome"), tab(app, "list")):
        time.sleep(3)
        close("euhome"); time.sleep(3)
        if app in ("eumeter", "euview", "eufiles") and seen(app): close(app)   # (they have more than one tab: what was not lent is still in a window of their own)
        over(app, "lent")
    clear(app, "euhome")


def way_tab(app):
    if app in ("euhome", "eusafe"): return   # (euhome is the host; eusafe lends no tab and holds none)
    up("euhome", 1); up(app)
    if check(f"{app}, tab: its tab goes into euhome's window", lend(app, "euhome"), tab(app, "list")):
        time.sleep(3); h = seen("euhome")[0]; x, y, w, _ = h["at"]; shot(f"tab-{app}")
        # its ✕ in euhome's strip, the second tab's (euhome's own "Family" is the first): found by walking along that tab's end
        for dx in range(206, 290, 8):
            click(x + dx, y + STRIP_Y)
            if not any(t.get("host") for t in tab(app, "list").get("tabs", [])): break
        time.sleep(2)
        check(f"{app}, tab: its own ✕ was pressed, not euhome's: euhome is still there", seen("euhome") and not any(t.get("host") for t in tab(app, "list").get("tabs", [])), tab(app, "list")) or shot(f"tab-{app}-after")
        if app in ("eumeter", "euview", "eufiles") and seen(app): close(app)
        over(app, "tab")
    clear(app, "euhome")


def way_guest(app):
    if app == "eusafe": return
    other = "eutime" if app == "eucalendar" else "eucalendar"
    up(app); up(other)
    if check(f"{app}, guest: {other}'s tab goes into its window", lend(other, app), tab(other, "list")):
        time.sleep(3); shot(f"guest-{app}"); close(app); over(app, "guest"); over(other, f"in-{app}")
    clear(app, other)


def way_behind(app):
    if app in ("euhome", "eusafe"): return   # (euhome is the host; eusafe lends no tab and holds none)
    up("euhome", 1); up(app)
    if check(f"{app}, behind: its tab goes into euhome's window", lend(app, "euhome"), tab(app, "list")):
        time.sleep(2); up("eutime" if app != "eutime" else "eucalendar"); o = "eutime" if app != "eutime" else "eucalendar"
        lend(o, "euhome"); time.sleep(3)
        q = start(app); shown = until(lambda: seen(app), 25)
        check(f"{app}, behind: started again while its tab stands behind another, it shows", shown, windows()) or shot(f"behind-{app}")
        table.setdefault(app, {})["behind"] = "shows" if shown else "NOTHING"
        clear(o)
    clear("euhome", app)


def way_chosen(app):
    """eumessages' own switch: off, closing ends it though there is a tray; on, it goes there, and its icon is what shows."""
    if app != "eumessages": return
    shell(f"Main.extensionManager.enableExtension('{EXT}')"); time.sleep(3)
    d = f"{HOME}/.local/share/eumessages"; os.makedirs(d, exist_ok=True)
    for on in (0, 1):
        open(f"{d}/prefs.properties", "w").write(f"tray={on}\n")
        up(app, 8); close(app)
        if on:
            time.sleep(8); there = running(app) and icon(app) and not seen(app)
            check("eumessages, its switch on: no window, its icon in the tray", there, [running(app), icon(app)]); table.setdefault(app, {})["switch-on"] = "in the tray" if there else "WRONG"
            check("and quit ends it", ask(app, op="quit").get("ok")); over(app, "switch-on-quit")
        else: over(app, "switch-off")
    os.remove(f"{d}/prefs.properties"); shell(f"Main.extensionManager.disableExtension('{EXT}')"); time.sleep(2)


def way_tray(app):
    shell(f"Main.extensionManager.enableExtension('{EXT}')"); time.sleep(3)
    up(app, 8); close(app); time.sleep(8)
    left, there = running(app), icon(app)
    table.setdefault(app, {})["tray"] = "gone" if not left else "in the tray" if there else "STAYS"
    if not check(f"{app}, tray: gone, or its icon is in the tray", not left or there and app in TRAY, [left, there]): look(app, "tray")
    clear(app); shell(f"Main.extensionManager.disableExtension('{EXT}')"); time.sleep(2)


FROZEN, XERROR = "/tmp/frozen.so", "/tmp/xerror.so"
def way_frozen(app):
    p = up(app, env={"LD_PRELOAD": FROZEN}); close(app); over(app, "frozen", 25)
    check(f"{app}, frozen: it was the kernel's alarm that ended it (so this way tries what it says)", p.poll() == -signal.SIGALRM, p.poll())


def way_xerror(app):
    """What froze euinstaller, made certain: the X server's error is being told to Java, the display's lock held, as Java leaves."""
    p = up(app, env={"LD_PRELOAD": XERROR}); close(app); over(app, "xerror", 25)
    # (gone is not enough here: by its own exit, not by the alarm behind it)
    check(f"{app}, xerror: it left by itself, not by the kernel's alarm", p.poll() == 0, p.poll())


def way_corpse(app):
    """A copy from before the mending, frozen in its exit (the mending switched off for it): the next start clears it."""
    p = up(app, env={"LD_PRELOAD": FROZEN, "EU_END_UNSURE": "1"}); close(app); time.sleep(8)
    if not check(f"{app}, corpse: the made-up leftover is there", p.poll() is None and not seen(app), windows()): return clear(app)
    q = up(app, 0)
    ok = until(lambda: p.poll() is not None, 60)
    table.setdefault(app, {})["corpse"] = "cleared" if ok else "STAYS"
    check(f"{app}, corpse: the next start opens a window and clears the leftover", ok and seen(app), [running(app), windows()])
    close(app); over(app, "after-corpse")


STRIP_Y = int(os.environ.get("EUT_STRIP_Y", "20"))
r = subprocess.run(["curl", "-sS", "-m", "5", "https://github.com"], capture_output=True, text=True)
check("nothing of the internet can be reached from in here", r.returncode != 0, r.stdout[:80])
check("eushell is on", until(lambda: os.path.exists(f"{RUN}/eu/eushell.sock"), 15))
for so, c in ((FROZEN, "closes_frozen.c"), (XERROR, "closes_xerror.c")):
    subprocess.run(["gcc", "-shared", "-fPIC", "-o", so, os.path.join(os.path.dirname(os.path.abspath(__file__)), c), "-ldl"], check=True)
shell("Main.overview.hide()"); time.sleep(2)
os.makedirs(HOME + "/record"); os.makedirs(HOME + "/.config/eumeter", exist_ok=True)      # (an empty record: without one eumeter is its welcome page, and lends nothing)
open(HOME + "/.config/eumeter/desktop.properties", "w").write(f"folder={HOME}/record\nlaunchEusync=false\n")
DOC = HOME + "/made-up.txt"; open(DOC, "w").write("A made-up page.\n")
ways = (os.environ.get("EUT_WAYS") or "start settled quit again keys asleep lent tab behind guest tray chosen xerror frozen corpse").split()
for app in (os.environ.get("EUT_ONE") or " ".join(APPS)).split():
    if not os.path.isdir(f"{OPT}/{app}"): check(f"{app} is here", False); continue
    for w in ways:
        try: globals()["way_" + w](app)
        except Exception as e: check(f"{app}, {w}: the play itself", False, repr(e))
        clear(*APPS)
cols = sorted({w for v in table.values() for w in v}, key=lambda w: (ways + [w]).index(w) if w in ways else 99)
print("\n" + "app".ljust(13) + "".join(c[:14].ljust(15) for c in cols))
for a, v in table.items(): print(a.ljust(13) + "".join(str(v.get(c, "")).ljust(15) for c in cols))
print(f"{bad} WRONG" if bad else "all ok"); sys.exit(bool(bad))
