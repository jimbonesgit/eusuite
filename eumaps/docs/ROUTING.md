# eumaps — routing and navigation: what to build, from what

2026-11-17. §1–§9 are the document Jim decided from, as written that
morning: from knowledge, with no request to any service — **every statement
there about a third party's limits, coverage, size or licence is "to
verify"**, and figures marked ≈ were estimates. **The same evening stages
0, 1a, 1b, 1c and 2a were built**: §10 says what exists, §11 what was
measured, §12 what is verified against the services' documentation and what
has never met a live service, §13 how to bake. Jim's answers to §8 are in
`DECISIONS.md` (2026-11-17, evening).

Jim: "open data can work wonders already even without Google's proprietary
algorithms, especially for transit and walking and biking in well-covered
places."

---

## 1. What a food finder needs from routing

| # | Need | What it changes | Build | Verdict |
|---|---|---|---|---|
| 1 | **True travel time to every result** (foot / bike / transit), and ranking and filtering by it: "within 10 min walk", "reachable before it closes" | The list itself. Straight-line distance lies across rivers, railways, motorways, hills. "Open now" becomes "open when I get there" (`hours.js` already knows closing times) | M on foot/bike in baked regions; L for transit | **Most product for the build.** Nobody's food list does this well |
| 2 | Route line and steps to **one** chosen place | Trust in #1 ("why 14 min?"), and the last 300 m | S once #1's data exists; S–M through a hosted engine without it | Second |
| 3 | Transit **departures** ("leave in 6 min, tram 11") for one chosen place | Decides whether to go now | M (hosted journey API), per tap | Third; high value in cities, needs a network anyway |
| 4 | Turn-by-turn guidance (position following, rerouting, voice) | Little: the phone's navigation apps do it, and the place card already hands over | L, and never finished | Hand off; build at most a steps list |

The shape of need #1 matters more than any engine choice: it is **one origin
to many places within ~20 minutes**. That is a single shortest-path sweep
outward from the origin over a few square kilometres — not long-distance
routing. No speed-up technique (contraction hierarchies etc.), no server and
no time matrix API is required for it; a plain Dijkstra over a compact
pedestrian graph answers every result at once in milliseconds.

## 2. Building blocks — walking and cycling (OpenStreetMap data)

| Option | What it is | Where it can run | Gives | Region data (Saxony) | Offline | Licence | Fit with eumaps |
|---|---|---|---|---|---|---|---|
| **Own baked graph + sweep in the page** | `bake.py` also writes a walk/bike graph per z12 bundle; ~200 lines of JS run Dijkstra from the origin | on the device (web and Android alike), static host | times to all results, isochrone, route line; steps if names are baked | ≈ 20–60 MB raw for topology + geometry, per-city bundle ≈ 0.1–1 MB (to measure) | yes, with the bundles on the device (kept areas, APK) | ours; data ODbL | Exactly the baked-layer shape; no new server; no third party sees anything |
| **Valhalla** | C++ engine, tiled graph; route, **isochrone**, **matrix**, elevation-aware bike/foot costing, basic transit | own server; hosted by others (FOSSGIS demo server, commercial hosts); WASM / Android builds exist as experiments | everything in §1 for foot/bike | ≈ 150–300 MB tiles | on device only via a native build in the wrapper (large; not in the page) | MIT | Hosted: one HTTP call per need. On device: a second engine in Kotlin/NDK — against "one engine in `web/`" |
| **OSRM** | C++ engine, very fast; route, **table** (matrix), nearest; foot/bike/car profiles | own server (memory-hungry); FOSSGIS public demo (`routing.openstreetmap.de`, fair use) | time matrix and routes; no isochrones | ≈ 0.3–1 GB per profile | no (server) | BSD-2 | Hosted table call = times for a result list in one request |
| **GraphHopper** | Java engine; route, isochrone, matrix (some features only in the hosted product) | own server; its company's API (free tier, key); **runs on Android as a library** | route, steps; matrix | ≈ 100–250 MB | yes on Android (Java) | Apache-2 | On-device candidate for the Android wrapper only; not the web |
| **BRouter** | Java router built for cycling, elevation-aware, profile scripts; offline by design | Android app/service (other apps call it), own server, public web instance (`brouter.de`) | routes with climb; no matrix | `rd5` files per 5° square, ≈ 100–300 MB for the square holding Saxony | yes | MIT | As an *installed companion app* it could be called by intent; as a server it is a route-per-request engine |
| **openrouteservice** | Hosted API (HeiGIT) on a GraphHopper fork: directions, **isochrones**, **matrix**, elevation | their server (free key, daily quotas); self-host (Docker, Java) | everything for foot/bike incl. wheelchair | self-host ≈ GBs RAM for Germany | no | GPL-3 (to verify) | Key must live in the worker, not the page |
| **Hand-off** | `geo:` / documented Google Maps `dir` URL with `travelmode=walking\|bicycling\|transit`; OsmAnd, Organic Maps, BRouter-based apps via the chooser | the phone's own apps | full navigation | — | whatever the target app has | — | Exists today as "Google Maps" / "Other map apps"; a mode on the link is a few lines |

**Elevation and surface for bikes.** OSM carries `surface`, `smoothness`,
`cycleway*`, `bicycle=*`, `incline` on part of the network — good in German
cities, patchy elsewhere. Climb needs a terrain model: SRTM (≈ 30 m,
public domain) or Copernicus GLO-30 (free with attribution). Valhalla,
BRouter and openrouteservice use one already; an own bake would sample it
per edge (adds a download of ≈ 25 MB per 1° square to the bake, nothing to
the app but one number per edge).

**Isochrones and matrices.** For ranking, either (a) one-to-many on device
(first row), (b) a hosted *matrix/table* call — one request per search with
up to N destinations (public demo servers cap N and rate; fine for 25–100
rows, not for 1,000), or (c) a hosted *isochrone* per origin and a
point-in-polygon test per place (coarse: "inside 10 min" only).

## 3. Building blocks — public transit

| Layer | Options | Notes |
|---|---|---|
| **Timetables** | **GTFS** static feeds: per agency, per country (Germany: the national DELFI feed and derived daily feeds; Leipzig's operator publishes its own), catalogued worldwide by the **Mobility Database** (successor of TransitFeeds); EU national access points | Sizes: a city ≈ 5–30 MB zipped, Germany ≈ several hundred MB. Licences per feed (CC-BY, dl-de/by, CC0) — each needs its attribution line |
| **Realtime** | **GTFS-Realtime** (trip updates, vehicle positions, alerts) | Canada: the large agencies (Toronto, Ottawa, Montréal, Vancouver, GO) publish it, some behind a free key. Germany: uneven — national realtime in GTFS-RT exists through community republishing; operator APIs are often not open. Realtime always needs a network |
| **Engines** | **OpenTripPlanner** (Java; GTFS + OSM; realtime; the long-standing choice; RAM-heavy) · **MOTIS** (C++; very fast; whole-continent capable; realtime; MIT) · **R5** (Conveyal; built for accessibility analysis = many-to-many travel times) · **Navitia** (hosted + open source; status to verify) · Valhalla (basic multimodal) | All are servers. One-to-many ("everything reachable by 19:30") is native in R5 and MOTIS, possible in OTP |
| **Community-run API** | **Transitous**: a MOTIS instance fed with open feeds from many countries, run by volunteers for free-software apps (KDE Itinerary, GNOME Maps use it) | Free; usage policy and stability to verify; they see origin and destination. The obvious first thing to try — and the first thing to check the terms of |
| **Operator APIs** | Deutsche Bahn's journey data via community wrappers; per-city APIs | Unstable ground in 2024–26 (backend changes); do not build on them |
| **On device** | RAPTOR / connection-scan over a **baked city timetable** in the page | Feasible for one city (a week of Leipzig ≈ a few MB after trimming); gives offline scheduled times and one-to-many. Not for a country. No realtime |
| **Hand-off** | Google Maps `travelmode=transit`; Öffi, Transit, DB Navigator, Transitous-based apps via share/`geo:` | Zero build; no times in our list |

Coverage in practice: **Germany** — static timetables essentially complete
nationally and open; realtime partial. **Canada** — big-city agencies
excellent for both; small towns static only or nothing. **Elsewhere in the
EU** — static mostly present via national access points, quality varies;
**outside** — Mobility Database tells per city.

## 4. Geocoding (typed origins)

Mostly avoidable: the origin is **my location**, **the map's middle**, **a
long-press on the map**, or **a place already in the list** ("from my
hotel" = a kept pin). If typed addresses are wanted later: Nominatim (public
server: no autocomplete, 1 request/s), Photon (public demo, fair use;
type-ahead allowed; self-hostable), Pelias (self-host, heavy), or a small
baked index of place and street names per region (≈ MBs; offline; ours).

## 5. Where each thing would run — the three shapes

| | A. On device, baked | B. Public / community server | C. Own small server |
|---|---|---|---|
| What | walk/bike graph (and optionally a city timetable) baked beside the food layer; computed in the page | FOSSGIS OSRM/Valhalla demos, openrouteservice, Transitous, BRouter web | Valhalla or OSRM (foot/bike), MOTIS or OTP (transit) on a VPS |
| Who sees origin + destination | nobody | that operator | Jim |
| Offline | **yes** | no | no |
| Works where | baked regions (and any live area if a graph is fetched — heavy on Overpass, so: no) | wherever the server has data (usually the world for OSM, per-feed for transit) | whatever was loaded |
| Cost | bake time; static hosting (HOSTING.md) | none; goodwill and their limits — the lesson of `LIVE_DATA.md` applies in full | ≈ €5–20 / month for a region; RAM grows with area (Germany transit + foot: 8–16 GB) |
| Request discipline needed | none | one request per tap, never per row or per pan; configurable address; same set-aside rules as the live servers | ours to set |
| Fit | the baked-layer idea, extended; same code web and Android | endpoint in Settings, key (if any) in the worker | a second thing to keep alive, unlike everything else in eumaps |
| Attribution | © OpenStreetMap contributors (ODbL; a published graph is a derived database and is itself ODbL — fine, it is public anyway); DEM credit | the same + the service's own credit | the same |

**Baking a graph (shape A), concretely.** `bake.py` already reads the
Geofabrik extract. It would additionally keep ways a person may walk or
cycle (`highway=*` minus motorways, `foot` / `bicycle` / `access`, steps,
ferries optional), cut them at junctions, and write per z12 bundle:
junction coordinates, edges (length, a few flag bits: steps, cycleway,
surface class, climb), and edge geometry for drawing. Each food place gets
its nearest junction at bake time. The page loads the bundles around the
origin (the same ones the food layer loads), sweeps to ~25 min, and every
row has minutes. Cross-bundle edges need care (shared junction ids); that is
the only non-obvious part. **Precomputed "walking-time tiles" do not work**
— times depend on the origin; what can be precomputed is the graph, and
optionally a 5-minute isochrone *per place* (large, and of little use).

On-device engine in **WASM or in the Android wrapper** instead (Valhalla,
GraphHopper, BRouter): real engines with real profiles, but 100–300 MB per
region, a native build to maintain, and logic in Kotlin that the web version
then lacks — against eumaps' "one engine in `web/`". Worth it only for
stage 3, and stage 3 is better handed off.

**What stays possible on the web version:** everything in shape A and B.
Only "call an installed routing app" and background guidance are
Android-only.

## 6. Staged plan

| Stage | What the user gets | How | Size | Useful by itself |
|---|---|---|---|---|
| **0** | "Walk / Bike / Transit there" on the place card, opening the phone's map app in that mode | documented Google Maps `dir` URL with `travelmode`; `geo:` chooser unchanged | **S** (hours) | yes — the only thing here that is obviously right today; not done in this round because the card is being worked on |
| **1a** | **Walk and bike minutes on every row** in baked regions; sort by time; "within N min"; "open when I arrive"; a shaded "10 min" outline on the map | graph bake + one-to-many sweep in the page (shape A) | **M** bake + **M** app | yes — this is the feature |
| **1b** | Route line and plain steps to the open place | from the same sweep (parent pointers); street names baked | **S** after 1a | yes |
| **1c** | The same line and time for ONE place *outside* baked regions | one request per tap to a hosted engine; address list in Settings; honest failure messages (the `LIVE` pattern) | **S–M** | yes; needs the usage terms checked first |
| **2a** | "Leave in 6 min · tram 11 · arrive 18:42" on the open place | one journey request per tap to a community or own transit API; attribution per feed | **M** | yes, in covered cities |
| **2b** | Transit minutes on every row; "reachable by transit before it closes" | one-to-many: own MOTIS/R5 server (shape C), **or** a baked city timetable + RAPTOR in the page | **L** | yes, but it is the expensive one — decide after 2a shows how much transit is used |
| **3** | Following: the dot moving along the line, next turn shown, reroute when off it | in the page while the screen is on | **M**; with voice, lock screen and background service **L** | marginal over hand-off |

**Not to build**
- **Car navigation with traffic.** No open live-traffic data worth the
  name; rerouting quality is where the proprietary systems are years ahead;
  a wrong instruction at speed is a safety matter; and a food finder's
  drivers are served by the hand-off they already have. Car *time*
  estimates without traffic would be confidently wrong at dinner time.
- **A general geocoder, a general map app's search.** Different product.
- **Fetching a routing graph live through Overpass.** A walk graph for one
  search area is 50–100× the food query; it is exactly the load
  `LIVE_DATA.md` is about.
- **Our own world-wide routing server.** Shape C only ever for chosen
  regions, if at all.

## 7. Risks and unknowns

- **Graph size and bake cost** are estimates until one region is baked.
  Ontario (large, sparse) is the stress case, not Saxony.
- **OSM pedestrian quality**: sidewalks mapped as separate ways in some
  cities and not others; `access=private` shortcuts; stairs and lifts;
  missing crossings. Walk times will be right to a minute or two in German
  cities, rougher elsewhere. Showing "≈" is honest.
- **Bike times** depend on the rider and the hill; show a range or one
  plain assumption (e.g. 15 km/h, slower uphill) and say so in the legend.
- **JS memory in the WebView** for a dense city graph (Toronto core) — to
  measure; typed arrays, not objects.
- **Public servers' terms** change; anything in shape B must be an address
  in Settings with the same restraint as the live servers, and must be
  allowed to fail without breaking the list.
- **Transit**: feed freshness, platform-to-door walking, realtime gaps;
  per-feed attribution duties add up; a community API can disappear.
- **Privacy**: shape B sends where you are and where you eat to a third
  party; that should be visible at the tap ("asks <server>").

## 8. Decisions for Jim

1. **On device or hosted for stage 1?** Recommendation in §9; the
   alternative is 1c for everything (no bake work, no offline, third-party
   dependence, one request per tap rather than times on every row).
2. **Which regions first** — Saxony only (smallest, best data), or Ontario
   too from the start (proves the hard case)?
3. **Does eumaps stay "food"?** Stages 0–2a keep it a food finder that
   knows how long it takes. Stage 3 and typed origins start turning it into
   a general map — a different promise, a much longer tail.
4. **Transit: try a community API (2a) or wait for an own server?** And if
   2a: is sending origin and destination to that service acceptable?
5. **Times as a default or a mode?** Family rule "plain case plain": minutes
   could simply replace metres on the row once a graph is present, with
   walk/bike a choice in the gear menu.
6. **Hosting**: the graph roughly doubles to triples the layer's size
   (HOSTING.md §3 limits apply sooner) — acceptable, or routing bundles only
   for chosen cities?

## 9. Recommendation, in short

Do **0** now (hours). Then build **1a + 1b on device from a baked graph**:
it is the one piece that changes what eumaps *is* — a list ordered by real
minutes, filterable by "open when I arrive" — and it fits what already
exists (bake → static bundles → computed in the page → works offline in
kept and baked areas, nobody told where you are). Add **1c** and **2a** as
per-tap extras through configurable servers once their terms are read. Put
off **2b** until use shows transit matters enough to justify a server or a
timetable bake; hand off guidance (**3**) and never build car navigation.

---

## 10. What is built (2026-11-17, evening)

| Stage | State | Works where | Where in the code |
|---|---|---|---|
| **0** hand-off per mode | done | anywhere | card details › Getting there › "In Google Maps: Walk · Bike · Transit" (`directionsUrl`, route.js — the documented `/maps/dir/?api=1&destination=…&travelmode=walking\|bicycling\|transit`, with `destination_place_id` when Google's id is known). "Other map apps" (`geo:`) is unchanged — `geo:` has no travel mode. The Android wrapper already sends `google.com/maps` links to the Maps app. |
| **1a** minutes on every row | done | **measured** in baked regions; **estimated** everywhere else; **measured by a server** for the first 25 rows on a tap | `bake/bake_graph.py` → `web/src/graph.js` (read, join, sweep) in `routeworker.js`; `travel.js` (which source answers); `route.js` (`estimate`, `RouteServices.times`); header controls in `index.html` / `main.js` |
| **1b** route line + steps | done | baked regions, from the same sweep | `pathTo` (graph.js); the line is the map source `eumaps-route`; steps in the card (`goSection`, ui.js) |
| **1c** one route from a hosted engine | done, **never run against the live server** | anywhere the server has data (OSM: the world) | `RouteServices.route`, `parseOsrmRoute` |
| **2a** transit for one place | done, **no server by default**, never run against a live server | wherever the server set in Settings has timetables | `RouteServices.transit`, `parseMotisPlan`, `journeyLine` |
| **2b** transit minutes on every row, journeys on the device | done 2026-11-18 for **baked cities** (Leipzig · MDV, Paris · IDFM); live delays opt-in | where a timetable is baked; elsewhere 2a | `bake/bake_transit.py`, `web/src/transit/` — `docs/TRANSIT_PLAN.md` › Built |
| 3 | not built | | as §6 says |

**What a person sees.**

- *Rows*: "6 min · 450 m" (measured) or "about 6 min · 450 m" (estimate).
  Header, one line, scrolling sideways: Open now · **Open on arrival** ·
  sorts · **walk | bike** · **Within N min** · Filters. "Nearest" is by
  minutes. Under it, where the minutes are estimates and a routing server
  may be asked: **Get exact minutes**.
- *Origin*: a spot chosen with "Minutes from here" (kept until let go; a
  pill in the header says "From …"), else your location when you are on the
  searched ground, else the middle of the searched area. Never the live map
  centre: panning changes nothing (the stable-results rule).
- *Card*: strip unchanged. Details open with **Getting there**: Walk ·
  Bike (· Transit times) as buttons carrying their minutes; one muted line
  says what a tap will do ("from the street map on this device" / "asks
  routing.openstreetmap.de for that one route"); the route (time, length,
  steps, credit, **Clear route**) or the departures ("Leave in 6 min · Tram
  11 → Bus 70 · 18 min · 1 change", `live` where the answer says so, first
  stop and platform, arrival time; "No transit data here" when the server
  has no journey); then the hand-offs; then **Minutes from here**.
- *Map*: the route in the accent under the dots; a long press (right click)
  marks a spot and opens the same card for it; a distance scale.
- *Legend* ("How these are ranked"): a **Minutes** line saying whether they
  are measured on the device, by the server asked, or estimated — from
  where, at what speeds.
- *Settings › Getting there*: which minutes the list shows; a fold with the
  two switches (routing servers, transit server), the three addresses, the
  servers agreed to (each with Withdraw). *Settings › What leaves this
  phone*: every party, as things stand on that device.

**The estimate.** Straight-line distance × **1.3**, at **4.8 km/h** on foot
or **15 km/h** by bike; never less than 1 min; always worded "about".

**The measured minutes.** 4.8 km/h on foot, stairs at 2.4; by bike 15 km/h,
10 on tracks, paths and loose surfaces, and walking pace where cycling is
not allowed (footways, against a one-way) — a bike is pushed, not banned.
No hills (no elevation model is baked), no waiting at crossings. A place is
joined to the nearest point of the nearest way of the connected network
(within 150 m; the walk to it counts at walking pace); further than that
it keeps its estimate. The sweep stops at 60 min.

**What is sent, to whom, when** (decision 4; the ask shown before the first
request to each server says exactly this):

| Tap | Server (default) | Sent | Kept |
|---|---|---|---|
| Get exact minutes | routing server for the list's mode — `routing.openstreetmap.de/routed-foot` or `/routed-bike` (FOSSGIS) | ONE table request: the starting point rounded to a 0.0005° grid (≈ 55 m) and up to 25 place positions at 4 decimals (≈ 11 m) | 7 days per origin cell; a second tap in the same cell sends only places not yet answered — usually nothing |
| Walk / Bike on a card (no graph here) | the same | ONE route request: starting point and the place at 5 decimals (≈ 1 m: the line has to end at the door) | 7 days |
| Transit times | **none by default**; whatever "Transit journeys server" holds | ONE plan request: starting point and the place at 4 decimals; no time (the server plans from "now"), or the time chosen under "Leave at" / "Arrive by" (`time`, `arriveBy`); `detailedLegs=true` (the legs' shapes, to draw the journey on the map — 2026-11-20), `maxItineraries=4` | 60 s |

Every request also carries what any request does: the network address, the
page's origin (`Referer`/`Origin` — in the Android app the generic
`https://appassets.androidplatform.net`), and the browser's `User-Agent`
(in the Android app with `eumaps-android/<version>` appended). A page
cannot set its own `User-Agent`, and neither API documents a field for an
application name, so that is all the identification there is. Not sent:
the search words, any identifier, any history.

Client restraint (`RouteServices`): one request in flight; 1.5 s between
requests; a 429 / 5xx / timeout / refusal sets that server aside for
2 min, doubling to 30; while it rests nothing is sent and the message says
so; no automatic retry; nothing is ever sent from a search, a pan or a
timer — only from the three taps above.

## 11. Measured (this machine, 2026-11-17)

**The bake** (`bake/bake_graph.py`, Saxony + Ontario together, the food
tiles and the ring around them; real extracts already on disk — nothing was
downloaded):

| | Saxony | Ontario | Together |
|---|---|---|---|
| Source extract | 270 MB | 1,018 MB | |
| Ways kept (walkable or cyclable) | 780,997 | 1,438,919 | 2,219,916 |
| Graph bundles (z12 tiles) | 601 | 3,703 | 4,304 |
| Bytes (files are gzip inside) | **14.1 MB** | **26.2 MB** | **40.3 MB** (50 MB on disk in 4 KB blocks) |
| Edges | | | 4,091,524 (≈ 9.8 bytes each) |
| `graph/index.json` | | | 52 KB |

One bundle: median 2.4 KB, 95 % under 39 KB, the largest 369 KB (central
Toronto; central Dresden 302 KB, central Leipzig 192 KB). Bake time 7 min 15 s; peak
memory 4.5 GB (Ontario's node index is most of it; `--idx
sparse_file_array,<file>` moves that to disk). The food layer beside it is
21 MB, so **the layer with its graph is 61 MB — about three times the food
layer alone**, as §8.6 expected. Baking *every* tile instead of the food
tiles and their ring was not measured; by way count it would roughly triple
Ontario's part.

The APK carries `bake/out`, so the graph rides in it: **the debug APK
built with it is 70.4 MB** (`scripts/gb :eumaps:assembleDebug`, 4,304
`.bin` files under `assets/food/graph/`), of which the graph is 40 MB —
the bundles do not compress further. Not installed anywhere.

**In the page** (desktop Chrome, headless, software rendering, the real
baked graph served locally with every outside host unresolvable):

| | Leipzig centre | Toronto centre |
|---|---|---|
| Bundles joined for the search | 4 | 4 |
| Junctions / edges | 74,532 / 94,242 | 77,190 / 114,865 |
| Connected parts (largest) | 1,480 (70,743 junctions) | 438 (75,260) |
| Places listed → measured | 1,224 → 1,224 | 3,239 → 3,230 (9 keep an estimate) |
| Fetch + unpack + join + first sweep + all places | 0.1–0.5 s | 0.25–1.0 s |
| A second sweep (the other mode) | 45–300 ms | 150–520 ms |
| One route (Toronto, 600 m, 8 steps) | | 0.1 s |
| JS heap of the page | 50 MB | 40 MB |

(The ranges are two runs on a machine that was also baking and running an
emulator.) All of it happens in the Web Worker; the list shows estimates
until the measured minutes land, then re-sorts once. **A phone was not
measured** — expect several times these figures.

What the islands taught: the first run in Toronto measured **nothing** —
the middle of the search fell on a footpath in a square that touches no
street, and a sweep begun there reaches nothing. Hence the rule in §10
(start from the largest connected part near the origin; join places to
that part), and indoor corridors left out of the bake.

## 12. Verified from documentation — and not verified at all

Read on 2026-11-17 (documentation pages only; **no request was made to any
routing or transit API**, from this machine or any other):

| Thing | Source read | What the code takes from it |
|---|---|---|
| OSRM `route` and `table` requests and answers | `osrm-backend/docs/http.md` (the project's repository) | URL shapes; `lon,lat` pairs joined by `;`; `sources=0`, `annotations=duration,distance`; `overview=full&geometries=geojson&steps=true`; `code: "Ok"`, `routes[0].duration` (s) / `.distance` (m) / `.geometry.coordinates`, `legs[].steps[]` with `name`, `distance`, `maneuver.type` / `.modifier`; table `durations[0][i]` / `distances[0][i]`, `null` = no way; errors as HTTP 400 with `code` (`NoRoute`, `NoSegment`, `InvalidQuery` …) |
| FOSSGIS routing server rules | `routing.openstreetmap.de/about.html` (an excerpt of the policy) | "one request per second max", "no scraping, no heavy usage", "valid user agent and, if applicable, a correct referrer", attribution and a link to fix the map; foot / bike / car profiles, world-wide; data refreshed about every two days |
| Transitous terms | `transitous.org/api/` | base `https://api.transitous.org/api/…`; for **open-source, non-commercial** projects that are light on resources; identify by `User-Agent` (name, version, contact) — in a browser the `Referer` counts if the site carries contact details; more than 720 heavy requests a day needs talking to them first; link to `transitous.org/sources`; best effort, may stop serving anyone |
| MOTIS `plan` request and answer | `motis` repository, `openapi.yaml` at tag v2.11.4 (the version Transitous's page points to) | `GET /api/v6/plan`; `fromPlace` / `toPlace` = `lat,lon`; `time` optional (default now); `detailedLegs`, `maxItineraries`; answer `itineraries[]` (`duration` s, `startTime`, `endTime`, `transfers`, `legs[]`), leg `mode`, `realTime`, `routeShortName`, `displayName`, `from.name`, `from.track`, `cancelled`; `direct[]` |
| Google Maps directions link | Google's "Maps URLs" documentation, from memory (not re-read today) | `https://www.google.com/maps/dir/?api=1&destination=…&travelmode=…&destination_place_id=…` |

**Not verified — each could be wrong until one real request is seen:**

1. **The FOSSGIS addresses and the path's profile word.** The code asks
   `https://routing.openstreetmap.de/routed-foot/route/v1/driving/…` (and
   `routed-bike`, and `/table/v1/driving/…`). That each profile lives under
   its own `routed-*` prefix, with the word `driving` in the path whatever
   the profile, is how openstreetmap.org's own page calls it **as
   remembered** — the about page names the profiles but not the URLs.
2. **Whether the `table` service is enabled there**, and how many
   coordinates it accepts (OSRM's default limit is 100; 26 are sent). The
   about page does not mention tables. If it is off, "Get exact minutes"
   answers "routing.openstreetmap.de answered with something else than
   expected" and the estimates stay; routes still work.
3. **The full German policy** (`fossgis.de/arbeitsgruppen/osm-server/
   nutzungsbedingungen/`) could not be read (the site turned the reader
   away with a robot check). The excerpt on the about page is what the
   client keeps to. **To read before a release.**
4. **CORS** on both services (a page can only read an answer whose server
   allows it). openstreetmap.org uses the routing server from a page, which
   suggests yes; unverified for the Android app's origin.
5. **MOTIS field names in practice**, the `/api/v6/` prefix on the live
   Transitous (the documented one at that tag; an older or newer server
   differs — the address is a setting and holds the whole path), and what
   an uncovered place returns (taken to be `itineraries: []`).
6. **Transitous and eumaps.** Its terms ask for published open-source code,
   non-commercial use and a contact in the `User-Agent` (or on the site,
   for a browser). eumaps is GPL-licensed but its repository is not public
   and the Android app's `Referer` is the generic WebView origin. So
   Transitous is **not** a default: the transit slot is empty, and Settings
   offers "Use Transitous" with those conditions stated. To make it the
   default later: publish the source, put a contact address after
   `eumaps-android/<version>` in `MainActivity.kt`'s user agent, add
   eumaps' contact to the web page, then set `ROUTE.services.transit.url`.
   **2026-11-19 (Jim):** eumaps is open source and non-commercial and will
   name a contact. The identification is ONE constant, `TRANSITOUS_CONTACT`
   in `web/src/route.js` (set 2026-11-20 to the address Jim gave), built into `TRANSIT_CLIENT`;
   the Android app sends that line as the `User-Agent` of requests to
   `api.transitous.org` only (`MainActivity.transitous`). See
   `docs/TRANSIT_PLAN.md` › Transitous.
7. **Nothing here has run on a phone**: the Web Worker under the Android
   WebView's asset origin (if it does not start, the same sweep runs in the
   page — `Sweeper.fallBack`), the long press on a touch screen, sweep time
   on phone hardware, the header's width on a narrow screen.
8. **Walking minutes against reality.** The speeds are assumptions; no
   route was compared with a walked one.

## 13. Baking the graph

    cd eumaps
    bake/.venv/bin/python bake/bake.py --graph bake/extracts/sachsen-latest.osm.pbf bake/extracts/ontario-latest.osm.pbf -o bake/out
    # or, for a food layer already baked:
    bake/.venv/bin/python bake/bake_graph.py bake/extracts/sachsen-latest.osm.pbf bake/extracts/ontario-latest.osm.pbf -o bake/out

Reads local extracts only (the same Geofabrik files as the food layer;
nothing is fetched). Needs `osmium` and `numpy` in `bake/.venv`. Not beside
a Gradle build: it peaks at about 4.5 GB of memory for Saxony + Ontario.
`--all-tiles` bakes every tile with a way instead of only the food tiles
and their ring; `--tolerance` (default 2 m) is how far a thinned shape may
stray. After changing the baker: `bake/.venv/bin/python
tests/test_bake_graph.py` (a made-up town with known answers; it rewrites
the fixture the browser tests read).

A new region anywhere in the world is the same two steps as for the food
layer (HOSTING.md §2): download its extract and `.poly`, bake everything
together with `--graph`.

