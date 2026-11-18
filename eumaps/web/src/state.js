// Everything that matters lives in the URL hash, so a tab that comes back from
// Google Maps lands exactly where it left: query, chip overrides, map view,
// filters, sort, the open place, and the list's scroll position.
//
//   #q=pizza,late night&m=any  (several comma-separated terms; m=any = match any, default all)
//   #q=pho&c=cuisine:thai=1,vibe:late_night=0&v=51.3400,12.3750,15.2&f=open,veg,k:cafe&s=nearest&p=osm:n123&sc=840
//   f=…,arrive,w:10  = open when I arrive, within 10 minutes (route.js)
//   f=…,of:60        = open for another hour (from now; with `arrive`, from when you get there)
//   f=…,g:ab12       = one of your own categories (Filters › Your categories)

import { weightToDots, dotsToWeight } from './search.js';

const FILTER_FLAGS = { open: 'openNow', arrive: 'openArrive', indie: 'independent', outdoor: 'outdoor', takeaway: 'takeaway', delivery: 'delivery', local: 'localFood' };
/** "Within N min" (f=w:10): the choices the list's header offers. */
export const WITHIN_CHOICES = [5, 10, 15, 20, 30];
/** "Open for N min more" (f=of:60). */
export const OPEN_FOR_CHOICES = [30, 60, 120];
const DIET_FLAGS = { veg: 'vegetarian', vegan: 'vegan', halal: 'halal', kosher: 'kosher', gf: 'gluten_free' };

export function readState() { return parseState(location.hash); }

/**
 * A URL hash as state. `start=cold` marks a fresh start of the app (eumaps for Android
 * adds it to the URL it remembered): the map returns to where it was and NOTHING else
 * comes back — no query, no chips, no filters, no open place. A search is something a
 * person makes, never something the app opens with.
 */
export function parseState(hash) {
  const h = hash.startsWith('#') ? hash.slice(1) : hash;
  let p = new URLSearchParams(h);
  if (p.get('start') === 'cold') { const v = p.get('v'); p = new URLSearchParams(); if (v) p.set('v', v); }
  const state = {
    query: p.get('q') || '',
    chipOverrides: {},
    view: null,
    filters: { openNow: false, diets: [], independent: false, outdoor: false, takeaway: false, delivery: false, localFood: false, kinds: [], withinMin: 0, openArrive: false, openFor: 0, cats: [] },
    match: p.get('m') === 'any' ? 'any' : 'all',
    sort: p.get('s') || 'evidence',
    place: p.get('p') || null,
    scroll: p.get('sc') ? +p.get('sc') : 0,
    // r=bar=it — a word read in a language picked by hand (it means different things in two)
    readings: {},
  };
  for (const part of (p.get('r') || '').split(';')) { const i = part.lastIndexOf('='); if (i > 0) state.readings[part.slice(0, i)] = part.slice(i + 1); }
  if (p.get('c')) {
    for (const part of p.get('c').split(',')) {
      const i = part.lastIndexOf('=');
      if (i < 0) continue;
      state.chipOverrides[part.slice(0, i)] = dotsToWeight(+part.slice(i + 1));
    }
  }
  if (p.get('v')) {
    const [lat, lon, zoom] = p.get('v').split(',').map(Number);
    if (isFinite(lat) && isFinite(lon)) state.view = { lat, lon, zoom: isFinite(zoom) ? zoom : 15 };
  }
  if (p.get('f')) {
    for (const flag of p.get('f').split(',')) {
      if (FILTER_FLAGS[flag]) state.filters[FILTER_FLAGS[flag]] = true;
      else if (DIET_FLAGS[flag]) state.filters.diets.push(DIET_FLAGS[flag]);
      else if (flag.startsWith('k:')) state.filters.kinds.push(flag.slice(2));
      else if (flag.startsWith('w:') && WITHIN_CHOICES.includes(+flag.slice(2))) state.filters.withinMin = +flag.slice(2);
      else if (flag.startsWith('of:') && OPEN_FOR_CHOICES.includes(+flag.slice(3))) state.filters.openFor = +flag.slice(3);
      else if (flag.startsWith('g:') && flag.length > 2) state.filters.cats.push(flag.slice(2));
    }
  }
  return state;
}

export function encodeState(state) {
  const p = new URLSearchParams();
  if (state.query) p.set('q', state.query);
  if (state.match === 'any') p.set('m', 'any');
  const c = Object.entries(state.chipOverrides || {}).map(([k, w]) => `${k}=${weightToDots(w)}`);
  if (c.length) p.set('c', c.join(','));
  if (state.view) p.set('v', `${state.view.lat.toFixed(5)},${state.view.lon.toFixed(5)},${state.view.zoom.toFixed(2)}`);
  const f = [];
  for (const [flag, key] of Object.entries(FILTER_FLAGS)) if (state.filters?.[key]) f.push(flag);
  for (const [flag, diet] of Object.entries(DIET_FLAGS)) if (state.filters?.diets?.includes(diet)) f.push(flag);
  for (const k of state.filters?.kinds || []) f.push(`k:${k}`);
  if (state.filters?.withinMin) f.push(`w:${state.filters.withinMin}`);
  if (state.filters?.openFor) f.push(`of:${state.filters.openFor}`);
  for (const g of state.filters?.cats || []) f.push(`g:${g}`);
  if (f.length) p.set('f', f.join(','));
  const r = Object.entries(state.readings || {}).map(([k, v]) => `${k}=${v}`);
  if (r.length) p.set('r', r.join(';'));
  if (state.sort && state.sort !== 'evidence') p.set('s', state.sort);
  if (state.place) p.set('p', state.place);
  if (state.scroll) p.set('sc', String(Math.round(state.scroll)));
  // URLSearchParams escapes ':' and ',' — undo that so links stay readable.
  return p.toString().replace(/%3A/g, ':').replace(/%2C/g, ',').replace(/%3D/g, '=');
}

let lastWritten = null;
/** The URL changed under us (Back): what was last written no longer describes it. */
export function forgetWritten() { lastWritten = null; }
export function writeState(state, { push = false } = {}) {
  const enc = encodeState(state);
  if (enc === lastWritten) return;
  lastWritten = enc;
  const url = enc ? `#${enc}` : location.pathname + location.search;
  if (push) history.pushState(null, '', url);
  else history.replaceState(null, '', url);
  // eumaps for Android keeps the latest state itself, so even an app the system
  // ended without warning reopens exactly here.
  try { window.EumapsAndroid?.remember?.(location.href); } catch { /* not in the app */ }
}
