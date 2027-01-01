# eumaps — decisions

Where `SPEC.md` left a choice open, or where building it changed the plan.
Dated so later readers know what was known when. The owner can overturn any
of these; the code is arranged so each is a small change.

## 2027/01/01: the recorder goes by movement, and a day is drawn as a way (T75)

Jim: "routes are ugly blocky miss things … just be smarter … let it do intelligent stuff if the gps is on". No notification,
no foreground service, no new permission, no matching to streets.

What a closed app gets, read in Android's source (main branch, January 2027) and documentation:
- `LocationProviderManager`: a closed app's request has its interval raised to 30 minutes (`DEFAULT_BACKGROUND_THROTTLE_INTERVAL_MS`),
  and only its interval. The smallest wait and distance stay as asked, with up to 30 s let off the wait. So a passive
  request hears every fix another app causes, as often as they come. Android's documentation says so too.
- `GeofenceManager`: proximity alerts are held to 30 minutes as well, so they notice leaving no sooner.
- Batched delivery gives more fixes only through Google's Play services. A list handed over is read whole here anyway.

Built on that:
- The passive request lets through a fix every 5 m on the move, 25 m at rest (was 2 minutes and 50 m). eumaps' own asks for satellite quality on the move
  and for Wi-Fi and masts at rest (`Movement.kt`: 40 m away, or well beyond what the fixes may be wrong by, is movement; five minutes in a spot is rest).
- Kept as it came: only the same fix heard twice, or a second within two seconds, is left out (was: any within 30 s and 10 m).
- `web/src/trail.js` reads a day for the map, old days too: impossible and useless fixes left out, stays gathered, the line
  smoothed by each fix's accuracy, gaps dashed. The files do not change.
- **What it cannot do:** closed, with nothing else using location, Android answers about twice an hour. That is a few good
  points, not a way, and eumaps says so. Google Maps has Play services' sensors and is not held back.

## 2027/01/01: where you are is in the first picture (T81)

Jim: "gmaps opens and shows where you are nicely right away and eumaps takes forever to find you". The mend of 28
December read the phone's last known place early but could not show it: the dot is a layer of the map, and the map was
made only after all of the page's knowledge was read, then waited for its style from the network. With no network, or a
slow one, there was no dot however well the phone knew the place.

- **`web/src/first.js`** runs right after the map's box in index.html, before the map library and the modules. It asks the
  app (`lastPlace`, a direct answer) and draws the same dot where the map will have it, with its circle and its age. The
  map opens on that place and keeps this dot on it until its own layer is drawn. Where the phone knows no place (just
  restarted) the last one eumaps recorded or showed stands in.
- **The phone is asked when the app comes to the front** (`MainActivity.onResume`), not when the page is ready to ask.
- **The map is made first** in `boot`, so that its style and tiles are on their way while the knowledge is read.
- **Honest**: the circle is as wide as the phone said; a place more than about two minutes old is paler and says its age.
  A fine old place gives way to a rough new one once a walk could have left its circle (`worthTaking`, `HereNow.best`).
- **The map is never pulled back** from where a hand moved it, before the place came included.
- Opened on a link, or back within half an hour: the dot comes as well, the map stays.
- Measured with `tests/opening_times.py`, the processor slowed six times: the place was on the screen after 3.9 to 5.6 s,
  now after 0.3 to 0.6 s, the same with no network at all. Not measured on a phone.

## 2026-12-28: what is held is shown at once, and a new city fills itself

Jim: "takes forever to find me", "search this area" with nothing searched, "Why can't filters work in a new
city?", "only ask openstreetmap once with search BUT SHOW IF THERES CACHED PLACES".

- **Typing** lists the places the device already holds, by name, kind or cuisine (`suggest.js`), and asks nobody.
  Enter is the search and asks once (and once more for the wider ring when too little was found, 2026-12-17).
- **Your place**: the Android app hands over the phone's last known place at once (`HereNow.kt`), then every
  provider is asked for a new one and the dot moves to it (`whereami.js`). No new permission.
- **"Search this area"** is offered only while there are words in the search field.
- **A new city**: hours and cuisines come only from OpenStreetMap, never from the map's own tiles, so filters had
  nothing to go by. With nothing searched, ground the device has never held is now asked for once the map has
  rested on it for 1.5 seconds (`askRested` in `main.js`): from zoom 12 in, one request at a time, with the same
  set-aside for a server that refuses. Ground once held is not asked for again this way, however old.

## 2026-12-20: one colour per kind of place, and a place found by its name

Jim: "eumaps should keep it's colour scheme for place types consistent with searches and filters so it's
easy to keep track" and "searching for specific place slightly outside map area or if a good fit should find
it, it's a bit janky rn still".

**Colour says the kind, and nothing else does** (`markers.js`: `categoryOf`, `kindColor`, `CATEGORY_COLOR`).
Until now a search painted its ten first answers red-orange, which is the colour of bars, and the rest dark
amber; so a café changed colour the moment a word was typed. Now each thing has its own channel:

| Said | By |
|---|---|
| the kind of place | the hue, always the same: on the map, in a row, on the card, on chips, in Filters, in the summary, in the legend |
| open, hours unknown, closed | full dot, half filled, empty ring (`FILL`) |
| where it stands in the list | size and glow (`DOT`) |
| its card is open; known only from Google | a ring around the dot: cream; violet (`RING`) |

The five food colours are as they were. Beyond food there are three more, so that they can be told apart too:
travel (blue), sights (pink), errands and shops (teal). A kind with no group is a warm grey.

**A name typed is looked for as a name** (`search.js nameFit`: the whole name, a name that holds it, the words
turned round or with the kind, street or town beside them, a letter or two wrong). What was wrong: after the map
had been moved a little with nothing typed, the next search looked in exactly that picture and never further, so
a place two streets out was not found even with Enter; a letter wrong found nothing; a match out of the picture
did not move the map; and the words that happened to be known ("trattoria") filled the list with other places.

- While typing, nothing is sent and the map never moves. What the device holds just beyond the search is listed
  first, "By that name, nearby" (or "Close to that name, nearby"); a tap goes there.
- Enter, and one best fit outside the picture: the map goes to it, its card opens, and **Back to where you were**
  puts back the map, the words and the list. A hand on the map meanwhile wins: then it stays.
- Nothing fits: the list says so ("Nothing called … within 2.8 mi") and offers the next step out, 15 km, then
  40 km (`area.js NAME_REACH`), one request a tap (LIVE_DATA.md §9). Places with only part of the name stay
  below, under "With only part of that name".
- While a finger is on the list nothing in it is replaced; scrolled into it, the top row stays where it is.
- A word is learned only with a kind chosen for it (`teachWord`).

## 2026-11-21 — following a route, live feeds, leftovers, compare, the public host

Jim's list: light turn-by-turn; delays and cancellations; three leftovers; compare two places
(low priority); the public host `https://jimbonesgit.github.io/eumaps-layer/` (never `the private account`).

- **Following a route** (docs/TRANSIT_PLAN.md › Following): **Start** on the route's pill. The map
  follows you, the passed part is grey, minutes left and arrival worked out again on every fix, off
  the way (45 m on foot, 60 m by bike, 250 m on a straight-drawn ride; 3 fixes, 12 s) offers "Route
  again from here" (a tap; the same asks as any route); transit says the leg, the stop to get off at,
  stops left and the next change, and a missed ride. Choices: no voice, no screen-on lock, no
  background following (the location watch already stops in the background — following resumes
  in front); a hand moving the map stops the camera following ("Recentre"); following ends by itself
  after 4 h. Nothing new is asked for: the fixes are the location dot's.
- **Live feeds**: a city's own GTFS-Realtime (trip updates, alerts), named per city at bake time
  (`--rt-trip-updates`, `--rt-alerts`, `--rt-source`; HOSTING.md §6a; docs/DEVELOPER_STEPS.md step 8), read on
  the phone while a journey / a board / a followed route is open, at most once a minute. **On by
  default** (Settings › Transit › "Live times from a city's own feed") — overturnable in one line
  (`transitFeeds` in main.js prefs): nothing about the person is sent, and Jim chooses which
  cities carry feeds. The feed comes before the journey server (Transitous) where both exist; the
  server's switch stays off by default and unchanged. Every live mark says it is live and how old;
  everything else says scheduled. The file of a city with feeds carries a 4-byte trip-id hash per
  trip (Paris ≈ +2 MB); a city without pays nothing. Boards from Transitous were NOT built: its stop
  times are asked by its own stop ids, which the device does not have (a geocode request per stop
  would be one more ask per tap); the feed route needs none. Android: the app fetches exactly the
  kept cities' feed addresses for the page (CORS), like Transitous.
- **Open now and the summary**: with Open now (or Open for…) on, "Around here" counts only the
  open places, as the list shows them, and says "Counting only the places open now: N of the M here".
  A kind tapped in the summary does not narrow its own counts.
- **Recent places** (gear › Recent places): the last 30 places opened, newest first, with when;
  on this device only, never sent, each removable, "Clear recent places". Marked spots are not kept.
- **"By that name, nearby"**: a tap takes the map there, opens the place and searches there with
  the same words (it is a tap, so it is that search's one request where the device lacks the ground).
- **Compare two places** — concept, and the minimal version built:
  - *Built*: "Compare…" in a card's details picks it; on another place's card "Compare with
    <name>" opens a sheet with both side by side — what, distance, minutes (the list's way and
    starting point), open now, today's hours, cuisines; a name opens its card. Nothing is asked.
  - *Not built (the concept, if it earns it)*: more than two; journeys side by side (each place's
    transit journey leaving now / arriving by, with changes and walking — needs two plans, cheap on
    the device); "open on arrival" per place; diet and accessibility rows; a compare tray that keeps
    the picked places across searches; a map mode drawing both routes. Open: whether comparing
    belongs in the card or in the list (long-press rows to pick).
- **The food layer's default**: empty address = the bundled layer and `HOSTED_LAYER`
  (`https://jimbonesgit.github.io/eumaps-layer/food/`), whichever was baked later (HOSTING.md §5);
  overridable in Settings as before. The engine tests now also run with every outside host
  unresolvable.

## 2026-11-20 — starting again after a restart is the person's choice

Jim: "eumaps can be start at boot but of course always let user decide, can prompt the decision,
users should decide." When "Record where I go" begins recording, one card asks "Start again after
the phone restarts?" — No · Yes, same weight, nothing preselected — once (the phone keeps the
answer). Settings › Where I go has the switch, ghosted while recording is off. `LocationReceiver`
on BOOT_COMPLETED starts only on recording on AND an explicit yes (`shouldStartAtBoot`); undecided
counts as no. An update of eumaps (MY_PACKAGE_REPLACED) still carries on recording that was
running, and opening eumaps sets it up as before. Tests: `tests/record.test.html`.

## 2026-11-20 — transit: the city you are in, journeys worth taking, the route stays

Jim: "eumaps download local city for everyone and unless saved remove after like a bit outside
the city without returning." / "eumaps directions are absolutely unhinged, it had me walk to a place
take a bus a stop away and walk back essentially … and the route should stay on the map so you can
look at it and explore it and see where stops are right now it only shows if you tap route button
then immediately disappears." / Transitous contact: "jimbonesmail@gmail.com is the email to use".
Built (docs/TRANSIT_PLAN.md › The city you are in; › Journeys worth taking; › The route stays):

- **Contact**: `TRANSITOUS_CONTACT = 'jimbonesmail@gmail.com'` (route.js; given by Jim for this);
  Settings › Transit names it under the live switch, so the hosted page names it too.
- **The city you are in** comes by itself — overturns 2026-11-19's "nothing is fetched for
  everyone": once eumaps knows the position (still only after the person's tap on the location
  button), the catalogue is read at most once a day and the city whose box holds the position is
  downloaded (checked as before), one at a time, on any network, its size said in a quiet status
  line. It is NOT kept: 14 days (`TIMETABLES.awayDays`) after the person was last in it, it is
  removed; its row says "Removed after 14 days away". "Keep on this device" saves it; a city got by
  hand from the picker is kept. While the person is in a city it refreshes itself in its last week
  (that city only); a kept city elsewhere refreshes on Refresh or with "Keep up to date". A city
  removed by hand is not fetched again by itself for 14 days. Choices taken: any network (Jim
  asked for "everyone"; files are 0.5–2.5 MB, said in the line); the smallest box wins where boxes
  overlap; position is never sent (only the catalogue and the file are asked for).
- **Why the directions were absurd**: RAPTOR returned the earliest-arriving journey WITH a ride
  and nothing ever compared it with walking — from 150 m beside one stop to 150 m before the next it
  offered "walk 150 m back to the stop, one stop, walk 150 m back" (7½ min) against a 4-min walk;
  and the card's Route drew the first journey. Now walking straight there is the baseline: the
  search is bounded by it, a journey must gain at least max(3 min, 15 % of the walk) plus 2 min per
  extra boarding (`neededGain`), and every ride must beat walking its own stretch by 2 min
  (`pointlessRideAt`); fewer changes are preferred within 5 min per change; walking metres became a
  count in the Pareto tidy. When no ride is worth it the card says "Walking is the way" and the walk
  is drawn (from the street map on the device only). The list's transit minutes follow the same
  least gain. Test fixture: tests/transit.test.js "a ride has to be worth it".
- **Why the route vanished**: the drawn route and journey were cleared whenever the list's
  starting point changed (`originKey` — the map centre after the app's own fit-to-route, or a
  location fix a metre away), and when the card closed or another place opened. Now a drawn route
  stays until its pill on the map (bottom left: lines, times, place; × closes; a tap brings the
  card back) or Clear route takes it away, or a new route replaces it. Boarding and alighting stops
  are labelled with time and name, stops passed are small dots, and any stop tapped says its name,
  line and times.

## 2026-11-19 — transit: timetables per city, on demand; Transitous identified

Jim: "that definitely fits transitious, motif or whatever also sounded good, we def open source
non commercial and can give an email. timetables per city yes, paris is test case not to be
downloaded weekly by everyone." Built (docs/TRANSIT_PLAN.md › Per city, on demand):

- **Nothing is bundled, nothing is sent to everyone.** The two baked cities left `bake/out` (which
  rides in the APK as `./food/`); the baker now writes a SHELF, `bake/timetables/transit/`
  (gitignored), and refuses `-o bake/out`. The app no longer looks for `<food layer>/transit/`.
- **One city at a time, on a tap.** Settings › Transit › "Timetables for a city": opening it reads
  `catalogue.json` (city, window start/days/end, version, file, bytes, SHA-256, credits) from the
  timetables address — `TIMETABLES.catalogue` in `web/src/transit/shelf.js`, a setting
  ("Timetables address"). Each row: "Get Leipzig · MDV timetable · 0.6 MB". The file is checked
  (length and SHA-256) and only then stored and pointed at; the old copy stays until then and stays
  if anything fails. Kept in Cache Storage (`eumaps-timetables`, which the transit worker reads
  directly; the service worker never sweeps it); Remove takes it off.
- **No automatic refresh for everyone.** A kept city's row says "Until 16 Jan", then "Ends 17 Dec —
  Refresh" in its last 7 days and "Ended 17 Dec — Refresh" after; Refresh reads the list (a tap) and
  fetches a newer bake if there is one. Per city, "Keep up to date" (OFF by default): then at most
  once a day, at start, the list is read and that city's newer file fetched the same checked way.
- **File names carry the version** (`<id>-<first 12 hex of SHA-256>.bin`), so neither the host's nor
  the phone's caches can hand out an old file under a new catalogue entry.
- **Host:** the shelf folder is published by hand beside the web app's static files (HOSTING.md ›
  Timetables). The built-in address follows HOSTING.md §4's example
  (`https://jimbonesgit.github.io/eumaps-layer/transit/catalogue.json`) and is **not published yet**:
  until it is, the picker says the list could not be read. Jim's call: that host, or another.
- **Transitous:** eumaps is open source and non-commercial (Jim). The contact is ONE constant,
  `TRANSITOUS_CONTACT` in `web/src/route.js` — set 2026-11-20 to the address Jim gave; `TRANSIT_CLIENT` = `eumaps/0.1 (open source, non-commercial; contact: …)`. A page
  cannot set its User-Agent, so the Android app takes the line from the page at start
  (`EumapsAndroid.transitClient`) and sends it as the User-Agent of GET requests to
  `api.transitous.org` only (it makes that request itself in `shouldInterceptRequest`; any failure
  answers 502, which the page treats as a busy server). On the web build the page's address is
  what Transitous sees: the hosted page should carry the contact too.

## 2026-11-18 (night) — transit: baked city timetables, RAPTOR on the device, live delays opt-in

Jim: "I'm not an expert on transit servers; MOTIS sounds promising, as does Transitous.
Having these available offline but also live checking delays etc would be huge huge. City
for a baked timetable to try would be Leipzig; let's try Paris also for a harder challenge
that a user will likely need soon." What was built, measured and tested:
`docs/TRANSIT_PLAN.md` › Built.

**Downloaded (once each, 2026-11-18, generic User-Agent, no retries; kept in the gitignored
`data/gtfs-src/`):**

| City | File | Source URL | Size | Licence | Publisher's dates |
|---|---|---|---|---|---|
| Leipzig | `mdv_mastscharf_gtfs.zip` (stops per mast/platform) | `https://www.mdv.de/media/file/ec70a5a9`, linked from `https://www.mdv.de/service/downloads/` (Open Data) | 15.4 MB | **CC BY 4.0 DE** (as the download page states) — credit "Mitteldeutscher Verkehrsverbund (MDV)" | feed version 2026-11-13, valid 2026-11-12 – 2027-11-11; updated about weekly |
| Paris | `IDFM-gtfs.zip` | `https://www.data.gouv.fr/api/1/datasets/r/413988ed-d340-467b-8be2-7b999fcd207a` (transport.data.gouv.fr resource 80921, "Horaires prévus sur les lignes de transport en commun d'Île-de-France (GTFS Datahub)"), redirecting to `https://eu.ftp.opendatasoft.com/stif/GTFS/IDFM-gtfs.zip` | 113.7 MB | **Licence Mobilités** (IDFM's ODbL-based licence; the Mobility Database lists the older entry as ODbL 1.0) *(verify the exact attribution wording on IDFM's page)* — credit "Île-de-France Mobilités" | last-modified 2026-11-18 15:24 GMT; services 2026-11-18 – 2026-12-17; republished about twice a week |

Not used: Leipzig's own LVB feed on opendata.leipzig.de (last published 2022-12-28, stale);
the national DELFI feed (needs a login at opendata-oepnv.de) — MDV covers Leipzig and its
region (S-Bahn Mitteldeutschland, Halle, LVB trams and buses) without one.

Chosen while building (each small to overturn):

- **RAPTOR, not CSA**: rounds give the "time vs changes" Pareto set for free, arrive-by is the
  same rounds backwards, and one forward run gives minutes to every listed place. Checked
  against a brute-force search on a made-up network (393 identical cases).
- **The whole feed area is baked** (MDV area, all of Île-de-France), not a city box: the sizes
  allow it (0.56 MB and 2.24 MB gzip) and a trip to Halle or Versailles works. `--bbox` cuts
  when a feed is too big.
- **Window**: 60 days from the bake date, cut to the feed's end (Paris: 30 days). Trips are
  stored once, so the window costs one bit per service per day.
- **Walks are estimates** (straight line × 1.3 at 4.8 km/h, the app's stated estimate) for the
  way to and from stops and for walking links the feed does not time itself; access/egress
  stops within 1 km (2 km if none), at most 80. The baked walk graph could replace this in
  baked regions later.
- **Ride lines drawn stop to stop**: no shapes are baked (MDV has none; IDFM's would add ~10 MB).
- **Minutes by transit on the rows are a third minutes mode** ("By transit"), offered only where a
  baked city covers the starting point; elsewhere it falls back to on foot. Leaving now; no live
  data in the rows (live is for one journey, on a tap).
- **The first journey shown** is the earliest arrival (fewest changes on a tie); arrive-by: the
  latest departure. A journey with more changes is listed only if it arrives ≥ 2 min sooner.
- **Live delays: a switch, off by default** (Settings › Transit). The switch is the agreement:
  the words beside it say what is sent to whom (the journey's first and last STOP and its time —
  never the person's position, the place, or an identity). With it on, opening a journey (a tap)
  sends ONE `plan` request; the answer is matched to the offline journey by line name, scheduled
  departure and stop; every failure leaves the scheduled journey, quietly. Withdrawing the
  server's agreement in Settings also switches it off.
- **Transitous as the default live server — only once the person switches it on.** The transit
  slot's address stays empty; `liveServer` uses Transitous when the switch is on and no other
  address is set. This is a softer default than 2a's (where "Use Transitous" is a separate
  button) and is **Jim's call** to confirm, given Transitous's conditions below.
- **Transitous's usage terms as known** *(verify on transitous.org/api before release — read on
  2026-11-17 for ROUTING.md §12, not re-read today)*: for open-source, non-commercial apps; light
  use (more than ~720 heavy requests a day: talk to them first); identify the app (User-Agent with
  name, version, contact — a page cannot set its User-Agent; the Android app appends
  `eumaps-android/<version>`, without a contact yet); credit the data with a link to
  `transitous.org/sources` (the live credit line says so); best effort, may stop serving anyone.
  eumaps keeps to "reasonable rate" by construction: one request per tap, 1.5 s apart at least,
  one in flight, answers kept 60 s, a failing server left alone for 2 → 30 min.
- **Data placement — recommendation: download on demand, from our own static host; bundle at
  most one.** Today `bake/out` rides in the APK, so both cities are in it (+2.8 MB; the APK
  is 94 MB with the walk graph). Timetables go stale (Paris's feed covers four weeks), so a
  bundled one is out of date within weeks of a release. Better: a per-city file on the same
  static host as the food layer (HOSTING.md), re-baked on a schedule (weekly for IDFM), which
  the phone downloads when the person opens Settings › Transit › "Get Paris" or when a search
  lands in a city with a timetable (one file, shown size, on a tap) and keeps like a kept area;
  the app already reads `<food layer>/transit/index.json`. Nothing was uploaded anywhere.
- Never run against a live transit server: every server answer in the tests is scripted from
  MOTIS's documented shape.

## 2026-11-17 (late) — place names local first; the country found on the device

**Jim, 2026-11-17:** "eumaps: your language for display but prioritize
listing in local language; local stuff should be preferred over nonlocal,
but user won't always know local of course."

- **Read as:** the app speaks the reader's language (interface, kind names,
  reasons — unchanged); a *place* is listed under its **local name** first
  (the plain `name`), with `name:<reader's language>` beside it as the help
  when OpenStreetMap has one that differs — "Thomaskirche · St. Thomas
  Church". This reverses the order built earlier the same day (reader's
  language leading).
- **"User won't always know local":** where the local name is in a script
  none of the phone's languages uses, it still leads, and a readable form
  always stands beside it when OpenStreetMap has one (reader's language →
  `int_name` → romanisation → `name:en`), drawn as strongly as the local
  name: "東京駅 · Tokyo Station". Readability is judged by scripts
  (`canRead`), strictly: an Arabic-only phone is not assumed to read Latin
  letters, so in Leipzig it shows "Thomaskirche · كنيسة القديس توما" with
  both strong; a phone with Arabic *and* English shows the Arabic name as
  the quieter help. Nothing is invented: no other form in OpenStreetMap →
  the local name alone.
- **Everywhere the same** (`displayNames`): rows, strip, card title, "Go
  there" rows; map labels are the local name; share text is "local
  (readable)"; Google Maps and `geo:` get the local name. The online name
  search now asks for `namedetails` so its rows can lead with the local
  name too (one more parameter in the same one request). **Not done:** the
  baked gazetteer keeps a town's other names only as one string of words
  for matching, so its "Go there" rows show the local name alone until the
  bake stores them by language.
- **Order:** of name matches of equal strength (same tier, score,
  prominence), a match on the local name lists above a match on another
  language's name — done as a reordering *within* the positions those equal
  places already hold, so no other result moves and a food search is
  untouched (the regression pin stays green). Not applied to "nearest" or
  "Google" order: those were asked for as such.
- **The country lookup no longer asks a server by default.** Until now every
  searched area sent its middle to Nominatim (reverse) — unasked — while the
  name *search* on the same service had been made opt-in that morning. Now:
  (1) a baked layer's own record of its regions (`bake.py --region
  sachsen=DE-SN:Saxony`, `index.regions`; the existing bake was stamped with
  `--stamp-regions`, no re-bake); (2) a **country grid carried with the
  app** — `web/data/country_grid.bin`, 369 kB, cells of 1/64°, built by
  `bake/bake_countries.py` from the timezone boundaries already inside the
  baker's `timezonefinder` (OpenStreetMap-derived, ODbL) and tzdata's
  `zone.tab`; nothing downloaded; (3) only where a person has set a
  place-name server, left it on **and agreed to it**: its reverse lookup,
  middle of the area rounded to 0.01°, once per 0.25° cell, kept a year,
  through the same queue, gap and set-aside as the name search. The ask and
  "What leaves this phone" now say so.
- **Chosen, for Jim to overrule:** (a) with the service on, it is asked
  for the *region* even where the grid already knows the country — the grid
  has no regions, and a regional kitchen is "local" by region; set
  `regionService` to answer only without a country if that is too much.
  (b) The Overpass `is_in` fallback is **gone**: it was a second, expensive
  request beside a search, and with the grid it would have become the
  ordinary path for everyone without a name service. (c) Someone who agreed
  to the name service under this morning's wording ("not where the map is")
  is not asked again; the build had not left the development machine.
- **Without a region code** (sea, a missing grid): no sign words, no country
  rules for things, nothing marked "local", opening hours on the phone's
  clock — the search itself is the same. README › "Where the map is".
- **Limits:** the grid is right to about a kilometre of a border; a state
  smaller than a cell (the Vatican) is its neighbour's; outside a baked
  layer and without a name service only the *country* is known, so
  "local" food is judged by country (a Bavarian kitchen is not marked local
  in Munich until one of the two knows the region).

## 2026-11-17 (night) — beyond food: a map that finds places, and a knowledge layer for all of it

**Jim, 2026-11-17:** "We can have more non-food integration a bit better,
like searching known big places and museums or shops for example. It's
worth expanding out of food a bit to be generally useful as a maps app
finding places. But of course the main use case / audience target is better
food finding; it just should accomplish the other minimal requirements to
be a functional maps app, self-standing, in addition to that dedicated
work." And: "While at it, the knowledge layer can understand basics about
non-food stuff too; the intelligence of the knowledge layer is valuable
beyond food. Food is the most complex so took the most dedicated work, but
synonyms and likely spots and the value of knowledge extends past and is
worth building out across categories." On outside services: acceptable "if
transparent, limited and intelligent."

What was built, and the choices made (each small to overturn):

- **One engine, not a second app.** The same search, list, card, strip,
  minutes and routes. A place that is not food carries `general: true` and
  is simply not listed until a search asks for it. Kinds, things, likely
  spots, prominence and words are data (`docs/KNOWLEDGE.md`).
- **Food stays first.** Before a search: a row of food kinds, then one
  "More kinds" (plain case plain; depth behind one More). In the sheet the
  groups run by how often they are needed — everyday needs, getting around,
  shops, sights … — never alphabetically. *Overrule:* `kinds.json` `groups`
  and `quick_food`.
- **Food searches are untouched** — rows, order, scores, reasons — and a test
  proves it against the engine without the new files. Where a word means
  both (wifi, playground, opera — 17 are pinned in the test), the food meaning stays whole
  and the other is added for places that are not food. A word that had only
  *happened* to be one word of a dish's name ("post" → Texas barbecue,
  "hotel" → Karnataka) now means the place.
- **Likely is never fact.** A thing ("sunscreen") or a facility inside
  another place ("toilets" in a station) is `Ours`, says its strength and
  reasoning, lists under "Likely" after every real answer, is a dashed badge
  and a small faint dot (4 px, 45 %) — the legend explains it. What a tag
  states (`toilets=yes`) is `OSM` and an answer. What cannot be known is
  said: a pharmacy's emergency service is not inferable.
- **Order beyond food:** match strength, then prominence for kinds people
  visit (Wikidata, Wikipedia, heritage, being a hub — coarse steps, so near
  ties go by distance), then minutes. For everyday needs nearness comes
  straight after strength: the pharmacy next door beats a famous one.
  *Overrule:* `rank` per kind or group in `kinds.json`.
- **Typing never asks a server for other kinds.** In a baked region typing
  finds them at once (the layer is on the device). Live, the status line
  says "Not on this device yet" with a **Search** button; Enter, a kind
  chip or "Search this area" is the explicit act, and what the words need
  rides in that search's ONE request (`docs/LIVE_DATA.md` §9).
- **Names.** Baked: a gazetteer beside the layer — towns, suburbs,
  villages, major named features, street names with their locality. Live:
  the place-name server, on its own tap, behind the routing agent's ask.
  **No default — opt-in, like Transitous** (Jim, 2026-11-17; for a few
  hours that day Nominatim was the built-in default behind the ask).
  `ROUTE.services.names.url` is `''` and Nominatim (OpenStreetMap
  Foundation) is its `suggest`: Settings › Getting there shows **Use
  OpenStreetMap's name search** under two lines stating its conditions, and
  the address field takes any server that answers Nominatim's "search".
  Until a person chooses one, a name the device does not know is answered
  from the baked gazetteer only, "Search place names" is not offered, and
  one quiet line under the list says where the online search is switched on
  (not shown to someone who unticked "Allow asking a place-name server").
  Why: Nominatim's usage policy (read 2026-11-17) allows requests a person
  triggers for a moderate number of users, at most one a second, cached, no
  auto-complete — all of which eumaps keeps — but it also wants an app able
  to stop using it at the operator's request without an update (here only
  the *person* can, in Settings; the operator cannot reach in), and it does
  not want its public API built into generic geocoding. Jim has not
  accepted those conditions for wider distribution, so the choice is each
  person's for their own device. The ask before the first request stays.
  An earlier "yes" to nominatim.openstreetmap.org (from the hours it was
  the default) is still listed with Withdraw, but asks nothing: no address
  is set. Pinned by `tests/general.test.js` ("the place-name server is asked
  only after the ask") and `tests/general.test.html`. The region lookup
  (one Nominatim reverse request per area, unasked) was still in place that
  night; it came under the same rule later the same day — see the entry
  above.
- **"Go there" starts afresh for a town or a street** (the name is not a
  search for the places in it) and keeps the words for a named feature (so
  "Search this area" finds it in full).
- **The baked layer carries the other kinds too, and the APK carries the
  layer** — sizes in `docs/HOSTING.md` §1b. Not baked: benches, shelters,
  bike stands, phone boxes (found live); only named or notable: parks,
  memorials, artworks, historic sites.
- **Teach eumaps this word** now works with no proxy: pick the kind, kept on
  the device. The proxy's "Ask Claude" stays for food words.
- **Left for later / not built:** kind names and labels in the interface
  are English; opening-hours knowledge is shown, never used to filter;
  Photon or another geocoder is one address away, untested; keeping a
  searched area's other kinds works, keeping a *name* search does not.

## 2026-11-17 (evening) — getting there: minutes, routes, transit

Plan and what is built: `docs/ROUTING.md`. **Jim's four decisions**
(answers to ROUTING.md §8, 2026-11-17):

1. **On device or hosted for stage 1** — "either is fine, whatever makes
   the most sense." → Built on device where a region is baked (a walk/bike
   graph beside the food layer, swept in the page), and an estimate
   everywhere else, with a hosted engine only on a tap.
2. **Regions** — "Ontario and Saxony are tested cases and both used as
   such, but remember these are test cases and the app shouldn't only work
   in these two narrow subregions." → Every feature does something sensible
   anywhere: minutes are *estimated* ("about 9 min") where no graph is on
   the device; routes and real times can be asked of a server; the hand-off
   to the phone's map apps works everywhere. The baked regions are simply
   better (measured, offline, private).
3. **Scope** — "food is the focus but no reason we can't make it more
   general too… basic other map features and utilities, no reason not to
   build in." → A long press marks any spot (the same card: minutes, route,
   hand-off); any place or spot can be the point the list is measured from
   ("Minutes from here"); the map has a distance scale. Food stays the
   centre: nothing new is in the search or the strip of the card.
4. **Sending origin and destination to a community service** — "can be
   acceptable if transparent, limited and intelligent." → Only on an
   explicit tap, for that one question; BEFORE the first request to a
   server the app says exactly what is sent to which named server (one yes
   per server, remembered, withdrawable in Settings › Getting there); the
   starting point of a times request is rounded to a ~55 m grid and places
   to ~11 m; answers are kept and reused; never in the background, never for
   every row; addresses are settings (`ROUTE` in `web/src/route.js`);
   failures are said plainly and the server is then left alone for a
   doubling while. Switched off, the same controls give the estimate and
   the hand-off.

Chosen while building (each small to overturn):

- **Minutes are a setting, shown on every row** (`prefs.travelMode`: on
  foot by default; the walk | bike pair in the list's header, the gear's
  menu and Settings all set it). The row reads "6 min · 450 m"; an estimate
  reads "about 6 min · 450 m". "Nearest" orders by minutes when there are
  minutes.
- **Speeds are plain and stated**: 4.8 km/h on foot (stairs at half),
  15 km/h by bike (10 on tracks and loose ground; pushed at walking pace
  where cycling is not allowed or against a one-way). No hills, no waiting
  at crossings. An estimate is the straight line × 1.3. All in `SPEEDS` /
  `ROUTE`; the legend states them from the same numbers.
- **The graph is baked only where food is**: the z12 tiles with a food
  place and the ring around them (`bake_graph.py --all-tiles` for
  everything). Northern Ontario's forest tracks would otherwise triple it.
- **The graph rides in the APK** with the food layer (it is in `bake/out`),
  which makes the APK larger by the graph's size (ROUTING.md §10). If that
  is too much: delete `bake/out/food/graph` before a build and host it
  instead — the app looks for `<food layer address>/graph/`.
- **Routing server default: the OpenStreetMap community's OSRM at FOSSGIS**
  (`routing.openstreetmap.de`, foot and bike). Its stated rules (one
  request a second at most, no heavy use, attribution) are kept by the
  client. **Transit server default: none.** Transitous asks apps that use
  it to be open source, non-commercial and to name a contact; eumaps'
  source is not published, so the app does not use it by itself. Settings
  offers "Use Transitous" for the person who decides it applies to them.
- **A place on a path that touches no street** (OSM has thousands: a
  footpath across a square, an indoor passage) is reached from the nearest
  way of the *connected* network; indoor corridors are left out of the bake.
- **The card keeps its shape**: Google Maps · Share · More. "Getting there"
  is the first part of the details: Walk · Bike · (Transit) as buttons
  carrying their minutes — a tap shows the way — then the same three ways
  handed to Google Maps.
- Not run on a phone, and never against a real routing or transit server:
  every server answer in the tests is scripted from the services' published
  documentation (ROUTING.md §11 lists what is verified from documents and
  what is not verified at all).

## 2026-11-17 (later) — the live path, made polite; kept areas

Jim: "it only seems to work with baked layer, not accessing real live
data, refusing my connection". Diagnosis, wire table and his checklist:
`docs/LIVE_DATA.md`. Chosen:

- **One request per explicit search**, missing tiles merged into rectangles;
  one in flight; identical requests join. This reverses 2026-10-30's
  "Overpass is hedged": asking a second server because the first is slow is
  what fills an address's slots. `lz4.` and `z.overpass-api.de` left the
  defaults (names of the main instance, to verify); `overpass.openstreetmap.fr`
  joined (to verify).
- **Fail-over only on failure**, two servers per search at most, the rest on
  a tap ("Try another server"); set-asides double (limit 2 min → 1 h) and
  persist; with all set aside nothing is sent and the status says how long.
- **The server list is a setting** (Settings › Live OpenStreetMap servers),
  defaults in `LIVE` (`web/src/overpass.js`).
- **Expired tiles are shown, then refreshed**; a tile is only ever filed for
  ground that was asked for.
- **Keep this area** (gear menu; `web/src/keep.js`): the searched area's
  tiles never expire and survive "Clear cached map data". No request. The
  map picture is not kept. Its place in the gear menu is provisional.
- **No relay through the worker** for Overpass (LIVE_DATA.md §5.3).
- `meta` stays in the query (the element date feeds the hours-staleness
  hint); the exact `out` statement that is proven live was left as it is.
- Not run against any real server or phone: every answer in the tests is
  scripted.

## 2026-11-17 — a search stays put; one place card; the list's own header

Jim, after using it on the phone (twelve points). What was chosen:

- **A search is made once.** `web/src/area.js`: an explicit act (a query, a
  chip, "Search this area", the location button, the first view of a start)
  fixes the area; `moveend` — which MapLibre also fires for every RESIZE, the
  reason raising the list used to search again — only remembers the view and
  decides whether to offer **Search this area**. The ordinary search is the
  view + 35% beyond each edge, at least 2.5 km each way; "Search this area" is
  the view exactly. "Moved away" = the middle moved 30% of the view, or a
  zoom of ¾ of a level; a size change is neither. A new query re-anchors only
  if the map was moved since. Filters and sorts keep the area. Places the
  map's own tiles reveal while panning are not added once the area's places
  have loaded. Location fixes re-measure distances only after 100 m.
- **The map is sized by `resizeMap()` only** (`trackResize: false`): a map
  folded to 0 px lost its centre when MapLibre re-measured it.
- **The map can be turned** (two fingers), reversing 2026-11-07's "north-up
  only": a north button was asked for, and it has nothing to do on a map that
  cannot turn. Tilt stays off; within 7° of north it snaps back.
- **One place card** (`renderPlaceCard`): a low strip with no scrim — name;
  kind · distance · state ("hours?" when unknown — the one absence that is
  labelled, by request); Google Maps · Share · More. Details under More.
  Share copies when nothing can share, so the slot never goes.
  "Google Maps" is tonal (FAMILY_UI §10: opens another app), not filled.
- **Google Maps hand-off** (`mapsHandoff`): see 2026-11-21 below — a name is
  never sent without a full address; else the documented pin.
  `geo:lat,lng?q=lat,lng(Label)` is offered in the Android app as "Other map
  apps" (the chooser, without eumaps itself).
- **No search on a fresh start.** "Always opens with a search for Nepali" was
  the Android app restoring its last URL on every launch. Now `start=cold` is
  appended on a fresh start and `parseState` keeps only the view; a rebuilt
  activity within 30 minutes of use (back from Google Maps) still resumes.
  The web keeps the last view in localStorage for a bare URL.
- **Tests with no network**: `tests/run_offline_app_test.sh` runs the real app
  with the MapLibre bundled for Android and every outside host unresolvable.
  The map then has no style (and no fonts): the name labels are checked only
  as far as "the map accepts the layers", never drawn.

## 2026-11-15 — real timezones, freer gestures, Toronto as the second city

Jim: use real timezone data; every gesture smooth and not overly constrained;
test Toronto (a more varied food scene, niche things hard to find), then see
what the fixes do to Leipzig and back. Ontario baked beside Saxony: 60,676
places, 1,885 bundles, 26 MB, eight minutes. `tests/battery.sh` runs a list of
searches in the real app and prints answers, first rows and chips.

**Timezones are real.** The baker stamps every bundle with its IANA zone
(`timezonefinder`, real boundaries; Ontario alone has four); the app reads
weekday, hour and month in that zone through the browser's own timezone
database (`nowIn`), daylight saving included. Outside a baked area: the
country's zone when the whole country keeps one clock
(`web/data/timezones.json`, 224 countries from IANA `zone.tab`), and only
then the sun's hour by longitude. Toronto at 14:25 read from a phone at 20:25
shows a café "open until 20:00", not closed.

**Coverage is the extract's own boundary.** The first two-extract bake used a
bounding box, which claimed everything between Leipzig and Toronto; cells of
seen nodes still claimed downtown Detroit and Buffalo, because a 7 km bundle
on a border river holds both banks. The baker now reads the `.poly` Geofabrik
publishes beside each extract (thinned to a point every 200 m, a few hundred
corners) and the app tests each tile's centre against it. Without a `.poly`
the seen-cells fallback stands, approximate at the edge.

**Gestures.** The bar between map and list takes the whole range — all map,
all list, anywhere between — and stays where it is let go (ends snap within
40 px; a tap hides and shows). Sheets follow the finger from anywhere on
them, buttons included; the body too when it is scrolled to its top
(`touch-action: pan-down` set ahead of the touch, so the browser hands
downward pulls over and keeps the upward scroll); release speed is read from
the last moments, not the whole drag; a quarter of the height or a flick
closes; the scrim fades with the pull; pulling up stretches a little and
lets go. Nine checks with synthetic pointers in `tests/app.test.html`. Not
yet felt on a real phone.

**What Toronto showed, as rules (each pinned in `tests/engine.test.js`).**
- *A dish family is not the dish.* Dishes are filed in families (poutine,
  butter tart and smoked meat together). "butter tart" returned poutine
  shops as answers. The name holding what was typed answers; a sibling in
  the name is "the same kitchen", possible.
- *A dish listed as another word for a broad cuisine asks for the dish.*
  "banh mi" (an alias of Sandwiches) answered with all 127 sandwich shops;
  "momo" with every dumpling place; "bagel" with every deli. The cuisine's
  places could have it; the cuisine's own name ("pizza", "tacos", "pho")
  stays the cuisine. banh mi: 127 answers → 7. A `cuisine=` tag that says
  exactly what was typed (cuisine=shawarma) answers, whatever the name.
- *A short word is not the start of a long one.* "momo" matched Momofuku,
  "pho" would match Phoenix. A word matches in a name as itself, with an
  ending ("Momos", "Vegane"), or — six letters and up — leading a compound
  ("Burgermeister").
- *One word of a dish's name finds the dish*: "kothu" (kothu parotta),
  "peameal" (peameal bacon) were unknown words.
- *Chips lead with what was typed, then strength, then count.* By count
  alone "cheap" and "bread" led "jerk".
- *One row per place*: the same name within ~40 m is one place (OSM's point
  and building); the fuller record stays.

**Back in Leipzig.** Same battery before and after: "pizza" 65 answers, the
Späti, Korean, late-night and coffee lists unchanged. "döner" first fell from
63 answers to 22: the alias rule above was too blunt — it demoted every
cuisine one of whose aliases is also a dish (230 of them: döner→Kebab,
jerk→Jamaican, sashimi→Sushi, ceviche→Peruvian), when those aliases are the
knowledge layer saying *the word means the cuisine*. Jim: kebab shops are
direct answers for döner, in Germany and beyond. **So the knowledge says
which styles are umbrellas** (`"umbrella": true` in cuisines.json: Dumplings,
Sandwiches, Deli, Pastry, Cake, Desserts, Pancakes, Donuts, Street food,
Small plates, Cheese, Noodles, Curry — styles gathering unrelated dishes).
Only under an umbrella does a typed dish ask for the dish alone; everywhere
else an alias means the cuisine and its places answer. döner: 62 answers
again; jerk: 29 (Jamaican places); banh mi stays at 7. A small everyday word
that is also a dish ("dal", "sub", "pan") alone in a name keeps a place
possible, not an answer ("Dal Moro's Fresh Pasta" answered "momo" through
Nepalese dal). A change tried and reverted: demoting "says only Asian —
could be Tibetan" for a dish search to related broke the pinned bibimbap
decision (broader places stay possible, nearer first).

**Speed.** 3,241 places in view in Toronto. A search was ~115 ms on the
desktop; places that say nothing about any cuisine now skip cuisine
weighing, a place's analysis is kept for the minute, and what a chip says
about a place is remembered per place: a new word ~80 ms, the same search
again (the map moved, tiles arrived) 14–22 ms.

**Known and left.** Hours in Toronto are sparse in OSM (2,468 of 3,241 places
have none). "Guyanese", "Somali", "pupusa" have no direct answers downtown —
the data, not the engine. "schnitzel" in Leipzig answers with a Knödel place
through its dish family's cuisines.

## 2026-11-13 — accuracy pass on real data (baked Leipzig, 1,243 places in view)

Measured in the real app with the Saxony bake (`tests/harness.sh` + `tests/cdp.py`),
not guessed. What was wrong, and what it is now:

**"Late night" matched 996 of 1,243 places.** `open_after:01:00` compared
against 01:00 as minutes of the same day, so every place that opens at all was
"open past 01:00". Hours before 06:00 now mean the night after the evening
(`opensAfter`); an open-ended span counts as late only when it already runs to
22:00. Late night is 239 answers, bars with real hours first.

**Hours.** Whole-month seasons are understood (`Apr-Oct: Mo-Su 10:00-18:00`,
a summer rule overriding the year-round one); dates inside a month, nth
weekdays, sunrise and week numbers still say unknown. `Mo - Fr`, en dashes,
`Mo-Fr: …`, `24/7 closed` parse. Unparsed values in Leipzig: 33 → 14 of
1,413 (the rest are free text). A closed place with a span still to come
says "closed · opens 17:30". **Opening hours are read on the places' clock**
(`nowAt`): a map more than 2.5 h of sun away from the phone's zone uses the
longitude's hour — Bangkok from Leipzig no longer reads as Leipzig time. No
timezone data ships, so this is the sun's hour, not the legal one.

**A guess on top of a suggestion is dropped.** "beer" suggests Izakaya, and
every place saying only "Asian" then "could be Izakaya" (76 of them); "döner"
listed every German restaurant as "could be Berlin". "Says only something
broader" is now for what was asked or a dish's own cuisine; a suggestion
counts where the place says it. A Späti is a shop kind, not a Berlin dish
(it suggested German, Kebab, Street food).

**Best match eases by distance.** (Superseded 2026-11-21: one rule, "Recommended" —
see the end of this file.) The search reaches 2.5 km; equal evidence at
the corner lists above equal evidence across town (up to a quarter off at the
far edge). Nearest is unchanged.

**The list stays still.** It is rebuilt only when what it shows changed (a
signature of the rows), keeps its scroll when it is, and the chips row keeps
its sideways scroll: tiles and location fixes used to rebuild it under a
scrolling finger and snap it back to a stale position. 300 rows, then "Show
300 more". **Every result has its dot** (was the nearest 300 — the rest of the
map looked empty); shops draw smaller and dimmer than places to eat when
nothing is searched.

**Reopening where you were is real now.** The open place (`p=`) and the
list's scroll (`sc=`) were written to the URL and never read back. A tapped
row whose place is outside the map brings it into view; that move is the
app's, so the list is not re-centred under the finger (`searchArea` follows
only the user's own moves). The open sheet redraws when its place's details
arrive.

**In the family.** eumaps answers `geo:` links and the Maps category (the
home screen's Maps tile, an address in another app): `geo:lat,lon?z=` shows
the spot, `geo:0,0?q=pizza` searches where the map was. A place has Share
(the phone's share sheet: name, kind, address, map link). On the emulator
the spot and search links and the bundled layer work (1,243 places for
Leipzig, no Overpass); the pin form `q=lat,lon(Label)` and Share were not
exercised (the emulator ran out of memory), and nothing of this round has
run on a real phone yet.

**Smaller.** Evidence reads "name contains “späti”" (as typed), "a pub" (not
"a pub (Pub)"). The baked date left the map (it is in Settings; the map says
so only past 60 days). Chip counts reuse the search just run. Back resets
what the URL writer remembers.

## 2026-11-07 (evening) — the baked food layer, and wider

**Overpass is no longer the base list; a baked layer is.** `bake/bake.py`
(pyosmium in `bake/.venv`) reads Geofabrik extracts once and writes every food
place with its tags, ways and multipolygons resolved to a centre point, into
z12 bundles (`food/12/<x>/<y>.json`, Overpass's `out center tags meta` shape)
plus `food/index.json` (bake date, bundle list, bounding box). Saxony: 18,765
places, 524 bundles, 9 MB, 65 s. The app (`web/src/foodlayer.js`) asks the
layer first for every tile it covers — one bundle is a whole district — caches
the cut tiles in IndexedDB keyed to the bake date, and asks Overpass only
outside the layer's coverage. Where the layer has coverage, Overpass is never
contacted. The address is a Settings field; empty means the layer bundled with
the app (`bake/out` rides in the APK as `./food/` when it has been baked —
Saxony today; a country is ~15× that). Staleness is said plainly: "places
baked 2026-11-07". Growing it: bake more extracts (several at once are fine),
host `bake/out/food/` on any static server, put the address in Settings.

**"Around here" is now 2.5 km each way** (was 900 m): a city's worth, which
the layer makes free. With Overpass as the only source that would have been
20 tiles of requests.

**Food places are wide now** (Jim: "don't be too narrow" — Spätis that
sell food were missing). `web/src/kinds.js` is the one list for the Overpass
query, the tile reader, the Type filter and the baker: eating and drinking
(restaurant … nightclub, marketplace) and the shops people buy food from
(convenience = Späti, kiosk, supermarket, greengrocer, butcher, cheese,
fishmonger, wine, drinks, coffee roaster, tea, health food, …). The Type
filter shows them in two rows, Eat & drink and Shops. Search aliases cover
späti/spätkauf/konbini/bodega and friends.

## 2026-11-07 — made to work on the phone (Jim: "doesn't really work at all")

**Places are a map layer, not DOM markers.** The markers wandered: the code
overwrote the class MapLibre needs to position its marker (`position:
absolute` was lost, so each dot sat offset from wherever it fell in page flow)
and a CSS `transition: transform` made them trail every pan and pinch. Now
places, the tapped place and the location dot are GeoJSON sources drawn as
circle layers (`ensureLayers` in main.js, re-added on every style load), with
a wide invisible hit layer under the dots so a finger lands. The map is flat
and north-up: pitch and rotation are off, so a stray two-finger drag never
tilts it. Verified on the Galaxy A54 over CDP.

**Tile POI ids are OSM ids × 10 + 1 (node) / + 2 (way).** Checked against the
Leipzig fixture (247 uniquely-named places, all match); the earlier reading
stands.

**Everything that looks draggable drags.** The bar between map and list is a
real handle: drag sizes the map live (`map.resize` per frame), tap hides and
shows it, the size is remembered per device (localStorage, not the URL).
Place, Filters and Settings are bottom sheets with a grabber: swipe down
closes (past 30% or a quick flick), a short pull springs back; the body drags
only when scrolled to its top. Filters moved from a half-screen block above
the map into a sheet of its own.

**Search is "around here", not the visible sliver.** Results and loaded tiles
cover the map's view widened to at least ~900 m each way from the centre: at
street zoom (or with the map folded) the view is one block and "pizza" came
back empty with the pizzeria a street past the edge.

**Google Maps hand-off.** With a Google id: `query_place_id`. Without one:
Google's own "search here" link, `/maps/search/<name, street, city>/@lat,lon,18z`,
which lands on the place card; the old `query=<name> <lat>,<lon>` was read as
a text search and often went elsewhere. In the app every outside link goes
through the bridge (`EumapsAndroid.open`) and Google Maps links are handed to
the Google Maps package first (`<queries>` in the manifest), never to whatever
browser the system picks for google.com that day.

**Chips say what they bring.** Every chip shows how many listed places carry
its evidence under the current filters (a second `searchPlaces` pass with all
chips at their own weight, so a removed chip says what it would add back);
typed words first, then by count; chips that bring nothing are ghosted last.

**Overpass is a rate-limited friend.** From Jim's connection
overpass-api.de and z answer 429, lz4 fails outright, kumi and private.coffee
hang, and the main server answers eventually. A 429 now sets a mirror aside
for 10 minutes and the set-aside list persists across restarts, so relaunching
does not renew the limit. The app stays useful without Overpass: places and
types from the map tiles, matched by name.

**One Overpass load at a time.** Overpass allows two requests in flight per
connection; every map move used to start a load without cancelling the last,
so a few pans stacked several and earned the 429. Now the load waits for the
map to be still (600 ms) and aborts whatever was running for the previous
view (`loadView` + AbortController; a cancelled request never counts against
a mirror).

**Delivery.** OSM's `delivery=` tag is a filter and a row label (free).
Google's delivery flag is in its paid tier and is not read.

**Smaller things.** Sort pills: "Best match" hides without a query (there is
no evidence to sort by; the list is by distance and Nearest is lit — superseded
2026-11-21: "Recommended" always, open now first). The count
reads "6 answers" / "216 places". An empty list without a query says "No food
places around here". Stale hours say "hours may be old" instead of a dot.
Attribution starts folded to ⓘ. Buttons in sheets no longer render as
underlined links. Distances are from you once ◎ was tapped (and you are on the
map shown), else from the map's centre; the dot keeps following while the
app is in front.

## 2026-10-29 — first build (phases 0–3, phase 4 behind a switch)

**Hosting: Cloudflare, as the spec recommends.** The web app is a static
folder (`web/`) that any host serves — Cloudflare Pages, GitHub Pages, a
`python3 -m http.server`. The proxy is a Cloudflare Worker with KV
(`worker/`). Not deployed from this machine: the owner's Google Cloud project
and Cloudflare login are needed, and this dev machine has no node, which only
`wrangler` requires.

**Map tiles: OpenFreeMap, `dark` style by default.** Free, no key, permits
app traffic, and its `dark` style sits well with the family's warm dark theme.
Liberty, Positron and Bright are selectable in Settings. Never
tile.openstreetmap.org.

**Phase 4 (learned lexicon via Claude): built, off by default.** The Worker
route `/v1/lexicon/expand` exists and the app offers "Teach eumaps this word"
only when the proxy reports learning on. Turning it on means setting
`ANTHROPIC_API_KEY` and `LEARNING = "on"` on the Worker; cost is capped
(200 calls/month) and the model is `claude-haiku-5-5`. Learned entries are
shown with a "learned" tag in evidence badges.

**No build step.** The dev machine has no node; the spec suggested Vite +
TypeScript. The app is plain ES modules with JSDoc, MapLibre loaded from
unpkg pinned to 5.6.0 with integrity hashes. This is a feature for a
privacy-first family app: the deployed files are the source. Tests run in
headless Chrome and Python.

**Knowledge files live in `web/data/`, dishes split by region.** The spec
said `data/`; serving them with the app avoids a copy step, and one 800-dish
file would be unreadable. `web/data/index.json` lists the files.

**Spec correction — Text Search vs Place Details tiers.** Google's data-fields
page (checked 2026-10-29) puts `location`, `types`, `formattedAddress` in
**Pro** for Text Search but **Essentials** for Place Details. The spec's
matching flow (IDs-only search → Place Details Essentials for location) is
therefore right and must stay that way; never ask Text Search for anything
but `places.id,nextPageToken`.

**Caps below the free tier.** Essentials 8,000 of 10,000; Pro 4,000 of 5,000;
Enterprise 800 of 1,000; IDs-only 3,000/day (free, but a loop guard); Claude
200/month. KV counters are not atomic, so a burst from two people can
overshoot by a few — the Google console quota is the second fence, as the
spec asks.

**Ratings are loaded lazily and shown, never sorted on.** Ranking modes are
Strongest evidence · Nearest · Google rank (the last appears once Google has
answered for the current query).

**"Open now" keeps only places whose hours say open.** Places with unknown
hours are left out of that filter rather than shown as maybes; the row shows
"hours?" when hours exist but could not be read, and a staleness hint when
OSM's hours are over 18 months old (from `check_date:opening_hours`,
`check_date`, or the element's timestamp).

**Local food inheritance.** A cuisine is local where its `local_to` says, and
children *without* a region of their own (pizza, sausage, dim sum) inherit
from a local parent, while children that name their own region (bavarian
under german) do not. So Saxony gets german + saxon + sausage, not bavarian.

**Overpass: zoom-14 tiles, 7-day cache, ≤4 tiles per request, ≤20 tiles per
view, five mirrors rotated with exponential backoff.** The main server was at
capacity during the build (502 "all workers busy"), so the fallback path was
exercised for real. Elements come with `meta` so timestamps feed the
staleness hint.

**Country/region lookup is OSM too.** `is_in()` on the map centre returns
the admin areas with ISO 3166-1/-2 codes, cached per 0.25° cell for 90 days.
No third-party geocoder.

**Family rules applied.** Lowercase `eumaps`; the mark is the dial's arc
told as a folded map with the dial's dots (see the next entry); warm palette from
ui-core `Color.kt`; settings behind the mark; filters behind one pill; details
behind "More"; everything selectable; location only on tap; no analytics.

## 2026-10-29 — second round

**The mark is a folded map told in the family's dots, not a pin.** Jim: no
map pin; more of an actual map, using dots. Three paper panels zig-zag like a
folded map, the middle one in the fold's shadow; the dial's seven dots arc
over it exactly as they arc over euhome's roof; a dotted route is cut through
the paper and ends in a ring (the place). `art/build_icon.py` keeps the other
candidates (B: the map built only of dots) behind `--sheet`.

**More candidates, 2026-10-30.** Jim liked C (dots cut into the map rather
than placed over it) but wants the dots in the dial's colours. Added E–M,
all on `art/variants-sheet.png` (`python3 build_icon.py --sheet FILE`): E
outline map with a gradient route, F dial-arc road on dark paper, G creases
as dots, H a street grid of dots, I contour rings, J/K a route leading to a
pin, L a pin made of dots, M the pin sitting in a bowl of the dial's seven
dots (eumeter's composition). Then, from K (a trail leading to a pin, like
eusync's trail behind the plane): N the trail with no map, O the map with
every dot clear of the folds, P/Q the dots ringing the pin's drop point
(flat ring / round ring). `--sheet FILE --only K,N,O,M,P,Q` compares them.
Jim narrowed it to N or Q, wanting N's trail to meander like the
map's route rather than sweep: R (climb, level, climb) and S (a wandering
trail) are N redrawn that way. T and U follow eusync's rule: one smooth path,
dots at equal spacing counted back from the pin's tip, one size, so the
last dot leads into the tip from below (U: rise, sag, climb). Then Jim
preferred T and asked for half the dots: every trail now runs light (amber)
far away to dark (orange) at the pin, so it pulls toward the destination,
and `N|R|T|U-sparse` (double spacing) / `-short` (last half only, the mark
recentred) exist.

**Chosen 2026-10-30: R-short.** A pin with a short trail of four of the
dial's dots leading up into its tip. Same day, Jim reversed the colour
run: dark (orange) far away, lightening to amber at the pin's tip. It is
now `build_icon.py`'s default and every icon is regenerated. The same day
Jim changed euhome too: its dots now ring the whole house instead of
arcing over the roof, so the family preview shows that.

**The family preview draws each sibling from its live launcher source** —
eumeter's `mipmap-xxxhdpi/ic_launcher_foreground.png`, eusync's and euhome's
`drawable/ic_launcher_foreground.xml` (the script renders Android vectors
itself) — so it can never show an outdated mark again, as it did for euhome.

**Live-load bugs fixed.** The Overpass client called `fetch` detached from
`window`, which every browser rejects, so no places ever loaded outside the
fixture-driven tests; places also waited for the map style's `load` event.
Both fixed, and `tests/live.html` now checks the real path against live
Overpass. The service worker is network-first, so an update is never hidden
behind a cached copy.

## 2026-10-30 — boolean search, and eumaps for Android

**Boolean search: commas separate terms; All or Any.** Jim: "being able to
put in multiple terms and specify if you want all of them or any". Commas
(also the CJK ， 、 and ;) split the query; each term is parsed on its own,
so every chip knows which term it serves. A term counts as matched when its
own evidence reaches 0.25 (weight × confidence). *All* keeps places matching
every term; *Any* keeps places matching one or more, places matching more
terms first, and each row says which ("1 of 2: late night"). The switch
appears only with two or more terms; one term is the old search exactly
(tested). Words are not operators — "mac and cheese" is a dish — so there is
no typed AND/OR. Google: All asks one IDs-only search for the terms
together; Any asks one per term, at most three, merged in turn. The mode is
`m=any` in the URL (All is the default and stays out).

**eumaps for Android: one engine, bundled.** Jim: eumaps is "supposed to
be an Android app at heart". The APK (`android/`, Gradle `:eumaps`, id
`com.eumeter.eumaps`) carries `web/` as its assets and serves it from the
private https origin Android reserves for this (appassets.androidplatform.net)
— the family rule of one implementation with platform differences injected,
not a second copy of the search in Kotlin to drift. Android supplies: location
asked only when ◎ is tapped; Back closes the open sheet/settings/filters, then
steps back through searches; links open in their own apps (Google Maps);
native copy; the page's URL (its whole state) handed to the app on every change,
so even an app the system killed reopens exactly there; a fresh page if the
system ends the renderer (unhandled, that kills the app — seen on a 2 GB
emulator). No service worker in the app (it carries every file). MapLibre
5.6.0 is bundled (`android/vendor-assets/`, verified against the page's
SRI hashes) and served in place of unpkg, so no CDN is needed to start. A
fully native Compose UI stays possible later; nothing here blocks it.

Verified on the Pixel 8 emulator: launch, map tiles, logo, location prompt on
◎ only, fly to the position, two-term chips with the All/Any switch, state
restored after a forced stop. Overpass's servers refused connections during
the session (all five mirrors), so live places on Android are unverified;
the same engine's results are covered by the 117 + 32 browser tests.

**The knowledge layer by geography (2026-10-30).** Jim: "the aim is really
geography — African includes West African includes Nigerian includes Cross
River State; Asian includes Southeast Asian includes Thai includes Isaan."
The graph grew from 294 to 713 cuisines, 438 to 886 dish bags and 716 to
4,663 name tokens, built region by region (Africa; East & Southeast Asia;
South Asia, Central Asia, Caucasus, Middle East & Jewish; Europe; Americas,
Caribbean & Oceania) and merged through the validator. A new `asian` root
sits above East, Southeast, South and Central Asian (OSM's `cuisine=asian`
means it); noodles and dumplings became worldwide roots instead of East
Asian. Lumped dish bags were split to their regions (egusi → Yoruba, Igbo,
Efik-Ibibio, Niger Delta…). Grouping levels nobody types (Mainland/Maritime
Southeast Asian) were folded back. Engine changes that make depth work:
- Every ISO3166-2 level OSM gives for the map centre counts for local food
  (was: only the broadest), so county codes like Cornwall's GB-CON fire;
  evidence names the narrowest area that matched.
- Reasons show the trail (`cuisine=efik (African › West African › Nigerian ›
  Efik-Ibibio)`; `cuisine=thai (broader: Thai › Isan)`).
- A broader tag counts 0.4 / 0.3 / 0.2 for one / two / three+ steps up.
- Fan-out to neighbours skips the cuisine's own parents and regions (they
  are already covered), so sideways neighbours like Thai for Vietnamese stay.
- A dish or name word climbs to a broader search only through its main
  cuisine (falafel: Levantine 1.0, Egyptian 0.8 → Middle Eastern yes,
  African no).
- Graph walks are memoised and a place's name hits are worked out once, so a
  search over a city stays a few milliseconds after the first read.
Judgement calls worth knowing: "West Indian" means the Caribbean (the
Indian region is "Western Indian"); `creole` is a cross-cutting root
(Louisiana, Haiti, Antilles, Réunion, Mauritius, Seychelles); city names that
are big places elsewhere (Georgia, Santiago, Granada, Cartagena, Valencia,
Lima) are left out of name tokens or kept weak; ISO codes the agents were
unsure of were left out rather than guessed (Vietnam's 2025 province merger
means its regional codes may only partly fire; VN itself always does).

**Places come from the map; Overpass only adds details (2026-10-30, on Jim's
phone).** Jim: "it just always says nothing loaded here waiting for
openstreetmap". Cause: overpass-api.de refused his whole connection (every
address, even /api/status — most likely a temporary block after our own
heavy testing), two mirrors hung for 90 s+, and the list waited on Overpass.
Jim: "do we really need to go thru weird russian servers? maps apps should
be able to be simpler" — no: the mail.ru mirror was tried and dropped.
- The map's own vector tiles (OpenFreeMap, OpenMapTiles `poi` layer) carry
  every food place with its names and type. `placeFromTile` reads them from
  the tiles the map already loaded (`querySourceFeatures`, on map idle), so
  places appear with the map — 216–710 in Leipzig views on the phone. Tile
  id = OSM id × 10 + 1/2/3 (node/way/relation), so the full OSM place from
  Overpass replaces the thin one under the same key when it comes.
- Region codes for local food come from Nominatim reverse first (one fast
  call per 0.25° cell per 90 days; its address carries ISO3166-2-lvlN for
  every level), Overpass `is_in` second.
- Overpass is hedged: best mirror first, a failure asks the next at once, a
  mirror silent for 10 s gets the next asked alongside; first answer wins.
  The mirror that answered is remembered (localStorage). No custom request
  header (it forced a CORS preflight).
- Status says what is true ("Places from the map · OpenStreetMap details:
  trying …"), never "nothing loaded" when the map gave places.

**Answers before related places (2026-10-30, from testing the concepts on real
Leipzig names).** Searching "korean" listed sushi bars, "thai" listed
Vietnamese places, "pizza" was topped by an ice-cream shop — all through
suggestions (neighbours, a dish's cuisine) shown as if they were answers.
Now a place is an answer only if evidence for what was typed (typed / text /
lexicon chips, or a chip set by hand, or Google's rank) reaches 0.3;
everything else lists after a line naming what it is related through
("Nothing for “korean” itself here · related: Japanese, …"). The count shows
answers. Also from that testing: name text matches at word starts ("late" ≠
Chocolaterie); same-label chips show as one (Breakfast vibe + cuisine);
typed chips stay typed however they were first reached; dish lists lost
eatery and place words that misfired on real names (imbiss, brauhaus,
diner, kaffeehaus, biergarten, berliner, thüringer, koko, baba, magic,
piccolo…); "asia" in a name means Asian (not East Asian), "bistro" barely
means French, "napoli" means pizza.

**Three tiers: answers, could be, related (2026-10-30, Jim).** "korean"
missed Korean places and listed sushi bars above generic Asian ones. Jim:
a place that only categorises itself at a higher level that takes in the
search is *possibly* it; worry about misses, not odd inclusions. Now every
result has a `tier` (search.js `TIER`): ANSWER (says it: tag, Google type, a
word/dish/script in its name that mainly means it — threshold 0.45, so
"napoli" still answers pizza); POSSIBLE (a broader tag or name word —
cuisine=asian, "Asia Bistro" — or a secondary meaning, or a place of a typed
dish's own cuisine); POSSIBLE_OTHER (possible, but its tags/name point to a
sibling in the same family: asian;sushi or a Vietnamese name, searching
Korean); RELATED (suggestions only). Possibles order by steps up the tree
(East Asian before Asian). Nothing is dropped for being faint — it sinks.
Jim, same day: the lessons must not be fixated on Korean or Asian (that
was only the first search tried) — so the rules are checked over the WHOLE
graph by a sweep in engine.test.js ("possible: the whole graph": every
cuisine's name, tag, parent tag, child tag, other names, every dish name, every
dish search; zero misses). A dish's own cuisines are every one it belongs to at
≥ 0.5 plus its strongest (spring rolls: Chinese, Vietnamese, Filipino).
Name reading widened for misses: inflected words ("Koreanisches", "Siciliana")
and cuisine names in place names, up to five words ("Río de la Plata") — a
cuisine's own name (label/OSM value) or a several-word name answers, any other
single-word alias (chino, dali) only makes a place possible, and words the
lexicon defines keep its meaning (bistro, berliner); the writing system of the
place's own name (Hangul → Korean, Vietnamese letters, Thai, Ethiopic,
Georgian…; lexicon `match: "script"`), never of name:xx transliterations and
ignored where that cuisine is local (every name in Seoul is Hangul);
`cuisine=` values split on commas too, and unknown values read as cuisine
aliases (`cuisine=koreanisch`). Badges prefer the wording of what was
asked over a suggestion's guess.

## 2026-11-17 (evening) — across languages

Jim: "Please don't only fixate on German/English. Most users speak English
and there is a large user base in Germany, but the end goal is of course going
to new countries and it working across languages, or being useful to users in
different languages, and the knowledge layer to TRANSCEND LANGUAGE BARRIERS is
part of this appeal point if done carefully and intelligently." (Earlier:
Saxony and Ontario are only test regions; the app must work anywhere.)

Decided and built (`docs/KNOWLEDGE.md` › Across languages):

- **Tags are the language-neutral core; words are per-language data.** One
  file per language (`web/data/words/<lang>.json`), 26 now in 11 scripts;
  adding a language is adding a file. The code knows writing (folding marks,
  cutting unspaced scripts), never a language: German ä→ae, the Arabic
  article, plural endings, "Str." are data in the language's file. Left as it
  was, on purpose: the food layer's own tables (`KIND_ALIASES`, the name
  lexicon's `INFLECTIONS`) — the food regression pin compares food searches
  with and without all of this, and it is green.
- **A query is read by matching, never by asking**, in every loaded language
  at once, whatever the phone's language and wherever the map is.
- **A word that means different things in two languages**: the phone's
  languages first, then the languages of where the map is, then English; a
  word none of them holds is read in every language that has it. The reading
  taken is shown, the other is one tap away. The search's own food words
  ("bar", "market") give way only to the phone's own language. Each such
  word is acknowledged in `words/collisions.json`; a new one fails validation.
- **The traveller sees** the kind in their language and the word on the local
  sign ("Pharmacy · 薬局"), for the languages of the country the map is in —
  and nothing where that country's language has no file. Names: the reader's
  language leads when OpenStreetMap has it, the local name always beside it.
  The sign word sits in the row's line of small words and in a line of the
  card's details: the card's head keeps its one shape.
- **What differs by country is likely, with its reason** (`where` … `_why`):
  stamps at a tabac in France, a konbini in Japan; painkillers pharmacy-only
  in much of Europe. Never fact.
- **Quality bar for words written without a native speaker**: fewer, certain
  words; every file says its `confidence` and carries `"reviewed": null`;
  doubtful words wait in `unsure`, which is not loaded. None of the 24 new
  files has been read by a native speaker — KNOWLEDGE.md says how one does.
- **Loading**: English and the phone's languages at the start; the map
  country's when known; the files of a script when a typed word finds nothing
  (the app's own files, read once). Chosen over reading only on an explicit
  search because a word typed in a language not yet read would otherwise show
  no chip until Enter; nothing leaves the device either way. The service
  worker precaches English only (all 26 would be 1.2 MB on first visit).
- **The server never learns the language**: a kind search sends tags. A name
  search still asks `name` only, as typed — a key-regex over every `name:*`
  would cost the public servers more per request; names in other languages
  are matched on the device over what is loaded.
- **Baked layers carry `name:<lang>`** from the next bake: measured on the
  extracts on disk, +76 KB (Saxony) and +126 KB (Ontario) over 61 MB of
  places, +28 KB on the 12 MB gazetteer — about 0.3%. Not re-baked today.
- **The interface itself stays English** for now; the plumbing for its
  strings is in (`Knowledge.t`, `ui` in each language file).

## Open for the owner

- Live feeds (2026-11-21): which cities get GTFS-Realtime feeds at bake time (their operators'
  terms; none was looked up here), and whether "Live times from a city's own feed" stays on by default.
- Transit (2026-11-19; settled by Jim that day: Transitous fits, open source + non-commercial,
  timetables per city on demand; contact given 2026-11-20): still open — publishing the timetable
  shelf and confirming its address (`TIMETABLES.catalogue`) — until then the city-you-are-in look
  finds no list and does nothing — and which cities next.

- Create the Google Cloud project, enable Places API (New), restrict the key,
  set console quotas, deploy the Worker, share the group key.
- Choose the public host for `web/` (Cloudflare Pages is the obvious pair).
- Whether to turn on phase 4.
- A native speaker's read of each language file (`"reviewed": null` in all
  24 added 2026-11-17), starting with the languages of the next countries.
- Re-bake Saxony and Ontario so the layers carry names in other languages.
- More fixtures: capture Overpass samples for Naples, Bangkok, Mexico City,
  Lima and extend `tests/engine.test.js` with travel cases.

## Round 2026-11-18 (Jim's list)

- **The place card takes the list's place** (it covers the list pane, opaque;
  the list keeps its scroll underneath). It moves as the list does: a pull on
  it moves the bar between map and card; pulled to the bottom it closes and the
  list waits as the bar. "More" gives the details most of the screen, "Less"
  puts it back. Strip: **Route** (draws the way by the minutes' mode; tapped
  again, clears) · Google Maps · Share (icon) · More. Closing a card, or opening
  another place, clears the route drawn to it.
- **The map never resizes for the list**: `.map` is always as tall as `.main`
  and centred in its box; raising or lowering the list moves only the window.
  "The view" for searches is that window (`currentBounds` unprojects it).
  Zoom, scale (smaller) and credits moved to the top-right tools via the
  controls' own `onAdd`; the map's corners hold nothing.
- **The list can be put away** (✕ in its header, or dragged to the bottom):
  the bar at the bottom ("List") is all that is left; a tap brings it back.
- **No search, no "Search this area"**: with nothing typed the list follows
  the map once it has really moved (`followHere`), from what the device holds
  only (`loadBounds({ deviceOnly })`: cache, baked layer, map tiles) — never a
  live request for a pan. Ground the device lacks is loaded on the next
  explicit search there (typing a query or Enter, as before).
- **Before a search the dots say what kind of place** (restaurants amber, cafés
  latte, bars red-orange, quick bites green, food shops brown — `markers.js`
  CATEGORIES) **and whether it is open now** (lit 100% / closed 35% / unknown
  70%). Size is unchanged (no data for "how busy"). The legend says so.
- **What is around here** leads the list before a search: counts per kind (a
  tap filters to that kind), open now, where places are thickest, the common
  cuisines (a tap searches one) and where each gathers, local cuisines.
- **Open for…**: "Open on arrival" became a choice — 30 min / 1 h / 2 h more
  from now, on arrival, 1 h / 2 h after arrival (`hours.js openThrough`, read
  every 15 min across the stretch). URL `f=of:60` (+ `arrive`).
- **Your own categories** (Filters): a name, terms read like a search (a
  cuisine, dish or word) each weighted ●●●/●●○/●○○, optionally your saved
  places. Switched on, it narrows the list to places answering or possibly
  answering any term (never the merely related) and badges why; with nothing
  typed, Best match orders by fit. Kept on the device (`settings.categories`);
  URL `f=g:<id>`.
- **Card details show everything**: every cuisine as a chip, a Details list
  from the tags (diet, services, accessibility, Wi-Fi, smoking, payment,
  brand/operator…), Hours, Contact (address, phone, web, menu, mail, social),
  then Getting there, Why it matched, Elsewhere, the raw record.
- **Where you are is eumeter's notification orb** (cream → yellow → gold →
  amber radial fall-off, ui-core `drawNotificationOrb`), drawn as a map image.

## 2026-11-20 — Record where I go; place triggers in the background; opening hours read to the spec

Jim: "eumaps can have location all the time permission not on by default but ask users if they
want to record location … making clear it never leaves the app except via eusync and never goes
back to anyone you dont share it with." And: "a lot of hours are also wrong."

- **Record where I go** (Android app only; `android/…/LocationRecorder.kt`, `LocationLog.kt`,
  `web/src/record.js`). Off by default. Asked ONCE, as a card over the map after the person first
  uses ◎ ("Not now" is remembered: `prefs.recordAsked`); Settings › Where I go keeps the switch.
  Yes → Android's location prompt, then "Allow all the time" (ACCESS_BACKGROUND_LOCATION), which
  Android 11+ grants only in its settings: the card explains that step, in the phone's own words
  for the choice (`backgroundPermissionOptionLabel`), BEFORE the button that goes there. Off stops
  both location requests at once.
- **No foreground service, no Play services**: LocationManager PendingIntent requests — the passive
  provider (≥2 min, ≥50 m) plus one low-power listener (the platform fused provider at balanced
  power on Android 12+, else the network provider; ≥5 min, ≥75 m). Never GPS of its own. Re-armed on
  boot / app update (RECEIVE_BOOT_COMPLETED, only acts when recording is on) and when eumaps opens.
- **Storage**: raw fixes, one row each, sealed daily CSVs `files/location/<device>/<date>.csv`
  (`at,lat,lon,accuracy_m,provider,zone`) — the phone-use shape, one writer per file, so eusync can
  carry it without conflicts. NOT handed to eusync yet: docs/EUSUITE.md rule 6 keeps location
  history back until eulock's seal exists. Until then it never leaves the phone (allowBackup off).
- **The page of days** (Settings › Where I go › Where I've been): newest first; Show draws a day
  (line + points) with a pill to put it away; Delete a day / Delete all, each on a second tap.
- **Place triggers in the background**: with recording on, each background fix also feeds
  `PlaceTriggers` (only a place's id and name and the moment reach eumeter, as before). The watch
  then forgets only after 12 h without a fix (fixes are sparse when nobody moves); the routine
  editor's note says which mode applies.
- **Opening hours** (`web/src/hours.js`, rewritten to the OSM specification): `,` is an
  ADDITIONAL rule (it was read as an override), `||` fallback, dates ("Dec 25 off", "Dec 24-26",
  "Dec 24-Jan 06", "Dec 25,26", "easter +1 day"), years, ISO weeks with steps, nth weekdays
  ("Su[-1]"), sunrise/sunset/dawn/dusk worked out for the place (offsets too), "unknown" and
  comments (shown), tolerant day names ("Mon-Fri"). Before, a single date anywhere ("…; Dec 25 off",
  common) made the WHOLE value unknown. A span past midnight belongs to the day it starts: a whole-day
  rule of the next day ("Sa off") does not cut it short; a timed one does. Holidays (PH/SH) are not
  known here: rules only for them never apply. Open all week → "open 24 hours" (24/7 said "open
  until 00:00"); a closing a day or more away names its day. The card's week table read the PHONE's
  today; it now reads the place's (`placesNow`). Tests: engine "hours: the specification".

## 2026-11-20/21 — Jim's phone round: names, a map that stays, where you are, one way of going, transit drawn

- **A place by its name**: a name typed whole — several words, or any word the knowledge layer
  does not know — lifts the places whose name holds it (from a word start, in order; the last word
  may be unfinished, apostrophes and spacing ignored: `nameTyped` in search.js) to the top of the
  list, above any category evidence. ONE known word ("pizza") stays a category search exactly as
  before. Places of that name just beyond the searched area (the loaded places, the baked layer's
  bundles 5×5 around, your saved places anywhere) are listed as "By that name, nearby" — on the
  device, nothing sent. Far streets (> 300 km) no longer lead.
- **The map never stays blank**: a lost WebGL context reloads the style when it returns, or gets a
  new map after 3 s in front; a style that failed at start and failed tiles are asked again with a
  growing pause (15 s → 5 min) and whenever the page comes to the front or back online. A card on a
  short screen keeps the map a window (≥ 30 %, ≥ 48 px); a map folded by a tap on the bar says
  "Show the map" on it.
- **Where you are on opening**: a fresh start, or a return after 30 min, goes to the person's
  position — ONLY with location already allowed (an earlier tap of ◎) and switched on; never a
  prompt (the app adds `here=1`; the web asks the browser whether it was granted).
- **One way of going**: the header's walk/bike/transit and the card's ways are one choice; a drawn
  way is routed again to the same place when it changes. The strip shows what is drawn.
- **Transit drawn and told first**: while a way is drawn the other dots fade and their names hide;
  "Getting there" leads the card's details once asked for; a transit server's journeys are parsed
  into the device's journey shape (`motisJourney`) and asked with `detailedLegs=true` so they are
  drawn along their shapes in their line colours, with legs, platforms, live delays and Leave at /
  Arrive by (each change one request on that tap). Stops and stations show their next departures
  from a timetable on the device (`departures` in raptor.js).

## 2026-11-21 — a city's live feeds: several per city, combined feeds, trips without trip_id, saying who asks

- **Several feeds per kind**: the catalogue's `realtime.tripUpdates` / `alerts` take a list; one
  address stays a plain string (the form every app already reads, and what `bake_transit.py` writes
  when there is one). The baker's `--rt-trip-updates` / `--rt-alerts` repeat. The phone fetches a
  city's feeds side by side, each under its own once-a-minute rule and 2 → 30 min set-aside; the
  engine keeps one copy per feed and merges them (one trip index; each alert once, by id or by text
  and targets). At most 16 per kind.
- **A combined feed is listed under both kinds** (`--rt-feed`), not marked by a new field: the phone
  sees the same address twice, fetches it once and reads trips and alerts from it. gtfs.de and
  Tisséo's `GtfsRt.pb` are listed so.
- **Trips without `trip_id`** (HSL): by `route_id` + `start_time` + `start_date` (+ `direction_id`,
  baked as `trDir` with the feeds), else by a stop and its scheduled time (`scheduled_time`, or
  `time − delay`) — the two ways GTFS-RT allows. Every stop the update names that the timetable
  knows must be on the trip's pattern, so a wrong match is unlikely; `trip_id` always wins. Helsinki
  stays `unclear` in `catalogue_sources.json` until a real feed has been checked.
- **Saying who asks**: the Android app's feed requests carry User-Agent
  `eumaps/<version> (+https://jimbonesgit.github.io/eumaps-layer/)` — the app and its page, never a
  person's name or address — and the catalogue's `headers`, a CLOSED list of names (only
  `ET-Client-Name` today, set to `jimbonesgit-eumaps` for Entur; the baker adds it for
  `api.entur.io`). A key is never a header there: the catalogue is public, and keyed feeds still need
  a relay. The page's GET stays plain in the app (the app adds the headers; no CORS preflight); the
  web build sends the catalogue's headers itself and cannot set a User-Agent. Transitous keeps its
  own identification line (`TRANSIT_CLIENT`), unchanged.
- Tested only on hand-written protobuf fixtures (`tests/test_bake_transit.py` → `rt/combined.pb`);
  no real feed was fetched.

## 2026-11-21 — the hand-off lands on THE place (Jim: "Killimanjaro" opened the mountain in Tanzania)

- **A name is never sent alone.** `mapsHandoff` (places.js) has three forms, all Google's documented
  `https://www.google.com/maps/search/?api=1&query=…`:
  `id` — Google's id known (through the proxy): `query=<name>&query_place_id=<id>`, that very card;
  `address` — a name AND a full address (street + house number + postcode or town, the country when
  tagged): `query=<name, street number, postcode town>` — the address holds the search to that door;
  `pin` — anything less: `query=<lat>,<lng>`, a pin on the exact spot.
- The old middle form, `/maps/search/<name>/@lat,lng,18z`, was Google's undocumented "search here":
  a famous namesake (a mountain, a city) beat the viewport. A distinctive-looking name is exactly the
  one that has namesakes, so "generic name" no longer decides anything (`isGenericName` is gone).
- Every path uses the same forms: the card's Google Maps button, "Check reviews for …", the shared
  text's link, "Exact spot as a pin" (offered under an address search); directions are
  `dir/?api=1&destination=<lat>,<lng>` (or the place id), never a name; "Other map apps" is the
  Android chooser with `geo:lat,lng?q=lat,lng(Name)` (the platform's documented labelled point).
  The Google Maps button still goes to the Google Maps app (it says Google Maps); every other link
  goes to the phone's default or its chooser.
- Cost: without a Google id or a full address, Google Maps shows a dropped pin, not the place's card —
  the place is the one under the pin (the card's details say so). Never the wrong place is worth that.

## 2026-11-21 — the list's order: one rule, said under the header (Jim: "isn't coherent")

The order was a blend: "Best match" summed every piece of evidence and eased it by distance, so a
place 600 m away with "pizza" in its name AND its tag led three pizzerias round the corner, whether
open or not; without a search the list was by distance and the lit pill said Nearest while the sort
said evidence. Now ONE rule (`searchPlaces`, THE ORDER in search.js), in three steps:

1. **What you searched** — answers, then "could be", then related (the list's headings). Within
   them: places a source STATES it of (an OpenStreetMap tag for exactly that — `cuisine=pizza`,
   `shop=bakery`, hours past 23:00 — or Google's answer) before places only their name suggests or
   whose tag is a narrower thing (`cuisine=cake` for "bakery"); a place found by its name that is not
   food (a church) by how well known it is. Any of several words: more of your words first. Beyond
   food: it IS the kind, then match strength, then (sights, stations) prominence — as before.
2. **Open now, then hours unknown, then closed now** (the place's hours; Google's open-now when it
   was asked and OSM has none).
3. **Nearest**: the minutes it takes when known, else metres.

- The pills are **Recommended** (the rule; the default, with or without a search) and **Nearest**
  (step 1's headings, then step 3: open or not); **Google rank** as before.
- Under the header the order is said in a few words (`orderWords` in markers.js), on the link that
  opens the legend: "Open now first, then nearest" · "Surest match, then open now, then nearest" ·
  "Most of your words, then …" · "Best fit, then …" (a category on) · "Nearest first". The legend's
  Order line says the whole rule from the same constants.
- What was given up: the evidence SCORE no longer orders the answers (two tags beat one tag only
  through step 1's stated/not-stated); the old "eased by distance" is gone. A rating is not part of
  the rule: most places have none (Google ratings come only through the proxy, on request).
- Pinned orders in tests/general.test.js moved accordingly (Leipzig fixture, Wednesday noon).

## 2026-11-21 — what the dots mean, and dots in a crowd

- Jim: the meaning of the dots' brightness was "stated nowhere … impenetrable" — information, not
  contrast. The legend (ⓘ on the map, and the order's words under the list's header) now OPENS with a
  key: each kind of dot drawn as the map draws it, with its meaning in words — before a search Open
  now · Closed now · Hours unknown · Food shop · Its card is open · Known only from Google, and the
  kind-of-place colours; with a search First 10 in the list · Further down · Likely · the card ·
  Google (`legendKey`, from the numbers the map uses). The list rows and the card say
  "hours unknown" (italic, muted) where nobody knows — it was "hours?" or nothing; the card's strip no
  longer hides it. The colours themselves are unchanged.
- Jim: "when its so dense [the map] should have smaller circles". Dots are drawn smaller zoomed out
  and where places crowd (`DOT_SCALE`, `crowding`, `scaledByZoom` in markers.js): at zoom 12 55% of
  their size, 85% at 15, full from 17; a place with 6 or more others within 40 m shrinks a further
  40% (20% at 15); never under 2 px. The finger's target (16 px, nearest dot wins) is unchanged. The
  legend's Size line says so.


## 2026-11-21 — words after an act are the family's chip (Jim: "chips and notices should look like eumeter's")

- ONE component, `Chips` in ui.js (`.eu-chip` in styles.css), drawn as eu-look's `EuChip`: the raised
  surface (#262119), the quiet words colour, 14/20 medium, the 28 dp corner, and "Undo" after a hairline
  where the act can be taken back. Bottom centre above the list and the card; newest last, at most three;
  each goes after 6 s, on a tap of its words, or swiped sideways; the words stay selectable.
- Every confirmation of an act went to the map's status line (top left, staying until replaced) and is now
  a chip: Save place / taken off (Undo), Compare… picked (Undo), Minutes from here (Undo: back to where the
  minutes were measured from before), Clear recent places (Undo), copied (share, coordinates, the review
  word), a word taught or learned, going to a place by its name, a city timetable got / refreshed /
  removed, Stopped following, Recording where you go.
- The status line stays for what the app is DOING or cannot do (loading, a server resting, location
  refused, the Search / Allow it offers): that is status, not a word after an act. Filter and kind chips
  are a different thing and are unchanged.

## 2026-11-21 — one distance per place on the screen

- With a way drawn to the open place, the card's line gives that way's minutes and length (the figures of
  the strip's Route, the map's pill and Getting there; a transit journey: its minutes only). Otherwise it
  gives the straight line, marked "≈ 340 m" (titled "Straight-line distance; the way there is longer").
  It used to give the straight line beside a drawn route's walked length — two distances for one place.


## 2026-11-22 — the usability pass (root docs/USABILITY_2026-11-21.md: U18, U19, U28–U35, U78, U98–U101; Jim's decisions of 2026-11-22)

Read from code, compiled, the pure parts tested (`tests/usability.test.js`); **not run in a browser or on a phone** by the
agent that built it. What was chosen where the list left it open:

- **Filters are never unseen** (U19, U28). `Filters` is first in the header's line and pinned (the rest scrolls under it);
  its count is EVERY filter that is on — the header's own pills too (it used to leave Open now / Open for / Within out).
  While any is on, a line under the header says "12 of 84 places pass your filters: Open now, Vegetarian · Clear filters"
  (`filterLine`, `filterNames` in `web/src/plain.js`; the 84 is the same search run without filters). An emptied list says
  the same in large, with Clear filters — it no longer blames the map. Clear filters has Undo. An empty state names only a
  button it carries itself.
- **First open** (U18). With the world on the map and nothing loaded: "Where to?", a box, Find, and "Use my location".
  A name the device does not know: "Search place names online (asks once)" right there. **No server is picked by the app**
  (unchanged: none is built in, route.js): with none set the button opens Settings at the one setting that switches it on;
  once it is set there, the waiting search runs (after its ask). `searchHere` no longer answers only "Zoom in".
- **The card** (U29). The strip stays Route · Google Maps · Share · More. **Call · Website · Save are a second line right
  under it** (`.card-quick`, the first thing in the details, on show without More) — not in the strip itself: seven
  buttons do not fit 360 px, and a strip that wraps for some places breaks "every card the same shape and height". For the
  same reason Call and Website are ghosted, not hidden, where a place has none. Today's hours are a third line of the head
  (always there, empty when unknown). "Save place" left the bottom of the details.
- **Saved** (U30): a "Saved" chip leads the row under the search box (before the food kinds: it must not need a sideways
  scroll); saved places are stars on the map (drawn on a canvas, no font or file), a tap opens the place.
- **Where a way starts** (U31). "From: … · Change" in Getting there. Route tapped with no position and no chosen spot ASKS:
  "Use my location" (the position is read for the route; the map and the list stay) or "From the middle of the map"
  (remembered until the page closes), with how to pick any other start, in words. With a position known nothing is asked:
  the start is the list's own, as before, and the From line says which.
- **Driving and transit** (U32; Jim: driving later, a hand-off until then). "Drive (in Google Maps)" among the ways —
  a link, never a request. Transit is always there: the header's button is ghosted where no timetable covers the start
  and a tap says why, with "Get one" (Settings › Transit, at the picker — the list of cities is still read only on the
  person's own tap there); the card says "Transit: no timetable for this city is on this device · Get one · Transit in
  Google Maps".
- **Chips** (U33): a tap is on / off (`chipTap`). How much a chip counts is its own small menu on the chip — the phone's
  own (a `<select>`: ●●● fully / ●●○ less / ●○○ a little), so nothing needs a long press. "reset" reads "Reset suggestions".
- **Panning** (U34): ONE label, "Search this area" ("Load places here" is gone). **The behaviour was left as Jim set it**
  — with words the list stays and the button appears; without words the list follows the map from what the device holds.
  Making them one needs his call: following with words would re-rank under a person looking around, and may not ask a
  server on a pan (LIVE_DATA.md); never following takes away "the list follows the map".
- **Back** (U35): one step at a time — a question, a sheet, following → the route → the card (details, then the card) →
  the search (cleared only where there is no earlier search to step back to) → leave (`backStep`). On the web (and in the
  WebView's own history) ONE extra history entry stands for "a card or a route is open": Back closes one thing and the
  entry is put back while something is still open; closed by hand, the entry is taken away (`syncHistory`). The URL of the
  current entry always says what is on screen. Escape does the same but never wipes typed words.
- **Other apps** (U78): the Android app answers `google.navigation:` links. The link goes to the page whole
  (`#nav=…`, `parseNavLink`): the destination's card opens with Getting there on show. Nothing is routed until the person
  taps Route (a routing server is asked only from a tap, as ever). Launcher shortcuts: "Search here", "Saved".
- **Small ones** (U98–U101). An error on the map's line is a bordered notice at 14 px; with the map folded away it comes as
  a chip that STAYS (`Chips.warn`) with its action. Location refused on the web offers "Type a town"; no fix offers "Try
  again". A tap on the bar between map and list no longer hides the map (drag does; a folded map still comes back on a
  tap). The first 10 rows carry a number and so does their dot. On a touch screen chips, pills and the status action are
  44 px. Words: "Correct this place (OpenStreetMap)", "Everything on file for this place", "Tell eumaps what “x” means",
  "Get exact minutes", "Save this area for offline", "Travel times" (the mode), "Google ratings (needs a server your group
  runs)". The mark at the top left is the mark, not a second Settings button (the gear is). The gear has "Mark the middle
  of the map" — the visible door to the long press.
- Also: a half-written category survives the sheet being put away (only Cancel, Save, Delete end it); a save that the
  device refuses says so; share that fails copies instead and says so.
- **Not done — an interface language (U102).** Every shown string is written in `index.html`, `ui.js`, `main.js`,
  `plain.js`, `route.js`, `markers.js`, `transit/view.js`, `record.js` (roughly 600 strings, many built from parts:
  plurals, "open until …", the legend's sentences). A translation system needs: every string behind one `t(id, vars)`
  with plural rules (Intl.PluralRules) — the knowledge layer's `t()` already does this for a handful; sentence templates
  instead of concatenation; dates and hours through Intl with the chosen locale; a language setting; and one file per
  language beside `web/data/words/`. Several days of mechanical work plus the translations themselves.

## 2026-11-22 — zoom is a dimension; open before closed on the map; "Saved" is a door, not a chip

- **Zoom tiers** (Jim: "I zoom out to see all of Europe and there still neighbourhood grocery named in Leipzig"):
  street ≥ 15, district ≥ 12, city ≥ 10, country ≥ 5, world — `docs/ZOOM.md`, numbers in `markers.js` `TIERS`. Below
  zoom 10 no place is drawn, named or tappable (it was: the 12 leaders' names and the open place's had NO lowest
  zoom, the dots and their 16 px targets neither); below 12 nothing is looked for (already so). Kept out there: the
  saved stars (smaller, quieter), the open card's place as an unnamed mark. A tap on a country / region / city name
  goes there, from the tiles on the screen alone.
- **Open before closed on the map** (Jim: "closed places are being named and prioritized for taps above open ones"):
  the list's order is unchanged; the map's names, drawing order and taps go open → unknown → closed (ZOOM.md › Open
  before closed). The legend says it ("Names", "Taps", "Opacity").
- **"Saved" was a chip that was not a chip** (Jim: "highlighted as if it can be deselected like all the other identical
  buttons but brings up a list"). It had the chips' shape with an amber edge — the look of a filter that is on — and
  opened a sheet. Rule: **in a row of chips, only what searches or filters is a chip; what opens something is a door**
  — plain words with a › after them, no outline, set apart by a rule (`.door`, ui.js `renderQuickKinds`). "Saved" and
  "More kinds" (a dashed chip that opened a sheet) are doors. In the list's header the two drop-downs ("Open for…",
  "Any distance") looked like the switch "Open now" beside them: they now carry a caret. "Filters" keeps its pill: it
  has its own icon, is pinned, and counts what is on.

## 2026-11-22 — map layers; geography when zoomed out (docs/QUESTIONS_2026-11-22.md Q5–Q7)

Jim, Q5: "showing real geography is awesome, having more layers in general is a future feature request for eumaps
we get a lot. so could be the time to develop the layers already." Q6: small points at city zoom stay. Q7: saved
stars quieter and smaller far out stay.

- **What the map draws** (confirmed in the code): four OpenFreeMap styles by URL (`STYLE_URLS` in main.js: `dark`
  the default, `liberty`, `positron`, `bright`), OpenMapTiles-schema vector tiles from `tiles.openfreemap.org/planet`,
  MapLibre GL 5.6.0 from unpkg (bundled in the Android app). Dark or light is the person's choice of style, nothing
  automatic. The service worker never keeps a style or a tile (network only): only the app shell.
- **One Layers control** (`web/src/layers.js`, docs/ZOOM.md › Layers): a button on the map opens a sheet — base map
  (Dark · Standard · Light · Bright; "Liberty" is now called Standard everywhere), six overlays, relief, the globe.
  Nothing chosen = the map as it was.
- **Overlays cost no request**: each is drawn from the vector tiles already fetched. First set: public transport,
  cycling, paths and peaks, water, parks and protected areas, borders. Buildings and street-level things were left
  for later; routes (bus lines, cycle networks, hiking trails) and contours are not in these tiles at all.
- **Geography below zoom 10** is restyled by default (docs/ZOOM.md › Geography): the dark style drew its names in
  grey `rgb(101,101,101)` at 10 px on `rgb(12,12,12)`, its water at `rgb(27,27,29)`, borders at 23% grey, and no
  sea names or peaks at all — which is the complaint. Styles are read by what their layers draw, not by layer ID.
- **Relief**: OpenFreeMap documents one relief source, the Natural Earth shaded-relief pictures its own `liberty`
  style uses (zoom 0–6, same host, no key). So: Standard has it; on the other base maps "Relief far out" adds the
  same pictures (off by default, and the switch says the server is asked for more). No other host is contacted.
- **Real terrain was NOT added** (it needs a second host — a decision for Jim). The library supports hillshade
  and 3D terrain from elevation tiles; OpenFreeMap serves none. Options, none of them checked beyond their own
  public description — terms and limits to be read before any is used: (a) Mapterhorn (open elevation tiles, no
  key; a young volunteer service); (b) the "Terrain Tiles" open dataset on AWS (Mapzen terrarium tiles, no key,
  attribution list required); (c) MapTiler terrain (account + key, free tier metered: a key cannot ship in an open
  app without a proxy). Cost in requests for any of them: elevation tiles at every zoom the map is looked at, about
  as many again as the vector tiles (one 256/512 px picture per map tile), where the Natural Earth relief costs a
  dozen small pictures and only far out.
- **Globe**: MapLibre 5.6.0 has it (globe came with 5.0); offered as a switch, off by default — not seen on a
  phone yet.
- **Strings**: the sheet's 27 strings go through `Knowledge.t` (`words/<lang>.json` › `ui`, English where a
  language has none): English, German, French and Japanese are written; the other 22 languages show English.


## 2026-12-17 — a search reaches further when it finds too little; "Search this area" at once

Jim: "eumaps search should expand radius if no good hits in its smart feature slighly, within reason, rectangles arent a
natural shape so dont force it to be precise, but a search of reasonable balance, then as users zoom in or out it
immediately offers search this area which does do direcly exactly in the rectangle."

- **Round.** The ordinary search is a circle around the middle of the view (`area.js aroundArea`): the whole picture and
  15% beyond its corners, at least 2.5 km. The box around it is what is loaded, less the tiles wholly in its corners.
- **Further, once.** Fewer than three answers (tier ANSWER, the filters on) for food, or none for a kind beyond food: the
  circle grows 1.8 times, up to 15 km (`SearchSession.widen`, `reachFurther`). While typing only what the device holds
  is looked at; after an explicit search, one more request for the new ring, after the first ended. The count says
  "within 4.5 km"; the legend says why. Other words over the same ground start from the near circle again.
- **"Search this area" at once.** With words on the list, any zoom of a tenth of a level or a pan of 8% of the view a
  person makes offers it (`OFFER_ZOOM`, `OFFER_SHARE`); the app bringing a place into view still needs the old, larger
  move. It is the view exactly and never reaches further. With nothing typed the list still follows the map as before.
