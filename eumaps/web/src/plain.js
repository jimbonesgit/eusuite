// The plain words and small rules behind the usability pass of 2026-11-22 (the family's six
// recurring faults: a thing that did not happen says so; nothing narrows the list unseen; every
// act has a visible door). Pure functions — no DOM, no map — so tests/usability.test.js can pin them.

/** The filters as state.js holds them, all off. */
export function clearedFilters() {
  return { openNow: false, diets: [], independent: false, outdoor: false, takeaway: false, delivery: false, localFood: false, kinds: [], withinMin: 0, openArrive: false, openFor: 0, cats: [] };
}

const FLAG_WORDS = { localFood: 'Local food', independent: 'Independent', outdoor: 'Outdoor seating', takeaway: 'Takeaway', delivery: 'Delivery' };
const DIET_WORDS = { vegetarian: 'Vegetarian', vegan: 'Vegan', halal: 'Halal', kosher: 'Kosher', gluten_free: 'Gluten-free' };
const hours = (min) => (min >= 60 ? `${min / 60} h` : `${min} min`);

/**
 * Every filter that is on, by the name its control carries — in the order a person meets them
 * (the header's pills, then the Filters sheet). kindName(id) / catName(id) name a kind of place
 * and one of the person's own categories (null = no longer exists: passed over).
 */
export function filterNames(filters = {}, { kindName = (k) => k, catName = (id) => id } = {}) {
  const out = [];
  if (filters.openNow) out.push('Open now');
  if (filters.openArrive) out.push(filters.openFor ? `Open ${hours(filters.openFor)} after arrival` : 'Open on arrival');
  else if (filters.openFor) out.push(`Open ${hours(filters.openFor)} more`);
  if (filters.withinMin) out.push(`Within ${filters.withinMin} min`);
  for (const [k, w] of Object.entries(FLAG_WORDS)) if (filters[k]) out.push(w);
  for (const d of filters.diets || []) out.push(DIET_WORDS[d] || d.replace(/_/g, ' '));
  for (const k of filters.kinds || []) { const n = kindName(k); if (n) out.push(n); }
  for (const c of filters.cats || []) { const n = catName(c); if (n) out.push(n); }
  return out;
}

/**
 * What the list says while any filter is on: how many of the places here pass, and which filters.
 * "0 of 84 places pass your filters: Open now, Vegetarian" — or, when nothing is thinned (or the
 * total is not known), just which are on. '' with no filter on.
 */
export function filterLine({ shown = 0, total = null, names = [] } = {}) {
  if (!names.length) return '';
  const list = names.join(', ');
  if (total == null || total <= shown) return `Filter${names.length === 1 ? '' : 's'} on: ${list}`;
  return `${shown} of ${total} place${total === 1 ? '' : 's'} pass${shown === 1 ? 'es' : ''} your filter${names.length === 1 ? '' : 's'}: ${list}`;
}

/**
 * A tap on a suggestion chip switches it off or on — nothing else (the weight has its own control
 * on the chip). `weight` = what the chip weighs now. Returns 0 (off) or null (on again, at the
 * weight the search gave it: its override is dropped).
 */
export function chipTap(weight) { return weight > 0 ? 0 : null; }

/**
 * BACK, one step: what is closed first. Over the app: a question, then a sheet or menu. Then what a
 * person built up, newest first: following a route → the route drawn → the place card (its details,
 * then the card) → the search → leave ('' = nothing here to close: the caller steps back or leaves).
 * s: { ask, modal, nav, route, cardFull, card, query, history } — `history`: earlier searches can
 * be stepped back through by the browser / the app itself, so the words are not simply cleared.
 */
export function backStep(s = {}) {
  if (s.ask) return 'ask';
  if (s.modal) return 'modal';
  if (s.nav) return 'nav';
  if (s.route) return 'route';
  if (s.card) return s.cardFull ? 'card-less' : 'card';
  if (s.query && !s.history) return 'search';
  return '';
}

/**
 * A navigation link another app hands over — `google.navigation:q=51.34,12.37&mode=w`,
 * `google.navigation:q=Karl-Liebknecht-Straße+10,+Leipzig` — as a destination:
 * { lat, lon, name, mode } for a point, { q, mode } for words to look up, null for anything else.
 * mode: 'walk' | 'bike' | 'drive' | '' (as the link says; '' = not said). Nothing is looked up here.
 */
export function parseNavLink(uri) {
  const m = /^google\.navigation:(?:\/*\??)(.*)$/i.exec(String(uri || '').trim());
  if (!m) return null;
  const params = {};
  for (const part of m[1].split('&')) {
    const i = part.indexOf('=');
    if (i <= 0) continue;
    let v = part.slice(i + 1).replace(/\+/g, ' ');
    try { v = decodeURIComponent(v); } catch { /* a stray %: as it stands */ }
    params[part.slice(0, i).toLowerCase()] = v.trim();
  }
  const mode = { w: 'walk', b: 'bike', d: 'drive', l: 'drive' }[(params.mode || '').toLowerCase()] || '';
  const q = params.q || params.ll || '';
  const pt = /^(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)(?:\s*\((.*)\))?$/.exec(q);
  if (pt) {
    const lat = +pt[1], lon = +pt[2];
    if (lat >= -90 && lat <= 90 && lon >= -180 && lon <= 180 && !(lat === 0 && lon === 0)) return { lat, lon, name: (pt[3] || '').trim(), mode };
    return null;
  }
  return q ? { q, mode } : null;
}

/** Where a way starts, said so a stranger knows whether it is where they stand. */
export function fromWords(originName = '') {
  if (originName === 'you' || originName === 'Where you are') return 'where you are';
  if (!originName || originName === 'the middle of the searched area') return 'the middle of the map (eumaps does not know where you are)';
  return originName;
}
