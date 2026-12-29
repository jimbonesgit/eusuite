"""eureferences' REAL window on an invisible desktop of its own, with a real pointer and real keys, against a MADE-UP
Zotero of five thousand works (never anybody's own): run by window_play.sh inside eufiles' private desktop, whose home
is empty and in memory and which has no network.

What it walks (walk(): each step takes a picture into the folder given, and says ok or WRONG by what the program
wrote to its own files, what the stand-in xdg-open was asked, or what the other window was given):
  the first page finds the made-up Zotero's folder; "Read my Zotero library" brings it in; the collections nest;
  a press selects, Enter and a double click open the PDF; the arrows move the list after a button was pressed;
  a search in a folder; a work dragged into a GTK window is its entry in the list; works dragged onto a folder are in
  it, and still after "Read again"; several at once; a folder into a folder; the right button's menu; a work's file
  dragged out is the file; from GNOME's Files a PDF onto a work, a PDF between two works, a .bib onto the window;
  nothing was made in Zotero's folder.

A file steps.txt in the pictures' folder: its steps are done (one Python expression a line), each with a picture.
A folder hand/ in it: the window is then driven by hand, step by step (see hand()).
play.json in it: {"walk": false} leaves the walk out, "works": N sizes the made-up Zotero, "library": "<folder in it>" is
a made-up library put into the home before the window opens, "java": "-D…" is given to the program's Java.
"""
import glob, json, os, shutil, subprocess, sys, time
REPO = os.path.abspath(os.path.dirname(os.path.abspath(__file__)) + "/../..")
sys.path.insert(0, REPO + "/eumail/desktop/tests"); sys.dont_write_bytecode = True
import drop_desktop as T

HOME, OUT, APP = os.environ["HOME"], "/tmp/out", "/tmp/eufiles"
assert not os.path.exists(HOME + "/Zotero") and not os.path.exists(HOME + "/.zotero"), "this home must be the empty one"
JAVA = APP + "/lib/runtime/bin/java"
if not os.path.exists(JAVA): JAVA = next(iter(sorted(glob.glob("/opt/euruntime/*/runtime/bin/java"))[-1:]), "/usr/bin/java")
# (the private desktop is given nothing of the environment: what a run wants differently it writes into the pictures' folder)
try: ASKED = json.load(open(OUT + "/play.json"))
except (OSError, ValueError): ASKED = {}
WORKS = int(ASKED.get("works", 5000))
bad = []


def say(ok, what, more=""):
    print(("ok    " if ok else "WRONG ") + what + ("   " + more if more else ""), flush=True)
    if not ok: bad.append(what); T.shot("wrong-%d" % len(bad))
    return ok


def key(name, ctrl=False, shift=False):
    """A key pressed and let go, by Clutter's name for it (Return, Down, Delete, f…)."""
    mods = [m for m, on in (("Control_L", ctrl), ("Shift_L", shift)) if on]
    js = "".join("k.notify_keyval(t, C.KEY_%s, C.KeyState.PRESSED);" % m for m in mods)
    js += "k.notify_keyval(t, C.KEY_%s, C.KeyState.PRESSED); k.notify_keyval(t, C.KEY_%s, C.KeyState.RELEASED);" % (name, name)
    js += "".join("k.notify_keyval(t, C.KEY_%s, C.KeyState.RELEASED);" % m for m in reversed(mods))
    T.shell("{ const C = imports.gi.Clutter; global._euk ??= C.get_default_backend().get_default_seat().create_virtual_device(C.InputDeviceType.KEYBOARD_DEVICE); const k = global._euk, t = global.get_current_time() * 1000; %s 1 }" % js)
    time.sleep(.25)


def typed(text):
    for ch in text: key("space" if ch == " " else ch)


def double(x, y):
    T.move(x, y); time.sleep(.2)
    for _ in range(2): T.button(True); time.sleep(.05); T.button(False); time.sleep(.09)
    time.sleep(.6)


def wheel(x, y, notches):
    T.move(x, y); time.sleep(.1)
    for _ in range(abs(notches)):
        T.hand("v.notify_scroll_continuous(t, 0, %d, C.ScrollSource.WHEEL, C.ScrollFinishFlags.NONE)" % (10 if notches > 0 else -10)); time.sleep(.03)
    time.sleep(.4)


def shot(name): time.sleep(.5); T.shot(name)


def made_up():
    """The made-up Zotero, built here in the empty home by the tests' own builder; and stand-ins for the programs a file is opened with."""
    cp = ":".join(sorted(glob.glob(APP + "/lib/app/*.jar")) + [REPO + "/eureferences-core/build/classes/kotlin/test"])
    r = subprocess.run([JAVA, "-cp", cp, "com.eumeter.eureferences.MadeUpZotero", HOME, str(WORKS)], capture_output=True, text=True)
    print(r.stdout.strip() or r.stderr.strip()[-600:], flush=True)
    os.makedirs(HOME + "/bin", exist_ok=True)
    for name in ("xdg-open",):
        p = HOME + "/bin/" + name
        open(p, "w").write("#!/bin/sh\necho \"$@\" >> /tmp/out/opened.txt\n"); os.chmod(p, 0o755)
    os.makedirs(HOME + "/Papers", exist_ok=True)
    return os.path.exists(HOME + "/Zotero/zotero.sqlite")


def start_app():
    env = dict(PATH=HOME + "/bin:" + os.environ["PATH"], JAVA_TOOL_OPTIONS=ASKED.get("java", ""))
    T.start("eureferences", APP + "/bin/eureferences", **env)
    return T.until(lambda: T.window("eureferences"), 60)


def opened():
    try: return open(OUT + "/opened.txt").read().split("\n")
    except OSError: return []


def gtk():
    try: return json.load(open(OUT + "/gtk.json"))
    except (OSError, ValueError): return {}


def hand():
    """By hand: each file <n>.py put into the pictures' folder's hand/ is run as it appears (1, 2, 3…), what it printed is
    written beside it as <n>.out and the screen as <n>.png. A file "stop", or four minutes with nothing new, ends it."""
    import contextlib, io, traceback
    n = 1; idle = time.time()
    while not os.path.exists(OUT + "/hand/stop") and time.time() - idle < 240:
        f = OUT + "/hand/%d.py" % n
        if not os.path.exists(f): time.sleep(.3); continue
        time.sleep(.2); buf = io.StringIO()
        with contextlib.redirect_stdout(buf):
            try: exec(open(f).read(), globals())
            except Exception: traceback.print_exc(file=buf)
        time.sleep(.6); T.shot("hand/%d" % n)
        open(OUT + "/hand/%d.out" % n, "w").write(buf.getvalue() or "done\n"); n += 1; idle = time.time()


DATA = HOME + "/.local/share/eureferences"


def lib():
    """What the program has written: how many works, how many times a work is in a folder, how many files are linked, each folder's parent."""
    try: works = len(json.load(open(DATA + "/library.json"))); a = json.load(open(DATA + "/arrangement.json"))
    except (OSError, ValueError): return dict(works=0, filed=0, files=0, parents={})
    n = dict(filed=0, files=0)
    def go(x):
        if isinstance(x, dict):
            for k, v in x.items():
                if k == "folders" and isinstance(v, list) and all(isinstance(i, str) for i in v): n["filed"] += len(v)
                elif k == "files" and isinstance(v, list): n["files"] += len(v)
                else: go(v)
        elif isinstance(x, list):
            for i in x: go(i)
    go({k: v for k, v in a.items() if k != "folders"})
    return dict(works=works, filed=n["filed"], files=n["files"], parents={f.get("name"): f.get("in", "") for f in a.get("folders", [])})


def read_here():
    """How many files have been read in the reader here: it keeps the page each was left at, written when the reader is left."""
    try: return sum(1 for k in json.load(open(DATA + "/settings.json")) if k.startswith("read.") and k != "read.colour")
    except (OSError, ValueError): return 0


def right(x, y):
    T.move(x, y); time.sleep(.2); T.hand("v.notify_button(t, 3, C.ButtonState.PRESSED)"); time.sleep(.08); T.hand("v.notify_button(t, 3, C.ButtonState.RELEASED)"); time.sleep(.7)


def walk():
    """The whole walk, each step checked by what the program wrote, what the stand-in xdg-open was asked, or what the
    other window was given; the places are those of the made-up Zotero of 5,000 in a window put at 0,40 1200x940
    (measured 2026-12-24: the list's lines stand at 260 + 26 n, the folders start closed from "archive" at 427, 32 apart)."""
    import shutil
    # the first page: Zotero's folder found; the press reads it (a notice of the desktop may take the first press)
    T.click(600, 531); T.until(lambda: lib()["works"] > 0, 12) or (T.click(600, 531), T.until(lambda: lib()["works"] > 0, 25))
    time.sleep(2); a = lib(); shot("02-read")
    say(a["works"] == WORKS + 10, "“Read my Zotero library” on the first page brings the works in", "%d works" % a["works"])
    say(len(a["parents"]) >= 300 and sum(1 for v in a["parents"].values() if v) > 100, "the collections are folders, nested", "%d folders, %d inside another" % (len(a["parents"]), sum(1 for v in a["parents"].values() if v)))
    say(a["files"] >= 3000, "the works' files are listed on them", "%d files" % a["files"])
    shot("02b-brought"); T.click(20, 101); time.sleep(2.5); shot("03-library")      # the arrow back, to the library
    # a press selects; Enter and a double click open the PDF in the reader here (Jim, 2026-12-25), and nothing outside; Escape is the list again
    key("Shift_L")      # (the first key of a keyboard just made is lost by the desktop: one that means nothing goes first)
    T.move(450, 364); time.sleep(.2); T.button(True); time.sleep(.15); T.shot("04-pressed"); T.button(False); time.sleep(.6)
    key("Return"); time.sleep(6); shot("04b-enter-reader"); key("Escape"); time.sleep(1.2); o = [x for x in opened() if x]
    say(read_here() == 1 and not o, "Enter opens the work's PDF in the reader here, and nothing outside", "%d read here, outside: %s" % (read_here(), o))
    double(450, 390); time.sleep(3); shot("04c-double-reader"); key("Escape"); time.sleep(1.2); o = [x for x in opened() if x]
    say(read_here() == 2 and not o, "a double click opens another work's PDF in the reader here", "%d read here, outside: %s" % (read_here(), o))
    # "Open outside", beside "Open the PDF": the open work's file is asked of the person's own program (here the stand-in)
    T.click(1015, 301); time.sleep(1); o1 = [x for x in opened() if x]
    say(len(o1) == 1 and "/Zotero/storage/" in o1[0] and o1[0].endswith(".pdf"), "“Open outside” opens the open work's file with the person's own program, from Zotero's storage", str(o1))
    # a button of the open work pressed, then the arrows: the list still moves (Enter then opens the next work's file, here)
    key("Down"); key("Down"); time.sleep(.4); shot("05-arrows-after-button"); key("Return"); time.sleep(3); key("Escape"); time.sleep(1.2)
    say(read_here() == 3, "the arrows move the list after a button of the open work was pressed", "%d read here" % read_here())
    key("End"); time.sleep(.6); shot("06-end"); key("Home"); time.sleep(.5)
    wheel(500, 500, 12); shot("07-wheel"); wheel(500, 500, -12)
    # a folder, and a search in it that finds nothing: the whole library is offered
    T.click(115, 523); time.sleep(.8); shot("08-folder")
    T.click(450, 260); time.sleep(.3); key("f", ctrl=True); time.sleep(.3); typed("zzqx"); time.sleep(.8); shot("09-nothing-anywhere")
    key("a", ctrl=True); typed("tidal memory"); time.sleep(1); shot("10-search-in-folder")
    T.click(600, 160); time.sleep(.3); key("a", ctrl=True); key("BackSpace"); time.sleep(.3); T.click(75, 101); time.sleep(.8)
    # out of the window: a work into another program is its entry in the list
    T.start("gtkdrop", "python3", REPO + "/eufiles-desktop/tests/drop_window.py", OUT + "/gtk.json")
    say(bool(T.until(lambda: T.window("dropwindow"), 20)), "another program's window stands beside it")
    time.sleep(1.5); T.put("dropwindow", 1200, 40, 400, 900); time.sleep(1)
    T.drag((450, 260), (1400, 400)); time.sleep(1.5); T.drag((450, 286), (1400, 420), pic="11-work-out"); time.sleep(1.5)
    d = (gtk().get("drops") or [{}])[-1]; text = d.get("text") or ""
    # (a work with a PDF is its PDF to a program that takes files, with its entry offered beside it: attach_out.py)
    say(any(u.endswith(".pdf") for u in d.get("uris") or []) or len(text) > 40 and "(" in text and "Journal of Currents" in text, "a work dragged into another program arrives as its PDF, or as its entry in the list", repr(d.get("uris") or text[:160]))
    say(any(t.startswith("text/html") for t in d.get("types", [])), "and with its italics (text/html offered)")
    # onto a folder: in it too, and still after Zotero is read again
    b = lib(); T.drag((450, 338), (115, 587), pic="12-onto-folder"); time.sleep(1.2); a = lib()
    say(a["filed"] == b["filed"] + 1, "a work dragged onto a folder is in it too", "%d -> %d" % (b["filed"], a["filed"]))
    T.click(181, 911); time.sleep(6); shot("13-read-again"); c = lib()
    say(c["filed"] == a["filed"] and c["works"] == a["works"], "“Read again” keeps that and adds nothing", "%d works, filed %d" % (c["works"], c["filed"]))
    # several at once
    T.click(450, 364); time.sleep(.3)
    T.shell("{ const C = imports.gi.Clutter; const k = global._euk, t = global.get_current_time() * 1000; k.notify_keyval(t, C.KEY_Shift_L, C.KeyState.PRESSED); 1 }"); T.click(450, 442)
    T.shell("{ const C = imports.gi.Clutter; const k = global._euk, t = global.get_current_time() * 1000; k.notify_keyval(t, C.KEY_Shift_L, C.KeyState.RELEASED); 1 }"); time.sleep(.4)
    b = lib(); T.drag((450, 416), (115, 619), pic="14-several-held"); time.sleep(1.2); a = lib(); shot("15-several-done")
    say(1 <= a["filed"] - b["filed"] <= 4, "four selected works dragged onto a folder together", "%d -> %d" % (b["filed"], a["filed"]))
    T.click(258, 101); time.sleep(.4)      # the selection's x
    # a folder into another
    b = lib(); T.drag((115, 843), (115, 427)); time.sleep(1.2); a = lib(); shot("16-nested")
    moved = [k for k in a["parents"] if a["parents"][k] != b["parents"].get(k)]
    say(len(moved) == 1, "a folder dragged onto another is inside it", str(moved))
    # the right button: the menu, with the file first
    right(450, 494); T.shot("17-menu"); key("Escape"); time.sleep(.5); T.shot("17b-menu-closed")
    # a work's file, out
    T.click(450, 364); time.sleep(.6); n = len(gtk().get("drops") or [])
    for y in (675, 643, 707, 739):      # (the file's line stands lower the more folders the work is in)
        T.drag((930, y), (1400, 500)); time.sleep(1.5); d = (gtk().get("drops") or [{}])[-1]
        if len(gtk().get("drops") or []) > n and d.get("uris"): break
    say(len(gtk().get("drops") or []) > n and any(u.startswith("file://") and u.endswith(".pdf") for u in d.get("uris") or []), "a work's file dragged out is the file", str(d.get("uris")))
    # in from a file manager: onto a work, between two, a library file
    subprocess.run(["pkill", "-f", "drop_window.py"])
    shutil.copy(sorted(glob.glob(HOME + "/Zotero/storage/*/*.pdf"))[5], HOME + "/Papers/haddad_2024_salt.pdf")
    open(HOME + "/Papers/more.bib", "w").write("@article{d, author = {Moreau, Ines}, title = {Walking a river in eleven maps}, journal = {Cartographic Essays}, year = {2016}}")
    T.start("nautilus", "nautilus", "--new-window", HOME + "/Papers")
    if say(bool(T.until(lambda: T.window("nautilus"), 30)), "GNOME's Files stands beside it"):
        time.sleep(2); T.put("nautilus", 1200, 40, 400, 900); time.sleep(2)
        b = lib(); T.drag((1306, 160), (500, 286), pic="18-pdf-onto-work"); time.sleep(1.5); a = lib(); shot("19-linked")
        say(a["files"] == b["files"] + 1 and a["works"] == b["works"], "a PDF dropped on a work is linked to it", "files %d -> %d" % (b["files"], a["files"]))
        say(os.path.exists(HOME + "/Papers/haddad_2024_salt.pdf"), "and stays where it was")
        b = a; T.drag((1306, 160), (500, 403), pic="20-pdf-between"); time.sleep(3); a = lib(); shot("21-new-work")
        say(a["works"] == b["works"] + 1, "a PDF dropped between two works is a new work", "%d -> %d" % (b["works"], a["works"]))
        b = a; T.drag((1491, 160), (115, 339)); time.sleep(3); a = lib(); shot("22-bib")
        say(a["works"] == b["works"] + 1, "a .bib file dropped on the window is brought in", "%d -> %d" % (b["works"], a["works"]))
        subprocess.run(["pkill", "-f", "nautilus"])
    z = sorted(os.listdir(HOME + "/Zotero"))
    say(not any(n for n in z if n not in ("zotero.sqlite", "storage", "zotero.sqlite-journal", "zotero.sqlite-wal", "zotero.sqlite.bak")), "nothing was made in Zotero's folder", str(z))


def main():
    T.shell("Main.overview.hide(); imports.gi.Gio.Settings.new('org.gnome.desktop.interface').set_boolean('enable-hot-corners', false); 1")
    if not say(made_up(), "a made-up Zotero of %d works stands in the empty home" % WORKS): return 1
    # a library made beforehand (made up, by SpeedTest with EUREFERENCES_SPEED set) stands in the home before the window opens
    if ASKED.get("library"): shutil.copytree(OUT + "/" + ASKED["library"], DATA)
    t = time.time()
    if not say(bool(start_app()), "the window opens", "%.1f s" % (time.time() - t)): return 1
    time.sleep(2); T.put("eureferences", 0, 40, 1200, 940); time.sleep(1.5); shot("01-first")
    print("window:", T.window("eureferences"), flush=True)
    steps = OUT + "/steps.txt"
    if os.path.exists(steps):
        for n, line in enumerate(l for l in open(steps).read().split("\n") if l.strip() and not l.startswith("#")):
            print(">", line, flush=True)
            try: r = eval(line, globals())
            except Exception as e: r = "FAILED %r" % e
            if r is not None: print("  ", r, flush=True)
            if not line.startswith(("shot(", "time.")): shot("s%02d" % (n + 1))
    elif ASKED.get("walk", True): walk()
    if os.path.isdir(OUT + "/hand"): hand()
    subprocess.run(["pkill", "-f", "drop_window.py"]); subprocess.run(["pkill", "-f", APP + "/bin/eureferences"])      # (by its whole path: this script has the word in its own); time.sleep(1.5)
    for f in ("last-drags.txt",):
        p = HOME + "/.local/share/eureferences/" + f
        if os.path.exists(p): print(f + ":\n" + open(p).read(), flush=True)
    print(f"{len(bad)} WRONG" if bad else "all ok")
    return 1 if bad else 0


if __name__ == "__main__": sys.exit(main())
