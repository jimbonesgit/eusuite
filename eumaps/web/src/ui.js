// DOM rendering. No framework: small functions that build elements. Every
// piece of text a person might want is selectable (the rows are plain text;
// the sheet is a text surface), and the plain case stays plain — richer
// things sit behind one "More".

import { KINDS, DIETS, displayNames, fmtDistance, mapsHandoff, geoUri, streetAddress, osmUrl } from './places.js';
import { fmtMinutes, weekHours } from './hours.js';
import { weightDots, weightToDots, dotsToWeight, openRank } from './search.js';
import { kindColor, categoryOfKind, coreColor, FILL, OPEN_STATES, RING_PX } from './markers.js';
import { BASE_MAPS, OVERLAYS, LAYER_STRINGS } from './layers.js';
import { ROUTE, MODES, fmtTravel, toMinutes, journeyLine, directionsUrl, hostOf, serviceUrl, liveServer, TRANSITOUS_CONTACT } from './route.js';
import { renderTransitPlan, lineColor, lineLabel, lineText, alertList, feedWords } from './transit/view.js';
import { cityState, newerIn, dayWords as shelfDay, sizeWords, isKept, inBox, TIMETABLES } from './transit/shelf.js';
import { HOSTED_LAYER } from './foodlayer.js';
import { chipTap, fullDate } from './plain.js';

export function el(tag, attrs = {}, ...children) {
  const n = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (v === null || v === undefined || v === false) continue;
    if (k === 'class') n.className = v;
    else if (k === 'html') n.innerHTML = v;
    else if (k.startsWith('on') && typeof v === 'function') n.addEventListener(k.slice(2).toLowerCase(), v);
    else if (k === 'dataset') Object.assign(n.dataset, v);
    else if (v === true) n.setAttribute(k, '');
    else n.setAttribute(k, v);
  }
  for (const c of children.flat()) if (c !== null && c !== undefined && c !== false) n.append(c.nodeType ? c : document.createTextNode(String(c)));
  return n;
}

// ── icons ─────────────────────────────────────────────────────────────────
// THE FAMILY'S ICONS (docs/FAMILY_UI.md): one icon per meaning, the Material
// Outlined shapes eumeter uses, drawn inline on the 24-unit grid in the
// button's own colour. Never a text glyph (✕, ◎) standing in for an icon.
const ICONS = {
  layers: 'M11.99,18.54l-7.37,-5.73L3,14.07l9,7 9,-7 -1.63,-1.27 -7.38,5.74zM12,16l7.36,-5.73L21,9l-9,-7 -9,7 1.63,1.27L12,16zM12,4.53L17.74,9 12,13.47 6.26,9 12,4.53z',
  close: 'M19,6.41L17.59,5 12,10.59 6.41,5 5,6.41 10.59,12 5,17.59 6.41,19 12,13.41 17.59,19 19,17.59 13.41,12z',
  share: 'M18,16.08c-0.76,0 -1.44,0.3 -1.96,0.77L8.91,12.7c0.05,-0.23 0.09,-0.46 0.09,-0.7s-0.04,-0.47 -0.09,-0.7l7.05,-4.11c0.54,0.5 1.25,0.81 2.04,0.81 1.66,0 3,-1.34 3,-3s-1.34,-3 -3,-3 -3,1.34 -3,3c0,0.24 0.04,0.47 0.09,0.7L8.04,9.81C7.5,9.31 6.79,9 6,9c-1.66,0 -3,1.34 -3,3s1.34,3 3,3c0.79,0 1.5,-0.31 2.04,-0.81l7.12,4.16c-0.05,0.21 -0.08,0.43 -0.08,0.65 0,1.61 1.31,2.92 2.92,2.92s2.92,-1.31 2.92,-2.92c0,-1.61 -1.31,-2.92 -2.92,-2.92zM18,4c0.55,0 1,0.45 1,1s-0.45,1 -1,1 -1,-0.45 -1,-1 0.45,-1 1,-1zM6,13c-0.55,0 -1,-0.45 -1,-1s0.45,-1 1,-1 1,0.45 1,1 -0.45,1 -1,1zM18,20.02c-0.55,0 -1,-0.45 -1,-1s0.45,-1 1,-1 1,0.45 1,1 -0.45,1 -1,1z',
  openInNew: 'M19,19H5V5h7V3H5c-1.11,0 -2,0.9 -2,2v14c0,1.1 0.89,2 2,2h14c1.1,0 2,-0.9 2,-2v-7h-2v7zM14,3v2h3.59l-9.83,9.83 1.41,1.41L19,6.41V10h2V3h-7z',
  down: 'M7.41,8.59L12,13.17l4.59,-4.58L18,10l-6,6 -6,-6z',
  next: 'M10,6L8.59,7.41 13.17,12l-4.58,4.59L10,18l6,-6z',
  up: 'M7.41,15.41L12,10.83l4.59,4.58L18,14l-6,-6 -6,6z',
  // Getting there: one icon per way of going (Material Outlined: DirectionsWalk, DirectionsBike, DirectionsTransit).
  walk: 'M13.5,5.5c1.1,0 2,-0.9 2,-2s-0.9,-2 -2,-2 -2,0.9 -2,2 0.9,2 2,2zM9.8,8.9L7,23h2.1l1.8,-8 2.1,2v6h2v-7.5l-2.1,-2 0.6,-3C14.8,12 16.8,13 19,13v-2c-1.9,0 -3.5,-1 -4.3,-2.4l-1,-1.6c-0.4,-0.6 -1,-1 -1.7,-1 -0.3,0 -0.5,0.1 -0.8,0.1L6,8.3V13h2V9.6l1.8,-0.7',
  bike: 'M15.5,5.5c1.1,0 2,-0.9 2,-2s-0.9,-2 -2,-2 -2,0.9 -2,2 0.9,2 2,2zM5,12c-2.8,0 -5,2.2 -5,5s2.2,5 5,5 5,-2.2 5,-5 -2.2,-5 -5,-5zM5,20.5c-1.9,0 -3.5,-1.6 -3.5,-3.5s1.6,-3.5 3.5,-3.5 3.5,1.6 3.5,3.5 -1.6,3.5 -3.5,3.5zM10.8,10.5l2.4,-2.4 0.8,0.8c1.3,1.3 3,2.1 5.1,2.1V9c-1.5,0 -2.7,-0.6 -3.6,-1.5l-1.9,-1.9c-0.5,-0.4 -1,-0.6 -1.6,-0.6s-1.1,0.2 -1.4,0.6L7.8,8.4c-0.4,0.4 -0.6,0.9 -0.6,1.4 0,0.6 0.2,1.1 0.6,1.4L11,14v5h2v-6.2l-2.2,-2.3zM19,12c-2.8,0 -5,2.2 -5,5s2.2,5 5,5 5,-2.2 5,-5 -2.2,-5 -5,-5zM19,20.5c-1.9,0 -3.5,-1.6 -3.5,-3.5s1.6,-3.5 3.5,-3.5 3.5,1.6 3.5,3.5 -1.6,3.5 -3.5,3.5z',
  transit: 'M12,2c-4,0 -8,0.5 -8,4v9.5C4,17.43 5.57,19 7.5,19L6,20.5v0.5h2l2,-2h4l2,2h2v-0.5L16.5,19c1.93,0 3.5,-1.57 3.5,-3.5V6c0,-3.5 -3.58,-4 -8,-4zM12,4c3.71,0 5.13,0.46 5.67,1H6.43c0.6,-0.52 2.05,-1 5.57,-1zM6,7h5v3H6V7zM18,15.5c0,0.83 -0.67,1.5 -1.5,1.5h-9C6.67,17 6,16.33 6,15.5V12h12v3.5zM18,10h-5V7h5v3zM8.5,12.5a1.5,1.5 0 1,0 0,3a1.5,1.5 0 1,0 0,-3zM15.5,12.5a1.5,1.5 0 1,0 0,3a1.5,1.5 0 1,0 0,-3z',
  // Material Outlined Copyright: the map's credits.
  copyright: 'M10.08,10.86c0.05,-0.33 0.16,-0.62 0.3,-0.87s0.34,-0.46 0.59,-0.62c0.24,-0.15 0.54,-0.22 0.91,-0.23 0.23,0.01 0.44,0.05 0.63,0.13 0.2,0.09 0.38,0.21 0.52,0.36s0.25,0.33 0.34,0.53 0.13,0.42 0.14,0.64h1.79c-0.02,-0.47 -0.11,-0.9 -0.28,-1.29s-0.4,-0.73 -0.7,-1.01 -0.66,-0.5 -1.08,-0.66 -0.88,-0.23 -1.39,-0.23c-0.65,0 -1.22,0.11 -1.7,0.34s-0.88,0.53 -1.2,0.92 -0.56,0.84 -0.71,1.36S8,11.29 8,11.87v0.27c0,0.58 0.08,1.12 0.23,1.64s0.39,0.97 0.71,1.35 0.72,0.69 1.2,0.91 1.05,0.34 1.7,0.34c0.47,0 0.91,-0.08 1.32,-0.23s0.77,-0.36 1.08,-0.63 0.56,-0.58 0.74,-0.94 0.29,-0.74 0.3,-1.15h-1.79c-0.01,0.21 -0.06,0.4 -0.15,0.58s-0.21,0.33 -0.36,0.46 -0.32,0.23 -0.52,0.3c-0.19,0.07 -0.39,0.09 -0.6,0.1 -0.36,-0.01 -0.66,-0.08 -0.89,-0.23 -0.25,-0.16 -0.45,-0.37 -0.59,-0.62s-0.25,-0.55 -0.3,-0.88 -0.08,-0.67 -0.08,-1v-0.27c0,-0.35 0.03,-0.68 0.08,-1.01zM12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM12,20c-4.41,0 -8,-3.59 -8,-8s3.59,-8 8,-8 8,3.59 8,8 -3.59,8 -8,8z',
  // The card's strip (2026-11-22): call, website, save — and the car of the Google Maps hand-off for driving.
  call: 'M20.01,15.38c-1.23,0 -2.42,-0.2 -3.53,-0.56c-0.35,-0.12 -0.74,-0.03 -1.01,0.24l-1.57,1.97c-2.83,-1.35 -5.48,-3.9 -6.89,-6.83l1.95,-1.66c0.27,-0.28 0.35,-0.67 0.24,-1.02c-0.37,-1.11 -0.56,-2.3 -0.56,-3.53c0,-0.54 -0.45,-0.99 -0.99,-0.99H4.19C3.65,3 3,3.24 3,3.99C3,13.28 10.73,21 20.01,21c0.71,0 0.99,-0.63 0.99,-1.18v-3.45c0,-0.54 -0.45,-0.99 -0.99,-0.99z',
  web: 'M11.99,2C6.47,2 2,6.48 2,12s4.47,10 9.99,10C17.52,22 22,17.52 22,12S17.52,2 11.99,2zM18.92,8h-2.95c-0.32,-1.25 -0.78,-2.45 -1.38,-3.56 1.84,0.63 3.37,1.91 4.33,3.56zM12,4.04c0.83,1.2 1.48,2.53 1.91,3.96h-3.82c0.43,-1.43 1.08,-2.76 1.91,-3.96zM4.26,14C4.1,13.36 4,12.69 4,12s0.1,-1.36 0.26,-2h3.38c-0.08,0.66 -0.14,1.32 -0.14,2 0,0.68 0.06,1.34 0.14,2H4.26zM5.08,16h2.95c0.32,1.25 0.78,2.45 1.38,3.56 -1.84,-0.63 -3.37,-1.9 -4.33,-3.56zM8.03,8H5.08c0.96,-1.66 2.49,-2.93 4.33,-3.56C8.81,5.55 8.35,6.75 8.03,8zM12,19.96c-0.83,-1.2 -1.48,-2.53 -1.91,-3.96h3.82c-0.43,1.43 -1.08,2.76 -1.91,3.96zM14.34,14H9.66c-0.09,-0.66 -0.16,-1.32 -0.16,-2 0,-0.68 0.07,-1.35 0.16,-2h4.68c0.09,0.65 0.16,1.32 0.16,2 0,0.68 -0.07,1.34 -0.16,2zM14.59,19.56c0.6,-1.11 1.06,-2.31 1.38,-3.56h2.95c-0.96,1.65 -2.49,2.93 -4.33,3.56zM16.36,14c0.08,-0.66 0.14,-1.32 0.14,-2 0,-0.68 -0.06,-1.34 -0.14,-2h3.38c0.16,0.64 0.26,1.31 0.26,2s-0.1,1.36 -0.26,2h-3.38z',
  star: 'M12,17.27L18.18,21l-1.64,-7.03L22,9.24l-7.19,-0.61L12,2 9.19,8.63 2,9.24l5.46,4.73L5.82,21z',
  starOutline: 'M22,9.24l-7.19,-0.62L12,2 9.19,8.63 2,9.24l5.46,4.73L5.82,21 12,17.27 18.18,21l-1.63,-7.03L22,9.24zM12,15.4l-3.76,2.27 1,-4.28 -3.32,-2.88 4.38,-0.38L12,6.1l1.71,4.04 4.38,0.38 -3.32,2.88 1,4.28L12,15.4z',
  car: 'M18.92,6.01C18.72,5.42 18.16,5 17.5,5h-11c-0.66,0 -1.21,0.42 -1.42,1.01L3,12v8c0,0.55 0.45,1 1,1h1c0.55,0 1,-0.45 1,-1v-1h12v1c0,0.55 0.45,1 1,1h1c0.55,0 1,-0.45 1,-1v-8l-2.08,-5.99zM6.5,16c-0.83,0 -1.5,-0.67 -1.5,-1.5S5.67,13 6.5,13s1.5,0.67 1.5,1.5S7.33,16 6.5,16zM17.5,16c-0.83,0 -1.5,-0.67 -1.5,-1.5s0.67,-1.5 1.5,-1.5 1.5,0.67 1.5,1.5 -0.67,1.5 -1.5,1.5zM5,11l1.5,-4.5h11L19,11H5z',
  locate: 'M12,8c-2.21,0 -4,1.79 -4,4s1.79,4 4,4 4,-1.79 4,-4 -1.79,-4 -4,-4zM20.94,11c-0.46,-4.17 -3.77,-7.48 -7.94,-7.94L13,1h-2v2.06C6.83,3.52 3.52,6.83 3.06,11L1,11v2h2.06c0.46,4.17 3.77,7.48 7.94,7.94L11,23h2v-2.06c4.17,-0.46 7.48,-3.77 7.94,-7.94L23,13v-2h-2.06zM12,19c-3.87,0 -7,-3.13 -7,-7s3.13,-7 7,-7 7,3.13 7,7 -3.13,7 -7,7z',
};
export function icon(name) {
  const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
  svg.setAttribute('class', 'ic'); svg.setAttribute('viewBox', '0 0 24 24'); svg.setAttribute('width', '24'); svg.setAttribute('height', '24'); svg.setAttribute('aria-hidden', 'true');
  const path = document.createElementNS('http://www.w3.org/2000/svg', 'path');
  path.setAttribute('fill', 'currentColor'); path.setAttribute('d', ICONS[name]);
  svg.append(path);
  return svg;
}

// What the list and the card say in the reader's language, and the word on the sign where the
// map is — handed in by main.js from the knowledge layer (ui.js holds no knowledge itself).
const EN = { usually: 'usually', sometimes: 'sometimes', what_for: 'what it is for', likely: 'likely', on_signs: 'on signs here', read_as: 'read as {language}', in_language: 'in {language}' };
let say = (id, vars = {}) => (EN[id] || id).replace(/\{(\w+)\}/g, (m, k) => vars[k] ?? m);
let signWords = () => [];
let languageName = (l) => l;
/** strings(id, vars) → the sentence; signs(place) → [{ lang, text }]; language(code) → its name for this reader. */
let readerLangs = () => (typeof navigator === 'undefined' ? ['en'] : navigator.languages?.length ? navigator.languages : [navigator.language || 'en']);
export function setLanguage({ strings, signs, language, langs } = {}) {
  if (langs) readerLangs = langs; // () → the reader's languages, first choice first (places are NAMED by them: places.js displayNames)
  if (strings) say = strings;
  if (signs) signWords = signs;
  if (language) languageName = language;
}

/** A piece of text in whatever direction its own letters run, inside a line that runs the other way (a Hebrew name in an English row). */
/** The day a kept area was kept, in full on this device's calendar: "2026/11/23". */
function keptDay(ms) { const d = new Date(ms); return fullDate(d.getFullYear(), d.getMonth() + 1, d.getDate()); }
function bdi(text, cls = null) { return el('bdi', cls ? { class: cls } : {}, text); }

/**
 * A place's name, the same in a row, the strip, the card and a "Go there" row: the LOCAL name
 * first, the help for the reader beside it (places.js displayNames) — each isolated, so a name
 * in another direction keeps its place in the line. The help is quieter, except beside a name
 * the reader cannot read: then both are drawn alike.
 */
function nameNodes(place, fallback = null) {
  const { primary, secondary, equal } = displayNames(place, readerLangs());
  return [primary || fallback ? bdi(primary || fallback) : el('i', {}, 'unnamed'), secondary ? el('span', { class: `alt${equal ? ' is-equal' : ''}` }, bdi(secondary)) : null];
}

/** The word on the sign for this kind of place where the map is ("Apotheke", "薬局") — one line, cut short rather than wrapped. */
function signSpans(p) {
  return signWords(p).map((s) => el('span', { class: 'sign', lang: s.lang, title: `${say('on_signs')} (${languageName(s.lang)})` }, bdi(s.text)));
}

/**
 * THE DOT OF A KIND OF PLACE, as the map draws it (markers.js: one colour per kind, everywhere): beside a
 * row, on a chip, in the filters, on the card, in the legend. `state` = open | unknown | closed fills it
 * as on the map; without one it is simply the kind's colour.
 */
export function dot({ color, fill = 1, radius = 5, opacity = 1, glow = false, ring = null, cls = '' }) {
  const shadow = [fill < 1 ? `inset 0 0 0 ${RING_PX}px ${color}` : '', glow ? `0 0 7px 3px ${color}77` : ''].filter(Boolean).join(',');
  return el('span', { class: `dot ${cls}`.trim(), 'aria-hidden': 'true', style: `width:${radius * 2}px;height:${radius * 2}px;background:${coreColor(color, fill)};opacity:${opacity}${shadow ? `;box-shadow:${shadow}` : ''}${ring ? `;outline:${ring.width}px solid ${ring.color};outline-offset:${ring.gap}px` : ''}` });
}
export function kindDot(kind, state = 'open') { const d = dot({ color: kindColor(kind), fill: FILL[state] ?? FILL.unknown, cls: 'kind-dot' }); d.dataset.cat = categoryOfKind(kind); return d; }
/** A result's own dot: its kind's colour, filled by whether it is open now. */
function resultDot(r) { return kindDot(r.place.kind, OPEN_STATES[openRank(r)]); }

/**
 * Words that mean different things in two languages: which reading the search took, and the
 * other one tap away. readings: [{ phrase, lang, others: [{ lang, labels }] }]; onPick(phrase, lang).
 */
export function renderReadings(container, readings = [], { onPick } = {}) {
  container.replaceChildren();
  container.hidden = !readings.length;
  for (const r of readings) {
    container.append(el('div', { class: 'reading', dataset: { phrase: r.phrase, lang: r.lang || '' } },
      el('span', { class: 'reading-word' }, '“', bdi(r.phrase), '” '),
      el('span', { class: 'reading-how' }, r.lang ? say('read_as', { language: languageName(r.lang) }) : ''),
      ...r.others.map((o) => el('button', { type: 'button', class: 'reading-other', dataset: { lang: o.lang }, title: `${say('read_as', { language: languageName(o.lang) })}`, onClick: () => onPick?.(r.phrase, o.lang) },
        `${say('in_language', { language: languageName(o.lang) })}: `, bdi(o.labels.join(', ')))),
    ));
  }
}

/** What a place is, in words: its kind, then what a catch-all kind actually is ("Shop · tailor"), then its cuisines. */
export function kindWords(p, cuisines = 3) {
  const kind = p.kind === 'named_place' ? p.label || KINDS[p.kind] : KINDS[p.kind] || p.label || p.kind;
  return [kind, p.detail, ...(p.cuisines || []).slice(0, cuisines).map((c) => c.replace(/_/g, ' '))].filter(Boolean).join(' · ');
}

// ── kinds before a search ─────────────────────────────────────────────────
/**
 * The row under the search box while nothing is searched: FOOD first — a few kinds people
 * want most — then one "More kinds" for everything that is not food. A tap on a chip is a search.
 * ONE LOOK, ONE BEHAVIOUR (Jim, 2026-11-22: "Saved" was an amber-edged chip among the chips, read
 * as a filter switched on, and opened a list instead): what OPENS something — the saved places, the
 * sheet of more kinds — is a DOOR: plain words with a › after them, no chip around it, set apart
 * from the chips by a rule. Only what searches is a chip.
 * food: [{ kind, label }]
 */
export function renderQuickKinds(container, { food = [], onPick, onMore, onSaved = null }) {
  container.replaceChildren();
  container.hidden = false;
  // The door to the saved places, on the main screen (2026-11-22): always there; with none saved yet its sheet says how to save one.
  const door = (cls, act, label, onClick, lead = null, title = '') => el('button', { type: 'button', class: `door ${cls}`, dataset: { act }, 'aria-haspopup': 'dialog', ...(title ? { title } : {}), onClick }, lead, el('span', { class: 'label' }, label), icon('next'));
  if (onSaved) container.append(door('saved-door', 'saved-door', 'Saved', onSaved, icon('star'), 'Your saved places: opens the list'), el('span', { class: 'tool-rule', 'aria-hidden': 'true' }));
  for (const f of food) container.append(el('button', { type: 'button', class: 'chip quick', dataset: { kind: f.kind }, onClick: () => onPick(f) }, kindDot(f.kind), el('span', { class: 'label' }, f.label)));
  container.append(el('span', { class: 'tool-rule', 'aria-hidden': 'true' }), door('more-kinds', 'more-kinds', 'More kinds', onMore));
}

/**
 * The sheet behind "More kinds": every kind of place that is not food, in groups ordered by
 * how often people need them (kinds.json) — and, in `teach` mode, the same list as the
 * answer to "what is this word?".
 * groups: [{ label, kinds: [{ id, label }] }]
 */
export function renderKindsSheet(container, { groups, onPick, onClose, title = 'More kinds', note = '', saved = null, actions = [] }) {
  container.replaceChildren(
    el('div', { class: 'grab', 'aria-hidden': 'true' }),
    el('div', { class: 'sheet-head' }, el('h2', {}, title), el('button', { type: 'button', class: 'icon-btn ghost', 'aria-label': 'Close', title: 'Close', onClick: onClose }, icon('close'))),
    el('div', { class: 'sheet-body' },
      note ? el('p', { class: 'note' }, note) : null,
      ...(saved ? saved.map((p) => el('div', { class: 'kept-row', dataset: { saved: p.key } },
        el('button', { type: 'button', class: 'btn text saved-go', title: 'Go there', onClick: () => p.onGo() }, p.name),
        el('span', { class: 'kept-name' }, p.what),
        el('button', { type: 'button', class: 'btn text small', onClick: () => p.onRemove() }, 'Remove'))) : []),
      ...(actions.length ? [el('div', { class: 'card-more-actions' }, ...actions.map((a) => el('button', { type: 'button', class: 'btn text small', dataset: { act: a.act }, onClick: () => a.onClick() }, a.label)))] : []),
      ...(groups || []).flatMap((g) => [
        el('h3', {}, g.label),
        el('div', { class: 'kind-grid' }, ...g.kinds.map((k) => el('button', { type: 'button', class: 'chip quick', dataset: { kind: k.id }, onClick: () => onPick(k) }, kindDot(k.id), el('span', { class: 'label' }, k.label)))),
      ]),
    ),
  );
}

/** A string of the Layers sheet in the reader's language (words/<lang>.json `ui`), English where it has none. */
function layerWord(id) {
  const s = say(id);
  return !s || s === id || s === id.replace(/_/g, ' ') ? LAYER_STRINGS[id] || id : s;
}

/**
 * THE LAYERS SHEET (layers.js): the base map (one of BASE_MAPS), what is shown on it (OVERLAYS, each a
 * switch), and the globe. Every change is applied at once and kept on this device.
 * layers: { base, overlays: [ids], globe }; states: { overlayId: 'yes' | 'base' | 'no' } (layers.js overlayState);
 * onBase(id), onOverlay(id, on), onGlobe(on).
 */
export function renderLayersSheet(container, { layers, states = {}, globe = true, onBase, onOverlay, onGlobe, onClose }) {
  const row = (input, label, note, extra = {}) => el('label', { class: 'check layer-row', ...extra }, input, el('span', { class: 'layer-words' }, el('span', { class: 'layer-name' }, label), note ? el('span', { class: 'layer-note' }, note) : null));
  container.replaceChildren(
    el('div', { class: 'grab', 'aria-hidden': 'true' }),
    el('div', { class: 'sheet-head' }, el('h2', {}, layerWord('layers_title')), el('button', { type: 'button', class: 'icon-btn ghost', 'aria-label': 'Close', title: 'Close', onClick: onClose }, icon('close'))),
    el('div', { class: 'sheet-body' },
      el('h3', {}, layerWord('layers_base')),
      el('div', { class: 'layer-list', role: 'radiogroup', 'aria-label': layerWord('layers_base') }, ...BASE_MAPS.map((b) => row(
        el('input', { type: 'radio', name: 'layer-base', value: b.id, checked: layers.base === b.id ? true : null, dataset: { base: b.id }, onChange: (e) => { if (e.target.checked) onBase(b.id); } }),
        layerWord(b.ui), b.noteUi ? layerWord(b.noteUi) : ''))),
      el('h3', {}, layerWord('layers_shown')),
      el('div', { class: 'layer-list' }, ...OVERLAYS.map((o) => {
        // What the base map already draws, or what cannot be drawn without a map: ghosted, never hidden.
        const st = states[o.id] || 'yes';
        const on = st === 'base' || layers.overlays.includes(o.id);
        return row(
          el('input', { type: 'checkbox', checked: on ? true : null, disabled: st === 'base' ? true : null, dataset: { overlay: o.id }, onChange: (e) => onOverlay(o.id, e.target.checked) }),
          layerWord(o.ui), st === 'base' ? layerWord('layers_in_base') : st === 'no' ? `${layerWord(o.noteUi)} — ${layerWord('layers_no_tiles')}` : layerWord(o.noteUi), st === 'yes' ? {} : { class: 'check layer-row is-ghost' });
      })),
      ...(globe ? [el('h3', {}, layerWord('layers_far')),
        el('div', { class: 'layer-list' }, row(el('input', { type: 'checkbox', checked: layers.globe ? true : null, dataset: { layer: 'globe' }, onChange: (e) => onGlobe(e.target.checked) }), layerWord('layers_globe'), layerWord('layers_globe_note')))] : []),
    ),
  );
}

/**
 * A place found by NAME somewhere else (names.js): one row that takes the map there.
 * hit: { name (local), names? (its other names, by language), what, where?, m, source }
 */
export function renderGotoRow(hit, { units, onGo }) {
  const li = el('li', { class: 'row goto-row', tabindex: '0', role: 'button', dataset: { goto: hit.name } },
    el('div', { class: 'name' }, ...nameNodes({ name: hit.name, names: hit.names || {} })),
    el('div', { class: 'dist' }, hit.m != null ? fmtDistance(hit.m, units) : ''),
    el('div', { class: 'meta' }, hit.kind && hit.kind !== 'spot' ? kindDot(hit.kind) : null, el('span', {}, [hit.what, hit.where && hit.where !== hit.name ? hit.where : null].filter(Boolean).join(' · ')), el('span', { class: 'goto-go' }, hit.look ? 'Look there' : 'Go there')));
  const go = () => onGo(hit);
  li.addEventListener('click', () => { if (!window.getSelection()?.toString()) go(); });
  li.addEventListener('keydown', (ev) => { if (ev.key === 'Enter' || ev.key === ' ') { ev.preventDefault(); go(); } });
  return li;
}

// ── chips ─────────────────────────────────────────────────────────────────
/**
 * Chips row. A TAP switches a chip off or on (2026-11-22: a tap used to step its weight down, so
 * tapping a suggestion weakened it). How much it counts — ●●● / ●●○ / ●○○ — is its own small menu
 * on the chip, shown by the dots and a caret.
 * `onChange(keys, weight)` receives the new weight (0 = off; null = on again at the search's own weight).
 * Several terms ("pizza, late night"): an All / Any switch leads the row and each
 * term's chips sit after the term's name. One term looks exactly as before.
 */
export function renderChips(container, chips, overrides, onChange, { terms = [], match = 'all', onMatch, counts = new Map() } = {}) {
  container.replaceChildren();
  if (!chips.length) { container.hidden = true; return; }
  container.hidden = false;
  // One chip per label: "Breakfast" the vibe and "Breakfast" the cuisine read as one idea,
  // so they show as one chip and its dots set both.
  const chipNode = (group) => {
    const c = group[0], kindChip = group.find((x) => x.type === 'kind'); // a kind of place wears its colour, as on the map
    const eff = (x) => (overrides[x.key] !== undefined ? overrides[x.key] : x.weight);
    const w = Math.max(...group.map(eff));
    const removed = w <= 0;
    const n = countOf(group);
    const keys = group.map((x) => x.key);
    const cls = `${group.every((x) => x.origin === 'graph' || x.origin === 'lexicon') ? ' is-graph' : ''}${removed ? ' is-removed' : ''}${n === 0 ? ' is-empty' : ''}`;
    const toggle = el('button', {
      type: 'button', class: `chip${cls}`, 'aria-pressed': String(!removed), dataset: { chip: c.key },
      title: `${chipTitle(c)} ${n === 0 ? 'Nothing here matches it.' : `${n} place${n === 1 ? '' : 's'} here.`} Tap to switch it ${removed ? 'on' : 'off'}.`,
      onClick: () => onChange(keys, chipTap(w)),
    }, kindChip ? kindDot(kindChip.ref) : null, el('span', { class: 'label' }, c.label), el('span', { class: 'n' }, String(n)));
    // How much it counts: the phone's own menu (a <select>), so nothing is clipped by the row and nothing needs a long press.
    const dots = Math.max(1, weightToDots(w));
    const weight = el('select', { class: `chip-weight${cls}`, dataset: { weight: c.key }, 'aria-label': `How much “${c.label}” counts`, title: 'How much it counts — tap to change', disabled: removed ? true : null,
      onChange: (e) => onChange(keys, dotsToWeight(+e.target.value)) });
    const og = el('optgroup', { label: 'How much it counts' });
    for (const [v, l] of [[3, '●●● fully'], [2, '●●○ less'], [1, '●○○ a little']]) og.append(el('option', { value: String(v), selected: !removed && dots === v }, l));
    weight.append(og);
    return el('span', { class: `chip-pair${cls}` }, toggle, weight);
  };
  const group_w = (g) => g.map((x) => (overrides[x.key] !== undefined ? overrides[x.key] : x.weight));
  // How many places a chip brings here (the same label may stand for several chips).
  const countOf = (group) => Math.max(0, ...group.map((x) => counts.get(x.key) || 0));
  // Typed words first, then whatever brings the most places; chips that bring nothing go last, ghosted.
  const groups = (list) => {
    const by = new Map();
    for (const c of list) { const k = c.label.toLowerCase(); if (!by.has(k)) by.set(k, []); by.get(k).push(c); }
    // What was typed, then what it most strongly suggests, then what brings the most places;
    // a suggestion that brings nothing goes last. (By count alone, "cheap" and "bread" led "jerk".)
    const typed = (g) => g.some((x) => x.origin === 'typed');
    const strength = (g) => weightToDots(Math.max(...group_w(g)));
    const live = (g) => (typed(g) || countOf(g) > 0 ? 1 : 0);
    return [...by.values()].sort((a, b) => (typed(b) - typed(a)) || (live(b) - live(a)) || (strength(b) - strength(a)) || (countOf(b) - countOf(a)));
  };
  const tunable = chips.filter((c) => c.type !== 'text'); // the raw text always applies; not a thing to tune
  if (terms.length > 1) {
    const seg = el('div', { class: 'match', role: 'group', 'aria-label': 'Match' });
    for (const [m, label, title] of [['all', 'All', 'Places must match every term'], ['any', 'Any', 'Places matching any term — most matches first']]) {
      seg.append(el('button', { type: 'button', class: `match-btn${match === m ? ' is-on' : ''}`, 'aria-pressed': String(match === m), title, onClick: () => onMatch?.(m) }, label));
    }
    container.append(seg);
    terms.forEach((t, i) => {
      container.append(el('span', { class: 'term' }, t.raw));
      for (const g of groups(tunable.filter((c) => (c.terms || [0])[0] === i))) container.append(chipNode(g));
    });
  } else {
    for (const g of groups(tunable)) container.append(chipNode(g));
  }
  const anyOverride = Object.keys(overrides).length > 0;
  if (anyOverride) container.append(el('button', { type: 'button', class: 'chip is-graph', dataset: { act: 'chips-reset' }, title: 'Every suggestion back on, at the weight the search gave it', onClick: () => onChange(null, null) }, 'Reset suggestions'));
}

function chipTitle(c) {
  const how = { typed: 'what you typed', dish: 'from the dish', graph: 'a neighbouring cuisine', lexicon: 'what that word usually means', text: 'name match' }[c.origin] || '';
  if (c.type === 'thing') return `${c.label}: places that have it — tagged so in OpenStreetMap, or likely by their kind.`;
  return `${c.type}: ${c.label} — ${how}.`;
}

// ── result rows ───────────────────────────────────────────────────────────
export function hoursLabel(result, now = new Date()) {
  const h = result.hours;
  // Said in words, as the dots say it by how lit they are (Jim, 2026-11-21: the meaning was "stated nowhere").
  if (!h || h.state === 'unknown') return unknownLabel(result.place);
  // Hours OSM last checked years ago: say so in words, not with a stray dot.
  const stale = result.stale?.stale ? el('span', { class: 'stale', title: `Hours in OpenStreetMap last checked ${result.stale.ageMonths != null ? `${Math.round(result.stale.ageMonths / 12)}+ years ago` : 'long ago'}` }, 'hours may be old') : null;
  // Open all week round: "open 24 hours". Closing a day or more away names the day.
  if (h.state === 'open') return el('span', {}, el('span', { class: 'open', title: result.place.hoursRaw || '' }, `open${h.until != null ? ` until ${h.untilDay != null ? `${DAY_NAMES[h.untilDay]} ` : ''}${fmtMinutes(h.until)}` : ' 24 hours'}${h.uncertain ? '+' : ''}`), stale ? ' ' : null, stale);
  return el('span', {}, el('span', { class: 'closed', title: result.place.hoursRaw || '' }, h.opens != null ? `closed · opens ${h.opensDay != null ? `${DAY_NAMES[h.opensDay]} ` : ''}${fmtMinutes(h.opens)}` : 'closed'), stale ? ' ' : null, stale);
}

export function evidenceBadge(e) {
  const strength = e.weight * e.confidence;
  // A LIKELY reason (what this kind of place usually offers; no tag says so) is drawn weaker than a tagged one, and says so.
  return el('span', { class: `badge src-${e.source}${strength < 0.3 ? ' is-weak' : ''}${e.weight < 0 ? ' is-neg' : ''}${e.likely ? ' is-likely' : ''}`, dataset: e.likely ? { likely: e.likely } : {}, title: e.likely ? `Likely, not tagged: from what this kind of place ${e.likely === 'definition' ? 'is for' : `${e.likely} offers`} · weight ${e.weight} × confidence ${e.confidence}` : `${e.source} · weight ${e.weight} × confidence ${e.confidence}` },
    el('span', { class: 'src' }, e.source), e.likely ? el('span', { class: 'likely-tag' }, say('likely')) : null, bdi(e.text), e.learned ? el('span', { class: 'learned' }, ' · learned') : null);
}

export function renderRow(result, { units, active, onOpen, maxBadges = 3, termCount = 0 }) {
  const p = result.place;
  const g = p.google || {};
  const li = el('li', { class: `row${active ? ' is-active' : ''}`, dataset: { key: p.key }, tabindex: '0', role: 'button' });
  li.append(
    el('div', { class: 'name' }, ...nameNodes(p, p.label)),
    // How long it takes · how far. "about" marks an estimate; a bare number was measured (route.js).
    el('div', { class: 'dist' }, result.atMiddle ? '' : [fmtTravel(result.travel), fmtDistance(result.distance, units)].filter(Boolean).join(' · ')),
    el('div', { class: 'meta' },
      resultDot(result),
      el('span', {}, kindWords(p)),
      ...signSpans(p),
      hoursLabel(result),
      // Open this minute, shut by the time you get there.
      result.hours?.state === 'open' && result.arrive && result.arrive.state !== 'open' ? el('span', { class: 'closed late' }, 'shut by arrival') : null,
      result.local ? el('span', { class: 'local' }, 'local') : null,
      p.tags?.delivery === 'yes' || p.tags?.delivery === 'only' ? el('span', {}, p.tags.delivery === 'only' ? 'delivery only' : 'delivery') : null,
      g.rating ? el('span', { class: 'rating' }, `★ ${g.rating}${g.userRatingCount ? ` (${g.userRatingCount})` : ''}`) : null,
      g.priceLevel ? el('span', { class: 'rating' }, '€'.repeat(Math.max(1, { PRICE_LEVEL_INEXPENSIVE: 1, PRICE_LEVEL_MODERATE: 2, PRICE_LEVEL_EXPENSIVE: 3, PRICE_LEVEL_VERY_EXPENSIVE: 4 }[g.priceLevel] || 1))) : null,
      p.source === 'google' ? el('span', { class: 'rating' }, 'Google only') : null,
      // Match-any with several terms: say which ones this place answers.
      result.termsMatched && termCount > 1 && result.termsMatched.length < termCount ? el('span', { class: 'terms' }, `${result.termsMatched.length} of ${termCount}: ${result.termsMatched.join(', ')}`) : null,
    ),
  );
  if (result.evidence.length) {
    const ev = el('div', { class: 'evidence' });
    for (const e of result.evidence.slice(0, maxBadges)) ev.append(evidenceBadge(e));
    if (result.evidence.length > maxBadges) ev.append(el('button', { type: 'button', class: 'more-ev', onClick: (ev2) => { ev2.stopPropagation(); onOpen(result); } }, `+${result.evidence.length - maxBadges} more`));
    li.append(ev);
  }
  const open = () => onOpen(result);
  li.addEventListener('click', (ev) => { if (window.getSelection()?.toString()) return; open(); });
  li.addEventListener('keydown', (ev) => { if (ev.key === 'Enter' || ev.key === ' ') { ev.preventDefault(); open(); } });
  return li;
}

// ── place sheet ───────────────────────────────────────────────────────────
const DAY_NAMES = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'];

// `now` reads the PLACE's clock (main.js placesNow): "today" is the place's today, not the phone's.
function hoursTable(place, now = new Date()) {
  if (!place.hours) return place.hoursRaw ? el('div', { class: 'hours-table' }, place.hoursRaw) : null;
  // The week from today, dates and seasons included; a weekday the hours leave out is a closed day
  // (as the status line says); "—" only outside every season the hours name. hours.js weekHours.
  const rows = weekHours(place.hours, now).map((r, i) => el('div', { class: i === 0 ? 'today' : '' }, `${DAY_NAMES[r.day]}  ${r.text}`));
  return el('div', { class: 'hours-table' }, ...rows);
}

/** The open / closed slot of a card: always there; "hours unknown" when nobody knows. */
export function stateLabel(result) {
  const h = result.hours;
  const g = result.place.google || {};
  if (h && h.state !== 'unknown') return hoursLabel(result);
  if (g.currentOpeningHours?.openNow !== undefined) return el('span', { class: g.currentOpeningHours.openNow ? 'open' : 'closed', title: 'From Google' }, g.currentOpeningHours.openNow ? 'open (Google)' : 'closed (Google)');
  return unknownLabel(result.place);
}

/** Hours nobody knows (none in OpenStreetMap, or none this app can read): said so, quietly. */
function unknownLabel(p) {
  return el('span', { class: 'unknown', title: p.hoursRaw ? `OpenStreetMap says “${p.hoursRaw}”, which this app cannot read` : 'OpenStreetMap holds no opening hours for it' }, 'hours unknown');
}

/**
 * THE PLACE CARD — one shape for every place, however much is known about it:
 *
 *   line 1   its name
 *   line 2   what it is · how far · open or closed ("hours unknown" when unknown)
 *   line 3   today's hours (the line is always there; empty where they are not known)
 *   actions  Route · Google Maps · Share · More — always these, always in this order
 *   quick    Call · Website · Save — the first line under the strip, on show without "More" (2026-11-22: they
 *            were under More, and Save at the bottom of the details); ghosted where the place has none
 *   details  everything else, only once "More" (or a pull up) asks for it
 *
 * A fact that is missing leaves its slot quiet; it never reshapes the card. The card
 * starts LOW (a strip at the bottom, nothing behind it blocked): tapping another place
 * swaps what it shows, with no closing step in between.
 *
 * opts: { query, units, areaName, full, onClose, onToggle, onShare, onOpenOnComputer, onCopyAndOpen, onOpenUrl, geoLinks, go }
 * `go` (optional) is "Getting there", the first thing in the details — see goSection.
 */
export function renderPlaceCard(container, result, { query, units, areaName, full = false, onClose, onToggle, onShare, onOpenOnComputer = null, onCopyAndOpen, onOpenUrl, geoLinks = false, go = null, likelyHere = [], hoursNote = '', here = [], saved = false, onSave = null, onCopyCoords = null, now = undefined, departures = null, compare = null }) {
  const p = result.place;
  const g = p.google || {};
  const stale = result.stale;
  const handoff = mapsHandoff(p);
  const addr = streetAddress(p);
  // A marked spot (a long press on the map) is not a food place: its line says where it is.
  const spot = p.kind === 'spot';
  const kind = spot ? `${p.lat.toFixed(5)}, ${p.lon.toFixed(5)}` : kindWords(p, 2);
  // What its tags state it has, and what a place of its kind likely has (knowledge.likelyHere): two lines, the guess visibly the weaker.
  const stated = likelyHere.filter((x) => x.how === 'tagged'), guessed = likelyHere.filter((x) => x.how !== 'tagged');
  const lbl = (name, text) => [icon(name), el('span', { class: 'btn-label' }, text)];
  const planned = go?.transitPlan?.result?.journeys?.[go.transitPlan.sel || 0] || null; // the transit journey drawn on the map
  // What the strip's Route shows is what is DRAWN for this place, whatever the header's mode says: a transit
  // journey, else a way on foot or by bike (its own mode) — never one mode's icon over another's minutes.
  const routeShown = planned ? { seconds: (planned.arr - planned.dep) / 1000, mode: 'transit' } : go?.route && !go.route.busy && !go.route.error ? go.route : null;
  const stripMode = routeShown?.mode || go?.mode;
  // One distance per place on the screen (2026-11-21): with a way drawn, ITS minutes and length — the figures the
  // strip, the pill and Getting there show (a transit journey: its minutes; a ride has no one length); otherwise
  // the straight line, marked ≈ (the walked way is longer).
  const crow = result.distance != null ? el('span', { title: 'Straight-line distance; the way there is longer' }, `≈ ${fmtDistance(result.distance, units)}`) : null;
  const dist = routeShown
    ? [`${toMinutes(routeShown.seconds)} min`, routeShown.metres != null ? fmtDistance(routeShown.metres, units) : null].filter(Boolean).join(' · ')
    : result.atMiddle ? [] : [fmtTravel(result.travel), crow].filter(Boolean).flatMap((x, i) => (i ? [' · ', x] : [x]));
  const facts = factRows(p, g);
  const contact = contactRows(p, g, addr);
  const cuisines = [...new Set(p.cuisines || [])];
  // The plain answers first: today's hours on the head; the phone and the website in the strip.
  const today = !spot && p.hours ? weekHours(p.hours, now || new Date())[0]?.text || '' : '';
  const phone = String(p.phone || p.tags?.mobile || p.tags?.['contact:mobile'] || '').split(/\s*;\s*/)[0].trim();
  const web = [p.website, g.websiteUri].find((u) => u && /^https?:/i.test(u)) || '';
  container.classList.add('place-card');
  container.classList.toggle('is-full', !!full);
  container.dataset.key = p.key;
  container.replaceChildren(
    el('div', { class: 'grab', 'aria-hidden': 'true' }),
    el('div', { class: 'card-head' },
      el('div', { class: 'card-text' },
        el('h2', { class: 'card-name' }, spot || (p.kind === 'named_place' && p.source === 'goto') ? null : resultDot(result), ...nameNodes(p, p.label || 'unnamed')),
        el('div', { class: 'card-line' },
          el('span', { class: 'card-kind' }, kind),
          el('span', { class: 'card-dist' }, ...(Array.isArray(dist) ? dist : [dist])),
          el('span', { class: 'card-state' }, spot ? null : stateLabel(result)),
        ),
        // (Always there, empty and unseen when the hours are not known: the head keeps its one shape.)
        el('div', { class: 'card-today', dataset: { line: 'today' } }, today ? `Today: ${today}` : null),
      ),
      el('button', { type: 'button', class: 'icon-btn ghost', 'aria-label': 'Close', title: 'Close', onClick: onClose }, icon('close')),
    ),
    el('div', { class: 'card-actions' },
      // The way there, straight from the strip: drawn on the map by the minutes' mode; tapped again, cleared.
      go ? el('button', { type: 'button', class: 'btn tonal with-icon', dataset: { act: 'route', mode: stripMode }, 'aria-pressed': String(!!routeShown), title: routeShown ? 'Clear the way from the map' : `Show the way there ${{ bike: 'by bike', transit: 'by public transport' }[go.mode] || 'on foot'}`, onClick: () => go.onQuickRoute?.() },
        ...lbl(stripMode === 'bike' ? 'bike' : stripMode === 'transit' ? 'transit' : 'walk', (go.transitPlan?.busy || go.route?.busy) ? 'Finding…' : routeShown ? `${toMinutes(routeShown.seconds)} min` : 'Route')) : null,
      el('a', { class: `btn ${go ? 'text' : 'tonal'} with-icon`, dataset: { act: 'maps', how: handoff.how }, href: handoff.url, target: '_blank', rel: 'noopener', title: 'Open in Google Maps' }, ...lbl('openInNew', 'Google Maps')),
      el('button', { type: 'button', class: 'icon-btn', dataset: { act: 'share' }, 'aria-label': 'Share', title: 'Share', onClick: () => onShare?.(p) }, icon('share')),
      // "Open on computer" (eusync's Nearby, Android app only): there only while it can go
      onOpenOnComputer ? el('button', { type: 'button', class: 'icon-btn', dataset: { act: 'computer' }, 'aria-label': 'Open on computer', title: 'Open on computer', onClick: () => onOpenOnComputer(p) }, icon('openInNew')) : null,
      el('button', { type: 'button', class: 'btn text with-icon', dataset: { act: 'more' }, 'aria-expanded': String(!!full), title: full ? 'Less' : 'More about this place', onClick: () => onToggle?.() }, ...lbl(full ? 'down' : 'up', full ? 'Less' : 'More')),
    ),
    el('div', { class: 'sheet-body card-details' },
      // THE STRIP'S SECOND LINE (2026-11-22): Call · Website · Save, on show as soon as the card is up — they were
      // under More, and Save at the very bottom. Always these three, so every card keeps one shape and one height:
      // what a place has not got is ghosted, not hidden (and says why on a long look).
      spot && !onSave ? null : el('div', { class: 'card-quick', role: 'group', 'aria-label': 'Call, website, save' },
        phone ? el('a', { class: 'btn text with-icon', dataset: { act: 'call' }, href: `tel:${phone.replace(/\s+/g, '')}`, title: `Call ${phone}` }, ...lbl('call', 'Call'))
          : el('button', { type: 'button', class: 'btn text with-icon', dataset: { act: 'call' }, disabled: true, 'aria-disabled': 'true', title: 'No phone number is known for this place' }, ...lbl('call', 'Call')),
        web ? el('a', { class: 'btn text with-icon', dataset: { act: 'website' }, href: web, target: '_blank', rel: 'noopener', title: web.replace(/^https?:\/\/(www\.)?/, '').replace(/\/$/, '') }, ...lbl('web', 'Website'))
          : el('button', { type: 'button', class: 'btn text with-icon', dataset: { act: 'website' }, disabled: true, 'aria-disabled': 'true', title: 'No website is known for this place' }, ...lbl('web', 'Website')),
        onSave ? el('button', { type: 'button', class: 'btn text with-icon', dataset: { act: 'save' }, 'aria-pressed': String(!!saved), title: saved ? 'Take it off your saved places' : 'Keep this place in your saved places, on this device', onClick: () => onSave(p) }, ...lbl(saved ? 'star' : 'starOutline', saved ? 'Saved' : 'Save')) : null),
      // What is here (a marked spot): the street the map shows, the nearest known place, the town — all from this device.
      ...here.map((line) => el('div', { class: 'line here-line' }, line)),
      // A way asked for (a route, journeys, departures): Getting there comes FIRST, where the tap that asked
      // for it can see it — not under the hours and the contact (Jim, 2026-11-20: "timetables aren't shown clearly").
      ...(go && goActive(go) ? goSection(p, go, units) : []),
      // A stop or a station: its next departures lead, as on the board at the stop.
      ...(departures ? departureBoard(departures) : []),
      // ABOUT: every cuisine it gives (not only the first two of the line above), what it says of itself, what is likely.
      el('div', { class: 'card-section about' },
        cuisines.length ? el('div', { class: 'cuisine-chips', 'aria-label': 'Cuisines' }, ...cuisines.map((c) => el('span', { class: 'cuisine-chip', title: `cuisine=${c}` }, c.replace(/_/g, ' ')))) : null,
        p.description ? el('div', { class: 'card-about' }, p.description) : null,
        result.local && (result.localArea || areaName) ? el('div', { class: 'line local-line' }, `Local cuisine for ${result.localArea || areaName}.`) : null,
        // The traveller's help: what stands on the sign of a place of this kind, in the language of where the map is.
        ...signWords(p).map((s2) => el('div', { class: 'line sign-line', lang: s2.lang }, `${say('on_signs')[0].toUpperCase()}${say('on_signs').slice(1)}: `, bdi(s2.text, 'sign-word'), ` (${languageName(s2.lang)})`)),
        stated.length ? el('div', { class: 'line tagged-here' }, `Listed in OpenStreetMap as having: ${stated.map((x) => `${x.label.toLowerCase()} (${x.tag})`).join(', ')}.`) : null,
        guessed.length ? el('div', { class: 'line likely-here' }, el('span', { class: 'likely-tag' }, say('likely')), ` ${guessed.map((x) => `${x.label.toLowerCase()}${x.how === 'sometimes' ? ' (sometimes)' : ''}`).join(', ')} — what a ${(KINDS[p.kind] || 'place like this').toLowerCase()} usually has; no tag says so.`) : null,
        g.businessStatus && g.businessStatus !== 'OPERATIONAL' ? el('div', { class: 'line' }, el('b', {}, g.businessStatus.replace(/_/g, ' ').toLowerCase())) : null,
        p.thin ? el('div', { class: 'line' }, p.general ? 'From the map so far — its hours and details come from OpenStreetMap once a search asks for it.' : 'From the map so far — its cuisine, hours and diet come from OpenStreetMap once it answers.') : null,
      ),
      // DETAILS: everything OpenStreetMap (and Google, where asked) says it offers, one line each.
      facts.length ? el('div', { class: 'card-section' }, el('h3', {}, 'Details'), el('dl', { class: 'facts' }, ...facts.flatMap(([k, v]) => [el('dt', {}, k), el('dd', {}, v)]))) : null,
      // HOURS: the week from today, today first.
      p.hoursRaw || hoursNote ? el('div', { class: 'card-section' },
        el('h3', {}, 'Hours'),
        p.hoursRaw ? hoursTable(p, now) : null,
        stale?.stale ? el('div', { class: 'line' }, el('span', { class: 'stale' }, `Last checked in OpenStreetMap ${stale.ageMonths != null ? `${Math.round(stale.ageMonths / 12)}+ years ago` : 'long ago'}`)) : null,
        hoursNote && !p.hoursRaw ? el('div', { class: 'line likely-here' }, el('span', { class: 'likely-tag' }, 'likely'), ` ${hoursNote}`) : null,
      ) : null,
      // CONTACT: where it is and how to reach it.
      contact.length ? el('div', { class: 'card-section' }, el('h3', {}, 'Contact'), el('dl', { class: 'facts' }, ...contact.flatMap(([k, v]) => [el('dt', {}, k), el('dd', {}, v)]))) : null,
      ...(go && !goActive(go) ? goSection(p, go, units) : []),
      result.evidence.length ? el('h3', {}, 'Why it matched') : null,
      result.evidence.length ? el('div', { class: 'ev-list' }, ...result.evidence.map(evidenceBadge)) : null,
      el('h3', {}, 'Elsewhere'),
      // How exact the Google Maps button can be for THIS place, said plainly.
      el('div', { class: 'line handoff-note' }, {
        id: 'Google Maps opens this very place (its Google id is known).',
        address: `Google Maps looks for “${p.name}” at ${addr.line}${(p.tags || {})['addr:country'] ? `, ${p.tags['addr:country']}` : ''} — the address keeps it to this door.`,
        pin: `Google Maps opens a pin on the exact spot${p.name ? ` — “${p.name}” has no full address here, and a name alone can find a namesake anywhere in the world` : ''}. The place is the one under the pin.`,
      }[handoff.how]),
      el('div', { class: 'card-more-actions' },
        query ? el('button', { type: 'button', class: 'btn text', title: 'Copies the search term, then opens Google Maps — paste it into the reviews search there', onClick: () => onCopyAndOpen(p, query) }, `Check reviews for “${query}”`) : null,
        onCopyCoords ? el('button', { type: 'button', class: 'btn text', dataset: { act: 'coords' }, title: 'Copy the coordinates (latitude, longitude)', onClick: () => onCopyCoords(p) }, 'Copy coordinates') : null,
        // Compare two places (2026-11-21, minimal): the first tap remembers this one; on another place, "Compare with …" shows both side by side.
        compare ? el('button', { type: 'button', class: 'btn text', dataset: { act: 'compare' }, title: compare.with ? `Side by side with ${compare.with}` : 'Remember this place, then open another to see both side by side', onClick: () => compare.onClick() }, compare.with ? `Compare with ${compare.with}` : compare.picked ? 'Picked to compare — open another place' : 'Compare…') : null,
        geoLinks ? el('button', { type: 'button', class: 'btn text', dataset: { act: 'geo' }, title: 'The same spot in any map app on this phone', onClick: () => onOpenUrl?.(geoUri(p)) }, 'Other map apps') : null,
        handoff.how !== 'pin' && !g.id ? el('a', { class: 'btn text', dataset: { act: 'pin' }, href: `https://www.google.com/maps/search/?api=1&query=${p.lat.toFixed(6)},${p.lon.toFixed(6)}`, target: '_blank', rel: 'noopener', title: 'Google Maps, as a pin on the exact spot' }, 'Exact spot as a pin') : null,
        el('a', { class: 'btn text', href: `https://www.openstreetmap.org/edit?${p.osm ? `${p.osm.type}=${p.osm.id}` : `#map=19/${p.lat}/${p.lon}`}`, target: '_blank', rel: 'noopener', dataset: { act: 'correct' }, title: 'Something wrong? Correct it in OpenStreetMap, the open map these places come from — for everyone' }, 'Correct this place (OpenStreetMap)'),
      ),
      el('div', { class: 'line coords' }, `${p.lat.toFixed(6)}, ${p.lon.toFixed(6)}`),
      el('details', { class: 'more' },
        el('summary', {}, 'Everything on file for this place'),
        Object.keys(p.names).length ? el('div', { class: 'line' }, 'Also: ', Object.entries(p.names).map(([l, n]) => `${n} (${l})`).join(' · ')) : null,
        p.osm ? el('div', { class: 'line' }, el('a', { href: osmUrl(p), target: '_blank', rel: 'noopener' }, `OpenStreetMap ${p.osm.type} ${p.osm.id}`), p.osm.timestamp ? ` · edited ${p.osm.timestamp.slice(0, 10)}` : '') : null,
        g.id ? el('div', { class: 'line' }, `Google place id: ${g.id}`) : null,
        p.tags && Object.keys(p.tags).length ? el('pre', { class: 'tags' }, Object.entries(p.tags).map(([k, v]) => `${k}=${v}`).join('\n')) : null,
      ),
    ),
  );
}

// ── what the card says about a place, from its tags ─────────────────────
/** A tag's value in words: yes / no (quiet) / only / limited…, never an underscore. */
function yesNo(v) {
  if (v == null || v === '') return null;
  const w = { yes: 'yes', no: 'no', only: 'only', limited: 'partly', designated: 'yes', separated: 'separate area', isolated: 'separate room', outside: 'outside only', required: 'required', recommended: 'recommended', wlan: 'Wi-Fi', terminal: 'terminal', wired: 'wired', customers: 'for customers' }[v] || String(v).replace(/_/g, ' ').replace(/;/g, ', ');
  return v === 'no' ? el('span', { class: 'no' }, w) : w;
}

const PAYMENT = { cash: 'cash', coins: 'coins', cards: 'cards', debit_cards: 'debit cards', credit_cards: 'credit cards', contactless: 'contactless', visa: 'Visa', mastercard: 'Mastercard', maestro: 'Maestro', american_express: 'American Express', girocard: 'girocard', apple_pay: 'Apple Pay', google_pay: 'Google Pay', paypal: 'PayPal', cryptocurrencies: 'crypto', meal_voucher: 'meal vouchers' };
const PRICE = { PRICE_LEVEL_INEXPENSIVE: '€', PRICE_LEVEL_MODERATE: '€€', PRICE_LEVEL_EXPENSIVE: '€€€', PRICE_LEVEL_VERY_EXPENSIVE: '€€€€' };

/**
 * Everything a place's tags say it offers, as [label, value] rows — diet, how it serves, who it
 * suits, how to pay, who runs it, Google's word where it was asked. A fact nobody recorded is
 * simply not a row (never "unknown"); the raw tags stay under "Everything on file for this place".
 */
export function factRows(p, g = {}) {
  const t = p.tags || {};
  const rows = [];
  const add = (label, v) => { if (v) rows.push([label, v]); };  // a value already in words
  const tag = (label, v) => add(label, yesNo(v));               // a tag's value, put in words
  const diets = Object.entries(p.diet || {}).map(([k, v]) => `${(DIETS[k] || k.replace(/_/g, ' ')).toLowerCase()}${v === 'yes' ? '' : v === 'only' ? ' only' : v === 'limited' ? ' (some)' : v === 'no' ? ': no' : `: ${v}`}`);
  if (diets.length) add('Diet', diets.join(', '));
  if (g.rating) add('Google rating', `★ ${g.rating}${g.userRatingCount ? ` · ${g.userRatingCount} ratings` : ''}${g.currentOpeningHours?.openNow !== undefined ? ` · says ${g.currentOpeningHours.openNow ? 'open now' : 'closed now'}` : ''}`);
  if (g.priceLevel && PRICE[g.priceLevel]) add('Price (Google)', PRICE[g.priceLevel]);
  tag('Takeaway', t.takeaway);
  tag('Delivery', t.delivery);
  tag('Outdoor seating', t.outdoor_seating);
  tag('Indoor seating', t.indoor_seating);
  tag('Reservations', t.reservation);
  tag('Drive-through', t.drive_through);
  tag('Self-service', t.self_service);
  tag('Wheelchair', t.wheelchair);
  if (t.toilets === 'yes' && t['toilets:wheelchair'] === 'yes') add('Toilets', 'yes, wheelchair accessible'); else tag('Toilets', t.toilets);
  tag('Changing table', t.changing_table);
  tag('High chairs', t.highchair);
  tag('Dogs', t.dog);
  if (t.internet_access === 'no') tag('Internet', 'no');
  else if (t.internet_access) add('Internet', `${yesNo(t.internet_access)}${t['internet_access:fee'] === 'no' ? ', free' : t['internet_access:fee'] === 'yes' ? ', paid' : ''}`);
  tag('Smoking', t.smoking);
  tag('Air conditioning', t.air_conditioning);
  tag('Organic', t.organic);
  tag('Fair trade', t.fair_trade);
  if (t.brewery) add('Beer', t.brewery.replace(/;/g, ', ')); else tag('Own brewery', t.microbrewery);
  add('Capacity', t.capacity ? `${t.capacity} seats` : null);
  const pay = Object.entries(t).filter(([k, v]) => k.startsWith('payment:') && (v === 'yes' || v === 'only')).map(([k]) => PAYMENT[k.slice(8)] || k.slice(8).replace(/_/g, ' '));
  const noPay = Object.entries(t).filter(([k, v]) => k.startsWith('payment:') && v === 'no').map(([k]) => PAYMENT[k.slice(8)] || k.slice(8).replace(/_/g, ' '));
  if (pay.length || noPay.length) add('Payment', [pay.join(', '), noPay.length ? `not ${noPay.join(', ')}` : ''].filter(Boolean).join(' · '));
  add('Level', t.level ? `floor ${t.level}` : null);
  add('Brand', t.brand);
  add('Run by', t.operator && t.operator !== t.brand ? t.operator : null);
  add('Opened', t.start_date);
  return rows;
}

/** Where it is and how to reach it, as [label, value] rows: the address, the phone, the web, mail, menus and the usual social pages. */
export function contactRows(p, g = {}, addr = streetAddress(p)) {
  const t = p.tags || {};
  const rows = [];
  const link = (href, text) => el('a', { href, target: '_blank', rel: 'noopener' }, text);
  const bare = (u) => u.replace(/^https?:\/\/(www\.)?/, '').replace(/\/$/, '');
  const web = p.website || g.websiteUri;
  if (addr.line) rows.push(['Address', addr.line]);
  if (p.phone) rows.push(['Phone', el('span', {}, ...p.phone.split(/\s*;\s*/).flatMap((ph, i) => [i ? ', ' : null, link(`tel:${ph.replace(/\s+/g, '')}`, ph)]))]);
  if (t.mobile || t['contact:mobile']) { const m = t.mobile || t['contact:mobile']; rows.push(['Mobile', link(`tel:${m.replace(/\s+/g, '')}`, m)]); }
  if (web && /^https?:/i.test(web)) rows.push(['Website', link(web, bare(web))]);
  const menu = t['website:menu'] || t.menu_url;
  if (menu && /^https?:/i.test(menu)) rows.push(['Menu', link(menu, bare(menu))]);
  const mail = t.email || t['contact:email'];
  if (mail) rows.push(['Email', link(`mailto:${mail}`, mail)]);
  for (const [k, label, base] of [['facebook', 'Facebook', 'https://www.facebook.com/'], ['instagram', 'Instagram', 'https://www.instagram.com/']]) {
    const v = t[`contact:${k}`] || t[k];
    if (!v) continue;
    const href = /^https?:/i.test(v) ? v : `${base}${v.replace(/^@/, '')}`;
    rows.push([label, link(href, bare(href).replace(/^(facebook|instagram)\.com\//, '@'))]);
  }
  return rows;
}

/**
 * NOTHING SEARCHED: what is around here, at the head of the list. Kinds of place (a tap shows only
 * those), how many are open now, the common cuisines (a tap searches one) and where they gather,
 * and where places are thickest. ov: overviewOf() in main.js.
 */
export function renderOverview(ov, { units, isOn, onCat, onCuisine }) {
  const around = (where) => `${where.dir}${where.m ? `, about ${fmtDistance(Math.round(where.m / 50) * 50, units)}` : ''}`;
  const top = ov.cuisines.slice(0, 10), rest = ov.cuisines.slice(10);
  const chip = (c) => el('button', { type: 'button', class: `ov-cuisine${c.local ? ' is-local' : ''}`, title: `${c.n} place${c.n === 1 ? '' : 's'} here${c.local ? ' · a local cuisine' : ''} — tap to search`, onClick: () => onCuisine(c) }, c.label, el('span', { class: 'n' }, String(c.n)));
  const gather = ov.cuisines.filter((c) => c.where).slice(0, 3);
  const local = ov.cuisines.filter((c) => c.local).slice(0, 3);
  const catName = (id) => ({ restaurant: 'restaurants', cafe: 'cafés', bar: 'bars and pubs', quick: 'quick bites', shop: 'food shops' }[id] || 'places');
  return el('li', { class: 'overview', dataset: { overview: '' } },
    // With Open now on, everything below counts only the open places (ov.only), and says so.
    el('h3', {}, `Around here · ${ov.total} ${ov.only ? ov.only.what : `place${ov.total === 1 ? '' : 's'}`}`),
    ov.only ? el('div', { class: 'ov-line', dataset: { line: 'ov-only' } }, `Counting only the places ${ov.only.what}: `, el('b', {}, String(ov.total)), ` of the ${ov.only.of} here.`) : null,
    el('div', { class: 'ov-cats', role: 'group', 'aria-label': 'Kinds of place here' }, ...ov.cats.map((c) => el('button', { type: 'button', class: `ov-cat${isOn(c) ? ' is-on' : ''}`, 'aria-pressed': String(isOn(c)), dataset: { cat: c.id }, title: isOn(c) ? 'Show every kind again' : `Only ${c.label.toLowerCase()}`, onClick: () => onCat(c) }, dot({ color: c.color, cls: 'swatch' }), c.label, el('span', { class: 'n' }, String(c.n))))),
    ov.known && !ov.only ? el('div', { class: 'ov-line' }, el('b', {}, String(ov.open)), ` of the ${ov.known} with known hours are open now.`) : null,
    ov.thick ? el('div', { class: 'ov-line' }, 'Most places lie ', el('b', {}, around(ov.thick)), ` from ${ov.from}${ov.thick.cat ? ` — mostly ${catName(ov.thick.cat)}` : ''}.`) : null,
    top.length ? el('h3', { style: 'margin-top:10px' }, 'Cuisines here') : null,
    top.length ? el('div', { class: 'ov-cuisines' }, ...top.map(chip)) : null,
    local.length ? el('div', { class: 'ov-line' }, 'Local: ', el('b', {}, local.map((c) => c.label).join(', ')), '.') : null,
    gather.length ? el('div', { class: 'ov-line' }, ...gather.flatMap((c, i) => [i ? ' · ' : null, el('b', {}, c.label), ` mostly ${around(c.where)}`]), '.') : null,
    rest.length ? el('details', { class: 'more' }, el('summary', {}, `All ${ov.cuisines.length} cuisines`), el('div', { class: 'ov-cuisines' }, ...rest.map(chip))) : null,
  );
}

/**
 * Two places side by side (a sheet): what each is, how far, how long to get there, open now, today's hours,
 * cuisines. a, b: results (as the list holds them); nowA/nowB: each place's own clock. Each name opens its card.
 */
export function renderCompare(container, a, b, { units, nowA, nowB, onClose, onOpen }) {
  const today = (r, now) => (r.place.hours ? weekHours(r.place.hours, now)[0]?.text || '—' : r.place.hoursRaw || 'not known');
  const rows = [
    ['What', (r) => kindWords(r.place, 3)],
    ['Distance', (r) => (r.distance != null ? fmtDistance(r.distance, units) : '—')],
    ['Getting there', (r) => fmtTravel(r.travel) || '—'],
    ['Now', (r) => stateLabel(r)],
    ['Today', (r, i) => today(r, i ? nowB : nowA)],
    ['Cuisines', (r) => [...new Set(r.place.cuisines || [])].map((c) => c.replace(/_/g, ' ')).join(', ') || '—'],
  ];
  container.replaceChildren(
    el('div', { class: 'grab', 'aria-hidden': 'true' }),
    el('div', { class: 'sheet-head' }, el('h2', {}, 'Side by side'), el('button', { type: 'button', class: 'icon-btn ghost', 'aria-label': 'Close', title: 'Close', onClick: onClose }, icon('close'))),
    el('div', { class: 'sheet-body' },
      el('table', { class: 'compare', dataset: { line: 'compare' } },
        el('thead', {}, el('tr', {}, el('th', {}, ''), ...[a, b].map((r) => el('th', {}, el('button', { type: 'button', class: 'btn text', onClick: () => onOpen(r) }, r.place.name || r.place.label || 'unnamed'))))),
        el('tbody', {}, ...rows.map(([k, f]) => el('tr', {}, el('th', { scope: 'row' }, k), ...[a, b].map((r, i) => el('td', {}, f(r, i))))))),
      el('p', { class: 'note' }, 'Minutes are as the list measures them, from the same starting point. Everything here is on this device.')),
  );
}

/** Filters › Your categories: one switch per category, its Edit, and "New category". */
export function renderCatFilters(container, { cats = [], on = [], onEdit, onNew }) {
  if (!container) return;
  container.replaceChildren(
    el('span', { class: 'filter-label' }, 'Your categories'),
    ...cats.map((c) => el('div', { class: 'cat-row', dataset: { catRow: c.id } },
      el('label', { class: 'check' }, el('input', { type: 'checkbox', checked: on.includes(c.id), dataset: { cat: c.id } }), ` ${c.name}`),
      el('button', { type: 'button', class: 'btn text small', onClick: () => onEdit(c) }, 'Edit'))),
    el('button', { type: 'button', class: 'btn text small', dataset: { act: 'new-cat' }, title: 'A set of cuisines, dishes and words — spicy, not European, your favourites — to filter by', onClick: onNew }, 'New category'),
  );
}

/**
 * The editor of one category: a name, its terms (anything the search understands — a cuisine, a
 * dish, a word; each with the dots it weighs), and whether saved places belong to it. The count
 * of places here it would take in follows as it is written.
 * cat: { id, name, terms: [{ text, w }], saved }; preview(draft) → number.
 */
export function renderCatEditor(container, { cat, preview, onSave, onDelete, onClose, onCancel = null }) {
  const draft = cat;
  let timer = null;
  const count = el('div', { class: 'cat-count', 'aria-live': 'polite' });
  const recount = () => { clearTimeout(timer); timer = setTimeout(() => { const n = preview(draft); count.textContent = draft.terms.some((t) => t.text.trim()) || draft.saved ? `${n} place${n === 1 ? '' : 's'} here fit it.` : ''; }, 200); };
  const terms = el('div', { class: 'cat-terms' });
  const drawTerms = () => {
    terms.replaceChildren(...draft.terms.map((t, i) => el('div', { class: 'cat-term' },
      el('input', { type: 'text', value: t.text, placeholder: i ? 'another: a cuisine, a dish, a word' : 'thai, sichuan, chili…', 'aria-label': 'Term', spellcheck: 'false', onInput: (e) => { t.text = e.target.value; recount(); } }),
      (() => { const sel = el('select', { 'aria-label': 'Weight', title: 'How much it counts', onChange: (e) => { t.w = +e.target.value; recount(); } }); for (const [v, l] of [[3, '●●●'], [2, '●●○'], [1, '●○○']]) sel.append(el('option', { value: String(v), selected: (t.w || 3) === v }, l)); return sel; })(),
      el('button', { type: 'button', class: 'icon-btn ghost', 'aria-label': 'Remove this term', title: 'Remove', onClick: () => { draft.terms.splice(i, 1); if (!draft.terms.length) draft.terms.push({ text: '', w: 3 }); drawTerms(); recount(); } }, icon('close')))));
  };
  drawTerms();
  const name = el('input', { type: 'text', value: draft.name, placeholder: 'Spicy', 'aria-label': 'Name', onInput: (e) => { draft.name = e.target.value; } });
  container.replaceChildren(
    el('div', { class: 'grab', 'aria-hidden': 'true' }),
    el('div', { class: 'sheet-head' }, el('h2', {}, draft.id ? 'Edit category' : 'New category'), el('button', { type: 'button', class: 'icon-btn ghost', 'aria-label': 'Close', title: 'Close', onClick: onClose }, icon('close'))),
    el('div', { class: 'sheet-body' },
      el('p', { class: 'note' }, 'A set of things you like to find, to switch on in Filters. Each term is read the way a search is — a cuisine brings its dishes and its region, a word what it means — and places that fit any of them count, the heavier terms more.'),
      el('label', {}, 'Name'), name,
      el('label', {}, 'Terms'), terms,
      el('button', { type: 'button', class: 'btn text small', onClick: () => { draft.terms.push({ text: '', w: 2 }); drawTerms(); terms.lastElementChild?.querySelector('input')?.focus(); } }, 'Add a term'),
      el('label', { class: 'check', style: 'margin-top:8px' }, el('input', { type: 'checkbox', checked: !!draft.saved, onChange: (e) => { draft.saved = e.target.checked; recount(); } }), ' My saved places belong to it'),
      count,
      el('div', { class: 'cat-acts' },
        el('button', { type: 'button', class: 'btn tonal', dataset: { act: 'save-cat' }, onClick: () => {
          draft.name = draft.name.trim();
          draft.terms = draft.terms.map((t) => ({ text: t.text.trim(), w: t.w || 3 })).filter((t) => t.text);
          if (!draft.name) { name.focus(); count.textContent = 'Give it a name.'; return; }
          if (!draft.terms.length && !draft.saved) { if (!draft.terms.length) draft.terms.push({ text: '', w: 3 }); drawTerms(); count.textContent = 'Add a term, or let your saved places belong to it.'; return; }
          onSave(draft);
        } }, 'Save'),
        el('button', { type: 'button', class: 'btn text', dataset: { act: 'cancel-cat' }, onClick: onCancel || onClose }, 'Cancel'),
        onDelete ? el('button', { type: 'button', class: 'btn text danger', dataset: { act: 'delete-cat' }, onClick: onDelete }, 'Delete') : null,
      ),
    ),
  );
  recount();
}

/** One step of a route as words: "Left onto Row 1 · 100 m". */
export function stepLine(step, units = 'metric') {
  const what = step.name || { street: 'the street', path: 'the path', steps: 'the steps' }[step.kind] || 'the way';
  const lead = { start: 'Start on', straight: step.kind === 'steps' ? 'Take' : 'Continue on', back: 'Turn back onto' }[step.turn] || `${step.turn[0].toUpperCase()}${step.turn.slice(1)} onto`;
  return `${lead} ${what} · ${fmtDistance(step.m, units)}`;
}

/**
 * GETTING THERE — the first part of a card's details:
 *
 *   Walk · Bike · Transit   each a button: minutes by that way; a tap shows the way (or the departures)
 *   what a tap will do      one muted line: from the street map on this device, or which server is asked
 *   the route / departures  once asked for; "Clear route"
 *   In Google Maps          the same three ways, handed to the phone's map app
 *
 * go: { mode, times: { walk, bike, transit? }, route, transit, transitPlan, routeHint, canTransit, canPlan, transitHost, liveHost,
 *       isOrigin, canOrigin, onRoute(mode), onTransit(), onTransitWhen(when), onSelectJourney(i), onOrigin(),
 *       fromName, onChangeFrom(), transitWhy, onGetTimetable() }
 *   (a drawn way is cleared by the strip's Route button and the map's pill, never from here)
 *   canPlan: a timetable on this device covers the way (journeys worked out here; transitPlan holds them)
 *   route:   null | { busy, mode } | { error, mode } | { mode, seconds, metres, steps, src, credit }
 *   transit: null | { busy } | { error } | { journeys, walk, credit, host }
 */
/**
 * The board at a stop: the next departures from the timetable on this device — when, in how many
 * minutes, the line in its own colour, where it goes, the platform. Refreshed once a minute.
 */
function departureBoard(d) {
  const tz = d.tz;
  const clockAt = (ms) => { try { return new Intl.DateTimeFormat('en-GB', { hour: '2-digit', minute: '2-digit', hourCycle: 'h23', ...(tz ? { timeZone: tz } : {}) }).format(new Date(ms)); } catch { return new Date(ms).toTimeString().slice(0, 5); } };
  const out = [el('h3', {}, 'Next departures')];
  if (d.busy && !d.rows.length) { out.push(el('div', { class: 'line go-busy' }, 'Reading the timetable on this device…')); return [el('div', { class: 'card-section departures', dataset: { line: 'departures' } }, ...out)]; }
  if (!d.rows.length) { out.push(el('div', { class: 'line' }, d.none ? 'The timetable on this device has no stop here.' : 'Nothing leaves from here in the next 90 minutes.')); return [el('div', { class: 'card-section departures', dataset: { line: 'departures' } }, ...out)]; }
  const now = Date.now();
  // The city's own live feed, where it has one (transit/realtime.js): its alerts first, then each row's news.
  const al = d.live ? alertList(d.alerts) : null;
  if (al) out.push(al);
  out.push(el('ol', { class: 'dep-list' }, ...d.rows.map((r) => {
    const x = d.live ? r.rt : null;
    const when = x?.delay != null ? r.dep + x.delay * 1000 : r.dep;
    const mins = Math.round((when - now) / 60000);
    const gone = x?.cancelled || x?.skipped;
    // live: "+3" (late) or "on time"; scheduled: nothing (the line under the list says the times are scheduled)
    const news = x?.cancelled ? el('span', { class: 'live is-bad' }, 'cancelled') : x?.skipped ? el('span', { class: 'live is-bad' }, 'not stopping') : x?.delay != null ? el('span', { class: `live${x.delay >= 60 ? ' is-late' : ''}`, title: 'Live, from the city’s own feed' }, Math.abs(x.delay) < 60 ? 'on time' : `${x.delay > 0 ? '+' : '−'}${Math.round(Math.abs(x.delay) / 60)}`) : null;
    return el('li', { class: `dep-row${gone ? ' is-cancelled' : ''}`, dataset: { rt: x ? (x.cancelled ? 'cancelled' : x.skipped ? 'skipped' : x.delay != null ? String(x.delay) : 'none') : '' } },
      el('span', { class: 'dep-time' }, clockAt(r.dep)),
      el('span', { class: 'dep-in' }, gone ? '' : mins <= 0 ? 'now' : `${mins} min`),
      el('span', { class: 'line-chip', style: `background:${lineColor(r.route)};color:${lineText(r.route)}` }, lineLabel(r.route)),
      el('span', { class: 'dep-head' }, r.head ? `→ ${r.head}` : ''),
      news,
      r.platform ? el('span', { class: 'dep-plat' }, `platform ${r.platform}`) : null);
  })));
  const where = d.stops.length > 1 ? ` · ${d.stops.slice(0, 3).join(', ')}` : '';
  out.push(el('div', { class: 'line go-credit', dataset: { line: 'dep-source' } },
    d.live ? `${feedWords(d.source, d.live.at)} Rows without a mark: scheduled times from the timetable on this device${where}.`
      : d.feedError ? `Scheduled times from the timetable on this device${where} — the city’s live feed ${d.feedError}.`
        : `Scheduled times from the timetable on this device${where}.`));
  return [el('div', { class: 'card-section departures', dataset: { line: 'departures' } }, ...out)];
}

/** Has a way been asked for here (drawn, being found, or failed)? Then Getting there leads the details. */
function goActive(go) { return !!(go.route || go.transitPlan || go.transit); }

function goSection(p, go, units) {
  const lbl = (name, text) => [icon(name), el('span', { class: 'btn-label' }, text)];
  const shown = go.route && !go.route.busy && !go.route.error ? go.route : null;
  const planned = go.transitPlan?.result?.journeys?.[go.transitPlan.sel || 0] || null;
  const modeBtn = (mode) => {
    const t = go.times?.[mode];
    const text = shown && shown.mode === mode ? `${toMinutes(shown.seconds)} min` : fmtTravel(t) || MODES[mode];
    return el('button', { type: 'button', class: 'btn text with-icon small', dataset: { act: `route-${mode}` }, 'aria-pressed': 'false', 'aria-label': `${MODES[mode]}: ${text}. Show the way.`, title: `${MODES[mode]} — show the way`, onClick: () => go.onRoute(mode) }, ...lbl(mode, text));
  };
  // The way DRAWN to this place is the strip's Route button (its minutes; a second tap clears it) and the map's
  // pill (×): here it is not offered a second time (Jim, 2026-11-21: "button looking like twice"). The row
  // offers the OTHER ways, each with its minutes; all of them text buttons, so none looks like the strip's.
  const drawn = planned ? 'transit' : shown ? shown.mode : null;
  const out = [
    el('h3', {}, 'Getting there'),
    el('div', { class: 'go-modes' },
      drawn ? el('span', { class: 'go-label' }, 'Or') : null,
      drawn === 'walk' ? null : modeBtn('walk'), drawn === 'bike' ? null : modeBtn('bike'),
      (go.canPlan || go.canTransit) && drawn !== 'transit' ? el('button', { type: 'button', class: 'btn text with-icon small', dataset: { act: 'transit' }, 'aria-pressed': 'false', title: 'Journeys by public transport', onClick: () => go.onTransit() }, ...lbl('transit', planned ? `${toMinutes((planned.arr - planned.dep) / 1000)} min` : go.times?.transit ? fmtTravel(go.times.transit) : go.canPlan ? 'Transit' : 'Transit times')) : null,
      // Driving (Jim, 2026-11-22): eumaps has no driving routes yet — a hand-off to Google Maps, said on the button.
      el('a', { class: 'btn text with-icon small', dataset: { act: 'drive' }, href: directionsUrl(p, 'drive'), target: '_blank', rel: 'noopener', title: 'Driving directions open in Google Maps, from where you are — eumaps has no driving routes of its own yet' }, ...lbl('car', 'Drive (in Google Maps)'))),
    // Transit never just vanishes: where neither a timetable nor a server can answer, that is said, with what to do.
    !(go.canPlan || go.canTransit) && drawn !== 'transit' ? el('div', { class: 'line go-no-transit', dataset: { line: 'no-transit' } },
      icon('transit'), el('span', {}, go.transitWhy || 'Transit: no timetable for this city is on this device.'),
      go.onGetTimetable ? el('button', { type: 'button', class: 'btn text small', dataset: { act: 'get-timetable' }, onClick: () => go.onGetTimetable() }, 'Get one') : null,
      el('a', { class: 'btn text small', dataset: { act: 'transit-google' }, href: directionsUrl(p, 'transit'), target: '_blank', rel: 'noopener' }, 'Transit in Google Maps')) : null,
    // Where the way starts, said before the steps — and changed here (2026-11-22: it was only in the legend).
    go.fromName ? el('div', { class: 'line go-from', dataset: { line: 'go-from' } }, 'From: ', el('b', {}, go.fromName),
      go.onChangeFrom ? el('button', { type: 'button', class: 'btn text small', dataset: { act: 'change-from' }, title: 'Start from where you are, from the middle of the map, or from another place', onClick: () => go.onChangeFrom() }, 'Change') : null) : null,
    !drawn && (go.routeHint || go.canTransit || go.canPlan) ? el('p', { class: 'note go-hint' }, [go.routeHint, go.canPlan ? `Transit from the timetable on this device${go.liveHost ? `; live delays are asked of ${go.liveHost}, once per tap` : ''}.` : go.canTransit ? `Transit times asks ${go.transitHost}, once per tap.` : null].filter(Boolean).join(' ')) : null,
  ];
  if (go.route?.busy) out.push(el('div', { class: 'line go-busy' }, 'Finding the way…'));
  if (go.route?.error) out.push(el('div', { class: 'line go-error' }, go.route.error));
  if (shown) {
    out.push(el('div', { class: 'go-route', dataset: { src: shown.src } },
      el('div', { class: 'line' }, el('b', {}, `${MODES[shown.mode]}: ${toMinutes(shown.seconds)} min · ${fmtDistance(shown.metres, units)}`)),
      el('ol', { class: 'go-steps' }, ...shown.steps.map((s) => el('li', {}, stepLine(s, units)))),
      shown.credit ? el('div', { class: 'line go-credit' }, shown.credit) : el('div', { class: 'line go-credit' }, 'From OpenStreetMap’s streets, worked out on this device. No hills, no waiting at crossings.')));
  }
  if (go.transitPlan) out.push(el('div', { class: 'go-transit go-plan' }, ...renderTransitPlan(go.transitPlan, { tz: go.tz, units, fmtDist: fmtDistance, on: { onWhen: go.onTransitWhen, onSelect: go.onSelectJourney } })));
  const tr = go.transit;
  if (tr?.busy) out.push(el('div', { class: 'line go-busy' }, 'Asking for departures…'));
  if (tr?.error) out.push(el('div', { class: 'line go-error' }, tr.error));
  if (tr?.journeys) {
    out.push(el('div', { class: 'go-transit' },
      tr.journeys.length
        ? tr.journeys.map((j) => el('div', { class: `journey${j.cancelled ? ' is-cancelled' : ''}` },
          el('div', { class: 'line' }, journeyLine(j), j.live ? el('span', { class: 'live', title: 'Includes live running information' }, 'live') : null, j.cancelled ? el('span', { class: 'closed' }, ' · cancelled') : null),
          j.from ? el('div', { class: 'line sub' }, `from ${j.from}${j.track ? `, platform ${j.track}` : ''} · arrive ${clock(j.end, go.tz)}`) : null))
        : el('div', { class: 'line' }, 'No transit data here — this server knows no journey to this place now.'),
      tr.walk ? el('div', { class: 'line sub' }, `On foot all the way: ${toMinutes(tr.walk.seconds)} min.`) : null,
      el('div', { class: 'line go-credit' }, tr.credit)));
  }
  out.push(el('div', { class: 'go-handoff' },
    el('span', { class: 'go-label' }, 'In Google Maps'),
    ...['walk', 'bike', 'transit'].map((m) => el('a', { class: 'btn text with-icon small', dataset: { act: `dir-${m}` }, href: directionsUrl(p, m), target: '_blank', rel: 'noopener', title: `Directions in Google Maps, ${{ walk: 'on foot', bike: 'by bike', transit: 'by public transport' }[m]}, from where you are` }, ...lbl(m, { walk: 'Walk', bike: 'Bike', transit: 'Transit' }[m])))));
  if (go.canOrigin) out.push(el('div', { class: 'card-more-actions' }, el('button', { type: 'button', class: 'btn text small', dataset: { act: 'origin' }, title: go.isOrigin ? 'Measure the list from you, or the middle of the search, again' : 'Measure every listed place from this spot (a hotel, a meeting point)', onClick: () => go.onOrigin() }, go.isOrigin ? 'Stop measuring from here' : 'Minutes from here')));
  return out;
}

/** A moment as the clock where the places are reads it (HH:MM). */
function clock(ms, tz) {
  try { return new Intl.DateTimeFormat('en-GB', { hour: '2-digit', minute: '2-digit', hourCycle: 'h23', ...(tz ? { timeZone: tz } : {}) }).format(new Date(ms)); } catch { return new Date(ms).toTimeString().slice(0, 5); }
}

/**
 * The legend: first the KEY — each kind of dot drawn as the map draws it, with its meaning in
 * words (markers.js legendKey) after the colour of each kind of place, then a
 * sentence each on size, opacity, colour, names, order (markers.js legendLines).
 */
export function renderLegend(container, lines, { onClose, cats = null, key = [] }) {
  container.replaceChildren(
    el('div', { class: 'legend-head' }, el('h2', {}, 'What the map shows'), el('button', { type: 'button', class: 'icon-btn ghost', 'aria-label': 'Close', title: 'Close', onClick: onClose }, icon('close'))),
    el('div', { class: 'legend-body' },
      // A dot's colour is its kind of place, always: one per kind, named, first.
      cats ? el('h3', {}, 'Colour: the kind of place') : null,
      cats ? el('ul', { class: 'legend-key legend-cats', 'aria-label': 'Kinds of place' }, ...cats.map((c) => el('li', { dataset: { cat: c.id } }, el('span', { class: 'key-dot' }, dot({ color: c.color, cls: 'dot-cat' })), el('span', { class: 'legend-cat' }, c.label)))) : null,
      key.length ? el('h3', {}, 'Filled, size and ring') : null,
      key.length ? el('ul', { class: 'legend-key', 'aria-label': 'Key' }, ...key.map((k) => el('li', { dataset: { key: k.id } }, el('span', { class: 'key-dot' }, dot({ ...k, cls: `dot-${k.id}` })), el('span', {}, k.label)))) : null,
      ...lines.map(([title, text]) => el('p', { dataset: { line: title.toLowerCase() } }, el('b', {}, `${title}. `), text))),
  );
}

// ── THE FAMILY'S CHIP ─────────────────────────────────────────────────────
/**
 * eumeter's chip after a metric is recorded, for eumaps' words after an act (eu-look EuChip.kt;
 * Jim, 2026-11-21: "chips and notices should look like eumeter's"): a rounded bubble on the
 * raised surface, the words in the quiet colour, and — where the act can be taken back — "Undo"
 * after a hairline. Several stack (newest last, at most 3); each goes after `lifeMs`, on a tap of
 * its words, or when swiped sideways. The words stay selectable. ONE component: every notice of
 * an act in eumaps is one of these (the status line on the map is for what the app is doing).
 */
export class Chips {
  constructor(host, { lifeMs = 6000, max = 3 } = {}) { this.host = host; this.lifeMs = lifeMs; this.max = max; }
  /** A plain word: a tap or a swipe puts it away. */
  say(text) { return this.add(text, null, null); }
  /** A word with a way back: pressing `action` runs `undo` once and the chip goes. */
  offer(text, undo, action = 'Undo') { return this.add(text, action, undo); }
  /** Something that did NOT happen: it stays until it is tapped or swiped away (never timed out unseen). */
  warn(text, action = null, run = null) { return this.add(text, action, run, { sticky: true }); }
  add(text, action, run, { sticky = false } = {}) {
    if (!this.host) return null;
    const chip = el('div', { class: `eu-chip${sticky ? ' is-warn' : ''}`, role: sticky ? 'alert' : 'status' });
    const go = () => { clearTimeout(chip.timer); chip.remove(); };
    const words = el('span', { class: 'eu-chip-text' }, text);
    if (!action || sticky) words.addEventListener('click', () => { if (!window.getSelection()?.toString()) go(); });
    chip.append(words);
    if (action) chip.append(el('span', { class: 'eu-chip-rule', 'aria-hidden': 'true' }), el('button', { type: 'button', class: 'eu-chip-act', dataset: { act: 'chip-action' }, onClick: () => { go(); run?.(); } }, action));
    // Swiped sideways, it goes (80 px, as eumeter's).
    let x0 = null, dx = 0;
    chip.addEventListener('pointerdown', (e) => { if (e.target.closest('.eu-chip-act')) return; x0 = e.clientX; dx = 0; });
    chip.addEventListener('pointermove', (e) => { if (x0 == null) return; dx = e.clientX - x0; if (Math.abs(dx) > 6) chip.style.transform = `translateX(${dx}px)`; });
    const end = () => { if (x0 == null) return; x0 = null; if (Math.abs(dx) > 80) go(); else chip.style.transform = ''; };
    chip.addEventListener('pointerup', end); chip.addEventListener('pointercancel', end); chip.addEventListener('pointerleave', end);
    if (!sticky) chip.timer = setTimeout(go, this.lifeMs);
    this.host.append(chip);
    while (this.host.children.length > this.max) { clearTimeout(this.host.firstChild.timer); this.host.firstChild.remove(); }
    return chip;
  }
}

// ── the gear's menu ───────────────────────────────────────────────────────
// docs/FAMILY_UI.md §6: the few settings worth changing without leaving the map — each of them also in
// Settings. Text only, one line each. A choice shows what is chosen in the accent and unfolds on a tap;
// "Open settings" is always last, under a divider.
export const MAP_STYLES = BASE_MAPS.map((b) => [b.id, b.label]); // the same names as the Layers sheet (layers.js)
export const DISTANCE_UNITS = [['auto', 'My locale'], ['metric', 'Kilometres'], ['imperial', 'Miles']];
export const TRAVEL_MODES = [['walk', 'On foot'], ['bike', 'By bike'], ['transit', 'By transit']];
export function renderGearMenu(container, { prefs, onChange, onOpenSettings, keep = null, saved = null, recent = null, mark = null }) {
  let unfolded = null;
  const draw = () => {
    const choice = (key, label, options) => {
      const current = options.find(([v]) => v === prefs[key]) || options[0];
      const head = el('button', { type: 'button', class: 'menu-item', role: 'menuitem', 'aria-expanded': String(unfolded === key), dataset: { pref: key }, onClick: () => { unfolded = unfolded === key ? null : key; draw(); } },
        el('span', { class: 'menu-label' }, label), el('span', { class: 'menu-value' }, current[1]));
      const under = unfolded !== key ? [] : options.map(([v, l]) =>
        el('button', { type: 'button', class: 'menu-item sub' + (v === current[0] ? ' is-on' : ''), role: 'menuitemradio', 'aria-checked': String(v === current[0]), dataset: { value: v }, onClick: () => { unfolded = null; onChange(key, v); draw(); } }, l));
      return [head, ...under];
    };
    container.replaceChildren(
      ...choice('mapStyle', 'Map style', MAP_STYLES),
      ...choice('units', 'Distances', DISTANCE_UNITS),
      ...choice('travelMode', 'Travel times', TRAVEL_MODES),
      // Places that came live can be held on the device for a trip (keep.js). Ghosted, not hidden,
      // where there is nothing live to keep (a baked region, or nothing loaded yet).
      ...(keep ? [el('button', { type: 'button', class: 'menu-item', role: 'menuitem', disabled: keep.enabled ? null : true, 'aria-disabled': String(!keep.enabled), title: 'Hold the places of the searched area on this device, for use without a connection', dataset: { act: 'keep' }, onClick: () => { if (keep.enabled) keep.onKeep(); } }, 'Save this area for offline')] : []),
      // The visible door to what a long press on the map does: a spot marked where the map's middle is (its card: the way there, measure from here, save).
      ...(mark ? [el('button', { type: 'button', class: 'menu-item', role: 'menuitem', dataset: { act: 'mark' }, title: 'The same as holding a finger on the map', onClick: () => mark.onMark() }, 'Mark the middle of the map')] : []),
      // Places a person saved from a card: ghosted while there are none.
      ...(saved ? [el('button', { type: 'button', class: 'menu-item', role: 'menuitem', disabled: saved.count ? null : true, 'aria-disabled': String(!saved.count), dataset: { act: 'saved' }, onClick: () => { if (saved.count) saved.onOpen(); } }, 'Saved places')] : []),
      // Places opened lately (on this device only): ghosted while there are none.
      ...(recent ? [el('button', { type: 'button', class: 'menu-item', role: 'menuitem', disabled: recent.count ? null : true, 'aria-disabled': String(!recent.count), dataset: { act: 'recent' }, onClick: () => { if (recent.count) recent.onOpen(); } }, 'Recent places')] : []),
      el('hr', { class: 'menu-rule' }),
      el('button', { type: 'button', class: 'menu-item', role: 'menuitem', dataset: { open: 'settings' }, onClick: onOpenSettings }, 'Open settings'),
    );
  };
  draw();
}

// ── settings ──────────────────────────────────────────────────────────────
/**
 * Settings › Transit: the city timetables kept on this device, and the picker that gets one.
 * Downloaded one city at a time on a tap (transit/shelf.js); the list of cities is read only when
 * the picker is opened. Nothing refreshes by itself — a city in its last week says so, with Refresh.
 * t: { kept, catalogue: null | { busy } | { ok, url, cities } | { ok: false, url, why }, host,
 *      busy: { id: 0–1 }, notes: { id: text }, now, onOpen(), onGet(entry), onRemove(id), onRefresh(id), onKeepUp(id, on) }
 */
export function renderTimetables(t) {
  if (!t) return [];
  const now = t.now || Date.now();
  const busy = t.busy || {}, notes = t.notes || {};
  const credit = (c) => (c.sources || []).map((x) => `${x.name}${x.licence ? `, ${x.licence}` : ''}`).join('; ');
  const progress = (id) => (id in busy ? el('p', { class: 'note', dataset: { line: `tt-busy-${id}` } }, busy[id] > 0 ? `Downloading… ${Math.round(busy[id] * 100)} %` : 'Downloading…') : null);
  const note = (id) => (notes[id] ? el('p', { class: 'note', dataset: { line: `tt-note-${id}` } }, notes[id]) : null);
  const cat = t.catalogue && t.catalogue.ok ? t.catalogue : null;
  const out = [];
  for (const c of t.kept || []) {
    const st = cityState(c, now), newer = cat ? newerIn(cat, c) : null;
    const until = shelfDay(st.end, now);
    const when = st.state === 'ended' ? `Ended ${until}` : st.state === 'ending' ? `Ends ${until}` : st.state === 'early' ? `From ${shelfDay(c.start, now)} to ${until}` : `Until ${until}`;
    const wantsRefresh = st.state === 'ending' || st.state === 'ended' || !!newer;
    out.push(el('div', { class: 'tt-city', dataset: { city: c.id } },
      el('div', { class: 'kept-row' },
        el('span', { class: 'kept-name' }, el('strong', {}, c.name), ` · ${when}${newer ? ` — a newer one runs to ${shelfDay(newer.end, now)}` : ''}`),
        el('span', { class: 'tt-acts' },
          wantsRefresh ? el('button', { type: 'button', class: 'btn tonal small', dataset: { act: 'tt-refresh', city: c.id }, disabled: c.id in busy ? true : null, onClick: () => t.onRefresh(c.id) }, 'Refresh') : null,
          el('button', { type: 'button', class: 'btn text small', dataset: { act: 'tt-remove', city: c.id }, disabled: c.id in busy ? true : null, onClick: () => t.onRemove(c.id) }, 'Remove'))),
      // Kept: stays until removed. Not kept (got because you were here): goes after awayDays days away.
      el('label', { class: 'check' }, el('input', { type: 'checkbox', checked: isKept(c), dataset: { act: 'tt-kept', city: c.id }, onChange: (e) => t.onKept?.(c.id, e.target.checked) }), ' Keep on this device'),
      isKept(c)
        ? el('label', { class: 'check' }, el('input', { type: 'checkbox', checked: !!c.keepUp, dataset: { act: 'tt-keep', city: c.id }, onChange: (e) => t.onKeepUp(c.id, e.target.checked) }), ' Keep up to date')
        : el('p', { class: 'note', dataset: { line: `tt-away-${c.id}` } }, `Got because you were here. Removed after ${TIMETABLES.awayDays} days away${t.here && inBox(c, t.here.lat, t.here.lon) ? ' — you are in it now; while you are, it refreshes itself in its last week' : c.seen ? ` — last here ${new Date(c.seen).toLocaleDateString('en-GB', { day: 'numeric', month: 'short' })}` : ''}.`),
      el('p', { class: 'note' }, `${sizeWords(c.bytes)} on this device${credit(c) ? ` · ${credit(c)}` : ''}`),
      progress(c.id), note(c.id)));
  }
  out.push(el('p', { class: 'note', dataset: { line: 'transit-cities' } }, (t.kept || []).length
    ? `Journeys and “By transit” minutes in these cities are worked out on this device from scheduled times; nothing is sent. The city you are in comes by itself once eumaps knows where you are, and refreshes itself in its last week while you are there; a kept city refreshes when you tap Refresh (or with “Keep up to date”).`
    : 'No timetable is on this device yet. Once eumaps knows where you are (the location button), the timetable of the city you are in comes by itself, if there is one; or get one for any city below. Journeys there are then worked out on this device, with no connection; elsewhere transit needs a transit server (below) or the Google Maps hand-off.'));
  const keptIds = new Set((t.kept || []).map((c) => c.id));
  const pick = el('details', { class: 'more', dataset: { line: 'tt-picker' }, open: t.catalogue ? true : null },
    el('summary', { onClick: () => { if (!t.catalogue) t.onOpen(); } }, 'Timetables for a city'));
  if (!t.catalogue) pick.append(el('p', { class: 'note' }, `Opening this reads the list of cities from ${t.host}.`));
  else if (t.catalogue.busy) pick.append(el('p', { class: 'note' }, `Reading the list from ${t.host}…`));
  else if (!t.catalogue.ok) pick.append(el('p', { class: 'note', dataset: { line: 'tt-error' } }, `The list of timetables could not be read from ${t.host}: ${t.catalogue.why}.`),
    el('button', { type: 'button', class: 'btn text small', dataset: { act: 'tt-retry' }, onClick: () => t.onOpen() }, 'Try again'));
  else {
    const rows = cat.cities.filter((c) => !keptIds.has(c.id));
    if (!rows.length) pick.append(el('p', { class: 'note' }, cat.cities.length ? 'Every city on the list is on this device.' : 'The list is empty.'));
    for (const c of rows) {
      const st = cityState(c, now);
      pick.append(el('div', { class: 'tt-city', dataset: { offer: c.id } },
        el('button', { type: 'button', class: 'btn tonal small', dataset: { act: 'tt-get', city: c.id }, disabled: c.id in busy ? true : null, onClick: () => t.onGet(c) }, `Get ${c.name} timetable · ${sizeWords(c.bytes)}`),
        el('p', { class: 'note' }, `${st.state === 'ended' ? `Ended ${shelfDay(st.end, now)}` : `Until ${shelfDay(st.end, now)}`}${credit(c) ? ` · ${credit(c)}` : ''}`),
        progress(c.id), note(c.id)));
    }
    pick.append(el('p', { class: 'note' }, `Downloaded once from ${t.host} when you tap Get, checked, then kept on this device until you remove it.`));
  }
  out.push(pick);
  return out;
}

export function renderSettings(container, { prefs, usage, usageError, cacheInfo, proxyConfigured, onChange, onClose, onClearCache, onRefreshUsage, onTeach, unknownTerms, kept = [], liveDefaults = [], onRemoveKept = () => {}, graphInfo = '', onWithdraw = () => {}, taught = [], onForget = () => {}, namesInfo = '', timetables = null, routinePlaces = null, record = null, focus = '' }) {
  const field = (label, input) => el('div', {}, el('label', {}, label), input);
  container.replaceChildren(
    el('div', { class: 'grab', 'aria-hidden': 'true' }),
    el('div', { class: 'sheet-head' }, el('h2', {}, 'Settings'), el('button', { type: 'button', class: 'icon-btn ghost', 'aria-label': 'Close', title: 'Close', onClick: onClose }, icon('close'))),
    el('div', { class: 'sheet-body' },
      field('Map style', (() => {
        const s = el('select', { onChange: (e) => onChange('mapStyle', e.target.value) });
        for (const [v, l] of MAP_STYLES) s.append(el('option', { value: v, selected: prefs.mapStyle === v }, l));
        return s;
      })()),
      el('label', { class: 'check' }, el('input', { type: 'checkbox', checked: prefs.tones !== false, dataset: { pref: 'tones' }, onChange: (e) => onChange('tones', e.target.checked) }), ' Tones follow the day and seasons'),
      field('Distances', (() => {
        const s = el('select', { onChange: (e) => onChange('units', e.target.value) });
        for (const [v, l] of [['auto', 'Follow my locale'], ['metric', 'Kilometres'], ['imperial', 'Miles']]) s.append(el('option', { value: v, selected: prefs.units === v }, l));
        return s;
      })()),
      el('h3', {}, 'Places'),
      el('p', { class: 'note' }, `A baked food layer (bake/bake.py) is a folder of OpenStreetMap food places served as plain files: where it covers, a whole city loads in one quick download and Overpass is left alone. Leave empty for the layer bundled with the app and eumaps’ own published one (${HOSTED_LAYER}) — whichever was baked later.`),
      field('Food layer address', el('input', { type: 'url', value: prefs.foodLayerUrl || '', placeholder: HOSTED_LAYER, dataset: { pref: 'foodLayerUrl' }, onChange: (e) => onChange('foodLayerUrl', e.target.value.trim()) })),
      // Outside a baked layer places are asked of public OpenStreetMap (Overpass) servers, in this order.
      el('details', { class: 'more', open: prefs.liveEndpoints ? true : null },
        el('summary', {}, 'Live OpenStreetMap servers'),
        el('p', { class: 'note' }, 'Where no food layer covers, places are asked of these servers: one request per search, the first that answers; one that refuses is left alone for a while and the next is asked. One address per line, in the order to try. Leave empty for the built-in list.'),
        field('Server addresses', el('textarea', { rows: String(Math.max(3, liveDefaults.length)), spellcheck: 'false', autocapitalize: 'off', placeholder: liveDefaults.join('\n'), dataset: { pref: 'liveEndpoints' }, onChange: (e) => onChange('liveEndpoints', e.target.value.trim()) }, prefs.liveEndpoints || '')),
      ),
      el('h3', {}, 'Getting there'),
      el('p', { class: 'note' }, `${graphInfo} Minutes are worked out at ${ROUTE.speeds.walkKmh} km/h on foot (stairs at half) and ${ROUTE.speeds.bikeKmh} km/h by bike (${ROUTE.speeds.bikeUnpavedKmh} on loose ground); where no street network is on this device they are estimates — the straight-line distance × ${ROUTE.detour} — and say “about”.`),
      field('Travel times on the list', (() => {
        const s = el('select', { dataset: { pref: 'travelMode' }, onChange: (e) => onChange('travelMode', e.target.value) });
        for (const [v, l] of TRAVEL_MODES) s.append(el('option', { value: v, selected: (prefs.travelMode || 'walk') === v }, l));
        return s;
      })()),
      // TRANSIT: timetables baked into the app (journeys worked out here), and the one opt-in that asks a server.
      el('h3', {}, 'Transit'),
      ...renderTimetables(timetables),
      // A city's OWN live feeds (GTFS-Realtime), where its timetable came with them: nothing about you is sent.
      el('label', { class: 'check' }, el('input', { type: 'checkbox', checked: prefs.transitFeeds !== false, dataset: { pref: 'transitFeeds' }, onChange: (e) => onChange('transitFeeds', e.target.checked) }), ' Live times from a city’s own feed'),
      el('p', { class: 'note', dataset: { line: 'transit-feeds' } }, 'Where a city’s timetable comes with its operator’s live feed, eumaps downloads that feed — the whole of it, as any visitor would — while a journey or a stop’s departures are open, at most once a minute, and shows delays, cancellations and service alerts with how old they are. Nothing about you, your position or your journey is sent. Without a connection, the scheduled times.'),
      el('label', { class: 'check' }, el('input', { type: 'checkbox', checked: !!prefs.transitLive, dataset: { pref: 'transitLive' }, onChange: (e) => onChange('transitLive', e.target.checked) }), ' Live delays and alternatives'),
      el('p', { class: 'note', dataset: { line: 'transit-live' } }, `When you open a transit journey, asks ${hostOf(liveServer({ ...prefs, transitLive: true }) || ROUTE.services.transit.suggest)} once: the journey’s first and last STOP and its time — not where you are, not where you are going, not who you are. It answers with delays, cancellations, platform changes and a live alternative; if it cannot, the scheduled times stay. The server is the “Transit journeys server” below${prefs.transitUrl ? '' : ' (empty: Transitous, a community-run service for open-source apps — transitous.org)'}.`),
      // Transitous asks the apps that use it to name a contact; on the web build this page is what names it.
      el('p', { class: 'note', dataset: { line: 'transit-contact' } }, `eumaps is open source and non-commercial; its contact for transit servers: ${TRANSITOUS_CONTACT}.`),
      // Servers are asked only on a tap, after saying what is sent. Their addresses are settings, like the live servers'.
      el('details', { class: 'more', dataset: { line: 'servers' }, open: focus === 'names' || prefs.routeWalkUrl || prefs.routeBikeUrl || prefs.transitUrl || prefs.nameSearchUrl || Object.keys(prefs.routeConsent || {}).length ? true : null },
        el('summary', {}, 'Routing, transit and place-name servers'),
        el('p', { class: 'note' }, 'Where no street network is on this device, eumaps can ask a routing server — only when you tap “Get exact minutes” or a route button, one request per tap, and only after telling you what is sent to whom. Switched off, those taps use the estimate and the Google Maps hand-off instead.'),
        el('label', { class: 'check' }, el('input', { type: 'checkbox', checked: prefs.routeAsk !== false, dataset: { pref: 'routeAsk' }, onChange: (e) => onChange('routeAsk', e.target.checked) }), ' Allow asking a routing server (walking, cycling)'),
        field('Walking routes server', el('input', { type: 'url', value: prefs.routeWalkUrl || '', placeholder: ROUTE.services.walk.url, dataset: { pref: 'routeWalkUrl' }, onChange: (e) => onChange('routeWalkUrl', e.target.value.trim()) })),
        field('Cycling routes server', el('input', { type: 'url', value: prefs.routeBikeUrl || '', placeholder: ROUTE.services.bike.url, dataset: { pref: 'routeBikeUrl' }, onChange: (e) => onChange('routeBikeUrl', e.target.value.trim()) })),
        el('p', { class: 'note' }, 'An OSRM server’s address up to its profile (…/routed-foot). Empty = the built-in one: the OpenStreetMap community’s routing server run by FOSSGIS — at most one request a second, no heavy use.'),
        el('label', { class: 'check', style: 'margin-top:10px' }, el('input', { type: 'checkbox', checked: prefs.transitAsk !== false, dataset: { pref: 'transitAsk' }, onChange: (e) => onChange('transitAsk', e.target.checked) }), ' Allow asking a transit server'),
        field('Transit journeys server', el('input', { type: 'url', value: prefs.transitUrl || '', placeholder: 'none set', dataset: { pref: 'transitUrl' }, onChange: (e) => onChange('transitUrl', e.target.value.trim()) })),
        el('p', { class: 'note' }, 'The address of a MOTIS “plan” service. None is built in: the community-run Transitous asks the apps that use it to be open source, non-commercial, and to name a contact — your call to make for this device.'),
        prefs.transitUrl ? null : el('button', { type: 'button', class: 'btn text small', dataset: { act: 'use-transitous' }, onClick: () => onChange('transitUrl', ROUTE.services.transit.suggest) }, 'Use Transitous'),
        field('Timetables address', el('input', { type: 'url', value: prefs.timetablesUrl || '', placeholder: timetables?.home || '', dataset: { pref: 'timetablesUrl' }, onChange: (e) => onChange('timetablesUrl', e.target.value.trim()) })),
        el('p', { class: 'note' }, 'Where the list of city timetables (catalogue.json, written by bake/bake_transit.py) is read from — when you open “Timetables for a city” or tap Refresh, and at most once a day while eumaps knows where you are (to find the city you are in; where you are is not sent). Empty = eumaps’ own.'),
        // Finding a town, a street or a place by name where no gazetteer is on the device (names.js).
        el('label', { class: 'check', style: 'margin-top:10px' }, el('input', { type: 'checkbox', checked: prefs.nameAsk !== false, dataset: { pref: 'nameAsk' }, onChange: (e) => onChange('nameAsk', e.target.checked) }), ' Allow asking a place-name server'),
        field('Place-name search server', el('input', { type: 'url', value: prefs.nameSearchUrl || '', placeholder: 'none set', dataset: { pref: 'nameSearchUrl' }, onChange: (e) => onChange('nameSearchUrl', e.target.value.trim()) })),
        el('p', { class: 'note' }, `${namesInfo} None is built in: until one is set here, names elsewhere are not searched. With one, “Search place names” under a search asks it — only on that tap, only the words you typed, one request, the answer kept on this device; never while you type. Once you have agreed to it, it is also asked which region a searched area is in where this device knows only the country (the area’s middle, to about 1 km, once per area, kept a year) — that is what makes a regional kitchen “local”. Any server that answers Nominatim’s “search” works here.`),
        // Opt-in, like Transitous: the public service's conditions, in two short lines, then the button.
        ...(prefs.nameSearchUrl ? [] : [
          el('p', { class: 'note', dataset: { line: 'osm-names-1' } }, 'OpenStreetMap’s name search (Nominatim) is run by the OpenStreetMap Foundation for light use: at most one request a second, no auto-complete.'),
          el('p', { class: 'note', dataset: { line: 'osm-names-2' } }, `It may ask apps to stop using it, and it is not for building into apps as a general lookup — your call to make for this device (${ROUTE.services.names.about}).`),
          el('button', { type: 'button', class: 'btn text small', dataset: { act: 'use-osm-names' }, onClick: () => onChange('nameSearchUrl', ROUTE.services.names.suggest) }, 'Use OpenStreetMap’s name search'),
        ]),
        ...Object.entries(prefs.routeConsent || {}).map(([host, when]) => el('div', { class: 'kept-row', dataset: { consent: host } },
          el('span', { class: 'kept-name' }, `You agreed to ask ${host} · ${when}`),
          el('button', { type: 'button', class: 'btn text small', onClick: () => onWithdraw(host) }, 'Withdraw'))),
      ),
      // The Google proxy is optional and usually unset: it waits behind "More" until someone has one.
      el('details', { class: 'more', open: proxyConfigured ? true : null },
        el('summary', {}, 'Google ratings (needs a server your group runs)'),
        el('p', { class: 'note' }, 'Optional. The proxy holds the Google key and the shared cache; nothing Google-related happens without it. Everything from OpenStreetMap works either way.'),
        field('Proxy address', el('input', { type: 'url', value: prefs.proxyUrl || '', placeholder: 'https://eumaps-proxy.example.workers.dev', onChange: (e) => onChange('proxyUrl', e.target.value.trim()) })),
        field('Group key', el('input', { type: 'password', value: prefs.proxyKey || '', autocomplete: 'off', onChange: (e) => onChange('proxyKey', e.target.value.trim()) })),
        el('label', { class: 'check', style: 'margin-top:10px' }, el('input', { type: 'checkbox', checked: prefs.googleSearch !== false, disabled: !proxyConfigured, onChange: (e) => onChange('googleSearch', e.target.checked) }), ' Ask Google too (free IDs-only search, ranks shown as evidence)'),
        el('label', { class: 'check' }, el('input', { type: 'checkbox', checked: prefs.lazyRatings !== false, disabled: !proxyConfigured, onChange: (e) => onChange('lazyRatings', e.target.checked) }), ' Load ratings and hours as results scroll into view (1,000 free a month for the whole group)'),
      ),
      proxyConfigured ? el('h3', {}, 'Usage this month') : null,
      proxyConfigured ? renderUsage(usage, usageError, onRefreshUsage) : null,
      unknownTerms?.length && proxyConfigured && usage?.features?.learning ? el('div', {}, el('h3', {}, 'Teach eumaps'), el('p', { class: 'note' }, `“${unknownTerms.join('”, “')}” isn’t in the knowledge files yet.`), el('button', { type: 'button', class: 'btn tonal small', onClick: () => onTeach(unknownTerms) }, 'Ask Claude what it means')) : null,
      taught.length ? el('h3', {}, 'Words you taught eumaps') : null,
      ...taught.map((t) => el('div', { class: 'kept-row', dataset: { taught: t.token } },
        el('span', { class: 'kept-name' }, `“${t.token}” means ${t.label}`),
        el('button', { type: 'button', class: 'btn text small', onClick: () => onForget(t.token) }, 'Forget'))),
      // eumeter's routines (Android app only, family.js): off until the person turns it on.
      ...(routinePlaces ? [
        el('h3', {}, 'eumeter'),
        el('label', { class: 'check' }, el('input', { type: 'checkbox', checked: !!routinePlaces.on, dataset: { pref: 'routinePlaces' }, onChange: (e) => onChange('routinePlaces', e.target.checked) }), ' Saved places for eumeter’s routines'),
        el('p', { class: 'note', dataset: { line: 'routine-places' } }, `eumeter can run a routine when you arrive at or leave one of your saved places${routinePlaces.count ? ` (${routinePlaces.count} now)` : ''}. Only a place’s name and the moment are told to eumeter on this phone — never where it is or where you are. ${record?.recording ? 'With “Record where I go” on, it works with eumaps closed too.' : 'It works while the map follows you (◎, with eumaps open) — and with eumaps closed once “Record where I go” is on.'}`),
      ] : []),
      // "Record where I go" (Android app only, record.js): off until the person says yes.
      ...(record ? [
        el('h3', {}, 'Where I go'),
        el('label', { class: 'check' }, el('input', { type: 'checkbox', checked: !!record.wanted, dataset: { pref: 'record' }, onChange: (e) => record.onSet(e.target.checked) }), ' Record where I go'),
        el('p', { class: 'note', dataset: { line: 'record' } }, record.recording
          ? `Recording: a point a few times an hour at most, only when you move, with no GPS of its own. ${record.keptWords}`
          : record.wanted
            ? `Waiting for Android: eumaps may not have your location ${record.foreground ? `all the time (“${record.allTheTime}”)` : 'at all'}, so nothing is recorded yet.`
            : `eumaps can keep where you have been, to look back at a day on the map, and so eumeter’s routines can notice a saved place with eumaps closed. ${record.keptWords}`),
        // Start again after a restart: the person's choice (asked once when recording begins). Ghosted while recording is off — a restart does nothing then.
        el('label', { class: 'check', title: record.wanted ? null : 'Only while “Record where I go” is on' },
          el('input', { type: 'checkbox', checked: record.boot === true, disabled: !record.wanted, dataset: { pref: 'record-boot' }, onChange: (e) => record.onBoot?.(e.target.checked) }),
          ' Start again after the phone restarts'),
        record.wanted && !record.recording ? el('button', { type: 'button', class: 'btn tonal small', dataset: { act: 'record-steps' }, onClick: record.onSteps }, record.foreground ? `Allow all the time` : 'Open Android’s settings') : null,
        record.days ? el('button', { type: 'button', class: 'btn text small', dataset: { act: 'record-days' }, onClick: record.onOpenDays }, `Where I’ve been · ${record.days} day${record.days === 1 ? '' : 's'}`) : null,
      ] : []),
      el('h3', {}, 'On this device'),
      el('p', { class: 'note' }, cacheInfo),
      el('button', { type: 'button', class: 'btn text small', onClick: onClearCache }, 'Clear cached map data'),
      kept.length ? el('h3', {}, 'Kept areas') : null,
      kept.length ? el('p', { class: 'note' }, 'Places held on this device: searchable with no connection, never fetched again by themselves, and not removed by clearing the cache.') : null,
      ...kept.map((k) => el('div', { class: 'kept-row', dataset: { kept: k.id } },
        el('span', { class: 'kept-name' }, `${k.name} · ${k.places} place${k.places === 1 ? '' : 's'} · ${keptDay(k.keptAt)}`),
        el('button', { type: 'button', class: 'btn text small', onClick: () => onRemoveKept(k.id) }, 'Remove'))),
      el('h3', {}, 'What leaves this phone'),
      el('ul', { class: 'leaves' }, ...whatLeaves(prefs, liveDefaults, record).map((t) => el('li', {}, t))),
      el('p', { class: 'note', style: 'margin-top:16px' }, 'Places from OpenStreetMap: a baked layer where there is one, live servers elsewhere, cached per tile for a week. No account, no analytics. Saved places, taught words and what you searched stay on this device. Reviews are never downloaded — the Google Maps button hands you over.'),
      el('div', { class: 'motto' }, 'eumaps · part of the eu family'),
    ),
  );
}

/**
 * WHAT LEAVES THIS PHONE — every party eumaps can talk to, what each is told, and when.
 * Built from the settings as they stand, so the list is true for this device.
 */
export function whatLeaves(prefs = {}, liveDefaults = [], record = null) {
  const live = (String(prefs.liveEndpoints || '').split(/\s+/).filter(Boolean).length ? String(prefs.liveEndpoints).split(/\s+/).filter(Boolean) : liveDefaults).map(hostOf);
  const hosts = (ids) => [...new Set(ids.map((id) => serviceUrl(prefs, id)).filter(Boolean).map(hostOf))];
  const routing = prefs.routeAsk === false ? [] : hosts(['walk', 'bike']);
  const transit = prefs.transitAsk === false ? [] : hosts(['transit']);
  const names = prefs.nameAsk === false ? [] : hosts(['names']);
  const consent = Object.keys(prefs.routeConsent || {});
  const out = [
    'Nothing, for walking and cycling minutes and routes where a street network is on this device (the baked regions): they are worked out here.',
    'Nothing, for estimates (“about N min”): arithmetic on this device.',
    'The map picture: the tile server (OpenFreeMap) is asked for the map tiles of what you look at.',
    `Places outside a baked layer: on an explicit search, the searched rectangle goes to one public OpenStreetMap server${live.length ? ` (${live.join(', ')})` : ''} — with it, for a search beyond food, WHICH kinds of place were asked for (as OpenStreetMap tags) or the one word of a name search; never your words as typed.`,
    'Nothing, for which country a searched area is in: a small map of the world’s countries is part of the app, and a baked region names itself. (It decides whose words stand on the signs, what a kind of shop sells there and which clock opening hours run on.)',
    'Nothing, for finding a town, a street or a place by name inside a baked region: the gazetteer is on this device. Nothing for “what is here”, saved places or taught words either.',
    names.length
      ? `Place names elsewhere: only when you tap “Search place names”, and only after you agreed — the words you typed and your phone’s language go to ${names.join(', ')}. One request per tap, never while typing; not your position. And, once you have agreed: when you search an area whose country or region this device cannot tell by itself, the middle of that area (rounded to about 1 km) goes there once, to learn the region — the answer is kept a year. ${consent.some((h) => names.includes(h)) ? 'You have agreed.' : 'You have not been asked yet.'}`
      : prefs.nameAsk === false ? 'Place names from a server: switched off — nothing is sent.' : 'Place names from a server: no server is set — nothing is sent.',
    routing.length
      ? `Routes and “exact minutes”: only when you tap for them, and only after you agreed — your starting point and the destination(s) go to ${routing.join(', ')}. One request per tap. ${consent.some((h) => routing.includes(h)) ? 'You have agreed.' : 'You have not been asked yet.'}`
      : 'Routes and “exact minutes” from a server: switched off — nothing is sent.',
    'Nothing, for transit journeys and “By transit” minutes where a timetable is on this device: they are worked out here.',
    prefs.transitFeeds !== false
      ? 'A city’s own live feed (where its timetable has one): downloaded whole from its operator while a journey or a stop’s departures are open, at most once a minute — nothing is sent with it.'
      : 'A city’s own live feed: switched off — nothing is downloaded.',
    prefs.transitLive
      ? `Live transit delays: switched on — each time you open a journey from the timetable on this device, its first and last stop and its time go to ${hostOf(liveServer(prefs))}. Not your position, not the place.`
      : 'Live transit delays: switched off — nothing is sent.',
    transit.length
      ? `Transit times: only when you tap for them, after you agreed — your starting point and the place go to ${transit.join(', ')}. ${consent.some((h) => transit.includes(h)) ? 'You have agreed.' : 'You have not been asked yet.'}`
      : 'Transit times from a server: no server is set — nothing is sent.',
    'A tap on a Google Maps button opens Google Maps with that place (and, for directions, the way of travelling); from then on it is Google’s app.',
    prefs.proxyUrl ? `Google ratings and ranks: through your group proxy (${hostOf(prefs.proxyUrl)}) — the search words and the searched area.` : 'Google: nothing. No proxy is set.',
    record?.wanted
      ? 'Your location: read by the map after you tap the location button, and — with “Record where I go” on — kept in the background, in eumaps on this phone. It is not sent anywhere except inside the requests above; the record leaves eumaps only through eusync, to your own devices.'
      : 'Your location is read only after you tap the location button, and is not sent anywhere except inside the requests above.',
  ];
  return out;
}

function renderUsage(usage, error, onRefresh) {
  if (error) return el('p', { class: 'note' }, `Could not read usage: ${error} `, el('button', { type: 'button', class: 'btn text small', onClick: onRefresh }, 'Retry'));
  if (!usage) return el('p', { class: 'note' }, 'Loading…');
  const grid = el('div', { class: 'usage' });
  for (const [sku, u] of Object.entries(usage.skus || {})) {
    const pct = u.cap ? Math.min(100, Math.round((u.used / u.cap) * 100)) : 0;
    grid.append(el('span', {}, u.label || sku), el('b', {}, u.cap ? `${u.used} / ${u.cap}` : `${u.used}`), el('div', { class: 'bar' }, el('i', { class: pct > 85 ? 'warn' : '', style: `width:${pct}%` })));
  }
  return el('div', {}, grid, el('button', { type: 'button', class: 'btn text small', onClick: onRefresh }, 'Refresh'));
}

