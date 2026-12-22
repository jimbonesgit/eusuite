// Beyond food (part of tests/engine.test.js's run): everyday words → kinds of place in
// English and German, things → the places that likely have them (with strengths), likely
// against tagged evidence, prominence, the ONE query of a kind or name search, the baked
// gazetteer, the ask before the place-name server — and that none of it moves a food search.
// Nothing here leaves the machine: every answer is scripted.

import { Knowledge, tagMatch, STRENGTHS } from '../web/src/knowledge.js';
import { placeFromOsm, setGeneralKinds, placeFromTile, placeFromLabel, KINDS } from '../web/src/places.js';
import { parseQuery, applyChipOverrides, searchPlaces, DEFAULT_FILTERS, SOURCES, TIER } from '../web/src/search.js';
import { OverpassClient, buildQuery, buildFoodQuery, kindStatements, nameStatement, generalKey, tilesForBounds, tileBounds, lonToX, latToY, planRequest, LIVE } from '../web/src/overpass.js';
import { Gazetteer, fold, nameTokens, matchNames, countryEntries, worldEntries, samePlace } from '../web/src/names.js';
import { ROUTE, RouteServices, RouteError, serviceOn, serviceUrl, hasConsent, consentText, nameSearchUrl, parseNameSearch } from '../web/src/route.js';
import { rankOf, legendLines, DOT } from '../web/src/markers.js';
import { renderRow, renderPlaceCard, evidenceBadge, whatLeaves, renderQuickKinds, renderKindsSheet, kindWords } from '../web/src/ui.js';
import { keepArea } from '../web/src/keep.js';

export async function generalTests({ ok, eq, section, K, foodPlaces, WED_NOON }) {
  setGeneralKinds(K);
  const chipsOf = (text) => parseQuery(text, K).chips;
  const has = (text, type, ref) => chipsOf(text).find((c) => c.type === type && c.ref === ref);
  const kindsOf = (text) => chipsOf(text).filter((c) => c.type === 'kind').map((c) => c.ref).sort();

  section('beyond food: the knowledge is data, in two languages');
  ok(K.gkinds.size >= 140, `${K.gkinds.size} kinds of place beyond food`);
  ok(K.offers.size >= 90, `${K.offers.size} things and facilities`);
  ok(K.generalWords.size >= 3000, `${K.generalWords.size} words and phrases`);
  eq(K.languages.slice(0, 2), ['en', 'de'], 'English and German first');
  ok(K.languages.length >= 26 && K.languages.every((l) => K.files.get(l).lang === l), `${K.languages.length} languages, each one file`);
  eq(K.groups.map((g) => g.id), ['everyday', 'transport', 'shops', 'sights', 'leisure', 'health', 'stay', 'services', 'worship'], 'groups in the order people need them, not the alphabet');
  ok(K.quickFood[0] === 'restaurant' && K.quickFood.every((k) => !K.gkinds.has(k)), 'the kinds offered before a search are food kinds');
  ok(!K.gkinds.has('bakery') && !K.gkinds.has('supermarket') && !K.gkinds.has('cafe'), 'food kinds stay food kinds');

  section('beyond food: everyday words → kinds (en / de)');
  for (const [word, kind] of [['cash machine', 'atm'], ['ATM', 'atm'], ['bank machine', 'atm'], ['Geldautomat', 'atm'], ['loo', 'toilets'], ['WC', 'toilets'], ['restroom', 'toilets'], ['Toilette', 'toilets'],
    ['hardware', 'hardware'], ['DIY', 'hardware'], ['Baumarkt', 'hardware'], ['bookshop', 'books'], ['Buchhandlung', 'books'], ['bike shop', 'bicycle'], ['Fahrradladen', 'bicycle'],
    ['petrol', 'fuel'], ['gas station', 'fuel'], ['Tankstelle', 'fuel'], ['station', 'station'], ['Bahnhof', 'station'], ['Hauptbahnhof', 'station'], ['playground', 'playground'], ['Spielplatz', 'playground'],
    ['museum', 'museum'], ['Museen', 'museum'], ['library', 'library'], ['Bücherei', 'library'], ['town hall', 'townhall'], ['Rathaus', 'townhall'], ['Polizei', 'police'], ['dentist', 'dentist'], ['Zahnarzt', 'dentist'],
    ['hotel', 'hotel'], ['Jugendherberge', 'hostel'], ['church', 'church'], ['Moschee', 'mosque'], ['swimming pool', 'swimming_pool'], ['Freibad', 'swimming_pool'], ['Packstation', 'parcel_locker'], ['Ladesäule', 'charging_station'],
    ['Krankenhaus', 'hospital'], ['Kino', 'cinema'], ['Schloss', 'castle'], ['Friseur', 'hairdresser'], ['Schlüsseldienst', 'locksmith'], ['Trinkwasser', 'drinking_water'], ['Briefkasten', 'post_box'], ['Sehenswürdigkeiten', 'attraction']]) {
    ok(has(word, 'kind', kind)?.general, `“${word}” → ${KINDS[kind]}`);
  }
  eq(kindsOf('Apotheke'), ['pharmacy'], 'Apotheke is a pharmacy — not a Drogerie');
  eq(kindsOf('Drogerie'), ['chemist'], 'Drogerie is a drugstore — not an Apotheke');
  ok(has('chemist', 'kind', 'pharmacy')?.weight > has('chemist', 'kind', 'chemist')?.weight, '“chemist” is a pharmacy first, a drugstore second');
  ok(has('drugstore', 'kind', 'chemist')?.weight > has('drugstore', 'kind', 'pharmacy')?.weight, '“drugstore” the other way round');
  eq(kindsOf('Haltestelle'), ['bus_stop', 'tram_stop'], 'Haltestelle: a bus stop or a tram stop');
  ok(has('gallery', 'kind', 'gallery')?.weight === 1 && has('gallery', 'kind', 'museum')?.weight < 1, 'gallery: a gallery, and loosely a museum');
  ok(has('Strassenbahn', 'kind', 'tram_stop') && has('Straßenbahn', 'kind', 'tram_stop'), 'ß or ss: the same word');
  ok(has('withdraw money', 'kind', 'atm') && has('withdraw money', 'thing', 'atm'), 'a need (“withdraw money”) brings the kind that answers it');
  // Food words keep the handling they had.
  ok(has('bakery', 'kind', 'bakery') && !chipsOf('bakery').some((c) => c.general), 'bakery stays a food search');
  ok(has('Lebensmittel', 'kind', 'supermarket') && !chipsOf('Lebensmittel').some((c) => c.general), 'Lebensmittel stays a food search');
  ok(!chipsOf('pizza').some((c) => c.general) && !chipsOf('late night').some((c) => c.general) && !chipsOf('pho, ramen').some((c) => c.general), 'pizza, late night, pho: nothing beyond food');
  ok(!has('bubble tea shop', 'kind', 'shop_other') && has('shop', 'kind', 'shop_other'), '“bubble tea shop” asks for bubble tea, “shop” for shops');
  ok(has('internet cafe', 'kind', 'internet_cafe') && !has('internet cafe', 'kind', 'cafe'), 'the longer phrase wins: an internet café is not a café search');
  const q1 = parseQuery('where can I buy batteries', K);
  ok(q1.chips.some((c) => c.type === 'thing' && c.ref === 'batteries') && q1.unknown.length === 0, 'a question’s filler words are not names to look for');
  eq(parseQuery('Thomaskirche', K).unknown, ['thomaskirche'], 'a word nobody knows is still unknown (a name)');

  section('beyond food: search by thing → kinds of place, each with a strength');
  for (const [word, thing] of [['batteries', 'batteries'], ['umbrella', 'umbrella'], ['sunscreen', 'sunscreen'], ['Sonnencreme', 'sunscreen'], ['stamps', 'stamps'], ['Briefmarken', 'stamps'], ['passport photo', 'passport_photo'],
    ['phone charger', 'phone_charger'], ['bike pump', 'bike_pump'], ['SIM card', 'sim_card'], ['painkillers', 'painkillers'], ['nappies', 'nappies'], ['diapers', 'nappies'], ['Windeln', 'nappies'], ['Kaffeebohnen', 'coffee_beans'],
    ['flowers', 'flowers'], ['keys cut', 'keys_cut'], ['Schlüssel nachmachen', 'keys_cut'], ['print a document', 'print_document'], ['charge my phone', 'charge_phone'], ['free wi-fi', 'wifi'], ['WLAN', 'wifi'], ['coffee beans', 'coffee_beans'],
    ['somewhere to sit', 'seat'], ['shelter from rain', 'rain_shelter'], ['Regenschirm', 'umbrella'], ['Fahrkarte', 'transit_ticket']]) {
    ok(has(word, 'thing', thing)?.general, `“${word}” → the thing ${thing}`);
  }
  const sun = K.offers.get('sunscreen');
  eq([sun.at.chemist, sun.at.pharmacy, sun.at.fuel], ['usually', 'usually', 'sometimes'], 'sunscreen: a drugstore usually, a petrol station sometimes');
  eq(K.offers.get('stamps').at.post_office, 'definition', 'stamps: a post office by definition');
  eq([K.strengthAt(K.offers.get('painkillers'), 'chemist', 'DE'), K.strengthAt(K.offers.get('painkillers'), 'chemist', 'GB'), K.strengthAt(K.offers.get('painkillers'), 'pharmacy', 'DE')], [null, 'usually', 'definition'], 'painkillers: a German Drogerie sells none; a British chemist usually; a pharmacy always');
  ok([...K.offers.values()].every((o) => Object.values(o.at).every((s) => STRENGTHS[s])), 'every strength is definition, usually or sometimes');
  ok(K.kindsNeeded(chipsOf('stamps')).has('post_office') && K.kindsNeeded(chipsOf('stamps')).has('vending_machine') && !K.kindsNeeded(chipsOf('stamps')).has('supermarket'), 'a thing search loads its likely kinds (and vending machines for their tags) — food kinds are already here');

  // ── a made-up centre: every kind of evidence in one place ──
  const C = { lat: 51.34, lon: 12.375 };
  let id = 9000;
  const at = (dLat, dLon, tags, type = 'node') => (type === 'node' ? { type, id: ++id, lat: C.lat + dLat, lon: C.lon + dLon, tags } : { type, id: ++id, center: { lat: C.lat + dLat, lon: C.lon + dLon }, tags });
  const els = [
    at(0.001, 0.001, { amenity: 'pharmacy', name: 'Löwen-Apotheke', opening_hours: 'Mo-Fr 08:00-18:30' }),
    at(0.012, 0.012, { amenity: 'pharmacy', name: 'Apotheke im Hauptbahnhof', wikidata: 'Q1', wikipedia: 'de:X', website: 'https://x.example' }),
    at(0.002, 0.000, { shop: 'chemist', name: 'dm', brand: 'dm' }),
    at(0.003, 0.001, { amenity: 'post_office', name: 'Postfiliale 520' }),
    at(0.003, 0.002, { shop: 'newsagent', name: 'Presse am Markt' }),
    at(0.001, 0.003, { amenity: 'toilets', fee: 'yes' }),
    at(0.004, 0.004, { shop: 'mall', name: 'Höfe am Brühl', toilets: 'yes', wikidata: 'Q2' }, 'way'),
    at(0.006, 0.006, { railway: 'station', name: 'Leipzig Hauptbahnhof', wikidata: 'Q3', wikipedia: 'de:Leipzig Hauptbahnhof', uic_ref: '8010205' }, 'way'),
    at(0.0005, 0.0005, { railway: 'halt', name: 'Leipzig Markt' }),
    at(0.002, 0.004, { amenity: 'bank', name: 'Sparkasse', atm: 'yes' }),
    at(0.002, 0.005, { amenity: 'bank', name: 'Privatbank ohne Automat', atm: 'no' }),
    at(0.002, 0.006, { amenity: 'bank', name: 'Volksbank' }),
    at(0.0015, 0.0015, { amenity: 'atm', operator: 'Sparkasse Leipzig' }),
    at(0.0005, 0.0010, { tourism: 'museum', name: 'Kleines Kaffeemuseum' }),
    at(0.010, 0.010, { tourism: 'museum', name: 'Museum der bildenden Künste', wikidata: 'Q4', wikipedia: 'de:MdbK', website: 'https://mdbk.example', heritage: '4' }, 'way'),
    at(0.005, 0.008, { tourism: 'museum', name: 'Zeitgeschichtliches Forum', wikidata: 'Q5' }),
    at(0.004, 0.002, { amenity: 'place_of_worship', religion: 'christian', denomination: 'lutheran', name: 'Thomaskirche', wikidata: 'Q6', wikipedia: 'de:Thomaskirche', heritage: '4' }, 'way'),
    at(0.003, 0.005, { shop: 'tailor', name: 'Schneiderei Fix' }),
    at(0.002, 0.002, { amenity: 'vending_machine', vending: 'stamps' }),
    at(0.0022, 0.0022, { amenity: 'vending_machine', vending: 'parking_tickets' }),
    at(0.001, 0.002, { amenity: 'cafe', name: 'Café Netz', internet_access: 'wlan' }),
    at(0.001, 0.0025, { amenity: 'cafe', name: 'Café Ohne' }),
    at(0.002, 0.003, { amenity: 'library', name: 'Stadtbibliothek' }),
    at(0.0012, 0.0012, { shop: 'supermarket', name: 'REWE', atm: 'yes' }),
    at(0.0014, 0.0030, { shop: 'supermarket', name: 'Konsum' }),
    at(0.0030, 0.0030, { amenity: 'restaurant', name: 'Zur Thomaskirche', cuisine: 'german' }),
    at(0.0001, 0.0001, { amenity: 'bar', name: 'Kümmel-Apotheke' }),
  ];
  const places = els.map(placeFromOsm).filter(Boolean);
  const named = (n) => places.find((p) => p.name === n);
  eq(places.length, els.length, 'every element is a place once the kinds are known');
  eq([named('Löwen-Apotheke').kind, named('dm').kind, named('Leipzig Hauptbahnhof').kind, named('Thomaskirche').kind, named('Schneiderei Fix').kind], ['pharmacy', 'chemist', 'station', 'church', 'tailor'], 'kinds from tags, the first rule in the file that fits');
  eq([named('Löwen-Apotheke').general, named('Café Netz').general, named('REWE').general], [true, undefined, undefined], 'only what is not food is marked general');
  eq(placeFromOsm({ type: 'node', id: 1, lat: 1, lon: 1, tags: { shop: 'funeral_directors', name: 'X' } }).detail, 'funeral directors', 'a shop of no listed kind is a Shop, and says which');
  eq(named('Thomaskirche').detail, 'lutheran', 'a church says its denomination');
  eq(places.find((p) => p.kind === 'toilets').label, 'Toilets', 'a place without a name is called by its kind');
  const ctx = (extra = {}) => ({ knowledge: K, now: WED_NOON, center: C, localCuisines: new Map(), googleRanks: new Map(), googleQuery: '', country: 'DE', ...extra });
  const run = (text, { pool = places, sort = 'evidence', c = ctx() } = {}) => { const p = parseQuery(text, K); return searchPlaces(pool, applyChipOverrides(p.chips, {}), { ...DEFAULT_FILTERS }, sort, { ...c, named: p.unknown.length > 0 }); };
  const names = (rs) => rs.map((r) => r.place.name || r.place.label);

  section('beyond food: places that are not food stay out of food searches');
  eq(names(run('')).sort(), ['Café Netz', 'Café Ohne', 'Konsum', 'Kümmel-Apotheke', 'REWE', 'Zur Thomaskirche'], 'no search: the food places, as ever');
  ok(run('cafe').every((r) => !r.place.general), 'a food kind search lists food places only');
  ok(run('late night').every((r) => !r.place.general) && run('german').every((r) => !r.place.general), 'a vibe or a cuisine never brings a pharmacy');
  ok(run('markt').length === 0 && run('Presse').some((r) => r.place.name === 'Presse am Markt'), 'a food word (“markt”) never lists a newsagent called “… am Markt”; a name nobody knows (“Presse”) does');

  section('beyond food: a kind search — it IS one, a tag says so, or it likely has one');
  const toilets = run('toilets');
  eq(names(toilets).slice(0, 2), ['Toilets', 'Höfe am Brühl'], 'toilets: the public toilets, then the mall whose tags state it');
  const mall = toilets.find((r) => r.place.name === 'Höfe am Brühl'), station = toilets.find((r) => r.place.name === 'Leipzig Hauptbahnhof');
  ok(mall.tier === TIER.ANSWER && mall.evidence.some((e) => e.source === SOURCES.OSM && e.text === 'toilets=yes' && e.tagged), 'toilets=yes is TAGGED evidence: source OSM, an answer');
  ok(station.tier === TIER.POSSIBLE && station.likely === 'usually' && station.evidence.some((e) => e.source === SOURCES.OURS && e.likely === 'usually' && /^Station: usually has toilets/.test(e.text)), `a station is LIKELY: “${station.evidence[0].text}”`);
  ok(mall.evidence[0].weight * mall.evidence[0].confidence > station.evidence[0].weight * station.evidence[0].confidence, 'likely evidence weighs visibly less than tagged');
  ok(toilets.findIndex((r) => r.tier !== TIER.ANSWER) > toilets.findIndex((r) => r.place.name === 'Höfe am Brühl'), 'every answer stands before every likely place');
  ok(toilets.some((r) => r.place.name === 'Café Ohne' && r.likely === 'usually'), 'a café likely has toilets too — food places can host');
  ok(toilets.every((r) => r.evidence.length && r.evidence.every((e) => e.source && e.text)), 'every result carries its evidence with a source');
  const atm = run('Geldautomat');
  eq(names(atm).slice(0, 3).sort(), ['REWE', 'Sparkasse', 'Sparkasse Leipzig'], 'cash: the machine itself and the places tagged atm=yes lead');
  ok(!atm.some((r) => r.place.name === 'Privatbank ohne Automat'), 'atm=no: the bank is left out');
  ok(atm.find((r) => r.place.name === 'Volksbank')?.likely === 'usually' && atm.find((r) => r.place.name === 'Konsum')?.likely === 'sometimes', 'an untagged bank usually, an untagged supermarket sometimes');
  ok(atm.findIndex((r) => r.place.name === 'Volksbank') < atm.findIndex((r) => r.place.name === 'Konsum'), '“usually” stands before “sometimes”');

  section('beyond food: a thing search is always LIKELY, with its reasoning');
  const sunny = run('sunscreen');
  const dm = sunny.find((r) => r.place.name === 'dm');
  ok(dm && dm.tier === TIER.POSSIBLE && dm.evidence[0].text.startsWith('Drugstore: usually sells sunscreen'), `“${dm?.evidence[0].text}”`);
  ok(sunny.every((r) => r.tier !== TIER.ANSWER && r.likely), 'no tag states sunscreen: nothing is listed as fact');
  const stamps = run('stamps');
  eq(names(stamps).slice(0, 3), ['Vending machine', 'Postfiliale 520', 'Presse am Markt'], 'stamps: the machine tagged vending=stamps (OSM), the post office (what it is for), the newsagent (usually)');
  ok(stamps[0].tier === TIER.ANSWER && stamps[0].evidence[0].source === SOURCES.OSM && stamps[1].likely === 'definition' && /what it is for/.test(stamps[1].evidence[0].text) && stamps[2].likely === 'usually', 'tagged, then by definition, then usually');
  ok(!stamps.some((r) => r.place.tags.vending === 'parking_tickets'), 'a machine that sells something else is not offered');
  const pain = run('painkillers'), painGb = run('painkillers', { c: ctx({ country: 'GB' }) });
  eq([pain.some((r) => r.place.kind === 'pharmacy'), pain.some((r) => r.place.name === 'dm'), painGb.some((r) => r.place.name === 'dm'), names(pain).join('|')], [true, false, true, 'Löwen-Apotheke|Apotheke im Hauptbahnhof'], 'painkillers: in Germany the pharmacy only; in Britain the chemist too');
  const wifi = run('free wi-fi');
  eq([wifi[0].place.name, wifi[0].tier, wifi[0].evidence.map((e) => e.text).join('|'), wifi.find((r) => r.place.name === 'Stadtbibliothek')?.likely, wifi.find((r) => r.place.name === 'Café Ohne')?.likely], ['Café Netz', TIER.ANSWER, 'internet_access=wlan', 'usually', 'usually'], 'free wi-fi: the café tagged internet_access=wlan answers; a library and the other café are likely');
  const emerg = run('Notdienst Apotheke').filter((r) => r.place.general);
  ok(emerg.length && emerg.every((r) => r.place.kind === 'pharmacy' && r.tier !== TIER.ANSWER && r.evidence.some((e) => e.likely === 'sometimes' && /cannot be inferred/.test(e.text))), 'a pharmacy’s emergency service is NOT inferable, and the result says so');

  section('beyond food: prominence orders sights; nearness orders everyday needs');
  eq(names(run('museum')), ['Museum der bildenden Künste', 'Zeitgeschichtliches Forum', 'Kleines Kaffeemuseum'], 'museum: the major ones lead, though the small one is nearest');
  ok(K.prominence(named('Museum der bildenden Künste')).score > K.prominence(named('Zeitgeschichtliches Forum')).score && K.prominence(named('Kleines Kaffeemuseum')).score < 0.5, 'prominence from Wikidata, Wikipedia, heritage listing, a website');
  ok(run('museum')[0].evidence.some((e) => e.info && /well known: .*Wikidata/.test(e.text)), 'and the result says why it is well known');
  eq(names(run('museum', { sort: 'nearest' }))[0], 'Kleines Kaffeemuseum', 'sorted Nearest, the nearest museum leads');
  eq(names(run('Apotheke')), ['Löwen-Apotheke', 'Apotheke im Hauptbahnhof', 'Kümmel-Apotheke'], 'pharmacy: the nearest first, whatever the other’s Wikipedia article — and both before the nearer bar that is only CALLED Apotheke');
  eq(names(run('Bahnhof')), ['Leipzig Hauptbahnhof', 'Leipzig Markt'], 'station: the hub before the nearer halt');
  ok(K.prominence(named('Café Netz')).score === 0 || !named('Café Netz').general, 'food places are not weighed for prominence');
  const byName = run('Thomaskirche');
  eq(names(byName).slice(0, 2), ['Thomaskirche', 'Zur Thomaskirche'], 'a name search: the church (prominent) before the restaurant named after it');
  const lg = legendLines({ hasQuery: true, sort: 'evidence', mode: 'around', fromMe: false, general: true, likely: 3 });
  ok(/Match strength first/.test(lg.find((l) => l[0] === 'Order')[1]) && /prominent/.test(lg.find((l) => l[0] === 'Order')[1]) && /nearness decides/.test(lg.find((l) => l[0] === 'Order')[1]), '“How these are ranked” says it: match strength, prominence, distance');
  ok(lg.some((l) => l[0] === 'Likely' && l[1].includes(`${DOT.likely.radius} px`) && l[1].includes(`${Math.round(DOT.likely.opacity * 100)}%`)), 'the legend explains the likely dot from the numbers the map draws with');
  ok(!legendLines({ hasQuery: true, sort: 'evidence', mode: 'around', fromMe: false }).some((l) => l[0] === 'Likely'), 'a food search’s legend is as it was');
  eq([rankOf(0, named('dm'), { hasQuery: true, openKey: null, likely: 'usually' }), rankOf(0, named('dm'), { hasQuery: true, openKey: null })], ['likely', 'top'], 'a likely place is drawn weaker even at the head of the list');
  ok(DOT.likely.radius < DOT.top.radius && DOT.likely.opacity < DOT.dim.opacity, 'smaller and fainter than any tagged result');

  section('beyond food: rows, badges and the card keep one shape');
  {
    const row = renderRow(sunny.find((r) => r.place.name === 'dm'), { units: 'metric', onOpen: () => {} });
    ok(row.querySelector('.badge.is-likely .likely-tag')?.textContent === 'likely' && row.querySelector('.badge.is-likely').dataset.likely === 'usually', 'a likely reason is a dashed badge that says “likely”');
    ok(!renderRow(toilets[1], { units: 'metric', onOpen: () => {} }).querySelector('.badge.is-likely'), 'a tagged reason is drawn in full');
    eq(renderRow(toilets[0], { units: 'metric', onOpen: () => {} }).querySelector('.name').textContent, 'Toilets', 'an unnamed place is named by its kind, not “unnamed”');
    eq(kindWords(named('Schneiderei Fix')), 'Tailor', 'the kind in words');
    const card = document.createElement('div');
    const mus = run('museum')[0];
    renderPlaceCard(card, mus, { query: 'museum', units: 'metric', full: true, likelyHere: K.likelyHere(mus.place, 'DE'), hoursNote: K.kindHours.get('museum'), onSave: () => {}, onCopyCoords: () => {} });
    eq([...card.querySelectorAll('.card-actions [data-act]')].map((b) => b.dataset.act), ['maps', 'share', 'more'], 'the same strip: Google Maps · Share · More');
    ok(/likely\s+toilets, luggage lockers, café/.test(card.querySelector('.likely-here').textContent) && /no tag says so/.test(card.querySelector('.likely-here').textContent), `the card says what a museum likely has: “${card.querySelector('.likely-here').textContent.slice(0, 60)}…”`);
    ok([...card.querySelectorAll('.likely-here')].some((n) => /closed on Mondays/.test(n.textContent)), 'and what is usually true of its hours, as likely');
    ok(card.querySelector('[data-act="coords"]') && card.querySelector('[data-act="save"]'), 'coordinates can be copied; the place can be saved');
    const mallCard = document.createElement('div');
    renderPlaceCard(mallCard, mall, { query: 'toilets', units: 'metric', full: true, likelyHere: K.likelyHere(mall.place, 'DE') });
    ok(/^Listed in OpenStreetMap as having: toilets \(toilets=yes\)/.test(mallCard.querySelector('.tagged-here').textContent) && !/toilets/.test(mallCard.querySelector('.likely-here').textContent), 'what a tag states is said as OpenStreetMap’s word, apart from the guesses');
    ok(/emergency .* cannot infer/.test(K.kindHours.get('pharmacy')) && /early/.test(K.kindHours.get('bakery')), 'hours knowledge by kind: bakeries early; a pharmacy’s emergency service not inferable');
    const quick = document.createElement('div');
    let picked = null, more = 0;
    renderQuickKinds(quick, { food: K.quickFood.map((k) => ({ kind: k, label: KINDS[k] })), onPick: (f) => { picked = f.kind; }, onMore: () => more++ });
    const btns = [...quick.querySelectorAll('button')];
    ok(btns[0].textContent === 'Restaurant' && btns[btns.length - 1].textContent === 'More kinds' && btns.slice(0, -1).every((b) => !K.gkinds.has(b.dataset.kind)), 'before a search: food kinds lead, everything else behind one “More kinds”');
    btns[1].click(); btns[btns.length - 1].click();
    eq([picked, more], ['cafe', 1], 'a kind is a tap; More kinds opens the sheet');
    const sheet = document.createElement('div');
    renderKindsSheet(sheet, { groups: K.groups.map((g) => ({ label: g.label, kinds: g.kinds.map((k) => ({ id: k, label: KINDS[k] })) })), onPick: () => {}, onClose: () => {} });
    eq([...sheet.querySelectorAll('h3')].map((h) => h.textContent).slice(0, 3), ['Everyday needs', 'Getting around', 'Shops'], 'the sheet’s groups in order of need');
    eq(sheet.querySelector('.kind-grid button').textContent, 'Pharmacy', 'and their kinds in the file’s order');
  }

  section('beyond food: teach eumaps a word');
  {
    ok(parseQuery('spätapo', K).unknown.includes('spatapo'), 'a word nobody knows');
    K.addLearned([{ token: 'spätapo', lang: 'mul', match: 'word', implies: { 'kind:pharmacy': 1 } }]);
    const c = parseQuery('spätapo', K);
    ok(c.chips.some((x) => x.type === 'kind' && x.ref === 'pharmacy' && x.general) && !c.unknown.length, 'once taught it means the kind, like any other word');
    eq(names(run('spätapo'))[0], 'Löwen-Apotheke', 'and finds the pharmacies');
    K.forgetLearned('spätapo');
    ok(parseQuery('spätapo', K).unknown.includes('spatapo'), 'forgotten again (Settings › Words you taught)');
  }

  section('beyond food: map labels are places too');
  {
    const f = (props, idn = 55552) => ({ id: idn, properties: props, geometry: { type: 'Point', coordinates: [12.37, 51.34] }, sourceLayer: 'poi' });
    const mus = placeFromTile(f({ name: 'Grassi Museum', class: 'museum', subclass: 'museum' }));
    eq([mus?.kind, mus?.general, mus?.thin, mus?.key], ['museum', true, true, 'osm:w5555'], 'a museum label on the map’s tiles is a thin museum, under its OSM id');
    eq(placeFromTile(f({ name: 'Bäcker', class: 'bakery', subclass: 'bakery' }, 55551)).general, undefined, 'a bakery label is the food place it always was');
    const odd = placeFromLabel({ id: 7, properties: { name: 'Augustusplatz', class: 'square' }, geometry: { type: 'Point', coordinates: [12.38, 51.339] }, sourceLayer: 'place' }, { lng: 12.38, lat: 51.339 });
    eq([odd.kind, odd.label, odd.name], ['named_place', 'Square', 'Augustusplatz'], 'any other name the map draws is still a place for the card');
  }

  section('beyond food: the ONE query asks only for what the search needs');
  {
    const bb = '1.000000,2.000000,3.000000,4.000000';
    eq(kindStatements(K.tagSpecs('pharmacy'), bb), `nwr["amenity"="pharmacy"](${bb});nwr["healthcare"="pharmacy"](${bb});`, 'pharmacy: its two tags, nothing else');
    eq(kindStatements([...K.tagSpecs('atm'), ...K.tagSpecs('bank'), ...K.tagSpecs('mall')], bb), `nwr["amenity"~"^(atm|bank)$"](${bb});nwr["shop"="mall"](${bb});`, 'several kinds: values of one key asked together');
    eq(kindStatements(K.tagSpecs('church'), bb), `nwr["amenity"="place_of_worship"]["religion"="christian"](${bb});`, 'a kind of two tags asks for both');
    eq(kindStatements(K.tagSpecs('shop_other'), bb), `nwr["shop"](${bb});`, 'a catch-all asks for the key');
    eq(nameStatement('Thomaskirche', bb), `nwr["name"~"Thomaskirche",i](${bb});`, 'a name search: a name match, whatever its case');
    eq(nameStatement('a"]; evil(', bb), `nwr["name"~"a evil",i](${bb});`, 'what was typed cannot break out of the query');
    const tiles = tilesForBounds({ south: 10.001, west: 20.001, north: 10.002, east: 20.002 });
    const rects = planRequest(tiles).rects;
    eq(buildQuery({ foodRects: rects }), buildFoodQuery(rects), 'a food search is the food query, to the letter');
    const qk = buildQuery({ kindRects: rects, specs: K.tagSpecs('pharmacy') });
    ok(/nwr\["amenity"="pharmacy"\]/.test(qk) && !/restaurant|supermarket|"shop"/.test(qk) && qk.startsWith(`[out:json][timeout:${LIVE.serverTimeoutS}]`) && qk.includes('eumaps'), 'a kind search asks for that kind only, with the same modest limits and name');

    // The live client, scripted: one request per explicit search, kinds kept per tile.
    const mem = { tiles: new Map(), areas: new Map(), kv: new Map() };
    const db = {
      get: async (s, k) => mem[s].get(k), set: async (s, k, v) => { mem[s].set(k, v); }, delete: async (s, k) => { mem[s].delete(k); },
      getMany: async (s, keys) => new Map(keys.filter((k) => mem[s].has(k)).map((k) => [k, mem[s].get(k)])),
      setMany: async (s, entries) => { for (const [k, v] of entries) mem[s].set(k, v); }, keys: async (s) => [...mem[s].keys()],
    };
    const x0 = lonToX(25, 14), y0 = latToY(12, 14);
    const nw = tileBounds(x0, y0, 14), se = tileBounds(x0 + 1, y0 + 1, 14);
    const bounds = { south: se.south + 1e-5, west: nw.west + 1e-5, north: nw.north - 1e-5, east: se.east - 1e-5 };
    const mid = { lat: (nw.north + nw.south) / 2, lon: (nw.east + nw.west) / 2 };
    const sent = [];
    const world = [
      { type: 'node', id: 1, lat: mid.lat, lon: mid.lon, tags: { amenity: 'restaurant', name: 'Comedor' } },
      { type: 'node', id: 2, lat: mid.lat, lon: mid.lon + 0.001, tags: { amenity: 'pharmacy', name: 'Farmacia Uno' } },
      { type: 'node', id: 3, lat: mid.lat, lon: mid.lon + 0.002, tags: { tourism: 'museum', name: 'Museo Larco' } },
      { type: 'node', id: 4, lat: mid.lat, lon: mid.lon + 0.003, tags: { highway: 'residential', name: 'Avenida Larco' } },
    ];
    const client = new OverpassClient({
      endpoints: ['https://a.example/api/interpreter'], knowledge: K, store: db, config: { minGapMs: 0 }, now: () => 1e12, sleep: async () => {}, online: () => true,
      storage: { getItem: () => null, setItem: () => {} },
      fetchImpl: async (url, init) => {
        const q = decodeURIComponent(init.body.slice(5)); sent.push(q);
        const want = world.filter((e) => (/"amenity"~"\^\(restaurant/.test(q) && e.tags.amenity === 'restaurant') || (/pharmacy/.test(q) && e.tags.amenity === 'pharmacy') || (/museum/.test(q) && e.tags.tourism === 'museum') || (/"name"~"Larco",i/.test(q) && /Larco/.test(e.tags.name)));
        return { status: 200, ok: true, headers: { get: () => null }, text: async () => JSON.stringify({ elements: want }) };
      },
    });
    const r0 = await client.loadBounds(bounds);
    eq([sent.length, r0.elements.length, r0.general.length], [1, 1, 0], 'a food search: one request, the food place');
    ok(!/pharmacy|museum|"name"/.test(sent[0]), 'which asked for food only');
    const quiet = await client.loadBounds(bounds, { need: { kinds: new Set(['pharmacy']), name: null, live: false } });
    eq([sent.length, quiet.general.length, quiet.generalPending], [1, 0, true], 'while typing (not an explicit search) nothing is sent for “pharmacy”');
    const r1 = await client.loadBounds(bounds, { need: { kinds: new Set(['pharmacy']), name: null, live: true } });
    eq([sent.length, r1.requests, r1.general.map((e) => e.tags.name)], [2, 1, ['Farmacia Uno']], 'the explicit search: ONE request');
    ok(/nwr\["amenity"="pharmacy"\]/.test(sent[1]) && !/restaurant|supermarket/.test(sent[1]) && !/museum/.test(sent[1]), `…for pharmacies alone — the food is already here: ${sent[1].slice(0, 90)}…`);
    ok(mem.tiles.has(generalKey('pharmacy', `14/${x0}/${y0}`)) && mem.tiles.get(generalKey('pharmacy', `14/${x0 + 1}/${y0 + 1}`)).elements.length === 0, 'kept per kind and tile, empty tiles included');
    const r2 = await client.loadBounds(bounds, { need: { kinds: new Set(['pharmacy']), name: null, live: true } });
    eq([sent.length, r2.requests, r2.general.length], [2, 0, 1], 'the same kind again: nothing is sent');
    const r3 = await client.loadBounds(bounds, { need: { kinds: new Set(['pharmacy', 'museum']), name: null, live: true } });
    ok(sent.length === 3 && /"tourism"="museum"/.test(sent[2]) && !/pharmacy/.test(sent[2]) && r3.general.length === 2, 'another kind: one request for the new kind only');
    const r4 = await client.loadBounds(bounds, { need: { kinds: new Set(), name: 'Larco', live: true } });
    ok(sent.length === 4 && /nwr\["name"~"Larco",i\]/.test(sent[3]) && (sent[3].match(/nwr\[/g) || []).length === 1, `a name search: one name match within the searched area: ${sent[3].slice(sent[3].indexOf('(') , sent[3].indexOf('(') + 40)}…`);
    eq(r4.general.map((e) => [e.tags.name, !!e.named]).sort(), [['Avenida Larco', true], ['Museo Larco', false]], 'it finds the museum, and the street as a named place');
    eq(placeFromOsm(r4.general.find((e) => e.named)).label, 'Street', 'a street found by name is a place for the card');
    await client.loadBounds(bounds, { need: { kinds: new Set(), name: 'Larco', live: true } });
    eq(sent.length, 4, 'the same name again: nothing is sent');
    // A new area with a kind search: food and the kind ride in ONE request.
    const far = { south: bounds.south, north: bounds.north, west: tileBounds(x0 + 5, y0, 14).west + 1e-5, east: tileBounds(x0 + 5, y0, 14).east - 1e-5 };
    await client.loadBounds(far, { need: { kinds: new Set(['pharmacy']), name: null, live: true } });
    ok(sent.length === 5 && /"amenity"~"\^\(restaurant/.test(sent[4]) && /"amenity"="pharmacy"/.test(sent[4]), 'new ground and a kind: still ONE request, holding both');
    const kept = await keepArea({ name: 'Lima', bounds }, db);
    ok(kept.tiles.some((k) => k.startsWith('g/pharmacy/')) && mem.tiles.get(generalKey('pharmacy', `14/${x0}/${y0}`)).kept === true, 'Keep this area keeps the kinds searched for there too');
  }

  section('beyond food: the baked gazetteer — towns, features, streets, on the device');
  {
    eq([fold('Karl-Liebknecht-Straße'), fold('Görlitz'), nameTokens('Hauptstr. 12, Leipzig', undefined, K)], ['karl liebknecht strasse', 'gorlitz', ['hauptstrasse', '12', 'leipzig']], 'names fold the way the baker folds them');
    const data = {
      format: 1, streets: ['k', 'h'],
      places: [['Leipzig', 'c', 51.3406, 12.3747, 628718, ''], ['Dresden', 'c', 51.0493, 13.7381, 572240, ''], ['Meißen', 't', 51.1631, 13.4705, 29051, 'Meissen'], ['Südvorstadt', 's', 51.32, 12.375, 0, ''], ['Markkleeberg', 't', 51.277, 12.37, 24000, '']],
      features: [['Dresden Hauptbahnhof', 'station', 51.0404, 13.7321, 'w11'], ['Leipzig Hauptbahnhof', 'station', 51.3455, 12.3821, 'w12'], ['Parkbühne', 'theatre', 51.33, 12.36, 'n13']],
    };
    const shards = { k: [['Karl-Liebknecht-Straße', 51.325, 12.373, 3, 0], ['Karl-Liebknecht-Straße', 51.28, 12.37, 4, 4]], h: [['Hauptstraße', 51.276, 12.371, 4, 4]] };
    let shardReads = 0;
    const g = new Gazetteer({ layer: { names: async () => data, streetShard: async (l) => { shardReads++; return shards[l] || []; } }, kindLabel: (k) => KINDS[k] });
    eq(g.lookup('Dresden'), [], 'nothing before it has loaded (and nothing is fetched by a lookup)');
    await g.load();
    const here = { lat: 51.34, lon: 12.375 };
    const dd = g.lookup('Dresden Hauptbahnhof', { center: here });
    eq([dd[0].name, dd[0].what, dd[0].kind, dd[0].key, Math.round(dd[0].m / 1000)], ['Dresden Hauptbahnhof', 'Station', 'station', 'osm:w11', 100], '“Dresden Hauptbahnhof” from Leipzig: the station, 100 km away, on the device');
    eq(g.lookup('dresden', { center: here }).map((h) => `${h.name} (${h.what})`).slice(0, 2), ['Dresden (City)', 'Dresden Hauptbahnhof (Station)'], 'a town by its name: the city first');
    eq(g.lookup('Meissen')[0]?.name, 'Meißen', 'ss finds ß, and the English name finds the town');
    const ga = new Gazetteer({ layer: { names: async () => data, streetShard: async () => [] }, kindLabel: (k) => KINDS[k], abbr: K.abbr });
    await ga.load();
    eq([ga.lookup('Dresden Hbf')[0]?.name, ga.lookup('Leipzig Hbf')[0]?.name, K.abbr.get('hbf')], ['Dresden Hauptbahnhof', 'Leipzig Hauptbahnhof', 'hauptbahnhof'], 'an abbreviation in a name (words/de.json: Hbf) finds the name written out');
    eq(g.lookup('park', { named: false }), [], 'a known word (“park”) offers no Park Street: only a name typed in full counts');
    eq(g.lookup('leipzig', { named: false })[0]?.name, 'Leipzig', '…a full name does');
    eq(g.lookup('xyzzy'), [], 'no match, no row');
    const st = await g.streets('Karl-Liebknecht-Str. 12 Leipzig', { center: here });
    eq([st[0].name, st[0].what, st.length], ['Karl-Liebknecht-Straße, Südvorstadt (Leipzig)', 'Street', 1], 'a street with its locality and town; the house number is ignored');
    eq((await g.streets('Hauptstraße Markkleeberg'))[0].name, 'Hauptstraße, Markkleeberg', 'the same street name elsewhere is its own row');
    ok(shardReads >= 2 && shardReads <= 5, 'only the shards the words need are read');
    eq(g.nearest(51.321, 12.376)?.name, 'Südvorstadt', '“what is here”: the nearest suburb, from the device');
  }

  section('beyond food: countries, regions and cities by name where no gazetteer is baked (2026-11-23)');
  {
    const points = (await (await fetch(new URL('../web/data/country_points.json', import.meta.url))).json()).countries;
    const near = (a, lat, lon, d = 4) => !!a && Math.abs(a.lat - lat) < d && Math.abs(a.lon - lon) < d;
    eq([points.FR.length, near({ lat: points.FR[0], lon: points.FR[1] }, 46.6, 2.4, 2), near({ lat: points.JP[0], lon: points.JP[1] }, 36.5, 138, 3), near({ lat: points.US[0], lon: points.US[1] }, 39.5, -98.5, 4)], [6, true, true, true], 'country_points: a point inside each country, its mainland (France in France, the United States in Kansas)');
    const en = countryEntries(points, { langs: ['en'], localLangs: (c) => K.countries?.[c] || [] });
    const look = (q, opts = {}) => matchNames(q, en, { filler: K.filler, abbr: K, named: true, ...opts });
    const fr = look('France')[0], de = look('Germany')[0];
    eq([fr?.what, fr?.name, fr?.names?.en, fr?.geo, fr?.bbox?.length], ['Country', 'France', undefined, true, 4], 'France: a country, found on the device, to fit the map to');
    eq([de?.name, de?.names?.en], ['Deutschland', 'Germany'], 'listed under its own name, the reader’s beside it');
    eq([look('Deutschland')[0]?.names?.en, look('Japan')[0]?.name], ['Germany', K.countries?.JP?.[0] === 'ja' ? '日本' : 'Japan'], 'its own name finds it, and so does the reader’s');
    eq(matchNames('italy', en, { filler: K.filler, abbr: K, named: false }).map((h) => h.what), ['Country'], 'a word eumaps also knows: only the whole name counts');
    eq(matchNames('ita', en, { filler: K.filler, abbr: K, named: false }), [], '…not the start of one');
    const ja = countryEntries(points, { langs: ['ja'], localLangs: (c) => K.countries?.[c] || [] });
    ok(matchNames('フランス', ja, { filler: K.filler, abbr: K })[0]?.lat === points.FR[0], 'a Japanese phone finds France as フランス');
    // The map's own names (as main.js mapNameEntries hands them over): a province, a city, a town.
    const map = [
      { name: 'Île-de-France', alt: ['Ile-de-France'], what: 'Region', lat: 48.7, lon: 2.5, zoom: 7, rank: 0.45, geo: true },
      { name: 'Paris', alt: ['Parigi', 'パリ'], what: 'City', lat: 48.857, lon: 2.352, zoom: 12, rank: 0.5 },
      { name: 'Ontario', alt: [], what: 'Region', lat: 50, lon: -86, zoom: 7, rank: 0.45, geo: true },
    ];
    const paris = matchNames('paris', map, { filler: K.filler, abbr: K })[0];
    eq([paris?.name, paris?.zoom, !!paris?.geo, matchNames('ile de france', map, { filler: K.filler, abbr: K })[0]?.geo, matchNames('ontario', map, { filler: K.filler, abbr: K })[0]?.what], ['Paris', 12, false, true, 'Region'], 'a city goes to where its places begin; a region or a province is shown whole');
    eq(matchNames('パリ', map, { filler: K.filler, abbr: K })[0]?.name, 'Paris', 'by any name the map carries for it');
  }

  section('beyond food: the world list of cities, towns and provinces, on the device (2026-11-23)');
  {
    // Jim, 2026-11-23: "eumaps yes ship with a world list of cities so names work offline." (data/world_places.json, Natural Earth)
    const doc = await (await fetch(new URL('../web/data/world_places.json', import.meta.url))).json();
    const leipzig = { lat: 51.34, lon: 12.37 };
    const realFetch = globalThis.fetch;
    let sent = 0;
    globalThis.fetch = async (...a) => { sent++; return realFetch(...a); };
    let en, fr, ja;
    try {
      en = worldEntries(doc, { langs: ['en'] });
      fr = worldEntries(doc, { langs: ['fr'] });
      ja = worldEntries(doc, { langs: ['ja'] });
      const look = (q, list) => matchNames(q, list, { filler: K.filler, abbr: K, named: true, center: leipzig, limit: 8 });
      const p = look('Paris', en)[0];
      eq([p?.name, p?.what, p?.where, p?.zoom, !!p?.geo, Math.round(p?.m / 1000)], ['Paris', 'City', 'Île-de-France, France', 12, false, 766], '“Paris” from Leipzig, English phone: the city, where it is, to where its places begin — on the device');
      const pf = look('Paris', fr)[0];
      eq([pf?.name, pf?.where], ['Paris', 'Île-de-France, France'], '…on a French phone');
      const pj = look('パリ', ja)[0];
      eq([pj?.name, pj?.names?.ja, pj?.where], ['Paris', 'パリ', 'Île-de-France, フランス'], '…on a Japanese phone, typed パリ: its local name, the reader’s beside it, where it is in Japanese');
      eq(look('Paris', ja)[0]?.names?.ja, 'パリ', '…and typed in Latin letters there too');
      const mu = look('Munich', en)[0], mn = look('München', ja)[0];
      eq([mu?.name, mu?.names?.en, mu?.where, mn?.names?.ja], ['München', 'Munich', 'Bavaria, Germany', 'ミュンヘン'], 'a city under its local name (the sign language’s), found by the reader’s; its region in the reader’s language');
      eq(look('東京都', en)[0]?.name, '東京都', 'Tokyo by its own name');
      eq([look('東京', en)[0]?.name, look('大阪', en)[0]?.name, look('ソウル', en)[0]?.name, look('서울', en)[0]?.name], ['東京都', '大阪市', '서울특별시', '서울특별시'], 'two signs of Han, Kana or Hangul start a name: 東京 → Tokyo, 大阪 → Osaka, ソウル / 서울 → Seoul');
      const whole = (q) => look(q, en).filter((h) => !h.keys.some((k) => k.split(' ').includes(q))).map((h) => h.name);
      eq([whole('pa'), whole('to'), whole('東')], [[], [], []], 'two Latin letters, or one sign, still start nothing: only a place called just that is found');
      eq([look('Tokio', en)[0]?.names?.en, look('Lima', en)[0]?.where, look('Bangkok', en)[0]?.what], ['Tokyo', 'Lima, Peru', 'City'], 'any of its names finds it (Tokio is German); where it is: the first level below its country, and the country');
      // A province is shown whole: the map fits its bounds.
      const sx = look('Saxony', en)[0];
      const inBox = (b, x) => b && x.lat >= b[1] && x.lat <= b[3] && x.lon >= b[0] && x.lon <= b[2];
      eq([sx?.name, sx?.what, sx?.where, !!sx?.geo, inBox(sx?.bbox, leipzig), inBox(sx?.bbox, { lat: 51.05, lon: 13.74 }), sx && sx.bbox[2] - sx.bbox[0] < 5 && sx.bbox[3] - sx.bbox[1] < 3], ['Sachsen', 'Region', 'Germany', true, true, true, true], 'a province (Saxony): shown whole — its bounds hold Leipzig and Dresden and little more');
      const idf = look('Île-de-France', en)[0], cam = look('Napoli', en).find((h) => h.what === 'Region');
      eq([idf?.geo, inBox(idf?.bbox, { lat: 48.86, lon: 2.35 }), cam?.where], [true, true, 'Campania, Italy'], 'France’s and Italy’s regions are there, and a province says the region it lies in');
      eq(look('Tokyo', en).find((h) => h.what === 'Region')?.bbox?.[3] < 36.5, true, 'Tokyo’s prefecture is fitted without its islands 1000 km south');
      // Size: a small town of a name is listed after a big city of the same name, however near.
      const two = worldEntries({ langs: ['en', 'de', 'fr', 'ja'], regions: [], places: [['Paris', 33.66, -95.55, 'US', -1, 25, 0], ['Paris||||パリ', 48.87, 2.33, 'FR', -1, 9904, 2]] }, { langs: ['en'] });
      const both = matchNames('Paris', two, { filler: K.filler, abbr: K, center: { lat: 33.6, lon: -95.5 } });
      eq(both.map((h) => `${h.name}, ${h.where}`), ['Paris, France', 'Paris, United States'], 'a town of 25,000 (in Texas, and near) below the city of ten million');
      const sp = look('Springfield', en);
      ok(sp.length > 1 && sp.every((h, i) => !i || h.score <= sp[i - 1].score), `several of one name: by fit, then size — ${sp.map((h) => h.where).join(' / ')}`);
      // The same place in two lists is one row: the gazetteer's town and the world list's, the map's city and the world list's.
      const gz = { name: 'Leipzig', what: 'City', lat: 51.3406, lon: 12.3747 };
      const wl = look('Leipzig', en)[0];
      eq([samePlace(gz, wl), samePlace(p, both[1]), samePlace(sx, { name: 'Sachsen', what: 'Region', lat: 51.2, lon: 13.2, geo: true }), samePlace(sx, wl)], [true, false, true, false], 'one place in two lists is one row; two places of one name are two; a province is not its city');
    } finally { globalThis.fetch = realFetch; }
    eq(sent, 0, 'nothing is sent: building the list and searching it asked for nothing');
  }

  section('beyond food: the place-name server is asked only after the ask');
  {
    // OPT-IN (2026-11-17): no address is built in; the public OpenStreetMap service is a suggestion a person accepts in Settings.
    eq([ROUTE.services.names.url, ROUTE.services.names.suggest], ['', 'https://nominatim.openstreetmap.org/search'], 'no place-name server is built in; OpenStreetMap’s is only suggested');
    ok(!serviceOn({ routeConsent: {} }, 'names') && serviceUrl({ routeConsent: {} }, 'names') === '' && !serviceOn({ routeConsent: { 'nominatim.openstreetmap.org': '2026-11-16' } }, 'names'), 'as installed nothing can be asked — an earlier yes to the old built-in server does not bring it back');
    {
      const none = [];
      const idle = new RouteServices({ prefs: () => ({ routeConsent: {} }), now: () => 5e9, sleep: async () => {}, fetchImpl: async (url) => { none.push(String(url)); return { status: 200, json: async () => [] }; } });
      let off = null; try { await idle.names('Xanadu'); } catch (e) { off = e; }
      ok(off instanceof RouteError && off.kind === 'off' && none.length === 0 && (await idle.knownNames('Xanadu')) === null, 'asked anyway, it refuses: nothing is sent');
      const quiet = whatLeaves({ routeConsent: {} }, []).join('\n');
      ok(/Place names from a server: no server is set\. Nothing is sent/.test(quiet) && !/nominatim\.openstreetmap\.org/.test(quiet.split('\n').find((l) => /^Place names/.test(l))), '“What leaves this phone” says no server is set');
    }
    // …from here on: a person who tapped “Use OpenStreetMap’s name search”.
    const prefs = { routeConsent: {}, nameSearchUrl: ROUTE.services.names.suggest };
    ok(serviceOn(prefs, 'names') && serviceUrl(prefs, 'names') === ROUTE.services.names.suggest && !hasConsent(prefs, 'nominatim.openstreetmap.org'), 'chosen in Settings: a server is set, allowed — and not yet agreed to');
    ok(!serviceOn({ nameAsk: false, nameSearchUrl: ROUTE.services.names.suggest }, 'names'), 'switched off in Settings, it is never asked');
    eq(serviceUrl({ nameSearchUrl: 'https://names.example/search' }, 'names'), 'https://names.example/search', 'its address is a setting');
    const text = consentText('names', 'nominatim.openstreetmap.org', { q: 'Museo Larco', operator: 'OpenStreetMap Foundation', about: ROUTE.services.names.about });
    ok(/the words you typed \(“Museo Larco”\)/.test(text.lines[0]) && /nominatim\.openstreetmap\.org \(OpenStreetMap Foundation\)/.test(text.lines[1]) && text.lines[1].includes(ROUTE.services.names.about), 'the ask says what is sent, to whom, and names the server’s own rules');
    ok(/never while you type/.test(text.lines[2]) && /country or region this device cannot tell.*rounded to about 1 km.*once.*Kept a year/.test(text.lines[3]) && /Not sent: where you are, who you are/.test(text.lines[4]) && /withdraw/.test(text.lines[5]), 'when; the one other thing asked of it (the region of a searched area, where the device cannot tell); what is not sent; how to withdraw');
    eq(nameSearchUrl(ROUTE.services.names.suggest, ' Museo  Larco ', 'es'), 'https://nominatim.openstreetmap.org/search?q=Museo%20%20Larco&format=jsonv2&namedetails=1&limit=8&accept-language=es', 'the request: the words, a language, a small limit (and each place’s names, for the local one) — no position');
    eq(parseNameSearch([{ lat: '51.3393', lon: '12.3725', name: 'St. Thomas Church', display_name: 'St. Thomas Church, Leipzig, Germany', type: 'place_of_worship', place_rank: 30, namedetails: { name: 'Thomaskirche', 'name:en': 'St. Thomas Church', 'name:ja': 'トーマス教会' } }, { lat: '1', lon: '2', name: 'Lima', display_name: 'Lima, Peru', type: 'city', place_rank: 16 }], 'h', 'en').map((h) => [h.name, h.names]),
      [['Thomaskirche', { en: 'St. Thomas Church', ja: 'トーマス教会' }], ['Lima', {}]], 'its answer is listed under the LOCAL name, the reader’s beside it (“Go there” rows)');
    ok(ROUTE.minGapMs >= 1000, 'requests are at least a second apart (the service’s limit)');
    const calls = [];
    const svc = new RouteServices({ prefs: () => prefs, now: () => 5e9, sleep: async () => {}, fetchImpl: async (url) => { calls.push(String(url)); return { status: 200, json: async () => [{ lat: '-12.0725', lon: '-77.0708', name: 'Museo Larco', display_name: 'Museo Larco, Pueblo Libre, Lima, Peru', category: 'tourism', type: 'museum', place_rank: 30 }, { lat: '-12.05', lon: '-77.04', name: 'Lima', display_name: 'Lima, Peru', category: 'place', type: 'city', place_rank: 16 }] }; } });
    const r = await svc.names('Museo Larco', 'es');
    eq([calls.length, r.asked, r.hits.map((h) => [h.name, h.what, h.zoom])], [1, 1, [['Museo Larco', 'Museum', 17], ['Lima', 'City', 12.5]]], 'one request; its documented answer read into rows');
    ok(calls[0].includes('q=museo%20larco') && !/lat=|lon=|viewbox/.test(calls[0]), 'only the words went');
    const again = await svc.names('museo  LARCO', 'es');
    eq([calls.length, again.asked, again.hits.length], [1, 0, 2], 'the same words again are answered from the device');
    prefs.nameAsk = false;
    let off = null; try { await svc.names('anything'); } catch (e) { off = e; }
    ok(off instanceof RouteError && off.kind === 'off' && calls.length === 1, 'switched off: nothing is sent');
    let bad = null; try { parseNameSearch({ error: 'x' }, 'h'); } catch (e) { bad = e; }
    ok(bad instanceof RouteError && bad.kind === 'bad', 'an answer that is not a list is said to be wrong');
    const leaves = whatLeaves({ routeConsent: {}, nameSearchUrl: ROUTE.services.names.suggest }, ['https://overpass-api.de/api/interpreter']).join('\n');
    ok(/Place names elsewhere: only when you tap “Search place names”.*nominatim\.openstreetmap\.org.*You have not been asked yet/.test(leaves) && /WHICH kinds of place were asked for/.test(leaves) && /gazetteer is on this device/.test(leaves), '“What leaves this phone” lists it, the kinds a search names, and what stays');
    ok(/Place names from a server: switched off\. Nothing is sent/.test(whatLeaves({ nameAsk: false, nameSearchUrl: ROUTE.services.names.suggest, routeConsent: {} }, []).join('\n')), '…and says so when it is off');
  }

  section('food ranking is unchanged by any of it (regression pin)');
  {
    // The same engine with NO knowledge beyond food — what eumaps was before — against the full one,
    // over the Leipzig fixture with the made-up pharmacies, stations and museums mixed in.
    const get = async (f) => (await fetch(`/web/data/${f}`)).json();
    const index = await get('index.json');
    const [cu, vi, lex, ...dishes] = await Promise.all([get(index.cuisines), get(index.vibes), get(index.name_lexicon), ...index.dishes.map(get)]);
    const K0 = new Knowledge();
    K0.build({ cuisines: cu.cuisines, vibes: vi.vibes, tokens: lex.tokens, dishes: dishes.flatMap((d) => d.dishes) });
    eq([K0.gkinds.size, K0.offers.size, K0.generalWords.size], [0, 0, 0], 'the food-only engine knows nothing else');
    const mixed = [...foodPlaces, ...places.filter((p) => p.general)];
    const c0 = { knowledge: K0, now: WED_NOON, center: C, localCuisines: K0.localCuisines(['DE', 'DE-SN']), areaName: 'Sachsen', googleRanks: new Map(), googleQuery: '' };
    const c1 = { ...c0, knowledge: K, localCuisines: K.localCuisines(['DE', 'DE-SN']), country: 'DE' };
    const shape = (rs) => rs.map((r) => [r.place.key, r.tier, r.score, r.evidence.map((e) => `${e.source}|${e.text}|${e.weight}`).join(';')]);
    const queries = ['', 'pizza', 'vietnamese', 'pho', 'late night', 'günstig vegan', 'korean', 'sushi', 'bakery', 'café', 'breakfast', 'döner', 'pizza, late night', 'italian', 'burger', 'eis', 'supermarket', 'asian', 'kandler'];
    let same = 0;
    for (const sort of ['evidence', 'nearest']) for (const text of queries) {
      const before = searchPlaces(foodPlaces, applyChipOverrides(parseQuery(text, K0).chips, {}), { ...DEFAULT_FILTERS }, sort, c0);
      const after = searchPlaces(mixed, applyChipOverrides(parseQuery(text, K).chips, {}), { ...DEFAULT_FILTERS }, sort, c1).filter((r) => !r.place.general);
      if (JSON.stringify(shape(before)) === JSON.stringify(shape(after))) same++; else ok(false, `“${text}” (${sort}) lists the same food places in the same order with the same evidence`);
    }
    eq(same, queries.length * 2, `${queries.length} food searches × 2 sorts: identical rows, order, scores and evidence, with and without the knowledge beyond food`);
    eq(queries.filter((t) => t).map((t) => JSON.stringify(parseQuery(t, K).chips) === JSON.stringify(parseQuery(t, K0).chips)).filter(Boolean).length, queries.length - 1, 'and the very same chips');
    // Words of the new vocabulary that the food knowledge already understood (“wifi” the vibe, “playground” for eating out
    // with children, “opera” the cake): the food meaning stays whole, the other is added beside it for places that are not food.
    const both = ['playground', 'kids', 'kinder', 'garden', 'garten', 'wifi', 'wlan', 'snacks', 'chips', 'concert', 'beach', 'sit down', 'coworking', 'opera', 'gasthof', 'family friendly', 'coffee beans'];
    let kept = 0;
    for (const w of both) {
      const a = parseQuery(w, K0).chips, b2 = parseQuery(w, K).chips;
      const chipsKept = a.every((c) => b2.some((x) => x.key === c.key && x.weight === c.weight && x.origin === c.origin)) && b2.filter((x) => !a.some((c) => c.key === x.key)).every((x) => x.general && x.mixed);
      const before = searchPlaces(foodPlaces, applyChipOverrides(a, {}), { ...DEFAULT_FILTERS }, 'evidence', c0);
      const after = searchPlaces(mixed, applyChipOverrides(b2, {}), { ...DEFAULT_FILTERS }, 'evidence', c1).filter((r) => !r.place.general);
      if (chipsKept && JSON.stringify(shape(before)) === JSON.stringify(shape(after))) kept++; else ok(false, `“${w}” keeps its food chips and its food rows`);
    }
    eq(kept, both.length, `${both.length} words that mean food AND something else: every food chip, row, order and reason as before — the rest is added beside`);
    ok(has('playground', 'kind', 'playground')?.mixed && run('playground').some((r) => r.place.general) === false, 'no playground in this made-up centre — and none invented');
    ok(has('post', 'kind', 'post_office') && !chipsOf('post').some((c) => c.type === 'cuisine') && has('hotel', 'kind', 'hotel'), 'a word that only happened to be one word of a dish’s name (“post”, “hotel”) now means the place');
    // Pinned from the fixture as it stands: a drift in food ranking shows here first.
    const top = (text) => searchPlaces(foodPlaces, applyChipOverrides(parseQuery(text, K).chips, {}), { ...DEFAULT_FILTERS }, 'evidence', c1).slice(0, 3).map((r) => r.place.name);
    eq(top('pizza'), PIN.pizza, 'pinned: pizza');
    eq(top('vietnamese'), PIN.vietnamese, 'pinned: vietnamese');
    eq(top('late night'), PIN['late night'], 'pinned: late night');
    eq(top('bakery'), PIN.bakery, 'pinned: bakery');
  }
}

/** The head of four food searches over tests/fixtures/leipzig-overpass.json (centre 51.34, 12.375; Wednesday noon). */
const PIN = {
  // 2026-11-21, one rule (search.js THE ORDER): stated by a tag, then open now, then nearest — every one of these is open at Wednesday noon.
  pizza: ['Pascucci', 'Brauhaus an der Thomaskirche', 'Prestigio'],
  vietnamese: ['Pho Viet', 'Pho Hanoi', 'Maison Viet'],
  'late night': ['Auerbachs Keller', 'ALEX', 'Mephisto'],
  bakery: ['Ditsch', 'Backwerk', 'Backwerk'],
};
