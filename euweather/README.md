# euweather

The eu family's weather app: a forecast read as **one graph**, with every
depth one "More" away. Open model data, no account, no key.

## The plain screen

Place · temperature · one sentence ("Light rain until 14:00") · the next
48 hours as a graph (temperature line, rain bars, night bands) · the days.
Touch the graph to ask about an hour; tap a day to move the graph there.

## Behind "More"

| | |
|---|---|
| **Around here** | The forecast at 49 points round the place, filled in between: rain, wind, temperature, cloud as a pattern through the hours. No radar, no map tiles. |
| **Past years** | What is usual here (ten years of reanalysis), this year and the forecast against it, rain by month, each year's average. |
| **Lines on the graph** | Feels like, dew point, rain chance, wind and gusts, cloud, pressure, humidity, UV. |
| **Forecast from** | Best match, or one named model — each described in a sentence. |
| **Compare models** | Other models' temperature drawn over the forecast: agreement = a firm forecast. |
| **Your conditions** | "Run: 8–18°, dry, wind under 20" — marked on the graph and the days. |
| **Tell me** | Rain within two hours, frost tonight, a condition's window opening. Worked out on the phone. |
| **Units** | °C/°F, km/h · m/s · mph · kn, mm/in. |

Places: search, "Use my location", a list showing each saved place's
weather; Arrange to reorder or remove. A home-screen widget.

## Rules it keeps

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
  `Screen`, `Overlays` (Places, More), `Views` (Around, Past years),
  `Background` (hourly job, notifications), `Widget`.
- `src/test` — unit tests on handwritten answers; nothing touches the network.
- `src/preview` — `GraphPreviewTest`, rendered through `:desktop`'s test
  source set into `build/preview/*.png`:
  `:desktop:test --tests com.eumeter.euweather.GraphPreviewTest`
- `art/` — the mark (A) and the round it was chosen from.

## Not yet checked against the live service

The request and answer shapes are written from Open-Meteo's documentation,
not from a live call (no automated requests from the dev machine). If
something does not load on first use, look here first: the multi-model
column suffix and model ids (`core/Models.kt`), the many-places answer
(`parseField`), the archive (`core/Climate.kt`).

## Not built

Ensemble band · a real map with layers · radar · official warnings · desktop host.
