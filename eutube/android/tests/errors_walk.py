#!/usr/bin/env python3
"""The emulator walk of "playback errors can be read" (docs/EUTUBE.md), offline.

    errors_walk.py <adb serial> <folder for pictures> <repo> <port of errors_walk_serve.py> <jdb or "">

Every press is made only with eutube in front (scripts/emu-front.sh), but for Android's own two boxes, which are
known by their words before their button is pressed. Every line "ok"/"FAIL" was read from a dump, a picture's
dump or the app's own store taken after the step. No video plays: nothing is asked of YouTube, the network is closed.
"""
import html, os, re, subprocess, sys, time
import xml.etree.ElementTree as ET

SERIAL, OUT, REPO, PORT, JDB = sys.argv[1:6]
ADB = [os.path.expanduser("~/Android/Sdk/platform-tools/adb"), "-s", SERIAL]
PKG = "com.eumeter.eutube"
HOME_ACT = PKG + "/com.eumeter.eutube.phone.ui.PhoneHomeActivity"
TV_ACT = PKG + "/com.liskovsoft.smartyoutubetv2.tv.ui.main.SplashActivity"
ERR = "shared_prefs/eutube_errors.xml"
# everything planted: the stand-in's (errors_walk_serve.py), the made-up YouTube video, what stores.py seed writes
PLANTED = ["plantedTokenA1b2C3d4E5f6G7h8I9j0K1l2", "plantedSig99Zz", "madeUpVid77", "madeUpVid02", "madeUpVisitor01", "madeUpPrivacy",
           "madeUpSession", "0f0f0f0f-made-4up0-9999-000000000001", "127.0.0.1", "clip.mp4"]
passed = failed = 0
step = [0]


def adb(*a, timeout=60):
    try: return subprocess.run(ADB + list(a), capture_output=True, text=True, timeout=timeout).stdout
    except subprocess.TimeoutExpired: return ""


def say(*a): print(*a, flush=True)
def ok(what):
    global passed; passed += 1; say("  ok  ", what)
def bad(what, detail=""):
    global failed; failed += 1; say("  FAIL", what, detail)
def check(what, cond, detail=""): ok(what) if cond else bad(what, detail)
def unseen(what): say("  NOT SEEN:", what)


def shot(name):
    step[0] += 1
    p = os.path.join(OUT, f"{step[0]:02d}-{name}.png")
    with open(p, "wb") as f: f.write(subprocess.run(ADB + ["exec-out", "screencap", "-p"], capture_output=True, timeout=60).stdout)
    return p


def summary(): say(f"walk: {passed} ok, {failed} FAIL")
def stop(why):
    say("STOPPED:", why); shot("stopped"); say("texts at the stop:", texts(dump())[:40]); summary(); sys.exit(1)


def focus():
    m = re.search(r"mCurrentFocus=Window\{[^ ]+ [^ ]+ ([^}]+)\}", adb("shell", "dumpsys", "window"))
    return m.group(1) if m else ""


def front(seconds=40):
    return subprocess.run([os.path.join(REPO, "scripts/emu-front.sh"), SERIAL, PKG, str(seconds)], capture_output=True).returncode == 0


def raw_dump():
    x = ""
    for _ in range(4):
        x = adb("shell", "rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml >/dev/null 2>&1; cat /sdcard/u.xml")
        if "<node" in x: break
        time.sleep(1)
    return x


def nodes_of(x):
    nodes = []
    for m in re.finditer(r"<node[^>]*>", x):
        n = m.group(0); g = lambda a: html.unescape((re.search(" " + a + r'="([^"]*)"', n) or [None, ""])[1])
        b = list(map(int, re.findall(r"\d+", g("bounds")))) or [0, 0, 0, 0]
        nodes.append(dict(text=g("text"), desc=g("content-desc"), cls=g("class"), pkg=g("package"), focused=g("focused") == "true",
                          selected=g("selected") == "true", longclick=g("long-clickable") == "true", x=(b[0] + b[2]) // 2, y=(b[1] + b[3]) // 2, box=b))
    return nodes


def box(nodes):
    """Android's own two boxes on this emulator (16 KB memory pages; "Viewing full screen"): known by their words, then sent away."""
    t = " ".join(n["text"] for n in nodes)
    if not re.search(r"16 ?KB|page size|Viewing full screen", t): return False
    for label in ("Don't Show Again", "Don’t Show Again", "OK", "Got it", "Close"):
        h = [n for n in nodes if n["text"] == label]
        if h:
            say(f"       Android's own box ({t[:70]}): {label}"); adb("shell", "input", "tap", str(h[0]["x"]), str(h[0]["y"])); time.sleep(2); return True
    return False


def dump():
    for _ in range(4):
        nodes = nodes_of(raw_dump())
        if not box(nodes): return nodes
    return nodes


def texts(nodes): return [n["text"] or n["desc"] for n in nodes if n["text"] or n["desc"]]
def find(nodes, label): return [n for n in nodes if label.lower() in (n["text"].lower(), n["desc"].lower())]      # (Android writes a dialog's buttons in capitals)
def has(nodes, *labels): return all(find(nodes, x) for x in labels)
def look(what): say("  LOOK:", what)


def tap(n):
    if not front(): stop(f"eutube is not in front for a press at {n['text'] or n['desc']} (in front: {focus()})")
    adb("shell", "input", "tap", str(n["x"]), str(n["y"])); time.sleep(2)


def key(code):
    if not front(): stop(f"eutube is not in front for the key {code} (in front: {focus()})")
    adb("shell", "input", "keyevent", code); time.sleep(1.2)


def press(label, wait=10, lowest=False):
    end = time.time() + wait
    while True:
        hits = find(dump(), label)
        if hits: break
        if time.time() > end: return False
        time.sleep(1)
    tap(max(hits, key=lambda n: n["y"]) if lowest else hits[0]); return True


def swipe_up():
    if not front(): stop("eutube is not in front for a push up")
    adb("shell", "input", "swipe", "540", "1700", "540", "900", "800"); time.sleep(1.5)


def errs(): return adb("exec-out", f"run-as {PKG} cat {ERR}")
def kept(): return html.unescape(errs()).replace("\\n", "\n")
def leaks(text): return [p for p in PLANTED if p in text]
def alive(): return bool(adb("shell", "pidof", PKG).strip())


def home():
    adb("shell", "am", "start", "--activity-clear-top", "-n", HOME_ACT); time.sleep(4); dump()
    if not front(): stop("eutube's home did not come to the front")
    time.sleep(2)


def settings():
    home()
    if not press("Settings"): stop("no gear on home")
    if not press("Open settings"): stop("no Open settings in the gear's menu")
    time.sleep(2)


def errors_page(tag):
    """The phone's page: Settings, Kept on this phone, Playback errors. Answers what it reads."""
    settings()
    for _ in range(10):
        if find(dump(), "Playback errors"): break
        swipe_up()
    shot(f"{tag}-settings-row")
    if not press("Playback errors", wait=4): bad(f"{tag}: no row Playback errors in the phone's settings"); return None
    time.sleep(1.5); nodes = dump(); shot(f"{tag}-page")
    return nodes


def close_dialog():
    if find(dump(), "Done"): press("Done")


# ── 1 · a first start, and the page with nothing kept ───────────────────────────────────────────────────────────
say("== 1. eutube starts; with nothing kept the page says so")
home(); shot("home")
check("eutube starts and is in front", alive() and PKG in focus(), focus())
nodes = errors_page("empty")
if nodes is not None:
    t = texts(nodes); say("   the page reads:", t[:8])
    check("the page is titled Playback errors and says No playback error is kept.", "Playback errors" in t and "No playback error is kept." in t, t[:8])
    check("with nothing kept there is no Copy all and no Clear the list, only Done", has(nodes, "Done") and not find(nodes, "Copy all") and not find(nodes, "Clear the list"), t[:8])
    close_dialog()

# ── 2 · planted values, then an error in the phone's own player ─────────────────────────────────────────────────
say("== 2. the phone's own player meets an error from a server (the stand-in answers 403 for a clip of a made-up source)")
adb("shell", "am", "force-stop", PKG); time.sleep(1)
A = os.path.join(OUT, "A"); SEED = os.path.join(OUT, "seed")
subprocess.run(f"rm -rf '{A}' '{SEED}'; mkdir -p '{A}'; {' '.join(ADB)} exec-out \"run-as {PKG} sh -c 'tar -c \\$(ls -d shared_prefs files 2>/dev/null)'\" | tar -x -C '{A}'", shell=True)
subprocess.run(["python3", "-I", os.path.join(REPO, "eutube/android/tests/stores.py"), "seed", A, SEED], capture_output=True)
p = os.path.join(SEED, "shared_prefs/eutube_phone.xml")
x = open(p, encoding="utf-8").read() if os.path.isfile(p) else ""
if x.count("https://feed.invalid/videos.xml") != 1: stop("the seeded source was not found exactly once")
open(p, "w", encoding="utf-8").write(x.replace("https://feed.invalid/videos.xml", f"http://127.0.0.1:{PORT}/videos.xml"))
for d, _, fs in os.walk(SEED):
    for f in fs:
        rel = os.path.relpath(os.path.join(d, f), SEED)
        subprocess.run(ADB + ["shell", f"run-as {PKG} sh -c 'mkdir -p {os.path.dirname(rel)} && cat > {rel}'"], stdin=open(os.path.join(d, f), "rb"))
say("   written by hand into the app: a visitor's cookies, a device id, a watched video, a made-up source on this machine")
home()
clip = None
for _ in range(12):
    nodes = dump(); clip = [n for n in nodes if "Made-up clip" in n["text"]]
    if clip: break
    if find(nodes, "Made-up feed"): time.sleep(2)
    swipe_up()
shot("home-source")
if clip:
    tap(clip[0]); time.sleep(4); nodes = dump(); t = texts(nodes); shot("clip-opened"); say("   after the press:", t[:12])
    if find(nodes, "Play") and not errs().count("<string"): press("Play"); time.sleep(3)
    end = time.time() + 45
    while time.time() < end and "<string" not in errs(): time.sleep(2)
    time.sleep(3); t = texts(dump()); shot("phone-player-error"); say("   the phone's player reads:", t[:12])
    open(os.path.join(OUT, "errors-after-phone.xml"), "w").write(errs())
    k = kept(); say("   kept by the app itself:"); [say("      ", l[:200]) for l in k.splitlines()[:14]]
    check("the phone's player kept the error by itself, named as the phone player's", "phone player" in k, k[:200])
    check("  what is kept holds none of the planted values (token, signature, ids, cookies, the address)", not leaks(k), leaks(k))
    check("  eutube is still running and in front (the error did not end it)", alive() and PKG in focus(), focus())
else:
    bad("the made-up source's clip was not on home to press", texts(dump())[:30])
for _ in range(3):
    if PKG + "/com.eumeter.eutube.phone.ui.PhoneHomeActivity" in focus(): break
    key("4")

# ── 3 · the phone's page with something kept ────────────────────────────────────────────────────────────────────
say("== 3. the phone's page: what is kept, selected, copied")
nodes = errors_page("kept")
page_text = ""
if nodes is not None:
    t = texts(nodes); page_text = "\n".join(t); say("   the page reads:"); [say("      ", l[:220]) for l in page_text.splitlines()[:16]]
    check("the page says what the list is and shows the error", any("The last 30 times" in x for x in t) and "phone player" in page_text, t[:4])
    check("  with Copy all, Clear the list and Done", has(nodes, "Copy all", "Clear the list", "Done"), t[-4:])
    check("  nothing on the page is a planted value", not leaks(page_text), leaks(page_text))
    words = [n for n in nodes if "The last 30 times" in n["text"]]
    if words and front():
        w = words[0]; adb("shell", "input", "swipe", str(w["x"]), str(w["box"][1] + 40), str(w["x"]), str(w["box"][1] + 40), "900"); time.sleep(2)
        look("a word is selected in " + os.path.basename(shot("page-held")))
        key("4")      # the selection goes; nothing of its bar is pressed (it has Share and Web search)
    if not find(dump(), "Copy all"): nodes = errors_page("kept-again")
    if press("Copy all"):
        time.sleep(1.5)
        # the clipboard is read by pasting it into eutube's own search field, never sent: nothing is submitted
        home()
        if press("Search"):
            time.sleep(2); fields = [n for n in dump() if n["cls"].endswith("EditText")]
            if fields:
                tap(fields[0]); key("279"); time.sleep(1.5)
                pasted = " ".join(n["text"] for n in dump() if n["cls"].endswith("EditText")); shot("pasted")
                say("   pasted into the search field:", pasted[:260])
                check("Copy all put the list on the clipboard", "phone player" in pasted, pasted[:120])
                check("  and what was copied holds none of the planted values", not leaks(pasted), leaks(pasted))
            else: unseen("no field to paste into: what Copy all copied was not read")
            for _ in range(3):
                if "PhoneHomeActivity" in focus(): break
                key("4")
        else: unseen("no Search on home: what Copy all copied was not read")
    else: bad("no Copy all to press")

# ── 4 · the TV player: the line while it tries again, and the note when subtitles went ──────────────────────────
say("== 4. the TV's player, a made-up video with the network closed")
adb("shell", "am", "start", "-n", TV_ACT, "-a", "android.intent.action.VIEW", "-d", "https://www.youtube.com/watch?v=madeUpVid02")
t0 = time.time()
while time.time() - t0 < 75:
    # (the player never stands still for a dump while it tries again: pictures, looked at afterwards)
    f = focus()
    if "Viewing" in f or "ImmersiveMode" in f: dump(); continue
    if "PlaybackActivity" in f and "The video could not be loaded" in kept():
        break
    time.sleep(1)
for wait in (1, 4, 4):
    time.sleep(wait); look(f"the trying-again line in {os.path.basename(shot('tv-player-retry-line'))}, {int(time.time() - t0)} s after the link")
k = kept()
check("the TV's player kept that the video could not be loaded", "The video could not be loaded\n" in k or "The video could not be loaded\r" in k or re.search(r"The video could not be loaded(?! \(phone)", k) is not None, k[-300:])
check("  what is kept still holds none of the planted values (the made-up video's id among them)", not leaks(k), leaks(k))
say("-- the note when subtitles are switched off: no subtitles can load offline, so the layer's own entry is called from a debugger")
if JDB and alive() and "eutube" in focus():
    pid = adb("shell", "pidof", PKG).strip().split()[0]
    subprocess.run(ADB + ["forward", "tcp:8719", f"jdwp:{pid}"], capture_output=True)
    j = subprocess.Popen([JDB, "-attach", "localhost:8719"], stdin=subprocess.PIPE, stdout=open(os.path.join(OUT, "jdb.txt"), "w"), stderr=subprocess.STDOUT, text=True)
    def tell(line, wait): j.stdin.write(line + "\n"); j.stdin.flush(); time.sleep(wait)
    try:
        time.sleep(3); tell("stop in com.eumeter.eutube.errors.ErrorStore.format", 2)
        end = time.time() + 60
        while time.time() < end and "Breakpoint hit" not in open(os.path.join(OUT, "jdb.txt")).read(): time.sleep(1)
        hit = "Breakpoint hit" in open(os.path.join(OUT, "jdb.txt")).read()
        say("   the debugger stood at the player's next try:", hit)
        if hit:
            tell("clear com.eumeter.eutube.errors.ErrorStore.format", 1)
            tell("eval com.eumeter.eutube.errors.ErrorStore.subtitlesOff(context, player)", 4)
        tell("cont", 1); tell("exit", 2)
    except (BrokenPipeError, OSError) as e: say("   the debugger went:", e)
    try: j.wait(timeout=10)
    except subprocess.TimeoutExpired: j.kill()
    subprocess.run(ADB + ["forward", "--remove", "tcp:8719"], capture_output=True)
    if "subtitlesOff" in open(os.path.join(OUT, "jdb.txt")).read():
        t1 = time.time()
        for at_s in (2, 8, 14, 26, 32):
            time.sleep(max(0, t1 + at_s - time.time())); look(f"{at_s} s after the note was called: {os.path.basename(shot('tv-player-subtitles-note'))} (it stands some 20 s, then the trying-again line may)")
        check("the list keeps that subtitles went", "Subtitles were switched off by the player" in kept())
    else: unseen("the subtitles note (the debugger could not call it: see jdb.txt)")
else: unseen("the subtitles note (no debugger, or the player is not in front)")
shot("tv-player-end")
open(os.path.join(OUT, "errors-after-tv.xml"), "w").write(errs())

# ── 5 · the TV's page: Settings, About, Playback errors ─────────────────────────────────────────────────────────
say("== 5. the TV's page in Settings, About (by the remote's keys)")


def tree():
    try: return ET.fromstring(raw_dump())
    except ET.ParseError: return None


def bounds(e): return list(map(int, re.findall(r"\d+", e.get("bounds", "")))) or [0, 0, 0, 0]
def words_in(e): return [x.get("text") for x in e.iter("node") if x.get("text")]


def focused():
    r = tree()
    if r is None: return None, []
    f = [e for e in r.iter("node") if e.get("focused") == "true"]
    return (f[-1], words_in(f[-1])) if f else (None, [])


def where(label):
    r = tree()
    if r is None: return None
    for e in r.iter("node"):
        if e.get("text") == label: return bounds(e)
    return None


def go(label, tries=40, enter=True):
    """Moves the focus to [label] with the remote's arrows, by where it stands on the screen, and presses the middle key."""
    for i in range(tries):
        dump()      # (Android's own boxes go first)
        f, w = focused()
        if label in w:
            if enter: key("23"); time.sleep(2)
            return True
        target = where(label)
        if f is None: key("20"); continue
        fb = bounds(f); fx, fy = (fb[0] + fb[2]) // 2, (fb[1] + fb[3]) // 2
        if target is None: key("20"); continue
        tx, ty = (target[0] + target[2]) // 2, (target[1] + target[3]) // 2
        if abs(ty - fy) > 30: key("20" if ty > fy else "19")
        elif abs(tx - fx) > 30: key("22" if tx > fx else "21")
        else: key("23"); time.sleep(2); return True
    return False


for _ in range(4):      # out of the player, back to the TV's first screen
    if "PlaybackActivity" not in focus() and "Dialog" not in focus(): break
    key("4"); time.sleep(1.5)
adb("shell", "am", "start", "-n", TV_ACT); time.sleep(8); dump()
if not front(): stop("the TV face did not come to the front")
shot("tv-first"); f, w = focused(); say("   the TV's first screen:", texts(dump())[:14], "| in focus:", w[:3])
tv_page = ""
reached = False
key("21"); time.sleep(1)       # to the side list
if go("Settings", enter=False):
    shot("tv-settings-header"); key("22"); time.sleep(2)
    say("   Settings reads:", texts(dump())[:20])
    if go("About"):
        time.sleep(2); shot("tv-about"); t = texts(dump()); say("   About reads:", t[:20])
        check("About has the entry Playback errors", "Playback errors" in t, t[:20])
        if go("Playback errors"):
            time.sleep(2); nodes = dump(); t = texts(nodes); tv_page = "\n".join(t); shot("tv-errors-page"); reached = True
            say("   the TV's page reads:"); [say("      ", l[:220]) for l in tv_page.splitlines()[:18]]
            look("the kept errors, no word of them a link, in the picture tv-errors-page (its text is in no dump)")
            key("20"); key("20"); shot("tv-errors-page-scrolled")
            check("  nothing kept is a planted value", not leaks(kept()), leaks(kept()))
            key("4"); time.sleep(1.5)
            if go("This list"):
                time.sleep(1.5); t = texts(dump()); shot("tv-this-list"); say("   This list reads:", t[:8])
                check("This list offers Copy all and Clear the list", "Copy all" in t and "Clear the list" in t, t[:8])
                if go("Clear the list"):
                    time.sleep(2); shot("tv-cleared")
                    check("Clear the list on the TV emptied the store", "<string" not in errs(), errs()[:120])
            else: unseen("the entry This list in the TV's About")
if not reached: unseen("the TV's page in About was not reached by the remote's keys (pictures tv-*.png show how far)")
for _ in range(5):
    if "Dialog" not in focus(): break
    key("4"); time.sleep(1)

# ── 6 · the phone's Clear the list ───────────────────────────────────────────────────────────────────────────────
say("== 6. the phone's Clear the list")
if "<string" not in errs():
    adb("shell", "am", "force-stop", PKG)
    line = "<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map><string name=\"list\">1798000000000\t2\tSource error (which part is not known)\\njava.io.IOException: Response code: 403 at (address at googlevideo.com)</string></map>"
    subprocess.run(ADB + ["shell", f"run-as {PKG} sh -c 'cat > {ERR}'"], input=line.encode())
    say("   (the list was empty: one record is written by hand, so that there is something to clear)")
nodes = errors_page("to-clear")
if nodes is not None:
    t = texts(nodes); say("   the page reads:", [x[:160] for x in t[:6]])
    if press("Clear the list"):
        time.sleep(2); check("Clear the list emptied the store", "<string" not in errs(), errs()[:120])
        nodes = errors_page("cleared")
        if nodes is not None: check("and the page says No playback error is kept.", "No playback error is kept." in texts(nodes)); close_dialog()
    else: bad("no Clear the list to press")

crashes = "\n".join(l for l in adb("logcat", "-d", "-b", "crash").splitlines() if "FATAL EXCEPTION" in l or "Process: " + PKG in l)
check("nothing of eutube fell over in the whole walk", not crashes.strip(), crashes)
summary()
sys.exit(1 if failed else 0)
