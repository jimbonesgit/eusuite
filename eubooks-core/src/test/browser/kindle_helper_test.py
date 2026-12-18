#!/usr/bin/env python3
"""eubooks' "All books at once" helper, run for real in a headless Chrome against a STAND-IN
notebook page served on 127.0.0.1 (docs/EUBOOKS.md, "All books at once").

Never against Amazon: nothing here, and nothing the browser is allowed to do, reaches any
address but 127.0.0.1 (every other host name is made to fail by --host-resolver-rules, and
Chrome's own background requests are switched off). The stand-in's markup and its notes
requests mirror the real page as open-source readers of it describe it (the same names the
helper keeps in its PAGE table):

  library     .kp-notebook-library-each-book (id = ASIN), h2/p.kp-notebook-searchable
  a book      GET /notebook?asin=<ASIN>&token=<t>&contentLimitState=<s>
              → #kp-notebook-annotations with .a-row.a-spacing-base rows (#annotationHighlightHeader,
                #kp-annotation-location, .kp-notebook-highlight-<colour> > #highlight, #note),
                .kp-notebook-annotations-next-page-start (the next page's token; empty at the end),
                .kp-notebook-content-limit-state

The helper is run as a BOOKMARKLET (the page sets its own address to the bookmarklet, as a
click on the bookmark does), made by the same rule as KindleHelper.bookmarklet. Its download
is caught where the page makes it (URL.createObjectURL) and posted back to the stand-in.

Checks: every book read, pagination followed to the end (3 pages), notes on their highlights,
a note alone, colours, page vs location, odd characters escaped and kept, a book with no
notes, a book the page refuses (500) named as not read while the others go on, at least a
second between requests, the progress box counting books, and the one file's contents.

    scripts/eu-run kindlehelper -- python3 eubooks-core/src/test/browser/kindle_helper_test.py [--out FILE]

--out writes the file the helper saved (the fixture all-books-helper.html is made this way).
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
]
PAGE_SIZE = 10

def library_html(test):
    items = "".join(
        '<div id="%s" class="a-row kp-notebook-library-each-book a-color-base-background">'
        '<span class="a-declarative" data-action="get-annotations-for-asin" data-get-annotations-for-asin=\'{"asin":"%s"}\'>'
        '<a class="a-link-normal a-text-normal" href="javascript:void(0);"><div class="a-row"><img class="kp-notebook-cover-image" alt=""></div>'
        '<h2 class="a-size-base a-color-base a-text-center kp-notebook-searchable a-text-bold">%s</h2>'
        '<p class="a-size-base a-color-secondary a-text-center kp-notebook-searchable a-text-normal">By: %s</p></a></span>'
        '<input type="hidden" id="kp-notebook-annotated-date-%s" value="Saturday November 22, 2026"></div>'
        % (asin, asin, esc(t), esc(a), asin) for asin, t, a, _ in BOOKS)
    hook = ""
    if test:
        # the test's own hands: catch the download and the progress, then click the "bookmark"
        hook = """<script>
(function () {
  var made = URL.createObjectURL;
  URL.createObjectURL = function (blob) {
    blob.text().then(function (t) { fetch('/result', { method: 'POST', body: t }); });
    return made.call(URL, blob);
  };
  var seen = '';
  new MutationObserver(function () {
    var b = document.getElementById('eubooks-kindle-helper');
    var t = b ? b.textContent : '';
    if (t && t !== seen) { seen = t; fetch('/progress', { method: 'POST', body: t }); }
  }).observe(document.body, { subtree: true, childList: true, characterData: true });
  window.addEventListener('load', function () {
    fetch('/bookmarklet').then(function (r) { return r.text(); }).then(function (b) { location.href = b; });
  });
})();
</script>"""
    return ("<!DOCTYPE html><html lang=\"en-us\"><head><meta charset=\"utf-8\"><title>Kindle: Your Notes and Highlights</title></head>"
            "<body class=\"a-m-us\"><div id=\"a-page\"><div id=\"kp-notebook-root\" class=\"a-row\">"
            "<div id=\"library\" class=\"a-column a-span4\"><div id=\"kp-notebook-library\" class=\"a-row\">%s</div></div>"
            "<div id=\"annotations\" class=\"a-column a-span8\">%s</div></div></div>%s</body></html>"
            % (items, annotations_html(BOOKS[0], 0), hook))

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

def annotations_html(book, start):
    asin, title, author, entries = book
    part = entries[start:start + PAGE_SIZE]
    token = "tok-%s-%d" % (asin, start + PAGE_SIZE) if start + PAGE_SIZE < len(entries) else ""
    meta = ('<div class="a-row a-spacing-top-medium"><h3 class="a-spacing-top-small a-color-base kp-notebook-selectable kp-notebook-metadata">%s</h3>'
            '<p class="a-spacing-none a-spacing-top-micro a-size-base a-color-secondary kp-notebook-selectable kp-notebook-metadata">By: %s</p></div>'
            % (esc(title), esc(author))) if start == 0 else ""
    return (meta + '<div id="kp-notebook-annotations" class="a-row">%s</div>'
            '<input type="hidden" name="" class="kp-notebook-annotations-next-page-start" value="%s">'
            '<input type="hidden" name="" class="kp-notebook-content-limit-state" value="%s">'
            % ("".join(row(start + i, e) for i, e in enumerate(part)), token, esc("{\"limit\":\"%s\"}" % asin)))

# ── the stand-in server ─────────────────────────────────────────────────────

class State:
    requests = []      # (time, query)
    progress = []
    result = None
    bookmarklet = ""
    done = threading.Event()
    bad = []

class Handler(BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def send(self, code, body, ctype="text/html; charset=utf-8"):
        b = body.encode("utf-8")
        self.send_response(code); self.send_header("Content-Type", ctype); self.send_header("Content-Length", str(len(b))); self.end_headers()
        self.wfile.write(b)
    def do_GET(self):
        u = urllib.parse.urlparse(self.path); q = urllib.parse.parse_qs(u.query, keep_blank_values=True)
        if u.path == "/bookmarklet": return self.send(200, State.bookmarklet, "text/plain; charset=utf-8")
        if u.path != "/notebook": return self.send(404, "no")
        if "asin" not in q: return self.send(200, library_html("test" in q))
        State.requests.append((time.monotonic(), q))
        asin = q["asin"][0]; token = q.get("token", [""])[0]; state = q.get("contentLimitState", [""])[0]
        book = next((b for b in BOOKS if b[0] == asin), None)
        if book is None or asin == "B000BROKEN": return self.send(500, "refused")
        start = 0
        if token:
            m = re.match(r"tok-%s-(\d+)$" % asin, token)
            if not m: State.bad.append("unknown token %r" % token); return self.send(400, "bad token")
            start = int(m.group(1))
            if state != "{\"limit\":\"%s\"}" % asin and start > 0: State.bad.append("limit state not carried: %r" % state)
        self.send(200, annotations_html(book, start))
    def do_POST(self):
        body = self.rfile.read(int(self.headers.get("Content-Length", "0"))).decode("utf-8")
        if self.path == "/progress": State.progress.append(body)
        elif self.path == "/result": State.result = body; State.done.set()
        self.send(200, "ok", "text/plain")

def bookmarklet(js):
    """The same rule as KindleHelper.bookmarklet: comments out, one line, encodeURIComponent."""
    one = " ".join(l.strip() for l in re.sub(r"/\*[\s\S]*?\*/", " ", js).splitlines() if l.strip())
    return "javascript:" + urllib.parse.quote(one, safe="-_.!~*'()")

def main():
    ap = argparse.ArgumentParser(); ap.add_argument("--out"); ap.add_argument("--chrome", default=shutil.which("google-chrome") or "google-chrome")
    a = ap.parse_args()
    State.bookmarklet = bookmarklet(open(SCRIPT, encoding="utf-8").read())
    srv = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    port = srv.server_address[1]
    profile = tempfile.mkdtemp(prefix="eubooks-helper-test-")
    chrome = subprocess.Popen([a.chrome, "--headless=new", "--user-data-dir=" + profile, "--no-first-run", "--no-default-browser-check",
        "--disable-gpu", "--disable-extensions", "--disable-background-networking", "--disable-component-update", "--disable-sync",
        "--disable-domain-reliability", "--disable-client-side-phishing-detection", "--metrics-recording-only", "--no-pings",
        "--disable-features=OptimizationHints,MediaRouter,Translate,AutofillServerCommunication,CertificateTransparencyComponentUpdater",
        "--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1", "--proxy-server=http://127.0.0.1:9", "--proxy-bypass-list=127.0.0.1",
        "http://127.0.0.1:%d/notebook?test=1" % port], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    fails = []
    def check(ok, what):
        print(("ok    " if ok else "FAIL  ") + what)
        if not ok: fails.append(what)
    try:
        got = State.done.wait(120)
        check(got, "the helper saved one file (caught at the download)")
        if not got: return 1
    finally:
        chrome.terminate()
        try: chrome.wait(10)
        except subprocess.TimeoutExpired: chrome.kill(); chrome.wait()
        srv.shutdown(); shutil.rmtree(profile, ignore_errors=True)

    out = State.result
    if a.out:
        with open(a.out, "w", encoding="utf-8") as f: f.write(out)
    asked = [q["asin"][0] for _, q in State.requests]
    check(asked == ["B000PRIDE1", "B000LONG02", "B000LONG02", "B000LONG02", "B000EMPTY3", "B000ODD004", "B000BROKEN"],
          "every book asked for, the long one's three pages followed in order: %s" % asked)
    check(not State.bad, "tokens and the limit state carried as the page gives them %s" % State.bad)
    gaps = [b[0] - a_[0] for a_, b in zip(State.requests, State.requests[1:])]
    check(gaps and min(gaps) >= 0.95, "at least a second between requests (shortest %.2f s)" % (min(gaps) if gaps else -1))
    check(any("reading 2 of 5 books" in p for p in State.progress) and any("reading 5 of 5 books" in p for p in State.progress),
          "the progress box counted the books")
    check(any("saved kindle-notebook-" in p and "1 could not be read" in p for p in State.progress), "the last word names the file and the book not read")
    check('<meta name="generator" content="eubooks-kindle-notebook 1">' in out, "the file says what it is")
    sections = re.findall(r'<section class="eubooks-book" data-asin="([^"]+)"', out)
    check(sections == ["B000PRIDE1", "B000LONG02", "B000EMPTY3", "B000ODD004", "B000BROKEN"], "every book in the file, in order: %s" % sections)
    long_ = out.split('data-asin="B000LONG02"')[1].split("</section>")[0]
    check(long_.count('class="eubooks-entry"') == 25, "all 25 highlights of the long book (3 pages)")
    check('data-location="268"' in long_ and long_.count('class="eubooks-note"') == 5, "the long book's last location and its 5 notes")
    pride = out.split('data-asin="B000PRIDE1"')[1].split("</section>")[0]
    check('data-kind="highlight" data-colour="blue" data-location="1021"' in pride and "Elizabeth, chapter 5" in pride, "a note on its highlight, colour, location 1,021 → 1021")
    check('data-kind="note" data-colour="" data-location="1500"' in pride and "A note alone, on no highlight." in pride, "a note alone")
    check('data-colour="yellow" data-location="7"' in pride, "yellow at location 7")
    odd = out.split('data-asin="B000ODD004"')[1].split("</section>")[0]
    check("Odd &lt;Characters&gt; &amp; &quot;Quotes&quot;" in odd and "Ætna Ørsted" in odd, "odd title and author escaped and kept")
    check('data-page="xii"' in odd and 'data-page="42"' in odd and "emoji 📚" in odd and "日本語のメモ" in odd, "page numbers (roman too), emoji, Japanese note")
    check('data-colour="pink"' in odd and 'data-colour="orange"' in odd, "pink and orange")
    empty = out.split('data-asin="B000EMPTY3"')[1].split("</section>")[0]
    check("eubooks-entry" not in empty, "the book with no notes has none")
    check('data-asin="B000BROKEN" data-failed="the page answered 500"' in out, "the refused book is named as not read")
    print("%d checks failed" % len(fails) if fails else "all checks passed")
    return 1 if fails else 0

if __name__ == "__main__":
    sys.exit(main())
