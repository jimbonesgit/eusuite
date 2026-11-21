// GTFS-Realtime, read on the device: a city's live feeds (trip updates — delays, cancellations,
// stops skipped — and service alerts) are protobuf FeedMessages. This is a small reader of just
// the fields eumaps uses (gtfs-realtime.proto, v2.0), with no library. Unknown fields are skipped,
// so a feed with extensions reads the same. No DOM in here: it runs in the transit worker too.
//
//   FeedMessage { 1 header { 1 version, 2 incrementality, 3 timestamp }, 2 entity* }
//   FeedEntity  { 1 id, 2 is_deleted, 3 trip_update, 5 alert }            (4 vehicle: not read)
//   TripUpdate  { 1 trip, 2 stop_time_update*, 4 timestamp, 5 delay }
//   TripDescriptor { 1 trip_id, 2 start_time, 3 start_date, 4 schedule_relationship, 5 route_id, 6 direction_id }
//   StopTimeUpdate { 1 stop_sequence, 2 arrival, 3 departure, 4 stop_id, 5 schedule_relationship }
//   StopTimeEvent  { 1 delay (int32), 2 time (int64), 3 uncertainty, 4 scheduled_time (int64, experimental) }
//   Alert { 1 active_period* {1 start, 2 end}, 5 informed_entity* EntitySelector, 6 cause, 7 effect,
//           8 url, 10 header_text, 11 description_text }   TranslatedString { 1 translation* {1 text, 2 language} }
//   EntitySelector { 1 agency_id, 2 route_id, 3 route_type, 4 trip, 5 stop_id, 6 direction_id }

export const TRIP_REL = { SCHEDULED: 0, ADDED: 1, UNSCHEDULED: 2, CANCELED: 3, REPLACEMENT: 5, DUPLICATED: 6, DELETED: 7 };
export const STOP_REL = { SCHEDULED: 0, SKIPPED: 1, NO_DATA: 2, UNSCHEDULED: 3 };
export const EFFECTS = { 1: 'No service', 2: 'Reduced service', 3: 'Significant delays', 4: 'Detour', 5: 'Additional service', 6: 'Modified service', 7: 'Notice', 8: 'Notice', 9: 'Stop moved', 10: 'Notice', 11: 'Accessibility' };
export const CAUSES = { 3: 'technical problem', 4: 'strike', 5: 'demonstration', 6: 'accident', 7: 'holiday', 8: 'weather', 9: 'maintenance', 10: 'construction', 11: 'police activity', 12: 'medical emergency' };

/** The id hash the baker stores per trip (bake_transit.py fnv1a32): FNV-1a, 32 bits, over UTF-8. */
export function fnv1a32(s) {
  let h = 0x811c9dc5;
  for (const b of new TextEncoder().encode(String(s))) { h ^= b; h = Math.imul(h, 0x01000193) >>> 0; }
  return h >>> 0;
}

class Reader {
  constructor(u, start = 0, end = u.length) { this.u = u; this.i = start; this.end = end; }
  more() { return this.i < this.end; }
  /** A varint as [low 32 bits, high 32 bits] (both unsigned). */
  varint() {
    let lo = 0, hi = 0, shift = 0, b;
    do {
      if (this.i >= this.end) throw new Error('varint runs past the end');
      b = this.u[this.i++];
      if (shift < 28) lo |= (b & 0x7f) << shift;
      else if (shift === 28) { lo |= (b & 0x0f) << 28; hi |= (b & 0x7f) >> 4; }
      else hi |= (b & 0x7f) << (shift - 32 + 0);
      shift += 7;
    } while (b & 0x80 && shift < 70);
    return [lo >>> 0, hi >>> 0];
  }
  uint() { const [lo, hi] = this.varint(); return hi * 4294967296 + lo; }
  /** int32 / int64 (two's complement), as a JS number. */
  int() { const [lo, hi] = this.varint(); return hi & 0x80000000 ? -((~hi >>> 0) * 4294967296 + ((~lo >>> 0) + 1)) : hi * 4294967296 + lo; }
  tag() { const t = this.uint(); return [Math.floor(t / 8), t & 7]; }
  bytes() { const n = this.uint(); const s = this.i; this.i += n; if (this.i > this.end) throw new Error('field runs past the end'); return [s, this.i]; }
  string() { const [s, e] = this.bytes(); return new TextDecoder().decode(this.u.subarray(s, e)); }
  sub() { const [s, e] = this.bytes(); return new Reader(this.u, s, e); }
  skip(wire) {
    if (wire === 0) this.varint();
    else if (wire === 1) this.i += 8;
    else if (wire === 2) this.bytes();
    else if (wire === 5) this.i += 4;
    else throw new Error(`wire type ${wire} not readable`);
  }
}

function event(r) { const o = {}; while (r.more()) { const [f, w] = r.tag(); if (f === 1 && w === 0) o.delay = (r.int() << 0); else if (f === 2 && w === 0) o.time = r.int(); else if (f === 4 && w === 0) o.scheduled = r.int(); else r.skip(w); } return o; }
function descriptor(r) {
  const o = {};
  while (r.more()) {
    const [f, w] = r.tag();
    if (f === 1 && w === 2) o.tripId = r.string(); else if (f === 2 && w === 2) o.startTime = r.string(); else if (f === 3 && w === 2) o.startDate = r.string();
    else if (f === 4 && w === 0) o.rel = r.uint(); else if (f === 5 && w === 2) o.routeId = r.string(); else if (f === 6 && w === 0) o.dir = r.uint(); else r.skip(w);
  }
  return o;
}
function stopTimeUpdate(r) {
  const o = {};
  while (r.more()) {
    const [f, w] = r.tag();
    if (f === 1 && w === 0) o.seq = r.uint(); else if (f === 2 && w === 2) o.arr = event(r.sub()); else if (f === 3 && w === 2) o.dep = event(r.sub());
    else if (f === 4 && w === 2) o.stopId = r.string(); else if (f === 5 && w === 0) o.rel = r.uint(); else r.skip(w);
  }
  return o;
}
function tripUpdate(r) {
  const o = { trip: {}, stus: [] };
  while (r.more()) {
    const [f, w] = r.tag();
    if (f === 1 && w === 2) o.trip = descriptor(r.sub()); else if (f === 2 && w === 2) o.stus.push(stopTimeUpdate(r.sub()));
    else if (f === 4 && w === 0) o.timestamp = r.uint(); else if (f === 5 && w === 0) o.delay = (r.int() << 0); else r.skip(w);
  }
  return o;
}
function translated(r) {
  const out = [];
  while (r.more()) {
    const [f, w] = r.tag();
    if (f === 1 && w === 2) { const t = r.sub(), x = { text: '', lang: '' }; while (t.more()) { const [g, v] = t.tag(); if (g === 1 && v === 2) x.text = t.string(); else if (g === 2 && v === 2) x.lang = t.string(); else t.skip(v); } out.push(x); }
    else r.skip(w);
  }
  return out;
}
function selector(r) {
  const o = {};
  while (r.more()) {
    const [f, w] = r.tag();
    if (f === 1 && w === 2) o.agencyId = r.string(); else if (f === 2 && w === 2) o.routeId = r.string(); else if (f === 3 && w === 0) o.routeType = r.uint();
    else if (f === 4 && w === 2) o.trip = descriptor(r.sub()); else if (f === 5 && w === 2) o.stopId = r.string(); else r.skip(w);
  }
  return o;
}
function alert(r, id) {
  const o = { id, periods: [], entities: [], effect: 0, cause: 0, header: [], description: [], url: [] };
  while (r.more()) {
    const [f, w] = r.tag();
    if (f === 1 && w === 2) { const p = r.sub(), x = {}; while (p.more()) { const [g, v] = p.tag(); if (g === 1 && v === 0) x.start = p.uint(); else if (g === 2 && v === 0) x.end = p.uint(); else p.skip(v); } o.periods.push(x); }
    else if (f === 5 && w === 2) o.entities.push(selector(r.sub()));
    else if (f === 6 && w === 0) o.cause = r.uint(); else if (f === 7 && w === 0) o.effect = r.uint();
    else if (f === 8 && w === 2) o.url = translated(r.sub()); else if (f === 10 && w === 2) o.header = translated(r.sub()); else if (f === 11 && w === 2) o.description = translated(r.sub());
    else r.skip(w);
  }
  return o;
}

/**
 * A FeedMessage's bytes → { timestamp (s, the feed's own), trips: [TripUpdate], alerts: [Alert] }.
 * Throws on bytes that are not a feed (the caller keeps the timetable's times).
 */
export function decodeFeed(bytes) {
  const u = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes);
  const r = new Reader(u);
  const out = { timestamp: 0, version: '', trips: [], alerts: [] };
  let sawHeader = false;
  while (r.more()) {
    const [f, w] = r.tag();
    if (f === 1 && w === 2) {
      sawHeader = true;
      const h = r.sub();
      while (h.more()) { const [g, v] = h.tag(); if (g === 1 && v === 2) out.version = h.string(); else if (g === 3 && v === 0) out.timestamp = h.uint(); else h.skip(v); }
    } else if (f === 2 && w === 2) {
      const e = r.sub();
      let id = '', deleted = false, tu = null, al = null;
      while (e.more()) {
        const [g, v] = e.tag();
        if (g === 1 && v === 2) id = e.string(); else if (g === 2 && v === 0) deleted = !!e.uint();
        else if (g === 3 && v === 2) tu = tripUpdate(e.sub()); else if (g === 5 && v === 2) al = alert(e.sub(), id); else e.skip(v);
      }
      if (deleted) continue;
      if (tu) out.trips.push(tu);
      if (al) { al.id = id; out.alerts.push(al); }
    } else r.skip(w);
  }
  if (!sawHeader) throw new Error('not a GTFS-Realtime feed (no header)');
  return out;
}

/** The text of a translated string in the first of `langs` it has, else the untagged, else the first. */
export function pickText(list, langs = []) {
  if (!list?.length) return '';
  for (const l of langs) { const base = String(l).toLowerCase().split('-')[0]; const x = list.find((t) => t.lang && t.lang.toLowerCase().split('-')[0] === base); if (x) return x.text; }
  return (list.find((t) => !t.lang) || list[0]).text;
}
