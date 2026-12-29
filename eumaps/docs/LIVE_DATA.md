# eumaps — live data: why it failed, what goes over the wire, what changed

2026-11-17. Written from the code and the repo's own history. **Nothing was
requested from any public server while writing this** (the rule since
2026-10-30). Everything about a third party's current behaviour is marked
**to verify**; §6 is how Jim can verify it himself in five minutes.

The question: *"it only seems to work with the baked layer, not accessing
real live data, refusing my connection."*

Short answer: the live path was built in a way a public Overpass server is
right to refuse — several requests per search, up to five at once, three of
the five "mirrors" being one and the same service — and the home connection
was then refused outright by the main instance. That part is ours and is
fixed (§4). Whether the home address is *still* refused is the one thing only
Jim can see (§6). The structural answer for travel is not "ask harder" but
"keep what was fetched" and "bake the trip" (§5).

---

## 1. What "live" means in eumaps

Places come from three sources, in this order (`web/src/overpass.js`,
`loadBounds`):

1. **This device** — tiles already fetched (IndexedDB `tiles`), kept areas.
2. **The baked food layer** — static files (`./food/` in the APK: Saxony and
   Ontario; or the address in Settings). No Overpass at all where it covers.
3. **Live** — a public Overpass server, for ground the layer does not cover.

Independently, the map's own vector tiles (OpenFreeMap) carry every food
place's name and type, so outside a baked region the list is **never empty**
— but those "thin" places have no cuisine, hours or diet. That is what "only
works with the baked layer" looks like in use: away from Saxony and Ontario a
search for `pho` can only match names.

The region lookup (`areaCodes`: which country and region the searched area
is in) is **no longer a request** (2026-11-17, late; §10). Until then it was
one Nominatim reverse request per 0.25° cell per 90 days, sent unasked, with
Overpass `is_in` as its fallback.

## 2. On the wire — before today's fix, and now

| | Before (as shipped until 2026-11-17) | Now |
|---|---|---|
| Endpoints | `overpass-api.de`, `lz4.overpass-api.de`, `z.overpass-api.de`, `overpass.kumi.systems`, `overpass.private.coffee` | `overpass-api.de`, `overpass.private.coffee`, `overpass.kumi.systems`, `overpass.openstreetmap.fr` — one list in `LIVE.endpoints`, editable in Settings |
| Independent services among them | **3** (`lz4.` and `z.` are names of the main instance's own servers — **to verify**, and whether those names still exist) | 4 (**to verify** each address and policy, §7) |
| Order | last one that answered first; then list order | the same |
| In flight at once | up to **5**: a server silent for 10 s got the next one asked *alongside* ("hedging"), a failing one got the next asked *at once* | **1**, always |
| Requests per search of new ground | `ceil(tiles / 4)`, back to back: **3–5** for the smallest ordinary search (5 × 5 km = 12–25 tiles at 40–55° latitude), plus `is_in` beside them when Nominatim failed | **1** (and no `is_in`, ever: §10) |
| When | until 2026-11-17 morning: after every map move (600 ms quiet). Since then: explicit searches only | explicit searches; since 2026-12-28 also, with nothing searched, ground the device has never held, once the map has rested on it 1.5 s (tested: none while it moves, none for held ground) |
| Query | `[out:json][timeout:60];( nwr["amenity"~"^(…)$"](tile); nwr["shop"~"^(…)$"](tile); ×4 tiles );out center tags meta;` | `[out:json][timeout:25][maxsize:67108864];( the same two statements per RECTANGLE of merged tiles );out center tags meta;/* eumaps food finder: … */` |
| Declared cost | 60 s, default memory (512 MB — **to verify**) | 25 s, 64 MB. A server admits a query by what it *declares* (**to verify**), so a modest declaration is admitted sooner |
| Area per request | 4 tiles ≈ 9–24 km² | all missing tiles of the search, at most 36 (≈ 85 km² at 51° N, ≈ 200 km² at the equator) — fewer, larger requests are what the Overpass operators ask for |
| Output | one point per place, tags, element date (`meta` feeds the "hours may be old" hint). No geometry, no member recursion | the same |
| Client timeout | 60 s per server | 40 s |
| A slow answer | treated as a reason to ask a second server too | waited for |
| 429 | server set aside 10 min, fixed | set aside 2, 4, 8 … 60 min while it keeps refusing; `Retry-After` obeyed when readable (see below) |
| 502 / 503 / 504 | 60 s | 1, 2, 4 … 30 min |
| Refused / unreachable | 15 min if it failed within 5 s, else 30 s | 1, 2, 4 … 30 min; **not counted against the server when the device itself is offline** |
| HTML error page with status 200 | `res.json()` threw → "Unexpected token <" | read as text and classified (`rate_limited` → limit; "timeout / too busy" → busy; anything else → "not map data", e.g. a hotel Wi-Fi sign-in page) |
| `remark: "… timed out"` in a 200 answer | caught | caught, and the incomplete answer is never filed as tiles |
| After every server failed | next search starts over with all of them | at most 2 servers per search; the rest only on a tap ("Try another server"); with all set aside **nothing is sent** and the status says how long |
| Cache | per z14 tile, 7 days, IndexedDB. An expired tile was *withheld* until refetched | 7 days; an expired tile is **shown at once** and refreshed behind; if the refresh fails it stays. Kept areas never expire |
| Service worker | not involved: GET same-origin + unpkg only; not registered in the Android app | the same (version bumped to `eumaps-v12` for the new file list) |
| Through the proxy (`eumaps/worker`) | no — direct from the page | no (§5.3) |
| What the user saw on failure | "OpenStreetMap is not answering right now (…)" or "details not answering yet" | which server, what it did, how long it is left alone, and a button when another can be tried |

**What identifies the client.** A page cannot set its `User-Agent`; the
request is a plain form `POST` (a "simple" cross-origin request, so no CORS
preflight). The server sees:

- the **IP address** — the thing rate limits and blocks are keyed on;
- `Origin` / `Referer`: on the web, wherever `web/` is hosted; in the Android
  app, `https://appassets.androidplatform.net` (`MainActivity.kt`, the
  standard WebView asset origin — shared by every app that uses it);
- `User-Agent`: the browser's; in the Android app the WebView's with
  `eumaps-android/<version>` appended;
- some WebView versions add `X-Requested-With: com.eumeter.eumaps` (**to
  verify**; being phased out);
- now also the comment inside the query naming eumaps — the only honest
  self-identification open to a page.

**`Retry-After`.** The code honours it, but a page can read a cross-origin
response header only if the server lists it in
`Access-Control-Expose-Headers`; `Retry-After` is not on the list browsers
allow by default. Whether any Overpass instance sends and exposes it is **to
verify** — if not, the doubling set-aside above is what applies.

## 3. Ranked causes

**1. The main instance refused the home connection — a block, not a rate
limit — and it was earned by our own traffic.** Evidence:
`docs/DECISIONS.md` 2026-10-30 ("overpass-api.de refused his whole
connection — every address, even /api/status — most likely a temporary block
after our own heavy testing"; "overpass-api.de and z answer 429, lz4 fails
outright, kumi and private.coffee hang"), the Android note of the same week
("Overpass's servers refused connections during the session (all five
mirrors)"), and the project memory of Jim's address being blocked on
2026-10-30 after automated hits from the development machine. The phone on
home Wi-Fi shares that address. A refused connection cannot be fixed from
inside the app; whether it still stands is §6 step 1.

**2. Our request pattern — the reason for 1, and enough by itself to earn
429s on a clean address.** From the code as it was:
- Three names of one service in the fail-over list, so "try the next mirror"
  after a 429 meant knocking twice more on the same door, at once.
- Hedging: any answer slower than 10 s started a second request in parallel,
  a third at 20 s. Overpass's public instance allows about two running
  requests per address (**to verify**); the hedge itself filled them.
- 3–5 requests back to back per search. This morning's change (a search
  covers at least 5 × 5 km) made requests rarer — no more searching on pan —
  but each search of new ground *larger*: 12–25 tiles where a street-level
  view used to need 2–6. At 50° N and above, the smallest search exceeded
  the 20-tile cap and was cut off with "zoom in to see everything", which
  zooming in could not cure.
- `[timeout:60]` with default memory declared for a query that needs a
  second or two.
- A request abandoned by the app (a new search) keeps its slot on the server
  until the server notices.
- The region lookup fell back to Overpass `is_in` (an expensive query)
  beside the place requests, and a failed lookup was repeated on every
  search.

**3. Fallbacks that were not fallbacks.** Of five addresses, three were one
service; the remaining two "hang" from Jim's connection (DECISIONS). So
with the main instance refusing, nothing was left — which is exactly "only
the baked layer works".

**4. Client-side handling.** Real, but secondary:
- slow treated as a cue to add load (hedge) rather than wait;
- every failure collapsed into one vague sentence, so the cause could not be
  read off the screen;
- expired tiles were withheld instead of shown, so a place visited eight
  days ago was blank while the server refused;
- a way whose centre fell just outside the requested tiles was filed under
  the *neighbouring* tile, which then counted as fetched for a week while
  holding one place (`perTile.set(k, [e])`) — holes in the list that looked
  like missing data.

**5. WebView origin / CORS / mixed content / service worker — unlikely.**
The same engine fails the same way in a desktop browser (DECISIONS: the
first notes are from the web build). The page's origin in the app is
`https://`, so nothing is mixed content; the manifest has `INTERNET`;
`shouldInterceptRequest` passes everything that is not the app's own files
or the pinned MapLibre; the service worker ignores POST and other origins
and is not registered in the app at all. Overpass instances answer
cross-origin pages (`Access-Control-Allow-Origin: *` — **to verify** per
instance). What cannot be ruled out from here: an instance filtering on the
generic `appassets.androidplatform.net` origin. §6 step 4 tells this apart
(the app would say "unreachable" on mobile data where the phone's browser
gets an answer).

## 4. What was fixed (all in `eumaps/web/`, one engine for web and Android)

| | Where |
|---|---|
| One config object for everything about the live path: `LIVE` (endpoints, timeouts, tile cap, TTL, gap, back-off table, the query's self-description) | `src/overpass.js` |
| One request per explicit search: missing tiles merged into rectangles (`tileRects`, `planRequest`); too scattered → their bounding box | `src/overpass.js` |
| One request in flight; identical requests join; 2 s between requests; a caller leaving cancels only itself | `OverpassClient.run` |
| No hedging. Fail-over only on failure, in order, at most 2 servers per search, never a loop, never automatic retry | `OverpassClient.ask` |
| Failures told apart: `offline · wait · limit · busy · timeout · unreachable · bad` (`LiveError`), each with its own set-aside that doubles and persists across restarts; `Retry-After` honoured within 30 s – 1 h | `attempt`, `setAside` |
| Smaller declared cost (`timeout:25`, `maxsize` 64 MB); the query names eumaps | `buildFoodQuery` |
| Three aliases of one service removed from the defaults | `LIVE.endpoints` |
| Server list is a setting: Settings › Places › **Live OpenStreetMap servers**, one address per line, empty = built-in; https only | `src/ui.js`, `prefs.liveEndpoints` |
| Status says what happened and offers **Try another server** while one is unasked; with all resting: "next try in N" and no request | `main.js loadView`, `liveMessage` |
| Expired tiles shown first, refreshed behind, kept if the refresh fails | `loadBounds` |
| Neighbour-tile poisoning fixed (an element outside the asked tiles is shown, not filed) | `loadBounds` |
| Cap raised from 20 tiles in 5 requests to 36 tiles in 1; the cap now counts only tiles that must actually be asked | `loadBounds` |
| Region lookup: never beside a failing place request, never repeated within 10 min, nothing when offline — and since the evening of 2026-11-17 found on the device, no request at all by default (§10) | `areaCodes`, `src/region.js` |
| **Save this area for offline** (§5.1) | `src/keep.js`, gear menu, Settings › Kept areas |
| Service worker `eumaps-v12` | `sw.js` |

Request volume, for scale: a week in a new city, searching twenty different
parts of it, is now **about twenty requests in the week** (each part once,
then from the device), where it was 60–100 plus hedges.

## 5. The structural answer for travel

### 5.1 Save this area for offline (built)

Gear menu › **Save this area for offline** (ghosted until something live is loaded). The
tiles of the searched area are marked kept: never refetched by themselves,
never expired, spared by "Clear cached map data", listed (and removable) in
Settings › Kept areas. It costs **no request** — it marks what the search
already brought — so keeping a city is: search its parts once on hotel
Wi-Fi, keep each. From then on those places search in full with no
connection.

Limits, said plainly: the **map picture** is not kept (tiles come from
OpenFreeMap; offline the places are dots on plain ground and the list works
in full); a kept area is as large as the search was (≥ 5 × 5 km); kept
places age — Remove and search again to refresh. Placement of the action in
the gear menu is a first choice for Jim to overrule.

### 5.2 Bake the trip (exists; `docs/HOSTING.md`)

For a whole region or country the right tool is the baked layer: one
Geofabrik extract → `bake/bake.py` → static files, hosted as HOSTING.md §4
describes or carried in the APK. Saxony is 9 MB, Ontario 26 MB; a country is
tens to low hundreds of MB. A trip to Peru is "bake Peru the evening
before". This is the only path that involves no third party's patience at
all, and the one to prefer whenever the destination is known ahead.

Worth deciding (not built): a **world** food layer. Rough size from the two
bakes (≈ 450 bytes per place raw): a few GB raw, around 1 GB compressed
(**to verify** by counting), and it needs HOSTING.md §6's two-level index
plus object storage rather than GitHub Pages. With it, live Overpass becomes
a rarely-used freshness path instead of the base for travel.

### 5.3 Routing live queries through Jim's own worker — considered, not built

| | For | Against |
|---|---|---|
| Shared IP reputation | a blocked home address is bypassed | every user then shares **one** reputation (and Cloudflare's shared egress addresses, which public instances may already limit — **to verify**); one person's burst blocks everyone; it is exactly the anonymous-proxy pattern operators object to |
| Edge caching | a group searching the same city would hit Overpass once per tile | needs a cacheable GET-per-tile design (a second query shape), and it is a small-scale re-invention of the baked layer |
| Honest identification | a server *can* set `User-Agent: eumaps/0.1 (+contact)` — the one real gain | the comment in the query now does that without a server |
| Privacy | — | Jim's worker would see everyone's map positions; today nobody of ours does |
| Cost / effort | within Workers' free tier | another moving part to deploy and watch |

Verdict: **no** as the default. It helps one person evade a block and makes
the group's access more fragile. If ever wanted, it needs no code in the
app: a worker that forwards `POST /api/interpreter` is just another address
in Settings › Live OpenStreetMap servers. The better use of a small server
is hosting baked layers.

## 6. Five-minute checklist (Jim, on the phone — these are *your* taps, not automation)

1. **Is the home address refused?** On home Wi-Fi, open in the phone's
   browser: `https://overpass-api.de/api/status`
   - A short text page ("Connected as: …", "Rate limit: 2", "2 slots
     available now") → **not blocked**. Go to 3.
   - The same page but "Slot available after …" → rate-limited right now;
     wait the seconds it names.
   - No page at all (refused / timed out) → **the address is blocked there**
     (cause 1). Step 2 confirms.
2. **Same link on mobile data** (Wi-Fi off). Loads here but not on Wi-Fi →
   the block is on the home address. Nothing in the app can lift it; it
   lapses or is lifted by the operator (the instance's usage page names a
   contact — **to verify**). Meanwhile the app uses the other servers, and
   baked/kept areas need nobody.
3. **The other servers**, same way:
   `https://overpass.private.coffee/api/status`,
   `https://overpass.kumi.systems/api/status`,
   `https://overpass.openstreetmap.fr/api/status` (paths **to verify**). Any
   that shows a status page can be moved to the top of Settings › Live
   OpenStreetMap servers. Any that does not exist: delete its line.
4. **What the app says.** Install today's build, move the map to a city
   outside Saxony and Ontario (Prague, say), and read the line on the map:

   | The line says | It is |
   |---|---|
   | nothing, and rows show cuisines / hours | live works |
   | `<server>: limit reached, wait N` | cause 2 or a still-warm limit; one tap on **Try another server**, otherwise wait |
   | `<server>: unreachable (refused, blocked, or no connection)` | on Wi-Fi only → cause 1. On mobile data too, while step 1 loads in the browser → cause 5 (the app's origin is being filtered): tell me, the fix is then a server-side relay or a different origin |
   | `<server>: busy (504)` / `no answer in 40 s` | that server's load; the next one is tried |
   | `<server>: no map data` | a sign-in page (hotel / café Wi-Fi) or a wrong address in Settings |
   | `No network — showing what is on this device.` | the phone is offline |
   | `Every OpenStreetMap server is resting … next try in N` | all were refused recently; the app is deliberately not knocking |
5. **One hand-made query** (optional, proves the data path end to end), in
   the phone's browser:
   `https://overpass-api.de/api/interpreter?data=[out:json][timeout:5];node[amenity=cafe](50.087,14.420,50.089,14.424);out;`
   → a page of JSON with a few cafés = that server serves this address.

## 7. To verify before a release

- Each default address and its operator's current usage policy (the main
  instance has published daily request and volume guidelines; the others
  state their own). Remove any that asks apps not to use it.
- Whether `lz4.` / `z.overpass-api.de` are aliases of the main instance (the
  assumption behind dropping them).
- Per-address slot count and how admission weighs `timeout` / `maxsize`.
- `Access-Control-Allow-Origin` and `Access-Control-Expose-Headers` on each
  instance (decides whether `Retry-After` is ever readable).
- That `[maxsize:…]` and a trailing `/* comment */` are accepted by every
  listed instance (both are standard Overpass QL; step 4 above proves it for
  whichever server answers — if a server answers `400`, the app says "no map
  data (400)" and does not carry the query to the next server).
- None of this has run against a real server or on a real phone: the tests
  script every answer (`tests/engine.test.js` "live: …" sections,
  `tests/livepath.test.html`).

## 8. Tests (all offline, fetch stubbed)

    tests/run_browser_tests.sh                               # 405 checks then (970 now); the "live:" and "kept areas" sections
    tests/run_offline_app_test.sh tests/livepath.test.html   # 30 checks in the real app, far from any baked layer
    tests/run_offline_app_test.sh                            # the existing 115

Covered: the query's shape and declared cost; one request for six tiles;
nothing sent for the same area; an overlapping area asks only for its new
tiles; expired tiles shown then refreshed; identical requests joined; one in
flight; fail-over order A → B, then C only when asked again; nothing sent
while all are set aside; back-off 2 → 4 → … → 60 min and cleared by an
answer; `Retry-After` obeyed and capped; set-asides surviving a restart;
every error kind; no request on pan, zoom or resize in the real app; the
status text and the "Try another server" button; Save this area for offline, its
survival of "Clear cached map data", and a search a year later with no
network.

## 9. Beyond food: the same one request, asking only for what the search needs (2026-11-17, night)

eumaps now also finds pharmacies, stations, museums, shops (`docs/KNOWLEDGE.md`).
Nothing above changes; this is what was added to the live path.

| | |
|---|---|
| A food search | exactly the query of §2 (`buildQuery` with food alone **is** `buildFoodQuery`, tested to the letter) |
| A kind search ("pharmacy") | `nwr["amenity"="pharmacy"](rect);nwr["healthcare"="pharmacy"](rect);` — the kind's own tags (`web/data/kinds.json`), nothing else. Several kinds: values of one key together, `nwr["amenity"~"^(atm|bank)$"]` |
| A thing search ("sunscreen") | the kinds that likely have it (drugstore, pharmacy …). Food kinds among them (a supermarket) are already on the device from the food base |
| A name search (a word nobody knows) | `nwr["name"~"Larco",i](box);` — ONE name match, for the longest unknown word, within the searched area (at most 36 tiles) |
| A name looked for further out | only on the tap "Look within …": ONE request for the name alone, over 15 km each way, then (another tap) 40 km: `nwr["name"~"belm|onte",i](box);` (`findNamed`, `wideNameStatement`). A word nobody knows of six letters or more is asked by either half, so one wrong letter does not lose it; the device judges what comes back. Kept a week: the same tap asks once |
| In any language | the SAME request: "pharmacy", "Apotheke", "farmacia", "薬局" all become `amenity=pharmacy` on the device — the language typed never reaches the server (`tests/languages.test.js`, all 26 languages). Only a name search sends words, as typed |
| Never | "everything": no query asks for all tags of an area |
| When | only on an explicit search: Enter, a kind chip, "Search this area", the location button, the status line's **Search**; and food for ground never held where the map rests with nothing searched. **Typing sends nothing** — the status says "Not on this device yet — a search asks OpenStreetMap once." |
| How many | still **one** request per explicit search: new ground and a kind together are one query holding both parts. One more, at most, once the first has ended, when it found too few answers and the search reaches further (`reachFurther` in main.js, docs/DECISIONS.md 2026-12-17): only the ring it newly covers is asked |
| Kept | per kind and tile (`g/<kind>/<tile>` in the tile store), a week, empty tiles included; a name search's answer with the box it covered. The same kind or name again in the same ground asks nothing. "Save this area for offline" keeps the kinds searched there too |
| Declared cost, fail-over, set-asides | unchanged — the same `LIVE`, the same `OverpassClient.run` |
| In a baked region | nothing is sent: the layer's `places/` bundles answer |
| What the server learns | which kinds of place were asked for (as tags), or one word of a name — beside the rectangle it learned anyway. Not the words as typed |

**To verify** (nothing was sent to check): that every instance accepts a
case-insensitive name regex (`["name"~"…",i]`) within the declared 25 s /
64 MB for a 36-tile box in a dense city — it is the one statement here whose
cost depends on the area's size rather than on an indexed tag value. If it
proves heavy, `LIVE.maxTiles` for name searches is the knob. The same goes for the wider
name request (`NAME_REACH`, up to 80 km across): never sent to a real server from here.

Tests: `tests/general.test.js` ("the ONE query asks only for what the
search needs") and `tests/general.test.html` (the real app in Lima, every
answer scripted).

## 10. The region lookup: on the device first (2026-11-17, late)

Which country and region a searched area is in used to be asked of
Nominatim's reverse geocoder for every new area — by default, without the
ask — with an Overpass `is_in` query when that failed. The online name
*search* on the same service had been made opt-in that day on policy
grounds; the lookup now follows the same rule. `OverpassClient.areaCodes`:

| | Source | Gives | Sent |
|---|---|---|---|
| 1 | The baked layer's record of its regions (`index.regions`, from `bake.py --region` / `--stamp-regions`), by the extract's own boundary | country + region, exact | nothing |
| 2 | An answer the name service gave for this 0.25° cell within the last year (IndexedDB `areas`) | country + every region level | nothing |
| 3 | The country grid carried with the app: `web/data/country_grid.bin` (369 kB, cells of 1/64°, 60° S – 84° N; `bake/bake_countries.py`) | country only, to about a kilometre of a border | nothing |
| 4 | The place-name service — **only** when a person set one in Settings, left "Allow asking a place-name server" on, **and** agreed to that server | country + every region level | `GET <its address with /search → /reverse>?format=jsonv2&zoom=10&addressdetails=1&accept-language=<phone language>&lat=<0.01°>&lon=<0.01°>` — the middle of the searched area rounded to about 1 km |

Step 4 runs through `RouteServices.getJson`: the same single file, the same
1.5 s gap and the same doubling set-aside as the name search; one request
per cell per year; a failed one is not repeated within ten minutes; nothing
when offline; never for an address that does not end in `/search`. It is
asked even where step 3 knows the country, because the grid has no regions
(a choice, recorded in DECISIONS). **Overpass is never asked where a place
is**: the `is_in` query is removed.

With steps 1–3 only, the app has the country and no region; with nothing
(open sea, a missing grid) it goes on without — README › "Where the map is"
lists what each feature does then.

The grid is built from data already on the machine and downloads nothing:
the timezone boundaries inside the baker's `timezonefinder` package
(timezone-boundary-builder, from OpenStreetMap, ODbL) and tzdata's
`zone.tab` (timezone → ISO 3166-1 code). A cell's country is the country of
the timezone at its middle. Its file format is described at the top of
`bake/bake_countries.py`; `tests/validate_data.py` reads it independently
and checks ten places.

Tests: `tests/engine.test.js` "region: the country is found on this device;
a server only where a person set one" (the real grid; scripted layer and
service answers), `tests/general.test.html` (the real app in Lima: nothing
before the yes, one reverse lookup after it), `tests/generalbaked.test.html`
(Leipzig: Germany · Saxony from the layer). **To verify** (nothing was
sent): that the reverse endpoint of whichever server is set answers a
cross-origin page and carries `ISO3166-2-lvl*` in its address.
