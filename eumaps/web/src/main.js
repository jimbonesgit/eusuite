// Wiring: knowledge + map + Overpass + search + Google, all driven by the URL.

import { Knowledge } from './knowledge.js';
import { OverpassClient, tilesForBounds, MAX_TILES_PER_VIEW } from './overpass.js';
import { placeFromOsm, placeFromTile, KINDS, KIND_GROUPS, distanceM, googleMapsUrl, streetAddress } from './places.js';
import { parseTerms, splitTerms, applyChipOverrides, searchPlaces, DEFAULT_FILTERS, TIER } from './search.js';
import { readState, writeState, forgetWritten } from './state.js';
import { nowAt, nowIn } from './hours.js';
import { lonToX, latToY, TILE_ZOOM } from './overpass.js';
import { Proxy, linkGoogleResults, restoreLinks, RatingsLoader, CapReached } from './google.js';
import { db, settings } from './db.js';
import { FoodLayer } from './foodlayer.js';
import { SearchSession, paddedArea, inArea } from './area.js';
import { DOT, GOOGLE_ONLY_COLOR, LABEL_TOP_N, LABEL_ALL_ZOOM, rankOf, legendLines } from './markers.js';
import { renderChips, renderRow, renderPlaceCard, renderLegend, renderSettings, renderGearMenu, el } from './ui.js';

const STYLE_URLS = {
  dark: 'https://tiles.openfreemap.org/styles/dark',
  liberty: 'https://tiles.openfreemap.org/styles/liberty',
  positron: 'https://tiles.openfreemap.org/styles/positron',
  bright: 'https://tiles.openfreemap.org/styles/bright',
};
const DEFAULT_VIEW = { lat: 20, lon: 0, zoom: 1.6 }; // the world — nothing about a place is assumed
const MIN_ZOOM_FOR_PLACES = 12;
// Places and the location dot are map layers (drawn by the GPU with the tiles), never DOM
// markers: a DOM marker is moved by CSS on every frame and visibly trails a pan or a pinch.
const PLACES_SRC = 'eumaps-places';
const PLACES_HIT = 'eumaps-places-hit';
const LABEL_LAYERS = ['eumaps-places-label', 'eumaps-places-label-lead', 'eumaps-places-label-active'];
const ME_SRC = 'eumaps-me';
/** A plain ground for when no tile style can load: the dots still mean something. */
const EMPTY_STYLE = { version: 8, sources: {}, layers: [{ id: 'eumaps-ground', type: 'background', paint: { 'background-color': '#1C1815' } }] };

const $ = (sel) => document.querySelector(sel);
/** Running inside eumaps for Android (eumaps/android), which appends this to its user agent. */
const IN_ANDROID_APP = /\beumaps-android\//.test(navigator.userAgent);
if (IN_ANDROID_APP) document.documentElement.classList.add('in-android-app');

/** Copy text: the phone's clipboard in the Android app, the web clipboard elsewhere. */
async function copyText(text) {
  if (window.EumapsAndroid?.copy) { window.EumapsAndroid.copy(text); return; }
  await navigator.clipboard.writeText(text);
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
  prefs: { mapStyle: 'dark', units: 'auto', proxyUrl: '', proxyKey: '', googleSearch: true, lazyRatings: true, foodLayerUrl: '' },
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
  watchId: null,
  blankStyle: false,
  openKey: null,
  openPlaceRef: null,     // the Place object the sheet was drawn from (redrawn when details replace it)
  pendingPlace: null,     // a place named in the URL, opened once it has loaded
  session: new SearchSession(), // the area the list answers for: set by an explicit search, never by the map moving (area.js)
  areaSettled: false,     // everything for that area has loaded
  searchOnArrive: false,  // the app is taking the map somewhere to search there (location, a link)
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
  const url = app.prefs.foodLayerUrl?.trim() || './food/';
  app.overpass.layer = new FoodLayer({ baseUrl: url });
  app.overpass.layer.load();
}

function setStatus(text, isError = false) {
  const s = $('#status');
  s.textContent = text || '';
  s.classList.toggle('is-error', !!isError);
}

function units() {
  if (app.prefs.units !== 'auto') return app.prefs.units;
  const region = (navigator.language || 'en').split('-')[1];
  return ['US', 'GB', 'LR', 'MM'].includes(region) ? 'imperial' : 'metric';
}

// ── boot ──────────────────────────────────────────────────────────────────
async function boot() {
  Object.assign(app.prefs, await settings.get('prefs', {}));
  app.proxy = new Proxy({ baseUrl: app.prefs.proxyUrl, key: app.prefs.proxyKey });
  setFoodLayer();
  app.ratings = new RatingsLoader(app.proxy, { enabled: app.prefs.lazyRatings !== false, onUpdate: onRatings });
  setStatus('Loading knowledge…');
  app.knowledge = await Knowledge.load('./data/');
  fetch('./data/timezones.json').then((r) => r.json()).then((j) => { app.countryZones = j.country || {}; scheduleSearch(); }).catch(() => {});
  if (app.proxy.enabled) app.proxy.learnedLexicon().then((r) => { if (r?.entries?.length) { app.knowledge.addLearned(r.entries); scheduleSearch(); } }).catch(() => {});
  app.pendingPlace = app.state.place;       // reopen the place that was open, once it has loaded
  app.restoreScroll = app.state.scroll || 0; // and the list where it was scrolled to
  // A start with nothing in the URL: the map where it last was — and no search (state.js, start=cold).
  if (!app.state.view) app.state.view = lastView();
  initMap();
  initControls();
  applyStateToControls();
  runSearch(); // chips for a query that arrived in the URL, before any places load
  // The Android app carries every file itself; only the web build needs a service worker.
  if ('serviceWorker' in navigator && location.protocol.startsWith('http') && !IN_ANDROID_APP) navigator.serviceWorker.register('./sw.js').catch(() => {});
  // The Android app's Back: close what is open first; false = let Android step back.
  window.__eumapsBack = () => {
    if (!$('#settings').hidden || !$('#filters').hidden || !$('#gear-menu').hidden || !$('#legend').hidden) { closeModals(); return true; }
    if (!$('#sheet').hidden) { if (app.cardFull) setCardFull(false); else closePlace(); return true; } // details → strip → gone
    return false;
  };
  // A hook for the UI smoke test (tests/app.test.html): inject an Overpass fixture and read results.
  window.__eumaps = { app, absorbElements, runSearch, setStatus, searchHere, loadView };
  window.addEventListener('hashchange', () => {
    forgetWritten();
    app.state = readState();
    app.pendingPlace = app.state.place;
    app.restoreScroll = app.state.scroll || 0;
    if (!app.state.place && app.openKey) closePlace();
    applyStateToControls();
    scheduleSearch();
    // A link to somewhere else is a search there; the same view again (Back through searches) keeps the area.
    const c = app.map.getCenter(), v = app.state.view;
    if (v && (Math.abs(v.lat - c.lat) > 1e-5 || Math.abs(v.lon - c.lng) > 1e-5 || Math.abs(v.zoom - app.map.getZoom()) > 0.01)) { app.searchOnArrive = true; app.map.jumpTo({ center: [v.lon, v.lat], zoom: v.zoom }); }
  });
  // A turned phone or a resized window: the map never keeps more height than the screen now has.
  window.addEventListener('resize', () => { const w = $('#map-wrap'); const max = Math.max(120, $('.main').clientHeight - $('#divider').offsetHeight - 88); if (w.style.height && parseFloat(w.style.height) > max) w.style.height = `${max}px`; });
  // Any other change of the map's box (the keyboard, a turned phone, a resized window).
  let sizing = 0;
  new ResizeObserver(() => { if (!sizing) sizing = requestAnimationFrame(() => { sizing = 0; if (!$('#map-wrap').classList.contains('is-dragging')) resizeMap(); }); }).observe($('#map'));
}

function initMap() {
  const v = app.state.view || DEFAULT_VIEW;
  app.map = new maplibregl.Map({
    container: 'map',
    style: STYLE_URLS[app.prefs.mapStyle] || STYLE_URLS.dark,
    center: [v.lon, v.lat],
    zoom: v.zoom,
    attributionControl: { compact: true },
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
  app.map.on('rotate', syncNorth);
  app.map.addControl(new maplibregl.NavigationControl({ showCompass: false }), 'top-right');
  // The attribution starts folded to its ⓘ (it opens on a tap); unfolded it hid a strip of the map.
  app.map.once('load', () => { const a = document.querySelector('.maplibregl-ctrl-attrib'); a?.classList.remove('maplibregl-compact-show'); a?.querySelector('button')?.setAttribute('aria-expanded', 'false'); });
  app.map.on('style.load', ensureLayers);
  app.map.on('moveend', onMoveEnd);
  // The map's own tiles hold every food place by name and type; take them as soon as they draw.
  // Only for the area being searched, and only until its own places have loaded: after that
  // nothing the map draws while it is moved around may add to (or reorder) the results.
  app.map.on('idle', () => { if (app.session.area && !app.areaSettled && absorbMapPlaces()) scheduleSearch(); });
  app.map.on('click', PLACES_HIT, onMapTap);
  for (const id of LABEL_LAYERS) app.map.on('click', id, onMapTap); // a name is as good a target as its dot
  app.map.on('mouseenter', PLACES_HIT, () => { app.map.getCanvas().style.cursor = 'pointer'; });
  app.map.on('mouseleave', PLACES_HIT, () => { app.map.getCanvas().style.cursor = ''; });
  // Places load from the view straight away — never wait on the map style, which may be
  // slow or fail (tiles are a nicety; the list is the product).
  setStatus('');
  if (app.state.view) setTimeout(onMoveEnd, 0);
  else setStatus('Zoom in to a city, or tap the location button for where you are.');
  app.map.on('error', (e) => {
    // No style could load at all (offline, tile server down): draw the dots on a plain ground.
    if (!app.map.getStyle() && !app.blankStyle) { app.blankStyle = true; app.map.setStyle(EMPTY_STYLE); }
    if (!app.map.getStyle() || app.blankStyle || /style|tile/i.test(String(e?.error?.message || ''))) setStatus('Map tiles are not loading — places still show as dots, and the list works.', true);
  });
  // Back online after a blank start: ask for the real map again.
  window.addEventListener('online', () => { if (app.blankStyle) { app.blankStyle = false; app.map.setStyle(STYLE_URLS[app.prefs.mapStyle] || STYLE_URLS.dark, { diff: false }); } });
}

/**
 * The map's box changed (the bar between map and list, the list pulled down, the keyboard, a
 * turned phone): redraw at the new size, looking at the same spot. A map folded away is left
 * as it was — it comes back looking where it looked. Never a search (onMoveEnd).
 */
function resizeMap() {
  if (!app.map) return;
  const r = $('#map').getBoundingClientRect();
  if (r.height < 24 || r.width < 24) return;
  const c = app.map.getCenter();
  app.map.resize();
  const now = app.map.getCenter();
  if (Math.abs(now.lat - c.lat) > 1e-7 || Math.abs(now.lng - c.lng) > 1e-7) app.map.jumpTo({ center: c });
}

/** The dots' sources and layers, added to every style as it loads (a style change wipes them). */
function ensureLayers() {
  const m = app.map;
  if (!m.getSource(PLACES_SRC)) m.addSource(PLACES_SRC, { type: 'geojson', data: { type: 'FeatureCollection', features: app.placeFeatures } });
  if (!m.getSource(ME_SRC)) m.addSource(ME_SRC, { type: 'geojson', data: meFeatures() });
  // A wide invisible disc under each dot: a finger lands on it.
  if (!m.getLayer(PLACES_HIT)) m.addLayer({ id: PLACES_HIT, type: 'circle', source: PLACES_SRC, paint: { 'circle-radius': 16, 'circle-color': '#000000', 'circle-opacity': 0 } });
  if (!m.getLayer('eumaps-places-glow')) m.addLayer({ id: 'eumaps-places-glow', type: 'circle', source: PLACES_SRC, filter: ['==', ['get', 'rank'], 'top'], paint: { 'circle-radius': 13, 'circle-color': DOT.top.color, 'circle-opacity': 0.3, 'circle-blur': 0.7 } });
  // Size, colour and opacity all come from markers.js — the legend reads the same numbers.
  const byRank = (prop) => ['match', ['get', 'rank'], ...Object.entries(DOT).filter(([k]) => k !== 'plain').flatMap(([k, v]) => [k, v[prop]]), DOT.plain[prop]];
  if (!m.getLayer('eumaps-places-dot')) {
    m.addLayer({
      id: 'eumaps-places-dot', type: 'circle', source: PLACES_SRC,
      layout: { 'circle-sort-key': ['get', 'sort'] },
      paint: {
        'circle-radius': byRank('radius'),
        'circle-color': ['case', ['==', ['get', 'rank'], 'active'], DOT.active.color, ['==', ['get', 'src'], 'google'], GOOGLE_ONLY_COLOR, byRank('color')],
        'circle-opacity': byRank('opacity'),
        'circle-stroke-color': '#14110E',
        'circle-stroke-width': 1.5,
        'circle-stroke-opacity': byRank('opacity'),
      },
    });
  }
  ensureLabels();
  if (!m.getLayer('eumaps-me-halo')) m.addLayer({ id: 'eumaps-me-halo', type: 'circle', source: ME_SRC, paint: { 'circle-radius': 18, 'circle-color': '#E8B84B', 'circle-opacity': 0.2 } });
  if (!m.getLayer('eumaps-me')) m.addLayer({ id: 'eumaps-me', type: 'circle', source: ME_SRC, paint: { 'circle-radius': 7, 'circle-color': '#E4DACD', 'circle-stroke-color': '#D4860A', 'circle-stroke-width': 3 } });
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
  const paint = (color) => ({ 'text-color': color, 'text-halo-color': '#14110E', 'text-halo-width': 1.6 });
  const named = ['!=', ['get', 'name'], ''];
  const add = (layer) => { if (!m.getLayer(layer.id)) { try { m.addLayer(layer); } catch { /* a style without usable fonts: dots only */ } } };
  add({ id: LABEL_LAYERS[0], type: 'symbol', source: PLACES_SRC, minzoom: LABEL_ALL_ZOOM, filter: ['all', named, ['!=', ['get', 'lead'], 1], ['!=', ['get', 'rank'], 'active']], layout, paint: paint('#CDBFAE') });
  add({ id: LABEL_LAYERS[1], type: 'symbol', source: PLACES_SRC, filter: ['all', named, ['==', ['get', 'lead'], 1], ['!=', ['get', 'rank'], 'active']], layout, paint: paint('#F3E9DC') });
  add({ id: LABEL_LAYERS[2], type: 'symbol', source: PLACES_SRC, filter: ['all', named, ['==', ['get', 'rank'], 'active']], layout: { ...layout, 'text-size': 13, 'text-allow-overlap': true }, paint: paint(DOT.active.color) });
}

/** The north button: on show only while the map is turned, pointing where north is. */
function syncNorth() {
  const b = app.map.getBearing();
  const n = $('#north');
  n.hidden = Math.abs(b) < 0.5;
  n.querySelector('.ic').style.transform = `rotate(${-b}deg)`;
}

/** A tap on the map: the dot nearest the finger among those under it. */
function onMapTap(e) {
  const feats = e.features || [];
  if (!feats.length) return;
  let best = null, bestD = Infinity;
  for (const f of feats) {
    const pt = app.map.project(f.geometry.coordinates);
    const d = (pt.x - e.point.x) ** 2 + (pt.y - e.point.y) ** 2;
    if (d < bestD) { bestD = d; best = f; }
  }
  const r = app.results.find((x) => x.place.key === best.properties.key);
  if (r) openPlace(r);
}

function initControls() {
  const form = $('#search-form');
  const q = $('#q');
  form.addEventListener('submit', (e) => { e.preventDefault(); q.blur(); setQuery(q.value, { push: true }); });
  let typing;
  q.addEventListener('input', () => { $('#clear-q').hidden = !q.value; clearTimeout(typing); typing = setTimeout(() => setQuery(q.value, { push: false }), 350); });
  $('#clear-q').addEventListener('click', () => { q.value = ''; $('#clear-q').hidden = true; setQuery('', { push: true }); q.focus(); });
  $('#locate').addEventListener('click', locate);
  $('#north').addEventListener('click', () => app.map.easeTo({ bearing: 0, duration: 300 }));
  $('#search-area').addEventListener('click', () => { if (searchHere('rigid')) { $('#list-wrap').scrollTop = 0; scheduleGoogle(); } });
  $('#legend-btn').addEventListener('click', toggleLegend);
  $('#ranked-btn').addEventListener('click', toggleLegend);
  $('#brand').addEventListener('click', openSettings);
  initGearMenu();
  initDivider();
  initListPull();
  initCardGestures($('#sheet'));
  initSheetSwipe($('#settings'));
  $('#filters-btn').addEventListener('click', () => { const f = $('#filters'); const open = f.hidden; closeModals(); if (open) { f.hidden = false; $('#scrim').hidden = false; $('#filters-btn').setAttribute('aria-expanded', 'true'); } });
  $('#filters-close').addEventListener('click', closeModals);
  initSheetSwipe($('#filters'));
  // Filter and sort live in the list's own header. They narrow and reorder the SAME search: the area stays.
  const reorder = () => { app.state.scroll = 0; persist(); applyStateToControls(); runSearch(); $('#list-wrap').scrollTop = 0; };
  for (const b of document.querySelectorAll('.sort-btn')) b.addEventListener('click', () => { app.state.sort = b.dataset.sort; reorder(); });
  $('#open-now').addEventListener('click', () => { app.state.filters.openNow = !app.state.filters.openNow; reorder(); });
  const kf = $('#kind-filters');
  for (const g of KIND_GROUPS) {
    const row = el('div', { class: 'filter-row' }, el('span', { class: 'filter-label' }, g.label));
    for (const k of g.kinds) row.append(el('label', { class: 'check' }, el('input', { type: 'checkbox', dataset: { kind: k } }), ` ${KINDS[k]}`));
    kf.append(row);
  }
  $('#filters').addEventListener('change', (e) => {
    const t = e.target;
    if (t.dataset.filter) app.state.filters[t.dataset.filter] = t.checked;
    else if (t.dataset.diet) { const s = new Set(app.state.filters.diets); t.checked ? s.add(t.dataset.diet) : s.delete(t.dataset.diet); app.state.filters.diets = [...s]; }
    else if (t.dataset.kind) { const s = new Set(app.state.filters.kinds); t.checked ? s.add(t.dataset.kind) : s.delete(t.dataset.kind); app.state.filters.kinds = [...s]; }
    persist(); applyStateToControls(); runSearch();
  });
  $('#list-wrap').addEventListener('scroll', () => { clearTimeout(app.scrollTimer); app.scrollTimer = setTimeout(() => { app.state.scroll = $('#list-wrap').scrollTop; persist(); }, 250); }, { passive: true });
  $('#scrim').addEventListener('click', closeModals);
  document.addEventListener('keydown', (e) => { if (e.key === 'Escape') window.__eumapsBack(); });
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
  // The location dot keeps moving only while the page is in front.
  document.addEventListener('visibilitychange', () => {
    if (document.hidden) { if (app.watchId != null) { navigator.geolocation.clearWatch(app.watchId); app.watchId = null; app.watching = true; } }
    else if (app.watching && app.watchId == null) app.watchId = navigator.geolocation.watchPosition(setMe, () => {}, { enableHighAccuracy: true, maximumAge: 10000 });
  });
}

function applyStateToControls() {
  const s = app.state;
  if ($('#q').value !== s.query) $('#q').value = s.query;
  $('#clear-q').hidden = !s.query;
  // Without a query there is no evidence to sort by: the list is by distance, and says so.
  $('[data-sort="evidence"]').hidden = !s.query;
  for (const b of document.querySelectorAll('.sort-btn')) b.classList.toggle('is-on', b.dataset.sort === s.sort || (!s.query && s.sort === 'evidence' && b.dataset.sort === 'nearest'));
  for (const i of document.querySelectorAll('#filters input[data-filter]')) i.checked = !!s.filters[i.dataset.filter];
  for (const i of document.querySelectorAll('#filters input[data-diet]')) i.checked = s.filters.diets.includes(i.dataset.diet);
  for (const i of document.querySelectorAll('#filters input[data-kind]')) i.checked = s.filters.kinds.includes(i.dataset.kind);
  const on = $('#open-now');
  on.classList.toggle('is-on', !!s.filters.openNow); on.setAttribute('aria-pressed', String(!!s.filters.openNow));
  // The Filters pill counts what is set inside it; Open now has its own pill beside it.
  const n = Object.entries(s.filters).reduce((acc, [k, v]) => acc + (k === 'openNow' ? 0 : Array.isArray(v) ? v.length : v ? 1 : 0), 0);
  const fb = $('#filters-btn');
  fb.classList.toggle('is-on', n > 0); fb.classList.toggle('has-count', n > 0); fb.dataset.count = n;
}

function persist(opts) {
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
function initDivider() {
  const d = $('#divider'), w = $('#map-wrap'), main = $('.main');
  let startY = 0, startH = 0, moved = false, raf = 0, pointer = null;
  // The whole height is the map's to take, bar the list's one header (its filters and count stay in reach).
  const maxH = () => Math.max(0, main.clientHeight - d.offsetHeight - $('#list-head').offsetHeight);
  const read = (k) => { try { const v = localStorage.getItem(k); return v == null ? null : +v; } catch { return null; } };
  const keep = (k, v) => { try { localStorage.setItem(k, String(Math.round(v))); } catch { /* storage may be blocked */ } };
  const setH = (h) => {
    w.style.height = `${h}px`;
    w.classList.toggle('is-collapsed', h < 8);
    if (!raf) raf = requestAnimationFrame(() => { raf = 0; resizeMap(); });
  };
  // Released near an end, it goes to the end; anywhere else it stays exactly where it was let go.
  const settle = (h) => {
    const snapped = h < 40 ? 0 : h > maxH() - 40 ? maxH() : h;
    w.classList.remove('is-dragging');
    setH(snapped);
    keep(MAP_HEIGHT_KEY, snapped);
    if (snapped > 0 && snapped < maxH()) keep(MAP_OPEN_KEY, snapped);
    setTimeout(resizeMap, 230); // after the ease to the end
  };
  d.addEventListener('pointerdown', (e) => { pointer = e.pointerId; try { d.setPointerCapture(pointer); } catch { /* a pointer the browser does not track */ } startY = e.clientY; startH = w.getBoundingClientRect().height; moved = false; w.classList.add('is-dragging'); e.preventDefault(); });
  d.addEventListener('pointermove', (e) => {
    if (e.pointerId !== pointer) return;
    const dy = e.clientY - startY;
    if (!moved && Math.abs(dy) > 3) moved = true;
    if (moved) setH(Math.max(0, Math.min(maxH(), startH + dy)));
  });
  const end = (e) => {
    if (e.pointerId !== pointer) return;
    pointer = null;
    const h = w.getBoundingClientRect().height;
    if (moved) settle(h);
    else settle(h < 8 ? (read(MAP_OPEN_KEY) || Math.round(main.clientHeight * 0.38)) : 0); // a tap: hide ⇄ show
  };
  d.addEventListener('pointerup', end);
  d.addEventListener('pointercancel', end);
  const saved = read(MAP_HEIGHT_KEY);
  if (saved != null && matchMedia('(max-width: 899px)').matches) setH(Math.min(saved, maxH()));
  app.divider = { setH, settle, maxH, height: () => w.getBoundingClientRect().height, wrap: w };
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
  const stacked = () => matchMedia('(max-width: 899px)').matches; // side by side there is no "down"
  wrap.addEventListener('pointerdown', (e) => {
    if (e.pointerType === 'mouse' || !stacked() || wrap.scrollTop > 0) return;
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
 * The place card's gestures. It starts as a low strip; a pull up (or a tap on its name, or
 * "More") opens the details; a pull down takes the details away again, and from the strip
 * puts the card away. The details scroll as a list does once they are open.
 */
function initCardGestures(card) {
  let startY = 0, dy = 0, pointer = null, captured = false, scroller = null, samples = [];
  const arm = () => { for (const b of card.querySelectorAll('.sheet-body')) b.style.touchAction = b.scrollTop <= 0 ? 'pan-down' : 'pan-y'; };
  card.addEventListener('scroll', arm, { capture: true, passive: true });
  new MutationObserver(arm).observe(card, { childList: true, attributes: true, attributeFilter: ['hidden', 'class'] });
  const place = (y) => { card.style.transform = y ? `translateY(${y}px)` : ''; };
  card.addEventListener('pointerdown', (e) => {
    if (e.pointerType === 'mouse' && e.target.closest('.sheet-body')) return; // a mouse selects text in the details
    pointer = e.pointerId; startY = e.clientY; dy = 0; captured = false; samples = [[performance.now(), e.clientY]];
    scroller = e.target.closest('.sheet-body');
    card.classList.remove('is-settling');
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
    }
    samples.push([performance.now(), e.clientY]);
    if (samples.length > 6) samples.shift();
    dy = d;
    place(d >= 0 ? d : -Math.min(24, Math.sqrt(-d) * 2)); // down: it follows; up: a short give, then it opens on release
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
    const h = card.getBoundingClientRect().height;
    card.classList.add('is-settling');
    const settled = () => setTimeout(() => card.classList.remove('is-settling'), 200);
    if (e.type === 'pointercancel') { place(0); settled(); return; }
    if (dy < -28 || speed < -0.45) { place(0); if (!app.cardFull) setCardFull(true); settled(); }
    else if (dy > 0 && app.cardFull && (dy > 60 || speed > 0.45)) { place(0); setCardFull(false); settled(); }
    else if (dy > 0 && !app.cardFull && (dy > h * 0.35 || speed > 0.45)) { place(h); setTimeout(() => { closePlace(); place(0); card.classList.remove('is-settling'); }, 180); }
    else { place(0); settled(); }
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
  const b = app.map.getBounds();
  return { south: b.getSouth(), west: b.getWest(), north: b.getNorth(), east: b.getEast() };
}

function currentView() { return { bounds: currentBounds(), zoom: app.map.getZoom() }; }

/** The area the list answers for: the one searched; before any search, around the view (area.js). */
function searchBounds() { return app.session.area || paddedArea(currentBounds()); }

/**
 * AN EXPLICIT SEARCH where the map is now — the only thing that sets (or moves) the area
 * the results come from. 'around' is the ordinary, generous search: the view and a margin
 * beyond it. 'rigid' is "Search this area": the view exactly. Returns false when the map is
 * too far out to search.
 */
function searchHere(mode = 'around') {
  if (!app.map) return false;
  if (app.map.getZoom() < MIN_ZOOM_FOR_PLACES) { setStatus('Zoom in to search (city level).'); return false; }
  app.session.searchAt(currentView(), mode);
  app.areaSettled = false;
  syncOffer();
  absorbMapPlaces();
  runSearch();
  clearTimeout(app.loadTimer);
  app.loadTimer = setTimeout(loadView, LOAD_QUIET_MS);
  return true;
}

/** "Search this area" is on show only while the map stands away from where the results were searched. */
function syncOffer() {
  $('#search-area').hidden = !(app.session.offer && app.map.getZoom() >= MIN_ZOOM_FOR_PLACES);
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
function onMoveEnd() {
  const c = app.map.getCenter();
  app.state.view = { lat: c.lat, lon: c.lng, zoom: app.map.getZoom() };
  persist();
  if (app.searchOnArrive || !app.session.area) {
    if (app.map.getZoom() >= MIN_ZOOM_FOR_PLACES) { app.searchOnArrive = false; searchHere('around'); scheduleGoogle(); }
    else if (!app.places.size) setStatus('Zoom in to a city, or tap the location button for where you are.');
    return;
  }
  app.session.viewChanged(currentView());
  syncOffer();
}

/** Baked places say their age only once it matters (the date is always in Settings). */
function bakedNote(baked) {
  if (!baked) return '';
  const days = Math.round((Date.now() - new Date(baked).getTime()) / 86400000);
  return days > 60 ? `Places as of ${baked} — newer openings may be missing` : '';
}

/** Load the places of the searched area (never of wherever the map has wandered since). */
async function loadView() {
  app.loadCtrl?.abort();
  if (!app.session.area) return;
  const bounds = app.session.area;
  const c = { lat: (bounds.north + bounds.south) / 2, lng: (bounds.east + bounds.west) / 2 };
  const tiles = tilesForBounds(bounds);
  const token = ++app.loadToken;
  const ctrl = new AbortController();
  app.loadCtrl = ctrl;
  setStatus(tiles.length > MAX_TILES_PER_VIEW ? `Large area — the ${MAX_TILES_PER_VIEW} nearest tiles load; zoom in for everything` : thinCount() ? 'Loading details from OpenStreetMap…' : 'Loading places from OpenStreetMap…');
  app.overpass.areaCodes(c.lat, c.lng).then((codes) => { if (token === app.loadToken) { app.area = codes || app.area; runSearch(); } });
  try {
    const res = await app.overpass.loadBounds(bounds, {
      signal: ctrl.signal,
      onPartial: ({ elements, pending, oldest }) => {
        if (token !== app.loadToken) return;
        absorbElements(elements);
        setStatus(pending ? `${app.places.size} places · loading details for ${pending} more tile${pending > 1 ? 's' : ''}…` : '');
        runSearch();
      },
    });
    if (token !== app.loadToken) return;
    absorbElements(res.elements);
    const age = res.oldest ? Math.round((Date.now() - res.oldest) / 3600000) : null;
    setStatus(res.truncated ? `Showing the nearest ${MAX_TILES_PER_VIEW} tiles — zoom in to see everything.` : bakedNote(res.baked) || (age != null && age > 24 ? `From cache (${Math.round(age / 24)} d old)` : ''));
    app.baked = res.baked || null;
    app.areaSettled = true; // from here the results change only when a person asks
    runSearch();
    app.pendingPlace = null; // everything for this view is here: a place from the URL that is not among it is gone
    scheduleGoogle();
  } catch (e) {
    if (token !== app.loadToken) return;
    // Not an error when the map already gave the places: only cuisines, hours and diets are missing.
    if (thinCount()) setStatus('Places from the map · OpenStreetMap details not answering yet');
    else setStatus(`OpenStreetMap is not answering right now (${e.message}). Showing what is cached.`, true);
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
  return thinCount() > app.places.size / 2 ? el('div', {}, 'OpenStreetMap’s cuisines and hours haven’t arrived yet — this goes by names and place types so far.') : null;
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
  app.state.query = text;
  app.state.chipOverrides = {};
  app.state.scroll = 0;
  persist({ push });
  applyStateToControls(); // Best match is offered only with a query
  // A new search looks where the map is NOW (generously) when it has been moved since the
  // last one; otherwise it asks the same area a new question.
  if (!(app.session.offer || !app.session.area) || !searchHere('around')) runSearch();
  $('#list-wrap').scrollTop = 0;
  scheduleGoogle();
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

function runSearch() {
  if (!app.knowledge) return;
  app.parsed = parseTerms(app.state.query, app.knowledge);
  const chips = applyChipOverrides(app.parsed.chips, app.state.chipOverrides);
  const chipScroll = $('#chips').scrollLeft;
  const b = app.map ? searchBounds() : null;
  // Distances are from you when you are on the map being looked at, else from its centre.
  const meHere = app.me && b && app.me.lat >= b.south - (b.north - b.south) && app.me.lat <= b.north + (b.north - b.south) && app.me.lon >= b.west - (b.east - b.west) && app.me.lon <= b.east + (b.east - b.west);
  const center = meHere ? { lat: app.me.lat, lon: app.me.lon } : b && app.state.view ? { lat: (b.north + b.south) / 2, lon: (b.east + b.west) / 2 } : null;
  app.meUsed = meHere ? { lat: app.me.lat, lon: app.me.lon } : null;
  app.meAtRun = app.me ? { lat: app.me.lat, lon: app.me.lon } : null;
  const ctx = {
    knowledge: app.knowledge,
    now: placesNow(center), // the places' clock, not the phone's
    center,
    localCuisines: app.knowledge.localCuisines(areaCodeList()),
    areaName: app.area.subdivisionName || app.area.countryName || null,
    areaNames: areaNames(),
    googleRanks: app.googleKey === googleKey() ? app.googleRanks : new Map(),
    googleQuery: app.googleQuery,
    terms: app.parsed.terms,
    match: app.state.match,
  };
  const inView = oneOfEach([...app.places.values()].filter((p) => !b || inArea(b, p.lat, p.lon)));
  const filters = { ...DEFAULT_FILTERS, ...app.state.filters };
  app.results = searchPlaces(inView, chips, filters, app.state.sort, ctx);
  renderChips($('#chips'), app.parsed.chips, app.state.chipOverrides, (key, weight) => {
    if (key === null) app.state.chipOverrides = {};
    else for (const k of [].concat(key)) app.state.chipOverrides[k] = weight;
    persist(); runSearch();
  }, { terms: app.parsed.terms, match: app.state.match, counts: chipCounts(inView, filters, ctx), onMatch: (m) => { app.state.match = m; app.state.scroll = 0; persist(); runSearch(); scheduleGoogle(); } });
  if (app.listQuery === app.state.query) $('#chips').scrollLeft = chipScroll; // a reload of the same search leaves the row where it was scrolled
  renderList();
  renderMarkers();
  // The place named in the URL (or open before a restart): open it once it is here.
  if (app.pendingPlace) {
    const r = app.results.find((x) => x.place.key === app.pendingPlace);
    if (r) { app.pendingPlace = null; openPlace(r, { reveal: false }); }
  } else if (app.openKey && !$('#sheet').hidden) {
    // Details arrived for the open place (map-only → full OSM, or Google fields): redraw its card.
    const r = app.results.find((x) => x.place.key === app.openKey);
    if (r && r.place !== app.openPlaceRef) showCard(r);
  }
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
    const k = p.name.toLowerCase().trim();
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
  const text = answers ? `Related${via.length ? ` — ${via.slice(0, 3).join(', ')}` : ''}` : `Nothing for “${q}” itself here${via.length ? ` · related: ${via.slice(0, 3).join(', ')}` : ''}`;
  return el('div', { class: 'related-head' }, text);
}

/**
 * The line before places that might be it: they say only something broader ("Asian"
 * when searching Korean), or are places of a dish's own cuisine (Korean for bibimbap).
 */
function possibleHeading(answers) {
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
  const text = `${answers ? 'Could be' : `Nothing says “${q}” itself here · could be`} “${q}”${parts.length ? ` — ${parts.join(' · ')}` : ''}`;
  return el('div', { class: 'related-head' }, text);
}

function renderList() {
  const list = $('#list');
  const empty = $('#empty');
  const wrap = $('#list-wrap');
  const u = units();
  if (app.listQuery !== app.state.query) app.listLimit = 300;
  const shown = app.results.slice(0, app.listLimit);
  const answers = app.results.filter((r) => r.direct).length;
  // The list is rebuilt only when what it shows has changed: tiles and location fixes arrive
  // many times a minute, and a rebuild under a scrolling finger (or a text selection) is a jolt.
  const sig = JSON.stringify([app.state.query, u, app.results.length, answers, shown.map((r) => [r.place.key, r.tier, r.score, Math.round((r.distance || 0) / 10), r.hours.state, r.hours.until, r.hours.opens, r.hours.opensDay, r.evidence.length, r.place.thin ? 1 : 0, r.place.google?.rating, r.termsMatched?.length])]);
  const same = sig === app.listSig && app.listQuery === app.state.query;
  const keepTop = app.listQuery === app.state.query ? wrap.scrollTop : 0;
  app.listSig = sig;
  app.listQuery = app.state.query;
  if (same) return;
  list.replaceChildren();
  const frag = document.createDocumentFragment();
  for (const [i, r] of shown.entries()) {
    const prev = i ? shown[i - 1].tier : TIER.ANSWER;
    if (app.state.query && r.tier !== TIER.ANSWER && (i === 0 || prev === TIER.ANSWER) && r.tier < TIER.RELATED) frag.append(possibleHeading(answers));
    if (app.state.query && r.tier === TIER.RELATED && (i === 0 || prev < TIER.RELATED)) frag.append(relatedHeading(answers || shown.some((x) => x.tier < TIER.RELATED)));
    const row = renderRow(r, { units: u, active: r.place.key === app.openKey, onOpen: openPlace, termCount: app.parsed.terms.length });
    if (r.place.google?.id && app.ratings.needs(r.place)) app.ratings.observe(row, r.place);
    frag.append(row);
  }
  if (app.results.length > shown.length) {
    const more = Math.min(300, app.results.length - shown.length);
    frag.append(el('li', { class: 'more-rows' }, el('button', { type: 'button', class: 'btn text', onClick: () => { app.listLimit += 300; app.listSig = ''; renderList(); renderMarkers(); } }, `Show ${more} more`)));
  }
  list.append(frag);
  document.querySelector('[data-sort="google"]').hidden = !(app.googleRanks.size && app.googleKey === googleKey());
  const total = app.results.length;
  $('#count').textContent = total ? `${app.state.query ? `${answers} answer${answers === 1 ? '' : 's'}` : `${total} place${total === 1 ? '' : 's'}`}${app.session.mode === 'rigid' ? ' in this view' : ''}` : '';
  if (!total) {
    empty.hidden = false;
    empty.replaceChildren();
    // The DOM's own append() writes null as the word "null": absent lines (thinNote) are dropped here.
    const say = (...nodes) => empty.append(...nodes.filter((n) => n != null && n !== false));
    if (!app.places.size) {
      if (!app.state.view || (app.map && app.map.getZoom() < MIN_ZOOM_FOR_PLACES)) say(el('div', { class: 'big' }, 'Where are you eating?'), el('div', {}, 'Zoom the map into a city, or use your location.'), el('button', { type: 'button', class: 'btn tonal', onClick: locate }, 'Use my location'));
      else say(el('div', { class: 'big' }, 'No food places here yet'), el('div', {}, 'Waiting for the map and OpenStreetMap…'));
    } else if (!app.state.query) {
      say(el('div', { class: 'big' }, 'No food places around here'), el('div', {}, 'Move the map somewhere busier and tap “Search this area”.'));
    } else if (app.parsed.terms.length > 1 && app.state.match === 'all') {
      say(el('div', { class: 'big' }, 'Nothing here matches all of them'), el('div', {}, `“${app.parsed.terms.map((t) => t.raw).join('”, “')}”`), thinNote(),
        el('button', { type: 'button', class: 'btn tonal small', onClick: () => { app.state.match = 'any'; persist(); runSearch(); scheduleGoogle(); } }, 'Show places matching any'));
    } else {
      say(el('div', { class: 'big' }, `No matches for “${app.state.query}” here`), thinNote(), el('div', {}, app.parsed.unknown.length ? `“${app.parsed.unknown.join('”, “')}” isn’t a word eumaps knows yet. ` : '', 'Try a cuisine, a dish, or a vibe like “late night”, or zoom out.'));
      if (app.parsed.unknown.length && app.proxy?.enabled) say(el('button', { type: 'button', class: 'btn tonal small', onClick: openSettings }, 'Teach eumaps this word'));
    }
  } else empty.hidden = true;
  // Where the list was: the place saved in the URL on the first full draw, else where the finger left it.
  if (app.restoreScroll && shown.length) { wrap.scrollTop = app.restoreScroll; app.restoreScroll = 0; } else wrap.scrollTop = keepTop;
}

function renderMarkers() {
  // Every result gets its dot (they cost the GPU nothing), not just the rows listed so far:
  // a map with dots only around its centre reads as places missing.
  const hasQuery = !!app.state.query;
  app.placeFeatures = app.results.slice(0, 3000).map((r, i) => {
    const p = r.place;
    const rank = rankOf(i, p, { hasQuery, openKey: app.openKey }); // size, colour, opacity: markers.js
    return {
      type: 'Feature', id: i,
      geometry: { type: 'Point', coordinates: [p.lon, p.lat] },
      // order: the list's order — names are placed in it, so the leaders get the room. lead: named at any zoom.
      properties: { key: p.key, name: p.name || '', rank, src: p.source, sort: { active: 3, top: 2, plain: 1, shop: 0, dim: 0 }[rank], order: i, lead: i < LABEL_TOP_N ? 1 : 0 },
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
    if (capHit) setStatus(`Google cap reached for ${capHit} this month — OSM results only.`);
    runSearch();
  } catch (e) {
    if (e instanceof CapReached) setStatus(`Google cap reached (${e.sku}) — OSM results only.`);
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
  if (app.openKey !== result.place.key) app.cardFull = false; // every place starts in the same low profile
  app.openKey = result.place.key;
  app.state.place = result.place.key;
  persist();
  showCard(result);
  if (reveal) revealOnMap(result.place);
  for (const li of document.querySelectorAll('.row')) li.classList.toggle('is-active', li.dataset.key === app.openKey);
  renderMarkers();
  if (result.place.google?.id) app.ratings.want(result.place);
}

/** A place as a few plain lines: its name, what it is, its address when OSM has one, and a map link. */
function sharePlace(place) {
  const what = [KINDS[place.kind] || place.kind, ...place.cuisines.slice(0, 3).map((c) => c.replace(/_/g, ' '))].join(' · ');
  const text = [place.name || what, place.name ? what : null, streetAddress(place).line || null, googleMapsUrl(place)].filter(Boolean).join('\n');
  if (window.EumapsAndroid?.share) { window.EumapsAndroid.share(text); return; }
  if (navigator.share) { navigator.share({ title: place.name || 'eumaps', text }).catch(() => {}); return; }
  // Nothing here shares: the same lines go to the clipboard, and the app says so.
  copyText(text).then(() => setStatus('Copied — paste it where you want to share it.'), () => setStatus('This browser cannot share or copy here.', true));
}

/**
 * Bring a place into the map's view when it is outside it (a row tapped for somewhere streets
 * away). Only the camera moves: the results stay exactly as they were (onMoveEnd).
 */
function revealOnMap(place) {
  if (!app.map || $('#map-wrap').getBoundingClientRect().height < 40) return;
  const b = currentBounds();
  const mLat = (b.north - b.south) * 0.12, mLon = (b.east - b.west) * 0.12;
  if (place.lat > b.south + mLat && place.lat < b.north - mLat && place.lon > b.west + mLon && place.lon < b.east - mLon) return;
  app.map.easeTo({ center: [place.lon, place.lat], duration: 350 });
}

function showCard(result) {
  app.openPlaceRef = result.place;
  app.openResult = result;
  const card = $('#sheet');
  const body = card.querySelector('.sheet-body');
  const keep = body && card.dataset.key === result.place.key ? body.scrollTop : 0;
  renderPlaceCard(card, result, {
    // The words to look for in reviews: the terms this place matched, or all of them.
    query: (result.termsMatched || splitTerms(app.state.query)).join(' '),
    units: units(),
    areaName: app.area.subdivisionName || app.area.countryName,
    full: app.cardFull,
    geoLinks: IN_ANDROID_APP,
    onClose: closePlace,
    onToggle: () => setCardFull(!app.cardFull),
    onShare: sharePlace,
    onOpenUrl: openExternal,
    onCopyAndOpen: async (place, q) => {
      try { await copyText(q); setStatus(`Copied “${q}” — paste it into the review search in Google Maps.`); } catch { /* clipboard may be blocked */ }
      openExternal(googleMapsUrl(place));
    },
  });
  card.hidden = false;
  if (keep) card.querySelector('.sheet-body').scrollTop = keep;
  // The list keeps its last rows reachable above the strip.
  const strip = card.querySelector('.card-head').offsetHeight + card.querySelector('.card-actions').offsetHeight + card.querySelector('.grab').offsetHeight;
  $('#app').style.setProperty('--card-h', `${strip}px`);
  $('#app').classList.add('has-card');
}

/** The card between its two heights: the strip, and the strip with its details under it. */
function setCardFull(full) {
  app.cardFull = !!full;
  if (app.openResult && !$('#sheet').hidden) showCard(app.openResult);
}

function closePlace() {
  $('#sheet').hidden = true;
  $('#app').classList.remove('has-card');
  app.pendingPlace = null;
  app.cardFull = false;
  app.openResult = null;
  if (app.openKey) {
    app.openKey = null;
    app.openPlaceRef = null;
    app.state.place = null;
    persist();
    for (const li of document.querySelectorAll('.row.is-active')) li.classList.remove('is-active');
    renderMarkers();
  }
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
  const sort = !app.state.query ? 'nearest' : app.state.sort;
  renderLegend(box, legendLines({ hasQuery: !!app.state.query, sort, mode: app.session.mode, fromMe: !!app.meUsed }), { onClose: closeLegend });
  box.hidden = false;
  $('#legend-btn').setAttribute('aria-expanded', 'true');
}

/** One preference changed — in Settings or in the gear's menu: kept, and what it governs brought into line. */
async function applyPref(k, v) {
  app.prefs[k] = v;
  await settings.set('prefs', app.prefs);
  if (k === 'mapStyle') { app.blankStyle = false; app.map.setStyle(STYLE_URLS[v] || STYLE_URLS.dark, { diff: false }); }
  if (k === 'foodLayerUrl') { setFoodLayer(); loadView(); }
  if (k === 'lazyRatings') app.ratings.enabled = v;
  if (k === 'googleSearch') scheduleGoogle();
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
      onOpenSettings: () => { closeGearMenu(); openSettings(); },
    });
    menu.hidden = false;
    gear.setAttribute('aria-expanded', 'true');
  });
  document.addEventListener('pointerdown', (e) => { if (!menu.hidden && !e.target.closest('.gear-wrap')) closeGearMenu(); });
  document.addEventListener('keydown', (e) => { if (e.key === 'Escape' && !menu.hidden) { closeGearMenu(); gear.focus(); } });
}

async function openSettings() {
  const panel = $('#settings');
  let usage = null, usageError = null;
  const draw = async () => {
    const [tiles, google] = await Promise.all([db.count('tiles'), db.count('google')]);
    renderSettings(panel, {
      prefs: app.prefs, usage, usageError, proxyConfigured: !!app.prefs.proxyUrl,
      cacheInfo: `${app.baked ? `Places here come from the food layer baked ${app.baked}. ` : ''}${tiles} map tiles and ${google} Google records cached here.`,
      unknownTerms: app.parsed.unknown,
      onClose: closeModals,
      onChange: async (k, v) => {
        await applyPref(k, v);
        if (k === 'proxyUrl' || k === 'proxyKey') { app.proxy = new Proxy({ baseUrl: app.prefs.proxyUrl, key: app.prefs.proxyKey }); app.ratings = new RatingsLoader(app.proxy, { enabled: app.prefs.lazyRatings !== false, onUpdate: onRatings }); usage = null; usageError = null; loadUsage(); }
        draw(); runSearch();
      },
      onClearCache: async () => { await db.clear('tiles'); await db.clear('areas'); app.places.clear(); draw(); loadView(); },
      onRefreshUsage: () => { usage = null; usageError = null; draw(); loadUsage(); },
      onTeach: async (terms) => {
        try {
          const r = await app.proxy.expandTerm(terms.join(' '), { query: app.state.query, area: app.area });
          if (r?.entries?.length) { app.knowledge.addLearned(r.entries); setStatus(`Learned ${r.entries.length} new meaning${r.entries.length > 1 ? 's' : ''} for “${terms.join(' ')}”.`); runSearch(); }
          else setStatus(`Nothing learned for “${terms.join(' ')}”.`);
        } catch (e) { setStatus(`Could not learn: ${e.message}`, true); }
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
}

/** Put away what sits OVER the app (settings, filters, the gear's menu, the legend). The place card is not one of them. */
function closeModals() {
  closeGearMenu();
  closeLegend();
  $('#settings').hidden = true;
  $('#filters').hidden = true;
  $('#filters-btn').setAttribute('aria-expanded', 'false');
  $('#scrim').hidden = true;
}

function meFeatures() {
  return { type: 'FeatureCollection', features: app.me ? [{ type: 'Feature', geometry: { type: 'Point', coordinates: [app.me.lon, app.me.lat] }, properties: {} }] : [] };
}

/**
 * A new fix: the dot moves. The list is left alone until you are a good block (100 m) from
 * where its distances were measured — a walk should update them; GPS jitter should not
 * shuffle rows under a finger.
 */
const ME_RESORT_M = 100;
function setMe(pos) {
  app.me = { lat: pos.coords.latitude, lon: pos.coords.longitude, accuracy: pos.coords.accuracy, at: Date.now() };
  app.map?.getSource(ME_SRC)?.setData(meFeatures());
  if (!app.meAtRun || distanceM(app.meAtRun.lat, app.meAtRun.lon, app.me.lat, app.me.lon) > ME_RESORT_M) scheduleSearch();
}

function locate() {
  if (!navigator.geolocation) { setStatus('Location is not available in this browser.', true); return; }
  setStatus('Finding you…');
  navigator.geolocation.getCurrentPosition(
    (pos) => {
      setMe(pos);
      setStatus('');
      // Going to where you are is a search there (around you, generously) once the map arrives.
      app.searchOnArrive = true;
      app.map.flyTo({ center: [pos.coords.longitude, pos.coords.latitude], zoom: Math.max(app.map.getZoom(), 15), duration: 800 });
      setTimeout(() => { if (app.searchOnArrive && !app.map.isMoving()) { app.searchOnArrive = false; searchHere('around'); } }, 1500);
      // Permission was given on this tap: from here the dot follows while the app is open.
      app.watching = true;
      if (app.watchId == null) app.watchId = navigator.geolocation.watchPosition(setMe, () => {}, { enableHighAccuracy: true, maximumAge: 10000 });
    },
    (err) => setStatus(err.code === 1 ? 'Location permission was declined — move the map by hand.' : 'Could not get a location.', true),
    { enableHighAccuracy: true, timeout: 12000, maximumAge: 60000 },
  );
}

boot().catch((e) => { setStatus(`Failed to start: ${e.message}`, true); console.error(e); });
