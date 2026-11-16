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

export class FoodLayer {
  constructor({ baseUrl, fetchImpl = globalThis.fetch }) {
    this.baseUrl = baseUrl.replace(/\/?$/, '/');
    this.fetch = (...args) => fetchImpl.call(globalThis, ...args);
    this.indexPromise = null;
    this.index = null;
    this.bundles = new Map(); // "x/y" → promise of elements
    this.insideMemo = new Map(); // z14 tile key → inside a baked boundary?
  }

  /** The index, fetched once per session (null when the layer is unreachable). */
  load() {
    if (!this.indexPromise) {
      this.indexPromise = this.fetch(`${this.baseUrl}index.json`, { cache: 'no-cache' })
        .then((r) => (r.ok ? r.json() : null))
        .then((idx) => { this.index = idx && idx.format === 1 && Array.isArray(idx.tiles) ? { ...idx, tileSet: new Set(idx.tiles) } : null; return this.index; })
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

  /** The IANA timezone of the ground a z14 tile is on, when the bake named it. */
  tzFor(tile) {
    const idx = this.index;
    if (!idx) return null;
    if (idx.tz) return this.covers(tile) === 'no' ? null : idx.tz;
    if (!idx.tzByTile) return null;
    const i = idx.tzByTile[FoodLayer.bundleOf(tile).key];
    return i === undefined ? null : idx.zones[i];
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
