# Hosting eumaps' food layer, and the Google side — preparation

Written 2026-11-17 from the code as it stands. Nothing here has been run
against a live host. Lines marked **to verify** come from general knowledge
of GitHub, Cloudflare or Google and were not checked on the day (no network
was used); check each before relying on it.

Contents: 1. what the layer is · 2. baking a region · 3. where to host it ·
4. putting it on GitHub Pages · 5. pointing eumaps at it · 6. updates and
new regions · 7. the Google side.

---

## 1. What the layer is (from the code)

**Files.** One folder, plain JSON, written by `bake/bake.py`:

    food/index.json           what is covered
    food/12/<x>/<y>.json      one bundle per zoom-12 map tile that has any food place
    food/graph/index.json     (optional) which tiles have a walk/bike street network
    food/graph/12/<x>/<y>.bin (optional) that network, one binary bundle per tile — §1a

- A bundle is `{"elements":[…]}` in Overpass's own shape (nodes with
  `lat`/`lon`; ways and relations with a `center`; `tags`, `timestamp`,
  `version`), so the app reads it with the code it already had.
- `index.json` (`format: 1`) carries: `baked` (the date shown in the app),
  `extracts` (names), `places`, `tiles` (every `"x/y"` that exists), `polys`
  (each extract's exact boundary, when its `.poly` file sat beside it; else
  `seen`, a coarser mask), and the timezone per bundle (`tz`, or `zones` +
  `tzByTile`).

**Sizes, measured on disk today** (`bake/out/food`, Saxony + Ontario, baked
2026-11-15):

| | Saxony | Ontario | Together |
|---|---|---|---|
| Source extract (`.osm.pbf`) | 270 MB | 1,018 MB | |
| Places | 18,765 (README) | about 41,900 | 60,676 |
| Bundles | 524 | 1,361 | 1,885 |
| Bundle bytes | 8.2 MB | 12.9 MB | 21.1 MB |
| `index.json` | | | 63 KB (15 KB gzipped) |
| Whole folder as `.tar.gz` | | | 4.2 MB |

One bundle: median 1.7 KB, 95 % under 43 KB, the largest 1.46 MB (a city
centre). Rule of thumb: about 350 bytes per place raw, about a fifth of that
over a host that compresses. DECISIONS.md estimates a country at roughly
15× Saxony: about 120 MB and 8,000 files for Germany (**to verify** by
baking it).

### 1a. The walk/bike graph beside it (2026-11-17; `docs/ROUTING.md`)

Written by `bake/bake_graph.py` (or `bake.py --graph`) into `food/graph/`:
the street and path network of every z12 tile that has a food bundle, plus
the ring of tiles around those. With it, the minutes on the list and the
way to a place are worked out on the device; without it the app estimates
and can ask a routing server on a tap. It is optional and independent: a
layer without `graph/` works exactly as before.

- A bundle is binary, already gzip-compressed inside the file (the app
  unwraps it itself), so its size is the same on every host and in the APK.
  Format: the head of `bake/bake_graph.py`.
- `graph/index.json` (`format: 1`): `baked`, `extracts`, `tiles`, `bytes`,
  and the speeds the minutes are made with.
- The app asks for `<food layer address>/graph/index.json` once at start,
  and for a bundle only when a search needs it (the tiles around where the
  minutes are measured from: usually 2–6, at most 12).

**Sizes, measured 2026-11-17** (Saxony + Ontario, graph for the food
tiles and the ring around them):

| | Saxony | Ontario | Together |
|---|---|---|---|
| Graph bundles | 601 | 3,703 | 4,304 |
| Bytes | 14.1 MB | 26.2 MB | 40.3 MB |
| Food layer beside it (§1) | 8.2 MB | 12.9 MB | 21.1 MB |
| Layer + graph | | | **61 MB in 6,190 files** |

One graph bundle: median 2.4 KB, 95 % under 39 KB, largest 369 KB. Rule of
thumb: the graph is about **twice the food layer's bytes and files** (it
has bundles in the ring of tiles where no food is), and compresses no
further in transit. Germany whole would then be roughly 120 MB of food
layer + 250 MB of graph (**to verify** by baking it): past GitHub Pages'
comfort for one site sooner than §3 says — about three countries rather
than eight to ten. A country's graph can also simply be left out: the app
then estimates there.

### 1b. Every other kind of place, and the gazetteer (2026-11-17, night; `docs/KNOWLEDGE.md`)

`bake/bake.py` now writes two more folders beside the food bundles, in the
same pass over the extract (`--food-only` leaves them out; `--no-streets`
leaves out the street names):

- `food/places/12/<x>/<y>.json` — every place of a kind in
  `web/data/kinds.json` that is not food (pharmacies, stops and stations,
  shops, museums, parks, doctors, hotels, public offices, churches …), as
  compact rows `["n123", lat, lon, {tags}]` with only the tags the search
  and the card read. Kinds marked `bake: none` (benches, shelters, bike
  stands) are not in it; `named` / `notable` kinds only where named /
  notable; `lean` kinds (bus stops, post boxes, playgrounds) carry their
  name and little else.
- `food/names/places.json` — the gazetteer: towns, suburbs, villages
  (largest first) and major named features; `food/names/s/<letter>.json` —
  street names, each once per locality, with the locality and town.
- `index.json` gains `general: { places, tiles, bytes, names }`. A layer
  without it works as before: other kinds are then asked live.

The app reads a `places/` bundle only when a search asks for another kind
there, `names/places.json` once at start (2 MB raw), a street shard only on
an explicit search with a name in it.

**Sizes, measured 2026-11-17** (the same two extracts, baked for real):

| | Saxony | Ontario | Together |
|---|---|---|---|
| Other places | 124,492 | 207,795 | 332,287 |
| `places/` bundles | 581 | 4,068 | 4,649 |
| `places/` bytes | 20.8 MB | 27.0 MB | **47.8 MB** (11.1 MB as `.tar.gz`) |
| Gazetteer: towns and villages · features | | | 7,943 · 24,464 — 1.95 MB |
| Gazetteer: street names | | | 213,311 in 37 files — 9.8 MB |
| `names/` in all | | | **11.7 MB** (3.9 MB as `.tar.gz`) |
| Food bundles, for scale (§1) | 8.2 MB | 13.6 MB | 21.8 MB |
| `index.json` | | | 119 KB (was 63 KB) |

One `places/` bundle: median 0.6 KB, 95 % under 42 KB, the largest 1.56 MB
(central Toronto). About 144 bytes per place raw — bus stops (61,268), post
boxes (23,802) and playgrounds (21,415) are the bulk and the smallest
records. So **the other kinds are 2.2× the food layer's bytes, and the
gazetteer another half of it**: before this, layer + graph was 61 MB in
6,190 files; now it is **122 MB in 10,880 files** (21.8 food + 47.8 other
places + 11.7 names + 40.3 graph). Over a host that compresses, the JSON
part travels as about 19 MB instead of 81.

*(The same bake found 1,772 more food places in Ontario than the bake of
2026-11-15 — all of them places mapped as buildings, e.g. supermarkets; none
went missing, Saxony is identical at 18,765. Four food tiles are new; the
graph of §1a was not re-baked for them, so minutes there are estimates until
it is.)*

**The Android app** carries all of it (`android/build.gradle.kts` bundles
`bake/out`): the debug APK went from **70.4 MB to 90.2 MB** (+19.8 MB). Decided: keep
it bundled — it is what makes "pharmacy", "Bahnhof" or "Dresden
Hauptbahnhof" work with no connection in the baked regions, and there is no
hosted layer yet to load it from. When the layer is hosted (§4), the lighter
build is: bake the bundled copy with `--no-streets` (−9.8 MB raw) or
`--food-only` plus the hosted address as the default (§5); other kinds are
then asked of the hosted layer, and of live servers where that is out of
reach.

Scaling the rule of thumb: Germany whole ≈ 120 MB food + 310 MB other
places + 75 MB names + 250 MB graph (**to verify** by baking it) — well
past one GitHub Pages site; a country at a time, or object storage (§3).
A bake takes longer now: Saxony about 7 minutes, Ontario about 25 (it
reads every way for the street names and weighs every tagged thing against
160 kinds).

**What the host must do for the graph**: nothing new. Same https and CORS
rule as the JSON; `.bin` may be served as `application/octet-stream`; a
host that compresses or decompresses on the way is harmless (the app looks
at the first two bytes). GitHub Pages' limits (§3) are reached sooner: the
graph adds about twice the files and twice the bytes of the food layer.

**How the app finds it** (`web/src/main.js` `setFoodLayer`,
`web/src/foodlayer.js`, `web/src/overpass.js`):

- The base address is Settings → **Food layer address** (`prefs.foodLayerUrl`).
  Empty means `./food/` beside the app. The Android build puts `bake/out`
  into the APK (`android/build.gradle.kts`, `assets.srcDirs(… "../bake/out")`),
  so on the phone `./food/` is whatever was baked on the build machine that
  day. On a web host `./food/` is a folder next to `index.html`, if you put
  one there.
- **One layer at a time.** A Settings address *replaces* the bundled layer;
  they are not combined. So a hosted layer must contain every region you
  want, Saxony and Ontario included.
- On start the app fetches `<base>/index.json` with `cache: 'no-cache'`.
  For each map tile in view it asks `covers()`: inside a baked boundary and
  a bundle exists → fetch `<base>/12/<x>/<y>.json`; inside but none → empty,
  nobody is asked; outside → Overpass as before.
- Bundles are cut into z14 tiles and kept in the browser's IndexedDB,
  **valid while `index.baked` is unchanged**. A new bake date refreshes
  them. The service worker (`web/sw.js`) caches only same-origin files and
  MapLibre; a layer on another address is network-only, then IndexedDB.
- A missing bundle (404) is read as "no places", not an error.

**What the host must do.** Serve static files over **https** (the phone app
runs on the private origin `https://appassets.androidplatform.net`, the web
app on its own https origin; a plain http layer is blocked as mixed
content). Send **`Access-Control-Allow-Origin: *`** (or those origins)
whenever the layer is not on the app's own origin. Plain GETs only: no
range requests, no custom headers, no preflight. Compression (gzip or
brotli) matters, five-fold. Return 404 for files that do not exist.

---

## 2. Baking a region

All commands from `eumaps/`. Python only; no node.

1. **Once:** the baker's environment (already present on this machine in
   `bake/.venv`).

       python3 -m venv bake/.venv
       bake/.venv/bin/pip install osmium timezonefinder

2. **Download the extract and its boundary** into `bake/extracts/` from
   Geofabrik (a bulk download site meant for this; one download per region
   per month is ordinary use). Both files, same base name:

       cd bake/extracts
       curl -LO https://download.geofabrik.de/europe/germany/berlin-latest.osm.pbf
       curl -LO https://download.geofabrik.de/europe/germany/berlin.poly
       cd ../..

   Without the `.poly` the bake still works but coverage at the region's
   edge is approximate, and it is all-or-nothing: one missing `.poly` makes
   the whole index fall back to the coarse mask.

3. **Bake every region together, every time.** `index.json` is written
   from this run only. Baking Berlin alone into the same folder would leave
   Saxony's bundles on disk but drop them from the index, and the app would
   stop using them.

       rm -rf bake/out/food
       bake/.venv/bin/python bake/bake.py --graph \
           bake/extracts/sachsen-latest.osm.pbf \
           bake/extracts/ontario-latest.osm.pbf \
           bake/extracts/berlin-latest.osm.pbf \
           -o bake/out

   `--graph` also bakes the walk/bike street network (§1a) — a second read
   of the extracts; leave it off for places only. The graph alone, for a
   food layer already baked: `bake/.venv/bin/python bake/bake_graph.py
   <the same extracts> -o bake/out`. It needs numpy (`pip install numpy`;
   already in `bake/.venv`).

   Saxony took 65 s. For a large extract (a whole country) add
   `--idx sparse_file_array,/tmp/eumaps-nodes.idx` so node positions go to a
   file instead of memory (the script's own advice). Overlapping extracts
   are fine: a place in two extracts is written once. Do not run it beside
   a Gradle build; both are memory-heavy.

4. **Check the result.**

       python3 -c "import json;i=json.load(open('bake/out/food/index.json'));print(i['baked'],i['extracts'],i['places'],len(i['tiles']),'polys' in i)"
       du -sh bake/out/food
       find bake/out/food -name '*.json' -size +20M      # must print nothing (see §3)
       tests/harness.sh start 'web/index.html#v=52.52,13.405,15'   # the real app on the new bake, headless

5. **Keep the extracts' names stable.** The name in `extracts` comes from
   the file name (`berlin-latest.osm.pbf` → `berlin`).

The phone app built after this carries the new bake as `./food/`
automatically; hosting (below) is what makes it reach a phone without a
rebuild, and reach the web app at all.

---

## 3. Where to host it

| | GitHub Pages | GitHub Releases | Cloudflare Pages | Object storage (Cloudflare R2, or any S3-like bucket / plain web server) |
|---|---|---|---|---|
| Fits the layer as it is (many small files, fetched one by one) | yes | **no**: a release holds a few large files; the layer would have to be one archive, and the app has no unpacking | yes | yes |
| https | yes, on `<user>.github.io` and on a custom domain | yes | yes | yes |
| CORS for a browser `fetch` | sends `Access-Control-Allow-Origin: *` (**to verify**) | **problem**: the download address redirects to a storage host that sends no CORS header, so `fetch` from a web page fails (**to verify**; long-standing behaviour) | none by default; add a `_headers` file | none by default; set a CORS rule on the bucket |
| Compression | automatic | no | automatic | R2: depends on how it is served (**to verify**); a web server: your config |
| Limits (**all to verify**) | site at most 1 GB; a file over 100 MB is refused by git; 100 GB/month traffic as a soft limit; a publish must finish in 10 minutes; free plan needs a **public** repository | 2 GB per file, no stated total or traffic limit | 20,000 files per site on the free plan, 25 MB per file; no traffic limit | R2 free: 10 GB stored, no traffic charge |
| Updating | `git push` | `gh release upload` | needs wrangler (node), or a git-connected build | a sync tool, or wrangler |
| Cost | free | free | free | free at this size |
| History | every re-bake adds to the repository unless the branch is replaced each time (§4 does that) | each release kept | none | none |

**How far each goes.** Today's layer is 21 MB in 1,886 files. Germany whole
would be about 120 MB / 8,000 files: still comfortable on GitHub Pages.
Around eight to ten countries the 1 GB site limit comes into view, and
Cloudflare Pages' 20,000-file limit is reached sooner than that (two or
three countries). Traffic is no concern anywhere: a session downloads a few
hundred kilobytes.

**Recommendation.** Host the layer on **GitHub Pages, from its own small
public repository**, with the published branch replaced on every bake so
history never accumulates. It needs nothing but `git` and `gh`, both on
this machine; it is https with open CORS; and the data is OpenStreetMap's,
so a public repository gives nothing away. Keep it out of the eumeter
repository: Pages on a free account requires a public repository, and the
layer's churn does not belong in the code's history.

Use **Releases only as the archive**: attach the 4 MB `food.tar.gz` of each
bake to a dated release, so any earlier bake can be restored. Not as the
live layer.

Move to **R2 (or any bucket)** when the layer passes roughly 700 MB or the
bake is to be published by a script without git. The layer's shape does not
change; only the address in §5 does.

Not recommended: `raw.githubusercontent.com` addresses (wrong content type,
rate-limited, not meant for serving) and third-party mirrors of GitHub
files (another party in the path).

---

## 4. Putting it on GitHub Pages

Names used below: account `jimbonesgit`, repository `eumaps-layer`, giving the
address `https://jimbonesgit.github.io/eumaps-layer/food/`. Change to taste.

**Layout of the published branch** (`gh-pages`):

    .nojekyll                 tells Pages to serve the files as they are
    README.md                 "OpenStreetMap food places for eumaps. © OpenStreetMap contributors, ODbL."
    food/index.json
    food/12/<x>/<y>.json

The README line is not decoration: the data is under the Open Database
Licence, and a public copy must say where it is from.

**Once:**

    gh repo create jimbonesgit/eumaps-layer --public --description "eumaps food layer (OpenStreetMap, ODbL)"

**Every bake** (from `eumaps/`, after §2). This builds a one-commit branch
from the fresh bake and replaces the published one:

    rm -rf /tmp/eumaps-layer && mkdir /tmp/eumaps-layer
    cp -r bake/out/food /tmp/eumaps-layer/food
    touch /tmp/eumaps-layer/.nojekyll
    printf 'OpenStreetMap food places for eumaps.\n\n(c) OpenStreetMap contributors, Open Database Licence (ODbL).\n' > /tmp/eumaps-layer/README.md
    cd /tmp/eumaps-layer
    git init -q -b gh-pages
    git add -A
    git commit -q -m "bake $(python3 -c "import json;print(json.load(open('food/index.json'))['baked'])")"
    git push --force https://github.com/jimbonesgit/eumaps-layer.git gh-pages

**Once, after the first push:** turn Pages on for that branch. In the
browser: repository → Settings → Pages → Source "Deploy from a branch" →
`gh-pages`, folder `/`. Or:

    gh api -X POST repos/jimbonesgit/eumaps-layer/pages -f 'source[branch]=gh-pages' -f 'source[path]=/'

(**to verify**: the exact form of that call; the Settings page always works.)

**Check it** (one request each; it is your own site):

    curl -sI https://jimbonesgit.github.io/eumaps-layer/food/index.json | grep -i -E 'HTTP|access-control|content-type|content-encoding'
    curl -s --compressed https://jimbonesgit.github.io/eumaps-layer/food/index.json | head -c 200

Expect `200`, `access-control-allow-origin: *`, `application/json`. If the
CORS header is absent, the phone app cannot use this host and the choice
falls to a bucket with a CORS rule.

**Archive the bake** (optional, recommended):

    tar -C bake/out -czf /tmp/food-$(date +%F).tar.gz food
    gh release create bake-$(date +%F) /tmp/food-$(date +%F).tar.gz --repo jimbonesgit/eumaps-layer --title "bake $(date +%F)" --notes "extracts: sachsen, ontario, …"

**A custom domain** (optional): Settings → Pages → Custom domain, plus a
CNAME record at the domain's DNS pointing to `jimbonesgit.github.io`; https is
issued automatically (**to verify**). Worth doing before many people have
the address typed into Settings, because the address then survives a later
move to another host.

---

## 5. Pointing eumaps at it

**No code change (works today).** In eumaps: tap the mark → Settings →
**Food layer address** → `https://jimbonesgit.github.io/eumaps-layer/food/`. The
setting is per device and per browser. Settings then reads "Places here
come from the food layer baked …".

**As the default (built 2026-11-21: "bundled first, hosted when newer").** With the
address empty, `setFoodLayer()` gives `FoodLayer` two bases: the bundled `./food/`
and `HOSTED_LAYER` (`web/src/foodlayer.js`, =
`https://jimbonesgit.github.io/eumaps-layer/food/` — never the private `the private account`). Both
`index.json` are read at start (the hosted one waited for at most 6 s); the one with
the later `baked` date is used, the bundled one on a tie or when the host does not
answer. An address typed in Settings is the layer alone, as before. The two ways
that were weighed:

- *Hosted first:* replace `'./food/'` with the hosted address. The APK then
  no longer needs to carry the bake (drop `"../bake/out"` from
  `android/build.gradle.kts`, about 21 MB smaller), but a phone with no
  connection has no places beyond what IndexedDB already holds.
- *Bundled first, hosted when reachable (better on a phone):* try the
  hosted `index.json`; if it does not answer, or its `baked` is not newer
  than the bundled one, use `./food/`. This needs `FoodLayer` to accept two
  bases; a few lines in `foodlayer.js`.

Either way: bump `VERSION` in `web/sw.js` (the file says so), keep
`tests/layer.test.html` green, and note the choice in `docs/DECISIONS.md`.

**If the web app itself goes on the same Pages site** (DECISIONS.md lists
"choose the public host for `web/`" as open): copy `web/` to the branch
root beside `food/`. Then `./food/` is the hosted layer with no setting at
all, same-origin, no CORS involved, and the service worker keeps fetched
bundles for offline use. The phone app would still need the address as
above.

---

## 6. Updates, versions, new regions

- **How the app learns of a new region or a newer bake:** `index.json`. It
  is fetched fresh at every start; its `tiles` and `polys` say what is
  covered, and a changed `baked` date invalidates cached tiles. Nothing
  else has to be told. A new region is: bake all regions together (§2),
  push (§4).
- **Delay:** GitHub Pages lets browsers reuse a file for about 10 minutes
  (**to verify**) and takes a minute or two to publish.
- **Two bakes on one day carry the same `baked` date**, so devices that
  already cached tiles from the first keep them. If a same-day re-bake
  matters, wait a day or clear the app's cache in Settings.
- **Rhythm:** monthly, as README says. The app warns on its own once a bake
  is over 60 days old ("Places as of … — newer openings may be missing").
- **Rolling back:** unpack an archived `food.tar.gz` and push it; its older
  `baked` date still differs from the current one, so devices refresh.
- **Growth limit of the single index:** `index.json` lists every bundle
  (about 33 bytes each raw, plus the timezone table). At Germany's size it
  is about 270 KB raw, some 60 KB compressed, downloaded each start: fine.
  At a continent's size it is megabytes. Before that, the format needs a
  second level — a small top index of regions (`{name, bbox, baked,
  base}`), each region with its own folder and index, loaded only when the
  map is inside its box. That is a `format: 2` change in `bake.py` and
  `foodlayer.js`; it also allows baking one region without re-reading the
  others. Not needed for the first dozen regions.

---

## 6a. Timetables (per city, on demand — 2026-11-19)

City transit timetables are **not** part of the food layer and never ride in the APK
(`docs/TRANSIT_PLAN.md` › Per city, on demand). They are a separate small folder, the SHELF,
written by `bake/bake_transit.py` into `bake/timetables/transit/`:

    transit/catalogue.json            the list a phone reads when a person opens the picker
    transit/<id>-<version>.bin        one file per city (Leipzig 0.6 MB, Paris 2.2 MB)

**Publish it beside the web app's static files**, on the same Pages site as the layer (§4):

    cp -r bake/timetables/transit /tmp/eumaps-layer/transit      # in the "every bake" step, before git add

giving `https://jimbonesgit.github.io/eumaps-layer/transit/catalogue.json` — the address built into the
app (`TIMETABLES.catalogue` in `web/src/transit/shelf.js`; Settings › Timetables address replaces
it per device). Change the constant if the host differs. Pages answers with open CORS (to verify,
§4), which the phone's download needs.

- **Re-bake a city when its window runs out** (the catalogue's `end`; IDFM's Paris feed covers
  about four weeks, MDV's Leipzig a year) and push. Nobody's phone fetches it by itself: a city's
  row says "Ends …  — Refresh" in its last week, and only the person who switched "Keep up to
  date" on for that city gets it at start (at most once a day).
- **File names change with every bake** (the version is the file's hash), so the 10-minute cache
  of a host never serves an old file under a new list. Publish the whole folder at once; a phone
  that read the old list just before gets "could not be downloaded" and tries again.
- **Traffic**: one download per person per city per refresh — a few MB, only for people who want
  that city.
- **Credits**: each city carries its feed's licence in the catalogue and shows it on its row and
  under every journey. Add to the published README: "Public-transport timetables for eumaps,
  baked from the operators' GTFS feeds; licences per city in transit/catalogue.json."
- **The page itself** (if `web/` is published there too) names eumaps' contact: Settings ›
  Transit shows `TRANSITOUS_CONTACT` from `web/src/route.js` (set 2026-11-20) — Transitous
  identifies browser clients by the page they come from.
- **Live feeds (optional, 2026-11-21).** A city baked with `--rt-trip-updates URL` and/or
  `--rt-alerts URL` (each repeatable, for a city whose feeds are split by line group or mode),
  `--rt-feed URL` (one feed carrying both: listed under both, fetched once), `--rt-header "NAME:
  value"` and `--rt-source "name|url|licence"` carries, in its catalogue entry and in its file,
  `realtime: { tripUpdates, alerts, source, headers? }` — each kind one address (a string, as
  before) or a list when there are several — GTFS-Realtime feeds published by the city's own
  operator, **not** hosted here. `headers` holds only names from a closed list (`ET-Client-Name`
  today; the same list in `bake_transit.py`, `realtime.js` and `MainActivity.kt`) and never a key:
  the catalogue is public. The phone downloads them itself
  (`web/src/transit/realtime.js`): only while a journey, a stop's departures or a followed
  route is open, at most once a minute per feed, nothing about the person sent, a failing feed
  left alone 2 → 30 min. The file then also carries `trKey` (FNV-1a 32 of each GTFS `trip_id`)
  and `meta.strings.stopIds / stationIds / routeIds`, so the feed's ids find our trips, stops
  and routes; a city without feeds is baked exactly as before. Rules: `https://` only (the
  baker refuses anything else), no key in the address, the feeds from the same operator (same
  ids) as the GTFS baked — re-bake when the operator renumbers trips. A relative address is
  read beside `catalogue.json` (the tests use that). The Android app fetches exactly the kept
  cities' feed addresses for the page (an operator seldom sends CORS headers); the web build can
  read only feeds that send `Access-Control-Allow-Origin`. Settings › Transit › "Live times
  from a city's own feed" (on) switches all of it off.
- **Which feeds a phone may fetch itself (researched 2026-11-21 from the publishers' pages;
  every row, with sources, in `bake/feeds/catalogue_sources.json`).** `bake/fetch_and_bake.py`
  bakes live feeds in only for rows whose status is `ready`. Not usable from phones as things stand:
  - **Terms forbid it.** *New York (MTA)*: "MTA prohibits the development of an app that would
    make the data available to others directly from MTA's server(s)". The data must be served
    from a non-MTA server, so it needs our own relay. *Köln/Bonn (VRS)*: the usage agreement
    forbids passing the credentials to third parties and forbids redistribution (§4(4), §7(1)).
  - **A personal key, and quotas sized for one server, not for every phone.**
    - Switzerland (opentransportdata.swiss, 2 requests/min per key).
    - Ireland (NTA, 1 call/min per token, non-transferable).
    - Sweden (Trafiklab, monthly quota).
    - Sydney (TfNSW, 5/s and 60,000/day).
    - Melbourne (24 per 60 s).
    - Bay Area 511 (60/hour).
    - Chicago (CTA, Metra), LA Metro, Montreal, Vancouver, Auckland, Budapest, De Lijn,
      SNCB, Waltti, Stuttgart (VVS), Delhi, UK BODS.

    A key in the address would also be published in `catalogue.json`. All of these would need a
    relay that holds the key and caches the feed, like `worker/` does for Google. That relay is
    not built.
  - **Licence limits, not fetch limits.** *Turin (GTT)* is non-commercial only. eumaps is
    non-commercial today; if that changes, GTT must come off.
  - **Courtesy the operators ask for (sent since 2026-11-21 by the Android app's `realtimeFeed`).**
    - Every feed request: User-Agent `eumaps/<version> (+https://jimbonesgit.github.io/eumaps-layer/)`
      — the app and its page, no person, no email. OVapi (Netherlands) and ZDiTM (Szczecin) ask for
      an identifying User-Agent. gzip is asked for by Android's HTTP client by itself.
    - Entur (Norway): `ET-Client-Name: jimbonesgit-eumaps` (its `<company>-<application>` form),
      from the city's `realtime.headers`; `bake_transit.py` adds it for `api.entur.io` feeds.
    - OVapi's `If-Modified-Since` applies to polling more than once a minute, which eumaps never
      does. Its feeds are about 3.7 MB a minute (trip updates and train updates now both read).
    - The web build cannot set a User-Agent (its page identifies it) and sends the catalogue's
      headers itself, which needs the operator's CORS to allow them (unverified for Entur).
  - **One nationwide feed for all of Germany** (gtfs.de, `realtime-free.pb`, CC BY-SA 4.0, beta).
    Nothing forbids phones from fetching it, but its size is undocumented and every phone would
    download the whole of Germany each minute. It carries trip updates AND alerts: the catalogue
    lists it under both, so it is fetched once and both are read. Measure it once in a browser, and write to
    info@gtfs.de, before publishing more than one trial city with it.
  - **French cities through `proxy.transport.data.gouv.fr`** are the best case. The national
    access point caches each feed so that "the producer sees a single request regardless of
    reuse volume".
- **The catalogue is read by itself** (since 2026-11-20): at most once a day per device while
  eumaps knows where the person is, to find the city they are in, and that city's file is then
  downloaded. Size the host for every user's local city, not only for taps (the files are small;
  no position is sent — only the two GETs).

---

## 7. The Google side

README's order stands: coverage first, Google after. This section is what
to prepare so that step is short when its turn comes.

### 7.1 What is wanted from Google, exactly

One API: **Places API (New)**. Nothing else is enabled. The calls and
fields, as `worker/src/index.js` has them:

| Call | Field mask (exact) | Billing tier | What eumaps uses it for | What OSM lacks |
|---|---|---|---|---|
| Text Search | `places.id,nextPageToken` | Essentials, IDs only | "Google's opinion": the rank of places for the typed search, within the map view; up to 3 pages of 20 | any review-aware ranking |
| Place Details | `id,location,types,formattedAddress` | Essentials | matching a Google id to an OSM place within 40 m of compatible kind | — (matching only) |
| Place Details | `id,displayName,businessStatus,primaryType,googleMapsUri` | Pro | places Google has and OSM does not; **closed for good** (hides the place) | closure, and freshness of new openings |
| Place Details | `id,rating,userRatingCount,currentOpeningHours,priceLevel,websiteUri` | Enterprise | rating and count on rows scrolled into view; Google's hours override OSM's; price | ratings, price level, hours where OSM has none |

Never requested: reviews, photos, atmosphere fields. Reviews are read in
Google Maps through the hand-off link, which needs no key.

One field from a higher tier bills the whole call at that tier, which is
why the masks are fixed in the Worker and never mixed. `eumaps/CLAUDE.md`
requires re-checking the pricing page and the field-to-tier table before
any change to them; they were last checked 2026-10-29.

### 7.2 Google Cloud console, step by step

Menu names move; the steps do not (**to verify** the exact labels).

1. console.cloud.google.com → **new project**, e.g. `eumaps`.
2. **Billing**: link a billing account (a card). Required even for free
   use. If the billing address is in the European Economic Area, Google's
   EEA terms for Maps Platform apply instead of the general ones
   (**to verify** which you are shown; read the one you accept).
3. APIs & Services → Library → **Places API (New)** → Enable. Not the old
   "Places API".
4. APIs & Services → Credentials → Create credentials → **API key**.
5. Edit the key:
   - **API restrictions** → Restrict key → only *Places API (New)*.
   - **Application restrictions** → None. A Cloudflare Worker has no fixed
     address to restrict to, and a website restriction does not apply to a
     server. The API restriction, the quotas and the Worker's group key are
     the fences.
6. **Quotas** (APIs & Services → Places API (New) → Quotas): the second
   fence, behind the Worker's caps. Console quotas are **per method per
   day, not per billing tier** (**to verify**), so they cannot tell an
   Essentials detail call from an Enterprise one. Suggested:
   - Text Search requests per day: **3,000** (same as the Worker's cap).
   - Place Details (Get Place) requests per day: **430**. That is the
     Worker's monthly total (8,000 + 4,000 + 800) spread over 30 days.
   Be clear about what this does and does not protect: if the Worker's caps
   failed *and* every detail call were Enterprise, 430 a day is about
   12,900 a month against 1,000 free. The quota bounds the damage; it does
   not make it zero. The Worker's own caps are the real limit.
7. **Budget** (Billing → Budgets & alerts): a budget of 1 in your currency
   with alerts at 50 % and 100 % to your email. An alert only tells you; it
   does not stop spending (**to verify**).
8. Copy the key once, straight into the Worker's secret (7.3). Do not paste
   it into a file in this repository, a chat, or eumaps' Settings.

### 7.3 Where the key goes, and what the proxy does

The key lives in exactly one place: the Cloudflare Worker's secret
`GOOGLE_API_KEY`. Never in `web/`, never in the APK, never committed
(`worker/.dev.vars` is for local runs only and is not to be committed).

Setup is the five commands at the top of `worker/wrangler.toml`. It needs
node and wrangler, which the dev machine deliberately lacks; use another
machine, or create the Worker in Cloudflare's dashboard by pasting
`worker/src/index.js`, adding a KV namespace bound as `EUMAPS`, and setting
the secrets and the `[vars]` values there (**to verify** that the dashboard
route covers all of it).

    wrangler kv namespace create EUMAPS      # paste the id into wrangler.toml
    wrangler secret put GOOGLE_API_KEY
    wrangler secret put GROUP_KEY            # any long random string
    wrangler deploy

What the proxy already does (`worker/src/index.js`): holds the key; refuses
any call without the group key (`X-Eumaps-Key`); counts every Google call
per tier and refuses beyond the caps in `wrangler.toml` (3,000 searches a
day; 8,000 / 4,000 / 800 detail calls a month, each under the free
allowance) with a plain "cap reached"; keeps Google's answers in KV so the
group pays once; keeps the OSM ↔ Google id links.

Then set `ALLOWED_ORIGINS` in `wrangler.toml` from `"*"` to the real ones:

    ALLOWED_ORIGINS = "https://appassets.androidplatform.net,https://jimbonesgit.github.io"

and in eumaps → Settings → "Google, through a group proxy": the Worker's
address and the group key. Settings shows the month's use per tier.

### 7.4 Expected cost

Free monthly allowance per tier, as recorded in SPEC.md and wrangler.toml
(checked 2026-10-29; **to verify** again on the day): IDs-only Text Search
unlimited; Details Essentials 10,000; Pro 5,000; Enterprise 1,000. Beyond
the allowance, roughly 5 / 17 / 20 US dollars per thousand (**to verify**).

At a handful of people the caps keep every tier inside its allowance, so
the expected bill is **zero**. The tier that runs out first is Enterprise
(ratings): 800 a month is about 27 newly seen places a day across the whole
group; after that rows simply show no rating until the month turns. Raising
that cap is the only thing here that would cost money: about 20 dollars per
extra thousand.

Cloudflare: Workers and KV free plans allow 100,000 requests and 1,000 KV
writes a day (**to verify**). The usage counter writes to KV on every
Google call, so about 1,000 Google calls a day is the practical ceiling
there too; well above the caps.

### 7.5 What Google's terms allow to be kept — the limit on "pulling it in"

From Google Maps Platform's terms and the Places API policies as generally
understood; **all to verify** against the text you accept in 7.2.

| Data | May it be stored? |
|---|---|
| **Place IDs** | Yes, indefinitely. Google suggests refreshing ones older than a year (free with the IDs-only details call) |
| **Latitude / longitude** | Cached for up to 30 consecutive days, then deleted or refreshed |
| **Everything else** (names, addresses, types, status, ratings, hours, price, website) | Not to be pre-fetched, stored or cached beyond brief, ordinary caching; never built into a dataset |

What follows for eumaps:

1. **Google data cannot go into the baked layer.** The layer is a
   published, permanent dataset; only place IDs could lawfully sit in it.
   Ratings, hours, closure and Google-only places must keep coming live
   through the proxy. "Pulling Google info" therefore means *setting up the
   live path* (7.2–7.3), not harvesting into the bake.
2. **The id link may be kept, and is the valuable part.** OSM place ↔
   Google place id is what makes "Open in Google Maps" land on the exact
   place for free. The Worker stores these for good, which is allowed.
   Whether to publish them inside the public layer is a separate choice;
   keeping them in the proxy's private store is the safe default.
3. **The Worker's cache lifetimes are longer than the terms as stated
   above.** `ttlDays`: Essentials 180 (this tier includes `location`), Pro
   60, Enterprise 30. SPEC.md already notes that Google content
   "technically may not be cached long-term". Before the key is used in
   earnest, decide: bring `location` to 30 days or less and the other
   fields to a short lifetime, or accept the gap knowingly for a private
   group. The first costs more Essentials calls (still within 10,000).
4. **Google content beside a non-Google map.** The general terms forbid
   showing Places content on or next to a map that is not Google's. eumaps
   draws Google-only places as pins on an OpenStreetMap-based map and shows
   ratings in the list beside it. Whether the terms you accept (general or
   EEA, and the current Places API (New) policies) still say this decides
   whether Google-only pins may appear on the map or only in the list with
   a link out. **To verify before deploying; this is the one point that
   could change the design.**
5. **No feeding it back.** Nothing learned from Google may be added to
   OpenStreetMap or used to correct the bake.
6. **Attribution.** Where Google data shows, say it is Google's (the list
   already tags evidence "Google"); the required wording and logo rules are
   in the same policies.

### 7.6 Checklist for the Google step

- [ ] Terms read; point 4 of 7.5 settled.
- [ ] Project created, billing linked, **Places API (New)** enabled, nothing else.
- [ ] Key restricted to that API; per-day quotas set; budget alert set.
- [ ] Pricing page and field-to-tier table re-checked against `SKUS` in `worker/src/index.js`.
- [ ] Cache lifetimes in the Worker decided (7.5 point 3).
- [ ] Worker deployed with `GOOGLE_API_KEY`, `GROUP_KEY`, KV bound; `ALLOWED_ORIGINS` narrowed.
- [ ] Proxy address and group key entered in eumaps Settings; usage line shows zeros.
- [ ] One search in a known city: "Google rank" sort appears; Settings shows the counts moved.
