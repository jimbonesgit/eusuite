#!/usr/bin/env python3
"""eutube on the computer, in a real headless copy of the engine, against a STAND-IN television page, a stand-in
SponsorBlock, a stand-in film catalogue and service, and a stand-in phone, all on this computer. YouTube is never asked anything, so this says nothing about
how YouTube's own page takes a pairing code or which names it gives its television page to.

    scripts/eu-run eutubetest -- python3 eutube/desktop/tests/tv_screen_test.py [--keep] [--pictures FOLDER]
"""
import base64, http.server, json, os, shutil, socket, subprocess, sys, tempfile, threading, urllib.parse as U, urllib.request, wave
HERE = os.path.dirname(os.path.abspath(__file__)); REPO = os.path.join(HERE, "..", "..", ".."); LAYER = os.path.join(HERE, "..", "layer"); EUB = os.path.join(REPO, "eubrowser", "desktop", "layer")
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "..", "eubrowser", "desktop", "tests")); from own_home import start_engine, copy_engine   # the one way a test starts the engine
ENGINE = os.path.expanduser("~/.local/share/eubrowser/firefox"); ASKED, PHONE, KEYS = [], {}, set()

PAGE = r"""<!doctype html><title>tv</title><script>
document.title = "tv " + navigator.userAgent.includes("TV");
setTimeout(() => fetch("/answer").then(r => r.json()).then(a => fetch("/answer").then(r => r.text()).then(t => { const b = JSON.parse(t);
  document.title = "tv read " + JSON.stringify([a, b]); if (location.hash.startsWith("#/watch")) play(); })), 600);
function seek(q) { location.hash = "#/search"; for (let i = 1; i <= q.length; i++) fetch("/youtubei/v1/search", { method: "POST", body: JSON.stringify({ context: { client: {} }, query: q.slice(0, i) }) }); }
addEventListener("hashchange", () => { if (location.hash.startsWith("#/find/")) seek(decodeURIComponent(location.hash.slice(7))); if (location.hash === "#/play") { location.hash = "#/watch?v=abcdefghijk"; play(); } });
addEventListener("keydown", e => { document.title = "tv key " + e.key; });
function play() { const c = document.createElement("canvas"), v = document.createElement("video"); document.body.append(v); v.muted = true; v.src = "/clip"; v.play();
  let was = 0; v.ontimeupdate = () => { if (v.currentTime - was > 2) document.title = "at " + v.currentTime.toFixed(1) + " from " + was.toFixed(1); was = v.currentTime; }; }
</script><body>"""
ANSWER = {"videoDetails": {"title": "kept"}, "adPlacements": [1], "playerAds": [2], "rows": [{"videoRenderer": 1}, {"adSlotRenderer": {"x": 1}}, {"shelf": {"items": [{"tileRenderer": 2}, {"adSlotRenderer": 3}]}}]}

SERVICE = r"""<!doctype html><title>service</title><script>document.title = "service " + JSON.stringify([navigator.userAgent, location.pathname]);</script>"""
PNG = base64.b64decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==")
def catalogue(u, me):
    def on(s, n, t, link): return {"service": {"id": s, "name": n}, "type": t, "link": link}
    if "/countries/" in u.path: return {"services": [{"id": "netflix", "name": "Netflix", "streamingOptionTypes": {"subscription": True}}, {"id": "shop", "name": "Shop", "streamingOptionTypes": {"buy": True}}, {"id": "disney", "name": "Disney+", "streamingOptionTypes": {"subscription": True}}]}
    if "/filters" in u.path:                      # two pages of what the address asks for, named by it
        a = {k: v[0] for k, v in U.parse_qs(u.query).items()}; first = "cursor" not in a
        name = " ".join([a.get("genres", "anything"), a.get("show_type", "all"), a.get("year_min", "")]).strip()
        return {"shows": [{"id": "b%d%s" % (i, name), "title": "%s %d" % (name, i), "showType": "movie", "releaseYear": 1994, "imageSet": {}, "streamingOptions": {"fr": [on("netflix", "Netflix", "subscription", me + "/title/%d" % i)]}} for i in (range(1, 9) if first else (9,))], "hasMore": first, "nextCursor": "n?1" if first else None}
    q = U.parse_qs(u.query)["title"][0]; n, d = on("netflix", "Netflix", "subscription", me + "/title/1"), on("disney", "Disney+", "subscription", me + "/title/2")
    return [{"id": i, "title": t, "showType": k, y: 2022, "imageSet": {"horizontalPoster": {"w480": me + "/p.png"}}, "streamingOptions": {"fr": o}} for i, t, k, y, o in
            [("1", q + " too", "movie", "releaseYear", [n]), ("2", q, "series", "firstAirYear", [n, n, d]), ("3", "bought", "movie", "releaseYear", [on("netflix", "Netflix", "buy", me + "/title/3")]), ("4", "unsafe", "movie", "releaseYear", [on("netflix", "Netflix", "free", "javascript:alert(1)")])]]

class Web(http.server.BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def do_POST(self): self.rfile.read(int(self.headers.get("Content-Length") or 0)); self.send_response(200); self.send_header("Content-Length", "2"); self.end_headers(); self.wfile.write(b"{}")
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
        elif u.path.startswith("/films/"):
            KEYS.add(self.headers.get("X-API-Key")); bad = self.headers.get("X-API-Key") != "good-key"
            data = json.dumps({} if bad else catalogue(u, "http://" + self.headers["Host"])).encode(); self.send_response(401 if bad else 200); self.send_header("Content-Length", str(len(data))); self.end_headers(); self.wfile.write(data); return
        elif u.path == "/p.png": kind, body = "image/png", PNG
        elif u.path.startswith("/title/"):
            self.send_response(200); self.send_header("Content-Type", "text/html"); self.send_header("Cross-Origin-Opener-Policy", "same-origin"); self.send_header("Content-Length", str(len(SERVICE))); self.end_headers(); ASKED.append("UA " + self.headers["User-Agent"]); self.wfile.write(SERVICE.encode()); return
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
    engine = os.path.join(work, "firefox"); copy_engine(ENGINE, engine)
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
    env = dict(os.environ, EUTUBE_TV="1", EUTUBE_TV_MODE="tv", EUTUBE_TV_SELFTEST=result, EUTUBE_TV_HOME=me + "/tv", EUTUBE_TV_MARKS=me, EUTUBE_TV_TESTS=me, EUTUBE_TV_FILMS=me + "/films", EUTUBE_TV_UDP=str(UDP), EUTUBE_TV_NAME="eutube · desk & co", EUTUBE_TV_HOME_DIR=work,
               EUTUBE_TV_SCREEN="DP-2", EUTUBE_TV_SCREENS='[["DP-2","DELL"],["eDP-1","this computer\'s screen"]]', MOZ_HEADLESS="1", HOME=home, XDG_RUNTIME_DIR=tempfile.mkdtemp(dir=work), XDG_DATA_HOME=home + "/d", XDG_CONFIG_HOME=home + "/c", XDG_CACHE_HOME=home + "/k")
    if "--pictures" in sys.argv: env["EUTUBE_TV_PICTURES"] = os.path.abspath(sys.argv[sys.argv.index("--pictures") + 1])
    for k in ("EUBROWSER_LAUNCHER", "DBUS_SESSION_BUS_ADDRESS", "DISPLAY", "WAYLAND_DISPLAY"): env.pop(k, None)
    p = start_engine(engine, profile, env, work, args=[me + "/tv"], timeout=240); log = p.stdout.decode(errors="replace")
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
    check(r["bar"][0] and r["bar"][1] == ["Films and series", "To this computer's screen", "Leave the TV screen", "Skip marked parts", "Phones can find it", "Close"] and "Play on TV" in r["bar"][2], "the mouse brings the bar", r["bar"])
    check(r["fits"], "the bar fits the window"); check(not r["away"], "and it goes again", r["away"])
    f = r["films"]; looked = [U.parse_qs(U.urlsplit(a).query)["title"][0] for a in ASKED if "/search/title" in a]
    check(f["first"], "with nothing set, the strip is the setting up"); check(f["refused"].startswith("The catalogue did not accept"), "a refused key is said", f["refused"])
    check(f["services"] == ["Netflix", "Disney+"], "the services to tick are the watchable ones", f["services"])
    check(f["cards"] == [["a lamp", "Netflix, Disney+ · Series · 2022"], ["a lamp too", "Netflix · Film · 2022"]], "the titles, the one typed first", f["cards"])
    check(f["picture"], "with their pictures"); check(f["where"] == ["Open in Netflix", "Open in Disney+"], "on two services, it asks which", f["where"])
    check(looked == ["a lamp", "river"], "asked once for a search typed letter by letter, and not twice within the hour", looked)
    check(f["open"][0] == "anything all 1", "it opens on what is popular on the services", f["open"])
    check(f["kinds"][0] == "animation movie 1990 1" and f["chips"] == ["Popular", "Films", "Animation"] and f["years"] == "1990-1999", "words for a kind are understood, and stand as chips", [f["kinds"], f["chips"], f["years"]])
    check(f["more"] == 9, "the row goes on at its end", f["more"]); check(f["chip"] == "animation,comedy movie 1990 1", "a chip changes what is asked", f["chip"])
    check(not any("title=animated" in a for a in ASKED), "and is not looked up as a title")
    check(f["auto"] and not f["stole"], "a search on YouTube's page brings the strip and leaves the keys to the page", [f["auto"], f["stole"]])
    check(f["tab"] == "river", "Tab goes into it", f["tab"]); check(f["gone"], "it goes when the search is left")
    ua = [a for a in ASKED if a.startswith("UA ")]; title = json.loads(f["service"].split(" ", 1)[1])
    check(title[1] == "/title/1" and "Firefox/" in title[0] and ua and all("Firefox/" in a and "TV" not in a for a in ua), "the service's page opens, for a computer and not a television", [title, ua])
    check(f["bar2"][0:2] == ["Back to YouTube", "Open in my browser"], "with the way back", f["bar2"]); check(f["back"] == [1, True], "back: YouTube's page alone, at its place", f["back"])
    check(f["forward"] == 1, "a video started from a phone comes in front of the service", f["forward"])
    check(KEYS == {"bad", "good-key"} and not any("good-key" in a for a in ASKED), "the key goes in the header only", KEYS)
    print("all passed" if not failed else "%d FAILED" % len(failed))
finally:
    if "--keep" in sys.argv: print(work)
    else: shutil.rmtree(work, ignore_errors=True)
sys.exit(1 if failed else 0)
