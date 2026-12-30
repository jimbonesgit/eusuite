"""Run by run.sh (EUT_PLAY=closes) inside its private desktop, with Ubuntu's own tray extension: CLOSING A WINDOW CLOSES THE
APP (docs/FAMILY_UI.md §22; Jim, 2026-12-23). eumessages and eusafe as packaged, in an empty home: closing quits; with the
tray chosen and the icon there, closing goes to the tray, whose menu opens and quits; the tray gone, the window comes back;
the old default is nobody's choice (off, and said until put away), a choice of their own becomes the icon; asked to quit on its socket, it ends itself.
eusafe (docs/EUSAFE.md §14.35) is in the tray for as long as it runs, and its icon says locked or unlocked: with a made-up vault,
Unlock… brings the small box, a wrong passphrase stays locked, the right one unlocks with no window, Lock now locks,
`--toggle-lock` locks and asks, and a passphrase sent with the socket's word opens nothing."""
import os, sys
src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "tabs.py")).read()
exec(src[:src.index("\ndef inside(")])   # (check, ask, shell, windows, until, shot: the same as the tabs' play)

EXT = "ubuntu-appindicators@ubuntu.com"
REPO = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
ICONS = "Object.entries(Main.panel.statusArea).filter(([k, v]) => k.startsWith('appindicator') && v._indicator).map(([k, v]) => v)"
icons = lambda: [str(i) for i in (shell(f"{ICONS}.map(v => v._indicator.id)") or [])]
one = lambda app: f"{ICONS}.find(v => String(v._indicator.id).includes('{app}'))"
words = lambda app: [w for w in (shell(f"{one(app)}.menu._getMenuItems().map(i => i.label?.text ?? '')") or []) if w]


def click(what, button=1):
    x, y = shell(f"(() => {{ const a = {what}, [x, y] = a.get_transformed_position(); return [x + a.width / 2, y + a.height / 2]; }})()")
    shell("global.eutMouse ??= global.stage.context.get_backend().get_default_seat().create_virtual_device(0)"); time.sleep(0.5)
    shell(f"global.eutMouse.notify_absolute_motion(GLib.get_monotonic_time(), {x}, {y})"); time.sleep(0.4)
    for down in (1, 0): shell(f"global.eutMouse.notify_button(GLib.get_monotonic_time(), {button}, {down})"); time.sleep(0.1)
    time.sleep(1.2)


def press(app, line):
    """A real click of a mouse on the app's icon, then on the line of its menu. The click on the icon is made again if the
    menu did not open (the shell's overview, when it is up, takes the first click to itself)."""
    for _ in range(3):
        shell("Main.overview.hide()"); time.sleep(0.8)
        click(one(app), 3)   # (the right button: a left click on a family icon is the program's own panel, eushell's tray.js)
        if shell(f"{one(app)}.menu.isOpen"): break
    menus[app] = words(app)   # (what the menu says, read while the click has it open)
    click(f"{one(app)}.menu._getMenuItems().find(i => i.label?.text === '{line}')")


menus = {}
seen = lambda app: [w for w in windows() if w["app"] == app and w["seen"]]
running = lambda app: subprocess.run(["pgrep", "-f", f"^{OPT}/{app}/"], capture_output=True, text=True).stdout.split()


def close(app):
    """The window's own close, as its ✕ asks it."""
    for w in seen(app):
        shell(f"global.get_window_actors().map(a => a.meta_window).filter(w => w.get_pid() == {w['pid']}).forEach(w => w.delete(global.get_current_time()))")


def start(app, *args):
    return subprocess.Popen([f"{OPT}/{app}/bin/{app}", *args], stdout=open(f"{OUT}/{app}.log", "a"), stderr=subprocess.STDOUT, start_new_session=True)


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

# ── 6 · eusafe, someone new: its icon is in the tray for as long as it runs; closing goes there; with no tray closing quits ──
def sni(app):
    """The bus name of [app]'s tray item, asked of the play's own bus."""
    names = subprocess.run(["gdbus", "call", "--session", "--dest", "org.freedesktop.DBus", "--object-path", "/org/freedesktop/DBus", "--method", "org.freedesktop.DBus.ListNames"], capture_output=True, text=True).stdout
    for n in [x.strip("' ") for x in names.strip("()[],\n").split(",") if "StatusNotifierItem-" in x]:
        if f"'{app}'" in prop(n, "Id"): return n


def prop(name, what):
    return subprocess.run(["gdbus", "call", "--session", "--dest", name, "--object-path", "/StatusNotifierItem", "--method", "org.freedesktop.DBus.Properties.Get", "org.kde.StatusNotifierItem", what], capture_output=True, text=True).stdout


tip = lambda: prop(sni("eusafe") or "none", "ToolTip")
picture = lambda: hash(prop(sni("eusafe") or "none", "IconPixmap"))
titled = lambda t: [w for w in seen("eusafe") if w["title"] == t]
box = lambda: titled("Unlock eusafe")
told = lambda: open(f"{HOME}/.config/eusafe/tray-told").read().strip()


def typed(text, enter=True, title="Unlock eusafe"):
    """Real keys, one by one, into whatever has the keyboard in the window titled [title] (brought to the front first;
    with no title, into whatever has the keyboard now, nothing brought anywhere)."""
    if title: shell(f"global.get_window_actors().map(a => a.meta_window).filter(w => w.get_title() === '{title}').forEach(w => w.activate(global.get_current_time()))"); time.sleep(1.5)
    shell("global.eutKeys ??= global.stage.context.get_backend().get_default_seat().create_virtual_device(1)"); time.sleep(0.3)
    for k in [ord(c) for c in text] + ([0xff0d] if enter else []):
        for down in (1, 0): shell(f"global.eutKeys.notify_keyval(GLib.get_monotonic_time(), {k}, {down})"); time.sleep(0.04)
    time.sleep(0.5)


LOCKED, UNLOCKED = ["eusafe is locked", "Find a login…", "Unlock…", "Open eusafe", "Quit eusafe"], ["eusafe is unlocked", "Find a login…", "Lock now", "Open eusafe", "Quit eusafe"]
said = lambda: "unlocked" if "eusafe: unlocked" in tip() else "locked" if "eusafe: locked" in tip() else tip()


def menu():
    """The menu as a person finds it: opened by a click, read, closed. (The tray extension brings a menu up to date when it
    is opened, not before; read closed it is one state behind.)"""
    for _ in range(3):
        shell("Main.overview.hide()"); time.sleep(0.6)
        click(one("eusafe"), 3)
        if shell(f"{one('eusafe')}.menu.isOpen"): break
    time.sleep(1); w = words("eusafe"); shell(f"{one('eusafe')}.menu.close()"); time.sleep(0.6)
    return w


p = start("eusafe")
check("eusafe opens its window, and its icon is in the tray with nothing switched on", until(lambda: titled("eusafe") and any("eusafe" in i for i in icons()), 40), icons())
time.sleep(3); shot("6-eusafe-new")
check("no vault yet: the menu says so and offers only Open and Quit", menu() == ["eusafe has no vault on this computer yet", "Open eusafe", "Quit eusafe"], menu())
check("someone new is told nothing about a change", told() == "new", told())
close("eusafe")
check("closing puts the window away and eusafe goes on, in the tray", until(lambda: not seen("eusafe"), 10) and p.poll() is None, windows())
h = ask("eusafe", op="hello")
check("it says: no window, in the tray, and it knows the key's word", h.get("window") is False and h.get("tray") is True and "toggle-lock" in h.get("offers", []), h)
press("eusafe", "Open eusafe")
check("Open brings the window back", until(lambda: titled("eusafe"), 15), windows())
time.sleep(2); close("eusafe"); until(lambda: not seen("eusafe"), 10)
shell(f"Main.extensionManager.disableExtension('{EXT}')")
check("the tray gone, eusafe's window comes back", until(lambda: titled("eusafe"), 20), windows())
time.sleep(2); close("eusafe")
check("and with no tray, closing quits", ended(p, "eusafe"), running("eusafe"))


# QUIT WITHOUT AN UNLOCK, from the window itself (docs/EUSAFE.md §14.52; Jim, 2026-12-25), here where no tray shows
def ctrl_q(title):
    """Ctrl+Q, by real keys, in the window titled [title]."""
    typed("", enter=False, title=title)
    for k, down in ((0xffe3, 1), (ord("q"), 1), (ord("q"), 0), (0xffe3, 0)): shell(f"global.eutKeys.notify_keyval(GLib.get_monotonic_time(), {k}, {down})"); time.sleep(0.05)


def quit_line(title):
    """A mouse's click on "Quit eusafe" under the page: in the middle, at the foot of the window."""
    typed("", enter=False, title=title)
    x, y = shell(f"(() => {{ const r = global.get_window_actors().map(a => a.meta_window).find(w => w.get_title() === '{title}').get_frame_rect(); return [r.x + r.width / 2, r.y + r.height - 30]; }})()")
    shell("global.eutMouse ??= global.stage.context.get_backend().get_default_seat().create_virtual_device(0)"); time.sleep(0.5)
    shell(f"global.eutMouse.notify_absolute_motion(GLib.get_monotonic_time(), {x}, {y})"); time.sleep(0.4)
    for down in (1, 0): shell(f"global.eutMouse.notify_button(GLib.get_monotonic_time(), 1, {down})"); time.sleep(0.1)


for how, act in (("Quit eusafe under the first page", quit_line), ("Ctrl+Q on the first page", ctrl_q)):
    p = start("eusafe"); until(lambda: titled("eusafe"), 40); time.sleep(3); shot("6-quit-" + act.__name__); act("eusafe")
    check(f"no vault and no tray: {how} ends eusafe", ended(p, "eusafe"), running("eusafe"))
shell(f"Main.extensionManager.enableExtension('{EXT}')"); time.sleep(3)

# ── 7 · eusafe with a vault (made up by SafeTrayTest.aMadeUpVaultForThePlay): locked and unlocked in the tray, the small box, the key's command ──
VAULT, PASS = f"{REPO}/eusafe-desktop/build/eu-play/eusafe-home", "madeup4821play"
if not check("the made-up vault is built (scripts/gb :eusafe-desktop:test --tests '*SafeTrayTest*')", os.path.isfile(f"{VAULT}/.config/eusafe/device.json")):
    sys.exit(1)
subprocess.run(["rm", "-rf", f"{HOME}/.config/eusafe", f"{HOME}/.local/share/eusafe"])
subprocess.run(["cp", "-r", f"{VAULT}/.config/eusafe", f"{HOME}/.config/eusafe"]); subprocess.run(["cp", "-r", f"{VAULT}/.local/share/eusafe", f"{HOME}/.local/share/eusafe"])
p = start("eusafe")
check("started: its window (the locked page) and its icon", until(lambda: titled("eusafe") and any("eusafe" in i for i in icons()), 40), icons())
# (docs/EUSAFE.md §14.35, the fourth read: a crash writes nothing of eusafe's memory to a file. The kernel's own word for the process.)
core = [l.split() for w in titled("eusafe") for l in open(f"/proc/{w['pid']}/limits") if l.startswith("Max core file size")]
check("the packaged eusafe's limit for a core file is one byte, soft and hard", bool(core) and all(c[4:6] == ["1", "1"] for c in core), core)
time.sleep(4); shot("7-locked-and-told")
check("the icon says locked: the menu's first line, Unlock…, Open, Quit", menu() == LOCKED, menu())
check("and its tooltip says the same", "eusafe: locked" in tip(), tip())
lockedPicture = picture()
check("someone who had eusafe before is told what closing does now, until they put it away", told() == "due", told())
close("eusafe")
check("closing keeps it in the tray, locked", until(lambda: not seen("eusafe"), 10) and p.poll() is None and said() == "locked", windows())
check("still to be told (not said and gone)", told() == "due", told())
press("eusafe", "Unlock…")
check("Unlock… brings up the small box, titled as eusafe's, and not the whole window", until(box, 15) and not titled("eusafe"), windows())
time.sleep(1); shot("7-box")
typed("notthepassphrase")
time.sleep(4)
check("a wrong passphrase stays locked, the box still there", said() == "locked" and box(), said())
shot("7-box-wrong")
typed(PASS)
check("the right one unlocks: the icon says unlocked, and its picture is another", until(lambda: said() == "unlocked", 30) and picture() != lockedPicture, said())
# (opened by the person, the panel stays and finds logins now: Escape puts it away, T33)
time.sleep(1); shell("for (const d of [1, 0]) global.eutKeys.notify_keyval(GLib.get_monotonic_time(), 0xff1b, d)")
check("the box goes, and no window of eusafe's is on screen", until(lambda: not seen("eusafe"), 10), windows())
time.sleep(1); shot("7-unlocked")
check("its menu says unlocked and offers Lock now", menu() == UNLOCKED, menu())
press("eusafe", "Lock now")
check("Lock now locks at once: the icon says locked and its picture is the locked one again", until(lambda: said() == "locked" and picture() == lockedPicture, 15), said())
check("its menu says locked again, and there is no window", menu() == LOCKED and not seen("eusafe"), windows())
# the key's command
r = subprocess.run([f"{OPT}/eusafe/bin/eusafe", "--toggle-lock"], capture_output=True, text=True, timeout=30)
check("--toggle-lock, locked: it asks for the passphrase in the box", "asks for the passphrase" in r.stdout and until(box, 15), r.stdout + r.stderr)
a = ask("eusafe", op="toggle-lock", passphrase=PASS, secret=PASS, unlock=True)
time.sleep(2)
check("the right passphrase sent WITH the word opens nothing: only typing into the box does", a.get("did") == "asks for the passphrase" and said() == "locked" and sorted(a) == ["did", "ok"], a)
typed(PASS)
if not check("typed into the box, it unlocks", until(lambda: said() == "unlocked", 30) and until(lambda: not box(), 10), said()): shot("7-box-second-wrong")
r = subprocess.run([f"{OPT}/eusafe/bin/eusafe", "--toggle-lock"], capture_output=True, text=True, timeout=30)
check("--toggle-lock, unlocked: it locks, and no box", "eusafe: locked" in r.stdout and until(lambda: said() == "locked", 15) and not box(), r.stdout + r.stderr)
press("eusafe", "Open eusafe")
check("Open eusafe brings the window (its locked page)", until(lambda: titled("eusafe"), 15), windows())
press("eusafe", "Unlock…")
time.sleep(2)
check("with the window up, Unlock… is the panel at the tray all the same (T33)", titled("eusafe") and box(), windows())
shell("for (const d of [1, 0]) global.eutKeys.notify_keyval(GLib.get_monotonic_time(), 0xff1b, d)"); time.sleep(1)
typed(PASS, title="eusafe")
check("and the caret is still in that page's field: the passphrase typed there unlocks", until(lambda: said() == "unlocked", 30), said())
time.sleep(2); shot("7-open-window")
close("eusafe")
# (nothing reaches this eusafe from outside: no filling, no SSH agent, no terminal command. Closing then locks, unless the person chose
# otherwise, Jim 2026-12-24; with one of them on it stays as it was, which section 8 runs with the terminal command on)
check("closing the window keeps it in the tray, and with nothing switched on that reaches it, locked", until(lambda: not seen("eusafe"), 10) and p.poll() is None and until(lambda: said() == "locked", 10), said())
press("eusafe", "Quit eusafe")
check("Quit in the tray ends eusafe: no process is left", ended(p, "eusafe"), running("eusafe"))
# quit while LOCKED, with no tray: the line under the locked page, Ctrl+Q, and Ctrl+Q while the passphrase is being worked out; then the small box
shell(f"Main.extensionManager.disableExtension('{EXT}')"); time.sleep(2)
for how, act in (("Quit eusafe under the locked page", lambda: quit_line("eusafe")), ("Ctrl+Q on the locked page", lambda: ctrl_q("eusafe")),
                 ("Ctrl+Q right after the passphrase was entered", lambda: (typed(PASS, title="eusafe"), ctrl_q(None)))):
    p = start("eusafe"); until(lambda: titled("eusafe"), 40); time.sleep(3); shot("7-quit-locked"); act()
    check(f"locked and no tray: {how} ends eusafe, and nothing asked for the unlock", ended(p, "eusafe"), running("eusafe"))
shell(f"Main.extensionManager.enableExtension('{EXT}')"); time.sleep(3)
p = start("eusafe", "--toggle-lock"); until(box, 40); time.sleep(2); shot("7-quit-box"); ctrl_q("Unlock eusafe")
check("Ctrl+Q in the small unlock box ends eusafe", ended(p, "eusafe"), running("eusafe"))
# none running: the key's command starts it in the tray, locked, with the box
p = start("eusafe", "--toggle-lock")
check("--toggle-lock with no eusafe running: in the tray, locked, the box up, no window", until(lambda: box() and any("eusafe" in i for i in icons()), 40) and not titled("eusafe") and until(lambda: said() == "locked", 10), windows())
a = ask("eusafe", op="quit")
check("asked to quit on its socket, it ends itself", a.get("ok") is True and ended(p, "eusafe"), a)

# ── 8 · a question for the person comes to the FRONT, over what they were doing, in a small window of its own; and eusafe
#        never comes forward for what needs nothing from them (Jim, 2026-12-23) ──
front = lambda: shell("global.display.focus_window ? global.display.focus_window.get_title() : ''") or ""


def bring(app):
    for w in seen(app):
        shell(f"global.get_window_actors().map(a => a.meta_window).filter(w => w.get_pid() == {w['pid']}).forEach(w => w.activate(global.get_current_time()))")
    time.sleep(1.5)


def get():
    """The terminal command asking for the made-up entry's password, as a program other than eusafe's window."""
    return subprocess.Popen([f"{OPT}/eusafe/bin/eusafe", "--get", "Made-up Bank"], stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)


def answer(g):
    try: return g.communicate(timeout=30)
    except subprocess.TimeoutExpired: g.kill(); return ("", "the command never ended")


# WHAT EUSAFE KEEPS ABOUT OTHER PROGRAMS COUNTS ONLY UNDER ITS OWN SEAL (docs/EUSAFE.md §14.35, the fourth read). The switch
# written into the file by hand, as this play did until 2026-12-24 and as any program of the account can: locked, nothing
# can be checked and nothing is given; unlocked, none of it is believed and all of it is off again, sealed.
KEPT, DOOR = f"{HOME}/.config/eusafe/bridge.json", os.environ["XDG_RUNTIME_DIR"] + "/eusafe/cli.sock"
import json
kept = lambda: json.loads(open(KEPT).read())
open(KEPT, "w").write('{"terminal": true}'); os.chmod(KEPT, 0o600)
p = start("eusafe")
until(lambda: titled("eusafe") and any("eusafe" in i for i in icons()), 40); time.sleep(3); close("eusafe"); until(lambda: not seen("eusafe"), 15)
check("a switch written into eusafe's settings from outside: while locked its door is there (and gives nothing)", until(lambda: os.path.exists(DOOR), 10) and said() == "locked", sorted(os.listdir(os.path.dirname(DOOR))))
press("eusafe", "Unlock…"); until(box, 15); typed(PASS)
check("unlocked", until(lambda: said() == "unlocked", 30), said())
check("the switch is not believed: off again, the file sealed by eusafe, the door gone", until(lambda: kept().get("seal") and not kept().get("terminal") and not os.path.exists(DOOR), 20), open(KEPT).read())
a = ask("eusafe", op="quit")
check("asked to quit, eusafe ends", a.get("ok") is True and ended(p, "eusafe"), a)
# AN OLDER WRITING OF EUSAFE'S OWN, PUT BACK, IS NOT BELIEVED EITHER (docs/EUSAFE.md §14.49, the fifth read, 2026-12-25):
# the file eusafe itself sealed with the command on, before the writing above. Its seal is good; its count is behind
# the one this vault keeps, so every switch goes off again and eusafe says so.
subprocess.run(["cp", f"{VAULT}/.config/eusafe/bridge-terminal.json", KEPT]); os.chmod(KEPT, 0o600)
older = kept().get("n")
p = start("eusafe")
until(lambda: titled("eusafe") and any("eusafe" in i for i in icons()), 40); time.sleep(3); close("eusafe"); until(lambda: not seen("eusafe"), 15)
press("eusafe", "Unlock…"); until(box, 15); typed(PASS)
check("unlocked", until(lambda: said() == "unlocked", 30), said())
check("an older file of eusafe's own, put back, is not believed: the command off, the door gone, sealed with a later count",
      until(lambda: kept().get("seal") and not kept().get("terminal") and not os.path.exists(DOOR) and kept().get("n", 0) > (older or 0), 20), (older, open(KEPT).read()))
a = ask("eusafe", op="quit")
check("asked to quit, eusafe ends", a.get("ok") is True and ended(p, "eusafe"), a)
# The terminal command as eusafe itself switched it on, under this vault's seal (SafeTrayTest.aMadeUpVaultForThePlay): the
# made-up home as that test left it, new, with the file it sealed last in its place (since 2026-12-25 the home above
# has counted past that file, as it should).
subprocess.run(["rm", "-rf", f"{HOME}/.config/eusafe", f"{HOME}/.local/share/eusafe"])
subprocess.run(["cp", "-r", f"{VAULT}/.config/eusafe", f"{HOME}/.config/eusafe"]); subprocess.run(["cp", "-r", f"{VAULT}/.local/share/eusafe", f"{HOME}/.local/share/eusafe"])
os.rename(f"{HOME}/.config/eusafe/bridge-terminal.json", KEPT); os.chmod(KEPT, 0o600)
p = start("eusafe")
until(lambda: titled("eusafe") and any("eusafe" in i for i in icons()), 40); time.sleep(3); close("eusafe")
check("eusafe in the tray, locked, its window closed, the terminal command switched on", until(lambda: not seen("eusafe"), 15) and p.poll() is None and until(lambda: said() == "locked", 15), windows())
q = start("eumessages")
check("another program's window is in front and has the keyboard", until(lambda: seen("eumessages"), 40) and (bring("eumessages") or True) and front() and "eusafe" not in front(), front())
other = front()
# another program asks eusafe to ask (the key's word, as any program may say it): the small box, in FRONT, with the keyboard
a = ask("eusafe", op="toggle-lock")
check("asked to unlock by another program while a window of that program has the keyboard: the small unlock box comes to the FRONT and takes it", a.get("did") == "asks for the passphrase" and until(lambda: front() == "Unlock eusafe", 20) and not titled("eusafe"), (a, front()))
time.sleep(1); shot("8-unlock-in-front")
typed(PASS, title=None)
check("typed with nothing brought forward by hand, it unlocks", until(lambda: said() == "unlocked", 30), said())
check("the box goes, and no window of eusafe's stays in the way", until(lambda: not seen("eusafe"), 10), windows())
# a question: a browser asks to be allowed (eusafe's agent socket, as eubrowser asks it)
bring("eumessages")
import socket, threading
asked = {}


def allow():
    try:
        c = socket.socket(socket.AF_UNIX); c.settimeout(60); c.connect(os.environ["XDG_RUNTIME_DIR"] + "/eusafe/agent.sock")
        c.sendall(b'{"op":"pair","name":"a made-up browser"}\n'); asked["answer"] = c.recv(65536).decode(); c.close()
    except Exception as e: asked["answer"] = "failed: %r" % e


t = threading.Thread(target=allow, daemon=True); t.start()
check("a program asks to be allowed: the question comes to the FRONT, in a small window of its own, not the whole eusafe window", until(lambda: front() == "eusafe asks", 20) and not titled("eusafe"), (front(), asked))
time.sleep(1); shot("8-ask-in-front")
close("eusafe"); t.join(30)
check("its ✕ answers no: the program is told declined and gets no token", '"declined"' in asked.get("answer", "") and "token" not in asked.get("answer", ""), asked)
check("the question's window is gone", until(lambda: not seen("eusafe"), 10), windows())
# the terminal command's question (until 2026-12-24 the packed Java lacked jdk.net, the door let nobody in, and this was only a note)
bring("eumessages")
g = get()
if until(lambda: front() == "eusafe asks", 20):
    check("a command asks for a secret: its question is in front too", not titled("eusafe"), front())
    close("eusafe"); out, err = answer(g)
    check("closed, the command gets nothing", g.returncode == 1 and "made-up-s3cret" not in out + err and out.strip() == "", (g.returncode, out, err))
else:
    out, err = answer(g)
    # why: what the door's socket itself says to a plain connection, and what is in eusafe's folder
    try:
        c = socket.socket(socket.AF_UNIX); c.settimeout(8); c.connect(os.environ["XDG_RUNTIME_DIR"] + "/eusafe/cli.sock")
        c.sendall(b'{"get":"nothing of that name","field":""}\n'); why = "the door said %r" % c.recv(4096)
    except Exception as e: why = "the door: %r" % e
    print("why   ", why, sorted(os.listdir(os.environ["XDG_RUNTIME_DIR"] + "/eusafe")), subprocess.run(["id"], capture_output=True, text=True).stdout.strip())
    check("a command asks for a secret: its question is in front too (the packed Java can ask who is there, module jdk.net)", False, (g.returncode, err.strip(), why))
    check("and nothing was given to it", "made-up-s3cret" not in out + err and out.strip() == "", (out, err))
bring("eumessages")
a = ask("eusafe", op="toggle-lock"); time.sleep(3)
check("locking needs nothing from the person: eusafe locks and nothing of its comes forward", a.get("did") == "locked" and said() == "locked" and not seen("eusafe") and front() == other, (a, front()))
a = ask("eusafe", op="quit")
check("asked to quit, eusafe ends", a.get("ok") is True and ended(p, "eusafe"), a)
a = ask("eumessages", op="quit"); ended(q, "eumessages")
for app in ("eumessages", "eusafe"):
    print(f"--- {app}'s own lines"); print(open(f"{OUT}/{app}.log").read()[-1200:])
sys.exit(1 if bad else 0)
