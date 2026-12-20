// Query → chips → scored places with evidence. Every result carries the list
// of reasons it matched and where each reason came from (OSM / Ours / Google);
// the UI shows those, never a bare score.

import { normalize, words, tagMatch, STRENGTHS } from './knowledge.js';
import { evaluate, opensAfter, opensBefore, hoursStaleness, openThrough } from './hours.js';
import { KINDS, distanceM } from './places.js';

export const SOURCES = { OSM: 'OSM', OURS: 'Ours', GOOGLE: 'Google' };

/** The strongest cuisine weight in an implies/cuisines map (keys optionally filtered by prefix). */
function mainWeight(map, prefix = '') {
  let m = 0;
  for (const [k, w] of Object.entries(map)) if (k.startsWith(prefix) && w > m) m = w;
  return m;
}

/** Chip origins that are what the person asked for (the rest are suggestions: dish → cuisine, graph). */
const DIRECT_ORIGINS = new Set(['typed', 'text', 'lexicon']);
/** How strong one piece of evidence for a typed chip must be to make a place an answer
 *  (a sushi bag's faint Korean link must not make a sushi bar an answer to "korean"). */
const DIRECT_MIN = 0.3;
// A source STATES what was searched (the list's order puts these first): its own tag for it, not a narrower one (cake for bakery) nor a neighbour.
const STATED_MIN = 0.5;

/** Credit for a place tagged with a broader cuisine, by how many steps up it sits (1, 2, 3+). */
const BROADER = [0, 0.4, 0.3, 0.2];

/**
 * Where a result sits. Misses are worse than odd inclusions (Jim, 2026-10-30), so
 * nothing is dropped for being uncertain — it is placed:
 *   ANSWER   says it is what was asked (tag, Google type, a word or script in its name);
 *   POSSIBLE only says something broader that takes it in ("asian" for Korean, "thai"
 *            for Isan), or is a place of a dish's own cuisine (a Korean place for bibimbap);
 *   POSSIBLE_OTHER the same, but something else about it points elsewhere in that family
 *            (asian;sushi, a Vietnamese name) — still listed, after the clean ones;
 *   RELATED  found only through suggestions (Japanese for "korean").
 */
export const TIER = { ANSWER: 0, POSSIBLE: 1, POSSIBLE_OTHER: 2, RELATED: 3 };

/** Name evidence this strong reads as the place saying so ("napoli" → pizza 0.6); weaker as possible. */
const NAME_SAYS = 0.45;
/** Below this a word's link to a cuisine is a faint association: related, not possible. */
const NAME_HINTS = 0.3;

const KIND_ALIASES = {
  restaurant: ['restaurant', 'restaurants', 'ristorante', 'restaurante', 'lokal', 'gaststätte', 'レストラン', '餐厅', '식당', 'nhà hàng', 'ร้านอาหาร'],
  cafe: ['cafe', 'café', 'cafés', 'cafes', 'coffee shop', 'kaffee', 'cafetería', 'caffè', 'カフェ', '咖啡馆', '카페'],
  fast_food: ['fast food', 'fastfood', 'takeaway', 'take away', 'imbiss', 'schnellimbiss', 'comida rápida'],
  bar: ['bar', 'bars', 'cocktail bar', 'bar de copas'],
  pub: ['pub', 'pubs', 'kneipe', 'taverne'],
  biergarten: ['biergarten', 'beer garden', 'beergarden'],
  food_court: ['food court', 'food hall', 'markthalle', 'hawker centre', 'hawker center'],
  ice_cream: ['ice cream', 'eis', 'eisdiele', 'gelato', 'helado', 'gelateria', 'glace'],
  bakery: ['bakery', 'bakeries', 'bäckerei', 'boulangerie', 'panadería', 'panificio', 'padaria', 'piekarnia'],
  pastry: ['pastry', 'patisserie', 'pâtisserie', 'konditorei', 'pastelería', 'pasticceria'],
  deli: ['deli', 'delicatessen', 'feinkost'],
  confectionery: ['confectionery', 'sweets', 'candy', 'süßwaren'],
  chocolate: ['chocolate', 'chocolatier', 'schokolade'],
  nightclub: ['club', 'nightclub', 'night club', 'disco', 'discoteca'],
  marketplace: ['market', 'markt', 'marché', 'mercado', 'wochenmarkt', 'street market'],
  convenience: ['späti', 'spaeti', 'spätkauf', 'convenience', 'convenience store', 'corner shop', 'konbini', 'コンビニ', '便利店', '편의점', 'minimarket', 'mini market', 'sari-sari', 'dépanneur', 'bodega'],
  kiosk: ['kiosk', 'kiosko', 'büdchen', 'trinkhalle', 'tabac'],
  supermarket: ['supermarket', 'supermarkt', 'supermercado', 'supermarché', 'grocery', 'grocery store', 'lebensmittel'],
  greengrocer: ['greengrocer', 'gemüseladen', 'obst und gemüse', 'frutería', 'verdulería', 'fruit shop'],
  butcher: ['butcher', 'metzger', 'metzgerei', 'fleischerei', 'boucherie', 'carnicería', 'macelleria'],
  cheese: ['cheese shop', 'käserei', 'fromagerie', 'quesería'],
  seafood: ['fishmonger', 'fish shop', 'fischhändler', 'poissonnerie', 'pescadería', 'seafood shop'],
  wine: ['wine shop', 'weinhandlung', 'vinothek', 'enoteca', 'bodega de vinos', 'cave à vin'],
  alcohol: ['liquor store', 'off licence', 'off-licence', 'bottle shop', 'spirituosen', 'drinks shop'],
  beverages: ['getränkemarkt', 'getränke', 'beverage store', 'drinks market'],
  coffee: ['coffee roaster', 'rösterei', 'kaffeerösterei', 'torrefazione', 'coffee beans'],
  tea: ['tea shop', 'teeladen', 'tea house', 'teehaus', 'salon de thé'],
  health_food: ['health food', 'bioladen', 'reformhaus', 'organic shop', 'naturkost'],
  frozen_food: ['frozen food', 'tiefkühl'],
  food: ['food shop', 'food store', 'épicerie', 'alimentari', 'tienda de alimentación'],
  farm: ['farm shop', 'hofladen', 'ferme'],
  spices: ['spice shop', 'gewürze', 'épices', 'spices'],
  dairy: ['dairy', 'milchladen', 'latteria'],
  nuts: ['nuts', 'dried fruit', 'nüsse', 'trockenfrüchte'],
};

const DESCRIPTIVE_ATTRS = new Set(['noodle', 'soup', 'dumpling', 'grilled', 'spicy', 'seafood', 'sweet', 'dessert', 'breakfast', 'street', 'rice', 'bread', 'pancake', 'sandwich', 'fried', 'raw', 'vegetarian_friendly', 'cold', 'drink', 'coffee', 'tea', 'curry', 'stew', 'pastry', 'cheap', 'late', 'skewer', 'sharing', 'roast', 'pie']);

const ATTR_LABELS = {
  noodle: 'noodles', soup: 'soup', dumpling: 'dumplings', grilled: 'grilled', spicy: 'spicy', seafood: 'seafood', sweet: 'sweet', dessert: 'dessert',
  breakfast: 'breakfast', street: 'street food', rice: 'rice dishes', bread: 'bread', pancake: 'pancakes', sandwich: 'sandwiches', fried: 'fried', raw: 'raw',
  vegetarian_friendly: 'vegetarian-friendly', cold: 'cold dishes', drink: 'drinks', coffee: 'coffee', tea: 'tea', curry: 'curry', stew: 'stews', pastry: 'pastry',
  cheap: 'cheap', late: 'late night', skewer: 'skewers', sharing: 'sharing plates', roast: 'roast', pie: 'pies',
};

export function chipKey(type, ref) { return `${type}:${ref}`; }

/** The same word, give or take a plural: "burger" and "Burgers". */
function sameWord(a, b) { const s = (x) => x.replace(/s$/, ''); return a === b || s(a) === s(b); }

/** word → Map(dish id → the dish name it is a word of), over every multi-word latin dish name. Built once. */
const dishWords = new WeakMap();
function dishWordIndex(knowledge) {
  let idx = dishWords.get(knowledge);
  if (!idx) {
    idx = new Map();
    for (const [name, ids] of knowledge.nameToDish) {
      if (!name.includes(' ') || !/^[a-z0-9 ]+$/.test(name)) continue;
      for (const w of name.split(' ')) {
        if (w.length < 4) continue;
        if (!idx.has(w)) idx.set(w, new Map());
        for (const id of ids) if (!idx.get(w).has(id)) idx.get(w).set(id, knowledge.dish(id).names.find((x) => normalize(x.text) === name)?.text || name);
      }
    }
    dishWords.set(knowledge, idx);
  }
  return idx;
}

/**
 * A word (or phrase) standing in a name from the start of a word: "vegan" in "Vegane
 * Fleischerei", "burger" in "Burgermeister", "momo" in "Momos" — but a short word is not the
 * start of a long unrelated one: "momo" is not in "Momofuku", "pho" not in "Phoenix".
 */
const ENDINGS = new Set(['s', 'es', 'e', 'n', 'en', 'er', 'i', 'a', 'o', 'ria', 'rie']);
function inName(hay, x) {
  for (let i = hay.indexOf(x); i >= 0; i = hay.indexOf(x, i + 1)) {
    if (i > 0 && hay[i - 1] !== ' ') continue;
    let end = hay.indexOf(' ', i + x.length);
    if (end < 0) end = hay.length;
    const rest = hay.slice(i + x.length, end);
    // The word itself, the word with an ending ("momos", "vegane"), or a long word leading a compound ("Burgermeister").
    if (!rest || ENDINGS.has(rest) || x.length >= 6) return true;
  }
  return false;
}

/**
 * Does a name hold what was typed as a NAME is typed (Jim, 2026-11-20: "typing a restaurant's
 * name must find it")? Every word at a word start, in order, as inName reads one — and, as
 * a person types, the last word may still be unfinished ("cafe madr", "vapia"); with the spaces
 * dropped as well ("mc donalds" for McDonald's, "dean david" for dean&david).
 * `hay` and `q` are folded (normalize). Used for whole names only, never for one known word.
 */
export function nameTyped(hay, q, { partial = true } = {}) {
  if (!hay || !q || q.length < 3) return false;
  if (inName(hay, q)) return true;
  const ws = q.split(' ');
  const last = ws[ws.length - 1];
  if (partial && last.length >= 4) {
    for (let i = hay.indexOf(q); i >= 0; i = hay.indexOf(q, i + 1)) if (i === 0 || hay[i - 1] === ' ') return true;
  }
  const tight = q.replace(/ /g, '');
  if (tight.length < 5) return false;
  for (let i = 0; i < hay.length; i++) {
    if (i > 0 && hay[i - 1] !== ' ') continue;
    const rest = hay.slice(i).replace(/ /g, '');
    if (rest.startsWith(tight)) {
      if (partial || rest.length === tight.length) return true;
      // A whole word must end where the typed one does (the next letter starts a word of the name).
      let n = 0, j = i;
      for (; j < hay.length && n < tight.length; j++) if (hay[j] !== ' ') n++;
      if (j === hay.length || hay[j] === ' ') return true;
    }
  }
  return false;
}

/** How many letters may be wrong in a word of this length and still be that word misspelt. */
export function spellSlack(n) { return n < 4 ? 0 : n < 8 ? 1 : 2; }
/**
 * How many letters apart two words are (one left out, added, changed, or two swapped), or Infinity past
 * `max`. Short words must at least begin alike: "noma" is not "roma".
 */
export function lettersApart(a, b, max = 2) {
  if (a === b) return 0;
  if (!max || Math.abs(a.length - b.length) > max || (a[0] !== b[0] && Math.min(a.length, b.length) < 6)) return Infinity;
  let before = null, prev = Array.from({ length: b.length + 1 }, (_, j) => j);
  for (let i = 1; i <= a.length; i++) {
    const cur = [i];
    let low = i;
    for (let j = 1; j <= b.length; j++) {
      let d = Math.min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (a[i - 1] === b[j - 1] ? 0 : 1));
      if (i > 1 && j > 1 && a[i - 1] === b[j - 2] && a[i - 2] === b[j - 1]) d = Math.min(d, before[j - 2] + 1);
      cur.push(d);
      if (d < low) low = d;
    }
    if (low > max) return Infinity;
    before = prev; prev = cur;
  }
  return prev[b.length] <= max ? prev[b.length] : Infinity;
}

/**
 * HOW WELL A PLACE'S NAME FITS what was typed as a name (Jim, 2026-12-20: "searching for specific place
 * slightly outside map area or if a good fit should find it"). null, or { level, typo, words }:
 *   4  the whole name ("trattoria belmonte")
 *   3  a name that holds it, or begins like it (nameTyped)
 *   2  the same words another way round, or with words about the place beside them: its kind, its street,
 *      its town ("belmonte restaurant", "blue heron mill lane") — `extra`
 *   1  misspelt by a letter or two ("tratoria belmonte")
 * Only a word the knowledge layer does not know (`known` says which it does) may be misspelt, and a fit of
 * level 1 or 2 needs at least one such word: "pizza restaurant" stays a search for pizza.
 */
export function nameFit(hays, q, { known = () => true, extra = null } = {}) {
  if (!q || q.length < 3) return null;
  let best = null;
  const take = (level, typo = 0, words = q) => { if (!best || level > best.level || (level === best.level && typo < best.typo)) best = { level, typo, words }; };
  const tight = q.replace(/ /g, '');
  for (const h of hays) {
    if (!h) continue;
    if (h === q || (tight.length >= 5 && h.replace(/ /g, '') === tight)) return { level: 4, typo: 0, words: q };
    if (nameTyped(h, q)) take(3);
  }
  if (best) return best;
  const ws = q.split(' ').filter(Boolean);
  if (!ws.some((w) => !known(w))) return null;
  for (const h of hays) {
    if (!h) continue;
    const hs = h.split(' '), used = new Set(), said = [];
    let typo = 0, own = false, all = true;
    ws.forEach((w, i) => {
      if (!all) return;
      const last = i === ws.length - 1;
      let at = hs.findIndex((x, j) => !used.has(j) && x === w);
      if (at < 0 && w.length >= 4) at = hs.findIndex((x, j) => !used.has(j) && x.startsWith(w));
      if (at < 0 && extra?.has(w)) return;
      if (at < 0 && !known(w)) {
        let low = Infinity;
        hs.forEach((x, j) => {
          if (used.has(j)) return;
          let d = lettersApart(w, x, spellSlack(w.length));
          // The last word may still be being typed: its letters so far against the start of the name's word.
          if (d === Infinity && last && w.length >= 5 && x.length > w.length) d = Math.min(...[-1, 0, 1].map((o) => lettersApart(w, x.slice(0, w.length + o), spellSlack(w.length))));
          if (d < low) { low = d; at = j; }
        });
        // Four letters, one of them wrong, say too little when the rest of the name was not typed.
        if (low && low !== Infinity && w.length < 5 && hs.length > ws.length) at = -1;
        if (at >= 0 && low !== Infinity) typo += low;
      }
      if (at < 0) { all = false; return; }
      used.add(at); said.push(w);
      if (!known(w)) own = true;
    });
    if (all && own && typo <= 2) take(typo ? 1 : 2, typo, said.join(' '));
    // Run together or cut elsewhere, and misspelt besides ("blu heron", "coperfield").
    else if (tight.length >= 6) { const d = lettersApart(tight, h.replace(/ /g, ''), spellSlack(tight.length)); if (d !== Infinity) take(1, d); }
  }
  return best;
}

/** The place's names, folded: its own, its names in other languages, Google's. */
export function foldedNames(place) {
  return [place.name, ...Object.values(place.names || {}), place.google?.displayName?.text].filter(Boolean).map(normalize);
}

function addChip(map, chip) {
  const key = chipKey(chip.type, chip.ref);
  const prev = map.get(key);
  // What was typed stays typed, whichever way it was reached first ("pizza" the dish
  // suggests Pizza the cuisine before "pizza" is read as the cuisine itself).
  const typed = chip.origin === 'typed' || prev?.origin === 'typed';
  if (!prev || chip.weight > prev.weight) map.set(key, { ...chip, key, origin: typed ? 'typed' : chip.origin });
  else if (typed) prev.origin = 'typed';
}

/**
 * Turn free text into weighted chips. Returns { chips, unknown, raw }.
 * Chips: { key, type: cuisine|vibe|dish|attr|kind|text, ref, label, weight 0..1, origin: typed|dish|graph|lexicon|text }
 */
export function parseQuery(text, knowledge, opts = {}) {
  const raw = (text || '').trim();
  const chips = new Map();
  const unknown = [];
  // Words that mean different things in two languages: the reading taken and the other, one tap away.
  const readings = [];
  if (!raw) return { chips: [], unknown, raw, readings };
  const kindIndex = foodKindIndex();
  // Any script: spaced words as they stand; Chinese, Japanese, Thai cut into the words the knowledge holds.
  const ws = knowledge.tokens ? knowledge.tokens(raw, (w) => kindIndex.has(w)) : words(raw);
  const used = new Array(ws.length).fill(false);
  const maxN = Math.max(1, Math.min(knowledge.maxPhraseWords, ws.length));
  const labelOf = (e) => (e.type === 'kind' ? KINDS[e.ref] : knowledge.offers.get(e.ref)?.label) || e.ref;
  const noteReading = (phrase, lang, others) => { if (!readings.some((r) => r.phrase === phrase)) readings.push({ phrase, lang, others }); };

  for (let n = maxN; n >= 1; n--) {
    for (let i = 0; i + n <= ws.length; i++) {
      if (used.slice(i, i + n).some(Boolean)) continue;
      const phrase = ws.slice(i, i + n).join(' ');
      let hit = false;
      const food = n <= (knowledge.foodPhraseWords ?? knowledge.maxPhraseWords); // food's own phrases are five words at most, as ever
      const vibes = food && knowledge.aliasToVibe.get(phrase);
      if (vibes) { hit = true; for (const v of vibes) addChip(chips, { type: 'vibe', ref: v, label: knowledge.vibe(v).label, weight: 1, origin: 'typed' }); }
      const dishes = food && knowledge.nameToDish.get(phrase);
      if (dishes) {
        hit = true;
        for (const id of dishes) {
          const d = knowledge.dish(id);
          const label = d.names.find((x) => normalize(x.text) === phrase)?.text || d.names[0].text;
          addChip(chips, { type: 'dish', ref: id, label, phrase, weight: 1, origin: 'typed' });
          for (const [c, w] of Object.entries(d.cuisines)) if (knowledge.cuisine(c)) addChip(chips, { type: 'cuisine', ref: c, label: knowledge.cuisine(c).label, weight: w, origin: 'dish' });
          for (const a of d.attrs) if (DESCRIPTIVE_ATTRS.has(a)) addChip(chips, { type: 'attr', ref: a, label: ATTR_LABELS[a] || a.replace(/_/g, ' '), weight: 0.35, origin: 'dish' });
        }
      }
      const cuisines = food && knowledge.aliasToCuisine.get(phrase);
      if (cuisines) {
        hit = true;
        for (const c of cuisines) {
          const label = knowledge.cuisine(c).label;
          // Another word for a cuisine means the cuisine, and its places answer: döner is Kebab,
          // jerk is Jamaican, sashimi is Sushi, ceviche is Peruvian. The exception is an umbrella
          // style (cuisines.json `umbrella`), which gathers unrelated dishes: "banh mi" under
          // Sandwiches, "momo" under Dumplings, "bagel" under Deli ask for the dish — the
          // style's places could have it, they do not answer it.
          const own = !dishes || !knowledge.cuisine(c).umbrella || c === phrase.replace(/ /g, '_') || sameWord(normalize(label), phrase);
          addChip(chips, own ? { type: 'cuisine', ref: c, label, weight: 1, origin: 'typed' } : { type: 'cuisine', ref: c, label, weight: 0.8, origin: 'dish' });
        }
      }
      // The search's own words for food kinds carry no language ("bar", "market"). A reading from
      // the PHONE's language outranks them (an Italian's "bar" is a café); a reading from the map
      // country's language is offered beside them; either can be picked by hand (opts.readings).
      let kind = food ? kindIndex.get(phrase) : undefined;
      const force = opts.readings?.[phrase] || null;
      const rd = knowledge.reading?.(phrase, force === 'builtin' ? null : force) || null;
      const foodHit = hit; // a vibe, a dish or a cuisine: the word is food's, whole
      const foodRefs = rd ? rd.entries.filter((e) => e.type === 'kind' && KINDS[e.ref] && !knowledge.gkinds.has(e.ref)) : [];
      // Is the reading from the phone's own language (or picked by hand)? Then its food kinds count beside or instead of the built-in word.
      const mine = !!rd?.lang && (force === rd.lang || (force !== 'builtin' && knowledge.locale.langs.includes(rd.lang)));
      if (kind && rd?.lang) {
        const extra = foodRefs.filter((e) => e.ref !== kind);
        if (extra.length) {
          if (mine) { if (extra.length === foodRefs.length) { noteReading(phrase, rd.lang, [{ lang: 'builtin', labels: [KINDS[kind]] }]); kind = null; } }
          else if (knowledge.isRelevant(rd.lang) || force === 'builtin') noteReading(phrase, 'builtin', [{ lang: rd.lang, labels: extra.map(labelOf) }]);
        }
      }
      const aliasHit = !!kind;
      if (kind) { hit = true; addChip(chips, { type: 'kind', ref: kind, label: KINDS[kind], weight: 1, origin: 'typed' }); }
      const lex = food && knowledge.wordTokens.get(phrase);
      if (lex && !hit) {
        hit = true;
        for (const e of lex) for (const [k, w] of Object.entries(e.implies)) {
          const [t, ref] = k.split(':');
          if (t === 'cuisine' && knowledge.cuisine(ref)) addChip(chips, { type: 'cuisine', ref, label: knowledge.cuisine(ref).label, weight: w, origin: 'lexicon' });
          if (t === 'vibe' && knowledge.vibe(ref)) addChip(chips, { type: 'vibe', ref, label: knowledge.vibe(ref).label, weight: w, origin: 'lexicon' });
          if (t === 'kind' && knowledge.gkinds?.has(ref)) addGeneralKind(chips, knowledge, ref, w); // a taught word for a kind beyond food
          else if (t === 'kind' && KINDS[ref]) addChip(chips, { type: 'kind', ref, label: KINDS[ref], weight: w, origin: 'lexicon' });
          if (t === 'thing') addThing(chips, knowledge, ref, w);
        }
      }
      // Beyond food (words/*.json): a kind of place ("Apotheke", "cash machine") or a thing
      // ("batteries", "somewhere to sit"). A word the food knowledge already understands
      // ("wifi" the vibe, "playground" for eating out with children) keeps that meaning in
      // full: the general one is added beside it, `mixed` — it speaks for places that are not
      // food and leaves every food place exactly as the food meaning judged it.
      // Which language's meaning it takes when languages differ: knowledge.reading (the phone's, then
      // the map country's, then English) — and the other meaning is kept to be offered.
      if (rd) {
        const mixed = hit;
        hit = true;
        for (const g of rd.entries) {
          // A language's word for a FOOD kind ("Bageri", an Italian's "bar" for a café) is a food search like any other.
          // In the phone's own language it always counts; a word merely recognised from another language steps back
          // when food already reads it (as a cuisine, a dish, a vibe — パン屋 is the Bakery cuisine) or the built-in word claimed it.
          if (foodRefs.includes(g)) { if (mine || (!foodHit && !aliasHit)) addChip(chips, { type: 'kind', ref: g.ref, label: KINDS[g.ref], weight: g.weight, origin: 'typed' }); continue; }
          if (g.type === 'kind') addGeneralKind(chips, knowledge, g.ref, g.weight, mixed); else addThing(chips, knowledge, g.ref, g.weight, mixed);
        }
        if (rd.others.length) noteReading(phrase, rd.lang, rd.others.map((o) => ({ lang: o.lang, labels: [...new Set(o.entries.map(labelOf))] })));
      }
      // A question's words that only mean something together ("ở đâu", "near me").
      if (!hit && n > 1 && knowledge.filler?.has(phrase)) hit = true;
      if (hit) for (let j = i; j < i + n; j++) used[j] = true;
    }
  }
  // One word of a dish's name ("kothu" of kothu parotta, "peameal" of peameal bacon): the
  // dish, when the word points at one or two and nothing else claimed it.
  for (let i = 0; i < ws.length; i++) {
    if (used[i] || ws[i].length < 4) continue;
    const ids = dishWordIndex(knowledge).get(ws[i]);
    if (!ids || ids.size > 2) continue;
    used[i] = true;
    for (const [id, full] of ids) {
      const d = knowledge.dish(id);
      addChip(chips, { type: 'dish', ref: id, label: full, phrase: ws[i], weight: 1, origin: 'typed' });
      for (const [c, w] of Object.entries(d.cuisines)) if (knowledge.cuisine(c)) addChip(chips, { type: 'cuisine', ref: c, label: knowledge.cuisine(c).label, weight: w, origin: 'dish' });
    }
  }
  // A word that is not known as written, bent the way its language bends words (a plural, a
  // case ending, an article written onto it — words/<lang>.json `endings`, `prefixes`): read as
  // the listed word, a little weaker, and still looked for as a name.
  const bent = new Set();
  for (let i = 0; i < ws.length; i++) {
    if (used[i] || knowledge.filler?.has(ws[i])) continue;
    const st = knowledge.stem?.(ws[i]);
    const rd = st && knowledge.reading(st.key, st.lang);
    if (!rd) continue;
    bent.add(i);
    for (const g of rd.entries) { if (g.type === 'kind') addGeneralKind(chips, knowledge, g.ref, round(g.weight * 0.9)); else addThing(chips, knowledge, g.ref, round(g.weight * 0.9)); }
  }
  // CJK / Thai / other unspaced scripts: try substrings of the whole query against dish names and aliases.
  if (ws.length && !used.every(Boolean)) {
    const lower = raw.toLowerCase();
    for (const [key, ids] of knowledge.nameToDish) {
      if (key.length < 2 || /^[a-z0-9 ]+$/.test(key) || !lower.includes(key)) continue;
      for (const id of ids) {
        const d = knowledge.dish(id);
        addChip(chips, { type: 'dish', ref: id, label: key, weight: 1, origin: 'typed' });
        for (const [c, w] of Object.entries(d.cuisines)) if (knowledge.cuisine(c)) addChip(chips, { type: 'cuisine', ref: c, label: knowledge.cuisine(c).label, weight: w, origin: 'dish' });
      }
      used.fill(true);
    }
  }
  // Words of a question ("where can I buy …") are not names to look for.
  for (let i = 0; i < ws.length; i++) if (!used[i] && !knowledge.filler?.has(ws[i])) unknown.push(ws[i]);
  // Only words of a question, in some language ("Var", "Die") — and nothing they mean: then they are a name after all.
  if (!unknown.length && !chips.size) for (let i = 0; i < ws.length; i++) if (!used[i]) unknown.push(ws[i]);
  // Food first: "bubble tea shop" asks for bubble tea, not for every shop. A catch-all kind
  // (kinds.json: its rule is key=*) steps back when the same words named food.
  if ([...chips.values()].some((c) => c.origin === 'typed' && !c.general && c.type !== 'text')) {
    for (const [key, c] of chips) if (c.general && c.type === 'kind' && knowledge.gkinds.get(c.ref)?.tags.every((t) => t.endsWith('=*'))) chips.delete(key);
  }

  // Graph fan-out: neighbours and parents of every cuisine chip so far (one hop).
  const seed = [...chips.values()].filter((c) => c.type === 'cuisine' && c.weight >= 0.5);
  for (const c of seed) {
    const cu = knowledge.cuisine(c.ref);
    // Only sideways: its own regions are already matched through the tree (searching
    // Vietnamese finds Huế places) and its parents come in below at a fixed weight, so
    // Thai stays a neighbour of Vietnamese however many regions Vietnamese has.
    const inTree = new Set([...knowledge.descendants(c.ref), ...knowledge.ancestors(c.ref)]);
    const nbrs = Object.entries(cu.neighbours).filter(([n]) => !inTree.has(n)).sort((a, b) => b[1] - a[1]).slice(0, 5);
    for (const [n, w] of nbrs) if (knowledge.cuisine(n)) addChip(chips, { type: 'cuisine', ref: n, label: knowledge.cuisine(n).label, weight: round(c.weight * w * 0.6), origin: 'graph' });
    for (const p of cu.parents) if (knowledge.cuisine(p)) addChip(chips, { type: 'cuisine', ref: p, label: knowledge.cuisine(p).label, weight: round(c.weight * 0.4), origin: 'graph' });
  }
  // The raw words always match names directly.
  addChip(chips, { type: 'text', ref: normalize(raw), raw, label: `“${raw}” in the name`, weight: 1, origin: 'text' });

  // A dish chip that reads the same as a cuisine chip ("pizza" / "Pizza") would look like a duplicate; keep the cuisine.
  const cuisineLabels = new Set([...chips.values()].filter((c) => c.type === 'cuisine').map((c) => normalize(c.label)));
  const list = [...chips.values()]
    .filter((c) => c.weight >= 0.15 && !(c.type === 'dish' && cuisineLabels.has(normalize(c.label))))
    .sort((a, b) => b.weight - a.weight || a.label.localeCompare(b.label));
  return { chips: list.slice(0, 18), unknown, raw, readings };
}

/** The search's own words for the food kinds (KIND_ALIASES), folded: word → kind. Built once. */
let foodKinds = null;
function foodKindIndex() {
  if (!foodKinds) { foodKinds = new Map(); for (const [kind, aliases] of Object.entries(KIND_ALIASES)) for (const a of aliases) foodKinds.set(normalize(a), kind); }
  return foodKinds;
}

function round(x) { return Math.round(x * 100) / 100; }

/** A kind of place beyond food, as a chip — and, when that kind is also found inside other places (a cash machine in a bank), the likely hosts with it. */
function addGeneralKind(chips, knowledge, ref, weight, mixed = false) {
  const more = mixed ? { general: true, mixed: true } : { general: true };
  if (!knowledge.gkinds.has(ref)) { if (KINDS[ref] && !mixed) addChip(chips, { type: 'kind', ref, label: KINDS[ref], weight, origin: 'typed' }); return; }
  addChip(chips, { type: 'kind', ref, label: KINDS[ref], weight, origin: 'typed', ...more });
  const inside = knowledge.offerOfKind.get(ref);
  if (inside) addChip(chips, { type: 'thing', ref: inside.id, label: inside.label, weight, origin: 'typed', ...more });
}

/** A thing to find ("batteries") or a need ("somewhere to sit"), as a chip; a facility that is a kind of its own brings that kind. */
function addThing(chips, knowledge, ref, weight, mixed = false) {
  const offer = knowledge.offers.get(ref);
  if (!offer) return;
  const more = mixed ? { general: true, mixed: true } : { general: true };
  addChip(chips, { type: 'thing', ref, label: offer.label, weight, origin: 'typed', ...more });
  if (offer.kind && knowledge.gkinds.has(offer.kind)) addChip(chips, { type: 'kind', ref: offer.kind, label: KINDS[offer.kind], weight, origin: 'typed', ...more });
}

/** What a name link adds to its evidence: answers carry nothing extra. */
function tierExtra(link) {
  if (link.tier === 'answer') return {};
  return { tier: link.tier, ...(link.says ? { says: link.says, hops: link.hops } : {}) };
}

// ── several terms: boolean search ─────────────────────────────────────────
// "pizza, late night" is two terms. Each term is parsed on its own; the person
// chooses whether a place must match ALL of them or ANY. One term (no comma)
// is exactly the single-query search above.

/** Commas separate terms (also the CJK commas ， 、 and ;). */
export function splitTerms(text) {
  return (text || '').split(/[,，、;]+/).map((t) => t.trim()).filter(Boolean);
}

const CHIPS_PER_TERM = 10;

/**
 * Parse a query that may hold several terms. Returns { chips, unknown, raw, terms }:
 * every chip carries `terms` (the indexes of the terms it serves), and
 * terms = [{ raw }]. A chip two terms share is one chip serving both.
 */
export function parseTerms(text, knowledge, opts = {}) {
  const terms = splitTerms(text);
  if (terms.length <= 1) {
    const p = parseQuery(terms[0] || '', knowledge, opts);
    return { ...p, chips: p.chips.map((c) => ({ ...c, terms: [0] })), terms: terms.length ? [{ raw: terms[0] }] : [] };
  }
  const merged = new Map();
  const unknown = [];
  const readings = [];
  terms.forEach((t, i) => {
    const p = parseQuery(t, knowledge, opts);
    unknown.push(...p.unknown);
    for (const r of p.readings) if (!readings.some((x) => x.phrase === r.phrase)) readings.push(r);
    for (const c of p.chips.slice(0, CHIPS_PER_TERM)) {
      const prev = merged.get(c.key);
      if (!prev) merged.set(c.key, { ...c, terms: [i] });
      else { if (!prev.terms.includes(i)) prev.terms.push(i); if (c.weight > prev.weight) prev.weight = c.weight; }
    }
  });
  return { chips: [...merged.values()], unknown, raw: text.trim(), terms: terms.map((raw) => ({ raw })), readings };
}

/** A term counts as matched when its own evidence adds up to at least this. */
export const TERM_MATCH_MIN = 0.25;

/** Apply user overrides from the URL: { [key]: weight } where 0 removes the chip. */
export function applyChipOverrides(chips, overrides) {
  if (!overrides) return chips;
  return chips
    .map((c) => (overrides[c.key] !== undefined ? { ...c, weight: overrides[c.key], userSet: true } : c))
    .filter((c) => c.weight > 0);
}

// ── scoring ───────────────────────────────────────────────────────────────

const PRICE_LEVELS = { PRICE_LEVEL_FREE: 0, PRICE_LEVEL_INEXPENSIVE: 1, PRICE_LEVEL_MODERATE: 2, PRICE_LEVEL_EXPENSIVE: 3, PRICE_LEVEL_VERY_EXPENSIVE: 4 };

/** Per-place derived facts, computed once per place per search. */
const analysed = new WeakMap(); // place → { hits, minute, a }
function analyse(place, knowledge, ctx) {
  const hits = knowledge.placeNameHits(place);
  const minute = Math.floor(ctx.now.getTime() / 60000);
  const was = analysed.get(place);
  // The same place, the same knowledge, the same minute, the same Google fields: the same answer.
  if (was && was.hits === hits && was.minute === minute && was.google === place.google && was.gAt === place.google?.fetchedAt) return was.a;
  const a = analyseNow(place, knowledge, ctx);
  analysed.set(place, { hits, minute, google: place.google, gAt: place.google?.fetchedAt, a });
  return a;
}
function analyseNow(place, knowledge, ctx) {
  const cuisineIds = new Set();
  const cuisineById = new Map(); // id → osm value that gave it
  for (const v of place.cuisines) for (const id of knowledge.cuisinesForOsmValue(v)) { cuisineIds.add(id); if (!cuisineById.has(id)) cuisineById.set(id, v); }
  const { lexHits, dishHits } = knowledge.placeNameHits(place);
  const hoursEval = place.hours ? evaluate(place.hours, ctx.now) : { state: 'unknown' };
  const stale = place.hoursRaw ? hoursStaleness(place.tags, place.osm?.timestamp, ctx.now) : null;
  const googleCuisines = new Set();
  if (place.google?.types) for (const v of (place.google.cuisineValues || [])) for (const id of knowledge.cuisinesForOsmValue(v)) googleCuisines.add(id);
  return { cuisineIds, cuisineById, lexHits, dishHits, hoursEval, stale, googleCuisines };
}

function hoursNote(a) {
  if (!a.stale) return '';
  if (a.stale.ageMonths == null) return ' (hours from OSM, unverified)';
  if (a.stale.stale) return ` (hours last checked ${Math.round(a.stale.ageMonths / 12)}+ yr ago)`;
  return '';
}

function evalSignal(signal, place, a, knowledge, ctx, vibeId) {
  const tags = place.tags || {};
  const [head, ...restParts] = signal.split(':');
  const rest = restParts.join(':');
  switch (head) {
    case 'tag': {
      const eq = rest.indexOf('='), tilde = rest.indexOf('~');
      if (tilde >= 0 && (eq < 0 || tilde < eq)) {
        const key = rest.slice(0, tilde), re = new RegExp(rest.slice(tilde + 1), 'i');
        return tags[key] && re.test(tags[key]) ? { source: SOURCES.OSM, text: `${key}=${tags[key]}`, group: key === 'cuisine' ? `OSM|cuisine:${tags[key]}` : `OSM|tag:${key}` } : null;
      }
      const key = rest.slice(0, eq), val = rest.slice(eq + 1);
      if (!tags[key]) return null;
      if (val === '*' || tags[key] === val || tags[key].split(';').map((s) => s.trim()).includes(val)) return { source: SOURCES.OSM, text: `${key}=${tags[key]}`, group: `OSM|tag:${key}` };
      return null;
    }
    case 'no_tag': return tags[rest] ? null : { source: SOURCES.OSM, text: `no ${rest} tag` };
    case 'kind': return place.kind === rest ? { source: SOURCES.OSM, text: `${KINDS[rest] || rest}`, group: 'OSM|kind' } : null;
    case 'open_after': return place.hours && opensAfter(place.hours, rest) ? { source: SOURCES.OSM, text: `open past ${rest}${hoursNote(a)}`, group: 'OSM|hours:late' } : null;
    case 'open_before': return place.hours && opensBefore(place.hours, rest) ? { source: SOURCES.OSM, text: `opens before ${rest}${hoursNote(a)}` } : null;
    case 'open_now': return a.hoursEval.state === 'open' ? { source: SOURCES.OSM, text: `open now${hoursNote(a)}` } : null;
    case 'google': {
      const g = place.google;
      if (!g) return null;
      if (rest.startsWith('priceLevel<=')) {
        const lim = +rest.slice('priceLevel<='.length);
        const lvl = PRICE_LEVELS[g.priceLevel];
        return lvl !== undefined && lvl <= lim ? { source: SOURCES.GOOGLE, text: `Google price level ${lvl}` } : null;
      }
      if (rest === 'open_now') return g.currentOpeningHours?.openNow ? { source: SOURCES.GOOGLE, text: 'open now (Google)' } : null;
      return null;
    }
    case 'local_cuisine': {
      // Name the narrowest area that makes it local: "Efik-Ibibio is local here (Cross River)".
      const where = (id) => { const code = ctx.localCuisines.get?.(id); return (code && ctx.areaNames?.[code]) || ctx.areaName; };
      const ids = [...a.cuisineIds].filter((id) => ctx.localCuisines.has(id)).sort((x, y) => (ctx.localCuisines.get?.(y) || '').length - (ctx.localCuisines.get?.(x) || '').length);
      if (ids.length) { const id = ids[0], w = where(id); return { source: SOURCES.OURS, text: `${knowledge.cuisine(id).label} is local here${w ? ` (${w})` : ''}`, via: `cuisine=${a.cuisineById.get(id)}` }; }
      for (const h of a.lexHits) if (!h.script) for (const k of Object.keys(h.entry.implies)) if (k.startsWith('cuisine:') && ctx.localCuisines.has(k.slice(8))) { const w = where(k.slice(8)); return { source: SOURCES.OURS, text: `“${h.token}” in the name → ${knowledge.cuisine(k.slice(8)).label}, local here${w ? ` (${w})` : ''}`, learned: h.entry.learned }; }
      return null;
    }
    case 'osm_regional': return place.cuisines.some((c) => c === 'regional' || c === 'local') ? { source: SOURCES.OSM, text: 'cuisine=regional (local cuisine)' } : null;
    case 'name_vibe': {
      let best = null;
      for (const h of a.lexHits) { const w = h.entry.implies[`vibe:${vibeId}`]; if (w && (!best || w > best.w)) best = { w, h }; }
      return best ? { source: SOURCES.OURS, text: `“${best.h.token}” in the name`, factor: best.w, learned: best.h.entry.learned, group: `Ours|name:${best.h.token}` } : null;
    }
    case 'cuisine': {
      if (a.cuisineIds.has(rest)) return { source: SOURCES.OSM, text: `cuisine=${a.cuisineById.get(rest)}`, group: `OSM|cuisine:${a.cuisineById.get(rest)}` };
      return null;
    }
    case 'dish_attr': {
      const d = a.dishHits.find((h) => h.dish.attrs.includes(rest));
      return d ? { source: SOURCES.OURS, text: `“${d.text}” in the name`, group: `Ours|name:${d.text}` } : null;
    }
    default: return null;
  }
}

/**
 * chipEvidence, remembered per place: what a chip says about a place changes only with the
 * chip (its weight, the word typed), the place's analysis (renewed each minute, for hours)
 * and the area (what counts as local). The map moving or tiles arriving re-run the same
 * search over thousands of places; only a new word needs new work.
 */
const evidenceMemo = new WeakMap(); // place → Map(key → evidence[]) for one analysis
function evidenceFor(chip, place, a, knowledge, ctx, areaKey) {
  let m = evidenceMemo.get(place);
  if (!m || m.a !== a || m.size > 200) { m = new Map(); m.a = a; evidenceMemo.set(place, m); }
  const k = `${chip.key}|${chip.weight}|${chip.phrase || ''}|${areaKey}`;
  let e = m.get(k);
  if (!e) { e = chipEvidence(chip, place, a, knowledge, ctx); m.set(k, e); }
  return e;
}

/** Evidence a chip gives for a place. Returns [] when it does not apply. */
function chipEvidence(chip, place, a, knowledge, ctx) {
  const out = [];
  const push = (source, text, weight, confidence, extra = {}) => { if (weight !== 0) out.push({ source, text, weight: round(weight), confidence, chip: chip.key, group: `${source}|${text}`, ...extra }); };
  switch (chip.type) {
    case 'cuisine': {
      // Nothing about the place speaks of any cuisine (a bar, a supermarket, an untagged café): nothing to weigh.
      if (!a.cuisineIds.size && !a.lexHits.length && !a.dishHits.length && !a.googleCuisines.size) break;
      const desc = knowledge.descendants(chip.ref);
      const anc = knowledge.ancestors(chip.ref);
      const label = knowledge.cuisine(chip.ref)?.label || chip.ref;
      const hopsCredit = (path) => BROADER[Math.min(path.length - 1, BROADER.length - 1)];
      // A place inside what was searched shows where it sits: searching West African,
      // cuisine=efik reads "cuisine=efik (West African › Nigerian › Efik-Ibibio)".
      let direct = null;
      for (const id of a.cuisineIds) { if (id === chip.ref) { direct = { id, f: 1, c: 0.9 }; break; } if (desc.has(id) && !direct) direct = { id, f: 0.9, c: 0.85 }; }
      if (direct) {
        const v = a.cuisineById.get(direct.id);
        push(SOURCES.OSM, direct.id === chip.ref ? `cuisine=${v}` : `cuisine=${v} (${knowledge.breadcrumb(chip.ref, direct.id)})`, chip.weight * direct.f, direct.c, { group: `OSM|cuisine:${v}`, ...(direct.id === chip.ref ? {} : { narrower: true }) });
      } else {
        // A broader tag (cuisine=asian when searching Korean) is possible, not certain;
        // the nearer it sits (East Asian before Asian), the likelier.
        let broad = null;
        for (const id of a.cuisineIds) {
          const path = knowledge.lineage(id, chip.ref);
          if (path && (!broad || path.length < broad.path.length)) broad = { id, path };
        }
        if (broad) {
          const v = a.cuisineById.get(broad.id);
          const says = knowledge.cuisine(broad.id).label;
          push(SOURCES.OSM, `cuisine=${v} (says only ${says} — could be ${label})`, chip.weight * hopsCredit(broad.path), 0.5, { group: `OSM|cuisine:${v}`, tier: 'possible', says, hops: broad.path.length - 1 });
        }
      }
      for (const id of a.googleCuisines) if (id === chip.ref || desc.has(id)) { push(SOURCES.GOOGLE, `Google type: ${place.google.primaryType || [...place.google.types][0]}`, chip.weight * 0.9, 0.85); break; }
      // A word, a dish or the writing of the name. What it mainly means makes the place an
      // answer (falafel → Levantine counts for Middle Eastern); a secondary meaning (치킨 is
      // fried chicken first, Korean second) or a broader one ("Asia" in the name when
      // searching Korean) makes it possible.
      const nameLink = (id, w, main) => {
        if (id === chip.ref || desc.has(id)) {
          if (w >= NAME_SAYS && (id === chip.ref || w >= main)) return { tier: 'answer', f: id === chip.ref ? 1 : 0.9, id };
          if (w >= NAME_HINTS) return { tier: 'possible', f: 0.6, id };
          return { tier: 'faint', f: 0.3, id };
        }
        if (anc.has(id) && w >= NAME_HINTS) {
          const path = knowledge.lineage(id, chip.ref);
          return { tier: 'possible', f: hopsCredit(path), id, says: knowledge.cuisine(id)?.label, hops: path.length - 1 };
        }
        return null;
      };
      const rankOf = { answer: 2, possible: 1, faint: 0 };
      const better = (x, y) => !y || rankOf[x.tier] > rankOf[y.tier] || (x.tier === y.tier && x.w > y.w);
      let bestLex = null;
      for (const h of a.lexHits) {
        const main = mainWeight(h.entry.implies, 'cuisine:');
        for (const [k, w] of Object.entries(h.entry.implies)) {
          if (!k.startsWith('cuisine:')) continue;
          const id = k.slice(8);
          // Every place in Seoul is written in Hangul; the script only speaks away from home.
          if (h.script && ctx.localCuisines.has(id)) continue;
          const link = nameLink(id, w, main);
          if (link && better({ ...link, w: w * link.f }, bestLex)) bestLex = { ...link, w: w * link.f, h };
        }
      }
      if (bestLex) {
        const { h } = bestLex;
        const what = h.script ? `name written in ${h.entry.script}` : `“${h.token}” in the name`;
        const where = bestLex.says ? `${bestLex.says}, could be ${label}` : knowledge.breadcrumb(chip.ref, bestLex.id);
        push(SOURCES.OURS, `${what} → ${where}`, chip.weight * bestLex.w, 0.7, { learned: h.entry.learned, group: `Ours|name:${h.token}`, ...tierExtra(bestLex) });
      }
      let bestDish = null;
      for (const h of a.dishHits) {
        const main = mainWeight(h.dish.cuisines);
        for (const [id, w] of Object.entries(h.dish.cuisines)) {
          let link = nameLink(id, w, main);
          if (link && h.small && link.tier === 'answer') link = { ...link, tier: 'possible', f: 0.5 }; // "dal", "sub": a small word, a weak sign
          if (link && better({ ...link, w: w * link.f }, bestDish)) bestDish = { ...link, w: w * link.f, h };
        }
      }
      if (bestDish) {
        const where = bestDish.says ? `${bestDish.says}, could be ${label}` : knowledge.breadcrumb(chip.ref, bestDish.id);
        push(SOURCES.OURS, `“${bestDish.h.text}” in the name → ${where}`, chip.weight * bestDish.w, 0.75, { group: `Ours|name:${bestDish.h.text}`, ...tierExtra(bestDish) });
      }
      break;
    }
    case 'dish': {
      const h = a.dishHits.find((x) => x.dish.id === chip.ref);
      if (!h) break;
      // Dishes are filed in families (poutine, butter tart and smoked meat together). The name
      // holding what was typed answers it; the name holding a sibling ("Poutine House" for
      // butter tart) is a kitchen that could have it.
      const names = [place.name, ...Object.values(place.names || {})].filter(Boolean).map(normalize);
      if (!chip.phrase || h.text.includes(chip.phrase) || names.some((n) => inName(n, chip.phrase))) push(SOURCES.OURS, `“${h.text}” in the name`, chip.weight, 0.9, { group: `Ours|name:${h.text}` });
      else push(SOURCES.OURS, `“${h.text}” in the name — the same kitchen as ${chip.label}`, chip.weight * 0.45, 0.6, { group: `Ours|name:${h.text}`, tier: 'possible', says: `“${h.text}”`, hops: 1 });
      break;
    }
    case 'attr': {
      const h = a.dishHits.find((x) => x.dish.attrs.includes(chip.ref));
      if (h) push(SOURCES.OURS, `“${h.text}” in the name → ${ATTR_LABELS[chip.ref] || chip.ref}`, chip.weight, 0.6, { group: `Ours|name:${h.text}` });
      break;
    }
    case 'kind': if (place.kind === chip.ref) push(SOURCES.OSM, `${KINDS[chip.ref]}`, chip.weight, 0.95, { group: 'OSM|kind' }); break;
    case 'thing': {
      // Where a thing is to be had. A tag that states it is OSM's word and counts in full
      // ("toilets=yes"); otherwise it is what this KIND of place usually offers — likely,
      // never fact, and said with its reasoning ("Drugstore: usually sells sunscreen").
      const offer = knowledge.offers.get(chip.ref);
      if (!offer || (offer.kind && place.kind === offer.kind)) break; // a place that IS it answers through its kind
      if (offer.denied.some((d) => tagMatch(d, place.tags))) break;
      const tag = offer.tagged.map((t) => tagMatch(t, place.tags)).find(Boolean);
      if (tag) { push(SOURCES.OSM, tag, chip.weight, 0.9, { group: `OSM|tag:${tag}`, tagged: true }); break; }
      const how = knowledge.strengthAt(offer, place.kind, ctx.country);
      if (!how) break;
      const st = STRENGTHS[how];
      // The caveat: what is particular to the country the map is in (things.json `where` … `_why`), else the thing's own.
      const why = knowledge.whyAt(offer, ctx.country);
      // In English a sentence; in another language of the phone the same said in its words: "Drogerie: meist · Sonnencreme".
      const text = !knowledge.uiLang || knowledge.uiLang === 'en'
        ? `${KINDS[place.kind] || place.kind}: ${how === 'definition' ? `${offer.phrase} — what it is for` : `${st.word}${offer.phrase}`}${why ? ` (${why})` : ''}`
        : `${KINDS[place.kind] || place.kind}: ${knowledge.t(how === 'definition' ? 'what_for' : how)} · ${offer.label}${why ? ` (${why})` : ''}`;
      push(SOURCES.OURS, text, chip.weight * st.weight, st.confidence, { tier: 'possible', likely: how, hops: st.steps, group: `Ours|likely:${offer.id}` });
      break;
    }
    case 'vibe': {
      const vibe = knowledge.vibe(chip.ref);
      if (!vibe) break;
      for (const r of vibe.rules) {
        if (!r.weight) continue;
        const hit = evalSignal(r.signal, place, a, knowledge, ctx, chip.ref);
        if (!hit) continue;
        const factor = hit.factor ?? 1;
        // Tag hits read best as "note (key=value)"; everything else already says what it is.
        // …and a place type says it all by itself ("a pub", not "a pub (Pub)").
        const text = /^kind:/.test(r.signal) && r.note ? r.note : /^(tag|no_tag):/.test(r.signal) && r.note ? `${r.note} (${hit.text})` : hit.text;
        push(hit.source, text, chip.weight * r.weight * factor, r.confidence, { learned: hit.learned, group: hit.group });
      }
      break;
    }
    case 'text': {
      const q = chip.ref;
      if (!q) break;
      // Whole words, from their start: "late" is not in "Chocolaterie", "pho" not in "Phoenix",
      // but "vegan" is in "Vegane Fleischerei" and "burger" in "Burgermeister".
      const hay = [place.name, ...Object.values(place.names || {}), place.google?.displayName?.text].filter(Boolean).map(normalize);
      const atWordStart = inName;
      // The place's own cuisine tag saying exactly what was typed (cuisine=shawarma, cuisine=banh_mi).
      const said = place.cuisines.find((v) => normalize(v.replace(/_/g, ' ')) === q);
      if (said) push(SOURCES.OSM, `cuisine=${said}`, chip.weight, 0.95, { group: `OSM|cuisine:${said}` });
      // `via`: was it the LOCAL name that matched (what stands on the sign), or only one of its names in
      // another language? Of two equally strong name matches the local one lists first (localNamesFirst).
      const own = place.name ? normalize(place.name) : '';
      let nearly = null;
      if (hay.some((h) => atWordStart(h, q))) push(SOURCES.OSM, `name contains “${chip.raw || q}”`, chip.weight, 1, { via: own && atWordStart(own, q) ? 'local' : 'other' }); // as typed ("späti"), not as compared ("spati")
      // A name being typed (a word nobody knows is in it: ctx.named): its last word may be unfinished
      // ("vapia"), its spaces may differ ("mc donalds" for McDonald's). Known words alone never get
      // this — "pho" is still not in "Phoenix".
      else if (ctx.named && hay.some((h) => nameTyped(h, q))) push(SOURCES.OSM, `name contains “${chip.raw || q}”`, chip.weight, 1, { via: own && nameTyped(own, q) ? 'local' : 'other' });
      // The same words another way round, or a letter or two off (nameFit): what was meant, said as such.
      else if (ctx.named && ctx.nameFit && (nearly = ctx.nameFit(place))) push(SOURCES.OSM, nearly.typo ? `name is close to “${chip.raw || q}”` : `name contains “${nearly.words}”`, chip.weight, nearly.typo ? 0.9 : 1, { via: 'local' });
      else {
        const parts = q.split(' ').filter((w) => w.length > 2);
        const found = parts.filter((p) => hay.some((h) => atWordStart(h, p)));
        if (found.length && found.length < parts.length) push(SOURCES.OSM, `name contains “${found.join('”, “')}”`, chip.weight * 0.6 * (found.length / parts.length), 0.9, { via: own && found.every((p) => atWordStart(own, p)) ? 'local' : 'other' });
      }
      break;
    }
    default: break;
  }
  return out;
}

export const DEFAULT_FILTERS = { openNow: false, diets: [], independent: false, outdoor: false, takeaway: false, delivery: false, localFood: false, kinds: [], withinMin: 0, openArrive: false, openFor: 0, cats: [] };

function passesFilters(place, a, f, ctx) {
  if (place.google?.businessStatus === 'CLOSED_PERMANENTLY') return false;
  if (f.kinds?.length && !f.kinds.includes(place.kind)) return false;
  if (f.openNow && a.hoursEval.state !== 'open' && !place.google?.currentOpeningHours?.openNow) return false;
  for (const d of f.diets || []) {
    const v = place.diet?.[d];
    const ok = v === 'yes' || v === 'only' || place.cuisines.includes(d) || (d === 'vegetarian' && (place.diet?.vegan === 'yes' || place.diet?.vegan === 'only' || place.cuisines.includes('vegan')));
    if (!ok) return false;
  }
  if (f.independent && (place.brand || place.brandWikidata)) return false;
  if (f.outdoor && !(place.tags?.outdoor_seating && place.tags.outdoor_seating !== 'no') && place.kind !== 'biergarten') return false;
  if (f.takeaway && !(place.tags?.takeaway === 'yes' || place.tags?.takeaway === 'only')) return false;
  // OSM's delivery tag (free). Google's delivery flag sits in its paid tier and is not read.
  if (f.delivery && !(place.tags?.delivery === 'yes' || place.tags?.delivery === 'only')) return false;
  if (f.localFood) {
    const local = [...a.cuisineIds].some((id) => ctx.localCuisines.has(id)) || place.cuisines.includes('regional');
    if (!local) return false;
  }
  return true;
}

/**
 * Score and rank. Returns results sorted per `sort`: 'evidence' | 'nearest' | 'google'.
 * ctx: { knowledge, now, center: {lat, lon}, localCuisines: Map<id, ISO code>, areaName, areaNames: { code: name }, googleRanks: Map<placeKey, rank>, googleQuery,
 *        terms?: [{ raw }], match?: 'all' | 'any', country?: ISO code (what a kind sells differs by country), named?: the query holds a name (an unknown word) }
 * In 'any' mode places matching more of the terms come first; each result names the terms it matched.
 */
export function searchPlaces(places, chips, filters, sort, ctx) {
  const { knowledge } = ctx;
  const hasQuery = chips.length > 0;
  // Several terms: ctx.terms = [{ raw }], ctx.match = 'all' | 'any'. With one term this is inert.
  const terms = ctx.terms || [];
  const match = ctx.match === 'any' ? 'any' : 'all';
  const chipTerms = new Map(chips.map((c) => [c.key, c.terms || [0]]));
  // What was typed (or set by hand), as opposed to what it suggested: a place found only
  // through a suggestion (Vietnamese for "thai", Japanese for "korean") is related, not an
  // answer, and lists after the answers under its own heading.
  const directKeys = new Set(chips.filter((c) => DIRECT_ORIGINS.has(c.origin) || (c.userSet && c.weight >= 0.55)).map((c) => c.key));
  directKeys.add('google');
  // A dish's own cuisines (Korean for "bibimbap"; Chinese, Vietnamese, Filipino for spring
  // rolls): a place of one of them probably has it. Its strongest always counts.
  const dishCuisines = chips.filter((c) => c.type === 'cuisine' && c.origin === 'dish' && !directKeys.has(c.key));
  const topDish = Math.max(0, ...dishCuisines.map((c) => c.weight));
  const likelyKeys = new Set(dishCuisines.filter((c) => c.weight >= 0.5 || c.weight === topDish).map((c) => c.key));
  const chipByKey = new Map(chips.map((c) => [c.key, c]));
  const areaKey = `${Object.keys(ctx.areaNames || {}).join(',')}|${ctx.country || ''}`; // what is local, and what a kind sells, go by where the map is
  // A search beyond food: some chip names a kind of place or a thing from kinds.json / things.json.
  // (A word that ALSO means food — `mixed` — leaves the search a food search with other places beside.)
  const generalSearch = chips.some((c) => c.general && !c.mixed);
  const others = hasQuery && (chips.some((c) => c.general) || !!ctx.named);
  const results = [];
  for (const place of places) {
    // A pharmacy or a bus stop is not a food place: it is listed only when a search asks —
    // by a kind or a thing beyond food, or by a name (ctx.named: a word nobody knows). A food
    // search never lists one, whatever earlier searches left loaded.
    if (place.general && !others) continue;
    const a = analyse(place, knowledge, ctx);
    if (!passesFilters(place, a, filters, ctx)) continue;
    // How long it takes to get there (route.js): measured where a street network is on the
    // device, otherwise an estimate. ctx.travel(place, straight-line metres) → { min, m, src }.
    const distance = ctx.center ? distanceM(ctx.center.lat, ctx.center.lon, place.lat, place.lon) : null;
    const travel = ctx.travel ? ctx.travel(place, distance) : null;
    if (filters.withinMin > 0 && travel && travel.min > filters.withinMin) continue;
    // Open when I arrive: the hours read at now + the minutes it takes (a place with no known hours is not vouched for).
    const arrive = travel && place.hours ? evaluate(place.hours, new Date(ctx.now.getTime() + travel.min * 60000)) : null;
    if (filters.openArrive && !filters.openFor && !(arrive ? arrive.state === 'open' : place.google?.currentOpeningHours?.openNow)) continue;
    // Open for a while yet: from now, or from when you get there — the whole stretch (hours.js openThrough).
    if (filters.openFor > 0) {
      const start = filters.openArrive ? (travel ? new Date(ctx.now.getTime() + travel.min * 60000) : null) : ctx.now;
      if (!start || !openThrough(place.hours, start, filters.openFor)) continue;
    }
    // Several chips can surface the same fact (five Asian cuisines all seeing cuisine=asian);
    // one badge per distinct reason, keeping the strongest.
    // Every piece counts toward the score; the badges show one reason per thing looked at
    // (the strongest), so "pho" in a name is one badge, not one per cuisine it implies.
    // A guess on top of a suggestion is noise: "beer" suggests Izakaya, and every place that
    // says only "Asian" then "could be Izakaya". A suggestion counts where the place says it;
    // "says only something broader" is for what was asked (or a dish's own cuisine).
    const all = [];
    for (const chip of chips) {
      // …and then it answers kinds, things and names — never a cuisine or a vibe.
      if (place.general ? !(chip.general || chip.type === 'text' || chip.type === 'kind') : chip.mixed) continue;
      const guessOk = directKeys.has(chip.key) || likelyKeys.has(chip.key);
      for (const e of evidenceFor(chip, place, a, knowledge, ctx, areaKey)) if (guessOk || e.tier !== 'possible') all.push(e);
    }
    // What was asked speaks first: cuisine=asian searching sushi reads "could be Sushi",
    // not "could be Korean" from a suggestion that happened to weigh more.
    const voice = (e) => (directKeys.has(e.chip) ? 2 : likelyKeys.has(e.chip) ? 1 : 0);
    const seen = new Map();
    for (const e of all) {
      const k = e.group || `${e.source}|${e.text}`;
      const prev = seen.get(k);
      if (!prev || voice(e) > voice(prev) || (voice(e) === voice(prev) && e.weight * e.confidence > prev.weight * prev.confidence)) seen.set(k, e);
    }
    // A suggestion's guess ("could be Korean" on a sushi search) is shown only when it is
    // the one reason the place is listed at all.
    let evidence = [...seen.values()];
    if (evidence.some((e) => voice(e) > 0)) evidence = evidence.filter((e) => voice(e) > 0 || e.tier !== 'possible');
    // Answers outrank possibles, which outrank related places, however the scores fall:
    // a place that only says "Asian" lists right after the Korean places, before sushi bars.
    // Possibles order by how far the place is from saying it: a place of a dish's own
    // cuisine or one step up (Japanese for sushi) before three steps up (Asian for sushi).
    let tier = hasQuery ? TIER.RELATED : TIER.ANSWER;
    let possibleChip = null, steps = 9;
    const possible = (chip, n) => { if (tier >= TIER.POSSIBLE && n < steps) { tier = TIER.POSSIBLE; possibleChip = chip; steps = n; } };
    for (const e of all) {
      if (directKeys.has(e.chip)) {
        if (!e.tier && e.weight * e.confidence >= DIRECT_MIN) tier = TIER.ANSWER;
        else if (e.tier !== 'faint') possible(e.chip, e.hops ?? 1);
      } else if (likelyKeys.has(e.chip)) {
        if (!e.tier) possible(e.chip, 1);
        else if (e.tier === 'possible') possible(e.chip, (e.hops ?? 1) + 1);
      }
    }
    if (tier === TIER.POSSIBLE && pointsElsewhere(a, chipByKey.get(possibleChip), knowledge, ctx)) tier = TIER.POSSIBLE_OTHER;
    const rank = ctx.googleRanks?.get(place.key);
    if (rank && hasQuery) evidence.push({ source: SOURCES.GOOGLE, text: `Google #${rank} for “${ctx.googleQuery}”`, weight: round(Math.max(0.2, 1 - (rank - 1) / 80)), confidence: 0.8, chip: 'google' });
    let score = 0;
    for (const e of all) score += e.weight * e.confidence;
    if (hasQuery && score <= 0) continue;
    let termHits = null;
    if (terms.length > 1) {
      const per = terms.map(() => 0);
      for (const e of all) for (const i of chipTerms.get(e.chip) || []) per[i] += e.weight * e.confidence;
      // A term is met by enough weight, or by anything that makes the place possible for it.
      const possibleFor = terms.map(() => false);
      for (const e of all) if (directKeys.has(e.chip) && e.tier === 'possible') for (const i of chipTerms.get(e.chip) || []) possibleFor[i] = true;
      termHits = per.map((v, i) => v >= TERM_MATCH_MIN || possibleFor[i]);
      const n = termHits.filter(Boolean).length;
      if (match === 'all' ? n < terms.length : n === 0) continue;
    }
    // Judged on every piece, before the badges fold duplicates: "napoli" in a name is one badge
    // (kept from the stronger Neapolitan suggestion) but it also answers a typed "pizza".
    if (rank && hasQuery) tier = TIER.ANSWER;
    const direct = tier === TIER.ANSWER;
    evidence.sort((x, y) => y.weight * y.confidence - x.weight * x.confidence);
    // Beyond food: how prominent the place is (knowledge.prominence) — shown, and used to order
    // sights; and how strong its single best reason is (a kind, a tag, "usually", "sometimes").
    const prom = place.general && hasQuery ? knowledge.prominence(place) : null;
    if (prom?.says.length) evidence.push({ source: SOURCES.OSM, text: `well known: ${prom.says.join(', ')}`, weight: prom.score, confidence: 1, chip: 'prominence', info: true, group: 'OSM|prominence' });
    let strength = 0;
    for (const e of all) if (e.weight * e.confidence > strength) strength = e.weight * e.confidence;
    const vias = all.filter((e) => e.via);
    results.push({
      // Found by its name: by the local one ('local'), or only by a name in another language ('other'); null = not a name match.
      nameVia: vias.length ? (vias.every((e) => e.via === 'local') ? 'local' : 'other') : null,
      // It IS what was asked (its kind, or a tag that states it) — as against a name that merely holds the word.
      isIt: all.some((e) => e.tagged || (e.group === 'OSM|kind' && chipByKey.get(e.chip)?.general)),
      // A source states it — OpenStreetMap's tags (cuisine, kind, hours…) or Google's answer — as against our reading of its name.
      stated: all.some((e) => directKeys.has(e.chip) && e.source !== SOURCES.OURS && !e.tier && !e.narrower && e.weight * e.confidence >= STATED_MIN),
      prominence: prom ? prom.score : 0, strength: round(strength), likely: tier !== TIER.ANSWER && all.some((e) => e.likely) ? all.filter((e) => e.likely).sort((x, y) => x.hops - y.hops)[0].likely : null,
      place, score: round(score), evidence, distance, travel, arrive, direct, tier, steps: tier === TIER.ANSWER ? 0 : steps, hours: a.hoursEval, stale: a.stale, googleRank: rank || null, local: [...a.cuisineIds].some((id) => ctx.localCuisines.has(id)), localArea: localArea(a, ctx),
      termsMatched: termHits ? terms.filter((_, i) => termHits[i]).map((t) => t.raw) : null,
    });
  }
  // THE ORDER (Jim, 2026-11-21: "the way recommended places are decided … isn't coherent"). One rule,
  // said under the list (markers.js orderWords) and in the legend; docs/DECISIONS.md 2026-11-21:
  //   1. what you searched: answers, then "could be", then related (the list's headings) — and, within
  //      them, the search's own match keys: more of your words (Any), how surely it IS the kind
  //      asked for (beyond food), how well known a sight is;
  //   2. Recommended only: open now, then hours unknown, then closed now;
  //   3. nearest: the minutes it takes when known (a river in the way counts), else metres.
  // Nearest is 1's groups (the headings) and 3; Google rank puts Google's order in place of the rest.
  const byDist = (x, y) => (x.travel && y.travel ? x.travel.min - y.travel.min : 0) || (x.distance ?? 1e12) - (y.distance ?? 1e12);
  const tier = (x, y) => x.tier - y.tier || (x.tier < TIER.RELATED ? x.steps - y.steps : 0); // answers first, whatever the sort
  const byOpen = (x, y) => openRank(x) - openRank(y);
  // Food: what a source states (a tag, Google) before what only its name suggests; a place that is not
  // food, found here by its name (a church, a station), by how well known it is.
  const stated = (x, y) => y.stated - x.stated || y.prominence - x.prominence;
  let byMatch = hasQuery ? stated : () => 0;
  if (terms.length > 1 && match === 'any') byMatch = (x, y) => y.termsMatched.length - x.termsMatched.length || stated(x, y);
  else if (generalSearch) {
    // Beyond food: how strong the match is (it IS one, a tag says so, usually, sometimes), then —
    // for kinds people visit (museums, stations: kinds.json `rank`) — how prominent the place is.
    // (A pharmacy stands before a bar that is only CALLED "Apotheke".)
    const byProm = (r) => (knowledge.gkinds.get(r.place.kind)?.rank === 'prominence' ? Math.round(r.prominence * 5) : 0);
    const str = (r) => Math.round(r.strength * 10);
    byMatch = (x, y) => y.isIt - x.isIt || str(y) - str(x) || byProm(y) - byProm(x);
  }
  if (sort === 'nearest') results.sort((x, y) => tier(x, y) || byDist(x, y));
  else if (sort === 'google') results.sort((x, y) => tier(x, y) || (x.googleRank || 999) - (y.googleRank || 999) || y.score - x.score || byDist(x, y));
  else results.sort((x, y) => tier(x, y) || byMatch(x, y) || byOpen(x, y) || byDist(x, y));
  return sort === 'nearest' || sort === 'google' ? results : localNamesFirst(results);
}

/**
 * Local before nonlocal (Jim, 2026-11-17): of the places found by NAME that match equally
 * strongly — same tier, same score, same prominence — those whose LOCAL name matched take the
 * earlier of the positions those places hold, those matched only through a name in another
 * language the later ones; each kind keeps its own order. Nothing else moves: a place that was
 * not found by its name, or that has no equal of the other kind, stays exactly where it was.
 */
/** Open now 0, hours unknown 1, closed now 2 — by the place's own hours, else Google's open-now when it was asked. */
export function openRank(r) {
  const st = r.hours?.state;
  if (st === 'open') return 0;
  if (st === 'closed') return 2;
  const g = r.place?.google?.currentOpeningHours?.openNow;
  return g === true ? 0 : g === false ? 2 : 1;
}

function localNamesFirst(results) {
  const groups = new Map();
  results.forEach((r, i) => {
    if (!r.nameVia) return;
    const k = `${r.tier}|${r.steps}|${r.score}|${r.prominence}|${r.isIt}|${r.stated}|${openRank(r)}|${r.termsMatched ? r.termsMatched.length : ''}`;
    if (!groups.has(k)) groups.set(k, []);
    groups.get(k).push(i);
  });
  for (const at of groups.values()) {
    const members = at.map((i) => results[i]);
    if (!members.some((r) => r.nameVia === 'local') || !members.some((r) => r.nameVia === 'other')) continue;
    const ordered = [...members.filter((r) => r.nameVia === 'local'), ...members.filter((r) => r.nameVia === 'other')];
    at.forEach((i, n) => { results[i] = ordered[n]; });
  }
  return results;
}

/**
 * Does something about a possible place point elsewhere in the same family as what was
 * asked? cuisine=asian;sushi or a Vietnamese name, searching Korean: still possible
 * (Asian places mix), but less likely than a place that says only "Asian".
 */
function pointsElsewhere(a, chip, knowledge, ctx) {
  if (!chip || chip.type !== 'cuisine') return false;
  const own = knowledge.ancestors(chip.ref);
  const line = new Set([chip.ref, ...own, ...knowledge.descendants(chip.ref)]);
  const said = new Set(a.cuisineIds);
  for (const h of a.lexHits) {
    const main = mainWeight(h.entry.implies, 'cuisine:');
    for (const [k, w] of Object.entries(h.entry.implies)) if (k.startsWith('cuisine:') && w >= NAME_SAYS && w >= main && !(h.script && ctx.localCuisines.has(k.slice(8)))) said.add(k.slice(8));
  }
  for (const h of a.dishHits) { const main = mainWeight(h.dish.cuisines); for (const [id, w] of Object.entries(h.dish.cuisines)) if (w >= NAME_SAYS && w >= main) said.add(id); }
  for (const id of said) {
    if (line.has(id)) continue;
    // Same family: shares a broader cuisine with what was asked (Japanese and Korean are both East Asian).
    for (const up of knowledge.ancestors(id)) if (own.has(up)) return true;
  }
  return false;
}

/** The name of the narrowest area where one of the place's cuisines is local, or null. */
function localArea(a, ctx) {
  let best = null;
  for (const id of a.cuisineIds) { const code = ctx.localCuisines.get?.(id); if (code && (!best || code.length > best.length)) best = code; }
  return (best && ctx.areaNames?.[best]) || null;
}

/** ●●● / ●●○ / ●○○ for a weight. */
export function weightDots(w) {
  const n = w >= 0.75 ? 3 : w >= 0.4 ? 2 : 1;
  return '●'.repeat(n) + '○'.repeat(3 - n);
}
export function dotsToWeight(n) { return n >= 3 ? 1 : n === 2 ? 0.55 : n === 1 ? 0.25 : 0; }
export function weightToDots(w) { return w >= 0.75 ? 3 : w >= 0.4 ? 2 : w > 0 ? 1 : 0; }
