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
- **How long it takes, on every row.** "6 min · 450 m", on foot or by bike
  (the pair in the list's header). In a baked region the minutes are
  *measured* along OpenStreetMap's streets and paths on the device — one
  sweep outward from where you are answers the whole list, nobody is asked;
  anywhere else they are an honest *estimate* ("about 6 min": the straight
  line × 1.3). **Within N min**, **Open on arrival** (the hours read at now +
  the minutes) and Nearest-by-minutes sit in the same header.
- **The way there.** A card's details start with *Getting there*: Walk · Bike
  (· Transit) each with its minutes — a tap draws the way on the map and
  lists its steps — and the same three ways handed to Google Maps. Where the
  device has no street network, a route, "Get exact minutes" (one request for
  the 25 places at the head of the list) or transit departures are asked of
  a server **only on that tap, only after the app has said what is sent to
  whom** (`docs/ROUTING.md`). A long press on the map marks any spot;
  "Minutes from here" measures the list from a hotel or a meeting point.
- **A search stays put.** Results are computed once per explicit search (a
  query, a chip, "Search this area", the location button) over a round area
  holding the view and a margin, reaching further once when it finds too little;
  moving, zooming or resizing the map never changes them — it only offers
  **Search this area**, which is strict (`web/src/area.js`).
- **Not only food.** Food is what eumaps is for and what leads every screen;
  beside it, it is a map that finds places. Kinds: `pharmacy`, `Apotheke`,
  `cash machine`, `Bahnhof`, `museum`, `bike shop`, `playground`, `hotel` —
  160 kinds in nine groups behind one **More kinds** (everyday needs first).
  **Things**: `batteries`, `sunscreen`, `stamps`, `somewhere to sit`,
  `charge my phone` → the kinds of place that plausibly have it, each row
  saying how surely and why ("Drugstore: usually sells sunscreen"), drawn
  weaker than a place whose tags state it, never listed as fact. **Names**:
  `Thomaskirche`, a street, a town. A place is listed under its local
  name, with the name in your language beside it when OpenStreetMap has one
  ("Thomaskirche · St. Thomas Church"; "東京駅 · Tokyo Station" where you
  cannot read the first). Sights and stations lead with the
  prominent ones; a pharmacy with the nearest. English and German to start;
  all of it data (`docs/KNOWLEDGE.md`), and a word nobody knows can be
  taught on the phone.
- **A place you are not looking at.** "Dresden Hauptbahnhof" from Leipzig, a
  town, a street: inside a baked region the gazetteer baked beside the
  places answers on the device ("Go there" moves the map; *Search this
  area* then searches there). Elsewhere nothing is asked by default: no
  place-name server is built in, and a quiet line says where one is
  switched on. Once a person has chosen one (Settings › Getting there —
  *Use OpenStreetMap's name search*, or an address of their own), **Search
  place names** asks it — on that tap only, after the ask that says what
  is sent (the words typed, nothing about where you are).
- **Zoom is a dimension** (`docs/ZOOM.md`). Places are dots and names up
  close, quiet points across a city, and gone from zoom 10 out: there the
  map is geography, and a tap on a city, region or country goes to it. On
  the map open places are named, drawn and tapped before closed ones.
- **A map by itself.** Any name the map draws can be tapped for the same
  card. A long press marks a spot: what is there (the street the map shows,
  the nearest known place, the town — from the device), its coordinates to
  copy or share, the way there. Places can be saved (the gear › Saved
  places) and measured from.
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
│   │                        getting there: graph (the baked street network, the sweep) · routeworker · route (estimates, servers) · travel
│   │                        by name: names (the baked gazetteer; the place-name server is route.js `names`)
│   ├── data/                the knowledge layer (data, not code — see below)
│   └── icons/
├── android/                 eumaps for Android: bundles web/ as its assets (Gradle module :eumaps)
├── worker/                  the Cloudflare Worker proxy (holds the Google key, caps, shared cache)
├── bake/                    bake.py (food layer, every other kind of place, the gazetteer) · bake_graph.py (walk/bike graph) from OpenStreetMap extracts · bake_countries.py (the country grid in web/data, from data already on the machine)
├── tests/                   validate_data.py (schemas) · engine.test.js + routing.test.js + general.test.js + languages.test.js (headless Chrome) · test_bake_graph.py
└── docs/                    decisions and notes · ZOOM.md (what the map shows, names and fetches at each zoom) · KNOWLEDGE.md (how to add a word, a thing, an inference, a language; how a native speaker reviews one)
```

## Run it

The web app is plain ES modules; any static server works:

    cd eumaps/web && python3 -m http.server 8080
    # then open http://localhost:8080/ — not the http://0.0.0.0:8080/ address
    # Python prints; Chrome refuses to load pages from 0.0.0.0

Zoom into a city (or tap the location button). Outside a baked food layer
places are asked of public Overpass servers: one request per search, one
server at a time, the status line saying exactly what a server did when it
does not answer (`docs/LIVE_DATA.md`). Gear › **Save this area for offline** holds a
searched area's places on the device for use with no connection.
Places and the location dot are map layers (not DOM markers). The bar between
map and list drags to size the map and taps to hide it (a pull down at the top
of the list does the same); the Filters and Settings sheets swipe down to
close. A tapped place comes up as a low card at the bottom (name; kind ·
distance · open or closed; Google Maps · Share · More) that the next tap
simply takes over; More or a pull up opens its details. Filter and sort sit in
the list's own header. On the map: north (while it is turned), my location,
and what the dots mean — the colour of each kind of place (the same in the list, the filters and a
search), then filling, size, rings and order (`web/src/markers.js` — the legend and the drawing read the
same numbers). The list is **Recommended** (what you searched, then open now,
then nearest — said in a few words under its header) or **Nearest**
(docs/DECISIONS.md 2026-11-21). The list covers a round area around
the middle of the view: the whole picture and 15% beyond its corners, at least 2.5 km.
With fewer than three good answers (none, beyond food) it reaches 1.8 times further,
once, up to 15 km. A place typed by its name is found beyond that too, and with a
letter or two wrong: Enter takes the map to it, with a way back; when there is none,
the list says so and offers to look further out.

### Tests

    python3 tests/validate_data.py        # knowledge files: shapes, ranges, every reference resolves; every language file's ids and script;
                                          #   words that mean different things in two languages (--words <file> checks one language file)
    tests/run_browser_tests.sh            # 929 engine tests in headless Chrome (needs google-chrome or chromium)
    bake/.venv/bin/python tests/test_bake_graph.py   # the graph baker on a made-up town; rewrites tests/fixtures/route/
    tests/harness.sh start 'web/index.html#v=51.34,12.375,15'   # the real app on the baked layer, headless
    CDP_PORT=9340 tests/cdp.py 'window.__eumaps.app.results.length'   # ask it anything; --shot out.png for a picture
    tests/harness.sh stop
    tests/battery.sh 43.6532,-79.3832,14 jerk momo 'banh mi' 'butter tart'   # a list of searches in one city: answers, first rows, chips
    tests/run_offline_app_test.sh         # UI test (115 checks) driving the real app on the Leipzig fixture with NO network:
                                          #   the bundled MapLibre, every outside host unresolvable (SHOW=1 prints each check)
    tests/run_offline_app_test.sh tests/livepath.test.html   # the LIVE path in the real app, every server answer scripted; requests counted over a long pan
    tests/run_offline_app_test.sh tests/route.test.html      # getting there in the real app: estimates, the ask, scripted routing and
                                                             #   transit servers, and the made-up town measured on the device (69 checks)
    tests/run_offline_app_test.sh tests/general.test.html    # beyond food in the real app: kinds, things, names, the place-name
                                                             #   server (opt-in) behind its ask, teaching a word, a marked spot (48 checks)
    tests/run_offline_app_test.sh tests/languages.test.html  # across languages in the real app: an English phone in Tokyo —
                                                             #   薬局 / Apotheke / farmacia / аптека, the sign word, readings (27 checks)
    tests/run_offline_app_test.sh tests/suggest.test.html    # the list while typing: only what is held, nothing asked; Enter asks once
    tests/run_offline_app_test.sh tests/whereami.test.html   # where you are: the last known place at once, then the finer one
    tests/run_offline_app_test.sh tests/findname.test.html   # a place by its name in the real app: just outside, misspelt, far, nowhere,
                                                             #   the way back, the list under a finger (34 checks)
    EUMAPS_OFFLINE_FOOD=1 tests/run_offline_app_test.sh tests/generalbaked.test.html   # the same on the baked layer (needs bake/out):
                                                             #   Leipzig, Dresden, Toronto, nobody asked (20 checks)
    tests/run_app_test.sh                 # the same page with the network on (MapLibre from unpkg, live map tiles) — not from the dev machine
    # tests/live.html?q=pizza&v=51.34,12.375,15.5 — the real app against live Overpass: by hand only, never automated

### The baked food layer (recommended)

Overpass's public servers rate-limit and hang; the app can instead load places
from a folder you bake once from OpenStreetMap extracts:

    python3 -m venv bake/.venv && bake/.venv/bin/pip install osmium timezonefinder
    curl -LO https://download.geofabrik.de/europe/germany/sachsen-latest.osm.pbf   # or a country
    curl -LO https://download.geofabrik.de/europe/germany/sachsen.poly                # its boundary: exact coverage at the edges
    bake/.venv/bin/python bake/bake.py sachsen-latest.osm.pbf -o bake/out
    # → bake/out/food/index.json + 12/<x>/<y>.json  (Saxony: 18,765 food places, 8 MB)
    #   + places/12/<x>/<y>.json (every other kind, web/data/kinds.json) + names/ (the gazetteer); --food-only for the food layer alone.
    #   Saxony takes about seven minutes; sizes in docs/HOSTING.md §1b.

Host `bake/out/food/` on any static server and put its address in eumaps →
Settings → "Food layer address", or leave it empty: the Android build carries
`bake/out` as `./food/` whenever it has been baked. Where the layer covers,
a whole district loads in one download and Overpass is never asked; outside
it, the live path answers (`docs/LIVE_DATA.md`). Re-bake monthly; `index.json` carries the date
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

Beyond food the same layer holds `kinds.json` (160 kinds of place),
`things.json` (82 things and needs → where they are to be had, with
strengths), `inferences.json` (what a kind of place usually has inside;
hours by kind) and `words/<lang>.json` — one file per language, 26 of them
in 11 scripts (36,821 words; English and German written with the engine, the
other 24 from the model's own knowledge on 2026-11-17 and **not yet read by
a native speaker**). A person types in their language anywhere ("Apotheke" in
Toronto, "farmacia" in Leipzig, "薬局" anywhere, mixed in one query); the
result names the kind in the phone's language and the word on the local sign
("Pharmacy · 薬局"); a word that means different things in two languages is
read by the phone's languages, then the place's, and shows the other reading
one tap away; `things.json` knows what differs by country (stamps at a tabac
in France, a konbini in Japan). The server is sent the same tags whatever was
typed. Their schema, how to add a word, a thing, an inference or a language,
and how a native speaker reviews a file, is `docs/KNOWLEDGE.md`.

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

## Where the map is

Whose words stand on the signs, what a kind of shop sells, what counts as
local food and which clock opening hours run on all depend on the country
(and region) of the searched area. It is found, in this order, by
`OverpassClient.areaCodes` (`web/src/region.js` has the parts):

1. **a baked layer's own record** — exact, country and region
   (`bake/bake.py --region sachsen=DE-SN:Saxony`; an existing bake takes it
   with `--stamp-regions`, no re-bake);
2. **the country grid in the app** — country only, right to about a
   kilometre of a border (`bake/bake_countries.py` builds it from the
   timezone boundaries in the baker's `timezonefinder`, © OpenStreetMap
   contributors, ODbL, and tzdata's `zone.tab`; it downloads nothing);
3. **the place-name service**, only if a person set one, left it on and
   agreed — for the region.

What each thing does with less:

| Reads the code | Country only (no region) | Nothing known (open sea, grid missing) |
|---|---|---|
| Sign words ("Pharmacy · Apotheke"), which language files are read early, how a word of two languages is settled | by country; a region with its own entry in `countries.json` (Québec, Ticino, Flanders) falls back to its country's languages | no sign word (never a wrong one); the phone's languages and English decide |
| What a kind of place sells there (`things.json` `where`) | unchanged — it goes by country | the general rule, without the country's exception |
| "local" on a result, the *Local food* filter, "→ local to …" | by country: Peruvian is local in Lima; a kitchen tied to one region is not marked | nothing is marked local; the filter keeps only `cuisine=regional` |
| Opening hours' clock | the baked layer's zone, else the country's when it has one clock, else the phone's | the phone's clock |
| The name of a kept area, the card's "local to" wording | the country's name (from the browser, in the reader's language) | the coordinates |
| Units | not from here — the phone's own setting | the same |

## Privacy, like the rest of the family

- The browser talks to: public Overpass servers (the list in Settings),
  OpenFreeMap tiles,
  unpkg (the pinned MapLibre library, with integrity hashes), and — only if
  you configure it — your own proxy. Nothing else by itself.
- **A search beyond food** sends an Overpass server the same thing a food
  search does — the searched rectangle — plus *which kinds of place* were
  asked for, as OpenStreetMap tags, or the words of a name search. Never
  the rest of what was typed, and only on an explicit search (Enter, a kind, "Search
  this area"): typing sends nothing. Inside a baked region nothing is sent
  at all.
- **Finding a place by name** tells nobody anything inside a baked region
  (the gazetteer is on the device). Elsewhere **nothing is sent as
  installed: no place-name server is built in** (opt-in, like transit). A
  person may choose one in Settings › Getting there — *Use OpenStreetMap's
  name search* (Nominatim, `nominatim.openstreetmap.org`, run by the
  OpenStreetMap Foundation; its conditions are stated beside the button) or
  any address of their own. Only then is *Search place names* offered; it
  sends the words you typed and your phone's language — not where you are,
  not where the map is — only on that tap, only after the ask, one request,
  the answer kept on the device.
- **Which country a searched area is in** is found on the device: a baked
  region names itself, and a small map of the world's countries
  (`web/data/country_grid.bin`, 369 kB) is part of the app. Nothing is sent
  for it. Only someone who has chosen a place-name server *and agreed to
  it* has that server asked one more thing: which *region* a searched area
  is in, where the device knows only the country — the middle of the area
  rounded to about 1 km, once per area (about 25 km), kept a year. The ask
  says so before the first request.
- **Saved places, words you taught, "what is here"** stay on the device.
- **Getting there** tells nobody anything where a street network is on the
  device (the baked regions) and for estimates. Elsewhere, three things can
  ask a server, each only on its own tap and only after an ask that names
  the server and what it is sent: *Get exact minutes* (your starting point to
  within ~55 m and the positions of up to 25 listed places → the routing
  server), a *route* (starting point and the place → the routing server),
  *Transit times* (starting point and the place → the transit server). The
  routing server is the OpenStreetMap community's (`routing.openstreetmap.de`,
  run by FOSSGIS) unless changed in Settings; there is **no** transit server
  until you set one. One yes per server, remembered, listed with "Withdraw"
  in Settings › Getting there; both kinds can be switched off there, and
  then nothing is sent. Answers are kept on the device and reused. Never in
  the background, never for the whole list by itself. The same list, as it
  stands on your device, is in the app: Settings › **What leaves this phone**.
- A Google Maps button (the place, or directions on foot / by bike / by
  transit) opens Google Maps; what happens there is Google's.
- Location is requested only when you tap the location button, never on load.
- Everything cached stays in your browser's IndexedDB; the shared cache in the
  proxy holds Google fields with timestamps and the OSM↔Google links.
