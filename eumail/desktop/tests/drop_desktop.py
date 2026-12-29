"""Run by drop_test.sh inside its private desktop: real files, a real pointer, real programs."""
import json, os, subprocess, sys, time, traceback
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE); REPO = os.path.abspath(HERE + "/../../..")
sys.dont_write_bytecode = True
import family_door_test as D

HOME, OUT = os.environ["HOME"], "/tmp/out"
assert not os.path.exists(HOME + "/eumeter"), "this home must be the empty one"
APP = HOME + "/.local/share/eumail"; PROFILE = APP + "/profile"


def shell(js):
    r = subprocess.run(["gdbus", "call", "--session", "--dest", "org.gnome.Shell", "--object-path", "/org/gnome/Shell", "--method", "org.gnome.Shell.Eval", js], capture_output=True, text=True).stdout.strip()
    i = r.find("'")
    if not r.startswith("(true"): print("shell:", r[:400]); return None
    return json.loads(r[i + 1:r.rfind("'")].replace("\\\\", "\\").replace("\\'", "'") or "null")


def windows():
    return shell("global.get_window_actors().map(a => { const w = a.meta_window, r = w.get_frame_rect(), b = w.get_buffer_rect(); return {pid: w.get_pid(), cls: w.get_wm_class(), title: w.get_title(), kind: w.get_window_type(), seen: a.visible && !w.minimized, at: [r.x, r.y, r.width, r.height], buf: [b.x, b.y, b.width, b.height]}; })") or []


def window(cls, title=""):
    return next((w for w in windows() if cls in (w["cls"] or "").lower() and title in (w["title"] or "") and w["kind"] == 0), None)


def put(cls, x, y, w, h):
    shell("{ const a = global.get_window_actors().find(a => (a.meta_window.get_wm_class() || '').toLowerCase().includes('%s') && a.meta_window.get_window_type() === 0); a.meta_window.unmaximize(); a.meta_window.move_resize_frame(true, %d, %d, %d, %d); a.meta_window.activate(global.get_current_time()); 1 }" % (cls, x, y, w, h)); time.sleep(1)


def hand(js):
    return shell("{ const C = imports.gi.Clutter; global._eu ??= C.get_default_backend().get_default_seat().create_virtual_device(C.InputDeviceType.POINTER_DEVICE); const v = global._eu, t = global.get_current_time() * 1000; %s; 1 }" % js)
def move(x, y): hand("v.notify_absolute_motion(t, %f, %f)" % (x, y))
def button(down): hand("v.notify_button(t, 1, C.ButtonState.%s)" % ("PRESSED" if down else "RELEASED"))
def click(x, y): move(x, y); time.sleep(.2); button(True); time.sleep(.08); button(False); time.sleep(.4)


def drag(a, b, hold=0.5, pic=None):
    move(*a); time.sleep(.4); button(True); time.sleep(.25)
    n = 24
    for i in range(1, n + 1):
        move(a[0] + (b[0] - a[0]) * i / n, a[1] + (b[1] - a[1]) * i / n); time.sleep(.05)
    time.sleep(hold); move(b[0] + 3, b[1] + 2); time.sleep(.3)
    if pic: shot(pic)
    button(False); time.sleep(1.5)


def key(name, *held):
    """A real key, with Control or Shift held."""
    seq = [("Control_L" if h == "ctrl" else "Shift_L") for h in held]
    js = "global._euk ??= C.get_default_backend().get_default_seat().create_virtual_device(C.InputDeviceType.KEYBOARD_DEVICE); const k = global._euk; "
    for n, s in [(x, "PRESSED") for x in seq + [name]] + [(x, "RELEASED") for x in [name] + seq[::-1]]: js += "k.notify_keyval(t, C.KEY_%s, C.KeyState.%s); " % (n, s)
    hand(js); time.sleep(.8)


def shot(name):
    subprocess.run(["gdbus", "call", "--session", "--dest", "org.gnome.Shell.Screenshot", "--object-path", "/org/gnome/Shell/Screenshot", "--method", "org.gnome.Shell.Screenshot.Screenshot", "true", "false", f"{OUT}/{name}.png"], capture_output=True)


def until(f, seconds=30):
    end = time.time() + seconds
    while time.time() < end:
        v = f()
        if v: return v
        time.sleep(.4)
    return f()


def start(name, *args, **env):
    return subprocess.Popen(list(args), env=dict(os.environ, **env), stdout=open(f"{OUT}/{name}.log", "w"), stderr=subprocess.STDOUT)


def mail():
    """What the composer says of itself (drop_selftest.js writes it twice a second)."""
    try: return json.load(open(PROFILE + "/eumail-test-drop.json"))
    except (OSError, ValueError): return {}


def lay_eumail():
    os.makedirs(APP); D.copy_engine("/tmp/engine-tb", APP + "/thunderbird")
    subprocess.run([REPO + "/eumail/desktop/install.sh"], check=True, stdout=subprocess.DEVNULL)
    with open(APP + "/layer/eumail.cfg", "a") as f: f.write(open(HERE + "/drop_selftest.js").read())
    os.makedirs(PROFILE + "/Mail/pop.example.invalid"); os.makedirs(PROFILE + "/Mail/Local Folders")
    with open(PROFILE + "/Mail/pop.example.invalid/Inbox", "w") as f:
        f.write("From - Thu Nov 19 10:00:00 2026\nFrom: Anna Berg <anna@berg.invalid>\nTo: me@example.invalid\nSubject: With a file\nDate: Thu, 19 Nov 2026 10:00:00 +0000\n"
                "Message-ID: <drop1@test.invalid>\nX-Mozilla-Status: 0001\nX-Mozilla-Status2: 00000000\nMIME-Version: 1.0\nContent-Type: multipart/mixed; boundary=\"b\"\n\n"
                "--b\nContent-Type: text/plain\n\nHere it is.\n\n--b\nContent-Type: text/csv; name=\"from-a-mail.csv\"\nContent-Disposition: attachment; filename=\"from-a-mail.csv\"\n\na,b\n1,2\n--b--\n\n")
    with open(PROFILE + "/user.js", "w") as f:
        for k, v in dict(D.PREFS, **{"network.proxy.type": 1, "network.proxy.http": "127.0.0.1", "network.proxy.http_port": 9, "network.proxy.ssl": "127.0.0.1", "network.proxy.ssl_port": 9}).items():
            f.write(f"user_pref({json.dumps(k)}, {json.dumps(v)});\n")


def lay_eubrowser():
    app = HOME + "/.local/share/eubrowser"; os.makedirs(app)
    subprocess.run(["cp", "-a", "--no-preserve=links", "/tmp/engine-fx", app + "/firefox"], check=True)
    for d in ("updated", "updates"): subprocess.run(["rm", "-rf", f"{app}/firefox/{d}"])
    # (its installer draws its icons beside itself, and the repo cannot be written from in here)
    os.makedirs("/tmp/repo"); subprocess.run(f"cp -r {REPO}/eubrowser {REPO}/scripts {REPO}/eu-look /tmp/repo/; mkdir -p /tmp/repo/eumaps; cp -r {REPO}/eumaps/art /tmp/repo/eumaps/", shell=True, check=True)
    subprocess.run(["/tmp/repo/eubrowser/desktop/install.sh"], check=True, stdout=subprocess.DEVNULL)


def serve():
    """A page, and a file to download, from this computer itself."""
    import http.server, threading
    class H(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            b = b"made up\n"
            self.send_response(200); self.send_header("Content-Type", "application/octet-stream"); self.send_header("Content-Disposition", "attachment; filename=Downloaded.bin")
            self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b)
        def log_message(self, *a): pass
    srv = http.server.ThreadingHTTPServer(("127.0.0.1", 8123), H); threading.Thread(target=srv.serve_forever, daemon=True).start()


def test():
    bad = []
    shell("imports.gi.Gio.Settings.new('org.gnome.desktop.interface').set_boolean('enable-hot-corners', false); Main.overview.hide(); 1")
    def names(): return [f[0] for f in mail().get("files", [])]
    def mid(box, host):
        x, y, w, h = host["at"]
        return x + box[0] + box[2] / 2, y + box[1] + box[3] / 2
    def check(what, want, go, more=lambda: True):
        before = names(); go(); time.sleep(1.2)
        got = names()[len(before):]
        ok = got == want and more()
        print(("ok    " if ok else "WRONG ") + what + ("" if ok else f"   got {got}; {mail().get('note')}; {mail().get('seen', [])[-2:]}; {mail().get('errors')}"), flush=True)
        if not ok: bad.append(what); shot("wrong-%d" % len(bad))
    em = lambda: window("eumail")
    body = lambda: open(mail()["files"][-1][3]).read().replace("\r", "")
    onto = lambda part="editor": mid(mail()[part], em())

    put("eumail", 0, 40, 1590, 900); until(lambda: mail().get("show", {}).get("file"), 30); time.sleep(2)   # wide: the mail's own file clear of the composer
    s = mail()["show"]; click(500, 600); time.sleep(1); shot("wide")
    kept = mail()["kept"]; good = kept.get("forward") == [["from-a-mail.csv", 7]] == kept.get("draft") and [k[0] for k in kept.get("whole", [])] == ["With a file.eml"]
    print(("ok    " if good else "WRONG ") + "a forwarded mail, a mail forwarded whole and a reopened draft keep their files" + ("" if good else f"   {kept}"), flush=True)
    if not good: bad.append("kept")
    check("a file of another mail", ["from-a-mail.csv"], lambda: drag(mid([s["file"][0], s["file"][1], 50, s["file"][3]], em()), onto()), lambda: body() == "a,b\n1,2")
    check("a whole mail from the list", ["With a file.eml"], lambda: drag(mid([s["row"][0], s["row"][1], 160, s["row"][3]], em()), onto()), lambda: body().startswith("From: Anna Berg") and "X-Mozilla" not in body() and "from-a-mail.csv" in body())

    put("eumail", 620, 40, 970, 900)
    if os.environ.get("DROP_PASTE"):   # only the pasting
        global PASTE_INTO
        PASTE_INTO = "eumail"; pasting(check, onto); print(f"{len(bad)} WRONG" if bad else "all ok"); return bool(bad)
    start("nautilus", "nautilus", "--new-window", HOME + "/Files"); until(lambda: window("nautilus")); time.sleep(3)
    put("nautilus", 0, 40, 600, 700); time.sleep(1); shot("files")
    # its first item is the folder, then the file
    check("from GNOME's Files", ["Report one.txt"], lambda: drag(FILE2, onto(), pic="held"))
    check("from Files, onto the To line", ["Report one.txt"], lambda: drag(FILE2, onto("to")))

    serve(); lay_eubrowser()
    prof = HOME + "/.local/share/eubrowser/profile"; os.makedirs(prof, exist_ok=True); os.makedirs(HOME + "/Downloads", exist_ok=True)
    open(prof + "/user.js", "w").write('user_pref("browser.download.always_ask_before_handling_new_types",false);user_pref("browser.shell.checkDefaultBrowser",false);user_pref("network.proxy.type",0);user_pref("network.manage-offline-status",false);\n')
    start("eubrowser", HOME + "/.local/bin/eubrowser", "http://127.0.0.1:8123/file"); until(lambda: window("eubrowser"), 60)
    until(lambda: os.path.exists(HOME + "/Downloads/Downloaded.bin"), 30); time.sleep(4)
    put("eubrowser", 600, 40, 990, 900); time.sleep(1)
    X, Y = 600, 40
    # "Open eumail in a tab" is the last line of a tab's menu
    move(X + 70, Y + 22); time.sleep(.3); hand("v.notify_button(t, 3, C.ButtonState.PRESSED)"); time.sleep(.1); hand("v.notify_button(t, 3, C.ButtonState.RELEASED)"); time.sleep(1.2)
    menu = next(w for w in windows() if w["kind"] != 0 and w["at"][3] > 300); click(menu["at"][0] + 80, menu["at"][1] + menu["at"][3] - 22)
    until(lambda: em()["at"][1] > 100, 20); time.sleep(3)
    click(X + 990 - 128, Y + 64); time.sleep(1.5); shot("downloads")
    panel = next((w for w in windows() if w["kind"] != 0 and w["seen"]), None)
    check("from eubrowser's Downloads, eumail being a tab of it", ["Downloaded.bin"], lambda: drag((panel["at"][0] + 110, panel["at"][1] + 32), onto()))
    check("from Files, eumail being a tab", ["Report one.txt"], lambda: drag(FILE2, onto()))

    subprocess.run(["pkill", "nautilus"])
    start("eufiles", "/opt/eufiles/bin/eufiles", HOME + "/Files"); until(lambda: window("eufiles"), 40); time.sleep(6)
    put("eufiles", 0, 40, 900, 900); put("eubrowser", 600, 40, 990, 900); time.sleep(3); shot("eufiles")
    check("from eufiles", ["Report one.txt"], lambda: drag(EU2, onto()))
    check("a folder is refused, and it says so", [], lambda: drag(EU1, onto()), lambda: "zip" in mail()["note"])
    # Jim, 2026-12-21: "i was just trying to drop a pdf into an email and it just doesnt work at all"
    check("a PDF from eufiles", ["Scan of the lease.pdf"], lambda: drag(EU3, onto()))
    notes = HOME + "/.local/share/eumail/last-drops.txt"
    said = open(notes).read() if os.path.exists(notes) else ""
    ok = "taken" in said and "lease" not in said
    print(("ok    " if ok else "WRONG ") + "each drop is noted, by its kinds only" + ("" if ok else f"   {said[-400:]!r}"), flush=True)
    if not ok: bad.append("notes")
    p = mail()["pane"]; x, y = em()["at"][:2]
    click(x + p[0] + p[2] - 81, y + p[1] + 20); time.sleep(1.5)
    check("onto the composer folded to its bar", ["Report one.txt"], lambda: drag(EU2, mid(mail()["pane"], em())), lambda: mail()["pane"][3] > 300 and not mail()["note"])
    time.sleep(2); p = mail()["pane"]
    click(x + p[0] + p[2] - 51, y + p[1] + 20); time.sleep(2)
    check("onto the composer in its own tab", ["Report one.txt"], lambda: drag(EU2, onto()), lambda: mail()["pane"][2] > 560)
    pasting(check, onto)
    print(f"{len(bad)} WRONG" if bad else "all ok")
    return bool(bad)


def pasting(check, onto):
    """A file copied elsewhere and pasted into the composer is attached, as when it is dropped (Jim, 2026-12-29)."""
    if not window("nautilus"): start("nautilus", "nautilus", "--new-window", HOME + "/Files"); until(lambda: window("nautilus")); time.sleep(3)
    key("Shift_L"); time.sleep(1)   # the first key of a new keyboard is lost while programs learn of it
    def copy_in_files(): put("nautilus", 0, 40, 600, 700); time.sleep(1); click(*FILE2); time.sleep(.5); key("c", "ctrl"); time.sleep(1); print("   on the clipboard:", shell("global.display.get_selection().get_mimetypes(imports.gi.Meta.SelectionType.SELECTION_CLIPBOARD)"), flush=True); put(PASTE_INTO, 600, 40, 990, 900); time.sleep(.5)
    def paste(part="editor"): click(*onto(part)); key("v", "ctrl")
    check("a file copied in GNOME's Files, pasted into the text", ["Report one.txt"], lambda: (copy_in_files(), paste()))
    shot("pasted")
    held = HOME + "/Files/Scan of the lease.pdf", HOME + "/Files/Report one.txt"
    h = start("holder", "python3", HERE + "/clip_holder.py", *held, GDK_BACKEND="x11"); time.sleep(4)
    print("   clipboard holder:", open(OUT + "/holder.log").read().strip()[-200:], flush=True)
    put(PASTE_INTO, 600, 40, 990, 900)
    check("two PDFs copied as eureferences copies them, pasted into the text", [os.path.basename(p) for p in held], paste)
    check("…and with the To line in hand", [os.path.basename(p) for p in held], lambda: paste("to"))
    h.kill(); time.sleep(.5)


PASTE_INTO = "eubrowser"


FILE2, EU1, EU2, EU3 = (300, 160), (330, 285), (330, 341), (330, 397)


def main():
    shell("Main.overview.hide()")
    os.makedirs(HOME + "/Files"); open(HOME + "/Files/Report one.txt", "w").write("one\n" * 20); os.makedirs(HOME + "/Files/A folder")
    open(HOME + "/Files/Scan of the lease.pdf", "wb").write(b"%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF\n")
    lay_eumail()
    start("eumail", HOME + "/.local/bin/eumail")
    if not until(lambda: mail().get("pane"), 90): print("eumail's composer never came up"); shot("no-eumail"); return 1
    if os.environ.get("DROP_HAND"):
        print("ready", flush=True); open(OUT + "/ready", "w").close()
        while True:
            if os.path.exists(OUT + "/cmd.py"):
                os.rename(OUT + "/cmd.py", OUT + "/run.py"); old = sys.stdout
                with open(OUT + "/said.part", "w") as f:
                    sys.stdout = f
                    try: exec(open(OUT + "/run.py").read(), globals())
                    except SystemExit: sys.stdout = old; return 0
                    except BaseException: traceback.print_exc(file=f)
                    sys.stdout = old
                os.rename(OUT + "/said.part", OUT + "/said")
            time.sleep(.3)
    return test()


if __name__ == "__main__": sys.exit(main())
