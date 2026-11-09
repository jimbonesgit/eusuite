// The baked food layer: OpenStreetMap food places pre-cut into z12 bundles by
// bake/bake.py and served as static files. Where it covers, a city loads in one
// quick download and Overpass is never asked; outside its coverage Overpass
// works as before. The layer is a folder: <base>/index.json + <base>/12/<x>/<y>.json.

const BUNDLE_ZOOM = 12;

export class FoodLayer {
  constructor({ baseUrl, fetchImpl = globalThis.fetch }) {
    this.baseUrl = baseUrl.replace(/\/?$/, '/');
    this.fetch = (...args) => fetchImpl.call(globalThis, ...args);
    this.indexPromise = null;
    this.index = null;
    this.bundles = new Map(); // "x/y" → promise of elements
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
    if (idx.tileSet.has(b.key)) return 'yes';
    const bb = idx.bbox;
    if (!bb) return 'no';
    // The tile's centre inside the baked bounding box → the bake saw this ground and found nothing.
    const n = 2 ** tile.z;
    const lon = ((tile.x + 0.5) / n) * 360 - 180;
    const lat = (Math.atan(Math.sinh(Math.PI * (1 - (2 * (tile.y + 0.5)) / n))) * 180) / Math.PI;
    return lat >= bb[0] && lat <= bb[2] && lon >= bb[1] && lon <= bb[3] ? 'empty' : 'no';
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
