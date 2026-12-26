#!/usr/bin/env python3
"""A PDF of the person's own, opened in eubrowser's reader where it lies (euview's "Open in eubrowser's reader"; Jim,
2026-12-24; docs/EUVIEW.md "PDFs: one reader for the family", step 2), in a real (headless) Firefox:
EubrowserTabs.sys.mjs openOwn, asked at the family's door (EubrowserFamily.sys.mjs `pdf {path}`) with the very line
euview-desktop says (BrowserReader.request; its DeskLogicTest holds that line).

Lays the layer onto a COPY of the installed engine with a temporary profile, home, socket folder and downloads folder
(your eubrowser, its profile, its door and your files are never touched). Nothing is fetched from anywhere.

    python3 eubrowser/desktop/tests/own_pdf_test.py [--engine DIR] [--keep]
"""
import argparse, glob, json, os, shutil, signal, socket, subprocess, sys, tempfile, threading, time
from own_home import start_engine, copy_engine

HERE = os.path.dirname(os.path.abspath(__file__))
LAYER = os.path.join(HERE, "..", "layer")
PDF = (b"%PDF-1.4\n1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj\n2 0 obj<</Type/Pages/Kids[3 0 R]/Count 1>>endobj\n"
       b"3 0 obj<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 200]>>endobj\ntrailer<</Root 1 0 R>>\n%%EOF\n")

def ask(path, o, timeout=20):
    s = socket.socket(socket.AF_UNIX); s.settimeout(timeout); s.connect(path)
    s.sendall((json.dumps(o) + "\n").encode())
    buf = b""
    while not buf.endswith(b"\n"):
        d = s.recv(65536)
        if not d: break
        buf += d
    s.close()
    return json.loads(buf) if buf.strip() else None

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--engine", default=os.path.expanduser("~/.local/share/eubrowser/firefox"))
    ap.add_argument("--keep", action="store_true")
    a = ap.parse_args()
    # copies left by earlier runs (each ~350 MB, in memory where /tmp is): those over two hours old go
    for old in glob.glob(os.path.join(tempfile.gettempdir(), "eubrowser-ownpdf-test-*")):
        if time.time() - os.path.getmtime(old) > 7200: shutil.rmtree(old, ignore_errors=True)
    work = tempfile.mkdtemp(prefix="eubrowser-ownpdf-test-")
    try:
        engine = os.path.join(work, "firefox")
        copy_engine(a.engine, engine)
        shutil.copy(os.path.join(LAYER, "autoconfig.js"), os.path.join(engine, "defaults", "pref", "autoconfig.js"))
        # the layer's module folders, as the install lays them: layer/<name>/ → <engine>/eubrowser-<name>/
        for name in os.listdir(LAYER):
            src = os.path.join(LAYER, name)
            if os.path.isdir(src): shutil.copytree(src, os.path.join(engine, "eubrowser-" + name), dirs_exist_ok=True)
        shutil.copy(os.path.join(HERE, "OwnPdfSelfTest.sys.mjs"), os.path.join(engine, "eubrowser-tabs"))
        for shared in ("EuPdfSignatures.sys.mjs", "EuTones.sys.mjs"):
            shutil.copy(os.path.join(HERE, "..", "..", "..", "scripts", "mozilla", shared), os.path.join(engine, "eubrowser-tabs"))
        shutil.copy(os.path.join(HERE, "..", "..", "..", "eu-look", "web", "eu-tide.js"), os.path.join(engine, "eubrowser-tabs", "eu-tide.mjs"))
        cfg = open(os.path.join(LAYER, "eubrowser.cfg")).read() + """
// TEST ONLY (own_pdf_test.py, on a copy of the engine).
(function () {
  try {
    var r = getenv("EUBROWSER_OWN_PDF_SELFTEST");
    if (r) ChromeUtils.importESModule("resource://eubrowser-tabs/OwnPdfSelfTest.sys.mjs").start(r);
  } catch (e) { Components.utils.reportError(e); }
})();
"""
        open(os.path.join(engine, "eubrowser.cfg"), "w").write(cfg)
        d = os.path.join(work, "files"); os.makedirs(os.path.join(d, "papers")); os.makedirs(os.path.join(d, "downloads"))
        lease = os.path.join(d, "papers", "Made-up lease.pdf")
        open(lease, "wb").write(PDF)
        open(os.path.join(d, "papers", "not-a-pdf.pdf"), "wb").write(b"<html>hello</html>")
        os.symlink(lease, os.path.join(d, "papers", "link.pdf"))
        profile = os.path.join(work, "profile"); os.makedirs(profile)
        home = os.path.join(work, "home"); os.makedirs(home)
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
        result = os.path.join(work, "result.json")
        # (a short path: a socket's name has a limit)
        run = tempfile.mkdtemp(prefix="eu-", dir=work)
        os.makedirs(os.path.join(run, "eu"), mode=0o700)
        door = os.path.join(run, "eu", "eubrowser.sock")
        env = dict(os.environ, EUBROWSER_OWN_PDF_SELFTEST=result, EUBROWSER_OWN_PDF_DIR=d, MOZ_HEADLESS="1", HOME=home, XDG_RUNTIME_DIR=run,
                   XDG_DATA_HOME=home + "/.local/share", XDG_CONFIG_HOME=home + "/.config", XDG_CACHE_HOME=home + "/.cache")
        for k in ("DBUS_SESSION_BUS_ADDRESS", "DISPLAY", "WAYLAND_DISPLAY"): env.pop(k, None)
        # the family's door is only served in a window the launcher started: said so here, naming no real launcher
        env["EUBROWSER_LAUNCHER"] = os.path.join(work, "no-launcher")
        p = start_engine(engine, profile, env, work, wait=False)
        own = {}
        def said(name): open(os.path.join(d, name), "w").write("1")
        def heard(name, secs=60):
            end = time.time() + secs
            while time.time() < end and not os.path.exists(os.path.join(d, name)): time.sleep(0.2)
            return os.path.exists(os.path.join(d, name))
        def drive():
            end = time.time() + 90
            while time.time() < end and not os.path.exists(door): time.sleep(0.3)
            time.sleep(4)      # its first window
            try:
                own["hello"] = ask(door, {"op": "hello"})
                # euview's line, as BrowserReader.request writes it
                own["first"] = ask(door, {"op": "pdf", "path": lease})
                own["second"] = ask(door, {"op": "pdf", "path": lease})
                said("asked")
                if not heard("looked"): raise RuntimeError("the browser never looked")
                own["third"] = ask(door, {"op": "pdf", "path": lease})
                said("again")
                if not heard("looked-again"): raise RuntimeError("the browser never looked again")
                own["refused"] = [ask(door, {"op": "pdf", "path": x}) for x in
                                  (os.path.join(d, "papers", "not-a-pdf.pdf"), os.path.join(d, "papers", "link.pdf"), os.path.join(d, "papers"),
                                   os.path.join(d, "papers", "missing.pdf"), "", "papers/Made-up lease.pdf", "https://example.invalid/x.pdf", 7, None)]
                own["noPath"] = ask(door, {"op": "pdf"})
            except Exception as e: own["error"] = repr(e)
            said("refused")
        threading.Thread(target=drive, daemon=True).start()
        try: out = p.communicate(timeout=240)[0]
        except subprocess.TimeoutExpired:
            os.killpg(p.pid, signal.SIGKILL); out = p.communicate()[0]
        if not os.path.exists(result):
            print(out.decode(errors="replace")[-6000:]); print(own); raise SystemExit("no result: Firefox's output above")
        r = json.load(open(result))
        if "error" in r: print(r["error"]); print(own); raise SystemExit(1)
        failures = []
        def check(ok, what):
            print(("  ok   " if ok else "  FAIL ") + what)
            if not ok: failures.append(what)
        check(own.get("error") is None, "the door answered every ask (%s)" % own.get("error"))
        check("pdf" in ((own.get("hello") or {}).get("offers") or []), "eubrowser's door says it takes a PDF (%s)" % (own.get("hello") or {}).get("offers"))
        check((own.get("first") or {}).get("ok") is True, "euview's line is taken (%s)" % own.get("first"))
        import urllib.parse
        want = "file://" + urllib.parse.quote(lease)
        check(r.get("tabs") == 1 and r.get("urls") == [want] and r.get("chosen") is True,
              "the PDF is one new tab, chosen, showing the file where it lies; asked twice, it is not opened twice (%s, %s)" % (r.get("tabs"), r.get("urls")))
        check(r.get("contentType") == "application/pdf", "in the browser's own PDF reader (%s)" % r.get("contentType"))
        check(r.get("downloads") == 0 and os.listdir(os.path.join(d, "downloads")) == [], "nothing is copied into Downloads, nothing is listed as a download")
        check((own.get("third") or {}).get("ok") is True and r.get("tabsAgain") == 1 and r.get("chosenAgain") is True, "asked again from another tab: the PDF's tab is chosen again, no new one")
        ref = own.get("refused") or []
        check(len(ref) == 9 and all((x or {}).get("ok") is False for x in ref) and (own.get("noPath") or {}).get("ok") is False,
              "refused: not a PDF inside, a link to a file, a folder, nothing there, no path, a path from nowhere, a web address, a number, nothing (%s)" % [(x or {}).get("error") for x in ref])
        check(r.get("tabsAfterRefused") == 1 and r.get("urlsAfterRefused") == [want], "and none of those opened anything (%s)" % r.get("urlsAfterRefused"))
        check(open(lease, "rb").read() == PDF, "the file itself is as it was")
        print("PASS" if not failures else "FAILED: %d" % len(failures))
        sys.exit(1 if failures else 0)
    finally:
        if not a.keep: shutil.rmtree(work, ignore_errors=True)
        else: print("kept:", work)

if __name__ == "__main__":
    main()
