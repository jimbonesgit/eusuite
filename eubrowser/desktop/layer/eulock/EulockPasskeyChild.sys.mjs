/* eubrowser × eusafe — PASSKEYS, the page side (docs/EUSAFE.md §14.10).
 *
 * The engine is not touched. Before a page's own scripts run, this puts two
 * functions of ours in front of navigator.credentials.create and .get, in
 * that page only. Ours do one thing: ask the window side (EulockPasskey.sys.mjs)
 * whether eusafe is to answer. If not — eusafe's passkeys are off, the page is
 * not one eusafe will serve, the person picked "a security key or another
 * device", the request is of a kind eusafe does not do — the ENGINE'S OWN
 * function is called with the page's own arguments, exactly as if this file
 * were not there. Security keys and everything else Firefox does go on working.
 *
 * NOTHING HERE IS TRUSTED by the window side or by eusafe: this file runs in
 * the page's process. It says what the page asked for; where the page is, the
 * window side takes from the browser itself. A page that got hold of these
 * functions could ask for exactly what it can already ask for.
 *
 * What a page can tell: the two functions are not the engine's (their text is
 * not "[native code]"), and with eusafe's passkeys on this browser says it has
 * a built-in authenticator. The credential handed back has the standard's
 * shape and prototype but is made here.
 *
 * WHAT A SITE READS TO DECIDE WHAT A PASSKEY IS GOOD FOR, and what it is told
 * (2026-12-23; WebAuthn Level 3). Each is the truth about eusafe:
 *  - authenticatorAttachment "platform" (§5.1: it is in this device, not a key
 *    plugged in); transports ["internal"] (§5.8.4; not "hybrid": eusafe does
 *    not sign for another device over a QR code);
 *  - credProps.rk true when asked (§10.1.3: every passkey eusafe makes can be
 *    found by a sign-in that names no account);
 *  - prf asked at a making: { enabled: false } (§10.1.4); largeBlob asked as
 *    "preferred": { supported: false } (§10.1.5). Not done, and said so. A
 *    making that REQUIRES largeBlob, or enforces a credProtect level above
 *    the plain one, is the engine's alone: eusafe could not keep that promise;
 *  - isUserVerifyingPlatformAuthenticatorAvailable is true where this browser
 *    is allowed by eusafe and its passkeys are on (eusafe can check the
 *    person: its unlock), by the browser's own settings alone: eusafe is not
 *    asked, so a page cannot tell whether it is running; otherwise the
 *    engine's own answer;
 *  - a sign-in from the page's autofill list (mediation "conditional") and
 *    everything not named here (getClientCapabilities, the signal methods,
 *    related origins) is the engine's own, untouched: eusafe claims none.
 */

const PREF_ON = "eubrowser.eulock.fill";
const PREF_PAIRED = "eubrowser.eulock.paired";
const PREF_PASSKEYS = "eubrowser.eulock.passkeys";

function unb64(text) {
  const s = atob(String(text).replace(/-/g, "+").replace(/_/g, "/"));
  const b = new Uint8Array(s.length);
  for (let i = 0; i < s.length; i++) b[i] = s.charCodeAt(i);
  return b;
}
function b64(bytes) {
  let s = "";
  for (const x of bytes) s += String.fromCharCode(x);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}
/** A BufferSource the page gave (already copied into this side) as base64url; null when it is not one. */
function bytesOf(v) {
  try {
    if (v instanceof ArrayBuffer) return b64(new Uint8Array(v));
    if (ArrayBuffer.isView(v)) return b64(new Uint8Array(v.buffer, v.byteOffset, v.byteLength));
  } catch (e) {}
  return null;
}
const text = (v, max = 512) => (typeof v === "string" ? v.slice(0, max) : "");

export class EulockPasskeyChild extends JSWindowActorChild {
  handleEvent(event) {
    if (event.type === "DOMDocElementInserted" && event.target === this.document) this.install();
  }

  on() {
    try {
      return Services.prefs.getBoolPref(PREF_ON, false) && Services.prefs.getBoolPref(PREF_PAIRED, false) && Services.prefs.getBoolPref(PREF_PASSKEYS, true);
    } catch (e) { return false; }
  }

  install() {
    const win = this.contentWindow;
    if (!win || !this.on() || !win.isSecureContext) return;
    let w;
    try { w = Cu.waiveXrays(win); } catch (e) { return; }
    const proto = w.CredentialsContainer?.prototype;
    if (!proto || !w.PublicKeyCredential || this.installed) return;
    this.installed = true;
    const original = { create: proto.create, get: proto.get };
    const actor = this;
    let unasked = 0;      // requests of this document's that came with no gesture: eusafe's list is put up for the first only

    const wrap = kind => function (options) {
      const self = this;
      const engine = () => original[kind].call(self, options);
      let said;
      try { said = actor.read(kind, options); } catch (e) { said = null; }
      if (!said || !actor.on()) return engine();
      const active = !!win.navigator.userActivation?.isActive;
      if (!active && unasked++ > 0) return engine();
      return new w.Promise(Cu.exportFunction((resolve, reject) => {
        let done = false;
        const fail = name => { if (!done) { done = true; reject(new win.DOMException(name === "AbortError" ? "The operation was aborted." : "The request is not allowed.", name)); } };
        let signal = null;
        try { signal = Cu.waiveXrays(options).signal || null; } catch (e) {}
        const id = Math.random().toString(36).slice(2);
        if (signal) {
          try {
            if (signal.aborted) { fail("AbortError"); return; }
            signal.addEventListener("abort", Cu.exportFunction(() => { fail("AbortError"); try { actor.sendAsyncMessage("EulockPasskey:Abort", { id }); } catch (e) {} }, win), { once: true });
          } catch (e) {}
        }
        actor.sendQuery("EulockPasskey:Ask", { id, kind, said }).then(answer => {
          if (done) return;
          if (!answer || answer.use === "engine") { done = true; try { resolve(engine()); } catch (e) { reject(e); } return; }
          if (answer.error) { fail(answer.error); return; }
          try { done = true; resolve(actor.credential(win, w, kind, said, answer)); } catch (e) { done = false; fail("NotAllowedError"); }
        }, () => { if (!done) { done = true; try { resolve(engine()); } catch (e) { reject(e); } } });
      }, win));
    };

    try {
      Object.defineProperty(proto, "create", { value: Cu.exportFunction(wrap("create"), win), writable: true, enumerable: true, configurable: true });
      Object.defineProperty(proto, "get", { value: Cu.exportFunction(wrap("get"), win), writable: true, enumerable: true, configurable: true });
      // With eusafe's passkeys on and this browser allowed by it, this browser has an authenticator of its own that checks the person:
      // sites ask this before offering a passkey. Switched off (or never allowed), the engine's own answer. eusafe is not asked.
      const engineSays = w.PublicKeyCredential.isUserVerifyingPlatformAuthenticatorAvailable;
      Object.defineProperty(w.PublicKeyCredential, "isUserVerifyingPlatformAuthenticatorAvailable",
        { value: Cu.exportFunction(() => new w.Promise(Cu.exportFunction(resolve => {
            const engine = () => { try { resolve(engineSays.call(w.PublicKeyCredential)); } catch (e) { resolve(false); } };
            if (!actor.on()) { engine(); return; }
            actor.sendQuery("EulockPasskey:Can", {}).then(yes => { if (yes === true) resolve(true); else engine(); }, engine);
          }, win)), win), writable: true, enumerable: true, configurable: true });
    } catch (e) {}
  }

  /**
   * What the page asked for, as plain values; null when it is not a request eusafe answers (no publicKey, an autofill
   * request, a security key asked for by name, something that does not read): the engine's own function then runs.
   */
  read(kind, options) {
    if (!options || typeof options !== "object") return null;
    const o = Cu.waiveXrays(options);
    if (o.mediation === "conditional" || o.mediation === "silent") return null;
    if (!o.publicKey || typeof o.publicKey !== "object") return null;
    // a copy of the page's own values, taken once: what is read below cannot change under it
    const pk = Cu.cloneInto(o.publicKey, globalThis);
    const challenge = bytesOf(pk.challenge);
    if (!challenge) return null;
    const ext = pk.extensions && typeof pk.extensions === "object" ? pk.extensions : {};
    const ids = list => (Array.isArray(list) ? list : []).filter(c => c && c.type === "public-key").map(c => bytesOf(c.id)).filter(Boolean).slice(0, 256);
    if (kind === "create") {
      const rp = pk.rp || {}, user = pk.user || {}, sel = pk.authenticatorSelection || {};
      if (sel.authenticatorAttachment === "cross-platform") return null;
      const userId = bytesOf(user.id);
      const algs = (Array.isArray(pk.pubKeyCredParams) ? pk.pubKeyCredParams : []).filter(p => p && p.type === "public-key" && Number.isInteger(p.alg)).map(p => p.alg).slice(0, 64);
      if (!userId || !algs.includes(-7)) return null;
      // promises eusafe could not keep are not made in its name: the engine's own function answers those
      const blob = ext.largeBlob && typeof ext.largeBlob === "object" ? ext.largeBlob : null;
      if (blob && blob.support === "required") return null;
      if (ext.enforceCredentialProtectionPolicy === true && typeof ext.credentialProtectionPolicy === "string" && ext.credentialProtectionPolicy !== "userVerificationOptional") return null;
      return { challenge, rpId: text(rp.id), rpName: text(rp.name), userId, userName: text(user.name), displayName: text(user.displayName), algs,
        exclude: ids(pk.excludeCredentials), uv: text(sel.userVerification, 32) || "preferred", credProps: ext.credProps === true,
        prf: !!ext.prf && typeof ext.prf === "object", largeBlob: !!blob };
    }
    if (ext.appid) return null;      // an old security key's registration: the engine's business
    const allowed = Array.isArray(pk.allowCredentials) ? pk.allowCredentials : [];
    return { challenge, rpId: text(pk.rpId), allow: ids(allowed), named: allowed.length, uv: text(pk.userVerification, 32) || "preferred" };
  }

  /** The credential the standard describes, made of what eusafe answered: the standard's prototypes, its own values. */
  credential(win, w, kind, said, a) {
    const buffer = t => Cu.cloneInto(unb64(t).buffer, win);
    const fn = f => Cu.exportFunction(f, win);
    const own = (obj, name, value) => Object.defineProperty(obj, name, { value, writable: false, enumerable: false, configurable: true });
    const plain = v => Cu.cloneInto(v, win);
    const response = w.Object.create(kind === "create" ? w.AuthenticatorAttestationResponse.prototype : w.AuthenticatorAssertionResponse.prototype);
    own(response, "clientDataJSON", buffer(a.clientDataJSON));
    let json;
    const results = {};
    if (kind === "create") {
      if (said.credProps) results.credProps = { rk: true };
      if (said.prf) results.prf = { enabled: false };
      if (said.largeBlob) results.largeBlob = { supported: false };
    }
    if (kind === "create") {
      own(response, "attestationObject", buffer(a.attestationObject));
      own(response, "getTransports", fn(() => plain(["internal"])));
      own(response, "getAuthenticatorData", fn(() => buffer(a.authenticatorData)));
      own(response, "getPublicKey", fn(() => buffer(a.publicKey)));
      own(response, "getPublicKeyAlgorithm", fn(() => -7));
      json = { clientDataJSON: a.clientDataJSON, authenticatorData: a.authenticatorData, transports: ["internal"], publicKey: a.publicKey, publicKeyAlgorithm: -7, attestationObject: a.attestationObject };
    } else {
      own(response, "authenticatorData", buffer(a.authenticatorData));
      own(response, "signature", buffer(a.signature));
      own(response, "userHandle", a.userHandle ? buffer(a.userHandle) : null);
      json = { clientDataJSON: a.clientDataJSON, authenticatorData: a.authenticatorData, signature: a.signature };
      if (a.userHandle) json.userHandle = a.userHandle;
    }
    const cred = w.Object.create(w.PublicKeyCredential.prototype);
    own(cred, "id", a.id);
    own(cred, "rawId", buffer(a.id));
    own(cred, "type", "public-key");
    own(cred, "authenticatorAttachment", "platform");
    own(cred, "response", response);
    own(cred, "getClientExtensionResults", fn(() => plain(results)));
    own(cred, "toJSON", fn(() => plain({ id: a.id, rawId: a.id, type: "public-key", authenticatorAttachment: "platform", clientExtensionResults: results, response: json })));
    return cred;
  }
}
