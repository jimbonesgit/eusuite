// MAP LAYERS (Jim, 2026-11-22: "showing real geography is awesome, having more layers in general is
// a future feature request … could be the time to develop the layers already"). Three things, one module:
//
//  1. the BASE MAP: the looks eumaps already had, named plainly (BASE_MAPS);
//  2. what is SHOWN ON THE MAP (OVERLAYS): public transport, cycling, paths, water, parks, borders —
//     each drawn from the vector tiles the map is ALREADY fetching (OpenMapTiles layers
//     `transportation`, `poi`, `waterway`, `water`, `water_name`, `park`, `landcover`, `boundary`,
//     `mountain_peak`), so switching one on asks nobody for anything. The one exception says so:
//     "Relief far out" (small pictures from the same map server, only below zoom 7);
//  3. GEOGRAPHY at the country and world tiers (docs/ZOOM.md): below zoom 10 the names of countries,
//     regions, cities and water are made legible, borders are drawn clearly, and — where the style
//     does not draw them — seas, rivers, the names of seas and lakes, and the highest peaks.
//
// Everything here is PURE: a style (as `map.getStyle()` gives it) goes in, a plan of layers to add
// and properties to set comes out. main.js applies the plan; tests/layers.test.js reads it. Nothing
// here knows a layer ID of any style: styles are read by what their layers draw (`source-layer`,
// type, filter), so the four looks — and one changed upstream tomorrow — are treated alike.

import { TIERS } from './markers.js';

/** Below this zoom the map is geography (markers.js TIERS.city). */
export const WIDE_ZOOM = TIERS.city;

/** The base maps, in the order shown (today's default first). `relief`: the style itself carries shaded relief far out. */
export const BASE_MAPS = [
  { id: 'dark', label: 'Dark', ui: 'base_dark' },
  { id: 'liberty', label: 'Standard', ui: 'base_liberty', note: 'With shaded relief when zoomed far out', noteUi: 'base_liberty_note', relief: true },
  { id: 'positron', label: 'Light', ui: 'base_positron' },
  { id: 'bright', label: 'Bright', ui: 'base_bright' },
  // Photographs from space under the Dark map's names, roads and borders (SATELLITE below). `style`: whose style it is drawn with.
  { id: 'satellite', label: 'Satellite', ui: 'base_satellite', note: 'Photographs from space, taken 2016: sharp down to a town, a blur at street level. Two more servers are asked for the pictures.', noteUi: 'base_satellite_note', style: 'dark', imagery: true },
];
/** Which of the map server's styles a base map is drawn with (Satellite: Dark's names and lines over the pictures). */
export const baseStyle = (id) => BASE_MAPS.find((b) => b.id === id)?.style || id;
/** Is this base map photographs (the ground is not the style's own)? */
export const isImagery = (id) => !!BASE_MAPS.find((b) => b.id === id)?.imagery;

/**
 * What can be shown on the map, in the order shown (how often people ask, never the alphabet).
 * `asks`: switching it on makes the map ask its server for something more (said beside the switch).
 */
export const OVERLAYS = [
  { id: 'transit', label: 'Public transport', ui: 'ov_transit', note: 'Railways, trams, metro and stops', noteUi: 'ov_transit_note' },
  { id: 'cycling', label: 'Cycling', ui: 'ov_cycling', note: 'Cycle paths', noteUi: 'ov_cycling_note' },
  { id: 'walking', label: 'Paths and peaks', ui: 'ov_walking', note: 'Footpaths, tracks, steps and summits', noteUi: 'ov_walking_note' },
  { id: 'water', label: 'Water', ui: 'ov_water', note: 'Rivers, lakes and seas, with their names', noteUi: 'ov_water_note' },
  { id: 'nature', label: 'Parks and protected areas', ui: 'ov_nature', note: 'National parks, reserves, woods', noteUi: 'ov_nature_note' },
  { id: 'borders', label: 'Borders', ui: 'ov_borders', note: 'Countries, regions, districts', noteUi: 'ov_borders_note' },
  { id: 'relief', label: 'Relief far out', ui: 'ov_relief', note: 'Mountains as shading, further out than zoom 7. The map’s server is asked for a few more pictures.', noteUi: 'ov_relief_note', asks: true },
];
/** Every string the Layers sheet shows: id → English (words/en.json `ui` holds the same; other languages where translated). */
export const LAYER_STRINGS = {
  layers_title: 'Map layers', layers_base: 'Base map', layers_shown: 'Shown on the map', layers_far: 'Far out',
  layers_globe: 'Globe when zoomed far out', layers_globe_note: 'The world as a sphere; flat again as you zoom in',
  layers_in_base: 'Part of this base map', layers_no_tiles: 'Needs the map to load',
  ...Object.fromEntries([...BASE_MAPS, ...OVERLAYS].flatMap((x) => [[x.ui, x.label], ...(x.noteUi ? [[x.noteUi, x.note]] : [])])),
};

/**
 * With nothing chosen (Jim, 2026-11-23: "default when zoomed out: relief shown, borders shown, and
 * globe mode"): the Dark map, with Borders and Relief far out on, as a globe when zoomed far out.
 */
export const DEFAULT_LAYERS = { base: 'dark', overlays: ['borders', 'relief'], globe: true };
/** The defaults' number: a device whose preferences were kept under an older one is given the new defaults once (layerDefaultsOnce). */
export const LAYER_DEFAULTS_V = 2;

/** The person's choice, read from the preferences kept on this device (prefs.mapStyle, .mapOverlays, .mapGlobe); anything unknown falls away. */
export function readLayers(prefs = {}) {
  const base = BASE_MAPS.some((b) => b.id === prefs.mapStyle) ? prefs.mapStyle : DEFAULT_LAYERS.base;
  const on = new Set(Array.isArray(prefs.mapOverlays) ? prefs.mapOverlays : DEFAULT_LAYERS.overlays);
  return { base, overlays: OVERLAYS.filter((o) => on.has(o.id)).map((o) => o.id), globe: typeof prefs.mapGlobe === 'boolean' ? prefs.mapGlobe : DEFAULT_LAYERS.globe };
}

/**
 * Preferences kept before these defaults hold "no overlay, flat" whether or not anyone chose that
 * (the whole set is written at once). Once per device they are brought to the defaults: what is on
 * stays on, the defaults are added. → the changes to make, or null when this device has had them.
 * After that every switch is the person's.
 */
export function layerDefaultsOnce(prefs = {}) {
  if (prefs.mapLayersV >= LAYER_DEFAULTS_V) return null;
  let overlays = Array.isArray(prefs.mapOverlays) ? prefs.mapOverlays : [];
  for (const id of DEFAULT_LAYERS.overlays) overlays = withOverlay(overlays, id, true);
  return { mapOverlays: overlays, mapGlobe: DEFAULT_LAYERS.globe, mapLayersV: LAYER_DEFAULTS_V };
}

/** The overlays list with one switched on or off (kept in OVERLAYS' order, never doubled). */
export function withOverlay(list, id, on) {
  const s = new Set(Array.isArray(list) ? list : []);
  if (on) s.add(id); else s.delete(id);
  return OVERLAYS.filter((o) => s.has(o.id)).map((o) => o.id);
}

// ── reading a style ────────────────────────────────────────────────────────

/** A CSS colour → [r, g, b, a] (0‥255, 0‥1), or null for what is not a plain colour (an expression, a name we do not know). */
export function parseColor(c) {
  if (typeof c !== 'string') return null;
  const s = c.trim().toLowerCase();
  let m = /^#([0-9a-f]{3,8})$/.exec(s);
  if (m) {
    const h = m[1];
    if (h.length === 3 || h.length === 4) return [...[0, 1, 2].map((i) => parseInt(h[i] + h[i], 16)), h.length === 4 ? parseInt(h[3] + h[3], 16) / 255 : 1];
    if (h.length === 6 || h.length === 8) return [...[0, 2, 4].map((i) => parseInt(h.slice(i, i + 2), 16)), h.length === 8 ? parseInt(h.slice(6), 16) / 255 : 1];
    return null;
  }
  m = /^(rgb|hsl)a?\(([^)]*)\)$/.exec(s);
  if (!m) return s === 'black' ? [0, 0, 0, 1] : s === 'white' ? [255, 255, 255, 1] : null;
  const parts = m[2].split(/[\s,/]+/).filter(Boolean).map((p) => (p.endsWith('%') ? parseFloat(p) / 100 : parseFloat(p)));
  if (parts.length < 3 || parts.slice(0, 3).some((n) => !isFinite(n))) return null;
  const a = parts.length > 3 && isFinite(parts[3]) ? parts[3] : 1;
  if (m[1] === 'rgb') return [parts[0], parts[1], parts[2], a];
  const [h, sat, l] = [((parts[0] % 360) + 360) % 360, parts[1], parts[2]];
  const k = (n) => (n + h / 30) % 12, f = (n) => l - sat * Math.min(l, 1 - l) * Math.max(-1, Math.min(k(n) - 3, 9 - k(n), 1));
  return [Math.round(f(0) * 255), Math.round(f(8) * 255), Math.round(f(4) * 255), a];
}
/** Relative luminance (WCAG), 0 black ‥ 1 white. */
export function luminance(rgb) {
  const [r, g, b] = rgb.slice(0, 3).map((v) => { const x = v / 255; return x <= 0.03928 ? x / 12.92 : ((x + 0.055) / 1.055) ** 2.4; });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}
/** Contrast ratio of two colours (1 = the same, 21 = black on white). */
export function contrast(a, b) {
  const [hi, lo] = [luminance(a), luminance(b)].sort((x, y) => y - x);
  return (hi + 0.05) / (lo + 0.05);
}

/**
 * Could a feature with these properties pass this filter? true / false / null (cannot tell: the
 * filter looks at something the probe does not say). Both filter dialects (expressions and the old
 * ["==", "class", "x"] form). Only used to learn what a style's label layers are FOR.
 */
export function passes(filter, probe) {
  if (filter === undefined || filter === null || filter === true) return true;
  if (filter === false) return false;
  if (!Array.isArray(filter)) return null;
  const [op, ...args] = filter;
  const val = (x) => {
    if (typeof x === 'string' || typeof x === 'number' || typeof x === 'boolean') return { v: x };
    if (Array.isArray(x) && x[0] === 'get' && typeof x[1] === 'string' && x.length === 2) return x[1] in probe ? { v: probe[x[1]] } : null;
    if (Array.isArray(x) && x[0] === 'geometry-type') return '$type' in probe ? { v: probe.$type } : null;
    if (Array.isArray(x) && x[0] === 'literal') return { v: x[1] };
    return null;
  };
  const key = (x) => (typeof x === 'string' ? (x in probe ? { v: probe[x] } : null) : val(x)); // old form: a bare string is a property name
  const not = (r) => (r === null ? null : !r);
  const same = (g, w) => (g.v === w ? true : g.v === 'Point' && w === 'MultiPoint' ? true : g.v === 'LineString' && w === 'MultiLineString' ? true : g.v === 'Polygon' && w === 'MultiPolygon');
  switch (op) {
    case 'all': { const rs = args.map((a) => passes(a, probe)); return rs.includes(false) ? false : rs.includes(null) ? null : true; }
    case 'any': { const rs = args.map((a) => passes(a, probe)); return rs.includes(true) ? true : rs.includes(null) ? null : false; }
    case 'none': { const rs = args.map((a) => passes(a, probe)); return rs.includes(true) ? false : rs.includes(null) ? null : true; }
    case '!': return not(passes(args[0], probe));
    case '==': case '!=': {
      const a = Array.isArray(args[0]) ? val(args[0]) : key(args[0]), b = val(args[1]);
      if (!a || !b) return null;
      return op === '==' ? same(a, b.v) : !same(a, b.v);
    }
    case 'in': case '!in': {
      const a = Array.isArray(args[0]) ? val(args[0]) : key(args[0]);
      if (!a) return null;
      const list = args.length === 2 && Array.isArray(args[1]) ? (args[1][0] === 'literal' ? args[1][1] : args[1]) : args.slice(1);
      const hit = list.some((w) => same(a, w));
      return op === 'in' ? hit : !hit;
    }
    case 'match': {
      const a = val(args[0]);
      if (!a) return null;
      for (let i = 1; i + 1 < args.length; i += 2) {
        const labels = Array.isArray(args[i]) ? args[i] : [args[i]];
        if (labels.some((w) => same(a, w))) return typeof args[i + 1] === 'boolean' ? args[i + 1] : null;
      }
      const other = args[args.length - 1];
      return typeof other === 'boolean' ? other : null;
    }
    default: return null;
  }
}

const PLACE_KIND = { country: 'country', state: 'region', province: 'region', city: 'city', town: 'town' };
const PLACE_CLASSES = ['continent', 'country', 'state', 'province', 'city', 'town', 'village', 'suburb', 'quarter', 'neighbourhood', 'hamlet', 'island', 'isolated_dwelling'];
/** What a style's `place` label layer names: 'country' | 'region' | 'city' | 'town', or null for a layer of several kinds (or of villages and smaller). */
export function placeKind(layer) {
  const kinds = new Set(PLACE_CLASSES.filter((c) => passes(layer.filter, { class: c, $type: 'Point' }) !== false).map((c) => PLACE_KIND[c] || 'other'));
  return kinds.size === 1 && !kinds.has('other') ? [...kinds][0] : null;
}

/** Does a value change with zoom (so it cannot be wrapped in another zoom rule)? An old-style function, or an expression that reads the zoom. */
function zoomDependent(v) {
  if (v && typeof v === 'object' && !Array.isArray(v)) return true;
  return Array.isArray(v) && JSON.stringify(v).includes('["zoom"]');
}

/** The style's OWN layers: without what eumaps added to it (its dots, geography, overlays — every ID of ours starts `eumaps-`). */
export const ownLayers = (style) => (style?.layers || []).filter((l) => !String(l.id).startsWith('eumaps-'));

/**
 * What the map needs to know of a style: which source holds the vector tiles, whether the map is a
 * dark one, its fonts, where lines go (under the first name), and whether it already has relief.
 * `hint` = the base map chosen, for a ground whose colour cannot be read.
 */
export function styleInfo(style, hint = '') {
  const layers = ownLayers(style);
  const count = new Map();
  for (const l of layers) if (l['source-layer'] && style.sources?.[l.source]?.type === 'vector') count.set(l.source, (count.get(l.source) || 0) + 1);
  const source = [...count.entries()].sort((a, b) => b[1] - a[1])[0]?.[0] || null;
  const bgLayer = layers.find((l) => l.type === 'background');
  const bg = parseColor(bgLayer?.paint?.['background-color']);
  const dark = bg ? luminance(bg) < 0.2 : hint === 'dark';
  const waterLayer = layers.find((l) => l.type === 'fill' && l.source === source && l['source-layer'] === 'water');
  const water = parseColor(waterLayer?.paint?.['fill-color']);
  const fontLayer = layers.find((l) => l.type === 'symbol' && l.source === source && Array.isArray(l.layout?.['text-font']) && l.layout['text-font'].every((f) => typeof f === 'string'));
  const firstSymbol = layers.find((l) => l.type === 'symbol' && l.source === source)?.id || null;
  const afterGround = layers[bgLayer ? layers.indexOf(bgLayer) + 1 : 0]?.id || null;
  let host = '';
  try { const src = style.sources?.[source]; host = new URL(src?.url || src?.tiles?.[0] || '').host; } catch { /* a source with no address of its own */ }
  const hasRelief = layers.some((l) => (l.type === 'raster' || l.type === 'hillshade') && l.layout?.visibility !== 'none');
  const imagery = isImagery(hint); // photographs are the ground: nothing of ours may be painted over the land or the sea
  return {
    source, dark, bg, water, host, hasRelief, firstSymbol, afterGround, imagery,
    glyphs: !!style?.glyphs, font: fontLayer ? fontLayer.layout['text-font'] : ['Noto Sans Regular'],
    lowWater: !!(bg && water && contrast(bg, water) < 1.3), // water that can hardly be told from land (the dark map)
  };
}

// ── inks ───────────────────────────────────────────────────────────────────
/** Colours on a dark map and on a light one. Names: warm (the family's creams and browns); water: blue; each overlay its own hue. */
export const INK = {
  dark: {
    halo: 'rgba(20,17,14,0.92)', country: '#EFE6DA', region: '#A99C8D', city: '#F3E9DC', town: '#C4B7A7', waterName: '#86AFD4', waterHalo: 'rgba(8,14,22,0.9)', peak: '#D9B48C',
    border: '#9C8B78', borderRegion: '#6F6357', sea: '#16222E', river: '#2F5573',
    transit: '#E0567A', cycling: '#3FBFAD', walking: '#D9A066', water: '#4A90D0', nature: '#6FBF73', borders: '#B79AE0', ground: '#14110E',
  },
  light: {
    halo: 'rgba(255,255,255,0.92)', country: '#2E2620', region: '#75685B', city: '#231C16', town: '#4F443A', waterName: '#2B648F', waterHalo: 'rgba(255,255,255,0.85)', peak: '#6B4A2B',
    border: '#7A6857', borderRegion: '#A39484', sea: '#A9CBE6', river: '#7FB0D6',
    transit: '#B4234E', cycling: '#0E7C6B', walking: '#8A5A1E', water: '#2B6CB0', nature: '#2E7D32', borders: '#6B46A8', ground: '#FFFFFF',
  },
};

/**
 * THE WIDE-ZOOM LABEL RULE (docs/ZOOM.md › Geography): below WIDE_ZOOM a name's colour, halo and — where
 * the style draws it at a small fixed size — its size. Sizes are [zoom, px] stops.
 */
export const WIDE_LABELS = {
  country: { size: [[1, 11], [3, 13], [5, 16], [8, 19]], haloWidth: 1.6 },
  region: { size: [[4, 10], [7, 12], [9, 13]], haloWidth: 1.4 },
  city: { size: [[3, 11], [6, 13], [9, 15]], haloWidth: 1.5 },
  town: { size: [[6, 10], [9, 12]], haloWidth: 1.4 },
  water: { size: [[1, 11], [5, 13], [9, 14]], haloWidth: 1.4 },
};
/** A fixed size under this many px is raised to the rule's; a style's own larger or graded sizes are left alone. */
export const SMALL_TEXT = 13;
const PAINT_DEFAULT = { 'text-color': '#000000', 'text-halo-color': 'rgba(0,0,0,0)', 'text-halo-width': 0, 'text-halo-blur': 0 };

const zoomStops = (stops) => ['interpolate', ['linear'], ['zoom'], ...stops.flat()];

/**
 * `ours` below WIDE_ZOOM, the style's own value from there in. undefined = leave the style's value
 * (it already changes with zoom over a range that reaches past WIDE_ZOOM, and two zoom rules cannot be nested).
 */
function wideValue(layer, orig, ours, fallback) {
  const max = layer.maxzoom ?? 24;
  const stops = Array.isArray(ours) && Array.isArray(ours[0]) ? ours.filter(([z]) => z < Math.min(max, WIDE_ZOOM)) : null;
  if (max <= WIDE_ZOOM) return stops ? (stops.length > 1 ? zoomStops(stops) : (stops[0] || ours[0])[1]) : ours;
  if (zoomDependent(orig)) return undefined;
  const o = orig === undefined ? fallback : orig;
  if (stops) { const last = ours[ours.length - 1][1]; return ['interpolate', ['linear'], ['zoom'], ...stops.flat(), WIDE_ZOOM - 0.01, last, WIDE_ZOOM, o]; }
  return ['step', ['zoom'], ours, WIDE_ZOOM, o];
}

/** The name of a map feature in the reader's language where the tile has it, else in Latin letters, else as written there. */
export function nameExpr(lang = 'en') {
  const l = String(lang || 'en').toLowerCase().split('-')[0];
  return ['coalesce', ['get', `name:${l}`], ['get', `name_${l}`], ['get', 'name:latin'], ['get', 'name']];
}

const lineGeom = ['match', ['geometry-type'], ['LineString', 'MultiLineString'], true, false];
const pointGeom = ['match', ['geometry-type'], ['Point', 'MultiPoint'], true, false];
const PEAK = ['match', ['coalesce', ['get', 'class'], 'peak'], ['peak', 'volcano'], true, false];
function peakText(lang, imperial) {
  const ele = imperial ? ['get', 'ele_ft'] : ['get', 'ele'];
  return ['case', ['has', imperial ? 'ele_ft' : 'ele'], ['concat', nameExpr(lang), '\n', ['to-string', ele], imperial ? ' ft' : ' m'], nameExpr(lang)];
}

/**
 * GEOGRAPHY below WIDE_ZOOM: { set: [{ id, kind: 'paint' | 'layout', prop, value }], add: [{ layer, before }] }.
 * `set` restyles the style's own name layers (only below WIDE_ZOOM: from there in each keeps its own value);
 * `add` are eumaps' own layers (`eumaps-geo-…`, all with maxzoom WIDE_ZOOM) from the same tiles.
 * before: a layer ID to lie under, or null = on top of the base map (under eumaps' own dots).
 */
export function geographyPlan(style, { lang = 'en', imperial = false, hint = '' } = {}) {
  const info = styleInfo(style, hint);
  const plan = { set: [], add: [], info };
  if (!info.source) return plan;
  const ink = info.dark ? INK.dark : INK.light;
  const src = info.source;
  const restyle = (l, kind, color, halo) => {
    const rule = WIDE_LABELS[kind];
    const paint = l.paint || {};
    const put = (prop, ours) => { const v = wideValue(l, paint[prop], ours, PAINT_DEFAULT[prop]); if (v !== undefined) plan.set.push({ id: l.id, kind: 'paint', prop, value: v }); };
    put('text-color', color); put('text-halo-color', halo); put('text-halo-width', rule.haloWidth); put('text-halo-blur', 0.4);
    const size = l.layout?.['text-size'];
    if (typeof size === 'number' && size < SMALL_TEXT) {
      const v = wideValue(l, size, rule.size.map(([z, px]) => [z, Math.max(px, size)]), size);
      if (v !== undefined) plan.set.push({ id: l.id, kind: 'layout', prop: 'text-size', value: v });
    }
  };
  let pointWater = false, peaks = false;
  for (const l of ownLayers(style)) {
    if (l.type !== 'symbol' || l.source !== src || l.layout?.visibility === 'none') continue;
    const wide = (l.minzoom ?? 0) < WIDE_ZOOM;
    if (l['source-layer'] === 'mountain_peak' && wide) peaks = true;
    if (!wide) continue;
    if (l['source-layer'] === 'place') { const k = placeKind(l); if (k) restyle(l, k, ink[k], ink.halo); }
    else if (l['source-layer'] === 'water_name') {
      restyle(l, 'water', ink.waterName, ink.waterHalo);
      if (l.layout?.['symbol-placement'] !== 'line' && passes(l.filter, { $type: 'Point', class: 'sea' }) !== false) pointWater = true;
    }
  }
  const under = info.firstSymbol; // lines and fills lie under the map's names
  // Seas and lakes, and the great rivers, where the style's water can hardly be told from its land (the dark map).
  if (info.lowWater && !info.imagery) {
    plan.add.push({ before: under, layer: { id: 'eumaps-geo-sea', type: 'fill', source: src, 'source-layer': 'water', maxzoom: WIDE_ZOOM, filter: ['!=', ['get', 'brunnel'], 'tunnel'], paint: { 'fill-color': ink.sea, 'fill-opacity': ['interpolate', ['linear'], ['zoom'], WIDE_ZOOM - 2, 1, WIDE_ZOOM, 0] } } });
    plan.add.push({ before: under, layer: { id: 'eumaps-geo-rivers', type: 'line', source: src, 'source-layer': 'waterway', maxzoom: WIDE_ZOOM, filter: ['all', lineGeom, ['==', ['get', 'class'], 'river'], ['!=', ['get', 'brunnel'], 'tunnel']], layout: { 'line-cap': 'round', 'line-join': 'round' }, paint: { 'line-color': ink.river, 'line-width': ['interpolate', ['linear'], ['zoom'], 3, 0.6, 9, 1.6], 'line-opacity': ['interpolate', ['linear'], ['zoom'], WIDE_ZOOM - 1, 0.9, WIDE_ZOOM, 0] } } });
  }
  // Borders, clearly: countries a line, regions (states, provinces) a quieter dashed one from zoom 4.
  const land = ['all', ['!=', ['get', 'maritime'], 1], ['!', ['has', 'claimed_by']]];
  plan.add.push({ before: under, layer: { id: 'eumaps-geo-border-region', type: 'line', source: src, 'source-layer': 'boundary', minzoom: 4, maxzoom: WIDE_ZOOM, filter: ['all', ['==', ['get', 'admin_level'], 4], ...land.slice(1)], layout: { 'line-join': 'round' }, paint: { 'line-color': ink.borderRegion, 'line-width': ['interpolate', ['linear'], ['zoom'], 4, 0.5, 9, 1], 'line-dasharray': [3, 2], 'line-opacity': 0.9 } } });
  plan.add.push({ before: under, layer: { id: 'eumaps-geo-border-country', type: 'line', source: src, 'source-layer': 'boundary', maxzoom: WIDE_ZOOM, filter: ['all', ['==', ['get', 'admin_level'], 2], ['!=', ['get', 'disputed'], 1], ...land.slice(1)], layout: { 'line-cap': 'round', 'line-join': 'round' }, paint: { 'line-color': ink.border, 'line-width': ['interpolate', ['linear'], ['zoom'], 1, 0.6, 5, 1.2, 9, 1.8] } } });
  plan.add.push({ before: under, layer: { id: 'eumaps-geo-border-disputed', type: 'line', source: src, 'source-layer': 'boundary', maxzoom: WIDE_ZOOM, filter: ['all', ['==', ['get', 'admin_level'], 2], ['==', ['get', 'disputed'], 1], ['!=', ['get', 'maritime'], 1]], paint: { 'line-color': ink.border, 'line-width': ['interpolate', ['linear'], ['zoom'], 1, 0.6, 9, 1.4], 'line-dasharray': [2, 2] } } });
  if (info.glyphs) {
    const text = (extra) => ({ 'text-font': info.font, 'text-max-width': 8, 'text-padding': 4, ...extra });
    // The names of seas, lakes and bays, where the style names only water drawn as a line.
    if (!pointWater) plan.add.push({ before: null, layer: { id: 'eumaps-geo-water-names', type: 'symbol', source: src, 'source-layer': 'water_name', maxzoom: WIDE_ZOOM, filter: pointGeom,
      layout: text({ 'text-field': nameExpr(lang), 'text-size': ['match', ['get', 'class'], 'ocean', 14, 'sea', 13, 11], 'text-letter-spacing': 0.12, 'text-max-width': 6 }),
      paint: { 'text-color': ink.waterName, 'text-halo-color': ink.waterHalo, 'text-halo-width': 1.4, 'text-halo-blur': 0.4 } } });
    // The highest summits of what is on screen, with their height — from zoom 7, where the tiles begin to carry them.
    if (!peaks) plan.add.push({ before: null, layer: { id: 'eumaps-geo-peaks', type: 'symbol', source: src, 'source-layer': 'mountain_peak', minzoom: 7, maxzoom: WIDE_ZOOM, filter: ['all', PEAK, ['<=', ['to-number', ['get', 'rank'], 1], 1]],
      layout: text({ 'text-field': peakText(lang, imperial), 'text-size': 11, 'text-line-height': 1.1 }),
      paint: { 'text-color': ink.peak, 'text-halo-color': ink.halo, 'text-halo-width': 1.4, 'text-halo-blur': 0.4 } } });
  }
  return plan;
}

// ── overlays ───────────────────────────────────────────────────────────────
/** The relief pictures of the map's own server (the address its "Standard" style documents); '' for any other server. */
export function reliefTiles(host) {
  return host === 'tiles.openfreemap.org' ? `https://${host}/natural_earth/ne2sr/{z}/{x}/{y}.png` : '';
}
export const RELIEF_SRC = 'eumaps-relief';
/** Relief is drawn up to this zoom (its pictures end at zoom 6). */
export const RELIEF_MAX_ZOOM = 7;

/** Can this overlay be drawn on this style? 'yes' | 'base' (the base map already has it) | 'no' (no vector tiles: the plain ground). */
export function overlayState(id, info) {
  if (id === 'relief') return info.hasRelief || info.imagery ? 'base' : info.source && reliefTiles(info.host) ? 'yes' : 'no';
  return info.source ? 'yes' : 'no';
}

/**
 * One overlay's layers on this style: { sources: { id: source }, add: [{ layer, before }] }. Every layer ID
 * starts `eumaps-ov-<id>-`; all but relief draw from the style's own vector source (no new request).
 */
export function overlayPlan(id, style, { lang = 'en', imperial = false, hint = '' } = {}) {
  const info = styleInfo(style, hint);
  const out = { sources: {}, add: [] };
  if (overlayState(id, info) !== 'yes') return out;
  const ink = info.dark ? INK.dark : INK.light;
  const src = info.source, under = info.firstSymbol;
  const z = (...stops) => ['interpolate', ['linear'], ['zoom'], ...stops];
  const line = (name, sourceLayer, filter, paint, extra = {}) => out.add.push({ before: under, layer: { id: `eumaps-ov-${id}-${name}`, type: 'line', source: src, 'source-layer': sourceLayer, filter, layout: { 'line-cap': 'round', 'line-join': 'round' }, paint, ...extra } });
  const fill = (name, sourceLayer, filter, paint, extra = {}) => out.add.push({ before: under, layer: { id: `eumaps-ov-${id}-${name}`, type: 'fill', source: src, 'source-layer': sourceLayer, ...(filter ? { filter } : {}), paint, ...extra } });
  const names = (name, sourceLayer, filter, color, layout = {}, extra = {}) => { if (info.glyphs) out.add.push({ before: null, layer: { id: `eumaps-ov-${id}-${name}`, type: 'symbol', source: src, 'source-layer': sourceLayer, filter, layout: { 'text-field': nameExpr(lang), 'text-font': info.font, 'text-size': 11, 'text-max-width': 8, 'text-padding': 3, ...layout }, paint: { 'text-color': color, 'text-halo-color': ink.halo, 'text-halo-width': 1.4, 'text-halo-blur': 0.4 }, ...extra } }); };
  const cls = (...c) => ['match', ['get', 'class'], c, true, false];
  if (id === 'transit') {
    line('rail', 'transportation', ['all', lineGeom, ['==', ['get', 'class'], 'rail'], ['!', ['has', 'service']]], { 'line-color': ink.transit, 'line-width': z(6, 0.8, 12, 1.6, 16, 3), 'line-opacity': 0.9 }, { minzoom: 6 });
    line('lines', 'transportation', ['all', lineGeom, ['==', ['get', 'class'], 'transit']], { 'line-color': ink.transit, 'line-width': z(10, 1, 16, 3.5), 'line-opacity': 0.9 }, { minzoom: 10 });
    const stop = ['all', pointGeom, cls('railway', 'bus', 'ferry_terminal', 'aerialway')];
    out.add.push({ before: null, layer: { id: `eumaps-ov-${id}-stops`, type: 'circle', source: src, 'source-layer': 'poi', minzoom: 13, filter: stop, paint: { 'circle-radius': z(13, 2.5, 17, 5), 'circle-color': ink.ground, 'circle-stroke-color': ink.transit, 'circle-stroke-width': z(13, 1.2, 17, 2) } } });
    names('stop-names', 'poi', stop, ink.transit, { 'text-variable-anchor': ['top', 'left', 'right', 'bottom'], 'text-radial-offset': 0.7, 'text-justify': 'auto' }, { minzoom: 15 });
  } else if (id === 'cycling') {
    line('paths', 'transportation', ['all', lineGeom, ['any', ['==', ['get', 'subclass'], 'cycleway'], ['==', ['get', 'bicycle'], 'designated']]], { 'line-color': ink.cycling, 'line-width': z(11, 1, 16, 3), 'line-opacity': 0.9 }, { minzoom: 11 });
  } else if (id === 'walking') {
    line('paths', 'transportation', ['all', lineGeom, cls('path', 'track', 'pedestrian'), ['!=', ['get', 'subclass'], 'cycleway']], { 'line-color': ink.walking, 'line-width': z(12, 0.8, 16, 2.2), 'line-dasharray': [2, 1.5], 'line-opacity': 0.9 }, { minzoom: 12, layout: { 'line-join': 'round' } });
    // Summits from where geography's own (the highest, to zoom 10) leave off: every peak the tiles carry.
    names('peaks', 'mountain_peak', PEAK, ink.peak, { 'text-field': peakText(lang, imperial), 'text-line-height': 1.1 }, { minzoom: WIDE_ZOOM });
  } else if (id === 'water') {
    const k = ['match', ['get', 'class'], 'river', 1, 'canal', 0.8, 0.5]; // streams and ditches thinner than rivers
    fill('areas', 'water', ['!=', ['get', 'brunnel'], 'tunnel'], { 'fill-color': ink.water, 'fill-opacity': info.dark ? 0.45 : 0.3 });
    line('rivers', 'waterway', ['all', lineGeom, ['!=', ['get', 'brunnel'], 'tunnel']], { 'line-color': ink.water, 'line-width': z(3, ['*', k, 0.8], 10, ['*', k, 1.6], 16, ['*', k, 4]), 'line-opacity': 0.85 });
    names('names', 'water_name', pointGeom, ink.waterName, { 'text-letter-spacing': 0.1, 'text-size': ['match', ['get', 'class'], 'ocean', 14, 'sea', 13, 11] }, { minzoom: WIDE_ZOOM, paint: { 'text-color': ink.waterName, 'text-halo-color': ink.waterHalo, 'text-halo-width': 1.4 } });
    names('river-names', 'waterway', lineGeom, ink.waterName, { 'symbol-placement': 'line', 'symbol-spacing': 350, 'text-letter-spacing': 0.1 }, { minzoom: 9, paint: { 'text-color': ink.waterName, 'text-halo-color': ink.waterHalo, 'text-halo-width': 1.4 } });
  } else if (id === 'nature') {
    fill('woods', 'landcover', ['==', ['get', 'class'], 'wood'], { 'fill-color': ink.nature, 'fill-opacity': 0.12 });
    fill('parks', 'park', ['match', ['geometry-type'], ['Polygon', 'MultiPolygon'], true, false], { 'fill-color': ink.nature, 'fill-opacity': 0.2 });
    line('edges', 'park', ['match', ['geometry-type'], ['Polygon', 'MultiPolygon'], true, false], { 'line-color': ink.nature, 'line-width': z(4, 0.6, 12, 1.4), 'line-opacity': 0.8 });
    names('names', 'park', pointGeom, ink.nature, { 'text-max-width': 7 });
  } else if (id === 'borders') {
    const land = [['!=', ['get', 'maritime'], 1], ['!', ['has', 'claimed_by']]];
    const level = ['to-number', ['get', 'admin_level'], 0];
    line('districts', 'boundary', ['all', ['>=', level, 5], ['<=', level, 8], ...land], { 'line-color': ink.borders, 'line-width': 0.8, 'line-dasharray': [1, 2], 'line-opacity': 0.8 }, { minzoom: 9, layout: { 'line-join': 'round' } });
    line('regions', 'boundary', ['all', ['>=', level, 3], ['<=', level, 4], ...land], { 'line-color': ink.borders, 'line-width': z(3, 0.6, 10, 1.4), 'line-dasharray': [3, 2], 'line-opacity': 0.9 }, { minzoom: 3, layout: { 'line-join': 'round' } });
    line('countries', 'boundary', ['all', ['==', ['get', 'admin_level'], 2], ...land], { 'line-color': ink.borders, 'line-width': z(1, 0.8, 6, 1.8, 12, 3) });
  } else if (id === 'relief') {
    out.sources[RELIEF_SRC] = { type: 'raster', tiles: [reliefTiles(info.host)], tileSize: 256, maxzoom: 6, attribution: 'Relief: <a href="https://www.naturalearthdata.com/">Natural Earth</a>' };
    // Just over the ground, under water and everything else; quiet, and darkened on a dark map.
    out.add.push({ before: info.afterGround, layer: { id: `eumaps-ov-${id}-shade`, type: 'raster', source: RELIEF_SRC, maxzoom: RELIEF_MAX_ZOOM,
      paint: { 'raster-opacity': z(0, info.dark ? 0.55 : 0.6, RELIEF_MAX_ZOOM - 1, info.dark ? 0.4 : 0.45, RELIEF_MAX_ZOOM, 0), ...(info.dark ? { 'raster-brightness-max': 0.42, 'raster-saturation': -0.45, 'raster-contrast': 0.25 } : { 'raster-saturation': -0.2 }) } } });
  }
  return out;
}

// ── satellite ──────────────────────────────────────────────────────────────
/**
 * THE SATELLITE BASE MAP (Jim, 2026-11-23; docs/ZOOM.md › Satellite). Open photographs from space, two sources:
 *   far out (below `switchZoom`): NASA's Blue Marble through GIBS — the whole Earth, about 500 m a pixel;
 *   from there in: EOX's Sentinel-2 cloudless, the 2016 edition (CC BY 4.0; the later editions are
 *   non-commercial) — 10 m a pixel, pictures to zoom 14: a town is sharp, a street is a blur.
 * Read from their documentation on 2026-11-23, never tried against the servers from the dev machine:
 *   EOX   cloudless.eox.at/license-non-commercial ("For the year 2016, EOxCloudless is licensed under the Creative
 *         Commons Attribution 4.0 International License"; the attribution below, word for word; "Feel free to use
 *         the provided service endpoints (WMTS or WMS) directly in your application" — the free endpoint is for
 *         non-commercial use, rate limited, its bandwidth shared). The tile address is the WMTS REST form the
 *         OpenStreetMap wiki gives for the 2024 layer, with the 2016 layer's name.
 *   GIBS  nasa-gibs.github.io/gibs-api-docs/access-basics (the REST form …/wmts/epsg3857/best/{layer}/default/{time}/{set}/{z}/{y}/{x};
 *         the time is always in a REST address, and "the special `default` value … results in the same response as
 *         though the date were omitted" — so `default/default/`). Zoom 0 is "not currently supported" in Web Mercator
 *         (earthdata.nasa.gov, Web Mercator announcement): 256 px tiles on this map are never asked below zoom 1.
 *         The acknowledgement is NASA's own sentence (earthdata.nasa.gov/gibs), asked of every client that uses GIBS.
 *         The layer and tile-set NAMES could not be read from a documentation page (the catalogue did not load):
 *         TO CHECK on the first run — if the far-out pictures stay empty, these two words are the place to look.
 * Everything about the two servers is here and nowhere else.
 */
export const SATELLITE = {
  switchZoom: 6, // Blue Marble below, Sentinel-2 from here in
  far: {
    id: 'eumaps-sat-far', host: 'gibs.earthdata.nasa.gov', maxzoom: 8,
    tiles: 'https://gibs.earthdata.nasa.gov/wmts/epsg3857/best/BlueMarble_ShadedRelief_Bathymetry/default/default/GoogleMapsCompatible_Level8/{z}/{y}/{x}.jpeg',
    attribution: 'Far out: we acknowledge the use of imagery provided by services from <a href="https://www.earthdata.nasa.gov/gibs">NASA’s Global Imagery Browse Services (GIBS)</a>, part of NASA’s Earth Science Data and Information System (ESDIS)',
  },
  near: {
    id: 'eumaps-sat-near', host: 'tiles.maps.eox.at', maxzoom: 14,
    tiles: 'https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless-2016_3857/default/g/{z}/{y}/{x}.jpg',
    attribution: '<a href="https://cloudless.eox.at">EOxCloudless https://cloudless.eox.at</a> by EOX IT Services GmbH (Contains modified Copernicus Sentinel data 2016 &amp; 2017)',
  },
  /** Always on show while the pictures are (the whole credit, with its links, opens from the © beside it). */
  short: 'Imagery: EOxCloudless (Sentinel-2, 2016–17) · NASA GIBS',
};

// What of a style stays over the photographs: its names, its roads and railways, its borders. Everything
// that paints ground — land use, woods, water, buildings, the lines of rivers — is switched off, read by
// what each layer draws (type, source-layer), never by its ID.
const OVER_IMAGERY_LINES = new Set(['transportation', 'boundary']);
/**
 * The Satellite base map on a style: { sources, add: [{ layer, before }], hide: [layer id], ground: id | null }.
 * `hide` = the style's own layers to switch off; `ground` = its background layer (kept: the colour between
 * pictures still loading). The pictures lie just over the ground, under everything that stays.
 */
export function satellitePlan(style, { hint = '' } = {}) {
  const out = { sources: {}, add: [], hide: [], ground: null };
  if (!isImagery(hint)) return out;
  const info = styleInfo(style, hint);
  const own = ownLayers(style);
  out.ground = own.find((l) => l.type === 'background')?.id || null;
  for (const l of own) {
    if (l.type === 'background' || l.type === 'symbol') continue;
    if (l.type === 'line' && OVER_IMAGERY_LINES.has(l['source-layer'])) continue;
    out.hide.push(l.id);
  }
  const S = SATELLITE;
  out.sources[S.far.id] = { type: 'raster', tiles: [S.far.tiles], tileSize: 256, maxzoom: S.far.maxzoom, attribution: S.far.attribution };
  out.sources[S.near.id] = { type: 'raster', tiles: [S.near.tiles], tileSize: 256, maxzoom: S.near.maxzoom, attribution: S.near.attribution };
  // One or the other, never both: a view asks one server only.
  out.add.push({ before: info.afterGround, layer: { id: S.far.id, type: 'raster', source: S.far.id, maxzoom: S.switchZoom } });
  out.add.push({ before: info.afterGround, layer: { id: S.near.id, type: 'raster', source: S.near.id, minzoom: S.switchZoom } });
  return out;
}

/** Is this one of the overlays' own layers (or of geography's)? For taking them off again. */
export const isOverlayLayer = (id) => typeof id === 'string' && id.startsWith('eumaps-ov-');
export const overlayOfLayer = (id) => (isOverlayLayer(id) ? OVERLAYS.find((o) => id.startsWith(`eumaps-ov-${o.id}-`))?.id || null : null);
