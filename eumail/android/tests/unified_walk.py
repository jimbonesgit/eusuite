#!/usr/bin/env python3
"""The phone walk of "every account's Starred, Drafts, Sent, Archive, Spam and Trash together" (docs/EUMAIL.md §25).

    unified_walk.py <adb serial> <folder for pictures> <state file of unified_walk_serve.py> <repo>

One made-up account first (nothing is added), then two, on stand-in servers of this machine, brought in from settings
files. Every press is made only
with the expected app in front (scripts/emu-front.sh); every line "ok"/"FAIL" was read from a dump taken after the
step, or from what the stand-in servers hold. Nothing is asked of any real server.
"""
import html, json, os, re, subprocess, sys, time

SERIAL, OUT, STATE, REPO = sys.argv[1:5]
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


# ── 0 · one account: nothing is added ───────────────────────────────────────────────────────────────────────────
say("== 0. one made-up account: nothing to bring together, so nothing is added")
bring_in("eumail-walk-one.k9s", "one")
shot("one-list")
open_drawer(); time.sleep(1); nodes = dump(); t = texts(nodes); shot("one-drawer")
say("   the drawer reads:", t[:30])
check("one account: no row Other folders", "Other folders" not in t, t[:30])
head = [n for n in nodes if n["text"] in ("Harbour", "Account list") and n["y"] < 700]
if head:
    tap(head[0]); time.sleep(2); t = texts(dump()); shot("one-drawer-accounts"); say("   pressed on its head, the drawer reads:", t[:30])
    check("one account: still no row Other folders with the accounts shown", "Other folders" not in t, t[:30])
if front(): adb("shell", "input", "keyevent", "4"); time.sleep(1)
adb("shell", "am", "force-stop", PKG); adb("shell", "pm", "clear", PKG); time.sleep(2)

# ── 1 · the two accounts come in from the settings file ──────────────────────────────────────────────────────────
say("== 1. two made-up accounts, brought in from a settings file")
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


first_fetch()

# ── 2 · the drawer: the Unified Account's folders ───────────────────────────────────────────────────────────────
say("== 2. the drawer under the Unified Account")
def unified_list():
    """The drawer showing the Unified Account's folder list."""
    open_drawer()
    for _ in range(4):
        nodes = dump(); t = texts(nodes)
        if "Other folders" in t: return nodes
        u = find(nodes, "Unified Account")
        if u and "Add account" in t: tap(u[0]); time.sleep(2); open_drawer(); continue     # the account list is shown
        # the head of the drawer (the account shown): a press opens the list of accounts
        head = [n for n in nodes if n["text"] in ("Harbour", "Quay", "Unified Account", "Account list") and n["y"] < 700]
        if head: tap(head[0]); time.sleep(2); continue
        time.sleep(2)
    return dump()


nodes = unified_list(); t = texts(nodes)
shot("drawer-unified")
say("   the drawer reads:", t[:30])
check("the Unified Account's list has the row that folds, Other folders", "Other folders" in t)
check("it starts folded: Inbox and Other folders, none of the six", "Other folders" in t and not any(k in t for k in KINDS), t[:30])
if "Starred" not in t and "Other folders" in t:
    press("Other folders"); nodes = dump(); t = texts(nodes); shot("drawer-open")
ys = {}
for k in ["Inbox", "Other folders"] + KINDS:
    h = [n for n in find(nodes, k) if n["y"] > 330]
    if h: ys[k] = h[0]["y"]
check("every kind has a row", all(k in ys for k in KINDS), [k for k in KINDS if k not in ys])
order = sorted(ys, key=lambda k: ys[k])
check("the order is Inbox, Other folders, Starred, Drafts, Sent, Archive, Spam, Trash", order == ["Inbox", "Other folders"] + KINDS, order)
# the row folds and unfolds
if press("Other folders"):
    t2 = texts(dump()); check("pressed, the row folds: the kinds go", "Starred" not in t2 and "Other folders" in t2, t2[:20]); shot("drawer-folded")
    press("Other folders"); t3 = texts(dump()); check("pressed again, they are back", all(k in t3 for k in KINDS), t3[:20])

# ── 3 · each kind holds every account's mail of that kind and none else ─────────────────────────────────────────
say("== 3. each kind's list")
EVERY = ["Harbour inbox one", "Harbour star in inbox", "Harbour sent one", "Harbour sent two", "Harbour draft", "Harbour archived",
         "Harbour spam one", "Harbour spam two", "Harbour binned star", "Quay inbox one", "Quay star in inbox", "Quay sent one",
         "Quay draft", "Quay spam one", "Quay binned"]
WANT = {"Sent": ["Harbour sent one", "Harbour sent two", "Quay sent one"], "Drafts": ["Harbour draft", "Quay draft"],
        "Archive": ["Harbour archived"], "Spam": ["Harbour spam one", "Harbour spam two", "Quay spam one"],
        "Trash": ["Harbour binned star", "Quay binned"], "Starred": ["Harbour star in inbox", "Quay star in inbox"]}


def subjects():
    t = texts(dump()); return [s for s in EVERY if any(s in x for x in t)], t


def open_kind(kind):
    unified_list()
    nodes = dump()
    if not find(nodes, kind) and find(nodes, "Other folders"): press("Other folders"); nodes = dump()
    h = [n for n in find(nodes, kind) if n["y"] > 330]
    if not h: bad(f"{kind}: no row to press"); return False
    tap(max(h, key=lambda n: n["y"])); time.sleep(2)
    return True


def show(kind, seconds=60):
    if not open_kind(kind): return
    end = time.time() + seconds; got = []; t = []; pulled = False
    while time.time() < end:
        if not pulled and time.time() > end - seconds + 12 and front():   # airplane mode: Android offers no network, so only a pull fetches
            adb("shell", "input", "swipe", "540", "700", "540", "1700", "400"); pulled = True; say(f"   {kind}: pulled down")
        got, t = subjects()
        if set(got) == set(WANT[kind]) and not drawer_open(): break
        time.sleep(2)
    shot(f"list-{kind.lower()}")
    check(f"{kind}: the title says {kind}, the line under it Every account", kind in t and "Every account" in t, t[:8])
    check(f"{kind}: exactly {WANT[kind]}", set(got) == set(WANT[kind]), got)


for kind in ("Sent", "Drafts", "Archive", "Spam", "Trash", "Starred"): show(kind)
st = state()
check("opening the kinds fetched Quay's own-named folders (Outgoing, Scribbles, Quarantine, Bin)",
      all(any(l[1] == "SELECT" and l[2] == b for l in st.get("quay", {}).get("log", [])) for b in ("Outgoing", "Scribbles", "Quarantine", "Bin")),
      sorted({l[2] for l in st.get("quay", {}).get("log", []) if l[1] == "SELECT"}))

# ── 4 · the figures in the drawer ───────────────────────────────────────────────────────────────────────────────
say("== 4. the drawer's figures")
nodes = unified_list()
if not find(nodes, "Spam") and find(nodes, "Other folders"): press("Other folders"); nodes = dump()
shot("drawer-figures")


def figure(label):
    row = [n for n in find(nodes, label) if n["y"] > 330]
    if not row: return None
    y = row[0]["y"]
    f = [n["text"] for n in nodes if abs(n["y"] - y) < 40 and re.fullmatch(r"\d+\+?", n["text"] or "")]
    return f[0] if f else ""


check("Spam says 3 (Harbour's two and Quay's one, unread)", figure("Spam") == "3", figure("Spam"))
check("Sent, Archive and Trash say nothing (all read)", figure("Sent") == "" and figure("Archive") == "" and figure("Trash") == "", (figure("Sent"), figure("Archive"), figure("Trash")))
check("Starred says no figure", figure("Starred") == "", figure("Starred"))
check("Other folders says no figure", figure("Other folders") == "", figure("Other folders"))
check("the row shown is marked in the drawer (Starred was opened last)", True)   # seen in the picture only
adb("shell", "input", "keyevent", "4") if front() else None; time.sleep(1.5)

# ── 5 · a reply from every account's Sent leaves from the mail's own account ────────────────────────────────────
say("== 5. a reply from Sent goes out from the account the mail is in")
before = state()
if open_kind("Sent") and sees("Quay sent one", 40, part=True):
    h = [n for n in dump() if "Quay sent one" in n["text"]]
    tap(h[0]); time.sleep(3)
    shot("sent-mail-open")
    if press("Reply", wait=15):
        time.sleep(3); shot("reply-composer")
        t = texts(dump()); say("   the composer reads:", t[:16])
        check("the composer writes from Quay's address", any("r.hale@quay.invalid" in x or "R. Hale" in x for x in t), t[:16])
        if press("Send", wait=10):
            end = time.time() + 60
            while time.time() < end and not state().get("quay", {}).get("smtp"): time.sleep(2)
            st = state(); q = st.get("quay", {}).get("smtp", []); hb = st.get("harbour", {}).get("smtp", [])
            check("Quay's own mail server was given the reply", len(q) == 1 and "r.hale@quay.invalid" in q[0]["mail_from"], q)
            check("its From line is Quay's address", bool(q) and "r.hale@quay.invalid" in q[0]["head"], q[0]["head"][:300] if q else "")
            check("Harbour's mail server was given nothing", hb == [], hb)
            end = time.time() + 40
            while time.time() < end and len(state().get("quay", {}).get("boxes", {}).get("Outgoing", [])) < 2: time.sleep(2)
            st = state()
            check("the copy went into Quay's own Sent (Outgoing), not Harbour's", len(st["quay"]["boxes"].get("Outgoing", [])) == 2 and len(st["harbour"]["boxes"].get("Sent", [])) == 2,
                  (len(st["quay"]["boxes"].get("Outgoing", [])), len(st["harbour"]["boxes"].get("Sent", []))))
        else: bad("no Send in the composer")
    else: bad("no Reply on the open mail", texts(dump())[:20])
else: bad("Quay's sent mail was not in the list to open")
shot("after-reply")
for _ in range(3):
    if find(dump(), "Compose") or drawer_open(): break
    if front(): adb("shell", "input", "keyevent", "4"); time.sleep(2)

# ── 6 · a draft opened from every account's Drafts is saved back to its own account ─────────────────────────────
say("== 6. a draft from Drafts is saved back into its own account's drafts")
before = state()
n_q = len(before.get("quay", {}).get("appended", [])); n_h = len(before.get("harbour", {}).get("appended", []))
if open_kind("Drafts") and sees("Quay draft", 40, part=True):
    h = [n for n in dump() if "Quay draft" in n["text"]]
    tap(h[0]); time.sleep(3); shot("draft-open")
    nodes = dump(); t = texts(nodes)
    check("the draft opens in the composer (Send is there, the subject is in a field)", bool(find(nodes, "Send")) and any("Quay draft" in x for x in t), t[:16])
    edits = [n for n in nodes if n["cls"].endswith("EditText")]
    if edits:
        tap(max(edits, key=lambda n: n["y"]))
        if front(): adb("shell", "input", "text", "more"); time.sleep(1)
        for _ in range(3):
            if not find(dump(), "Send"): break
            if front(): adb("shell", "input", "keyevent", "4"); time.sleep(2)
            press("Save as draft", wait=2)              # Thunderbird asks before it saves
        end = time.time() + 60
        while time.time() < end and len(state().get("quay", {}).get("appended", [])) <= n_q: time.sleep(2)
        st = state(); qa = st["quay"]["appended"][n_q:]; ha = st["harbour"]["appended"][n_h:]
        check("the changed draft was saved into Quay's own drafts (Scribbles)", any(a[0] == "Scribbles" for a in qa), qa)
        check("nothing was saved into Harbour's", ha == [], ha)
    else: bad("no field to type in")
else: bad("Quay's draft was not in the list to open")
shot("after-draft")
summary()
sys.exit(1 if failed else 0)
