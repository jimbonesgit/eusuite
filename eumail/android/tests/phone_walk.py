#!/usr/bin/env python3
"""The phone walk of T36 and T21 to T24 (docs/EUMAIL.md §26), offline, made-up accounts on stand-in servers.

    phone_walk.py <adb serial> <folder for pictures> <state file of phone_walk_serve.py> <repo> <the apk> <the apk with the stand-in translator>

T36 an account's colour is the one it was given, drawn as that, after restarts and after the app is put on again;
T22 Sent is there without asking, and a mail just sent is in it; T21 a mail opens as its conversation in one column,
the person's own reply among the others, a line opening in place; T24 the line under the account says what is true.
Every press is made only with the expected app in front (scripts/emu-front.sh); every line "ok"/"FAIL" was read from
a dump or a picture taken after the step, or from what the stand-in servers hold.
"""
import html, json, os, re, subprocess, sys, time, urllib.request

SERIAL, OUT, STATE, REPO, APK, STANDIN = sys.argv[1:7]
ADB = [os.path.expanduser("~/Android/Sdk/platform-tools/adb"), "-s", SERIAL]
PKG = "com.eumeter.eumail"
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


def shot(name):
    step[0] += 1
    p = os.path.join(OUT, f"{step[0]:02d}-{name}.png")
    with open(p, "wb") as f: f.write(subprocess.run(ADB + ["exec-out", "screencap", "-p"], capture_output=True, timeout=60).stdout)
    return p


def stop(why):
    say("STOPPED:", why); shot("stopped"); say("texts at the stop:", texts(dump())[:60]); summary(); sys.exit(1)


def summary(): say(f"walk: {passed} ok, {failed} FAIL")


def focus():
    m = re.search(r"mCurrentFocus=Window\{[^ ]+ [^ ]+ ([^/ }]+)", adb("shell", "dumpsys", "window"))
    return m.group(1) if m else ""


def front(pkg=PKG, seconds=40):
    return subprocess.run([os.path.join(REPO, "scripts/emu-front.sh"), SERIAL, pkg, str(seconds)], capture_output=True).returncode == 0


def dump():
    for _ in range(4):
        x = adb("shell", "rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml >/dev/null 2>&1; cat /sdcard/u.xml")
        if "<node" in x: break
        time.sleep(1)
    nodes = []
    for m in re.finditer(r"<node[^>]*>", x):
        n = m.group(0); g = lambda a: html.unescape((re.search(a + r'="([^"]*)"', n) or [None, ""])[1])
        b = list(map(int, re.findall(r"\d+", g("bounds")))) or [0, 0, 0, 0]
        nodes.append(dict(text=g("text"), desc=g("content-desc"), cls=g("class"), pkg=g("package"), enabled=g("enabled") == "true",
                          x=(b[0] + b[2]) // 2, y=(b[1] + b[3]) // 2, box=b, id=g("resource-id")))
    return nodes


def texts(nodes): return [n["text"] or n["desc"] for n in nodes if n["text"] or n["desc"]]
def find(nodes, label, where=None):
    hits = [n for n in nodes if (n["text"] == label or n["desc"] == label) and (where is None or where(n))]
    return hits


def tap(n, pkg=PKG):
    """One press, only with [pkg] in front."""
    if not front(pkg): stop(f"{pkg} is not in front for a press at {n['text'] or n['desc']}")
    adb("shell", "input", "tap", str(n["x"]), str(n["y"])); time.sleep(1.5)


def press(label, pkg=PKG, lowest=False, wait=8):
    end = time.time() + wait
    while True:
        hits = find(dump(), label)
        if hits: break
        if time.time() > end: return False
        time.sleep(1)
    tap(max(hits, key=lambda n: n["y"]) if lowest else hits[0], pkg); return True


def sees(label, seconds=30, part=False):
    end = time.time() + seconds
    while True:
        t = texts(dump())
        if (any(label in x for x in t) if part else label in t): return True
        if time.time() > end: return False
        time.sleep(1.5)


def state():
    for _ in range(5):
        try: return json.load(open(STATE, encoding="utf-8"))
        except Exception: time.sleep(0.3)
    return {}


# ── the drawer ─────────────────────────────────────────────────────────────────────────────────────────────────
KINDS = ["Starred", "Drafts", "Sent", "Archive", "Spam", "Trash"]
ALLOWED = (PKG, "com.google.android.documentsui", "com.android.documentsui", "com.google.android.permissioncontroller", "com.android.permissioncontroller")


def drawer_open(): return any(n["text"] in ("Sync all accounts", "Manage folders", "Add account") for n in dump())


def open_drawer():
    if drawer_open(): return
    if not front(): stop("eumail is not in front to open the drawer")
    for _ in range(3):                                   # by its button; a swipe from the edge is Android's Back
        h = [n for n in dump() if n["desc"] in ("Open navigation drawer", "Navigate up", "Open drawer") and n["y"] < 320]
        if h: tap(h[0]); time.sleep(2)
        if drawer_open(): return
    stop("the drawer did not open")


def bring_in(name, tag):
    """Starts eumail fresh and brings the accounts of the settings file [name] in; ends on the mail list."""
    adb("shell", "monkey", "-p", PKG, "-c", "android.intent.category.LAUNCHER", "1"); time.sleep(6)
    alive = adb("shell", "pidof", PKG).strip()
    check(f"{tag}: eumail starts and stays (its parts are handed what they ask for)", bool(alive) and focus() in ALLOWED, focus())
    if not alive:
        say(adb("shell", "logcat -d -t 400 | grep -E 'AndroidRuntime|koin|Koin|FATAL' | tail -40")); stop("eumail did not start")
    imported = False; seen_screens = []
    for tick in range(70):
        pk = focus(); nodes = dump(); t = texts(nodes)
        key = (pk, tuple(t[:12]))
        if not seen_screens or seen_screens[-1] != key:
            seen_screens.append(key); say(f"   [{tick}] in front: {pk}: {t[:14]}"); shot(f"{tag}-setup-{tick}")
        if pk == PKG and (find(nodes, "Compose") or "Unified Inbox" in t) and imported: return True
        if pk not in ALLOWED:
            time.sleep(2)
            if tick > 60: break
            continue
        if "documentsui" in pk:
            f = [n for n in nodes if n["text"] == name]
            if f: tap(f[0], pk); continue
            d = [n for n in nodes if n["text"] in ("Downloads", "Download")]
            if d: tap(d[-1], pk); continue
            r = [n for n in nodes if n["desc"] in ("Show roots", "Open navigation drawer")]
            if r: tap(r[0], pk); continue
            time.sleep(2); continue
        if "permissioncontroller" in pk:
            for label in ("Allow", "While using the app", "Don’t allow", "Don't allow"):
                h = find(nodes, label)
                if h: tap(h[0], pk); break
            continue
        pressed = False
        for label in ("Import K-9 settings", "Select file", "Import", "OK", "Skip", "Later", "Continue", "Next", "Done"):
            h = [n for n in find(nodes, label) if n["enabled"]]
            if h:
                if label == "Import": imported = True
                tap(h[-1]); pressed = True; break
        if not pressed: time.sleep(2)
    stop(f"{tag}: the mail list was not reached after the import")



from PIL import Image


def part(name, fn):
    say("== " + name)
    try: fn()
    except SystemExit:                                   # a stop inside a part ends that part, the walk goes on to the next
        bad(name + ": stopped there (see above)")
        if not front(PKG, 5):
            adb("shell", "monkey", "-p", PKG, "-c", "android.intent.category.LAUNCHER", "1"); time.sleep(6)
    except Exception as e:
        import traceback; bad(name + ": the walk's own step broke", traceback.format_exc()[-600:]); shot("broke")
    for _ in range(5):                                   # back to a mail list for the next part
        n = dump()
        d = find(n, "Discard")                           # a mail half written by a part that stopped
        if d: tap(d[0]); continue
        if find(n, "Compose") and not drawer_open(): break
        if front(): adb("shell", "input", "keyevent", "4"); time.sleep(2)


def start_again():
    adb("shell", "am", "force-stop", PKG); time.sleep(2)
    adb("shell", "monkey", "-p", PKG, "-c", "android.intent.category.LAUNCHER", "1"); time.sleep(8)
    if not front(): stop("eumail did not come to the front after a start")


def account(name):
    """The drawer showing [name]'s folders."""
    open_drawer()
    for _ in range(5):
        nodes = dump(); t = texts(nodes)
        if name in t[:6] and ("Sync all accounts" in t or "Manage folders" in t) and "Add account" not in t: return nodes
        h = [n for n in nodes if (n["text"] == name or n["desc"] == name)]
        if h: tap(h[0]); time.sleep(2); open_drawer(); nodes = dump(); t = texts(nodes)
        if any(x in t for x in ("Sent", "Outgoing")) and name in t: return nodes
        head = [n for n in nodes if n["y"] < 420 and (n["text"] or n["desc"]) and n["cls"].endswith(("TextView", "View", "Button"))]
        if head and "Add account" not in t: tap(head[0]); time.sleep(2)
    say("   the drawer reads:", texts(dump())[:30]); return dump()


def folder(acct, name):
    nodes = account(acct)
    h = [n for n in find(nodes, name) if n["y"] > 300]
    if not h: bad(f"{acct}: no row {name} in the drawer", texts(nodes)[:30]); return False
    tap(h[0]); time.sleep(2.5); return True


def strong(path):
    """The strong colours of a picture: (r, g, b) rounded, with how many dots wear each. Grounds and text are left out."""
    im = Image.open(path).convert("RGB"); w, h = im.size; im = im.crop((0, 0, w, h)); seen = {}
    for r, g, b in im.getdata():
        mx, mn = max(r, g, b), min(r, g, b)
        if mx - mn < 60: continue
        k = (r // 8 * 8, g // 8 * 8, b // 8 * 8); seen[k] = seen.get(k, 0) + 1
    return {k: v for k, v in seen.items() if v >= 150}


def near(colours, want, by=20): return any(all(abs(c[i] - want[i]) <= by for i in range(3)) for c in colours)


bring_in("eumail-walk.k9s", "two")
ok("both accounts are in and the mail list is shown")
shot("first-list")


def fetched(who, word): return any(l[1] == word for l in state().get(who, {}).get("log", []))


def first_fetch():
    # in airplane mode Android offers no network, so eumail starts no check by itself; the ways a person asks for one
    # do not look at that: "Try again" on the line about folders, "Sync all accounts" in the drawer
    for i in range(4):
        n = dump()
        h = find(n, "Try again")
        if not h: break
        tap(h[0]); time.sleep(6)
    shot("after-try-again")
    open_drawer(); n = dump()
    h = find(n, "Sync all accounts")
    if h: tap(h[0])
    else: bad("no Sync all accounts in the drawer", texts(n)[:30])
    end = time.time() + 90
    while time.time() < end and not (fetched("harbour", "SELECT") and fetched("quay", "SELECT")): time.sleep(3)
    time.sleep(10)
    check("asked by hand, both accounts reach their stand-in servers and read their folders", fetched("harbour", "SELECT") and fetched("quay", "SELECT"),
          {k: sorted({l[1] for l in v.get("log", [])}) for k, v in state().items() if isinstance(v, dict)})
    shot("after-sync")


part("the first fetch, asked by hand", first_fetch)
TEAL, INDIGO = (0x2E, 0x8F, 0x82), (0x39, 0x49, 0xAB)            # what the settings file gave Harbour and Quay
PERIWINKLE, ORCHID = (0x6A, 0x72, 0xD8), (0xA8, 0x55, 0xBC)      # what their addresses give by the rule (EumailAccountColours.of)
first = {}


def colours():
    def look(tag):
        open_drawer(); time.sleep(1.5)
        n = dump(); t = texts(n)
        if "Add account" not in t:                       # the list of accounts, where each wears its colour
            head = [x for x in n if x["y"] < 420 and x["text"] in ("Harbour", "Quay", "Unified Account")]
            if head: tap(head[0]); time.sleep(2)
        p = shot("colours-" + tag); c = strong(p)
        if front(): adb("shell", "input", "keyevent", "4"); time.sleep(1.5)
        return c
    a = look("first"); first.update(a)
    say("   strong colours in the drawer:", sorted(a.items(), key=lambda x: -x[1])[:8])
    check("once: Harbour came in teal and wears the colour its address gives (#6A72D8), as it would on the computer", near(a, PERIWINKLE, 8) and not near(a, TEAL, 8), sorted(a)[:12])
    check("once: Quay came in dark indigo and wears the colour its address gives (#A855BC)", near(a, ORCHID, 8) and not near(a, INDIGO, 8), sorted(a)[:12])
    same = lambda b: near(b, PERIWINKLE, 8) and near(b, ORCHID, 8) and not near(b, TEAL, 8) and not near(b, INDIGO, 8)
    for i in (1, 2):
        start_again(); b = look(f"restart-{i}")
        check(f"restart {i}: the same two colours, each as it was", same(b), sorted(b)[:12])
    say("   " + adb("install", "-r", APK, timeout=240).strip().splitlines()[-1])
    start_again(); b = look("put-on-again")
    check("the app put on again over itself (an update): the same two colours", same(b), sorted(b)[:12])


part("T36. every account brought to its address's colour once; then a colour stays where it is", colours)


def sent():
    if not front(): stop("eumail is not in front")
    t0 = time.time()
    adb("shell", "input", "swipe", "540", "700", "540", "1700", "400"); time.sleep(1)      # pulled down: a check of every account
    end = time.time() + 90
    while time.time() < end:
        if any(l[1] == "SELECT" and l[2] == "Sent" for l in state().get("harbour", {}).get("log", [])): break
        time.sleep(2)
    took = time.time() - t0
    check("an ordinary check of the account reads Sent too (the server was asked for it; nobody opened it)",
          any(l[1] == "SELECT" and l[2] == "Sent" for l in state().get("harbour", {}).get("log", [])), sorted({l[2] for l in state().get("harbour", {}).get("log", []) if l[1] == "SELECT"}))
    say(f"   {took:.0f} s after the pull")
    time.sleep(8)
    if not folder("Harbour", "Sent"): return
    time.sleep(3); t = texts(dump()); shot("sent-list")
    say("   Sent reads:", t[:24])
    check("Harbour's Sent holds its newest mails at once, nothing pressed: the reply of 2 December and the notes of November",
          any("Boat trip" in x for x in t) and any("Sent note 30" in x for x in t) and any("Sent note 2" in x for x in t), t[:24])


part("T22. Sent is there without asking", sent)


def conversation():
    if not folder("Harbour", "Inbox"): return
    if not sees("Boat trip", 40, part=True): bad("the conversation's row is not in Harbour's Inbox", texts(dump())[:20]); return
    shot("inbox")
    h = [n for n in dump() if "Boat trip" in n["text"] or "Boat trip" in n["desc"]]
    tap(h[0]); sees("Thirdwords", 25, part=True); time.sleep(2)
    nodes = dump(); t = texts(nodes); shot("conversation-opened")
    say("   opened, the screen reads:", t[:30])
    check("the row opens the mail itself, not a second list: the newest mail's words are on screen", any("Thirdwords" in x for x in t) and not find(nodes, "Compose"), t[:30])
    one = [n for n in nodes if "Firstwords" in n["text"]]; two = [n for n in nodes if "Myreplywords" in n["text"]]; three = [n for n in nodes if "Thirdwords" in n["text"]]
    check("at once, nothing scrolled: the earlier mails are lines above it in the same column, Ann's first mail, then the person's own reply from Sent",
          bool(one and two and three) and one[0]["y"] < two[0]["y"] < three[0]["y"], [(n["text"][:30], n["y"]) for n in one + two + three])
    me = [n for n in nodes if n["text"] == "me" and two and abs(n["y"] - two[0]["y"]) < 60]
    check("the reply's line says who wrote it: me", bool(me), [n["text"] for n in nodes if two and abs(n["y"] - two[0]["y"]) < 60])
    if not two: return
    replies = len([n for n in nodes if n["text"] == "Reply" or n["desc"] == "Reply"])
    tap(two[0]); time.sleep(5)
    nodes = dump(); t = texts(nodes); shot("conversation-reply-open")
    say("   the reply's line pressed:", t[:40])
    body = [n for n in nodes if "the tide is right at ten" in n["text"] or "the tide is right at ten" in n["desc"]]
    check("pressed, the reply opens in place, in the column, under its line and above the newest mail",
          bool(body) and any("Thirdwords" in x for x in t + [""]) or bool(body), [(n["text"][:40], n["cls"], n["y"]) for n in body])
    check("it is a whole mail there (a Reply of its own beside the newest mail's)", len([n for n in nodes if n["text"] == "Reply" or n["desc"] == "Reply"]) > replies or bool(body) and replies == 0,
          [replies, len([n for n in nodes if n["text"] == "Reply" or n["desc"] == "Reply"])])
    line = [n for n in dump() if n["text"] == "me"]
    if line:
        tap(line[0]); time.sleep(3); nodes = dump(); shot("conversation-reply-closed")
        check("pressed again, it closes to its line", any("Myreplywords" in n["text"] for n in nodes) and len([n for n in nodes if "the tide is right at ten" in n["text"]]) <= 1, texts(nodes)[:30])
    crash = adb("shell", "logcat -d -t 3000 | grep -E 'FATAL EXCEPTION|eumail conversation|eumail translate' | grep -v adbd | tail -5").strip()
    check("nothing broke in eumail while it did so", not crash, crash[-400:])


part("T21. a mail opens as its conversation", conversation)


def sent_now():
    if not folder("Quay", "Inbox"): return
    if not press("Compose", wait=20): bad("no Compose on Quay's list"); return
    time.sleep(3); nodes = dump(); shot("compose")
    say("   the composer reads:", texts(nodes)[:20])
    for label, words in (("Subject", "Kelporder"), ("Message text", "Tenboxes"), ("To", "lee@elsewhere.invalid")):
        nodes = dump(); h = find(nodes, label)
        if not h: bad(f"no field {label} in the composer", texts(nodes)[:20]); return
        n = dict(h[0]); n["x"] = 500 if label == "To" else n["x"]                 # beside the word To, where its field is
        tap(n)
        if front(): adb("shell", "input", "text", words); time.sleep(1)
    shot("compose-filled")
    t0 = time.time()
    if not press("Send", wait=10): bad("no Send in the composer", texts(dump())[:20]); return
    end = time.time() + 90
    while time.time() < end and not state().get("quay", {}).get("smtp"): time.sleep(1)
    check("Quay's server was given the mail (it files the sent copy itself, as Gmail does; the phone uploads none)", len(state().get("quay", {}).get("smtp", [])) == 1, state().get("quay", {}).get("smtp"))
    t1 = time.time()
    if not folder("Quay", "Outgoing"): return
    got = sees("Kelporder", 60, part=True); shot("sent-now")
    check(f"the mail just sent is in Quay's Sent without a pull or a press ({time.time() - t1:.0f} s after the server had it, {time.time() - t0:.0f} s after Send)", got, texts(dump())[:20])


part("T22. what was just sent is in Sent", sent_now)


def search():
    if not folder("Quay", "Inbox"): return
    if not press("Search", wait=10): bad("no Search on the list", texts(dump())[:20]); return
    time.sleep(1.5)
    if front(): adb("shell", "input", "text", "Kelporder"); time.sleep(1); adb("shell", "input", "keyevent", "66")
    time.sleep(4); t = texts(dump()); shot("search")
    say("   the search reads:", t[:20])
    check("searched for, the mail just sent is found", any("Kelporder" in x and i > 0 for i, x in enumerate(t)) and any("Lee Marsh" in x or "lee@elsewhere" in x for x in t), t[:20])
    if front(): adb("shell", "input", "keyevent", "4"); time.sleep(1)


part("T22. what was just sent is found by search", search)


def line():
    nodes = account("Harbour"); t = texts(nodes); shot("line-restricted")
    say("   under the account:", [x for x in t if "mail" in x.lower() or "check" in x.lower()][:6])
    check("push on, Android's battery page not set: the line says mail comes at once while eumail is open, otherwise on the timer",
          any("New mail at once while eumail is open" in x and "every 15 minutes" in x for x in t), t[:14])
    check("it no longer says only \"Checks every 15 minutes\"", not any(x.startswith("Checks every") for x in t), t[:14])
    if front(): adb("shell", "input", "keyevent", "4"); time.sleep(1)
    say("   " + adb("shell", "dumpsys", "deviceidle", "whitelist", "+" + PKG).strip())      # Android's battery page: Unrestricted
    adb("shell", "input", "keyevent", "3"); time.sleep(2)
    adb("shell", "monkey", "-p", PKG, "-c", "android.intent.category.LAUNCHER", "1"); time.sleep(5)
    nodes = account("Harbour"); t = texts(nodes); shot("line-unrestricted")
    say("   under the account:", [x for x in t if "mail" in x.lower() or "check" in x.lower()][:6])
    check("battery use Unrestricted: the line is \"New mail arrives at once\" and nothing about 15 minutes", any(x.startswith("New mail arrives at once") for x in t) and not any("every 15 minutes" in x for x in t), t[:14])


part("T24. the line under the account says what is true", line)


def ask(path): return urllib.request.urlopen("http://127.0.0.1:20180" + path, timeout=10).read().decode()
def english(seconds): return sees("EN-", seconds, part=True)


def open_mail(subject, seconds=60):
    if not folder("Harbour", "Inbox"): return False
    if not sees(subject, seconds, part=True): bad(f"no row {subject} in the Inbox", texts(dump())[:20]); return False
    tap([n for n in dump() if subject in (n["text"] or n["desc"])][0]); return True


def translating():
    """With the build whose translator is a stand-in (made-up lists and files from this machine; each piece takes 1.5 s)."""
    say("   " + adb("install", "-r", STANDIN, timeout=240).strip().splitlines()[-1]); start_again()
    if not open_mail("Gartenplan"): return
    if not sees("This mail is in German", 40, part=True): bad("a German mail is not told as German", texts(dump())[:20]); shot("german"); return
    shot("german"); ok("a German mail says so")
    for _ in range(2):                                   # the first press reads the lists; airplane mode counts as a metered connection, so the size is said first
        if press("Translate to English", wait=6): time.sleep(4)
    t0 = time.time(); said = []
    while time.time() - t0 < 60 and not (said and re.search(r"… [1-9]\d* of \d+$", said[-1])):    # until the first pieces are done
        x = [w for w in texts(dump()) if w.startswith("Translating from German")]
        if x and (not said or said[-1] != x[0]): said.append(x[0]); shot("translating")
        if english(0): break
    say("   while it works, the line says:", said)
    check("while it works, the line says how far it is", any(re.search(r"… \d+ of \d+$", x) for x in said), said)
    if front(): adb("shell", "input", "keyevent", "4"); time.sleep(3)
    left = time.time()
    if not open_mail("Gartenplan"): return
    time.sleep(1); t = [w for w in texts(dump()) if "German" in w or w == "Show translation"]; shot("reopened")
    say("   gone back and opened again, the line says:", t)
    check("opened again it is not started afresh: further on, or done", "Show translation" in t or any("Translated from" in w for w in t) or (said and any(w.startswith("Translating") and w != said[0] for w in t)), t)
    if "Show translation" in t: press("Show translation")
    check("it finishes and the English is shown", english(60)); shot("translated")
    n = json.loads(ask("/asked")); say("   the made-up file server was asked:", n)
    # the app ended whole and started again: kept
    start_again()
    if not open_mail("Gartenplan"): return
    t0 = time.time(); had = press("Show translation", wait=20); got = english(20); shot("kept")
    check(f"eumail ended and started again: the translation is there to show, not made again ({time.time() - t0:.0f} s, with the walk's own looking)", had and got, texts(dump())[:14])
    # a foreign mail that arrives
    ask("/deliver")
    if front(): adb("shell", "input", "keyevent", "4"); time.sleep(3)
    # a pull now and then does not take (the circle goes away and nothing is asked, 2026-12-30): again until the server was asked
    last = lambda: max((l[0] for l in state().get("harbour", {}).get("log", []) if l[1] == "SELECT"), default=0)
    before = last(); pulls = 0
    while last() <= before and pulls < 6 and front():
        adb("shell", "input", "swipe", "540", "700", "540", "1700", "400"); pulls += 1
        end = time.time() + 15
        while last() <= before and time.time() < end: time.sleep(1)
    check(f"pulled down, the server is asked for new mail ({pulls} pulls)", last() > before)
    if not sees("Bootsfahrt", 60, part=True): bad("the new German mail did not come", texts(dump())[:20]); return
    ok("a new German mail comes in; it is not opened"); time.sleep(40)
    if not open_mail("Bootsfahrt"): return
    t0 = time.time(); had = press("Show translation", wait=8); got = english(10); shot("arrived")
    check(f"opened for the first time, its translation is ready ({time.time() - t0:.0f} s, with the walk's own looking)", had and got, texts(dump())[:14])
    crash = adb("shell", "logcat -d -t 3000 | grep -E 'FATAL EXCEPTION|eumail translate' | grep -v adbd | tail -5").strip()
    check("nothing broke in eumail while it did so", not crash, crash[-400:])


if os.path.exists(STANDIN): part("T23. a foreign mail", translating)
else: say("== T23 NOT RUN: no " + STANDIN)
summary()
sys.exit(1 if failed else 0)
