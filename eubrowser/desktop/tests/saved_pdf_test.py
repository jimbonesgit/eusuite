#!/usr/bin/env python3
"""A PDF a lent app hands over as a file (eumail's attachment while it is a tab of eubrowser; Jim, 2026-12-08),
in a real (headless) Firefox: EubrowserTabs.sys.mjs openSaved.

Lays the layer onto a COPY of the installed engine with a temporary profile and a temporary downloads folder (your
eubrowser, its profile and your Downloads are never touched). Nothing is fetched from anywhere.

    python3 eubrowser/desktop/tests/saved_pdf_test.py [--engine DIR] [--keep]
"""
import argparse, json, os, shutil, subprocess, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
LAYER = os.path.join(HERE, "..", "layer")
PDF = (b"%PDF-1.4\n1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj\n2 0 obj<</Type/Pages/Kids[3 0 R]/Count 1>>endobj\n"
       b"3 0 obj<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 200]>>endobj\ntrailer<</Root 1 0 R>>\n%%EOF\n")

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--engine", default=os.path.expanduser("~/.local/share/eubrowser/firefox"))
    ap.add_argument("--keep", action="store_true")
    a = ap.parse_args()
    # copies left by earlier runs (each ~350 MB, in memory where /tmp is): those over two hours old go
    for _old in __import__("glob").glob(os.path.join(tempfile.gettempdir(), "eubrowser-savedpdf-test-*")):
        if __import__("time").time() - os.path.getmtime(_old) > 7200: __import__("shutil").rmtree(_old, ignore_errors=True)
    work = tempfile.mkdtemp(prefix="eubrowser-savedpdf-test-")
    try:
        engine = os.path.join(work, "firefox")
        shutil.copytree(a.engine, engine, symlinks=True)
        # an engine update the install has staged and not yet applied would be applied by the COPY at its start, and
        # replace the folder (this test's module and cfg with it): the copy runs the engine as it stands
        for name in ("updated", "updates", "active-update.xml"):
            x = os.path.join(engine, name)
            if os.path.isdir(x): shutil.rmtree(x, ignore_errors=True)
            elif os.path.exists(x): os.remove(x)
        shutil.copy(os.path.join(LAYER, "autoconfig.js"), os.path.join(engine, "defaults", "pref", "autoconfig.js"))
        # the layer's module folders, as the install lays them: layer/<name>/ → <engine>/eubrowser-<name>/
        for name in os.listdir(LAYER):
            src = os.path.join(LAYER, name)
            if os.path.isdir(src):
                shutil.copytree(src, os.path.join(engine, "eubrowser-" + name), dirs_exist_ok=True)
        shutil.copy(os.path.join(HERE, "SavedPdfSelfTest.sys.mjs"), os.path.join(engine, "eubrowser-tabs"))
        shutil.copy(os.path.join(HERE, "..", "..", "..", "scripts", "mozilla", "EuPdfSignatures.sys.mjs"), os.path.join(engine, "eubrowser-tabs"))
        shutil.copy(os.path.join(HERE, "..", "..", "..", "scripts", "mozilla", "EuTones.sys.mjs"), os.path.join(engine, "eubrowser-tabs"))
        shutil.copy(os.path.join(HERE, "..", "..", "..", "eu-look", "web", "eu-tide.js"), os.path.join(engine, "eubrowser-tabs", "eu-tide.mjs"))
        cfg = open(os.path.join(LAYER, "eubrowser.cfg")).read() + """
// TEST ONLY (saved_pdf_test.py, on a copy of the engine).
(function () {
  try {
    var r = getenv("EUBROWSER_SAVED_PDF_SELFTEST");
    if (r) ChromeUtils.importESModule("resource://eubrowser-tabs/SavedPdfSelfTest.sys.mjs").start(r);
  } catch (e) { Components.utils.reportError(e); }
})();
"""
        open(os.path.join(engine, "eubrowser.cfg"), "w").write(cfg)
        d = os.path.join(work, "files"); os.makedirs(os.path.join(d, "in")); os.makedirs(os.path.join(d, "downloads"))
        open(os.path.join(d, "in", "letter.bin"), "wb").write(PDF)
        open(os.path.join(d, "in", "not-a-pdf.pdf"), "wb").write(b"<html>hello</html>")
        os.symlink(os.path.join(d, "in", "letter.bin"), os.path.join(d, "in", "link.pdf"))
        profile = os.path.join(work, "profile"); os.makedirs(profile)
        home = os.path.join(work, "home"); os.makedirs(home)
        # what "the other program" (eumail) already saved: one signature in the shared file
        os.makedirs(os.path.join(home, ".local", "share", "eu"))
        B = "bbbbbbbb-0000-4000-8000-000000000002"
        json.dump({"v": 1, "signatures": {B: {"uuid": B, "description": "Other's", "signatureData": "data-other", "timestamp": 3}}, "gone": {}},
                  open(os.path.join(home, ".local", "share", "eu", "pdf-signatures.json"), "w"))
        with open(os.path.join(profile, "user.js"), "w") as f:
            for k, v in [("browser.download.dir", json.dumps(os.path.join(d, "downloads"))), ("browser.download.folderList", "2"),
                         ("browser.download.useDownloadDir", "true"),
                         ("browser.aboutwelcome.enabled", "false"), ("browser.startup.upgradeDialog.enabled", "false"),
                         ("trailhead.firstrun.didSeeAboutWelcome", "true"), ("browser.startup.homepage_override.mstone", '"ignore"'),
                         ("startup.homepage_welcome_url", '""'), ("browser.startup.page", "0"),
                         ("messaging-system.rsexperimentloader.enabled", "false"),
                         ("app.update.disabledForTesting", "true"), ("browser.shell.checkDefaultBrowser", "false"),
                         ("browser.search.update", "false"), ("extensions.update.enabled", "false"), ("extensions.getAddons.cache.enabled", "false"),
                         ("network.captive-portal-service.enabled", "false"), ("network.connectivity-service.enabled", "false"),
                         ("browser.safebrowsing.malware.enabled", "false"), ("browser.safebrowsing.phishing.enabled", "false"),
                         ("browser.safebrowsing.downloads.remote.enabled", "false"), ("services.settings.server", '"data:,#remote-settings-dummy/v1"'),
                         ("browser.region.network.url", '""'), ("browser.region.update.enabled", "false"),
                         ("network.dns.disablePrefetch", "true"), ("network.prefetch-next", "false"), ("network.http.speculative-parallel-limit", "0"),
                         ("devtools.console.stdout.chrome", "true")]:
                f.write('user_pref("%s", %s);\n' % (k, v))
        import http.server, threading
        GOT = []
        class Page(http.server.BaseHTTPRequestHandler):
            def do_GET(self):
                GOT.append(self.path)
                body = b"<!doctype html><title>linked</title>ok"
                self.send_response(200); self.send_header("Content-Type", "text/html"); self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)
            def log_message(self, *a): pass
        web = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Page)
        threading.Thread(target=web.serve_forever, daemon=True).start()
        result = os.path.join(work, "result.json")
        run = tempfile.mkdtemp(prefix="eu-", dir=work)
        env = dict(os.environ, EUBROWSER_SAVED_PDF_SELFTEST=result, EUBROWSER_SAVED_PDF_DIR=d, EUBROWSER_SAVED_PDF_PORT=str(web.server_address[1]), MOZ_HEADLESS="1", HOME=home, XDG_RUNTIME_DIR=run,
                   XDG_DATA_HOME=home + "/.local/share", XDG_CONFIG_HOME=home + "/.config", XDG_CACHE_HOME=home + "/.cache")
        for k in ("EUBROWSER_LAUNCHER", "DBUS_SESSION_BUS_ADDRESS", "DISPLAY", "WAYLAND_DISPLAY"): env.pop(k, None)
        p = subprocess.run([os.path.join(engine, "firefox"), "--headless", "--no-remote", "--profile", profile],
                           env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=300)
        if not os.path.exists(result):
            print(p.stdout.decode(errors="replace")[-4000:]); raise SystemExit("no result: Firefox's output above")
        r = json.load(open(result))
        if "error" in r: print(r["error"]); raise SystemExit(1)
        failures = []
        def check(ok, what):
            print(("  ok   " if ok else "  FAIL ") + what)
            if not ok: failures.append(what)
        check(r.get("took") is True, "a PDF handed over as a file is taken")
        check(r.get("saved") is True and r.get("same") is True, "it is saved whole in the browser's downloads folder, under the name given")
        check(r.get("downloads") == ["Letter from Anna.pdf"], "and is in the browser's list of downloads (%s)" % r.get("downloads"))
        check(r.get("tabs") == 1 and r.get("chosen") is True and r.get("after") is True, "it opens as one new tab, chosen, right after the lent app's (%s)" % r.get("tabs"))
        check(str(r.get("tabUrl", "")).startswith("file://") and "/downloads/Letter%20from%20Anna.pdf" in str(r.get("tabUrl")), "the tab shows the saved copy, not the file handed over (%s)" % r.get("tabUrl"))
        check(r.get("contentType") == "application/pdf", "in the browser's own PDF reader (%s)" % r.get("contentType"))
        L, T = r.get("link") or {}, r.get("typed") or {}
        check(L.get("tabs") == 1 and L.get("pdfStays") is True and "/linked" in str(L.get("newUrl")) and L.get("chosen") is True and L.get("after") is True,
              "a link in the PDF opens as a tab of its own right after it, chosen, and the PDF stays (%s)" % L)
        check(GOT.count("/linked") == 1, "the linked page is fetched once (%s)" % GOT)
        check(T.get("tabs") == 0 and "/typed" in str(T.get("url")), "an address typed in the PDF's tab loads there (%s)" % T)
        check(r.get("tookAgain") is True and len(r.get("downloadsAgain") or []) == 2 and len(set(r.get("downloadsAgain") or [])) == 2, "handed over again: a second file beside the first (%s)" % r.get("downloadsAgain"))
        check(r.get("refused") == [False] * 5 and r.get("downloadsAfterRefused") == 2, "refused, and nothing saved: not a PDF inside, a link to a file, a folder, nothing there, no path (%s)" % r.get("refused"))
        check(r.get("fileLinkRefused") is True, "a link to a file is still not opened by the word for links")
        check(r.get("noMembers") is False, "no tab of the lent app here: not taken")
        g = r.get("sign") or {}
        check(str(g.get("path", "")).startswith(home), "signatures: the shared file is under the test's own home (%s)" % g.get("path"))
        check(g.get("hereAfterFirst") == ["Mine", "Other's"], "one saved in the other program is in this reader (%s)" % g.get("hereAfterFirst"))
        check(g.get("fileAfterFirst") == ["Mine", "Other's"] and g.get("mode") == 0o600, "one saved here is in the shared file, which only the person can read (%s, %o)" % (g.get("fileAfterFirst"), g.get("mode") or 0))
        check(g.get("fileAfterDelete") == ["Other's"] and g.get("goneListed") == ["aaaaaaaa-0000-4000-8000-000000000001"], "one removed here is removed from the file and listed as gone (%s)" % g.get("fileAfterDelete"))
        check(g.get("hereAfterOther") == ["Third"], "one removed in the other program is removed here, a new one of the other's arrives, a malformed entry is ignored (%s)" % g.get("hereAfterOther"))
        check(g.get("quiet") is True, "a pass with nothing new changes nothing")
        check(g.get("off") is True, "switched off: a signature saved here stays here")
        t = r.get("tones") or {}
        check(bool(t) and t.get("ours") in t.get("want", []) and t.get("plain") in ([20, 17, 14], [245, 239, 230]), "eubrowser's own pages take the hour's tone, and the plain one when switched off (%s)" % t)
        check(t.get("web") == [255, 0, 0], "a page of the web is given none of it (%s)" % t.get("web"))
        check(t.get("answer") is True and t.get("file") == "off" and t.get("back") is True, "eumeter's switch for every app turns it, and it is kept where theirs are (%s)" % t)
        print("PASS" if not failures else "FAILED: %d" % len(failures))
        sys.exit(1 if failures else 0)
    finally:
        if not a.keep: shutil.rmtree(work, ignore_errors=True)
        else: print("kept:", work)

if __name__ == "__main__":
    main()
