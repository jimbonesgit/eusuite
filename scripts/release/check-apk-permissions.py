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
WHAT A GUARD IS WORTH IS JUDGED TOO (2026-12-25, docs/EUSAFE.md §14.47): a guard of the app's own must be declared
at signature level (and every <permission> the app declares must be), an exported value that cannot be read
counts as open, a provider with a read or write permission of its own or paths of its own fails, and every
action and scheme an open part answers must be written in the list ("+ part action scheme").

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


def manifest(apk):
    """The built manifest as a tree: [name, {attribute: value as aapt2 writes it}, [children]]."""
    r = subprocess.run([aapt2(), "dump", "xmltree", "--file", "AndroidManifest.xml", apk], capture_output=True, text=True)
    if r.returncode != 0 or "E: manifest" not in r.stdout:
        sys.exit(f"not an APK aapt2 can read: {apk}")
    root, stack = ["", {}, []], []
    for line in r.stdout.splitlines():
        indent, text = len(line) - len(line.lstrip()), line.strip()
        m = re.match(r"E: (\S+)", text)
        if m:
            while stack and stack[-1][0] >= indent:
                stack.pop()
            node = [m.group(1), {}, []]
            (stack[-1][1] if stack else root)[2].append(node)
            stack.append((indent, node))
            continue
        a = re.match(r"A: (?:http://schemas.android.com/apk/res/android:)?([A-Za-z]+)(?:\(0x[0-9a-f]+\))?=(.*)", text)
        if a and stack:
            val = a.group(2).strip()
            q = re.match(r'"([^"]*)"', val)
            stack[-1][1][1][a.group(1)] = q.group(1) if q else val
    return root


def find(node, name):
    return [c for c in node[2] if c[0] == name]


PARTS = ("activity", "activity-alias", "service", "receiver", "provider")


def exported(apk):
    """What other apps can reach in the built app: {part: {"guard": the permission or "open", "filters": {"action
    scheme", …}, "said": what was wrong with how it says it}}, and {permission the app declares: its level}.
    A PART IS OPEN UNLESS IT SAYS, IN SO MANY WORDS, THAT IT IS CLOSED (2026-12-25, docs/EUSAFE.md §14.47): until
    then only a literal "true" counted, so an exported value written as a reference read as closed."""
    tree = manifest(apk)
    man = find(tree, "manifest")[0]
    levels = {}
    for perm in find(man, "permission"):
        raw = perm[1].get("protectionLevel", "0")
        try:
            levels[perm[1].get("name", "(no name)")] = int(raw, 16) if raw.lower().startswith("0x") else int(raw)
        except ValueError:
            levels[perm[1].get("name", "(no name)")] = -1
    out = {}
    for app in find(man, "application"):
        for part in [c for c in app[2] if c[0] in PARTS]:
            at = part[1]
            filters = find(part, "intent-filter")
            said = at.get("exported")
            if said == "false" or (said is None and not filters):
                continue
            guards = {k: at[k] for k in ("permission", "readPermission", "writePermission") if k in at}
            guard = at.get("permission") or "open"
            wrong = []
            if said not in ("true", None):
                wrong.append(f"says whether it is open in a way that cannot be read here ({said})")
            if part[0] == "provider":
                if set(guards.values()) - {guard} or (not at.get("permission") and guards):
                    wrong.append("has a read or write permission of its own (" + ", ".join(f"{k}={v}" for k, v in sorted(guards.items())) + ")")
                if find(part, "path-permission") or at.get("grantUriPermissions") == "true":
                    wrong.append("opens paths of its own (path-permission or grantUriPermissions)")
            pairs = set()
            for f in filters:
                actions = [a[1].get("name", "?") for a in find(f, "action")] or ["?"]
                schemes = sorted({d[1]["scheme"] for d in find(f, "data") if "scheme" in d[1]}) or ["-"]
                pairs |= {f"{a} {sch}" for a in actions for sch in schemes}
            out[at.get("name", "(no name)")] = {"guard": guard, "filters": pairs, "said": wrong}
    return out, levels


def check_exported(apk, allow_file):
    """The written list: a line "<part> <guard|open> why", and for what a part answers "+ <part> <action> <scheme|->"."""
    (have, levels), allow, answers, name = exported(apk), {}, {}, os.path.basename(apk)
    rel = os.path.relpath(allow_file, ROOT)
    for line in open(allow_file, encoding="utf-8"):
        parts = line.split()
        if not parts or parts[0].startswith("#"):
            continue
        if parts[0] == "+":
            if len(parts) < 4:
                print(f"NOT READ: {rel} has a '+' line that is not '+ part action scheme'.")
                return False
            answers.setdefault(parts[1], set()).add(f"{parts[2]} {parts[3]}")
            continue
        if len(parts) < 2:
            print(f"NOT READ: {rel} names {parts[0]} without its guard.")
            return False
        allow[parts[0]] = parts[1]
    good = True
    for part, is_ in sorted(have.items()):
        guard = is_["guard"]
        if part not in allow:
            print(f"NOT ALLOWED: {name} leaves {part} open to other apps ({guard}), which {rel} does not name.")
            good = False
            continue
        if allow[part] != guard:
            print(f"NOT ALLOWED: {name} guards {part} with {guard}; {rel} says {allow[part]}.")
            good = False
        for w in is_["said"]:
            print(f"NOT ALLOWED: {name}: {part} {w}.")
            good = False
        for extra in sorted(is_["filters"] - answers.get(part, set())):
            print(f"NOT ALLOWED: {name}: {part} answers \"{extra}\", which {rel} does not name ('+ {part} {extra}').")
            good = False
        # WHAT A GUARD IS WORTH (2026-12-25, §14.47): the name alone was compared, so a guard any app may hold passed.
        # Android's own binding permissions are the system's; any other must be declared here, at signature level.
        if guard != "open" and not guard.startswith("android.permission."):
            level = levels.get(guard)
            if level is None:
                print(f"NOT ALLOWED: {name} guards {part} with {guard}, which the app does not declare: its worth cannot be read.")
                good = False
            elif level & 0xf != 2:
                print(f"NOT ALLOWED: {name} guards {part} with {guard}, which is not a signature permission (level {level}): any app may hold it.")
                good = False
    for perm, level in sorted(levels.items()):
        if level & 0xf != 2:
            print(f"NOT ALLOWED: {name} declares {perm} at level {level}, not signature: any app may hold it.")
            good = False
    for part in sorted(set(allow) - set(have)):
        print(f"(the list allows {part}, and {name} does not leave it open)")
    if good:
        print(f"{name}: {len(have)} parts other apps can reach, every one in its list, guarded as written, answering only what is written.")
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
