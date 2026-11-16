// Engine tests, run in a real browser (tests/run.html, driven headless by
// tests/run_browser_tests.sh). No test framework: a tiny harness that writes
// results into the page and the document title.

import { Knowledge, normalize } from '../web/src/knowledge.js';
import { parseOpeningHours, evaluate, opensAfter, opensBefore, hoursStaleness, nowAt, nowIn } from '../web/src/hours.js';
import { placeFromOsm, distanceM, kindsCompatible } from '../web/src/places.js';
import { parseQuery, parseTerms, splitTerms, applyChipOverrides, searchPlaces, DEFAULT_FILTERS, SOURCES, TIER } from '../web/src/search.js';
import { encodeState } from '../web/src/state.js';
import { hoursLabel } from '../web/src/ui.js';
import { nameSimilarity } from '../web/src/google.js';
import { tilesForBounds, buildFoodQuery, tileBounds } from '../web/src/overpass.js';

const out = [];
let pass = 0, fail = 0;
function ok(cond, msg) { if (cond) { pass++; out.push(`  ok  ${msg}`); } else { fail++; out.push(`FAIL  ${msg}`); } }
function eq(a, b, msg) { ok(JSON.stringify(a) === JSON.stringify(b), `${msg} — got ${JSON.stringify(a)}`); }
function section(name) { out.push(`\n# ${name}`); }

// A fixed "now": Wednesday 2026-10-28 12:00 local.
const WED_NOON = new Date(2026, 9, 28, 12, 0);
const SAT_LATE = new Date(2026, 9, 31, 23, 30);
const SUN_1AM = new Date(2026, 10, 1, 1, 0);
const SUN_NOON = new Date(2026, 10, 1, 12, 0);
const FRI_2AM = new Date(2026, 9, 30, 2, 0);
const TUE_NOON = new Date(2026, 9, 27, 12, 0);

async function main() {
  section('normalize');
  eq(normalize('Phở Bò'), 'pho bo', 'strips tones');
  eq(normalize('Café Kandler an der Thomaskirche'), 'cafe kandler an der thomaskirche', 'strips accents, lowercases');
  eq(normalize("Po' Boy"), 'po boy', 'drops apostrophes');
  eq(normalize('饺子馆'), '饺子馆', 'keeps CJK');

  section('hours');
  const h1 = parseOpeningHours('Mo-Fr 10:00-22:00; Sa 11:00-02:00; Su off');
  ok(h1 && h1.length === 3, 'parses three rules');
  eq(evaluate(h1, WED_NOON), { state: 'open', until: 1320, uncertain: false }, 'Wed noon open until 22:00');
  eq(evaluate(h1, SAT_LATE), { state: 'open', until: 1560, uncertain: false }, 'Sat 23:30 open past midnight');
  eq(evaluate(h1, SUN_1AM), { state: 'open', until: 120, uncertain: false }, 'Sun 01:00 still open from Saturday');
  eq(evaluate(h1, SUN_NOON).state, 'closed', 'Sun noon closed');
  ok(opensAfter(h1, '23:00'), 'opens after 23:00 on Saturday');
  ok(!opensAfter(parseOpeningHours('Mo-Su 09:00-18:00'), '23:00'), 'day place is not late night');
  ok(opensBefore(parseOpeningHours('Mo-Fr 07:00-19:30; Sa 08:30-19:30; Su,PH off'), '08:30'), 'bakery opens before 08:30');
  eq(evaluate(parseOpeningHours('24/7'), SUN_1AM).state, 'open', '24/7 always open');
  const h2 = parseOpeningHours('Mo-Th 08:00-01:00, Fr 08:00-03:00, Sa 08:00-05:00, Su,PH 09:00-24:00');
  ok(h2 && h2.length === 4, 'comma-separated day rules split');
  eq(evaluate(h2, FRI_2AM).state, 'closed', 'Fri 02:00: Thursday ended 01:00');
  eq(evaluate(h2, new Date(2026, 9, 31, 2, 0)).state, 'open', 'Sat 02:00: Friday runs to 03:00');
  const h3 = parseOpeningHours('Tu-Fr 10:00+; Sa 11:30+');
  eq(evaluate(h3, TUE_NOON).state, 'open', 'open-ended span counts as open');
  ok(evaluate(h3, TUE_NOON).uncertain, 'open-ended span is flagged uncertain');
  ok(opensAfter(h3, '23:00'), 'open-ended counts as late');
  const season = parseOpeningHours('Jan-Mar off; Apr-Dec Mo-Su 10:00-18:00');
  eq(evaluate(season, new Date(2026, 1, 11, 12, 0)).state, 'closed', 'season: shut in February');
  eq(evaluate(season, new Date(2026, 6, 15, 12, 0)).state, 'open', 'season: open in July');
  eq(evaluate(parseOpeningHours('Mo-Su 11:00-19:00; Jun-Sep Mo-Su 11:00+'), new Date(2026, 6, 15, 21, 0)).state, 'open', 'a summer rule overrides the year-round one');
  eq(evaluate(parseOpeningHours('Mar-Nov: Mo-Fr 12:00-18:00+; Mar-Nov: Sa off'), new Date(2026, 0, 14, 13, 0)).state, 'unknown', 'outside every season → unknown');
  eq(parseOpeningHours('Apr 30-Sep 30 Mo-Sa 18:00-24:00'), null, 'dates inside a month → unknown, not a guess');
  eq(parseOpeningHours('Tu 11:30-19:00; Su[2] 10:00-13:00'), null, 'nth weekday → unknown');
  eq(evaluate(parseOpeningHours('Mo - Fr 07:00-19:00; Sa 07:00-18:00'), WED_NOON).state, 'open', 'spaces around the day dash');
  eq(evaluate(parseOpeningHours('Mo–Fr: 07:00 – 19:00'), WED_NOON).state, 'open', 'en dashes and a colon after the days');
  eq(evaluate(parseOpeningHours('24/7 closed'), WED_NOON).state, 'closed', '24/7 closed');
  ok(!opensAfter(parseOpeningHours('Mo-Su 09:00-18:00'), '01:00'), 'a day place is not open past 01:00 (the hour after the evening, not before the morning)');
  ok(opensAfter(parseOpeningHours('Mo-Su 18:00-03:00'), '01:00'), 'open until 03:00 is open past 01:00');
  ok(!opensAfter(parseOpeningHours('Mo-Su 12:00-18:00+'), '23:00'), '18:00+ is not late night');
  eq(evaluate(parseOpeningHours('Mo-Su 11:30-14:30,17:30-22:00'), new Date(2026, 10, 11, 15, 0)).opens, 17 * 60 + 30, 'closed between spans says when it opens');
  { // a named zone reads that zone's clock, daylight saving included
    const july = new Date(Date.UTC(2026, 6, 15, 16, 30)), jan = new Date(Date.UTC(2026, 0, 15, 16, 30));
    eq(nowIn('America/Toronto', july).getHours(), 12, 'Toronto in July is UTC−4');
    eq(nowIn('America/Toronto', jan).getHours(), 11, 'Toronto in January is UTC−5');
    eq(nowIn('Asia/Bangkok', july).getHours(), 23, 'Bangkok is UTC+7');
    eq(nowIn('Asia/Kolkata', july).getMinutes(), 0, 'half-hour zones: Kolkata 16:30 UTC is 22:00');
    eq(nowIn('Pacific/Auckland', new Date(Date.UTC(2026, 6, 15, 20, 0))).getDay(), 4, 'the weekday is the place\'s (Thursday in Auckland, Wednesday in UTC)');
    eq(nowIn('Not/AZone', july), null, 'an unknown zone → null (the caller falls back)');
    eq(nowIn(null, july), null, 'no zone → null');
  }
  { // a map far from the phone's zone reads the places' clock
    const noon = new Date(2026, 10, 11, 12, 0);
    const here = -noon.getTimezoneOffset() / 60;
    const far = nowAt((here + 7) * 15, noon);
    eq(Math.round((far - noon) / 3600000), 7, 'seven zones east reads seven hours later');
    eq(nowAt(here * 15 + 10, noon).getTime(), noon.getTime(), 'nearby longitudes keep the phone clock');
  }
  eq(parseOpeningHours('sunrise-sunset'), null, 'sunrise → unknown');
  eq(evaluate(parseOpeningHours('Mo-Su,PH 12:00-23:00+'), WED_NOON).state, 'open', 'PH mixed into a day list is ignored');
  const h4 = parseOpeningHours('Mo-Sa 10:30-20:00; Su,PH off');
  eq(evaluate(h4, SUN_NOON).state, 'closed', '"Su,PH off": Sunday is closed, not all-day open');
  eq(evaluate(h4, WED_NOON), { state: 'open', until: 1200, uncertain: false }, '"Su,PH off" leaves weekdays intact');
  eq(evaluate(parseOpeningHours('Mo-Fr 09:00-18:00; Sa,Su 10:00-14:00'), SUN_NOON).state, 'open', 'day list with times after the comma');
  // A weekday the hours leave out is a closed day, not unknown hours (seen on a phone: "hours?" on a Monday).
  const chuloRaw = 'Tu-Fr 17:30-22:30; Sa 11:30-14:30,17:30-22:30; Su 11:30-14:30,17:30-22:00';
  const chulo = parseOpeningHours(chuloRaw);
  const MON_EVENING = new Date(2026, 10, 16, 21, 5);
  eq(evaluate(chulo, MON_EVENING), { state: 'closed', opens: 17 * 60 + 30, opensDay: 2 }, 'a weekday without a rule is closed and names the next opening (Tue 17:30)');
  eq(evaluate(chulo, new Date(2026, 10, 16, 9, 0)), { state: 'closed', opens: 17 * 60 + 30, opensDay: 2 }, 'the same on that morning');
  eq(evaluate(chulo, new Date(2026, 10, 17, 12, 0)), { state: 'closed', opens: 17 * 60 + 30 }, 'opening later today: no day named');
  eq(evaluate(chulo, new Date(2026, 10, 17, 23, 0)), { state: 'closed', opens: 17 * 60 + 30, opensDay: 3 }, 'after the last span: opens tomorrow');
  eq(evaluate(chulo, new Date(2026, 10, 15, 22, 30)), { state: 'closed', opens: 17 * 60 + 30, opensDay: 2 }, 'Sunday night skips the Monday off');
  eq(evaluate(chulo, new Date(2026, 10, 21, 15, 0)), { state: 'closed', opens: 17 * 60 + 30 }, 'between Saturday spans');
  eq(evaluate(h4, SUN_NOON), { state: 'closed', opens: 10 * 60 + 30, opensDay: 1 }, 'an explicit day off names the next opening too');
  eq(evaluate(parseOpeningHours('Mo-Th 18:00-01:00'), new Date(2026, 9, 30, 0, 30)).state, 'open', 'a day without a rule is still open in the small hours of the night before');
  eq(evaluate(parseOpeningHours('Mo-Th 18:00-01:00'), new Date(2026, 9, 30, 12, 0)), { state: 'closed', opens: 18 * 60, opensDay: 1 }, 'Friday without a rule: closed, opens Monday');
  eq(evaluate(parseOpeningHours('24/7 closed'), WED_NOON), { state: 'closed' }, 'never open: closed with no opening promised');
  eq(evaluate(parseOpeningHours('Apr-Oct Tu-Su 11:00-18:00'), new Date(2026, 6, 13, 12, 0)), { state: 'closed', opens: 11 * 60, opensDay: 2 }, 'in season, the Monday left out is closed');
  eq(evaluate(parseOpeningHours('Apr-Oct Tu-Su 11:00-18:00'), new Date(2026, 0, 13, 12, 0)).state, 'unknown', 'out of season stays unknown');
  const label = (hours, now) => hoursLabel({ hours: evaluate(hours, now), place: { hoursRaw: chuloRaw } })?.textContent;
  eq(label(chulo, MON_EVENING), 'closed · opens Tue 17:30', 'row label on the closed day');
  eq(label(chulo, new Date(2026, 10, 17, 12, 0)), 'closed · opens 17:30', 'row label when it opens later today is unchanged');
  eq(label(null, MON_EVENING), 'hours?', 'hours that cannot be read still say "hours?"');
  const st = hoursStaleness({ 'check_date:opening_hours': '2026-09-01' }, '2020-01-01T00:00:00Z', WED_NOON);
  ok(!st.stale && st.ageMonths < 3, 'recent check_date beats old timestamp');
  ok(hoursStaleness({}, '2022-01-01T00:00:00Z', WED_NOON).stale, 'four-year-old element is stale');

  section('knowledge');
  const K = await Knowledge.load('/web/data/');
  ok(K.cuisines.size > 150, `${K.cuisines.size} cuisines loaded`);
  ok(K.dishes.size > 300, `${K.dishes.size} dishes loaded`);
  ok(K.aliasToCuisine.get('vietnamese')?.has('vietnamese'), 'alias → cuisine');
  ok(K.aliasToCuisine.get('vietnamesisch')?.has('vietnamese'), 'German alias → cuisine');
  ok(K.cuisinesForOsmValue('coffee_shop').has('coffee_shop'), 'osm value → cuisine');
  ok(K.descendants('italian').has('neapolitan') && K.descendants('italian').has('pizza'), 'descendants of italian');
  ok(K.ancestors('pho').has('vietnamese'), 'ancestors of pho');
  const lex = K.tokensInName('Trattoria da Enzo');
  ok(lex.some((h) => h.entry.token === 'trattoria' && h.entry.implies['cuisine:italian']), 'trattoria in a name implies Italian');
  ok(K.tokensInName('Ratskeller Leipzig').some((h) => h.entry.token === 'ratskeller'), 'ratskeller recognised');
  ok(K.dishesInName('Phở Hà Nội').some((h) => h.dish.id === 'pho_dish'), 'pho found in a Vietnamese name');
  ok(K.dishesInName('老王饺子馆').some((h) => h.dish.id === 'jiaozi'), 'jiaozi found inside a CJK name without spaces');
  ok(K.tokensInName('東京ラーメン').some((h) => h.entry.implies['cuisine:ramen']), 'ramen in katakana recognised');
  const localDE = K.localCuisines(['DE', 'DE-SN']);
  ok(localDE.has('german') && localDE.has('saxon') && localDE.has('sausage'), 'local to Saxony: german, saxon, and children like sausage');
  ok(!localDE.has('bavarian') && !localDE.has('vietnamese'), 'Bavarian and Vietnamese are not local to Saxony');
  const localPE = K.localCuisines(['PE']);
  ok(localPE.has('peruvian') && localPE.has('chifa') && localPE.has('nikkei'), 'Peru: peruvian, chifa, nikkei are local');
  ok(K.localCuisines(['TH', 'TH-40']).has('isan'), 'Khon Kaen: Isan is local');
  ok(K.localCuisines(['IT-72']).has('neapolitan'), 'Campania: Neapolitan is local');
  ok(K.localCuisines(['MX', 'MX-OAX']).has('oaxacan') && K.localCuisines(['MX', 'MX-OAX']).has('mexican') && !K.localCuisines(['MX', 'MX-OAX']).has('yucatecan'), 'Oaxaca: oaxacan and mexican local, yucatecan not');

  section('geography');
  eq(K.lineage('asian', 'isan'), ['asian', 'southeast_asian', 'thai', 'isan'], 'Asian ⊃ Southeast Asian ⊃ Thai ⊃ Isan');
  ok(K.lineage('isan', 'thai') === null, 'lineage only runs downward');
  eq(K.breadcrumb('southeast_asian', 'isan'), 'Southeast Asian › Thai › Isan', 'breadcrumb reads broad to narrow');
  ok(K.descendants('asian').has('isan') && K.descendants('asian').has('sichuan') && K.descendants('asian').has('kerala'), 'Asian reaches Isan, Sichuan and Kerala');
  ok(K.cuisinesForOsmValue('asian').has('asian'), 'cuisine=asian is the Asian root, not East Asian');
  const localNA = K.localCuisines(['IT', 'IT-72']);
  ok(localNA.get('neapolitan') === 'IT-72' && localNA.get('italian') === 'IT' && localNA.get('pizza') === 'IT', 'local cuisines remember the code that made them local');
  ok(K.localCuisines(['TH', 'TH-37']).has('isan'), 'Amnat Charoen (TH-37) is Isan');
  const geoPlace = (id, name, cuisine) => placeFromOsm({ type: 'node', id, lat: 16.43, lon: 102.83, tags: { amenity: 'restaurant', name, cuisine } });
  const geoPlaces = [geoPlace(1, 'Baan Lao Khrua', 'isan'), geoPlace(2, 'Krua Thai', 'thai'), geoPlace(3, 'Asia Garden', 'asian'), geoPlace(4, 'Trattoria', 'italian')];
  const geoCtx = { knowledge: K, now: WED_NOON, center: { lat: 16.43, lon: 102.83 }, localCuisines: K.localCuisines(['TH', 'TH-40']), areaName: 'Thailand', areaNames: { TH: 'Thailand', 'TH-40': 'Khon Kaen' }, googleRanks: new Map(), googleQuery: '' };
  const gq = (text) => searchPlaces(geoPlaces, parseQuery(text, K).chips, DEFAULT_FILTERS, 'evidence', geoCtx);
  const asianHits = gq('asian');
  ok(asianHits.some((r) => r.place.name === 'Baan Lao Khrua' && r.evidence.some((e) => e.text === 'cuisine=isan (Asian › Southeast Asian › Thai › Isan)')), 'searching Asian finds an Isan place and says where Isan sits');
  ok(!asianHits.some((r) => r.place.name === 'Trattoria'), 'searching Asian does not find Italian');
  const isanHits = gq('isan');
  const kruaThai = isanHits.find((r) => r.place.name === 'Krua Thai');
  const asiaGarden = isanHits.find((r) => r.place.name === 'Asia Garden');
  ok(kruaThai?.evidence.some((e) => /^cuisine=thai/.test(e.text)), 'a Thai place counts for Isan (Thai is one step up)');
  ok(asiaGarden?.evidence.some((e) => e.text === 'cuisine=asian (says only Asian — could be Isan)'), 'a broader tag says it could be what was searched');
  ok(kruaThai?.tier === TIER.POSSIBLE && asiaGarden?.tier === TIER.POSSIBLE && isanHits.indexOf(kruaThai) < isanHits.indexOf(asiaGarden), 'Thai (one step up) and Asian (three) are both possible, the nearer first');
  ok(isanHits[0].place.name === 'Baan Lao Khrua', 'the Isan place leads an Isan search');
  const tagW = (r) => r.evidence.find((e) => /^cuisine=/.test(e.text))?.weight || 0;
  ok(kruaThai && asiaGarden && tagW(kruaThai) > tagW(asiaGarden), 'one step up counts for more than three steps up');
  const localHit = gq('local food').find((r) => r.place.name === 'Baan Lao Khrua');
  ok(localHit?.evidence.some((e) => e.text === 'Isan is local here (Khon Kaen)'), 'local food names the narrowest area that matched');

  // Jim's own examples (2026-10-30): African ⊃ West African ⊃ Nigerian ⊃ Cross River.
  eq(K.lineage('african', 'efik_ibibio'), ['african', 'west_african', 'nigerian', 'efik_ibibio'], 'African ⊃ West African ⊃ Nigerian ⊃ Efik-Ibibio (Cross River)');
  ok(K.localCuisines(['NG', 'NG-CR']).get('efik_ibibio') === 'NG-CR' && !K.localCuisines(['NG', 'NG-LA']).has('efik_ibibio'), 'Efik-Ibibio is local in Cross River, not in Lagos');
  ok(parseQuery('cross river', K).chips[0]?.ref === 'efik_ibibio' || parseQuery('cross river', K).chips.some((c) => c.ref === 'efik_ibibio' && c.weight === 1), 'typing Cross River finds Efik-Ibibio');
  ok(K.tokensInName('Calabar Kitchen').some((h) => h.entry.implies['cuisine:efik_ibibio']), 'Calabar in a name points to Efik-Ibibio');
  ok(parseQuery('isaan', K).chips.some((c) => c.ref === 'isan' && c.weight === 1), 'Isaan spelled either way');
  ok(K.localCuisines(['GB', 'GB-ENG', 'GB-CON']).get('cornish') === 'GB-CON', 'a county-level code (Cornwall) works: every subdivision level counts');
  ok(!K.ancestors('noodle').size && !K.ancestors('dumpling').size, 'noodles and dumplings are worldwide, not East Asian');
  ok(!parseQuery('pierogi', K).chips.some((c) => c.ref === 'east_asian'), 'pierogi does not drag in East Asian');
  const efikPlaces = [placeFromOsm({ type: 'node', id: 11, lat: 4.95, lon: 8.32, tags: { amenity: 'restaurant', name: 'Mama Calabar', cuisine: 'efik' } })];
  const efikHit = searchPlaces(efikPlaces, parseQuery('african', K).chips, DEFAULT_FILTERS, 'evidence', { ...geoCtx, localCuisines: K.localCuisines(['NG', 'NG-CR']) });
  ok(efikHit[0]?.evidence.some((e) => e.text === 'cuisine=efik (African › West African › Nigerian › Efik-Ibibio)'), 'searching African finds a Calabar place and shows the whole trail');

  const falafel = [placeFromOsm({ type: 'node', id: 12, lat: 51.34, lon: 12.37, tags: { amenity: 'fast_food', name: 'Falafel' } })];
  const fq = (text) => searchPlaces(falafel, parseQuery(text, K).chips, DEFAULT_FILTERS, 'evidence', geoCtx);
  ok(fq('middle eastern').length === 1 && fq('egyptian').length === 1, 'falafel in a name counts for Middle Eastern and for Egyptian');
  ok(fq('african').every((r) => !r.direct), 'falafel (mainly Levantine) does not make a place an African answer — at most possible, through Egyptian');

  ok(parseQuery('pizza', K).chips.find((c) => c.ref === 'pizza' && c.type === 'cuisine')?.origin === 'typed', 'typed pizza stays typed though the pizza dish suggested it first');
  const rel = searchPlaces([placeFromOsm({ type: 'node', id: 21, lat: 51.34, lon: 12.37, tags: { amenity: 'restaurant', name: 'Sushi Circle' } })], parseQuery('korean', K).chips, DEFAULT_FILTERS, 'evidence', geoCtx);
  ok(rel.length === 1 && rel[0].direct === false, 'a sushi place is related to "korean", not an answer');
  const ans = searchPlaces([placeFromOsm({ type: 'node', id: 22, lat: 51.34, lon: 12.37, tags: { amenity: 'restaurant', name: 'Pizzeria Rizzi' } })], parseQuery('pizza', K).chips, DEFAULT_FILTERS, 'evidence', geoCtx);
  ok(ans[0]?.direct === true, 'a pizzeria is an answer to "pizza"');
  const choc = searchPlaces([placeFromOsm({ type: 'node', id: 23, lat: 51.34, lon: 12.37, tags: { shop: 'confectionery', name: 'Goethe Chocolaterie' } })], parseQuery('late', K).chips, DEFAULT_FILTERS, 'evidence', geoCtx);
  ok(!choc.some((r) => r.evidence.some((e) => /name contains/.test(e.text))), '"late" is not found inside "Chocolaterie"');

  const nap = searchPlaces([placeFromOsm({ type: 'node', id: 24, lat: 51.34, lon: 12.37, tags: { amenity: 'restaurant', name: '60 seconds to napoli' } })], parseQuery('pizza', K).chips, DEFAULT_FILTERS, 'evidence', geoCtx);
  ok(nap[0]?.direct === true, '"napoli" in a name answers "pizza" even when its badge comes from the Neapolitan suggestion');

  // Jim, 2026-10-30: "korean" missed Korean places and listed sushi before generic Asian.
  // A place that says only something broader is possible, between answers and related;
  // misses are worse than odd inclusions.
  section('possible: broader places and names');
  const kp = (id, name, cuisine, extra = {}) => placeFromOsm({ type: 'node', id, lat: 51.34, lon: 12.37, tags: { amenity: 'restaurant', name, ...(cuisine ? { cuisine } : {}), ...extra } });
  const de = { ...geoCtx, localCuisines: K.localCuisines(['DE', 'DE-SN']) };
  const kq = (places, text, c = de) => searchPlaces(places, parseQuery(text, K).chips, DEFAULT_FILTERS, 'evidence', c);
  const mixed = [kp(31, 'Sushi Circle', 'japanese'), kp(32, 'Asia Bistro', 'asian'), kp(33, 'Seoul Trip', 'korean'), kp(34, 'asiagourmet', 'asian;sushi'), kp(35, 'Wok Inn', 'east_asian')];
  const kr = kq(mixed, 'korean');
  eq(kr.map((r) => r.place.name), ['Seoul Trip', 'Wok Inn', 'Asia Bistro', 'asiagourmet', 'Sushi Circle'], 'korean: Korean, then East Asian, then Asian, then Asian-with-sushi, then sushi');
  eq(kr.map((r) => r.tier), [TIER.ANSWER, TIER.POSSIBLE, TIER.POSSIBLE, TIER.POSSIBLE_OTHER, TIER.RELATED], 'korean: answer, possible ×2, possible but pointing elsewhere, related');
  ok(kr[2].evidence.some((e) => e.text === 'cuisine=asian (says only Asian — could be Korean)'), 'an Asian place says it could be Korean');
  const untagged = kq([kp(36, 'Asia Bistro & Supermarkt')], 'korean');
  ok(untagged[0]?.tier === TIER.POSSIBLE, '"Asia" in an untagged name is possible for korean (map-tile places have no cuisine)');
  ok(kq([kp(37, 'Koreanisches Restaurant Arirang')], 'korean')[0]?.direct, '"Koreanisches" (inflected) answers korean');
  ok(kq([kp(38, 'Asiatische Küche')], 'thai')[0]?.tier === TIER.POSSIBLE, '"Asiatische" (inflected alias) is possible for thai');
  ok(kq([kp(39, '서울식당')], 'korean')[0]?.evidence.some((e) => e.text === 'name written in Hangul → Korean'), 'a Hangul name answers korean');
  ok(!kq([kp(40, '피자헛', 'pizza')], 'korean', { ...geoCtx, localCuisines: K.localCuisines(['KR']) }).length, 'in Korea a Hangul name says nothing about the food');
  ok(!kq([kp(41, 'Long Food', 'vietnamese', { 'name:ja': 'ロング・フード' })], 'japanese').some((r) => r.evidence.some((e) => /written in/.test(e.text))), 'a katakana name:ja (a transliteration) is not Japanese evidence');
  ok(kq([kp(42, 'ZCHẢCÁ', 'asian')], 'vietnamese')[0]?.direct, 'Vietnamese letters in a name answer vietnamese');
  ok(kq([kp(43, 'R10', 'asian, mediterranean')], 'korean')[0]?.tier === TIER.POSSIBLE, 'a comma-separated cuisine tag is read like a semicolon one');
  ok(kq([kp(44, 'Han', 'koreanisch')], 'korean')[0]?.direct, 'cuisine=koreanisch (a mapper\'s own word) answers korean');
  const bib = kq(mixed, 'bibimbap');
  ok(bib[0]?.place.name === 'Seoul Trip' && bib[0].tier === TIER.POSSIBLE, 'bibimbap: a Korean place probably has it');
  ok(bib.find((r) => r.place.name === 'Asia Bistro')?.tier === TIER.POSSIBLE && bib.findIndex((r) => r.place.name === 'Asia Bistro') > 0, 'bibimbap: an Asian place is possible too, after the Korean one');
  const sushi = kq(mixed, 'sushi');
  ok(sushi.findIndex((r) => r.place.name === 'Sushi Circle') < sushi.findIndex((r) => r.place.name === 'Asia Bistro'), 'sushi: a Japanese place before an Asian one');
  ok(!sushi.some((r) => r.evidence.some((e) => /could be Korean/.test(e.text))), 'sushi: no badge guesses Korean');
  ok(kq([kp(45, 'Hot Dog King', 'american')], 'korean').length <= 1, 'faint links stay at most related, never dropped by design');
  const pt = parseTerms('korean, asia bistro', K);
  const multi = searchPlaces(mixed, pt.chips, DEFAULT_FILTERS, 'evidence', { ...de, terms: pt.terms, match: 'all' });
  ok(multi.some((r) => r.place.name === 'Asia Bistro'), 'several terms: a possible place meets the term it is possible for');

  // The lessons hold for every cuisine, not just the one first tried (Jim, 2026-10-30):
  // a sweep over the whole graph and every dish, each a place with nothing but that fact.
  section('possible: the whole graph');
  let gid = 1000;
  const gp = (name, tags = {}, kind = 'restaurant') => placeFromOsm({ type: 'node', id: ++gid, lat: 51.34, lon: 12.37, tags: { amenity: kind, name, ...tags } });
  const tierFor = (place, text) => kq([place], text)[0]?.tier ?? 9;
  const sweep = { label: [], tagged: [], parent: [], child: [], alias: [], dish: [], dishSearch: [] };
  for (const c of K.cuisines.values()) {
    const ov = c.osm_values[0];
    if (tierFor(gp(`${c.label} Kitchen`), c.label) !== TIER.ANSWER) sweep.label.push(c.label);
    for (const kind of ['cafe', 'fast_food', 'bar']) if (ov && tierFor(gp('X', { cuisine: ov }, kind), c.label) !== TIER.ANSWER) { sweep.tagged.push(`${c.label}/${kind}`); break; }
    for (const p of c.parents) {
      const pc = K.cuisine(p);
      if (!pc?.osm_values[0]) continue;
      if (tierFor(gp('X', { cuisine: pc.osm_values[0] }), c.label) > TIER.POSSIBLE_OTHER) sweep.parent.push(`${pc.label}→${c.label}`);
      if (ov && tierFor(gp('X', { cuisine: ov }), pc.label) !== TIER.ANSWER) sweep.child.push(`${c.label}→${pc.label}`);
    }
    for (const al of c.aliases) {
      if (!/^[\p{L} '-]+$/u.test(al) || al.length < 4) continue;
      // Words the lexicon defines keep its meaning (bistro barely means French, a Berliner is from Berlin).
      const n = normalize(al);
      if (K.wordTokens.has(n) || K.prefixTokens.some(({ norm }) => n.startsWith(norm))) continue;
      if (tierFor(gp(`${al} House`), c.label) > TIER.POSSIBLE_OTHER) sweep.alias.push(`${al}→${c.label}`);
    }
  }
  for (const d of K.dishes.values()) {
    const name = d.names.find((x) => /^[a-z ]+$/i.test(x.text))?.text;
    const main = K.cuisine(Object.entries(d.cuisines).sort((x, y) => y[1] - x[1])[0][0]);
    if (!name || !main) continue;
    if (tierFor(gp(`${name} Bar`), main.label) > TIER.POSSIBLE_OTHER) sweep.dish.push(`${name}→${main.label}`);
    if (main.osm_values[0] && tierFor(gp('X', { cuisine: main.osm_values[0] }), name) > TIER.POSSIBLE_OTHER) sweep.dishSearch.push(`${main.label}→${name}`);
  }
  eq(sweep.label, [], 'every cuisine\'s name in a place name answers it');
  eq(sweep.tagged, [], 'every cuisine tag answers it, whatever the kind of place');
  eq(sweep.parent, [], 'every broader tag makes a place possible for what it takes in');
  eq(sweep.child, [], 'every narrower tag answers the broader search');
  eq(sweep.alias, [], 'every other name of a cuisine in a place name makes it at least possible');
  eq(sweep.dish, [], 'every dish in a place name makes it at least possible for the dish\'s cuisine');
  eq(sweep.dishSearch, [], 'every dish search reaches places of the dish\'s main cuisine');
  // Beyond Asia: the same tiers on other maps.
  ok(tierFor(gp('Bella Italia', { cuisine: 'italian' }), 'pasta') === TIER.POSSIBLE, 'pasta: an Italian place could be');
  ok(tierFor(gp('Enchilada', { cuisine: 'mexican' }), 'tacos') === TIER.POSSIBLE, 'tacos: a Mexican place could be');
  ok(tierFor(gp('Zills Tunnel', { cuisine: 'german' }), 'saxon') === TIER.POSSIBLE, 'saxon: a German place could be');
  ok(tierFor(gp('Taverna', { cuisine: 'mediterranean' }), 'greek') <= TIER.POSSIBLE_OTHER, 'greek: a Mediterranean place could be');
  ok(tierFor(gp('Cucina Siciliana'), 'sicilian') === TIER.ANSWER, '"Siciliana" (inflected) answers sicilian');
  ok(tierFor(gp('საქართველო'), 'georgian') === TIER.ANSWER, 'a Georgian-script name answers georgian');
  ok(tierFor(gp('ቡና ቤት'), 'ethiopian') === TIER.ANSWER, 'an Ethiopic name answers ethiopian');
  ok(tierFor(gp('Café Madrid', { cuisine: 'spanish' }, 'cafe'), 'tapas') === TIER.POSSIBLE, 'tapas: a Spanish café could be');
  // Jim's own Leipzig examples, even with no cuisine tag (as map tiles give them).
  for (const [name, kind] of [['and Seoul', 'restaurant'], ['Yiyi\'s Cafe and Korean Kitchen', 'cafe'], ['Mmaah Korean Fried Chicken', 'fast_food'], ['Seoul Trip', 'restaurant']]) ok(tierFor(gp(name, {}, kind), 'korean') === TIER.ANSWER, `untagged "${name}" answers korean`);

  section('parseQuery');
  const pq = parseQuery('pho', K);
  ok(pq.chips.some((c) => c.type === 'cuisine' && c.ref === 'pho' && c.weight === 1), 'pho → Phở cuisine chip (the same-named dish chip folds into it)');
  ok(!pq.chips.some((c) => c.type === 'dish' && c.ref === 'pho_dish'), 'no duplicate-looking dish chip beside the Phở cuisine chip');
  ok(parseQuery('bún chả', K).chips.some((c) => c.type === 'dish' && c.ref === 'bun_cha'), 'a dish with no cuisine of the same name keeps its dish chip');
  ok(pq.chips.some((c) => c.type === 'cuisine' && c.ref === 'vietnamese' && c.weight === 1), 'pho → Vietnamese ●●●');
  ok(pq.chips.some((c) => c.type === 'attr' && c.ref === 'noodle'), 'pho → noodle attr chip');
  ok(pq.chips.some((c) => c.type === 'cuisine' && c.ref === 'thai' && c.weight < 0.5), 'pho → Thai as a weak neighbour');
  ok(pq.chips.some((c) => c.type === 'text'), 'raw text chip always present');
  eq(pq.unknown, [], 'pho fully understood');
  const pq2 = parseQuery('dumplings', K);
  ok(pq2.chips.some((c) => c.ref === 'dumpling' && c.weight === 1), 'dumplings → dumpling cuisine');
  ok(pq2.chips.some((c) => c.ref === 'dim_sum') && pq2.chips.some((c) => c.ref === 'chinese'), 'dumplings fan out to dim sum and Chinese');
  const pq3 = parseQuery('late night pizza', K);
  ok(pq3.chips.some((c) => c.type === 'vibe' && c.ref === 'late_night'), 'late night → vibe chip');
  ok(pq3.chips.some((c) => c.type === 'cuisine' && c.ref === 'pizza'), 'pizza → cuisine chip');
  const pq4 = parseQuery('xyzzyq', K);
  eq(pq4.unknown, ['xyzzyq'], 'unknown term reported');
  ok(pq4.chips.length === 1 && pq4.chips[0].type === 'text', 'unknown term leaves only the text chip');
  const pq5 = parseQuery('饺子', K);
  ok(pq5.chips.some((c) => c.ref === 'jiaozi') && pq5.chips.some((c) => c.ref === 'dumpling'), 'CJK query → jiaozi and dumpling');
  const pq6 = parseQuery('trattoria', K);
  ok(pq6.chips.some((c) => c.ref === 'italian'), 'typed lexicon word implies Italian');
  const pq7 = parseQuery('günstig vegan', K);
  ok(pq7.chips.some((c) => c.ref === 'cheap_eats') && pq7.chips.some((c) => c.ref === 'vegan'), 'German vibe word + vegan');
  const overridden = applyChipOverrides(pq.chips, { 'cuisine:thai': 0, 'cuisine:vietnamese': 0.55 });
  ok(!overridden.some((c) => c.ref === 'thai'), 'override 0 removes a chip');
  ok(overridden.find((c) => c.ref === 'vietnamese').weight === 0.55, 'override changes a weight');

  section('search over Leipzig fixture');
  const fx = await (await fetch('/tests/fixtures/leipzig-overpass.json')).json();
  const places = fx.elements.map(placeFromOsm).filter(Boolean);
  ok(places.length > 250, `${places.length} places built from ${fx.elements.length} elements`);
  const center = { lat: 51.34, lon: 12.375 };
  const ctx = { knowledge: K, now: WED_NOON, center, localCuisines: K.localCuisines(['DE', 'DE-SN']), areaName: 'Sachsen', googleRanks: new Map(), googleQuery: '' };
  const q = (text, filters = {}, sort = 'evidence') => searchPlaces(places, applyChipOverrides(parseQuery(text, K).chips, {}), { ...DEFAULT_FILTERS, ...filters }, sort, ctx);
  const all = q('');
  eq(all.length, places.length, 'empty query returns everything');
  ok(all.every((r) => r.evidence.length === 0), 'empty query carries no evidence');
  const viet = q('vietnamese');
  ok(viet.length > 0 && viet[0].evidence.some((e) => e.source === SOURCES.OSM && /cuisine=vietnamese/.test(e.text)), `vietnamese: top is OSM-tagged (${viet[0]?.place.name})`);
  ok(viet.some((r) => r.place.name === 'Hanoi Cuisine'), 'Hanoi Cuisine appears');
  const pizza = q('pizza');
  const rizzi = pizza.find((r) => r.place.name === 'Pizzeria Rizzi');
  ok(rizzi, 'Pizzeria Rizzi found for pizza');
  ok(rizzi && rizzi.evidence.some((e) => e.source === SOURCES.OURS && /pizzeria/i.test(e.text)), 'Rizzi has Ours evidence from its name');
  ok(pizza.every((r) => r.score > 0), 'every pizza result has positive score');
  const italianOnly = pizza.filter((r) => r.place.cuisines.includes('italian') && !r.place.cuisines.includes('pizza'));
  ok(italianOnly.length > 0 && italianOnly.every((r) => r.evidence.some((e) => /cuisine=italian/.test(e.text))), 'italian places match pizza via the parent, with the reason shown');
  const indie = q('burger', { independent: true });
  ok(!indie.some((r) => r.place.name === "McDonald's" || r.place.name === 'Burger King'), 'independent filter hides chains');
  ok(q('burger').some((r) => r.place.brand), 'without the filter chains are present');
  const late = q('late night');
  ok(late.length > 0 && late[0].evidence.some((e) => /open past/.test(e.text)), `late night: top evidence is hours (${late[0]?.place.name})`);
  const openNow = q('', { openNow: true });
  ok(openNow.length > 0 && openNow.length < all.length, `open now filters (${openNow.length} of ${all.length} at Wed noon)`);
  ok(openNow.every((r) => r.hours.state === 'open'), 'open-now results are all open');
  const nearest = q('coffee', {}, 'nearest');
  ok(nearest.length > 1 && nearest.every((r, i) => i === 0 || r.tier !== nearest[i - 1].tier || r.steps !== nearest[i - 1].steps || r.distance >= nearest[i - 1].distance), 'nearest sort is monotonic within each tier');
  ok(nearest.every((r, i) => i === 0 || !r.direct || nearest[i - 1].direct), 'answers come before related places in every sort');
  ok(nearest.some((r) => r.evidence.some((e) => e.source === SOURCES.OSM && /Café|cafe/i.test(e.text))), 'coffee matches cafés by kind');
  const local = q('local food');
  ok(local.length > 0 && local.every((r) => r.evidence.length > 0), `local food: ${local.length} places, each with evidence`);
  ok(local.filter((r) => r.evidence.some((e) => /local here|regional/.test(e.text))).length >= local.length / 2, 'most local-food results rest on cuisine evidence, not just names');
  ok(local[0].evidence.some((e) => /local here|regional/.test(e.text)), `top local-food result rests on cuisine (${local[0]?.place.name})`);
  ok(local.some((r) => r.place.cuisines.includes('regional')), 'cuisine=regional counts as local');
  const veg = q('', { diets: ['vegan'] });
  ok(veg.length > 0 && veg.every((r) => r.place.diet.vegan === 'yes' || r.place.diet.vegan === 'only' || r.place.cuisines.includes('vegan')), 'vegan filter reads diet:vegan');
  const kinds = q('', { kinds: ['bakery'] });
  ok(kinds.length > 0 && kinds.every((r) => r.place.kind === 'bakery'), 'kind filter');
  const ranked = searchPlaces(places, parseQuery('pizza', K).chips, DEFAULT_FILTERS, 'google', { ...ctx, googleRanks: new Map([[rizzi.place.key, 2]]), googleQuery: 'pizza' });
  ok(ranked[0].place.key === rizzi.place.key && ranked[0].evidence.some((e) => e.source === SOURCES.GOOGLE && /Google #2/.test(e.text)), 'Google rank becomes evidence and sorts first in Google mode');

  section('dishes and their families (found in Toronto)');
  {
    const tp = (id, name, tags = {}) => placeFromOsm({ type: 'node', id, lat: 43.65, lon: -79.38, tags: { amenity: 'restaurant', name, ...tags } });
    const city = [
      tp(901, 'Poutine House'), tp(902, 'Butter Tart Bakery'), tp(903, 'Momofuku', { cuisine: 'noodle;ramen' }), tp(904, 'Delhi Momos'),
      tp(905, 'Banh Mi Boys'), tp(906, 'Corner Sandwich Co', { cuisine: 'sandwich' }), tp(907, 'Shawarma Royal', { cuisine: 'shawarma' }),
      tp(908, 'Grill Stop', { cuisine: 'kebab' }), tp(909, 'Jerk King'), tp(910, 'Golden Patty'), tp(911, 'Phoenix Diner'), tp(912, 'Pho 369'),
      tp(913, 'Vegane Fleischerei'), tp(914, 'Burgermeister'), tp(915, 'Kothur Indian Cuisine', { cuisine: 'indian' }), tp(916, 'Sandwich Stop', { cuisine: 'banh_mi' }),
    ];
    const tctx = { ...ctx, center: { lat: 43.65, lon: -79.38 }, localCuisines: new Map(), areaNames: {} };
    const find = (text) => { const r = searchPlaces(city, parseQuery(text, K).chips, DEFAULT_FILTERS, 'evidence', tctx); return (name) => r.find((x) => x.place.name === name); };
    let f = find('butter tart');
    ok(f('Butter Tart Bakery')?.tier === TIER.ANSWER, 'butter tart: the place named for it answers');
    ok(f('Poutine House') && f('Poutine House').tier !== TIER.ANSWER, `butter tart: a poutine place (same dish family) could have it, it does not answer (tier ${f('Poutine House')?.tier})`);
    f = find('momo');
    ok(f('Delhi Momos')?.tier === TIER.ANSWER, 'momo: "Momos" in a name answers');
    ok(!f('Momofuku') || f('Momofuku').tier !== TIER.ANSWER, 'momo: Momofuku is not a momo place');
    f = find('banh mi');
    ok(f('Banh Mi Boys')?.tier === TIER.ANSWER, 'banh mi: the name answers');
    ok(f('Sandwich Stop')?.tier === TIER.ANSWER, 'banh mi: cuisine=banh_mi answers, whatever the name');
    ok(f('Corner Sandwich Co') && f('Corner Sandwich Co').tier !== TIER.ANSWER, 'banh mi: a sandwich shop could have it, it does not answer');
    f = find('shawarma');
    ok(f('Shawarma Royal')?.tier === TIER.ANSWER, 'shawarma: name and tag answer');
    ok(f('Grill Stop')?.tier === TIER.ANSWER, 'shawarma: a kebab place answers (shawarma is another word for Kebab)');
    f = find('döner');
    ok(f('Grill Stop')?.tier === TIER.ANSWER, 'döner: a kebab place answers — the alias means the cuisine');
    f = find('jerk');
    ok(f('Jerk King')?.tier === TIER.ANSWER, 'jerk: the name answers');
    ok(parseQuery('jerk', K).chips.find((c) => c.key === 'cuisine:jamaican')?.origin === 'typed', 'jerk means Jamaican: its places answer');
    ok(parseQuery('momo', K).chips.find((c) => c.key === 'cuisine:dumpling')?.origin !== 'typed', 'momo under the Dumplings umbrella asks for the dish');
    f = find('patty');
    ok(f('Golden Patty')?.tier === TIER.ANSWER && f('Jerk King') && f('Jerk King').tier !== TIER.ANSWER, 'patty: the patty shop answers, the jerk place could have it');
    f = find('pho');
    ok(f('Pho 369')?.tier === TIER.ANSWER && !f('Phoenix Diner'), 'pho: not in "Phoenix"');
    ok(find('vegan')('Vegane Fleischerei') && find('burger')('Burgermeister'), 'an ending or a compound still counts ("Vegane", "Burgermeister")');
    ok((() => { const r = searchPlaces([tp(920, 'Dal Moro’s Fresh Pasta To Go', { amenity: 'fast_food' })], parseQuery('momo', K).chips, DEFAULT_FILTERS, 'evidence', tctx); return !r.length || r[0].tier !== TIER.ANSWER; })(), 'momo: "Dal" in an Italian name is not Nepalese lentils');
    const kothu = parseQuery('kothu', K);
    ok(kothu.chips.some((c) => c.type === 'dish') && !kothu.unknown.includes('kothu'), `one word of a dish name finds the dish: ${kothu.chips.filter((c) => c.type === 'dish').map((c) => c.label).join(', ')}`);
    ok(parseQuery('peameal', K).chips.some((c) => c.type === 'dish'), 'peameal → peameal bacon');
    ok(parseQuery('pizza', K).chips.find((c) => c.key === 'cuisine:pizza')?.origin === 'typed', 'a cuisine\'s own name stays the cuisine (pizza)');
    ok(parseQuery('späti', K).chips.every((c) => c.type === 'kind' || c.type === 'text'), `späti is a shop, not a dish: ${parseQuery('späti', K).chips.map((c) => c.key).join(' ')}`);
  }

  section('several terms (boolean search)');
  eq(splitTerms('pizza, late night ,  ,kebab'), ['pizza', 'late night', 'kebab'], 'commas split terms, blanks dropped');
  eq(splitTerms('饺子，拉面、pho'), ['饺子', '拉面', 'pho'], 'CJK commas split too');
  eq(splitTerms('late night pizza'), ['late night pizza'], 'no comma: one term');
  const one = parseTerms('pizza', K);
  eq(one.terms, [{ raw: 'pizza' }], 'one term');
  eq(one.chips.map((c) => c.key), parseQuery('pizza', K).chips.map((c) => c.key), 'one term parses exactly as before');
  const shared = parseTerms('pizza, italian', K).chips.find((c) => c.key === 'cuisine:italian');
  eq(shared?.terms, [0, 1], 'a chip two terms share is one chip serving both');
  const qt = (text, match, filters = {}) => { const p = parseTerms(text, K); return searchPlaces(places, applyChipOverrides(p.chips, {}), { ...DEFAULT_FILTERS, ...filters }, 'evidence', { ...ctx, terms: p.terms, match }); };
  eq(qt('pizza', 'all').map((r) => r.place.key), pizza.map((r) => r.place.key), 'one term: same results, same order as before');
  ok(qt('pizza', 'any').every((r) => r.termsMatched === null), 'one term: no per-term bookkeeping');
  const pizzaKeys = new Set(pizza.map((r) => r.place.key));
  const lateKeys = new Set(late.map((r) => r.place.key));
  const both = qt('pizza, late night', 'all');
  const either = qt('pizza, late night', 'any');
  ok(both.length > 0 && both.length < either.length, `all ⊂ any (${both.length} of ${either.length})`);
  ok(both.every((r) => r.termsMatched.length === 2), 'all: every result matched both terms');
  ok(both.every((r) => pizzaKeys.has(r.place.key) && lateKeys.has(r.place.key)), 'all: each result is in both single-term searches');
  ok(either.every((r) => pizzaKeys.has(r.place.key) || lateKeys.has(r.place.key)), 'any: each result is in one of the single-term searches');
  ok(either.every((r, i) => i === 0 || r.termsMatched.length <= either[i - 1].termsMatched.length), 'any: places matching more terms come first');
  ok(either.some((r) => r.termsMatched.length === 1 && r.termsMatched[0] === 'late night'), 'any: late-night-only places are included');
  const vb = qt('vietnamese, bakery', 'any');
  ok(vb.some((r) => r.place.name === 'Hanoi Cuisine') && vb.some((r) => r.place.kind === 'bakery'), 'any: disjoint terms bring both kinds of place');
  ok(qt('vietnamese, bakery', 'all').length < vb.length / 4, 'all: disjoint terms leave few or none');
  ok(qt('pizza, late night', 'all', { openNow: true }).every((r) => r.hours.state === 'open'), 'filters still apply on top');

  section('places');
  ok(Math.abs(distanceM(51.34, 12.37, 51.35, 12.37) - 1112) < 10, 'haversine ~1.1 km per 0.01° lat');
  eq(kindsCompatible('cafe', ['cafe', 'food'], 'cafe'), 2, 'cafe ↔ cafe compatible');
  eq(kindsCompatible('bakery', ['restaurant'], 'restaurant'), 0, 'bakery ↔ restaurant not compatible');
  eq(kindsCompatible('fast_food', ['restaurant'], 'restaurant'), 1, 'fast_food ↔ restaurant loosely compatible');

  section('google matching');
  ok(nameSimilarity('Pizzeria Rizzi', 'Rizzi') >= 0.5, 'generic words ignored in similarity');
  ok(nameSimilarity('Café Kandler', 'Starbucks') < 0.5, 'different names differ');
  ok(nameSimilarity('Hanoi Cuisine', 'Hanoi Cuisine Restaurant') >= 0.8, 'suffix restaurant ignored');

  section('state');
  const st2 = { query: 'pho', chipOverrides: { 'cuisine:thai': 0, 'cuisine:vietnamese': 0.55 }, view: { lat: 51.34, lon: 12.375, zoom: 15.2 }, filters: { openNow: true, diets: ['vegan'], independent: false, outdoor: false, takeaway: false, localFood: false, kinds: ['cafe'] }, sort: 'nearest', place: 'osm:n123', scroll: 840 };
  const enc = encodeState(st2);
  ok(encodeState({ ...st2, query: 'pizza,late night', match: 'any' }).includes('m=any'), 'match-any is in the URL');
  ok(!encodeState({ ...st2, match: 'all' }).includes('m='), 'match-all (the default) stays out of the URL');
  ok(enc.includes('q=pho') && enc.includes('cuisine:thai=0') && enc.includes('f=open,vegan,k:cafe') && enc.includes('s=nearest') && enc.includes('p=osm:n123'), `state encodes readably: ${enc}`);

  section('overpass tiles');
  const tiles = tilesForBounds({ south: 51.335, west: 12.37, north: 51.345, east: 12.385 });
  ok(tiles.length >= 1 && tiles.length <= 4, `${tiles.length} tiles for a small bbox`);
  const tb = tileBounds(tiles[0].x, tiles[0].y, tiles[0].z);
  ok(tb.north > tb.south && tb.east > tb.west, 'tile bounds oriented');
  const query = buildFoodQuery(tiles.slice(0, 1));
  ok(/out center tags meta/.test(query) && /amenity/.test(query) && /shop/.test(query), 'query asks for food amenities and shops with meta');

  finish();
}

function finish() {
  const summary = `${pass} passed, ${fail} failed`;
  out.push(`\n${summary}`);
  document.getElementById('out').textContent = out.join('\n');
  document.title = `${fail ? 'FAIL' : 'PASS'} ${summary}`;
}

main().catch((e) => { out.push(`\nCRASH ${e.stack || e}`); fail++; finish(); });
