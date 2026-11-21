// Across languages (part of tests/engine.test.js's run): the knowledge layer is keyed by OSM
// tags, so a person types in THEIR language anywhere and finds places whose signs they cannot
// read — and is told the word on the sign. Words in 26 languages, any script; mixed languages;
// scripts without spaces; accents; right-to-left; words that mean different things in two
// languages; the sign word of where the map is; names in every language; what differs by
// country; and the same query to the server whatever was typed. Nothing leaves the machine.

import { Knowledge, normalize, splitScripts, scriptOf } from '../web/src/knowledge.js';
import { placeFromOsm, displayNames, nameLine, canRead, mapsHandoff, KINDS } from '../web/src/places.js';
import { parseQuery, parseTerms, applyChipOverrides, searchPlaces, DEFAULT_FILTERS, SOURCES } from '../web/src/search.js';
import { buildQuery, nameStatement, nameHolds } from '../web/src/overpass.js';
import { Gazetteer, fold, nameTokens } from '../web/src/names.js';
import { nameSearchUrl } from '../web/src/route.js';
import { renderRow, renderPlaceCard, renderReadings, setLanguage, evidenceBadge } from '../web/src/ui.js';
import { parseState, encodeState } from '../web/src/state.js';

const CORE = ['pharmacy', 'atm', 'toilets', 'supermarket', 'station', 'hospital', 'hotel', 'museum', 'bakery', 'restaurant', 'drinking_water', 'fuel'];
// Written here by hand, not read from the files: the word for a pharmacy in every language.
const PHARMACY = { en: 'pharmacy', de: 'Apotheke', fr: 'pharmacie', es: 'farmacia', it: 'farmacia', pt: 'farmácia', nl: 'apotheek', pl: 'apteka', cs: 'lékárna', sv: 'apotek', da: 'apotek', nb: 'apotek', tr: 'eczane', el: 'φαρμακείο', ru: 'аптека', uk: 'аптека',
  ar: 'صيدلية', he: 'בית מרקחת', hi: 'दवा की दुकान', ja: '薬局', ko: '약국', 'zh-Hans': '药店', 'zh-Hant': '藥局', th: 'ร้านขายยา', vi: 'nhà thuốc', id: 'apotek' };

export async function languageTests({ ok, eq, section, K, WED_NOON }) {
  const en = () => K.setLocale({ langs: ['en'], country: null });
  const chipsOf = (text, opts) => parseQuery(text, K, opts).chips;
  const has = (text, type, ref, opts) => chipsOf(text, opts).find((c) => c.type === type && c.ref === ref);
  const kindsOf = (text, opts) => chipsOf(text, opts).filter((c) => c.type === 'kind').map((c) => c.ref).sort();
  en();

  section('languages: the core is keyed by tags; words are per-language data');
  eq(K.languages.length, 26, '26 languages, each one file under words/');
  eq([...new Set([...K.langMeta.values()].map((m) => m.script))].sort(), ['Arab', 'Cyrl', 'Deva', 'Grek', 'Hang', 'Hans', 'Hant', 'Hebr', 'Jpan', 'Latn', 'Thai'], 'eleven writing systems');
  ok([...K.gkinds.values()].every((k) => k.tags.length && k.tags.every((t) => /^[A-Za-z0-9_:.&=*-]+$/.test(t))), 'every kind is made of OSM tags — nothing of a language in it');
  ok([...K.files.values()].every((f) => f.confidence && f.reviewed === null && f.unsure), 'every file says how sure it is, that no native speaker has reviewed it yet, and what it doubts');
  // What is doubted is not used: no `unsure` word finds anything unless it is also listed as sure elsewhere.
  let leaked = 0;
  for (const f of K.files.values()) for (const [id, list] of Object.entries(f.unsure.kinds || {})) for (const w of list) {
    const word = typeof w === 'string' ? w : w.w;
    if ((K.generalWords.get(splitScripts(normalize(word))) || []).some((e) => e.lang === f.lang && e.ref === id && e.type === 'kind')) leaked++;
  }
  eq(leaked, 0, 'a word in `unsure` is not used for matching');

  section('languages: a pharmacy, an ATM, a toilet … typed in any language, found anywhere');
  for (const country of [null, 'DE', 'JP', 'CA']) {
    K.setLocale({ langs: ['en'], country });
    const miss = Object.entries(PHARMACY).filter(([, w]) => !has(w, 'kind', 'pharmacy')).map(([l, w]) => `${l}:${w}`);
    eq(miss, [], `“pharmacy” in 26 languages → Pharmacy, with the map in ${country || 'no known country'}`);
  }
  en();
  for (const f of K.files.values()) {
    if (f.lang === 'en') continue;
    const miss = [];
    for (const id of CORE) {
      const word = f.labels?.[id];
      if (!word) { miss.push(`${id}: no name`); continue; }
      // (A food kind's word may be one food always knew as a cuisine of that name — パン屋 is Bakery: that is the food search it was.)
      const food = !K.gkinds.has(id) && chipsOf(word).some((c) => !c.general && c.origin === 'typed' && c.type === 'cuisine' && normalize(c.label) === normalize(K.enKind.get(id)));
      if (!has(word, 'kind', id) && !food) miss.push(`${id}: “${word}” → ${kindsOf(word).join(',') || 'nothing'}`);
    }
    eq(miss, [], `${f.lang} (${f.name}): its words for the twelve core kinds find them`);
  }
  // Every name a language file gives a kind or a thing is a word that finds it — on a phone set to that language
  // (the names are what the "More kinds" sheet shows, and a tap there searches by the name).
  {
    const miss = [];
    let n = 0;
    for (const f of K.files.values()) {
      if (f.lang === 'en') continue;
      K.setLocale({ langs: [f.lang], country: null });
      for (const [id, word] of Object.entries(f.labels || {})) {
        n++;
        const cs = chipsOf(word);
        const food = !K.gkinds.has(id) && cs.some((c) => !c.general && c.origin === 'typed' && c.type !== 'text');
        if (!cs.some((c) => c.type === 'kind' && c.ref === id) && !food) miss.push(`${f.lang} ${id} “${word}”`);
      }
      for (const [id, word] of Object.entries(f.thing_labels || {})) {
        if (K.offers.get(id)?.facility) continue;
        n++;
        if (!has(word, 'thing', id)) miss.push(`${f.lang} thing ${id} “${word}”`);
      }
    }
    en();
    eq(miss, [], `${n} names of kinds and things in 25 languages: each one, typed, finds what it names`);
  }
  for (const [word, kind] of [['boulangerie', 'bakery'], ['panadería', 'bakery'], ['piekarnia', 'bakery'], ['パン屋', 'bakery'], ['пекарня', 'bakery'], ['مخبز', 'bakery'], ['빵집', 'bakery'], ['ristorante', 'restaurant'], ['레스토랑', 'restaurant'], ['супермаркет', 'supermarket'], ['スーパー', 'supermarket'], ['超市', 'supermarket']]) {
    const cs = chipsOf(word).filter((c) => c.origin === 'typed' && c.type !== 'text');
    ok(cs.length && cs.every((c) => !c.general) && cs.some((c) => (c.type === 'kind' && c.ref === kind) || (c.type === 'cuisine' && normalize(c.label) === normalize(K.enKind.get(kind)))), `“${word}” → ${kind}: a food search, as food always was`);
  }
  eq([kindsOf('gare'), kindsOf('estación de tren'), kindsOf('駅'), kindsOf('вокзал'), kindsOf('Bahnhof')].map((k) => k.includes('station')), [true, true, true, true, true], 'a station: gare, estación de tren, 駅, вокзал, Bahnhof');
  eq([has('timbres', 'thing', 'stamps'), has('francobolli', 'thing', 'stamps'), has('切手', 'thing', 'stamps'), has('марки', 'thing', 'stamps'), has('طوابع', 'thing', 'stamps')].map(Boolean), [true, true, true, true, true], 'things too: stamps in French, Italian, Japanese, Russian, Arabic');

  section('languages: several languages in one query');
  eq(kindsOf('Apotheke farmacia 薬局'), ['pharmacy'], 'three languages, one kind');
  eq(kindsOf('toilettes Geldautomat'), ['atm', 'toilets'], 'French and German in one query: both kinds');
  eq(parseQuery('where is the nearest farmacia', K).unknown, [], 'English filler around a Spanish word');
  eq([kindsOf('où est la pharmacie'), parseQuery('où est la pharmacie', K).unknown], [['pharmacy'], []], 'a French question');
  eq([kindsOf('wo ist die nächste Apotheke'), kindsOf('dónde hay una farmacia'), kindsOf('где аптека')], [['pharmacy'], ['pharmacy'], ['pharmacy']], 'German, Spanish, Russian questions');
  const two = parseTerms('Apotheke, 薬局', K);
  eq([two.terms.length, two.chips.filter((c) => c.type === 'kind').map((c) => c.ref)], [2, ['pharmacy']], 'comma-separated terms in two languages');

  section('languages: scripts without spaces are cut into known words');
  eq([K.tokens('近くの薬局').join('·'), K.tokens('駅はどこ'), K.tokens('100円ショップ').join('|')], ['近くの·薬局', ['駅', 'は', 'どこ'], '100|円ショップ'], 'Japanese: 近くの · 薬局; 駅 · は · どこ; digits part from kana as they do in the listed word');
  eq([kindsOf('近くの薬局'), parseQuery('近くの薬局', K).unknown], [['pharmacy'], []], '近くの薬局 → Pharmacy, nothing left over');
  eq([kindsOf('東京駅'), parseQuery('東京駅', K).unknown], [['station'], ['東京']], '東京駅 → a station, and 東京 as a name');
  eq([kindsOf('附近的药店'), parseQuery('附近的药店', K).unknown], [['pharmacy'], []], 'Chinese: 附近的药店');
  eq([kindsOf('ร้านขายยาใกล้ฉัน'), parseQuery('ร้านขายยาใกล้ฉัน', K).unknown], [['pharmacy'], []], 'Thai: ร้านขายยาใกล้ฉัน (vowel signs stay with their letters)');
  eq(kindsOf('トイレはどこ'), ['toilets'], 'トイレはどこ');
  ok(has('ATMどこ', 'kind', 'atm'), 'Latin letters against kana: ATMどこ');
  eq([normalize('がっこう') === normalize('がっこう'), normalize('한국'), normalize('ภาษาไทย').includes(' ')], [true, '한국', false], 'composed and decomposed kana are one; Hangul stays whole; Thai is not broken at its marks');
  eq(['Hang', 'Jpan', 'Han', 'Thai', 'Deva', 'Arab', 'Hebr', 'Cyrl', 'Grek', 'Latn'].map((s, i) => scriptOf(['약국', 'くすり', '药店', 'ร้าน', 'दवा', 'صيدلية', 'בית', 'аптека', 'φαρμακείο', 'farmacia'][i]) === s), new Array(10).fill(true), 'the script of a word is told from its letters');

  section('languages: accents, case and the ways letters are typed do not matter');
  for (const [typed, kind] of [['PHARMACIE', 'pharmacy'], ['farmacia', 'pharmacy'], ['farmácia', 'pharmacy'], ['lekarna', 'pharmacy'], ['Lékárna', 'pharmacy'], ['φαρμακειο', 'pharmacy'], ['ΦΑΡΜΑΚΕΙΟ', 'pharmacy'], ['nha thuoc', 'pharmacy'],
    ['Baeckerei', 'bakery'], ['backerei', 'bakery'], ['Bäckerei', 'bakery'], ['Strassenbahnhaltestelle', 'tram_stop'], ['Straßenbahnhaltestelle', 'tram_stop'], ['sykehus', 'hospital'], ['kütüphane', 'library'], ['kutuphane', 'library'],
    ['صَيْدَلِيَّة', 'pharmacy'], ['الصيدلية', 'pharmacy'], ['صيدليه', 'pharmacy'], ['мусей', null]]) {
    if (kind) ok(has(typed, 'kind', kind), `“${typed}” → ${kind}`); else ok(!kindsOf(typed).length, `“${typed}” is no word (nothing is guessed)`);
  }
  eq([normalize('Łódź'), normalize('Ærøskøbing'), normalize('Straße'), normalize('İstanbul'), normalize('ISTANBUL'), normalize('Ελλάδα'), normalize('ёлка')], ['lodz', 'aeroskobing', 'strasse', 'istanbul', 'istanbul', 'ελλαδα', 'елка'], 'ł = l, ø = o, æ = ae, ß = ss, İ = i, ά = α, ё = е');
  // A plural or a case ending the file does not list, read through the language's own rule — a little weaker, and still a name.
  const bent = parseQuery('farmacias', K);
  ok(bent.chips.find((c) => c.type === 'kind' && c.ref === 'pharmacy')?.weight < 1 && bent.unknown.includes('farmacias'), '“farmacias”: the plural of a listed word, read through Spanish `endings`');
  ok(has('museums', 'kind', 'museum') && has('المتحف', 'kind', 'museum') && has('המוזיאון', 'kind', 'museum'), 'an English plural; the Arabic and Hebrew article written onto the word');

  section('languages: right to left');
  eq([kindsOf('صيدلية'), kindsOf('בית מרקחת'), kindsOf('مستشفى'), kindsOf('בית חולים')], [['pharmacy'], ['pharmacy'], ['hospital'], ['hospital']], 'Arabic and Hebrew words find their kinds');
  eq(kindsOf('أين أقرب صيدلية'), ['pharmacy'], 'an Arabic question: أين أقرب صيدلية');
  const heb = placeFromOsm({ type: 'node', id: 91001, lat: 32.08, lon: 34.78, tags: { amenity: 'pharmacy', name: 'סופר-פארם', 'name:en': 'Super-Pharm' } });
  {
    const row = renderRow({ place: heb, evidence: [{ source: 'OSM', text: 'בית מרקחת', weight: 1, confidence: 1 }], distance: 100, hours: { state: 'unknown' } }, { units: 'metric', onOpen() {} });
    ok(row.querySelector('.name bdi') && row.querySelector('.name .alt bdi') && row.querySelector('.badge bdi'), 'a name and a reason in another direction are isolated (bdi): mixed-direction lines keep their order');
  }

  section('languages: a word that means different things in two languages');
  const colCount = (await (await fetch('/web/data/words/collisions.json')).json()).collisions.length;
  ok(colCount >= 40, `${colCount} such words are known and acknowledged (words/collisions.json; the validator fails on a new one)`);
  // "garage": a car workshop in English, French and Dutch; a car park in Italian.
  K.setLocale({ langs: ['it'], country: 'DE' });
  eq(kindsOf('garage'), ['parking'], 'an Italian phone: a “garage” is a car park');
  K.setLocale({ langs: ['nl'], country: 'IT' });
  eq(kindsOf('garage'), ['car_repair'], 'a Dutch phone, even in Italy: the workshop — the phone’s language comes first');
  K.setLocale({ langs: ['ja'], country: 'IT' });
  eq(kindsOf('garage'), ['parking'], 'a Japanese phone in Italy: the language of the place decides');
  K.setLocale({ langs: ['ja'], country: 'JP' });
  eq(kindsOf('garage'), ['car_repair'], '… and in Japan, where it is nobody’s word: English');
  // "bad": a swimming pool in German, a shower in Danish; not an English word of the knowledge.
  eq(chipsOf('bad').filter((c) => c.general).map((c) => `${c.type}:${c.ref}`).sort(), ['kind:swimming_pool', 'thing:shower_wash'], 'a word neither the phone, the place nor English holds: every reading, nothing hidden');
  K.setLocale({ langs: ['nl', 'en'], country: 'IT' });
  const gar = parseQuery('garage', K);
  eq([gar.readings.length, gar.readings[0]?.lang, gar.readings[0]?.others.map((o) => o.lang)], [1, 'nl', ['it']], 'a Dutch phone in Italy: read as Dutch — and the Italian reading is offered');
  eq(kindsOf('garage', { readings: { garage: 'it' } }), ['parking'], 'one tap: the other reading');
  ok(parseQuery('garage', K, { readings: { garage: 'it' } }).readings[0]?.others.some((o) => o.lang === 'nl'), '… and the way back is offered');
  // The phone's own languages outrank the place's.
  K.setLocale({ langs: ['en'], country: 'FR' });
  const col = parseQuery('college', K);
  eq([kindsOf('college'), col.readings[0]?.others[0]?.lang], [['university'], 'fr'], 'an English phone in France: “college” is a university; the French collège (a school) is one tap away');
  eq(kindsOf('college', { readings: { college: 'fr' } }), ['school'], '… taken by that tap');
  // The search's own food words ("bar", "market") carry no language: the phone's language outranks them, the place's is offered.
  K.setLocale({ langs: ['it'], country: 'IT' });
  const barIt = parseQuery('bar', K);
  eq(kindsOf('bar'), ['bar', 'cafe'], 'an Italian phone: a “bar” is where you have coffee, as much as a bar');
  eq(barIt.readings, [], '… both are listed: nothing to choose');
  K.setLocale({ langs: ['en'], country: 'IT' });
  const barEn = parseQuery('bar', K);
  eq([kindsOf('bar'), barEn.readings[0]?.lang, barEn.readings[0]?.others[0]?.lang], [['bar'], 'builtin', 'it'], 'an English phone in Italy: “bar” stays a bar; the Italian meaning is offered');
  ok(kindsOf('bar', { readings: { bar: 'it' } }).includes('cafe'), '… and taken by a tap');
  K.setLocale({ langs: ['tr'], country: 'TR' });
  ok(kindsOf('market').includes('supermarket') && !kindsOf('market').includes('marketplace'), 'a Turkish phone: “market” is the grocery, not the market square');
  en();
  eq([kindsOf('market'), kindsOf('bar'), parseQuery('bar', K).readings, parseQuery('pizza', K).readings], [['marketplace'], ['bar'], [], []], 'an English phone, nowhere in particular: as it always was, and nothing to choose');
  eq(parseState(encodeState({ ...parseState(''), query: 'garage', readings: { garage: 'it' } })).readings, { garage: 'it' }, 'the reading picked by hand is kept in the link');
  {
    K.setLocale({ langs: ['nl', 'en'], country: 'IT' });
    setLanguage({ strings: (id, v) => K.t(id, v), language: (l) => K.languageName(l), signs: () => [] });
    const box = document.createElement('div');
    let picked = null;
    renderReadings(box, parseQuery('garage', K).readings, { onPick: (p, l) => { picked = [p, l]; } });
    box.querySelector('.reading-other').click();
    eq([box.hidden, box.querySelectorAll('.reading').length, box.querySelector('.reading-other').dataset.lang, picked], [false, 1, 'it', ['garage', 'it']], 'the reading line: what was taken, and a button for the other');
    renderReadings(box, [], {});
    eq(box.hidden, true, 'no collision, no line');
    en();
  }

  section('languages: what the person sees — names in their language, the local word on the sign');
  K.setLocale({ langs: ['en'], country: 'DE' });
  eq(K.signsFor('pharmacy'), [{ lang: 'de', text: 'Apotheke' }], 'an English phone in Germany: Pharmacy · sign “Apotheke”');
  K.setLocale({ langs: ['en'], country: 'JP' });
  eq([K.signsFor('pharmacy')[0]?.text, K.signsFor('station')[0]?.text, K.signsFor('convenience')[0]?.text], ['薬局', '駅', 'コンビニ'], 'in Japan: 薬局, 駅, コンビニ');
  K.setLocale({ langs: ['en'], country: 'EG' });
  eq(K.signsFor('pharmacy')[0]?.text, 'صيدلية', 'in Egypt: صيدلية');
  K.setLocale({ langs: ['en'], country: 'AT' });
  eq(K.signsFor('tobacco')[0]?.text, 'Trafik', 'in Austria the tobacconist’s sign says Trafik (a sign word of one country)');
  K.setLocale({ langs: ['en'], country: 'FR' });
  eq([K.signsFor('tobacco')[0]?.text, K.signsFor('pharmacy')[0]?.text], ['Tabac', 'Pharmacie'], 'in France: Tabac, Pharmacie');
  K.setLocale({ langs: ['en'], country: 'CH' });
  eq(K.signsFor('pharmacy').map((s) => s.lang), ['de', 'fr'], 'Switzerland: two languages on the signs');
  K.setLocale({ langs: ['en'], country: 'CA', subdivisions: ['CA-QC'] });
  eq(K.signsFor('pharmacy').map((s) => s.lang), ['fr'], 'Québec: French first (English is what the reader already sees)');
  K.setLocale({ langs: ['en'], country: 'FI' });
  eq(K.signsFor('pharmacy'), [], 'a country whose language has no file: no sign word, rather than a wrong one');
  K.setLocale({ langs: ['en'], country: null });
  eq(K.signsFor('pharmacy'), [], 'where the map is unknown: none');
  K.setLocale({ langs: ['de'], country: 'DE' });
  eq([KINDS.pharmacy, K.signsFor('pharmacy'), K.signsFor('toilets')[0]?.text], ['Apotheke', [], 'WC'], 'a German phone in Germany: the kind is called Apotheke already — only a sign that differs is shown (WC)');
  K.setLocale({ langs: ['de'], country: 'AT' });
  eq(K.signsFor('tobacco')[0]?.text, 'Trafik', 'a German phone in Austria: Tabakladen · Trafik');
  {
    K.setLocale({ langs: ['en'], country: 'JP' });
    setLanguage({ strings: (id, v) => K.t(id, v), language: (l) => K.languageName(l), signs: (p) => K.signsFor(p.kind) });
    const ph = placeFromOsm({ type: 'node', id: 91002, lat: 35.68, lon: 139.76, tags: { amenity: 'pharmacy', name: 'マツモトキヨシ', 'name:en': 'Matsumoto Kiyoshi', 'name:ja-Latn': 'Matsumoto Kiyoshi' } });
    const row = renderRow({ place: ph, evidence: [], distance: 100, hours: { state: 'unknown' } }, { units: 'metric', onOpen() {} });
    eq([row.querySelector('.meta .sign bdi')?.textContent, row.querySelector('.meta .sign').getAttribute('lang'), row.querySelector('.name bdi').textContent, row.querySelector('.name .alt').textContent], ['薬局', 'ja', 'マツモトキヨシ', 'Matsumoto Kiyoshi'], 'the row: the name on the door first, the name the reader can read beside it, and the sign word 薬局');
    ok(row.querySelector('.name .alt').classList.contains('is-equal'), '… beside a name the reader cannot read, the readable one is drawn as strongly');
    const card = document.createElement('div');
    renderPlaceCard(card, { place: ph, evidence: [], distance: 100, hours: { state: 'unknown' } }, { units: 'metric', full: true, onClose() {}, onToggle() {} });
    ok(/On signs here: 薬局/.test(card.querySelector('.sign-line')?.textContent || ''), 'the card says it in a line of its own — the card’s head keeps its shape');
    eq(card.querySelector('.card-head').querySelectorAll('.sign').length, 0, '… nothing added to the head');
    setLanguage({ signs: () => [] });
  }
  const tokyo = placeFromOsm({ type: 'node', id: 91003, lat: 35.68, lon: 139.76, tags: { railway: 'station', name: '東京駅', 'name:en': 'Tokyo Station', 'name:de': 'Bahnhof Tokio', int_name: 'Tōkyō Eki' } });
  const gruen = () => placeFromOsm({ type: 'node', id: 91004, lat: 51.05, lon: 13.73, tags: { tourism: 'museum', name: 'Grünes Gewölbe' } });
  // LOCAL FIRST (Jim, 2026-11-17): the name on the sign leads; the reader's language is the help beside it.
  const thomas = placeFromOsm({ type: 'way', id: 91010, center: { lat: 51.3393, lon: 12.3725 }, tags: { amenity: 'place_of_worship', religion: 'christian', name: 'Thomaskirche', 'name:en': 'St. Thomas Church', 'name:ar': 'كنيسة القديس توما', 'name:ja': 'トーマス教会' } });
  const shrine = placeFromOsm({ type: 'node', id: 91011, lat: 35.67, lon: 139.70, tags: { tourism: 'attraction', name: '明治神宮', int_name: 'Meiji Jingū' } });
  const bare = placeFromOsm({ type: 'node', id: 91012, lat: 35.67, lon: 139.70, tags: { amenity: 'pharmacy', name: 'さくら薬局' } });
  eq(displayNames(thomas, ['en-GB', 'en']), { primary: 'Thomaskirche', secondary: 'St. Thomas Church', local: 'Thomaskirche', equal: false },
    'a Latin reader in Leipzig: Thomaskirche · St. Thomas Church — the local name leads, the reader’s is the quieter help');
  eq(displayNames(thomas, ['de-DE']), { primary: 'Thomaskirche', secondary: null, local: 'Thomaskirche', equal: false }, 'a German reader there: the one name');
  eq(displayNames(tokyo, ['en']), { primary: '東京駅', secondary: 'Tokyo Station', local: '東京駅', equal: true },
    'a Latin reader in Tokyo, with name:en: 東京駅 · Tokyo Station — local still first, the readable name as strong');
  eq(displayNames(tokyo, ['de-DE', 'en']), { primary: '東京駅', secondary: 'Bahnhof Tokio', local: '東京駅', equal: true }, '… a German reader gets the German name beside it');
  eq([displayNames(shrine, ['en']), displayNames(tokyo, ['pl']).secondary], [{ primary: '明治神宮', secondary: 'Meiji Jingū', local: '明治神宮', equal: true }, 'Tōkyō Eki'],
    'only a name in kanji and an int_name: the international name stands beside it; so it does for a reader whose language OpenStreetMap has no name in');
  eq(displayNames(tokyo, ['ja']), { primary: '東京駅', secondary: null, local: '東京駅', equal: false }, 'a reader of the local script sees it alone');
  eq(displayNames(thomas, ['ar']), { primary: 'Thomaskirche', secondary: 'كنيسة القديس توما', local: 'Thomaskirche', equal: true },
    'an Arabic reader in Leipzig: the sign’s name first (it is what stands there), the Arabic name beside it as strong');
  eq(displayNames(thomas, ['ar', 'en']), { primary: 'Thomaskirche', secondary: 'كنيسة القديس توما', local: 'Thomaskirche', equal: false }, '… a phone that also reads Latin letters: the Arabic name is the quieter help');
  eq([displayNames(bare, ['en']), displayNames(gruen(), ['ar']).secondary], [{ primary: 'さくら薬局', secondary: null, local: 'さくら薬局', equal: false }, null], 'OpenStreetMap holds no other form: the local name alone — nothing is made up');
  eq(displayNames(gruen(), ['en']), { primary: 'Grünes Gewölbe', secondary: null, local: 'Grünes Gewölbe', equal: false }, 'a name with no other form stays as it is');
  eq([canRead(['en'], 'Café Ω 12'), canRead(['en'], '東京駅'), canRead(['ja'], '東京駅'), canRead(['ru'], 'Лодзь'), canRead(['ka'], 'თბილისი'), canRead(['ar'], 'Thomaskirche'), canRead(['xx-not-a-language'], '東京駅')],
    [false, false, true, true, true, false, true], 'readable = every letter is in the writing of one of the phone’s languages (any script, by its Unicode name); nothing known of the reader → nothing is called unreadable');
  eq([nameLine(thomas, ['en']), nameLine(tokyo, ['en']), nameLine(gruen(), ['en'])], ['Thomaskirche (St. Thomas Church)', '東京駅 (Tokyo Station)', 'Grünes Gewölbe'], 'shared as text: the local name, the readable form in brackets');
  { const at = (pl, a) => mapsHandoff({ ...pl, tags: { ...pl.tags, ...a } }).url; const tk = at(tokyo, { 'addr:street': '丸の内', 'addr:housenumber': '1', 'addr:postcode': '100-0005' });
    ok(decodeURIComponent(tk).includes('東京駅') && !/Tokyo/.test(tk) && decodeURIComponent(at(thomas, { 'addr:street': 'Thomaskirchhof', 'addr:housenumber': '18', 'addr:city': 'Leipzig' })).includes('Thomaskirche'), 'the Google Maps hand-off carries the local name with the address — it is what resolves there'); }
  {
    const card = document.createElement('div');
    setLanguage({ langs: () => ['en'] });
    renderPlaceCard(card, { place: tokyo, evidence: [], distance: 100, hours: { state: 'unknown' } }, { units: 'metric', full: false, onClose() {}, onToggle() {} });
    const row = renderRow({ place: thomas, evidence: [], distance: 100, hours: { state: 'unknown' } }, { units: 'metric', onOpen() {} });
    eq([[...card.querySelectorAll('.card-name bdi')].map((n) => n.textContent), card.querySelector('.card-name .alt').className, [...row.querySelectorAll('.name bdi')].map((n) => n.textContent), row.querySelector('.name .alt').className],
      [['東京駅', 'Tokyo Station'], 'alt is-equal', ['Thomaskirche', 'St. Thomas Church'], 'alt'], 'the strip, the card and the row name a place the same way, each name isolated (bdi) in one line');
    setLanguage({ langs: () => ['ar'] });
    const rtl = renderRow({ place: thomas, evidence: [], distance: 100, hours: { state: 'unknown' } }, { units: 'metric', onOpen() {} });
    eq([...rtl.querySelectorAll('.name bdi')].map((n) => n.textContent), ['Thomaskirche', 'كنيسة القديس توما'], 'the phone’s languages decide (not the browser’s): an Arabic phone');
    setLanguage({ langs: () => [...(navigator.languages?.length ? navigator.languages : ['en'])] });
  }

  section('languages: local before nonlocal among equal name matches');
  {
    en();
    // Two stations 300 m and 900 m away: the nearer is called "Tokio" only in German, the farther one's own name is Tokio.
    const far = placeFromOsm({ type: 'node', id: 91020, lat: 51.008, lon: 10, tags: { railway: 'station', name: 'Tokio' } });
    const near = placeFromOsm({ type: 'node', id: 91021, lat: 51.003, lon: 10, tags: { railway: 'station', name: '東京', 'name:de': 'Tokio' } });
    const nearer = placeFromOsm({ type: 'node', id: 91022, lat: 51.001, lon: 10, tags: { railway: 'station', name: 'Tokio Nord' } });
    const run = (text, pool, sort = 'evidence') => { const p = parseQuery(text, K); return searchPlaces(pool, applyChipOverrides(p.chips, {}), { ...DEFAULT_FILTERS }, sort, { knowledge: K, now: WED_NOON, center: { lat: 51, lon: 10 }, localCuisines: new Map(), googleRanks: new Map(), googleQuery: '', named: p.unknown.length > 0 }); };
    const r = run('Tokio', [near, far]);
    eq([r.map((x) => x.place.name), r.map((x) => x.nameVia), r[0].score === r[1].score], [['Tokio', '東京'], ['local', 'other'], true],
      'equally strong name matches: the place whose LOCAL name was typed lists above the one matched through another language’s name — though that one is nearer');
    eq(run('Tokio', [far, near]).map((x) => x.place.name), ['Tokio', '東京'], '… whatever order they were loaded in');
    eq(run('Tokio', [near]).map((x) => x.place.name), ['東京'], 'a name in another language still finds the place');
    eq(run('Tokio', [near, far, nearer]).map((x) => x.place.name), ['Tokio Nord', 'Tokio', '東京'], 'two local matches keep their own order (the nearer first); the foreign-name match follows them');
    eq(run('Tokio', [near, far], 'nearest').map((x) => x.place.name), ['東京', 'Tokio'], 'asked for the nearest, the nearest it is');
    const food = (n, id, lat) => placeFromOsm({ type: 'node', id, lat, lon: 10, tags: { amenity: 'restaurant', name: n, cuisine: 'ramen' } });
    const a = food('Ramen Eins', 91030, 51.004), b = food('Ramen Zwei', 91031, 51.002);
    eq(run('ramen', [a, b]).map((x) => x.place.name), ['Ramen Zwei', 'Ramen Eins'], 'a food search: nothing about it moves (the nearer of two equals first, as ever)');
    // The gazetteer: equal scores → the entry whose own name was typed.
    const gz = new Gazetteer({ layer: { names: async () => ({ places: [['Praha', 'c', 50.08, 14.43, 1000, 'Prag Prague'], ['Prag', 'c', 48.0, 13.0, 1000, '']], features: [], streets: [] }) } });
    await gz.load();
    const hits = gz.lookup('Prag', { named: true });
    eq([hits.map((h) => h.name), hits.map((h) => h.local)], [['Prag', 'Praha'], [true, false]], 'a town by name: its own name before another town’s name in another language; both are offered');
  }

  section('languages: a name is found by any of its names, whatever the accents');
  {
    en();
    const lodz = placeFromOsm({ type: 'node', id: 91005, lat: 51.76, lon: 19.46, tags: { railway: 'station', name: 'Łódź Fabryczna', 'name:ru': 'Лодзь-Фабричная' } });
    const pool = [tokyo, lodz, gruen()];
    const find = (text) => { const p = parseQuery(text, K); return searchPlaces(pool, applyChipOverrides(p.chips, {}), { ...DEFAULT_FILTERS }, 'evidence', { knowledge: K, now: WED_NOON, center: { lat: 51, lon: 10 }, localCuisines: new Map(), googleRanks: new Map(), googleQuery: '', named: p.unknown.length > 0 }).map((r) => r.place.name); };
    eq([find('Tokio'), find('tōkyō eki'), find('Tokyo eki'), find('lodz'), find('Лодзь'), find('gewolbe'), find('GRÜNES GEWÖLBE')], [['東京駅'], ['東京駅'], ['東京駅'], ['Łódź Fabryczna'], ['Łódź Fabryczna'], ['Grünes Gewölbe'], ['Grünes Gewölbe']],
      'name:de, int_name, name:ru — and Łódź as “lodz”, Gewölbe as “gewolbe”');
    eq([nameHolds(tokyo.tags, normalize('Tokio')), nameHolds(lodz.tags, normalize('lodz')), nameHolds(lodz.tags, normalize('berlin'))], [true, true, false], 'what a server answered is kept by any of its names too');
    eq([fold('Łódź'), fold("L'Aquila"), fold('Ærø'), fold('محطّة')], ['lodz', 'l aquila', 'aero', 'محطه'], 'the gazetteer folds names the same way, in any script');
    // An abbreviation that languages read differently stays open: "St" is Street, Sankt, Saint.
    eq([nameTokens('St. Pauli', undefined, K), nameTokens('Leipzig Hbf', undefined, K), nameTokens('Hauptstr. 5', undefined, K)], [['st', 'pauli'], ['leipzig', 'hauptbahnhof'], ['hauptstrasse', '5']], 'abbreviations are data: Hbf written out, -str. too; “St” left open');
    const data = { places: [], features: [['Sankt Pauli', 'attraction', 53.55, 9.96, 'n1'], ['Bloor Street Mall', 'mall', 43.67, -79.39, 'n2'], ['Saint-Denis', 'station', 48.93, 2.35, 'n3']], streets: [] };
    const g = new Gazetteer({ layer: { names: async () => data, streetShard: async () => [] }, kindLabel: (k) => KINDS[k], abbr: K });
    await g.load();
    eq([g.lookup('St Pauli')[0]?.name, g.lookup('Bloor St Mall')[0]?.name, g.lookup('St Denis')[0]?.name], ['Sankt Pauli', 'Bloor Street Mall', 'Saint-Denis'], '“St” finds Sankt, Street and Saint alike');
  }

  section('languages: what differs by country — said as likely, with the reason');
  {
    en();
    const stamps = K.offers.get('stamps');
    eq([K.strengthAt(stamps, 'tobacco', 'FR'), K.strengthAt(stamps, 'convenience', 'JP'), K.strengthAt(stamps, 'convenience', 'DE'), K.strengthAt(stamps, 'tobacco', 'TR'), K.strengthAt(stamps, 'post_office', 'JP'), K.strengthAt(stamps, 'tobacco', 'AT')],
      ['usually', 'usually', null, null, 'definition', 'usually'], 'stamps: a tabac in France, a konbini in Japan, a Trafik in Austria, the post office everywhere — not a German Späti, not a Turkish tobacconist');
    ok(/tabac/.test(K.whyAt(stamps, 'FR')) && /convenience stores/.test(K.whyAt(stamps, 'JP')) && K.whyAt(stamps, 'BR') === '', 'each with its reason; none where nothing is known');
    ok(K.kindsNeeded(chipsOf('stamps'), 'FR').has('tobacco') && K.hostsAt(stamps, 'JP').includes('convenience') && !K.hostsAt(stamps, 'DE').includes('convenience'), 'a search loads the kinds that count where the map is');
    const tabac = placeFromOsm({ type: 'node', id: 91010, lat: 48.85, lon: 2.35, tags: { shop: 'tobacco', name: 'Le Balto' } });
    const konbini = placeFromOsm({ type: 'node', id: 91011, lat: 48.851, lon: 2.351, tags: { shop: 'convenience', name: 'ファミリーマート' } });
    const run = (text, country) => { const p = parseQuery(text, K); return searchPlaces([tabac, konbini], applyChipOverrides(p.chips, {}), { ...DEFAULT_FILTERS }, 'evidence', { knowledge: K, now: WED_NOON, center: { lat: 48.85, lon: 2.35 }, localCuisines: new Map(), googleRanks: new Map(), googleQuery: '', country }); };
    const fr = run('timbres', 'FR'), jp = run('切手', 'JP'), de = run('Briefmarken', 'DE');
    eq([fr.map((r) => r.place.name), jp.map((r) => r.place.name), de.map((r) => r.place.name)], [['Le Balto'], ['ファミリーマート', 'Le Balto'], ['Le Balto']], '“timbres” in France: the tabac; “切手” in Japan: the konbini first; “Briefmarken” in Germany: no konbini');
    const e = fr[0].evidence[0];
    ok(e.source === SOURCES.OURS && e.likely === 'usually' && /usually sells stamps \(in France stamps are sold at the tabac/.test(e.text), `likely, ours, with the reason: “${e.text}”`);
    ok(evidenceBadge(e).classList.contains('is-likely'), '… drawn as likely: weaker than a tag');
    const pain = K.offers.get('painkillers');
    eq([K.strengthAt(pain, 'supermarket', 'DE'), K.strengthAt(pain, 'supermarket', 'GB'), K.strengthAt(pain, 'convenience', 'KR'), K.strengthAt(pain, 'chemist', 'JP'), K.strengthAt(pain, 'chemist', 'NL'), K.strengthAt(pain, 'supermarket', 'FR'), K.strengthAt(pain, 'pharmacy', 'FR')],
      [null, 'usually', 'usually', 'usually', 'usually', null, 'definition'], 'painkillers: pharmacy-only in Germany and France; supermarkets in Britain; convenience stores in Korea; drugstores in Japan and the Netherlands');
    const late = K.offers.get('late_shop');
    eq([K.strengthAt(late, 'convenience', 'JP'), K.strengthAt(late, 'kiosk', 'DE'), K.strengthAt(late, 'supermarket', 'DE'), K.strengthAt(late, 'alcohol', 'GB')], ['definition', 'usually', null, 'usually'], 'essentials late at night: the konbini, the Späti, the off-licence');
    ok(has('späti', 'kind', 'convenience') && has('konbini', 'kind', 'convenience') && has('dépanneur', 'kind', 'convenience') && has('bodega', 'kind', 'convenience') && has('off-licence', 'kind', 'alcohol'), 'and their names are words: Späti, konbini, dépanneur, bodega, off-licence');
    eq([K.likelyHere({ kind: 'convenience', tags: {} }, 'JP').map((x) => x.id).includes('toilets'), K.likelyHere({ kind: 'convenience', tags: {} }, 'DE').map((x) => x.id).includes('toilets')], [true, false], 'toilets: a Japanese convenience store usually has one; a German Späti is not said to');
    eq([K.strengthAt(K.offers.get('drinking_water'), 'fountain', 'IT'), K.strengthAt(K.offers.get('drinking_water'), 'fountain', 'TH'), K.strengthAt(K.offers.get('atm'), 'convenience', 'JP')], ['usually', null, 'usually'], 'drinking fountains in Italy; not where tap water is not drunk; cash machines in Japanese convenience stores');
    ok([...K.offers.values()].every((o) => Object.entries(o.where).every(([cc, l]) => /^[A-Z]{2}$/.test(cc) && Object.keys(l).length)), 'grouped countries (“DE,AT,CH”) are taken apart on loading');
    const covered = new Set([...K.offers.values()].flatMap((o) => Object.keys(o.where)));
    ok(covered.size >= 35, `${covered.size} countries have something said about them`);
  }

  section('languages: the reader’s language for the kind and the reason — English where it has none');
  {
    // (a fresh place each time: what a place's reasons read is remembered per place)
    const chemist = () => placeFromOsm({ type: 'node', id: 91020, lat: 51.34, lon: 12.37, tags: { shop: 'chemist', name: 'dm' } });
    const run = (text) => { const p = parseQuery(text, K); return searchPlaces([chemist()], applyChipOverrides(p.chips, {}), { ...DEFAULT_FILTERS }, 'evidence', { knowledge: K, now: WED_NOON, center: { lat: 51.34, lon: 12.37 }, localCuisines: new Map(), googleRanks: new Map(), googleQuery: '', country: 'GB' }); };
    K.setLocale({ langs: ['de-DE', 'en'], country: 'GB' });
    eq([KINDS.pharmacy, KINDS.chemist, KINDS.bakery, K.offers.get('sunscreen').label, K.groups[0].label, K.t('usually')], ['Apotheke', 'Drogerie', 'Bäckerei', 'Sonnencreme', 'Alltägliches', 'meist'], 'a German phone: kinds, things, groups and the reason’s words in German');
    eq(run('Sonnencreme')[0].evidence[0].text, 'Drogerie: meist · Sonnencreme', 'the reason: “Drogerie: meist · Sonnencreme”');
    K.setLocale({ langs: ['ja'], country: 'GB' });
    eq([KINDS.pharmacy, run('日焼け止め')[0]?.evidence[0].text.startsWith(`${KINDS.chemist}: ${K.t('usually')} · `)], ['薬局', true], 'a Japanese phone: 薬局, and the reason in Japanese');
    K.setLocale({ langs: ['hi', 'en'], country: null });
    eq([KINDS.hospital !== 'Hospital', KINDS.chemist], [true, 'Drugstore'], 'a name the language file does not have falls back to English, one by one (Hindi has no word for a drugstore)');
    K.setLocale({ langs: ['xx-YY'], country: null });
    eq([K.locale.langs, KINDS.pharmacy], [['en'], 'Pharmacy'], 'a phone language with no file: English');
    en();
    eq([KINDS.pharmacy, KINDS.bakery, K.offers.get('sunscreen').label, run('sunscreen')[0].evidence[0].text], ['Pharmacy', 'Bakery', 'Sunscreen', 'Drugstore: usually sells sunscreen'], 'and back in English everything reads as it did');
    eq(['de-AT', 'zh-TW', 'zh-CN', 'zh-Hant-HK', 'zh', 'no', 'nn-NO', 'pt-BR', 'iw', 'in', 'fi'].map((c) => K.resolveLang(c)), ['de', 'zh-Hant', 'zh-Hans', 'zh-Hant', 'zh-Hans', 'nb', 'nb', 'pt', 'he', 'id', null], 'phone language codes → files (zh-TW is traditional; no and nn read Bokmål; Finnish has none)');
  }

  section('languages: the server is asked the same whatever was typed');
  {
    en();
    const rect = { x0: 8754, y0: 5484, x1: 8754, y1: 5484, z: 14 };
    const q = (text) => buildQuery({ kindRects: [rect], specs: [...K.kindsNeeded(chipsOf(text), 'DE')].flatMap((k) => K.tagSpecs(k)) });
    const base = q('pharmacy');
    ok(/"amenity"="pharmacy"/.test(base), 'a pharmacy search asks for amenity=pharmacy');
    eq(Object.values(PHARMACY).filter((w) => q(w) !== base).length, 0, 'the very same query in all 26 languages — the language never reaches the server');
    ok(!/[^\x00-\x7f]/.test(q('薬局')) && !/[^\x00-\x7f]/.test(q('صيدلية')), 'no typed word in it at all');
    ok(nameStatement('Café Müller', '1,2,3,4').includes('"name"~"Café Müller",i') && nameStatement('東京駅', '1,2,3,4').includes('東京駅'), 'a NAME search sends the name as typed');
    ok(/accept-language=ja/.test(nameSearchUrl('https://names.example/search', 'Tokyo', 'ja')), 'the place-name server is told the reader’s language, as before');
  }

  section('languages: only the needed files are read at first');
  {
    const lazy = await Knowledge.load('/web/data/', { langs: ['de-AT', 'en-GB'] });
    eq(lazy.languages.slice().sort(), ['de', 'en'], 'a German phone: German and English are read');
    lazy.setLocale({ langs: ['de-AT', 'en-GB'], country: 'JP' });
    eq(lazy.wantedLanguages().sort(), ['de', 'en', 'ja'], 'the map in Japan: Japanese is wanted too');
    ok(await lazy.loadLanguages(lazy.wantedLanguages()) && lazy.signsFor('pharmacy')[0]?.text === '薬局', '… read, and the sign word is there');
    const before = parseQuery('farmacia', lazy);
    eq([before.chips.some((c) => c.type === 'kind'), before.unknown], [false, ['farmacia']], 'a word of a language not read yet: unknown');
    const want = lazy.unloaded(scriptOf('farmacia'));
    ok(want.includes('es') && want.includes('it') && !want.includes('ru') && !want.includes('ar'), 'the unread languages of its script are the ones to try');
    eq([await lazy.loadLanguages(want), parseQuery('farmacia', lazy).chips.some((c) => c.type === 'kind' && c.ref === 'pharmacy'), await lazy.loadLanguages(want)], [true, true, false], '… read on an explicit search: now it is a pharmacy; nothing is read twice');
    eq(lazy.unloaded('Han').sort(), ['zh-Hans', 'zh-Hant'], 'Chinese characters: the Chinese files (Japanese is here already)');
    K.setLocale({ langs: ['en'], country: null }); // the shared tables read English again
  }
  en();
}
