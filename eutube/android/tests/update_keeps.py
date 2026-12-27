#!/usr/bin/env python3
"""Would this build of eutube, put on over the last release, keep what the last one learnt?

    update_keeps.py <built.apk> [--last <the last release's eutube .apk>] [--no-last]

Android keeps an app's stores through an update when the id is the same, the new file's signing key is one the
installed file's key leads to, and the version number is not lower. The app keeps them when it still opens them
by the same names and nothing of ours clears them. This reads all of that from the built file, from the last
release's file (the newest ~/eusuite-release/*/eutube-*.apk, or --last) and from the layer, against the written
list android/keeps.list. Exit 0 and "eutube keeps: …" when it holds; exit 1 and one line per fault otherwise.
Read-only: nothing is installed, signed or changed. (docs/EUTUBE.md, "What an update must keep".)
"""
import glob, os, re, subprocess, sys, zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
ANDROID = os.path.dirname(HERE)
LAYER = os.environ.get("EU_KEEPS_LAYER") or os.path.join(ANDROID, "layer")   # (the test of this check points it at a made-up layer)
SDK = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or os.path.expanduser("~/Android/Sdk")

# What no file of the layer may do to a store, and what none may ask about the version: a store emptied, a store
# deleted, something done "because the app was updated". (Reading the version's NAME to show it in About is allowed.)
NEVER = [
    (r"\.edit\(\)\s*\.clear\(\)", "empties a whole store"),
    (r"deleteSharedPreferences", "deletes a store"),
    (r"clearApplicationUserData", "clears the app's data"),
    (r"PACKAGE_REPLACED", "acts when the app is updated"),
    (r"VERSION_CODE|versionCode|longVersionCode", "asks the version number"),
    (r"lastUpdateTime|firstInstallTime", "asks when the app was updated"),
    (r"(filesDir|getFilesDir\(\)|dataDir)[^\n]*(delete|deleteRecursively)", "deletes from the app's files"),
]


def tool(name):
    found = sorted(glob.glob(os.path.join(SDK, "build-tools", "*", name)), key=lambda p: [int(x) if x.isdigit() else x for x in re.split(r"[.\-/]", p)])
    if not found: sys.exit(f"update_keeps: NOT RUN, no {name} in {SDK}/build-tools")
    return found[-1]


def run(*cmd):
    return subprocess.run(cmd, capture_output=True, text=True).stdout


def keeps(path):
    out = []
    for line in open(path, encoding="utf-8"):
        line = line.split("#", 1)[0].strip()
        if not line: continue
        kind, name = line.split()[:2]
        if kind not in ("id", "prefs", "dir", "file", "key", "type"): sys.exit(f"update_keeps: {path}: what is a '{kind}'?")
        out.append((kind, name))
    return out


def badging(apk):
    b = run(tool("aapt2"), "dump", "badging", apk)
    m = re.search(r"^package: name='([^']+)' versionCode='(\d+)'", b, re.M)
    if not m: sys.exit(f"update_keeps: {apk} cannot be read as an app")
    return m.group(1), int(m.group(2))


def manifest_says(apk):
    """sharedUserId and process names: an app whose user or process changes no longer finds its files as before."""
    x = run(tool("aapt2"), "dump", "xmltree", "--file", "AndroidManifest.xml", apk)
    return sorted(set(re.findall(r'android:(sharedUserId|process)\([^)]*\)="([^"]*)"', x)))


def signers(apk):
    """(the key that signs it now, every key it says it came from, oldest first)."""
    v = run(tool("apksigner"), "verify", "--print-certs", apk)
    now = re.findall(r"certificate SHA-256 digest: ([0-9a-f]{64})", v)
    line = run(tool("apksigner"), "lineage", "--in", apk, "--print-certs")
    came = re.findall(r"certificate SHA-256 digest: ([0-9a-f]{64})", line)
    if not now: return None, []
    return (came[-1] if came else now[0]), (came or [now[0]])


def dex_has(apk):
    """A function saying whether a name is one of the built code's strings (exactly, not as part of another)."""
    blob = b""
    with zipfile.ZipFile(apk) as z:
        for n in z.namelist():
            if re.fullmatch(r"classes\d*\.dex", n): blob += z.read(n)
    def has(name):
        raw = name.encode("utf-8")   # a string in a dex file: its length, its bytes, a zero
        return (bytes([len(raw)]) + raw + b"\0") in blob
    return has


def layer_faults(listed):
    faults = []
    names = {n for k, n in listed if k == "prefs"}
    for root, dirs, files in os.walk(LAYER):
        if os.sep + "test" + os.sep in root + os.sep: continue
        for f in files:
            if not f.endswith((".kt", ".java", "AndroidManifest.xml")): continue
            path = os.path.join(root, f); rel = os.path.relpath(path, ANDROID); text = open(path, encoding="utf-8").read()
            consts = dict(re.findall(r'\b(?:const\s+val|static\s+final\s+String)\s+(\w+)\s*=\s*"([^"]*)"', text))
            for arg in re.findall(r"getSharedPreferences\(\s*([^,\s)]+)", text):
                name = arg.strip('"') if arg.startswith('"') else consts.get(arg)
                if name is None: faults.append(f"{rel}: opens a store whose name cannot be read here ({arg}); name it plainly and list it in keeps.list")
                elif name not in names: faults.append(f"{rel}: opens the store '{name}', which android/keeps.list does not list")
            for pattern, what in NEVER:
                for m in re.finditer(pattern, text):
                    faults.append(f"{rel}:{text.count(chr(10), 0, m.start()) + 1}: {what} ({m.group(0)[:40]})")
    return faults


def last_release():
    found = [p for p in glob.glob(os.path.expanduser("~/eusuite-release/*/eutube-*.apk"))]
    key = lambda p: [int(x) if x.isdigit() else x for x in re.split(r"[.\-]", os.path.basename(os.path.dirname(p)))]
    found = [p for p in found if re.fullmatch(r"\d{4}-\d\d-\d\d(\.\d+)?", os.path.basename(os.path.dirname(p)))]
    return sorted(found, key=key)[-1] if found else None


def main(argv):
    args = [a for a in argv if not a.startswith("--")]
    last = None
    if "--last" in argv:
        last = argv[argv.index("--last") + 1]; args.remove(last)
    elif "--no-last" not in argv:
        last = os.environ.get("EU_LAST_EUTUBE") or last_release()
    if len(args) != 1: sys.exit(__doc__)
    apk = args[0]
    for p in [apk] + ([last] if last else []):
        if not os.path.isfile(p): sys.exit(f"update_keeps: no file {p}")
    listed = keeps(os.environ.get("EU_KEEPS_LIST") or os.path.join(ANDROID, "keeps.list"))
    want_id = [n for k, n in listed if k == "id"]
    if len(want_id) != 1: sys.exit("update_keeps: keeps.list names the app's id once")
    faults = []

    pkg, code = badging(apk)
    if pkg != want_id[0]: faults.append(f"the built app's id is {pkg}, not {want_id[0]}: Android would put it on BESIDE the one that holds everything")
    has = dex_has(apk)
    for kind, name in listed:
        if kind == "id": continue
        look = ("L" + name + ";") if kind == "type" else name
        if not has(look): faults.append(f"'{name}' ({kind}) is not a name the built app uses any more: what the last build kept under it would be left behind")
    faults += layer_faults(listed)

    said = "no earlier release on this computer: id, key and number were not compared with one"
    if last:
        lpkg, lcode = badging(last)
        if lpkg != pkg: faults.append(f"the last release is {lpkg}, this build is {pkg}")
        if code < lcode: faults.append(f"this build's number {code} is LOWER than the last release's {lcode}: Android refuses it, and a person would uninstall to get it on")
        now, came = signers(apk); lnow, lcame = signers(last)
        if now is None or lnow is None: faults.append("a signature could not be read")
        elif lnow in came: key = "signed with a key the last release's leads to"
        elif now in lcame: key = "signed with an earlier key of the family's: family-sign.sh (install-phone.sh, publish-release.sh) carries it to the last release's"
        else: faults.append(f"signed with {now[:16]}…, which the last release's key ({lnow[:16]}…) neither is nor came from: Android refuses it over the installed app")
        if manifest_says(apk) != manifest_says(last):
            faults.append(f"the app's user or process names changed: {manifest_says(last)} before, {manifest_says(apk)} now")
        has_last = dex_has(last)
        for kind, name in listed:
            look = ("L" + name + ";") if kind == "type" else name
            if kind != "id" and has_last(look) and not has(look) and f"'{name}'" not in " ".join(faults):
                faults.append(f"'{name}' was in the last release and is not in this build")
        if not faults: said = f"over {os.path.basename(last)} (number {lcode}): the same id, {key}, number {code}"
    if faults:
        print(f"eutube WOULD NOT KEEP everything ({os.path.basename(apk)}):")
        for f in faults: print("  NOT KEPT: " + f)
        return 1
    print(f"eutube keeps: {sum(1 for k, _ in listed if k != 'id')} stores under their names, nothing in the layer clears one; {said}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
