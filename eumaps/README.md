# eumaps

> The eu family's map: every place that serves food around you, from
> OpenStreetMap, with real filters and every match explained. Travel-first —
> nothing about a city, country or language is built in. Brand mark:
> `art/family-preview.png` (eumeter · eusync · euhome · eumaps).

**Status:** v0.1 — phases 0–3 of `SPEC.md` are built; phase 4 (learned
lexicon via Claude) is built behind a switch. The web app runs against live
OpenStreetMap today. The Google side runs only once the proxy is deployed
(needs the owner's Google Cloud project and Cloudflare account) and has not
been exercised against the live API yet.

## What it is

- **Complete base list** from OpenStreetMap through Overpass — restaurants,
  cafés, fast food, bars, pubs, beer gardens, food courts, ice cream, bakeries,
  pastry shops, delis, confectioneries. Cached per map tile for a week, on
  your device.
- **Search that explains itself.** Type `pho`, `trattoria`, `late night`,
  `günstig vegan` or `饺子`. The knowledge layer turns it into weighted chips
  (`Phở ●●● · Vietnamese ●●● · noodles ●●○ · Thai ●○○`) you can tap to reweight
  or remove. Every result carries badges saying *why* it matched and *where*
  the reason came from: **OSM** (a tag), **Ours** (a word in the name, a dish,
  a local cuisine), **Google** (its rank for your search).
- **Several things at once.** Separate terms with commas — `pizza, late night`
  or `pho, ramen, 饺子` — and an **All / Any** switch appears: *All* keeps places
  that match every term, *Any* keeps places that match at least one, the ones
  matching most first, each row saying which (`1 of 2: late night`). One term
  works exactly as before.
- **Filters that are real:** open now (with a staleness hint when OSM's hours
  are old), diet, independent only, outdoor, takeaway, local food, type.
- **Places appear with the map.** The map's own tiles carry every food place
  by name and type, so the list fills the moment the map draws; OpenStreetMap
  (Overpass) then adds cuisines, hours and diets when it answers. Answers to
  what you typed come first; then places that **could be** it (they say only
  something broader — "Asian" for Korean, "Thai" for Isan — or are places of a
  dish's own cuisine, Korean for bibimbap), nearest-in-the-tree first; then
  places that are only related (Japanese for "korean"). Misses are worse than
  odd inclusions: uncertain places are placed lower, never dropped.
- **Geography all the way down.** The cuisine graph runs continent → region →
  country → regional cuisine: African ⊃ West African ⊃ Nigerian ⊃ Efik-Ibibio
  (Cross River, Akwa Ibom); Asian ⊃ Southeast Asian ⊃ Thai ⊃ Isan. Search any
  level and everything inside it matches; a place tagged one level up counts,
  for less the further up it sits. The reasons show the trail —
  `cuisine=efik (African › West African › Nigerian › Efik-Ibibio)` — and a
  dish or a word in a name only climbs through what it mainly means (falafel
  makes a place Middle Eastern, not African). City and region names in place
  names count too (Calabar Kitchen, Chiang Mai Noodles, Lahori Karahi).
- **Local food, anywhere.** The map centre is looked up in OSM for its country
  and every region and county it sits in; cuisines native there light up as
  *local*, naming the narrowest area that matched. Sichuan in Chengdu, Isan in
  Khon Kaen, Efik-Ibibio in Cross River, Cornish in Cornwall, Saxon in Leipzig.
- **Google only where it adds something, for free.** Through a tiny proxy the
  group shares: the IDs-only Text Search (unlimited, free) gives "Google's
  opinion" as a rank; place ids are matched to OSM places and stored forever;
  ratings and current hours load lazily as rows scroll into view, once per
  group, inside the free tier with hard caps. Reviews are never fetched — the
  **Google Maps** button on every place's card hands you over (by Google id
  when known, else the name and address at the spot, else — for a name as
  common as "Kiosk" — a pin on the exact spot; `mapsHandoff` in
  `web/src/places.js`), and **Check reviews for "pho"** copies your term so
  you can paste it into Maps' review search.
- **A search stays put.** Results are computed once per explicit search (a
  query, a chip, "Search this area", the location button) over the view plus
  a margin; moving, zooming or resizing the map never changes them — it only
  offers **Search this area**, which is strict (`web/src/area.js`).
- **Returns where you left it — but never opens with a search.** Query,
  chips, map view, filters, sort, open place and scroll position live in the
  URL (a reload, Back, or a return from Google Maps lands where it was). A
  fresh start of the app brings back the map's last view and nothing else.
- **An Android app** (`android/`) carrying this same app inside it, and an
  installable PWA for everything else. Dark warm theme like the rest of the
  family. No account, no analytics, no trackers; the Google key never reaches
  the browser.

## Layout

```
eumaps/
├── SPEC.md, CLAUDE.md       the spec this was built from, and how to work here
├── art/                     the mark (build_icon.py regenerates every icon)
├── web/                     the app — a static site, no build step
│   ├── index.html, styles.css, manifest.webmanifest, sw.js
│   ├── src/                 knowledge · hours · overpass · places · search · state · google · db · ui · main
│   ├── data/                the knowledge layer (data, not code — see below)
│   └── icons/
├── android/                 eumaps for Android: bundles web/ as its assets (Gradle module :eumaps)
├── worker/                  the Cloudflare Worker proxy (holds the Google key, caps, shared cache)
├── tests/                   validate_data.py (schemas) · engine.test.js (headless Chrome)
└── docs/                    decisions and notes
```

## Run it

The web app is plain ES modules; any static server works:

    cd eumaps/web && python3 -m http.server 8080
    # then open http://localhost:8080/ — not the http://0.0.0.0:8080/ address
    # Python prints; Chrome refuses to load pages from 0.0.0.0

Zoom into a city (or tap the location button). Overpass's public mirrors are sometimes at
capacity; the app rotates mirrors with backoff and shows what it has cached.
Places and the location dot are map layers (not DOM markers). The bar between
map and list drags to size the map and taps to hide it (a pull down at the top
of the list does the same); the Filters and Settings sheets swipe down to
close. A tapped place comes up as a low card at the bottom (name; kind ·
distance · open or closed; Google Maps · Share · More) that the next tap
simply takes over; More or a pull up opens its details. Filter and sort sit in
the list's own header. On the map: north (while it is turned), my location,
and what the dots' size and opacity mean (`web/src/markers.js` — the legend
and the drawing read the same numbers). The list covers the view plus 35%
beyond each edge, and at least 2.5 km each way.

### Tests

    python3 tests/validate_data.py        # knowledge files: shapes, ranges, every reference resolves
    tests/run_browser_tests.sh            # 331 engine tests in headless Chrome (needs google-chrome or chromium)
    tests/harness.sh start 'web/index.html#v=51.34,12.375,15'   # the real app on the baked layer, headless
    CDP_PORT=9340 tests/cdp.py 'window.__eumaps.app.results.length'   # ask it anything; --shot out.png for a picture
    tests/harness.sh stop
    tests/battery.sh 43.6532,-79.3832,14 jerk momo 'banh mi' 'butter tart'   # a list of searches in one city: answers, first rows, chips
    tests/run_offline_app_test.sh         # UI test (115 checks) driving the real app on the Leipzig fixture with NO network:
                                          #   the bundled MapLibre, every outside host unresolvable (SHOW=1 prints each check)
    tests/run_app_test.sh                 # the same page with the network on (MapLibre from unpkg, live map tiles)
    # tests/live.html?q=pizza&v=51.34,12.375,15.5 — loads the real app against live Overpass and waits for places

### The baked food layer (recommended)

Overpass's public servers rate-limit and hang; the app can instead load places
from a folder you bake once from OpenStreetMap extracts:

    python3 -m venv bake/.venv && bake/.venv/bin/pip install osmium timezonefinder
    curl -LO https://download.geofabrik.de/europe/germany/sachsen-latest.osm.pbf   # or a country
    curl -LO https://download.geofabrik.de/europe/germany/sachsen.poly                # its boundary: exact coverage at the edges
    bake/.venv/bin/python bake/bake.py sachsen-latest.osm.pbf -o bake/out
    # → bake/out/food/index.json + 12/<x>/<y>.json  (Saxony: 18,765 places, 9 MB, about a minute)

Host `bake/out/food/` on any static server and put its address in eumaps →
Settings → "Food layer address", or leave it empty: the Android build carries
`bake/out` as `./food/` whenever it has been baked. Where the layer covers,
a whole district loads in one download and Overpass is never asked; outside
it, Overpass works as before. Re-bake monthly; `index.json` carries the date
the app shows ("places baked 2026-11-07").

### Android

    # from the repo root (the measure/ folder), like the other phone apps:
    java -cp gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain :eumaps:assembleDebug
    ./install-phone.sh                    # builds and installs every family app, eumaps included

The APK carries `web/` as its assets and serves it from a private https
origin inside the app, so there is one eumaps, not two to keep in step.
Android adds only what a phone app owns: location asked when the location button is tapped,
Back closing what is open, links handed to the Google Maps app, copying,
reopening exactly where you were when Android rebuilds an app used in the
last half hour (a fresh start opens the last map view with no search), and
a fresh page if the system ends the page's renderer. The pinned MapLibre
travels inside the APK (`android/vendor-assets/`, the same bytes the page's
integrity hashes check). Edit the app in `web/`; rebuild to ship it.

### The proxy (optional — this is the only part that needs node)

See `worker/wrangler.toml` for the five commands. You need a Google Cloud
project with **Places API (New)** enabled and a key restricted to it, plus a
Cloudflare account (free). Then put the worker URL and the group key into
eumaps → Settings (the gear › Open settings, or tap the mark). Settings also shows month-to-date usage per
SKU against the caps.

Caps are set below Google's free tiers as verified on 2026-10-29
(Essentials 10k, Pro 5k, Enterprise 1k per month; IDs-only unlimited), and
the field masks are exact per tier because one field from a higher tier bills
the whole call at that tier. Set quota caps in the Google console as well.

## The knowledge layer (`web/data/`)

Plain JSON, validated by `tests/validate_data.py`. Grow it freely.

| File | What | Now |
|---|---|---|
| `cuisines.json` | cuisine graph by geography: aliases in many languages and scripts, OSM `cuisine=` values, parents (a DAG — Basque sits under Spanish and French), weighted sideways neighbours, `local_to` ISO 3166-1/-2 codes | 713 |
| `dishes/*.json` | dishes with native-script and romanised names → the most specific cuisines they belong to, with attributes for fan-out (noodle, soup, dumpling…) | 886 entries, 12,910 names |
| `name_lexicon.json` | words in place names that signal cuisine, type or vibe: house words (trattoria, izakaya, warung, buka, maquis, 茶餐廳), cities, regions and demonyms (Calabar, Saigon, Lahori, Napoli) | 4,663 |
| `vibes.json` | vibes as checkable rules with weight, confidence and the note shown as the reason | 26 |

`index.json` lists the files; add a dish file there and it loads.

An alias means the cuisine: "döner" is Kebab, "jerk" is Jamaican, and their
places answer the search. Mark a cuisine `"umbrella": true` only when it is a
style gathering unrelated dishes (Dumplings: momo, gyoza, pierogi); a dish
typed under an umbrella asks for that dish, and the style's other places are
listed as "could be".

How to place a cuisine (the 2026-10-30 pass followed this): under its most
specific geographic group only (ancestors are implied); `local_to` = its own
ISO codes — country for a country, subdivision codes for a region (list old
and new forms where ISO changed them), the union of member countries for a
sub-continental group, nothing for a continent or a style (pizza, ramen);
`neighbours` are sideways only (the search ignores neighbours that are its own
parents or regions); a word belongs to one cuisine; name tokens only when
unambiguous in a food place's name (no "nice", "lima", "georgia", "lao").

## Privacy, like the rest of the family

- The browser talks to: OpenStreetMap's Overpass mirrors, OpenFreeMap tiles,
  unpkg (the pinned MapLibre library, with integrity hashes), and — only if
  you configure it — your own proxy. Nothing else.
- Location is requested only when you tap the location button, never on load.
- Everything cached stays in your browser's IndexedDB; the shared cache in the
  proxy holds Google fields with timestamps and the OSM↔Google links.
