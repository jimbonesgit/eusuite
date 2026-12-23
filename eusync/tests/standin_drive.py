#!/usr/bin/env python3
"""A STAND-IN FOR GOOGLE DRIVE, for tests (docs/EUSYNC_SPEC.md §16). Nothing here is Google's and nothing leaves
this computer: it answers, on 127.0.0.1, the few requests eusync makes of Drive (eusync-core DriveRest), from a
folder tree kept in memory. A phone on the emulator reaches it as 10.0.2.2 (a debug build of eusync only,
src/debug TestDrive); a test on this computer as 127.0.0.1.

    python3 eusync/tests/standin_drive.py <port> [log file]

It starts with one folder, id "made-up-record", the record's. Every request is one line in the log (the method, the
path, the answer), so a test can read exactly what was asked. What it does not do: accounts, sharing, paging past
1000, the listing that lags the file (it is always up to date, which Drive is not).
"""
import hashlib, json, re, sys, threading, urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

FOLDER = "application/vnd.google-apps.folder"
ROOT = "made-up-record"
lock = threading.Lock()
files = {ROOT: {"id": ROOT, "name": "A made-up record", "mimeType": FOLDER, "parents": [], "trashed": False, "bytes": None, "n": 0}}
changes = []          # (number, file id, removed)
count = [0]
log = open(sys.argv[2], "a", buffering=1) if len(sys.argv) > 2 else None


def new_id():
    count[0] += 1
    return "made-up-%06d" % count[0]


def changed(fid, removed=False):
    changes.append((len(changes) + 1, fid, removed))


def meta(f):
    m = {"id": f["id"], "name": f["name"], "mimeType": f["mimeType"], "parents": f["parents"], "trashed": f["trashed"]}
    if f["bytes"] is not None:
        m["md5Checksum"] = hashlib.md5(f["bytes"]).hexdigest()
        m["size"] = str(len(f["bytes"]))
    return m


class Drive(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *a):
        pass

    def answer(self, code, body=b"", kind="application/json"):
        if isinstance(body, (dict, list)):
            body = json.dumps(body).encode()
        self.send_response(code)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)
        if log:
            log.write("%s %s -> %d (%d bytes)\n" % (self.said, self.path[:200], code, len(body)))

    def handle_one(self):
        method = self.headers.get("X-HTTP-Method-Override") or self.command
        self.said = method
        n = int(self.headers.get("Content-Length") or 0)
        body = self.rfile.read(n) if n else b""
        if not (self.headers.get("Authorization") or "").startswith("Bearer "):
            return self.answer(401, {"error": "no token"})
        u = urllib.parse.urlsplit(self.path)
        q = urllib.parse.parse_qs(u.query)
        path = u.path
        with lock:
            if path == "/drive/v3/changes/startPageToken":
                return self.answer(200, {"startPageToken": str(len(changes) + 1)})
            if path == "/drive/v3/changes":
                since = int(q["pageToken"][0])
                out = []
                for num, fid, removed in changes:
                    if num < since:
                        continue
                    f = files.get(fid)
                    out.append({"fileId": fid, "removed": removed or f is None, **({"file": meta(f)} if f and not removed else {})})
                return self.answer(200, {"changes": out, "newStartPageToken": str(len(changes) + 1)})
            if path == "/drive/v3/files" and method == "GET":
                m = re.match(r"'([^']+)' in parents and trashed=false$", q.get("q", [""])[0])
                if not m:
                    return self.answer(200, {"files": []})
                kids = sorted((f for f in files.values() if m.group(1) in f["parents"] and not f["trashed"]), key=lambda f: f["n"])
                return self.answer(200, {"files": [meta(f) for f in kids]})
            if path == "/drive/v3/files" and method == "POST":
                want = json.loads(body)
                f = {"id": new_id(), "name": want["name"], "mimeType": want.get("mimeType", "application/octet-stream"),
                     "parents": want.get("parents", []), "trashed": False, "bytes": None, "n": count[0]}
                files[f["id"]] = f
                changed(f["id"])
                return self.answer(200, {"id": f["id"]})
            if path == "/upload/drive/v3/files" and method == "POST":
                boundary = re.search(r"boundary=(.+)$", self.headers.get("Content-Type", "")).group(1).encode()
                parts = body.split(b"--" + boundary)
                want = json.loads(parts[1].split(b"\r\n\r\n", 1)[1].rsplit(b"\r\n", 1)[0])
                data = parts[2].split(b"\r\n\r\n", 1)[1]
                data = data[:-2] if data.endswith(b"\r\n") else data
                f = {"id": new_id(), "name": want["name"], "mimeType": "application/octet-stream", "parents": want.get("parents", []),
                     "trashed": False, "bytes": data, "n": count[0]}
                files[f["id"]] = f
                changed(f["id"])
                return self.answer(200, {"id": f["id"], "md5Checksum": hashlib.md5(data).hexdigest()})
            m = re.match(r"/upload/drive/v3/files/([^/]+)$", path)
            if m and method == "PATCH":
                f = files.get(urllib.parse.unquote(m.group(1)))
                if f is None:
                    return self.answer(404, {"error": "no such file"})
                f["bytes"] = body
                changed(f["id"])
                return self.answer(200, {"id": f["id"], "md5Checksum": hashlib.md5(body).hexdigest()})
            m = re.match(r"/drive/v3/files/([^/]+)$", path)
            if m:
                f = files.get(urllib.parse.unquote(m.group(1)))
                if f is None:
                    return self.answer(404, {"error": "no such file"})
                if method == "GET" and q.get("alt") == ["media"]:
                    return self.answer(200, f["bytes"] or b"", "application/octet-stream")
                if method == "GET":
                    return self.answer(200, meta(f))
                if method == "PATCH":
                    want = json.loads(body or b"{}")
                    if want.get("trashed"):
                        f["trashed"] = True
                    for p in q.get("removeParents", []):
                        f["parents"] = [x for x in f["parents"] if x != p]
                    for p in q.get("addParents", []):
                        f["parents"].append(p)
                    changed(f["id"], removed=f["trashed"])
                    return self.answer(200, meta(f))
                if method == "DELETE":
                    del files[f["id"]]
                    changed(f["id"], removed=True)
                    return self.answer(204)
            if path == "/standin/tree":      # for the test itself: every file by its path, with its length
                def where(f):
                    names = [f["name"]]
                    while f["parents"] and f["parents"][0] in files and f["parents"][0] != ROOT:
                        f = files[f["parents"][0]]
                        names.append(f["name"])
                    return "/".join(reversed(names))
                return self.answer(200, {where(f): len(f["bytes"]) for f in files.values() if f["bytes"] is not None and not f["trashed"]})
        self.answer(404, {"error": "the stand-in does not know %s %s" % (method, path)})

    do_GET = do_POST = do_DELETE = do_PATCH = handle_one


if __name__ == "__main__":
    ThreadingHTTPServer(("127.0.0.1", int(sys.argv[1])), Drive).serve_forever()
