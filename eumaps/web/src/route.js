// Getting there: minutes for every listed place, the way to one, and transit for one.
//
// THREE SOURCES, most private first:
//   1. the street network on this device (graph.js) — baked regions; nobody is asked;
//   2. an ESTIMATE — everywhere else: straight-line distance × a stated detour factor at
//      stated speeds, always shown as "about N min";
//   3. a routing or transit SERVER — only on an explicit tap, for that one question, after
//      the person was told what is sent to whom (one consent per server, remembered,
//      withdrawable in Settings). Never in the background, never for every row.
//
// Everything about the servers is the `ROUTE` object below (like `LIVE` in overpass.js):
// addresses are only defaults — Settings replaces them on a device without a rebuild.
// docs/ROUTING.md says what was checked against each service's documentation and what
// has never met the live service.
//
// No DOM in here.

import { SPEEDS, GraphEngine, bundleKeysFor, BUNDLE_ZOOM } from './graph.js';
import { evaluate } from './hours.js';
import { regionLookupUrl, codesFromReverse } from './region.js';
import { liveUrl, mergeLive } from './transit/live.js';

/**
 * WHO eumaps IS, to the transit server it asks for live delays. Transitous asks every client to
 * identify itself — app name, version and a CONTACT — and serves open-source, non-commercial
 * apps (transitous.org/api, as read 2026-11-17; docs/ROUTING.md §12). eumaps is both (Jim,
 * 2026-11-19: "we def open source non commercial and can give an email").
 *
 * The address Jim gave for this (2026-11-20). It is the PROJECT's contact, never the person's,
 * and it is the only place in the code it is written (the page's Settings shows it from here).
 */
export const TRANSITOUS_CONTACT = 'jimbonesmail@gmail.com';
/** The identification line built from it. A web page cannot set its own User-Agent, so the Android
 * app takes this line from the page (EumapsAndroid.transitClient) and sends it as the User-Agent of
 * requests to Transitous's host only; on the web build the page's address (Referer) identifies it. */
export const TRANSIT_CLIENT = `eumaps/0.1 (open source, non-commercial; contact: ${TRANSITOUS_CONTACT})`;

export const ROUTE = {
  speeds: SPEEDS,
  /** An estimate is the straight-line distance times this (streets are not straight). */
  detour: 1.3,
  /** The sweep stops here; a place further away keeps its estimate. */
  maxMinutes: 60,
  /** The street network is loaded when the origin is at most this far from the searched area (m). */
  reachM: { walk: 6000, bike: 15000 },
  /** At most this many z12 bundles are joined for one sweep (nearest the origin first). */
  maxBundles: 12,
  /** "Get real times": this many places from the head of the list, in ONE request. */
  tableMax: 25,
  /** An origin for a table is snapped to this grid (degrees; 0.0005° ≈ 55 m): less is sent, and the answer can be reused. */
  originGrid: 0.0005,
  /** Decimals of a coordinate sent to a server: 4 ≈ 11 m for times and transit; 5 ≈ 1 m for a drawn route. */
  decimals: { times: 4, transit: 4, route: 5 },
  timeoutMs: 15000,
  /** Requests to servers are at least this far apart (the routing server's policy: at most one a second). */
  minGapMs: 1500,
  /** A server that fails is left alone for [first, longest] seconds, doubling in between. */
  backoffS: [120, 1800],
  /** How long an answer is reused: streets do not change by the hour; departures do. */
  cacheTtlMs: { times: 7 * 86400000, route: 7 * 86400000, transit: 60000, names: 30 * 86400000 },
  /** A place-name search: how many answers to ask for. */
  namesLimit: 8,
  cacheMax: 60,
  /** Transit: how many journeys to ask for and show. */
  transitShow: 4,
  services: {
    walk: {
      id: 'walk', kind: 'osrm', pref: 'routeWalkUrl', label: 'Walking routes',
      url: 'https://routing.openstreetmap.de/routed-foot',
      operator: 'FOSSGIS e.V.', about: 'https://routing.openstreetmap.de/about.html',
      credit: 'Route by OSRM on routing.openstreetmap.de (FOSSGIS) · © OpenStreetMap contributors',
    },
    bike: {
      id: 'bike', kind: 'osrm', pref: 'routeBikeUrl', label: 'Cycling routes',
      url: 'https://routing.openstreetmap.de/routed-bike',
      operator: 'FOSSGIS e.V.', about: 'https://routing.openstreetmap.de/about.html',
      credit: 'Route by OSRM on routing.openstreetmap.de (FOSSGIS) · © OpenStreetMap contributors',
    },
    // No default for asking from a tap (2a): the address is empty and Settings offers "Use
    // Transitous". The live-delays switch (liveServer) uses Transitous when it is on and no other
    // address is set. Transitous serves open-source, non-commercial apps that identify themselves
    // with a contact — eumaps is one (TRANSIT_CLIENT above; docs/TRANSIT_PLAN.md › Transitous).
    transit: {
      id: 'transit', kind: 'motis', pref: 'transitUrl', label: 'Transit journeys',
      url: '', suggest: 'https://api.transitous.org/api/v6/plan',
      operator: 'the transit server', about: 'https://transitous.org/api/',
      credit: 'Timetables through this server — for Transitous: transitous.org/sources · © OpenStreetMap contributors',
    },
    // Finding a town, a street or a place by NAME where no gazetteer is baked (names.js).
    // NO DEFAULT (Jim, 2026-11-17) — opt-in, like transit: with no address set nothing is
    // offered and nothing is asked; far-away names come from the baked gazetteer only. The
    // suggestion is the OpenStreetMap Foundation's Nominatim. Its usage policy (read 2026-11-17)
    // allows requests a person triggers for a moderate number of users, at most one a second
    // (minGapMs is 1.5 s), answers kept (cacheTtlMs.names), NO auto-complete — all kept here: it
    // is asked on its own tap only, never while typing. But it also wants an app able to stop
    // using it at the operator's request, and does not want its public API built into apps as a
    // general geocoder: conditions Jim has not accepted for wider distribution. So it is a
    // person's own choice for their device (Settings › Getting there: "Use OpenStreetMap's name
    // search"), not something the app does by itself; the ask before the first request stays.
    // The SAME choice and the same ask cover the one other thing asked of it: which country and
    // region a searched area is in, where the device cannot tell (region.js) — never by default.
    names: {
      id: 'names', kind: 'nominatim', pref: 'nameSearchUrl', label: 'Place-name search',
      url: '', suggest: 'https://nominatim.openstreetmap.org/search',
      operator: 'OpenStreetMap Foundation', about: 'https://operations.osmfoundation.org/policies/nominatim/',
      credit: 'Place names by Nominatim · © OpenStreetMap contributors',
    },
  },
};

export const MODES = { walk: 'On foot', bike: 'By bike' };

// ── estimates and words ───────────────────────────────────────────────────
/** Minutes for a straight-line distance: × detour, at the mode's plain speed. Always an estimate. */
export function estimate(distanceM, mode = 'walk', cfg = ROUTE) {
  if (distanceM == null || !isFinite(distanceM)) return null;
  const kmh = mode === 'bike' ? cfg.speeds.bikeKmh : cfg.speeds.walkKmh;
  const m = distanceM * cfg.detour;
  return { min: Math.max(1, Math.round((m / 1000 / kmh) * 60)), m, src: 'estimate' };
}

/** Seconds → whole minutes, never 0. */
export function toMinutes(seconds) { return Math.max(1, Math.round(seconds / 60)); }

/** "9 min" when measured, "about 9 min" when estimated; hours past 90 minutes. */
export function fmtTravel(t) {
  if (!t || t.min == null) return '';
  const n = t.min < 90 ? `${t.min} min` : `${Math.round(t.min / 6) / 10} h`;
  return t.src === 'estimate' ? `about ${n}` : n;
}

/** Will it be open when I get there? `rules` = parsed opening hours; returns evaluate()'s shape at arrival. */
export function atArrival(rules, now, minutes) {
  return evaluate(rules, new Date(now.getTime() + (minutes || 0) * 60000));
}

/**
 * The documented Google Maps directions link (developers.google.com/maps/documentation/urls):
 * /maps/dir/?api=1&destination=…&travelmode=walking|bicycling|transit. No origin: Maps starts
 * from where the phone is. With Google's own id for the place, the destination is that place.
 */
export function directionsUrl(place, mode) {
  const travel = { walk: 'walking', bike: 'bicycling', transit: 'transit', drive: 'driving' }[mode] || 'walking';
  const at = `${place.lat.toFixed(6)},${place.lon.toFixed(6)}`;
  const id = place.google?.id ? `&destination_place_id=${encodeURIComponent(place.google.id)}` : '';
  return `https://www.google.com/maps/dir/?api=1&destination=${id ? encodeURIComponent(place.name || at) : at}${id}&travelmode=${travel}`;
}

/** What the legend says about the minutes — from the same numbers the minutes are made with. */
export function minutesLegend({ mode = 'walk', measured = 0, estimated = 0, server = 0, originName = 'the middle of the searched area', cfg = ROUTE }) {
  const s = cfg.speeds;
  const pace = mode === 'bike'
    ? `${s.bikeKmh} km/h, ${s.bikeUnpavedKmh} on tracks and loose ground, pushed at walking pace where cycling is not allowed`
    : `${s.walkKmh} km/h, stairs at half that`;
  const est = `“about N min” is an estimate: the straight-line distance × ${cfg.detour} at ${mode === 'bike' ? s.bikeKmh : s.walkKmh} km/h`;
  if (mode === 'transit') {
    return `Minutes by public transport, leaving now from ${originName}: worked out on this device from the scheduled times of the baked timetable (no live delays), walking to and from the stops at ${s.walkKmh} km/h on the straight line × ${cfg.detour} — or on foot all the way when that is quicker.${estimated ? ` Places beyond the timetable’s reach: ${est}.` : ''}`;
  }
  const parts = [];
  if (measured) parts.push(`Minutes without “about” are measured on this device along OpenStreetMap’s streets and paths from ${originName} (${pace}; no hills, no waiting at crossings).`);
  if (server) parts.push(`${server} at the head of the list ${server === 1 ? 'was' : 'were'} measured by the routing server you asked.`);
  if (estimated || !measured) parts.push(measured || server ? `${est} — for places the measured network does not reach.` : `${est}, from ${originName}. There is no street network on this device for this area.`);
  return parts.join(' ');
}

// ── which bundles a sweep needs ───────────────────────────────────────────
/**
 * The z12 graph bundles for a sweep from `origin` over the searched `area`, nearest the
 * origin first — or null when the origin's own ground has no graph (then: estimates).
 * `has` = (key) → is that bundle in the baked graph?
 */
export function bundlesFor(origin, area, has, cfg = ROUTE, mode = 'walk') {
  const tileOf = (lon, lat) => bundleKeysFor({ west: lon, east: lon, south: lat, north: lat })[0];
  if (!has(tileOf(origin.lon, origin.lat))) return null;
  const mLat = 111320, mLon = 111320 * Math.max(0.2, Math.cos((origin.lat * Math.PI) / 180));
  const pad = 400; // ways just outside the area still carry the way in
  const box = area
    ? { south: Math.min(area.south, origin.lat) - pad / mLat, north: Math.max(area.north, origin.lat) + pad / mLat, west: Math.min(area.west, origin.lon) - pad / mLon, east: Math.max(area.east, origin.lon) + pad / mLon }
    : { south: origin.lat - 2500 / mLat, north: origin.lat + 2500 / mLat, west: origin.lon - 2500 / mLon, east: origin.lon + 2500 / mLon };
  // An origin far from what is listed (looking at another city): no sweep, the estimate says it.
  const reach = cfg.reachM[mode] || cfg.reachM.walk;
  if ((box.north - box.south) * mLat > 2 * reach + 12000 || (box.east - box.west) * mLon > 2 * reach + 12000) return null;
  const n = 2 ** BUNDLE_ZOOM;
  const ox = ((origin.lon + 180) / 360) * n, r = (origin.lat * Math.PI) / 180;
  const oy = ((1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2) * n;
  return bundleKeysFor(box).filter(has)
    .map((k) => { const [x, y] = k.split('/').map(Number); return [k, (x + 0.5 - ox) ** 2 + (y + 0.5 - oy) ** 2]; })
    .sort((a, b) => a[1] - b[1]).slice(0, cfg.maxBundles).map(([k]) => k);
}

// ── the engine, in a worker when the browser has one ──────────────────────
/**
 * Runs GraphEngine off the page's thread (routeworker.js) so a sweep never stalls a scroll;
 * falls back to running it in the page when a worker cannot start (some embedded browsers,
 * file: pages, tests that ask for it).
 */
export class Sweeper {
  constructor({ workerUrl = new URL('./routeworker.js', import.meta.url), useWorker = true, fetchImpl } = {}) {
    this.pending = new Map();
    this.seq = 0;
    this.patienceMs = 20000;
    this.local = null;
    this.fetchImpl = fetchImpl;
    this.worker = null;
    if (useWorker && typeof Worker !== 'undefined' && !fetchImpl) {
      try {
        this.worker = new Worker(workerUrl, { type: 'module' });
        this.worker.onmessage = (ev) => { const p = this.pending.get(ev.data.id); if (!p) return; this.pending.delete(ev.data.id); if (ev.data.error) p.reject(new Error(ev.data.error)); else p.resolve(ev.data.result); };
        this.worker.onerror = () => this.fallBack(); // the script did not load: do it here instead
      } catch { this.worker = null; }
    }
  }

  fallBack() {
    const waiting = [...this.pending.values()];
    this.pending.clear();
    try { this.worker?.terminate(); } catch { /* already gone */ }
    this.worker = null;
    for (const p of waiting) this.run(p.type, p.q).then(p.resolve, p.reject);
  }

  run(type, q) {
    if (this.worker) {
      return new Promise((resolve, reject) => {
        const id = ++this.seq;
        this.pending.set(id, { resolve, reject, type, q });
        this.worker.postMessage({ id, type, q });
        // A worker that neither answers nor fails (a browser that would not start it): do the work here.
        setTimeout(() => { if (this.pending.has(id)) this.fallBack(); }, this.patienceMs);
      });
    }
    if (!this.local) this.local = new GraphEngine(this.fetchImpl ? { fetchImpl: this.fetchImpl } : {});
    return this.local[type](q);
  }

  times(q) { return this.run('times', q); }
  route(q) { return this.run('route', q); }
}

/** The baked graph's index: which bundles exist. `covers(key)` is false until it has loaded (or when there is none). */
export class GraphIndex {
  constructor({ baseUrl, fetchImpl = globalThis.fetch }) {
    this.baseUrl = `${baseUrl.replace(/\/?$/, '/')}graph/`;
    this.fetch = (...a) => fetchImpl.call(globalThis, ...a);
    this.index = null;
    this.promise = null;
  }
  load() {
    if (!this.promise) {
      this.promise = this.fetch(`${this.baseUrl}index.json`, { cache: 'no-cache' })
        .then((r) => (r.ok ? r.json() : null))
        .then((j) => { this.index = j && j.format === 1 && Array.isArray(j.tiles) ? { ...j, set: new Set(j.tiles) } : null; return this.index; })
        .catch(() => { this.index = null; return null; });
    }
    return this.promise;
  }
  covers(key) { return !!this.index?.set.has(key); }
}

// ── servers ───────────────────────────────────────────────────────────────
export class RouteError extends Error {
  /** kind: 'off' | 'offline' | 'wait' | 'limit' | 'busy' | 'timeout' | 'unreachable' | 'bad' */
  constructor(kind, host, detail = '', retryS = 0) { super(`${host}: ${kind}${detail ? ` (${detail})` : ''}`); this.name = 'RouteError'; this.kind = kind; this.host = host; this.detail = detail; this.retryS = retryS; }
}

export function hostOf(url) { try { return new URL(url).host; } catch { return String(url); } }

/** The address a service is asked at on this device: the one in Settings, else the built-in one. '' = none (transit and place names have no built-in one). */
export function serviceUrl(prefs, id, cfg = ROUTE) {
  const s = cfg.services[id];
  const mine = String(prefs?.[s.pref] || '').trim().replace(/\/+$/, '');
  const url = mine || s.url;
  return /^https:\/\//i.test(url) || /^http:\/\/(localhost|127\.0\.0\.1)(:|\/|$)/i.test(url) ? url : '';
}

/** May this service be asked at all (its switch is on and it has an address)? Consent is separate. */
export function serviceOn(prefs, id, cfg = ROUTE) {
  if (id === 'names' ? prefs?.nameAsk === false : id === 'transit' ? prefs?.transitAsk === false : prefs?.routeAsk === false) return false;
  return !!serviceUrl(prefs, id, cfg);
}

/**
 * Where live delays are asked (Settings › Transit): the transit server's address, else the
 * suggested one (Transitous) — but only while the person's "Live delays" switch is on
 * (prefs.transitLive, off by default). '' = not asked.
 */
export function liveServer(prefs, cfg = ROUTE) {
  if (!prefs?.transitLive) return '';
  const mine = String(prefs.transitUrl || '').trim().replace(/\/+$/, '');
  const url = mine || cfg.services.transit.suggest;
  return /^https:\/\//i.test(url) || /^http:\/\/(localhost|127\.0\.0\.1)(:|\/|$)/i.test(url) ? url : '';
}

export function hasConsent(prefs, host) { return !!prefs?.routeConsent?.[host]; }

/**
 * What a person is told BEFORE the first request to a server — exactly what leaves, to whom.
 * what: 'times' | 'route' | 'transit'; n = how many places (times).
 */
export function consentText(what, host, { n = ROUTE.tableMax, cfg = ROUTE, operator = '', q = '', about = '' } = {}) {
  const grid = Math.round(cfg.originGrid * 111320);
  // A place-name search sends words, not a position — its own account of what, when and what not.
  if (what === 'names') {
    return {
      title: `Ask ${host}?`,
      lines: [
        `What is sent: the words you typed${q ? ` (“${q}”)` : ''} and the language your phone is set to.`,
        `To: ${host}${operator ? ` — ${operator}` : ''}. Like any server it also sees your network address, and that the request comes from eumaps.${about ? ` Its rules for apps: ${about}` : ''}`,
        'When: once, now. After this, only each time you tap “Search place names” again — never while you type. Answers are kept on this device and reused.',
        'Also, from now on: when you search an area whose country or region this device cannot tell by itself, the middle of that area (rounded to about 1 km) is sent there once, to learn which country and region it is. Kept a year, so each area is asked once.',
        'Not sent: where you are, who you are.',
        'You can withdraw this in Settings › Getting there.',
      ],
      confirm: `Ask ${host}`,
    };
  }
  const sent = {
    times: `Your starting point (to within about ${grid} m) and the positions of the ${n} places at the head of the list (to about 11 m).`,
    route: 'Your starting point and this place’s position (to about 1 m, so the line ends at the door).',
    transit: 'Your starting point and this place’s position (to about 11 m). The server answers for the time the request arrives.',
  }[what];
  return {
    title: `Ask ${host}?`,
    lines: [
      `What is sent: ${sent}`,
      `To: ${host}${operator ? ` — ${operator}` : ''}. Like any server it also sees your network address, and that the request comes from eumaps.`,
      'When: once, now. After this, only each time you tap this again — never in the background, never for the whole list by itself. Answers are kept on this device and reused.',
      'Not sent: your search words, who you are, where you have been.',
      'You can withdraw this in Settings › Getting there.',
    ],
    confirm: `Ask ${host}`,
  };
}

/** A failure, said plainly. */
export function routeMessage(e) {
  if (!(e instanceof RouteError)) return `Could not get it: ${e?.message || e}`;
  const wait = e.retryS ? ` — left alone for ${e.retryS >= 90 ? `${Math.round(e.retryS / 60)} min` : `${Math.round(e.retryS)} s`}` : '';
  return {
    off: 'No server is set for this (Settings › Getting there).',
    offline: 'No network — this needs a connection.',
    wait: `${e.host} is resting after a refusal${wait}.`,
    limit: `${e.host}: too many requests${wait}.`,
    busy: `${e.host} is busy (${e.detail})${wait}.`,
    timeout: `${e.host} did not answer in time${wait}.`,
    unreachable: `${e.host} could not be reached (refused, blocked, or no connection)${wait}.`,
    bad: `${e.host} answered with something else than expected${e.detail ? ` (${e.detail})` : ''}.`,
  }[e.kind] || e.message;
}

const fix = (v, d) => (+v).toFixed(d).replace(/\.?0+$/, '') || '0';

/** The place-name search request (Nominatim's documented free-form search): the words, a language, a small limit — and `namedetails`, so the answer carries each place's LOCAL name beside the one in the reader's language. Nothing about where the phone or the map is. */
export function nameSearchUrl(base, q, lang = 'en', cfg = ROUTE) {
  return `${base}${base.includes('?') ? '&' : '?'}q=${encodeURIComponent(String(q).trim().slice(0, 120))}&format=jsonv2&namedetails=1&limit=${cfg.namesLimit}&accept-language=${encodeURIComponent(lang)}`;
}

/** Its answer (jsonv2: lat, lon, name, display_name, category, type, place_rank, boundingbox) → hits in the gazetteer's shape. */
export function parseNameSearch(json, host = '', lang = '') {
  if (!Array.isArray(json)) throw new RouteError('bad', host, 'not a list of places');
  const out = [];
  for (const r of json) {
    const lat = +r.lat, lon = +r.lon;
    if (!Number.isFinite(lat) || !Number.isFinite(lon)) continue;
    const label = String(r.display_name || r.name || '');
    const what = String(r.type && r.type !== 'yes' ? r.type : r.category || r.addresstype || 'place').replace(/_/g, ' ');
    const rank = +r.place_rank || 30;
    // Nominatim's rank: ≤ 16 a town or larger, ≤ 22 a suburb or village, 26 a street, 30 a single place.
    const zoom = rank <= 12 ? 10.5 : rank <= 16 ? 12.5 : rank <= 22 ? 14.5 : rank <= 27 ? 16.5 : 17;
    // The name as it stands there (namedetails.name) leads; the service's `name` is in the reader's language.
    const mine = r.name || label.split(',')[0], nd = r.namedetails && typeof r.namedetails === 'object' ? r.namedetails : {};
    const local = nd.name || mine;
    const names = {};
    for (const [k, v] of Object.entries(nd)) { if (!v || v === local) continue; if (k.startsWith('name:')) names[k.slice(5)] = v; else if (k === 'int_name') names.int = v; }
    if (mine !== local && lang && !names[lang]) names[lang] = mine;
    out.push({ name: local, names, where: label, what: `${what[0].toUpperCase()}${what.slice(1)}`, lat, lon, zoom, source: host });
  }
  return out;
}

/** An origin on the table grid (see ROUTE.originGrid). */
export function gridOrigin(o, cfg = ROUTE) {
  const g = cfg.originGrid;
  return { lat: +(Math.round(o.lat / g) * g).toFixed(5), lon: +(Math.round(o.lon / g) * g).toFixed(5) };
}

// OSRM — request and answer as documented in osrm-backend docs/http.md:
//   GET {base}/table/v1/{profile}/{lon},{lat};…?sources=0&annotations=duration,distance
//   GET {base}/route/v1/{profile}/{lon},{lat};{lon},{lat}?overview=full&geometries=geojson&steps=true
// The FOSSGIS servers take one profile per address (routed-foot, routed-bike); the profile
// segment is fixed text there ("driving", as openstreetmap.org sends it).
export function osrmTableUrl(base, origin, places, cfg = ROUTE) {
  const d = cfg.decimals.times;
  const coords = [origin, ...places].map((p) => `${fix(p.lon, d)},${fix(p.lat, d)}`).join(';');
  return `${base}/table/v1/driving/${coords}?sources=0&annotations=duration,distance`;
}

export function osrmRouteUrl(base, origin, target, cfg = ROUTE) {
  const d = cfg.decimals.route;
  return `${base}/route/v1/driving/${fix(origin.lon, d)},${fix(origin.lat, d)};${fix(target.lon, d)},${fix(target.lat, d)}?overview=full&geometries=geojson&steps=true&alternatives=false`;
}

/** A table answer → [{ s, m } | null] for the n places asked (null = no way found). Throws RouteError('bad'). */
export function parseOsrmTable(json, n, host = '') {
  if (!json || json.code !== 'Ok' || !Array.isArray(json.durations?.[0])) throw new RouteError('bad', host, json?.code || 'no table');
  const dur = json.durations[0], dist = json.distances?.[0] || [];
  const out = [];
  for (let i = 1; i <= n; i++) out.push(dur[i] == null ? null : { s: dur[i], m: dist[i] ?? null });
  return out;
}

const OSRM_TURN = { uturn: 'back', 'sharp right': 'sharp right', right: 'right', 'slight right': 'slight right', straight: 'straight', 'slight left': 'slight left', left: 'left', 'sharp left': 'sharp left' };

/** A route answer → { seconds, metres, coords, steps } in graph.js's shape, or null for "no route". */
export function parseOsrmRoute(json, host = '') {
  if (json?.code === 'NoRoute' || json?.code === 'NoSegment') return null;
  const r = json?.routes?.[0];
  if (!json || json.code !== 'Ok' || !r || !Array.isArray(r.geometry?.coordinates)) throw new RouteError('bad', host, json?.code || 'no route');
  const steps = [];
  for (const leg of r.legs || []) {
    for (const st of leg.steps || []) {
      const type = st.maneuver?.type;
      if (type === 'arrive' || !(st.distance > 0)) continue;
      const turn = type === 'depart' ? 'start' : OSRM_TURN[st.maneuver?.modifier] || 'straight';
      const name = st.name || '';
      const kind = name ? 'street' : 'path';
      const prev = steps[steps.length - 1];
      if (prev && prev.name === name && prev.kind === kind && (turn === 'straight' || type === 'new name' || type === 'continue')) prev.m += st.distance;
      else steps.push({ turn, name, kind, m: st.distance });
    }
  }
  for (const s of steps) s.m = Math.round(s.m);
  return { seconds: r.duration, metres: r.distance, coords: r.geometry.coordinates, steps };
}

// MOTIS (the engine behind Transitous) — the plan endpoint as its OpenAPI file documents it
// (motis v2.11.4, GET …/api/v6/plan): fromPlace / toPlace are "lat,lon"; with no `time` the
// server plans from now. detailedLegs=true: each leg's shape, so the journey can be drawn on the
// map like one worked out on the device (Jim, 2026-11-20: "transit isn't shown on the map").
// `when` (optional): { at: ms, arriveBy } — "Leave at" / "Arrive by", as on the device.
export function motisPlanUrl(endpoint, origin, target, cfg = ROUTE, when = null) {
  const d = cfg.decimals.transit;
  const p = new URLSearchParams({ fromPlace: `${fix(origin.lat, d)},${fix(origin.lon, d)}`, toPlace: `${fix(target.lat, d)},${fix(target.lon, d)}`, detailedLegs: 'true', maxItineraries: String(cfg.transitShow) });
  if (when?.at) { p.set('time', new Date(when.at).toISOString().replace(/\.\d{3}Z$/, 'Z')); p.set('arriveBy', when.arriveBy ? 'true' : 'false'); }
  return `${endpoint}${endpoint.includes('?') ? '&' : '?'}${p.toString().replace(/%2C/g, ',').replace(/%3A/g, ':')}`;
}

/** An encoded polyline (Google's scheme; MOTIS gives its `precision`) → [[lon, lat], …]. */
export function decodePolyline(str, precision = 6) {
  const out = [], f = 10 ** precision;
  let i = 0, lat = 0, lon = 0;
  while (i < (str || '').length) {
    for (const which of [0, 1]) {
      let shift = 0, result = 0, b;
      do { b = str.charCodeAt(i++) - 63; result |= (b & 0x1f) << shift; shift += 5; } while (b >= 0x20 && i < str.length);
      const v = result & 1 ? ~(result >> 1) : result >> 1;
      if (which === 0) lat += v; else lon += v;
    }
    out.push([lon / f, lat / f]);
  }
  return out;
}

const RIDE_KIND = { TRAM: 'tram', SUBWAY: 'metro', METRO: 'metro', BUS: 'bus', COACH: 'coach', FERRY: 'ferry', FUNICULAR: 'funicular', AERIAL_LIFT: 'cable', AREAL_LIFT: 'cable', CABLE_CAR: 'cable' };
const hex = (c) => (c && /^#?[0-9a-f]{6}$/i.test(String(c)) ? `#${String(c).replace('#', '')}` : null);
const t0 = (...xs) => { for (const x of xs) { const t = Date.parse(x); if (isFinite(t)) return t; } return null; };

/**
 * One MOTIS itinerary as the journey the device's own planner gives (transit/raptor.js): legs of
 * kind 'walk' / 'ride', each ride with its line (name, colour, kind), its stops with their
 * SCHEDULED times and platforms, and its shape — so the same card and the same map layers show
 * it. What the server knows live is laid over it by transit/live.js mergeLive, as for the device's.
 */
export function motisJourney(it) {
  const legs = [];
  const all = it.legs || [];
  all.forEach((l, i) => {
    const dep = t0(l.scheduledStartTime, l.startTime), arr = t0(l.scheduledEndTime, l.endTime);
    if (dep == null || arr == null) return;
    const shape = l.legGeometry?.points ? decodePolyline(l.legGeometry.points, l.legGeometry.precision ?? 6) : null;
    const place = (x, fallback) => ({ name: x?.name || '', lat: +x?.lat, lon: +x?.lon, platform: x?.scheduledTrack || x?.track || '', arr: t0(x?.scheduledArrival, x?.arrival) ?? fallback, dep: t0(x?.scheduledDeparture, x?.departure) ?? fallback });
    if (STREET_MODES.has(l.mode)) {
      legs.push({ kind: 'walk', from: place(l.from, dep), to: place(l.to, arr), dep, arr, seconds: Math.round((arr - dep) / 1000), m: l.distance ? Math.round(l.distance) : 0, edge: i === all.length - 1 ? 'end' : i === 0 ? 'start' : '', shape: shape?.length > 1 ? shape : null });
      return;
    }
    const from = place(l.from, dep), to = place(l.to, arr);
    const mid = (l.intermediateStops || []).map((x) => place(x, null)).filter((x) => isFinite(x.lat) && isFinite(x.lon));
    for (const x of mid) { x.arr ??= x.dep; x.dep ??= x.arr; }
    const short = String(l.routeShortName || l.displayName || '').trim();
    legs.push({
      kind: 'ride', from, to, dep, arr, stops: [from, ...mid, to], head: l.headsign || '',
      route: { short, long: l.routeLongName || '', kind: RIDE_KIND[l.mode] || (/RAIL|SUBURBAN|TRAIN/.test(l.mode || '') ? 'rail' : 'bus'), color: hex(l.routeColor), text: hex(l.routeTextColor), agency: l.agencyName || '' },
      shape: shape?.length > 1 ? shape : null,
    });
  });
  const rides = legs.filter((l) => l.kind === 'ride');
  if (!rides.length) return null;
  return { dep: legs[0].dep, arr: legs[legs.length - 1].arr, changes: it.transfers ?? Math.max(0, rides.length - 1), rides: rides.length, legs, sig: it.id || '' };
}

const STREET_MODES = new Set(['WALK', 'BIKE', 'CAR', 'RENTAL', 'CAR_PARKING', 'CAR_DROPOFF', 'ODM', 'FLEX', 'RIDE_SHARING']);
const MODE_WORD = { TRAM: 'Tram', BUS: 'Bus', COACH: 'Coach', SUBWAY: 'Metro', METRO: 'Metro', FERRY: 'Ferry', AIRPLANE: 'Flight', FUNICULAR: 'Funicular', AERIAL_LIFT: 'Cable car', AREAL_LIFT: 'Cable car', CABLE_CAR: 'Cable car' };

/** A transit leg's name as a rider says it: "Tram 11", "S1", "RE 50". */
export function legName(leg) {
  const n = String(leg.displayName || leg.routeShortName || '').trim();
  const word = MODE_WORD[leg.mode] || 'Train';
  if (!n) return word;
  return /^\d/.test(n) ? `${word} ${n}` : n; // a name that starts with a letter already says what it is
}

/**
 * A plan answer → { journeys: [{ leaveS, seconds, changes, live, cancelled, line, from, track, start, end }], walk: { seconds } | null }.
 * leaveS = seconds from `now` until the journey starts (the walk to the stop included).
 * An answer with no journeys is `journeys: []` — "no transit data here", not an error.
 */
export function parseMotisPlan(json, now = Date.now(), host = '') {
  if (!json || !Array.isArray(json.itineraries)) throw new RouteError('bad', host, json?.error || json?.message || 'no journeys field');
  const journeys = [];
  for (const it of json.itineraries) {
    const ride = (it.legs || []).filter((l) => !STREET_MODES.has(l.mode));
    if (!ride.length) continue;
    const start = Date.parse(it.startTime), end = Date.parse(it.endTime);
    if (!isFinite(start) || !isFinite(end)) continue;
    journeys.push({
      leaveS: Math.round((start - now) / 1000),
      seconds: it.duration ?? Math.round((end - start) / 1000),
      changes: it.transfers ?? Math.max(0, ride.length - 1),
      live: ride.some((l) => l.realTime === true),
      cancelled: ride.some((l) => l.cancelled === true),
      line: ride.map(legName).join(' → '),
      from: ride[0].from?.name || '',
      track: ride[0].from?.track || ride[0].from?.scheduledTrack || '',
      boardS: Math.round((Date.parse(ride[0].startTime) - now) / 1000),
      start, end,
      journey: motisJourney(it), // the same journey, drawable (legs, stops, line colours, shapes)
    });
  }
  journeys.sort((a, b) => a.end - b.end || a.start - b.start);
  const direct = (json.direct || []).find((d) => (d.legs || []).every((l) => l.mode === 'WALK'));
  return { journeys, walk: direct ? { seconds: direct.duration } : null };
}

/** One journey as a line: "Leave in 6 min · Tram 11 → Bus 70 · 18 min · 1 change". */
export function journeyLine(j) {
  const mins = Math.round(j.leaveS / 60);
  const leave = mins <= 0 ? 'Leave now' : mins < 90 ? `Leave in ${mins} min` : `Leave in ${Math.round(mins / 6) / 10} h`;
  return `${leave} · ${j.line} · ${toMinutes(j.seconds)} min · ${j.changes === 0 ? 'no change' : `${j.changes} change${j.changes === 1 ? '' : 's'}`}`;
}

/**
 * The servers, asked politely: one request in flight, a gap between requests, a failing
 * server left alone for a doubling while, every answer kept and reused. Nothing here asks
 * by itself — main.js calls it from a tap, after consent.
 *   prefs: () → the app's preferences (addresses, switches)
 *   store: { get(key), set(key, value) } for the cache (the app's kv store); optional
 */
export class RouteServices {
  constructor({ prefs, fetchImpl = globalThis.fetch, now = () => Date.now(), online = () => (typeof navigator === 'undefined' ? true : navigator.onLine !== false), store = null, cfg = ROUTE, sleep = (ms) => new Promise((r) => setTimeout(r, ms)) }) {
    this.prefs = prefs; this.fetch = (...a) => fetchImpl.call(globalThis, ...a); this.now = now; this.online = online; this.store = store; this.cfg = cfg; this.sleep = sleep;
    this.cache = new Map();     // key → { at, v }
    this.rest = new Map();      // host → { until, n }
    this.lastAt = 0;
    this.chain = Promise.resolve();
    this.requests = 0;          // how many requests actually left (tests and Settings read it)
    this.ready = store ? Promise.resolve(store.get('routeCache')).then((saved) => { for (const [k, e] of saved || []) if (!this.cache.has(k)) this.cache.set(k, e); }).catch(() => {}) : Promise.resolve();
  }

  remember(key, v) {
    this.cache.delete(key);
    this.cache.set(key, { at: this.now(), v });
    while (this.cache.size > this.cfg.cacheMax) this.cache.delete(this.cache.keys().next().value);
    this.store?.set('routeCache', [...this.cache]);
  }

  recall(key, ttl) {
    const e = this.cache.get(key);
    return e && this.now() - e.at < ttl ? e.v : undefined;
  }

  /** Seconds a host is still left alone for (0 = may be asked). */
  resting(host) { const r = this.rest.get(host); return r && r.until > this.now() ? Math.ceil((r.until - this.now()) / 1000) : 0; }

  /** One GET, in turn, with the gap; failures classified and the host set aside. */
  getJson(url) {
    const host = hostOf(url);
    const run = async () => {
      if (!this.online()) throw new RouteError('offline', host);
      const rest = this.resting(host);
      if (rest) throw new RouteError('wait', host, '', rest);
      const gap = this.lastAt + this.cfg.minGapMs - this.now();
      if (gap > 0) await this.sleep(gap);
      this.lastAt = this.now();
      this.requests++;
      const ctrl = typeof AbortController !== 'undefined' ? new AbortController() : null;
      const timer = ctrl ? setTimeout(() => ctrl.abort(), this.cfg.timeoutMs) : null;
      const fail = (kind, detail) => {
        const n = (this.rest.get(host)?.n || 0) + 1;
        const s = Math.min(this.cfg.backoffS[1], this.cfg.backoffS[0] * 2 ** (n - 1));
        this.rest.set(host, { until: this.now() + s * 1000, n });
        return new RouteError(kind, host, detail, s);
      };
      let res;
      try { res = await this.fetch(url, { signal: ctrl?.signal, headers: { Accept: 'application/json' } }); }
      catch (e) { throw fail(e?.name === 'AbortError' ? 'timeout' : 'unreachable'); }
      finally { if (timer) clearTimeout(timer); }
      if (res.status === 429) throw fail('limit', '429');
      if (res.status >= 500) throw fail('busy', String(res.status));
      let json = null;
      try { json = await res.json(); } catch { /* not JSON */ }
      // OSRM answers its own errors (NoRoute, InvalidQuery…) with 400 and a JSON body: the parser reads it.
      if (!json || (res.status >= 400 && !json.code && !Array.isArray(json.itineraries))) throw fail('bad', String(res.status));
      this.rest.delete(host);
      return json;
    };
    const p = this.chain.then(run, run);
    this.chain = p.catch(() => {});
    return p;
  }

  /**
   * Real minutes for places, in ONE request. places: [{ key, lat, lon }] (cut to tableMax).
   * → { origin (as sent), times: Map(key → { s, m }), asked, host, credit }. Places already
   * answered for this origin cell are not asked again; with none left, nothing is sent.
   */
  async times(mode, origin, places) {
    await this.ready;
    const svc = this.cfg.services[mode], url = serviceUrl(this.prefs(), mode, this.cfg);
    if (!serviceOn(this.prefs(), mode, this.cfg)) throw new RouteError('off', '');
    const host = hostOf(url), o = gridOrigin(origin, this.cfg);
    const key = `times|${url}|${o.lat},${o.lon}`;
    const known = new Map(this.recall(key, this.cfg.cacheTtlMs.times) || []);
    const want = places.slice(0, this.cfg.tableMax).filter((p) => !known.has(p.key));
    if (want.length) {
      const rows = parseOsrmTable(await this.getJson(osrmTableUrl(url, o, want, this.cfg)), want.length, host);
      want.forEach((p, i) => known.set(p.key, rows[i]));
      this.remember(key, [...known]);
    }
    const times = new Map();
    for (const [k, v] of known) if (v) times.set(k, v);
    return { origin: o, times, asked: want.length, host, credit: svc.credit };
  }

  /** What is already known for an origin cell, without asking: Map(key → { s, m }). */
  async knownTimes(mode, origin) {
    await this.ready;
    const url = serviceUrl(this.prefs(), mode, this.cfg);
    if (!url) return new Map();
    const o = gridOrigin(origin, this.cfg);
    const out = new Map();
    for (const [k, v] of this.recall(`times|${url}|${o.lat},${o.lon}`, this.cfg.cacheTtlMs.times) || []) if (v) out.set(k, v);
    return out;
  }

  /** The way to one place, in one request → { seconds, metres, coords, steps, host, credit } | null (no way). */
  async route(mode, origin, target) {
    await this.ready;
    const svc = this.cfg.services[mode], url = serviceUrl(this.prefs(), mode, this.cfg);
    if (!serviceOn(this.prefs(), mode, this.cfg)) throw new RouteError('off', '');
    const host = hostOf(url), full = osrmRouteUrl(url, origin, target, this.cfg);
    let r = this.recall(`route|${full}`, this.cfg.cacheTtlMs.route);
    if (r === undefined) { r = parseOsrmRoute(await this.getJson(full), host); this.remember(`route|${full}`, r); }
    return r ? { ...r, host, credit: svc.credit, src: 'server' } : null;
  }

  /**
   * Places by name, in one request → { hits, host, credit, asked }. The same words asked again
   * within cacheTtlMs.names are answered from the device (the service's policy asks for that).
   */
  async names(query, lang = 'en') {
    await this.ready;
    const svc = this.cfg.services.names, url = serviceUrl(this.prefs(), 'names', this.cfg);
    if (!serviceOn(this.prefs(), 'names', this.cfg)) throw new RouteError('off', '');
    const host = hostOf(url), q = String(query).trim().toLowerCase().replace(/\s+/g, ' ');
    const key = `names|${url}|${lang}|${q}`;
    let hits = this.recall(key, this.cfg.cacheTtlMs.names);
    const asked = hits === undefined;
    if (asked) { hits = parseNameSearch(await this.getJson(nameSearchUrl(url, q, lang, this.cfg)), host, lang); this.remember(key, hits); }
    return { hits, host, credit: svc.credit, asked: asked ? 1 : 0 };
  }

  /**
   * Which country and region a point is in, asked of the place-name service: its reverse lookup,
   * the point rounded to about a kilometre. In the same single file, with the same gap and the
   * same set-aside as every other request here. Throws 'off' where no such service may be asked.
   * The caller (OverpassClient.areaCodes) keeps the answer a year and asks only what the device cannot tell.
   */
  async region(lat, lon, lang = 'en') {
    await this.ready;
    const url = regionLookupUrl(serviceUrl(this.prefs(), 'names', this.cfg), lat, lon, lang);
    if (!serviceOn(this.prefs(), 'names', this.cfg) || !url) throw new RouteError('off', '');
    return codesFromReverse(await this.getJson(url));
  }

  /** What an earlier name search answered, without asking: hits or null. */
  async knownNames(query, lang = 'en') {
    await this.ready;
    const url = serviceUrl(this.prefs(), 'names', this.cfg);
    return (url && this.recall(`names|${url}|${lang}|${String(query).trim().toLowerCase().replace(/\s+/g, ' ')}`, this.cfg.cacheTtlMs.names)) || null;
  }

  /**
   * Live running information for a journey planned on the device, in ONE request (stop → stop,
   * around its first departure) → transit/live.js mergeLive's answer + { host, credit, at }.
   * Throws 'off' when the switch is off; the caller keeps the offline journey on any failure.
   */
  async live(journey) {
    await this.ready;
    const url = liveServer(this.prefs(), this.cfg);
    if (!url) throw new RouteError('off', '');
    const host = hostOf(url), full = liveUrl(url, journey);
    const key = `live|${full}|${journey.sig || ''}`;
    let r = this.recall(key, this.cfg.cacheTtlMs.transit);
    if (r === undefined) {
      const json = await this.getJson(full);
      if (!json || !Array.isArray(json.itineraries)) throw new RouteError('bad', host, 'no journeys field');
      r = { ...mergeLive(journey, json, this.now()), at: this.now() };
      this.remember(key, r);
    }
    return { ...r, host, credit: this.cfg.services.transit.credit };
  }

  /**
   * Transit from origin to one place, in one request → { journeys, walk, host, credit, at, live }.
   * when: null (leave now) | { at: ms, arriveBy }. `live`: per journey, what the server knows live
   * laid over its scheduled times (mergeLive), so the card says "+4 min" as for the device's journeys.
   */
  async transit(origin, target, when = null) {
    await this.ready;
    const svc = this.cfg.services.transit, url = serviceUrl(this.prefs(), 'transit', this.cfg);
    if (!serviceOn(this.prefs(), 'transit', this.cfg)) throw new RouteError('off', '');
    const host = hostOf(url), full = motisPlanUrl(url, origin, target, this.cfg, when);
    let r = this.recall(`transit|${full}`, this.cfg.cacheTtlMs.transit);
    if (r === undefined) {
      const json = await this.getJson(full);
      r = { ...parseMotisPlan(json, this.now(), host), at: this.now() };
      r.live = r.journeys.map((j) => (j.journey ? { ...mergeLive(j.journey, json, this.now()), alt: null, at: this.now() } : null)); // (the other journeys of this same answer are listed beside it, not an "alternative")
      this.remember(`transit|${full}`, r);
    }
    return { ...r, host, credit: svc.credit };
  }
}
