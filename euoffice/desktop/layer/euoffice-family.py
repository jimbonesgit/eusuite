#!/usr/bin/env python3
"""euoffice's door to the family on the desktop (laid as /opt/euoffice/lib/euoffice/euoffice-family.py).

The family's desktop apps speak over one Unix socket each,
$XDG_RUNTIME_DIR/eu/<app>.sock (folder 0700, socket 0600), one JSON line in
and one JSON line out per connection, 64 KB at most each way — eu-desk's
FamilySocket protocol, spoken here in Python because the editor is
Collabora's C++ program and the layer does not patch a server into it.

  hello  → {ok, app, version, offers}
  status → {ok, app}
  show   → the running euoffice window comes forward (its session-bus activate())
  recent → {ok, json: [{"uri","name","kind","link"}]}  newest first; "max" (default 15)
           read from euoffice's own recent list (~/.config/euoffice/RecentDocuments.conf,
           Collabora's format); names and addresses only, never document content
  open   → {"uri": "file:///…"} opens it in euoffice (openFiles over the session bus)
  anything else → {ok:false, error:"unknown"} (a caller reads that as "absent")

Beside the socket, ZOTERO FOR THE EDITOR'S PAGE (2026-12-16, docs/EUOFFICE.md §4.2):
http://localhost:23129/api/… asks the person's own Zotero (localhost:23119) the
same thing and hands its answer on. The page cannot ask Zotero itself: Zotero
drops requests that look like a browser's and sends no cross-site headers. It is
a reader for that one page and nothing else: GET only, /api/ only, and only a
request whose Origin is file:// (a website's is its own address or "null", and
no page can choose it), asked for by this name (no rebound host names).

Started by the launcher beside the editor (--while-pid: it leaves when the
editor does). When another live copy already answers on the socket it
leaves at once; a socket nobody answers on is a dead copy's and is taken.
"""
import glob, html, http.client, http.server, json, os, re, socket, stat, subprocess, sys, threading, time, urllib.parse

APP = "euoffice"
VERSION = 1
LIMIT = 64 * 1024
READ_DEADLINE = 3.0
BUS, PATH, IFACE = "com.eumeter.euoffice", "/com/eumeter/euoffice", "com.eumeter.euoffice"
KINDS = {
    "text": "odt ott fodt doc docx docm dotx rtf txt",
    "sheet": "ods ots fods xls xlsx xlsm xltx csv",
    "slides": "odp otp fodp ppt pptx ppsx potx",
    "drawing": "odg otg fodg vsd vsdx svg",
    "pdf": "pdf",
}


def runtime_dir():
    d = os.environ.get("XDG_RUNTIME_DIR") or f"/run/user/{os.getuid()}"
    return os.path.join(d, "eu")


def config_dir():
    base = os.environ.get("XDG_CONFIG_HOME") or os.path.expanduser("~/.config")
    return os.path.join(base, APP)


def kind(name):
    ext = name.rsplit(".", 1)[-1].lower() if "." in name else ""
    for k, exts in KINDS.items():
        if ext in exts.split():
            return k
    return "other"


FRESH = re.compile(r"(Untitled|Text Document|Presentation|Spreadsheet|Drawing|Sans titre|Unbenannt|無題)( \([0-9]+\))?\.[A-Za-z]+")


def hidden(uri):
    """As the app's own list (common/RecentFiles.cpp, pass 10): a file gone, temporary, a lock file, or a new
    document never saved is left out."""
    if not uri.startswith("file://"):
        return False
    path = urllib.parse.unquote(urllib.parse.urlparse(uri).path)
    try:
        st = os.stat(path)
    except OSError:
        return True
    if not os.path.isfile(path) or not os.access(path, os.R_OK):
        return True
    cache = os.environ.get("XDG_CACHE_HOME") or os.path.expanduser("~/.cache")
    tmp = os.environ.get("TMPDIR", "")
    for d in ["/tmp", "/var/tmp", "/dev/shm", cache] + ([tmp] if tmp else []):
        if path.startswith(d.rstrip("/") + "/"):
            return True
    name = os.path.basename(path)
    if name.startswith(".~lock.") or name.startswith("~$"):
        return True
    if not FRESH.fullmatch(name):
        return False
    born = getattr(st, "st_birthtime", None)
    if born is None:  # Linux: os.stat has no birth time; stat(1) reads it (statx)
        try:
            born = float(subprocess.run(["stat", "-c", "%.3W", path], capture_output=True, text=True, timeout=2).stdout.strip() or 0)
        except Exception:
            born = 0
    return bool(born > 0 and st.st_mtime - born < 3)


def recent(limit=15):
    """Collabora's RecentDocuments.conf: per entry, a line `uri[\\tdisplayUri]`, then a line with its time."""
    out = []
    try:
        lines = open(os.path.join(config_dir(), "RecentDocuments.conf"), encoding="utf-8").read().split("\n")
    except OSError:
        return out
    for i in range(0, len(lines) - 1, 2):
        first = lines[i]
        if not first:
            break
        uri, _, shown = first.partition("\t")
        if hidden(uri):
            continue
        name = urllib.parse.unquote((shown or uri).rstrip("/").rsplit("/", 1)[-1])
        out.append({"uri": uri, "name": name, "kind": kind(name),
                    "link": "eu://euoffice/doc/" + urllib.parse.quote(uri, safe="") + "?label=" + urllib.parse.quote(name)})
        if len(out) >= limit:
            break
    return out


def bus_call(method, *args):
    try:
        subprocess.run(["gdbus", "call", "--session", "--dest", BUS, "--object-path", PATH,
                        "--method", f"{IFACE}.{method}", *args],
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=5, check=True)
        return True
    except Exception:
        return False


def answer(req):
    op = req.get("op")
    if op == "hello":
        return {"ok": True, "app": APP, "version": VERSION, "offers": ["recent", "open"]}
    if op == "status":
        return {"ok": True, "app": APP}
    if op == "show":
        return {"ok": bus_call("activate")}
    if op == "recent":
        n = req.get("max", 15)
        n = max(1, min(100, n if isinstance(n, int) else 15))
        return {"ok": True, "json": json.dumps(recent(n))}
    if op == "open":
        uri = str(req.get("uri", ""))
        if not uri.startswith("file://"):
            return {"ok": False, "error": "only file:// documents"}
        # the editor's openFiles takes file PATHS (it builds each with Poco::Path), not file:// URIs
        path = urllib.parse.unquote(urllib.parse.urlsplit(uri).path)
        if not os.path.isfile(path):
            return {"ok": False, "error": "no such file"}
        return {"ok": bus_call("openFiles", "['" + path.replace("\\", "\\\\").replace("'", "\\'") + "']")}
    return {"ok": False, "error": "unknown"}


def ask(path, req, timeout=0.8):
    try:
        with socket.socket(socket.AF_UNIX, socket.SOCK_STREAM) as s:
            s.settimeout(timeout); s.connect(path)
            s.sendall((json.dumps(req) + "\n").encode())
            return s.makefile().readline() or None
    except OSError:
        return None


def serve(conn):
    with conn:
        conn.settimeout(READ_DEADLINE)
        buf = b""
        try:
            while b"\n" not in buf and len(buf) <= LIMIT:
                chunk = conn.recv(4096)
                if not chunk:
                    break
                buf += chunk
            if len(buf) > LIMIT:
                return
            req = json.loads(buf.split(b"\n", 1)[0].decode("utf-8") or "{}")
            reply = answer(req if isinstance(req, dict) else {})
        except Exception:
            reply = {"ok": False, "error": "bad request"}
        data = (json.dumps(reply) + "\n").encode()
        if len(data) <= LIMIT:
            try:
                conn.sendall(data)
            except OSError:
                pass


ZOTERO, DOOR = 23119, 23129


def zotero_styles():
    """Zotero's own folders of citation styles: where it says its data is, else ~/Zotero. Only ever read."""
    home = os.path.expanduser("~")
    places = []
    for prefs in sorted(glob.glob(os.path.join(home, ".zotero/zotero/*/prefs.js"))):
        try:
            with open(prefs, encoding="utf-8", errors="replace") as f:
                said = dict(re.findall(r'^user_pref\("extensions\.zotero\.(useDataDir|dataDir)", (.*)\);', f.read(), re.M))
            if said.get("useDataDir") == "true":
                places.append(json.loads(said["dataDir"]))
        except (OSError, ValueError, KeyError):
            pass
    places.append(os.path.join(home, "Zotero"))
    return [os.path.join(p, "styles", sub) for p in places for sub in ("", "hidden")]


def zotero_style(name):
    """One style as its file says it, or None. Zotero keeps the parent of a style it has in "hidden"."""
    if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_-]{0,200}", name):
        return None
    for folder in zotero_styles():
        try:
            with open(os.path.join(folder, name + ".csl"), "rb") as f:
                return f.read(4_000_000)
        except OSError:
            pass
    return None


def zotero_style_list():
    """The styles Zotero has here, in the shape of zotero.org's own list."""
    out = {}
    for folder in zotero_styles():
        if os.path.basename(folder) == "hidden":
            continue
        for path in glob.glob(os.path.join(folder, "*.csl")):
            name = os.path.basename(path)[:-4]
            text = (zotero_style(name) or b"").decode("utf-8", "replace")
            title = re.search(r"<title[^>]*>([^<]+)</title>", text)
            fmt = re.search(r'citation-format="([a-z-]+)"', text)
            if title and name not in out:
                out[name] = {"name": name, "title": html.unescape(title.group(1)).strip(),
                             "dependent": int('rel="independent-parent"' in text),
                             "categories": {"format": fmt.group(1) if fmt else "", "fields": []}}
    return sorted(out.values(), key=lambda s: s["title"].lower())


class ZoteroDoor(http.server.BaseHTTPRequestHandler):
    timeout = 10

    def do_GET(self):
        if (self.headers.get("Origin") != "file://" or self.headers.get("Host") != f"localhost:{DOOR}"
                or not self.path.startswith(("/api/", "/styles/", "/styles-files/"))):
            return self.give(403, "text/plain", b"", {})
        # the styles Zotero has on this computer: a citation needs its style's layout, and not the internet
        if self.path == "/styles-files/styles.json":
            return self.give(200, "application/json", json.dumps(zotero_style_list()).encode(), {})
        if not self.path.startswith("/api/"):
            csl = zotero_style(self.path[len("/styles/"):]) if self.path.startswith("/styles/") else None
            return self.give(200 if csl else 404, "application/vnd.citationstyles.style+xml", csl or b"", {})
        try:
            z = http.client.HTTPConnection("127.0.0.1", ZOTERO, timeout=60)
            z.request("GET", self.path, headers={"Host": f"localhost:{ZOTERO}", "User-Agent": APP, "Zotero-Allowed-Request": "1"})
            r = z.getresponse()
            body = r.read()
            z.close()
        except (OSError, http.client.HTTPException):
            return self.give(502, "text/plain", b"Zotero does not answer", {})
        kept = {h: r.headers[h] for h in ("Total-Results", "Last-Modified-Version", "Link") if r.headers[h]}
        self.give(r.status, r.headers.get("Content-Type", "text/plain"), body, kept)

    def give(self, status, kind_, body, more):
        self.send_response(status)
        self.send_header("Content-Type", kind_)
        self.send_header("Content-Length", str(len(body)))
        if status != 403:
            self.send_header("Access-Control-Allow-Origin", "file://")
            self.send_header("Access-Control-Expose-Headers", "Total-Results, Last-Modified-Version, Link")
        self.send_header("Vary", "Origin")
        for k, v in more.items():
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *a):
        pass


def zotero_door():
    """Open while the editor runs. Taken by another program: no local Zotero in the editor, all else as ever."""
    try:
        s = http.server.ThreadingHTTPServer(("127.0.0.1", DOOR), ZoteroDoor)
    except OSError:
        return
    s.daemon_threads = True
    threading.Thread(target=s.serve_forever, daemon=True).start()


def main():
    pid = None
    if "--while-pid" in sys.argv:
        pid = int(sys.argv[sys.argv.index("--while-pid") + 1])
    d = runtime_dir()
    os.makedirs(d, exist_ok=True)
    os.chmod(d, stat.S_IRWXU)
    path = os.path.join(d, f"{APP}.sock")
    if os.path.exists(path):
        if ask(path, {"op": "hello"}) is not None:
            return                     # a live copy holds the door
        os.unlink(path)                # a dead copy's leftover
    srv = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
    try:
        srv.bind(path)
    except OSError:
        return                         # lost a race with another copy starting
    os.chmod(path, stat.S_IRUSR | stat.S_IWUSR)
    srv.listen(8)
    srv.settimeout(2.0)
    zotero_door()
    try:
        while True:
            if pid is not None:
                try:
                    os.kill(pid, 0)
                except ProcessLookupError:
                    break              # the editor has gone: so does its door
                except PermissionError:
                    pass
            try:
                c, _ = srv.accept()
            except socket.timeout:
                continue
            threading.Thread(target=serve, args=(c,), daemon=True).start()
    finally:
        srv.close()
        try:
            os.unlink(path)
        except OSError:
            pass


if __name__ == "__main__":
    main()
