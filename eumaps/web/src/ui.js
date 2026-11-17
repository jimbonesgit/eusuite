// DOM rendering. No framework: small functions that build elements. Every
// piece of text a person might want is selectable (the rows are plain text;
// the sheet is a text surface), and the plain case stays plain — richer
// things sit behind one "More".

import { KINDS, DIETS, displayNames, fmtDistance, mapsHandoff, geoUri, streetAddress, osmUrl } from './places.js';
import { fmtMinutes, ruleFor, inSeason } from './hours.js';
import { weightDots, weightToDots, dotsToWeight } from './search.js';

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
  return el('span', { class: `badge src-${e.source}${strength < 0.3 ? ' is-weak' : ''}${e.weight < 0 ? ' is-neg' : ''}`, title: `${e.source} · weight ${e.weight} × confidence ${e.confidence}` },
    el('span', { class: 'src' }, e.source), e.text, e.learned ? el('span', { class: 'learned' }, ' · learned') : null);
}

export function renderRow(result, { units, active, onOpen, maxBadges = 3, termCount = 0 }) {
  const p = result.place;
  const { primary, secondary } = displayNames(p);
  const g = p.google || {};
  const li = el('li', { class: `row${active ? ' is-active' : ''}`, dataset: { key: p.key }, tabindex: '0', role: 'button' });
  li.append(
    el('div', { class: 'name' }, primary || el('i', {}, 'unnamed'), secondary ? el('span', { class: 'alt' }, secondary) : null),
    el('div', { class: 'dist' }, fmtDistance(result.distance, units)),
    el('div', { class: 'meta' },
      el('span', {}, [KINDS[p.kind] || p.kind, ...p.cuisines.slice(0, 3).map((c) => c.replace(/_/g, ' '))].join(' · ')),
      hoursLabel(result),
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
 * opts: { query, units, areaName, full, onClose, onToggle, onShare, onCopyAndOpen, onOpenUrl, geoLinks }
 */
export function renderPlaceCard(container, result, { query, units, areaName, full = false, onClose, onToggle, onShare, onCopyAndOpen, onOpenUrl, geoLinks = false }) {
  const p = result.place;
  const { primary, secondary } = displayNames(p);
  const g = p.google || {};
  const stale = result.stale;
  const handoff = mapsHandoff(p);
  const addr = streetAddress(p);
  const kind = [KINDS[p.kind] || p.kind, ...p.cuisines.slice(0, 2).map((c) => c.replace(/_/g, ' '))].join(' · ');
  const dist = result.distance != null ? fmtDistance(result.distance, units) : '';
  const services = [p.tags?.takeaway === 'yes' || p.tags?.takeaway === 'only' ? `takeaway${p.tags.takeaway === 'only' ? ' only' : ''}` : null, p.tags?.delivery === 'yes' || p.tags?.delivery === 'only' ? `delivery${p.tags.delivery === 'only' ? ' only' : ''}` : null, p.tags?.outdoor_seating === 'yes' ? 'outdoor seating' : null].filter(Boolean);
  const lbl = (name, text) => [icon(name), el('span', { class: 'btn-label' }, text)];
  container.classList.add('place-card');
  container.classList.toggle('is-full', !!full);
  container.dataset.key = p.key;
  container.replaceChildren(
    el('div', { class: 'grab', 'aria-hidden': 'true' }),
    el('div', { class: 'card-head' },
      el('div', { class: 'card-text' },
        el('h2', { class: 'card-name' }, primary || 'unnamed', secondary ? el('span', { class: 'alt' }, secondary) : null),
        el('div', { class: 'card-line' },
          el('span', { class: 'card-kind' }, kind),
          el('span', { class: 'card-dist' }, dist),
          el('span', { class: 'card-state' }, stateLabel(result)),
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
      p.cuisines.length > 2 ? el('div', { class: 'line' }, p.cuisines.map((c) => c.replace(/_/g, ' ')).join(' · ')) : null,
      addr.line ? el('div', { class: 'line' }, addr.line) : null,
      stale?.stale ? el('div', { class: 'line' }, el('span', { class: 'stale' }, `Hours in OpenStreetMap last checked ${stale.ageMonths != null ? `${Math.round(stale.ageMonths / 12)}+ years ago` : 'long ago'}`)) : null,
      g.rating ? el('div', { class: 'line' }, el('b', {}, `★ ${g.rating}`), g.userRatingCount ? ` · ${g.userRatingCount} Google ratings` : '', g.currentOpeningHours?.openNow !== undefined ? ` · Google says ${g.currentOpeningHours.openNow ? 'open now' : 'closed now'}` : '') : null,
      g.businessStatus && g.businessStatus !== 'OPERATIONAL' ? el('div', { class: 'line' }, el('b', {}, g.businessStatus.replace(/_/g, ' ').toLowerCase())) : null,
      Object.keys(p.diet).length ? el('div', { class: 'line' }, Object.entries(p.diet).map(([k, v]) => `${DIETS[k] || k}: ${v}`).join(' · ')) : null,
      services.length ? el('div', { class: 'line' }, services.join(' · ')) : null,
      p.description ? el('div', { class: 'line' }, p.description) : null,
      p.thin ? el('div', { class: 'line' }, 'From the map so far — its cuisine, hours and diet come from OpenStreetMap once it answers.') : null,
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

/** The legend: what the dots' size and opacity mean, and how the list is ordered. */
export function renderLegend(container, lines, { onClose }) {
  container.replaceChildren(
    el('div', { class: 'legend-head' }, el('h2', {}, 'What the map shows'), el('button', { type: 'button', class: 'icon-btn ghost', 'aria-label': 'Close', title: 'Close', onClick: onClose }, icon('close'))),
    el('div', { class: 'legend-dots', 'aria-hidden': 'true' },
      el('span', { class: 'dot dot-top' }), el('span', { class: 'dot dot-plain' }), el('span', { class: 'dot dot-shop' }), el('span', { class: 'dot dot-dim' }), el('span', { class: 'dot dot-active' }), el('span', { class: 'dot dot-google' })),
    el('div', { class: 'legend-body' }, ...lines.map(([title, text]) => el('p', { dataset: { line: title.toLowerCase() } }, el('b', {}, `${title}. `), text))),
  );
}

// ── the gear's menu ───────────────────────────────────────────────────────
// docs/FAMILY_UI.md §6: the few settings worth changing without leaving the map — each of them also in
// Settings. Text only, one line each. A choice shows what is chosen in the accent and unfolds on a tap;
// "Open settings" is always last, under a divider.
export const MAP_STYLES = [['dark', 'Dark'], ['liberty', 'Liberty'], ['positron', 'Light'], ['bright', 'Bright']];
export const DISTANCE_UNITS = [['auto', 'My locale'], ['metric', 'Kilometres'], ['imperial', 'Miles']];
export function renderGearMenu(container, { prefs, onChange, onOpenSettings }) {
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
      el('hr', { class: 'menu-rule' }),
      el('button', { type: 'button', class: 'menu-item', role: 'menuitem', dataset: { open: 'settings' }, onClick: onOpenSettings }, 'Open settings'),
    );
  };
  draw();
}

// ── settings ──────────────────────────────────────────────────────────────
export function renderSettings(container, { prefs, usage, usageError, cacheInfo, proxyConfigured, onChange, onClose, onClearCache, onRefreshUsage, onTeach, unknownTerms }) {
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
      el('h3', {}, 'On this device'),
      el('p', { class: 'note' }, cacheInfo),
      el('button', { type: 'button', class: 'btn text small', onClick: onClearCache }, 'Clear cached map data'),
      el('p', { class: 'note', style: 'margin-top:16px' }, 'Base list from OpenStreetMap via Overpass, cached per tile for a week. No account, no analytics. Reviews are never downloaded — the Google Maps button hands you over.'),
      el('div', { class: 'motto' }, 'eumaps · part of the eu family'),
    ),
  );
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
