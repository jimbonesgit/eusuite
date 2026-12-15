/* eubrowser × eusafe — carrying eusafe's known-breach question (docs/EUSAFE.md §14.9; Jim, 2026-12-14).
 *
 * eusafe has no internet and never will. To learn whether a password is in the published lists of passwords found
 * in breaches it needs ONE kind of request made for it: the Pwned Passwords range query, which is asked with the
 * first five characters of a SHA-1 hash and answered with every known hash that begins so. This file makes that
 * request, and only that request, for an eusafe that this browser is paired with and that has the check switched
 * on (it is off in eusafe until the person turns it on there).
 *
 * The direction stays what it always was: THE BROWSER ASKS, eusafe answers. Here it asks eusafe "is there anything
 * to fetch?" (breachWork) and is handed five-character beginnings; it fetches each and hands back what the service
 * said (breachAnswer). eusafe never connects to this browser and never names an address.
 *
 * WHAT THIS FILE MAY FETCH, checked here and not left to eusafe's word:
 *
 *     https://api.pwnedpasswords.com/range/<exactly five of 0-9 A-F>
 *
 * and nothing else. The host is a constant of this file; what eusafe (or whatever sits on its socket) sends is
 * used only if it is five capital hex characters, and is put after that constant. So eusafe's door cannot be used
 * to make this browser fetch anything else. No redirect is followed (any redirect is an error). The request
 * carries no cookie and no login (credentials omitted), no referrer, is not written to the browser's cache, and
 * has one header of ours: "Add-Padding: true", which asks the service to pad its answer so that its size says
 * nothing. Otherwise it is a request like any other from this browser: its User-Agent and its network settings
 * (a proxy the person set) are the browser's own, and nothing names eusafe or the person.
 *
 * What this browser learns by carrying it: the beginnings and the answers. Not a password, not a whole hash, not
 * which entry a beginning belongs to, not whether anything was found (eusafe's reply is only "taken"). Nothing of
 * it is kept here: no pref, no file, no history, no cache.
 *
 * Bounds: an answer of more than 256 KB is dropped unread, a request has 20 seconds, one at a time, a short pause
 * between two. What goes wrong is said to eusafe in words, which shows them to the person.
 *
 * Off with "No known-breach check for eusafe" (eubrowser.eulock.breach false): eusafe is then never asked for work.
 */

import { setTimeout, clearTimeout } from "resource://gre/modules/Timer.sys.mjs";

/** The one host. A constant: there is no setting for it. */
export const HOST = "api.pwnedpasswords.com";
const REAL = "https://" + HOST;
const PREF = "eubrowser.eulock.breach";

export const MAX_BODY = 256 * 1024;
export const FETCH_MS = 20000;
const FIRST_MS = 3000;
const IDLE_MS = 60000;          // eusafe not there, the check off, this browser not allowed
const OLD_MS = 10 * 60000;      // an eusafe from before the check
const WAIT_MS = 40000;          // eusafe holds "breachWork" up to 25 s for work to come
const BATCH = 32;

let origin = REAL;

/**
 * FOR TESTS ONLY: the stand-in range server of a test, which must be on this computer itself: http://127.0.0.1 and
 * a port, nothing else (not a name, not another address, not https elsewhere). Anything else throws and changes
 * nothing. There is no pref, no environment variable and no request of eusafe's that reaches this: only code laid
 * beside the engine can call it, and all it can ever name is this machine. null puts the real service back.
 */
export function testOrigin(o) {
  if (o === null) { origin = REAL; return; }
  if (typeof o !== "string" || !/^http:\/\/127\.0\.0\.1:[1-9][0-9]{1,4}$/.test(o)) throw new Error("not a stand-in on this computer");
  origin = o;
}

export function isPrefix(p) { return typeof p === "string" && /^[0-9A-F]{5}$/.test(p); }

/** The address for [prefix], or null for anything that is not five capital hex characters. Built here, then checked as a browser reads it. */
export function urlFor(prefix) {
  if (!isPrefix(prefix)) return null;
  let u;
  try { u = new URL(origin + "/range/" + prefix); } catch (e) { return null; }
  if (u.origin !== origin || u.pathname !== "/range/" + prefix || u.search || u.hash || u.username || u.password) return null;
  return u.href;
}

const sleep = ms => new Promise(r => setTimeout(r, ms));

/**
 * One range answer. { ok: true, body } or { ok: false, error: words }. Never throws.
 * [waitMs]: only tests give another time.
 */
export async function fetchRange(prefix, waitMs = FETCH_MS) {
  const url = urlFor(prefix);
  if (!url) return { ok: false, error: "not a five-character beginning: nothing was fetched" };
  const stop = new AbortController();
  const timer = setTimeout(() => stop.abort(), waitMs);
  try {
    const r = await fetch(url, {
      method: "GET",
      headers: { "Add-Padding": "true" },
      credentials: "omit",
      cache: "no-store",
      redirect: "error",
      referrerPolicy: "no-referrer",
      signal: stop.signal,
    });
    if (r.redirected || r.url !== url) return { ok: false, error: "the service sent the request elsewhere" };
    if (r.status !== 200) return { ok: false, error: "the service answered " + r.status };
    const said = Number(r.headers.get("content-length") || 0);
    if (said > MAX_BODY) { stop.abort(); return { ok: false, error: "the answer was larger than any real one" }; }
    // Read piece by piece, so that an answer without end is dropped at the bound and not taken into memory.
    const reader = r.body.getReader();
    const parts = [];
    let size = 0;
    for (;;) {
      const { done, value } = await reader.read();
      if (done) break;
      size += value.byteLength;
      if (size > MAX_BODY) { stop.abort(); return { ok: false, error: "the answer was larger than any real one" }; }
      parts.push(value);
    }
    const all = new Uint8Array(size);
    let at = 0;
    for (const p of parts) { all.set(p, at); at += p.byteLength; }
    let body;
    try { body = new TextDecoder("utf-8", { fatal: true }).decode(all); } catch (e) { return { ok: false, error: "the answer was not text" }; }
    return { ok: true, body };
  } catch (e) {
    if (stop.signal.aborted) return { ok: false, error: "the service did not answer in " + Math.round(waitMs / 1000) + " seconds" };
    return { ok: false, error: "the service could not be reached" };
  } finally {
    clearTimeout(timer);
  }
}

/** One asking of eusafe and the fetching of what it handed out. Returns how long to wait before asking again (ms). */
export async function once(ask) {
  const w = await ask({ op: "breachWork", wait: true }, WAIT_MS);
  if (!w || !w.ok) return w && w.error === "unknown" ? OLD_MS : IDLE_MS;
  if (typeof w.job !== "string" || !Array.isArray(w.prefixes)) return 500;         // nothing to do just now
  for (const p of w.prefixes.slice(0, BATCH)) {
    // (what is no beginning is not fetched and not answered: eusafe never sends one, so this is not eusafe)
    if (!isPrefix(p)) continue;
    const r = await fetchRange(p);
    const a = await ask(r.ok ? { op: "breachAnswer", job: w.job, prefix: p, body: r.body } : { op: "breachAnswer", job: w.job, prefix: p, error: r.error }, 10000);
    // "not-a-range" (eusafe refused what the service said) and "not-asked" (it had given that one up) end only that one;
    // "no-such-job": the run ended or eusafe locked, so ask afresh; anything else: eusafe went, or switched it off.
    if (!a || (!a.ok && a.error !== "not-a-range" && a.error !== "not-asked")) return a && a.error === "no-such-job" ? 500 : IDLE_MS;
    await sleep(150 + Math.floor(Math.random() * 250));
  }
  return 0;
}

let started = false;

/**
 * Called once by EulockFill.init. [ask] is its Agent.ask (the token added there); [ready] says whether the filling
 * is on and this browser is one eusafe allowed. Until both, eusafe is never asked for work.
 */
export function start(ask, ready) {
  if (started) return;
  started = true;
  (async () => {
    await sleep(FIRST_MS);        // (eusafe's first answer to "status" says whether this browser is allowed: after it)
    for (;;) {
      let wait = IDLE_MS;
      try {
        if (ready() && Services.prefs.getBoolPref(PREF, true)) wait = await once(ask);
      } catch (e) { console.error("eubrowser: eusafe's known-breach check", e); }
      if (wait > 0) await sleep(wait);
    }
  })();
}
