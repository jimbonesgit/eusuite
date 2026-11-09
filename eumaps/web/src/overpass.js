// OpenStreetMap via Overpass: the complete base list. The map view is cut
// into fixed tiles (zoom 14 ≈ 2.4 × 1.5 km at mid latitudes); each tile is
// fetched once, cached in IndexedDB for a week, and the view is assembled from
// cached tiles. Several public mirrors are tried in turn with exponential
// backoff, and at most a few tiles go into one request so a slow mirror never
// blocks everything.

import { db } from './db.js';
import { FOOD_AMENITIES, FOOD_SHOPS } from './kinds.js';
import { FoodLayer } from './foodlayer.js';

export { FOOD_AMENITIES, FOOD_SHOPS };

export const DEFAULT_MIRRORS = [
  'https://overpass-api.de/api/interpreter',
  'https://lz4.overpass-api.de/api/interpreter',
  'https://z.overpass-api.de/api/interpreter',
  'https://overpass.kumi.systems/api/interpreter',
  'https://overpass.private.coffee/api/interpreter',
];

const GOOD_MIRROR_KEY = 'eumaps.overpass.good';
const PENALTY_KEY = 'eumaps.overpass.penalty';
/** How long a mirror may stay silent before the next one is asked alongside it. */
const HEDGE_MS = 10000;

export const TILE_ZOOM = 14;
export const TILE_TTL_MS = 7 * 24 * 60 * 60 * 1000;
export const MAX_TILES_PER_VIEW = 20;
const TILES_PER_REQUEST = 4;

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
  const out = [];
  for (let x = x0; x <= x1; x++) for (let y = y0; y <= y1; y++) out.push({ x, y, z, key: tileKey(x, y, z), d: (x - cx) ** 2 + (y - cy) ** 2 });
  out.sort((a, b2) => a.d - b2.d);
  return out;
}

// ── query building ────────────────────────────────────────────────────────
function bboxStr(b) { return `${b.south.toFixed(6)},${b.west.toFixed(6)},${b.north.toFixed(6)},${b.east.toFixed(6)}`; }

export function buildFoodQuery(tiles) {
  const am = `^(${FOOD_AMENITIES.join('|')})$`;
  const sh = `^(${FOOD_SHOPS.join('|')})$`;
  const parts = tiles.map((t) => {
    const bb = bboxStr(tileBounds(t.x, t.y, t.z));
    return `nwr["amenity"~"${am}"](${bb});nwr["shop"~"${sh}"](${bb});`;
  });
  return `[out:json][timeout:60];(${parts.join('')});out center tags meta;`;
}

export function buildAreaQuery(lat, lon) {
  return `[out:json][timeout:20];is_in(${lat.toFixed(5)},${lon.toFixed(5)})->.a;(area.a["ISO3166-1"]["admin_level"="2"];area.a["ISO3166-2"];);out tags;`;
}

// ── fetching with mirror rotation ─────────────────────────────────────────
export class OverpassClient {
  constructor({ mirrors = DEFAULT_MIRRORS, fetchImpl = globalThis.fetch, onStatus = () => {}, layer = null } = {}) {
    this.layer = layer; // a FoodLayer (baked bundles) asked before any mirror, or null
    this.mirrors = [...mirrors];
    this.fetch = (...args) => fetchImpl.call(globalThis, ...args); // fetch must be called on window, never detached
    this.onStatus = onStatus;
    this.penalty = new Map(); // mirror → until timestamp
    // Mirrors set aside stay set aside across a restart: a rate limit (429) is per connection
    // and renews with every request, so knocking again at each launch keeps the door shut.
    try { for (const [m, until] of Object.entries(JSON.parse(localStorage.getItem(PENALTY_KEY) || '{}'))) if (until > Date.now()) this.penalty.set(m, until); } catch { /* storage may be blocked */ }
    this.inflight = new Map(); // tile key → promise
    // The mirror that last answered goes first next time: some networks are refused by
    // one mirror and not another (overpass-api.de refused Jim's whole connection).
    try { const good = localStorage.getItem(GOOD_MIRROR_KEY); if (good && this.mirrors.includes(good)) this.mirrors = [good, ...this.mirrors.filter((m) => m !== good)]; } catch { /* storage may be blocked */ }
  }

  remember(mirror) {
    if (this.mirrors[0] !== mirror) this.mirrors = [mirror, ...this.mirrors.filter((m) => m !== mirror)];
    try { localStorage.setItem(GOOD_MIRROR_KEY, mirror); } catch { /* storage may be blocked */ }
  }

  orderedMirrors() {
    const now = Date.now();
    return this.mirrors.filter((m) => (this.penalty.get(m) || 0) <= now).concat(this.mirrors.filter((m) => (this.penalty.get(m) || 0) > now));
  }

  /**
   * Run a query, hedged across mirrors: the best mirror first; one that fails asks the
   * next at once; one still silent after HEDGE_MS gets the next asked alongside it. The
   * first answer wins and the rest are cancelled. Overpass only adds details (cuisine,
   * hours, diet) to places the map tiles already gave, so nothing waits on it.
   */
  run(query, { signal } = {}) {
    const mirrors = this.orderedMirrors();
    const controllers = [];
    const cancelAll = () => { for (const c of controllers) c.abort(); };
    return new Promise((resolve, reject) => {
      let next = 0, pending = 0, done = false, lastErr = null, hedge = null;
      const finish = (fn, v) => { if (done) return; done = true; clearTimeout(hedge); cancelAll(); fn(v); };
      if (signal) signal.addEventListener('abort', () => finish(reject, new DOMException('aborted', 'AbortError')), { once: true });
      const launch = () => {
        if (done) return;
        clearTimeout(hedge);
        if (next >= mirrors.length) { if (!pending) finish(reject, lastErr || new Error('Overpass unavailable')); return; }
        const mirror = mirrors[next++];
        const ctrl = new AbortController();
        controllers.push(ctrl);
        pending++;
        this.onStatus({ phase: 'request', mirror, attempt: next });
        hedge = setTimeout(launch, HEDGE_MS);
        this.attempt(mirror, query, ctrl).then(
          (json) => { pending--; this.remember(mirror); finish(resolve, json); },
          (e) => {
            pending--;
            if (done) return;
            lastErr = e;
            this.onStatus({ phase: 'retry', mirror, error: String(e.message || e) });
            launch();
          },
        );
      };
      launch();
    });
  }

  /** One request to one mirror. Failures set the mirror aside for a while. */
  async attempt(mirror, query, ctrl) {
    const started = Date.now();
    const timer = setTimeout(() => ctrl.abort(), 60000);
    try {
      const res = await this.fetch(mirror, {
        method: 'POST',
        body: 'data=' + encodeURIComponent(query),
        // A plain form post: any custom header would make the browser send a CORS
        // preflight first, which some mirrors refuse.
        headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
        signal: ctrl.signal,
      });
      if (res.status === 429 || res.status === 504 || res.status === 502) {
        // 429 = this connection asked too often: leave that mirror alone for a good while.
        this.setAside(mirror, res.status === 429 ? 10 * 60000 : 60000);
        throw new Error(`mirror busy (${res.status})`);
      }
      if (!res.ok) throw new Error(`overpass ${res.status}`);
      const json = await res.json();
      if (json.remark && /timed out|runtime error/i.test(json.remark)) throw new Error(json.remark);
      return json;
    } catch (e) {
      // Refused at once (blocked network, dead host) or hung to the timeout: set it aside
      // rather than going back to it for the next tile. Cancelled because another won: not its fault.
      const refused = e instanceof TypeError && Date.now() - started < 5000;
      const hung = e.name === 'AbortError' && Date.now() - started >= 59000;
      if (refused || hung) this.setAside(mirror, refused ? 15 * 60000 : 5 * 60000);
      else if (e.name !== 'AbortError') this.setAside(mirror, 30000);
      throw e;
    } finally {
      clearTimeout(timer);
    }
  }

  setAside(mirror, ms) {
    const until = Date.now() + ms;
    if ((this.penalty.get(mirror) || 0) < until) this.penalty.set(mirror, until);
    try { localStorage.setItem(PENALTY_KEY, JSON.stringify(Object.fromEntries(this.penalty))); } catch { /* storage may be blocked */ }
  }

  /**
   * Load every tile covering `bounds`. Resolves to { elements, tiles, truncated, fromCache, fetched }.
   * Cached tiles come back immediately via `onPartial`, then missing ones are fetched in small batches.
   */
  async loadBounds(bounds, { onPartial = () => {}, force = false, signal } = {}) {
    if (signal?.aborted) throw new DOMException('aborted', 'AbortError');
    const all = tilesForBounds(bounds);
    const layerIdx = this.layer ? await this.layer.load() : null;
    // Baked tiles are free; the cap is for what would have to be asked of Overpass.
    const layered = layerIdx ? all.filter((t) => this.layer.covers(t) !== 'no') : [];
    const askable = all.filter((t) => !layered.includes(t));
    const truncated = askable.length > MAX_TILES_PER_VIEW;
    const tiles = [...layered, ...(truncated ? askable.slice(0, MAX_TILES_PER_VIEW) : askable)];
    const cached = await db.getMany('tiles', tiles.map((t) => t.key));
    const now = Date.now();
    const fresh = [], missing = [];
    for (const t of tiles) {
      const c = cached.get(t.key);
      const inLayer = layerIdx && this.layer.covers(t) !== 'no';
      // A tile from the layer is fresh while the bake it came from is the current one.
      const ok = c && !force && (inLayer ? c.baked === layerIdx.baked : now - c.fetchedAt < TILE_TTL_MS);
      if (ok) fresh.push({ tile: t, data: c });
      else missing.push(t);
    }
    const byId = new Map();
    const absorb = (els) => { for (const e of els) byId.set(`${e.type[0]}${e.id}`, e); };
    for (const f of fresh) absorb(f.data.elements);
    let oldest = fresh.length ? Math.min(...fresh.map((f) => f.data.fetchedAt)) : null;
    let baked = fresh.map((f) => f.data.baked).filter(Boolean).sort()[0] || null;
    if (fresh.length) onPartial({ elements: [...byId.values()], pending: missing.length, oldest, baked });
    // The layer first: whole bundles, cut into tiles and cached like any other.
    const fromLayer = layerIdx ? missing.filter((t) => this.layer.covers(t) !== 'no') : [];
    if (fromLayer.length) {
      const bundles = new Map();
      for (const t of fromLayer) { const b = FoodLayer.bundleOf(t); if (!bundles.has(b.key)) bundles.set(b.key, []); bundles.get(b.key).push(t); }
      const settled = await Promise.allSettled([...bundles.keys()].map((k) => (this.layer.covers(bundles.get(k)[0]) === 'yes' ? this.layer.bundle(k) : Promise.resolve([]))));
      if (signal?.aborted) throw new DOMException('aborted', 'AbortError');
      const fetchedAt = Date.now();
      const perTile = new Map(fromLayer.map((t) => [t.key, []]));
      let gotAny = false;
      [...bundles.keys()].forEach((k, i) => {
        const r = settled[i];
        if (r.status !== 'fulfilled') return; // unreachable right now: Overpass may still answer for these
        gotAny = true;
        for (const e of r.value) {
          const p = elementPoint(e);
          if (!p) continue;
          const tk = tileKey(lonToX(p.lon, TILE_ZOOM), latToY(p.lat, TILE_ZOOM));
          if (perTile.has(tk)) perTile.get(tk).push(e);
        }
        for (const t of bundles.get(k)) { absorb(perTile.get(t.key)); }
        db.setMany('tiles', bundles.get(k).map((t) => [t.key, { fetchedAt, baked: layerIdx.baked, elements: perTile.get(t.key) }])).catch(() => {});
      });
      const got = new Set([...bundles.keys()].filter((k, i) => settled[i].status === 'fulfilled').flatMap((k) => bundles.get(k).map((t) => t.key)));
      for (let i = missing.length - 1; i >= 0; i--) if (got.has(missing[i].key)) missing.splice(i, 1);
      if (gotAny) { baked = baked ? [baked, layerIdx.baked].sort()[0] : layerIdx.baked; onPartial({ elements: [...byId.values()], pending: missing.length, oldest, baked }); }
    }
    let fetched = 0;
    for (let i = 0; i < missing.length; i += TILES_PER_REQUEST) {
      if (signal?.aborted) throw new DOMException('aborted', 'AbortError');
      const batch = missing.slice(i, i + TILES_PER_REQUEST);
      const json = await this.run(buildFoodQuery(batch), { signal });
      const fetchedAt = Date.now();
      // Assign each element to the tile its centre falls in, so each tile caches its own.
      const perTile = new Map(batch.map((t) => [t.key, []]));
      for (const e of json.elements || []) {
        const p = elementPoint(e);
        if (!p) continue;
        const k = tileKey(lonToX(p.lon, TILE_ZOOM), latToY(p.lat, TILE_ZOOM));
        if (perTile.has(k)) perTile.get(k).push(e);
        else perTile.set(k, [e]); // ways whose centre is just outside: still keep under their own tile
      }
      await db.setMany('tiles', [...perTile].map(([k, els]) => [k, { fetchedAt, elements: els }]));
      absorb(json.elements || []);
      fetched += batch.length;
      onPartial({ elements: [...byId.values()], pending: missing.length - fetched, oldest, baked });
    }
    return { elements: [...byId.values()], tiles: tiles.length, truncated, fromCache: fresh.length, fetched, oldest, baked };
  }

  /**
   * Country / subdivision ISO codes for a point, cached per 0.25° cell for 90 days.
   * Returns { country: 'DE', subdivision: 'DE-SN', countryName, subdivisionName,
   * subdivisions: [{ code, name, level }] } — every ISO3166-2 area the point is in,
   * broadest first (a state, then a county: Cornwall's GB-CON under GB-ENG), so a
   * regional cuisine can be local at whichever level it names. `subdivision` stays
   * the broadest one.
   */
  async areaCodes(lat, lon) {
    const key = `${(Math.floor(lat * 4) / 4).toFixed(2)},${(Math.floor(lon * 4) / 4).toFixed(2)}`;
    const cached = await db.get('areas', key);
    // Entries cached before every level was kept lack `subdivisions`; look again for those.
    if (cached && cached.codes?.subdivisions && Date.now() - cached.fetchedAt < 90 * 24 * 3600 * 1000) return cached.codes;
    let codes = null;
    try { codes = await nominatimArea(lat, lon, this.fetch); } catch { /* fall back to Overpass */ }
    if (!codes?.country) {
      try { codes = await this.overpassArea(lat, lon); } catch { codes = null; }
    }
    if (!codes?.country) return cached?.codes || { country: null, subdivision: null, subdivisions: [] };
    await db.set('areas', key, { fetchedAt: Date.now(), codes });
    return codes;
  }

  async overpassArea(lat, lon) {
    const json = await this.run(buildAreaQuery(lat, lon));
    const codes = { country: null, subdivision: null, countryName: null, subdivisionName: null, subdivisions: [] };
    for (const el of json.elements || []) {
      const t = el.tags || {};
      if (t['ISO3166-1'] && t.admin_level === '2') { codes.country = t['ISO3166-1'].toUpperCase(); codes.countryName = t['name:en'] || t.name; }
      if (t['ISO3166-2']) {
        const code = t['ISO3166-2'].toUpperCase();
        if (!codes.subdivisions.some((x) => x.code === code)) codes.subdivisions.push({ code, name: t['name:en'] || t.name, level: +(t.admin_level || 99) });
      }
    }
    return finishCodes(codes);
  }
}

function finishCodes(codes) {
  codes.subdivisions.sort((a, b) => a.level - b.level);
  if (codes.subdivisions.length) { codes.subdivision = codes.subdivisions[0].code; codes.subdivisionName = codes.subdivisions[0].name; }
  if (!codes.country && codes.subdivision) codes.country = codes.subdivision.split('-')[0];
  return codes;
}

// Names Nominatim gives each administrative level, broadest first.
const LEVEL_NAMES = { 3: ['region', 'state'], 4: ['state', 'province', 'region'], 5: ['state_district', 'region', 'province'], 6: ['county', 'state_district', 'province'], 7: ['municipality', 'county'], 8: ['city', 'town', 'municipality'] };

/**
 * Country and subdivision codes from Nominatim's reverse geocoder: one fast request
 * (a cell is looked up once per 90 days), and it answers where Overpass is refused.
 * Its address carries "ISO3166-2-lvl4": "NG-CR" and friends for every level it knows.
 */
export async function nominatimArea(lat, lon, fetchImpl = globalThis.fetch) {
  const url = `https://nominatim.openstreetmap.org/reverse?format=jsonv2&zoom=10&addressdetails=1&accept-language=en&lat=${lat.toFixed(4)}&lon=${lon.toFixed(4)}`;
  const ctrl = new AbortController();
  const timer = setTimeout(() => ctrl.abort(), 15000);
  try {
    const res = await fetchImpl(url, { signal: ctrl.signal });
    if (!res.ok) throw new Error(`nominatim ${res.status}`);
    return codesFromNominatim(await res.json());
  } finally { clearTimeout(timer); }
}

export function codesFromNominatim(json) {
  const a = json?.address || {};
  const codes = { country: a.country_code ? a.country_code.toUpperCase() : null, countryName: a.country || null, subdivision: null, subdivisionName: null, subdivisions: [] };
  for (const [k, v] of Object.entries(a)) {
    const m = /^ISO3166-2-lvl(\d+)$/.exec(k);
    if (!m || !v) continue;
    const level = +m[1];
    const name = (LEVEL_NAMES[level] || []).map((n) => a[n]).find(Boolean) || v;
    codes.subdivisions.push({ code: v.toUpperCase(), name, level });
  }
  return finishCodes(codes);
}

export function elementPoint(e) {
  if (e.type === 'node') return { lat: e.lat, lon: e.lon };
  if (e.center) return { lat: e.center.lat, lon: e.center.lon };
  return null;
}
