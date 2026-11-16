// The knowledge layer: loads web/data/*.json and builds the indices the
// search uses. Everything here is plain lookups over data; nothing about a
// place, a city or a language is hardcoded.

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
  }

  static async load(baseUrl = './data/') {
    const index = await (await fetch(baseUrl + 'index.json')).json();
    const [cuisines, vibes, lexicon, ...dishFiles] = await Promise.all([
      fetch(baseUrl + index.cuisines).then((r) => r.json()),
      fetch(baseUrl + index.vibes).then((r) => r.json()),
      fetch(baseUrl + index.name_lexicon).then((r) => r.json()),
      ...index.dishes.map((f) => fetch(baseUrl + f).then((r) => r.json())),
    ]);
    const k = new Knowledge();
    k.build({
      cuisines: cuisines.cuisines,
      vibes: vibes.vibes,
      tokens: lexicon.tokens,
      dishes: dishFiles.flatMap((d) => d.dishes),
    });
    return k;
  }

  build({ cuisines, vibes, tokens, dishes }) {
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
    this.maxPhraseWords = Math.min(this.maxPhraseWords, 5);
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
