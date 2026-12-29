// PLACES LISTED WHILE TYPING (Jim, 2026-12-28: "only ask openstreetmap once with search BUT SHOW IF THERES
// CACHED PLACES"). Only from what this device already holds: the places loaded for the area, the ground of
// earlier searches and the baked layer around it, the person's saved places and the ones they opened before.
// A place fits by its name, by what kind of place it is, or by a cuisine it serves. Nothing in this file can
// ask anyone anything: it has no fetch, it is given lists and gives a list back. A press goes to the place;
// Enter is the search, and the only thing that asks OpenStreetMap.

import { fold } from './names.js';
import { isUnspaced } from './knowledge.js';
import { distanceM, fmtDistance } from './places.js';
import { el, kindDot } from './ui.js';

/** How many rows at most: the list scrolls. */
export const SUGGEST_MAX = 40;

/** Whether a folded name has the folded words typed at its start, or at the start of a word in it. */
export function startsAWord(name, typed) {
  if (!typed || !name) return false;
  for (let i = name.indexOf(typed); i >= 0; i = name.indexOf(typed, i + 1)) if (i === 0 || name[i - 1] === ' ') return true;
  return false;
}

/** What a loaded place answers to, folded: its names, its kind in words, its cuisines. */
const WORDS = new WeakMap(); // folded once per place, not at every letter
export function wordsOf(p, kindLabel = () => '') {
  let w = WORDS.get(p);
  if (!w) WORDS.set(p, w = [p.name, ...Object.values(p.names || {}), kindLabel(p.kind), ...(p.cuisines || []).map((c) => c.replace(/_/g, ' '))].filter((n) => typeof n === 'string' && n).map(fold));
  return w;
}

/**
 * The places that fit what is typed so far. Case and accents do not count (the knowledge layer's own
 * folding). The person's saved places first, then the others; in each, the nearest to `from` first —
 * never by the alphabet. Nothing for one letter (two in a script without spaces would be a word; one
 * is enough there), nothing for several terms ("pizza, late night" is a search, not a name).
 *   saved, recent: [{ key, name, what, kind, lat, lon }]   places: the loaded places (name, names, kind, cuisines, label)
 *   around: what the device holds beyond them, [{ words: [folded], place: () => a place }]
 *   → [{ key, name, what, kind, lat, lon, place (the loaded place, where it is one), saved, m }]
 */
export function suggestPlaces(text, { saved = [], recent = [], places = [], around = [], from = null, kindLabel = () => '', limit = SUGGEST_MAX } = {}) {
  if (/[,;，、]/.test(String(text || ''))) return [];
  const typed = fold(text);
  if (typed.length < 2 && !(typed.length === 1 && isUnspaced(typed))) return [];
  const seen = new Set(), mine = [], others = [];
  const fits = (words) => words.some((n) => startsAWord(n, typed));
  const take = (into, p, isSaved) => {
    if (!p || !p.key || !p.name || seen.has(p.key) || !Number.isFinite(p.lat) || !Number.isFinite(p.lon)) return;
    seen.add(p.key);
    into.push({ key: p.key, name: p.name, what: p.what || kindLabel(p.kind) || p.label || 'Place', kind: p.kind || null, lat: p.lat, lon: p.lon, place: p.tags ? p : null, saved: isSaved, m: from ? distanceM(from.lat, from.lon, p.lat, p.lon) : null });
  };
  for (const p of saved) if (p?.name && fits([fold(p.name)])) take(mine, p, true);
  for (const p of places) if (fits(wordsOf(p, kindLabel))) take(others, p, false);
  for (const x of around) if (fits(x.words)) take(others, x.place(), false);
  for (const p of recent) if (p?.name && fits([fold(p.name)])) take(others, p, false);
  const near = (a, b) => (a.m ?? Infinity) - (b.m ?? Infinity);
  if (from) { mine.sort(near); others.sort(near); }
  return [...mine, ...others].slice(0, limit);
}

/**
 * The list under the search field. `find(text)` → suggestPlaces' rows; `onGo(row)` on a press, or on
 * Enter while a row is chosen with the arrow keys (Enter with none chosen stays the form's: the full
 * search). Escape puts the list away and nothing else. Every row's words can be selected and copied:
 * a press that ends a selection is not a press.
 */
export function suggestBox({ input, list, find, onGo, units = () => 'metric' }) {
  let rows = [], active = -1, putAway = false; // put away by the person (Escape, a press elsewhere, a row taken): it stays away until the next letter
  const close = () => { rows = []; active = -1; list.hidden = true; list.replaceChildren(); input.setAttribute('aria-expanded', 'false'); input.removeAttribute('aria-activedescendant'); };
  const mark = () => {
    [...list.children].forEach((li, i) => { li.classList.toggle('is-active', i === active); li.setAttribute('aria-selected', String(i === active)); });
    if (active >= 0) { input.setAttribute('aria-activedescendant', list.children[active].id); list.children[active].scrollIntoView({ block: 'nearest' }); } else input.removeAttribute('aria-activedescendant');
  };
  const away = () => { putAway = true; close(); };
  const go = (row) => { away(); onGo(row); };
  /** `again` = the same words, the device may hold more now: the list is left alone if it would be the same, and keeps its place. */
  const draw = (again = false) => {
    const next = input.value.trim() ? find(input.value) : [];
    if (again && !list.hidden && next.length === rows.length && next.every((r, i) => r.key === rows[i].key)) return;
    const chosen = again && active >= 0 ? rows[active]?.key : null, top = again ? list.scrollTop : 0;
    rows = next;
    if (!rows.length) { close(); return; }
    active = chosen ? rows.findIndex((r) => r.key === chosen) : -1;
    list.replaceChildren(...rows.map((r, i) => {
      const li = el('li', { class: 'suggest-row', role: 'option', id: `suggest-${i}`, 'aria-selected': 'false', dataset: { key: r.key } },
        kindDot(r.kind || 'named_place'),
        el('span', { class: 'suggest-name' }, r.name),
        el('span', { class: 'suggest-what' }, [r.saved ? 'Saved' : '', r.what, r.m != null ? fmtDistance(r.m, units()) : ''].filter(Boolean).join(' · ')));
      li.addEventListener('click', () => { if (!window.getSelection()?.toString()) go(r); });
      return li;
    }));
    list.hidden = false; list.scrollTop = top;
    input.setAttribute('aria-expanded', 'true');
    if (active >= 0) mark();
  };
  input.setAttribute('role', 'combobox'); input.setAttribute('aria-autocomplete', 'list'); input.setAttribute('aria-controls', list.id); input.setAttribute('aria-expanded', 'false');
  input.addEventListener('input', () => { putAway = false; draw(); });
  input.addEventListener('focus', () => { putAway = false; draw(); });
  input.addEventListener('keydown', (e) => {
    if (list.hidden) return;
    if (e.key === 'ArrowDown' || e.key === 'ArrowUp') { e.preventDefault(); const n = rows.length; active = e.key === 'ArrowDown' ? (active + 1) % n : active <= 0 ? n - 1 : active - 1; mark(); }
    else if (e.key === 'Enter' && active >= 0) { e.preventDefault(); go(rows[active]); }
    else if (e.key === 'Escape') { e.preventDefault(); e.stopPropagation(); away(); }
    else if (e.key === 'Tab') away();
  });
  // A press anywhere else puts it away (not the field losing the keyboard: on a phone the list must outlive that).
  document.addEventListener('pointerdown', (e) => { if (!list.hidden && e.target !== input && !list.contains(e.target)) away(); });
  return { close: away, refresh: () => { if (!putAway && (list.ownerDocument.activeElement === input || !list.hidden)) draw(true); }, rows: () => rows };
}
