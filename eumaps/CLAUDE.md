# CLAUDE.md — eumaps

Read `SPEC.md` first — it is the source of truth for this project. It was
written from a planning conversation. **As of 2026-10-29 phases 0–3 are
built and phase 4 is built behind a switch**; `README.md` says what runs and
what has not been exercised yet. `docs/DECISIONS.md` records the choices made
where the spec left them open.

## How to work here

- eumaps is part of the eu family (eumeter, eusync, euhome, eusafe). Lowercase name
  everywhere a person sees it. The family's warm dark theme (ui-core
  `Color.kt`), the brand gradient and the mark built from the dial's parts
  (`art/build_icon.py`). The family's UI rules apply: plain case looks plain,
  rich things behind one "More"; every shown text selectable; nothing scrolls
  off-screen; never label an absence; no unasked permissions — location only
  on tap, except "Record where I go" (opt-in, off by default, asked once; background
  location in the Android app only — docs/DECISIONS.md 2026-11-20).
- Travel-first: never hardcode a city, country, or language. Test with several
  places (e.g. Leipzig, Naples, Bangkok, Mexico City, Lima). The only fixture
  is Leipzig (`tests/fixtures/leipzig-overpass.json`); add others as they are
  captured.
- **No node on the dev machine.** The web app is a no-build static site (plain
  ES modules, MapLibre from unpkg pinned with integrity hashes). Keep it that
  way. Tests run in headless Chrome (`tests/run_browser_tests.sh`) and Python
  (`tests/validate_data.py`). Only deploying the Worker needs node/wrangler.
- **eumaps is an Android app at heart** (Jim, 2026-10-30). `android/`
  (Gradle `:eumaps`, from the repo root) bundles `web/` as its assets — ONE
  engine. Change the app in `web/`, never fork logic into Kotlin; Kotlin holds
  only phone things (location on tap, Back, links out, copy, restore,
  renderer recovery). The page learns it is in the app from the
  `eumaps-android/` user-agent marker (`IN_ANDROID_APP` in main.js).
  `install-phone.sh` builds and installs it with the other apps.
- Boolean search: commas separate terms, All/Any switch (`m=any`); one term
  must stay exactly the old search — tests pin that.
- Before writing any Google Places call, check the current pricing page and
  the field → SKU tier mapping in the Places API (New) docs. One field from a
  higher tier bills the whole request at that tier. The free vibe search must
  use field mask `places.id,nextPageToken` and nothing else. Verified
  2026-10-29: in **Text Search** `location`/`types` are Pro; in **Place
  Details** they are Essentials — which is why matching goes through Details.
- The Google API key lives only in the backend proxy (`worker/`). Never put it
  in frontend code or commit it. Use Worker secrets / `.dev.vars`.
- Every Google call goes through the proxy's usage counter and hard caps
  (`worker/wrangler.toml`).
- Reviews are never fetched via the API — always hand off to Google Maps links.
- Knowledge files live in `web/data/` (served with the app). They are data,
  not code. Keep schemas stable; `tests/validate_data.py` is the contract.
  When seeding, prefer breadth across world cuisines and native-script dish
  names. The graph is GEOGRAPHIC (Jim, 2026-10-30): continent → region →
  country → regional cuisine; follow the placement rules in README's
  knowledge section (most specific parent only, sideways-only neighbours, one
  cuisine per word, unambiguous name tokens, no guessed ISO codes). Dishes are split by region under `web/data/dishes/`, listed in
  `web/data/index.json`.
- Every search result must carry its evidence list with sources (OSM / Ours /
  Google); the UI depends on it.
- Respect the public Overpass servers (`docs/LIVE_DATA.md`): ONE request per
  explicit search (and, when it found too few answers, one more for the wider
  ring, after it: `reachFurther`); with nothing searched, ONE for ground this
  device has never held, from zoom 12 in, once the map has rested on it 1.5 s
  (`askRested`; Jim, 2026-12-29), never while it moves, never again for ground
  once held however old; typing asks nothing; one in flight, no parallel "hedging";
  cache by tile (zoom 14, 7 days, ≤36 tiles per request); fail-over only on
  failure with a doubling set-aside. All of it is the `LIVE` object in
  `web/src/overpass.js`. Never run anything from the dev machine against a
  public server (`tests/run_app_test.sh`, `tests/live.html`): the offline
  suites stub every answer.
- Getting there (`docs/ROUTING.md`): minutes come from the baked walk/bike
  graph where there is one (`bake/bake_graph.py` → `web/src/graph.js`, swept
  in a Web Worker), else they are estimates and must say "about". A routing
  or transit server is asked ONLY from a tap, once, after the ask that says
  what is sent to whom (`ensureConsent` in main.js) — never from a search,
  a pan or a timer. Everything about those servers is the `ROUTE` object in
  `web/src/route.js`. The place card stands in the list's place (Jim,
  2026-11-18) with its strip Route · Google Maps · Share · More and, since 2026-11-22, a second line under it, Call · Website · Save (ghosted where the place has none; Jim to confirm the second line); the rest of
  routing lives in its details. Transit: `docs/TRANSIT_PLAN.md` (plan, › Built, › Per city, on demand) — baked
  city timetables (`bake/bake_transit.py` → the shelf `bake/timetables/transit/` = versioned
  `<id>-<hash>.bin` + `catalogue.json`; RAPTOR in a worker; feeds in the gitignored
  `data/gtfs-src/`, downloaded by Jim by hand or by his running `bake/fetch_and_bake.py` — never by an agent; which city's feeds may be used, with sources: `bake/feeds/catalogue_sources.json`). **Per city, on demand, never
  bundled** (Jim, 2026-11-19): Jim publishes the shelf beside the web app (HOSTING.md §6a); a
  person opens Settings › Transit › "Timetables for a city" (only then is the catalogue read), taps
  "Get <city> timetable · N MB", the file is checked (size + SHA-256) before it replaces the old
  copy, kept in Cache Storage, removable (`web/src/transit/shelf.js`). **The city the person is IN
  comes by itself** (Jim, 2026-11-20; TRANSIT_PLAN.md › The city you are in): with a known position
  (after their tap) the catalogue is read at most daily and that one city downloaded, not kept —
  removed after `TIMETABLES.awayDays` (14) days away unless "Keep on this device"; it refreshes
  itself in its last week while they are in it. Other cities: the row says "Ends 12 Dec — Refresh";
  "Keep up to date" per kept city is OFF by default. A journey must beat walking straight there
  (`neededGain`, `pointlessRideAt` in raptor.js); a drawn route stays on the map until its pill's ×. Never put a
  timetable under `bake/out` (it rides in the APK; the baker refuses). A city's OWN live feeds
  (GTFS-Realtime, `--rt-*` at bake time; `transit/realtime.js`, `gtfsrt.js`, `rtlive.js`) are read on
  the phone only while a journey / board / followed route is open, ≤ once a minute per feed, nothing sent;
  several feeds per kind (lists), a combined feed listed under both (fetched once), trips without trip_id
  matched by route + start + direction; the app's feed requests say who asks with User-Agent
  `eumaps/<version> (+https://jimbonesgit.github.io/eumaps-layer/)` and the catalogue's `headers` (closed
  list: `ET-Client-Name`) — never a key, never a person's name or email (docs/DECISIONS.md 2026-11-21);
  every live mark says live + its age, the rest says scheduled. Following a route (`web/src/nav.js`,
  Start on the route pill) uses only the location dot's fixes, never in the background. Live delays
  from a journey server ONLY behind the
  off-by-default switch (`liveServer`), sending stops, never the person; Transitous (open source,
  non-commercial — eumaps is both) identified by ONE constant, `TRANSITOUS_CONTACT` in `route.js`
  (the address Jim gave, 2026-11-20; Settings names it), sent as User-Agent by the Android app to that host only;
  tests `tests/test_bake_transit.py` (rewrites `tests/fixtures/transit/`), the "transit:" sections,
  `tests/transit.app.test.html`. Walk/bike tests: the made-up town of
  `tests/test_bake_graph.py` (run it with `bake/.venv/bin/python` after any
  change to the baker — it rewrites `tests/fixtures/route/`), the "routing"
  sections of the engine suite, and `tests/route.test.html`.
- Beyond food (`docs/KNOWLEDGE.md`, Jim 2026-11-17): eumaps also finds
  pharmacies, stations, museums, shops, and things ("batteries") — ONE
  engine, food first in every screen. The knowledge is data: `kinds.json`,
  `things.json`, `inferences.json`, `words/<lang>.json` (one file per
  language — 26; `countries.json`; `words/collisions.json`); a new word, thing,
  inference or language needs no code, and `bake/bake.py` reads the same
  `kinds.json` (a new kind needs a re-bake to be in a baked layer). Binding:
  a food search must not change — `tests/general.test.js` "food ranking is
  unchanged" compares against the engine without these files; a likely
  match (what a kind of place usually offers) is never shown as fact and is
  drawn weaker than a tagged one; other kinds are asked of a live server
  only on an explicit search, inside that search's one request, as that
  kind's tags (`buildQuery`) — typing sends nothing. A place by name:
  on the device the baked gazetteer (`names.js`), every country
  (`countryEntries`: names from the browser, places from
  `web/data/country_points.json`, `bake/bake_country_points.py`), the world's
  cities, towns and provinces (`worldEntries`: `web/data/world_places.json`,
  ~0.9 MB, written by `bake/bake_world_places.py` from Natural Earth 5.1.2 —
  public domain, credited under the map's ©; the two source files were downloaded
  once by hand, their URLs are in the script; names in en/de/fr/ja + the local
  one; Jim, 2026-11-23: "ship with a world list of cities so names work
  offline") and the regions/cities the map's loaded tiles name (`mapNameEntries`
  in main.js) — one place found in two of them is one row (`samePlace`: the
  gazetteer's, else the world list's, else the map's), ordered by fit then size,
  never by name; a city goes to where its places begin and is searched there, a
  province is fitted whole (docs/ZOOM.md › Finding by name);
  else the place-name server (`ROUTE.services.names`) on its own tap after `ensureConsent` —
  never auto-complete (its policy forbids it).
- One colour per kind of place, everywhere and always (Jim, 2026-12-20;
  `markers.js` `kindColor`, docs/DECISIONS.md 2026-12-20): a search, a filter or a
  rank never changes it. Open or closed is the filling, rank is the size, the open
  card is a ring. A name typed never moves the map; Enter may, with a way back
  (`tests/findname.test.html`).
- Across languages (`docs/KNOWLEDGE.md` › Across languages, Jim 2026-11-17):
  tags are the core, words are per-language data; the code knows scripts
  (folding, cutting unspaced text), never a language — anything particular to
  one language goes in its words file. Words are matched in every loaded
  language; a word that means different things in two is settled by the
  phone's languages, then the place's, then English, and must be listed in
  `words/collisions.json`. A word you are not sure of goes in the file's
  `unsure` (not loaded), never into matching. The language typed never reaches
  a server. Tests: `tests/languages.test.js`, `tests/languages.test.html`.

- Zoom tiers (what is drawn, named, tappable and fetched at each zoom): `docs/ZOOM.md`. Map layers (`web/src/layers.js`: base maps, overlays, geography below zoom 10 — › Geography, › Layers there): overlays are drawn ONLY from the vector tiles already loaded; a layer that needs another request or host is Jim's decision (Satellite was his: EOX 2016 + NASA GIBS, `SATELLITE` in layers.js, docs/ZOOM.md › Satellite), and styles are read by what their layers draw, never by layer ID. In a row of chips only what searches or filters is a chip; what opens something is a "door" (`docs/DECISIONS.md`, 2026-11-22).
