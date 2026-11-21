// A city's own live feeds (GTFS-Realtime, decoded by gtfsrt.js) laid over its baked timetable:
// which of OUR trips are late, cancelled or skip a stop, and which service alerts concern a journey
// or a stop's board. Needs a timetable baked with the feeds' ids (bake_transit.py --rt-*: trKey,
// stopIds, stationIds, routeIds, trDir). Pure functions: the engine (engine.js) keeps the decoded feeds.
// No DOM in here.

import { TRIP_REL, STOP_REL, fnv1a32 } from './gtfsrt.js';
import { momentOf } from './timetable.js';

/** GTFS "HH:MM:SS" (hours may pass 24, a single-digit hour is tolerated) → seconds, else null. */
export function hmsSecs(t) {
  const m = /^(\d{1,3}):(\d{2}):(\d{2})$/.exec(String(t || '').trim());
  return m ? +m[1] * 3600 + +m[2] * 60 + +m[3] : null;
}

/** An update's scheduled moment at a stop (s since 1970), when the feed says it: scheduled_time, else time − delay. */
function scheduledOf(ev) {
  if (!ev) return null;
  if (ev.scheduled != null && ev.scheduled > 0) return ev.scheduled;
  return ev.time != null && ev.time > 0 && ev.delay != null ? ev.time - ev.delay : null;
}

/**
 * The trip updates of one city (from every feed it has: `feeds` = decoded feeds or plain lists of updates),
 * indexed three ways, as GTFS-Realtime allows a trip to be named:
 *   byTrip   trip_id hash → updates (the usual way; one per service day)
 *   byStart  "route_id|start secs|start_date" → updates without trip_id (HSL: route + start time + date + direction)
 *   byStop   "stop_id|scheduled s" → updates with neither (a stop and its scheduled time: scheduled_time, or time − delay)
 */
export function indexTrips(...feeds) {
  const byTrip = new Map(), byStart = new Map(), byStop = new Map(), stopIds = new Set();
  const add = (m, k, tu) => { let l = m.get(k); if (!l) m.set(k, (l = [])); l.push(tu); };
  for (const f of feeds) {
    for (const tu of (Array.isArray(f) ? f : f?.trips) || []) {
      const t = tu.trip || {};
      if (t.tripId) { add(byTrip, fnv1a32(t.tripId), tu); continue; }
      const st = hmsSecs(t.startTime);
      if (t.routeId != null && st != null) { add(byStart, `${t.routeId}|${st}|${t.startDate || ''}`, tu); continue; }
      for (const u of tu.stus || []) {
        if (u.stopId == null) continue;
        for (const ev of [u.dep, u.arr]) { const s = scheduledOf(ev); if (s != null) { add(byStop, `${u.stopId}|${s}`, tu); stopIds.add(u.stopId); } }
      }
    }
  }
  return { byTrip, byStart, byStop, stopIds };
}

/** Lookups built once per timetable: GTFS stop id → our stop, station id → its stops, route id → our route, trip hash → our trips. */
function ids(tt) {
  if (tt._rtIds) return tt._rtIds;
  const S = tt.meta.strings || {};
  const stop = new Map((S.stopIds || []).map((id, i) => [id, i]));
  const station = new Map();
  (S.stationIds || []).forEach((id, st) => station.set(id, []));
  for (let i = 0; i < tt.nStops; i++) { const sid = S.stationIds?.[tt.a.spStation[i]]; if (sid != null) station.get(sid)?.push(i); }
  const route = new Map((S.routeIds || []).map((id, i) => [id, i]));
  tt._rtIds = { stop, station, route, ok: !!(tt.a.trKey && S.stopIds) };
  return tt._rtIds;
}

/** Does this timetable carry what a live feed needs? */
export function canLive(tt) { return ids(tt).ok; }

/** Window day index → "YYYYMMDD". */
function ymdOf(tt, day) { const d = new Date(tt.dayZeroUtc + day * 86400000); return `${d.getUTCFullYear()}${String(d.getUTCMonth() + 1).padStart(2, '0')}${String(d.getUTCDate()).padStart(2, '0')}`; }
function dateOf(tt, day) { const d = new Date(tt.dayZeroUtc + day * 86400000); return [d.getUTCFullYear(), d.getUTCMonth() + 1, d.getUTCDate()]; }

/**
 * What the feed says of our trip k (of pattern p, on window day `day`) at pattern position `pos`.
 * → null (the feed says nothing of this trip) | { cancelled } | { skipped } | { known: false } |
 *   { known: true, dep, arr } (delays in seconds at that stop: the latest update at or before it, carried on).
 */
export function tripAt(tt, index, { pattern: p, trip: k, day }, pos) {
  const a = tt.a;
  if (!index || !a.trKey) return null;
  const tu = updateFor(tt, index, p, k, day);
  if (!tu) return null;
  if (tu.trip.rel === TRIP_REL.CANCELED || tu.trip.rel === TRIP_REL.DELETED) return { cancelled: true };
  const { stop } = ids(tt);
  const base = a.ptStops[p], n = a.ptStops[p + 1] - base;
  // each update's position in our pattern (by stop id; a feed giving only sequences is read as 1-based positions)
  const at = [];
  let from = 0;
  for (const u of tu.stus) {
    let q = -1;
    if (u.stopId != null) { const s = stop.get(u.stopId); if (s != null) for (let i = from; i < n; i++) if (a.psStop[base + i] === s) { q = i; break; } }
    else if (u.seq != null && u.seq >= 1 && u.seq <= n) q = u.seq - 1;
    if (q < 0) continue;
    at.push([q, u]); from = q;
  }
  const [y, m, d] = dateOf(tt, day), tz = tt.meta.tz;
  const sched = (q, which) => momentOf(y, m, d, which === 'arr' ? tt.arrAt(k, q) : tt.depAt(k, q), tz);
  const delayOf = (q, ev, which) => (ev?.delay != null ? ev.delay : ev?.time != null ? Math.round((ev.time * 1000 - sched(q, which)) / 1000) : null);
  let last = null;
  for (const x of at) { if (x[0] <= pos) last = x; else break; }
  if (last && last[0] === pos && last[1].rel === STOP_REL.SKIPPED) return { skipped: true };
  if (!last) return tu.delay != null ? { known: true, dep: tu.delay, arr: tu.delay } : { known: false };
  const [q, u] = last;
  if (u.rel === STOP_REL.NO_DATA) return { known: false };
  if (q === pos) {
    const dep = delayOf(q, u.dep, 'dep') ?? delayOf(q, u.arr, 'arr');
    const arr = delayOf(q, u.arr, 'arr') ?? dep;
    return dep == null ? { known: false } : { known: true, dep, arr };
  }
  // carried on from an earlier stop: what the vehicle left there with
  const v = delayOf(q, u.dep, 'dep') ?? delayOf(q, u.arr, 'arr');
  return v == null ? { known: false } : { known: true, dep: v, arr: v };
}

/**
 * The feed's update for our trip k (pattern p) on window day `day`, or null. By trip_id first; a feed that
 * names trips without it (HSL) by route + start time + start date (+ direction, where both sides know it);
 * else by one of the trip's stops and its scheduled time there. A match without trip_id must also agree
 * with the pattern: every stop the update names that this timetable knows is on it.
 */
export function updateFor(tt, index, p, k, day) {
  const a = tt.a, want = ymdOf(tt, day);
  const pick = (list) => list && (list.find((x) => x.trip.startDate === want) || list.find((x) => !x.trip.startDate));
  const byId = pick(index.byTrip?.get(a.trKey[k]));
  if (byId) return byId;
  if (!index.byStart?.size && !index.byStop?.size) return null;
  const S = tt.meta.strings || {};
  const routeId = S.routeIds?.[a.ptRoute[p]];
  const base = a.ptStops[p], n = a.ptStops[p + 1] - base;
  const dir = a.trDir ? a.trDir[k] : 255;
  const onPattern = (tu) => {
    const { stop } = ids(tt);
    for (const u of tu.stus || []) {
      if (u.stopId == null) continue;
      const s = stop.get(u.stopId);
      if (s == null) continue;                       // a stop outside what was baked (a bbox): no verdict
      let found = false;
      for (let i = 0; i < n; i++) if (a.psStop[base + i] === s) { found = true; break; }
      if (!found) return false;
    }
    return true;
  };
  const fits = (tu) => (tu.trip.routeId == null || tu.trip.routeId === routeId) && (tu.trip.dir == null || dir === 255 || tu.trip.dir === dir) && onPattern(tu);
  if (index.byStart?.size && routeId != null) {
    const st = tt.depAt(k, 0);
    const list = index.byStart.get(`${routeId}|${st}|${want}`) || index.byStart.get(`${routeId}|${st}|`);
    const tu = list?.find(fits);
    if (tu) return tu;
  }
  if (index.byStop?.size) {
    const [y, m, d] = dateOf(tt, day), tz = tt.meta.tz;
    for (let i = 0; i < n; i++) {
      const sid = S.stopIds?.[a.psStop[base + i]];
      if (sid == null || !index.stopIds.has(sid)) continue;
      for (const secs of new Set([tt.depAt(k, i), tt.arrAt(k, i)])) {
        const list = index.byStop.get(`${sid}|${Math.round(momentOf(y, m, d, secs, tz) / 1000)}`);
        const tu = list?.find(fits);
        if (tu) return tu;
      }
    }
  }
  return null;
}

/** Position of our stop `s` in pattern p, at or after `from` (−1 if absent). */
function posOf(tt, p, s, from = 0) {
  const base = tt.a.ptStops[p], n = tt.a.ptStops[p + 1] - base;
  for (let i = from; i < n; i++) if (tt.a.psStop[base + i] === s) return i;
  return -1;
}

/** Alerts in force at `now` (s) that touch these routes / stops / trips (sets of OUR indices / trip hashes). */
export function alertsFor(tt, feed, { routes = new Set(), stops = new Set(), trips = new Set() }, nowS) {
  if (!feed?.alerts?.length) return [];
  const { stop, station, route } = ids(tt);
  const out = [];
  for (const al of feed.alerts) {
    if (al.periods.length && !al.periods.some((p) => (p.start == null || p.start <= nowS) && (p.end == null || p.end === 0 || nowS < p.end))) continue;
    const hit = al.entities.some((e) => {
      if (e.trip?.tripId && trips.has(fnv1a32(e.trip.tripId))) return true;
      if (e.stopId != null) { const s = stop.get(e.stopId); if (s != null && stops.has(s)) return true; if ((station.get(e.stopId) || []).some((x) => stops.has(x))) return true; }
      if (e.routeId != null && !e.stopId && route.has(e.routeId) && routes.has(route.get(e.routeId))) return true;
      if (e.routeId != null && e.stopId != null) { const r = route.get(e.routeId); const s = stop.get(e.stopId); return r != null && routes.has(r) && s != null && stops.has(s); }
      // the whole network (an agency, a kind of vehicle): said everywhere
      return e.routeId == null && e.stopId == null && !e.trip && (e.agencyId != null || e.routeType != null);
    });
    if (hit) out.push({ id: al.id, effect: al.effect, cause: al.cause, header: al.header, description: al.description, url: al.url, periods: al.periods });
  }
  return out;
}

/**
 * A journey planned on the device + the city's feeds → the same shape as live.js mergeLive (so the
 * card and the follow mode read it alike): { legs: [{ leg, matched, live, depDelay, arrDelay, arrExact,
 * cancelled, skipped }], arr, risk, alt: null, anyLive, alerts }.
 */
export function journeyLive(tt, rt, journey, nowMs) {
  const byTrip = rt?.trips?.index || null;
  const out = { legs: [], arr: null, risk: [], alt: null, anyLive: false, alerts: [] };
  const routes = new Set(), stops = new Set(), trips = new Set();
  let shift = 0, lastArr = null, lastWait = 0;
  journey.legs.forEach((leg, i) => {
    if (leg.kind !== 'ride') { if (lastArr != null) lastWait = (leg.seconds || 0) * 1000; return; }
    const t = leg.trip;
    const row = { leg: i, matched: false, live: false, depDelay: 0, arrDelay: 0, arrExact: false, cancelled: false, skipped: false, track: '', plannedTrack: '' };
    if (t && byTrip) {
      const p0 = posOf(tt, t.pattern, leg.from.stop), p1 = posOf(tt, t.pattern, leg.to.stop, Math.max(0, p0 + 1));
      const a = p0 >= 0 ? tripAt(tt, byTrip, t, p0) : null, b = p1 >= 0 ? tripAt(tt, byTrip, t, p1) : null;
      if (a || b) row.matched = true;
      if (a?.cancelled || b?.cancelled) row.cancelled = true;
      else if (a?.skipped || b?.skipped) { row.cancelled = true; row.skipped = true; }
      else {
        if (a?.known) { row.depDelay = a.dep; row.live = true; }
        if (b?.known) { row.arrDelay = b.arr; row.arrExact = true; row.live = true; } else row.arrDelay = row.depDelay;
      }
    }
    if (row.live) out.anyLive = true;
    if (t) { routes.add(tt.a.ptRoute[t.pattern]); if (tt.a.trKey) trips.add(tt.a.trKey[t.trip]); }
    if (leg.from.stop != null) stops.add(leg.from.stop);
    if (leg.to.stop != null) stops.add(leg.to.stop);
    if (lastArr != null && !row.cancelled && lastArr + lastWait > leg.dep + row.depDelay * 1000) out.risk.push(i);
    lastArr = leg.arr + row.arrDelay * 1000; lastWait = 0;
    shift = row.arrDelay;
    out.legs.push(row);
  });
  out.arr = out.legs.some((r) => r.cancelled) ? null : journey.arr + shift * 1000;
  out.alerts = alertsFor(tt, rt?.alerts?.feed, { routes, stops, trips }, Math.floor(nowMs / 1000));
  return out;
}

/** The board's rows (raptor.js departures, each with its trip and stop) + the feeds → each row's live news, and the alerts for these stops and lines. */
export function boardLive(tt, rt, rows, stopsNear, nowMs) {
  const byTrip = rt?.trips?.index || null;
  const routes = new Set(), trips = new Set();
  for (const r of rows) {
    if (r.trip) { routes.add(tt.a.ptRoute[r.trip.pattern]); if (tt.a.trKey) trips.add(tt.a.trKey[r.trip.trip]); }
    if (!byTrip || !r.trip) continue;
    const x = tripAt(tt, byTrip, r.trip, r.trip.pos);
    if (!x) continue;
    r.rt = x.cancelled ? { cancelled: true } : x.skipped ? { skipped: true } : x.known ? { delay: x.dep } : { known: false };
  }
  return alertsFor(tt, rt?.alerts?.feed, { routes, stops: new Set(stopsNear), trips }, Math.floor(nowMs / 1000));
}
