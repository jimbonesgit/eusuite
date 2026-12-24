#!/usr/bin/env python3
"""No permission nobody asked for: an APK lists only what its written list allows.

   check-apk-permissions.py <apk> <allow file>     one APK against one list; exits 1 and names what is not allowed
   check-apk-permissions.py --release <folder>     every <app>-<date>.apk in a gathered release whose app has a
                                                   list (<app>/permissions.allow in this repo); exits 1 on any miss
   check-apk-permissions.py --list <apk>…          only prints what each APK lists (changes and judges nothing)

Why (2026-12-24, docs/EUSAFE.md §14.43): eusafe, the vault with no internet, had carried four permissions since
2026-11-18 that nobody had asked for; a library (WorkManager) merged them into the built app, and the source's own
manifest never showed them. What the person's phone is told is the BUILT file, so that is what is read here
(aapt2 dump permissions), never the source. An app with no list is not judged: lists are added app by app.

An allow file: one permission's full name at the start of a line, then why; '#' lines and empty lines are skipped.
A permission the list allows and the APK does not carry is said, not failed (the list may then be shortened).
INTERNET is never allowed for an app whose list is read here unless the list names it, like any other.
"""
import glob
import os
import re
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))


def aapt2():
    homes = [os.environ.get("ANDROID_HOME"), os.environ.get("ANDROID_SDK_ROOT"), os.path.expanduser("~/Android/Sdk")]
    for home in [h for h in homes if h]:
        found = sorted(glob.glob(os.path.join(home, "build-tools", "*", "aapt2")),
                       key=lambda p: [int(x) if x.isdigit() else 0 for x in re.split(r"[./]", p)])
        if found:
            return found[-1]
    sys.exit("no aapt2: no Android build-tools in $ANDROID_HOME, $ANDROID_SDK_ROOT or ~/Android/Sdk")


def listed(apk):
    """The permissions the APK asks for (uses-permission and its -sdk-23 form) and the ones it declares itself."""
    r = subprocess.run([aapt2(), "dump", "permissions", apk], capture_output=True, text=True)
    if r.returncode != 0 or "package:" not in r.stdout:
        sys.exit(f"not an APK aapt2 can read: {apk}")
    uses = set(re.findall(r"^uses-permission(?:-sdk-23)?: name='([^']+)'", r.stdout, re.M))
    made = set(re.findall(r"^permission: ([^\s]+)", r.stdout, re.M))
    return uses, made


def allowed(path):
    out = {}
    for line in open(path, encoding="utf-8"):
        line = line.strip()
        if line and not line.startswith("#"):
            name, _, why = line.partition(" ")
            out[name] = why.strip()
    return out


def check(apk, allow_file):
    uses, made = listed(apk)
    allow = allowed(allow_file)
    over = sorted((uses | made) - set(allow))
    spare = sorted(set(allow) - uses - made)
    name = os.path.basename(apk)
    for p in over:
        print(f"NOT ALLOWED: {name} lists {p}, which {os.path.relpath(allow_file, ROOT)} does not name.")
    for p in spare:
        print(f"(the list allows {p}, and {name} does not carry it)")
    if not over:
        print(f"{name}: {len(uses | made)} permissions, every one in its list.")
    return not over


def app_of(file):
    return re.sub(r"-\d{4}-\d{2}-\d{2}$", "", os.path.basename(file).rsplit(".", 1)[0])


def main(argv):
    if len(argv) >= 2 and argv[0] == "--list":
        for apk in argv[1:]:
            uses, made = listed(apk)
            print(apk)
            for p in sorted(uses | made):
                print("  " + p + ("   (its own)" if p in made else ""))
        return 0
    if len(argv) == 2 and argv[0] == "--release":
        good, seen = True, 0
        for apk in sorted(glob.glob(os.path.join(argv[1], "*.apk"))):
            allow = os.path.join(ROOT, app_of(apk), "permissions.allow")
            if os.path.isfile(allow):
                seen += 1
                good = check(apk, allow) and good
        if not seen:
            print("no APK here belongs to an app with a written list.")
        return 0 if good else 1
    if len(argv) == 2:
        return 0 if check(argv[0], argv[1]) else 1
    print(__doc__)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
