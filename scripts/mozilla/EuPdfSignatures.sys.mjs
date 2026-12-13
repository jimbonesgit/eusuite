/* THE SIGNATURES KEPT IN THE PDF READER, ONE SET FOR eubrowser AND eumail (Jim, 2026-12-08: "the pdf reader it uses is
   identical to eubrowser but they arent shared, like my signature in browser but not mail").

   Both programs carry Mozilla's PDF reader, and each keeps the signatures a person saved in it in its own profile
   (the reader's database "pdfjs", store "signatures": {uuid, description, signatureData, timestamp}). This module, the
   same file in both layers (laid by each install.sh from scripts/mozilla/), keeps the two sets the same through one
   file of the person's own, readable by them only:

       $XDG_DATA_HOME/eu/pdf-signatures.json     { v: 1, signatures: { <uuid>: {...} }, gone: { <uuid>: <when> } }

   A signature saved in either reader is in the other's the next time that one looks (at its start, when its own set
   changes, and every 20 s while it runs, only if the file changed). One removed in either is removed in both: the
   program that had it and no longer has it writes it under `gone`. Nothing leaves the computer; nothing is read but
   that file and the reader's own store. Pref `eu.pdf.shareSignatures` false: this program keeps its own set, as before.
   The reader's own code is not touched: its store is opened the way the reader opens it. */

import { IndexedDB } from "resource://gre/modules/IndexedDB.sys.mjs";
import { setTimeout, setInterval } from "resource://gre/modules/Timer.sys.mjs";

const DB = "pdfjs", VERSION = 1, STORE = "signatures";
const TOPIC = "pdfjs:storedSignaturesChanged";
const PREF = "eu.pdf.shareSignatures", HAD = "eu.pdf.signaturesHad";
const MAX_BYTES = 8 * 1024 * 1024;   // a handful of drawings; a file larger than this is not ours

let started = false, running = null, again = false, telling = false, seen = "";

function report(what, e) { console.error("eu pdf signatures: " + what, e); }

export function sharedPath() {
  const base = Services.env.get("XDG_DATA_HOME") || PathUtils.join(Services.env.get("HOME"), ".local", "share");
  return PathUtils.join(base, "eu", "pdf-signatures.json");
}

function valid(s) {
  return !!s && typeof s.uuid == "string" && /^[0-9a-f-]{8,64}$/i.test(s.uuid) && typeof s.description == "string" && s.description.length <= 2000
    && typeof s.signatureData == "string" && s.signatureData.length <= 2 * 1024 * 1024 && Number.isFinite(s.timestamp);
}

async function readShared(path) {
  const empty = { v: 1, signatures: {}, gone: {} };
  try {
    const st = await IOUtils.stat(path);
    if (st.type != "regular" || st.size > MAX_BYTES) return empty;
    const o = await IOUtils.readJSON(path);
    if (!o || typeof o != "object") return empty;
    const out = { v: 1, signatures: {}, gone: {} };
    for (const [k, s] of Object.entries(o.signatures || {})) if (valid(s) && s.uuid === k) out.signatures[k] = { uuid: s.uuid, description: s.description, signatureData: s.signatureData, timestamp: s.timestamp };
    for (const [k, t] of Object.entries(o.gone || {})) if (/^[0-9a-f-]{8,64}$/i.test(k) && Number.isFinite(t)) out.gone[k] = t;
    return out;
  } catch (e) { return empty; }   // not there yet, or not readable: an empty set, written fresh below
}

async function stamp(path) { try { const s = await IOUtils.stat(path); return s.lastModified + ":" + s.size; } catch (e) { return ""; } }

/** One pass: the reader's own store and the shared file made the same. Returns what it did, for the tests. */
async function pass() {
  const path = sharedPath();
  const shared = await readShared(path);
  const before = JSON.stringify(shared);
  let had = [];
  try { had = JSON.parse(Services.prefs.getStringPref(HAD, "[]")); if (!Array.isArray(had)) had = []; } catch (e) { had = []; }
  const db = await IndexedDB.open(DB, VERSION, d => { d.createObjectStore(STORE, { keyPath: "uuid" }); });
  let changedHere = false;
  const now = [];
  try {
    const store = db.objectStore(STORE, "readwrite");
    const own = (await store.getAll()).filter(valid);
    const mine = new Set(own.map(s => s.uuid));
    // removed here since the last pass: gone for both
    for (const u of had) if (typeof u == "string" && !mine.has(u) && shared.signatures[u]) { delete shared.signatures[u]; shared.gone[u] = Date.now(); }
    for (const s of own) {
      if (shared.gone[s.uuid]) { await store.delete(s.uuid); changedHere = true; continue; }   // removed in the other program
      shared.signatures[s.uuid] = { uuid: s.uuid, description: s.description, signatureData: s.signatureData, timestamp: s.timestamp };
      now.push(s.uuid);
    }
    for (const [u, s] of Object.entries(shared.signatures)) if (!mine.has(u)) { await store.put(s); now.push(u); changedHere = true; }   // saved in the other program
  } finally { await db.close(); }
  Services.prefs.setStringPref(HAD, JSON.stringify(now));
  const after = JSON.stringify(shared);
  if (after !== before || !(await IOUtils.exists(path))) {
    await IOUtils.makeDirectory(PathUtils.parent(path), { ignoreExisting: true, permissions: 0o700 });
    await IOUtils.writeUTF8(path, after, { tmpPath: path + ".tmp" });
    try { await IOUtils.setPermissions(path, 0o600); } catch (e) { /* the folder is the person's own already */ }
  }
  seen = await stamp(path);
  if (changedHere) {
    // the readers open in this program draw their list again (the reader's own word for it)
    telling = true;
    try { Services.obs.notifyObservers(null, TOPIC); } finally { telling = false; }
  }
  return { changedHere, wrote: after !== before, count: now.length };
}

/** A pass now (one at a time; a second ask while one runs is one more pass after it). */
export function sync() {
  if (!Services.prefs.getBoolPref(PREF, true)) return Promise.resolve(null);
  if (running) { again = true; return running; }
  running = pass().catch(e => { report("pass", e); return null; }).finally(() => {
    running = null;
    if (again) { again = false; sync(); }
  });
  return running;
}

/** Called once by each program's layer at its start. */
export function init() {
  if (started) return;
  started = true;
  Services.obs.addObserver({ observe() { if (!telling) setTimeout(sync, 300); } }, TOPIC);
  setTimeout(sync, 4000);
  setInterval(async () => {
    try { if (Services.prefs.getBoolPref(PREF, true) && !running && (await stamp(sharedPath())) !== seen) sync(); } catch (e) { report("look", e); }
  }, 20000);
}
