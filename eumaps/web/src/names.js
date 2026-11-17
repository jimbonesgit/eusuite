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

/** A name folded for matching — the same folding bake/bake.py `fold` applies: accents off, ß → ss, lowercase, words. */
export function fold(s) {
  return String(s || '').replace(/ß/g, 'ss').replace(/ẞ/g, 'ss').normalize('NFKD').replace(/[̀-ͯ]/g, '').toLowerCase().replace(/[^\p{L}\p{N}]+/gu, ' ').trim();
}

/**
 * The words of a name, for matching: folded, filler dropped, abbreviations written out
 * (words/*.json `abbreviations`: "Hbf" is "Hauptbahnhof", "Str." is "Straße"; "Hauptstr."
 * is read as "Hauptstrasse") — the same for what was typed and for what is listed.
 */
export function nameTokens(query, filler = new Set(), abbr = new Map()) {
  return fold(query).split(' ').filter((w) => w && !filler.has(w)).map((w) => abbr.get(w) || (w === 'str' ? 'strasse' : /[a-z]str$/.test(w) ? `${w}asse` : w));
}

const PLACE_TYPES = { c: ['City', 12.5, 0.5], t: ['Town', 13.5, 0.4], v: ['Village', 14.5, 0.2], s: ['Suburb', 14.5, 0.25], h: ['Hamlet', 15, 0.1], q: ['Neighbourhood', 15, 0.15] };

/** Does every query word start a word of the entry? → the share of the entry's words that were typed in full (0 = no match). */
function matchScore(q, entryTokens) {
  let exact = 0;
  for (const w of q) {
    let hit = 0;
    for (const t of entryTokens) { if (t === w) { hit = 2; break; } if (w.length >= 3 && t.startsWith(w)) hit = 1; }
    if (!hit) return 0;
    if (hit === 2) exact++;
  }
  return 0.2 + (0.8 * exact) / Math.max(q.length, entryTokens.length);
}

export class Gazetteer {
  /** layer: a FoodLayer (names(), streetShard(letter)). kindLabel: kind id → its label. */
  constructor({ layer = null, kindLabel = (k) => k, abbr = new Map() } = {}) {
    this.layer = layer; this.kindLabel = kindLabel; this.abbr = abbr;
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
        this.places = d.places.map(([name, type, lat, lon, pop, alt]) => ({ name, type, lat, lon, pop: pop || 0, tokens: nameTokens(`${name} ${alt || ''}`, undefined, this.abbr) }));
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
      let s = matchScore(q, e.tokens);
      if (!s) return;
      if (!named && e.tokens.join(' ') !== whole) return;
      s += bonus;
      out.push({ name: e.name, what, lat: e.lat, lon: e.lon, zoom, score: s, m: center ? distanceM(center.lat, center.lon, e.lat, e.lon) : null, source: 'baked', ...extra });
    };
    for (const p of this.places) { const [label, zoom, rank] = PLACE_TYPES[p.type] || PLACE_TYPES.v; consider(p, label, zoom, rank + Math.min(0.2, Math.log10(1 + p.pop) / 30)); }
    for (const f of this.features) consider(f, this.kindLabel(f.kind), 16.5, 0.3, { key: `osm:${f.key}`, kind: f.kind });
    out.sort((a, b) => b.score - a.score || (a.m ?? 0) - (b.m ?? 0));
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
    const letters = [...new Set(q.map((w) => w[0]))].filter((l) => this.data.streets.includes(l)).slice(0, 4);
    const out = [];
    for (const letter of letters) {
      for (const [name, lat, lon, loc, town] of await this.layer.streetShard(letter)) {
        const own = nameTokens(name, undefined, this.abbr);
        if (!q.some((w) => own.some((t) => t === w || (w.length >= 3 && t.startsWith(w))))) continue; // the street's own name must be typed, not only its town
        const l = this.places[loc], t = this.places[town];
        const s = matchScore(q, [...own, ...(l ? l.tokens : []), ...(t ? t.tokens : [])]);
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
