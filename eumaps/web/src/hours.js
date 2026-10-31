// A small evaluator for OSM `opening_hours`. It understands the shapes that
// cover nearly every food place — weekday ranges, several time spans, spans
// past midnight, "24/7", "off", open-ended "10:00+", PH/SH — and says
// "unknown" for anything else rather than guessing. Months, week numbers and
// sunrise/sunset make the whole value unknown; a comment in quotes is ignored.

const DAYS = ['Su', 'Mo', 'Tu', 'We', 'Th', 'Fr', 'Sa'];
const DAY_RE = /^(Mo|Tu|We|Th|Fr|Sa|Su|PH|SH)/;
const MONTH_RE = /\b(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec|week|sunrise|sunset|dawn|dusk|easter)\b/i;

/**
 * Parse into rules: [{ days: Set<0-6> | null (= every day), spans: [{start, end, openEnded}], off: bool }]
 * Minutes from midnight; end may exceed 1440 for spans past midnight.
 * Returns null when the value cannot be understood.
 */
export function parseOpeningHours(value) {
  if (!value || typeof value !== 'string') return null;
  let v = value.replace(/"[^"]*"/g, '').trim();
  if (!v) return null;
  if (/^24\s*\/\s*7$/.test(v)) return [{ days: null, spans: [{ start: 0, end: 1440, openEnded: false }], off: false }];
  if (MONTH_RE.test(v)) return null;

  // Rules are separated by ';' and also by ',' when the piece so far already has its
  // times and the next piece starts with a day ("Mo-Th 08:00-01:00, Fr 08:00-03:00").
  // A comma inside a day list ("Su,PH off") must not split.
  const pieces = [];
  for (const semi of v.split(';')) {
    let buf = '';
    for (const part of semi.split(',')) {
      const p = part.trim();
      if (!p) continue;
      if (buf && DAY_RE.test(p) && /\d{1,2}:\d{2}|\boff\b|\bclosed\b/.test(buf)) { pieces.push(buf); buf = p; } else buf = buf ? buf + ',' + p : p;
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
  if (!piece) return null;
  let rest = piece;
  let days = null;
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
  // The latest rule for a day wins (OSM semantics), so walk rules in order and keep the last applicable.
  const spansFor = (d) => {
    let result = null;
    for (const r of rules) if (r.days === null || r.days.has(d)) result = r;
    return result;
  };
  const today = spansFor(day);
  const yesterday = spansFor((day + 6) % 7);
  // Still inside yesterday's span that ran past midnight?
  if (yesterday && !yesterday.off) {
    for (const s of yesterday.spans) {
      if (s.end > 1440 && mins < s.end - 1440) return { state: 'open', until: s.end - 1440, uncertain: s.openEnded };
    }
  }
  if (!today) return { state: 'unknown' };
  if (today.off) return { state: 'closed' };
  for (const s of today.spans) {
    if (mins >= s.start && mins < s.end) return { state: 'open', until: s.end, uncertain: s.openEnded };
  }
  return { state: 'closed' };
}

/** True when some day's hours run past the given HH:MM (e.g. "23:00" for late night). */
export function opensAfter(rules, hhmm) {
  if (!rules) return false;
  const [h, m] = hhmm.split(':').map(Number);
  const cutoff = h * 60 + m;
  return rules.some((r) => !r.off && r.spans.some((s) => s.end > cutoff || s.openEnded));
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
