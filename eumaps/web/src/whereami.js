// WHERE YOU ARE, AT ONCE (Jim, 2026-12-28: "takes forever to find me despite google maps being used for GPS that
// very minute, the phone knows where it is"). The dot used to wait for ONE new answer from the browser: a coarse one
// on opening, a precise one on ◎, and the precise watch was only started after that answer came. In the Android
// app that is one provider of the phone, asked afresh; what the phone already knew was never read.
//
// Now: in the Android app the phone's last known place is the dot at once (HereNow.kt hands it over; no new
// permission); a coarse fix and a precise one are asked for TOGETHER (raceFixes) and the dot moves to whichever
// comes, the finer one staying (worthTaking). Nothing leaves the device.

/** As old as the browser's own "maximumAge" on opening: a place this young is where you are. */
export const FRESH_MS = 120000;
const okFix = (f) => !!f && Number.isFinite(f.lat) && Number.isFinite(f.lon) && Math.abs(f.lat) <= 90 && Math.abs(f.lon) <= 180 && !(f.lat === 0 && f.lon === 0) && Number.isFinite(f.at) && f.at > 0;

function metres(a, b) {
  const rad = Math.PI / 180, dLat = (b.lat - a.lat) * rad, dLon = (b.lon - a.lon) * rad * Math.cos(((a.lat + b.lat) / 2) * rad);
  return 6371000 * Math.sqrt(dLat * dLat + dLon * dLon);
}

/** A place that was measured: numbers, on the Earth, not 0,0, with a time. */
export const isPlace = okFix;

/**
 * Whether an answer that is NOT the precise watch's (the coarse one, one handed over by the Android
 * app) should replace the dot: when there is no dot yet, when it is at least as fine, or when the dot
 * lies outside its circle (you are somewhere else). What is turned away: a coarse answer arriving
 * after a precise one, however late it comes. The precise watch's own fixes are always taken.
 */
export function worthTaking(cur, next) {
  if (!okFix(next)) return false;
  if (!cur) return true;
  if (next.at < cur.at - 5000) return false; // what was known before the dot stood where it stands
  if (next.accuracy == null || cur.accuracy == null) return next.accuracy != null || cur.accuracy == null;
  // The dot's own circle grows at a walk's pace with its age: a fine place of this morning does not hold off a rough one of now.
  if (next.accuracy <= cur.accuracy + (Math.max(0, next.at - cur.at) / 1000) * 1.4) return true;
  return metres(cur, next) > next.accuracy;
}

/**
 * A coarse fix and a precise one asked for at the same moment. `onFix(pos, 'coarse' | 'fine')` gets
 * every answer (the caller weighs the coarse ones: worthTaking); `onFail` is called once, and only if nothing came: at once when location
 * is not allowed (code 1), when both ways gave up, or after `timeoutMs` with no answer (code 3) — a
 * watch never gives up by itself. → the watch's id (null when `watch` is false: the precise one is
 * then asked once).
 */
export function raceFixes({ geo, onFix, onFail, watch = true, timeoutMs = 12000, timers = globalThis }) {
  let got = false, failed = false, coarse = null, fine = null;
  const fail = (err) => { if (got || failed) return; failed = true; timers.clearTimeout(deadline); onFail(err); };
  const deadline = timers.setTimeout(() => fail({ code: 3 }), timeoutMs);
  const fix = (which) => (pos) => { got = true; timers.clearTimeout(deadline); onFix(pos, which); };
  const lost = (which) => (err) => {
    if (err?.code === 1) { fail(err); return; }
    if (which === 'coarse') coarse = err || { code: 2 }; else fine = err || { code: 2 };
    if (coarse && fine) fail(coarse.code === 3 || fine.code === 3 ? { code: 3 } : coarse);
  };
  geo.getCurrentPosition(fix('coarse'), lost('coarse'), { enableHighAccuracy: false, timeout: timeoutMs, maximumAge: FRESH_MS });
  if (watch) return geo.watchPosition(fix('fine'), lost('fine'), { enableHighAccuracy: true, maximumAge: 10000 });
  geo.getCurrentPosition(fix('fine'), lost('fine'), { enableHighAccuracy: true, timeout: timeoutMs, maximumAge: 60000 });
  return null;
}
