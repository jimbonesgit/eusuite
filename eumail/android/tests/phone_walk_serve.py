#!/usr/bin/env python3
"""Stand-in mail servers on 127.0.0.1 for the phone walk of T21 to T24 and T36 (docs/EUMAIL.md §26; TEST ONLY).
Two made-up accounts, each with its own IMAP and SMTP stand-in. Nothing leaves the machine; any password is let in.

    phone_walk_serve.py <eumail/desktop/tests> <state file> <imapA> <smtpA> <imapB> <smtpB>

Harbour holds a conversation whose middle mail is the person's own reply, in Sent, and thirty sent notes. Quay's
server files a sent mail into its Sent folder itself, as Gmail does (the phone is told not to upload a copy).
Writes what the servers hold and were sent, twice a second, to the state file (JSON).
"""
import hashlib, http.server, json, os, socketserver, sys, threading, time
sys.path.insert(0, sys.argv[1])
import imap_standin

STATE = sys.argv[2]
PORTS = list(map(int, sys.argv[3:7]))


def mail(sender, to, subject, text, date, mid, refs=""):
    more = f"In-Reply-To: {refs.split()[-1]}\r\nReferences: {refs}\r\n" if refs else ""
    return (f"From: {sender}\r\nTo: {to}\r\nSubject: {subject}\r\nDate: {date}\r\n"
            f"Message-ID: {mid}\r\n{more}MIME-Version: 1.0\r\n"
            f"Content-Type: text/plain; charset=utf-8\r\n\r\n{text}\r\n").encode()


def imap(port, special, seed):
    store = imap_standin.Store()
    store.boxes.clear()
    store.box("INBOX")
    for name, what in special.items():
        store.box(name); store.special[name] = what
    for box, flags, data in seed:
        b = store.box(box); b.msgs.append([b.next, set(flags), data]); b.next += 1
    handler = type("ImapHere", (imap_standin.Imap,), {"store": store})
    socketserver.ThreadingTCPServer.allow_reuse_address = True
    srv = socketserver.ThreadingTCPServer(("127.0.0.1", port), handler); srv.daemon_threads = True
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    return store


def smtp(port, got, files_into=None):
    class Smtp(socketserver.StreamRequestHandler):
        def handle(self):
            w = lambda line: (self.wfile.write((line + "\r\n").encode()), self.wfile.flush())
            w("220 standin ESMTP"); sender = ""; rcpt = []
            while True:
                line = self.rfile.readline()
                if not line: return
                text = line.decode("utf-8", "replace").strip(); cmd = text.upper()
                if cmd.startswith("EHLO"): self.wfile.write(b"250-standin\r\n250-8BITMIME\r\n250-AUTH PLAIN LOGIN\r\n250 SIZE 10000000\r\n"); self.wfile.flush()
                elif cmd.startswith("AUTH PLAIN"):
                    if len(text.split()) < 3: w("334 "); self.rfile.readline()
                    w("235 ok")
                elif cmd.startswith("AUTH LOGIN"):
                    if len(text.split()) < 3: w("334 VXNlcm5hbWU6"); self.rfile.readline()
                    w("334 UGFzc3dvcmQ6"); self.rfile.readline(); w("235 ok")
                elif cmd.startswith("MAIL FROM"): sender = text[10:].strip(); rcpt = []; w("250 ok")
                elif cmd.startswith("RCPT TO"): rcpt.append(text[8:].strip()); w("250 ok")
                elif cmd == "DATA":
                    w("354 go on"); data = b""
                    while not data.endswith(b"\r\n.\r\n"):
                        chunk = self.rfile.readline()
                        if not chunk: return
                        data += chunk
                    got.append({"mail_from": sender, "rcpt": rcpt, "head": data.split(b"\r\n\r\n")[0].decode("utf-8", "replace")})
                    if files_into:      # as Gmail: the server keeps the sent copy, read
                        store, name = files_into
                        with imap_standin.LOCK:
                            b = store.box(name); b.msgs.append([b.next, {"\\Seen"}, data[:-5]]); b.next += 1
                    w("250 queued")
                elif cmd == "QUIT": w("221 bye"); return
                else: w("250 ok")
    socketserver.ThreadingTCPServer.allow_reuse_address = True
    srv = socketserver.ThreadingTCPServer(("127.0.0.1", port), Smtp); srv.daemon_threads = True
    threading.Thread(target=srv.serve_forever, daemon=True).start()


H, Q = "Robin Hale <robin@harbour.invalid>", "R. Hale <r.hale@quay.invalid>"
ANN = "Ann Vale <ann@elsewhere.invalid>"
SEEN = ["\\Seen"]
C1, C2, C3 = "<boat-1@standin.invalid>", "<boat-2@standin.invalid>", "<boat-3@standin.invalid>"
a = imap(PORTS[0], {"Sent": "\\Sent", "Drafts": "\\Drafts", "Trash": "\\Trash"}, [
    ("INBOX", SEEN, mail(ANN, H, "Boat trip", "Firstwords shall we take the boat on Saturday?", "Tue, 01 Dec 2026 09:00:00 +0000", C1)),
    ("Sent", SEEN, mail(H, ANN, "Re: Boat trip", "Myreplywords yes, the tide is right at ten.", "Wed, 02 Dec 2026 09:00:00 +0000", C2, C1)),
    ("INBOX", [], mail(ANN, H, "Re: Boat trip", "Thirdwords at ten then, I bring the oars.", "Thu, 03 Dec 2026 09:00:00 +0000", C3, f"{C1} {C2}")),
    ("INBOX", SEEN, mail("Pat Moor <pat@elsewhere.invalid>", H, "Harbour inbox one", "Hello.", "Mon, 30 Nov 2026 09:00:00 +0000", "<h-1@standin.invalid>")),
] + [("Sent", SEEN, mail(H, "Pat Moor <pat@elsewhere.invalid>", f"Sent note {i:02d}", f"Note {i}.", f"{i:02d} Nov 2026 08:00:00 +0000", f"<note-{i}@standin.invalid>")) for i in range(1, 31)])
b = imap(PORTS[2], {"Outgoing": "\\Sent", "Scribbles": "\\Drafts", "Bin": "\\Trash"}, [
    ("INBOX", SEEN, mail("Lee Marsh <lee@elsewhere.invalid>", Q, "Quay inbox one", "Hello.", "Thu, 03 Dec 2026 10:00:00 +0000", "<q-1@standin.invalid>")),
    ("Outgoing", SEEN, mail(Q, "Lee Marsh <lee@elsewhere.invalid>", "Quay sent one", "Sent from Quay.", "Fri, 04 Dec 2026 11:00:00 +0000", "<q-2@standin.invalid>")),
])
PARTS = ["Liebe Freunde, hier ist der Plan für den Garten in diesem Herbst, wie wir ihn am Sonntag zusammen besprochen haben.",
         "Wir möchten drei Apfelbäume pflanzen und das alte Beet neben dem Haus erneuern, bevor der Winter kommt und der Boden friert."]
def german(subject, day, mid):
    return mail("Karl Baum <karl@elsewhere.invalid>", H, subject, "\r\n\r\n".join(f"{i + 1}. {PARTS[i % 2]}" for i in range(20)), f"{day} Dec 2026 09:00:00 +0000", mid)
a.box("INBOX").msgs.append([a.box("INBOX").next, {"\\Seen"}, german("Gartenplan", "05", "<garten@standin.invalid>")]); a.box("INBOX").next += 1

# made-up language lists and files, as Mozilla's servers give them (for the build with the stand-in translator)
FILES = {"wasm": os.urandom(400_000), "model": os.urandom(3_000_000), "vocab": os.urandom(200_000)}
def record(key, **more):
    d = FILES[key]
    return dict({"id": key, "attachment": {"location": "made-up/" + key, "size": len(d), "hash": hashlib.sha256(d).hexdigest()}}, **more)
LISTS = {"translations-wasm-v2": [record("wasm", name="bergamot-translator", version="4.0")],
         "translations-models-v2": [record("model", name="model.deen.intgemm.alphas.bin", fileType="model", version="3.0", sourceLanguage="de", targetLanguage="en"),
                                    record("vocab", name="vocab.deen.spm", fileType="vocab", version="3.0", sourceLanguage="de", targetLanguage="en")]}
ASKED = []
class Web(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        part = self.path.strip("/").split("/"); body = b""
        if part[0] == "asked": body = json.dumps(ASKED).encode()
        elif part[0] == "deliver":
            with imap_standin.LOCK:
                b = a.box("INBOX"); b.msgs.append([b.next, set(), german("Bootsfahrt", "06", "<boots@standin.invalid>")]); b.next += 1
        else:
            ASKED.append(self.path)
            if part[0] == "lists" and part[1] in LISTS: body = json.dumps({"data": LISTS[part[1]]}).encode()
            elif part[0] == "files" and part[-1] in FILES: body = FILES[part[-1]]
            else: self.send_error(404); return
        self.send_response(200); self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)
    def log_message(self, *a): pass
threading.Thread(target=http.server.ThreadingHTTPServer(("127.0.0.1", 20180), Web).serve_forever, daemon=True).start()
sent_a, sent_b = [], []
smtp(PORTS[1], sent_a); smtp(PORTS[3], sent_b, (b, "Outgoing"))
print("stand-in servers ready", PORTS, flush=True)


def subject(data):
    import re
    m = re.search(rb"^Subject: (.*)$", data, re.M | re.I)
    return m.group(1).decode("utf-8", "replace").strip() if m else ""


def say(store, sent):
    with imap_standin.LOCK:
        return {"boxes": {n: [{"uid": m[0], "flags": sorted(m[1]), "subject": subject(m[2])} for m in box.msgs] for n, box in store.boxes.items()},
                "appended": [list(x) for x in store.appended], "log": [list(x) for x in store.log[-400:]], "smtp": list(sent)}


while True:
    tmp = STATE + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f: json.dump({"harbour": say(a, sent_a), "quay": say(b, sent_b)}, f)
    os.replace(tmp, STATE)
    time.sleep(0.5)
