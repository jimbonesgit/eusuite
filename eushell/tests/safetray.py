"""Run by run.sh (EUT_PLAY=safetray) inside its private desktop, with Ubuntu's own tray extension and eushell: EUSAFE'S PANEL AT
ITS TRAY ICON (T33, docs/EUSAFE.md §14.60). The packaged eusafe with a made-up vault, real presses of a mouse and keys: a click on the
icon brings the small panel under it, the unlock and then the finding; copies; Lock; what another program asks comes in that
panel and never in eusafe's window. Then euweather's, which stands on the same code (eu-look TrayPop).

  scripts/gb :eusafe-desktop:packageDeb :euweather-desktop:packageDeb :eusafe-desktop:test --tests '*SafeTrayTest*'
  EUT_PLAY=safetray scripts/eu-run --alone --mem 7G safetray -- eushell/tests/run.sh [pictures' folder]"""
import os, re, statistics, sys, threading
closes = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "closes.py")).read()
exec(closes[:closes.index("\nshell(\"Main.overview.hide()\"); time.sleep(2)")])
exec(closes[closes.index("def sni(app):"):closes.index("told = lambda:")])
exec(closes[closes.index("def typed(text"):closes.index("LOCKED, UNLOCKED =")])
said = lambda: "unlocked" if "eusafe: unlocked" in tip() else "locked" if "eusafe: locked" in tip() else tip()
front = lambda: shell("global.display.focus_window ? global.display.focus_window.get_title() : ''") or ""
mine = lambda app="eusafe": [w for w in seen(app) if w["at"][2] == 440]      # the panel, by its width
clip = lambda: subprocess.run(["xclip", "-o", "-selection", "clipboard"], capture_output=True, text=True, timeout=5).stdout if subprocess.run(["which", "xclip"], capture_output=True).returncode == 0 else tkclip()


def tkclip():
    r = subprocess.run(["python3", "-c", "import tkinter; r = tkinter.Tk(); r.withdraw(); print(r.clipboard_get(), end='')"], capture_output=True, text=True, timeout=10); return r.stdout


def spot(app):
    a = one(app); return shell(f"(() => {{ const a = {a}, [x, y] = a.get_transformed_position(); return [x + a.width / 2, y + a.height / 2]; }})()")


def move(x, y):
    shell("global.eutMouse ??= global.stage.context.get_backend().get_default_seat().create_virtual_device(0)")
    shell(f"global.eutMouse.notify_absolute_motion(GLib.get_monotonic_time(), {x}, {y}); 1"); time.sleep(0.3)


def tap(x, y):
    """A press there; when, by the desktop's clock."""
    move(x, y); return shell("(() => { const t = GLib.get_real_time() / 1000; for (const d of [1, 0]) global.eutMouse.notify_button(GLib.get_monotonic_time(), 1, d); return t; })()")


def key(sym, ctrl=False):
    shell("global.eutKeys ??= global.stage.context.get_backend().get_default_seat().create_virtual_device(1)")
    for k, d in ([(0xffe3, 1)] if ctrl else []) + [(sym, 1), (sym, 0)] + ([(0xffe3, 0)] if ctrl else []): shell(f"global.eutKeys.notify_keyval(GLib.get_monotonic_time(), {k}, {d})")
    time.sleep(0.5)


shell("Main.overview.hide()"); time.sleep(2); shell(f"Main.extensionManager.enableExtension('{EXT}')"); time.sleep(3)
shell("""global.eutLog = []; const say = (what, w) => global.eutLog.push([GLib.get_real_time() / 1000, what, String(w?.get_title?.() ?? '')]);
global.display.connect('notify::focus-window', () => say('keyboard', global.display.focus_window));
global.display.connect('window-created', (d, w) => { say('window', w); w.get_compositor_private()?.connect('first-frame', () => say('frame', w)); }); 1""".replace("\n", " "))


def menu_press(line):
    """The menu's line number [line] pressed over the bus, by a program that is not the desktop's tray."""
    subprocess.run(["gdbus", "call", "--session", "--dest", sni("eusafe"), "--object-path", "/MenuBar", "--method", "com.canonical.dbusmenu.Event", str(line), "clicked", "<0>", "0"], capture_output=True); time.sleep(0.4)


def opens(app, name):
    """Click to drawn and to the keyboard, eight times, the first apart (the window is made then)."""
    got = []
    for n in range(8):
        shell("global.eutLog = []; 1"); t = tap(*spot(app)); until(lambda: mine(app) and app in front().lower(), 10); time.sleep(0.5)
        log = shell("global.eutLog") or []; at = lambda what: next((round(e[0] - t) for e in log if e[1] == what and app in e[2].lower()), None)
        got.append((at("frame"), at("keyboard")))
        if n == 0: shot(f"{name}-first")
        key(0xff1b); until(lambda: not mine(app), 5); time.sleep(0.6)
    for i, what in enumerate(("drawn", "keyboard")):
        v = [g[i] for g in got[1:] if g[i] is not None]; print(f"FIGURE {name}, click to {what}: first {got[0][i]} ms, then {v}, median {statistics.median(v) if v else None} ms", flush=True)
    check(f"{name}: every click brought it, with the keyboard", all(g[1] is not None for g in got), got)


VAULT, PASS = f"{REPO}/eusafe-desktop/build/eu-play/eusafe-home", "madeup4821play"
for d in (".config", ".local/share"):
    os.makedirs(f"{HOME}/{d}", exist_ok=True); subprocess.run(["cp", "-r", f"{VAULT}/{d}/eusafe", f"{HOME}/{d}/eusafe"])
os.rename(f"{HOME}/.config/eusafe/bridge-terminal.json", f"{HOME}/.config/eusafe/bridge.json"); os.chmod(f"{HOME}/.config/eusafe/bridge.json", 0o600)
left = f"{RUN}/eusafe/open/left-by-a-killed-run"; os.makedirs(left); [os.chmod(d, 0o700) for d in (f"{RUN}/eusafe", f"{RUN}/eusafe/open", left)]; open(left + "/deed.txt", "w").write("made up")   # (§14.59)
p = start("eusafe")
check("eusafe in the tray, its window closed, locked", until(lambda: titled("eusafe") and any("eusafe" in i for i in icons()), 40)); time.sleep(4); check("what a killed run had left open is gone", not os.path.exists(left), left)
# (another program's window, for the clicks beside the panel)
other = subprocess.Popen(["python3", "-c", "import tkinter; r = tkinter.Tk(className='Other'); r.title('another program'); r.geometry('900x560+60+400'); r.mainloop()"])
until(lambda: shell("global.get_window_actors().some(a => a.meta_window.get_title() === 'another program')"), 15); time.sleep(1)
close("eusafe"); until(lambda: not seen("eusafe"), 10); time.sleep(1); move(800, 700); until(lambda: shell("Main.overview.hide(); Main.overview.visible") is False, 10); time.sleep(2);   # (a new mouse stands in the hot corner)
until(lambda: shell("Main.overview.hide(); Main.overview.visible") is False, 10); time.sleep(1)

# ── locked: a click on the icon ──
opens("eusafe", "locked panel")
tap(*spot("eusafe")); until(mine, 10); time.sleep(1); shot("1-locked")
x, y = spot("eusafe"); w = (mine() or [{"at": [0, 0, 0, 0], "title": ""}])[0]
check("a click on the icon: the small panel, under the icon, asking for the passphrase; not eusafe's window", w["title"] == "Unlock eusafe" and w["at"][0] <= x <= w["at"][0] + 440 and w["at"][1] < 60 and len(seen("eusafe")) == 1, (x, y, seen("eusafe")))
tap(400, 700); check("clicked away from, it is gone", until(lambda: not mine(), 5)); time.sleep(1)
tap(*spot("eusafe")); until(mine, 10); time.sleep(1); tap(*spot("eusafe")); time.sleep(1.5); check("a second click on the icon puts it away", not mine(), windows())
# dragged away by its grip, it opens where it was put, and has the way back
time.sleep(0.6); tap(*spot("eusafe")); until(mine, 10); time.sleep(1); at = mine()[0]["at"]; move(at[0] + 220, at[1] + 8)
shell("global.eutMouse.notify_button(GLib.get_monotonic_time(), 1, 1); 1"); [move(at[0] + 220 - 60 * n, at[1] + 8 + 30 * n) for n in range(1, 9)]; shell("global.eutMouse.notify_button(GLib.get_monotonic_time(), 1, 0); 1"); time.sleep(1.5)
there = (mine() or [{"at": at}])[0]["at"]; shot("2-dragged"); tap(there[0] + 100, there[1] + 251); time.sleep(1); shot("2-back")
check("dragged away, \u201cBack under the tray icon\u201d puts it back", there[0] < at[0] - 200 and mine() and mine()[0]["at"][:2] == at[:2], (at, there, windows())); key(0xff1b); time.sleep(1)
time.sleep(0.6); tap(*spot("eusafe")); until(mine, 10); time.sleep(1.5); typed("notthis", title=None); time.sleep(4); shot("2-wrong")
check("a wrong passphrase stays locked, the panel there", said() == "locked" and mine(), said())
typed(PASS, title=None)
check("the right one unlocks, and the panel stays and is the finding now", until(lambda: said() == "unlocked", 30) and until(lambda: mine() and mine()[0]["title"], 5), (said(), windows()))
time.sleep(1.5); shot("3-unlocked"); at = mine()[0]["at"]; tap(at[0] + 200, at[1] + 97); time.sleep(1); shot("3-inside"); key(0xff1b); time.sleep(0.8); shot("3-back"); check("gone into a way, Escape comes back to the ways and the panel stays", mine(), windows())
check("no window of eusafe's", len(seen("eusafe")) == 1, windows())

# ── finding and copying ──
typed("mail", enter=False, title=None); time.sleep(0.7); shot("4-found"); key(ord("t"), ctrl=True); time.sleep(1)
check("the code is copied and the panel gone", bool(re.fullmatch(r"\d{6}", clip() or "")) and not mine(), (clip(), windows()))
opens("eusafe", "unlocked panel")
tap(*spot("eusafe")); until(mine, 10); time.sleep(1.5); typed("bank", enter=True, title=None); time.sleep(1); check("Enter copies the password", clip() == "made-up-s3cret", clip())
time.sleep(47); check("and it is off the clipboard after its time", "s3cret" not in (clip() or ""), clip())

tap(*spot("eusafe")); until(mine, 10); time.sleep(1.5); typed("bank", enter=False, title=None); time.sleep(0.7); at = mine()[0]["at"]; shot("4-user"); tap(at[0] + 362, at[1] + 97); time.sleep(1)
check("the user name's button copies it, and the panel is gone", clip() == "made.up@example.org" and not mine(), (clip(), windows()))

# ── a program that is not the tray clicks the icon over the bus: locked first ──
subprocess.run(["gdbus", "call", "--session", "--dest", sni("eusafe"), "--object-path", "/StatusNotifierItem", "--method", "org.kde.StatusNotifierItem.Activate", "800", "10"], capture_output=True)
for n in range(6): shot(f"5-outside-at-once-{n}")   # (looked at: never a name)
check("the icon clicked by another program over the bus, eusafe unlocked: locked first, no names on show", until(lambda: said() == "locked", 10) and until(lambda: mine() and mine()[0]["title"] == "Unlock eusafe", 5), (said(), windows())); time.sleep(1); shot("5-outside")
typed(PASS, title=None); check("unlocked for another program's click: the panel goes, and the finding is not left open", until(lambda: said() == "unlocked", 30) and until(lambda: not mine(), 5), (said(), windows())); time.sleep(1)
for line in (2, 3): menu_press(line)      # (Find a login… and Lock now; the first locks before anything shows)
check("the menu's Find a login… pressed by another program, eusafe unlocked: locked first", until(lambda: said() == "locked", 10) and until(lambda: mine() and mine()[0]["title"] == "Unlock eusafe", 5), (said(), windows())); shot("6-find-outside")
typed(PASS, title=None); until(lambda: said() == "unlocked", 30) and until(lambda: not mine(), 5); time.sleep(1)

# ── Open eusafe, from the menu; then a question with that window up: the panel, not the window ──
key(0xff1b); time.sleep(0.8)


def menu_line(line):
    for _ in range(3):
        move(*spot("eusafe")); shell("for (const d of [1, 0]) global.eutMouse.notify_button(GLib.get_monotonic_time(), 3, d); 1"); time.sleep(1.2)
        if shell(f"{one('eusafe')}.menu.isOpen"): break
    menus["eusafe"] = words("eusafe"); shot("7-menu"); click(f"{one('eusafe')}.menu._getMenuItems().find(i => i.label?.text === '{line}')")


UNLOCKED = ["eusafe is unlocked", "Find a login…", "Lock now", "Open eusafe", "Quit eusafe"]
pressable = lambda line: shell(f"!!{one('eusafe')}.menu._getMenuItems().find(i => i.label?.text === '{line}')?.reactive")
menu_line("Find a login…"); check("the menu: Find a login… and Lock now; Find brings the panel", menus["eusafe"] == UNLOCKED and pressable("Lock now") and until(mine, 10), (menus, windows()))
key(0xff1b); time.sleep(0.8); menu_line("Open eusafe"); check("Open eusafe brings its window", until(lambda: any(w["at"][2] != 440 for w in seen("eusafe")), 15), windows()); time.sleep(1.5)
asked = {}


def allow():
    try:
        c = socket.socket(socket.AF_UNIX); c.settimeout(60); c.connect(RUN + "/eusafe/agent.sock")
        c.sendall(b'{"op":"pair","name":"a made-up browser"}\n'); asked["answer"] = c.recv(65536).decode(); c.close()
    except Exception as e: asked["answer"] = "failed: %r" % e


t = threading.Thread(target=allow, daemon=True); t.start()
check("a program asks: the question in the panel, in front", until(lambda: front() == "eusafe asks", 20) and mine(), (front(), windows())); time.sleep(1.2); shot("8-asks")
tap(300, 900); time.sleep(1.5); check("clicking away does not answer it", mine() and not asked, (asked, windows()))
shell("global.get_window_actors().map(a => a.meta_window).filter(w => w.get_title() === 'eusafe asks').forEach(w => w.delete(global.get_current_time()))"); t.join(20)
check("the window manager's close is a no", '"declined"' in asked.get("answer", ""), asked); time.sleep(1)
check("the panel is gone and eusafe's window as it was", not mine() and len(seen("eusafe")) == 1, windows())
close("eusafe"); until(lambda: not seen("eusafe"), 10); time.sleep(1)

# ── locked: a command wants a secret. The unlock in the panel, then its question there; no window ──
ask("eusafe", op="toggle-lock"); until(lambda: said() == "locked", 10); time.sleep(1)
g = subprocess.Popen([f"{OPT}/eusafe/bin/eusafe", "--get", "Made-up Bank"], stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
came = until(lambda: front() == "Unlock eusafe", 20); time.sleep(1); shot("9-asked-locked")
for line in (2, 3): menu_press(line)      # (Unlock… pressed by another program while the unlock stands for the command: the panel still goes after it, below)
check("a command asks while locked: the unlock in the panel, no window", came and mine() and len(seen("eusafe")) == 1, windows())
if g.poll() is None or came: typed(PASS, title=None); until(lambda: said() == "unlocked", 30)
if g.poll() is not None:
    print("note   the first call ended while locked:", g.communicate()); g = subprocess.Popen([f"{OPT}/eusafe/bin/eusafe", "--get", "Made-up Bank"], stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
check("then its question, in the panel", until(lambda: front() == "eusafe asks" and mine(), 20), (front(), windows())); time.sleep(1.2); shot("10-secret")
shell("global.get_window_actors().map(a => a.meta_window).filter(w => w.get_title() === 'eusafe asks').forEach(w => w.delete(global.get_current_time()))")
out, err = g.communicate(timeout=30); check("closed, the command gets nothing", "s3cret" not in out + err, (out, err))
time.sleep(1); check("and nothing of eusafe is on the screen", until(lambda: not seen("eusafe"), 5), windows())
# the panel's own Lock: the button at its foot, on the left
tap(*spot("eusafe")); until(mine, 10); time.sleep(1.5); x0, y0, w0, h0 = shell("(() => { const w = global.get_window_actors().map(a => a.meta_window).find(w => w.get_title() === 'eusafe'); const r = w.get_frame_rect(); return [r.x, r.y, r.width, r.height]; })()")
print("panel  ", x0, y0, w0, h0); LOCKAT = os.environ.get("EUT_LOCK_Y")
for y in range(300, 420, 9):
    if said() == "locked": break
    tap(x0 + 50, y0 + y); time.sleep(0.15)
    if not mine(): break
check("Lock locks at once and the panel is gone", until(lambda: said() == "locked", 8) and not mine(), (said(), windows())); shot("11-after-lock")
a = ask("eusafe", op="quit"); check("eusafe ends", ended(p, "eusafe"), a)
print("--- eusafe's own lines"); print(open(f"{OUT}/eusafe.log").read()[-1500:])

# ── euweather, on the same panel ──
p = start("euweather", "--hidden"); check("euweather in the tray", until(lambda: any("euweather" in i for i in icons()), 40), icons()); time.sleep(4)
opens("euweather", "euweather panel")
tap(*spot("euweather")); check("a click on its icon: its panel, under the icon", until(lambda: mine("euweather"), 10) and mine("euweather")[0]["at"][1] < 60, windows()); time.sleep(1); shot("12-euweather")
tap(400, 700); check("clicked away from, it is gone", until(lambda: not mine("euweather"), 5)); a = ask("euweather", op="quit"); ended(p, "euweather")
sys.exit(1 if bad else 0)
