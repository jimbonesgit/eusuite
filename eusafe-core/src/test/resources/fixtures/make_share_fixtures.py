#!/usr/bin/env python3
"""Sharing, written from docs/EUSAFE_FORMAT.md §18 to §20 alone, by another implementation (Python's
`cryptography`): the keys of three phrases, a person's code, one collection with two key lines and three entry
lines by two people, and a sealed page's box. ShareVectorsTest holds eusafe to them. Nothing here is random:
run again, it writes the same bytes.

    python3 make_share_fixtures.py        (from this folder; writes sharing/)
"""
import base64, hashlib, hmac, json, os, re, sys
from cryptography.hazmat.primitives.asymmetric.x25519 import X25519PrivateKey, X25519PublicKey
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives import serialization as ser

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "sharing")
RAW = dict(encoding=ser.Encoding.Raw, format=ser.PublicFormat.Raw)

def words_list():
    src = open(os.path.join(HERE, "../../../main/kotlin/com/eumeter/keys/core/Bip39Words.kt")).read()
    ws = [w for chunk in re.findall(r'"([a-z ]+)"', src) for w in chunk.split()]
    assert len(ws) == 2048 and hashlib.sha256(("\n".join(ws) + "\n").encode()).hexdigest() == "2f5eed53a4727b4bf8880d8f3f199efc90e58503646d9ff8eff3a2ed3b24dbda"
    return ws
WORDS = words_list()

def hk_extract(salt, ikm): return hmac.new(salt, ikm, hashlib.sha256).digest()
def hk_expand(prk, info, n):
    out, t, c = b"", b"", 1
    while len(out) < n:
        t = hmac.new(prk, t + info + bytes([c]), hashlib.sha256).digest(); out += t; c += 1
    return out[:n]
def b64u(b): return base64.urlsafe_b64encode(b).rstrip(b"=").decode()
def b64(b): return base64.b64encode(b).decode()
def sha(b): return hashlib.sha256(b).digest()

class Me:
    def __init__(self, entropy, name):
        prk = hk_extract(b"eulock/v1", entropy)
        self.entropy = entropy; self.name = name
        self.x = X25519PrivateKey.from_private_bytes(hk_expand(prk, b"share-x25519", 32))
        self.eseed = hk_expand(prk, b"share-ed25519", 32)
        self.e = Ed25519PrivateKey.from_private_bytes(self.eseed)
        self.xpub = self.x.public_key().public_bytes(**RAW); self.epub = self.e.public_key().public_bytes(**RAW)
        self.id = sha(b"eusafe-person-id v1\0" + self.xpub + self.epub)
        bits = "".join(f"{b:08b}" for b in self.id)[:110]
        self.words = [WORDS[int(bits[i:i + 11], 2)] for i in range(0, 110, 11)]
    def code(self):
        n = self.name.encode()
        sig = self.e.sign(b"eusafe-person v1\0" + self.xpub + self.epub + n)
        return "eusafe-person:1:" + b64u(self.xpub + self.epub) + ":" + b64u(sig) + ":" + (b64u(n) if n else "")
    def member(self): return {"x": b64u(self.xpub), "e": b64u(self.epub), "name": self.name}

def det(tag, n):   # "random" bytes that repeat
    out = b""; i = 0
    while len(out) < n: out += sha(b"share-fixture " + tag.encode() + bytes([i])); i += 1
    return out[:n]

class Key:
    def __init__(self, k):
        self.k = k; prk = hk_extract(b"eusafe-share v1", k)
        self.kid = hk_expand(prk, b"key-id", 8).hex(); self.line = hk_expand(prk, b"line-key", 32); self.ctl = hk_expand(prk, b"control-key", 32)

def key_line(owner, salt, cid, n, prev, name, members, old, closed, at, dev, tag):
    key = Key(det(tag + " K", 32))
    eph = X25519PrivateKey.from_private_bytes(det(tag + " eph", 32)); ephpub = eph.public_key().public_bytes(**RAW)
    slots = b""
    for i, m in enumerate(members):
        s = eph.exchange(X25519PublicKey.from_public_bytes(m.xpub))
        okm = hk_expand(hk_extract(b"eusafe-share v1", s), b"handed" + bytes.fromhex(cid) + ephpub + m.xpub, 40)
        nonce = det(f"{tag} slot {i}", 12)
        slots += okm[32:] + nonce + AESGCM(okm[:32]).encrypt(nonce, key.k, f"ESK1 {cid} {key.kid}".encode())
    handed = b64(ephpub + slots)
    cs = Ed25519PrivateKey.from_private_bytes(hk_expand(hk_extract(b"eusafe-share v1", owner.eseed), b"collection-sign" + salt, 32))
    body = json.dumps({"v": 1, "owner": b64u(owner.epub), "salt": b64u(salt), "csign": b64u(cs.public_key().public_bytes(**RAW)), "n": n, "prev": prev, "name": name, "single": False,
                       "members": [m.member() for m in members], "old": {k.kid: b64u(k.k) for k in old}, "closed": closed, "at": at, "dev": dev},
                      ensure_ascii=False, separators=(",", ":")).encode()
    head = f"{cid} {key.kid} {handed}"
    sig = owner.e.sign(b"eusafe-share key v1\0" + head.encode() + b"\0" + body)
    nonce = det(tag + " body", 12)
    inner = f"ESK1 {head} " + b64(nonce + AESGCM(key.ctl).encrypt(nonce, sig + body, f"ESK1 {head}".encode()))
    return inner + " " + b64(cs.sign(b"eusafe-share outer v1\0" + inner.encode())), key

def entry_line(who, cid, key, obj, tag):
    obj = dict(obj, by=b64u(who.epub))
    js = json.dumps(obj, ensure_ascii=False, separators=(",", ":")).encode()
    sig = who.e.sign(b"eusafe-share line v1\0" + f"{cid} {key.kid}".encode() + b"\0" + js)
    nonce = det(tag, 12)
    return f"ESL1 {cid} {key.kid} " + b64(nonce + AESGCM(key.line).encrypt(nonce, sig + js, f"ESL1 {cid} {key.kid}".encode()))

def main():
    ada = Me(bytes(32), "Ada"); ben = Me(bytes.fromhex("00112233445566778899aabbccddeeff0f1e2d3c4b5a69788796a5b4c3d2e1f0"), "Ben Ö")
    cy = Me(bytes(range(32)), "")
    people = [{"entropy": m.entropy.hex(), "name": m.name, "xPub": m.xpub.hex(), "ePub": m.epub.hex(), "personId": m.id.hex(), "words": m.words, "code": m.code()} for m in (ada, ben, cy)]
    salt = det("salt", 16)
    cid = sha(b"eusafe-share id v1\0" + ada.epub + salt)[:16].hex()
    DA, DB = "aaaaaaaaaaaaaaaa", "bbbbbbbbbbbbbbbb"
    k1line, k1 = key_line(ada, salt, cid, 1, [], "Household", [ada], [], [], 1_800_000_000_000, DA, "k1")
    e1 = entry_line(ada, cid, k1, {"v": 1, "uid": "11" * 16, "dev": DA, "seq": 1, "at": 1_800_000_000_100, "deleted": False, "kind": "login", "title": "Router",
                                    "user": "admin", "password": "first-pw", "urls": ["https://router.example"], "notes": "", "totp": "", "fields": [], "prev": ""}, "e1")
    k2line, k2 = key_line(ada, salt, cid, 2, [hashlib.sha256(k1line.encode()).hexdigest()], "Household", [ada, ben], [k1], [], 1_800_000_000_200, DA, "k2")
    e2 = entry_line(ben, cid, k2, {"v": 1, "uid": "11" * 16, "dev": DB, "seq": 1, "at": 1_800_000_000_300, "deleted": False, "kind": "login", "title": "Router",
                                    "user": "admin", "password": "second-pw", "urls": ["https://router.example"], "notes": "changed by Ben", "totp": "", "fields": [],
                                    "later": {"kept": True}, "prev": ""}, "e2")
    e3 = entry_line(ben, cid, k2, {"v": 1, "uid": "22" * 16, "dev": DB, "seq": 2, "at": 1_800_000_000_400, "deleted": False, "kind": "wifi", "title": "Gästenetz",
                                    "user": "", "password": "wlan pass ✓", "urls": [], "notes": "", "totp": "",
                                    "fields": [{"name": "Network name", "value": "guests", "hidden": False}], "prev": hashlib.sha256(e2.encode()).hexdigest()}, "e3")
    d = os.path.join(OUT, "collection", "shared", cid); os.makedirs(d, exist_ok=True)
    open(os.path.join(d, DA + ".eushare"), "w").write(k1line + "\n" + e1 + "\n" + k2line + "\n")
    open(os.path.join(d, DB + ".eushare"), "w").write(e2 + "\n" + e3 + "\n")
    # the sealed page's box
    code_entropy = det("outsider code", 16)
    bits = "".join(f"{b:08b}" for b in code_entropy) + f"{sha(code_entropy)[0]:08b}"[:4]
    code = " ".join(WORDS[int(bits[i:i + 11], 2)] for i in range(0, 132, 11))
    osalt, iv = det("outsider salt", 16), det("outsider iv", 12)
    head = json.dumps({"made": 1_800_000_000_000, "from": "Ada", "until": 1_800_086_400_000}, separators=(",", ":"))
    plain = json.dumps({"entries": [{"kind": "login", "title": "Router", "user": "admin", "password": "pässwörd <✓>", "urls": ["https://router.example"], "notes": "line 1\nline 2",
                                     "totp": "", "fields": [{"name": "PIN", "value": "0000", "hidden": True}]}], "note": "for the plumber"}, ensure_ascii=False, separators=(",", ":"))
    okey = hk_expand(hk_extract(osalt, code.encode()), b"eusafe-outsider v1", 32)
    box = AESGCM(okey).encrypt(iv, plain.encode(), b"eusafe-outsider v1\0" + head.encode())
    json.dump({"people": people, "collection": {"cid": cid, "kids": [k1.kid, k2.kid], "keys": [k1.k.hex(), k2.k.hex()], "lineHashes": [hashlib.sha256(l.encode()).hexdigest() for l in (k1line, k2line, e1, e2, e3)]},
               "outsider": {"code": code, "key": okey.hex(), "salt": b64(osalt), "iv": b64(iv), "head": head, "box": b64(box), "plain": plain}},
              open(os.path.join(OUT, "vectors.json"), "w"), indent=1, ensure_ascii=False)
    print("written:", OUT)

if __name__ == "__main__": main()
