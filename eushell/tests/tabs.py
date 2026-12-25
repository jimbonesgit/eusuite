"""Run by run.sh inside its private desktop: tabs go between real programs, and stand where they should."""
import json, os, socket, subprocess, sys, time, zipfile

RUN, HOME, OUT = os.environ["XDG_RUNTIME_DIR"], os.environ["HOME"], "/tmp/out"
assert os.listdir(HOME) and not os.path.exists(HOME + "/eumeter"), "this home must be the empty one"
# WHERE THE PROGRAMS STAND IN HERE, AND NEVER /opt (2026-12-25): the computer sees this desktop's programs in its own
# process list, and its updater (eu-apply-updates) takes any program under /opt/<app>/ for the installed app, running. A
# play held back a real update for as long as it ran.
OPT = "/tmp/opt"
bad = 0


def check(what, yes, more=""):
    global bad
    bad += not yes
    print(("ok    " if yes else "WRONG ") + what + (f"   {more}" if more and not yes else ""), flush=True)
    return yes


def ask(app, **req):
    try:
        with socket.socket(socket.AF_UNIX) as s:
            s.settimeout(12); s.connect(f"{RUN}/eu/{app}.sock"); s.sendall((json.dumps(req) + "\n").encode())
            return json.loads(s.makefile().readline() or "null") or {}
    except (OSError, ValueError):
        return {}


def tab(app, act, **more):
    return ask(app, op="tab", v=1, act=act, **more)


def shell(js):
    r = subprocess.run(["gdbus", "call", "--session", "--dest", "org.gnome.Shell", "--object-path", "/org/gnome/Shell", "--method", "org.gnome.Shell.Eval", js], capture_output=True, text=True).stdout.strip()
    i = r.find("'"); return json.loads(r[i + 1:r.rfind("'")].replace("\\\\", "\\").replace("\\'", "'") or "null") if r.startswith("(true") else None


def windows():
    """Every window: program, title, seen, and where its frame is."""
    got = shell("global.get_window_actors().map(a => { const w = a.meta_window, r = w.get_frame_rect(); return {pid: w.get_pid(), title: w.get_title(), seen: a.visible && !w.minimized, at: [r.x, r.y, r.width, r.height]}; })") or []
    for w in got:
        try:
            w["app"] = os.readlink(f"/proc/{w['pid']}/exe").split("/opt/")[1].split("/")[0].replace("coda-qt", "euoffice")
        except (OSError, IndexError):
            w["app"] = "?"
    return got


def until(f, seconds=25):
    end = time.time() + seconds
    while time.time() < end:
        v = f()
        if v:
            return v
        time.sleep(0.4)
    return f()


def shot(name):
    subprocess.run(["gdbus", "call", "--session", "--dest", "org.gnome.Shell.Screenshot", "--object-path", "/org/gnome/Shell/Screenshot", "--method", "org.gnome.Shell.Screenshot.Screenshot", "false", "false", f"{OUT}/{name}.png"], capture_output=True)


def inside(host, page):
    (x, y, w, h), (X, Y, W, H) = host["at"], page["at"]
    return X >= x - 1 and Y > y and X + W <= x + w + 1 and Y + H <= y + h + 1 and W > 300 and H > 200


def start(app, *args):
    subprocess.Popen([f"{OPT}/{app}/bin/{app}", *args], stdout=open(f"{OUT}/{app}.log", "w"), stderr=subprocess.STDOUT)
    return until(lambda: ask(app, op="hello").get("ok"), 40)


def dump(app):
    """What its threads are doing and what it wrote down, beside the pictures: a page that never came up is usually a busy window thread."""
    for pid in subprocess.run(["pgrep", "-f", f"^{OPT}/{app}/bin/{app}"], capture_output=True, text=True).stdout.split():
        open(f"{OUT}/{app}-threads.txt", "wb").write(subprocess.run(["jstack", pid], capture_output=True).stdout)
    subprocess.run(f"find ~ -name '*.log' -path '*{app}*' -exec cp -t {OUT} {{}} +", shell=True)


def laid(owner, host):
    """The page of [owner] seen inside [host]'s window, and no other window of [owner]'s seen."""
    ws = windows()
    hs, ps = [w for w in ws if w["app"] == host and w["seen"]], [w for w in ws if w["app"] == owner and w["seen"]]
    return len(ps) == 1 and any(inside(h, ps[0]) for h in hs)


def doc(path, text):
    ct = '<?xml version="1.0"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>'
    rel = '<?xml version="1.0"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="r1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>'
    body = f'<?xml version="1.0"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>{text}</w:t></w:r></w:p></w:body></w:document>'
    with zipfile.ZipFile(path, "w") as z:
        z.writestr("[Content_Types].xml", ct); z.writestr("_rels/.rels", rel); z.writestr("word/document.xml", body)


check("eushell is on", until(lambda: os.path.exists(f"{RUN}/eu/eushell.sock"), 15))
shell("Main.overview.hide()")                  # (a fresh GNOME starts in its overview, where no window is where it says)
os.makedirs(HOME + "/record"); os.makedirs(HOME + "/.config/eumeter", exist_ok=True)      # (an empty record: without one eumeter is its welcome page, and lends nothing)
open(HOME + "/.config/eumeter/desktop.properties", "w").write(f"folder={HOME}/record\n")
check("euhome runs", start("euhome"))
check("eumeter runs", start("eumeter"))
until(lambda: len(windows()) >= 2)

# ── eumeter's own tab, into euhome and back
mine = until(lambda: tab("eumeter", "list").get("tabs"))
if check("eumeter names its tabs", mine):
    t = mine[0]["tab"]; time.sleep(6)      # (a program learns that eushell is there some seconds in)
    check("eumeter gives one to euhome", tab("eumeter", "give", tab=t, host="euhome").get("ok"))
    check("it is laid over euhome's page, and eumeter's window steps aside", until(lambda: laid("eumeter", "euhome")), windows()); shot("1-eumeter-in-euhome")
    check("eumeter says where it is", any(x.get("host") == "euhome" for x in tab("eumeter", "list").get("tabs", [])))

# ── one-page apps
for app in os.environ.get("EUT_ONE", "eustudio eusync").split():
    check(f"{app} runs, started for its tab", start(app, "--wait"))
    check(f"{app} shows no window of its own", not any(w["app"] == app and w["seen"] for w in windows()), windows())
    p = until(lambda: tab(app, "list").get("tabs")); time.sleep(6)
    if check(f"{app} names its page", p):
        check(f"{app} gives it to euhome", tab(app, "give", tab=p[0]["tab"], host="euhome").get("ok"))
        check(f"{app} is laid over euhome's page", until(lambda: laid(app, "euhome")), [tab(app, "list"), windows()]) or dump(app); shot(f"2-{app}-in-euhome")

# ── a document of euoffice's, into eumeter
d = HOME + "/Report.docx"; doc(d, "A document in another app's window")
check("euoffice runs", start("euoffice", d))
docs = until(lambda: [x for x in tab("euoffice", "list").get("tabs", []) if x["title"].startswith("Report")], 45)
if check("euoffice names its document", docs, tab("euoffice", "list")):
    time.sleep(8); t = docs[0]["tab"]
    check("euoffice gives it to euhome", tab("euoffice", "give", tab=t, host="euhome").get("ok"))
    check("it is laid over euhome's page", until(lambda: laid("euoffice", "euhome")), windows()); time.sleep(2); shot("3-euoffice-in-euhome")
    subprocess.run(["pkill", "-f", f"{OPT}/euhome/lib|{OPT}/euhome/bin/euhome"])
    check("euhome killed: the document is in euoffice's own window again", until(lambda: any(w["app"] == "euoffice" and w["seen"] and w["title"].startswith("Report.docx") and " · " not in w["title"] for w in windows()), 40), windows()); shot("4-home-again")
    check("still the same tab", any(x["tab"] == t and not x["host"] for x in tab("euoffice", "list").get("tabs", [])))
    check("eumeter's tab is home too", until(lambda: any(w["app"] == "eumeter" and w["seen"] for w in windows()) and not any(x.get("host") for x in tab("eumeter", "list").get("tabs", [])), 30), windows())

print(f"{bad} WRONG" if bad else "all ok"); sys.exit(bool(bad))
