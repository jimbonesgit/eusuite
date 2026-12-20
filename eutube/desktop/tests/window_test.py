#!/usr/bin/env python3
"""eutube's window on the computer, installed and started by its own scripts in a home made up for the test, headless, against
a STAND-IN for YouTube's pages (standin.py) and a stand-in phone. YouTube is never asked anything.

    scripts/eu-run eutubewindow -- python3 eutube/desktop/tests/window_test.py [--keep]
"""
import json, os, shutil, socket, subprocess, sys, tempfile, threading, urllib.request
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE); REPO = os.path.realpath(os.path.join(HERE, "..", "..", "..")); EUB = os.path.join(REPO, "eubrowser", "desktop", "layer")
import standin
failed, PHONE = [], {}
def check(ok, what, got=None):
    print(("  ok    " if ok else "  FAIL  ") + what + ("" if ok else "  got: %r" % (got,)))
    if not ok: failed.append(what)

class Web(standin.Web):
    def do_GET(self):
        if self.path == "/go": threading.Thread(target=phone, daemon=True).start(); return self.send("text/plain", b"ok")
        super().do_GET()
standin.Web = Web
def phone():
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM); s.settimeout(5); s.sendto(b"M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: urn:dial-multiscreen-org:service:dial:1\r\n\r\n", ("127.0.0.1", UDP))
        at = [l.split(": ", 1)[1] for l in s.recv(2048).decode().split("\r\n") if l.startswith("LOCATION")][0]
        with urllib.request.urlopen(at, timeout=5) as r: apps = r.headers["Application-URL"]
        PHONE["launch"] = urllib.request.urlopen(urllib.request.Request(apps + "YouTube", data=b"pairingCode=phone-1&theme=cl"), timeout=5).status
    except Exception as e: PHONE["error"] = repr(e)

work = tempfile.mkdtemp(prefix="eutube-window-test-")
try:
    me = standin.serve(); s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM); s.bind(("127.0.0.1", 0)); UDP = s.getsockname()[1]; s.close()
    home, eb, result = work + "/home", work + "/eb", work + "/result.json"; os.makedirs(home + "/.local/share/icons/hicolor/64x64/apps"); os.makedirs(eb); os.makedirs(work + "/run", mode=0o700)
    shutil.copytree(os.path.expanduser("~/.local/share/eubrowser/firefox"), eb + "/firefox", symlinks=True, ignore=shutil.ignore_patterns("updated", "updates", "active-update.xml")); shutil.copytree(EUB, eb + "/layer")
    shutil.copy(EUB + "/autoconfig.js", eb + "/firefox/defaults/pref/")
    open(eb + "/firefox/eubrowser.cfg", "w").write(open(EUB + "/eubrowser.cfg").read() + '\n(function () { try { var r = getenv("EUTUBE_TV_SELFTEST"); if (r) ChromeUtils.importESModule("resource://eubrowser-eutube/WindowSelfTest.sys.mjs").start(r); } catch (e) { Components.utils.reportError(e); } })();\n')
    env = {k: v for k, v in os.environ.items() if k in ("PATH", "LANG", "USER", "LOGNAME", "EU_JOB")}
    env.update(HOME=home, XDG_RUNTIME_DIR=work + "/run", EUBROWSER_HOME=eb, EUTUBE_HOME=work + "/eutube", EU_FRESH="1", MOZ_HEADLESS="1", MOZ_HEADLESS_WIDTH="1600", MOZ_HEADLESS_HEIGHT="1000", EUTUBE_TV_SITE=me, EUTUBE_TV_HOME=me + "/tv", EUTUBE_TV_MARKS=me, EUTUBE_TV_SHOTS=me, EUTUBE_TV_FILMS=me + "/films", EUTUBE_TV_UDP=str(UDP), EUTUBE_TV_SELFTEST=result)

    if os.environ.get("EUTUBE_SHOTS"): env["EUTUBE_SHOTS"] = os.environ["EUTUBE_SHOTS"]
    # the installer, as install-desktop.sh runs it: another app's picture and the cache written just before, within the same second
    icons = home + "/.local/share/icons/hicolor"; open(icons + "/64x64/apps/another.png", "wb").write(standin.picture(.1))
    subprocess.run(["gtk-update-icon-cache", "-q", "-t", icons], check=True); subprocess.run(["bash", os.path.join(HERE, "..", "install.sh")], env=env, check=True, stdout=subprocess.DEVNULL)
    now = os.stat(icons + "/icon-theme.cache").st_mtime
    for p, _, _ in os.walk(icons): os.utime(p, (now, now))
    subprocess.run(["bash", os.path.join(HERE, "..", "install.sh")], env=env, check=True, stdout=subprocess.DEVNULL)
    found = subprocess.run([sys.executable, "-c", "import gi,sys\ngi.require_version('Gtk','3.0')\nfrom gi.repository import Gtk\nt=Gtk.IconTheme.new(); t.prepend_search_path(sys.argv[1]); i=t.lookup_icon('eutube',64,0); print(i and i.get_filename())", os.path.dirname(icons)], env=env, capture_output=True, text=True).stdout.strip()
    check(found.startswith(home), "the menu and the dock find eutube's picture", found)
    entry = open(home + "/.local/share/applications/eutube.desktop").read(); check("StartupWMClass=eutube" in entry and "Icon=eutube" in entry and "Exec=%s/.local/bin/eutube %%u" % home in entry, "its menu entry", entry)

    shutil.copy(os.path.join(HERE, "WindowSelfTest.sys.mjs"), work + "/eutube/layer/"); os.makedirs(work + "/eutube/profile")
    open(work + "/eutube/profile/user.js", "w").write("".join('user_pref("%s", %s);\n' % kv for kv in standin.CLOSED.items()))
    # as the whole-screen television page of before left it
    open(work + "/eutube/profile/xulstore.json", "w").write('{"chrome://browser/content/browser.xhtml":{"main-window":{"sizemode":"fullscreen"}}}')
    # (what eutube is closed for is opened by the launcher; here only what it was asked for is wanted, not a second run)
    script = home + "/.local/bin/eutube"; t = open(script).read(); assert "  case \"$way\" in" in t; open(script, "w").write(t.replace("  case \"$way\" in", "  printf '%s\\n%s' \"$way\" \"$address\" > \"$APP/asked\"; exit 0\n  case \"$way\" in"))
    p = subprocess.run([script], env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=200); log = p.stdout.decode(errors="replace")
    asked = open(work + "/eutube/asked").read().split("\n") if os.path.exists(work + "/eutube/asked") else None
    if not os.path.exists(result) and not asked: raise SystemExit(log[-4000:] + "\nno result")
    r = json.load(open(result)) if os.path.exists(result) else {}
    if "error" in r or not r: print("\n".join(l for l in log.splitlines() if "eutube" in l.lower())[-3000:]); print(json.dumps(r, indent=1), PHONE); raise SystemExit(1)
    Y = "https://www.youtube.com"
    check(r["ordinary"] == [Y + "/feed/history", Y + "/watch?v=abcdefghijk&t=9s", Y + "/@maker", Y + "/playlist?list=WL", "https://music.youtube.com/x", None, None, None], "YouTube's addresses are known, others are words", r["ordinary"])
    check(r["places"] == [{"browse": "https://example.org/a"}, {}, {"go": "https://accounts.google.com/x"}, {"browse": "https://example.org/"}, {"go": Y + "/watch?v=abcdefghijk"}, {}, {"browse": "https://notyoutube.com/"}], "links out go to the person's browser, YouTube's stay", r["places"])
    check(r["zones"] == ["de", "us", "", ""], "the country is the clock's place, and none where that says none", r["zones"])
    check(r["resume"] == [40, 0, 0, "1:02:05", "1:01"], "where to go on", r["resume"])
    check(r["first"][:5] == [False, False, "block", "none", "eutube"] and r["first"][5].endswith("/eutube.png"), "it opens as a window, on the start page, though it was left on the whole screen", r["first"]); check(r["icon"] == 256, "the mark is drawn in it", r["icon"])
    check(r["sized"] == [1280, 820], "of an ordinary size", r["sized"]); check(r["results"] == "tube", "a search"); check(r["field"], "one search field, not two")
    check(r["full"] and r["fullBar"] == "none", "the video fills the screen by the bar's button, the bar gone", r["fullBar"]); check(r["title"] == "eutube", "back, and back to the start page", r["title"])
    check(r["kept"] == [["Bread at home", "A maker"]], "what was watched is offered again", r["kept"]); check(r["straight"], "back from a doorway is the start page"); check(r["undone"], "cleared, and undone"); check(r["f11"], "F11, and Escape leaves")
    check(r["menu"] == ["Skip marked parts", "Phones can find this computer", "Films and series", "Use as a TV screen"] and r["shut"], "the gear", r["menu"])
    check(PHONE.get("launch") == 201 and r["phone"] == [False, True, 2], "a phone gets the television page, in the window", [PHONE, r["phone"]])
    check(r["again"] == ["start", 2], "opened again: the same window, as it was", r["again"]); check(r["handed"] == 2, "an address handed over is opened in it", r["handed"]); check(r["own"], "where the page has no search field, ours is there")
    check(asked and asked[0] == "tv" and "v=standinaaaD" in asked[1], "the TV screen is asked for, with the video that was on", asked)
    print("all passed" if not failed else "%d FAILED" % len(failed))
finally:
    if "--keep" in sys.argv: print(work)
    else: shutil.rmtree(work, ignore_errors=True)
sys.exit(1 if failed else 0)
