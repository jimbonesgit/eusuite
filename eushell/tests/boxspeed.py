"""Run by run.sh (EUT_PLAY=boxspeed), alone on the machine: HOW LONG FROM "UNLOCK" UNDER A LOGIN BOX TO A PASSPHRASE BOX THAT TAKES
KEYS, and from Enter to the login offered in the page (docs/EUSAFE.md §14.56; Jim, 2026-12-26: "should be very very snappy and
immediate"). The packaged eusafe, eubrowser's real engine, a real mouse and keys; the times are the desktop's own (when it
mapped the window, drew its first frame, gave it the keyboard) and, where eusafe says them (EUSAFE_STEPS), eusafe's own.

  scripts/gb :eusafe-desktop:packageDeb :eusafe-desktop:test --tests '*SafeTrayTest*'
  EUT_PLAY=boxspeed scripts/eu-run --alone --mem 7G boxspeed -- eushell/tests/run.sh [folder]      (EUT_DEBS, EUT_FAMILY: as for fillwalk)"""
import os, statistics
src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "fillwalk.py")).read()
exec(src[:src.index("\n# ── 1 ·")])
shell("""global.eutLog = []; const say = (what, w) => global.eutLog.push([GLib.get_real_time() / 1000, what, String(w?.get_title?.() ?? '')]);
global.display.connect('notify::focus-window', () => say('keyboard', global.display.focus_window));
global.display.connect('window-created', (d, w) => { say('window', w); w.get_compositor_private()?.connect('first-frame', () => say('frame', w)); }); 1""".replace("\n", " "))
log = lambda: shell("global.eutLog") or []
clear = lambda: shell("global.eutLog = []; 1")
RUNS = int(os.environ.get("EUT_RUNS", "3"))


def press(text):
    """The row under the box, pressed; when, by the desktop's clock."""
    until(lambda: row(text), 15); time.sleep(0.9); x, y = spot(row(text)["at"]); clear()
    shell(f"global.eutMouse.notify_absolute_motion(GLib.get_monotonic_time(), {x}, {y}); 1"); time.sleep(0.2)
    return shell("const t = GLib.get_real_time() / 1000; for (const d of [1, 0]) global.eutMouse.notify_button(GLib.get_monotonic_time(), 1, d); t") or shell("(() => { const t = GLib.get_real_time() / 1000; for (const d of [1, 0]) global.eutMouse.notify_button(GLib.get_monotonic_time(), 1, d); return t; })()")


def steps(since):
    """eusafe's own words for where it was, with their time (EUSAFE_STEPS); none from an eusafe that says none."""
    got = []
    for l in open(f"{OUT}/eusafe.log"):
        if l.startswith("step "):
            _, at, what = l.split(" ", 2)
            if float(at) >= since: got.append((float(at) - since, what.strip()))
    return got


def one(case):
    t0 = press("Open eusafe to fill" if case == "a" else "Unlock to fill")
    until(lambda: any(e[1] == "keyboard" and "eusafe" in e[2] for e in log()), 30)
    e = log(); at = lambda what: next((round(x[0] - t0) for x in e if x[1] == what and "eusafe" in x[2]), None)
    # typed the moment the desktop says the box has the keyboard
    shell("global.eutKeys ??= global.stage.context.get_backend().get_default_seat().create_virtual_device(1); 1")
    typed = shell("GLib.get_real_time() / 1000") - t0
    for c in PASS: shell(f"for (const d of [1, 0]) global.eutKeys.notify_keyval(GLib.get_monotonic_time(), {ord(c)}, d)"); time.sleep(0.03)
    time.sleep(0.3)
    ent = shell("(() => { const t = GLib.get_real_time() / 1000; for (const d of [1, 0]) global.eutKeys.notify_keyval(GLib.get_monotonic_time(), 0xff0d, d); return t; })()")
    whole = bool(until(lambda: tray() == ["unlocked"], 12))
    if not whole: keys(PASS); ent = time.time() * 1000; until(lambda: tray() == ["unlocked"], 30)
    shown = until(lambda: next((x for x in eb().get("shown", []) if x > ent), None), 30)
    r = dict(case=case, window=at("window"), frame=at("frame"), keyboard=at("keyboard"), typed_from=round(typed), all_letters_taken=whole, offered_after_enter=round(shown - ent) if shown else None)
    print("run   ", json.dumps(r), flush=True)
    for ms, what in steps(t0): print(f"      {ms:7.0f}  {what}")
    shot(f"speed-{case}"); return r


got = []
for n in range(RUNS):
    ask("eusafe", op="quit"); until(lambda: not eusafes(), 25); time.sleep(1.5)
    go("/login"); time.sleep(1.5); field("user"); got.append(one("a")); time.sleep(2)
for n in range(RUNS):
    ask("eusafe", op="toggle-lock"); until(lambda: tray() == ["locked"], 10); time.sleep(1)
    go("/login"); time.sleep(1.5); field("user"); got.append(one("b")); time.sleep(2)
for c, name in (("a", "eusafe not running"), ("b", "eusafe locked in the tray")):
    for k in ("window", "frame", "keyboard", "offered_after_enter"):
        v = [r[k] for r in got if r["case"] == c and r[k] is not None]
        print(f"FIGURE {name}: {k}: {v} median {statistics.median(v) if v else None} ms")
    check(f"{name}: every letter typed from the moment the box had the keyboard was taken", all(r["all_letters_taken"] for r in got if r["case"] == c))
sys.exit(1 if bad else 0)
