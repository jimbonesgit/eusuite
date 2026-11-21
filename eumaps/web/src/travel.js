// The minutes behind the list: which source answers for each place, and when a sweep runs.
//
// main.js tells it, on every search run, where the minutes are measured FROM, over which
// searched area, in which mode, and for which places. It answers at once with what it has
// (a measured time, else an estimate) and — where a baked street network covers the origin
// — sweeps in the background and calls `onChange` when measured minutes have landed. It
// never asks a server: that happens in main.js, on a tap (route.js RouteServices), and the
// answers are handed in with `setServerTimes`.
//
// No DOM in here.

import { ROUTE, estimate, toMinutes, bundlesFor, GraphIndex, Sweeper } from './route.js';
import { TransitClient } from './transit/engine.js';

export class Travel {
  constructor({ onChange = () => {}, sweeper = null, transit = null, transitRead, fetchImpl, cfg = ROUTE, delayMs = 120, now = () => Date.now() } = {}) {
    this.onChange = onChange;
    this.cfg = cfg;
    this.fetchImpl = fetchImpl;
    this.sweeper = sweeper || new Sweeper(fetchImpl ? { fetchImpl } : {});
    // Transit: the city timetables kept on this device (transit/shelf.js — downloaded per city on a
    // person's tap, never bundled), planned in their own worker. main.js hands the shelf's list in.
    this.transit = transit || new TransitClient(transitRead ? { read: transitRead } : {});
    this.cities = []; this.now = now;
    this.delayMs = delayMs;
    this.graph = null;        // GraphIndex of the food layer in use
    this.base = '';
    this.key = '';            // mode | origin: what the measured times below belong to
    this.origin = null; this.area = null; this.mode = 'walk';
    this.graphTimes = new Map();  // place key → { min, m, src: 'graph' }
    this.serverTimes = new Map(); // place key → { min, m, src: 'server' }
    this.tried = new Set();       // place keys the graph had no answer for (not asked again)
    this.other = new Map();       // "mode|place key" → the other mode's time, for an open card
    this.timer = null; this.token = 0; this.busy = false;
  }

  /** The food layer changed (start, or its address in Settings): look for a graph beside it. */
  setLayer(baseUrl) {
    this.base = new URL(`${baseUrl.replace(/\/?$/, '/')}graph/`, globalThis.location?.href || 'http://localhost/').href;
    this.graph = new GraphIndex({ baseUrl, ...(this.fetchImpl ? { fetchImpl: this.fetchImpl } : {}) });
    this.forget();
    return this.graph.load().then((idx) => { if (idx) this.onChange('index'); return idx; });
  }

  /** The city timetables on this device changed (start, a download, a removal). */
  setCities(cities) {
    const sig = (l) => (l || []).map((c) => c.key).join('|');
    const same = sig(cities) === sig(this.cities);
    this.cities = [...(cities || [])]; // the records (kept, keep up to date, last here) are always the newest
    if (same) return; // the same files: the minutes stand
    this.forget();
    this.onChange('transit-index');
  }

  forget() { this.key = ''; this.graphTimes.clear(); this.serverTimes.clear(); this.tried.clear(); this.other.clear(); this.token++; }

  /** The graph bundles a sweep from the current origin needs, or null where there is no street network. */
  bundles(mode = this.mode, origin = this.origin) {
    if (!this.graph?.index || !origin) return null;
    const keys = bundlesFor(origin, this.area, (k) => this.graph.covers(k), this.cfg, mode);
    return keys && keys.length ? keys : null;
  }

  /** The baked city whose timetable covers a point (≈ 2 km beyond its stops), or null. */
  cityAt(p) {
    if (!p) return null;
    const g = 0.02;
    return this.cities.find((c) => p.lon >= c.bbox[0] - g && p.lon <= c.bbox[2] + g && p.lat >= c.bbox[1] - g && p.lat <= c.bbox[3] + g) || null;
  }

  /** Can minutes by transit be worked out here (a timetable covers where they are measured from)? */
  get transitHere() { return !!this.cityAt(this.origin); }

  /** Is a street network on this device for where the minutes are measured from? */
  get onDevice() { return !!this.bundles(); }

  /**
   * A search run: where from, over what, how, and for which places. Starts a sweep when
   * there are places the graph has not been asked about. Cheap to call again and again.
   */
  update({ origin, area, mode = 'walk', places = [] }) {
    const key = origin ? `${mode}|${origin.lat.toFixed(5)},${origin.lon.toFixed(5)}` : '';
    if (key !== this.key) { this.forget(); this.key = key; }
    this.origin = origin || null; this.area = area || null; this.mode = mode;
    if (mode === 'transit') {
      if (!origin || !this.cityAt(origin)) return;
      const want = places.filter((p) => !this.graphTimes.has(p.key) && !this.tried.has(p.key));
      if (!want.length) return;
      clearTimeout(this.timer);
      const token = this.token;
      this.timer = setTimeout(() => this.measureTransit(want, token), this.delayMs);
      return;
    }
    if (!origin || !this.bundles()) return;
    const want = places.filter((p) => !this.graphTimes.has(p.key) && !this.tried.has(p.key));
    if (!want.length) return;
    clearTimeout(this.timer);
    const token = this.token;
    this.timer = setTimeout(() => this.measure(want, token), this.delayMs);
  }

  /** Minutes by transit from the origin to these places, leaving now, from the timetable on this device. */
  async measureTransit(places, token) {
    const targets = new Float64Array(places.length * 2);
    places.forEach((p, i) => { targets[2 * i] = p.lat; targets[2 * i + 1] = p.lon; });
    this.busy = true;
    let r = null;
    try { r = await this.transit.many({ cities: this.cities, from: { lat: this.origin.lat, lon: this.origin.lon }, at: this.now(), targets }); } catch { r = null; }
    this.busy = false;
    if (token !== this.token || !r) return;
    let fresh = 0;
    places.forEach((p, i) => {
      if (r.ok && !Number.isNaN(r.seconds[i])) { this.graphTimes.set(p.key, { min: toMinutes(r.seconds[i]), m: null, src: 'transit' }); fresh++; }
      else this.tried.add(p.key);
    });
    if (fresh) this.onChange('times');
  }

  async measure(places, token) {
    const keys = this.bundles();
    if (!keys || token !== this.token) return;
    const targets = new Float64Array(places.length * 2);
    places.forEach((p, i) => { targets[2 * i] = p.lon; targets[2 * i + 1] = p.lat; });
    this.busy = true;
    let r = null;
    try { r = await this.sweeper.times({ base: this.base, keys, origin: this.origin, mode: this.mode, targets, maxS: this.cfg.maxMinutes * 60 }); }
    catch { r = null; } // a bundle that would not load: the estimates stand, and the next search tries again
    this.busy = false;
    if (token !== this.token) return;
    if (!r) return;
    let fresh = 0;
    places.forEach((p, i) => {
      if (r.ok && !Number.isNaN(r.seconds[i])) { this.graphTimes.set(p.key, { min: toMinutes(r.seconds[i]), m: r.metres[i], src: 'graph' }); fresh++; }
      else this.tried.add(p.key);
    });
    if (fresh) this.onChange('times');
  }

  /** Minutes to a place, right now: measured on the device, else by the server asked, else estimated. */
  lookup(place, distanceM) {
    return this.graphTimes.get(place.key) || this.serverTimes.get(place.key) || estimate(distanceM, this.mode === 'transit' ? 'walk' : this.mode, this.cfg);
  }

  /** Times a routing server gave (main.js asked, on a tap): Map(place key → { s, m }). */
  setServerTimes(times) {
    let fresh = 0;
    for (const [k, v] of times) { if (!this.serverTimes.has(k)) fresh++; this.serverTimes.set(k, { min: toMinutes(v.s), m: v.m, src: 'server' }); }
    if (fresh) this.onChange('server');
    return fresh;
  }

  /** How a list of results got their minutes: { measured, server, estimated }. */
  stats(results) {
    const n = { measured: 0, server: 0, estimated: 0 };
    for (const r of results) { const s = r.travel?.src; if (s === 'graph' || s === 'transit') n.measured++; else if (s === 'server') n.server++; else if (s) n.estimated++; }
    return n;
  }

  /**
   * Both modes for one place (the open card): the list's mode from what the list has, the
   * other from its own sweep where a graph is here (else its estimate). Answers at once;
   * `onChange` fires when a measured time arrives.
   */
  both(place, distanceM) {
    const out = {};
    if (this.mode === 'transit' && this.graphTimes.has(place.key)) out.transit = this.graphTimes.get(place.key);
    for (const mode of ['walk', 'bike']) {
      // The list's own mode: what the list already has (a place that is not on the list — a marked spot — is measured like the other mode).
      const listed = mode === this.mode ? this.graphTimes.get(place.key) || this.serverTimes.get(place.key) : null;
      if (listed) { out[mode] = listed; continue; }
      const id = `${mode}|${place.key}`;
      const known = this.other.get(id);
      if (known && known !== 'pending') { out[mode] = known; continue; }
      out[mode] = estimate(distanceM, mode, this.cfg);
      const keys = this.bundles(mode);
      if (!keys || known === 'pending') continue;
      this.other.set(id, 'pending');
      const token = this.token;
      this.sweeper.times({ base: this.base, keys, origin: this.origin, mode, targets: new Float64Array([place.lon, place.lat]), maxS: this.cfg.maxMinutes * 60 })
        .then((r) => {
          if (token !== this.token) return;
          if (r.ok && !Number.isNaN(r.seconds[0])) { this.other.set(id, { min: toMinutes(r.seconds[0]), m: r.metres[0], src: 'graph' }); this.onChange('card'); }
          else this.other.set(id, estimate(distanceM, mode, this.cfg));
        })
        .catch(() => { if (token === this.token) this.other.delete(id); });
    }
    return out;
  }

  /** The way to one place from the street network on this device → route | null (no network here, or no way). */
  async routeLocal(place, mode = this.mode, origin = this.origin) {
    const keys = this.bundles(mode, origin);
    if (!keys) return null;
    try {
      const r = await this.sweeper.route({ base: this.base, keys, origin, mode, target: { lon: place.lon, lat: place.lat }, maxS: this.cfg.maxMinutes * 60 });
      return r.ok ? { seconds: r.seconds, metres: r.metres, coords: r.coords, steps: r.steps, src: 'graph', mode } : null;
    } catch { return null; }
  }
}
