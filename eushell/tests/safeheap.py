"""Run by run.sh (EUT_PLAY=safeheap) inside its private desktop: WHAT A LOCKED EUSAFE STILL HOLDS (docs/EUSAFE.md §14.61). The
packaged eusafe with a made-up vault, unpacked with Java's own tools let in (run.sh; the real one keeps them out): used as a
person uses it, locked, and then its live memory written out (jcmd GC.heap_dump: what is garbage is collected first) and
searched for the made-up logins and passphrases. Beside it, for the record, the process's whole memory, garbage and all.
First how long its window and its panel take to come after a lock.

  scripts/gb :eusafe-desktop:packageDeb :eusafe-desktop:test --tests '*SafeTrayTest*'
  EUT_PLAY=safeheap scripts/eu-run --alone --mem 7G safeheap -- eushell/tests/run.sh [pictures' folder]      (EUT_DEBS: an older package;
  EUT_ONE=times or heap: only that half, the memory needs no computer to itself)"""
import os, re, shutil
tray = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "safetray.py")).read()
exec(tray[:tray.index("left = f\"{RUN}/eusafe/open/")])
SECRETS = ["made-up-s3cret", "mail-s3cret", "library-s3cret", "Made-up Bank", "made.up@example.org"]


# (made see-through and uncovered once it is drawn, eu-desk WindowMemory: "sight" is when the person sees it)
shell("""global.display.connect('window-created', (d, w) => { const a = w.get_compositor_private(); a?.connect('notify::opacity', () => { if (a.opacity > 250) global.eutLog.push([GLib.get_real_time() / 1000, 'sight', String(w.get_title() ?? '')]); }); }); 1""")


def pid(): return int(running("eusafe")[-1])


def whole(words):
    """How often each stands anywhere in the process's memory, collected or not (a parent may read its child's)."""
    n = {w: 0 for w in words}
    with open(f"/proc/{pid()}/mem", "rb", 0) as m:
        for line in open(f"/proc/{pid()}/maps"):
            a, perm = line.split()[:2]
            if not perm.startswith("rw"): continue
            a, b = (int(x, 16) for x in a.split("-")); tail = b""
            while a < b:
                try: m.seek(a); d = m.read(min(b - a, 1 << 24))
                except (OSError, ValueError): break
                if not d: break
                for w in words:
                    for e in (w.encode(), w.encode("utf-16-le")): n[w] += (tail + d).count(e) - tail.count(e)
                a += len(d); tail = d[-64:]
    return n


def live(words, name):
    f = f"/tmp/{name}.hprof"
    for _ in range(2): subprocess.run(["jcmd", str(pid()), "GC.run"], capture_output=True); time.sleep(0.7)
    r = subprocess.run(["jcmd", str(pid()), "GC.heap_dump", f], capture_output=True, text=True)
    if not os.path.exists(f): print("no dump:", r.stdout, r.stderr); return None
    d = open(f, "rb").read(); got = {w: d.count(w.encode()) + d.count(w.encode("utf-16-le")) for w in words}
    if any(got.values()) and os.path.exists(f"{OUT}/keep"): shutil.copy(f, f"{OUT}/{name}.hprof")
    os.remove(f); return got


def looked(what, name, words=SECRETS):
    time.sleep(3); got = live(words, name)
    check(f"{what}: nothing of it in eusafe's live memory", got is not None and not any(got.values()), got)
    try: print(f"FIGURE {name}, the whole process after collecting: {whole(words)}", flush=True)
    except OSError as e: print("note   the whole process could not be read:", e)


main = lambda: [w for w in seen("eusafe") if w["at"][2] != 440 and "quick" not in w["title"]]
find = lambda: titled("eusafe quick find")


def lock():
    ask("eusafe", op="toggle-lock"); check("locked", until(lambda: said() == "locked", 10), said())


def panel(name):
    """The panel, by a click on the icon, with the keyboard."""
    for _ in range(3):
        if not mine(): tap(*spot("eusafe"))
        if until(lambda: mine() and front() == name, 6): break
    time.sleep(1.2)


def unlock():
    for _ in range(2):
        panel("Unlock eusafe"); typed(PASS, title=None)
        if until(lambda: said() == "unlocked", 15): break
        shot("unlock-again"); print("note   the passphrase typed again", front(), windows())
    check("unlocked", said() == "unlocked", said()); time.sleep(1); key(0xff1b); until(lambda: not mine(), 5); time.sleep(0.6)


def window():
    """Its window, by its menu, as the person opens it: when it was drawn and had the keyboard, from the press."""
    for _ in range(3):
        move(*spot("eusafe")); shell("for (const d of [1, 0]) global.eutMouse.notify_button(GLib.get_monotonic_time(), 3, d); 1"); time.sleep(1.2)
        if shell(f"{one('eusafe')}.menu.isOpen"): break
    x, y = shell(f"(() => {{ const a = {one('eusafe')}.menu._getMenuItems().find(i => i.label?.text === 'Open eusafe'), [x, y] = a.get_transformed_position(); return [x + a.width / 2, y + a.height / 2]; }})()")
    shell("global.eutLog = []; 1"); t = tap(x, y); until(lambda: main() and front() == "eusafe", 15); time.sleep(1.5)
    log = shell("global.eutLog") or []
    return tuple(next((round(e[0] - t) for e in log if e[1] == what and e[2] == "eusafe"), None) for what in ("sight", "keyboard"))


def stands(when): check(f"{when}, the window stands where it stood", main() and main()[0]["at"] == at0, (at0, main()))
def away(): close("eusafe"); until(lambda: not seen("eusafe"), 10); time.sleep(1)


def entry():
    """The made-up bank's page, by the list's search and Enter."""
    if not main(): window()
    typed("bank", title="eusafe"); time.sleep(1.5)


p = start("eusafe"); check("eusafe up, locked", until(lambda: titled("eusafe") and any("eusafe" in i for i in icons()), 40)); time.sleep(4)
other = subprocess.Popen(["python3", "-c", "import tkinter; r = tkinter.Tk(className='Other'); r.title('another program'); r.geometry('900x560+650+400'); r.mainloop()"])
at0 = main()[0]["at"]; away(); move(800, 700); until(lambda: shell("Main.overview.hide(); Main.overview.visible") is False, 10); time.sleep(2)
until(lambda: shell("Main.overview.hide(); Main.overview.visible") is False, 10); time.sleep(1)

if os.environ.get("EUT_ONE") != "heap":
    got = []
    for n in range(6):
        unlock(); window(); away(); lock(); time.sleep(1.5); got.append(window()); stands("after a lock"); away()
    for i, what in enumerate(("in sight", "keyboard")): v = [g[i] for g in got if g[i] is not None]; print(f"FIGURE window after a lock, press to {what}: {v}, median {statistics.median(v) if v else None} ms", flush=True)
    
    got = [window() if not away() else None for n in range(5)]; away(); print(f"FIGURE window again while locked, press to (in sight, keyboard): {got}", flush=True)
    opens("eusafe", "locked panel")
    got = []
    for n in range(4):
        unlock(); panel("eusafe"); typed("bank", enter=False, title=None); key(0xff1b); time.sleep(0.3); key(0xff1b); time.sleep(0.6); lock(); time.sleep(1)
        shell("global.eutLog = []; 1"); t = tap(*spot("eusafe")); until(lambda: mine() and front() == "Unlock eusafe", 10); time.sleep(0.5); got.append(next((round(e[0] - t) for e in shell("global.eutLog") if e[1] == "keyboard"), None)); key(0xff1b); time.sleep(0.6)
    print(f"FIGURE panel after a search and a lock, click to keyboard: {got}", flush=True)
    if os.environ.get("EUT_ONE") == "times": sys.exit(1 if bad else 0)

unlock(); entry(); shot("1-entry"); got = live(SECRETS, "open"); check("the search finds them while it is unlocked (or it proves nothing)", got and got["made-up-s3cret"] and got["Made-up Bank"], got)
away(); lock(); looked("an entry open, the window closed to the tray, then locked", "closed-then-locked")
before = shell("global.get_window_actors().length"); s = window(); shot("2-opened-locked"); stands("made anew after a lock"); check("opened again it asks for the passphrase, one window", len(seen("eusafe")) == 1, windows())
typed(PASS, title="eusafe"); check("and its field had the caret", until(lambda: said() == "unlocked", 30), said()); time.sleep(1)
entry(); lock(); away(); looked("an entry open, locked and closed at once", "locked-then-closed")
unlock(); entry(); shell("global.get_window_actors().map(a => a.meta_window).filter(w => w.get_title() === 'eusafe').forEach(w => w.minimize()); 1"); time.sleep(1.5)
lock(); time.sleep(1); looked("an entry open, minimised, then locked", "minimised")
check("it stays minimised", shell("global.get_window_actors().map(a => a.meta_window).filter(w => w.get_title() === 'eusafe').map(w => w.minimized)") == [True], windows())
shell("global.get_window_actors().map(a => a.meta_window).filter(w => w.get_title() === 'eusafe').forEach(w => w.activate(global.get_current_time())); 1"); time.sleep(2); shot("3-from-minimised"); stands("up from the bar after a lock"); check("asking for the passphrase, one window", len(seen("eusafe")) == 1 and front() == "eusafe", windows()); away()
unlock(); panel("eusafe"); typed("bank", enter=False, title=None); time.sleep(0.7); key(0xff1b); time.sleep(0.4); key(0xff1b); time.sleep(0.8); lock(); looked("a search in the panel, put away, then locked", "panel")   # (one Escape clears the words, the next puts it away)
unlock(); panel("eusafe"); at = mine()[0]["at"]; tap(at[0] + 200, at[1] + 97); time.sleep(1); shot("4-panel-inside"); lock(); time.sleep(1); key(0xff1b); looked("gone into All logins in the panel, then locked", "panel-inside")
unlock(); panel("eusafe"); typed("bank", enter=False, title=None); time.sleep(0.7); lock(); time.sleep(1); shot("4-panel-locked-up"); key(0xff1b); looked("a search in the panel as it locks", "panel-up")
ask("eusafe", op="find"); time.sleep(1); until(mine, 10); time.sleep(1.2); typed(PASS, title=None); check("quick find follows the unlock", until(find, 20), windows()); time.sleep(1); typed("bank", enter=False, title=None); time.sleep(0.5); shot("5-find"); key(0xff1b); time.sleep(1); lock(); looked("quick find, put away, then locked", "find")
unlock(); panel("eusafe"); typed("bank", enter=True, title=None); time.sleep(1); check("copied", clip() == "made-up-s3cret", clip()); lock(); check("the lock takes it off the clipboard", "s3cret" not in (clip() or ""), clip()); looked("a password copied, then locked", "copied")
HALF = "halfmadeupword"
panel("Unlock eusafe"); typed(HALF, enter=False, title=None); shot("6-half"); got = live([HALF], "half-up"); check("(a passphrase half typed is there while the panel is up)", got and got[HALF], got)
key(0xff1b); looked("a passphrase half typed in the panel, put away", "half", [HALF, HALF[:-1]])
window(); typed(HALF + "x", enter=False, title="eusafe"); away(); looked("a passphrase half typed in the window, closed", "half-window", [HALF])
looked("the passphrase it was unlocked with", "passphrase", [PASS])
time.sleep(5)
def cpu(): f = open(f"/proc/{pid()}/stat").read().rsplit(")", 1)[1].split(); return int(f[11]) + int(f[12])
c = cpu(); time.sleep(10); print(f"FIGURE locked and out of sight, its work in ten seconds: {(cpu() - c) * 10} ms", flush=True)
window(); key(ord("q"), ctrl=True); check("Ctrl+Q ends it, locked", ended(p, "eusafe"), windows())
print("--- eusafe's own lines"); print(open(f"{OUT}/eusafe.log").read()[-1500:])
sys.exit(1 if bad else 0)
