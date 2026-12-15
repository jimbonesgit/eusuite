#!/usr/bin/env python3
"""
Writes fixtures/with-files: a vault whose entries keep FILES, from docs/EUSAFE_FORMAT.md §15 alone.

As make_fixtures.py: nothing of eusafe's own code is used (HKDF by hand, AES-GCM from the Python "cryptography"
package), nonces and keys are fixed so the bytes repeat, and FixturesTest / FilesRecoveryTest then hold eusafe
and Recover.java to reading it. What is in it:

  Passport      two files, the larger in four chunks; the second was put on by the OTHER device at the same
                moment the first device edited the entry: both files are on the entry (§15.3), and the edit stands.
  Server        a file on it; a file taken off (its sealed bytes still in files/); a file erased for good (its
                sealed bytes gone, its name left); a file a later eusafe attached its own way ("v":2), kept and named.
  Old login     as before files existed: no "files" key at all.

    python3 make_files_fixture.py        (only when the fixture changes; the files are committed)
"""
import base64, hashlib, hmac, json, os, re, struct
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

HERE = os.path.dirname(os.path.abspath(__file__))
ENTROPY = bytes.fromhex("00112233445566778899aabbccddeeff" "0f1e2d3c4b5a69788796a5b4c3d2e1f0")

def hkdf(ikm, info, n):
    prk = hmac.new(b"eulock/v1", ikm, hashlib.sha256).digest()
    out, t, i = b"", b"", 1
    while len(out) < n:
        t = hmac.new(prk, t + info + bytes([i]), hashlib.sha256).digest(); out += t; i += 1
    return out[:n]

KEY = hkdf(ENTROPY, b"vault-key", 32)
KEY_ID = hkdf(ENTROPY, b"key-id", 8).hex()

def words():
    src = open(os.path.join(HERE, "../../../../recovery/Recover.java"), encoding="utf-8").read()
    lst = re.search(r'WORDS\s*=\s*((?:\s*"[a-z ]*"\s*\+?)+)', src).group(1)
    lst = " ".join(re.findall(r'"([a-z ]*)"', lst)).split()
    assert len(lst) == 2048
    bits = bin(int.from_bytes(ENTROPY, "big"))[2:].zfill(256) + bin(hashlib.sha256(ENTROPY).digest()[0])[2:].zfill(8)
    return [lst[int(bits[i:i + 11], 2)] for i in range(0, 264, 11)]

counter = [0]
def nonce():
    counter[0] += 1
    return hashlib.sha256(b"files fixture nonce %d" % counter[0]).digest()[:12]

def seal(obj):
    n = nonce()
    plain = json.dumps(obj, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    return "EL1 " + KEY_ID + " " + base64.b64encode(n + AESGCM(KEY).encrypt(n, plain, ("EL1 " + KEY_ID).encode("ascii"))).decode("ascii")

# ---- §15.1: one sealed file -----------------------------------------------------------------------------
def padded(n, floor=4096):
    if n < 2: return max(n, floor)
    e = n.bit_length() - 1                     # floor(log2 n)
    s = (e.bit_length() - 1) + 1               # floor(log2 e) + 1
    z = e - s
    if z <= 0: return max(n, floor)
    mask = (1 << z) - 1
    return max((n + mask) & ~mask, floor)

def blob(fid, key, plain, chunk=65536, floor=4096):
    idb = bytes.fromhex(fid)
    out = b"EUF1" + idb + struct.pack(">I", chunk)
    stream = plain + bytes(padded(len(plain), floor) - len(plain))
    parts = [stream[i:i + chunk] for i in range(0, len(stream), chunk)] or [b""]
    for i, p in enumerate(parts):
        aad = b"EUF1" + idb + struct.pack(">I", chunk) + struct.pack(">Q", i) + (b"\x01" if i == len(parts) - 1 else b"\x00")
        n = nonce()
        out += n + AESGCM(key).encrypt(n, p, aad)
    return out

blobs = {}
def a_file(n, name, data, typ, added, at, by, chunk=65536):
    fid = hashlib.sha256(b"file id %d" % n).hexdigest()[:32]
    key = hashlib.sha256(b"file key %d" % n).digest()
    blobs[fid] = blob(fid, key, data, chunk)
    return {"id": fid, "name": name, "size": len(data), "type": typ, "sha256": hashlib.sha256(data).hexdigest(),
            "key": base64.b64encode(key).decode(), "added": added, "at": at, "by": by}

PHONE, DESK = "phone00000000001", "desk000000000002"
T = 1797300000000
def version(uid, dev, seq, at, **more):
    o = {"v": 1, "uid": uid, "dev": dev, "seq": seq, "at": at, "deleted": False}
    o.update(more)
    return o

SCAN = bytes((i * 7 + 3) % 256 for i in range(3000))
CODES = "recovery codes — 1111-2222, 3333-4444 ✓\n".encode("utf-8")
KEYFILE = b"-----BEGIN OPENSSH PRIVATE KEY-----\nnot a real key, a made-up one\n-----END OPENSSH PRIVATE KEY-----\n"

# Passport: the phone makes it and adds the scan (four chunks of 1024); then, apart, the desk adds the codes
# and the phone edits its notes a moment later. The newer version (the phone's) names only the scan: the entry
# still has both files.
uid_p = "aa" * 16
scan = a_file(1, "passport scan.png", SCAN, "image/png", T + 10, T + 10, PHONE, chunk=1024)
codes = a_file(2, "codes — ünïcode.txt", CODES, "text/plain", T + 20, T + 20, DESK)
base_p = dict(kind="identity", title="Passport", user="", password="", urls=[], notes="", totp="", fields=[{"name": "First names", "value": "Anna Nora", "hidden": False}])
p1 = version(uid_p, PHONE, 1, T + 1, **base_p)
p2 = version(uid_p, PHONE, 2, T + 10, **base_p, files=[scan])
p3 = version(uid_p, DESK, 1, T + 20, **base_p, files=[scan, codes])
p4 = version(uid_p, PHONE, 3, T + 30, **dict(base_p, notes="renewed in 2026"), files=[scan])

# Server: a key file on it; one file taken off (kept); one erased for good (no sealed bytes); one a later eusafe attached.
uid_s = "bb" * 16
keyf = a_file(3, "id_ed25519", KEYFILE, "", T + 40, T + 40, DESK)
off = a_file(4, "old notes.txt", b"taken off, still kept\n", "text/plain", T + 41, T + 41, DESK)
gone = a_file(5, "erased.bin", b"erased for good", "", T + 42, T + 42, DESK)
del blobs[gone["id"]]
later = {"id": "ee" * 16, "name": "shared with someone.bin", "size": 9, "v": 2, "wrap": {"how": "x25519", "to": "someone"}, "added": T + 43, "at": T + 43, "by": DESK}
base_s = dict(kind="server", title="Server", user="root", password="s3rver", urls=[], notes="", totp="", fields=[{"name": "Host", "value": "host.example.org", "hidden": False}])
s1 = version(uid_s, DESK, 2, T + 43, **base_s, files=[keyf, off, gone, later])
s2 = version(uid_s, DESK, 3, T + 50, **base_s, files=[keyf, gone, later], nofiles=[{"id": off["id"], "at": T + 50, "by": DESK}])
s3 = version(uid_s, DESK, 4, T + 60, **base_s, files=[keyf, later], nofiles=[{"id": gone["id"], "at": T + 60, "by": DESK}], erased=[{"id": gone["id"], "at": T + 60}])

uid_o = "cc" * 16
o1 = version(uid_o, PHONE, 4, T + 70, kind="login", title="Old login", user="me", password="as before files", urls=["https://old.example.org"], notes="", totp="", fields=[])

root = os.path.join(HERE, "with-files")
os.makedirs(os.path.join(root, "eulock", "vault"), exist_ok=True); os.makedirs(os.path.join(root, "eulock", "files"), exist_ok=True)
with open(os.path.join(root, "eulock", "eulock.json"), "w", newline="") as f:
    f.write(json.dumps({"kind": "eulock-vault", "format": 1, "keyId": KEY_ID, "created": T}, indent=2) + "\n")
for name, lines in {PHONE + ".eulock": [p1, p2, p4, o1], DESK + ".eulock": [p3, s1, s2, s3]}.items():
    with open(os.path.join(root, "eulock", "vault", name), "w", newline="") as f:
        f.write("".join(seal(l) + "\n" for l in lines))
for fid, b in blobs.items():
    with open(os.path.join(root, "eulock", "files", fid + ".eufile"), "wb") as f: f.write(b)

def e(cur, order, **x):
    return dict({"uid": cur["uid"], "kind": cur["kind"], "title": cur["title"], "user": cur["user"], "password": cur["password"],
                 "notes": cur["notes"], "totp": cur["totp"], "urls": cur["urls"], "deleted": cur["deleted"],
                 "fields": [[f["name"], f["value"], f["hidden"]] for f in cur["fields"]],
                 "fav": False, "tags": [], "archived": False, "order": ["%s:%d" % (v["dev"], v["seq"]) for v in order]}, **x)
def said(f): return [f["name"], f["size"], f.get("sha256", "")]
entries = [
    e(p4, [p1, p2, p3, p4], files=[said(scan), said(codes)], filesOff=[], filesErased=[]),
    e(s3, [s1, s2, s3], files=[said(keyf), said(later)], filesOff=[said(off)], filesErased=["erased.bin"]),
    e(o1, [o1], files=[], filesOff=[], filesErased=[]),
]
with open(os.path.join(root, "expected.json"), "w", newline="") as f:
    f.write(json.dumps({"note": "entries that keep files, written from docs/EUSAFE_FORMAT.md §15 by an independent implementation",
                        "words": " ".join(words()), "keyId": KEY_ID, "entries": entries,
                        "blobSizes": {fid: len(b) for fid, b in blobs.items()}}, indent=1, ensure_ascii=False) + "\n")
print("key id", KEY_ID, "; sealed files:", {k: len(v) for k, v in blobs.items()})
