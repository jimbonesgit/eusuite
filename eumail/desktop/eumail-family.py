#!/usr/bin/env python3
"""eumail's door to the family on the desktop (installed as ~/.local/share/eumail/eumail-family).

The family's desktop apps speak over one Unix socket each,
$XDG_RUNTIME_DIR/eu/<app>.sock (folder 0700, socket 0600), one JSON line in
and one JSON line out per connection, 64 KB at most each way: eu-desk's
FamilySocket protocol, spoken here in Python because eumail is Thunderbird,
which the layer never patches.

Thunderbird starts this program itself: the layer's MailExtension
(layer/extension, laid in the profile by the launcher) calls
runtime.connectNative("eumail_family"), and Thunderbird runs the program its
native-messaging manifest names, talking over stdin/stdout (a 4-byte length,
then JSON). So the door is open exactly while eumail runs, and closes with
it (stdin ends).

  hello  → {ok, app, version, offers}           answered here
  status → {ok, app}                             answered here
  show, accounts, inbox, search, open,           handed to the extension,
  read, unread, translate, never
                                                 which answers from Thunderbird
                                                 (shapes: layer/extension/background.js)
  anything else → {ok:false, error:"unknown"}   (a caller reads that as "absent")

When another live copy already answers on the socket this one serves
nothing and just keeps the pipe drained until Thunderbird closes it; a
socket nobody answers on is a dead copy's and is taken.

  eumail-family --ask '<json>'   one question to the running door, the answer
                                 printed (the launcher hands links over this way)
"""
import json, os, signal, socket, stat, struct, sys, threading

APP = "eumail"
VERSION = 2
LIMIT = 64 * 1024
READ_DEADLINE = 3.0
ANSWER_DEADLINE = 8.0
OFFERS = ["accounts", "inbox", "search", "open", "read", "unread", "translate", "never"]
FORWARDED = {"show", "accounts", "inbox", "search", "open", "read", "unread", "translate", "never"}


def runtime_dir():
    d = os.environ.get("XDG_RUNTIME_DIR") or f"/run/user/{os.getuid()}"
    return os.path.join(d, "eu")


def sock_path():
    return os.path.join(runtime_dir(), f"{APP}.sock")


def ask(path, req, timeout=0.8):
    try:
        with socket.socket(socket.AF_UNIX, socket.SOCK_STREAM) as s:
            s.settimeout(timeout); s.connect(path)
            s.sendall((json.dumps(req) + "\n").encode())
            return s.makefile().readline() or None
    except OSError:
        return None


class Extension:
    """The pipe to Thunderbird: numbered questions out, answers matched back."""

    def __init__(self):
        self.out = sys.stdout.buffer
        self.inp = sys.stdin.buffer
        self.lock = threading.Lock()
        self.waiting = {}
        self.n = 0
        self.closed = threading.Event()

    def send(self, obj):
        data = json.dumps(obj).encode()
        with self.lock:
            self.out.write(struct.pack("=I", len(data)) + data)
            self.out.flush()

    def read_forever(self):
        try:
            while True:
                head = self.inp.read(4)
                if len(head) < 4:
                    break
                (size,) = struct.unpack("=I", head)
                body = self.inp.read(size)
                if len(body) < size:
                    break
                try:
                    msg = json.loads(body.decode("utf-8"))
                except ValueError:
                    continue
                slot = self.waiting.get(msg.get("n")) if isinstance(msg, dict) else None
                if slot is not None:
                    slot["reply"] = msg.get("reply")
                    slot["done"].set()
        finally:
            self.closed.set()

    def call(self, req):
        with self.lock:
            self.n += 1
            n = self.n
        slot = {"done": threading.Event(), "reply": None}
        self.waiting[n] = slot
        try:
            self.send({"n": n, "req": req})
            if not slot["done"].wait(ANSWER_DEADLINE):
                return {"ok": False, "error": "busy"}
            r = slot["reply"]
            return r if isinstance(r, dict) else {"ok": False, "error": "unknown"}
        except OSError:
            return {"ok": False, "error": "busy"}
        finally:
            self.waiting.pop(n, None)


def fit(reply):
    """64 KB at most: a long list loses its oldest rows rather than the answer failing."""
    data = (json.dumps(reply) + "\n").encode()
    if len(data) <= LIMIT or not isinstance(reply.get("json"), str):
        return data
    try:
        rows = json.loads(reply["json"])
    except ValueError:
        return data
    while rows and len(data) > LIMIT:
        rows = rows[: max(0, len(rows) * 3 // 4)]
        reply = dict(reply, json=json.dumps(rows))
        data = (json.dumps(reply) + "\n").encode()
    return data


def answer(ext, req):
    op = req.get("op")
    if op == "hello":
        return {"ok": True, "app": APP, "version": VERSION, "offers": OFFERS}
    if op == "tones":                     # eumeter wrote the switch's file; eumail looks at it every minute (EuTones.sys.mjs)
        return {"ok": True, "app": "eumail"}
    if op == "status":
        return {"ok": True, "app": APP}
    if op in FORWARDED:
        return ext.call(req)
    return {"ok": False, "error": "unknown"}


def serve(ext, conn):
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
            reply = answer(ext, req if isinstance(req, dict) else {})
        except Exception:
            reply = {"ok": False, "error": "bad request"}
        data = fit(reply)
        if len(data) <= LIMIT:
            try:
                conn.settimeout(READ_DEADLINE)
                conn.sendall(data)
            except OSError:
                pass


def main():
    if len(sys.argv) > 2 and sys.argv[1] == "--ask":
        got = ask(sock_path(), json.loads(sys.argv[2]), timeout=ANSWER_DEADLINE + 1)
        if got is None:
            sys.exit(1)
        sys.stdout.write(got)
        return

    # Stopped from outside: leave through the same door as when Thunderbird closes the pipe.
    signal.signal(signal.SIGTERM, lambda *_: sys.exit(0))
    ext = Extension()
    threading.Thread(target=ext.read_forever, daemon=True).start()

    d = runtime_dir()
    os.makedirs(d, exist_ok=True)
    os.chmod(d, stat.S_IRWXU)
    path = sock_path()
    srv = None
    if os.path.exists(path) and ask(path, {"op": "hello"}) is not None:
        pass                              # a live copy holds the door: serve nothing
    else:
        try:
            os.unlink(path)               # a dead copy's leftover
        except OSError:
            pass
        try:
            srv = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
            srv.bind(path)
            os.chmod(path, stat.S_IRUSR | stat.S_IWUSR)
            srv.listen(8)
            srv.settimeout(1.0)
        except OSError as e:
            srv = None                    # lost a race with another copy starting, or no socket can be made here
            print(f"eumail-family: no door at {path}: {e}", file=sys.stderr)
    try:
        while not ext.closed.is_set():
            if srv is None:
                ext.closed.wait(1.0)
                continue
            try:
                c, _ = srv.accept()
            except socket.timeout:
                continue
            threading.Thread(target=serve, args=(ext, c), daemon=True).start()
    finally:
        if srv is not None:
            srv.close()
            try:
                os.unlink(path)
            except OSError:
                pass


if __name__ == "__main__":
    main()
