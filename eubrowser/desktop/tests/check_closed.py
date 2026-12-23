#!/usr/bin/env python3
"""Fails if a test starts the engine in a way that could reach anyone outside this computer (docs/TESTS.md).

    python3 eubrowser/desktop/tests/check_closed.py

Reads the test files of eubrowser's and eutube's desktop (eutube runs on eubrowser's engine); starts nothing. A
test's copy of the engine is made by own_home.copy_engine (no staged update comes along) and started by
own_home.start_engine (a home of its own, a profile closed by no_way_out); a test that starts it through a launcher
of ours closes the profile itself with own_home.close_profile or eutube's standin.CLOSED, which holds the same list.
Why this is not left to each test: see own_home.no_way_out.
"""
import os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__)); REPO = os.path.realpath(os.path.join(HERE, "..", "..", ".."))
FOLDERS = ["eubrowser/desktop/tests", "eutube/desktop/tests"]
SKIP = {"own_home.py", "check_closed.py"}
MUST_HOLD = ["network.proxy.type", "network.proxy.no_proxies_on", "network.proxy.failover_direct", "network.dns.disabled", "app.update.auto"]

def faults(name, text):
    out = []
    if name.endswith(".py"):
        if re.search(r'"--profile"|"--no-remote"|"-profile"', text): out.append("starts the engine by itself (own_home.start_engine does that)")
        for line in text.splitlines():
            if re.search(r"subprocess\.\w+\(", line) and re.search(r'"firefox(-bin)?"', line): out.append("starts the engine by itself (own_home.start_engine does that)"); break
        if re.search(r'copytree\([^\n]*(a\.engine|ENGINE\b|eubrowser/firefox)', text): out.append("copies the engine by itself (own_home.copy_engine leaves a staged update out)")
        takes = re.search(r"\bcopy_engine\(", text)
        if takes and not re.search(r"\bstart_engine\(|\bclose_profile\(|standin\.CLOSED", text): out.append("has a copy of the engine and no closed profile (start_engine, close_profile or standin.CLOSED)")
    elif name.endswith(".sh"):
        if re.search(r"\bfirefox\b", text) and "own_home.close_profile" not in text: out.append("starts the engine and does not close its profile (own_home.close_profile)")
    return sorted(set(out))

def main():
    sys.path.insert(0, HERE)
    import own_home
    bad = 0; looked = 0
    held = dict(own_home.no_way_out())
    for k in MUST_HOLD:
        if k not in held: print("FAIL own_home.no_way_out() no longer sets %s" % k); bad += 1
    if held.get("network.proxy.type") != "1" or held.get("network.dns.disabled") != "true": print("FAIL own_home.no_way_out() no longer closes the network"); bad += 1
    for folder in FOLDERS:
        for name in sorted(os.listdir(os.path.join(REPO, folder))):
            if name in SKIP or not name.endswith((".py", ".sh")): continue
            looked += 1
            for f in faults(name, open(os.path.join(REPO, folder, name), encoding="utf-8").read()):
                print("FAIL %s/%s %s" % (folder, name, f)); bad += 1
    # the check checks itself: each fault must be found in a made-up file
    for made_up, want in (('subprocess.run([os.path.join(engine, "firefox"), "--headless"])', "starts"), ('p = subprocess.Popen([fx, "--profile", prof])', "starts"),
                          ('shutil.copytree(a.engine, engine, symlinks=True)', "copies"), ('copy_engine(a.engine, engine)\nrun_it()', "no closed profile")):
        if not any(want in f for f in faults("made_up.py", made_up)): print("FAIL the check no longer finds: %s" % made_up); bad += 1
    if not faults("made_up.sh", '"$FX/firefox" --headless'): print("FAIL the check no longer finds a script that starts the engine"); bad += 1
    print("closed: %d test files looked at, every engine start goes through own_home" % looked if not bad else "NOT CLOSED: %d" % bad)
    sys.exit(1 if bad else 0)

if __name__ == "__main__":
    main()
