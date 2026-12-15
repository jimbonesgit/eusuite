#!/usr/bin/env python3
"""Writes fixtures/imports: one export file per password manager eusafe reads (docs/EUSAFE.md §14.6).

EVERY NAME, ADDRESS AND SECRET HERE IS MADE UP. Nothing is taken from anybody's real export.

None of these managers is on the machine this was written on, so the SHAPE of each file is the one its maker
publishes (1Password's 1PUX page, Bitwarden's export help, KeePass's XML, Proton Pass's and the others' columns),
set down by hand below. What is independent of eusafe is the WRITING: Python's own csv, json, zipfile and
xml.etree modules make the bytes (their quoting, escaping and ZIP records), and eusafe's readers, which share no
code with them, must read them back (ImportFormatsTest).

Run from this folder:  python3 make_import_fixtures.py
"""
import csv, io, json, os, zipfile, base64, struct
import xml.etree.ElementTree as ET

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "imports")
os.makedirs(OUT, exist_ok=True)

def write(name, data):
    with open(os.path.join(OUT, name), "wb") as f:
        f.write(data if isinstance(data, bytes) else data.encode("utf-8"))

def csv_text(rows, quote_all=False, crlf=True):
    b = io.StringIO()
    w = csv.writer(b, quoting=csv.QUOTE_ALL if quote_all else csv.QUOTE_MINIMAL, lineterminator="\r\n" if crlf else "\n")
    for r in rows: w.writerow(r)
    return b.getvalue()

def zip_bytes(files):
    b = io.BytesIO()
    with zipfile.ZipFile(b, "w", zipfile.ZIP_DEFLATED) as z:
        for name, data in files:
            z.writestr(zipfile.ZipInfo(name, date_time=(2026, 12, 15, 12, 0, 0)), data if isinstance(data, bytes) else data.encode("utf-8"), zipfile.ZIP_DEFLATED)
    return b.getvalue()

OTP = "otpauth://totp/Example:anna?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&issuer=Example"

# ---- 1Password .1pux ---------------------------------------------------------------------------------
def field(title, fid, kind, value): return {"title": title, "id": fid, "value": {kind: value}, "guarded": False, "multiline": False}
pux = {"accounts": [{"attrs": {"accountName": "Anna Example", "name": "Anna", "email": "anna@example.org", "uuid": "ACCT000000000001", "domain": "https://my.1password.com/"},
  "vaults": [
    {"attrs": {"uuid": "VAULT00000000001", "desc": "", "avatar": "", "name": "Private", "type": "P"}, "items": [
      {"uuid": "ITEM000000000001", "favIndex": 1, "createdAt": 1577880000, "updatedAt": 1735732800, "state": "active", "categoryUuid": "001",
       "overview": {"subtitle": "anna@example.org", "title": "Example Mail", "url": "https://mail.example.org/login",
                    "urls": [{"label": "website", "url": "https://mail.example.org/login"}, {"label": "app", "url": "https://m.mail.example.org"}], "tags": ["daily", "work/mail"]},
       "details": {"loginFields": [
            {"value": "anna@example.org", "id": "", "name": "username", "fieldType": "T", "designation": "username"},
            {"value": "c0rrect-Horse;battery", "id": "", "name": "password", "fieldType": "P", "designation": "password"}],
          "notesPlain": "Recovery address: second@example.org\nLine two — with an é",
          "sections": [{"title": "Security", "name": "Section_sec", "fields": [
              field("one-time password", "TOTP_1", "totp", OTP), field("recovery code", "rc", "concealed", "RC-1111-2222"), field("member since", "since", "date", 1262304000)]}],
          "passwordHistory": [{"value": "first-password-0", "time": 1600000000}, {"value": "second-password-1", "time": 1700000000}]}},
      {"uuid": "ITEM000000000002", "favIndex": 0, "createdAt": 1600000000, "updatedAt": 1600000500, "state": "archived", "categoryUuid": "003",
       "overview": {"title": "Old locker code", "tags": []}, "details": {"notesPlain": "4-8-15-16-23-42", "sections": []}},
      {"uuid": "ITEM000000000003", "favIndex": 0, "createdAt": 1610000000, "updatedAt": 1710000000, "state": "active", "categoryUuid": "002",
       "overview": {"title": "Example Bank Visa", "tags": ["money"]},
       "details": {"notesPlain": "Daily limit 2000", "sections": [{"title": "", "name": "", "fields": [
            field("cardholder name", "cardholder", "string", "ANNA N EXAMPLE"), field("type", "type", "creditCardType", "visa"),
            field("number", "ccnum", "creditCardNumber", "4111111111111111"), field("verification number", "cvv", "concealed", "737"),
            field("expiry date", "expiry", "monthYear", 202711), field("valid from", "validFrom", "monthYear", 202311)]},
          {"title": "Contact Information", "name": "contactInfo", "fields": [field("issuing bank", "bank", "string", "Example Bank"), field("PIN", "pin", "concealed", "4815")]}]}},
      {"uuid": "ITEM000000000004", "favIndex": 0, "createdAt": 1620000000, "updatedAt": 1720000000, "state": "active", "categoryUuid": "109",
       "overview": {"title": "Attic router"},
       "details": {"notesPlain": "", "sections": [{"title": "", "name": "", "fields": [
            field("base station name", "name", "string", "Attic"), field("base station password", "password", "concealed", "admin-pw-1"),
            field("network name", "network_name", "string", "Attic 5G"), field("wireless security", "wireless_security", "menu", "wpa2p"),
            field("wireless network password", "wireless_password", "concealed", "attic;stairs:42")]}]}},
      {"uuid": "ITEM000000000005", "favIndex": 0, "createdAt": 1630000000, "updatedAt": 1730000000, "state": "active", "categoryUuid": "004",
       "overview": {"title": "Me"},
       "details": {"notesPlain": "", "sections": [
          {"title": "Identification", "name": "name", "fields": [field("first name", "firstname", "string", "Anna Nora"), field("last name", "lastname", "string", "Example"),
              field("birth date", "birthdate", "date", 643852800), field("occupation", "occupation", "string", "Gardener")]},
          {"title": "Address", "name": "address", "fields": [
              field("address", "address", "address", {"street": "12 Long Lane", "city": "Exampleton", "country": "ie", "zip": "EX1 2MP", "state": "Leinster"}),
              field("default phone", "defphone", "phone", "+353 1 555 0100")]},
          {"title": "Internet Details", "name": "internet", "fields": [field("email", "email", "string", "anna@example.org")]}]}},
      {"uuid": "ITEM000000000006", "favIndex": 0, "createdAt": 1640000000, "updatedAt": 1740000000, "state": "active", "categoryUuid": "106",
       "overview": {"title": "Passport"},
       "details": {"notesPlain": "", "sections": [{"title": "", "name": "", "fields": [
            field("type", "type", "string", "P"), field("issuing country", "issuing_country", "string", "Ireland"), field("number", "number", "string", "PA1234567"),
            field("full name", "fullname", "string", "ANNA NORA EXAMPLE"), field("issuing authority", "issuing_authority", "string", "Passport Service"),
            field("issued on", "issue_date", "date", 1484006400), field("expiry date", "expiry_date", "date", 1799539200)]}]}},
      {"uuid": "ITEM000000000007", "favIndex": 0, "createdAt": 1650000000, "updatedAt": 1750000000, "state": "active", "categoryUuid": "005",
       "overview": {"title": "Bike lock"}, "details": {"password": "s3cret-lock", "notesPlain": "", "sections": []}},
      {"uuid": "ITEM000000000008", "favIndex": 0, "createdAt": 1650000000, "updatedAt": 1750000000, "state": "active", "categoryUuid": "112",
       "overview": {"title": "Deploy token"},
       "details": {"notesPlain": "", "sections": [{"title": "", "name": "", "fields": [
            field("username", "username", "string", "deploy"), field("credential", "credential", "concealed", "tok_live_0123456789"), field("type", "type", "menu", "bearer")]}]}},
    ]},
    {"attrs": {"uuid": "VAULT00000000002", "desc": "", "avatar": "", "name": "Shared", "type": "U"}, "items": [
      {"uuid": "ITEM000000000001", "favIndex": 0, "createdAt": 1660000000, "updatedAt": 1760000000, "state": "active", "categoryUuid": "006",
       "overview": {"title": "Passport scan"},
       "details": {"notesPlain": "", "sections": [], "documentAttributes": {"fileName": "passport.png", "documentId": "doc0000000000001", "decryptedSize": 12}}},
    ]},
  ]}]}
write("1password.1pux", zip_bytes([
    ("export.attributes", json.dumps({"version": 3, "description": "1Password Unencrypted Export", "createdAt": 1765800000})),
    ("export.data", json.dumps(pux, ensure_ascii=False)),
    ("files/doc0000000000001__passport.png", b"\x89PNG not a picture"),
]))
write("1password.csv", csv_text([
    ["Title", "Url", "Username", "Password", "OTPAuth", "Favorite", "Archived", "Tags", "Notes"],
    ["Example Mail", "https://mail.example.org/login", "anna@example.org", "c0rrect-Horse;battery", OTP, "true", "false", "daily;work/mail", "Recovery address: second@example.org\nLine two"],
    ["Old shop", "https://shop.example.com", "anna", "p,w\"q", "", "false", "true", "", ""],
]))

# ---- Bitwarden ------------------------------------------------------------------------------------------
bw = {"encrypted": False,
  "folders": [{"id": "f0000000-0000-0000-0000-000000000001", "name": "Work"}, {"id": "f0000000-0000-0000-0000-000000000002", "name": "Home/Bills"}],
  "items": [
    {"passwordHistory": [{"lastUsedDate": "2024-03-01T10:00:00.000Z", "password": "older-bw-1"}, {"lastUsedDate": "2023-01-01T10:00:00.000Z", "password": "oldest-bw-0"}],
     "revisionDate": "2025-06-01T12:30:00.000Z", "creationDate": "2021-02-03T04:05:06.000Z", "deletedDate": None,
     "id": "a0000000-0000-0000-0000-000000000001", "organizationId": None, "folderId": "f0000000-0000-0000-0000-000000000001", "type": 1, "reprompt": 1,
     "name": "Example Mail", "notes": "Recovery address: second@example.org", "favorite": True,
     "fields": [{"name": "Security question", "value": "first pet", "type": 0, "linkedId": None}, {"name": "Answer", "value": "Rex", "type": 1, "linkedId": None},
                {"name": "Newsletter", "value": "true", "type": 2, "linkedId": None}, {"name": "Same as user", "value": None, "type": 3, "linkedId": 100}],
     "login": {"fido2Credentials": [], "uris": [{"match": None, "uri": "https://mail.example.org/login"}, {"match": 1, "uri": "https://m.mail.example.org"}],
               "username": "anna@example.org", "password": "c0rrect-Horse;battery", "totp": OTP}, "collectionIds": None},
    {"passwordHistory": None, "revisionDate": "2025-06-02T12:30:00.000Z", "creationDate": "2021-02-04T04:05:06.000Z", "deletedDate": None,
     "id": "a0000000-0000-0000-0000-000000000002", "organizationId": None, "folderId": None, "type": 2, "reprompt": 0,
     "name": "Locker code", "notes": "4-8-15-16-23-42", "favorite": False, "secureNote": {"type": 0}, "collectionIds": None},
    {"passwordHistory": None, "revisionDate": "2025-06-03T12:30:00.000Z", "creationDate": "2021-02-05T04:05:06.000Z", "deletedDate": None,
     "id": "a0000000-0000-0000-0000-000000000003", "organizationId": None, "folderId": "f0000000-0000-0000-0000-000000000002", "type": 3, "reprompt": 0,
     "name": "Example Bank Visa", "notes": "Daily limit 2000", "favorite": False,
     "card": {"cardholderName": "ANNA N EXAMPLE", "brand": "Visa", "number": "4111111111111111", "expMonth": "11", "expYear": "2027", "code": "737"}, "collectionIds": None},
    {"passwordHistory": None, "revisionDate": "2025-06-04T12:30:00.000Z", "creationDate": "2021-02-06T04:05:06.000Z", "deletedDate": None,
     "id": "a0000000-0000-0000-0000-000000000004", "organizationId": None, "folderId": None, "type": 4, "reprompt": 0,
     "name": "Me", "notes": None, "favorite": False,
     "identity": {"title": "Ms", "firstName": "Anna", "middleName": "Nora", "lastName": "Example", "address1": "12 Long Lane", "address2": None, "address3": None,
                  "city": "Exampleton", "state": "Leinster", "postalCode": "EX1 2MP", "country": "Ireland", "company": None, "email": "anna@example.org",
                  "phone": "+353 1 555 0100", "ssn": "1234567AB", "username": "anna", "passportNumber": "PA1234567", "licenseNumber": None}, "collectionIds": None},
    {"passwordHistory": None, "revisionDate": "2025-06-05T12:30:00.000Z", "creationDate": "2021-02-07T04:05:06.000Z", "deletedDate": None,
     "id": "a0000000-0000-0000-0000-000000000005", "organizationId": None, "folderId": None, "type": 1, "reprompt": 0,
     "name": "Passkey site", "notes": None, "favorite": False,
     "login": {"fido2Credentials": [{"credentialId": "cred-1", "keyType": "public-key", "rpId": "passkeys.example.com", "userName": "anna"}],
               "uris": [{"match": None, "uri": "https://passkeys.example.com"}], "username": "anna", "password": "fallback-pw", "totp": None}, "collectionIds": None},
    {"passwordHistory": None, "revisionDate": "2025-06-06T12:30:00.000Z", "creationDate": "2021-02-08T04:05:06.000Z", "deletedDate": None,
     "id": "a0000000-0000-0000-0000-000000000006", "organizationId": None, "folderId": None, "type": 5, "reprompt": 0,
     "name": "Box key", "notes": None, "favorite": False,
     "sshKey": {"privateKey": "-----BEGIN OPENSSH PRIVATE KEY-----\nb3BlbnNzaC1rZXktdjEAAAAA\n-----END OPENSSH PRIVATE KEY-----", "publicKey": "ssh-ed25519 AAAAC3Nza example",
                "keyFingerprint": "SHA256:abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG"}, "collectionIds": None},
  ]}
write("bitwarden.json", json.dumps(bw, indent=2))
write("bitwarden-password-protected.json", json.dumps({"encrypted": True, "passwordProtected": True, "salt": "c2FsdHNhbHRzYWx0c2FsdA==", "kdfType": 0, "kdfIterations": 600000,
    "encKeyValidation_DO_NOT_EDIT": "2.aaaa|bbbb|cccc", "data": "2.dddd|eeee|ffff"}, indent=2))
write("bitwarden-account-encrypted.json", json.dumps({"encrypted": True, "encKeyValidation_DO_NOT_EDIT": "2.aaaa|bbbb|cccc", "folders": [], "items": [{"id": "x", "name": "2.aaaa|bbbb|cccc"}]}, indent=2))
write("bitwarden.csv", csv_text([
    ["folder", "favorite", "type", "name", "notes", "fields", "reprompt", "login_uri", "login_username", "login_password", "login_totp"],
    ["Work", "1", "login", "Example Mail", "Recovery address: second@example.org", "Security question: first pet\nAnswer: Rex", "0",
     "https://mail.example.org/login,https://m.mail.example.org", "anna@example.org", "c0rrect-Horse;battery", OTP],
    ["", "", "note", "Locker code", "4-8-15-16-23-42", "", "0", "", "", "", ""],
], crlf=False))

# ---- Proton Pass ----------------------------------------------------------------------------------------
def pitem(iid, typ, name, note, content, extra=(), state=1, pinned=False, alias=None):
    return {"itemId": iid, "shareId": "share-1", "data": {"metadata": {"name": name, "note": note, "itemUuid": iid[:8]}, "extraFields": list(extra),
            "platformSpecific": {}, "type": typ, "content": content}, "state": state, "aliasEmail": alias, "contentFormatVersion": 6,
            "createTime": 1700000000, "modifyTime": 1750000000, "pinned": pinned}
proton = {"version": "1.24.0", "userId": "user-1", "encrypted": False, "vaults": {
    "share-1": {"name": "Personal", "description": "", "display": {"color": 0, "icon": 0}, "items": [
        pitem("pitem-0001", "login", "Example Mail", "Recovery address: second@example.org",
              {"itemEmail": "anna@example.org", "itemUsername": "", "password": "c0rrect-Horse;battery", "urls": ["https://mail.example.org/login"], "totpUri": OTP, "passkeys": []},
              extra=[{"fieldName": "Answer", "type": "hidden", "data": {"content": "Rex"}}, {"fieldName": "Plan", "type": "text", "data": {"content": "family"}}], pinned=True),
        pitem("pitem-0002", "note", "Locker code", "4-8-15-16-23-42", {}),
        pitem("pitem-0003", "creditCard", "Example Bank Visa", "Daily limit 2000",
              {"cardholderName": "ANNA N EXAMPLE", "cardType": 1, "number": "4111111111111111", "verificationNumber": "737", "expirationDate": "2027-11", "pin": "4815"}),
        pitem("pitem-0004", "login", "Binned", "", {"itemEmail": "", "itemUsername": "old", "password": "gone", "urls": [], "totpUri": "", "passkeys": []}, state=2),
        pitem("pitem-0005", "alias", "Shopping alias", "", {}, alias="shop.abc123@passmail.example"),
    ]},
    "share-2": {"name": "Family", "description": "", "display": {"color": 1, "icon": 1}, "items": [
        pitem("pitem-0006", "identity", "Me", "", {"fullName": "Anna Nora Example", "firstName": "Anna", "middleName": "Nora", "lastName": "Example", "birthdate": "1990-05-28",
              "email": "anna@example.org", "phoneNumber": "+353 1 555 0100", "streetAddress": "12 Long Lane", "city": "Exampleton", "zipOrPostalCode": "EX1 2MP",
              "countryOrRegion": "Ireland", "stateOrProvince": "Leinster", "passportNumber": "PA1234567", "extraSections": []}),
    ]}}}
write("protonpass.zip", zip_bytes([("Proton Pass/data.json", json.dumps(proton, ensure_ascii=False))]))
write("protonpass.json", json.dumps(proton, indent=1))
write("protonpass.csv", csv_text([
    ["type", "name", "url", "email", "username", "password", "note", "totp", "createTime", "modifyTime", "vault"],
    ["login", "Example Mail", "https://mail.example.org/login", "anna@example.org", "", "c0rrect-Horse;battery", "Recovery address: second@example.org", OTP, "1700000000", "1750000000", "Personal"],
    ["note", "Locker code", "", "", "", "", "4-8-15-16-23-42", "", "1700000000", "1750000000", "Personal"],
]))

# ---- KeePass 2 XML ----------------------------------------------------------------------------------------
def kp_time(seconds_since_1970):   # as inside a KDBX 4 file: Base64 of the seconds since year 1
    return base64.b64encode(struct.pack("<q", seconds_since_1970 + 62135596800)).decode()
def el(parent, tag, text=None, **attrs):
    e = ET.SubElement(parent, tag, attrs)
    if text is not None: e.text = text
    return e
def entry(group, uuid, strings, tags="", created="2021-02-03T04:05:06Z", changed="2025-06-01T12:30:00Z", expires=None, history=(), binary=False, autotype=False):
    e = el(group, "Entry"); el(e, "UUID", uuid); el(e, "IconID", "0"); el(e, "Tags", tags)
    t = el(e, "Times"); el(t, "CreationTime", created); el(t, "LastModificationTime", changed); el(t, "Expires", "True" if expires else "False")
    el(t, "ExpiryTime", expires or created)
    for k, v, protected in strings:
        s = el(e, "String"); el(s, "Key", k)
        if protected: el(s, "Value", v, ProtectInMemory="True")
        else: el(s, "Value", v)
    if binary:
        b = el(e, "Binary"); el(b, "Key", "scan.png"); el(b, "Value", None, Ref="0")
    a = el(e, "AutoType"); el(a, "Enabled", "True"); el(a, "DataTransferObfuscation", "0")
    if autotype: el(a, "DefaultSequence", "{USERNAME}{TAB}{PASSWORD}{ENTER}")
    if history:
        h = el(e, "History")
        for when, pw in history:
            he = el(h, "Entry"); el(he, "UUID", uuid); ht = el(he, "Times"); el(ht, "LastModificationTime", when)
            for k, v, protected in strings:
                s = el(he, "String"); el(s, "Key", k)
                el(s, "Value", pw if k == "Password" else v, **({"ProtectInMemory": "True"} if protected else {}))
    return e
kp = ET.Element("KeePassFile")
meta = el(kp, "Meta"); el(meta, "Generator", "KeePass"); el(meta, "DatabaseName", "Anna's passwords"); el(meta, "RecycleBinEnabled", "True"); el(meta, "RecycleBinUUID", "QklOAAAAAAAAAAAAAAAAAA==")
root = el(kp, "Root")
top = el(root, "Group"); el(top, "UUID", "Uk9PVAAAAAAAAAAAAAAAAA=="); el(top, "Name", "Anna's passwords")
entry(top, "RU5UUlkAAAAAAAAAAAAAAQ==", [("Title", "Example Mail", False), ("UserName", "anna@example.org", False), ("Password", "c0rrect-Horse;battery", True),
      ("URL", "https://mail.example.org/login", False), ("Notes", "Recovery address: second@example.org\nLine two — with <angle> & ampersand", False),
      ("otp", OTP, True), ("KP2A_URL_1", "https://m.mail.example.org", False), ("Answer", "Rex", True), ("Plan", "family", False)],
      tags="daily;work", history=[("2023-01-01T10:00:00Z", "oldest-kp-0"), ("2024-03-01T10:00:00Z", "older-kp-1")], autotype=True)
net = el(top, "Group"); el(net, "UUID", "R1JPVVAAAAAAAAAAAAAAAQ=="); el(net, "Name", "Internet")
shops = el(net, "Group"); el(shops, "UUID", "R1JPVVAAAAAAAAAAAAAAAg=="); el(shops, "Name", "Shops")
entry(shops, "RU5UUlkAAAAAAAAAAAAAAg==", [("Title", "Example Shop", False), ("UserName", "anna", False), ("Password", "p,w\"q'<>&", True), ("URL", "https://shop.example.com", False),
      ("Notes", "", False), ("TimeOtp-Secret-Base32", "GEZDGNBVGY3TQOJQ", True), ("TimeOtp-Period", "60", False), ("TimeOtp-Length", "8", False), ("TimeOtp-Algorithm", "HMAC-SHA-256", False)],
      created=kp_time(1612325106), changed=kp_time(1748781000), expires="2027-01-31T00:00:00Z", binary=True)
entry(net, "RU5UUlkAAAAAAAAAAAAAAw==", [("Title", "Locker code", False), ("UserName", "", False), ("Password", "", True), ("URL", "", False), ("Notes", "4-8-15-16-23-42", False)])
bin_ = el(top, "Group"); el(bin_, "UUID", "QklOAAAAAAAAAAAAAAAAAA=="); el(bin_, "Name", "Recycle Bin")
entry(bin_, "RU5UUlkAAAAAAAAAAAAABA==", [("Title", "Binned", False), ("UserName", "old", False), ("Password", "gone", True), ("URL", "", False), ("Notes", "", False)])
write("keepass.xml", b'<?xml version="1.0" encoding="utf-8" standalone="yes"?>\n' + ET.tostring(kp, encoding="utf-8"))
write("keepassxc.csv", csv_text([
    ["Group", "Title", "Username", "Password", "URL", "Notes", "TOTP", "Icon", "Last Modified", "Created"],
    ["Anna's passwords", "Example Mail", "anna@example.org", "c0rrect-Horse;battery", "https://mail.example.org/login", "Recovery address: second@example.org", OTP, "0", "2025-06-01T12:30:00Z", "2021-02-03T04:05:06Z"],
    ["Anna's passwords/Internet/Shops", "Example Shop", "anna", "p,w\"q", "https://shop.example.com", "", "", "0", "2025-06-01T12:30:00Z", "2021-02-03T04:05:06Z"],
], quote_all=True, crlf=False))

# ---- browsers ---------------------------------------------------------------------------------------------
write("chrome.csv", csv_text([["name", "url", "username", "password", "note"],
    ["mail.example.org", "https://mail.example.org/login", "anna@example.org", "c0rrect-Horse;battery", "Recovery address: second@example.org"],
    ["shop.example.com", "https://shop.example.com/", "anna", "p,w\"q", ""]], crlf=False))
write("edge.csv", csv_text([["name", "url", "username", "password"], ["mail.example.org", "https://mail.example.org/login", "anna@example.org", "c0rrect-Horse;battery"]]))
write("firefox.csv", csv_text([["url", "username", "password", "httpRealm", "formActionOrigin", "guid", "timeCreated", "timeLastUsed", "timePasswordChanged"],
    ["https://mail.example.org", "anna@example.org", "c0rrect-Horse;battery", "", "https://mail.example.org", "{11111111-2222-3333-4444-555555555555}", "1612325106000", "1765000000000", "1748781000000"],
    ["https://router.example.net", "admin", "admin-pw-1", "Router login", "", "{11111111-2222-3333-4444-666666666666}", "1612325107000", "1765000000001", "1612325107000"]], quote_all=True, crlf=False))
write("safari.csv", csv_text([["Title", "URL", "Username", "Password", "Notes", "OTPAuth"],
    ["mail.example.org (anna@example.org)", "https://mail.example.org/login", "anna@example.org", "c0rrect-Horse;battery", "Recovery address: second@example.org", OTP]], crlf=False))

# ---- LastPass, NordPass, Dashlane ---------------------------------------------------------------------------
write("lastpass.csv", csv_text([["url", "username", "password", "totp", "extra", "name", "grouping", "fav"],
    ["https://mail.example.org/login", "anna@example.org", "c0rrect-Horse;battery", "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", "Recovery address: second@example.org", "Example Mail", "Work\\Mail", "1"],
    ["http://sn", "", "", "", "4-8-15-16-23-42", "Locker code", "", "0"],
    ["http://sn", "", "", "", "NoteType:Credit Card\nLanguage:en-US\nName on Card:ANNA N EXAMPLE\nType:Visa\nNumber:4111111111111111\nSecurity Code:737\nStart Date:November,2023\nExpiration Date:November,2027\nNotes:Daily limit 2000\nsecond line: with a colon", "Example Bank Visa", "Money", "0"],
    ["http://sn", "", "", "", "NoteType:Wi-Fi Password\nLanguage:en-US\nSSID:Attic 5G\nPassword:attic;stairs:42\nConnection Type:WPA2 Personal\nConnection Mode:\nNotes:", "Attic", "", "0"],
    ["http://sn", "", "", "", "NoteType:Health Insurance\nLanguage:en-US\nCompany:Example Health\nPolicy Number:HX-99\nNotes:", "Insurance", "", "0"],
], crlf=False))
write("nordpass.csv", csv_text([
    ["name", "url", "additional_urls", "username", "password", "note", "cardholdername", "cardnumber", "cvc", "pin", "expirydate", "zipcode", "folder", "full_name", "phone_number", "email", "address1", "address2", "city", "country", "state", "type", "custom_fields"],
    ["Example Mail", "https://mail.example.org/login", "[\"https://m.mail.example.org\"]", "anna@example.org", "c0rrect-Horse;battery", "Recovery address: second@example.org", "", "", "", "", "", "", "Work", "", "", "", "", "", "", "", "", "password", ""],
    ["Locker code", "", "", "", "", "4-8-15-16-23-42", "", "", "", "", "", "", "", "", "", "", "", "", "", "", "", "note", ""],
    ["Example Bank Visa", "", "", "", "", "Daily limit 2000", "ANNA N EXAMPLE", "4111111111111111", "737", "4815", "11/27", "EX1 2MP", "", "", "", "", "", "", "", "", "", "credit_card", ""],
    ["Me", "", "", "", "", "", "", "", "", "", "", "EX1 2MP", "", "Anna Nora Example", "+353 1 555 0100", "anna@example.org", "12 Long Lane", "", "Exampleton", "Ireland", "Leinster", "identity", ""],
    ["Work", "", "", "", "", "", "", "", "", "", "", "", "", "", "", "", "", "", "", "", "", "folder", ""],
], crlf=False))
dash_credentials = csv_text([["username", "username2", "username3", "title", "password", "note", "url", "category", "otpSecret"],
    ["anna@example.org", "anna", "", "Example Mail", "c0rrect-Horse;battery", "Recovery address: second@example.org", "https://mail.example.org/login", "Work", "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"],
    ["anna", "", "", "Example Shop", "p,w\"q", "", "https://shop.example.com", "", ""]], crlf=False)
write("dashlane-credentials.csv", dash_credentials)
write("dashlane.zip", zip_bytes([
    ("credentials.csv", dash_credentials),
    ("securenotes.csv", csv_text([["title", "note"], ["Locker code", "4-8-15-16-23-42"]], crlf=False)),
    ("payments.csv", csv_text([["type", "account_name", "account_holder", "cc_number", "code", "expiration_month", "expiration_year", "note"],
                               ["payment_card", "Example Bank Visa", "ANNA N EXAMPLE", "4111111111111111", "737", "11", "2027", ""]], crlf=False)),
    ("ids.csv", csv_text([["type", "number", "name", "issue_date", "expiration_date", "place_of_issue", "state"]], crlf=False)),
]))
print("written:", ", ".join(sorted(os.listdir(OUT))))

# ---- attached files (2026-12-15; docs/EUSAFE.md §14.8) -----------------------------------------------
# 1Password: a Document item's own file (documentAttributes), a file in a section's field, a file an item names
# that the export does not hold, and a file in files/ that no item names. A 1PUX names each
# files/<documentId>__<fileName>.
import gzip, hashlib
SCAN = bytes(range(256)) * 9 + b"end of the scan"                  # 2319 bytes: more than one small chunk
CODES = ("recovery codes\n" + "\n".join("%04d-%04d" % (i * 37 % 10000, i * 91 % 10000) for i in range(10)) + "\n").encode()
pux_files = {"accounts": [{"attrs": {"accountName": "Anna Example", "name": "Anna", "email": "anna@example.org", "uuid": "ACCT000000000001", "domain": "https://my.1password.com/"},
  "vaults": [{"attrs": {"uuid": "VAULT00000000009", "desc": "", "avatar": "", "name": "Private", "type": "P"}, "items": [
      {"uuid": "FILE000000000001", "favIndex": 0, "createdAt": 1660000000, "updatedAt": 1760000000, "state": "active", "categoryUuid": "006",
       "overview": {"title": "Passport scan"},
       "details": {"notesPlain": "front page", "sections": [], "documentAttributes": {"fileName": "passport scan.bin", "documentId": "docaaaaaaaaaaaa01", "decryptedSize": len(SCAN)}}},
      {"uuid": "FILE000000000002", "favIndex": 0, "createdAt": 1660000000, "updatedAt": 1760000000, "state": "active", "categoryUuid": "001",
       "overview": {"title": "Example Mail", "url": "https://mail.example.org/login"},
       "details": {"loginFields": [{"value": "anna@example.org", "id": "", "name": "username", "fieldType": "T", "designation": "username"},
                                   {"value": "c0rrect-Horse;battery", "id": "", "name": "password", "fieldType": "P", "designation": "password"}],
          "notesPlain": "", "sections": [{"title": "Related Items", "name": "linked items", "fields": [
              {"title": "recovery codes", "id": "f1", "value": {"file": {"fileName": "codes — ünïcode.txt", "documentId": "docaaaaaaaaaaaa02", "decryptedSize": len(CODES)}}, "guarded": False, "multiline": False},
              {"title": "lost", "id": "f2", "value": {"file": {"fileName": "never-exported.pdf", "documentId": "docaaaaaaaaaaaa03", "decryptedSize": 5}}, "guarded": False, "multiline": False}]}]}},
  ]}]}]}
write("1password-files.1pux", zip_bytes([
    ("export.attributes", json.dumps({"version": 3, "description": "1Password Unencrypted Export", "createdAt": 1765800000})),
    ("files/docaaaaaaaaaaaa01__passport scan.bin", SCAN),
    ("export.data", json.dumps(pux_files, ensure_ascii=False)),
    ("files/docaaaaaaaaaaaa02__codes — ünïcode.txt", CODES),
    ("files/docaaaaaaaaaaaa09__nobody's.txt", b"a file no item names"),
]))

# KeePass 2 XML: the files once in Meta/Binaries (one gzip-compressed, one as it is), named by entries through
# Ref; the same binary on two entries; one entry holding its bytes in its own <Value>.
kpf = ET.Element("KeePassFile")
meta = el(kpf, "Meta"); el(meta, "Generator", "KeePass"); el(meta, "DatabaseName", "Files")
bins = el(meta, "Binaries")
el(bins, "Binary", base64.b64encode(gzip.compress(SCAN, mtime=0)).decode(), ID="0", Compressed="True")
el(bins, "Binary", base64.b64encode(CODES).decode(), ID="1")
root = el(kpf, "Root")
top = el(root, "Group"); el(top, "UUID", "Uk9PVAAAAAAAAAAAAAAAAA=="); el(top, "Name", "Files")
def with_bins(e, bins_):
    for name, ref, inline in bins_:
        b = el(e, "Binary"); el(b, "Key", name)
        if ref is not None: el(b, "Value", None, Ref=ref)
        else: el(b, "Value", base64.b64encode(inline).decode())
e1 = entry(top, "RklMRQAAAAAAAAAAAAAAAQ==", [("Title", "Passport", False), ("UserName", "", False), ("Password", "", True), ("URL", "", False), ("Notes", "the scan is attached", False)])
with_bins(e1, [("passport scan.bin", "0", None), ("codes.txt", "1", None)])
e2 = entry(top, "RklMRQAAAAAAAAAAAAAAAg==", [("Title", "Example Mail", False), ("UserName", "anna@example.org", False), ("Password", "c0rrect-Horse;battery", True), ("URL", "https://mail.example.org/login", False), ("Notes", "", False)])
with_bins(e2, [("codes.txt", "1", None), ("key.pub", None, b"ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIEexampleexampleexampleexampleexampleexamplee anna@example\n"), ("gone.bin", "7", None)])
write("keepass-files.xml", b'<?xml version="1.0" encoding="utf-8" standalone="yes"?>\n' + ET.tostring(kpf, encoding="utf-8"))
write("files-expected.json", json.dumps({
    "scan": {"size": len(SCAN), "sha256": hashlib.sha256(SCAN).hexdigest()},
    "codes": {"size": len(CODES), "sha256": hashlib.sha256(CODES).hexdigest()},
}, indent=1) + "\n")
