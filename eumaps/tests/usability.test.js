// The usability pass of 2026-11-22 (docs/DECISIONS.md): the words and small rules in web/src/plain.js —
// what the list says while filters are on, a chip's tap, the order Back closes things in, a navigation
// link from another app — and, where there is a page (the browser suite), the pieces of ui.js they drive.
// Nothing here touches a network.

import { clearedFilters, filterNames, filterLine, chipTap, backStep, parseNavLink, fromWords, TapGate, DOUBLE_TAP } from '../web/src/plain.js';
import { parseState, encodeState } from '../web/src/state.js';

export async function usabilityTests({ ok, eq, section }) {
  section('usability: filters are named, counted and cleared');
  const none = clearedFilters();
  eq(filterNames(none), [], 'no filter on: nothing to name');
  eq(filterLine({ shown: 12, total: 84, names: [] }), '', '…and no line');
  const f = { ...none, openNow: true, diets: ['vegetarian'] };
  eq(filterNames(f), ['Open now', 'Vegetarian'], 'the filters by the names their controls carry');
  eq(filterLine({ shown: 0, total: 84, names: filterNames(f) }), '0 of 84 places pass your filters: Open now, Vegetarian', 'an emptied list names the filters (it used to blame the map)');
  eq(filterLine({ shown: 1, total: 84, names: ['Open now'] }), '1 of 84 places passes your filter: Open now', 'one place, one filter: singular');
  eq(filterLine({ shown: 84, total: 84, names: ['Takeaway'] }), 'Filter on: Takeaway', 'nothing thinned: still said, so a filter never narrows later searches unseen');
  eq(filterLine({ shown: 3, total: null, names: ['Open now', 'Vegan'] }), 'Filters on: Open now, Vegan', 'the total not known: which are on');
  const all = { openNow: true, openArrive: true, openFor: 60, withinMin: 10, localFood: true, independent: true, outdoor: true, takeaway: true, delivery: true, diets: ['gluten_free', 'halal'], kinds: ['cafe', 'gone'], cats: ['ab12', 'zz'] };
  eq(filterNames(all, { kindName: (k) => ({ cafe: 'Café' }[k] || null), catName: (id) => ({ ab12: 'Spicy' }[id] || null) }),
    ['Open now', 'Open 1 h after arrival', 'Within 10 min', 'Local food', 'Independent', 'Outdoor seating', 'Takeaway', 'Delivery', 'Gluten-free', 'Halal', 'Café', 'Spicy'],
    'every filter in the order a person meets them; a kind or category that no longer exists is passed over');
  eq([filterNames({ ...none, openFor: 30 }), filterNames({ ...none, openArrive: true }), filterNames({ ...none, openFor: 120 })], [['Open 30 min more'], ['Open on arrival'], ['Open 2 h more']], '“Open for…” as its own choices read');
  // Cleared filters are exactly the state a bare URL gives — so "Clear filters" also clears them from the link.
  eq(clearedFilters(), parseState('').filters, 'cleared = the filters of a bare URL');
  ok(!/(^|&)f=/.test(encodeState({ ...parseState('#q=pizza&f=open,veg,w:10'), filters: clearedFilters() })), 'and the link carries no filter after clearing');

  section('usability: a double tap is not a tap');
  {
    // A clock and a timer of our own: nothing waits for real.
    let now = 0, due = null;
    const gate = () => new TapGate({ now: () => now, setTimer: (f, ms) => { due = { f, at: now + ms }; return due; }, clearTimer: (t) => { if (due === t) due = null; } });
    const pass = (ms) => { now += ms; if (due && due.at <= now) { const d = due; due = null; d.f(); } };
    let g = gate(); const did = [];
    const at = (x, y) => ({ x, y });
    ok(g.tap(at(100, 100), () => did.push('a'), 'e1') && did.length === 0, 'a tap does nothing at once: it waits for a second one');
    pass(DOUBLE_TAP.waitMs - 1); eq(did, [], '…for the whole wait');
    pass(1); eq(did, ['a'], 'none came: the tap is a tap');
    g = gate(); did.length = 0; now = 0; due = null;
    g.tap(at(100, 100), () => did.push('dot'), 'e1'); g.tap(at(100, 100), () => did.push('label'), 'e1');
    pass(DOUBLE_TAP.waitMs); eq(did, ['dot', 'label'], 'one tap heard by two listeners (a dot, the map) is one tap: both act');
    g = gate(); did.length = 0; now = 0; due = null;
    g.tap(at(100, 100), () => did.push('first'), 'e1'); pass(120);
    ok(!g.tap(at(104, 97), () => did.push('second'), 'e2') && !g.tap(at(104, 97), () => did.push('second, other listener'), 'e2'), 'a second tap beside it: half of a double tap');
    pass(2000); eq(did, [], 'a double tap does nothing but zoom: neither tap opened or closed anything');
    g.tap(at(104, 97), () => did.push('later'), 'e3'); pass(DOUBLE_TAP.waitMs); eq(did, ['later'], 'the next tap after it is a tap again');
    g = gate(); did.length = 0; now = 0; due = null;
    g.tap(at(100, 100), () => did.push('here'), 'e1'); pass(150); g.tap(at(300, 400), () => did.push('there'), 'e2'); pass(DOUBLE_TAP.waitMs);
    eq(did, ['here', 'there'], 'two quick taps far apart are two taps');
    g = gate(); did.length = 0; now = 0; due = null;
    g.tap(at(100, 100), () => did.push('slow 1'), 'e1'); pass(DOUBLE_TAP.waitMs + 50);
    ok(!g.tap(at(100, 100), () => did.push('slow 2'), 'e2'), 'a slow double tap (the map still zooms): the second tap does nothing');
    pass(2000); eq(did, ['slow 1'], '…only the first had already been taken as a tap');
    g = gate(); did.length = 0; now = 0; due = null;
    g.tap(at(100, 100), () => did.push('x'), 'e1'); g.cancel(); pass(2000);
    eq(did, [], 'the map said “double click”, or a finger began to zoom: the waiting tap is dropped');
  }

  section('usability: a chip tap is on/off');
  eq([chipTap(1), chipTap(0.66), chipTap(0.33)], [0, 0, 0], 'a tap on a chip that is on switches it off — whatever it weighs (it used to step the weight down)');
  eq([chipTap(0), chipTap(-1)], [null, null], 'a tap on a chip that is off switches it on again, at the weight the search gave it (its override is dropped)');

  section('usability: Back closes one thing at a time');
  const order = [];
  const s = { ask: true, modal: true, nav: true, route: true, card: true, cardFull: true, query: true, history: false };
  for (let i = 0; i < 12; i++) {
    const step = backStep(s);
    order.push(step);
    if (!step) break;
    if (step === 'card-less') s.cardFull = false; else s[{ search: 'query' }[step] || step] = false;
  }
  eq(order, ['ask', 'modal', 'nav', 'route', 'card-less', 'card', 'search', ''], 'a question, a sheet, then following → the route → the card (details, then the card) → the search → leave');
  eq(backStep({ card: true }), 'card', 'a low card closes at once');
  eq(backStep({ query: true, history: true }), '', 'with earlier searches to step back to, Back is theirs (the words are not simply wiped)');
  eq(backStep({}), '', 'nothing open: leave');
  eq(backStep(), '', 'no state at all: leave');

  section('usability: a navigation link from another app');
  eq(parseNavLink('google.navigation:q=51.3400,12.3750&mode=w'), { lat: 51.34, lon: 12.375, name: '', mode: 'walk' }, 'a point, on foot');
  eq(parseNavLink('google.navigation:q=-12.0464,-77.0428'), { lat: -12.0464, lon: -77.0428, name: '', mode: '' }, 'a point in the south and west; no mode said');
  eq(parseNavLink('google.navigation:q=13.7563,100.5018(Wat+Pho)&mode=b'), { lat: 13.7563, lon: 100.5018, name: 'Wat Pho', mode: 'bike' }, 'a labelled point, by bike');
  eq(parseNavLink('google.navigation:q=Karl-Liebknecht-Stra%C3%9Fe+10,+Leipzig&mode=d'), { q: 'Karl-Liebknecht-Straße 10, Leipzig', mode: 'drive' }, 'an address is words to look up — and driving is said as driving');
  eq(parseNavLink('google.navigation:///?q=40.8518,14.2681'), { lat: 40.8518, lon: 14.2681, name: '', mode: '' }, 'the slashed form');
  eq(parseNavLink('GOOGLE.NAVIGATION:ll=19.4326,-99.1332'), { lat: 19.4326, lon: -99.1332, name: '', mode: '' }, 'll= as well as q=, in any case');
  eq([parseNavLink('geo:51.34,12.37'), parseNavLink('google.navigation:mode=w'), parseNavLink('google.navigation:q=0,0'), parseNavLink('google.navigation:q=95,200'), parseNavLink(''), parseNavLink(null)], [null, null, null, null, null, null], 'not a navigation link, no destination, 0,0, or off the globe: nothing');
  eq(parseNavLink('google.navigation:q=100%25+Vegan'), { q: '100% Vegan', mode: '' }, 'an escaped percent sign survives');
  eq(parseNavLink('google.navigation:q=50%+off'), { q: '50% off', mode: '' }, 'a stray percent sign does not break it');

  section('usability: where a way starts, in words');
  eq([fromWords('you'), fromWords('Where you are'), fromWords('Hotel Astoria'), fromWords('the middle of the map')], ['where you are', 'where you are', 'Hotel Astoria', 'the middle of the map'], 'you, a chosen spot, the map’s middle');
  ok(/does not know where you are/.test(fromWords('the middle of the searched area')) && /does not know where you are/.test(fromWords('')), 'the list’s default start says it is NOT where you stand');

  // ── with a page: the pieces of ui.js these drive ──
  if (typeof document === 'undefined') return;
  const { renderChips, renderPlaceCard, renderRow, renderQuickKinds, renderGearMenu, Chips } = await import('../web/src/ui.js');
  section('usability: the chip row, the card strip, the row (DOM)');
  const box = document.createElement('div');
  const calls = [];
  const chips = [{ key: 'cuisine:italian', label: 'Italian', type: 'cuisine', origin: 'typed', weight: 1 }, { key: 'cuisine:pizza', label: 'Pizza', type: 'cuisine', origin: 'graph', weight: 0.66 }];
  renderChips(box, chips, {}, (keys, w) => calls.push([keys, w]), { counts: new Map([['cuisine:italian', 4]]) });
  const it = box.querySelector('.chip[data-chip="cuisine:italian"]'), wt = box.querySelector('select[data-weight="cuisine:italian"]');
  ok(it && wt && it.getAttribute('aria-pressed') === 'true' && /How much/.test(wt.getAttribute('aria-label')) && wt.querySelector('optgroup')?.label === 'How much it counts', 'a chip is a switch, with its weight as its own labelled menu beside it');
  it.click();
  eq(calls.pop(), [['cuisine:italian'], 0], 'a tap switches it off');
  wt.value = '2'; wt.dispatchEvent(new Event('change'));
  ok(calls.length === 1 && calls[0][0][0] === 'cuisine:italian' && calls[0][1] > 0 && calls[0][1] < 1, 'the menu sets how much it counts (●●○), never off');
  calls.length = 0;
  renderChips(box, chips, { 'cuisine:italian': 0 }, (keys, w) => calls.push([keys, w]), {});
  const off = box.querySelector('.chip[data-chip="cuisine:italian"]');
  ok(off.classList.contains('is-removed') && off.getAttribute('aria-pressed') === 'false' && box.querySelector('select[data-weight="cuisine:italian"]').disabled, 'off: struck out, its weight menu at rest');
  off.click();
  eq(calls.pop(), [['cuisine:italian'], null], 'a tap switches it on again at its own weight');
  ok(/Reset suggestions/.test(box.querySelector('[data-act="chips-reset"]')?.textContent || ''), 'with anything changed, “Reset suggestions” (it read “reset”)');

  const place = { key: 'osm:n1', kind: 'restaurant', name: 'Da Mario', lat: 51.34, lon: 12.375, cuisines: ['italian'], diet: {}, names: {}, tags: {}, hours: null, hoursRaw: null, phone: '+49 341 123456; +49 341 999', website: 'https://damario.example/' };
  const res = { place, evidence: [], hours: { state: 'unknown' }, stale: null, distance: 120, travel: null, arrive: null };
  const card = document.createElement('aside');
  let savedTaps = 0;
  renderPlaceCard(card, res, { query: '', units: 'metric', full: true, onClose() {}, onToggle() {}, onShare() {}, onCopyAndOpen() {}, onSave: () => savedTaps++, saved: false });
  eq([[...card.querySelectorAll('.card-actions > *')].map((n) => n.dataset.act), [...card.querySelectorAll('.card-quick > *')].map((n) => n.dataset.act), card.querySelector('.card-details').firstElementChild.className], [['maps', 'share', 'more'], ['call', 'website', 'save'], 'card-quick'], 'Call · Website · Save are the strip’s second line: the first thing under it, on show without More');
  eq([card.querySelector('[data-act="call"]').getAttribute('href'), card.querySelector('[data-act="website"]').getAttribute('href'), card.querySelector('[data-act="save"]').textContent], ['tel:+49341123456', 'https://damario.example/', 'Save'], 'the first phone number, the website, Save');
  card.querySelector('[data-act="save"]').click();
  ok(savedTaps === 1 && card.querySelectorAll('[data-act="save"]').length === 1 && !/Save place/.test(card.textContent), 'Save is one button, in the strip — no second one buried in the details');
  ok(/Correct this place \(OpenStreetMap\)/.test(card.textContent) && !/Fix in OSM|The record/.test(card.textContent), 'plain words: no “Fix in OSM”, no “The record”');
  renderPlaceCard(card, { ...res, place: { ...place, phone: null, website: null } }, { query: '', units: 'metric', onClose() {}, onToggle() {}, onShare() {}, onCopyAndOpen() {}, onSave() {}, saved: true });
  eq([[...card.querySelectorAll('.card-quick > *')].map((n) => `${n.dataset.act}${n.disabled ? ':ghost' : ''}`), card.querySelector('[data-act="save"]').textContent, card.querySelector('[data-act="save"]').getAttribute('aria-pressed')], [['call:ghost', 'website:ghost', 'save'], 'Saved', 'true'], 'no phone, no website: ghosted, not hidden (every card keeps one shape); a saved place says Saved');
  const go = { mode: 'walk', times: {}, route: null, transit: null, canTransit: false, canPlan: false, fromName: 'the middle of the map (eumaps does not know where you are)', onChangeFrom: () => calls.push('change'), onGetTimetable: () => calls.push('get'), onRoute() {}, onTransit() {}, onOrigin() {} };
  renderPlaceCard(card, res, { query: '', units: 'metric', full: true, onClose() {}, onToggle() {}, onShare() {}, onCopyAndOpen() {}, go });
  calls.length = 0;
  ok(/^From: the middle of the map/.test(card.querySelector('[data-line="go-from"]').textContent) && !!card.querySelector('[data-act="change-from"]'), 'Getting there says where the way starts, with Change');
  ok(/no timetable for this city/.test(card.querySelector('[data-line="no-transit"]').textContent) && !!card.querySelector('[data-act="get-timetable"]') && /travelmode=transit/.test(card.querySelector('[data-act="transit-google"]').href), 'Transit never just vanishes: why, “Get one”, and the Google Maps hand-off');
  ok(/travelmode=driving/.test(card.querySelector('[data-act="drive"]').href) && /Drive \(in Google Maps\)/.test(card.querySelector('[data-act="drive"]').textContent), 'driving: a hand-off to Google Maps, said on the button');
  card.querySelector('[data-act="change-from"]').click(); card.querySelector('[data-act="get-timetable"]').click();
  eq(calls, ['change', 'get'], 'both buttons do what they say');

  const row = renderRow(res, { units: 'metric', onOpen() {}, num: 3 });
  eq([row.dataset.num, row.querySelector('.name').textContent], [undefined, 'Da Mario'], 'no row carries a number (2026-11-23), whatever it is handed; the name is the name');

  const quick = document.createElement('div');
  let door = 0;
  renderQuickKinds(quick, { food: [{ kind: 'restaurant', label: 'Restaurant' }], onPick() {}, onMore() {}, onSaved: () => door++ });
  quick.querySelector('[data-act="saved-door"]').click();
  eq([[...quick.querySelectorAll('button')].map((b) => b.textContent), door], [['Saved', 'Restaurant', 'More kinds'], 1], 'the Saved door is on the main screen, first in the row');
  // One look, one behaviour (2026-11-22): what opens a list is not a chip — it cannot be read as a filter that is on.
  const doors = [...quick.querySelectorAll('.door')], chipsIn = [...quick.querySelectorAll('.chip')];
  eq([doors.map((b) => b.dataset.act), doors.every((b) => !b.classList.contains('chip') && b.getAttribute('aria-haspopup') === 'dialog' && b.lastElementChild.tagName.toLowerCase() === 'svg'), chipsIn.map((b) => b.dataset.kind), [...quick.children].map((n) => (n.classList.contains('tool-rule') ? '|' : n.classList.contains('door') ? 'door' : 'chip')).join(' ')],
    [['saved-door', 'more-kinds'], true, ['restaurant'], 'door | chip | door'], 'Saved and More kinds are doors (words and a ›, set apart by a rule); only what searches is a chip');

  const menu = document.createElement('div');
  let marked = 0;
  renderGearMenu(menu, { prefs: { mapStyle: 'dark', units: 'auto', travelMode: 'walk' }, onChange() {}, onOpenSettings() {}, mark: { onMark: () => marked++ } });
  menu.querySelector('[data-act="mark"]').click();
  ok(marked === 1 && /Travel times/.test(menu.textContent) && !/^Minutes/m.test(menu.querySelector('[data-pref="travelMode"] .menu-label').textContent), 'the gear: “Mark the middle of the map” is the visible door to the long press; “Minutes” is “Travel times”');

  const host = document.createElement('div');
  document.body.append(host); // (in the page: “still there” is read from isConnected)
  const cs = new Chips(host, { lifeMs: 5 });
  const said = cs.say('done'), warned = cs.warn('did not happen', 'Try again', () => calls.push('again'));
  await new Promise((r) => setTimeout(r, 40));
  ok(!said.isConnected && warned.isConnected && warned.getAttribute('role') === 'alert', 'a word after an act goes by itself; something that did NOT happen stays until it is put away');
  warned.querySelector('.eu-chip-act').click();
  ok(!warned.isConnected && calls.pop() === 'again', '…and carries its action');
  const plain = cs.warn('no action here');
  await new Promise((r) => setTimeout(r, 40));
  ok(plain.isConnected, 'a warning without an action stays too');
  plain.querySelector('.eu-chip-text').click();
  ok(!plain.isConnected, '…until its words are tapped');
  host.remove();
}
