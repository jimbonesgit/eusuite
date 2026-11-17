# eumaps — the knowledge layer beyond food

2026-11-17. Food took the most dedicated work (cuisines, dishes, name words,
vibes — README's knowledge section). The same mechanism now reaches every
other kind of place: everyday words → kinds, things → the places that have
them, what a kind of place usually has inside, how prominent a place is.
**All of it is data** in `web/data/`, read by the app, the live query and the
baker alike. `python3 tests/validate_data.py` is the contract: run it after
any edit.

| File | What | Now |
|---|---|---|
| `kinds.json` | kinds of place that are not food: the OSM tags that make one, its group, how its results are ordered, what a baked layer keeps of it; the groups in the order people need them; the tag signals of prominence | 160 kinds in 9 groups, 11 signals |
| `things.json` | things and needs → the kinds of place that offer them, each with a strength | 81 |
| `inferences.json` | what a kind of place usually has inside it (facilities), and what is usually true of a kind's opening hours | 18 facilities, 13 + 12 hours notes |
| `words/en.json`, `words/de.json` | the words people type for kinds and things; filler words of a question | 1,884 + 2,145 |
| `index.json` | lists them all; a file not listed is not loaded | |

Food kinds (restaurant, bakery, supermarket …) stay in `web/src/kinds.js`
and keep their own words (`KIND_ALIASES` in `search.js`), cuisines, dishes
and vibes. Nothing here changes a food search — `tests/general.test.js`
("food ranking is unchanged") compares every food search with and without
these files.

## How a search uses it

1. **Words → chips** (`parseQuery`). Longest phrase first. Food meanings are
   read first; then `words/*.json`: a *kind* chip ("Apotheke" → Pharmacy) or a
   *thing* chip ("batteries"). A word that means both (wifi, playground,
   opera) keeps its food meaning whole and gets the other beside it, marked
   `mixed`: it speaks only for places that are not food. Filler ("where can I
   buy") is dropped. A word nobody knows stays *unknown*: a name.
2. **What to load** (`knowledge.kindsNeeded`, `generalNeed` in main.js): the
   kinds asked for, the likely hosts of a thing, and — for an unknown word — a
   name match. In a baked region they come from the layer's own files; live,
   they ride in the search's ONE Overpass request, which asks for exactly
   those tags and nothing else (`buildQuery`, `docs/LIVE_DATA.md` §9).
3. **Evidence** (`chipEvidence`), always with a source:
   - the place **is** that kind → `OSM`, an answer;
   - a tag **states** it (`toilets=yes`, `internet_access=wlan`,
     `vending=stamps`) → `OSM`, an answer ("tagged");
   - its kind **likely** offers it → `Ours`, drawn weaker, never an answer:
     "Drugstore: usually sells sunscreen". Three strengths: *definition*
     ("what it is for"), *usually*, *sometimes*.
4. **Order**: match strength; then, for kinds whose `rank` is `prominence`
   (sights, stations, places to stay), how prominent the place is; then
   minutes / distance. For `near` kinds (a pharmacy, a cash machine)
   distance comes straight after strength. "How these are ranked" says this
   from the same code (`markers.js legendLines`).
5. **On the card**: "OpenStreetMap says it has: …" (tags), "likely …" (what
   a place of this kind usually has, `knowledge.likelyHere`), and the kind's
   hours note when OSM holds no hours.

## Add a word

`words/<lang>.json` → under `kinds` or `things`, add it to the id's list:

    "pharmacy": ["pharmacy", "pharmacies", {"w": "chemist", "weight": 0.9}],

`abbreviations` in the same file are for NAMES of places and streets
(`"hbf": "hauptbahnhof"`): what is typed and what is listed are both written
out before they are compared, so "Dresden Hbf" finds "Dresden Hauptbahnhof".

A plain string means the kind outright. `{"w", "weight"}` is for a word that
only loosely means it (a "gallery" is loosely a museum, 0.6). The same word
may stand under several ids. Matching ignores case and accents; `ß` and `ss`
are one. Phrases of up to five words are fine ("somewhere to sit"). A
person can do the same on the phone: **Teach eumaps this word** (shown when
a word is unknown) asks which kind it means and keeps the answer on the
device (Settings › Words you taught).

Mind real differences between languages rather than translating: in German
an *Apotheke* (`pharmacy`, medicines) is not a *Drogerie* (`chemist`,
toiletries); "chemist" is a pharmacy in Britain first.

## Add a kind

`kinds.json` → `kinds`, placed **before** any catch-all that would also match
(the first kind in the file whose rule fits wins; `shop=*` is last among
shops):

    {"id": "bicycle", "label": "Bike shop", "group": "shops", "tags": ["shop=bicycle"]}

- `tags`: `key=value`, `key=*` (any value), `a=b&c=d` (both).
- `rank` (optional, default the group's): `near` or `prominence`.
- `prom` (0–1): how prominent the kind is by itself (a station 0.5).
- `bake`: `all` (default) · `named` · `notable` (named, with a Wikidata
  entry, a Wikipedia article or a heritage listing) · `none` (never baked —
  benches, shelters: found live). `lean: true` keeps only the name and the
  defining tags in a baked layer (bus stops, post boxes).
- `gaz: true`: named ones are findable from afar through the gazetteer.
- `hours`: what is usually true of its opening hours (shown as likely).

Then give it words in each language file, and **re-bake** (`bake/bake.py`
reads this same file — a new kind is in no baked layer until then; live
searches have it at once).

## Add a thing

`things.json`:

    {"id": "sunscreen", "label": "Sunscreen", "phrase": "sells sunscreen",
     "at": {"chemist": "usually", "pharmacy": "usually", "fuel": "sometimes"}}

- `phrase` completes "<Kind>: usually …".
- `at`: kind ids from `kinds.json` or food kinds, each `definition`,
  `usually` or `sometimes`.
- `tagged` (optional): tags that state it outright on any place
  (`"tag:internet_access~^(wlan|wifi|yes)$"`) — OSM evidence, full strength.
- `load` (optional): kinds to load only for what their tags state (a
  vending machine sells stamps only when tagged `vending=stamps`).
- `where` (optional): `{"DE": {"chemist": null}}` — what differs in a
  country (`null` = not there). Painkillers are the example.
- `note`: a caveat added to the reasoning. Say what cannot be known: a
  pharmacy's emergency service is **not inferable** (`pharmacy_emergency`).

Words for it go in each `words/<lang>.json` under `things` — a thing with
no words in any language fails validation.

## Add an inference (a likely spot)

`inferences.json` → `facilities`: something a kind of place has inside it.

    {"id": "toilets", "label": "Toilets", "phrase": "has toilets", "kind": "toilets",
     "tagged": ["tag:toilets=yes"], "denied": ["tag:toilets=no"],
     "at": {"mall": "usually", "station": "usually", "supermarket": "sometimes"}}

- `kind`: when the facility is itself a kind, searching that kind lists the
  real ones first and the likely hosts after.
- `denied`: tags that say it is not there — the host is left out.
- A facility that is a **food** kind (a café in a museum) never changes a
  food search; it shows on the host's card only.

`hours`: `{"kind": "bakery", "note": "Bakeries open early …"}` — for food
kinds too. Never used to filter; shown as likely when OSM has no hours.

Prominence signals are `kinds.json` → `prominence`:
`{"signal": "tag:wikidata=*", "add": 0.3, "says": "has a Wikidata entry"}`.

## Add a language

Copy `words/en.json` to `words/<lang>.json`, set `"lang"`, translate the
lists (ids stay), list the file in `index.json` under `words`, and add it to
the service worker's file list (`web/sw.js`). No code. Labels on screen stay
English for now (the app's interface is English); the words people can
*type* are what a language file adds.

## What it does not know

- Whether a given shop really stocks a thing. Every such result says
  "likely" and why; nothing is listed as fact without a tag.
- Emergency (night) pharmacy rotas, current stock, prices, queues.
- Kinds marked `bake: none` in a baked region with no connection.
- Languages other than English and German (names in any language are still
  found by name).
