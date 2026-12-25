"""Run by run.sh (EUT_PLAY=tray) inside its private desktop, with Ubuntu's own tray extension: eusync takes its place in the
bar, also when the bar's tray comes after it (a login), its menu says what it should and does it, and no window flashes up."""
import os, sys
src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "tabs.py")).read()
exec(src[:src.index("\ndef inside(")])   # (check, shell, windows, until, shot: the same as the tabs' play)

EXT = "ubuntu-appindicators@ubuntu.com"
ICONS = "Object.entries(Main.panel.statusArea).filter(([k, v]) => k.startsWith('appindicator') && v._indicator).map(([k, v]) => v)"
icon = lambda: shell(f"{ICONS}.map(v => v._indicator.id)") or []
words = lambda: shell(f"{ICONS}[0].menu._getMenuItems().map(i => i.label?.text ?? '')") or []


def press(words):
    """A real click of a mouse on the icon, then on the line of its menu."""
    for what in [f"{ICONS}[0]", f"{ICONS}[0].menu._getMenuItems().find(i => i.label?.text === '{words}')"]:
        x, y = shell(f"(() => {{ const a = {what}, [x, y] = a.get_transformed_position(); return [x + a.width / 2, y + a.height / 2]; }})()")
        shell("global.eutMouse ??= global.stage.context.get_backend().get_default_seat().create_virtual_device(0)"); time.sleep(0.5)
        shell(f"global.eutMouse.notify_absolute_motion(GLib.get_monotonic_time(), {x}, {y})"); time.sleep(0.4)
        for down in (1, 0): shell(f"global.eutMouse.notify_button(GLib.get_monotonic_time(), 1, {down})"); time.sleep(0.1)
        time.sleep(1.2)


seen = lambda: [w for w in windows() if w["app"] == "eusync" and w["seen"]]

shell("Main.overview.hide()"); time.sleep(2)
began = time.time()
p = subprocess.Popen([f"{OPT}/eusync/bin/eusync", "--hidden"], stdout=open(f"{OUT}/eusync.log", "w"), stderr=subprocess.STDOUT, start_new_session=True)
time.sleep(15)
check("started at login with no tray yet, eusync shows no window", p.poll() is None and not seen(), windows())
shell(f"Main.extensionManager.enableExtension('{EXT}')")
check("the tray comes, and eusync is in it by itself", until(lambda: any("eusync" in str(i) for i in icon()), 20), icon())
time.sleep(3); shot("bar")
shell(f"{ICONS}[0].menu.open()"); time.sleep(2); shot("menu")
got = [w for w in words() if w]
check("its menu: what is up, then what can be done", got[1:] == ["Quick sync", "Full check", "Show / hide window", "Quit"], got)
shell(f"{ICONS}[0].menu.close()"); time.sleep(2)
press("Show / hide window"); check("Show / hide window shows it", until(lambda: seen(), 20), windows())
time.sleep(3); shot("shown")
press("Show / hide window"); check("and hides it", until(lambda: not seen(), 10), windows())
shell(f"Main.extensionManager.disableExtension('{EXT}')"); time.sleep(3)
shell(f"Main.extensionManager.enableExtension('{EXT}')")
check("the tray goes and comes back: eusync is in it again, once", until(lambda: len(icon()) == 1, 20), icon())
time.sleep(2); press("Quit"); check("Quit ends eusync", until(lambda: p.poll() is not None, 15))
for f in subprocess.run(["find", os.path.expanduser("~"), "-name", "eusync.log"], capture_output=True, text=True).stdout.split():
    print(open(f).read()[-1500:])
sys.exit(1 if bad else 0)
