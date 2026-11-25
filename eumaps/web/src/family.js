// eumeter's routines, from eumaps (docs/ROUTINES.md R2, Jim 2026-11-19:
// "eumaps can have place based routines"). Only in the Android app: the page
// hands the phone side its saved places and the Settings switch, and each
// fix its location dot already receives (◎, while the app is in front). The
// phone side (PlaceTriggers.kt) notices arriving and leaving and tells
// eumeter — ids and names only, never a coordinate. On the web nothing here
// does anything.

const bridge = () => (typeof window !== 'undefined' ? window.EumapsAndroid : null);

/** The pref behind the switch in Settings (off until the person turns it on). */
export const ROUTINE_PLACES_PREF = 'routinePlaces';

/** True when the page runs in the Android app that can offer routine triggers. */
export function canOfferRoutines() { return typeof bridge()?.familyPlaces === 'function'; }

/** Hands over the saved places and the switch (call after either changes). */
export function tellFamilyPlaces(saved, prefs) {
  const b = bridge();
  if (typeof b?.familyPlaces !== 'function') return;
  const places = (saved || []).filter((p) => p && p.key && Number.isFinite(p.lat) && Number.isFinite(p.lon))
    .map((p) => ({ key: String(p.key), name: String(p.name || 'Place'), lat: p.lat, lon: p.lon }));
  try { b.familyPlaces(JSON.stringify(places), !!prefs?.[ROUTINE_PLACES_PREF]); } catch { /* the phone side is optional */ }
}

/** One fix of the location dot. */
export function tellFamilyPosition(me, prefs) {
  const b = bridge();
  if (typeof b?.position !== 'function' || !prefs?.[ROUTINE_PLACES_PREF] || !me) return;
  try { b.position(me.lat, me.lon, Number.isFinite(me.accuracy) ? me.accuracy : 9999); } catch { /* optional */ }
}

/**
 * The switch turned from eumeter's "What is recorded" (the phone side keeps it as pending until
 * the page takes it: PlaceTriggers.setFromFamily). Taken now and each time the page comes back to
 * the front, through [apply] — the same path as Settings' own switch. True when it was taken now
 * (the hand-over then happened through [apply]).
 */
export function followFamilyPlaces(getPrefs, apply) {
  const adopt = () => {
    const b = bridge();
    if (typeof b?.familyPlacesPending !== 'function') return false;
    let p = '';
    try { p = String(b.familyPlacesPending()); } catch { return false; }
    if (p !== 'on' && p !== 'off') return false;
    const on = p === 'on';
    if (!!getPrefs()?.[ROUTINE_PLACES_PREF] === on) return false; // the same: the next hand-over clears it
    apply(on);
    return true;
  };
  if (typeof document !== 'undefined' && typeof bridge()?.familyPlacesPending === 'function') {
    document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible') adopt(); });
  }
  return adopt();
}
