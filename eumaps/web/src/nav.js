// Following a drawn route while walking it (Jim, 2026-11-21: "light turn-by-turn navigation —
// doesn't have to be crazy"). Once the person taps Start, each location fix is laid on the drawn
// way: what is already behind them is drawn as passed, the minutes left and the arrival time are
// worked out again, a person clearly off the way is offered a new route, and on a transit journey
// the card says which leg they are on, the stop to get off at and the next change.
//
// Nothing here asks for location or anything else: it reads the fixes the map's own location dot
// already receives (only while the page is in front — main.js stops the watch in the background).
// No DOM in here; main.js draws what `Follow.update` says.

export const NAV = {
  /** Off the way by more than this (m; or the fix's accuracy, when larger)… */
  offM: { walk: 45, bike: 60, ride: 250 },
  /** …for this many fixes in a row and this long (s): the person is told and offered a new route. */
  offFixes: 3, offSec: 12,
  /** A fix less accurate than this (m) moves nothing (the dot still shows it). */
  worstAccuracyM: 120,
  /** Within this of the end (m): arrived. */
  arriveM: 30,
  /** Following stops by itself after this long (ms): a forgotten Start does not follow for ever. */
  maxMs: 4 * 3600e3,
  /** Snapping looks back at most this far behind the last position (m), so a way that doubles back is not skipped. */
  backM: 80,
  /** A boarding counts as missed this long after the vehicle left (s) while the person is still before its stop. */
  missedSec: 60,
};

const M_LAT = 111194.93;

/** A way [[lon, lat], …] measured: points in local metres, the distance along at each point. */
export function pathOf(coords) {
  const pts = (coords || []).filter(([lon, lat]) => isFinite(lon) && isFinite(lat));
  const lat0 = pts.length ? pts[0][1] : 0, kx = M_LAT * Math.cos((lat0 * Math.PI) / 180);
  const xy = pts.map(([lon, lat]) => [lon * kx, lat * M_LAT]);
  const cum = [0];
  for (let i = 1; i < xy.length; i++) cum.push(cum[i - 1] + Math.hypot(xy[i][0] - xy[i - 1][0], xy[i][1] - xy[i - 1][1]));
  return { coords: pts, xy, cum, total: cum[cum.length - 1] || 0, kx };
}

/**
 * The nearest point of the way to a position → { along, off, i (segment), point }. Searches from
 * `fromAlong − NAV.backM` on, so progress does not jump back to an earlier stretch the way passes again.
 */
export function snap(path, lat, lon, fromAlong = 0, cfg = NAV) {
  const n = path.xy.length;
  if (!n) return null;
  const px = lon * path.kx, py = lat * M_LAT;
  if (n === 1) return { along: 0, off: Math.hypot(px - path.xy[0][0], py - path.xy[0][1]), i: 0, point: path.coords[0] };
  const min = Math.max(0, fromAlong - cfg.backM);
  let best = null;
  for (let i = 0; i < n - 1; i++) {
    if (path.cum[i + 1] < min) continue;
    const [ax, ay] = path.xy[i], [bx, by] = path.xy[i + 1];
    const dx = bx - ax, dy = by - ay, L2 = dx * dx + dy * dy;
    let t = L2 ? ((px - ax) * dx + (py - ay) * dy) / L2 : 0;
    t = Math.max(0, Math.min(1, t));
    const qx = ax + t * dx, qy = ay + t * dy, off = Math.hypot(px - qx, py - qy);
    const along = path.cum[i] + t * (path.cum[i + 1] - path.cum[i]);
    if (along < min) continue;
    // nearest wins; on a near tie the earlier stretch (a way that comes back on itself)
    if (!best || off < best.off - 3) best = { along, off, i, t };
  }
  if (!best) return snap(path, lat, lon, 0, { ...cfg, backM: 0 });
  const [a, b] = [path.coords[best.i], path.coords[best.i + 1]];
  return { along: best.along, off: best.off, i: best.i, point: [a[0] + best.t * (b[0] - a[0]), a[1] + best.t * (b[1] - a[1])] };
}

/** The way cut at `along`: what is behind (passed) and what is ahead. */
export function splitAt(path, along) {
  const c = path.coords;
  if (c.length < 2) return { passed: [], ahead: c.slice() };
  along = Math.max(0, Math.min(path.total, along));
  let i = 0;
  while (i < c.length - 2 && path.cum[i + 1] < along) i++;
  const seg = path.cum[i + 1] - path.cum[i], t = seg ? (along - path.cum[i]) / seg : 0;
  const p = [c[i][0] + t * (c[i + 1][0] - c[i][0]), c[i][1] + t * (c[i + 1][1] - c[i][1])];
  return { passed: [...c.slice(0, i + 1), p], ahead: [p, ...c.slice(i + 1)] };
}

/** A journey's legs as one way: the legs' coordinates joined, with where each leg starts along it. */
export function journeyPath(j) {
  const coords = [], starts = [];
  for (const l of j?.legs || []) {
    const own = l.shape || (l.kind === 'walk' ? [[l.from.lon, l.from.lat], [l.to.lon, l.to.lat]] : l.stops.map((s) => [s.lon, s.lat]));
    const ok = own.filter(([lon, lat]) => isFinite(lon) && isFinite(lat));
    starts.push(coords.length);
    for (const p of ok) { const last = coords[coords.length - 1]; if (!last || last[0] !== p[0] || last[1] !== p[1]) coords.push(p); }
  }
  const path = pathOf(coords);
  // where each leg begins and ends, along the joined way (by snapping its first and last points)
  const legs = (j?.legs || []).map((l, k) => {
    const a = l.kind === 'walk' ? l.from : l.stops[0], b = l.kind === 'walk' ? l.to : l.stops[l.stops.length - 1];
    return { k, kind: l.kind, a, b };
  });
  let from = 0;
  for (const g of legs) {
    const sa = isFinite(g.a.lat) ? snap(path, g.a.lat, g.a.lon, from, { ...NAV, backM: 0 }) : null;
    g.start = sa ? sa.along : from;
    const sb = isFinite(g.b.lat) ? snap(path, g.b.lat, g.b.lon, g.start, { ...NAV, backM: 0 }) : null;
    g.end = Math.max(g.start, sb ? sb.along : g.start);
    from = g.end;
    // the stops of a ride, along the way (to count the stops left)
    if (g.kind === 'ride') { let f = g.start; g.stopsAt = j.legs[g.k].stops.map((s) => { const x = snap(path, s.lat, s.lon, f, { ...NAV, backM: 0 }); f = x ? x.along : f; return f; }); }
  }
  return { path, legs };
}

/**
 * One drawn way, followed.
 *   way: { kind: 'walk' | 'bike', coords, seconds, metres } | { kind: 'transit', journey, live? }
 * update(fix) → the state main.js draws:
 *   { along, total, off, offRoute, passed, ahead, remainingM, remainingS, arriveAt, arrived, fresh,
 *     leg (transit): { k, kind, ride, next, stopsLeft, waiting, missed } }
 */
export class Follow {
  constructor(way, { now = Date.now(), cfg = NAV } = {}) {
    this.way = way; this.cfg = cfg; this.started = now;
    if (way.kind === 'transit') { const jp = journeyPath(way.journey); this.path = jp.path; this.legs = jp.legs; }
    else this.path = pathOf(way.coords);
    this.along = 0; this.offCount = 0; this.offSince = null; this.state = null;
  }

  /** Too long since Start: following stops by itself. */
  expired(now = Date.now()) { return now - this.started > this.cfg.maxMs; }

  legAt(along) {
    if (!this.legs) return null;
    let g = this.legs[0];
    for (const x of this.legs) if (along >= x.start - 1) g = x;
    return g;
  }

  update(fix, now = Date.now()) {
    const cfg = this.cfg, path = this.path;
    if (!fix || !path.coords.length) return this.state;
    if (fix.accuracy != null && fix.accuracy > cfg.worstAccuracyM && this.state) return { ...this.state, fresh: false };
    const s = snap(path, fix.lat, fix.lon, this.along, cfg);
    if (!s) return this.state;
    // progress only goes forward (a fix that jitters back a few metres does not un-pass the way)
    const along = Math.max(this.along, s.along);
    const g = this.legAt(along);
    const tolerance = Math.max(this.way.kind === 'bike' ? cfg.offM.bike : g?.kind === 'ride' && !this.way.journey.legs[g.k].shape ? cfg.offM.ride : cfg.offM.walk, (fix.accuracy || 0) * 1.2);
    if (s.off > tolerance) { this.offCount++; this.offSince ??= now; } else { this.offCount = 0; this.offSince = null; this.along = along; }
    const offRoute = this.offCount >= cfg.offFixes && now - this.offSince >= cfg.offSec * 1000;
    const shownAlong = this.along;
    const { passed, ahead } = splitAt(path, shownAlong);
    const remainingM = Math.max(0, path.total - shownAlong);
    const endDist = (() => { const e = path.coords[path.coords.length - 1]; return Math.hypot((fix.lon - e[0]) * path.kx, (fix.lat - e[1]) * M_LAT); })();
    const arrived = endDist <= Math.max(cfg.arriveM, Math.min(60, fix.accuracy || 0)) || (remainingM <= cfg.arriveM && s.off <= tolerance);
    let remainingS, arriveAt, leg = null;
    if (this.way.kind === 'transit') {
      const j = this.way.journey, live = this.way.live;
      leg = this.legState(shownAlong, now);
      arriveAt = live?.arr ?? j.arr;
      if (leg?.missed) arriveAt = null;
      remainingS = arriveAt != null ? Math.max(0, Math.round((arriveAt - now) / 1000)) : null;
    } else {
      const speed = this.way.seconds && path.total ? path.total / this.way.seconds : 1.3;
      remainingS = Math.round(remainingM / speed);
      arriveAt = now + remainingS * 1000;
    }
    this.state = { along: shownAlong, total: path.total, off: Math.round(s.off), offRoute, passed, ahead, remainingM: Math.round(remainingM), remainingS: arrived ? 0 : remainingS, arriveAt, arrived, fresh: true, leg, at: now };
    return this.state;
  }

  /** On a transit journey: the leg the person is on, the stop to get off at, the next ride. */
  legState(along, now) {
    const j = this.way.journey, g = this.legAt(along);
    if (!g) return null;
    const l = j.legs[g.k];
    const rides = j.legs.map((x, k) => [x, k]).filter(([x]) => x.kind === 'ride');
    const nextRide = rides.find(([x, k]) => k > g.k) || null;
    const out = { k: g.k, kind: l.kind, edge: l.edge || '', to: l.to, ride: null, next: nextRide ? { k: nextRide[1], leg: nextRide[0] } : null, stopsLeft: 0, waiting: false, missed: false };
    if (l.kind === 'ride') {
      // On board once the vehicle has left and the person has moved along its line; before that, waiting at its stop.
      const moved = along > g.start + 40;
      if (!moved) {
        out.next = { k: g.k, leg: l };
        if (now < this.leaves(g.k) + this.cfg.missedSec * 1000) { out.waiting = true; out.ride = { k: g.k, leg: l }; } else { out.kind = 'walk'; out.missed = true; }
        return out;
      }
      out.ride = { k: g.k, leg: l };
      out.stopsLeft = (g.stopsAt || []).filter((a) => a > along + 30).length;
      out.next = nextRide && nextRide[1] > g.k ? { k: nextRide[1], leg: nextRide[0] } : null;
      return out;
    }
    // walking: to the first stop, a change, or the place at the end
    if (out.next && now > this.leaves(out.next.k) + this.cfg.missedSec * 1000) out.missed = true;
    return out;
  }

  /** When ride k leaves: its live departure where live times say so, else the timetable's. */
  leaves(k) {
    const l = this.way.journey.legs[k], x = this.way.live?.legs?.find((y) => y.leg === k);
    return l.dep + (x?.live ? (x.depDelay || 0) * 1000 : 0);
  }
}

/** "12 min", "1 h 5 min". */
export function minutesWords(s) {
  const m = Math.max(0, Math.round(s / 60));
  return m < 60 ? `${m} min` : `${Math.floor(m / 60)} h${m % 60 ? ` ${m % 60} min` : ''}`;
}
