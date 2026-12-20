# Films and series from the person's own services

Jim, 2026-12-17: "disney/netflix search and play in app. searching catalogs and having shared search that brings up the
app itself is brilliant … especially if can work both mobile and tv versions … catalogs should ideally be updated regularly
or on load". Nothing plays in eutube: a title opens in the service's own app.

**State: built for the phone, the TV and the computer, tests pass. Never run on a device, and the catalogue never asked live** (it needs a
key). The reading was checked on the catalogue's own published example answers.

## What the person sees

- One search. Over YouTube's results stands a row, "Films and series": picture, title, "Netflix · Film · 2022". A title on
  several of their services asks which. Until it is set up, search is as it was.
- Set up once on each device: phone, Settings › Films and series; TV, the search's own settings or Settings › Search ›
  Films and series. A free key, the services they have, the country (where the device is, by its SIM, network or clock, never by its language; asked when that says nothing).
- The list of services is the catalogue's own for that country, so it is every service it knows (35 in the US), not two.

- On the computer (Jim, 2026-12-17: "eutube computer should absolutely have the feature too, not just show youtube"): a strip
  over the foot of the screen, below.

## On the computer

`desktop/layer/EutubeFilms.sys.mjs` (the rules of `Films.kt` in JavaScript, the settings, the asking) and
`EutubeFilmStrip.sys.mjs` (what is drawn), joined in `EutubeTv.sys.mjs`.

- **The words searched** are heard in YouTube's page as it writes its question to its own search (a `query` beside a
  `context`), and looked up once they have rested 1.5 seconds. That shape is read from how YouTube's other pages ask, not seen
  on the TV page. If it differs, the strip does not rise by itself, and its own search (the bar, or Ctrl+F) still works.
- **A title opens on the service's own web page**, in eutube's window, in front of YouTube's: Linux has no Netflix or Disney+
  app. That page is told this is an ordinary Firefox, not a television. YouTube's video is paused; one started from a phone
  closes the service's page and comes forward. "Open in my browser" hands the page to the person's default browser.
- **Protected video** (`media.eme.enabled`) is switched on, in eutube's profile only, when the first title is opened. The engine
  then fetches Widevine as Firefox does, so the first film may take a moment to start.
- The key, country and services are in eutube's profile on the computer. Pictures are decoded in a process of their own.
- Checked by `desktop/tests/tv_screen_test.py` with a made-up YouTube, catalogue and service. `--pictures FOLDER` keeps how it looks.

## The catalogue

Movie of the Night's Streaming Availability API (`github.com/movieofthenight/streaming-availability-api`, v4), asked at
`api.movieofthenight.com` with the person's own key. Read 2026-12-17 on its pricing page: free for 1,000 requests a month with
no card, data updated daily, may be kept locally, credit asked where the data is made public (given under "How it works").
**Its full terms page came back empty and has not been read**; read it before eutube is ever given out.

Weighed and left: TMDB (no addresses of titles), Watchmode (its free plan holds back app addresses; paid from $349 a month),
Wikidata (identifiers, but not what is on a service in a country now).

- Asked once per search submitted, never per letter. An answer is kept an hour in memory, so going back costs nothing.
- Sent: the words, the country, a language, the key. Never anything of YouTube or the account. https only, no redirect followed.
- Subscription and free titles count. Renting, buying and add-ons inside another service are left out.

## Where it is

| File (in `android/layer/`) | What |
|---|---|
| `common/…/films/Films.kt` | The rules: what is asked, what is read, `FilmDoors` (what a service's app needs to open a title). Pure Kotlin, tested in `eutubephone/src/test/…/films/FilmsTest.kt` |
| `common/…/films/FilmShelf.kt` | The key, services and country kept, and the asking |
| `common/…/films/FilmOpen.kt` | Opening: the service's app if installed, then any app that claims the address and is not a browser; else, on a phone, the person's browser, and on a TV a line saying the app is missing |
| `common/…/films/TvFilms.kt` | The TV's row and settings; `FilmWords`, said alike on both |
| `eutubephone/…/ui/PhoneSearchActivity.kt`, `PhoneSettingsActivity.kt` | The phone's row and settings |
| `android/apply.py`, "FILMS AND SERIES IN THE SEARCH" | Nine one-line edits of SmartTube's search |

## To be seen on real devices

1. Netflix on a TV: the title is asked with "source=30", as Home Assistant's documentation says it must be.
2. Disney+: no one has documented how its app takes a title. If it only opens, the address wants changing in `FilmDoors`.
3. The computer: whether Netflix, Disney+ and the others play in this engine, and at what quality.
4. A projector without Google's certification often has no Netflix app that plays. eutube cannot change that.

## Not built

- From the phone, opening a film on the TV ("Play on TV"). It needs a new word in our own carrier, which is a security
  decision (`eutube/CLAUDE.md`).
- Typing the key on a TV once; the Google TV app on a phone can paste it there.
