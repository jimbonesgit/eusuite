# The grid principle: a suggested arrangement, the person's to change

Jim, 2026-11-22: "euweather, and other apps, I realize can be made a
default grid arrangement by default but let users customise. The elements
are already there, the graph, the data points and such. The days dropdowns
and controls. It's then a suggested starting that works out the box fully
customizable layout … See what other apps could benefit from the same
flexibility grid principle."

The principle: a screen made of separable parts is a **suggested
arrangement of tiles**. Out of the box it looks exactly as it was designed;
the person may move a part, make it wider or narrower, take it off, put it
back, and go back to the suggestion. Arranging is eumeter's edit mode
(docs/FAMILY_UI.md §13), nothing of an app's own.

## 1. Built first: euweather's place page (2026-11-22)

- **Tiles** (`euweather/…/core/Arrangement.kt`, `PageTile`): Now (the
  temperature, sky and sentence) · Graph · How far ahead (the span slider) ·
  Lines and their figures · Models (chips, range, what each line is) · Days ·
  Explore the past · Usual for the date · Sun · Which model does best here ·
  Radar · Nearby · Source.
- **The suggested arrangement** is that order, every tile the full width:
  the graph-first page of 2026-11-22. The previews (`PlacePagePreview`,
  360 dp, font 1.3) were compared pixel by pixel with the ones made before:
  nothing has moved. (Every pixel was up to 3 in 255 darker, background
  included: the family's grounds follow the hour, eu-look `EuTide`, and the
  two sets were made at different hours. The preview now draws on the plain
  palette.)
- **Arranging**: gear › Arrange, or a hold on the empty space under the last
  tile (a right-click there with a mouse). The bar's icons give way to
  eumeter's Done. The page is shown as a plan — each tile by its name on
  eumeter's edit grid (`EditTileGrid`): drag to move (what is covered steps
  aside), drag the corner to resize, ✕ to take off, tap to pick
  (`EditPickBar`). Under the grid: **Not on the page** (tap a name to put it
  back, at the foot) and **Back to the suggested arrangement**. Every change
  offers its undo (`UndoChip`, ten seconds, outliving Done).
- **The hold rule.** Arranging is never entered from inside a tile: a hold in
  the graph moves along it, a hold on words selects them (everything shown is
  copyable), chips and rows are tapped. So: the gear, or the empty space
  under the page. This is the shared grid's own rule for an app's grid
  (`PagedTileGrid`: a hold on empty space arranges; a hold on a tile is the
  tile's own).
- **Limits.** A tile is never narrower than it can be read (`minDp`: the
  graph and the days 300 dp, the others 220–240 dp) — on a phone that means
  the graph stays the full width. The graph may be made taller or lower
  (3–10 rows; its plot grows with it); every other tile is as tall as what
  it says, so its height is not the person's to set.
- **Narrow and wide.** Tiles set side by side (the days beside the graph on a
  wide desktop window) are drawn side by side while each is at least its
  least width; in a window made narrower they are drawn one under another, in
  reading order, and come back side by side when it widens. The suggestion is
  the same on the phone and the desktop: one column, as the desktop has
  always shown it.
- **Kept** per device in euweather's own store (`page_arrangement`; nothing
  is written while the page is the suggested one, so the suggestion can still
  be bettered for whoever never arranged). **One arrangement for every
  place, or a place's own** (Jim: "ideally users choose if same for all
  places or per place"): one choice above the arranging grid, "This
  arrangement is for: Every place · Only <place>". The question is asked
  once, there, not at every change; a place's own begins as a copy, and going
  back to "Every place" keeps it (`page_arrangements`, by page id). Two
  pages of one city with different tiles is not built; the store, keyed by
  page, would take it.
- Phone and desktop compile the same files (`core/Arrangement.kt`,
  `shared/Arrange.kt`).

### Content rows: the shared grid draws the page too (2026-11-22)

ui-core's `PanelGridLayout` gives every tile a **fixed height in 36 dp rows**
(`Constraints.fixed`). That is right for eumeter's home. A page of content
is different: its tiles are as tall as what they say — words at the
person's text size, a row of chips, a day opened in place, a fold opened
onto a table or the radar. Put on fixed rows, each tile would be rounded up
to the next 44 dp and a fold opening would have to push everything below it
row by row.

So `PanelGridLayout` has an opt-in **`contentRows`** mode (Jim: "seems
fine yeah"): a tile is measured at the width of its columns and its own
height, and each grid row begins where the tallest tile ending above it
ends, so tiles that do not share a cell never overlap. It is OFF by
default; off, the layout is the code it was (the mode is one early branch
into its own function), so eumeter's home, eutime, eufiles and eumessages
are untouched. An app with a page of content hands its cells over with
`contentRows = true` (each tile one layout node; gaps as it likes —
euweather passes none, its tiles bring their own air) and keeps no layout
of its own: euweather's `PageTiles` is now that call.

What an app still decides itself, before handing the cells over, is what a
window made NARROW does to tiles set side by side (euweather's
`Arrangement.drawn`: a band in which some tile would be narrower than it
can be read is drawn one tile under another).

Still open, and larger: arranging a page **with its live faces** rather
than as a plan would carry the same uneven rows through `EditTileGrid` and
`GridEdit` (hit-testing, the ghost, the bump preview), which eumeter's home
depends on. Jim: "live faces would be too heavy" — a plan of named tiles
it stays.

## 2. The other apps

Cost: **small** = a day, the app's parts are already separate composables;
**medium** = the screen must first be cut into parts, or needs the content
rows above; **large** = more than that. Written from the code and the docs,
not from running each app.

**eumeter.** Home, rooms, cabinets and drawers are the grid; it is where the
principle comes from. Fixed layouts of separable parts: a metric's **data
page** (ui-core `data/`: the analysis and the per-type views — the figure,
the chart, the week-by-hour grid, the entries) and the **Log** (its views
are already a choice, not an arrangement). The data page is the candidate:
people care about different parts of it per metric kind (the chart first, or
the entries first). Gain: real. Cost: medium (shared between phone and
desktop already, but one arrangement per metric TYPE is the sensible unit,
and it is the record's own page — where it is kept is Jim's call). Not:
the note editor, the metric editor's form (a form's order is its meaning),
Settings.

**eusync.** No grid. Its screen is sections in a fixed order (your record,
what has happened, names and places, appearance, checks; devices,
conflicts). They are separable, but the order is a procedure — status, then
what to do — and eusync is opened rarely and for one purpose. Gain: little.
Cost: small. Recommendation: do not; a customisable sync screen is noise.

**euhome.** No grid of its own (it serves eumeter's home: the bell,
blocking, widgets, quick settings). Its own screen is a short settings page.
Nothing to arrange. Do not.

**eumaps.** The map is the screen; over it a search field, chips, the
results sheet. A map is not a grid, and the sheet's results are a list whose
order is its meaning (best match, nearest). The one separable set is the
**row of chips / saved doors** — an order, not a grid; if wanted, the
family's drag list (`EuDragColumn`), not tiles. Governed by
`eumaps/CLAUDE.md`. Do not.

**euview.** The viewer's canvas (a PDF page, a picture, a document) must
never be tiles. Its **start screen** (Home.kt: recent files, folders, the
ways in) is sections of tiles in a fixed order: recents, places, kinds. That
could be a suggested arrangement — recents first for one person, folders
first for another. Gain: modest. Cost: small to medium (the sections are
lazy lists of file cells; content rows, now in the grid). Later.

**eufiles.** Folders and the record navigator are already the shared grid
(`PagedTileGrid`), arranged per folder. The list view's order is its sort:
not to be arranged. The bar's actions are fixed, rightly. Nothing more to
do.

**euweather.** Done for a place's page (§1). Candidates left: **Climate**
and **Which model does best here** (each a column of folds: This date · The
year · Months · Records · Years · Source) — the same adapter again,
small, once the place page has been lived with. Not: **Explore**
(a question's five parts are a sentence, in order), the **Map** page, the
Settings page, the places pager (its order is Places' drag list already).

**eumessages.** The people grid is already the shared grid. The inbox is a
list whose order is time: never tiles. A **conversation** is a canvas. The
one fixed layout of separable parts is the inbox's head (filters, the
list/grid toggle, the unread count) — too small to be worth arranging. The
desktop draws no grid; its inbox is the same list. Nothing to do.

**eubrowser.** Firefox with a thin layer; the engine is never modified
(`eubrowser/CLAUDE.md`). The page is a canvas. The **new-tab page** is the
one screen made of separable parts (search, shortcuts, recents), and Firefox
already lets the person choose its sections and pin and drag its shortcuts.
A grid of ours there would be a visible fork of Firefox's own home. Do not;
at most make the layer's defaults a good suggestion.

**eumail.** Thunderbird for Android with a thin layer (`eumail/CLAUDE.md`).
The message list is a list in time; a message is a canvas; the folder
drawer's order is the account's. Nothing separable that is ours. Do not.

**eutime.** Stopwatches and timers are already the shared grid (`ClockGrid`,
arranged, pages, undo). **The Clock tab** — the clock face, the world
clocks, the day strip, the next alarm — is a fixed layout of separable
parts, and exactly the kind of screen people want their own way (world
clocks first for one, a big face only for another). The **Alarms list** is
one list in time with the day strip: its order is its meaning, do not. Its
**data page** is ui-core's, as eumeter's. Gain: real, and visible daily.
Cost: small (parts are separate composables in `shared/ClockTab.kt`,
`Clocks.kt`; the face has a fixed size, the lists take content rows, as
euweather's page does). Another agent is in eutime today; nothing was touched.

**eusafe.** The vault is a list of logins, codes and notes: search and sort
are how it is used, and a security app's screens should be where the hand
expects them every time. Its **home** (the vault, the sealed backups,
protection status) is separable sections, but the order is a priority — is
it safe, then what is in it. Gain: little; risk: a moved "Lock" or backup
warning. Do not arrange; the person's own order of ENTRIES (favourites
first) is a list matter (FAMILY_UI §12).

**euoffice.** Collabora with a thin layer (`euoffice/CLAUDE.md`). The
document, sheet and slide are canvases; the toolbars are Collabora's, with
its own customisation. The **start screen** (recent documents, templates,
places) would be the only candidate and is not built as ours yet. Do not,
for now; when the layer gets a start screen, build it as tiles from the
first day.

## 3. Where it must not be done

- A **canvas**: a document, a sheet, a slide, a PDF page, a picture, a web
  page, a note being written, a conversation.
- A **map**.
- A **list whose order is its meaning**: an inbox, a log in time, alarms by
  when they ring, search results, a sorted folder. (An order the person
  chooses is the family's drag list, `EuDragColumn` — not tiles.)
- A **form or a procedure**: an editor's fields, a first run, a pairing, a
  recovery; Explore's question.
- **Settings pages** and **security status**: found by habit, in one place.
- Anything of **Firefox's, Thunderbird's or Collabora's** own: we layer, we
  do not fork.

## 4. Recommended order

1. **Live with euweather's place page on the phone.** The two questions of
   §1 are answered (content rows: built; arranging stays a plan of named
   tiles), and everything after reuses that.
2. **eutime's Clock tab** — small, seen every day, the parts are ready.
3. **eumeter's metric data page** — the largest gain, on shared code for
   both devices; needs the decision of where a per-type arrangement is kept.
4. **euweather's Climate and model-record screens** — the same adapter again.
5. **euview's start screen** — modest gain.
6. Not planned: eusync, euhome, eumaps, eufiles (done), eumessages (done),
   eubrowser, eumail, eusafe, euoffice (until it has a start screen of ours).
