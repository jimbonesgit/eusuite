# euweather

The eu family's weather app: a forecast read as **one graph**, with every
depth one "More" away. Open model data, no account, no key.

## The pages

Pages side by side, swiped between (round of 2026-11-17, after the first
days on Jim's phone): **Explore** at the far left (the past of any
places, asked any way; NO MAP IN IT), then **Here** when there is one (the
phone's own position, the page the app opens on once location has been
allowed), then the saved places in the person's order, and only then the
ways to a new place: **Find a place** (while there is no Here) and **Add a
place**. The same on the phone and the desktop (`pageIds`), since 2026-12-16.
Jim asked for it on 18, 21 November, 4 and 16 December ("not have the new
location on the left side and map … the radar is NOT the same as explore"):
do not put either back. **The map** (desktop: the radar) is a screen of its
own, from a place's Radar and from Explore's bar.
The bar's magnifier is a quick look-up beside these pages, never instead of
them (2026-12-03). Places are reordered by dragging a row's grip in Places
(`EuDragColumn`, eu-look — the family's one drag list, after eumeter's
reminders); "Here" stays first.
The bar across the top (eumeter's manner: two quiet lines at the left, a
close group of icons at the right) names the page, shows where it stands
among the others (Explore's chart · here arrow · a dot a place), and opens
Places; its icons are update, **quick search** (the magnifier: any place
looked at without saving it; round of 2026-11-26 below; also in Explore's bar since 2026-12-03),
**Explore** (the chart: the past of any places, asked any way — its own screen since 2026-11-21)
and settings.

## The plain screen

Temperature · one sentence ("Light rain until 14:00") · two quiet lines
(feels like and wind; the day's high, low and rain) · the next 48 hours
as a graph (temperature line, rain bars, night bands, the sun's rising and
setting as dashed lines with their times at the graph's FOOT) · a slider
for how wide the graph looks (12 hours to the whole forecast) · ONE row of
chips, one per extra line (feels like, dew point, rain chance, wind, cloud,
pressure, humidity, UV, air, likely range), each drawing its line AND
saying its figure at the hour looked at (`core/Plain.kt` `lineFigure`) ·
the models' chips · the days. Nothing stands between the head and the
graph: the graph is the forecast. Drag down to update. Touch the graph to ask about an hour ("Now" appears, to go back);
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
| **Radar** | what has fallen within 150 km, the last two hours | the radar round the place (any device, any place), what its pixels say (echoes within 25 / 50 km, the nearest, the motion), Play; "Open the map" on the phone |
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
**Explore** (below, "Redesign of 2026-11-21"), and the **Map** page (eumaps' base — the same vendored MapLibre and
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
default), what leaves the phone. Appearance holds the family's own two rows
and nothing of euweather's (2026-12-22): eu-look's `EuThemeRow` ("Theme":
Dark, Light, As the device) and `EuTonesRow`; the gear has the same choice
as its `Theme` item. The choice is still euweather's to keep (`Store.theme`,
an `EuThemeChoice`, under "theme" in the words the old control of its own
wrote: dark, light, system), so a theme chosen before is the theme now
(`ThemeKeptTest`, `DeskStoreTest`, `AppearanceTest`).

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
  two decimals (~1 km) — `roundCoord`; and, since 2026-12-23, the letters
  typed into a place search, after each pause in the typing (below, "Round of
  2026-12-23"). To Open-Meteo only.
- **Location** (coarse) is first read on tapping "Use my location"; once
  allowed, it is read when the app is opened or come back to (at most every
  ten minutes) so that "Here" is where the phone is — rounded like every
  coordinate before anything is asked for it. Never in the background.
  Found in another town (some 25 km on), the page turns to Here; a last
  position older than a quarter of an hour is used only when none newer can
  be had (Jim, 2026-12-30). The computer does the same since that day, from
  GeoClue on the system's bus (`WhereHere`), once "Use my location" was
  pressed; its tray, when home is Here, reads it again about hourly.
- **Peeking costs nothing:** a page asks the network only while it is the
  one settled on; a neighbour seen mid-swipe shows what is kept.
- **Fetching:** the same code on the phone and the desktop (shared/), so the
  same manners; on the desktop "coming back" is the window gaining focus,
  and once an hour while left open. Never in the background there.
- **Fetching (phone):** while open; in the background only while something is to be
  told or a widget is placed (`Refresher.arm`). Never
  more often than the data changes. (A place search asks while typing, after a
  pause: "Round of 2026-12-23".)
- **Unknown is NaN, never 0.**
- **Extras can't break the forecast:** models, the field and past years are
  separate requests that fail quietly.

## Layout

- `src/main/kotlin/.../core/` — platform-neutral (no `android.*`): the
  forecast model and parsers, the service's URLs, wording, units,
  conditions, alerts, and every drawing (graph, glyphs, field, year chart).
  A desktop host can compile this directory as it is.
- `src/main/kotlin/.../shared/` — every SCREEN and the store, compiled by
  the phone module AND by `euweather-desktop` (as eutime's `shared/`):
  `Store` (settings through `StorePrefs`, kept answers, history, carry),
  `Screen` (the pages, the top bar, a place's page), `Days`, `Icons`,
  `Overlays` (Add a place, Places, Settings), `Views` (Around, Climate),
  `Sources`, `AccuracyScreen`, `Explore` (the Map page), `DataExplorer`
  (Explore), `RadarView` (radar round any place), `DataTable`,
  `Fold`, `WidgetWords`. `Host.kt` is the one seam: `WeatherHost`, what
  only the platform can do (location, telling, widgets, the map, share and
  save, Back), given at the root as `LocalHost`.
- `src/main/kotlin/...` — the phone only: `MainActivity`, `PhoneHost`
  (the phone's `WeatherHost`, `Store(ctx)`, location), `MapScreen`
  (the Map page's real map; + `assets/map/index.html`), `Background` (hourly job,
  notifications), `Widget`, `FamilyOffers`, `App`.
- `../euweather-desktop/` — the desktop program: a window, `DeskHost`
  (Escape = Back, the save dialog, notifications while open; location
  from the system's own service, `WhereHere`; no map — its Map page is the radar round a place, no widgets), `DeskStore` (`~/.local/share/euweather/`: the
  phone's file names, settings in `euweather.properties` beside them, the
  carry folder eusync desktop picks up), `DeskUse` (`use` on the family
  socket behind the phone's two switches), backup/restore for eusafe. Its
  tests are the phone's JVM tests plus its own (`DeskStoreTest`).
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

## Round of 2026-11-20: Explore › Data, every table, drag-down fixed

Jim: "drag down refresh on euweather is buggy" and "explore … still not
interactive. all data tables should be able to like sort by x or y, expand
search by years or different areas or compare places. compare with custom
plots given available data".

**Drag down to update** (`Screen.kt`). What was wrong: (1) the update ran
inside the `LaunchedEffect` keyed on the pull counter, coming back to the
app and the page settling, so any of those mid-update CANCELLED it — the
answer was thrown away, asked for again, and the cancelled one's late
`finally { busy = false }` put out the new one's spinner (indicator
vanishing mid-update; two requests for one pull). Now one update per place
runs in the page's scope; a pull during it rides on it; only the newest may
clear `busy`; the answer goes only onto the page/model it was asked for.
(2) A pull within a minute of the last update silently did nothing (the
spinner just snapped back) — now the bar says "Up to date — updated 40 s
ago". (3) The empty and failed pages ("Getting the forecast…", "couldn't
be reached") had no pull at all — the box now wraps every state, its
content scrollable so a pull registers. (4) The graph moved its cursor on
every touch-DOWN, so a scroll or a pull begun on the graph jumped the hour
shown — the graphs (forecast, Climate's year) now pick an hour on a TAP or a
sideways drag. A pull updates the place on screen; the others update when
settled on, as before (manners: one request per look, not N).

**Every table is one component** (`DataTable.kt`, logic in `core/Table.kt`):
tap a header to sort (figures largest first → smallest first → as it was;
unknowns last; a forecast row stays pinned on top); ⋯ opens in place:
columns shown, a filter (`High > 25, 2003` — column comparisons in the
units shown, or words), and CSV — copied, shared as a file (own
FileProvider, cache/shared only) or saved (system file picker) — exactly
as shown, numbers plain, units in the headers, source lines first. Long
tables page (Show more); wide ones scroll sideways. Used by Climate (by
year, months and their years, records by month, years), Models' scores
(lean and within-2° columns a ⋯ away), Source's hourly numbers (humidity,
cloud, dew, pressure, UV, direction a ⋯ away), Sun, a day's models, the
main screen's model scores, and Around (new: the nine points as a table).

**Explore › Data** (`DataExplorer.kt`, workings in `core/Explorer.kt`,
drawing in `core/Plot.kt`): any places side by side (saved, any town by
name, any spot held on the map → "Compare its data"), up to four daily
quantities (high, low, mean, range, precipitation, snow, wet hours,
sunshine, wind, gusts), five drawings — over time (line), through the year
(five-quantile band across the years + chosen years over it; totals as
running totals from 1 January), spread (boxes split by month, season, year
or place), against each other (scatter at day/month/year, least-squares
line, n and r stated), bars. Folds: Days (years 1940 on, presets "last 30",
1991–2020, all; months/seasons; exact dates), How (step, split, across-axis,
years laid over), the drawing's Figures and Every day as DataTables, Source
per place (grid point, elevation, each request and when). Months/years are
totals for precipitation, snow, wet hours, sunshine and averages for the
rest; one with under 90% of its days known is left out and counted, never
guessed. Kept as left (`Store.exploration`).

Data: only Open-Meteo's archive (the endpoint Climate already used). Its
kept thirty years and this-year file are reused; since 2027-01-01 they hold
all nine daily columns in the one request (before: high/low/precipitation,
and the other columns ONE more request per place, `climx_*`, still made once
for a place whose kept file is from before); the years before the thirty, ONE more when first chosen
(`climold_1940_*`). The extra column names (`temperature_2m_mean`,
`snowfall_sum`, `precipitation_hours`, `sunshine_duration`,
`wind_speed_10m_max`, `wind_gusts_10m_max`) are from the archive's docs as
remembered, NOT checked against the live service; a wrong one would fail
only that extra request (said on screen), never the kept thirty years.
Not offered: humidity, cloud, pressure as daily archive columns (not in the
set vouched for), anything hourly from the archive, station records.

Unit tests: `ExplorerTest` (sorting, filters, CSV, parse/merge, periods,
totals vs averages and the 90% rule, every drawing's shape, the kept
exploration). Never seen running.

## Redesign of 2026-11-21: the Map apart, Explore asked any way, never janky

Jim, having used it: "the map and around here are not explore … every
place you might want radar not only local, and the graphing and
exploration are 1) janky slow and frequently have text or buttons that
exceed the space they're given and 2) incredibly incredibly narrow in
assuming every single interest in anything ever has months on the x axis
… you literally cannot do anything with even year on x axis".

**The structure.** Three things that had been one page are now apart:

- **Map** — RADAR ANYWHERE (then a page at the far left; since 2026-12-16 a screen of its own, see The pages). Phone: the real
  map, every saved place a chip, "Find a town" (the geocoder Add a place
  uses), hold any spot; the next hour is worked out again wherever the map
  settles (no more "switch it off and on"). Desktop (no map there): the
  radar round any saved place or any town found by name.
- **Radar** on every place's page, both devices (`shared/RadarView.kt`):
  RainViewer's 3 × 3 tiles at zoom 7 round the place, cut to 150 km either
  side, rings at 25 / 50 / 100 km, the other places marked; under it what
  the pixels say (share of the ground with an echo within 25 and 50 km, the
  nearest echo and its bearing — `readRadar`) and the motion between the
  newest picture and the one half an hour older (`motionBetween`, the map's
  own ruler). No base map on this view: the rings and places are the
  bearings, said so.
- **Around here** stays a fold of each place's page; **Explore** is the
  bar's chart icon and the "Explore the past of X" row: its own screen.
  Climate and the models' record open from it (and from their folds).

**Explore's model** (`core/Query.kt`, drawn by `core/Plot.kt`, screen
`shared/DataExplorer.kt`). A question is five choices:

| Part | Choices |
|---|---|
| Up | any quantity — by the day since 1940 (high, low, mean, range, precipitation, snow, wet hours, sunshine, wind, gusts) or by the hour for the last ten years (temperature, humidity, dew point, cloud, pressure, wind, precipitation) |
| The figure | mean, median, lowest, highest, total; days (hours) above / below a threshold; the DATE of the first / last day past a threshold in a season-year (first frost after midsummer, last frost before it; first / last hot day) |
| Across | time at any step (hour, day, week, month, season, year, decade) · the day of the year · the month of the year · the hour of the day · another quantity (scatter, fitted line, r) · the values themselves (how often: a histogram) |
| Which days | years (1940 on), months or a season, or exact dates |
| Beside it | other places (the chips at the top), another period (1951–1980, 1961–1990, 1991–2020, the last thirty, or any), years laid over a through-the-year drawing |

and drawn as a line (with its spread as a band where one exists), points,
bars, or boxes; choices that don't suit the question stay visible, faint.
Over time a fitted line comes with its slope per decade, n and r. Every
answer states what it rests on (days, dates, steps left out because under
90% known or cut by the period's ends, seasons with no such day at all),
and the figures and every day are tables (sort, filter, CSV).

**The starting questions** (one tap each, the full chooser behind "Ask it
differently"): Getting warmer? (each year's mean since 1940 + trend) ·
Every summer since 1940 (each summer's days as a box; Dec–Feb in the
south) · Days over 30° (per year + trend) · First frost · Last frost (the
date each year + trend) · Hot days then and now (histogram of daily highs,
1951–1980 beside the last thirty years, as shares) · Rain against warmth
(monthly total against monthly mean, fitted line, r) · This year against
the usual · Wet months (boxes) · A day's hours (temperature by hour, ten
years) · Chance of frost by date.

**What made it slow, and what was done** (numbers: `ExploreBenchTest`,
`ExploreScrubBench`, old code frozen in `src/test/…/old/` to time against):

- Every tap or drag on a plot REDREW THE WHOLE PLOT: the cursor was drawn
  in the same canvas as the data, so each frame rebuilt every path from
  every point and re-measured every label. Now the plot is recorded once
  per size and data into a layer (`drawWithCache` + a graphics layer); the
  cursor is its own small canvas.
- No thinning: 86 years of days are 31,412 points drawn into ~650 pixel
  columns. Now `decimate` keeps each column's first, lowest, highest and
  last point (peaks survive), points go in one `drawPoints` call.
- The text measurer kept 8 layouts and a plot has ~30 labels: every frame
  laid them all out again (the forecast graph too). Now 64–96.
- Answers built a `LocalDate` per row per question (period filter, a
  step's expected days) and boxed lists. Now a calendar of int arrays is
  made once per table (`Cal`) and every question is integer arithmetic.

Measured on this computer (JVM; the desktop's software renderer, so the
frame times are relative, not a phone's), old → new, three runs while
other builds ran: dragging a finger over two lines of every day
1940–2025, **73–75 ms a frame → 27 ms**, first frame 104 → 59–73 ms;
31,412 points thinned to 2,299 drawn in ~1 ms; answering: each year along
time 9–31 → 1–2 ms, a scatter by month 18–37 → 2–5 ms, through the year
by day 12–41 → 7–13 ms, every day along time ~20–37 → 17–28 ms (the same
work: every day is drawn), boxes per year 13–36 → 10–23 ms. The forecast graph got the same treatment
(drawn once into a layer; the cursor line, its dots and the strips'
figures on their own canvas; no thinning needed at ≤ 384 hours): dragging
along it with every strip and three models on, 12.6 → 9.8 ms a frame over
48 hours and 28.4 → 23.2 ms over 8 days (`MeteogramScrubBench`; most of
what is left is the software renderer putting the whole picture together,
which a phone's GPU does).
Nothing in Explore was re-fetched: a place's past is parsed once a session and kept
on disk for good (this year's part renewed after three days).

**Nothing overflows.** The plot's scale gutter is as wide as its widest
figure (dates included) at the person's font size; x labels are spaced by
their measured width; every chip row scrolls sideways with one-line
labels; long place names in chips are capped with an ellipsis; legends
scroll; readouts wrap. Checked by rendering the screens at 360 dp and font
scale 1.3 (`ExploreScreensPreview`, every starting question and the
chooser open, into `build/preview/explore-*.png`). The bar's status line
moves under the page marks when they would not fit side by side; a long
place name in the bar is still cut with an ellipsis (one-line titles, the
family's rule) — the full name is in Places.

Not seen running on a phone or the desktop: the radar views (they need the
network, so no preview draws them), the Map page's new chips and finder,
the explorer with real archive answers. The hourly archive columns
(`temperature_2m`, `relative_humidity_2m`, `dew_point_2m`, `cloud_cover`,
`pressure_msl`, `wind_speed_10m`, `precipitation`) are the forecast's own
names, which the archive is documented to share, NOT checked against the
live archive; a wrong one fails only the hours request, said on screen.

## Usability pass of 2026-11-22: the plain answer first

After `docs/USABILITY_2026-11-21.md` (U49–U55, U110–U112, and its six
recurring faults). Compiled, unit-tested and rendered at 360 dp / font 1.3
(`PlacePagePreview`, into `build/preview/place-*.png`); not run on a phone.

- **"Tomorrow" in the sentence follows the family's day** (Jim,
  2026-11-22: "follow eumeter custom times, default 4:00-4:00 … including
  euweather"). The person's day turns at eumeter's day change (told to the
  family in its context, `FamilyContext.dayChangeMinute`; 04:00 when eumeter
  is absent or silent): eu-common `FamilyDay`. So at 22:00 rain at 02:00 is
  "rain from 02:00" (still tonight) and rain at 06:00 is "rain from tomorrow
  06:00" (`core/Words.kt` `phrase`). That is the one place a "today" here is
  worked out from hourly data. **What did not move, on purpose:** the day
  rows, the "Today: high · low · rain" line, sunrise and sunset, the climate
  pages: those are the service's daily figures, midnight to midnight in the
  place's own zone, and are still labelled by their calendar date. Calling a
  midnight-to-midnight high "today's" under a 04:00 day would misstate it.
  To make them follow, a day's high, low and rain would have to be computed
  here from the hourly figures over 04:00 to 04:00 (and said to be so), with
  yesterday's hours fetched for the hours before 04:00: not done.

- **The top of a place's page** (as corrected the same day, below): under
  the sentence, the day in one quiet line ("Today: high 12° · low 4° · rain
  60% · 2.4 mm", `core/Plain.kt` `dayLine`), and a **Radar** pill beside the
  sentence (to the Map page).
- **The graph's drag** was made press-and-hold, then drag, so that a swipe
  over the graph turned the page — and is a plain drag again (below, "The
  graph is dragged as before"). While another hour is looked at its name is
  in the accent. The page marks are larger. A day's row carries the fold
  arrow.
- **Home** (Places › a place's ⋮ › Make home): the place the widgets and the
  notices are about — no longer the page last looked at. Until chosen:
  "Here" where there is one, else the first place (older stores too). On the
  desktop the home place's forecast is renewed while the app is open even
  when another page is shown, so its notices are still told.
- **Units** (2026-11-27): until chosen in Settings they follow WHERE THE
  WEATHER IS — the phone's SIM/network country, else the home place's time
  zone (in every Open-Meteo answer), else the device's zone, else metric;
  °F / mph / in only for the US and the few others, mph in Britain. Never
  the language (en_US desktops in Germany were given °F). Units written
  before `units_chosen` existed count as automatic and are put right.
  **Clock**: as the device, or 12- / 24-hour (Settings › Units and clock).
- **Words**: Tell me → Notify me; Your conditions → Weather to look out for;
  How sure → Likely range; Around here → Nearby, 100 km around. ("Best
  match" was made "Automatic" and is "Best match" again: it is the service's
  own term for what it does.)
- **Said, not silent**: a line switched on that could not be fetched (the
  likely range, the air), the other models when none could be had (quietly,
  where their chips would be), the thirty years after "Get it",
  a refused location (with the way on), a home screen that won't take a
  widget. **Kept**: which view was open, a half-typed place name, and a
  condition being edited outlive the app being ended; leaving that editor
  with changes asks.

### Taken back the same day (Jim, on his phone)

"Looks significantly worse and noisier … the hour by hour above the graph
is exact same info in crowded way. Graph was fine. And the 'now' info is
not justified being so high above main info graph … only thing I like is
the buttons for things like dewpoint etc show … current values"; "the way
different models were shown and the info was also clearer before".

- **Gone:** the hourly strip (its time, temperature and chance of rain are
  the graph's own; its sky mark is the head's for the hour tapped) and the
  "Now" block above the graph. The graph is first again, straight under
  the head.
- **Kept, as the only controls:** the figures he liked are now ON the line
  chips under the graph — one row, each chip switching its line and saying
  its figure at the hour looked at (in an opened day too). The figure-less
  row is that same row; there is no second one.
- **The models as before:** every model's line on by default, a chip each
  with its reading, a tap picks one out (the others and the forecast go
  faint), the next hides it, the next brings it back; the models' range at
  the hour and what each line is, said under the chips; "Models' lines" in
  the gear. "Compare models" (off by default) is gone, and so is its
  setting (`models_compare` is no longer read).

## The page is tiles (2026-11-22)

Jim: "can be made a default grid arrangement by default but let users
customise. The elements are already there". A place's page is thirteen
tiles (`core/Arrangement.kt`: Now · Graph · How far ahead · Lines and their
figures · Models · Days · Explore the past · the six folds); the
**suggested arrangement** is the graph-first page above, every tile the full
width — nothing looks different until someone arranges.

- **Arrange**: the gear's "Arrange", or a hold on the empty space under the
  last tile (right-click there with a mouse). Never from inside a tile: a
  hold in the graph moves along it, a hold on words selects them.
- While arranging the page is a plan, each tile by name on eumeter's edit
  grid (ui-core `EditTileGrid`, `EditPickBar`, `UndoChip`, `EditDoneButton`
  in the bar): move, resize (width within each tile's least width; the
  graph's height 3–10 rows, its plot with it), ✕ to take off; under the
  grid "Not on the page" to put back and "Back to the suggested
  arrangement". Every change has its undo.
- Side by side (a wide window) only while each tile keeps its least width;
  narrower, one under another in reading order.
- Kept per device, by default one arrangement for every place
  (`page_arrangement`; nothing is kept while it is the suggested one). See
  "For every place, or only this one" below.
- The page is DRAWN by the family's grid as well (below, "Drawn by the
  shared grid").

Compiled for phone and desktop, unit-tested (`ArrangementTest`), and
rendered: `place-plain/full/hour.png`, `place-arrange.png` (arranging,
360 dp, font 1.3), `place-wide.png` (the days beside the graph, 1000 dp).
Not on a phone: dragging and resizing by finger, the hold under the page
against the scroll and the pull-down, the undo chip's place over the system
bar.

## After Jim's answers (2026-11-22, evening)

His answers to questions 1–4 and 32–35 of `docs/QUESTIONS_2026-11-22.md`.
Staying as built: the quiet "Today: high · low · rain" line and the Radar
pill ("as long as simple minimal unobtrusive"); the words Likely range,
Notify me, Nearby, Best match ("more descriptive wordings are certainly
better"); arranging as a plan of named tiles ("live faces would be too
heavy"); entering by the gear's Arrange or a hold under the page.

### The graph is dragged as before

"As before was fine." A sideways drag on the graph moves along it at once,
by finger as by mouse: no hold first (`core/Graph.kt`,
`detectHorizontalDragGestures`, the gesture of before the usability pass),
and the line under the graph that explained the hold is gone. In an opened
day the empty hour line says "Touch the graph for an hour" again. What he
accepted with it: a sideways drag that BEGINS on the graph does not turn
the place's page; the pages turn from anywhere else on the page (the head,
the chips, the days, the folds) and from the marks in the bar. A drag up or
down that begins on the graph is not the graph's (only a sideways drag past
the touch slop is taken): the page scrolls and the pull-down updates, as
before.

### For every place, or only this one

"Ideally users choose if same for all places or per place." While
arranging, one plain choice above the grid: **This arrangement is for:
Every place · Only <the place's name>**.

- **Every place** is how it starts, and how it was built: one arrangement,
  shown on every place's page.
- **Only <place>** gives that page an arrangement of its own, begun as a
  copy of the one it had, so nothing moves at the moment of choosing. From
  then on, what is arranged there is that page's alone, and what is
  arranged for every place does not reach it.
- Choosing **Every place** again asks nothing and throws nothing away: the
  page is shown as every place is, its own arrangement is kept, and "Only
  <place>" comes back to it. To begin its own again from everyone's: "Start
  again from the arrangement for every place", under "Back to the suggested
  arrangement" (both with their undo; both act on whichever arrangement the
  choice names).
- Kept (`shared/Store.kt`): `page_arrangements`, a JSON object of page id →
  cells, and `page_arrangement_own`, the pages using theirs now. The id is
  the PAGE's (`Place.page`: the spot's key, or "here", which keeps its
  arrangement as it moves with the phone). A place removed takes its own
  arrangement with it.
- **Not built: two pages of the same city** ("in theory could even have two
  pages of same city with different elements if one really wants"). The
  store does not stand in its way: arrangements are kept by page id and
  nothing assumes one page per place (`ArrangementTest.keptByThePageNotByTheSpot`
  keeps one under a second id). What it would need is the pages themselves:
  the list of places becoming a list of pages (a place may be listed twice,
  each with an id of its own), the pager's keys and the per-page state
  (`states`, keyed `page|key`) following, and "Add this place again" in
  Places. A possible next step.

### Drawn by the shared grid

"Seems fine yeah" (question 32). ui-core's `PanelGridLayout` has an opt-in
`contentRows` mode: a tile keeps its columns and is as tall as what it
says, and a row begins where the tallest tile ending above it ends. It is
off by default, and off, the layout runs the lines it ran before (the mode
is one early branch into a function of its own; eumeter's home, eutime,
eufiles and eumessages do not pass it). euweather's own drawing layout is
gone: `PageTiles` (`shared/Arrange.kt`) hands the cells to
`PanelGridLayout`, and `Arrangement.drawn` only takes apart a band whose
tiles would be too narrow in a window made narrow. Arranging is unchanged
(`EditTileGrid`, as a plan).

The pictures were made before and after the switch (both on the plain
palette) and compared pixel by pixel: `place-plain`, `place-full`,
`place-hour` and `place-wide` (the days beside the graph) are identical,
every pixel; `place-arrange` differs only by the new choice above the grid.
**Why every picture came out one shade darker
last time:** not the page and not a fault. The family's grounds follow the
hour and the season (eu-look `EuTide`: dimmer and warmer at night), and the
preview drew with the real clock, so pictures made at different hours
differ by up to 3 in 255 all over, background included. `PlacePagePreview`
now draws on the plain palette (`EuTide.enabled = false` for the test), so
its pictures can be compared whenever they are made.

### Verified, and not

Compiled for phone and desktop; the full unit tests of `:euweather`,
`:euweather-desktop`, `:ui-core`, `:app` and `:desktop`; `ArrangementTest`
covers the per-page store (the fork, the others not moving, back to every
place keeping the own one, a restart, "here", removal, a broken store).
Only the phone can confirm: (1) a sideways drag on the graph scrubs at
once and the page does not turn under it; (2) a sideways drag begun on the
head, the chips, the days or a fold turns the page; (3) a drag up or down
begun on the graph scrolls the page, and at the top pulls down to update,
without the hour moving; (4) a slanted drag goes to whichever it first
exceeds; (5) a tap on the graph still reads an hour; (6) the choice chips
above the arranging grid with a long place name at large text (the row
scrolls sideways).

## Round of 2026-11-26: quick search, where you are first, snow as snow

Jim: "search up a place without it getting added to list … a search
button top row on the here screen"; "first page should be current location
before the saved places. If location off then still need simple way to
quick search"; "is it treating all precipitation as rain or actually would
show snow and others properly?"

- **Quick search** (`shared/QuickSearch.kt`): the magnifier in the bar of
  every place's page (beside update) opens "Find a place" — the geocoder Add
  a place uses, once per Search. A town picked is LOOKED AT: its whole page
  (the same page, folds, Source, Climate, Explore) over the pages, its bar
  Back · name · "Not saved" · **Save** · search again · gear. Back returns
  to the page the search began on; nothing is added to Places unless Save is
  pressed, and what its page fetched (forecast, models, a climate asked for)
  is deleted when it is left (`Store.forgetUnsaved`; kept when a saved page
  is on the same spot or Explore compares it). A town that IS saved goes to
  its own page. "Looked at lately" under the field (8, this device only,
  **Clear**; `quick_finds`). A look survives the app being ended (one line,
  `peekCode`).
- **Page order**: Map · where you are · the saved places · Add a place.
  "Where you are" is "Here" when there is one; otherwise (location off, the
  desktop) it is the search itself (`FIND`, the magnifier among the page
  marks), with ONE quiet "Use my location" only while the person has never
  decided (`Store.locationUndecided`: no Here, never removed, never turned
  down). The app still opens on Here when location is allowed, else on the
  place last shown. The Map stays the far-left page (2026-11-17).
- **What falls** (`core/Words.kt` `Fall`, `fallOf`, `fallAmount`,
  `dayFallWord`). Before: only `precipitation` (mm, everything that falls,
  snow as its water) and `weather_code` were asked; the sentence and notices
  already named snow, drizzle and thunder from the code, but freezing rain
  was "rain", freezing drizzle "drizzle", hail "thunderstorms", showers
  "rain"; and every AMOUNT — day line, day rows, the hour read, the widget,
  the tray — was mm "rain", so 7 cm of snow showed as "10.0 mm". Now the
  forecast also asks `snowfall` (hourly, cm) and `snowfall_sum` (daily, cm)
  and each hour's kind comes from the code (freezing rain / drizzle, thunder,
  hail, drizzle, showers) and from the share of its water that was snow (at
  Open-Meteo's 7 cm = 10 mm): 80% or more snow, 20% or more "rain and snow"
  (Open-Meteo's codes have no sleet). Amounts: snow in cm (inches with the
  inch setting), rain in mm, both when both ("3.0 mm with 1.0 cm snow").
  The graph's bars keep their height (all that fell, mm) with the snow part
  pale on top, explained under the graph when there is any; the widget's
  bars the same. Source › The sentence states the rules and thresholds;
  Source's hourly tables gain a Snow column (shown where there is snow).
  Kept answers from before have no snowfall: they read by code, amounts as
  water, as before. The two column names are Open-Meteo's documented ones,
  NOT checked against the live service (no request was made); a wrong name
  would fail the forecast request itself — the first real fetch will say.
  Not changed: Climate and Explore (archive totals, already labelled "rain
  and melted snow"; Explore has snowfall as its own quantity), the models'
  rain outlines (precipitation), "Notify me: rain" (its notice names the
  kind: "Snow from 14:00").
- **Tray** (desktop, 2026-11-27): eu-desk `FamilyTray` (shared with
  eusync) — our own StatusNotifierItem + dbusmenu over D-Bus, no tray
  library: registered in milliseconds, Settings' words are its one live
  state (Starting… / In the top bar / No tray on this desktop). Icon: the
  mark made bitone (`TrayMark`, white; black on a light panel); the
  temperature beside it. Click: the menu (Today's graph first); double
  click on GNOME (Activate) / left click on KDE: the graph panel at the icon.
  The panel (`TrayPanel`, 2026-12-03, after "buggy when clicking around
  fast"): one window kept while used and shown/hidden, never made per click
  (before: a new window each time, packed to 32766 px wide or the screen's
  height for a few frames, sometimes left that wide, and zoomed in by the
  shell); placed before it is shown, a utility window (no zoom), as high as
  the screen and cut to its content by a shape, so Details and the ⋮ menu
  never resize it; a click on the icon toggles it, clicks within 350 ms of
  the last open/close count as one; Escape from the first key.

Tests: `PrecipitationTest`, `QuickSearchStoreTest`; previews `place-snow`,
`place-find`. None of it seen on a phone or the desktop.

## Round of 2026-12-03: unlock, tray, the wheel, Explore, tiles of any place

Jim: "euweather on unlock is always reopened"; "tray icon second click
should close it"; "loading wheel shows for a long time, long after
important info and all has been loaded"; "the icon in addition to
temperature … can show todays current weather"; "swipe to the left should
be the explore window, which can start on the map but is broader than just
map, and the search to new location should be an icon top row bar"; "each
tile to be for its own location".

- **Unlock** (desktop): GNOME turns its AppIndicator extension off at every
  lock, so the tray's watcher leaves the bus; `Main.kt` brought the closed
  window back at once ("no tray, never hidden") — behind the lock. Now the
  window comes back only after the tray has been gone 5 s **with the screen
  unlocked** (`ScreenLock.kt`: org.gnome.ScreenSaver `GetActive`, else
  org.freedesktop.ScreenSaver; GNOME's is a D-Bus-activated service, so an
  activatable name counts). At the unlock the tray returns and nothing
  opens. A tray truly gone still brings the window back.
- **Tray click** (desktop): with eushell one left click is Activate, and
  `TrayPanel.toggle` opens and closes the panel; nothing changed, verified.
- **The wheel**: the pull-down wheel turned for every update, also the
  quiet renewals of a kept forecast and while the kept answer was written.
  Now it turns only for an update asked by hand (pull, the bar's update;
  `PlaceState.byHand`), and `busy` ends as soon as the forecast is shown and
  kept. A renewal in the background is the bar's "Updating…"; a tile still
  waiting says so in its own place.
- **Tray icon**: the current sky (`SkyIcon.kt`, drawn from the app's own
  sky parts, day or night) made bitone by the same `TrayMark` rule, beside
  the temperature; the mark while there is no forecast. The mark itself is
  untouched.
- **Explore page**: page 0 is Explore — chips "Map" (or "Radar") and "The
  past" (`shared/Explore.kt`, `ExplorePage`). The quick look-up is the
  magnifier in the bar of every place's page and of Explore (eu-look's
  search icon, as eumeter's): a place found is looked at, not saved; Save
  adds it to the list.
- **Restored the same day** (Jim: the look-up in the bar was to be added,
  not to replace the steady ways; nothing goes that he did not ask to go).
  The first pass had removed the last page **Add a place**, the **Find a
  place** page where "Here" would be (with its one "Use my location"),
  Places' "Add a place" going to that last page, the chart icon and a
  page's "Explore the past of …" opening the Explore screen, and the map's
  own link to Explore. All are back as they were; the page marks again
  read map · search or here · places · +, the search mark and the look-up's
  magnifier in a looked-at place's bar in their old glyph (`Glyph.SEARCH`);
  only the top bar's quick look-up has eu-look's search icon
  (`Glyph.BAR_SEARCH`). What stays new: the magnifier
  also on Explore, Explore's two chips on the first page, its title
  "Explore".
- **Tiles of any place**: a tile is the page's own place (as before) or a
  saved place's. Key in the cells: the tile's name alone (the page's
  place, so every arrangement kept before reads the same, nothing
  migrated) or `name@<place id>` (`core/Arrangement.kt` `keyOf/placeOf`).
  While arranging: every tile's gear chooses its place ("This page" or a
  saved place); "A tile of another place" adds one. Such a tile shows the
  place's name (to its page) above the same face, fetches that place's
  forecast while its page is shown, and says quietly while it waits. A place
  removed takes its tiles off every arrangement (`Store.forgetArrangement`).
  On the arranging grid a frame narrower than a tile reads at (300 dp: half
  a phone) shows the tile as at 300 dp, made smaller (`ArrangeFace`,
  `readable`), not its words broken a few letters a line; a tile of another
  place keeps the strip under the gear and ✕ free for its place's name.

Tests: `ArrangementTest` (four new), `SkyIconTest`, `TrayWordsTest`
(the icon is the mark or the sky, both bitone); previews
`place-mixed-wide/phone/arranging.png`, `tray-sky.png`. The desktop was
run in a private headless GNOME (no network): locked/unlocked with the
window closed stays closed, the tray turned off brings it back, five tray
clicks toggle the panel, Explore's Map and The past, the search, a Berlin
page with Lyon and Oslo tiles, arranging them; after the restore, the Find
a place and Add a place pages and Places. The wheel was watched with a kept
forecast two hours old and a stand-in network that takes a request and never
answers (a proxy on the test's own loopback; nothing left the machine): the
renewal showed "Updating…" and no wheel for its 25 s, then "Couldn't
update: no answer in time"; the bar's update then turned the wheel until it
gave up. No phone was used.

## Round of 2026-12-04 (desktop): the order of the pages, the tray's panel, the radar

Jim: "euweather desktop doesnt have the pages in the order i requested?
like explore to the left, saved places to the right"; "popout from tray
should be draggable moveable, it popped out on opposite screen display to
where tray icon was and cant even move it closer"; "radar on desktop also
not seeming to work at all - absolutely nothin visible".

- **Page order on the desktop** (`shared/Screen.kt` `pageIds`): Explore ·
  the saved places · Find a place · Add a place. The order of 2026-12-03 was
  right for a phone with a Here (Explore · Here · places); the desktop has
  no Here (`DeskHost.canLocate` false), so the search page stood in its
  place for good, between Explore and the places. Mended on the desktop only,
  which was half of it: the phone had the same fault until 2026-12-16 (see
  The pages).
- **The tray's panel** opens on the screen the icon was clicked on, inside
  the part of it a window may use, and moves: eu-desk `PopPlace` (the screen
  of the click; from the icon's menu, the screen of the last click, else the
  main one; each screen's usable part from the window manager's own
  `_GTK_WORKAREAS`, `X11.workAreas`), and a grip along the panel's top
  (`TrayPanel` `pulls`: the window manager's own move, `X11.moveResize`, as
  the family's window bars; by hand where that cannot be asked). Where it
  was dragged to is kept (`tray_panel_at` in euweather.properties) and used
  while that spot is on a screen; ⋮ › "Back under the tray icon" forgets it.
  Before, the panel asked Java for "the" screen (`maximumWindowBounds`):
  always Java's first screen whatever screen the click was on, and with two
  screens Java's usable part was wrong (on Jim's two it said the screen
  with the bar had none: the panel was asked for under the bar and 16 px
  higher than a window may be there).
- **Radar** (`shared/RadarView.kt`): (1) the picture's 520 dp limit stood
  after `fillMaxWidth` and limited nothing — in a wide window the square
  was as wide as the window and so as high, and every word under it (the
  reading, "couldn't be had") was below the window's edge; the limit now
  stands first. (2) A tile that failed was dropped without its reason and a
  tile of another size than 256 px was dropped too; now a failure keeps its
  reason, another size is drawn to fit (as the phone's map always did), and
  the page says: no list ("…couldn't be had: no connection"), no picture
  (with the reason), some tiles missing (how many, why, "blank, not dry") —
  in the picture's own place when there is no picture, with **Try again**;
  "Getting the radar…" there while it is on its way; and "No rain on the
  radar within 150 km" on a picture with no echo, so an empty picture reads
  as an answer.
- Tests: eu-desk `PopPlaceTest` (his two screens' figures); `DeskAppPreview`
  (the page order; the whole app drawn under the desktop's host with every
  request stood in for by `OpenMeteo.standIn` — `desk-radar*.png`),
  `RadarPictureTest`. NOT seen: the real radar service from the desktop
  (nothing was asked of it), the panel on two real screens, the drag in a
  real GNOME session.

## Explore opens with a question (2026-12-20)

Jim: "more open ended like what do you want to explore and where … use Wikipedia climate section as reference". Explore
starts with two choices, what one wants to know and where (`shared/ExploreStart.kt`): the climate table Wikipedia's
articles on towns carry (means, highs and lows, rain, snow, sun, by month; `core/ClimateBox.kt`), warming, extremes, this
year against the usual, two places against each other, or any question of one's own. An exploration left before is offered
as "As you left it". It is ONE page now, however it is reached, and Back goes to where it was opened from.
Tests pass; not seen with real weather.

## Explore as pictures (2026-12-20, later)

Jim: "why does it only have one of my saved places … make it pretty and use icons and allow exploration and visuals maps
analogy". The start (`shared/ExploreStart.kt`, pictures in `shared/ExplorePictures.kt`): every saved place is a chip (tap =
go there; Compare = pick several, up to the usual limit; "+ Any place"); a dotted world map (`core/World.kt`: a 2.5° land mask
from a public-domain world outline, day and night from the sun's declination) where any spot can be tapped; the year as a dial
(Jan at the top, each month's low → high in its warmth colour, rain as blue arcs, a tap picks the month; two places share one
scale); cards with a small picture and the place's own figure (warmest month, wettest month, frost months, the last ten years
against twenty before); contrasting places elsewhere (never a default country). A topic card opens its questions as pictures;
a question's page keeps "What this rests on" folded. `WorldTest`, `ExploreScreensPreview` (start, topic, two places, desk).
Previewed with made-up data only; not seen on a phone.

## Explore goes down (2026-12-21)

Jim, 2026-12-21: "The map can be more interactive, and the quick visuals like month circle etc can be interactive like tap them
again for details and get ranges sds more spread info than point estimates … keeping that initial level and letting it
be explored deeper and deeper always … a bunch of rabbit holes but doesn't overwhelm too much info at once ever".

**The first level is as it was.** What it gained: one quiet line with the fold's arrow under the dial ("July, year by
year"), and one small button in the map's empty corner. Everything else is one tap down.

**Going down** (`shared/ExploreDive.kt`, workings in `core/YearSpread.kt`). A picture pressed again opens ONE panel in
place, under it. Every thing drawn in the panel is a way further down, one step at a time:

| From | A tap opens | What it shows |
|---|---|---|
| the dial: the month picked, tapped again; the figures in its middle; the line under it (the small dials of compared places too) | **the month** | each figure (daytime high, night's low, precipitation, wet days; frost days, hottest day, coldest night, mean behind "More figures"; snow, sunshine, wind once fetched) as a line from the lowest year to the highest, the middle half as a box, the median across; compared places on one scale |
| a figure's row | **its years** | a dot a year over the middle half and the median; the range with its years, the middle half, mean and standard deviation, how many years and which were left out; the years that stand apart, named; every year as a table; the source |
| a year (tap it, or a year that stands apart) | **that month's days** | a dot a day, each over the same date in all the years (whisker, box); a day tapped is said against its date; the month's figure and how many years it beats; the days as a table |
| "All of 2003" | **the year's course** | the year's twelve months, each over that month's spread; a month there opens its days, or its years |
| "How often" | **the days counted by value** | a bar per round step, the dry days of a total counted apart; a bar tapped gives its count, share and in how many years |
| a subject's big picture (Warmth, Rain, Frost, Sun, Wind) | **the twelve months as spreads** | whisker and box per month, the figure switchable; a month opens its years. "Is it changing" opens every year's mean |

The way back is the trail at the top of the panel (every stop passed is a word to press), Back (Escape), and the fold's
arrow, which closes it. A stop already passed is gone back to, so the trail never grows in circles, and the trail is
kept scrolled to its end, so the stop one is at is always the word in sight. Each stop has one drawing and a few
sentences of figures (selectable). The years, the days and "how often" also fold their table under them (sort, filter,
CSV), and every stop but the month's first one folds its source (grid point, each request and when, how the figure is
worked out).

**Honest about short records.** One year is no spread: the figure is said, nothing is drawn. The middle half and the
standard deviation are said from 5 years on, a year is called unusual (beyond 1.5 times the middle half's width from it)
from 8 on, and the sentence always says "from N years" and names the years left out for having under 90% of their days
known. The standard deviation is not said for counts of days (lopsided, whole numbers). `SpreadTest` has the made-up
series: gaps, a one-year record, three years, leap days, years the table lacks.

**The map** (`WorldMap` in `shared/ExplorePictures.kt`, `shared/ExploreMap.kt`, the arithmetic in `core/World.kt`
`WorldView`). It had a tap and nothing else. Now: two fingers pinch it up to eight times closer; once closer than the
whole world a finger (or the mouse) drags it, while at the whole world a drag is still the page's; Ctrl and the wheel
come closer about the pointer, and the wheel alone goes back out. A tap on any saved place or any spot opens that
place's year, as before (every saved place answers, wherever the map stands). A HOLD on a place or a spot puts it beside
the place looked at (Compare goes on by itself). The button in the corner opens the tools: Closer, Further, Whole world,
what a hold does, and the layers: Day and night; Now (each place's kept forecast); Usual high, Usual low, Usual rain for
this month (each place's kept thirty years). A layer writes its figure at every place it has one for, and names appear
at all saved places from twice closer. NOTHING IS FETCHED FOR A LAYER: a place never opened stays a ring and the layer
says for how many of the places it could speak. No new service.

Snow, sunshine and wind: the Sun and Wind pictures need the archive's extra columns, the one request more that a
sunshine question already makes; it is made when the picture is pressed, and said while it runs.

**Seen, and not seen.** Tests, all on made-up days and made-up kept answers, the network stood in to refuse:
`SpreadTest` (the statistics, the map's arithmetic), `ExploreDiveTest` (the trail; the dial's second tap; the map
tapped, held, dragged and wheeled with made-up fingers), `MapLayersTest` (a layer's figures come only from what is kept,
an out-of-date forecast gives no "now", nothing is asked of the network), `ExploreScreensPreview` (every stop drawn at
360 dp, the desktop width, two places, the map's tools: `build/preview/explore-dive-*.png`, `explore-map-tools.png`).
Every one of those pictures was looked at; three faults were found that way and mended (the trail hid the stop one was
at from the fourth step down, a line was cut short at phone width, a sentence began in lower case).

NOT seen, by anyone: any of it on a real phone, or with real weather. The pinch with two real fingers (its arithmetic
is tested, the gesture itself is not: the test harness sends one finger). How the map's drag sits inside the page's own
scroll and the pager's swipe on a phone. A layer's figures drawn on the map (they are tested as figures; the one
picture of the tools has no kept forecast, so it shows none). Snow, sunshine and wind fetched from the real archive.

**The module's tests and memory** (found 2026-12-21, not mended). `:euweather-desktop:test` run whole peaks at about
6.5 GB of the 7 GB a build may hold (`scripts/gb`), because it draws the app's screens many times in one go. It passed
whole once on this day (after a separate compile); the other whole runs were ended by the kernel. A run so ended
leaves NO result, while the result files of the last good run stay on disk and read as if they were new: nine builds
went that way on this day (one of them a measuring test of mine that kept its pictures), two on 2026-12-20. A heap
limit for the test JVM and a JVM per test class were each tried, but only in builds that were also compiling, so
neither was given a fair trial; both were taken out again and the build file is as it was. What worked every time:
compile first (`scripts/gb :euweather-desktop:compileKotlin :euweather-desktop:compileTestKotlin`), then run the
classes in three parts with `--tests` (the parts peaked at 4.3, 2.7 and 1.0 GB), and read each run's own exit code
and the result files' times, not only the files. So run, on the code as committed: 37 classes, 242 tests, none
failed, 2 skipped (two store pictures, not of this work).

**Figures that do not arrive in drawn scenes** (found 2026-12-21, open, older than this work). In the drawn test
scenes the start page often stays at "Reading the years…": the dial and the cards' figures never come, however many
frames are drawn. Measured on a made-up Berlin, thirty rounds each: on the commit before this work the figures came
in 2 rounds of 30; on this work in 8, 5 and 6 of 30 in three runs; a bare stand-in doing the same "work it out off
the main thread, then show it" came in 30 of 30 every time. Ruled out: slowness (the working-out takes 60 to 75 ms
the first time, 2 to 8 ms after); a change notice not sent (sending it by hand brought none of 25 back); work still
running (in a round that never arrives the worker threads stand idle). The cause is NOT found. Not known: whether the
real app ever does this (there the days come from the store a moment after the page opens, which is another order of
events). What it means for the pictures: of the thirteen Explore scenes drawn for
this work, five (start, start-topic, start-two, dive-months, map-tools) were drawn without the dial's figures; the
eight that show a stop gone down had them.

## Round of 2026-12-23: Explore round a visit, places offered while typing, the field empties

Jim: "euweather explore is very year focused- I might be curious about a narrower time range or across seasons or
such. Very little for me. Also more rain focused. Like imagining user like a potential holiday place exploring likely
weather as in past week or two and yearly and seasonal trends for the particular time of a potential visit right";
"search should provide options before needing to hit search button too"; "after leaving a searched place the name
remains in search bar area not cleared, should clear when done".

### Explore: WHEN, and a visit's answer

**What Explore did before.** Everything was the year or the months of it: a world map and the place's year as a
dial of twelve months, subject cards (warmth, rain, frost, sky, wind, change) each with year-shaped questions, and
going down from a month to its years and days. A window of one's own choosing existed only inside "Ask your own"
(exact dates of ONE year, or whole months). Rain was a card and a column. Asked of the network: the archive
(`archive-api.open-meteo.com/v1/archive`, ERA5 reanalysis), daily `temperature_2m_max`, `temperature_2m_min`,
`precipitation_sum` for the last thirty whole years and this year so far; on need the extra daily columns
(`temperature_2m_mean`, `snowfall_sum`, `precipitation_hours`, `sunshine_duration`, `wind_speed_10m_max`,
`wind_gusts_10m_max`), the years from 1940, and ten years by the hour.

**Now** (`core/Visit.kt`, `shared/Visit.kt`). Under Explore's places stands **When**: Whole year (everything above,
unchanged) · A visit: dates (first and last day typed as 2027/07/12 or 07/12; any length) · Next 2 weeks · the four
seasons (named for the place's hemisphere; near the equator only their months) · the twelve months. The choice is
kept (`Store.visit`, "visit_window"). With a window chosen the page answers "what is it likely to be like there,
then?", from what THOSE days were in each past year:

- **The plain answer**, four lines, each with what it rests on: *Temperature* (by day and by night: the middle
  half of every day's high and low, and nine days in ten); *Rain* (rain days out of the window's days and the total,
  median year and middle half of the years, the share of days that stayed dry, the wettest and the driest year);
  *Sun and wind* (sunshine a day against the daylight, the day's strongest wind; snow where any fell); *Lately* (the
  last 14 days as they were, beside the same dates in the thirty years: "more than 20 of the 30").
- **Three drawings**: each year (rain, rain days, by day, by night; a bar or a dot a year, the middle half as a band,
  a tap reads the year); the chance of a dry day date by date (windows up to four months); where the window sits in
  the year (twelve months of usual low-to-high and rain, the window marked).
- **Folds**: *Rain, closer* (what a rain day brings, how it comes: the fewest days that held half the rain; heavy
  days; the wettest day; the longest dry and wet runs; by the time of day once ten years of hours are fetched, on a
  press) · *Temperature, closer* · *Sun, wind, snow and the air* (humidity and cloud from the hours) · *Across the
  years* (a trend for by day, by night, rain, rain days, CLAIMED only with twenty years or more and a slope past the
  ordinary 5% test, else the line with its figures and "no trend can be claimed"; "Look back to 1940"; every year
  as a table with CSV) · *Side by side* (with Compare: one row a place) · *Source*.

**What each figure rests on.**

| Figure | Endpoint and columns | Years |
|---|---|---|
| by day, by night, rain, rain days, dry days, runs, date by date, the year by month, trends | archive, daily `temperature_2m_max`, `temperature_2m_min`, `precipitation_sum` (the file Climate keeps: `climate_*`) | the last 30 whole years and this year where the window is over; from 1940 on a press (`climold_*`) |
| sunshine, wind, gusts, snowfall | archive, daily `sunshine_duration`, `wind_speed_10m_max`, `wind_gusts_10m_max`, `snowfall_sum` (in the same request since 2027-01-01; `climx_*`, one request more, for a place kept from before) | the same |
| rain and snow by the time of day, humidity, cloud | archive, hourly `precipitation`, `snowfall`, `relative_humidity_2m`, `cloud_cover` (`climh_*`: one larger request, on a press) | the last 10 whole years |
| lately | forecast endpoint, `past_days=14`, daily `temperature_2m_max`, `temperature_2m_min`, `precipitation_sum`, `snowfall_sum`, `wind_speed_10m_max` (`recent14_*`, kept three hours): the forecast models' analysis of the days gone, said to be another source than the reanalysis | the last 14 whole days |
| daylight | none: worked out from the latitude (`daylightHours`) | |

Rules: a rain day is 1 mm or more, a heavy day 10 mm or more, a wet hour 0.1 mm or more; a year with under 90% of
the window's days known is left out and counted; a 29 February at a window's end is the 28th in other years; a
window across the New Year belongs to the year it begins in ("2019/20").

**Cost.** Nothing is asked per window: the thirty years are one file per place, kept for good, so a second window
or season costs no request. This was chosen over "fetch only the window's dates" because the archive takes one
date range a request: a window in thirty years would be thirty requests, and the next window thirty more. Offline,
what is kept is shown and said to be kept, with when it was fetched; with nothing kept, the page says so.

**Left out**: two WINDOWS side by side (two places are); cloud as a daily figure (kept by the hour only); stations.
`sunshine_duration` and the other extra columns are still unchecked against the live service (as on 2026-11-20).

### Places offered while typing

One search for every place it is done (`shared/PlaceSearch.kt`: `FindState`, `PlaceSearch`; before, five copies):
Find a place, Add a place, Explore's "+ Any place", the radar's and the map's "any town". Answers appear under the
field while typing: from three letters (two where the writing is not an alphabet; never one), 400 ms after the last
letter; a letter typed inside the pause puts the ask off; an ask still out when the next letter comes is let go and
its answer never shown (the request itself runs out, `HttpURLConnection` cannot be stopped; what it brings is kept
for the session); answers are kept while euweather is open, so the same letters ask nothing twice. Search and Enter
ask at once, from two letters. On the computer Down/Up go through the answers and Enter takes the one stood on.
The order is the geocoder's own; the request carries the letters and the device's language (for the names) and
nothing of where the device is. Namesakes with the same region and country are told apart by the district the
service gives. With no connection: "No connection: a place can't be looked up by name just now…".
**This replaces a rule**: until now a name left the device only on Search ("never per keystroke"). Settings ›
What leaves this phone says the new one.

### The field empties when the place found is left

While a place looked at is open, the field keeps its name ("Find another place" opens on it). Leaving it by Back
(the system's gesture; on the computer Escape, Alt+Left and the mouse's back button are one door), the arrow in its
bar, Save, Places, a link, the keys that turn the page (which now leave the look; before they turned the page under
it, unseen) empties the field and puts "Looked at lately" back. A SAVED place taken from the answers is no look: the
field empties at once. Add a place, the radar and Explore's picker empty on a pick.

### Verified, and not

`VisitTest` (19: the window, across the New Year, a leap day, missing years, the southern hemisphere, no rain at
all, how the rain comes, sun/wind/snow only where kept, lately, trends, the year by month, by the hour, daylight,
units, typed dates, the requests to the letter, a daily and an hourly answer lacking each column in turn),
`PlaceSearchTest` (9: one letter, the pause, the ask let go, the session's answers, no connection, arrow keys,
clear, two signs, namesakes), `SearchLeavesTest` (9, the whole app off-screen against stand-ins: Back as the host
hands it, the Escape key and Alt+Left through the window's key door, the mouse's back button, a phone's Back, the
bar's arrow, the page keys, a link, a saved place). It bites: with the emptying taken out of `leavePeek` all nine
failed, each with the name still in the field. Drawn and looked at, every one (`VisitScreensPreview`:
`build/preview/visit-*.png`, `search-*.png`, 360 dp at font 1.15 and 1.3, and 1000 dp: plain, folds open, the
dates open, two places, across the New Year, a season, the whole year, answers lacking columns, the search while
typing, with no connection and in a wide window). What the look changed: the side-by-side table's headings ran into
each other on a phone (now Day, Night, Wet, Rain, Dry, explained under it); a chosen season or late month lay off
the side of its row (brought into sight); the sunshine line read badly.

**A column that does not come.** A service that renames a column answers without it and says nothing. Every answer
a visit reads is checked for the columns it was asked for (`lacking`, `lackingWords` in `core/Visit.kt`): one not
named, or named with no figure, is said on the page by its name in the request ("The archive's answer held no
sunshine (sunshine_duration)…"), what rests on it is left out and the rest stands; without the high, the low or
what fell a visit is not shown at all and the page says which is missing. Never a nought in its place.

**The names asked, against Open-Meteo's documentation as known here (not against the service).** Sure of: the
archive's and the forecast's daily `temperature_2m_max`, `temperature_2m_min`, `temperature_2m_mean`,
`precipitation_sum`, `snowfall_sum` (cm), `precipitation_hours`, `wind_speed_10m_max`, `wind_gusts_10m_max`; the
hourly `temperature_2m`, `relative_humidity_2m`, `dew_point_2m`, `cloud_cover`, `pressure_msl`, `wind_speed_10m`,
`precipitation`; the parameters `start_date`, `end_date`, `past_days` (up to 92), `forecast_days`, `timezone=auto`;
the geocoder's `name`, `count`, `language`, `format` and its `results[].name/latitude/longitude/country/admin1/
admin2/admin3`. Less sure of: `sunshine_duration` in the ARCHIVE for every one of thirty years (documented as a
daily column in seconds; whether the reanalysis fills it throughout is not known here), and whether one request
for thirty years (or ten years of seven hourly columns) is within what the free service allows at one go (it
weighs a request by its days and columns). The requests, for the made-up place at 50.10, -5.20 on 2026/12/23:

    https://archive-api.open-meteo.com/v1/archive?latitude=50.10&longitude=-5.20&start_date=1996-01-01&end_date=2025-12-31&daily=temperature_2m_max,temperature_2m_min,temperature_2m_mean,precipitation_sum,snowfall_sum,precipitation_hours,sunshine_duration,wind_speed_10m_max,wind_gusts_10m_max&timezone=auto
    https://archive-api.open-meteo.com/v1/archive?latitude=50.10&longitude=-5.20&start_date=2026-01-01&end_date=2026-12-17&daily=temperature_2m_max,temperature_2m_min,temperature_2m_mean,precipitation_sum,snowfall_sum,precipitation_hours,sunshine_duration,wind_speed_10m_max,wind_gusts_10m_max&timezone=auto
    only for a place whose thirty years were kept before 2027-01-01:
    https://archive-api.open-meteo.com/v1/archive?latitude=50.10&longitude=-5.20&start_date=1996-01-01&end_date=2025-12-31&daily=temperature_2m_mean,snowfall_sum,precipitation_hours,sunshine_duration,wind_speed_10m_max,wind_gusts_10m_max&timezone=auto
    (the same columns for 2026-01-01 to 2026-12-17)
    https://api.open-meteo.com/v1/forecast?latitude=50.10&longitude=-5.20&daily=temperature_2m_max,temperature_2m_min,precipitation_sum,snowfall_sum,wind_speed_10m_max&timezone=auto&past_days=14&forecast_days=1
    on "Rain by the time of day":
    https://archive-api.open-meteo.com/v1/archive?latitude=50.10&longitude=-5.20&start_date=2016-01-01&end_date=2025-12-31&hourly=temperature_2m,relative_humidity_2m,dew_point_2m,cloud_cover,pressure_msl,wind_speed_10m,precipitation,snowfall&timezone=auto
    on "Look back to 1940": the archive from 1940-01-01 to 1995-12-31 with all nine daily columns
    while typing "Millb": https://geocoding-api.open-meteo.com/v1/search?name=Millb&count=10&format=json&language=en

(`VisitTest.whatAVisitAsks_toTheLetter` holds them.) The Source fold of a visit shows the very addresses
asked, so the first real use can be compared with these.

**A stand-in for the phone** (debug builds only: `src/debug/` holds `TestWeather`, its manifest and a network
rule for 10.0.2.2; a release has none of it, checked in the built APKs: the debug one names `TestWeather` in its
manifest and classes and holds `test_network.xml`, the release one holds no trace of any of them nor the address
10.0.2.2). `adb shell am broadcast -n com.eumeter.euweather/.TestWeather --es url http://10.0.2.2:8791` sends every
request to `euweather/tests/standin.py` on the test computer (made-up weather, made-up towns, each address asked
written down); the same broadcast without `--es url` puts the real services back.

**Never tried**: the real services (Open-Meteo's archive, forecast `past_days` daily, geocoder: no request was made
from this machine); a real phone; a real window on the computer (drawn off-screen only); typing with a real
keyboard and a real phone's keyboard.

**Seen on the emulator** (2026-12-23, late: Pixel_8, the debug build, the emulator with its adb server and
`tests/standin.py 8791` inside one `bwrap --unshare-net` under `scripts/eu-run`, so nothing but the stand-in could
be reached; `-memory 4096`, for with the AVD's own 2 GB Android's low-memory killer ended euweather at the first
key). The broadcast was taken ("data=http://10.0.2.2:8791") and every request arrived at the stand-in, written down
to the letter: they are the addresses listed above. Looked at on the phone's screen: the first page's search
offering four made-up towns after "Mil" (nothing asked after "M" alone); the place's page; Explore with the When
row; "Next 2 weeks" as a visit (plain answer, lately, each year, the chance of a dry day, the year's curve, the
folds), down to the bottom by scrolling; "Rain, closer" and "Rain by the time of day" (the hourly request, then
the chart); dates typed with the phone's keyboard ("2027/07/12", "07/26") and the line said for a date that does
not read; with the stand-in stopped, "No connection: a place can't be looked up by name just now…" under the
field, and another window of the kept place opening from what is kept with nothing asked. The field: it kept
"Lyon" while the place found was open, and after leaving the place by the BACK GESTURE (a swipe in from the left
edge; the first swipe closes the keyboard, as Android has it) Find opened with an empty field and the place under
"Looked at lately". Not looked at there: two places side by side, a season's chip brought into sight, the map's
finder, larger text.

## Round of 2027-01-01: snow as rain, a season as its years, figures drawn

Jim: "euweather explore and data is really hiding snow"; of the blocks of figures in a visit, "literally all of that is
plottable"; of winter chosen in Explore, "People know what months winter is, that's not the point of a filter view".

**Snow.** Wherever rain is offered, snow is: a visit's plain answer, its date by date, *Snow, closer*, trends, tables and
side by side; the topic *Snow* and its eight questions; the dial's arcs; the month's first figures where it snows; a
place's Climate (the date, the running total, the months, the records, the years); the map's climate layer. `snowfall_sum` comes
with the thirty years' one request (`ALL_DAILY`, nine columns). A place kept from before is asked once for what it lacks.
By the hour, `snowfall` joins the ten years' request; kept hours from before are asked for that one column (`climhs_*`).
A snow day is any day with fresh snow; a heavy one 10 cm. What the archive does not say of snow is how long it lies.

**A season is its years.** Where chosen months hold December and January together, the year begins with the first month
of that run (`turnOf` in `core/Query.kt`): the winter of 2019/20 is December 2019 to February 2020, one bar, one dot,
one row, in Explore's questions and in a visit alike. Snow asked about all year round begins in July (January in the
south, where no turn is needed). Season chips name the season for the place's half of the world. Choosing one in When, or in
a question's period, shows every winter: temperature, rain, snow, sun and wind a lane each, over the same years, with the
middle half, the trend (claimed by the same test as before) and the records; a tap reads a winter.

**Figures drawn** (`shared/FigurePlots.kt`): `SpreadPlot` (a row a quantity: lowest to highest, the middle half, the
median, a marker for the one in question), `SharesBar` (out of how many), `LanesPlot` (years or months along, a lane
a quantity), `Figures` (a few names and values). They replaced the sentences of figures in a visit, the Explore stops, a
place's Climate, the models' spread on Days, the accuracy page and the kept history. What a figure rests on stays in Source.

**The end of December.** The archive runs about five days behind, so thirty years first asked for in the first week of
January come without the year's last days, and the file is kept for good. From 7 January such a file asks for those days
alone, once more, when its place is opened in Explore, a visit or Climate (`askForYearEnd`; `core/YearEnd.kt`): one request
a place, never from the map or in the background, an ask that failed made again on another day at the earliest. The
file then says in itself that it has asked (`year_end_asked`), whatever the answer held. `YearEndTest` holds it to that.

Tests: `SnowSeasonTest`, and `VisitTest`'s requests to the letter. Drawn by `SnowSeasonPreview`
(`build/preview/snow-*.png`; `SNOW_SHOTS=a,b` for some).

**Not there**: snow in the models' accuracy and in the kept weather history (neither asks for or keeps it); lying snow.

**Never tried**: the real archive with nine daily columns in one request, or `snowfall` by the hour.

## Not built

More map layers (satellite, model fields — the latter needs a bake of our
own or a coarse grid) · ensemble band · official warnings · desktop host ·
a longer accuracy record than thirty days. The Android screens
have never been seen running; only `core/`'s drawings are previewed.
