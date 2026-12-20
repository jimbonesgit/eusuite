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
| `things.json` | things and needs → the kinds of place that offer them, each with a strength — and what differs by country, with the reason | 82 |
| `inferences.json` | what a kind of place usually has inside it (facilities), and what is usually true of a kind's opening hours | 18 facilities, 13 + 12 hours notes |
| `words/<lang>.json` | ONE file per language: the words people type for kinds and things, the name of each kind for a reader of that language, the word on its sign, filler, abbreviations, how the language bends words | 26 languages, 36,821 words, 1.2 MB in all (0.4 MB compressed; read lazily: English is 35 KB) |
| `words/collisions.json` | words that mean different things in two languages, each acknowledged | 61 |
| `countries.json` | which languages stand on the signs where | 142 countries and regions |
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
   open now / hours unknown / closed (Recommended; docs/DECISIONS.md 2026-11-21); then
   minutes / distance. For `near` kinds (a pharmacy, a cash machine)
   distance comes straight after strength and open now. The legend's Order line says this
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
may stand under several ids. Matching ignores case and accents in any script; `ß` and `ss`
are one. Phrases of up to eight words are fine ("somewhere to sit"). A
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
- `where` (optional): `{"DE,AT": {"chemist": null, "_why": "…"}}` — what
  differs in a country (`null` = not there; a kind may be added; `_why` is
  the reason shown). See "Across languages".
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

## Across languages (2026-11-17, evening)

Jim: *"Please don't only fixate on German/English … the end goal is going to
new countries and it working across languages … the knowledge layer to
TRANSCEND LANGUAGE BARRIERS is part of this appeal point if done carefully and
intelligently."*

OSM tags are the same everywhere: `amenity=pharmacy` is a pharmacy in Tokyo as
in Leipzig. So a person types in **their** language, anywhere, and finds
places whose signs they cannot read — and is told the word on the sign.

**What is language-neutral.** Kinds, things, facilities, strengths, country
rules: ids and OSM tags (`kinds.json`, `things.json`, `inferences.json`,
`countries.json`). Nothing in them is a word of a language except the English
`label`/`phrase`, which is the fallback text. Words live only in
`words/<lang>.json`. The code knows **writing**, not languages
(`knowledge.js`, "the script layer"):

- *Folding* (`normalize`): case; optional marks off — Latin, Greek, Cyrillic
  accents, Arabic harakat and tatweel, Hebrew points; letters that do not come
  apart (ß = ss, ł = l, ø = o, đ = d, æ = ae, œ = oe, ı = i); Arabic letters
  written two ways (ى = ي, ة = ه, أ/إ/آ = ا). Vowel signs of Thai and
  Devanagari are letters and stay.
- *Cutting* (`Knowledge.tokens`): spaced scripts split at spaces. Chinese,
  Japanese, Thai, Lao, Khmer and Burmese have none: each run is cut into the
  longest words the knowledge holds (近くの薬局 → 近くの · 薬局); what no word
  claims stays together as a name (東京駅 → 東京 + the kind 駅). One character
  is a word only at the end of a run or as a question's particle.
- Everything particular to one language is **data in its file**: `spellings`
  (ä typed ae), `prefixes` (ال, ה, l'), `endings` (plural and case endings,
  tried only when a word is not known as written — the result counts a little
  less and the word is still looked for as a name), `filler`,
  `abbreviations` / `suffix_abbreviations` in names (Hbf, -str.). A language
  with no file still gets folding, cutting and name search.

**How a query is read.** By matching, never by asking: every word is looked up
in every language file that is loaded, whatever the phone's language and
wherever the map is — "Apotheke" in Toronto, "farmacia" in Leipzig, "薬局"
anywhere, several languages in one query.

**When languages disagree** (`Knowledge.reading`): a word that means different
things in two languages ("garage": a workshop in English, a car park in
Italian) is read in the phone's languages first, then the languages of where
the map is (`countries.json`), then English; a word none of those holds is
read in every language that has it (nothing hidden). The reading taken is
shown under the chips with the other **one tap away** ("“garage” read as
English · in Italian: Parking"); the tap is kept in the link (`r=garage=it`).
The search's own food words (`KIND_ALIASES`: "bar", "market") carry no
language: a reading from the *phone's* language counts beside or instead of
them (an Italian's "bar" is a café too; a Turk's "market" is a grocery), one
from the *place's* language is offered. Every such word is listed in
`words/collisions.json`; the validator fails on a new one until someone has
looked at it.

**What the person sees.** Names of kinds and things in the phone's language
(`labels`, `thing_labels`), English per name where the file has none. The
reason of a likely result in their language ("Drogerie: meist · Sonnencreme" —
`ui` holds the seven strings). The **sign word**: for the languages of the
country the map is in (at most two), the kind's `signs` entry (`tobacco@AT`:
"Trafik" for one country) or its name there — on the row and on the card
("On signs here: 薬局 (Japanese)") — left out when it is what the reader is
already shown, and where the country's language has no file (no sign word
rather than a wrong one).

**Place names: local first** (Jim, 2026-11-17: "your language for display
but prioritize listing in local language; local stuff should be preferred
over nonlocal, but user won't always know local of course"). The app speaks
the reader's language; a *place* is listed under its **local name** — the
plain `name`, what is on the sign and what people there say — and
`name:<the reader's language>`, when OpenStreetMap has one that differs,
stands beside it as the help: "Thomaskirche · St. Thomas Church". Where the
local name is in a script none of the phone's languages is written in
(`canRead` in `places.js`: every letter must belong to one of their scripts —
scripts, never languages), it still leads, and a readable form **always**
stands beside it when OpenStreetMap holds any: the reader's language, else
`int_name`, a romanisation (`name:ja-Latn`), `name:en` — drawn as strongly as
the local name ("東京駅 · Tokyo Station"), since it is the one the reader can
say. With no other form in OpenStreetMap the local name stands alone; nothing
is made up. One rule (`displayNames`) for list rows, the strip, the card's
title and "Go there" rows; the map's labels beside the dots are the local
name (the label matches the sign); shared text is "local (readable)"; the
Google Maps hand-off and the `geo:` link carry the local name — it is what
resolves there. The online name search asks for each hit's names
(`namedetails`) so its rows are listed the same way.

A name search matches any `name:*`, `int_name`, `alt_name`, whatever the
accents, and a name that nearly fits: turned round, with its kind, street or
town beside it, or a letter or two wrong (`nameFit`; only a word nobody knows
may be misspelt, so "pizza restaurant" stays a search for pizza). **Local before nonlocal in order too**: of name matches that are
otherwise equally strong (same tier, score and prominence), those whose
*local* name matched list above those matched only through a name in another
language (`localNamesFirst` in `search.js`; the gazetteer breaks its ties
the same way). Nothing else moves: kind and thing searches, and every food
search, are ordered exactly as before.

**What differs by country** (`things.json` / `inferences.json` → `where`):
`{"FR": {"tobacco": "usually", "_why": "in France stamps are sold at the tabac …"}}`.
A key may join countries (`"DE,AT,CH"`); a kind may be added that the general
`at` list does not have, or taken out (`null`); `_why` is shown with the
result. It is always **likely**, never fact. Filled for stamps, SIM cards,
painkillers and medicines, essentials late at night, transport tickets, wine
and beer, bottled and tap water, cash machines, toilets, lockers — 16 things
and facilities, 41 countries. Tipping is out of scope.

**Loading.** `index.json` → `languages` lists every file with its script. The
app reads English and the phone's languages at the start, the languages of
where the map is once that is known, and — when a typed word finds nothing —
the files written in that word's script, once (they are the app's own files:
nothing leaves the device). The service worker precaches English only and
keeps each other file the first time it is read; the Android app carries all
of them in its assets.

**The server never learns the language.** A kind search sends the kind's tags
(`buildQuery`) — the same request for "pharmacy", "Apotheke" and "薬局"
(`tests/languages.test.js` checks all 26). Only a NAME search sends what was
typed, as typed.

## Add a language

One file, no code: `words/<lang>.json`, then list it in `index.json` (`words`
and `languages`: file, the language's own name, script; `also` for other codes
a phone reports). Add the countries where it stands on signs to
`countries.json`. Check it alone, then everything:

    python3 tests/validate_data.py --words web/data/words/fr.json
    python3 tests/validate_data.py

    {"version": 2, "lang": "fr", "name": "Français", "script": "Latn",
     "confidence": "how sure, what is weakest, what to check first", "reviewed": null,
     "notes": "tokenising, local distinctions kept",
     "latin": [],            // non-Latin files: words that really are written in Latin letters there (ATM, WC)
     "filler": ["où", "est", "près", "de", "moi"],
     "abbreviations": {"av": "avenue", "bd": "boulevard"},   // in NAMES of places and streets
     "spellings": {}, "prefixes": [], "endings": [["s", ""], ["aux", "al"]],
     "ui": {"usually": "généralement", "sometimes": "parfois", "what_for": "…", "likely": "…",
            "on_signs": "…", "read_as": "lu comme {language}", "in_language": "en {language}"},
     "groups": {"everyday": "Besoins du quotidien"},
     "labels": {"pharmacy": "Pharmacie"},        // the kind's name for a reader — also a typed word
     "signs": {"tobacco": "Tabac", "post_office@BE": "bpost"},   // the word on the sign where it differs
     "kinds": {"pharmacy": ["pharmacien"], "convenience": [{"w": "dépanneur", "where": ["CA"]}]},
     "thing_labels": {"stamps": "Timbres"},
     "things": {"stamps": ["timbre", "timbres poste"]},
     "unsure": {"kinds": {}, "things": {}, "labels": {}, "signs": {}, "thing_labels": {}, "notes": "…"}}

- A word is a string, `{"w", "weight"}` when it only loosely means the kind,
  and may carry `"where": ["GB", "IE"]` when it means that only there.
- `unsure` has the same shape and is **not loaded**: doubtful words wait there
  for a native speaker. The same word may not be in both.
- The validator checks ids, shapes, duplicate keys, that every letter is of
  the script the file claims (Latin words in another script's file must be
  listed under `latin`; a simplified-Chinese file may hold no traditional
  characters and the reverse), and — across files — every collision.
- Keep real distinctions instead of translating: Apotheke ≠ Drogerie;
  pharmacie ≠ parapharmacie; 薬局 ≠ ドラッグストア; librairie / librería /
  libreria are bookshops; a "bar" in Italy is a café; tabac / estanco /
  Trafik are their own institution.

**All 24 files added on 2026-11-17 were written from the model's own
knowledge and no native speaker has read one** (`"reviewed": null`; each
says in `confidence` what is weakest). They hold the certain everyday words;
about 1,280 doubtful ones sit in `unsure`.

### How a native speaker reviews a file

1. Read `confidence`, `notes` and `unsure.notes`: they say what the writer
   doubted.
2. Go through `labels` and `signs` first (they are what people *see*): is
   each the everyday name, and is each sign word really on signs? Correct in
   place.
3. Go through `unsure`: move what is right into the section of the same name,
   delete what is wrong.
4. Add the words you would type yourself that are missing — sparingly; short
   words collide across languages.
5. Run the two validator commands above. A new collision is printed with what
   the word means in each language: if both are right, add it to
   `words/collisions.json` with a note; if one is wrong, fix it.
6. Set `"reviewed": "<name or initials>, <date>"` and rewrite `confidence`.

### "Teach eumaps this word" — gathering what people teach

Today a taught word stays on the device (Settings › Words you taught): word →
kind. To let it improve the files later, without anything leaving a phone
unasked: (1) keep with each taught word the phone's first language and the
country the map was in (both already known to the app); (2) Settings › Words
you taught gets one button, **Share these words**, which puts them on the
clipboard / the share sheet as plain text (`lang, country, word → kind id`) —
the person sends it however they like; (3) on the receiving side the lines go
into the `unsure` section of the language's file and wait for a reviewer —
never straight into matching. The existing proxy route for "Teach eumaps"
(phase 4, behind its switch) could carry the same lines once Jim wants a
collected stream; the rule stays that taught words are reviewed before they
are anyone else's words.

### What a full translation of the interface would take

The app's own sentences are English: roughly 600 of them (a pattern count,
not a hand count: `ui.js` ~260, `main.js` ~110, `search.js` ~75 — the
reasons of food results —, `route.js` ~70, `markers.js`, `overpass.js`,
`places.js` and `index.html` ~75 together: status lines, errors, settings,
the consent texts, legends). The
plumbing is here: `Knowledge.t(id, vars)` reads `ui` from the phone's
language file with English per string, and `ui.js` takes its strings through
`setLanguage`. A full translation means: move each sentence to an id in
`en.json` → `ui` (a mechanical pass, with plural and word-order care for the
~40 sentences built from parts — "3 answers in this view", "about 5 min"),
translate those ~600 strings per language, translate `phrase`/`note`/`_why` of
things and the hours notes (~230 sentences), set `lang`/`dir` on the page
(right-to-left layout needs a pass of its own: the sheet, the chips row and
the card mirror), and give dates/units to `Intl`. A day of code, then
translation and a native read per language.

## What it does not know

- Whether a given shop really stocks a thing. Every such result says
  "likely" and why; nothing is listed as fact without a tag.
- Emergency (night) pharmacy rotas, current stock, prices, queues.
- Kinds marked `bake: none` in a baked region with no connection.
- Whether a word in a language file is right: none of the 24 added on
  2026-11-17 has been read by a native speaker.
- Languages with no file (Finnish, Hungarian, Malay, Bengali …): names are
  still found by name, in any script.
- What differs by region inside a country (alcohol by US state or Canadian
  province): `where` goes by country.
