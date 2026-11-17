// Which country and region a searched area is in — found on the device first.
//
// Three sources, in this order (OverpassClient.areaCodes in overpass.js puts them together):
//   1. a baked layer's own record of its regions (foodlayer.js regionAt): exact, country and region;
//   2. the country grid carried with the app (data/country_grid.bin, bake/bake_countries.py):
//      the country only, to about a kilometre of a border;
//   3. the place-name service, ONLY where a person has set one, left it switched on and agreed
//      to it (route.js ROUTE.services.names) — once per area, kept a year.
// With none of them the app goes on without a region; README "Where the map is" lists what
// each feature does then.
//
// codes = { country: 'DE' | null, countryName, subdivision: 'DE-SN' | null, subdivisionName,
//           subdivisions: [{ code, name, level }], source: 'baked' | 'grid' | 'service', partial? }
// `partial` = the country is known, its regions are not.

export const NO_REGION = Object.freeze({ country: null, subdivision: null, countryName: null, subdivisionName: null, subdivisions: [] });

/** Sorts the levels broadest first and names the broadest as `subdivision`. */
export function finishCodes(codes) {
  codes.subdivisions.sort((a, b) => a.level - b.level);
  if (codes.subdivisions.length) { codes.subdivision = codes.subdivisions[0].code; codes.subdivisionName = codes.subdivisions[0].name; }
  if (!codes.country && codes.subdivision) codes.country = codes.subdivision.split('-')[0];
  return codes;
}

/** A country's name in the reader's language, from the browser itself (nothing fetched); the code where it has none. */
export function countryName(code, langs = ['en']) {
  try { return new Intl.DisplayNames(langs, { type: 'region' }).of(code) || code; } catch { return code; }
}

// ── the country grid ──────────────────────────────────────────────────────
/** Reads data/country_grid.bin (its layout is described in bake/bake_countries.py). */
export class CountryGrid {
  constructor(buffer) {
    const b = new Uint8Array(buffer), v = new DataView(buffer);
    if (b.length < 14 || String.fromCharCode(b[0], b[1], b[2], b[3]) !== 'EUCG' || b[4] !== 1) throw new Error('not a country grid');
    this.bytes = b;
    this.n = b[5]; this.top = v.getInt16(6, true); this.bottom = v.getInt16(8, true); this.width = v.getUint16(10, true);
    const count = v.getUint16(12, true);
    this.codes = [null];
    for (let i = 0; i < count; i++) this.codes.push(String.fromCharCode(b[14 + 2 * i], b[15 + 2 * i]));
    const strips = (360 * this.n) / this.width;
    let at = 14 + 2 * count, data = at + 4 * strips;
    this.strips = [];
    for (let i = 0; i < strips; i++) { const len = v.getUint32(at + 4 * i, true); this.strips.push([data, data + len]); data += len; }
  }

  /** The ISO 3166-1 code of the country a point is in; null at sea, outside the grid's latitudes, or where no country is recorded. */
  at(lat, lon) {
    if (!(lat < this.top && lat >= this.bottom) || !Number.isFinite(lon)) return null;
    const row = Math.floor((this.top - lat) * this.n);
    const col = Math.floor((((lon + 180) % 360 + 360) % 360) * this.n);
    const [from, to] = this.strips[Math.floor(col / this.width)];
    const x = col % this.width, b = this.bytes;
    const varint = () => { let n = 0, shift = 0, c; do { c = b[p++]; n |= (c & 127) << shift; shift += 7; } while (c & 128); return n; };
    let p = from, at = -1, starts = [], values = [];
    while (p < to && at < row) {
      const tag = b[p++];
      if (tag === 0) at += varint();
      else if (tag === 1) {
        const k = varint(); starts = new Array(k); values = new Array(k);
        for (let i = 0, s = 0; i < k; i++) { s += varint(); starts[i] = s; values[i] = b[p++]; }
        at++;
      } else {
        for (let i = 1; i < starts.length; i++) { const byte = b[p + ((i - 1) >> 1)]; const d = (i - 1) & 1 ? byte & 15 : byte >> 4; starts[i] += d > 7 ? d - 16 : d; }
        p += starts.length >> 1; at++;
      }
    }
    if (at < row) return null;
    let i = starts.length - 1;
    while (i > 0 && starts[i] > x) i--;
    return this.codes[values[i]] || null;
  }
}

/** The grid, fetched once from the app's own files; null where it is missing or unreadable. */
export function countryGridLoader(url = './data/country_grid.bin', fetchImpl = globalThis.fetch) {
  let loading = null;
  return () => {
    if (!loading) {
      loading = Promise.resolve().then(() => fetchImpl.call(globalThis, url)).then((r) => (r.ok ? r.arrayBuffer() : null)).then((buf) => (buf ? new CountryGrid(buf) : null))
        .catch(() => { loading = null; return null; });
    }
    return loading;
  };
}

// ── the place-name service's reverse lookup ───────────────────────────────
/** How finely the point of a region lookup is rounded before it is sent: 0.01° ≈ 1 km. */
export const REGION_ROUND = 2;

/**
 * The region request for a place-name service set in Settings: the documented reverse lookup
 * beside its search (…/search → …/reverse). A point rounded to about a kilometre, a language;
 * nothing else. '' for an address that is not a …/search one (no region is asked of it).
 */
export function regionLookupUrl(searchUrl, lat, lon, lang = 'en') {
  const base = String(searchUrl || '');
  if (!/\/search$/.test(base)) return '';
  return `${base.replace(/\/search$/, '/reverse')}?format=jsonv2&zoom=10&addressdetails=1&accept-language=${encodeURIComponent(lang)}&lat=${lat.toFixed(REGION_ROUND)}&lon=${lon.toFixed(REGION_ROUND)}`;
}

// Names the service gives each administrative level, broadest first.
const LEVEL_NAMES = { 3: ['region', 'state'], 4: ['state', 'province', 'region'], 5: ['state_district', 'region', 'province'], 6: ['county', 'state_district', 'province'], 7: ['municipality', 'county'], 8: ['city', 'town', 'municipality'] };

/** Its answer → codes. The address carries "ISO3166-2-lvl4": "NG-CR" and friends for every level it knows. */
export function codesFromReverse(json) {
  const a = json?.address || {};
  const codes = { country: a.country_code ? a.country_code.toUpperCase() : null, countryName: a.country || null, subdivision: null, subdivisionName: null, subdivisions: [], source: 'service' };
  for (const [k, v] of Object.entries(a)) {
    const m = /^ISO3166-2-lvl(\d+)$/.exec(k);
    if (!m || !v) continue;
    const level = +m[1];
    const name = (LEVEL_NAMES[level] || []).map((n) => a[n]).find(Boolean) || v;
    codes.subdivisions.push({ code: v.toUpperCase(), name, level });
  }
  return finishCodes(codes);
}
