"""A STAND-IN for YouTube's ordinary and television pages, for the tests: made up here, on this computer. It has the parts
the layer leans on (a search field in #masthead, #movie_player with .ytp-fullscreen-button, pages changed without a load)
and says nothing about how YouTube's own pages behave."""
import http.server, json, os, struct, sys, threading, urllib.parse as U, zlib
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "..", "eubrowser", "desktop", "tests"))
from own_home import no_way_out   # the family's one list for a closed test profile (docs/TESTS.md)
ASKED = []
PAGE = r"""<!doctype html><html><head><meta charset=utf-8><title>YouTube</title><style>
body{margin:0;background:#0f0f0f;color:#f1f1f1;font:14px Roboto,system-ui} #masthead{height:56px;display:flex;align-items:center;gap:16px;padding:0 16px;position:sticky;top:0;background:#0f0f0f;z-index:3}
#masthead form{margin:auto;display:flex;width:min(540px,50vw)} #masthead input{flex:1;min-width:0;height:36px;border-radius:20px 0 0 20px;border:1px solid #303030;background:#121212;color:#fff;padding:0 16px} #masthead button{border-radius:0 20px 20px 0;border:1px solid #303030;background:#222;color:#fff;width:64px}
main{padding:16px 24px;display:grid;grid-template-columns:repeat(auto-fill,minmax(260px,1fr));gap:24px 16px} a{color:inherit;text-decoration:none} .t{aspect-ratio:16/9;border-radius:12px;background:linear-gradient(135deg,var(--a),#222)} main b{display:block;margin:8px 0 2px;font-weight:500} small{color:#aaa}
#watch{padding:16px 24px;max-width:1100px} #movie_player{position:relative;aspect-ratio:16/9;max-height:70vh;background:linear-gradient(120deg,#133,#421);border-radius:12px} #movie_player video{width:100%;height:100%} .ytp-fullscreen-button{position:absolute;right:12px;bottom:12px}
</style></head><body><div id=masthead><b>YouTube (stand-in)</b><form><input name=search_query placeholder=Search><button>Go</button></form><span>Sign in</span></div><div id=at></div><script>
const T=["A lamp repaired, start to finish","Bread at home","The river in winter","How a lock works","Four quiet hours of rain","Tuning an old piano","A walk across the old town","Why bridges hum"];
function draw(){const p=location.pathname,q=new URLSearchParams(location.search);at.textContent="";document.title=p==="/results"?q.get("search_query")+" - YouTube":"YouTube";
 if(p==="/watch"){const v=q.get("v"),n=(v.charCodeAt(10)+7)%8;document.title=T[n]+" - YouTube";navigator.mediaSession.metadata=new MediaMetadata({title:T[n],artist:"A maker"});
  at.innerHTML='<div id=watch><div id=movie_player><video src=/clip controls></video><button class=ytp-fullscreen-button>full</button></div><h2></h2><a target=_blank href="/redirect?q=https%3A%2F%2Fexample.org%2Fshop">the maker\'s site</a></div>';at.querySelector("h2").textContent=T[n];
  const vid=at.querySelector("video"),pl=at.querySelector("#movie_player");vid.muted=true;vid.currentTime=parseInt(q.get("t"))||0;vid.play();const full=()=>document.fullscreenElement?document.exitFullscreen():pl.requestFullscreen();at.querySelector("button").onclick=full;vid.ondblclick=full;return}
 const m=document.createElement("main");T.forEach((t,i)=>{const a=document.createElement("a");a.href="/watch?v=standin"+"aaa"+String.fromCharCode(65+i);a.innerHTML="<div class=t style='--a:hsl("+i*47+" 40% 35%)'></div><b></b><small>A maker · 3 days ago</small>";a.querySelector("b").textContent=(p==="/results"?q.get("search_query")+": ":"")+t;a.onclick=e=>{if(e.ctrlKey||e.button)return;e.preventDefault();history.pushState(null,"",a.href);draw()};m.append(a)});at.append(m)}
onpopstate=draw;document.querySelector("form").onsubmit=e=>{e.preventDefault();history.pushState(null,"","/results?search_query="+encodeURIComponent(document.querySelector("input").value));draw()};onkeydown=e=>{if(e.key==="f"&&e.target.localName!=="input")at.querySelector("button")?.click()};if(!location.search.includes("nofield"));else masthead.remove();draw()</script></body></html>"""
TV = r"""<!doctype html><title>tv</title><body style="margin:0;background:#111;color:#eee;font:28px system-ui;padding:60px">The television page (stand-in)<p id=p></p><script>document.title="tv "+navigator.userAgent.includes("TV");p.textContent=location.search+" "+location.hash;onkeydown=e=>document.title="tv key "+e.key</script>"""

def clip(seconds=60, rate=8000):
    n = seconds * rate; return b"RIFF" + struct.pack("<I", 36 + n) + b"WAVEfmt " + struct.pack("<IHHIIHH", 16, 1, 1, rate, rate, 1, 8) + b"data" + struct.pack("<I", n) + bytes([128]) * n
def picture(hue, w=32, h=18):
    import colorsys
    px = b"".join(b"\0" + b"".join(bytes(int(255 * c) for c in colorsys.hsv_to_rgb(hue, .45, .25 + .4 * x / w)) for x in range(w)) for _ in range(h)); part = lambda t, d: struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d))
    return b"\x89PNG\r\n\x1a\n" + part(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + part(b"IDAT", zlib.compress(px)) + part(b"IEND", b"")
CLIP = clip()

class Web(http.server.BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def send(self, kind, body, code=200, **more):
        self.send_response(code); self.send_header("Content-Type", kind); self.send_header("Content-Length", str(len(body)))
        for k, v in more.items(): self.send_header(k.replace("_", "-"), v)
        self.end_headers(); self.wfile.write(body)
    def do_GET(self):
        u = U.urlsplit(self.path); ASKED.append(self.path)
        if u.path == "/clip":
            r = self.headers.get("Range"); lo = int(r.split("=")[1].split("-")[0]) if r else 0
            return self.send("audio/wav", CLIP[lo:], 206 if r else 200, Accept_Ranges="bytes", **({"Content_Range": "bytes %d-%d/%d" % (lo, len(CLIP) - 1, len(CLIP))} if r else {}))
        if u.path.startswith("/api/"): return self.send("application/json", b"[]")
        if u.path.startswith("/vi/"): return self.send("image/png", picture((ord(u.path.split("/")[2][10]) * 47 % 360) / 360))
        if u.path == "/favicon.ico": return self.send("text/plain", b"", 404)
        self.send("text/html; charset=utf-8", (TV if u.path == "/tv" else PAGE).encode())

def serve():
    web = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Web); threading.Thread(target=web.serve_forever, daemon=True).start(); return "http://127.0.0.1:%d" % web.server_address[1]

# nothing but this computer can be reached by the engine under test
CLOSED = {"network.proxy.type": "1", "network.proxy.http": '"127.0.0.1"', "network.proxy.http_port": "9", "network.proxy.ssl": '"127.0.0.1"', "network.proxy.ssl_port": "9", "app.update.disabledForTesting": "true", "network.captive-portal-service.enabled": "false",
          "network.connectivity-service.enabled": "false", "services.settings.server": '"data:,#remote-settings-dummy/v1"', "devtools.console.stdout.chrome": "true", "toolkit.telemetry.reportingpolicy.firstRun": "false", "media.peerconnection.enabled": "false"}
CLOSED.update(dict(no_way_out()))   # (for the test that starts eutube by its own launcher; the other goes through own_home.start_engine)
