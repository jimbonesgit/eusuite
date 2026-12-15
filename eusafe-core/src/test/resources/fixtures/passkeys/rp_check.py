#!/usr/bin/env python3
"""A RELYING PARTY'S CHECK of a passkey, written from the specifications alone
(W3C Web Authentication Level 3 §7.1 and §7.2, RFC 8949 for CBOR, RFC 9052
for the COSE key), sharing no code with eusafe. It is what a site does when a
passkey is registered and when it signs in. Python's standard library and the
`cryptography` package (for P-256 and nothing else); its CBOR is its own.

Used three ways:
  - eusafe-core's PasskeyIndependentTest pipes what eusafe made through it;
  - make_passkey_fixtures.py builds the fixed vectors with its encoder;
  - eubrowser/desktop/tests/eulock_passkey_test.py is a site that uses it.

    python3 rp_check.py < cases.json      -> one JSON line of results

No network, ever.
"""
import base64, hashlib, json, struct, sys


class Refused(Exception):
    pass


# ---- CBOR (RFC 8949), definite lengths only -----------------------------------

def cbor_decode(data, canonical=True):
    """One item, all of `data`. canonical: refuse what CTAP2 does not call canonical."""
    item, at = _item(data, 0, canonical, 0)
    if at != len(data):
        raise Refused("bytes after the CBOR item")
    return item


def cbor_first(data, at=0, canonical=True):
    """The first item at `at` and where it ends."""
    return _item(data, at, canonical, 0)


def _arg(data, at, info, canonical):
    if info < 24:
        return info, at
    if info > 27:
        raise Refused("indefinite or reserved length")
    n = 1 << (info - 24)
    if at + n > len(data):
        raise Refused("cut short")
    v = int.from_bytes(data[at:at + n], "big")
    if canonical and v < (24, 1 << 8, 1 << 16, 1 << 32)[info - 24]:
        raise Refused("a number not in its shortest form")
    return v, at + n


def _item(data, at, canonical, depth):
    if depth > 16:
        raise Refused("nested too deep")
    if at >= len(data):
        raise Refused("cut short")
    head = data[at]
    major, info = head >> 5, head & 31
    at += 1
    if major == 7:
        if info == 20: return False, at
        if info == 21: return True, at
        raise Refused("a simple value or float")
    if major == 6:
        raise Refused("a tag")
    v, at = _arg(data, at, info, canonical)
    if major == 0: return v, at
    if major == 1: return -1 - v, at
    if major in (2, 3):
        if at + v > len(data): raise Refused("cut short")
        raw = bytes(data[at:at + v])
        return (raw if major == 2 else raw.decode("utf-8")), at + v
    if major == 4:
        out = []
        for _ in range(v):
            x, at = _item(data, at, canonical, depth + 1)
            out.append(x)
        return out, at
    out, last = {}, None
    for _ in range(v):
        start = at
        k, at = _item(data, at, canonical, depth + 1)
        enc = bytes(data[start:at])
        if canonical and last is not None and (len(last), last) >= (len(enc), enc):
            raise Refused("map keys out of order or twice")
        last = enc
        if not isinstance(k, (int, str)) or isinstance(k, bool): raise Refused("a map key of another type")
        if k in out: raise Refused("a map key twice")
        out[k], at = _item(data, at, canonical, depth + 1)
    return out, at


def cbor_encode(v):
    def head(major, n):
        if n < 24: return bytes([major << 5 | n])
        for info, size in ((24, 1), (25, 2), (26, 4), (27, 8)):
            if n < 1 << (8 * size): return bytes([major << 5 | info]) + n.to_bytes(size, "big")
        raise ValueError(n)
    if v is True: return b"\xf5"
    if v is False: return b"\xf4"
    if isinstance(v, int): return head(0, v) if v >= 0 else head(1, -1 - v)
    if isinstance(v, bytes): return head(2, len(v)) + v
    if isinstance(v, str): b = v.encode("utf-8"); return head(3, len(b)) + b
    if isinstance(v, list): return head(4, len(v)) + b"".join(cbor_encode(x) for x in v)
    if isinstance(v, dict):
        pairs = sorted(((cbor_encode(k), cbor_encode(x)) for k, x in v.items()), key=lambda p: (len(p[0]), p[0]))
        return head(5, len(pairs)) + b"".join(k + x for k, x in pairs)
    raise TypeError(type(v))


# ---- base64url --------------------------------------------------------------------

def b64u(b):
    return base64.urlsafe_b64encode(b).rstrip(b"=").decode()


def unb64u(s):
    if not isinstance(s, str) or "=" in s or "+" in s or "/" in s:
        raise Refused("not base64url without padding")
    return base64.urlsafe_b64decode(s + "=" * (-len(s) % 4))


# ---- the two ceremonies -------------------------------------------------------------

UP, UV, BE, BS, AT, ED = 0x01, 0x04, 0x08, 0x10, 0x40, 0x80


def parse_auth_data(ad):
    if len(ad) < 37:
        raise Refused("authenticator data shorter than 37 bytes")
    out = {"rpIdHash": ad[:32], "flags": ad[32], "signCount": struct.unpack(">I", ad[33:37])[0]}
    at = 37
    if out["flags"] & AT:
        if len(ad) < at + 18: raise Refused("attested credential data cut short")
        out["aaguid"] = ad[at:at + 16]
        n = struct.unpack(">H", ad[at + 16:at + 18])[0]
        at += 18
        if n < 1 or n > 1023 or len(ad) < at + n: raise Refused("a credential id of a length that cannot be")
        out["credentialId"] = ad[at:at + n]
        at += n
        key, end = cbor_first(ad, at)
        out["coseBytes"] = ad[at:end]
        out["cose"] = key
        at = end
    if out["flags"] & ED:
        raise Refused("extension data, which this site did not ask for")
    if at != len(ad):
        raise Refused("bytes after the authenticator data")
    if (out["flags"] & BS) and not (out["flags"] & BE):
        raise Refused("backed up but not backup eligible")
    return out


def _client_data(raw, typ, challenge, origin):
    try:
        c = json.loads(raw.decode("utf-8"))
    except Exception:
        raise Refused("client data that is not JSON")
    if c.get("type") != typ: raise Refused("client data of type %r" % c.get("type"))
    if c.get("challenge") != b64u(challenge): raise Refused("not this site's challenge")
    if c.get("origin") != origin: raise Refused("origin %r, not %r" % (c.get("origin"), origin))
    if c.get("crossOrigin") not in (False, None): raise Refused("from a frame of another site")
    # the limited verification algorithm of §5.8.1.2 must read it too: its text begins exactly so
    want = '{"type":"%s","challenge":"%s","origin":"%s","crossOrigin":false' % (typ, b64u(challenge), origin)
    if not raw.decode("utf-8").startswith(want): raise Refused("client data not serialized as §5.8.1.1 says")
    return c


def public_key(cose):
    from cryptography.hazmat.primitives.asymmetric import ec
    if cose.get(1) != 2 or cose.get(3) != -7 or cose.get(-1) != 1: raise Refused("not an ES256 key on P-256")
    x, y = cose.get(-2), cose.get(-3)
    if not (isinstance(x, bytes) and isinstance(y, bytes) and len(x) == 32 and len(y) == 32): raise Refused("coordinates that are not 32 bytes")
    if set(cose) != {1, 3, -1, -2, -3}: raise Refused("more in the key than a key")
    return ec.EllipticCurvePublicNumbers(int.from_bytes(x, "big"), int.from_bytes(y, "big"), ec.SECP256R1()).public_key()


def verify_registration(attestation_object, client_data_json, challenge, origin, rp_id, require_uv=False):
    """§7.1. Gives what a site stores: the credential id, the key, the flags."""
    _client_data(client_data_json, "webauthn.create", challenge, origin)
    att = cbor_decode(attestation_object)
    if not isinstance(att, dict) or set(att) != {"fmt", "attStmt", "authData"}: raise Refused("not an attestation object")
    if att["fmt"] != "none" or att["attStmt"] != {}: raise Refused("attestation other than none")
    ad = parse_auth_data(att["authData"])
    if ad["rpIdHash"] != hashlib.sha256(rp_id.encode()).digest(): raise Refused("for another site's id")
    if not ad["flags"] & UP: raise Refused("user not present")
    if require_uv and not ad["flags"] & UV: raise Refused("user not verified")
    if not ad["flags"] & AT: raise Refused("no credential in it")
    public_key(ad["cose"])
    return {"credentialId": b64u(ad["credentialId"]), "cose": ad["coseBytes"].hex(), "flags": ad["flags"], "signCount": ad["signCount"], "aaguid": ad["aaguid"].hex()}


def verify_assertion(cose_hex, authenticator_data, client_data_json, signature, challenge, origin, rp_id, require_uv=False, stored_count=0):
    """§7.2. Raises Refused unless the signature is that key's over these very bytes."""
    from cryptography.hazmat.primitives.asymmetric import ec
    from cryptography.hazmat.primitives import hashes
    from cryptography.exceptions import InvalidSignature
    _client_data(client_data_json, "webauthn.get", challenge, origin)
    ad = parse_auth_data(authenticator_data)
    if ad["flags"] & AT: raise Refused("a credential inside an assertion")
    if ad["rpIdHash"] != hashlib.sha256(rp_id.encode()).digest(): raise Refused("for another site's id")
    if not ad["flags"] & UP: raise Refused("user not present")
    if require_uv and not ad["flags"] & UV: raise Refused("user not verified")
    if (ad["signCount"] or stored_count) and ad["signCount"] <= stored_count: raise Refused("the counter went backwards")
    key = public_key(cbor_decode(bytes.fromhex(cose_hex)))
    try:
        key.verify(signature, authenticator_data + hashlib.sha256(client_data_json).digest(), ec.ECDSA(hashes.SHA256()))
    except InvalidSignature:
        raise Refused("the signature does not verify")
    return {"flags": ad["flags"], "signCount": ad["signCount"]}


def main():
    cases = json.load(sys.stdin)
    out = []
    for c in cases:
        try:
            if c["what"] == "registration":
                r = verify_registration(unb64u(c["attestationObject"]), unb64u(c["clientDataJSON"]), unb64u(c["challenge"]), c["origin"], c["rpId"], c.get("requireUv", False))
            elif c["what"] == "assertion":
                r = verify_assertion(c["cose"], unb64u(c["authenticatorData"]), unb64u(c["clientDataJSON"]), unb64u(c["signature"]), unb64u(c["challenge"]), c["origin"], c["rpId"], c.get("requireUv", False))
            elif c["what"] == "cbor":
                r = {"value": json.dumps(_plain(cbor_decode(bytes.fromhex(c["hex"]))), sort_keys=True)}
            else:
                raise Refused("unknown case")
            r["ok"] = True
        except Refused as e:
            r = {"ok": False, "why": str(e)}
        out.append(r)
    print(json.dumps(out))


def _plain(v):
    if isinstance(v, bytes): return {"bytes": v.hex()}
    if isinstance(v, list): return [_plain(x) for x in v]
    if isinstance(v, dict): return {str(k): _plain(x) for k, x in v.items()}
    return v


if __name__ == "__main__":
    main()
