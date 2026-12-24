/* eubrowser × eusafe — PASSKEYS, the window side (docs/EUSAFE.md §14.10).
 *
 * A page asked for a passkey to be made or used (EulockPasskeyChild put our
 * function in front of the engine's). Here it is decided whether eusafe is to
 * answer, and the person chooses, in the browser's own panel that no page can
 * draw on or click.
 *
 *  - WHERE THE PAGE IS comes from the browser: the frame's own principal and
 *    its top page's. What the page process says about that is never read.
 *  - eusafe is offered only on an https page (or this machine's localhost)
 *    whose certificate the browser itself accepted (not one the person
 *    clicked through a warning for), in the tab that is in front, in a frame
 *    that is its top page's own origin, for a site id the page may use by the
 *    browser's own Public Suffix List. eusafe then checks the origin and the
 *    site id AGAIN with its own list and writes the signed client data itself.
 *  - Anything else, and "Use a security key or another device", goes to the
 *    engine's own function: Firefox's own prompt, unchanged.
 *  - The rows cannot be pressed for the first half second, so a click meant
 *    for the page cannot land on one. Closing the panel is "no".
 *  - A passkey is MADE only after a second yes in eusafe's own window.
 */

import { Agent, Parts } from "resource://eubrowser-eulock/EulockFill.sys.mjs";

const PREF_PASSKEYS = "eubrowser.eulock.passkeys";
const ENGINE = { use: "engine" };
const NO = { error: "NotAllowedError" };
/** How long a list stays up with nobody choosing (ms). */
const LIST_MS = 300000;

/** One open question per window: window → { actor, id, close(answer) }. */
const open = new WeakMap();

function on() { return Parts.isOn() && Services.prefs.getBoolPref(PREF_PASSKEYS, true); }

/**
 * Where a frame is, by the browser's word alone; null when it is not a place eusafe serves.
 * { url, top, host, win, browser }.
 */
export function placeOf(actor) {
  try {
    const bc = actor.browsingContext, wg = actor.manager;
    if (!bc || !wg || bc.currentWindowGlobal !== wg) return null;
    const p = wg.documentPrincipal;
    if (!p || !p.isContentPrincipal) return null;
    const uri = p.URI;
    const local = uri.scheme === "http" && uri.host === "localhost";
    if (uri.scheme !== "https" && !local) return null;
    // every page this frame sits in is the same origin (v1: no passkeys in another site's frame)
    for (let b = bc.parent; b; b = b.parent) {
      const q = b.currentWindowGlobal?.documentPrincipal;
      if (!q || !q.isContentPrincipal || q.originNoSuffix !== p.originNoSuffix) return null;
    }
    const browser = bc.top.embedderElement;
    const win = bc.topChromeWindow;
    if (!win || !win.gBrowser || win.gBrowser.selectedBrowser !== browser) return null;
    // a page shown after "Accept the risk and continue" is not a place for a passkey
    const state = browser.securityUI?.state || 0;
    if (state & Ci.nsIWebProgressListener.STATE_CERT_USER_OVERRIDDEN) return null;
    if (!local && !(state & Ci.nsIWebProgressListener.STATE_IS_SECURE)) return null;
    return { url: p.originNoSuffix + "/", top: p.originNoSuffix + "/", host: uri.host, win, browser };
  } catch (e) { return null; }
}

/** WebAuthn's rule by the browser's own list: the id is the host, or the host's registrable domain or a name under it that the host ends in. */
export function mayUse(host, rpId) {
  if (typeof rpId !== "string" || !/^[a-z0-9]([a-z0-9.-]*[a-z0-9])?$/.test(rpId)) return false;
  if (host === rpId) return true;
  if (!host.endsWith("." + rpId)) return false;
  try {
    const base = Services.eTLD.getBaseDomainFromHost(host);
    return rpId === base || rpId.endsWith("." + base);
  } catch (e) { return false; }
}

const b64ok = (v, max = 1400) => typeof v === "string" && v.length > 0 && v.length <= max && /^[A-Za-z0-9_-]+$/.test(v);
const str = (v, max = 512) => (typeof v === "string" ? v.slice(0, max) : "");

/** What the page side said, taken as untrusted: only the fields known here, each of the kind it must be; null otherwise. */
function clean(kind, said) {
  if (!said || typeof said !== "object" || !b64ok(said.challenge)) return null;
  const ids = v => (Array.isArray(v) ? v.filter(x => b64ok(x)).slice(0, 256) : []);
  const uv = ["required", "preferred", "discouraged"].includes(said.uv) ? said.uv : "preferred";
  if (kind === "create") {
    if (!b64ok(said.userId, 90)) return null;
    const algs = Array.isArray(said.algs) ? said.algs.filter(Number.isInteger).slice(0, 64) : [];
    if (!algs.includes(-7)) return null;
    return { challenge: said.challenge, rpId: str(said.rpId), rpName: str(said.rpName), userId: said.userId, userName: str(said.userName), displayName: str(said.displayName), algs, exclude: ids(said.exclude), uv };
  }
  if (kind === "get") return { challenge: said.challenge, rpId: str(said.rpId), allow: ids(said.allow), named: Number.isInteger(said.named) ? said.named : 0, uv };
  return null;
}

export async function onAsk(actor, data) {
  try {
    if (!on() || !data || typeof data !== "object") return ENGINE;
    const kind = data.kind === "create" ? "create" : data.kind === "get" ? "get" : null;
    const said = clean(kind, data.said);
    const place = placeOf(actor);
    if (!kind || !said || !place) return ENGINE;
    const rpId = said.rpId || place.host;
    // not this page's to use: the engine says so in its own words, and eusafe is never asked
    if (!mayUse(place.host, rpId)) return ENGINE;
    const status = await Agent.ask({ op: "status" });
    if (!status.ok || !status.enabled || !status.paired || !status.passkeys) return ENGINE;
    const where = { url: place.url, top: place.top, rpId };
    const id = str(data.id, 40);
    return kind === "get" ? await signIn(actor, id, place, where, said) : await make(actor, id, place, where, said);
  } catch (e) {
    console.error("eusafe: passkey request failed", e);
    return ENGINE;
  }
}

/**
 * What a page's isUserVerifyingPlatformAuthenticatorAvailable() is made of: this browser's own settings and nothing
 * else (filling on, passkeys on, this browser allowed by eusafe at some time). eusafe itself is NOT asked: asked, any
 * https page could tell, every few seconds, whether eusafe is running on this computer (2026-12-24).
 */
export async function onCan() {
  try {
    return on() && Services.prefs.getBoolPref("eubrowser.eulock.paired", false) && !!Services.prefs.getStringPref("eubrowser.eulock.token", "");
  } catch (e) { return false; }
}

/**
 * eusafe answered "resting": its question for this site was answered no three times, and it is not asking again for
 * a few minutes. Said here, where the person is looking, with the one other way; closed any other way is "no".
 */
async function rested(actor, id, place, where) {
  const choice = await ask(actor, id, place, (doc, choose, armed) => [
    Parts.el(doc, "p", "eulock-title", "eusafe is not asking about a passkey for " + where.rpId + " just now"),
    Parts.el(doc, "p", "eulock-note", "Its question for this site was answered no three times. It asks again in a few minutes."),
    armed(OTHER, "", () => choose(ENGINE)),
  ]);
  return choice === ENGINE ? ENGINE : NO;
}

export function onAbort(actor, data) {
  for (const win of Services.wm.getEnumerator("navigator:browser")) {
    const q = open.get(win);
    if (q && q.actor === actor && (!data || q.id === data.id)) q.close({ error: "AbortError" });
  }
}

/** The page went away: its question goes with it. */
export function onGone(actor) { onAbort(actor, null); }

/**
 * The panel, with [build] filling it; resolves with what the person chose. Closing it any other way is "no".
 * build(doc, choose, note) returns the nodes; rows made by [armed] cannot be pressed for the first [Parts.ARM_MS].
 */
function ask(actor, id, place, build) {
  const win = place.win, doc = win.document;
  open.get(win)?.close(NO);       // a newer question takes the place of an older one, which is answered "no"
  const panel = Parts.panelFor(win);
  const box = panel.firstChild;
  return new Promise(resolve => {
    let done = false, timer = null;
    const finish = answer => {
      if (done) return;
      done = true;
      if (open.get(win) === q) open.delete(win);
      if (timer) win.clearTimeout(timer);
      panel.removeEventListener("popuphidden", hidden);
      win.gBrowser.tabContainer.removeEventListener("TabSelect", away);
      try { panel.hidePopup(); } catch (e) {}
      resolve(answer);
    };
    const q = { actor, id, close: finish };
    const hidden = e => { if (e.target === panel) finish(NO); };
    const away = () => finish(NO);
    const shownAt = Date.now();
    const armed = (title, under, onClick) => {
      const b = Parts.el(doc, "button", "eulock-row");
      b.append(Parts.el(doc, "span", "eulock-name", title), Parts.el(doc, "span", "eulock-user", under || ""));
      b.onclick = e => { if (e.isTrusted && Date.now() - shownAt >= Parts.ARM_MS) onClick(); };
      return b;
    };
    const note = text => { box.replaceChildren(Parts.el(doc, "p", "eulock-note", text)); };
    try { panel.hidePopup(); } catch (e) {}
    Parts.take(win);
    box.replaceChildren(...build(doc, finish, armed, note));
    open.set(win, q);
    panel.addEventListener("popuphidden", hidden);
    win.gBrowser.tabContainer.addEventListener("TabSelect", away);
    timer = win.setTimeout(() => finish(NO), LIST_MS);
    panel.openPopup(doc.getElementById("identity-box") || win.gURLBar?.textbox || doc.documentElement, "bottomleft topleft");
  });
}

const OTHER = "Use a security key or another device";

async function signIn(actor, id, place, where, said) {
  const list = await Agent.ask(Object.assign({ op: "passkeys", allow: said.allow }, where));
  if (!list.ok) return ENGINE;
  const items = Array.isArray(list.items) ? list.items.filter(i => i && b64ok(i.id)).slice(0, 25) : [];
  // eusafe is open and has none for this site: nothing of ours is shown at all
  if (!list.locked && !items.length) return ENGINE;
  for (;;) {
    const choice = await ask(actor, id, place, (doc, choose, armed) => {
      const nodes = [Parts.el(doc, "p", "eulock-title", "Sign in to " + where.rpId + " with a passkey")];
      if (list.locked) {
        nodes.push(Parts.el(doc, "p", "eulock-note", "eusafe is locked."));
        nodes.push(armed("Unlock eusafe", "then choose here", () => choose({ unlock: true })));
      }
      for (const i of items) nodes.push(armed(str(i.user) || str(i.name) || str(i.title) || where.rpId, [str(i.title), "passkey in eusafe"].filter(Boolean).join(" · "), () => choose({ item: i })));
      nodes.push(armed(OTHER, "", () => choose(ENGINE)));
      return nodes;
    });
    if (choice.unlock) {
      await Agent.ask({ op: "show" });
      const again = await waitUnlocked(place.win, where, said);
      if (!again) return NO;
      if (!again.items.length) return ENGINE;
      list.locked = false; items.splice(0, items.length, ...again.items);
      continue;
    }
    if (!choice.item) return choice;
    if (!placeOf(actor)) return NO;       // the page moved on while the list was up
    const r = await Agent.ask(Object.assign({ op: "passkeyGet", id: choice.item.id, challenge: said.challenge, uv: said.uv, allow: said.allow }, where), 150000);
    if (r.ok && r.locked) { list.locked = true; continue; }
    if (!r.ok && r.error === "resting") return await rested(actor, id, place, where);
    if (!r.ok || !b64ok(r.signature, 400) || !b64ok(r.authenticatorData, 400) || !b64ok(r.clientDataJSON, 4000) || r.id !== choice.item.id) return NO;
    return { ok: true, id: r.id, clientDataJSON: r.clientDataJSON, authenticatorData: r.authenticatorData, signature: r.signature, userHandle: b64ok(r.userHandle, 90) ? r.userHandle : "" };
  }
}

/** After "Unlock eusafe": asks until it is open (two minutes), the list then; null when it stayed locked. */
async function waitUnlocked(win, where, said) {
  const until = Date.now() + 120000;
  while (Date.now() < until) {
    await new Promise(r => win.setTimeout(r, 700));
    const list = await Agent.ask(Object.assign({ op: "passkeys", allow: said.allow || [] }, where));
    if (!list.ok) return null;
    if (!list.locked) return { items: Array.isArray(list.items) ? list.items.filter(i => i && b64ok(i.id)).slice(0, 25) : [] };
  }
  return null;
}

async function make(actor, id, place, where, said) {
  for (;;) {
    const choice = await ask(actor, id, place, (doc, choose, armed) => [
      Parts.el(doc, "p", "eulock-title", "A passkey for " + where.rpId),
      Parts.el(doc, "p", "eulock-note", "This site offers to sign you in with a passkey instead of a password."),
      armed("Keep it in eusafe", said.userName || said.displayName ? "for " + (said.userName || said.displayName) + " · eusafe asks you once more" : "eusafe asks you once more", () => choose({ eusafe: true })),
      armed(OTHER, "", () => choose(ENGINE)),
    ]);
    if (!choice.eusafe) return choice;
    if (!placeOf(actor)) return NO;
    const r = await Agent.ask(Object.assign({ op: "passkeyCreate", challenge: said.challenge, rpName: said.rpName, userId: said.userId, userName: said.userName,
      displayName: said.displayName, algs: said.algs, exclude: said.exclude, uv: said.uv }, where), 150000);
    if (r.ok && r.locked) {
      // eusafe came forward to be unlocked; when it is, the choice is offered again
      if (!(await waitUnlocked(place.win, where, {}))) return NO;
      continue;
    }
    if (!r.ok && r.error === "resting") return await rested(actor, id, place, where);
    if (!r.ok) return { error: r.error === "already-there" ? "InvalidStateError" : "NotAllowedError" };
    if (!b64ok(r.id) || !b64ok(r.attestationObject, 4000) || !b64ok(r.authenticatorData, 4000) || !b64ok(r.clientDataJSON, 4000) || !b64ok(r.publicKey, 400)) return NO;
    return { ok: true, id: r.id, clientDataJSON: r.clientDataJSON, attestationObject: r.attestationObject, authenticatorData: r.authenticatorData, publicKey: r.publicKey };
  }
}
