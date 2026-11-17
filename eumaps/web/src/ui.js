// DOM rendering. No framework: small functions that build elements. Every
// piece of text a person might want is selectable (the rows are plain text;
// the sheet is a text surface), and the plain case stays plain — richer
// things sit behind one "More".

import { KINDS, DIETS, displayNames, fmtDistance, mapsHandoff, geoUri, streetAddress, osmUrl } from './places.js';
import { fmtMinutes, ruleFor, inSeason } from './hours.js';
import { weightDots, weightToDots, dotsToWeight } from './search.js';
import { ROUTE, MODES, fmtTravel, toMinutes, journeyLine, directionsUrl, hostOf, serviceUrl } from './route.js';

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
  close: 'M19,6.41L17.59,5 12,10.59 6.41,5 5,6.41 10.59,12 5,17.59 6.41,19 12,13.41 17.59,19 19,17.59 13.41,12z',
  share: 'M18,16.08c-0.76,0 -1.44,0.3 -1.96,0.77L8.91,12.7c0.05,-0.23 0.09,-0.46 0.09,-0.7s-0.04,-0.47 -0.09,-0.7l7.05,-4.11c0.54,0.5 1.25,0.81 2.04,0.81 1.66,0 3,-1.34 3,-3s-1.34,-3 -3,-3 -3,1.34 -3,3c0,0.24 0.04,0.47 0.09,0.7L8.04,9.81C7.5,9.31 6.79,9 6,9c-1.66,0 -3,1.34 -3,3s1.34,3 3,3c0.79,0 1.5,-0.31 2.04,-0.81l7.12,4.16c-0.05,0.21 -0.08,0.43 -0.08,0.65 0,1.61 1.31,2.92 2.92,2.92s2.92,-1.31 2.92,-2.92c0,-1.61 -1.31,-2.92 -2.92,-2.92zM18,4c0.55,0 1,0.45 1,1s-0.45,1 -1,1 -1,-0.45 -1,-1 0.45,-1 1,-1zM6,13c-0.55,0 -1,-0.45 -1,-1s0.45,-1 1,-1 1,0.45 1,1 -0.45,1 -1,1zM18,20.02c-0.55,0 -1,-0.45 -1,-1s0.45,-1 1,-1 1,0.45 1,1 -0.45,1 -1,1z',
  openInNew: 'M19,19H5V5h7V3H5c-1.11,0 -2,0.9 -2,2v14c0,1.1 0.89,2 2,2h14c1.1,0 2,-0.9 2,-2v-7h-2v7zM14,3v2h3.59l-9.83,9.83 1.41,1.41L19,6.41V10h2V3h-7z',
  down: 'M7.41,8.59L12,13.17l4.59,-4.58L18,10l-6,6 -6,-6z',
  up: 'M7.41,15.41L12,10.83l4.59,4.58L18,14l-6,-6 -6,6z',
  // Getting there: one icon per way of going (Material Outlined: DirectionsWalk, DirectionsBike, DirectionsTransit).
  walk: 'M13.5,5.5c1.1,0 2,-0.9 2,-2s-0.9,-2 -2,-2 -2,0.9 -2,2 0.9,2 2,2zM9.8,8.9L7,23h2.1l1.8,-8 2.1,2v6h2v-7.5l-2.1,-2 0.6,-3C14.8,12 16.8,13 19,13v-2c-1.9,0 -3.5,-1 -4.3,-2.4l-1,-1.6c-0.4,-0.6 -1,-1 -1.7,-1 -0.3,0 -0.5,0.1 -0.8,0.1L6,8.3V13h2V9.6l1.8,-0.7',
  bike: 'M15.5,5.5c1.1,0 2,-0.9 2,-2s-0.9,-2 -2,-2 -2,0.9 -2,2 0.9,2 2,2zM5,12c-2.8,0 -5,2.2 -5,5s2.2,5 5,5 5,-2.2 5,-5 -2.2,-5 -5,-5zM5,20.5c-1.9,0 -3.5,-1.6 -3.5,-3.5s1.6,-3.5 3.5,-3.5 3.5,1.6 3.5,3.5 -1.6,3.5 -3.5,3.5zM10.8,10.5l2.4,-2.4 0.8,0.8c1.3,1.3 3,2.1 5.1,2.1V9c-1.5,0 -2.7,-0.6 -3.6,-1.5l-1.9,-1.9c-0.5,-0.4 -1,-0.6 -1.6,-0.6s-1.1,0.2 -1.4,0.6L7.8,8.4c-0.4,0.4 -0.6,0.9 -0.6,1.4 0,0.6 0.2,1.1 0.6,1.4L11,14v5h2v-6.2l-2.2,-2.3zM19,12c-2.8,0 -5,2.2 -5,5s2.2,5 5,5 5,-2.2 5,-5 -2.2,-5 -5,-5zM19,20.5c-1.9,0 -3.5,-1.6 -3.5,-3.5s1.6,-3.5 3.5,-3.5 3.5,1.6 3.5,3.5 -1.6,3.5 -3.5,3.5z',
  transit: 'M12,2c-4,0 -8,0.5 -8,4v9.5C4,17.43 5.57,19 7.5,19L6,20.5v0.5h2l2,-2h4l2,2h2v-0.5L16.5,19c1.93,0 3.5,-1.57 3.5,-3.5V6c0,-3.5 -3.58,-4 -8,-4zM12,4c3.71,0 5.13,0.46 5.67,1H6.43c0.6,-0.52 2.05,-1 5.57,-1zM6,7h5v3H6V7zM18,15.5c0,0.83 -0.67,1.5 -1.5,1.5h-9C6.67,17 6,16.33 6,15.5V12h12v3.5zM18,10h-5V7h5v3zM8.5,12.5a1.5,1.5 0 1,0 0,3a1.5,1.5 0 1,0 0,-3zM15.5,12.5a1.5,1.5 0 1,0 0,3a1.5,1.5 0 1,0 0,-3z',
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
 * want most — then one "More kinds" for everything that is not food. A tap is a search.
 * food: [{ kind, label }]
 */
export function renderQuickKinds(container, { food = [], onPick, onMore }) {
  container.replaceChildren();
  container.hidden = false;
  for (const f of food) container.append(el('button', { type: 'button', class: 'chip quick', dataset: { kind: f.kind }, onClick: () => onPick(f) }, el('span', { class: 'label' }, f.label)));
  container.append(el('button', { type: 'button', class: 'chip quick more-kinds', dataset: { act: 'more-kinds' }, 'aria-haspopup': 'dialog', onClick: onMore }, el('span', { class: 'label' }, 'More kinds')));
}

/**
 * The sheet behind "More kinds": every kind of place that is not food, in groups ordered by
 * how often people need them (kinds.json) — and, in `teach` mode, the same list as the
 * answer to "what is this word?".
 * groups: [{ label, kinds: [{ id, label }] }]
 */
export function renderKindsSheet(container, { groups, onPick, onClose, title = 'More kinds', note = '', saved = null }) {
  container.replaceChildren(
    el('div', { class: 'grab', 'aria-hidden': 'true' }),
    el('div', { class: 'sheet-head' }, el('h2', {}, title), el('button', { type: 'button', class: 'icon-btn ghost', 'aria-label': 'Close', title: 'Close', onClick: onClose }, icon('close'))),
    el('div', { class: 'sheet-body' },
      note ? el('p', { class: 'note' }, note) : null,
      ...(saved ? saved.map((p) => el('div', { class: 'kept-row', dataset: { saved: p.key } },
        el('button', { type: 'button', class: 'btn text saved-go', title: 'Go there', onClick: () => p.onGo() }, p.name),
        el('span', { class: 'kept-name' }, p.what),
        el('button', { type: 'button', class: 'btn text small', onClick: () => p.onRemove() }, 'Remove'))) : []),
      ...(groups || []).flatMap((g) => [
        el('h3', {}, g.label),
        el('div', { class: 'kind-grid' }, ...g.kinds.map((k) => el('button', { type: 'button', class: 'chip quick', dataset: { kind: k.id }, onClick: () => onPick(k) }, el('span', { class: 'label' }, k.label)))),
      ]),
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
    el('div', { class: 'meta' }, el('span', {}, [hit.what, hit.where && hit.where !== hit.name ? hit.where : null].filter(Boolean).join(' · ')), el('span', { class: 'goto-go' }, 'Go there')));
  const go = () => onGo(hit);
  li.addEventListener('click', () => { if (!window.getSelection()?.toString()) go(); });
  li.addEventListener('keydown', (ev) => { if (ev.key === 'Enter' || ev.key === ' ') { ev.preventDefault(); go(); } });
  return li;
}

// ── chips ─────────────────────────────────────────────────────────────────
/**
 * Chips row. Tapping a chip cycles its weight ●●● → ●●○ → ●○○ → removed → back to ●●●.
 * `onChange(key, weight)` receives the new weight (0 = removed).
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
    const c = group[0];
    const eff = (x) => (overrides[x.key] !== undefined ? overrides[x.key] : x.weight);
    const w = Math.max(...group.map(eff));
    const removed = w <= 0;
    const n = countOf(group);
    return el('button', {
      type: 'button',
      class: `chip${group.every((x) => x.origin === 'graph' || x.origin === 'lexicon') ? ' is-graph' : ''}${removed ? ' is-removed' : ''}${n === 0 ? ' is-empty' : ''}`,
      title: `${chipTitle(c)} ${n === 0 ? 'Nothing here matches it.' : `${n} place${n === 1 ? '' : 's'} here.`}`,
      onClick: () => {
        const dots = weightToDots(w);
        const next = removed ? 3 : dots - 1;
        onChange(group.map((x) => x.key), dotsToWeight(next));
      },
    }, el('span', { class: 'label' }, c.label), el('span', { class: 'dots', 'aria-hidden': 'true' }, removed ? '○○○' : weightDots(w)), el('span', { class: 'n' }, String(n)));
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
  if (anyOverride) container.append(el('button', { type: 'button', class: 'chip is-graph', onClick: () => onChange(null, null) }, 'reset'));
}

function chipTitle(c) {
  const how = { typed: 'what you typed', dish: 'from the dish', graph: 'a neighbouring cuisine', lexicon: 'what that word usually means', text: 'name match' }[c.origin] || '';
  if (c.type === 'thing') return `${c.label}: places that have it — tagged so in OpenStreetMap, or likely by their kind. Tap to change its weight.`;
  return `${c.type}: ${c.label} — ${how}. Tap to change its weight.`;
}

// ── result rows ───────────────────────────────────────────────────────────
export function hoursLabel(result, now = new Date()) {
  const h = result.hours;
  if (!h || h.state === 'unknown') return result.place.hoursRaw ? el('span', { class: 'stale', title: result.place.hoursRaw }, 'hours?') : null;
  // Hours OSM last checked years ago: say so in words, not with a stray dot.
  const stale = result.stale?.stale ? el('span', { class: 'stale', title: `Hours in OpenStreetMap last checked ${result.stale.ageMonths != null ? `${Math.round(result.stale.ageMonths / 12)}+ years ago` : 'long ago'}` }, 'hours may be old') : null;
  if (h.state === 'open') return el('span', {}, el('span', { class: 'open', title: result.place.hoursRaw || '' }, `open${h.until ? ` until ${fmtMinutes(h.until)}` : ''}${h.uncertain ? '+' : ''}`), stale ? ' ' : null, stale);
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
    el('div', { class: 'dist' }, [fmtTravel(result.travel), fmtDistance(result.distance, units)].filter(Boolean).join(' · ')),
    el('div', { class: 'meta' },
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

function hoursTable(place, now = new Date()) {
  if (!place.hours) return place.hoursRaw ? el('div', { class: 'hours-table' }, place.hoursRaw) : null;
  const today = now.getDay();
  const rows = [];
  for (let i = 0; i < 7; i++) {
    const d = (today + i) % 7;
    const month = new Date(now.getFullYear(), now.getMonth(), now.getDate() + i).getMonth();
    const rule = ruleFor(place.hours, d, month);
    // A weekday the hours leave out is a closed day (as the status line says); "—" only outside every season.
    const text = !rule ? (inSeason(place.hours, month) ? 'closed' : '—') : rule.off ? 'closed' : rule.spans.map((s) => `${fmtMinutes(s.start)}–${s.openEnded && s.end >= 26 * 60 ? '…' : fmtMinutes(s.end)}${s.openEnded && s.end < 26 * 60 ? '+' : ''}`).join(', ');
    rows.push(el('div', { class: d === today ? 'today' : '' }, `${DAY_NAMES[d]}  ${text}`));
  }
  return el('div', { class: 'hours-table' }, ...rows);
}

/** The open / closed slot of a card: always there; "hours?" when nobody knows. */
export function stateLabel(result) {
  const h = result.hours;
  const g = result.place.google || {};
  if (h && h.state !== 'unknown') return hoursLabel(result);
  if (g.currentOpeningHours?.openNow !== undefined) return el('span', { class: g.currentOpeningHours.openNow ? 'open' : 'closed', title: 'From Google' }, g.currentOpeningHours.openNow ? 'open (Google)' : 'closed (Google)');
  return el('span', { class: 'stale', title: result.place.hoursRaw || 'OpenStreetMap holds no opening hours for it' }, 'hours?');
}

/**
 * THE PLACE CARD — one shape for every place, however much is known about it:
 *
 *   line 1   its name
 *   line 2   what it is · how far · open or closed ("hours?" when unknown)
 *   actions  Google Maps · Share · More — always these three, always in this order
 *   details  everything else, only once "More" (or a pull up) asks for it
 *
 * A fact that is missing leaves its slot quiet; it never reshapes the card. The card
 * starts LOW (a strip at the bottom, nothing behind it blocked): tapping another place
 * swaps what it shows, with no closing step in between.
 *
 * opts: { query, units, areaName, full, onClose, onToggle, onShare, onCopyAndOpen, onOpenUrl, geoLinks, go }
 * `go` (optional) is "Getting there", the first thing in the details — see goSection.
 */
export function renderPlaceCard(container, result, { query, units, areaName, full = false, onClose, onToggle, onShare, onCopyAndOpen, onOpenUrl, geoLinks = false, go = null, likelyHere = [], hoursNote = '', here = [], saved = false, onSave = null, onCopyCoords = null }) {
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
  const dist = [fmtTravel(result.travel), result.distance != null ? fmtDistance(result.distance, units) : ''].filter(Boolean).join(' · ');
  const services = [p.tags?.takeaway === 'yes' || p.tags?.takeaway === 'only' ? `takeaway${p.tags.takeaway === 'only' ? ' only' : ''}` : null, p.tags?.delivery === 'yes' || p.tags?.delivery === 'only' ? `delivery${p.tags.delivery === 'only' ? ' only' : ''}` : null, p.tags?.outdoor_seating === 'yes' ? 'outdoor seating' : null].filter(Boolean);
  const lbl = (name, text) => [icon(name), el('span', { class: 'btn-label' }, text)];
  container.classList.add('place-card');
  container.classList.toggle('is-full', !!full);
  container.dataset.key = p.key;
  container.replaceChildren(
    el('div', { class: 'grab', 'aria-hidden': 'true' }),
    el('div', { class: 'card-head' },
      el('div', { class: 'card-text' },
        el('h2', { class: 'card-name' }, ...nameNodes(p, p.label || 'unnamed')),
        el('div', { class: 'card-line' },
          el('span', { class: 'card-kind' }, kind),
          el('span', { class: 'card-dist' }, dist),
          el('span', { class: 'card-state' }, spot ? null : stateLabel(result)),
        ),
      ),
      el('button', { type: 'button', class: 'icon-btn ghost', 'aria-label': 'Close', title: 'Close', onClick: onClose }, icon('close')),
    ),
    el('div', { class: 'card-actions' },
      el('a', { class: 'btn tonal with-icon', dataset: { act: 'maps', how: handoff.how }, href: handoff.url, target: '_blank', rel: 'noopener', title: 'Open in Google Maps' }, ...lbl('openInNew', 'Google Maps')),
      el('button', { type: 'button', class: 'btn text with-icon', dataset: { act: 'share' }, title: 'Share', onClick: () => onShare?.(p) }, ...lbl('share', 'Share')),
      el('button', { type: 'button', class: 'btn text with-icon', dataset: { act: 'more' }, 'aria-expanded': String(!!full), title: full ? 'Less' : 'More about this place', onClick: () => onToggle?.() }, ...lbl(full ? 'up' : 'down', full ? 'Less' : 'More')),
    ),
    el('div', { class: 'sheet-body card-details' },
      // What is here (a marked spot): the street the map shows, the nearest known place, the town — all from this device.
      ...here.map((line) => el('div', { class: 'line here-line' }, line)),
      ...(go ? goSection(p, go, units) : []),
      // The traveller's help: what stands on the sign of a place of this kind, in the language of where the map is.
      ...signWords(p).map((s) => el('div', { class: 'line sign-line', lang: s.lang }, `${say('on_signs')[0].toUpperCase()}${say('on_signs').slice(1)}: `, bdi(s.text, 'sign-word'), ` (${languageName(s.lang)})`)),
      stated.length ? el('div', { class: 'line tagged-here' }, `OpenStreetMap says it has: ${stated.map((x) => `${x.label.toLowerCase()} (${x.tag})`).join(', ')}.`) : null,
      guessed.length ? el('div', { class: 'line likely-here' }, el('span', { class: 'likely-tag' }, say('likely')), ` ${guessed.map((x) => `${x.label.toLowerCase()}${x.how === 'sometimes' ? ' (sometimes)' : ''}`).join(', ')} — what a ${(KINDS[p.kind] || 'place like this').toLowerCase()} usually has; no tag says so.`) : null,
      hoursNote && !p.hoursRaw ? el('div', { class: 'line likely-here' }, el('span', { class: 'likely-tag' }, 'likely'), ` ${hoursNote}`) : null,
      p.cuisines.length > 2 ? el('div', { class: 'line' }, p.cuisines.map((c) => c.replace(/_/g, ' ')).join(' · ')) : null,
      addr.line ? el('div', { class: 'line' }, addr.line) : null,
      stale?.stale ? el('div', { class: 'line' }, el('span', { class: 'stale' }, `Hours in OpenStreetMap last checked ${stale.ageMonths != null ? `${Math.round(stale.ageMonths / 12)}+ years ago` : 'long ago'}`)) : null,
      g.rating ? el('div', { class: 'line' }, el('b', {}, `★ ${g.rating}`), g.userRatingCount ? ` · ${g.userRatingCount} Google ratings` : '', g.currentOpeningHours?.openNow !== undefined ? ` · Google says ${g.currentOpeningHours.openNow ? 'open now' : 'closed now'}` : '') : null,
      g.businessStatus && g.businessStatus !== 'OPERATIONAL' ? el('div', { class: 'line' }, el('b', {}, g.businessStatus.replace(/_/g, ' ').toLowerCase())) : null,
      Object.keys(p.diet).length ? el('div', { class: 'line' }, Object.entries(p.diet).map(([k, v]) => `${DIETS[k] || k}: ${v}`).join(' · ')) : null,
      services.length ? el('div', { class: 'line' }, services.join(' · ')) : null,
      p.description ? el('div', { class: 'line' }, p.description) : null,
      p.thin ? el('div', { class: 'line' }, p.general ? 'From the map so far — its hours and details come from OpenStreetMap once a search asks for it.' : 'From the map so far — its cuisine, hours and diet come from OpenStreetMap once it answers.') : null,
      (p.website || g.websiteUri) ? el('div', { class: 'line' }, el('a', { href: p.website || g.websiteUri, target: '_blank', rel: 'noopener' }, (p.website || g.websiteUri).replace(/^https?:\/\/(www\.)?/, '').replace(/\/$/, ''))) : null,
      p.phone ? el('div', { class: 'line' }, el('a', { href: `tel:${p.phone.replace(/\s+/g, '')}` }, p.phone)) : null,
      result.evidence.length ? el('h3', {}, 'Why it matched') : null,
      result.evidence.length ? el('div', { class: 'ev-list' }, ...result.evidence.map(evidenceBadge)) : null,
      result.local && (result.localArea || areaName) ? el('div', { class: 'line' }, `Local cuisine for ${result.localArea || areaName}.`) : null,
      p.hoursRaw ? el('h3', {}, 'Hours') : null,
      p.hoursRaw ? hoursTable(p) : null,
      el('h3', {}, 'Elsewhere'),
      // How exact the Google Maps button can be for THIS place, said plainly.
      el('div', { class: 'line handoff-note' }, {
        id: 'Google Maps opens this very place (its Google id is known).',
        near: `Google Maps looks for “${p.name}”${addr.street ? ` at ${addr.street}` : ''} right at this spot. If it shows a list, the place is the one under the map’s middle.`,
        pin: `${p.name ? `“${p.name}” is too common a name to search for` : 'It has no name to search for'}, so Google Maps opens a pin on the exact spot instead.`,
      }[handoff.how]),
      el('div', { class: 'card-more-actions' },
        query ? el('button', { type: 'button', class: 'btn text', title: 'Copies the search term, then opens Google Maps — paste it into the reviews search there', onClick: () => onCopyAndOpen(p, query) }, `Check reviews for “${query}”`) : null,
        onCopyCoords ? el('button', { type: 'button', class: 'btn text', dataset: { act: 'coords' }, title: 'Copy the coordinates (latitude, longitude)', onClick: () => onCopyCoords(p) }, 'Copy coordinates') : null,
        onSave ? el('button', { type: 'button', class: 'btn text', dataset: { act: 'save' }, 'aria-pressed': String(!!saved), title: saved ? 'Take it off your saved places' : 'Keep this place in your saved places, on this device', onClick: () => onSave(p) }, saved ? 'Remove from saved' : 'Save place') : null,
        geoLinks ? el('button', { type: 'button', class: 'btn text', dataset: { act: 'geo' }, title: 'The same spot in any map app on this phone', onClick: () => onOpenUrl?.(geoUri(p)) }, 'Other map apps') : null,
        handoff.how !== 'pin' && !g.id ? el('a', { class: 'btn text', dataset: { act: 'pin' }, href: `https://www.google.com/maps/search/?api=1&query=${p.lat.toFixed(6)},${p.lon.toFixed(6)}`, target: '_blank', rel: 'noopener', title: 'Google Maps, as a pin on the exact spot' }, 'Exact spot as a pin') : null,
        el('a', { class: 'btn text', href: `https://www.openstreetmap.org/edit?${p.osm ? `${p.osm.type}=${p.osm.id}` : `#map=19/${p.lat}/${p.lon}`}`, target: '_blank', rel: 'noopener', title: 'Something wrong? Fix it in OpenStreetMap for everyone' }, 'Fix in OSM'),
      ),
      el('div', { class: 'line coords' }, `${p.lat.toFixed(6)}, ${p.lon.toFixed(6)}`),
      el('details', { class: 'more' },
        el('summary', {}, 'The record'),
        Object.keys(p.names).length ? el('div', { class: 'line' }, 'Also: ', Object.entries(p.names).map(([l, n]) => `${n} (${l})`).join(' · ')) : null,
        p.osm ? el('div', { class: 'line' }, el('a', { href: osmUrl(p), target: '_blank', rel: 'noopener' }, `OpenStreetMap ${p.osm.type} ${p.osm.id}`), p.osm.timestamp ? ` · edited ${p.osm.timestamp.slice(0, 10)}` : '') : null,
        g.id ? el('div', { class: 'line' }, `Google place id: ${g.id}`) : null,
        p.tags && Object.keys(p.tags).length ? el('pre', { class: 'tags' }, Object.entries(p.tags).map(([k, v]) => `${k}=${v}`).join('\n')) : null,
      ),
    ),
  );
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
 * go: { mode, times: { walk, bike }, route, transit, routeHint, canTransit, transitHost, isOrigin, canOrigin,
 *       onRoute(mode), onClearRoute(), onTransit(), onOrigin() }
 *   route:   null | { busy, mode } | { error, mode } | { mode, seconds, metres, steps, src, credit }
 *   transit: null | { busy } | { error } | { journeys, walk, credit, host }
 */
function goSection(p, go, units) {
  const lbl = (name, text) => [icon(name), el('span', { class: 'btn-label' }, text)];
  const shown = go.route && !go.route.busy && !go.route.error ? go.route : null;
  const modeBtn = (mode) => {
    const t = go.times?.[mode];
    const text = shown && shown.mode === mode ? `${toMinutes(shown.seconds)} min` : fmtTravel(t) || MODES[mode];
    return el('button', { type: 'button', class: `btn ${mode === go.mode ? 'tonal' : 'text'} with-icon small`, dataset: { act: `route-${mode}` }, 'aria-pressed': String(!!(shown && shown.mode === mode)), 'aria-label': `${MODES[mode]}: ${text}. Show the way.`, title: `${MODES[mode]} — show the way`, onClick: () => go.onRoute(mode) }, ...lbl(mode, text));
  };
  const out = [
    el('h3', {}, 'Getting there'),
    el('div', { class: 'go-modes' },
      modeBtn('walk'), modeBtn('bike'),
      go.canTransit ? el('button', { type: 'button', class: 'btn text with-icon small', dataset: { act: 'transit' }, title: 'Departures and journeys by public transport', onClick: () => go.onTransit() }, ...lbl('transit', 'Transit times')) : null),
    go.routeHint || go.canTransit ? el('p', { class: 'note go-hint' }, [go.routeHint, go.canTransit ? `Transit times asks ${go.transitHost}, once per tap.` : null].filter(Boolean).join(' ')) : null,
  ];
  if (go.route?.busy) out.push(el('div', { class: 'line go-busy' }, 'Finding the way…'));
  if (go.route?.error) out.push(el('div', { class: 'line go-error' }, go.route.error));
  if (shown) {
    out.push(el('div', { class: 'go-route', dataset: { src: shown.src } },
      el('div', { class: 'line' }, el('b', {}, `${MODES[shown.mode]}: ${toMinutes(shown.seconds)} min · ${fmtDistance(shown.metres, units)}`)),
      el('ol', { class: 'go-steps' }, ...shown.steps.map((s) => el('li', {}, stepLine(s, units)))),
      shown.credit ? el('div', { class: 'line go-credit' }, shown.credit) : el('div', { class: 'line go-credit' }, 'From OpenStreetMap’s streets, worked out on this device. No hills, no waiting at crossings.'),
      el('button', { type: 'button', class: 'btn text small', dataset: { act: 'clear-route' }, onClick: () => go.onClearRoute() }, 'Clear route')));
  }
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

/** The legend: what the dots' size and opacity mean, and how the list is ordered. */
export function renderLegend(container, lines, { onClose }) {
  container.replaceChildren(
    el('div', { class: 'legend-head' }, el('h2', {}, 'What the map shows'), el('button', { type: 'button', class: 'icon-btn ghost', 'aria-label': 'Close', title: 'Close', onClick: onClose }, icon('close'))),
    el('div', { class: 'legend-dots', 'aria-hidden': 'true' },
      el('span', { class: 'dot dot-top' }), el('span', { class: 'dot dot-plain' }), el('span', { class: 'dot dot-shop' }), el('span', { class: 'dot dot-dim' }), el('span', { class: 'dot dot-likely' }), el('span', { class: 'dot dot-active' }), el('span', { class: 'dot dot-google' })),
    el('div', { class: 'legend-body' }, ...lines.map(([title, text]) => el('p', { dataset: { line: title.toLowerCase() } }, el('b', {}, `${title}. `), text))),
  );
}

// ── the gear's menu ───────────────────────────────────────────────────────
// docs/FAMILY_UI.md §6: the few settings worth changing without leaving the map — each of them also in
// Settings. Text only, one line each. A choice shows what is chosen in the accent and unfolds on a tap;
// "Open settings" is always last, under a divider.
export const MAP_STYLES = [['dark', 'Dark'], ['liberty', 'Liberty'], ['positron', 'Light'], ['bright', 'Bright']];
export const DISTANCE_UNITS = [['auto', 'My locale'], ['metric', 'Kilometres'], ['imperial', 'Miles']];
export const TRAVEL_MODES = [['walk', 'On foot'], ['bike', 'By bike']];
export function renderGearMenu(container, { prefs, onChange, onOpenSettings, keep = null, saved = null }) {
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
      ...choice('travelMode', 'Minutes', TRAVEL_MODES),
      // Places that came live can be held on the device for a trip (keep.js). Ghosted, not hidden,
      // where there is nothing live to keep (a baked region, or nothing loaded yet).
      ...(keep ? [el('button', { type: 'button', class: 'menu-item', role: 'menuitem', disabled: keep.enabled ? null : true, 'aria-disabled': String(!keep.enabled), title: 'Hold the places of the searched area on this device, for use without a connection', dataset: { act: 'keep' }, onClick: () => { if (keep.enabled) keep.onKeep(); } }, 'Keep this area')] : []),
      // Places a person saved from a card: ghosted while there are none.
      ...(saved ? [el('button', { type: 'button', class: 'menu-item', role: 'menuitem', disabled: saved.count ? null : true, 'aria-disabled': String(!saved.count), dataset: { act: 'saved' }, onClick: () => { if (saved.count) saved.onOpen(); } }, 'Saved places')] : []),
      el('hr', { class: 'menu-rule' }),
      el('button', { type: 'button', class: 'menu-item', role: 'menuitem', dataset: { open: 'settings' }, onClick: onOpenSettings }, 'Open settings'),
    );
  };
  draw();
}

// ── settings ──────────────────────────────────────────────────────────────
export function renderSettings(container, { prefs, usage, usageError, cacheInfo, proxyConfigured, onChange, onClose, onClearCache, onRefreshUsage, onTeach, unknownTerms, kept = [], liveDefaults = [], onRemoveKept = () => {}, graphInfo = '', onWithdraw = () => {}, taught = [], onForget = () => {}, namesInfo = '' }) {
  const field = (label, input) => el('div', {}, el('label', {}, label), input);
  container.replaceChildren(
    el('div', { class: 'grab', 'aria-hidden': 'true' }),
    el('div', { class: 'sheet-head' }, el('h2', {}, 'Settings'), el('button', { type: 'button', class: 'icon-btn ghost', 'aria-label': 'Close', title: 'Close', onClick: onClose }, icon('close'))),
    el('div', { class: 'sheet-body' },
      field('Map style', (() => {
        const s = el('select', { onChange: (e) => onChange('mapStyle', e.target.value) });
        for (const [v, l] of [['dark', 'Dark (OpenFreeMap)'], ['liberty', 'Liberty (OpenFreeMap)'], ['positron', 'Positron, light (OpenFreeMap)'], ['bright', 'Bright (OpenFreeMap)']]) s.append(el('option', { value: v, selected: prefs.mapStyle === v }, l));
        return s;
      })()),
      field('Distances', (() => {
        const s = el('select', { onChange: (e) => onChange('units', e.target.value) });
        for (const [v, l] of [['auto', 'Follow my locale'], ['metric', 'Kilometres'], ['imperial', 'Miles']]) s.append(el('option', { value: v, selected: prefs.units === v }, l));
        return s;
      })()),
      el('h3', {}, 'Places'),
      el('p', { class: 'note' }, 'A baked food layer (bake/bake.py) is a folder of OpenStreetMap food places served as plain files: where it covers, a whole city loads in one quick download and Overpass is left alone. Leave empty for the layer bundled with the app, if any.'),
      field('Food layer address', el('input', { type: 'url', value: prefs.foodLayerUrl || '', placeholder: 'https://example.org/food/', onChange: (e) => onChange('foodLayerUrl', e.target.value.trim()) })),
      // Outside a baked layer places are asked of public OpenStreetMap (Overpass) servers, in this order.
      el('details', { class: 'more', open: prefs.liveEndpoints ? true : null },
        el('summary', {}, 'Live OpenStreetMap servers'),
        el('p', { class: 'note' }, 'Where no food layer covers, places are asked of these servers: one request per search, the first that answers; one that refuses is left alone for a while and the next is asked. One address per line, in the order to try. Leave empty for the built-in list.'),
        field('Server addresses', el('textarea', { rows: String(Math.max(3, liveDefaults.length)), spellcheck: 'false', autocapitalize: 'off', placeholder: liveDefaults.join('\n'), dataset: { pref: 'liveEndpoints' }, onChange: (e) => onChange('liveEndpoints', e.target.value.trim()) }, prefs.liveEndpoints || '')),
      ),
      el('h3', {}, 'Getting there'),
      el('p', { class: 'note' }, `${graphInfo} Minutes are worked out at ${ROUTE.speeds.walkKmh} km/h on foot (stairs at half) and ${ROUTE.speeds.bikeKmh} km/h by bike (${ROUTE.speeds.bikeUnpavedKmh} on loose ground); where no street network is on this device they are estimates — the straight-line distance × ${ROUTE.detour} — and say “about”.`),
      field('Minutes on the list', (() => {
        const s = el('select', { dataset: { pref: 'travelMode' }, onChange: (e) => onChange('travelMode', e.target.value) });
        for (const [v, l] of TRAVEL_MODES) s.append(el('option', { value: v, selected: (prefs.travelMode || 'walk') === v }, l));
        return s;
      })()),
      // Servers are asked only on a tap, after saying what is sent. Their addresses are settings, like the live servers'.
      el('details', { class: 'more', open: prefs.routeWalkUrl || prefs.routeBikeUrl || prefs.transitUrl || prefs.nameSearchUrl || Object.keys(prefs.routeConsent || {}).length ? true : null },
        el('summary', {}, 'Routing, transit and place-name servers'),
        el('p', { class: 'note' }, 'Where no street network is on this device, eumaps can ask a routing server — only when you tap “Get real times” or a route button, one request per tap, and only after telling you what is sent to whom. Switched off, those taps use the estimate and the Google Maps hand-off instead.'),
        el('label', { class: 'check' }, el('input', { type: 'checkbox', checked: prefs.routeAsk !== false, dataset: { pref: 'routeAsk' }, onChange: (e) => onChange('routeAsk', e.target.checked) }), ' Allow asking a routing server (walking, cycling)'),
        field('Walking routes server', el('input', { type: 'url', value: prefs.routeWalkUrl || '', placeholder: ROUTE.services.walk.url, dataset: { pref: 'routeWalkUrl' }, onChange: (e) => onChange('routeWalkUrl', e.target.value.trim()) })),
        field('Cycling routes server', el('input', { type: 'url', value: prefs.routeBikeUrl || '', placeholder: ROUTE.services.bike.url, dataset: { pref: 'routeBikeUrl' }, onChange: (e) => onChange('routeBikeUrl', e.target.value.trim()) })),
        el('p', { class: 'note' }, 'An OSRM server’s address up to its profile (…/routed-foot). Empty = the built-in one: the OpenStreetMap community’s routing server run by FOSSGIS — at most one request a second, no heavy use.'),
        el('label', { class: 'check', style: 'margin-top:10px' }, el('input', { type: 'checkbox', checked: prefs.transitAsk !== false, dataset: { pref: 'transitAsk' }, onChange: (e) => onChange('transitAsk', e.target.checked) }), ' Allow asking a transit server'),
        field('Transit journeys server', el('input', { type: 'url', value: prefs.transitUrl || '', placeholder: 'none set', dataset: { pref: 'transitUrl' }, onChange: (e) => onChange('transitUrl', e.target.value.trim()) })),
        el('p', { class: 'note' }, 'The address of a MOTIS “plan” service. None is built in: the community-run Transitous asks the apps that use it to be open source, non-commercial, and to name a contact — your call to make for this device.'),
        prefs.transitUrl ? null : el('button', { type: 'button', class: 'btn text small', dataset: { act: 'use-transitous' }, onClick: () => onChange('transitUrl', ROUTE.services.transit.suggest) }, 'Use Transitous'),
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
        el('summary', {}, 'Google, through a group proxy'),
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
      el('h3', {}, 'On this device'),
      el('p', { class: 'note' }, cacheInfo),
      el('button', { type: 'button', class: 'btn text small', onClick: onClearCache }, 'Clear cached map data'),
      kept.length ? el('h3', {}, 'Kept areas') : null,
      kept.length ? el('p', { class: 'note' }, 'Places held on this device: searchable with no connection, never fetched again by themselves, and not removed by clearing the cache.') : null,
      ...kept.map((k) => el('div', { class: 'kept-row', dataset: { kept: k.id } },
        el('span', { class: 'kept-name' }, `${k.name} · ${k.places} place${k.places === 1 ? '' : 's'} · ${new Date(k.keptAt).toISOString().slice(0, 10)}`),
        el('button', { type: 'button', class: 'btn text small', onClick: () => onRemoveKept(k.id) }, 'Remove'))),
      el('h3', {}, 'What leaves this phone'),
      el('ul', { class: 'leaves' }, ...whatLeaves(prefs, liveDefaults).map((t) => el('li', {}, t))),
      el('p', { class: 'note', style: 'margin-top:16px' }, 'Places from OpenStreetMap: a baked layer where there is one, live servers elsewhere, cached per tile for a week. No account, no analytics. Saved places, taught words and what you searched stay on this device. Reviews are never downloaded — the Google Maps button hands you over.'),
      el('div', { class: 'motto' }, 'eumaps · part of the eu family'),
    ),
  );
}

/**
 * WHAT LEAVES THIS PHONE — every party eumaps can talk to, what each is told, and when.
 * Built from the settings as they stand, so the list is true for this device.
 */
export function whatLeaves(prefs = {}, liveDefaults = []) {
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
      ? `Routes and “real times”: only when you tap for them, and only after you agreed — your starting point and the destination(s) go to ${routing.join(', ')}. One request per tap. ${consent.some((h) => routing.includes(h)) ? 'You have agreed.' : 'You have not been asked yet.'}`
      : 'Routes and “real times” from a server: switched off — nothing is sent.',
    transit.length
      ? `Transit times: only when you tap for them, after you agreed — your starting point and the place go to ${transit.join(', ')}. ${consent.some((h) => transit.includes(h)) ? 'You have agreed.' : 'You have not been asked yet.'}`
      : 'Transit times from a server: no server is set — nothing is sent.',
    'A tap on a Google Maps button opens Google Maps with that place (and, for directions, the way of travelling); from then on it is Google’s app.',
    prefs.proxyUrl ? `Google ratings and ranks: through your group proxy (${hostOf(prefs.proxyUrl)}) — the search words and the searched area.` : 'Google: nothing. No proxy is set.',
    'Your location is read only after you tap the location button, and is not sent anywhere except inside the requests above.',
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
