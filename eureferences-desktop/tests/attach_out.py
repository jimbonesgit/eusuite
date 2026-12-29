"""A reference dragged out of eureferences' real window attaches its PDF (Jim, 2026-12-28: "just drag and drop as the
attachment"): into eumail's composer, a web page in eubrowser that takes files, GNOME's Files and a GTK 4 window; into
LibreOffice Writer and GNOME's Text Editor to see what a place for words does; and "Copy the PDF" pasted into the
composer and a folder. Run in eufiles' private desktop (empty home in memory, no network), against the made-up Zotero:
  EUFILES=<folder with bin/eureferences> DROP_PY=$PWD/eureferences-desktop/tests/attach_out.py eufiles-desktop/tests/drag_out_test.sh <pictures' folder>
<pictures' folder>/play.json holds {"works": 20}; {"only": "look"} there stops after the first picture."""
import glob, importlib.util, json, os, subprocess, sys, time
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE); sys.dont_write_bytecode = True
import window_play as W
T, HOME, OUT, REPO, say = W.T, W.HOME, W.OUT, W.REPO, W.say
_s = importlib.util.spec_from_file_location("eufiles_drag_out", REPO + "/eufiles-desktop/tests/drag_out.py"); E = importlib.util.module_from_spec(_s); _s.loader.exec_module(E)
ROW = lambda n: (450, 260 + 26 * n)
PDF, PDF2, NONE = W.ASKED.get("rows", [0, 1, 2])   # two lines whose work has a PDF, one whose work has none
MENU = W.ASKED.get("menu")                           # where "Copy the PDF" stands from the press of the right button


def down(cls): T.shell("{ const a = global.get_window_actors().find(a => (a.meta_window.get_wm_class() || '').toLowerCase().includes('%s') && a.meta_window.get_window_type() === 0); if (a) a.meta_window.minimize(); 1 }" % cls)
def pick(a, b):
    T.click(*ROW(a)); T.shell("{ const C = imports.gi.Clutter; const k = global._euk, t = global.get_current_time() * 1000; k.notify_keyval(t, C.KEY_Control_L, C.KeyState.PRESSED); 1 }"); T.click(*ROW(b))
    T.shell("{ const C = imports.gi.Clutter; const k = global._euk, t = global.get_current_time() * 1000; k.notify_keyval(t, C.KEY_Control_L, C.KeyState.RELEASED); 1 }"); time.sleep(.5)
def put(cls, x, y, w, h):
    for _ in range(8):      # (a window just opened may not take its place at once)
        T.put(cls, x, y, w, h); time.sleep(1); at = (T.window(cls) or {}).get("at")
        if at and at[0] == x: return True
    print("(%s stands at %s, not where it was put)" % (cls, at), flush=True); return False
def drops(): return W.gtk().get("drops") or []


def words():
    """Places for words, looked at in the pictures: LibreOffice Writer and GNOME's Text Editor."""
    T.drag(ROW(PDF), (1240, 460))
    T.start("writer", "soffice", "--norestore", "--nologo", "--writer"); w = T.until(lambda: next((w for w in T.windows() if "libreoffice" in (w["cls"] or "").lower() and w["kind"] == 0 and "Writer" in (w["title"] or "")), None), 60); time.sleep(8)
    if w:
        put(w["cls"].lower(), 900, 40, 690, 900); time.sleep(2); T.click(1300, 300); W.key("a"); time.sleep(.5); T.shot("20-writer")
        T.drag(ROW(NONE), (1240, 290)); time.sleep(4); T.shot("21-writer-words"); T.drag(ROW(PDF), (1240, 290)); time.sleep(4); T.shot("22-writer-with-pdf")
    else: print("(Writer never opened: not tried)", flush=True)
    subprocess.run(["pkill", "-f", "soffice"]); time.sleep(2)
    os.makedirs(HOME + "/Papers", exist_ok=True); open(HOME + "/Papers/note.txt", "w").write("a note\n")
    T.start("editor", "gnome-text-editor", HOME + "/Papers/note.txt"); T.until(lambda: T.window("texteditor"), 20); time.sleep(4); put("texteditor", 900, 40, 690, 900); time.sleep(1)
    T.drag(ROW(NONE), (1240, 400)); time.sleep(2); T.shot("23-editor-words"); T.drag(ROW(PDF), (1240, 400)); time.sleep(2); T.shot("24-editor-with-pdf")
    subprocess.run(["pkill", "-f", "gnome-text-editor"]); time.sleep(1)
    n = HOME + "/.local/share/eureferences/last-drags.txt"
    if os.path.exists(n): print(open(n).read(), flush=True)


def main():
    T.shell("Main.overview.hide(); imports.gi.Gio.Settings.new('org.gnome.desktop.interface').set_boolean('enable-hot-corners', false); 1")
    if not say(W.made_up(), "a made-up Zotero stands in the empty home"): return 1
    if not say(bool(W.start_app()), "the window opens"): return 1
    time.sleep(2); T.put("eureferences", 0, 40, 1200, 940); time.sleep(1.5)
    T.click(600, 531); T.until(lambda: W.lib()["works"] > 0, 12) or (T.click(600, 531), T.until(lambda: W.lib()["works"] > 0, 25))
    time.sleep(2); T.click(20, 101); time.sleep(2.5); W.key("Shift_L"); T.put("eureferences", 0, 40, 900, 940); time.sleep(1); T.shot("01-library")
    W.right(*ROW(PDF)); time.sleep(2); T.shot("02-menu"); W.key("Escape"); time.sleep(.5)
    if W.ASKED.get("only") == "look": return 0

    if W.ASKED.get("only") == "words": return words()

    # what is offered, and what a program that takes files gets
    T.start("gtkdrop", "python3", REPO + "/eufiles-desktop/tests/drop_window.py", OUT + "/gtk.json"); T.until(lambda: T.window("dropwindow"), 20); time.sleep(1.5); put("dropwindow", 900, 40, 690, 900)
    T.drag(ROW(PDF), (1240, 460)); n = len(drops())          # (the test desktop's own first drag goes nowhere: not counted)
    T.drag(ROW(PDF), (1240, 480), pic="03-held"); d = drops()[-1] if len(drops()) == n + 1 else {}; n = len(drops())
    ok = len(d.get("uris") or []) == 1 and d["uris"][0].endswith(".pdf") and {"text/html", "text/uri-list"} <= {t.split(";")[0] for t in d["types"]} and any(t.startswith("text/plain") for t in d["types"]) and d["offered"] == ["copy"]
    say(ok, "a reference with a PDF: the file, and its words beside it, as a copy", f"{d.get('uris')} {d.get('types')} {d.get('offered')}")
    T.drag(ROW(NONE), (1240, 500)); d = drops()[-1] if len(drops()) == n + 1 else {}; n = len(drops())
    say(bool(d.get("text")) and not any("uri-list" in t for t in d.get("types", [])), "a reference with no PDF: its words", repr(d.get("text"))[:160])
    pick(PDF, PDF2); T.drag(ROW(PDF2), (1240, 520), pic="04-two-held"); d = drops()[-1] if len(drops()) == n + 1 else {}
    say(len(d.get("uris") or []) == 2, "two references held together: both files", str(d.get("uris")))
    subprocess.run(["pkill", "-f", "drop_window.py"]); T.click(*ROW(PDF)); time.sleep(.5)

    # GNOME's Files: a copy, and the PDF stays where it was
    os.makedirs(HOME + "/Drop"); T.start("nautilus", "nautilus", "--new-window", HOME + "/Drop"); T.until(lambda: T.window("nautilus"), 30); time.sleep(3); put("nautilus", 900, 40, 690, 900)
    had = sorted(glob.glob(HOME + "/Zotero/storage/*/*.pdf")); T.drag(ROW(PDF), (1300, 600)); time.sleep(2); got = os.listdir(HOME + "/Drop"); T.shot("05-files")
    say(len(got) == 1 and got[0].endswith(".pdf") and had == sorted(glob.glob(HOME + "/Zotero/storage/*/*.pdf")), "into GNOME's Files: the PDF is copied and stays where it was", str(got))
    name = got[0] if got else ""
    if MENU:
        for f in os.listdir(HOME + "/Drop"): os.remove(HOME + "/Drop/" + f)
        W.right(*ROW(PDF)); T.click(450 + MENU[0], ROW(PDF)[1] + MENU[1]); time.sleep(1); T.shot("06-copied")
        T.click(1300, 700); W.key("v", ctrl=True); time.sleep(2); got = os.listdir(HOME + "/Drop")
        say(got == [name], "“Copy the PDF”, pasted into the folder", str(got))
    subprocess.run(["pkill", "nautilus"]); time.sleep(1)

    # a web page that takes files, in eubrowser
    E.PAGE = E.PAGE.replace(b"</script>", b"""document.addEventListener("paste", e => { document.title = "PASTE files=" + [...e.clipboardData.files].map(f => f.name + ":" + f.size); });</script>""")
    E.serve(); E.lay_eubrowser(); prof = HOME + "/.local/share/eubrowser/profile"; os.makedirs(prof, exist_ok=True)
    open(prof + "/user.js", "w").write('user_pref("browser.shell.checkDefaultBrowser",false);user_pref("network.proxy.type",0);user_pref("network.manage-offline-status",false);\n')
    T.start("eubrowser", HOME + "/.local/bin/eubrowser", "http://127.0.0.1:8123/"); T.until(lambda: "page ready" in E.title(), 60); put("eubrowser", 900, 40, 690, 900); time.sleep(1); T.drag(ROW(PDF), (1240, 500)); time.sleep(1.5)
    say(E.title().startswith("DROP") and name + ":" in E.title(), "onto a web page that takes files, as a web mail's or WhatsApp's", E.title()); T.shot("09-page")
    if MENU:
        W.right(*ROW(PDF)); T.click(450 + MENU[0], ROW(PDF)[1] + MENU[1]); time.sleep(1); T.click(1240, 500); W.key("v", ctrl=True); time.sleep(2)
        say(E.title().startswith("PASTE") and name + ":" in E.title(), "“Copy the PDF”, pasted into a web page that takes files", E.title())
    subprocess.run(["pkill", "-f", "eubrowser/firefox"]); time.sleep(1)

    # eumail's composer
    T.lay_eumail(); T.start("eumail", HOME + "/.local/bin/eumail")
    if not say(bool(T.until(lambda: T.mail().get("pane"), 90)), "eumail's composer opens"): return 1
    put("eumail", 620, 40, 970, 900); time.sleep(1)
    def onto(): h = T.window("eumail")["at"]; b = T.mail()["editor"]; return (max(960, h[0] + b[0] + b[2] / 2), h[1] + b[1] + b[3] / 2)
    names = lambda: [f[0] for f in T.mail().get("files", [])]
    T.drag((450, ROW(PDF)[1]), onto(), pic="10-over-mail"); time.sleep(1.5); T.shot("11-attached"); say(names() == [name], "into a mail being written: the PDF is attached", str(names()))
    T.click(*ROW(PDF)); pick(PDF, PDF2); T.drag(ROW(PDF2), onto()); time.sleep(1.5); T.shot("12-attached-two"); say(len(names()) == 3, "two references held together: both attached", str(names()))
    words()
    subprocess.run(["pkill", "nautilus"]); os.makedirs(HOME + "/Drop2"); T.start("nautilus2", "nautilus", "--new-window", HOME + "/Drop2"); T.until(lambda: T.window("nautilus"), 30); time.sleep(3); put("nautilus", 900, 40, 690, 900)
    T.drag(ROW(PDF), (1300, 600)); time.sleep(2); say(len(os.listdir(HOME + "/Drop2")) == 1, "and a drag after all of those still arrives", str(os.listdir(HOME + "/Drop2")))
    p = HOME + "/.local/share/eureferences/last-drags.txt"
    if os.path.exists(p): print(open(p).read(), flush=True)
    print(f"{len(W.bad)} WRONG" if W.bad else "all ok"); return 1 if W.bad else 0


if __name__ == "__main__": sys.exit(main())
