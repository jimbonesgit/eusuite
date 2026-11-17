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

/** Does every query word start a word of the entry? → the share of the entry's words that were typed in full (0 = no match). */
function matchScore(q, entryTokens, all = NO_ABBR.abbrAll) {
  let exact = 0;
  for (const w of q) {
    let hit = 0;
    for (const t of entryTokens) { if (sameWord(t, w, all)) { hit = 2; break; } if (w.length >= 3 && t.startsWith(w)) hit = 1; }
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
        if (!q.some((w) => own.some((t) => sameWord(t, w, this.abbr.abbrAll) || (w.length >= 3 && t.startsWith(w))))) continue; // the street's own name must be typed, not only its town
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
