# euweather

The eu family's weather app: a forecast read as **one graph**, with every
depth one "More" away. Open model data, no account, no key.

## The pages

Pages side by side, swiped between (round of 2026-11-17, after the first
days on Jim's phone): **Explore** (the map) at the far left, then
**Here** — the phone's own position, the page the app opens on once
location has been allowed — then the saved places in the person's order,
and last **Add a place** (search by name, or the phone's location; round
of 2026-11-18). Places are reordered by dragging a row's grip in Places
(`EuDragColumn`, eu-look — the family's one drag list, after eumeter's
reminders); "Here" stays first.
The bar across the top (eumeter's manner: two quiet lines at the left, a
close group of icons at the right) names the page, shows where it stands
among the others (map mark · here arrow · a dot a place), and opens
Places; its icons are update, Explore and settings.

## The plain screen

Temperature · one sentence ("Light rain until 14:00") · the next 48 hours
as a graph (temperature line, rain bars, night bands, the sun's rising and
setting as dashed lines with their times at the graph's FOOT) · a slider
for how wide the graph looks (12 hours to the whole forecast) · a chip per
extra line (feels like, dew, wind, cloud, pressure, humidity, UV, air, how
sure) · the models' chips · the days. Drag down to update. Touch the graph to ask about an hour ("Now" appears, to go back);
tap a day to open it INTO ITS DETAIL in place — its hours as the same
graph, rain, wind, sun, what each model makes of it — and again to close.

**Every graph has an explicit scale**: round figures down the left, the
unit named once above them (`core/Axis.kt`); the forecast graph carries
rain's scale at the right as well, and each strip its own two figures.

**The forecast's own line** (thick, warm) is named among the chips:
"Best match" (the service's pick of the finest model each hour) or the
model chosen in Settings, which is then not drawn a second time. While a
model is picked out, the forecast's line goes faint.

**The models' lines are on by default** — every model, temperature as a
thin line and rain as a thin stepped outline over the bars — and are
explored right at the graph: a chip per model with its reading at the hour
looked at; a tap picks the model out (the others go faint), the next tap
hides it, the next brings it back. One extra request beside each forecast.

**Colour**: the interactive accent is eumeter's amber `#D4860A`, as in the
rest of the family; the logo's orange is in the mark only. Warm DATA
(temperature, sun) has its own pair, soft orange to gold; rain is the one
cool colour (`graphColors()` in `Views.kt`).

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
and **Explore**, the map page (eumaps' base — the same vendored MapLibre and
OpenFreeMap styles — with measured radar, the hour after it as a stated
prediction, yesterday's satellite picture, your places with their
temperatures and a chip to jump to each, and hold-a-spot to ask about it
and save it as a place; a held spot is named by the nearest town name the
map had already drawn, or the nearest saved place — no service is asked).

**The radar's next hour** (`core/Nowcast.kt`) is euweather's own, because
the radar service lists no forecast frames (its "nowcast" list is empty):
the newest picture and one about half an hour older are compared over 3 × 3
tiles round the middle of the map, the ONE shift that lays the older on the
newer is taken as the rain's motion, and the newest picture is slid on by
it ten minutes a step for an hour. Nothing grows, fades or forms; it is a
ruler, not a model, and every predicted frame says so and is drawn in the
radar's own intensity colours, fainter, under a fine hatch and inside a
dashed frame. Only on the "Next hour" chip (18 small tiles). Should the service
list forecast frames again they are used instead, drawn grey, and said to
be its own.

**Climate › The year** is two drawings read by touch: the daily highs (or
lows) of the usual year as a quartile band with this year, the forecast and
any past year over it; and rain since 1 January as this year's running
total against where the whole past years stood on each day. A finger on
either reads both for that day ("more than in 21 of 30 years by this date").

**The gear** (top right, last in the bar, as in every family app —
docs/FAMILY_UI.md §6) drops down the quick settings: temperature, wind and
rain units, the other models' lines (all on / all off), "Tell me: rain" and
"Tell me: frost"; its last item, **Open settings**, opens the page below.

**Settings** (in the code still `MoreScreen` / `Overlay.MORE`) is settings
only, each a fold headed by its current value: lines on the graph (incl.
"How sure": the 51 ensemble runs' spread; "Air quality"; and which other
models are drawn), forecast from, your conditions, tell me, units, widgets
(both: "Weather now" and "Weather graph"), appearance (family dark by
default), what leaves the phone.

**The look is the family's**, not a copy of it: `EuFamilyTheme.kt`,
`EuFamilyParts.kt` and `EuGlyphs.kt` are copied in from ui-core at build
time (`sharedFamilyLook` in `build.gradle.kts`). Icons with a family
meaning (update, settings, back, fold arrows, info, play/pause, my
location, time, map) are Material's Outlined shapes (`core/Icons.kt`);
only weather's own marks (the sky, the wind arrow, sunrise) are drawn
here. The sky mark is decided once (`skyParts`, `core/Glyph.kt`) and drawn
from that by both the app and the widgets.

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
- **Location** (coarse) is first read on tapping "Use my location"; once
  allowed, it is read when the app is opened or come back to (at most every
  ten minutes) so that "Here" is where the phone is — rounded like every
  coordinate before anything is asked for it. Never in the background.
- **Peeking costs nothing:** a page asks the network only while it is the
  one settled on; a neighbour seen mid-swipe shows what is kept.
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
  `Screen` (the pages, the top bar, a place's page), `Days` (the day rows
  and a day's detail), `Icons` (the few drawn icons), `Overlays` (Places,
  More), `Views` (Around, Climate), `Sources`, `AccuracyScreen`,
  `MapScreen` (Explore; + `assets/map/index.html`), `Background` (hourly
  job, notifications), `Widget`.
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

## Round of 2026-11-17: built, never seen running

Everything in "The pages" and "The plain screen" above as changed that day
— the pager and its top bar, Here following the phone, the axes, sun marks,
model chips and model rain, day detail, the bars' legend, wind arrows, the
Now buttons, Explore, the predicted radar hour, the held spot's name, the
year's two drawings — is compiled and unit-tested (`ExploreTest`), and the
drawings in `core/` were looked at through `GraphPreviewTest`. None of it
has been on a phone or an emulator. Most in need of a real look: swiping
between pages against the graph's scrub and the map's pan; the map inside a
pager page; the predicted frames on real radar tiles; the name the map
gives a held spot.

## Not built

More map layers (satellite, model fields — the latter needs a bake of our
own or a coarse grid) · ensemble band · official warnings · desktop host ·
a longer accuracy record than thirty days. The Android screens
have never been seen running; only `core/`'s drawings are previewed.
