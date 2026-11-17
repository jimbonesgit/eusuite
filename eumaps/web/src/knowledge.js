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

// ── the script layer: how text is folded and cut, whatever the language ────────────────
// Nothing below knows a language. It knows WRITING: which marks are optional, which letters
// are one letter typed two ways, and which scripts put no spaces between words. What is
// particular to one language (ä typed ae, the article ال written onto a word, a plural
// ending, "Str." in a street name) is data in that language's words file.

/** Letters that do not come apart into base + accent, yet are typed without their mark as often as with it — and the Arabic letters written two ways. */
const FOLD_TABLE = { ß: 'ss', ẞ: 'ss', ł: 'l', ø: 'o', đ: 'd', ð: 'd', þ: 'th', æ: 'ae', œ: 'oe', ı: 'i', 'ى': 'ي', 'ة': 'ه', 'ی': 'ي', 'ک': 'ك' };
const FOLD_RE = /[ßẞłøđðþæœıىةیک]/g;
/** Marks that are optional in writing: Latin, Greek and Cyrillic accents, Arabic harakat and tatweel, Hebrew points. (The vowel signs of Thai or Devanagari are letters, not ornaments: they stay.) */
const OPTIONAL_MARKS = /[̀-ًͯ-ٰٟـ֑-ׇֽֿׁׂׅׄ]/g;

/** Fold a string for matching: lowercase, optional marks off (é = e, ł = l, ß = ss, أ = ا), punctuation to spaces — in any script. */
export function normalize(s) {
  if (!s) return '';
  return s
    .normalize('NFKD')
    .replace(OPTIONAL_MARKS, '')
    .toLowerCase()
    .replace(FOLD_RE, (c) => FOLD_TABLE[c])
    .replace(/[’'`´]/g, '')                    // apostrophes vanish: "po' boy" → "po boy"
    .replace(/[^\p{L}\p{N}\p{M}]+/gu, ' ')     // everything else becomes a space (marks that are letters stay with their letter)
    .trim()
    .replace(/\s+/g, ' ')
    .normalize('NFC');                         // が and 한 are one letter again
}

/** Scripts written without spaces between words (Chinese, Japanese, Thai, Lao, Khmer, Burmese): a query in them is cut into known words. */
const UNSPACED = /[\p{Script=Han}\p{Script=Hiragana}\p{Script=Katakana}\p{Script=Thai}\p{Script=Lao}\p{Script=Khmer}\p{Script=Myanmar}ー々]/u;
const UNSPACED_RUNS = /([\p{Script=Han}\p{Script=Hiragana}\p{Script=Katakana}\p{Script=Thai}\p{Script=Lao}\p{Script=Khmer}\p{Script=Myanmar}ー々\p{M}]+)/u;
export function isUnspaced(s) { return UNSPACED.test(s); }

/** A folded string with a space wherever an unspaced script meets letters or digits of another ("simカード" → "sim カード"): the same for what is listed and what is typed. */
export function splitScripts(folded) {
  if (!UNSPACED.test(folded)) return folded;
  return folded.split(' ').flatMap((w) => w.split(UNSPACED_RUNS).filter(Boolean)).join(' ');
}

/** The writing system of a word, as the language files name theirs (index.json `languages`): which files could hold it. */
export function scriptOf(s) {
  for (const [name, re] of [['Hang', /\p{Script=Hangul}/u], ['Jpan', /[\p{Script=Hiragana}\p{Script=Katakana}]/u], ['Han', /\p{Script=Han}/u], ['Thai', /\p{Script=Thai}/u], ['Deva', /\p{Script=Devanagari}/u],
    ['Arab', /\p{Script=Arabic}/u], ['Hebr', /\p{Script=Hebrew}/u], ['Cyrl', /\p{Script=Cyrillic}/u], ['Grek', /\p{Script=Greek}/u], ['Latn', /\p{Script=Latin}/u]]) if (re.test(s)) return name;
  return null;
}

/** Words of a folded string. Unspaced scripts are cut further by Knowledge.tokens. */
export function words(s) {
  return normalize(s).split(' ').filter(Boolean);
}

/** English names of the food kinds, as the app shipped them: what a language file's `labels` stand in for. */
const KINDS_EN = { ...KINDS };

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
    this.abbr = new Map();            // abbreviations in names, folded: "hbf" → "hauptbahnhof" (words/*.json `abbreviations`); the first language to list one keeps it
    this.abbrAll = new Map();         // … and every reading of one: "st" → {street, sankt, saint} — two names match when any reading does
    this.abbrSuffix = [];             // [[ending, written out]]: "hauptstr" is "hauptstrasse" (`suffix_abbreviations`)
    // ── languages (words/<lang>.json, index.json `languages`, countries.json) ──
    this.baseUrl = null;              // where the data is, for the language files loaded later
    this.langMeta = new Map();        // lang → { file, name, script, also } for every language there is a file for
    this.files = new Map();           // lang → its words file, once loaded
    this.affixes = new Map();         // lang → { endings: [[typed, dictionary]], prefixes: [..] }
    this.segWords = new Set();        // pieces of unspaced-script words that stand beside other letters ("円ショップ" of "100円ショップ")
    this.countries = {};              // ISO code (or 3166-2) → the languages on its signs
    this.locale = { langs: ['en'], country: null, countryLangs: [] }; // whose phone, and where the map is
    this.enKind = new Map();          // kind id → its English name
    this.loading = new Map();         // lang → the promise of its file
    this.kindHours = new Map();       // kind id → what is usually true of its hours
    this.promSignals = [];            // [{ signal, add, says }]
    this.languages = [];              // languages the general words are in
    this.prom = new WeakMap();        // place → { score, says }
  }

  /**
   * Load the knowledge. `langs` = the languages whose words to read now (the phone's, the map
   * country's, English); the others are read when a word finds nothing (loadLanguages). Without
   * `langs` every language is read at once (tests, tools).
   */
  static async load(baseUrl = './data/', { langs = null } = {}) {
    const index = await (await fetch(baseUrl + 'index.json')).json();
    const get = (f) => fetch(baseUrl + f).then((r) => r.json());
    const [cuisines, vibes, lexicon, ...dishFiles] = await Promise.all([get(index.cuisines), get(index.vibes), get(index.name_lexicon), ...index.dishes.map(get)]);
    // Beyond food: absent from an older index, the app is the food finder it was.
    const optional = (f) => (f ? get(f).catch(() => null) : Promise.resolve(null));
    const meta = index.languages || Object.fromEntries((index.words || []).map((f) => [f.replace(/^.*\/|\.json$/g, ''), { file: f }]));
    const k = new Knowledge();
    k.baseUrl = baseUrl;
    for (const [lang, m] of Object.entries(meta)) k.langMeta.set(lang, m);
    const first = langs ? [...new Set(['en', ...langs.map((l) => k.resolveLang(l)).filter(Boolean)])] : [...k.langMeta.keys()];
    const [kinds, things, inferences, countries, ...words] = await Promise.all([optional(index.kinds), optional(index.things), optional(index.inferences), optional(index.countries), ...first.map((l) => optional(k.langMeta.get(l)?.file))]);
    k.countries = countries?.languages || {};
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
    // Food reads phrases of up to five words, as it always did; words beyond food may be longer (a thing's name in
    // Vietnamese is six syllables: "Chỗ yên tĩnh để làm việc") — up to eight.
    this.maxPhraseWords = Math.min(this.maxPhraseWords, 5);
    this.foodPhraseWords = this.maxPhraseWords;
    if (general) this.buildGeneral(general);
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
      // What differs by country (`where`): one entry may stand for several countries ("DE,AT,CH").
      const where = {};
      for (const [codes, local] of Object.entries(o.where || {})) for (const cc of codes.split(',')) where[cc.trim()] = { ...(where[cc.trim()] || {}), ...local };
      const offer = { ...o, at, where, facility, tagged: o.tagged || [], denied: o.denied || [] };
      this.offers.set(o.id, offer);
      if (!facility) return;
      if (o.kind && this.gkinds.has(o.kind)) this.offerOfKind.set(o.kind, offer);
      for (const host of new Set([...Object.keys(at), ...Object.values(where).flatMap((l) => Object.keys(l).filter((k) => k !== '_why' && known(k)))])) { if (!this.facilitiesAt.has(host)) this.facilitiesAt.set(host, []); this.facilitiesAt.get(host).push(offer); }
    };
    for (const f of inferences?.facilities || []) addOffer(f, true);
    for (const t of things?.things || []) addOffer(t, false);
    for (const h of inferences?.hours || []) if (known(h.kind) && !this.kindHours.has(h.kind)) this.kindHours.set(h.kind, h.note);
    for (const [id, label] of Object.entries(KINDS_EN)) this.enKind.set(id, label);
    for (const k of this.gkinds.values()) this.enKind.set(k.id, k.label);
    for (const o of this.offers.values()) o.labelEn = o.label;
    for (const g of this.groups) g.labelEn = g.label;
    // A kind's and a thing's own English name always finds it, whatever the language files hold.
    for (const k of this.gkinds.values()) this.addWord(k.label, 'kind', k.id, 'en');
    for (const o of this.offers.values()) if (!o.facility) this.addWord(o.label, 'thing', o.id, 'en');
    for (const file of words) this.addLanguage(file);
    this.applyLabels();
  }

  // ── languages ───────────────────────────────────────────────────────────
  /** One word of one language for a kind or a thing. The same folded word may be held by several languages, each with its own meaning. */
  addWord(entry, type, ref, lang, spellings = null) {
    const w = typeof entry === 'string' ? entry : entry.w;
    const weight = typeof entry === 'string' ? 1 : entry.weight ?? 1;
    const where = typeof entry === 'string' ? null : entry.where || null;
    const keys = new Set([splitScripts(normalize(w))]);
    // Another way the language's letters are typed (German ä as ae): both find the word.
    if (spellings) { const alt = w.toLowerCase().replace(spellings.re, (c) => spellings.map[c]); if (alt !== w.toLowerCase()) keys.add(splitScripts(normalize(alt))); }
    for (const key of keys) {
      if (!key) continue;
      if (!this.generalWords.has(key)) this.generalWords.set(key, []);
      const list = this.generalWords.get(key);
      const same = list.find((x) => x.type === type && x.ref === ref && x.lang === lang);
      if (same) { if (weight > same.weight) same.weight = weight; if (!where) same.where = null; else if (same.where) same.where = [...new Set([...same.where, ...where])]; } else list.push({ type, ref, weight, lang, where });
      const parts = key.split(' ');
      if (parts.length > this.maxPhraseWords) this.maxPhraseWords = Math.min(parts.length, 8);
      if (parts.length > 1) for (const part of parts) if (UNSPACED.test(part)) this.segWords.add(part);
    }
  }

  /** Take in one language file (words/<lang>.json): its words, names, sign words, filler, abbreviations and the ways its words bend. */
  addLanguage(file) {
    if (!file?.lang || this.files.has(file.lang)) return;
    const lang = file.lang;
    this.files.set(lang, file);
    this.languages.push(lang);
    this.memo.clear();
    const known = (id) => this.gkinds.has(id) || !!KINDS[id];
    const sp = file.spellings && Object.keys(file.spellings).length ? { map: file.spellings, re: new RegExp(`[${Object.keys(file.spellings).join('')}]`, 'g') } : null;
    for (const w of file.filler || []) { const key = splitScripts(normalize(w)); if (key) { this.filler.add(key); const n = key.split(' ').length; if (n > this.maxPhraseWords) this.maxPhraseWords = Math.min(n, 8); } }
    for (const [short, long] of Object.entries(file.abbreviations || {})) {
      const a = normalize(short), b = normalize(long);
      if (!this.abbr.has(a)) this.abbr.set(a, b);
      if (!this.abbrAll.has(a)) this.abbrAll.set(a, new Set());
      this.abbrAll.get(a).add(b);
    }
    for (const [short, long] of Object.entries(file.suffix_abbreviations || {})) this.abbrSuffix.push([normalize(short), normalize(long)]);
    this.affixes.set(lang, { endings: (file.endings || []).map(([a, b]) => [normalize(a), normalize(b)]).filter(([a]) => a), prefixes: (file.prefixes || []).map((p) => normalize(p)).filter(Boolean) });
    const each = (section, type, ok) => { for (const [id, list] of Object.entries(file[section] || {})) { const ref = id.split('@')[0]; if (ok(ref)) for (const w of Array.isArray(list) ? list : [list]) this.addWord(id.includes('@') && typeof w === 'string' ? { w, where: [id.split('@')[1]] } : w, type, ref, lang, sp); } };
    const isThing = (id) => this.offers.has(id);
    // The name of a kind and the word on its sign are words people type too — a sign word of
    // one country (tobacco@AT: Trafik) wherever it is typed, since nothing else claims it.
    each('kinds', 'kind', known); each('labels', 'kind', known);
    for (const [id, w] of Object.entries(file.signs || {})) if (known(id.split('@')[0])) this.addWord(w, 'kind', id.split('@')[0], lang, sp);
    // (What is found INSIDE other places — a cash machine, a café — is typed as the kind of that name; only its need is a thing word.)
    each('things', 'thing', isThing); each('thing_labels', 'thing', (id) => isThing(id) && !this.offers.get(id).facility);
  }

  /** The language file a phone's language code means ("de-AT" → de, "zh-TW" → zh-Hant, "no" → nb), or null when there is none. */
  resolveLang(code) {
    if (!code) return null;
    const c = String(code).replace('_', '-');
    for (const l of this.langMeta.keys()) if (l.toLowerCase() === c.toLowerCase()) return l;
    const [base, ...rest] = c.split('-');
    const b = base.toLowerCase();
    if (b === 'zh') {
      const trad = rest.some((r) => /^(hant|tw|hk|mo)$/i.test(r));
      const want = trad ? 'zh-Hant' : 'zh-Hans';
      return this.langMeta.has(want) ? want : null;
    }
    if (this.langMeta.has(b)) return b;
    for (const [l, m] of this.langMeta) if ((m.also || []).includes(b)) return l;
    return null;
  }

  /** The languages on the signs where the map is: the narrowest code that is listed (CA-QC before CA). */
  langsOf(country, subdivisions = []) {
    for (const code of [...subdivisions].reverse()) if (this.countries[code]) return this.countries[code];
    return (country && this.countries[country]) || [];
  }

  /**
   * Whose phone this is and where the map is. `langs`: the phone's language list (navigator.languages),
   * `country` / `subdivisions`: ISO codes of where the map is. Names of kinds and things follow
   * the phone's languages (English per name where a language has none).
   */
  setLocale({ langs = this.locale.langs, country = this.locale.country, subdivisions = [] } = {}) {
    const mine = [...new Set(langs.map((l) => this.resolveLang(l) || (String(l).toLowerCase().startsWith('en') ? 'en' : null)).filter(Boolean))];
    this.locale = { langs: mine.length ? mine : ['en'], country: country || null, countryLangs: this.langsOf(country, subdivisions) };
    this.memo.clear();
    this.applyLabels();
    return this.locale;
  }

  /** Is this one of the languages a reading is taken from first: the phone's, the map country's? */
  isRelevant(lang) { return this.locale.langs.includes(lang) || this.locale.countryLangs.includes(lang); }

  /** The languages worth having on the device now: the phone's, the map country's, English. */
  wantedLanguages() { return [...new Set([...this.locale.langs, ...this.locale.countryLangs, 'en'])].filter((l) => this.langMeta.has(l)); }

  /** Languages with a file that is not read yet — all of them, or those written in `script`. */
  unloaded(script = null) {
    const fits = (m) => !script || m.script === script || (script === 'Han' && /^(Jpan|Hans|Hant)$/.test(m.script)) || (script === 'Jpan' && m.script === 'Jpan');
    return [...this.langMeta].filter(([l, m]) => !this.files.has(l) && fits(m)).map(([l]) => l);
  }

  /** Read more language files. → true when a new one came in (what was typed may now mean something). */
  async loadLanguages(langs) {
    const todo = [...new Set(langs)].filter((l) => this.langMeta.has(l) && !this.files.has(l));
    if (!todo.length || !this.baseUrl) return false;
    const got = await Promise.all(todo.map((l) => {
      if (!this.loading.has(l)) this.loading.set(l, fetch(this.baseUrl + this.langMeta.get(l).file).then((r) => (r.ok ? r.json() : null)).catch(() => null));
      return this.loading.get(l);
    }));
    let added = false;
    for (const f of got) if (f && !this.files.has(f.lang)) { this.addLanguage(f); added = true; }
    if (added) this.applyLabels();
    return added;
  }

  /** A name in the phone's languages, first that has one (English is the base: reaching it means "as shipped"). */
  pick(section, id) {
    for (const l of this.locale.langs) { if (l === 'en') return null; const v = this.files.get(l)?.[section]?.[id]; if (v) return v; }
    return null;
  }

  /** Names of kinds, things and groups in the phone's language — English per name where it has none. */
  applyLabels() {
    for (const [id, en] of this.enKind) KINDS[id] = this.pick('labels', id) || en;
    for (const o of this.offers.values()) o.label = this.pick('thing_labels', o.id) || o.labelEn;
    for (const g of this.groups) g.label = this.pick('groups', g.id) || g.labelEn;
    this.uiLang = this.locale.langs.find((l) => l === 'en' || this.files.get(l)?.ui) || 'en';
  }

  /** One of the result's few sentences in the phone's language (words/<lang>.json `ui`), English where it has none. */
  t(id, vars = {}) {
    let text = null;
    for (const l of this.locale.langs) { text = this.files.get(l)?.ui?.[id]; if (text || l === 'en') break; }
    text = text || this.files.get('en')?.ui?.[id] || id.replace(/_/g, ' ');
    return text.replace(/\{(\w+)\}/g, (m, k) => vars[k] ?? m);
  }

  /** What a language is called, for the reader of this phone ("German" / "Deutsch"). */
  languageName(lang) {
    if (lang === 'builtin') return this.languageName('en');
    try { const n = new Intl.DisplayNames([this.locale.langs[0] || 'en'], { type: 'language' }).of(lang); if (n && n !== lang) return n; } catch { /* an old WebView: the language's own name */ }
    return this.langMeta.get(lang)?.name || lang;
  }

  /**
   * The word on the SIGN for a kind of place where the map is — the traveller's help: a pharmacy
   * says "Apotheke" in Leipzig and "薬局" in Tokyo. For the country's languages (at most two), from
   * each one's `signs` (id@CC for one country) or its name for the kind; left out when it is what
   * the reader is already shown. → [{ lang, text }]
   */
  signsFor(kind, country = this.locale.country) {
    const out = [];
    if (!kind || !country) return out;
    return this.cached('sign', `${kind}|${country}`, () => {
      const shown = normalize(KINDS[kind] || '');
      for (const l of this.locale.countryLangs.slice(0, 2)) {
        const f = this.files.get(l);
        if (!f) continue;
        const own = this.locale.langs.includes(l);
        const text = f.signs?.[`${kind}@${country}`] || f.signs?.[kind] || (own ? null : f.labels?.[kind] || (l === 'en' ? this.enKind.get(kind) : null));
        if (text && normalize(text) !== shown && !out.some((x) => normalize(x.text) === normalize(text))) out.push({ lang: l, text });
      }
      return out;
    });
  }

  /**
   * What a typed word means, when languages disagree. Detected by matching, never asked:
   * the phone's languages first, then the languages of where the map is, then English; a word
   * none of those hold is read in every language that has it. `force` = the language a person
   * picked instead. → { entries, lang (null = every language's reading), others: [{ lang, entries }] }
   * — `others`: what it would mean in another of those languages (one tap away), or null.
   */
  reading(key, force = null) {
    const all = this.generalWords.get(key);
    if (!all) return null;
    const c = this.locale.country;
    const byLang = new Map();
    for (const e of all) { if (e.where && c && !e.where.includes(c)) continue; if (!byLang.has(e.lang)) byLang.set(e.lang, []); byLang.get(e.lang).push(e); }
    if (!byLang.size) return null;
    if (byLang.size === 1) { const [lang, entries] = [...byLang][0]; return { entries, lang, others: [] }; }
    const relevant = [...new Set([...this.locale.langs, ...this.locale.countryLangs, 'en'])];
    const taken = force && byLang.has(force) ? force : relevant.find((l) => byLang.has(l)) || null;
    let entries;
    if (taken) entries = byLang.get(taken);
    else {
      const merged = new Map();
      for (const es of byLang.values()) for (const e of es) { const k = `${e.type}:${e.ref}`; if (!merged.has(k) || merged.get(k).weight < e.weight) merged.set(k, e); }
      entries = [...merged.values()];
    }
    const have = new Set(entries.map((e) => `${e.type}:${e.ref}`));
    const others = [];
    if (taken) for (const l of new Set([...relevant, ...(force ? [...byLang.keys()] : [])])) {
      if (l === taken || !byLang.has(l)) continue;
      const extra = byLang.get(l).filter((e) => !have.has(`${e.type}:${e.ref}`));
      if (extra.length && (relevant.includes(l) || force)) others.push({ lang: l, entries: extra });
    }
    return { entries, lang: taken, others };
  }

  /**
   * A typed word that is not known as written, read through the way its language bends words:
   * a plural or case ending (words/<lang>.json `endings`), something written onto its front
   * (`prefixes`: ال, ה, l'). → { key, lang } of the listed word, or null. The phone's languages first.
   */
  stem(word) {
    if (!word || word.includes(' ')) return null;
    const order = [...new Set([...this.locale.langs, ...this.locale.countryLangs, ...this.languages])];
    const minLen = /^[a-z0-9]+$/.test(word) ? 3 : 2;
    for (const lang of order) {
      const af = this.affixes.get(lang);
      if (!af) continue;
      const tries = [];
      for (const p of af.prefixes) if (word.startsWith(p) && word.length - p.length >= minLen) tries.push(word.slice(p.length));
      for (const base of [word, ...tries.slice()]) for (const [typed, dict] of af.endings) if (base.endsWith(typed) && base.length - typed.length >= minLen) tries.push(base.slice(0, base.length - typed.length) + dict);
      for (const key of tries) if (this.generalWords.get(key)?.some((e) => e.lang === lang)) return { key, lang };
    }
    return null;
  }

  /**
   * The words of a query, in any script. Spaced scripts: the folded words. Unspaced scripts
   * (Chinese, Japanese, Thai …): each run is cut into the longest words the knowledge holds —
   * "近くの薬局" → 近く · の · 薬局 — and what is left between them stays together as a name.
   * `known(word)`: does the search know this word (besides what this object holds)?
   */
  tokens(text, known = () => false) {
    const out = [];
    const knows = (w) => this.generalWords.has(w) || this.filler.has(w) || this.segWords.has(w) || this.nameToDish.has(w) || this.aliasToCuisine.has(w) || this.aliasToVibe.has(w) || this.wordTokens.has(w) || known(w);
    for (const w of splitScripts(normalize(text)).split(' ')) {
      if (!w) continue;
      if (!UNSPACED.test(w) || knows(w)) { out.push(w); continue; }
      let rest = '';
      for (let i = 0; i < w.length;) {
        let hit = null;
        for (let n = Math.min(14, w.length - i); n >= 1 && !hit; n--) {
          const sub = w.slice(i, i + n);
          // One character is a word only at the end of the run (駅 of 東京駅) or as a particle of a question (の, は).
          if (knows(sub) && (n > 1 || i + 1 === w.length || this.filler.has(sub))) hit = sub;
        }
        if (hit) { if (rest) { out.push(rest); rest = ''; } out.push(hit); i += hit.length; } else { rest += w[i]; i++; }
      }
      if (rest) out.push(rest);
    }
    return out;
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
    if (local && kind !== '_why' && kind in local) return local[kind] && STRENGTHS[local[kind]] ? local[kind] : null;
    return offer.at[kind] || null;
  }

  /** Why it is different in this country, in words ("in France stamps are sold at the tabac"), or the thing's general caveat. */
  whyAt(offer, country) { return (country && offer.where?.[country]?._why) || offer.note || ''; }

  /** Every kind that may offer it where the map is: the general list and the country's own. */
  hostsAt(offer, country) {
    const kinds = new Set(Object.keys(offer.at));
    for (const k of Object.keys((country && offer.where?.[country]) || {})) if (k !== '_why') kinds.add(k);
    return [...kinds].filter((k) => this.strengthAt(offer, k, country));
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
        for (const k of this.hostsAt(o, country)) if (this.gkinds.has(k)) out.add(k);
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
