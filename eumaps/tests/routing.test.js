// Routing tests (part of tests/engine.test.js's run): the on-device graph against the
// made-up town baked by tests/test_bake_graph.py (its drawing is in that file), the
// estimates, the hand-off links, and the server clients against SCRIPTED answers that
// follow the services' documented shapes. Nothing here leaves the machine.

import { decodeBundle, gunzip, joinBundles, sweep, reach, pathTo, costsFor, turnWord, GraphEngine, bundleKeysFor, FLAG, SPEEDS, SNAP_MAX_M } from '../web/src/graph.js';
import { ROUTE, estimate, fmtTravel, toMinutes, atArrival, directionsUrl, minutesLegend, bundlesFor, Sweeper, GraphIndex, RouteServices, RouteError, routeMessage, serviceUrl, serviceOn, hasConsent, consentText, gridOrigin, osrmTableUrl, osrmRouteUrl, parseOsrmTable, parseOsrmRoute, motisPlanUrl, parseMotisPlan, journeyLine, legName, motisJourney, decodePolyline } from '../web/src/route.js';
import { parseOpeningHours } from '../web/src/hours.js';
import { placeFromOsm } from '../web/src/places.js';
import { searchPlaces, DEFAULT_FILTERS } from '../web/src/search.js';
import { encodeState, parseState } from '../web/src/state.js';
import { renderRow, renderPlaceCard, stepLine, whatLeaves } from '../web/src/ui.js';
import { legendLines } from '../web/src/markers.js';
import { Travel } from '../web/src/travel.js';

const FIX = '/tests/fixtures/route/';

export async function routingTests({ ok, eq, section, K }) {
  const town = await (await fetch(`${FIX}town.json`)).json();
  const at = (r, c) => { const [lon, lat] = town.corners[`${r},${c}`]; return { lon, lat }; };
  const load = async (key) => decodeBundle(await gunzip(await (await fetch(`${FIX}food/graph/12/${key}.bin`)).arrayBuffer()));
  const near = (a, b, tol) => Math.abs(a - b) <= tol;

  section('routing: the baked graph is read and joined');
  const west = await load('2187/1365'), east = await load('2188/1365');
  eq([west.nOwn, west.forX.length, west.a.length, east.nOwn, east.forX.length, east.a.length], [12, 6, 19, 15, 0, 20], 'the two bundles hold what the baker wrote (junctions, foreign junctions, edges)');
  const G = joinBundles([west, east]);
  eq([G.n, G.m], [28, 39], 'joined: 25 corners, the track\'s end and the island\'s two; 39 edges — the tile edge is gone');
  eq([...G.compSize].sort((a, b) => b - a), [26, 2], 'what hangs together: the town (26 junctions) and the island path (2)');
  ok(G.names.includes('Bridge Street') && G.names.includes('Row 3') && G.names[0] === '', 'street names come along, per bundle');
  {
    const deg = (p) => { const x = Math.round(((p.lon + 180) / 360) * 2 ** 28); let v = -1; for (let i = 0; i < G.n; i++) if (Math.abs(G.vx[i] - x) < 3) { const lat = (Math.atan(Math.sinh(Math.PI * (1 - (2 * G.vy[i]) / 2 ** 28))) * 180) / Math.PI; if (Math.abs(lat - p.lat) < 1e-5) v = i; } return v < 0 ? -1 : G.adjStart[v + 1] - G.adjStart[v]; };
    eq([deg(at(0, 2)), deg(at(2, 2)), deg(at(1, 1)), deg(at(0, 0))], [3, 3, 4, 2], 'a corner on the tile edge has all its streets: (0,2) three, (2,2) three, (1,1) four with the steps, (0,0) two');
  }
  await gunzip(new Uint8Array([1, 2, 3]).buffer).then((u) => eq([...u], [1, 2, 3], 'bytes that are not gzip pass through (a host that unwrapped the file)'));
  let threw = false; try { decodeBundle(new Uint8Array(50)); } catch { threw = true; }
  ok(threw, 'anything that is not a bundle is refused');

  section('routing: one sweep, every place — on foot');
  const walk00 = sweep(G, at(0, 0), 'walk');
  {
    const r = reach(G, walk00, at(2, 0));
    ok(near(r.m, 400, 2) && near(r.s, 375, 3), `across the river from (0,0) to (2,0): 200 m as the crow flies, 400 m on foot by the steps, 6¼ min (300 m at ${SPEEDS.walkKmh} km/h + 100 m of stairs at half) — got ${Math.round(r.m)} m, ${Math.round(r.s)} s`);
    const far = reach(G, walk00, at(4, 4));
    ok(near(far.m, 800, 3) && near(far.s, 600, 4), `the far corner: 800 m, 10 min — got ${Math.round(far.m)} m, ${Math.round(far.s)} s`);
    const mid = { lon: (at(0, 2).lon + at(0, 3).lon) / 2, lat: at(0, 2).lat + 20 / town.mLat };
    const m = reach(G, walk00, mid);
    ok(near(m.m, 270, 2) && near(m.s, 202.5, 3), `a place mid-block, 20 m back from the street: 250 m along + 20 m off = 270 m — got ${Math.round(m.m)} m, ${Math.round(m.s)} s`);
    const same = reach(G, walk00, { lon: (at(0, 0).lon + at(0, 1).lon) / 2, lat: at(0, 0).lat });
    ok(near(same.m, 50, 1) && same.end === 2, `a place on the origin's own block is reached along it: 50 m — got ${Math.round(same.m)} m`);
    const w = sweep(G, at(4, 0), 'walk');
    ok(near(reach(G, w, at(4, 1)).m, 117, 2), `the bent block counts its real length, 117 m — got ${Math.round(reach(G, w, at(4, 1)).m)} m`);
    const tr = reach(G, w, { lon: town.trackEnd[0], lat: town.trackEnd[1] });
    ok(near(tr.m, 100, 2) && near(tr.s, 75, 2), `a junction whose own bundle is not there is still an end to walk to (the track, 100 m) — got ${Math.round(tr.m)} m`);
    const w34 = sweep(G, at(3, 4), 'walk');
    ok(near(reach(G, w34, at(3, 0)).m, 400, 2), 'a one-way street is walked either way: 400 m against its arrow');
    ok(sweep(G, { lon: at(0, 0).lon - 0.01, lat: at(0, 0).lat }, 'walk') === null, `an origin more than ${SNAP_MAX_M} m from any way has no sweep (the estimate takes over)`);
    ok(reach(G, walk00, { lon: at(0, 4).lon + 0.01, lat: at(0, 4).lat }) === null, 'and a place that far from any way has no measured time');
    // The island: a path 14 m from the corner (0,0) that touches no street.
    const onIsland = { lon: town.island[0][0], lat: town.island[0][1] };
    const isl = sweep(G, onIsland, 'walk');
    ok(isl && G.compSize[isl.from.comp] === 26 && near(reach(G, isl, at(0, 1)).m, 120, 3), `standing on a path that leads nowhere, the sweep starts from the street beside it (10 m off): (0,1) is ${Math.round(reach(G, isl, at(0, 1)).m)} m away, not unreachable`);
    const toIsland = reach(G, walk00, { lon: town.island[1][0], lat: town.island[1][1] });
    ok(toIsland && near(toIsland.m, 40, 3) && toIsland.snap.comp === walk00.from.comp, `and a place on the island is reached from the street nearest it (${Math.round(toIsland.m)} m), never "unreachable"`);
    const short = sweep(G, at(0, 0), 'walk', { maxS: 120 });
    ok(near(reach(G, short, at(0, 1)).s, 75, 2) && reach(G, short, at(4, 4)) === null, 'the sweep stops at its limit: what lies beyond it stays unreached');
  }

  section('routing: by bike');
  {
    const c = costsFor('bike');
    ok(near(c.fwd[FLAG.FOOT | FLAG.BIKE_FWD], 3.6 / 15, 1e-6) && near(c.back[FLAG.FOOT | FLAG.BIKE_FWD], 3.6 / 4.8, 1e-6) && near(c.fwd[FLAG.FOOT | FLAG.STEPS], 3.6 / 2.4, 1e-6) && !isFinite(c.fwd[0]), 'ridden where riding is allowed that way, pushed at walking pace against a one-way, carried on stairs, never where nobody may go');
    const b34 = sweep(G, at(3, 4), 'bike');
    const back = reach(G, b34, at(3, 0));
    ok(near(back.m, 600, 3) && near(back.s, 144, 3), `against the one-way Row 3 a bike goes round by Row 2 or 4: 600 m, 2.4 min — got ${Math.round(back.m)} m, ${Math.round(back.s)} s`);
    const b30 = sweep(G, at(3, 0), 'bike');
    ok(near(reach(G, b30, at(3, 4)).m, 400, 2) && near(reach(G, b30, at(3, 4)).s, 96, 2), 'with the arrow: straight along it, 400 m in 96 s');
    const b00 = sweep(G, at(0, 0), 'bike');
    const over = reach(G, b00, at(2, 0));
    ok(near(over.s, 222, 3) && near(over.m, 400, 2), `across the river a bike is carried up the steps (72 s riding + 150 s on stairs = 222 s) rather than round by the bridge (240 s) — got ${Math.round(over.s)} s`);
    const b40 = sweep(G, at(4, 0), 'bike');
    ok(near(reach(G, b40, { lon: town.trackEnd[0], lat: town.trackEnd[1] }).s, 36, 1.5), `a loose track is ridden at ${SPEEDS.bikeUnpavedKmh} km/h: 100 m in 36 s`);
  }

  section('routing: the way to one place, and its steps');
  {
    const S = sweep(G, at(1, 0), 'walk');
    const p = pathTo(G, S, at(2, 2));
    eq(p.steps, [{ turn: 'start', name: 'Row 1', kind: 'street', m: 100 }, { turn: 'left', name: '', kind: 'steps', m: 100 }, { turn: 'right', name: 'Row 2', kind: 'street', m: 100 }], 'from (1,0) to (2,2): Row 1, left up the steps, right onto Row 2');
    ok(near(p.metres, 300, 2) && near(p.seconds, 300, 3), `300 m, 5 min — got ${Math.round(p.metres)} m, ${Math.round(p.seconds)} s`);
    const first = p.coords[0], last = p.coords[p.coords.length - 1];
    ok(p.coords.length === 4 && near(first[0], at(1, 0).lon, 1e-6) && near(last[0], at(2, 2).lon, 1e-6) && near(last[1], at(2, 2).lat, 1e-6) && near(p.coords[1][0], at(1, 1).lon, 2e-6) && near(p.coords[2][1], at(2, 1).lat, 2e-6), 'the line runs origin → (1,1) → (2,1) → the place, across the tile edge');
    const S2 = sweep(G, at(4, 0), 'walk');
    const bend = pathTo(G, S2, at(4, 2));
    ok(bend.steps.length === 1 && bend.steps[0].name === 'Row 4' && near(bend.steps[0].m, 217, 2) && bend.coords.length === 4, 'two blocks of one street are ONE step (217 m), and the line follows the bend');
    const mid = { lon: (at(0, 2).lon + at(0, 3).lon) / 2, lat: at(0, 2).lat + 20 / town.mLat };
    const m = pathTo(G, walk00, mid);
    ok(m.steps.length === 1 && near(m.steps[0].m, 250, 2) && near(m.coords[m.coords.length - 2][0], mid.lon, 1e-6) && near(m.coords[m.coords.length - 2][1], at(0, 2).lat, 2e-6), 'a place mid-block: the line leaves the street beside it');
    eq([turnWord(0, 90), turnWord(0, -90), turnWord(350, 10), turnWord(0, 40), turnWord(0, 140), turnWord(0, 180), turnWord(90, 45)], ['right', 'left', 'straight', 'slight right', 'sharp right', 'back', 'slight left'], 'turns from headings');
    ok(pathTo(G, walk00, { lon: at(0, 4).lon + 0.01, lat: at(0, 4).lat }) === null, 'no way near the place: no route');
  }

  section('routing: the engine — bundles fetched once, a missing bundle is not an error');
  {
    const seen = [];
    const eng = new GraphEngine({ fetchImpl: (u, i) => { seen.push(String(u).replace(FIX, '')); return fetch(u, i); } });
    const base = `${FIX}food/graph/`;
    const q = { base, keys: ['2187/1365', '2188/1365', '2189/1365'], origin: at(0, 0), mode: 'walk', targets: [at(2, 0).lon, at(2, 0).lat, at(4, 4).lon, at(4, 4).lat, at(0, 4).lon + 0.01, at(0, 4).lat] };
    const r = await eng.times(q);
    ok(r.ok && near(r.seconds[0], 375, 3) && near(r.metres[1], 800, 3) && Number.isNaN(r.seconds[2]), 'times for three places in one go; the unreachable one is NaN');
    await eng.times({ ...q, mode: 'bike' }); await eng.times(q);
    eq(seen.length, 3, 'three bundles asked for once each (one of them 404), however many sweeps follow');
    const route = await eng.route({ ...q, origin: at(1, 0), target: at(2, 2) });
    ok(route.ok && route.steps.length === 3 && near(route.metres, 300, 2), 'the route comes from the same engine');
    const lone = await new GraphEngine().times({ ...q, keys: ['2187/1365'] });
    ok(lone.ok && near(lone.seconds[0], 375, 3) && Number.isNaN(lone.seconds[1]), 'with only the west bundle loaded: the west answers, the east has no time (never a wrong one)');
    const none = await new GraphEngine().times({ ...q, keys: ['2189/1365'] });
    ok(!none.ok && none.why === 'graph' && Number.isNaN(none.seconds[0]), 'no bundle at all: "no graph", every place left to the estimate');
    const sw = new Sweeper({ useWorker: false });
    ok(near((await sw.times(q)).seconds[0], 375, 3), 'the Sweeper runs the engine in the page when asked to');
    // The Web Worker itself is exercised in the real app (tests/route.test.html): this page runs on virtual time, which a worker does not keep.
    const idx = new GraphIndex({ baseUrl: `${FIX}food/` }); await idx.load();
    ok(idx.covers('2187/1365') && !idx.covers('2189/1365') && idx.index.speeds.walkKmh === SPEEDS.walkKmh, 'the graph index says which bundles exist, and carries the speeds the app uses');
    const gone = new GraphIndex({ baseUrl: `${FIX}nowhere/` }); await gone.load();
    ok(!gone.covers('2187/1365'), 'no graph beside the food layer: covers nothing, quietly');
    const has = (k) => idx.covers(k);
    const area = { south: at(0, 0).lat, north: at(4, 4).lat, west: at(0, 0).lon, east: at(4, 4).lon };
    eq(bundlesFor(at(0, 0), area, has), ['2187/1365', '2188/1365'], 'a search over the town needs both bundles, the origin\'s first');
    eq(bundlesFor({ lon: at(0, 0).lon - 0.2, lat: at(0, 0).lat }, area, has), null, 'an origin on ground with no graph: none (estimates)');
    eq(bundlesFor(at(0, 0), { ...area, north: area.north + 1 }, has), null, 'an origin far from what is listed: no sweep');
    eq(bundleKeysFor({ west: 12.30, east: 12.31, south: 51.34, north: 51.341 }), ['2187/1365', '2188/1365'], 'bundle keys of a box');
  }

  section('routing: estimates, anywhere in the world');
  {
    eq(estimate(1000, 'walk'), { min: 16, m: 1300, src: 'estimate' }, `1 km as the crow flies on foot: × ${ROUTE.detour} at ${SPEEDS.walkKmh} km/h = 16 min`);
    eq(estimate(1000, 'bike').min, 5, 'by bike: 5 min');
    eq([estimate(10, 'walk').min, estimate(null, 'walk')], [1, null], 'never 0 minutes; no distance, no estimate');
    eq([fmtTravel({ min: 9, src: 'estimate' }), fmtTravel({ min: 9, src: 'graph' }), fmtTravel({ min: 9, src: 'server' }), fmtTravel({ min: 150, src: 'estimate' }), fmtTravel(null)], ['about 9 min', '9 min', '9 min', 'about 2.5 h', ''], 'an estimate always says "about"; a measured time never does');
    eq([toMinutes(20), toMinutes(375), toMinutes(89)], [1, 6, 1], 'seconds to whole minutes');
    const h = parseOpeningHours('Mo-Su 10:00-22:00');
    const at2140 = new Date(2026, 9, 28, 21, 40);
    eq([atArrival(h, at2140, 10).state, atArrival(h, at2140, 25).state, atArrival(h, new Date(2026, 9, 28, 9, 50), 15).state], ['open', 'closed', 'open'], 'open when I arrive: 21:40 + 10 min yes, + 25 min no; 9:50 + 15 min yes (it opens on the way)');
    const lg = minutesLegend({ mode: 'walk', measured: 40, estimated: 2, originName: 'you' });
    ok(/measured on this device/.test(lg) && /4\.8 km\/h/.test(lg) && /× 1\.3/.test(lg) && /from you/.test(lg), 'the legend says measured, from where, at what speed — and what "about" means');
    const lg2 = minutesLegend({ mode: 'bike', measured: 0, estimated: 30 });
    ok(/estimate/.test(lg2) && /15 km\/h/.test(lg2) && /no street network on this device/.test(lg2) && !/measured on this device/.test(lg2), 'with no graph it says every minute is an estimate, and why');
    ok(/routing server/.test(minutesLegend({ mode: 'walk', server: 25, estimated: 10 })), 'server-measured minutes are named as such');
  }

  section('routing: hand-off to the phone\'s map apps, per mode');
  {
    const p = placeFromOsm({ type: 'node', id: 5, lat: 51.3401234, lon: 12.3751234, tags: { amenity: 'cafe', name: 'Kaffee & Kuchen' } });
    eq(directionsUrl(p, 'walk'), 'https://www.google.com/maps/dir/?api=1&destination=51.340123,12.375123&travelmode=walking', 'walking: the documented dir link, destination by position');
    ok(directionsUrl(p, 'bike').endsWith('travelmode=bicycling') && directionsUrl(p, 'transit').endsWith('travelmode=transit'), 'bicycling and transit likewise');
    const g = { ...p, google: { id: 'ChIJabc' } };
    eq(directionsUrl(g, 'transit'), 'https://www.google.com/maps/dir/?api=1&destination=Kaffee%20%26%20Kuchen&destination_place_id=ChIJabc&travelmode=transit', 'with Google\'s id the destination is that very place');
    ok(!/origin=/.test(directionsUrl(p, 'walk')), 'no origin is put in the link: the map app starts from where the phone is');
  }

  section('routing: results know their minutes — within N, open on arrival, nearest by time');
  {
    const mk = (id, lat, lon, tags) => placeFromOsm({ type: 'node', id, lat, lon, timestamp: '2026-01-01T00:00:00Z', tags: { amenity: 'restaurant', name: `P${id}`, ...tags } });
    const places = [mk(1, 51.341, 12.375, { opening_hours: 'Mo-Su 10:00-22:00' }), mk(2, 51.3415, 12.375, { opening_hours: 'Mo-Su 10:00-21:50' }), mk(3, 51.345, 12.375, {}), mk(4, 51.3405, 12.375, { opening_hours: 'Mo-Su 10:00-22:00' })];
    const now = new Date(2026, 9, 28, 21, 40);
    // Minutes as a river would make them: the nearest as the crow flies (P4) is the longest walk.
    const mins = { 'osm:n1': 5, 'osm:n2': 12, 'osm:n3': 30, 'osm:n4': 25 };
    const ctx = { knowledge: K, now, center: { lat: 51.34, lon: 12.375 }, localCuisines: new Map(), googleRanks: new Map(), googleQuery: '', travel: (p) => ({ min: mins[p.key], m: 0, src: 'graph' }) };
    const run = (f, sort = 'nearest') => searchPlaces(places, [], { ...DEFAULT_FILTERS, ...f }, sort, ctx).map((r) => r.place.name);
    eq(run({}), ['P1', 'P2', 'P4', 'P3'], 'Nearest is by minutes when they are known: P4, closest as the crow flies, lists third');
    eq(run({ withinMin: 15 }), ['P1', 'P2'], 'within 15 min');
    eq(run({ openArrive: true }), ['P1'], 'open when I arrive: P2 shuts at 21:50, 12 min away at 21:40 — out; P4 is 25 min away and shuts at 22:00 — out; P3 has no hours — not vouched for');
    eq(run({ openNow: true }), ['P1', 'P2', 'P4'], 'while "open now" still lists all three that are open this minute');
    const r = searchPlaces(places, [], DEFAULT_FILTERS, 'nearest', ctx);
    eq([r[1].travel.min, r[1].arrive.state, r[0].arrive.state], [12, 'closed', 'open'], 'each result carries its minutes and its state on arrival');
    const noTravel = searchPlaces(places, [], DEFAULT_FILTERS, 'nearest', { ...ctx, travel: undefined }).map((x) => x.place.name);
    eq(noTravel, ['P4', 'P1', 'P2', 'P3'], 'without minutes the list is by distance, exactly as before');
    const st = parseState(`#${encodeState({ query: '', chipOverrides: {}, view: null, match: 'all', sort: 'nearest', place: null, scroll: 0, filters: { ...DEFAULT_FILTERS, withinMin: 10, openArrive: true } })}`);
    eq([st.filters.withinMin, st.filters.openArrive], [10, true], '"within 10 min" and "open on arrival" travel in the link');
    eq([parseState('#start=cold&f=arrive,w:10&v=1,2,3').filters.withinMin, parseState('#f=w:999').filters.withinMin, parseState('').filters.withinMin], [0, 0, 0], 'a cold start forgets them; nonsense is ignored');
  }

  section('routing: the row, the card and the legend say it');
  {
    const place = placeFromOsm({ type: 'node', id: 9, lat: 51.341, lon: 12.375, timestamp: '2026-01-01T00:00:00Z', tags: { amenity: 'cafe', name: 'Kandler', opening_hours: 'Mo-Su 10:00-22:00' } });
    const now = new Date(2026, 9, 28, 21, 50);
    const res = (travel) => searchPlaces([place], [], DEFAULT_FILTERS, 'nearest', { knowledge: K, now, center: { lat: 51.34, lon: 12.375 }, localCuisines: new Map(), googleRanks: new Map(), googleQuery: '', travel: travel ? () => travel : undefined })[0];
    const row = (r) => renderRow(r, { units: 'metric', onOpen() {} });
    eq([row(res({ min: 3, m: 150, src: 'graph' })).querySelector('.dist').textContent, row(res({ min: 3, m: 150, src: 'estimate' })).querySelector('.dist').textContent, row(res(null)).querySelector('.dist').textContent], ['3 min · 110 m', 'about 3 min · 110 m', '110 m'], 'a row: minutes · metres; "about" when estimated; metres alone when there are no minutes');
    ok(/shut by arrival/.test(row(res({ min: 15, m: 900, src: 'graph' })).querySelector('.meta').textContent) && !/shut by arrival/.test(row(res({ min: 3, m: 150, src: 'graph' })).textContent), 'open now but shut by the time you get there: the row says so');
    const draw = (r, go) => { const box = document.createElement('aside'); renderPlaceCard(box, r, { query: '', units: 'metric', full: true, onClose() {}, onToggle() {}, onShare() {}, onCopyAndOpen() {}, go }); return box; };
    const calls = [];
    const go = { mode: 'walk', times: { walk: { min: 3, m: 150, src: 'graph' }, bike: { min: 1, m: 160, src: 'estimate' } }, route: null, transit: null, routeHint: 'A tap shows the way.', canTransit: true, transitHost: 't.example', canOrigin: true, isOrigin: false, onRoute: (m) => calls.push(`route ${m}`), onClearRoute: () => calls.push('clear'), onTransit: () => calls.push('transit'), onOrigin: () => calls.push('origin') };
    const card = draw(res({ min: 3, m: 150, src: 'graph' }), go);
    eq([...card.children].map((n) => n.className), ['grab', 'card-head', 'card-actions', 'sheet-body card-details'], 'the card keeps its one shape with "Getting there" inside its details');
    eq([...card.querySelectorAll('.card-actions > *')].map((n) => n.dataset.act), ['route', 'maps', 'share', 'more'], 'Route · Google Maps · Share · More: the way there straight from the strip (Jim, 2026-11-18)');
    eq([card.querySelector('.card-dist').textContent, [...card.querySelectorAll('.card-details h3')].find((h) => h.textContent === 'Getting there')?.textContent, [...card.querySelectorAll('.go-modes > *')].map((b) => `${b.dataset.act}:${b.textContent}:${b.classList.contains('tonal') ? 'tonal' : 'text'}`)], ['3 min · ≈ 110 m', 'Getting there', ['route-walk:3 min:text', 'route-bike:about 1 min:text', 'transit:Transit times:text', 'drive:Drive (in Google Maps):text']], 'line 2 has the minutes; the details hold Walk · Bike · Transit · Drive (a Google Maps hand-off) as text buttons (the strip\'s Route is the tonal one)');
    ok([...card.querySelectorAll('.go-modes .btn, .go-handoff .btn')].every((b) => b.querySelector('svg.ic') && b.querySelector('.btn-label')) && card.querySelectorAll('.btn.primary').length === 0, 'every way of going has its icon and a one-line label; nothing is a filled button');
    ok(/Transit times asks t\.example, once per tap/.test(card.querySelector('.go-hint').textContent), 'which server a tap would ask is on the card before the tap');
    for (const a of ['route-bike', 'transit', 'origin']) card.querySelector(`[data-act="${a}"]`).click();
    eq(calls, ['route bike', 'transit', 'origin'], 'the buttons do what they say');
    const withRoute = draw(res({ min: 3, m: 150, src: 'graph' }), { ...go, canTransit: false, route: { mode: 'walk', seconds: 200, metres: 260, src: 'server', credit: 'Route by X · © OpenStreetMap contributors', steps: [{ turn: 'start', name: 'Hainstraße', kind: 'street', m: 200 }, { turn: 'slight right', name: '', kind: 'path', m: 60 }] }, transit: { journeys: [], walk: null, credit: 'Timetables: T', host: 't.example' } });
    eq(withRoute.querySelector('.card-dist').textContent, '3 min · 260 m', 'with a way drawn the card line gives ITS minutes and length — one distance per place on the screen');
    eq([...withRoute.querySelectorAll('.go-steps li')].map((n) => n.textContent), ['Start on Hainstraße · 200 m', 'Slight right onto the path · 60 m'], 'a route\'s steps');
    ok(/Route by X/.test(withRoute.querySelector('.go-route .go-credit').textContent) && !withRoute.querySelector('[data-act="clear-route"]') && !withRoute.querySelector('[data-act="route-walk"]') && !!withRoute.querySelector('[data-act="route-bike"]') && !withRoute.querySelector('[data-act="transit"]') && /No transit data here/.test(withRoute.querySelector('.go-transit').textContent), 'a server\'s route carries its credit; the way drawn is not offered again (no Walk, no Clear route: the strip and the pill do that); no transit button without a server; "No transit data here" said plainly');
    ok(/Finding the way/.test(draw(res(null), { ...go, route: { busy: true, mode: 'walk' } }).textContent) && /No way there/.test(draw(res(null), { ...go, route: { error: 'No way there was found.', mode: 'walk' } }).querySelector('.go-error').textContent), 'waiting and failing are both said');
    eq([stepLine({ turn: 'straight', name: '', kind: 'steps', m: 40 }), stepLine({ turn: 'back', name: 'A', kind: 'street', m: 1200 }), stepLine({ turn: 'left', name: 'B', kind: 'street', m: 90 }, 'imperial')], ['Take the steps · 40 m', 'Turn back onto A · 1.2 km', 'Left onto B · 300 ft'], 'steps as words, in the units chosen');
    const spot = { place: { key: 'spot:1,2', kind: 'spot', name: '', label: 'Marked spot', lat: 51.34, lon: 12.375, cuisines: [], diet: {}, names: {}, tags: {}, hours: null, hoursRaw: null }, evidence: [], hours: { state: 'unknown' }, stale: null, distance: 300, travel: { min: 5, m: 390, src: 'estimate' }, arrive: null };
    const sc = draw(spot, go);
    eq([sc.querySelector('.card-name').textContent, sc.querySelector('.card-kind').textContent, sc.querySelector('.card-dist').textContent, sc.querySelector('.card-state').textContent], ['Marked spot', '51.34000, 12.37500', 'about 5 min · ≈ 300 m', ''], 'a marked spot uses the same card: its position, its minutes, and no word about hours it cannot have');
    const lg = Object.fromEntries(legendLines({ hasQuery: false, sort: 'nearest', fromMe: true, minutes: 'Minutes are measured…' }));
    ok(lg.Minutes === 'Minutes are measured…' && /by the minutes it takes from you/.test(lg.Order) && !('Minutes' in Object.fromEntries(legendLines({ hasQuery: false, sort: 'nearest' }))), 'the legend gains a Minutes line, and "nearest" is said to mean minutes — only where there are minutes');
    const off = whatLeaves({ routeAsk: false }, ['https://overpass-api.de/api/interpreter']);
    const on = whatLeaves({ transitUrl: 'https://api.transitous.org/api/v6/plan', routeConsent: { 'routing.openstreetmap.de': '2026-11-17' } }, []);
    ok(off.some((t) => /switched off — nothing is sent/.test(t)) && off.some((t) => /no server is set/.test(t)) && off.some((t) => /overpass-api\.de/.test(t)) && off.some((t) => /Google: nothing/.test(t)), 'what leaves this phone, with servers off: said for each party');
    ok(on.some((t) => /routing\.openstreetmap\.de/.test(t) && /You have agreed/.test(t)) && on.some((t) => /api\.transitous\.org/.test(t) && /not been asked yet/.test(t)) && on[0].startsWith('Nothing, for walking and cycling'), '… and with them on: who, what, and whether you agreed');
  }

  section('routing: the list\'s minutes — measured where the device has the streets, estimated elsewhere');
  {
    const changes = [];
    const sweeper = new Sweeper({ useWorker: false });
    const T = new Travel({ onChange: (why) => changes.push(why), sweeper, delayMs: 0 });
    await T.setLayer(`${FIX}food/`);
    const P = (key, p) => ({ key, ...p });
    const places = [P('a', at(2, 0)), P('b', at(4, 4)), P('c', { lon: at(0, 4).lon + 0.01, lat: at(0, 4).lat })];
    const area = { south: at(0, 0).lat, north: at(4, 4).lat, west: at(0, 0).lon, east: at(4, 4).lon };
    eq(T.lookup(places[0], 200), { min: 3, m: 260, src: 'estimate' }, 'before any sweep: an estimate');
    T.update({ origin: at(0, 0), area, mode: 'walk', places });
    await new Promise((r) => setTimeout(r, 50)); for (let i = 0; i < 40 && !T.graphTimes.size; i++) await new Promise((r) => setTimeout(r, 25));
    eq([T.lookup(places[0], 200).min, T.lookup(places[0], 200).src, T.lookup(places[1], 566).min, T.lookup(places[2], 700).src, T.onDevice], [6, 'graph', 10, 'estimate', true], 'after it: 6 and 10 measured minutes; the place off the network keeps its estimate');
    eq(changes.filter((c) => c === 'times').length, 1, 'one change told to the list');
    const before = changes.length;
    T.update({ origin: at(0, 0), area, mode: 'walk', places });
    await new Promise((r) => setTimeout(r, 60));
    eq(changes.length, before, 'the same places again: nothing to do, nothing told');
    eq(T.stats([{ travel: T.lookup(places[0], 200) }, { travel: T.lookup(places[2], 700) }, { travel: { src: 'server' } }]), { measured: 1, server: 1, estimated: 1 }, 'how a list got its minutes');
    const both = T.both(places[0], 200);
    eq([both.walk.min, both.walk.src, both.bike.src], [6, 'graph', 'estimate'], 'a card asks for both ways: the list\'s at once, the other estimated…');
    for (let i = 0; i < 40 && T.both(places[0], 200).bike.src !== 'graph'; i++) await new Promise((r) => setTimeout(r, 25));
    eq([T.both(places[0], 200).bike.min, T.both(places[0], 200).bike.src], [4, 'graph'], '… then measured (222 s by bike)');
    const route = await T.routeLocal(places[0], 'walk');
    ok(route && route.src === 'graph' && route.steps.length >= 3 && Math.abs(route.metres - 400) < 3, 'and the way there, from the same network');
    T.update({ origin: at(0, 0), area, mode: 'bike', places });
    eq([T.graphTimes.size, T.lookup(places[0], 200).src], [0, 'estimate'], 'another way of going: the old minutes are dropped at once (never shown as the new ones)');
    T.update({ origin: { lat: -12.05, lon: -77.04 }, area: { south: -12.07, north: -12.03, west: -77.06, east: -77.02 }, mode: 'walk', places });
    eq([T.onDevice, T.bundles(), await T.routeLocal(places[0])], [false, null, null], 'in Lima: no street network on the device — estimates, and no local route');
    eq(T.setServerTimes(new Map([['a', { s: 600, m: 700 }]])), 1, 'a server\'s answer is taken in');
    eq(T.lookup(places[0], 200), { min: 10, m: 700, src: 'server' }, 'and shown as measured by the server');
  }

  // ── servers: scripted answers in the services' documented shapes ──
  const answer = (status, body) => ({ status, ok: status >= 200 && status < 300, json: async () => { if (typeof body === 'string') throw new Error('not json'); return body; } });
  const make = (script, prefs = {}) => {
    const t = { calls: [], now: 1_800_000_000_000, online: true, slept: [], prefs: { ...prefs } };
    const mem = new Map();
    t.client = new RouteServices({ prefs: () => t.prefs, now: () => t.now, online: () => t.online, sleep: async (ms) => { t.slept.push(ms); t.now += ms; },
      store: { get: async (k) => mem.get(k), set: async (k, v) => { mem.set(k, JSON.parse(JSON.stringify(v))); } },
      fetchImpl: async (url) => { t.calls.push(String(url)); return script(String(url), t.calls.length); } });
    t.mem = mem;
    return t;
  };
  const here = { lat: -12.04612, lon: -77.04283 }; // Lima: nothing baked there
  const spots = Array.from({ length: 30 }, (_, i) => ({ key: `osm:n${i}`, lat: -12.05 + i * 0.001, lon: -77.04 }));

  section('routing servers: addresses, switches, consent');
  {
    eq([serviceUrl({}, 'walk'), serviceUrl({}, 'bike'), serviceUrl({}, 'transit')], ['https://routing.openstreetmap.de/routed-foot', 'https://routing.openstreetmap.de/routed-bike', ''], 'defaults: FOSSGIS\'s OSRM for foot and bike; NO transit server until a person sets one');
    eq([serviceUrl({ routeWalkUrl: ' https://osrm.example/foot/ ' }, 'walk'), serviceUrl({ routeWalkUrl: 'http://insecure.example' }, 'walk'), serviceUrl({ routeWalkUrl: 'javascript:alert(1)' }, 'walk')], ['https://osrm.example/foot', '', ''], 'an address in Settings replaces the default; only https is asked');
    eq([serviceOn({}, 'walk'), serviceOn({ routeAsk: false }, 'walk'), serviceOn({}, 'transit'), serviceOn({ transitUrl: ROUTE.services.transit.suggest }, 'transit'), serviceOn({ transitUrl: ROUTE.services.transit.suggest, transitAsk: false }, 'transit')], [true, false, false, true, false], 'each kind has its switch; transit is off until it has an address');
    eq([hasConsent({}, 'a.example'), hasConsent({ routeConsent: { 'a.example': '2026-11-17' } }, 'a.example'), hasConsent({ routeConsent: { 'a.example': '2026-11-17' } }, 'b.example')], [false, true, false], 'consent is per server');
    const c = consentText('times', 'routing.openstreetmap.de', { operator: 'FOSSGIS e.V.' });
    ok(c.title === 'Ask routing.openstreetmap.de?' && c.confirm === 'Ask routing.openstreetmap.de' && /starting point/.test(c.lines[0]) && /25 places/.test(c.lines[0]) && /FOSSGIS/.test(c.lines[1]) && /network address/.test(c.lines[1]) && /never in the background/.test(c.lines[2]) && /search words/.test(c.lines[3]) && /withdraw/.test(c.lines[4]), 'the ask names the server, what is sent, when, what is not, and how to withdraw');
    ok(/to about 1 m/.test(consentText('route', 'x').lines[0]) && /time the request arrives/.test(consentText('transit', 'x').lines[0]), 'a route and a transit ask each say their own');
    eq(gridOrigin(here), { lat: -12.046, lon: -77.043 }, 'a table\'s origin is snapped to a ~55 m grid before it is sent');
  }

  section('routing servers: real times — one request, reused');
  {
    const table = (url) => { const n = url.split('/table/v1/driving/')[1].split('?')[0].split(';').length; return answer(200, { code: 'Ok', durations: [Array.from({ length: n }, (_, i) => (i === 3 ? null : i * 60))], distances: [Array.from({ length: n }, (_, i) => i * 80)], sources: [{}], destinations: [] }); };
    const t = make(table);
    const r = await t.client.times('walk', here, spots);
    eq(t.calls.length, 1, 'thirty places listed: ONE request');
    const u = new URL(t.calls[0]);
    eq([u.origin + u.pathname.split('/table')[0], u.searchParams.get('sources'), u.searchParams.get('annotations'), u.pathname.split('/table/v1/driving/')[1].split(';').length], ['https://routing.openstreetmap.de/routed-foot', '0', 'duration,distance', 26], 'to the foot server\'s table service: the origin and the first 25, origin as the only source');
    ok(u.pathname.includes('/-77.043,-12.046;-77.04,-12.05;') && !/\d\.\d{5,}/.test(u.pathname), 'coordinates as lon,lat; the origin on its grid; nothing finer than 4 decimals');
    eq([r.asked, r.times.size, r.times.get('osm:n0'), r.times.has('osm:n2'), r.times.has('osm:n25'), r.host], [25, 24, { s: 60, m: 80 }, false, false, 'routing.openstreetmap.de'], '24 answers (one place has no way to it: null), none for the 26th on');
    const again = await t.client.times('walk', { lat: here.lat + 0.0001, lon: here.lon }, spots);
    eq([t.calls.length, again.asked, again.times.size], [1, 0, 24], 'asked again from the same ~55 m cell: nothing is sent, the answer is reused');
    eq((await t.client.knownTimes('walk', here)).size, 24, 'and what is known can be read without asking');
    const t2 = make(table); t2.mem.set('routeCache', t.mem.get('routeCache'));
    t2.client = new RouteServices({ prefs: () => ({}), now: () => t.now + 3600000, store: { get: async (k) => t2.mem.get(k), set: async () => {} }, fetchImpl: async (url) => { t2.calls.push(url); return table(url); } });
    eq([(await t2.client.times('walk', here, spots)).asked, t2.calls.length], [0, 0], 'the answers survive a restart (kept on the device)');
    await t.client.times('bike', here, spots.slice(0, 3));
    ok(t.calls.length === 2 && t.calls[1].startsWith('https://routing.openstreetmap.de/routed-bike/table/') && t.slept.length === 1 && t.slept[0] === ROUTE.minGapMs, `by bike asks the bike server — and waits ${ROUTE.minGapMs} ms after the last request first`);
    const off = make(table, { routeAsk: false });
    let e = null; try { await off.client.times('walk', here, spots); } catch (x) { e = x; }
    ok(e instanceof RouteError && e.kind === 'off' && off.calls.length === 0, 'switched off in Settings: nothing is sent');
  }

  section('routing servers: failures are said, and the server is left alone');
  {
    const t = make((url, n) => (n === 1 ? answer(429, 'Too Many Requests') : answer(200, { code: 'Ok', durations: [[0, 60]], distances: [[0, 80]] })));
    let e = null; try { await t.client.times('walk', here, spots.slice(0, 1)); } catch (x) { e = x; }
    ok(e?.kind === 'limit' && e.retryS === 120 && /too many requests — left alone for 2 min/.test(routeMessage(e)), `429: "${routeMessage(e)}"`);
    e = null; try { await t.client.times('walk', here, spots.slice(0, 1)); } catch (x) { e = x; }
    ok(e?.kind === 'wait' && t.calls.length === 1 && /resting/.test(routeMessage(e)), 'while it rests nothing is sent');
    t.now += 121000;
    ok((await t.client.times('walk', here, spots.slice(0, 1))).times.size === 1 && t.client.resting('routing.openstreetmap.de') === 0, 'after the rest it is asked again, and an answer clears the slate');
    const kinds = [];
    for (const [script, online] of [[() => answer(503, 'x'), true], [() => { throw new TypeError('Failed to fetch'); }, true], [() => { const x = new Error('aborted'); x.name = 'AbortError'; throw x; }, true], [() => answer(200, '<html>login</html>'), true], [() => answer(200, {}), false], [() => answer(200, { code: 'InvalidQuery', message: 'x' }), true]]) {
      const k = make(script); k.online = online;
      try { await k.client.times('walk', here, spots.slice(0, 1)); kinds.push('ok'); } catch (x) { kinds.push(x.kind); }
    }
    eq(kinds, ['busy', 'unreachable', 'timeout', 'bad', 'offline', 'bad'], 'busy, unreachable, silent, a sign-in page, no network, a refused query: each told apart');
    const twice = make(() => answer(500, 'x'));
    try { await twice.client.times('walk', here, spots.slice(0, 1)); } catch { /* first */ }
    twice.now += 121000;
    let e2 = null; try { await twice.client.times('walk', here, spots.slice(0, 1)); } catch (x) { e2 = x; }
    eq(e2?.retryS, 240, 'a server that keeps failing rests twice as long each time');
    ok(/No server is set/.test(routeMessage(new RouteError('off', ''))) && /No network/.test(routeMessage(new RouteError('offline', 'x'))), 'every kind has its sentence');
  }

  section('routing servers: one route (OSRM\'s documented answer)');
  {
    const osrm = { code: 'Ok', waypoints: [{}, {}], routes: [{ distance: 812.4, duration: 601.2, weight: 601.2, weight_name: 'duration', geometry: { type: 'LineString', coordinates: [[-77.04283, -12.04612], [-77.0431, -12.047], [-77.044, -12.0471], [-77.0445, -12.05]] },
      legs: [{ distance: 812.4, duration: 601.2, summary: '', steps: [
        { distance: 100.2, duration: 72, name: 'Jirón de la Unión', mode: 'walking', geometry: {}, maneuver: { type: 'depart', location: [-77.04283, -12.04612], bearing_before: 0, bearing_after: 190 } },
        { distance: 80, duration: 58, name: 'Jirón de la Unión', mode: 'walking', geometry: {}, maneuver: { type: 'new name', modifier: 'straight', location: [0, 0], bearing_before: 190, bearing_after: 190 } },
        { distance: 300, duration: 220, name: 'Avenida Emancipación', mode: 'walking', geometry: {}, maneuver: { type: 'turn', modifier: 'right', location: [0, 0], bearing_before: 190, bearing_after: 280 } },
        { distance: 332.2, duration: 251, name: '', mode: 'walking', geometry: {}, maneuver: { type: 'turn', modifier: 'slight left', location: [0, 0], bearing_before: 280, bearing_after: 250 } },
        { distance: 0, duration: 0, name: '', mode: 'walking', geometry: {}, maneuver: { type: 'arrive', location: [-77.0445, -12.05], bearing_before: 250, bearing_after: 0 } }] }] }] };
    const t = make(() => answer(200, osrm));
    const target = { lat: -12.05, lon: -77.0445 };
    const r = await t.client.route('walk', here, target);
    eq(t.calls, ['https://routing.openstreetmap.de/routed-foot/route/v1/driving/-77.04283,-12.04612;-77.0445,-12.05?overview=full&geometries=geojson&steps=true&alternatives=false'], 'one request: origin;destination as lon,lat, the full line, steps');
    eq([Math.round(r.seconds), Math.round(r.metres), r.coords.length, r.src, r.host], [601, 812, 4, 'server', 'routing.openstreetmap.de'], 'time, length and the line as the server gave them');
    eq(r.steps, [{ turn: 'start', name: 'Jirón de la Unión', kind: 'street', m: 180 }, { turn: 'right', name: 'Avenida Emancipación', kind: 'street', m: 300 }, { turn: 'slight left', name: '', kind: 'path', m: 332 }], 'its steps in our shape: the same street is one step, "arrive" is not a step');
    ok(/OpenStreetMap/.test(r.credit) && /FOSSGIS/.test(r.credit), 'credit travels with the answer');
    await t.client.route('walk', here, target);
    eq(t.calls.length, 1, 'the same route again is not asked again');
    const none = make(() => answer(400, { code: 'NoRoute', message: 'Impossible route between points' }));
    eq(await none.client.route('walk', here, target), null, 'OSRM\'s "NoRoute" is "no way there" (null), not a failure');
    eq(none.client.resting('routing.openstreetmap.de'), 0, 'and the server is not set aside for it');
    ok(osrmRouteUrl('https://x.example/bike', here, target).startsWith('https://x.example/bike/route/v1/driving/') && osrmTableUrl('https://x.example', here, [target]).endsWith('?sources=0&annotations=duration,distance'), 'URL builders');
    let bad = null; try { parseOsrmTable({ code: 'Ok' }, 2, 'h'); } catch (x) { bad = x; }
    ok(bad?.kind === 'bad' && parseOsrmRoute({ code: 'NoSegment' }) === null, 'an answer without a table is refused; NoSegment is no route');
  }

  section('routing servers: transit for one place (MOTIS\'s documented answer)');
  {
    const now = Date.parse('2026-11-17T17:00:00Z');
    const iso = (min) => new Date(now + min * 60000).toISOString();
    const leg = (mode, s, e, extra = {}) => ({ mode, from: { name: extra.from || 'A', lat: 0, lon: 0, ...(extra.track ? { track: extra.track } : {}) }, to: { name: 'B', lat: 0, lon: 0 }, duration: (e - s) * 60, startTime: iso(s), endTime: iso(e), scheduledStartTime: iso(s), scheduledEndTime: iso(e), realTime: !!extra.live, scheduled: true, legGeometry: { points: '', precision: 6, length: 0 }, ...extra.fields });
    const plan = { requestParameters: {}, debugOutput: {}, from: { name: 'START', lat: 0, lon: 0 }, to: { name: 'END', lat: 0, lon: 0 }, previousPageCursor: '', nextPageCursor: '',
      direct: [{ duration: 2400, startTime: iso(0), endTime: iso(40), transfers: 0, id: 'd', legs: [leg('WALK', 0, 40)] }],
      itineraries: [
        { duration: 1080, startTime: iso(6), endTime: iso(24), transfers: 1, id: 'a', legs: [leg('WALK', 6, 9), leg('TRAM', 9, 15, { live: true, from: 'Hauptbahnhof', track: '3', fields: { routeShortName: '11', headsign: 'Markkleeberg' } }), leg('WALK', 15, 16), leg('BUS', 17, 22, { fields: { routeShortName: '70' } }), leg('WALK', 22, 24)] },
        { duration: 1500, startTime: iso(12), endTime: iso(37), transfers: 0, id: 'b', legs: [leg('WALK', 12, 15), leg('SUBURBAN', 15, 33, { from: 'Markt', fields: { routeShortName: 'S1', displayName: 'S1' } }), leg('WALK', 33, 37)] },
        { duration: 1200, startTime: iso(2), endTime: iso(22), transfers: 0, id: 'c', legs: [leg('WALK', 2, 22)] }] };
    const t = make(() => answer(200, plan), { transitUrl: 'https://api.transitous.org/api/v6/plan' }); t.now = now;
    const target = { lat: -12.05, lon: -77.0445 };
    const r = await t.client.transit(here, target);
    eq(t.calls, ['https://api.transitous.org/api/v6/plan?fromPlace=-12.0461,-77.0428&toPlace=-12.05,-77.0445&detailedLegs=true&maxItineraries=4'], 'one request: fromPlace and toPlace as lat,lon to 4 decimals, with the legs\' shapes (to draw them), a few journeys; no time (the server plans from now)');
    {
      // the same journeys, drawable: legs, line colours, stops with platforms, shapes; live laid over the scheduled times
      const j = r.journeys[0].journey;
      eq([j.legs.map((l) => l.kind).join(','), j.changes, j.legs[1].route.short, j.legs[1].route.kind, j.legs[1].from.platform, j.legs[1].head, j.legs[3].route.kind], ['walk,ride,walk,ride,walk', 1, '11', 'tram', '3', 'Markkleeberg', 'bus'], 'a server journey in the device journey\'s shape');
      eq(r.journeys[1].journey.legs[1].route.kind, 'rail', 'a suburban train is a train');
      ok(r.live[0] && r.live[0].legs.length === 2 && r.live[0].alt === null, 'what the server knows live, per journey, laid over it');
      eq(decodePolyline('_p~iF~ps|U_ulLnnqC_mqNvxq`@', 5), [[-120.2, 38.5], [-120.95, 40.7], [-126.453, 43.252]], 'shapes: an encoded polyline at its precision');
      const coloured = motisJourney({ transfers: 0, legs: [{ mode: 'SUBWAY', from: { name: 'X', lat: 1, lon: 2, track: '2' }, to: { name: 'Y', lat: 1.01, lon: 2.01 }, startTime: iso(0), endTime: iso(5), routeShortName: '4', routeColor: 'A0522D', routeTextColor: 'FFFFFF', intermediateStops: [{ name: 'M', lat: 1.005, lon: 2.005, arrival: iso(2), departure: iso(3) }] }] });
      eq([coloured.legs[0].route.color, coloured.legs[0].route.text, coloured.legs[0].stops.map((x) => x.name).join('>')], ['#A0522D', '#FFFFFF', 'X>M>Y'], 'the line\'s own colours; the stops passed');
      ok(motisPlanUrl('https://t.example/plan', here, target, ROUTE, { at: Date.parse('2026-11-17T09:00:00Z'), arriveBy: true }).endsWith('&time=2026-11-17T09:00:00Z&arriveBy=true'), '"Arrive by": the time and arriveBy are sent');
    }
    eq(r.journeys.map(journeyLine), ['Leave in 6 min · Tram 11 → Bus 70 · 18 min · 1 change', 'Leave in 12 min · S1 · 25 min · no change'], 'journeys as lines; a walk-only "journey" is not transit');
    eq([r.journeys[0].live, r.journeys[1].live, r.journeys[0].from, r.journeys[0].track, r.journeys[0].boardS, r.walk.seconds], [true, false, 'Hauptbahnhof', '3', 540, 2400], 'realtime only where the answer says so; the first stop, its platform, when it leaves, and the walk for comparison');
    await t.client.transit(here, target);
    t.now += 61000; await t.client.transit(here, target);
    eq(t.calls.length, 2, 'departures are reused for a minute, then asked afresh on the next tap');
    const empty = make(() => answer(200, { ...plan, itineraries: [], direct: [] }), { transitUrl: 'https://t.example/plan' });
    eq((await empty.client.transit(here, target)).journeys, [], 'no journeys = "no transit data here", not an error');
    const unset = make(() => answer(200, plan));
    let e = null; try { await unset.client.transit(here, target); } catch (x) { e = x; }
    ok(e?.kind === 'off' && unset.calls.length === 0, 'with no transit server set nothing is sent');
    eq([legName({ mode: 'TRAM', routeShortName: '11' }), legName({ mode: 'REGIONAL_RAIL', routeShortName: 'RE 50' }), legName({ mode: 'BUS' }), legName({ mode: 'HIGHSPEED_RAIL', displayName: '596' }), legName({ mode: 'FERRY', routeShortName: '2' })], ['Tram 11', 'RE 50', 'Bus', 'Train 596', 'Ferry 2'], 'line names as a rider says them');
    eq([journeyLine({ leaveS: -20, line: 'Bus 1', seconds: 300, changes: 2 }), journeyLine({ leaveS: 7200, line: 'Bus 1', seconds: 300, changes: 0 })], ['Leave now · Bus 1 · 5 min · 2 changes', 'Leave in 2 h · Bus 1 · 5 min · no change'], 'leaving now, and in hours');
    let bad = null; try { parseMotisPlan({ error: 'bad request' }, now, 'h'); } catch (x) { bad = x; }
    ok(bad?.kind === 'bad' && motisPlanUrl('https://t.example/plan?key=1', here, target).startsWith('https://t.example/plan?key=1&fromPlace='), 'an answer without journeys is refused; an address with its own query keeps it');
  }
}
