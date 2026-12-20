# Zoom is a dimension

Jim, 2026-11-22: "I zoom out to see all of Europe and there still neighbourhood grocery named in
Leipzig … imagine users exploring world maps and geography."

What the map is FOR changes with how far out it is. eumaps has five tiers. The numbers live in ONE
place, `web/src/markers.js` (`TIERS`, `FETCH_MIN_ZOOM`, `PLACES_MIN_ZOOM`, `CITY_LABEL_N`); the map's
layers, the legend's "Zoom" line and the tests read them from there. Change a number there, never
in a layer.

| Tier | From zoom | A phone shows about | Places | Names of places | A tap | Fetching |
|---|---|---|---|---|---|---|
| **street** | 15 | under 1 km | every result a dot, full size from 17 | every result, where its name has room | opens the place | yes |
| **district** | 12 | 1–5 km | every result a dot, smaller | 12 (`LABEL_TOP_N`), open ones first | opens the place | yes — places are looked for from here in |
| **city** | 10 | 5–20 km | small quiet points, fading towards zoom 10: where places gather, not which they are | 3 (`CITY_LABEL_N`), open ones first | opens the place (a smaller target) | **no** |
| **country** (region, country) | 5 | 20–600 km | **none** | **none** | a city, region or country name: goes there | **no** |
| **world** (continent, world) | below 5 | more | **none** | **none** | the same | **no** |

(MapLibre zoom, 512 px tiles: zoom 10 is about 50 m per pixel at Leipzig's latitude, 75 m at Bangkok's.)

## Country and world: nothing local

Below zoom 10 every layer of places has stopped (`minzoom` on the target, the dots, the glow,
all four name layers): nothing local is drawn, named or under the finger — not a shop's
name, not a dot. The map is geography: what the base style draws there
(countries, regions, cities, borders, water), made legible and filled in (› Geography).

What stays is only what is the person's own:

- **saved stars**, smaller and quieter the further out (half size and 65% at zoom 5). A tap on one
  goes to it, as a tap in the list of saved places does;
- **the open card's place**: a small gold mark, no name, not a target (`eumaps-places-open-far`) —
  where the place you are reading about lies in the country;
- the location dot, a drawn route, a marked spot.

The list is not touched by zooming (a move never costs the list — README "the map moving … is not
a search"). The map's line says once why the dots went: "Places show from city zoom in. Out here,
tap a city or a country to go there."

## Exploring

In the country and world tiers a tap on a name the MAP draws (`exploreTap` in main.js,
`geoFromLabel` in markers.js) says what it is in the family's chip — "Germany (Deutschland) —
Country", "Mont Blanc — Peak · 4808 m", "Ostsee — Sea" — and the map flies to it:

- a continent to zoom 3, a country to 5, a region (state, province) to 7, an island to 9;
- a city to zoom 12, where its places begin (the list then follows from what the device holds, and
  "Search this area" is one tap, as after any move); a town to 13, a village to 14;
- always at least one zoom level further in than now, never out; water, peaks and parks only centre.

Everything comes from the vector tiles already on the screen (OpenMapTiles layers `place`,
`water_name`, `waterway`, `mountain_peak`, `park`, `aerodrome_label`): the name in the phone's language where
the tile carries it, the local name beside it. No server is asked, and no bounds are known — which
is why a country goes to a fixed zoom and not to "fit this country".

## Finding by name

A name typed in the search box is looked for on the device, nothing sent (main.js `placeNameHits`, names.js), in
four lists: the baked gazetteer (towns, streets, stations of the baked regions), every country
(`country_points.json`), the **world list** — 7,291 cities and towns and 4,634 provinces, states and regions of the
world, from Natural Earth (`web/data/world_places.json`, `bake/bake_world_places.py`; Jim, 2026-11-23: "ship with
a world list of cities so names work offline") — and the names the map's loaded tiles carry. "Paris" typed in
Leipzig is a row "Paris · City · Île-de-France, France", in the reader's language (パリ · Île-de-France, フランス on a
Japanese phone); a place found in two lists is one row; rows go by how well the name fits, then how big the place
is (a town of 25,000 under the city of ten million of the same name) — never alphabetically.

- **a city** goes to zoom 12 (a town to 13), where its places begin, and is searched there — one look, from the
  tap (as a city tapped on the map, › Exploring);
- **a province, state or region** is fitted whole to its bounds (its mainland: Tokyo without the Ogasawara islands),
  as a country is; the words are cleared and nothing is looked for (no place is drawn out there).

Natural Earth's own first level is used, except in France, Italy and Spain, where it lists départements and
provinces: there the regions above them are added (Île-de-France, Campania, Andalucía) and a place says its region.

## Fetching

Nothing is asked for below the district tier (zoom 12): not a live server, not the device's cache,
not the map's own `poi` tiles (`searchHere`, `followHere`, `absorbMapPlaces`, `syncOffer` — all on
`MIN_ZOOM_FOR_PLACES = FETCH_MIN_ZOOM`). Zooming out and back asks for nothing (pinned in
`tests/app.test.html`, "zooming out looked for nothing").

## Open before closed (on the map)

Jim, 2026-11-22: "closed places are being named and prioritized for taps above open ones." The
cause: names were placed in the list's order and the first 12 OF THE LIST were the ones named — and
the list puts the surest match first, open or not; a tap took the nearest dot, open or not; and a
closed dot could be drawn on top of an open one. The list keeps its rule (DECISIONS 2026-11-21).
The MAP now has its own (`mapPriority`, `pickTap`, `FILL`, `CLOSED_LABEL` in markers.js):

- **names**: placed open now first, then hours unknown, then closed — the list's order within
  each; the 12 (and the city tier's 3) named first are the head of THAT order;
- **dots**: within a rank an open dot is drawn over a closed one; a closed place is an empty ring in the colour
  of its kind (hours unknown: half filled), with or without a search, and its name is grey;
- **taps**: of the dots under the finger, the one with the least (distance + 0 px open / 5 px
  unknown / 10 px closed), then the earlier in the list. Where dots touch or overlap the open one
  is taken; a closed place is still taken when the finger is plainly on it.

## Geography (below zoom 10)

Jim, 2026-11-22 (QUESTIONS Q5): "showing real geography is awesome". In the country and world tiers the map
IS geography, so there eumaps restyles what the base map draws — whichever of the four it is — and adds what it
leaves out. All of it comes from the vector tiles already on the screen: **no request is made for it**. The rule
is `web/src/layers.js` (`geographyPlan`, `WIDE_LABELS`, `INK`); main.js `applyGeography` applies it once per
loaded style; `tests/layers.test.js` and the "map layers" part of `tests/app.test.html` pin it.

The style is read by what its layers draw (`source-layer`, type, filter — `placeKind`, `styleInfo`), never by a
layer's ID, and whether the map is dark or light is read from its ground colour.

| What | Below zoom 10 | From zoom 10 |
|---|---|---|
| **Country names** | cream on a dark map (`#EFE6DA`), near-black on a light one; halo 1.6 px in the ground's tone | the style's own |
| **Region names** (state, province) | quieter (`#A99C8D` / `#75685B`), halo 1.4 | the style's own |
| **City names** | the brightest ink (`#F3E9DC` / `#231C16`), halo 1.5 | the style's own |
| **Town names** | between (`#C4B7A7` / `#4F443A`) | the style's own |
| **Water names** | blue (`#86AFD4` / `#2B648F`) | the style's own |
| **A small fixed text size** (under 13 px) | raised: countries 11→19 px, regions 10→13, cities 11→15, towns 10→12, water 11→14 over the tier | the style's own |
| **Borders** | added: countries a line (0.6→1.8 px), regions dashed from zoom 4, disputed borders dashed | the style's own |
| **Seas, lakes, great rivers** | added only where the style's water can hardly be told from its land (contrast under 1.3: the dark map), fading out by zoom 10 | the style's own |
| **Names of seas, lakes, bays** | added where the style names only water drawn as a line (the dark map) | — (overlay "Water") |
| **Peaks** | added from zoom 7 (where the tiles begin to carry them): the highest of each tile, with its height (m, or ft with miles) | — (overlay "Paths and peaks") |

Left alone: villages, suburbs, street names (not geography); a size the style already grades by zoom; and any
value the style itself changes with zoom over a range that reaches past zoom 10 (two zoom rules cannot be nested —
that layer keeps the style's value). A layer that ends below zoom 10 is simply given the wide-zoom value; one
that goes on is given `["step", ["zoom"], ours, 10, the style's own]`.

A tap out here (› Exploring) takes any of these names: a peak ("Mont Blanc — Peak · 4808 m"), a sea, a region —
and a river's name, which is written along its line and so is taken where the finger was.

## Layers

One button on the map (`#layers-btn`, with the other tools) opens the Layers sheet — a door, not a chip
(DECISIONS 2026-11-22). The choice is kept on the device with the other preferences (`mapStyle`, `mapOverlays`,
`mapGlobe`). With nothing chosen (Jim, 2026-11-23: "default when zoomed out: relief shown, borders shown, and
globe mode"): Dark, with **Borders** and **Relief far out** on, as a **globe** far out (`DEFAULT_LAYERS`). A device
that kept the old defaults is given these once (`layerDefaultsOnce`, `mapLayersV`); after that every switch is the
person's.

- **Base map**: Dark · Standard · Light · Bright — the four looks eumaps already had (OpenFreeMap's `dark`,
  `liberty`, `positron`, `bright`), named plainly; the gear's menu and Settings say the same names — and
  **Satellite** (› Satellite).
  Standard carries shaded relief of its own below zoom 7 (Natural Earth pictures from the same server).
- **Shown on the map** (`OVERLAYS`): Public transport (railways from zoom 6, tram and metro from 10, stops from
  13, their names from 15) · Cycling (cycle paths, from 11) · Paths and peaks (footpaths, tracks, steps from 12;
  every peak from 10) · Water (areas, rivers, names) · Parks and protected areas (and woods) · Borders (countries,
  regions from 3, districts from 9). Each is eumaps' own layers (`eumaps-ov-<id>-…`) over the base map and under
  eumaps' dots, drawn from the tiles already loaded: **switching one on asks nobody for anything**.
- **Relief far out**: the one switch that asks for more, and it says so — the same Natural Earth pictures
  Standard uses, from the same server (`reliefTiles`: only ever `tiles.openfreemap.org`), below zoom 7 only, about
  a screenful of 256 px pictures per view and never more than the 5,461 that exist. On by default (2026-11-23);
  on Standard it is shown as part of the base map; over Satellite it is not laid (the land is there to see).
- **Globe when zoomed far out**: MapLibre's globe projection (the library in use, 5.6.0, has it; it turns flat
  again by itself around zoom 12). On by default (2026-11-23).

### Satellite

Photographs from space under Dark's names, roads, railways and borders (`SATELLITE`, `satellitePlan` in
layers.js; Jim, 2026-11-23, after ROUND_2026-11-23 §12.1). The style's own ground (land use, woods, water,
buildings, river lines) is switched off, read by what each layer draws; geography paints no sea or rivers over
the pictures. Two open sources, one per view, never both:

- **far out (below zoom 6)**: NASA GIBS, Blue Marble shaded relief and bathymetry, Web Mercator, to zoom 8 —
  public domain, no key; NASA's acknowledgement in the credits.
- **from zoom 6 in**: EOX Sentinel-2 cloudless, the **2016** edition (CC BY 4.0 — the later editions are
  non-commercial), 10 m a pixel, pictures to zoom 14: a town is sharp, a street a blur. EOX's attribution, word
  for word, in the credits.

While Satellite is shown a short credit stays on the map (`#imagery-credit`); the whole credits, with links, open
from the © button. Choosing Satellite asks two more servers (its note in the sheet says so); nothing else does.
The addresses were read from the services' documentation only, never tried from the dev machine: the GIBS layer
and tile-set names are the first thing to check if the far-out pictures stay empty.

What the tiles do NOT carry, so no switch offers it: bus, tram and cycle ROUTES as lines of their own (only the
tracks and paths they run on), hiking-route networks, contour lines, mountain ranges as names.

## Not decided here (questions for Jim)

- **Real terrain** (hillshade that stays as you zoom in, 3D ground). The library can draw it (hillshade and 3D
  terrain from an elevation source), but OpenFreeMap has no elevation tiles: it needs a second host. Not built;
  the options are in DECISIONS 2026-11-22 › Layers.
- **Clusters with a count** ("23 places") are not built and not wanted (Jim, 2026-11-22: "small
  points is better"): the city tier shows density as points; no source is clustered.
- **No numbers** on the dots or on the list's rows (Jim, 2026-11-23: "don't put numbers on,
  that's a hallucinated feature"). They were the list's row numbers 1–10, never counts; removed.
