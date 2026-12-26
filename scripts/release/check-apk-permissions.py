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
   check-apk-permissions.py --attributes <apk>…    what each APK says of itself as a whole (backups, a shared user id, test
                                                   only, cleartext, attributes Android does not read, providers that grant),
                                                   judged with no list: exits 1 if any says something not safe by itself.
                                                   Judges nothing at a release: an app with no list is told, not stopped
   check-apk-permissions.py --list <apk>…          only prints what each APK lists (changes and judges nothing)
   check-apk-permissions.py --lists                the written lists themselves, with no APK: every phone app has one, each
                                                   line says why, and none of the apps that never have internet names it

EVERY PHONE APP HAS A LIST (2026-12-26; Jim, 2026-12-25: "written permissions list for every phone app"; the table made
from them is docs/PERMISSIONS.md). eumeter's is app/permissions.allow; a layer app's stands beside its layer
(eubrowser/permissions.allow). At a release, eusafe (the app with a list of what is open too) must be there, as before;
any other app may be left out of a release, but EVERY .apk in the folder must be one that was judged: a file that
belongs to no list, or carries another name than <app>-<date>.apk, stops the release. The apps of NO_INTERNET fail
with an internet permission whatever their list says.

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

THE GATE READS WHAT ANDROID READS, AND THE WHOLE APP TOO (2026-12-25, docs/EUSAFE.md §14.48). It took an attribute
written without "android:" for Android's (so `exported="false"` after `android:exported="true"` read as closed);
it kept the parts in a dictionary by name (a part named twice: the last one won); and it never looked at the
<application> and <manifest> elements, nor at a provider that is not exported but grants its files one by one.
Now: only attributes in Android's namespace are read, and any other attribute on any element but <manifest>'s own
fails; the parts are a list, and a name twice fails; allowBackup, the backup rules, a backup agent, sharedUserId,
testOnly, debuggable, cleartext traffic, a network security file and <instrumentation> are judged against the
list ("= element attribute value"; with no line, only the value that is safe by itself passes; backup rules that
are there must include nothing); and a provider that grants, exported or not, must be written ("^ provider").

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


# In the family's order (CLAUDE.md), by the name a person knows; FOLDER is where an app's list stands when not <app>/.
PHONE_APPS = ("eumeter", "eusync", "euhome", "eumaps", "euweather", "euview", "eufiles", "eumessages", "eusafe", "eutime",
              "eubooks", "eucalendar", "eustudio", "eureferences", "eumusic", "euinstaller", "eubrowser", "eumail",
              "euoffice", "eutube", "eukeyboard")
FOLDER = {"eumeter": "app"}
# These never hold it, whatever a list says (CLAUDE.md; a list that names it is itself refused by --lists).
NO_INTERNET = {"eumeter", "eusafe", "eubooks", "eukeyboard", "eumusic", "eutime", "eucalendar", "euhome", "euview", "eufiles",
               "eustudio", "eureferences"}
INTERNET = "android.permission.INTERNET"


def list_of(app):
    return os.path.join(ROOT, FOLDER.get(app, app), "permissions.allow")


def app_of_list(allow_file):
    folder = os.path.basename(os.path.dirname(os.path.abspath(allow_file)))
    return {v: k for k, v in FOLDER.items()}.get(folder, folder)


def check_lists():
    """The lists themselves, with no APK: every phone app has one, every line says why, no internet where never."""
    good = True
    for app in PHONE_APPS:
        path = list_of(app)
        if not os.path.isfile(path):
            print(f"NO LIST: {app} has no {os.path.relpath(path, ROOT)}.")
            good = False
            continue
        allow = allowed(path)
        for name, why in allow.items():
            if not why:
                print(f"NO REASON: {os.path.relpath(path, ROOT)} names {name} and does not say why.")
                good = False
        if app in NO_INTERNET and INTERNET in allow:
            print(f"NOT ALLOWED: {os.path.relpath(path, ROOT)} names {INTERNET}: {app} never has internet.")
            good = False
    for app in sorted(set(with_lists()) - set(PHONE_APPS)):
        print(f"NOT KNOWN: {os.path.relpath(with_lists()[app], ROOT)} is the list of no phone app named here (PHONE_APPS).")
        good = False
    if good:
        print(f"{len(PHONE_APPS)} phone apps, each with a written list; none of the {len(NO_INTERNET)} that never have internet names it.")
    return good


def check(apk, allow_file):
    uses, made = listed(apk)
    allow = allowed(allow_file)
    over = sorted((uses | made) - set(allow))
    if app_of_list(allow_file) in NO_INTERNET and INTERNET in uses | made and INTERNET not in over:
        over.append(INTERNET)   # (named in the list or not: this app never has it)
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


ANDROID = "http://schemas.android.com/apk/res/android"


def xmltree(apk, file):
    """One XML file of the APK as a tree: [name, {Android's attributes: value as aapt2 writes it}, [children],
    {every other attribute, by its namespace and name: value}]. ONLY AN ATTRIBUTE IN ANDROID'S NAMESPACE IS ONE
    ANDROID READS: a plain `exported="false"` is nothing to it, and is kept apart so that it can be failed."""
    r = subprocess.run([aapt2(), "dump", "xmltree", "--file", file, apk], capture_output=True, text=True)
    if r.returncode != 0 or "E: " not in r.stdout:
        return None
    root, stack = ["", {}, [], {}], []
    for line in r.stdout.splitlines():
        indent, text = len(line) - len(line.lstrip()), line.strip()
        m = re.match(r"E: (\S+)", text)
        if m:
            while stack and stack[-1][0] >= indent:
                stack.pop()
            node = [m.group(1), {}, [], {}]
            (stack[-1][1] if stack else root)[2].append(node)
            stack.append((indent, node))
            continue
        a = re.match(r"A: (?:([^=\s]+):)?([A-Za-z_][\w.-]*)(?:\(0x[0-9a-f]+\))?=(.*)", text)
        if a and stack:
            val = a.group(3).strip()
            q = re.match(r'"([^"]*)"', val)
            val = q.group(1) if q else val
            if a.group(1) == ANDROID:
                stack[-1][1][1][a.group(2)] = val
            else:
                stack[-1][1][3][(a.group(1) + ":" if a.group(1) else "") + a.group(2)] = val
    return root


def manifest(apk):
    tree = xmltree(apk, "AndroidManifest.xml")
    if tree is None or not find(tree, "manifest"):
        sys.exit(f"not an APK aapt2 can read: {apk}")
    return tree


# What aapt2 itself writes on <manifest> with no namespace: the only attributes outside Android's that may stand.
PLAIN_ON_MANIFEST = {"package", "platformBuildVersionCode", "platformBuildVersionName", "split", "featureSplit", "coreApp"}


def strays(node, path=""):
    """Every attribute that is not in Android's namespace, anywhere in the manifest: Android reads none of them,
    and a reader of the source takes `exported="false"` for what it says."""
    out = []
    for child in node[2]:
        here = (path + "/" if path else "") + child[0] + (f" {child[1]['name']}" if "name" in child[1] else "")
        for k, v in sorted(child[3].items()):
            if not (child[0] == "manifest" and not path and k in PLAIN_ON_MANIFEST):
                out.append(f"<{here}> has {k}=\"{v}\" written without Android's namespace (android:): Android does not read it"
                           + (f", and reads android:{k}=\"{child[1][k]}\" beside it" if k in child[1] else ""))
        out += strays(child, here)
    return out


def shown(value):
    """An attribute's value as the list writes it: "-" for none, "set" for a reference to something in the app."""
    return "-" if value is None else "set" if value.startswith("@") else value


# (element, attribute): the values that pass with no line in the list, and what the attribute does.
JUDGED = {
    ("manifest", "sharedUserId"): ({"-"}, "another app signed with the same key would share this app's files"),
    ("application", "allowBackup"): ({"false"}, "Android's backups and transfers would carry the app's files (the default is yes)"),
    ("application", "fullBackupContent"): ({"-", "false"}, "rules for Android's backups"),
    ("application", "dataExtractionRules"): ({"-"}, "rules for Android's backups and transfers"),
    ("application", "backupAgent"): ({"-"}, "a part of the app that hands its files to Android's backups"),
    ("application", "testOnly"): ({"-", "false"}, "a test build: installable only by a developer's tool, and looser"),
    ("application", "debuggable"): ({"-", "false"}, "what it keeps can be read over USB"),
    ("application", "usesCleartextTraffic"): ({"-", "false"}, "plain http is allowed"),
    ("application", "networkSecurityConfig"): ({"-"}, "its own rules for whom it trusts on the network"),
}


def rules_include(apk, ref):
    """Whether the backup rules [ref] (a resource id as aapt2 writes it, "@0x7f…") include anything: True, False, or
    None when the file cannot be found or read (then it is not judged safe)."""
    r = subprocess.run([aapt2(), "dump", "resources", apk], capture_output=True, text=True)
    m = re.search(r"resource " + re.escape(ref.lstrip("@")) + r" \S+\n\s+\(\) \(file\) (\S+)", r.stdout) if r.returncode == 0 else None
    tree = xmltree(apk, m.group(1)) if m else None
    if tree is None:
        return None

    def any_include(node):
        return any(c[0] == "include" or any_include(c) for c in node[2])
    return any_include(tree)


def whole(apk, tree=None):
    """What the built app says of itself as a whole: {(element, attribute): value as the list writes it}, and what
    is wrong whatever a list says (two <application>s, an <instrumentation>, attributes Android does not read)."""
    tree = tree or manifest(apk)
    man = find(tree, "manifest")[0]
    apps = find(man, "application")
    wrong = strays(tree)
    if len(apps) != 1:
        wrong.append(f"has {len(apps)} <application> elements")
    for i in find(man, "instrumentation"):
        wrong.append(f"carries an <instrumentation> ({i[1].get('name', 'no name')}): another program may run inside it")
    says, refs = {}, {}
    for (element, attribute) in JUDGED:
        nodes = [man] if element == "manifest" else apps
        raw = nodes[0][1].get(attribute) if nodes else None
        says[(element, attribute)] = shown(raw)
        refs[(element, attribute)] = raw
    for key in (("application", "fullBackupContent"), ("application", "dataExtractionRules")):
        if says[key] == "set":
            inc = rules_include(apk, refs[key])
            if inc is None:
                wrong.append(f"names backup rules ({key[1]}) that cannot be read here")
            elif inc:
                wrong.append(f"has backup rules ({key[1]}) that include something: Android's backups or transfers would carry it")
    return says, wrong


def check_whole(apk, wanted, rel=None):
    """[wanted]: {(element, attribute): value} from a list's "=" lines; none: only what is safe by itself passes."""
    says, wrong = whole(apk)
    name, good = os.path.basename(apk), True
    for w in wrong:
        print(f"NOT ALLOWED: {name} {w}.")
        good = False
    for key, (safe, why) in JUDGED.items():
        value = says[key]
        if key in wanted:
            if wanted[key] != value:
                print(f"NOT ALLOWED: {name} says {key[1]}={value} on <{key[0]}>; {rel} says {wanted[key]} ({why}).")
                good = False
        elif value not in safe:
            print(f"NOT ALLOWED: {name} says {key[1]}={value} on <{key[0]}>" + (f", which {rel} does not name" if rel else "") +
                  f": {why}. " + ("Safe with no line: " + " or ".join(sorted(safe)) + "."))
            good = False
    for key in sorted(set(wanted) - set(JUDGED)):
        print(f"NOT READ: {rel} has a '=' line for {key[0]} {key[1]}, which is not judged here.")
        good = False
    return good


def find(node, name):
    return [c for c in node[2] if c[0] == name]


PARTS = ("activity", "activity-alias", "service", "receiver", "provider")


def exported(apk):
    """What other apps can reach in the built app: a LIST of parts, each {"name", "guard": the permission or "open",
    "filters": {"action scheme", …}, "said": what was wrong with how it says it}; {permission the app declares:
    its level}; the names that stand on more than one part; and the providers that grant, exported or not.
    A PART IS OPEN UNLESS IT SAYS, IN SO MANY WORDS, THAT IT IS CLOSED (2026-12-25, docs/EUSAFE.md §14.47): until
    then only a literal "true" counted, so an exported value written as a reference read as closed.
    A LIST, NEVER A DICTIONARY BY NAME (§14.48): of two parts of one name the later one was the one judged."""
    tree = manifest(apk)
    man = find(tree, "manifest")[0]
    levels = {}
    for perm in find(man, "permission"):
        raw = perm[1].get("protectionLevel", "0")
        try:
            levels[perm[1].get("name", "(no name)")] = int(raw, 16) if raw.lower().startswith("0x") else int(raw)
        except ValueError:
            levels[perm[1].get("name", "(no name)")] = -1
    out, names, grants = [], [], []
    for app in find(man, "application"):
        for part in [c for c in app[2] if c[0] in PARTS]:
            at = part[1]
            names.append(at.get("name", "(no name)"))
            filters = find(part, "intent-filter")
            said = at.get("exported")
            # (a provider that hands out its files one by one does so whether or not it is exported: that is what a grant is for)
            if part[0] == "provider" and (at.get("grantUriPermissions", "false") != "false" or find(part, "grant-uri-permission") or find(part, "path-permission")):
                grants.append(at.get("name", "(no name)"))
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
                if find(part, "path-permission") or find(part, "grant-uri-permission") or at.get("grantUriPermissions", "false") != "false":
                    wrong.append("opens paths of its own (path-permission or grantUriPermissions)")
            pairs = set()
            for f in filters:
                actions = [a[1].get("name", "?") for a in find(f, "action")] or ["?"]
                schemes = sorted({d[1]["scheme"] for d in find(f, "data") if "scheme" in d[1]}) or ["-"]
                pairs |= {f"{a} {sch}" for a in actions for sch in schemes}
            out.append({"name": at.get("name", "(no name)"), "guard": guard, "filters": pairs, "said": wrong})
    twice = sorted({n for n in names if names.count(n) > 1})
    return out, levels, twice, grants


def check_exported(apk, allow_file):
    """The written list: a line "<part> <guard|open> why"; for what a part answers "+ <part> <action> <scheme|->";
    for what the app says of itself as a whole "= <manifest|application> <attribute> <value|-|set>"; for a provider
    that may grant its files one by one "^ <provider>"."""
    (have, levels, twice, grants), allow, answers, name = exported(apk), {}, {}, os.path.basename(apk)
    wanted, may_grant = {}, set()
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
        if parts[0] == "=":
            if len(parts) < 4:
                print(f"NOT READ: {rel} has a '=' line that is not '= element attribute value'.")
                return False
            wanted[(parts[1], parts[2])] = parts[3]
            continue
        if parts[0] == "^":
            if len(parts) < 2:
                print(f"NOT READ: {rel} has a '^' line that names no provider.")
                return False
            may_grant.add(parts[1])
            continue
        if len(parts) < 2:
            print(f"NOT READ: {rel} names {parts[0]} without its guard.")
            return False
        allow[parts[0]] = parts[1]
    good = check_whole(apk, wanted, rel)
    for n in twice:
        print(f"NOT ALLOWED: {name} names {n} on more than one part: which of them Android takes cannot be read here.")
        good = False
    for n in sorted(set(grants) - may_grant):
        print(f"NOT ALLOWED: {name}: the provider {n} grants its files one by one (grantUriPermissions, grant-uri-permission or path-permission), which {rel} does not name ('^ {n}').")
        good = False
    for n in sorted(may_grant - set(grants)):
        print(f"(the list lets {n} grant, and {name} has no such provider that does)")
    for is_ in sorted(have, key=lambda p: p["name"]):
        part, guard = is_["name"], is_["guard"]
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
    for part in sorted(set(allow) - {p["name"] for p in have}):
        print(f"(the list allows {part}, and {name} does not leave it open)")
    if good:
        print(f"{name}: {len(have)} parts other apps can reach, every one in its list, guarded as written, answering only what is written; "
              f"{len(JUDGED)} things it says of itself as a whole, each as written or safe; {len(grants)} provider(s) that grant, as written.")
    return good


def with_lists():
    """Every app of the repo that has a written list: {app: its allow file}."""
    return {app_of_list(p): p for p in sorted(glob.glob(os.path.join(ROOT, "*", "permissions.allow")))}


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
        every = sorted(glob.glob(os.path.join(argv[1], "*.apk")))
        dated = [a for a in every if re.search(r"-\d{4}-\d{2}-\d{2}\.apk$", a)]
        judged = set()
        for app, allow in lists.items():
            mine = [a for a in dated if app_of(a) == app]
            # (the app with a list of what is open too, eusafe, MUST be there; another may be left out of a release)
            if not mine and os.path.isfile(os.path.join(os.path.dirname(allow), "exported.allow")):
                print(f"NOT JUDGED: {app} has a written list ({os.path.relpath(allow, ROOT)}) and no {app}-<date>.apk is in {argv[1]}.")
                good = False
            elif not mine:
                print(f"({app} is not in this release)")
            for apk in mine:
                judged.add(apk)
                good = check(apk, allow) and good
                parts = os.path.join(os.path.dirname(allow), "exported.allow")
                if os.path.isfile(parts):
                    good = check_exported(apk, parts) and good
                if debuggable(apk):
                    print(f"DEBUGGABLE: {os.path.basename(apk)} is a debug build; what it keeps can be read over USB.")
                    good = False
        # EVERY .apk THAT GOES OUT WAS JUDGED: one of no list, or under another name, would otherwise pass unread.
        # (<app>.apk beside <app>-<date>.apk, byte for byte the same, is the copy a guide names: euinstaller.apk)
        for apk in [a for a in every if a not in judged]:
            twin = [j for j in judged if app_of(j) == app_of(apk) and open(j, "rb").read() == open(apk, "rb").read()]
            if not twin:
                print(f"NOT JUDGED: {os.path.basename(apk)} is in {argv[1]} and is no app's <app>-<date>.apk with a written list: it would go out unread.")
                good = False
        return 0 if good else 1
    if argv == ["--lists"]:
        return 0 if check_lists() else 1
    if len(argv) >= 2 and argv[0] == "--attributes":
        good = True
        for apk in argv[1:]:
            says, _ = whole(apk)
            _, _, twice, grants = exported(apk)
            print(os.path.basename(apk) + ": " + ", ".join(f"{k[1]}={v}" for k, v in says.items() if v != "-") +
                  (f"; providers that grant: {', '.join(grants)}" if grants else "") + (f"; named twice: {', '.join(twice)}" if twice else ""))
            good = check_whole(apk, {}) and not twice and good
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
