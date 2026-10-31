// eumaps proxy — a Cloudflare Worker. It is the only thing that holds the
// Google key. Every Google call passes a per-SKU counter with a hard cap set
// below the free tier, and results are cached in KV so the group pays once.
//
// Routes (all JSON; all but OPTIONS need header X-Eumaps-Key = GROUP_KEY):
//   GET  /v1/config                 features + caps
//   GET  /v1/usage                  month-to-date counters per SKU
//   POST /v1/search/ids             { query, bounds:{south,west,north,east}, pages≤3 } → { ids:[…], pages }
//   POST /v1/places/essentials      { ids } → { places:{id:{location,types,formattedAddress}}, cached, fetched }
//   POST /v1/places/pro             { ids } → displayName, businessStatus, primaryType, googleMapsUri
//   POST /v1/places/enterprise      { ids } → rating, userRatingCount, currentOpeningHours, priceLevel, websiteUri
//   POST /v1/links/lookup           { ids } → { links:{googleId: osmKey|null} }
//   POST /v1/links                  { links:[{googleId, osmKey|null}] }
//   GET  /v1/lexicon                { entries } learned so far
//   POST /v1/lexicon/expand         { term, hint } → { entries } (needs ANTHROPIC_API_KEY, LEARNING=on)
//
// Field → SKU tiers verified against Google's data-fields page on 2026-10-29.
// Asking for one field from a higher tier bills the whole call at that tier,
// so the masks below are exact and never mixed. Reviews are never requested.

const SKUS = {
  text_search_ids: { label: 'Text Search (IDs only, free)', mask: 'places.id,nextPageToken', period: 'day' },
  details_essentials: { label: 'Place Details Essentials', mask: 'id,location,types,formattedAddress', period: 'month', ttlDays: 180 },
  details_pro: { label: 'Place Details Pro', mask: 'id,displayName,businessStatus,primaryType,googleMapsUri', period: 'month', ttlDays: 60 },
  details_enterprise: { label: 'Place Details Enterprise', mask: 'id,rating,userRatingCount,currentOpeningHours,priceLevel,websiteUri', period: 'month', ttlDays: 30 },
  learn: { label: 'Claude lexicon expansions', period: 'month' },
};

const DEFAULT_CAPS = { text_search_ids: 3000, details_essentials: 8000, details_pro: 4000, details_enterprise: 800, learn: 200 };

export default {
  async fetch(request, env) {
    const cors = corsHeaders(env, request);
    if (request.method === 'OPTIONS') return new Response(null, { status: 204, headers: cors });
    try {
      if (env.GROUP_KEY && request.headers.get('X-Eumaps-Key') !== env.GROUP_KEY) return json({ error: 'group key missing or wrong' }, 401, cors);
      const url = new URL(request.url);
      const path = url.pathname.replace(/\/+$/, '');
      const body = request.method === 'POST' ? await request.json().catch(() => ({})) : {};
      const caps = capsFor(env);

      if (path === '/v1/config') return json({ features: { learning: !!(env.ANTHROPIC_API_KEY && (env.LEARNING || 'off') === 'on'), google: !!env.GOOGLE_API_KEY }, caps }, 200, cors);
      if (path === '/v1/usage') return json(await usageReport(env, caps), 200, cors);
      if (path === '/v1/search/ids' && request.method === 'POST') return json(await searchIds(env, caps, body), 200, cors);
      const m = path.match(/^\/v1\/places\/(essentials|pro|enterprise)$/);
      if (m && request.method === 'POST') return json(await placeDetails(env, caps, `details_${m[1]}`, body.ids || []), 200, cors);
      if (path === '/v1/links/lookup' && request.method === 'POST') return json(await linksLookup(env, body.ids || []), 200, cors);
      if (path === '/v1/links' && request.method === 'POST') return json(await linksSave(env, body.links || []), 200, cors);
      if (path === '/v1/lexicon' && request.method === 'GET') return json({ entries: await learnedEntries(env) }, 200, cors);
      if (path === '/v1/lexicon/expand' && request.method === 'POST') return json(await expandTerm(env, caps, body), 200, cors);
      return json({ error: 'not found' }, 404, cors);
    } catch (e) {
      if (e instanceof CapError) return json({ error: e.message, sku: e.sku, used: e.used, cap: e.cap }, 429, cors);
      return json({ error: String(e.message || e) }, 500, cors);
    }
  },
};

// ── plumbing ──────────────────────────────────────────────────────────────
class CapError extends Error { constructor(sku, used, cap) { super(`cap reached for ${sku} (${used}/${cap})`); this.sku = sku; this.used = used; this.cap = cap; } }

function corsHeaders(env, request) {
  const origin = request.headers.get('Origin') || '';
  const allowed = (env.ALLOWED_ORIGINS || '*').split(',').map((s) => s.trim());
  const allow = allowed.includes('*') ? '*' : allowed.includes(origin) ? origin : allowed[0];
  return { 'Access-Control-Allow-Origin': allow, 'Access-Control-Allow-Methods': 'GET,POST,OPTIONS', 'Access-Control-Allow-Headers': 'Content-Type,X-Eumaps-Key', 'Access-Control-Max-Age': '86400', Vary: 'Origin' };
}
function json(obj, status, headers) { return new Response(JSON.stringify(obj), { status, headers: { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store', ...headers } }); }
function capsFor(env) {
  const caps = { ...DEFAULT_CAPS };
  for (const k of Object.keys(caps)) if (env[`CAP_${k.toUpperCase()}`]) caps[k] = +env[`CAP_${k.toUpperCase()}`];
  return caps;
}
function periodKey(sku, when = new Date()) {
  const y = when.getUTCFullYear(), mo = String(when.getUTCMonth() + 1).padStart(2, '0'), d = String(when.getUTCDate()).padStart(2, '0');
  return SKUS[sku].period === 'day' ? `usage:${sku}:${y}-${mo}-${d}` : `usage:${sku}:${y}-${mo}`;
}
async function used(env, sku) { return +((await env.EUMAPS.get(periodKey(sku))) || 0); }
/** Reserve `n` calls against the cap or throw. KV is not atomic: a burst from two people can overshoot by a few; the Google console quota is the second fence. */
async function reserve(env, caps, sku, n) {
  const u = await used(env, sku);
  if (u + n > caps[sku]) throw new CapError(sku, u, caps[sku]);
  await env.EUMAPS.put(periodKey(sku), String(u + n), { expirationTtl: 40 * 24 * 3600 });
  return u + n;
}
async function usageReport(env, caps) {
  const skus = {};
  for (const sku of Object.keys(SKUS)) skus[sku] = { label: SKUS[sku].label, used: await used(env, sku), cap: caps[sku], period: SKUS[sku].period };
  const learned = await learnedEntries(env);
  return { skus, features: { learning: !!(env.ANTHROPIC_API_KEY && (env.LEARNING || 'off') === 'on') }, learned: learned.length, month: new Date().toISOString().slice(0, 7) };
}

// ── Google ────────────────────────────────────────────────────────────────
async function googleFetch(env, url, { method = 'GET', body, mask }) {
  if (!env.GOOGLE_API_KEY) throw new Error('GOOGLE_API_KEY is not set on the worker');
  const res = await fetch(url, {
    method,
    headers: { 'Content-Type': 'application/json', 'X-Goog-Api-Key': env.GOOGLE_API_KEY, 'X-Goog-FieldMask': mask },
    body: body ? JSON.stringify(body) : undefined,
  });
  if (!res.ok) {
    const text = await res.text().catch(() => '');
    throw new Error(`Google ${res.status}: ${text.slice(0, 300)}`);
  }
  return res.json();
}

async function searchIds(env, caps, { query, bounds, pages = 3 }) {
  if (!query || !bounds) throw new Error('query and bounds required');
  const maxPages = Math.min(3, Math.max(1, +pages || 1));
  const ids = [];
  let pageToken;
  let fetched = 0;
  for (let i = 0; i < maxPages; i++) {
    await reserve(env, caps, 'text_search_ids', 1);
    const body = {
      textQuery: String(query).slice(0, 200),
      pageSize: 20,
      locationRestriction: { rectangle: { low: { latitude: bounds.south, longitude: bounds.west }, high: { latitude: bounds.north, longitude: bounds.east } } },
    };
    if (pageToken) body.pageToken = pageToken;
    const res = await googleFetch(env, 'https://places.googleapis.com/v1/places:searchText', { method: 'POST', body, mask: SKUS.text_search_ids.mask });
    fetched++;
    for (const p of res.places || []) if (p.id && !ids.includes(p.id)) ids.push(p.id);
    pageToken = res.nextPageToken;
    if (!pageToken) break;
  }
  return { ids, pages: fetched };
}

async function placeDetails(env, caps, sku, ids) {
  const list = [...new Set(ids)].filter((s) => typeof s === 'string' && /^[A-Za-z0-9_-]{10,}$/.test(s)).slice(0, 20);
  const out = {};
  let cached = 0, fetched = 0;
  const ttl = SKUS[sku].ttlDays * 24 * 3600 * 1000;
  const tier = sku.replace('details_', '');
  const toFetch = [];
  for (const id of list) {
    const rec = (await env.EUMAPS.get(`g:${id}`, 'json')) || { fetchedAt: {} };
    if (rec.fetchedAt?.[tier] && Date.now() - rec.fetchedAt[tier] < ttl) { out[id] = pick(rec, tier); cached++; } else toFetch.push({ id, rec });
  }
  if (toFetch.length) {
    await reserve(env, caps, sku, toFetch.length);
    await Promise.all(toFetch.map(async ({ id, rec }) => {
      try {
        const g = await googleFetch(env, `https://places.googleapis.com/v1/places/${encodeURIComponent(id)}`, { mask: SKUS[sku].mask });
        const merged = { ...rec, ...g, fetchedAt: { ...(rec.fetchedAt || {}), [tier]: Date.now() } };
        await env.EUMAPS.put(`g:${id}`, JSON.stringify(merged));
        out[id] = pick(merged, tier);
        fetched++;
      } catch (e) {
        out[id] = { error: String(e.message || e) };
      }
    }));
  }
  return { places: out, cached, fetched };
}

const TIER_FIELDS = {
  essentials: ['location', 'types', 'formattedAddress'],
  pro: ['displayName', 'businessStatus', 'primaryType', 'googleMapsUri'],
  enterprise: ['rating', 'userRatingCount', 'currentOpeningHours', 'priceLevel', 'websiteUri'],
};
function pick(rec, tier) {
  const o = { id: rec.id, fetchedAt: rec.fetchedAt || {} };
  // Return every tier already cached — it costs nothing and saves a round trip.
  for (const t of Object.keys(TIER_FIELDS)) if (rec.fetchedAt?.[t]) for (const f of TIER_FIELDS[t]) if (rec[f] !== undefined) o[f] = rec[f];
  for (const f of TIER_FIELDS[tier]) if (rec[f] !== undefined) o[f] = rec[f];
  return o;
}

// ── links (permanent; place ids may be stored indefinitely) ───────────────
async function linksLookup(env, ids) {
  const links = {};
  await Promise.all(ids.slice(0, 60).map(async (id) => {
    const v = await env.EUMAPS.get(`link:g:${id}`);
    if (v !== null) links[id] = v === 'none' ? null : v;
  }));
  return { links };
}
async function linksSave(env, links) {
  let n = 0;
  for (const l of links.slice(0, 60)) {
    if (!l?.googleId) continue;
    await env.EUMAPS.put(`link:g:${l.googleId}`, l.osmKey || 'none');
    if (l.osmKey) await env.EUMAPS.put(`link:${l.osmKey}`, l.googleId);
    n++;
  }
  return { saved: n };
}

// ── learned lexicon (optional, phase 4) ───────────────────────────────────
async function learnedEntries(env) { return (await env.EUMAPS.get('lexicon:learned', 'json')) || []; }

async function expandTerm(env, caps, { term, hint }) {
  if (!env.ANTHROPIC_API_KEY || (env.LEARNING || 'off') !== 'on') return { entries: [], disabled: true };
  const t = String(term || '').trim().slice(0, 60);
  if (!t) throw new Error('term required');
  await reserve(env, caps, 'learn', 1);
  const prompt = `You maintain a multilingual food lexicon for a travel app. A user searched for "${t}"${hint?.area?.countryName ? ` while looking at a map in ${hint.area.countryName}` : ''}.
If this word or phrase (in any language or script) names a dish, a kind of eating place, a cuisine, or a vibe, return JSON only, shaped exactly like:
{"entries":[{"token":"<the word as people write it>","lang":"<BCP-47>","match":"word|prefix|substring","implies":{"cuisine:<id>":0.9,"vibe:<id>":0.6}}]}
Rules: snake_case English cuisine ids (e.g. vietnamese, north_indian, neapolitan, kebab, bakery, coffee_shop, street_food, dumpling, noodle); vibe ids only from: late_night, cheap_eats, laptop_cafe, outdoor, independent, local_food, takeaway, delivery, breakfast, coffee, drinks, sweet, vegetarian, vegan, halal, kosher, gluten_free. Weights 0–1. Use "substring" for scripts without spaces. Include native-script and romanised spellings as separate entries when both are common. If it is not food-related, return {"entries":[]}.`;
  const res = await fetch('https://api.anthropic.com/v1/messages', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'x-api-key': env.ANTHROPIC_API_KEY, 'anthropic-version': '2023-06-01' },
    body: JSON.stringify({ model: env.ANTHROPIC_MODEL || 'claude-haiku-5-5', max_tokens: 800, messages: [{ role: 'user', content: prompt }] }),
  });
  if (!res.ok) throw new Error(`Anthropic ${res.status}`);
  const data = await res.json();
  const text = (data.content || []).map((c) => c.text || '').join('');
  const m = text.match(/\{[\s\S]*\}/);
  if (!m) return { entries: [] };
  let parsed;
  try { parsed = JSON.parse(m[0]); } catch { return { entries: [] }; }
  const clean = [];
  for (const e of parsed.entries || []) {
    if (!e?.token || typeof e.token !== 'string' || !e.implies || typeof e.implies !== 'object') continue;
    const implies = {};
    for (const [k, w] of Object.entries(e.implies)) if (/^(cuisine|vibe|kind):[a-z0-9_]+$/.test(k) && typeof w === 'number' && w > 0 && w <= 1) implies[k] = Math.round(w * 100) / 100;
    if (!Object.keys(implies).length) continue;
    clean.push({ token: e.token.slice(0, 60), lang: typeof e.lang === 'string' ? e.lang.slice(0, 12) : 'mul', match: ['word', 'prefix', 'substring'].includes(e.match) ? e.match : 'word', implies, learnedAt: new Date().toISOString().slice(0, 10), from: t });
  }
  if (clean.length) {
    const existing = await learnedEntries(env);
    const seen = new Set(existing.map((x) => `${x.token.toLowerCase()}|${x.match}`));
    const add = clean.filter((x) => !seen.has(`${x.token.toLowerCase()}|${x.match}`));
    if (add.length) await env.EUMAPS.put('lexicon:learned', JSON.stringify([...existing, ...add].slice(-2000)));
  }
  return { entries: clean };
}
