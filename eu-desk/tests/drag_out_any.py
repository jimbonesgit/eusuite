"""Run by drag_out_any_test.sh inside eufiles' private desktop: a plain window that drags out through eu-desk DragOut
alone (DragOutProbe) drags a file, twice, and then words into a GTK 4 window, a Wayland program of its own."""
import glob, json, os, subprocess, sys, time
REPO = os.path.abspath(os.path.dirname(os.path.abspath(__file__)) + "/../..")
sys.path.insert(0, REPO + "/eumail/desktop/tests"); sys.dont_write_bytecode = True
import drop_desktop as T

HOME, OUT = os.environ["HOME"], "/tmp/out"
FILE, WORDS = (200, 500), (700, 500)   # the probe's left half (a file) and right half (words)


def main():
    T.shell("Main.overview.hide(); imports.gi.Gio.Settings.new('org.gnome.desktop.interface').set_boolean('enable-hot-corners', false); 1")
    os.makedirs(HOME + "/Files"); f = HOME + "/Files/Made up picture.png"; open(f, "wb").write(b"\x89PNG\r\n\x1a\n" + b"made up" * 9)
    # (a packaged program's own Java has no `java` command: the family's shared one where it is installed, else the computer's)
    java = next(iter(sorted(glob.glob("/opt/euruntime/*/runtime/bin/java"))[-1:]), "/usr/bin/java")
    if not os.path.exists(java): print("WRONG no Java to start the probe with (the family's shared one or /usr/bin/java)"); return 1
    print("(the probe runs on " + java + ")", flush=True)
    cp = ":".join(sorted(glob.glob("/tmp/eufiles/lib/app/*.jar")) + [REPO + "/eu-desk/build/classes/kotlin/test"])
    T.start("probe", java, "-cp", cp, "--add-opens", "java.desktop/sun.awt.X11=ALL-UNNAMED", "com.eumeter.desk.DragOutProbeKt", f)
    if not T.until(lambda: T.window("dragoutprobe"), 40): print("WRONG the probe's window never opened"); T.shot("no-probe"); return 1
    gj = OUT + "/gtk.json"
    T.start("gtkdrop", "python3", REPO + "/eufiles-desktop/tests/drop_window.py", gj)
    if not T.until(lambda: T.window("dropwindow"), 20): print("WRONG the GTK window never opened"); return 1
    time.sleep(2); T.put("dragoutprobe", 0, 40, 900, 900); T.put("dropwindow", 900, 40, 690, 900); time.sleep(2); T.shot("probe")
    def gtk():
        try: return json.load(open(gj))
        except (OSError, ValueError): return {}
    # the test desktop's own first drag goes nowhere whoever starts it (its X server is started on demand): not counted
    T.drag(FILE, (1240, 460)); time.sleep(1.5); n = len(gtk().get("drops") or [])
    print(f"(warm-up drag, not counted: the GTK window had {n} drop)", flush=True)
    bad = []
    def check(what, frm, to, ok_of):
        nonlocal n
        T.drag(frm, to); time.sleep(1.5)
        g = gtk(); drops = g.get("drops") or []; d = drops[-1] if len(drops) == n + 1 else {}
        n = len(drops)
        ok = ok_of(d) and not d.get("error") and g.get("backend") == "GdkWaylandDisplay"
        print(("ok    " if ok else "WRONG ") + what + f"   it was offered {d.get('types')} ({d.get('offered')}) and got {d.get('uris') or d.get('text')}" + ("" if ok else f"   {g}"), flush=True)
        if not ok: bad.append(what); T.shot("wrong-%d" % len(bad))
    uri = "file://" + HOME + "/Files/Made%20up%20picture.png"
    is_file = lambda d: d.get("uris") == [uri] and d.get("raw_crlf") and "text/uri-list" in d.get("types", []) and "copy" in d.get("offered", []) and not any(t.startswith("text/plain") for t in d.get("types", []))
    check("a file out of a plain family window into a Wayland program (GTK 4)", FILE, (1240, 500), is_file)
    check("the same again", FILE, (1240, 540), is_file)
    check("words out of it", WORDS, (1240, 580), lambda d: d.get("text") == "Made up, A. (2026). A title of no book." and "text/html" in d.get("types", []) and "text/uri-list" not in d.get("types", []))
    subprocess.run(["pkill", "-f", "drop_window.py"]); subprocess.run(["pkill", "-f", "DragOutProbeKt"]); time.sleep(1.5)
    notes = HOME + "/.local/share/euprobe/last-drags.txt"; said = open(notes).read() if os.path.exists(notes) else ""
    ok = "out: 1 thing: 1 png" in said and "out: text" in said and said.count("taken (copy)") >= 3 and "picture" not in said and "title" not in said
    print(("ok    " if ok else "WRONG ") + "each drag is noted in the app's own last-drags.txt, by its kinds only" + ("" if ok else f"   {said!r}"), flush=True)
    if not ok: bad.append("notes")
    if os.environ.get("EU_SCALE", "1") != "1":
        print(("(on this dense screen " + ("the screen's stand-in had to be put right: without DragOut these drops find nothing)" if "put right" in said else "the stand-in was right by itself: this mutter no longer has the fault)")), flush=True)
    print(said, flush=True)
    print(f"{len(bad)} WRONG" if bad else "all ok")
    return 1 if bad else 0


if __name__ == "__main__": sys.exit(main())
