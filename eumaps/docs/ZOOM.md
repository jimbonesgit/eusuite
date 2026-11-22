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
| **district** | 12 | 1–5 km | every result a dot, smaller | 12 (`LABEL_TOP_N`), open ones first, and the numbers 1–10 | opens the place | yes — places are looked for from here in |
| **city** | 10 | 5–20 km | small quiet points, fading towards zoom 10: where places gather, not which they are | 3 (`CITY_LABEL_N`), open ones first; no numbers | opens the place (a smaller target) | **no** |
| **country** (region, country) | 5 | 20–600 km | **none** | **none** | a city, region or country name: goes there | **no** |
| **world** (continent, world) | below 5 | more | **none** | **none** | the same | **no** |

(MapLibre zoom, 512 px tiles: zoom 10 is about 50 m per pixel at Leipzig's latitude, 75 m at Bangkok's.)

## Country and world: nothing local

Below zoom 10 every layer of places has stopped (`minzoom` on the target, the dots, the glow, the
numbers, all four name layers): nothing local is drawn, named or under the finger — not a shop's
name, not a dot, not the number of a list row. The map is geography: what the base style draws there
(countries, regions, cities, borders, water).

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
`water_name`, `mountain_peak`, `park`, `aerodrome_label`): the name in the phone's language where
the tile carries it, the local name beside it. No server is asked, and no bounds are known — which
is why a country goes to a fixed zoom and not to "fit this country".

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
The MAP now has its own (`mapPriority`, `pickTap`, `CLOSED_DIM`, `CLOSED_LABEL` in markers.js):

- **names**: placed open now first, then hours unknown, then closed — the list's order within
  each; the 12 (and the city tier's 3) named first are the head of THAT order;
- **dots**: within a rank an open dot is drawn over a closed one; in a search a closed dot is at 55%
  of its rank's opacity and its name is grey (before a search "how lit" already said it);
- **taps**: of the dots under the finger, the one with the least (distance + 0 px open / 5 px
  unknown / 10 px closed), then the earlier in the list. Where dots touch or overlap the open one
  is taken; a closed place is still taken when the finger is plainly on it.

## Not decided here (questions for Jim)

- **Terrain.** Whether mountains and relief show when zoomed out depends on the base style chosen
  in Settings (the four OpenFreeMap styles). Changing what a style draws, or adding a relief
  source, is a new data source: not done.
- **Clusters with a count** ("23 places") in the city tier were not built: the tier shows density
  as points. The "little number 2" was never a cluster — it was the list's row number 2, the one
  number left showing when ten numbered dots lay on each other; numbers now stop at zoom 12.
