"""Run by run.sh (EUT_PLAY=boxprobe): the unlock box alone, without a browser (docs/EUSAFE.md §14.56): eusafe started for a login box,
and asked for one while it is locked in the tray; when the box is there and has the keyboard, and whether every letter typed from that
moment on is taken while the rest of eusafe is still being made. Small: gnome-shell and eusafe, nothing else. boxspeed.py is the whole way."""
import os
speed = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "boxspeed.py")).read(); full = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "fillwalk.py")).read()
exec(full[:full.index("HTML = b")])
VAULT = f"{REPO}/eusafe-desktop/build/eu-play/fill-home"
for d in (".config", ".local/share"): os.makedirs(f"{HOME}/{d}", exist_ok=True); subprocess.run(["cp", "-r", f"{VAULT}/{d}/eusafe", f"{HOME}/{d}/eusafe"], check=True)
# (the first key of a keyboard made new is lost in the desktop itself, whatever has the focus: a Shift now, so that no letter is it. 2026-12-27:
# it read as "eusafe loses the first letter", in the first start of every run and in no other)
shell("global.eutKeys ??= global.stage.context.get_backend().get_default_seat().create_virtual_device(1); for (const d of [1, 0]) global.eutKeys.notify_keyval(GLib.get_monotonic_time(), 0xffe1, d); 1"); time.sleep(0.5)
shell("Main.overview.hide()"); time.sleep(1); shell(f"Main.extensionManager.enableExtension('{EXT}')"); time.sleep(3)
shell("new Gio.Settings({schema_id: 'org.gnome.desktop.interface'}).set_boolean('enable-hot-corners', false); 1")
i = speed.index('shell("""global.eutLog'); exec(speed[i:speed.index("RUNS =")]); j = speed.index("def steps("); exec(speed[j:speed.index("\n\ndef one(")])
now = lambda: time.time() * 1000


def one(case, t0):
    until(lambda: any(e[1] == "keyboard" and "eusafe" in e[2] for e in log()), 30)
    # (typed once eusafe itself has the keyboard: until then, some hundredths after the desktop gave it, a key goes nowhere)
    if any(w.endswith("has the keyboard") for _, w in steps(t0 - 5)) or until(lambda: any(w.endswith("has the keyboard") for _, w in steps(t0 - 5)), 3): pass
    e = log(); at = lambda what: next((round(x[0] - t0) for x in e if x[1] == what and "eusafe" in x[2]), None)
    shell("global.eutKeys ??= global.stage.context.get_backend().get_default_seat().create_virtual_device(1); 1")
    for c in PASS: shell(f"for (const d of [1, 0]) global.eutKeys.notify_keyval(GLib.get_monotonic_time(), {ord(c)}, d)"); time.sleep(0.05)
    time.sleep(0.2); ent = now(); shell("for (const d of [1, 0]) global.eutKeys.notify_keyval(GLib.get_monotonic_time(), 0xff0d, d)")
    whole = bool(until(lambda: tray() == ["unlocked"], 10))
    if not whole: shot(f"probe-{case}-wrong"); keys(PASS); until(lambda: tray() == ["unlocked"], 20)
    print("run   ", case, dict(window=at("window"), frame=at("frame"), keyboard=at("keyboard"), enter=round(ent - t0), letters=whole), flush=True)
    for ms, what in steps(t0 - 5): print(f"      {ms:7.0f}  {what}")
    check(f"{case}: every letter taken", whole)
    said = [w for _, w in steps(t0 - 5)]; front = next((i for i, w in enumerate(said) if "has the keyboard" in w), None)
    if case == "started" and "the rest begins" in said: check("nothing that can wait is made before the box has the keyboard", front is not None and not {"family socket", "doors", "windows"} & set(said[:front]), said)


for n in range(int(os.environ.get("EUT_RUNS", "3"))):
    clear(); t0 = now()
    subprocess.Popen([f"{OPT}/eusafe/bin/eusafe", "--fill"], env=dict(os.environ, EUSAFE_STEPS="1", EUSAFE_SAMPLES=f"{OUT}/samples-{n}.txt", **({"JAVA_TOOL_OPTIONS": f"-Xlog:class+load:file={OUT}/classes-{n}.txt"} if os.environ.get("EUT_ONE") == "classes" else {})), stdout=open(f"{OUT}/eusafe.log", "a"), stderr=subprocess.STDOUT, start_new_session=True)
    one("started", t0); time.sleep(3)
    for k in range(int(os.environ.get("EUT_ONE", "2")) if os.environ.get("EUT_ONE", "2").isdigit() else 2):
        ask("eusafe", op="toggle-lock"); until(lambda: tray() == ["locked"], 10); time.sleep(2); clear(); t0 = now(); ask("eusafe", op="fill"); one("in the tray", t0); time.sleep(1)
    ask("eusafe", op="quit"); until(lambda: not eusafes(), 25); time.sleep(1)
sys.exit(1 if bad else 0)
