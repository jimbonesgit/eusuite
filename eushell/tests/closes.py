"""Run by run.sh (EUT_PLAY=closes) inside its private desktop, with Ubuntu's own tray extension: CLOSING A WINDOW CLOSES THE
APP (docs/FAMILY_UI.md §22; Jim, 2026-12-23). eumessages and eusafe as packaged, in an empty home: closing quits; with the
tray chosen and the icon there, closing goes to the tray, whose menu opens and quits; the tray gone, the window comes back;
the old default is nobody's choice (off, and said until put away), a choice of their own becomes the icon; asked to quit on its socket, it ends itself."""
import os, sys
src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "tabs.py")).read()
exec(src[:src.index("\ndef inside(")])   # (check, ask, shell, windows, until, shot: the same as the tabs' play)

EXT = "ubuntu-appindicators@ubuntu.com"
ICONS = "Object.entries(Main.panel.statusArea).filter(([k, v]) => k.startsWith('appindicator') && v._indicator).map(([k, v]) => v)"
icons = lambda: [str(i) for i in (shell(f"{ICONS}.map(v => v._indicator.id)") or [])]
one = lambda app: f"{ICONS}.find(v => String(v._indicator.id).includes('{app}'))"
words = lambda app: [w for w in (shell(f"{one(app)}.menu._getMenuItems().map(i => i.label?.text ?? '')") or []) if w]


def click(what):
    x, y = shell(f"(() => {{ const a = {what}, [x, y] = a.get_transformed_position(); return [x + a.width / 2, y + a.height / 2]; }})()")
    shell("global.eutMouse ??= global.stage.context.get_backend().get_default_seat().create_virtual_device(0)"); time.sleep(0.5)
    shell(f"global.eutMouse.notify_absolute_motion(GLib.get_monotonic_time(), {x}, {y})"); time.sleep(0.4)
    for down in (1, 0): shell(f"global.eutMouse.notify_button(GLib.get_monotonic_time(), 1, {down})"); time.sleep(0.1)
    time.sleep(1.2)


def press(app, line):
    """A real click of a mouse on the app's icon, then on the line of its menu. The click on the icon is made again if the
    menu did not open (the shell's overview, when it is up, takes the first click to itself)."""
    for _ in range(3):
        shell("Main.overview.hide()"); time.sleep(0.8)
        click(one(app))
        if shell(f"{one(app)}.menu.isOpen"): break
    menus[app] = words(app)   # (what the menu says, read while the click has it open)
    click(f"{one(app)}.menu._getMenuItems().find(i => i.label?.text === '{line}')")


menus = {}
seen = lambda app: [w for w in windows() if w["app"] == app and w["seen"]]
running = lambda app: subprocess.run(["pgrep", "-f", f"^/opt/{app}/"], capture_output=True, text=True).stdout.split()


def close(app):
    """The window's own close, as its ✕ asks it."""
    for w in seen(app):
        shell(f"global.get_window_actors().map(a => a.meta_window).filter(w => w.get_pid() == {w['pid']}).forEach(w => w.delete(global.get_current_time()))")


def start(app, *args):
    return subprocess.Popen([f"/opt/{app}/bin/{app}", *args], stdout=open(f"{OUT}/{app}.log", "a"), stderr=subprocess.STDOUT, start_new_session=True)


def ended(p, app, seconds=20):
    return until(lambda: p.poll() is not None and not running(app), seconds)


def prefs(**kv):
    d = f"{HOME}/.local/share/eumessages"; os.makedirs(d, exist_ok=True)
    open(f"{d}/prefs.properties", "w").write("".join(f"{k.replace('_', '.')}={v}\n" for k, v in kv.items()))


kept = lambda: open(f"{HOME}/.local/share/eumessages/prefs.properties").read()

shell("Main.overview.hide()"); time.sleep(2)
shell(f"Main.extensionManager.enableExtension('{EXT}')"); time.sleep(3)

# ── 1 · someone new: closing the window quits, and nothing is in the tray ──
p = start("eumessages")
check("eumessages opens its window", until(lambda: seen("eumessages"), 40), windows())
time.sleep(3); shot("1-open")
check("someone who never chose has no tray icon", not any("eumessages" in i for i in icons()), icons())
h = ask("eumessages", op="hello")
check("it says it has a window and no tray icon, and can be asked to quit", h.get("window") is True and h.get("tray") is False and "quit" in h.get("offers", []), h)
close("eumessages")
check("closing the window ends eumessages: no process is left", ended(p, "eumessages"), running("eumessages"))
check("the switch stayed off", "tray=0" in kept(), kept())

# ── 2 · the tray chosen: closing goes to the tray; Open and Quit are in its menu ──
prefs(tray=1)
p = start("eumessages")
check("with the tray chosen its icon is in the tray", until(lambda: seen("eumessages") and any("eumessages" in i for i in icons()), 40), icons())
time.sleep(3); close("eumessages")
check("closing the window puts it away and eumessages goes on", until(lambda: not seen("eumessages"), 10) and p.poll() is None, windows())
time.sleep(8)
check("it stays away while the icon is there (the window is not brought back)", not seen("eumessages") and any("eumessages" in i for i in icons()), windows())
h = ask("eumessages", op="hello")
check("it says: no window, in the tray", h.get("window") is False and h.get("tray") is True, h)
press("eumessages", "Open eumessages")
check("its menu, opened by a click: Open eumessages, Quit eumessages", menus["eumessages"] == ["Open eumessages", "Quit eumessages"], menus["eumessages"])
if not check("Open brings the window back", until(lambda: seen("eumessages"), 15), windows()): shot("2-open-wrong")
time.sleep(2); shot("2-back")
close("eumessages"); until(lambda: not seen("eumessages"), 10)
press("eumessages", "Quit eumessages")
check("Quit in the tray ends eumessages: no process is left", ended(p, "eumessages"), running("eumessages"))

# ── 3 · the tray goes while it is out of sight: the window comes back, and closing then quits ──
p = start("eumessages")
until(lambda: seen("eumessages") and any("eumessages" in i for i in icons()), 40); time.sleep(3)
close("eumessages"); until(lambda: not seen("eumessages"), 10)
shell(f"Main.extensionManager.disableExtension('{EXT}')")
check("the tray gone, the window comes back by itself", until(lambda: seen("eumessages"), 20), windows())
time.sleep(2); close("eumessages")
check("and with no tray, closing quits whatever the switch says", ended(p, "eumessages"), running("eumessages"))

# ── 4 · started without a window (login) where there is no tray: the window opens; with the switch off too ──
prefs(tray=0)
p = start("eumessages", "--hidden")
check("--hidden with the switch off opens the window", until(lambda: seen("eumessages"), 40), windows())
close("eumessages"); check("and closing quits", ended(p, "eumessages"), running("eumessages"))
shell(f"Main.extensionManager.enableExtension('{EXT}')"); time.sleep(3)

# ── 5 · it went on unseen for them under the old default: no choice of theirs, so it is off; the window says so until put away ──
prefs(told_stays=1)
p = start("eumessages")
check("the old default is not a choice: the window opens, no tray icon", until(lambda: seen("eumessages"), 40) and not any("eumessages" in i for i in icons()), icons())
check("the switch is off, and what changed is still to be said", "tray=0" in kept() and "told.tray=due" in kept(), kept())
time.sleep(12); shot("5-changed")
check("the notice stays until put away (not said and gone)", "told.tray=due" in kept(), kept())
close("eumessages"); check("and closing quits", ended(p, "eumessages"), running("eumessages"))

# ── 5b · a choice of their own (the old switch set by hand): the icon in its place; asked to quit, it ends itself ──
prefs(stay=1)
p = start("eumessages", "--hidden")
check("started without a window, it is in the tray and shows none", until(lambda: any("eumessages" in i for i in icons()), 40) and not seen("eumessages"), icons())
check("their own setting became the tray switch", "tray=1" in kept() and "told.tray=due" in kept(), kept())
a = ask("eumessages", op="quit")
check("asked to quit on its socket (euinstaller's Quit and update), it says yes and ends itself", a.get("ok") is True and ended(p, "eumessages"), a)

# ── 6 · eusafe: closing quits; with eubrowser's filling on, it is in the tray, and Quit there ends it ──
p = start("eusafe")
check("eusafe opens its window", until(lambda: seen("eusafe"), 40), windows())
time.sleep(3)
check("with nothing switched on that needs it to stay, no tray icon", not any("eusafe" in i for i in icons()), icons())
close("eusafe"); check("closing the window ends eusafe", ended(p, "eusafe"), running("eusafe"))
os.makedirs(f"{HOME}/.config/eusafe", exist_ok=True); open(f"{HOME}/.config/eusafe/bridge.json", "w").write('{"enabled": true}')
p = start("eusafe")
check("with eubrowser's filling on, eusafe's icon is in the tray", until(lambda: seen("eusafe") and any("eusafe" in i for i in icons()), 40), icons())
time.sleep(3); shot("6-eusafe"); close("eusafe")
check("closing puts the window away and eusafe goes on, in the tray", until(lambda: not seen("eusafe"), 10) and p.poll() is None, windows())
press("eusafe", "Open eusafe")
check("its menu: Open eusafe, Quit eusafe; Open brings the window back", menus["eusafe"] == ["Open eusafe", "Quit eusafe"] and until(lambda: seen("eusafe"), 15), menus["eusafe"])
time.sleep(2); close("eusafe"); until(lambda: not seen("eusafe"), 10)
shell(f"Main.extensionManager.disableExtension('{EXT}')")
check("the tray gone, eusafe's window comes back", until(lambda: seen("eusafe"), 20), windows())
shell(f"Main.extensionManager.enableExtension('{EXT}')"); until(lambda: any("eusafe" in i for i in icons()), 20); time.sleep(2)
close("eusafe"); until(lambda: not seen("eusafe"), 10)
press("eusafe", "Quit eusafe")
check("Quit in the tray ends eusafe: no process is left", ended(p, "eusafe"), running("eusafe"))
for app in ("eumessages", "eusafe"):
    print(f"--- {app}'s own lines"); print(open(f"{OUT}/{app}.log").read()[-1200:])
sys.exit(1 if bad else 0)
