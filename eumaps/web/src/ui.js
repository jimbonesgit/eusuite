// DOM rendering. No framework: small functions that build elements. Every
// piece of text a person might want is selectable (the rows are plain text;
// the sheet is a text surface), and the plain case stays plain — richer
// things sit behind one "More".

import { KINDS, DIETS, displayNames, fmtDistance, googleMapsUrl, osmUrl } from './places.js';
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

export function renderSheet(container, result, { query, units, areaName, onClose, onCopyAndOpen, onShare, knowledge }) {
  const p = result.place;
  const { primary, secondary } = displayNames(p);
  const g = p.google || {};
  const stale = result.stale;
  container.replaceChildren(
    el('div', { class: 'grab', 'aria-hidden': 'true' }),
    el('div', { class: 'sheet-head' },
      el('h2', {}, primary || 'unnamed', secondary ? el('span', { class: 'alt' }, secondary) : null),
      el('button', { type: 'button', class: 'icon-btn ghost', 'aria-label': 'Close', onClick: onClose }, '✕'),
    ),
    el('div', { class: 'sheet-body' },
      el('div', { class: 'line' }, [KINDS[p.kind] || p.kind, ...p.cuisines.map((c) => c.replace(/_/g, ' '))].join(' · '), result.distance != null ? ` · ${fmtDistance(result.distance, units)}` : ''),
      result.hours?.state !== 'unknown' || p.hoursRaw
        ? el('div', { class: 'line' }, hoursLabel(result), stale?.stale ? el('span', { class: 'stale' }, ` · hours in OSM last checked ${stale.ageMonths != null ? `${Math.round(stale.ageMonths / 12)}+ years ago` : 'never'}`) : null)
        : null,
      g.rating ? el('div', { class: 'line' }, el('b', {}, `★ ${g.rating}`), g.userRatingCount ? ` · ${g.userRatingCount} Google ratings` : '', g.currentOpeningHours?.openNow !== undefined ? ` · Google says ${g.currentOpeningHours.openNow ? 'open now' : 'closed now'}` : '') : null,
      g.businessStatus && g.businessStatus !== 'OPERATIONAL' ? el('div', { class: 'line' }, el('b', {}, g.businessStatus.replace(/_/g, ' ').toLowerCase())) : null,
      Object.keys(p.diet).length ? el('div', { class: 'line' }, Object.entries(p.diet).map(([k, v]) => `${DIETS[k] || k}: ${v}`).join(' · ')) : null,
      [p.tags?.takeaway === 'yes' || p.tags?.takeaway === 'only' ? `takeaway${p.tags.takeaway === 'only' ? ' only' : ''}` : null, p.tags?.delivery === 'yes' || p.tags?.delivery === 'only' ? `delivery${p.tags.delivery === 'only' ? ' only' : ''}` : null, p.tags?.outdoor_seating === 'yes' ? 'outdoor seating' : null].some(Boolean)
        ? el('div', { class: 'line' }, [p.tags?.takeaway === 'yes' || p.tags?.takeaway === 'only' ? `takeaway${p.tags.takeaway === 'only' ? ' only' : ''}` : null, p.tags?.delivery === 'yes' || p.tags?.delivery === 'only' ? `delivery${p.tags.delivery === 'only' ? ' only' : ''}` : null, p.tags?.outdoor_seating === 'yes' ? 'outdoor seating' : null].filter(Boolean).join(' · ')) : null,
      p.description ? el('div', { class: 'line' }, p.description) : null,
      p.thin ? el('div', { class: 'line' }, 'From the map so far — its cuisine, hours and diet come from OpenStreetMap once it answers.') : null,
      (p.website || g.websiteUri) ? el('div', { class: 'line' }, el('a', { href: p.website || g.websiteUri, target: '_blank', rel: 'noopener' }, (p.website || g.websiteUri).replace(/^https?:\/\/(www\.)?/, '').replace(/\/$/, ''))) : null,
      p.phone ? el('div', { class: 'line' }, el('a', { href: `tel:${p.phone.replace(/\s+/g, '')}` }, p.phone)) : null,
      result.evidence.length ? el('h3', {}, 'Why it matched') : null,
      result.evidence.length ? el('div', { class: 'ev-list' }, ...result.evidence.map(evidenceBadge)) : null,
      result.local && (result.localArea || areaName) ? el('div', { class: 'line' }, `Local cuisine for ${result.localArea || areaName}.`) : null,
      p.hoursRaw ? el('h3', {}, 'Hours') : null,
      p.hoursRaw ? hoursTable(p) : null,
      el('details', { class: 'more' },
        el('summary', {}, 'More'),
        Object.keys(p.names).length ? el('div', { class: 'line' }, 'Also: ', Object.entries(p.names).map(([l, n]) => `${n} (${l})`).join(' · ')) : null,
        p.osm ? el('div', { class: 'line' }, el('a', { href: osmUrl(p), target: '_blank', rel: 'noopener' }, `OpenStreetMap ${p.osm.type} ${p.osm.id}`), p.osm.timestamp ? ` · edited ${p.osm.timestamp.slice(0, 10)}` : '') : null,
        g.id ? el('div', { class: 'line' }, `Google place id: ${g.id}`) : null,
        p.tags && Object.keys(p.tags).length ? el('pre', { class: 'tags' }, Object.entries(p.tags).map(([k, v]) => `${k}=${v}`).join('\n')) : null,
      ),
    ),
    el('div', { class: 'sheet-actions' },
      el('a', { class: 'btn primary', href: googleMapsUrl(p), target: '_blank', rel: 'noopener' }, 'Open in Google Maps'),
      query ? el('button', { type: 'button', class: 'btn', title: 'Copies the search term, then opens Google Maps — paste it into the reviews search there', onClick: () => onCopyAndOpen(p, query) }, `Check reviews for “${query}”`) : null,
      onShare ? el('button', { type: 'button', class: 'btn', onClick: () => onShare(p) }, 'Share') : null,
      el('a', { class: 'btn', href: `https://www.openstreetmap.org/edit?${p.osm ? `${p.osm.type}=${p.osm.id}` : `#map=19/${p.lat}/${p.lon}`}`, target: '_blank', rel: 'noopener', title: 'Something wrong? Fix it in OpenStreetMap for everyone' }, 'Fix in OSM'),
    ),
  );
}

// ── settings ──────────────────────────────────────────────────────────────
export function renderSettings(container, { prefs, usage, usageError, cacheInfo, proxyConfigured, onChange, onClose, onClearCache, onRefreshUsage, onTeach, unknownTerms }) {
  const field = (label, input) => el('div', {}, el('label', {}, label), input);
  container.replaceChildren(
    el('div', { class: 'grab', 'aria-hidden': 'true' }),
    el('div', { class: 'sheet-head' }, el('h2', {}, 'eumaps'), el('button', { type: 'button', class: 'icon-btn ghost', 'aria-label': 'Close', onClick: onClose }, '✕')),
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
      unknownTerms?.length && proxyConfigured && usage?.features?.learning ? el('div', {}, el('h3', {}, 'Teach eumaps'), el('p', { class: 'note' }, `“${unknownTerms.join('”, “')}” isn’t in the knowledge files yet.`), el('button', { type: 'button', class: 'btn small', onClick: () => onTeach(unknownTerms) }, 'Ask Claude what it means')) : null,
      el('h3', {}, 'On this device'),
      el('p', { class: 'note' }, cacheInfo),
      el('button', { type: 'button', class: 'btn small', onClick: onClearCache }, 'Clear cached map data'),
      el('p', { class: 'note', style: 'margin-top:16px' }, 'Base list from OpenStreetMap via Overpass, cached per tile for a week. No account, no analytics. Reviews are never downloaded — the Google Maps button hands you over.'),
      el('div', { class: 'motto' }, 'eumaps · part of the eu family'),
    ),
  );
}

function renderUsage(usage, error, onRefresh) {
  if (error) return el('p', { class: 'note' }, `Could not read usage: ${error} `, el('button', { type: 'button', class: 'btn small', onClick: onRefresh }, 'Retry'));
  if (!usage) return el('p', { class: 'note' }, 'Loading…');
  const grid = el('div', { class: 'usage' });
  for (const [sku, u] of Object.entries(usage.skus || {})) {
    const pct = u.cap ? Math.min(100, Math.round((u.used / u.cap) * 100)) : 0;
    grid.append(el('span', {}, u.label || sku), el('b', {}, u.cap ? `${u.used} / ${u.cap}` : `${u.used}`), el('div', { class: 'bar' }, el('i', { class: pct > 85 ? 'warn' : '', style: `width:${pct}%` })));
  }
  return el('div', {}, grid, el('button', { type: 'button', class: 'btn small', onClick: onRefresh }, 'Refresh'));
}
