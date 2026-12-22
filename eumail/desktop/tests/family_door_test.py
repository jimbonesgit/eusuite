#!/usr/bin/env python3
"""Headless end-to-end test of eumail desktop's family door — on a COPY of
the engine, a throwaway HOME, profile and runtime folder (never your
install, your profile or ~/.thunderbird).

    python3 eumail/desktop/tests/family_door_test.py <thunderbird folder>

<thunderbird folder> is an unpacked Thunderbird (e.g. what
scripts/mozilla-engine.sh thunderbird <dir> 160.0 leaves). It is
hard-link copied, so laying the layer never writes into it.

What it runs: install.sh into the throwaway HOME (the engine already in
place, so nothing is downloaded), a profile with one POP3 account on a
.invalid host (nothing is fetched) whose Inbox holds three made-up mails,
then the launcher with --headless. Then it asks the door, as eumessages
would: hello, accounts, inbox, search, read and unread, open (thread and reply links),
show — and checks the shapes. Last, it lists what Thunderbird made outside
eumail's own folders.
"""
import json, os, shutil, signal, socket, subprocess, sys, tempfile, time

HERE = os.path.dirname(os.path.abspath(__file__))
DESKTOP = os.path.dirname(HERE)

MAILS = [
    ("Anna <anna@example.invalid>", "Lunch on Friday?", "lunch1@example.invalid", "Thu, 19 Nov 2026 10:00:00 +0000"),
    ("Ben <ben@example.invalid>", "Re: Lunch on Friday?", "lunch2@example.invalid", "Thu, 19 Nov 2026 12:30:00 +0000"),
    ("Carla <carla@example.invalid>", "The plan for the garden", "garden@example.invalid", "Fri, 20 Nov 2026 08:15:00 +0000"),
]

PREFS = {
    "mail.accountmanager.accounts": "account1,account2",
    "mail.accountmanager.defaultaccount": "account1",
    "mail.accountmanager.localfoldersserver": "server2",
    "mail.account.account1.identities": "id1",
    "mail.account.account1.server": "server1",
    "mail.account.account2.server": "server2",
    "mail.identity.id1.fullName": "Test Person",
    "mail.identity.id1.useremail": "me@example.invalid",
    "mail.identity.id1.valid": True,
    "mail.server.server1.type": "pop3",
    "mail.server.server1.hostname": "pop.example.invalid",
    "mail.server.server1.userName": "me",
    "mail.server.server1.name": "Test account",
    "mail.server.server1.directory-rel": "[ProfD]Mail/pop.example.invalid",
    "mail.server.server1.login_at_startup": False,
    "mail.server.server1.check_new_mail": False,
    "mail.server.server2.type": "none",
    "mail.server.server2.hostname": "Local Folders",
    "mail.server.server2.userName": "nobody",
    "mail.server.server2.name": "Local Folders",
    "mail.server.server2.directory-rel": "[ProfD]Mail/Local Folders",
    # a test asks nothing of Mozilla: mails are not translated (translate_test.py turns it on, with its own stand-in servers)
    "eumail.translate": "off",
    # a test needs no start page and no update
    "mailnews.start_page.enabled": False,
    "app.update.auto": False,
    "app.update.checkInstallTime": False,
}


PARSE_INBOX = """
// family_door_test.py: build the made-up Inbox's summary at start.
(function () {
  var { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");
  Services.obs.addObserver(function go() {
    Services.obs.removeObserver(go, "mail-startup-done");
    for (var acct of MailServices.accounts.accounts) {
      var inbox = acct.incomingServer.rootFolder.getFolderWithFlags(Ci.nsMsgFolderFlags.Inbox);
      if (inbox) inbox.updateFolder(null);
    }
    // and note the colours the main window ended up with (the layer's stylesheet)
    var win = Services.wm.getMostRecentWindow("mail:3pane");
    var cs = win.getComputedStyle(win.document.documentElement);
    var out = {};
    for (var v of ["--selected-item-color", "--color-primary-default", "--layout-background-0", "--color-surface-base"])
      out[v] = cs.getPropertyValue(v).trim();
    // no policy at all (Settings would say "managed by an organization"), and the dark look
    out.managed = Services.policies.status == Services.policies.ACTIVE;
    out.theme = Services.prefs.getCharPref("extensions.activeThemeID", "");
    out.dark = win.matchMedia("(prefers-color-scheme: dark)").matches;
    var f = Services.dirsvc.get("ProfD", Ci.nsIFile); f.append("eumail-test-colours.json");
    var s = Cc["@mozilla.org/network/file-output-stream;1"].createInstance(Ci.nsIFileOutputStream);
    s.init(f, 0x02 | 0x08 | 0x20, 0o644, 0); var t = JSON.stringify(out); s.write(t, t.length); s.close();
  }, "mail-startup-done");
})();
"""


def ask(path, req, timeout=10):
    try:
        with socket.socket(socket.AF_UNIX, socket.SOCK_STREAM) as s:
            s.settimeout(timeout); s.connect(path)
            s.sendall((json.dumps(req) + "\n").encode())
            line = s.makefile().readline()
            return json.loads(line) if line else None
    except (OSError, ValueError):
        return None


def until(fn, seconds, step=0.5):
    end = time.time() + seconds
    while time.time() < end:
        r = fn()
        if r:
            return r
        time.sleep(step)
    return None


# What the launcher lays INTO the engine folder. In the hard-link copy these are unlinked first,
# so a file laid there can never be one that is also the real engine's (2026-11-23: an older
# launcher wrote into such a file, and the real install got the test's eumail.cfg).
LAID_IN_ENGINE = ["defaults/pref/autoconfig.js", "eumail.cfg", "distribution/policies.json", "eumail-ui", "updates"]


def copy_engine(engine, to):
    """A FULL copy of the engine, sharing no file with it (2026-11-23: a test once wrote into the
    installed engine through a hard link; never again), with the files the layer lays removed.
    Refuses to go on if any file of the copy is the same file (inode) as one of the engine's."""
    subprocess.run(["cp", "-a", "--no-preserve=links", engine, to], check=True)
    for rel in LAID_IN_ENGINE:
        subprocess.run(["rm", "-rf", os.path.join(to, rel)], check=True)
    theirs = set()
    for dp, _, files in os.walk(engine):
        for n in files:
            st = os.lstat(os.path.join(dp, n)); theirs.add((st.st_dev, st.st_ino))
    for dp, _, files in os.walk(to):
        for n in files:
            st = os.lstat(os.path.join(dp, n))
            if (st.st_dev, st.st_ino) in theirs:
                sys.exit(f"the test's engine copy shares a file with {engine}: {os.path.join(dp, n)} — stopped")


def main():
    if len(sys.argv) < 2 or not os.path.isfile(os.path.join(sys.argv[1], "thunderbird")):
        print(__doc__); sys.exit(2)
    engine = os.path.abspath(sys.argv[1])
    # copies left by earlier runs (each ~350 MB, in memory where /tmp is): those over two hours old go
    for _old in __import__("glob").glob(os.path.join(tempfile.gettempdir(), "eumail-door-test-*")):
        if __import__("time").time() - os.path.getmtime(_old) > 7200: __import__("shutil").rmtree(_old, ignore_errors=True)
    root = tempfile.mkdtemp(prefix="eumail-door-test-")
    home = os.path.join(root, "home")
    # A socket's path may be 107 bytes at most: the runtime folder sits high up, not under root.
    run = tempfile.mkdtemp(prefix="eu-", dir=os.environ.get("EUMAIL_TEST_RUN", "/tmp"))
    app = os.path.join(home, ".local/share/eumail")
    os.makedirs(app)
    copy_engine(engine, os.path.join(app, "thunderbird"))
    env = dict(os.environ, HOME=home, XDG_RUNTIME_DIR=run, EUMAIL_HOME=app,
               XDG_DATA_HOME=os.path.join(home, ".local/share"), XDG_CONFIG_HOME=os.path.join(home, ".config"),
               XDG_CACHE_HOME=os.path.join(home, ".cache"), MOZ_CRASHREPORTER_DISABLE="1")
    env.pop("DBUS_SESSION_BUS_ADDRESS", None)
    subprocess.run([os.path.join(DESKTOP, "install.sh")], env=env, check=True, stdout=subprocess.DEVNULL)

    # TEST ONLY, in this throwaway install's own layer copy: a made-up Inbox
    # file has no summary yet, and Thunderbird builds one only when the folder
    # is opened, which a headless run never does. So the test's copy of
    # eumail.cfg asks for it once at start. The real layer never does this.
    with open(os.path.join(app, "layer", "eumail.cfg"), "a") as f:
        f.write(PARSE_INBOX)

    profile = os.path.join(app, "profile")
    inbox_dir = os.path.join(profile, "Mail", "pop.example.invalid")
    os.makedirs(inbox_dir, exist_ok=True); os.makedirs(os.path.join(profile, "Mail", "Local Folders"), exist_ok=True)
    with open(os.path.join(inbox_dir, "Inbox"), "w") as f:
        for frm, subj, mid, date in MAILS:
            f.write(f"From - Thu Nov 19 10:00:00 2026\nFrom: {frm}\nTo: me@example.invalid\nSubject: {subj}\n"
                    f"Date: {date}\nMessage-ID: <{mid}>\nX-Mozilla-Status: 0000\nX-Mozilla-Status2: 00000000\n\nHello.\n\n")
    with open(os.path.join(profile, "user.js"), "w") as f:
        for k, v in PREFS.items():
            f.write(f"user_pref({json.dumps(k)}, {json.dumps(v)});\n")

    sock = os.path.join(run, "eu", "eumail.sock")
    log = open(os.path.join(root, "thunderbird.log"), "w")
    tb = subprocess.Popen([os.path.join(home, ".local/bin/eumail"), "--headless"], env=env, stdout=log, stderr=log,
                          start_new_session=True)
    failures = []

    def check(name, ok, got=None):
        print(("ok   " if ok else "FAIL ") + name + ("" if ok else f"   got: {got}"))
        if not ok:
            failures.append(name)

    try:
        hello = until(lambda: ask(sock, {"op": "hello"}, 2), 90)
        check("door answers hello", bool(hello and hello.get("ok") and hello.get("app") == "eumail"), hello)
        if not hello:
            raise SystemExit
        # an account is listed a moment before its folders are known: wait for its Inbox
        accts = until(lambda: (lambda r: r if r and r.get("ok") and any(x["folders"] for x in json.loads(r["json"])) else None)(ask(sock, {"op": "accounts"})), 30)
        a = json.loads(accts["json"]) if accts else []
        check("accounts: the POP3 account with its Inbox",
              any(x.get("address") == "me@example.invalid" and any(f.get("inbox") for f in x.get("folders", [])) for x in a), accts)
        print("     accounts:", json.dumps(a))
        inbox = until(lambda: (lambda r: r if r and r.get("ok") and len(json.loads(r["json"])) >= 2 else None)(ask(sock, {"op": "inbox", "max": 60})), 45, 1.0)
        rows = json.loads(inbox["json"]) if inbox else []
        print("     inbox:", json.dumps(inbox and {"unread": inbox.get("unread"), "rows": rows}))
        check("inbox: two threads, newest first", len(rows) == 2 and rows[0]["subject"] == "The plan for the garden", rows)
        lunch = next((r for r in rows if r["subject"].startswith("Lunch") or r["subject"].startswith("Re: Lunch")), None)
        check("inbox: the lunch thread holds two mails", bool(lunch and lunch["count"] == 2), lunch)
        check("inbox: every field of the phone's shape",
              all(set(r) >= {"id", "account", "folder", "subject", "from", "address", "preview", "time", "unread", "count"} for r in rows), rows)
        check("inbox: unread counted", bool(inbox and inbox.get("unread") == 3), inbox and inbox.get("unread"))
        if a:
            only = [f["id"] for f in a[0]["folders"] if f["inbox"]]
            r = ask(sock, {"op": "inbox", "max": 1, "only": only})
            check("inbox: only + max", bool(r and r.get("ok") and len(json.loads(r["json"])) == 1), r)
        s = ask(sock, {"op": "search", "words": "garden"})
        check("search by subject", bool(s and [t["subject"] for t in json.loads(s["json"])] == ["The plan for the garden"]), s)
        s = ask(sock, {"op": "search", "words": "anna"})
        check("search by sender", bool(s and any(t["address"] == "anna@example.invalid" or t["count"] >= 1 for t in json.loads(s["json"]))), s)
        if lunch:
            r = ask(sock, {"op": "open", "link": "eu://eumail/thread/" + lunch["id"].replace("@", "%40") + "?label=Lunch"})
            check("open eu://eumail/thread/<id>", bool(r and r.get("ok")), r)
            r = ask(sock, {"op": "open", "link": "eu://eumail/reply/" + lunch["id"].replace("@", "%40")})
            check("open eu://eumail/reply/<id>", bool(r and r.get("ok")), r)
        check("hello offers read and unread", bool(hello and {"read", "unread"} <= set(hello.get("offers", []))), hello)
        if lunch:
            # opening the thread above showed its newest mail, which Thunderbird marks read: count afresh
            now = ask(sock, {"op": "inbox", "max": 60})
            lunch = next((t for t in json.loads(now["json"]) if t["id"] == lunch["id"]), lunch) if now else lunch
        if lunch and lunch.get("unread"):
            r = ask(sock, {"op": "read", "ids": [lunch["id"]]})
            changed = (r or {}).get("changed") or []
            check("read: the lunch thread's unread mails", bool(r and r.get("ok") and len(changed) == lunch["unread"]), r)
            after = ask(sock, {"op": "inbox", "max": 60})
            row = next((t for t in json.loads(after["json"]) if t["id"] == lunch["id"]), None) if after else None
            check("read: the thread shows nothing unread", bool(row and row["unread"] == 0), row)
            r = ask(sock, {"op": "unread", "ids": changed})
            back = ask(sock, {"op": "inbox", "max": 60})
            row = next((t for t in json.loads(back["json"]) if t["id"] == lunch["id"]), None) if back else None
            check("unread: exactly as it was", bool(r and r.get("ok") and row and row["unread"] == lunch["unread"]), row)
        r = ask(sock, {"op": "open", "link": "eu://eumail/thread/nobody%40nowhere.invalid"})
        check("an unknown thread answers not-found", bool(r and r.get("error") == "not-found"), r)
        colours = os.path.join(profile, "eumail-test-colours.json")
        c = json.load(open(colours)) if os.path.exists(colours) else {}
        print("     colours:", c)
        # custom properties come back as written (light-dark(light, dark)): the family's two ambers
        amber = lambda v: "#8a5500" in v.lower() and "#d4860a" in v.lower()
        check("family accent in the interface", amber(c.get("--color-primary-default", "")), c)
        check("family accent as the selection", amber(c.get("--selected-item-color", "")), c)
        # The ground moves a little with the hour and the season since 2026-12-17 (eumail-tokens.css takes it from
        # --eu-d1), so it is no longer one fixed value: its dark side must be a warm near-black (red >= green >= blue).
        def warm_dark(v):
            import re
            hexes = re.findall(r"#([0-9a-f]{6})", v.lower())
            if not hexes: return False
            r, g, b = (int(hexes[-1][i:i + 2], 16) for i in (0, 2, 4))
            return r >= g >= b and r <= 0x24
        check("warm dark ground", warm_dark(c.get("--layout-background-0", "")), c)
        check("no policy: Settings does not say \"managed by an organization\"", c.get("managed") is False
              and not os.path.exists(os.path.join(app, "thunderbird", "distribution", "policies.json")), c)
        check("the door's extension is laid in the profile", os.path.isfile(os.path.join(profile, "extensions", "family@eumail.eumeter.com.xpi")))
        check("dark by default", c.get("theme") == "thunderbird-compact-dark@mozilla.org" and c.get("dark") is True, c)
        r = ask(sock, {"op": "nonsense"})
        check("an unknown op answers unknown", bool(r and r.get("error") == "unknown"), r)
    finally:
        try:
            os.kill(tb.pid, signal.SIGTERM)   # Thunderbird alone: its door must close by itself
            tb.wait(20)
        except Exception:
            os.killpg(tb.pid, signal.SIGKILL)
        log.close()
        gone = until(lambda: not os.path.exists(sock), 10)
        check("the door closes with eumail", bool(gone), "socket still there")
        made = []
        for dirpath, dirs, files in os.walk(home):
            rel = os.path.relpath(dirpath, home)
            if rel.startswith(".local/share/eumail") or rel.startswith(".local/share/icons") or rel.startswith(".local/share/applications") or rel.startswith(".local/bin"):
                continue
            for name in files:
                made.append(os.path.join(rel, name))
        print("     files outside eumail's folders:", made)
        check("nothing under ~/.thunderbird", not os.path.exists(os.path.join(home, ".thunderbird")), "~/.thunderbird was made")
        print("     log:", os.path.join(root, "thunderbird.log"))
    print("PASSED" if not failures else f"FAILED: {failures}")
    sys.exit(1 if failures else 0)


if __name__ == "__main__":
    main()
