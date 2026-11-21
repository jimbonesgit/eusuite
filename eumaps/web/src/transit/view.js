// What a transit journey looks like: on the map (each leg in its line's colour, walks dashed,
// stops as rings) and in the place card (when to go, the alternatives, the legs with times,
// live delays where they were asked for). Pure builders: main.js owns the state.

import { el, icon } from '../ui.js';
import { delayWords } from './live.js';
import { pickText, EFFECTS, CAUSES } from './gtfsrt.js';
import { ageWords, REALTIME } from './realtime.js';

const phoneLangs = () => (typeof navigator !== 'undefined' ? navigator.languages || [navigator.language] : []);

/** Service alerts from a city's own feed: what is affected, in the phone's language where the feed has it; the details behind a fold. */
export function alertList(alerts, { langs = phoneLangs() } = {}) {
  if (!alerts?.length) return null;
  return el('ul', { class: 'rt-alerts', dataset: { line: 'alerts' } }, ...alerts.slice(0, 6).map((a) => {
    const head = pickText(a.header, langs) || EFFECTS[a.effect] || 'Notice';
    const more = pickText(a.description, langs), url = pickText(a.url, langs);
    const what = [EFFECTS[a.effect] && EFFECTS[a.effect] !== head ? EFFECTS[a.effect] : '', CAUSES[a.cause] || ''].filter(Boolean).join(' · ');
    return el('li', { class: `rt-alert${a.effect === 1 ? ' is-bad' : ''}`, dataset: { alert: a.id || '' } },
      el('b', {}, head), what ? el('span', { class: 'sub' }, ` (${what})`) : null,
      more || url ? el('details', {}, el('summary', {}, 'More'), more ? el('div', {}, more) : null, url && /^https:\/\//.test(url) ? el('a', { href: url, target: '_blank', rel: 'noopener' }, url) : null) : null);
  }));
}

/** "Live: Town Transit's feed, 40 s old" — or that it is old. */
export function feedWords(source, at, now = Date.now()) {
  const age = now - at;
  return `Live times from ${source?.name ? `${source.name}’s` : 'the city’s'} own feed, ${ageWords(age)} old${age > REALTIME.staleMs ? ' — the feed has not been updated lately' : ''}.`;
}

const KIND_WORD = { tram: 'Tram', metro: 'Metro', rail: 'Train', bus: 'Bus', ferry: 'Ferry', cable: 'Cable car', funicular: 'Funicular', coach: 'Coach' };
// A line the feed gives no colour: a muted colour by kind, never the accent (amber is for what can be tapped).
const KIND_COLOR = { tram: '#C46A4A', metro: '#6C8EBF', rail: '#8FA3B8', bus: '#9C8BB0', ferry: '#4FA3A5', cable: '#A89F91', funicular: '#A89F91', coach: '#9C8BB0' };

export function lineColor(route) { return route?.color || KIND_COLOR[route?.kind] || '#A89F91'; }

/** A line as a rider says it: "Tram 11", "Metro 14", "Train B", "S1", "RE50". */
export function lineLabel(route) {
  const n = String(route?.short || route?.long || '').trim();
  const word = KIND_WORD[route?.kind] || 'Line';
  if (!n) return word;
  return /^\d+[a-z]?$/i.test(n) || /^[A-Z]$/.test(n) ? `${word} ${n}` : n;
}

/** Readable text on a line's colour: the feed's text colour, else black or white by brightness. */
export function lineText(route) { return textOn(route); }
function textOn(route) {
  if (route?.text && route?.color) return route.text;
  const c = lineColor(route).slice(1);
  const [r, g, b] = [0, 2, 4].map((i) => parseInt(c.slice(i, i + 2), 16));
  return 0.299 * r + 0.587 * g + 0.114 * b > 150 ? '#14110E' : '#FFFFFF';
}

/**
 * The journey as map features: one line per leg (ride: through its stops; walk: straight, dashed)
 * and its stops — where one boards or alights is an 'end' (a ring with its name and time), a stop
 * passed is a 'stop' (a small dot). Every stop carries what its tap says (`stopWords`).
 */
export function journeyFeatures(j, tz) {
  const features = [];
  if (!j) return { type: 'FeatureCollection', features };
  for (const l of j.legs) {
    if (l.kind === 'walk') {
      if ((l.m || 0) < 5 && !l.shape) continue;
      if (!isFinite(l.from.lat) || !isFinite(l.to.lat)) continue;
      features.push({ type: 'Feature', geometry: { type: 'LineString', coordinates: l.shape || [[l.from.lon, l.from.lat], [l.to.lon, l.to.lat]] }, properties: { kind: 'walk' } });
    } else {
      const color = lineColor(l.route), line = lineLabel(l.route);
      // The line's own shape where the server gave one (transit from a server); else stop to stop.
      features.push({ type: 'Feature', geometry: { type: 'LineString', coordinates: l.shape || l.stops.map((s) => [s.lon, s.lat]) }, properties: { kind: 'ride', color } });
      l.stops.forEach((s, i) => {
        const role = i === 0 ? 'board' : i === l.stops.length - 1 ? 'alight' : 'pass';
        const time = role === 'board' ? s.dep : s.arr;
        features.push({ type: 'Feature', geometry: { type: 'Point', coordinates: [s.lon, s.lat] }, properties: {
          kind: role === 'pass' ? 'stop' : 'end', role, color, name: s.name || '', platform: s.platform || '', line, head: l.head || '',
          arr: s.arr, dep: s.dep, label: role === 'pass' ? '' : `${hm(time, tz)} ${s.name || ''}`.trim(),
        } });
      });
    }
  }
  return { type: 'FeatureCollection', features };
}

/** What a tap on a stop of the drawn journey says: its name (and platform), the line, and the times there. */
export function stopWords(p, tz) {
  const where = `${p.name || 'A stop'}${p.platform ? `, platform ${p.platform}` : ''}`;
  const line = `${p.line || ''}${p.head ? ` → ${p.head}` : ''}`;
  const t = (ms) => hm(Number(ms), tz);
  const when = p.role === 'board' ? `Board at ${t(p.dep)}` : p.role === 'alight' ? `Get off at ${t(p.arr)}` : Number(p.arr) === Number(p.dep) ? `Passes at ${t(p.arr)}` : `Arrives ${t(p.arr)} · leaves ${t(p.dep)}`;
  return { where, line, when };
}

/** Every coordinate of a journey (to bring it into view). */
export function journeyCoords(j) {
  const out = [];
  for (const l of j?.legs || []) { if (l.shape) out.push(...l.shape); else if (l.kind === 'walk') out.push([l.from.lon, l.from.lat], [l.to.lon, l.to.lat]); else for (const s of l.stops) out.push([s.lon, s.lat]); }
  return out.filter(([lon, lat]) => isFinite(lon) && isFinite(lat));
}

export function hm(ms, tz) {
  try { return new Intl.DateTimeFormat('en-GB', { hour: '2-digit', minute: '2-digit', hourCycle: 'h23', ...(tz ? { timeZone: tz } : {}) }).format(new Date(ms)); } catch { return new Date(ms).toTimeString().slice(0, 5); }
}
const mins = (ms) => Math.max(1, Math.round(ms / 60000));
const changes = (n) => (n === 0 ? 'no change' : `${n} change${n === 1 ? '' : 's'}`);

function chip(route) {
  return el('span', { class: 'line-chip', style: `background:${lineColor(route)};color:${textOn(route)}`, title: [lineLabel(route), route.long && route.long !== route.short ? route.long : '', route.agency].filter(Boolean).join(' · ') }, lineLabel(route));
}

/** "18 Nov" from "20261118". */
function dayWords(ymd, plus = 0) {
  const d = new Date(Date.UTC(+ymd.slice(0, 4), +ymd.slice(4, 6) - 1, +ymd.slice(6, 8) + plus));
  return d.toLocaleDateString('en-GB', { day: 'numeric', month: 'short', timeZone: 'UTC' });
}

/** The credit and the window of a baked timetable, in one line. */
export function timetableCredit(city) {
  if (!city) return '';
  const src = (city.sources || []).map((s) => `${s.name}${s.licence ? ` (${s.licence})` : ''}`).join('; ');
  return `Timetable on this device: ${city.name}${src ? ` — ${src}` : ''}. Scheduled times for ${dayWords(city.start)} – ${dayWords(city.start, city.days - 1)}; walks are estimates (straight line × 1.3 at 4.8 km/h).`;
}

/** One journey as the line of an alternatives list. */
function summary(j, tz, live) {
  const rides = j.legs.filter((l) => l.kind === 'ride');
  const late = live && live.arr != null ? live.arr - j.arr : 0;
  const cancelled = live?.legs?.some((x) => x.cancelled);
  return [
    el('span', { class: 'j-times' }, `${hm(j.dep, tz)} → ${hm(j.arr, tz)}`),
    el('span', { class: 'j-mins' }, `${mins(j.arr - j.dep)} min`),
    el('span', { class: 'j-chips' }, ...rides.map((l) => chip(l.route))),
    el('span', { class: 'j-changes' }, changes(j.changes)),
    cancelled ? el('span', { class: 'live is-bad' }, 'cancelled') : late ? el('span', { class: `live${late > 0 ? ' is-late' : ''}` }, delayWords(late / 1000)) : live?.anyLive ? el('span', { class: 'live' }, 'on time') : null,
  ];
}

/** The legs of the chosen journey, with times, platforms, the stops passed, and live news per leg. */
function legsList(j, tz, units, live, fmtDist) {
  const byLeg = new Map((live?.legs || []).map((x) => [x.leg, x]));
  const risk = new Set(live?.risk || []);
  const items = [];
  j.legs.forEach((l, i) => {
    if (l.kind === 'walk') {
      if ((l.seconds || 0) < 45 && l.edge !== 'end') return;
      const to = l.edge === 'end' ? 'the place' : l.to.name + (l.to.platform ? `, platform ${l.to.platform}` : '');
      items.push(el('li', { class: 'leg walk' }, el('span', { class: 'leg-time' }, hm(l.dep, tz)), el('span', { class: 'leg-what' }, icon('walk'), ` Walk ${mins(l.seconds * 1000)} min${l.m ? ` (${fmtDist(l.m, units)})` : ''} to ${to}`)));
      return;
    }
    const lv = byLeg.get(i);
    const news = [];
    if (lv?.skipped) news.push(el('span', { class: 'live is-bad' }, 'does not stop here'));
    else if (lv?.cancelled) news.push(el('span', { class: 'live is-bad' }, 'cancelled'));
    else if (lv?.matched) {
      news.push(el('span', { class: `live${lv.depDelay > 59 ? ' is-late' : ''}`, title: lv.live ? 'Live running information' : 'The server has this trip, but no live data for it' }, lv.live ? delayWords(lv.depDelay) : 'scheduled'));
      if (lv.track && lv.plannedTrack && lv.track !== lv.plannedTrack) news.push(el('span', { class: 'live is-late' }, `platform ${lv.track} (not ${lv.plannedTrack})`));
    }
    if (risk.has(i)) news.push(el('span', { class: 'live is-bad' }, 'connection at risk'));
    const passed = l.stops.slice(1, -1);
    items.push(el('li', { class: 'leg ride', style: `--line:${lineColor(l.route)}` },
      el('span', { class: 'leg-time' }, hm(l.dep, tz)),
      el('div', { class: 'leg-what' },
        el('div', {}, chip(l.route), l.head ? ` → ${l.head}` : '', ...news.map((n) => [' ', n])),
        el('div', { class: 'sub' }, `from ${l.from.name}${l.from.platform ? `, platform ${l.from.platform}` : ''}`),
        passed.length
          ? el('details', { class: 'leg-stops' }, el('summary', {}, `${passed.length + 1} stop${passed.length ? 's' : ''} · ${mins(l.arr - l.dep)} min`), el('ol', {}, ...passed.map((s) => el('li', {}, `${hm(s.arr, tz)} ${s.name}`))))
          : el('div', { class: 'sub' }, `1 stop · ${mins(l.arr - l.dep)} min`),
        el('div', { class: 'sub' }, `${hm(l.arr, tz)} at ${l.to.name}${l.to.platform ? `, platform ${l.to.platform}` : ''}${lv?.matched && lv.live && lv.arrDelay ? ` (${delayWords(lv.arrDelay)})` : ''}`))));
  });
  items.push(el('li', { class: 'leg end' }, el('span', { class: 'leg-time' }, hm(j.arr, tz)), el('span', { class: 'leg-what' }, live && live.arr != null && live.arr !== j.arr ? `Arrive (live ${hm(live.arr, tz)})` : 'Arrive')));
  return el('ol', { class: 'transit-legs' }, ...items);
}

/**
 * The transit part of "Getting there".
 *   t: { busy, error, result: engine.plan answer, sel, when: { mode: 'now'|'leave'|'arrive', time: 'HH:MM' }, live: null | { busy } | { error } | merged, liveHost }
 *   on: { onWhen(when), onSelect(i), onClear() }
 */
export function renderTransitPlan(t, { tz, units, fmtDist, on }) {
  const out = [];
  const when = t.when || { mode: 'now', time: '' };
  const picker = el('div', { class: 'transit-when' },
    (() => {
      const s = el('select', { 'aria-label': 'When', dataset: { act: 'transit-when' }, onChange: (e) => on.onWhen({ mode: e.target.value, time: when.time || hm(Date.now(), tz) }) });
      for (const [v, l] of [['now', 'Leave now'], ['leave', 'Leave at'], ['arrive', 'Arrive by']]) s.append(el('option', { value: v, selected: when.mode === v }, l));
      return s;
    })(),
    when.mode === 'now' ? null : el('input', { type: 'time', value: when.time || hm(Date.now(), tz), 'aria-label': when.mode === 'arrive' ? 'Arrive by' : 'Leave at', dataset: { act: 'transit-time' }, onChange: (e) => on.onWhen({ mode: when.mode, time: e.target.value }) }));
  out.push(picker);
  if (t.busy) { out.push(el('div', { class: 'line go-busy' }, 'Finding journeys on this device…')); return out; }
  if (t.error) { out.push(el('div', { class: 'line go-error' }, t.error)); return out; }
  const r = t.result;
  if (!r) return out;
  if (r.outside && r.city) out.push(el('div', { class: 'line go-error' }, `The timetable on this device runs ${dayWords(r.city.start)} – ${dayWords(r.city.start, r.city.days - 1)}; this day is outside it.`));
  else if (!r.journeys.length && r.walk) out.push(el('div', { class: 'line', dataset: { line: 'walk-wins' } }, `Walking is the way: about ${mins(r.walk.seconds * 1000)} min. No ride ${when.mode === 'arrive' ? 'lets you leave' : 'gets you there'} enough sooner to be worth it.`));
  else if (!r.journeys.length) out.push(el('div', { class: 'line' }, r.server ? 'No transit data here — this server knows no journey to this place at this time.' : 'No journey by public transport within reach at this time.'));
  const sel = Math.min(t.sel || 0, Math.max(0, r.journeys.length - 1));
  if (r.journeys.length) {
    out.push(el('div', { class: 'transit-alts', role: 'listbox', 'aria-label': 'Journeys' },
      ...r.journeys.map((j, i) => el('button', { type: 'button', class: `journey-row${i === sel ? ' is-on' : ''}`, role: 'option', 'aria-selected': String(i === sel), dataset: { act: 'journey', i: String(i) }, onClick: () => on.onSelect(i) }, ...summary(j, tz, i === sel && t.live?.legs ? t.live : null)))));
    const j = r.journeys[sel];
    out.push(legsList(j, tz, units, t.live?.legs ? t.live : null, fmtDist));
  }
  if (r.walk && r.journeys.length) out.push(el('div', { class: 'line sub' }, `On foot all the way: about ${mins(r.walk.seconds * 1000)} min.`));
  // live: said only when it was asked
  const lv = t.live;
  if (lv?.busy) out.push(el('div', { class: 'line sub go-busy' }, `Checking live times with ${t.liveHost}…`));
  else if (lv?.feedError) out.push(el('div', { class: 'line sub', dataset: { line: 'live-feed' } }, `Scheduled times — the city’s live feed ${lv.feedError}.`));
  else if (lv?.error) out.push(el('div', { class: 'line sub' }, `Live times could not be checked (${lv.error}) — scheduled times shown.`));
  else if (lv?.legs && lv.src === 'feed') {
    // the city's own feed (GTFS-Realtime, read on this device): live where it says so, scheduled elsewhere — and how old it is
    const al = alertList(lv.alerts);
    if (al) out.push(al);
    out.push(el('div', { class: 'line sub', dataset: { line: 'live-feed' } }, `${feedWords(lv.source, lv.at)}${lv.anyLive ? '' : ' It has nothing for this journey: scheduled times.'}`));
    if (lv.credit) out.push(el('div', { class: 'line go-credit' }, lv.credit));
  } else if (lv?.legs) {
    out.push(el('div', { class: 'line sub' }, `Live times from ${lv.host} at ${hm(lv.at, tz)}${lv.anyLive ? '' : ' — it has no live data for this journey'}.`));
    if (lv.alt) out.push(el('div', { class: 'line live-alt' }, el('b', {}, 'Live alternative: '), `${hm(lv.alt.start, tz)} → ${hm(lv.alt.end, tz)} · ${lv.alt.line} · ${changes(lv.alt.changes)}${lv.alt.from ? ` · from ${lv.alt.from}${lv.alt.track ? `, platform ${lv.alt.track}` : ''}` : ''}`));
    out.push(el('div', { class: 'line go-credit' }, lv.credit));
  }
  out.push(el('div', { class: 'line go-credit' }, r.city ? timetableCredit(r.city) : r.server ? `${r.server.live ? 'Live and scheduled' : 'Scheduled'} times from ${r.server.host}, asked on your tap at ${hm(r.server.at, tz)}. ${r.server.credit || ''}`.trim() : ''));
  // (On the card the strip's Route button and the map's pill clear it: no third Clear there — `onClear` is left out.)
  if (on.onClear) out.push(el('button', { type: 'button', class: 'btn text small', dataset: { act: 'clear-transit' }, onClick: () => on.onClear() }, 'Clear route'));
  return out;
}
