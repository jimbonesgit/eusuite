// Wiring: knowledge + map + Overpass + search + Google, all driven by the URL.

import { Knowledge } from './knowledge.js';
import { OverpassClient, tilesForBounds, MAX_TILES_PER_VIEW } from './overpass.js';
import { placeFromOsm, placeFromTile, KINDS, fmtDistance } from './places.js';
import { parseTerms, splitTerms, applyChipOverrides, searchPlaces, DEFAULT_FILTERS, TIER } from './search.js';
import { readState, writeState } from './state.js';
import { Proxy, linkGoogleResults, restoreLinks, RatingsLoader, CapReached } from './google.js';
import { db, settings } from './db.js';
import { renderChips, renderRow, renderSheet, renderSettings, el } from './ui.js';

const STYLE_URLS = {
  dark: 'https://tiles.openfreemap.org/styles/dark',
  liberty: 'https://tiles.openfreemap.org/styles/liberty',
  positron: 'https://tiles.openfreemap.org/styles/positron',
  bright: 'https://tiles.openfreemap.org/styles/bright',
};
const DEFAULT_VIEW = { lat: 20, lon: 0, zoom: 1.6 }; // the world — nothing about a place is assumed
const MIN_ZOOM_FOR_PLACES = 12;

const $ = (sel) => document.querySelector(sel);
/** Running inside eumaps for Android (eumaps/android), which appends this to its user agent. */
const IN_ANDROID_APP = /\beumaps-android\//.test(navigator.userAgent);
if (IN_ANDROID_APP) document.documentElement.classList.add('in-android-app');

/** Copy text: the phone's clipboard in the Android app, the web clipboard elsewhere. */
async function copyText(text) {
  if (window.EumapsAndroid?.copy) { window.EumapsAndroid.copy(text); return; }
  await navigator.clipboard.writeText(text);
}

const app = {
  knowledge: null,
  map: null,
  overpass: new OverpassClient({ onStatus: (s) => { if (s.phase === 'request' && s.attempt > 1) setStatus(`${thinCount() ? 'Places from the map · ' : ''}OpenStreetMap details: trying ${s.mirror.replace('https://', '').split('/')[0]}…`); } }),
  proxy: null,
  ratings: null,
  prefs: { mapStyle: 'dark', units: 'auto', proxyUrl: '', proxyKey: '', googleSearch: true, lazyRatings: true },
  state: readState(),
  places: new Map(),      // key → Place (OSM + Google-only), for the current loaded area
  area: { country: null, subdivision: null, countryName: null, subdivisionName: null, subdivisions: [] },
  parsed: { chips: [], unknown: [], raw: '' },
  results: [],
  googleRanks: new Map(),
  googleQuery: '',
  googleKey: '',          // which query + match mode the Google ranks belong to
  markers: new Map(),
  openKey: null,
  loadToken: 0,
  searchTimer: null,
  googleTimer: null,
};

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
    if (!$('#sheet').hidden || !$('#settings').hidden) { closeOverlays(); return true; }
    if (!$('#filters').hidden) { $('#filters').hidden = true; $('#filters-btn').setAttribute('aria-expanded', 'false'); return true; }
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
  });
  app.map.addControl(new maplibregl.NavigationControl({ showCompass: false }), 'top-right');
  app.map.on('moveend', onMoveEnd);
  // The map's own tiles hold every food place by name and type; take them as soon as they draw.
  app.map.on('idle', () => { if (absorbMapPlaces()) scheduleSearch(); });
  // Places load from the view straight away — never wait on the map style, which may be
  // slow or fail (tiles are a nicety; the list is the product).
  setStatus('');
  if (app.state.view) setTimeout(onMoveEnd, 0);
  else setStatus('Zoom in to a city, or tap ◎ for where you are.');
  app.map.on('error', (e) => { if (/style|tile/i.test(String(e?.error?.message || ''))) setStatus('Map tiles are not loading — the list still works.', true); });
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
  $('#map-toggle').addEventListener('click', () => {
    const w = $('#map-wrap');
    if (w.classList.contains('is-collapsed')) w.classList.remove('is-collapsed');
    else if (w.classList.contains('is-expanded')) w.classList.replace('is-expanded', 'is-collapsed');
    else w.classList.add('is-expanded');
    setTimeout(() => app.map.resize(), 260);
  });
  $('#filters-btn').addEventListener('click', () => { const f = $('#filters'); f.hidden = !f.hidden; $('#filters-btn').setAttribute('aria-expanded', String(!f.hidden)); });
  for (const b of document.querySelectorAll('.sort-btn')) b.addEventListener('click', () => { app.state.sort = b.dataset.sort; persist(); applyStateToControls(); runSearch(); });
  const kf = $('#kind-filters');
  for (const [k, label] of Object.entries(KINDS)) kf.append(el('label', { class: 'check' }, el('input', { type: 'checkbox', dataset: { kind: k } }), ` ${label}`));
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
}

function applyStateToControls() {
  const s = app.state;
  if ($('#q').value !== s.query) $('#q').value = s.query;
  $('#clear-q').hidden = !s.query;
  for (const b of document.querySelectorAll('.sort-btn')) b.classList.toggle('is-on', b.dataset.sort === s.sort);
  for (const i of document.querySelectorAll('#filters input[data-filter]')) i.checked = !!s.filters[i.dataset.filter];
  for (const i of document.querySelectorAll('#filters input[data-diet]')) i.checked = s.filters.diets.includes(i.dataset.diet);
  for (const i of document.querySelectorAll('#filters input[data-kind]')) i.checked = s.filters.kinds.includes(i.dataset.kind);
  const n = Object.values(s.filters).reduce((acc, v) => acc + (Array.isArray(v) ? v.length : v ? 1 : 0), 0);
  const fb = $('#filters-btn');
  fb.classList.toggle('is-on', n > 0); fb.classList.toggle('has-count', n > 0); fb.dataset.count = n;
}

function persist(opts) { writeState(app.state, opts); }

// ── map movement → Overpass ───────────────────────────────────────────────
function currentBounds() {
  const b = app.map.getBounds();
  return { south: b.getSouth(), west: b.getWest(), north: b.getNorth(), east: b.getEast() };
}

async function onMoveEnd() {
  const c = app.map.getCenter();
  app.state.view = { lat: c.lat, lon: c.lng, zoom: app.map.getZoom() };
  persist();
  if (app.map.getZoom() < MIN_ZOOM_FOR_PLACES) { setStatus('Zoom in to load places (city level).'); return; }
  const bounds = currentBounds();
  const tiles = tilesForBounds(bounds);
  const token = ++app.loadToken;
  runSearch(); // the list speaks for the new view at once ("waiting for OpenStreetMap"), not the old one
  absorbMapPlaces();
  setStatus(tiles.length > MAX_TILES_PER_VIEW ? `Large area — loading the ${MAX_TILES_PER_VIEW} nearest tiles. Zoom in for everything.` : thinCount() ? 'Loading cuisines and hours from OpenStreetMap…' : 'Loading places from OpenStreetMap…');
  app.overpass.areaCodes(c.lat, c.lng).then((codes) => { if (token === app.loadToken) { app.area = codes || app.area; runSearch(); } });
  try {
    const res = await app.overpass.loadBounds(bounds, {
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
    setStatus(res.truncated ? `Showing the nearest ${MAX_TILES_PER_VIEW} tiles — zoom in to see everything.` : age != null && age > 24 ? `From cache (${Math.round(age / 24)} d old)` : '');
    runSearch();
    scheduleGoogle();
  } catch (e) {
    if (token !== app.loadToken) return;
    // Not an error when the map already gave the places: only cuisines, hours and diets are missing.
    if (thinCount()) setStatus('OpenStreetMap is not answering — places from the map, matched by name. Cuisines and hours come when it does.');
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
  return thinCount() > app.places.size / 2 ? el('div', {}, 'Cuisines and opening hours come from OpenStreetMap, which isn’t answering yet — for now this goes by names and place types.') : null;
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
  // Forget places far outside the view to keep memory bounded.
  const b = currentBounds();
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
  renderChips($('#chips'), app.parsed.chips, app.state.chipOverrides, (key, weight) => {
    if (key === null) app.state.chipOverrides = {};
    else for (const k of [].concat(key)) app.state.chipOverrides[k] = weight;
    persist(); runSearch();
  }, { terms: app.parsed.terms, match: app.state.match, onMatch: (m) => { app.state.match = m; app.state.scroll = 0; persist(); runSearch(); scheduleGoogle(); } });
  const center = app.state.view ? { lat: app.state.view.lat, lon: app.state.view.lon } : null;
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
  const b = app.map ? currentBounds() : null;
  const inView = [...app.places.values()].filter((p) => !b || (p.lat >= b.south && p.lat <= b.north && p.lon >= b.west && p.lon <= b.east));
  app.results = searchPlaces(inView, chips, { ...DEFAULT_FILTERS, ...app.state.filters }, app.state.sort, ctx);
  renderList();
  renderMarkers();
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
  $('#count').textContent = total ? `${app.state.query ? answers : total}${app.results.length > 300 ? ' (300 shown)' : ''}` : '';
  if (!total) {
    empty.hidden = false;
    empty.replaceChildren();
    if (!app.places.size) {
      if (!app.state.view || (app.map && app.map.getZoom() < MIN_ZOOM_FOR_PLACES)) empty.append(el('div', { class: 'big' }, 'Where are you eating?'), el('div', {}, 'Zoom the map into a city, or use your location.'), el('button', { type: 'button', class: 'btn primary', onClick: locate }, 'Use my location'));
      else empty.append(el('div', { class: 'big' }, 'No food places here yet'), el('div', {}, 'Waiting for the map and OpenStreetMap…'));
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
  const keep = new Set();
  const top = new Set(app.results.slice(0, 10).map((r) => r.place.key));
  const shown = app.results.slice(0, 300);
  for (const r of shown) {
    const p = r.place;
    keep.add(p.key);
    let m = app.markers.get(p.key);
    if (!m) {
      const node = el('div', { class: 'marker', title: p.name || '' });
      node.addEventListener('click', (e) => { e.stopPropagation(); openPlace(r); });
      m = new maplibregl.Marker({ element: node }).setLngLat([p.lon, p.lat]).addTo(app.map);
      app.markers.set(p.key, m);
    }
    const node = m.getElement();
    node.className = `marker${app.state.query ? (top.has(p.key) ? ' is-top' : ' is-dim') : ''}${p.source === 'google' ? ' is-google' : ''}${p.key === app.openKey ? ' is-active' : ''}`;
    node.title = p.name || '';
  }
  for (const [k, m] of app.markers) if (!keep.has(k)) { m.remove(); app.markers.delete(k); }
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
      window.open(googleMapsUrlFor(place), '_blank', 'noopener');
    },
  });
  sheet.hidden = false;
  $('#scrim').hidden = false;
}
function googleMapsUrlFor(place) { return $('#sheet .btn.primary')?.href || `https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(place.name || '')}`; }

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
        if (k === 'mapStyle') app.map.setStyle(STYLE_URLS[v] || STYLE_URLS.dark);
        if (k === 'proxyUrl' || k === 'proxyKey') { app.proxy = new Proxy({ baseUrl: app.prefs.proxyUrl, key: app.prefs.proxyKey }); app.ratings = new RatingsLoader(app.proxy, { enabled: app.prefs.lazyRatings !== false, onUpdate: onRatings }); usage = null; usageError = null; loadUsage(); }
        if (k === 'lazyRatings') app.ratings.enabled = v;
        if (k === 'googleSearch') scheduleGoogle();
        draw(); runSearch();
      },
      onClearCache: async () => { await db.clear('tiles'); await db.clear('areas'); app.places.clear(); draw(); onMoveEnd(); },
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
  $('#scrim').hidden = true;
  if (app.openKey) {
    app.openKey = null;
    app.state.place = null;
    persist();
    for (const li of document.querySelectorAll('.row.is-active')) li.classList.remove('is-active');
    renderMarkers();
  }
}

function locate() {
  if (!navigator.geolocation) { setStatus('Location is not available in this browser.', true); return; }
  setStatus('Finding you…');
  navigator.geolocation.getCurrentPosition(
    (pos) => { app.map.flyTo({ center: [pos.coords.longitude, pos.coords.latitude], zoom: Math.max(app.map.getZoom(), 15), duration: 800 }); },
    (err) => setStatus(err.code === 1 ? 'Location permission was declined — move the map by hand.' : 'Could not get a location.', true),
    { enableHighAccuracy: true, timeout: 12000, maximumAge: 60000 },
  );
}

boot().catch((e) => { setStatus(`Failed to start: ${e.message}`, true); console.error(e); });
