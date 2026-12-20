/* Films and series from the person's own services, on the computer (eutube/docs/films.md). The rules are those of
   android/layer/common/…/films/Films.kt, said again here because the two share no language: what changes in one changes in
   the other. The catalogue is asked with the person's own key, once for a search that has come to rest; nothing of
   YouTube or the account is sent. Nothing plays in eutube: a title opens on its service's own page. */

import { setTimeout, clearTimeout } from "resource://gre/modules/Timer.sys.mjs";
const env = k => Services.env.get(k);
const base = () => env("EUTUBE_TV_FILMS") || "https://api.movieofthenight.com/v4";       // a test's own catalogue
export const KEY_PAGE = "https://developers.movieofthenight.com/";
const P = "eutube.films.", LANGUAGES = ["en", "es", "fr", "tr"], INCLUDED = ["subscription", "free"], KEPT = 3600e3, MOST = 8 << 20;

// ── the rules: pure ──
const text = x => typeof x === "string" ? x : null;
/** Only an https address is ever opened or fetched, whatever the catalogue sends. */
const safe = a => text(a) && (a.startsWith("https://") || env("EUTUBE_TV_FILMS") && a.startsWith("http://127.0.0.1:")) && !/[\s\x00-\x1f]/.test(a) && URL.canParse(a) ? a : null;
const spoken = l => LANGUAGES.includes(l) ? l : "en";
export const cleanKey = pasted => { const k = pasted.replace(/\s/g, ""); return /^[!-~]+$/.test(k) ? k : ""; };
export const searchAddress = (title, country, language) => `${base()}/shows/search/title?title=${encodeURIComponent(title.trim())}&country=${country}&output_language=${spoken(language)}`;
export const servicesAddress = (country, language) => `${base()}/countries/${country}?output_language=${spoken(language)}`;

/** The films on a ticked service, a title that is exactly what was typed first. Null when this is no answer. */
export function read(shows, country, ticked, asked = "") {
  if (!Array.isArray(shows)) return null;
  const films = new Map();
  for (const s of shows) {
    const id = text(s?.id), title = text(s?.title)?.trim(); if (!id || !title || films.has(id)) continue;
    const places = new Map(), options = s.streamingOptions?.[country];
    for (const o of Array.isArray(options) ? options : []) {
      const on = text(o?.service?.id), link = safe(o?.link);
      if (on && link && ticked.includes(on) && INCLUDED.includes(o.type) && !places.has(on)) places.set(on, { id: on, name: text(o.service.name) ?? on, link });
    }
    if (!places.size) continue;
    const series = s.showType === "series", year = s[series ? "firstAirYear" : "releaseYear"];
    films.set(id, { id, title, series, year: Number.isInteger(year) ? year : null, picture: safe(s.imageSet?.horizontalPoster?.w480), about: text(s.overview) ?? "", places: [...places.values()] });
  }
  const exact = f => f.title.toLowerCase() === asked.trim().toLowerCase();
  return [...films.values()].sort((a, b) => exact(b) - exact(a));
}
export function readServices(answer) {
  if (!Array.isArray(answer?.services)) return null;
  return answer.services.filter(s => text(s?.id) && INCLUDED.some(t => s.streamingOptionTypes?.[t] === true)).map(s => ({ id: s.id, name: text(s.name) ?? s.id }));
}
export const line = f => [f.places.map(p => p.name).join(", "), f.series ? "Series" : "Film", f.year].filter(Boolean).join(" · ");
const trouble = status => status === 401 || status === 403 ? "The catalogue did not accept your key. Check it in the settings here."
  : status === 429 ? "This month's free searches are used up, or too many were made at once." : "The catalogue did not answer.";

// ── what the person set: in eutube's own profile on this computer ──
const get = k => Services.prefs.getStringPref(P + k, ""), put = (k, v) => { Services.prefs.setStringPref(P + k, v); kept.clear(); };
const here = () => { try { return new Intl.Locale(Services.locale.regionalPrefsLocales[0]); } catch (e) { return new Intl.Locale("en"); } };
/** The country this computer is in, by its clock's place ("Europe/Berlin" → de). Never by its language: English (United States) is
    what most computers speak, wherever they are (Jim, 2026-12-20: "never force users into the us"). "" when it can't be told: then it is asked. */
const OLD = { "Asia/Calcutta": "in", "Asia/Saigon": "vn", "Asia/Katmandu": "np", "Asia/Rangoon": "mm", "Europe/Kiev": "ua", "Atlantic/Faeroe": "fo", "America/Buenos_Aires": "ar", "America/Indianapolis": "us", "America/Louisville": "us", "America/Godthab": "gl", "Africa/Asmera": "er" };
export function countryOfZone(zone, table) {
  if (OLD[zone]) return OLD[zone];
  const row = table.split("\n").find(l => l[0] !== "#" && l.split("\t")[2] === zone);
  return row ? row.slice(0, 2).toLowerCase() : "";
}
let sensed;
function senses() {
  if (sensed !== undefined) return sensed;
  let table = ""; for (const f of ["/usr/share/zoneinfo/zone.tab", "/usr/share/lib/zoneinfo/tab/zone_sun.tab"]) try { table ||= Cu.readUTF8URI(Services.io.newURI("file://" + f)); } catch (e) { }
  return sensed = countryOfZone(new Intl.DateTimeFormat().resolvedOptions().timeZone, table);
}
export const set = {
  get key() { return get("key"); }, set key(v) { put("key", v); },
  get country() { const c = get("country") || senses(); return /^[a-z]{2}$/.test(c) ? c : ""; }, set country(v) { put("country", v); },
  get ticked() { try { const t = JSON.parse(get("services")); return Array.isArray(t) ? t : []; } catch (e) { return []; } },
  tick(service, on) { put("services", JSON.stringify([...this.ticked.filter(s => s.id !== service.id), ...(on ? [service] : [])])); },
  get ready() { return !!this.key && !!this.country && this.ticked.length > 0; },
};
export const countryName = c => new Intl.DisplayNames(undefined, { type: "region" }).of(c.toUpperCase());
/** The chosen one and this computer's own first; then the rest by name, as a list of countries is read. */
export function countries() {
  const all = new Set(), A = "ABCDEFGHIJKLMNOPQRSTUVWXYZ", names = new Intl.DisplayNames(undefined, { type: "region", fallback: "none" });
  for (const a of A) for (const b of A) if (names.of(a + b) && new Intl.Locale("und-" + a + b).region === a + b && !/^(EU|EZ|UN|XA|XB|ZZ|QO)$/.test(a + b)) all.add((a + b).toLowerCase());
  return [...new Set([set.country, senses(), ...[...all].sort((a, b) => countryName(a).localeCompare(countryName(b)))])].filter(Boolean);
}

// ── the asking ──
const kept = new Map();
async function ask(address) {
  let r; const stop = new AbortController(), late = setTimeout(() => stop.abort(), 20000);
  try {                                           // no redirect: the key goes to the catalogue and to no other address
    r = await fetch(address, { headers: { "X-API-Key": set.key, Accept: "application/json" }, redirect: "error", credentials: "omit", referrerPolicy: "no-referrer", cache: "no-store", signal: stop.signal });
  } catch (e) { clearTimeout(late); console.error("eutube: the film catalogue", e); throw new Error(trouble(0)); }
  if (r.status !== 200) { clearTimeout(late); throw new Error(trouble(r.status)); }
  try {
    const parts = []; let n = 0;
    for await (const part of r.body) { if ((n += part.length) > MOST) throw new Error("too long"); parts.push(part); }
    return JSON.parse(await new Blob(parts).text());
  } catch (e) { throw new Error(trouble(0)); } finally { clearTimeout(late); }
}
/** The films for these words; throws an Error whose message is for the person. */
export async function search(title) {
  const country = set.country, address = searchAddress(title, country, here().language), was = kept.get(address);
  if (was && Date.now() - was.at < KEPT) return was.films;
  const films = read(await ask(address), country, set.ticked.map(s => s.id), title);
  if (!films) throw new Error(trouble(0));
  kept.set(address, { at: Date.now(), films }); if (kept.size > 20) kept.delete(kept.keys().next().value);
  return films;
}
export async function services() {
  const list = readServices(await ask(servicesAddress(set.country, here().language)));
  if (!list) throw new Error(trouble(0));
  return list;
}
