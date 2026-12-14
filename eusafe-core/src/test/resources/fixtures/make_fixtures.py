#!/usr/bin/env python3
"""
Writes the hand-built fixture vaults beside this file, from docs/EUSAFE_FORMAT.md alone.

Nothing of eusafe's own code is used: HKDF and AES-GCM come from the Python "cryptography" package, the
word list is the public BIP39 English list (read out of recovery/Recover.java, which checks its SHA-256).
So a fixture is what ANOTHER implementation of the written format produces, and FixturesTest then holds
eusafe to reading it. The nonces are fixed, so running this again writes the same bytes.

    python3 make_fixtures.py        (only when a fixture is added; the files are committed)

Fixtures:
  first-build/   the entry shape of the first build (2026-11-15): logins and notes only, no "kind"-specific
                 fields, no marks; two devices, an edit across devices, a deleted note, CRLF line ends in one
                 file, a sync tool's conflict copy holding the same lines again plus one of its own.
  later-eusafe/  format 1 as a LATER eusafe might write it: a kind this one does not know, keys it does not
                 know (top level, nested, inside an extra field), an entry numbered "v":2.
"""
import base64, hashlib, hmac, json, os, re, sys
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
    assert len(lst) == 2048 and hashlib.sha256(("\n".join(lst) + "\n").encode()).hexdigest() == \
        "2f5eed53a4727b4bf8880d8f3f199efc90e58503646d9ff8eff3a2ed3b24dbda", "not the BIP39 English list"
    bits = bin(int.from_bytes(ENTROPY, "big"))[2:].zfill(256) + bin(hashlib.sha256(ENTROPY).digest()[0])[2:].zfill(8)
    return [lst[int(bits[i:i + 11], 2)] for i in range(0, 264, 11)]

counter = [0]
def seal(obj):
    counter[0] += 1
    nonce = hashlib.sha256(b"fixture nonce %d" % counter[0]).digest()[:12]
    plain = json.dumps(obj, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    ct = AESGCM(KEY).encrypt(nonce, plain, ("EL1 " + KEY_ID).encode("ascii"))
    return "EL1 " + KEY_ID + " " + base64.b64encode(nonce + ct).decode("ascii")

def version(uid, dev, seq, at, **more):
    o = {"v": 1, "uid": uid, "dev": dev, "seq": seq, "at": at, "deleted": False}
    o.update(more)
    return o

def write(name, files, entries, note):
    root = os.path.join(HERE, name)
    os.makedirs(os.path.join(root, "eulock", "vault"), exist_ok=True)
    with open(os.path.join(root, "eulock", "eulock.json"), "w", newline="") as f:
        f.write(json.dumps({"kind": "eulock-vault", "format": 1, "keyId": KEY_ID, "created": 1731700000000}, indent=2) + "\n")
    for fname, (lines, end) in files.items():
        with open(os.path.join(root, "eulock", "vault", fname), "w", newline="") as f:
            f.write("".join(l + end for l in lines))
    with open(os.path.join(root, "expected.json"), "w", newline="") as f:
        f.write(json.dumps({"note": note, "words": " ".join(words()), "keyId": KEY_ID, "entries": entries}, indent=1, ensure_ascii=False) + "\n")

PHONE, DESK = "phone00000000001", "desk000000000002"
T = 1731700000000

def first_build():
    mail1 = version("a1" * 16, PHONE, 1, T + 1, kind="login", title="Mail", user="me@example.org", password="first pw",
                    urls=["mail.example.org"], notes="", totp="GEZDGNBVGY3TQOJQ", fields=[])
    mail2 = dict(mail1, dev=DESK, seq=1, at=T + 500, password='p"w\\2 ✓ é')
    note1 = version("b2" * 16, PHONE, 2, T + 2, kind="note", title="Old note", user="", password="", urls=[],
                    notes="line one\nline two", totp="", fields=[])
    note2 = dict(note1, seq=3, at=T + 3, deleted=True)
    bank = version("c3" * 16, DESK, 2, T + 600, kind="login", title="Bank", user="acct 42", password="from the desk",
                   urls=["https://bank.example.com/login", "androidapp://com.example.bank"], notes="ask for Ms. K",
                   totp="", fields=[{"name": "PIN", "value": "4821", "hidden": True}, {"name": "Branch", "value": "Main St", "hidden": False}])
    # the same time on two devices: the device id decides, on every device alike
    tie_p = version("d4" * 16, PHONE, 4, T + 900, kind="login", title="Tie", user="u", password="from the phone", urls=[], notes="", totp="", fields=[])
    tie_d = dict(tie_p, dev=DESK, seq=3, password="from the desk")
    only_in_copy = version("e5" * 16, DESK, 4, T + 950, kind="note", title="Written while two copies disagreed", user="", password="",
                           urls=[], notes="kept", totp="", fields=[])
    L = {id(o): seal(o) for o in (mail1, mail2, note1, note2, bank, tie_p, tie_d, only_in_copy)}
    files = {
        PHONE + ".eulock": ([L[id(mail1)], L[id(note1)], L[id(note2)], L[id(tie_p)]], "\n"),
        DESK + ".eulock": ([L[id(mail2)], L[id(bank)], L[id(tie_d)]], "\r\n"),
        DESK + " (conflicted copy 2026-11-16).eulock": ([L[id(mail2)], L[id(bank)], L[id(only_in_copy)]], "\n"),
    }
    def e(cur, order, **x):
        return dict({"uid": cur["uid"], "kind": cur["kind"], "title": cur["title"], "user": cur["user"], "password": cur["password"],
                     "notes": cur["notes"], "totp": cur["totp"], "urls": cur["urls"], "deleted": cur["deleted"],
                     "fields": [[f["name"], f["value"], f["hidden"]] for f in cur["fields"]],
                     "fav": False, "tags": [], "archived": False, "order": ["%s:%d" % (v["dev"], v["seq"]) for v in order]}, **x)
    entries = [e(mail2, [mail1, mail2]), e(note2, [note1, note2]), e(bank, [bank]), e(tie_p, [tie_d, tie_p]), e(only_in_copy, [only_in_copy])]
    write("first-build", files, entries, "the first build's entry shape, written by an independent implementation")

def later_eusafe():
    passkey = version("f6" * 16, PHONE, 1, T + 10, kind="passkey", title="Example passkey", user="me", password="", urls=["https://example.org"],
                      notes="", totp="", fields=[], fav=True, tags=["work"], archived=False,
                      passkey={"rp": "example.org", "cred": "AAECAwQ=", "counter": 7, "alg": [-7, -257]}, shared=[{"with": "someone", "can": "read"}])
    passkey["v"] = 2
    login = version("a7" * 16, PHONE, 2, T + 20, kind="login", title="Shop", user="me", password="shop pw", urls=["https://shop.example.com"],
                    notes="", totp="", fav=False, tags=[], archived=False, strength=4, seen={"last": T, "count": 3},
                    fields=[{"name": "Member since", "value": "2031-04-30", "hidden": False, "type": "date", "order": 2},
                            {"name": "Answer", "value": "blue", "hidden": True, "type": "text"}])
    files = {PHONE + ".eulock": ([seal(passkey), seal(login)], "\n")}
    def e(cur, **x):
        return dict({"uid": cur["uid"], "kind": cur["kind"], "title": cur["title"], "user": cur["user"], "password": cur["password"],
                     "notes": cur["notes"], "totp": cur["totp"], "urls": cur["urls"], "deleted": False,
                     "fields": [[f["name"], f["value"], f["hidden"]] for f in cur["fields"]],
                     "fav": cur["fav"], "tags": cur["tags"], "archived": False, "order": ["%s:%d" % (cur["dev"], cur["seq"])]}, **x)
    entries = [e(passkey, raw=passkey), e(login, raw=login)]
    write("later-eusafe", files, entries, "format 1 with a kind and keys this eusafe does not know, written by an independent implementation")

first_build(); later_eusafe()
print("key id", KEY_ID); print(" ".join(words()))
