#!/usr/bin/env python3
"""Writes vectors.json: what a passkey's bytes must be, made by ANOTHER
implementation than eusafe-core (this file and rp_check.py: Python's standard
library, the `cryptography` package for P-256, a CBOR encoder written here
from RFC 8949). PasskeyVectorsTest holds eusafe-core to them.

Run once (the keys are random; the file is kept):  python3 make_passkey_fixtures.py
The public-suffix cases are worked out here from the system's copy of the
list (/usr/share/publicsuffix/public_suffix_list.dat, the file eusafe's
snapshot was taken from) by this file's own reading of the list's algorithm.
No network.
"""
import hashlib, json, os, struct
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives import hashes, serialization
from rp_check import cbor_encode, b64u

HERE = os.path.dirname(os.path.abspath(__file__))


def ccd(s):
    out = '"'
    for ch in s:
        cp = ord(ch)
        if cp == 0x22: out += '\\"'
        elif cp == 0x5C: out += "\\\\"
        elif cp in (0x20, 0x21) or 0x23 <= cp <= 0x5B or 0x5D <= cp <= 0x10FFFF: out += ch
        else: out += "\\u%04x" % cp
    return out + '"'


def client_data(typ, challenge, origin, cross=False, pkg=None):
    s = '{"type":%s,"challenge":%s,"origin":%s,"crossOrigin":%s' % (ccd(typ), ccd(b64u(challenge)), ccd(origin), "true" if cross else "false")
    if pkg is not None: s += ',"androidPackageName":%s' % ccd(pkg)
    return (s + "}").encode("utf-8")


def auth_data(rp_id, flags, attested=b""):
    return hashlib.sha256(rp_id.encode()).digest() + bytes([flags]) + struct.pack(">I", 0) + attested


def key_case(rp_id, user_handle, cred_id):
    priv = ec.generate_private_key(ec.SECP256R1())
    pub = priv.public_key().public_numbers()
    x, y = pub.x.to_bytes(32, "big"), pub.y.to_bytes(32, "big")
    cose = cbor_encode({1: 2, 3: -7, -1: 1, -2: x, -3: y})
    # eusafe's own authenticator model since 2026-12-23 (Passkeys.AAGUID_TEXT); sixteen zeros before. The kept
    # vectors.json had these sixteen bytes replaced in place that day (the keys are random: it was not made again).
    attested = bytes.fromhex("0b200d29d2bb435e9238e37db822e0dd") + struct.pack(">H", len(cred_id)) + cred_id + cose
    out = {
        "rpId": rp_id, "credentialId": b64u(cred_id), "userHandle": b64u(user_handle),
        "pkcs8": b64u(priv.private_bytes(serialization.Encoding.DER, serialization.PrivateFormat.PKCS8, serialization.NoEncryption())),
        "spki": priv.public_key().public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo).hex(),
        "x": x.hex(), "y": y.hex(), "cose": cose.hex(), "made": [], "signed": [],
    }
    for uv in (False, True):
        for bs in (False, True):
            flags = 0x01 | (0x04 if uv else 0) | 0x08 | (0x10 if bs else 0)
            ad = auth_data(rp_id, flags | 0x40, attested)
            out["made"].append({"uv": uv, "backedUp": bs, "authData": ad.hex(),
                                "attestationObject": cbor_encode({"fmt": "none", "attStmt": {}, "authData": ad}).hex()})
            challenge = os.urandom(32)
            cd = client_data("webauthn.get", challenge, "https://" + rp_id)
            ad2 = auth_data(rp_id, flags)
            sig = priv.sign(ad2 + hashlib.sha256(cd).digest(), ec.ECDSA(hashes.SHA256()))
            out["signed"].append({"uv": uv, "backedUp": bs, "challenge": b64u(challenge), "origin": "https://" + rp_id, "clientDataJSON": cd.decode(),
                                  "authData": ad2.hex(), "signature": sig.hex()})
    return out


def psl_cases():
    exact, wild, exc = set(), set(), set()
    for line in open("/usr/share/publicsuffix/public_suffix_list.dat", encoding="utf-8"):
        line = line.strip()
        if not line or line.startswith("//"): continue
        rule = line.split()[0]
        def a(name):
            try: return name.encode("idna").decode().lower()
            except Exception: return None
        if rule.startswith("!"): exc.add(a(rule[1:]))
        elif rule.startswith("*."): wild.add(a(rule[2:]))
        else: exact.add(a(rule))
    def suffix(host):
        labels = host.split(".")
        best = None
        for i in range(len(labels)):
            cand = ".".join(labels[i:])
            if cand in exc: return ".".join(labels[i + 1:])
        for i in range(len(labels)):
            cand = ".".join(labels[i:])
            if cand in exact or (i + 1 < len(labels) and ".".join(labels[i + 1:]) in wild):
                best = cand; break
        return best or labels[-1]
    hosts = ["example.com", "www.example.com", "a.b.example.com", "com", "example.co.uk", "login.example.co.uk", "co.uk", "uk",
             "someone.github.io", "github.io", "a.someone.github.io", "wordpress.com", "anyone.wordpress.com", "blogspot.com", "x.blogspot.com",
             "www.ck", "a.www.ck", "x.ck", "a.x.ck", "ck", "city.kawasaki.jp", "a.city.kawasaki.jp", "x.kawasaki.jp", "a.x.kawasaki.jp", "kawasaki.jp",
             "example.unknowntld", "unknowntld", "a.b.c.d.e.example.org", "s3.amazonaws.com", "bucket.s3.amazonaws.com", "amazonaws.com",
             "herokuapp.com", "app.herokuapp.com", "pages.dev", "site.pages.dev", "example.com.au", "com.au", "example.tokyo.jp", "x.example.tokyo.jp",
             "xn--55qx5d.cn", "shishi.xn--55qx5d.cn", "xn--fiqs8s", "example.xn--fiqs8s", "localhost", "pay.localhost", "example.app", "a.example.appspot.com",
             "appspot.com", "cloudfront.net", "d111.cloudfront.net", "example.gov.uk", "service.gov.uk", "x.service.gov.uk", "example.eu", "netlify.app", "x.netlify.app"]
    return [{"host": h, "suffix": suffix(h)} for h in hosts], len(exact) + len(wild) + len(exc)


def bitwarden():
    """A Bitwarden export with passkeys, in the shape Bitwarden's own code gives "fido2Credentials" (written from that
    code as remembered; no Bitwarden wrote this file), and what a reader must make of each."""
    import uuid
    def cred(rp, user, cid, **over):
        priv = ec.generate_private_key(ec.SECP256R1())
        c = {"credentialId": cid, "keyType": "public-key", "keyAlgorithm": "ECDSA", "keyCurve": "P-256",
             "keyValue": b64u(priv.private_bytes(serialization.Encoding.DER, serialization.PrivateFormat.PKCS8, serialization.NoEncryption())),
             "rpId": rp, "userHandle": b64u(user.encode()), "userName": user, "counter": "0", "rpName": rp.split(".")[0].title(), "userDisplayName": user.title(),
             "discoverable": "true", "creationDate": "2025-03-04T05:06:07.000Z"}
        c.update(over)
        spki = priv.public_key().public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo).hex()
        return c, spki
    def item(n, name, user, uri, creds, password="pw-%d"):
        return {"passwordHistory": None, "revisionDate": "2025-06-0%dT12:30:00.000Z" % n, "creationDate": "2021-02-0%dT04:05:06.000Z" % n, "deletedDate": None,
                "id": "b0000000-0000-0000-0000-00000000000%d" % n, "organizationId": None, "folderId": None, "type": 1, "reprompt": 0, "name": name, "notes": None, "favorite": False,
                "login": {"fido2Credentials": creds, "uris": [{"match": None, "uri": uri}], "username": user, "password": (password % n) if password else None, "totp": None}, "collectionIds": None}
    guid = "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0"
    raw = os.urandom(24)
    a, a_spki = cred("shop.example.com", "anna", guid)
    b, b_spki = cred("example.co.uk", "anna@example.org", "b64." + b64u(raw), discoverable="false")
    c, c_spki = cred("two.example.org", "anna", str(uuid.UUID(bytes=bytes(range(16, 32)))))
    rsa, _ = cred("two.example.org", "anna", str(uuid.UUID(bytes=bytes(range(32, 48)))), keyAlgorithm="RSA", keyCurve="")
    k1 = ec.generate_private_key(ec.SECP384R1())
    p384, _ = cred("curve.example.org", "anna", str(uuid.UUID(bytes=bytes(range(48, 64)))),
                   keyValue=b64u(k1.private_bytes(serialization.Encoding.DER, serialization.PrivateFormat.PKCS8, serialization.NoEncryption())))
    badid, _ = cred("badid.example.org", "anna", "not-a-guid")
    nokey, _ = cred("nokey.example.org", "anna", str(uuid.UUID(bytes=bytes(range(64, 80)))), keyValue="AAAA")
    export = {"encrypted": False, "folders": [], "items": [
        item(1, "Shop", "anna", "https://shop.example.com/login", [a]),
        item(2, "Only a passkey", "anna@example.org", "https://example.co.uk", [b], password=None),
        item(3, "Two of them", "anna", "https://two.example.org", [c, rsa]),
        item(4, "Another curve", "anna", "https://curve.example.org", [p384]),
        item(5, "A bad id", "anna", "https://badid.example.org", [badid]),
        item(6, "No key", "anna", "https://nokey.example.org", [nokey]),
    ]}
    json.dump(export, open(os.path.join(HERE, "bitwarden-passkeys.json"), "w"), indent=2)
    return {"brought": [{"entry": "Shop", "rpId": "shop.example.com", "credentialId": b64u(uuid.UUID(guid).bytes), "userHandle": b64u(b"anna"), "spki": a_spki, "discoverable": True},
                        {"entry": "Only a passkey", "rpId": "example.co.uk", "credentialId": b64u(raw), "userHandle": b64u(b"anna@example.org"), "spki": b_spki, "discoverable": False},
                        {"entry": "Two of them", "rpId": "two.example.org", "credentialId": b64u(bytes(range(16, 32))), "userHandle": b64u(b"anna"), "spki": c_spki, "discoverable": True}],
            "named": ["Two of them", "Another curve", "A bad id", "No key"]}


def main():
    cbor = [0, 1, 23, 24, 255, 256, 65535, 65536, 4294967295, 4294967296, -1, -7, -24, -25, -257, -65537, b"", b"\x00", bytes(range(24)), bytes(300),
            "", "a", "fmt", "none", "ü✓", "x" * 24, [], [1, [2, [3]]], {}, {"fmt": "none", "attStmt": {}, "authData": b"\x01\x02"},
            {1: 2, 3: -7, -1: 1, -2: b"x" * 32, -3: b"y" * 32}, {"b": 1, "a": 2, "aa": 3, 10: 4, 100: 5, -1: 6, 1000: 7}, True, False, [True, False, "t"]]
    def plain(v):
        if isinstance(v, bool): return v
        if isinstance(v, bytes): return {"bytes": v.hex()}
        if isinstance(v, list): return [plain(x) for x in v]
        if isinstance(v, dict): return {"map": [[plain(k), plain(x)] for k, x in v.items()]}
        return v
    challenge = bytes(range(32))
    cds = []
    for typ, origin, cross, pkg in [("webauthn.create", "https://example.com", False, None), ("webauthn.get", "https://login.example.co.uk:8443", False, None),
                                    ("webauthn.get", "https://example.com", True, None), ("webauthn.get", "android:apk-key-hash:" + b64u(bytes(32)), False, "com.example.app"),
                                    ("webauthn.get", 'https://quote".example\\x', False, None), ("webauthn.get", "https://ctl\u0001\u001f.example", False, "pkg\"name")]:
        cds.append({"type": typ, "challenge": b64u(challenge), "origin": origin, "crossOrigin": cross, "androidPackage": pkg,
                    "text": client_data(typ, challenge, origin, cross, pkg).decode("utf-8")})
    psl, rules = psl_cases()
    out = {
        "note": "Made by make_passkey_fixtures.py (Python, cryptography %s); not by eusafe." % __import__("cryptography").__version__,
        "cbor": [{"value": plain(v), "hex": cbor_encode(v).hex()} for v in cbor],
        "clientData": cds,
        "keys": [key_case("example.com", b"\x01\x02\x03\x04", bytes(range(32))), key_case("login.example.co.uk", os.urandom(64), os.urandom(16)),
                 key_case("xn--mnchen-3ya.example", b"u", os.urandom(1023))],
        "psl": psl, "pslRules": rules,
        "bitwarden": bitwarden(),
    }
    json.dump(out, open(os.path.join(HERE, "vectors.json"), "w"), indent=1)
    print("written", len(out["cbor"]), "CBOR values,", len(out["keys"]), "keys,", len(psl), "hosts,", rules, "rules")


if __name__ == "__main__":
    main()
