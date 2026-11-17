// The knowledge layer: loads web/data/*.json and builds the indices the
// search uses. Everything here is plain lookups over data; nothing about a
// place, a city or a language is hardcoded.

import { KINDS } from './kinds.js';

/** How surely a kind of place offers a thing (things.json, inferences.json): the weight, the confidence, how far from "it says so". */
export const STRENGTHS = {
  definition: { weight: 0.9, confidence: 0.8, steps: 1, word: '' },
  usually: { weight: 0.7, confidence: 0.6, steps: 2, word: 'usually ' },
  sometimes: { weight: 0.4, confidence: 0.45, steps: 3, word: 'sometimes ' },
};

/**
 * Does a tag rule hold for these tags? 'key=value' (one of a ;-list counts), 'key=*' (any
 * value), 'key~regex', and 'a&b' for both. The 'tag:' prefix of a signal is optional.
 */
export function tagMatch(spec, tags) {
  if (!tags) return null;
  let hit = null;
  for (const part of spec.replace(/^tag:/, '').split('&')) {
    const eq = part.indexOf('='), tilde = part.indexOf('~');
    let key, ok;
    if (tilde >= 0 && (eq < 0 || tilde < eq)) {
      key = part.slice(0, tilde);
      ok = tags[key] != null && new RegExp(part.slice(tilde + 1), 'i').test(tags[key]);
    } else {
      key = part.slice(0, eq);
      const val = part.slice(eq + 1), v = tags[key];
      ok = v != null && (val === '*' ? v !== 'no' : v === val || String(v).split(';').some((x) => x.trim() === val));
    }
    if (!ok) return null;
    if (!hit) hit = `${key}=${tags[key]}`;
  }
  return hit;
}

/** Fold a string for matching: lowercase, strip accents, collapse punctuation. */
export function normalize(s) {
  if (!s) return '';
  return s
    .normalize('NFKD')
    .replace(/[̀-ͯ]/g, '')      // combining marks (accents, tones)
    .toLowerCase()
    .replace(/[’'`´]/g, '')                // apostrophes vanish: "po' boy" → "po boy"
    .replace(/[^\p{L}\p{N}]+/gu, ' ')      // everything else becomes a space
    .trim()
    .replace(/\s+/g, ' ');
}

/** Words of a folded string. CJK/Thai scripts have no spaces; they are matched as substrings. */
export function words(s) {
  return normalize(s).split(' ').filter(Boolean);
}

/** Dish names that are also everyday small words in names (Italian dal/del, Spanish los moros, English sub). */
const NAME_SMALL_WORDS = new Set(['dal', 'del', 'moros', 'sub', 'con', 'pan']);

/** Word endings tried when a name word is not in the lexicon as written (longest first). */
const INFLECTIONS = ['isches', 'ischen', 'ischer', 'ische', 'iques', 'ique', 'ianas', 'ianos', 'iana', 'iano', 'es', 'en', 'er', 'em', 'e', 's', 'a', 'o', 'i'];

export class Knowledge {
  constructor() {
    this.cuisines = new Map();        // id → cuisine
    this.vibes = new Map();           // id → vibe
    this.dishes = new Map();          // id → dish
    this.aliasToCuisine = new Map();  // normalized alias → Set<id>
    this.ownNames = new Set();        // normalized labels, ids and OSM values: a cuisine's own name
    this.osmValueToCuisine = new Map(); // osm cuisine value → Set<id>
    this.aliasToVibe = new Map();     // normalized alias → Set<id>
    this.nameToDish = new Map();      // normalized dish name → Set<dishId>
    this.wordTokens = new Map();      // normalized token → [lexicon entries] (match: word)
    this.prefixTokens = [];           // [{norm, entry}] (match: prefix)
    this.substringTokens = [];        // [{raw, norm, entry}] (match: substring, raw lowercase)
    this.scriptTokens = [];           // [{re, entry}] (match: script — the writing system of a name)
    this.children = new Map();        // cuisine id → Set<child id>
    this.learned = [];                // lexicon entries added at runtime
    this.nonLatinDishNames = [];      // [normalized name, Set<dishId>] for scripts without spaces
    this.memo = new Map();            // descendants / ancestors / lineage, computed once each
    this.nameHits = new WeakMap();    // place → { lexHits, dishHits }: a name means the same every search
    this.maxPhraseWords = 1;
    // ── beyond food (kinds.json, things.json, inferences.json, words/*.json) ──
    this.gkinds = new Map();          // general kind id → its entry in kinds.json
    this.groups = [];                 // [{ id, label, rank, kinds: [id] }] in the order people need them
    this.quickFood = [];              // food kinds offered as chips before any search
    this.tagIndex = new Map();        // OSM key → [{ order, id, value | null, more: [[key, value]] }]
    this.valueKind = new Map();       // a bare OSM value ("pharmacy") → kind id, for map-tile POIs
    this.offers = new Map();          // thing or facility id → what offers it, how surely
    this.offerOfKind = new Map();     // general kind id → the facility that is that kind (atm → "has a cash machine")
    this.facilitiesAt = new Map();    // host kind id → [facility]
    this.generalWords = new Map();    // folded word or phrase → [{ type: 'kind' | 'thing', ref, weight, lang }]
    this.filler = new Set();          // words of a question that carry no meaning ("where can I buy")
    this.abbr = new Map();            // abbreviations in names, folded: "hbf" → "hauptbahnhof" (words/*.json `abbreviations`)
    this.kindHours = new Map();       // kind id → what is usually true of its hours
    this.promSignals = [];            // [{ signal, add, says }]
    this.languages = [];              // languages the general words are in
    this.prom = new WeakMap();        // place → { score, says }
  }

  static async load(baseUrl = './data/') {
    const index = await (await fetch(baseUrl + 'index.json')).json();
    const get = (f) => fetch(baseUrl + f).then((r) => r.json());
    const [cuisines, vibes, lexicon, ...dishFiles] = await Promise.all([get(index.cuisines), get(index.vibes), get(index.name_lexicon), ...index.dishes.map(get)]);
    // Beyond food: absent from an older index, the app is the food finder it was.
    const optional = (f) => (f ? get(f).catch(() => null) : Promise.resolve(null));
    const [kinds, things, inferences, ...words] = await Promise.all([optional(index.kinds), optional(index.things), optional(index.inferences), ...(index.words || []).map(optional)]);
    const k = new Knowledge();
    k.build({
      cuisines: cuisines.cuisines,
      vibes: vibes.vibes,
      tokens: lexicon.tokens,
      dishes: dishFiles.flatMap((d) => d.dishes),
      general: kinds ? { kinds, things, inferences, words: words.filter(Boolean) } : null,
    });
    return k;
  }

  build({ cuisines, vibes, tokens, dishes, general = null }) {
    const add = (map, key, val) => {
      if (!key) return;
      if (!map.has(key)) map.set(key, new Set());
      map.get(key).add(val);
    };
    for (const c of cuisines) {
      this.cuisines.set(c.id, c);
      add(this.aliasToCuisine, normalize(c.label), c.id);
      add(this.aliasToCuisine, normalize(c.id.replace(/_/g, ' ')), c.id);
      this.ownNames.add(normalize(c.label)).add(normalize(c.id.replace(/_/g, ' ')));
      for (const v of c.osm_values) this.ownNames.add(normalize(v.replace(/_/g, ' ')));
      for (const a of c.aliases) add(this.aliasToCuisine, normalize(a), c.id);
      for (const v of c.osm_values) {
        add(this.osmValueToCuisine, v, c.id);
        add(this.aliasToCuisine, normalize(v.replace(/_/g, ' ')), c.id);
      }
      for (const p of c.parents) add(this.children, p, c.id);
    }
    for (const v of vibes) {
      this.vibes.set(v.id, v);
      add(this.aliasToVibe, normalize(v.label), v.id);
      for (const a of v.aliases) add(this.aliasToVibe, normalize(a), v.id);
    }
    for (const d of dishes) {
      this.dishes.set(d.id, d);
      for (const n of d.names) add(this.nameToDish, normalize(n.text), d.id);
    }
    for (const [key, ids] of this.nameToDish) if (key.length >= 2 && !/^[a-z0-9 ]+$/.test(key)) this.nonLatinDishNames.push([key, ids]);
    for (const t of tokens) this.addToken(t);
    for (const key of [...this.aliasToCuisine.keys(), ...this.aliasToVibe.keys(), ...this.nameToDish.keys()]) {
      const n = key.split(' ').length;
      if (n > this.maxPhraseWords) this.maxPhraseWords = n;
    }
    if (general) this.buildGeneral(general);
    this.maxPhraseWords = Math.min(this.maxPhraseWords, 5);
  }

  // ── beyond food ─────────────────────────────────────────────────────────
  /**
   * Kinds of place other than food, the things they offer, what they usually have inside,
   * and the everyday words for all of it — every bit of it data (web/data, docs/KNOWLEDGE.md).
   */
  buildGeneral({ kinds, things, inferences, words = [] }) {
    const groups = new Map((kinds.groups || []).map((g) => [g.id, { ...g, kinds: [] }]));
    (kinds.kinds || []).forEach((k, order) => {
      if (KINDS[k.id] && !this.gkinds.has(k.id)) return; // a food kind keeps its food meaning
      this.gkinds.set(k.id, { ...k, order, rank: k.rank || groups.get(k.group)?.rank || 'near' });
      KINDS[k.id] = k.label; // one table of labels for every kind, food or not
      groups.get(k.group)?.kinds.push(k.id);
      if (k.hours) this.kindHours.set(k.id, k.hours);
      for (const spec of k.tags) {
        const conds = spec.split('&').map((c) => { const i = c.indexOf('='); return [c.slice(0, i), c.slice(i + 1)]; });
        const [key, value] = conds[0];
        if (!this.tagIndex.has(key)) this.tagIndex.set(key, []);
        this.tagIndex.get(key).push({ order, id: k.id, value: value === '*' ? null : value, more: conds.slice(1) });
        if (value !== '*' && conds.length === 1 && !this.valueKind.has(value)) this.valueKind.set(value, k.id);
      }
    });
    this.groups = [...groups.values()].filter((g) => g.kinds.length);
    KINDS.named_place = 'Place'; // something found by its name alone (a street, a building)
    this.quickFood = (kinds.quick_food || []).filter((k) => KINDS[k]);
    this.promSignals = kinds.prominence || [];
    const known = (id) => this.gkinds.has(id) || !!KINDS[id];
    const addOffer = (o, facility) => {
      const at = Object.fromEntries(Object.entries(o.at || {}).filter(([k, s]) => known(k) && STRENGTHS[s]));
      const offer = { ...o, at, facility, tagged: o.tagged || [], denied: o.denied || [] };
      this.offers.set(o.id, offer);
      if (!facility) return;
      if (o.kind && this.gkinds.has(o.kind)) this.offerOfKind.set(o.kind, offer);
      for (const host of Object.keys(at)) { if (!this.facilitiesAt.has(host)) this.facilitiesAt.set(host, []); this.facilitiesAt.get(host).push(offer); }
    };
    for (const f of inferences?.facilities || []) addOffer(f, true);
    for (const t of things?.things || []) addOffer(t, false);
    for (const h of inferences?.hours || []) if (known(h.kind) && !this.kindHours.has(h.kind)) this.kindHours.set(h.kind, h.note);
    const addWord = (entry, type, ref, lang) => {
      const w = typeof entry === 'string' ? entry : entry.w;
      const weight = typeof entry === 'string' ? 1 : entry.weight ?? 1;
      // German ß is typed as ss as often as not: both find the word.
      for (const key of new Set([normalize(w), normalize(w.replace(/ß/g, 'ss'))])) {
        if (!key) continue;
        if (!this.generalWords.has(key)) this.generalWords.set(key, []);
        const list = this.generalWords.get(key);
        const same = list.find((x) => x.type === type && x.ref === ref);
        if (same) same.weight = Math.max(same.weight, weight); else list.push({ type, ref, weight, lang });
        const n = key.split(' ').length;
        if (n > this.maxPhraseWords) this.maxPhraseWords = n;
      }
    };
    for (const file of words) {
      if (!this.languages.includes(file.lang)) this.languages.push(file.lang);
      for (const w of file.filler || []) this.filler.add(normalize(w));
      for (const [short, long] of Object.entries(file.abbreviations || {})) this.abbr.set(normalize(short), normalize(long.replace(/ß/g, 'ss')));
      for (const [id, list] of Object.entries(file.kinds || {})) if (known(id)) for (const w of list) addWord(w, 'kind', id, file.lang);
      for (const [id, list] of Object.entries(file.things || {})) if (this.offers.has(id)) for (const w of list) addWord(w, 'thing', id, file.lang);
    }
    // A kind's and a thing's own label always finds it, whatever the language files hold.
    for (const k of this.gkinds.values()) addWord(k.label, 'kind', k.id, 'en');
    for (const o of this.offers.values()) if (!o.facility) addWord(o.label, 'thing', o.id, 'en');
  }

  isGeneral(kind) { return this.gkinds.has(kind); }

  /** The general kind of a place with these tags (the first in kinds.json's order that fits), or null. */
  kindOf(tags) {
    if (!tags) return null;
    let best = null;
    for (const [key, specs] of this.tagIndex) {
      const v = tags[key];
      if (v == null) continue;
      for (const s of specs) {
        if (best && s.order >= best.order) continue;
        if (s.value !== null && v !== s.value) continue;
        if (s.more.some(([a, b]) => tags[a] !== b)) continue;
        best = s;
      }
    }
    return best ? best.id : null;
  }

  /** The kind a map tile's POI is: its subclass is the raw OSM value ("pharmacy", "museum", "bus_stop"). */
  kindOfTile(subclass, cls) {
    return this.valueKind.get(subclass) || this.valueKind.get(cls) || null;
  }

  /** What makes a place this kind, as tag rules ("amenity=pharmacy", "shop=*", "a=b&c=d"). */
  tagSpecs(kind) { return this.gkinds.get(kind)?.tags || []; }

  /** How surely `kind` offers `offer` where the map is (things.json `where`), or null. */
  strengthAt(offer, kind, country) {
    const local = country && offer.where?.[country];
    if (local && kind in local) return local[kind] && STRENGTHS[local[kind]] ? local[kind] : null;
    return offer.at[kind] || null;
  }

  /**
   * How prominent a place is, from what it says about itself: its kind (a station is a hub),
   * a Wikidata entry, a Wikipedia article, heritage listing … (kinds.json `prominence`).
   * → { score (0 to about 1.5), says: [words] }. Food places are not weighed (their ranking is their own).
   */
  prominence(place) {
    let p = this.prom.get(place);
    if (!p) {
      const k = this.gkinds.get(place.kind);
      let score = k?.prom || 0;
      const says = [];
      for (const s of this.promSignals) if (tagMatch(s.signal, place.tags)) { score += s.add; if (s.add >= 0.1 && s.says !== 'named') says.push(s.says); }
      p = { score: Math.round(score * 100) / 100, says }; // not capped: a main station outranks a halt that also has its Wikipedia article
      this.prom.set(place, p);
    }
    return p;
  }

  /**
   * What this place likely has inside it, by its kind — and what its tags state outright.
   * → [{ id, label, how: 'tagged' | 'definition' | 'usually' | 'sometimes', tag? }], surest first.
   */
  likelyHere(place, country = null) {
    const out = [];
    for (const f of this.facilitiesAt.get(place.kind) || []) {
      if (f.kind === place.kind || f.denied.some((d) => tagMatch(d, place.tags))) continue;
      const tag = f.tagged.map((t) => tagMatch(t, place.tags)).find(Boolean);
      const how = tag ? 'tagged' : this.strengthAt(f, place.kind, country);
      if (how) out.push({ id: f.id, label: f.label, how, tag: tag || null });
    }
    const order = { tagged: 0, definition: 1, usually: 2, sometimes: 3 };
    return out.sort((a, b) => order[a.how] - order[b.how]);
  }

  /** The kinds a search for these chips needs loaded beyond the food base: the kinds asked for and the likely hosts. */
  kindsNeeded(chips, country = null) {
    const out = new Set();
    for (const c of chips) {
      if (c.type === 'kind' && this.gkinds.has(c.ref)) out.add(c.ref);
      if (c.type === 'thing') {
        const o = this.offers.get(c.ref);
        if (!o) continue;
        for (const k of Object.keys(o.at)) if (this.gkinds.has(k) && this.strengthAt(o, k, country)) out.add(k);
        for (const k of o.load || []) if (this.gkinds.has(k)) out.add(k); // kinds wanted only for what their tags state (a vending machine)
      }
    }
    return out;
  }

  addToken(t) {
    if (t.match === 'word') {
      const key = normalize(t.token);
      if (!this.wordTokens.has(key)) this.wordTokens.set(key, []);
      this.wordTokens.get(key).push(t);
    } else if (t.match === 'prefix') {
      this.prefixTokens.push({ norm: normalize(t.token), entry: t });
    } else if (t.match === 'script') {
      this.scriptTokens.push({ re: new RegExp(t.token, 'u'), entry: t });
    } else {
      this.substringTokens.push({ raw: t.token.toLowerCase(), norm: normalize(t.token), entry: t });
    }
  }

  /** Entries learned from use (phase 4). They carry `learned: true` so the UI can say so. */
  addLearned(entries) {
    this.nameHits = new WeakMap(); // what names mean has changed
    for (const e of entries) {
      const t = { ...e, learned: true };
      this.learned.push(t);
      this.addToken(t);
    }
  }

  /** Take back what was taught for a word (Settings › Words you taught): the word means nothing again. */
  forgetLearned(token) {
    const key = normalize(token);
    const left = (this.wordTokens.get(key) || []).filter((t) => !t.learned);
    if (left.length) this.wordTokens.set(key, left); else this.wordTokens.delete(key);
    this.learned = this.learned.filter((t) => normalize(t.token) !== key);
    this.nameHits = new WeakMap();
  }

  cuisine(id) { return this.cuisines.get(id); }
  vibe(id) { return this.vibes.get(id); }
  dish(id) { return this.dishes.get(id); }

  /** Memoised: the graph never changes after build. Callers must not mutate the result. */
  cached(kind, key, make) {
    const k = `${kind}|${key}`;
    if (!this.memo.has(k)) this.memo.set(k, make());
    return this.memo.get(k);
  }

  /** All cuisines below `id` in the parent graph (not including itself). */
  descendants(id) { return this.cached('desc', id, () => this.#descendants(id)); }

  #descendants(id) {
    const out = new Set();
    const stack = [...(this.children.get(id) || [])];
    while (stack.length) {
      const c = stack.pop();
      if (out.has(c)) continue;
      out.add(c);
      for (const g of this.children.get(c) || []) stack.push(g);
    }
    return out;
  }

  /** All cuisines above `id`. */
  ancestors(id) { return this.cached('anc', id, () => this.#ancestors(id)); }

  #ancestors(id) {
    const out = new Set();
    const stack = [...(this.cuisines.get(id)?.parents || [])];
    while (stack.length) {
      const c = stack.pop();
      if (out.has(c)) continue;
      out.add(c);
      for (const p of this.cuisines.get(c)?.parents || []) stack.push(p);
    }
    return out;
  }

  /**
   * Cuisine ids that an OSM `cuisine=` value points at. A value that is not one of the
   * listed OSM values is read as a name for a cuisine: mappers write `koreanisch`,
   * `korea` or `pan asian` too, and a place tagged that way is still Korean or Asian.
   */
  cuisinesForOsmValue(value) {
    const v = (value || '').trim().toLowerCase().replace(/-/g, '_');
    return this.osmValueToCuisine.get(v) || this.cached('osmAlias', v, () => this.aliasToCuisine.get(normalize(v.replace(/_/g, ' '))) || new Set());
  }

  /**
   * The path down the parent graph from `ancestor` to `id`, both included
   * (['african', 'west_african', 'nigerian', 'efik_ibibio']), shortest first; null
   * when `ancestor` is not above `id`. What the evidence shows as a breadcrumb.
   */
  lineage(ancestor, id) { return this.cached('line', `${ancestor}>${id}`, () => this.#lineage(ancestor, id)); }

  #lineage(ancestor, id) {
    if (ancestor === id) return [id];
    const prev = new Map([[id, null]]);
    const queue = [id];
    while (queue.length) {
      const c = queue.shift();
      for (const p of this.cuisines.get(c)?.parents || []) {
        if (prev.has(p)) continue;
        prev.set(p, c);
        if (p === ancestor) {
          const path = [p];
          for (let n = c; n !== null; n = prev.get(n)) path.push(n);
          return path;
        }
        queue.push(p);
      }
    }
    return null;
  }

  /** "West African › Nigerian › Efik-Ibibio" for lineage(ancestor, id); the label alone when they are one. */
  breadcrumb(ancestor, id) {
    const path = this.lineage(ancestor, id) || [id];
    return path.map((c) => this.cuisines.get(c)?.label || c).join(' › ');
  }

  /**
   * Cuisines that are "local" to a place given the ISO codes of where the map is
   * (country first, then subdivisions broadest to narrowest). Children of a local
   * cuisine count too: pizza is local in Italy because Italian is.
   * Returns Map<cuisine id, the code that made it local> — the narrowest code when
   * several match, so the evidence can say "local here (Cross River)".
   */
  localCuisines(codes) {
    const list = (codes || []).filter(Boolean);
    const rank = new Map(list.map((c, i) => [c, i]));
    const out = new Map();
    if (!list.length) return out;
    for (const c of this.cuisines.values()) {
      let best = null;
      for (const code of c.local_to) if (rank.has(code) && (best === null || rank.get(code) > rank.get(best))) best = code;
      if (best !== null) out.set(c.id, best);
    }
    // Children without a region of their own (pizza, sausage, dim sum) inherit from a local
    // parent; children that name their own region (bavarian under german) do not.
    for (const c of this.cuisines.values()) {
      if (out.has(c.id) || c.local_to.length) continue;
      for (const a of this.ancestors(c.id)) if (out.has(a)) { out.set(c.id, out.get(a)); break; }
    }
    return out;
  }

  /** Lexicon and dish hits for a place's names, worked out once per place. */
  placeNameHits(place) {
    let hit = this.nameHits.get(place);
    if (!hit) {
      const lexHits = this.tokensInName(place.name);
      // Names in other languages are often transliterations (name:ja of a Vietnamese
      // place is katakana), so their writing system says nothing about the food.
      for (const alt of Object.values(place.names || {})) if (alt !== place.name) for (const h of this.tokensInName(alt, { scripts: false })) lexHits.push(h);
      hit = { lexHits, dishHits: this.dishesInName(place.name) };
      this.nameHits.set(place, hit);
    }
    return hit;
  }

  /**
   * A cuisine's name read as a name token ("Chino", "Trung Hoa", "Yum Cha"), or null.
   * Its own name (label, OSM value) or a name of several words says it; any other single
   * word (chino, dali, bistro) may mean something else in a name, so it only makes a
   * place possible. Words the lexicon lists keep the lexicon's meaning.
   */
  aliasEntries(word) {
    if (word.length < 4) return null;
    return this.cached('aliasTok', word, () => {
      const ids = this.aliasToCuisine.get(word);
      if (!ids) return null;
      const implies = {};
      const w = word.includes(' ') || (this.ownNames.has(word) && word.length >= 5) ? 0.85 : 0.4;
      for (const id of ids) implies[`cuisine:${id}`] = w;
      return [{ token: word, lang: 'mul', match: 'word', implies, alias: true }];
    });
  }

  /** Lexicon hits inside a place name. Returns [{entry, token}]. */
  tokensInName(name, { scripts = true } = {}) {
    if (!name) return [];
    const hits = [];
    const seen = new Set();
    const ws = words(name);
    const joined = ws.join(' ');
    // word matches, including multi-word tokens and place names ("Río de la Plata")
    for (let n = 1; n <= 5; n++) {
      for (let i = 0; i + n <= ws.length; i++) {
        const phrase = ws.slice(i, i + n).join(' ');
        const entries = this.wordTokens.get(phrase) || (n > 1 ? this.aliasEntries(phrase) : null);
        if (entries) for (const e of entries) if (!seen.has(e)) { seen.add(e); hits.push({ entry: e, token: phrase }); }
      }
    }
    for (const { norm, entry } of this.prefixTokens) {
      if (seen.has(entry)) continue;
      if (ws.some((w) => w.startsWith(norm) && w.length >= norm.length)) { seen.add(entry); hits.push({ entry, token: norm }); }
    }
    const lower = name.toLowerCase();
    for (const { raw, norm, entry } of this.substringTokens) {
      if (seen.has(entry)) continue;
      if (lower.includes(raw) || (norm && joined.includes(norm))) { seen.add(entry); hits.push({ entry, token: raw }); }
    }
    // Inflected words: "Koreanisches Restaurant", "Cucina Siciliana", "Asiatische Küche"
    // carry the same word with an ending the lexicon does not list.
    // A cuisine's own name counts too ("Asiatisch", "Coreano"), as a word of its own.
    for (const w of ws) {
      if (this.wordTokens.has(w) || this.prefixTokens.some(({ norm }) => w.startsWith(norm))) continue;
      const forms = w.length >= 4 ? [w] : [];
      for (const suf of INFLECTIONS) if (w.length >= 6 && w.endsWith(suf) && w.length - suf.length >= 4) { const st = w.slice(0, -suf.length); forms.push(st, st + 'isch', st + 'o'); }
      for (const f of forms) {
        const entries = this.wordTokens.get(f) || this.aliasEntries(f);
        if (!entries) continue;
        for (const e of entries) if (!seen.has(e)) { seen.add(e); hits.push({ entry: e, token: w }); }
        break;
      }
    }
    if (scripts) for (const { re, entry } of this.scriptTokens) if (re.test(name)) hits.push({ entry, token: entry.script || entry.token, script: true });
    return hits;
  }

  /** Dishes named inside a place name. Returns [{dish, text}]. */
  dishesInName(name) {
    if (!name) return [];
    const hits = [];
    const seen = new Set();
    const ws = words(name);
    for (let n = Math.min(6, ws.length); n >= 1; n--) {
      for (let i = 0; i + n <= ws.length; i++) {
        const phrase = ws.slice(i, i + n).join(' ');
        const ids = this.nameToDish.get(phrase);
        if (!ids) continue;
        // A dish word that is also a small word of another language is weak alone in a name:
        // "Dal Moro's Fresh Pasta" is Italian for "from", not lentils. It keeps the place
        // possible (never a miss), it does not make it an answer. In a longer dish name
        // ("dal makhani") it counts in full.
        const small = n === 1 && NAME_SMALL_WORDS.has(phrase);
        for (const id of ids) if (!seen.has(id)) { seen.add(id); hits.push({ dish: this.dishes.get(id), text: phrase, small }); }
      }
    }
    // scripts without spaces: substring over raw name for names that are not latin
    const lower = name.toLowerCase();
    for (const [key, ids] of this.nonLatinDishNames) { // latin handled above
      if (lower.includes(key)) for (const id of ids) if (!seen.has(id)) { seen.add(id); hits.push({ dish: this.dishes.get(id), text: key }); }
    }
    return hits;
  }
}
