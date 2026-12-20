#!/usr/bin/env python3
"""The family list euinstaller reads (docs/EUINSTALLER.md, "The list").

    scripts/release/make-index.py <release folder> <tag> [--key eu-index-key.pem] [--base URL] [--commit HASH]

Reads every .apk and .deb in the folder and writes, into the same folder,
    eu-index.json       what is in this release: each file's app, package, size, SHA-256, when it was built, its version
    eu-index.json.sig   that file's signature (ECDSA P-256, SHA-256, DER), made with the family's list key

euinstaller (phone) and eu-apply-updates fetch (computer) take nothing the list does not name, check every file's
SHA-256 against it, and believe the list only with a signature the public key they carry
(scripts/release/eu-index-public.pem) accepts. They also refuse a list older than the last one they believed, so an
old list cannot be replayed to hold an app back.

    scripts/release/make-index.py --verify <folder>    checks a folder's list as the apps do (signature, sizes, sums)
"""
import datetime
import glob
import hashlib
import json
import os
import re
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
PUBLIC = os.path.join(HERE, "eu-index-public.pem")
OWNER_REPO = "jimbonesgit/eusuite"
FORMAT = 1
STORE = "eu-store.json"
# what a package of the family may be called: on the phone com.eumeter.<word> (euhome's com.eumeter.eulock and eusafe's
# com.eumeter.keys among them), on the computer eu<letters/digits> (the helper installs nothing else either)
PHONE_PKG = re.compile(r"^com\.eumeter\.[a-z0-9]+$")
DESK_PKG = re.compile(r"^eu[a-z0-9]+$")


def die(msg):
    print(f"make-index: {msg}", file=sys.stderr)
    sys.exit(1)


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            h.update(b)
    return h.hexdigest()


def tool(name):
    found = sorted(glob.glob(os.path.expanduser(f"~/Android/Sdk/build-tools/*/{name}")),
                   key=lambda p: [int(x) if x.isdigit() else 0 for x in re.split(r"[./]", p)])
    if not found:
        die(f"no {name} in ~/Android/Sdk/build-tools")
    return found[-1]


def iso(ts):
    return datetime.datetime.fromtimestamp(ts, datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def app_of(file):
    # <app>-<date>.apk (publish-release.sh names them so); a .deb is named <package>_<version>_<arch>.deb
    return re.sub(r"-\d{4}-\d{2}-\d{2}$", "", os.path.basename(file).rsplit(".", 1)[0])


def phone_entry(path):
    badging = subprocess.run([tool("aapt2"), "dump", "badging", path], capture_output=True, text=True).stdout
    m = re.search(r"package: name='([^']+)' versionCode='([^']*)' versionName='([^']*)'", badging)
    if not m:
        die(f"not an APK aapt2 can read: {path}")
    pkg, code, name = m.groups()
    if not PHONE_PKG.match(pkg):
        die(f"{os.path.basename(path)} is {pkg}, not a package of the family")
    min_sdk = re.search(r"minSdkVersion:'(\d+)'", badging)
    certs = subprocess.run([tool("apksigner"), "verify", "--print-certs", path], capture_output=True, text=True).stdout
    signer = re.search(r"(?:Signer #1|V[0-9.]+ Signer):? certificate SHA-256 digest: ([0-9a-f]{64})", certs)
    return {
        "app": app_of(path), "package": pkg, "file": os.path.basename(path),
        "size": os.path.getsize(path), "sha256": sha256(path), "built": iso(os.path.getmtime(path)),
        "versionCode": int(code or 0), "versionName": name,
        "minSdk": int(min_sdk.group(1)) if min_sdk else 26,
        "signer": signer.group(1) if signer else "",
    }


def desk_entry(path):
    def field(f):
        return subprocess.run(["dpkg-deb", "-f", path, f], capture_output=True, text=True).stdout.strip()
    pkg = field("Package")
    if not DESK_PKG.match(pkg):
        die(f"{os.path.basename(path)} is the package '{pkg}', not one of the family")
    return {
        "app": pkg, "package": pkg, "file": os.path.basename(path),
        "size": os.path.getsize(path), "sha256": sha256(path), "built": iso(os.path.getmtime(path)),
        "version": field("Version"), "arch": field("Architecture"),
    }


def sign(index_path, key):
    subprocess.run(["openssl", "dgst", "-sha256", "-sign", key, "-out", index_path + ".sig", index_path], check=True)


def public_of(key):
    r = subprocess.run(["openssl", "ec", "-in", key, "-pubout"], capture_output=True, text=True)
    if r.returncode != 0:
        die(f"{key} is not an EC private key openssl can read")
    return r.stdout


def verify(folder, public=PUBLIC):
    idx = os.path.join(folder, "eu-index.json")
    r = subprocess.run(["openssl", "dgst", "-sha256", "-verify", public, "-signature", idx + ".sig", idx],
                       capture_output=True, text=True)
    if r.returncode != 0:
        die(f"the list's signature is NOT good ({r.stdout.strip() or r.stderr.strip()})")
    data = json.load(open(idx))
    bad = []
    files = data["phone"] + data["computer"]
    if "store" in data:
        files.append(data["store"])
        try:
            pages = json.load(open(os.path.join(folder, data["store"]["file"])))["apps"]
        except (OSError, ValueError) as e:
            die(f"the store's pages: {e}")
        files += [s for p in pages for s in p["shots"] + [p["icon"]]]
    for e in files:
        p = os.path.join(folder, e["file"])
        if not os.path.exists(p):
            bad.append(f"{e['file']}: missing")
        elif os.path.getsize(p) != e["size"] or sha256(p) != e["sha256"]:
            bad.append(f"{e['file']}: not the file the list names")
    if bad:
        die("; ".join(bad))
    print(f"list good: signed, {len(data['phone'])} phone apps and {len(data['computer'])} computer packages, every file as named"
          + (f", the store's {len(pages)} pages and their pictures" if "store" in data else ""))


def main(argv):
    if argv[:1] == ["--verify"] and len(argv) == 2:
        return verify(argv[1])
    if len(argv) < 2:
        die(__doc__.strip().splitlines()[2].strip())
    folder, tag = argv[0], argv[1]
    key = os.path.join(ROOT, "eu-index-key.pem")
    base = f"https://github.com/{OWNER_REPO}/releases/download/{tag}/"
    commit = subprocess.run(["git", "-C", ROOT, "rev-parse", "main"], capture_output=True, text=True).stdout.strip()
    rest = argv[2:]
    while rest:
        if rest[0] == "--key" and len(rest) > 1:
            key, rest = rest[1], rest[2:]
        elif rest[0] == "--commit" and len(rest) > 1:
            commit, rest = rest[1], rest[2:]
        elif rest[0] == "--base" and len(rest) > 1:
            base, rest = rest[1], rest[2:]
        else:
            die(f"what is {rest[0]}?")
    if not os.path.exists(key):
        die(f"no list key at {key} (DEVELOPER_STEPS.md, the key table: make it once, back it up)")
    pub = public_of(key)
    default_key = os.path.abspath(key) == os.path.join(ROOT, "eu-index-key.pem")
    if default_key and pub.strip() != open(PUBLIC).read().strip():
        die(f"{key} is not the key whose public half the apps carry ({PUBLIC}); a list signed with it would be refused")
    phone = [phone_entry(p) for p in sorted(glob.glob(os.path.join(folder, "*.apk")))]
    computer = [desk_entry(p) for p in sorted(glob.glob(os.path.join(folder, "*.deb")))]
    if not phone and not computer:
        die(f"nothing to list in {folder}")
    index = {
        "format": FORMAT,
        "published": iso(datetime.datetime.now(datetime.timezone.utc).timestamp()),
        "release": tag,
        # the source it was built from: a device whose own install came from the same source does not fetch it again
        "commit": commit,
        "base": base if base.endswith("/") else base + "/",
        "phone": phone,
        "computer": computer,
    }
    # the store's pages (store/build.py put them here first): the signed list vouches for them, they for their pictures
    store = os.path.join(folder, STORE)
    if os.path.exists(store):
        index["store"] = {"file": STORE, "size": os.path.getsize(store), "sha256": sha256(store)}
    out = os.path.join(folder, "eu-index.json")
    with open(out + ".tmp", "w") as f:
        json.dump(index, f, indent=1)
        f.write("\n")
    os.replace(out + ".tmp", out)
    sign(out, key)
    if default_key:
        verify(folder)
    else:   # (a key of the tests' own)
        with open(out + ".pub.tmp", "w") as f:
            f.write(pub)
        try:
            verify(folder, out + ".pub.tmp")
        finally:
            os.remove(out + ".pub.tmp")


if __name__ == "__main__":
    main(sys.argv[1:])
