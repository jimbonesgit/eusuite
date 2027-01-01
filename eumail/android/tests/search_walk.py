#!/usr/bin/env python3
"""The phone walk of searching (docs/EUMAIL.md §27), offline, made-up accounts on stand-in servers: run by search_walk.sh.
Its hands (press, read, take a picture) are phone_walk.py's. Every line "ok"/"FAIL" was read from a dump after the step."""
import os, re, sys, time

exec(compile(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "phone_walk.py")).read().split("\nfrom PIL import Image")[0], "phone_walk.py", "exec"))
HER = "anna.berg@birch.invalid"
TRUTH = [l.split("\t") for l in open(STATE, encoding="utf-8").read().splitlines()]
HERS = [t for t in TRUTH if t[0] == HER]
OF = {}
for t in HERS: OF.setdefault(t[3], []).append(t[1])


def log(): return open(STATE + ".log").read() if os.path.exists(STATE + ".log") else ""
def subjects(nodes): return [n["text"] for n in nodes if n["text"] in OF]
def count(nodes): return next((n["text"] for n in nodes if n["text"].startswith("Mails · ")), "")
def key(k): front() and adb("shell", "input", "keyevent", k)
def text_of_mail(nodes): return any("Dear Robin" in (n["text"] + n["desc"]) or "Thank you, Robin" in (n["text"] + n["desc"]) or "Friday then" in (n["text"] + n["desc"]) for n in nodes)


def shown(seconds=40):
    """The mail on screen: its subject once its own text is there, and after how long."""
    t0 = time.time()
    while time.time() - t0 < seconds:
        n = dump()
        if text_of_mail(n): return (subjects(n) or ["?"])[0], time.time() - t0
        time.sleep(0.3)
    return None, seconds


bring_in("eumail-walk.k9s", "four")
# in airplane mode Android offers no network and eumail starts no check by itself: asked by hand, as a person would
ALL = ("harbour", "quay", "mill", "fen")
def read_by(): return [w for w in ALL if re.search(rf"'{w}', '\S+ (?:UID )?(?:SELECT|EXAMINE)", log())]
for _ in range(5):
    h = find(dump(), "Try again")
    if h: tap(h[0]); time.sleep(8)
    open_drawer(); h = find(dump(), "Sync all accounts")
    if h: tap(h[0])
    end = time.time() + 40
    while time.time() < end and len(read_by()) < 4: time.sleep(3)
    if len(read_by()) == 4: break
    if drawer_open(): key("4"); time.sleep(2)
say("   read by eumail:", read_by())
if len(read_by()) < 4: stop("not every account was read")
time.sleep(25); shot("inbox")
if drawer_open(): key("4"); time.sleep(2)

say("== one person's address, in four accounts")
if not press("Search", wait=15): stop("no Search on the list")
time.sleep(1.5); front() and adb("shell", "input", "text", HER); t0 = time.time()
n = []
while time.time() - t0 < 60:
    n = dump()
    if subjects(n): break
say(f"   the first mails after {time.time() - t0:.1f} s (a reading of the screen takes about one of them)"); shot("searching")
while time.time() - t0 < 60 and ("so far" in count(n) or not count(n)): n = dump()
say(f"   every server done after {time.time() - t0:.1f} s:", count(n)); shot("searched")
check(f"all of hers are counted, {len(HERS)}", count(n) == f"Mails · {len(HERS)}", count(n))
if not subjects(n): stop("nothing was found")
rows = subjects(n); want = [t[3] for t in HERS]
check("the newest of all accounts stand on top, in order", len(rows) >= 4 and rows == want[:len(rows)], [rows, want[:10]])

say("== eumail left and come back to")
key("3"); time.sleep(12)
adb("shell", "monkey", "-p", PKG, "-c", "android.intent.category.LAUNCHER", "1"); time.sleep(3); n = dump(); shot("come-back")
check("the search and everything found are there as they were", any(HER in x for x in texts(n)) and count(n) == f"Mails · {len(HERS)}" and subjects(n)[:3] == rows[:3], texts(n)[:14])

say("== a found mail opened, and its neighbours")
h = [x for x in n if x["text"] == rows[2]]; tap(h[0]); got, took = shown(); shot("opened")
check(f"the mail tapped opens with its text ({took + 1.5:.1f} s)", got == rows[2], [got, rows[2]])


def swipe(way):
    front() and adb("shell", "input", "swipe", *(("950", "1300", "130", "1300") if way == "left" else ("130", "1300", "950", "1300")), "180"); time.sleep(1.2); return shown()


for way, at in (("left", 3), ("left", 4), ("right", 3), ("right", 2), ("right", 1)):
    got, took = swipe(way); shot(f"swiped-{way}-{at}")
    check(f"swiped {way}: number {at + 1} of the list ({took + 1.2:.1f} s)", got == want[at], [got, want[at]])
key("4"); time.sleep(2.5); n = dump(); shot("back")
check("Back: the list as it was, nothing looked for again", count(n) == f"Mails · {len(HERS)}" and subjects(n)[:3] == rows[:3], texts(n)[:14])

say("== the same mails as a list")
if not press("Show as a list"): bad("no Show as a list")
time.sleep(5); n = dump(); shot("as-list"); inlist = subjects(n); say("   the list reads:", texts(n)[:40])
check("the list holds the mails of every account, newest first", len(inlist) >= 4 and inlist == want[:len(inlist)] and len({OF[s][0] for s in inlist}) >= 3, [inlist, [OF[s] for s in inlist]])
if inlist:
    tap([x for x in n if x["text"] == inlist[1]][0]); got, took = shown(); shot("list-opened")
    check(f"one of them opens ({took + 1.5:.1f} s)", got == inlist[1], [got, inlist[1]])
    got, took = swipe("left"); check("and is swiped to the next of the list", got == want[2], [got, want[2]])
    key("4"); time.sleep(2.5); n = dump(); shot("list-again"); check("Back: the list", subjects(n)[:3] == inlist[:3], texts(n)[:14])

say("== a mail in another language")
def menu_translate():
    n = dump(); h = [x for x in n if x["desc"] == "More options" and x["y"] < 400]
    if h: tap(h[-1])
    return press("Translate", wait=6)
def english(seconds=30):
    t0 = time.time()
    while time.time() - t0 < seconds:
        n = dump()
        if any("EN-" in t for t in texts(n)): return n, time.time() - t0
    return [], seconds
def open_named(subject):
    for _ in range(4):
        if find(dump(), "Search"): break
        key("4"); time.sleep(2)
    if not press("Search"): bad("no Search"); return False
    time.sleep(1.5); front() and adb("shell", "input", "text", subject.replace(" ", "%s")); time.sleep(6)
    h = [x for x in dump() if x["text"] == subject and x["y"] > 300]
    if not h: bad("not found: " + subject, texts(dump())[:14]); return False
    tap(h[0]); time.sleep(3); return True
STAND = "20180" in open(os.path.join(REPO, "eumail/android/layer/kotlin/EumailTranslateCore.kt")).read()
if not STAND: say("   NOT RUN: this build has Mozilla's translator, whose files are never fetched here")
elif open_named("Kurze Frage"):
    ok("one line in German above a long English quote is told as German") if sees("This mail is in German", 25, part=True) else bad("one line in German is not told", texts(dump())[:16])
    shot("german-line"); press("Translate to English"); time.sleep(3)
    if find(dump(), "Translate to English"): press("Translate to English")      # (the size is said first on a metered connection)
    n, took = english(); shot("german-line-part"); t = texts(n)
    check(f"its English is on screen {took:.1f} s after, while the quote is still on its way or folded", any("EN-Passt" in x for x in t), t[:16])
    check("the web view's quick arithmetic is the one in use", any("EN-ten-quickly" in x for x in t), t[:16])
    if open_named("Zettel"):
        time.sleep(3); t = texts(dump()); check("words no one can tell a language from: no line", not any("This mail is in" in x for x in t), t[:14])
        check("Translate is in the mail's menu", menu_translate()); time.sleep(2); n = dump(); shot("from-which")
        check("and asks from which language", "Translate from" in texts(n) and "German" in texts(n), texts(n)[:20])
        press("German"); n, took = english(); shot("from-german"); check(f"picked, it is translated ({took:.1f} s)", bool(n), texts(dump())[:14])
    if open_named("Gartenplan"):
        sees("German", 20, part=True); time.sleep(6); shot("long"); press("Translate to English", wait=3)
        n, took = english(20); shot("long-pressed"); check(f"a long one, its language's files here: words in English {took:.1f} s after the press", bool(n), texts(dump())[:14])

crash = adb("shell", "logcat -d -t 4000 | grep -E -A3 'FATAL EXCEPTION|ANR in com.eumeter.eumail' | tail -12").strip()
check("nothing broke in eumail", PKG not in crash and "FATAL" not in crash, crash[-400:])
summary(); sys.exit(1 if failed else 0)
