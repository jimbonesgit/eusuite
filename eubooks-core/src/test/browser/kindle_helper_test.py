#!/usr/bin/env python3
"""eubooks' "All books at once" helper, run for real in a headless Chrome against a STAND-IN
notebook page served on 127.0.0.1 (docs/EUBOOKS.md, "All books at once").

Never against Amazon: nothing here, and nothing the browser is allowed to do, reaches any
address but 127.0.0.1 (every other host name is made to fail by --host-resolver-rules, and
Chrome's own background requests are switched off). The stand-in's markup and its notes
requests mirror the real page as open-source readers of it describe it (the same names the
helper keeps in its PAGE table):

  library     .kp-notebook-library-each-book (id = ASIN), h2/p.kp-notebook-searchable;
              .kp-notebook-library-next-page-start (the list's next part), asked as
              GET /notebook?library=list&token=<t>
  a book      GET /notebook?asin=<ASIN>&token=<t>&contentLimitState=<s>
              → #kp-notebook-annotations with .a-row.a-spacing-base rows (#annotationHighlightHeader,
                #kp-annotation-location, .kp-notebook-highlight-<colour> > #highlight, #note),
                .kp-notebook-annotations-next-page-start (the next page's token; empty at the end),
                .kp-notebook-content-limit-state, #kp-notebook-highlights-count,
                #kp-notebook-hidden-annotations-summary (shown when the publisher's limit hides some)

The helper is run as a BOOKMARKLET (the page sets its own address to the bookmarklet, as a
click on the bookmark does), made by the same rule as KindleHelper.bookmarklet. Its download
is caught where the page makes it (URL.createObjectURL) and posted back to the stand-in.

The cases, each in a browser of its own with a throwaway profile:

  base      the real helper, untouched: the list in two parts, pagination to the end (3 pages), notes
            on their highlights, a note alone, colours, page vs location, odd characters, a book with
            no notes, a book the page refuses (500), a book whose highlights the publisher's limit
            hides (Kindle says 40, 2 come), at least a second between requests, the box counting
  many      400 books, the list in 8 parts (the waits shortened in the copy served, nothing else)
  signout   Amazon asks to sign in again after 5 of 12 books: what was read is saved and said; run
            again after signing in, only the other 7 are asked for
  signin    the page is a sign-in page: said, nothing asked, nothing saved
  elsewhere not the notebook page at all: said
  renamed   the list's class names changed: found by the helper's second names, read, and said
  unknown   a page built another way: "not what the helper expects" and what it saw, to copy,
            holding no title, author or word of any book
  strange   the list is right but the books' answers are built another way: it stops after three,
            saves nothing, and shows what it saw (no words of any book in it)
  busy      Amazon answers 503 twice: waited, asked again, everything read

    scripts/eu-run kindlehelper -- python3 eubooks-core/src/test/browser/kindle_helper_test.py [--out FILE] [--only CASE]

--out writes the file the helper saved in the base case (the fixture all-books-helper.html is made this way).
"""
import argparse, json, os, re, shutil, subprocess, sys, tempfile, threading, time, urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

HERE = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(HERE, "..", "..", "main", "resources", "com", "eumeter", "eubooks", "core", "kindle-helper.js")

def esc(s):
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace('"', "&quot;")

# ── the made-up library ─────────────────────────────────────────────────────
# (title, author, entries); an entry: (colour or None for a note alone, "Location"/"Page", where, words, note)
LONG = [("yellow", "Location", 100 + i * 7, "Sentence number %d of the long book, long enough to be a highlight." % i,
         "a note on %d" % i if i % 5 == 0 else "") for i in range(25)]
BOOKS = [
    ("B000PRIDE1", "Pride and Prejudice", "Jane Austen", [
        ("yellow", "Location", 7, "It is a truth universally acknowledged, that a single man in possession of a good fortune, must be in want of a wife.", ""),
        ("blue", "Location", 1021, "I could easily forgive his pride, if he had not mortified mine.", "Elizabeth, chapter 5"),
        (None, "Location", 1500, "A note alone, on no highlight.", ""),
    ]),
    ("B000LONG02", "The Long Book", "Ann Writer", LONG),
    ("B000EMPTY3", "A Book Never Highlighted", "No One", []),
    ("B000ODD004", "Odd <Characters> & \"Quotes\"", "Ætna Ørsted", [
        ("pink", "Page", "xii", "Roman page, with <angle> & ampersand, “curly” quotes and an emoji 📚.", "日本語のメモ"),
        ("orange", "Page", "42", "Page forty-two; location given too.", ""),
    ]),
    ("B000BROKEN", "The Book The Page Refuses", "Some Body", [("yellow", "Location", 5, "never seen", "")]),
    ("B000LIMIT6", "The Much Highlighted Book", "Ann Writer", [
        ("yellow", "Location", 11, "The first of forty highlights, and one of the two the publisher lets out.", ""),
        ("yellow", "Location", 23, "The second of forty highlights, the last the publisher lets out.", ""),
    ]),
]
BASE = BOOKS
SAID = {"B000LIMIT6": 40}          # what Kindle's page says the book has, where that is more than it gives
PAGE_SIZE = 10
LIST_PART = {"base": 3, "many": 50}

def made(n, each=2):
    return [("B%09d" % i, "Made-up Book Number %d" % i, "Writer %d" % (i % 17),
             [("yellow", "Location", 10 + j * 9, "Book %d, highlight %d: enough words to be a highlight of a book." % (i, j), "") for j in range(each)])
            for i in range(1, n + 1)]
LIBRARIES = {"base": BASE, "many": made(400), "signout": made(12), "renamed": made(4), "strange": made(10), "busy": made(4),
             "signin": [], "elsewhere": [], "unknown": made(3)}

def book_item(case, b):
    asin, t, a, _ = b
    cls = "kpx-shelf-item" if case == "renamed" else "kp-notebook-library-each-book"
    ident = "item-%s" % asin if case == "renamed" else asin
    return ('<div id="%s" class="a-row %s a-color-base-background">'
        '<span class="a-declarative" data-action="get-annotations-for-asin" data-get-annotations-for-asin=\'{"asin":"%s"}\'>'
        '<a class="a-link-normal a-text-normal" href="javascript:void(0);"><div class="a-row"><img class="kp-notebook-cover-image" alt=""></div>'
        '<h2 class="a-size-base a-color-base a-text-center kp-notebook-searchable a-text-bold">%s</h2>'
        '<p class="a-size-base a-color-secondary a-text-center kp-notebook-searchable a-text-normal">By: %s</p></a></span>'
        '<input type="hidden" id="kp-notebook-annotated-date-%s" value="Saturday November 22, 2026"></div>'
        % (ident, cls, asin, esc(t), esc(a), asin))

def list_part(case, start):
    """The books of one part of the list, and the mark for the next part (empty at the end)."""
    books = LIBRARIES[case]; n = LIST_PART.get(case, len(books) or 1)
    nxt = "lib-%d" % (start + n) if start + n < len(books) else ""
    # the real page carries the mark where the list ends; in the renamed case the wrapping is another one too
    wrap = "span" if case == "renamed" else "div"
    return ("".join(book_item(case, b) for b in books[start:start + n]) +
            '<input type="hidden" class="kp-notebook-library-next-page-start" value="%s">' % nxt)

HOOK = """<script>
(function () {
  var made = URL.createObjectURL;
  URL.createObjectURL = function (blob) {
    blob.text().then(function (t) { fetch('/result', { method: 'POST', body: t }).then(again); });
    return made.call(URL, blob);
  };
  var seen = '';
  new MutationObserver(function () {
    var b = document.getElementById('eubooks-kindle-helper');
    var t = b ? b.innerText || b.textContent : '';
    if (t && t !== seen) { seen = t; fetch('/progress', { method: 'POST', body: t }); }
  }).observe(document.body, { subtree: true, childList: true, characterData: true });
  function click() { fetch('/bookmarklet').then(function (r) { return r.text(); }).then(function (b) { location.href = b; }); }
  var runs = 1;
  /* the sign-out case: the person signs in again (the stand-in is told), closes the box and clicks the bookmark once more */
  function again() {
    if (location.search.indexOf('case=signout') < 0 || runs++ > 1) { return; }
    fetch('/signedin', { method: 'POST', body: '' }).then(function () {
      setTimeout(function () { var b = document.getElementById('eubooks-kindle-helper'); if (b) { b.remove(); } click(); }, 300);
    });
  }
  window.addEventListener('load', click);
})();
</script>"""

SIGNIN = ('<!DOCTYPE html><html><head><meta charset="utf-8"><title>Amazon Sign-In</title></head><body><div id="authportal-main-section">'
          '<form name="signIn" method="post" action="/ap/signin"><input type="email" id="ap_email" name="email"><input type="password" id="ap_password" name="password">'
          '<input id="signInSubmit" type="submit"></form></div>%s</body></html>')

def library_html(case, test):
    hook = HOOK if test else ""
    if case == "signin": return SIGNIN % hook
    if case == "elsewhere":
        return '<!DOCTYPE html><html><head><meta charset="utf-8"><title>Your Orders</title></head><body><div id="a-page"><h1>Your Orders</h1></div>%s</body></html>' % hook
    if case == "unknown":
        # a page built another way altogether: none of the names the helper knows
        items = "".join('<li class="nb-item" data-book="%s"><span class="nb-title">%s</span><span class="nb-by">%s</span></li>' % (b[0], esc(b[1]), esc(b[2])) for b in LIBRARIES[case])
        return ('<!DOCTYPE html><html><head><meta charset="utf-8"><title>Kindle: Your Notes and Highlights</title></head><body><div id="nb-root">'
                '<ul id="nb-shelf" class="nb-shelf">%s</ul><div id="nb-notes" class="nb-notes"><p class="nb-quote">%s</p></div></div>%s</body></html>'
                % (items, esc(LIBRARIES[case][0][3][0][3]), hook))
    books = LIBRARIES[case]
    return ("<!DOCTYPE html><html lang=\"en-us\"><head><meta charset=\"utf-8\"><title>Kindle: Your Notes and Highlights</title></head>"
            "<body class=\"a-m-us\"><div id=\"a-page\"><div id=\"kp-notebook-root\" class=\"a-row\">"
            "<div id=\"library\" class=\"a-column a-span4\"><div id=\"kp-notebook-library\" class=\"a-row\">%s</div></div>"
            "<div id=\"annotations\" class=\"a-column a-span8\">%s</div></div></div>%s</body></html>"
            % (list_part(case, 0), annotations_html(books[0], 0), hook))

def row(i, e):
    colour, unit, where, words, note = e
    shown = "{:,}".format(where) if isinstance(where, int) else where
    loc = where if unit == "Location" else 3000 + i
    hl_header = "%s highlight | %s:&nbsp;%s" % ((colour or "yellow").capitalize(), unit, shown)
    note_header = "Note | %s:&nbsp;%s" % (unit, shown)
    hl = '' if colour is None else esc(words)
    nt = esc(words) if colour is None else esc(note)
    return ('<div id="QID:%d" class="a-row a-spacing-base"><div class="a-column a-span10 kp-notebook-row-separator">'
            '<div class="a-row"><input type="hidden" name="" value="%s" id="kp-annotation-location">'
            '<span id="annotationHighlightHeader" class="a-size-small a-color-secondary kp-notebook-selectable kp-notebook-metadata%s">%s</span>'
            '<span id="annotationNoteHeader" class="a-size-small a-color-secondary kp-notebook-selectable kp-notebook-metadata%s">%s</span></div>'
            '<div class="a-row a-spacing-top-medium"><div class="a-column a-span10 a-spacing-small kp-notebook-print-override">'
            '<div id="highlight-QID:%d" class="a-row kp-notebook-highlight kp-notebook-selectable kp-notebook-highlight-%s%s"><span id="highlight" class="a-size-base-plus a-color-base">%s</span></div>'
            '<div id="note-QID:%d" class="a-row a-spacing-top-base kp-notebook-note kp-notebook-selectable%s"><span id="note-label" class="a-size-small a-color-secondary">Note:<span class="a-letter-space"></span></span><span id="note" class="a-size-base-plus a-color-base">%s</span></div>'
            '</div></div></div></div>'
            % (i, "{:,}".format(loc), " aok-hidden" if colour is None else "", hl_header, "" if colour is None else " aok-hidden", note_header,
               i, colour or "yellow", " aok-hidden" if colour is None else "", hl, i, "" if nt else " aok-hidden", nt))

def annotations_html(book, start, strange=False):
    asin, title, author, entries = book
    part = entries[start:start + PAGE_SIZE]
    if strange:
        # the same notes, built another way: none of the names the helper knows
        return '<div id="nb-notes" class="nb-notes">%s</div>' % "".join('<p class="nb-quote">%s</p>' % esc(e[3]) for e in part)
    token = "tok-%s-%d" % (asin, start + PAGE_SIZE) if start + PAGE_SIZE < len(entries) else ""
    hs = SAID.get(asin, sum(1 for e in entries if e[0] is not None))
    ns = sum(1 for e in entries if e[0] is None or e[4])
    meta = ('<div class="a-row a-spacing-top-medium"><h3 class="a-spacing-top-small a-color-base kp-notebook-selectable kp-notebook-metadata">%s</h3>'
            '<p class="a-spacing-none a-spacing-top-micro a-size-base a-color-secondary kp-notebook-selectable kp-notebook-metadata">By: %s</p></div>'
            '<div class="a-row"><span id="kp-notebook-highlights-count" class="a-size-base-plus">%s</span><span> Highlights | </span>'
            '<span id="kp-notebook-notes-count" class="a-size-base-plus">%d</span><span> Notes</span></div>'
            '<div id="kp-notebook-hidden-annotations-summary" class="a-row a-spacing-top-small%s"><span class="a-size-small">%s</span></div>'
            % (esc(title), esc(author), "{:,}".format(hs), ns, "" if asin in SAID else " aok-hidden",
               "Some highlights have been hidden or truncated due to export limits." if asin in SAID else "")) if start == 0 else ""
    return (meta + '<div id="kp-notebook-annotations" class="a-row">%s</div>'
            '<input type="hidden" name="" class="kp-notebook-annotations-next-page-start" value="%s">'
            '<input type="hidden" name="" class="kp-notebook-content-limit-state" value="%s">'
            % ("".join(row(start + i, e) for i, e in enumerate(part)), token, esc("{\"limit\":\"%s\"}" % asin)))

# ── the stand-in server ─────────────────────────────────────────────────────

class State:
    case = "base"
    requests = []      # (time, query) of every book asked for
    lists = []         # the list's parts asked for
    progress = []
    results = []
    bookmarklet = ""
    bad = []
    signed_in = True
    asked_again = False   # the stand-in asked to sign in again, once
    busy_left = 0
    changed = threading.Event()

    @classmethod
    def start(cls, case, bookmarklet):
        cls.case = case; cls.requests = []; cls.lists = []; cls.progress = []; cls.results = []; cls.bad = []
        cls.bookmarklet = bookmarklet; cls.signed_in = True; cls.asked_again = False; cls.busy_left = 2 if case == "busy" else 0

class Handler(BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def send(self, code, body, ctype="text/html; charset=utf-8", headers=()):
        b = body.encode("utf-8")
        self.send_response(code); self.send_header("Content-Type", ctype); self.send_header("Content-Length", str(len(b)))
        for k, v in headers: self.send_header(k, v)
        self.end_headers()
        self.wfile.write(b)
    def do_GET(self):
        u = urllib.parse.urlparse(self.path); q = urllib.parse.parse_qs(u.query, keep_blank_values=True)
        case = State.case
        if u.path == "/bookmarklet": return self.send(200, State.bookmarklet, "text/plain; charset=utf-8")
        if u.path == "/ap/signin": return self.send(200, SIGNIN % "")
        if u.path == "/orders": return self.send(200, library_html("elsewhere", True))
        if u.path != "/notebook": return self.send(404, "no")
        if "asin" not in q and "library" not in q: return self.send(200, library_html(case, "test" in q))
        if "library" in q:
            State.lists.append(q.get("token", [""])[0])
            m = re.match(r"lib-(\d+)$", q.get("token", [""])[0])
            if q["library"][0] != "list" or not m: State.bad.append("the list asked for wrongly: %r" % u.query); return self.send(400, "bad")
            return self.send(200, "<html><body>%s</body></html>" % list_part(case, int(m.group(1))))
        asin = q["asin"][0]; token = q.get("token", [""])[0]; state = q.get("contentLimitState", [""])[0]
        if case == "signout" and not State.asked_again and len(State.requests) >= 5: State.signed_in = False; State.asked_again = True
        if not State.signed_in:
            return self.send(302, "", headers=[("Location", "/ap/signin?openid.return_to=notebook")])
        if State.busy_left > 0 and len(State.requests) >= 1:
            State.busy_left -= 1
            return self.send(503, "busy")
        State.requests.append((time.monotonic(), q))
        book = next((b for b in LIBRARIES[case] if b[0] == asin), None)
        if book is None or asin == "B000BROKEN": return self.send(500, "refused")
        start = 0
        if token:
            m = re.match(r"tok-%s-(\d+)$" % asin, token)
            if not m: State.bad.append("unknown token %r" % token); return self.send(400, "bad token")
            start = int(m.group(1))
            if state != "{\"limit\":\"%s\"}" % asin and start > 0: State.bad.append("limit state not carried: %r" % state)
        self.send(200, annotations_html(book, start, strange=case == "strange"))
    def do_POST(self):
        body = self.rfile.read(int(self.headers.get("Content-Length", "0"))).decode("utf-8")
        if self.path == "/progress": State.progress.append(body)
        elif self.path == "/result": State.results.append(body)
        elif self.path == "/signedin": State.signed_in = True
        State.changed.set()
        self.send(200, "ok", "text/plain")

def bookmarklet(js):
    """The same rule as KindleHelper.bookmarklet: comments out, one line, encodeURIComponent."""
    one = " ".join(l.strip() for l in re.sub(r"/\*[\s\S]*?\*/", " ", js).splitlines() if l.strip())
    return "javascript:" + urllib.parse.quote(one, safe="-_.!~*'()")

def hurried(js):
    """The helper with its waits shortened, for the cases that are about something else than its patience."""
    assert js.count("var WAIT_MS = 1000;") == 1 and js.count("var BUSY_MS = [5000, 15000, 45000];") == 1
    return js.replace("var WAIT_MS = 1000;", "var WAIT_MS = 5;").replace("var BUSY_MS = [5000, 15000, 45000];", "var BUSY_MS = [40, 40, 40];")

FAILS = []
def check(ok, what):
    print(("ok    " if ok else "FAIL  ") + what)
    if not ok: FAILS.append(what)

def said(text): return any(text in p for p in State.progress)

def run(case, js, port, chrome, until, timeout=120, path="/notebook"):
    """One case in a browser of its own; returns when [until] holds (or the time is up)."""
    State.start(case, bookmarklet(js))
    profile = tempfile.mkdtemp(prefix="eubooks-helper-test-")
    proc = subprocess.Popen([chrome, "--headless=new", "--user-data-dir=" + profile, "--no-first-run", "--no-default-browser-check",
        "--disable-gpu", "--disable-extensions", "--disable-background-networking", "--disable-component-update", "--disable-sync",
        "--disable-domain-reliability", "--disable-client-side-phishing-detection", "--metrics-recording-only", "--no-pings",
        "--disable-features=OptimizationHints,MediaRouter,Translate,AutofillServerCommunication,CertificateTransparencyComponentUpdater",
        "--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1", "--proxy-server=http://127.0.0.1:9", "--proxy-bypass-list=127.0.0.1",
        "http://127.0.0.1:%d%s?test=1&case=%s" % (port, path, case)], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    end = time.monotonic() + timeout
    try:
        while not until() and time.monotonic() < end:
            State.changed.clear(); State.changed.wait(0.5)
        time.sleep(0.6)      # the box's last words follow the file
        return until()
    finally:
        proc.terminate()
        try: proc.wait(10)
        except subprocess.TimeoutExpired: proc.kill(); proc.wait()
        shutil.rmtree(profile, ignore_errors=True)

def words_of(case):
    """Every title, author and highlight of a case's books: none may stand in what the helper says it saw."""
    out = []
    for _, t, a, es in LIBRARIES[case]:
        out += [t, a] + [e[3] for e in es]
    return out

def saw():
    """What the helper showed as "what I saw" (the last box that had it)."""
    for p in reversed(State.progress):
        if "what it saw." in p: return p[p.index("eubooks Kindle helper, format"):]
    return ""

def base(js, port, chrome, out_path):
    got = run("base", js, port, chrome, lambda: len(State.results) >= 1)
    check(got, "base: the helper saved one file (caught at the download)")
    if not got: return
    out = State.results[0]
    if out_path:
        with open(out_path, "w", encoding="utf-8") as f: f.write(out)
    check(State.lists == ["lib-3"], "base: the list's second part asked for as the page marks it: %s" % State.lists)
    asked = [q["asin"][0] for _, q in State.requests]
    check(asked == ["B000PRIDE1", "B000LONG02", "B000LONG02", "B000LONG02", "B000EMPTY3", "B000ODD004", "B000BROKEN", "B000LIMIT6"],
          "base: every book asked for, the long one's three pages followed in order: %s" % asked)
    check(not State.bad, "base: tokens and the limit state carried as the page gives them %s" % State.bad)
    gaps = [b[0] - a_[0] for a_, b in zip(State.requests, State.requests[1:])]
    check(gaps and min(gaps) >= 0.95, "base: at least a second between requests (shortest %.2f s)" % (min(gaps) if gaps else -1))
    check(said("reading 2 of 6 books") and said("reading 6 of 6 books"), "base: the box counted the books")
    check(said("saved kindle-notebook-") and said("1 could not be read"), "base: the last word names the file and the book not read")
    check(said("1 book has highlights hidden by the publisher’s limit"), "base: the box says a book's highlights are hidden by the publisher's limit")
    check(said("Save the file again"), "base: the file can be saved again from the box")
    check(not said("what it saw."), "base: nothing strange, so nothing shown to copy")
    check('<meta name="generator" content="eubooks-kindle-notebook 2">' in out, "base: the file says what it is")
    check('data-listed="6" data-books="6"' in out, "base: the file says how many books the page listed")
    sections = re.findall(r'<section class="eubooks-book" data-asin="([^"]+)"', out)
    check(sections == ["B000PRIDE1", "B000LONG02", "B000EMPTY3", "B000ODD004", "B000BROKEN", "B000LIMIT6"], "base: every book in the file, in order: %s" % sections)
    long_ = out.split('data-asin="B000LONG02"')[1].split("</section>")[0]
    check(long_.count('class="eubooks-entry"') == 25, "base: all 25 highlights of the long book (3 pages)")
    check('data-location="268"' in long_ and long_.count('class="eubooks-note"') == 5, "base: the long book's last location and its 5 notes")
    check('data-said-highlights="25"' in long_ and "data-limit" not in long_, "base: Kindle's own count kept; no limit said where all came")
    pride = out.split('data-asin="B000PRIDE1"')[1].split("</section>")[0]
    check('data-kind="highlight" data-colour="blue" data-location="1021"' in pride and "Elizabeth, chapter 5" in pride, "base: a note on its highlight, colour, location 1,021 → 1021")
    check('data-kind="note" data-colour="" data-location="1500"' in pride and "A note alone, on no highlight." in pride, "base: a note alone")
    check('data-colour="yellow" data-location="7"' in pride, "base: yellow at location 7")
    odd = out.split('data-asin="B000ODD004"')[1].split("</section>")[0]
    check("Odd &lt;Characters&gt; &amp; &quot;Quotes&quot;" in odd and "Ætna Ørsted" in odd, "base: odd title and author escaped and kept")
    check('data-page="xii"' in odd and 'data-page="42"' in odd and "emoji 📚" in odd and "日本語のメモ" in odd, "base: page numbers (roman too), emoji, Japanese note")
    check('data-colour="pink"' in odd and 'data-colour="orange"' in odd, "base: pink and orange")
    empty = out.split('data-asin="B000EMPTY3"')[1].split("</section>")[0]
    check("eubooks-entry" not in empty, "base: the book with no notes has none")
    check('data-asin="B000BROKEN" data-failed="the page answered 500"' in out, "base: the refused book is named as not read")
    lim = out.split('data-asin="B000LIMIT6"')[1].split("</section>")[0]
    check('data-said-highlights="40"' in out.split('data-asin="B000LIMIT6"')[1].split(">")[0] and 'data-limit="1"' in out.split('data-asin="B000LIMIT6"')[1].split(">")[0]
          and "Kindle says 40 highlights; 2 came." in lim and lim.count('class="eubooks-entry"') == 2, "base: the limited book says 40, brings 2, and says why")

def many(js, port, chrome):
    got = run("many", hurried(js), port, chrome, lambda: len(State.results) >= 1, timeout=240)
    check(got, "many: 400 books saved in one file")
    if not got: return
    out = State.results[0]
    check(State.lists == ["lib-%d" % n for n in range(50, 400, 50)], "many: the list read to its end, part after part (%d parts asked)" % len(State.lists))
    check(len(State.requests) == 400 and len(set(q["asin"][0] for _, q in State.requests)) == 400, "many: each of the 400 books asked for once (%d)" % len(State.requests))
    check(out.count('<section class="eubooks-book"') == 400 and out.count('class="eubooks-entry"') == 800, "many: 400 books and 800 highlights in the file")
    check(said("reading 400 of 400 books") and (said("minutes left") or said("minute left")), "many: counted to the end, with how long is left")
    check(said("400 books, 800 highlights, 0 notes"), "many: the last word gives the counts")

def signout(js, port, chrome):
    got = run("signout", hurried(js), port, chrome, lambda: len(State.results) >= 2)
    check(got, "signout: two files, one before the sign-in and one after (%d files; the box said: %s)" % (len(State.results), State.progress[-2:]))
    if not got: return
    first, second = State.results[0], State.results[1]
    check(first.count('<section class="eubooks-book"') == 5 and "data-failed" not in first, "signout: the first file holds the 5 books read, none marked failed")
    check(said("Amazon asked you to sign in again after 5 of 12 books"), "signout: said plainly, with how far it came")
    check(second.count('<section class="eubooks-book"') == 7, "signout: the second run reads only the other 7 (%d)" % second.count('<section class="eubooks-book"'))
    a1 = set(re.findall(r'data-asin="([^"]+)"', first)); a2 = set(re.findall(r'data-asin="([^"]+)"', second))
    check(not (a1 & a2) and len(a1 | a2) == 12, "signout: the two files hold every book once")
    check(said("5 were read and saved earlier in this tab"), "signout: the second run says what it leaves out")
    asked = [q["asin"][0] for _, q in State.requests]
    check(len(asked) == 12 and len(set(asked)) == 12, "signout: no book asked for twice (%d requests)" % len(asked))

def plain(js, port, chrome):
    got = run("signin", js, port, chrome, lambda: said("sign-in page"), timeout=30)
    check(got and said("Sign in as you usually do"), "signin: a sign-in page is said to be one")
    check(not State.requests and not State.results and not State.lists, "signin: nothing asked, nothing saved")
    got = run("elsewhere", js, port, chrome, lambda: said("not Kindle’s notebook page"), timeout=30, path="/orders")
    check(got and not State.requests and not State.results, "elsewhere: another page is said not to be the notebook; nothing asked")

def renamed(js, port, chrome):
    got = run("renamed", hurried(js), port, chrome, lambda: len(State.results) >= 1)
    check(got, "renamed: the list found by its second name, and read")
    if not got: return
    out = State.results[0]
    check(out.count('<section class="eubooks-book"') == 4 and out.count('class="eubooks-entry"') == 8, "renamed: all 4 books and 8 highlights")
    check("Made-up Book Number 3" in out and "Writer 3" in out, "renamed: titles and authors still read")
    s = saw()
    check("book by [data-get-annotations-for-asin]" in s, "renamed: it says which other name it used, to copy")
    check(not any(w in s for w in words_of("renamed")), "renamed: what it saw holds no title, author or word of a book")

def unknown(js, port, chrome):
    got = run("unknown", js, port, chrome, lambda: said("not what the helper expects"), timeout=30)
    check(got and said("Copy what I saw"), "unknown: a page built another way is said to be one, with what it saw to copy")
    s = saw()
    check("what happened: no list of books found" in s and "book=0/0/0" in s and "page: 127.0.0.1/notebook" in s, "unknown: counts by each name, and where")
    check("browser: " in s, "unknown: the browser is named")
    check(not any(w in s for w in words_of("unknown")), "unknown: what it saw holds no title, author or word of a book")
    check(not State.requests and not State.results, "unknown: nothing asked, nothing saved")

def strange(js, port, chrome):
    got = run("strange", hurried(js), port, chrome, lambda: said("nothing could be read"), timeout=60)
    check(got, "strange: answers built another way: nothing saved, said plainly")
    check(len(State.requests) == 3, "strange: it stops after three books, not all ten (%d asked)" % len(State.requests))
    check(not State.results, "strange: no file")
    s = saw()
    check("in the last answer, found by each name: " in s and "annotations=0" in s and "classes in the last answer: " in s, "strange: what the answer looked like, by names and counts")
    check(not any(w in s for w in words_of("strange")), "strange: what it saw holds no title, author or word of a book")

def busy(js, port, chrome):
    got = run("busy", hurried(js), port, chrome, lambda: len(State.results) >= 1)
    check(got, "busy: after two 503s the helper goes on")
    if not got: return
    out = State.results[0]
    check(out.count('<section class="eubooks-book"') == 4 and "data-failed" not in out, "busy: every book read, none failed")
    check(said("Amazon says it is busy"), "busy: the wait is said")

def main():
    ap = argparse.ArgumentParser(); ap.add_argument("--out"); ap.add_argument("--only")
    ap.add_argument("--chrome", default=shutil.which("google-chrome") or "google-chrome")
    a = ap.parse_args()
    js = open(SCRIPT, encoding="utf-8").read()
    mark = bookmarklet(js)
    check(len(mark) < 60000, "the bookmark's address is short enough for every browser's bookmarks (%d characters)" % len(mark))
    srv = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    port = srv.server_address[1]
    cases = [("base", lambda: base(js, port, a.chrome, a.out)), ("many", lambda: many(js, port, a.chrome)), ("signout", lambda: signout(js, port, a.chrome)),
             ("plain", lambda: plain(js, port, a.chrome)), ("renamed", lambda: renamed(js, port, a.chrome)), ("unknown", lambda: unknown(js, port, a.chrome)),
             ("strange", lambda: strange(js, port, a.chrome)), ("busy", lambda: busy(js, port, a.chrome))]
    try:
        for name, case in cases:
            if a.only and a.only != name: continue
            case()
    finally:
        srv.shutdown()
    print("%d checks failed" % len(FAILS) if FAILS else "all checks passed")
    return 1 if FAILS else 0

if __name__ == "__main__":
    sys.exit(main())
