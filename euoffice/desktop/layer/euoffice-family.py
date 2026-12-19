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
  tab    → a document's tab in another family app's window and back (docs/SHARED_TABS.md, eu-desk's
           TabLender and TabDoor, the same words and the same rules); the window's part is the
           editor's own (layer_lend.py): euTabs, euLend, euHome, euClose, euShow over the session bus
  eu-changed, eu-move, eu-hosts → the editor's own words to its door, taken from the editor's process only
  anything else → {ok:false, error:"unknown"} (a caller reads that as "absent")

Beside the socket, ZOTERO FOR THE EDITOR'S PAGE (2026-12-16, docs/EUOFFICE.md §4.2):
http://localhost:23129/api/… asks the person's own Zotero (localhost:23119) the
same thing and hands its answer on. The page cannot ask Zotero itself: Zotero
drops requests that look like a browser's and sends no cross-site headers. It is
a reader for that one page and nothing else: GET only, /api/ only, and only a
request whose Origin is file:// (a website's is its own address or "null", and
no page can choose it), asked for by this name (no rebound host names).

Beside it, EUREFERENCES FOR THE EDITOR'S PAGE (2026-12-19, docs/EUREFERENCES.md "In euoffice"): when
eureferences is installed, POST http://localhost:23129/eureferences/ask carries the page's question (check, search,
cite, restyle) to eureferences' own rules, run as `eureferences --editor` beside the door and spoken to over a pipe,
one JSON line each way. The same gate as Zotero's (Origin file://, this name); started at the first question, ended
when it has been idle for ten minutes and always when the door ends (its input closes). Without eureferences
installed, /eureferences/hello says so and the page shows nothing of it.

Started by the launcher beside the editor (--while-pid: it leaves when the
editor does). When another live copy already answers on the socket it
leaves at once; a socket nobody answers on is a dead copy's and is taken.
"""
import ast, concurrent.futures, glob, html, http.client, http.server, json, os, re, secrets, socket, stat, struct, subprocess, sys, threading, time, urllib.parse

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


def bus_ask(method, *args):
    """The editor's answer (a string or a yes), or None when it is not there."""
    try:
        r = subprocess.run(["gdbus", "call", "--session", "--dest", BUS, "--object-path", PATH, "--method", f"{IFACE}.{method}", *[json.dumps(a) for a in args]],
                           stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, timeout=8, check=True, text=True).stdout.strip()
        return {"(true,)": True, "(false,)": False}.get(r) if r in ("(true,)", "(false,)") else ast.literal_eval(r)[0]
    except Exception:
        return None


FAMILY = ["eumeter", "eubrowser", "eufiles", "euview", "euweather", "eumessages", "eutime", "eubooks", "eucalendar",
          "eustudio", "eureferences", "euhome", "eusync", "eusafe"]   # (eumail takes no other app's tab)
KEY, TAB = re.compile(r"[A-Za-z0-9_-]{16,64}"), re.compile(r"[A-Za-z0-9._:-]{1,100}")
LEASE, TICKET = 15.0, 60.0


def ok(**more):
    return {"ok": True, "app": APP, **more}


def err(why, **more):
    return {"ok": False, "error": why, **more}


def line(s):
    """One line a person can read (TabWire.title)."""
    return "".join(" " if ord(c) < 32 or 127 <= ord(c) < 160 or "\u202a" <= c <= "\u202e" or "\u2066" <= c <= "\u2069" else c for c in s or "").strip()[:200]


class Lender:
    """Which tabs are lent, to whom, under which lease: eu-desk's TabLender, rule for rule.

    A ticket exists only from the person's own drag or "Move to…" (or euhome's, eubrowser's `give`), works once and lapses
    in a minute; every later word carries the lease of that one lending. [lock] is never held while another program is asked."""

    def __init__(self, ask_host=None, editor=bus_ask, now=time.monotonic, pins=None):
        self.ask_host = ask_host or (lambda host, say, t=3.0: ask_app(host, say, t))
        self.editor, self.now = editor, now
        self.lock = threading.RLock()
        self.lent, self.tickets, self.titles = {}, {}, {}
        self.pins_file = pins
        self.pins = self._read_pins()           # pin → [path, host]: found again after a restart

    def _read_pins(self):
        try:
            with open(self.pins_file, encoding="utf-8") as f:
                return {k: v for k, v in json.load(f).items() if KEY.fullmatch(k) and isinstance(v, list) and len(v) == 2}
        except Exception:
            return {}

    def _keep_pins(self):
        if not self.pins_file:
            return
        try:
            os.makedirs(os.path.dirname(self.pins_file), exist_ok=True)
            fresh = self.pins_file + ".new"
            with os.fdopen(os.open(fresh, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600), "w", encoding="utf-8") as f:
                json.dump(self.pins, f)
            os.replace(fresh, self.pins_file)
        except OSError:
            pass

    def tabs(self):
        """The editor's tabs now; one just started is waited for a moment."""
        until = self.now() + 1.6
        while True:
            said = self.editor("euTabs")
            if said is not None or self.now() > until:
                break
            time.sleep(0.3)
        try:
            found = json.loads(said or "[]")
        except ValueError:
            return []
        out = []
        for t in found:
            if not TAB.fullmatch(str(t.get("tab", ""))):
                continue
            path, title = str(t.get("path", "")), line(str(t.get("title", "")))
            title = title or os.path.basename(path) or "euoffice"
            out.append({"tab": t["tab"], "title": title, "path": path, "link": doc_link(path, title)})
        return out

    def ticket(self, tab):
        with self.lock:
            if tab in self.lent:
                return None
            now = self.now()
            self.tickets = {k: v for k, v in self.tickets.items() if v[1] >= now and v[0] != tab}
            key = secrets.token_hex(16)
            self.tickets[key] = (tab, now + TICKET)
            return key

    def offer_to(self, host, tab):
        if host not in FAMILY or not any(t["tab"] == tab for t in self.tabs()):
            return False
        with self.lock:
            away = self.lent.get(tab)
        if away:
            return False
        key = self.ticket(tab)
        if not key:
            return False
        a = self.ask_host(host, {"op": "tab", "v": 1, "act": "offer", "drag": json.dumps({"v": 1, "owner": APP, "tab": tab, "ticket": key})}, 9.0)
        if a and a.get("ok"):
            return True
        with self.lock:
            self.tickets.pop(key, None)
        return False

    def held(self, req):
        l = self.lent.get(req.get("tab"))
        return l if l and l["lease"] == req.get("lease") else None

    def give(self, tab, host, how):
        it = next((t for t in self.tabs() if t["tab"] == tab), None)
        if not it:
            return err("closed")
        with self.lock:
            was = self.lent.get(tab)
            if was and was["until"] >= self.now():
                return err("elsewhere", host=was["host"])
            # taken before the window is asked for: two hosts at once, one gets it
            l = self.lent[tab] = {"host": host, "lease": secrets.token_hex(16), "how": "link", "until": self.now() + LEASE, "shown": False}
            self.titles[tab] = it["title"]
        if isinstance(how, list) and "glued" in how and self.editor("euLend", tab, l["lease"]) == "glued":
            l["how"] = "glued"
        l["until"] = self.now() + LEASE
        return ok(tab=tab, owner=APP, lease=l["lease"], link=it["link"], title=it["title"], how=l["how"], window=0)

    def home(self, tab, close=False):
        self.editor("euClose" if close else "euHome", tab)

    def open_path(self, path, wait):
        """The tab of the document at [path], opened when it is not."""
        until, asked = self.now() + wait, False
        while True:
            for t in self.tabs():
                if path and t["path"] == path:
                    return t["tab"]
                if not path and not t["path"]:
                    return t["tab"]
            if not path or self.now() > until or not os.path.isfile(path):
                return None
            if not asked:
                asked = bool(open_file(path))
            time.sleep(0.4)

    def answer(self, req):
        act, host = req.get("act"), req.get("host")
        if req.get("v", 1) != 1:
            return err("bad tab")
        if act in ("take", "wake", "give", "again") and (host not in FAMILY):
            return err("bad host")
        if act == "offer":
            try:
                d = json.loads(str(req.get("drag", ""))[:1000])
            except ValueError:
                return err("bad drag")
            if not isinstance(d, dict) or d.get("owner") != APP:
                return err("hosts nothing")
            with self.lock:
                l = self.lent.get(d.get("tab"))
                mine = bool(l and l["lease"] == d.get("ticket"))
            if mine:
                self.recall(d["tab"])
            return ok() if mine else ok(home=False)
        if act == "list":
            now = self.tabs()
            with self.lock:
                return ok(tabs=[{"tab": t["tab"], "title": t["title"], "link": t["link"], "host": self.lent.get(t["tab"], {}).get("host")} for t in now])
        if act == "give":
            return ok() if self.offer_to(host, str(req.get("tab", ""))) else err("not taken")
        if act == "again":
            link = str(req.get("link", ""))
            path = path_of(link)
            tab = next((t["tab"] for t in self.tabs() if t["tab"] == req.get("tab")), None) or (self.open_path(path, 6.0) if path else None)
            if not tab:
                return err("closed")
            with self.lock:
                if tab in self.lent:
                    return err("elsewhere", host=self.lent[tab]["host"])
            key = self.ticket(tab)
            return ok(drag=json.dumps({"v": 1, "owner": APP, "tab": tab, "ticket": key})) if key else err("closed")
        if act == "take":
            key = str(req.get("ticket", ""))
            with self.lock:
                t = self.tickets.pop(key, None)
                if t and t[1] < self.now():
                    t = None
                # dragged on from the host it is in, which handed over its lease
                moved = None if t else next(((k, v) for k, v in self.lent.items() if v["lease"] == key and v["until"] >= self.now() and v["host"] != host), None)
                if moved:
                    del self.lent[moved[0]]
            if t:
                return self.give(t[0], host, req.get("how"))
            if not moved:
                return err("no ticket")
            tab, was = moved
            self.ask_host(was["host"], {"op": "tab", "v": 1, "act": "recall", "tab": tab, "lease": was["lease"]})
            if was["how"] == "glued":
                self.home(tab)
            return self.give(tab, host, req.get("how"))
        if act == "wake":
            with self.lock:
                pin = self.pins.get(str(req.get("pin", "")))
            if not pin or pin[1] != host:
                return err("no pin")
            tab = self.open_path(pin[0], 8.0)
            return self.give(tab, host, req.get("how")) if tab else err("closed")
        if act in ("here", "place", "pinned", "back", "clicked"):
            shown = False
            with self.lock:
                l = self.held(req)
                if not l:
                    return err("no lease")
                if act == "here":
                    l["until"] = self.now() + LEASE
                elif act == "place":
                    shown, l["shown"] = bool(req.get("shown")) and not l["shown"] and l["how"] == "link", bool(req.get("shown"))
                elif act == "back":
                    del self.lent[req["tab"]]
            if shown:
                self.editor("euShow", req["tab"])        # lent as a link: its own window comes forward
            if act == "back":
                self.home(req["tab"], close=bool(req.get("close")))
            if act == "pinned":
                path = next((t["path"] for t in self.tabs() if t["tab"] == req["tab"]), None)
                with self.lock:
                    self.pins = {k: v for k, v in self.pins.items() if v != [path, l["host"]]}
                    key = None
                    if req.get("on") and path is not None:
                        key = secrets.token_hex(16)
                        self.pins[key] = [path, l["host"]]
                    self._keep_pins()
                if key:
                    return ok(pin=key)
            return ok()
        return err("bad tab")

    def recall(self, tab):
        with self.lock:
            l = self.lent.pop(tab, None)
        if l:
            self.ask_host(l["host"], {"op": "tab", "v": 1, "act": "recall", "tab": tab, "lease": l["lease"]})
            self.home(tab)
        return bool(l)

    def changed(self):
        """The editor's tabs changed: hosts hear a new title, and that a tab closed."""
        with self.lock:
            if not self.lent:
                return
            before = {k: v["lease"] for k, v in self.lent.items()}
        said = self.editor("euTabs")
        if said is None:
            return
        now = {t["tab"]: t["title"] for t in self.tabs()}
        tell = []
        with self.lock:
            for tab, l in list(self.lent.items()):
                if before.get(tab) != l["lease"]:
                    continue                              # lent meanwhile
                if tab not in now:
                    del self.lent[tab]
                    tell.append((l["host"], {"act": "closed", "tab": tab, "lease": l["lease"], "asleep": False}))
                elif now[tab] != self.titles.get(tab):
                    self.titles[tab] = now[tab]
                    tell.append((l["host"], {"act": "said", "tab": tab, "lease": l["lease"], "title": now[tab]}))
        for host, say in tell:
            self.ask_host(host, {"op": "tab", "v": 1, **say})

    def tick(self):
        """A host that went without a word gives its tabs back by not saying `here`."""
        with self.lock:
            gone = [k for k, v in self.lent.items() if v["until"] < self.now()]
            for k in gone:
                del self.lent[k]
        for k in gone:
            self.home(k)

    def ending(self):
        """The editor has gone: a pinned tab sleeps in its host, any other closes there."""
        with self.lock:
            all_, self.lent = self.lent, {}
        for tab, l in all_.items():
            self.ask_host(l["host"], {"op": "tab", "v": 1, "act": "closed", "tab": tab, "lease": l["lease"], "asleep": True}, 1.0)


def doc_link(path, title):
    if not path:
        return "eu://euoffice/page/start?label=euoffice"
    return "eu://euoffice/doc/" + urllib.parse.quote("file://" + urllib.parse.quote(path), safe="") + "?label=" + urllib.parse.quote(title)


def path_of(link):
    m = re.fullmatch(r"eu://euoffice/doc/([^?#]+)(?:\?.*)?", link)
    uri = urllib.parse.unquote(m.group(1)) if m else ""
    return urllib.parse.unquote(urllib.parse.urlsplit(uri).path) if uri.startswith("file://") else ""


def ask_app(app, say, timeout=3.0):
    if app not in FAMILY:
        return None
    try:
        a = json.loads(ask(os.path.join(runtime_dir(), f"{app}.sock"), say, timeout) or "null")
        return a if isinstance(a, dict) else None
    except ValueError:
        return None


def hosts():
    """The family apps open now that take a tab."""
    there = [a for a in FAMILY if os.path.exists(os.path.join(runtime_dir(), f"{a}.sock"))]
    if not there:
        return []
    pool = concurrent.futures.ThreadPoolExecutor(len(there))
    said = {a: pool.submit(ask_app, a, {"op": "hello"}, 0.5) for a in there}
    pool.shutdown(wait=True)
    return [a for a in there if "tab" in ((said[a].result() or {}).get("offers") or [])]


def open_file(path):
    return bus_call("openFiles", "['" + path.replace("\\", "\\\\").replace("'", "\\'") + "']")


LENDER = Lender(pins=os.path.join(config_dir(), "lent-pins.json"))
EDITOR = None    # the editor's process


def answer(req, pid=None):
    op = req.get("op")
    if op == "tab":
        return LENDER.answer(req)
    if op in ("eu-changed", "eu-move", "eu-hosts"):
        if EDITOR is not None and pid != EDITOR:
            return err("unknown")
        if op == "eu-hosts":
            return ok(hosts=hosts())
        if op == "eu-move":
            return ok() if LENDER.offer_to(str(req.get("host", "")), str(req.get("tab", ""))) else err("not taken")
        LENDER.changed()
        return ok()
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
        return {"ok": open_file(path)}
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
            peer = struct.unpack("3i", conn.getsockopt(socket.SOL_SOCKET, socket.SO_PEERCRED, 12))[0]
            reply = answer(req if isinstance(req, dict) else {}, peer)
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


def eureferences_program():
    """eureferences on this computer, as the family finds it (eu-desk FamilyOpen.program), or None."""
    given = os.environ.get("EUOFFICE_EUREFERENCES")          # tests: a stand-in, or the core's own helper
    for p in ([given] if given else []) + ["/opt/eureferences/bin/eureferences", os.path.expanduser("~/.local/bin/eureferences")]:
        if p and os.path.isfile(p) and os.access(p, os.X_OK):
            return p
    return None


REF_OPS = {"hello", "search", "check", "cite", "restyle", "styles"}
REF_IDLE, REF_WAIT = 600.0, 90.0


class References:
    """eureferences' rules for the page: one helper process at a time, asked one question at a time."""

    def __init__(self, program=eureferences_program, now=time.monotonic):
        self.program, self.now = program, now
        self.lock = threading.Lock()
        self.proc, self.last, self.n = None, 0.0, 0

    def there(self):
        return self.program() is not None

    def _start(self):
        prog = self.program()
        if not prog:
            return None
        self.proc = subprocess.Popen([prog, "--editor"], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                                     start_new_session=False, close_fds=True)
        return self.proc

    def ask(self, req):
        with self.lock:
            p = self.proc if self.proc and self.proc.poll() is None else self._start()
            if p is None:
                return {"ok": False, "error": "absent"}
            self.n += 1
            req = dict(req, n=self.n)
            self.last = self.now()
            got = {}
            def read():
                try:
                    got["line"] = p.stdout.readline()
                except Exception:
                    pass
            try:
                p.stdin.write((json.dumps(req) + "\n").encode()); p.stdin.flush()
            except OSError:
                self._end()
                return {"ok": False, "error": "eureferences did not answer"}
            t = threading.Thread(target=read, daemon=True); t.start(); t.join(REF_WAIT)
            self.last = self.now()
            try:
                a = json.loads(got.get("line") or b"null")
            except ValueError:
                a = None
            if not isinstance(a, dict) or a.get("n") != self.n:
                self._end()                     # out of step or silent: a fresh one next time
                return {"ok": False, "error": "eureferences did not answer"}
            a.pop("n", None)
            return a

    def _end(self):
        p, self.proc = self.proc, None
        if p and p.poll() is None:
            try:
                p.stdin.close()
            except OSError:
                pass
            try:
                p.wait(3)
            except subprocess.TimeoutExpired:
                p.kill(); p.wait(3)

    def tick(self):
        """Idle for ten minutes: it goes, and is started again at the next question."""
        if self.lock.acquire(blocking=False):
            try:
                if self.proc and self.now() - self.last > REF_IDLE:
                    self._end()
            finally:
                self.lock.release()

    def ending(self):
        with self.lock:
            self._end()


REFERENCES = References()


class ZoteroDoor(http.server.BaseHTTPRequestHandler):
    timeout = 10

    def ours(self):
        return self.headers.get("Origin") == "file://" and self.headers.get("Host") == f"localhost:{DOOR}"

    def do_GET(self):
        if self.path == "/eureferences/hello" and self.ours():
            return self.give(200, "application/json", json.dumps({"there": REFERENCES.there()}).encode(), {})
        if not self.ours() or not self.path.startswith(("/api/", "/styles/", "/styles-files/")):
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

    def do_POST(self):
        """The page's question for eureferences. Sent as text/plain, so no browser asks first (no preflight)."""
        if self.path != "/eureferences/ask":
            return self.give(501, "text/plain", b"", {})
        if not self.ours():
            return self.give(403, "text/plain", b"", {})
        try:
            size = int(self.headers.get("Content-Length") or "-1")
        except ValueError:
            size = -1
        if not 0 < size <= 8_000_000:
            return self.give(413, "text/plain", b"", {})
        try:
            req = json.loads(self.rfile.read(size).decode("utf-8"))
        except (ValueError, UnicodeDecodeError):
            req = None
        if not isinstance(req, dict) or req.get("op") not in REF_OPS:
            return self.give(400, "application/json", b'{"ok": false, "error": "bad request"}', {})
        # a file is read only when it is a document open in this editor, never a path a page names at will
        if "path" in req and str(req.get("path")) not in [t["path"] for t in LENDER.tabs() if t["path"]]:
            return self.give(403, "application/json", b'{"ok": false, "error": "not an open document"}', {})
        self.give(200, "application/json", json.dumps(REFERENCES.ask(req)).encode(), {})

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


def ticking():
    while True:
        time.sleep(3)
        try:
            LENDER.tick()
        except Exception:
            pass
        try:
            REFERENCES.tick()
        except Exception:
            pass


def main():
    global EDITOR
    pid = None
    if "--while-pid" in sys.argv:
        EDITOR = pid = int(sys.argv[sys.argv.index("--while-pid") + 1])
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
    threading.Thread(target=ticking, daemon=True).start()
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
        LENDER.ending()
        REFERENCES.ending()
        srv.close()
        try:
            os.unlink(path)
        except OSError:
            pass


if __name__ == "__main__":
    main()
