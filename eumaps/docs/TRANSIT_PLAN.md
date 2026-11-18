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
