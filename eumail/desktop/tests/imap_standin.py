#!/usr/bin/env python3
"""A stand-in IMAP server on 127.0.0.1 (TEST ONLY) for ui_test.py: just enough IMAP4rev1 + UIDPLUS for
Thunderbird to keep Drafts and Sent on a server, so the composer's saves, its send and what it takes out
of Drafts can be watched from both ends. Any name and password are let in; nothing is kept on disk;
nothing leaves the machine. What changes a folder is noted in `log` as (seconds, name, mailbox): SELECT,
APPEND, DELETED (a mail marked \\Deleted), EXPUNGED, and ERROR for a line it could not answer.

A mail server's folder differs from a local one in the way that matters here: a copy put into it
(APPEND) is not in Thunderbird's list of that folder until Thunderbird looks at the folder again.
"""
import re, socketserver, threading, time

LOCK = threading.RLock()
T0 = time.time()


class Box:
    def __init__(self, validity):
        self.validity, self.next, self.msgs = validity, 1, []   # msgs: [uid, set(flags), bytes]


class Store:
    def __init__(self):
        self.boxes = {}
        self.log = []
        self.appended = []   # (mailbox, the mail's number there, the flags it was uploaded with), in order
        self.marked = set()  # (mailbox, number) of every mail the program then told the server was read
        self.fetched = []    # (mailbox, what was asked of its mails), for each FETCH
        self.slow = {}   # mailbox → seconds an APPEND to it waits first (a slow server, for the tests that race it)
        self.special = {}   # mailbox → what the server says it is for ("\\Junk", "\\All", …); any: SPECIAL-USE is offered
        self.noselect = set()   # mailboxes that only hold others ("[Gmail]")
        for n in ("INBOX", "Drafts", "Sent", "Trash"):
            self.box(n)

    def box(self, name, make=True):
        key = "INBOX" if name.upper() == "INBOX" else name
        if key not in self.boxes and make:
            self.boxes[key] = Box(1000 + len(self.boxes))
        return self.boxes.get(key)

    def note(self, name, where=""):
        self.log.append((round(time.time() - T0, 3), name, where))

    def subjects(self, name, deleted=False):
        """The subjects in a folder now ([deleted]: those marked \\Deleted too)."""
        with LOCK:
            out = []
            for uid, flags, data in self.box(name).msgs:
                if "\\Deleted" in flags and not deleted:
                    continue
                m = re.search(rb"^Subject: (.*)$", data, re.M | re.I)
                out.append(m.group(1).decode("utf-8", "replace").strip() if m else "")
            return out


def words(text):
    """An IMAP line's words: atoms, "quoted strings", (lists kept whole)."""
    out, i = [], 0
    while i < len(text):
        c = text[i]
        if c == " ":
            i += 1
        elif c == '"':
            j = i + 1; s = ""
            while j < len(text) and text[j] != '"':
                if text[j] == "\\": j += 1
                s += text[j]; j += 1
            out.append(s); i = j + 1
        elif c == "(":
            depth, j = 0, i
            while j < len(text):
                depth += text[j] == "("; depth -= text[j] == ")"
                if depth == 0: break
                j += 1
            out.append(text[i:j + 1]); i = j + 1
        else:
            j = i
            while j < len(text) and text[j] != " ":
                # BODY.PEEK[HEADER.FIELDS (A B)] is one word
                if text[j] == "[": j = text.index("]", j)
                j += 1
            out.append(text[i:j]); i = j
    return out


class Imap(socketserver.StreamRequestHandler):
    store = None

    def say(self, line):
        self.wfile.write(line.encode("utf-8") + b"\r\n")

    def numbers(self, spec, uid):
        """The messages (as positions in this connection's view) a set like 1:3,7,9:* names."""
        top = (self.view[-1] if uid else len(self.view)) if self.view else 0
        picked = []
        for part in spec.split(","):
            a, _, b = part.partition(":")
            lo = top if a == "*" else int(a)
            hi = lo if not b else (top if b == "*" else int(b))
            if lo > hi: lo, hi = hi, lo
            for n, u in enumerate(self.view, 1):
                if lo <= (u if uid else n) <= hi and n not in picked: picked.append(n)
        return sorted(picked)

    def sync(self):
        """What changed in the open folder since this connection last heard (another connection's work)."""
        if not self.sel: return
        now = [m[0] for m in self.sel.msgs]
        for n in range(len(self.view), 0, -1):
            if self.view[n - 1] not in now:
                del self.view[n - 1]; self.say(f"* {n} EXPUNGE")
        if len(now) != len(self.view):
            self.view = list(now); self.say(f"* {len(now)} EXISTS")

    def fetch(self, n, items, uid):
        m = next(x for x in self.sel.msgs if x[0] == self.view[n - 1])
        head, _, body = m[2].partition(b"\r\n\r\n")
        parts, lits = [], []
        want = [w for w in words(items.strip("()"))]
        if uid and "UID" not in [w.upper() for w in want]: want.insert(0, "UID")
        out = b"* %d FETCH (" % n
        first = True
        for w in want:
            W = w.upper()
            if not first: out += b" "
            first = False
            if W == "UID": out += b"UID %d" % m[0]
            elif W == "FLAGS": out += ("FLAGS (" + " ".join(sorted(m[1])) + ")").encode()
            elif W == "RFC822.SIZE": out += b"RFC822.SIZE %d" % len(m[2])
            elif W == "INTERNALDATE": out += b'INTERNALDATE "14-Dec-2026 10:00:00 +0000"'
            elif W.startswith("BODY") or W.startswith("RFC822"):
                sec = re.search(r"\[(.*)\](?:<(\d+)(?:\.(\d+))?>)?", w)
                what = (sec.group(1) if sec else "").upper()
                data = head + b"\r\n\r\n" if what.startswith("HEADER") else body if what == "TEXT" else m[2]
                name = "BODY[" + (sec.group(1) if sec else "") + "]"
                if sec and sec.group(2) is not None:
                    o = int(sec.group(2)); data = data[o:o + int(sec.group(3) or len(data))]; name += f"<{o}>"
                if "PEEK" not in W and not what.startswith("HEADER"): m[1].add("\\Seen")
                out += name.encode() + b" {%d}\r\n" % len(data) + data
            else: out += w.encode() + b" NIL"
        self.wfile.write(out + b")\r\n")

    def handle(self):
        try:
            self.serve()
        except (BrokenPipeError, ConnectionResetError):
            pass   # Thunderbird closes a line it is done with without waiting for the answer

    def serve(self):
        S = self.store
        self.sel, self.view = None, []
        self.say("* OK [CAPABILITY IMAP4rev1 UIDPLUS] stand-in ready")
        while True:
            raw = self.rfile.readline()
            if not raw: return
            line = raw.decode("utf-8", "replace").rstrip("\r\n")
            tag, _, rest = line.partition(" ")
            cmd, _, args = rest.partition(" ")
            cmd = cmd.upper()
            uid = cmd == "UID"
            if uid:
                cmd, _, args = args.partition(" "); cmd = cmd.upper()
            a = words(args)
            if cmd == "APPEND" and a and S.slow.get(a[0]): time.sleep(S.slow[a[0]])
            with LOCK:
                try:
                    caps = "IMAP4rev1 UIDPLUS" + (" SPECIAL-USE" if S.special else "")
                    if cmd == "CAPABILITY":
                        self.say(f"* CAPABILITY {caps} AUTH=PLAIN"); self.say(f"{tag} OK done")
                    elif cmd == "LOGIN":
                        self.say(f"{tag} OK [CAPABILITY {caps}] in")
                    elif cmd == "AUTHENTICATE":
                        if len(a) < 2: self.say("+ "); self.wfile.flush(); self.rfile.readline()
                        self.say(f"{tag} OK [CAPABILITY {caps}] in")
                    elif cmd in ("LIST", "LSUB"):
                        only = bool(a) and a[0].startswith("(")          # LIST (SPECIAL-USE) "" "*": those alone
                        if only: a = a[1:]
                        pat = a[1] if len(a) > 1 else "*"
                        if pat == "": self.say(f'* {cmd} (\\Noselect) "/" ""')
                        else:
                            rx = re.compile("^" + re.escape(pat).replace(r"\*", ".*").replace("%", "[^/]*") + "$", re.I)
                            for n in S.boxes:
                                if not rx.match(n) or (only and n not in S.special): continue
                                kind = "\\Noselect \\HasChildren" if n in S.noselect else "\\HasNoChildren"
                                self.say(f'* {cmd} ({kind}{" " + S.special[n] if n in S.special else ""}) "/" "{n}"')
                        self.say(f"{tag} OK done")
                    elif cmd in ("CREATE", "SUBSCRIBE", "UNSUBSCRIBE"):
                        S.box(a[0]); self.say(f"{tag} OK done")
                    elif cmd in ("SELECT", "EXAMINE"):
                        self.sel = S.box(a[0]); self.selname = a[0]; self.view = [m[0] for m in self.sel.msgs]
                        S.note("SELECT", a[0])
                        self.say("* FLAGS (\\Answered \\Flagged \\Deleted \\Seen \\Draft)")
                        self.say(f"* {len(self.view)} EXISTS"); self.say("* 0 RECENT")
                        self.say(f"* OK [UIDVALIDITY {self.sel.validity}] ok"); self.say(f"* OK [UIDNEXT {self.sel.next}] ok")
                        self.say("* OK [PERMANENTFLAGS (\\Answered \\Flagged \\Deleted \\Seen \\Draft \\*)] ok")
                        self.say(f"{tag} OK [READ-WRITE] done")
                    elif cmd == "STATUS":
                        b = S.box(a[0])
                        unseen = sum(1 for m in b.msgs if "\\Seen" not in m[1])
                        self.say(f'* STATUS "{a[0]}" (MESSAGES {len(b.msgs)} RECENT 0 UIDNEXT {b.next} UIDVALIDITY {b.validity} UNSEEN {unseen})')
                        self.say(f"{tag} OK done")
                    elif cmd in ("NOOP", "CHECK"):
                        self.sync(); self.say(f"{tag} OK done")
                    elif cmd == "FETCH":
                        if uid: self.sync()
                        S.fetched.append((self.selname, a[1]))
                        for n in self.numbers(a[0], uid): self.fetch(n, a[1], uid)
                        self.say(f"{tag} OK done")
                    elif cmd == "STORE":
                        flags = set(a[2].strip("()").split())
                        for n in self.numbers(a[0], uid):
                            m = next(x for x in self.sel.msgs if x[0] == self.view[n - 1])
                            if a[1].startswith("+"): m[1] |= flags
                            elif a[1].startswith("-"): m[1] -= flags
                            else: m[1].clear(); m[1] |= flags
                            if "\\Deleted" in flags and a[1].startswith("+"): S.note("DELETED", self.selname)
                            if "\\Seen" in flags and not a[1].startswith("-"): S.marked.add((self.selname, m[0]))
                            self.say("* %d FETCH (UID %d FLAGS (%s))" % (n, m[0], " ".join(sorted(m[1]))))
                        self.say(f"{tag} OK done")
                    elif cmd in ("EXPUNGE", "CLOSE"):
                        only = [self.view[n - 1] for n in self.numbers(a[0], True)] if uid and a else None
                        if self.sel:
                            gone = [m[0] for m in self.sel.msgs if "\\Deleted" in m[1] and (only is None or m[0] in only)]
                            self.sel.msgs[:] = [m for m in self.sel.msgs if m[0] not in gone]
                            if gone: S.note("EXPUNGED", self.selname)
                            if cmd == "CLOSE": self.sel, self.view = None, []
                            else: self.sync()
                        self.say(f"{tag} OK done")
                    elif cmd == "APPEND":
                        size = int(re.search(r"\{(\d+)\+?\}$", args).group(1))
                        if not args.endswith("+}"): self.say("+ go on"); self.wfile.flush()
                        data = self.rfile.read(size); self.rfile.readline()
                        b = S.box(a[0])
                        flags = set(a[1].strip("()").split()) if len(a) > 1 and a[1].startswith("(") else set()
                        b.msgs.append([b.next, flags, data]); b.next += 1
                        S.appended.append((a[0], b.next - 1, sorted(flags)))
                        S.note("APPEND", a[0])
                        self.sync()
                        self.say(f"{tag} OK [APPENDUID {b.validity} {b.next - 1}] done")
                    elif cmd in ("COPY", "MOVE"):
                        b = S.box(a[1])
                        for n in self.numbers(a[0], uid):
                            m = next(x for x in self.sel.msgs if x[0] == self.view[n - 1])
                            b.msgs.append([b.next, set(m[1]), m[2]]); b.next += 1
                            if cmd == "MOVE": self.sel.msgs.remove(m)
                        self.sync(); self.say(f"{tag} OK done")
                    elif cmd == "SEARCH":
                        want = re.search(r'HEADER MESSAGE-ID "?([^" ]+)"?', args, re.I)
                        # words, as the phone asks for them: TEXT "w", or SUBJECT/FROM/TO/CC/BCC "w" ORed (the whole mail is looked in)
                        said = [w.lower() for w in re.findall(r'(?:TEXT|BODY|SUBJECT|FROM|TO|CC|BCC) "((?:[^"\\]|\\.)*)"', args, re.I)]
                        hits = [m[0] for m in self.sel.msgs if (not want or want.group(1).encode() in m[2])
                                and (not said or any(w.encode() in m[2].lower() for w in said))]
                        self.say("* SEARCH " + " ".join(str(u if uid else self.view.index(u) + 1) for u in hits)); self.say(f"{tag} OK done")
                    elif cmd == "LOGOUT":
                        self.say("* BYE"); self.say(f"{tag} OK done"); return
                    else:
                        self.say(f"{tag} OK done")
                except (BrokenPipeError, ConnectionResetError):
                    raise
                except Exception as e:   # a test server says what it could not do and goes on
                    S.note("ERROR", f"{line[:120]}: {e!r}")
                    self.say(f"{tag} BAD {type(e).__name__}")
            self.wfile.flush()


def start():
    """→ (server, store): a stand-in IMAP server on a free port of 127.0.0.1, serving in threads."""
    store = Store()
    handler = type("ImapHere", (Imap,), {"store": store})
    srv = socketserver.ThreadingTCPServer(("127.0.0.1", 0), handler); srv.daemon_threads = True
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    return srv, store
