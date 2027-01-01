#!/usr/bin/env python3
"""Stand-in IMAP servers on 127.0.0.1 for the search (docs/EUMAIL.md §27; TEST ONLY): four made-up accounts with some
eighteen thousand made-up mails, answering as far away and as slowly as real servers do. Nothing leaves the machine, nothing
is kept, any password is let in.

    search_serve.py <first port> <truth file> [round trip in ms, 80] [megabits a second, 8] [port for made-up language files]

harbour  Gmail's ways: everything in "[Gmail]/All Mail", labels as folders, X-GM-RAW, whole words only
quay     an ordinary server with twenty folders
mill     an ordinary server whose inbox took in 900 older mails last (high numbers, old dates)
fen      a small one that looks through texts very slowly
What goes wrong is said, while it runs, by the file <truth file>.mode, words with a space between them:
  loss=0.04        so many of the answers are held up for 1 to 5 seconds (parts lost on the way and sent again)
  one=1            every connection shares the one line of [megabits] (else each has its own)
  slow=quay:20     that server takes so many seconds over every SEARCH
  dead=mill        that one lets connect and never says a word
  most=quay:2      that one lets no more than so many connections in
Writes what a whole answer would be for the questions the tests ask to the truth file (question, account, time, subject; one mail a line), then "ready".
"""
import datetime, os, random, re, socketserver, sys, threading, time

PORT, TRUTH = int(sys.argv[1]), sys.argv[2]
RTT = float(sys.argv[3] if len(sys.argv) > 3 else 80) / 1000
RATE = float(sys.argv[4] if len(sys.argv) > 4 else 8) * 1e6 / 8
NOW = datetime.datetime(2027, 1, 1, 12, 0, tzinfo=datetime.timezone.utc)
MON = "Jan Feb Mar Apr May Jun Jul Aug Sep Oct Nov Dec".split()
R = random.Random(7)
ME = "Robin Hale <robin@{}.invalid>"
ANNA = ["Anna Berg <anna.berg@birch.invalid>", '"Berg, Anna" <anna.berg@birch.invalid>', "anna.berg@birch.invalid"]
OTHERS = [f"{a} {b} <{a}.{b}@post.invalid>".replace(f"<{a}.{b}", f"<{a.lower()}.{b.lower()}") for a in "Ines Tom Wanda Karl Lotte Milo Nora Otto Pia Ruth Sven Tilda".split() for b in "Alder Birk Cole Dale Elm".split()]
TOPICS = "Boat Garden Invoice Lunch Roof Tickets Minutes Parcel Photos Plan Train Keys Concert Rent".split()
WORDS = "the plan for next week is ready and we should look at it together before the others arrive please bring what you have and tell me when it suits you".split()


class Mail:
    __slots__ = ("at", "frm", "to", "subject", "text", "uid", "flags", "mid")

    def __init__(self, days, frm, to, subject, text):
        self.at = NOW - datetime.timedelta(days=days, seconds=R.randrange(80000)); self.frm, self.to, self.subject, self.text = frm, to, subject, text
        self.uid, self.flags, self.mid = 0, {"\\Seen"} if days > 2 else set(), f"<{R.getrandbits(60):x}@stand.invalid>"

    def date(self): return f"{self.at.day:02d}-{MON[self.at.month-1]}-{self.at.year} {self.at:%H:%M:%S} +0000"

    def head(self):
        return (f"From: {self.frm}\r\nTo: {self.to}\r\nSubject: {self.subject}\r\nDate: {self.at.day} {MON[self.at.month-1]} {self.at.year} {self.at:%H:%M:%S} +0000\r\n"
                f"Message-ID: {self.mid}\r\nMIME-Version: 1.0\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Transfer-Encoding: 8bit\r\n\r\n").encode()

    def body(self): return (self.text + "\r\n").encode()
    def copy(self):
        m = Mail.__new__(Mail)
        for k in self.__slots__: setattr(m, k, getattr(self, k))
        return m


def some(n, me, newest, oldest):
    out = []
    for _ in range(n):
        d = R.uniform(newest, oldest)
        out.append(Mail(d, R.choice(OTHERS), me, f"{R.choice(['', '', 'Re: '])}{R.choice(TOPICS)} {R.randrange(400)}", " ".join(R.choice(WORDS) for _ in range(R.randrange(20, 400)))))
    return out


def anna(n, me, newest, oldest, subject=None):
    return [Mail(R.uniform(newest, oldest), R.choice(ANNA), me, subject or f"{R.choice(TOPICS)} {i}", "Dear Robin, " + " ".join(R.choice(WORDS) for _ in range(60))) for i in range(n)]


class Box:
    def __init__(self, mails, special=""):
        self.special, self.mails = special, []
        for m in mails: self.add(m)

    def add(self, m): m.uid = (self.mails[-1].uid if self.mails else 0) + 1; self.mails.append(m)


def by_date(mails): return sorted(mails, key=lambda m: m.at)


def accounts():
    me = ME.format("harbour")
    every = by_date(some(5900, me, 0, 2500) + anna(34, me, 0.1, 1500) + anna(6, me, 1, 20, "Re: The summer house") + [Mail(d, me, ANNA[0], "Re: Boat", "Thank you, Robin") for d in (3, 40, 90)])
    harbour = {"INBOX": Box([m.copy() for m in every[-400:] if m.frm != me]), "[Gmail]/All Mail": Box(every, "\\All"), "[Gmail]/Sent Mail": Box([m.copy() for m in every if m.frm == me], "\\Sent"),
               "[Gmail]/Drafts": Box([], "\\Drafts"), "[Gmail]/Spam": Box(some(300, me, 0, 30), "\\Junk"), "[Gmail]/Trash": Box(some(50, me, 0, 30), "\\Trash")}
    me = ME.format("quay")
    quay = {"INBOX": Box(by_date(some(2900, me, 0, 900) + anna(30, me, 0.2, 700))), "Sent": Box(by_date([Mail(R.uniform(0, 900), me, R.choice(OTHERS), f"Re: {R.choice(TOPICS)}", "Yes, good.") for _ in range(760)] + [Mail(5, me, ANNA[0], "Re: Lunch", "Friday then")]), "\\Sent"),
            "Archive": Box(by_date(some(1500, me, 300, 2000)), "\\Archive"), "Drafts": Box([], "\\Drafts"), "Junk": Box(some(200, me, 0, 30), "\\Junk"), "Trash": Box(some(100, me, 0, 60), "\\Trash")}
    for i in range(14): quay[f"Work {i + 1}"] = Box(by_date(some(120, me, 0, 1200) + (anna(6, me, 0.05, 400) if i >= 11 else [])))
    me = ME.format("mill")
    mill = {"INBOX": Box(by_date(some(4000, me, 0, 1000) + anna(25, me, 0.3, 300)) + by_date(some(830, me, 1500, 3000) + anna(70, me, 1500, 3000))), "Sent": Box(by_date([Mail(R.uniform(0, 900), me, R.choice(OTHERS), "Hello", "Yes.") for _ in range(300)]), "\\Sent"),
            "Drafts": Box([], "\\Drafts"), "Trash": Box([], "\\Trash")}
    me = ME.format("fen")
    fen = {"INBOX": Box(by_date(some(497, me, 0, 400) + anna(3, me, 2, 100))), "Sent": Box([], "\\Sent"), "Drafts": Box([], "\\Drafts"), "Trash": Box([], "\\Trash")}
    # three mails in German: one line above a long quote, a long one, and words no one can tell a language from
    quote = "\r\n".join("> " + " ".join(R.choice(WORDS) for _ in range(12)) + ("\r\n>" if i % 4 == 3 else "") for i in range(40))
    for s, t in (("Kurze Frage", "Passt dir morgen um zehn?\r\n\r\nOn Monday Robin wrote:\r\n\r\n" + quote),
                 ("Gartenplan", "\r\n\r\n".join(f"{i + 1}. Wir treffen uns um zehn am Tor und pflanzen die Apfelbäume, bevor der Boden friert." for i in range(20))), ("Zettel", "zehn 12 ok")):
        fen["INBOX"].add(Mail(0, "Karl Baum <karl@elsewhere.invalid>", me, s, t)); fen["INBOX"].mails[-1].at = NOW
    return {"harbour": (harbour, True, 0.05), "quay": (quay, False, 0.25), "mill": (mill, False, 0.25), "fen": (fen, False, 8.0)}


def tokens(t):
    return re.findall(r'"(?:[^"\\]|\\.)*"|\{L\d+\}|[()]|[^\s()"]+', t)


MODE = {}
LINE, FREE, CH = threading.Lock(), [0.0], random.Random(5)


def mode():
    """Read again when the file has changed."""
    try: t = os.stat(TRUTH + ".mode").st_mtime_ns
    except OSError: return {}
    if MODE.get("t") != t:
        new = dict(w.split("=", 1) for w in open(TRUTH + ".mode").read().split()); MODE.clear(); MODE.update(new, t=t)
    return MODE


def of(key, who):
    """The figure of "who:figure" in the mode [key], if it is this server's."""
    a, _, b = mode().get(key, "").partition(":"); return (b or "1") if a == who else None


class Imap(socketserver.StreamRequestHandler):
    boxes, gmail, slow = None, False, 0.25
    log = []

    def send(self, data):
        if isinstance(data, str): data = data.encode()
        self.wfile.write(data)
        if mode().get("one"):
            with LINE: FREE[0] = max(FREE[0], time.time()) + len(data) / RATE; till = FREE[0]
            self.wfile.flush(); time.sleep(max(0, till - time.time())); return
        self.owed += len(data) / RATE
        if self.owed > 0.02: self.wfile.flush(); time.sleep(self.owed); self.owed = 0

    def line(self):
        """One command, its literals in [lits]."""
        text, lits = "", []
        while True:
            raw = self.rfile.readline()
            if not raw: return None, lits
            part = raw.decode("utf-8", "replace").rstrip("\r\n")
            m = re.search(r"\{(\d+)\+?\}$", part)
            if not m: return text + part, lits
            time.sleep(RTT); self.send("+ go on\r\n"); self.wfile.flush()
            lits.append(self.rfile.read(int(m.group(1))).decode("utf-8", "replace"))
            text += part[:m.start()] + "{L%d}" % (len(lits) - 1)

    def setup(self):
        super().setup(); self.owed = 0; self.since = time.time()

    def picks(self, spec, uid):
        ms = self.box.mails; top = (ms[-1].uid if uid else len(ms)) if ms else 0; want = set()
        for part in spec.split(","):
            a, _, b = part.partition(":"); lo = top if a == "*" else int(a); hi = lo if not b else top if b == "*" else int(b)
            want.update(range(min(lo, hi), max(lo, hi) + 1))
        return [(n, m) for n, m in enumerate(ms, 1) if (m.uid if uid else n) in want]

    def rule(self, t, lits):
        """The next search key of [t] as (test, looks at texts)."""
        k = t.pop(0)
        if k == "(":
            all_ = []
            while t[0] != ")": all_.append(self.rule(t, lits))
            t.pop(0); return (lambda n, m: all(f(n, m) for f, _ in all_)), any(x for _, x in all_)
        K = k.upper()
        def word():
            w = t.pop(0)
            if w.startswith("{L"): return lits[int(w[2:-1])].lower()
            return re.sub(r"\\(.)", r"\1", w[1:-1] if w[0] == '"' else w).lower()
        if K == "NOT": f, x = self.rule(t, lits); return (lambda n, m: not f(n, m)), x
        if K == "OR":
            f, x = self.rule(t, lits); g, y = self.rule(t, lits); return (lambda n, m: f(n, m) or g(n, m)), x or y
        if K == "ALL": return (lambda n, m: True), False
        if K in ("DELETED", "SEEN", "FLAGGED", "ANSWERED"): return (lambda n, m: "\\" + K.capitalize() in m.flags), False
        if K == "UNSEEN": return (lambda n, m: "\\Seen" not in m.flags), False
        if K == "CHARSET": word(); return (lambda n, m: True), False
        if K == "SINCE": word(); return (lambda n, m: True), False
        if K == "HEADER": h = word(); v = word(); return (lambda n, m: v in m.mid.lower()), False
        if K in ("FROM", "TO", "CC", "BCC", "SUBJECT"):
            w = word(); return (lambda n, m: w in {"FROM": m.frm, "TO": m.to, "SUBJECT": m.subject}.get(K, "").lower()), False
        if K in ("TEXT", "BODY"): w = word(); return (lambda n, m: w in m.text.lower() or w in m.frm.lower() or w in m.to.lower() or w in m.subject.lower()), True
        if K == "X-GM-RAW":
            alts = []
            for alt in word().split(" or "):
                m_ = re.match(r"(from|to|cc|bcc):(\S+)$", alt)
                alts.append((m_.group(1), m_.group(2)) if m_ else ("", re.findall(r"[\w@.]+", alt)))
            def raw(n, m):
                for where, w in alts:
                    if where: hit = w in (m.frm if where == "from" else m.to if where == "to" else "").lower()
                    else: have = set(re.findall(r"\w+", f"{m.frm} {m.to} {m.subject} {m.text}".lower())); hit = all(set(re.findall(r"\w+", x)) <= have for x in w)
                    if hit: return True
                return False
            return raw, False
        if K == "UID": s = {m.uid for _, m in self.picks(t.pop(0), True)}; return (lambda n, m: m.uid in s), False
        s = {n for n, _ in self.picks(k, False)}; return (lambda n, m: n in s), False

    def fetch(self, n, m, items):
        out = b"* %d FETCH (UID %d" % (n, m.uid)
        for w in re.findall(r"BODY(?:\.PEEK)?\[[^\]]*\](?:<[\d.]+>)?|[\w.]+", items):
            W = w.upper()
            if W == "UID": continue
            if W == "FLAGS": out += (" FLAGS (" + " ".join(sorted(m.flags)) + ")").encode()
            elif W == "INTERNALDATE": out += f' INTERNALDATE "{m.date()}"'.encode()
            elif W == "RFC822.SIZE": out += b" RFC822.SIZE %d" % (len(m.head()) + len(m.body()))
            elif W == "BODYSTRUCTURE": out += b' BODYSTRUCTURE ("TEXT" "PLAIN" ("CHARSET" "utf-8") NIL NIL "8BIT" %d 1 NIL NIL NIL)' % len(m.body())
            elif W.startswith("BODY"):
                what = re.search(r"\[(.*)\]", w).group(1); up = what.upper()
                data = m.head() if up.startswith("HEADER") else m.body() if up in ("TEXT", "1") else m.head() + m.body()
                cut = re.search(r"<(\d+)\.(\d+)>$", w)
                if cut: data = data[int(cut.group(1)):int(cut.group(1)) + int(cut.group(2))]
                out += f" BODY[{what}]{'<' + cut.group(1) + '>' if cut else ''} {{{len(data)}}}\r\n".encode() + data
        self.send(out + b")\r\n")

    def handle(self):
        here = self.inside
        try: self.serve()
        except (BrokenPipeError, ConnectionResetError, OSError): pass
        finally: here.discard(self)

    def serve(self):
        caps = "IMAP4rev1 UIDPLUS SPECIAL-USE LIST-EXTENDED AUTH=PLAIN SASL-IR NAMESPACE" + (" X-GM-EXT-1" if self.gmail else "")
        self.box = None
        while of("dead", self.who): time.sleep(0.5)
        time.sleep(RTT); self.send(f"* OK [CAPABILITY {caps}] stand-in\r\n"); self.wfile.flush()
        while True:
            line, lits = self.line()
            if line is None: return
            t0 = time.time()
            # a line the phone slept through: everything open when the file was laid answers nothing any more
            while os.path.exists(TRUTH + ".freeze") and os.path.getmtime(TRUTH + ".freeze") > self.since: time.sleep(0.5)
            tag, _, rest = line.partition(" "); cmd, _, a = rest.partition(" "); cmd = cmd.upper(); uid = cmd == "UID"
            if uid: cmd, _, a = a.partition(" "); cmd = cmd.upper()
            time.sleep(RTT)
            if CH.random() < float(mode().get("loss", 0)): time.sleep(CH.uniform(1, 5))
            name = re.match(r'(?:"((?:[^"\\]|\\.)*)"|(\S+))', a); name = (name.group(1) or name.group(2)) if name else ""
            ok = "OK done"
            if cmd == "AUTHENTICATE" and len(a.split()) < 2: self.send("+ \r\n"); self.wfile.flush(); self.rfile.readline()
            if cmd in ("AUTHENTICATE", "LOGIN") and len(self.inside) >= int(of("most", self.who) or 99): ok = "NO [LIMIT] too many connections"
            elif cmd in ("AUTHENTICATE", "LOGIN"): self.inside.add(self); time.sleep(RTT * 2); ok = f"OK [CAPABILITY {caps}] in"   # (the two round trips of TLS)
            elif cmd == "CAPABILITY": self.send(f"* CAPABILITY {caps}\r\n")
            elif cmd == "NAMESPACE": self.send('* NAMESPACE (("" "/")) NIL NIL\r\n')
            elif cmd in ("LIST", "LSUB"):
                if a.rstrip().endswith('""'): self.send('* LIST (\\Noselect) "/" ""\r\n')
                else:
                    for n, b in self.boxes.items(): self.send(f'* {cmd} (\\HasNoChildren{" " + b.special if b.special else ""}) "/" "{n}"\r\n')
            elif cmd in ("SELECT", "EXAMINE"):
                self.box = self.boxes.get(name)
                if not self.box: ok = "NO there is no such folder"
                else: self.send(f"* FLAGS (\\Seen \\Deleted)\r\n* {len(self.box.mails)} EXISTS\r\n* 0 RECENT\r\n* OK [UIDVALIDITY 9] ok\r\n* OK [PERMANENTFLAGS (\\Seen \\Deleted \\*)] ok\r\n"); ok = "OK [READ-WRITE] done"
            elif cmd == "STATUS": self.send(f'* STATUS "{name}" (MESSAGES {len(self.boxes[name].mails)} UIDVALIDITY 9)\r\n')
            elif cmd == "SEARCH":
                t = tokens(a); rules = []
                while t: rules.append(self.rule(t, lits))
                wanted = any(x for _, x in rules)
                hits = [m.uid if uid else n for n, m in enumerate(self.box.mails, 1) if all(f(n, m) for f, _ in rules)]
                time.sleep(max(0, (0.3 if self.gmail and "X-GM-RAW" in a else len(self.box.mails) / 1000 * (self.slow if wanted else 0.02)) - (time.time() - t0 - RTT)))
                time.sleep(float(of("slow", self.who) or 0))
                self.send("* SEARCH " + " ".join(map(str, hits)) + "\r\n")
            elif cmd == "FETCH":
                spec, _, items = a.partition(" ")
                for n, m in self.picks(spec, uid): self.fetch(n, m, items)
            elif cmd == "STORE":
                spec, how, flags = a.split(" ", 2); flags = set(flags.strip("()").split())
                for n, m in self.picks(spec, uid): m.flags = m.flags | flags if how[0] == "+" else m.flags - flags if how[0] == "-" else flags
            elif cmd in ("MOVE", "COPY"):
                spec, _, to = a.partition(" "); to = self.boxes[to.strip('"')]
                for n, m in self.picks(spec, uid):
                    to.add(m.copy())
                    if cmd == "MOVE": self.box.mails.remove(m)
            elif cmd == "EXPUNGE": self.box.mails[:] = [m for m in self.box.mails if "\\Deleted" not in m.flags]
            elif cmd == "LOGOUT": self.send("* BYE\r\n")
            self.send(f"{tag} {ok}\r\n"); self.wfile.flush(); time.sleep(self.owed); self.owed = 0
            self.log.append((round(t0, 2), self.who, line[:200], round(time.time() - t0, 2)))
            if cmd == "LOGOUT": return


ALL = accounts()
LEFT = {"\\Junk", "\\Trash", "\\Drafts"}


def truth(test):
    """(account, its time, subject) of every mail that answers, once each."""
    out = {}
    for who, (boxes, _, _) in ALL.items():
        for b in boxes.values():
            if b.special in LEFT: continue
            for m in b.mails:
                if test(m): out[who + m.mid] = [who, int(m.at.timestamp()), m.subject]
    return sorted(out.values(), key=lambda x: -x[1])


her = "anna.berg@birch.invalid"
_all = ({her: truth(lambda m: her in m.frm or her in m.to), "anna": truth(lambda m: "anna" in f"{m.frm} {m.to} {m.subject} {m.text}".lower()),
           "anna berg": truth(lambda m: her in m.frm or her in m.to), "invoice": truth(lambda m: "invoice" in f"{m.subject} {m.text}".lower())})
with open(TRUTH, "w") as f:
    for q, mails in _all.items():
        for m in mails: f.write("\t".join([q, *map(str, m)]) + "\n")
socketserver.ThreadingTCPServer.allow_reuse_address = True
for i, (who, (boxes, gmail, slow)) in enumerate(ALL.items()):
    srv = socketserver.ThreadingTCPServer(("127.0.0.1", PORT + i), type("Here", (Imap,), {"boxes": boxes, "gmail": gmail, "slow": slow, "who": who, "inside": set()})); srv.daemon_threads = True
    threading.Thread(target=srv.serve_forever, daemon=True).start()
if len(sys.argv) > 5: # (the made-up language files too, for a build with the stand-in translator)
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); import standin_files; standin_files.serve(int(sys.argv[5]))
print("ready", sum(len(b.mails) for bs, _, _ in ALL.values() for b in bs.values()), "mails", flush=True)
while True:
    time.sleep(1)
    with open(TRUTH + ".log", "w") as f: f.write("\n".join(map(str, Imap.log[-4000:])))
