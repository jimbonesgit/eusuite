#!/usr/bin/env python3
"""eureferences' catch (layer/eureferences/EureferencesCatch.sys.mjs; docs/EUREFERENCES_CONNECTOR.md) in a real
(headless) Firefox: made-up pages, a STAND-IN for Crossref and a made-up PDF, all on 127.0.0.1, and eureferences' own
helper from the core's jar on a made-up library in a temporary folder (PubMed and Open Library have their stand-ins too). It says nothing about any real site or about
what the real Crossref answers, which no test may ask.

Lays the layer onto a COPY of the installed engine with a temporary profile; your eubrowser, your eureferences and
your library are never touched. Needs the core's jar first: scripts/gb :eureferences-core:jar

    scripts/eu-run --mem 3G catch-test -- python3 eubrowser/desktop/tests/eureferences_catch_test.py [--engine DIR] [--keep]
"""
import argparse, glob, http.server, json, os, shutil, subprocess, sys, tempfile, threading, urllib.parse as U

HERE = os.path.dirname(os.path.abspath(__file__)); LAYER = os.path.join(HERE, "..", "layer"); REPO = os.path.abspath(os.path.join(HERE, "..", "..", ".."))
ASKED, PDFS = [], []

def head(doi, title, authors, pdf=None, more=""):
    m = ['<meta name="citation_title" content="%s">' % title, '<meta name="citation_journal_title" content="Journal of Invented Results">', '<meta name="citation_publication_date" content="2019/03/04">']
    m += ['<meta name="citation_author" content="%s">' % a for a in authors]
    if doi: m.append('<meta name="citation_doi" content="%s">' % doi)
    if pdf: m.append('<meta name="citation_pdf_url" content="%s">' % pdf)
    return "<!doctype html><html lang=en><head><meta charset=utf-8><title>%s | A made-up publisher</title>%s%s</head><body><h1>%s</h1><p>Made up for a test.</p><script>document.cookie='session=secret; path=/'</script></body></html>" % (title, "".join(m), more, title)

PAGES = {
    "/plain": "<!doctype html><title>An ordinary page</title><p>Nothing here names a work.<script>document.cookie='session=secret; path=/'</script>",
    "/article": head("10.5555/made.up.1", "MADE-UP TIDES IN A MADE-UP BAY", ["Marlow, T.", "Okafor, N."], "/paper.pdf", '<meta name="citation_keywords" content="tides; invented bays">'),
    "/walled": head("10.5555/made.up.2", "A second made-up paper behind a wall", ["Brandt, Ilse"], "/signin"),
    "/noid": head("", "Made-up tides in a made-up bay revisited", ["Marlow, Tessa"]),
    "/book": '<!doctype html><html lang=en><head><meta charset=utf-8><title>Archives of salt | A made-up bookshop</title><script type="application/ld+json">{"@context":"https://schema.org","@type":"Book","name":"ARCHIVES OF SALT","author":{"@type":"Person","name":"M. Dubois"},"isbn":"978-0-555-00001-4"}</script></head><body><h1>Archives of salt</h1><script>document.cookie=\'session=secret; path=/\'</script></body></html>',
    "/third": head("10.5555/made.up.3", "A third made-up paper", ["Brandt, Ilse"]),
}
def record(doi, title, authors, **more):
    return dict({"DOI": doi, "type": "journal-article", "title": [title], "container-title": ["Journal of Invented Results"], "publisher": "A made-up publisher",
                 "author": [{"given": g, "family": f} for g, f in authors], "issued": {"date-parts": [[2019, 3, 4]]}}, **more)
RECORDS = {
    "10.5555/made.up.1": record("10.5555/made.up.1", "Made-up tides in a made-up bay", [("Tessa", "Marlow"), ("Ngozi", "Okafor")], volume="12", issue="3", page="45-67", ISSN=["1234-5679"]),
    "10.5555/made.up.2": record("10.5555/made.up.2", "A second made-up paper behind a wall", [("Ilse", "Brandt")], volume="2", page="1-9"),
    "10.5555/made.up.3": record("10.5555/made.up.3", "A third made-up paper", [("Ilse", "Brandt")], volume="3", page="10-19"),
    "10.5555/made.up.4": record("10.5555/made.up.4", "Made-up tides in a made-up bay revisited", [("Tessa", "Marlow")], volume="14", page="1-20"),
}
PDF = b"%PDF-1.4\n1 0 obj\n<< /Type /Catalog >>\nendobj\ntrailer\n<< /Root 1 0 R >>\n%%EOF\n"

class Web(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    def log_message(self, *a): pass
    def say(self, body, kind="application/json", code=200):
        b = body.encode() if isinstance(body, str) else body
        self.send_response(code); self.send_header("Content-Type", kind); self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b)
    def do_GET(self):
        u = U.urlsplit(self.path); path = U.unquote(u.path); h = self.headers
        if path == "/asked": return self.say(json.dumps(ASKED))
        if path.startswith(("/works", "/elsewhere")):
            ASKED.append({"path": self.path, "cookie": h.get("Cookie"), "referer": h.get("Referer"), "agent": h.get("User-Agent"), "origin": h.get("Origin")})
            if u.query:
                q = U.parse_qs(u.query).get("query.bibliographic", [""])[0]
                return self.say(json.dumps({"status": "ok", "message": {"items": [RECORDS["10.5555/made.up.4"]] if "revisited" in q else []}}))
            r = RECORDS.get(path[len("/works/"):])
            return self.say(json.dumps({"status": "ok", "message-type": "work", "message": r}) if r else "Resource not found.", code=200 if r else 404)
        if path == "/ol/api/books":
            ASKED.append({"path": self.path, "cookie": h.get("Cookie"), "referer": h.get("Referer"), "agent": h.get("User-Agent"), "origin": h.get("Origin")})
            key = U.parse_qs(u.query).get("bibkeys", [""])[0]
            return self.say(json.dumps({key: {"title": "Archives of salt", "subtitle": "a coast in its papers", "authors": [{"name": "Mireille Dubois"}], "publishers": [{"name": "Harbour Lane Press"}],
                                              "publish_places": [{"name": "Leeds"}], "publish_date": "March 2018", "number_of_pages": 312, "identifiers": {"isbn_13": ["9780555000014"]}}} if key == "ISBN:9780555000014" else {}))
        if path.startswith("/eutils/"):
            ASKED.append({"path": self.path, "cookie": h.get("Cookie"), "referer": h.get("Referer"), "agent": h.get("User-Agent"), "origin": h.get("Origin")})
            q = {k: v[0] for k, v in U.parse_qs(u.query).items()}
            if path.endswith("/esearch.fcgi"): return self.say(json.dumps({"esearchresult": {"idlist": ["31000001"] if q.get("term") == "10.5555/made.up.1[doi]" else []}}))
            if path.endswith("/esummary.fcgi") and q.get("id") == "31000001": return self.say(json.dumps({"result": {"uids": ["31000001"], "31000001": {
                "uid": "31000001", "pubdate": "2019 Mar 4", "source": "J Invent Results", "fulljournalname": "Journal of Invented Results", "title": "Made-up tides in a made-up bay.", "volume": "12", "issue": "3", "pages": "45-67",
                "authors": [{"name": "Marlow T", "authtype": "Author"}, {"name": "Okafor N", "authtype": "Author"}], "pubtype": ["Journal Article"],
                "articleids": [{"idtype": "pubmed", "value": "31000001"}, {"idtype": "doi", "value": "10.5555/made.up.1"}, {"idtype": "pmc", "value": "PMC7000001"}]}}}))
            return self.say("", code=404)
        if path == "/paper.pdf": PDFS.append({"cookie": h.get("Cookie"), "referer": h.get("Referer")}); return self.say(PDF, "application/pdf")
        if path == "/signin": PDFS.append({"signin": True}); return self.say("<!doctype html><title>Sign in</title><form><input type=password></form>", "text/html")
        if path in PAGES: return self.say(PAGES[path], "text/html; charset=utf-8")
        self.say("", code=404)

def main():
    ap = argparse.ArgumentParser(); ap.add_argument("--engine", default=os.path.expanduser("~/.local/share/eubrowser/firefox")); ap.add_argument("--keep", action="store_true"); a = ap.parse_args()
    jar = os.path.join(REPO, "eureferences-core", "build", "libs", "eureferences-core.jar")
    if not os.path.exists(jar): raise SystemExit("the core's jar is not built: scripts/gb :eureferences-core:jar")
    gradle = os.path.expanduser("~/.gradle/caches/modules-2")       # found before HOME is changed for the browser
    if not glob.glob(os.path.join(gradle, "**", "kotlin-stdlib-2.0.21.jar"), recursive=True): raise SystemExit("kotlin-stdlib-2.0.21.jar is not in Gradle's cache")
    work = tempfile.mkdtemp(prefix="eubrowser-catch-test-")
    try:
        engine = os.path.join(work, "firefox"); shutil.copytree(a.engine, engine, symlinks=True)
        for name in ("updated", "updates", "active-update.xml"):      # a staged update would replace the copy at its start
            x = os.path.join(engine, name)
            if os.path.isdir(x): shutil.rmtree(x, ignore_errors=True)
            elif os.path.exists(x): os.remove(x)
        shutil.copy(os.path.join(LAYER, "autoconfig.js"), os.path.join(engine, "defaults", "pref", "autoconfig.js"))
        for name in os.listdir(LAYER):
            if os.path.isdir(os.path.join(LAYER, name)): shutil.copytree(os.path.join(LAYER, name), os.path.join(engine, "eubrowser-" + name), dirs_exist_ok=True)
        shutil.copy(os.path.join(HERE, "EureferencesCatchSelfTest.sys.mjs"), os.path.join(engine, "eubrowser-eureferences"))
        shutil.copy(os.path.join(REPO, "eureferences-desktop/src/main/resources/eureferences-icon.png"), os.path.join(engine, "eubrowser-eureferences", "mark.png"))   # as install.sh lays it
        for frm, to in (("scripts/mozilla/EuPdfSignatures.sys.mjs", "EuPdfSignatures.sys.mjs"), ("scripts/mozilla/EuTones.sys.mjs", "EuTones.sys.mjs"), ("eu-look/web/eu-tide.js", "eu-tide.mjs")):
            shutil.copy(os.path.join(REPO, frm), os.path.join(engine, "eubrowser-tabs", to))
        open(os.path.join(engine, "eubrowser.cfg"), "w").write(open(os.path.join(LAYER, "eubrowser.cfg")).read() + """
// TEST ONLY (eureferences_catch_test.py, on a copy of the engine).
(function () { try { var r = getenv("EUREF_SELFTEST"); if (r) ChromeUtils.importESModule("resource://eubrowser-eureferences/EureferencesCatchSelfTest.sys.mjs").start(r); } catch (e) { Components.utils.reportError(e); } })();
""")
        web = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Web); web.daemon_threads = True; base = "http://127.0.0.1:%d" % web.server_address[1]
        threading.Thread(target=web.serve_forever, daemon=True).start()
        # a made-up library: one work of another kind, and two folders
        data = os.path.join(work, "library"); os.makedirs(data)
        json.dump([{"id": "w1", "type": "book", "title": "An invented book", "author": [{"family": "Quill", "given": "Ada"}], "issued": {"date-parts": [[2001]]}}], open(os.path.join(data, "library.json"), "w"))
        json.dump({"format": 1, "folders": [{"id": "f1", "name": "Thesis"}, {"id": "f2", "name": "Methods", "in": "f1"}], "works": {"w1": {"tags": ["to read"]}}}, open(os.path.join(data, "arrangement.json"), "w"))
        profile, home, result = (os.path.join(work, x) for x in ("profile", "home", "result.json")); os.makedirs(profile); os.makedirs(home)
        with open(os.path.join(profile, "user.js"), "w") as f:
            # every request that is not to this computer goes to a proxy that is not there
            for k, v in [("network.proxy.type", "1"), ("network.proxy.http", '"127.0.0.1"'), ("network.proxy.http_port", "9"), ("network.proxy.ssl", '"127.0.0.1"'), ("network.proxy.ssl_port", "9"),
                         ("browser.startup.page", "0"), ("app.update.disabledForTesting", "true"), ("browser.search.update", "false"), ("extensions.update.enabled", "false"),
                         ("network.captive-portal-service.enabled", "false"), ("network.connectivity-service.enabled", "false"), ("services.settings.server", '"data:,#remote-settings-dummy/v1"'),
                         ("browser.safebrowsing.malware.enabled", "false"), ("browser.safebrowsing.phishing.enabled", "false"), ("browser.region.network.url", '""'),
                         ("ui.popup.disable_autohide", "true"), ("devtools.console.stdout.chrome", "true")]:
                f.write('user_pref("%s", %s);\n' % (k, v))
        tmp = os.path.join(work, "tmp"); os.makedirs(tmp)
        env = dict(os.environ, EUREF_SELFTEST=result, EUREF_BASE=base, EUREF_HELPER=os.path.join(HERE, "eureferences_catch_helper.sh"), EUREF_DATA=data, EUREF_CROSSREF=base + "/works", EUREF_PUBMED=base + "/eutils", EUREF_OPENLIBRARY=base + "/ol", EUREF_GRADLE_HOME=gradle,
                   TMPDIR=tmp, MOZ_HEADLESS="1", HOME=home, XDG_RUNTIME_DIR=tempfile.mkdtemp(prefix="eu-", dir=work), XDG_DATA_HOME=home + "/.local/share", XDG_CONFIG_HOME=home + "/.config", XDG_CACHE_HOME=home + "/.cache")
        for k in ("EUBROWSER_LAUNCHER", "DBUS_SESSION_BUS_ADDRESS", "DISPLAY", "WAYLAND_DISPLAY"): env.pop(k, None)
        p = subprocess.run([os.path.join(engine, "firefox"), "--headless", "--no-remote", "--profile", profile], env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=300)
        log = p.stdout.decode(errors="replace")
        if not os.path.exists(result): print(log[-4000:]); raise SystemExit("no result: Firefox's output above")
        r = json.load(open(result))
        if "error" in r: print("\n".join(l for l in log.splitlines() if "references" in l.lower() or "error" in l.lower())[-3000:]); print(r["error"]); print(json.dumps(ASKED)[:1500]); raise SystemExit(1)
        failures = []
        def check(ok, what):
            print(("  ok   " if ok else "  FAIL ") + what)
            if not ok: failures.append(what)
        check(r["there"] and r["plain"] == {"hidden": False, "lit": False, "have": False}, "the mark stands plain on an ordinary page (%s)" % r["plain"])
        check(r["article"] == {"lit": True, "have": False} and r["askedBefore"] == [], "lit on a page that names a work, and nobody was asked before the press (%s, %s)" % (r["article"], r["askedBefore"]))
        one = r["askedAtPress"]
        check([x["path"].split("?")[0] for x in one] in (["/works/10.5555/made.up.1", "/eutils/esearch.fcgi", "/eutils/esummary.fcgi"], ["/eutils/esearch.fcgi", "/works/10.5555/made.up.1", "/eutils/esummary.fcgi"]),
              "at the press Crossref is asked once and PubMed in its two steps, about the DOI and nothing else (%s)" % [x["path"] for x in one])
        check(any("term=10.5555%2Fmade.up.1%5Bdoi%5D&tool=eureferences" in x["path"] for x in one) and any(x["path"].endswith("esummary.fcgi?db=pubmed&retmode=json&id=31000001&tool=eureferences") for x in one), "PubMed is asked by the DOI, then by its own number")
        check(all(x["cookie"] is None and x["referer"] is None for x in one), "no cookie and no referrer went along, though the site had set a cookie (%s)" % one)
        check(one and all(x["agent"] == "eureferences" for x in one), "the program says it is eureferences (%s)" % (one and one[0]["agent"]))
        f = r["first"]; rows = f["rows"]
        check(rows.get("container-title-short") == ["J Invent Results", "PubMed"] and rows.get("PMID", [""])[0] == "31000001", "PubMed gives the short journal name and its number (%s, %s)" % (rows.get("container-title-short"), rows.get("PMID")))
        check(rows["title"] == ["Made-up tides in a made-up bay", "Crossref"], "a title in capitals gives way to the record's (%s)" % rows.get("title"))
        check(rows["author"][0] == "Marlow, Tessa\nOkafor, Ngozi" and "Crossref" in rows["author"][1], "the fuller given names are taken (%s)" % rows.get("author"))
        check(rows.get("volume") == ["12", "Crossref"] and rows.get("page", [""])[0].replace("\u2013", "-") == "45-67" and rows.get("DOI", [""])[0] == "10.5555/made.up.1", "volume and pages from the record, beside the DOI (%s %s %s)" % (rows.get("volume"), rows.get("page"), rows.get("DOI")))
        check(f["type"] == "article-journal" and "URL" not in rows, "a journal article, and no address beside a DOI (%s)" % f["type"])
        check(f["asked"] and f["asked"][0]["address"].endswith("/works/10.5555/made.up.1") and "Crossref and PubMed were asked about 10.5555/made.up.1. Nothing else was sent." in f["text"], "the panel says who was asked what")
        check(r["told"] and "Pressing the button asks the public records" in f["text"], "the first time, it says in words what a press does")
        check(f["pdf"] and f["pdf"]["address"].endswith("/paper.pdf") and "It is fetched as this page would fetch it, when you save." in f["text"], "the page's own PDF is offered (%s)" % f["pdf"])
        check([x["path"] for x in f["folders"]] == ["Thesis", "Thesis \u203a Methods"] and "tides" in f["suggested"], "the library's folders, and the page's keywords as suggestions (%s)" % f["suggested"])
        s = r["saved"]
        check(s["ok"] and s["where"] == "Thesis \u203a Methods" and s["have"] and s["folderKept"] == "f2" and "Saved to Thesis \u203a Methods." in s["text"], "saved into the chosen folder, the mark says yours, the folder is remembered (%s)" % s.get("where"))
        lib = json.loads(r["libraryAfterSave"]); arr = json.loads(r["arrangementAfterSave"]); new = [w for w in lib if w.get("DOI") == "10.5555/made.up.1"]
        check(len(lib) == 2 and len(new) == 1 and new[0]["title"] == "Made-up tides in a made-up bay" and new[0]["custom"]["eureferences-sources"]["title"] == "Crossref", "the work is in the plain library file, with where each field came from")
        about = arr["works"].get(new[0]["id"], {}) if new else {}
        check(about.get("folders") == ["f2"] and about.get("tags") == ["to read", "tides"], "its folder and tags (%s)" % about)
        check(len(r["pdfsAfterSave"]) == 1 and os.path.basename(r["pdfsAfterSave"][0]) == "Marlow 2019 Made-up tides in a made-up bay.pdf" and about.get("files", [{}])[0].get("path") == r["pdfsAfterSave"][0] and s["file"], "the PDF is kept beside the library under a readable name and linked (%s)" % r["pdfsAfterSave"])
        check(len(PDFS) >= 1 and PDFS[0].get("cookie") == "session=secret", "the PDF was asked for as the page would ask, with the person's own session (%s)" % PDFS[:1])
        check(r["tempLeft"] == [], "nothing is left in the temporary folder")
        u = r["undone"]
        check(u["said"].startswith("Taken back") and len(json.loads(u["library"])) == 1 and u["pdfs"] == [], "Undo: the library as it was, the PDF gone with it (%s)" % u["said"])
        sec = r["second"]
        check(r["typedFrom"] == "you" and sec["ok"] and sec["where"] == "Thesis \u203a Methods" and not sec.get("file"), "what the person typed is theirs; saved again into the remembered folder, without the PDF when unticked")
        h = r["haveWhileBrowsing"]
        check(h["tip"].startswith("Already in your eureferences library") and h["askedMore"] == 0, "the page loaded again says it is yours, by asking only this computer (%s)" % h)
        al = r["already"]
        check("Already in your library, in Thesis \u203a Methods." in al["text"] and "Save" not in al["save"] and "Attach this PDF to it" in al["save"], "pressed again: already yours and where, no second copy offered (%s)" % al["save"])
        at = r["attached"]
        check(at["ok"] and at.get("file") and len(at["pdfs"]) == 1, "the PDF it lacked is attached to the work there is")
        w = r["walled"]
        check(w["ok"] and not w.get("file") and "not a PDF" in (w.get("fileSaid") or "") and any(x.get("signin") for x in PDFS), "a sign-in page in place of a PDF: the work is saved, the file is not, and it says so (%s)" % w.get("fileSaid"))
        n = r["noid"]
        check(n["askedMore"] == 0 and n["asked"] == [] and n["canSearch"] and "Nothing was asked of anyone." in n["text"], "a page with no identifier: nothing is asked at the press")
        n["searchAsked"] = [x for x in n["searchAsked"] if x["path"].startswith("/works")]
        check(len(n["searchAsked"]) == 1 and "query.bibliographic=" in n["searchAsked"][0]["path"] and n["searchAsked"][0]["cookie"] is None and n["candidate"] and n["candidate"]["source"] == "Crossref", "its own button searches by title, author and year, and offers what it found (%s)" % [x["path"] for x in n["searchAsked"]])
        check(n.get("taken") and n["taken"].get("DOI", [""])[0] == "10.5555/made.up.4" and n["taken"].get("volume", [""])[0] == "14", "\"It is this work\" takes the record's DOI and fields (%s)" % (n.get("taken") or {}).get("DOI"))
        st = r["stray"]
        check(st["askedMore"] == 0 and any("was not asked" in x for x in st["said"]) and st["rows"]["title"][1] == "the page", "an address that is not the record's own is not fetched, and it says so (%s)" % st["said"])
        o1 = r["oneOff"]
        check(o1["asked"] and set(o1["asked"]) == {"PubMed"} and all(x.startswith("/eutils") for x in o1["paths"]), "with \"Do not ask Crossref\" on, only PubMed is asked (%s)" % o1["paths"])
        o = r["switchedOff"]
        check(o["askedMore"] == 0 and o["asked"] == [] and "Nothing was asked of anyone." in o["text"], "with both switches on, nobody is asked")
        b = r["book"]; br = b["rows"]
        check(not any(x["path"].startswith("/ol") for x in r["askedBefore"]) and [x["path"] for x in b["requests"]] == ["/ol/api/books?bibkeys=ISBN:9780555000014&format=json&jscmd=data"],
              "a book named by its ISBN: Open Library is asked once, by the ISBN alone, and only at the press (%s)" % [x["path"] for x in b["requests"]])
        check(all(x["cookie"] is None and x["referer"] is None and x["agent"] == "eureferences" for x in b["requests"]), "without cookie or referrer, as eureferences")
        check([a["source"] for a in b["asked"]] == ["Open Library"] and "Open Library was asked about the book with ISBN" in b["text"] and "Nothing else was sent." in b["text"], "the panel names Open Library and what it was asked")
        check(b["type"] == "book" and br.get("publisher") == ["Harbour Lane Press", "Open Library"] and br["title"][0].lower().startswith("archives of salt") and br["title"][1] == "Open Library" and "Dubois, Mireille" in br["author"][0],
              "the book with its publisher and the author's name written out, from Open Library (%s %s %s)" % (br.get("title"), br.get("author"), br.get("publisher")))
        bo = r["bookOff"]
        check(bo["askedMore"] == 0 and bo["asked"] == [] and "publisher" not in bo["rows"], "with \"Do not ask Open Library\" on, it is not asked and the book is as the page gives it")
        check(r["javaOptions"].endswith("-Deureferences.catch.openlibrary="), "the installed eureferences is told it may name Open Library (%s)" % r["javaOptions"])
        t = r["typed"]
        check(t["phase"] == "work" and t["rows"]["title"][0].startswith("Made-up tides in a made-up bay") and t["rows"]["volume"][0] == "12", "a reference written out and selected is read by rule (%s)" % (t["rows"] or {}).get("title"))
        check(r["menu"] and r["off"] == {"hidden": True, "panel": "closed"}, "the page's menu has its entries; \"No reference button\" takes it all away (%s)" % r["off"])
        check(not any(x.get("cookie") or x.get("referer") for x in ASKED), "no request to a record ever carried a cookie or a referrer (%d requests)" % len(ASKED))
        print("PASS" if not failures else "FAILED: %d" % len(failures)); sys.exit(1 if failures else 0)
    finally:
        if not a.keep: shutil.rmtree(work, ignore_errors=True)
        else: print("kept:", work)

if __name__ == "__main__": main()
