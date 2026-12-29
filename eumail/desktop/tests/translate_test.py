#!/usr/bin/env python3
"""Headless test of eumail desktop's translating of mails (layer/ui/EumailTranslate.sys.mjs) on a COPY of
the engine with a throwaway HOME and profile (as ui_test.py; never your install).

    python3 eumail/desktop/tests/translate_test.py <thunderbird folder>

Nothing is fetched from outside: the settings server is pointed nowhere, the file server is one on this
machine, the translator is a stand-in that writes capitals. Real: telling a mail's language, the person's
languages, the translator's own choosing of a language pair from a (made-up) list, eumail's file source (fetch, check, keep), the engine's
process starting. NOT covered: a real translation (it needs a language's real files from Mozilla).
"""
import json, os, shutil, signal, subprocess, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import family_door_test as D

ME = "Test Person <me@example.invalid>"
def mail(mid, frm, subj, date, body, html=False):
    h = (f"From - Thu Nov 19 10:00:00 2026\nX-Mozilla-Status: 0001\nX-Mozilla-Status2: 00000000\nFrom: {frm}\nTo: {ME}\nSubject: {subj}\n"
         f"Date: {date}\nMessage-ID: <{mid}@example.invalid>\nMIME-Version: 1.0\nContent-Type: text/%s; charset=utf-8\nContent-Transfer-Encoding: 8bit\n" % ("html" if html else "plain"))
    return h + "\n" + body + "\n\n"

def main():
    if len(sys.argv) < 2 or not os.path.isfile(os.path.join(sys.argv[1], "thunderbird")): print(__doc__); sys.exit(2)
    engine = os.path.abspath(sys.argv[1])
    # copies left by earlier runs (each ~350 MB, in memory where /tmp is): those over two hours old go
    for _old in __import__("glob").glob(os.path.join(tempfile.gettempdir(), "eumail-translate-test-*")):
        if __import__("time").time() - os.path.getmtime(_old) > 7200: __import__("shutil").rmtree(_old, ignore_errors=True)
    root = tempfile.mkdtemp(prefix="eumail-translate-test-"); home = os.path.join(root, "home"); app = os.path.join(home, ".local/share/eumail")
    run = tempfile.mkdtemp(prefix="eu-", dir=os.environ.get("EUMAIL_TEST_RUN", "/tmp"))
    os.makedirs(app); D.copy_engine(engine, os.path.join(app, "thunderbird"))
    env = dict(os.environ, HOME=home, XDG_RUNTIME_DIR=run, EUMAIL_HOME=app, XDG_DATA_HOME=home + "/.local/share", XDG_CONFIG_HOME=home + "/.config", XDG_CACHE_HOME=home + "/.cache", MOZ_CRASHREPORTER_DISABLE="1", LANG="en_US.UTF-8", LANGUAGE="en")
    for k in ("DBUS_SESSION_BUS_ADDRESS", "DISPLAY", "WAYLAND_DISPLAY", "LC_ALL", "LC_MESSAGES"): env.pop(k, None)
    subprocess.run([os.path.join(D.DESKTOP, "install.sh")], env=env, check=True, stdout=subprocess.DEVNULL)
    with open(os.path.join(app, "layer", "eumail.cfg"), "a") as f: f.write(open(os.path.join(HERE, "translate_selftest.js")).read())
    profile = os.path.join(app, "profile"); box = os.path.join(profile, "Mail", "pop.example.invalid")
    os.makedirs(box); os.makedirs(os.path.join(profile, "Mail", "Local Folders"))
    A = "Anna <anna@example.invalid>"
    german = ("<html><body><p>Liebe Freunde, hier ist der Plan für den Garten in diesem Herbst.</p>"
              "<p>Wir wollen drei Apfelbäume pflanzen und das alte Beet neben dem Haus erneuern, bevor der Winter kommt. "
              "Bitte schaut euch <a href=\"https://example.invalid/plan\">die Zeichnung</a> an und sagt mir, was ihr davon haltet.</p>"
              "<p>Viele Grüße und bis bald, Anna</p></body></html>")
    french = ("Bonjour à tous, voici le plan pour le jardin de cet automne.\nNous voulons planter trois pommiers près de la maison.\n\n"
              "Regardez le dessin et dites-moi ce que vous en pensez, s'il vous plaît.\n\nÀ bientôt, Anna")
    english = "Dear friends, here is the plan for the garden this autumn. We want to plant three apple trees and renew the old bed beside the house before the winter comes."
    inbox = [mail("d1", A, "Gartenplan", "Thu, 19 Nov 2026 10:00:00 +0000", german, html=True),
             mail("e1", A, "Garden plan", "Thu, 19 Nov 2026 11:00:00 +0000", english),
             mail("k1", A, "Kurz", "Thu, 19 Nov 2026 12:00:00 +0000", "Ja, gut."),
             mail("f1", A, "Le jardin", "Thu, 19 Nov 2026 13:00:00 +0000", french)]
    open(os.path.join(box, "Inbox"), "w").write("".join(inbox))
    import http.server, threading
    hits = []
    class H(http.server.BaseHTTPRequestHandler):   # stands in for Mozilla's file server; says what was asked of it
        def do_GET(self):
            hits.append(self.path); body = b"hello world" if self.path == "/good.bin" else b"HELLO WORLD"
            if self.path.startswith("/lists/"):   # the two lists, made up: German and French into English
                rec = lambda i, a, b, kind: {"id": "r%d" % i, "name": "%s.%s%s.bin" % (kind, a, b), "sourceLanguage": a, "targetLanguage": b, "fileType": kind, "version": "3.0",
                                             "attachment": {"location": "x%d.bin" % i, "size": 11, "hash": "0" * 64}}
                data = [rec(n * 3 + k, a, b, kind) for n, (a, b) in enumerate([("de", "en"), ("fr", "en"), ("en", "de"), ("en", "fr")]) for k, kind in enumerate(["model", "lex", "vocab"])]
                if "wasm" in self.path: data = [{"id": "w1", "name": "bergamot-translator", "version": "3.0", "attachment": {"location": "w.wasm", "size": 11, "hash": "0" * 64}}]
                body = json.dumps({"data": data}).encode()
            self.send_response(200); self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)
        def log_message(self, *a): pass
    srv = http.server.ThreadingHTTPServer(("127.0.0.1", 0), H); threading.Thread(target=srv.serve_forever, daemon=True).start()
    prefs = dict(D.PREFS); prefs.update({"eumail.test.port": srv.server_address[1], "eumail.translate.lists": "http://127.0.0.1:%d/lists/" % srv.server_address[1], "eumail.conversation": False, "eumail.translate": "auto", "intl.accept_languages": "en-US, en", "intl.locale.requested": "en-US",
        "services.settings.server": "data:,#remote-settings-dummy/v1", "mailnews.database.global.indexer.enabled": False})
    with open(os.path.join(profile, "user.js"), "w") as f:
        for k, v in prefs.items(): f.write(f"user_pref({json.dumps(k)}, {json.dumps(v)});\n")
    log = open(os.path.join(root, "thunderbird.log"), "w")
    tb = subprocess.Popen([os.path.join(home, ".local/bin/eumail"), "--headless"], env=env, stdout=log, stderr=log, start_new_session=True)
    path = os.path.join(profile, "eumail-test-translate.json")
    def stage(name):
        try: return json.load(open(path)).get("stage") == name
        except (OSError, ValueError): return False
    # the family's door (eumessages' messages): asked from outside, as eumessages asks
    door = []
    if D.until(lambda: stage("door") or stage("done"), 150) and stage("door"):
        sock = os.path.join(run, "eu", "eumail.sock")
        D.until(lambda: D.ask(sock, {"op": "status"}, 2), 60)
        say = lambda text, asked=False, sample="": D.ask(sock, {"op": "translate", "text": text, "sample": sample, "asked": asked}) or {}
        short = "Kommst du <morgen>?\n\nJa & nein"
        more = "Wir wollen drei Apfelbäume pflanzen und das alte Beet neben dem Haus erneuern, bevor der Winter kommt."
        door = [D.ask(sock, {"op": "hello"}) or {}, say(short), say(short, sample=short + " " + more), say(short, sample=short + " " + more), say("See you tomorrow at the station, I will bring the plan for the garden."),
                D.ask(sock, {"op": "never", "language": "de"}) or {}, say(short, sample=short + " " + more)]
    open(os.path.join(profile, "door-asked"), "w").close()
    D.until(lambda: stage("done"), 90)
    try: os.kill(tb.pid, signal.SIGTERM); tb.wait(15)
    except Exception: os.killpg(tb.pid, signal.SIGKILL)
    try: r = json.load(open(path))
    except (OSError, ValueError): print(open(os.path.join(root, "thunderbird.log")).read()[-3000:]); sys.exit("no result")
    print(json.dumps(r, indent=1, ensure_ascii=False))
    bad = []
    def check(name, ok, got=None):
        print(("ok   " if ok else "FAIL ") + name + ("" if ok else f"   got: {got}"))
        if not ok: bad.append(name)
    L = lambda k: (r.get(k) or {}).get("line") or {}
    check("ran without an error", not r["errors"] and not r.get("console"), [r["errors"], r.get("console")])
    check("the engine's switch is on, the person's languages are read", r.get("engineSwitch") is True and "en" in [x.split("-")[0] for x in r.get("own", [])], [r.get("engineSwitch"), r.get("own")])
    g = r.get("german", {})
    check("a German mail is translated into the person's language at once", g.get("asked") == ["de>en"] and g.get("text", "").startswith("LIEBE FREUNDE"), g)
    check("the line says so, with the way back and Never", L("german").get("hidden") is False and "German" in L("german").get("text", "") and L("german").get("act") == "Show original" and L("german").get("never") == "Never translate German", L("german"))
    check("Thunderbird's own header block inside the mail is not touched", g.get("headers", "").startswith("Subject: Gartenplan") or g.get("headers") == "(none)", [g.get("headers"), g.get("html")])
    check("the mail's own markup is kept (the link)", g.get("link") == "https://example.invalid/plan", g.get("link"))
    check("Show original gives the mail as it came", r.get("original", {}).get("text", "").startswith("Liebe Freunde") and L("original").get("act") == "Show translation", r.get("original"))
    check("Show translation gives it back without translating twice", r.get("again", {}).get("text", "").startswith("LIEBE") and r["again"].get("asked") == 1, r.get("again"))
    check("a mail in the person's language: no line, untouched", L("english").get("hidden") is True and r["english"]["text"].startswith("Dear friends") and r["english"]["asked"] == 1, r.get("english"))
    check("too few words to tell: left alone", L("short").get("hidden") is True and r["short"]["text"] == "Ja, gut.", r.get("short"))
    f = r.get("french", {})
    check("a plain-text French mail is translated, its paragraphs kept", f.get("asked") == "fr>en" and f.get("text", "").startswith("BONJOUR") and f.get("blank") == 2, f)
    check("set to offer: the line offers, nothing is done", L("ask").get("act") == "Translate to English" and r["ask"]["text"].startswith("Liebe") and r["ask"]["asked"] == 0, r.get("ask"))
    check("asked: translated", r.get("asked", {}).get("text", "").startswith("LIEBE") and L("asked").get("act") == "Show original", r.get("asked"))
    n = r.get("never", {})
    check("Never translate German: the original back, the language kept", n.get("text", "").startswith("Liebe") and n.get("pref") == "de" and L("never").get("hidden") is True, n)
    check("the next German mail is left alone", L("neverAfter").get("hidden") is True and r["neverAfter"]["text"].startswith("Liebe"), r.get("neverAfter"))
    check("off: nothing is translated", L("off").get("hidden") is True and r["off"]["text"].startswith("Bonjour"), r.get("off"))
    m = r.get("menu") or {}
    check("the mail's menu has \"Translate this mail\" on any mail", m.get("exists") is True and m.get("hidden") is False and m.get("label") == "Translate this mail", m)
    ma = r.get("menuAsked") or {}
    check("asked from the menu: translated even in a language set to never, and the menu then offers the original",
          ma.get("text", "").startswith("LIEBE") and (ma.get("line") or {}).get("act") == "Show original" and ma.get("label") == "Show the original", ma)
    check("the real translator's code loads in the mail engine", r.get("module") == "function", r.get("module"))
    check("the real plan, from the list: German → English, English left", (r.get("plan") or {}) == {"from": "de", "to": "en"} and r.get("planOwn") is None, [r.get("plan"), r.get("planOwn")])
    fl = r.get("files") if isinstance(r.get("files"), dict) else {}
    check("a language file is fetched once, checked against the list, kept", fl.get("first") == "remote_match" and fl.get("bytes") == 11 and fl.get("second") == "cache_match" and fl.get("kept") is True and hits.count("/good.bin") == 1, [r.get("files"), hits])
    check("a file that is not the one listed is refused and not kept", "not the one Mozilla lists" in fl.get("refused", "") and fl.get("badKept") is False, r.get("files"))
    check("the list of languages is read from the server named (and narrows to a pair)", fl.get("list") == 12 and fl.get("filtered") == 3, r.get("files"))
    check("nothing else was asked of any server by the translator", set(hits) <= {"/good.bin", "/bad.bin", "/lists/translations-models-v2/records", "/lists/translations-wasm-v2/records"} and hits.count("/lists/translations-models-v2/records") == 1, hits)
    check("the engine's own process starts", r.get("process") == "started", r.get("process"))
    check("the family's door was reached", len(door) == 7 and {"translate", "never"} <= set(door[0].get("offers", [])), door)
    if len(door) == 7:
        check("one message too short to tell is left alone", door[1].get("state") == "none", door[1])
        check("told from its sender's other messages it is translated, its lines and signs kept", door[2].get("state") == "done" and door[2].get("text") == "KOMMST DU <MORGEN>?\n\nJA & NEIN"
              and door[2].get("fromName") == "German" and door[2].get("toName") == "English", door[2])
        check("asked twice, translated once", door[3].get("text") == door[2].get("text") and (r.get("door") or {}).get("made") == 1, [door[3], r.get("door")])
        check("a message in the person's language is left alone", door[4].get("state") == "none", door[4])
        check("never German, said in eumessages, is eumail's own rule", door[5].get("ok") is True and door[6].get("state") == "none" and (r.get("door") or {}).get("never") == "de", [door[5], door[6], r.get("door")])
    print("PASSED" if not bad else f"FAILED: {bad}")
    if not bad: shutil.rmtree(root, ignore_errors=True)
    else: print("     logs:", root)
    sys.exit(1 if bad else 0)

if __name__ == "__main__": main()
