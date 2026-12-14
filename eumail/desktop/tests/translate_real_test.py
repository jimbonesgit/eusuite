#!/usr/bin/env python3
"""ONE real translation in eumail desktop, on a COPY of the engine with a throwaway HOME and profile.

    python3 eumail/desktop/tests/translate_real_test.py <thunderbird folder>

UNLIKE EVERY OTHER TEST THIS ONE ASKS MOZILLA: the two lists (firefox.settings.services.mozilla.com) and the
files of one language pair, German → English, plus the translator itself (some tens of MB, from Mozilla's file
server). Run it by hand, rarely, and only with Jim's word (given 2026-12-07 for one run). French is set to
"never", so only the one pair is fetched.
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
    with open(os.path.join(app, "layer", "eumail.cfg"), "a") as f: f.write(open(os.path.join(HERE, "translate_real_selftest.js")).read())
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
    prefs = dict(D.PREFS); prefs.update({"eumail.conversation": False, "eumail.translate": "auto", "eumail.translate.never": "fr", "intl.accept_languages": "en-US, en", "intl.locale.requested": "en-US",
        "services.settings.server": "data:,#remote-settings-dummy/v1", "mailnews.database.global.indexer.enabled": False})
    with open(os.path.join(profile, "user.js"), "w") as f:
        for k, v in prefs.items(): f.write(f"user_pref({json.dumps(k)}, {json.dumps(v)});\n")
    log = open(os.path.join(root, "thunderbird.log"), "w")
    tb = subprocess.Popen([os.path.join(home, ".local/bin/eumail"), "--headless"], env=env, stdout=log, stderr=log, start_new_session=True)
    path = os.path.join(profile, "eumail-test-translate.json")
    def done():
        try: return json.load(open(path)).get("stage") == "done"
        except (OSError, ValueError): return False
    D.until(done, 600)
    try: os.kill(tb.pid, signal.SIGTERM); tb.wait(15)
    except Exception: os.killpg(tb.pid, signal.SIGKILL)
    try: r = json.load(open(path))
    except (OSError, ValueError): print(open(os.path.join(root, "thunderbird.log")).read()[-3000:]); print("logs:", root); sys.exit("no result")
    print(json.dumps(r, indent=1, ensure_ascii=False))
    print("logs and the kept files:", root)

if __name__ == "__main__": main()
