# Films and series from the person's own services

Jim, 2026-12-17: "disney/netflix search and play in app. searching catalogs and having shared search that brings up the
app itself is brilliant … especially if can work both mobile and tv versions … catalogs should ideally be updated regularly
or on load". Nothing plays in eutube: a title opens in the service's own app.

**State: built for the phone and the TV, tests pass. Never run on a device, and the catalogue never asked live** (it needs a
key). The reading was checked on the catalogue's own published example answers.

## What the person sees

- One search. Over YouTube's results stands a row, "Films and series": picture, title, "Netflix · Film · 2022". A title on
  several of their services asks which. Until it is set up, search is as it was.
- Set up once on each device: phone, Settings › Films and series; TV, the search's own settings or Settings › Search ›
  Films and series. A free key, the services they have, the country (the device's own unless changed).
- The list of services is the catalogue's own for that country, so it is every service it knows (35 in the US), not two.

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
3. A projector without Google's certification often has no Netflix app that plays. eutube cannot change that.

## Not built

- From the phone, opening a film on the TV ("Play on TV"). It needs a new word in our own carrier, which is a security
  decision (`eutube/CLAUDE.md`).
- The computer's TV screen (`remote.md` §20): its search is YouTube's own page.
- Typing the key on a TV once; the Google TV app on a phone can paste it there.
