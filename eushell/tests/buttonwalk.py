"""Run by run.sh (EUT_PLAY=buttonwalk) inside its private desktop: EUBROWSER'S EUSAFE BUTTON (T47, T85, docs/EUSAFE.md §14.63; Jim,
2027-01-01: "drops down from there if clicked (from there, not tray, if not pressed from tray)"). The packaged eusafe (XWayland), the
real engine (Wayland) with eubrowser's layer in a window that does not fill the screen, a toolbar as an older profile kept it, eushell,
two screens, a made-up vault. Every press is a real mouse's or key's; places are the desktop's own word for the windows.

  scripts/gb :eusafe-desktop:packageDeb :eusafe-desktop:test --tests '*SafeTrayTest*'
  EUT_PLAY=buttonwalk eushell/tests/run.sh [pictures' folder]"""
import json, os, signal
src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "fillwalk.py")).read()
head = src[:src.index("\n# ── 1 ·")]
# (an older profile: its toolbar was kept before there was a button)
old = '{"placements":{"nav-bar":["back-button","forward-button","stop-reload-button","urlbar-container","downloads-button","unified-extensions-button"],"TabsToolbar":["tabbrowser-tabs","new-tab-button","alltabs-button"]},"seen":["developer-button"],"dirtyAreaCache":["nav-bar","TabsToolbar"],"currentVersion":20,"newElementCount":2}'
head = head.replace('("eubrowser.tour.done", "true"),', '("eubrowser.tour.done", "true"), ("browser.uiCustomization.state", OLDBAR),')
OLDBAR = json.dumps(old)
exec(head)
shell("""global.eutLog = []; const say = (what, w) => global.eutLog.push([GLib.get_real_time() / 1000, what, String(w?.get_title?.() ?? '')]);
global.display.connect('notify::focus-window', () => say('keyboard', global.display.focus_window));
global.display.connect('window-created', (d, w) => { say('window', w); w.get_compositor_private()?.connect('first-frame', () => say('frame', w)); }); 1""".replace("\n", " "))
panel = lambda: next((w["at"] for w in windows() if w["app"] == "eusafe" and w["seen"] and w["at"][2] == 440), None)
kept = lambda: open(f"{HOME}/.config/eusafe/tray-panel").read() if os.path.exists(f"{HOME}/.config/eusafe/tray-panel") else ""
button = lambda: eb().get("button")
icon = lambda: shell(f"(() => {{ const a = {ICONS}.find(v => String(v._indicator.id).includes('eusafe')), [x, y] = a.get_transformed_position(); return [x + a.width / 2, y + a.height / 2]; }})()")
FIG = {}


def put(x, y, w, h):
    """eubrowser's window there, not filling the screen."""
    shell(f"global.get_window_actors().map(a => a.meta_window).filter(w => w.get_pid() == {browser()['pid']} && w.get_title()).forEach(w => {{ w.unmaximize(3); w.move_resize_frame(true, {x}, {y}, {w}, {h}); w.activate(global.get_current_time()); }}); 1")
    until(lambda: browser()["at"][:2] == [x, y], 10); time.sleep(1.5)


def press(name, at=None):
    """The button pressed (or [at]): eubrowser's first word and eusafe's panel, in milliseconds after it, by the desktop's clock."""
    time.sleep(0.5); x, y = at or spot(button()); mouse(x, y, times=0); time.sleep(0.6); shell("global.eutLog = []; 1")
    t = shell("(() => { const t = GLib.get_real_time() / 1000; for (const d of [1, 0]) global.eutMouse.notify_button(GLib.get_monotonic_time(), 1, d); return t; })()")
    until(panel, 20); until(lambda: "eusafe" in front(), 10); time.sleep(0.7)
    word = next((s - t for s in eb().get("said", []) if s >= t), None); drawn = next((e[0] - t for e in shell("global.eutLog") if e[1] in ("frame", "keyboard") and "eusafe" in e[2]), None)
    FIG.setdefault(name, []).append((word and round(word), drawn and round(drawn))); return panel()


def under(name, p, box=None):
    """[p], eusafe's panel, drops down from the button: its right edge the button's, its top at the button's foot. Or from a login box: its left edge."""
    if not p: return check(name, False, windows())
    b, w = box or button(), browser()["at"]; foot = w[1] + b[1] + b[3]
    side = abs(p[0] - (w[0] + b[0])) if box else abs(p[0] + p[2] - (w[0] + b[0] + b[2]))
    check(f"{name} (from it: {side:.0f} aside, {p[1] - foot:.0f} below)", side <= 2 and -2 <= p[1] - foot <= 12, (p, b, w))


def unlocks(name):
    keys(PASS); ok = until(lambda: tray() == ["unlocked"], 30) and until(lambda: not panel(), 10)
    check(f"{name}: unlocked, the panel goes, and the page's logins drop down from the button with no other press", ok and until(lambda: row("Made-up Shop"), 15), (tray(), eb()))
    l, b = eb().get("panel"), button(); check(f"{name}: the list is at the button", bool(l) and abs(l[0] + l[2] - b[0] - b[2]) < 40 and abs(l[1] - b[1] - b[3]) < 24, (l, b))


def escape(): shell("for (const d of [1, 0]) global.eutKeys.notify_keyval(GLib.get_monotonic_time(), 0xff1b, d); 1"); time.sleep(0.8)
def lock(): ask("eusafe", op="toggle-lock"); until(lambda: tray() == ["locked"], 10); time.sleep(1)


put(150, 110, 1150, 760)
check("the button is in the toolbar of a profile whose toolbar was kept before it", bool(button()) and button()[2] > 10, eb()); print("button ", button(), browser()["at"])

# ── 1 · eusafe not running ──
check("eusafe is not running", not eusafes()); p = press("not running"); shot("1-not-running"); under("eusafe not running: pressed, its unlock drops down from the button", p)
check("it is eusafe's own window, saying so, and asks there", "eusafe" in front() and not any("assphrase" in r["text"] for r in eb().get("rows", [])), front())
unlocks("not running"); shot("1-list"); time.sleep(3); check("the button shows it unlocked", eb().get("lamp") == "unlocked", eb().get("lamp")); escape()
mouse(600, 600, times=0); time.sleep(1); shot("2-button-unlocked")
before = kept(); print("kept   ", repr(before))

# ── 2 · locked, over and over, the window elsewhere each time, the other screen too ──
for n, place in enumerate(((150, 110, 1150, 760), (420, 60, 1100, 800), (1700, 90, 1100, 650))):
    lock(); check(f"at {place[:2]}: locked elsewhere with eubrowser in front and nothing pressed, the button shows it", until(lambda: eb().get("lamp") == "locked", 4), eb().get("lamp"))
    put(*place); mouse(place[0] + 300, place[1] + 400, times=0); time.sleep(1); shot(f"3-button-locked-{n}")
    p = press("locked"); shot(f"3-unlock-{n}"); under(f"at {place[:2]}: locked, pressed: the unlock drops down from the button", p); unlocks(f"at {place[:2]}"); time.sleep(0.6); shot(f"3-list-{n}"); escape()
put(150, 110, 1150, 760)

# ── 3 · Ctrl+\\, the pointer elsewhere; "Unlock to fill" in a login box ──
lock(); mouse(500, 700, times=0)
shell("for (const [k, d] of [[0xffe3, 1], [0x5c, 1], [0x5c, 0], [0xffe3, 0]]) global.eutKeys.notify_keyval(GLib.get_monotonic_time(), k, d); 1")
until(panel, 10); time.sleep(1); shot("4-key"); under("Ctrl+\\: the unlock drops down from the button", panel()); unlocks("Ctrl+\\"); escape()
lock(); go("/login"); time.sleep(1.5); field("user"); r = until(lambda: row("Unlock to fill"), 12); time.sleep(0.8)
p = press("box", at=spot(r["at"])); shot("5-box"); pg = eb()["page"]; under("\u201cUnlock to fill\u201d: the unlock drops down at the login box", p, box=[pg[0] + 60, pg[1] + 60, 200, 30])
keys(PASS); check("and the login is offered under the box", until(lambda: row("Made-up Shop"), 20), eb()); shot("5-list"); escape()

# ── 4 · the tray's own: as it was ──
check("nothing of it was kept as the tray's place", kept() == before, (before, kept()))
mouse(*icon()); until(panel, 10); time.sleep(1.2); shot("6-tray"); p, (ix, iy) = panel(), icon()
check("the tray icon pressed: the panel at the tray", bool(p) and p[0] <= ix <= p[0] + 440 and p[1] < 60, (p, ix, iy))
# dragged away, it is at the button for the button all the same, and where it was put for the tray
g = (p[0] + 220, p[1] + 8); mouse(*g, times=0); shell("global.eutMouse.notify_button(GLib.get_monotonic_time(), 1, 1); 1")
for n in range(1, 9): shell(f"global.eutMouse.notify_absolute_motion(GLib.get_monotonic_time(), {g[0] - 50 * n}, {g[1] + 40 * n}); 1"); time.sleep(0.15)
shell("global.eutMouse.notify_button(GLib.get_monotonic_time(), 1, 0); 1"); time.sleep(1.5); put_at, kept_at = panel(), kept(); escape(); escape()
lock(); p = press("locked"); under("the tray's panel dragged elsewhere before: from the button it still drops down there", p); shot("7-after-drag"); unlocks("after a drag"); escape()
check("and where it was dragged to is kept", kept() == kept_at and "corner" in kept_at, (kept_at, kept()))
mouse(*icon()); until(panel, 10); time.sleep(1); check("the tray icon: where it was dragged to", panel() and put_at and panel()[:2] == put_at[:2], (put_at, panel())); shot("7-tray-dragged"); escape(); escape()

# ── 5 · eusafe hangs: the press is answered all the same ──
pid = eusafes()[0]; time.sleep(1); x, y = spot(button()); mouse(x, y, times=0); time.sleep(0.8); os.kill(pid, signal.SIGSTOP)
t = shell("(() => { const t = GLib.get_real_time() / 1000; for (const d of [1, 0]) global.eutMouse.notify_button(GLib.get_monotonic_time(), 1, d); return t; })()"); time.sleep(1); shot("8-hangs")
word = next((s - t for s in eb().get("said", []) if s >= t), None); text = eb().get("text"); os.kill(pid, signal.SIGCONT)
check(f"eusafe does not answer: a word at the button after {word and round(word)} ms", bool(word) and word < 200 and "Asking eusafe" in (text or ""), (word, text))
check("and the list once it does", until(lambda: row("Made-up Shop"), 10), eb())
for k, v in FIG.items(): print(f"FIGURE {k}: press to eubrowser's word, to eusafe's panel (ms): {v}")
ask("eusafe", op="quit"); check("eusafe ends", until(lambda: not eusafes(), 25), eusafes())
print(open(f"{OUT}/eusafe.log").read()[-1500:])
sys.exit(1 if bad else 0)
