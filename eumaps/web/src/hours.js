// OSM `opening_hours`, read and evaluated on the device (spec: wiki.openstreetmap.org/wiki/Key:opening_hours/specification).
//
// What is understood — tests/engine.test.js "hours" pins each of them:
//   rule separators   ";" (a normal rule: replaces what earlier rules said for the days it names),
//                     "," (an additional rule: adds to them; "off" there closes only what it names),
//                     "||" (a fallback: speaks only where the rules before it said nothing);
//   "24/7"; years ("2026", "2025-2027"); months and dates ("Apr-Oct", "Dec 24", "Dec 24-26",
//   "Dec 24-Jan 06", "Dec 25,26", "easter", "easter +1 day"); ISO weeks ("week 01-26", "week 2-52/2");
//   weekdays ("Mo-Fr", "Mo,We", "Sa-Mo", "Su[1]", "Mo[-1]", "Mo[1,3]"); times ("08:00-12:00,13:00-17:00",
//   spans past midnight "18:00-02:00" and "18:00-26:00", open ends "10:00+", "22:00-02:00+"); the sun
//   ("sunrise-sunset", "(sunset-01:00)-24:00", dawn, dusk — worked out for the place's position and
//   date); modifiers open / off / closed / unknown; comments in quotes (kept, shown); a missing ";"
//   before a new weekday; "Mon", "Monday", "MO" and the like; every kind of dash.
//
// Public (PH) and school (SH) holidays cannot be known here: a rule only for them never applies, and
// "Mo-Fr,PH" reads as "Mo-Fr". A value made only of holiday rules says nothing about ordinary days.
// Anything else ("Mo-Fr 9-17 Uhr", "by appointment" without quotes) is unknown — never a guess.
//
// TIME. Hours are the place's wall clock. Callers pass "now" as a Date whose local getters read that
// clock (nowIn / nowAt below), so weekdays, spans and daylight saving are the place's. A span past
// midnight belongs to the day it starts: "Fr 18:00-02:00; Sa off" is open at Saturday 01:00 (Friday's
// night); only a Saturday rule with times of its own ("Sa 00:00-03:00 off") cuts into it.

const DAYS = ['Su', 'Mo', 'Tu', 'We', 'Th', 'Fr', 'Sa'];
const WDAY_WORDS = { su: 0, sun: 0, sunday: 0, mo: 1, mon: 1, monday: 1, tu: 2, tue: 2, tues: 2, tuesday: 2, we: 3, wed: 3, wednesday: 3, th: 4, thu: 4, thur: 4, thurs: 4, thursday: 4, fr: 5, fri: 5, friday: 5, sa: 6, sat: 6, saturday: 6 };
const MONTH_WORDS = { jan: 0, january: 0, feb: 1, february: 1, mar: 2, march: 2, apr: 3, april: 3, may: 4, jun: 5, june: 5, jul: 6, july: 6, aug: 7, august: 7, sep: 8, sept: 8, september: 8, oct: 9, october: 9, nov: 10, november: 10, dec: 11, december: 11 };
const EVENTS = { sunrise: 1, sunset: 1, dawn: 1, dusk: 1 };
// Where the sun cannot be worked out (no position): the spec's customary stand-ins.
const EVENT_DEFAULT = { dawn: 5 * 60 + 30, sunrise: 6 * 60, sunset: 18 * 60, dusk: 18 * 60 + 30 };
const HORIZON_DAYS = 8;

// ── reading the value ─────────────────────────────────────────────────────

function lex(v) {
  const out = [];
  let i = 0;
  while (i < v.length) {
    const rest = v.slice(i);
    let m;
    if ((m = rest.match(/^\s+/))) { i += m[0].length; continue; }
    if ((m = rest.match(/^"([^"]*)"/))) { out.push({ t: 'comment', v: m[1].trim() }); i += m[0].length; continue; }
    if ((m = rest.match(/^24\s*\/\s*7/))) { out.push({ t: '24/7' }); i += m[0].length; continue; }
    if ((m = rest.match(/^(\d{1,2}):(\d{2})(?!\d)/))) { out.push({ t: 'time', v: +m[1] * 60 + +m[2] }); i += m[0].length; continue; }
    if ((m = rest.match(/^\d+/))) { const n = +m[0]; out.push(m[0].length === 4 && n >= 1900 && n <= 2200 ? { t: 'year', v: n } : { t: 'num', v: n }); i += m[0].length; continue; }
    if ((m = rest.match(/^[A-Za-z]+/))) {
      const w = m[0].toLowerCase();
      if (w in WDAY_WORDS) out.push({ t: 'wday', v: WDAY_WORDS[w] });
      else if (w === 'ph' || w === 'sh') out.push({ t: 'hol', v: w });
      else if (w in MONTH_WORDS) out.push({ t: 'month', v: MONTH_WORDS[w] });
      else if (w in EVENTS) out.push({ t: 'event', v: w });
      else if (w === 'open' || w === 'closed' || w === 'off' || w === 'unknown') out.push({ t: 'mod', v: w === 'off' ? 'closed' : w });
      else if (w === 'week' || w === 'easter' || w === 'day' || w === 'days') out.push({ t: w });
      else return null; // a word the format does not have: unknown, not a guess
      i += m[0].length;
      continue;
    }
    if (rest.startsWith('||')) { out.push({ t: '||' }); i += 2; continue; }
    if ('-,;:/+[]()'.includes(rest[0])) { out.push({ t: rest[0] }); i += 1; continue; }
    return null;
  }
  return out;
}

class Parser {
  constructor(toks) { this.toks = toks; this.i = 0; }
  peek(k = 0) { return this.toks[this.i + k]; }
  is(t, k = 0) { return this.peek(k)?.t === t; }
  take(t) { if (this.is(t)) return this.toks[this.i++]; throw new Error(`expected ${t}`); }
  maybe(t) { return this.is(t) ? this.toks[this.i++] : null; }
  // A comma continues a list only when what follows can be the list's next item; otherwise it separates rules.
  list(canStart, item) {
    const out = [item()];
    while (this.is(',') && canStart(1)) { this.i++; out.push(item(out[out.length - 1])); }
    return out;
  }

  rules() {
    const rules = [];
    let sep = 'normal';
    while (this.i < this.toks.length) {
      if (this.maybe(';')) { sep = 'normal'; continue; }
      if (this.maybe('||')) { sep = 'fallback'; continue; }
      if (this.maybe(',')) { sep = 'additional'; continue; }
      const r = this.rule();
      r.sep = rules.length ? sep : 'normal';
      rules.push(r);
      sep = 'normal'; // a rule that follows with no separator ("Mo-Fr 10:00-18:00 Sa 10:00-14:00") is a normal one
    }
    return rules;
  }

  rule() {
    const r = { years: null, dates: null, weeks: null, wdays: null, nth: null, hol: false, times: null, mode: 'open', comment: null };
    const start = this.i;
    if (this.maybe('24/7')) r.times = [{ start: { min: 0 }, end: { min: 1440 }, openEnded: false }];
    else {
      if (this.is('year') && !this.is('month', 1)) r.years = this.list((k) => this.is('year', k), () => this.yearRange());
      if (this.is('month') || this.is('easter') || (this.is('year') && this.is('month', 1))) {
        r.dates = this.list((k) => this.is('month', k) || this.is('easter', k) || this.is('year', k) || this.is('num', k), (prev) => this.dateRange(prev));
      }
      if (this.is('week')) { this.i++; r.weeks = this.list((k) => this.is('num', k), () => this.weekRange()); }
      if (this.is('comment') && this.is(':', 1)) this.i++; // a comment used as a label ("Summer": …): read past it
      this.maybe(':');
      if (this.is('wday') || this.is('hol')) this.weekdays(r);
      this.maybe(':'); // "Mo-Fr: 10:00-18:00"
      if (this.is('time') || this.is('event') || this.is('(')) r.times = this.list((k) => this.is('time', k) || this.is('event', k) || this.is('(', k), () => this.timeSpan());
    }
    if (this.is('mod')) r.mode = this.take('mod').v;
    if (this.is('comment')) {
      r.comment = this.take('comment').v || null;
      // A rule that is only a comment ("by appointment") says nothing certain.
      if (this.i - 1 === start) r.mode = 'unknown';
    }
    if (this.i === start) throw new Error('nothing understood');
    return r;
  }

  yearRange() {
    const a = this.take('year').v;
    if (this.maybe('+')) return { from: a, to: Infinity, step: 1 };
    let b = a, step = 1;
    if (this.maybe('-')) { b = this.take('year').v; if (this.maybe('/')) step = this.take('num').v; }
    return { from: a, to: b, step };
  }

  // [year] month [day] [ - [year] month [day] | - day ] | easter [±n day(s)]; after a comma, a bare day reuses the month before it.
  dateRange(prev) {
    const point = () => {
      if (this.is('easter')) { this.i++; return { easter: true, off: this.dayOffset() }; }
      const y = this.is('year') ? this.take('year').v : null;
      if (this.is('num') && prev?.to?.d != null && !prev.to.easter) return { y: prev.to.y, m: prev.to.m, d: this.take('num').v };
      const m = this.take('month').v;
      const d = this.is('num') ? this.take('num').v : null;
      return { y, m, d };
    };
    const from = point();
    if (this.is('wday') || this.is('+')) throw new Error('date offsets are not understood');
    let to = from;
    if (this.is('-') && (this.is('month', 1) || this.is('year', 1) || this.is('easter', 1) || (this.is('num', 1) && from.d != null && !from.easter))) {
      this.i++;
      if (this.is('num')) to = { y: from.y, m: from.m, d: this.take('num').v };
      else { prev = null; to = point(); }
    }
    if (from.easter !== to.easter) throw new Error('easter ranges are not understood');
    return {
      from: from.easter ? from : { y: from.y, m: from.m, d: from.d ?? 1 },
      to: to.easter ? to : { y: to.y ?? (to === from ? from.y : null), m: to.m, d: to.d ?? 31 },
    };
  }

  dayOffset() {
    if (!this.is('+') && !this.is('-')) return 0;
    const sign = this.take(this.peek().t).t === '-' ? -1 : 1;
    const n = this.take('num').v;
    if (!this.maybe('day')) this.take('days');
    return sign * n;
  }

  weekRange() {
    const a = this.take('num').v;
    let b = a, step = 1;
    if (this.maybe('-')) { b = this.take('num').v; if (this.maybe('/')) step = this.take('num').v; }
    return { from: a, to: b, step };
  }

  weekdays(r) {
    const days = new Set();
    let plain = false;
    const item = () => {
      if (this.is('hol')) { this.i++; r.hol = true; if (this.is('+') || this.is('-')) this.dayOffset(); return; }
      const a = this.take('wday').v;
      plain = true;
      if (this.maybe('[')) {
        const nths = this.list((k) => this.is('num', k) || this.is('-', k), () => {
          const neg = !!this.maybe('-');
          const x = this.take('num').v;
          if (!neg && this.maybe('-')) { const y = this.take('num').v; return Array.from({ length: Math.max(0, y - x + 1) }, (_, j) => x + j); }
          return [neg ? -x : x];
        }).flat();
        this.take(']');
        if (this.is('+') || (this.is('-') && this.is('num', 1) && (this.is('day', 2) || this.is('days', 2)))) throw new Error('weekday offsets are not understood');
        r.nth = r.nth || new Map();
        r.nth.set(a, nths);
        days.add(a);
        return;
      }
      const b = this.maybe('-') ? this.take('wday').v : a;
      for (let i = a; ; i = (i + 1) % 7) { days.add(i); if (i === b) break; }
    };
    this.list((k) => this.is('wday', k) || this.is('hol', k), item);
    // "SH Sa", "PH Mo-Fr": those weekdays only within the holidays — still holidays only.
    if (!plain && this.is('wday')) { this.list((k) => this.is('wday', k), item); plain = false; }
    r.wdays = plain ? days : null;
    if (!plain) r.holOnly = true; // "PH off", "SH 10:00-12:00": never an ordinary day
  }

  timePoint() {
    if (this.is('time')) return { min: this.take('time').v };
    if (this.is('event')) return { ev: this.take('event').v, off: 0 };
    this.take('(');
    const ev = this.take('event').v;
    const sign = this.is('-') ? -1 : 1;
    if (!this.maybe('-')) this.take('+');
    const off = this.take('time').v * sign;
    this.take(')');
    return { ev, off };
  }

  timeSpan() {
    const start = this.timePoint();
    if (start.min != null && start.min >= 1440) throw new Error('a span cannot start at 24:00 or later');
    if (this.maybe('+')) return { start, end: null, openEnded: true };
    this.take('-');
    const end = this.timePoint();
    if (this.maybe('/')) { if (!this.maybe('time')) this.take('num'); } // repeating times ("every 30 min"): the span is what matters here
    return { start, end, openEnded: !!this.maybe('+') };
  }
}

/**
 * Read a value into rules (an array; null when it cannot be understood or says nothing about
 * ordinary days). `at` = { lat, lon } of the place: used for sunrise, sunset, dawn and dusk.
 */
export function parseOpeningHours(value, at = null) {
  if (!value || typeof value !== 'string') return null;
  const v = value.replace(/[‐-―−﹘﹣－]/g, '-').replace(/[  -​ 　]/g, ' ').trim();
  if (!v) return null;
  const toks = lex(v);
  if (!toks || !toks.length) return null;
  let rules;
  try {
    const p = new Parser(toks);
    rules = p.rules();
  } catch { return null; }
  if (!rules.length || rules.every((r) => r.holOnly)) return null;
  // The shape older code read: per rule its weekdays (null = any), spans and whether it is a day off.
  for (const r of rules) {
    r.days = r.wdays;
    r.off = r.mode === 'closed';
    r.spans = (r.times || []).map((t) => resolveSpan(t, null, null)).filter(Boolean);
    if (!r.times && r.mode === 'open') r.spans = [{ start: 0, end: 1440, openEnded: false }];
  }
  if (at && Number.isFinite(at.lat) && Number.isFinite(at.lon)) rules.pos = { lat: at.lat, lon: at.lon }; // not `at`: arrays already have an at()
  return rules;
}

// ── the calendar ──────────────────────────────────────────────────────────

function dayOf(y, m, d) {
  const dt = new Date(y, m, d);
  return { y: dt.getFullYear(), m: dt.getMonth(), d: dt.getDate(), w: dt.getDay(), t: Date.UTC(dt.getFullYear(), dt.getMonth(), dt.getDate()) };
}

function isoWeek(day) {
  const t = new Date(day.t);
  const wd = (t.getUTCDay() + 6) % 7; // Monday 0
  t.setUTCDate(t.getUTCDate() - wd + 3); // the Thursday of this week decides its year
  const jan4 = new Date(Date.UTC(t.getUTCFullYear(), 0, 4));
  return 1 + Math.round(((t - jan4) / 86400000 - 3 + ((jan4.getUTCDay() + 6) % 7)) / 7);
}

/** Easter Sunday (Gregorian), as [month 0-11, day]. */
export function easter(y) {
  const a = y % 19, b = Math.floor(y / 100), c = y % 100, d = Math.floor(b / 4), e = b % 4;
  const f = Math.floor((b + 8) / 25), g = Math.floor((b - f + 1) / 3), h = (19 * a + b - d - g + 15) % 30;
  const i = Math.floor(c / 4), k = c % 4, l = (32 + 2 * e + 2 * i - h - k) % 7, m = Math.floor((a + 11 * h + 22 * l) / 451);
  const month = Math.floor((h + l - 7 * m + 114) / 31) - 1, day = ((h + l - 7 * m + 114) % 31) + 1;
  return [month, day];
}

function inRange(x, r) { return x >= r.from && x <= r.to && (x - r.from) % (r.step || 1) === 0; }

function dateMatches(range, day) {
  const ord = (p, y) => (p.easter ? (() => { const [em, ed] = easter(y); const t = new Date(Date.UTC(y, em, ed + p.off)); return t.getUTCMonth() * 100 + t.getUTCDate(); })() : p.m * 100 + p.d);
  const x = day.m * 100 + day.d;
  const { from, to } = range;
  if (from.y != null || to.y != null) {
    const fy = from.y ?? day.y, ty = to.y ?? fy;
    const a = fy * 10000 + ord(from, fy), b = (ty < fy || (ty === fy && ord(to, ty) < ord(from, fy)) ? ty + 1 : ty) * 10000 + ord(to, ty);
    const v = day.y * 10000 + x;
    return v >= a && v <= b;
  }
  const a = ord(from, day.y), b = ord(to, day.y);
  return a <= b ? x >= a && x <= b : x >= a || x <= b; // "Nov-Feb" wraps the year end
}

function nthMatches(nths, day) {
  const dim = new Date(day.y, day.m + 1, 0).getDate();
  const fromStart = Math.ceil(day.d / 7), fromEnd = -Math.ceil((dim - day.d + 1) / 7);
  return nths.includes(fromStart) || nths.includes(fromEnd);
}

function wideMatches(r, day) {
  if (r.years && !r.years.some((y) => inRange(day.y, y))) return false;
  if (r.dates && !r.dates.some((d) => dateMatches(d, day))) return false;
  if (r.weeks) { const w = isoWeek(day); if (!r.weeks.some((x) => inRange(w, x))) return false; }
  return true;
}

function matches(r, day) {
  if (r.holOnly) return false;
  if (!wideMatches(r, day)) return false;
  if (r.wdays && !r.wdays.has(day.w)) return false;
  if (r.nth?.has(day.w) && !nthMatches(r.nth.get(day.w), day)) return false;
  return true;
}

/** Some rule speaks for this date's season (months and dates; or for every season): a day no rule names is then closed, not unknown. Weeks and years are not seasons. */
function seasonKnown(rules, day) {
  return rules.some((r) => !r.holOnly && (!r.dates || wideMatches(r, day)));
}

// ── the sun ───────────────────────────────────────────────────────────────

/**
 * Dawn (civil), sunrise, sunset and dusk for a date at a position, in minutes after local midnight
 * for a clock `offsetMin` minutes ahead of UTC. The usual low-precision formulas (a minute or two).
 * Where the sun does not rise or set that day: up all day → 0 and 1440; down all day → 720 for all.
 */
export function sunTimes(lat, lon, y, m, d, offsetMin) {
  const rad = Math.PI / 180, J1970 = 2440588, J2000 = 2451545, J0 = 0.0009, e = rad * 23.4397;
  const noonUtc = Date.UTC(y, m, d, 12) - (lon / 15) * 3600000;
  const days = noonUtc / 86400000 - 0.5 + J1970 - J2000;
  const lw = -lon * rad, phi = lat * rad;
  const n = Math.round(days - J0 - lw / (2 * Math.PI));
  const ds = J0 + lw / (2 * Math.PI) + n;
  const M = rad * (357.5291 + 0.98560028 * ds);
  const C = rad * (1.9148 * Math.sin(M) + 0.02 * Math.sin(2 * M) + 0.0003 * Math.sin(3 * M));
  const L = M + C + rad * 102.9372 + Math.PI;
  const dec = Math.asin(Math.sin(e) * Math.sin(L));
  const Jnoon = J2000 + ds + 0.0053 * Math.sin(M) - 0.0069 * Math.sin(2 * L);
  const midnight = Date.UTC(y, m, d) - offsetMin * 60000;
  const toMin = (j) => ((j + 0.5 - J1970) * 86400000 - midnight) / 60000;
  const at = (h) => {
    const c = (Math.sin(h * rad) - Math.sin(phi) * Math.sin(dec)) / (Math.cos(phi) * Math.cos(dec));
    if (c <= -1) return [0, 1440];
    if (c >= 1) return [720, 720];
    const w = Math.acos(c);
    const Jset = J2000 + (J0 + (w + lw) / (2 * Math.PI) + n) + 0.0053 * Math.sin(M) - 0.0069 * Math.sin(2 * L);
    return [Math.round(toMin(Jnoon - (Jset - Jnoon))), Math.round(toMin(Jset))];
  };
  const [sunrise, sunset] = at(-0.833), [dawn, dusk] = at(-6);
  return { dawn, sunrise, sunset, dusk };
}

function eventMinutes(ev, ctx, day) {
  if (!ctx?.at || !day) return { min: EVENT_DEFAULT[ev], approx: true };
  const key = `${day.y}-${day.m}-${day.d}`;
  ctx.sun = ctx.sun || new Map();
  let s = ctx.sun.get(key);
  if (!s) { s = sunTimes(ctx.at.lat, ctx.at.lon, day.y, day.m, day.d, ctx.offset); ctx.sun.set(key, s); }
  return { min: s[ev], approx: false };
}

function pointMinutes(p, ctx, day) {
  if (p.min != null) return { min: p.min, approx: false };
  const e = eventMinutes(p.ev, ctx, day);
  return { min: e.min + p.off, approx: e.approx };
}

/** One time span on one day: { start, end (may pass 1440), openEnded, approx }. */
function resolveSpan(t, ctx, day) {
  const s = pointMinutes(t.start, ctx, day);
  let end, approx = s.approx;
  if (!t.end) end = Math.max(s.min + 60, 26 * 60); // "10:00+": open-ended, assumed into the small hours
  else {
    const e = pointMinutes(t.end, ctx, day);
    approx = approx || e.approx;
    end = e.min;
    if (end <= s.min) end += 1440; // past midnight
  }
  return { start: s.min, end, openEnded: t.openEnded, approx };
}

// ── evaluating ────────────────────────────────────────────────────────────

// Day-local segment lists: sorted, non-overlapping { start, end, state, openEnded, approx, comment, whole }.
function paint(list, seg) {
  const out = [];
  for (const s of list) {
    if (s.end <= seg.start || s.start >= seg.end) { out.push(s); continue; }
    if (s.start < seg.start) out.push({ ...s, end: seg.start });
    if (s.end > seg.end) out.push({ ...s, start: seg.end });
  }
  out.push(seg);
  return out.sort((a, b) => a.start - b.start);
}

function fill(list, seg) {
  let pieces = [seg];
  for (const s of list) pieces = pieces.flatMap((p) => (s.end <= p.start || s.start >= p.end ? [p] : [p.start < s.start ? { ...p, end: s.start } : null, p.end > s.end ? { ...p, start: s.end } : null].filter(Boolean)));
  return [...list, ...pieces].sort((a, b) => a.start - b.start);
}

/** What the rules say about one date by themselves (spans past midnight included, as the date's own): a segment list, or null when no rule names the date. */
function ownDay(rules, day, ctx) {
  let list = null;
  for (const r of rules) {
    if (!matches(r, day)) continue;
    const segs = r.times
      ? r.times.map((t) => ({ ...resolveSpan(t, ctx, day), state: r.mode, comment: r.comment, whole: false }))
      : [{ start: 0, end: 1440, openEnded: false, approx: false, state: r.mode, comment: r.comment, whole: true }];
    if (r.sep === 'fallback' && list) { for (const s of segs) list = fill(list, s); continue; }
    if (r.sep === 'additional' && list) { for (const s of segs) list = paint(list, s); continue; }
    list = [];
    for (const s of segs) list = paint(list, s);
  }
  return list;
}

const timelines = new WeakMap(); // rules → { key, segs }

/**
 * Absolute segments from the start of `day0` (minute 0 = its midnight), covering the day before it
 * to HORIZON_DAYS after. What is not covered is closed. Own times of a day beat the night before
 * spilling into it; the night before beats a whole-day rule of the day ("Sa off").
 */
function timeline(rules, day0, ctx) {
  const key = `${day0.y}-${day0.m}-${day0.d}|${ctx.offset}`;
  const was = timelines.get(rules);
  if (was && was.key === key) return was.segs;
  const layers = [[], [], []];
  for (let k = -1; k <= HORIZON_DAYS; k++) {
    const day = dayOf(day0.y, day0.m, day0.d + k);
    const base = k * 1440;
    const own = ownDay(rules, day, ctx);
    if (!own) { if (!seasonKnown(rules, day)) layers[0].push({ start: base, end: base + 1440, state: 'unknown', whole: true }); continue; }
    for (const s of own) {
      const a = Math.min(s.end, 1440);
      if (s.start < a) layers[s.whole ? 0 : 2].push({ ...s, start: base + s.start, end: base + a });
      if (s.end > 1440) layers[1].push({ ...s, start: base + Math.max(s.start, 1440), end: base + s.end });
    }
  }
  let segs = [];
  for (const layer of layers) for (const s of layer) segs = paint(segs, s);
  timelines.set(rules, { key, segs });
  return segs;
}

/** How far ahead of UTC the place's clock runs: told by nowIn, else the same guess nowAt makes. */
function offsetFor(now, rules) {
  if (Number.isFinite(now.utcOffsetMin)) return now.utcOffsetMin;
  const device = -now.getTimezoneOffset();
  const lon = rules?.pos?.lon;
  if (lon == null) return device;
  const solar = Math.round(lon / 15) * 60;
  return Math.abs(solar - device) <= 150 ? device : solar;
}

function ctxFor(rules, now) { return { at: rules.pos || null, offset: offsetFor(now, rules) }; }

/**
 * Evaluate at `now` (a Date reading the place's clock). Returns
 *   { state: 'open', until?, untilDay?, uncertain }   until = minutes from today's midnight (may pass 1440);
 *                                                    no `until` when it stays open all week; untilDay when the closing is a day or more away
 *   { state: 'closed', opens?, opensDay? }           opensDay only when the opening is not today
 *   { state: 'unknown', comment? }
 */
export function evaluate(rules, now = new Date()) {
  if (!rules) return { state: 'unknown' };
  const day0 = dayOf(now.getFullYear(), now.getMonth(), now.getDate());
  const t = now.getHours() * 60 + now.getMinutes();
  const segs = timeline(rules, day0, ctxFor(rules, now));
  const i = segs.findIndex((s) => s.start <= t && t < s.end);
  const seg = i >= 0 ? segs[i] : null;
  if (seg?.state === 'unknown') return seg.comment ? { state: 'unknown', comment: seg.comment } : { state: 'unknown' };
  if (seg?.state === 'open') {
    let j = i;
    while (j + 1 < segs.length && segs[j + 1].state === 'open' && segs[j + 1].start === segs[j].end) j++;
    const last = segs[j];
    const uncertain = segs.slice(i, j + 1).some((s) => s.openEnded || s.approx) || false;
    if (last.end >= HORIZON_DAYS * 1440) return { state: 'open', uncertain };
    const out = { state: 'open', until: last.end };
    if (last.end - t >= 1440) out.untilDay = dayOf(day0.y, day0.m, day0.d + Math.floor(last.end / 1440)).w;
    out.uncertain = uncertain;
    return out;
  }
  const next = segs.find((s) => s.start > t && s.state === 'open');
  if (!next) return { state: 'closed' };
  const k = Math.floor(next.start / 1440);
  const out = { state: 'closed', opens: next.start - k * 1440 };
  if (k > 0) out.opensDay = dayOf(day0.y, day0.m, day0.d + k).w;
  return out;
}

/**
 * The week from `now`'s day, as the place card shows it: [{ day: 0-6, text }] — "10:00–22:00, …",
 * "closed", "?" (the hours say they do not know), "—" (outside every season the hours name).
 */
export function weekHours(rules, now = new Date()) {
  if (!rules) return [];
  const ctx = ctxFor(rules, now);
  const out = [];
  for (let i = 0; i < 7; i++) {
    const day = dayOf(now.getFullYear(), now.getMonth(), now.getDate() + i);
    const own = ownDay(rules, day, ctx);
    let text;
    if (!own) text = seasonKnown(rules, day) ? 'closed' : '—';
    else {
      const open = own.filter((s) => s.state === 'open');
      const unknown = own.some((s) => s.state === 'unknown');
      const notes = [...new Set(own.filter((s) => s.state !== 'closed' && s.comment).map((s) => s.comment))];
      text = open.length ? open.map(spanText).join(', ') : unknown ? '?' : 'closed';
      if (notes.length) text += ` (${notes.join('; ')})`;
    }
    out.push({ day: day.w, text });
  }
  return out;
}

function spanText(s) {
  if (s.start === 0 && s.end === 1440) return '00:00–24:00';
  const end = s.openEnded && s.end >= 26 * 60 ? '…' : s.end === 1440 ? '24:00' : fmtMinutes(s.end);
  return `${s.approx ? '~' : ''}${fmtMinutes(s.start)}–${end}${s.openEnded && end !== '…' ? '+' : ''}`;
}

/**
 * Open the whole time from `start` for `minutes` ("open another hour")? The hours are read every
 * quarter of an hour across the stretch and at its last minute, so a break in the middle (lunch
 * closing) counts as shut. minutes = 0 is simply "open at start". Unknown hours are never vouched for.
 */
export function openThrough(rules, start, minutes = 0) {
  if (!rules) return false;
  const t0 = start.getTime();
  const last = Math.max(0, minutes - 1);
  for (let m = 0; ; m = Math.min(last, m + 15)) {
    const at = new Date(t0 + m * 60000);
    if (Number.isFinite(start.utcOffsetMin)) at.utcOffsetMin = start.utcOffsetMin;
    if (evaluate(rules, at).state !== 'open') return false;
    if (m >= last) return true;
  }
}

/**
 * "Now" in a named timezone (IANA, e.g. "America/Toronto"): a Date whose local getters read
 * as that zone's clock — weekday, hour, minute, month — daylight saving included. The
 * browser carries the whole timezone database; only the zone's name has to be known.
 * It also carries `utcOffsetMin` (the zone's offset at that moment), which sunrise and sunset need.
 * Returns null when the zone is not one the browser knows.
 */
export function nowIn(tz, now = new Date()) {
  if (!tz) return null;
  try {
    const parts = {};
    for (const p of new Intl.DateTimeFormat('en-US', { timeZone: tz, hourCycle: 'h23', year: 'numeric', month: 'numeric', day: 'numeric', hour: 'numeric', minute: 'numeric', second: 'numeric' }).formatToParts(now)) parts[p.type] = +p.value;
    const out = new Date(parts.year, parts.month - 1, parts.day, parts.hour, parts.minute, parts.second);
    out.utcOffsetMin = Math.round((Date.UTC(parts.year, parts.month - 1, parts.day, parts.hour, parts.minute, parts.second) - Math.floor(now.getTime() / 1000) * 1000) / 60000);
    return out;
  } catch { return null; }
}

/**
 * The fallback where no zone is known (see nowIn): the phone's own clock, unless the longitude's
 * sun hour is clearly elsewhere (more than 2.5 h away) — then that hour.
 */
export function nowAt(lon, now = new Date()) {
  if (lon == null || !isFinite(lon)) return now;
  const deviceH = -now.getTimezoneOffset() / 60;
  const solarH = Math.round(lon / 15);
  // Zones are drawn generously around the sun's hour (Spain, western China): within
  // 2.5 h the phone's own clock is the better guess.
  if (Math.abs(solarH - deviceH) <= 2.5) return now;
  const out = new Date(now.getTime() + (solarH - deviceH) * 3600000);
  out.utcOffsetMin = solarH * 60;
  return out;
}

/** Every open span the rules name, with the sun at its customary hours (for "open past", "opens before"). */
function openSpans(rules) {
  return rules.filter((r) => r.mode === 'open' && !r.holOnly).flatMap((r) => (r.times ? r.times.map((t) => resolveSpan(t, null, null)) : [{ start: 0, end: 1440, openEnded: false }]));
}

/** True when some day's hours run past the given HH:MM (e.g. "23:00" for late night). */
export function opensAfter(rules, hhmm) {
  if (!rules) return false;
  const [h, m] = hhmm.split(':').map(Number);
  // "Past 01:00" means one in the morning AFTER the evening: hours before 06:00 belong to the
  // night that began the day before (as plain minutes, every place that opens at all is "open past 01:00").
  const cutoff = h * 60 + m + (h < 6 ? 1440 : 0);
  return openSpans(rules).some((s) => s.end > cutoff || (s.start === 0 && s.end >= 1440) || (s.openEnded && s.end >= 22 * 60));
}

/** True when some day's hours start before the given HH:MM (e.g. "08:30" for breakfast). */
export function opensBefore(rules, hhmm) {
  if (!rules) return false;
  const [h, m] = hhmm.split(':').map(Number);
  const cutoff = h * 60 + m;
  return openSpans(rules).some((s) => s.start < cutoff && s.end > s.start);
}

/** "22:00" style label for minutes-from-midnight (wraps past 24:00). */
export function fmtMinutes(mins) {
  const m = ((mins % 1440) + 1440) % 1440;
  return `${String(Math.floor(m / 60)).padStart(2, '0')}:${String(m % 60).padStart(2, '0')}`;
}

/**
 * How stale the hours information might be, from OSM check dates and the element timestamp.
 * Returns { checked: Date | null, stale: boolean, ageMonths: number | null }.
 */
export function hoursStaleness(tags, osmTimestamp, now = new Date()) {
  const candidates = [tags?.['check_date:opening_hours'], tags?.['opening_hours:check_date'], tags?.check_date, tags?.survey_date, osmTimestamp]
    .filter(Boolean)
    .map((s) => new Date(s))
    .filter((d) => !isNaN(d));
  if (!candidates.length) return { checked: null, stale: true, ageMonths: null };
  const newest = new Date(Math.max(...candidates.map((d) => d.getTime())));
  const ageMonths = (now - newest) / (1000 * 60 * 60 * 24 * 30.44);
  return { checked: newest, stale: ageMonths > 18, ageMonths };
}

export { DAYS };
