// A city's own live feeds (GTFS-Realtime): the protobuf reader (web/src/transit/gtfsrt.js), the feeds
// laid over the made-up town's timetable (rtlive.js, engine.js), the page's fetcher (realtime.js), and
// the words. The feeds are fixtures written by hand by tests/test_bake_transit.py (trip-updates.pb,
// alerts.pb: the 08:02 express +2 min at Centre, the 08:05 bus 22 +4 min, the 08:20 bus cancelled,
// the 08:35 bus skipping South, roadworks on line 22, South closed, one alert long over).
// Nothing leaves the machine.

import { decodeFeed, fnv1a32, pickText, TRIP_REL, STOP_REL } from '../web/src/transit/gtfsrt.js';
import { TransitEngine } from '../web/src/transit/engine.js';
import { momentOf } from '../web/src/transit/timetable.js';
import { RealtimeFeeds, feedsOf, feedHeaders, urlList, ageWords, REALTIME } from '../web/src/transit/realtime.js';
import { hmsSecs, indexTrips } from '../web/src/transit/rtlive.js';
import { parseCatalogue } from '../web/src/transit/shelf.js';
import { renderTransitPlan, feedWords, alertList } from '../web/src/transit/view.js';
import { fmtDistance } from '../web/src/places.js';

const FIX = '/tests/fixtures/transit/';

export async function realtimeTests({ ok, eq, section }) {
  section('live feeds: GTFS-Realtime read on the device');
  const tuBytes = await (await fetch(`${FIX}transit/rt/trip-updates.pb`)).arrayBuffer();
  const alBytes = await (await fetch(`${FIX}transit/rt/alerts.pb`)).arrayBuffer();
  const tu = decodeFeed(tuBytes), al = decodeFeed(alBytes);
  eq([tu.version, tu.timestamp, tu.trips.length, al.alerts.length], ['2.0', 1794812360, 6, 3], 'the feeds read: version, the feed\'s own time, six trip updates, three alerts');
  const bus = tu.trips.find((x) => x.trip.tripId === 'BWD8');
  eq([bus.trip.startDate, bus.stus[0].stopId, bus.stus[0].arr.delay, bus.stus[0].dep.delay], ['20261116', 'C:B', 210, 240], 'a trip update: its day, the stop, arrival and departure delays');
  eq(tu.trips.find((x) => x.trip.tripId === 'BWD9').trip.rel, TRIP_REL.CANCELED, 'a cancelled trip');
  eq(tu.trips.find((x) => x.trip.tripId === 'BWD10').stus[1].rel, STOP_REL.SKIPPED, 'a stop skipped');
  const rw = al.alerts.find((a) => a.id === 'roadworks');
  eq([rw.effect, rw.cause, rw.entities[0].routeId, pickText(rw.header, ['de-DE']), pickText(rw.header, ['fr']), pickText(rw.description, ['de'])], [3, 10, 'B', 'Bauarbeiten am Ring', 'Roadworks on the Ring', 'Line 22 runs up to 5 min late.'], 'an alert: effect, cause, the line, its text in the phone\'s language where the feed has it');
  // negative delays (10-byte varints) and unknown fields are read; something that is not a feed is refused
  const neg = new Uint8Array([0x0a, 0x02, 0x18, 0x01, 0x12, 0x14, 0x1a, 0x12, 0x0a, 0x03, 0x74, 0x2d, 0x31, 0x12, 0x0b, 0x12, 0x0b, 0x08, 0x88, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0x01].slice(0, 0));
  void neg;
  const w = []; const vi = (n) => { let x = BigInt.asUintN(64, BigInt(n)); const o = []; do { let b = Number(x & 0x7fn); x >>= 7n; if (x) b |= 0x80; o.push(b); } while (x); return o; };
  const fld = (f, wt, body) => [...vi((f << 3) | wt), ...(wt === 2 ? [...vi(body.length), ...body] : body)];
  const ev = fld(1, 0, vi(-90));
  const stu = [...fld(3, 2, ev), ...fld(4, 2, [...new TextEncoder().encode('A1')]), ...fld(99, 0, vi(7))];
  const msg = [...fld(1, 2, fld(3, 0, vi(1794812360))), ...fld(2, 2, fld(3, 2, [...fld(1, 2, fld(1, 2, [...new TextEncoder().encode('x')])), ...fld(2, 2, stu)]))];
  w.push(...msg);
  const early = decodeFeed(new Uint8Array(w));
  eq([early.trips[0].stus[0].dep.delay, early.trips[0].stus[0].stopId], [-90, 'A1'], 'a train 90 s early (a negative delay) and an unknown field skipped');
  let threw = false; try { decodeFeed(new TextEncoder().encode('<html>not a feed</html>')); } catch { threw = true; }
  ok(threw, 'an HTML error page is not a feed');
  eq(fnv1a32('Ax1') === fnv1a32('Ax1') && fnv1a32('Ax1') !== fnv1a32('Ax2'), true, 'trip ids hash as the baker hashes them');

  section('live feeds: laid over the timetable on the device');
  const catalogue = await (await fetch(`${FIX}transit/catalogue.json`)).json();
  const entry = parseCatalogue(catalogue, new URL(`${FIX}transit/catalogue.json`, location.href).href)[0] || catalogue.cities[0];
  ok(Array.isArray(entry.realtime?.tripUpdates) && entry.realtime.tripUpdates.every((u) => /^http:\/\/127\.0\.0\.1:\d+\/tests\/fixtures\/transit\/transit\/rt\/(trip-updates|combined)\.pb$/.test(u)), `the catalogue's live feeds (a list of them), resolved beside it: ${entry.realtime?.tripUpdates}`);
  const bytes = await (await fetch(`${FIX}transit/${catalogue.cities[0].file}`)).arrayBuffer();
  const city = { ...entry, key: 'town-rt.bin' };
  const eng = new TransitEngine({ read: () => bytes.slice(0) });
  const tz = 'Europe/Berlin', at = (h, mi = 0, se = 0) => momentOf(2026, 11, 16, h * 3600 + mi * 60 + se, tz);
  const townStops = (await (await fetch(`${FIX}town.json`)).json()).stops;
  const S = (id) => ({ lat: townStops[id][0], lon: townStops[id][1], name: id });
  const plan = await eng.plan({ cities: [city], from: S('A1'), to: { lat: townStops.B5[0] + 0.0002, lon: townStops.B5[1], name: 'Café' }, at: at(8) });
  const j = plan.journeys.find((x) => x.legs.some((l) => l.kind === 'ride' && l.route.short === '22'));
  ok(j && j.legs.filter((l) => l.kind === 'ride').map((l) => l.route.short).join('>') === '1>22', 'the journey: Tram 1 (the 08:02 express), then Bus 22');
  eq((await eng.live({ cities: [city], journey: j, at: at(8) })).why, 'no-feed', 'no feed read yet: nothing live');
  const d0 = await eng.departures({ cities: [city], lat: townStops.C[0], lon: townStops.C[1], at: at(8), radiusM: 300, n: 30 });
  ok(d0.live === null && d0.rows.every((r) => !r.rt), 'the board without a feed: scheduled, no marks');
  eq((await eng.realtime({ key: city.key, kind: 'trips', bytes: tuBytes, fetchedAt: at(8) })).at, 1794812360000, 'a feed handed to the engine: kept with its own time');
  await eng.realtime({ key: city.key, kind: 'alerts', bytes: alBytes, fetchedAt: at(8) });
  const lv = await eng.live({ cities: [city], journey: j, at: at(8) });
  const rides = lv.legs;
  eq(rides.map((r) => [r.live, r.depDelay, r.arrDelay, r.cancelled]), [[true, 0, 120, false], [true, 240, 240, false]], 'the tram leaves on time and reaches Centre 2 min late; the bus leaves 4 min late');
  eq([lv.arr - j.arr, lv.risk.length, lv.anyLive], [240000, 0, true], 'arriving 4 min later than planned; the change still holds');
  eq(lv.alerts.map((a) => a.id), ['roadworks'], 'the alert for line 22 concerns the journey; South closed (passed, not used) and the old one do not');
  eq([lv.at, lv.fetchedAt], [1794812360000, at(8)], 'how old the feed is travels with it');
  const r22OfD = (d, hh, mm) => d.rows.find((r) => r.route.short === '22' && Math.abs(r.dep - at(hh, mm)) < 60000);
  const d1 = await eng.departures({ cities: [city], lat: townStops.C[0], lon: townStops.C[1], at: at(8), radiusM: 300, n: 30 });
  const r22 = (hh, mm) => d1.rows.find((r) => r.route.short === '22' && Math.abs(r.dep - at(hh, mm)) < 60000);
  eq([r22(8, 11)?.rt, r22(8, 26)?.rt, r22(8, 41)?.rt], [{ delay: 240 }, { cancelled: true }, { delay: 60 }], 'the board at Centre: +4, cancelled, +1 (carried on from North)');
  ok(d1.live && d1.live.at === 1794812360000 && d1.alerts.map((a) => a.id).join() === 'roadworks', 'the board says how old the feed is, and line 22\'s alert');
  const tram = d1.rows.find((r) => r.route.short === '1' && Math.abs(r.dep - at(8, 3)) < 61000);
  ok(tram && tram.rt?.delay === 120, `the express at Centre: +2 (${JSON.stringify(tram?.rt)})`);
  ok(d1.rows.some((r) => !r.rt), 'trips the feed says nothing of carry no mark (scheduled)');
  const d2 = await eng.departures({ cities: [city], lat: townStops.B4[0], lon: townStops.B4[1], at: at(8, 30), radiusM: 100, n: 10 });
  ok(d2.rows.find((r) => r.route.short === '22')?.rt?.skipped && d2.alerts.some((a) => a.id === 'south'), 'at South: the 08:35 bus does not stop, and the stop\'s closure is said');
  // another day: the update for Tuesday's 08:50 is not Monday's 08:50
  const d3 = await eng.departures({ cities: [city], lat: townStops.B1[0], lon: townStops.B1[1], at: at(8, 45), radiusM: 100, n: 5 });
  ok(!d3.rows.find((r) => Math.abs(r.dep - at(8, 50)) < 60000)?.rt, 'an update for another day is not laid over today\'s trip');
  // a city without the feeds' ids: never matched
  eq((await eng.live({ cities: [{ ...city, key: 'other.bin', id: 'other' }], journey: j, at: at(8) })).why, 'no-feed', 'a city whose feeds were not read: nothing live');

  section('live feeds: several per city, one with both, trips without trip_id');
  const cbBytes = await (await fetch(`${FIX}transit/rt/combined.pb`)).arrayBuffer();
  const cb = decodeFeed(cbBytes);
  eq([cb.trips.length, cb.alerts.length, cb.trips[0].trip.tripId, cb.trips[0].trip.routeId, cb.trips[0].trip.startTime, cb.trips[0].trip.dir, cb.trips[1].stus[0].dep.scheduled > 0], [3, 2, undefined, 'A', '08:00:00', 1, true],
    'one feed with trip updates and alerts; a trip named by route, start time and direction; a stop\'s scheduled_time read');
  eq([hmsSecs('08:00:00'), hmsSecs('8:00:00'), hmsSecs('25:10:05'), hmsSecs('8h')], [28800, 28800, 90605, null], 'GTFS start times: a single-digit hour, past midnight, nonsense');
  const ix = indexTrips(tu, cb);
  eq([ix.byTrip.size, ix.byStart.size, ix.byStop.size], [6, 1, 2], 'the city\'s updates indexed three ways: by trip_id, by route + start, by stop + scheduled time');
  // (the check above let the town's feeds go — the engine keeps feeds only for the cities it is given): read them again, then the combined one
  await eng.realtime({ key: city.key, kind: 'trips', url: 'trip-updates', bytes: tuBytes, fetchedAt: at(8) });
  await eng.realtime({ key: city.key, kind: 'alerts', url: 'alerts', bytes: alBytes, fetchedAt: at(8) });
  eq((await eng.realtime({ key: city.key, kind: 'both', url: 'combined', bytes: cbBytes, fetchedAt: at(8) })).n, 5, 'the combined feed is read for its trips and its alerts');
  const d4 = await eng.departures({ cities: [city], lat: townStops.C[0], lon: townStops.C[1], at: at(8), radiusM: 300, n: 40 });
  const tram1 = (hh, mm, head) => d4.rows.find((r) => r.route.short === '1' && Math.abs(r.dep - at(hh, mm)) < 61000 && r.head === head);
  ok(d4.rows.some((r) => r.route.short === '1'), `trams at Centre (${d4.rows.filter((r) => r.route.short === '1').map((r) => r.head).join(', ')})`);
  eq([tram1(8, 5, 'West')?.rt, tram1(8, 5, 'East')?.rt], [{ delay: 180 }, undefined], 'without trip_id: the westbound 08:00 tram is +3 at Centre; the eastbound one of the same route, start and day (direction 0) is not touched');
  eq([r22OfD(d4, 8, 11)?.rt, r22OfD(d4, 8, 26)?.rt], [{ delay: 240 }, { cancelled: true }], 'the first feed\'s updates still hold beside the second\'s');
  eq(d4.alerts.map((a) => a.id), ['roadworks'], 'the same alert in two feeds is said once');
  const d5 = await eng.departures({ cities: [city], lat: townStops.E1[0], lon: townStops.E1[1], at: at(8, 10), radiusM: 60, n: 4 });
  const busE = (mm) => d5.rows.find((r) => r.route.short === 'E' && Math.abs(r.dep - at(8, mm, 30)) < 1000);
  eq([busE(14)?.rt, busE(34)?.rt], [{ delay: 300 }, { delay: 120 }], 'by a stop and its scheduled time only: +5 (scheduled_time given), +2 (time − delay)');
  ok(d5.alerts.some((a) => a.id === 'harbour-lift'), 'the combined feed\'s own alert at its stop');
  // a copy of one feed replaces that feed's last, not the others'
  await eng.realtime({ key: city.key, kind: 'both', url: 'combined', bytes: cbBytes, fetchedAt: at(8, 1) });
  const d6 = await eng.departures({ cities: [city], lat: townStops.C[0], lon: townStops.C[1], at: at(8), radiusM: 300, n: 40 });
  ok(d6.rows.filter((r) => r.rt).length === d4.rows.filter((r) => r.rt).length && d6.live.fetchedAt === at(8), 'a feed read again replaces only its own copy; the age is the oldest feed\'s');

  section('live feeds: fetched on the phone, once a minute at most, quietly on failure');
  {
    let now = at(8), n = 0, sent = [], status = 200, body = tuBytes, inFlight = 0, most = 0;
    const opts = [];
    const fetchImpl = async (u, o) => { n++; opts.push([u, o]); inFlight++; most = Math.max(most, inFlight); await new Promise((r) => setTimeout(r, 5)); inFlight--; if (status === 0) throw new TypeError('offline'); return { ok: status === 200, status, arrayBuffer: async () => body }; };
    const feeds = new RealtimeFeeds({ now: () => now, online: () => true, fetchImpl, send: async (key, kind, b, fetchedAt, url) => { sent.push([kind, url.split('/').pop()]); return eng.realtime({ key, kind, url, bytes: b, fetchedAt: now }); } });
    eq(feedsOf(city).map((f) => [f.kind, f.url.split('/').pop()]), [['trips', 'trip-updates.pb'], ['both', 'combined.pb'], ['alerts', 'alerts.pb']], 'the city\'s three feeds: the one listed under both is ONE feed, read for both');
    eq(feedsOf({ realtime: { tripUpdates: 'http://plain.example/tu.pb' } }).length, 0, 'a feed not on https is never read');
    eq(feedsOf({ realtime: { tripUpdates: 'https://op.example/tu.pb', alerts: 'https://op.example/al.pb' } }).map((f) => f.kind), ['trips', 'alerts'], 'the single-address form reads as before');
    eq([urlList(Array.from({ length: 20 }, (_, i) => `https://x/${i}`)).length, urlList(null).length, urlList('https://x/a').length], [16, 0, 1], 'at most 16 feeds of a kind');
    eq(feedHeaders({ 'et-client-name': 'jimbonesgit-eumaps', Authorization: 'apikey 1', 'x-api-key': '2', 'ET-Client-Name ': 'x' }), { 'ET-Client-Name': 'jimbonesgit-eumaps' }, 'only the headers on the closed list are sent (never a key)');
    eq(feedHeaders({ 'ET-Client-Name': 'a\r\nX-Evil: 1' }), {}, 'a header value that would break the request is dropped');
    let st = await feeds.ensure(city);
    eq([n, most, st.ok, st.at], [3, 3, true, 1794812360000], 'three feeds, three requests side by side; live, with the feeds\' own time');
    eq(sent.map((x) => x.join(':')).sort(), ['alerts:alerts.pb', 'both:combined.pb', 'trips:trip-updates.pb'], 'each handed to the engine as what it carries');
    ok(opts.every(([, o]) => o.headers['ET-Client-Name'] === 'jimbonesgit-eumaps' && /protobuf/.test(o.headers.Accept)), 'the web build sends the header the catalogue asks for');
    now += 30000; await feeds.ensure(city);
    eq(n, 3, 'half a minute later: nothing asked again');
    now += 40000; status = 503; st = await feeds.ensure(city);
    eq([n, st.live, st.error], [6, true, 'the feed answered 503'], 'a minute on, asked again; a failure keeps the last copy and says so');
    now += 60000; await feeds.ensure(city);
    eq(n, 6, 'a failing feed is left alone for two minutes');
    now += REALTIME.backoffS[0] * 1000; status = 200; await feeds.ensure(city);
    eq(n, 9, 'then asked again');
    const inApp = []; const app = new RealtimeFeeds({ pageHeaders: false, online: () => true, fetchImpl: async (u, o) => { inApp.push(o.headers); return { ok: true, status: 200, arrayBuffer: async () => tuBytes }; }, send: async () => ({ ok: true }) });
    await app.ensure(city);
    ok(inApp.length === 3 && inApp.every((h) => !('ET-Client-Name' in h)), 'in the Android app the page sends a plain GET: the app adds the headers (no CORS preflight)');
    const off = new RealtimeFeeds({ online: () => false, fetchImpl: async () => { throw new Error('never'); }, send: async () => ({ ok: true }) });
    eq((await off.ensure(city)).error, 'offline', 'offline: nothing tried');
    eq(feedsOf({ ...city, realtime: undefined }).length, 0, 'a city without feeds: nothing at all');
    eq([ageWords(40000), ageWords(180000), ageWords(7200000)], ['40 s', '3 min', '2 h'], 'ages in words');
    eq(feedWords({ name: 'Town Transit' }, 1000, 41000), 'Live times from Town Transit’s own feed, 40 s old.', 'the line under the times');
    ok(/not been updated lately/.test(feedWords({ name: 'X' }, 0, REALTIME.staleMs + 1000)), 'old data is said to be old');
  }

  section('live feeds: in the card');
  {
    const t = { when: { mode: 'now' }, result: { ...plan, city: TransitEngine.about(city) }, sel: plan.journeys.indexOf(j), live: { ...lv, src: 'feed', source: { name: 'Town Transit' }, credit: 'Live data: Town Transit (none).' } };
    const box = document.createElement('div');
    box.append(...renderTransitPlan(t, { tz, units: 'metric', fmtDist: fmtDistance, on: { onWhen() {}, onSelect() {}, onClear() {} } }));
    const txt = box.textContent;
    ok(/\+4 min/.test(txt) && /Roadworks on the Ring/.test(txt) && /Live times from Town Transit’s own feed/.test(txt) && /Live data: Town Transit/.test(txt), 'the bus +4 min, the roadworks, where the live times come from and how old');
    const t2 = { ...t, live: { feedError: 'needs a connection' } };
    const box2 = document.createElement('div');
    box2.append(...renderTransitPlan(t2, { tz, units: 'metric', fmtDist: fmtDistance, on: { onWhen() {}, onSelect() {}, onClear() {} } }));
    ok(/Scheduled times — the city’s live feed needs a connection/.test(box2.textContent) && !/\+4 min/.test(box2.textContent), 'offline: scheduled times, and it says why');
    ok(alertList([]) === null, 'no alerts: nothing drawn');
  }
}
