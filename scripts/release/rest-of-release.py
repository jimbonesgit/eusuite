#!/usr/bin/env python3
"""A small release: the apps named are new, every other file is the last release's own (scripts/publish-release.sh --only … --rest …). <apps>: one, or several with a comma between.

    rest-of-release.py check <last folder> <apps>            the folder is a whole public release and holds those apps
    rest-of-release.py copy  <last folder> <apps> <new>      copies every other app's file, bytes and time kept
    rest-of-release.py same  <last folder> <apps> <new>      after the new list is made: every other entry is the old one, and
                                                            each app is newer on every device it was there for

The computer's eubrowser, eumail, eutube and eushell are layers packed apart from the phone builds (make-layer-debs.sh): a small
release never makes them, so theirs are the last release's own, also where that app's phone build is new.

A device goes by an entry's sum, number and build time, so an entry that is unchanged offers nobody anything.
"""
import json
import os
import shutil
import subprocess
import sys

LAYERS = ("eubrowser", "eumail", "eutube", "eushell")
HERE = os.path.dirname(os.path.abspath(__file__))


def die(msg):
    sys.exit(f"rest-of-release: {msg}")


def entries(folder):
    d = json.load(open(os.path.join(folder, "eu-index.json")))
    return {(kind, e["package"]): e for kind in ("phone", "computer") for e in d[kind]}


def main(argv):
    if len(argv) not in (3, 4) or argv[0] not in ("check", "copy", "same") or (len(argv) == 4) == (argv[0] == "check"):
        die("check <last> <apps> | copy <last> <apps> <new> | same <last> <apps> <new>")
    what, last, apps = argv[0], argv[1], argv[2].split(",")
    r = subprocess.run([sys.executable, "-I", os.path.join(HERE, "make-index.py"), "--verify", last], capture_output=True, text=True)
    if r.returncode != 0:
        die(f"{last}: {(r.stderr or r.stdout).strip()}")
    old = entries(last)
    mine = {k for k, e in old.items() if e["app"] in apps and not (k[0] == "computer" and k[1] in LAYERS)}
    for app in apps:
        if not any(old[k]["app"] == app for k in mine):
            die(f"the last release has no {app} that a small release could renew")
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
        print(f"{len(rest)} files that stay, as they were in {os.path.basename(last)}")
        return
    now = entries(new)
    bad = [f"{k[1]} ({k[0]}) is not the last release's" for k, e in rest.items() if now.get(k) != e]
    bad += [f"{k[1]} ({k[0]}) was not in the last release" for k in now if k not in old]
    for k in sorted(mine):
        e, was = now.get(k), old[k]
        app = was["app"]
        if e is None:
            bad.append(f"{app} ({k[0]}) is missing")
        elif e["sha256"] == was["sha256"] or e["built"] <= was["built"]:
            bad.append(f"{app} ({k[0]}) is not newer than the last release's")
        elif k[0] == "phone" and e["versionCode"] <= max(x["versionCode"] for q, x in old.items() if q[0] == "phone"):
            bad.append(f"{app} (phone) is number {e['versionCode']}, not above the last release's highest")
    # a page says what an app does: another app's must not speak of a version nobody gets with this release
    pages = [{p["app"]: p for p in json.load(open(os.path.join(f, "eu-store.json")))["apps"]} for f in (last, new)]
    bad += [f"{a}'s store page is not the last release's" for a in sorted(set(pages[0]) | set(pages[1])) if a not in apps and pages[0].get(a) != pages[1].get(a)]
    if bad:
        die("; ".join(bad))
    print(f"only {' and '.join(apps)} {'is' if len(apps) == 1 else 'are'} new; the {len(rest)} other files are the last release's own, to the byte, and the other apps' pages")


if __name__ == "__main__":
    main(sys.argv[1:])
