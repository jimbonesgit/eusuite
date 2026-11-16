Real answers, captured by hand on 2026-11-13 (one request each, Berlin —
Open-Meteo's own documentation example) to pin the shapes the parsers were
first written against from memory:

- one.json    forecast asked of ONE model (`models=icon_seamless`): bare column names; uv_index all null
- multi.json  forecast asked of five models: `<variable>_<model id>` columns
- many.json   forecast for two places: a JSON list, one object per place
- arch.json   archive-api daily
- prev.json   previous-runs-api: `<variable>_previous_day<N>_<model id>`
- geo.json    geocoding search
- rv.json     RainViewer's frame index
