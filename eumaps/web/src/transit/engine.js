// The city timetables kept on this device (shelf.js — downloaded per city, on a person's tap),
// loading the one that covers a journey, and asking the router. One engine lives in the transit
// worker (worker.js); `TransitClient` talks to it and falls back to running the same engine in
// the page when a worker will not start. Nothing here asks any server: the bytes come from the
// device's shelf (Cache Storage, readable from the worker too).

import { Timetable, decodeTimetable, gunzipBytes } from './timetable.js';
import { plan, reachMany, departures, TRANSIT } from './raptor.js';
import { readStored } from './shelf.js';
import { decodeFeed } from './gtfsrt.js';
import { indexTrips, journeyLive, boardLive, canLive } from './rtlive.js';

export class TransitEngine {
  /** read(city) → the city's file (ArrayBuffer, gzip-wrapped). Default: the shelf on this device. */
  constructor({ read = (city) => readStored(city) } = {}) {
    this.read = read;
    this.tables = new Map();    // city key → Promise<Timetable>
    this.rt = new Map();        // city key → { parts: url → one feed's copy, trips: { at, fetchedAt, index }, alerts: { at, fetchedAt, feed } } — the city's own live feeds
    this.stats = { loads: 0, loadMs: 0 };
  }

  /** The city whose box holds all the points, or null. `cities` = the shelf's list (the page passes it). */
  cityFor(cities, points) {
    const g = 0.02;
    const inBox = (c, p) => p.lon >= c.bbox[0] - g && p.lon <= c.bbox[2] + g && p.lat >= c.bbox[1] - g && p.lat <= c.bbox[3] + g;
    return (cities || []).find((c) => points.every((p) => inBox(c, p))) || null;
  }

  /** Loaded timetables of cities no longer kept (removed, or replaced by a newer file) are let go. */
  keepOnly(cities) {
    const keys = new Set((cities || []).map((c) => c.key || c.file));
    for (const k of [...this.tables.keys()]) if (!keys.has(k)) this.tables.delete(k);
    for (const k of [...this.rt.keys()]) if (!keys.has(k)) this.rt.delete(k);
  }

  table(city) {
    const key = city.key || city.file;
    if (!this.tables.has(key)) {
      const t0 = Date.now();
      const p = Promise.resolve(this.read(city))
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
  async plan({ cities, from, to, at, arriveBy = false, runs }) {
    this.keepOnly(cities);
    const city = this.cityFor(cities, [from, to]);
    if (!city) return { ok: false, why: 'none' };
    const tt = await this.table(city);
    const t0 = Date.now();
    const r = plan(tt, { from, to, at, arriveBy, ...(runs ? { runs } : {}) });
    return { ok: true, city: TransitEngine.about(city), ...r, ms: Date.now() - t0 };
  }

  /**
   * The next departures from the stops at a point → { ok, city, stops, rows, live, alerts } | { ok: false, why: 'none' }.
   * With the city's live feeds read (`realtime`), each row carries `rt` ({ delay } | { cancelled } | { skipped } | { known: false })
   * and `live` says how old the feed is; without them, `live` is null — scheduled times.
   */
  async departures({ cities, lat, lon, at, radiusM, n }) {
    this.keepOnly(cities);
    const city = this.cityFor(cities, [{ lat, lon }]);
    if (!city) return { ok: false, why: 'none' };
    const tt = await this.table(city);
    const r = departures(tt, { lat, lon, at, radiusM, n });
    const rt = this.rtFor(city, tt);
    const alerts = rt ? boardLive(tt, rt, r.rows, r.near || [], at) : [];
    for (const row of r.rows) delete row.trip; // (kept inside the engine)
    return { ok: true, city: TransitEngine.about(city), ...r, near: undefined, live: rt ? TransitEngine.feedAbout(rt) : null, alerts };
  }

  /** The city's live feeds held here, when its timetable can read them. */
  rtFor(city, tt) {
    const rt = this.rt.get(city.key || city.file);
    return rt && (rt.trips || rt.alerts) && canLive(tt) ? rt : null;
  }

  static feedAbout(rt) {
    const parts = [rt.trips, rt.alerts].filter(Boolean);
    return { at: Math.min(...parts.map((x) => x.at)), fetchedAt: Math.min(...parts.map((x) => x.fetchedAt)), hasTrips: !!rt.trips, hasAlerts: !!rt.alerts };
  }

  /**
   * A city's live feed, read by the page (realtime.js) → kept for that city. A city may have several feeds
   * of each kind (New York's eight, a city's trains apart from its buses), and one feed may carry both
   * (gtfs.de): kind 'trips' | 'alerts' | 'both', `url` names the feed (one copy per feed; a new copy
   * replaces that feed's last). bytes = the FeedMessage. → { ok, at (the feed's own time, ms), n } | { ok: false, why }.
   */
  async realtime({ key, kind, url, bytes, fetchedAt }) {
    let feed;
    try { feed = decodeFeed(new Uint8Array(bytes)); } catch (e) { return { ok: false, why: String(e?.message || e) }; }
    const at = feed.timestamp ? feed.timestamp * 1000 : fetchedAt;
    const cur = this.rt.get(key) || { parts: new Map() };
    const trips = kind === 'trips' || kind === 'both', alerts = kind === 'alerts' || kind === 'both';
    cur.parts.set(url || kind, { at, fetchedAt, trips: trips ? feed.trips : null, alerts: alerts ? feed.alerts : null });
    TransitEngine.merge(cur);
    this.rt.set(key, cur);
    return { ok: true, at, n: (trips ? feed.trips.length : 0) + (alerts ? feed.alerts.length : 0) };
  }

  /** A city's feeds as one: every feed's trip updates in one index, every alert once (by its id, else its text); the oldest copy's age. */
  static merge(cur) {
    const parts = [...cur.parts.values()];
    const tp = parts.filter((x) => x.trips), ap = parts.filter((x) => x.alerts);
    const oldest = (l) => ({ at: Math.min(...l.map((x) => x.at)), fetchedAt: Math.min(...l.map((x) => x.fetchedAt)) });
    cur.trips = tp.length ? { ...oldest(tp), index: indexTrips(...tp.map((x) => x.trips)) } : null;
    if (ap.length) {
      const seen = new Set(), list = [];
      for (const x of ap) for (const al of x.alerts) {
        const k = al.id ? `id:${al.id}` : `text:${JSON.stringify([al.header, al.entities])}`;
        if (!seen.has(k)) { seen.add(k); list.push(al); }
      }
      cur.alerts = { ...oldest(ap), feed: { alerts: list } };
    } else cur.alerts = null;
  }

  /** A journey planned on this device + the city's live feeds → mergeLive's shape + { at, fetchedAt, alerts } | { ok: false }. */
  async live({ cities, journey, at = Date.now() }) {
    this.keepOnly(cities);
    const ends = journey.legs.filter((l) => l.kind === 'ride').flatMap((l) => [l.from, l.to]);
    const city = this.cityFor(cities, ends);
    if (!city) return { ok: false, why: 'none' };
    const tt = await this.table(city);
    const rt = this.rtFor(city, tt);
    if (!rt) return { ok: false, why: 'no-feed' };
    return { ok: true, ...journeyLive(tt, rt, journey, at), ...TransitEngine.feedAbout(rt) };
  }

  /** Seconds by transit to many places, leaving at `at` → { ok, seconds, city } | { ok: false, why }. */
  async many({ cities, from, at, targets }) {
    this.keepOnly(cities);
    const city = this.cityFor(cities, [from]);
    if (!city) return { ok: false, why: 'none', seconds: new Float32Array(0) };
    const tt = await this.table(city);
    if (!tt.covers(from.lat, from.lon)) return { ok: false, why: 'none', seconds: new Float32Array(0) };
    const t0 = Date.now();
    const seconds = reachMany(tt, from, at, targets instanceof Float64Array ? targets : Float64Array.from(targets));
    return { ok: true, seconds, city: TransitEngine.about(city), ms: Date.now() - t0 };
  }
}

export { TRANSIT };

/** The page's side: one worker, messages in turn; the same engine in the page when no worker will run. */
export class TransitClient {
  /**
   * read: how the page's own engine gets a city's bytes (a shelf that is not Cache Storage, or a
   * test). The worker reads the shelf in Cache Storage itself, so with `read` given no worker starts.
   */
  constructor({ workerUrl = new URL('./worker.js', import.meta.url), useWorker = true, read } = {}) {
    this.pending = new Map(); this.seq = 0; this.patienceMs = 30000;
    this.local = null; this.read = read; this.worker = null;
    if (useWorker && typeof Worker !== 'undefined' && !read) {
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
    if (!this.local) this.local = new TransitEngine(this.read ? { read: this.read } : {});
    return this.local[type](q);
  }
  plan(q) { return this.run('plan', q); }
  many(q) { return this.run('many', q); }
  departures(q) { return this.run('departures', q); }
  realtime(q) { return this.run('realtime', q); }
  live(q) { return this.run('live', q); }
}
