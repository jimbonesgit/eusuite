"""Run by run.sh (EUT_PLAY=fillwalk) inside its private desktop: EUSAFE AND EUBROWSER AS A PERSON USES THEM TOGETHER
(docs/EUSAFE.md §14.55; Jim, 2026-12-26: two eusafes with two tray icons, the passphrase asked again and again, "Unlock"
under a login box that brought nothing up, and an offer to save what eusafe itself had just filled). The packaged eusafe
and the real engine with eubrowser's layer, a made-up vault, a made-up page on this computer. Every press is a real
mouse's or key's; no window is ever brought forward by the walk before it types.

  scripts/gb :eusafe-desktop:packageDeb :eusafe-desktop:test --tests '*SafeTrayTest*'
  EUT_PLAY=fillwalk eushell/tests/run.sh [pictures' folder]
  EUT_FAMILY=<an older checkout>: that checkout's eubrowser with today's eusafe, as after an update with eubrowser left open."""
import http.server, os, sys, threading
src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "tabs.py")).read()
exec(src[:src.index("\ndef inside(")])
REPO = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
sys.path.insert(0, f"{REPO}/eubrowser/desktop/tests")
from own_home import close_profile
OLDER = os.environ.get("EUT_FAMILY_OLDER") == "1"
EXT, PASS = "ubuntu-appindicators@ubuntu.com", "madeup4821play"
ICONS = "Object.entries(Main.panel.statusArea).filter(([k, v]) => k.startsWith('appindicator') && v._indicator).map(([k, v]) => v)"
icons = lambda: [i for i in (str(i) for i in (shell(f"{ICONS}.map(v => v._indicator.id)") or [])) if "eusafe" in i]
seen = lambda app: [w for w in windows() if w["app"] == app and w["seen"]]
front = lambda: shell("global.display.focus_window ? global.display.focus_window.get_title() : ''") or ""


def eusafes():
    """Every eusafe there is, by the program it runs."""
    n = []
    for p in filter(str.isdigit, os.listdir("/proc")):
        try:
            if os.readlink(f"/proc/{p}/exe") == f"{OPT}/eusafe/bin/eusafe": n.append(int(p))
        except OSError: pass
    return n


def status():
    """How eusafe stands, as anything may ask it (its bridge says locked or not to everyone)."""
    try:
        with socket.socket(socket.AF_UNIX) as s:
            s.settimeout(5); s.connect(f"{RUN}/eusafe/agent.sock"); s.sendall(b'{"op":"status"}\n'); return json.loads(s.makefile().readline())
    except (OSError, ValueError): return {}


# locked or not, as its tray icon tells the person
def tray():
    names = subprocess.run(["gdbus", "call", "--session", "--dest", "org.freedesktop.DBus", "--object-path", "/org/freedesktop/DBus", "--method", "org.freedesktop.DBus.ListNames"], capture_output=True, text=True).stdout
    said = []
    for n in [x.strip("' ") for x in names.strip("()[],\n").split(",") if "StatusNotifierItem-" in x]:
        t = subprocess.run(["gdbus", "call", "--session", "--dest", n, "--object-path", "/StatusNotifierItem", "--method", "org.freedesktop.DBus.Properties.Get", "org.kde.StatusNotifierItem", "ToolTip"], capture_output=True, text=True).stdout
        if "eusafe" in t: said.append("unlocked" if "eusafe: unlocked" in t else "locked" if "eusafe: locked" in t else t)
    return said


def eb():
    try: s = json.load(open("/tmp/out/eb-state.json"))
    except (OSError, ValueError): return {}
    return s if time.time() * 1000 - s["at"] < 3000 else {}


def mouse(x, y, times=1, gap=0.12):
    shell("global.eutMouse ??= global.stage.context.get_backend().get_default_seat().create_virtual_device(0)")
    shell(f"global.eutMouse.notify_absolute_motion(GLib.get_monotonic_time(), {x - 3}, {y - 2})"); time.sleep(0.15)
    shell(f"global.eutMouse.notify_absolute_motion(GLib.get_monotonic_time(), {x}, {y})"); time.sleep(0.25)
    for _ in range(times):
        for down in (1, 0): shell(f"global.eutMouse.notify_button(GLib.get_monotonic_time(), 1, {down})"); time.sleep(0.05)
        time.sleep(gap)


def keys(text, enter=True):
    """Real keys into whatever has the keyboard NOW."""
    shell("global.eutKeys ??= global.stage.context.get_backend().get_default_seat().create_virtual_device(1)"); time.sleep(0.2)
    # (down and up in one breath: two calls apart, a busy machine holds the key long enough to repeat it)
    for k in [ord(c) for c in text] + ([0xff0d] if enter else []):
        shell(f"for (const d of [1, 0]) global.eutKeys.notify_keyval(GLib.get_monotonic_time(), {k}, d)"); time.sleep(0.05)


def browser(): return next((w for w in windows() if w["title"] and "eubrowser" in w["app_id"]), None)


def windows():   # (as tabs.py's, with the name the desktop knows a window by: eubrowser does not live under OPT)
    got = shell("global.get_window_actors().map(a => { const w = a.meta_window, r = w.get_frame_rect(); return {pid: w.get_pid(), title: w.get_title(), app_id: String(w.get_wm_class()), seen: a.visible && !w.minimized, at: [r.x, r.y, r.width, r.height]}; })") or []
    for w in got: w["app"] = "eusafe" if w["pid"] in eusafes() else w["app_id"]
    return got


def spot(at):
    """A place eubrowser names in its own window, on the screen (its window fills the screen: nothing around it)."""
    x, y, w, h = browser()["at"]; return x + at[0] + at[2] / 2, y + at[1] + at[3] / 2


def field(which):
    p = eb()["page"]; mouse(*spot([p[0] + 60, p[1] + {"user": 60, "pass": 120, "go": 180}[which], 200, 30])); time.sleep(0.8)


row = lambda text: next((r for r in eb().get("rows", []) if text in r["text"]), None)


def pick(text, times=1):
    r = until(lambda: row(text), 12)
    if not r: check(f'"{text}" is offered under the box', False, eb()); return False
    time.sleep(0.8); mouse(*spot(row(text)["at"]), times=times); return True


HTML = b"""<!doctype html><title>ready</title><style>body{margin:0;font:16px sans-serif}input,button{position:absolute;left:60px;width:200px;height:30px;box-sizing:border-box}</style>
<form method="get" action="/done"><input id="u" name="u" autocomplete="username" style="top:60px"><input id="p" name="p" type="password" autocomplete="current-password" style="top:120px"><button style="top:180px">Sign in</button></form>
<script>const u=document.getElementById("u"),p=document.getElementById("p");if(location.pathname=="/step2")u.remove();
p.addEventListener("input",()=>{if(location.pathname=="/shout")u.value=u.value.toUpperCase();document.title="filled:"+(u.isConnected?u.value:"")+"|"+p.value});</script>"""


class Page(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        self.send_response(200); self.send_header("content-type", "text/html"); self.end_headers()
        self.wfile.write(b"<!doctype html><title>done</title><h1>Signed in</h1>" if self.path.startswith("/done") else HTML)

    def log_message(self, *a): pass


srv = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Page); threading.Thread(target=srv.serve_forever, daemon=True).start()
site = f"http://127.0.0.1:{srv.server_address[1]}"
EB, ENV = "/tmp/out/eb", dict(os.environ, EUBROWSER_HOME="/tmp/out/eb", MOZ_ENABLE_WAYLAND="1", MOZ_CRASHREPORTER_DISABLE="1", EUT_SAYS="/tmp/out/eb-state.json", EUSAFE_STEPS="1")

pages = 0


def go(path):
    """The page in a tab of its own, looked at only once it is there (a busy machine takes its time)."""
    global pages; pages += 1; at = f"{site}{path}?n={pages}"
    subprocess.Popen([f"{EB}/eubrowser", at], env=ENV, stdout=open(f"{OUT}/eubrowser.log", "a"), stderr=subprocess.STDOUT, start_new_session=True)
    return until(lambda: eb().get("url") == at and eb().get("title") == "ready", 60)


# ── the home: the made-up vault with eubrowser allowed, eubrowser's own profile, eusafe where the layer looks for one ──
VAULT = f"{REPO}/eusafe-desktop/build/eu-play/fill-home"
for d in (".config", ".local/share"): os.makedirs(f"{HOME}/{d}", exist_ok=True); subprocess.run(["cp", "-r", f"{VAULT}/{d}/eusafe", f"{HOME}/{d}/eusafe"], check=True)
os.makedirs(f"{HOME}/.local/bin", exist_ok=True)
open(f"{HOME}/.local/bin/eusafe", "w").write(f'#!/bin/sh\necho "$(date +%s.%N) $*" >> {OUT}/started.txt\nexec {OPT}/eusafe/bin/eusafe "$@" >> {OUT}/eusafe.log 2>&1\n'); os.chmod(f"{HOME}/.local/bin/eusafe", 0o755)
open(f"{OUT}/started.txt", "w").close()
begun = lambda: open(f"{OUT}/started.txt").read().count("\n")
os.makedirs(f"{EB}/profile", exist_ok=True)
with open(f"{EB}/profile/user.js", "w") as f:
    for k, v in (("eubrowser.eulock.fill", "true"), ("eubrowser.eulock.token", '"made-up-token"'), ("eubrowser.eulock.paired", "true"), ("eubrowser.tour.done", "true"), ("app.update.disabledForTesting", "true")): f.write(f'user_pref("{k}", {v});\n')
close_profile(f"{EB}/profile")
for n in ("carry-over", "default-browser"): open(f"{EB}/{n}", "w").write("answered")

# (the first key of a keyboard made new is lost in the desktop itself, whatever has the focus: a Shift now, so that no letter is it. 2026-12-27:
# it read as "eusafe loses the first letter", in the first start of every run and in no other)
shell("global.eutKeys ??= global.stage.context.get_backend().get_default_seat().create_virtual_device(1); for (const d of [1, 0]) global.eutKeys.notify_keyval(GLib.get_monotonic_time(), 0xffe1, d); 1"); time.sleep(0.5)
shell("Main.overview.hide()"); time.sleep(2)
shell(f"Main.extensionManager.enableExtension('{EXT}')"); time.sleep(3)
who = "eubrowser from before the update" if OLDER else "eubrowser"
check(f"{who} opens the made-up page", go("/login") and until(browser, 20), (eb(), windows())); time.sleep(3)
shell(f"global.get_window_actors().map(a => a.meta_window).filter(w => w.get_pid() == {browser()['pid']}).forEach(w => {{ w.maximize(3); w.activate(global.get_current_time()); }})"); time.sleep(3)
# (a pointer made new starts in the corner that opens the shell's overview: that corner off, the pointer in the middle, the overview away)
shell("new Gio.Settings({schema_id: 'org.gnome.desktop.interface'}).set_boolean('enable-hot-corners', false); 1"); mouse(800, 700, times=0)
until(lambda: shell("Main.overview.hide(); Main.overview.visible") is False and (time.sleep(1.5) or shell("Main.overview.visible") is False), 30)
check("eubrowser is in front, as a person has it", front() == browser()["title"] and shell("Main.overview.visible") is False, front())
print("place ", browser(), eb().get("inner"), eb().get("page")); shot("0-page")

# ── 1 · eusafe not running: "Open eusafe to fill", pressed as people press (twice, and again when nothing seems to happen) ──
field("user"); until(lambda: row("Open eusafe"), 12); shot("1-offer")
if pick("Open eusafe to fill", times=2):
    time.sleep(0.3); field("pass")
    if until(lambda: row("Open eusafe"), 2): mouse(*spot(row("Open eusafe")["at"]))
if not OLDER: check("pressed, it says that eusafe is opening, and offers no second press", "eusafe is opening" in (eb().get("text") or "eusafe is opening") and not row("Open eusafe"), eb())
check("eusafe comes up: its page to unlock is in FRONT", until(lambda: front() in ("eusafe", "Unlock eusafe"), 40), (front(), windows()))
time.sleep(10); shot("1-asks")
print("starts", begun())
check("ONE eusafe runs, however often it was pressed", len(eusafes()) == 1, eusafes())
check("ONE icon in the tray", len(icons()) == 1, icons())
check("one window of eusafe's, still in front", len(seen("eusafe")) == 1 and front() in ("eusafe", "Unlock eusafe"), windows())
keys(PASS)
check("the passphrase typed ONCE, with nothing clicked first, unlocks it", until(lambda: tray() == ["unlocked"], 30), tray())
check("its window goes and eubrowser is in front again", until(lambda: not seen("eusafe") and browser() and front() == browser()["title"], 15), (front(), windows()))
check("with the list that was wanted", until(lambda: row("Made-up Shop"), 15), eb()); shot("1-list")
print("asked ", "any window of eusafe's 5 s later:", (time.sleep(5), seen("eusafe"))[1])


def fills(name, path, title):
    """Fill what eusafe has, send it as it is: nothing asks to save it."""
    if not (row("Made-up Shop") and path == "/login"): go(path); time.sleep(1.5); field("pass")
    pick("Made-up Shop")
    check(f"{name}: eusafe's login fills the page", until(lambda: eb().get("title") == title, 10), eb().get("title"))
    field("go"); check(f"{name}: signed in", until(lambda: eb().get("title") == "done", 10), eb().get("title"))
    time.sleep(5); shot("fill" + path.replace("/", "-"))
    check(f"{name}: NOTHING asks to save what eusafe itself filled", eb().get("bars") == [], eb().get("bars"))


fills("a sign-in", "/login", "filled:me|pw-123")
fills("the second page of a sign-in, with no user name on it", "/step2", "filled:|pw-123")
fills("a page that writes the user name in capitals", "/shout", "filled:ME|pw-123")

# ── 2 · eusafe there, locked, out of sight: "Unlock to fill" brings the box, in front, the keyboard in it. Over and over ──
for n in range(1, 5):
    ask("eusafe", op="toggle-lock"); until(lambda: tray() == ["locked"], 10)
    go("/login"); time.sleep(1.5); field("user")
    if not pick("Unlock to fill"): break
    at = time.time()
    check(f"locked, time {n}: \"Unlock to fill\" brings eusafe's box to the FRONT", until(lambda: front() == "Unlock eusafe", 10), (front(), windows(), eb().get("text")))
    print(f"      after {time.time() - at:.1f} s"); time.sleep(1); shot(f"2-box-{n}")
    if n == 2:   # put away once, unused, and asked for again: it comes again
        shell("global.eutKeys.notify_keyval(GLib.get_monotonic_time(), 0xff1b, 1)"); shell("global.eutKeys.notify_keyval(GLib.get_monotonic_time(), 0xff1b, 0)"); until(lambda: not seen("eusafe"), 5)
        go("/login"); time.sleep(1); field("user"); pick("Unlock to fill")
        check("put away unused and asked for again: the box comes again, in front", until(lambda: front() == "Unlock eusafe", 10), (front(), eb().get("text")))
    keys(PASS)
    check(f"locked, time {n}: typed once, with nothing clicked, it unlocks and is out of the way", until(lambda: tray() == ["unlocked"], 30) and until(lambda: not seen("eusafe"), 10), (tray(), windows()))
    offered = until(lambda: row("Made-up Shop"), 15)
    # (an eubrowser from before 2026-12-26 waits for the page it was first asked on, and says nothing on the one asked on since: mended in the layer)
    if n == 2 and OLDER and not offered: print("known ", "an older eubrowser brings no list up here; the next press in the box does")
    else: check(f"locked, time {n}: and the login is offered at once", offered, eb())
fills("after an unlock", "/login", "filled:me|pw-123")
check("still ONE eusafe and ONE icon", len(eusafes()) == 1 and len(icons()) == 1, (eusafes(), icons()))

# ── 3 · what was typed anew is still offered for saving ──
go("/login"); time.sleep(1.5); field("user")
for box, text in (("user", "somebody"), ("pass", "typed-new")):
    field(box); keys(text, enter=False)
field("go"); field("go") if eb().get("title") != "done" else None
check("a login typed by hand, which eusafe does not have, is still offered for saving", until(lambda: any("Save your login" in b for b in eb().get("bars", [])), 12), eb()); shot("3-new")

# ── 4 · started again while it runs, and twenty times at once ──
start_one = lambda *a: subprocess.Popen([f"{HOME}/.local/bin/eusafe", *a], start_new_session=True)
p = start_one("--fill"); until(lambda: p.poll() is not None, 30)
check("started once more for a login box while it is open: that one ends, and eusafe stays open and out of sight", p.poll() is not None and tray() == ["unlocked"] and not seen("eusafe") and len(eusafes()) == 1, (tray(), windows(), eusafes()))
for name, how in (("twenty at once", lambda i: ()), ("twenty at once for a login box", lambda i: ("--fill",)), ("twenty at once, some of each", lambda i: ("--fill",) if i % 2 else ())):
    ask("eusafe", op="quit"); until(lambda: not eusafes(), 25); time.sleep(1)
    ps = [start_one(*how(i)) for i in range(20)]
    until(lambda: len(eusafes()) == 1 and len(icons()) == 1, 90); time.sleep(12)
    # (some of each: the window that was opened and the panel a login box asked for, one of either; docs/EUSAFE.md §14.60)
    up = sorted(w["title"] for w in windows() if w["app"] == "eusafe" and w["seen"])
    check(f"{name}: one eusafe stays, one icon, one window, locked", len(eusafes()) == 1 and len(icons()) == 1 and (len(up) == 1 or ("each" in name and up == ["Unlock eusafe", "eusafe"])) and tray() == ["locked"], (eusafes(), icons(), windows(), tray()))
    keys(PASS)
    check(f"{name}: and it is in front, and one passphrase unlocks it", until(lambda: tray() == ["unlocked"], 30), (tray(), front()))
ask("eusafe", op="quit"); check("asked to quit, it ends and leaves nothing", until(lambda: not eusafes(), 25) and until(lambda: not icons(), 10), (eusafes(), icons()))
print(open(f"{OUT}/eusafe.log").read()[-1500:])
sys.exit(1 if bad else 0)
