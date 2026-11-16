# euweather

The eu family's weather app: a forecast read as **one graph**, with every
depth one "More" away. Open model data, no account, no key.

## The plain screen

Place · temperature · one sentence ("Light rain until 14:00") · the next
48 hours as a graph (temperature line, rain bars, night bands) · the days.
Touch the graph to ask about an hour; tap a day to move the graph there.

## Going deeper: folds

Below the days is a column of **folds** (`Fold.kt`). Closed, each is one
line: what it is and the figure that matters most — so the closed column
already reads as a summary. Open one and the next level is there in place;
inside it there may be folds again (the table, the method, the source).
Nothing is on another screen that could be a level down on this one.

| Fold | Closed, it says | Open |
|---|---|---|
| **Usual for the date** | the middle half of this date's highs and lows, and how the forecast high sits on the median | the spreads drawn, with the forecast set among thirty years; "All of the climate here ›". Until fetched: one button to get the thirty years. |
| **Sun** | rise, set, length of day | every day's |
| **Which model does best here** | the closest model a day ahead and by how much | every model's miss and lean; take your forecast from the best; the full screen. Until measured: one button. |
| **Around here** | — | the place and the eight compass points 100 km off, hour by hour (nine points, one request, only when opened) |
| **Source** | model, grid point and height, when fetched | the facts and the request; "every hour as numbers ›" |

Full screens, each built of the same folds: **Climate** (This date · The
year · Months · Records · Years · Source — spreads, not averages),
**Which model does best here** (a fold per model; how the miss grows; how
it is measured). Two yardsticks: the archive's reanalysis (30 days, rain
too — but made with ECMWF's own system, so it tilts ECMWF's way), or, on
request, **a thermometer**: the nearest airport weather station's own
readings from aviationweather.gov (about eight days, temperature only,
nobody's model). The second is a second service and is asked only on a
tap; it is sent a box about 150 km across, to one decimal. **Source and numbers** (a fold per day of hourly figures),
and the **Map** (eumaps' base — the same vendored MapLibre and OpenFreeMap
styles — with measured radar, yesterday's satellite picture, your places
with their temperatures, and hold-a-spot to ask about it and save it as a
place).

**More** is settings only, each a fold headed by its current value: lines
on the graph (incl. "How sure": the 51 ensemble runs' spread; "Air
quality"), forecast from, compare models, your conditions, tell me, units,
appearance (family dark by default), what leaves the phone.

**Climate is in the weather, not beside it.** Once Climate has been opened
for a place, the plain screen shows what is usual for the date looked at
(and how the forecast high sits against the median) as a line that opens
Climate on that date; the graph carries the usual low-to-high as a faint
band behind each day; each day row has it as a thin line under its bar.

## Who it is for

Someone data-competent but not a meteorologist: wants to know where a
forecast comes from and what a claim rests on, resists the vague and the
unsourced, and does not want to be buried. So: figures with their counts,
spreads drawn rather than "average" asserted, each term explained once in
a sentence where it is used, and limits stated plainly (what a reanalysis
is not, what radar cannot see, what thirty days cannot tell).

## Rules it keeps

- **Every claim carries its figures and its source** (Jim, 2026-11-13: "we
  are all about data transparency … which models, where data is from, what
  is being used for claims"). "Usually 4° to 9°" says how many days of which
  years it averages; a trend says how it was fitted; every data view ends in
  where it came from (`Facts`) down to the request URL; tables are the data
  itself. A general statement without the numbers is a bug.

- **What leaves the phone:** the coordinates of the place shown, rounded to
  two decimals (~1 km) — `roundCoord`. Nothing else, to Open-Meteo only.
- **Location** only on tapping "Use my location" (coarse).
- **Fetching:** while open; in the background only while something is to be
  told or a widget is placed (`Refresher.arm`). Never per keystroke, never
  more often than the data changes.
- **Unknown is NaN, never 0.**
- **Extras can't break the forecast:** models, the field and past years are
  separate requests that fail quietly.

## Layout

- `src/main/kotlin/.../core/` — platform-neutral (no `android.*`): the
  forecast model and parsers, the service's URLs, wording, units,
  conditions, alerts, and every drawing (graph, glyphs, field, year chart).
  A desktop host can compile this directory as it is.
- `src/main/kotlin/...` — Android: `Store` (prefs + kept answers),
  `Screen`, `Overlays` (Places, More), `Views` (Around, Climate), `Sources`,
  `AccuracyScreen`, `MapScreen` (+ `assets/map/index.html`),
  `Background` (hourly job, notifications), `Widget`.
- `src/test` — unit tests on handwritten answers; nothing touches the network.
- `src/preview` — `GraphPreviewTest`, rendered through `:desktop`'s test
  source set into `build/preview/*.png`:
  `:desktop:test --tests com.eumeter.euweather.GraphPreviewTest`
- `art/` — the mark (A) and the round it was chosen from.

## Checked against the live services

2026-11-13, by hand, one request each (answers kept in
`src/test/resources/live`, read by `LiveShapesTest`): the forecast of one
model (bare columns) and of five (`_<model id>` columns; all five ids
valid), a many-places answer (a list), the archive, the previous-runs API,
the geocoder, RainViewer's frame index and one radar tile. All matched.
Also checked live since: the ensemble, air-quality and satellite-tile
answers (fixtures for the first two).

## Run on an emulator, 2026-11-14

With real data (not on a phone): first run and place search; the main
screen with model lines, the ensemble band, wind and air strips; every
fold on it; the thirty-year fetch and Climate; the model scores; the map
with radar, satellite and hold-to-ask; More. Two real bugs were found and
fixed that way — the app followed the system's light theme with stock
lavender controls (now family dark, complete colour schemes), and the map
was blank because a WebView inside Compose is laid out as wrap-content
(now MATCH_PARENT, and the page pins its map to the window).

A second run the same day (Tokyo, light theme) found a third, serious
one: **arming the hourly job crashed the app** — Android requires
`ACCESS_NETWORK_STATE` of any job with a network condition — so switching
on anything under "Tell me", or placing the widget, took the app down.
The permission is declared and `Refresher.arm` can no longer throw. After
the fix the job ran and a real notification arrived ("Daylight walk:
7 am–5 pm"); the light theme and the conditions' rows were seen too.

**Not yet seen running** (the emulator hung before they could be): the
Source screen, the condition editor, Places' Arrange, saving a held spot,
the thermometer yardstick's screen, the widget on a home screen, anything
on a real phone. The map's layer order and label restyling over satellite
are checked in headless Chrome with the network blocked.

## Not built

More map layers (satellite, model fields — the latter needs a bake of our
own or a coarse grid) · ensemble band · official warnings · desktop host ·
a longer accuracy record than thirty days. The Android screens
have never been seen running; only `core/`'s drawings are previewed.
