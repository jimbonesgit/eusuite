#!/usr/bin/env python3
"""What must never ship, read from the built APK itself (eukeyboard/CLAUDE.md). Run by build.sh after signing; the
build fails if any line here is not so.

    python3 apk_test.py <eukeyboard.apk>

Reads the APK's own manifest with the SDK's aapt2 (no device, no network).
"""
import glob, hashlib, os, re, subprocess, sys, zipfile

# a keyboard that can reach a network can send what is typed: none of these, ever
NETWORK = ("android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE", "android.permission.ACCESS_WIFI_STATE",
           "android.permission.CHANGE_NETWORK_STATE", "android.permission.CHANGE_WIFI_STATE", "android.permission.BLUETOOTH",
           "android.permission.BLUETOOTH_CONNECT", "android.permission.NFC", "android.permission.NEARBY_WIFI_DEVICES")
# all it may ask (HeliBoard's, less Contacts): the system's personal dictionary, starting with the phone, the buzz
# of a key, and the family seam (signature-level: only apps signed with the family's key)
ALLOWED = {"android.permission.READ_USER_DICTIONARY", "android.permission.WRITE_USER_DICTIONARY",
           "android.permission.RECEIVE_BOOT_COMPLETED", "android.permission.VIBRATE",
           "com.eumeter.permission.FAMILY_SEAM",
           "com.eumeter.eukeyboard.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"}


def main(apk):
    sdk = os.environ.get("ANDROID_HOME", os.path.expanduser("~/Android/Sdk"))
    tools = sorted(glob.glob(os.path.join(sdk, "build-tools", "*", "aapt2")), key=lambda p: [int(x) if x.isdigit() else 0 for x in re.split(r"[./]", p)])
    if not tools: sys.exit("apk test: no aapt2 in the SDK's build-tools")
    out = subprocess.run([tools[-1], "dump", "badging", apk], check=True, capture_output=True, text=True).stdout
    perms = set(re.findall(r"uses-permission(?:-sdk-\d+)?: name='([^']+)'", out))
    bad = []
    m = re.search(r"package: name='([^']+)'", out)
    if not m or m.group(1) != "com.eumeter.eukeyboard": bad.append(f"the app id is {m.group(1) if m else None}, not com.eumeter.eukeyboard")
    # the family's one version number, as the checkout has it (gradle/eu-version.properties): Android then refuses
    # an older build over a newer one
    vp = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "..", "gradle", "eu-version.properties")
    want = re.search(r"^code=(\d+)$", open(vp, encoding="utf-8").read(), re.M)
    got = re.search(r"versionCode='(\d+)'", out)
    if not want or not got or got.group(1) != want.group(1):
        bad.append(f"its versionCode is {got.group(1) if got else None}, not the family's {want.group(1) if want else None} (gradle/eu-version.properties)")
    for p in NETWORK:
        if p in perms: bad.append(f"it asks for {p}: eukeyboard has NO network permission, ever")
    if "android.permission.READ_CONTACTS" in perms: bad.append("it asks for Contacts")
    extra = perms - ALLOWED
    if extra: bad.append(f"permissions nobody agreed to: {sorted(extra)}")
    if not re.search(r"application-label(?:-[\w-]+)?:'eukeyboard'", out): bad.append("its name is not eukeyboard")
    # the manifest as a tree: what another app on the phone can reach, and what the system may copy out
    tree = subprocess.run([tools[-1], "dump", "xmltree", "--file", "AndroidManifest.xml", apk], check=True, capture_output=True, text=True).stdout
    nodes = []          # (indent, tag, {attribute: value}), in the file's order
    for line in tree.splitlines():
        indent = len(line) - len(line.lstrip())
        e = re.match(r"\s*E: (\S+)", line)
        a = re.match(r"\s*A: (?:\S+?:)?([A-Za-z]+)(?:\(0x[0-9a-f]+\))?=(?:\"([^\"]*)\"|(\S+))", line)
        if e: nodes.append((indent, e.group(1), {}))
        elif a and nodes: nodes[-1][2][a.group(1)] = a.group(2) if a.group(2) is not None else a.group(3)
    yes = ("true", "0xffffffff")
    app = [n for n in nodes if n[1] == "application"]
    if len(app) != 1: bad.append("the manifest has no single <application>")
    else:
        if app[0][2].get("allowBackup") != "false": bad.append("android:allowBackup is not false: the system's backup would carry out the learnt words, the typing history and the clipboard")
        if app[0][2].get("debuggable") in yes and not os.environ.get("EUKEYBOARD_DEBUG_BUILD"): bad.append("it is debuggable")
    # every part another app can address, by name: a new one is a new door and must be looked at before it ships
    OPEN = {"activity": {"helium314.keyboard.settings.SettingsActivity",
                         "helium314.keyboard.latin.spellcheck.SpellCheckerSettingsActivity"},
            "activity-alias": set(),
            "service": {"helium314.keyboard.latin.LatinIME", "helium314.keyboard.latin.spellcheck.AndroidSpellCheckerService"},
            "receiver": {"helium314.keyboard.latin.SystemBroadcastReceiver", "androidx.profileinstaller.ProfileInstallReceiver"},
            "provider": {"com.eumeter.eukeyboard.words.EuKeyboardFamilyProvider"}}
    # these two are open only to the system itself, which is the only holder of the permission each asks
    SYSTEM_ONLY = {"helium314.keyboard.latin.LatinIME": "android.permission.BIND_INPUT_METHOD",
                   "helium314.keyboard.latin.spellcheck.AndroidSpellCheckerService": "android.permission.BIND_TEXT_SERVICE",
                   "androidx.profileinstaller.ProfileInstallReceiver": "android.permission.DUMP"}
    # HeliBoard's door for a dictionary file handed in by another app is shut (Jim, 2026-12-22): no screen of the
    # keyboard offers to "view" anything
    if "android.intent.action.VIEW" in tree: bad.append("a screen offers to open a file handed in by another app (android.intent.action.VIEW)")
    seen = {}
    for i, (indent, tag, at) in enumerate(nodes):
        if tag not in OPEN: continue
        filtered = False
        for deeper in nodes[i + 1:]:
            if deeper[0] <= indent: break
            if deeper[1] == "intent-filter": filtered = True
        name = at.get("name")
        # no android:exported and an intent filter: open, by Android's old rule
        if not (at.get("exported") in yes or (at.get("exported") is None and filtered)): continue
        seen.setdefault(tag, set()).add(name)
        if name in SYSTEM_ONLY and at.get("permission") != SYSTEM_ONLY[name]: bad.append(f"{name} is open without {SYSTEM_ONLY[name]}")
        if name == "com.eumeter.eukeyboard.words.EuKeyboardFamilyProvider":
            if at.get("permission") != "com.eumeter.permission.FAMILY_SEAM": bad.append("the family's door does not ask for the family's permission")
            if at.get("grantUriPermissions") in yes: bad.append("the family's door can hand out single files")
    for kind, found in seen.items():
        if found - OPEN[kind]: bad.append(f"another app can reach a {kind} the layer does not know: {sorted(found - OPEN[kind])}")
    if "com.eumeter.eukeyboard.words.EuKeyboardFamilyProvider" not in seen.get("provider", set()): bad.append("the family's door is not there")
    level = [at.get("protectionLevel") for _, tag, at in nodes if tag == "permission" and at.get("name") == "com.eumeter.permission.FAMILY_SEAM"]
    if level != ["0x00000002"]: bad.append(f"the family's permission is not signature-level here ({level}): any app could ask for it")
    with zipfile.ZipFile(apk) as z:
        names = z.namelist()
        manifest = z.read("AndroidManifest.xml")
    # the binary manifest holds its strings as UTF-16 or UTF-8: either way the word must not be in it
    for word in ("android.permission.INTERNET",):
        if word.encode() in manifest or word.encode("utf-16-le") in manifest: bad.append(f"the manifest's own bytes hold {word}")
    libs = [n for n in names if n.startswith("lib/") and n.endswith(".so")]
    if not any(n == "lib/arm64-v8a/libeuswipe.so" for n in libs): bad.append("no lib/arm64-v8a/libeuswipe.so: this build cannot swipe")
    if not any(n == "lib/arm64-v8a/libjni_latinime.so" for n in libs): bad.append("no lib/arm64-v8a/libjni_latinime.so")
    # ours, HeliBoard's, and AndroidX's own path library (open, Apache-2.0, part of the Compose toolkit the settings use)
    # and Mozc's (open, BSD-3-Clause, built by mozc-build.sh from the pinned commit)
    strange = [n for n in libs if os.path.basename(n) not in ("libeuswipe.so", "libjni_latinime.so", "libandroidx.graphics.path.so", "libmozc.so")]
    if strange: bad.append(f"a library the layer does not know: {strange}")
    if any("latinimegoogle" in n for n in names): bad.append("Google's glide library is in the APK")
    for need in ("assets/euswipe/LICENSE-swipe-engine.txt", "assets/euswipe/FUTO-SWIPE-DATA-LICENSE.txt",
                 "assets/dicts/main_fr.dict", "assets/dicts/main_en-US.dict", "assets/dicts/main_en-GB.dict"):
        if need not in names: bad.append(f"{need} is not in the APK")
    # the swipe model: the pinned file or none. A build for other people (build.sh --release) must have it.
    model = "assets/euswipe/swipe-model.bin" in names
    if model:
        pin = re.search(r'^MODEL_SHA256 = "([0-9a-f]{64})"$', open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "apply.py"), encoding="utf-8").read(), re.M)
        with zipfile.ZipFile(apk) as z: got_model = hashlib.sha256(z.read("assets/euswipe/swipe-model.bin")).hexdigest()
        if not pin or got_model != pin.group(1): bad.append("the swipe model in the APK is not the pinned file (apply.py MODEL_SHA256)")
    elif os.environ.get("EUKEYBOARD_NEEDS_MODEL"):
        bad.append("no swipe model in a release build: run eukeyboard/fetch.sh --model first")
    # the names emoji are searched by: the two pinned files with their notice, or none. A release must have them.
    emoji = sorted(n for n in names if n.startswith("assets/dicts/emoji_"))
    if emoji:
        text = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "apply.py"), encoding="utf-8").read()
        pins = dict(re.findall(r'^    "(emoji_[a-z]+\.dict)": "([0-9a-f]{64})",', text, re.M))
        if emoji != sorted("assets/dicts/" + f for f in pins): bad.append(f"the emoji dictionaries in the APK are {emoji}, not the pinned two")
        with zipfile.ZipFile(apk) as z:
            for n in emoji:
                if hashlib.sha256(z.read(n)).hexdigest() != pins.get(os.path.basename(n)): bad.append(f"{n} is not the pinned file (apply.py EMOJI_SHA256)")
            if "assets/euemoji/LICENSE-emoji-names.txt" not in names: bad.append("the emoji dictionaries are in the APK without their notice")
            else:
                notice = z.read("assets/euemoji/LICENSE-emoji-names.txt").decode("utf-8", "replace")
                for word in ("UNICODE LICENSE V3", "GNU AFFERO GENERAL PUBLIC LICENSE"):
                    if word not in notice: bad.append(f"the emoji names' notice lacks {word}")
    elif os.environ.get("EUKEYBOARD_NEEDS_MODEL"):
        bad.append("no emoji names in a release build: run eukeyboard/fetch.sh --emoji first")
    # the French dictionary: the pinned one with next-word data and its notice, or HeliBoard's own. A release must
    # have the pinned one.
    if "assets/dicts/main_fr.dict" in names:
        text = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "apply.py"), encoding="utf-8").read()
        pin = re.search(r'^FRENCH_SHA256 = "([0-9a-f]{64})"', text, re.M)
        with zipfile.ZipFile(apk) as z:
            ours = bool(pin) and hashlib.sha256(z.read("assets/dicts/main_fr.dict")).hexdigest() == pin.group(1)
            notice = z.read("assets/eufrench/NOTICE-french-dictionary.txt").decode("utf-8", "replace") if "assets/eufrench/NOTICE-french-dictionary.txt" in names else None
        if ours and (notice is None or "creativecommons.org/licenses/by/4.0" not in notice): bad.append("the French dictionary with next-word data is in the APK without its CC BY 4.0 notice")
        if not ours and notice is not None: bad.append("the French dictionary's notice is in the APK but the dictionary is not the pinned file (apply.py FRENCH_SHA256)")
        if not ours and os.environ.get("EUKEYBOARD_NEEDS_MODEL"): bad.append("no French dictionary with next-word data in a release build: run eukeyboard/fetch.sh --french first")
    # Japanese: the two keyboards are always there; Mozc is there whole or not at all. Whole is its library for both
    # kinds of processor phones have, its dictionary, the class it ties itself to, and every licence it comes under.
    for need in ("assets/layouts/main/japanese_12.json", "assets/layouts/functional/functional_keys_japanese_12.json"):
        if need not in names: bad.append(f"{need} is not in the APK")
    mozc_libs = sorted(n.split("/")[1] for n in libs if os.path.basename(n) == "libmozc.so")
    MOZC = ("assets/mozc/mozc.data", "assets/mozc/LICENSE-mozc.txt", "assets/mozc/LICENSE-mozc-dictionary.txt",
            "assets/mozc/mozc-credits.html", "assets/mozc/CREDITS-mozc.txt")
    mozc = bool(mozc_libs) or any(n.startswith("assets/mozc/") for n in names)
    if mozc:
        for need in MOZC:
            if need not in names: bad.append(f"Mozc is in the APK without {need}")
        for kind in ("arm64-v8a", "armeabi-v7a"):
            if kind not in mozc_libs: bad.append(f"Mozc is in the APK without its library for {kind}")
        with zipfile.ZipFile(apk) as z:
            dex = b"".join(z.read(n) for n in names if re.fullmatch(r"classes\d*\.dex", n))
            if "assets/mozc/mozc.data" in names and z.getinfo("assets/mozc/mozc.data").file_size < 10_000_000: bad.append("Mozc's dictionary in the APK is too small to be it")
        for word in (b"Lcom/google/android/apps/inputmethod/libs/mozc/session/MozcJni;", b"evalCommand", b"onPostLoad", b"getDataVersion"):
            if word not in dex: bad.append(f"the shrunk app lost {word.decode()}: Mozc's library could not tie itself to it")
        if os.environ.get("EUKEYBOARD_NEEDS_MOZC") and mozc_libs != ["arm64-v8a", "armeabi-v7a"]:
            bad.append(f"a release carries Mozc for the two kinds of processor phones have, not {mozc_libs}")
    elif os.environ.get("EUKEYBOARD_NEEDS_MOZC"):
        bad.append("no Mozc in a release build: run eukeyboard/fetch.sh --mozc, then eukeyboard/android/mozc-build.sh")
    if bad: sys.exit("eukeyboard's APK is not right:\n  " + "\n  ".join(bad))
    print(f"apk good: no network permission, no system backup, {sum(len(v) for v in seen.values())} parts open to other apps (all known), {len(perms)} permissions ({', '.join(sorted(p.split('.')[-1] for p in perms))}), "
          f"swipe engine {'with its model' if model else 'WITHOUT a model (shape alone)'}, French and English dictionaries inside, "
          f"Japanese {'by Mozc (' + ', '.join(mozc_libs) + ') with its licences' if mozc else 'WITHOUT Mozc (keys as they are)'}")


if __name__ == "__main__":
    main(sys.argv[1])
