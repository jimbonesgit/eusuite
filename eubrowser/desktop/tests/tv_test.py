#!/usr/bin/env python3
"""The TV remote (layer/tabs/EubrowserTv.sys.mjs) in a real (headless) Firefox against a STAND-IN TV and a stand-in for
YouTube's lounge, all on this computer: found on the network, started with a code, linked, played on, controlled, gone.
It says nothing about the real lounge, which no test may ask.

Lays the layer onto a COPY of the installed engine with a temporary profile; your eubrowser is never touched.

    python3 eubrowser/desktop/tests/tv_test.py [--engine DIR] [--keep]
"""
import argparse, http.server, json, os, queue, shutil, socket, subprocess, sys, tempfile, threading, urllib.parse as U

HERE = os.path.dirname(os.path.abspath(__file__)); LAYER = os.path.join(HERE, "..", "layer")
ASKED, COMMANDS, CODES, EVENTS, RECEIVER = [], [], set(), queue.Queue(), []
SID, n = "SID1", [2]

def tell(name, **f):
    n[0] += 1; s = json.dumps([[n[0], [name, f]]]); EVENTS.put(f"{len(s)}\n{s}")

class Web(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    def log_message(self, *a): pass
    def say(self, body, kind="application/json", code=200, **h):
        b = body.encode() if isinstance(body, str) else body
        self.send_response(code); self.send_header("Content-Type", kind); self.send_header("Content-Length", str(len(b)))
        for k, v in h.items(): self.send_header(k.replace("_", "-"), v)
        self.end_headers(); self.wfile.write(b)
    def do_POST(self):
        body = U.parse_qs(self.rfile.read(int(self.headers.get("Content-Length", 0))).decode(), keep_blank_values=True); f = {k: v[0] for k, v in body.items()}
        u = U.urlsplit(self.path); q = {k: v[0] for k, v in U.parse_qs(u.query).items()}
        ASKED.append((u.path, self.headers.get("Cookie"), q.get("name")))
        if u.path == "/apps/YouTube" and getattr(self.server, "receiver", False): RECEIVER.append(f.get("pairingCode")); return self.say("", code=201)   # the TV's own receiver: takes a launch politely, registers nothing
        if u.path == "/apps/YouTube": CODES.add(f["pairingCode"]); return self.say("", code=201)
        if u.path == "/lounge/pairing/get_screen":
            ok = f["pairing_code"] in CODES or f["pairing_code"] == "123456789012"
            return self.say(json.dumps({"screen": {"screenId": "scr-1", "loungeToken": "tok", "name": "Sitting room"}}) if ok else "", code=200 if ok else 404)
        if u.path == "/lounge/pairing/get_lounge_token_batch": return self.say(json.dumps({"screens": [{"screenId": f["screen_ids"], "loungeToken": "tok"}]}))
        if u.path == "/lounge/bc/bind":
            assert q["loungeIdToken"] == "tok"
            if "SID" not in q:
                while not EVENTS.empty(): EVENTS.get()
                tell("onVolumeChanged", volume="20", muted="false")
                return self.say('40\n[[0,["c","%s","",8]],[1,["S","G1"]]]' % SID)
            c = f["req0__sc"]; COMMANDS.append({k[5:] if k.startswith("req0_") else k: v for k, v in f.items()}); self.say("ok")
            if c == "setPlaylist": self.server.video = f["req0_videoId"]; tell("nowPlaying", videoId=self.server.video, currentTime=f["req0_currentTime"], duration="200", state="1")
            if c == "pause": tell("onStateChange", state="2", currentTime="50", duration="200")
            if c == "setVolume": tell("onVolumeChanged", volume=f["req0_volume"], muted="false")
            if c == "stopVideo": tell("nowPlaying")
            return
        self.say("", code=404)
    def do_GET(self):
        u = U.urlsplit(self.path); ASKED.append((u.path, self.headers.get("Cookie"), None)); me = "http://127.0.0.1:%d" % self.server.server_address[1]
        if u.path == "/asked": return self.say(json.dumps([a[0] for a in ASKED if a[0].startswith(("/d.xml", "/apps", "/lounge", "/title"))]))
        if u.path == "/leave": tell("loungeScreenDisconnected"); return self.say("ok")
        # The same television answering for itself on another port (its built-in cast receiver), as an Android TV does beside SmartTube (eutube/docs/remote.md §23).
        if u.path == "/d.xml" and getattr(self.server, "receiver", False): return self.say("<root><device><friendlyName>Sitting room TV</friendlyName><manufacturer>Maker</manufacturer></device></root>", "text/xml", Application_URL=me + "/apps/")
        if u.path == "/d.xml": return self.say("<root><device><friendlyName>Sitting room</friendlyName><manufacturer>SmartTube</manufacturer></device></root>", "text/xml", Application_URL=me + "/apps/")
        if u.path == "/apps/YouTube": return self.say("<service><name>YouTube</name><state>stopped</state></service>", "text/xml")
        if u.path == "/title": return self.say('{"title": "A title"}')
        if u.path == "/lounge/bc/bind":
            self.send_response(200); self.send_header("Transfer-Encoding", "chunked"); self.end_headers()
            try:
                for _ in range(200):
                    try: s = EVENTS.get(timeout=0.2)
                    except queue.Empty: continue
                    for part in (s[:9], s[9:]): self.wfile.write(b"%x\r\n%s\r\n" % (len(part), part.encode())); self.wfile.flush()
            except OSError: pass
            return
        self.say("<!doctype html><title>page</title><video width=300></video><script>document.cookie='a=b';const v=document.querySelector('video');v.currentTime=42.7;</script>", "text/html")

def tv_answers(s, port, cast):
    while True:
        try: data, frm = s.recvfrom(2048)
        except OSError: return
        if data.startswith(b"M-SEARCH"):
            # the receiver's answer first, as it often comes
            s.sendto(("HTTP/1.1 200 OK\r\nLOCATION: http://127.0.0.1:%d/d.xml\r\nST: urn:dial-multiscreen-org:service:dial:1\r\nUSN: uuid:cast::x\r\n\r\n" % cast).encode(), frm)
            for st in ("upnp:rootdevice", "urn:dial-multiscreen-org:service:dial:1"):
                s.sendto(("HTTP/1.1 200 OK\r\nLOCATION: http://127.0.0.1:%d/d.xml\r\nST: %s\r\nUSN: uuid:tv::x\r\n\r\n" % (port, st)).encode(), frm)

def main():
    ap = argparse.ArgumentParser(); ap.add_argument("--engine", default=os.path.expanduser("~/.local/share/eubrowser/firefox")); ap.add_argument("--keep", action="store_true"); ap.add_argument("--look", help="write the panel as a page to look at"); a = ap.parse_args()
    work = tempfile.mkdtemp(prefix="eubrowser-tv-test-")
    try:
        engine = os.path.join(work, "firefox"); shutil.copytree(a.engine, engine, symlinks=True)
        for name in ("updated", "updates", "active-update.xml"):      # a staged update would replace the copy at its start
            x = os.path.join(engine, name)
            if os.path.isdir(x): shutil.rmtree(x, ignore_errors=True)
            elif os.path.exists(x): os.remove(x)
        shutil.copy(os.path.join(LAYER, "autoconfig.js"), os.path.join(engine, "defaults", "pref", "autoconfig.js"))
        for name in os.listdir(LAYER):
            if os.path.isdir(os.path.join(LAYER, name)): shutil.copytree(os.path.join(LAYER, name), os.path.join(engine, "eubrowser-" + name), dirs_exist_ok=True)
        shutil.copy(os.path.join(HERE, "TvSelfTest.sys.mjs"), os.path.join(engine, "eubrowser-tabs"))
        repo = os.path.join(HERE, "..", "..", "..")
        for frm, to in (("scripts/mozilla/EuPdfSignatures.sys.mjs", "EuPdfSignatures.sys.mjs"), ("scripts/mozilla/EuTones.sys.mjs", "EuTones.sys.mjs"), ("eu-look/web/eu-tide.js", "eu-tide.mjs")):
            shutil.copy(os.path.join(repo, frm), os.path.join(engine, "eubrowser-tabs", to))
        open(os.path.join(engine, "eubrowser.cfg"), "w").write(open(os.path.join(LAYER, "eubrowser.cfg")).read() + """
// TEST ONLY (tv_test.py, on a copy of the engine).
(function () { try { var r = getenv("EUBROWSER_TV_SELFTEST"); if (r) ChromeUtils.importESModule("resource://eubrowser-tabs/TvSelfTest.sys.mjs").start(r); } catch (e) { Components.utils.reportError(e); } })();
""")
        web = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Web); web.daemon_threads = True; port = web.server_address[1]
        threading.Thread(target=web.serve_forever, daemon=True).start()
        receiver = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Web); receiver.daemon_threads = True; receiver.receiver = True
        threading.Thread(target=receiver.serve_forever, daemon=True).start()
        udp = socket.socket(socket.AF_INET, socket.SOCK_DGRAM); udp.bind(("127.0.0.1", 0)); threading.Thread(target=tv_answers, args=(udp, port, receiver.server_address[1]), daemon=True).start()
        profile, home, result = (os.path.join(work, x) for x in ("profile", "home", "result.json")); os.makedirs(profile); os.makedirs(home)
        with open(os.path.join(profile, "user.js"), "w") as f:
            # every request that is not to this computer goes to a proxy that is not there
            for k, v in [("network.proxy.type", "1"), ("network.proxy.http", '"127.0.0.1"'), ("network.proxy.http_port", "9"), ("network.proxy.ssl", '"127.0.0.1"'), ("network.proxy.ssl_port", "9"),
                         ("browser.startup.page", "0"), ("app.update.disabledForTesting", "true"), ("browser.search.update", "false"), ("extensions.update.enabled", "false"),
                         ("network.captive-portal-service.enabled", "false"), ("network.connectivity-service.enabled", "false"), ("services.settings.server", '"data:,#remote-settings-dummy/v1"'),
                         ("browser.safebrowsing.malware.enabled", "false"), ("browser.safebrowsing.phishing.enabled", "false"), ("browser.region.network.url", '""'),
                         ("ui.popup.disable_autohide", "true"), ("devtools.console.stdout.chrome", "true")]:
                f.write('user_pref("%s", %s);\n' % (k, v))
        env = dict(os.environ, EUBROWSER_TV_SELFTEST=result, EUBROWSER_TV_BASE="http://127.0.0.1:%d" % port, EUBROWSER_TV_PAGE="http://localhost:%d" % port, EUBROWSER_TV_UDP=str(udp.getsockname()[1]),
                   MOZ_HEADLESS="1", HOME=home, XDG_RUNTIME_DIR=tempfile.mkdtemp(prefix="eu-", dir=work), XDG_DATA_HOME=home + "/.local/share", XDG_CONFIG_HOME=home + "/.config", XDG_CACHE_HOME=home + "/.cache")
        for k in ("EUBROWSER_LAUNCHER", "DBUS_SESSION_BUS_ADDRESS", "DISPLAY", "WAYLAND_DISPLAY"): env.pop(k, None)
        p = subprocess.run([os.path.join(engine, "firefox"), "--headless", "--no-remote", "--profile", profile], env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=180)
        log = p.stdout.decode(errors="replace")
        if not os.path.exists(result): print(log[-4000:]); raise SystemExit("no result: Firefox's output above")
        r = json.load(open(result))
        if "error" in r: print("\n".join(l for l in log.splitlines() if "tv" in l.lower() or "error" in l.lower())[-3000:]); print(r["error"]); print(COMMANDS); raise SystemExit(1)
        if a.look:
            style = open(os.path.join(LAYER, "tabs", "EubrowserTv.sys.mjs")).read().split("const STYLE = `")[1].split("`;")[0].replace("${PANEL}", "eubrowser-tv-panel").replace("${BUTTON}", "b").replace("font: menu", "font: 14px sans-serif")
            open(a.look, "w").write("<!doctype html><meta charset=utf-8><style>%s body{display:flex;gap:30px;align-items:start;padding:20px;background:#777;color-scheme:dark}.p{background:#2b2a33;color:#fbfbfe;border-radius:8px}</style>%s" % (style, "".join('<div class=p id="eubrowser-tv-panel">%s</div>' % x for x in r["look"])))
        failures = []
        def check(ok, what):
            print(("  ok   " if ok else "  FAIL ") + what)
            if not ok: failures.append(what)
        check(r["hiddenAtFirst"] and r["hiddenOnAPage"] and r["shownOnAVideo"], "the button stands on a video and nowhere else")
        check(r["askedBefore"] == [], "nothing was asked of anyone before the panel was opened (%s)" % r["askedBefore"])
        check(json.loads(r["known"]) == [{"id": "scr-1", "name": "Sitting room"}], "found on the network, started with a code, linked, and kept (%s)" % r["known"])
        check(r["rows"] == ["Sitting room  on this network"] and RECEIVER == [], "a TV that answers for its app and for itself is one row, and its receiver is not started (%s, %s)" % (r["rows"], RECEIVER))
        words = [c["_sc"] for c in COMMANDS]
        check(words == ["setPlaylist", "pause", "seekTo", "setVolume", "next", "stopVideo"], "each press is one command, in order (%s)" % words)
        check([c["ofs"] for c in COMMANDS] == [str(i) for i in range(len(COMMANDS))], "numbered from nought")
        check(COMMANDS[0]["videoId"] == "dQw4w9WgXcQ" and COMMANDS[0]["currentTime"] == "42", "this tab's video, from where it stands here (%s)" % COMMANDS[0])
        check(COMMANDS[2]["newTime"] == "60" and COMMANDS[3]["volume"] == "35" and r["volume"] == 35, "ten seconds on from where the TV stands, and the volume (%s, %s)" % (COMMANDS[2], COMMANDS[3]))
        check("A title" in r["playing"]["text"] and not r["offeredAgain"], "what plays is named, and not offered again")
        check(r["pausedAtOnce"] == "paused", "a press shows at once")
        check(r.get("unlinked") is None and r["shortCode"], "unlinked; a code too short is said")
        check(r["hiddenAtTheEnd"] and r["menu"], "the button goes again; a link's menu has its entry")
        check(not any(a[1] for a in ASKED if a[0].startswith(("/lounge", "/apps", "/d.xml", "/title"))), "no cookie went along")
        print("PASS" if not failures else "FAILED: %d" % len(failures)); sys.exit(1 if failures else 0)
    finally:
        if not a.keep: shutil.rmtree(work, ignore_errors=True)
        else: print("kept:", work)

if __name__ == "__main__": main()
