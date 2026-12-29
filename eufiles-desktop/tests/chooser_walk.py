"""Files chosen in eufiles by other programs, in real windows on drag_out_test.sh's private desktop (no network, an empty
home): euview's Open a file, a web page's upload in eubrowser and eumail's Attach, each with the switches off (the
system's chooser) and on (eufiles').
  EUFILES=<built app> DROP_PY=$PWD/eufiles-desktop/tests/chooser_walk.py eufiles-desktop/tests/drag_out_test.sh <pictures>
Needs euview built in the same tree (:euview-desktop:createDistributable)."""
import json, os, subprocess, sys, time
REPO = os.path.abspath(os.path.dirname(os.path.abspath(__file__)) + "/../..")
sys.path[:0] = [REPO + "/eumail/desktop/tests", REPO + "/eufiles-desktop/tests"]; sys.dont_write_bytecode = True
import drop_desktop as T, drag_out as G
HOME, OUT = T.HOME, T.OUT
# in eufiles' chooser at (0, 40), 900 by 900: the first row of a folder, and Send once a file is ticked
ROW, SEND = (450, 338), (847, 153)
PAGE = b"""<!doctype html><meta charset=utf-8><title>page ready</title><body style="margin:0;background:#223;color:#eee">
<label style="display:block;height:90vh;font:30px sans-serif">press here to upload<input type=file style="opacity:0" onchange="document.title='GOT '+this.files[0].name+':'+this.files[0].size"></label>"""
bad = []

def say(ok, what, more=""):
    print(("ok    " if ok else "WRONG ") + what + ("   " + str(more) if more else ""), flush=True)
    if not ok: bad.append(what); T.shot("wrong-%d" % len(bad))

def role(name, on):
    d = HOME + "/.config/eufiles"; os.makedirs(d, exist_ok=True); open(f"{d}/{name}-role.json", "w").write(json.dumps({"on": on}))

def eufiles_picker(title):
    return T.until(lambda: next((w for w in T.windows() if "eufiles" in (w["cls"] or "").lower() and title in (w["title"] or "")), None), 40)

def others(before):
    """A window that was not there before: the system's chooser."""
    return T.until(lambda: next((w for w in T.windows() if (w["cls"], w["title"]) not in before and w["seen"] and w["kind"] in (0, 1, 2, 3, 4) and w["at"][2] > 300), None), 40)

def row(): return (ROW[0], ROW[1] + 56 * len([d for d in os.listdir(HOME) if not d.startswith(".") and os.path.isdir(HOME + "/" + d)]))   # (folders come first)

def choose(title, pic, send=False):
    w = eufiles_picker(title)
    say(bool(w), "eufiles' chooser came up: " + title, w and w["title"] or T.windows())
    if not w: return False
    time.sleep(5); T.put("eufiles", 0, 40, 900, 900); time.sleep(1.5); T.shot(pic)
    T.click(*row()); time.sleep(1.5)
    if send: T.shot(pic + "-ticked"); T.click(*SEND)
    return True

def euview():
    exe = REPO + "/euview-desktop/build/compose/binaries/main/app/euview/bin/euview"
    T.start("euview", exe); T.until(lambda: T.window("euview"), 40); time.sleep(8)
    T.put("euview", 650, 40, 900, 900); time.sleep(1)
    T.click(1100, 800); time.sleep(2)   # (the first press of the made-up pointer is lost)
    before = {(w["cls"], w["title"]) for w in T.windows()}
    role("system", False); T.click(810, 226); w = others(before)
    say(bool(w) and "eufiles" not in (w["cls"] or "").lower(), "euview, the switch off: the system's chooser", w and (w["cls"], w["title"])); T.shot("euview-off")
    T.click(244, 55); time.sleep(3)   # its Cancel
    role("system", True); T.put("euview", 650, 40, 900, 900); time.sleep(1); T.click(810, 226)
    if choose("Open a file", "euview-on", send=True):
        time.sleep(4); T.shot("euview-opened"); t = [w["title"] for w in T.windows() if "euview" in (w["cls"] or "").lower()]
        say(any("Report one" in (x or "") for x in t), "euview opened the file chosen in eufiles", t)
    subprocess.run(["pkill", "-f", exe[:-11]]); time.sleep(1)

def portal_on():
    # the three files ChooserRole writes (PortalChooserTest proves they are these), and what a login does: the bus reads them
    role("chooser", True); N = "org.freedesktop.impl.portal"
    for p, s in {".local/share/xdg-desktop-portal/portals/eufiles.portal": f"[portal]\nDBusName={N}.desktop.eufiles\nInterfaces={N}.FileChooser;\n",
                 f".local/share/dbus-1/services/{N}.desktop.eufiles.service": f"[D-BUS Service]\nName={N}.desktop.eufiles\nExec=/opt/eufiles/bin/eufiles --portal\n",
                 ".config/xdg-desktop-portal/portals.conf": f"[preferred]\n{N}.FileChooser=eufiles\n"}.items():
        os.makedirs(os.path.dirname(f"{HOME}/{p}"), exist_ok=True); open(f"{HOME}/{p}", "w").write(s)
    subprocess.run(["pkill", "-f", "xdg-desktop-portal"]); time.sleep(1)
    subprocess.run(["gdbus", "call", "--session", "--dest", "org.freedesktop.DBus", "--object-path", "/", "--method", "org.freedesktop.DBus.ReloadConfig"], stdout=subprocess.DEVNULL)

def eubrowser():
    G.PAGE = PAGE; G.serve(); G.lay_eubrowser()
    prof = HOME + "/.local/share/eubrowser/profile"; os.makedirs(prof, exist_ok=True)
    open(prof + "/user.js", "w").write('user_pref("browser.shell.checkDefaultBrowser",false);user_pref("network.proxy.type",0);user_pref("network.manage-offline-status",false);\n')
    for on in (False, True):
        role("chooser", False)
        if on: portal_on()
        T.start("eubrowser", HOME + "/.local/bin/eubrowser", "http://127.0.0.1:8123/")
        if not T.until(lambda: "page ready" in G.title(), 60): say(False, "eubrowser's page came up", G.title()); return
        time.sleep(3); T.put("eubrowser", 650, 40, 900, 900); time.sleep(1); before = {(w["cls"], w["title"]) for w in T.windows()}
        T.click(1100, 600)
        if on:
            if choose("", "eubrowser-on"):
                ok = T.until(lambda: "GOT Report one.txt:80" in G.title(), 10); T.shot("eubrowser-got"); say(bool(ok), "the page has the file chosen in eufiles", G.title())
        else:
            w = others(before); say(bool(w) and "eufiles" not in (w["cls"] or "").lower(), "eubrowser, the switch off: the engine's own chooser", w and (w["cls"], w["title"])); T.shot("eubrowser-off")
        subprocess.run(["pkill", "-f", HOME + "/.local/share/eubrowser/firefox"]); time.sleep(5)

def eumail():
    role("system", False); T.lay_eumail()
    with open(T.APP + "/layer/eumail.cfg", "a") as f:
        f.write("""
(function () { var o = { observe: function () { var w = Services.wm.getMostRecentWindow("mail:3pane"); w.setTimeout(function () { w.eumailCompose.open({ kind: "new" }).pickFiles(); }, 9000); } };
Services.obs.addObserver(o, "mail-startup-done"); globalThis._euwalk = o; })();
""")
    T.start("eumail", HOME + "/.local/bin/eumail"); T.until(lambda: T.window("eumail"), 60)
    if choose("", "eumail-on", send=True):
        time.sleep(4); T.shot("eumail-got"); say(True, "eumail: look at eumail-got.png for the attachment")

def main():
    T.shell("Main.overview.hide(); imports.gi.Gio.Settings.new('org.gnome.desktop.interface').set_boolean('enable-hot-corners', false); 1")
    open(HOME + "/Report one.txt", "w").write("one\n" * 20)
    subprocess.run(["dbus-update-activation-environment", "DISPLAY", "WAYLAND_DISPLAY", "XAUTHORITY", "XDG_CURRENT_DESKTOP", "XDG_SESSION_TYPE", "XDG_RUNTIME_DIR", "HOME", "GSETTINGS_BACKEND"])
    for part in (euview, eubrowser, eumail):
        try: part()
        except Exception as e: import traceback; traceback.print_exc(); say(False, part.__name__ + " ended", e)
    print(f"{len(bad)} WRONG" if bad else "all ok"); return 1 if bad else 0

if __name__ == "__main__": sys.exit(main())
