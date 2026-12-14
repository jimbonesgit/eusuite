#!/usr/bin/env python3
"""
Writes typed/typed.json beside this file: what a typed passphrase or PIN seals (a device's wrap, a sealed
export), made from docs/EUSAFE_FORMAT.md §8 and §9 alone by ANOTHER implementation.

Nothing of eusafe's code is used, and not the library eusafe uses either (Bouncy Castle): Argon2id here is
OpenSSL's, through the Python "cryptography" package (version 44 or later has it); PBKDF2 is Python's own
hashlib; AES-GCM is OpenSSL's. Salts and nonces are fixed, so running this again writes the same bytes.
Argon2Test holds eusafe to reading every one of them.

    python3 make_typed_fixtures.py        (only when a fixture is added; the file is committed)

In the file:
  keys     Argon2id answers alone (secret, salt, cost -> 32 bytes), one of them at the cost eusafe writes,
           one with a secret that is not ASCII (it goes in as UTF-8);
  wraps    a device's wrap as written until 2026-12-15 (PBKDF2, 600 000 rounds), and as written since
           (Argon2id, 64 MiB, 3 passes, 1 lane), and one at a lighter cost with four lanes;
  exports  a sealed export "v":1 (PBKDF2) and "v":2 (Argon2id).
"""
import base64, hashlib, json, os
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.kdf.argon2 import Argon2id

HERE = os.path.dirname(os.path.abspath(__file__))
ENTROPY = bytes.fromhex("00112233445566778899aabbccddeeff" "0f1e2d3c4b5a69788796a5b4c3d2e1f0")
b64 = lambda b: base64.b64encode(b).decode("ascii")
fixed = lambda what, n: hashlib.sha256(("typed fixture " + what).encode()).digest()[:n]

def argon2id(secret, salt, m, t, p):
    return Argon2id(salt=salt, length=32, iterations=t, lanes=p, memory_cost=m).derive(secret.encode("utf-8"))

def seal_argon2id(what, plain, secret, aad, m, t, p):
    salt, iv = fixed(what + " salt", 16), fixed(what + " iv", 12)
    blob = AESGCM(argon2id(secret, salt, m, t, p)).encrypt(iv, plain, aad)
    return {"kdf": "argon2id", "m": m, "t": t, "p": p, "salt": b64(salt), "iv": b64(iv), "blob": b64(blob)}

def seal_pbkdf2(what, plain, secret, aad, rounds):
    salt, iv = fixed(what + " salt", 16), fixed(what + " iv", 12)
    key = hashlib.pbkdf2_hmac("sha256", secret.encode("utf-8"), salt, rounds, 32)
    return {"rounds": rounds, "salt": b64(salt), "iv": b64(iv), "blob": b64(AESGCM(key).encrypt(iv, plain, aad))}

def main():
    keys = []
    for secret, m, t, p in [("correct horse", 65536, 3, 1), ("p", 8, 1, 1), ("six lanes", 64, 2, 6), ("pässwörd ✓ 鍵", 256, 2, 1), ("271828", 1024, 3, 2)]:
        salt = fixed("key " + secret, 16)
        keys.append({"secret": secret, "salt": salt.hex(), "m": m, "t": t, "p": p, "key": argon2id(secret, salt, m, t, p).hex()})

    wraps = []
    def wrap(name, device, secret, sealed, type_):
        sealed["type"] = type_
        wraps.append({"name": name, "deviceId": device, "secret": secret, "entropy": ENTROPY.hex(), "wrap": sealed})
    dev = "0011223344556677"
    aad = ("eulock-device " + dev).encode()
    wrap("until 2026-12-15: PBKDF2, 600 000 rounds", dev, "this computer's passphrase", seal_pbkdf2("w1", ENTROPY, "this computer's passphrase", aad, 600000), "passphrase-pbkdf2")
    wrap("until 2026-12-15: a PIN under PBKDF2", dev, "271828", dict(seal_pbkdf2("w2", ENTROPY, "271828", aad, 600000), digits=True), "passphrase-pbkdf2")
    wrap("since: Argon2id as eusafe writes it", dev, "this computer's passphrase", seal_argon2id("w3", ENTROPY, "this computer's passphrase", aad, 65536, 3, 1), "passphrase-argon2id")
    wrap("a lighter cost, four lanes, a passphrase that is not ASCII", dev, "pässwörd ✓ 鍵", seal_argon2id("w4", ENTROPY, "pässwörd ✓ 鍵", aad, 4096, 2, 4), "passphrase-argon2id")

    entries = {"entries": [
        {"uid": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa1", "deleted": False, "kind": "login", "title": "Mail", "user": "me@example.com", "password": "third",
         "urls": ["https://mail.example.com"], "notes": "", "totp": "", "fields": [{"name": "PIN", "value": "0000", "hidden": True}],
         "fav": True, "tags": ["daily"], "archived": False, "history": [{"at": 1000, "password": "first"}, {"at": 2000, "password": "second"}]},
        {"uid": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa2", "deleted": True, "kind": "note", "title": "Locker", "user": "", "password": "",
         "urls": [], "notes": "4-8-15", "totp": "", "fields": [], "history": []},
    ]}
    plain = json.dumps(entries, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    eaad = b"eulock-export v1"
    exports = []
    def export(name, v, secret, sealed):
        sealed.update({"kind": "eulock-export", "v": v, "created": 1765756800000})
        exports.append({"name": name, "secret": secret, "titles": ["Mail", "Locker"], "text": json.dumps(sealed, indent=2) + "\n"})
    export("v 1: PBKDF2, 600 000 rounds", 1, "for this file", seal_pbkdf2("e1", plain, "for this file", eaad, 600000))
    export("v 2: Argon2id as eusafe writes it", 2, "for this file", seal_argon2id("e2", plain, "for this file", eaad, 65536, 3, 1))

    os.makedirs(os.path.join(HERE, "typed"), exist_ok=True)
    with open(os.path.join(HERE, "typed", "typed.json"), "w", encoding="utf-8", newline="") as f:
        json.dump({"madeBy": "make_typed_fixtures.py (OpenSSL's Argon2id, Python's PBKDF2)", "keys": keys, "wraps": wraps, "exports": exports},
                  f, ensure_ascii=False, indent=1)
        f.write("\n")

if __name__ == "__main__":
    main()
