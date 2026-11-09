// Wiring: knowledge + map + Overpass + search + Google, all driven by the URL.

import { Knowledge } from './knowledge.js';
import { OverpassClient, tilesForBounds, MAX_TILES_PER_VIEW } from './overpass.js';
import { placeFromOsm, placeFromTile, KINDS, KIND_GROUPS, fmtDistance, distanceM, googleMapsUrl } from './places.js';
import { parseTerms, splitTerms, applyChipOverrides, searchPlaces, DEFAULT_FILTERS, TIER } from './search.js';
import { readState, writeState } from './state.js';
import { Proxy, linkGoogleResults, restoreLinks, RatingsLoader, CapReached } from './google.js';
import { db, settings } from './db.js';
import { FoodLayer } from './foodlayer.js';
import { renderChips, renderRow, renderSheet, renderSettings, el } from './ui.js';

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
  if (app.proxy.enabled) app.proxy.learnedLexicon().then((r) => { if (r?.entries?.length) { app.knowledge.addLearned(r.entries); scheduleSearch(); } }).catch(() => {});
  initMap();
  initControls();
  applyStateToControls();
  runSearch(); // chips for a query that arrived in the URL, before any places load
  // The Android app carries every file itself; only the web build needs a service worker.
  if ('serviceWorker' in navigator && location.protocol.startsWith('http') && !IN_ANDROID_APP) navigator.serviceWorker.register('./sw.js').catch(() => {});
  // The Android app's Back: close what is open first; false = let Android step back.
  window.__eumapsBack = () => {
    if (!$('#sheet').hidden || !$('#settings').hidden || !$('#filters').hidden) { closeOverlays(); return true; }
    return false;
  };
  // A hook for the UI smoke test (tests/app.test.html): inject an Overpass fixture and read results.
  window.__eumaps = { app, absorbElements, runSearch, setStatus };
  window.addEventListener('hashchange', () => { app.state = readState(); applyStateToControls(); scheduleSearch(); if (app.state.view) app.map.jumpTo({ center: [app.state.view.lon, app.state.view.lat], zoom: app.state.view.zoom }); });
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
    // Flat and north-up: a stray two-finger drag never tilts or turns the map, so dots sit on their streets.
    pitchWithRotate: false,
    touchPitch: false,
    dragRotate: false,
    maxPitch: 0,
  });
  app.map.touchZoomRotate.disableRotation();
  app.map.addControl(new maplibregl.NavigationControl({ showCompass: false }), 'top-right');
  // The attribution starts folded to its ⓘ (it opens on a tap); unfolded it hid a strip of the map.
  app.map.once('load', () => { const a = document.querySelector('.maplibregl-ctrl-attrib'); a?.classList.remove('maplibregl-compact-show'); a?.querySelector('button')?.setAttribute('aria-expanded', 'false'); });
  app.map.on('style.load', ensureLayers);
  app.map.on('moveend', onMoveEnd);
  // The map's own tiles hold every food place by name and type; take them as soon as they draw.
  app.map.on('idle', () => { if (absorbMapPlaces()) scheduleSearch(); });
  app.map.on('click', PLACES_HIT, onMapTap);
  app.map.on('mouseenter', PLACES_HIT, () => { app.map.getCanvas().style.cursor = 'pointer'; });
  app.map.on('mouseleave', PLACES_HIT, () => { app.map.getCanvas().style.cursor = ''; });
  // Places load from the view straight away — never wait on the map style, which may be
  // slow or fail (tiles are a nicety; the list is the product).
  setStatus('');
  if (app.state.view) setTimeout(onMoveEnd, 0);
  else setStatus('Zoom in to a city, or tap ◎ for where you are.');
  app.map.on('error', (e) => {
    // No style could load at all (offline, tile server down): draw the dots on a plain ground.
    if (!app.map.getStyle() && !app.blankStyle) { app.blankStyle = true; app.map.setStyle(EMPTY_STYLE); }
    if (!app.map.getStyle() || app.blankStyle || /style|tile/i.test(String(e?.error?.message || ''))) setStatus('Map tiles are not loading — places still show as dots, and the list works.', true);
  });
  // Back online after a blank start: ask for the real map again.
  window.addEventListener('online', () => { if (app.blankStyle) { app.blankStyle = false; app.map.setStyle(STYLE_URLS[app.prefs.mapStyle] || STYLE_URLS.dark, { diff: false }); } });
}

/** The dots' sources and layers, added to every style as it loads (a style change wipes them). */
function ensureLayers() {
  const m = app.map;
  if (!m.getSource(PLACES_SRC)) m.addSource(PLACES_SRC, { type: 'geojson', data: { type: 'FeatureCollection', features: app.placeFeatures } });
  if (!m.getSource(ME_SRC)) m.addSource(ME_SRC, { type: 'geojson', data: meFeatures() });
  // A wide invisible disc under each dot: a finger lands on it.
  if (!m.getLayer(PLACES_HIT)) m.addLayer({ id: PLACES_HIT, type: 'circle', source: PLACES_SRC, paint: { 'circle-radius': 16, 'circle-color': '#000000', 'circle-opacity': 0 } });
  if (!m.getLayer('eumaps-places-glow')) m.addLayer({ id: 'eumaps-places-glow', type: 'circle', source: PLACES_SRC, filter: ['==', ['get', 'rank'], 'top'], paint: { 'circle-radius': 13, 'circle-color': '#FD5F3A', 'circle-opacity': 0.3, 'circle-blur': 0.7 } });
  if (!m.getLayer('eumaps-places-dot')) {
    m.addLayer({
      id: 'eumaps-places-dot', type: 'circle', source: PLACES_SRC,
      layout: { 'circle-sort-key': ['get', 'sort'] },
      paint: {
        'circle-radius': ['match', ['get', 'rank'], 'active', 8, 'top', 7, 5],
        'circle-color': ['case',
          ['==', ['get', 'rank'], 'active'], '#E8B84B',
          ['==', ['get', 'src'], 'google'], '#C39BE0',
          ['==', ['get', 'rank'], 'top'], '#FD5F3A',
          ['==', ['get', 'rank'], 'dim'], '#8A5500',
          '#D4860A'],
        'circle-opacity': ['match', ['get', 'rank'], 'dim', 0.6, 1],
        'circle-stroke-color': '#14110E',
        'circle-stroke-width': 1.5,
        'circle-stroke-opacity': ['match', ['get', 'rank'], 'dim', 0.6, 1],
      },
    });
  }
  if (!m.getLayer('eumaps-me-halo')) m.addLayer({ id: 'eumaps-me-halo', type: 'circle', source: ME_SRC, paint: { 'circle-radius': 18, 'circle-color': '#E8B84B', 'circle-opacity': 0.2 } });
  if (!m.getLayer('eumaps-me')) m.addLayer({ id: 'eumaps-me', type: 'circle', source: ME_SRC, paint: { 'circle-radius': 7, 'circle-color': '#E4DACD', 'circle-stroke-color': '#D4860A', 'circle-stroke-width': 3 } });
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
  $('#brand').addEventListener('click', openSettings);
  initDivider();
  initSheetSwipe($('#sheet'));
  initSheetSwipe($('#settings'));
  $('#filters-btn').addEventListener('click', () => { const f = $('#filters'); const open = f.hidden; closeOverlays(); if (open) { f.hidden = false; $('#scrim').hidden = false; $('#filters-btn').setAttribute('aria-expanded', 'true'); } });
  $('#filters-close').addEventListener('click', closeOverlays);
  initSheetSwipe($('#filters'));
  for (const b of document.querySelectorAll('.sort-btn')) b.addEventListener('click', () => { app.state.sort = b.dataset.sort; persist(); applyStateToControls(); runSearch(); });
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
  $('#scrim').addEventListener('click', closeOverlays);
  document.addEventListener('keydown', (e) => { if (e.key === 'Escape') closeOverlays(); });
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
  const n = Object.values(s.filters).reduce((acc, v) => acc + (Array.isArray(v) ? v.length : v ? 1 : 0), 0);
  const fb = $('#filters-btn');
  fb.classList.toggle('is-on', n > 0); fb.classList.toggle('has-count', n > 0); fb.dataset.count = n;
}

function persist(opts) { writeState(app.state, opts); }

// ── the bar between map and list: drag to size the map, tap to hide or show it ────
const MAP_HEIGHT_KEY = 'eumaps.mapHeight';
const MAP_OPEN_KEY = 'eumaps.mapHeightOpen';
function initDivider() {
  const d = $('#divider'), w = $('#map-wrap'), main = $('.main');
  let startY = 0, startH = 0, moved = false, raf = 0, pointer = null;
  const maxH = () => Math.max(120, main.clientHeight - d.offsetHeight - 88); // a row of the list always stays
  const read = (k) => { try { const v = localStorage.getItem(k); return v == null ? null : +v; } catch { return null; } };
  const keep = (k, v) => { try { localStorage.setItem(k, String(Math.round(v))); } catch { /* storage may be blocked */ } };
  const setH = (h) => {
    w.style.height = `${h}px`;
    w.classList.toggle('is-collapsed', h < 8);
    if (!raf) raf = requestAnimationFrame(() => { raf = 0; app.map.resize(); });
  };
  const settle = (h) => { const snapped = h < 48 ? 0 : h > maxH() - 24 ? maxH() : h; setH(snapped); keep(MAP_HEIGHT_KEY, snapped); if (snapped > 0) keep(MAP_OPEN_KEY, snapped); };
  d.addEventListener('pointerdown', (e) => { pointer = e.pointerId; d.setPointerCapture(pointer); startY = e.clientY; startH = w.getBoundingClientRect().height; moved = false; w.classList.add('is-dragging'); });
  d.addEventListener('pointermove', (e) => {
    if (e.pointerId !== pointer) return;
    const dy = e.clientY - startY;
    if (!moved && Math.abs(dy) > 4) moved = true;
    if (moved) setH(Math.max(0, Math.min(maxH(), startH + dy)));
  });
  const end = (e) => {
    if (e.pointerId !== pointer) return;
    pointer = null;
    w.classList.remove('is-dragging');
    const h = w.getBoundingClientRect().height;
    if (moved) settle(h);
    else settle(h < 8 ? (read(MAP_OPEN_KEY) || Math.round(main.clientHeight * 0.38)) : 0); // a tap: hide ⇄ show
  };
  d.addEventListener('pointerup', end);
  d.addEventListener('pointercancel', end);
  const saved = read(MAP_HEIGHT_KEY);
  if (saved != null && matchMedia('(max-width: 899px)').matches) setH(Math.min(saved, maxH()));
}

/** Swipe a bottom sheet down to close it (the grabber and head always; the body once it is at its top). */
function initSheetSwipe(panel) {
  let startY = 0, dy = 0, pointer = null, captured = false, scroller = null, t0 = 0;
  panel.addEventListener('pointerdown', (e) => {
    if (e.pointerType === 'mouse' && e.target.closest('.sheet-body')) return; // a mouse selects text in the body
    if (e.target.closest('button, a, input, select, textarea, summary')) return;
    pointer = e.pointerId; startY = e.clientY; dy = 0; captured = false; t0 = performance.now();
    scroller = e.target.closest('.sheet-body');
    panel.classList.remove('is-settling');
  });
  panel.addEventListener('pointermove', (e) => {
    if (e.pointerId !== pointer) return;
    const d = e.clientY - startY;
    if (!captured) {
      if (Math.abs(d) < 6) return;
      if (d < 0 || (scroller && scroller.scrollTop > 0)) { pointer = null; return; } // that is a scroll
      captured = true;
      panel.setPointerCapture(pointer);
    }
    dy = Math.max(0, d);
    panel.style.transform = `translateY(${dy}px)`;
  });
  const end = (e) => {
    if (e.pointerId !== pointer) return;
    pointer = null;
    if (!captured) return;
    panel.releasePointerCapture(e.pointerId);
    const speed = dy / Math.max(1, performance.now() - t0); // px per ms
    const h = panel.getBoundingClientRect().height;
    panel.classList.add('is-settling');
    if (dy > h * 0.3 || speed > 0.5) {
      panel.style.transform = `translateY(${h}px)`;
      setTimeout(() => { closeOverlays(); panel.style.transform = ''; panel.classList.remove('is-settling'); }, 180);
    } else {
      panel.style.transform = '';
      setTimeout(() => panel.classList.remove('is-settling'), 200);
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

/**
 * "Around here": the map's view, widened to at least a short walk each way. At street
 * zoom the view is one block — the list would name three places and call "pizza" absent
 * while the pizzeria sat a street beyond the edge; with the map folded away there is no
 * view at all. Everything loaded around the centre counts; Nearest says how far.
 */
// 2.5 km each way: a city's worth, now that a baked food layer makes tiles free (docs/DECISIONS.md).
const MIN_HALF_SPAN_M = 2500;
function searchBounds() {
  const b = currentBounds();
  const cLat = (b.north + b.south) / 2, cLon = (b.east + b.west) / 2;
  const dLat = MIN_HALF_SPAN_M / 111320;
  const dLon = MIN_HALF_SPAN_M / (111320 * Math.max(0.2, Math.cos((cLat * Math.PI) / 180)));
  return { south: Math.min(b.south, cLat - dLat), north: Math.max(b.north, cLat + dLat), west: Math.min(b.west, cLon - dLon), east: Math.max(b.east, cLon + dLon) };
}

/**
 * The map moved: the view is remembered and the list answers for it at once; Overpass is
 * asked only once the map has been still for a moment, and any load still running for the
 * previous view is cancelled first. Overpass allows two requests in flight per connection
 * and rate-limits (429) beyond that — a few pans used to stack several loads at once.
 */
const LOAD_QUIET_MS = 600;
function onMoveEnd() {
  const c = app.map.getCenter();
  app.state.view = { lat: c.lat, lon: c.lng, zoom: app.map.getZoom() };
  persist();
  runSearch(); // the list speaks for the new view at once, not the old one
  absorbMapPlaces();
  clearTimeout(app.loadTimer);
  app.loadTimer = setTimeout(loadView, LOAD_QUIET_MS);
}

async function loadView() {
  const c = app.map.getCenter();
  app.loadCtrl?.abort();
  if (app.map.getZoom() < MIN_ZOOM_FOR_PLACES) { setStatus('Zoom in to load places (city level).'); return; }
  const bounds = searchBounds();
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
    setStatus(res.truncated ? `Showing the nearest ${MAX_TILES_PER_VIEW} tiles — zoom in to see everything.` : res.baked ? `OpenStreetMap places baked ${res.baked}` : age != null && age > 24 ? `From cache (${Math.round(age / 24)} d old)` : '');
    runSearch();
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
  runSearch();
  scheduleGoogle();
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
  const b = app.map ? searchBounds() : null;
  // Distances are from you when you are on the map being looked at, else from its centre.
  const meHere = app.me && b && app.me.lat >= b.south - (b.north - b.south) && app.me.lat <= b.north + (b.north - b.south) && app.me.lon >= b.west - (b.east - b.west) && app.me.lon <= b.east + (b.east - b.west);
  const center = meHere ? { lat: app.me.lat, lon: app.me.lon } : app.state.view ? { lat: app.state.view.lat, lon: app.state.view.lon } : null;
  const ctx = {
    knowledge: app.knowledge,
    now: new Date(),
    center,
    localCuisines: app.knowledge.localCuisines(areaCodeList()),
    areaName: app.area.subdivisionName || app.area.countryName || null,
    areaNames: areaNames(),
    googleRanks: app.googleKey === googleKey() ? app.googleRanks : new Map(),
    googleQuery: app.googleQuery,
    terms: app.parsed.terms,
    match: app.state.match,
  };
  const inView = [...app.places.values()].filter((p) => !b || (p.lat >= b.south && p.lat <= b.north && p.lon >= b.west && p.lon <= b.east));
  const filters = { ...DEFAULT_FILTERS, ...app.state.filters };
  app.results = searchPlaces(inView, chips, filters, app.state.sort, ctx);
  renderChips($('#chips'), app.parsed.chips, app.state.chipOverrides, (key, weight) => {
    if (key === null) app.state.chipOverrides = {};
    else for (const k of [].concat(key)) app.state.chipOverrides[k] = weight;
    persist(); runSearch();
  }, { terms: app.parsed.terms, match: app.state.match, counts: chipCounts(inView, filters, ctx), onMatch: (m) => { app.state.match = m; app.state.scroll = 0; persist(); runSearch(); scheduleGoogle(); } });
  renderList();
  renderMarkers();
}

/**
 * What each chip brings here, under the current filters: how many listed places carry
 * its evidence. Every chip counts at its own weight, overrides aside, so a removed chip
 * says what it would add back and a suggested word that adds nothing can say so.
 */
function chipCounts(places, filters, ctx) {
  const counts = new Map();
  if (!app.parsed.chips.length) return counts;
  const results = searchPlaces(places, app.parsed.chips, filters, app.state.sort, ctx);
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
  list.replaceChildren();
  const u = units();
  const frag = document.createDocumentFragment();
  const shown = app.results.slice(0, 300);
  const answers = app.results.filter((r) => r.direct).length;
  for (const [i, r] of shown.entries()) {
    const prev = i ? shown[i - 1].tier : TIER.ANSWER;
    if (app.state.query && r.tier !== TIER.ANSWER && (i === 0 || prev === TIER.ANSWER) && r.tier < TIER.RELATED) frag.append(possibleHeading(answers));
    if (app.state.query && r.tier === TIER.RELATED && (i === 0 || prev < TIER.RELATED)) frag.append(relatedHeading(answers || shown.some((x) => x.tier < TIER.RELATED)));
    const row = renderRow(r, { units: u, active: r.place.key === app.openKey, onOpen: openPlace, termCount: app.parsed.terms.length });
    if (r.place.google?.id && app.ratings.needs(r.place)) app.ratings.observe(row, r.place);
    frag.append(row);
  }
  list.append(frag);
  document.querySelector('[data-sort="google"]').hidden = !(app.googleRanks.size && app.googleKey === googleKey());
  const total = app.results.length;
  $('#count').textContent = total ? `${app.state.query ? `${answers} answer${answers === 1 ? '' : 's'}` : `${total} place${total === 1 ? '' : 's'}`}${app.results.length > 300 ? ' (300 shown)' : ''}` : '';
  if (!total) {
    empty.hidden = false;
    empty.replaceChildren();
    if (!app.places.size) {
      if (!app.state.view || (app.map && app.map.getZoom() < MIN_ZOOM_FOR_PLACES)) empty.append(el('div', { class: 'big' }, 'Where are you eating?'), el('div', {}, 'Zoom the map into a city, or use your location.'), el('button', { type: 'button', class: 'btn primary', onClick: locate }, 'Use my location'));
      else empty.append(el('div', { class: 'big' }, 'No food places here yet'), el('div', {}, 'Waiting for the map and OpenStreetMap…'));
    } else if (!app.state.query) {
      empty.append(el('div', { class: 'big' }, 'No food places around here'), el('div', {}, 'Drag the map somewhere busier, or zoom out.'));
    } else if (app.parsed.terms.length > 1 && app.state.match === 'all') {
      empty.append(el('div', { class: 'big' }, 'Nothing here matches all of them'), el('div', {}, `“${app.parsed.terms.map((t) => t.raw).join('”, “')}”`), thinNote(),
        el('button', { type: 'button', class: 'btn small', onClick: () => { app.state.match = 'any'; persist(); runSearch(); scheduleGoogle(); } }, 'Show places matching any'));
    } else {
      empty.append(el('div', { class: 'big' }, `No matches for “${app.state.query}” here`), thinNote(), el('div', {}, app.parsed.unknown.length ? `“${app.parsed.unknown.join('”, “')}” isn’t a word eumaps knows yet. ` : '', 'Try a cuisine, a dish, or a vibe like “late night”, or zoom out.'));
      if (app.parsed.unknown.length && app.proxy?.enabled) empty.append(el('button', { type: 'button', class: 'btn small', onClick: openSettings }, 'Teach eumaps this word'));
    }
  } else empty.hidden = true;
  if (app.state.scroll) requestAnimationFrame(() => { $('#list-wrap').scrollTop = app.state.scroll; });
}

function renderMarkers() {
  const top = new Set(app.results.slice(0, 10).map((r) => r.place.key));
  app.placeFeatures = app.results.slice(0, 300).map((r, i) => {
    const p = r.place;
    const rank = p.key === app.openKey ? 'active' : !app.state.query ? 'plain' : top.has(p.key) ? 'top' : 'dim';
    return {
      type: 'Feature', id: i,
      geometry: { type: 'Point', coordinates: [p.lon, p.lat] },
      properties: { key: p.key, name: p.name || '', rank, src: p.source, sort: { active: 3, top: 2, plain: 1, dim: 0 }[rank] },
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
  if (!terms.length || !app.map || app.map.getZoom() < MIN_ZOOM_FOR_PLACES) return;
  const bounds = currentBounds();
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
  if (places.length) { runSearch(); if (app.openKey) { const r = app.results.find((x) => x.place.key === app.openKey); if (r) showSheet(r); } }
}

// ── overlays ──────────────────────────────────────────────────────────────
function openPlace(result) {
  app.openKey = result.place.key;
  app.state.place = result.place.key;
  persist();
  showSheet(result);
  for (const li of document.querySelectorAll('.row')) li.classList.toggle('is-active', li.dataset.key === app.openKey);
  renderMarkers();
  if (result.place.google?.id) app.ratings.want(result.place);
}

function showSheet(result) {
  const sheet = $('#sheet');
  renderSheet(sheet, result, {
    // The words to look for in reviews: the terms this place matched, or all of them.
    query: (result.termsMatched || splitTerms(app.state.query)).join(' '),
    units: units(),
    areaName: app.area.subdivisionName || app.area.countryName,
    knowledge: app.knowledge,
    onClose: closeOverlays,
    onCopyAndOpen: async (place, q) => {
      try { await copyText(q); setStatus(`Copied “${q}” — paste it into the review search in Google Maps.`); } catch { /* clipboard may be blocked */ }
      openExternal(googleMapsUrl(place));
    },
  });
  sheet.hidden = false;
  $('#scrim').hidden = false;
}

async function openSettings() {
  const panel = $('#settings');
  let usage = null, usageError = null;
  const draw = async () => {
    const [tiles, google] = await Promise.all([db.count('tiles'), db.count('google')]);
    renderSettings(panel, {
      prefs: app.prefs, usage, usageError, proxyConfigured: !!app.prefs.proxyUrl,
      cacheInfo: `${tiles} map tiles and ${google} Google records cached here.`,
      unknownTerms: app.parsed.unknown,
      onClose: closeOverlays,
      onChange: async (k, v) => {
        app.prefs[k] = v;
        await settings.set('prefs', app.prefs);
        if (k === 'mapStyle') { app.blankStyle = false; app.map.setStyle(STYLE_URLS[v] || STYLE_URLS.dark, { diff: false }); }
        if (k === 'foodLayerUrl') { setFoodLayer(); loadView(); }
        if (k === 'proxyUrl' || k === 'proxyKey') { app.proxy = new Proxy({ baseUrl: app.prefs.proxyUrl, key: app.prefs.proxyKey }); app.ratings = new RatingsLoader(app.proxy, { enabled: app.prefs.lazyRatings !== false, onUpdate: onRatings }); usage = null; usageError = null; loadUsage(); }
        if (k === 'lazyRatings') app.ratings.enabled = v;
        if (k === 'googleSearch') scheduleGoogle();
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
        closeOverlays();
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

function closeOverlays() {
  $('#sheet').hidden = true;
  $('#settings').hidden = true;
  $('#filters').hidden = true;
  $('#filters-btn').setAttribute('aria-expanded', 'false');
  $('#scrim').hidden = true;
  if (app.openKey) {
    app.openKey = null;
    app.state.place = null;
    persist();
    for (const li of document.querySelectorAll('.row.is-active')) li.classList.remove('is-active');
    renderMarkers();
  }
}

function meFeatures() {
  return { type: 'FeatureCollection', features: app.me ? [{ type: 'Feature', geometry: { type: 'Point', coordinates: [app.me.lon, app.me.lat] }, properties: {} }] : [] };
}

/** A new fix: move the dot; re-sort distances once it has moved a street, not every metre. */
function setMe(pos) {
  const prev = app.me;
  app.me = { lat: pos.coords.latitude, lon: pos.coords.longitude, accuracy: pos.coords.accuracy, at: Date.now() };
  app.map?.getSource(ME_SRC)?.setData(meFeatures());
  if (!prev || distanceM(prev.lat, prev.lon, app.me.lat, app.me.lon) > 25) scheduleSearch();
}

function locate() {
  if (!navigator.geolocation) { setStatus('Location is not available in this browser.', true); return; }
  setStatus('Finding you…');
  navigator.geolocation.getCurrentPosition(
    (pos) => {
      setMe(pos);
      setStatus('');
      app.map.flyTo({ center: [pos.coords.longitude, pos.coords.latitude], zoom: Math.max(app.map.getZoom(), 15), duration: 800 });
      // Permission was given on this tap: from here the dot follows while the app is open.
      app.watching = true;
      if (app.watchId == null) app.watchId = navigator.geolocation.watchPosition(setMe, () => {}, { enableHighAccuracy: true, maximumAge: 10000 });
    },
    (err) => setStatus(err.code === 1 ? 'Location permission was declined — move the map by hand.' : 'Could not get a location.', true),
    { enableHighAccuracy: true, timeout: 12000, maximumAge: 60000 },
  );
}

boot().catch((e) => { setStatus(`Failed to start: ${e.message}`, true); console.error(e); });
