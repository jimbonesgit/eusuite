// "RECORD WHERE I GO" — the page's half (Jim, 2026-11-20: "ask users if they want to record
// location … making clear it never leaves the app except via eusync and never goes back to anyone
// you dont share it with"). Only in the Android app: the phone side (LocationRecorder.kt,
// LocationLog.kt) holds the permission, the fixes and the files; this draws the one gentle ask,
// the Settings lines, and the plain page of days.
//
//   ask        once, as a card over the map after the person first uses ◎ — never again after an
//              answer either way (prefs.recordAsked); Settings keeps the switch.
//   steps      1. Android's location prompt; 2. "Allow all the time", which Android 11+ grants only
//              in its settings — explained here BEFORE the button that goes there.
//   at boot    once recording begins, one more plain ask: "Start again after the phone restarts?"
//              Yes / No, neither preselected (Jim, 2026-11-20: "always let user decide"). Asked once
//              (the phone keeps the answer: state.boot); Settings keeps a switch. Undecided = no.
//   the days   newest first; Show draws one day on the map (a line and its points); Delete a day, or all.

import { el, icon } from './ui.js';

const bridge = () => (typeof window !== 'undefined' ? window.EumapsAndroid : null);

/** True in the Android app that can record. */
export function canRecord() { return typeof bridge()?.recordState === 'function'; }

function read(fn, ...args) {
  try { return JSON.parse(bridge()[fn](...args)); } catch { return null; }
}

/** What the phone says: { wanted, foreground, precise, background, recording, settingsStep, allTheTime, boot? }. */
export function recordState() { return canRecord() ? read('recordState') : null; }

export const RECORD_ASKED_PREF = 'recordAsked';

/** The words of the start-at-boot ask and its Settings switch. */
export const BOOT_QUESTION = 'Start again after the phone restarts?';
export const BOOT_WORDS = 'After a restart, recording waits until you next open eumaps — unless you say yes here. You can change this in Settings › Where I go.';

/** The words the ask and Settings share: where it is kept, and the only way it leaves. */
export const KEPT_WORDS = 'It stays in eumaps on this phone. It leaves eumaps only through eusync — your own carrying, to your own devices — and never goes to anyone you don’t share it with.';

/** "Fri 20 Nov" for "2026-11-20", in the phone's language. */
export function dayWords(date) {
  const [y, m, d] = String(date).split('-').map(Number);
  if (!y || !m || !d) return String(date);
  try { return new Date(y, m - 1, d).toLocaleDateString(undefined, { weekday: 'short', day: 'numeric', month: 'short' }); } catch { return String(date); }
}

const TRACK_SRC = 'eumaps-track';

/** Draws one day: a line through the fixes in time order and a dot for each. */
export function drawTrack(map, fixes) {
  if (!map) return false;
  const pts = (fixes || []).filter((f) => Number.isFinite(f[1]) && Number.isFinite(f[2]));
  const data = { type: 'FeatureCollection', features: [
    { type: 'Feature', geometry: { type: 'LineString', coordinates: pts.map((f) => [f[2], f[1]]) }, properties: {} },
    ...pts.map((f) => ({ type: 'Feature', geometry: { type: 'Point', coordinates: [f[2], f[1]] }, properties: { at: f[0] } })),
  ] };
  const amber = (getComputedStyle(document.documentElement).getPropertyValue('--amber') || '').trim() || '#D4860A';
  try {
    if (map.getSource(TRACK_SRC)) map.getSource(TRACK_SRC).setData(data);
    else {
      map.addSource(TRACK_SRC, { type: 'geojson', data });
      map.addLayer({ id: `${TRACK_SRC}-line`, type: 'line', source: TRACK_SRC, filter: ['==', ['geometry-type'], 'LineString'], paint: { 'line-color': amber, 'line-width': 3, 'line-opacity': 0.8 } });
      map.addLayer({ id: `${TRACK_SRC}-dots`, type: 'circle', source: TRACK_SRC, filter: ['==', ['geometry-type'], 'Point'], paint: { 'circle-radius': 3.5, 'circle-color': amber, 'circle-stroke-color': '#14110E', 'circle-stroke-width': 1 } });
    }
  } catch { return false; }
  if (pts.length) {
    let w = Infinity, s = Infinity, e = -Infinity, n = -Infinity;
    for (const f of pts) { w = Math.min(w, f[2]); e = Math.max(e, f[2]); s = Math.min(s, f[1]); n = Math.max(n, f[1]); }
    try { map.fitBounds([[w, s], [e, n]], { padding: 48, maxZoom: 16, duration: 600 }); } catch { /* a map without size */ }
  }
  return true;
}

export function clearTrack(map) {
  try {
    for (const id of [`${TRACK_SRC}-dots`, `${TRACK_SRC}-line`]) if (map?.getLayer(id)) map.removeLayer(id);
    if (map?.getSource(TRACK_SRC)) map.removeSource(TRACK_SRC);
  } catch { /* the style went away with it */ }
}

/**
 * The controller main.js keeps. `host` = { getMap, prefs (live object), savePref(k, v), setStatus,
 * closeModals, onChange() (Settings redraws) }.
 */
export function recordController(host) {
  let state = recordState();
  let card = null;
  let walking = false; // someone said yes and is being walked through the steps (a resume or a state change moves them on)
  let pill = null;

  const sheet = () => document.getElementById('kinds');
  const scrim = () => document.getElementById('scrim');

  function closeCard() { card?.remove(); card = null; }
  function stopWalking() { closeCard(); walking = false; }

  /** "Start again after the phone restarts?" — once, while recording is on and the person has not answered. */
  function askBoot() {
    if (!state?.wanted || typeof state.boot === 'boolean' || typeof bridge()?.recordBoot !== 'function') return false;
    // Neither answer is pushed: same weight, No first as everywhere else.
    showCard(BOOT_QUESTION, [BOOT_WORDS], [
      ['No', () => { closeCard(); bridge().recordBoot(false); }, 'tonal'],
      ['Yes', () => { closeCard(); bridge().recordBoot(true); }, 'tonal'],
    ]);
    return true;
  }

  function showCard(title, lines, acts) {
    card?.remove();
    const wrap = document.getElementById('map-wrap') || document.body;
    card = el('div', { class: 'record-card', role: 'dialog', 'aria-label': title },
      el('h2', {}, title),
      ...lines.map((t) => el('p', {}, t)),
      el('div', { class: 'record-acts' }, ...acts.map(([label, fn, kind = 'text']) => el('button', { type: 'button', class: `btn ${kind}`, onClick: fn }, label))));
    wrap.append(card);
  }

  const asked = () => host.savePref(RECORD_ASKED_PREF, true);

  /** The next step for someone who said yes, or nothing once it records. */
  function step() {
    state = recordState();
    if (!state?.wanted) { stopWalking(); return; }
    if (state.recording) {
      if (walking) { stopWalking(); (host.notify || host.setStatus)('Recording where you go. Settings › Where I go shows the days.'); askBoot(); }
      return;
    }
    walking = true;
    if (!state.foreground) {
      showCard('Location is not allowed', ['Android was told no, so nothing is recorded. You can allow it in Android’s settings for eumaps, or leave recording off.'], [
        ['Leave it off', () => { stopWalking(); bridge().recordOff(); }],
        ['Open Android’s settings', () => bridge().recordOpenSettings(), 'tonal'],
      ]);
      return;
    }
    const choice = `“${state.allTheTime}”`;
    showCard('One more step', [
      'To record while eumaps is closed, Android has to let eumaps have your location all the time.',
      state.settingsStep
        ? `Android’s settings open next, at eumaps’ location permission: choose ${choice}, then come back here.`
        : `Android asks next: choose ${choice}.`,
      'Recording uses no GPS of its own: a few times an hour at most, and only when you move.',
    ], [
      ['Not now', () => stopWalking()],
      [state.settingsStep ? 'Open Android’s settings' : 'Continue', () => bridge().recordAllTheTime(), 'tonal'],
    ]);
  }

  if (canRecord()) {
    window.__eumapsRecord = (s) => { state = s || recordState(); if (walking) step(); host.onChange?.(); };
  }

  const api = {
    get available() { return canRecord(); },
    get state() { return state; },

    /** After the person first uses ◎: the one ask, unless it was answered before or recording is already on. */
    maybeAsk() {
      if (!canRecord() || host.prefs[RECORD_ASKED_PREF] || card) return;
      state = recordState();
      if (state?.wanted) return;
      showCard('Record where you go?', [
        'eumaps can keep a record of where you have been, so you can look back at a day on the map — and so eumeter’s routines can notice you arriving at a saved place with eumaps closed.',
        KEPT_WORDS,
        'Off unless you say yes. Settings › Where I go shows the days, deletes them, and stops it at once.',
      ], [
        ['Not now', () => { asked(); closeCard(); }],
        ['Yes, record', () => { asked(); walking = true; bridge().recordOn(); }, 'tonal'],
      ]);
    },

    /** The Settings switch. */
    set(on) {
      if (!canRecord()) return;
      host.savePref(RECORD_ASKED_PREF, true);
      if (on) { walking = true; bridge().recordOn(); } else { stopWalking(); bridge().recordOff(); }
    },

    /** The Settings switch "Start again after the phone restarts". */
    setBoot(on) {
      if (typeof bridge()?.recordBoot !== 'function') return;
      bridge().recordBoot(!!on);
    },

    /** Settings' "Allow all the time" button (recording wanted, Android not yet allowing it). */
    continueSteps() { walking = true; step(); },

    /** What Settings shows. */
    settingsView() {
      if (!canRecord()) return null;
      state = recordState() || state;
      const days = read('recordDays') || [];
      return { ...(state || {}), days: days.length };
    },

    /** The plain page of days. */
    openDays() {
      host.closeModals();
      const box = sheet();
      if (!box) return;
      let confirm = null; // the date (or 'all') whose Delete was tapped once
      const draw = () => {
        const days = read('recordDays') || [];
        const st = recordState() || {};
        box.replaceChildren(
          el('div', { class: 'grab', 'aria-hidden': 'true' }),
          el('div', { class: 'sheet-head' }, el('h2', {}, 'Where I’ve been'), el('button', { type: 'button', class: 'icon-btn ghost', 'aria-label': 'Close', title: 'Close', onClick: host.closeModals }, icon('close'))),
          el('div', { class: 'sheet-body' },
            el('p', { class: 'note' }, `${st.recording ? 'Recording.' : st.wanted ? 'Not recording: Android does not allow it yet (Settings › Where I go).' : 'Not recording.'} ${KEPT_WORDS}`),
            ...days.map((d) => el('div', { class: 'kept-row', dataset: { day: d.date } },
              el('span', { class: 'kept-name' }, `${dayWords(d.date)} · ${d.count} point${d.count === 1 ? '' : 's'}`),
              el('span', {},
                el('button', { type: 'button', class: 'btn text small', onClick: () => api.showDay(d.date) }, 'Show'),
                el('button', { type: 'button', class: 'btn text small', onClick: () => {
                  if (confirm !== d.date) { confirm = d.date; draw(); return; }
                  bridge().recordDeleteDay(d.date); confirm = null; if (pill?.dataset.day === d.date) api.hideDay(); draw(); host.onChange?.();
                } }, confirm === d.date ? 'Delete for good' : 'Delete')))),
            days.length > 1 ? el('button', { type: 'button', class: 'btn text small', style: 'margin-top:12px', onClick: () => {
              if (confirm !== 'all') { confirm = 'all'; draw(); return; }
              bridge().recordDeleteAll(); confirm = null; api.hideDay(); draw(); host.onChange?.();
            } }, confirm === 'all' ? `Delete all ${days.length} days for good` : 'Delete all') : null,
          ),
        );
      };
      draw();
      box.hidden = false;
      scrim().hidden = false;
    },

    /** One day on the map, with a pill to put it away. */
    showDay(date) {
      const fixes = read('recordDay', date) || [];
      host.closeModals();
      const map = host.getMap();
      if (!drawTrack(map, fixes)) { host.setStatus('The day could not be drawn on this map.', true); return; }
      pill?.remove();
      pill = el('button', { type: 'button', class: 'map-pill track-pill', dataset: { day: date }, title: 'Hide this day', onClick: () => api.hideDay() }, `${dayWords(date)} · ${fixes.length} point${fixes.length === 1 ? '' : 's'}  ✕`);
      (document.getElementById('map-wrap') || document.body).append(pill);
    },

    hideDay() { clearTrack(host.getMap()); pill?.remove(); pill = null; },
  };
  return api;
}
