#!/usr/bin/env python3
"""eubrowser → eumeter: the outbox (Jim, 2026-11-13).

The principle: NOTHING is recorded by default — but whatever a browser
keeps about a person anyway, that person can have, in eumeter, as their
own data. Opt-in per kind; off costs nothing.

HOW THE TWO APPS MEET — files only, in eubrowser's own folder:

    ~/.local/share/eubrowser/eumeter/request.json   written by EUMETER: what the person opted into
    ~/.local/share/eubrowser/eumeter/outbox/<yyyy-MM-dd>.csv   written by EUBROWSER: the rows
    ~/.local/share/eubrowser/eumeter/taken.json     written by EUMETER: days it has sealed into its record

eumeter is the only writer of its record and stays without internet;
eubrowser never learns where the record is. No request.json → this script
is never even started (the launcher checks for the file, nothing else).

request.json:
    { "kinds": { "visit": "site" | "page",      history: one row per page visit
                 "download": "site" | "page",   one row per download started
                 "bookmark": "site" | "page",   one row per bookmark made
                 "session": true,               one row per stretch eubrowser was open
                 "blocked": true },             trackers blocked, as Firefox counts them per day
      "since": <epoch ms> }                     never hand over anything older (the moment of opting in,
                                                unless the person chose to include the past)
  "site" = the basic level: only the site's name (example.com).
  "page" = the deeper level: full address and page title as well.
  A kind that is absent or false is not read at all.

A day file is plain CSV, RAW ROWS (one per occurrence — eumeter's views
summarise, never this file), in the shape of the family's phone-use files:

    kind,site,start,end,tzOffsetMin,tzId,value,url,title

    start/end   epoch ms (a visit has start == end; a session has both)
    tz…         the clock it was lived on
    value       blocked: how many, with `site` naming the type; download: empty
    url,title   only at the "page" level, else empty
  A file holds the rows whose START falls on that date by their own clock.
  Files for days eumeter has not taken yet are REWRITTEN whole on every
  run (idempotent); a taken day is deleted here and never written again.

Where the rows come from — Firefox's own stores in eubrowser's profile,
read from a private copy so a running browser is never disturbed:
    places.sqlite        visits, downloads, bookmarks
    protections.sqlite   tracker counts
    eumeter/sessions.log the launcher's own note of when eubrowser ran
Private windows leave nothing in those stores, so they are never here.

    eumeter_outbox.py            export now (safe while eubrowser runs)
    eumeter_outbox.py --bookmarks   print the person's bookmarks (folders and links) as JSON —
                                 asked for by eumeter when they choose to bring bookmarks in
    eumeter_outbox.py --session-start | --session-end    the launcher's notes (each also exports;
                                 --session-start exits 3 when eubrowser is already open)
"""
import csv, datetime, json, os, shutil, sqlite3, sys, tempfile, time
from urllib.parse import urlsplit

HOME = os.path.expanduser("~")
APP = os.environ.get("EUBROWSER_HOME") or os.path.join(HOME, ".local", "share", "eubrowser")
PROFILE = os.path.join(APP, "profile")
SEAM = os.path.join(APP, "eumeter")
REQUEST, TAKEN, OUTBOX, SESSIONS = (os.path.join(SEAM, n) for n in ("request.json", "taken.json", "outbox", "sessions.log"))
HEADER = ["kind", "site", "start", "end", "tzOffsetMin", "tzId", "value", "url", "title"]
# Firefox's own names for what its tracking protection counts (protections.sqlite, events.type).
BLOCKED = {1: "tracker", 2: "cookie", 3: "cryptominer", 4: "fingerprinter", 5: "social", 6: "suspicious-fingerprinter", 7: "bounce-tracker"}
DOWNLOAD = 7   # moz_historyvisits.visit_type of a download


def tz_id():
    try:
        p = os.path.realpath("/etc/localtime"); i = p.find("/zoneinfo/")
        if i >= 0: return p[i + len("/zoneinfo/"):]
    except OSError: pass
    return time.tzname[0]
TZ_ID = tz_id()

def when(ms):
    """(local date, offset in minutes) of an instant, on this computer's clock AS IT WAS THEN (DST-aware)."""
    d = datetime.datetime.fromtimestamp(ms / 1000).astimezone()
    return d.strftime("%Y-%m-%d"), int(d.utcoffset().total_seconds() // 60)

def site_of(url):
    try: host = urlsplit(url).hostname or ""
    except ValueError: host = ""
    return host[4:] if host.startswith("www.") else host

def load(path, default):
    try:
        with open(path, encoding="utf-8") as f: return json.load(f)
    except (OSError, ValueError): return default

def snapshot(name, tmp):
    """A private copy of one of Firefox's databases (with its write-ahead log), or None."""
    src = os.path.join(PROFILE, name)
    if not os.path.isfile(src): return None
    for ext in ("", "-wal"):
        if os.path.isfile(src + ext): shutil.copy2(src + ext, os.path.join(tmp, name + ext))
    try:
        db = sqlite3.connect(os.path.join(tmp, name)); db.execute("select 1 from sqlite_master").fetchall(); return db
    except sqlite3.Error: return None

def rows_for(kinds, since):
    """Every row asked for, as dicts — read fresh from Firefox's stores each time."""
    out = []
    def add(kind, level, start, url="", title="", end=None, site=None, value=""):
        if start < since: return
        page = level == "page"
        out.append({"kind": kind, "site": site if site is not None else site_of(url), "start": int(start), "end": int(end if end is not None else start),
                    "value": value, "url": url if page else "", "title": (title or "") if page else ""})
    with tempfile.TemporaryDirectory(prefix="eubrowser-outbox-") as tmp:
        want_places = [k for k in ("visit", "download", "bookmark") if kinds.get(k) in ("site", "page")]
        db = snapshot("places.sqlite", tmp) if want_places else None
        if db:
            try:
                if "visit" in want_places or "download" in want_places:
                    q = "select v.visit_date/1000, v.visit_type, p.url, p.title from moz_historyvisits v join moz_places p on p.id = v.place_id where v.visit_date/1000 >= ?"
                    for ms, vtype, url, title in db.execute(q, (since,)):
                        kind = "download" if vtype == DOWNLOAD else "visit"
                        if kind in want_places and url.startswith(("http://", "https://")): add(kind, kinds[kind], ms, url, title)
                if "bookmark" in want_places:
                    q = "select b.dateAdded/1000, p.url, b.title from moz_bookmarks b join moz_places p on p.id = b.fk where b.type = 1 and b.dateAdded/1000 >= ?"
                    for ms, url, title in db.execute(q, (since,)):
                        if url.startswith(("http://", "https://")): add("bookmark", kinds["bookmark"], ms, url, title)
            except sqlite3.Error as e: print("eubrowser outbox: history not read:", e, file=sys.stderr)
            db.close()
        if kinds.get("blocked") is True:
            db = snapshot("protections.sqlite", tmp)
            if db:
                try:
                    # Firefox keeps one count per type per day (a local date) — that count is the rawest there is.
                    for typ, count, day in db.execute("select type, count, timestamp from events"):
                        try: ms = datetime.datetime.strptime(str(day)[:10], "%Y-%m-%d").timestamp() * 1000
                        except ValueError: continue
                        add("blocked", "site", ms, end=ms + 86400000 - 1, site=BLOCKED.get(typ, f"type-{typ}"), value=count)
                except sqlite3.Error as e: print("eubrowser outbox: tracker counts not read:", e, file=sys.stderr)
                db.close()
    if kinds.get("session") is True:
        for start, end in sessions():
            add("session", "site", start, end=end, site="")
    return out

def sessions():
    """(start, end) of each stretch eubrowser ran, from the launcher's notes; one still running ends 'now'."""
    spans, open_at = [], None
    try:
        with open(SESSIONS, encoding="utf-8") as f:
            for line in f:
                word, _, ms = line.strip().partition(" ")
                if not ms.isdigit(): continue
                if word == "start":
                    open_at = int(ms)      # a start with no end before it = a crash; that stretch's length is unknown, so it is dropped
                elif word == "end" and open_at is not None:
                    spans.append((open_at, int(ms))); open_at = None
    except OSError: pass
    if open_at is not None: spans.append((open_at, int(time.time() * 1000)))
    return spans

def running():
    """Is eubrowser already open? Firefox holds `lock` → "<host>:+<pid>" in its profile while it runs."""
    try: pid = int(os.readlink(os.path.join(PROFILE, "lock")).rsplit("+", 1)[1])
    except (OSError, IndexError, ValueError): return False
    return os.path.isdir(f"/proc/{pid}")

def note_session(word):
    """Noted ONLY if the person opted into sessions — nothing is recorded by default."""
    req = load(REQUEST, {})
    if not (isinstance(req, dict) and isinstance(req.get("kinds"), dict) and req["kinds"].get("session") is True): return
    os.makedirs(SEAM, exist_ok=True)
    with open(SESSIONS, "a", encoding="utf-8") as f: f.write(f"{word} {int(time.time() * 1000)}\n")


ROOTS = {"toolbar_____": "Bookmarks toolbar", "menu________": "Bookmarks menu",
         "unfiled_____": "Other bookmarks", "mobile______": "Mobile bookmarks"}

def bookmarks():
    """The person's bookmarks as they keep them: every folder (its path from the top) with its links, in
    their own order. Read ON DEMAND — eumeter asks when the person presses "Bring bookmarks in"; that
    press is the consent, so this needs no standing opt-in and leaves nothing behind."""
    folders = []
    with tempfile.TemporaryDirectory(prefix="eubrowser-bookmarks-") as tmp:
        db = snapshot("places.sqlite", tmp)
        if not db: return {"folders": folders}
        try:
            rows = db.execute("select b.id, b.type, b.parent, b.position, b.title, b.guid, p.url "
                              "from moz_bookmarks b left join moz_places p on p.id = b.fk order by b.parent, b.position").fetchall()
        except sqlite3.Error as e:
            print("eubrowser: bookmarks not read:", e, file=sys.stderr); rows = []
        db.close()
    kids = {}
    for r in rows: kids.setdefault(r[2], []).append(r)
    def walk(folder_id, path):
        links = [{"title": (t or "").strip() or site_of(u), "url": u}
                 for _, typ, _, _, t, _, u in kids.get(folder_id, []) if typ == 1 and u and u.startswith(("http://", "https://"))]
        if links: folders.append({"path": path, "links": links})
        for bid, typ, _, _, t, _, _ in kids.get(folder_id, []):
            if typ == 2: walk(bid, path + [(t or "").strip() or "Folder"])
    for bid, typ, _, _, _, guid, _ in rows:
        if typ == 2 and guid in ROOTS: walk(bid, [ROOTS[guid]])
    return {"folders": folders}


def export():
    req = load(REQUEST, None)
    if not isinstance(req, dict): return 0                    # not opted in: nothing is read, nothing written
    kinds = req.get("kinds") if isinstance(req.get("kinds"), dict) else {}
    since = int(req.get("since") or 0)
    taken = set(load(TAKEN, {}).get("days", []))
    by_day = {}
    for r in rows_for(kinds, since):
        day, off = when(r["start"]); r["tzOffsetMin"], r["tzId"] = off, TZ_ID
        if day not in taken: by_day.setdefault(day, []).append(r)
    os.makedirs(OUTBOX, exist_ok=True)
    for name in os.listdir(OUTBOX):                           # taken days go; so do days no longer asked for
        if name.endswith(".csv") and (name[:-4] in taken or name[:-4] not in by_day):
            os.remove(os.path.join(OUTBOX, name))
    for day, rows in by_day.items():
        rows.sort(key=lambda r: (r["start"], r["kind"], r["site"], r["url"]))
        path = os.path.join(OUTBOX, day + ".csv"); tmp = path + ".writing"
        with open(tmp, "w", encoding="utf-8", newline="") as f:
            w = csv.DictWriter(f, HEADER, lineterminator="\n"); w.writeheader(); w.writerows(rows)
        os.replace(tmp, path)                                 # a reader never sees half a file
    return 0

if __name__ == "__main__":
    arg = sys.argv[1] if len(sys.argv) > 1 else ""
    if arg == "--session-start":
        # A second `eubrowser <link>` only hands the link to the window already open and returns at once:
        # that is not a session. Exit 3 tells the launcher so (it then notes no end and exports nothing).
        if running(): sys.exit(3)
        note_session("start")
    elif arg == "--session-end": note_session("end")
    elif arg == "--bookmarks":
        json.dump(bookmarks(), sys.stdout); sys.exit(0)
    elif arg: sys.exit(__doc__)
    sys.exit(export())
