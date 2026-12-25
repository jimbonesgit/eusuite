"""Run by run.sh (EUT_PLAY=safesearch) inside its private desktop: EUSAFE'S LIST, ITS SEARCH AND THE WAY BETWEEN ITS PAGES,
IN THE REAL WINDOW (docs/EUSAFE.md §14.40; Jim, 2026-12-23: "first letter starts searching and rest get discarded. the
navigation is not smooth in clicks either"). eusafe as packaged, in an empty home, over a made-up vault of three hundred
logins (ListSearchFlowTest.aMadeUpVaultOfThreeHundredForThePlay), with real keys and a real mouse: a whole word typed into
home's search arrives whole, at a person's speed and all in one burst; Enter opens the first result, which is the one whose
name starts with it; back from the entry the search is as it was and typing goes on; a double click on a row opens it and
presses nothing on the page it opened; a long list, scrolled, is where it was on the way back from an entry and no row has moved. What is copied (a username, never a password) is read back from the play's own clipboard.
  scripts/gb :eusafe-desktop:packageDeb ; scripts/gb :eusafe-desktop:test --tests "*ListSearchFlowTest*" ; EUT_PLAY=safesearch eushell/tests/run.sh [pictures' folder]
A file walk.py in the pictures' folder is run after the checks, with everything here in reach: for looking round by hand."""
import os, sys
src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "tabs.py")).read()
exec(src[:src.index("\ndef inside(")])   # (check, ask, shell, windows, until, shot: the same as the tabs' play)

REPO = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
VAULT, PASS = f"{REPO}/eusafe-desktop/build/eu-play/eusafe-list-home", "madeup4821play"
RETURN, ESC, CTRL, DOWN, BACKSPACE = 0xff0d, 0xff1b, 0xffe3, 0xff54, 0xff08
win = lambda: next((w for w in windows() if w["app"] == "eusafe" and w["seen"] and w["title"] == "eusafe"), None)


def front():
    shell("global.get_window_actors().map(a => a.meta_window).filter(w => w.get_title() === 'eusafe').forEach(w => w.activate(global.get_current_time()))"); time.sleep(1.2)
    shell("global.eutKeys ??= global.stage.context.get_backend().get_default_seat().create_virtual_device(1)")
    shell("global.eutMouse ??= global.stage.context.get_backend().get_default_seat().create_virtual_device(0)"); time.sleep(0.3)


def keys(text, pause=0.12):
    """Real keys, one by one, at about a person's speed."""
    for k in [ord(c) for c in text]:
        for down in (1, 0): shell(f"global.eutKeys.notify_keyval(GLib.get_monotonic_time(), {k}, {down})")
        time.sleep(pause)
    time.sleep(0.6)


def burst(text):
    """The whole word in one go, faster than any hand: every key sent before the window can draw once."""
    shell("(() => { let t = GLib.get_monotonic_time(); for (const k of %s) { global.eutKeys.notify_keyval(t++, k, 1); global.eutKeys.notify_keyval(t++, k, 0); } })()" % [ord(c) for c in text])
    time.sleep(1.0)


def key(k, ctrl=False):
    if ctrl: shell(f"global.eutKeys.notify_keyval(GLib.get_monotonic_time(), {CTRL}, 1)")
    for down in (1, 0): shell(f"global.eutKeys.notify_keyval(GLib.get_monotonic_time(), {k}, {down})")
    if ctrl: shell(f"global.eutKeys.notify_keyval(GLib.get_monotonic_time(), {CTRL}, 0)")
    time.sleep(0.8)


def tap(x, y, times=1, wait=1.0):
    """A real click at (x, y) of eusafe's window; times=2 is a double click, the second straight after the first."""
    X, Y = win()["at"][0] + x, win()["at"][1] + y
    shell(f"global.eutMouse.notify_absolute_motion(GLib.get_monotonic_time(), {X}, {Y})"); time.sleep(0.3)
    shell("(() => { let t = GLib.get_monotonic_time(); for (let i = 0; i < %d; i++) { global.eutMouse.notify_button(t, 1, 1); t += 30000; global.eutMouse.notify_button(t, 1, 0); t += 60000; } })()" % times)
    time.sleep(wait)


def copied():
    """What is on the play's clipboard now."""
    # (asked of the play's X display, where eusafe's window is: the shell's own St.Clipboard answered nothing for it)
    r = subprocess.run([sys.executable, "-c", "import tkinter; r = tkinter.Tk(); r.withdraw(); print(r.clipboard_get(type='UTF8_STRING'), end='')"],
                       capture_output=True, text=True, timeout=20)
    return r.stdout if r.returncode == 0 else ""


def username():
    """Ctrl+B on home copies the username of the row the keyboard is on: with a search typed, its first result."""
    key(ord("b"), ctrl=True); return copied()


if not check("the made-up vault is built (scripts/gb :eusafe-desktop:test --tests '*ListSearchFlowTest*')", os.path.isfile(f"{VAULT}/.config/eusafe/device.json")):
    sys.exit(1)
shell("Main.overview.hide()"); time.sleep(2)
os.makedirs(f"{HOME}/.config", exist_ok=True); os.makedirs(f"{HOME}/.local/share", exist_ok=True)
subprocess.run(["cp", "-r", f"{VAULT}/.config/eusafe", f"{HOME}/.config/eusafe"]); subprocess.run(["cp", "-r", f"{VAULT}/.local/share/eusafe", f"{HOME}/.local/share/eusafe"])
p = subprocess.Popen([f"{OPT}/eusafe/bin/eusafe"], stdout=open(f"{OUT}/eusafe.log", "a"), stderr=subprocess.STDOUT, start_new_session=True)
check("eusafe opens its window", until(win, 40), windows())
time.sleep(4); front(); keys(PASS); key(RETURN); time.sleep(6); shot("1-home")

# ── 1 · a whole word typed into home's search, at a person's speed ──
keys("github"); shot("2-github-typed")
check("\"github\" typed on home: its first result is the GitHub login (the username Ctrl+B copies is its own)", username() == "jim-made-up", copied())
# ── 2 · Enter opens it; back, and the search is as it was, the keyboard in it ──
key(RETURN); time.sleep(1.5); shot("3-entry")
check("Enter opened the first result: Ctrl+B on the entry's page copies the same username", username() == "jim-made-up", copied())
key(ESC); time.sleep(1.5); shot("4-back")
keys("-relay"); shot("5-typed-on")
check("back from the entry the search still says github and typing goes on at its end (\"github-relay\" finds the one username that holds it)", username() == "github-relay@example.org", copied())
# ── 3 · Esc empties the search; then the whole word in one burst ──
key(ESC); time.sleep(1); shot("6-emptied")
burst("gitea"); shot("7-burst")
check("typed in one burst, faster than any hand, every letter arrives (\"gitea\" finds Home Gitea)", username() == "jim", copied())
key(ESC); time.sleep(1)
# ── 4 · every word must match, in any order, and accents make no difference ──
keys("lumiere cafe"); shot("8-words")
check("\"lumiere cafe\" finds Café Lumière", username() == "ana@example.org", copied())
key(ESC); time.sleep(1)

# ── 5 · by mouse: a long list, scrolled, is where it was on the way back from an entry, and no row has moved ──
# (Jim, 2026-12-24: the lists stand last used first, and the order is taken only when a list is opened afresh.)
# The pages are told apart, and compared, in the play's own pictures.
from PIL import Image, ImageChops
BAR, PAGE = (0, 40, 400, 84), (0, 84, 560, 740)


def crop(name, box):
    x, y = win()["at"][0], win()["at"][1]
    return Image.open(f"{OUT}/{name}.png").convert("RGB").crop((x + box[0], y + box[1], x + box[2], y + box[3]))


def differ(a, b):
    """The share of pixels that differ between two pictures of one place."""
    d = ImageChops.difference(a, b).convert("L").point(lambda v: 255 if v > 24 else 0)
    return sum(1 for v in d.getdata() if v) / (d.size[0] * d.size[1])


def look(name, box=BAR): shot(name); return crop(name, box)


def point(x, y): shell(f"global.eutMouse.notify_absolute_motion(GLib.get_monotonic_time(), {win()['at'][0] + x}, {win()['at'][1] + y})"); time.sleep(0.6)


def button(code):
    shell("(() => { let t = GLib.get_monotonic_time(); global.eutMouse.notify_button(t, %d, 1); global.eutMouse.notify_button(t + 40000, %d, 0); })()" % (code, code)); time.sleep(1.2)


point(282, 400); shell("Main.overview.hide()"); time.sleep(2)     # (a new pointer starts in the corner that opens the overview)
home = look("10-home")
tap(282, 290, wait=1.5); listed = look("11-passwords")
check("one click on Passwords opens the list", differ(home, listed) > 0.01, differ(home, listed))
tap(70, 710, wait=1.5)                                             # Show all 304
# (down the list by the arrow keys, which the page follows: this desktop's stand-in pointer has no wheel a window hears)
key(ord("f"), ctrl=True)
def down(n):
    for _ in range(n):
        for d in (1, 0): shell(f"global.eutKeys.notify_keyval(GLib.get_monotonic_time(), {DOWN}, {d})")
        time.sleep(0.06)
    time.sleep(1.0)
UPPER = (0, 150, 560, 450)                                         # (rows above the lit one, which stands low in the page on the way down)
down(40); point(282, 300); a = look("12-down-40", UPPER)
down(10); scrolled = look("12-scrolled", PAGE)
check("the arrow keys walk down the whole list and the page follows", differ(a, crop("12-scrolled", UPPER)) > 0.005, differ(a, crop("12-scrolled", UPPER)))     # (other rows: only their names differ)
key(RETURN); time.sleep(1.5); entry = look("13-entry", PAGE)
check("Enter opens the row the keys are on", differ(listed, crop("13-entry", BAR)) > 0.01)
key(ESC); time.sleep(1.5); back = look("14-back", PAGE)
check("back from the entry the long list is at the same place, the same row lit, and no row has moved", differ(scrolled, back) < 0.004, differ(scrolled, back))
row = None
for y in (300, 325, 350):
    tap(282, y, wait=1.5)
    if differ(listed, look("15-by-mouse")) > 0.01: row = y; break
check("one click on a row of the scrolled list opens its entry", row is not None, row)
if row is not None:
    byMouse = crop("15-by-mouse", PAGE)
    button(8); point(282, 300); again = look("16-mouse-back", PAGE)
    check("the mouse's back button goes back, to the same place again", differ(scrolled, again) < 0.004, differ(scrolled, again))
    tap(282, row, times=2, wait=1.5); twice = look("17-double-click", PAGE)
    check("a double click on the same row opens the same entry and presses nothing on it", differ(byMouse, twice) < 0.01, differ(byMouse, twice))
    key(ESC); time.sleep(1.5); point(282, 300); third = look("18-back", PAGE)
    check("and back, the same place a third time", differ(scrolled, third) < 0.004, differ(scrolled, third))
tap(30, 62, wait=1.5)
check("the bar's arrow goes back to home", differ(home, look("19-home")) < 0.01)

walk = f"{OUT}/walk.py"
if os.path.isfile(walk): exec(open(walk).read())
shot("9-end")
subprocess.run(["pkill", "-f", f"^{OPT}/eusafe/"]); time.sleep(1)
print("\n" + ("ALL AS IT SHOULD BE" if not bad else f"{bad} WRONG"), flush=True)
sys.exit(1 if bad else 0)
