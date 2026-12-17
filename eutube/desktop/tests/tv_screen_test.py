#!/usr/bin/env python3
"""eutube on the computer, in a real headless copy of the engine, against a STAND-IN television page, a stand-in
SponsorBlock and a stand-in phone, all on this computer. YouTube is never asked anything, so this says nothing about
how YouTube's own page takes a pairing code or which names it gives its television page to.

    scripts/eu-run eutubetest -- python3 eutube/desktop/tests/tv_screen_test.py [--keep]
"""
import http.server, json, os, shutil, socket, subprocess, sys, tempfile, threading, urllib.parse as U, urllib.request, wave
HERE = os.path.dirname(os.path.abspath(__file__)); REPO = os.path.join(HERE, "..", "..", ".."); LAYER = os.path.join(HERE, "..", "layer"); EUB = os.path.join(REPO, "eubrowser", "desktop", "layer")
ENGINE = os.path.expanduser("~/.local/share/eubrowser/firefox"); ASKED, PHONE = [], {}

PAGE = r"""<!doctype html><title>tv</title><script>
document.title = "tv " + navigator.userAgent.includes("TV");
fetch("/answer").then(r => r.json()).then(a => fetch("/answer").then(r => r.text()).then(t => { const b = JSON.parse(t);
  document.title = "tv read " + JSON.stringify([a, b]); if (location.hash.startsWith("#/watch")) play(); }));
function play() { const c = document.createElement("canvas"), v = document.createElement("video"); document.body.append(v); v.muted = true; v.src = "/clip"; v.play();
  let was = 0; v.ontimeupdate = () => { if (v.currentTime - was > 2) document.title = "at " + v.currentTime.toFixed(1) + " from " + was.toFixed(1); was = v.currentTime; }; }
</script><body>"""
ANSWER = {"videoDetails": {"title": "kept"}, "adPlacements": [1], "playerAds": [2], "rows": [{"videoRenderer": 1}, {"adSlotRenderer": {"x": 1}}, {"shelf": {"items": [{"tileRenderer": 2}, {"adSlotRenderer": 3}]}}]}

class Web(http.server.BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def do_GET(self):
        u = U.urlsplit(self.path); ASKED.append(self.path); kind, body = "text/html", PAGE.encode()
        if u.path == "/answer": kind, body = "application/json", json.dumps(ANSWER).encode()
        elif u.path == "/clip":
            data = open(CLIP, "rb").read(); r = self.headers.get("Range"); lo = int(r.split("=")[1].split("-")[0]) if r else 0
            self.send_response(206 if r else 200); self.send_header("Content-Type", "audio/wav"); self.send_header("Accept-Ranges", "bytes"); self.send_header("Content-Length", str(len(data) - lo))
            if r: self.send_header("Content-Range", "bytes %d-%d/%d" % (lo, len(data) - 1, len(data)))
            self.end_headers(); self.wfile.write(data[lo:]); return
        elif u.path.startswith("/api/skipSegments/"):
            kind, body = "application/json", json.dumps([{"videoID": "zzzzzzzzzzz", "segments": [{"segment": [0, 9], "category": "sponsor", "actionType": "skip"}]},
                {"videoID": "abcdefghijk", "segments": [{"segment": [1.0, 7.0], "category": "sponsor", "actionType": "skip"}]}]).encode()
        elif u.path == "/go": threading.Thread(target=phone, daemon=True).start(); body = b"ok"
        self.send_response(200); self.send_header("Content-Type", kind); self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)

def phone():
    """What the phone's eutube does (core/Dial.kt): search, description, the app, its own pairing code."""
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM); s.settimeout(5)
        s.sendto(b"M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: urn:other:1\r\n\r\n", ("127.0.0.1", UDP))
        s.sendto(b"M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: urn:dial-multiscreen-org:service:dial:1\r\n\r\n", ("127.0.0.1", UDP))
        PHONE["answer"] = s.recv(2048).decode(); at = [l.split(": ", 1)[1] for l in PHONE["answer"].split("\r\n") if l.startswith("LOCATION")][0]
        with urllib.request.urlopen(at, timeout=5) as r: PHONE["dd"] = r.read().decode(); apps = r.headers["Application-URL"]
        with urllib.request.urlopen(apps + "YouTube", timeout=5) as r: PHONE["app"] = r.read().decode()
        with urllib.request.urlopen(urllib.request.Request(apps + "YouTube", data=b"pairingCode=phone-1&theme=cl"), timeout=5) as r: PHONE["launch"] = r.status
    except Exception as e: PHONE["error"] = repr(e)

work = tempfile.mkdtemp(prefix="eutube-tv-test-"); failed = []
try:
    CLIP = os.path.join(work, "clip.wav")
    with wave.open(CLIP, "wb") as w: w.setnchannels(1); w.setsampwidth(1); w.setframerate(8000); w.writeframes(bytes([128]) * 8000 * 12)   # twelve quiet seconds
    engine = os.path.join(work, "firefox"); shutil.copytree(ENGINE, engine, symlinks=True)
    for name in ("updated", "updates", "active-update.xml"):
        x = os.path.join(engine, name); shutil.rmtree(x, ignore_errors=True) if os.path.isdir(x) else os.path.exists(x) and os.remove(x)
    shutil.copy(os.path.join(EUB, "autoconfig.js"), os.path.join(engine, "defaults", "pref", "autoconfig.js"))
    for name in os.listdir(EUB):
        if os.path.isdir(os.path.join(EUB, name)): shutil.copytree(os.path.join(EUB, name), os.path.join(engine, "eubrowser-" + name), dirs_exist_ok=True)
    shutil.copytree(LAYER, os.path.join(engine, "eubrowser-eutube"), dirs_exist_ok=True); shutil.copy(os.path.join(HERE, "TvScreenSelfTest.sys.mjs"), os.path.join(engine, "eubrowser-eutube"))
    open(os.path.join(engine, "eubrowser.cfg"), "w").write(open(os.path.join(EUB, "eubrowser.cfg")).read() + '\n(function () { try { var r = getenv("EUTUBE_TV_SELFTEST"); if (r) ChromeUtils.importESModule("resource://eubrowser-eutube/TvScreenSelfTest.sys.mjs").start(r); } catch (e) { Components.utils.reportError(e); } })();\n')
    web = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Web); threading.Thread(target=web.serve_forever, daemon=True).start(); me = "http://127.0.0.1:%d" % web.server_address[1]
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM); s.bind(("127.0.0.1", 0)); UDP = s.getsockname()[1]; s.close()
    profile, home, result = (os.path.join(work, x) for x in ("profile", "home", "result.json")); os.makedirs(profile); os.makedirs(home)
    with open(os.path.join(profile, "user.js"), "w") as f:
        for k, v in [("network.proxy.type", "1"), ("network.proxy.http", '"127.0.0.1"'), ("network.proxy.http_port", "9"), ("network.proxy.ssl", '"127.0.0.1"'), ("network.proxy.ssl_port", "9"), ("app.update.disabledForTesting", "true"),
                     ("network.captive-portal-service.enabled", "false"), ("network.connectivity-service.enabled", "false"), ("services.settings.server", '"data:,#remote-settings-dummy/v1"'), ("devtools.console.stdout.chrome", "true"), ("devtools.console.stdout.content", "true")]:
            f.write('user_pref("%s", %s);\n' % (k, v))
    env = dict(os.environ, EUTUBE_TV="1", EUTUBE_TV_SELFTEST=result, EUTUBE_TV_HOME=me + "/tv", EUTUBE_TV_MARKS=me, EUTUBE_TV_TESTS=me, EUTUBE_TV_UDP=str(UDP), EUTUBE_TV_NAME="eutube · desk & co", EUTUBE_TV_HOME_DIR=work,
               EUTUBE_TV_SCREEN="DP-2", EUTUBE_TV_SCREENS='[["DP-2","DELL"],["eDP-1","this computer\'s screen"]]', MOZ_HEADLESS="1", HOME=home, XDG_RUNTIME_DIR=tempfile.mkdtemp(dir=work), XDG_DATA_HOME=home + "/d", XDG_CONFIG_HOME=home + "/c", XDG_CACHE_HOME=home + "/k")
    for k in ("EUBROWSER_LAUNCHER", "DBUS_SESSION_BUS_ADDRESS", "DISPLAY", "WAYLAND_DISPLAY"): env.pop(k, None)
    p = subprocess.run([os.path.join(engine, "firefox"), "--headless", "--no-remote", "--profile", profile, me + "/tv"], env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=150); log = p.stdout.decode(errors="replace")
    if not os.path.exists(result): raise SystemExit(log[-4000:] + "\nno result")
    r = json.load(open(result))
    def check(ok, what, got=None):
        print(("  ok    " if ok else "  FAIL  ") + what + ("" if ok else "  got: %r" % (got,)))
        if not ok: failed.append(what)
    if "error" in r: print("\n".join(l for l in log.splitlines() if "eutube" in l.lower())[-3000:]); print(json.dumps(r, indent=1)); print(PHONE); raise SystemExit(1)
    check(r["pages"] == ["H", "H#/watch?v=abcdefghijk&t=42", "H?pairingCode=12-ab&theme=cl&launch=dial#/watch?v=abcdefghijk"], "the page asked for", r["pages"])
    check(r["videos"] == ["abcdefghijk"] * 4 + [None] * 2, "a video's address is known, others are not", r["videos"])
    check(r["nearest"] == ["10.0.0.5", "192.168.2.5", None], "it answers with its address on the asker's network", r["nearest"])
    check(r["refused"] == ["201", "403", "403", "404"], "a web page cannot use it, nor a name pointed at it", r["refused"])
    check(r["ua"] == "tv true", "it names itself a television", r["ua"]); check(r["chrome"] == "none", "no browser around the page", r["chrome"])
    ads = json.loads(r["ads"]); want = {"videoDetails": {"title": "kept"}, "rows": [{"videoRenderer": 1}, {"shelf": {"items": [{"tileRenderer": 2}]}}]}
    check(ads == [want, want], "advertising is gone from what the page reads, the rest is whole", ads)
    check("error" not in PHONE and PHONE.get("launch") == 201 and "eutube · desk &amp; co" in PHONE.get("dd", ""), "a phone finds it and links", PHONE)
    check("pairingCode=phone-1" in r["linked"], "the page gets the phone's code", r["linked"]); check(r["tabs"] == 1, "never a second tab", r["tabs"])
    check(r["skipped"].startswith("at 7"), "a marked part is skipped", r["skipped"]); check(r["said"] == "Skipped a sponsor's message", "and said", r["said"])
    asked = [a for a in ASKED if "skipSegments" in a]; check(asked and all("abcdefghijk" not in a for a in asked), "SponsorBlock is not told the video", asked)
    check(r["bar"][0] and r["bar"][1] == ["To this computer's screen", "In a window", "Skip marked parts", "Phones can find it", "Close"] and "Play on TV" in r["bar"][2], "the mouse brings the bar", r["bar"])
    check(r["fits"], "the bar fits the window"); check(not r["away"], "and it goes again", r["away"])
    print("all passed" if not failed else "%d FAILED" % len(failed))
finally:
    if "--keep" in sys.argv: print(work)
    else: shutil.rmtree(work, ignore_errors=True)
sys.exit(1 if failed else 0)
