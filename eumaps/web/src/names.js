// Finding a place you are NOT looking at — a town, a street, a station across the country —
// by its name. Two sources, both only ever read because a person searched:
//
//   · the GAZETTEER baked beside the food layer (bake/bake.py → <layer>/names/): towns,
//     suburbs and villages, major named features, and street names with their locality.
//     On the device; nobody is asked. Covers the baked regions only.
//   · a place-name search SERVER, for everywhere else — asked by main.js on its own tap,
//     once, after the ask that says what is sent to whom (route.js `names`). Not in here.
//
// No DOM in here.

import { distanceM } from './places.js';
import { normalize } from './knowledge.js';
import { lettersApart, spellSlack } from './search.js';

/**
 * A name folded for matching, in any script: optional marks off (é = e, ł = l, ß = ss, Arabic
 * and Hebrew points), lowercase, words — the knowledge layer's own folding (knowledge.js
 * `normalize`), with an apostrophe parting words as the baker parts them.
 */
export function fold(s) {
  return normalize(String(s || '').replace(/[’'`´]/g, ' '));
}

/** How bakes made before 2026-11-17 folded a name (bake.py): only the first letter matters — street shards are filed under it. */
function legacyInitial(word) {
  return String(word || '').replace(/ß/g, 'ss').normalize('NFKD').replace(/\p{M}/gu, '').toLowerCase().replace(/[^\p{L}\p{N}]+/gu, '')[0] || '';
}

const NO_ABBR = { abbr: new Map(), abbrAll: new Map(), abbrSuffix: [] };
/** Abbreviations as the language files give them (Knowledge: abbr, abbrAll, abbrSuffix) — or a plain Map short → long. */
function abbrOf(a) { return !a ? NO_ABBR : a instanceof Map ? { abbr: a, abbrAll: new Map(), abbrSuffix: [] } : { abbr: a.abbr || new Map(), abbrAll: a.abbrAll || new Map(), abbrSuffix: a.abbrSuffix || [] }; }

/**
 * The words of a name, for matching: folded, filler dropped, abbreviations written out
 * (words/<lang>.json `abbreviations`: "Hbf" is "Hauptbahnhof"; `suffix_abbreviations`:
 * "Hauptstr." is "Hauptstrasse") — the same for what was typed and for what is listed. An
 * abbreviation that languages read differently ("St": Street, Sankt, Saint) stays as written
 * and matches any of its readings (sameWord).
 */
export function nameTokens(query, filler = new Set(), abbr = null) {
  const ab = abbrOf(abbr);
  const all = fold(query).split(' ').filter(Boolean), kept = all.filter((w) => !filler.has(w));
  // (A name made only of words that are filler in some language — "Var", "Die" — is still a name.)
  return (kept.length ? kept : all).map((w) => {
    if ((ab.abbrAll.get(w)?.size || 0) > 1) return w;
    if (ab.abbr.has(w)) return ab.abbr.get(w);
    for (const [short, long] of ab.abbrSuffix) if (w.length > short.length && w.endsWith(short) && /\p{L}/u.test(w[w.length - short.length - 1])) return w.slice(0, -short.length) + long;
    return w;
  });
}

/** Two name words are one when they are the same, or one is an abbreviation that may stand for the other. */
function sameWord(a, b, all) {
  return a === b || !!all.get(a)?.has(b) || !!all.get(b)?.has(a);
}

const PLACE_TYPES = { c: ['City', 12.5, 0.5], t: ['Town', 13.5, 0.4], v: ['Village', 14.5, 0.2], s: ['Suburb', 14.5, 0.25], h: ['Hamlet', 15, 0.1], q: ['Neighbourhood', 15, 0.15] };

/**
 * May a typed word count as the start of a longer name? From 3 letters — but from 2 in Han, Kana or Hangul,
 * where one sign carries a syllable or a word (東京 → 東京都, 서울 → 서울특별시). A whole name of any length always counts.
 */
const DENSE = /^[\p{Script=Han}\p{Script=Hiragana}\p{Script=Katakana}\p{Script=Hangul}ー々]+$/u;
function prefixOk(w) { return w.length >= 3 || (w.length === 2 && DENSE.test(w)); }

/** Does every query word start a word of the entry? → the share of the entry's words that were typed in full (0 = no match). */
function matchScore(q, entryTokens, all = NO_ABBR.abbrAll) {
  let exact = 0;
  for (const w of q) {
    let hit = 0;
    for (const t of entryTokens) { if (sameWord(t, w, all)) { hit = 2; break; } if (prefixOk(w) && t.startsWith(w)) hit = 1; }
    if (!hit) return 0;
    if (hit === 2) exact++;
  }
  return 0.2 + (0.8 * exact) / Math.max(q.length, entryTokens.length);
}

export class Gazetteer {
  /** layer: a FoodLayer (names(), streetShard(letter)). kindLabel: kind id → its label. */
  constructor({ layer = null, kindLabel = (k) => k, abbr = null } = {}) {
    this.layer = layer; this.kindLabel = kindLabel; this.abbr = abbrOf(abbr);
    this.data = null; this.loading = null;
    this.places = []; this.features = [];
  }

  setLayer(layer) { this.layer = layer; this.data = null; this.loading = null; this.places = []; this.features = []; }

  /** Read the gazetteer once (null where the layer has none). */
  load() {
    if (!this.loading) {
      this.loading = Promise.resolve(this.layer?.names?.()).then((d) => {
        if (!d || !Array.isArray(d.places)) return null;
        this.data = d;
        this.places = d.places.map(([name, type, lat, lon, pop, alt]) => ({ name, type, lat, lon, pop: pop || 0, tokens: nameTokens(`${name} ${alt || ''}`, undefined, this.abbr), own: alt ? nameTokens(name, undefined, this.abbr) : null }));
        this.features = (d.features || []).map(([name, kind, lat, lon, key]) => ({ name, kind, lat, lon, key, tokens: nameTokens(name, undefined, this.abbr) }));
        return d;
      }).catch(() => null);
    }
    return this.loading;
  }

  get ready() { return !!this.data; }

  /**
   * Towns and major features whose name the query spells. Synchronous over what is loaded.
   * `named` = the query holds a word the knowledge layer does not know (a name, then); without
   * one only a name typed in full counts — "park" must not offer every Park Street.
   * → [{ name, what, lat, lon, zoom, score, m, source: 'baked', key? }], best first.
   */
  lookup(query, { filler, named = true, center = null, limit = 5 } = {}) {
    if (!this.data) return [];
    const q = nameTokens(query, filler, this.abbr).filter((w) => !/^\d+$/.test(w));
    if (!q.length) return [];
    const whole = q.join(' ');
    const out = [];
    const consider = (e, what, zoom, bonus, extra = {}) => {
      let s = matchScore(q, e.tokens, this.abbr.abbrAll);
      if (!s) return;
      if (!named && e.tokens.join(' ') !== whole) return;
      s += bonus;
      // Spelled by its own (local) name, or only by one of its names in another language?
      const local = e.own ? matchScore(q, e.own, this.abbr.abbrAll) > 0 : true;
      out.push({ name: e.name, what, local, lat: e.lat, lon: e.lon, zoom, score: s, m: center ? distanceM(center.lat, center.lon, e.lat, e.lon) : null, source: 'baked', ...extra });
    };
    for (const p of this.places) { const [label, zoom, rank] = PLACE_TYPES[p.type] || PLACE_TYPES.v; consider(p, label, zoom, rank + Math.min(0.2, Math.log10(1 + p.pop) / 30)); }
    for (const f of this.features) consider(f, this.kindLabel(f.kind), 16.5, 0.3, { key: `osm:${f.key}`, kind: f.kind });
    // Equally good matches: the one whose LOCAL name was typed before the one found through another language's name; then the nearer.
    out.sort((a, b) => b.score - a.score || b.local - a.local || (a.m ?? 0) - (b.m ?? 0));
    return out.slice(0, limit);
  }

  /**
   * Streets by name, with the locality each lies in ("Karl-Liebknecht-Straße, Südvorstadt (Leipzig)").
   * Reads the shards for the query's words (a street is filed under the first letter of its name), so
   * it is asked for on an explicit search only. A house number in the query is ignored.
   */
  async streets(query, { filler, center = null, limit = 6 } = {}) {
    if (!(await this.load()) || !this.data.streets?.length) return [];
    const q = nameTokens(query, filler, this.abbr).filter((w) => !/^\d+$/.test(w));
    if (!q.length) return [];
    // Filed under the first letter as the baker folded it: today's folding, and the one older bakes used (Ł under ł, not l).
    const typed = String(query).split(/[^\p{L}\p{N}]+/u).map(legacyInitial);
    const letters = [...new Set([...q.map((w) => w[0]), ...typed])].filter((l) => l && this.data.streets.includes(l)).slice(0, 5);
    const out = [];
    for (const letter of letters) {
      for (const [name, lat, lon, loc, town] of await this.layer.streetShard(letter)) {
        const own = nameTokens(name, undefined, this.abbr);
        if (!q.some((w) => own.some((t) => sameWord(t, w, this.abbr.abbrAll) || (prefixOk(w) && t.startsWith(w))))) continue; // the street's own name must be typed, not only its town
        const l = this.places[loc], t = this.places[town];
        const s = matchScore(q, [...own, ...(l ? l.tokens : []), ...(t ? t.tokens : [])], this.abbr.abbrAll);
        if (!s) continue;
        const where = [l?.name, t && t !== l ? t.name : null].filter(Boolean);
        out.push({ name: `${name}${where.length ? `, ${where[0]}${where[1] ? ` (${where[1]})` : ''}` : ''}`, what: 'Street', lat, lon, zoom: 16.5, score: s, m: center ? distanceM(center.lat, center.lon, lat, lon) : null, source: 'baked' });
      }
    }
    out.sort((a, b) => b.score - a.score || (a.m ?? 0) - (b.m ?? 0));
    return out.slice(0, limit);
  }

  /** The nearest town, suburb or village to a point ("What's here"), within `reachM`. */
  nearest(lat, lon, reachM = 6000) {
    let best = null, bd = reachM;
    for (const p of this.places) {
      if (Math.abs(p.lat - lat) > 0.08 || Math.abs(p.lon - lon) > 0.13) continue;
      const d = distanceM(lat, lon, p.lat, p.lon);
      if (d < bd) { bd = d; best = p; }
    }
    return best ? { name: best.name, what: (PLACE_TYPES[best.type] || PLACE_TYPES.v)[0], m: bd } : null;
  }
}

// ── names from other lists: the countries, the map's own names ────────────
/**
 * WHERE THE GAZETTEER IS NOT (Jim, 2026-11-23: "searching cities, towns, countries, provinces must
 * work"). The gazetteer is baked for the baked regions only, and the place-name server is asked only
 * when a person has chosen one; everywhere else a city or a country typed found nothing. Two lists the
 * device already has answer the same way as the gazetteer, nothing sent:
 *   · countryEntries: every country, named by the browser in each language (Intl.DisplayNames) and
 *     placed by data/country_points.json (bake/bake_country_points.py, from the country grid);
 *   · the names the map's own tiles carry (regions, provinces, cities, towns: main.js mapNameEntries) —
 *     only as far as the map has loaded them.
 * entries: [{ name, alt: [other names], what, lat, lon, zoom, rank, names?, bbox?, geo? }]
 * → hits as Gazetteer.lookup gives them (source: 'device'), best first.
 */
export function matchNames(query, entries, { filler, abbr = null, named = true, center = null, limit = 5 } = {}) {
  const ab = abbrOf(abbr);
  const q = nameTokens(query, filler, ab).filter((w) => !/^\d+$/.test(w));
  if (!q.length || !entries?.length) return [];
  const whole = q.join(' ');
  const out = [];
  for (const e of entries) {
    if (!e.tokens) prepEntry(e, ab);
    let s = matchScore(q, e.tokens, ab.abbrAll);
    if (!s) continue;
    // Without a word nobody knows ("italy" is also a cuisine's word), only a name typed in full counts.
    if (!named && !e.each.some((t) => t.join(' ') === whole)) continue;
    // Typed in full as one of its names: as strong as a name can be (a country's tokens hold every language's name).
    if (e.each.some((t) => t.join(' ') === whole)) s = Math.max(s, 1);
    const local = matchScore(q, e.own, ab.abbrAll) > 0;
    out.push({ name: e.name, names: e.names || {}, what: e.what, local, lat: e.lat, lon: e.lon, zoom: e.zoom, score: s + (e.rank || 0), m: center ? distanceM(center.lat, center.lon, e.lat, e.lon) : null, source: 'device', keys: e.each.map((t) => t.join(' ')), ...(e.where ? { where: e.where } : {}), ...(e.bbox ? { bbox: e.bbox } : {}), ...(e.geo ? { geo: true } : {}), ...(e.list ? { list: e.list } : {}) });
  }
  out.sort((a, b) => b.score - a.score || b.local - a.local || (a.m ?? 0) - (b.m ?? 0));
  return out.slice(0, limit);
}

/**
 * Towns and regions whose WHOLE name is a letter or two off what was typed ("lepzig"): offered only where
 * no list knows the name as it was spelt. Hits as matchNames gives them, with `typo` = the letters wrong.
 */
export function closeNames(query, entries, { abbr = null, center = null, limit = 3 } = {}) {
  const q = fold(query), slack = spellSlack(q.length);
  if (q.length < 5 || !slack) return [];
  const ab = abbrOf(abbr), out = [];
  for (const e of entries || []) {
    if (!e.tokens) prepEntry(e, ab);
    let d = Infinity;
    for (const t of e.each) d = Math.min(d, lettersApart(q, t.join(' '), slack));
    if (d === Infinity) continue;
    out.push({ name: e.name, names: e.names || {}, what: e.what, local: true, lat: e.lat, lon: e.lon, zoom: e.zoom, score: 0.5 - 0.2 * d + (e.rank || 0), typo: d, m: center ? distanceM(center.lat, center.lon, e.lat, e.lon) : null, source: 'device', ...(e.where ? { where: e.where } : {}), ...(e.bbox ? { bbox: e.bbox } : {}), ...(e.geo ? { geo: true } : {}) });
  }
  out.sort((a, b) => a.typo - b.typo || b.score - a.score || (a.m ?? 0) - (b.m ?? 0));
  return out.slice(0, limit);
}

/** An entry's names cut into words for matching, once (kept on the entry). */
function prepEntry(e, ab) {
  e.own = nameTokens(e.name, undefined, ab);
  e.each = [e.name, ...(e.alt || [])].map((n) => nameTokens(n, undefined, ab));
  e.tokens = [...new Set(e.each.flat())];
}

/**
 * Cut a long list's names into words ahead of the first search, a slice at a time while the phone is idle
 * (the world list: some 12,000 entries, too many to do under the first key pressed). → a stop function.
 */
export function warmEntries(entries, { abbr = null, slice = 400, later = (f) => setTimeout(f, 30) } = {}) {
  const ab = abbrOf(abbr);
  let i = 0, stopped = false;
  const step = () => {
    if (stopped) return;
    for (const end = Math.min(entries.length, i + slice); i < end; i++) if (!entries[i].tokens) prepEntry(entries[i], ab);
    if (i < entries.length) later(step);
  };
  later(step);
  return () => { stopped = true; };
}

/** A country's name in a language, from the browser (Intl.DisplayNames) — '' where it has none. */
function countryNamer() {
  const namers = new Map();
  return (lang, code) => {
    if (!namers.has(lang)) { try { namers.set(lang, new Intl.DisplayNames([lang], { type: 'region', fallback: 'none' })); } catch { namers.set(lang, null); } }
    try { return namers.get(lang)?.of(code) || ''; } catch { return ''; }
  };
}

/**
 * Every country as an entry for matchNames. points: country_points.json's `countries`; langs: the
 * reader's languages; localLangs(code): the languages on the country's signs (countries.json). Listed
 * under its local name with the reader's beside it, as every place is (DECISIONS 2026-11-17).
 */
export function countryEntries(points, { langs = ['en'], localLangs = () => [] } = {}) {
  const nameIn = countryNamer();
  const reader = langs[0] || 'en';
  const out = [];
  for (const [code, [lat, lon, west, south, east, north]] of Object.entries(points || {})) {
    const local = localLangs(code) || [];
    const mine = nameIn(reader, code), own = local.length ? nameIn(local[0], code) : '';
    const name = own || mine || nameIn('en', code);
    if (!name) continue;
    const alt = [...new Set([...langs, ...local, 'en'].map((l) => nameIn(l, code)).filter((n) => n && n !== name))];
    out.push({ name, alt, names: mine && mine !== name ? { [reader]: mine } : {}, what: 'Country', lat, lon, zoom: 5, rank: 0.6, bbox: [west, south, east, north], geo: true, code });
  }
  return out;
}

/**
 * The world's cities, towns and provinces as entries for matchNames (Jim, 2026-11-23: "ship with a
 * world list of cities so names work offline"). doc: data/world_places.json (bake/bake_world_places.py,
 * from Natural Earth); langs: the reader's languages, the first eumaps has names in is the one shown.
 * Each is listed under its local name with the reader's beside it, and says where it is in the reader's
 * language: "Paris" · "City · Île-de-France, France". A city goes to where its places begin (and is
 * searched there, as a city named by the map's tiles); a province is shown whole (its bounds).
 */
export const WORLD_RANK = { region: 0.45, place: 0.4, pop: 25, popMax: 0.3 };
export function worldEntries(doc, { langs = ['en'] } = {}) {
  if (!doc || !Array.isArray(doc.places) || !Array.isArray(doc.regions)) return [];
  const have = Array.isArray(doc.langs) ? doc.langs : ['en', 'de', 'fr', 'ja'];
  const reader = langs.find((l) => have.includes(l)) || null;
  const ui = langs[0] || 'en';
  const nameIn = countryNamer();
  const countries = new Map();
  const countryName = (cc) => { if (!countries.has(cc)) countries.set(cc, nameIn(ui, cc) || nameIn('en', cc) || cc); return countries.get(cc); };
  // "local|en|de|fr|ja|alt…": "" = what it falls back to (en → local; de, fr, ja → en, else local), "=" = the local name.
  const unpack = (packed) => {
    const f = String(packed || '').split('|');
    const local = f[0] || '';
    const by = {};
    have.forEach((l, i) => {
      const v = f[i + 1] || '';
      by[l] = v === '=' ? local : v || (l === 'en' ? local : by.en || local);
    });
    return { local, by, alt: f.slice(have.length + 1).filter(Boolean) };
  };
  const shown = (n) => (reader && n.by[reader]) || n.local;
  const others = (n) => [...new Set([...Object.values(n.by), ...n.alt].filter((x) => x && x !== n.local))];
  const mineOf = (n) => { const m = reader ? n.by[reader] : ''; return m && m !== n.local ? { [reader]: m } : {}; };
  const regions = doc.regions.map(([packed, lat, lon, w, s, e, nn, cc, sr, up], i) => {
    const n = unpack(packed);
    const wrap = (x) => (x < -180 ? x + 360 : x > 180 ? x - 360 : x);
    return { i, n, lat, lon, cc, sr, up, bbox: [wrap(+(lon - w / 10).toFixed(2)), Math.max(-85, +(lat - s / 10).toFixed(2)), wrap(+(lon + e / 10).toFixed(2)), Math.min(85, +(lat + nn / 10).toFixed(2))] };
  });
  // Where a place or a province is: the region it lies in (when that is not just the country again), and the country.
  const wheres = new Map();
  const whereOf = (r, cc) => {
    const k = `${r ? r.i : -1}|${cc}`;
    if (wheres.has(k)) return wheres.get(k);
    const country = countryName(cc);
    const reg = r ? shown(r.n) : '';
    const w = [reg && reg !== country ? reg : null, country].filter(Boolean).join(', ');
    wheres.set(k, w);
    return w;
  };
  const out = [];
  for (const r of regions) {
    const up = r.up >= 0 ? regions[r.up] : null;
    out.push({ name: r.n.local, alt: others(r.n), names: mineOf(r.n), what: 'Region', where: whereOf(up, r.cc), lat: r.lat, lon: r.lon, zoom: 7, rank: WORLD_RANK.region + (10 - Math.min(10, r.sr)) / 200, bbox: r.bbox, geo: true, list: 'world' });
  }
  for (const [packed, lat, lon, cc0, ri, popK, cap] of doc.places) {
    const n = unpack(packed);
    const r = ri >= 0 ? regions[ri] : null;
    const cc = cc0 || r?.cc || '';
    const city = cap > 0 || popK >= 100;
    out.push({ name: n.local, alt: others(n), names: mineOf(n), what: city ? 'City' : 'Town', where: whereOf(r, cc), lat, lon, zoom: city ? 12 : 13, rank: WORLD_RANK.place + Math.min(WORLD_RANK.popMax, Math.log10(1 + popK * 1000) / WORLD_RANK.pop), list: 'world' });
  }
  return out;
}

/**
 * The same place found in two lists (the gazetteer, the world list, the map's own names)? Both kinds of
 * place (a town, or a region / province), a name in common, and near: a town within 20 km, a region whose
 * point lies inside the other's bounds (or within 50 km). A country is never the same as a region.
 * hits carry `keys` (their names folded, from matchNames) or a name.
 */
export function samePlace(a, b) {
  if (!!a.geo !== !!b.geo || (a.what === 'Country') !== (b.what === 'Country')) return false;
  const keys = (h) => new Set(h.keys || [nameTokens(h.name).join(' ')]);
  const ka = keys(a);
  if (![...keys(b)].some((k) => ka.has(k))) return false;
  const m = distanceM(a.lat, a.lon, b.lat, b.lon);
  if (!a.geo) return m < 20000;
  const inBox = (bb, p) => !!bb && p.lat >= bb[1] && p.lat <= bb[3] && (bb[0] <= bb[2] ? p.lon >= bb[0] && p.lon <= bb[2] : p.lon >= bb[0] || p.lon <= bb[2]);
  return m < 50000 || inBox(a.bbox, b) || inBox(b.bbox, a);
}
