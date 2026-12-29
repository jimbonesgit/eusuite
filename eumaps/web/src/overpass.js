// OpenStreetMap, live, through Overpass — for everywhere no baked food layer covers.
// docs/LIVE_DATA.md is the account of what goes over the wire and why.
//
// The searched area is cut into fixed tiles (zoom 14 ≈ 2.4 × 1.5 km at mid latitudes);
// each tile is fetched once and kept in IndexedDB. The rules, all of them in LIVE below:
//   · ONE request per explicit search: the missing tiles are merged into a few rectangles
//     and asked for in a single query. With nothing searched, ground this device has never held
//     is asked for the same way once the map has rested on it (main.js askRested); never a pan itself.
//   · One request in flight at a time; an identical one joins it instead of being sent.
//   · A tile is reused for a week; after that it is shown at once and refreshed behind.
//     A tile of a KEPT area (keep.js) is never asked for again unless a person asks.
//   · Servers are independent public instances, asked in order. One that fails is set
//     aside (longer each time, or for as long as it says) and the next is asked — at
//     most LIVE.endpointsPerSearch of them per search, never in a loop, never two at once.
//   · Every failure is told apart (LiveError.kind) so the app can say what happened.

import { db } from './db.js';
import { FOOD_AMENITIES, FOOD_SHOPS } from './kinds.js';
import { FoodLayer } from './foodlayer.js';
import { normalize } from './knowledge.js';
import { NO_REGION, countryGridLoader, countryName } from './region.js';

/**
 * Does any of a place's names hold the word — its name, the names OpenStreetMap gives it in other
 * languages (name:ja, name:ar …), its international, other, official and short names — whatever
 * the accents and the case (é = e, ł = l, ß = ss)? `word` is already folded (knowledge.js normalize).
 */
export function nameHolds(tags, word) {
  if (!word || !tags) return false;
  for (const [k, v] of Object.entries(tags)) if (v && (k === 'name' || k.startsWith('name:') || k === 'int_name' || k === 'alt_name' || k === 'official_name' || k === 'short_name') && normalize(v).includes(word)) return true;
  return false;
}

export { FOOD_AMENITIES, FOOD_SHOPS };

/**
 * Everything about the live path that someone may want to change, in one place.
 * `endpoints` is only the default: Settings › Live OpenStreetMap servers replaces it on
 * a device without a rebuild (prefs.liveEndpoints). Addresses and their operators' usage
 * policies are TO VERIFY before a release — see docs/LIVE_DATA.md.
 */
export const LIVE = {
  // What the place-name service said of a 0.25° cell's country and region is kept this long (a region does not move).
  regionTtlMs: 365 * 24 * 3600 * 1000,
  endpoints: [
    'https://overpass-api.de/api/interpreter',          // the main instance (FOSSGIS)
    'https://overpass.private.coffee/api/interpreter',  // Private.coffee
    'https://overpass.kumi.systems/api/interpreter',    // Kumi Systems
    'https://overpass.openstreetmap.fr/api/interpreter', // OpenStreetMap France
  ],
  /** What the query declares to the server. Small declared needs are admitted sooner. */
  serverTimeoutS: 25,
  maxSizeBytes: 64 * 1024 * 1024,
  /** How long this side waits for one server before calling it silent. */
  clientTimeoutMs: 40000,
  /** The most ground one request may ask for, in z14 tiles (nearest the middle first). */
  maxTiles: 36,
  /** Missing tiles are merged into at most this many rectangles; more than that → their bounding box. */
  maxRects: 6,
  /** How many cached tiles one search reads at most (a far-out view covers thousands). */
  maxTilesRead: 400,
  tileTtlMs: 7 * 24 * 60 * 60 * 1000,
  /** Requests are at least this far apart, whoever they go to. */
  minGapMs: 2000,
  /** Servers asked for one search before it gives up and says so. */
  endpointsPerSearch: 2,
  /** Set-aside time per kind of failure: [first, longest] seconds, doubling in between. */
  backoffS: { limit: [120, 3600], busy: [60, 1800], timeout: [120, 1800], unreachable: [60, 1800], bad: [300, 3600] },
  /** A server's own "Retry-After" is honoured within these bounds (seconds). */
  retryAfterS: [30, 3600],
  /** Sent inside the query as a comment: a page cannot set its User-Agent, so this is how the operator learns who asks. */
  ident: 'eumaps food finder: one request per search, kept on the device',
};

export const DEFAULT_MIRRORS = LIVE.endpoints; // the old name
const GOOD_MIRROR_KEY = 'eumaps.overpass.good';
const PENALTY_KEY = 'eumaps.live.aside';

export const TILE_ZOOM = 14;
export const TILE_TTL_MS = LIVE.tileTtlMs;
export const MAX_TILES_PER_VIEW = LIVE.maxTiles;

// ── tile maths ────────────────────────────────────────────────────────────
export function lonToX(lon, z) { return Math.floor(((lon + 180) / 360) * 2 ** z); }
export function latToY(lat, z) {
  const r = (lat * Math.PI) / 180;
  return Math.floor(((1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2) * 2 ** z);
}
export function tileBounds(x, y, z) {
  const n = 2 ** z;
  const lonW = (x / n) * 360 - 180;
  const lonE = ((x + 1) / n) * 360 - 180;
  const latN = (Math.atan(Math.sinh(Math.PI * (1 - (2 * y) / n))) * 180) / Math.PI;
  const latS = (Math.atan(Math.sinh(Math.PI * (1 - (2 * (y + 1)) / n))) * 180) / Math.PI;
  return { south: latS, west: lonW, north: latN, east: lonE };
}
export function tileKey(x, y, z = TILE_ZOOM) { return `${z}/${x}/${y}`; }

/** Tiles covering a bbox {south, west, north, east}, nearest to the centre first. */
export function tilesForBounds(b, z = TILE_ZOOM) {
  const x0 = lonToX(b.west, z), x1 = lonToX(b.east, z);
  const y0 = latToY(b.north, z), y1 = latToY(b.south, z);
  const cx = (x0 + x1) / 2, cy = (y0 + y1) / 2;
  // A round area (area.js) needs no tile that lies wholly in a corner outside it.
  const rx = b.round ? ((b.round.lon + 180) / 360) * 2 ** z : 0, ry = b.round ? ((b.round.lat < 85 ? 1 - Math.asinh(Math.tan((b.round.lat * Math.PI) / 180)) / Math.PI : 0) / 2) * 2 ** z : 0, rr = b.round ? ((b.east - b.west) / 720) * 2 ** z : 0;
  const touches = (x, y) => Math.hypot(Math.max(x - rx, 0, rx - x - 1), Math.max(y - ry, 0, ry - y - 1)) <= rr * 1.02;
  const out = [];
  for (let x = x0; x <= x1; x++) for (let y = y0; y <= y1; y++) if (!b.round || touches(x, y)) out.push({ x, y, z, key: tileKey(x, y, z), d: (x - cx) ** 2 + (y - cy) ** 2 });
  out.sort((a, b2) => a.d - b2.d);
  return out;
}

// ── query building ────────────────────────────────────────────────────────
function bboxStr(b) { return `${b.south.toFixed(6)},${b.west.toFixed(6)},${b.north.toFixed(6)},${b.east.toFixed(6)}`; }

/**
 * Merge tiles into rectangles of whole tiles: runs along each row, then equal runs of
 * neighbouring rows. A solid block becomes one rectangle; a ring around cached ground, four.
 * Returns [{ x0, y0, x1, y1, z }] (inclusive).
 */
export function tileRects(tiles) {
  if (!tiles.length) return [];
  const z = tiles[0].z;
  const rows = new Map();
  for (const t of tiles) { if (!rows.has(t.y)) rows.set(t.y, []); rows.get(t.y).push(t.x); }
  const rects = [];
  let open = []; // rectangles still growing downwards
  for (const y of [...rows.keys()].sort((a, b) => a - b)) {
    const xs = [...new Set(rows.get(y))].sort((a, b) => a - b);
    const runs = [];
    for (const x of xs) { const last = runs[runs.length - 1]; if (last && last[1] === x - 1) last[1] = x; else runs.push([x, x]); }
    const next = [];
    for (const [x0, x1] of runs) {
      const grow = open.find((r) => r.x0 === x0 && r.x1 === x1 && r.y1 === y - 1);
      if (grow) { grow.y1 = y; next.push(grow); } else { const r = { x0, y0: y, x1, y1: y, z }; rects.push(r); next.push(r); }
    }
    open = next;
  }
  return rects;
}

/** The one rectangle around them all. */
function hullRect(tiles) {
  return { x0: Math.min(...tiles.map((t) => t.x)), y0: Math.min(...tiles.map((t) => t.y)), x1: Math.max(...tiles.map((t) => t.x)), y1: Math.max(...tiles.map((t) => t.y)), z: tiles[0].z };
}

export function rectBounds(r) {
  const nw = tileBounds(r.x0, r.y0, r.z), se = tileBounds(r.x1, r.y1, r.z);
  return { south: se.south, west: nw.west, north: nw.north, east: se.east };
}

function rectTiles(r) {
  const out = [];
  for (let x = r.x0; x <= r.x1; x++) for (let y = r.y0; y <= r.y1; y++) out.push({ x, y, z: r.z, key: tileKey(x, y, r.z) });
  return out;
}

/**
 * What to ask for a set of missing tiles: a few rectangles, or — when they are too
 * scattered — the box around them. Returns { rects, tiles } where `tiles` is every tile
 * the answer will be complete for.
 */
export function planRequest(missing, { maxRects = LIVE.maxRects } = {}) {
  let rects = tileRects(missing);
  if (rects.length > maxRects) rects = [hullRect(missing)];
  const seen = new Map();
  for (const r of rects) for (const t of rectTiles(r)) seen.set(t.key, t);
  return { rects, tiles: [...seen.values()] };
}

/**
 * The food query for rectangles of ground (or, as before, for a list of tiles): every
 * place that serves or sells food, as one point each with its tags. `meta` is asked for
 * because the element's date feeds the "hours may be old" hint. The limits it declares
 * are small on purpose (LIVE): a public server admits a modest query sooner.
 */
export function buildFoodQuery(tilesOrRects, { timeoutS = LIVE.serverTimeoutS, maxSize = LIVE.maxSizeBytes, ident = LIVE.ident } = {}) {
  const am = `^(${FOOD_AMENITIES.join('|')})$`;
  const sh = `^(${FOOD_SHOPS.join('|')})$`;
  const parts = tilesOrRects.map((t) => {
    const bb = bboxStr('x0' in t ? rectBounds(t) : tileBounds(t.x, t.y, t.z));
    return `nwr["amenity"~"${am}"](${bb});nwr["shop"~"${sh}"](${bb});`;
  });
  return `[out:json][timeout:${timeoutS}][maxsize:${maxSize}];(${parts.join('')});out center tags meta;${ident ? `/* ${ident.replace(/\*\//g, '')} */` : ''}`;
}

const FOOD_AM = new Set(FOOD_AMENITIES), FOOD_SH = new Set(FOOD_SHOPS);
/** Is this a food place by its tags (the same two lists the food query asks for)? */
export function isFoodTags(t) { return !!t && (FOOD_AM.has(t.amenity) || FOOD_SH.has(t.shop)); }

const quoted = (v) => String(v).replace(/[\\"]/g, '');
const reSafe = (v) => String(v).replace(/[.*+?^${}()|[\]\\"]/g, '');

/**
 * Overpass statements for KINDS of place over one box, from their tag rules (kinds.json:
 * 'key=value', 'key=*', 'a=b&c=d'). Values of one key are asked for together, so ten kinds
 * are a handful of statements, never one each.
 */
export function kindStatements(specs, bb) {
  const byKey = new Map(); // key → Set of values, or null for "any value"
  const compound = [];
  for (const spec of specs) {
    const conds = spec.split('&').map((c) => { const i = c.indexOf('='); return [c.slice(0, i), c.slice(i + 1)]; });
    if (conds.length > 1) { compound.push(conds); continue; }
    const [key, value] = conds[0];
    if (value === '*') byKey.set(key, null);
    else if (byKey.get(key) !== null) { if (!byKey.has(key)) byKey.set(key, new Set()); byKey.get(key).add(value); }
  }
  const out = [];
  for (const [key, values] of byKey) out.push(values === null ? `nwr["${quoted(key)}"](${bb});` : values.size === 1 ? `nwr["${quoted(key)}"="${quoted([...values][0])}"](${bb});` : `nwr["${quoted(key)}"~"^(${[...values].map(reSafe).join('|')})$"](${bb});`);
  // A rule of two tags whose first tag is asked for anyway (any station, when underground stations are wanted) is already covered.
  for (const conds of compound) {
    const [k0, v0] = conds[0];
    const have = byKey.get(k0);
    if (have === null || have?.has(v0)) continue;
    out.push(`nwr${conds.map(([k, v]) => (v === '*' ? `["${quoted(k)}"]` : `["${quoted(k)}"="${quoted(v)}"]`)).join('')}(${bb});`);
  }
  return out.join('');
}

/** The statement of a NAME search: anything in the box whose name holds the word, whatever its case. */
export function nameStatement(word, bb) {
  const w = reSafe(String(word).replace(/[^\p{L}\p{N} '-]/gu, ' ').replace(/\s+/g, ' ').trim());
  return w ? `nwr["name"~"${w}",i](${bb});` : '';
}

/**
 * A name looked for FURTHER OUT, on a person's tap: the words of it, each of which the name must hold,
 * written so that a missing accent or a wrong letter does not lose it. `loose` words (those nobody
 * knows) of six letters and more are asked for by either half: one slip leaves the other half whole.
 * What comes back is judged on this device (search.js nameFit). words: [{ w, loose }]
 */
const ACCENTS = { a: 'àáâäãå', c: 'ç', e: 'èéêë', i: 'ìíîï', n: 'ñ', o: 'òóôöõø', u: 'ùúûü', y: 'ýÿ' };
const spelt = (s) => [...s].map((ch) => (ACCENTS[ch] ? `(${[ch, ...ACCENTS[ch]].join('|')})` : ch)).join('');
export function wideNameStatement(words, bb) {
  const conds = [];
  for (const { w, loose } of words.slice(0, 4)) {
    const bare = reSafe(String(w).normalize('NFD').replace(/(\p{Script=Latin})\p{M}+/gu, '$1').normalize('NFC').toLowerCase().replace(/[^\p{L}\p{N}'-]/gu, ''));
    if (bare.length < 2) continue;
    const half = Math.ceil(bare.length / 2);
    conds.push(`["name"~"${loose && bare.length >= 6 ? `${spelt(bare.slice(0, half))}|${spelt(bare.slice(half))}` : spelt(bare)}",i]`);
  }
  return conds.length ? `nwr${conds.join('')}(${bb});` : '';
}

/**
 * THE one query of a search: only what this search needs. Food places for the ground not yet
 * on the device (`foodRects`, exactly buildFoodQuery's statements); the kinds a kind or thing
 * search asked for (`specs` over `kindRects`); a name match for a name search (`name` within
 * `nameBounds`). Never "everything". With food alone it is buildFoodQuery to the letter.
 */
export function buildQuery({ foodRects = [], kindRects = [], specs = [], name = null, nameBounds = null }, { timeoutS = LIVE.serverTimeoutS, maxSize = LIVE.maxSizeBytes, ident = LIVE.ident } = {}) {
  const am = `^(${FOOD_AMENITIES.join('|')})$`;
  const sh = `^(${FOOD_SHOPS.join('|')})$`;
  const parts = foodRects.map((t) => { const bb = bboxStr('x0' in t ? rectBounds(t) : tileBounds(t.x, t.y, t.z)); return `nwr["amenity"~"${am}"](${bb});nwr["shop"~"${sh}"](${bb});`; });
  if (specs.length) for (const r of kindRects) parts.push(kindStatements(specs, bboxStr(rectBounds(r))));
  if (name && nameBounds) parts.push(nameStatement(name, bboxStr(nameBounds)));
  return `[out:json][timeout:${timeoutS}][maxsize:${maxSize}];(${parts.join('')});out center tags meta;${ident ? `/* ${ident.replace(/\*\//g, '')} */` : ''}`;
}

/** Where the kinds of one tile are kept on the device ("g/pharmacy/14/8754/5484"), and a name search's answer. */
export function generalKey(kind, tileK) { return `g/${kind}/${tileK}`; }
export function nameKey(word) { return `gn/${String(word).toLowerCase()}`; }

// ── what can go wrong, told apart ─────────────────────────────────────────
/**
 * kind: 'offline'     this device has no connection (nothing was sent)
 *       'wait'        every server is set aside; `waitS` until the first may be asked (nothing was sent)
 *       'limit'       the server refused: too many requests from this connection (429 / rate_limited)
 *       'busy'        the server is overloaded or the query ran out of its time (502/503/504, "timed out")
 *       'timeout'     no answer within LIVE.clientTimeoutMs
 *       'unreachable' the request never got an answer: refused, blocked, no route, bad address
 *       'bad'         it answered, but not with map data (a sign-in page, a 4xx/5xx of another kind)
 * `tried` lists every server asked for this request: [{ endpoint, kind, status, waitS }].
 */
export class LiveError extends Error {
  constructor(kind, { endpoint = null, status = null, waitS = null, detail = '' } = {}) {
    super(`${kind}${status ? ` ${status}` : ''}${detail ? `: ${detail}` : ''}`);
    this.name = 'LiveError';
    this.kind = kind; this.endpoint = endpoint; this.status = status; this.waitS = waitS; this.detail = detail;
    this.tried = [];
  }
}

export function hostOf(endpoint) { try { return new URL(endpoint).host; } catch { return String(endpoint); } }

export function waitWords(s) {
  if (s == null) return '';
  return s < 90 ? `${Math.max(1, Math.round(s))} s` : s < 5400 ? `${Math.round(s / 60)} min` : `${Math.round(s / 3600)} h`;
}

/** Seconds from a Retry-After value (a number of seconds, or a date), or null. */
export function retryAfterSeconds(value, now = Date.now()) {
  if (value == null || value === '') return null;
  if (/^\s*\d+\s*$/.test(value)) return +value;
  const at = Date.parse(value);
  return Number.isFinite(at) ? Math.max(0, Math.round((at - now) / 1000)) : null;
}

/** Tell an answer that is not JSON apart by what the page says (Overpass answers errors as HTML). */
function kindFromBody(text) {
  if (/rate_limited|too many requests/i.test(text)) return 'limit';
  if (/timeout|timed out|too busy|server load|out of memory|dispatcher/i.test(text)) return 'busy';
  return 'bad';
}

/**
 * One plain sentence for a failed live request, naming each server asked and what it did.
 * `another` = a server that has not been asked is still available; `restS` = seconds until one is, when none.
 */
export function liveMessage(e, { another = false, restS = 0 } = {}) {
  if (!(e instanceof LiveError)) return { text: `OpenStreetMap: ${e?.message || e}`, another };
  if (e.kind === 'offline') return { text: 'No network. Showing what is on this device.', another: false };
  if (e.kind === 'wait') return { text: `Every OpenStreetMap server is resting after a refusal. Next try in ${waitWords(e.waitS)}.`, another: false };
  const say = (t) => {
    const h = hostOf(t.endpoint);
    switch (t.kind) {
      case 'limit': return `${h}: limit reached, wait ${waitWords(t.waitS)}`;
      case 'busy': return `${h}: busy${t.status ? ` (${t.status})` : ''}`;
      case 'timeout': return `${h}: no answer in ${Math.round(LIVE.clientTimeoutMs / 1000)} s`;
      case 'unreachable': return `${h}: unreachable (refused, blocked, or no connection)`;
      default: return `${h}: no map data${t.status ? ` (${t.status})` : ''}`;
    }
  };
  const tried = e.tried.length ? e.tried : [e];
  // Nothing left to ask: say when the first of them may be asked again.
  return { text: tried.map(say).join(' · ') + (!another && restS > 0 ? ` · next try in ${waitWords(restS)}` : ''), another };
}

// ── asking, one server at a time ──────────────────────────────────────────
export class OverpassClient {
  constructor({ mirrors, endpoints = mirrors, fetchImpl = globalThis.fetch, onStatus = () => {}, layer = null, knowledge = null, config = {}, store = db, now = () => Date.now(), sleep = (ms) => new Promise((r) => setTimeout(r, ms)), online = () => (typeof navigator === 'undefined' || navigator.onLine !== false), storage = null, countryGrid = countryGridLoader(), regionService = null, langs = () => (typeof navigator === 'undefined' ? ['en'] : navigator.languages || ['en']) } = {}) {
    this.cfg = { ...LIVE, ...config };
    this.countryGrid = countryGrid;     // () → promise of the country grid carried with the app (region.js), or null
    this.regionService = regionService; // (lat, lon) → codes from the place-name service — or null where it is not set, switched off or not agreed to (main.js)
    this.langs = langs;                 // the reader's languages: a country is named in them
    this.layer = layer; // a FoodLayer (baked bundles) asked before any server, or null
    this.knowledge = knowledge; // tells what kind a place is beyond food (kinds.json); null = food only
    this.db = store;    // where tiles are kept (IndexedDB; tests bring their own)
    this.fetch = (...args) => fetchImpl.call(globalThis, ...args); // fetch must be called on window, never detached
    this.onStatus = onStatus;
    this.now = now; this.sleep = sleep; this.online = online;
    this.storage = storage || { getItem: (k) => { try { return localStorage.getItem(k); } catch { return null; } }, setItem: (k, v) => { try { localStorage.setItem(k, v); } catch { /* storage may be blocked */ } } };
    this.jobs = new Map();   // query → { promise, ctrl, waiters }: an identical request joins, never doubles
    this.queue = Promise.resolve(); // one request in flight at a time
    this.lastSentAt = 0;
    this.requests = 0;       // how many requests left this device (tests and Settings read it)
    this.lastFailAt = 0;
    this.areaMiss = new Map(); // cell → when the place-name service last failed to say where it is
    // Servers set aside stay set aside across a restart: a limit is per connection, and
    // knocking again at each launch keeps the door shut.
    this.aside = new Map(); // endpoint → { until, n }
    try { for (const [m, v] of Object.entries(JSON.parse(this.storage.getItem(PENALTY_KEY) || '{}'))) if (v && v.until > this.now()) this.aside.set(m, v); } catch { /* unreadable: start clean */ }
    this.setEndpoints(endpoints);
  }

  /** The servers to ask, in order (Settings). Empty or unusable → the defaults. */
  setEndpoints(list) {
    const clean = cleanEndpoints(list);
    this.endpoints = clean.length ? clean : [...this.cfg.endpoints];
    // The one that last answered goes first: some networks are refused by one server and not another.
    const good = this.storage.getItem(GOOD_MIRROR_KEY);
    if (good && this.endpoints.includes(good)) this.endpoints = [good, ...this.endpoints.filter((m) => m !== good)];
  }
  get mirrors() { return this.endpoints; }

  remember(endpoint) {
    this.aside.delete(endpoint);
    this.saveAside();
    if (this.endpoints[0] !== endpoint) this.endpoints = [endpoint, ...this.endpoints.filter((m) => m !== endpoint)];
    this.storage.setItem(GOOD_MIRROR_KEY, endpoint);
  }

  /** Servers that may be asked now, in order. */
  available() {
    const now = this.now();
    return this.endpoints.filter((m) => (this.aside.get(m)?.until || 0) <= now);
  }

  /** Seconds until the first set-aside server may be asked again (0 = one is free now). */
  waitSeconds() {
    if (this.available().length) return 0;
    const now = this.now();
    return Math.ceil((Math.min(...this.endpoints.map((m) => this.aside.get(m).until)) - now) / 1000);
  }

  /** Set a server aside after a failure: for as long as it asked, else longer each time in a row. */
  setAside(endpoint, kind, retryAfterS = null) {
    const prev = this.aside.get(endpoint);
    const n = (prev?.n || 0) + 1;
    const [first, longest] = this.cfg.backoffS[kind] || this.cfg.backoffS.bad;
    let s = Math.min(longest, first * 2 ** (n - 1));
    if (retryAfterS != null) s = Math.min(this.cfg.retryAfterS[1], Math.max(this.cfg.retryAfterS[0], retryAfterS, kind === 'limit' ? 0 : s));
    this.aside.set(endpoint, { until: this.now() + s * 1000, n });
    this.saveAside();
    return s;
  }
  saveAside() { this.storage.setItem(PENALTY_KEY, JSON.stringify(Object.fromEntries(this.aside))); }

  /** A person changed the servers or asked to start over: forget who was set aside. */
  forgive() { this.aside.clear(); this.saveAside(); }

  /**
   * Run a query. An identical query already on its way is joined. Otherwise it waits its
   * turn (one in flight, LIVE.minGapMs apart) and asks the available servers in order,
   * moving to the next only when one FAILS — at most LIVE.endpointsPerSearch of them.
   * Rejects with a LiveError saying what happened; never retries by itself.
   */
  run(query, { signal } = {}) {
    if (signal?.aborted) return Promise.reject(new DOMException('aborted', 'AbortError'));
    let job = this.jobs.get(query);
    if (!job) {
      const ctrl = new AbortController();
      job = { ctrl, waiters: 0, promise: null };
      const turn = this.queue.then(() => this.ask(query, ctrl));
      this.queue = turn.then(() => {}, () => {});
      job.promise = turn.finally(() => { if (this.jobs.get(query) === job) this.jobs.delete(query); });
      job.promise.catch(() => {}); // each waiter hears of it; nobody else has to
      this.jobs.set(query, job);
    }
    job.waiters++;
    return new Promise((resolve, reject) => {
      let left = false;
      const leave = () => { if (left) return; left = true; if (--job.waiters === 0) { job.ctrl.abort(); if (this.jobs.get(query) === job) this.jobs.delete(query); } reject(new DOMException('aborted', 'AbortError')); };
      signal?.addEventListener('abort', leave, { once: true });
      job.promise.then((v) => { if (!left) { left = true; resolve(v); } }, (e) => { if (!left) { left = true; reject(e); } });
    });
  }

  async ask(query, ctrl) {
    const aborted = () => new DOMException('aborted', 'AbortError');
    if (ctrl.signal.aborted) throw aborted();
    if (!this.online()) throw new LiveError('offline');
    const candidates = this.available().slice(0, this.cfg.endpointsPerSearch);
    if (!candidates.length) throw new LiveError('wait', { waitS: this.waitSeconds() });
    const tried = [];
    for (const endpoint of candidates) {
      const gap = this.lastSentAt + this.cfg.minGapMs - this.now();
      if (gap > 0) await this.sleep(gap);
      if (ctrl.signal.aborted) throw aborted();
      this.onStatus({ phase: 'request', endpoint, mirror: endpoint, attempt: tried.length + 1 });
      try {
        const json = await this.attempt(endpoint, query, ctrl);
        this.remember(endpoint);
        return json;
      } catch (e) {
        if (!(e instanceof LiveError)) throw e; // cancelled by whoever asked: nobody's fault
        if (e.kind === 'offline') throw e;
        e.waitS = this.setAside(endpoint, e.kind, e.waitS);
        tried.push({ endpoint, kind: e.kind, status: e.status, waitS: e.waitS, detail: e.detail });
        this.lastFailAt = this.now();
        e.tried = tried;
        this.onStatus({ phase: 'failed', endpoint, mirror: endpoint, kind: e.kind, error: e.message });
        // A query the server calls wrong is wrong everywhere: do not carry it to the next one.
        if (endpoint === candidates[candidates.length - 1] || (e.kind === 'bad' && e.status === 400)) throw e;
      }
    }
    throw new LiveError('wait', { waitS: this.waitSeconds() }); // not reached
  }

  /** One request to one server; throws a LiveError that says which kind of failure it was. */
  async attempt(endpoint, query, ctrl) {
    let silent = false;
    const inner = new AbortController();
    const timer = setTimeout(() => { silent = true; inner.abort(); }, this.cfg.clientTimeoutMs);
    const onOuter = () => inner.abort();
    ctrl.signal.addEventListener('abort', onOuter, { once: true });
    const lost = (e) => {
      if (ctrl.signal.aborted && !silent) return e; // cancelled
      if (silent) return new LiveError('timeout', { endpoint });
      return this.online() ? new LiveError('unreachable', { endpoint, detail: String(e?.message || e) }) : new LiveError('offline');
    };
    try {
      this.lastSentAt = this.now();
      this.requests++;
      let res, text;
      try {
        res = await this.fetch(endpoint, {
          method: 'POST',
          body: 'data=' + encodeURIComponent(query),
          // A plain form post: any custom header would make the browser send a CORS
          // preflight first, which some servers refuse.
          headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
          signal: inner.signal,
        });
        text = await res.text();
      } catch (e) { throw lost(e); }
      const status = res.status;
      // Readable only when the server exposes it to pages (Access-Control-Expose-Headers); else null.
      const waitS = retryAfterSeconds(res.headers?.get?.('Retry-After'), this.now());
      if (status === 429) throw new LiveError('limit', { endpoint, status, waitS });
      if (status === 502 || status === 503 || status === 504) throw new LiveError('busy', { endpoint, status, waitS });
      if (!res.ok) throw new LiveError(status === 400 ? 'bad' : kindFromBody(text), { endpoint, status, waitS, detail: status === 400 ? 'the server refused the query' : '' });
      let json;
      try { json = JSON.parse(text); } catch { throw new LiveError(kindFromBody(text), { endpoint, status, detail: 'the answer was a page, not data' }); }
      if (!json || !Array.isArray(json.elements)) throw new LiveError('bad', { endpoint, status, detail: 'no elements in the answer' });
      // Overpass says "200" and puts a failed run in `remark`; what it returned is then incomplete.
      if (json.remark && /timed out|runtime error|out of memory/i.test(json.remark)) throw new LiveError('busy', { endpoint, status, detail: json.remark.slice(0, 120) });
      return json;
    } finally {
      clearTimeout(timer);
      ctrl.signal.removeEventListener('abort', onOuter);
    }
  }

  /**
   * The OTHER kinds of place a search needs (need = { kinds: Set<kind id>, name: word | null }),
   * as far as this device has them: from the baked layer's bundles where it covers, from tiles
   * of earlier searches elsewhere. Sends nothing. → { elements, missTiles, missKinds, askName,
   * liveTiles }: what is here, and what only a server could add (loadBounds asks for that in
   * the search's one request — only when the search was an explicit act).
   */
  async generalKnown(bounds, need) {
    const out = { elements: [], missTiles: [], missKinds: new Set(), askName: false, liveTiles: [] };
    const kn = this.knowledge;
    if (!kn || !need || (!need.kinds?.size && !need.name)) return out;
    const all = tilesForBounds(bounds);
    if (this.layer) await this.layer.load();
    const baked = (t) => !!this.layer && this.layer.coversGeneral(t) !== 'no';
    const byId = new Map();
    const word = need.name ? normalize(need.name) : null;
    const named = (e) => nameHolds(e.tags, word);
    const take = (e, kind = kn.kindOf(e.tags)) => {
      if (isFoodTags(e.tags)) return;
      if (kind && need.kinds?.has(kind)) byId.set(`${e.type[0]}${e.id}`, e);
      else if (named(e)) byId.set(`${e.type[0]}${e.id}`, kind ? e : { ...e, named: true });
    };
    // The baked layer: whole bundles, read once per session, nothing kept twice.
    const bundles = new Set(all.filter((t) => baked(t) && this.layer.coversGeneral(t) === 'yes').map((t) => FoodLayer.bundleOf(t).key));
    const b = bounds, pad = 0.02;
    for (const r of await Promise.allSettled([...bundles].map((k) => this.layer.generalBundle(k)))) {
      if (r.status !== 'fulfilled') continue;
      for (const e of r.value) { const p = elementPoint(e); if (p && p.lat >= b.south - pad && p.lat <= b.north + pad && p.lon >= b.west - pad && p.lon <= b.east + pad) take(e); }
    }
    // Everywhere else: what earlier searches brought, per kind and tile.
    const live = all.filter((t) => !baked(t)).slice(0, this.cfg.maxTilesRead);
    out.liveTiles = live;
    const now = this.now();
    const kinds = [...(need.kinds || [])];
    if (live.length && kinds.length) {
      const cached = await this.db.getMany('tiles', live.flatMap((t) => kinds.map((k) => generalKey(k, t.key))));
      const missing = new Set();
      for (const t of live) for (const k of kinds) {
        const c = cached.get(generalKey(k, t.key));
        if (c) for (const e of c.elements) take(e, k);
        if (!c || !(c.kept || now - c.fetchedAt < this.cfg.tileTtlMs)) { missing.add(t.key); out.missKinds.add(k); }
      }
      out.missTiles = live.filter((t) => missing.has(t.key));
    }
    if (live.length && word) {
      const c = await this.db.get('tiles', nameKey(word));
      const hull = rectBounds(hullRect(live.slice(0, this.cfg.maxTiles)));
      const covers = c && c.bounds && c.bounds.south <= hull.south + 1e-9 && c.bounds.north >= hull.north - 1e-9 && c.bounds.west <= hull.west + 1e-9 && c.bounds.east >= hull.east - 1e-9;
      if (c) for (const e of c.elements) take(e);
      out.askName = !(covers && (c.kept || now - c.fetchedAt < this.cfg.tileTtlMs));
      out.nameBounds = hull;
    }
    out.elements = [...byId.values()];
    return out;
  }

  /**
   * Every place with a name this device holds in `bounds`, for finding one just outside what was searched:
   * the baked layer's bundles (food and the other kinds) and the tiles of earlier searches. Reads only:
   * nothing is sent, nothing is filed. → elements
   */
  async heldAround(bounds) {
    const out = new Map();
    const take = (els) => { for (const e of els || []) if (e.tags && (e.tags.name || e.tags['name:en'])) out.set(`${e.type[0]}${e.id}`, e); };
    const tiles = tilesForBounds(bounds);
    const idx = this.layer ? await this.layer.load() : null;
    const baked = idx ? tiles.filter((t) => this.layer.covers(t) === 'yes') : [];
    const keys = [...new Set(baked.map((t) => FoodLayer.bundleOf(t).key))];
    for (const r of await Promise.allSettled([...keys.map((k) => this.layer.bundle(k)), ...keys.filter((k) => idx?.generalSet?.has(k)).map((k) => this.layer.generalBundle(k))])) if (r.status === 'fulfilled') take(r.value);
    const live = tiles.filter((t) => !idx || this.layer.covers(t) === 'no').slice(0, this.cfg.maxTilesRead);
    if (live.length) for (const c of (await this.db.getMany('tiles', live.map((t) => t.key))).values()) take(c.elements);
    return [...out.values()];
  }

  /**
   * A NAME looked for further out (the person's tap on “Look within …”): ONE request for places whose
   * name holds the words, over `bounds`, and nothing else; kept for a week, so the same tap asks once.
   * words: [{ w, loose }]. → { elements, asked }. A failure rejects with a LiveError.
   */
  async findNamed(bounds, words, { signal } = {}) {
    const key = nameKey(`~${words.map((x) => x.w).join(' ')}`);
    const c = await this.db.get('tiles', key);
    const e = 1e-6;
    if (c?.bounds && this.now() - c.fetchedAt < this.cfg.tileTtlMs && c.bounds.south <= bounds.south + e && c.bounds.north >= bounds.north - e && c.bounds.west <= bounds.west + e && c.bounds.east >= bounds.east - e) return { elements: c.elements, asked: false };
    const st = wideNameStatement(words, bboxStr(bounds));
    if (!st) return { elements: [], asked: false };
    const { serverTimeoutS, maxSizeBytes, ident } = this.cfg;
    const json = await this.run(`[out:json][timeout:${serverTimeoutS}][maxsize:${maxSizeBytes}];(${st});out center tags meta;${ident ? `/* ${ident.replace(/\*\//g, '')} */` : ''}`, { signal });
    const elements = (json.elements || []).map((x) => (isFoodTags(x.tags) || this.knowledge?.kindOf(x.tags) ? x : { ...x, named: true }));
    await this.db.setMany('tiles', [[key, { fetchedAt: this.now(), bounds: { south: bounds.south, west: bounds.west, north: bounds.north, east: bounds.east }, elements }]]);
    return { elements, asked: true };
  }

  /**
   * Everything known for `bounds`. Resolves to { elements, tiles, truncated, fromCache,
   * fetched, requests, live, oldest, baked }. What is on the device comes back at once via
   * `onPartial` — tiles past their week included (they are refreshed, not withheld) — then
   * the baked layer's bundles, then ONE live request for what is still missing.
   * A failure rejects with a LiveError; what was shown stays shown.
   *
   * `need` = { kinds, name, live }: the other kinds of place this search asked for
   * (generalKnown). What the device lacks of them rides in the SAME one request — and only
   * when `need.live` says the search was an explicit act. They come back as `general`,
   * apart from the food `elements`.
   *
   * `deviceOnly` = what this device holds and nothing more (the cache, the baked layer): the map
   * moved with no search made, so no server is asked. `missing` in the answer says how many
   * tiles a live request would still have to bring.
   *
   * `heldIsEnough` = the list only follows the map: a tile once held is never missing, however old.
   */
  async loadBounds(bounds, { onPartial = () => {}, force = false, signal, need = null, deviceOnly = false, heldIsEnough = false } = {}) {
    if (signal?.aborted) throw new DOMException('aborted', 'AbortError');
    const all = tilesForBounds(bounds);
    const layerIdx = this.layer ? await this.layer.load() : null;
    const inLayer = (t) => !!layerIdx && this.layer.covers(t) !== 'no';
    // Baked tiles are free; the caps are for reading a far-out view and for what must be asked live.
    const layered = all.filter(inLayer);
    const askable = all.filter((t) => !inLayer(t));
    const tiles = [...layered, ...askable.slice(0, this.cfg.maxTilesRead)];
    const cached = await this.db.getMany('tiles', tiles.map((t) => t.key));
    const now = this.now();
    const fresh = [], missing = [], shown = [];
    for (const t of tiles) {
      const c = cached.get(t.key);
      // A tile from the layer is fresh while the bake it came from is the current one; a
      // live tile for a week; a kept tile until a person refreshes it.
      const ok = c && !force && (inLayer(t) ? c.baked === layerIdx.baked : heldIsEnough || c.kept || now - c.fetchedAt < this.cfg.tileTtlMs);
      if (ok) fresh.push(t);
      else missing.push(t);
      if (c) shown.push(c);
    }
    const byId = new Map();
    const absorb = (els) => { for (const e of els) byId.set(`${e.type[0]}${e.id}`, e); };
    for (const c of shown) absorb(c.elements);
    let oldest = shown.length ? Math.min(...shown.map((c) => c.fetchedAt)) : null; // of what is on show now
    let baked = shown.map((c) => c.baked).filter(Boolean).sort()[0] || null;
    const keptFlag = (key) => (cached.get(key)?.kept ? { kept: true } : {});
    if (shown.length) onPartial({ elements: [...byId.values()], pending: missing.length, oldest, baked });
    // The layer first: whole bundles, cut into tiles and cached like any other.
    const fromLayer = missing.filter(inLayer);
    if (fromLayer.length) {
      const bundles = new Map();
      for (const t of fromLayer) { const b = FoodLayer.bundleOf(t); if (!bundles.has(b.key)) bundles.set(b.key, []); bundles.get(b.key).push(t); }
      const settled = await Promise.allSettled([...bundles.keys()].map((k) => (this.layer.covers(bundles.get(k)[0]) === 'yes' ? this.layer.bundle(k) : Promise.resolve([]))));
      if (signal?.aborted) throw new DOMException('aborted', 'AbortError');
      const fetchedAt = this.now();
      const perTile = new Map(fromLayer.map((t) => [t.key, []]));
      let gotAny = false;
      [...bundles.keys()].forEach((k, i) => {
        const r = settled[i];
        if (r.status !== 'fulfilled') return; // unreachable right now
        gotAny = true;
        for (const e of r.value) {
          const p = elementPoint(e);
          if (!p) continue;
          const tk = tileKey(lonToX(p.lon, TILE_ZOOM), latToY(p.lat, TILE_ZOOM));
          if (perTile.has(tk)) perTile.get(tk).push(e);
        }
        for (const t of bundles.get(k)) { absorb(perTile.get(t.key)); }
        this.db.setMany('tiles', bundles.get(k).map((t) => [t.key, { fetchedAt, baked: layerIdx.baked, elements: perTile.get(t.key), ...keptFlag(t.key) }])).catch(() => {});
      });
      const got = new Set([...bundles.keys()].filter((k, i) => settled[i].status === 'fulfilled').flatMap((k) => bundles.get(k).map((t) => t.key)));
      // A layer tile whose bundle did not come but which is on the device from an earlier bake
      // stays as it is: the layer's ground is never asked of a live server while a copy exists.
      for (let i = missing.length - 1; i >= 0; i--) if (got.has(missing[i].key) || (inLayer(missing[i]) && cached.has(missing[i].key))) missing.splice(i, 1);
      if (gotAny) { baked = baked ? [baked, layerIdx.baked].sort()[0] : layerIdx.baked; onPartial({ elements: [...byId.values()], pending: missing.length, oldest, baked }); }
    }
    // The other kinds of place this search needs, as far as the device has them.
    const gen = need ? await this.generalKnown(bounds, need) : null;
    if (signal?.aborted) throw new DOMException('aborted', 'AbortError');
    const general = new Map((gen?.elements || []).map((e) => [`${e.type[0]}${e.id}`, e]));
    if (gen?.elements.length) onPartial({ elements: [...byId.values()], general: [...general.values()], pending: missing.length, oldest, baked });
    const genAsk = !!gen && need.live !== false && (gen.missTiles.length > 0 || gen.askName);
    // Then ONE live request: the nearest missing tiles, merged into a few rectangles.
    const truncated = missing.length > this.cfg.maxTiles || askable.length > this.cfg.maxTilesRead;
    let fetched = 0, requests = 0;
    if ((missing.length || genAsk) && !deviceOnly) {
      const opts = { timeoutS: this.cfg.serverTimeoutS, maxSize: this.cfg.maxSizeBytes, ident: this.cfg.ident };
      const plan = missing.length ? planRequest(missing.slice(0, this.cfg.maxTiles), { maxRects: this.cfg.maxRects }) : { rects: [], tiles: [] };
      const genPlan = genAsk && gen.missTiles.length ? planRequest(gen.missTiles.slice(0, this.cfg.maxTiles), { maxRects: this.cfg.maxRects }) : { rects: [], tiles: [] };
      const askKinds = genPlan.tiles.length ? [...gen.missKinds] : [];
      const query = genAsk
        ? buildQuery({ foodRects: plan.rects, kindRects: genPlan.rects, specs: askKinds.flatMap((k) => this.knowledge.tagSpecs(k)), name: gen.askName ? need.name : null, nameBounds: gen.nameBounds }, opts)
        : buildFoodQuery(plan.rects, opts);
      const json = await this.run(query, { signal });
      requests = 1;
      const fetchedAt = this.now();
      if (genAsk) {
        // The same answer holds the other kinds: each goes to its kind and tile, so the next search for it asks nothing.
        const word = gen.askName ? normalize(need.name) : null;
        const files = new Map(genPlan.tiles.flatMap((t) => askKinds.map((k) => [generalKey(k, t.key), []])));
        const hits = [];
        for (const e of json.elements || []) {
          const p = elementPoint(e);
          if (!p || isFoodTags(e.tags)) continue;
          const kind = this.knowledge.kindOf(e.tags);
          const isNamed = nameHolds(e.tags, word);
          if (kind) files.get(generalKey(kind, tileKey(lonToX(p.lon, TILE_ZOOM), latToY(p.lat, TILE_ZOOM))))?.push(e);
          if (isNamed) hits.push(kind ? e : { ...e, named: true });
          if ((kind && need.kinds?.has(kind)) || isNamed) general.set(`${e.type[0]}${e.id}`, kind ? e : { ...e, named: true });
        }
        const was = files.size ? await this.db.getMany('tiles', [...files.keys()]) : new Map();
        const rows = [...files].map(([k, els]) => [k, { fetchedAt, elements: els, ...(was.get(k)?.kept ? { kept: true } : {}) }]);
        if (word) rows.push([nameKey(word), { fetchedAt, bounds: gen.nameBounds, elements: hits }]);
        await this.db.setMany('tiles', rows);
        json.elements = (json.elements || []).filter((e) => isFoodTags(e.tags)); // what follows files the food
      }
      // Each element goes to the tile its centre falls in. One whose centre lies outside what was
      // asked (a building reaching over the edge) is shown but NOT filed: a tile that was never
      // asked for must not come to look complete because one place of it is known.
      const perTile = new Map(plan.tiles.map((t) => [t.key, []]));
      for (const e of json.elements || []) {
        const p = elementPoint(e);
        if (!p) continue;
        perTile.get(tileKey(lonToX(p.lon, TILE_ZOOM), latToY(p.lat, TILE_ZOOM)))?.push(e);
      }
      // The box around scattered tiles can cover tiles that were not read above: keep their flag.
      const unread = plan.tiles.filter((t) => !cached.has(t.key)).map((t) => t.key);
      if (unread.length) for (const [k, v] of await this.db.getMany('tiles', unread)) cached.set(k, v);
      await this.db.setMany('tiles', [...perTile].map(([k, els]) => [k, { fetchedAt, elements: els, ...keptFlag(k) }]));
      absorb(json.elements || []);
      fetched = plan.tiles.length;
      onPartial({ elements: [...byId.values()], general: [...general.values()], pending: 0, oldest, baked });
    }
    // The age to report is that of what was NOT just refreshed.
    const kept = fresh.map((t) => cached.get(t.key)?.fetchedAt).filter(Boolean);
    oldest = kept.length ? Math.min(...kept) : null;
    const live = tiles.some((t) => !inLayer(t) && (cached.has(t.key) || fetched));
    return { elements: [...byId.values()], general: [...general.values()], generalPending: !!gen && !genAsk && (gen.missTiles.length > 0 || gen.askName), tiles: tiles.length, truncated, fromCache: fresh.length, fetched, requests, live, oldest, baked, missing: fetched ? 0 : missing.length };
  }

  /**
   * Country / subdivision ISO codes for a point — found on this device wherever it can be
   * (region.js says how); a server is asked only where a person set one up for place names.
   * Returns { country: 'DE', subdivision: 'DE-SN', countryName, subdivisionName,
   * subdivisions: [{ code, name, level }], source } — every ISO3166-2 area the point is in,
   * broadest first (a state, then a county: Cornwall's GB-CON under GB-ENG), so a
   * regional cuisine can be local at whichever level it names. `subdivision` stays
   * the broadest one. Nothing known → every field empty; the app goes on without.
   */
  async areaCodes(lat, lon, { deviceOnly = false } = {}) {
    // 1. A baked layer says which region each of its extracts is: exact, and complete.
    try { await this.layer?.load(); } catch { /* no layer */ }
    const baked = this.layer?.regionAt?.(lat, lon);
    if (baked?.country) return { ...baked, countryName: baked.countryName || countryName(baked.country, this.langs()), source: 'baked' };
    // 2. What the place-name service once answered for this cell (0.25°), kept a year.
    const key = `${(Math.floor(lat * 4) / 4).toFixed(2)},${(Math.floor(lon * 4) / 4).toFixed(2)}`;
    const cached = await this.db.get('areas', key);
    // (Entries from before every level was kept lack `subdivisions`.)
    if (cached?.codes?.country && cached.codes.subdivisions && Date.now() - cached.fetchedAt < this.cfg.regionTtlMs) return cached.codes;
    // 3. The country grid carried with the app: the country, no regions.
    let codes = null;
    try {
      const country = (await this.countryGrid?.())?.at(lat, lon);
      if (country) codes = { ...NO_REGION, subdivisions: [], country, countryName: countryName(country, this.langs()), source: 'grid', partial: true };
    } catch { /* an unreadable grid is no grid */ }
    // 4. The place-name service, where a person set one, left it on and agreed to it — for the
    // regions the grid cannot give (or the country, off the grid). One request per cell per year;
    // a failed one is not repeated within ten minutes; nothing with no network.
    const service = deviceOnly ? null : this.regionService; // a pan with nothing searched asks nobody
    if (service && this.online() && this.now() - (this.areaMiss.get(key) || -Infinity) >= 10 * 60000) {
      let asked = null;
      try { asked = await service(lat, lon); } catch { asked = undefined; }
      if (asked?.country) { await this.db.set('areas', key, { fetchedAt: Date.now(), codes: asked }); return asked; }
      if (asked !== null) this.areaMiss.set(key, this.now()); // null = the service may not be asked: nothing was sent, nothing to wait for
    }
    return codes || (cached?.codes?.country ? cached.codes : { ...NO_REGION, subdivisions: [] });
  }
}

/** Usable server addresses from a list or a text of one per line: https only (a page served over https may not ask http). */
export function cleanEndpoints(list) {
  const lines = Array.isArray(list) ? list : String(list || '').split(/[\s,]+/);
  const out = [];
  for (const raw of lines) {
    const v = String(raw || '').trim();
    if (!v) continue;
    let u;
    try { u = new URL(v); } catch { continue; }
    const local = u.hostname === 'localhost' || u.hostname === '127.0.0.1';
    if (u.protocol !== 'https:' && !(u.protocol === 'http:' && local)) continue;
    if (!out.includes(u.href)) out.push(u.href);
  }
  return out;
}

export function elementPoint(e) {
  if (e.type === 'node') return { lat: e.lat, lon: e.lon };
  if (e.center) return { lat: e.center.lat, lon: e.center.lon };
  return null;
}
