# CLAUDE.md — eumaps

Read `SPEC.md` first — it is the source of truth for this project. It was
written from a planning conversation. **As of 2026-10-29 phases 0–3 are
built and phase 4 is built behind a switch**; `README.md` says what runs and
what has not been exercised yet. `docs/DECISIONS.md` records the choices made
where the spec left them open.

## How to work here

- eumaps is part of the eu family (eumeter, eusync, euhome, eulock). Lowercase name
  everywhere a person sees it. The family's warm dark theme (ui-core
  `Color.kt`), the brand gradient and the mark built from the dial's parts
  (`art/build_icon.py`). The family's UI rules apply: plain case looks plain,
  rich things behind one "More"; every shown text selectable; nothing scrolls
  off-screen; never label an absence; no unasked permissions — location only
  on tap.
- Travel-first: never hardcode a city, country, or language. Test with several
  places (e.g. Leipzig, Naples, Bangkok, Mexico City, Lima). The only fixture
  is Leipzig (`tests/fixtures/leipzig-overpass.json`); add others as they are
  captured.
- **No node on the dev machine.** The web app is a no-build static site (plain
  ES modules, MapLibre from unpkg pinned with integrity hashes). Keep it that
  way. Tests run in headless Chrome (`tests/run_browser_tests.sh`) and Python
  (`tests/validate_data.py`). Only deploying the Worker needs node/wrangler.
- **eumaps is an Android app at heart** (Jim, 2026-10-30). `android/`
  (Gradle `:eumaps`, from the repo root) bundles `web/` as its assets — ONE
  engine. Change the app in `web/`, never fork logic into Kotlin; Kotlin holds
  only phone things (location on tap, Back, links out, copy, restore,
  renderer recovery). The page learns it is in the app from the
  `eumaps-android/` user-agent marker (`IN_ANDROID_APP` in main.js).
  `install-phone.sh` builds and installs it with the other apps.
- Boolean search: commas separate terms, All/Any switch (`m=any`); one term
  must stay exactly the old search — tests pin that.
- Before writing any Google Places call, check the current pricing page and
  the field → SKU tier mapping in the Places API (New) docs. One field from a
  higher tier bills the whole request at that tier. The free vibe search must
  use field mask `places.id,nextPageToken` and nothing else. Verified
  2026-10-29: in **Text Search** `location`/`types` are Pro; in **Place
  Details** they are Essentials — which is why matching goes through Details.
- The Google API key lives only in the backend proxy (`worker/`). Never put it
  in frontend code or commit it. Use Worker secrets / `.dev.vars`.
- Every Google call goes through the proxy's usage counter and hard caps
  (`worker/wrangler.toml`).
- Reviews are never fetched via the API — always hand off to Google Maps links.
- Knowledge files live in `web/data/` (served with the app). They are data,
  not code. Keep schemas stable; `tests/validate_data.py` is the contract.
  When seeding, prefer breadth across world cuisines and native-script dish
  names. The graph is GEOGRAPHIC (Jim, 2026-10-30): continent → region →
  country → regional cuisine; follow the placement rules in README's
  knowledge section (most specific parent only, sideways-only neighbours, one
  cuisine per word, unambiguous name tokens, no guessed ISO codes). Dishes are split by region under `web/data/dishes/`, listed in
  `web/data/index.json`.
- Every search result must carry its evidence list with sources (OSM / Ours /
  Google); the UI depends on it.
- Respect Overpass mirror rate limits; cache by tile (zoom 14, 7 days, ≤4
  tiles per request, mirrors rotated with backoff).
