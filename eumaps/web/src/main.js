// Wiring: knowledge + map + Overpass + search + Google, all driven by the URL.

import { Knowledge, normalize, scriptOf, isUnspaced } from './knowledge.js';
import { OverpassClient, tilesForBounds, MAX_TILES_PER_VIEW, LiveError, liveMessage } from './overpass.js';
import { keptAreas, keepArea, removeKept, clearUnkept } from './keep.js';
import { placeFromOsm, placeFromTile, placeFromLabel, setGeneralKinds, KINDS, KIND_GROUPS, distanceM, fmtDistance, googleMapsUrl, streetAddress, nameLine } from './places.js';
import { Gazetteer, matchNames, closeNames, countryEntries, worldEntries, warmEntries, samePlace, fold } from './names.js';
import { parseTerms, splitTerms, applyChipOverrides, searchPlaces, DEFAULT_FILTERS, TIER, nameTyped, nameFit, foldedNames, openRank } from './search.js';
import { FOOD_SHOPS } from './kinds.js';
import { readState, writeState, forgetWritten, encodeState } from './state.js';
import { clearedFilters, filterNames, filterLine, backStep, parseNavLink, fromWords, TapGate } from './plain.js';
import { nowAt, nowIn, evaluate as evaluateHours } from './hours.js';
import { lonToX, latToY, TILE_ZOOM } from './overpass.js';
import { Proxy, linkGoogleResults, restoreLinks, RatingsLoader, CapReached } from './google.js';
import { db, settings } from './db.js';
import { euTideFollow } from './eu-tide.js';
import { FoodLayer, HOSTED_LAYER } from './foodlayer.js';
import { Follow, minutesWords } from './nav.js';
import { RealtimeFeeds, feedsOf } from './transit/realtime.js';
import { SearchSession, aroundArea, roundArea, inArea, ENOUGH, NAME_REACH } from './area.js';
import { DOT, RING, RING_PX, FILL, OPEN_STATES, DOT_GROUND, ACTIVE_NAME, coreColor, setCategoryGroups, categoryOfKind, LABEL_TOP_N, LABEL_ALL_ZOOM, TIERS, FETCH_MIN_ZOOM, PLACES_MIN_ZOOM, CITY_LABEL_N, CLOSED_LABEL, mapPriority, pickTap, geoFromLabel, GEO_LAYERS, fadedInCity, rankOf, legendLines, legendKey, legendCategories, orderWords, CATEGORIES, CATEGORY_COLOR, categoryOf, crowding, scaledByZoom, meSize } from './markers.js';
import { suggestPlaces, suggestBox } from './suggest.js';
import { worthTaking, isPlace, raceFixes, FRESH_MS } from './whereami.js';
import { Chips, renderChips, renderRow, renderPlaceCard, renderLegend, renderLayersSheet, renderSettings, renderGearMenu, renderQuickKinds, renderKindsSheet, renderCompare, renderGotoRow, renderReadings, renderOverview, renderCatFilters, renderCatEditor, setLanguage, el, icon, kindDot } from './ui.js';
import { ROUTE, serviceUrl, serviceOn, hasConsent, consentText, routeMessage, hostOf as serverHost, RouteServices, minutesLegend, liveServer, TRANSIT_CLIENT } from './route.js';
import { journeyFeatures, journeyCoords, stopWords, lineColor, lineLabel, lineText, hm } from './transit/view.js';
import { localOf, momentOf } from './transit/timetable.js';
import { Travel } from './travel.js';
import { tellFamilyPlaces, tellFamilyPosition, canOfferRoutines, followFamilyPlaces, ROUTINE_PLACES_PREF } from './family.js';
import { recordController, KEPT_WORDS, RECORD_HOW } from './record.js';
import { Shelf, TIMETABLES, readStored, newerIn, sizeWords } from './transit/shelf.js';
import { OVERLAYS, DEFAULT_LAYERS, readLayers, withOverlay, layerDefaultsOnce, styleInfo, geographyPlan, overlayPlan, overlayState, isOverlayLayer, overlayOfLayer, RELIEF_SRC, baseStyle, isImagery, satellitePlan, SATELLITE } from './layers.js';

const STYLE_URLS = {
  dark: 'https://tiles.openfreemap.org/styles/dark',
  liberty: 'https://tiles.openfreemap.org/styles/liberty',
  positron: 'https://tiles.openfreemap.org/styles/positron',
  bright: 'https://tiles.openfreemap.org/styles/bright',
};
const DEFAULT_VIEW = { lat: 20, lon: 0, zoom: 1.6 }; // the world — nothing about a place is assumed
const MIN_ZOOM_FOR_PLACES = FETCH_MIN_ZOOM; // places are looked for from the district tier in (markers.js TIERS, docs/ZOOM.md)
// Places and the location dot are map layers (drawn by the GPU with the tiles), never DOM
// markers: a DOM marker is moved by CSS on every frame and visibly trails a pan or a pinch.
const PLACES_SRC = 'eumaps-places';
const PLACES_HIT = 'eumaps-places-hit';
const LABEL_LAYERS = ['eumaps-places-label', 'eumaps-places-label-lead', 'eumaps-places-label-city', 'eumaps-places-label-active'];
const OPEN_FAR = 'eumaps-places-open-far'; // the open card's dot further out than any place is drawn: a mark, not a target
const ME_SRC = 'eumaps-me';
const ROUTE_SRC = 'eumaps-route'; // the way to one place, in the family's accent
const TRANSIT_SRC = 'eumaps-transit'; // a transit journey: each leg in its line's colour, walks dashed
const NAV_SRC = 'eumaps-nav';     // following a route: the part already behind you, drawn as passed
const SAVED_SRC = 'eumaps-saved'; // the places a person saved: stars
const SPOT_SRC = 'eumaps-spot';   // a spot marked by a long press, and the spot the minutes are measured from
/** A plain ground for when no tile style can load: the dots still mean something. */
const EMPTY_STYLE = { version: 8, sources: {}, layers: [{ id: 'eumaps-ground', type: 'background', paint: { 'background-color': '#1C1815' } }] };

const $ = (sel) => document.querySelector(sel);
/** Running inside eumaps for Android (eumaps/android), which appends this to its user agent. */
const IN_ANDROID_APP = /\beumaps-android\//.test(navigator.userAgent);
// The app opened afresh with location already allowed and on (eumaps for Android adds `here=1`):
// the map starts where the person IS, not where it was left (Jim, 2026-11-20). Read before the
// page writes its own URL.
const START_HERE = /(?:^|[#&])here=1(?:&|$)/.test(location.hash);
/**
 * A door another app or the launcher opened, read from the URL before the page writes its own:
 * nav=<a google.navigation: link> (a destination for the route sheet), find=1 (the launcher's
 * "Search here"), saved=1 (its "Saved"). None of it is state: it is acted on once.
 */
function doorFromHash(hash = location.hash) {
  const p = new URLSearchParams(hash.replace(/^#/, ''));
  if (p.get('nav')) return { nav: parseNavLink(p.get('nav')), raw: p.get('nav') };
  if (p.get('find') === '1') return { find: true };
  if (p.get('saved') === '1') return { saved: true };
  return null;
}
const START_DOOR = doorFromHash();
const AWAY_RECENTRE_MS = 30 * 60 * 1000; // back after this long: the map comes back to you
if (IN_ANDROID_APP) document.documentElement.classList.add('in-android-app');

/** Copy text: the phone's clipboard in the Android app, the web clipboard elsewhere. */
async function copyText(text) {
  if (window.EumapsAndroid?.copy) { window.EumapsAndroid.copy(text); return; }
  await navigator.clipboard.writeText(text);
}

/** A word after an act, as the family's chip (eumeter's "recorded" chip); with `undo`, it offers Undo. */
function notify(text, undo = null) {
  if (!app.chips) return;
  if (undo) app.chips.offer(text, undo); else app.chips.say(text);
}

/** Open a link outside: the phone hands it to its apps (Google Maps, the dialler); the web opens a tab. */
function openExternal(url) {
  if (window.EumapsAndroid?.open) { window.EumapsAndroid.open(url); return; }
  window.open(url, '_blank', 'noopener');
}

const app = {
  knowledge: null,
  map: null,
  overpass: new OverpassClient({ onStatus: (s) => { if (s.phase === 'request' && s.attempt > 1) setStatus(`${thinCount() ? 'Places from the map · ' : ''}OpenStreetMap details: trying ${s.mirror.replace('https://', '').split('/')[0]}…`); } }),
  proxy: null,
  ratings: null,
  prefs: { mapStyle: DEFAULT_LAYERS.base, mapOverlays: [...DEFAULT_LAYERS.overlays], mapGlobe: DEFAULT_LAYERS.globe, units: 'auto', proxyUrl: '', proxyKey: '', googleSearch: true, lazyRatings: true, foodLayerUrl: '', liveEndpoints: '',
    // Getting there (route.js): whose minutes the rows show; whether servers may be asked at all (each still
    // needs a tap and, the first time, a yes); their addresses ('' = built in); which servers were agreed to.
    travelMode: 'walk', routeAsk: true, transitAsk: true, routeWalkUrl: '', routeBikeUrl: '', transitUrl: '', transitLive: false, routeConsent: {},
    // A city's own live feeds (GTFS-Realtime, transit/realtime.js), where its timetable came with them: on (nothing is sent with them).
    transitFeeds: true,
    // City timetables (transit/shelf.js): where their list is read from ('' = TIMETABLES.catalogue).
    timetablesUrl: '',
    // Finding a place by name where no gazetteer is baked: may a server be asked (on its own tap, after the ask), and which.
    nameAsk: true, nameSearchUrl: '' },
  names: null,            // the baked gazetteer: towns, streets and major features by name, on the device (names.js)
  goto: [],               // places elsewhere that the query names ("Go there" rows)
  streetHits: null,       // { q, hits }: streets by that name, looked up on an explicit search
  remote: null,           // { q, hits, host, credit }: what the place-name server answered for a query
  saved: [],              // places a person saved from a card: [{ key, name, what, kind, lat, lon }]
  taught: [],             // words a person taught: [{ token, kind }]
  cats: [],               // a person's own categories: [{ id, name, terms: [{ text, w: 1–3 }], saved }] (Filters › Your categories)
  travel: null,           // the minutes behind the list (travel.js)
  services: null,         // routing and transit servers, asked on a tap only (route.js)
  from: null,             // { lat, lon, name }: a spot a person chose to measure from ("Minutes from here")
  originUsed: null,       // where the listed minutes and distances were measured from
  originName: '',
  spot: null,             // a spot marked by a long press: its card is up
  route: null,            // the way shown on the map: { key, mode, coords, seconds, metres, steps, src }
  transit: null,          // departures asked for the open place (a transit server)
  shelf: null,            // the city timetables kept on this device (transit/shelf.js)
  tt: { catalogue: null, busy: {}, notes: {} }, // Settings › Transit: the list as read on a tap, downloads under way, what each row says
  tplan: null,            // journeys to the open place from the timetable on this device: { key, when, busy | error | result, sel, live }
  state: readState(),
  places: new Map(),      // key → Place (OSM + Google-only), for the current loaded area
  area: { country: null, subdivision: null, countryName: null, subdivisionName: null, subdivisions: [] },
  parsed: { chips: [], unknown: [], raw: '' },
  results: [],
  googleRanks: new Map(),
  googleQuery: '',
  googleKey: '',          // which query + match mode the Google ranks belong to
  placeFeatures: [],      // the dots on the map (GeoJSON features of the shown results)
  me: null,               // { lat, lon, accuracy, at } once ◎ was tapped and answered
  arrive: null,           // { quiet }: opening or ◎ is waiting for a position of now; the map goes to you when it comes
  watchId: null,
  blankStyle: false,
  openKey: null,
  openPlaceRef: null,     // the Place object the sheet was drawn from (redrawn when details replace it)
  pendingPlace: null,     // a place named in the URL, opened once it has loaded
  session: new SearchSession(), // the area the list answers for: set by an explicit search, never by the map moving (area.js)
  areaSettled: false,     // everything for that area has loaded
  searchOnArrive: false,
  countryPoints: null,    // where each country is (data/country_points.json): found by name on the device
  countryEntries: null,   // …named in the reader's languages: { sig, list }
  worldPlaces: null,      // the world's cities, towns and provinces (data/world_places.json, Natural Earth): found by name on the device
  worldEntries: null,     // …named in the reader's languages: { sig, list }  // the app is taking the map somewhere to search there (location, a link)
  cardFull: false,        // the place card is pulled up to its details
  meUsed: null,           // the location the listed distances were measured from
  listLimit: 300,
  listSig: '',
  listQuery: null,
  restoreScroll: 0,
  loadToken: 0,
  searchTimer: null,
  googleTimer: null,
};

/**
 * The baked food layer: the address in Settings, else a layer bundled with the app
 * (the Android build can carry bake/out as ./food/). Nothing set → Overpass as before.
 */
function setFoodLayer() {
  // An address in Settings is THE layer. Empty: the layer bundled with the app (./food/) and the public
  // host's (HOSTED_LAYER) — whichever bake is newer; the bundled one when the host does not answer.
  const own = app.prefs.foodLayerUrl?.trim();
  const layer = app.overpass.layer = new FoodLayer({ baseUrl: own || './food/', hostedUrl: own ? '' : HOSTED_LAYER });
  // A walk/bike graph may sit beside the layer (<layer>/graph/): the bundled one's at once, the host's if that one is chosen.
  const first = layer.baseUrl;
  app.travel?.setLayer(first);
  layer.load().then(() => { if (app.overpass.layer === layer && layer.baseUrl !== first) app.travel?.setLayer(layer.baseUrl); });
  // The gazetteer baked beside the layer: read once, on the device (towns and major features; streets on an explicit search).
  if (app.names) { app.names.setLayer(layer); app.names.load().then((d) => { if (d) scheduleSearch(); }); }
}

/** The line on the map. `actions` = [{ label, onClick }]: what a person can do about what it says. */
function setStatus(text, isError = false, actions = []) {
  const s = $('#status');
  s.textContent = text || '';
  s.classList.toggle('is-error', !!isError);
  s.classList.toggle('has-acts', !!(text && actions.length));
  if (text) for (const a of actions) s.append(' ', el('button', { type: 'button', class: 'status-act', dataset: { act: a.act || '' }, onClick: a.onClick }, a.label));
  // A thing that did not happen must be SEEN (2026-11-22): with the map folded away, or too small to
  // show its line, the same words come as a chip that stays until it is put away — with its action.
  if (text && isError && app.chips && mapOutOfSight()) {
    if (!(app.errChip?.isConnected && app.errChipText === text)) { app.errChip?.remove(); app.errChip = app.chips.warn(text, actions[0]?.label || null, actions[0]?.onClick || null); app.errChipText = text; }
  } else if (app.errChip) { app.errChip.remove(); app.errChip = null; app.errChipText = ''; }
}
function mapOutOfSight() { const w = $('#map-wrap'); return !w || w.classList.contains('is-collapsed') || w.getBoundingClientRect().height < 64; }

/** Whether the device is where roads are signed in miles, by its clock's place. Never by its language: English (United States) is spoken by devices everywhere. */
export function milesHere(zone = Intl.DateTimeFormat().resolvedOptions().timeZone || '') {
  return /^(US\/|America\/(New_York|Detroit|Chicago|Menominee|Denver|Boise|Phoenix|Los_Angeles|Anchorage|Juneau|Sitka|Metlakatla|Yakutat|Nome|Adak|Indiana\/|Indianapolis|Fort_Wayne|Kentucky\/|Louisville|North_Dakota\/|Puerto_Rico|St_Thomas)|Pacific\/(Honolulu|Guam|Pago_Pago|Saipan)|Europe\/(London|Belfast|Jersey|Guernsey|Isle_of_Man)|Africa\/Monrovia|Asia\/(Yangon|Rangoon))/.test(zone);
}

function units() {
  if (app.prefs.units !== 'auto') return app.prefs.units;
  return milesHere() ? 'imperial' : 'metric';
}

// ── boot ──────────────────────────────────────────────────────────────────
// The Android app hands over the phone's last known place at once, then each fresh answer as it comes (HereNow.kt).
// One that comes before the map is made waits for it: the map then opens on it (boot).
window.__eumapsFix = (f) => {
  if (!f) return true;
  const fix = { lat: +f.lat, lon: +f.lon, accuracy: +f.accuracy || null, at: +f.at };
  if (app.map) takeFix(fix); else if (worthTaking(app.earlyFix, fix)) { app.earlyFix = fix; openOn(fix); }
  return true;
};

async function boot() {
  // Opened afresh with location allowed and on: the phone is asked where it is before anything else is read.
  app.earlyFix ??= window.eumapsFirst?.place || null; // already on the screen (first.js)
  if (START_HERE) { try { window.EumapsAndroid?.locateNow?.(); } catch { /* an older app */ } }
  app.chips = new Chips($('#act-chips')); // the family's chip: a word after an act, Undo where it can be undone (ui.js)
  Object.assign(app.prefs, await settings.get('prefs', {}));
  app.tones = euTideFollow(document, () => app.prefs.tones !== false); // the grounds follow the day and the seasons (eu-look/web)
  // The layers' defaults changed (2026-11-23: borders, relief far out and the globe are on): given once to a device that kept the old ones.
  { const up = layerDefaultsOnce(app.prefs); if (up) { Object.assign(app.prefs, up); settings.set('prefs', app.prefs).catch(() => {}); } }
  app.proxy = new Proxy({ baseUrl: app.prefs.proxyUrl, key: app.prefs.proxyKey });
  app.overpass.setEndpoints(app.prefs.liveEndpoints); // Settings › Live OpenStreetMap servers; empty = the built-in list
  app.services = new RouteServices({ prefs: () => app.prefs, store: { get: (k) => db.get('kv', k), set: (k, v) => db.set('kv', k, v) } });
  // Which country and region a searched area is in: found on this device (region.js). The place-name
  // service is asked for it only where a person set one, left it switched on AND agreed to it —
  // otherwise this answers null and nothing is sent.
  app.overpass.langs = phoneLanguages;
  app.overpass.regionService = (lat, lon) => {
    const url = serviceUrl(app.prefs, 'names');
    if (!serviceOn(app.prefs, 'names') || !hasConsent(app.prefs, serverHost(url))) return null;
    return app.services.region(lat, lon, phoneLanguages()[0].split('-')[0]);
  };
  // City timetables: kept on this device, one city at a time — got on a person's tap (Settings › Transit), or
  // the city they are in, by itself, once eumaps knows where they are (cityHere).
  app.shelf = new Shelf({ catalogueUrl: timetablesUrl });
  app.travel = new Travel({ onChange: onTravelChange, ...(app.shelf.store.shared ? {} : { transitRead: (c) => readStored(c, app.shelf.store) }) });
  // (In the app, the app adds the headers an operator asks for and its User-Agent itself: the page's GET stays plain.)
  app.rtFeeds = new RealtimeFeeds({ pageHeaders: !IN_ANDROID_APP, send: (key, kind, bytes, fetchedAt, url) => app.travel.transit.realtime({ key, kind, url, bytes, fetchedAt }) });
  refreshShelf().then(() => app.shelf.sweep()).then(() => app.shelf.keepUpToDate()).then((done) => {
    if (done?.length) { refreshShelf(); notify(`Timetable kept up to date: ${done.length} cit${done.length === 1 ? 'y' : 'ies'} refreshed.`); }
  }).catch(() => {
    // Asked for ("Keep up to date") and not done: said, once, where it is seen — not while offline (then nothing could be checked anyway).
    if (navigator.onLine !== false && (app.travel?.cities || []).some((c) => c.keepUp)) notify('The timetables you keep up to date could not be checked just now. They stay as they are (Settings › Transit: Refresh).');
  });
  if (IN_ANDROID_APP) { try { window.EumapsAndroid?.transitClient?.(TRANSIT_CLIENT); } catch { /* an older app */ } }
  app.from = readFrom();
  // The map is begun now, its style on its way, while the knowledge below is still being read.
  app.urlHadView = !!app.state.view;
  if (!app.state.view) app.state.view = lastView();
  sizeMapToMain();
  app.firstMap = makeMap();
  if (START_HERE && app.earlyFix) openOn(app.earlyFix);
  setFoodLayer();
  app.ratings = new RatingsLoader(app.proxy, { enabled: app.prefs.lazyRatings !== false, onUpdate: onRatings });
  setStatus('Loading knowledge…');
  // Words: the phone's languages and English now; the languages of where the map is once that
  // is known (onArea); every other language only when a searched word finds nothing (moreLanguages).
  app.knowledge = await Knowledge.load('./data/', { langs: phoneLanguages() });
  app.knowledge.setLocale({ langs: phoneLanguages() });
  setLanguage({ strings: (id, vars) => app.knowledge.t(id, vars), signs: (p) => app.knowledge.signsFor(p.kind, app.area.country), language: (l) => app.knowledge.languageName(l), langs: phoneLanguages });
  // Beyond food: the same knowledge tells every part what kind a place is (kinds.json).
  setGeneralKinds(app.knowledge);
  setCategoryGroups(app.knowledge.groups); // …and which colour it has (markers.js)
  app.overpass.knowledge = app.knowledge;
  app.names = new Gazetteer({ layer: app.overpass.layer, kindLabel: (k) => KINDS[k] || 'Place', abbr: app.knowledge });
  app.names.load().then((d) => { if (d) scheduleSearch(); });
  // Where each country is (bake/bake_country_points.py): a country found by its name, anywhere, nothing sent.
  fetch('./data/country_points.json').then((r) => (r.ok ? r.json() : null)).then((d) => { if (d?.countries) { app.countryPoints = d.countries; if (app.state.query.trim()) scheduleSearch(); } }).catch(() => {});
  // The world's cities, towns and provinces (bake/bake_world_places.py, Natural Earth): "Paris" from Leipzig, nothing sent.
  fetch('./data/world_places.json').then((r) => (r.ok ? r.json() : null)).then((d) => { if (d?.places) { app.worldPlaces = d; if (app.state.query.trim()) scheduleSearch(); else (window.requestIdleCallback || setTimeout)(() => worldList()); } }).catch(() => {});
  app.saved = await settings.get('saved', []);
  app.recent = await settings.get('recent', []);
  // eumeter's routines (family.js): the phone side learns the saved places — after taking the switch if eumeter turned it
  if (!followFamilyPlaces(() => app.prefs, (on) => applyPref(ROUTINE_PLACES_PREF, on))) tellFamilyPlaces(app.saved, app.prefs);
  app.taught = (await settings.get('taught', [])).filter((x) => x?.token && KINDS[x.kind]); // (a word taught no kind means nothing)
  app.cats = await settings.get('categories', []);
  if (app.taught.length) app.knowledge.addLearned(app.taught.map(taughtEntry));
  fetch('./data/timezones.json').then((r) => r.json()).then((j) => { app.countryZones = j.country || {}; scheduleSearch(); }).catch(() => {});
  if (app.proxy.enabled) app.proxy.learnedLexicon().then((r) => { if (r?.entries?.length) { app.knowledge.addLearned(r.entries); scheduleSearch(); } }).catch(() => {});
  app.pendingPlace = app.state.place;       // reopen the place that was open, once it has loaded
  app.restoreScroll = app.state.scroll || 0; // and the list where it was scrolled to
  // (A start with nothing in the URL: the map where it last was, and no search: state.js, start=cold.)
  initMap();
  initControls();
  applyStateToControls();
  runSearch(); // chips for a query that arrived in the URL, before any places load
  drawSaved();
  // Opened afresh: where you are, when location is allowed and on (the app says so with here=1; a web
  // page opened without a view of its own asks the browser whether it was allowed already).
  if (app.earlyFix) takeFix(app.earlyFix);
  if (START_HERE || (!IN_ANDROID_APP && !app.urlHadView)) locateQuietly();
  else if (window.eumapsFirst?.place || phoneMayLocate()) findMe({ quiet: true, stay: true }); // opened on a link, or back where it was: the dot all the same, the map left alone
  setInterval(() => { if (!document.hidden && app.me && meAge() !== app.meWords) drawMe(); }, 20000); // its age, as it grows
  window.__eumapsHere = () => { locateQuietly(); return true; }; // the app, back after a while (MainActivity.onResume)
  // The Android app carries every file itself; only the web build needs a service worker.
  if ('serviceWorker' in navigator && location.protocol.startsWith('http') && !IN_ANDROID_APP) navigator.serviceWorker.register('./sw.js').catch(() => {});
  // "Record where I go" (record.js; Android app only): the one ask, the Settings lines, the page of days.
  app.record = recordController({
    getMap: () => app.map, prefs: app.prefs, savePref: (k, v) => applyPref(k, v), setStatus, notify, closeModals,
    onChange: () => { if (!$('#settings').hidden) openSettings(); },
  });
  // The Android app's Back: close what is open first; false = let Android step back.
  window.__eumapsBack = () => backOnce();
  // The browser's own Back (and the Android app's, once nothing here is open) closes what is open first: see syncHistory.
  window.addEventListener('popstate', onPopState);
  if (START_DOOR) openDoor(START_DOOR);
  // A hook for the UI smoke test (tests/app.test.html): inject an Overpass fixture and read results.
  window.__eumaps = { app, goSuggested, openSettings, backOnce, openDoor, clearFilters, cityHere, absorbElements, runSearch, setStatus, searchHere, loadView, keepHere, openSpot, showRoute, showTransit, planTransit, selectJourney, closeRoutes, showStopPopup, transitFeatures, drawRoute, realTimes, setFrom, explicitSearch, goTo, searchNamesOnline, openLoose, openKinds, teachWord, onArea, moreLanguages };
  window.addEventListener('hashchange', () => {
    // Back over an entry this page wrote for a card or a route (syncHistory): the URL already says what is shown.
    if (location.hash.replace(/^#/, '') === encodeState(app.state)) return;
    // A door (a navigation link from another app, a launcher shortcut): acted on once; the search and the map stay as they are.
    const door = doorFromHash();
    if (door) { forgetWritten(); persist(); openDoor(door); return; }
    const here = /(?:^|[#&])here=1(?:&|$)/.test(location.hash); // the widget's door, location allowed: around you
    forgetWritten();
    app.state = readState();
    app.pendingPlace = app.state.place;
    app.restoreScroll = app.state.scroll || 0;
    if (!app.state.place && app.openKey) closePlace();
    applyStateToControls();
    scheduleSearch();
    setTimeout(quietGeneral, 120); // what this device already holds for the words (nothing is sent)
    // A link to somewhere else is a search there; the same view again (Back through searches) keeps the area.
    const c = app.map.getCenter(), v = app.state.view;
    if (v && (Math.abs(v.lat - c.lat) > 1e-5 || Math.abs(v.lon - c.lng) > 1e-5 || Math.abs(v.zoom - app.map.getZoom()) > 0.01)) { app.searchOnArrive = true; app.map.jumpTo({ center: [v.lon, v.lat], zoom: v.zoom }); }
    if (here) locateQuietly();
  });
  // A turned phone or a resized window: the map is the height of the whole of .main again, and the
  // window onto it keeps to the room there is (the list put away stays put away).
  new ResizeObserver(() => { sizeMapToMain(); app.divider?.fit(); }).observe($('.main'));
  sizeMapToMain();
  // The map's own size changed: redraw it at the new size.
  let sizing = 0;
  new ResizeObserver(() => { if (!sizing) sizing = requestAnimationFrame(() => { sizing = 0; resizeMap(); }); }).observe($('#map'));
}

/** The map itself, opened on the view to start with. */
function makeMap() {
  const v = app.state.view || DEFAULT_VIEW;
  const map = new maplibregl.Map({
    container: 'map',
    style: styleUrl(),
    center: [v.lon, v.lat],
    zoom: v.zoom,
    // The credits live with the other tools at the top right (mountMapTools): the map's own corners
    // lie partly outside the window onto it (see .map in styles.css).
    attributionControl: false,
    cooperativeGestures: false,
    // Sized by resizeMap() alone: left to itself MapLibre re-measures a map folded to nothing,
    // and a map 0 px tall loses the spot it was looking at.
    trackResize: false,
    // Flat: the map never tilts. It can be TURNED (two fingers; right-drag with a mouse) — the north
    // button shows while it is, points north, and puts it back on a tap. Let go within 7° of north
    // and it settles north by itself, so a stray twist does not leave it crooked.
    pitchWithRotate: false,
    touchPitch: false,
    maxPitch: 0,
    bearingSnap: 7,
  });
  // A hand on the map before you were found: it is theirs, and is not taken to you afterwards.
  const taken = (e) => { if (!e.originalEvent) return; if (!app.map) app.handMoved = true; if (app.arrive && (app.arrive.quiet || app.me)) endArrive(); };
  map.on('dragstart', taken); map.on('zoomstart', taken);
  map.on('move', drawFirst);
  map.on('error', (e) => { if (!app.map) app.earlyError = e; });
  return map;
}

/** Before the map is wired up: it is opened where you are, unless a hand moved it already. */
function openOn(fix) {
  if (!START_HERE || app.handMoved || !app.firstMap || app.map) { drawFirst(); return; }
  app.state.view = { lat: fix.lat, lon: fix.lon, zoom: Math.max(app.state.view?.zoom || 0, 15) };
  app.firstMap.jumpTo({ center: [fix.lon, fix.lat], zoom: app.state.view.zoom });
  drawFirst();
}

function initMap() {
  app.map = app.firstMap || makeMap(); // (a second one: rebuildMap)
  app.firstMap = null;
  app.map.on('rotate', syncNorth);
  mountMapTools();
  initLongPress();
  // Geography and the chosen overlays first (they lie under eumaps' own dots), then the dots (layers.js; docs/ZOOM.md).
  const dress = () => { applySatellite(); applyGeography(); syncOverlays(); if (readLayers(app.prefs).globe) syncProjection(); ensureLayers(); app.routeFocus = undefined; app.dotPaint = null; syncRouteFocus(); if (!$('#layers').hidden) app.drawLayers?.(); };
  app.map.on('style.load', dress);
  if (app.map.getStyle()) dress(); // its style came while the knowledge was being read
  app.map.on('moveend', onMoveEnd);
  // Following a route, a hand moving the map lets it be: the map stops following until Recentre.
  app.map.on('dragstart', () => { if (app.nav && !app.nav.free) { app.nav.free = true; drawRoutePill(); } });
  // The map's own tiles hold every food place by name and type; take them as soon as they draw.
  // Only for the area being searched, and only until its own places have loaded: after that
  // nothing the map draws while it is moved around may add to (or reorder) the results.
  app.map.on('idle', () => { if (app.session.area && !app.areaSettled && absorbMapPlaces()) scheduleSearch(); });
  // A double tap (to zoom) is not a tap: each tap waits a moment for a second one before it does anything (plain.js TapGate).
  const taps = app.taps = new TapGate();
  const map0 = app.map;
  // (The map takes a tap's `features` off the event as soon as its listener returns: they are kept for when the wait is over.)
  const tap = (fn) => (e) => { const features = e.features; taps.tap(e.point, () => { if (app.map !== map0) return; if (features) e.features = features; fn(e); }, e.originalEvent || e); };
  app.map.on('dblclick', () => taps.cancel());
  app.map.on('zoomstart', (e) => { if (e.originalEvent) taps.cancel(); }); // a finger zooming (tap, then hold and drag): the tap before it was the start of that
  app.map.on('click', PLACES_HIT, tap(onMapTap));
  for (const id of LABEL_LAYERS) app.map.on('click', id, tap(onMapTap)); // a name is as good a target as its dot
  app.map.on('click', tap(onMapLabelTap)); // …and so is any other name the map draws: the same card for it
  app.map.on('click', 'eumaps-transit-stops', tap(onStopTap)); // a stop of the drawn journey: its name and times
  app.map.on('click', 'eumaps-saved', tap(onSavedTap)); // a star: that saved place's card
  app.map.on('mouseenter', 'eumaps-transit-stops', () => { app.map.getCanvas().style.cursor = 'pointer'; });
  app.map.on('mouseleave', 'eumaps-transit-stops', () => { app.map.getCanvas().style.cursor = ''; });
  app.map.on('mouseenter', PLACES_HIT, () => { app.map.getCanvas().style.cursor = 'pointer'; });
  app.map.on('mouseleave', PLACES_HIT, () => { app.map.getCanvas().style.cursor = ''; });
  // Places load from the view straight away — never wait on the map style, which may be
  // slow or fail (tiles are a nicety; the list is the product).
  setStatus('');
  if (app.state.view) setTimeout(onMoveEnd, 0);
  else setStatus(START_NOTE);
  const map = app.map;
  app.tileErrors ||= new Set();
  const failed = (e) => {
    if (map !== app.map) return;
    // No style could load at all (offline, tile server down): draw the dots on a plain ground — and
    // try the real map again by itself (mapHealth), not only on an 'online' event that may never come.
    if (!map.getStyle() && !app.blankStyle) { app.blankStyle = true; map.setStyle(EMPTY_STYLE); scheduleMapRetry(); }
    // A tile that failed (the network dropped as the map moved) stays a hole until it is asked again.
    if (e?.sourceId && e?.tile) { app.tileErrors.add(e.sourceId); scheduleMapRetry(); }
    if (!map.getStyle() || app.blankStyle || /style|tile/i.test(String(e?.error?.message || ''))) setStatus('Map tiles are not loading. Places still show as dots, and the list works.', true);
  };
  map.on('error', failed);
  if (app.earlyError) { failed(app.earlyError); app.earlyError = null; }
  watchMapHealth(map);
}

// ── the map never stays blank (Jim, 2026-11-20: "the map disappears sometimes, even while
// places are open"). Three ways it went blank and stayed so, each now mended where it happens:
//  1. The GPU took the map's drawing context away (Android does, to a WebView in the background
//     or short of memory). MapLibre sets itself up again when the context comes back, but the
//     tiles, dots and route it had sent to the GPU died with the old one: the map stayed empty.
//     Now the style is loaded afresh when the context returns, and a context that does not
//     return (the page in front, 3 s on) gets a new map in its place, looking at the same spot.
//  2. A start on a bad connection: the style did not load, the plain ground stood in — and the
//     real map came back only on an 'online' event, which a phone already "online" never sends.
//     Now it is tried again with a growing pause, and whenever the page comes to the front.
//  3. Tiles that failed while the network dropped stayed holes: they are asked again the same way.

/** The style the person chose, or the plain ground while none can load. */
function styleUrl() { return STYLE_URLS[baseStyle(app.prefs.mapStyle)] || STYLE_URLS.dark; } // (Satellite is drawn with Dark's names and lines: layers.js baseStyle)

function watchMapHealth(map) {
  const canvas = map.getCanvas();
  canvas.addEventListener('webglcontextlost', () => {
    if (map !== app.map) return;
    app.glLostAt = Date.now();
    clearTimeout(app.glTimer);
    app.glTimer = setTimeout(glStillLost, 3000);
  });
  map.on('webglcontextrestored', () => {
    if (map !== app.map) return;
    app.glLostAt = 0; clearTimeout(app.glTimer);
    // Everything the old context held is gone: the whole style again (style.load → ensureLayers puts our layers back).
    try { map.setStyle(app.blankStyle ? EMPTY_STYLE : styleUrl(), { diff: false }); } catch { rebuildMap(); }
  });
}

/** The context did not come back: a new map (a new canvas gets a new context) — once the page is in front. */
function glStillLost() {
  if (!app.glLostAt) return;
  if (document.hidden) return; // mapHealth runs again when the page comes to the front
  rebuildMap();
}

/** A new map in the old one's place, looking where it looked; every layer is put back by style.load. */
function rebuildMap() {
  if (!app.map) return;
  const old = app.map;
  const c = old.getCenter(), zoom = old.getZoom(), bearing = old.getBearing();
  app.glLostAt = 0; clearTimeout(app.glTimer);
  try { old.remove(); } catch { /* already gone */ }
  for (const n of $('#map-tools').querySelectorAll('.maplibregl-ctrl, .map-tools-foot')) n.remove();
  app.state.view = { lat: c.lat, lon: c.lng, zoom };
  app.blankStyle = false; // the new map tries the real style first; a failure brings the plain ground back
  initMap();
  if (bearing) app.map.setBearing(bearing);
}

/** Ask again for what failed: the real style after a blank start, tiles that failed. A growing pause (15 s → 5 min); at once on coming back. */
function scheduleMapRetry() {
  if (app.mapRetryTimer) return;
  app.mapRetryWait = Math.min(300000, (app.mapRetryWait || 7500) * 2);
  app.mapRetryTimer = setTimeout(() => { app.mapRetryTimer = 0; mapHealth(); }, app.mapRetryWait);
}

function mapHealth() {
  const map = app.map;
  if (!map || document.hidden) return;
  if (app.glLostAt && Date.now() - app.glLostAt > 3000) { rebuildMap(); return; }
  if (navigator.onLine === false) { if (app.blankStyle || app.tileErrors.size) scheduleMapRetry(); return; }
  if (app.blankStyle) {
    app.blankStyle = false;
    map.setStyle(styleUrl(), { diff: false });
    return; // a failure sets blankStyle and schedules the next try
  }
  if (app.tileErrors.size) {
    const ids = [...app.tileErrors]; app.tileErrors.clear();
    for (const id of ids) { try { map.refreshTiles(id); } catch { /* a source the style no longer has */ } }
  }
  app.mapRetryWait = 0;
}

/**
 * The map's own controls, under eumaps' tools at the top right where raising or lowering the list
 * never moves them: zoom, a small scale in the units chosen, and the credits (folded to a mark,
 * open on a tap). The controls are the map library's own, placed here instead of in its corners.
 */
function mountMapTools() {
  const tools = $('#map-tools');
  try { tools.append(new maplibregl.NavigationControl({ showCompass: false }).onAdd(app.map)); } catch { /* a map library without one */ }
  const foot = el('div', { class: 'map-tools-foot' });
  try { app.scale = new maplibregl.ScaleControl({ maxWidth: 64, unit: units() }); foot.append(app.scale.onAdd(app.map)); } catch { /* a map library without one */ }
  const credit = el('div', { class: 'map-credit', hidden: true, role: 'note' });
  const btn = el('button', { type: 'button', class: 'icon-btn map-credit-btn', 'aria-label': 'Map credits', title: 'Map credits', 'aria-expanded': 'false', onClick: () => {
    const open = credit.hidden;
    if (open) credit.replaceChildren(...mapCredits());
    credit.hidden = !open; btn.setAttribute('aria-expanded', String(open));
  } }, icon('copyright'));
  foot.append(btn, credit);
  tools.append(foot);
  document.addEventListener('pointerdown', (e) => { if (!credit.hidden && !e.target.closest('.map-tools-foot')) { credit.hidden = true; btn.setAttribute('aria-expanded', 'false'); } });
}

/** Who made the map: each source's own credit (text and its links only), and OpenStreetMap's always. */
function mapCredits() {
  const out = [];
  const seen = new Set();
  const add = (html) => {
    const doc = new DOMParser().parseFromString(`<div>${html}</div>`, 'text/html');
    const line = el('div', {});
    for (const n of doc.body.firstChild.childNodes) {
      const text = n.textContent;
      if (n.nodeName === 'A' && /^https?:/i.test(n.getAttribute('href') || '')) line.append(el('a', { href: n.getAttribute('href'), target: '_blank', rel: 'noopener' }, text));
      else line.append(text);
    }
    const key = line.textContent.trim();
    if (key && !seen.has(key)) { seen.add(key); out.push(line); }
  };
  try { for (const id of Object.keys(app.map.getStyle()?.sources || {})) { const a = app.map.getSource(id)?.attribution; if (a) add(a); } } catch { /* no style */ }
  if (![...seen].some((t) => /OpenStreetMap/i.test(t))) add('Places and map data © <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors');
  // The world list of cities, towns and provinces found by name on the device (bake/bake_world_places.py): public domain, credited anyway.
  if (app.worldPlaces) add('Cities, towns and provinces by name: <a href="https://www.naturalearthdata.com/">Natural Earth</a> (public domain)');
  return out;
}

/** The map is as tall as the whole of .main, always (see .map in styles.css); the box around it only shows a window. */
function sizeMapToMain() {
  const h = Math.round($('.main').clientHeight);
  if (h > 0 && $('#app').style.getPropertyValue('--map-h') !== `${h}px`) $('#app').style.setProperty('--map-h', `${h}px`);
}

/**
 * The map itself changed size (a turned phone, the keyboard, a resized window — never the list
 * being raised or lowered, which only moves the window onto it): redraw at once at the new size,
 * looking at the same spot. Never a search (onMoveEnd).
 */
function resizeMap() {
  if (!app.map) return;
  const r = $('#map').getBoundingClientRect();
  if (r.height < 24 || r.width < 24) return;
  const c = app.map.getCenter();
  app.map.resize();
  const now = app.map.getCenter();
  if (Math.abs(now.lat - c.lat) > 1e-7 || Math.abs(now.lng - c.lng) > 1e-7) app.map.jumpTo({ center: c });
  try { app.map.redraw?.(); } catch { /* drawn on the next frame instead */ } // a resized canvas is blank until drawn: draw now, not a frame later
}

/**
 * The part of the map a person can see: the window the map box shows, centred on the map's
 * middle. Folded away, the window it had last stands in (a search then still means "about what
 * you were looking at").
 */
function windowRect() {
  const mr = $('#map').getBoundingClientRect(), w = $('#map-wrap');
  // Where the window is going (a height easing to its place counts as there already), side by side its box.
  let h = stackedLayout() && w.style.height ? parseFloat(w.style.height) : w.getBoundingClientRect().height;
  if (h >= 80) app.lastWindowH = h;
  else h = app.lastWindowH || mr.height * 0.4;
  h = Math.min(h, mr.height);
  const top = (mr.height - h) / 2;
  return { top, bottom: top + h, width: mr.width, height: h, mapH: mr.height };
}

// ── MAP LAYERS (layers.js; docs/ZOOM.md › Geography, › Layers) ─────────────
// layers.js reads the style and says what to add and set; here it is done to the map. Everything
// but "Relief far out" is drawn from the vector tiles the map already has: no request is made.
const mapLang = () => (navigator.language || 'en').split('-')[0];
const layerOpts = () => ({ lang: mapLang(), imperial: units() === 'imperial', hint: app.prefs.mapStyle });
/** Add planned layers that are not there yet: under the layer each names, else under eumaps' own dots and route. */
function addPlanned(m, items) {
  const top = m.getLayer('eumaps-route-edge') ? 'eumaps-route-edge' : undefined;
  for (const { layer, before } of items) {
    if (m.getLayer(layer.id)) continue;
    try { m.addLayer(layer, before && m.getLayer(before) ? before : top); } catch { /* a style this layer does not fit: the map stays as the style drew it */ }
  }
}
/**
 * The Satellite base map (layers.js SATELLITE, satellitePlan): the style's own ground is switched off and the
 * photographs laid under its names, roads and borders. While they are on show their credit is too.
 */
function applySatellite() {
  const m = app.map, style = m.getStyle();
  const on = !!style && isImagery(app.prefs.mapStyle);
  let note = $('#imagery-credit');
  if (!note) { note = el('div', { id: 'imagery-credit', class: 'imagery-credit', role: 'note', hidden: true }); $('#map-wrap').append(note); }
  note.textContent = on ? SATELLITE.short : '';
  note.hidden = !on;
  if (!on) return;
  const plan = satellitePlan(style, layerOpts());
  for (const id of plan.hide) { try { m.setLayoutProperty(id, 'visibility', 'none'); } catch { /* left as the style had it */ } }
  for (const [sid, src] of Object.entries(plan.sources)) { try { if (!m.getSource(sid)) m.addSource(sid, src); } catch { /* a map that takes no such source */ } }
  addPlanned(m, plan.add);
}
/** Once per loaded style: names legible, borders clear, seas / rivers / peaks where the style has none — all below zoom 10. */
function applyGeography() {
  const m = app.map, style = m.getStyle();
  if (!style) return;
  const plan = geographyPlan(style, layerOpts());
  for (const s of plan.set) { try { if (s.kind === 'paint') m.setPaintProperty(s.id, s.prop, s.value); else m.setLayoutProperty(s.id, s.prop, s.value); } catch { /* left as the style had it */ } }
  addPlanned(m, plan.add);
}
/** The overlays the person switched on are on the map, the others are not (after a style loads, and on every switch). */
function syncOverlays() {
  const m = app.map, style = m?.getStyle();
  if (!style) return;
  const want = readLayers(app.prefs).overlays;
  for (const l of style.layers) { if (isOverlayLayer(l.id) && !want.includes(overlayOfLayer(l.id))) { try { m.removeLayer(l.id); } catch { /* already gone */ } } }
  if (!want.includes('relief') && m.getSource(RELIEF_SRC)) { try { m.removeSource(RELIEF_SRC); } catch { /* still in use: it goes with the style */ } }
  for (const id of want) {
    const plan = overlayPlan(id, style, layerOpts());
    for (const [sid, src] of Object.entries(plan.sources)) { try { if (!m.getSource(sid)) m.addSource(sid, src); } catch { /* a map that takes no such source */ } }
    addPlanned(m, plan.add);
  }
}
/** Globe when zoomed far out (the map library turns flat again by itself as one zooms in), or flat throughout. */
function syncProjection() {
  try { app.map.setProjection({ type: readLayers(app.prefs).globe ? 'globe' : 'mercator' }); } catch { /* a map library without projections */ }
}
/** THE LAYERS SHEET: base map, what is shown on it, the globe. A door (it opens something), on the map with the other tools. */
function openLayers() {
  closeModals();
  const panel = $('#layers');
  const draw = () => {
    const info = styleInfo(app.map?.getStyle() || {}, app.prefs.mapStyle);
    renderLayersSheet(panel, {
      layers: readLayers(app.prefs), states: Object.fromEntries(OVERLAYS.map((o) => [o.id, overlayState(o.id, info)])),
      globe: typeof app.map?.setProjection === 'function',
      onBase: async (id) => { await applyPref('mapStyle', id); draw(); },
      onOverlay: async (id, on) => { await applyPref('mapOverlays', withOverlay(app.prefs.mapOverlays, id, on)); draw(); },
      onGlobe: (on) => applyPref('mapGlobe', on),
      onClose: closeModals,
    });
  };
  app.drawLayers = draw; // a base map that finishes loading while the sheet is open says anew what it carries
  draw();
  panel.hidden = false; $('#scrim').hidden = false;
  $('#layers-btn').setAttribute('aria-expanded', 'true');
}

/** The dots' sources and layers, added to every style as it loads (a style change wipes them). */
function ensureLayers() {
  const m = app.map;
  // The route lies under the dots (added first): a dark edge so it reads on any map style, the accent on top.
  if (!m.getSource(ROUTE_SRC)) m.addSource(ROUTE_SRC, { type: 'geojson', data: routeFeatures() });
  if (!m.getLayer('eumaps-route-edge')) m.addLayer({ id: 'eumaps-route-edge', type: 'line', source: ROUTE_SRC, layout: { 'line-cap': 'round', 'line-join': 'round' }, paint: { 'line-color': '#14110E', 'line-width': 7, 'line-opacity': 0.85 } });
  if (!m.getLayer('eumaps-route')) m.addLayer({ id: 'eumaps-route', type: 'line', source: ROUTE_SRC, layout: { 'line-cap': 'round', 'line-join': 'round' }, paint: { 'line-color': '#D4860A', 'line-width': 4 } });
  // A transit journey, also under the dots: walks dashed in cream, each ride in its line's colour on a dark edge, stops as rings.
  if (!m.getSource(TRANSIT_SRC)) m.addSource(TRANSIT_SRC, { type: 'geojson', data: transitFeatures() });
  if (!m.getLayer('eumaps-transit-walk')) m.addLayer({ id: 'eumaps-transit-walk', type: 'line', source: TRANSIT_SRC, filter: ['==', ['get', 'kind'], 'walk'], layout: { 'line-cap': 'round' }, paint: { 'line-color': '#E4DACD', 'line-width': 3, 'line-dasharray': [0.6, 1.6], 'line-opacity': 0.9 } });
  if (!m.getLayer('eumaps-transit-edge')) m.addLayer({ id: 'eumaps-transit-edge', type: 'line', source: TRANSIT_SRC, filter: ['==', ['get', 'kind'], 'ride'], layout: { 'line-cap': 'round', 'line-join': 'round' }, paint: { 'line-color': '#14110E', 'line-width': 8, 'line-opacity': 0.85 } });
  if (!m.getLayer('eumaps-transit-ride')) m.addLayer({ id: 'eumaps-transit-ride', type: 'line', source: TRANSIT_SRC, filter: ['==', ['get', 'kind'], 'ride'], layout: { 'line-cap': 'round', 'line-join': 'round' }, paint: { 'line-color': ['get', 'color'], 'line-width': 5 } });
  if (!m.getLayer('eumaps-transit-stops')) m.addLayer({ id: 'eumaps-transit-stops', type: 'circle', source: TRANSIT_SRC, filter: ['any', ['==', ['get', 'kind'], 'stop'], ['==', ['get', 'kind'], 'end']], paint: { 'circle-radius': ['case', ['==', ['get', 'kind'], 'end'], 5.5, 3], 'circle-color': '#F3E9DC', 'circle-stroke-color': ['get', 'color'], 'circle-stroke-width': ['case', ['==', ['get', 'kind'], 'end'], 3, 2] } });
  // Following a route (nav.js): what is behind is greyed over the drawn way.
  if (!m.getSource(NAV_SRC)) m.addSource(NAV_SRC, { type: 'geojson', data: navFeatures() });
  if (!m.getLayer('eumaps-nav-passed')) m.addLayer({ id: 'eumaps-nav-passed', type: 'line', source: NAV_SRC, layout: { 'line-cap': 'round', 'line-join': 'round' }, paint: { 'line-color': '#6E655C', 'line-width': 6, 'line-opacity': 0.95 } });
  // Where one boards and gets off: the stop's name and time beside its ring (needs the style's fonts; without them the rings alone).
  if (!m.getLayer('eumaps-transit-names') && m.getStyle()?.glyphs) {
    const own = m.getStyle().layers.find((l) => l.type === 'symbol' && Array.isArray(l.layout?.['text-font']) && l.layout['text-font'].every((f) => typeof f === 'string'));
    try {
      m.addLayer({ id: 'eumaps-transit-names', type: 'symbol', source: TRANSIT_SRC, filter: ['==', ['get', 'kind'], 'end'],
        layout: { 'text-field': ['get', 'label'], 'text-font': own ? own.layout['text-font'] : ['Noto Sans Regular'], 'text-size': 12, 'text-max-width': 10, 'text-variable-anchor': ['left', 'right', 'top', 'bottom'], 'text-radial-offset': 0.9, 'text-justify': 'auto', 'text-padding': 2 },
        paint: { 'text-color': '#F3E9DC', 'text-halo-color': '#14110E', 'text-halo-width': 1.6 } });
    } catch { /* a style without usable fonts: rings only */ }
  }
  if (!m.getSource(PLACES_SRC)) m.addSource(PLACES_SRC, { type: 'geojson', data: { type: 'FeatureCollection', features: app.placeFeatures } });
  if (!m.getSource(ME_SRC)) m.addSource(ME_SRC, { type: 'geojson', data: meFeatures() });
  // A wide invisible disc under each dot: a finger lands on it.
  // ZOOM TIERS (markers.js TIERS, docs/ZOOM.md): every layer of places starts at the city tier — further
  // out nothing local is drawn, named or under the finger. In the city tier the target shrinks with the dots.
  if (!m.getLayer(PLACES_HIT)) m.addLayer({ id: PLACES_HIT, type: 'circle', source: PLACES_SRC, minzoom: PLACES_MIN_ZOOM, paint: { 'circle-radius': ['interpolate', ['linear'], ['zoom'], PLACES_MIN_ZOOM, 9, TIERS.district, 16], 'circle-color': '#000000', 'circle-opacity': 0 } });
  // A DOT (markers.js): its colour is its kind's and nothing else's, in a search as at rest; how filled it is says
  // open now; its size and its glow, where it stands in the list; a ring around it, its open card (or Google alone).
  // Size and opacity come from markers.js; the legend reads the same numbers.
  const byRank = (prop) => ['match', ['get', 'rank'], ...Object.entries(DOT).filter(([k]) => k !== 'plain').flatMap(([k, v]) => [k, v[prop]]), DOT.plain[prop]];
  const full = ['==', ['get', 'open'], 0];
  if (!m.getLayer('eumaps-places-glow')) m.addLayer({ id: 'eumaps-places-glow', type: 'circle', source: PLACES_SRC, minzoom: TIERS.district, filter: ['==', ['get', 'rank'], 'top'], paint: { 'circle-radius': scaledByZoom(15), 'circle-color': ['get', 'color'], 'circle-opacity': 0.34, 'circle-blur': 0.75 } });
  // The dark edge a ring is cut out with (a full dot has it as its own line, below).
  if (!m.getLayer('eumaps-places-edge')) m.addLayer({ id: 'eumaps-places-edge', type: 'circle', source: PLACES_SRC, minzoom: PLACES_MIN_ZOOM, filter: ['!', full], paint: { 'circle-radius': ['interpolate', ['linear'], ['zoom'], TIERS.district, 3, 17, ['+', byRank('radius'), 1.5]], 'circle-color': DOT_GROUND, 'circle-opacity': fadedInCity(byRank('opacity')) } });
  if (!m.getLayer('eumaps-places-dot')) {
    m.addLayer({
      id: 'eumaps-places-dot', type: 'circle', source: PLACES_SRC, minzoom: PLACES_MIN_ZOOM,
      layout: { 'circle-sort-key': ['get', 'sort'] },
      paint: {
        // Smaller zoomed out and where places crowd (markers.js DOT_SCALE); full size from zoom 17. A ring's line lies inside its size.
        'circle-radius': scaledByZoom(['case', full, byRank('radius'), ['-', byRank('radius'), RING_PX]], undefined, 1.25),
        'circle-color': ['get', 'core'],
        // Through the city tier every dot fades (fadedInCity): there they say where places gather, not which they are.
        'circle-opacity': fadedInCity(byRank('opacity')),
        'circle-stroke-color': ['case', full, DOT_GROUND, ['get', 'color']],
        'circle-stroke-width': scaledByZoom(['case', full, 1.5, RING_PX], undefined, 0.75),
        'circle-stroke-opacity': fadedInCity(byRank('opacity')),
      },
    });
  }
  // The rings, over the dots: whose card is open, and what only Google knows (markers.js RING).
  for (const [id, ring, which] of [['eumaps-places-google', RING.google, ['all', ['==', ['get', 'src'], 'google'], ['!=', ['get', 'rank'], 'active']]], ['eumaps-places-open', RING.active, ['==', ['get', 'rank'], 'active']]]) {
    if (!m.getLayer(id)) m.addLayer({ id, type: 'circle', source: PLACES_SRC, minzoom: PLACES_MIN_ZOOM, filter: which, paint: { 'circle-radius': scaledByZoom(['+', byRank('radius'), ring.gap]), 'circle-color': '#000000', 'circle-opacity': 0, 'circle-stroke-color': ring.color, 'circle-stroke-width': ring.width } });
  }
  // The place whose card is open, further out than places are drawn: where it is in the country: a small mark in its colour, ringed, no name, not a target.
  if (!m.getLayer(OPEN_FAR)) m.addLayer({ id: OPEN_FAR, type: 'circle', source: PLACES_SRC, maxzoom: PLACES_MIN_ZOOM, filter: ['==', ['get', 'rank'], 'active'], paint: { 'circle-radius': 4, 'circle-color': ['get', 'color'], 'circle-opacity': 1, 'circle-stroke-color': RING.active.color, 'circle-stroke-width': 1.5 } });
  ensureLabels();
  // Saved places: stars over the dots (a tap opens the place).
  if (!m.getSource(SAVED_SRC)) m.addSource(SAVED_SRC, { type: 'geojson', data: savedFeatures() });
  try { if (!m.hasImage('eumaps-star')) m.addImage('eumaps-star', starImage(), { pixelRatio: 2.6 }); } catch { /* a map that takes no images */ }
  if (!m.getLayer('eumaps-saved')) m.addLayer({ id: 'eumaps-saved', type: 'symbol', source: SAVED_SRC,
    // The person's own: they stay at every zoom, smaller and quieter the further out (docs/ZOOM.md).
    layout: { 'icon-image': 'eumaps-star', 'icon-allow-overlap': true, 'icon-ignore-placement': true, 'icon-size': ['interpolate', ['linear'], ['zoom'], TIERS.country, 0.5, PLACES_MIN_ZOOM, 0.7, 13, 1] },
    paint: { 'icon-opacity': ['interpolate', ['linear'], ['zoom'], TIERS.country, 0.65, TIERS.district, 1] } });
  // A marked spot is a ring (not a place's dot); the spot the minutes are measured from is a filled one.
  if (!m.getSource(SPOT_SRC)) m.addSource(SPOT_SRC, { type: 'geojson', data: spotFeatures() });
  if (!m.getLayer('eumaps-spot')) m.addLayer({ id: 'eumaps-spot', type: 'circle', source: SPOT_SRC, paint: { 'circle-radius': 8, 'circle-color': ['case', ['==', ['get', 'role'], 'from'], '#E4DACD', 'rgba(0,0,0,0)'], 'circle-stroke-color': ['case', ['==', ['get', 'role'], 'from'], '#14110E', '#E8B84B'], 'circle-stroke-width': 3 } });
  // Where you are: eumeter's notification orb — a cream heart fading out through yellow and gold to
  // amber, one continuous fall of light (ui-core WidgetPanelContent.kt drawNotificationOrb).
  try { if (!m.hasImage('eumaps-orb')) m.addImage('eumaps-orb', orbImage(), { pixelRatio: 2.6 }); } catch { /* a map that takes no images */ }
  // How finely that is known: a soft circle, as wide as the answer said. Under the dot.
  const circle = ['==', ['geometry-type'], 'Polygon'], dot = ['==', ['geometry-type'], 'Point'];
  if (!m.getLayer('eumaps-me-circle')) m.addLayer({ id: 'eumaps-me-circle', type: 'fill', source: ME_SRC, filter: circle, paint: { 'fill-color': '#E8B84B', 'fill-opacity': 0.12 } });
  if (!m.getLayer('eumaps-me-edge')) m.addLayer({ id: 'eumaps-me-edge', type: 'line', source: ME_SRC, filter: circle, paint: { 'line-color': '#E8B84B', 'line-width': 1, 'line-opacity': 0.35 } });
  if (!m.getLayer('eumaps-me')) m.addLayer({ id: 'eumaps-me', type: 'symbol', source: ME_SRC, filter: dot, layout: { 'icon-image': 'eumaps-orb', 'icon-allow-overlap': true, 'icon-ignore-placement': true, 'icon-size': meSize() }, paint: { 'icon-opacity': ['case', ['==', ['get', 'age'], ''], 1, 0.6] } }); // smaller far out (markers.js ME_SCALE)
  // A place that is not of now says when it was (needs the style's fonts; without them the dot is only paler).
  if (!m.getLayer('eumaps-me-age') && m.getStyle()?.glyphs) {
    const own = m.getStyle().layers.find((l) => l.type === 'symbol' && Array.isArray(l.layout?.['text-font']) && l.layout['text-font'].every((f) => typeof f === 'string'));
    try { m.addLayer({ id: 'eumaps-me-age', type: 'symbol', source: ME_SRC, filter: dot, minzoom: 10, layout: { 'text-field': ['get', 'age'], 'text-font': own ? own.layout['text-font'] : ['Noto Sans Regular'], 'text-size': 12, 'text-offset': [0, 2.1], 'text-allow-overlap': true }, paint: { 'text-color': '#F3E9DC', 'text-halo-color': '#14110E', 'text-halo-width': 1.6 } }); } catch { /* a style without usable fonts */ }
  }
  putFirstAway();
}

/**
 * Names beside the dots, so a place can be told without opening it. The map's own label
 * placement keeps them from piling up: a name is drawn only where it has room, the list's
 * leaders are placed first (and at any zoom), every other result from LABEL_ALL_ZOOM. The
 * open place's name always shows. Needs the style's fonts: on the plain ground used when
 * no map style can load there are none, and the dots stay unnamed.
 */
function ensureLabels() {
  const m = app.map;
  const style = m.getStyle();
  if (!style?.glyphs) return;
  const own = style.layers.find((l) => l.type === 'symbol' && Array.isArray(l.layout?.['text-font']) && l.layout['text-font'].every((f) => typeof f === 'string'));
  const layout = {
    'text-field': ['get', 'name'], 'text-font': own ? own.layout['text-font'] : ['Noto Sans Regular'], 'text-size': 12, 'text-max-width': 9,
    'text-variable-anchor': ['left', 'right', 'top', 'bottom'], 'text-radial-offset': 0.9, 'text-justify': 'auto', 'text-padding': 3,
    'symbol-sort-key': ['get', 'order'],
  };
  // A place closed now is named in grey (markers.js CLOSED_LABEL); names are placed open first (`order` = mapPriority).
  const paint = (color, quietClosed = true) => ({ 'text-color': quietClosed ? ['case', ['==', ['get', 'open'], 2], CLOSED_LABEL, color] : color, 'text-halo-color': '#14110E', 'text-halo-width': 1.6 });
  const named = ['!=', ['get', 'name'], ''];
  const add = (layer) => { if (!m.getLayer(layer.id)) { try { m.addLayer(layer); } catch { /* a style without usable fonts: dots only */ } } };
  // By tier (markers.js TIERS): every name from the street tier; the LABEL_TOP_N leaders (lead ≥ 1) from the
  // district tier; in the city tier only the CITY_LABEL_N first of them (lead 2); further out, none.
  add({ id: LABEL_LAYERS[0], type: 'symbol', source: PLACES_SRC, minzoom: LABEL_ALL_ZOOM, filter: ['all', named, ['==', ['get', 'lead'], 0], ['!=', ['get', 'rank'], 'active']], layout, paint: paint('#CDBFAE') });
  add({ id: LABEL_LAYERS[1], type: 'symbol', source: PLACES_SRC, minzoom: TIERS.district, filter: ['all', named, ['>=', ['get', 'lead'], 1], ['!=', ['get', 'rank'], 'active']], layout, paint: paint('#F3E9DC') });
  add({ id: LABEL_LAYERS[2], type: 'symbol', source: PLACES_SRC, minzoom: PLACES_MIN_ZOOM, maxzoom: TIERS.district, filter: ['all', named, ['==', ['get', 'lead'], 2], ['!=', ['get', 'rank'], 'active']], layout: { ...layout, 'text-size': 11 }, paint: paint('#CDBFAE') });
  // No numbers on the dots, nor on the rows (Jim, 2026-11-23: never asked for).
  add({ id: LABEL_LAYERS[3], type: 'symbol', source: PLACES_SRC, minzoom: PLACES_MIN_ZOOM, filter: ['all', named, ['==', ['get', 'rank'], 'active']], layout: { ...layout, 'text-size': 13, 'text-allow-overlap': true }, paint: paint(ACTIVE_NAME, false) });
}

/** The north button: on show only while the map is turned, pointing where north is. */
function syncNorth() {
  const b = app.map.getBearing();
  const n = $('#north');
  n.hidden = Math.abs(b) < 0.5;
  n.querySelector('.ic').style.transform = `rotate(${-b}deg)`;
}

/**
 * A tap on the map: of the dots under the finger, an OPEN one before a closed one where they touch
 * or overlap, then the nearest, then the list's order (markers.js pickTap — it was the nearest
 * alone, so a closed place lying on an open one took the tap).
 */
function onMapTap(e) {
  const feats = e.features || [];
  if (!feats.length) return;
  const best = feats[pickTap(feats.map((f) => {
    const pt = app.map.project(f.geometry.coordinates);
    return { d: Math.hypot(pt.x - e.point.x, pt.y - e.point.y), open: f.properties.open, order: f.properties.order };
  }))];
  const r = app.results.find((x) => x.place.key === best.properties.key);
  if (r) openPlace(r);
}

/**
 * A tap on a name the MAP draws that is not one of the results (a museum's label on a pizza
 * search, a station, a park): the same place card for it. The results are not touched.
 */
const MAP_LABEL_LAYERS = new Set(['poi', 'place', 'aerodrome_label', 'mountain_peak', 'park']);
function onMapLabelTap(e) {
  const m = app.map;
  if (Date.now() - (app.spotAt || 0) < 900) return; // the finger lifting after a long press is not a tap on a label
  if (m.getZoom() < PLACES_MIN_ZOOM) { exploreTap(e); return; } // further out the map is geography: a name tapped is somewhere to go
  let feats = [];
  try {
    const ours = [PLACES_HIT, ...LABEL_LAYERS, 'eumaps-transit-stops', 'eumaps-saved'].filter((id) => m.getLayer(id));
    if (ours.length && m.queryRenderedFeatures(e.point, { layers: ours }).length) return; // a result: onMapTap has it
    feats = m.queryRenderedFeatures([[e.point.x - 14, e.point.y - 14], [e.point.x + 14, e.point.y + 14]]);
  } catch { return; }
  const own = new Set([PLACES_SRC, ME_SRC, ROUTE_SRC, SPOT_SRC, TRANSIT_SRC]);
  const f = feats.find((x) => !own.has(x.source) && x.layer?.type === 'symbol' && MAP_LABEL_LAYERS.has(x.sourceLayer) && (x.properties?.name || x.properties?.['name:latin']));
  const place = f && placeFromLabel(f, e.lngLat);
  if (!place) return;
  const r = app.results.find((x) => x.place.key === place.key);
  if (r) openPlace(r); else openLoose(app.places.get(place.key) || place);
}

/**
 * EXPLORING (country and world tiers, docs/ZOOM.md): a tap on a name the map draws — a country, a
 * region, a city, a sea, a peak — says what it is and goes to it, one step further in each time
 * (a city: to where its places begin). Only what the map's own tiles carry; nothing is asked of anyone.
 */
function exploreTap(e) {
  const m = app.map;
  let feats = [];
  try {
    if (m.getLayer('eumaps-saved') && m.queryRenderedFeatures(e.point, { layers: ['eumaps-saved'] }).length) return; // a star: onSavedTap has it
    feats = m.queryRenderedFeatures([[e.point.x - 14, e.point.y - 14], [e.point.x + 14, e.point.y + 14]]);
  } catch { return; }
  const own = new Set([PLACES_SRC, ME_SRC, ROUTE_SRC, SPOT_SRC, TRANSIT_SRC, SAVED_SRC, NAV_SRC]);
  // Any name the map draws there — the style's own or one geography or an overlay added (a peak, a sea, a river).
  const f = feats.find((x) => !own.has(x.source) && x.layer?.type === 'symbol' && GEO_LAYERS.has(x.sourceLayer));
  const g = f && geoFromLabel(f, { lang: mapLang(), zoom: m.getZoom(), imperial: units() === 'imperial', at: e.lngLat });
  if (!g) return;
  notify(`${g.name}${g.local ? ` (${g.local})` : ''}: ${g.what}`);
  // A tap on a city, a town or a village goes to where its places begin — and that tap IS the search there
  // (Jim, 2026-11-23: "new cities don't load": the list only followed, from what the device held, and a city
  // never visited holds nothing). One request, from this tap; a country or a region only moves the map.
  if (g.zoom != null && g.zoom >= MIN_ZOOM_FOR_PLACES) app.searchOnArrive = true;
  try { m.flyTo({ center: [g.lon, g.lat], ...(g.zoom != null ? { zoom: g.zoom } : {}), duration: 900 }); } catch { /* a map with no size yet */ }
}

function initControls() {
  const form = $('#search-form');
  const q = $('#q');
  // Enter is an explicit search: what the words need beyond the food already here may be asked for now (once).
  form.addEventListener('submit', (e) => { e.preventDefault(); app.suggest.close(); q.blur(); setQuery(q.value, { push: true }); explicitSearch(); });
  let typing;
  // The places this device already holds, listed while the words are typed (suggest.js; Jim, 2026-12-28): by name, kind
  // or cuisine, at once, and nothing is asked of anyone for them. A press goes to the place; Enter is the search.
  app.suggest = suggestBox({
    input: q, list: $('#suggest'), units,
    find: (text) => {
      const c = app.map?.getCenter(), from = app.me || (c ? { lat: c.lat, lon: c.lng } : null);
      // (What the device holds around is read for the same middle as the search's own look by name: findNamedBeyond.)
      const b = c && searchBounds();
      return suggestPlaces(text, { saved: app.saved, recent: app.recent, places: app.places.values(), around: (b && ensureAround({ lat: (b.north + b.south) / 2, lon: (b.east + b.west) / 2 })) || [], from, kindLabel: (k) => KINDS[k] || '' });
    },
    onGo: (row) => { clearTimeout(typing); goSuggested(row); },
  });
  q.addEventListener('input', () => { $('#clear-q').hidden = !q.value; clearTimeout(typing); typing = setTimeout(() => setQuery(q.value, { push: false }), 350); });
  $('#clear-q').addEventListener('click', () => { q.value = ''; $('#clear-q').hidden = true; app.suggest.close(); setQuery('', { push: true }); q.focus(); });
  $('#locate').addEventListener('click', locate);
  $('#north').addEventListener('click', () => app.map.easeTo({ bearing: 0, duration: 300 }));
  $('#search-area').addEventListener('click', () => { if (searchHere('rigid')) { $('#list-wrap').scrollTop = 0; scheduleGoogle(); } });
  $('#legend-btn').addEventListener('click', toggleLegend);
  $('#layers-btn').addEventListener('click', () => { if ($('#layers').hidden) openLayers(); else closeModals(); });
  initSheetSwipe($('#layers'));
  $('#ranked-btn').addEventListener('click', toggleLegend);
  initGearMenu();
  initDivider();
  initListPull();
  initListHold();
  $('#map-back').addEventListener('click', goBackOnMap);
  initCardGestures($('#sheet'));
  initSheetSwipe($('#settings'));
  initSheetSwipe($('#kinds'));
  $('#filters-btn').addEventListener('click', () => { const f = $('#filters'); const open = f.hidden; closeModals(); if (open) { f.hidden = false; $('#scrim').hidden = false; $('#filters-btn').setAttribute('aria-expanded', 'true'); } });
  $('#filters-close').addEventListener('click', closeModals);
  for (const id of ['#clear-filters', '#filters-clear']) $(id)?.addEventListener('click', clearFilters);
  initSheetSwipe($('#filters'));
  // Filter and sort live in the list's own header. They narrow and reorder the SAME search: the area stays.
  const reorder = () => { app.state.scroll = 0; persist(); applyStateToControls(); runSearch(); $('#list-wrap').scrollTop = 0; };
  for (const b of document.querySelectorAll('.sort-btn')) b.addEventListener('click', () => { app.state.sort = b.dataset.sort; reorder(); });
  $('#open-now').addEventListener('click', () => { app.state.filters.openNow = !app.state.filters.openNow; reorder(); });
  // Getting there: open when I arrive, whose minutes, how many of them, from where — and the one tap that asks a server.
  // Open for a while yet — from now, or from when you get there: one choice, "now:60" / "arr:0" / "" (off).
  $('#open-for').addEventListener('change', (e) => {
    const [from, mins] = (e.target.value || '').split(':');
    app.state.filters.openArrive = from === 'arr';
    app.state.filters.openFor = from ? +mins || 0 : 0;
    reorder();
  });
  $('#within').addEventListener('change', (e) => { app.state.filters.withinMin = +e.target.value || 0; reorder(); });
  // Transit is always offered: where no timetable covers the starting point it says why, and what to do (2026-11-22: it used to vanish).
  for (const b of document.querySelectorAll('#mode-seg .seg-btn')) b.addEventListener('click', () => { if (b.dataset.mode === 'transit' && !transitHere()) noTimetable(); else setMode(b.dataset.mode); });
  $('#from-pill').addEventListener('click', () => setFrom(null));
  $('#real-times').addEventListener('click', realTimes);
  $('#ask-yes').addEventListener('click', () => answerAsk(true));
  $('#ask-no').addEventListener('click', () => answerAsk(false));
  $('#ask-alt')?.addEventListener('click', () => answerAsk('alt'));
  $('#ask').addEventListener('click', (e) => { if (e.target === $('#ask')) answerAsk(false); });
  const kf = $('#kind-filters');
  for (const g of KIND_GROUPS) {
    const row = el('div', { class: 'filter-row' }, el('span', { class: 'filter-label' }, g.label));
    for (const k of g.kinds) row.append(el('label', { class: 'check' }, el('input', { type: 'checkbox', dataset: { kind: k } }), kindDot(k), el('span', {}, KINDS[k])));
    kf.append(row);
  }
  $('#filters').addEventListener('change', (e) => {
    const t = e.target;
    if (t.dataset.filter) app.state.filters[t.dataset.filter] = t.checked;
    else if (t.dataset.diet) { const s = new Set(app.state.filters.diets); t.checked ? s.add(t.dataset.diet) : s.delete(t.dataset.diet); app.state.filters.diets = [...s]; }
    else if (t.dataset.kind) { const s = new Set(app.state.filters.kinds); t.checked ? s.add(t.dataset.kind) : s.delete(t.dataset.kind); app.state.filters.kinds = [...s]; }
    else if (t.dataset.cat) { const s = new Set(app.state.filters.cats || []); t.checked ? s.add(t.dataset.cat) : s.delete(t.dataset.cat); app.state.filters.cats = [...s]; }
    else return;
    persist(); applyStateToControls(); runSearch();
  });
  $('#list-wrap').addEventListener('scroll', () => { clearTimeout(app.scrollTimer); app.scrollTimer = setTimeout(() => { app.state.scroll = $('#list-wrap').scrollTop; persist(); }, 250); }, { passive: true });
  $('#scrim').addEventListener('click', closeModals);
  // Escape closes what is open, as Back does — but never wipes the words typed (that step is Back's alone).
  document.addEventListener('keydown', (e) => { if (e.key === 'Escape') backOnce({ keepSearch: true }); });
  document.addEventListener('pointerdown', (e) => { if (!$('#legend').hidden && !e.target.closest('#legend, #legend-btn, #ranked-btn')) closeLegend(); });
  // In the Android app every outside link (Google Maps, a website, a phone number) is the phone's to open.
  document.addEventListener('click', (e) => {
    const a = e.target.closest?.('a[href]');
    if (!a || !IN_ANDROID_APP) return;
    const u = new URL(a.href, location.href);
    if (u.origin === location.origin) return;
    e.preventDefault();
    openExternal(u.href);
  });
  // Back in front, or back online: a map that went blank meanwhile is mended now (mapHealth).
  document.addEventListener('visibilitychange', () => {
    if (document.hidden) { app.hiddenAt = Date.now(); return; }
    // The web page back after a long while: where you are now (the app does this itself, from onResume).
    if (!IN_ANDROID_APP && app.hiddenAt && Date.now() - app.hiddenAt > AWAY_RECENTRE_MS) locateQuietly();
    clearTimeout(app.mapRetryTimer); app.mapRetryTimer = 0; app.mapRetryWait = 0;
    // A WebView brought back may show an empty canvas until something is drawn: draw now.
    try { resizeMap(); app.map?.triggerRepaint(); } catch { /* no map yet */ }
    setTimeout(mapHealth, 400);
  });
  window.addEventListener('online', () => { clearTimeout(app.mapRetryTimer); app.mapRetryTimer = 0; app.mapRetryWait = 0; mapHealth(); });
  // The location dot keeps moving only while the page is in front.
  document.addEventListener('visibilitychange', () => {
    if (document.hidden) { if (app.me) app.me.sure = false; if (app.watchId != null) { navigator.geolocation.clearWatch(app.watchId); app.watchId = null; app.watching = true; } }
    else if (app.watching && app.watchId == null) app.watchId = navigator.geolocation.watchPosition(setMe, () => {}, { enableHighAccuracy: true, maximumAge: 10000 });
  });
}

/** The header's walk | bike | transit shows the way chosen. */
function syncModeSeg() { for (const b of document.querySelectorAll('#mode-seg .seg-btn')) { const on = b.dataset.mode === travelMode(); b.classList.toggle('is-on', on); b.setAttribute('aria-pressed', String(on)); } }

function applyStateToControls() {
  const s = app.state;
  if ($('#q').value !== s.query) $('#q').value = s.query;
  $('#clear-q').hidden = !s.query;
  // Recommended or Nearest, with a search or without — one rule (search.js THE ORDER), said in a few words under the header.
  for (const b of document.querySelectorAll('.sort-btn')) { b.classList.toggle('is-on', b.dataset.sort === s.sort); b.setAttribute('aria-pressed', String(b.dataset.sort === s.sort)); }
  syncOrderWords();
  renderCatFilters($('#cat-filters'), { cats: app.cats, on: s.filters.cats || [], onEdit: (c) => openCatEditor(c), onNew: () => openCatEditor(null) });
  for (const i of document.querySelectorAll('#filters input[data-filter]')) i.checked = !!s.filters[i.dataset.filter];
  for (const i of document.querySelectorAll('#filters input[data-diet]')) i.checked = s.filters.diets.includes(i.dataset.diet);
  for (const i of document.querySelectorAll('#filters input[data-kind]')) i.checked = s.filters.kinds.includes(i.dataset.kind);
  const on = $('#open-now');
  on.classList.toggle('is-on', !!s.filters.openNow); on.setAttribute('aria-pressed', String(!!s.filters.openNow));
  // The Filters pill counts what is set inside it; Open now has its own pill beside it.
  const of = $('#open-for');
  const ofv = s.filters.openArrive ? `arr:${s.filters.openFor || 0}` : s.filters.openFor ? `now:${s.filters.openFor}` : '';
  of.value = [...of.options].some((o) => o.value === ofv) ? ofv : '';
  of.classList.toggle('is-on', !!of.value);
  const within = $('#within');
  within.value = String(s.filters.withinMin || 0); within.classList.toggle('is-on', !!s.filters.withinMin);
  syncModeSeg();
  // "By transit" works where a timetable on this device covers where the minutes are measured from; elsewhere it
  // stays on show, ghosted — a tap says why and offers the timetable (never hidden: feedback_sleek_until_asked "ghost, don't hide").
  const tb = $('#mode-seg [data-mode="transit"]');
  if (tb) { const can = transitHere(); tb.hidden = false; tb.classList.toggle('is-ghost', !can); tb.title = can ? 'Minutes by public transport, from the timetable on this device' : 'No timetable for this city is on this device. Tap for what to do'; }
  $('#from-pill').hidden = !app.from;
  $('#from-name').textContent = app.from ? `From ${app.from.name}` : '';
  // The Filters pill counts EVERY filter that is on (2026-11-22) — the header's own pills too: they scroll out
  // of sight, and a filter narrowing the list unseen is the fault this count is for.
  const n = activeFilterNames().length;
  const fb = $('#filters-btn');
  fb.classList.toggle('is-on', n > 0); fb.classList.toggle('has-count', n > 0); fb.dataset.count = n;
  fb.setAttribute('aria-label', n ? `Filters, ${n} on` : 'Filters');
  const fc = $('#filters-clear'); if (fc) fc.hidden = !n;
}

/** The filters that are on, by the names their controls carry (plain.js). */
function activeFilterNames() {
  return filterNames(app.state.filters, { kindName: (k) => KINDS[k] || k, catName: (id) => app.cats.find((c) => c.id === id)?.name || null });
}

/** "Clear filters": every filter off at once — with the way back. The search, the area and the order stay. */
function clearFilters() {
  const was = JSON.parse(JSON.stringify(app.state.filters));
  const put = (f) => { app.state.filters = f; app.state.scroll = 0; persist(); applyStateToControls(); app.listSig = ''; runSearch(); $('#list-wrap').scrollTop = 0; };
  put(clearedFilters());
  notify('Filters cleared.', () => put(was));
}

/** Under the list's header while any filter is on: how many places pass, which filters, and the way out. */
function syncFilterLine() {
  const line = $('#filter-line');
  if (!line) return;
  const text = filterLine({ shown: app.results.length, total: app.unfiltered, names: app.filterNames || [] });
  line.hidden = !text;
  const w = $('#filter-words');
  if (w.textContent !== text) w.textContent = text;
}

/** Does a timetable on this device cover where the minutes are measured from? */
function transitHere() { return !!app.travel?.cityAt(app.originUsed || app.from || (app.map ? { lat: app.map.getCenter().lat, lon: app.map.getCenter().lng } : null)); }
function noTimetable() {
  if (!app.chips) return;
  app.chips.offer('No timetable for this city is on this device, so minutes by public transport cannot be shown here.', () => openSettings({ focus: 'timetables' }), 'Get one');
}

function persist(opts) {
  if (opts?.push) app.searchPushes = (app.searchPushes || 0) + 1; // a search to step back to (backOnce)
  writeState(app.state, opts);
  // The map's last view, kept apart from the URL: a start with a bare URL returns to it.
  if (app.state.view) { try { localStorage.setItem(LAST_VIEW_KEY, JSON.stringify(app.state.view)); } catch { /* storage may be blocked */ } }
}
const LAST_VIEW_KEY = 'eumaps.lastView';
function lastView() {
  try { const v = JSON.parse(localStorage.getItem(LAST_VIEW_KEY) || 'null'); return v && isFinite(v.lat) && isFinite(v.lon) && isFinite(v.zoom) ? { lat: v.lat, lon: v.lon, zoom: v.zoom } : null; } catch { return null; }
}

// ── the bar between map and list: drag to size the map, tap to hide or show it ────
const MAP_HEIGHT_KEY = 'eumaps.mapHeight';
const MAP_OPEN_KEY = 'eumaps.mapHeightOpen';
const BAR_H = 28; // the bar between map and list, while the list is out
function initDivider() {
  const d = $('#divider'), w = $('#map-wrap'), main = $('.main'), appEl = $('#app');
  let startY = 0, startH = 0, moved = false, pointer = null;
  // The whole height is the map's to take: the list can be put away entirely, and then the bar
  // between them is all that is left of it — a bar at the bottom, the same whatever the list held.
  const maxH = () => Math.max(0, main.clientHeight - BAR_H);
  const read = (k) => { try { const v = localStorage.getItem(k); return v == null ? null : +v; } catch { return null; } };
  const keep = (k, v) => { try { localStorage.setItem(k, String(Math.round(v))); } catch { /* storage may be blocked */ } };
  const isClosed = () => appEl.classList.contains('list-closed');
  // Only the window onto the map changes (styles.css .map): nothing to redraw, nothing to re-centre.
  const setH = (h) => {
    const closed = h >= maxH() - 1 && maxH() > 0;
    appEl.classList.toggle('list-closed', closed);
    w.style.height = closed ? `${Math.max(0, main.clientHeight - d.offsetHeight)}px` : `${h}px`;
    w.classList.toggle('is-collapsed', h < 8);
    syncBar();
  };
  const height = () => (isClosed() ? maxH() : w.style.height ? parseFloat(w.style.height) : w.getBoundingClientRect().height);
  // Released near an end, it goes to the end; anywhere else it stays exactly where it was let go.
  // `exact`: a height the app puts back (where the list stood before a card) is not snapped again.
  const settle = (h, { remember = true, exact = false } = {}) => {
    const snapped = exact ? Math.max(0, Math.min(maxH(), h)) : h < 40 ? 0 : h > maxH() - 40 ? maxH() : h;
    w.classList.remove('is-dragging');
    setH(snapped);
    if (remember) {
      keep(MAP_HEIGHT_KEY, snapped);
      if (snapped > 0 && snapped < maxH()) keep(MAP_OPEN_KEY, snapped);
    }
    syncBar();
    return snapped;
  };
  const openH = () => Math.max(48, Math.min(maxH() - 160, read(MAP_OPEN_KEY) || Math.round(main.clientHeight * 0.38))); // (a short screen: still a window onto the map, never below the fold)
  d.addEventListener('pointerdown', (e) => { pointer = e.pointerId; try { d.setPointerCapture(pointer); } catch { /* a pointer the browser does not track */ } startY = e.clientY; startH = height(); moved = false; w.classList.add('is-dragging'); e.preventDefault(); });
  d.addEventListener('pointermove', (e) => {
    if (e.pointerId !== pointer) return;
    const dy = e.clientY - startY;
    if (!moved && Math.abs(dy) > 3) moved = true;
    if (moved) setH(Math.max(0, Math.min(maxH(), startH + dy)));
  });
  const end = (e) => {
    if (e.pointerId !== pointer) return;
    pointer = null;
    const h = height();
    if (moved) settle(h);
    else if (isClosed() || h < 8) settle(openH()); // a tap on the bar at the bottom brings the list back; on a folded map, the map
    // A tap with both on show does NOT hide the map any more (2026-11-22: a stray touch on a 28 px bar took the
    // whole map away). The bar is for dragging; said once, where the finger is.
    else { settle(h, { remember: false, exact: true }); if (!app.barHinted) { app.barHinted = true; notify('Drag this bar up or down to size the map.'); } }
  };
  d.addEventListener('pointerup', end);
  d.addEventListener('pointercancel', end);
  // The screen changed size: the window keeps to the room there is, and a list put away stays away.
  const fit = () => { if (!stackedLayout()) { appEl.classList.remove('list-closed'); return; } if (isClosed()) setH(maxH()); else if (w.style.height && parseFloat(w.style.height) > maxH()) setH(maxH()); };
  const saved = read(MAP_HEIGHT_KEY);
  if (saved != null && stackedLayout()) setH(Math.min(saved, maxH()));
  app.divider = { setH, settle, maxH, height, openH, isClosed, fit, wrap: w };
  $('#close-list').addEventListener('click', () => { settle(maxH()); });
  syncBar();
}

/** Side by side (a wide screen) there is no bar, no "down", and nothing to put away. */
function stackedLayout() { return matchMedia('(max-width: 899px)').matches; }

/** The bar at the bottom says what it holds back. */
function syncBar() {
  const closed = $('#app').classList.contains('list-closed');
  // The map folded away (a tap on this bar does it): the bar says so, and a tap brings it back — a map
  // gone with no word of where it went read as the map disappearing.
  const folded = !closed && $('#map-wrap').classList.contains('is-collapsed');
  $('#divider').classList.toggle('map-folded', folded);
  $('#bar-label').textContent = closed ? 'List' : folded ? 'Show the map' : 'List';
  $('#divider').setAttribute('aria-label', closed ? 'Show the list' : folded ? 'Show the map' : 'Map size: drag up or down');
}

/**
 * At the top of the list, a pull down brings the LIST down (the map grows under the finger),
 * exactly as dragging the bar above it would; a flick sends it all the way. Further down the
 * list, the same gesture scrolls it as ever. Nothing is searched again: only the sizes change.
 */
function initListPull() {
  const wrap = $('#list-wrap');
  let startY = 0, startH = 0, pointer = null, captured = false, samples = [];
  // At its top the downward pull is ours and the browser keeps the upward scroll (see initSheetSwipe).
  const arm = () => { wrap.style.touchAction = wrap.scrollTop <= 0 ? 'pan-down' : 'pan-y'; };
  wrap.addEventListener('scroll', arm, { passive: true });
  arm();
  wrap.addEventListener('pointerdown', (e) => {
    if (e.pointerType === 'mouse' || !stackedLayout() || wrap.scrollTop > 0) return;
    pointer = e.pointerId; startY = e.clientY; startH = app.divider.height(); captured = false; samples = [[performance.now(), e.clientY]];
  });
  wrap.addEventListener('pointermove', (e) => {
    if (e.pointerId !== pointer) return;
    const d = e.clientY - startY;
    if (!captured) {
      if (Math.abs(d) < 8) return;
      if (d < 0 || wrap.scrollTop > 0) { pointer = null; return; } // that is the list scrolling
      captured = true;
      try { wrap.setPointerCapture(pointer); } catch { /* a pointer the browser does not track */ }
      app.divider.wrap.classList.add('is-dragging');
    }
    samples.push([performance.now(), e.clientY]);
    if (samples.length > 6) samples.shift();
    app.divider.setH(Math.max(startH, Math.min(app.divider.maxH(), startH + d)));
  });
  const end = (e) => {
    if (e.pointerId !== pointer) return;
    pointer = null;
    if (!captured) return;
    captured = false;
    try { wrap.releasePointerCapture(e.pointerId); } catch { /* already released */ }
    const swallow = (ev) => { ev.stopPropagation(); ev.preventDefault(); }; // the pull must not also open the row under it
    wrap.addEventListener('click', swallow, { capture: true, once: true });
    setTimeout(() => wrap.removeEventListener('click', swallow, { capture: true }), 60);
    const [t0, y0] = samples[0], [t1, y1] = samples[samples.length - 1];
    const speed = (y1 - y0) / Math.max(1, t1 - t0);
    app.divider.settle(e.type !== 'pointercancel' && speed > 0.6 ? app.divider.maxH() : app.divider.height());
  };
  wrap.addEventListener('pointerup', end);
  wrap.addEventListener('pointercancel', end);
}

/**
 * The place card's gestures. The card stands in the list's place, so it moves as the list does:
 * a pull on its head (or on its details, once they are scrolled to their top) moves the bar
 * between map and card under the finger — up for more of the card, down for more of the map.
 * Let go and it stays there (or goes to an end when let go near one, or flicked); pulled all the
 * way down the card is put away and the list waits as the bar at the bottom. Nothing is redrawn
 * while the finger moves: only the window onto the map changes, so nothing jumps.
 */
function initCardGestures(card) {
  let startY = 0, startH = 0, pointer = null, captured = false, scroller = null, samples = [];
  const arm = () => { for (const b of card.querySelectorAll('.sheet-body')) b.style.touchAction = b.scrollTop <= 0 ? 'pan-down' : 'pan-y'; };
  card.addEventListener('scroll', arm, { capture: true, passive: true });
  new MutationObserver(arm).observe(card, { childList: true, attributes: true, attributeFilter: ['hidden', 'class'] });
  card.addEventListener('pointerdown', (e) => {
    if (!stackedLayout()) return;
    if (e.pointerType === 'mouse' && e.target.closest('.sheet-body')) return; // a mouse selects text in the details
    if (e.target.closest('input, select, textarea')) return;
    pointer = e.pointerId; startY = e.clientY; startH = app.divider.height(); captured = false; samples = [[performance.now(), e.clientY]];
    scroller = e.target.closest('.sheet-body');
  });
  card.addEventListener('pointermove', (e) => {
    if (e.pointerId !== pointer) return;
    const d = e.clientY - startY;
    if (!captured) {
      if (Math.abs(d) < 6) return;
      if (scroller && (d < 0 || scroller.scrollTop > 0)) { pointer = null; return; } // the details scrolling
      captured = true;
      try { card.setPointerCapture(pointer); } catch { /* a pointer the browser does not track */ }
      card.classList.add('is-held');
      app.divider.wrap.classList.add('is-dragging');
    }
    samples.push([performance.now(), e.clientY]);
    if (samples.length > 6) samples.shift();
    app.divider.setH(Math.max(0, Math.min(app.divider.maxH(), startH + d)));
  });
  const end = (e) => {
    if (e.pointerId !== pointer) return;
    pointer = null;
    if (!captured) return;
    captured = false;
    try { card.releasePointerCapture(e.pointerId); } catch { /* already released */ }
    card.classList.remove('is-held');
    const swallow = (ev) => { ev.stopPropagation(); ev.preventDefault(); };
    card.addEventListener('click', swallow, { capture: true, once: true });
    setTimeout(() => card.removeEventListener('click', swallow, { capture: true }), 60);
    const [t0, y0] = samples[0], [t1, y1] = samples[samples.length - 1];
    const speed = (y1 - y0) / Math.max(1, t1 - t0); // px per ms, downward positive
    const main = $('.main').clientHeight;
    let h = app.divider.height();
    if (e.type === 'pointercancel') h = startH;
    else if (speed > 0.6) h = app.divider.maxH();                         // flicked down: all the way
    else if (speed < -0.6) h = Math.min(h, Math.round(main * CARD_FULL_SHARE)); // flicked up: the card's details in full
    const got = app.divider.settle(h, { remember: false });
    app.paneBeforeCard = null; // where the card was put by hand is where it stays
    if (got >= app.divider.maxH() && app.openKey) closePlace();
    else syncCardFull();
  };
  card.addEventListener('pointerup', end);
  card.addEventListener('pointercancel', end);
  // A tap on the name or the line under it opens and closes the details (not while selecting text).
  card.addEventListener('click', (e) => { if (e.target.closest('.card-text') && !window.getSelection()?.toString()) setCardFull(!app.cardFull); });
}

/**
 * Swipe a bottom sheet down to close it. It follows the finger from anywhere on it: the
 * grabber and head always, the body whenever it is scrolled to its top (a body scrolled
 * further scrolls, as a list should). Let go past a quarter of its height, or with a flick,
 * and it leaves; otherwise it springs back. Pulling up stretches it a little and lets go.
 */
function initSheetSwipe(panel) {
  let startY = 0, dy = 0, pointer = null, captured = false, scroller = null;
  let samples = []; // [time, y] of the last moments, for the speed at release
  const scrim = $('#scrim');
  // At its top, a downward pull on the body is ours (the sheet moves); the browser keeps
  // only the upward scroll. Further down, the body scrolls both ways. Set ahead of the touch:
  // the browser reads touch-action when the finger lands.
  const arm = () => { for (const b of panel.querySelectorAll('.sheet-body')) b.style.touchAction = b.scrollTop <= 0 ? 'pan-down' : 'pan-y'; };
  panel.addEventListener('scroll', arm, { capture: true, passive: true });
  new MutationObserver(arm).observe(panel, { childList: true, attributes: true, attributeFilter: ['hidden'] });
  const place = (y) => {
    panel.style.transform = y ? `translateY(${y}px)` : '';
    scrim.style.opacity = y > 0 ? String(Math.max(0.15, 1 - y / Math.max(1, panel.getBoundingClientRect().height))) : '';
  };
  panel.addEventListener('pointerdown', (e) => {
    if (e.pointerType === 'mouse' && e.target.closest('.sheet-body')) return; // a mouse selects text in the body
    if (e.target.closest('input, select, textarea')) return;
    pointer = e.pointerId; startY = e.clientY; dy = 0; captured = false; samples = [[performance.now(), e.clientY]];
    scroller = e.target.closest('.sheet-body');
    panel.classList.remove('is-settling');
  });
  panel.addEventListener('pointermove', (e) => {
    if (e.pointerId !== pointer) return;
    const d = e.clientY - startY;
    if (!captured) {
      if (Math.abs(d) < 5) return;
      if (scroller && (d < 0 || scroller.scrollTop > 0)) { pointer = null; return; } // that is the body scrolling
      captured = true;
      try { panel.setPointerCapture(pointer); } catch { /* a pointer the browser does not track */ }
      panel.classList.add('is-held');
    }
    samples.push([performance.now(), e.clientY]);
    if (samples.length > 6) samples.shift();
    dy = d;
    place(d >= 0 ? d : -Math.sqrt(-d) * 2); // up: a short stretch that gives less the further it goes
  });
  const end = (e) => {
    if (e.pointerId !== pointer) return;
    pointer = null;
    if (!captured) return;
    captured = false;
    try { panel.releasePointerCapture(e.pointerId); } catch { /* already released */ }
    panel.classList.remove('is-held');
    // A tap on a button that became a drag must not also press the button.
    const swallow = (ev) => { ev.stopPropagation(); ev.preventDefault(); };
    panel.addEventListener('click', swallow, { capture: true, once: true });
    setTimeout(() => panel.removeEventListener('click', swallow, { capture: true }), 60);
    const [t0, y0] = samples[0], [t1, y1] = samples[samples.length - 1];
    const speed = (y1 - y0) / Math.max(1, t1 - t0); // px per ms, downward positive, over the last moments
    const h = panel.getBoundingClientRect().height;
    panel.classList.add('is-settling');
    scrim.classList.add('is-settling');
    if (e.type !== 'pointercancel' && dy > 0 && (dy > h * 0.25 || speed > 0.45)) {
      place(h);
      setTimeout(() => { closeModals(); place(0); panel.classList.remove('is-settling'); scrim.classList.remove('is-settling'); }, 180);
    } else {
      place(0);
      setTimeout(() => { panel.classList.remove('is-settling'); scrim.classList.remove('is-settling'); }, 200);
    }
  };
  panel.addEventListener('pointerup', end);
  panel.addEventListener('pointercancel', end);
}

// ── map movement → Overpass ───────────────────────────────────────────────
function currentBounds() {
  const r = windowRect();
  if (!(r.width > 0 && r.height > 0)) { const b = app.map.getBounds(); return { south: b.getSouth(), west: b.getWest(), north: b.getNorth(), east: b.getEast() }; }
  const pts = [[0, r.top], [r.width, r.top], [0, r.bottom], [r.width, r.bottom]].map((pt) => app.map.unproject(pt));
  const lats = pts.map((x) => x.lat), lons = pts.map((x) => x.lng);
  return { south: Math.min(...lats), north: Math.max(...lats), west: Math.min(...lons), east: Math.max(...lons) };
}

function currentView() { return { bounds: currentBounds(), zoom: app.map.getZoom() }; }

/** The area the list answers for: the one searched; before any search, around the view (area.js). */
function searchBounds() { return app.session.area || aroundArea(currentBounds()); }

/**
 * AN EXPLICIT SEARCH where the map is now — the only thing that sets (or moves) the area
 * the results come from. 'around' is the ordinary, generous search: round, the view and a margin
 * beyond it, and further where that finds too little (reachFurther). 'rigid' is "Search this area": the view exactly. Returns false when the map is
 * too far out to search.
 */
function searchHere(mode = 'around', { deviceOnly = false } = {}) {
  if (!app.map) return false;
  if (app.map.getZoom() < MIN_ZOOM_FOR_PLACES) {
    // Never only "zoom in" (2026-11-22): what to do, with the one tap that does it.
    setStatus(app.state.query.trim() ? 'The map is too far out to look for that. Is it a town or an address? The list below takes you there, or zoom in to a city.' : 'The map is too far out to list places. Type a town in the search box, zoom in to a city, or use your location.', false, [{ label: 'Use my location', act: 'locate', onClick: locate }]);
    app.listSig = ''; // the list's own words follow
    return false;
  }
  app.session.searchAt(currentView(), mode);
  app.areaSettled = false;
  app.areaDeviceOnly = false; // this one asks for what the device lacks
  syncOffer();
  absorbMapPlaces();
  runSearch();
  clearTimeout(app.loadTimer);
  app.loadTimer = setTimeout(() => loadView({ deviceOnly }), LOAD_QUIET_MS);
  return true;
}

/**
 * "Search this area" is on show only while there IS a search (words typed) and the map stands away
 * from where it was made: never when nothing was searched (Jim, 2026-12-28). With nothing searched the
 * list simply follows the map, and the places of ground this device lacks come by themselves (followHere).
 */
function syncOffer(self = false) {
  $('#search-area').hidden = !(app.state.query.trim() && (self ? app.session.offer : app.session.offerNow) && app.map.getZoom() >= MIN_ZOOM_FOR_PLACES);
}

/**
 * Nothing searched, and the map was taken somewhere else: the list follows it — what is around
 * there, at once from what this device holds (the cache, a baked layer, the map's own tiles). Ground
 * it does not hold is then asked for by itself, once the map has rested there (loadView, FOLLOW_REST_MS;
 * Jim, 2026-12-28: "Why can't filters work in a new city?" — the map's own tiles carry names and kinds
 * only, no hours and no cuisines, so Open now had nothing to go by until a search was made there).
 * One request for the tiles missing, never again for ground once held, however old (its refresh is a
 * person's search); a live load still under way is left to finish first.
 */
function followHere() {
  if (!app.map || app.map.getZoom() < MIN_ZOOM_FOR_PLACES) return false;
  app.session.searchAt(currentView(), 'rigid'); // the list is what the map shows
  app.areaSettled = false;
  syncOffer();
  absorbMapPlaces();
  runSearch();
  clearTimeout(app.loadTimer);
  if (!app.liveInFlight) app.loadTimer = setTimeout(() => loadView({ deviceOnly: true }), LOAD_QUIET_MS);
  return true;
}

/**
 * The map moved, was zoomed, turned or RESIZED (the list raised or lowered, the keyboard —
 * MapLibre reports those as a move too). The view is remembered. The results are NOT
 * touched: no search, no re-rank, no load — looking around must never cost the list. All a
 * move can do is raise the offer to search where the map now is. The two exceptions are a
 * start (there are no results yet to protect) and the app itself taking the map somewhere
 * to search there (the location button, a link).
 */
const LOAD_QUIET_MS = 150;
const FOLLOW_REST_MS = 1500; // nothing searched: how long the map rests on ground the device has never held before its places are asked for
const START_NOTE = 'Zoom in to a city (a tap on its name goes there), or tap the location button for where you are.';
const EXPLORE_NOTE = 'Places show from city zoom in. Out here, tap a city or a country to go there.';
/**
 * Crossing into, or back out of, the tiers where no place is drawn (docs/ZOOM.md): the dots have
 * gone because of the zoom, and the map's line says so once — unless it is saying something else.
 */
function syncTier() {
  const far = app.map.getZoom() < PLACES_MIN_ZOOM;
  if (far === app.farTier) return;
  app.farTier = far;
  const now = $('#status').textContent;
  if (far && app.results.length && !now) setStatus(EXPLORE_NOTE);
  else if (!far && now === EXPLORE_NOTE) setStatus('');
}
function onMoveEnd() {
  syncTier();
  const c = app.map.getCenter();
  app.state.view = { lat: c.lat, lon: c.lng, zoom: app.map.getZoom() };
  persist();
  if (app.searchOnArrive || !app.session.area) {
    if (app.map.getZoom() >= MIN_ZOOM_FOR_PLACES) { app.searchOnArrive = false; searchHere('around'); scheduleGoogle(); }
    else if (!app.places.size) setStatus(START_NOTE);
    return;
  }
  app.session.viewChanged(currentView());
  // Nothing searched: the list follows the map once a PERSON has really moved it (a nudge leaves it
  // be; the app bringing a place or a route into view is not looking elsewhere).
  const self = app.selfMove; app.selfMove = false;
  if (!app.state.query.trim() && app.session.offer && !self) { followHere(); return; }
  syncOffer(self); // a person's own zoom or pan offers it at once; the app bringing a place into view, only once it is far
}

/**
 * TOO FEW GOOD ANSWERS AROUND HERE: the search reaches further by itself, once, within reason
 * (area.js WIDEN; Jim, 2026-12-17). Good = it is or says what was searched, with the filters on; for food, fewer than three, beyond food, none.
 * `ask` = this came of an explicit search, so ground the device lacks may be asked for — one more
 * request, after the first has ended; typing only looks at what the device holds.
 */
function reachFurther(ask) {
  if (!app.state.query.trim() || !app.areaSettled || app.liveInFlight || app.askPending || app.session.mode !== 'around') return;
  // A NAME: the one place meant is enough, here or just beyond; a town that shares the word is not it.
  // Food: a few to choose between. A pharmacy, a station, a cash machine: one near is what was wanted.
  if (app.namedHere || app.nearName?.hits.some((h) => !h.saved)) return;
  const enough = generalNeed(false)?.kinds?.size ? 1 : ENOUGH;
  const named = app.parsed.unknown.length > 0 && !!typedName();
  if (!named && (app.results.filter((r) => r.tier === TIER.ANSWER).length >= enough || app.goto?.length)) return;
  if (!app.session.widen()) return;
  app.areaSettled = false;
  runSearch();
  loadView({ deviceOnly: !ask });
}

/** Baked places say their age only once it matters (the date is always in Settings). */
function bakedNote(baked) {
  if (!baked) return '';
  const days = Math.round((Date.now() - new Date(baked).getTime()) / 86400000);
  return days > 60 ? `Places as of ${baked}: newer openings may be missing` : '';
}

/** The map has rested on ground this device has never held, with nothing searched: its places are asked for, once. */
function askRested() {
  app.askPending = false;
  if ($('#q').value.trim() || app.liveInFlight || app.map.getZoom() < MIN_ZOOM_FOR_PLACES) return; // being typed over, or zoomed out: nothing is asked
  if (app.map.isMoving()) { app.askPending = true; app.loadTimer = setTimeout(askRested, FOLLOW_REST_MS); return; }
  loadView({ following: true });
}

/** Load the places of the searched area (never of wherever the map has wandered since). `following`: no person asked, the map rested there. */
async function loadView({ deviceOnly = false, following = false } = {}) {
  clearTimeout(app.loadTimer); // (a load waiting its moment is overtaken by this one)
  app.loadCtrl?.abort();
  app.askPending = false;
  if (!app.session.area) return;
  const bounds = app.session.area;
  const c = { lat: (bounds.north + bounds.south) / 2, lng: (bounds.east + bounds.west) / 2 };
  const tiles = tilesForBounds(bounds);
  const token = ++app.loadToken;
  const ctrl = new AbortController();
  app.loadCtrl = ctrl;
  if (!deviceOnly) setStatus(tiles.length > MAX_TILES_PER_VIEW ? `Large area: the ${MAX_TILES_PER_VIEW} nearest tiles load; zoom in for everything` : thinCount() ? 'Loading details from OpenStreetMap…' : 'Loading places from OpenStreetMap…');
  app.liveInFlight = !deviceOnly;
  app.overpass.areaCodes(c.lat, c.lng, { deviceOnly: deviceOnly || following }).then((codes) => { if (token === app.loadToken) { onArea(codes); runSearch(); } });
  try {
    const res = await app.overpass.loadBounds(bounds, {
      signal: ctrl.signal,
      deviceOnly,
      heldIsEnough: following || (deviceOnly && !app.state.query.trim()),
      // What this search needs beyond food — the kinds asked for, a name — rides in the same one request.
      need: generalNeed(!deviceOnly),
      onPartial: ({ elements, general, pending, oldest }) => {
        if (token !== app.loadToken) return;
        absorbElements(general?.length ? [...elements, ...general] : elements);
        if (!deviceOnly) setStatus(pending ? `${app.places.size} places · loading details for ${pending} more tile${pending > 1 ? 's' : ''}…` : '');
        runSearch();
      },
    });
    if (token !== app.loadToken) return;
    app.liveInFlight = false;
    absorbElements(res.general?.length ? [...res.elements, ...res.general] : res.elements);
    const age = res.oldest ? Math.round((Date.now() - res.oldest) / 3600000) : null;
    // From the device alone, and ground is missing: an explicit search asks for it; with nothing searched it comes by itself (below).
    app.areaDeviceOnly = deviceOnly && res.missing > 0;
    const rest = app.askPending = app.areaDeviceOnly && !app.state.query.trim();
    if (!deviceOnly) setStatus(res.truncated ? 'Large area: the nearest part is loaded. Zoom in, or search again for more.' : bakedNote(res.baked) || (age != null && age > 24 ? `From cache (${Math.round(age / 24)} d old)` : ''));
    app.baked = res.baked || null;
    app.liveHere = !!res.live; // some of this ground came live (not from a baked layer): it can be kept
    app.areaSettled = !app.areaDeviceOnly; // from here the results change only when a person asks (the map's own tiles keep adding while ground is missing)
    syncOffer();
    runSearch();
    app.pendingPlace = null; // everything for this view is here: a place from the URL that is not among it is gone
    scheduleGoogle();
    if (!deviceOnly) app.around = null; // more of the ground around is on this device now
    reachFurther(!deviceOnly);
    bringNamed();
    // Nothing searched (the list follows the map): what this ground lacks is asked for once the map has rested here —
    // and a load that ended while the map had gone on is followed by a look at where it is now.
    if (rest) { clearTimeout(app.loadTimer); app.loadTimer = setTimeout(askRested, FOLLOW_REST_MS); }
    else if (!deviceOnly && !app.state.query.trim() && app.session.area !== bounds) loadView({ deviceOnly: true });
  } catch (e) {
    if (token === app.loadToken || e?.name === 'AbortError') app.liveInFlight = false;
    if (token !== app.loadToken || e?.name === 'AbortError') return;
    // Say exactly what happened (overpass.js LiveError): no network / a server's limit and how long
    // it wants / busy / unreachable — and offer the next server while one has not been asked.
    // Not an error when the map already gave the places: only cuisines, hours and diets are missing.
    const { text, another } = liveMessage(e, { another: e instanceof LiveError && e.kind !== 'offline' && app.overpass.available().length > 0, restS: app.overpass.waitSeconds() });
    setStatus(`${thinCount() ? 'Places from the map · details: ' : ''}${text}`, !thinCount(), another ? [{ label: 'Try another server', act: 'another', onClick: loadView }] : []);
  }
}

/** Thin places from the map's vector tiles that OSM has not filled in yet. Returns how many were new. */
function absorbMapPlaces() {
  if (!app.map || app.map.getZoom() < MIN_ZOOM_FOR_PLACES) return 0;
  let added = 0;
  const sources = Object.entries(app.map.getStyle()?.sources || {}).filter(([, s]) => s.type === 'vector').map(([id]) => id);
  for (const id of sources) {
    let feats = [];
    try { feats = app.map.querySourceFeatures(id, { sourceLayer: 'poi' }); } catch { continue; }
    for (const f of feats) {
      const p = placeFromTile(f);
      if (!p || app.places.has(p.key)) continue;
      app.places.set(p.key, p);
      added++;
    }
  }
  return added;
}

/** While most places are from the map alone, say why hours and cuisines can't help yet. */
function thinNote() {
  return thinCount() > app.places.size / 2 ? el('div', {}, 'OpenStreetMap’s cuisines and hours haven’t arrived yet. This goes by names and place types so far.') : null;
}

function thinCount() { let n = 0; for (const p of app.places.values()) if (p.thin) n++; return n; }

async function absorbElements(elements) {
  const fresh = [];
  for (const e of elements) {
    const p = placeFromOsm(e);
    if (!p) continue;
    const prev = app.places.get(p.key);
    if (prev?.google) p.google = prev.google;
    else fresh.push(p);
    app.places.set(p.key, p);
  }
  if (fresh.length) { await restoreLinks(fresh); }
  // Forget places far outside the area being searched, to keep memory bounded.
  const b = searchBounds();
  const pad = 0.6 * (b.north - b.south);
  for (const [k, p] of app.places) if (p.lat < b.south - pad || p.lat > b.north + pad || p.lon < b.west - pad || p.lon > b.east + pad) app.places.delete(k);
}

// ── search ────────────────────────────────────────────────────────────────
function setQuery(text, { push }) {
  if (text === app.state.query) return;
  app.bring = null; // other words: the last ones take the map nowhere any more
  app.state.query = text;
  app.state.chipOverrides = {};
  app.state.readings = {};
  app.state.scroll = 0;
  persist({ push });
  applyStateToControls(); // the order's words follow the query
  // A new search looks where the map is NOW (generously) when it has been moved since the
  // last one — or when the list only followed the map there, from what the device held —
  // otherwise it asks the same area a new question. Words taken away: the list follows the map again.
  if (!text.trim()) { if (!((app.session.offer || app.areaDeviceOnly) && followHere())) runSearch(); syncOffer(); }
  // Words: always from what this device holds. Enter is what asks a server, once (explicitSearch; Jim, 2026-12-28).
  // Over exactly what the map showed (the list had followed it there, or "Search this area") it is the generous
  // area again, or a place just outside the picture could never be found (Jim, 2026-12-20).
  else {
    const here = app.session.offer || !app.session.area || app.areaDeviceOnly || app.session.mode === 'rigid';
    if (!(here && searchHere('around', { deviceOnly: true }))) { app.session.narrow(); runSearch(); }
    quietGeneral().then(() => { if (text === app.state.query) reachFurther(false); });
  }
  $('#list-wrap').scrollTop = 0;
  scheduleGoogle();
}

// ── languages ─────────────────────────────────────────────────────────────
/** The phone's languages, most wanted first (a test or a link may say ?lang=ja,en). */
function phoneLanguages() {
  const forced = new URLSearchParams(location.search).get('lang');
  return forced ? forced.split(',') : [...(navigator.languages?.length ? navigator.languages : [navigator.language || 'en'])];
}

/** Where the map is has become known: its languages are the ones on the signs — read their words, and settle readings by them. */
function onArea(codes) {
  app.area = codes || app.area;
  const kn = app.knowledge;
  if (!kn) return;
  kn.setLocale({ country: app.area.country, subdivisions: (app.area.subdivisions || []).map((x) => x.code) });
  kn.loadLanguages(kn.wantedLanguages()).then((added) => { if (added) { app.listSig = ''; runSearch(); } });
}

/** The language files not read yet that could hold a word nobody knows: those written in its script. */
function languagesToTry() {
  const kn = app.knowledge;
  if (!kn || !app.parsed?.unknown.length) return [];
  return [...new Set(app.parsed.unknown.map(scriptOf).filter(Boolean))].flatMap((s) => kn.unloaded(s));
}

/**
 * A word nobody knows may be a word of a language not read yet ("farmacia" on an English
 * phone in Leipzig): read the languages written in its script — files of the app itself, read
 * once; nothing leaves the device. → true when the words now mean something more.
 */
async function moreLanguages() {
  const langs = languagesToTry();
  return langs.length ? app.knowledge.loadLanguages(langs) : false;
}

/** …while typing: a moment after the last key, so half-typed words do not start it. */
function wantLanguages() {
  clearTimeout(app.langTimer);
  if (!languagesToTry().length) return;
  const q = app.state.query;
  app.langTimer = setTimeout(async () => {
    if (q !== app.state.query || !(await moreLanguages()) || q !== app.state.query) return;
    app.listSig = ''; runSearch(); quietGeneral();
  }, 350);
}

// ── beyond food: what a search needs loaded, and when it may be asked for ──
/**
 * What the words need beyond the food places already here: the kinds of place they name
 * (and the likely hosts of a thing), and — for words the knowledge layer does not know — a
 * name to look for. null for a food search. `live` = an explicit act: a server may be asked.
 */
function generalNeed(live) {
  if (!app.knowledge || !app.state.query.trim()) return null;
  const chips = applyChipOverrides(app.parsed.chips, app.state.chipOverrides);
  const kinds = app.knowledge.kindsNeeded(chips, app.area.country);
  // A name search: the longest word nobody knows, as it was typed (accents and all).
  const unknown = new Set(app.parsed.unknown);
  const typed = app.state.query.split(/[\s,;，、]+/).map((w) => w.replace(/^[^\p{L}\p{N}]+|[^\p{L}\p{N}]+$/gu, ''));
  const name = typed.filter((w) => w.length >= 3 && unknown.has(normalize(w))).sort((a, b) => b.length - a.length)[0]
    // …or, in a script without spaces, the whole of what was typed around a piece no known word claimed (東京駅: 駅 is a station, 東京 a name).
    || typed.filter((w) => isUnspaced(w) && w.length >= 2 && app.parsed.unknown.some((u) => u.length >= 2 && normalize(w).includes(u))).sort((a, b) => b.length - a.length)[0] || null;
  return kinds.size || name ? { kinds, name, live } : null;
}

/**
 * While typing: bring in what this device already holds for the words (the baked layer, tiles
 * of earlier searches). Nothing is sent. Where only a server could answer, the status offers
 * the explicit search.
 */
async function quietGeneral() {
  const need = generalNeed(false);
  if (!need || !app.session.area) return;
  const token = app.loadToken, query = app.state.query;
  const g = await app.overpass.generalKnown(app.session.area, need);
  if (token !== app.loadToken || query !== app.state.query) return;
  const fresh = g.elements.filter((e) => { const p = app.places.get(`osm:${e.type[0]}${e.id}`); return !p || p.thin; });
  if (fresh.length) { await absorbElements(fresh); runSearch(); }
  // (A name that already found something here — a restaurant typed by its name — needs no offer.)
  if ((g.missTiles.length || (g.askName && !app.results.length)) && navigator.onLine !== false) setStatus('Not on this device yet: a search asks OpenStreetMap once.', false, [{ label: 'Search', act: 'explicit', onClick: explicitSearch }]);
}

/** Enter, a kind chip, the status line's "Search": an explicit search of the area for what the words need. */
function explicitSearch() {
  if (!app.map) return;
  // A word nobody knows, and languages not read yet: read them first, then search with what the words now mean.
  if (languagesToTry().length) {
    clearTimeout(app.langTimer);
    // (Whatever comes of it, the search goes on: a file that cannot be read must not hold it up.)
    moreLanguages().catch(() => false).then((added) => { if (added) { app.listSig = ''; runSearch(); } explicitSearchNow(); });
    return;
  }
  explicitSearchNow();
}

function explicitSearchNow() {
  const q = app.state.query;
  app.askedName = q;
  // A name typed and sent off may take the map to it (bringNamed), unless the person moves it meanwhile.
  app.bring = typedName() && app.parsed.unknown.length && app.map ? { q, at: app.map.getCenter(), zoom: app.map.getZoom() } : null;
  if (!app.session.area || app.areaDeviceOnly || (!app.areaSettled && !app.liveInFlight)) searchHere('around');
  else if (generalNeed(true)) { clearTimeout(app.loadTimer); app.askPending = true; app.loadTimer = setTimeout(loadView, LOAD_QUIET_MS); }
  else reachFurther(true);
  lookupStreets();
  bringNamed();
  app.listSig = ''; renderList(); // (what can be done when nothing fits depends on having asked)
}

/**
 * THE MAP GOES TO A NAME LOOKED FOR (Jim, 2026-12-20), never while it is being typed: only after Enter (or
 * a tap that looks further), once, and not if the person has moved the map since. Only when there is one
 * best fit and it is outside the picture: one that is in the picture needs no move, several of the same
 * name are a list to choose from (the nearest is brought into view). Where the map was is one tap away (“Back”).
 */
function bringNamed() {
  const w = app.bring;
  if (!w || !app.map || w.q !== app.state.query || !$('#sheet').hidden) return;
  const c = app.map.getCenter();
  if (Math.abs(c.lng - w.at.lng) > 1e-6 || Math.abs(c.lat - w.at.lat) > 1e-6 || Math.abs(app.map.getZoom() - w.zoom) > 0.01) { app.bring = null; return; }
  const settled = app.areaSettled && !app.liveInFlight && !app.askPending;
  const here = app.results.slice(0, app.namedHere).map((r) => ({ r, lat: r.place.lat, lon: r.place.lon, level: fitOf(r.place)?.level || 0 }));
  const near = (app.nearName?.query === w.q ? app.nearName.hits : []).map((h) => ({ h, lat: h.lat, lon: h.lon, level: h.level || 0 }));
  const top = Math.max(0, ...here.map((x) => x.level), ...near.map((x) => x.level));
  if (!top || (top < 4 && !settled)) return; // the whole name is sure at once; anything less waits for all of it
  const best = [...here, ...near].filter((x) => x.level === top);
  const b = currentBounds();
  app.bring = null;
  if (best.some((x) => inArea(b, x.lat, x.lon))) return;
  const x = best.length === 1 ? best[0] : [...best].sort((p, q) => distanceM(c.lat, c.lng, p.lat, p.lon) - distanceM(c.lat, c.lng, q.lat, q.lon))[0];
  if (x.h) { goTo(x.h); return; }
  rememberBack();
  app.wentTo = x.r.place.key;
  if (best.length === 1) openPlace(x.r);
  else revealOnMap(x.r.place);
  notify(`${x.r.place.name}: the map went to it.`);
}

/** WHERE THE MAP WAS before the app took it to a place: the search, its words and its list, kept for “Back”. */
function rememberBack() {
  if (!app.map) return;
  const c = app.map.getCenter(), s = app.session;
  app.backs = [...(app.backs || []), { view: { lat: c.lat, lon: c.lng, zoom: app.map.getZoom() }, query: app.state.query, chips: app.state.chipOverrides, readings: app.state.readings, scroll: $('#list-wrap').scrollTop, session: { area: s.area, anchor: s.anchor, mode: s.mode, near: s.near, wide: s.wide } }].slice(-5);
  drawBack();
}
function drawBack() { $('#map-back').hidden = !app.backs?.length; }
/** The words typed that mean nothing here yet, said in one sentence. */
function notKnown() { const u = app.parsed.unknown; return `“${u.join('”, “')}” ${u.length > 1 ? 'aren’t words' : 'isn’t a word'} eumaps knows yet.`; }
/** “Back”: the map, the words and the list as they stood. Nothing is asked of anyone: it was all here. */
function goBackOnMap() {
  const was = app.backs?.pop();
  drawBack();
  if (!was) return;
  app.bring = null;
  if (!$('#sheet').hidden) closePlace();
  app.state.query = was.query; app.state.chipOverrides = was.chips || {}; app.state.readings = was.readings || {};
  Object.assign(app.session, was.session, { offer: false, offerNow: false });
  app.areaSettled = false;
  app.selfMove = true;
  app.map.jumpTo({ center: [was.view.lon, was.view.lat], zoom: was.view.zoom });
  persist(); applyStateToControls(); syncOffer();
  app.listSig = '';
  runSearch();
  app.restoreScroll = was.scroll;
  clearTimeout(app.loadTimer);
  app.loadTimer = setTimeout(() => loadView({ deviceOnly: true }), LOAD_QUIET_MS);
}

/**
 * LOOK FURTHER OUT FOR A NAME, on this tap: one request for that name alone, over the next wider area
 * (area.js NAME_REACH), then the map goes to the one that fits. `missed` keeps how far it has been looked for.
 */
async function lookWider() {
  const q = app.state.query, reach = nextReach();
  const a = app.session.area;
  if (!reach || !a || app.widerBusy) return;
  const c = { lat: (a.north + a.south) / 2, lon: (a.east + a.west) / 2 };
  const raw = q.split(/[\s,;，、]+/).map((x) => x.replace(/^[^\p{L}\p{N}]+|[^\p{L}\p{N}]+$/gu, '')).filter(Boolean);
  const unknown = new Set(app.parsed.unknown);
  const words = raw.filter((x) => unknown.has(normalize(x))).map((x) => ({ w: x, loose: true }));
  if (!words.length) words.push({ w: app.parsed.unknown.slice().sort((x, y) => y.length - x.length)[0], loose: true });
  app.widerBusy = true; app.listSig = ''; renderList();
  setStatus(`Looking for “${q}” within ${fmtDistance(reach, units())}…`);
  try {
    const { elements } = await app.overpass.findNamed(roundArea(c, reach), words);
    if (q !== app.state.query) return;
    app.wider = { q, m: reach, places: elements.map(placeFromOsm).filter(Boolean) };
    setStatus('');
    if (app.map) app.bring = { q, at: app.map.getCenter(), zoom: app.map.getZoom() };
  } catch (e) {
    if (q === app.state.query) setStatus(liveMessage(e, { restS: app.overpass.waitSeconds() }).text, true);
  } finally {
    app.widerBusy = false;
    app.listSig = '';
    runSearch();
    bringNamed();
  }
}
/** How far the name typed has been looked for (m each way), and the next step out; 0 = no further. */
function reachedM() { const a = app.session.area; return Math.max(a?.round?.m || 0, app.wider?.q === app.state.query ? app.wider.m : 0); }
function nextReach() { const r = reachedM(); return NAME_REACH.find((m) => m > r * 1.1) || 0; }

/** Streets by the query's name, from the baked gazetteer (an explicit search reads its shards). */
async function lookupStreets() {
  const q = app.state.query;
  if (!q.trim() || !app.names || !app.parsed.unknown.length) return;
  const hits = await app.names.streets(q, { filler: app.knowledge.filler, center: app.originUsed });
  if (q !== app.state.query) return;
  app.streetHits = { q, hits };
  if (hits.length) { app.listSig = ''; renderList(); }
}

/**
 * "Search place names": ONE request to the place-name server for the words typed — only from
 * this tap, only after the ask that says what is sent to whom (the routing pattern, route.js).
 */
async function searchNamesOnline() {
  const q = app.state.query.trim();
  if (!q) return;
  if (!serviceOn(app.prefs, 'names')) { setUpNames(); return; }
  if (!(await ensureConsent('names', 'names', { q, about: ROUTE.services.names.about }))) return;
  const host = serverHost(serviceUrl(app.prefs, 'names'));
  setStatus(`Asking ${host} for “${q}”…`);
  try {
    const r = await app.services.names(q, (navigator.language || 'en').split('-')[0]);
    const o = app.originUsed;
    app.remote = { q: app.state.query, host: r.host, credit: r.credit, hits: r.hits.map((h) => ({ ...h, m: o ? distanceM(o.lat, o.lon, h.lat, h.lon) : null })) };
    setStatus(r.hits.length ? `${r.asked ? host : 'Already on this device'}: ${r.hits.length} place${r.hits.length === 1 ? '' : 's'} by that name.` : `${host} knows no place called “${q}”.`);
  } catch (e) { setStatus(routeMessage(e), true); }
  app.listSig = ''; renderList();
}

/**
 * "Search place names online" where no place-name server is set (none is built in — route.js): the
 * button opens the ONE setting that switches it on, at that setting; once it is set there, the
 * search for the words typed runs (after its ask). No server is picked by the app.
 */
function setUpNames() {
  app.wantNames = app.state.query.trim();
  openSettings({ focus: 'names' });
  notify(app.prefs.nameAsk === false ? 'One step first: tick “Allow asking a place-name server” here.' : 'One step first: choose a place-name search here. Your search then runs, after asking you once.');
}

/**
 * Places by the words' name on this device: the baked gazetteer's (the baked regions), every country
 * (names.js countryEntries), the world's cities, towns and provinces (worldEntries, Natural Earth), and
 * the regions, cities and towns the map's own tiles name (mapNameEntries). One place found in two of
 * them is listed once (names.js samePlace): the gazetteer's, else the world list's (it knows where the
 * place is and a province's bounds), else the map's. Ordered by how well the name fits, then how big the
 * place is — never by name.
 */
function placeNameHits(query, { named, center }) {
  const opts = { filler: app.knowledge.filler, abbr: app.knowledge, named, center };
  const kept = app.names?.ready ? app.names.lookup(query, opts) : [];
  const lists = [matchNames(query, worldList(), { ...opts, limit: 8 }), matchNames(query, [...countryList(), ...mapNameEntries()], opts)];
  for (const hits of lists) {
    const before = kept.length;
    for (const h of hits) {
      const twin = kept.slice(0, before).find((g) => samePlace(g, h));
      if (!twin) kept.push(h);
      else if (!twin.where && h.where) twin.where = h.where; // the gazetteer's town, with where it is
    }
  }
  // Nobody knows it as it was spelt: a town a letter or two off (once per query: it looks through every name).
  if (!kept.length && named) {
    if (app.closeTowns?.q !== query) app.closeTowns = { q: query, hits: closeNames(query, [...worldList(), ...countryList()], { abbr: app.knowledge, center }) };
    return app.closeTowns.hits;
  }
  return kept.sort((a, b) => b.score - a.score || b.local - a.local || (a.m ?? 0) - (b.m ?? 0)).slice(0, 6);
}

/** The world's cities, towns and provinces, named in the reader's languages (kept until those change). */
function worldList() {
  if (!app.worldPlaces) return [];
  const langs = [...new Set([...(navigator.languages || []), navigator.language || 'en'].map((l) => String(l).split('-')[0]).filter(Boolean))];
  const sig = langs.join();
  if (app.worldEntries?.sig !== sig) {
    app.worldEntries?.stop?.();
    const list = worldEntries(app.worldPlaces, { langs: langs.length ? langs : ['en'] });
    // Their names cut into words while the phone is idle, so the first search does not wait for 12,000 of them.
    app.worldEntries = { sig, list, stop: warmEntries(list, { abbr: app.knowledge, later: (f) => (window.requestIdleCallback ? requestIdleCallback(f, { timeout: 500 }) : setTimeout(f, 30)) }) };
  }
  return app.worldEntries.list;
}

/** Every country, named in the reader's and its own languages (kept until those change). */
function countryList() {
  if (!app.countryPoints) return [];
  const langs = [...new Set([...(navigator.languages || []), navigator.language || 'en'].map((l) => String(l).split('-')[0]).filter(Boolean))];
  const sig = langs.join();
  if (app.countryEntries?.sig !== sig) app.countryEntries = { sig, list: countryEntries(app.countryPoints, { langs: langs.length ? langs : ['en'], localLangs: (c) => app.knowledge.countries?.[c] || [] }) };
  return app.countryEntries.list;
}

/**
 * The regions, provinces, cities, towns and villages the map's own vector tiles name (OpenMapTiles
 * `place`) — only what the map has loaded, nothing asked of anyone. Countries come from countryList.
 */
const MAP_NAME_RANK = { state: 0.45, province: 0.45, region: 0.4, city: 0.5, town: 0.4, island: 0.3, village: 0.2, suburb: 0.25, quarter: 0.15, neighbourhood: 0.15, hamlet: 0.1 };
function mapNameEntries() {
  const m = app.map;
  if (!m?.getStyle) return [];
  const out = new Map();
  for (const [id, src] of Object.entries(m.getStyle()?.sources || {})) {
    if (src.type !== 'vector') continue;
    let feats = [];
    try { feats = m.querySourceFeatures(id, { sourceLayer: 'place' }); } catch { continue; }
    for (const f of feats) {
      const cls = String(f.properties?.class || '');
      if (!(cls in MAP_NAME_RANK)) continue; // (countries and continents: countryList, complete everywhere)
      const g = geoFromLabel(f, { lang: mapLang(), zoom: 0 });
      if (!g || g.zoom == null) continue;
      const p = f.properties;
      const local = p.name || p['name:latin'] || g.name;
      const k = `${local}|${cls}|${g.lat.toFixed(2)},${g.lon.toFixed(2)}`;
      if (out.has(k)) continue; // one place, cut into several tiles
      const alt = [...new Set(Object.entries(p).filter(([key, v]) => /^name([:_]|$)/.test(key) && typeof v === 'string' && v && v !== local).map(([, v]) => v))];
      const mine = g.name !== local ? g.name : '';
      out.set(k, { name: local, alt, names: mine ? { [mapLang()]: mine } : {}, what: g.what, lat: g.lat, lon: g.lon, zoom: g.zoom, rank: MAP_NAME_RANK[cls], geo: g.zoom < MIN_ZOOM_FOR_PLACES });
    }
  }
  return [...out.values()];
}

/** The "Go there" rows for the current query: the baked gazetteer's, the streets', the server's. */
function gotoHits() {
  const q = app.state.query;
  if (!q.trim()) return [];
  const near = app.nearName?.query === q ? app.nearName.hits : [];
  // A street half a world away answers nobody looking for a restaurant here (a street of that name thousands of km off was listed first).
  const streets = (app.streetHits?.q === q ? app.streetHits.hits : []).filter((h) => h.m == null || h.m < 300000 || !(near.length || app.namedHere));
  const all = [...near, ...(app.inTown ? [app.inTown] : []), ...(app.remote?.q === q ? app.remote.hits : []), ...app.goto.filter((h) => !h.typo || !(near.length || app.namedHere || app.inTown)), ...streets];
  const seen = new Set();
  return all.filter((h) => { const k = `${h.name}|${h.lat.toFixed(3)},${h.lon.toFixed(3)}`; if (seen.has(k)) return false; seen.add(k); return true; }).slice(0, 10);
}

/**
 * Go to a place found by name: the map moves there, its card comes up and the places around it
 * are searched for. A town or a street starts afresh (the name is not a search for the
 * places IN it); a named feature keeps the words, so the search there finds it in full.
 */
function goTo(hit) {
  app.bring = null;
  rememberBack(); // “Back” on the map returns to where it stood, with the words and the list
  // A country or a region: the map goes there and shows it whole — no card, no search (no place is drawn out there; docs/ZOOM.md).
  if (hit.geo) {
    if (app.state.query) { app.state.query = ''; app.state.chipOverrides = {}; app.state.scroll = 0; persist({ push: true }); applyStateToControls(); runSearch(); }
    app.selfMove = true;
    const bb = hit.bbox;
    try {
      if (bb) app.map.fitBounds([[bb[0], bb[1]], [bb[2] < bb[0] ? bb[2] + 360 : bb[2], bb[3]]], { padding: 24, maxZoom: Math.max(hit.zoom || 5, 6), duration: 0 });
      else app.map.jumpTo({ center: [hit.lon, hit.lat], zoom: hit.zoom || 5 });
    } catch { /* a map with no size yet */ }
    notify(`${hit.name}: tap a city, or zoom in, for its places.`);
    return;
  }
  const known = hit.place || (hit.key && app.places.get(hit.key));
  if (hit.place && !app.places.has(hit.place.key)) app.places.set(hit.place.key, hit.place);
  const place = known || { key: `goto:${hit.lat.toFixed(5)},${hit.lon.toFixed(5)}`, source: 'goto', osm: null, kind: hit.kind && KINDS[hit.kind] ? hit.kind : 'named_place', label: hit.what, name: hit.name, lat: hit.lat, lon: hit.lon, cuisines: [], diet: {}, names: hit.names || {}, tags: {}, hours: null, hoursRaw: null, general: true };
  if (!hit.kind && app.state.query) {
    app.state.query = hit.look || ''; app.state.chipOverrides = {}; app.state.scroll = 0; // (“noma copenhagen”: there, for “noma”)
    if (hit.look) app.askedName = hit.look;
    persist({ push: true }); applyStateToControls(); runSearch();
  }
  app.selfMove = true; // the app taking the map there: the search below is the one look, not a follow first
  app.map.jumpTo({ center: [hit.lon, hit.lat], zoom: Math.max(hit.zoom || 15, MIN_ZOOM_FOR_PLACES) });
  if (!hit.look) openLoose(place);
  // "Go there" IS the search there (Jim, 2026-11-21 for a place nearby; 2026-11-23 for anywhere: "new cities
  // don't load" — a town gone to showed nothing until "Search this area" was found and tapped). One request, from this tap.
  // (A place picked from the list under the search field is on this device already: nothing is asked for it.)
  if (searchHere('around', { deviceOnly: !!hit.held })) { scheduleGoogle(); notify(hit.look ? `Looking for “${hit.look}” in ${hit.town}.` : `${hit.name}: ${app.state.query.trim() ? 'the list is now around it' : 'the places around it are listed'}.`); return; }
  notify(`${hit.name}.`);
}

/**
 * A place pressed in the list under the search field (suggest.js): its name is what is searched for, as if typed
 * whole, and the map goes to it with its card up. All from what the device holds: nothing is asked.
 */
function goSuggested(row) {
  const q = $('#q');
  q.blur();
  if (!/[,;，、]/.test(row.name)) { q.value = row.name; $('#clear-q').hidden = false; setQuery(row.name, { push: true }); }
  const r = app.results.find((x) => x.place.key === row.key);
  if (r) openPlace(r);
  else goTo({ name: row.name, what: row.what, kind: row.kind === 'spot' ? null : row.kind, key: row.key, lat: row.lat, lon: row.lon, place: row.place, zoom: 16.5, held: true });
}

// ── saved places, taught words (both on this device only) ─────────────────
function isSaved(p) { return app.saved.some((x) => x.key === p.key); }
async function toggleSaved(p) {
  const was = app.saved;
  app.saved = isSaved(p) ? app.saved.filter((x) => x.key !== p.key) : [...app.saved, { key: p.key, name: p.name || p.label || `${p.lat.toFixed(5)}, ${p.lon.toFixed(5)}`, what: p.kind === 'spot' ? 'Marked spot' : p.kind === 'named_place' ? p.label || 'Place' : KINDS[p.kind] || p.label || 'Place', kind: p.kind, lat: p.lat, lon: p.lon }];
  // Not kept (storage full or blocked): said, and the star is not left lit over nothing.
  try { await settings.set('saved', app.saved); } catch { app.saved = was; drawSaved(); redrawCard(); app.chips?.warn('Could not save this on the device: its storage is full or blocked for eumaps.'); return; }
  tellFamilyPlaces(app.saved, app.prefs);
  drawSaved();
  notify(isSaved(p) ? 'Saved on this device: a star on the map, and listed under “Saved”.' : 'Taken off your saved places.', () => toggleSaved(p));
  redrawCard();
}

/** A saved place as the place its card shows when it is not among the results. */
function savedPlace(s) {
  return app.places.get(s.key) || { key: s.key, source: 'goto', osm: null, kind: s.kind && KINDS[s.kind] ? s.kind : 'named_place', label: s.what, name: s.name, lat: s.lat, lon: s.lon, cuisines: [], diet: {}, names: {}, tags: {}, hours: null, hoursRaw: null, general: true };
}
/** The saved places on the map: a star each (2026-11-22: they were only a list behind the gear). */
function savedFeatures() {
  return { type: 'FeatureCollection', features: (app.saved || []).filter((s) => isFinite(s.lat) && isFinite(s.lon)).map((s) => ({ type: 'Feature', geometry: { type: 'Point', coordinates: [s.lon, s.lat] }, properties: { key: s.key, name: s.name || '' } })) };
}
function goSaved(p) { goTo({ name: p.name, what: p.what, kind: p.kind === 'spot' ? null : p.kind, key: p.key, lat: p.lat, lon: p.lon, zoom: 16.5 }); }
function drawSaved() { app.map?.getSource(SAVED_SRC)?.setData(savedFeatures()); }
function onSavedTap(e) {
  const s = (app.saved || []).find((x) => x.key === e.features?.[0]?.properties?.key);
  if (!s) return;
  // Further out than places are drawn, a star is somewhere to go: the map goes there, as from the list of saved places.
  if (app.map.getZoom() < PLACES_MIN_ZOOM) { goSaved(s); return; }
  const r = app.results.find((x) => x.place.key === s.key);
  if (r) openPlace(r); else openLoose(savedPlace(s));
}
/** The star, drawn here (no image file, no font needed): the family's amber on a dark edge. */
function starImage(size = 56) {
  const c = document.createElement('canvas');
  c.width = c.height = size;
  const g = c.getContext('2d'), r = size / 2;
  g.beginPath();
  for (let i = 0; i < 10; i++) { const a = -Math.PI / 2 + (i * Math.PI) / 5, rad = i % 2 ? r * 0.4 : r * 0.88; g[i ? 'lineTo' : 'moveTo'](r + rad * Math.cos(a), r + rad * Math.sin(a)); }
  g.closePath();
  g.lineJoin = 'round'; g.lineWidth = size / 12; g.strokeStyle = '#14110E'; g.stroke();
  g.fillStyle = '#E8B84B'; g.fill();
  return g.getImageData(0, 0, size, size);
}

// ── two places side by side (2026-11-21, minimal: docs/DECISIONS.md › Compare) ──
function compareTap(result) {
  const a = app.compareA;
  if (!a || a.place.key === result.place.key) { app.compareA = a?.place.key === result.place.key ? null : result; if (app.compareA) notify(`${result.place.name || 'This place'} is picked to compare. Open another place and tap “Compare with”.`, () => { app.compareA = null; redrawCard(); }); redrawCard(); return; }
  const fresh = (r) => app.results.find((x) => x.place.key === r.place.key) || r; // the list's minutes and hours, as they are now
  closeModals();
  renderCompare($('#kinds'), fresh(a), fresh(result), { units: units(), nowA: placesNow(a.place), nowB: placesNow(result.place), onClose: closeModals,
    onOpen: (r) => { closeModals(); if (r.place.loose) openLoose(r.place); else openPlace(fresh(r)); } });
  $('#kinds').hidden = false; $('#scrim').hidden = false;
}

// ── recent places: what a person opened, newest first — on this device only, never sent (2026-11-21) ──
const RECENT_MAX = 30;
function rememberRecent(p) {
  if (!p || p.kind === 'spot' || !(p.name || p.label)) return;
  const row = { key: p.key, name: p.name || p.label, what: p.kind === 'named_place' ? p.label || 'Place' : KINDS[p.kind] || p.label || 'Place', kind: p.kind, lat: p.lat, lon: p.lon, at: Date.now() };
  app.recent = [row, ...(app.recent || []).filter((x) => x.key !== p.key)].slice(0, RECENT_MAX);
  settings.set('recent', app.recent).catch(() => {});
}
async function clearRecent() { app.recent = []; await settings.set('recent', []); }
/** "14:02" today, "yesterday", "Mon", "3 Nov". */
function recentWhen(at, now = Date.now()) {
  const d = new Date(at), n = new Date(now);
  const day = (x) => new Date(x.getFullYear(), x.getMonth(), x.getDate()).getTime();
  const days = Math.round((day(n) - day(d)) / 86400000);
  if (days <= 0) return d.toTimeString().slice(0, 5);
  if (days === 1) return 'yesterday';
  if (days < 7) return d.toLocaleDateString('en-GB', { weekday: 'short' });
  return d.toLocaleDateString('en-GB', { day: 'numeric', month: 'short' });
}

function taughtEntry(t) { return { token: t.token, lang: 'mul', match: 'word', implies: { [`kind:${t.kind}`]: 1 } }; }

/** "Teach eumaps this word": the word means this kind of place from now on, on this device. */
async function teachWord(word, kind) {
  if (!KINDS[kind]) { openKinds({ teach: word }); return; } // no kind said: ask which, rather than learn nothing
  const t = { token: word, kind };
  app.taught = [...app.taught.filter((x) => x.token !== word), t];
  await settings.set('taught', app.taught);
  app.knowledge.forgetLearned(word);
  app.knowledge.addLearned([taughtEntry(t)]);
  notify(`Learned: “${word}” means ${KINDS[kind]}.`);
  runSearch();
  explicitSearch();
}

/**
 * The sheet of kinds. Plain: every kind of place that is not food, by how often people need
 * it — a tap searches for it. `teach` = a word nobody knows: the same list (food kinds first)
 * as the answer to what it means. `saved` = the list of saved places instead.
 */
function openKinds({ teach = '', saved = false, recent = false } = {}) {
  closeModals();
  const kn = app.knowledge;
  const general = kn.groups.map((g) => ({ label: g.label, kinds: g.kinds.map((id) => ({ id, label: KINDS[id] })) }));
  const food = KIND_GROUPS.map((g) => ({ label: g.label, kinds: g.kinds.map((id) => ({ id, label: KINDS[id] })) }));
  const go = (p) => { closeModals(); goTo({ name: p.name, what: p.what, kind: p.kind === 'spot' ? null : p.kind, key: p.key, lat: p.lat, lon: p.lon, zoom: 16.5 }); };
  renderKindsSheet($('#kinds'), recent ? {
    title: 'Recent places', groups: [], onClose: closeModals,
    note: 'The places you opened, newest first. Kept on this device only, never sent anywhere.',
    saved: (app.recent || []).map((p) => ({ ...p, what: `${p.what} · ${recentWhen(p.at)}`, onGo: () => go(p), onRemove: async () => { app.recent = app.recent.filter((x) => x.key !== p.key); await settings.set('recent', app.recent); if (app.recent.length) openKinds({ recent: true }); else closeModals(); } })),
    actions: [{ label: 'Clear recent places', act: 'clear-recent', onClick: async () => { const was = app.recent || []; closeModals(); await clearRecent(); notify('Recent places cleared.', async () => { app.recent = was; await settings.set('recent', was); }); } }],
  } : saved ? {
    title: 'Saved places', groups: [], onClose: closeModals,
    note: app.saved.length ? 'Kept on this device only, and drawn on the map as stars. A tap goes there; its card offers “Minutes from here”.' : 'Nothing saved yet. Open any place and tap “Save” (the star) on its card: it is kept on this device, listed here and drawn on the map as a star.',
    saved: app.saved.map((p) => ({ ...p, onGo: () => { closeModals(); goSaved(p); }, onRemove: async () => { app.saved = app.saved.filter((x) => x.key !== p.key); await settings.set('saved', app.saved); tellFamilyPlaces(app.saved, app.prefs); drawSaved(); redrawCard(); if (app.saved.length) openKinds({ saved: true }); else closeModals(); notify(`${p.name} taken off your saved places.`, () => toggleSaved(p)); } })),
  } : teach ? {
    title: `What is “${teach}”?`, groups: [...food, ...general], onClose: closeModals,
    note: 'Pick the kind of place it means. eumaps remembers it on this device; Settings lists what you taught.',
    onPick: (k) => { closeModals(); teachWord(teach, k.id); },
  } : {
    title: 'More kinds', groups: general, onClose: closeModals,
    onPick: (k) => { closeModals(); searchKind(k.label); },
  });
  $('#kinds').hidden = false;
  $('#scrim').hidden = false;
}

/** A kind chosen from the chips or the sheet: its word goes into the search box, and it is an explicit search. */
function searchKind(label) {
  const text = label.toLowerCase();
  $('#q').value = text;
  setQuery(text, { push: true });
  explicitSearch();
}

/**
 * The time where the places are. The zone's name comes from the baked food layer (real
 * boundaries, per bundle), else from the country when it has a single zone; only with
 * neither is it estimated from the longitude.
 */
function placesNow(center) {
  if (!center) return new Date();
  const tile = { x: lonToX(center.lon, TILE_ZOOM), y: latToY(center.lat, TILE_ZOOM), z: TILE_ZOOM };
  app.tz = app.overpass.layer?.tzFor(tile) || app.countryZones?.[app.area.country] || null;
  return nowIn(app.tz) || nowAt(center.lon);
}

function scheduleSearch() { clearTimeout(app.searchTimer); app.searchTimer = setTimeout(runSearch, 30); }

/** Where the map is, broadest first: the country, then every subdivision level OSM knows. */
function areaCodeList() {
  const subs = app.area.subdivisions?.map((x) => x.code) || [app.area.subdivision];
  return [app.area.country, ...subs].filter(Boolean);
}

/** ISO code → its name, so "local here" can name the level that matched (Cross River, not Nigeria). */
function areaNames() {
  const out = {};
  if (app.area.country) out[app.area.country] = app.area.countryName;
  for (const x of app.area.subdivisions || []) out[x.code] = x.name;
  if (app.area.subdivision && !out[app.area.subdivision]) out[app.area.subdivision] = app.area.subdivisionName;
  return out;
}

// ── a place by its NAME (Jim, 2026-11-20: "searching places by name doesn't work, only their
// categories"). The engine weighs a name match as one reason among many, so "Café Madrid" sank
// under a hundred cafés and "Bayerischer Bahnhof" under the stations. A name typed whole is what
// the person means: those places lead the list, and places of that name just beyond the searched
// area (the rest of the city, on this device) are offered next — nothing is sent anywhere.

/** What was typed, as a name: folded, one term, at least 3 letters — or null. */
function typedName() {
  const q = normalize(app.state.query);
  if (q.length < 3 || (app.parsed?.terms?.length || 0) > 1) return null;
  return q;
}

/** Is what was typed meant as a name? Several words ("burger king", "cafe madrid") or a word nobody knows. One known word ("pizza") is a kind of food. */
function nameMeant(q) { return !!q && (q.includes(' ') || app.parsed.unknown.length > 0); }

/**
 * How well a place's name fits the words typed (search.js nameFit), judged once per place and query.
 * Words about the place may stand beside its name: what kind it is, its street, its town.
 */
function fitOf(place) {
  const q = typedName();
  const key = `${q}|${(app.hereWords || []).join()}|${app.parsed.unknown.join()}`;
  if (app.fits?.key !== key) app.fits = { key, unknown: new Set(app.parsed.unknown.flatMap((u) => u.split(' '))), of: new WeakMap() };
  const f = app.fits;
  if (!f.of.has(place)) f.of.set(place, q ? nameFit(foldedNames(place), q, { known: (w) => !f.unknown.has(w), extra: wordsAbout(place) }) : null);
  return f.of.get(place);
}
function wordsAbout(place) {
  const t = place.tags || {};
  const words = [KINDS[place.kind], place.kind === 'restaurant' ? '' : place.label, t['addr:street'], t['addr:city'], t['addr:suburb'], ...(app.knowledge?.filler || []), ...(app.hereWords || [])].filter(Boolean).map((x) => normalize(String(x).replace(/_/g, ' ')));
  return new Set(words.flatMap((x) => x.split(' ')));
}

/**
 * The places whose name fits what was typed come first, as answers: the whole name before one that holds
 * it, before one that is close in spelling; the rest keep their order. A name spelt a letter off is
 * only offered where nothing of that very spelling is known, here or nearby.
 */
function liftNamed(results) {
  const q = typedName();
  app.namedHere = 0;
  if (!nameMeant(q)) return;
  const near = app.nearName?.query === app.state.query ? app.nearName.hits.filter((h) => !h.saved) : [];
  const fits = results.map((r) => [r, fitOf(r.place)]).filter(([, f]) => f && (f.level > 1 || app.parsed.unknown.length));
  const sure = fits.some(([, f]) => f.level > 1) || near.some((h) => h.level > 1);
  const hit = fits.filter(([, f]) => !sure || f.level > 1).map(([r, f], i) => [r, f, i]).sort((x, y) => y[1].level - x[1].level || x[1].typo - y[1].typo || x[2] - y[2]).map(([r]) => r);
  if (!hit.length) return;
  const first = new Set(hit);
  for (const r of hit) { r.tier = TIER.ANSWER; r.direct = true; r.byName = true; }
  app.namedHere = hit.length;
  results.splice(0, results.length, ...hit, ...results.filter((r) => !first.has(r)));
}

/**
 * What this device holds around the search, by name (the baked bundles, the tiles of earlier searches): read
 * once for a stretch of ground, then every letter typed is answered from it at once, so rows do not come and go.
 */
const AROUND_M = 15000;
function ensureAround(c) {
  const key = `${c.lat.toFixed(1)}|${c.lon.toFixed(1)}|${app.overpass?.layer?.baseUrl || ''}`;
  if (app.around?.key === key) return app.around.list;
  const mine = app.around = { key, list: null };
  (async () => {
    let els = [];
    try { els = await app.overpass.heldAround(roundArea(c, AROUND_M)); } catch { /* unreadable now: what is loaded is all there is */ }
    const list = [];
    for (let i = 0; i < els.length; i++) {
      const t = els[i].tags;
      const names = Object.entries(t).filter(([k, v]) => v && (k === 'name' || k.startsWith('name:') || k === 'int_name' || k === 'alt_name' || k === 'short_name')).map(([, v]) => v);
      const e = els[i];
      // (`words`, `place`: for the list under the search field, which also answers to a kind or a cuisine: suggest.js.)
      list.push({ e, h: names.map(normalize), words: [...names, KINDS[KINDS[t.amenity] ? t.amenity : KINDS[t.shop] ? t.shop : app.knowledge?.kindOf(t)] || '', ...(t.cuisine || '').split(/[;,_]/)].filter(Boolean).map(fold), place() { return (this.p ??= placeFromOsm(e)); } });
      if (i % 1500 === 1499) { await new Promise((ok) => setTimeout(ok, 0)); if (app.around !== mine) return; } // a slice at a time: typing goes on
    }
    if (app.around !== mine) return;
    mine.list = list;
    if (app.state.query.trim()) { runSearch(); bringNamed(); }
    else app.suggest?.refresh();
  })();
  return null;
}

/**
 * Places of that name beyond the searched area, from what this device holds: the places loaded around
 * it, the ground of earlier searches and the baked layer (ensureAround), what a wider look brought
 * (lookWider), and the person's own saved places, wherever they are. Rows that take the map there.
 * Nothing leaves the device.
 */
function findNamedBeyond(b, origin) {
  const q = typedName();
  const query = app.state.query;
  const savedFits = q ? (app.saved || []).filter((x) => x.name && nameTyped(normalize(x.name), q)) : [];
  // (A saved place answers to its name whatever the words are: one known word too, "Paulaner".)
  if (!q || !b || (!nameMeant(q) && !savedFits.length)) { app.nearName = null; return; }
  const here = new Set(app.results.map((r) => r.place.key));
  const c = origin || { lat: (b.north + b.south) / 2, lon: (b.east + b.west) / 2 };
  const m = (p) => distanceM(c.lat, c.lon, p.lat, p.lon);
  const savedHits = savedFits.filter((x) => !here.has(x.key)).map((x) => ({ name: x.name, what: `Saved · ${x.what || 'Place'}`, lat: x.lat, lon: x.lon, key: x.key, kind: x.kind, zoom: 17, near: true, saved: true, level: normalize(x.name) === q ? 4 : 3, m: m(x) }));
  const savedKeys = new Set(savedHits.map((h) => h.key));
  const found = new Map();
  const take = (p, f) => { if (f && p?.name && !here.has(p.key) && !savedKeys.has(p.key) && !found.has(p.key) && !inArea(b, p.lat, p.lon)) found.set(p.key, { p, f }); };
  if (nameMeant(q)) {
    for (const p of app.places.values()) if (p.name) take(p, fitOf(p));
    if (app.wider?.q === query) for (const p of app.wider.places) take(p, fitOf(p));
    const unknown = new Set(app.parsed.unknown.flatMap((u) => u.split(' ')));
    const known = (w) => !unknown.has(w);
    const list = ensureAround({ lat: (b.north + b.south) / 2, lon: (b.east + b.west) / 2 });
    if (list && app.aroundFits?.q !== query + list.length) {
      // (Judged once per query. The cheap look first: the name alone; what stands beside it only where the place is built.)
      const hits = [];
      for (const x of list) if (nameFit(x.h, q, { known, extra: app.knowledge.filler }) || (unknown.size && q.includes(' ') && [...unknown].some((u) => x.h.some((h) => h.includes(u))))) { const p = placeFromOsm(x.e); if (p) hits.push(p); }
      app.aroundFits = { q: query + list.length, hits };
    }
    if (list) for (const p of app.aroundFits.hits) take(p, fitOf(p));
  }
  let hits = [...found.values()];
  const sure = hits.some(({ f }) => f.level > 1) || app.results.some((r) => (fitOf(r.place)?.level || 0) > 1);
  hits = hits.filter(({ f }) => !sure || f.level > 1).map(({ p, f }) => ({ name: p.name, names: p.names, what: KINDS[p.kind] || p.label || 'Place', lat: p.lat, lon: p.lon, key: p.key, kind: p.kind, place: p, zoom: Math.max(16, app.map?.getZoom() || 0), m: m(p), near: true, level: f.level, typo: f.typo }));
  hits.sort((x, y) => y.level - x.level || x.typo - y.typo || x.m - y.m);
  app.nearName = { query, hits: [...savedHits, ...hits].slice(0, 6) };
}

/**
 * A name and the town it is in ("noma copenhagen", "pizza leipzig"): the last words are a town this device
 * knows by its whole name. Far away: a row that goes there and looks for the rest of the words. The town
 * the map is already in: its name is a word about the place, not part of it (wordsAbout).
 */
function readTown(origin) {
  app.inTown = null; app.hereWords = [];
  const words = app.state.query.trim().split(/\s+/);
  if (words.length < 2 || !app.parsed.unknown.length || (app.parsed.terms?.length || 0) > 1) return;
  const opts = { filler: new Set(), abbr: app.knowledge, named: false, center: origin, limit: 1 };
  for (let n = Math.min(2, words.length - 1); n >= 1; n--) {
    const tail = words.slice(-n).join(' ');
    if (normalize(tail).length < 3) continue;
    const town = matchNames(tail, worldList(), opts).find((h) => !h.geo) || (app.names?.ready ? app.names.lookup(tail, opts).find((h) => !h.kind) : null);
    if (!town) continue;
    if (town.m != null && town.m < 20000) { app.hereWords = normalize(tail).split(' '); return; }
    const look = words.slice(0, -n).join(' ').replace(/[\s,]+(in|near|at)$/i, '').replace(/,$/, '');
    if (!look) return;
    app.inTown = { name: `“${look}” in ${town.name}`, town: town.name, look, what: town.what, where: town.where, lat: town.lat, lon: town.lon, zoom: Math.max(14, town.zoom), m: town.m, source: 'device' };
    return;
  }
}

function runSearch() {
  if (!app.knowledge) return;
  app.parsed = parseTerms(app.state.query, app.knowledge, { readings: app.state.readings });
  wantLanguages(); // a word nobody knows: maybe a language not read yet
  const chips = applyChipOverrides(app.parsed.chips, app.state.chipOverrides);
  const chipScroll = $('#chips').scrollLeft;
  const b = app.map ? searchBounds() : null;
  // Distances are from you when you are on the map being looked at, else from its centre.
  const meHere = app.me && b && app.me.lat >= b.south - (b.north - b.south) && app.me.lat <= b.north + (b.north - b.south) && app.me.lon >= b.west - (b.east - b.west) && app.me.lon <= b.east + (b.east - b.west);
  const center = meHere ? { lat: app.me.lat, lon: app.me.lon } : b && app.state.view ? { lat: (b.north + b.south) / 2, lon: (b.east + b.west) / 2 } : null;
  app.meUsed = meHere && !app.from ? { lat: app.me.lat, lon: app.me.lon } : null;
  app.meAtRun = app.me ? { lat: app.me.lat, lon: app.me.lon } : null;
  // Where minutes and metres are measured FROM: a spot a person chose, else you, else the middle of the search.
  const origin = app.from ? { lat: app.from.lat, lon: app.from.lon } : center;
  const originKey = origin ? `${travelMode()}|${origin.lat.toFixed(5)},${origin.lon.toFixed(5)}` : '';
  app.originUsed = origin;
  app.originName = app.from ? app.from.name : meHere ? 'you' : 'the middle of the searched area';
  const ctx = {
    knowledge: app.knowledge,
    now: placesNow(center), // the places' clock, not the phone's
    center: origin,
    // Minutes to each place: measured on this device where a street network is baked, an estimate elsewhere (travel.js).
    travel: origin && app.travel ? (place, d) => app.travel.lookup(place, d) : undefined,
    localCuisines: app.knowledge.localCuisines(areaCodeList()),
    areaName: app.area.subdivisionName || app.area.countryName || null,
    areaNames: areaNames(),
    googleRanks: app.googleKey === googleKey() ? app.googleRanks : new Map(),
    googleQuery: app.googleQuery,
    terms: app.parsed.terms,
    match: app.state.match,
    country: app.area.country, // what a kind of place sells differs by country (things.json `where`)
    named: app.parsed.unknown.length > 0, // a word nobody knows is a name: places that are not food may answer it
    nameFit: fitOf, // …and how well each place's name fits it
  };
  readTown(origin);
  // Places elsewhere that the words NAME (the baked gazetteer, on this device): rows that take the map there.
  const hasWords = !!app.state.query.trim();
  app.goto = hasWords
    ? placeNameHits(app.state.query, { named: app.parsed.unknown.length > 0, center: origin })
      .filter((h) => (h.key ? !(b && inArea(b, h.lat, h.lon)) : !(h.m != null && h.m < 1500)))
    : [];
  const inView = oneOfEach([...app.places.values()].filter((p) => !b || inArea(b, p.lat, p.lon)));
  const filters = { ...DEFAULT_FILTERS, ...app.state.filters };
  if (app.travel) {
    app.travel.update({ origin, area: b, mode: travelMode(), places: inView });
    if (originKey !== app.originKey) {
      // A new starting point (or way of going): departures asked for the old one are put away, and
      // times a server already gave for this one (kept on the device) come back without asking.
      // A route DRAWN stays (Jim, 2026-11-20: "the route should stay on the map so you can look at
      // it and explore it") — the map moving, the location settling, another place opening do not
      // take it away; only its close control, Clear route, or a new route do.
      app.originKey = originKey;
      app.transit = null;
      if (origin) app.services?.knownTimes(travelMode(), origin).then((known) => { if (known.size && app.originKey === originKey) app.travel.setServerTimes(known); }).catch(() => {});
    }
  }
  app.results = searchPlaces(inView, chips, filters, app.state.sort, ctx);
  for (const r of app.results) if (atMiddle(r.place, r.distance)) r.atMiddle = true;
  applyCats(inView, ctx);
  if (app.state.query.trim()) findNamedBeyond(b, origin); else app.nearName = null;
  liftNamed(app.results);
  // With any filter on: how many places the same search finds WITHOUT them — the list says "12 of 84 pass
  // your filters: …" (2026-11-22: an emptied list used to blame the map and name no filter).
  app.filterNames = activeFilterNames();
  app.unfiltered = app.filterNames.length ? searchPlaces(inView, chips, { ...DEFAULT_FILTERS }, 'nearest', ctx).length : null;
  // Nothing searched: what is around here, over every food place in the area (renderOverview) — with
  // Open now (or Open for…) on, over the places that are open, as the list is (Jim, 2026-11-21).
  // A kind chosen in the summary does not narrow it: its kinds stay there to be tapped again.
  if (!hasWords) {
    const openOn = !!(filters.openNow || filters.openFor > 0 || filters.openArrive);
    const pick = !openOn ? inView : filters.kinds?.length
      ? (() => { const keys = new Set(searchPlaces(inView, [], { ...filters, kinds: [] }, 'nearest', ctx).map((r) => r.place.key)); return inView.filter((p) => keys.has(p.key)); })()
      : app.results.map((r) => r.place);
    app.overview = overviewOf(pick, origin, openOn ? { what: filters.openNow && !filters.openFor ? 'open now' : 'open for the time chosen', of: inView.filter((p) => !p.general).length } : null);
  } else app.overview = null;
  renderChips($('#chips'), app.parsed.chips, app.state.chipOverrides, (key, weight) => {
    if (key === null) app.state.chipOverrides = {};
    else for (const k of [].concat(key)) { if (weight == null) delete app.state.chipOverrides[k]; else app.state.chipOverrides[k] = weight; } // null: on again, at the search's own weight
    persist(); runSearch();
  }, { terms: app.parsed.terms, match: app.state.match, counts: chipCounts(inView, filters, ctx), onMatch: (m) => { app.state.match = m; app.state.scroll = 0; persist(); runSearch(); scheduleGoogle(); } });
  // A word that means different things in two languages: the reading taken, the other one tap away.
  renderReadings($('#readings'), app.parsed.readings, { onPick: (phrase, lang) => { app.state.readings = { ...(app.state.readings || {}), [phrase]: lang }; app.state.chipOverrides = {}; app.state.scroll = 0; persist(); runSearch(); explicitSearch(); } });
  // Nothing searched: food kinds first, then one "More kinds" for everything else.
  if (hasWords || !app.knowledge.quickFood.length) $('#quick').hidden = true;
  else if ($('#quick').hidden || !$('#quick').childElementCount) renderQuickKinds($('#quick'), { food: app.knowledge.quickFood.map((k) => ({ kind: k, label: KINDS[k] })), onPick: (f) => searchKind(f.label), onMore: () => openKinds(), onSaved: () => openKinds({ saved: true }) });
  if (app.listQuery === app.state.query) $('#chips').scrollLeft = chipScroll; // a reload of the same search leaves the row where it was scrolled
  renderList();
  syncFilterLine();
  renderMarkers();
  // The place named in the URL (or open before a restart): open it once it is here.
  if (app.pendingPlace) {
    const r = app.results.find((x) => x.place.key === app.pendingPlace);
    if (r) { app.pendingPlace = null; openPlace(r, { reveal: false }); }
  } else if (app.openKey && !$('#sheet').hidden) {
    // Details arrived for the open place (map-only → full OSM, or Google fields): redraw its card.
    // (A place gone to by its name is a result once the ground around it is here: then with its hours and its reasons.)
    const r = app.results.find((x) => x.place.key === app.openKey) || (app.spot && app.openKey === app.spot.key ? spotResult() : null);
    if (r && (r.hours?.state !== app.openResult?.hours?.state || r.place !== app.openPlaceRef || app.cardDirty || r.travel?.min !== app.openResult?.travel?.min || r.travel?.src !== app.openResult?.travel?.src)) showCard(r);
  }
  app.cardDirty = false;
  syncTravelUi();
  app.suggest?.refresh(); // what the device brought in for the words (quietGeneral) may be suggested too
}

// ── your own categories: sets of cuisines and words, weighted (Filters › Your categories) ──
/** The categories switched on in the filters (ids that no longer exist are passed over). */
function activeCats() { return (app.state.filters.cats || []).map((id) => app.cats.find((c) => c.id === id)).filter(Boolean); }

/**
 * A category as a search: its terms read by the same knowledge layer as anything typed (so
 * "sichuan" brings its dishes and words, "spicy" what that word means), each term's chips
 * weighed by the dots it was given.
 */
function catChips(cat) {
  const terms = (cat.terms || []).filter((t) => t.text?.trim());
  if (!terms.length || !app.knowledge) return { chips: [], terms: [] };
  const parsed = parseTerms(terms.map((t) => t.text.trim()).join(', '), app.knowledge, {});
  const ws = terms.map((t) => Math.max(1, Math.min(3, t.w || 3)) / 3);
  const chips = parsed.chips.map((c) => ({ ...c, weight: c.weight * Math.max(...(c.terms || [0]).map((i) => ws[i] ?? 1)) }));
  return { chips, terms: parsed.terms };
}

/** key → { score, why } for the places a category takes in: those answering any of its terms, or that could be them (never the merely related), and saved places if it says so. */
function catHits(cat, places, ctx) {
  const out = new Map();
  const { chips, terms } = catChips(cat);
  if (chips.length) {
    for (const r of searchPlaces(places, chips, DEFAULT_FILTERS, 'evidence', { ...ctx, terms, match: 'any', googleRanks: new Map(), named: false })) {
      if (r.tier < TIER.RELATED) out.set(r.place.key, { score: r.score, why: r.evidence[0]?.text || '' });
    }
  }
  if (cat.saved) for (const sp of app.saved) { const x = out.get(sp.key); if (x) x.score += 1; else out.set(sp.key, { score: 1, why: 'saved' }); }
  return out;
}

/** The categories switched on narrow the list to what they take in; each says why in a badge; with nothing typed, Recommended is how well a place fits, then open now, then nearest. */
function applyCats(places, ctx) {
  const cats = activeCats();
  if (!cats.length) return;
  const hits = cats.map((c) => [c, catHits(c, places, ctx)]);
  app.results = app.results.filter((r) => hits.some(([, h]) => h.has(r.place.key))).map((r) => {
    let catScore = 0;
    const badges = [];
    for (const [c, h] of hits) {
      const x = h.get(r.place.key);
      if (!x) continue;
      catScore += x.score;
      badges.push({ source: 'Ours', text: `${c.name}${x.why ? ` · ${x.why}` : ''}`, weight: 1, confidence: 1, chip: `cat:${c.id}`, group: `cat:${c.id}`, info: true });
    }
    return { ...r, catScore, evidence: [...badges, ...r.evidence] };
  });
  if (!app.state.query.trim() && app.state.sort === 'evidence') app.results.sort((x, y) => y.catScore - x.catScore || openRank(x) - openRank(y) || (x.distance ?? 1e12) - (y.distance ?? 1e12));
}

/** How many places here a draft category would take in (the editor says it as you type). */
function catPreview(draft) {
  const b = app.map ? searchBounds() : null;
  const places = [...app.places.values()].filter((p) => !b || inArea(b, p.lat, p.lon));
  const ctx = { knowledge: app.knowledge, now: new Date(), center: app.originUsed, localCuisines: app.knowledge.localCuisines(areaCodeList()), areaNames: areaNames(), googleRanks: new Map(), country: app.area.country };
  return catHits(draft, places, ctx).size;
}

/** The editor for one category (null = a new one), in the sheet the kinds use. */
function openCatEditor(cat) {
  closeModals();
  // Work half done survives the sheet being put away (×, Back, a tap outside): only Cancel, Save and Delete end it.
  const blank = cat ? JSON.parse(JSON.stringify(cat)) : { id: '', name: '', terms: [{ text: '', w: 3 }], saved: false };
  const kept = app.catDraft && app.catDraft.id === blank.id ? app.catDraft : null;
  if (kept && JSON.stringify(kept) !== JSON.stringify(blank)) notify('What you hadn’t saved is back. Save to keep it, Cancel to drop it.');
  app.catDraft = kept || blank;
  renderCatEditor($('#kinds'), {
    cat: app.catDraft,
    preview: catPreview,
    onClose: () => { closeModals(); openFilters(); },
    onCancel: () => { app.catDraft = null; closeModals(); openFilters(); },
    onSave: async (c) => {
      app.catDraft = null;
      const isNew = !c.id;
      if (isNew) c.id = Math.random().toString(36).slice(2, 8);
      app.cats = isNew ? [...app.cats, c] : app.cats.map((x) => (x.id === c.id ? c : x));
      await settings.set('categories', app.cats);
      if (isNew) app.state.filters.cats = [...new Set([...(app.state.filters.cats || []), c.id])]; // a new one is switched on
      persist(); applyStateToControls(); app.listSig = ''; runSearch();
      closeModals(); openFilters();
    },
    onDelete: cat ? async () => {
      app.catDraft = null;
      app.cats = app.cats.filter((x) => x.id !== cat.id);
      app.state.filters.cats = (app.state.filters.cats || []).filter((id) => id !== cat.id);
      await settings.set('categories', app.cats);
      persist(); applyStateToControls(); app.listSig = ''; runSearch();
      closeModals(); openFilters();
    } : null,
  });
  $('#kinds').hidden = false;
  $('#scrim').hidden = false;
}

function openFilters() {
  const f = $('#filters');
  closeModals();
  f.hidden = false; $('#scrim').hidden = false; $('#filters-btn').setAttribute('aria-expanded', 'true');
}

// ── nothing searched: what is around here ─────────────────────────────────
const COMPASS = ['north', 'north-east', 'east', 'south-east', 'south', 'south-west', 'west', 'north-west'];
/** Metres east and north of the origin. */
function offsetM(o, p) { return [(p.lon - o.lon) * 111320 * Math.cos((o.lat * Math.PI) / 180), (p.lat - o.lat) * 111320]; }
function compassOf(dx, dy) { return COMPASS[Math.round(((Math.atan2(dx, dy) * 180) / Math.PI + 360) % 360 / 45) % 8]; }
/** An OSM cuisine value in words: the knowledge layer's name for it when it has one. */
function cuisineLabel(value) {
  const ids = app.knowledge?.osmValueToCuisine?.get(value) || app.knowledge?.osmValueToCuisine?.get(normalize(value));
  const c = ids && app.knowledge.cuisine([...ids][0]);
  const raw = value.replace(/_/g, ' ');
  return c?.label || raw[0].toUpperCase() + raw.slice(1);
}

/**
 * What is around here, from every food place in the area (filters aside — it is about the area):
 * how many of each kind, how many are open now, which cuisines are common and where they gather,
 * and where the places are thickest. All counted on this device from what is loaded.
 */
function overviewOf(places, origin, only = null) {
  const food = places.filter((p) => !p.general);
  if (food.length < (only ? 1 : 3)) return only && only.of >= 3 ? { total: 0, cats: [], open: 0, known: 0, cuisines: [], thick: null, from: '', only } : null;
  const now = placesNow(origin);
  const cats = new Map(CATEGORIES.map((c) => [c.id, 0]));
  let open = 0, known = 0;
  const cuisines = new Map();
  const local = app.knowledge.localCuisines(areaCodeList());
  const sectors = COMPASS.map(() => ({ n: 0, m: 0, cats: new Map() }));
  for (const p of food) {
    const cat = categoryOf(p);
    if (cats.has(cat)) cats.set(cat, cats.get(cat) + 1);
    if (p.hours) { known++; if (evaluateHours(p.hours, now).state === 'open') open++; }
    const off = origin ? offsetM(origin, p) : null;
    if (off && Math.hypot(...off) > 60) {
      const sct = sectors[COMPASS.indexOf(compassOf(...off))];
      sct.n++; sct.m += Math.hypot(...off); sct.cats.set(cat, (sct.cats.get(cat) || 0) + 1);
    }
    for (const v of new Set(p.cuisines || [])) {
      if (v === 'regional' || v === 'yes') continue;
      const label = cuisineLabel(v);
      const k = label.toLowerCase();
      if (!cuisines.has(k)) cuisines.set(k, { label, n: 0, dx: 0, dy: 0, m: 0, local: false });
      const c = cuisines.get(k);
      c.n++;
      const ids = app.knowledge.osmValueToCuisine?.get(v);
      if (ids && [...ids].some((id) => local.has(id))) c.local = true;
      if (off) { const d = Math.max(1, Math.hypot(...off)); c.dx += off[0] / d; c.dy += off[1] / d; c.m += d; }
    }
  }
  const list = [...cuisines.values()].sort((a, b) => b.n - a.n || a.label.localeCompare(b.label));
  // Where a cuisine gathers: its places lean one way from here (their directions agree), at about this distance.
  for (const c of list) {
    if (c.n < 3 || !origin) continue;
    const pull = Math.hypot(c.dx, c.dy) / c.n;
    if (pull > 0.45) c.where = { dir: compassOf(c.dx, c.dy), m: c.m / c.n };
  }
  const totalSec = sectors.reduce((a, x) => a + x.n, 0);
  const top = sectors.map((x, i) => ({ ...x, dir: COMPASS[i] })).sort((a, b) => b.n - a.n)[0];
  const thick = top && totalSec >= 12 && top.n > totalSec * 0.22 ? { dir: top.dir, m: top.m / top.n, share: top.n / totalSec, cat: [...top.cats].sort((a, b) => b[1] - a[1])[0]?.[0] } : null;
  return { total: food.length, cats: CATEGORIES.map((c) => ({ ...c, n: cats.get(c.id) })).filter((c) => c.n), open, known, cuisines: list, thick, from: app.from ? app.from.name : app.meUsed ? 'you' : 'the middle', only };
}

/** A category of the overview tapped: the list shows only those kinds (the Filters' Type), tapped again: all. */
function toggleOverviewCat(cat) {
  const kinds = cat.id === 'shop' ? FOOD_SHOPS : cat.kinds;
  const cur = app.state.filters.kinds || [];
  const same = cur.length === kinds.length && kinds.every((k) => cur.includes(k));
  app.state.filters.kinds = same ? [] : [...kinds];
  app.state.scroll = 0; persist(); applyStateToControls(); runSearch(); $('#list-wrap').scrollTop = 0;
}

/** Where you are, as eumeter's notification orb: one image, added to each map style as it loads. */
function orbImage(size = 128) {
  const c = document.createElement('canvas');
  c.width = c.height = size;
  const g = c.getContext('2d');
  const r = size / 2;
  const grad = g.createRadialGradient(r, r, 0, r, r, r);
  // ORB_HUES and ORB_STOPS of ui-core: cream heart → yellow → gold → amber; light a Gaussian pinned to nothing at the rim.
  const hues = [[0, [255, 246, 200]], [0.18, [253, 216, 53]], [0.45, [232, 184, 75]], [0.8, [212, 134, 10]]];
  for (let i = 0; i <= 32; i++) {
    const t = i / 32;
    let k = 0;
    for (let j = 0; j < hues.length; j++) if (hues[j][0] <= t) k = j;
    let col = hues[k][1];
    if (k < hues.length - 1) { const [t0, c0] = hues[k], [t1, c1] = hues[k + 1]; const f = (t - t0) / (t1 - t0); col = c0.map((v, j) => Math.round(v + (c1[j] - v) * f)); }
    const a = Math.min(1, Math.max(0, 1.25 * Math.exp(-3.2 * t * t) * (1 - t * t)));
    grad.addColorStop(t, `rgba(${col.join(',')},${a.toFixed(3)})`);
  }
  g.fillStyle = grad;
  g.fillRect(0, 0, size, size);
  return g.getImageData(0, 0, size, size);
}

// ── getting there: minutes, the way to one place, transit for one place ───
/** The list's minutes: on foot, by bike, or by transit where a timetable on this device covers the starting point (else on foot). */
function travelMode() { const m = app.prefs.travelMode; return m === 'bike' ? 'bike' : m === 'transit' && app.travel?.cityAt(app.originUsed || app.from) ? 'transit' : 'walk'; }

/** Measured minutes landed (a sweep finished, a server answered, the graph's index arrived): the list takes them in. */
function onTravelChange(why) { app.cardDirty = true; if (why === 'transit-index') applyStateToControls(); scheduleSearch(); }

/** "Get real times" shows only where it would do something: estimates at the head of the list, no street network here, a server allowed. */
function syncTravelUi() {
  const top = app.results.slice(0, ROUTE.tableMax);
  const mode = travelMode();
  $('#real-times').hidden = mode === 'transit' || !(app.originUsed && top.some((r) => r.travel?.src === 'estimate') && !app.travel?.onDevice && serviceOn(app.prefs, mode));
}

const FROM_KEY = 'eumaps.from';
function readFrom() {
  try { const f = JSON.parse(localStorage.getItem(FROM_KEY) || 'null'); return f && isFinite(f.lat) && isFinite(f.lon) ? { lat: f.lat, lon: f.lon, name: String(f.name || 'a marked spot') } : null; } catch { return null; }
}

/** "Minutes from here": measure every listed place from this spot (a hotel, a meeting point) until it is let go. null = let it go. */
function setFrom(place) {
  const was = app.from;
  app.from = place ? { lat: place.lat, lon: place.lon, name: place.name || place.label?.toLowerCase() || 'a marked spot', key: place.key } : null;
  try { if (app.from) localStorage.setItem(FROM_KEY, JSON.stringify(app.from)); else localStorage.removeItem(FROM_KEY); } catch { /* storage may be blocked */ }
  app.cardDirty = true;
  drawSpots();
  applyStateToControls();
  runSearch();
  if (app.from) notify(`Minutes and distances are now from ${app.from.name}.`, () => setFrom(was));
}

function routeFeatures() {
  return { type: 'FeatureCollection', features: app.route?.coords ? [{ type: 'Feature', geometry: { type: 'LineString', coordinates: app.route.coords }, properties: {} }] : [] };
}
function drawRoute() { app.map?.getSource(ROUTE_SRC)?.setData(routeFeatures()); drawRoutePill(); }

function spotFeatures() {
  const pt = (p, role) => ({ type: 'Feature', geometry: { type: 'Point', coordinates: [p.lon, p.lat] }, properties: { role } });
  return { type: 'FeatureCollection', features: [app.spot ? pt(app.spot, 'spot') : null, app.from ? pt(app.from, 'from') : null].filter(Boolean) };
}
function drawSpots() { app.map?.getSource(SPOT_SRC)?.setData(spotFeatures()); }

/** What is at a spot, from this device alone: the street the map draws there, the nearest known place, the town. Nobody is asked. */
function whatsHere(lat, lon) {
  const lines = [];
  try {
    const pt = app.map.project([lon, lat]);
    const streets = [...new Set(app.map.queryRenderedFeatures([[pt.x - 30, pt.y - 30], [pt.x + 30, pt.y + 30]]).filter((f) => f.sourceLayer === 'transportation_name').map((f) => f.properties?.name || f.properties?.['name:latin']).filter(Boolean))].slice(0, 2);
    if (streets.length) lines.push(`By ${streets.join(' and ')}, the street${streets.length > 1 ? 's' : ''} the map shows here.`);
  } catch { /* a map with nothing drawn */ }
  let best = null, bd = 80;
  for (const p of app.places.values()) { if (!p.name && !p.tags?.['addr:street']) continue; const d = distanceM(lat, lon, p.lat, p.lon); if (d < bd) { bd = d; best = p; } }
  if (best) { const a = streetAddress(best).line; lines.push(`${Math.max(1, Math.round(bd))} m from ${best.name || KINDS[best.kind]}${a ? ` (${a})` : ''}.`); }
  const town = app.names?.nearest(lat, lon);
  if (town) lines.push(`${town.what}: ${town.name}${town.m > 400 ? `, ${fmtDistance(town.m, units())} from its middle` : ''}.`);
  return lines;
}

/** A place that is not among the results — a map label, a place gone to by name — on the one place card. */
function openLoose(place) {
  place.loose = true;
  app.spot = place;
  app.wentTo = place.key;
  drawSpots();
  openPlace(spotResult(), { reveal: false });
}

/** The place the map went to is the middle its own distance is measured from: “0 ft” from nobody, so nothing is said. */
function atMiddle(p, m) { return p.key === app.wentTo && m != null && m < 25 && !app.meUsed && !app.from; }

/** A marked spot as a result, so the one place card serves it too: where it is, how long to get there, the ways of going. */
function spotResult() {
  const p = app.spot, o = app.originUsed;
  const distance = o ? distanceM(o.lat, o.lon, p.lat, p.lon) : null;
  return { place: p, evidence: [], hours: p.hours ? evaluateHours(p.hours, placesNow(p)) : { state: 'unknown' }, atMiddle: atMiddle(p, distance), stale: null, distance, travel: o && app.travel ? app.travel.both(p, distance)[travelMode()] : null, arrive: null };
}

/** A long press (or a right click) on the map marks that spot: its card offers the minutes, the way there, and "Minutes from here". */
function openSpot(lngLat) {
  const lat = +lngLat.lat.toFixed(6), lon = +lngLat.lng.toFixed(6);
  app.spot = { key: `spot:${lat.toFixed(5)},${lon.toFixed(5)}`, source: 'spot', kind: 'spot', name: '', label: 'Marked spot', lat, lon, cuisines: [], diet: {}, names: {}, tags: {}, hours: null, hoursRaw: null, loose: true, here: whatsHere(lat, lon) };
  app.spotAt = Date.now();
  drawSpots();
  openPlace(spotResult(), { reveal: false });
}

function initLongPress() {
  const m = app.map;
  let timer = null, at = null, lastTouch = 0;
  const stop = () => { clearTimeout(timer); timer = null; };
  m.on('touchstart', (e) => {
    stop();
    if ((e.originalEvent?.touches?.length || 1) !== 1) return;
    at = e.point;
    const where = e.lngLat;
    timer = setTimeout(() => { timer = null; lastTouch = Date.now(); openSpot(where); }, 600);
  });
  m.on('touchmove', (e) => { if (timer && at && Math.hypot(e.point.x - at.x, e.point.y - at.y) > 10) stop(); });
  for (const ev of ['touchend', 'touchcancel', 'dragstart', 'zoomstart', 'rotatestart']) m.on(ev, stop);
  // A mouse's right click; a phone also sends this after a long press — once is enough.
  m.on('contextmenu', (e) => { e.preventDefault?.(); if (Date.now() - lastTouch > 1200) openSpot(e.lngLat); });
}

// The ask before something leaves the phone: what, to whom, when (route.js consentText). One at a time.
let askDone = null;
function ask({ title, lines, confirm, alt = '' }) {
  answerAsk(false);
  const ab = $('#ask-alt');
  if (ab) { ab.hidden = !alt; ab.textContent = alt; } // a second way to say yes (resolves 'alt')
  $('#ask-title').textContent = title;
  $('#ask-body').replaceChildren(...lines.map((l) => el('p', {}, l)));
  $('#ask-yes').textContent = confirm;
  $('#ask').hidden = false;
  return new Promise((resolve) => { askDone = resolve; });
}
function answerAsk(yes) {
  $('#ask').hidden = true;
  const done = askDone; askDone = null;
  done?.(yes === 'alt' ? 'alt' : !!yes);
}

/**
 * May this server be asked? Yes at once when the person already agreed to it; otherwise they
 * are told exactly what would be sent to whom and choose. The yes is remembered per server
 * (Settings › Getting there lists them, each with "Withdraw").
 */
async function ensureConsent(what, id, extra = {}) {
  const url = serviceUrl(app.prefs, id);
  const host = serverHost(url);
  if (hasConsent(app.prefs, host)) return true;
  const svc = ROUTE.services[id];
  // Who runs it is said only for an address we know: the built-in one, or the place-name search's suggested one.
  const known = url === svc.url || (id === 'names' && url === svc.suggest);
  if (!(await ask(consentText(what, host, { ...extra, operator: known ? svc.operator : '' })))) return false;
  await applyPref('routeConsent', { ...(app.prefs.routeConsent || {}), [host]: new Date().toISOString().slice(0, 10) });
  return true;
}

/** "Get real times": ONE request for the estimated places at the head of the list. Only ever from this tap. */
async function realTimes() {
  const mode = travelMode(), origin = app.originUsed;
  if (!origin || !serviceOn(app.prefs, mode)) return;
  const places = app.results.slice(0, ROUTE.tableMax).filter((r) => r.travel?.src === 'estimate').map((r) => ({ key: r.place.key, lat: r.place.lat, lon: r.place.lon }));
  if (!places.length) return;
  if (!(await ensureConsent('times', mode, { n: places.length }))) return;
  const host = serverHost(serviceUrl(app.prefs, mode));
  setStatus(`Asking ${host} for ${places.length} time${places.length === 1 ? '' : 's'}…`);
  const key = app.originKey;
  try {
    const r = await app.services.times(mode, origin, places);
    if (key !== app.originKey) return; // the starting point changed meanwhile: the answer is kept for when it returns
    app.travel.setServerTimes(r.times);
    const none = places.filter((p) => !r.times.has(p.key)).length;
    setStatus(`${r.asked ? `${host} measured ${r.times.size} place${r.times.size === 1 ? '' : 's'}` : 'Already on this device: nothing was sent'}${none ? ` · ${none} it could not reach keep their estimate` : ''}.`);
    runSearch();
  } catch (e) { setStatus(routeMessage(e), true); }
}

function redrawCard() { if (app.openResult && !$('#sheet').hidden) showCard(app.openResult); }

// ── where a way starts (2026-11-22: it started from "the middle of the searched area" with only the legend saying so) ──
/**
 * Route was tapped: from where? A spot the person chose, or their position, needs no question. With
 * neither, they are ASKED — their location (the usual permission, on this tap), or the middle of
 * the map (remembered until the page closes), with how to pick any other start, in words.
 * → {} (the list's own starting point) | { from } | null (not now).
 */
async function routeStart() {
  if (app.from || app.me || app.startChoice) return {};
  const a = await ask({ title: 'Route from where?', lines: ['eumaps does not know where you are yet.', 'With your location, the way starts where you stand. Without it, it starts from the middle of the map.', 'Any other start: open that place (search for it, or hold a finger on the map) and tap “Minutes from here” on its card.'], confirm: 'Use my location', alt: 'From the middle of the map' });
  if (a === 'alt') { app.startChoice = 'centre'; return {}; }
  if (!a) return null;
  const me = await whereAmI();
  return me ? { from: { lat: me.lat, lon: me.lon, name: 'Where you are' } } : null;
}
async function startThen(run) { const s = await routeStart(); if (s) run(s.from ? { from: s.from } : {}); }

/** "Change" on the From line: the same two starts, and the way drawn is found again from the one chosen. */
async function changeStart(res) {
  const p = res.place;
  const a = await ask({ title: 'Start from where?', lines: ['The way can start where you are, or at the middle of the map as it stands now.', 'Any other start: open that place (search for it, or hold a finger on the map) and tap “Minutes from here” on its card.'], confirm: 'Where I am', alt: 'The middle of the map' });
  if (!a) return;
  let from;
  if (a === 'alt') { const b = currentBounds(); from = { lat: (b.north + b.south) / 2, lon: (b.east + b.west) / 2, name: 'the middle of the map' }; app.startChoice = 'centre'; }
  else { const me = await whereAmI(); if (!me) return; from = { lat: me.lat, lon: me.lon, name: 'Where you are' }; }
  if (app.tplan?.key === p.key && !app.route?.coords) showTransit(res, { from });
  else showRoute(app.route?.key === p.key && app.route.mode ? app.route.mode : travelMode() === 'bike' ? 'bike' : 'walk', res, { from });
}

/**
 * The way to the open place, by `mode`: from the street network on this device where there is
 * one; otherwise ONE request to the routing server — after the ask, and only if servers are
 * allowed. The line goes on the map, the steps into the card.
 */
async function showRoute(mode = travelMode(), res = app.openResult, { from = null } = {}) {
  const origin = from || app.originUsed;
  if (!res || !origin) return;
  const p = res.place, key = p.key;
  const fail = (error) => { if (app.route !== ask) return; app.route = { key, mode, error }; drawRoute(); redrawCard(); };
  const ask = { key, mode, busy: true };
  app.route = ask;
  // one route on the map at a time: a transit journey drawn goes (its card part stays when it found none)
  if (app.tplan) { app.tplan = null; drawTransit(); }
  drawRoute(); redrawCard();
  let route = await app.travel.routeLocal(p, mode, origin);
  if (!route) {
    if (!serviceOn(app.prefs, mode)) return fail(app.travel.onDevice ? 'The street map on this device has no way there.' : 'No street map on this device here, and no routing server may be asked. The Google Maps buttons below give directions.');
    if (!(await ensureConsent('route', mode))) { if (app.route === ask) { app.route = null; drawRoute(); redrawCard(); } return; }
    try { route = await app.services.route(mode, origin, { lat: p.lat, lon: p.lon }); } catch (e) { return fail(routeMessage(e)); }
    if (!route) return fail('No way there was found.');
  }
  if (app.route !== ask) return; // closed, or another route asked for, meanwhile
  app.route = { key, ...route, mode, res, name: p.name || '', fromName: from?.name || '' };
  drawRoute(); redrawCard();
  // The way is drawn on the map: show some map if the card had all of it.
  if (stackedLayout() && app.divider && app.divider.height() < 140) app.divider.settle(Math.round($('.main').clientHeight * 0.42), { remember: false });
  // Bring the whole way into view when it is not (only the camera moves; the results stay).
  bringIntoView(route.coords, 17);
}


/**
 * Journeys by public transport to the open place. Where a timetable on this device covers the
 * way, they are worked out HERE (nothing is sent) — and, only if "Live delays" is switched on,
 * one request then asks the transit server about the chosen journey's trips. Elsewhere: ONE
 * request to the transit server, on this tap, after the ask.
 */
async function showTransit(res = app.openResult, { from = null } = {}) {
  const origin = from || app.originUsed;
  if (!res || !origin) return;
  if (app.travel?.cityAt(origin) && app.travel.cityAt(res.place)) return planTransit(null, res, { from });
  return askTransitServer(res, null, { from });
}

/**
 * On foot, by bike, by transit — chosen in the list's header or in a place's "Getting there": ONE
 * choice everywhere (the rows' minutes, the strip's Route, the way drawn). With a way drawn, the
 * same destination is routed again the new way at once (Jim, 2026-11-20: "changing walking /
 * biking / transit after pressing Start" was wacky — the old line stayed, the strip named the new
 * mode with the old minutes). A server is asked only where the old way was already a tap away
 * from asking it (showRoute / showTransit keep their asks).
 */
async function setMode(mode) {
  const drawn = (app.route?.coords || app.route?.busy) ? app.route : app.tplan && (app.tplan.result || app.tplan.busy) ? app.tplan : null;
  const dest = drawn?.res || (drawn && app.openResult?.place.key === drawn.key ? app.openResult : null);
  const was = travelMode();
  if (mode !== app.prefs.travelMode) await applyPref('travelMode', mode);
  if (travelMode() !== was) runSearch(); // the rows' minutes, the header, the strip
  if (!dest) return;
  if (mode === 'transit') {
    if (app.tplan?.key === dest.place.key && (app.tplan.result || app.tplan.busy) && !app.route?.coords) return;
    if (app.route) { app.route = null; drawRoute(); }
    showTransit(dest);
  } else {
    if (app.route?.key === dest.place.key && app.route.mode === mode && (app.route.coords || app.route.busy)) return;
    showRoute(mode, dest); // (it takes a drawn transit journey away: one way on the map at a time)
  }
}

/**
 * Journeys from the transit server: ONE request, on this tap, after the ask. Shown exactly as the
 * device's own journeys are (Jim, 2026-11-20: "transit isn't shown on the map, and timetables
 * aren't shown clearly"): each one a row with its times and line chips in the line's colour, the
 * chosen one drawn on the map (rides in their colours along their shapes, stops as rings, walks
 * dashed), its legs with platforms and stops, what the server knows live laid over it, and
 * "Leave at" / "Arrive by" — each change of those one more request, on that tap.
 */
async function askTransitServer(res = app.openResult, when = null, { from = null } = {}) {
  const origin = from || app.originUsed;
  if (!res || !origin || !serviceOn(app.prefs, 'transit')) return;
  const p = res.place, key = p.key;
  if (!(await ensureConsent('transit', 'transit'))) return;
  when = when || (app.tplan?.key === key ? app.tplan.when : null) || { mode: 'now', time: '' };
  const t = { key, when, busy: true, sel: 0 };
  app.tplan = t; app.transit = null; drawTransit(); redrawCard();
  let r;
  try {
    const at = when.mode === 'now' ? null : whenMoment(when, app.tz);
    r = await app.services.transit(origin, { lat: p.lat, lon: p.lon }, at ? { at, arriveBy: when.mode === 'arrive' } : null);
  } catch (e) {
    if (app.tplan === t) { app.tplan = { key, when, error: routeMessage(e) }; redrawCard(); }
    return;
  }
  if (app.tplan !== t) return; // another place or another time meanwhile
  const rows = r.journeys.map((j, i) => ({ j: j.journey, live: r.live?.[i] || null })).filter((x) => x.j);
  if (!rows.length && r.journeys.length) { app.tplan = null; app.transit = { key, ...r }; redrawCard(); return; } // an answer without legs: as lines
  const journeys = rows.map((x) => x.j);
  const result = { journeys, walk: r.walk, city: null, server: { host: r.host, credit: r.credit, at: r.at, live: rows.some((x) => x.live?.anyLive) } };
  const sel = journeys.length ? bestJourney(journeys, when.mode === 'arrive') : 0;
  app.tplan = { key, when, result, sel, live: rows[sel]?.live ? { ...rows[sel].live, host: r.host, credit: r.credit } : null, liveRows: rows.map((x) => x.live), liveHost: r.host, res, name: p.name || '', fromName: from?.name || '' };
  if (journeys.length && app.route) { app.route = null; drawRoute(); }
  drawTransit(); redrawCard();
  if (journeys.length) bringIntoView(journeyCoords(journeys[sel]));
}

/** "Leave now" / "Leave at HH:MM" / "Arrive by HH:MM" → the moment, on the clocks of the timetable's city (today, or tomorrow when that time has passed). */
function whenMoment(when, tz) {
  const now = Date.now();
  if (!when || when.mode === 'now' || !/^\d\d:\d\d$/.test(when.time || '')) return now;
  const { y, m, d } = localOf(now, tz);
  const [hh, mm] = when.time.split(':').map(Number);
  let t = momentOf(y, m, d, hh * 3600 + mm * 60, tz);
  if (t < now - 3600000) t = momentOf(y, m, d + 1, hh * 3600 + mm * 60, tz);
  return t;
}

/** The journey chosen first: the earliest arrival (fewest changes on a tie) — for arrive-by, the latest departure. */
function bestJourney(list, arriveBy) {
  let b = 0;
  list.forEach((j, i) => { const o = list[b]; if (arriveBy ? j.dep > o.dep || (j.dep === o.dep && j.changes < o.changes) : j.arr < o.arr || (j.arr === o.arr && j.changes < o.changes)) b = i; });
  return b;
}

function transitFeatures() { const t = app.tplan; return journeyFeatures(t?.result?.journeys?.[t.sel || 0] || null, t?.result?.city?.tz || app.tz); }
function drawTransit() { app.map?.getSource(TRANSIT_SRC)?.setData(transitFeatures()); app.stopPopup?.remove(); drawRoutePill(); }

/**
 * The route drawn on the map stays until the person closes it: this pill on the map says what is
 * drawn (the lines and times, or the way on foot / by bike) and to where; a tap brings that place's
 * card back, its × takes the route away.
 */
function drawRoutePill() {
  const pill = $('#route-pill');
  syncRouteFocus();
  syncNav();
  syncHistory();
  if (!pill) return;
  if (app.nav) { drawNavPill(pill); return; }
  const t = app.tplan, j = t?.result?.journeys?.[t.sel || 0];
  const r = app.route?.coords ? app.route : null;
  if (!j && !r) { pill.hidden = true; pill.replaceChildren(); return; }
  const tz = t?.result?.city?.tz;
  const what = j
    ? [...j.legs.filter((l) => l.kind === 'ride').map((l) => el('span', { class: 'line-chip', style: `background:${lineColor(l.route)};color:${lineText(l.route)}` }, lineLabel(l.route))), el('span', { class: 'rp-text' }, `${hm(j.dep, tz)} → ${hm(j.arr, tz)}${t.name ? ` · ${t.name}` : ''}`)]
    : [icon(r.mode === 'bike' ? 'bike' : 'walk'), el('span', { class: 'rp-text' }, `${r.seconds ? `${Math.max(1, Math.round(r.seconds / 60))} min` : r.mode === 'bike' ? 'By bike' : 'On foot'}${r.name ? ` · ${r.name}` : ''}`)];
  const res = j ? t.res : r.res;
  pill.replaceChildren(
    el('button', { type: 'button', class: 'rp-open', dataset: { act: 'route-pill-open' }, title: 'Show this route’s place', onClick: () => { if (!res) return; if (res.place.loose) openLoose(res.place); else openPlace(app.results.find((x) => x.place.key === res.place.key) || res, { reveal: false }); bringIntoView(j ? journeyCoords(j) : r.coords); } }, ...what),
    el('button', { type: 'button', class: 'rp-start', dataset: { act: 'nav-start' }, title: 'Follow this route while you go: the map follows you, the minutes left and the arrival are worked out again', onClick: startNav }, 'Start'),
    el('button', { type: 'button', class: 'rp-close', dataset: { act: 'route-pill-close' }, 'aria-label': 'Close the route', title: 'Close the route', onClick: closeRoutes }, icon('close')));
  pill.classList.remove('is-nav');
  pill.hidden = false;
}

// ── following a route (Jim, 2026-11-21: "light turn-by-turn navigation … doesn't have to be crazy") ──
// Start (the pill) follows the drawn way with the fixes the location dot already receives — only while
// eumaps is in front (the watch stops in the background, and following resumes on return). The map keeps
// you in its middle until a hand moves it (then "Recentre"); the passed part is greyed; the minutes left
// and the arrival are worked out again on every fix; off the way, "Route again from here" (one tap: the
// same asks as any route). A transit journey says the leg you are on, the stop to get off at and the next
// change. It stops with the route's ×, Clear route, a new route, or after NAV.maxMs.

/** What is drawn now, as a way to follow: { kind, obj, … } | null. */
function currentWay() {
  const t = app.tplan, j = t?.result?.journeys?.[t.sel || 0];
  if (j) return { kind: 'transit', obj: j, journey: j, live: t.live?.legs ? t.live : null, res: t.res, name: t.name || '' };
  const r = app.route;
  if (r?.coords?.length > 1) return { kind: r.mode === 'bike' ? 'bike' : 'walk', obj: r, coords: r.coords, seconds: r.seconds, metres: r.metres, res: r.res, name: r.name || '' };
  return null;
}

function navFeatures() {
  const st = app.nav?.state;
  return { type: 'FeatureCollection', features: st?.passed?.length > 1 ? [{ type: 'Feature', geometry: { type: 'LineString', coordinates: st.passed }, properties: {} }] : [] };
}
function drawNav() { app.map?.getSource(NAV_SRC)?.setData(navFeatures()); }

/** Start (a tap): follow the drawn way. Location as for ◎ — the same permission, nothing more. */
function startNav() {
  const way = currentWay();
  if (!way) return;
  app.nav = { way, follow: new Follow(way), sig: way.obj, free: false, state: null, started: Date.now() };
  app.navRestart = false;
  if (!navigator.geolocation) { setStatus('Location is not available here. The route stays drawn.', true); app.nav = null; drawRoutePill(); return; }
  app.watching = true;
  if (app.watchId == null && !document.hidden) app.watchId = navigator.geolocation.watchPosition(setMe, (err) => { if (err.code === 1 && app.nav) { stopNav(); setStatus('Location is not allowed for eumaps. The route stays drawn.', true); } }, { enableHighAccuracy: true, maximumAge: 10000 });
  if (app.me && Date.now() - app.me.at < 60000) navStep(true);
  else setStatus('Following the route, waiting for your position…');
  drawRoutePill();
}

function stopNav() {
  if (!app.nav) return;
  app.nav = null; app.navRestart = false;
  drawNav();
  const pill = $('#route-pill');
  if (pill) pill.classList.remove('is-nav');
}

/** The drawn way changed: a new route (asked for by "Route again") is followed in turn; anything else ends following. */
function syncNav() {
  const way = currentWay();
  if (app.nav) {
    if (way && way.obj === app.nav.sig) { if (way.kind === 'transit') app.nav.follow.way.live = way.live; return; }
    const busy = app.route?.busy || app.tplan?.busy;
    if (app.navRestart && busy) return; // being routed again: keep following what there is
    if (app.navRestart && way) { startNav(); return; }
    stopNav();
  }
}

/** A fix while following: the way cut at you, the minutes again; the map keeps you in view. */
function navStep(first = false) {
  const n = app.nav;
  if (!n || !app.me) return;
  if (n.follow.expired()) { stopNav(); drawRoutePill(); notify('Stopped following the route (a long while since Start).'); return; }
  n.state = n.follow.update({ lat: app.me.lat, lon: app.me.lon, accuracy: app.me.accuracy }, Date.now());
  // On a journey from the timetable on this device, the city's own live feed is read again once a minute while following (nothing is sent with it).
  if (n.way.kind === 'transit' && app.tplan?.result?.city && Date.now() - (app.tplan.liveCheckedAt || 0) > 60000 && feedCity(app.tplan.result.city)) checkLive({ quiet: true });
  drawNav();
  if (!n.free && app.map) {
    app.selfMove = true;
    try { app.map.easeTo({ center: [app.me.lon, app.me.lat], ...(first ? { zoom: Math.max(app.map.getZoom(), 16.5) } : {}), duration: first ? 500 : 700 }); } catch { /* a map with no size yet */ }
  }
  if (first) setStatus('');
  drawNavPill($('#route-pill'));
}

/** Off the way (or a ride missed): the same destination, routed again from where you are — one tap, the usual asks. */
function rerouteNav() {
  const n = app.nav;
  if (!n || !app.me) return;
  const from = { lat: app.me.lat, lon: app.me.lon, name: 'Where you are' };
  app.navRestart = true;
  if (n.way.kind === 'transit') showTransit(n.way.res, { from });
  else showRoute(n.way.kind, n.way.res, { from });
}

/** The pill while following: minutes left and arrival, the leg (transit), off the way, Recentre, Stop. */
function drawNavPill(pill) {
  const n = app.nav;
  if (!pill || !n) return;
  const st = n.state, way = n.way, tz = way.kind === 'transit' ? app.tplan?.result?.city?.tz || app.tz : app.tz;
  const t = (ms) => hm(ms, tz);
  let head, sub = null;
  if (!st) head = 'Following, waiting for your position…';
  else if (st.arrived) head = `You are there${way.name ? ` · ${way.name}` : ''}`;
  else head = st.arriveAt != null ? `${minutesWords(st.remainingS)} · arrive ${t(st.arriveAt)}${way.kind !== 'transit' ? ` · ${fmtDistance(st.remainingM, units())}` : ''}` : 'Arrival unknown';
  const L = st?.leg;
  if (st && !st.arrived && way.kind === 'transit' && L) {
    const chipOf = (l) => el('span', { class: 'line-chip', style: `background:${lineColor(l.route)};color:${lineText(l.route)}` }, lineLabel(l.route));
    const inMin = (ms) => { const m = Math.round((ms - Date.now()) / 60000); return m <= 0 ? 'now' : `in ${m} min`; };
    const plat = (s) => (s?.platform ? `, platform ${s.platform}` : '');
    const live = (k) => { const x = way.live?.legs?.find((y) => y.leg === k); return x?.cancelled ? ' · cancelled' : x?.live && Math.abs(x.depDelay) >= 60 ? ` (${x.depDelay > 0 ? '+' : ''}${Math.round(x.depDelay / 60)} min)` : ''; };
    if (L.missed) sub = [chipOf(L.next.leg), ` left at ${t(L.next.leg.dep)}. Plan again from here`];
    else if (L.waiting) sub = ['Wait for ', chipOf(L.ride.leg), `${L.ride.leg.head ? ` → ${L.ride.leg.head}` : ''} · ${t(L.ride.leg.dep)} (${inMin(L.ride.leg.dep)})${plat(L.ride.leg.from)}${live(L.ride.k)}`];
    else if (L.ride) sub = ['On ', chipOf(L.ride.leg), ` · get off at ${L.ride.leg.to.name} (${L.stopsLeft ? `${L.stopsLeft} stop${L.stopsLeft === 1 ? '' : 's'}, ` : ''}${t(L.ride.leg.arr)})`, ...(L.next ? [' · then ', chipOf(L.next.leg), ` ${t(L.next.leg.dep)}${plat(L.next.leg.from)}`] : [])];
    else if (L.next) sub = [`Walk to ${L.next.leg.from.name} · `, chipOf(L.next.leg), ` leaves ${t(L.next.leg.dep)} (${inMin(L.next.leg.dep)})${plat(L.next.leg.from)}${live(L.next.k)}`];
    else sub = [`Walk to ${way.name || 'the place'}`];
  }
  const off = st?.offRoute && !st.arrived;
  const again = off || L?.missed;
  pill.replaceChildren(
    el('div', { class: 'rp-nav', dataset: { line: 'nav' } },
      el('div', { class: 'rp-head' }, icon(way.kind === 'transit' ? 'transit' : way.kind === 'bike' ? 'bike' : 'walk'), el('span', { class: 'rp-text' }, head)),
      sub ? el('div', { class: 'rp-sub', dataset: { line: 'nav-leg' } }, ...sub) : null,
      off ? el('div', { class: 'rp-sub rp-off', dataset: { line: 'nav-off' } }, `Off the route (${fmtDistance(st.off, units())} away).`) : null,
      el('div', { class: 'rp-acts' },
        again ? el('button', { type: 'button', class: 'btn tonal small', dataset: { act: 'nav-reroute' }, onClick: rerouteNav }, 'Route again from here') : null,
        n.free ? el('button', { type: 'button', class: 'btn text small', dataset: { act: 'nav-recentre' }, onClick: () => { n.free = false; navStep(); } }, 'Recentre') : null,
        el('button', { type: 'button', class: 'btn text small', dataset: { act: 'nav-stop' }, title: 'Stop following (the route stays drawn)', onClick: () => { stopNav(); drawRoutePill(); } }, st?.arrived ? 'Done' : 'Stop'),
        el('button', { type: 'button', class: 'rp-close', dataset: { act: 'route-pill-close' }, 'aria-label': 'Close the route', title: 'Close the route', onClick: closeRoutes }, icon('close')))));
  pill.classList.add('is-nav');
  pill.hidden = false;
}

/**
 * A way drawn on the map is what the person is looking at: the other places' dots and names step
 * back (faded, still there and tappable), the place it leads to stays bright — a tram line under a
 * thousand bright dots could not be seen (Jim, 2026-11-20: "transit isn't shown on the map").
 */
function syncRouteFocus() {
  const m = app.map;
  if (!m?.getLayer?.('eumaps-places-dot')) return;
  const on = !!(app.route?.coords || app.tplan?.result?.journeys?.length);
  if (on === app.routeFocus) return;
  app.routeFocus = on;
  try {
    if (!app.dotPaint) app.dotPaint = { o: m.getPaintProperty('eumaps-places-dot', 'circle-opacity'), so: m.getPaintProperty('eumaps-places-dot', 'circle-stroke-opacity'), g: m.getPaintProperty('eumaps-places-glow', 'circle-opacity') };
    const faded = ['case', ['==', ['get', 'rank'], 'active'], 1, 0.28];
    m.setPaintProperty('eumaps-places-dot', 'circle-opacity', on ? faded : app.dotPaint.o);
    m.setPaintProperty('eumaps-places-dot', 'circle-stroke-opacity', on ? faded : app.dotPaint.so);
    m.setPaintProperty('eumaps-places-glow', 'circle-opacity', on ? 0 : app.dotPaint.g);
    for (const id of [...LABEL_LAYERS.slice(0, 3), NUM_LAYER]) if (m.getLayer(id)) m.setLayoutProperty(id, 'visibility', on ? 'none' : 'visible');
  } catch { /* a style without our layers yet: set again on the next draw */ app.routeFocus = undefined; }
}

/** The pill's ×: the drawn route (on foot, by bike or by transit) goes, and with it its part of the card. */
function closeRoutes() {
  app.stopPopup?.remove();
  app.route = null; app.tplan = null;
  drawRoute(); drawTransit(); redrawCard();
}

/** A tap on a stop of the drawn journey: its name, the line and the times there, in a small bubble on the map. */
function onStopTap(e) {
  const f = e.features?.[0];
  if (!f) return;
  app.stopTapAt = Date.now();
  showStopPopup(f.properties, f.geometry.coordinates);
}
function showStopPopup(props, lngLat) {
  const w = stopWords(props, app.tplan?.result?.city?.tz || app.tz);
  app.stopPopup?.remove();
  try {
    app.stopPopup = new maplibregl.Popup({ closeButton: true, closeOnClick: true, offset: 10, maxWidth: '260px' })
      .setLngLat(lngLat)
      .setDOMContent(el('div', { class: 'stop-pop', dataset: { line: 'stop-pop' } }, el('strong', {}, w.where), el('div', {}, w.line), el('div', { class: 'sub' }, w.when)))
      .addTo(app.map);
  } catch { app.stopPopup = null; setStatus(`${w.where} · ${w.line} · ${w.when}`); }
  return w;
}

/** Bring a set of coordinates into view when part of it is off the window (only the camera moves). */
function bringIntoView(coords, maxZoom = 16) {
  if (!coords?.length) return;
  if (stackedLayout() && app.divider && app.divider.height() < 140) app.divider.settle(Math.round($('.main').clientHeight * 0.42), { remember: false });
  try {
    if ($('#map-wrap').classList.contains('is-collapsed')) return;
    // In view means clear of what lies over the map: the status line at the top, the tools on the
    // right, the route's own pill at the bottom — not merely somewhere inside the window.
    const r = windowRect(), pad = { top: 44, bottom: 64, left: 24, right: 64 };
    const inside = coords.every(([lon, lat]) => { const pt = app.map.project([lon, lat]); return pt.x >= pad.left && pt.x <= r.width - pad.right && pt.y >= r.top + pad.top && pt.y <= r.bottom - pad.bottom; });
    if (inside) return;
    const lons = coords.map((c) => c[0]), lats = coords.map((c) => c[1]);
    app.selfMove = true; // the app brought the way into view: not a person looking elsewhere
    app.map.fitBounds([[Math.min(...lons), Math.min(...lats)], [Math.max(...lons), Math.max(...lats)]], { padding: { top: pad.top + r.top, bottom: pad.bottom + (r.mapH - r.bottom), left: pad.left + 24, right: pad.right }, duration: 350, maxZoom });
  } catch { /* a map with no size yet */ }
}

/** Journeys from the timetable on this device to the open place, for `when`; the first drawn; live news asked if switched on. */
async function planTransit(when = null, res = app.openResult, { from = null } = {}) {
  const origin = from || app.originUsed;
  if (!res || !origin) return;
  const p = res.place, key = p.key;
  when = when || (app.tplan?.key === key ? app.tplan.when : null) || { mode: 'now', time: '' };
  const city = app.travel.cityAt(origin);
  const t = { key, when, busy: true, sel: 0 };
  app.tplan = t; drawTransit(); redrawCard();
  let r = null;
  try {
    r = await app.travel.transit.plan({ cities: app.travel.cities, from: { lat: origin.lat, lon: origin.lon, name: from ? 'Where you are' : app.originName || '' }, to: { lat: p.lat, lon: p.lon, name: p.name || '' }, at: whenMoment(when, city?.tz), arriveBy: when.mode === 'arrive' });
  } catch (e) { r = { ok: false, why: String(e?.message || e) }; }
  if (app.tplan !== t) return; // another place, another time, or cleared meanwhile
  if (!r.ok) {
    app.tplan = null;
    if (serviceOn(app.prefs, 'transit') && r.why === 'none') return askTransitServer(res, when, { from });
    app.tplan = { key, when, error: r.why === 'none' ? 'No timetable on this device covers this journey.' : `Could not work out journeys here (${r.why}).` };
    redrawCard(); return;
  }
  app.tplan = { key, when, result: r, sel: bestJourney(r.journeys, when.mode === 'arrive'), live: null, res, name: p.name || '', fromName: from?.name || '' };
  if (!r.journeys.length && r.walk && !r.outside) {
    // no ride is worth it: walking is the way — drawn like any walking route (the card says why)
    drawTransit(); redrawCard();
    const way = await app.travel.routeLocal(p, 'walk', origin).catch(() => null); // the street map on this device only: nothing is asked for this
    if (way?.coords && app.tplan?.result === r) { app.route = { key, ...way, mode: 'walk', res, name: p.name || '' }; drawRoute(); redrawCard(); bringIntoView(way.coords); }
    return;
  }
  if (r.journeys.length && app.route) { app.route = null; drawRoute(); } // one route on the map at a time
  drawTransit(); redrawCard();
  bringIntoView(journeyCoords(r.journeys[app.tplan.sel]));
  checkLive();
}

function selectJourney(i) {
  const t = app.tplan;
  if (!t?.result || i === t.sel) return;
  t.sel = i; t.live = null;
  // A server's journeys came with what it knows live: each its own (nothing more is asked).
  if (t.result.server) { const lv = t.liveRows?.[i]; t.live = lv ? { ...lv, host: t.result.server.host, credit: t.result.server.credit } : null; }
  drawTransit(); redrawCard();
  bringIntoView(journeyCoords(t.result.journeys[i]));
  if (!t.result.server) checkLive();
}

/** Live delays for the chosen journey: ONE request, only with the switch on and a connection; any failure keeps the scheduled times, quietly. */
async function checkLive({ quiet = false } = {}) {
  const t = app.tplan, j = t?.result?.journeys?.[t.sel || 0];
  if (!j) return;
  // The city's own live feed first (nothing about the journey is sent); the journey server only when there is none.
  const fc = t.result.city ? feedCity(t.result.city) : null;
  if (fc) {
    t.liveCheckedAt = Date.now();
    if (!quiet && !t.live?.legs) { t.liveHost = 'the city’s own feed'; t.live = { busy: true }; redrawCard(); }
    let st = null, lv = null;
    try { st = await app.rtFeeds.ensure(fc); } catch { st = null; }
    if (st?.live) {
      try { const r = await app.travel.transit.live({ cities: app.travel.cities, journey: j, at: Date.now() }); if (r?.ok) lv = { ...r, src: 'feed', source: fc.realtime.source || null, credit: feedCredit(fc.realtime.source) }; } catch { /* the scheduled times stay */ }
    }
    if (app.tplan !== t || t.result.journeys[t.sel] !== j) return;
    t.live = lv || { feedError: feedErrorWords(st?.error) };
    redrawCard(); drawRoutePill();
    return;
  }
  if (quiet || !liveServer(app.prefs) || navigator.onLine === false) return;
  t.liveHost = serverHost(liveServer(app.prefs));
  t.live = { busy: true }; redrawCard();
  try { const lv = await app.services.live(j); if (app.tplan === t && t.result.journeys[t.sel] === j) t.live = lv; }
  catch (e) { if (app.tplan === t) { t.live = null; t.liveFailed = String(e?.message || e); } } // kept for a look in the console, never shown
  if (app.tplan === t) redrawCard();
}

/**
 * One row per place: OSM often holds a shop twice (a point and its building, or two
 * mappers' points) under the same name a few steps apart. The fuller record stays.
 */
function oneOfEach(places) {
  const byName = new Map();
  const out = [];
  for (const p of places) {
    if (!p.name) { out.push(p); continue; }
    const k = `${p.name.toLowerCase().trim()}${p.general ? '|other' : ''}`; // a museum and the café of the same name inside it are two places
    const twins = byName.get(k);
    const i = twins ? twins.find((j) => Math.abs(out[j].lat - p.lat) < 0.00036 && Math.abs(out[j].lon - p.lon) < 0.00055) : undefined;
    if (i === undefined) { out.push(p); if (twins) twins.push(out.length - 1); else byName.set(k, [out.length - 1]); continue; }
    const size = (x) => Object.keys(x.tags || {}).length + (x.google ? 100 : 0);
    if (size(p) > size(out[i])) out[i] = p;
  }
  return out;
}

/**
 * What each chip brings here, under the current filters: how many listed places carry
 * its evidence. Every chip counts at its own weight, overrides aside, so a removed chip
 * says what it would add back and a suggested word that adds nothing can say so.
 */
function chipCounts(places, filters, ctx) {
  const counts = new Map();
  if (!app.parsed.chips.length) return counts;
  // No chip turned down or off: the list just computed is already that search.
  const results = Object.keys(app.state.chipOverrides).length ? searchPlaces(places, app.parsed.chips, filters, app.state.sort, ctx) : app.results;
  for (const r of results) {
    const seen = new Set();
    for (const e of r.evidence) if (e.chip && !seen.has(e.chip)) { seen.add(e.chip); counts.set(e.chip, (counts.get(e.chip) || 0) + 1); }
  }
  return counts;
}

/**
 * The line between answers and places found only through what the words suggested
 * (Japanese for "korean", Southeast Asian for "thai"), naming those suggestions.
 */
function relatedHeading(answers) {
  const labels = new Map(app.parsed.chips.map((c) => [c.key, c.label]));
  const via = [];
  for (const r of app.results) {
    if (r.tier < TIER.RELATED) continue;
    for (const e of r.evidence) { const l = labels.get(e.chip); if (l && !via.includes(l)) via.push(l); }
    if (via.length >= 3) break;
  }
  const q = app.state.query;
  const text = answers ? `Related${via.length ? `: ${via.slice(0, 3).join(', ')}` : ''}` : `Nothing for “${q}” itself here${via.length ? ` · related: ${via.slice(0, 3).join(', ')}` : ''}`;
  return el('div', { class: 'related-head' }, text);
}

/**
 * The line before places that might be it: they say only something broader ("Asian"
 * when searching Korean), or are places of a dish's own cuisine (Korean for bibimbap).
 */
function possibleHeading(answers) {
  // A name was typed: what follows only shares a word with it.
  if (app.parsed.unknown.length && app.results.some((r) => r.tier === TIER.POSSIBLE && r.nameVia)) return el('div', { class: 'related-head' }, 'With only part of that name');
  // Beyond food: places that only LIKELY have it — by their kind, no tag says so.
  if (app.results.some((r) => r.tier !== TIER.ANSWER && r.tier < TIER.RELATED && r.likely)) {
    return el('div', { class: 'related-head likely-head' }, `${answers ? 'Likely' : `Nothing here is tagged “${app.state.query}” · likely`}, not tagged: what these kinds of place usually offer, surest first`);
  }
  const chips = new Map(app.parsed.chips.map((c) => [c.key, c]));
  const says = [], kinds = [];
  for (const r of app.results) {
    if (r.tier === TIER.ANSWER) continue;
    if (r.tier >= TIER.RELATED) break;
    for (const e of r.evidence) {
      if (e.tier === 'possible' && e.says) { if (!says.includes(e.says)) says.push(e.says); }
      else if (!e.tier && chips.get(e.chip)?.origin === 'dish' && chips.get(e.chip).type === 'cuisine') { const l = chips.get(e.chip).label; if (!kinds.includes(l)) kinds.push(l); }
    }
  }
  const parts = [];
  if (kinds.length) parts.push(`${kinds.slice(0, 3).join(', ')} places`);
  if (says.length) parts.push(`say only ${says.slice(0, 3).join(', ')}`);
  const q = app.state.query;
  const text = `${answers ? 'Could be' : `Nothing says “${q}” itself here · could be`} “${q}”${parts.length ? `: ${parts.join(' · ')}` : ''}`;
  return el('div', { class: 'related-head' }, text);
}

/** The list stands still under a finger (Jim, 2026-12-20): what arrives while it is touched is drawn when it lifts. */
function initListHold() {
  const wrap = $('#list-wrap');
  let off = 0;
  const down = () => { clearTimeout(off); app.listHeld = true; };
  const up = () => { clearTimeout(off); off = setTimeout(() => { app.listHeld = false; if (app.listWaits) { app.listWaits = false; renderList(); } }, 150); }; // (after the tap has landed)
  wrap.addEventListener('touchstart', down, { passive: true });
  wrap.addEventListener('mousedown', down);
  for (const e of ['touchend', 'touchcancel', 'mouseup']) window.addEventListener(e, () => { if (app.listHeld) up(); }, { passive: true });
}

/**
 * NOTHING OF THAT NAME, said plainly, with how far it was looked for and the next step out (Jim,
 * 2026-12-20): null while there is one, while it is still being looked for, or when no name was typed.
 */
function nothingNamed() {
  if (!app.parsed.unknown.length || !typedName() || app.namedHere || !app.session.area || (app.nearName?.hits.length && app.nearName.query === app.state.query)) return null;
  if (app.liveInFlight || app.askPending || !app.areaSettled && !app.areaDeviceOnly) return null;
  if (gotoHits().some((h) => h.score >= 1)) return null; // a town or a street of that very name is listed
  const u = units(), asked = app.askedName === app.state.query, m = reachedM(), next = nextReach();
  return { words: `Nothing called “${app.state.query.trim()}” ${!asked ? 'among the places on this device' : m ? `within ${fmtDistance(m, u)}` : 'in this view'}`, act: asked ? 'wider' : 'ask-name', label: app.widerBusy ? `Looking within ${fmtDistance(next, u)}…` : asked ? (next ? `Look within ${fmtDistance(next, u)}` : '') : 'Look for it here', busy: !!app.widerBusy, run: asked ? lookWider : explicitSearch };
}
function nothingNamedRow(x, big = false) {
  return el(big ? 'div' : 'li', { class: 'none-named', dataset: { line: 'none-named' } }, el('div', { class: big ? 'big' : '' }, x.words),
    x.label && navigator.onLine !== false ? el('button', { type: 'button', class: 'btn tonal small', dataset: { act: x.act }, disabled: x.busy ? true : null, title: 'One request to OpenStreetMap, for this name only', onClick: x.run }, x.label) : null);
}

function renderList() {
  if (app.listHeld && app.listQuery === app.state.query) { app.listWaits = true; return; }
  const list = $('#list');
  const empty = $('#empty');
  const wrap = $('#list-wrap');
  const u = units();
  if (app.listQuery !== app.state.query) app.listLimit = 300;
  const shown = app.results.slice(0, app.listLimit);
  const answers = app.results.filter((r) => r.direct).length;
  // The list is rebuilt only when what it shows has changed: tiles and location fixes arrive
  // many times a minute, and a rebuild under a scrolling finger (or a text selection) is a jolt.
  const goto = gotoHits();
  const aName = !!app.state.query.trim() && app.parsed.unknown.length > 0 && app.remote?.q !== app.state.query;
  const canAskNames = aName && serviceOn(app.prefs, 'names');
  // No place-name server chosen (there is none by default): the device's own list is all that answers —
  // said quietly, with where the online search is switched on. Not said to someone who switched it off.
  const namesHere = aName && !canAskNames && app.prefs.nameAsk !== false && !serviceUrl(app.prefs, 'names');
  const ov = app.overview;
  const ovSig = ov ? [ov.total, ov.open, ov.cats.map((c) => c.n), ov.cuisines.slice(0, 12).map((c) => c.n), ov.thick?.dir, (app.state.filters.kinds || []).join()] : null;
  const farOut = !app.state.view || !!(app.map && app.map.getZoom() < MIN_ZOOM_FOR_PLACES);
  const none = app.state.query.trim() && !farOut ? nothingNamed() : null;
  const sig = JSON.stringify([none && [none.words, none.label], app.namedHere, farOut, !$('#search-area').hidden, app.filterNames, app.unfiltered, hasConsent(app.prefs, serverHost(serviceUrl(app.prefs, 'names'))), ovSig, app.state.query, u, app.results.length, answers, goto.map((h) => [h.name, Math.round((h.m || 0) / 10)]), canAskNames, namesHere, app.remote?.q === app.state.query ? app.remote.host : '', shown.map((r) => [r.place.key, r.tier, r.score, Math.round((r.distance || 0) / 10), r.hours.state, r.hours.until, r.hours.opens, r.hours.opensDay, r.evidence.length, r.place.thin ? 1 : 0, r.place.google?.rating, r.termsMatched?.length, r.travel?.min, r.travel?.src, r.arrive?.state])]);
  const same = sig === app.listSig && app.listQuery === app.state.query;
  const keepTop = app.listQuery === app.state.query ? wrap.scrollTop : 0;
  // Scrolled into the list: the row at its top stays where it is, whatever arrives above it.
  const anchor = keepTop > 0 && !same ? [...list.children].find((x) => x.dataset.key && x.getBoundingClientRect().bottom > wrap.getBoundingClientRect().top) : null;
  const anchorAt = anchor ? [anchor.dataset.key, anchor.getBoundingClientRect().top] : null;
  app.listSig = sig;
  app.listQuery = app.state.query;
  if (same) return;
  list.replaceChildren();
  const frag = document.createDocumentFragment();
  // Nothing searched: what is around here leads the list — kinds, cuisines, where places gather.
  if (ov && app.results.length) {
    const kinds = app.state.filters.kinds || [];
    frag.append(renderOverview(ov, {
      units: u,
      isOn: (c) => { const k = c.id === 'shop' ? FOOD_SHOPS : c.kinds; return kinds.length === k.length && k.every((x) => kinds.includes(x)); },
      onCat: toggleOverviewCat,
      onCuisine: (c) => searchKind(c.label),
    }));
  }
  // Places elsewhere by that name lead: whoever types "Dresden Hauptbahnhof" in Leipzig wants to go there —
  // unless places of that name are right here: then they lead, and the others follow them.
  const gotoRows = () => {
    const near = goto.filter((h) => h.near), far = goto.filter((h) => !h.near);
    const close = near.length && near.every((h) => h.level === 1);
    if (near.length) { frag.append(el('li', { class: 'goto-head' }, close ? 'Close to that name, nearby' : 'By that name, nearby')); for (const h of near) frag.append(renderGotoRow(h, { units: u, onGo: goTo })); }
    if (far.length) { frag.append(el('li', { class: 'goto-head' }, near.length || !far.every((h) => h.typo) ? 'By that name, elsewhere' : 'Close to that name')); for (const h of far) frag.append(renderGotoRow(h, { units: u, onGo: goTo })); }
    if (app.remote?.q === app.state.query && app.remote.hits.length) frag.append(el('li', { class: 'goto-credit' }, app.remote.credit));
  };
  // Places of that name right here lead, unless the one just beyond fits better: the whole name before one that only holds it.
  const nearTop = Math.max(0, ...goto.filter((h) => h.near).map((h) => h.level || 0)), hereTop = app.namedHere ? fitOf(app.results[0].place)?.level || 0 : 0;
  const namedFirst = app.namedHere > 0 && hereTop >= nearTop;
  if (goto.length && !namedFirst) gotoRows();
  if (none && shown.length) frag.append(nothingNamedRow(none));
  for (const [i, r] of shown.entries()) {
    if (namedFirst && goto.length && i === app.namedHere) gotoRows();
    const prev = i ? shown[i - 1].tier : TIER.ANSWER;
    if (app.state.query && r.tier !== TIER.ANSWER && (i === 0 || prev === TIER.ANSWER) && r.tier < TIER.RELATED) frag.append(possibleHeading(answers));
    if (app.state.query && r.tier === TIER.RELATED && (i === 0 || prev < TIER.RELATED)) frag.append(relatedHeading(answers || shown.some((x) => x.tier < TIER.RELATED)));
    const row = renderRow(r, { units: u, active: r.place.key === app.openKey, onOpen: openPlace, termCount: app.parsed.terms.length });
    if (r.place.google?.id && app.ratings.needs(r.place)) app.ratings.observe(row, r.place);
    frag.append(row);
  }
  if (namedFirst && goto.length && shown.length <= app.namedHere) gotoRows();
  if (app.results.length > shown.length) {
    const more = Math.min(300, app.results.length - shown.length);
    frag.append(el('li', { class: 'more-rows' }, el('button', { type: 'button', class: 'btn text', onClick: () => { app.listLimit += 300; app.listSig = ''; renderList(); renderMarkers(); } }, `Show ${more} more`)));
  }
  // A name nobody on this device knows: offer to ask the place-name server — on this tap only, after the ask.
  // (2026-11-22: a BUTTON right here — it used to be a pointer to Settings. No server is chosen by the app: with
  // none set, the button opens the one setting that switches the search on, and the search then runs.)
  const nameHost = serverHost(serviceUrl(app.prefs, 'names'));
  const askNames = () => el('button', { type: 'button', class: 'btn tonal small', dataset: { act: 'ask-names' }, title: 'One request, after you agree: only the words you typed are sent', onClick: searchNamesOnline }, `Search place names online${hasConsent(app.prefs, nameHost) ? '' : ' (asks once)'} · ${nameHost}`);
  const namesOnDevice = () => el('div', { class: 'names-here', dataset: { line: 'names-here' } }, el('div', {}, 'Names are looked up on this device only so far.'),
    el('button', { type: 'button', class: 'btn tonal small', dataset: { act: 'names-setup' }, title: 'Opens the one setting that switches the online name search on; nothing is sent before you agree', onClick: setUpNames }, 'Search place names online (asks once)'));
  if (canAskNames && app.results.length) frag.append(el('li', { class: 'goto-more' }, askNames()));
  else if (namesHere && app.results.length) frag.append(el('li', { class: 'goto-more' }, namesOnDevice()));
  list.append(frag);
  document.querySelector('[data-sort="google"]').hidden = !(app.googleRanks.size && app.googleKey === googleKey());
  syncOrderWords();
  const total = app.results.length;
  $('#count').textContent = total ? `${app.state.query ? `${answers} answer${answers === 1 ? '' : 's'}` : `${total} place${total === 1 ? '' : 's'}`}${app.session.mode === 'rigid' ? ' in this view' : app.session.wide && app.session.near ? ` within ${fmtDistance(app.session.area.round.m, u)}` : ''}` : '';
  if (!total) {
    empty.hidden = false;
    // (What was being typed into “Where to?” survives a redraw of these words.)
    const whereTyped = empty.querySelector('.where-box')?.value || '', whereFocus = !!document.activeElement?.classList?.contains('where-box');
    empty.replaceChildren();
    // The DOM's own append() writes null as the word "null": absent lines (thinNote) are dropped here.
    const say = (...nodes) => empty.append(...nodes.filter((n) => n != null && n !== false));
    const here = () => el('button', { type: 'button', class: 'btn tonal', dataset: { act: 'empty-locate' }, onClick: locate }, 'Use my location');
    const searchAgain = () => el('button', { type: 'button', class: 'btn tonal small', dataset: { act: 'empty-search' }, onClick: () => { if (searchHere('around')) scheduleGoogle(); } }, 'Search this area');
    if (app.filterNames?.length && app.unfiltered > 0) {
      // Places are here — the filters hide them all: say which, and offer the way out (never blame the map).
      say(el('div', { class: 'big', dataset: { line: 'filtered-out' } }, filterLine({ shown: 0, total: app.unfiltered, names: app.filterNames })),
        el('div', {}, 'Nothing here passes all of them.'),
        el('button', { type: 'button', class: 'btn tonal', dataset: { act: 'empty-clear-filters' }, onClick: clearFilters }, 'Clear filters'));
    } else if (farOut && !app.places.size) {
      // FIRST OPEN, no location, no place (2026-11-22): a question and a box to answer it in — not the whole world and "zoom in".
      const q = app.state.query.trim();
      if (!q) {
        const box = el('input', { type: 'search', class: 'where-box', name: 'where', placeholder: 'A town or an address', 'aria-label': 'Where to? A town or an address', enterkeyhint: 'search', autocomplete: 'off', spellcheck: 'false' });
        box.value = whereTyped;
        if (whereFocus) setTimeout(() => box.focus(), 0);
        say(el('div', { class: 'big' }, 'Where to?'),
          el('form', { class: 'where-form', role: 'search', dataset: { act: 'where' }, onSubmit: (e) => { e.preventDefault(); const t = box.value.trim(); if (!t) { box.focus(); return; } $('#q').value = t; setQuery(t, { push: true }); explicitSearch(); } }, box, el('button', { type: 'submit', class: 'btn tonal' }, 'Find')),
          el('div', {}, 'eumaps takes the map there, then lists the food and places around it. Or start from where you are:'), here());
      } else if (goto.length) {
        say(el('div', {}, 'Tap a place above: the map goes there, and its food and places are listed.'));
      } else if (!app.parsed.unknown.length) {
        // Words eumaps knows ("pizza") with the whole world on the map: it needs a place to look in.
        say(el('div', { class: 'big' }, `Where should eumaps look for “${q}”?`), el('div', {}, 'Zoom the map in to a city, or start from where you are:'), here());
      } else {
        say(el('div', { class: 'big' }, `“${q}” is not a place this device knows`),
          el('div', {}, canAskNames || namesHere ? 'An online search of place names can find it:' : 'Check the spelling, try the town’s name alone, or start from where you are:'));
        if (!canAskNames && !namesHere) say(here());
      }
    } else if (!app.places.size) {
      // The list only FOLLOWED the map here (nothing searched, nobody asked): say so, with the one tap that loads
      // it — it used to say "Waiting for the map and OpenStreetMap…" while nothing was on its way (2026-11-23).
      const followed = app.areaDeviceOnly && !app.liveInFlight && !app.askPending;
      say(el('div', { class: 'big' }, 'No places here yet'),
        el('div', { dataset: { line: 'no-places' } }, navigator.onLine === false ? 'This device is offline, and holds nothing for this part of the map.' : followed ? 'This part of the map is not on this device yet. A search here loads its places:' : 'Waiting for the map and OpenStreetMap…'),
        navigator.onLine === false || followed ? searchAgain() : null);
    } else if (!app.state.query) {
      say(el('div', { class: 'big' }, 'No food places around here'), el('div', {}, 'Look again where the map is now, or move it somewhere busier. The list follows the map.'), searchAgain());
    } else if (app.parsed.terms.length > 1 && app.state.match === 'all') {
      say(el('div', { class: 'big' }, 'Nothing here matches all of them'), el('div', {}, `“${app.parsed.terms.map((t) => t.raw).join('”, “')}”`), thinNote(),
        el('button', { type: 'button', class: 'btn tonal small', onClick: () => { app.state.match = 'any'; persist(); runSearch(); scheduleGoogle(); } }, 'Show places matching any'));
    } else if (goto.some((h) => h.near)) {
      // Not in the area searched, but places of that name are on this device just beyond it (listed above).
      say(el('div', { class: 'big' }, `“${app.state.query}” is not in the area searched`), el('div', {}, `${goto.every((h) => !h.near || h.level === 1) ? 'The closest names nearby are' : 'Places by that name nearby are'} listed above: a tap takes the map there.`));
    } else {
      if (none) say(nothingNamedRow(none, true), thinNote(), el('div', {}, `${notKnown()} If it is a name, check the spelling or move the map to where it is.`));
      else say(el('div', { class: 'big' }, `No matches for “${app.state.query}” here`), thinNote(), el('div', {}, app.parsed.unknown.length ? `${notKnown()} ` : '', 'Try a cuisine, a dish, a kind of place or a thing you need, or move the map to where more places are.'));
      // A word nobody knows: say what it means (kept on this device) — or, as a name, ask where it is.
      if (app.parsed.unknown.length) say(el('button', { type: 'button', class: 'btn tonal small', dataset: { act: 'teach' }, onClick: () => openKinds({ teach: app.parsed.unknown[0] }) }, `Tell eumaps what “${app.parsed.unknown[0]}” means`));
    }
    // …wherever nothing is listed, a name can still be asked after (on this tap only).
    if (canAskNames) say(askNames());
    else if (namesHere) say(namesOnDevice());
  } else empty.hidden = true;
  if (anchorAt) { const row = [...list.children].find((x) => x.dataset.key === anchorAt[0]); if (row) { wrap.scrollTop += row.getBoundingClientRect().top - anchorAt[1]; return; } }
  // Where the list was: the place saved in the URL on the first full draw, else where the finger left it.
  if (app.restoreScroll && shown.length) { wrap.scrollTop = app.restoreScroll; app.restoreScroll = 0; } else wrap.scrollTop = keepTop;
}

function renderMarkers() {
  // Every result gets its dot (they cost the GPU nothing), not just the rows listed so far:
  // a map with dots only around its centre reads as places missing.
  const hasQuery = !!app.state.query;
  const crowd = crowding(app.results.slice(0, 3000).map((r) => r.place));
  // The map's own order (markers.js mapPriority): open now first, then hours unknown, then closed — the list's order within each.
  const opens = app.results.slice(0, 3000).map(openRank);
  const prio = mapPriority(opens);
  app.placeFeatures = app.results.slice(0, 3000).map((r, i) => {
    const p = r.place;
    const rank = rankOf(i, p, { hasQuery, openKey: app.openKey, likely: r.likely }); // size, colour, opacity: markers.js
    return {
      type: 'Feature', id: i,
      geometry: { type: 'Point', coordinates: [p.lon, p.lat] },
      // order: the map's order (open first) — names are placed in it, so open places get the room. lead: 1 = named from the
      // district tier, 2 = also in the city tier (the first CITY_LABEL_N). open: 0 open now, 1 unknown, 2 closed. sort: what
      // is drawn on top — by rank, and within a rank an open dot over a closed one.
      // color: its kind's, always (markers.js CATEGORIES). core: the middle of the dot, filled by whether it is open now.
      properties: { key: p.key, name: p.name || '', rank, src: p.source, sort: { active: 3, top: 2, plain: 1, shop: 0, dim: 0, likely: 0 }[rank] * 3 + (2 - opens[i]), order: prio[i], open: opens[i], lead: prio[i] < CITY_LABEL_N ? 2 : prio[i] < LABEL_TOP_N ? 1 : 0, cat: categoryOf(p), color: CATEGORY_COLOR[categoryOf(p)], core: coreColor(CATEGORY_COLOR[categoryOf(p)], FILL[OPEN_STATES[opens[i]]]), crowd: Math.round(crowd[i] * 100) / 100 },
    };
  });
  app.map?.getSource(PLACES_SRC)?.setData({ type: 'FeatureCollection', features: app.placeFeatures });
}

// ── Google (through the proxy) ────────────────────────────────────────────
function scheduleGoogle() {
  clearTimeout(app.googleTimer);
  if (!app.proxy?.enabled || app.prefs.googleSearch === false || !app.state.query.trim()) { app.googleRanks = new Map(); app.googleQuery = ''; app.googleKey = ''; return; }
  app.googleTimer = setTimeout(runGoogle, 600);
}

/** Identity of the current Google question: the query, plus the mode when there are several terms. */
function googleKey() {
  const terms = splitTerms(app.state.query);
  return terms.length > 1 ? `${app.state.match}|${terms.join(',')}` : (terms[0] || '');
}

/**
 * Google's free IDs-only search for the current terms. All: one search for the terms
 * together. Any: one search per term (at most three, so a long list never multiplies
 * calls), merged by taking each list's next result in turn.
 */
async function googleIds(terms, bounds) {
  if (terms.length <= 1 || app.state.match === 'all') return (await app.proxy.searchIds(terms.join(' '), bounds)).ids || [];
  const lists = [];
  for (const t of terms.slice(0, 3)) lists.push((await app.proxy.searchIds(t, bounds)).ids || []);
  const out = [], seen = new Set();
  for (let i = 0; lists.some((l) => i < l.length); i++) for (const l of lists) if (i < l.length && !seen.has(l[i])) { seen.add(l[i]); out.push(l[i]); }
  return out;
}

async function runGoogle() {
  const terms = splitTerms(app.state.query);
  const key = googleKey();
  if (!terms.length || !app.map || !app.session.area) return;
  const bounds = app.session.area; // the searched area, like everything else — not wherever the map is now
  try {
    const ids = await googleIds(terms, bounds);
    if (key !== googleKey()) return;
    const osmPlaces = [...app.places.values()].filter((p) => p.source === 'osm');
    const { ranks, googleOnly, capHit } = await linkGoogleResults(ids || [], osmPlaces, app.proxy);
    for (const gp of googleOnly) app.places.set(gp.key, gp);
    app.googleRanks = ranks;
    app.googleQuery = terms.join(app.state.match === 'any' && terms.length > 1 ? ' or ' : ' ');
    app.googleKey = key;
    if (capHit) setStatus(`Google cap reached for ${capHit} this month: OSM results only.`);
    runSearch();
  } catch (e) {
    if (e instanceof CapReached) setStatus(`Google cap reached (${e.sku}): OSM results only.`);
    else setStatus(`Google via proxy failed: ${e.message}`, true);
  }
}

function onRatings(places, err) {
  if (err) { setStatus(`Ratings paused: ${err.message}`); return; }
  if (places.length) { runSearch(); if (app.openKey) { const r = app.results.find((x) => x.place.key === app.openKey); if (r) showCard(r); } }
}

// ── overlays ──────────────────────────────────────────────────────────────
/**
 * A place was tapped — on the map or in the list. Its card comes up as the low strip; a card
 * already up simply shows the new place (no closing step). The results are not touched.
 */
function openPlace(result, { reveal = true } = {}) {
  // A route drawn stays on the map while another place is looked at (its pill closes it); departures asked for another place go.
  if (app.transit && app.transit.key !== result.place.key) app.transit = null;
  app.openKey = result.place.key;
  if (!result.place.loose && app.spot) { app.spot = null; drawSpots(); } // a marked spot (or a place off the list) lasts as long as its card
  app.state.place = result.place.loose ? null : result.place.key; // …and is not something a link can reopen
  persist();
  rememberRecent(result.place);
  showCard(result);
  makeRoomForCard();
  if (reveal) revealOnMap(result.place);
  for (const li of document.querySelectorAll('.row')) li.classList.toggle('is-active', li.dataset.key === app.openKey);
  renderMarkers();
  if (result.place.google?.id) app.ratings.want(result.place);
  syncHistory();
}

/** A place as a few plain lines: its name, what it is, its address when OSM has one, and a map link. */
function sharePlace(place) {
  const what = place.label || [KINDS[place.kind] || place.kind, ...place.cuisines.slice(0, 3).map((c) => c.replace(/_/g, ' '))].join(' · ');
  // A spot or a place off the list is its coordinates: plain "lat,lng" and a geo: link any map app reads.
  const at = `${place.lat.toFixed(6)},${place.lon.toFixed(6)}`;
  // The local name first — it is what stands there and what a map finds — with the reader's form in brackets.
  const text = [nameLine(place, phoneLanguages()) || what, place.name ? what : null, streetAddress(place).line || null, ...(place.loose ? [at, `geo:${at}`] : []), googleMapsUrl(place)].filter(Boolean).join('\n');
  if (window.EumapsAndroid?.share) { window.EumapsAndroid.share(text); return; }
  // (Put away by the person: nothing to say. Anything else that stops it: the lines are copied instead, and that is said.)
  const copyInstead = () => copyText(text).then(() => notify('Copied. Paste it where you want to share it.'), () => setStatus('This browser cannot share or copy here.', true));
  if (navigator.share) { navigator.share({ title: place.name || 'eumaps', text }).catch((e) => { if (e?.name !== 'AbortError') copyInstead(); }); return; }
  // Nothing here shares: the same lines go to the clipboard, and the app says so.
  copyInstead();
}

/**
 * Bring a place into the map's view when it is outside it (a row tapped for somewhere streets
 * away). Only the camera moves: the results stay exactly as they were (onMoveEnd).
 */
function revealOnMap(place) {
  if (!app.map || windowRect().height < 40 || $('#map-wrap').classList.contains('is-collapsed')) return;
  const b = currentBounds();
  const mLat = (b.north - b.south) * 0.12, mLon = (b.east - b.west) * 0.12;
  if (place.lat > b.south + mLat && place.lat < b.north - mLat && place.lon > b.west + mLon && place.lon < b.east - mLon) return;
  app.selfMove = true; // the app showing a place: the list stays as it is
  app.map.easeTo({ center: [place.lon, place.lat], duration: 350 });
}

// ── next departures at a stop (Jim, 2026-11-20: "when's the next tram" — "the next departures should be clear") ──
const STOP_KINDS = new Set(['tram_stop', 'bus_stop', 'bus_station', 'station', 'subway', 'ferry_terminal', 'platform']);

/** Departures for a stop's card, from the timetable on this device: worked out once a minute, nothing sent. */
function stopDepartures(p) {
  const city = isStop(p) ? app.travel?.cityAt(p) : null;
  if (!city) return null;
  // The city's own live feed, where it has one: made fresh (at most once a minute) while this board is open; a new copy redraws it.
  const fc = feedCity(city);
  if (fc) {
    const before = app.rtFeeds.status(fc).fetchedAt;
    app.rtFeeds.ensure(fc).then((st) => {
      const d = app.deps;
      if (d?.key !== p.key) return;
      if (st.fetchedAt !== before) { d.at = 0; redrawCard(); }
      else if (!d.busy && !d.live && st.error && d.feedError !== feedErrorWords(st.error)) { d.feedError = feedErrorWords(st.error); redrawCard(); }
    }).catch(() => {});
  }
  const d = app.deps?.key === p.key ? app.deps : null;
  if (!d || (!d.busy && Date.now() - d.at > 60000)) {
    const at = Date.now();
    const mine = { key: p.key, at, busy: true, rows: d?.rows || [], stops: d?.stops || [], tz: d?.tz, live: d?.live || null, alerts: d?.alerts || [], source: fc?.realtime?.source || null };
    app.deps = mine;
    app.travel.transit.departures({ cities: app.travel.cities, lat: p.lat, lon: p.lon, at, radiusM: STOP_RADIUS[p.kind] || 150, n: 14 })
      .then((r) => {
        if (app.deps !== mine) return;
        const live = fc && r?.live ? r.live : null;
        const err = fc && !live ? app.rtFeeds.status(fc).error : '';
        app.deps = { key: p.key, at, busy: false, rows: r?.ok ? r.rows : [], stops: r?.ok ? r.stops : [], tz: r?.city?.tz, none: !r?.ok, live, alerts: live ? r.alerts || [] : [], source: fc?.realtime?.source || null, feedError: err ? feedErrorWords(err) : '' };
        redrawCard();
      })
      .catch(() => { if (app.deps === mine) { app.deps = { key: p.key, at, busy: false, rows: [], stops: [], none: true }; redrawCard(); } });
    clearTimeout(app.depsTimer);
    app.depsTimer = setTimeout(() => { if (app.openKey === p.key && !$('#sheet').hidden) redrawCard(); }, 61000);
  }
  return app.deps;
}
const STOP_RADIUS = { station: 300, bus_station: 200, subway: 250, named_place: 120 };

/** The kept city record with live feeds to read, when the switch allows them; else null. */
function feedCity(city) {
  if (!city || app.prefs.transitFeeds === false || !app.rtFeeds) return null;
  const rec = (app.travel?.cities || []).find((c) => c.id === city.id) || city;
  return feedsOf(rec).length ? rec : null;
}
/** A feed's failure as the end of "the city's live feed …". */
function feedErrorWords(e) { return e === 'offline' ? 'needs a connection' : e ? `${e}` : 'could not be read'; }
function feedCredit(src) { return src?.name ? `Live data: ${src.name}${src.licence ? ` (${src.licence})` : ''}.` : ''; }
/** A stop or a station: a place of that kind, or a stop's name tapped on the map (the map's own label: "Tram stop", "Railway"…). */
function isStop(p) { return STOP_KINDS.has(p.kind) || (p.source === 'label' && /\b(tram stop|bus stop|bus station|station|subway|halt|railway|tram|bus)\b/i.test(p.label || '')); }

function showCard(result) {
  app.openPlaceRef = result.place;
  app.openResult = result;
  const card = $('#sheet');
  const body = card.querySelector('.sheet-body');
  const keep = body && card.dataset.key === result.place.key ? body.scrollTop : 0;
  const p = result.place, mode = travelMode();
  const onDevice = !!app.travel?.onDevice, mayAsk = serviceOn(app.prefs, mode === 'transit' ? 'walk' : mode), canTransit = serviceOn(app.prefs, 'transit');
  const canPlan = !!(app.originUsed && app.travel?.cityAt(app.originUsed) && app.travel.cityAt(p));
  renderPlaceCard(card, result, {
    now: placesNow(p), // the hours table reads the place's clock, not the phone's
    // Getting there: minutes both ways, what a tap on them will do (and whom it would ask), what was asked for.
    go: app.originUsed && app.travel ? {
      mode, tz: app.tz,
      times: app.travel.both(p, result.distance),
      route: app.route?.key === p.key ? app.route : null,
      transit: app.transit?.key === p.key ? app.transit : null,
      transitPlan: app.tplan?.key === p.key ? app.tplan : null,
      canPlan, liveHost: canPlan && liveServer(app.prefs) ? serverHost(liveServer(app.prefs)) : '',
      onTransitWhen: (when) => (app.tplan?.result?.server ? askTransitServer(result, when) : planTransit(when, result)), onSelectJourney: selectJourney,
      routeHint: mode === 'transit' ? '' : onDevice ? 'A tap shows the way, from the street map on this device.' : mayAsk ? `No street map on this device here: a tap asks ${serverHost(serviceUrl(app.prefs, mode))} for that one route.` : 'No street map on this device here: the minutes are estimates.',
      canTransit, transitHost: canTransit ? serverHost(serviceUrl(app.prefs, 'transit')) : '',
      canOrigin: true, isOrigin: !!app.from && app.from.key === p.key,
      // Where the way starts, said above the steps, with the way to change it; transit that cannot answer says what to do.
      fromName: fromWords((app.route?.key === p.key && app.route.fromName) || (app.tplan?.key === p.key && app.tplan.fromName) || app.originName),
      onChangeFrom: () => changeStart(result),
      onGetTimetable: () => openSettings({ focus: 'timetables' }),
      // A way chosen here is THE way: the header and the rows follow (setMode), the old line goes.
      onRoute: (m) => startThen((o) => { if (m !== app.prefs.travelMode) setMode(m).then(() => { if (!(app.route?.key === p.key && app.route.mode === m)) showRoute(m, result, o); }); else showRoute(m, result, o); }),
      onTransit: () => startThen((o) => { if (app.travel?.cityAt(app.originUsed) && app.prefs.travelMode !== 'transit') setMode('transit').then(() => { if (app.tplan?.key !== p.key) showTransit(result, o); }); else showTransit(result, o); }),
      // The strip's own "Route": the way there by the minutes' mode, drawn on the map; a second tap clears it.
      // Whatever way is drawn to this place (on foot, by bike, by transit), a second tap clears it.
      onQuickRoute: () => {
        const here = (app.route?.key === p.key && !app.route.busy) || (app.tplan?.key === p.key && !app.tplan.busy);
        if (here) { closeRoutes(); return; }
        startThen((o) => { if (mode === 'transit') showTransit(result, o); else showRoute(mode, result, o); });
      },
      onOrigin: () => setFrom(app.from && app.from.key === p.key ? null : p),
    } : null,
    // The words to look for in reviews: the terms this place matched, or all of them.
    query: (result.termsMatched || splitTerms(app.state.query)).join(' '),
    units: units(),
    areaName: app.area.subdivisionName || app.area.countryName,
    // Knowledge by kind: what a place like this likely has inside (not for food places: their card is as it was), and what is usually true of its hours.
    likelyHere: p.general && p.kind !== 'named_place' ? app.knowledge.likelyHere(p, app.area.country) : [],
    hoursNote: app.knowledge.kindHours.get(p.kind) || '',
    departures: stopDepartures(p),
    here: p.here || [],
    saved: isSaved(p), onSave: toggleSaved,
    compare: p.kind === 'spot' ? null : { picked: app.compareA?.place.key === p.key, with: app.compareA && app.compareA.place.key !== p.key ? (app.compareA.place.name || app.compareA.place.label || 'the other place') : '', onClick: () => compareTap(result) },
    onCopyCoords: async (pl) => { const t = `${pl.lat.toFixed(6)}, ${pl.lon.toFixed(6)}`; try { await copyText(t); notify(`Copied ${t}`); } catch { setStatus('This browser cannot copy here.', true); } },
    full: app.cardFull,
    geoLinks: IN_ANDROID_APP,
    onClose: closePlace,
    onToggle: () => setCardFull(!app.cardFull),
    onShare: sharePlace,
    // the Android app with eusync's Nearby on: the place's map address opened on the computer (docs/DEVICE_LINK.md L1)
    onOpenOnComputer: window.EumapsAndroid?.nearbyOpen?.() ? (pl) => window.EumapsAndroid.openOnComputer(googleMapsUrl(pl), pl.name || pl.label || '') : null,
    onOpenUrl: openExternal,
    onCopyAndOpen: async (place, q) => {
      try { await copyText(q); notify(`Copied “${q}”. Paste it into the review search in Google Maps.`); } catch { notify(`Could not copy here. Type “${q}” into the review search in Google Maps.`); }
      openExternal(googleMapsUrl(place));
    },
  });
  card.hidden = false;
  // A way newly asked for (a route, journeys) leads the details: the card shows it from the top.
  const goSig = (app.route?.key === p.key ? `r${app.route.mode}` : '') + (app.tplan?.key === p.key ? 't' : '') + (app.transit?.key === p.key ? 's' : '');
  const fresh = goSig && card.dataset.go !== goSig;
  card.dataset.go = goSig;
  if (keep && !fresh) card.querySelector('.sheet-body').scrollTop = keep;
  $('#app').classList.add('has-card');
}

/** With "More" (or a flick up) the card's details have the screen but for this share of map. */
const CARD_FULL_SHARE = 0.22;
/** A card that comes up has at least this much room (its head, its actions, the start of its details). */
const CARD_MIN_PANE = 260;

/**
 * The card stands where the list stands. When there is too little of that (the list put away as
 * the bar at the bottom, or lowered almost to it), it is raised far enough for the card — and
 * goes back down when the card is put away.
 */
function makeRoomForCard() {
  if (!stackedLayout() || !app.divider) { syncCardFull(); return; }
  const maxH = app.divider.maxH();
  // On a short screen (a phone turned sideways, the keyboard up) the card takes at most 60 % — the
  // map keeps a window of at least 30 %: raising the card must never fold the map away (it read as
  // the map disappearing whenever a place was opened sideways).
  const room = Math.min(CARD_MIN_PANE, Math.round(maxH * 0.6));
  const pane = maxH - app.divider.height();
  if (pane < room) {
    if (app.paneBeforeCard == null) app.paneBeforeCard = app.divider.height();
    app.divider.settle(Math.max(48, Math.round(maxH * 0.3), Math.min(app.divider.openH(), maxH - room)), { remember: false });
  }
  syncCardFull();
}

/** "More" / "Less": the card's details get most of the screen, or go back to where the card stood. */
function setCardFull(full) {
  if (stackedLayout() && app.divider) {
    const main = $('.main').clientHeight;
    if (full) {
      if (app.preFullH == null) app.preFullH = app.divider.height();
      app.divider.settle(Math.min(app.divider.height(), Math.max(48, Math.round(main * CARD_FULL_SHARE))), { remember: false }); // a sliver, never folded away (under 40 px the bar folds it)
    } else {
      app.divider.settle(app.preFullH ?? app.divider.openH(), { remember: false, exact: app.preFullH != null });
      app.preFullH = null;
    }
  }
  app.cardFull = !!full;
  if (app.openResult && !$('#sheet').hidden) showCard(app.openResult);
}

/** After a pull by hand: the card counts as "full" when the map has been brought down to a sliver. */
function syncCardFull() {
  if (!stackedLayout() || !app.divider) return;
  const full = app.divider.height() <= $('.main').clientHeight * (CARD_FULL_SHARE + 0.04);
  if (!full) app.preFullH = null;
  if (full !== app.cardFull) { app.cardFull = full; redrawCard(); }
}

function closePlace() {
  $('#sheet').hidden = true;
  $('#app').classList.remove('has-card');
  // The way drawn to this place STAYS on the map (Jim, 2026-11-20) — its pill on the map closes it.
  if (app.transit && app.transit.key === app.openKey) app.transit = null;
  // Raised for the card: back where the list stood.
  if (app.paneBeforeCard != null && app.divider && stackedLayout()) app.divider.settle(app.paneBeforeCard, { remember: false, exact: true });
  app.paneBeforeCard = null;
  app.preFullH = null;
  app.pendingPlace = null;
  app.cardFull = false;
  app.openResult = null;
  if (app.spot) { app.spot = null; drawSpots(); }
  if (app.openKey) {
    app.openKey = null;
    app.openPlaceRef = null;
    app.state.place = null;
    persist();
    for (const li of document.querySelectorAll('.row.is-active')) li.classList.remove('is-active');
    renderMarkers();
  }
  syncHistory();
}

/** The order of the list in a few words, on the link that opens the whole rule (markers.js orderWords). */
function syncOrderWords() {
  const s = app.state;
  const t = orderWords({ hasQuery: !!s.query.trim(), sort: s.sort === 'google' && !document.querySelector('[data-sort="google"]')?.hidden ? 'google' : s.sort === 'google' ? 'evidence' : s.sort, general: !!app.parsed?.chips?.some((c) => c.general && !c.mixed), any: (app.parsed?.terms?.length || 0) > 1 && s.match === 'any', cats: activeCats().length > 0 });
  const b = $('#ranked-btn');
  if (b.textContent !== t) b.textContent = t;
}

// ── the legend: what size and opacity mean, said from the rule itself (markers.js) ──
function closeLegend() {
  $('#legend').hidden = true;
  $('#legend-btn').setAttribute('aria-expanded', 'false');
}
function toggleLegend() {
  const box = $('#legend');
  if (!box.hidden) { closeLegend(); return; }
  closeModals();
  const sort = app.state.sort === 'google' && !app.state.query ? 'evidence' : app.state.sort;
  const minutes = app.originUsed && app.results.length ? minutesLegend({ mode: travelMode(), ...app.travel.stats(app.results), originName: app.originName }) : '';
  const general = app.parsed.chips.some((c) => c.general), likely = app.results.filter((r) => r.likely).length;
  const cats = new Set(app.results.map((r) => categoryOf(r.place))), google = !!app.proxy?.enabled || app.results.some((r) => r.place.source === 'google');
  const lines = legendLines({ cats, google, hasQuery: !!app.state.query, sort, mode: app.session.mode, reachM: app.session.area?.round?.m, wide: !!(app.session.wide && app.session.near), fromMe: !!app.meUsed, minutes, fromName: app.from ? app.from.name : '', general, likely });
  if (app.saved.length) lines.push(['Stars', 'Your saved places (“Saved” under the search box lists them).']);
  renderLegend(box, lines, { onClose: closeLegend, cats: legendCategories(cats), key: legendKey({ hasQuery: !!app.state.query, general, likely, google }) });
  box.hidden = false;
  $('#legend-btn').setAttribute('aria-expanded', 'true');
}

// ── city timetables (transit/shelf.js) ────────────────────────────────────
function timetablesUrl() { return app.prefs.timetablesUrl?.trim() || TIMETABLES.catalogue; }

/** The shelf's list → the minutes and the card. */
async function refreshShelf() {
  const kept = await app.shelf.list();
  app.travel?.setCities(kept);
  // The Android app reads a city's live feeds for the page (an operator's address seldom allows a web page to read it): exactly these
  // addresses, nothing else, each with the headers its operator asks for (the catalogue's, from a closed list — realtime.js FEED_HEADERS).
  if (IN_ANDROID_APP) { try { window.EumapsAndroid?.realtimeFeeds?.(JSON.stringify(kept.flatMap((c) => feedsOf(c).map((f) => ({ url: f.url, headers: f.headers }))))); } catch { /* an older app */ } }
  app.cardDirty = true;
  return kept;
}

/**
 * The city the person is in (only known after their tap on the location button): its timetable comes
 * by itself, one city at a time, on any network — its size said in a quiet line; one not kept goes
 * after TIMETABLES.awayDays days away; the city here refreshes itself in its last week (Shelf.here).
 * Looked at when a fix arrives, at most every few minutes.
 */
const CITY_HERE_EVERY_MS = 5 * 60e3;
function cityHere() {
  const me = app.me;
  if (!me || !app.shelf || Date.now() - (app.cityHereAt || 0) < CITY_HERE_EVERY_MS) return;
  app.cityHereAt = Date.now();
  app.shelf.here({ lat: me.lat, lon: me.lon }, {
    onGet: (c, why) => setStatus(why === 'refresh' ? `Refreshing the ${c.name} timetable (${sizeWords(c.bytes)})…` : `Getting the ${c.name} timetable (${sizeWords(c.bytes)}) for journeys here…`),
    onDone: async (r, c, why) => {
      if (!r.ok) { setStatus(''); return; } // quietly: the next look tries again tomorrow
      await refreshShelf();
      setStatus(''); // the "Getting …" line is done
      notify(why === 'refresh' ? `${c.name} timetable refreshed.` : `${c.name} timetable on this device (${sizeWords(c.bytes)}): journeys here are worked out offline. Removed after ${TIMETABLES.awayDays} days away unless you keep it (Settings › Transit).`);
    },
    onGone: async (gone) => { await refreshShelf(); notify(`${gone.map((c) => c.name).join(', ')} timetable removed: ${TIMETABLES.awayDays} days away.`); },
  }).catch(() => {});
}

/** What Settings › Transit draws, with its actions; `draw` redraws Settings. */
function timetablesView(draw) {
  const tt = app.tt;
  const readList = async () => { tt.catalogue = { busy: true }; draw(); tt.catalogue = await app.shelf.catalogue(); draw(); return tt.catalogue; };
  const fetchCity = async (entry, done) => {
    tt.busy = { ...tt.busy, [entry.id]: 0 }; delete tt.notes[entry.id]; draw();
    let last = 0;
    const r = await app.shelf.get(entry, { onProgress: (f) => { tt.busy[entry.id] = f; if (f - last >= 0.1) { last = f; draw(); } } });
    const { [entry.id]: _gone, ...rest } = tt.busy; tt.busy = rest;
    tt.notes[entry.id] = r.ok ? done(r) : r.why;
    if (r.ok) await refreshShelf();
    draw();
  };
  return {
    kept: app.travel?.cities || [], catalogue: tt.catalogue, busy: tt.busy, notes: tt.notes, host: serverHost(timetablesUrl()), home: TIMETABLES.catalogue, now: Date.now(), here: app.me ? { lat: app.me.lat, lon: app.me.lon } : null,
    onOpen: () => readList(),
    onGet: (entry) => fetchCity(entry, (r) => `Kept on this device (${entry.name}). It works with no connection.`),
    onRemove: async (id) => { await app.shelf.remove(id, { byHand: true }); delete tt.notes[id]; await refreshShelf(); draw(); },
    onKept: async (id, on) => { await app.shelf.setKept(id, on); await refreshShelf(); draw(); },
    onKeepUp: async (id, on) => { await app.shelf.setKeepUp(id, on); await refreshShelf(); draw(); },
    // Refresh: read the list (a tap), fetch the city's newer file if there is one; the old one stays until the new one is whole.
    onRefresh: async (id) => {
      const city = (app.travel?.cities || []).find((c) => c.id === id);
      if (!city) return;
      const cat = await readList();
      if (!cat.ok) { tt.notes[id] = `The list could not be read: ${cat.why}. The timetable here stays as it is.`; draw(); return; }
      const newer = newerIn(cat, city);
      if (!newer) { tt.notes[id] = 'No newer timetable is on the list yet; this one stays.'; draw(); return; }
      await fetchCity(newer, () => `Refreshed: ${newer.name}.`);
    },
  };
}

/** One preference changed — in Settings or in the gear's menu: kept, and what it governs brought into line. */
async function applyPref(k, v) {
  app.prefs[k] = v;
  if (k === 'travelMode') syncModeSeg(); // at once: a search running while the setting is written already measures the new way
  await settings.set('prefs', app.prefs);
  if (k === 'tones') app.tones?.();
  if (k === 'mapStyle') { app.blankStyle = false; app.map.setStyle(styleUrl(), { diff: false }); }
  if (k === 'mapOverlays') syncOverlays();
  if (k === 'mapGlobe') syncProjection();
  if (k === 'foodLayerUrl') { setFoodLayer(); loadView(); }
  if (k === 'liveEndpoints') { app.overpass.setEndpoints(v); app.overpass.forgive(); }
  if (k === 'lazyRatings') app.ratings.enabled = v;
  if (k === 'googleSearch') scheduleGoogle();
  if (k === 'units') { try { app.scale?.setUnit(units()); } catch { /* no scale on this map */ } }
  if (k === 'travelMode') applyStateToControls();
  // The live switch IS the agreement for its server: the words beside it say what is sent to whom.
  if (k === 'transitLive' && v) { const host = serverHost(liveServer(app.prefs)); if (host && !hasConsent(app.prefs, host)) { app.prefs.routeConsent = { ...(app.prefs.routeConsent || {}), [host]: new Date().toISOString().slice(0, 10) }; await settings.set('prefs', app.prefs); } }
  if (k === 'transitLive' || k === 'transitFeeds') app.cardDirty = true;
  if (k === 'routeAsk' || k === 'transitAsk' || k === 'transitUrl' || k === 'routeWalkUrl' || k === 'routeBikeUrl' || k === 'routeConsent') app.cardDirty = true;
  if (k === 'timetablesUrl') app.tt.catalogue = null; // a list read from the old address no longer applies
  if (k === 'nameAsk' || k === 'nameSearchUrl') { app.remote = null; app.listSig = ''; }
  if (k === ROUTINE_PLACES_PREF) tellFamilyPlaces(app.saved, app.prefs);
}

/**
 * "Keep this area": the places of the searched area, fetched live, stay on this device like a
 * small baked region — never asked for again by themselves, there with no connection (keep.js).
 * It costs no request: it marks what the search already brought.
 */
async function keepHere() {
  if (!app.session.area) return;
  const subs = app.area?.subdivisions || [];
  const name = subs[subs.length - 1]?.name || app.area?.subdivisionName || app.area?.countryName || `${((app.session.area.north + app.session.area.south) / 2).toFixed(3)}, ${((app.session.area.east + app.session.area.west) / 2).toFixed(3)}`;
  const rec = await keepArea({ name, bounds: app.session.area }, app.overpass.db);
  if (rec) notify(`Saved for offline: ${rec.name}, ${rec.places} place${rec.places === 1 ? '' : 's'}, listed in Settings › Kept areas.`);
  else app.chips?.warn('Nothing here to save for offline yet. Search this area first.');
}

// THE GEAR (docs/FAMILY_UI.md §6): a tap drops down the quick settings; "Open settings" under them is the
// same Settings the mark opens. A tap anywhere else, Escape or Back puts the menu away.
function closeGearMenu() {
  $('#gear-menu').hidden = true;
  $('#gear').setAttribute('aria-expanded', 'false');
}
function initGearMenu() {
  const gear = $('#gear'), menu = $('#gear-menu');
  gear.addEventListener('click', () => {
    if (!menu.hidden) { closeGearMenu(); return; }
    closeModals();
    renderGearMenu(menu, {
      prefs: app.prefs,
      onChange: async (k, v) => { await applyPref(k, v); runSearch(); },
      keep: { enabled: !!(app.liveHere && app.session.area && app.areaSettled), onKeep: () => { closeGearMenu(); keepHere(); } },
      saved: { count: app.saved.length, onOpen: () => { closeGearMenu(); openKinds({ saved: true }); } },
      recent: { count: (app.recent || []).length, onOpen: () => { closeGearMenu(); openKinds({ recent: true }); } },
      mark: { onMark: () => { closeGearMenu(); const b = currentBounds(); openSpot({ lat: (b.north + b.south) / 2, lng: (b.east + b.west) / 2 }); } },
      onOpenSettings: () => { closeGearMenu(); openSettings(); },
    });
    menu.hidden = false;
    gear.setAttribute('aria-expanded', 'true');
  });
  document.addEventListener('pointerdown', (e) => { if (!menu.hidden && !e.target.closest('.gear-wrap')) closeGearMenu(); });
  document.addEventListener('keydown', (e) => { if (e.key === 'Escape' && !menu.hidden) { closeGearMenu(); gear.focus(); } });
}

async function openSettings(opts) {
  const panel = $('#settings');
  // focus: 'names' | 'timetables' — the one setting a button elsewhere led to: unfolded, scrolled to, marked.
  let focus = typeof opts?.focus === 'string' ? opts.focus : '';
  let usage = null, usageError = null;
  const draw = async () => {
    const [tiles, google, kept] = await Promise.all([db.count('tiles'), db.count('google'), keptAreas(app.overpass.db)]);
    renderSettings(panel, {
      focus,
      prefs: app.prefs, usage, usageError, proxyConfigured: !!app.prefs.proxyUrl,
      cacheInfo: `${app.baked ? `Places here come from the food layer baked ${app.baked}. ` : ''}${tiles} map tiles and ${google} Google records cached here.`,
      unknownTerms: app.parsed.unknown,
      kept, liveDefaults: app.overpass.cfg.endpoints,
      graphInfo: app.travel?.graph?.index ? `A street network for walking and cycling is on this device where the food layer is baked (${app.travel.graph.index.tiles.length} map tiles, baked ${app.travel.graph.index.baked}): there, minutes and routes are worked out here and nobody is asked.` : 'No street network is on this device.',
      taught: app.taught.map((t) => ({ token: t.token, label: KINDS[t.kind] || t.kind })),
      onForget: async (token) => { app.taught = app.taught.filter((t) => t.token !== token); await settings.set('taught', app.taught); app.knowledge.forgetLearned(token); draw(); runSearch(); },
      routinePlaces: canOfferRoutines() ? { on: !!app.prefs[ROUTINE_PLACES_PREF], count: app.saved.length } : null,
      record: app.record?.available ? {
        ...app.record.settingsView(), keptWords: KEPT_WORDS, how: RECORD_HOW,
        onSet: (on) => { app.record.set(on); draw(); },
        onBoot: (on) => { app.record.setBoot(on); draw(); },
        onSteps: () => { closeModals(); app.record.continueSteps(); },
        onOpenDays: () => app.record.openDays(),
      } : null,
      namesInfo: `${app.worldPlaces ? `Every country, and ${app.worldPlaces.places.length.toLocaleString('en')} cities and towns and ${app.worldPlaces.regions.length.toLocaleString('en')} provinces and states of the world (Natural Earth), are found by name on this device. ` : ''}${app.names?.ready ? `Towns, streets and major places of the baked regions are found by name on this device (${app.names.places.length} towns and villages, ${app.names.features.length} features): nobody is asked.` : 'No gazetteer (streets, villages, stations) is on this device.'}`,
      timetables: timetablesView(draw),
      onWithdraw: async (host) => { const c = { ...(app.prefs.routeConsent || {}) }; delete c[host]; await applyPref('routeConsent', c); if (host === serverHost(liveServer(app.prefs))) await applyPref('transitLive', false); draw(); },
      onRemoveKept: async (id) => { await removeKept(id, app.overpass.db); draw(); },
      onClose: closeModals,
      onChange: async (k, v) => {
        await applyPref(k, v);
        // The place-name search was switched on from the list's button: the search that was waiting for it runs now (after its ask).
        if ((k === 'nameSearchUrl' || k === 'nameAsk') && app.wantNames && app.wantNames === app.state.query.trim() && serviceOn(app.prefs, 'names')) { app.wantNames = ''; closeModals(); searchNamesOnline(); return; }
        if (k === 'proxyUrl' || k === 'proxyKey') { app.proxy = new Proxy({ baseUrl: app.prefs.proxyUrl, key: app.prefs.proxyKey }); app.ratings = new RatingsLoader(app.proxy, { enabled: app.prefs.lazyRatings !== false, onUpdate: onRatings }); usage = null; usageError = null; loadUsage(); }
        draw(); runSearch();
      },
      // Kept areas stay: they are what a person asked to hold on to. Nothing is fetched again
      // by clearing — the next search does that.
      onClearCache: async () => { await clearUnkept(app.overpass.db); await db.clear('areas'); draw(); },
      onRefreshUsage: () => { usage = null; usageError = null; draw(); loadUsage(); },
      onTeach: async (terms) => {
        try {
          const r = await app.proxy.expandTerm(terms.join(' '), { query: app.state.query, area: app.area });
          if (r?.entries?.length) { app.knowledge.addLearned(r.entries); notify(`Learned ${r.entries.length} new meaning${r.entries.length > 1 ? 's' : ''} for “${terms.join(' ')}”.`); runSearch(); }
          else notify(`Nothing was learned for “${terms.join(' ')}”.`);
        } catch (e) { app.chips?.warn(`Could not learn “${terms.join(' ')}”: ${e.message}`); }
        closeModals();
      },
    });
  };
  const loadUsage = async () => {
    if (!app.proxy.enabled) return;
    try { usage = await app.proxy.usage(); } catch (e) { usageError = e.message; }
    draw();
  };
  await draw();
  loadUsage();
  panel.hidden = false;
  $('#scrim').hidden = false;
  if (focus) {
    const sel = focus === 'names' ? (app.prefs.nameAsk === false ? '[data-pref="nameAsk"]' : '[data-act="use-osm-names"], [data-pref="nameSearchUrl"]') : '[data-line="tt-picker"]';
    focus = ''; // only the first drawing unfolds it: a later redraw leaves things as the person put them
    requestAnimationFrame(() => { const t = panel.querySelector(sel); if (!t) return; t.scrollIntoView({ block: 'center' }); t.classList.add('is-focus'); });
  }
}

// ── BACK (2026-11-22): one step at a time — following → the route → the card → the search → leave ──
/** One step back; false = nothing here to close (the Android app then steps back through searches, or leaves). */
function backOnce(opts) {
  const modal = !$('#settings').hidden || !$('#filters').hidden || !$('#kinds').hidden || !$('#layers').hidden || !$('#gear-menu').hidden || !$('#legend').hidden;
  const step = backStep({ ask: !$('#ask').hidden, modal, nav: !!app.nav, route: !!(app.route || app.tplan), card: !$('#sheet').hidden, cardFull: app.cardFull, query: opts?.keepSearch !== true && !!app.state.query.trim(), history: (app.searchPushes || 0) > 0 });
  if (step === 'ask') answerAsk(false);
  else if (step === 'modal') closeModals();
  else if (step === 'nav') { stopNav(); drawRoutePill(); notify('Stopped following. The route stays drawn.'); }
  else if (step === 'route') closeRoutes();
  else if (step === 'card-less') setCardFull(false);
  else if (step === 'card') closePlace();
  else if (step === 'search') { $('#q').value = ''; setQuery('', { push: false }); }
  else return false;
  syncHistory();
  return true;
}

// The browser's Back: while a card, a route or following is open, ONE extra history entry stands for
// "something is open here". Back lands on the entry under it → one step is closed (and the entry is
// put back while something is still open). Closed by hand, the entry is taken away again. The URL of
// whichever entry is current always says what is on screen (persist), so a link still reopens it.
const hist = { open: false, ignore: 0 };
function unwindable() { return !!(app.nav || app.route || app.tplan || !$('#sheet').hidden); }
function syncHistory() {
  const open = unwindable();
  try {
    if (open && !hist.open) { history.pushState({ eumaps: 'open' }, '', location.href); hist.open = true; }
    else if (!open && hist.open) { hist.open = false; hist.ignore++; history.back(); }
  } catch { /* a page without history (an embedded frame): Back simply leaves */ }
}
function onPopState() {
  if (hist.ignore) { hist.ignore--; forgetWritten(); persist(); return; }
  if (!hist.open) { app.searchPushes = Math.max(0, (app.searchPushes || 0) - 1); return; } // an earlier search: the hashchange that follows restores it
  hist.open = false;
  forgetWritten(); persist(); // this entry now says what is on screen…
  backOnce();                 // …and one thing closes
}

/** A door from outside (doorFromHash): the launcher's shortcuts, a navigation link from another app. */
function openDoor(door) {
  if (door.find) { closeModals(); const q = $('#q'); q.focus(); q.select?.(); return; }
  if (door.saved) { openKinds({ saved: true }); return; }
  if (door.nav) openDestination(door.nav);
  else app.chips?.warn('eumaps could not read the destination another app sent. Type it in the search box.');
}

/**
 * A destination handed over by another app (google.navigation:): its card comes up with Getting
 * there on show — the way itself is asked for by the person's own tap on Route (a routing server
 * is never asked from a link). Words instead of a point: a search for them.
 */
function openDestination(d) {
  if (!app.map) return;
  closeModals();
  if (d.lat == null) {
    $('#q').value = d.q; setQuery(d.q, { push: true }); explicitSearch();
    notify(`Looking for “${d.q}”, sent by another app. Open it from the list, then tap Route.`);
    return;
  }
  const place = { key: `goto:${d.lat.toFixed(5)},${d.lon.toFixed(5)}`, source: 'goto', osm: null, kind: 'named_place', label: 'Destination', name: d.name || '', lat: d.lat, lon: d.lon, cuisines: [], diet: {}, names: {}, tags: {}, hours: null, hoursRaw: null, general: true };
  app.searchOnArrive = true; // as any link to somewhere: the places around it are listed
  app.map.jumpTo({ center: [d.lon, d.lat], zoom: Math.max(15, Math.min(app.map.getZoom(), 17)) });
  app.cardDirty = true;
  openLoose(place);
  setCardFull(true);
  notify(`Destination from another app${d.name ? `: ${d.name}` : ''}. Tap Route for the way${d.mode === 'drive' ? '. Driving is “Drive (in Google Maps)” under Getting there' : ''}.`);
}

/** Put away what sits OVER the app (settings, filters, the gear's menu, the legend). The place card is not one of them. */
function closeModals() {
  closeGearMenu();
  closeLegend();
  $('#settings').hidden = true;
  $('#kinds').hidden = true;
  $('#layers').hidden = true;
  $('#layers-btn').setAttribute('aria-expanded', 'false');
  $('#filters').hidden = true;
  $('#filters-btn').setAttribute('aria-expanded', 'false');
  $('#scrim').hidden = true;
}

/** How old the place the dot stands on is, in words; '' while it is of now (a running watch says when you move: until then you are there). */
function meAge() { return !app.me || (app.me.sure && app.watchId != null) ? '' : window.eumapsFirst?.age(app.me.at) || ''; }

function meFeatures() {
  const me = app.me;
  if (!me) return { type: 'FeatureCollection', features: [] };
  const features = [{ type: 'Feature', geometry: { type: 'Point', coordinates: [me.lon, me.lat] }, properties: { age: app.meWords = meAge() } }];
  if (me.accuracy > 0 && Math.abs(me.lat) < 85) {
    const ring = [], dy = me.accuracy / 111320, dx = dy / Math.cos(me.lat * Math.PI / 180);
    for (let i = 0; i <= 64; i++) ring.push([me.lon + dx * Math.cos(i * Math.PI / 32), me.lat + dy * Math.sin(i * Math.PI / 32)]);
    features.push({ type: 'Feature', geometry: { type: 'Polygon', coordinates: [ring] }, properties: {} });
  }
  return { type: 'FeatureCollection', features };
}
function drawMe() { app.map?.getSource(ME_SRC)?.setData(meFeatures()); drawFirst(); }

/** The first picture's dot (first.js) stays on its place while the map has none of its own yet: its style still on its way, or never coming. */
function drawFirst() {
  const first = window.eumapsFirst, map = app.map || app.firstMap, me = app.me || (START_HERE ? app.earlyFix : null);
  if (!first || app.ownDot || !map || !me) return;
  const at = map.project([me.lon, me.lat]), c = map.project(map.getCenter());
  first.draw(me, map.getZoom(), at.x - c.x, at.y - c.y);
}
/** …and is put away once the map has drawn its own. (A new style takes the map's away for a moment; that is not a start.) */
function putFirstAway() {
  const m = app.map;
  if (app.ownDot) return;
  const look = () => {
    if (app.map !== m || app.ownDot) { m.off('render', look); return; }
    let drawn = false;
    try { drawn = app.me && m.queryRenderedFeatures({ layers: ['eumaps-me'] }).length > 0; } catch { /* not ready */ }
    if (drawn || (app.me && m.loaded())) { app.ownDot = true; window.eumapsFirst?.away(); m.off('render', look); }
  };
  m.on('render', look);
}

/**
 * A new fix: the dot moves. The list is left alone until you are a good block (100 m) from
 * where its distances were measured — a walk should update them; GPS jitter should not
 * shuffle rows under a finger.
 */
const ME_RESORT_M = 100;
const fixOf = (pos) => ({ lat: pos.coords.latitude, lon: pos.coords.longitude, accuracy: pos.coords.accuracy, at: pos.timestamp > Date.now() - 86400000 && pos.timestamp <= Date.now() ? pos.timestamp : Date.now() });
/** A fix from the precise watch (or asked for precisely): always the dot. */
function setMe(pos) { takeFix(fixOf(pos), true); }
/**
 * A position. `sure` = from the precise watch: always taken. Any other (the phone's last known place, the coarse
 * answer, one handed over by the Android app) is passed over when the dot already there is finer (whereami.js).
 */
function takeFix(fix, sure = false) {
  if (!isPlace(fix) || (!sure && !worthTaking(app.me, fix))) return;
  // (When the dot first stood, from the page being opened, and how old that position was: read by the tests and by a walk on a phone; in memory only.)
  if (app.firstFixMs == null) { app.firstFixMs = Math.round(performance.now()); app.firstFix = { lat: fix.lat, lon: fix.lon, ageS: Math.round((Date.now() - fix.at) / 1000) }; }
  app.me = { ...fix, sure };
  if (IN_ANDROID_APP) { try { localStorage.setItem('eumaps.me', JSON.stringify(fix)); } catch { /* full */ } } // the first picture of a start when the phone itself knows no place (first.js)
  if (Date.now() - fix.at <= FRESH_MS) { // where you were (the phone's last known place, hours old) is the dot, never told as where you are
    tellFamilyPosition(app.me, app.prefs); // arriving at / leaving saved places, for eumeter's routines (family.js)
    cityHere();
  }
  drawMe();
  if (app.nav) navStep();
  if (app.arrive) arrived();
  else if (!app.meAtRun || distanceM(app.meAtRun.lat, app.meAtRun.lon, app.me.lat, app.me.lon) > ME_RESORT_M) scheduleSearch();
}

/**
 * WHERE YOU ARE, AT ONCE (Jim, 2026-12-28: "takes forever to find me… the phone knows where it is"). From opening
 * (quiet) or from ◎. It used to wait for ONE new answer: the WebView asks a single provider of the phone (the
 * satellites when a precise place is wanted, the network alone otherwise), never what the phone already knows.
 * Now the Android app hands over the phone's last known place at once (the newest of every provider: where another
 * map app has just put it) and that is the dot; a coarse and a precise fix, and in the app every provider, are asked
 * for at the same moment and the dot moves to them as they come (whereami.js, HereNow.kt). No new permission.
 */
function findMe({ quiet, stay = false }) {
  const mine = stay ? null : app.arrive = { quiet, went: false }; // `stay`: the dot only; the map is left where it is
  if (mine) setTimeout(() => { if (app.arrive === mine && app.me) endArrive(); }, 12000); // no fix of now by then: the dot stands where the phone last knew
  if (stay) { /* the map is not taken anywhere */ } else if (app.me) arrived(); // known already: the map goes there now
  else if (!quiet) setStatus(FINDING);
  try { window.EumapsAndroid?.locateNow?.(); } catch { /* an older app */ }
  app.watching = true;
  const id = raceFixes({
    geo: navigator.geolocation,
    watch: app.watchId == null && !document.hidden,
    timeoutMs: quiet ? 10000 : 12000,
    onFix: (pos, which) => takeFix(fixOf(pos), which === 'fine'),
    onFail: (err) => {
      app.arrive = null;
      if (err?.code === 1) { // not allowed (any more): nothing follows
        if (app.watchId != null) { try { navigator.geolocation.clearWatch(app.watchId); } catch { /* gone already */ } app.watchId = null; }
        app.watching = false;
      }
      if ($('#status').textContent === FINDING) setStatus('');
      if (app.me && err?.code !== 1) return; // the dot stands where the phone last knew: nothing to say
      // No fix (indoors, location just switched off): on opening the map stays where it was — said quietly, with the way to try again, unless the line is busy with something else.
      if (!quiet) locateFailed(err);
      else if (stay) { /* nobody asked: nothing to say */ } else if (err?.code !== 1 && !$('#status').textContent) setStatus('Could not find where you are just now. The map is where you left it.', false, [{ label: 'Try again', act: 'locate', onClick: locate }]);
    },
  });
  if (id != null) app.watchId = id;
}
const FINDING = 'Finding you…';
/** Nothing waits for a position any more (one of now came, the wait is over, or a hand moved the map): the map is not taken anywhere by a later one. */
function endArrive() { app.arrive = null; if ($('#status').textContent === FINDING) setStatus(''); }

/**
 * A position came while opening or ◎ waited for one: the map goes to you and the places around are searched.
 * One that is not of now (the phone's last known place, minutes old) is gone to all the same, and the wait goes on:
 * the map follows once more when the position of now comes.
 */
function arrived() {
  const a = app.arrive;
  if (Date.now() - app.me.at <= FRESH_MS) {
    endArrive();
    if (!a.quiet) app.record?.maybeAsk(); // once ever: would they like eumaps to record where they go? (record.js)
  }
  if (!app.map) return;
  // Going to where you are is a search there (around you, generously) once the map arrives.
  // (The second time, still inside what was just searched, the map only moves: the same ground is not asked for twice.)
  app.searchOnArrive = !(a.went && app.session.area && inArea(app.session.area, app.me.lat, app.me.lon));
  a.went = true;
  const to = { center: [app.me.lon, app.me.lat], zoom: Math.max(app.map.getZoom(), 15) };
  if (a.quiet) app.map.jumpTo(to); else app.map.flyTo({ ...to, duration: 800 });
  setTimeout(() => { if (app.searchOnArrive && !app.map.isMoving()) { app.searchOnArrive = false; searchHere('around'); } }, a.quiet ? 600 : 1500);
}

/**
 * Back to where you are, by itself — only where location was ALREADY allowed (never a prompt): on a
 * fresh start (`here=1` from the app; on the web, the browser's own "granted"), and on coming back
 * after AWAY_RECENTRE_MS. The same as ◎ afterwards: the dot follows, a search around you.
 * If no fix comes the map stays where it was.
 */
async function locateQuietly() {
  if (!navigator.geolocation || !app.map) return;
  if (!IN_ANDROID_APP) {
    try { if ((await navigator.permissions?.query({ name: 'geolocation' }))?.state !== 'granted') return; } catch { return; }
  }
  findMe({ quiet: true, stay: app.handMoved }); // moved by hand while the page was still being read: the dot comes, the map stays
  app.handMoved = false;
}

/** No position came: said, with what can be done about it (the app: Android's settings; a browser: its own; else try again). */
function locateFailed(err) {
  const typeIt = { label: 'Type a town', act: 'where', onClick: () => { setStatus(''); $('#q').focus(); } };
  // Declined (now or for good): say so, and in the app offer the one place it can be allowed again.
  if (err.code === 1) {
    if (IN_ANDROID_APP) setStatus('Location is not allowed for eumaps. Move the map by hand, or allow it.', true, window.EumapsAndroid?.recordOpenSettings ? [{ label: 'Allow', act: 'location-settings', onClick: () => { try { window.EumapsAndroid.recordOpenSettings(); } catch { app.chips?.warn('Android’s settings could not be opened from here. Allow location for eumaps in the phone’s Settings › Apps.'); } } }] : [typeIt]);
    else setStatus('Location is not allowed for eumaps in this browser. Allow it in the site’s settings (by the address bar), or type a town.', true, [typeIt]);
  } else setStatus(err.code === 3 ? 'No location yet. Is location switched on in the phone? Try again outdoors.' : 'Could not get a location. Is location switched on in the phone?', true, [{ label: 'Try again', act: 'locate', onClick: locate }, typeIt]);
}

/** In the Android app: location is allowed and switched on. */
function phoneMayLocate() { try { return !!window.EumapsAndroid?.lastPlace?.(); } catch { return false; } }

/** Where you are, for a route's start: asked on that tap (the usual permission); the map and the list stay where they are. → app.me | null */
function whereAmI() {
  return new Promise((resolve) => {
    if (!navigator.geolocation) { setStatus('Location is not available in this browser.', true); resolve(null); return; }
    setStatus('Finding you…');
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        setMe(pos); setStatus('');
        app.watching = true;
        if (app.watchId == null) app.watchId = navigator.geolocation.watchPosition(setMe, () => {}, { enableHighAccuracy: true, maximumAge: 10000 });
        resolve(app.me);
      },
      (err) => { locateFailed(err); resolve(null); },
      { enableHighAccuracy: true, timeout: 12000, maximumAge: 60000 },
    );
  });
}

function locate() {
  if (!navigator.geolocation) { setStatus('Location is not available in this browser.', true); return; }
  if (!app.map) return;
  findMe({ quiet: false });
}

boot().catch((e) => { setStatus(`Failed to start: ${e.message}`, true); console.error(e); });
