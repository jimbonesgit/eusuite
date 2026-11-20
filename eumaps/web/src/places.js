// The Place model: one shape for anything that serves food, whether it came
// from OpenStreetMap, from Google (a Google-only place), or both once linked.

import { elementPoint } from './overpass.js';
import { parseOpeningHours } from './hours.js';
import { KINDS, SHOP_KINDS } from './kinds.js';

export { KINDS, KIND_GROUPS } from './kinds.js';

/** Diet tags we read: key → label. */
export const DIETS = {
  vegetarian: 'Vegetarian', vegan: 'Vegan', halal: 'Halal', kosher: 'Kosher', gluten_free: 'Gluten-free',
};

// Kinds beyond food come from the knowledge layer (web/data/kinds.json), handed in once it
// has loaded. Without it this module knows food places only, as it always did.
let general = null;
/** The food kinds, fixed when this module loads (the knowledge layer later adds every other kind's label to KINDS). */
const FOOD_KIND = new Set(Object.keys(KINDS));
export function setGeneralKinds(knowledge) { general = knowledge && knowledge.gkinds?.size ? knowledge : null; }

/** What a place found by its NAME alone is called when it is none of the kinds we know. */
function namedLabel(t) {
  if (t.highway) return 'Street';
  if (t.place) return 'Locality';
  if (t.building) return 'Building';
  if (t.natural || t.waterway) return 'Natural feature';
  return 'Place';
}

/** The second word of a general place's line: what a catch-all kind actually is, a denomination, a sport. */
function generalDetail(kind, t) {
  const wild = general.tagSpecs(kind).map((s) => s.split('=')).find(([k, v]) => v === '*' && t[k]);
  const v = (wild && t[wild[0]] !== 'yes' ? t[wild[0]] : null) || t.denomination || t.sport || t['healthcare:speciality'] || (t.vending && `sells ${t.vending}`) || null;
  return v ? String(v).split(';')[0].replace(/_/g, ' ') : null;
}

/** Build a Place from an Overpass element. Returns null for elements without a usable point or kind. */
export function placeFromOsm(e) {
  const t = e.tags || {};
  const p = elementPoint(e);
  if (!p) return null;
  const food = FOOD_KIND.has(t.amenity) ? t.amenity : FOOD_KIND.has(t.shop) ? t.shop : null;
  // Not a food place: one of the other kinds, or — found by a name search — simply a named place.
  const other = food ? null : general?.kindOf(t) || (e.named && t.name && general ? 'named_place' : null);
  const kind = food || other;
  if (!kind) return null;
  const names = {};
  for (const [k, v] of Object.entries(t)) if (k.startsWith('name:') && v) names[k.slice(5)] = v;
  if (t.int_name && t.int_name !== t.name) names.int = t.int_name; // the name written for the world (Latin letters): shown beside a name in a script the reader may not read, and searched like any name
  const cuisines = (t.cuisine || '').split(/[;,]/).map((s) => s.trim().toLowerCase()).filter(Boolean);
  const diet = {};
  for (const k of Object.keys(DIETS)) if (t[`diet:${k}`]) diet[k] = t[`diet:${k}`];
  const hoursRaw = t.opening_hours || null;
  return {
    key: `osm:${e.type[0]}${e.id}`,
    source: 'osm',
    osm: { type: e.type, id: e.id, timestamp: e.timestamp || null, version: e.version || null },
    lat: p.lat,
    lon: p.lon,
    name: t.name || t['name:en'] || t.brand || null,
    names,
    kind,
    cuisines,
    diet,
    hoursRaw,
    hours: parseOpeningHours(hoursRaw, p), // the position: sunrise and sunset are worked out for where it is
    website: t.website || t['contact:website'] || t.url || null,
    phone: t.phone || t['contact:phone'] || null,
    brand: t.brand || null,
    brandWikidata: t['brand:wikidata'] || null,
    description: t.description || null,
    tags: t,
    google: null, // filled in when linked: { id, displayName, businessStatus, rating, ... , fetchedAt: {tier: ms} }
    // Beyond food: `general` keeps it out of food searches; `detail` is the word after its kind;
    // `label` stands in for a name it does not have ("Toilets", "Cash machine").
    ...(other ? { general: true, detail: other === 'named_place' ? null : generalDetail(other, t), name: t.name || t['name:en'] || t.brand || t.operator || null, label: other === 'named_place' ? namedLabel(t) : KINDS[other] } : {}),
  };
}

// The map's own vector tiles (OpenFreeMap, OpenMapTiles schema) carry every food place
// with its name, names in other languages and its type — but no cuisine, hours or diet.
// They arrive with the map itself, so the list never waits on Overpass; when Overpass
// answers, the full OSM place replaces the thin one under the same key (the tile id is
// the OSM id × 10 + 1 node / 2 way / 3 relation).
// The tile's subclass is the raw amenity= / shop= value; every kind we know is one.
const TILE_KINDS = Object.fromEntries(Object.keys(KINDS).map((k) => [k, k]));
const TILE_TYPES = { 1: 'node', 2: 'way', 3: 'relation' };

/** Build a thin Place from a map-tile POI feature, or null when it is not a named food place. */
export function placeFromTile(f) {
  const p = f.properties || {};
  const kind = TILE_KINDS[p.subclass] || (p.class !== 'shop' && p.class !== 'grocery' ? TILE_KINDS[p.class] : null);
  const id = Number(f.id);
  const type = TILE_TYPES[id % 10];
  if (!p.name || !Number.isFinite(id) || !type || f.geometry?.type !== 'Point') return null;
  const [lon, lat] = f.geometry.coordinates;
  if (!kind) {
    // Not food: one of the other kinds, by the tile's subclass (the raw OSM value). The tags
    // are rebuilt from the kind's own rule, so the full OSM record replaces it under the same key.
    const gk = general?.kindOfTile(p.subclass, p.class);
    const spec = gk && general.tagSpecs(gk).find((s) => s.includes(`=${p.subclass}`) || s.includes(`=${p.class}`));
    if (!spec) return null;
    const gtags = { name: p.name, ...Object.fromEntries(spec.split('&').map((c) => c.split('='))) };
    for (const [k, v] of Object.entries(p)) if (k.startsWith('name:') && v && v !== p.name) gtags[k] = v;
    const gp = placeFromOsm(type === 'node' ? { type, id: Math.floor(id / 10), lat, lon, tags: gtags } : { type, id: Math.floor(id / 10), center: { lat, lon }, tags: gtags });
    if (gp) gp.thin = true;
    return gp;
  }
  const tags = { name: p.name, [SHOP_KINDS.has(kind) ? 'shop' : 'amenity']: kind };
  for (const [k, v] of Object.entries(p)) if (k.startsWith('name:') && v && v !== p.name) tags[k] = v;
  const place = placeFromOsm({ type, id: Math.floor(id / 10), lat, lon, tags });
  if (place) place.thin = true;
  return place;
}

/**
 * ANY named thing the map draws (a tapped label that is not a result): a place of a kind we
 * know when the tile says so, else a plain named place — enough for the one place card.
 */
export function placeFromLabel(f, lngLat) {
  const known = placeFromTile(f);
  if (known) return known;
  const p = f.properties || {};
  const name = p.name || p['name:latin'] || p['name:en'];
  if (!name) return null;
  const [lon, lat] = f.geometry?.type === 'Point' ? f.geometry.coordinates : [lngLat.lng, lngLat.lat];
  const what = String(p.subclass || p.class || f.sourceLayer || 'place').replace(/_/g, ' ');
  return { key: `label:${lat.toFixed(5)},${lon.toFixed(5)}`, source: 'label', osm: null, lat, lon, name, names: {}, kind: 'named_place', label: `${what[0].toUpperCase()}${what.slice(1)}`, cuisines: [], diet: {}, hoursRaw: null, hours: null, website: null, phone: null, brand: null, brandWikidata: null, description: null, tags: {}, google: null, general: true };
}

/** Build a Google-only Place (one Google found that OSM does not have). */
export function placeFromGoogle(g) {
  const types = g.types || [];
  return {
    key: `g:${g.id}`,
    source: 'google',
    osm: null,
    lat: g.location?.latitude ?? g.lat,
    lon: g.location?.longitude ?? g.lon,
    name: g.displayName?.text || g.displayName || null,
    names: {},
    kind: kindFromGoogleTypes(types, g.primaryType),
    cuisines: cuisinesFromGoogleTypes(types, g.primaryType),
    diet: {},
    hoursRaw: null,
    hours: null,
    website: g.websiteUri || null,
    phone: null,
    brand: null,
    brandWikidata: null,
    description: null,
    tags: {},
    google: { id: g.id, ...g },
  };
}

const GOOGLE_KIND = {
  restaurant: 'restaurant', cafe: 'cafe', coffee_shop: 'cafe', bakery: 'bakery', bar: 'bar', pub: 'pub',
  meal_takeaway: 'fast_food', fast_food_restaurant: 'fast_food', hamburger_restaurant: 'fast_food',
  ice_cream_shop: 'ice_cream', dessert_shop: 'pastry', confectionery: 'confectionery', deli: 'deli',
  food_court: 'food_court', beer_garden: 'biergarten', wine_bar: 'bar', night_club: 'bar',
};

export function kindFromGoogleTypes(types, primary) {
  if (primary && GOOGLE_KIND[primary]) return GOOGLE_KIND[primary];
  for (const t of types) if (GOOGLE_KIND[t]) return GOOGLE_KIND[t];
  if (types.some((t) => /_restaurant$/.test(t))) return 'restaurant';
  return 'restaurant';
}

/** Google's typed cuisines (e.g. vietnamese_restaurant) → OSM-style cuisine values. */
export function cuisinesFromGoogleTypes(types, primary) {
  const out = new Set();
  for (const t of [primary, ...types].filter(Boolean)) {
    const m = t.match(/^(.+)_restaurant$/);
    if (m && !['fast_food', 'fine_dining', 'family'].includes(m[1])) out.add(m[1]);
    if (t === 'pizza_restaurant') out.add('pizza');
    if (t === 'sushi_restaurant') out.add('sushi');
    if (t === 'ramen_restaurant') out.add('ramen');
    if (t === 'steak_house') out.add('steak_house');
    if (t === 'seafood_restaurant') out.add('seafood');
    if (t === 'vegetarian_restaurant') out.add('vegetarian');
    if (t === 'vegan_restaurant') out.add('vegan');
    if (t === 'barbecue_restaurant') out.add('barbecue');
    if (t === 'hamburger_restaurant') out.add('burger');
    if (t === 'sandwich_shop') out.add('sandwich');
    if (t === 'coffee_shop') out.add('coffee_shop');
    if (t === 'tea_house') out.add('tea');
    if (t === 'juice_shop') out.add('juice');
    if (t === 'dessert_shop') out.add('dessert');
    if (t === 'donut_shop') out.add('donut');
    if (t === 'bagel_shop') out.add('bagel');
    if (t === 'chocolate_shop') out.add('chocolate');
  }
  return [...out];
}

/** Is a Google type family compatible with an OSM kind? Used when matching the two. */
export function kindsCompatible(osmKind, googleTypes = [], primary = null) {
  const gk = kindFromGoogleTypes(googleTypes, primary);
  if (gk === osmKind) return 2;
  const drinks = new Set(['bar', 'pub', 'biergarten']);
  const sweet = new Set(['bakery', 'pastry', 'confectionery', 'ice_cream', 'cafe']);
  const food = new Set(['restaurant', 'fast_food', 'food_court', 'deli', 'cafe']);
  if ((drinks.has(gk) && drinks.has(osmKind)) || (sweet.has(gk) && sweet.has(osmKind)) || (food.has(gk) && food.has(osmKind))) return 1;
  return 0;
}

/**
 * Can the reader read this text — is every letter of it in the writing of one of the phone's
 * languages? (A Japanese reader needs no romanisation of 東京駅; an Arabic-only phone cannot be
 * assumed to read "Thomaskirche".) Told from the script each language is usually written in;
 * the code knows scripts, never a language.
 */
const SCRIPT_LETTERS = { Jpan: /[\p{Script=Han}\p{Script=Hiragana}\p{Script=Katakana}]/u, Hans: /\p{Script=Han}/u, Hant: /\p{Script=Han}/u, Kore: /[\p{Script=Hangul}\p{Script=Han}]/u, Cyrl: /\p{Script=Cyrillic}/u, Arab: /\p{Script=Arabic}/u,
  Hebr: /\p{Script=Hebrew}/u, Grek: /\p{Script=Greek}/u, Deva: /\p{Script=Devanagari}/u, Thai: /\p{Script=Thai}/u };
const scriptMemo = new Map();
function lettersOf(lang) {
  if (scriptMemo.has(lang)) return scriptMemo.get(lang);
  let re = null;
  try {
    const script = new Intl.Locale(lang).maximize().script;
    // A script the table does not list (Latn, Taml, Geor …) is its own Unicode script, by its ISO 15924 code.
    re = script ? SCRIPT_LETTERS[script] || new RegExp(`\\p{Script=${script}}`, 'u') : null;
  } catch { /* not a language code, or a script this browser does not know */ }
  scriptMemo.set(lang, re);
  return re;
}
export function canRead(userLangs, text) {
  const scripts = userLangs.map(lettersOf).filter(Boolean);
  if (!scripts.length) return true; // nothing known about the reader: do not call their own names unreadable
  for (const ch of String(text)) if (/\p{L}/u.test(ch) && !scripts.some((re) => re.test(ch))) return false;
  return true;
}

/**
 * How a place is named on screen (Jim, 2026-11-17: "your language for display but prioritize
 * listing in local language; local stuff should be preferred over nonlocal, but user won't
 * always know local of course").
 *
 * The app speaks the reader's language; a PLACE is listed under its LOCAL name — what is on the
 * sign and what people there say — and the name in the reader's language, when OpenStreetMap
 * has one that differs, stands beside it as the help: "Thomaskirche · St. Thomas Church".
 * Where the local name is in a writing the reader does not use, it still leads, and a readable
 * form ALWAYS stands beside it when OpenStreetMap holds any: the reader's language, else the
 * name written for the world (int_name), a romanisation, the English one. That one is drawn as
 * strongly as the local name (`equal`) — it is the one the reader can say.
 *
 * → { primary: the local name, secondary: the help or null, local, equal: draw both alike }
 */
export function displayNames(place, userLangs = navigator.languages || ['en']) {
  const names = place.names || {};
  const local = place.name || Object.values(names)[0] || null;
  let mine = null;
  for (const l of userLangs) {
    const short = l.split('-')[0];
    const cand = names[l] || names[short] || (short === 'zh' ? names[/-(tw|hk|mo|hant)/i.test(l) ? 'zh-Hant' : 'zh-Hans'] : null);
    if (cand) { mine = cand; break; }
  }
  if (mine === local) mine = null;
  const unreadable = !!local && !canRead(userLangs, local);
  let secondary = mine;
  if (!secondary && unreadable) {
    const roman = Object.entries(names).find(([k]) => /(-Latn|_rm|_pinyin|-Latn-.*)$/i.test(k))?.[1];
    // The first of them the reader can read; failing that the first there is (Latin letters are the most widely read).
    const forms = [names.int, roman, names.en].filter((n) => n && n !== local);
    secondary = forms.find((n) => canRead(userLangs, n)) || forms[0] || null;
  }
  if (!secondary && place.google?.displayName?.text && place.google.displayName.text !== local) secondary = place.google.displayName.text;
  return { primary: local, secondary, local, equal: unreadable && !!secondary };
}

/** The name in one line of plain text (share, a status line): the local name, the help in brackets. */
export function nameLine(place, userLangs) {
  const { primary, secondary } = displayNames(place, userLangs);
  return primary ? (secondary ? `${primary} (${secondary})` : primary) : '';
}

/** Haversine distance in metres. */
export function distanceM(aLat, aLon, bLat, bLon) {
  const R = 6371000;
  const toR = (d) => (d * Math.PI) / 180;
  const dLat = toR(bLat - aLat), dLon = toR(bLon - aLon);
  const h = Math.sin(dLat / 2) ** 2 + Math.cos(toR(aLat)) * Math.cos(toR(bLat)) * Math.sin(dLon / 2) ** 2;
  return 2 * R * Math.asin(Math.sqrt(h));
}

export function fmtDistance(m, units = 'metric') {
  if (m == null || !isFinite(m)) return '';
  if (units === 'imperial') {
    const ft = m * 3.28084;
    if (ft < 1000) return `${Math.round(ft / 10) * 10} ft`;
    const mi = m / 1609.344;
    return mi < 10 ? `${mi.toFixed(1)} mi` : `${Math.round(mi)} mi`;
  }
  if (m < 1000) return `${Math.round(m / 10) * 10} m`;
  return m < 10000 ? `${(m / 1000).toFixed(1)} km` : `${Math.round(m / 1000)} km`;
}

// Words that name a KIND of place, in the languages they are signed in. A name made only
// of these ("Kiosk", "Pizzeria", "Asia Imbiss", "Bäckerei") is one of thousands: searched
// for by name, Google answers with a list. Not complete, and it need not be — a name it
// misses is simply searched for around the spot, as before.
const GENERIC_WORDS = new Set(('restaurant restaurante ristorante restoran cafe caffe cafeteria coffee kaffee kaffeehaus bar pub bistro brasserie imbiss kiosk spati spatkauf '
  + 'backerei backer bakery boulangerie panaderia padaria panetteria pizzeria pizza doner kebab kebap grill bbq asia asian sushi takeaway snack snackbar shop store market markt mini '
  + 'supermarket supermarkt supermercado kantine canteen mensa eis eiscafe gelateria gelato konditorei patisserie pasticceria taverna trattoria osteria cantina comedor taqueria '
  + 'tacos food foods fast burger burgers chicken noodles noodle curry house haus casa chez tea teahouse deli delicatessen diner eatery kitchen kuche cocina cucina cuisine '
  + 'grocery groceries lebensmittel getranke bottle wine wines vino butcher metzgerei fleischerei the and und et y e de der die das la le el il a an am zum zur am im').split(' '));

function plain(text) {
  return String(text).normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase();
}

/**
 * Is this place's name too common to find it by? No name at all, or every word of it a
 * kind-of-place word, the place's own type or one of its cuisines.
 */
export function isGenericName(place) {
  if (!place.name) return true;
  const own = new Set([place.kind, ...(place.cuisines || [])].filter(Boolean).flatMap((v) => plain(v).split(/[^\p{L}\p{N}]+/u)));
  const words = plain(place.name).split(/[^\p{L}\p{N}]+/u).filter(Boolean);
  if (!words.length) return true;
  return words.every((w) => GENERIC_WORDS.has(w) || own.has(w) || /^\d+$/.test(w));
}

/** The street address OSM holds, as one line; '' without a street. `exact` = it has a house number. */
export function streetAddress(place) {
  const t = place.tags || {};
  const street = [t['addr:street'], t['addr:housenumber']].filter(Boolean).join(' ');
  const town = [t['addr:postcode'], t['addr:city'] || t['addr:suburb']].filter(Boolean).join(' ');
  return { line: [street, town].filter(Boolean).join(', '), street, exact: !!(t['addr:street'] && t['addr:housenumber']) };
}

const coord = (n) => n.toFixed(6);

/**
 * The Google Maps hand-off (free, no key, nothing asked of Google until it is tapped).
 * Returns { url, how }, the most exact form the place's facts allow:
 *
 *   'id'      Google's own id is known → the documented Maps URL with query_place_id:
 *             that place's card, exactly.
 *   'near'    a name worth searching (distinctive, or with a house-number address) →
 *             the name and address, looked for AT the spot (…/search/<text>/@lat,lng,18z).
 *   'pin'     a generic or missing name with no house number → the documented Maps URL
 *             with query=<lat>,<lng>: a pin on the exact spot. Searching "Kiosk" here
 *             gave a list of kiosks; the pin is never the wrong place.
 */
export function mapsHandoff(place) {
  const at = `${coord(place.lat)},${coord(place.lon)}`;
  if (place.google?.id) return { how: 'id', url: `https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(place.name || at)}&query_place_id=${encodeURIComponent(place.google.id)}` };
  const addr = streetAddress(place);
  if (!place.name || (isGenericName(place) && !addr.exact)) return { how: 'pin', url: `https://www.google.com/maps/search/?api=1&query=${at}` };
  const label = [place.name, addr.street, (place.tags || {})['addr:city'] || (place.tags || {})['addr:suburb']].filter(Boolean).join(', ');
  return { how: 'near', url: `https://www.google.com/maps/search/${encodeURIComponent(label).replace(/%20/g, '+')}/@${at},18z` };
}

export function googleMapsUrl(place) { return mapsHandoff(place).url; }

/**
 * The same spot for ANY map app (the phone's chooser): geo:lat,lng?q=lat,lng(Label).
 * The coordinates carry the place; the label is only what the pin is called.
 */
export function geoUri(place) {
  const at = `${coord(place.lat)},${coord(place.lon)}`;
  const label = (place.name || KINDS[place.kind] || '').replace(/[()]/g, ' ').trim();
  return `geo:${at}?q=${at}${label ? `(${encodeURIComponent(label)})` : ''}`;
}

export function osmUrl(place) {
  if (!place.osm) return null;
  return `https://www.openstreetmap.org/${place.osm.type}/${place.osm.id}`;
}
