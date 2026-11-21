// Journeys on a baked timetable, on the device: RAPTOR (Delling, Pajor, Werneck — "Round-Based
// Public Transit Routing", 2012). Round k finds the earliest arrival at every stop with at
// most k vehicles; the rounds together give the Pareto set "time vs changes" for free.
// Arrive-by runs the same rounds backwards (latest departure).
//
// From a POINT to a POINT: the walk to the stops near the start and from the stops near the
// end is the straight line × 1.3 at 4.8 km/h (the estimate the app states everywhere else);
// so is a walking link between stops the feed does not time itself.
//
// Times inside are seconds after midnight of the query's local date on the city's clocks;
// a trip of the day before (past midnight) or the day after is offset by ∓ 86 400 s.
// No DOM in here.

import { NO_BOARD, NO_ALIGHT, momentOf, localOf } from './timetable.js';

export const TRANSIT = {
  walkKmh: 4.8, detour: 1.3,
  /** Stops this near the start or the end are walked to (m); widened once when none is. */
  accessM: 1000, accessWideM: 2000,
  /** At most this many stops are tried at each end (nearest first). */
  accessMax: 80,
  /** At most this many vehicles in one journey (changes = vehicles − 1). */
  maxRides: 5,
  /** Depart-at / arrive-by: this many runs, each starting just after the last journey found. */
  runs: 3,
  /** Rows: stops this near a place count for it (m); the rounds stop at this many vehicles. */
  placeM: 800, manyRides: 4,
  /** A walk-only answer is offered up to this many metres. */
  walkOnlyM: 4000,
  /** A journey with more changes is shown only when it gets there at least this much sooner, per extra change (ms). */
  slackMs: 300000,
  // ── worth taking at all (Jim, 2026-11-20: "it had me walk to a place take a bus a stop away
  // and walk back") — walking straight there is ALWAYS the baseline a journey has to beat. ──
  /** Transit must get there at least this much sooner than walking all the way (s)… */
  minSaveSec: 180,
  /** …or this share of the walk, when that is more (a long walk asks a bigger gain). */
  minSaveShare: 0.15,
  /** Every boarding after the first costs this much more gain (s): a change is effort and risk. */
  boardSec: 120,
  /** One ride must beat walking its own stretch (from where the person stands at its stop to the next stop boarded, or the end) by this much (s). */
  minRideSaveSec: 120,
};

const INF = 1 << 30, NEG = -(1 << 30), DAY = 86400;

export function walkSeconds(m, cfg = TRANSIT) { return Math.ceil((m * cfg.detour) / (cfg.walkKmh / 3.6)); }

/** What a journey with `rides` vehicles must gain over walking all the way (`walkSec`), in seconds. */
export function neededGain(walkSec, rides, cfg = TRANSIT) {
  return Math.max(cfg.minSaveSec, Math.round(walkSec * cfg.minSaveShare)) + cfg.boardSec * Math.max(0, rides - 1);
}

/** The trip of pattern p that leaves position i first at or after t (query seconds) → [trip, dayOffset, absDep] | null. */
function earliestTrip(tt, day, p, i, t) {
  const a = tt.a, ts = a.ptTrips[p], te = a.ptTrips[p + 1];
  let bk = -1, bo = 0, babs = INF;
  for (let o = -1; o <= 1; o++) {
    const d = day + o;
    if (d < 0 || d >= tt.bitDays) continue;
    const want = t - o * DAY;
    let lo = ts, hi = te;
    while (lo < hi) { const mid = (lo + hi) >> 1; if (tt.depAt(mid, i) < want) lo = mid + 1; else hi = mid; }
    for (let k = lo; k < te; k++) {
      const abs = tt.depAt(k, i) + o * DAY;
      if (abs >= babs) break;
      if (tt.runs(a.trSvc[k], d)) { bk = k; bo = o; babs = abs; break; }
    }
  }
  return bk < 0 ? null : [bk, bo, babs];
}

/** The trip of pattern p that reaches position i last at or before t → [trip, dayOffset, absArr] | null. */
function latestTrip(tt, day, p, i, t) {
  const a = tt.a, ts = a.ptTrips[p], te = a.ptTrips[p + 1];
  let bk = -1, bo = 0, babs = NEG;
  for (let o = -1; o <= 1; o++) {
    const d = day + o;
    if (d < 0 || d >= tt.bitDays) continue;
    const want = t - o * DAY;
    let lo = ts, hi = te; // first trip with arr > want
    while (lo < hi) { const mid = (lo + hi) >> 1; if (tt.arrAt(mid, i) <= want) lo = mid + 1; else hi = mid; }
    for (let k = lo - 1; k >= ts; k--) {
      const abs = tt.arrAt(k, i) + o * DAY;
      if (abs <= babs) break;
      if (tt.runs(a.trSvc[k], d)) { bk = k; bo = o; babs = abs; break; }
    }
  }
  return bk < 0 ? null : [bk, bo, babs];
}

function rounds(K, N) {
  const R = [];
  for (let k = 0; k <= K; k++) {
    R.push({
      ride: new Int32Array(N).fill(INF), pat: new Int32Array(N).fill(-1), trip: new Int32Array(N).fill(-1), off: new Int8Array(N),
      bpos: new Uint16Array(N), apos: new Uint16Array(N),
      walk: new Int32Array(N).fill(INF), wfrom: new Int32Array(N).fill(-1),
      ready: new Int32Array(N).fill(INF), via: new Uint8Array(N), vk: new Uint8Array(N),
    });
  }
  return R;
}

/**
 * Forward rounds from `access` ([[stop, seconds]]) leaving at t0, on window day `day`.
 * egress: Map(stop → seconds) or null (rows: every stop). → { R, target: [{k, arr, stop}], best }
 */
export function forward(tt, day, t0, access, egress, K, bound = INF) {
  const a = tt.a, N = tt.nStops, P = tt.nPatterns;
  const R = rounds(K, N);
  const best = new Int32Array(N).fill(INF), bestRide = new Int32Array(N).fill(INF);
  const target = [];
  // `bound`: nothing that reaches the end at or after it is wanted (walking gets there by then) — pruned like a found journey
  let bestTarget = bound;
  let marked = [];
  const r0 = R[0];
  for (const [s, sec] of access) {
    const v = t0 + sec;
    if (v < r0.ready[s]) { if (r0.ready[s] === INF) marked.push(s); r0.ready[s] = v; r0.via[s] = 3; r0.vk[s] = 0; best[s] = Math.min(best[s], v); }
  }
  const qPos = new Int32Array(P).fill(-1);
  for (let k = 1; k <= K && marked.length; k++) {
    const prev = R[k - 1], cur = R[k];
    cur.ready.set(prev.ready); cur.via.set(prev.via); cur.vk.set(prev.vk);
    const qList = [];
    for (const s of marked) for (let j = tt.spPatStart[s]; j < tt.spPatStart[s + 1]; j++) {
      const p = tt.spPat[j], pos = tt.spPos[j];
      if (qPos[p] < 0) { qPos[p] = pos; qList.push(p); } else if (pos < qPos[p]) qPos[p] = pos;
    }
    const rideMarked = [];
    let tk = { arr: INF, stop: -1 };
    for (const p of qList) {
      const base = a.ptStops[p], n = a.ptStops[p + 1] - base;
      let trip = -1, off = 0, bpos = 0, curDep = INF;
      for (let i = qPos[p]; i < n; i++) {
        const s = a.psStop[base + i], fl = a.psFlags[base + i];
        if (trip >= 0 && !(fl & NO_ALIGHT)) {
          const arr = tt.arrAt(trip, i) + off * DAY;
          if (arr < bestRide[s] && arr < bestTarget) {
            if (cur.ride[s] === INF) rideMarked.push(s);
            cur.ride[s] = arr; bestRide[s] = arr; if (arr < best[s]) best[s] = arr; cur.pat[s] = p; cur.trip[s] = trip; cur.off[s] = off; cur.bpos[s] = bpos; cur.apos[s] = i;
            const e = egress ? egress.get(s) : undefined;
            if (e !== undefined && arr + e < bestTarget) bestTarget = arr + e;
          }
        }
        if (trip >= 0) curDep = tt.depAt(trip, i) + off * DAY;
        const r = prev.ready[s];
        if (r < INF && !(fl & NO_BOARD) && r < curDep) {
          const f = earliestTrip(tt, day, p, i, r);
          if (f && f[2] < curDep) { trip = f[0]; off = f[1]; bpos = i; curDep = f[2]; }
        }
      }
      qPos[p] = -1;
    }
    // walks out of the stops just reached
    const walkMarked = [];
    for (const s of rideMarked) {
      const t = cur.ride[s];
      for (let j = a.fpStart[s]; j < a.fpStart[s + 1]; j++) {
        const q = a.fpTo[j], v = t + a.fpSec[j];
        if (v < cur.ready[q] && v < cur.walk[q]) { if (cur.walk[q] === INF) walkMarked.push(q); cur.walk[q] = v; cur.wfrom[q] = s; if (v < best[q]) best[q] = v; }
      }
    }
    const next = [];
    for (const s of rideMarked) {
      const e = egress ? egress.get(s) : undefined;
      if (e !== undefined && cur.ride[s] + e < tk.arr) tk = { arr: cur.ride[s] + e, stop: s };
      const v = cur.ride[s] + a.spChange[s];
      if (v < cur.ready[s]) { cur.ready[s] = v; cur.via[s] = 1; cur.vk[s] = k; next.push(s); }
    }
    for (const s of walkMarked) {
      const v = cur.walk[s];
      if (v < cur.ready[s]) { cur.ready[s] = v; cur.via[s] = 2; cur.vk[s] = k; next.push(s); }
    }
    marked = [...new Set(next)];
    if (egress) target.push({ k, ...tk });
  }
  return { R, target, best };
}

/** Backward rounds for arrive-by: latest departures that still reach the end by tA. */
export function backward(tt, day, tA, egress, access, K, bound = NEG) {
  const a = tt.a, N = tt.nStops, P = tt.nPatterns;
  const R = [];
  for (let k = 0; k <= K; k++) R.push({
    ride: new Int32Array(N).fill(NEG), pat: new Int32Array(N).fill(-1), trip: new Int32Array(N).fill(-1), off: new Int8Array(N),
    bpos: new Uint16Array(N), apos: new Uint16Array(N),
    walk: new Int32Array(N).fill(NEG), wto: new Int32Array(N).fill(-1),
    ready: new Int32Array(N).fill(NEG), via: new Uint8Array(N), vk: new Uint8Array(N),
  });
  const best = new Int32Array(N).fill(NEG), bestRide = new Int32Array(N).fill(NEG);
  const source = [];
  let bestSource = bound; // nothing that has to leave at or before it is wanted (walking may leave then)
  let marked = [];
  for (const [s, sec] of egress) {
    const v = tA - sec;
    if (v > R[0].ready[s]) { if (R[0].ready[s] === NEG) marked.push(s); R[0].ready[s] = v; R[0].via[s] = 3; best[s] = Math.max(best[s], v); }
  }
  const qPos = new Int32Array(P).fill(-1);
  for (let k = 1; k <= K && marked.length; k++) {
    const prev = R[k - 1], cur = R[k];
    cur.ready.set(prev.ready); cur.via.set(prev.via); cur.vk.set(prev.vk);
    const qList = [];
    for (const s of marked) for (let j = tt.spPatStart[s]; j < tt.spPatStart[s + 1]; j++) {
      const p = tt.spPat[j], pos = tt.spPos[j];
      if (qPos[p] < 0) { qPos[p] = pos; qList.push(p); } else if (pos > qPos[p]) qPos[p] = pos;
    }
    const rideMarked = [];
    let sk = { dep: NEG, stop: -1 };
    for (const p of qList) {
      const base = a.ptStops[p];
      let trip = -1, off = 0, apos = 0, curArr = NEG;
      for (let i = qPos[p]; i >= 0; i--) {
        const s = a.psStop[base + i], fl = a.psFlags[base + i];
        if (trip >= 0 && !(fl & NO_BOARD)) {
          const dep = tt.depAt(trip, i) + off * DAY;
          if (dep > bestRide[s] && dep > bestSource) {
            if (cur.ride[s] === NEG) rideMarked.push(s);
            cur.ride[s] = dep; bestRide[s] = dep; if (dep > best[s]) best[s] = dep; cur.pat[s] = p; cur.trip[s] = trip; cur.off[s] = off; cur.bpos[s] = i; cur.apos[s] = apos;
            const e = access.get(s);
            if (e !== undefined && dep - e > bestSource) bestSource = dep - e;
          }
        }
        if (trip >= 0) curArr = tt.arrAt(trip, i) + off * DAY;
        const r = prev.ready[s];
        if (r > NEG && !(fl & NO_ALIGHT) && r > curArr) {
          const f = latestTrip(tt, day, p, i, r);
          if (f && f[2] > curArr) { trip = f[0]; off = f[1]; apos = i; curArr = f[2]; }
        }
      }
      qPos[p] = -1;
    }
    const walkMarked = [];
    for (const s of rideMarked) {
      const t = cur.ride[s];
      for (let j = tt.rfStart[s]; j < tt.rfStart[s + 1]; j++) {
        const q = tt.rfFrom[j], v = t - tt.rfSec[j];
        if (v > cur.ready[q] && v > cur.walk[q]) { if (cur.walk[q] === NEG) walkMarked.push(q); cur.walk[q] = v; cur.wto[q] = s; if (v > best[q]) best[q] = v; }
      }
    }
    const next = [];
    for (const s of rideMarked) {
      const e = access.get(s);
      if (e !== undefined && cur.ride[s] - e > sk.dep) sk = { dep: cur.ride[s] - e, stop: s };
      const v = cur.ride[s] - a.spChange[s];
      if (v > cur.ready[s]) { cur.ready[s] = v; cur.via[s] = 1; cur.vk[s] = k; next.push(s); }
    }
    for (const s of walkMarked) {
      const v = cur.walk[s];
      if (v > cur.ready[s]) { cur.ready[s] = v; cur.via[s] = 2; cur.vk[s] = k; next.push(s); }
    }
    marked = [...new Set(next)];
    source.push({ k, ...sk });
  }
  return { R, source, best };
}

// ── journeys ──────────────────────────────────────────────────────────────
function rideLeg(tt, p, trip, off, b, e) {
  const a = tt.a, base = a.ptStops[p];
  const stops = [];
  for (let i = b; i <= e; i++) { const s = a.psStop[base + i]; stops.push({ stop: s, arr: tt.arrAt(trip, i) + off * DAY, dep: tt.depAt(trip, i) + off * DAY }); }
  return { kind: 'ride', pattern: p, trip, off, route: a.ptRoute[p], head: tt.headsigns[a.trHead[trip]] || '', from: stops[0].stop, to: stops[stops.length - 1].stop, dep: stops[0].dep, arr: stops[stops.length - 1].arr, stops };
}

/** Legs (query seconds, stop indices) of the forward journey ending with a ride into `stop` in round k. */
function legsForward(tt, R, k, stop) {
  const legs = [];
  let s = stop, kk = k, via = 1;
  for (let guard = 0; guard < 20; guard++) {
    if (via === 1) {
      const r = R[kk];
      const leg = rideLeg(tt, r.pat[s], r.trip[s], r.off[s], r.bpos[s], r.apos[s]);
      legs.unshift(leg);
      const sb = leg.from, pr = R[kk - 1];
      via = pr.via[sb]; const vk = pr.vk[sb];
      if (via === 3) { legs.unshift({ kind: 'access', to: sb, arr: pr.ready[sb] }); break; }
      if (via === 2) { const f = R[vk].wfrom[sb]; legs.unshift({ kind: 'walk', from: f, to: sb, dep: R[vk].ride[f], arr: R[vk].walk[sb] }); s = f; kk = vk; via = 1; continue; }
      s = sb; kk = vk; via = 1; continue;
    }
    break;
  }
  return legs;
}

function legsBackward(tt, R, k, stop) {
  const legs = [];
  let s = stop, kk = k;
  for (let guard = 0; guard < 20; guard++) {
    const r = R[kk];
    const leg = rideLeg(tt, r.pat[s], r.trip[s], r.off[s], r.bpos[s], r.apos[s]);
    legs.push(leg);
    const sa = leg.to, pr = R[kk - 1];
    const via = pr.via[sa], vk = pr.vk[sa];
    if (via === 3) { legs.push({ kind: 'egress', from: sa, dep: leg.arr }); break; }
    if (via === 2) { const t = R[vk].wto[sa]; legs.push({ kind: 'walk', from: sa, to: t, dep: R[vk].walk[sa], arr: R[vk].ride[t] }); s = t; kk = vk; continue; }
    s = sa; kk = vk;
  }
  return legs;
}

/** Raw legs → a journey in moments and names. */
function dress(tt, raw, ctx) {
  const { from, to, y, m, d, tz, accessSec, egressSec } = ctx;
  const at = (secs) => momentOf(y, m, d, secs, tz);
  const place = (s) => ({ stop: s, name: tt.stopName(s), platform: tt.platform(s), lat: tt.lat[s], lon: tt.lon[s] });
  const rides = raw.filter((l) => l.kind === 'ride');
  const first = rides[0], last = rides[rides.length - 1];
  const legs = [];
  const acc = accessSec.get(first.from);
  const accM = tt.distM(from.lat, from.lon, tt.lat[first.from], tt.lon[first.from]);
  legs.push({ kind: 'walk', from: { name: from.name || '', lat: from.lat, lon: from.lon }, to: place(first.from), dep: at(first.dep - acc), arr: at(first.dep), seconds: acc, m: Math.round(accM), edge: 'start' });
  for (const l of raw) {
    if (l.kind === 'ride') {
      legs.push({
        kind: 'ride', route: tt.route(l.route), head: l.head, from: place(l.from), to: place(l.to), dep: at(l.dep), arr: at(l.arr),
        stops: l.stops.map((x) => ({ ...place(x.stop), arr: at(x.arr), dep: at(x.dep) })),
        trip: { pattern: l.pattern, trip: l.trip, day: ctx.day + l.off },
      });
    } else if (l.kind === 'walk') {
      const a = l.from, b = l.to;
      const sec = l.arr - l.dep;
      // a walk is drawn from the moment the vehicle arrived; what is spare is waiting, shown by the times
      legs.push({ kind: 'walk', from: place(a), to: place(b), dep: at(l.dep), arr: at(l.dep + sec), seconds: sec, m: Math.round(tt.distM(tt.lat[a], tt.lon[a], tt.lat[b], tt.lon[b])), edge: 'change' });
    }
  }
  const eg = egressSec.get(last.to);
  legs.push({ kind: 'walk', from: place(last.to), to: { name: to.name || '', lat: to.lat, lon: to.lon }, dep: at(last.arr), arr: at(last.arr + eg), seconds: eg, m: Math.round(tt.distM(tt.lat[last.to], tt.lon[last.to], to.lat, to.lon)), edge: 'end' });
  return { dep: legs[0].dep, arr: legs[legs.length - 1].arr, changes: rides.length - 1, rides: rides.length, legs, sig: rides.map((r) => `${r.trip}@${ctx.day + r.off}`).join('|') };
}

export function endStops(tt, p, cfg = TRANSIT) {
  let near = tt.near(p.lat, p.lon, cfg.accessM);
  if (!near.length) near = tt.near(p.lat, p.lon, cfg.accessWideM);
  const m = new Map();
  for (const [s, d] of near.slice(0, cfg.accessMax)) m.set(s, walkSeconds(d, cfg));
  return m;
}

/**
 * Journeys from a point to a point → { journeys, walk, outside, window }.
 * q: { from: {lat, lon, name?}, to: {…}, at: ms, arriveBy?: bool, maxRides?, runs? }
 * journeys: Pareto-best per run (time vs changes), several runs for later / earlier
 * alternatives; dominated and repeated ones dropped; sorted by departure.
 */
export function plan(tt, q, cfg = TRANSIT) {
  const tz = tt.meta.tz;
  const { y, m, d, s: secs } = localOf(q.at, tz);
  const day = tt.dayIndex(y, m, d);
  const window = { start: tt.meta.start, days: tt.meta.days };
  const directM = tt.distM(q.from.lat, q.from.lon, q.to.lat, q.to.lon);
  const walkSec = walkSeconds(directM, cfg);
  const walk = directM <= cfg.walkOnlyM ? { seconds: walkSec, m: Math.round(directM) } : null;
  if (day < 1 || day >= tt.bitDays) return { journeys: [], walk, outside: true, window };
  const accessSec = endStops(tt, q.from, cfg), egressSec = endStops(tt, q.to, cfg);
  const K = q.maxRides || cfg.maxRides;
  const ctx = { from: q.from, to: q.to, y, m, d, tz, accessSec, egressSec, day };
  const found = [];
  // Walking straight there is the baseline: no search goes on for what arrives no sooner than it would
  // (leave-at), or must leave no later than it would (arrive-by), less the least gain worth a ride.
  const least = neededGain(walkSec, 1, cfg);
  const bound = q.arriveBy ? secs - walkSec + least : secs + walkSec - least;
  let t = secs;
  for (let run = 0; run < (q.runs || cfg.runs); run++) {
    const got = [];
    if (!q.arriveBy) {
      const { R, target } = forward(tt, day, t, [...accessSec], egressSec, K, bound);
      let bestArr = INF;
      for (const tg of target) if (tg.stop >= 0 && tg.arr < bestArr) { bestArr = tg.arr; got.push(dress(tt, legsForward(tt, R, tg.k, tg.stop), ctx)); }
      if (!got.length) break;
      found.push(...got);
      // the next run leaves just after the earliest of these left
      const leave = Math.min(...got.map((j) => j.dep));
      t = Math.round((leave - momentOf(y, m, d, 0, tz)) / 1000) + 60;
    } else {
      const { R, source } = backward(tt, day, t, egressSec, accessSec, K, bound);
      let bestDep = NEG;
      for (const sc of source) if (sc.stop >= 0 && sc.dep > bestDep) { bestDep = sc.dep; got.push(dress(tt, legsBackward(tt, R, sc.k, sc.stop), ctx)); }
      if (!got.length) break;
      found.push(...got);
      const lastArr = Math.max(...got.map((j) => j.arr));
      t = Math.round((lastArr - momentOf(y, m, d, 0, tz)) / 1000) - 60;
    }
  }
  const worth = found.filter((j) => worthTaking(j, q, walkSec, cfg));
  return { journeys: tidy(worth, !!q.arriveBy, cfg.slackMs), walk, outside: false, window, walkSec, dropped: found.length - worth.length };
}

/**
 * Is this journey worth taking over walking? (Jim, 2026-11-20: "walk to a place, take a bus a stop
 * away and walk back".) Two rules:
 *  1. the whole journey beats walking all the way by `neededGain` (more for each extra boarding) —
 *     leave-at: it arrives that much sooner than walking from the asked moment; arrive-by: it lets
 *     the person leave that much later;
 *  2. every ride beats walking its own stretch: from the moment the person is at its stop, walking
 *     straight to where the journey next needs to be (the next ride's stop, or the end) would not
 *     get there `minRideSaveSec` later than riding does.
 */
export function worthTaking(j, q, walkSec, cfg = TRANSIT) {
  const need = neededGain(walkSec, j.rides, cfg) * 1000;
  if (q.arriveBy ? j.dep - need < q.at - walkSec * 1000 : j.arr + need > q.at + walkSec * 1000) return false;
  return !pointlessRide(j, cfg);
}

/** The index (in j.legs) of the first ride that walking its stretch would do as well, else -1 → as a boolean via `>= 0`. */
export function pointlessRideAt(j, cfg = TRANSIT) {
  const L = j.legs;
  const distM = (a, b) => {
    const R = 6371008.8, r = Math.PI / 180;
    const x = (b.lon - a.lon) * r * Math.cos(((a.lat + b.lat) / 2) * r), y = (b.lat - a.lat) * r;
    return Math.sqrt(x * x + y * y) * R;
  };
  for (let i = 0; i < L.length; i++) {
    if (L[i].kind !== 'ride') continue;
    const at = i > 0 ? Math.min(L[i - 1].arr, L[i].dep) : L[i].dep; // when the person is at its stop
    let n = i + 1;
    while (n < L.length && L[n].kind !== 'ride') n++;
    const anchor = n < L.length ? L[n].from : L[L.length - 1].to;
    const byRide = n < L.length ? L[n - 1].arr : L[L.length - 1].arr; // when riding gets the person there
    const byFoot = at + walkSeconds(distM(L[i].from, anchor), cfg) * 1000;
    if (byFoot < byRide + cfg.minRideSaveSec * 1000) return i;
  }
  return -1;
}
export function pointlessRide(j, cfg = TRANSIT) { return pointlessRideAt(j, cfg) >= 0; }

/** Metres walked in a journey (0 when its legs do not say). */
export function walkedM(j) { return (j.legs || []).reduce((s, l) => s + (l.kind === 'walk' ? l.m || 0 : 0), 0); }

/**
 * Drop repeats and journeys another beats on every count: leaves no earlier, arrives no later,
 * changes no more, walks no more (by more than 50 m). With slack: a journey with more changes that
 * gets there less than `slackMs` per extra change sooner than one with fewer (leaving no earlier,
 * walking no more) goes too — fewer changes are preferred within the slack.
 */
export function tidy(list, arriveBy = false, slackMs = 0) {
  const bySig = new Map();
  for (const j of list) if (!bySig.has(j.sig)) bySig.set(j.sig, j);
  const all = [...bySig.values()];
  const w = new Map(all.map((j) => [j, walkedM(j)]));
  const beats = (o, j) => {
    if (o === j || o.dep < j.dep || o.changes > j.changes || w.get(o) > w.get(j) + 50) return false;
    const fewer = j.changes - o.changes;
    if (o.arr > j.arr + (fewer > 0 ? slackMs * fewer : 0)) return false;
    return o.dep > j.dep || o.arr < j.arr || fewer > 0 || w.get(o) < w.get(j) - 50;
  };
  const out = all.filter((j) => !all.some((o) => beats(o, j)));
  return out.sort((x, y) => (arriveBy ? y.arr - x.arr : x.dep - y.dep) || x.arr - y.arr || x.changes - y.changes);
}

/**
 * Minutes by transit from one point to many (the list's rows), leaving at `at`:
 * targets = [lat, lon, lat, lon, …] → Float32Array of seconds (NaN = no journey within reach).
 * Walking all the way counts unless transit beats it by the least gain worth a ride (`neededGain`).
 */
export function reachMany(tt, from, at, targets, cfg = TRANSIT) {
  const n = targets.length / 2, out = new Float32Array(n).fill(NaN);
  const { y, m, d, s: t0 } = localOf(at, tt.meta.tz);
  const day = tt.dayIndex(y, m, d);
  const access = endStops(tt, from, cfg);
  let best = null;
  if (day >= 1 && day < tt.bitDays) best = forward(tt, day, t0, [...access], null, cfg.manyRides).best;
  for (let i = 0; i < n; i++) {
    const lat = targets[2 * i], lon = targets[2 * i + 1];
    const foot = walkSeconds(tt.distM(from.lat, from.lon, lat, lon), cfg);
    let v = foot;
    if (best) for (const [s, dm] of tt.near(lat, lon, cfg.placeM)) { if (best[s] < INF) { const w = best[s] - t0 + walkSeconds(dm, cfg); if (w < v) v = w; } }
    // transit counts only when it is worth a ride (the same least gain as a journey's): else on foot
    out[i] = v < foot && foot - v >= neededGain(foot, 1, cfg) ? v : foot;
  }
  return out;
}

/**
 * The next departures from the stops at a point (a station, a stop, a place beside one): what a
 * board at the stop would say (Jim, 2026-11-20: "when's the next tram"). Every line through the
 * stops within `radiusM`, every trip that may be boarded there from `at` on, soonest first.
 * q: { lat, lon, at: ms, radiusM?, n?, withinMin? } → { stops: [names], rows: [{ dep (ms), route, head, stop, platform }] }
 */
export function departures(tt, q, cfg = TRANSIT) {
  const tz = tt.meta.tz, a = tt.a;
  const { y, m, d, s: secs } = localOf(q.at, tz);
  const day = tt.dayIndex(y, m, d);
  const out = { stops: [], rows: [], outside: day < 1 || day >= tt.bitDays };
  if (out.outside) return out;
  const near = tt.near(q.lat, q.lon, q.radiusM || 150).slice(0, 24);
  const until = secs + (q.withinMin || 90) * 60, n = q.n || 16;
  const seen = new Set();
  out.near = near.map(([s]) => s); // our stop indices (a live feed's alerts are matched on them)
  for (const [s] of near) {
    const name = tt.stopName(s);
    if (!out.stops.includes(name)) out.stops.push(name);
    for (let j = tt.spPatStart[s]; j < tt.spPatStart[s + 1]; j++) {
      const p = tt.spPat[j], i = tt.spPos[j], base = a.ptStops[p];
      if (i >= a.ptStops[p + 1] - base - 1 || a.psFlags[base + i] & NO_BOARD) continue; // its last stop, or no boarding here
      let t = secs;
      for (let k = 0; k < 4; k++) {
        const f = earliestTrip(tt, day, p, i, t);
        if (!f || f[2] > until) break;
        const [trip, off, abs] = f;
        const key = `${trip}@${off}`;
        if (!seen.has(key)) { seen.add(key); out.rows.push({ dep: momentOf(y, m, d, abs, tz), route: tt.route(a.ptRoute[p]), head: tt.headsigns[a.trHead[trip]] || '', stop: name, platform: tt.platform(s), trip: { pattern: p, trip, day: day + off, pos: i } }); }
        t = abs + 1;
      }
    }
  }
  out.rows.sort((x, z) => x.dep - z.dep);
  out.rows = out.rows.slice(0, n);
  return out;
}
