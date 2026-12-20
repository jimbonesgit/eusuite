// Engine tests, run in a real browser (tests/run.html, driven headless by
// tests/run_browser_tests.sh). No test framework: a tiny harness that writes
// results into the page and the document title.

import { Knowledge, normalize } from '../web/src/knowledge.js';
import { parseOpeningHours, evaluate, opensAfter, opensBefore, hoursStaleness, nowAt, nowIn, weekHours, sunTimes, easter, openThrough } from '../web/src/hours.js';
import { placeFromOsm, distanceM, kindsCompatible, mapsHandoff, googleMapsUrl, geoUri } from '../web/src/places.js';
import { parseQuery, parseTerms, splitTerms, applyChipOverrides, searchPlaces, DEFAULT_FILTERS, SOURCES, TIER, nameTyped, nameFit, lettersApart, openRank } from '../web/src/search.js';
import { encodeState, parseState } from '../web/src/state.js';
import { hoursLabel, renderGearMenu, renderPlaceCard, renderLegend, renderRow, renderQuickKinds, renderChips } from '../web/src/ui.js';
import { SearchSession, aroundArea, rigidArea, movedAway, inArea, MIN_REACH_M, MAX_REACH_M, WIDEN } from '../web/src/area.js';
import { DOT, TOP_N, LABEL_TOP_N, LABEL_ALL_ZOOM, rankOf, legendLines, legendKey, crowding, scaledByZoom, DOT_SCALE, FILL, RING, DOT_GROUND, coreColor, CATEGORIES, OTHER_CATEGORIES, CATEGORY_COLOR, categoryOfKind, kindColor, setCategoryGroups, legendCategories, TIERS, tierOf, FETCH_MIN_ZOOM, PLACES_MIN_ZOOM, CITY_LABEL_N, mapPriority, pickTap, TAP_PENALTY, geoFromLabel, fadedInCity } from '../web/src/markers.js';
import { nameSimilarity } from '../web/src/google.js';
import { tilesForBounds, buildFoodQuery, tileBounds, OverpassClient, LiveError, LIVE, tileRects, planRequest, rectBounds, liveMessage, retryAfterSeconds, cleanEndpoints, waitWords, tileKey, lonToX, latToY, wideNameStatement } from '../web/src/overpass.js';
import { closeNames } from '../web/src/names.js';
import { keepArea, keptAreas, removeKept, clearUnkept } from '../web/src/keep.js';
import { CountryGrid, regionLookupUrl, codesFromReverse } from '../web/src/region.js';
import { FoodLayer, HOSTED_LAYER } from '../web/src/foodlayer.js';
import { RouteServices, serviceOn, hasConsent } from '../web/src/route.js';
import { routingTests } from './routing.test.js';
import { generalTests } from './general.test.js';
import { languageTests } from './languages.test.js';
import { transitTests } from './transit.test.js';
import { navTests } from './nav.test.js';
import { realtimeTests } from './realtime.test.js';
import { usabilityTests } from './usability.test.js';
import { layersTests } from './layers.test.js';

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

  section('a place by its name');
  ok(nameTyped(normalize("McDonald's"), normalize('mcdonalds')), 'an apostrophe is not needed');
  ok(nameTyped(normalize("McDonald's"), normalize('mc donalds')), 'nor the name\'s own spacing');
  ok(nameTyped(normalize('Café Madrid'), normalize('cafe madr')), 'the last word may still be being typed');
  ok(nameTyped(normalize('dean&david'), normalize('dean david')), 'a sign\'s ampersand');
  ok(!nameTyped(normalize('Phoenix'), normalize('pho')) && !nameTyped(normalize('Chocolaterie'), normalize('late')), 'never from the middle of a word, never a short word inside a long one');
  ok(!nameTyped(normalize('Café Madrid'), normalize('madrid cafe')), 'the words in their order');
  // What was meant, though it is not what the sign says letter for letter (Jim, 2026-12-20).
  {
    const known = (w) => ['trattoria', 'restaurant', 'pizza', 'kitchen', 'cafe', 'late', 'night'].includes(w);
    const fit = (name, q, extra = []) => { const f = nameFit([normalize(name)], normalize(q), { known, extra: new Set(extra) }); return f && [f.level, f.typo]; };
    eq([fit('Trattoria Belmonte', 'trattoria belmonte'), fit('Trattoria Belmonte', 'trattoria belm'), fit('Café Belmonte', 'belmonte')], [[4, 0], [3, 0], [3, 0]], 'the whole name, then a name that holds what was typed');
    eq([fit('Trattoria Belmonte', 'belmonte restaurant', ['restaurant']), fit('Café Madrid', 'madrid cafe'), fit('Blue Heron', 'blue heron mill lane', ['mill', 'lane'])], [[2, 0], [2, 0], [2, 0]], 'turned round, or with its kind or its street beside it');
    eq([fit('Trattoria Belmonte', 'tratoria belmonte'), fit('Trattoria Belmonte', 'trattoria belmnote'), fit('Copperfield Observatory', 'coperfield observatry'), fit('Blue Heron', 'blueherron')], [[1, 1], [1, 1], [1, 2], [1, 1]], 'a letter left out, two swapped, one in each word, run together');
    eq([fit('Pizza Express', 'pizza restaurant', ['restaurant']), fit('Late Bar', 'late night pizza'), fit('Roma', 'noma'), fit('Willow Kitchen', 'saltmarsh kitchen'), fit('Cafe Lait', 'cate')], [null, null, null, null, null], 'known words stay a search for what they mean; another first letter, or half a name, is not it');
    eq([lettersApart('belmonte', 'belmnote'), lettersApart('abc', 'abc'), lettersApart('blue', 'blues', 1), lettersApart('belmonte', 'quokka')], [1, 0, 1, Infinity], 'letters apart: two swapped count once');
    eq(closeNames('Lepzig', [{ name: 'Leipzig', what: 'City', lat: 51.3, lon: 12.4, zoom: 12, rank: 0.5 }, { name: 'Lima', what: 'City', lat: -12, lon: -77, zoom: 12, rank: 0.6 }]).map((h) => [h.name, h.typo]), [['Leipzig', 1]], 'a town a letter off');
    const st = wideNameStatement([{ w: 'Étienne', loose: false }, { w: 'saltmarsh', loose: true }], '1,2,3,4');
    ok(/^nwr\["name"~"[^"]+",i\]\["name"~"[^"|]*(\([^)]*\)[^"|]*)*\|[^"]+",i\]\(1,2,3,4\);$/.test(st), `further out: every word is asked for, an unknown one by either half — ${st}`);
    const res = [...st.matchAll(/"name"~"([^"]+)"/g)].map((m) => new RegExp(m[1], 'i'));
    ok(res[0].test('Chez Étienne') && res[0].test('etienne') && res[1].test('Saltmarsh') && res[1].test('Saltmarch') && res[1].test('Soltmarsh') && !res[1].test('Seaside'), 'with or without its accents, and with a slip in one half');
    eq([wideNameStatement([{ w: '"](x);', loose: true }], 'b'), wideNameStatement([], 'b')], ['', ''], 'nothing that is not a letter gets into the query');
  }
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
  eq(parseOpeningHours('Tu 11:30-19:00; Su[2] 10:00-13:00 +1 day'), null, 'a weekday with a day offset → unknown, not a guess');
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
  eq(label(null, MON_EVENING), 'hours unknown', 'hours that cannot be read say "hours unknown"');
  const st = hoursStaleness({ 'check_date:opening_hours': '2026-09-01' }, '2020-01-01T00:00:00Z', WED_NOON);
  ok(!st.stale && st.ageMonths < 3, 'recent check_date beats old timestamp');
  ok(hoursStaleness({}, '2022-01-01T00:00:00Z', WED_NOON).stale, 'four-year-old element is stale');

  hoursSpecTests();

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

  await liveTests();
  await routingTests({ ok, eq, section, K });
  await usabilityTests({ ok, eq, section });
  await layersTests({ ok, eq, section });
  await generalTests({ ok, eq, section, K, foodPlaces: places, WED_NOON });
  await languageTests({ ok, eq, section, K, WED_NOON });
  await transitTests({ ok, eq, section });
  await navTests({ ok, eq, section });
  await realtimeTests({ ok, eq, section });

  section('the gear\'s menu');
  {
    const box = document.createElement('div');
    const prefs = { mapStyle: 'dark', units: 'auto' };
    const changes = []; let opened = 0;
    renderGearMenu(box, { prefs, onChange: (k, v) => { prefs[k] = v; changes.push([k, v]); }, onOpenSettings: () => { opened++; } });
    const items = () => [...box.querySelectorAll('.menu-item')];
    eq(items().map((b) => b.textContent), ['Map styleDark', 'DistancesMy locale', 'Travel timesOn foot', 'Open settings'], 'closed: each choice with what is chosen, Open settings last');
    ok(box.lastElementChild.dataset.open === 'settings' && box.lastElementChild.previousElementSibling.tagName === 'HR', 'Open settings sits under a divider');
    box.querySelector('[data-pref="mapStyle"]').click();
    eq(items().map((b) => b.textContent), ['Map styleDark', 'Dark', 'Standard', 'Light', 'Bright', 'Satellite', 'DistancesMy locale', 'Travel timesOn foot', 'Open settings'], 'a tap unfolds the options under the choice');
    ok(box.querySelector('.sub.is-on').textContent === 'Dark' && box.querySelector('.sub.is-on').getAttribute('aria-checked') === 'true', 'the chosen option is marked');
    box.querySelector('[data-value="positron"]').click();
    eq(changes, [['mapStyle', 'positron']], 'picking an option changes that preference');
    eq(items().map((b) => b.textContent), ['Map styleLight', 'DistancesMy locale', 'Travel timesOn foot', 'Open settings'], 'and folds the choice again, showing the new one');
    box.querySelector('[data-pref="units"]').click(); box.querySelector('[data-value="imperial"]').click();
    eq(changes[1], ['units', 'imperial'], 'distances likewise');
    box.querySelector('[data-open="settings"]').click();
    eq(opened, 1, 'Open settings opens settings');
    // A value the menu does not know (an older or hand-set preference) reads as the first option, not as nothing.
    renderGearMenu(box, { prefs: { mapStyle: 'gone' }, onChange() {}, onOpenSettings() {} });
    eq(items()[0].textContent, 'Map styleDark', 'an unknown value falls back to the first option');
    ok(items().every((b) => !/[A-Z][a-z]+ [A-Z]/.test(b.querySelector('.menu-label')?.textContent || b.textContent)), 'labels are sentence case');
    // "Keep this area": ghosted where nothing live is loaded, live where there is.
    let keptTaps = 0;
    renderGearMenu(box, { prefs, onChange() {}, onOpenSettings() {}, keep: { enabled: false, onKeep: () => keptTaps++ } });
    const ghost = box.querySelector('[data-act="keep"]');
    ghost.click();
    ok(ghost.textContent === 'Save this area for offline' && ghost.disabled && keptTaps === 0 && box.lastElementChild.dataset.open === 'settings', 'Keep this area is shown ghosted (not hidden) with nothing live to keep; Open settings stays last');
    renderGearMenu(box, { prefs, onChange() {}, onOpenSettings() {}, keep: { enabled: true, onKeep: () => keptTaps++ } });
    box.querySelector('[data-act="keep"]').click();
    eq(keptTaps, 1, 'and keeps when there is');
  }

  // ── the 2026-11-17 round: a search is made once, over an area that stays put ──
  section('search area: generous by default, strict on request');
  {
    // A phone's view of central Leipzig at street zoom: about 400 m × 340 m.
    const view = { bounds: { south: 51.3385, north: 51.3415, west: 12.3720, east: 12.3780 }, zoom: 15.5 };
    const pad = aroundArea(view.bounds);
    ok(pad.south < view.bounds.south && pad.north > view.bounds.north && pad.west < view.bounds.west && pad.east > view.bounds.east, 'the ordinary search reaches beyond every edge of the view');
    const halfM = ((pad.north - pad.south) / 2) * 111320;
    ok(Math.abs(halfM - MIN_REACH_M) < 5, `at street zoom it reaches ${Math.round(halfM)} m each way (the ${MIN_REACH_M} m floor)`);
    // A city-wide view: round, the whole picture in it.
    const wide = { south: 51.25, north: 51.43, west: 12.20, east: 12.55 };
    const wp = aroundArea(wide);
    ok([[wide.north, wide.east], [wide.south, wide.west], [wide.north, wide.west]].every(([a, o]) => inArea(wp, a, o)), 'every corner of a wide view is in it');
    ok(!inArea(wp, wp.north - 0.001, wp.east - 0.001), 'and it is round: the corner of its box is not');
    const tilesR = tilesForBounds(wp), tilesB = tilesForBounds({ south: wp.south, north: wp.north, west: wp.west, east: wp.east });
    ok(tilesR.length < tilesB.length && tilesR.length > tilesB.length * 0.7, `its corners are not loaded: ${tilesR.length} tiles of ${tilesB.length}`);
    {
      const f = new SearchSession(); f.searchAt(view); const near = f.area;
      ok(f.widen() && Math.abs(f.area.round.m - near.round.m * WIDEN) < 1 && !f.widen(), 'too few good answers: it reaches further, once');
      f.narrow(); ok(f.area === near && f.widen(), 'other words start from what is near again, and may reach further too');
      f.searchAt({ bounds: wide, zoom: 10 }); ok(!f.widen() && f.area.round.m > MAX_REACH_M / 1.8, 'a view already wide is not widened');
      f.searchAt(view, 'rigid'); ok(!f.widen(), '“Search this area” never is');
      f.searchAt(view); f.viewChanged({ ...view, zoom: 15.7 }); ok(f.offerNow && !f.offer, 'a small zoom offers “Search this area” at once, though the map has not gone elsewhere');
    }
    eq(rigidArea(view.bounds), { south: 51.3385, west: 12.3720, north: 51.3415, east: 12.3780 }, '“Search this area” is the view exactly');
    ok(inArea(pad, 51.36, 12.375) && !inArea(view.bounds, 51.36, 12.375), 'a place two kilometres north: in the generous area, outside the strict one');
  }

  section('the map moving, zooming or changing size is not a search');
  {
    const A = { bounds: { south: 51.3385, north: 51.3415, west: 12.3720, east: 12.3780 }, zoom: 15.5 };
    const shift = (v, dLat, dLon) => ({ zoom: v.zoom, bounds: { south: v.bounds.south + dLat, north: v.bounds.north + dLat, west: v.bounds.west + dLon, east: v.bounds.east + dLon } });
    const s = new SearchSession();
    ok(s.area === null && s.viewChanged(A) === false, 'before any search nothing is offered');
    const area = s.searchAt(A);
    eq([s.searches, s.mode, s.offer], [1, 'around', false], 'one explicit search: the generous area');
    // The list raised (the map half as tall), lowered (twice as tall), the keyboard: same middle, same zoom.
    const resized = (k) => { const c = (A.bounds.north + A.bounds.south) / 2, h = ((A.bounds.north - A.bounds.south) / 2) * k; return { zoom: A.zoom, bounds: { ...A.bounds, south: c - h, north: c + h } }; };
    ok(!s.viewChanged(resized(0.5)) && !s.viewChanged(resized(2)) && !s.viewChanged(resized(0.01)), 'a map that only changed size has not moved: nothing offered');
    ok(!s.viewChanged(shift(A, 0.0003, 0.0005)), 'a small accidental move: nothing offered');
    ok(s.viewChanged(shift(A, 0.002, 0)) && s.viewChanged(shift(A, 0, -0.004)), 'a real pan offers “Search this area”');
    ok(s.viewChanged({ ...A, zoom: 16.5 }) && s.viewChanged({ ...A, zoom: 14.5 }) && !s.viewChanged({ ...A, zoom: 15.8 }), 'so does a zoom of a level; a nudge of the zoom does not');
    ok(!s.viewChanged(A), 'back where it was searched, the offer goes');
    for (let i = 0; i < 50; i++) s.viewChanged(shift(A, 0.001 * i, -0.002 * i));
    ok(s.area === area && s.searches === 1, 'fifty moves later: the same area, still one search');
    ok(!movedAway(null, A), 'no anchor, no move');

    // The results over the fixture: whatever the map does, the list is the same list.
    const fxS = await (await fetch('/tests/fixtures/leipzig-overpass.json')).json();
    const all = fxS.elements.map(placeFromOsm).filter(Boolean);
    const chips = parseQuery('pizza', K).chips;
    const run = (sess, sort = 'evidence', filters = DEFAULT_FILTERS) => {
      const b = sess.area, c = { lat: (b.north + b.south) / 2, lon: (b.east + b.west) / 2 };
      return searchPlaces(all.filter((p) => inArea(b, p.lat, p.lon)), chips, filters, sort, { knowledge: K, now: WED_NOON, center: c, localCuisines: K.localCuisines(['DE', 'DE-SN']), areaName: 'Sachsen', googleRanks: new Map(), googleQuery: '' });
    };
    const keys = (rs) => rs.map((r) => r.place.key).join(' ');
    const first = run(s);
    ok(first.length > 10, `${first.length} results for “pizza” around the view`);
    const beyond = first.filter((r) => !inArea(A.bounds, r.place.lat, r.place.lon)).length;
    ok(beyond > 0, `${beyond} of them lie outside the picture — found anyway`);
    s.viewChanged(shift(A, 0.004, 0.006)); s.viewChanged(resized(0.3)); s.viewChanged({ ...A, zoom: 17 });
    eq(keys(run(s)), keys(first), 'after a pan, a resize and a zoom: the same results in the same order');
    // "Search this area" at the moved view: one new search, strictly inside it.
    const B = shift(A, 0.002, 0.004);
    s.viewChanged(B);
    s.searchAt(B, 'rigid');
    const strict = run(s);
    eq([s.searches, s.mode, s.offer], [2, 'rigid', false], 'tapping it: a second search, strict, and the offer is gone');
    ok(strict.length > 0 && strict.length < first.length && strict.every((r) => inArea(B.bounds, r.place.lat, r.place.lon)), `its ${strict.length} results all lie inside the view`);

    // Filter and sort, as the list header applies them: the same area, narrowed or reordered.
    s.searchAt(A);
    const base = run(s);
    const open = run(s, 'evidence', { ...DEFAULT_FILTERS, openNow: true });
    ok(open.length > 0 && open.length < base.length && open.every((r) => r.hours.state === 'open'), `Open now keeps the ${open.length} of ${base.length} that are open`);
    eq(keys(run(s, 'evidence', { ...DEFAULT_FILTERS, openNow: false })), keys(base), 'Open now off again: the list as it was');
    const near = run(s, 'nearest');
    ok(near.every((r, i) => !i || near[i - 1].tier < r.tier || (near[i - 1].tier === r.tier && (near[i - 1].steps !== r.steps || near[i - 1].distance <= r.distance))), 'Nearest: closest first within each group');
    eq(keys(near).split(' ').sort(), keys(base).split(' ').sort(), 'sorting changes the order, never the set');
    ok(keys(near) !== keys(base), 'and Nearest is a different order from Recommended');
    const noQ = searchPlaces(all.filter((p) => inArea(s.area, p.lat, p.lon)), [], DEFAULT_FILTERS, 'evidence', { knowledge: K, now: WED_NOON, center: { lat: 51.34, lon: 12.375 }, localCuisines: new Map(), googleRanks: new Map(), googleQuery: '' });
    // THE ORDER (Jim, 2026-11-21): one rule — what you searched, then open now / hours unknown / closed, then nearest.
    ok(noQ.every((r, i) => !i || openRank(noQ[i - 1]) < openRank(r) || (openRank(noQ[i - 1]) === openRank(r) && noQ[i - 1].distance <= r.distance)), 'without a query (Recommended): open now first, then hours unknown, then closed — nearest first within each');
    eq([...new Set(noQ.map(openRank))], [0, 1, 2], '… and all three are there, in that order');
    const noQn = searchPlaces(all.filter((p) => inArea(s.area, p.lat, p.lon)), [], DEFAULT_FILTERS, 'nearest', { knowledge: K, now: WED_NOON, center: { lat: 51.34, lon: 12.375 }, localCuisines: new Map(), googleRanks: new Map(), googleQuery: '' });
    ok(noQn.every((r, i) => !i || noQn[i - 1].distance <= r.distance), 'Nearest: by distance alone, open or not');
    const same = (r, x) => r.tier === x.tier && r.steps === x.steps && r.stated === x.stated && r.prominence === x.prominence;
    ok(base.every((r, i) => !i || base[i - 1].tier < r.tier || !same(base[i - 1], r) || openRank(base[i - 1]) < openRank(r) || (openRank(base[i - 1]) === openRank(r) && (base[i - 1].travel?.min ?? 0) <= (r.travel?.min ?? 0) && (!!base[i - 1].travel || base[i - 1].distance <= r.distance))), 'with a search: within each group, open now first, then nearest');
    const tierAns = base.filter((r) => r.tier === TIER.ANSWER);
    ok(tierAns.every((r, i) => !i || tierAns[i - 1].stated >= r.stated), 'and what a tag states before what only a name suggests');
  }

  section('a fresh start opens with no search');
  {
    const remembered = '#q=nepali&m=any&c=cuisine:nepali=1&v=51.34000,12.37500,15.20&f=open,veg,k:cafe&s=nearest&p=osm:n123&sc=840';
    const back = parseState(remembered);
    eq([back.query, back.match, back.sort, back.place, back.scroll, back.filters.openNow], ['nepali', 'any', 'nearest', 'osm:n123', 840, true], 'a return (no marker) restores everything, as before');
    const cold = parseState(`${remembered}&start=cold`);
    eq([cold.query, cold.match, cold.sort, cold.place, cold.scroll], ['', 'all', 'evidence', null, 0], 'a cold start: no query, no match mode, no sort, no open place, no scroll');
    eq([cold.filters, cold.chipOverrides], [{ openNow: false, diets: [], independent: false, outdoor: false, takeaway: false, delivery: false, localFood: false, kinds: [], withinMin: 0, openArrive: false, openFor: 0, cats: [] }, {}], 'no filters and no chip overrides either');
    eq(cold.view, { lat: 51.34, lon: 12.375, zoom: 15.2 }, 'only the map’s view comes back');
    eq(encodeState(cold), 'v=51.34000,12.37500,15.20', 'and the URL it goes on with says so (no q, no marker)');
    eq(parseState('#start=cold').view, null, 'a cold start with no view remembered: the world, and still no query');
    eq(parseState('').query, '', 'a bare URL has no query');
  }

  section('Google Maps hand-off');
  {
    const P = (tags, extra = {}) => ({ ...placeFromOsm({ type: 'node', id: 1, lat: 51.3401234, lon: 12.3756789, tags: { amenity: 'restaurant', ...tags } }), ...extra });
    const PIN = 'https://www.google.com/maps/search/?api=1&query=51.340123,12.375679';
    // Google's own id: the documented URL that opens that very place.
    const linked = P({ name: 'Kiosk' }, { google: { id: 'ChIJabc123' } });
    eq(mapsHandoff(linked), { how: 'id', url: 'https://www.google.com/maps/search/?api=1&query=Kiosk&query_place_id=ChIJabc123' }, 'a known Google id → query_place_id, whatever the name');
    // A name alone is never sent (Jim, 2026-11-21: "Killimanjaro" opened the mountain in Tanzania): the spot, as a pin.
    for (const [tags, why] of [[{ name: 'Killimanjaro' }, 'a distinctive name with no address'], [{ name: 'Pizzeria Da Salvo' }, 'a distinctive name'], [{ name: 'Kiosk', amenity: undefined, shop: 'kiosk' }, 'Kiosk'], [{ name: 'Café 2' }, 'a kind word and a number'], [{}, 'no name at all'],
      [{ name: 'Killimanjaro', 'addr:street': 'Eisenbahnstraße' }, 'a street without a number'], [{ name: 'Killimanjaro', 'addr:street': 'Eisenbahnstraße', 'addr:housenumber': '12' }, 'street and number but no town or postcode']]) {
      const t = { ...tags }; if (t.amenity === undefined && 'amenity' in tags) delete t.amenity;
      const pl = placeFromOsm({ type: 'node', id: 2, lat: 51.3401234, lon: 12.3756789, tags: 'shop' in t ? t : { amenity: 'restaurant', ...t } });
      eq(mapsHandoff(pl), { how: 'pin', url: PIN }, `no full address → a pin on the exact spot: ${why}`);
    }
    // A name with a full address: the address holds the search to that door.
    eq(mapsHandoff(P({ name: 'Killimanjaro', 'addr:street': 'Eisenbahnstraße', 'addr:housenumber': '12', 'addr:postcode': '04315', 'addr:city': 'Leipzig' })), { how: 'address', url: 'https://www.google.com/maps/search/?api=1&query=Killimanjaro%2C%20Eisenbahnstra%C3%9Fe%2012%2C%2004315%20Leipzig' }, 'name + street, number, postcode and town → the documented search for that address');
    eq(mapsHandoff(P({ name: 'Zest', 'addr:street': 'Bornaische Straße', 'addr:housenumber': '54', 'addr:city': 'Leipzig', 'addr:country': 'DE' })).url, 'https://www.google.com/maps/search/?api=1&query=Zest%2C%20Bornaische%20Stra%C3%9Fe%2054%2C%20Leipzig%2C%20DE', 'the country too, when OSM has it');
    ok(['Killimanjaro', 'Zest', 'Vapiano'].every((n) => !/\/maps\/search\/[^?]/.test(mapsHandoff(P({ name: n })).url)), 'never the undocumented search-by-name-at-a-point form');
    eq(googleMapsUrl(P({ name: 'Kiosk' })), PIN, 'googleMapsUrl is the same hand-off');
    // The generic chooser: geo:lat,lng?q=lat,lng(Label).
    eq(geoUri(P({ name: 'Café (am Markt)' })), 'geo:51.340123,12.375679?q=51.340123,12.375679(Caf%C3%A9%20%20am%20Markt)', 'geo: link carries the spot twice and the name as its label');
    eq(geoUri(P({})), 'geo:51.340123,12.375679?q=51.340123,12.375679(Restaurant)', 'an unnamed place is labelled by what it is');
    ok([mapsHandoff(linked), mapsHandoff(P({ name: 'Zest' })), mapsHandoff(P({}))].every((h) => h.url.startsWith('https://www.google.com/maps/search/?api=1&query=')), 'every form is the documented google.com/maps/search/?api=1 link (opened only when tapped)');
  }

  section('the place card: one shape');
  {
    const mk = (tags) => {
      const place = placeFromOsm({ type: 'node', id: 7, lat: 51.34, lon: 12.375, timestamp: '2026-01-01T00:00:00Z', tags });
      return searchPlaces([place], [], DEFAULT_FILTERS, 'nearest', { knowledge: K, now: WED_NOON, center: { lat: 51.341, lon: 12.375 }, localCuisines: new Map(), googleRanks: new Map(), googleQuery: '' })[0];
    };
    const rich = mk({ amenity: 'restaurant', name: 'Trattoria Lunga con un Nome Molto Lungo', 'name:en': 'Long Trattoria', cuisine: 'italian;pizza;pasta', opening_hours: 'Mo-Su 10:00-22:00', website: 'https://example.org', phone: '+49 341 000', 'addr:street': 'Hainstraße', 'addr:housenumber': '1', 'addr:city': 'Leipzig', 'diet:vegan': 'yes', takeaway: 'yes', description: 'A long description.' });
    const bare = mk({ shop: 'kiosk' });
    const odd = mk({ amenity: 'cafe', name: 'Odd', opening_hours: 'Mo-Fr 9-17 Uhr' });
    const draw = (r, opts = {}) => { const box = document.createElement('aside'); renderPlaceCard(box, r, { query: '', units: 'metric', onClose() {}, onToggle() {}, onShare() {}, onCopyAndOpen() {}, ...opts }); return box; };
    const shape = (box) => [[...box.children].map((n) => n.className), [...box.querySelector('.card-head .card-text').children].map((n) => n.className), [...box.querySelector('.card-line').children].map((n) => n.className), [...box.querySelectorAll('.card-actions > *')].map((n) => `${n.dataset.act}:${n.textContent}`)];
    const a = draw(rich), b = draw(bare), c = draw(odd);
    eq(shape(a), [['grab', 'card-head', 'card-actions', 'sheet-body card-details'], ['card-name', 'card-line', 'card-today'], ['card-kind', 'card-dist', 'card-state'], ['maps:Google Maps', 'share:', 'more:More']], 'the card: name; kind · distance · state; today’s hours; Google Maps, Share (its icon), More');
    eq(shape(b), shape(a), 'a place with almost nothing known has exactly the same parts');
    eq(shape(c), shape(a), 'so does one whose hours cannot be read');
    eq([a.querySelector('.card-today').textContent.startsWith('Today: '), b.querySelector('.card-today').textContent, c.querySelector('.card-today').textContent], [true, '', ''], 'today’s hours on the head where they are known; the line stays, empty, where not');
    const quickOf = (box) => [...box.querySelectorAll('.card-quick > *')].map((n) => `${n.dataset.act}:${n.tagName === 'A' ? 'link' : n.disabled ? 'ghost' : 'button'}`);
    eq([quickOf(draw(rich, { onSave() {} })), quickOf(draw(bare, { onSave() {} }))], [['call:link', 'website:link', 'save:button'], ['call:ghost', 'website:ghost', 'save:button']], 'Call · Website · Save lead the details, under the strip: live where the place has them, ghosted (not hidden) where not');
    eq([a.querySelector('.card-kind').textContent, a.querySelector('.card-dist').textContent, a.querySelector('.card-state').textContent], ['Restaurant · italian · pizza', '≈ 110 m', 'open until 22:00'], 'line 2 of a full record');
    eq([b.querySelector('.card-name').textContent, b.querySelector('.card-kind').textContent, b.querySelector('.card-state').textContent], ['unnamed', 'Kiosk', 'hours unknown'], 'no name, no hours: the slots stay, quietly (“hours?”)');
    eq(c.querySelector('.card-state').textContent, 'hours unknown', 'unreadable hours say “hours unknown” too');
    ok(!a.classList.contains('is-full') && a.classList.contains('place-card'), 'it starts as the strip');
    const full = draw(rich, { full: true, query: 'pizza' });
    ok(full.classList.contains('is-full') && full.querySelector('[data-act="more"]').textContent === 'Less' && full.querySelector('[data-act="more"]').getAttribute('aria-expanded') === 'true', 'opened: More reads Less');
    eq(shape(full).slice(0, 3), shape(a).slice(0, 3), 'opened, the strip keeps its shape');
    ok(/Hainstraße 1/.test(full.querySelector('.card-details').textContent) && /Check reviews for “pizza”/.test(full.textContent) && /Correct this place \(OpenStreetMap\)/.test(full.textContent), 'the details hold the address, the review check and the OSM fix');
    eq([a.querySelector('[data-act="maps"]').dataset.how, b.querySelector('[data-act="maps"]').dataset.how], ['address', 'pin'], 'the hand-off is as exact as each place allows');
    ok(/pin on the exact spot/.test(b.querySelector('.handoff-note').textContent) && /keeps it to this door/.test(a.querySelector('.handoff-note').textContent), 'and the details say which it is');
    ok(!draw(rich).querySelector('[data-act="geo"]') && draw(rich, { geoLinks: true }).querySelector('[data-act="geo"]').textContent === 'Other map apps', 'the any-map-app link only where a phone can answer it');
    let shared = 0, toggled = 0; const live = draw(bare, { onShare: () => shared++, onToggle: () => toggled++ });
    live.querySelector('[data-act="share"]').click(); live.querySelector('[data-act="more"]').click();
    eq([shared, toggled], [1, 1], 'Share and More are live even when little is known');
    ok([...a.querySelectorAll('.card-actions .btn-label')].every((n) => !/[A-Z][a-z]+ [a-z]+ [A-Z]/.test(n.textContent)) && a.querySelectorAll('.card-actions .btn.primary').length === 0 && a.querySelectorAll('.card-actions .btn.tonal').length === 1, 'one tonal main action, no filled button');
  }

  section('what the dots mean');
  {
    const eat = { key: 'a', kind: 'restaurant' }, shop = { key: 'b', kind: 'kiosk' };
    eq([rankOf(0, eat, { hasQuery: false }), rankOf(0, shop, { hasQuery: false })], ['plain', 'shop'], 'no search: places to eat, and shops');
    eq([rankOf(0, shop, { hasQuery: true }), rankOf(TOP_N - 1, eat, { hasQuery: true }), rankOf(TOP_N, eat, { hasQuery: true })], ['top', 'top', 'dim'], `a search: the first ${TOP_N} lead, the rest sit back`);
    eq(rankOf(40, eat, { hasQuery: true, openKey: 'a' }), 'active', 'the open place, wherever it stands');
    ok(DOT.top.radius > DOT.plain.radius && DOT.plain.radius > DOT.shop.radius && DOT.dim.radius < DOT.plain.radius && DOT.dim.opacity < 1 && [DOT.top, DOT.plain, DOT.shop, DOT.active].every((d) => d.opacity === 1), 'only the rest of a search is faded; the leaders are largest');
    const withQ = Object.fromEntries(legendLines({ hasQuery: true, sort: 'evidence', mode: 'around', fromMe: false }));
    ok(withQ.Size.includes(`${TOP_N} results`) && withQ.Size.includes(`${DOT.top.radius} px`) && withQ.Size.includes(`${DOT.dim.radius} px`), `the legend states the size rule with the code's numbers: ${withQ.Size}`);
    ok(withQ.Size.includes(`${DOT.dim.opacity * 100}%`) && /full dot is open/.test(withQ['Filled or not']) && /ring is closed/.test(withQ['Filled or not']), 'and how faint the rest are, and what a ring is');
    ok(withQ.Names.includes(String(LABEL_TOP_N)) && withQ.Names.includes(`zoom ${LABEL_ALL_ZOOM}`), 'and when names show');
    ok(/Recommended/.test(withQ.Order) && /open now first/.test(withQ.Order) && /all around/.test(withQ.Area) && /2\.5 km/.test(withQ.Area), 'and the order and the area searched');
    const noQ = Object.fromEntries(legendLines({ hasQuery: false, sort: 'nearest', mode: 'rigid', fromMe: true }));
    ok(noQ.Size.includes(`${DOT.plain.radius} px`) && noQ.Size.includes(`${DOT.shop.radius} px`) && /open now/.test(noQ['Filled or not']) && noQ.Colour === withQ.Colour && /kind of place/.test(noQ.Colour) && /from you/.test(noQ.Order) && /exactly what the map showed/.test(noQ.Area), 'without a search it says what applies then');
    ok(/Nearest/.test(Object.fromEntries(legendLines({ hasQuery: true, sort: 'nearest' })).Order) && !('Area' in Object.fromEntries(legendLines({ hasQuery: true, sort: 'nearest' }))), 'Nearest is named when chosen; no area line before any search');
    const box = document.createElement('div'); let closed = 0;
    renderLegend(box, legendLines({ hasQuery: true, sort: 'evidence', mode: 'around' }), { onClose: () => closed++ });
    ok(box.querySelector('[data-line="size"]') && box.querySelector('[data-line="colour"]') && box.querySelectorAll('.legend-body p').length === 9, 'the legend draws a sentence each');
    box.querySelector('.icon-btn').click(); eq(closed, 1, 'and closes');
    // The key: every kind of dot, drawn as the map draws it, with its meaning in words.
    eq(legendKey({ hasQuery: false, google: true }).map((k) => k.label), ['Open now', 'Closed now', 'Hours unknown', 'Its card is open', 'Known only from Google'], 'before a search the key names open, closed, unknown, the open card, Google');
    eq(legendKey({ hasQuery: false }).slice(0, 3).map((k) => k.fill), [FILL.open, FILL.closed, FILL.unknown], '… each filled as the map fills it');
    eq(legendKey({ hasQuery: true }).map((k) => k.id), ['open', 'closed', 'unknown', 'top', 'dim', 'active'], 'with a search: the same, then the leaders and the rest; Google only where it is in use');
    ok(legendKey({ hasQuery: true, general: true, google: true }).every((k) => !Object.values(CATEGORY_COLOR).includes(k.color)), 'the key is drawn in no kind’s colour: what it says holds for every kind');
    const kb = document.createElement('div'); renderLegend(kb, legendLines({ hasQuery: false, sort: 'nearest' }), { onClose() {}, key: legendKey({ hasQuery: false }) });
    ok(kb.querySelectorAll('.legend-key li').length === 4 && /Closed now/.test(kb.querySelector('.legend-key').textContent) && /inset/.test(kb.querySelector('.legend-key [data-key="closed"] .dot').style.boxShadow) && !/inset/.test(kb.querySelector('.legend-key [data-key="open"] .dot').style.boxShadow) && kb.querySelector('.legend-key [data-key="active"] .dot').style.outlineStyle === 'solid', 'the legend draws each as the map does: a ring for closed, a ring around for the open card');
  }

  section('one colour per kind of place, everywhere (Jim, 2026-12-20)');
  {
    const colours = Object.values(CATEGORY_COLOR);
    ok(new Set(colours).size === colours.length && !colours.includes(RING.google.color) && !colours.includes(RING.active.color), 'every category has a colour of its own, and no ring shares one');
    ok(Object.values(DOT).every((d) => !('color' in d)), 'no rank has a colour: a search cannot recolour a place');
    eq([coreColor('#D4860A', 1), coreColor('#D4860A', 0)], ['#D4860A', DOT_GROUND], 'open: filled with its kind’s colour; closed: the ground shows through');
    setCategoryGroups(K.groups);
    const other = K.groups.flatMap((g) => g.kinds);
    ok(other.length > 50 && other.every((k) => OTHER_CATEGORIES.some((c) => c.id === categoryOfKind(k))), `every kind beyond food has a category (${other.length})`);
    eq(['restaurant', 'cafe', 'pub', 'fast_food', 'bakery', 'pharmacy', 'museum', 'tram_stop'].map(categoryOfKind), ['restaurant', 'cafe', 'bar', 'quick', 'shop', 'errand', 'sights', 'travel'], 'and the one a person would expect');
    eq(legendCategories(new Set(['cafe', 'travel'])).map((c) => c.id), [...CATEGORIES.map((c) => c.id), 'travel'], 'the legend names every food kind, and beyond food only what is on show');
    // The same colour on a chip, beside a row, and in the legend.
    const rgb = (n) => getComputedStyle(n).getPropertyValue('--c') || n.style.boxShadow.match(/rgb\([^)]+\)/)?.[0] || n.style.backgroundColor;
    const want = (() => { const n = document.createElement('i'); n.style.backgroundColor = kindColor('pub'); return n.style.backgroundColor; })();
    const q = document.createElement('div'); renderQuickKinds(q, { food: [{ kind: 'pub', label: 'Pub' }], onPick() {}, onMore() {} });
    const ch = document.createElement('div'); renderChips(ch, [{ key: 'kind:pub', type: 'kind', ref: 'pub', label: 'Pub', weight: 1, origin: 'typed' }, { key: 'cuisine:thai', type: 'cuisine', ref: 'thai', label: 'Thai', weight: 1, origin: 'typed' }], {}, () => {});
    const row = renderRow({ place: { key: 'x', kind: 'pub', name: 'The Tap', cuisines: [], names: {}, tags: {} }, hours: { state: 'closed' }, evidence: [] }, { units: 'metric', onOpen() {} });
    const lg = document.createElement('div'); renderLegend(lg, [], { onClose() {}, cats: legendCategories() });
    eq([q.querySelector('.chip .dot'), ch.querySelector('.chip .dot'), row.querySelector('.dot'), lg.querySelector('[data-cat="bar"] .dot')].map(rgb), [want, want, want, want], 'a pub: one colour on its chip before a search, on the search’s chip, beside its row and in the legend');
    ok(ch.querySelectorAll('.chip .dot').length === 1 && /inset/.test(row.querySelector('.dot').style.boxShadow), 'a cuisine is not a kind of place: no dot; closed, the row’s dot is a ring as on the map');
  }

  section('dots in a crowd');
  {
    const at = (dLat, dLon) => ({ lat: 51.34 + dLat / 111320, lon: 12.375 + dLon / (111320 * Math.cos(51.34 * Math.PI / 180)) });
    const crowd = [at(0, 0), ...Array.from({ length: 8 }, (_, i) => at(10 * Math.cos(i), 10 * Math.sin(i))), at(500, 0), at(500, 30), at(-900, 0)];
    const c = crowding(crowd);
    eq([c[0], c[9], c[10], c[11]], [1, 1 / DOT_SCALE.crowdN, 1 / DOT_SCALE.crowdN, 0], 'eight neighbours within 40 m → crowded (1); one neighbour 30 m off → 1/6; a lone place 0');
    eq(crowding([at(0, 0)]), [0], 'one place is never crowded');
    const e = scaledByZoom(7);
    ok(e[0] === 'interpolate' && e[2][0] === 'zoom' && e[3] === DOT_SCALE.cityZoom && e[5] === DOT_SCALE.farZoom && e[e.length - 2] === DOT_SCALE.fullZoom && e[e.length - 1] === 7, 'radius: interpolated on zoom, full size from zoom 17');
    ok(/smaller/.test(Object.fromEntries(legendLines({ hasQuery: false, sort: 'nearest' })).Size), 'and the legend says so');
  }

  section('zoom tiers (docs/ZOOM.md)');
  {
    eq([17, 15, 14.9, 12, 11.9, 10, 9.9, 5, 4.9, 1].map(tierOf), ['street', 'street', 'district', 'district', 'city', 'city', 'country', 'country', 'world', 'world'], 'five tiers, each from the zoom it starts at');
    ok(FETCH_MIN_ZOOM === TIERS.district && PLACES_MIN_ZOOM === TIERS.city && LABEL_ALL_ZOOM === TIERS.street && PLACES_MIN_ZOOM < FETCH_MIN_ZOOM, 'places are looked for from the district tier, drawn from the city tier, all named from the street tier');
    ok(DOT_SCALE.cityZoom === PLACES_MIN_ZOOM && DOT_SCALE.city < DOT_SCALE.far, 'in the city tier the dots are smaller still');
    const f = fadedInCity(0.6);
    ok(f[0] === 'interpolate' && f[2][0] === 'zoom' && f[3] === PLACES_MIN_ZOOM && f[5] === TIERS.district && f[6] === 0.6, 'and fade towards its far end');
    const lg = Object.fromEntries(legendLines({ hasQuery: true, sort: 'evidence' }));
    ok(lg.Zoom.includes(`zoom ${PLACES_MIN_ZOOM}`) && lg.Zoom.includes(`zoom ${FETCH_MIN_ZOOM}`) && /exploring/.test(lg.Zoom) && lg.Names.includes(`only ${CITY_LABEL_N}`), `the legend says it with the code's numbers: ${lg.Zoom}`);
    // A name the map draws, tapped while exploring: what it is, and how far in the tap goes.
    const label = (sourceLayer, properties, at = [12.37, 51.34]) => ({ sourceLayer, properties, geometry: { type: 'Point', coordinates: at } });
    const de = geoFromLabel(label('place', { class: 'country', name: 'Deutschland', 'name:en': 'Germany' }), { lang: 'en', zoom: 3 });
    eq([de.name, de.local, de.what, de.zoom, de.lat], ['Germany', 'Deutschland', 'Country', 5, 51.34], 'a country: its name in the reader’s language, the local one beside it, and a step in');
    eq(geoFromLabel(label('place', { class: 'country', name: 'Lëtzebuerg' }), { zoom: 6.5 }).zoom, 7.5, 'tapped again from nearer, it goes one level further');
    eq([geoFromLabel(label('place', { class: 'city', name: 'Leipzig' }), { zoom: 6 }).zoom, geoFromLabel(label('place', { class: 'state', name: 'Sachsen' }), { zoom: 4 }).what], [FETCH_MIN_ZOOM, 'Region'], 'a city: to where its places begin; a state is a region');
    const peak = geoFromLabel(label('mountain_peak', { name: 'Mont Blanc', ele: 4808, ele_ft: 15774 }), { zoom: 6 });
    eq([peak.what, peak.zoom, geoFromLabel(label('mountain_peak', { name: 'Mont Blanc', ele: 4808, ele_ft: 15774 }), { zoom: 6, imperial: true }).what, geoFromLabel(label('water_name', { name: 'Ostsee', class: 'sea' }), { zoom: 4 }).what], ['Peak · 4808 m', null, 'Peak · 15774 ft', 'Sea'], 'a peak says its height in the units chosen, a sea that it is one; neither changes the zoom');
    eq([geoFromLabel(label('poi', { name: 'Konsum', class: 'grocery' }), { zoom: 6 }), geoFromLabel(label('place', { class: 'city' }), { zoom: 6 })], [null, null], 'a shop’s label is not geography; a label without a name is nothing');
  }

  section('open before closed on the map');
  {
    eq(mapPriority([2, 0, 1, 0, 2]), [3, 0, 2, 1, 4], 'names are placed open first, then hours unknown, then closed — the list’s order within each');
    eq(mapPriority([1, 1, 1]), [0, 1, 2], 'all alike: the list’s order');
    eq(pickTap([{ d: 2, open: 2, order: 0 }, { d: 8, open: 0, order: 5 }]), 1, 'two dots overlapping: the open one takes the tap though the closed one is nearer');
    eq(pickTap([{ d: 1, open: 2, order: 0 }, { d: 14, open: 0, order: 5 }]), 0, 'the finger plainly on a closed dot, the open one well off: the closed one');
    eq([pickTap([{ d: 6, open: 0, order: 4 }, { d: 3, open: 0, order: 9 }]), pickTap([{ d: 4, open: 1, order: 7 }, { d: 4, open: 1, order: 2 }]), pickTap([])], [1, 1, -1], 'alike: the nearest, then the earlier in the list; nothing under the finger, nothing');
    ok(TAP_PENALTY[0] === 0 && TAP_PENALTY[1] < TAP_PENALTY[2] && TAP_PENALTY[2] <= 2 * DOT.plain.radius, 'a closed dot gives way by no more than two dots’ radius: it can always be tapped by itself');
    const lg = Object.fromEntries(legendLines({ hasQuery: true, sort: 'evidence' }));
    ok(/Open places are named first/.test(lg.Names) && /open one/.test(lg.Taps) && /empty ring is closed/.test(lg['Filled or not']), 'the legend says all three');
  }

  finish();
}

// ── the live path (overpass.js, keep.js): a stubbed fetch, a clock of our own, no network ──
async function liveTests() {
  const A = 'https://a.example/api/interpreter', B = 'https://b.example/api/interpreter', C = 'https://c.example/api/interpreter';
  const el1 = (id, lat, lon, extra = {}) => ({ type: 'node', id, lat, lon, tags: { amenity: 'restaurant', name: `P${id}` }, ...extra });
  const answer = (status, body, headers = {}) => ({ status, ok: status >= 200 && status < 300, headers: { get: (k) => headers[k] ?? null }, text: async () => (typeof body === 'string' ? body : JSON.stringify(body)) });
  // The tile store, in memory (db.js's shape): the tests do not depend on this browser's IndexedDB.
  const mem = { tiles: new Map(), areas: new Map(), kv: new Map() };
  const db = {
    get: async (s, k) => mem[s].get(k), set: async (s, k, v) => { mem[s].set(k, v); }, delete: async (s, k) => { mem[s].delete(k); },
    getMany: async (s, keys) => new Map(keys.filter((k) => mem[s].has(k)).map((k) => [k, mem[s].get(k)])),
    setMany: async (s, entries) => { for (const [k, v] of entries) mem[s].set(k, v); }, keys: async (s) => [...mem[s].keys()],
  };
  // A client with its own clock, storage and sleep: nothing waits, nothing leaves the page.
  const make = (script, opts = {}) => {
    const t = { now: opts.at ?? 1_000_000_000_000, calls: [], slept: [], online: true, store: opts.store || {} };
    const fetchImpl = async (url, init) => {
      t.calls.push({ url: String(url), at: t.now, body: init?.body || '' });
      if (!String(url).includes('/api/interpreter')) throw new TypeError('not an Overpass address in this test');
      const r = script(String(url), t.calls.length, init);
      if (r instanceof Error) throw r;
      return r;
    };
    t.client = new OverpassClient({
      endpoints: opts.endpoints || [A, B, C], fetchImpl, config: { minGapMs: 0, ...(opts.config || {}) }, store: db,
      now: () => t.now, sleep: async (ms) => { t.slept.push(ms); t.now += ms; }, online: () => t.online,
      storage: { getItem: (k) => t.store[k] ?? null, setItem: (k, v) => { t.store[k] = v; } },
    });
    t.asked = () => t.calls.filter((c) => c.url.includes('/api/interpreter')).map((c) => new URL(c.url).host[0].toUpperCase());
    return t;
  };
  const fails = async (p) => { try { await p; return null; } catch (e) { return e; } };
  // Ground nobody else uses: tiles near 10°N 20°E (Chad). Each test takes its own patch of it.
  let patch = 0;
  const ground = (cols = 2, rows = 2) => {
    const x0 = lonToX(20, 14) + 40 * ++patch, y0 = latToY(10, 14);
    const nw = tileBounds(x0, y0, 14), se = tileBounds(x0 + cols - 1, y0 + rows - 1, 14);
    const eps = 1e-5;
    return { x0, y0, bounds: { south: se.south + eps, west: nw.west + eps, north: nw.north - eps, east: se.east - eps }, mid: (dx, dy) => { const b = tileBounds(x0 + dx, y0 + dy, 14); return { lat: (b.north + b.south) / 2, lon: (b.east + b.west) / 2 }; } };
  };

  section('live: the query is small and says who asks');
  {
    const g = ground(3, 2);
    const ts = tilesForBounds(g.bounds);
    eq(ts.length, 6, 'six tiles of ground');
    eq(tileRects(ts).length, 1, 'a solid block of tiles is ONE rectangle');
    const ring = ts.filter((t) => !(t.x === g.x0 + 1 && t.y === g.y0));
    ok(tileRects(ring).length <= 3 && planRequest(ring).tiles.length === 5, `a block with a hole stays exact: ${tileRects(ring).length} rectangles, 5 tiles`);
    const scattered = [0, 2, 4, 6, 8, 10, 12, 14].map((i) => ({ x: g.x0 + i, y: g.y0 + (i % 4), z: 14, key: tileKey(g.x0 + i, g.y0 + (i % 4)) }));
    const plan = planRequest(scattered, { maxRects: 6 });
    ok(plan.rects.length === 1 && plan.tiles.length === 15 * 3, `tiles too scattered for ${LIVE.maxRects} rectangles become their bounding box (${plan.tiles.length} tiles answered for)`);
    const q = buildFoodQuery(planRequest(ts).rects);
    ok(q.startsWith(`[out:json][timeout:${LIVE.serverTimeoutS}][maxsize:${LIVE.maxSizeBytes}];`), `declares a short timeout and a small size: ${q.slice(0, 48)}`);
    ok(LIVE.serverTimeoutS <= 30 && LIVE.maxSizeBytes <= 128 * 1024 * 1024 && LIVE.clientTimeoutMs > LIVE.serverTimeoutS * 1000, 'the limits are modest, and this side waits longer than the server may run');
    eq((q.match(/nwr\[/g) || []).length, 2, 'six tiles → two statements (amenity, shop), not twelve');
    ok(/out center tags meta;/.test(q) && !/out geom|out body;|>;/.test(q), 'one point per place with its tags — no geometry, no member recursion');
    ok(q.includes('eumaps') && /\/\*.*\*\/$/.test(q), 'the query carries a comment naming eumaps');
    const rb = rectBounds(planRequest(ts).rects[0]);
    ok(rb.south <= g.bounds.south && rb.north >= g.bounds.north && rb.west <= g.bounds.west && rb.east >= g.bounds.east, 'the rectangle covers the ground asked for');
  }

  section('live: one request per search, cache reuse, overlapping areas');
  {
    const g = ground(3, 2);
    const t = make(() => answer(200, { elements: [el1(1, g.mid(0, 0).lat, g.mid(0, 0).lon), el1(2, g.mid(2, 1).lat, g.mid(2, 1).lon)] }));
    const r1 = await t.client.loadBounds(g.bounds);
    eq([t.calls.length, r1.requests, r1.fetched, r1.elements.length, r1.live], [1, 1, 6, 2, true], 'six missing tiles: ONE request, six tiles filed');
    ok(t.calls[0].body.startsWith('data=') && decodeURIComponent(t.calls[0].body.slice(5)).startsWith('[out:json]'), 'a plain form post (no preflight)');
    const r2 = await t.client.loadBounds(g.bounds);
    eq([t.calls.length, r2.requests, r2.fromCache, r2.elements.length], [1, 0, 6, 2], 'the same area again: nothing is sent');
    // An overlapping area one tile further east: only the new column is asked for.
    const wider = { ...g.bounds, east: tileBounds(g.x0 + 3, g.y0, 14).east - 1e-5 };
    const r3 = await t.client.loadBounds(wider);
    eq([t.calls.length, r3.fromCache, r3.fetched], [2, 6, 2], 'an overlapping area reuses its six tiles and asks for the two new ones');
    const asked = decodeURIComponent(t.calls[1].body.slice(5));
    const newCol = rectBounds({ x0: g.x0 + 3, y0: g.y0, x1: g.x0 + 3, y1: g.y0 + 1, z: 14 });
    ok(asked.includes(`${newCol.south.toFixed(6)},${newCol.west.toFixed(6)},${newCol.north.toFixed(6)},${newCol.east.toFixed(6)}`) && (asked.match(/nwr\[/g) || []).length === 2, 'and the request names exactly that column');
    // A week later: shown at once, refreshed in one request.
    t.now += LIVE.tileTtlMs + 1000;
    const partials = [];
    const r4 = await t.client.loadBounds(g.bounds, { onPartial: (p) => partials.push(p.elements.length) });
    eq([partials[0], t.calls.length, r4.fetched], [2, 3, 6], 'past its week a tile is SHOWN first and refreshed behind, in one request');
    // …and when that refresh fails, what was shown stays.
    t.now += LIVE.tileTtlMs + 1000;
    const t2 = make(() => answer(504, 'Gateway Timeout'), { store: t.store, at: t.now });
    const seen = []; const e = await fails(t2.client.loadBounds(g.bounds, { onPartial: (p) => seen.push(p.elements.length) }));
    ok(e instanceof LiveError && seen[0] === 2, 'a failed refresh keeps the old places on show');
  }

  section('live: a place just outside what was asked never makes a tile look complete');
  {
    const g = ground(1, 1);
    const out = g.mid(1, 0); // a way whose centre is in the next tile
    const t = make(() => answer(200, { elements: [el1(5, g.mid(0, 0).lat, g.mid(0, 0).lon), { type: 'way', id: 6, center: out, tags: { amenity: 'cafe' } }] }));
    const r = await t.client.loadBounds(g.bounds);
    eq(r.elements.length, 2, 'it is shown');
    const next = await db.get('tiles', tileKey(g.x0 + 1, g.y0));
    ok(next === undefined, 'but the neighbouring tile is not filed as if it had been fetched');
  }

  section('live: identical requests join; a new one waits its turn');
  {
    const g = ground(2, 1), h = ground(2, 1);
    let release; const gate = new Promise((r) => { release = r; });
    const t = make(async () => { await gate; return answer(200, { elements: [] }); }, { config: { minGapMs: LIVE.minGapMs } });
    const p1 = t.client.loadBounds(g.bounds), p2 = t.client.loadBounds(g.bounds), p3 = t.client.loadBounds(h.bounds);
    await new Promise((r) => setTimeout(r, 30));
    eq(t.calls.length, 1, 'three loads asked for, ONE request in flight');
    release();
    await Promise.all([p1, p2, p3]);
    eq(t.calls.length, 2, 'the identical one joined it; the other area went after it — two requests in all');
    ok(t.slept.length === 1 && t.slept[0] === LIVE.minGapMs, `and the second waited ${LIVE.minGapMs} ms after the first was sent`);
    // A caller that leaves cancels only itself.
    const k = ground(1, 1); const ctrl = new AbortController(); let aborts = 0;
    const t3 = make((url, n, init) => new Promise((res, rej) => { init.signal.addEventListener('abort', () => { aborts++; rej(new DOMException('aborted', 'AbortError')); }); setTimeout(() => res(answer(200, { elements: [] })), 50); }));
    const a = t3.client.loadBounds(k.bounds, { signal: ctrl.signal }), b = t3.client.loadBounds(k.bounds);
    await new Promise((r) => setTimeout(r, 10)); ctrl.abort();
    const ea = await fails(a); const rb = await b;
    ok(ea?.name === 'AbortError' && rb.requests === 1 && aborts === 0 && t3.calls.length === 1 && t3.client.aside.size === 0, 'one of two waiters leaving does not cancel the request, and sets no server aside');
  }

  section('live: errors told apart');
  {
    const kindOf = async (script, cfg) => { const g = ground(1, 1); const t = make(script, { endpoints: [A], ...cfg }); const e = await fails(t.client.loadBounds(g.bounds)); return [e?.kind, e?.status ?? null, t]; };
    eq((await kindOf(() => answer(429, '<html>rate_limited</html>'))).slice(0, 2), ['limit', 429], '429 → limit');
    eq((await kindOf(() => answer(504, '<html>Gateway Timeout</html>'))).slice(0, 2), ['busy', 504], '504 → busy');
    eq((await kindOf(() => answer(502, 'all workers busy'))).slice(0, 2), ['busy', 502], '502 → busy');
    eq((await kindOf(() => answer(200, '<html><body>The server is probably too busy to handle your request. Dispatcher_Client::request_read_and_idx::timeout</body></html>')))[0], 'busy', 'an HTML error page with status 200 that speaks of load → busy');
    eq((await kindOf(() => answer(200, '<html><body>Error: runtime error: open64: 0 Success /osm3s_osm_base Dispatcher_Client::request_read_and_idx::rate_limited. Please check /api/status for the quota of your IP address.</body></html>')))[0], 'limit', 'an HTML error page that says rate_limited → limit');
    eq((await kindOf(() => answer(200, '<html><title>Sign in to Hotel WiFi</title></html>')))[0], 'bad', 'a sign-in page instead of data → bad');
    eq((await kindOf(() => answer(200, { elements: [], remark: 'runtime error: Query timed out in "query" at line 1 after 26 seconds.' })))[0], 'busy', 'JSON whose remark says the run timed out → busy (never filed as an empty tile)');
    eq((await kindOf(() => answer(400, 'parse error')))[0], 'bad', '400 → bad');
    eq((await kindOf(() => new TypeError('Failed to fetch')))[0], 'unreachable', 'a request that never got an answer (refused, blocked, CORS) → unreachable');
    const t = make(() => answer(200, { elements: [] }), { endpoints: [A] });
    t.online = false; const off = await fails(t.client.loadBounds(ground(1, 1).bounds));
    eq([off?.kind, t.calls.length, t.client.aside.size], ['offline', 0, 0], 'no network → offline: nothing is sent and no server is blamed');
    // The network going away mid-request is the network's doing, not the server's.
    const t7 = make(() => { t7.online = false; return new TypeError('Failed to fetch'); }, { endpoints: [A, B] });
    eq([(await fails(t7.client.loadBounds(ground(1, 1).bounds)))?.kind, t7.calls.length, t7.client.aside.size], ['offline', 1, 0], 'a connection lost mid-request → offline, no fail-over, nobody set aside');
    // Silence: the request is given up after clientTimeoutMs.
    const g3 = ground(1, 1);
    const slow = make((url, n, init) => new Promise((res, rej) => init.signal.addEventListener('abort', () => rej(new DOMException('aborted', 'AbortError')))), { endpoints: [A], config: { clientTimeoutMs: 40 } });
    eq((await fails(slow.client.loadBounds(g3.bounds)))?.kind, 'timeout', 'no answer in time → timeout');
    // A failure never leaves an empty tile behind.
    eq(await db.get('tiles', tileKey(g3.x0, g3.y0)), undefined, 'a failed request files nothing');
  }

  section('live: fail-over order, backoff, Retry-After');
  {
    const g = ground(1, 1);
    const t = make((url) => (url === A ? answer(429, 'rate_limited') : answer(200, { elements: [el1(9, g.mid(0, 0).lat, g.mid(0, 0).lon)] })));
    const r = await t.client.loadBounds(g.bounds);
    eq([t.asked().join(''), r.elements.length], ['AB', 1], 'A refuses → B is asked next, in order, and answers');
    eq(t.client.endpoints[0], B, 'the server that answered goes first from now on');
    ok(t.client.available().join() === [B, C].join(), 'A is set aside');
    const wait1 = Math.round((t.client.aside.get(A).until - t.now) / 1000);
    eq(wait1, LIVE.backoffS.limit[0], `first refusal: ${LIVE.backoffS.limit[0]} s`);

    // Never more than endpointsPerSearch servers for one search, and never a loop.
    const g2 = ground(1, 1);
    const t2 = make(() => answer(504, 'busy'));
    const e2 = await fails(t2.client.loadBounds(g2.bounds));
    eq([t2.asked().join(''), e2.kind, e2.tried.length], ['AB', 'busy', 2], `every server failing: ${LIVE.endpointsPerSearch} asked, then it stops and says so`);
    ok(liveMessage(e2, { another: t2.client.available().length > 0 }).another, 'a third server is still unasked: "Try another server" is offered');
    const e3 = await fails(t2.client.loadBounds(g2.bounds));
    eq([t2.asked().join(''), e3.kind], ['ABC', 'busy'], 'asking again (a person\'s tap) goes to the server not yet asked');
    const e4 = await fails(t2.client.loadBounds(g2.bounds));
    eq([t2.calls.length, e4.kind, e4.waitS], [3, 'wait', LIVE.backoffS.busy[0]], 'with all set aside NOTHING is sent: it says how long to wait');
    ok(!liveMessage(e4).another && /next try in/.test(liveMessage(e4).text), `message: ${liveMessage(e4).text}`);

    // Backoff doubles per refusal in a row, up to its ceiling, and a success clears it.
    const g3 = ground(1, 1);
    let good = false;
    const t3 = make(() => (good ? answer(200, { elements: [] }) : answer(429, 'rate_limited')), { endpoints: [A] });
    const waits = [];
    for (let i = 0; i < 7; i++) { await fails(t3.client.loadBounds(g3.bounds)); waits.push(Math.round((t3.client.aside.get(A).until - t3.now) / 1000)); t3.now = t3.client.aside.get(A).until + 1; }
    eq(waits, [120, 240, 480, 960, 1920, 3600, 3600], 'refused again and again: 2, 4, 8, 16, 32 minutes, then an hour at most');
    eq(t3.calls.length, 7, 'and exactly one request per attempt a person made');
    good = true; await t3.client.loadBounds(g3.bounds);
    ok(!t3.client.aside.has(A), 'an answer clears the record');

    // Retry-After, when the server lets a page read it, is obeyed (within bounds).
    const g4 = ground(1, 1);
    const t4 = make(() => answer(429, 'rate_limited', { 'Retry-After': '300' }), { endpoints: [A] });
    const e5 = await fails(t4.client.loadBounds(g4.bounds));
    eq([e5.kind, e5.waitS, t4.client.waitSeconds()], ['limit', 300, 300], 'Retry-After: 300 → set aside for 300 s');
    ok(/limit reached, wait 5 min/.test(liveMessage(e5).text), `message: ${liveMessage(e5).text}`);
    t4.now += 299_000; eq((await fails(t4.client.loadBounds(g4.bounds))).kind, 'wait', 'asked again at 299 s: nothing is sent');
    eq(t4.calls.length, 1, 'one request so far');
    t4.now += 2_000; await fails(t4.client.loadBounds(g4.bounds)); eq(t4.calls.length, 2, 'after 301 s it may be asked again');
    eq([retryAfterSeconds('120'), retryAfterSeconds(new Date(5_000_000).toUTCString(), 4_000_000), retryAfterSeconds(null), retryAfterSeconds('soon')], [120, 1000, null, null], 'Retry-After as seconds or as a date');
    const t5 = make(() => answer(429, 'x', { 'Retry-After': '999999' }), { endpoints: [A] });
    eq((await fails(t5.client.loadBounds(ground(1, 1).bounds))).waitS, LIVE.retryAfterS[1], 'an absurd Retry-After is capped');

    // Set-asides survive a restart.
    const t6 = make(() => answer(200, { elements: [] }), { store: t4.store, at: t4.now, endpoints: [A] });
    ok(t6.client.available().length === 0, 'a restarted app does not knock again on a server that asked for a pause');
    eq([waitWords(45), waitWords(300), waitWords(7200)], ['45 s', '5 min', '2 h'], 'waits are worded plainly');
  }

  section('live: the server list is a setting');
  {
    eq(cleanEndpoints(' https://x.example/api/interpreter\nhttp://plain.example/api\nnot a url\nhttps://y.example/i \nhttps://x.example/api/interpreter'), ['https://x.example/api/interpreter', 'https://y.example/i'], 'one per line; https only; no doubles');
    const t = make(() => answer(200, { elements: [] }));
    t.client.setEndpoints('https://mine.example/api/interpreter\n' + A);
    eq(t.client.endpoints, ['https://mine.example/api/interpreter', A], 'Settings replaces the list, in the order given');
    t.client.setEndpoints('');
    eq(t.client.endpoints, LIVE.endpoints, 'empty → the built-in list');
    ok(LIVE.endpoints.length >= 3 && new Set(LIVE.endpoints.map((u) => new URL(u).host.split('.').slice(-2).join('.'))).size === LIVE.endpoints.length, 'the built-in servers are independent services (no two names of one)');
    ok(LIVE.endpoints.every((u) => u.startsWith('https://')), 'all https');
  }

  section('region: the country is found on this device; a server only where a person set one');
  {
    // The grid carried with the app (bake/bake_countries.py), read from the app's own files.
    const grid = new CountryGrid(await (await fetch('/web/data/country_grid.bin')).arrayBuffer());
    const at = (lat, lon) => grid.at(lat, lon);
    eq([at(51.34, 12.37), at(-12.05, -77.04), at(35.68, 139.76), at(43.65, -79.38), at(13.75, 100.5), at(19.43, -99.13), at(40.85, 14.27), at(-33.87, 151.21), at(30.04, 31.24), at(64.15, -21.94)],
      ['DE', 'PE', 'JP', 'CA', 'TH', 'MX', 'IT', 'AU', 'EG', 'IS'], 'Leipzig, Lima, Tokyo, Toronto, Bangkok, Mexico City, Naples, Sydney, Cairo, Reykjavík');
    eq([at(48.21, 16.37), at(48.15, 17.11), at(47.14, 9.52), at(43.94, 12.45), at(42.33, -83.05), at(42.30, -83.00), at(50.90, 14.81), at(50.853, 14.844)],
      ['AT', 'SK', 'LI', 'SM', 'US', 'CA', 'DE', 'CZ'], 'neighbours an hour apart, small states, and both banks of a border: Vienna · Bratislava, Vaduz, San Marino, Detroit · Windsor, Zittau · Hrádek');
    eq(at(41.9025, 12.4533), 'IT', 'its limit, said plainly: a state smaller than a cell (the Vatican, 0.4 km²) is its neighbour’s');
    eq([at(30, -40), at(-75, 0), at(89, 0), at(NaN, 0), at(51.34, 12.37 + 360)], [null, null, null, null, 'DE'], 'open sea, and off its latitudes: no country — never a guess');
    eq([grid.n, grid.codes.length - 1 > 200, grid.bytes.length < 450000], [64, true, true], 'cells of 1/64° (about a kilometre to a border); every country; under 450 kB');

    const gridLoader = async () => grid;
    const reverse = (address) => ({ status: 200, ok: true, json: async () => ({ address }) });
    // 1. No name service: nothing is sent, the country is known.
    {
      const t = make(() => answer(200, { elements: [] }));
      t.client.countryGrid = gridLoader; t.client.langs = () => ['en'];
      const c = await t.client.areaCodes(-12.05, -77.04);
      eq([c.country, c.countryName, c.subdivisions, c.source, c.partial, t.calls.length], ['PE', 'Peru', [], 'grid', true, 0], 'Lima with no name service: Peru, from the grid — no request of any kind');
      t.client.langs = () => ['de'];
      eq((await t.client.areaCodes(-12.05, -77.04)).countryName, 'Peru', 'named in the reader’s language (the browser’s own names)');
      eq((await t.client.areaCodes(35.68, 139.76)).countryName, 'Japan', '… Japan');
      const sea = await t.client.areaCodes(30, -40);
      eq([sea.country, sea.subdivisions, t.calls.length], [null, [], 0], 'the open sea: no region, nothing asked — the app goes on without');
      t.client.countryGrid = async () => null;
      eq([(await t.client.areaCodes(-12.05, -77.04)).country, t.calls.length], [null, 0], 'the grid missing (an old cached app): no region, still nothing asked');
    }
    // 2. A baked layer names its own regions: exact, complete, first.
    {
      const layer = new FoodLayer({ baseUrl: 'https://layer.example/food/', fetchImpl: async () => ({ ok: true, json: async () => ({ format: 1, tiles: [], polys: [[[12, 50], [15, 50], [15, 52], [12, 52]], [[-95, 41], [-74, 41], [-74, 57], [-95, 57]]],
        regions: [{ country: 'DE', subdivisions: [{ code: 'DE-SN', name: 'Saxony', level: 4 }], polys: [0] }, { country: 'CA', subdivisions: [{ code: 'CA-ON', name: 'Ontario', level: 4 }], polys: [1] }] }) }) });
      const t = make(() => answer(200, { elements: [] }));
      let asked = 0;
      t.client.layer = layer; t.client.countryGrid = gridLoader; t.client.langs = () => ['en']; t.client.regionService = async () => { asked++; return null; };
      const c = await t.client.areaCodes(51.34, 12.37);
      eq([c.country, c.countryName, c.subdivision, c.subdivisionName, c.source, c.partial, asked, t.calls.length], ['DE', 'Germany', 'DE-SN', 'Saxony', 'baked', undefined, 0, 0], 'Leipzig in a baked layer: Germany · Saxony from the layer’s own record — the name service is not even consulted');
      eq([(await t.client.areaCodes(43.65, -79.38)).subdivision, layer.regionAt(48.85, 2.35)], ['CA-ON', null], 'Toronto: Ontario; Paris is not the layer’s to answer');
      const old = new FoodLayer({ baseUrl: 'https://old.example/food/', fetchImpl: async () => ({ ok: true, json: async () => ({ format: 1, tiles: [], polys: [[[12, 50], [15, 50], [15, 52], [12, 52]]] }) }) });
      t.client.layer = old;
      eq([(await t.client.areaCodes(51.34, 12.37)).source, asked], ['grid', 1], 'a bake from before the record: the grid answers (the country), and the service may fill in the region');
    }
    // 3. The name service, set, on and agreed to: asked once per cell, kept a year.
    {
      const t = make(() => answer(200, { elements: [] }));
      const sent = [];
      const prefs = { routeConsent: { 'names.example': '2026-11-17' }, nameSearchUrl: 'https://names.example/search' };
      let script = () => reverse({ country_code: 'pe', country: 'Peru', state: 'Lima', 'ISO3166-2-lvl4': 'PE-LMA' });
      const svc = new RouteServices({ prefs: () => prefs, now: () => t.now, sleep: async (ms) => { t.now += ms; }, fetchImpl: async (url) => { sent.push(String(url)); return script(); } });
      t.client.countryGrid = gridLoader; t.client.langs = () => ['en'];
      t.client.regionService = (lat, lon) => (serviceOn(prefs, 'names') && hasConsent(prefs, 'names.example') ? svc.region(lat, lon, 'en') : null);
      const lat = -13.52, lon = -71.97; // Cusco — a cell no other test asks about (the store is shared)
      const c = await t.client.areaCodes(lat, lon);
      eq([c.country, c.subdivision, c.subdivisionName, c.source, sent.length], ['PE', 'PE-LMA', 'Lima', 'service', 1], 'the grid knows only the country: the service is asked for the region — one request');
      eq(sent[0], `https://names.example/reverse?format=jsonv2&zoom=10&addressdetails=1&accept-language=en&lat=-13.52&lon=-71.97`, 'what is sent: the middle of the searched area rounded to 0.01° (about 1 km), a language — to the address set in Settings, nothing else');
      await t.client.areaCodes(lat + 0.01, lon + 0.01);
      t.now += 300 * 86400000;
      await t.client.areaCodes(lat, lon);
      eq(sent.length, 1, 'the same area again, the same day and 300 days on: from the device');
      eq([t.calls.length, LIVE.regionTtlMs >= 365 * 86400000], [0, true], 'Overpass is never asked where a place is; an answer is kept a year');
      // Its failure costs nothing more, and is not repeated at once.
      script = () => ({ status: 503, ok: false, json: async () => ({}) });
      const lat2 = -16.4, lon2 = -71.54; // Arequipa
      const f = await t.client.areaCodes(lat2, lon2);
      eq([f.country, f.source, sent.length], ['PE', 'grid', 2], 'the service failing: the country from the grid stands; one try');
      await t.client.areaCodes(lat2, lon2);
      eq(sent.length, 2, 'the same cell again within ten minutes: nothing is sent');
      t.online = false; await t.client.areaCodes(-8.11, -79.03); t.online = true;
      eq(sent.length, 2, 'with no network nothing is sent');
      // Withdrawn, switched off, or an address that is not a …/search one: never asked.
      delete prefs.routeConsent['names.example'];
      await t.client.areaCodes(-8.11, -79.03);
      prefs.routeConsent['names.example'] = '2026-11-17'; prefs.nameAsk = false;
      await t.client.areaCodes(-8.11, -79.03);
      eq(sent.length, 2, 'consent withdrawn, or the switch off: nothing is sent — the app goes on with what the device knows');
      prefs.nameAsk = true; prefs.nameSearchUrl = 'https://other.example/api/geocode';
      let off = null; try { await svc.region(1, 2); } catch (e) { off = e; }
      eq([off?.kind, regionLookupUrl('https://other.example/api/geocode', 1, 2), sent.length], ['off', '', 2], 'a server whose address is not a “search” one is asked for names only');
      eq(codesFromReverse({ address: { country_code: 'gb', country: 'United Kingdom', state: 'England', county: 'Cornwall', 'ISO3166-2-lvl4': 'GB-ENG', 'ISO3166-2-lvl6': 'GB-CON' } }).subdivisions.map((x) => [x.code, x.name]), [['GB-ENG', 'England'], ['GB-CON', 'Cornwall']], 'every level it names is kept, broadest first');
    }
  }

  section('kept areas: live places held like a small baked region');
  {
    const g = ground(2, 2);
    const t = make(() => answer(200, { elements: [el1(21, g.mid(0, 0).lat, g.mid(0, 0).lon), el1(22, g.mid(1, 1).lat, g.mid(1, 1).lon)] }));
    await t.client.loadBounds(g.bounds);
    const before = (await keptAreas(db)).length;
    const rec = await keepArea({ name: 'Test town', bounds: g.bounds, now: t.now }, db);
    eq([rec.name, rec.places, rec.tiles.length, (await keptAreas(db)).length - before], ['Test town', 2, 4, 1], 'keeping marks the four tiles and lists the area — without a request');
    eq(t.calls.length, 1, 'still one request');
    t.now += 400 * 24 * 3600 * 1000; t.online = false;
    const r = await t.client.loadBounds(g.bounds);
    eq([r.elements.length, r.requests, t.calls.length], [2, 0, 1], 'a year later with no network: the kept places are there, nothing is sent');
    t.online = true;
    const other = ground(1, 1); await t.client.loadBounds(other.bounds);
    const stayed = await clearUnkept(db);
    ok(stayed >= 4 && (await db.get('tiles', tileKey(g.x0, g.y0)))?.kept === true && (await db.get('tiles', tileKey(other.x0, other.y0))) === undefined, '"Clear cached map data" spares kept areas and clears the rest');
    const calls = t.calls.length;
    const forced = await t.client.loadBounds(g.bounds, { force: true });
    ok(forced.requests === 1 && t.calls.length === calls + 1 && (await db.get('tiles', tileKey(g.x0, g.y0))).kept === true, 'a refresh a person asks for fetches once and the area stays kept');
    await removeKept(rec.id, db);
    ok((await db.get('tiles', tileKey(g.x0, g.y0))).kept === undefined && !(await keptAreas(db)).some((k) => k.id === rec.id), 'removing it makes the tiles ordinary cache again');
    await clearUnkept(db);
  }

  section('the food layer: bundled, or the public host\'s when newer');
  {
    eq(HOSTED_LAYER, 'https://jimbonesgit.github.io/eumaps-layer/food/', 'the public address (never the private account)');
    ok(!HOSTED_LAYER.includes('jg' + 'b2'), 'no private account in the default');
    const idx = (baked) => ({ format: 1, baked, tiles: ['1/1'] });
    const mk = (answers) => { const asked = []; return { asked, fetchImpl: async (u) => { asked.push(u); const a = answers[u.replace(/index\.json$/, '')]; if (a === 'down') throw new TypeError('offline'); return a ? { ok: true, json: async () => a } : { ok: false, status: 404, json: async () => null }; } }; };
    let f = mk({ './food/': idx('2026-11-17'), [HOSTED_LAYER]: idx('2026-12-01') });
    let l = new FoodLayer({ baseUrl: './food/', hostedUrl: HOSTED_LAYER, fetchImpl: f.fetchImpl });
    await l.load();
    eq([l.baseUrl, l.index.baked], [HOSTED_LAYER, '2026-12-01'], 'a newer published bake wins');
    f = mk({ './food/': idx('2026-11-17'), [HOSTED_LAYER]: idx('2026-11-17') });
    l = new FoodLayer({ baseUrl: './food/', hostedUrl: HOSTED_LAYER, fetchImpl: f.fetchImpl }); await l.load();
    eq(l.baseUrl, './food/', 'the same bake: the one the app carries');
    f = mk({ './food/': idx('2026-11-17'), [HOSTED_LAYER]: 'down' });
    l = new FoodLayer({ baseUrl: './food/', hostedUrl: HOSTED_LAYER, fetchImpl: f.fetchImpl }); await l.load();
    eq([l.baseUrl, l.index?.baked], ['./food/', '2026-11-17'], 'no connection: the bundled layer');
    f = mk({ [HOSTED_LAYER]: idx('2026-11-01') });
    l = new FoodLayer({ baseUrl: './food/', hostedUrl: HOSTED_LAYER, fetchImpl: f.fetchImpl }); await l.load();
    eq(l.baseUrl, HOSTED_LAYER, 'nothing bundled (the web build): the published layer');
    f = mk({});
    l = new FoodLayer({ baseUrl: './food/', hostedUrl: HOSTED_LAYER, fetchImpl: f.fetchImpl }); await l.load();
    eq(l.index, null, 'nothing anywhere (not published yet): no layer, live servers as before');
    f = mk({ 'https://mine.example/food/': idx('2026-01-01'), [HOSTED_LAYER]: idx('2026-12-01') });
    l = new FoodLayer({ baseUrl: 'https://mine.example/food/', fetchImpl: f.fetchImpl }); await l.load();
    eq([l.baseUrl, f.asked.length], ['https://mine.example/food/', 1], 'an address set in Settings is the layer — the public host is not asked');
  }
}

function finish() {
  const summary = `${pass} passed, ${fail} failed`;
  out.push(`\n${summary}`);
  document.getElementById('out').textContent = out.join('\n');
  document.title = `${fail ? 'FAIL' : 'PASS'} ${summary}`;
}

main().catch((e) => { out.push(`\nCRASH ${e.stack || e}`); fail++; finish(); });

// ── opening_hours against the OSM specification (2026-11-20, "a lot of hours are also wrong") ──
function hoursSpecTests() {
  section('hours: the specification');
  const at = (y, m, d, h, mi = 0) => new Date(y, m - 1, d, h, mi); // local clock, months 1-12
  const st = (v, now, pos) => evaluate(parseOpeningHours(v, pos), now);
  // 2026-11-20 is a Friday.
  // Past midnight.
  eq(st('Fr 18:00-02:00', at(2026, 11, 20, 23, 0)), { state: 'open', until: 1560, uncertain: false }, 'Fr 18:00-02:00 at Friday 23:00: open until 02:00');
  eq(st('Fr 18:00-02:00', at(2026, 11, 21, 1, 30)), { state: 'open', until: 120, uncertain: false }, '… and at Saturday 01:30 (Friday night)');
  eq(st('Fr 18:00-02:00', at(2026, 11, 21, 2, 0)).state, 'closed', '… shut at 02:00');
  eq(st('Fr 18:00-02:00; Sa off', at(2026, 11, 21, 1, 0)).state, 'open', '"Sa off" does not cut Friday night short');
  eq(st('Fr 18:00-02:00; Sa 00:00-03:00 off', at(2026, 11, 21, 1, 0)).state, 'closed', 'a Saturday rule with its own times does');
  eq(st('Mo-Su 18:00-26:00', at(2026, 11, 21, 1, 0)).state, 'open', 'extended hours (26:00) run into the next morning');
  eq(st('Mo-Su 22:00-06:00', at(2026, 11, 20, 3, 0)).state, 'open', 'a night place at 03:00');
  // 24/7, all-day, the week round.
  eq(st('24/7', at(2026, 11, 20, 12)), { state: 'open', uncertain: false }, '24/7: open, no closing time to show');
  eq(st('Mo-Su 00:00-24:00', at(2026, 11, 20, 12)), { state: 'open', uncertain: false }, 'Mo-Su 00:00-24:00 is the same');
  eq(st('Mo-Fr 00:00-24:00', at(2026, 11, 18, 12)), { state: 'open', until: 1440 * 3, untilDay: 6, uncertain: false }, 'round the clock on weekdays: Wednesday open until Saturday 00:00');
  eq(st('24/7; Su off', at(2026, 11, 22, 12)).state, 'closed', '24/7 with a day off');
  eq(st('Mo-Fr 10:00-18:00; We off', at(2026, 11, 18, 12)).state, 'closed', '"off" closes the day');
  eq(st('Mo-Fr 10:00-18:00; We closed', at(2026, 11, 18, 12)).state, 'closed', '"closed" is "off"');
  // Several ranges a day; comma vs semicolon.
  const lunch = parseOpeningHours('Mo-Fr 08:00-12:00,13:00-17:00');
  eq(evaluate(lunch, at(2026, 11, 20, 12, 30)), { state: 'closed', opens: 780 }, 'Mo-Fr 08:00-12:00,13:00-17:00: lunch break, opens 13:00');
  eq(evaluate(lunch, at(2026, 11, 20, 13, 30)), { state: 'open', until: 1020, uncertain: false }, '… afternoon until 17:00');
  eq(evaluate(lunch, at(2026, 11, 21, 10)), { state: 'closed', opens: 480, opensDay: 1 }, '… Saturday: opens Monday 08:00');
  eq(st('Mo-Su 10:00-14:00; Su 16:00-20:00', at(2026, 11, 22, 11)).state, 'closed', 'a normal rule (;) replaces what came before for its days');
  eq(st('Mo-Su 10:00-14:00, Su 16:00-20:00', at(2026, 11, 22, 11)).state, 'open', 'an additional rule (,) adds to it');
  eq(st('Mo-Su 10:00-14:00, Su 16:00-20:00', at(2026, 11, 22, 17)).state, 'open', '… both spans on Sunday');
  eq(st('Mo-Fr 08:00-18:00, We 12:00-14:00 off', at(2026, 11, 18, 13)).state, 'closed', 'an additional "off" with times closes only those');
  eq(st('Mo-Fr 08:00-18:00, We 12:00-14:00 off', at(2026, 11, 18, 15)).state, 'open', '… and leaves the rest');
  eq(st('Mo-Fr 10:00-18:00 Sa 10:00-14:00', at(2026, 11, 21, 11)).state, 'open', 'a missing ";" before a new weekday is read as one');
  // Fallback.
  eq(st('Mo-Fr 08:00-12:00 || "by appointment"', at(2026, 11, 20, 9)).state, 'open', '"||": the rule before it speaks first');
  eq(st('Mo-Fr 08:00-12:00 || "by appointment"', at(2026, 11, 20, 15)), { state: 'unknown', comment: 'by appointment' }, '… elsewhere the fallback: unknown, with its comment');
  eq(st('Mo-Fr 08:00-12:00 || closed', at(2026, 11, 21, 9)).state, 'closed', '"|| closed"');
  // Modifiers, comments.
  eq(st('Mo-Fr 10:00-18:00; Sa unknown "call ahead"', at(2026, 11, 21, 12)), { state: 'unknown', comment: 'call ahead' }, '"unknown" with a comment');
  eq(st('Mo-Fr 10:00-18:00 "kitchen until 17:00"', at(2026, 11, 20, 12)).state, 'open', 'a comment after the times is kept, not fatal');
  eq(weekHours(parseOpeningHours('Mo-Fr 10:00-18:00 "kitchen until 17:00"'), at(2026, 11, 20, 12))[0], { day: 5, text: '10:00–18:00 (kitchen until 17:00)' }, '… and shown in the week');
  eq(st('"by appointment"', at(2026, 11, 20, 12)), { state: 'unknown', comment: 'by appointment' }, 'only a comment: unknown');
  eq(st('Mo-Fr 10:00-18:00 open', at(2026, 11, 20, 12)).state, 'open', '"open" modifier');
  // Holidays (unknowable here).
  eq(parseOpeningHours('PH off'), null, 'holidays alone say nothing about ordinary days');
  eq(st('Mo-Fr 09:00-17:00; PH off', at(2026, 12, 25, 12)).state, 'open', 'PH: a holiday rule never applies (holidays are not known here)');
  eq(st('Mo-Fr,PH 09:00-17:00', at(2026, 11, 20, 12)).state, 'open', '"Mo-Fr,PH" reads as Mo-Fr');
  eq(st('Mo-Sa 09:00-17:00; SH Sa off', at(2026, 11, 21, 12)).state, 'open', 'SH (school holidays) likewise');
  // Months, dates, weeks, years, Easter, nth weekdays.
  eq(st('Apr-Oct Mo-Su 10:00-18:00; Nov-Mar Mo-Fr 11:00-16:00', at(2026, 11, 21, 12)).state, 'closed', 'winter rule: Saturday shut in November');
  eq(st('Apr-Oct Mo-Su 10:00-18:00; Nov-Mar Mo-Fr 11:00-16:00', at(2026, 7, 18, 12)).state, 'open', 'summer rule: Saturday open in July');
  eq(st('Nov-Feb 10:00-16:00', at(2026, 1, 15, 12)).state, 'open', 'a season across the year end (Nov-Feb) in January');
  eq(st('Nov-Feb 10:00-16:00', at(2026, 6, 15, 12)).state, 'unknown', '… outside it: unknown');
  eq(st('Mo-Su 10:00-20:00; Dec 25 off', at(2026, 12, 25, 12)).state, 'closed', 'Dec 25 off');
  eq(st('Mo-Su 10:00-20:00; Dec 25 off', at(2026, 12, 24, 12)).state, 'open', '… not on the 24th');
  eq(st('Mo-Su 10:00-20:00; Dec 24-26 off', at(2026, 12, 26, 12)).state, 'closed', 'Dec 24-26 off');
  eq(st('Mo-Su 10:00-20:00; Dec 25,26 off', at(2026, 12, 26, 12)).state, 'closed', 'Dec 25,26: a bare day after a comma keeps its month');
  eq(st('Mo-Su 10:00-20:00; Dec 24-Jan 06 off', at(2027, 1, 3, 12)).state, 'closed', 'a date range across the year end');
  eq(st('Mo-Su 10:00-20:00; Dec 24 10:00-14:00', at(2026, 12, 24, 15)).state, 'closed', 'Christmas Eve short hours');
  eq(st('Apr 30-Sep 30 Mo-Sa 18:00-24:00', at(2026, 7, 1, 20)).state, 'open', 'dates inside months (Apr 30-Sep 30)');
  eq(st('Apr 30-Sep 30 Mo-Sa 18:00-24:00', at(2026, 4, 29, 20)).state, 'unknown', '… the day before the season');
  eq(st('2026 Dec 24 off; Mo-Su 10:00-20:00', at(2026, 12, 24, 12)).state, 'open', 'a later normal rule overrides an earlier dated one');
  eq(st('Mo-Su 10:00-20:00; 2026 Dec 24 off', at(2026, 12, 24, 12)).state, 'closed', 'a dated year: that year…');
  eq(st('Mo-Su 10:00-20:00; 2026 Dec 24 off', at(2027, 12, 24, 12)).state, 'open', '… not the next');
  eq(st('Mo-Su 10:00-20:00; 2027 off', at(2027, 3, 3, 12)).state, 'closed', 'a whole year off');
  eq(st('week 01-26 Mo-Fr 09:00-17:00; week 27-53 Mo-Fr 10:00-16:00', at(2026, 11, 20, 9, 30)).state, 'closed', 'ISO weeks: week 47 is in the second rule');
  eq(st('week 2-52/2 Mo 10:00-12:00', at(2026, 11, 16, 11)).state, 'closed', 'every second week: week 47 is odd');
  eq(st('week 2-52/2 Mo 10:00-12:00', at(2026, 11, 23, 11)).state, 'open', '… week 48 is even');
  eq(easter(2026), [3, 5], 'Easter 2026 is 5 April');
  eq(easter(2027), [2, 28], 'Easter 2027 is 28 March');
  eq(st('Mo-Su 10:00-18:00; easter off', at(2026, 4, 5, 12)).state, 'closed', 'easter off');
  eq(st('Mo-Su 10:00-18:00; easter +1 day off', at(2026, 4, 6, 12)).state, 'closed', 'Easter Monday (easter +1 day)');
  eq(st('Mo-Su 10:00-18:00; easter +1 day off', at(2026, 4, 7, 12)).state, 'open', '… not the Tuesday');
  eq(st('Sa[1] 09:00-13:00', at(2026, 11, 7, 10)).state, 'open', 'Sa[1]: the first Saturday');
  eq(st('Sa[1] 09:00-13:00', at(2026, 11, 14, 10)).state, 'closed', '… not the second');
  eq(st('Su[-1] 10:00-16:00', at(2026, 11, 29, 12)).state, 'open', 'Su[-1]: the last Sunday of the month');
  eq(st('Su[-1] 10:00-16:00', at(2026, 11, 22, 12)).state, 'closed', '… not the one before');
  eq(st('Mo[1,3] 10:00-12:00', at(2026, 11, 16, 11)).state, 'open', 'Mo[1,3]: the third Monday');
  // The sun.
  const leipzig = { lat: 51.34, lon: 12.37 };
  const sunJune = sunTimes(51.34, 12.37, 2026, 5, 21, 120), sunDec = sunTimes(51.34, 12.37, 2026, 11, 21, 60);
  ok(Math.abs(sunJune.sunrise - (4 * 60 + 56)) <= 6 && Math.abs(sunJune.sunset - (21 * 60 + 33)) <= 6, `Leipzig midsummer: sunrise ≈04:56, sunset ≈21:33 (got ${sunJune.sunrise}, ${sunJune.sunset})`);
  ok(Math.abs(sunDec.sunrise - (8 * 60 + 13)) <= 6 && Math.abs(sunDec.sunset - (16 * 60 + 4)) <= 6, `Leipzig midwinter: sunrise ≈08:13, sunset ≈16:04 (got ${sunDec.sunrise}, ${sunDec.sunset})`);
  ok(sunDec.dawn < sunDec.sunrise && sunDec.dusk > sunDec.sunset, 'dawn before sunrise, dusk after sunset');
  const summer = (h, mi) => { const d = at(2026, 6, 21, h, mi); d.utcOffsetMin = 120; return d; };
  eq(evaluate(parseOpeningHours('sunrise-sunset', leipzig), summer(21, 0)).state, 'open', 'sunrise-sunset in Leipzig at 21:00 in June: open');
  eq(evaluate(parseOpeningHours('sunrise-sunset', leipzig), summer(22, 0)).state, 'closed', '… 22:00: closed');
  eq(evaluate(parseOpeningHours('(sunset-01:00)-24:00', leipzig), summer(21, 0)).state, 'open', '(sunset-01:00)-24:00: open from 20:33');
  eq(evaluate(parseOpeningHours('(sunset-01:00)-24:00', leipzig), summer(20, 0)).state, 'closed', '… not yet at 20:00');
  eq(evaluate(parseOpeningHours('sunrise-sunset'), at(2026, 6, 21, 12)), { state: 'open', until: 1080, uncertain: true }, 'with no position the sun is the customary 06:00–18:00, flagged uncertain');
  eq(st('Mo-Su sunset-sunrise', summer(23, 0), leipzig).state, 'open', 'sunset-sunrise runs over midnight');
  // Spelling the spec tolerates.
  eq(st('Mon-Fri 10:00-18:00', at(2026, 11, 20, 12)).state, 'open', '"Mon-Fri"');
  eq(st('MO-FR 10:00-18:00', at(2026, 11, 20, 12)).state, 'open', '"MO-FR"');
  eq(st('Monday-Friday 10:00-18:00', at(2026, 11, 20, 12)).state, 'open', '"Monday-Friday"');
  eq(st('Sa-Mo 10:00-14:00', at(2026, 11, 22, 12)).state, 'open', 'a weekday range across the week end (Sa-Mo)');
  eq(st('Mo-Fr 10:00−18:00', at(2026, 11, 20, 12)).state, 'open', 'a minus sign as the dash');
  eq(parseOpeningHours('Mo-Fr 9-17 Uhr'), null, 'not the format: unknown, never a guess');
  eq(parseOpeningHours('Mo-Fr 10:00'), null, 'a point in time is not opening hours');
  // Display: open now / closes at / opens at, and the week.
  const show = (v, now) => hoursLabel({ hours: evaluate(parseOpeningHours(v), now), place: { hoursRaw: v } })?.textContent;
  eq(show('24/7', at(2026, 11, 20, 12)), 'open 24 hours', '24/7 says "open 24 hours", not "until 00:00"');
  eq(show('Mo-Fr 00:00-24:00', at(2026, 11, 18, 12)), 'open until Sat 00:00', 'a closing days away names the day');
  eq(show('Fr 18:00-02:00', at(2026, 11, 20, 23)), 'open until 02:00', 'past midnight: closes 02:00');
  eq(show('Mo-Fr 08:00-12:00,13:00-17:00', at(2026, 11, 20, 12, 30)), 'closed · opens 13:00', 'opens later today');
  eq(show('Mo-Fr 08:00-12:00,13:00-17:00', at(2026, 11, 20, 18)), 'closed · opens Mon 08:00', 'opens another day');
  eq(weekHours(parseOpeningHours('Mo-Fr 08:00-12:00,13:00-17:00; Sa 10:00-02:00; Su off'), at(2026, 11, 20, 12)).map((r) => r.text),
    ['08:00–12:00, 13:00–17:00', '10:00–02:00', 'closed', '08:00–12:00, 13:00–17:00', '08:00–12:00, 13:00–17:00', '08:00–12:00, 13:00–17:00', '08:00–12:00, 13:00–17:00'], 'the week from today, past-midnight spans as written');
  eq(weekHours(parseOpeningHours('Mo-Su 10:00-20:00; Dec 25 off'), at(2026, 12, 23, 12)).map((r) => r.text).slice(0, 3), ['10:00–20:00', '10:00–20:00', 'closed'], 'the week shows a dated closing');
  eq(weekHours(parseOpeningHours('24/7'), at(2026, 12, 23, 12))[0].text, '00:00–24:00', '24/7 in the week');
  // The place's clock and daylight saving.
  {
    const t = new Date(Date.UTC(2026, 2, 29, 0, 30)); // Berlin springs forward at 01:00 UTC
    eq([nowIn('Europe/Berlin', t).getHours(), nowIn('Europe/Berlin', t).utcOffsetMin], [1, 60], 'Berlin before the change: 01:30, UTC+1');
    const t2 = new Date(Date.UTC(2026, 2, 29, 1, 30));
    eq([nowIn('Europe/Berlin', t2).getHours(), nowIn('Europe/Berlin', t2).utcOffsetMin], [3, 120], 'after it: 03:30, UTC+2');
    eq(evaluate(parseOpeningHours('Su 03:00-04:00'), nowIn('Europe/Berlin', t2)).state, 'open', 'the wall clock after the change is what the hours mean');
    const bkk = nowIn('Asia/Bangkok', new Date(Date.UTC(2026, 10, 20, 14, 0))); // 21:00 Friday in Bangkok
    eq(evaluate(parseOpeningHours('Mo-Fr 17:00-23:00'), bkk).state, 'open', 'Bangkok 21:00: open, whatever the phone\'s zone');
    eq(nowIn('Asia/Bangkok', new Date(Date.UTC(2026, 10, 20, 14, 0))).utcOffsetMin, 420, 'Bangkok is UTC+7');
    const auck = nowIn('Pacific/Auckland', new Date(Date.UTC(2026, 10, 20, 12, 0))); // Saturday 01:00 in Auckland (NZDT)
    eq(evaluate(parseOpeningHours('Fr 18:00-02:00'), auck).state, 'open', 'Auckland: the place\'s Friday night, not the phone\'s Friday noon');
    const s0 = nowIn('Europe/Berlin', new Date(Date.UTC(2026, 10, 20, 11, 0)));
    ok(openThrough(parseOpeningHours('Mo-Fr 10:00-18:00'), s0, 120), 'openThrough keeps the place\'s clock');
  }
}
