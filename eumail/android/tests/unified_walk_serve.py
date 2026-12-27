#!/usr/bin/env python3
"""Stand-in mail servers on 127.0.0.1 for the phone walk of "every account's folders together" (TEST ONLY).
Two made-up accounts, each with its own IMAP and SMTP stand-in. Nothing leaves the machine; any password is let in.

    unified_walk_serve.py <eumail/desktop/tests> <state file> <imapA> <smtpA> <imapB> <smtpB>

Writes what the servers hold and were sent, twice a second, to the state file (JSON).
"""
import base64, json, os, socketserver, sys, threading, time
sys.path.insert(0, sys.argv[1])
import imap_standin

STATE = sys.argv[2]
PORTS = list(map(int, sys.argv[3:7]))


def mail(sender, to, subject, text, date="Tue, 01 Dec 2026 10:00:00 +0000", n=[0]):
    n[0] += 1
    return (f"From: {sender}\r\nTo: {to}\r\nSubject: {subject}\r\nDate: {date}\r\n"
            f"Message-ID: <walk-{n[0]}@standin.invalid>\r\nMIME-Version: 1.0\r\n"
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


def smtp(port, got):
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
                    w("250 queued")
                elif cmd == "QUIT": w("221 bye"); return
                else: w("250 ok")
    socketserver.ThreadingTCPServer.allow_reuse_address = True
    srv = socketserver.ThreadingTCPServer(("127.0.0.1", port), Smtp); srv.daemon_threads = True
    threading.Thread(target=srv.serve_forever, daemon=True).start()


H, Q = "Robin Hale <robin@harbour.invalid>", "R. Hale <r.hale@quay.invalid>"
SEEN = ["\\Seen"]
# Harbour's folders carry the ordinary names; Quay's carry names of its own, and only the server says what each is for.
a = imap(PORTS[0], {"Sent": "\\Sent", "Drafts": "\\Drafts", "Archive": "\\Archive", "Spam": "\\Junk", "Trash": "\\Trash"}, [
    ("INBOX", [], mail("Ann Vale <ann@elsewhere.invalid>", H, "Harbour inbox one", "Hello.", "Thu, 03 Dec 2026 09:00:00 +0000")),
    ("INBOX", SEEN + ["\\Flagged"], mail("Ann Vale <ann@elsewhere.invalid>", H, "Harbour star in inbox", "Kept.", "Wed, 02 Dec 2026 09:00:00 +0000")),
    ("Sent", SEEN, mail(H, "Pat Moor <pat@elsewhere.invalid>", "Harbour sent one", "Sent from Harbour.", "Fri, 04 Dec 2026 08:00:00 +0000")),
    ("Sent", SEEN, mail(H, "Pat Moor <pat@elsewhere.invalid>", "Harbour sent two", "Sent from Harbour again.", "Sat, 05 Dec 2026 08:00:00 +0000")),
    ("Drafts", SEEN + ["\\Draft"], mail(H, "Pat Moor <pat@elsewhere.invalid>", "Harbour draft", "Not finished.", "Sun, 06 Dec 2026 08:00:00 +0000")),
    ("Archive", SEEN, mail("Ann Vale <ann@elsewhere.invalid>", H, "Harbour archived", "Old.", "Mon, 02 Nov 2026 08:00:00 +0000")),
    ("Spam", [], mail("Win Big <win@prizes.invalid>", H, "Harbour spam one", "You won.", "Mon, 07 Dec 2026 08:00:00 +0000")),
    ("Spam", [], mail("Win Big <win@prizes.invalid>", H, "Harbour spam two", "You won again.", "Tue, 08 Dec 2026 08:00:00 +0000")),
    ("Trash", SEEN + ["\\Flagged"], mail("Ann Vale <ann@elsewhere.invalid>", H, "Harbour binned star", "Thrown away.", "Wed, 09 Dec 2026 08:00:00 +0000")),
])
b = imap(PORTS[2], {"Outgoing": "\\Sent", "Scribbles": "\\Drafts", "Quarantine": "\\Junk", "Bin": "\\Trash"}, [
    ("INBOX", [], mail("Lee Marsh <lee@elsewhere.invalid>", Q, "Quay inbox one", "Hello.", "Thu, 03 Dec 2026 10:00:00 +0000")),
    ("INBOX", SEEN + ["\\Flagged"], mail("Lee Marsh <lee@elsewhere.invalid>", Q, "Quay star in inbox", "Kept.", "Wed, 02 Dec 2026 10:00:00 +0000")),
    ("Outgoing", SEEN, mail(Q, "Lee Marsh <lee@elsewhere.invalid>", "Quay sent one", "Sent from Quay.", "Fri, 04 Dec 2026 11:00:00 +0000")),
    ("Scribbles", SEEN + ["\\Draft"], mail(Q, "Lee Marsh <lee@elsewhere.invalid>", "Quay draft", "Half written.", "Sun, 06 Dec 2026 11:00:00 +0000")),
    ("Quarantine", [], mail("Win Big <win@prizes.invalid>", Q, "Quay spam one", "You won.", "Mon, 07 Dec 2026 11:00:00 +0000")),
    ("Bin", SEEN, mail("Lee Marsh <lee@elsewhere.invalid>", Q, "Quay binned", "Thrown away.", "Wed, 09 Dec 2026 11:00:00 +0000")),
])
sent_a, sent_b = [], []
smtp(PORTS[1], sent_a); smtp(PORTS[3], sent_b)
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
