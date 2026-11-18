// A small evaluator for OSM `opening_hours`. It understands the shapes that
// cover nearly every food place — weekday ranges, several time spans, spans
// past midnight, "24/7", "off", open-ended "10:00+", PH/SH — and says
// "unknown" for anything else rather than guessing. Whole-month seasons
// ("Apr-Oct: Mo-Su 10:00-18:00") are understood; dates inside a month, week
// numbers and sunrise/sunset make the whole value unknown; a comment in quotes
// is ignored.

const DAYS = ['Su', 'Mo', 'Tu', 'We', 'Th', 'Fr', 'Sa'];
const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
const MON = '(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)';
const DAY_RE = /^(Mo|Tu|We|Th|Fr|Sa|Su|PH|SH)/;
const RULE_START_RE = new RegExp(`^(Mo|Tu|We|Th|Fr|Sa|Su|PH|SH|${MON}\\b)`);
// Things we cannot evaluate: week numbers, the sun, Easter, a date inside a month ("Apr 30"), nth weekdays ("Su[2]").
const UNKNOWN_RE = new RegExp(`\\b(week|sunrise|sunset|dawn|dusk|easter)\\b|\\b${MON}\\s+\\d|\\[`, 'i');
const MONTH_PREFIX_RE = new RegExp(`^((?:${MON}(?:-${MON})?,?\\s*)+):?\\s*`);

/**
 * Parse into rules: [{ days: Set<0-6> | null (= every day), spans: [{start, end, openEnded}], off: bool }]
 * Minutes from midnight; end may exceed 1440 for spans past midnight.
 * Returns null when the value cannot be understood.
 */
export function parseOpeningHours(value) {
  if (!value || typeof value !== 'string') return null;
  // Comments go; dashes of every kind and the spaces around them become one plain hyphen
  // ("Mo – Fr 10:00 - 22:00"); a colon after the days ("Mo-Fr: 10:00-22:00") goes too.
  let v = value.replace(/"[^"]*"/g, '').replace(/[\u2012-\u2015]/g, '-').replace(/\s*-\s*/g, '-').replace(/\b(Mo|Tu|We|Th|Fr|Sa|Su|PH|SH):(?=\s)/g, '$1').trim();
  if (!v) return null;
  if (/^24\s*\/\s*7$/.test(v)) return [{ days: null, months: null, spans: [{ start: 0, end: 1440, openEnded: false }], off: false }];
  if (UNKNOWN_RE.test(v)) return null;

  // Rules are separated by ';' and also by ',' when the piece so far already has its
  // times and the next piece starts with a day ("Mo-Th 08:00-01:00, Fr 08:00-03:00").
  // A comma inside a day list ("Su,PH off") must not split.
  const pieces = [];
  for (const semi of v.split(';')) {
    let buf = '';
    for (const part of semi.split(',')) {
      const p = part.trim();
      if (!p) continue;
      if (buf && RULE_START_RE.test(p) && /\d{1,2}:\d{2}|\boff\b|\bclosed\b/.test(buf)) { pieces.push(buf); buf = p; } else buf = buf ? buf + ',' + p : p;
    }
    if (buf) pieces.push(buf);
  }

  const rules = [];
  for (const piece of pieces) {
    const rule = parseRule(piece.trim());
    if (rule === undefined) return null;
    if (rule) rules.push(rule);
  }
  return rules.length ? rules : null;
}

function parseRule(piece) {
  const mo = piece.match(MONTH_PREFIX_RE);
  if (!mo) { const r = parseDayRule(piece); return r ? { ...r, months: null } : r; }
  const months = new Set();
  for (const part of mo[1].replace(/\s+/g, '').split(',').filter(Boolean)) {
    const [a, b] = part.split('-');
    const ia = MONTHS.indexOf(a), ib = b ? MONTHS.indexOf(b) : ia;
    if (ia < 0 || ib < 0) return undefined;
    for (let i = ia; ; i = (i + 1) % 12) { months.add(i); if (i === ib) break; }
  }
  const rest = piece.slice(mo[0].length).trim();
  // "Jun-Sep" alone, or "24/7" after a season: open throughout it.
  const r = !rest || /^24\s*\/\s*7$/.test(rest) ? { days: null, spans: [{ start: 0, end: 1440, openEnded: false }], off: false } : parseDayRule(rest);
  return r ? { ...r, months } : r;
}

function parseDayRule(piece) {
  if (!piece) return null;
  let rest = piece;
  let days = null;
  // "24/7 off" / "24/7 closed": shut, whatever the day.
  if (/^24\s*\/\s*7\s+(off|closed)$/i.test(rest)) return { days: null, spans: [], off: true };
  const m = rest.match(/^((?:(?:Mo|Tu|We|Th|Fr|Sa|Su|PH|SH)(?:-(?:Mo|Tu|We|Th|Fr|Sa|Su))?,?\s*)+)/);
  if (m) {
    const spec = m[1].replace(/\s+/g, '');
    rest = rest.slice(m[0].length).trim();
    days = new Set();
    let onlyHolidays = true;
    for (const part of spec.split(',').filter(Boolean)) {
      if (part === 'PH' || part === 'SH') continue; // holidays: we cannot know them; ignore
      onlyHolidays = false;
      const [a, b] = part.split('-');
      const ia = DAYS.indexOf(a), ib = b ? DAYS.indexOf(b) : ia;
      if (ia < 0 || ib < 0) return undefined;
      for (let i = ia; ; i = (i + 1) % 7) { days.add(i); if (i === ib) break; }
    }
    if (onlyHolidays) return null; // a PH-only rule tells us nothing about ordinary days
  }
  if (/^(off|closed)$/i.test(rest)) return { days, spans: [], off: true };
  if (/^open$/i.test(rest)) return { days, spans: [{ start: 0, end: 1440, openEnded: false }], off: false };
  if (!rest) return days ? { days, spans: [{ start: 0, end: 1440, openEnded: false }], off: false } : null;
  const spans = [];
  for (const s of rest.split(',')) {
    const t = s.trim();
    const mm = t.match(/^(\d{1,2}):(\d{2})\s*(?:-\s*(\d{1,2}):(\d{2}))?(\+)?$/);
    if (!mm) return undefined;
    const start = +mm[1] * 60 + +mm[2];
    let end;
    let openEnded = false;
    if (mm[3] !== undefined) {
      end = +mm[3] * 60 + +mm[4];
      if (end <= start) end += 1440; // past midnight
      if (mm[5]) openEnded = true;
    } else if (mm[5]) {
      end = Math.max(start + 60, 26 * 60); // "10:00+" — open-ended; assume into the small hours
      openEnded = true;
    } else return undefined;
    spans.push({ start, end, openEnded });
  }
  return { days, spans, off: false };
}

/** Minutes since local midnight for a Date. */
function minutesOf(d) { return d.getHours() * 60 + d.getMinutes(); }

/**
 * Evaluate at `now`. Returns { state: 'open' | 'closed' | 'unknown', until?: minutes, uncertain?: bool }.
 * `until` is minutes from the start of today's local day (may exceed 1440).
 */
export function evaluate(rules, now = new Date()) {
  if (!rules) return { state: 'unknown' };
  const day = now.getDay();
  const mins = minutesOf(now);
  const today = ruleFor(rules, day, now.getMonth());
  const yDate = new Date(now.getTime() - 86400000);
  const yesterday = ruleFor(rules, (day + 6) % 7, yDate.getMonth());
  // Still inside yesterday's span that ran past midnight?
  if (yesterday && !yesterday.off) {
    for (const s of yesterday.spans) {
      if (s.end > 1440 && mins < s.end - 1440) return { state: 'open', until: s.end - 1440, uncertain: s.openEnded };
    }
  }
  // No rule for today and none for any day this month: outside every season we know of.
  if (!today && !inSeason(rules, now.getMonth())) return { state: 'unknown' };
  if (today && !today.off) {
    for (const s of today.spans) {
      if (mins >= s.start && mins < s.end) return { state: 'open', until: s.end, uncertain: s.openEnded };
    }
    // Shut for now, with another span still to come today: say when.
    const next = today.spans.filter((s) => s.start > mins).sort((x, y) => x.start - y.start)[0];
    if (next) return { state: 'closed', opens: next.start };
  }
  // Shut for the rest of today — a day off, a weekday the hours leave out ("Tu-Su 17:30-22:30"
  // on a Monday: known hours, closed today), or after the last span. Say which day it opens next.
  for (let i = 1; i <= 7; i++) {
    const d = new Date(now.getFullYear(), now.getMonth(), now.getDate() + i);
    const r = ruleFor(rules, d.getDay(), d.getMonth());
    if (!r || r.off || !r.spans.length) continue;
    return { state: 'closed', opens: Math.min(...r.spans.map((s) => s.start)), opensDay: d.getDay() };
  }
  return { state: 'closed' };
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
    if (evaluate(rules, new Date(t0 + m * 60000)).state !== 'open') return false;
    if (m >= last) return true;
  }
}

/** True when some rule speaks in this month: a weekday it leaves out is then a closed day, not an unknown one. */
export function inSeason(rules, month) {
  return !!rules && rules.some((r) => !r.months || r.months.has(month));
}

/**
 * The rule that speaks for a weekday in a month: the last one that applies (OSM semantics).
 * Seasons: a rule with months applies only in them.
 */
export function ruleFor(rules, day, month) {
  let result = null;
  for (const r of rules) if ((r.days === null || r.days.has(day)) && (!r.months || r.months.has(month))) result = r;
  return result;
}

/**
 * "Now" where the places are. Opening hours are local to the place; the phone's clock is
 * local to the phone. Looking at Bangkok from Leipzig, the phone's noon is Bangkok's
 * evening. No timezone data travels with the app, so far-away maps use the sun: the
 * longitude's hour offset, when it is clearly not the phone's own zone.
 * Returns a Date whose local getters (getDay, getHours…) read as the place's clock.
 */
/**
 * "Now" in a named timezone (IANA, e.g. "America/Toronto"): a Date whose local getters read
 * as that zone's clock — weekday, hour, minute, month — daylight saving included. The
 * browser carries the whole timezone database; only the zone's name has to be known.
 * Returns null when the zone is not one the browser knows.
 */
export function nowIn(tz, now = new Date()) {
  if (!tz) return null;
  try {
    const parts = {};
    for (const p of new Intl.DateTimeFormat('en-US', { timeZone: tz, hourCycle: 'h23', year: 'numeric', month: 'numeric', day: 'numeric', hour: 'numeric', minute: 'numeric', second: 'numeric' }).formatToParts(now)) parts[p.type] = +p.value;
    return new Date(parts.year, parts.month - 1, parts.day, parts.hour, parts.minute, parts.second);
  } catch { return null; }
}

/** The fallback where no zone is known (see nowIn). */
export function nowAt(lon, now = new Date()) {
  if (lon == null || !isFinite(lon)) return now;
  const deviceH = -now.getTimezoneOffset() / 60;
  const solarH = Math.round(lon / 15);
  // Zones are drawn generously around the sun's hour (Spain, western China): within
  // 2.5 h the phone's own clock is the better guess.
  if (Math.abs(solarH - deviceH) <= 2.5) return now;
  return new Date(now.getTime() + (solarH - deviceH) * 3600000);
}

/** True when some day's hours run past the given HH:MM (e.g. "23:00" for late night). */
export function opensAfter(rules, hhmm) {
  if (!rules) return false;
  const [h, m] = hhmm.split(':').map(Number);
  // "Past 01:00" means one in the morning AFTER the evening: hours before 06:00 belong to the
  // night that began the day before (as plain minutes, every place that opens at all is "open past 01:00").
  const cutoff = h * 60 + m + (h < 6 ? 1440 : 0);
  return rules.some((r) => !r.off && r.spans.some((s) => s.end > cutoff || (s.openEnded && s.end >= 22 * 60)));
}

/** True when some day's hours start before the given HH:MM (e.g. "08:30" for breakfast). */
export function opensBefore(rules, hhmm) {
  if (!rules) return false;
  const [h, m] = hhmm.split(':').map(Number);
  const cutoff = h * 60 + m;
  return rules.some((r) => !r.off && r.spans.some((s) => s.start < cutoff && s.end > s.start));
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
