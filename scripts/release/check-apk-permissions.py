#!/usr/bin/env python3
"""No permission nobody asked for: an APK lists only what its written list allows.

   check-apk-permissions.py <apk> <allow file>     one APK against one list; exits 1 and names what is not allowed
   check-apk-permissions.py --release <folder>     every <app>-<date>.apk in a gathered release whose app has a
                                                   list (<app>/permissions.allow in this repo); exits 1 on any miss,
                                                   on an app with a list whose APK IS NOT THERE, and on one of them
                                                   that is debuggable
   check-apk-permissions.py --exported <apk> <list> the parts of the BUILT app other apps can reach, against a written list
                                                   (<app>/exported.allow: name, the permission that guards it or "open",
                                                   why); exits 1 on one that is not listed or is guarded otherwise.
                                                   --release judges it too, for an app that has such a list
   check-apk-permissions.py --not-debuggable <apk> exits 1 if the APK is a debuggable build (install-phone.sh, for eusafe)
   check-apk-permissions.py --list <apk>…          only prints what each APK lists (changes and judges nothing)

Why (2026-12-24, docs/EUSAFE.md §14.43): eusafe, the vault with no internet, had carried four permissions since
2026-11-18 that nobody had asked for; a library (WorkManager) merged them into the built app, and the source's own
manifest never showed them. What the person's phone is told is the BUILT file, so that is what is read here
(aapt2 dump permissions), never the source. An app with no list is not judged: lists are added app by app.

AN APP WITH A LIST MUST BE FOUND (2026-12-24, docs/EUSAFE.md §14.45): until then --release judged the files it
happened to find, so a release folder with no eusafe-<date>.apk in it (left out, or under another name) passed
with "no APK here belongs to an app with a written list" and exit 0: the gate could pass without judging the one
app it was written for. Now every <app>/permissions.allow in the repo names an app whose APK must be in the folder.

WHAT IS OPEN IS JUDGED ON THE BUILT FILE TOO (2026-12-24, docs/EUSAFE.md §14.46): "four parts open to other apps"
was read off the source's manifest; the built eusafe had eight, the others merged in by libraries and the family
door. A part with an intent filter that does not say whether it is open is counted as open.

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


def debuggable(apk):
    """Whether the built APK says android:debuggable (a debug build): its private files can be read over USB."""
    r = subprocess.run([aapt2(), "dump", "badging", apk], capture_output=True, text=True)
    if r.returncode != 0 or "package:" not in r.stdout:
        sys.exit(f"not an APK aapt2 can read: {apk}")
    return re.search(r"^application-debuggable", r.stdout, re.M) is not None


def exported(apk):
    """{part's name: the permission that guards it, or "open"} for every activity, service, receiver and provider of
    the built app that other apps can reach."""
    r = subprocess.run([aapt2(), "dump", "xmltree", "--file", "AndroidManifest.xml", apk], capture_output=True, text=True)
    if r.returncode != 0 or "E: manifest" not in r.stdout:
        sys.exit(f"not an APK aapt2 can read: {apk}")
    out, cur, depth = {}, None, 0

    def close():
        if cur and (cur["exported"] is True or (cur["exported"] is None and cur["filter"])):
            out[cur["name"] or "(no name)"] = cur["permission"] or "open"

    for line in r.stdout.splitlines():
        indent = len(line) - len(line.lstrip())
        text = line.strip()
        m = re.match(r"E: (\S+)", text)
        if m:
            if cur and indent <= depth:
                close()
                cur = None
            if m.group(1) in ("activity", "activity-alias", "service", "receiver", "provider"):
                cur, depth = {"name": None, "exported": None, "permission": None, "filter": False}, indent
            elif cur and m.group(1) == "intent-filter":
                cur["filter"] = True
            continue
        if cur and indent == depth + 2:
            a = re.match(r"A: (?:http://schemas.android.com/apk/res/android:)?(name|exported|permission)(?:\(0x[0-9a-f]+\))?=(.*)", text)
            if a:
                key, val = a.group(1), a.group(2)
                if key == "exported":
                    cur["exported"] = val.strip().startswith("true") or val.strip().startswith("(type 0x12)0xffffffff")
                else:
                    cur[key] = (re.match(r'"([^"]*)"', val) or re.match(r"(\S+)", val)).group(1)
    close()
    return out


def check_exported(apk, allow_file):
    have, allow, name = exported(apk), {}, os.path.basename(apk)
    for line in open(allow_file, encoding="utf-8"):
        parts = line.split()
        if parts and not parts[0].startswith("#"):
            if len(parts) < 2:
                print(f"NOT READ: {os.path.relpath(allow_file, ROOT)} names {parts[0]} without its guard.")
                return False
            allow[parts[0]] = parts[1]
    good = True
    for part, guard in sorted(have.items()):
        if part not in allow:
            print(f"NOT ALLOWED: {name} leaves {part} open to other apps ({guard}), which {os.path.relpath(allow_file, ROOT)} does not name.")
            good = False
        elif allow[part] != guard:
            print(f"NOT ALLOWED: {name} guards {part} with {guard}; {os.path.relpath(allow_file, ROOT)} says {allow[part]}.")
            good = False
    for part in sorted(set(allow) - set(have)):
        print(f"(the list allows {part}, and {name} does not leave it open)")
    if good:
        print(f"{name}: {len(have)} parts other apps can reach, every one in its list and guarded as written.")
    return good


def with_lists():
    """Every app of the repo that has a written list: {app: its allow file}."""
    return {os.path.basename(os.path.dirname(p)): p for p in sorted(glob.glob(os.path.join(ROOT, "*", "permissions.allow")))}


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
        good, lists = True, with_lists()
        if not lists:
            print("NOT JUDGED: no app of this repo has a written list (<app>/permissions.allow); eusafe's is gone.")
            return 1
        # (only the dated file is an app's release: euinstaller.apk beside euinstaller-<date>.apk is a copy of it)
        dated = [a for a in sorted(glob.glob(os.path.join(argv[1], "*.apk"))) if re.search(r"-\d{4}-\d{2}-\d{2}\.apk$", a)]
        for app, allow in lists.items():
            mine = [a for a in dated if app_of(a) == app]
            if not mine:
                print(f"NOT JUDGED: {app} has a written list ({os.path.relpath(allow, ROOT)}) and no {app}-<date>.apk is in {argv[1]}.")
                good = False
            for apk in mine:
                good = check(apk, allow) and good
                parts = os.path.join(os.path.dirname(allow), "exported.allow")
                if os.path.isfile(parts):
                    good = check_exported(apk, parts) and good
                if debuggable(apk):
                    print(f"DEBUGGABLE: {os.path.basename(apk)} is a debug build; what it keeps can be read over USB.")
                    good = False
        return 0 if good else 1
    if len(argv) == 3 and argv[0] == "--exported":
        return 0 if check_exported(argv[1], argv[2]) else 1
    if len(argv) == 2 and argv[0] == "--not-debuggable":
        if debuggable(argv[1]):
            print(f"DEBUGGABLE: {os.path.basename(argv[1])} is a debug build; what it keeps can be read over USB.")
            return 1
        print(f"{os.path.basename(argv[1])}: not debuggable.")
        return 0
    if len(argv) == 2:
        return 0 if check(argv[0], argv[1]) else 1
    print(__doc__)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
