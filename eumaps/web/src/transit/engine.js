// The baked timetables on this device: which cities there are (<food layer>/transit/index.json),
// loading the one that covers a journey, and asking the router. One engine lives in the
// transit worker (worker.js); `TransitClient` talks to it and falls back to running the same
// engine in the page when a worker will not start. Nothing here asks any server.

import { Timetable, decodeTimetable, gunzipBytes } from './timetable.js';
import { plan, reachMany, TRANSIT } from './raptor.js';

export class TransitEngine {
  constructor({ fetchImpl = globalThis.fetch } = {}) {
    this.fetch = (...a) => fetchImpl.call(globalThis, ...a);
    this.indexes = new Map();   // base → Promise<index | null>
    this.tables = new Map();    // base + file → Promise<Timetable>
    this.stats = { loads: 0, loadMs: 0 };
  }

  /** The cities baked beside the food layer at `base` (…/transit/), or null where there are none. */
  index({ base }) {
    if (!this.indexes.has(base)) {
      this.indexes.set(base, this.fetch(`${base}index.json`, { cache: 'no-cache' })
        .then((r) => (r.ok ? r.json() : null))
        .then((j) => (j && j.format === 1 && Array.isArray(j.cities) ? j : null))
        .catch(() => null));
    }
    return this.indexes.get(base);
  }

  /** The city whose box holds all the points (nearest box middle first), or null. */
  async cityFor(base, points) {
    const idx = await this.index({ base });
    if (!idx) return null;
    const g = 0.02;
    const inBox = (c, p) => p.lon >= c.bbox[0] - g && p.lon <= c.bbox[2] + g && p.lat >= c.bbox[1] - g && p.lat <= c.bbox[3] + g;
    return idx.cities.find((c) => points.every((p) => inBox(c, p))) || null;
  }

  table(base, city) {
    const key = base + city.file;
    if (!this.tables.has(key)) {
      const t0 = Date.now();
      const p = this.fetch(`${base}${city.file}`)
        .then((r) => { if (!r.ok) throw new Error(`timetable ${city.file}: HTTP ${r.status}`); return r.arrayBuffer(); })
        .then(gunzipBytes)
        .then((u) => { const tt = new Timetable(decodeTimetable(u)); this.stats.loads++; this.stats.loadMs = Date.now() - t0; return tt; });
      p.catch(() => this.tables.delete(key));
      this.tables.set(key, p);
    }
    return this.tables.get(key);
  }

  /** What a person is told about a city: its name, the window, the credits. */
  static about(city) {
    return { id: city.id, name: city.name, start: city.start, days: city.days, baked: city.baked, tz: city.tz, sources: city.sources || [] };
  }

  /** Journeys from a point to a point → { ok, city, journeys, walk, outside, window, ms } | { ok: false, why: 'none' }. */
  async plan({ base, from, to, at, arriveBy = false, runs }) {
    const city = await this.cityFor(base, [from, to]);
    if (!city) return { ok: false, why: 'none' };
    const tt = await this.table(base, city);
    const t0 = Date.now();
    const r = plan(tt, { from, to, at, arriveBy, ...(runs ? { runs } : {}) });
    return { ok: true, city: TransitEngine.about(city), ...r, ms: Date.now() - t0 };
  }

  /** Seconds by transit to many places, leaving at `at` → { ok, seconds, city } | { ok: false, why }. */
  async many({ base, from, at, targets }) {
    const city = await this.cityFor(base, [from]);
    if (!city) return { ok: false, why: 'none', seconds: new Float32Array(0) };
    const tt = await this.table(base, city);
    if (!tt.covers(from.lat, from.lon)) return { ok: false, why: 'none', seconds: new Float32Array(0) };
    const t0 = Date.now();
    const seconds = reachMany(tt, from, at, targets instanceof Float64Array ? targets : Float64Array.from(targets));
    return { ok: true, seconds, city: TransitEngine.about(city), ms: Date.now() - t0 };
  }
}

export { TRANSIT };

/** The page's side: one worker, messages in turn; the same engine in the page when no worker will run. */
export class TransitClient {
  constructor({ workerUrl = new URL('./worker.js', import.meta.url), useWorker = true, fetchImpl } = {}) {
    this.pending = new Map(); this.seq = 0; this.patienceMs = 30000;
    this.local = null; this.fetchImpl = fetchImpl; this.worker = null;
    if (useWorker && typeof Worker !== 'undefined' && !fetchImpl) {
      try {
        this.worker = new Worker(workerUrl, { type: 'module' });
        this.worker.onmessage = (ev) => { const p = this.pending.get(ev.data.id); if (!p) return; this.pending.delete(ev.data.id); if (ev.data.error) p.reject(new Error(ev.data.error)); else p.resolve(ev.data.result); };
        this.worker.onerror = () => this.fallBack();
      } catch { this.worker = null; }
    }
  }
  fallBack() {
    const waiting = [...this.pending.values()];
    this.pending.clear();
    try { this.worker?.terminate(); } catch { /* gone */ }
    this.worker = null;
    for (const p of waiting) this.run(p.type, p.q).then(p.resolve, p.reject);
  }
  run(type, q) {
    if (this.worker) {
      return new Promise((resolve, reject) => {
        const id = ++this.seq;
        this.pending.set(id, { resolve, reject, type, q });
        this.worker.postMessage({ id, type, q });
        setTimeout(() => { if (this.pending.has(id)) this.fallBack(); }, this.patienceMs);
      });
    }
    if (!this.local) this.local = new TransitEngine(this.fetchImpl ? { fetchImpl: this.fetchImpl } : {});
    return this.local[type](q);
  }
  index(q) { return this.run('index', q); }
  plan(q) { return this.run('plan', q); }
  many(q) { return this.run('many', q); }
}
