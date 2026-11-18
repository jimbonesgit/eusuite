// Live running information laid over a journey planned on the device.
//
// The baked timetable gives SCHEDULED times. When the person has switched "Live delays" on
// (Settings › Transit; off by default) and there is a connection, ONE request goes to a
// MOTIS-compatible server (Transitous by default; the address is a setting) for the journey's
// first boarding stop → last alighting stop around its departure time. What is sent: those two
// STOP positions (not where the person is, not where they are going) and the time. The answer's
// legs are matched to ours by line name, scheduled departure and stop position; we show
// "+4 min", "cancelled", a changed platform, a connection at risk, and the best live
// alternative between the same stops. Any failure leaves the offline journey exactly as it
// was — silently, apart from one muted line.
//
// The MOTIS answer shape (plan → itineraries[].legs[] with startTime / scheduledStartTime /
// endTime / scheduledEndTime, realTime, cancelled, routeShortName, from/to {lat, lon, track,
// scheduledTrack}, intermediateStops[]) is taken from the motis repository's openapi.yaml as
// docs/ROUTING.md §12 records it — the fields used here beyond that list (intermediateStops'
// arrival / scheduledArrival, cancelled on a leg) are UNVERIFIED against a live server.
// No DOM in here.

const M_LAT = 111194.93;
function distM(a, b) { const x = (b.lon - a.lon) * M_LAT * Math.cos((((a.lat + b.lat) / 2) * Math.PI) / 180), y = (b.lat - a.lat) * M_LAT; return Math.hypot(x, y); }
const fix = (v, d = 4) => (+v).toFixed(d).replace(/\.?0+$/, '') || '0';

export const LIVE_TRANSIT = {
  /** A server leg is ours when its scheduled departure is this close (s) … */
  matchS: 120,
  /** … and its boarding stop this near ours (m). */
  matchM: 350,
  /** Ask from this long before the first boarding (s), so the server's first answers include it. */
  leadS: 300,
  itineraries: 5,
};

/** The one request: stop → stop around the first boarding. Nothing about the person. */
export function liveUrl(endpoint, journey, cfg = LIVE_TRANSIT) {
  const rides = journey.legs.filter((l) => l.kind === 'ride');
  const a = rides[0].from, b = rides[rides.length - 1].to;
  const p = new URLSearchParams({
    fromPlace: `${fix(a.lat)},${fix(a.lon)}`, toPlace: `${fix(b.lat)},${fix(b.lon)}`,
    time: new Date(rides[0].dep - cfg.leadS * 1000).toISOString().replace(/\.\d{3}Z$/, 'Z'),
    arriveBy: 'false', detailedLegs: 'false', maxItineraries: String(cfg.itineraries),
  });
  return `${endpoint}${endpoint.includes('?') ? '&' : '?'}${p.toString().replace(/%2C/g, ',').replace(/%3A/g, ':')}`;
}

const norm = (s) => String(s || '').toLowerCase().replace(/[\s\-_.]/g, '').replace(/^(tram|bus|str|stb|line|ligne|linie)/, '');

function parseT(s) { const t = Date.parse(s); return isFinite(t) ? t : null; }

/** Every transit leg of the answer, flattened, with what we need to match and merge. */
function serverLegs(json) {
  const out = [];
  for (const it of json?.itineraries || []) for (const l of it.legs || []) {
    if (!l || ['WALK', 'BIKE', 'CAR', 'RENTAL', 'CAR_PARKING', 'FLEX', 'ODM'].includes(l.mode)) continue;
    const sStart = parseT(l.scheduledStartTime) ?? parseT(l.startTime), start = parseT(l.startTime);
    const sEnd = parseT(l.scheduledEndTime) ?? parseT(l.endTime), end = parseT(l.endTime);
    if (sStart == null) continue;
    out.push({ l, name: norm(l.routeShortName || l.displayName), sStart, start, sEnd, end });
  }
  return out;
}

/** The server leg that is our ride, or null. */
function match(ride, legs, cfg) {
  const ours = norm(ride.route.short || ride.route.long);
  let best = null, bd = Infinity;
  for (const c of legs) {
    if (ours && c.name && c.name !== ours) continue;
    const dt = Math.abs(c.sStart - ride.dep) / 1000;
    if (dt > cfg.matchS) continue;
    if (c.l.from && isFinite(c.l.from.lat) && distM(ride.from, c.l.from) > cfg.matchM) continue;
    const score = dt + (c.name === ours ? 0 : 60);
    if (score < bd) { bd = score; best = c; }
  }
  return best;
}

/** The live arrival at OUR alighting stop on a matched server leg (its end, or an intermediate stop), else null. */
function liveArrival(ride, c, cfg) {
  const to = c.l.to;
  if (to && isFinite(to.lat) && distM(ride.to, to) <= cfg.matchM && c.end != null) return { delay: Math.round((c.end - c.sEnd) / 1000), exact: true };
  for (const s of c.l.intermediateStops || []) {
    if (!isFinite(s.lat) || distM(ride.to, s) > cfg.matchM) continue;
    const a = parseT(s.arrival), sa = parseT(s.scheduledArrival);
    if (a != null && sa != null) return { delay: Math.round((a - sa) / 1000), exact: true };
  }
  return null;
}

/**
 * Our journey + the server's answer → what to show.
 *   { legs: [{ leg (index into journey.legs), matched, live, depDelay, arrDelay, arrExact, cancelled, track, plannedTrack }],
 *     arr (live arrival, ms) | null, risk: [leg index of the ride that may be missed], alt: { start, end, changes, line, from, track, live } | null,
 *     anyLive }
 */
export function mergeLive(journey, json, now = Date.now(), cfg = LIVE_TRANSIT) {
  const legs = serverLegs(json);
  const out = { legs: [], arr: null, risk: [], alt: null, anyLive: false };
  let shift = 0, lastArr = null, lastWait = 0;
  journey.legs.forEach((leg, i) => {
    if (leg.kind !== 'ride') { if (lastArr != null) lastWait = (leg.seconds || 0) * 1000; return; }
    const c = match(leg, legs, cfg);
    const row = { leg: i, matched: !!c, live: !!c?.l.realTime, depDelay: 0, arrDelay: 0, arrExact: false, cancelled: false, track: '', plannedTrack: '' };
    if (c) {
      row.depDelay = c.start != null ? Math.round((c.start - c.sStart) / 1000) : 0;
      const a = liveArrival(leg, c, cfg);
      row.arrDelay = a ? a.delay : row.depDelay; row.arrExact = !!a;
      row.cancelled = c.l.cancelled === true || c.l.from?.cancelled === true;
      row.track = c.l.from?.track || ''; row.plannedTrack = c.l.from?.scheduledTrack || '';
      if (row.live) out.anyLive = true;
    }
    // a connection at risk: the vehicle before arrives (live) later than this one leaves (live), less the walk between
    if (lastArr != null && !row.cancelled) {
      const leaves = leg.dep + row.depDelay * 1000;
      if (lastArr + lastWait > leaves) out.risk.push(i);
    }
    lastArr = leg.arr + row.arrDelay * 1000; lastWait = 0;
    shift = row.arrDelay;
    out.legs.push(row);
  });
  out.arr = journey.arr + shift * 1000;
  if (out.legs.some((r) => r.cancelled)) out.arr = null;
  // the best live alternative between the same stops
  let alt = null;
  for (const it of json?.itineraries || []) {
    const ride = (it.legs || []).filter((l) => !['WALK', 'BIKE', 'CAR', 'RENTAL', 'CAR_PARKING', 'FLEX', 'ODM'].includes(l.mode));
    if (!ride.length || ride.some((l) => l.cancelled === true)) continue;
    const start = parseT(ride[0].startTime), end = parseT(ride[ride.length - 1].endTime);
    if (start == null || end == null || start < now - 60000) continue;
    if (!alt || end < alt.end) alt = { start, end, changes: ride.length - 1, line: ride.map((l) => String(l.routeShortName || l.displayName || l.mode)).join(' → '), from: ride[0].from?.name || '', track: ride[0].from?.track || '', live: ride.some((l) => l.realTime === true) };
  }
  // only worth showing when it is not the same as ours and gets there sooner (or ours is broken)
  if (alt) {
    const ours = out.arr;
    const same = journey.legs.filter((l) => l.kind === 'ride').map((l) => norm(l.route.short)).join('>') === alt.line.split(' → ').map(norm).join('>');
    const lastRide = [...journey.legs].reverse().find((l) => l.kind === 'ride');
    const oursAtStop = ours == null ? null : lastRide.arr + shift * 1000;
    if (same && !out.risk.length && ours != null) alt = null;
    else if (oursAtStop != null && !out.risk.length && alt.end >= oursAtStop - 60000) alt = null;
  }
  out.alt = alt;
  return out;
}

/** "+4 min", "on time", "−1 min" — a delay as a rider reads it. */
export function delayWords(s) {
  const m = Math.round(s / 60);
  if (m === 0) return 'on time';
  return m > 0 ? `+${m} min` : `${m} min`;
}
