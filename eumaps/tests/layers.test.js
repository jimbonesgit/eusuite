// Map layers (web/src/layers.js; docs/ZOOM.md › Geography, › Layers): the store and its defaults, what each
// overlay adds to a style, and the wide-zoom label rule — read from the PLAN layers.js makes for a style,
// on two fixture styles abridged from the map's own (tests/fixtures/styles/). No map, no network.

import { BASE_MAPS, OVERLAYS, LAYER_STRINGS, DEFAULT_LAYERS, LAYER_DEFAULTS_V, layerDefaultsOnce, baseStyle, isImagery, satellitePlan, SATELLITE, WIDE_ZOOM, SMALL_TEXT, WIDE_LABELS, INK, readLayers, withOverlay, parseColor, contrast, passes, placeKind, styleInfo, geographyPlan, overlayPlan, overlayState, overlayOfLayer, reliefTiles, RELIEF_SRC, nameExpr } from '../web/src/layers.js';
import { TIERS, geoFromLabel, GEO_LAYERS } from '../web/src/markers.js';
import { renderLayersSheet, MAP_STYLES } from '../web/src/ui.js';

export async function layersTests({ ok, eq, section }) {
  const dark = await (await fetch(new URL('./fixtures/styles/dark.json', import.meta.url))).json();
  const liberty = await (await fetch(new URL('./fixtures/styles/liberty.json', import.meta.url))).json();
  const blank = { version: 8, sources: {}, layers: [{ id: 'eumaps-ground', type: 'background', paint: { 'background-color': '#1C1815' } }] };

  section('layers: the store and its defaults');
  eq(readLayers({}), { base: 'dark', overlays: ['borders', 'relief'], globe: true }, 'nothing chosen (2026-11-23): Dark, with borders and relief far out, as a globe when zoomed far out');
  eq(readLayers({ mapOverlays: [], mapGlobe: false }), { base: 'dark', overlays: [], globe: false }, 'switched off by the person: off');
  eq(layerDefaultsOnce({ mapStyle: 'dark', mapOverlays: [], mapGlobe: false }), { mapOverlays: ['borders', 'relief'], mapGlobe: true, mapLayersV: LAYER_DEFAULTS_V }, 'preferences kept before the new defaults are given them once');
  eq(layerDefaultsOnce({ mapOverlays: ['water', 'transit'] }).mapOverlays, ['transit', 'water', 'borders', 'relief'], 'what was on stays on');
  eq([layerDefaultsOnce({ mapOverlays: [], mapGlobe: false, mapLayersV: LAYER_DEFAULTS_V }), layerDefaultsOnce({ mapLayersV: LAYER_DEFAULTS_V + 1 })], [null, null], 'and never again: after that every switch is the person’s');
  eq(readLayers(undefined), DEFAULT_LAYERS, 'no preferences at all: the same');
  eq(readLayers({ mapStyle: 'positron', mapOverlays: ['borders', 'transit', 'nonsense', 'transit'], mapGlobe: true }), { base: 'positron', overlays: ['transit', 'borders'], globe: true }, 'a stored choice is read back; unknown overlays fall away, order is the sheet’s');
  eq(readLayers({ mapStyle: 'gone', mapOverlays: 'water', mapGlobe: 'yes' }), DEFAULT_LAYERS, 'anything unreadable is today’s map');
  eq(withOverlay([], 'water', true), ['water'], 'an overlay switched on');
  eq(withOverlay(['water', 'transit'], 'water', false), ['transit'], 'and off');
  eq(withOverlay(['water'], 'water', true), ['water'], 'never doubled');
  eq(BASE_MAPS.map((b) => b.id), ['dark', 'liberty', 'positron', 'bright', 'satellite'], 'the base maps: the four looks eumaps had, today’s default first, then Satellite');
  eq(MAP_STYLES.map(([, l]) => l), ['Dark', 'Standard', 'Light', 'Bright', 'Satellite'], 'named plainly, and the gear’s menu says the same names');
  eq([baseStyle('satellite'), baseStyle('liberty'), isImagery('satellite'), isImagery('dark')], ['dark', 'liberty', true, false], 'Satellite is drawn with Dark’s names and lines; the others with their own style');
  ok(OVERLAYS.length >= 5 && OVERLAYS.length <= 8 && new Set(OVERLAYS.map((o) => o.id)).size === OVERLAYS.length, `a short first set of overlays (${OVERLAYS.map((o) => o.id).join(', ')})`);
  eq(OVERLAYS.filter((o) => o.asks).map((o) => o.id), ['relief'], 'only relief asks the map’s server for anything more — and its note says so');
  ok(/server/.test(OVERLAYS.find((o) => o.id === 'relief').note), 'relief’s note names the server');
  {
    const en = (await (await fetch(new URL('../web/data/words/en.json', import.meta.url))).json()).ui;
    const missing = Object.entries(LAYER_STRINGS).filter(([id, text]) => en[id] !== text).map(([id]) => id);
    eq(missing, [], 'every string of the Layers sheet is in words/en.json `ui`, word for word');
    ok([...BASE_MAPS, ...OVERLAYS].every((x) => LAYER_STRINGS[x.ui] && (!x.noteUi || LAYER_STRINGS[x.noteUi])), 'each base map and overlay has its string id');
  }

  section('layers: reading a style');
  eq(parseColor('rgb(27 ,27 ,29)'), [27, 27, 29, 1], 'rgb() with stray spaces (as the dark style writes it)');
  eq(parseColor('#f8f4f0'), [248, 244, 240, 1], 'hex');
  eq(parseColor('hsl(0,0%,100%)').slice(0, 3), [255, 255, 255], 'hsl');
  eq(parseColor('hsla(0,0%,0%,0.7)'), [0, 0, 0, 0.7], 'hsla');
  eq(parseColor(['get', 'colour']), null, 'an expression is not a colour');
  ok(contrast([0, 0, 0], [255, 255, 255]) > 20 && Math.abs(contrast([12, 12, 12], [12, 12, 12]) - 1) < 1e-9, 'contrast: 21 for black on white, 1 for the same');
  eq(passes(['all', ['==', ['get', 'class'], 'city'], ['!=', ['get', 'capital'], 2]], { class: 'city' }), null, 'a filter that also asks what the probe does not say: cannot tell (not a no)');
  eq(passes(['all', ['==', ['get', 'class'], 'city'], ['!=', ['get', 'capital'], 2]], { class: 'town' }), false, 'but a class that is not it is a no');
  eq(passes(['match', ['get', 'class'], ['city', 'country'], false, true], { class: 'city' }), false, 'match … false, true excludes');
  eq(passes(['==', 'class', 'state'], { class: 'state' }), true, 'the old filter form is read too');
  eq(passes(['in', 'class', 'city', 'town'], { class: 'town' }), true, 'old “in”');
  eq(passes(['match', ['geometry-type'], ['LineString', 'MultiLineString'], true, false], { $type: 'Point' }), false, 'geometry type');
  const kindOf = (style, id) => placeKind(style.layers.find((l) => l.id === id));
  eq(['place_country_major', 'place_country_other', 'place_state', 'place_city_large', 'place_city', 'place_town', 'place_village', 'place_other', 'place_suburb'].map((id) => kindOf(dark, id)), ['country', 'country', 'region', 'city', 'city', 'town', null, null, null], 'dark: what each name layer names');
  eq(['label_country_1', 'label_state', 'label_city', 'label_city_capital', 'label_town', 'label_village', 'label_other'].map((id) => kindOf(liberty, id)), ['country', 'region', 'city', 'city', 'town', null, null], 'liberty: likewise — a catch-all layer is nobody’s');
  const di = styleInfo(dark), li = styleInfo(liberty), bi = styleInfo(blank, 'dark');
  ok(di.source === 'openmaptiles' && di.dark && di.lowWater && !di.hasRelief && di.glyphs && di.firstSymbol === 'water_name' && di.afterGround === 'water' && di.host === 'tiles.openfreemap.org', `dark: a dark map whose water can hardly be told from land, no relief (${JSON.stringify({ ...di, bg: 0, water: 0 })})`);
  ok(li.source === 'openmaptiles' && !li.dark && !li.lowWater && li.hasRelief && li.afterGround === 'natural_earth', 'liberty: a light map with relief of its own');
  ok(bi.source === null && bi.dark, 'the plain ground: no vector tiles');
  // What eumaps itself added is never read as the style's own.
  { const withOurs = { ...dark, layers: [...dark.layers, { id: 'eumaps-ov-relief-shade', type: 'raster', source: RELIEF_SRC }] }; ok(!styleInfo(withOurs).hasRelief, 'eumaps’ own relief overlay is not mistaken for the base map’s'); }

  section('layers: geography below zoom 10 (the wide-zoom label rule)');
  eq(WIDE_ZOOM, TIERS.city, 'the rule ends where places begin (markers.js TIERS.city)');
  const gp = geographyPlan(dark, { lang: 'de' });
  const setOf = (plan, id, prop) => plan.set.find((s) => s.id === id && s.prop === prop)?.value;
  // A layer that ends below zoom 10 is simply given the wide-zoom values…
  eq(setOf(gp, 'place_country_major', 'text-color'), INK.dark.country, 'dark, country names (a layer ending at zoom 6): cream instead of grey-on-black');
  ok(contrast(parseColor(INK.dark.country), [12, 12, 12]) > 12 && contrast([101, 101, 101], [12, 12, 12]) < 4.5, 'which is legible where the style’s own grey was not (contrast > 12 against < 4.5)');
  eq(setOf(gp, 'place_country_major', 'text-halo-width'), WIDE_LABELS.country.haloWidth, 'with a firmer halo');
  eq(setOf(gp, 'place_country_major', 'text-size'), undefined, 'a size the style already grades by zoom is left alone');
  // …one that goes on past zoom 10 keeps its own value from there.
  eq(setOf(gp, 'place_city_large', 'text-color'), ['step', ['zoom'], INK.dark.city, WIDE_ZOOM, 'rgb(101,101,101)'], 'a layer that goes on past zoom 10 (cities, to 12): ours below 10, the style’s own from there');
  eq(setOf(gp, 'place_city', 'text-size'), ['interpolate', ['linear'], ['zoom'], 3, 11, 6, 13, 9, 15, WIDE_ZOOM - 0.01, 15, WIDE_ZOOM, 10], 'a small fixed size (10 px) is raised below zoom 10 and is the style’s again from 10');
  eq(setOf(gp, 'place_city_large', 'text-size'), undefined, `a size of ${SMALL_TEXT} px or more is not touched (14 px)`);
  eq(setOf(gp, 'place_state', 'text-color'), ['step', ['zoom'], INK.dark.region, WIDE_ZOOM, 'rgb(101,101,101)'], 'regions: quieter than countries and cities');
  ok(!gp.set.some((s) => ['place_village', 'place_other', 'place_suburb', 'highway_name_other'].includes(s.id)), 'villages, neighbourhoods and street names are not geography: untouched');
  eq(setOf(gp, 'water_name', 'text-color'), ['step', ['zoom'], INK.dark.waterName, WIDE_ZOOM, 'hsla(0,0%,0%,0.7)'], 'water names: blue (the style’s were black on near-black)');
  eq(setOf(gp, 'water_name', 'text-halo-width'), ['step', ['zoom'], WIDE_LABELS.water.haloWidth, WIDE_ZOOM, 0], 'a property the style did not set goes back to the map’s default from zoom 10');
  ok(gp.set.every((s) => !JSON.stringify(s.value).includes('["zoom"]') || JSON.stringify(s.value).split('["zoom"]').length === 2), 'no value nests one zoom rule in another (the map would refuse it)');
  const added = (plan) => plan.add.map((a) => a.layer.id);
  eq(added(gp), ['eumaps-geo-sea', 'eumaps-geo-rivers', 'eumaps-geo-border-region', 'eumaps-geo-border-country', 'eumaps-geo-border-disputed', 'eumaps-geo-water-names', 'eumaps-geo-peaks'], 'dark: seas and rivers, borders, the names of seas and lakes, the highest peaks are added');
  ok(gp.add.every((a) => a.layer.maxzoom === WIDE_ZOOM && a.layer.source === 'openmaptiles'), 'every one of them ends at zoom 10 and is drawn from the tiles the map already has');
  ok(gp.add.filter((a) => a.layer.type !== 'symbol').every((a) => a.before === 'water_name') && gp.add.filter((a) => a.layer.type === 'symbol').every((a) => a.before === null), 'lines and fills lie under the map’s names; names on top');
  { const peaks = gp.add.find((a) => a.layer.id === 'eumaps-geo-peaks').layer; ok(peaks.minzoom === 7 && peaks['source-layer'] === 'mountain_peak' && JSON.stringify(peaks.layout['text-field']).includes('name:de') && JSON.stringify(peaks.layout['text-field']).includes('" m"'), 'peaks from zoom 7, named in the phone’s language, with their height in metres');
    ok(JSON.stringify(geographyPlan(dark, { imperial: true }).add.find((a) => a.layer.id === 'eumaps-geo-peaks').layer.layout['text-field']).includes('ele_ft'), '…in feet where distances are miles'); }
  const lp = geographyPlan(liberty);
  eq(added(lp), ['eumaps-geo-border-region', 'eumaps-geo-border-country', 'eumaps-geo-border-disputed', 'eumaps-geo-peaks'], 'liberty: its water is plain to see and its seas are named — only borders and peaks are added');
  eq(setOf(lp, 'label_country_1', 'text-color'), INK.light.country, 'liberty: dark ink on a light map');
  eq(setOf(lp, 'label_city_capital', 'text-color'), undefined, 'a colour the style already changes with zoom past 10 is left alone (two zoom rules cannot be nested)');
  eq(setOf(lp, 'label_town', 'text-size'), undefined, 'likewise an old-style size function');
  eq(setOf(lp, 'label_state', 'text-size'), ['interpolate', ['linear'], ['zoom'], 4, 11, 7, 12], 'a region layer that ends at zoom 8: the rule’s stops up to there, never below the style’s own 11 px');
  eq(geographyPlan(blank), { set: [], add: [], info: bi.dark ? geographyPlan(blank).info : null }, 'the plain ground: nothing to do');
  eq(nameExpr('pt-BR')[1], ['get', 'name:pt'], 'names are asked for in the phone’s language, without its region');

  section('layers: each overlay adds its own layers');
  const ov = (id, style = dark, o = {}) => overlayPlan(id, style, o);
  const ids = (p) => p.add.map((a) => a.layer.id);
  const sl = (p) => [...new Set(p.add.map((a) => a.layer['source-layer']))];
  eq(ids(ov('transit')), ['eumaps-ov-transit-rail', 'eumaps-ov-transit-lines', 'eumaps-ov-transit-stops', 'eumaps-ov-transit-stop-names'], 'public transport: railways, tram and metro lines, stops and their names');
  eq(sl(ov('transit')), ['transportation', 'poi'], '…from the roads-and-rails and the places-of-interest tiles');
  eq(ids(ov('cycling')), ['eumaps-ov-cycling-paths'], 'cycling: cycle paths');
  eq(ids(ov('walking')), ['eumaps-ov-walking-paths', 'eumaps-ov-walking-peaks'], 'paths and peaks');
  ok(ov('walking').add[1].layer.minzoom === WIDE_ZOOM, '…its peaks start where geography’s own leave off (zoom 10)');
  eq(ids(ov('water')), ['eumaps-ov-water-areas', 'eumaps-ov-water-rivers', 'eumaps-ov-water-names', 'eumaps-ov-water-river-names'], 'water: areas, rivers, names');
  eq(ids(ov('nature')), ['eumaps-ov-nature-woods', 'eumaps-ov-nature-parks', 'eumaps-ov-nature-edges', 'eumaps-ov-nature-names'], 'parks and protected areas (and woods)');
  eq(ids(ov('borders')), ['eumaps-ov-borders-districts', 'eumaps-ov-borders-regions', 'eumaps-ov-borders-countries'], 'borders: districts, regions, countries');
  for (const o of OVERLAYS.filter((x) => !x.asks)) {
    const p = ov(o.id);
    ok(p.add.length > 0 && Object.keys(p.sources).length === 0 && p.add.every((a) => a.layer.source === 'openmaptiles' && overlayOfLayer(a.layer.id) === o.id), `${o.id}: only layers of its own, all from the tiles already loaded — no new source, no request`);
    ok(p.add.filter((a) => a.layer.type !== 'symbol' && a.layer.type !== 'circle').every((a) => a.before === 'water_name'), `${o.id}: its lines and fills lie under the map’s names`);
    eq(ids(ov(o.id, blank)), [], `${o.id}: nothing on the plain ground`);
    ok(ids(ov(o.id, liberty)).length === ids(p).length && JSON.stringify(ov(o.id, liberty)) !== JSON.stringify(p), `${o.id}: the same layers on a light map, in a light map’s inks`);
  }
  { const noFonts = { ...dark, glyphs: undefined }; ok(ids(ov('transit', noFonts)).join() === 'eumaps-ov-transit-rail,eumaps-ov-transit-lines,eumaps-ov-transit-stops', 'a style without fonts: lines and stops, no names'); }
  // Relief: the one overlay that asks for something — and only of the map's own server.
  eq(reliefTiles('tiles.openfreemap.org'), 'https://tiles.openfreemap.org/natural_earth/ne2sr/{z}/{x}/{y}.png', 'relief: the address the map server’s own Standard style documents');
  eq(reliefTiles('example.org'), '', 'no other server is ever asked for relief');
  { const r = ov('relief');
    eq([Object.keys(r.sources), ids(r), r.add[0].before, r.add[0].layer.maxzoom, r.sources[RELIEF_SRC].maxzoom], [[RELIEF_SRC], ['eumaps-ov-relief-shade'], 'water', 7, 6], 'relief on the dark map: one picture source, one layer just over the ground, gone by zoom 7');
    ok(r.sources[RELIEF_SRC].tiles[0] === dark.sources.ne2_shaded.tiles[0], '…the very address the fixture style carries'); }
  eq([overlayState('relief', di), overlayState('relief', li), overlayState('relief', bi), overlayState('transit', di), overlayState('transit', bi)], ['yes', 'base', 'no', 'yes', 'no'], 'relief is offered on dark, is part of Standard, and nothing can be drawn without a map');
  eq(ids(ov('relief', liberty)), [], 'on Standard the relief overlay adds nothing (the base map has it)');
  { const elsewhere = JSON.parse(JSON.stringify(dark)); elsewhere.sources.openmaptiles.url = 'https://tiles.example.org/planet'; eq([overlayState('relief', styleInfo(elsewhere)), ids(ov('relief', elsewhere))], ['no', []], 'tiles from another server: no relief'); }

  section('layers: satellite (photographs under the Dark map’s names)');
  {
    eq(satellitePlan(dark, { hint: 'dark' }), { sources: {}, add: [], hide: [], ground: null }, 'any other base map: nothing is added, nothing switched off');
    const p = satellitePlan(dark, { hint: 'satellite' });
    const byId = new Map(dark.layers.map((l) => [l.id, l]));
    ok(p.hide.length > 0 && p.hide.every((id) => { const l = byId.get(id); return l.type !== 'symbol' && l.type !== 'background' && !(l.type === 'line' && ['transportation', 'boundary'].includes(l['source-layer'])); }), `the style’s ground is switched off (${p.hide.length} layers): land use, water, buildings`);
    const kept = dark.layers.filter((l) => !p.hide.includes(l.id));
    ok(kept.every((l) => l.type === 'background' || l.type === 'symbol' || (l.type === 'line' && ['transportation', 'boundary'].includes(l['source-layer']))) && kept.some((l) => l.type === 'symbol') && kept.some((l) => l['source-layer'] === 'boundary'), 'names, roads and borders stay over the pictures');
    eq([p.add.map((a) => [a.layer.id, a.layer.type, a.layer.minzoom ?? 0, a.layer.maxzoom ?? 24, a.before])], [[['eumaps-sat-far', 'raster', 0, SATELLITE.switchZoom, 'water'], ['eumaps-sat-near', 'raster', SATELLITE.switchZoom, 24, 'water']]], 'two picture layers just over the ground: one far out, one from there in — never both at one zoom');
    const src = p.sources;
    ok(/^https:\/\/tiles\.maps\.eox\.at\/wmts\/1\.0\.0\/s2cloudless-2016_3857\/default\/g\/\{z\}\/\{y\}\/\{x\}\.jpg$/.test(src['eumaps-sat-near'].tiles[0]) && src['eumaps-sat-near'].maxzoom === 14 && src['eumaps-sat-near'].tileSize === 256, 'near: EOX Sentinel-2 cloudless, the 2016 edition (the CC BY one), row before column, to zoom 14');
    ok(/^https:\/\/gibs\.earthdata\.nasa\.gov\/wmts\/epsg3857\/best\/[A-Za-z_]+\/default\/default\/[A-Za-z0-9_]+\/\{z\}\/\{y\}\/\{x\}\.jpe?g$/.test(src['eumaps-sat-far'].tiles[0]) && src['eumaps-sat-far'].maxzoom <= 8, 'far: NASA GIBS, Web Mercator, the documented `default` time, row before column');
    ok(!/20(1[89]|2\d)/.test(src['eumaps-sat-near'].tiles[0]), 'never a later edition (those are non-commercial)');
    ok(/EOxCloudless https:\/\/cloudless\.eox\.at<\/a> by EOX IT Services GmbH \(Contains modified Copernicus Sentinel data 2016 &amp; 2017\)/.test(src['eumaps-sat-near'].attribution) && /href="https:\/\/cloudless\.eox\.at"/.test(src['eumaps-sat-near'].attribution), 'EOX’s credit, word for word, with its link');
    ok(/imagery provided by services from .*NASA’s Global Imagery Browse Services \(GIBS\)<\/a>, part of NASA’s Earth Science Data and Information System \(ESDIS\)/.test(src['eumaps-sat-far'].attribution), 'NASA’s acknowledgement as it asks for it');
    ok(/EOxCloudless/.test(SATELLITE.short) && /Sentinel-2/.test(SATELLITE.short) && /NASA GIBS/.test(SATELLITE.short), 'the short credit kept on show names both');
    const g = geographyPlan(dark, { hint: 'satellite' }), gd = geographyPlan(dark, { hint: 'dark' });
    ok(gd.add.some((a) => a.layer.id === 'eumaps-geo-sea') && !g.add.some((a) => ['eumaps-geo-sea', 'eumaps-geo-rivers'].includes(a.layer.id)) && g.add.some((a) => a.layer.id === 'eumaps-geo-border-country'), 'over photographs geography paints no sea and no rivers; borders and names stay');
    eq([overlayState('relief', styleInfo(dark, 'satellite')), overlayPlan('relief', dark, { hint: 'satellite' }).add.length], ['base', 0], 'relief is not laid over photographs (the land is there to see)');
  }

  section('layers: the sheet');
  if (typeof document !== 'undefined') {
    const box = document.createElement('div');
    document.body.append(box); // a box that is on the page: only there does a tap on a switch say it changed
    const calls = [];
    const draw = (layers, states = {}) => renderLayersSheet(box, { layers, states, onBase: (id) => calls.push(['base', id]), onOverlay: (id, on) => calls.push(['overlay', id, on]), onGlobe: (on) => calls.push(['globe', on]), onClose() {} });
    draw(DEFAULT_LAYERS);
    eq([...box.querySelectorAll('h3')].map((h) => h.textContent), ['Base map', 'Shown on the map', 'Far out'], 'three groups: base map, shown on the map, far out');
    eq([...box.querySelectorAll('[data-base]')].map((i) => [i.dataset.base, i.checked]), [['dark', true], ['liberty', false], ['positron', false], ['bright', false], ['satellite', false]], 'default: Dark chosen');
    eq([[...box.querySelectorAll('[data-overlay]')].filter((i) => i.checked).map((i) => i.dataset.overlay), box.querySelector('[data-layer="globe"]').checked], [['borders', 'relief'], true], 'default: borders, relief far out and the globe are on');
    draw({ base: 'dark', overlays: [], globe: false });
    eq([...box.querySelectorAll('.layer-name')].map((n) => n.textContent), ['Dark', 'Standard', 'Light', 'Bright', 'Satellite', ...OVERLAYS.map((o) => o.label), 'Globe when zoomed far out'], 'the rows, in the sheet’s order');
    box.querySelector('[data-base="positron"]').click(); box.querySelector('[data-overlay="transit"]').click(); box.querySelector('[data-layer="globe"]').click();
    eq(calls, [['base', 'positron'], ['overlay', 'transit', true], ['globe', true]], 'a tap changes that one thing');
    draw({ base: 'liberty', overlays: ['water'], globe: true }, { relief: 'base' });
    const relief = box.querySelector('[data-overlay="relief"]');
    ok(relief.checked && relief.disabled && /Part of this base map/.test(relief.closest('label').textContent) && relief.closest('label').classList.contains('is-ghost'), 'on Standard, relief is shown as part of the base map: ghosted, not hidden');
    ok(box.querySelector('[data-overlay="water"]').checked && box.querySelector('[data-layer="globe"]').checked && box.querySelector('[data-base="liberty"]').checked, 'a stored choice is drawn as chosen');
    box.remove();
  }

  section('layers: exploring uses what is newly drawn');
  ok(GEO_LAYERS.has('waterway') && GEO_LAYERS.has('mountain_peak') && GEO_LAYERS.has('water_name'), 'rivers, peaks and water names are things to tap');
  eq(geoFromLabel({ sourceLayer: 'waterway', properties: { name: 'Elbe', class: 'river' }, geometry: { type: 'LineString', coordinates: [[12, 51], [13, 52]] } }, { zoom: 8, at: { lng: 12.5, lat: 51.5 } }), { name: 'Elbe', local: '', what: 'River', cls: 'river', lat: 51.5, lon: 12.5, zoom: null }, 'a river’s name (written along its line) is taken where the finger was, and only centred');
  eq(geoFromLabel({ sourceLayer: 'waterway', properties: { name: 'Elbe', class: 'river' }, geometry: { type: 'LineString', coordinates: [] } }, { zoom: 8 }), null, 'without the finger’s place a line has no point to go to');
  eq(geoFromLabel({ sourceLayer: 'mountain_peak', properties: { name: 'Mont Blanc', ele: 4808 }, geometry: { type: 'Point', coordinates: [6.86, 45.83] } }, { zoom: 8 })?.what, 'Peak · 4808 m', 'a peak says its height');
  eq(geoFromLabel({ sourceLayer: 'water_name', properties: { name: 'Ostsee', 'name:en': 'Baltic Sea', class: 'sea' }, geometry: { type: 'Point', coordinates: [19, 58] } }, { zoom: 4, lang: 'en' })?.what, 'Sea', 'a sea is a sea');
}
