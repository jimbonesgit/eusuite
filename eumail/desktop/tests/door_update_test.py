#!/usr/bin/env python3
"""eumail's door goes from extension 1.3 (the public release of 2026-12-27) to today's on a profile that already has 1.3,
and still answers: headless, on a COPY of the engine, a throwaway HOME and profile (as family_door_test.py; never your install).

    python3 eumail/desktop/tests/door_update_test.py <thunderbird folder> [<commit with the old layer>]

The old layer is taken whole from git (default: as that release has it) and put on by ITS OWN
install.sh, opened by its own launcher and asked. Then, with eumail still open, as an update finds it, today's
install.sh is run: it waits, and is put in place at the next start. Asked again, and once more after another start.
Nothing leaves the machine: the profile is closed as every test of eubrowser's is (own_home.close_profile).
"""
import json, os, re, shutil, signal, subprocess, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); REPO = os.path.abspath(os.path.join(HERE, "..", "..", ".."))
sys.path[:0] = [HERE, os.path.join(REPO, "eubrowser", "desktop", "tests")]
import family_door_test as D
from own_home import close_profile

OLD = "3d19739b"   # eumail for the computer as the public release of 2026-12-27 has it
NEEDS = ["eumail/desktop", "eumail/art", "eubrowser/art", "eumaps/art", "scripts", "eu-look/web"]   # what install.sh reads
bad = []
def check(name, ok, got=None):
    print(("ok   " if ok else "FAIL ") + name + ("" if ok else f"   got: {got}"), flush=True)
    if not ok: bad.append(name)

def main():
    if len(sys.argv) < 2 or not os.path.isfile(os.path.join(sys.argv[1], "thunderbird")): print(__doc__); sys.exit(2)
    old = sys.argv[2] if len(sys.argv) > 2 else OLD
    root = tempfile.mkdtemp(prefix="eumail-doorup-test-"); home = os.path.join(root, "home"); app = os.path.join(home, ".local/share/eumail")
    run = tempfile.mkdtemp(prefix="eu-", dir=os.environ.get("EUMAIL_TEST_RUN", "/tmp"))   # a socket's path may be 107 bytes at most
    was = os.path.join(root, "was"); os.makedirs(was); os.makedirs(app)
    tar = subprocess.run(["git", "-C", REPO, "archive", old] + NEEDS, capture_output=True)
    if tar.returncode: sys.exit("NOT RUN: the old layer is not in this copy's history (%s)" % old)
    subprocess.run(["tar", "-x", "-C", was], input=tar.stdout, check=True)
    D.copy_engine(os.path.abspath(sys.argv[1]), os.path.join(app, "thunderbird"))
    env = dict(os.environ, HOME=home, XDG_RUNTIME_DIR=run, EUMAIL_HOME=app, XDG_DATA_HOME=home + "/.local/share", XDG_CONFIG_HOME=home + "/.config", XDG_STATE_HOME=home + "/.local/state",
               XDG_CACHE_HOME=home + "/.cache", MOZ_CRASHREPORTER_DISABLE="1", LANG="en_US.UTF-8", LANGUAGE="en", EU_FRESH="1")   # EU_FRESH: a package of eumail on this computer is not the test's
    for k in ("DBUS_SESSION_BUS_ADDRESS", "DISPLAY", "WAYLAND_DISPLAY", "LC_ALL", "LC_MESSAGES"): env.pop(k, None)
    install = lambda tree: subprocess.run([os.path.join(tree, "eumail/desktop/install.sh")], env=env, check=True, capture_output=True, text=True).stdout.strip().splitlines()[-1]
    profile = os.path.join(app, "profile"); box = os.path.join(profile, "Mail", "pop.example.invalid")
    os.makedirs(box); os.makedirs(os.path.join(profile, "Mail", "Local Folders"))
    with open(os.path.join(profile, "user.js"), "w") as f:
        for k, v in dict(D.PREFS, **{"services.settings.server": "data:,#remote-settings-dummy/v1", "extensions.update.enabled": False, "extensions.getAddons.cache.enabled": False}).items(): f.write(f"user_pref({json.dumps(k)}, {json.dumps(v)});\n")
    close_profile(profile)
    sock = os.path.join(run, "eu", "eumail.sock"); logs = []

    def start():
        log = open(os.path.join(root, "thunderbird-%d.log" % len(logs)), "w"); logs.append(log)
        return subprocess.Popen([os.path.join(home, ".local/bin/eumail"), "--headless"], env=env, stdout=log, stderr=log, start_new_session=True)
    def end(p):
        try: os.kill(p.pid, signal.SIGTERM); p.wait(30)
        except Exception: os.killpg(p.pid, signal.SIGKILL); p.wait(10)
        D.until(lambda: not os.path.exists(sock), 15)
    def door():
        """What the door itself is, and whether the extension behind it answers (accounts, translate come from there)."""
        hello = D.until(lambda: D.ask(sock, {"op": "hello"}, 2), 90) or {}
        accounts = D.until(lambda: (lambda r: r if r and r.get("ok") else None)(D.ask(sock, {"op": "accounts"})), 30) or {}
        return hello, accounts, D.ask(sock, {"op": "translate", "text": "Hallo", "sample": "", "asked": False}) or {}
    def laid():
        """The door as the engine has it in this profile: (version, on, held for the person's yes)."""
        try: one = [a for a in json.load(open(os.path.join(profile, "extensions.json")))["addons"] if a["id"] == "family@eumail.eumeter.com"][0]
        except (OSError, ValueError, IndexError): return None
        return one["version"], one["active"], bool(one.get("userDisabled")) or not one.get("seen", True)
    version = lambda tree: json.load(open(os.path.join(tree, "eumail/desktop/layer/extension/manifest.json")))["version"]

    p = None
    try:
        print("the old layer (door %s):" % version(was), install(was)); p = start()
        hello, accounts, tr = door()
        check("1. the old door answers, and knows no translating", accounts.get("ok") and "translate" not in hello.get("offers", []) and tr.get("error") == "unknown", [hello, accounts, tr])
        print("today's layer, eumail still open:", install(REPO))
        check("2. it waits for eumail to close", os.path.isfile(os.path.join(app, "next", "eumail-family.xpi")), os.listdir(app))
        check("   and the open one still answers", (D.ask(sock, {"op": "accounts"}) or {}).get("ok"), None)
        end(p); check("   the profile has %s, on" % version(was), laid() and laid()[:2] == (version(was), True), laid())
        for n in ("3. started again with today's layer", "4. and at the start after that"):
            p = start(); hello, accounts, tr = door()
            check(n + ": the door answers", bool(hello.get("ok") and accounts.get("ok") and "me@example.invalid" in accounts.get("json", "")), [hello, accounts])
            check("   and translating is reached behind it", "translate" in hello.get("offers", []) and tr.get("ok") is True and tr.get("state") == "none", [hello, tr])
            end(p); check("   the profile has %s, on, with nothing to confirm" % version(REPO), laid() == (version(REPO), True, False), laid())
    finally:
        if p and p.poll() is None: end(p)
        for l in logs: l.close()
        shutil.rmtree(run, ignore_errors=True)
    if bad:
        for l in logs: print("--", l.name); print("\n".join(x for x in open(l.name, errors="replace").read().splitlines() if re.search("eumail|xtension|rror", x))[-2500:])
        print("FAILED:", bad, "kept:", root)
    else: print("PASSED"); shutil.rmtree(root, ignore_errors=True)
    sys.exit(1 if bad else 0)

if __name__ == "__main__": main()
