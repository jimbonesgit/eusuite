#!/usr/bin/env python3
"""euview's PDF page with its signatures (assets/host/pdf.html, sign.mjs), driven in a headless Chrome.

The page is the one the phone shows in its shut WebView: pdf.js's viewer component and euview's host around it. Here it
is served on 127.0.0.1 only, with a stand-in for euview's side of the bridge (pdf_sign_standin.js) and a driver that
does what a person does (pdf_sign_driver.mjs): picks Sign, draws, types, picks a picture, keeps signatures, uses a kept
one, moves, sizes, removes, undoes, saves. The PDF is made up here. Nothing of the phone, of Android or of euview's
Kotlin runs (PdfSignaturesTest covers the file's keeper); the WebView's own behaviour is the emulator's to show.

    scripts/eu-run --mem 3G euview_sign -- python3 euview/tests/pdf_sign_test.py            the checks
    scripts/eu-run --mem 3G euview_sign -- python3 euview/tests/pdf_sign_test.py shot OUT.png [dialog|kept|placed|type] [light]

Needs the engines euview/fetch.sh stages (../euview-engines, or EUVIEW_ENGINES) and Chrome or Chromium. Chrome gets a
home of its own in a temp folder and is told every name but 127.0.0.1 does not exist: nothing leaves the computer.
"""
import http.server, json, os, shutil, subprocess, sys, tempfile, threading, time, urllib.parse

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(os.path.dirname(HERE))
HOST = os.path.join(REPO, "euview", "src", "main", "assets", "host")
ENGINES = os.path.join(os.environ.get("EUVIEW_ENGINES") or os.path.join(os.path.dirname(REPO), "euview-engines"), "out", "assets", "engines")
if not os.path.isdir(os.path.join(ENGINES, "pdfjs")):
    # (a git worktree stands elsewhere: the engines beside the main folder)
    alt = os.path.expanduser("~/Documents/GitHub/euview-engines/out/assets/engines")
    if os.path.isdir(os.path.join(alt, "pdfjs")):
        ENGINES = alt

TYPES = {"html": "text/html", "js": "text/javascript", "mjs": "text/javascript", "css": "text/css", "json": "application/json",
         "wasm": "application/wasm", "svg": "image/svg+xml", "png": "image/png", "gif": "image/gif", "pdf": "application/pdf"}


def made_up_pdf():
    """Two pages of made-up words, written by hand: a letter nobody sent."""
    def stream(lines):
        body = "BT /F1 14 Tf 72 720 Td 18 TL " + " ".join("(%s) Tj T*" % l for l in lines) + " ET"
        return "<< /Length %d >>\nstream\n%s\nendstream" % (len(body), body)
    objs = [
        "<< /Type /Catalog /Pages 2 0 R >>",
        "<< /Type /Pages /Kids [3 0 R 5 0 R] /Count 2 >>",
        "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Contents 4 0 R /Resources << /Font << /F1 7 0 R >> >> >>",
        stream(["Tenancy agreement, made up for a test", "", "Between Anna Example and Ben Sample.", "Signed:"]),
        "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Contents 6 0 R /Resources << /Font << /F1 7 0 R >> >> >>",
        stream(["Page two: nothing to sign here."]),
        "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
    ]
    out = b"%PDF-1.4\n"
    at = []
    for i, o in enumerate(objs, 1):
        at.append(len(out))
        out += ("%d 0 obj\n%s\nendobj\n" % (i, o)).encode("latin-1")
    xref = len(out)
    out += ("xref\n0 %d\n0000000000 65535 f \n" % (len(objs) + 1)).encode()
    for a in at:
        out += ("%010d 00000 n \n" % a).encode()
    out += ("trailer\n<< /Size %d /Root 1 0 R >>\nstartxref\n%d\n%%%%EOF\n" % (len(objs) + 1, xref)).encode()
    return out


class Handler(http.server.BaseHTTPRequestHandler):
    result = None
    asked = []
    pdf = made_up_pdf()

    def log_message(self, *a):
        pass

    def send(self, code, kind, body):
        self.send_response(code)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def file(self, root, rel):
        path = os.path.normpath(os.path.join(root, rel))
        if not path.startswith(root + os.sep) or not os.path.isfile(path):
            return self.send(404, "text/plain", b"")
        with open(path, "rb") as f:
            self.send(200, TYPES.get(path.rsplit(".", 1)[-1].lower(), "application/octet-stream"), f.read())

    def do_GET(self):
        path = urllib.parse.urlparse(self.path).path
        Handler.asked.append(path)
        if path == "/assets/host/pdf-test.html":
            with open(os.path.join(HOST, "pdf.html"), encoding="utf-8") as f:
                page = f.read()
            mark = '<script type="module" src="pdf-host.mjs"></script>'
            assert page.count(mark) == 1
            page = page.replace(mark, '<script src="/tests/pdf_sign_standin.js"></script>\n' + mark +
                                '\n<script type="module" src="/tests/pdf_sign_driver.mjs"></script>')
            return self.send(200, "text/html", page.encode())
        if path == "/doc/made-up":
            return self.send(200, "application/pdf", Handler.pdf)
        if path.startswith("/assets/host/"):
            return self.file(HOST, path[len("/assets/host/"):])
        if path.startswith("/assets/engines/"):
            return self.file(ENGINES, path[len("/assets/engines/"):])
        if path.startswith("/tests/"):
            return self.file(HERE, path[len("/tests/"):])
        self.send(404, "text/plain", b"")

    def do_POST(self):
        body = self.rfile.read(int(self.headers.get("Content-Length") or 0))
        if urllib.parse.urlparse(self.path).path == "/tests/result":
            Handler.result = body.decode("utf-8", "replace")
        self.send(200, "text/plain", b"ok")


def main(argv):
    chrome = shutil.which("google-chrome") or shutil.which("chromium") or shutil.which("chromium-browser")
    if not chrome:
        print("no Chrome/Chromium to run the page in", file=sys.stderr); return 2
    if not os.path.isdir(os.path.join(ENGINES, "pdfjs")):
        print("no pdf.js at %s: run euview/fetch.sh" % ENGINES, file=sys.stderr); return 2
    server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    port = server.server_address[1]
    threading.Thread(target=server.serve_forever, daemon=True).start()
    home = tempfile.mkdtemp(prefix="euview-sign-")
    env = dict(os.environ, HOME=home, XDG_CONFIG_HOME=home + "/config", XDG_DATA_HOME=home + "/data", XDG_CACHE_HOME=home + "/cache",
               XDG_STATE_HOME=home + "/state")
    env.pop("DBUS_SESSION_BUS_ADDRESS", None)
    shot = argv[1:2] == ["shot"]
    q = {"doc": "/doc/made-up", "ground": "#14110E", "ink": "#E4DACD", "accent": "#D4860A"}
    if shot:
        q["stop"] = argv[3] if len(argv) > 3 else "dialog"
        if "light" in argv[4:]:
            q.update(ground="#F6F1EA", ink="#1F1A14", accent="#B36B00")
    url = "http://127.0.0.1:%d/assets/host/pdf-test.html?%s" % (port, urllib.parse.urlencode(q))
    args = [chrome, "--headless=new", "--user-data-dir=" + home + "/profile", "--no-first-run", "--disable-extensions", "--disable-gpu",
            "--disable-background-networking", "--disable-component-update", "--disable-sync", "--disable-default-apps", "--no-default-browser-check",
            "--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1", "--window-size=412,892"]
    try:
        if shot:
            # (the picture is taken when the driver has said where it stopped, never by a clock)
            args += ["--remote-debugging-pipe"]
            return take_shot(args, url, argv[2], env)
        p = subprocess.Popen(args + [url], env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        try:
            end = time.time() + 120
            while Handler.result is None and time.time() < end and p.poll() is None:
                time.sleep(0.1)
        finally:
            p.terminate()
            try: p.wait(10)
            except subprocess.TimeoutExpired: p.kill()
        result = Handler.result or "FAIL the page never finished (asked: %s)" % ", ".join(Handler.asked[-8:])
        strays = sorted({a for a in Handler.asked if not a.startswith(("/assets/", "/doc/made-up", "/tests/")) and a != "/favicon.ico"})
        if strays:
            result += "\nFAIL the page asked for what is not euview's: " + ", ".join(strays)
        print("\n".join("  " + l for l in result.split("\n")))
        lines = result.strip().split("\n")
        return 0 if lines[-1] == "PASS" and not any(l.startswith("FAIL") for l in lines) else 1
    finally:
        server.shutdown()
        shutil.rmtree(home, ignore_errors=True)


def take_shot(args, url, out, env):
    """Chrome over its debugging pipe (no port opened): load, wait for the driver's word, one picture."""
    r_in, w_in = os.pipe(); r_out, w_out = os.pipe()
    def child():
        os.dup2(r_in, 3); os.dup2(w_out, 4)
    p = subprocess.Popen(args, env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, preexec_fn=child, pass_fds=(3, 4), close_fds=True)
    os.close(r_in); os.close(w_out)
    buf = b""; n = [0]
    def send(method, params=None, session=None):
        n[0] += 1
        m = {"id": n[0], "method": method, "params": params or {}}
        if session: m["sessionId"] = session
        os.write(w_in, json.dumps(m).encode() + b"\0")
        return n[0]
    def read(want):
        nonlocal buf
        while True:
            while b"\0" in buf:
                raw, buf = buf.split(b"\0", 1)
                m = json.loads(raw)
                if m.get("id") == want:
                    return m.get("result", {})
            chunk = os.read(r_out, 1 << 16)
            if not chunk:
                raise RuntimeError("Chrome went away")
            buf += chunk
    try:
        target = read(send("Target.createTarget", {"url": url}))["targetId"]
        session = read(send("Target.attachToTarget", {"targetId": target, "flatten": True}))["sessionId"]
        end = time.time() + 90
        while Handler.result is None and time.time() < end:
            time.sleep(0.1)
        time.sleep(0.4)
        import base64
        data = read(send("Page.captureScreenshot", {"format": "png"}, session))["data"]
        with open(out, "wb") as f:
            f.write(base64.b64decode(data))
        print(out, "-", (Handler.result or "the page never said it stopped").split("\n")[-1])
        return 0
    finally:
        p.terminate()
        try: p.wait(10)
        except subprocess.TimeoutExpired: p.kill()


if __name__ == "__main__":
    sys.exit(main(sys.argv))
