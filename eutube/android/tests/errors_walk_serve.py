#!/usr/bin/env python3
"""A stand-in source on 127.0.0.1 for the phone walk of "playback errors can be read" (TEST ONLY).

    errors_walk_serve.py <port> <log file>

One made-up feed with one clip. The clip's address carries planted values (a token, a signature, an id) and is
answered 403, so the phone's own player meets a real error from a server without anything leaving the machine.
"""
import http.server, sys

PORT = int(sys.argv[1]); LOG = sys.argv[2]
# the planted values: none of them may ever be found in what eutube keeps or shows
TOKEN = "plantedTokenA1b2C3d4E5f6G7h8I9j0K1l2"
SIG = "plantedSig99Zz"
VIDEO = "madeUpVid77"
CLIP = f"http://127.0.0.1:{PORT}/media/clip.mp4?token={TOKEN}&amp;sig={SIG}&amp;id={VIDEO}"
FEED = f"""<?xml version="1.0" encoding="UTF-8"?>
<rss version="2.0">
  <channel>
    <title>Made-up feed</title>
    <link>http://127.0.0.1:{PORT}/</link>
    <item>
      <title>Made-up clip</title>
      <link>http://127.0.0.1:{PORT}/clip</link>
      <guid isPermaLink="false">clip-1</guid>
      <pubDate>Tue, 01 Dec 2026 10:00:00 +0000</pubDate>
      <description>A clip that no server will give.</description>
      <enclosure url="{CLIP}" length="1234" type="video/mp4"/>
    </item>
  </channel>
</rss>
""".encode()


class Here(http.server.BaseHTTPRequestHandler):
    def log_message(self, fmt, *args):
        with open(LOG, "a", encoding="utf-8") as f: f.write(self.command + " " + self.path + " -> " + (args[1] if len(args) > 1 else "") + "\n")

    def answer(self, code, kind, body):
        self.send_response(code); self.send_header("Content-Type", kind); self.send_header("Content-Length", str(len(body))); self.end_headers()
        if self.command != "HEAD": self.wfile.write(body)

    def do_GET(self):
        if self.path.startswith("/videos.xml"): self.answer(200, "application/rss+xml", FEED)
        elif self.path.startswith("/media/"): self.answer(403, "text/plain", b"Forbidden (a stand-in)")
        else: self.answer(404, "text/plain", b"Not here")

    do_HEAD = do_GET


open(LOG, "w").close()
srv = http.server.ThreadingHTTPServer(("127.0.0.1", PORT), Here)
print("stand-in source ready", PORT, flush=True)
srv.serve_forever()
