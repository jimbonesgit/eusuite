# Food Finder — Project Spec

A travel-first app for finding **every** place that serves food in an area, with real filters and sorting, transparent "vibe" matching, and free hand-off to Google Maps for reviews. Built for a handful of light users (owner + friends), used anywhere in the world.

## Why this exists

Google Maps search has degraded: ads, narrow pre-filtered selections, no real sort. Goal: see *all* food establishments, filter/sort properly, and still get Google's strengths (freshness, reviews, fuzzy matching) without paying for them.

## Core principles

1. **Complete base list from OpenStreetMap** (free, no caps, storable).
2. **Google only where it adds something**, using free or free-tier SKUs. Never pay for what a link to Google Maps gives for free.
3. **Transparent matching.** Every result shows *why* it matched and *where that evidence came from*. No black box.
4. **Travel-first.** Nothing city- or country-specific is hardcoded. Multilingual names, global cuisines.
5. **Stay inside free tiers** with hard caps enforced server-side.

---

## Data sources

### 1. OpenStreetMap (base layer)

- Query via **Overpass API** by bounding box (current map view, tiled + cached per tile).
- Tags: `amenity=restaurant|cafe|fast_food|bar|pub|biergarten|food_court|ice_cream`, `shop=bakery|pastry|deli` (+ consider `shop=confectionery`).
- Fields to keep: name (+ `name:*` variants), `cuisine` (semicolon multi-value), `diet:*`, `opening_hours`, `website`/`contact:website`, `phone`, `outdoor_seating`, `takeaway`, `delivery`, `internet_access`, `wheelchair`, `brand`/`brand:wikidata` (chain detection), `description`.
- Note: `cuisine=regional` in OSM means local/regional cuisine — useful for the "Local food" vibe.
- Use public Overpass mirrors with fallback (overpass-api.de, overpass.kumi.systems, …). Respect rate limits; cache tiles.
- Weaknesses: closed places linger; opening hours can be years stale; coverage varies by country (excellent in Europe, patchier in parts of Asia/LatAm).

### 2. Google Places API (New)

Pricing verified Oct 2026 (re-check https://developers.google.com/maps/billing-and-pricing/pricing before relying on it). Free caps are **per SKU, per month**; the old $200 credit is gone.

| Use | SKU | Free | Notes |
|---|---|---|---|
| Vibe / fuzzy search | **Text Search Essentials (IDs Only)** | **Unlimited** | Field mask `places.id,nextPageToken` ONLY. Max 20/page, 60 total. |
| ID refresh / validity | Place Details Essentials (IDs Only) | Unlimited | |
| Location + types for matching | Place Details Essentials | 10,000/mo | `location`, `types`, `formattedAddress`, … |
| Name, closure status | Place Details Pro | 5,000/mo | `displayName`, `businessStatus`, `primaryType`, `googleMapsUri` |
| Rating, hours, price, website | Place Details Enterprise | 1,000/mo, then ~$25–35/1k | `rating`, `userRatingCount`, `currentOpeningHours`, `priceLevel`, `websiteUri` |
| Reviews, atmosphere | Enterprise + Atmosphere | — | **Do not use.** Reviews are read via Google Maps links instead. |

**Asking for any field from a higher tier bills the whole request at that tier.** Field masks must be exact. Verify field→tier mapping against current docs before implementing; the table above is from memory for field placement.

Text Search request shape:
```
POST https://places.googleapis.com/v1/places:searchText
X-Goog-Api-Key: <key>
X-Goog-FieldMask: places.id,nextPageToken
{ "textQuery": "pho", "locationRestriction": { "rectangle": { "low": {...}, "high": {...} } }, "pageSize": 20 }
```

**Terms of service:** place IDs may be stored indefinitely. Other Google content (ratings, hours, names) technically may not be cached long-term. Store cached Google fields with a fetch timestamp and refresh old ones; keep the store private to the group.

### 3. Google Maps hand-off links (free, no key)

```
https://www.google.com/maps/search/?api=1&query=<url-encoded name>&query_place_id=<place_id>
```
Opens the Maps app on mobile. Use this for reviews, photos, current status — anything we don't want to pay for.

---

## Matching OSM ↔ Google

- Goal: attach a Google place ID to OSM places (stored permanently).
- From a Google ID: fetch Essentials (`location`, `types`) → candidate OSM places within ~40 m with compatible type.
  - One candidate → match.
  - Several (food courts, dense streets) → fetch Pro `displayName` and fuzzy-match names (normalize diacritics, scripts, strip generic words like "restaurant").
  - None → it's a **Google-only place**: fetch Pro (`displayName`, `businessStatus`, `primaryType`) and add it to the list.
- Google `businessStatus = CLOSED_PERMANENTLY` hides the place. When Google hours exist, they override OSM hours.

---

## Search & the knowledge layer

### Three evidence sources, always labelled in the UI

1. **OSM data** — e.g. `cuisine=vietnamese`, `diet:vegan=yes`, open past midnight (hours possibly stale → mark it).
2. **Our knowledge layer** — inferences from names and associations (below).
3. **Google's opinion** — rank in the free IDs-only Text Search for the query ("Google #3 for 'pho'"). This is our proxy for Google's review-aware fuzzy matching. Runs in parallel with every search, for the current view.

### Knowledge files (plain editable JSON in `data/`)

- **`cuisines.json`** — cuisine graph.
  `{ id, label, aliases[], osm_values[], parents[], neighbours: {id: weight 0–1}, local_to: [ISO 3166 country/subdivision codes] }`
  Include regional cuisines (Sichuan, Oaxacan, Neapolitan…), umbrella groups (Levantine, Southeast Asian…), and fusions (chifa = Peruvian-Chinese, Nikkei = Peruvian-Japanese, Tex-Mex…).
- **`dishes.json`** — dish → cuisines.
  `{ id, names: [{text, lang}], cuisines: {id: weight}, attrs: [noodle, soup, dumpling, grilled, spicy, vegetarian_friendly, …] }`
  Native scripts + common romanizations. Key travel feature: "dumplings" fans out to jiaozi, momo, pierogi, khinkali, gyoza, mandu, manti.
- **`name_lexicon.json`** — words in place names that signal cuisine/type, multilingual.
  `{ token, lang, match: word|prefix|substring, implies: {cuisine:<id>|amenity:<x>|vibe:<id>: weight} }`
  Examples: trattoria, osteria, izakaya, warung, lokanta, meyhane, taverna, taquería, mangal, boulangerie, Phở, Imbiss, ramen-ya, dhaba, chifa.
- **`vibes.json`** — vibes as checkable proxies with explicit confidence.
  `{ id, label, aliases[], rules: [{signal, weight, confidence, note}] }`
  - late night → open past 23:00 (confidence lower if hours from OSM only)
  - cheap eats → fast_food / takeaway / street food / Google priceLevel 1 / name tokens like Imbiss
  - laptop café → cafe + internet_access=wlan
  - outdoor → outdoor_seating, biergarten
  - independent → no `brand` / `brand:wikidata`
  - **local food** → cuisines whose `local_to` contains the map-centre country/region, plus OSM `cuisine=regional`. Highest-value travel filter.

Seed these generously (aim: ~150 cuisines, ~800+ dishes, ~300 name tokens, ~20 vibes). They are data, not code — easy to grow.

### Query flow

1. Tokenize query; look up tokens/phrases in dishes, cuisines, name lexicon, vibes (accent- and case-insensitive, multilingual).
2. Expand via the cuisine graph into **weighted chips**, shown to the user: `pho → Vietnamese ●●● · noodle soup ●● · Thai ●`. User can remove or reweight chips; results update live.
3. In parallel: free Google IDs-only Text Search for the raw query over the current view.
4. Score each place = Σ (evidence weight × source confidence), with optional distance decay. Keep the evidence list per result for display.
5. Unknown terms: Google search still covers them. Optional phase: ask Claude (Anthropic API, cheap model) to expand an unknown term into lexicon entries; save to a shared learned-lexicon so the knowledge grows from use. Show these entries as "learned" in the UI.

### Ranking modes (user-switchable)

Strongest evidence · Nearest · Google rank. Ratings are **not** used for sorting (they're loaded lazily and partial).

---

## UI

- Mobile-first, works as an installable PWA. Map + list (list primary on phone).
- Search box → editable chips → result list with **evidence badges** tagged by source (OSM / Ours / Google).
- Filters: open now (with staleness hint), diet, independent only, outdoor, takeaway, local food, amenity type.
- **Lazy ratings:** when a result scrolls into view (IntersectionObserver), fetch Enterprise details once if not cached; store in the shared cache so no one in the group pays twice. Respect caps.
- **Per place:**
  - "Open in Google Maps" (hand-off link above).
  - "Check reviews for '<term>'": copies the search term to clipboard, then opens the place in Maps → user pastes into Maps' review search. (No documented deep link to review keyword search exists.)
- **State in the URL** (query, chips, map view, scroll position) so returning from Google Maps restores exactly where the user was. Open Maps links in a new tab/app.
- Usage counter (per SKU, month to date) visible in a settings panel.

---

## Architecture (recommended — confirm with owner)

- **Frontend:** static site (Vite + TypeScript), MapLibre GL. Tiles: a free provider that permits this usage (e.g. OpenFreeMap, or MapTiler free tier) — **not** tile.openstreetmap.org directly for app traffic.
- **Backend:** one small serverless proxy (Cloudflare Worker + KV fits a handful of users on the free tier):
  - Holds the Google API key (never shipped to the browser).
  - Enforces hard per-SKU daily/monthly caps below free tiers; returns a clear "cap reached" error.
  - Shared cache: OSM↔Google ID map (permanent), Google fields with timestamps, learned lexicon.
  - Optional: Anthropic API call for unknown-term expansion.
  - Simple shared-secret / invite-code auth for the group.
- Google key additionally restricted in Google Cloud to Places API (New) only, with quota caps set in the console as a second safety net.

---

## Phases

0. **OSM-only MVP:** Overpass tiling + cache, map/list, basic filters, Google Maps hand-off links, URL state.
1. **Knowledge layer:** JSON schemas, seed data, tokenizer, chip expansion, scoring with evidence badges.
2. **Google free search:** proxy + IDs-only Text Search, OSM↔Google matching, Google-only places, closure filtering, usage caps.
3. **Lazy ratings + shared cache**, Google hours override, review-term copy flow.
4. **Learned lexicon** via Claude for unknown terms (optional).

## Open decisions for the owner

- Hosting: Cloudflare (recommended) vs. something else.
- Map tile provider.
- Whether to include phase 4 (needs an Anthropic API key; small cost).
- Google Cloud project + API key: owner creates it, enables Places API (New), sets budget alerts.
