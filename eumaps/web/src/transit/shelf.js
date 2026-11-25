// City timetables on this device, ONE CITY AT A TIME, ON DEMAND (Jim, 2026-11-19: "timetables per
// city yes, paris is test case not to be downloaded weekly by everyone").
//
// THE CITY YOU ARE IN (Jim, 2026-11-20: "download local city for everyone and unless saved remove
// after like a bit outside the city without returning"): while eumaps is open and knows where the
// person is (location is still only ever started by their tap), the city whose box holds that
// position is downloaded by itself — one city at a time, on any network, its size said in a quiet
// line. It is not "kept": once the person has been outside it for `awayDays` days without coming
// back, it is removed. A tap on "Keep on this device" saves it (and every city got by hand from the
// picker is kept). While the person is IN a city, its timetable also refreshes itself in its last
// week — that city only. The catalogue is read for this at most once a day, and only when the
// position is known (`here`).
//
// Nothing is bundled with the app and nothing is fetched for everyone. A person opens Settings ›
// Transit › "Timetables for a city": only THEN is the small catalogue read (bake/bake_transit.py
// writes it; it is published by hand beside the web app's static files, docs/HOSTING.md ›
// Timetables). Each row offers "Get Leipzig timetable · 0.6 MB"; a tap downloads that one file,
// checks its size and SHA-256 against the catalogue, and only once it is whole and right does it
// replace the copy already here (the old one stays usable until then, and stays if anything fails).
// The city is then kept on this device, works with no connection, and can be removed.
//
// Timetables run out (a GTFS feed covers weeks to a year). A city the person is NOT in does not refresh by itself: the city's
// row says "Ends 12 Dec — Refresh" in its last week and "Ended 12 Dec — Refresh" after, and a tap
// looks at the catalogue again. Per city, a person may switch "Keep up to date" on (OFF by
// default); then, at most once a day when the app starts, the catalogue is read and a newer file
// of THAT city fetched in the same checked way.
//
// Where the bytes live: Cache Storage ('eumaps-timetables'), which the transit worker can read
// too — so the worker loads a city straight from the device, not through the page. Without Cache
// Storage (a page that is not a secure context) a memory shelf stands in for the session.
// No DOM in here.

import { fullDate } from '../plain.js';

export const TIMETABLES = {
  /**
   * The catalogue of downloadable city timetables. Published beside the web app's static files
   * (docs/HOSTING.md › Timetables); Settings › Transit › "Timetables address" replaces it on a
   * device. NOT YET PUBLISHED (2026-11-19): until Jim puts the shelf folder there, the picker
   * says it could not read the list.
   */
  catalogue: 'https://jimbonesgit.github.io/eumaps-layer/transit/catalogue.json',
  /** The row says "Ends 12 Dec — Refresh" from this many days before the window's last day. */
  endingDays: 7,
  /** "Keep up to date" (per city, off by default): the catalogue is read at most this often, at start. */
  keepUpEveryMs: 24 * 3600e3,
  /** A city downloaded because the person was in it (not kept) is removed after this many days away. */
  awayDays: 14,
  /** The city-you-are-in look reads the catalogue at most this often (and only with a known position). */
  hereCatalogueEveryMs: 24 * 3600e3,
  /** "Last here" is written at most this often while the person stays in a city. */
  seenEveryMs: 3600e3,
  catalogueTimeoutMs: 15000,
  fileTimeoutMs: 180000,
  format: 1,
};

const CACHE = 'eumaps-timetables';
const RECORD = 'shelf.json';

/** Cache Storage, shared by the page and the transit worker (same origin). */
export class CacheShelfStore {
  constructor(name = CACHE) { this.name = name; this.shared = true; }
  url(name) { return new URL(`/__eumaps-timetables__/${name}`, globalThis.location?.origin || 'http://localhost').href; }
  open() { return caches.open(this.name); }
  async getJson(name) { const r = await (await this.open()).match(this.url(name)); return r ? r.json() : null; }
  async putJson(name, v) { await (await this.open()).put(this.url(name), new Response(JSON.stringify(v), { headers: { 'Content-Type': 'application/json' } })); }
  async getBytes(name) { const r = await (await this.open()).match(this.url(name)); return r ? r.arrayBuffer() : null; }
  async putBytes(name, buf) { await (await this.open()).put(this.url(name), new Response(buf, { headers: { 'Content-Type': 'application/octet-stream', 'Content-Length': String(buf.byteLength) } })); }
  async delete(name) { await (await this.open()).delete(this.url(name)); }
  async names() { const prefix = this.url(''); return (await (await this.open()).keys()).map((r) => r.url).filter((u) => u.startsWith(prefix)).map((u) => u.slice(prefix.length)); }
}

/** For this session only: where Cache Storage is missing, and in tests. Not readable from a worker. */
export class MemoryShelfStore {
  constructor() { this.m = new Map(); this.shared = false; }
  async getJson(name) { return this.m.has(name) ? JSON.parse(this.m.get(name)) : null; }
  async putJson(name, v) { this.m.set(name, JSON.stringify(v)); }
  async getBytes(name) { const b = this.m.get(name); return b ? b.slice(0) : null; }
  async putBytes(name, buf) { this.m.set(name, buf.slice(0)); }
  async delete(name) { this.m.delete(name); }
  async names() { return [...this.m.keys()]; }
}

export function defaultStore() {
  return typeof caches !== 'undefined' && globalThis.isSecureContext !== false ? new CacheShelfStore() : new MemoryShelfStore();
}

/** A kept city's bytes (gzip-wrapped), for the engine — in the page or in the worker. */
export async function readStored(city, store = defaultStore()) {
  const b = await store.getBytes(city.key);
  if (!b) throw new Error(`the ${city.name || city.id} timetable is not on this device`);
  return b;
}

/** SHA-256 of bytes as hex, or null where the platform cannot compute it. */
export async function sha256Hex(buf) {
  const subtle = globalThis.crypto?.subtle;
  if (!subtle) return null;
  const h = new Uint8Array(await subtle.digest('SHA-256', buf));
  return [...h].map((b) => b.toString(16).padStart(2, '0')).join('');
}

// ── words and dates ────────────────────────────────────────────────────────
const ymdDate = (ymd) => new Date(Date.UTC(+ymd.slice(0, 4), +ymd.slice(4, 6) - 1, +ymd.slice(6, 8)));
const plusDays = (ymd, n) => { const d = ymdDate(ymd); d.setUTCDate(d.getUTCDate() + n); return d.toISOString().slice(0, 10).replace(/-/g, ''); };

/** The window's last day, YYYYMMDD (the catalogue's `end`; else start + days − 1). */
export function endOf(city) { return city.end || plusDays(city.start, city.days - 1); }

/** "12 Dec"; a date in another year in full, "2027/01/05" (the family's full date). */
export function dayWords(ymd, now = Date.now()) {
  const d = ymdDate(ymd);
  if (d.getUTCFullYear() !== new Date(now).getUTCFullYear()) return fullDate(d.getUTCFullYear(), d.getUTCMonth() + 1, d.getUTCDate());
  return d.toLocaleDateString('en-GB', { day: 'numeric', month: 'short', timeZone: 'UTC' });
}

/** "0.6 MB", "850 KB". */
export function sizeWords(bytes) {
  if (!(bytes > 0)) return '';
  return bytes >= 1e6 ? `${(bytes / 1e6).toFixed(bytes >= 1e7 ? 0 : 1)} MB` : `${Math.max(1, Math.round(bytes / 1e3))} KB`;
}

/** Today on the city's clocks, YYYYMMDD. */
export function todayIn(tz, now = Date.now()) {
  try { return new Intl.DateTimeFormat('en-CA', { timeZone: tz || 'UTC', year: 'numeric', month: '2-digit', day: '2-digit' }).format(new Date(now)).replace(/-/g, ''); }
  catch { return new Date(now).toISOString().slice(0, 10).replace(/-/g, ''); }
}

/**
 * Where a city's window stands today → { state: 'ok' | 'ending' | 'ended' | 'early', end, daysLeft }.
 * 'ending' = in its last `endingDays` days; 'ended' = the last day is past; 'early' = not begun.
 */
export function cityState(city, now = Date.now(), cfg = TIMETABLES) {
  const end = endOf(city), today = todayIn(city.tz, now);
  const daysLeft = Math.round((ymdDate(end) - ymdDate(today)) / 864e5);
  const state = today > end ? 'ended' : today < city.start ? 'early' : daysLeft < cfg.endingDays ? 'ending' : 'ok';
  return { state, end, daysLeft };
}

/** The catalogue's entry for a kept city when it is a different, not older, bake — else null. */
export function newerIn(catalogue, city) {
  const c = (catalogue?.cities || []).find((x) => x.id === city.id);
  if (!c || c.version === city.version) return null;
  return endOf(c) >= endOf(city) ? c : null;
}

/** A catalogue as read → its usable cities (each with an absolute `url`), or throws why not. */
export function parseCatalogue(json, url, cfg = TIMETABLES) {
  if (!json || json.format !== cfg.format || !Array.isArray(json.cities)) throw new Error('not a timetable list eumaps can read');
  const ok = (c) => c && typeof c.id === 'string' && /^[a-z0-9_-]+$/i.test(c.id) && c.name && /^\d{8}$/.test(c.start || '') && c.days > 0 && Array.isArray(c.bbox) && c.bbox.length === 4 &&
    typeof c.file === 'string' && c.bytes > 0 && /^[0-9a-f]{64}$/.test(c.sha256 || '') && c.version;
  // A city's live feeds (bake_transit.py --rt-*) may be written relative to the catalogue, like its file.
  const abs = (u) => { try { return new URL(u, url).href; } catch { return ''; } };
  // Each kind is one address or a list of them (bake_transit.py writes a list only when there are several).
  const absAll = (v) => (Array.isArray(v) ? v.filter((u) => typeof u === 'string').map(abs) : abs(v));
  const rt = (r) => (r && typeof r === 'object' ? { ...r, ...(r.tripUpdates ? { tripUpdates: absAll(r.tripUpdates) } : {}), ...(r.alerts ? { alerts: absAll(r.alerts) } : {}) } : undefined);
  return json.cities.filter(ok).map((c) => ({ ...c, end: endOf(c), url: new URL(c.file, url).href, ...(c.realtime ? { realtime: rt(c.realtime) } : {}) }));
}

// ── the shelf ──────────────────────────────────────────────────────────────
const KEEP = ['id', 'name', 'tz', 'start', 'days', 'end', 'bbox', 'baked', 'version', 'file', 'bytes', 'rawBytes', 'sha256', 'sources', 'counts', 'realtime'];
const DAY_MS = 864e5;

/** Is a point inside a city's box ([w, s, e, n])? */
export function inBox(city, lat, lon) {
  const b = city?.bbox;
  return !!b && lon >= b[0] && lon <= b[2] && lat >= b[1] && lat <= b[3];
}
/** Of the cities whose box holds the point, the one with the smallest box (the most particular), else null. */
export function cityAtPoint(cities, lat, lon) {
  let best = null, area = Infinity;
  for (const c of cities || []) {
    if (!inBox(c, lat, lon)) continue;
    const a = (c.bbox[2] - c.bbox[0]) * (c.bbox[3] - c.bbox[1]);
    if (a < area) { area = a; best = c; }
  }
  return best;
}
/** A kept-on-device city is the person's to keep (kept by a tap, or got by hand — older records too). */
export const isKept = (c) => c.kept !== false;
/** When a city not kept goes: its last day seen + awayDays (ms), or null for a kept one. */
export function goesAt(c, cfg = TIMETABLES) {
  if (isKept(c)) return null;
  const seen = c.seen || (c.got ? Date.parse(c.got) : 0);
  return seen + cfg.awayDays * DAY_MS;
}

export class Shelf {
  constructor({ store = defaultStore(), fetchImpl = globalThis.fetch, catalogueUrl = () => TIMETABLES.catalogue, now = () => Date.now(), cfg = TIMETABLES } = {}) {
    this.store = store;
    this.fetch = (...a) => fetchImpl.call(globalThis, ...a);
    this.catalogueUrl = catalogueUrl;
    this.now = now; this.cfg = cfg;
    this.busy = new Map();       // city id → Promise of a download
    this.chain = Promise.resolve();
  }

  async record() { return (await this.store.getJson(RECORD)) || { format: 1, cities: [], checked: 0 }; }

  /** Changes to the record one at a time (two downloads finishing together must not lose one). */
  edit(fn) {
    const p = this.chain.then(async () => { const r = await this.record(); const out = await fn(r); await this.store.putJson(RECORD, r); return out; });
    this.chain = p.catch(() => {});
    return p;
  }

  /** The cities kept on this device: catalogue entries + { key (where the bytes are), got (date), keepUp }. */
  async list() { return (await this.record()).cities; }

  /** Read the catalogue — only on a person's tap (opening the picker, Refresh) or for "Keep up to date". */
  async catalogue() {
    let url = String(this.catalogueUrl() || '').trim();
    if (!url) return { ok: false, url, why: 'No timetables address is set.' };
    try { url = new URL(url, globalThis.location?.href).href; } catch { return { ok: false, url, why: 'its address is not a web address' }; }
    let res;
    try { res = await this.timed(url, this.cfg.catalogueTimeoutMs, { cache: 'no-cache', headers: { Accept: 'application/json' } }); }
    catch (e) { return { ok: false, url, why: e?.name === 'AbortError' ? 'it did not answer in time' : 'it could not be reached' }; }
    if (!res.ok) return { ok: false, url, why: `it answered ${res.status}` };
    try { return { ok: true, url, cities: parseCatalogue(await res.json(), url, this.cfg) }; }
    catch (e) { return { ok: false, url, why: e.message || 'its list could not be read' }; }
  }

  async timed(url, ms, init = {}) {
    const ctrl = typeof AbortController !== 'undefined' ? new AbortController() : null;
    const t = ctrl ? setTimeout(() => ctrl.abort(), ms) : null;
    try { return await this.fetch(url, { ...init, ...(ctrl ? { signal: ctrl.signal } : {}) }); }
    finally { if (t) clearTimeout(t); }
  }

  /**
   * Download one city (a catalogue entry) → { ok: true, city, replaced } | { ok: false, why }.
   * The file must be exactly `bytes` long with the catalogue's SHA-256; only then is it stored,
   * the record pointed at it, and the old copy (if any) deleted. Any failure leaves things as they were.
   */
  get(entry, { onProgress = () => {}, here = false } = {}) {
    if (this.busy.has(entry.id)) return this.busy.get(entry.id);
    const p = this.download(entry, onProgress, here).finally(() => this.busy.delete(entry.id));
    this.busy.set(entry.id, p);
    return p;
  }

  /** here = downloaded because the person is in the city (not kept; goes after awayDays away); else got by hand (kept). */
  async download(entry, onProgress, here = false) {
    let res;
    try { res = await this.timed(entry.url, this.cfg.fileTimeoutMs); }
    catch (e) { return { ok: false, why: e?.name === 'AbortError' ? 'The download took too long; nothing was changed.' : 'The timetable could not be downloaded (no connection?); nothing was changed.' }; }
    if (!res.ok) return { ok: false, why: `The timetable could not be downloaded (the host answered ${res.status}); nothing was changed.` };
    let buf;
    try { buf = await readAll(res, entry.bytes, onProgress); }
    catch { return { ok: false, why: 'The download broke off; nothing was changed.' }; }
    if (buf.byteLength !== entry.bytes) return { ok: false, why: `The file came ${buf.byteLength} bytes long, not ${entry.bytes}: not kept; nothing was changed.` };
    const sha = await sha256Hex(buf);
    if (sha == null) return { ok: false, why: 'This browser cannot check the file, so it was not kept.' };
    if (sha !== entry.sha256) return { ok: false, why: 'The file did not match the list’s checksum: not kept; nothing was changed.' };
    const key = `${entry.id}-${entry.version}.bin`;
    await this.store.putBytes(key, buf);
    const city = { ...Object.fromEntries(KEEP.filter((k) => entry[k] !== undefined).map((k) => [k, entry[k]])), key, got: new Date(this.now()).toISOString().slice(0, 10) };
    const old = await this.edit((r) => {
      const prev = r.cities.find((c) => c.id === entry.id);
      city.keepUp = !!prev?.keepUp;
      // a refresh keeps what the person chose; a new city is kept when got by hand, not when got for being here
      city.kept = prev ? isKept(prev) : !here;
      city.seen = here ? this.now() : prev?.seen || 0;
      if (!here && r.declined) delete r.declined[entry.id];
      r.cities = [...r.cities.filter((c) => c.id !== entry.id), city];
      return prev;
    });
    if (old?.key && old.key !== key) await this.store.delete(old.key).catch(() => {});
    return { ok: true, city, replaced: !!old };
  }

  /**
   * Take a city off this device. byHand: the person removed it — the city-you-are-in look does not
   * fetch it again by itself for `awayDays` days (they can always Get it from the picker).
   */
  async remove(id, { byHand = false } = {}) {
    const old = await this.edit((r) => {
      const c = r.cities.find((x) => x.id === id);
      r.cities = r.cities.filter((x) => x.id !== id);
      if (byHand) r.declined = { ...(r.declined || {}), [id]: this.now() };
      return c;
    });
    if (old?.key) await this.store.delete(old.key).catch(() => {});
    return !!old;
  }

  /** "Keep on this device" for one city: kept stays until removed; not kept goes after awayDays away. */
  setKept(id, on) { return this.edit((r) => { const c = r.cities.find((x) => x.id === id); if (c) { c.kept = !!on; if (!on && !c.seen) c.seen = this.now(); } return !!c; }); }

  /** "Keep up to date" for one city (off by default). */
  setKeepUp(id, on) { return this.edit((r) => { const c = r.cities.find((x) => x.id === id); if (c) c.keepUp = !!on; return !!c; }); }

  /** Stored files no city points at (a download cut off between storing and recording) are deleted. */
  async sweep() {
    const keys = new Set((await this.list()).map((c) => c.key));
    for (const n of await this.store.names()) if (n !== RECORD && !keys.has(n)) await this.store.delete(n).catch(() => {});
  }

  /**
   * At start: ONLY for the cities whose person switched "Keep up to date" on, and at most once a
   * day — read the catalogue, fetch a newer file of those cities. → [cities refreshed].
   */
  async keepUpToDate() {
    const r = await this.record();
    const want = r.cities.filter((c) => c.keepUp);
    if (!want.length || this.now() - (r.checked || 0) < this.cfg.keepUpEveryMs) return [];
    await this.edit((x) => { x.checked = this.now(); });
    const cat = await this.catalogue();
    if (!cat.ok) return [];
    const done = [];
    for (const c of want) {
      const n = newerIn(cat, c);
      if (n && (await this.get(n)).ok) done.push(n.id);
    }
    return done;
  }
}

/**
 * The city the person is in (`pos` = { lat, lon }, known only because they tapped for their location).
 * Called when the position is known or moves; cheap when nothing is due. In order:
 *   1. the kept-on-device city holding the position is marked "seen now" (written at most hourly);
 *   2. cities not kept that have not been seen for `awayDays` days are removed;
 *   3. with no city here on the device: the catalogue (read at most daily) is looked at, and the city
 *      whose box holds the position is downloaded — one at a time, never one the person removed by
 *      hand in the last `awayDays` days;
 *   4. the city here, in its last week (or past it): its newer bake is fetched (local city only).
 * hooks: { onGet(entry, why: 'here' | 'refresh'), onDone(result, entry, why), onGone(cities) }.
 * → { removed: [ids], got: entry | null, refreshed: entry | null }
 */
Shelf.prototype.here = async function here(pos, hooks = {}) {
  const out = { removed: [], got: null, refreshed: null };
  if (!pos || !isFinite(pos.lat) || !isFinite(pos.lon)) return out;
  if (this.hereBusy) return out; // one look (and one download) at a time
  this.hereBusy = true;
  try {
    const now = this.now(), cfg = this.cfg;
    let r = await this.record();
    const local = cityAtPoint(r.cities, pos.lat, pos.lon);
    // 1. seen here
    if (local && now - (local.seen || 0) >= cfg.seenEveryMs) await this.edit((x) => { const c = x.cities.find((y) => y.id === local.id); if (c) c.seen = now; });
    // 2. away too long
    const gone = r.cities.filter((c) => c !== local && goesAt(c, cfg) != null && goesAt(c, cfg) <= now);
    for (const c of gone) { if (await this.remove(c.id)) out.removed.push(c.id); }
    if (out.removed.length) try { hooks.onGone?.(gone); } catch { /* the caller's */ }
    // 3 + 4 need the catalogue: read at most once a day for this
    const due = !local || cityState(local, now, cfg).state === 'ending' || cityState(local, now, cfg).state === 'ended';
    if (!due) return out;
    r = await this.record();
    let cities = r.here?.cities || null;
    if (!cities || now - (r.here?.at || 0) >= cfg.hereCatalogueEveryMs) {
      await this.edit((x) => { x.here = { at: now, cities: x.here?.cities || null }; }); // asked now, answered or not: not again today
      const cat = await this.catalogue();
      if (cat.ok) { cities = cat.cities; await this.edit((x) => { x.here = { at: now, cities: cat.cities }; }); }
    }
    if (!cities) return out;
    if (!local) {
      const entry = cityAtPoint(cities, pos.lat, pos.lon);
      const declined = entry && r.declined?.[entry.id];
      if (!entry || (declined && now - declined < cfg.awayDays * DAY_MS) || this.busy.size) return out;
      try { hooks.onGet?.(entry, 'here'); } catch { /* the caller's */ }
      const res = await this.get(entry, { here: true });
      if (res.ok) out.got = entry;
      try { hooks.onDone?.(res, entry, 'here'); } catch { /* the caller's */ }
      return out;
    }
    const newer = newerIn({ cities }, local);
    if (!newer || this.busy.has(local.id)) return out;
    try { hooks.onGet?.(newer, 'refresh'); } catch { /* the caller's */ }
    const res = await this.get(newer, { here: true });
    if (res.ok) out.refreshed = newer;
    try { hooks.onDone?.(res, newer, 'refresh'); } catch { /* the caller's */ }
    return out;
  } finally { this.hereBusy = false; }
};

/** The whole body, telling progress (0–1) as it comes when the platform streams. */
async function readAll(res, expected, onProgress) {
  if (!res.body?.getReader) return res.arrayBuffer();
  const reader = res.body.getReader(), parts = [];
  let n = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    parts.push(value); n += value.byteLength;
    if (n > expected * 2 + 1024) { reader.cancel().catch(() => {}); break; } // far too long: stop reading
    try { onProgress(Math.min(1, n / expected)); } catch { /* the caller's */ }
  }
  const out = new Uint8Array(n);
  let o = 0;
  for (const p of parts) { out.set(p, o); o += p.byteLength; }
  return out.buffer;
}
