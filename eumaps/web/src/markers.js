// How a result is drawn on the map — ONE set of numbers, read by the map layers
// (main.js) and by the legend that explains them (legendLines), so the explanation can
// never drift from the drawing.

import { SHOP_KINDS } from './kinds.js';
import { MIN_REACH_M, ENOUGH } from './area.js';

/**
 * ZOOM IS A DIMENSION (Jim, 2026-11-22; docs/ZOOM.md). What the map is FOR changes with how far
 * out it is, in five tiers — each the zoom it starts at:
 *   street   ≥ 15  every place a dot, every name where it has room
 *   district ≥ 12  every place a dot; the LABEL_TOP_N leaders named; places are FETCHED from here in
 *   city     ≥ 10  places are small quiet points (where they gather, not which they are); only the
 *                  CITY_LABEL_N leaders are named; nothing is fetched, the list does not follow the map
 *   country  ≥ 5   NO place is drawn, named or tappable: the map is geography (cities, regions, borders, water)
 *   world    < 5   the same, for whole continents
 * Below `city` only what is the person's own stays: saved stars (smaller, quieter), the open
 * card's dot (unnamed, not a target), the location dot, a drawn route.
 */
export const TIERS = { street: 15, district: 12, city: 10, country: 5 };
/** The tier of a zoom: 'street' | 'district' | 'city' | 'country' | 'world'. */
export function tierOf(zoom) {
  return zoom >= TIERS.street ? 'street' : zoom >= TIERS.district ? 'district' : zoom >= TIERS.city ? 'city' : zoom >= TIERS.country ? 'country' : 'world';
}
/** Places are asked for (a server, the device, the map's own tiles) only from this zoom in. */
export const FETCH_MIN_ZOOM = TIERS.district;
/** Below this zoom no place is drawn, named or tappable. */
export const PLACES_MIN_ZOOM = TIERS.city;
/** In the city tier this many places are named. */
export const CITY_LABEL_N = 3;
/** In the city tier dots fade towards its far end (× this at PLACES_MIN_ZOOM, full at the district tier). */
export const CITY_FADE = 0.55;

/** With a search, this many results from the head of the list stand out on the map. */
export const TOP_N = 10;
/** This many places are named on the map from the district tier in — open ones first (mapPriority)… */
export const LABEL_TOP_N = 12;
/** …and from this zoom every result is, wherever there is room for its name. */
export const LABEL_ALL_ZOOM = TIERS.street;

/**
 * OPEN BEFORE CLOSED ON THE MAP (Jim, 2026-11-22: "closed places are being named and prioritized
 * for taps above open ones"). The list keeps its own order (search.js THE ORDER); the MAP gives its
 * room and the finger to places open now first, then hours unknown, then closed — the list's order
 * within each. `open` is search.js openRank: 0 open, 1 unknown, 2 closed.
 *   names: placed in mapPriority order; the leaders named first are the head of THAT order;
 *   dots:  an open dot is drawn over a closed one; a closed one is quieter (CLOSED_DIM, CLOSED_LABEL);
 *   taps:  the finger's distance to each dot under it, plus TAP_PENALTY px — so where dots touch
 *          or overlap the open one is taken, and a closed one is taken only when the finger is
 *          plainly on it (pickTap).
 */
export const CLOSED_DIM = 0.55;        // a closed place's dot in a search: × this (before a search LIT.closed already says it)
export const CLOSED_LABEL = '#8E8377'; // a closed place's name
export const TAP_PENALTY = [0, 5, 10]; // px added to the finger's distance: open, unknown, closed

/** For each result (given as its openRank, in the list's order) its place in the map's order: 0 = first named. */
export function mapPriority(openRanks) {
  const idx = openRanks.map((_, i) => i).sort((a, b) => openRanks[a] - openRanks[b] || a - b);
  const pos = new Array(openRanks.length);
  idx.forEach((i, at) => { pos[i] = at; });
  return pos;
}

/** Which of the dots under a finger a tap takes: cands = [{ d: px from the finger, open: 0|1|2, order }] → its index, −1 for none. */
export function pickTap(cands) {
  let best = -1, bestCost = Infinity;
  cands.forEach((c, i) => {
    const cost = c.d + (TAP_PENALTY[c.open] ?? TAP_PENALTY[1]);
    if (cost < bestCost || (cost === bestCost && best >= 0 && (c.order ?? 0) < (cands[best].order ?? 0))) { bestCost = cost; best = i; }
  });
  return best;
}

/**
 * A name the MAP draws, tapped while exploring (country and world tiers): what it is and how far in
 * a tap on it goes — from what the map's own tiles carry (OpenMapTiles `place`, `water_name`,
 * `waterway`, `mountain_peak`, `park`), nothing asked of anyone. zoom null = stay at this zoom, only centre it.
 */
export const GEO_LAYERS = new Set(['place', 'water_name', 'waterway', 'mountain_peak', 'park', 'aerodrome_label']);
const GEO_ZOOM = { continent: 3, country: 5, state: 7, province: 7, region: 7, island: 9, city: FETCH_MIN_ZOOM, town: 13, village: 14, suburb: 14, quarter: 14, neighbourhood: 15, hamlet: 15 };
const GEO_WORD = { state: 'Region', province: 'Region', mountain_peak: 'Peak', water_name: 'Water', aerodrome_label: 'Airport', park: 'Park' };
export function geoFromLabel(f, { lang = 'en', zoom = 0, imperial = false, at = null } = {}) {
  const p = f?.properties || {};
  if (!GEO_LAYERS.has(f?.sourceLayer)) return null;
  const local = p.name || p['name:latin'] || '';
  const mine = p[`name:${lang}`] || p[`name_${lang}`] || '';
  const name = mine || local || p.name_en || p['name:en'] || '';
  // A name written along a line (a river, a strait) has no point of its own: it is where the finger was (`at`).
  const pt = f.geometry?.type === 'Point' ? f.geometry.coordinates : at && isFinite(at.lng) && isFinite(at.lat) ? [at.lng, at.lat] : null;
  if (!name || !pt) return null;
  const cls = f.sourceLayer === 'place' ? String(p.class || 'place') : f.sourceLayer === 'water_name' ? String(p.class || 'water') : f.sourceLayer === 'waterway' ? String(p.class || 'river') : f.sourceLayer;
  const word = GEO_WORD[cls] || cls.replace(/_/g, ' ');
  let what = `${word[0].toUpperCase()}${word.slice(1)}`;
  if (f.sourceLayer === 'mountain_peak' && (imperial ? p.ele_ft : p.ele)) what += ` · ${imperial ? `${p.ele_ft} ft` : `${p.ele} m`}`;
  const [lon, lat] = pt;
  const target = f.sourceLayer === 'place' ? GEO_ZOOM[cls] ?? null : null;
  // Each tap goes further in: never out, and at least one zoom level when it moves at all.
  return { name, local: local && local !== name ? local : '', what, cls, lat, lon, zoom: target == null ? null : Math.max(target, Math.min(zoom + 1, FETCH_MIN_ZOOM)) };
}

/**
 * WHERE YOU ARE shrinks as the map goes out (Jim, 2026-11-23): full size from zoom 13, where a
 * street is a street; smaller through the city tier; small over a country or a continent, where
 * a full-size orb would cover a whole region. [zoom, × the orb's size] stops.
 */
export const ME_SCALE = [[3, 0.3], [TIERS.country, 0.4], [PLACES_MIN_ZOOM, 0.65], [13, 1]];
/** A MapLibre expression: the orb's size by zoom. */
export function meSize(stops = ME_SCALE) {
  return ['interpolate', ['linear'], ['zoom'], ...stops.flat()];
}

/** Radius in px, colour and opacity per rank. */
export const DOT = {
  active: { radius: 8, color: '#E8B84B', opacity: 1 },   // the place whose card is up
  top: { radius: 7, color: '#FD5F3A', opacity: 1 },      // the first TOP_N results of a search (with a glow)
  plain: { radius: 5, color: '#D4860A', opacity: 1 },    // no search: a place to eat or drink
  shop: { radius: 4, color: '#8A5500', opacity: 1 },     // no search: a food shop
  dim: { radius: 5, color: '#8A5500', opacity: 0.6 },    // a search: every result after the first TOP_N
  likely: { radius: 4, color: '#8A5500', opacity: 0.45 }, // a search beyond food: a place that only LIKELY has it (its kind usually does; no tag says so)
};
export const GOOGLE_ONLY_COLOR = '#C39BE0';

/**
 * Before any search the dots say what KIND of place each is, by colour, and whether it is open
 * now, by how lit it is. Warm colours only (the family's theme), none of them the gold of the
 * open place or the violet of Google. The overview at the head of the list counts the same groups.
 */
export const CATEGORIES = [
  { id: 'restaurant', label: 'Restaurants', one: 'restaurant', color: '#D4860A', kinds: ['restaurant', 'food_court'] },
  { id: 'cafe', label: 'Cafés', one: 'café', color: '#C9A27E', kinds: ['cafe', 'ice_cream'] },
  { id: 'bar', label: 'Bars & pubs', one: 'bar', color: '#FD5F3A', kinds: ['bar', 'pub', 'biergarten', 'nightclub'] },
  { id: 'quick', label: 'Quick bites', one: 'quick bite', color: '#8FD46A', kinds: ['fast_food', 'marketplace'] },
  { id: 'shop', label: 'Food shops', one: 'food shop', color: '#8A6A4A', kinds: [] }, // every food shop (kinds.js FOOD_SHOPS)
];
const CAT_OF = new Map(CATEGORIES.flatMap((c) => c.kinds.map((k) => [k, c.id])));
/** The category of a place (for its colour and the overview's counts); 'other' for anything that is not food. */
export function categoryOf(place) {
  return CAT_OF.get(place.kind) || (SHOP_KINDS.has(place.kind) ? 'shop' : 'other');
}
export const CATEGORY_COLOR = Object.fromEntries([...CATEGORIES.map((c) => [c.id, c.color]), ['other', '#9A8878']]);
/** How lit a dot is before a search: open now in full, closed faint, unknown between. */
export const LIT = { open: 1, closed: 0.35, unknown: 0.7 };

/**
 * Where places crowd, and when the map is zoomed out, the dots draw smaller so they stop
 * covering each other (Jim, 2026-11-21); from FULL_ZOOM they are their full size. The finger's
 * target does not shrink with them (main.js PLACES_HIT, 16 px, nearest dot wins).
 *   scale at FAR_ZOOM = far × (1 − crowdShrink × crowd);  at MID_ZOOM = mid × (1 − crowdShrink/2 × crowd)
 * `crowd` (0‥1) = how many other places stand within CROWD_M metres, CROWD_N or more counting as 1.
 */
export const DOT_SCALE = { cityZoom: PLACES_MIN_ZOOM, city: 0.4, farZoom: 12, far: 0.55, midZoom: 15, mid: 0.85, fullZoom: 17, crowdM: 40, crowdN: 6, crowdShrink: 0.4, minRadius: 2 };

/** crowd (0‥1) for each of `places` ({lat, lon}), in their order: a grid of CROWD_M cells, neighbours counted around each. */
export function crowding(places, s = DOT_SCALE) {
  const out = new Array(places.length).fill(0);
  if (places.length < 2) return out;
  const lat0 = places[0].lat * Math.PI / 180;
  const mLat = 111320, mLon = 111320 * Math.cos(lat0);
  const cell = new Map();
  const key = (x, y) => `${x}|${y}`;
  const xy = places.map((p) => [p.lon * mLon / s.crowdM, p.lat * mLat / s.crowdM]);
  xy.forEach(([x, y], i) => { const k = key(Math.floor(x), Math.floor(y)); if (!cell.has(k)) cell.set(k, []); cell.get(k).push(i); });
  xy.forEach(([x, y], i) => {
    let n = 0;
    const cx = Math.floor(x), cy = Math.floor(y);
    for (let dx = -1; dx <= 1; dx++) for (let dy = -1; dy <= 1; dy++) {
      for (const j of cell.get(key(cx + dx, cy + dy)) || []) if (j !== i && (xy[j][0] - x) ** 2 + (xy[j][1] - y) ** 2 <= 1) n++;
    }
    out[i] = Math.min(1, n / s.crowdN);
  });
  return out;
}

/** A MapLibre expression: `base` (a number or an expression) scaled by zoom and the feature's `crowd`. */
export function scaledByZoom(base, s = DOT_SCALE, floor = s.minRadius) {
  const at = (k, shrink) => ['max', floor, ['*', base, k, ['-', 1, ['*', shrink, ['coalesce', ['get', 'crowd'], 0]]]]];
  return ['interpolate', ['linear'], ['zoom'], s.cityZoom, at(s.city, s.crowdShrink), s.farZoom, at(s.far, s.crowdShrink), s.midZoom, at(s.mid, s.crowdShrink / 2), s.fullZoom, base];
}

/** `expr` (an opacity) faded through the city tier: × CITY_FADE at its far end, itself from the district tier in. */
export function fadedInCity(expr) {
  // (The open card's dot is never faded.)
  return ['interpolate', ['linear'], ['zoom'], PLACES_MIN_ZOOM, ['case', ['==', ['get', 'rank'], 'active'], expr, ['*', CITY_FADE, expr]], TIERS.district, expr];
}

/** The rank of the i-th result (0 = first in the list). */
export function rankOf(i, place, { hasQuery, openKey, likely = null }) {
  if (place.key === openKey) return 'active';
  if (!hasQuery) return SHOP_KINDS.has(place.kind) ? 'shop' : 'plain';
  if (likely) return 'likely'; // wherever it stands in the list: a guess is never drawn like a fact
  return i < TOP_N ? 'top' : 'dim';
}

/**
 * The legend's key: each kind of dot drawn as the map draws it, with what it means in words
 * (Jim, 2026-11-21: what the dots mean was "stated nowhere"). [{ id, label, radius, color, opacity, glow }]
 */
export function legendKey({ hasQuery, general = false, likely = 0 }) {
  const d = (id, label, k, extra = {}) => ({ id, label, radius: k.radius, color: k.color, opacity: k.opacity, ...extra });
  const items = hasQuery
    ? [d('top', `First ${TOP_N} in the list`, DOT.top, { glow: true }), d('dim', 'Further down the list', DOT.dim),
      ...(general || likely ? [d('likely', 'Likely has it (no tag says so)', DOT.likely)] : [])]
    : [d('open', 'Open now', DOT.plain, { opacity: LIT.open }), d('closed', 'Closed now', DOT.plain, { opacity: LIT.closed }), d('unknown', 'Hours unknown', DOT.plain, { opacity: LIT.unknown }), d('shop', 'Food shop', { ...DOT.shop, color: CATEGORY_COLOR.shop })];
  return [...items, d('active', 'Its card is open', DOT.active), d('google', 'Known only from Google', { ...DOT.plain, color: GOOGLE_ONLY_COLOR })];
}

const COLOUR_WORD = { restaurant: 'amber', cafe: 'latte', bar: 'red-orange', quick: 'green', shop: 'brown' };

/**
 * THE ORDER in a few words, shown quietly under the list's header (the legend has the whole rule) —
 * exactly what search.js sorts by (THE ORDER there). sort: 'evidence' (Recommended) | 'nearest' | 'google'.
 */
export function orderWords({ hasQuery, sort, general = false, any = false, cats = false }) {
  if (sort === 'nearest') return 'Nearest first';
  if (sort === 'google' && hasQuery) return 'In Google’s order';
  const first = hasQuery ? (any ? 'Most of your words' : 'Surest match') : cats ? 'Best fit' : '';
  return first ? `${first}, then open now, then nearest` : 'Open now first, then nearest';
}

const OPEN_RULE = 'open now first, then hours unknown, then closed now';
const SORT_RULE = {
  evidence: `Recommended: places a tag or Google states it of first (not only their name, nor a narrower kind: cake for “bakery”); then ${OPEN_RULE}; then nearest.`,
  nearest: 'Nearest: by distance, closest first, open or not.',
  google: 'Google rank: in the order Google returned them; the rest by evidence.',
};

/**
 * The legend, as [title, sentence] pairs — exactly what the code above and the sort do.
 * state: { hasQuery, sort, mode: 'around' | 'rigid' | null, fromMe, minutes, fromName }
 * `minutes` = what route.js minutesLegend says about the minutes on the rows (measured or
 * estimated, from where, at what speed); with it, "nearest" means the fewest minutes.
 */
const SHRINK = ` Zoomed out, and where places crowd together, every dot is drawn smaller (down to ${Math.round(DOT_SCALE.far * (1 - DOT_SCALE.crowdShrink) * 100)}%) so they do not cover each other; from zoom ${DOT_SCALE.fullZoom} they are full size. The finger’s target does not shrink with them.`;

export function legendLines({ hasQuery, sort, mode, reachM = 0, wide = false, fromMe, minutes = '', fromName = '', general = false, likely = 0 }) {
  const pct = Math.round(DOT.dim.opacity * 100);
  const lpct = Math.round(DOT.likely.opacity * 100);
  const lines = [];
  lines.push(['Size', hasQuery
    ? `The ${TOP_N} results at the head of the list are the large dots (${DOT.top.radius} px, with a glow). Every other result is ${DOT.dim.radius} px. Size says where a place stands in the list, nothing about the place itself.${SHRINK}`
    : `Places to eat and drink are ${DOT.plain.radius} px; food shops are smaller (${DOT.shop.radius} px). With a search, the ${TOP_N} results at the head of the list become the large dots.${SHRINK}`]);
  lines.push(['Opacity', hasQuery
    ? `Results after the first ${TOP_N} are faded to ${pct}%. A place closed now is fainter again (${Math.round(CLOSED_DIM * 100)}% of that), and its name is grey.`
    : `How lit a dot is says whether the place is open now by its OpenStreetMap hours: open in full, closed at ${Math.round(LIT.closed * 100)}%, hours unknown at ${Math.round(LIT.unknown * 100)}%. With a search, results after the first ${TOP_N} fade to ${pct}% instead.`]);
  // Beyond food, a result can be a guess from what its kind of place usually offers: drawn weaker, wherever it stands.
  if (hasQuery && (general || likely)) lines.push(['Likely', `A place that only likely has what you searched — its kind of place usually or sometimes does, no tag says so — is a small dot (${DOT.likely.radius} px) at ${lpct}%, even at the head of the list. A place that is it, or whose OpenStreetMap tags state it, is drawn in full.${likely ? ` ${likely} of these results ${likely === 1 ? 'is' : 'are'} likely.` : ''}`]);
  lines.push(['Colour', hasQuery
    ? 'Gold is the place whose card is open. Violet is a place known only from Google. The rest are amber or orange.'
    : `By kind of place: ${CATEGORIES.map((c) => `${c.label.toLowerCase()} ${COLOUR_WORD[c.id]}`).join(', ')}. Gold is the place whose card is open; violet, a place known only from Google.`]);
  lines.push(['Names', `Open places are named first: ${LABEL_TOP_N} places from zoom ${TIERS.district} — those open now, in the list’s order, then hours unknown, then closed (in grey). From zoom ${LABEL_ALL_ZOOM} every result is named, where its name has room. Further out than zoom ${TIERS.district} only ${CITY_LABEL_N} are.`]);
  lines.push(['Taps', 'Where dots touch or overlap, a tap takes the open one; a closed place is taken when the finger is plainly on it.']);
  lines.push(['Zoom', `Places are shown from zoom ${PLACES_MIN_ZOOM} in, and looked for from zoom ${FETCH_MIN_ZOOM}. Further out the map is for exploring — countries, regions, cities, water: no place is drawn or named there, only your saved stars; a tap on a city or a country goes to it.`]);
  const near = minutes ? 'the minutes it takes' : 'distance';
  lines.push(['Order', hasQuery && general
    ? `Match strength first: places that are what you searched or whose tags state it, then likely ones — “what it is for” before “usually” before “sometimes”. Then, for places people visit (sights, museums, stations), how prominent the place is: a Wikidata entry, a Wikipedia article, heritage listing, being a transport hub. ${sort === 'nearest' ? `Sorted Nearest: within each strength, by ${near}.` : `Then ${OPEN_RULE}. Then ${near}; for everyday needs (a pharmacy, a cash machine, toilets) nearness decides straight after match strength and open now.`}`
    : hasQuery
    ? `Places that say what you searched come first, then “could be”, then related (each under its heading). Within each: ${sort === 'nearest' ? `Nearest: by ${near}, open or not.` : sort === 'google' ? SORT_RULE.google : `${SORT_RULE.evidence.replace(/nearest\.$/, `${near}.`)}`}`
    : sort === 'nearest'
    ? `Without a search: by ${near} from ${fromName || (fromMe ? 'you' : 'the middle of the searched area')}, closest first, open or not.`
    : `Without a search (Recommended): ${OPEN_RULE}; within each, by ${near} from ${fromName || (fromMe ? 'you' : 'the middle of the searched area')}, closest first.`]);
  if (minutes) lines.push(['Minutes', minutes]);
  if (mode) lines.push(['Area', mode === 'rigid'
    ? 'Searched: exactly what the map showed when you tapped “Search this area”.'
    : `Searched: all around the middle of the map as it stood${reachM ? `, ${(reachM / 1000).toFixed(1)} km each way` : ''} — the whole picture and a little beyond it, at least ${(MIN_REACH_M / 1000).toFixed(1)} km.${wide ? ` It found ${general ? 'none' : `fewer than ${ENOUGH} good answers`} close by, so it looked further out once.` : ''} Moving the map does not change the results; “Search this area” looks at exactly what it shows.`]);
  return lines;
}
