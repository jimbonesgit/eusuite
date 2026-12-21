#!/usr/bin/env python3
"""What must never ship, read from the built APK itself (eukeyboard/CLAUDE.md). Run by build.sh after signing; the
build fails if any line here is not so.

    python3 apk_test.py <eukeyboard.apk>

Reads the APK's own manifest with the SDK's aapt2 (no device, no network).
"""
import glob, os, re, subprocess, sys, zipfile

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
    strange = [n for n in libs if os.path.basename(n) not in ("libeuswipe.so", "libjni_latinime.so", "libandroidx.graphics.path.so")]
    if strange: bad.append(f"a library the layer does not know: {strange}")
    if any("latinimegoogle" in n for n in names): bad.append("Google's glide library is in the APK")
    for need in ("assets/euswipe/LICENSE-swipe-engine.txt", "assets/euswipe/FUTO-SWIPE-DATA-LICENSE.txt",
                 "assets/dicts/main_fr.dict", "assets/dicts/main_en-US.dict", "assets/dicts/main_en-GB.dict"):
        if need not in names: bad.append(f"{need} is not in the APK")
    model = "assets/euswipe/swipe-model.bin" in names
    if bad: sys.exit("eukeyboard's APK is not right:\n  " + "\n  ".join(bad))
    print(f"apk good: no network permission, {len(perms)} permissions ({', '.join(sorted(p.split('.')[-1] for p in perms))}), "
          f"swipe engine {'with its model' if model else 'WITHOUT a model (shape alone)'}, French and English dictionaries inside")


if __name__ == "__main__":
    main(sys.argv[1])
