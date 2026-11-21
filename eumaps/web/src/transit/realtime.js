// A city's own live feeds (GTFS-Realtime: trip updates, service alerts), fetched ON THE PHONE from
// the addresses its timetable came with (the catalogue's `realtime`: one address or a list per kind, a
// combined feed listed under both; bake_transit.py --rt-*), and handed to the transit engine, which
// lays them over the timetable (rtlive.js).
//
// When: only while something that shows them is open — a journey in the card, a stop's board, a
// route being followed — at most once a minute per feed, one request at a time per feed, never in
// the background, never on a timer of its own. What is sent: nothing about the person or the journey
// — the whole feed is downloaded, as any visitor of the operator's address would. A feed that fails
// is left alone for 2 → 30 min; offline, nothing is tried. Every failure leaves the timetable's
// scheduled times, said as such. Settings › Transit › "Live times from a city's own feed" (on by
// default: Jim chooses which cities carry feeds when he bakes them) switches all of it off.
// No DOM in here.

export const REALTIME = {
  /** A feed is fetched again only when the copy here is older than this (ms). */
  freshMs: 60000,
  timeoutMs: 15000,
  /** A feed that fails is left alone for [first, longest] seconds, doubling in between. */
  backoffS: [120, 1800],
  /** Bigger than this is not read (a misconfigured address). */
  maxBytes: 30e6,
  /** Live data older than this (by the feed's own clock) is said to be old (ms). */
  staleMs: 5 * 60000,
};

/**
 * Request headers a city's catalogue entry may ask to be sent with its feeds (`realtime.headers`), because
 * the operator asks clients to identify themselves that way — a CLOSED list: anything else is dropped,
 * and a key never goes in a catalogue anyone can read. Values: printable ASCII, ≤ 200 characters.
 * The same list is in bake_transit.py (RT_HEADERS) and the Android app (MainActivity.FEED_HEADERS).
 */
export const FEED_HEADERS = ['ET-Client-Name'];

/**
 * The identification the operators ask for (OVapi, ZDiTM: a User-Agent that says who is asking): the app
 * and where to read about it — never anything about the person. A web page cannot set its User-Agent, so
 * only the Android app sends this line (MainActivity, its own version in place of <version>); the web build
 * is identified by its page (Origin / Referer).
 */
export const FEED_USER_AGENT = 'eumaps/<version> (+https://jimbonesgit.github.io/eumaps-layer/)';

/** At most this many feeds of one kind per city (New York's subway has eight). */
const MAX_PER_KIND = 16;

/** A catalogue `headers` map → only the allowed names with clean values (canonical spelling). */
export function feedHeaders(h) {
  const out = {};
  if (!h || typeof h !== 'object' || Array.isArray(h)) return out;
  for (const [k, v] of Object.entries(h)) {
    const name = FEED_HEADERS.find((x) => x.toLowerCase() === String(k).toLowerCase());
    if (name && typeof v === 'string' && v.length >= 1 && v.length <= 200 && /^[\x20-\x7e]+$/.test(v)) out[name] = v;
  }
  return out;
}

/** A catalogue address field: one address (the first form) or a list of them. */
export function urlList(v) { return (Array.isArray(v) ? v : v ? [v] : []).filter((u) => typeof u === 'string' && u).slice(0, MAX_PER_KIND); }

/**
 * The live feed addresses of a city record, resolved; only https (or the page's own origin, for tests).
 * → [{ kind: 'trips' | 'alerts' | 'both', url, headers }], each address once: one listed as both trip updates
 * and alerts (a combined feed: gtfs.de, Tisséo) is fetched once and read for both.
 */
export function feedsOf(city, base = globalThis.location?.href) {
  const rt = city?.realtime;
  if (!rt) return [];
  const headers = feedHeaders(rt.headers);
  const byUrl = new Map();
  for (const [field, kind] of [['tripUpdates', 'trips'], ['alerts', 'alerts']]) {
    for (const u of urlList(rt[field])) {
      let url;
      try { url = new URL(u, base).href; } catch { continue; }
      const own = globalThis.location && new URL(url).origin === globalThis.location.origin;
      if (!url.startsWith('https://') && !own) continue;
      const was = byUrl.get(url);
      byUrl.set(url, was && was !== kind ? 'both' : kind);
    }
  }
  return [...byUrl].map(([url, kind]) => ({ kind, url, headers }));
}

export class RealtimeFeeds {
  /**
   * send(key, kind, bytes, fetchedAt, url) → the engine's answer (TransitClient.realtime).
   * pageHeaders: send the catalogue's headers from the page (the web build: they cost a CORS preflight the
   * operator must allow). In the Android app it is false: the app adds them, with its User-Agent, itself —
   * a plain GET from the page needs no preflight.
   */
  constructor({ send, fetchImpl = globalThis.fetch, now = () => Date.now(), online = () => (typeof navigator === 'undefined' ? true : navigator.onLine !== false), cfg = REALTIME, pageHeaders = true } = {}) {
    this.send = send; this.fetch = (...a) => fetchImpl.call(globalThis, ...a); this.now = now; this.online = online; this.cfg = cfg; this.pageHeaders = pageHeaders;
    this.state = new Map();   // url → { fetchedAt, at, rest: { until, n }, error, busy: Promise }
    this.requests = 0;
  }

  /**
   * Make the city's feeds fresh (fetch what is older than a minute; a city's several feeds side by side,
   * each under its own minute and set-aside) → { ok, live: bool, at, fetchedAt, error }.
   * ok: every feed is here and fresh; error: the last failure, in words.
   */
  async ensure(city) {
    const feeds = feedsOf(city);
    if (!feeds.length) return { ok: false, none: true };
    await Promise.all(feeds.map((f) => this.one(city, f)));
    return this.status(city);
  }

  status(city) {
    const feeds = feedsOf(city);
    const st = feeds.map((f) => this.state.get(f.url) || {});
    const have = st.filter((x) => x.fetchedAt);
    return {
      ok: have.length === feeds.length && feeds.length > 0,
      live: have.length > 0,
      at: have.length ? Math.min(...have.map((x) => x.at || x.fetchedAt)) : null,
      fetchedAt: have.length ? Math.min(...have.map((x) => x.fetchedAt)) : null,
      error: st.map((x) => x.error).find(Boolean) || '',
      source: city?.realtime?.source || null,
    };
  }

  one(city, f) {
    const s = this.state.get(f.url) || {};
    this.state.set(f.url, s);
    if (s.busy) return s.busy;
    if (s.fetchedAt && this.now() - s.fetchedAt < this.cfg.freshMs) return Promise.resolve();
    if (!this.online()) { s.error = 'offline'; return Promise.resolve(); }
    if (s.rest && s.rest.until > this.now()) return Promise.resolve();
    s.busy = this.get(city, f, s).finally(() => { s.busy = null; });
    return s.busy;
  }

  async get(city, f, s) {
    const fail = (why) => {
      const n = (s.rest?.n || 0) + 1;
      s.rest = { until: this.now() + Math.min(this.cfg.backoffS[1], this.cfg.backoffS[0] * 2 ** (n - 1)) * 1000, n };
      s.error = why;
    };
    const ctrl = typeof AbortController !== 'undefined' ? new AbortController() : null;
    const timer = ctrl ? setTimeout(() => ctrl.abort(), this.cfg.timeoutMs) : null;
    this.requests++;
    let res;
    try { res = await this.fetch(f.url, { cache: 'no-store', signal: ctrl?.signal, headers: { Accept: 'application/x-protobuf, application/octet-stream', ...(this.pageHeaders ? f.headers : {}) } }); }
    catch (e) { if (timer) clearTimeout(timer); return fail(e?.name === 'AbortError' ? 'no answer in time' : 'could not be reached'); }
    if (!res.ok) { if (timer) clearTimeout(timer); return fail(`the feed answered ${res.status}`); }
    let buf;
    try { buf = await res.arrayBuffer(); } catch { if (timer) clearTimeout(timer); return fail('broke off'); }
    if (timer) clearTimeout(timer);
    if (buf.byteLength > this.cfg.maxBytes) return fail('too big to read');
    const fetchedAt = this.now();
    let r;
    try { r = await this.send(city.key || city.file, f.kind, buf, fetchedAt, f.url); } catch (e) { r = { ok: false, why: String(e?.message || e) }; }
    if (!r?.ok) return fail('could not be read');
    s.fetchedAt = fetchedAt; s.at = r.at || fetchedAt; s.error = ''; s.rest = null;
  }
}

/** "40 s", "3 min", "2 h" — how old live data is. */
export function ageWords(ms) {
  const s = Math.max(0, Math.round(ms / 1000));
  return s < 90 ? `${s} s` : s < 5400 ? `${Math.round(s / 60)} min` : `${Math.round(s / 3600)} h`;
}
