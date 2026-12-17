/* THE TIDE for the family's web-drawn apps (eumaps, eumail, eubrowser's own pages, euoffice): the
 * family's grounds follow the day and the year. The same recipe as eu-look's EuTide.kt, number for
 * number (eu-look/web/test.mjs checks the two against the same figures); change both or neither.
 *
 * A style sheet writes a ground as var(--eu-d1, #14110E): the plain palette where nothing sets the
 * name, the moved one where euTideVars() is laid on the root. Only grounds move; never the accent,
 * the text, a person's colour, a picture, a document or a mail.
 */
export const EU_GROUNDS = {
  dark: ["#0D0A08", "#14110E", "#1C1815", "#211C17", "#262119", "#2E2820"],
  light: ["#FBF7F0", "#F5EFE6", "#F1EADF", "#EDE5D8", "#EBE3D5", "#E6DCCB", "#DCD0BB"],
};
/** What is read on those grounds: the text, and the quiet text. */
const TEXTS = { dark: ["#E4DACD", "#9A8878"], light: ["#1A130A", "#5E544A"] };
const MIN_CONTRAST = 4.5, STEPS = 32, SOLSTICE = 171.5 / 365;

/** How often to look again: a step is far below what an eye sees. */
export const EU_TIDE_MS = 5 * 60 * 1000;

/** Where the day and the year stand, each -1 … +1: `hour` local with fractions, `dayOfYear` from 1. */
export function euTideAt(hour, dayOfYear, daysInYear = 365) {
  const f = (dayOfYear - 1 + hour / 24) / daysInYear;
  return { day: Math.cos(2 * Math.PI * (hour - 13) / 24), season: Math.cos(2 * Math.PI * (f - SOLSTICE)) };
}

export function euTideNow(date = new Date()) {
  const y = date.getFullYear();
  const day = Math.round((Date.UTC(y, date.getMonth(), date.getDate()) - Date.UTC(y, 0, 1)) / 86400000) + 1;
  const days = (y % 4 === 0 && y % 100 !== 0) || y % 400 === 0 ? 366 : 365;
  const t = euTideAt(date.getHours() + date.getMinutes() / 60, day, days);
  return { day: Math.round(t.day * STEPS) / STEPS, season: Math.round(t.season * STEPS) / STEPS };
}

const read = hex => [1, 3, 5].map(i => parseInt(hex.slice(i, i + 2), 16) / 255);
const write = c => "#" + c.map(v => Math.round(Math.min(1, Math.max(0, v)) * 255).toString(16).padStart(2, "0")).join("").toUpperCase();

export function euTideShade(hex, t, dark, amount = 1) {
  const c = read(hex);
  const lift = ((dark ? 0.032 * (1 + t.day) / 2 : -0.055 * (1 - t.day) / 2) + 0.008 * t.season * (dark ? (1 + t.day) / 2 : 1)) * amount;
  const warmth = (0.7 * -t.day + 0.3 * t.season) * 0.024 * amount;
  const r = c[0] + lift + warmth;
  let g = c[1] + lift + warmth * 0.25, b = c[2] + lift - warmth;
  if (c[0] > c[2]) b = Math.min(b, r - (c[0] - c[2]) * 0.5);      // a warm ground stays warm
  if (c[0] > c[1]) g = Math.min(g, r - (c[0] - c[1]) * 0.5);
  return write([r, g, b]);
}

function luminance(hex) {
  const [r, g, b] = read(hex).map(v => (v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4));
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}
export function euContrast(a, b) {
  const x = luminance(a), y = luminance(b);
  return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
}

/** Moved as far as the tide asks while the family's text stays readable on it. */
export function euTideGround(hex, t, dark) {
  const texts = TEXTS[dark ? "dark" : "light"], floors = texts.map(x => Math.min(euContrast(x, hex), MIN_CONTRAST));
  for (const k of [1, 0.75, 0.5, 0.25]) {
    const g = euTideShade(hex, t, dark, k);
    if (texts.every((x, i) => euContrast(x, g) >= floors[i] - 1e-9)) return g;
  }
  return hex;
}

/** Every ground by its name in a style sheet (--eu-d0 … --eu-l6), as it stands at `date`. */
export function euTideVars(date = new Date()) {
  const t = euTideNow(date), out = {};
  for (const [kind, letter] of [["dark", "d"], ["light", "l"]]) {
    EU_GROUNDS[kind].forEach((hex, i) => { out[`--eu-${letter}${i}`] = euTideGround(hex, t, kind === "dark"); });
  }
  return out;
}

/** A page of ours follows the tide: `on()` is asked each time, and off puts the plain palette back. Returns a function that looks again at once. */
export function euTideFollow(doc, on) {
  const names = Object.keys(euTideVars());
  const lay = () => {
    const vars = on() ? euTideVars() : null;
    for (const n of names) vars ? doc.documentElement.style.setProperty(n, vars[n]) : doc.documentElement.style.removeProperty(n);
  };
  lay();
  doc.defaultView.setInterval(lay, EU_TIDE_MS);
  doc.addEventListener("visibilitychange", () => { if (!doc.hidden) lay(); });
  return lay;
}
