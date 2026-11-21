// The baked food layer: OpenStreetMap food places pre-cut into z12 bundles by
// bake/bake.py and served as static files. Where it covers, a city loads in one
// quick download and Overpass is never asked; outside its coverage Overpass
// works as before. The layer is a folder: <base>/index.json + <base>/12/<x>/<y>.json.

const BUNDLE_ZOOM = 12;

/** Is a point inside a ring of [lon, lat] corners? (Ray casting.) */
function inRing(lon, lat, ring) {
  let inside = false;
  for (let i = 0, j = ring.length - 1; i < ring.length; j = i++) {
    const [xi, yi] = ring[i], [xj, yj] = ring[j];
    if ((yi > lat) !== (yj > lat) && lon < ((xj - xi) * (lat - yi)) / (yj - yi) + xi) inside = !inside;
  }
  return inside;
}

function tileAt(lat, lon, z) {
  const n = 2 ** z, r = (lat * Math.PI) / 180;
  return { z, x: Math.floor(((lon + 180) / 360) * n), y: Math.floor(((1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2) * n) };
}

/**
 * The public host's layer (Jim, 2026-11-21: "https://jimbonesgit.github.io/eumaps-layer/" — never
 * the private account): what an empty "Food layer address" means beside the layer bundled with the
 * app. Published by hand (docs/HOSTING.md §4); until it is, asking it simply finds nothing.
 */
export const HOSTED_LAYER = 'https://jimbonesgit.github.io/eumaps-layer/food/';
/** The hosted index is waited for this long before the bundled layer is used alone (ms). */
const HOSTED_WAIT_MS = 6000;

export class FoodLayer {
  /**
   * baseUrl: the layer. hostedUrl (optional): a second address tried beside it — the one whose
   * index is NEWER is used (the bundled one on a tie or when the host does not answer), so a phone
   * with no connection keeps the layer it carries and a published newer bake wins once it is there.
   */
  constructor({ baseUrl, hostedUrl = '', fetchImpl = globalThis.fetch, hostedWaitMs = HOSTED_WAIT_MS }) {
    this.baseUrl = baseUrl.replace(/\/?$/, '/');
    this.hostedUrl = hostedUrl ? hostedUrl.replace(/\/?$/, '/') : '';
    this.hostedWaitMs = hostedWaitMs;
    this.fetch = (...args) => fetchImpl.call(globalThis, ...args);
    this.indexPromise = null;
    this.index = null;
    this.bundles = new Map(); // "x/y" → promise of elements
    this.insideMemo = new Map(); // z14 tile key → inside a baked boundary?
    this.general = new Map();    // "x/y" → promise of the bundle's other kinds of place
    this.namesPromise = null;    // the gazetteer (names/places.json)
    this.streets = new Map();    // first letter → promise of that shard of street names
  }

  /** The index, fetched once per session (null when the layer is unreachable). */
  load() {
    if (!this.indexPromise) {
      const read = (base, ms = 0) => {
        const ctrl = ms && typeof AbortController !== 'undefined' ? new AbortController() : null;
        const timer = ctrl ? setTimeout(() => ctrl.abort(), ms) : null;
        return this.fetch(`${base}index.json`, { cache: 'no-cache', ...(ctrl ? { signal: ctrl.signal } : {}) })
          .then((r) => (r.ok ? r.json() : null))
          .then((idx) => (idx && idx.format === 1 && Array.isArray(idx.tiles) ? idx : null))
          .catch(() => null)
          .finally(() => { if (timer) clearTimeout(timer); });
      };
      const hosted = this.hostedUrl && this.hostedUrl !== this.baseUrl ? read(this.hostedUrl, this.hostedWaitMs) : Promise.resolve(null);
      this.indexPromise = Promise.all([read(this.baseUrl), hosted])
        .then(([own, far]) => {
          // The newer bake wins; the bundled one on a tie (no download for its bundles).
          let idx = own;
          if (far && (!own || String(far.baked || '') > String(own.baked || ''))) { idx = far; this.baseUrl = this.hostedUrl; }
          this.index = idx ? { ...idx, tileSet: new Set(idx.tiles), generalSet: Array.isArray(idx.general?.tiles) ? new Set(idx.general.tiles) : null } : null;
          return this.index;
        })
        .catch(() => { this.index = null; return null; });
    }
    return this.indexPromise;
  }

  /** Which bundle a z14 tile falls in. */
  static bundleOf(tile) {
    const shift = tile.z - BUNDLE_ZOOM;
    return { x: tile.x >> shift, y: tile.y >> shift, key: `${tile.x >> shift}/${tile.y >> shift}` };
  }

  /**
   * 'yes' = a bundle exists for this tile; 'empty' = inside the baked area but no food
   * place there; 'no' = outside the layer's coverage (ask Overpass).
   */
  covers(tile) {
    const idx = this.index;
    if (!idx) return 'no';
    const b = FoodLayer.bundleOf(tile);
    // The extracts' own boundaries, when the bake carried them: exact to the tile. A bundle
    // can reach across a border river (Windsor's holds downtown Detroit's ground); only tiles
    // inside a boundary are the bake's to answer for.
    if (idx.polys) {
      const k = `${tile.z}/${tile.x}/${tile.y}`;
      let inside = this.insideMemo.get(k);
      if (inside === undefined) {
        const n = 2 ** tile.z;
        const lon = ((tile.x + 0.5) / n) * 360 - 180;
        const lat = (Math.atan(Math.sinh(Math.PI * (1 - (2 * (tile.y + 0.5)) / n))) * 180) / Math.PI;
        inside = idx.polys.some((ring) => inRing(lon, lat, ring));
        this.insideMemo.set(k, inside);
      }
      return !inside ? 'no' : idx.tileSet.has(b.key) ? 'yes' : 'empty';
    }
    if (idx.tileSet.has(b.key)) return 'yes';
    // The bake's own record of the ground it saw (z10 tile → mask of its z12 children).
    if (idx.seen) {
      const mask = idx.seen[`${b.x >> 2}/${b.y >> 2}`] || 0;
      return mask & (1 << ((b.y & 3) * 4 + (b.x & 3))) ? 'empty' : 'no';
    }
    const bb = idx.bbox; // bakes from before `seen`
    if (!bb) return 'no';
    // The tile's centre inside the baked bounding box → the bake saw this ground and found nothing.
    const n = 2 ** tile.z;
    const lon = ((tile.x + 0.5) / n) * 360 - 180;
    const lat = (Math.atan(Math.sinh(Math.PI * (1 - (2 * (tile.y + 0.5)) / n))) * 180) / Math.PI;
    return lat >= bb[0] && lat <= bb[2] && lon >= bb[1] && lon <= bb[3] ? 'empty' : 'no';
  }

  /**
   * The country and region a point is in, when the bake recorded its extracts' regions
   * (bake.py --region): index.regions = [{ country, subdivisions: [{ code, name, level }], polys: [index into polys] }].
   * Exact (the extract's own boundary) and on the device. null outside them, or for a bake without the record.
   */
  regionAt(lat, lon) {
    const idx = this.index;
    if (!idx || !Array.isArray(idx.regions)) return null;
    for (const r of idx.regions) {
      if (!r?.country) continue;
      const inside = Array.isArray(r.polys) && idx.polys ? r.polys.some((i) => idx.polys[i] && inRing(lon, lat, idx.polys[i]))
        // A bake without boundaries: its one region is wherever it has ground.
        : idx.regions.length === 1 && this.covers(tileAt(lat, lon, 14)) !== 'no';
      if (!inside) continue;
      const subdivisions = (r.subdivisions || []).filter((x) => x?.code).map((x) => ({ code: x.code, name: x.name || x.code, level: x.level || 4 })).sort((x, y) => x.level - y.level);
      return { country: r.country, countryName: r.countryName || null, subdivision: subdivisions[0]?.code || null, subdivisionName: subdivisions[0]?.name || null, subdivisions };
    }
    return null;
  }

  /** The IANA timezone of the ground a z14 tile is on, when the bake named it. */
  tzFor(tile) {
    const idx = this.index;
    if (!idx) return null;
    if (idx.tz) return this.covers(tile) === 'no' ? null : idx.tz;
    if (!idx.tzByTile) return null;
    const i = idx.tzByTile[FoodLayer.bundleOf(tile).key];
    return i === undefined ? null : idx.zones[i];
  }

  /**
   * The bake's OTHER kinds of place (pharmacies, stations, museums … — web/data/kinds.json) for a
   * tile: 'yes' = a bundle holds them, 'empty' = baked ground with none, 'no' = not baked here
   * (or a bake from before there were any): ask live.
   */
  coversGeneral(tile) {
    if (!this.index?.generalSet || this.covers(tile) === 'no') return 'no';
    return this.index.generalSet.has(FoodLayer.bundleOf(tile).key) ? 'yes' : 'empty';
  }

  /** The other kinds of place in one bundle, in Overpass's element shape (the bake writes [key, lat, lon, tags]). */
  generalBundle(key) {
    if (!this.general.has(key)) {
      this.general.set(key, this.fetch(`${this.baseUrl}places/${BUNDLE_ZOOM}/${key}.json`)
        .then((r) => { if (r.status === 404) return []; if (!r.ok) throw new Error(`places layer ${r.status}`); return r.json(); })
        .then((rows) => rows.map(([k, lat, lon, tags]) => {
          const type = { n: 'node', w: 'way', r: 'relation' }[k[0]], id = +k.slice(1);
          return type === 'node' ? { type, id, lat, lon, tags } : { type, id, center: { lat, lon }, tags };
        }))
        .catch((e) => { this.general.delete(key); throw e; }));
    }
    return this.general.get(key);
  }

  /** The gazetteer baked beside the layer: { places, features, streets: [letters] }, or null where there is none. */
  names() {
    if (!this.namesPromise) {
      this.namesPromise = this.load().then((idx) => (idx?.general?.names ? this.fetch(`${this.baseUrl}names/places.json`).then((r) => (r.ok ? r.json() : null)) : null)).catch(() => null);
    }
    return this.namesPromise;
  }

  /** One shard of the baked street names ([[name, lat, lon, locality index, town index], …]); [] when absent. */
  streetShard(letter) {
    if (!this.streets.has(letter)) {
      this.streets.set(letter, this.fetch(`${this.baseUrl}names/s/${letter}.json`).then((r) => (r.ok ? r.json() : [])).catch(() => { this.streets.delete(letter); return []; }));
    }
    return this.streets.get(letter);
  }

  /** Elements of one bundle (fetched once per session). */
  bundle(key) {
    if (!this.bundles.has(key)) {
      this.bundles.set(key, this.fetch(`${this.baseUrl}${BUNDLE_ZOOM}/${key}.json`)
        .then((r) => { if (r.status === 404) return []; if (!r.ok) throw new Error(`food layer ${r.status}`); return r.json(); })
        .then((j) => (Array.isArray(j) ? j : j.elements || []))
        .catch((e) => { this.bundles.delete(key); throw e; }));
    }
    return this.bundles.get(key);
  }
}
