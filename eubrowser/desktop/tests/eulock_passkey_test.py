#!/usr/bin/env python3
"""eusafe's passkeys in eubrowser (docs/EUSAFE.md §14.10), in a real (headless) Firefox with eubrowser's layer.

**No real site is registered with, and no machine but this one is contacted.** The "site" is a relying party
started here on 127.0.0.1 (https, a certificate authority made for this run and trusted only in the run's temporary
profile), under the names shop.localhost, login.shop.localhost and other.localhost. It hands out challenges and
JUDGES what comes back with eusafe-core's fixtures/passkeys/rp_check.py: a relying party's check written apart
from eusafe (its own CBOR reader, the `cryptography` package for P-256).

A page there calls navigator.credentials.create and .get as any site does, after a real pointer press. What is
checked:
  1. a passkey is made (the browser's list, then eusafe) and the relying party accepts the registration; it then
     signs in, on the site and on a host under the site's id, and the relying party accepts the signatures; what
     the page gets has the standard's shape (instanceof, toJSON, the response's methods);
  2. the list cannot be pressed in its first half second; "a security key or another device" hands the request to
     Firefox's own code and eusafe is not asked; closing the list, the page giving up, and leaving the tab are "no";
     an excluded account is InvalidStateError; a no in eusafe is NotAllowedError; a locked eusafe says so and lists
     after Unlock;
  3. eusafe is never asked for: a site id that is a shared ending, another site's id, an autofill (conditional)
     request, a security key asked for by name, an algorithm eusafe does not make, a frame inside another site's
     page, a tab that is not in front, a second request without a gesture, a page process that lies about itself;
  4. with "No passkeys from eusafe" the page has Firefox's own functions again.

By default eusafe is a STAND-IN on a socket in the test's own runtime folder: it speaks eusafe's protocol and makes
real P-256 passkeys (Python), so this run proves the LAYER and the page's side. With --runtime DIR the browser talks
to a REAL eusafe listening in DIR/eusafe/agent.sock (eusafe-desktop's EubrowserPasskeyEndToEndTest does this with
EULOCK_E2E=1): then part 1 is eusafe's own bytes through the real browser, judged by the relying party here.

Lays the layer onto a COPY of the installed engine with a temporary profile (your eubrowser, its profile and your
eusafe are never touched or asked); the copy is deleted at the end. The profile sends everything that is not this
machine to a proxy that does not exist.

    python3 eubrowser/desktop/tests/eulock_passkey_test.py [--engine DIR] [--keep] [--runtime DIR]
"""
import argparse, base64, hashlib, http.server, importlib.util, json, os, secrets, shutil, socket, ssl, subprocess, sys, tempfile, threading, urllib.parse
from own_home import start_engine, copy_engine, own_home

HERE = os.path.dirname(os.path.abspath(__file__))
LAYER = os.path.join(HERE, "..", "layer")
RP_CHECK = os.path.join(HERE, "..", "..", "..", "eusafe-core", "src", "test", "resources", "fixtures", "passkeys", "rp_check.py")
spec = importlib.util.spec_from_file_location("rp_check", RP_CHECK); rp = importlib.util.module_from_spec(spec); spec.loader.exec_module(rp)
b64u, unb64u = rp.b64u, rp.unb64u
RP_ID = "shop.localhost"

PAGE = r"""<!doctype html><title>loading</title><style>button{display:block;margin:6px;padding:6px 10px}</style>
<button id="register" data-f="register">Create a passkey</button>
<button id="register-again" data-f="register" data-o='{"again":true}'>Create again (excluded)</button>
<button id="register-suffix" data-f="register" data-o='{"rpId":"localhost"}'>Create for "localhost"</button>
<button id="register-key" data-f="register" data-o='{"attachment":"cross-platform","abortAfter":3000}'>Create on a security key</button>
<button id="register-rsa" data-f="register" data-o='{"algs":[-257],"abortAfter":3000}'>Create RS256 only</button>
<button id="signin" data-f="signin">Sign in</button>
<button id="signin-required" data-f="signin" data-o='{"uv":"required"}'>Sign in, verified</button>
<button id="signin-abortable" data-f="signin" data-o='{"abortAfter":5000}'>Sign in (gives up after 5 s)</button>
<button id="signin-conditional" data-f="signin" data-o='{"mediation":"conditional","abortAfter":2000}'>Sign in (autofill)</button>
<button id="signin-shop" data-f="signin" data-o='{"abortAfter":3000}'>Sign in to the shop</button>
<button id="signin-later" data-f="signin" data-o='{"delay":2500,"abortAfter":6000}'>Sign in later</button>
<script>
const b64 = b => btoa(String.fromCharCode(...new Uint8Array(b))).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const unb64 = s => Uint8Array.from(atob(s.replace(/-/g, "+").replace(/_/g, "/")), c => c.charCodeAt(0));
const same = (a, b) => JSON.stringify(a) === JSON.stringify(b);
function signalOf(o) { if (!o.abortAfter) return undefined; const c = new AbortController(); setTimeout(() => c.abort(), o.abortAfter); return c.signal; }
async function register(o, id) {
  const signal = signalOf(o);
  const opt = await (await fetch("/options?kind=create&id=" + id + (o.again ? "&again=1" : ""))).json();
  const cred = await navigator.credentials.create({ signal, publicKey: {
    challenge: unb64(opt.challenge), rp: { name: "The Shop", id: o.rpId || opt.rpId }, user: { id: unb64(opt.userId), name: "anna", displayName: "Anna A." },
    pubKeyCredParams: (o.algs || [-257, -7]).map(alg => ({ type: "public-key", alg })),
    authenticatorSelection: Object.assign({ residentKey: "required", userVerification: o.uv || "preferred" }, o.attachment ? { authenticatorAttachment: o.attachment } : {}),
    excludeCredentials: opt.exclude.map(x => ({ type: "public-key", id: unb64(x) })), extensions: { credProps: true, prf: {}, largeBlob: { support: "preferred" } } } });
  const r = cred.response, j = cred.toJSON();
  const shape = [cred instanceof PublicKeyCredential, r instanceof AuthenticatorAttestationResponse, cred.type, cred.rawId instanceof ArrayBuffer && b64(cred.rawId) === cred.id,
    cred.authenticatorAttachment, r.getTransports().join(), r.getPublicKeyAlgorithm(), r.getPublicKey() instanceof ArrayBuffer, r.getAuthenticatorData() instanceof ArrayBuffer,
    JSON.stringify(cred.getClientExtensionResults()), Object.prototype.toString.call(cred), Object.keys(cred).length,
    same(j.response.clientDataJSON, b64(r.clientDataJSON)) && same(j.response.attestationObject, b64(r.attestationObject)) && j.id === cred.id && j.type === "public-key",
    JSON.stringify(cred).length > 100].join(",");
  const res = await (await fetch("/finish", { method: "POST", body: JSON.stringify({ kind: "create", session: opt.session, id: cred.id,
    clientDataJSON: b64(r.clientDataJSON), attestationObject: b64(r.attestationObject) }) })).json();
  return (res.ok ? "ok" : "refused " + res.why) + ":" + shape;
}
async function signin(o, id) {
  const signal = signalOf(o);
  if (o.delay) await new Promise(r => setTimeout(r, o.delay));
  const opt = await (await fetch("/options?kind=get&id=" + id + (o.uv ? "&uv=" + o.uv : ""))).json();
  const req = { signal, publicKey: { challenge: unb64(opt.challenge), rpId: opt.rpId, userVerification: o.uv || "preferred" } };
  if (o.mediation) req.mediation = o.mediation;
  const cred = await navigator.credentials.get(req);
  const r = cred.response, j = cred.toJSON();
  const shape = [cred instanceof PublicKeyCredential, r instanceof AuthenticatorAssertionResponse, cred.type, b64(cred.rawId) === cred.id, cred.authenticatorAttachment,
    r.userHandle instanceof ArrayBuffer, JSON.stringify(cred.getClientExtensionResults()), same(j.response.signature, b64(r.signature)) && same(j.response.userHandle, b64(r.userHandle))].join(",");
  const res = await (await fetch("/finish", { method: "POST", body: JSON.stringify({ kind: "get", session: opt.session, id: cred.id, clientDataJSON: b64(r.clientDataJSON),
    authenticatorData: b64(r.authenticatorData), signature: b64(r.signature), userHandle: b64(r.userHandle) }) })).json();
  return (res.ok ? "ok" : "refused " + res.why) + ":" + shape;
}
async function go(f, o, id) {
  document.title = "busy:" + id;
  try { document.title = "done:" + id + ":" + await window[f](o, id); } catch (e) { document.title = "done:" + id + ":" + (e && e.name || e); }
}
for (const b of document.querySelectorAll("button")) b.onclick = () => go(b.dataset.f, JSON.parse(b.dataset.o || "{}"), b.id);
(async () => {
  let uvpa = "none";
  try { uvpa = await PublicKeyCredential.isUserVerifyingPlatformAuthenticatorAvailable(); } catch (e) { uvpa = "error"; }
  const native = /\[native code\]/.test(Function.prototype.toString.call(navigator.credentials.get));
  if (location.pathname === "/eager") {
    document.title = "ready:eager";
    try { await signin({}, "eager1"); } catch (e) {}
    try { await signin({ abortAfter: 2000 }, "eager2"); } catch (e) {}
    return;
  }
  document.title = "ready:" + uvpa + ":" + (native ? "native" : "ours");
})();
</script>"""

class RelyingParty:
    """The site: challenges out, registrations and sign-ins judged by rp_check. One server, three names."""
    def __init__(self, cert, key):
        self.sessions, self.creds, self.log, self.shop = {}, {}, [], ""
        outer = self
        class H(http.server.BaseHTTPRequestHandler):
            def log_message(self, *a): pass
            def send(self, body, kind="text/html"):
                self.send_response(200); self.send_header("Content-Type", kind); self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)
            def do_GET(self):
                u = urllib.parse.urlparse(self.path); q = dict(urllib.parse.parse_qsl(u.query))
                if u.path == "/options":
                    s = secrets.token_hex(8)
                    ch = secrets.token_bytes(32)
                    outer.sessions[s] = {"challenge": ch, "kind": q.get("kind"), "uv": q.get("uv") == "required", "id": q.get("id")}
                    self.send(json.dumps({"session": s, "challenge": b64u(ch), "rpId": RP_ID, "userId": b64u(b"account-anna"),
                                          "exclude": list(outer.creds) if q.get("again") else []}).encode(), "application/json")
                elif u.path == "/outer": self.send(('<!doctype html><title>ready</title><iframe src="%s/" width="600" height="500"></iframe>' % outer.shop).encode())
                else: self.send(PAGE.encode())
            def do_POST(self):
                body = json.loads(self.rfile.read(int(self.headers.get("Content-Length", "0"))))
                s = outer.sessions.pop(body.get("session"), None)
                origin = "https://" + self.headers.get("Host", "")
                entry = {"kind": body.get("kind"), "origin": origin, "button": s and s["id"]}
                try:
                    if not s or s["kind"] != body.get("kind"): raise rp.Refused("no such session")
                    if body["kind"] == "create":
                        r = rp.verify_registration(unb64u(body["attestationObject"]), unb64u(body["clientDataJSON"]), s["challenge"], origin, RP_ID, s["uv"])
                        if r["credentialId"] != body["id"]: raise rp.Refused("the id is not the one in the attestation")
                        outer.creds[r["credentialId"]] = r["cose"]
                    else:
                        cose = outer.creds.get(body["id"])
                        if not cose: raise rp.Refused("an unknown credential")
                        r = rp.verify_assertion(cose, unb64u(body["authenticatorData"]), unb64u(body["clientDataJSON"]), unb64u(body["signature"]), s["challenge"], origin, RP_ID, s["uv"])
                        if unb64u(body.get("userHandle") or "") != b"account-anna": raise rp.Refused("another account's handle")
                    entry.update(ok=True, flags=r["flags"], aaguid=r.get("aaguid"))
                    answer = {"ok": True}
                except Exception as e:
                    entry.update(ok=False, why=str(e)); answer = {"ok": False, "why": str(e)}
                outer.log.append(entry)
                self.send(json.dumps(answer).encode(), "application/json")
        self.srv = http.server.ThreadingHTTPServer(("127.0.0.1", 0), H)
        ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER); ctx.load_cert_chain(cert, key)
        self.srv.socket = ctx.wrap_socket(self.srv.socket, server_side=True)
        self.port = self.srv.server_address[1]
        self.shop = "https://shop.localhost:%d" % self.port
        threading.Thread(target=self.srv.serve_forever, daemon=True).start()

def make_certificate(work):
    """A certificate authority and one certificate for the three names, for this run only (openssl, local)."""
    d = os.path.join(work, "tls"); os.makedirs(d)
    q = dict(stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, check=True, cwd=d)
    subprocess.run(["openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-keyout", "ca.key", "-out", "ca.pem", "-days", "2", "-subj", "/CN=eusafe passkey test",
                    "-addext", "basicConstraints=critical,CA:TRUE", "-addext", "keyUsage=critical,keyCertSign,cRLSign"], **q)
    subprocess.run(["openssl", "req", "-newkey", "rsa:2048", "-nodes", "-keyout", "srv.key", "-out", "srv.csr", "-subj", "/CN=shop.localhost"], **q)
    open(os.path.join(d, "ext.cnf"), "w").write("subjectAltName=DNS:shop.localhost,DNS:login.shop.localhost,DNS:other.localhost\nbasicConstraints=CA:FALSE\nextendedKeyUsage=serverAuth\n")
    subprocess.run(["openssl", "x509", "-req", "-in", "srv.csr", "-CA", "ca.pem", "-CAkey", "ca.key", "-CAcreateserial", "-out", "srv.pem", "-days", "2", "-extfile", "ext.cnf"], **q)
    return os.path.join(d, "ca.pem"), os.path.join(d, "srv.pem"), os.path.join(d, "srv.key")

# eusafe's own authenticator model since 2026-12-23 (eusafe-core Passkeys.AAGUID_TEXT); zeros before.
AAGUID = bytes.fromhex("0b200d29d2bb435e9238e37db822e0dd")


def stand_in(path, seen):
    """A STAND-IN for eusafe: its protocol (docs/EUSAFE_FORMAT.md §17), real P-256 passkeys. The real rules are eusafe's, tested there."""
    from cryptography.hazmat.primitives.asymmetric import ec
    from cryptography.hazmat.primitives import hashes, serialization
    os.makedirs(os.path.dirname(path), exist_ok=True)
    s = socket.socket(socket.AF_UNIX); s.bind(path); s.listen(8)
    held, state = {}, {"locked": False, "decline": False, "shows": 0}
    def origin_of(url):
        u = urllib.parse.urlparse(url or "")
        return ("https://" + u.netloc, u.hostname) if u.scheme == "https" and u.hostname else (None, None)
    def auth_data(rp_id, flags, attested=b""):
        return hashlib.sha256(rp_id.encode()).digest() + bytes([flags]) + b"\0\0\0\0" + attested
    def client_data(typ, challenge, origin):
        return json.dumps({"type": typ, "challenge": challenge, "origin": origin, "crossOrigin": False}, separators=(",", ":")).encode()
    def answer(req):
        op = req.get("op")
        if op == "test-mark": return {"ok": True}
        if op == "test-control":
            for k in ("locked", "decline"):
                if k in req: state[k] = bool(req[k])
            return {"ok": True}
        if op == "show":
            state["shows"] += 1; state["locked"] = False
            return {"ok": True}
        if op == "status": return {"ok": True, "enabled": True, "locked": state["locked"], "paired": req.get("token") == "test-token", "offerSave": True, "inline": False, "suggest": False, "forms": False, "passkeys": True}
        if req.get("token") != "test-token": return {"ok": False, "error": "not-allowed"}
        if op not in ("passkeys", "passkeyGet", "passkeyCreate"): return {"ok": True, "items": []} if op in ("logins", "forms") else {"ok": False, "error": "unknown"}
        origin, host = origin_of(req.get("url")); top, _ = origin_of(req.get("top"))
        rp_id = req.get("rpId") or host
        if not origin or not (host == rp_id or host.endswith("." + rp_id)) or rp_id == "localhost": return {"ok": False, "error": "not-for-this-site"}
        if top != origin: return {"ok": False, "error": "cross-origin"}
        if op == "passkeys":
            if state["locked"]: return {"ok": True, "locked": True}
            allow = req.get("allow") or []
            return {"ok": True, "rpId": rp_id, "items": [{"id": i, "entry": "e" + i[:6], "title": "The Shop", "user": k["user"], "name": "Anna A."} for i, k in held.items()
                                                         if k["rp"] == rp_id and (not allow or i in allow)]}
        if state["locked"]: return {"ok": True, "locked": True}
        if op == "passkeyCreate":
            if state["decline"]: return {"ok": False, "error": "declined"}
            if any(i in held for i in req.get("exclude") or []): return {"ok": False, "error": "already-there"}
            if -7 not in (req.get("algs") or []): return {"ok": False, "error": "no-algorithm"}
            key = ec.generate_private_key(ec.SECP256R1()); n = key.public_key().public_numbers()
            cid = secrets.token_bytes(32)
            cose = rp.cbor_encode({1: 2, 3: -7, -1: 1, -2: n.x.to_bytes(32, "big"), -3: n.y.to_bytes(32, "big")})
            ad = auth_data(rp_id, 0x01 | 0x04 | 0x08 | 0x10 | 0x40, AAGUID + len(cid).to_bytes(2, "big") + cid + cose)
            held[b64u(cid)] = {"key": key, "rp": rp_id, "user": req.get("userName") or "", "handle": req.get("userId")}
            return {"ok": True, "id": b64u(cid), "clientDataJSON": b64u(client_data("webauthn.create", req["challenge"], origin)),
                    "attestationObject": b64u(rp.cbor_encode({"fmt": "none", "attStmt": {}, "authData": ad})), "authenticatorData": b64u(ad),
                    "publicKey": b64u(key.public_key().public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)),
                    "publicKeyAlgorithm": -7, "transports": ["internal"], "uv": True}
        k = held.get(req.get("id"))
        if not k or k["rp"] != rp_id: return {"ok": False, "error": "no-such-passkey"}
        cd = client_data("webauthn.get", req["challenge"], origin)
        ad = auth_data(rp_id, 0x01 | 0x04 | 0x08 | 0x10)
        sig = k["key"].sign(ad + hashlib.sha256(cd).digest(), ec.ECDSA(hashes.SHA256()))
        return {"ok": True, "id": req["id"], "clientDataJSON": b64u(cd), "authenticatorData": b64u(ad), "signature": b64u(sig), "userHandle": k["handle"], "uv": True}
    def serve():
        while True:
            try: c, _ = s.accept()
            except OSError: return
            try:
                data = b""
                while not data.endswith(b"\n"):
                    chunk = c.recv(65536)
                    if not chunk: break
                    data += chunk
                req = json.loads(data.decode())
                seen.append(req)
                c.sendall((json.dumps(answer(req)) + "\n").encode())
            except Exception as e:
                try: c.sendall((json.dumps({"ok": False, "error": "stand-in: %s" % e}) + "\n").encode())
                except OSError: pass
            finally: c.close()
    threading.Thread(target=serve, daemon=True).start()
    return s, state

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--engine", default=os.path.expanduser("~/.local/share/eubrowser/firefox"))
    ap.add_argument("--keep", action="store_true")
    ap.add_argument("--runtime", help="use the real eusafe listening in RUNTIME/eusafe/agent.sock")
    a = ap.parse_args()
    work = tempfile.mkdtemp(prefix="eulock-passkey-test-")
    try:
        engine = os.path.join(work, "firefox")
        # (a staged engine update is left out of the COPY, as in eulock_fill_test.py)
        copy_engine(a.engine, engine)
        shutil.copy(os.path.join(LAYER, "autoconfig.js"), os.path.join(engine, "defaults", "pref", "autoconfig.js"))
        mod = os.path.join(engine, "eubrowser-eulock"); os.makedirs(mod, exist_ok=True)
        for n in os.listdir(os.path.join(LAYER, "eulock")): shutil.copy(os.path.join(LAYER, "eulock", n), mod)
        shutil.copy(os.path.join(HERE, "EulockPasskeySelfTest.sys.mjs"), mod)
        shutil.copy(os.path.join(HERE, "EulockTestHandChild.sys.mjs"), mod)
        open(os.path.join(engine, "eubrowser.cfg"), "w").write(open(os.path.join(LAYER, "eubrowser.cfg")).read() + """
// TEST ONLY (eulock_passkey_test.py, on a copy of the engine).
(function () {
  try {
    var r = getenv("EULOCK_PASSKEY_TEST");
    if (r) ChromeUtils.importESModule("resource://eubrowser-eulock/EulockPasskeySelfTest.sys.mjs").start(r);
  } catch (e) { Components.utils.reportError(e); }
})();
""")
        ca, cert, key = make_certificate(work)
        site = RelyingParty(cert, key)
        seen = []
        if a.runtime: runtime, agent, state = a.runtime, None, {}
        else:
            runtime = os.path.join(work, "run"); os.makedirs(runtime)
            agent, state = stand_in(os.path.join(runtime, "eusafe", "agent.sock"), seen)
        profile = os.path.join(work, "profile"); os.makedirs(profile)
        with open(os.path.join(profile, "user.js"), "w") as f:
            for k, v in [("eubrowser.eulock.fill", "true"), ("eubrowser.eulock.token", '"test-token"'), ("eubrowser.eulock.breach", "false"),
                         ("browser.aboutwelcome.enabled", "false"), ("browser.startup.upgradeDialog.enabled", "false"), ("trailhead.firstrun.didSeeAboutWelcome", "true"),
                         ("browser.startup.homepage_override.mstone", '"ignore"'), ("startup.homepage_welcome_url", '""'), ("browser.startup.page", "0"),
                         ("browser.newtabpage.activity-stream.asrouter.providers.onboarding", '""'), ("browser.newtabpage.activity-stream.asrouter.providers.message-groups", '""'),
                         ("messaging-system.rsexperimentloader.enabled", "false"), ("network.dns.disableIPv6", "true"), ("devtools.console.stdout.chrome", "true"),
                         ("devtools.console.stdout.content", "true"), ("app.update.disabledForTesting", "true"), ("browser.shell.checkDefaultBrowser", "false"),
                         # nothing leaves this machine: whatever is not local goes to a proxy that does not exist
                         ("network.proxy.type", "1"), ("network.proxy.http", '"127.0.0.1"'), ("network.proxy.http_port", "9"), ("network.proxy.ssl", '"127.0.0.1"'),
                         ("network.proxy.ssl_port", "9"), ("network.proxy.no_proxies_on", '"127.0.0.1, localhost, .localhost"'), ("network.proxy.allow_hijacking_localhost", "false"),
                         ("network.captive-portal-service.enabled", "false"), ("network.connectivity-service.enabled", "false")]:
                f.write('user_pref("%s", %s);\n' % (k, v))
        result = os.path.join(work, "result.json")
        config = {"result": result, "ca": ca, "shop": site.shop, "login": "https://login.shop.localhost:%d" % site.port, "other": "https://other.localhost:%d" % site.port,
                  "mode": "real" if a.runtime else "stand-in"}
        # (who listens at eusafe's place is not looked at here: the stand-in is this test's Python, a real one a build of the caller's)
        env = dict(os.environ, EULOCK_SELFTEST_AGENT="*", XDG_RUNTIME_DIR=runtime, EULOCK_PASSKEY_TEST=json.dumps(config), MOZ_HEADLESS="1")
        own_home(env, work)
        env.pop("EUBROWSER_LAUNCHER", None)
        p = start_engine(engine, profile, env, work, timeout=420)
        if agent: agent.close()
        site.srv.shutdown()
        if os.environ.get("EULOCK_TEST_LOG"):
            print("\n".join(l for l in p.stdout.decode(errors="replace").splitlines() if "eusafe" in l.lower() or "Error" in l)[-8000:])
        if not os.path.exists(result):
            print(p.stdout.decode(errors="replace")[-4000:]); raise SystemExit("no result — Firefox output above")
        r = json.load(open(result))

        failures = []
        def check(ok, what):
            print(("  ok   " if ok else "  FAIL ") + what)
            if not ok: failures.append(what)
        def between(a_, b_):
            """What the stand-in eusafe was asked between two of the test's marks: the passkey requests only."""
            names = [(q.get("name") if q.get("op") == "test-mark" else None) for q in seen]
            i = names.index(a_) if a_ in names else len(seen); j = names.index(b_) if b_ in names else len(seen)
            return [q["op"] for q in seen[i:j] if q.get("op") in ("passkeys", "passkeyGet", "passkeyCreate")]
        log = site.log
        def judged(button, origin=None): return [e for e in log if e["button"] == button and (origin is None or e["origin"] == origin)]

        if r.get("error"): check(False, "the run ended early: %s (steps done: %s)" % (r["error"][:600], r.get("steps")))
        check(r.get("paired"), "eusafe allowed this browser")
        print("1. a passkey is made and signs in; the relying party (rp_check.py) judges")
        check(r.get("ready") == "ready:true:native", "with eusafe's passkeys on, the page is told a built-in authenticator is there (%s)" % r.get("ready"))
        check(r.get("createList") and any("Keep it in eusafe" in x for x in r.get("createRows", [])) and any("security key" in x for x in r.get("createRows", [])),
              "the page's create() puts up the browser's list: eusafe, or a security key or another device (%s)" % r.get("createRows"))
        check(any("shop.localhost" in w for w in r.get("createWords", [])), "the list names the site id (%s)" % r.get("createWords"))
        check(r.get("earlyClickIgnored"), "a press in the list's first half second does nothing")
        SHAPE_C = 'true,true,public-key,true,platform,internal,-7,true,true,{"credProps":{"rk":true},"prf":{"enabled":false},"largeBlob":{"supported":false}},[object PublicKeyCredential],0,true,true'
        check(r.get("registered") == "done:register:ok:" + SHAPE_C, "the passkey is made; the page has a PublicKeyCredential of the standard's shape (%s)" % r.get("registered"))
        reg = judged("register", site.shop)
        check(len(reg) >= 1 and reg[0]["ok"] and reg[0]["aaguid"] == AAGUID.hex(), "the relying party accepts the registration: attestation none, eusafe's own model, the site id's hash, the challenge, this origin (%s)" % reg[:1])
        # the page asked "preferred", as Google and most sites do: made checked, so the site may take it without a password
        check(len(reg) >= 1 and reg[0].get("flags", 0) & 4, "a site that only PREFERS the person checked gets a passkey made verified (flags %s)" % [e.get("flags") for e in reg[:1]])
        check(r.get("getList") and any("anna" in x and "passkey in eusafe" in x for x in r.get("getRows", [])), "get() lists the passkey by its account (%s)" % r.get("getRows"))
        SHAPE_G = "true,true,public-key,true,platform,true,{},true"
        check(r.get("signedIn") == "done:signin:ok:" + SHAPE_G, "signed in; the page has the assertion in the standard's shape (%s)" % r.get("signedIn"))
        s1 = judged("signin", site.shop)
        check(len(s1) >= 1 and s1[0]["ok"] and s1[0].get("flags", 0) & 4, "the relying party accepts the signature, which says verified though the site only preferred it (%s)" % s1[:1])
        s2 = judged("signin", config["login"])
        check(r.get("signedInBelow", "").startswith("done:signin:ok") and len(s2) == 1 and s2[0]["ok"], "the same passkey signs in on login.shop.localhost, with that origin in what is signed (%s)" % s2)
        s3 = judged("signin-required")
        check(r.get("signedInRequired", "").startswith("done:signin-required:ok") and len(s3) == 1 and s3[0]["ok"] and s3[0]["flags"] & 4,
              "where the site requires the person checked, the signature says verified and the relying party accepts it (%s)" % s3)
        if a.runtime:
            print("REAL eusafe: registrations and sign-ins judged: %s" % json.dumps([(e["button"], e["origin"], e["ok"], e.get("flags"), e.get("why")) for e in log]))
        else:
            print("2. the person's other choices")
            check(r.get("engineTook") in ("done:signin-abortable:AbortError", "done:signin-abortable:NotAllowedError") and "passkeyGet" not in between("signin-abortable", "signin"),
                  "\"a security key or another device\": Firefox's own code takes the request, eusafe is not asked to sign (%s; Firefox's prompts: %s)" % (r.get("engineTook"), r.get("engineNotifications")))
            check(r.get("closed") == "done:signin:NotAllowedError", "closing the list is no (%s)" % r.get("closed"))
            check(r.get("aborted") == "done:signin-abortable:AbortError" and r.get("abortedListGone"), "the page gives up: the list goes, AbortError (%s)" % r.get("aborted"))
            check(r.get("leftTab") == "done:signin:NotAllowedError" and r.get("leftTabListGone"), "another tab is chosen: the list goes, no (%s)" % r.get("leftTab"))
            check(r.get("excluded") == "done:register-again:InvalidStateError", "an account that already has the passkey: InvalidStateError (%s)" % r.get("excluded"))
            check(r.get("declined") == "done:register:NotAllowedError", "no in eusafe's window: NotAllowedError (%s)" % r.get("declined"))
            check(any("locked" in w for w in r.get("lockedWords", [])) and any("Unlock eusafe" in x for x in r.get("lockedRows", [])) and not any("anna" in x for x in r.get("lockedRows", [])),
                  "eusafe locked: the list says so and names no passkey (%s)" % r.get("lockedRows"))
            check(state.get("shows") == 1 and any("anna" in x for x in r.get("unlockedRows", [])) and r.get("afterUnlock", "").startswith("done:signin:ok"),
                  "Unlock brings eusafe forward once; open, the passkey is listed and signs in (%s)" % r.get("afterUnlock"))
            print("3. what eusafe is never asked for")
            for name, mark, nxt, what, want in [
                ("suffixId", "register-suffix", "signin-conditional", "a site id that is a shared ending (\"localhost\")", ["SecurityError"]),
                ("conditional", "signin-conditional", "register-key", "an autofill (conditional) request", ["AbortError", "NotAllowedError", "NotSupportedError", "TypeError"]),
                ("crossPlatform", "register-key", "register-rsa", "a security key asked for by name", ["AbortError", "NotAllowedError"]),
                ("noEs256", "register-rsa", "signin-shop", "only an algorithm eusafe does not make", ["AbortError", "NotAllowedError", "NotSupportedError"]),
                ("otherSite", "signin-shop", "framed", "another site asking for the shop's id", ["SecurityError"])]:
                v = r.get(name) or {}
                check(not v.get("shown") and between(mark, nxt) == [] and any(str(v.get("title", "")).endswith(":" + w) for w in want),
                      "%s: no list, eusafe not asked, Firefox answers itself (%s)" % (what, v.get("title")))
            check(r.get("framed") and not r.get("framedList") and between("framed", "background") == [], "the shop's page inside another site's page: no list, eusafe not asked")
            check(r.get("background") and not r.get("backgroundList") and between("background", "eager") == [], "a tab that is not in front: no list, eusafe not asked")
            e = r.get("eager") or {}
            check(e.get("first") and not e.get("again") and between("eager", "lying").count("passkeys") == 1, "a page asking twice with no gesture: one list, then Firefox's own (%s, %s)" % (e, between("eager", "lying")))
            lies = r.get("lies") or {}
            check(lies and all(v == '{"use":"engine"}' for v in lies.values()) and between("lying", "end-of-quiet") == [],
                  "a page process that lies (another site's id, a shared ending, a challenge that is none, no algorithm, nothing, another word): Firefox's own, eusafe not asked (%s)" % lies)
            check(r.get("rule") == [True, True, False, False, False, True, False, False, False, False, False, False], "the browser's own site rule, by its Public Suffix List (%s)" % r.get("rule"))
            asked = [q for q in seen if q.get("op") in ("passkeys", "passkeyGet", "passkeyCreate")]
            check(asked and all(q.get("rpId") == RP_ID and q.get("url") in (site.shop + "/", config["login"] + "/") and q.get("top") == q.get("url") for q in asked),
                  "every passkey request eusafe got named the shop's id, from the shop's own pages, top page the same (%d requests)" % len(asked))
            print("4. \"No passkeys from eusafe\"")
            check(r.get("offReady") == "ready:false:native", "the page has Firefox's own functions, and no built-in authenticator is claimed (%s)" % r.get("offReady"))
            check(not r.get("offList") and between("off", "end") == [] and str(r.get("off", "")).startswith("done:signin-abortable:"), "a request is Firefox's alone: no list, eusafe not asked (%s)" % r.get("off"))
        refused = [e for e in log if not e["ok"]]
        check(not refused, "the relying party refused nothing it was sent (%s)" % refused)
        print("relying party: %d judged, %d accepted" % (len(log), len([e for e in log if e["ok"]])))
        if failures:
            print("\n%d FAILED" % len(failures)); sys.exit(1)
        print("\nall passed")
    finally:
        if not a.keep: shutil.rmtree(work, ignore_errors=True)
        else: print("kept:", work)

if __name__ == "__main__":
    main()
