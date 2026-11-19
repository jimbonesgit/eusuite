// Transit tests (part of tests/engine.test.js's run): the baked timetable of the made-up network
// in tests/test_bake_transit.py (its drawing is in that file), journeys with known answers, the
// router against a BRUTE-FORCE search on the same network, and the live layer against SCRIPTED
// server answers written from MOTIS's documented shape. Nothing here leaves the machine.

import { decodeTimetable, gunzipBytes, Timetable, momentOf, localOf, NO_BOARD, NO_ALIGHT } from '../web/src/transit/timetable.js';
import { plan, forward, backward, endStops, reachMany, walkSeconds, tidy, TRANSIT } from '../web/src/transit/raptor.js';
import { TransitEngine } from '../web/src/transit/engine.js';
import { Shelf, MemoryShelfStore, parseCatalogue, cityState, newerIn, endOf, sizeWords, dayWords, sha256Hex, TIMETABLES } from '../web/src/transit/shelf.js';
import { liveUrl, mergeLive, delayWords } from '../web/src/transit/live.js';
import { RouteServices, liveServer, ROUTE, minutesLegend, TRANSITOUS_CONTACT, TRANSIT_CLIENT } from '../web/src/route.js';
import { journeyFeatures, journeyCoords, lineLabel, lineColor, renderTransitPlan, timetableCredit } from '../web/src/transit/view.js';
import { whatLeaves } from '../web/src/ui.js';
import { fmtDistance } from '../web/src/places.js';

const FIX = '/tests/fixtures/transit/';
const DAY = 86400, INF = 1 << 30;

/** Every journey, by exhaustion: all trips (not only the first), the same model as the router — walk to a stop, ride, then change at the stop or walk ONE footpath, ride … walk to the end. → best arrival per number of rides (cumulative). */
function brute(tt, day, t0, access, egress, K) {
  const a = tt.a, best = new Array(K + 1).fill(INF), memo = new Map();
  const visit = (s, t, r) => {
    const key = s * 16 + r;
    if (memo.has(key) && memo.get(key) <= t) return;
    memo.set(key, t);
    if (r === K) return;
    for (let j = tt.spPatStart[s]; j < tt.spPatStart[s + 1]; j++) {
      const p = tt.spPat[j], i = tt.spPos[j], base = a.ptStops[p], n = a.ptStops[p + 1] - base;
      if (a.psFlags[base + i] & NO_BOARD) continue;
      for (let o = -1; o <= 1; o++) {
        const d = day + o;
        for (let k = a.ptTrips[p]; k < a.ptTrips[p + 1]; k++) {
          if (!tt.runs(a.trSvc[k], d)) continue;
          if (tt.depAt(k, i) + o * DAY < t) continue;
          for (let e = i + 1; e < n; e++) {
            if (a.psFlags[base + e] & NO_ALIGHT) continue;
            const sj = a.psStop[base + e], arr = tt.arrAt(k, e) + o * DAY;
            const eg = egress.get(sj);
            if (eg !== undefined && arr + eg < best[r + 1]) best[r + 1] = arr + eg;
            visit(sj, arr + a.spChange[sj], r + 1);
            for (let f = a.fpStart[sj]; f < a.fpStart[sj + 1]; f++) visit(a.fpTo[f], arr + a.fpSec[f], r + 1);
          }
        }
      }
    }
  };
  for (const [s, sec] of access) visit(s, t0 + sec, 0);
  for (let k = 1; k <= K; k++) best[k] = Math.min(best[k], best[k - 1]);
  return best;
}

export async function transitTests({ ok, eq, section }) {
  const town = await (await fetch(`${FIX}town.json`)).json();
  const P = (id, name) => ({ lat: town.stops[id][0], lon: town.stops[id][1], name: name || id });
  const at = (y, m, d, h, mi = 0, s = 0) => momentOf(y, m, d, h * 3600 + mi * 60 + s, town.tz);
  const hm = (ms) => new Intl.DateTimeFormat('en-GB', { timeZone: town.tz, hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23' }).format(new Date(ms));

  section('transit: the baked timetable is read');
  const catalogue = await (await fetch(`${FIX}transit/catalogue.json`)).json();
  const townEntry = catalogue.cities[0];
  const townBytes = await (await fetch(`${FIX}transit/${townEntry.file}`)).arrayBuffer();
  const u = await gunzipBytes(townBytes);
  const tt = new Timetable(decodeTimetable(u));
  eq([tt.nStops, tt.meta.counts.stations, tt.meta.start, tt.meta.days, tt.meta.tz], [13, 12, '20261116', 14, 'Europe/Berlin'], 'stops, stations, window and zone as the baker wrote them');
  const nameOf = (id) => ({ A1: 'West', A2: 'Second', 'C:A': 'Centre', 'C:B': 'Centre', A4: 'Fourth', A5: 'East', B1: 'North End', B2: 'North', B4: 'South', B5: 'South End', Dm: 'Mill', E1: 'Harbour', E2: 'Lighthouse' }[id]);
  const stopOf = (id) => { const [lat, lon] = town.stops[id]; return tt.near(lat, lon, 5)[0][0]; };
  ok(['A1', 'C:A', 'C:B', 'E2'].every((id) => tt.stopName(stopOf(id)) === nameOf(id)) && tt.platform(stopOf('C:B')) === '2', 'stop names come from their station; platform codes are kept');
  {
    const r = tt.route(tt.a.ptRoute[tt.spPat[tt.spPatStart[stopOf('A1')]]]);
    ok(['1', '22', 'D', 'E'].includes(r.short), 'routes carry their short names');
    const one = [...Array(tt.meta.counts.routes).keys()].map((i) => tt.route(i)).find((x) => x.short === '1');
    eq([one.kind, one.color, one.text, one.long], ['tram', '#c0392b', '#ffffff', 'Tram One'], 'a tram line with its colours');
    ok([...Array(tt.meta.counts.routes).keys()].map((i) => tt.route(i)).find((x) => x.short === '22').color === null, 'a line without colours says so (the app picks one by kind)');
  }
  let threw = false; try { decodeTimetable(new Uint8Array(40)); } catch { threw = true; }
  ok(threw, 'anything that is not a timetable is refused');
  eq([localOf(at(2026, 11, 16, 8), town.tz).s, tt.dayIndex(2026, 11, 16), tt.dayIndex(2026, 11, 15)], [8 * 3600, 1, 0], 'local clocks: Monday 16 Nov is window day 1 (day 0 is the Sunday before)');

  section('transit: journeys with known answers');
  {
    const r = plan(tt, { from: P('A1'), to: P('B5'), at: at(2026, 11, 16, 8) });
    const lines = r.journeys.map((j) => `${hm(j.dep)}→${hm(j.arr)} ${j.changes}ch ${j.legs.filter((l) => l.kind === 'ride').map((l) => l.route.short).join('+')}`);
    ok(lines.includes('08:00:00→08:25:30 0ch D'), `Monday 08:00 West → South End: the Mill line D, no change, 25½ min — got ${lines.join(' | ')}`);
    ok(lines.some((l) => /^08:0[02]:00→08:16:30 1ch 1\+22$/.test(l)), 'and tram 1 then bus 22 at Centre, one change, 08:16:30 — both kept (time vs changes)');
    const j = r.journeys.find((x) => x.changes === 1);
    const kinds = j.legs.map((l) => l.kind).join(',');
    eq(kinds, 'walk,ride,walk,ride,walk', 'legs: walk (here 0 m), ride, the walk between Centre\'s platforms, ride, walk');
    const change = j.legs[2];
    eq([change.from.platform, change.to.platform, change.seconds], ['1', '2', 180], 'the change at Centre: platform 1 to platform 2, the station\'s 3 minutes');
    const bus = j.legs[3];
    eq([bus.route.short, bus.head, bus.from.name, hm(bus.dep), bus.to.name, bus.stops.length], ['22', 'South End', 'Centre', '08:11:00', 'South End', 3], 'the bus leg: line, headsign, from, time, to, the stops it passes');
    ok(r.walk && r.walk.seconds === walkSeconds(r.walk.m), `walking all the way is offered beside: ${Math.round(r.walk.seconds / 60)} min`);
  }
  {
    const r = plan(tt, { from: P('A1'), to: P('B5'), at: at(2026, 11, 19, 8) });
    const lines = r.journeys.map((j) => `${hm(j.dep)}→${hm(j.arr)} ${j.changes}ch`);
    const thursday = r.journeys.filter((j) => j.dep < at(2026, 11, 20, 0));
    ok(thursday.length && thursday.every((j) => j.legs.every((l) => l.kind !== 'ride' || l.route.short !== 'D')) && lines[0] === '08:00:00→08:16:30 1ch', `Thursday 19 Nov is a holiday: no Mill line (weekdays only); the weekend tram and bus — got ${lines.join(' | ')}`);
  }
  {
    const r = plan(tt, { from: P('A4'), to: P('A5'), at: at(2026, 11, 17, 0, 5) });
    const j = r.journeys[0];
    eq(j && [hm(j.legs[1].dep), hm(j.arr), j.legs[1].trip.day], ['00:08:00', '00:10:30', 1], 'Tuesday 00:05: Monday\'s 23:59 tram still runs (a trip of the day before, past midnight) — boarded on service day 1');
  }
  {
    const r = plan(tt, { from: P('A1'), to: P('B5'), at: at(2026, 11, 16, 8, 30), arriveBy: true, runs: 1 });
    const lines = r.journeys.map((j) => `${hm(j.dep)}→${hm(j.arr)} ${j.changes}ch`);
    eq(lines.sort(), ['08:00:00→08:25:30 0ch', '08:02:00→08:16:30 1ch'], 'arrive by 08:30: the latest ways — the express at 08:02 (it overtakes the 08:00 local) with a change, or the Mill line at 08:00');
  }
  {
    const r = plan(tt, { from: P('A1'), to: P('E2'), at: at(2026, 11, 16, 9) });
    ok(r.journeys.length && r.journeys.every((j) => !j.legs.some((l) => l.kind === 'walk' && l.from.name === 'East' && l.to.name === 'Harbour')), 'East → Harbour is never walked as a change (forbidden in the feed)');
  }
  {
    const r = plan(tt, { from: P('A1'), to: P('B5'), at: at(2026, 12, 20, 8) });
    ok(r.outside && !r.journeys.length, 'a day outside the baked window: no journeys, and the answer says so (the app falls back)');
    const r2 = plan(tt, { from: P('A1'), to: P('B5'), at: at(2026, 11, 16, 8) });
    ok(r2.journeys.length >= 3 && r2.journeys.every((j, i, all) => i === 0 || all[i - 1].dep <= j.dep), `three runs give later alternatives too, ordered by departure (${r2.journeys.length})`);
  }
  {
    const a = { dep: 10, arr: 50, changes: 1, sig: 'a' }, b = { dep: 10, arr: 60, changes: 1, sig: 'b' }, c = { dep: 10, arr: 40, changes: 2, sig: 'c' }, d = { dep: 5, arr: 50, changes: 1, sig: 'd' };
    eq(tidy([a, b, c, d, { ...a }]).map((j) => j.sig), ['c', 'a'], 'tidy: a journey another beats on every count goes, and so do repeats');
  }

  section('transit: the router against a brute-force search');
  {
    const ids = Object.keys(town.stops).filter((k) => k !== 'C');
    const pts = [...ids.map((id) => P(id)), { lat: town.stops.A2[0] - 0.003, lon: town.stops.A2[1] + 0.002, name: 'between' }, { lat: town.stops.B2[0], lon: town.stops.B2[1] + 0.006, name: 'east of North' }];
    const days = [[2026, 11, 16], [2026, 11, 19], [2026, 11, 21], [2026, 11, 17]];
    const hours = [5.5, 7.95, 8.02, 12.3, 17.75, 22.9, 23.97, 0.1];
    let cases = 0, same = 0, bad = [];
    let seed = 7;
    const rnd = (n) => { seed = (seed * 1103515245 + 12345) & 0x7fffffff; return seed % n; };
    for (let c = 0; c < 140; c++) {
      const f = pts[rnd(pts.length)], t = pts[rnd(pts.length)];
      if (f === t) continue;
      const [y, m, d] = days[rnd(days.length)], h = hours[rnd(hours.length)];
      const day = tt.dayIndex(y, m, d), t0 = Math.round(h * 3600);
      const acc = endStops(tt, f), eg = endStops(tt, t);
      for (const K of [1, 2, 3]) {
        cases++;
        const want = brute(tt, day, t0, [...acc], eg, K);
        const { target } = forward(tt, day, t0, [...acc], eg, K);
        const got = new Array(K + 1).fill(INF);
        for (const tg of target) if (tg.stop >= 0) got[tg.k] = tg.arr;
        for (let k = 1; k <= K; k++) got[k] = Math.min(got[k], got[k - 1]);
        if (JSON.stringify(got) === JSON.stringify(want)) same++; else if (bad.length < 3) bad.push(`${f.name}→${t.name} ${y}-${m}-${d} ${h}h K=${K}: raptor ${got.slice(1)} brute ${want.slice(1)}`);
      }
    }
    ok(same === cases, `earliest arrival with at most 1, 2, 3 vehicles equals the brute force in ${same} of ${cases} cases${bad.length ? ' — ' + bad.join('; ') : ''}`);
  }
  {
    // arrive-by: the latest departure found reaches the end in time, and leaving one second later does not
    let cases = 0, good = 0, bad = [];
    const pairs = [['A1', 'B5'], ['B1', 'A5'], ['A5', 'A1'], ['Dm', 'E2'], ['A2', 'B4'], ['B2', 'A1']];
    for (const [fa, tb] of pairs) for (const [y, m, d, h] of [[2026, 11, 16, 9], [2026, 11, 19, 13.5], [2026, 11, 21, 23.5], [2026, 11, 17, 7.25]]) {
      const day = tt.dayIndex(y, m, d), tA = Math.round(h * 3600);
      const acc = endStops(tt, P(fa)), eg = endStops(tt, P(tb));
      const { source } = backward(tt, day, tA, eg, acc, 3);
      let latest = -INF;
      for (const sc of source) {
        if (sc.stop < 0 || sc.dep <= latest) continue; // a round that leaves no later than fewer vehicles is not a journey (plan() drops it too)
        latest = sc.dep;
        cases++;
        const okIn = brute(tt, day, sc.dep, [...acc], eg, sc.k)[sc.k] <= tA;
        const later = brute(tt, day, sc.dep + 1, [...acc], eg, sc.k)[sc.k] > tA;
        if (okIn && later) good++; else if (bad.length < 3) bad.push(`${fa}→${tb} ${d}/${m} by ${h}h k=${sc.k} leave ${sc.dep}: in time ${okIn}, latest ${later}`);
      }
    }
    ok(cases > 20 && good === cases, `arrive-by: each latest departure (${good} of ${cases}) is in time and is the latest — checked by brute force${bad.length ? ' — ' + bad.join('; ') : ''}`);
  }

  section('transit: minutes to many places (the list\'s rows)');
  {
    const from = P('A1');
    const targets = [town.stops.B5[0], town.stops.B5[1], town.stops.A2[0], town.stops.A2[1], from.lat + 0.3, from.lon];
    const s = reachMany(tt, from, at(2026, 11, 16, 8), targets);
    eq([Math.round(s[0]), Math.round(s[1]) === walkSeconds(tt.distM(from.lat, from.lon, town.stops.A2[0], town.stops.A2[1])) || s[1] <= 330, s[2] > 3 * 3600], [990, true, true], 'South End in 16½ min (the change at Centre); Second no later than walking or riding; a place 33 km off only on foot');
    const reads = [];
    const eng = new TransitEngine({ read: (c) => { reads.push(c.key); return townBytes.slice(0); } });
    const kept = [{ ...townEntry, key: 'town-a.bin' }];
    const r = await eng.many({ cities: kept, from, at: at(2026, 11, 16, 8), targets });
    ok(r.ok && Math.round(r.seconds[0]) === 990 && r.city.id === 'town', 'the engine finds the kept city by its box and answers the same');
    const none = await eng.plan({ cities: kept, from: { lat: -12.05, lon: -77.04 }, to: P('B5'), at: Date.now() });
    eq([none.ok, none.why], [false, 'none'], 'a journey that leaves the kept city: "none" (the card offers the server or the hand-off)');
    await eng.many({ cities: kept, from, at: at(2026, 11, 16, 8), targets });
    await eng.many({ cities: [{ ...townEntry, key: 'town-b.bin' }], from, at: at(2026, 11, 16, 8), targets });
    eq([reads, [...eng.tables.keys()]], [['town-a.bin', 'town-b.bin'], ['town-b.bin']], 'read once while kept; a refreshed file is read anew and the old one let go');
    eq((await new TransitEngine({ read: () => { throw new Error('x'); } }).plan({ cities: [], from, to: P('B5'), at: Date.now() })).why, 'none', 'no timetable on this device: none, quietly');
  }

  section('transit: what a journey looks like');
  {
    eq([lineLabel({ short: '11', kind: 'tram' }), lineLabel({ short: 'S1', kind: 'rail' }), lineLabel({ short: 'B', kind: 'rail' }), lineLabel({ short: '14', kind: 'metro' }), lineLabel({ short: '', long: '', kind: 'bus' }), lineLabel({ short: 'RE50', kind: 'rail' })], ['Tram 11', 'S1', 'Train B', 'Metro 14', 'Bus', 'RE50'], 'lines as a rider says them');
    ok(lineColor({ color: '#c0392b' }) === '#c0392b' && lineColor({ color: null, kind: 'bus' }) !== '#D4860A', 'a line keeps its feed colour; one without gets a muted colour by kind — never the accent');
    const r = plan(tt, { from: P('A1'), to: P('B5'), at: at(2026, 11, 16, 8), runs: 1 });
    const j = r.journeys.find((x) => x.changes === 1);
    const f = journeyFeatures(j).features;
    eq([f.filter((x) => x.properties.kind === 'ride').length, f.filter((x) => x.properties.kind === 'walk').length, f.filter((x) => x.properties.kind === 'end').length], [2, 1, 4], 'on the map: two rides, the one walk worth drawing (the 0 m ones are not), four ends of rides');
    ok(journeyCoords(j).length >= 6 && journeyFeatures(null).features.length === 0, 'its coordinates bring it into view; nothing drawn without a journey');
    const box = document.createElement('div');
    const seen = [];
    box.append(...renderTransitPlan({ when: { mode: 'now' }, result: { ...r, city: { ...tt.meta, sources: [{ name: 'Town Transit', licence: 'CC0' }] } }, sel: r.journeys.indexOf(j), live: null }, { tz: town.tz, units: 'metric', fmtDist: fmtDistance, on: { onWhen: (w) => seen.push(w), onSelect: (i) => seen.push(i), onClear: () => seen.push('clear') } }));
    const text = box.textContent;
    ok(box.querySelectorAll('.journey-row').length === r.journeys.length && box.querySelector('.journey-row.is-on') && /Tram 1/.test(text) && /Bus 22/.test(text) && /platform 2/.test(text), 'the card: one row per journey, the chosen one lit; its legs with lines and platforms');
    ok(/Timetable on this device: Town — Town Transit \(CC0\)/.test(text) && /16 Nov – 29 Nov/.test(text), `the credit and the window: ${timetableCredit({ ...tt.meta, sources: [] })}`);
    ok(!/live/i.test(text.replace(/deliver/g, '')), 'nothing about live times when they were not asked for (never label an absence)');
    box.querySelector('[data-act="transit-when"]').value = 'arrive'; box.querySelector('[data-act="transit-when"]').dispatchEvent(new Event('change'));
    box.querySelectorAll('.journey-row')[0].click(); box.querySelector('[data-act="clear-transit"]').click();
    eq([seen[0].mode, seen[1], seen[2]], ['arrive', 0, 'clear'], 'the picker, a row and Clear route call back');
    ok(/public transport/.test(minutesLegend({ mode: 'transit', measured: 3, originName: 'X' })), 'the legend has words for minutes by transit');
    const leaves = whatLeaves({}).join(' ');
    ok(/transit journeys and “By transit” minutes where a timetable is on this device: they are worked out here/.test(leaves) && /Live transit delays: switched off/.test(leaves), 'what leaves this phone: nothing for baked transit; live delays off');
    ok(/first and last stop/.test(whatLeaves({ transitLive: true }).join(' ')), '… and with the switch on, exactly what goes where');
  }

  section('transit: live delays laid over the offline journey (scripted answers)');
  {
    const r = plan(tt, { from: P('A1'), to: P('B5'), at: at(2026, 11, 16, 8), runs: 1 });
    const j = r.journeys.find((x) => x.changes === 1);
    const [tram, bus] = j.legs.filter((l) => l.kind === 'ride');
    const url = liveUrl('https://api.transitous.org/api/v6/plan', j);
    const q = new URL(url).searchParams;
    eq([q.get('fromPlace'), q.get('toPlace'), q.get('arriveBy'), q.get('detailedLegs')], [`${town.stops.A1[0]},${town.stops.A1[1]}`, `${town.stops.B5[0]},${town.stops.B5[1]}`, 'false', 'false'], 'what is sent: the first boarding STOP and the last alighting STOP (not the person), stop to stop');
    ok(Date.parse(q.get('time')) === tram.dep - 300000 && !/name|id|user/i.test(url.replace(/fromPlace|toPlace/g, '')), 'and a time five minutes before the first departure — nothing else');
    const iso = (ms) => new Date(ms).toISOString();
    const leg = (l, dDep, dArr, extra = {}) => ({ mode: l.route.kind === 'tram' ? 'TRAM' : 'BUS', routeShortName: l.route.short, realTime: true, startTime: iso(l.dep + dDep * 1000), scheduledStartTime: iso(l.dep), endTime: iso(l.arr + dArr * 1000), scheduledEndTime: iso(l.arr), from: { name: l.from.name, lat: l.from.lat + 0.0001, lon: l.from.lon, track: l.from.platform, scheduledTrack: l.from.platform }, to: { name: l.to.name, lat: l.to.lat, lon: l.to.lon }, ...extra });
    const answer = (legs, more = []) => ({ itineraries: [{ startTime: legs[0].startTime, endTime: legs[legs.length - 1].endTime, transfers: legs.length - 1, legs }, ...more] });
    const m1 = mergeLive(j, answer([leg(tram, 0, 60), leg(bus, 240, 240)]), tram.dep - 600000);
    eq([m1.legs.map((x) => [x.matched, x.depDelay, x.arrDelay]), m1.arr - j.arr, m1.risk, m1.anyLive], [[[true, 0, 60], [true, 240, 240]], 240000, [], true], 'tram +1 min on arrival, bus +4 min: matched by line, time and stop; the journey arrives 4 min later; the change still works');
    eq([delayWords(240), delayWords(0), delayWords(-60)], ['+4 min', 'on time', '-1 min'], 'delays in words');
    const m2 = mergeLive(j, answer([leg(tram, 300, 300), leg(bus, 0, 0)]), tram.dep - 600000);
    eq(m2.risk, [3], 'tram +5 min: the 3-minute change to the bus cannot be made — the bus leg is marked at risk');
    const alt = leg(bus, 0, 0, { routeShortName: 'X9', scheduledStartTime: iso(bus.dep + 600000), startTime: iso(bus.dep + 600000), endTime: iso(bus.arr - 120000), scheduledEndTime: iso(bus.arr - 120000) });
    const m3 = mergeLive(j, answer([leg(tram, 0, 0), leg(bus, 0, 0, { cancelled: true })], [{ legs: [alt] }]), tram.dep - 600000);
    ok(m3.legs[1].cancelled && m3.arr === null && m3.alt && m3.alt.line === 'X9', 'the bus is cancelled: no arrival time is promised, and the live alternative is offered');
    const m4 = mergeLive(j, { itineraries: [] }, tram.dep - 600000);
    ok(m4.legs.every((x) => !x.matched) && m4.arr === j.arr && !m4.alt, 'an answer with nothing that matches changes nothing (the scheduled times stand)');
    const wrongLine = mergeLive(j, answer([{ ...leg(tram, 600, 600), routeShortName: '7' }]), tram.dep - 600000);
    ok(!wrongLine.legs[0].matched, 'another line at the same stop and time is not taken for ours');

    // the service: off by default, one request, then the cache; a failure throws (the card keeps the offline journey)
    eq([liveServer({}), liveServer({ transitLive: true }), liveServer({ transitLive: true, transitUrl: 'https://motis.example/api/v6/plan' }), liveServer({ transitLive: true, transitUrl: 'http://evil.example/x' })], ['', ROUTE.services.transit.suggest, 'https://motis.example/api/v6/plan', ''], 'live delays are asked only with the switch on; Transitous unless another https address is set');
    const seen = [];
    let now = tram.dep - 600000;
    const svc = new RouteServices({ prefs: () => ({ transitLive: true }), now: () => now, sleep: async () => {}, fetchImpl: async (u) => { seen.push(u); return { status: 200, json: async () => answer([leg(tram, 0, 0), leg(bus, 120, 120)]) }; } });
    const l1 = await svc.live(j); const l2 = await svc.live(j);
    ok(seen.length === 1 && l1.legs[1].depDelay === 120 && l2.legs[1].depDelay === 120 && l1.host === 'api.transitous.org', 'one request; asked again within a minute, the answer is reused');
    let threwOff = null; try { await new RouteServices({ prefs: () => ({}), sleep: async () => {} }).live(j); } catch (e) { threwOff = e.kind; }
    eq(threwOff, 'off', 'switch off: nothing is sent');
    const failing = new RouteServices({ prefs: () => ({ transitLive: true }), sleep: async () => {}, fetchImpl: async () => ({ status: 503, json: async () => ({}) }) });
    let kind = null; try { await failing.live(j); } catch (e) { kind = e.kind; }
    eq(kind, 'busy', 'a server error is an error the card swallows (it keeps the offline journey)');
  }

  section('transit: city timetables on demand (the shelf)');
  {
    const CAT = 'https://maps.example/transit/catalogue.json';
    const NOW = Date.UTC(2026, 10, 18, 12);
    const bad = new Uint8Array(townBytes.byteLength); bad.set(new Uint8Array(townBytes)); bad[100] ^= 0xff;
    const v2 = { ...townEntry, version: 'bbbbbbbbbbbb', file: 'town-bbbbbbbbbbbb.bin', start: '20261123', end: '20261206', days: 14 };
    let list = { format: 1, cities: [townEntry] }, body = townBytes, status = 200;
    const asked = [];
    const fetchImpl = async (url) => {
      asked.push(String(url));
      if (String(url).endsWith('catalogue.json')) return { ok: status === 200, status, json: async () => list };
      return { ok: true, status: 200, arrayBuffer: async () => body.slice(0) };
    };
    const store = new MemoryShelfStore();
    const shelf = new Shelf({ store, fetchImpl, catalogueUrl: () => CAT, now: () => NOW });
    eq([await shelf.list(), asked.length], [[], 0], 'nothing is kept and nothing is asked until a person opens the picker');
    const cat = await shelf.catalogue();
    ok(cat.ok && cat.cities.length === 1 && cat.cities[0].url === `https://maps.example/transit/${townEntry.file}` && asked.length === 1, 'opening the picker reads the catalogue once; the file\'s address is beside it');
    eq(sizeWords(cat.cities[0].bytes) + ' · ' + sizeWords(2243915), '1 KB · 2.2 MB', 'sizes as a person reads them ("Get Paris timetable · 2.2 MB")');
    eq(await sha256Hex(townBytes), townEntry.sha256, 'the catalogue\'s SHA-256 is the file\'s');
    const g = await shelf.get(cat.cities[0]);
    const k1 = (await shelf.list())[0];
    ok(g.ok && !g.replaced && k1.id === 'town' && k1.key === `town-${townEntry.version}.bin` && !k1.keepUp && (await store.getBytes(k1.key)).byteLength === townEntry.bytes, 'Get: downloaded, checked, kept — "Keep up to date" off');
    // a refresh whose file is corrupt: the old copy stays
    list = { format: 1, cities: [v2] }; body = bad.buffer;
    const c2 = await shelf.catalogue();
    const nv = newerIn(c2, k1);
    ok(nv && nv.version === 'bbbbbbbbbbbb', 'a newer bake on the list is seen as newer');
    const g2 = await shelf.get(nv);
    ok(!g2.ok && /checksum|bytes long/.test(g2.why) && (await shelf.list())[0].key === k1.key && (await store.getBytes(k1.key)), `a file that does not match is refused and the old timetable stays: ${g2.why}`);
    // a whole, right file replaces it and the old bytes go
    const right = { ...nv, sha256: townEntry.sha256 }; body = townBytes;
    const g3 = await shelf.get(right);
    const k2 = (await shelf.list())[0];
    ok(g3.ok && g3.replaced && k2.key === 'town-bbbbbbbbbbbb.bin' && !(await store.getBytes(k1.key)) && (await store.names()).filter((n) => n.endsWith('.bin')).length === 1, 'once the new file is whole and right it replaces the old, which is deleted');
    eq(newerIn({ cities: [k1] }, k2), null, 'an OLDER bake on the list is not offered as newer');
    // the city row's words
    const st = (now) => cityState(k2, now);
    eq([endOf({ start: '20261116', days: 14 }), st(Date.UTC(2026, 10, 25, 12)).state, st(Date.UTC(2026, 10, 30, 12)).state, st(Date.UTC(2026, 11, 6, 12)).state, st(Date.UTC(2026, 11, 7, 12)).state, st(Date.UTC(2026, 10, 20, 12)).state],
      ['20261129', 'ok', 'ending', 'ending', 'ended', 'early'], 'the window: fine, then "Ends …" in its last week, "Ended …" after its last day (6 Dec), and not yet begun');
    eq(dayWords('20261212', NOW), '12 Dec', '"Ends 12 Dec"');
    // keep up to date: off → nothing asked; on → once a day
    asked.length = 0;
    eq([await shelf.keepUpToDate(), asked.length], [[], 0], '"Keep up to date" off (the default): nothing is asked at start');
    await shelf.setKeepUp('town', true);
    let t = NOW;
    const s2 = new Shelf({ store, fetchImpl, catalogueUrl: () => CAT, now: () => t });
    list = { format: 1, cities: [{ ...v2, version: 'cccccccccccc', file: 'town-c.bin', sha256: townEntry.sha256 }] };
    const done = await s2.keepUpToDate();
    const k3 = (await s2.list())[0];
    ok(done.join() === 'town' && k3.key === 'town-cccccccccccc.bin' && k3.keepUp, 'switched on: the catalogue is read at start and the newer file fetched (still checked), the switch kept');
    asked.length = 0; t += 3600e3;
    eq([await s2.keepUpToDate(), asked.length], [[], 0], '… at most once a day');
    // removing, stray files, a broken list
    await store.putBytes('town-stray.bin', new ArrayBuffer(4));
    await s2.sweep();
    eq((await store.names()).sort(), ['shelf.json', 'town-cccccccccccc.bin'], 'a file nothing points at (a download cut off) is swept');
    ok(await s2.remove('town') && !(await s2.list()).length && !(await store.names()).some((n) => n.endsWith('.bin')), 'Remove: the city and its file are gone from this device');
    status = 404;
    const c404 = await s2.catalogue();
    ok(!c404.ok && /404/.test(c404.why), `a list that cannot be read says why: ${c404.why}`);
    eq(parseCatalogue({ format: 1, cities: [{ id: 'x', name: 'X' }, townEntry] }, CAT).map((c) => c.id), ['town'], 'catalogue entries without size, checksum or window are left out');
    ok(/^https:\/\//.test(TIMETABLES.catalogue) && TIMETABLES.endingDays === 7, 'the catalogue address is one setting (TIMETABLES.catalogue), https');
  }

  section('transit: who eumaps says it is to Transitous');
  {
    ok(TRANSIT_CLIENT.includes(TRANSITOUS_CONTACT) && /^eumaps\/[\d.]+ \(open source, non-commercial; contact: /.test(TRANSIT_CLIENT), `one identification line, from ONE contact constant: ${TRANSIT_CLIENT}`);
  }
}
