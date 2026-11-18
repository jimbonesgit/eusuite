// A city's baked timetable (bake/bake_transit.py → <food layer>/transit/<id>.bin), read into
// typed arrays plus the indexes the router needs. The file format is described in the baker,
// whose decode() is this file's twin. No DOM in here: it runs in the page and in a worker.

export const KIND_NAMES = ['tram', 'metro', 'rail', 'bus', 'ferry', 'cable', 'funicular', 'coach'];
export const NO_COLOR = 0xFFFFFFFF;
export const NO_BOARD = 1, NO_ALIGHT = 2;
const SIZES = { u8: 1, u16: 2, u32: 4, i32: 4 };
const TYPES = { u8: Uint8Array, u16: Uint16Array, u32: Uint32Array, i32: Int32Array };

/** gzip-wrapped (unwrapped here) or plain bytes. */
export async function gunzipBytes(buf) {
  const u = new Uint8Array(buf);
  if (u.length < 2 || u[0] !== 0x1f || u[1] !== 0x8b) return u;
  const stream = new Blob([u]).stream().pipeThrough(new DecompressionStream('gzip'));
  return new Uint8Array(await new Response(stream).arrayBuffer());
}

function unshuffle(u, off, n, size, Type) {
  const out = new Type(n);
  if (size === 1) { out.set(u.subarray(off, off + n)); return out; }
  const bytes = new Uint8Array(out.buffer);
  for (let p = 0; p < size; p++) { const src = off + p * n; for (let i = 0, j = p; i < n; i++, j += size) bytes[j] = u[src + i]; }
  return out;
}

/** Plain bytes → { meta, a: { section: typed array } }. Throws on anything that is not a timetable. */
export function decodeTimetable(u) {
  if (u.length < 12 || u[0] !== 0x45 || u[1] !== 0x55 || u[2] !== 0x54 || u[3] !== 0x54 || u[4] !== 1) throw new Error('not an eumaps timetable');
  const n = new DataView(u.buffer, u.byteOffset + 8, 4).getUint32(0, true);
  const meta = JSON.parse(new TextDecoder().decode(u.subarray(12, 12 + n)));
  let off = 12 + n;
  const a = {};
  for (const [name, t, cnt] of meta.sections) { a[name] = unshuffle(u, off, cnt, SIZES[t], TYPES[t]); off += cnt * SIZES[t]; }
  if (off !== u.length) throw new Error('timetable is cut short');
  return { meta, a };
}

const M_LAT = 111194.93;

/**
 * The router's view of one city: arrays expanded (absolute trip departures, cumulative
 * profile offsets), the stop → (pattern, position) index, the footpaths both ways, and a
 * grid to find stops near a point.
 */
export class Timetable {
  constructor({ meta, a }) {
    this.meta = meta; this.a = a;
    const S = meta.strings;
    this.names = S.names; this.platforms = S.platforms; this.routeNames = S.routes; this.headsigns = S.headsigns;
    const N = this.nStops = a.spLat.length;
    this.nPatterns = a.ptRoute.length;
    // trips: absolute departures (stored as steps inside each pattern)
    const tDep = this.tDep = new Int32Array(a.trDep.length);
    for (let p = 0; p < this.nPatterns; p++) {
      let v = 0;
      for (let k = a.ptTrips[p]; k < a.ptTrips[p + 1]; k++) { v = k === a.ptTrips[p] ? a.trDep[k] : v + a.trDep[k]; tDep[k] = v; }
    }
    // profiles: cumulative arrival / departure offsets per position
    const nPos = a.prVal.length / 2;
    const pArr = this.pArr = new Int32Array(nPos), pDep = this.pDep = new Int32Array(nPos);
    const F = a.prStart.length - 1;
    this.prOff = new Uint32Array(F);
    for (let f = 0; f < F; f++) {
      const s = a.prStart[f], e = a.prStart[f + 1], o = s / 2;
      this.prOff[f] = o;
      let t = 0;
      for (let i = 0, j = s; j < e; i++, j += 2) { t += a.prVal[j]; pArr[o + i] = t; t += a.prVal[j + 1]; pDep[o + i] = t; }
    }
    // stop → patterns through it
    const cnt = new Uint32Array(N + 1);
    for (let i = 0; i < a.psStop.length; i++) cnt[a.psStop[i] + 1]++;
    for (let i = 0; i < N; i++) cnt[i + 1] += cnt[i];
    this.spPatStart = cnt.slice();
    this.spPat = new Uint32Array(a.psStop.length); this.spPos = new Uint32Array(a.psStop.length);
    const fill = cnt.slice();
    for (let p = 0; p < this.nPatterns; p++) for (let i = a.ptStops[p]; i < a.ptStops[p + 1]; i++) { const s = a.psStop[i], k = fill[s]++; this.spPat[k] = p; this.spPos[k] = i - a.ptStops[p]; }
    // footpaths in reverse (for arrive-by)
    const rc = new Uint32Array(N + 1);
    for (let i = 0; i < a.fpTo.length; i++) rc[a.fpTo[i] + 1]++;
    for (let i = 0; i < N; i++) rc[i + 1] += rc[i];
    this.rfStart = rc.slice(); this.rfFrom = new Uint32Array(a.fpTo.length); this.rfSec = new Uint16Array(a.fpTo.length);
    const rfill = rc.slice();
    for (let s = 0; s < N; s++) for (let k = a.fpStart[s]; k < a.fpStart[s + 1]; k++) { const t = a.fpTo[k], j = rfill[t]++; this.rfFrom[j] = s; this.rfSec[j] = a.fpSec[k]; }
    // a grid of ~250 m cells to find stops near a point
    this.lat = new Float64Array(N); this.lon = new Float64Array(N);
    let latSum = 0;
    for (let i = 0; i < N; i++) { this.lat[i] = a.spLat[i] / 1e6; this.lon[i] = a.spLon[i] / 1e6; latSum += this.lat[i]; }
    this.cos = Math.cos(((N ? latSum / N : 0) * Math.PI) / 180);
    this.cell = 250 / M_LAT;
    this.grid = new Map();
    for (let i = 0; i < N; i++) { const k = this.cellKey(this.lat[i], this.lon[i]); let l = this.grid.get(k); if (!l) this.grid.set(k, (l = [])); l.push(i); }
    // the window: day index 0 = meta.dayZero (the day before the first day)
    const z = meta.dayZero; this.dayZeroUtc = Date.UTC(+z.slice(0, 4), +z.slice(4, 6) - 1, +z.slice(6, 8));
    this.bitDays = meta.bitDays; this.svBytes = (meta.bitDays + 7) >> 3;
  }

  cellKey(lat, lon) { return `${Math.floor(lat / this.cell)},${Math.floor((lon * this.cos) / this.cell)}`; }

  distM(lat1, lon1, lat2, lon2) { const x = (lon2 - lon1) * M_LAT * Math.cos((((lat1 + lat2) / 2) * Math.PI) / 180), y = (lat2 - lat1) * M_LAT; return Math.hypot(x, y); }

  /** Stops within `m` metres of a point → [[stop, metres]] nearest first. */
  near(lat, lon, m) {
    const r = Math.ceil(m / 250), cy = Math.floor(lat / this.cell), cx = Math.floor((lon * this.cos) / this.cell), out = [];
    for (let dy = -r; dy <= r; dy++) for (let dx = -r; dx <= r; dx++) {
      const l = this.grid.get(`${cy + dy},${cx + dx}`);
      if (l) for (const i of l) { const d = this.distM(lat, lon, this.lat[i], this.lon[i]); if (d <= m) out.push([i, d]); }
    }
    return out.sort((x, y) => x[1] - y[1]);
  }

  /** Is the point inside this city's box (with a margin of ~2 km)? */
  covers(lat, lon) { const b = this.meta.bbox, g = 0.02; return lon >= b[0] - g && lon <= b[2] + g && lat >= b[1] - g && lat <= b[3] + g; }

  /** Does service v run on window day d? */
  runs(v, d) { return d >= 0 && d < this.bitDays && (this.a.svBits[v * this.svBytes + (d >> 3)] >> (d & 7)) & 1; }

  /** Window day index of a calendar date "YYYY-MM-DD" (or [y, m, d]); may fall outside the window. */
  dayIndex(y, m, d) { return Math.round((Date.UTC(y, m - 1, d) - this.dayZeroUtc) / 86400000); }

  stopName(s) { return this.names[this.a.stName[this.a.spStation[s]]] || ''; }
  platform(s) { return this.platforms[this.a.spPlat[s]] || ''; }
  route(r) {
    const a = this.a, c = a.rtColor[r], t = a.rtText[r];
    return { short: this.routeNames[a.rtShort[r]] || '', long: this.routeNames[a.rtLong[r]] || '', kind: KIND_NAMES[a.rtKind[r]] || 'bus', color: c === NO_COLOR ? null : `#${c.toString(16).padStart(6, '0')}`, text: t === NO_COLOR ? null : `#${t.toString(16).padStart(6, '0')}`, agency: this.meta.agencies[a.rtAgency[r]] || '' };
  }
  /** Arrival / departure of trip k at position i of its pattern (seconds after its service day's midnight). */
  arrAt(k, i) { return this.tDep[k] + this.pArr[this.prOff[this.a.trProf[k]] + i]; }
  depAt(k, i) { return this.tDep[k] + this.pDep[this.prOff[this.a.trProf[k]] + i]; }
}

// ── local time in the city's zone ─────────────────────────────────────────
const fmtCache = new Map();
function parts(ms, tz) {
  let f = fmtCache.get(tz);
  if (!f) { f = new Intl.DateTimeFormat('en-US', { timeZone: tz, hourCycle: 'h23', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit' }); fmtCache.set(tz, f); }
  const o = {};
  for (const p of f.formatToParts(new Date(ms))) o[p.type] = p.value;
  return { y: +o.year, m: +o.month, d: +o.day, s: (+o.hour % 24) * 3600 + +o.minute * 60 + +o.second };
}

/** A moment → its date and seconds after midnight on the clocks of `tz`. */
export function localOf(ms, tz) { return parts(ms, tz); }

/** A date + seconds after its midnight on the clocks of `tz` → the moment (ms). Seconds may run past 24 h. */
export function momentOf(y, m, d, secs, tz) {
  const guess = Date.UTC(y, m - 1, d) + secs * 1000;
  let ms = guess;
  for (let i = 0; i < 2; i++) { const p = parts(ms, tz); const shown = Date.UTC(p.y, p.m - 1, p.d) + p.s * 1000; ms += guess - shown; }
  return ms;
}
