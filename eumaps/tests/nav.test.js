// Following a route (web/src/nav.js): snapping a fix to the drawn way, what is passed, the minutes
// left, off the way, arriving; on a transit journey the leg, the stops left, waiting and a missed ride.
// Made-up coordinates; nothing leaves the machine.

import { pathOf, snap, splitAt, journeyPath, Follow, NAV, minutesWords } from '../web/src/nav.js';

export async function navTests({ ok, eq, section }) {
  section('following a route: the way, the fix, the minutes');
  const lat0 = 51.34, lon0 = 12.37, dLon = 0.001 / Math.cos((lat0 * Math.PI) / 180) * 111.19493 / 111.19493; // ≈ 69.5 m per 0.001° here
  const m = (east, north) => [lon0 + east / (111194.93 * Math.cos((lat0 * Math.PI) / 180)), lat0 + north / 111194.93];
  // an L: 400 m east, then 300 m north
  const coords = [m(0, 0), m(200, 0), m(400, 0), m(400, 150), m(400, 300)];
  const path = pathOf(coords);
  ok(Math.abs(path.total - 700) < 1, `the way measures 700 m (${path.total.toFixed(1)})`);
  const at = (e, n) => { const [lon, lat] = m(e, n); return { lat, lon }; };
  let s = snap(path, at(100, 12).lat, at(100, 12).lon);
  ok(Math.abs(s.along - 100) < 1 && Math.abs(s.off - 12) < 1, `a fix 12 m beside the way at 100 m: along ${s.along.toFixed(1)}, off ${s.off.toFixed(1)}`);
  const cut = splitAt(path, 300);
  ok(cut.passed.length === 3 && cut.ahead.length === 4 && Math.abs(cut.passed[2][0] - m(300, 0)[0]) < 1e-9, 'cut at 300 m: passed ends there, ahead starts there');
  // a way that comes back past itself: progress does not jump to the later stretch
  const back = pathOf([m(0, 0), m(300, 0), m(300, 20), m(0, 20)]);
  s = snap(back, at(100, 8).lat, at(100, 8).lon, 0);
  ok(s.along < 150, `on a way that doubles back, a fix near its start stays at the start (${s.along.toFixed(0)} m), not on the return`);
  s = snap(back, at(100, 12).lat, at(100, 12).lon, 500);
  ok(s.along > 500, `once past the turn, the same spot is on the return (${s.along.toFixed(0)} m)`);

  const t0 = Date.UTC(2026, 10, 21, 12, 0);
  const f = new Follow({ kind: 'walk', coords, seconds: 700 / 1.4, metres: 700 }, { now: t0 });
  let st = f.update({ ...at(200, 5), accuracy: 8 }, t0 + 1000);
  eq([Math.round(st.along), st.remainingM, st.remainingS, st.offRoute, st.arrived], [200, 500, Math.round(500 / 1.4), false, false], 'walking: 200 m along, 500 m and 6 min left at the route\'s own pace');
  eq(st.arriveAt, t0 + 1000 + Math.round(500 / 1.4) * 1000, 'the arrival is now + the minutes left');
  ok(st.passed.length >= 2 && Math.abs(st.passed[st.passed.length - 1][0] - m(200, 0)[0]) < 1e-9, 'what is behind is drawn up to you');
  st = f.update({ ...at(150, 3), accuracy: 8 }, t0 + 2000);
  eq(Math.round(st.along), 200, 'a fix that jitters back does not un-pass the way');
  st = f.update({ ...at(260, 0), accuracy: 400 }, t0 + 3000);
  eq([Math.round(st.along), st.fresh], [200, false], 'a fix worse than 120 m moves nothing');
  // off the way: three fixes, twelve seconds
  let k = 0;
  for (const dt of [4000, 8000, 12000]) { st = f.update({ ...at(250, 90), accuracy: 10 }, t0 + 4000 + dt); k++; }
  ok(!st.offRoute, '90 m off for 8 s: not yet');
  st = f.update({ ...at(250, 90), accuracy: 10 }, t0 + 4000 + 17000);
  ok(st.offRoute && st.off >= 85, `90 m off for 13 s and 4 fixes: off the route (${st.off} m)`);
  st = f.update({ ...at(260, 4), accuracy: 10 }, t0 + 30000);
  ok(!st.offRoute && Math.round(st.along) === 260, 'back on the way: on the route again, progress from there');
  st = f.update({ ...at(80, 0), accuracy: 30 }, t0 + 31000);
  ok(!st.offRoute, 'a poor fix (30 m) widens the tolerance accordingly');
  st = f.update({ ...at(398, 290), accuracy: 6 }, t0 + 40000);
  ok(st.arrived && st.remainingS === 0, 'within 30 m of the end: you are there');
  ok(f.expired(t0 + NAV.maxMs + 1) && !f.expired(t0 + 60000), 'following stops by itself after four hours');
  eq([minutesWords(59), minutesWords(600), minutesWords(3900)], ['1 min', '10 min', '1 h 5 min'], 'minutes in words');

  section('following a transit journey: the leg, the stops left, the next change');
  {
    const T = (min) => t0 + min * 60000;
    const stop = (name, e, n, arr, dep = arr, platform = '') => { const [lon, lat] = m(e, n); return { name, lat, lon, arr: T(arr), dep: T(dep), platform }; };
    const A = stop('Start stop', 200, 0, 5, 5, '2'), B = stop('Middle', 600, 0, 7), C = stop('Change', 1000, 0, 9), D = stop('Other', 1000, 400, 14, 14, '1'), E = stop('Last', 1000, 800, 17);
    const j = {
      dep: T(0), arr: T(20), changes: 1, rides: 2,
      legs: [
        { kind: 'walk', from: { name: '', ...at(0, 0) }, to: A, dep: T(0), arr: T(3), seconds: 180, m: 200, edge: 'start' },
        { kind: 'ride', route: { short: '11', kind: 'tram' }, head: 'East', from: A, to: C, dep: T(5), arr: T(9), stops: [A, B, C] },
        { kind: 'walk', from: C, to: { ...C }, dep: T(9), arr: T(10), seconds: 60, m: 0, edge: 'change' },
        { kind: 'ride', route: { short: '70', kind: 'bus' }, head: 'North', from: C, to: E, dep: T(12), arr: T(17), stops: [C, D, E] },
        { kind: 'walk', from: E, to: { name: 'Café', ...at(1000, 900) }, dep: T(17), arr: T(20), seconds: 180, m: 100, edge: 'end' },
      ],
    };
    const jp = journeyPath(j);
    eq(jp.legs.map((g) => [g.kind, Math.round(g.start), Math.round(g.end)]), [['walk', 0, 200], ['ride', 200, 1000], ['walk', 1000, 1000], ['ride', 1000, 1800], ['walk', 1800, 1900]], 'the legs along the joined way');
    const fo = new Follow({ kind: 'transit', journey: j }, { now: T(0) });
    let s1 = fo.update({ ...at(80, 3), accuracy: 10 }, T(1));
    eq([s1.leg.kind, s1.leg.next?.leg.route.short, s1.remainingS, s1.arriveAt], ['walk', '11', 19 * 60, T(20)], 'walking to the first stop: the tram next, 19 min to the arrival');
    s1 = fo.update({ ...at(205, 2), accuracy: 10 }, T(4));
    ok(s1.leg.waiting && s1.leg.ride.leg.route.short === '11', 'at the stop before the tram leaves: waiting for Tram 11');
    s1 = fo.update({ ...at(500, 3), accuracy: 15 }, T(6.5));
    eq([s1.leg.kind, s1.leg.ride?.leg.route.short, s1.leg.stopsLeft, s1.leg.next?.leg.route.short], ['ride', '11', 2, '70'], 'on the tram past the start: 2 stops left (Middle, Change), then Bus 70');
    s1 = fo.update({ ...at(1000, 5), accuracy: 15 }, T(9.5));
    ok(s1.leg.next?.leg.route.short === '70' && !s1.leg.missed, 'at the change: the bus next');
    s1 = fo.update({ ...at(1000, 5), accuracy: 15 }, T(13.5));
    ok(s1.leg.missed && s1.arriveAt == null, 'still at the change 90 s after the bus left: missed — no arrival is promised');
    const live = { arr: T(23), legs: [] };
    const fl = new Follow({ kind: 'transit', journey: j, live }, { now: T(0) });
    eq(fl.update({ ...at(80, 3), accuracy: 10 }, T(1)).arriveAt, T(23), 'with live times, the live arrival');
    s1 = fo.update({ ...at(1000, 300), accuracy: 15 }, T(13.8));
    ok(s1.leg.ride?.leg.route.short === '70' && s1.leg.stopsLeft === 2 && !s1.leg.next, 'on the bus after all: 2 stops left, no further change');
  }
}
