#!/usr/bin/env python3
"""TEST ONLY (search_test.py): a made-up mailbox for measuring eumail's search (2026-12-02; docs/EUMAIL.md §12).
Writes mbox files (Inbox, Sent, Newsletters, Projects, Archive) into the folder given, and truth.json beside it:
for each person, the newest mail they are in (From/To/Cc). Several people share a first name.
Everything is invented; all addresses are under example.invalid / *.invalid."""
import json, os, random, sys, email.utils, datetime
R = random.Random(20261202)
OUT = sys.argv[1]
ME = ("Robin Hale", "robin@hale.invalid")
FIRST = ["Sarah", "Sarah", "Sarah", "Sarah", "Tom", "Tom", "Tom", "Alex", "Alex", "Alex", "Maria", "Maria", "Priya", "Jonas",
         "Lena", "Omar", "Grace", "Hugo", "Ines", "Kenji", "Leo", "Mia", "Nadia", "Oscar", "Paula", "Quentin", "Rosa", "Sven",
         "Talia", "Umar", "Vera", "Will", "Xavier", "Yara", "Zoe", "Ben", "Clara", "Dev", "Elif", "Finn", "Gita", "Hana",
         "Ivan", "Julia", "Karl", "Lucia", "Marek", "Nina", "Otto", "Petra"]
LAST = ["Chen", "Miller", "Okafor", "Patel", "Mensah", "Nguyen", "Weber", "Rossi", "Kim", "Silva", "Garcia", "Haddad",
        "Iyer", "Berg", "Novak", "Farouk", "Lee", "Moreau", "Duarte", "Sato", "Fischer", "Lund", "Aziz", "Clarke", "Varga",
        "Dubois", "Ortiz", "Holm", "Levi", "Shah", "Kowal", "Price", "Ferreira", "Ali", "Young", "Adler", "Becker", "Rao",
        "Yilmaz", "Walsh", "Desai", "Mori", "Petrov", "Santos", "Wolf", "Russo", "Nowak", "Ahmed", "Lang", "Horvat"]
DOMS = ["northwind.invalid", "acme.invalid", "uni.invalid", "mail.invalid", "studio.invalid"]
PEOPLE = []
for i, f in enumerate(FIRST):
    l = LAST[i]
    PEOPLE.append((f + " " + l, f"{f.lower()}.{l.lower()}@{DOMS[i % len(DOMS)]}"))
NEWS = [("The Weekly Brief", "brief@news.invalid"), ("City Arts Digest", "digest@arts.invalid"),
        ("Book Club Notes", "club@books.invalid"), ("DevOps Daily", "daily@devops.invalid")]
LIST = ("Garden Group", "garden-group@lists.invalid")
WORDS = ("plan budget meeting draft review schedule notes garden trip dinner report launch design invoice photos "
         "weekend project contract slides venue tickets update feedback timeline proposal kitchen bike rent").split()
SUBJ = ["Quick question about the {w}", "{w} for next week", "Re: the {w}", "Notes from the {w}", "{W} — thoughts?",
        "Can we move the {w}?", "{W} attached", "About the {w} on Friday", "Follow-up: {w}", "Your {w}"]
END = datetime.datetime(2026, 12, 1, 18, 0, tzinfo=datetime.timezone.utc)
def when(days_ago, jitter=True):
    return END - datetime.timedelta(days=days_ago, minutes=R.randint(0, 600) if jitter else 0)
def fmt(p): return email.utils.formataddr(p)
def para(n=3, names=()):
    out = []
    for _ in range(n):
        s = " ".join(R.choice(WORDS) for _ in range(R.randint(8, 16)))
        out.append(s.capitalize() + ".")
    if names: out.insert(R.randint(0, len(out)), f"I talked to {R.choice(names)} about this yesterday.")
    return " ".join(out)
boxes = {k: [] for k in ["Inbox", "Sent", "Newsletters", "Projects", "Archive"]}
truth = {}   # address -> (date, msgid)
seq = [0]
def mid():
    seq[0] += 1; return f"m{seq[0]:05d}@corpus.invalid"
def add(box, frm, to, cc, subj, date, body, refs=(), read=True):
    m = mid()
    h = [f"From - {date.strftime('%a %b %d %H:%M:%S %Y')}", f"X-Mozilla-Status: {'0001' if read else '0000'}",
         "X-Mozilla-Status2: 00000000", f"From: {fmt(frm)}", "To: " + ", ".join(fmt(p) for p in to)]
    if cc: h.append("Cc: " + ", ".join(fmt(p) for p in cc))
    h += [f"Subject: {subj}", f"Date: {email.utils.format_datetime(date)}", f"Message-ID: <{m}>"]
    if refs: h += [f"In-Reply-To: <{refs[-1]}>", "References: " + " ".join(f"<{r}>" for r in refs)]
    h += ["MIME-Version: 1.0", "Content-Type: text/plain; charset=utf-8", ""]
    body = body.replace("\nFrom ", "\n>From ")
    boxes[box].append("\n".join(h) + "\n" + body + "\n\n")
    for p in [frm] + list(to) + list(cc or []):
        if p[1] == ME[1]: continue
        t = truth.get(p[1])
        if not t or date > t[0]: truth[p[1]] = (date, m, box, subj)
    return m
others = [p[0].split()[0] for p in PEOPLE]
# 1. ordinary threads with each person over two years, quoted replies and signatures
for person in PEOPLE:
    n_threads = R.randint(10, 22)
    for _ in range(n_threads):
        start = R.uniform(4, 720)
        w = R.choice(WORDS); subj = R.choice(SUBJ).format(w=w, W=w.capitalize())
        refs, quoted = [], ""
        d = start
        for k in range(R.randint(1, 6)):
            date = when(d)
            first = person[0].split()[0]
            if k % 2 == 0:
                body = f"Hi Robin,\n\n{para(R.randint(1, 3), others if R.random() < .3 else ())}\n\nBest,\n{first}\n" + quoted
                m = add("Inbox" if R.random() < .8 else "Archive", person, [ME], [R.choice(PEOPLE)] if R.random() < .2 else [],
                        ("Re: " if k else "") + subj, date, body, refs, read=d > 3)
                who = person
            else:
                body = f"Hi {first},\n\n{para(R.randint(1, 2))}\n\nRobin\n" + quoted
                m = add("Sent", ME, [person], [], "Re: " + subj, date, body, refs)
                who = ME
            quoted = f"\nOn {email.utils.format_datetime(date)}, {fmt(who)} wrote:\n" + "\n".join("> " + l for l in body.splitlines()[:12])
            refs = refs + [m]
            d = max(0.01, d - R.uniform(0.05, 3))
# 2. a long old group thread that says "Sarah" a lot (quotes upon quotes) — the kind that drowned the newest mail
sarahs = [p for p in PEOPLE if p[0].startswith("Sarah")]
refs, quoted = [], ""
for k in range(14):
    frm = R.choice(sarahs + PEOPLE[4:10])
    body = f"Sarah, Sarah and Sarah — thanks all.\n{para(2, ['Sarah Chen', 'Sarah Miller', 'Sarah Okafor'])}\n\n{frm[0].split()[0]}\n" + quoted
    m = add("Projects", frm, [ME] + sarahs[:2], sarahs[2:], "Re: Offsite planning with the Sarahs" if k else "Offsite planning with the Sarahs", when(400 - k * 2), body, refs)
    quoted = f"\nOn a day, {fmt(frm)} wrote:\n" + "\n".join("> " + l for l in body.splitlines()[:30])
    refs.append(m)
# 3. newsletters naming people (Sarah, Tom, Alex…) in subjects and text, every week for two years
famous = ["Sarah Jessica", "Tom Hanks", "Alex Morgan", "Maria Callas", "Sarah Connor", "Tom Waits", "Alex Turner"]
for wk in range(104):
    for nl in NEWS:
        if R.random() < .3: continue
        star = R.choice(famous)
        subj = R.choice([f"This week: {star} and more", f"{nl[0]} #{wk}", f"Interview with {star}", f"{star.split()[0]}'s picks"])
        body = "\n\n".join(f"{R.choice(famous)} {para(1)}" for _ in range(R.randint(4, 9)))
        add("Newsletters", nl, [ME], [], subj, when(wk * 7 + R.uniform(0, 6)), body)
# 4. a mailing list where many people write; Sarah cc'd or mentioned
for k in range(160):
    frm = R.choice(PEOPLE)
    add("Inbox" if R.random() < .5 else "Archive", frm, [LIST], [R.choice(sarahs)] if R.random() < .15 else [],
        f"[garden] {R.choice(WORDS)} {R.choice(WORDS)}", when(R.uniform(1, 700)), f"{para(2, others)}\n\n-- \n{frm[0]}\nGarden Group list")
# 5. the case Jim met: a short, recent mail from one Sarah, newest of all mails from her
target = PEOPLE[2]   # Sarah Okafor
add("Inbox", target, [ME], [], "Saturday", when(1.2, False), "Hi Robin,\n\nAre we still on for Saturday?\n\nSarah", read=False)
# 6. people whose address was FIRST seen under another name (Jim, 2026-12-17): a current address first seen bare, its
# mails since saying "Surname, Firstname"; the same person's dead address with years of mail; an accent; a name only in To lines
OLD, NOW = ("Wanda Quill", "wanda.quill@oldmail.invalid"), ("Quill, Wanda", "wquill@work.invalid")
add("Archive", ("", NOW[1]), [ME], [], "Automatic reply", when(900), "Out of office.")
for k in range(40): add("Archive", OLD, [ME], [], f"Old days {k}", when(1500 - k), para(1))
for k in range(12): add("Inbox", NOW, [ME], [], f"Work {k}", when(3 + k * 6), para(1))
for k in range(30): add("Inbox", ("Wanda Regular", "wanda.r@club.invalid"), [ME], [], f"Club {k}", when(5 + k * 7), para(1))
add("Archive", ("ztern", "ztern@uni.invalid"), [ME], [], "Hi", when(800), para(1))
add("Inbox", ("Zoë Tern", "ztern@uni.invalid"), [ME], [], "Hello", when(9), para(1))
add("Sent", ME, [("", "bvance@uni.invalid")], [], "First", when(700), para(1))
add("Sent", ME, [("Vance, Beatrix", "bvance@uni.invalid"), ("Anyone Else", "else@uni.invalid")], [], "Second", when(8), para(1))
add("Archive", ("", "blind@uni.invalid"), [ME], [], "Auto", when(600), para(1))
add("Inbox", ("Lindberg, Bo", "blind@uni.invalid"), [ME], [], "Hej", when(6), para(1))
# 7. a booking site: one noreply address, another property's name on every mail, far more mails than any person
for k in range(200): add("Inbox", (f"Hotel Wanda {k} via Bookings" if k % 2 else f"Pension Alder {k}", "noreply@bookings.invalid"), [ME], [], f"Your booking {k}", when(1 + k * 0.5), para(1))
for name, box in boxes.items():
    with open(os.path.join(OUT, name), "w") as f: f.write("".join(box))
json.dump({"people": [{"name": n, "addr": a, "newest": truth[a][1], "date": truth[a][0].isoformat(), "subject": truth[a][3]} for n, a in PEOPLE if a in truth],
           "me": ME, "counts": {k: len(v) for k, v in boxes.items()}}, open(os.path.join(OUT, "..", "truth.json"), "w"), indent=1)
print({k: len(v) for k, v in boxes.items()}, sum(len(v) for v in boxes.values()))
