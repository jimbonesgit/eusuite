"""Run by drag_out_test.sh inside its private desktop: a file dragged out of eufiles onto a web page that takes files
(as WhatsApp's does), and the same file from GNOME's Files to compare. What the page saw is written in its title."""
import os, sys, time, json, subprocess
REPO = os.path.abspath(os.path.dirname(os.path.abspath(__file__)) + "/../..")
sys.path.insert(0, REPO + "/eumail/desktop/tests"); sys.dont_write_bytecode = True
import drop_desktop as T

HOME, OUT = os.environ["HOME"], "/tmp/out"
HERE = os.path.dirname(os.path.abspath(__file__))
PAGE = b"""<!doctype html><meta charset=utf-8><title>page ready</title>
<body style="margin:0;height:100vh;background:#223;color:#eee;font:20px sans-serif">drop here
<script>
let n = 0;
const say = (w, e) => { const d = e.dataTransfer; if (w === "DROP") n++; document.title = w + (w === "DROP" ? "#" + n : "") + " types=" + JSON.stringify([...d.types]) + " files=" + JSON.stringify([...d.files].map(f => f.name + ":" + f.size)); };
document.addEventListener("dragenter", e => { e.preventDefault(); say("ENTER", e); });
document.addEventListener("dragover", e => { e.preventDefault(); });
document.addEventListener("drop", e => { e.preventDefault(); say("DROP", e); });
</script>"""


def serve():
    import http.server, threading
    class H(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            self.send_response(200); self.send_header("Content-Type", "text/html; charset=utf-8"); self.end_headers(); self.wfile.write(PAGE)
        def log_message(self, *a): pass
    srv = http.server.ThreadingHTTPServer(("127.0.0.1", 8123), H); threading.Thread(target=srv.serve_forever, daemon=True).start()


def lay_eubrowser():
    """eubrowser put on in here, as eumail's test does it, with whatever else of the repo its installer reads today."""
    import re
    app = HOME + "/.local/share/eubrowser"; os.makedirs(app)
    subprocess.run(["cp", "-a", "--no-preserve=links", "/tmp/engine-fx", app + "/firefox"], check=True)
    for d in ("updated", "updates"): subprocess.run(["rm", "-rf", f"{app}/firefox/{d}"])
    os.makedirs("/tmp/repo")
    subprocess.run(f"cp -r {REPO}/eubrowser {REPO}/scripts {REPO}/eu-look /tmp/repo/; mkdir -p /tmp/repo/eumaps; cp -r {REPO}/eumaps/art /tmp/repo/eumaps/", shell=True, check=True)
    for rel in sorted(set(re.findall(r"\.\./\.\./([\w./@-]+)", open(REPO + "/eubrowser/desktop/install.sh").read()))):
        if os.path.isfile(f"{REPO}/{rel}") and not os.path.exists(f"/tmp/repo/{rel}"):
            os.makedirs(os.path.dirname(f"/tmp/repo/{rel}"), exist_ok=True); subprocess.run(["cp", f"{REPO}/{rel}", f"/tmp/repo/{rel}"], check=True)
    subprocess.run(["/tmp/repo/eubrowser/desktop/install.sh"], check=True, stdout=subprocess.DEVNULL)


def title():
    w = T.window("eubrowser"); return (w or {}).get("title", "")


def main():
    T.shell("Main.overview.hide(); imports.gi.Gio.Settings.new('org.gnome.desktop.interface').set_boolean('enable-hot-corners', false); 1")
    os.makedirs(HOME + "/Files/A folder"); open(HOME + "/Files/Report one.txt", "w").write("one\n" * 20)
    # Recent is GTK's list (what eufiles reads for Home's strip); the Trash holds a file of the same name and size
    os.makedirs(HOME + "/.local/share/Trash/files"); os.makedirs(HOME + "/.local/share/Trash/info")
    open(HOME + "/.local/share/Trash/files/Report one.txt", "w").write("one\n" * 20)
    open(HOME + "/.local/share/Trash/info/Report one.txt.trashinfo", "w").write("[Trash Info]\nPath=" + HOME + "/Old/Report%20one.txt\nDeletionDate=2026-12-18T10:00:00\n")
    open(HOME + "/.local/share/recently-used.xbel", "w").write('<?xml version="1.0" encoding="UTF-8"?>\n<xbel version="1.0" xmlns:bookmark="http://www.freedesktop.org/standards/desktop-bookmarks" xmlns:mime="http://www.freedesktop.org/standards/shared-mime-info">\n'
        '<bookmark href="file://' + HOME + '/Files/Report%20one.txt" added="2026-12-18T10:00:00Z" modified="2026-12-18T10:00:00Z" visited="2026-12-18T10:00:00Z"></bookmark>\n</xbel>\n')
    serve(); lay_eubrowser()
    prof = HOME + "/.local/share/eubrowser/profile"; os.makedirs(prof, exist_ok=True)
    open(prof + "/user.js", "w").write('user_pref("browser.shell.checkDefaultBrowser",false);user_pref("network.proxy.type",0);user_pref("network.manage-offline-status",false);\n')
    T.start("eubrowser", HOME + "/.local/bin/eubrowser", "http://127.0.0.1:8123/")
    if not T.until(lambda: "page ready" in title(), 60): print("eubrowser's page never came up:", title()); T.shot("no-page"); return 1
    bad = []
    drops = [0]
    if os.environ.get("DROP_HAND"): return hand(bad)
    def check(what, go):
        go(); time.sleep(1.5)
        t = title(); ok = t.startswith("DROP#%d " % (drops[0] + 1)) and "Report one.txt:80" in t
        if ok: drops[0] += 1
        elif t.startswith("DROP#"): drops[0] = int(t[5:t.index(" ")])
        print(("ok    " if ok else "WRONG ") + what + "   page saw: " + t, flush=True)
        if not ok: bad.append(what); T.shot("wrong-%d" % len(bad))

    T.start("eufiles", "/tmp/eufiles/bin/eufiles", HOME + "/Files"); T.until(lambda: T.window("eufiles"), 40); time.sleep(6)
    T.put("eufiles", 0, 40, 900, 900); T.put("eubrowser", 900, 40, 690, 900); time.sleep(2); T.shot("eufiles")
    # the test desktop's own first drag goes nowhere whoever starts it (its X server is started on demand, then): one
    # drag to warm it, not counted; fresh starts of eufiles after it are (below, Home)
    T.drag(EU2, (1240, 480)); time.sleep(1.5); t = title(); drops[0] = int(t[5:t.index(" ")]) if t.startswith("DROP#") else 0
    print("(warm-up drag, not counted: " + t + ")", flush=True)
    check("from eufiles onto a web page", lambda: T.drag(EU2, (1240, 500), pic="held-eufiles"))
    check("the same again", lambda: T.drag(EU2, (1240, 520)))
    # A WAYLAND PROGRAM OF ITS OWN (a GTK 4 window, as GNOME's apps are): what it is offered and what it gets. This is
    # the case that failed for Jim on his dense screen (2026-12-21): run with EU_SCALE=2 it is that screen.
    gj = OUT + "/gtk.json"
    T.start("gtkdrop", "python3", HERE + "/drop_window.py", gj)
    if not T.until(lambda: T.window("dropwindow"), 20): print("WRONG the GTK window never opened", flush=True); bad.append("gtk window")
    else:
        # (the browser stands in the same place: it is put down for these, so that this window is what lies under the drop)
        def browser(down): T.shell("{ const a = global.get_window_actors().find(a => (a.meta_window.get_wm_class() || '').toLowerCase().includes('eubrowser') && a.meta_window.get_window_type() === 0); a.meta_window.%s; 1 }" % ("minimize()" if down else "unminimize()"))
        browser(True); time.sleep(1)
        T.put("dropwindow", 900, 40, 690, 900); time.sleep(1.5)
        print("(the GTK window stands at", (T.window("dropwindow") or {}).get("at"), ")", flush=True)
        def gtk():
            try: return json.load(open(gj))
            except (OSError, ValueError): return {}
        for n, what in enumerate(("from eufiles into a Wayland program (GTK 4)", "the same again", "and a third time")):
            T.drag(EU2, (1240, 480 + 30 * n), pic="held-gtk" if n == 0 else None); time.sleep(1.5)
            g = gtk(); d = (g.get("drops") or [{}])[-1] if len(g.get("drops") or []) == n + 1 else {}
            ok = d.get("uris") == ["file://" + HOME + "/Files/Report%20one.txt"] and d.get("raw_crlf") and "text/uri-list" in d.get("types", []) and not d.get("error") and g.get("backend") == "GdkWaylandDisplay"
            print(("ok    " if ok else "WRONG ") + what + f"   it was offered {g.get('enter')} ({g.get('offered')}) and got {d.get('uris')}" + ("" if ok else f"   {g}"), flush=True)
            if not ok: bad.append(what); T.shot("wrong-%d" % len(bad))
        subprocess.run(["pkill", "-f", "drop_window.py"]); time.sleep(1)
        browser(False); time.sleep(1)
    T.put("eubrowser", 900, 40, 690, 900); time.sleep(1.5)
    def slow():
        T.move(*EU2); time.sleep(.4); T.button(True); time.sleep(.3)
        for i in range(1, 30): T.move(EU2[0] + i * 10, EU2[1] + i * 3); time.sleep(.06)
        for i in range(1, 40): T.move(620 + i * 16, 428); time.sleep(.05)
        time.sleep(.8); T.button(False); time.sleep(1)
    check("a slow drag", slow)
    T.click(1240, 700); time.sleep(.5)
    check("eufiles behind the browser when the drag starts", lambda: T.drag(EU2, (1240, 540)))
    check("a quick press-and-go (no pause after the press)", lambda: (T.move(*EU2), time.sleep(.3), T.button(True), [ (T.move(EU2[0] + (1240 - EU2[0]) * i / 12, EU2[1] + (560 - EU2[1]) * i / 12), time.sleep(.03)) for i in range(1, 13)], time.sleep(.6), T.button(False), time.sleep(1)))
    # EVERY FILE SHOWN CAN BE DRAGGED OUT (2026-12-18): from Home's recent strip, and (a copy only) from the Trash
    subprocess.run(["pkill", "-f", "/tmp/eufiles/"]); time.sleep(2)
    T.start("eufiles", "/tmp/eufiles/bin/eufiles"); T.until(lambda: T.window("eufiles"), 40); time.sleep(6)
    T.put("eufiles", 0, 40, 900, 900); time.sleep(2)
    T.click(*HOMEPAGE); time.sleep(3); T.shot("eufiles-home")  # (it opens again where it was left)
    check("from Home's recent strip, the first drag after eufiles started again", lambda: T.drag(RECENT, (1240, 580)))
    T.click(*TRASH); time.sleep(3); T.shot("eufiles-trash")
    check("from the Trash (a copy)", lambda: T.drag((340, 285), (1240, 600)))
    if not os.path.exists(HOME + "/.local/share/Trash/files/Report one.txt"): print("WRONG the Trash's file did not stay there", flush=True); bad.append("trash kept")
    # Chrome too, where it is installed (Jim's case: WhatsApp's page in Chrome); its own profile, no sync, no network
    chrome = "/opt/google/chrome/chrome"
    if os.path.exists(chrome):
        T.start("chrome", chrome, "--user-data-dir=/tmp/chrome-prof", "--no-first-run", "--no-sandbox", "--password-store=basic",
                "--no-default-browser-check", "--disable-sync", "--new-window", "http://127.0.0.1:8123/")
        cw = T.until(lambda: next((w for w in T.windows() if "chrom" in (w["cls"] or "").lower() and w["kind"] == 0), None), 40); time.sleep(4)
        if not cw: print("WRONG Chrome never opened", flush=True); bad.append("chrome")
        else:
            T.shell("{ const a = global.get_window_actors().find(a => (a.meta_window.get_wm_class() || '').toLowerCase().includes('chrom') && a.meta_window.get_window_type() === 0); a.meta_window.unmaximize(); a.meta_window.move_resize_frame(true, 900, 40, 690, 900); a.meta_window.activate(global.get_current_time()); 1 }"); time.sleep(1.5)
            ct = lambda: next((w["title"] for w in T.windows() if "chrom" in (w["cls"] or "").lower() and w["kind"] == 0), "")
            T.put("eufiles", 0, 40, 900, 900); time.sleep(1)
            T.drag((340, 285), (1240, 500)); time.sleep(1.5); t = ct()
            ok = t.startswith("DROP#1 ") and "Report one.txt:80" in t
            print(("ok    " if ok else "WRONG ") + "from eufiles onto a page in Chrome   page saw: " + t, flush=True)
            if not ok: bad.append("chrome"); T.shot("wrong-chrome")
        subprocess.run(["pkill", "-f", chrome])
    else: print("(no Chrome here: not tried in Chrome)", flush=True)
    subprocess.run(["pkill", "-f", "/tmp/eufiles/"])
    T.start("nautilus", "nautilus", "--new-window", HOME + "/Files"); T.until(lambda: T.window("nautilus"), 30); time.sleep(3)
    T.put("nautilus", 0, 40, 600, 700); time.sleep(1); T.shot("nautilus")
    check("from GNOME's Files onto a web page (to compare)", lambda: T.drag(T.FILE2, (1240, 500)))
    # THE OTHER WAY: files of another program dropped INTO eufiles, onto a folder's row and onto the folder's own space
    subprocess.run(["pkill", "nautilus"]); time.sleep(1)
    os.makedirs(HOME + "/Other"); open(HOME + "/Other/From outside.txt", "w").write("x"); open(HOME + "/Other/Second.txt", "w").write("y")
    T.start("eufiles", "/tmp/eufiles/bin/eufiles", HOME + "/Files"); T.until(lambda: T.window("eufiles"), 40); time.sleep(6)
    T.start("nautilus", "nautilus", "--new-window", HOME + "/Other"); T.until(lambda: T.window("nautilus"), 30); time.sleep(3)
    T.put("nautilus", 900, 40, 690, 900); T.put("eufiles", 0, 40, 900, 900); time.sleep(2); T.shot("into-eufiles")
    T.drag((1172, 160), EU1); time.sleep(2.5)
    ok = os.listdir(HOME + "/Files/A folder") == ["From outside.txt"]
    print(("ok    " if ok else "WRONG ") + "from GNOME's Files onto a folder's row in eufiles" + ("" if ok else f"   A folder holds {os.listdir(HOME + '/Files/A folder')}"), flush=True)
    if not ok: bad.append("into a folder"); T.shot("wrong-%d" % len(bad))
    T.drag((1332, 160), (600, 700)); time.sleep(2.5)
    ok = "Second.txt" in os.listdir(HOME + "/Files")
    print(("ok    " if ok else "WRONG ") + "from GNOME's Files onto the folder's own space in eufiles" + ("" if ok else f"   Files holds {os.listdir(HOME + '/Files')}"), flush=True)
    if not ok: bad.append("into the folder"); T.shot("wrong-%d" % len(bad))
    subprocess.run(["pkill", "nautilus"]); subprocess.run(["pkill", "-f", "/tmp/eufiles/"]); time.sleep(1)
    # EVERY DRAG IS NOTED, by kinds and counts only (for when one does not work on somebody's own screen)
    notes = HOME + "/.local/share/eufiles/last-drags.txt"; said = open(notes).read() if os.path.exists(notes) else ""
    ok = "out: 1 thing: 1 txt" in said and "taken (copy)" in said and "in: 1 thing: 1 txt; from another program; taken" in said and "Report" not in said and "outside" not in said
    print(("ok    " if ok else "WRONG ") + "each drag is noted in last-drags.txt, by its kinds only" + ("" if ok else f"   {said[-600:]!r}"), flush=True)
    if not ok: bad.append("notes")
    print(said[-700:], flush=True)
    print(f"{len(bad)} WRONG" if bad else "all ok")
    return 1 if bad else 0


def hand(bad):
    # by hand: each <out>/cmd.py is run here (T = eumail's drop helpers), what it prints goes to <out>/said
    open(OUT + "/ready", "w").close()
    while not os.path.exists(OUT + "/stop"):
        if os.path.exists(OUT + "/cmd.py"):
            os.rename(OUT + "/cmd.py", OUT + "/run.py"); old = sys.stdout
            with open(OUT + "/said.part", "w") as f:
                sys.stdout = f
                try: exec(open(OUT + "/run.py").read(), dict(globals(), T=T))
                except BaseException: import traceback; traceback.print_exc(file=f)
                sys.stdout = old
            os.rename(OUT + "/said.part", OUT + "/said")
        time.sleep(.3)
    return 0


EU1, EU2 = (330, 285), (330, 341)   # the folder's row, the file's
RECENT = (297, 228)  # Home's recent strip, its one tile
TRASH = (70, 344)  # the side list's Trash
HOMEPAGE = (75, 66)  # the side list's "eufiles": its own home
if __name__ == "__main__": sys.exit(main())
