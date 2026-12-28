"""Run inside the test's private desktop (never a real session):
    DROP_PY=eufiles-desktop/tests/clipboard.py EUFILES=<folder with bin/eufiles> eufiles-desktop/tests/drag_out_test.sh <out>
A file copied in eufiles is read from the desktop's clipboard by a Wayland program and by an X11 one, pasted as words
into GNOME's text editor and as a file into GNOME's Files; files copied and cut in GNOME's Files are pasted in eufiles;
a file cut in eufiles is moved by GNOME's Files (Jim, 2026-12-28)."""
import os, sys, time, json, subprocess
REPO = os.path.abspath(os.path.dirname(os.path.abspath(__file__)) + "/../..")
sys.path.insert(0, REPO + "/eumail/desktop/tests"); sys.dont_write_bytecode = True
import drop_desktop as T

HOME, OUT, HERE = os.environ["HOME"], "/tmp/out", os.path.dirname(os.path.abspath(__file__))
bad = []
ROW = (700, 341)   # the file's row, beside its name (a press there picks it)


def say(ok, what, more=""):
    print(("ok    " if ok else "WRONG ") + what + ("   " + more if more else ""), flush=True)
    if not ok: bad.append(what); T.shot("wrong-%d" % len(bad))
    return ok


def key(name, ctrl=False, shift=False):
    mods = [m for m, on in (("Control_L", ctrl), ("Shift_L", shift)) if on]
    js = "".join("k.notify_keyval(t, C.KEY_%s, C.KeyState.PRESSED);" % m for m in mods)
    js += "k.notify_keyval(t, C.KEY_%s, C.KeyState.PRESSED); k.notify_keyval(t, C.KEY_%s, C.KeyState.RELEASED);" % (name, name)
    js += "".join("k.notify_keyval(t, C.KEY_%s, C.KeyState.RELEASED);" % m for m in reversed(mods))
    T.shell("{ const C = imports.gi.Clutter; global._euk ??= C.get_default_backend().get_default_seat().create_virtual_device(C.InputDeviceType.KEYBOARD_DEVICE); const k = global._euk, t = global.get_current_time() * 1000; %s 1 }" % js)
    time.sleep(.4)


def front(cls): T.shell("{ const a = global.get_window_actors().find(a => (a.meta_window.get_wm_class() || '').toLowerCase().includes('%s') && a.meta_window.get_window_type() === 0); a.meta_window.activate(global.get_current_time()); 1 }" % cls); time.sleep(1.2)


def reader(name, **env):
    """What a program of that kind finds on the clipboard."""
    out = f"{OUT}/{name}.json"
    if os.path.exists(out): os.remove(out)
    p = T.start(name, "python3", HERE + "/clip_window.py", out, **env)
    T.until(lambda: os.path.exists(out), 20); time.sleep(.5)
    try: got = json.load(open(out))
    except (OSError, ValueError): got = {}
    p.terminate(); time.sleep(1)
    return got


def eufiles(): front("eufiles")


def pick(y=341):
    """The row at [y] picked by a press beside its name, and SEEN picked (its tick filled) before anything goes on."""
    from PIL import Image
    for n in range(1, 5):
        T.click(700, y); time.sleep(1.2); T.shot("pick")
        im = Image.open(OUT + "/pick.png").convert("RGB")
        if sum(1 for x in range(238, 262) for yy in range(y - 12, y + 12) if (lambda r, g, b: r > 180 and 100 < g < 190 and b < 90)(*im.getpixel((x, yy)))) > 40:
            if n > 1: print(f"(picked at press {n})", flush=True)
            return True
        key("Escape")
    print("WRONG the row was never picked", flush=True); bad.append("pick"); return False


def main():
    T.shell("Main.overview.hide(); imports.gi.Gio.Settings.new('org.gnome.desktop.interface').set_boolean('enable-hot-corners', false); 1")
    for d in ("Files/A folder", "Other", "Other2", "Taken"): os.makedirs(f"{HOME}/{d}")
    open(HOME + "/Files/Report one.txt", "w").write("one\n" * 20)
    open(HOME + "/Other/From outside.txt", "w").write("x"); open(HOME + "/Other2/Cut outside.txt", "w").write("y")
    path = HOME + "/Files/Report one.txt"; uri = "file://" + HOME + "/Files/Report%20one.txt"
    T.start("eufiles", "/tmp/eufiles/bin/eufiles", HOME + "/Files"); T.until(lambda: T.window("eufiles"), 40); time.sleep(6)
    T.put("eufiles", 0, 40, 900, 900); time.sleep(2)

    # ── COPY IN EUFILES ──
    key("Shift_L"); time.sleep(1)   # (the test keyboard's first key goes nowhere)
    pick(); T.shot("1-picked"); key("c", ctrl=True); time.sleep(1); T.shot("2-copied")
    for name, env, backend in (("wayland-reader", {}, "WaylandDisplay"), ("x11-reader", {"GDK_BACKEND": "x11"}, "X11Display")):
        g = reader(name, **env); d = g.get("data", {})
        words = d.get("text/plain;charset=utf-8") or d.get("UTF8_STRING")
        say(g.get("backend", "").endswith(backend) and words == path and uri in (d.get("text/uri-list") or "") and d.get("x-special/gnome-copied-files") == "copy\n" + uri,
            f"copied in eufiles, read by {name}: the location as words, the file as text/uri-list and GNOME's copied-files", json.dumps(g))
    T.start("editor", "gnome-text-editor", "--new-window"); T.until(lambda: T.window("text-editor") or T.window("texteditor"), 30); time.sleep(3)
    key("v", ctrl=True); time.sleep(1.5); T.shot("3-pasted-in-the-text-editor"); key("s", ctrl=True); time.sleep(2); T.shot("3b-editor-save")
    subprocess.run(["pkill", "-f", "gnome-text-editor"]); time.sleep(1)
    T.start("nautilus", "nautilus", "--new-window", HOME + "/Taken"); T.until(lambda: T.window("nautilus"), 30); time.sleep(3)
    T.put("nautilus", 900, 40, 690, 900); key("v", ctrl=True); time.sleep(2.5); T.shot("4-pasted-in-files")
    say(os.listdir(HOME + "/Taken") == ["Report one.txt"] and os.path.exists(path), "pasted into GNOME's Files: the file is copied there", str(os.listdir(HOME + "/Taken")))
    subprocess.run(["pkill", "nautilus"]); time.sleep(1.5)

    # ── COPIED AND CUT IN GNOME'S FILES, PASTED IN EUFILES ──
    for folder, name, cut in (("Other", "From outside.txt", False), ("Other2", "Cut outside.txt", True)):
        T.start("nautilus", "nautilus", "--new-window", f"{HOME}/{folder}"); T.until(lambda: T.window("nautilus"), 30); time.sleep(3)
        T.put("nautilus", 900, 40, 690, 900); T.click(1300, 600); key("a", ctrl=True); key("x" if cut else "c", ctrl=True); time.sleep(1)
        eufiles(); time.sleep(1.5); T.shot("5-waits-in-eufiles-" + folder); key("v", ctrl=True); time.sleep(3); T.shot("6-pasted-in-eufiles-" + folder)
        there = os.path.exists(f"{HOME}/Files/{name}"); left = os.path.exists(f"{HOME}/{folder}/{name}")
        say(there and left != cut, ("cut" if cut else "copied") + " in GNOME's Files, pasted in eufiles: " + ("moved here" if cut else "copied here"), f"here {there}, still there {left}")
        subprocess.run(["pkill", "nautilus"]); time.sleep(1.5)

    # ── CUT IN EUFILES, PASTED IN GNOME'S FILES ──
    eufiles(); key("Escape"); pick(); T.shot("7-picked-to-cut"); key("x", ctrl=True); time.sleep(1)
    g = reader("wayland-reader-cut")
    T.start("nautilus", "nautilus", "--new-window", HOME + "/Other2"); T.until(lambda: T.window("nautilus"), 30); time.sleep(3)
    T.put("nautilus", 900, 40, 690, 900); key("v", ctrl=True); time.sleep(2.5); T.shot("8-cut-pasted-in-files")
    moved = os.listdir(HOME + "/Other2")
    say((g.get("data", {}).get("x-special/gnome-copied-files") or "").startswith("cut\n") and len(moved) == 1 and not os.path.exists(f"{HOME}/Files/{moved[0]}"),
        "cut in eufiles, pasted in GNOME's Files: moved there", f"Other2 holds {moved}; Files holds {os.listdir(HOME + '/Files')}; {json.dumps(g)}")
    subprocess.run(["pkill", "nautilus"]); subprocess.run(["pkill", "-f", "/tmp/eufiles/"])
    print(f"{len(bad)} WRONG" if bad else "all ok")
    return 1 if bad else 0


if __name__ == "__main__": sys.exit(main())
