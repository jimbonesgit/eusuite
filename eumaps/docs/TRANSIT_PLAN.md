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
| Bake | `bake/bake_transit.py` | GTFS zip → `bake/out/food/transit/<id>.bin` + `index.json`. Stops (platforms) under their station, routes (names, kind, colours), patterns split so no trip overtakes another, trips as (first departure, shared time profile, service, headsign), services as one bit per day of the window, footpaths from `transfers.txt` (type 2 times, type 3 forbidden, station rows applied to their platforms) plus walking links to the 12 nearest stops within 300 m. Byte-shuffled typed columns, gzip — the walk graph's conventions. The file format is in the script's docstring; `decode()` is the reference reader. |
| Timetable | `web/src/transit/timetable.js` | Reads the file into typed arrays; builds stop → (pattern, position), reverse footpaths, a 250 m grid for "stops near a point"; local time in the city's zone (`localOf`, `momentOf`). |
| Router | `web/src/transit/raptor.js` | **RAPTOR** (round k = at most k vehicles): earliest arrival from a POINT to a POINT, depart-at or arrive-by (backward rounds), up to 5 vehicles, the Pareto set time × changes per run, three runs for later (earlier) alternatives, `tidy` drops repeats and journeys beaten on every count (a journey with more changes must gain ≥ 2 min). Trips of the day before / after are offset by ∓ 24 h, so night journeys work. `reachMany`: one forward run → minutes to every listed place (or on foot when quicker). |
| Engine + worker | `transit/engine.js`, `transit/worker.js` | Finds the city whose box holds the points, loads its file once, plans in a Web Worker (`TransitClient`, falls back to the page like the walk `Sweeper`). |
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
      --source "Mitteldeutscher Verkehrsverbund (MDV), mdv_mastscharf_gtfs.zip|https://www.mdv.de/service/downloads/|CC BY 4.0 DE|2026-11-18" -o bake/out
    bake/.venv/bin/python bake/bake_transit.py data/gtfs-src/paris/idfm_gtfs.zip \
      --id paris --name "Paris · Île-de-France" --days 60 \
      --source "Île-de-France Mobilités, IDFM-gtfs.zip|https://transport.data.gouv.fr/resources/80921|Licence Mobilités (ODbL-based)|2026-11-18" -o bake/out

`--start YYYYMMDD` fixes the first day (default today). The feeds live in the gitignored
`data/gtfs-src/`. Any GTFS feed works the same way; the stop_times file must be grouped by
trip (the baker checks).
