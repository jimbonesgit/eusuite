#!/usr/bin/env python3
"""A small release: one app is new, every other file is the last release's own (scripts/publish-release.sh --only … --rest …).

    rest-of-release.py check <last folder> <app>            the folder is a whole public release and holds that app
    rest-of-release.py copy  <last folder> <app> <new>      copies every other app's file, bytes and time kept
    rest-of-release.py same  <last folder> <app> <new>      after the new list is made: every other entry is the old one, and
                                                            the app is newer on every device it was there for

A device goes by an entry's sum, number and build time, so an entry that is unchanged offers nobody anything.
"""
import json
import os
import shutil
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))


def die(msg):
    sys.exit(f"rest-of-release: {msg}")


def entries(folder):
    d = json.load(open(os.path.join(folder, "eu-index.json")))
    return {(kind, e["package"]): e for kind in ("phone", "computer") for e in d[kind]}


def main(argv):
    if len(argv) not in (3, 4) or argv[0] not in ("check", "copy", "same") or (len(argv) == 4) == (argv[0] == "check"):
        die("check <last> <app> | copy <last> <app> <new> | same <last> <app> <new>")
    what, last, app = argv[:3]
    r = subprocess.run([sys.executable, "-I", os.path.join(HERE, "make-index.py"), "--verify", last], capture_output=True, text=True)
    if r.returncode != 0:
        die(f"{last}: {(r.stderr or r.stdout).strip()}")
    old = entries(last)
    mine = {k for k, e in old.items() if e["app"] == app}
    if not mine:
        die(f"the last release has no {app}")
    if what == "check":
        print(f"The rest comes from {last}: {r.stdout.strip()}")
        return
    new = argv[3]
    rest = {k: e for k, e in old.items() if k not in mine}
    if what == "copy":
        for e in rest.values():
            to = os.path.join(new, e["file"])
            if os.path.exists(to):
                die(f"{e['file']} is there already")
            shutil.copy2(os.path.join(last, e["file"]), to)
        print(f"{len(rest)} files of every other app, as they were in {os.path.basename(last)}")
        return
    now = entries(new)
    bad = [f"{k[1]} ({k[0]}) is not the last release's" for k, e in rest.items() if now.get(k) != e]
    bad += [f"{k[1]} ({k[0]}) was not in the last release" for k in now if k not in old]
    for k in sorted(mine):
        e, was = now.get(k), old[k]
        if e is None:
            bad.append(f"{app} ({k[0]}) is missing")
        elif e["sha256"] == was["sha256"] or e["built"] <= was["built"]:
            bad.append(f"{app} ({k[0]}) is not newer than the last release's")
        elif k[0] == "phone" and e["versionCode"] <= max(x["versionCode"] for q, x in old.items() if q[0] == "phone"):
            bad.append(f"{app} (phone) is number {e['versionCode']}, not above the last release's highest")
    # a page says what an app does: another app's must not speak of a version nobody gets with this release
    pages = [{p["app"]: p for p in json.load(open(os.path.join(f, "eu-store.json")))["apps"]} for f in (last, new)]
    bad += [f"{a}'s store page is not the last release's" for a in sorted(set(pages[0]) | set(pages[1])) if a != app and pages[0].get(a) != pages[1].get(a)]
    if bad:
        die("; ".join(bad))
    print(f"only {app} is new; the {len(rest)} other files are the last release's own, to the byte, and their pages")


if __name__ == "__main__":
    main(sys.argv[1:])
