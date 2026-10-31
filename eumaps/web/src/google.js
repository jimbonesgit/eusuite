// Google, through the proxy only. The browser never holds the key. Three
// jobs: (1) the free IDs-only Text Search that gives "Google's opinion" as a
// rank; (2) linking those ids to OSM places, or adding Google-only places;
// (3) lazily loading ratings for rows that scroll into view, once per group.

import { db } from './db.js';
import { normalize } from './knowledge.js';
import { distanceM, kindsCompatible, placeFromGoogle, cuisinesFromGoogleTypes } from './places.js';

export class CapReached extends Error {
  constructor(sku, info) { super(`cap reached for ${sku}`); this.sku = sku; this.info = info; }
}

export class Proxy {
  constructor({ baseUrl, key }) {
    this.baseUrl = (baseUrl || '').replace(/\/$/, '');
    this.key = key || '';
    this.disabled = new Set(); // SKUs that hit a cap this session
    this._config = null;
  }
  get enabled() { return !!this.baseUrl; }

  async call(path, body, { method = body ? 'POST' : 'GET' } = {}) {
    if (!this.enabled) throw new Error('no proxy configured');
    const res = await fetch(this.baseUrl + path, {
      method,
      headers: { 'Content-Type': 'application/json', 'X-Eumaps-Key': this.key },
      body: body ? JSON.stringify(body) : undefined,
    });
    if (res.status === 429) {
      const info = await res.json().catch(() => ({}));
      if (info.sku) this.disabled.add(info.sku);
      throw new CapReached(info.sku || 'unknown', info);
    }
    if (res.status === 401 || res.status === 403) throw new Error('proxy refused the group key');
    if (!res.ok) throw new Error(`proxy ${res.status}`);
    return res.json();
  }

  async config() {
    if (!this._config) this._config = await this.call('/v1/config').catch(() => ({}));
    return this._config;
  }
  usage() { return this.call('/v1/usage'); }

  /** Free IDs-only text search over a bbox. Returns { ids: [...], pages } — ids in Google's order. */
  async searchIds(query, bounds, { pages = 3 } = {}) {
    if (this.disabled.has('text_search_ids')) return { ids: [] };
    return this.call('/v1/search/ids', { query, bounds, pages });
  }

  /** Place Details by tier: 'essentials' | 'pro' | 'enterprise'. Returns { places: { [id]: fields }, cached: n, fetched: n }. */
  async details(ids, tier) {
    if (!ids.length) return { places: {} };
    if (this.disabled.has(`details_${tier}`)) throw new CapReached(`details_${tier}`);
    return this.call(`/v1/places/${tier}`, { ids });
  }

  /** Links known to the group for these Google ids: { [googleId]: osmKey | null }. */
  linksFor(googleIds) { return this.call('/v1/links/lookup', { ids: googleIds }); }
  saveLinks(links) { return this.call('/v1/links', { links }); }

  learnedLexicon() { return this.call('/v1/lexicon'); }
  expandTerm(term, hint) { return this.call('/v1/lexicon/expand', { term, hint }); }
}

const GENERIC_WORDS = new Set(['restaurant', 'ristorante', 'restaurante', 'cafe', 'café', 'caffe', 'bar', 'bistro', 'pizzeria', 'trattoria', 'imbiss', 'kitchen', 'house', 'haus', 'the', 'la', 'le', 'el', 'il', 'de', 'da', 'di', 'and', 'und', 'y', 'e', 'et', 'bakery', 'bäckerei', 'grill', 'cafeteria', 'sushi', 'pizza', 'kebab', 'food', 'bistrot', 'brasserie', 'pub', 'inn', 'lounge', 'express']);

/** 0..1 similarity between two place names, ignoring generic words. */
export function nameSimilarity(a, b) {
  const ta = new Set(normalize(a).split(' ').filter((w) => w && !GENERIC_WORDS.has(w)));
  const tb = new Set(normalize(b).split(' ').filter((w) => w && !GENERIC_WORDS.has(w)));
  if (!ta.size || !tb.size) return normalize(a) === normalize(b) ? 1 : 0;
  let inter = 0;
  for (const w of ta) if (tb.has(w)) inter++;
  const containment = inter / Math.min(ta.size, tb.size);
  const jaccard = inter / (ta.size + tb.size - inter);
  return Math.max(jaccard, containment * 0.85);
}

/**
 * Attach Google ids to OSM places and surface Google-only ones.
 * `osmPlaces`: current list; `ids`: Google ids in rank order. Mutates places in place (sets place.google).
 * Returns { ranks: Map<placeKey, rank>, googleOnly: Place[], linked: number, capHit: string|null }.
 */
export async function linkGoogleResults(ids, osmPlaces, proxy, { onProgress = () => {} } = {}) {
  const ranks = new Map();
  const googleOnly = [];
  let linked = 0;
  let capHit = null;
  if (!ids.length) return { ranks, googleOnly, linked, capHit };

  const byOsmKey = new Map(osmPlaces.map((p) => [p.key, p]));
  const local = await db.getMany('links', ids.map((id) => `g:${id}`));
  const unknown = ids.filter((id) => !local.has(`g:${id}`));
  let remote = {};
  if (unknown.length) {
    try { remote = (await proxy.linksFor(unknown)).links || {}; } catch (e) { if (e instanceof CapReached) capHit = e.sku; }
  }
  const resolved = new Map(); // googleId → osmKey | 'none' | undefined
  for (const id of ids) {
    const l = local.get(`g:${id}`);
    if (l !== undefined) resolved.set(id, l.osmKey ?? 'none');
    else if (remote[id] !== undefined) { resolved.set(id, remote[id] ?? 'none'); db.set('links', `g:${id}`, { osmKey: remote[id], at: Date.now() }); }
  }
  const stillUnknown = ids.filter((id) => !resolved.has(id));

  // Essentials (location, types) for unknown ids → geometric candidates.
  let essentials = {};
  if (stillUnknown.length && !capHit) {
    try { essentials = (await proxy.details(stillUnknown, 'essentials')).places || {}; } catch (e) { if (e instanceof CapReached) capHit = e.sku; else throw e; }
  }
  const needPro = []; // ids with 0 or several candidates
  const candidatesById = new Map();
  for (const id of stillUnknown) {
    const g = essentials[id];
    if (!g?.location) continue;
    const cands = osmPlaces
      .filter((p) => distanceM(p.lat, p.lon, g.location.latitude, g.location.longitude) <= 40)
      .map((p) => ({ p, compat: kindsCompatible(p.kind, g.types || [], g.primaryType), d: distanceM(p.lat, p.lon, g.location.latitude, g.location.longitude) }))
      .filter((c) => c.compat > 0)
      .sort((x, y) => y.compat - x.compat || x.d - y.d);
    candidatesById.set(id, cands);
    if (cands.length === 1 && cands[0].p.google == null) resolved.set(id, cands[0].p.key);
    else needPro.push(id);
  }
  onProgress({ phase: 'essentials', resolved: resolved.size, pending: needPro.length });

  // Pro (displayName, businessStatus, primaryType, googleMapsUri) to disambiguate or to create Google-only places.
  let pro = {};
  if (needPro.length && !capHit) {
    try { pro = (await proxy.details(needPro, 'pro')).places || {}; } catch (e) { if (e instanceof CapReached) capHit = e.sku; else throw e; }
  }
  const newLinks = [];
  for (const id of needPro) {
    const g = pro[id];
    const ess = essentials[id] || {};
    const cands = candidatesById.get(id) || [];
    if (!g) continue;
    const gName = g.displayName?.text || '';
    let best = null;
    for (const c of cands) {
      if (c.p.google && c.p.google.id !== id) continue;
      const s = nameSimilarity(gName, c.p.name || '') + (c.compat === 2 ? 0.1 : 0);
      if (!best || s > best.s) best = { s, c };
    }
    if (best && best.s >= 0.5) resolved.set(id, best.c.p.key);
    else if (g.businessStatus === 'CLOSED_PERMANENTLY') resolved.set(id, 'none');
    else {
      resolved.set(id, 'none');
      const place = placeFromGoogle({ id, ...ess, ...g });
      place.google.cuisineValues = cuisinesFromGoogleTypes(ess.types || [], g.primaryType);
      place.google.fetchedAt = { essentials: Date.now(), pro: Date.now() };
      googleOnly.push(place);
    }
  }
  for (const id of stillUnknown) if (!resolved.has(id)) resolved.set(id, 'none');

  // Apply links and ranks.
  ids.forEach((id, i) => {
    const osmKey = resolved.get(id);
    const rank = i + 1;
    if (osmKey && osmKey !== 'none') {
      const p = byOsmKey.get(osmKey);
      if (p) {
        const ess = essentials[id] || {};
        const g = pro[id] || {};
        p.google = { ...(p.google || {}), id, ...ess, ...g, cuisineValues: cuisinesFromGoogleTypes(ess.types || p.google?.types || [], g.primaryType || p.google?.primaryType), fetchedAt: { ...(p.google?.fetchedAt || {}), ...(ess.location ? { essentials: Date.now() } : {}), ...(g.displayName ? { pro: Date.now() } : {}) } };
        ranks.set(p.key, rank);
        linked++;
        if (!local.has(`g:${id}`) && remote[id] === undefined) newLinks.push({ googleId: id, osmKey });
      }
    } else {
      const gp = googleOnly.find((x) => x.google.id === id);
      if (gp) ranks.set(gp.key, rank);
      if (!local.has(`g:${id}`) && remote[id] === undefined) newLinks.push({ googleId: id, osmKey: null });
    }
  });
  if (newLinks.length) {
    await db.setMany('links', newLinks.map((l) => [`g:${l.googleId}`, { osmKey: l.osmKey, at: Date.now() }]));
    proxy.saveLinks(newLinks).catch(() => {});
  }
  // Also remember osm → google locally so places keep their link across reloads.
  await db.setMany('links', newLinks.filter((l) => l.osmKey).map((l) => [l.osmKey, { googleId: l.googleId, at: Date.now() }]));
  return { ranks, googleOnly, linked, capHit };
}

/** Restore OSM→Google links from the local store for freshly loaded places (no network). */
export async function restoreLinks(places) {
  const found = await db.getMany('links', places.map((p) => p.key));
  for (const p of places) {
    const l = found.get(p.key);
    if (l?.googleId && !p.google) p.google = { id: l.googleId, fetchedAt: {} };
  }
  const cached = await db.getMany('google', places.filter((p) => p.google?.id).map((p) => p.google.id));
  for (const p of places) {
    const c = p.google?.id && cached.get(p.google.id);
    if (c) p.google = { ...c, ...p.google, fetchedAt: { ...(c.fetchedAt || {}), ...(p.google.fetchedAt || {}) } };
  }
}

export const ENTERPRISE_TTL_MS = 30 * 24 * 3600 * 1000;

/**
 * Loads Enterprise fields (rating, hours, price, website) for places as their rows scroll into view.
 * Batched, deduplicated, cached locally for 30 days and in the proxy for the group.
 */
export class RatingsLoader {
  constructor(proxy, { onUpdate = () => {}, enabled = true } = {}) {
    this.proxy = proxy;
    this.onUpdate = onUpdate;
    this.enabled = enabled;
    this.queue = new Map(); // googleId → place
    this.timer = null;
    this.stopped = null; // reason when a cap was hit
    this.observer = typeof IntersectionObserver !== 'undefined'
      ? new IntersectionObserver((entries) => { for (const e of entries) if (e.isIntersecting) this.want(e.target.__place); }, { rootMargin: '200px' })
      : null;
  }
  observe(el, place) { if (!this.observer) return; el.__place = place; this.observer.observe(el); }
  unobserve(el) { this.observer?.unobserve(el); }
  needs(place) {
    const g = place?.google;
    if (!g?.id) return false;
    const at = g.fetchedAt?.enterprise || 0;
    return Date.now() - at > ENTERPRISE_TTL_MS;
  }
  want(place) {
    if (!this.enabled || this.stopped || !this.proxy?.enabled || !this.needs(place)) return;
    this.queue.set(place.google.id, place);
    clearTimeout(this.timer);
    this.timer = setTimeout(() => this.flush(), 350);
  }
  async flush() {
    const batch = [...this.queue.entries()].slice(0, 10);
    for (const [id] of batch) this.queue.delete(id);
    if (!batch.length) return;
    try {
      const res = await this.proxy.details(batch.map(([id]) => id), 'enterprise');
      const now = Date.now();
      const writes = [];
      for (const [id, place] of batch) {
        const f = res.places?.[id];
        if (!f) continue;
        place.google = { ...place.google, ...f, fetchedAt: { ...(place.google.fetchedAt || {}), enterprise: now } };
        writes.push([id, place.google]);
      }
      await db.setMany('google', writes);
      this.onUpdate(batch.map(([, p]) => p));
    } catch (e) {
      if (e instanceof CapReached) { this.stopped = e.sku; this.onUpdate([], e); }
    }
    if (this.queue.size) this.timer = setTimeout(() => this.flush(), 350);
  }
}
