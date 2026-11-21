# Transit and real navigation — plan (2026-11-18)

Jim asked: "actual route navigation would be cool; how hard would it be to
integrate public transit knowledge (DB is better than Google anyway),
especially drawing on different places?" Research and recommendation only.
Written from the code and from what was known before this round — **nothing
was looked up live** (no request to any public service from the dev
machine). Lines marked *(verify)* need checking against the provider's
current pages before anything is built.

## Where eumaps already is

`docs/ROUTING.md` holds the long version. In short:

- **Walk / bike**: in baked regions the street graph is on the device
  (`graph.js`, swept in a Web Worker): minutes on every row, the way to one
  place, its steps. Elsewhere estimates ("about"), or one OSRM request per
  tap after the ask (`ensureConsent`).
- **Transit, one place (stage 2a)**: built. `RouteServices.transit` asks a
  MOTIS `plan` service once per tap, after the ask; `parseMotisPlan` turns
  the answer into journey lines ("Tram 11 · 18 min · from Augustusplatz,
  platform 2"). **No server is set by default**: Settings offers Transitous
  as a one-tap choice, because its terms ask for open-source,
  non-commercial apps that name a contact — Jim's call.
- **Hand-off**: Google Maps `dir` links per mode, `geo:` for any map app.
- New this round: **Route** sits in the place card's strip (one tap draws
  the way on the map), and closing the card clears it.

So "integrate transit" is not starting from zero: the plumbing (consent,
one request per tap, caching, attribution lines) exists. What is missing is
(1) drawing a transit journey, (2) following any route while walking it, and
(3) transit minutes for the whole list.

## Data sources

| Source | What it is | Licence / terms | Fit |
|---|---|---|---|
| **GTFS static feeds** | Timetables per operator / country. Germany: the national DELFI feed (all operators incl. DB regional and long-distance) *(verify current publisher and URL)*; Leipzig's LVB also publishes. Catalogued worldwide by the Mobility Database. | Open, per feed (CC-BY 4.0, dl-de/by-2.0, CC0); each needs its attribution line | The ground truth for everything else. Bakeable. |
| **GTFS-Realtime** | Delays, cancellations, platform changes, per operator | Per feed; German national RT exists *(verify coverage)* | Only through a server that merges it (MOTIS/OTP). |
| **MOTIS** (engine) | Fast C++ journey planner over GTFS + OSM, realtime, whole-continent capable | MIT | Already spoken by eumaps (`/api/v6/plan`). |
| **Transitous** | A volunteer-run MOTIS over open feeds from many countries (used by KDE Itinerary, GNOME Maps) | For open-source, non-commercial, light use; identify yourself; ~720 heavy requests/day before talking to them; best effort *(verify)* | The obvious hosted option; same data DB's regional timetable comes from in Germany. |
| **OpenTripPlanner** | Java planner, GTFS + OSM + realtime | LGPL | Alternative to MOTIS for an own server; heavier on RAM. |
| **DB's own APIs** | The HAFAS "mgate" endpoint the old DB Navigator used, and its replacement behind bahn.de / the new Navigator (spoken by community clients such as `db-vendo-client`) | **Unofficial** — no published terms for third-party apps; endpoints and client identities change without notice *(verify)*. DB's official API marketplace has a timetable API for registered keys *(verify scope and terms)*. | Not recommended: brittle, unclear terms, and every phone would talk to DB with a borrowed client identity. "DB is better than Google" is mostly about DB's data, and that data reaches eumaps through DELFI GTFS (+ RT) via MOTIS anyway. |
| **Google Directions / Routes** | Hosted transit routing | Paid, key in the proxy, ToS forbid showing results off a Google map | No: against eumaps' own rules (OSM map, no paid calls for this). Hand-off stays. |

## Online vs offline

- **Online, per tap (extend 2a)**: one request per journey, to the server
  the person chose. Works wherever the server has feeds; needs a
  connection; the server sees start and destination (rounded to ~11 m
  today). Cheap to build on what exists.
- **Offline, baked city timetable**: GTFS for a city (≈ 5–30 MB zipped)
  baked beside the food layer into compact tables, planned on the device
  with RAPTOR / CSA in a Web Worker (the walk graph's pattern). A few
  hundred KB to a few MB per city after baking; nothing leaves the phone;
  enables transit minutes on **every row** ("within 20 min by tram",
  "open when I get there by tram"). No realtime. A real project (L), and
  only for regions someone bakes.
- **Own server** (MOTIS on a VPS, ~€10–20/month for Germany): realtime and
  one-to-many without leaning on volunteers. Only worth it once use shows
  transit matters.

## Privacy and which device asks

Unchanged rules: the **phone** asks, never the dev machine, never a timer
or a pan — only a tap, once, after the ask that says what goes to whom.
Start and destination are what a journey planner needs; send the start
rounded (4 decimals ≈ 11 m, as now) and no identity beyond what the
server's terms require (Transitous asks apps to identify themselves —
that means the app's name and a contact, not the person's). Baked
timetables send nothing at all.

## "Actual navigation"

Two different things hide in the word:

1. **Seeing the whole journey on the map** — walk to the stop, the tram
   line, the change, the walk at the end — with its steps. MOTIS returns
   leg geometry when asked (`detailedLegs=true`, encoded polylines)
   *(verify field names on the server's version)*. Drawing it is the
   existing route layer with a dashed style per leg. **M**, mostly UI.
2. **Following it while moving** — the orb on the line, "next: left onto
   Ritterstraße in 80 m", "your tram in 4 min, platform 2", re-planning
   when off route. The location watch already exists (on tap only). A
   light follow mode (screen-on line + next step, no voice) is **M–L**;
   full turn-by-turn with voice and background tracking belongs in a
   dedicated navigation app, and the `geo:` / Maps hand-off already gives
   people that.

## Recommendation

1. **Now (M)** — finish 2a into a real journey view: ask with
   `detailedLegs=true`, draw each leg on the map (walk dotted, ride solid in
   the line's colour when the feed has one), list the legs with stops,
   platforms and live delays, and add "leave at / arrive by" (MOTIS `time`
   + `arriveBy`). Also add Transit to the strip's Route when a transit
   server is set. Needs Jim's decision on the server: Transitous (their
   terms expect eumaps' source to be public and a contact named) or an
   own MOTIS.
2. **Next (M)** — a light follow mode for walk/bike/transit routes: the
   orb tracks along the drawn way, the card's head shows the next step,
   re-plan on the device (walk/bike graph) or with one new request when
   clearly off route.
3. **Later (L), only if 1–2 get used** — baked city timetables + RAPTOR in
   a worker, for transit minutes on every row and "open when I arrive by
   transit". Start with one city to measure size and speed.
4. **Don't** build on DB's private endpoints or Google's routing; reach
   DB's data through DELFI GTFS(-RT) in MOTIS.

## Open for Jim

- Which transit server, if any, is built in (Transitous's conditions, or an
  own MOTIS/OTP instance and who runs it).
- Whether a follow mode is wanted, or the hand-off to a navigation app is
  enough for walking it.
- Which city to try a baked timetable in, if step 3 is wanted.

---

## Built (2026-11-18, second round) — baked timetables, RAPTOR on the device, live layer

Jim: "MOTIS sounds promising, as does Transitous. Having these available offline but
also live checking delays etc would be huge huge. City for a baked timetable to try would
be Leipzig; let's try Paris also for a harder challenge." So step 3 came first, with the
live layer of step 1 on top of it. Nothing was asked of any routing or transit API from
the dev machine; the two GTFS feeds were downloaded once each (sources, licences and
dates in `DECISIONS.md`, 2026-11-18 (night)).

### The pieces

| Piece | Where | What it does |
|---|---|---|
| Bake | `bake/bake_transit.py` | GTFS zip → `bake/timetables/transit/<id>-<version>.bin` + `catalogue.json` (since 2026-11-19; was `bake/out/food/transit/`, bundled — see › Per city, on demand). Stops (platforms) under their station, routes (names, kind, colours), patterns split so no trip overtakes another, trips as (first departure, shared time profile, service, headsign), services as one bit per day of the window, footpaths from `transfers.txt` (type 2 times, type 3 forbidden, station rows applied to their platforms) plus walking links to the 12 nearest stops within 300 m. Byte-shuffled typed columns, gzip — the walk graph's conventions. The file format is in the script's docstring; `decode()` is the reference reader. |
| Timetable | `web/src/transit/timetable.js` | Reads the file into typed arrays; builds stop → (pattern, position), reverse footpaths, a 250 m grid for "stops near a point"; local time in the city's zone (`localOf`, `momentOf`). |
| Router | `web/src/transit/raptor.js` | **RAPTOR** (round k = at most k vehicles): earliest arrival from a POINT to a POINT, depart-at or arrive-by (backward rounds), up to 5 vehicles, the Pareto set time × changes per run, three runs for later (earlier) alternatives, `tidy` drops repeats and journeys beaten on every count (a journey with more changes must gain ≥ 2 min). Trips of the day before / after are offset by ∓ 24 h, so night journeys work. `reachMany`: one forward run → minutes to every listed place (or on foot when quicker). |
| Engine + worker | `transit/engine.js`, `transit/worker.js` | Finds the kept city whose box holds the points, loads its file once from the device's shelf, plans in a Web Worker (`TransitClient`, falls back to the page like the walk `Sweeper`). |
| Live | `transit/live.js`, `RouteServices.live` (route.js) | See below. |
| View | `transit/view.js` | Map features (rides in the feed's line colour on a dark edge, walks dashed cream, stops as rings) and the card's transit part. |

### What a person sees

- **Rows**: where a baked city covers the starting point, the header's walk | bike pair gains a
  **transit** button (and Settings / the gear's menu offer "By transit"). Rows then show
  minutes by public transport leaving now (`12 min · 1.7 km`), measured on the device from
  scheduled times; "Within N min", "Nearest" and "Open for… on arrival" use them. Elsewhere the
  button is not shown and the choice falls back to on foot.
- **Card**: the strip's **Route** goes by the minutes' mode — with transit it plans and draws the
  journey. In the details, Getting there has Walk · Bike · **Transit** (minutes on it). The
  transit part: Leave now / Leave at / Arrive by + a time; the alternatives as one-line rows
  (times, minutes, line chips in their colours, changes, live badge); the chosen journey's legs
  (walk minutes and metres, line → headsign, from stop and platform, the stops passed behind a
  fold, arrival stop and platform); walking all the way; the timetable's credit and window;
  Clear route. Tapping a row draws that journey.
- **Map**: the journey leg by leg (ride lines are drawn straight from stop to stop — no shapes are
  baked; MDV has none and IDFM's would add ~10 MB).
- **Settings › Transit**: the timetables on this device (window, source, licence); the switch
  **Live delays and alternatives** (off) with exactly what it sends to whom.

### Live layer (runtime, on the phone)

Only with the switch on, with a connection, and only from a tap (opening a journey, choosing
another row): ONE `plan` request to the transit server — `prefs.transitUrl`, or Transitous's
`https://api.transitous.org/api/v6/plan` when none is set — **from the journey's first boarding
stop to its last alighting stop**, at its first departure − 5 min (`liveUrl`). Not the person's
position, not the place, no identity. Answers kept 60 s; the same one-in-flight / gap /
doubling set-aside as every server (`RouteServices.getJson`). The answer's legs are matched to
ours by line name, scheduled departure (± 2 min) and boarding stop (≤ 350 m) (`mergeLive`):
"+4 min" / "on time" / "cancelled" / "platform 3 (not 2)" per leg, "connection at risk" when a
late arrival eats the change, a live arrival time, and the best live alternative between the
same stops when it is sooner or ours is broken. Any failure — offline, refused, timeout, an
answer that does not parse — leaves the scheduled journey as it was, with nothing shown.

**Unverified** (never met a live server): MOTIS field names beyond those `ROUTING.md` §12
lists — `scheduledStartTime` / `scheduledEndTime`, `intermediateStops[].arrival` /
`.scheduledArrival`, `cancelled` on a leg or place, `track` vs `scheduledTrack`, `time` as an
ISO instant; the `/api/v6/` prefix on today's Transitous; whether line names in Transitous's
feeds (DELFI for Leipzig, IDFM for Paris) equal the ones in the feeds baked here (matching
falls back to "no live data" when not); CORS for the WebView origin.

### Measured (this machine, headless Chrome, `tests/run_transit_bench.sh`)

| | Leipzig · MDV (whole MDV area incl. Halle) | Paris · Île-de-France (whole IDFM) |
|---|---|---|
| Source | 15.4 MB zip, 2.1 M stop times | 113.7 MB zip, 8.4 M stop times |
| Window baked | 18 Nov 2026 + 60 days | 18 Nov 2026 + 30 days (the feed's own end) |
| Stops / stations / routes | 13,047 / 7,073 / 733 | 35,499 / 15,406 / 2,023 |
| Patterns / trips / profiles | 8,129 / 78,053 / 10,838 | 12,217 / 378,598 / 93,317 |
| Footpaths | 32,436 | 193,941 |
| **File, gzip (raw)** | **0.56 MB (3.2 MB)** | **2.24 MB (17.8 MB)** |
| Bake time / peak memory | 7 s / 0.26 GB | 37–56 s / 1.3 GB |
| Load (fetch + gunzip + decode + index) | ≈ 70 ms | ≈ 100–180 ms |
| JS heap after load | ≈ 17 MB | ≈ 50–65 MB |
| One plan (3 runs = ~4 journeys) | 10–130 ms | 50–240 ms |
| Arrive-by (3 runs) | 9–70 ms | 50–60 ms |
| Rows: 500 places | 45–75 ms | 90–100 ms |

A phone will be several times slower; still well under a second. Paris at full fidelity fits
(2.2 MB on disk, ~50 MB of heap while loaded), so no reduced form was needed. If it ever is:
`--days` narrows the window (trips are stored once whatever the window — days cost one bit per
service per day — so the window barely changes the size; what costs is trips × 10 bytes and
the profiles), `--bbox` cuts to a box, and the next step would be dropping `pDep` (computed
from arrivals + dwell) and loading per-day trip shards. **The feeds go stale**: IDFM's covers
~4 weeks and is republished twice a week; MDV's a year. The card says the window, and a day
outside it gives "this day is outside it" and the server / hand-off.

### Tests

- `bake/.venv/bin/python tests/test_bake_transit.py` — a made-up network (two lines crossing at a
  two-platform station, an express overtaking a local, a slow direct line, a forbidden
  transfer, a holiday in `calendar_dates`, a trip past midnight): 11 checks on the baked file;
  it rewrites `tests/fixtures/transit/`.
- `tests/run.html` "transit:" sections (49 checks): the file read in JS, journeys with known
  answers (depart-at, arrive-by, holiday, the day before, outside the window), **the router
  against a brute-force search** on the same network (393 cases × at most 1/2/3 vehicles,
  identical; 27 arrive-by answers checked as in time and latest), rows, the card's rendering,
  and the live merge against scripted MOTIS answers (delay, risk, cancellation + alternative,
  no match, another line, one request then cache, switch off, server error).
- `tests/run_offline_app_test.sh tests/transit.app.test.html` (26 checks): the real app,
  offline, on the made-up network: the transit button, rows, legend, the card's Route and legs,
  the map source, arrive-by, the live switch and its single stop-to-stop request, a failing
  server changing nothing.
- `tests/run_transit_bench.sh` — the real Leipzig and Paris files, timed (not a pass/fail suite).

### Baking a city

    bake/.venv/bin/python bake/bake_transit.py data/gtfs-src/leipzig/mdv_mastscharf_gtfs.zip \
      --id leipzig --name "Leipzig · MDV" --days 60 \
      --source "Mitteldeutscher Verkehrsverbund (MDV), mdv_mastscharf_gtfs.zip|https://www.mdv.de/service/downloads/|CC BY 4.0 DE|2026-11-18"
    bake/.venv/bin/python bake/bake_transit.py data/gtfs-src/paris/idfm_gtfs.zip \
      --id paris --name "Paris · Île-de-France" --days 60 \
      --source "Île-de-France Mobilités, IDFM-gtfs.zip|https://transport.data.gouv.fr/resources/80921|Licence Mobilités (ODbL-based)|2026-11-18"

Both write into the shelf `bake/timetables/transit/` (the default `-o bake/timetables`; `-o bake/out`
is refused, it rides in the APK). `--drop <id>` takes a city off the shelf.

`--start YYYYMMDD` fixes the first day (default today). The feeds live in the gitignored
`data/gtfs-src/`. Any GTFS feed works the same way; the stop_times file must be grouped by
trip (the baker checks).

---

## Per city, on demand (2026-11-19)

Jim: "that definitely fits transitious, motif or whatever also sounded good, we def open source
non commercial and can give an email. timetables per city yes, paris is test case not to be
downloaded weekly by everyone." So the timetables left the app: nothing is bundled, nothing is
fetched for everyone, and nothing refreshes by itself unless a person asks for it, city by city.

### How a city gets onto a phone

1. **Jim bakes it by hand** (› Baking a city) into the shelf `bake/timetables/transit/`:
   `<id>-<version>.bin` (version = the first 12 hex digits of the file's SHA-256, so a new bake
   never reuses a name) and `catalogue.json`:

       { "format": 1, "updated": "2026-11-19",
         "cities": [ { "id": "paris", "name": "Paris · Île-de-France", "tz": "Europe/Paris",
                       "start": "20261118", "days": 30, "end": "20261217", "bbox": [w, s, e, n],
                       "baked": "2026-11-18", "version": "7b91d05ff7c0", "file": "paris-7b91d05ff7c0.bin",
                       "bytes": 2243915, "rawBytes": 17747483, "sha256": "…64 hex…",
                       "sources": [ { "name", "url", "licence", "date" } ], "counts": { … } } ] }

2. **Jim publishes the shelf folder** beside the web app's static files (`docs/HOSTING.md` ›
   Timetables). The app's built-in list address is `TIMETABLES.catalogue` in
   `web/src/transit/shelf.js`; Settings › "Routing, transit and place-name servers" ›
   **Timetables address** replaces it on a device.
3. **A person opens Settings › Transit › "Timetables for a city".** Only then is the list read
   (one small request to the timetables host — not in the background, not at start).
   Each city not yet on the device: **"Get Paris · Île-de-France timetable · 2.2 MB"**, its window
   and its credit.
4. **Get** downloads that one file (progress shown), checks its length and SHA-256 against the
   list, and only then stores it (Cache Storage `eumaps-timetables`) and points the shelf's record
   at it. If anything fails — no connection, a cut-off download, a wrong checksum — nothing changes
   and the row says so. The city is then planned offline exactly as before (the transit worker
   reads its file from Cache Storage itself).
5. **The city's row** (Settings › Transit): `Paris · Until 17 Dec`, its size and credit, **Remove**,
   and **Keep up to date** (off). In its last 7 days: **"Ends 17 Dec — Refresh"**; after its last
   day: **"Ended 17 Dec — Refresh"**; when a list read on a tap shows a newer bake: "— a newer one
   runs to …" with Refresh. **Refresh** reads the list (a tap) and fetches the newer file the same
   checked way; the old copy is used until the new one is whole, then deleted. "No newer timetable is
   on the list yet; this one stays" when there is none.
6. **Keep up to date** (per city, OFF by default): when on, at most once a day at start the list
   is read and that city's newer file fetched (checked, same as Refresh). Only for the person who
   switched it on, only for that city.

Paris is treated like any city — and it is the test case: IDFM's feed covers about four weeks, so a
Paris timetable ends within a month of its bake and its row says so; it is never refreshed for
everyone.

### Pieces

| Piece | Where |
|---|---|
| Shelf (catalogue, download + check, replace-when-whole, remove, keep up to date, the row's dates) | `web/src/transit/shelf.js` |
| Engine reads a kept city by its key (the page passes the shelf's list; the worker reads Cache Storage) | `transit/engine.js`, `transit/worker.js` |
| The list's minutes follow the shelf | `travel.js` `setCities` |
| Settings › Transit rows and picker | `ui.js` `renderTimetables`; actions in `main.js` `timetablesView` |
| Service worker never sweeps the shelf's cache | `web/sw.js` (`KEEP`) |
| Catalogue + versioned files; refuses `bake/out` | `bake/bake_transit.py` (`write`, `drop`, `end_day`) |

Tests: `tests/test_bake_transit.py` (catalogue, file named by its hash, size/hash match, the end
day, the old file of a city replaced, `bake/out` refused); `tests/run.html` "transit: city
timetables on demand (the shelf)" (nothing asked until the picker, catalogue read once, checked
download, a corrupt refresh refused with the old copy kept, a whole one replacing it and the old
bytes deleted, an older bake not offered, the window's words, keep up to date off → nothing asked /
on → once a day, stray files swept, Remove, a list that cannot be read); and
`tests/transit.app.test.html` (none on the device at first, setting the address reads nothing,
the picker offers "Get Town timetable · 1 KB", Get, "Until 29 Nov" without Refresh, "Ends 29 Nov"
with Refresh a week before, the whole journey flow on the downloaded city, Remove takes "By transit"
away).

**Not yet:** the shelf is not published anywhere, so on a phone the picker says the list could not
be read until Jim publishes it (or sets another address). Not run on a phone (Cache Storage
under the WebView's asset origin, the worker reading it there).

### Transitous

Transitous (a volunteer-run MOTIS) serves **open-source, non-commercial** apps that identify
themselves with a contact, are light on it, and link to `transitous.org/sources` (its terms as read
on 2026-11-17 for `ROUTING.md` §12 — not re-read since; nothing was fetched from it). eumaps fits:
it is open source and non-commercial (Jim, 2026-11-19), it asks only on a tap with the live switch
on, one request per journey, kept 60 s, one in flight, a failing server set aside for 2 → 30 min.
The credit line under live times reads "Timetables through this server — for Transitous:
transitous.org/sources · © OpenStreetMap contributors" (`ROUTE.services.transit.credit`).

**Identification:** ONE constant, `TRANSITOUS_CONTACT` in `web/src/route.js` — set 2026-11-20 to the
address Jim gave for it (the project's contact, never the person's); Settings › Transit names it.
`TRANSIT_CLIENT` builds the line `eumaps/0.1 (open source, non-commercial; contact: …)`. A web page
cannot set its own User-Agent, so the Android app takes that line from the page at start
(`EumapsAndroid.transitClient`) and sends it as the User-Agent of GET requests to
`api.transitous.org` only (`MainActivity.transitous`; any failure answers 502, which the page reads
as a busy server and keeps the scheduled times). On the web build Transitous sees the page's address
(Referer): the hosted page should name the same contact.

---

## The city you are in; journeys worth taking; the route stays (2026-11-20)

Jim: "eumaps download local city for everyone and unless saved remove after like a bit outside the
city without returning." / "eumaps directions are absolutely unhinged, it had me walk to a place take
a bus a stop away and walk back essentially … and the route should stay on the map so you can look at
it and explore it and see where stops are". This partly overturns › Per city, on demand: the city
the person is IN now comes by itself.

### The city you are in (`Shelf.here`, `cityHere` in main.js)

- Looked at when a location fix arrives (location is still only started by the person's tap), at
  most every 5 min. Nothing about the position leaves the device.
- The kept-on-device city whose box holds the position is marked "last here" (written at most
  hourly). Of overlapping boxes the smallest wins.
- No city here on the device: the catalogue is read — **at most once a day**, and only with a known
  position — and the city whose box holds the position is downloaded and checked exactly like Get.
  One city at a time, on any network; a quiet status line says "Getting the Leipzig · MDV timetable
  (0.6 MB) for journeys here…" and then that it is on the device and goes after 14 days away.
- Such a city is **not kept**: `TIMETABLES.awayDays` (14) days after the person was last in it, it
  is removed (file and record). Its row: "Got because you were here. Removed after 14 days away —
  last here 12 Nov" (or "you are in it now"). **Keep on this device** (a checkbox on every row)
  saves it; a city got by hand from the picker is kept from the start; older records count as kept.
- While the person is in a city, **in its last week (or past its end)** its newer bake is fetched by
  itself — that city only. A kept city elsewhere refreshes on Refresh, or daily with "Keep up to
  date" (offered for kept cities).
- A city the person removed by hand is not fetched again by itself for 14 days.

### Journeys worth taking (`raptor.js`: `neededGain`, `worthTaking`, `pointlessRideAt`, `tidy`)

The absurd itineraries came from RAPTOR returning the earliest arrival *with a ride* and nothing
comparing it to walking (from 150 m past one stop to 150 m before the next: "walk 150 m back, one stop,
walk 150 m back", 7½ min, against a 4-min walk — reproduced in the tests). Now:

1. Walking straight there (straight line × 1.3 at 4.8 km/h) is the baseline, always computed. The
   search is bounded by it (`forward`/`backward` take a `bound`), so nothing slower is even built.
2. A journey must gain at least **max(3 min, 15 % of the walk) + 2 min per extra boarding** over
   walking — leave-at: arrive that much sooner than walking from the asked moment; arrive-by: leave
   that much later (`TRANSIT.minSaveSec`, `minSaveShare`, `boardSec`).
3. Every ride must beat walking its own stretch — from when the person is at its stop to the next
   stop they board, or the end — by 2 min (`minRideSaveSec`).
4. Tidy: fewer changes win unless more changes gain 5 min per extra change (`slackMs`); walking
   metres are a count (a journey walking 50 m+ less is not dominated by one only as fast).
5. The list's transit minutes use the same least gain (else on foot).

When nothing is worth it, the card says "Walking is the way: about N min…" and the walk is drawn
from the street map on the device (if there is one; nothing is asked for it).

### The route stays on the map

It used to be cleared whenever the list's starting point changed (`originKey`: the map centre after
the app's own fit-to-route, or a location fix a metre away), and when the card closed. Now a drawn
route (transit, on foot, by bike) stays while the map is panned and zoomed, the card closes or another
place opens; it goes only by the **route pill** on the map (bottom left: line chips, times, place;
× closes it; a tap brings its place's card back), by Clear route in the card, or when a new route
replaces it. Boarding / alighting stops are rings labelled "08:02 West"; stops passed are small dots;
a tap on any stop opens a bubble with its name (platform), the line → headsign, and the time there.
Choosing another alternative redraws it.

Tests: `tests/run.html` "transit: a ride has to be worth it", "transit: the city you are in comes by
itself, and goes after two weeks away"; `tests/transit.app.test.html` (the pill, labels, a stop's
bubble, the route surviving card close + map move + new starting point, walking wins for arrive-by
08:30, the city-you-are-in download and Keep); `tests/app.test.html` (closing the card leaves the
route; the pill's × removes it).


---

## Following a route; a city's own live feeds (2026-11-21)

Jim: "light turn-by-turn navigation, doesn't have to be crazy … the map follows your position,
the part already travelled drawn as passed … remaining time and arrival time update" and "delays
and cancellations — up-to-date info for timetables … live vs scheduled, and the age of the data".

### Following (`web/src/nav.js`, `startNav` / `navStep` / `drawNavPill` in main.js)

- **Start** sits on the route's pill (bottom left of the map) for any drawn way: on foot, by bike,
  a transit journey from the device or from a server. It uses the fixes the location dot already
  gets (the same permission as ◎; nothing new). The watch stops when eumaps goes to the background
  (as before) and following resumes in front; it ends with Stop, the route's ×, Clear route, a new
  route, or after `NAV.maxMs` (4 h).
- Each fix is snapped to the drawn way (searching forward from the last position, so a way that
  doubles back is not skipped; progress never goes back). The part behind is drawn grey over the
  way (`eumaps-nav-passed`). Walk/bike: minutes left = metres left at the route's own pace,
  arrival = now + that. Transit: the arrival is the journey's (live where live times are known).
- **Off the route**: farther than 45 m on foot / 60 m by bike / 250 m on a ride drawn stop to stop
  (or 1.2 × the fix's accuracy, when more), for 3 fixes and 12 s → "Off the route (N m away)" and
  **Route again from here** — one tap, the same asks as any route; the new way is followed in turn.
- **Transit**: the pill says the leg — "Walk to West · Tram 1 leaves 08:02 (in 6 min), platform 2",
  "Wait for Tram 1 → East · 08:02 (in 2 min)", "On Tram 1 · get off at Centre (1 stop, 08:04) ·
  then Bus 22 08:11, platform 2", "Walk to the place" — and a ride missed (still before its stop a
  minute after it left, by its live time where known) offers "plan again from here".
- The map keeps you in its middle until a hand moves it; then **Recentre**.
- Tests: `tests/nav.test.js` (in the engine suite), `tests/route.test.html` (bike route on the
  device, off the way, routed again, arrived), `tests/transit.app.test.html` (the legs, Recentre,
  off the way and planned again from where you are).

### A city's own live feeds (`transit/gtfsrt.js`, `rtlive.js`, `realtime.js`)

- **Source**: GTFS-Realtime trip updates and service alerts published by the city's operator,
  named per city at bake time (`bake_transit.py --rt-trip-updates/--rt-alerts/--rt-feed/--rt-header/--rt-source`;
  HOSTING.md §6a). Each kind may be several feeds (the flags repeat; the catalogue's `tripUpdates` /
  `alerts` are one address, as before, or a list); one feed carrying both is listed under both. Chosen over asking Transitous for boards because the feed carries the SAME ids
  as the timetable baked (trips, stops, routes) and the phone sends nothing about the person or the
  journey — it downloads the whole feed like any visitor. Transitous stays for journeys where no
  feed exists (its off-by-default switch, one request per tap, stops only).
- **When**: while a journey from the device, a stop's board or a followed transit route is open —
  at most once a minute per feed, one request at a time per feed (a city's several feeds side by
  side, each under its own minute and set-aside; a feed listed under both kinds is ONE request), a
  failing feed left alone 2 → 30 min,
  nothing offline, never in the background. Settings › Transit › "Live times from a city's own
  feed" (ON: nothing is sent, and which cities have feeds is Jim's choice when he bakes).
- **Reading**: a small protobuf reader of our own (`gtfsrt.js`; only the fields used, unknown ones
  skipped, negative delays, `scheduled_time`). A city's feeds are merged in the engine: every feed's
  trip updates in one index, each alert once (same id, or same text and targets, in two feeds = one).
  Trips are found by the FNV-1a hash of `trip_id` (`trKey`) and the update's `start_date` (another
  day's update is not today's). An update WITHOUT `trip_id` (as the GTFS-RT spec allows; HSL) is
  matched by `route_id` + `start_time` + `start_date`, and `direction_id` where both the feed and
  the timetable say it (`trDir`, baked with the feeds); failing that, by one of its stops and the
  scheduled time there (`scheduled_time`, or `time − delay`). Either way every stop the update names
  that the timetable knows must be on the trip's pattern (`updateFor` in rtlive.js). Stops by
  `stop_id` (a feed giving only `stop_sequence` is read as positions). A delay holds from the stop it is given for until the
  next update (the GTFS-RT rule); `CANCELED`/`DELETED` trips are cancelled; `SKIPPED` stops say "not
  stopping"; `NO_DATA` is scheduled. Alerts count when in force now and naming a line, a stop (or its
  station) or a trip of the journey / the board, or the whole network.
- **Shown**: per row of a board "+3" / "on time" / "cancelled" (struck through) / "not stopping",
  and nothing on rows the feed says nothing of; per leg of a journey "+4 min", "cancelled",
  "connection at risk", "Arrive (live 08:20)"; the alerts above (text in the phone's language where
  the feed has it, details behind "More"); and one line: "Live times from Town Transit's own feed,
  40 s old" — "— the feed has not been updated lately" past 5 min — or "Scheduled times — the city's
  live feed needs a connection / answered 503 / could not be read". The follow mode reads the same
  live arrival and live departure times.
- **Identifying ourselves**: the Android app sends every feed request with User-Agent
  `eumaps/<version> (+https://jimbonesgit.github.io/eumaps-layer/)` (OVapi and ZDiTM ask for one;
  the app and its page, nothing about the person) and the headers the city's catalogue entry asks for
  (`realtime.headers`, a closed list — today only `ET-Client-Name`; Entur's feeds get
  `ET-Client-Name: jimbonesgit-eumaps`, added by the baker for `api.entur.io`). The page's own GET
  stays plain in the app (no CORS preflight); the web build cannot set a User-Agent and sends the
  catalogue's headers itself, which costs a preflight the operator must allow.
- **Unverified**: no real feed has been read (none may be fetched from the dev machine): feed
  sizes on a phone (big cities' trip updates run to several MB — the minute's limit and the
  on-screen-only rule keep that bounded, but it is mobile data), operators whose trip ids differ
  between their GTFS and RT feeds, CORS on the web build. Tests: `tests/realtime.test.js` (reader,
  overlay on the made-up town, fetcher, words, card), `tests/transit.app.test.html` (the journey
  and a board, live, in the real app; the switch).
- **Which cities (researched 2026-11-21, Jim: "the biggest cities globally to start, then Germany,
  then Europe")**: `bake/feeds/catalogue_sources.json` (90 rows: addresses, keys, licences,
  whether phones may fetch, sources); `bake/fetch_and_bake.py` (Jim runs it) downloads and bakes a
  city with its feeds only when its row is `ready`; HOSTING.md §6a lists the feeds that need a relay.
  Gaps in the engine this research found — closed 2026-11-21 (tested on hand-written fixtures only:
  `tests/test_bake_transit.py` writes `rt/combined.pb`, read by `tests/realtime.test.js` and
  `tests/transit.app.test.html`):
  - **HSL (Helsinki)** trip updates carry no `trip_id`: now matched by route + start time + start
    date + direction (above). The catalogue row stays `unclear` until one real HSL feed has been
    checked against a baked HSL timetable (that its `start_time` is the first stop's departure, and
    its `direction_id` the GTFS one).
  - **Several feeds per kind**: the catalogue takes lists. OVapi now lists `trainUpdates.pb` beside
    `tripUpdates.pb` (that address is inferred from the publisher's naming — check it), New York
    lists its 8 subway feeds (still needs a relay: terms). Kraków stays two cities (bus and tram come
    as two static zips; the baker takes one). Sydney and Melbourne still need keys.
  - **Trip updates and alerts in one feed** (gtfs.de `realtime-free.pb`, Tisséo `GtfsRt.pb`): listed
    under both, fetched once, its alerts read (Tisséo's `Alert.pb` too; the same alert is shown once).
  - **Courtesy headers** (OVapi, ZDiTM: User-Agent; Entur: `ET-Client-Name`): sent by the Android app
    (above).
