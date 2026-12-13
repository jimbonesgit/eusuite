# eumeter: tile colour as separate channels

Status: **built 2026-12-04, the composer 2026-12-05, compound tiles, the
home-screen widget's bar and metrics on no tile 2026-12-06, notes on no tile
and the widget's compound face 2026-12-07** (section 7 says
what is built and what is next; compiled and unit-tested, never on a device). It takes over from the
"Noted for later" section at the end of `docs/SATURATION_SPEC.md`
(2026-09-23), which first recorded fill and saturation as two channels.

## What Jim asked for (2026-12-04)

> "colour improvements- outline is sleek, goal buillder, proportional fill in
> bar chart and saturation are two axes. defaults as they are now is good, but
> we want to enable both saturation and/or fill as separate components one can
> choose for any metric, according to any criteria. drag and droppable logic
> interface, things shown in sensible not overwhelming navigable orders, in
> arrangement analogous to what users familiar with like cabinets drawers etc,
> searchable and list view sortable of course. we basically just want to be
> aware of all the axes, the ingredients, and enable users in a visually
> pleasing thematically consistent low barrier for entry way compose any
> personally desirable combination they maywant."

In short: a tile has several ways of showing something (channels), and
several things worth showing (ingredients). Today one ingredient is wired to
one channel. The person should be able to wire any ingredient to any channel,
per metric, and a tile that is never touched stays exactly as it is today.

## 1. Where things stand

- **One channel, one ingredient.** Every metric tile draws
  `lerp(incompleteColor, completeColor, goalSaturation)`. `goalSaturation` is
  the goal's progress from 0 to 1 (`GoalResult.saturation`), computed by the
  shared `PanelValueEngine` and passed as `metricSaturation` to the content
  composables in `ui-core/.../panel/` (Boolean, Numeric, String,
  MultipleChoice). A metric with no goal draws its complete colour as its
  identity.
- **Two colour slots per metric**, complete and incomplete
  (`ColorUtils.kt`), chosen by the person.
- **The dim state** (goal met over its window, nothing logged this period)
  is a fixed 0.85 baked into the saturation.
- **Compounds** show `compoundSaturation` on the face and an arc per slot.
- **The goal logic is complete, its builder is not.** `GoalExpr` and its
  evaluator are implemented on both platforms (`GOAL_LOGIC_SPEC.md` Parts
  1–9). The GoalBuilder that would let a person compose one without JSON
  (`GOALBUILDER_SPEC.md`, `GOAL_LOGIC_SPEC.md` Part 10) is specified and not
  built.
- **Fill does not exist** in code. It exists as the September mockup: the
  tile's own body painted hard-edged from the left to a fraction, the rest in
  the plain tile colour, label and value on top.

## 2. The channels (how a tile can show something)

Each channel takes a number from 0 to 1 and draws it.

| Channel | What it draws | Today |
|---|---|---|
| **Saturation** | The whole tile's colour, between the incomplete and complete slots | Follows goal progress, as ever |
| **Fill** | The tile body painted from one edge to a fraction; the tile is the bar, no bar widget | Off |

Rules that hold whatever is chosen:

- Fill is a property of the tile body, not an overlay: same corner radius,
  same padding, text where it always is.
- A channel that is off costs nothing and shows nothing. Never a label for an
  absence.
- Text on the tile must stay readable at every combination; the engine picks
  the text colour from what is actually behind it, as it does today.
- Channels are independent. Saturation alone is today. Fill alone is a flat
  tile with a bar. Both is the pairing Jim described in September.

There is no outline channel: "outline is sleek" in Jim's note meant that the
plan and mockups lean sleek, nothing more.

**Nothing is special-cased by type** (Jim, 2026-12-04: "anything should, we
want to give the users freedom to compose all the ingredients in any way that
they might like. period."). Every ingredient may drive either channel on any
kind of metric, yes/no tiles included. Where there is a choice, such as which
edge a fill grows from, it is the person's.

## 3. The ingredients (what a channel can follow)

Each ingredient is a number from 0 to 1 that the engine can already compute
or nearly can.

**About the goal**
- Goal progress (today's saturation).
- Goal met or not (0 or 1, no in-between).
- Any goal expression: an AND/OR tree over the conditions in `GoalExpr`
  (count, sum, average, latest value, days out of a week, with exclusions).
  AND is the weakest part, OR the strongest, as now.
- For a compound: one member's progress, or the whole tile's.

**About time**
- How much of the period has passed (or is left).
- How long since the last entry, against a span the person sets (freshness;
  fades as the reading goes stale).

**About the value**
- The latest value on a scale from a low to a high the person sets.
- This period's total or count against a target, without calling it a goal.

**About activity**
- Logged this period or not.

**Fixed**
- Always full, or off.

An ingredient can be turned round (full becomes empty) so that "time left"
and "time passed" are one item with a switch, not two.

The dim state stays a rule of the goal-progress ingredient, not a channel of
its own.

## 4. Defaults

Nothing changes for any existing tile, and **new metrics start exactly as they
do now** (Jim, 2026-12-04: "all of this development is only for users who go
into it, to users who dont care their experience and use will be entirely
unchanged"). A metric with no channel setting draws exactly what it draws
today: saturation follows goal progress, fill is off. A tile put back to plain
has the setting removed from its config, not stored as "default".

## 5. How the person composes it

Plain case plain, depth behind one step (`feedback_sleek_until_asked`):

1. **In the metric's settings**, the colour section gains one line per
   channel: Saturation and Fill, each a switch with what it follows
   written beside it ("Goal progress"). Turning Fill on with no further
   thought gives fill = goal progress. This is the whole feature for most
   people.
2. **Tapping what a channel follows** opens the composer, which is the
   GoalBuilder grown by one idea: the tree being built can be sent to a
   channel, not only to "the goal".

The composer:

- **A live tile at the top**, the real tile with the person's real data,
  redrawn as they work. Under it, the channels as drop targets.
- **A shelf of ingredients below**, arranged the way cabinets and drawers
  are: closed groups (Goal, Time, Value, Activity) that open to their items,
  with search across all of them, and a list view that can be sorted. Same
  folded-groups component as every other chooser in the family, not a new
  one.
- **Drag an ingredient onto a channel** to wire it. Drag one onto another to
  combine them, which asks "all of" or "any of" and makes a group. Drag out
  to remove. Every drag has a tap equivalent (tap the ingredient, tap the
  channel) so it works with one thumb and with a keyboard on the desktop.
- **One plain sentence** under the tile says what it now means: "Fill: steps
  toward 10 000. Colour: fades over 6 hours since the last entry."
- **Suggested pairings** at the top of the shelf for the common wants
  ("Progress as fill, freshness as colour"), since a familiar starting
  arrangement that can be changed is the family rule
  (`docs/GRID_PRINCIPLE.md`).

Phone and desktop draw the same composer from `:ui-core`.

## 6. Where it would be stored and computed

- **Stored** in the metric's config JSON under one new key (working name
  `tileChannels`), holding per channel what it follows; absent means today's
  behaviour. A compound's goes in its display config beside `panelGoalExpr`.
  Config already syncs with the metric row, so no table or schema change.
- **Computed** in `PanelValueEngine` beside `metricSaturation`: one more map
  per channel in `PanelWithContent`. The phone still has its own
  `ObservePanelsWithLatestEntriesUseCase` and a second `GoalExprEvaluator`
  under `app/.../domain/usecase/`; whichever of those is still live must give
  the same numbers, or be retired in favour of the shared one first.
- **Drawn** in the four content composables and `CompoundFrontFace`, which
  today take `goalSaturation` and would take the channel values instead.
  Widgets on the Android home screen (`PanelWidget`, `eu-widget-kit`
  `ToneMath`) follow.
- The time ingredients change without any entry being written, so tiles that
  use them need a redraw on a slow clock (once a minute is plenty), only
  while such a tile is on screen.

## 7. What is built, and what is next

**Built 2026-12-04** (compiled and unit-tested; not yet seen running on a
phone or the desktop):

- `ui-core/.../model/TileChannels.kt`: the channels, the ingredients and
  their evaluation, one definition for both platforms. Stored under
  `tileChannels` in the metric's config. Ingredients: goal progress, goal
  reached, a goal expression of its own, time passed this period, freshness
  over a span of hours, the latest value on a scale, the period's total or
  number of entries toward a number, logged this period, always full; and
  putting them together: all of (weakest), any of (strongest), average,
  multiplied, and any of them turned round. Any depth.
- Both engines call it last (`PanelValueEngine`, and the phone's
  `ObservePanelsWithLatestEntriesUseCase`), only for metrics that have the
  key. A compound's own saturation and a panel goal still use the goal's
  numbers, so a look chosen for one tile never changes whether another counts
  as done.
- `ui-core/.../panel/TileSurface.kt`: the tile body. With no fill it is the
  Surface every tile drew before. With a fill, the tile's colour is painted
  hard-edged from the chosen edge (left, right, bottom, top) to the fraction
  and the rest takes the plain (incomplete) colour. Used by the yes/no,
  number, text, multiple-choice, survey, duration and to-do tiles.
- `ui-core/.../panel/TileLookEditor.kt`, shown in the metric's settings on the
  phone and the desktop under the colours: **Colour | Bar | Both**, and behind
  **More**: what each channel follows (the shelf of ingredients in closed
  groups, with search and a sortable list), each ingredient's own numbers,
  "turned round", adding further ingredients and how they are put together,
  and which way the bar grows. A small tile with a "Try it" slider shows the
  look.
- Tests: `ui-core/src/test/.../TileChannelsTest.kt`. Pictures of the real
  tiles and of the settings section, drawn off-screen:
  `scripts/gb :desktop:test --tests '*TileFillPreviewTest*'` writes
  `desktop/build/icon-preview/tile-fill.png` and `tile-look-editor.png`.

**Added later the same day** (compiled and unit-tested; not yet seen running):

- **Another tile as an ingredient** (`TileSource.Of`): a channel may follow
  anything about another metric (its goal, its freshness, its count…), alone
  or put together with others. The other metric is named by its uid, so the
  setting means the same on every device. Both engines apply looks in a second
  pass (`applyTileLooks`) once every goal is known. The shelf gains a group
  "Another tile", listing the tiles of the home being shown in place order
  (home, then page, row, column), searchable. (A metric that is on no
  tile: added 2026-12-06, below.)
- **The information tile** (Jim: "a tile type thats like placeholder and
  just informative"): `WidgetKind.INFO`, a WIDGET metric, so it records
  nothing, never appears in the log or reports, and a tap does nothing. Its
  face is its name over the tile body (`ui-core/.../panel/InfoTile.kt`), and
  its colour and bar are the same two channels, set in its tile settings with
  the same editor, plus "Show the figure" (the level as a percentage). Added
  from + › More › "An information tile" on the phone and the desktop. It was
  made a widget kind, not a new metric type, because a build from before today
  reads an unknown widget kind and leaves it alone, where an unknown metric
  type would not be safe.
- The GoalBuilder and Manage goals: see `GOALBUILDER_SPEC.md` for their state.

- **A goal of its own** as an ingredient: on the shelf under Goal, in a
  metric's settings; it opens the goal builder and keeps the result on that
  channel only (the metric's own goal is untouched).
- The desktop redraws once a minute while some tile's look follows the clock
  alone (time left, freshness); with no such tile nothing ticks.

**The composer, 2026-12-05** (compiled, unit-tested, drawn off-screen and its
carrying driven by real pointer events with a mouse and with a finger; not
yet seen running on a phone or the desktop):

- Opened from a metric's settings (and an information tile's): Tile look ›
  More › **Open the composer**. The lines under More stay as they were; the
  composer is the same choices on one board. Nothing is changed until Done;
  Undo steps back; Cancel leaves the tile as it was.
- **The tile at the top with the person's own entries**: its name, its latest
  value, and the colour and bar the look on the board would give right now
  (`TileLive`, from the engine's last pass, so "goal progress" is the number
  the home shows). It is the tile's body, not each kind of tile's own face.
  A metric not saved yet has no entries: the tile then shows the look on a
  "Try it" slider. Beside it, the look in words, which can be copied.
- **Two channels, Colour and Bar**, each a place to let go on, with its
  switch, where it stands now ("Now at 68%"), and for the bar which way it
  grows. What a channel follows is cards: one ingredient is a card, several
  put together are a card that holds cards, **to any depth**. Every card has
  a thin line showing where it stands now.
- **Carrying** (by the grip): from the shelf onto a channel (it follows that
  and nothing else), onto a card (the composer asks how the two are put
  together: all of, any of, their average, multiplied), or between the cards
  of a group; a card the same way, to the other channel too; a card carried
  off both channels is taken away, and the last one of a channel switches the
  channel off.
- **Every carry has a tap**: tap an ingredient and it is held (a line at the
  foot offers Colour, Bar, Put back); tap a channel's "Put it here" or a card
  to join it. Each card's row changes it, turns it round or removes it; a
  group's word ("All of") is tapped to put its cards together another way.
- **The shelf**: suggested looks first and open ("Progress as the bar,
  freshness as the colour"…), then Goal, Time, Value, Activity, Fixed,
  Another tile as closed groups; search; a list that sorts in order or by
  name (the family's own view and sort controls).
- Code: `ui-core/.../model/TileTree.kt` (every operation and where a carry
  lands, pure), `ui-core/.../panel/TileComposer.kt` (the screen),
  `TileLive`/`tileLiveOf` in `TileChannels.kt`. Tests: `TileTreeTest`
  (`:ui-core`), `TileComposerPreviewTest` (`:desktop`), which writes
  `desktop/build/icon-preview/tile-composer-*.png`.

**Added 2026-12-06** (compiled and unit-tested, the screens drawn off-screen;
never on a device):

- **A compound tile's own look.** Its tile settings (phone and desktop) gain
  the same "Tile look" section under "Partial illumination", with the same
  composer (`CompoundTileLookEditor` in `TileLookEditor.kt`). The look is
  kept under `tileChannels` in the tile's displayConfig, beside its built
  goal; put back to plain, the key is removed. An untouched compound tile
  takes none of this and is drawn exactly as before (unlit, its colour, or
  the 30% step). With a look: the colour lies between unlit and the tile's
  own colour, and the bar is painted on the tile's body (front page and the
  sliding pages' body), the tiles inside keeping their own looks.
  What the ingredients mean on a compound tile: goal progress and goal
  reached are the tile's own goal (its built goal if it has one, else its
  rule); logged this period is the tile's own; freshness, value, total and
  entries are read over the entries of everything it holds, in the period of
  the tile's own config; one member's progress is "of another tile". The
  look never changes whether the tile, or anything in it, counts as done.
  Code: `tilePanelLook`, `tilePanelLiveOf` in `TileChannels.kt`;
  `PanelWithContent.tileLook`; `CompoundTileSurface` in `TileSurface.kt`.
- **The Android home-screen widget** (`PanelWidget`, and `MetricWidget`
  through the same cell). A cell already took its colour from the look; it
  now paints the bar too, from the chosen edge, with the same rest colour as
  the tile in the app. Glance cannot paint a rectangle to a fraction, so the
  body is a one-line picture stretched over the cell (`tileFillStrip`). A
  cell with no bar is drawn by the code it always was. The widget shows a
  compound tile as its metrics' cells under its name (its own look came to
  the widget's body on 2026-12-07, below). A look that follows the clock alone moves on the
  widget only when the widget is next refreshed.
- **Following a metric that is on no tile.** "Of another tile" now reaches
  any metric of the record. The shelf (settings and composer) lists the
  tiles first, in place order, under "Another tile", then a closed group
  "Not on a tile" in the record's own order (never by name unless the list
  is sorted so); search covers both. Archived metrics and tiles that record
  nothing are not offered (standing notes are, since 2026-12-07, below). Such a metric is judged as a
  tile of its own would be, by the same engine, and only when a look reads
  it (`TileOthers`; the phone loads the record's metrics only when some
  look follows one that is on no tile).
- **In the composer, "A goal of its own" is carried from the shelf** like
  any ingredient: where it is let go the goal builder opens, and what is
  built lands there (onto a card, the composer then asks how the two are put
  together). Tapping it works as before.
- Fixed on the way: what the look editor offers ("Another tile") was
  replaced by whichever engine pass ran last, so opening Manage goals on the
  phone, or the metrics list on the desktop, changed it. Only the home's own
  pass sets it now (`enrichPanels(publishChoices = …)`).
- Tests: `TileCompoundAndOffTileTest` (`:ui-core`);
  `TileFillPreviewTest.compoundTiles` (writes
  `desktop/build/icon-preview/compound-tile-look.png`) and two more cases in
  `TileComposerPreviewTest` (`tile-composer-not-on-a-tile.png`,
  `tile-composer-goal-carried.png`).

**Added 2026-12-07** (Jim: build ahead on best reasoning, then be
corrected; compiled and unit-tested, never on a device):

- **T2, standing notes under "Not on a tile": built.** The group now lists
  the record's standing notes and to-do lists too, AFTER the metrics, each
  run in the record's own order, so a vault of notes never buries the
  metrics; the group stays closed until opened and its search finds either.
  A note's row says "Note" (a to-do list "To-do list"). What a channel can
  read of a note is what its saved versions give: how lately it was edited
  (freshness), whether it was edited this period, how many versions this
  period, and a goal if it has one. So a picked NOTE starts on freshness,
  full at an edit and empty after 24 hours (`NOTE_FRESH_HOURS`,
  `tileChoiceFirst`), where a metric starts on its goal; a to-do list starts
  on its goal, which is its progress. A note already on a tile starts the
  same way when picked under "Another tile". Everything is changed after
  choosing, as before. **Left out on purpose: a note's length.** The home's
  engine reads entries without their text (the light feed, so that a note's
  every version is not loaded on each write), so length cannot be read
  there, and no ingredient was invented for it.
  Code: `tileChoicesOf`, `TileChoice.what` / `.first` in `TileChannels.kt`;
  `otherDetail` in `TileLookEditor.kt`. Tests in `TileCompoundAndOffTileTest`.
- **T4, the home-screen widget shows a compound tile's own look: built.**
  When a compound tile has a look of its own, the widget's body is the
  tile's body as the app draws it: its colour between unlit and the tile's
  own colour, and its bar from the chosen edge with the unlit rest (the same
  one-line picture stretched over the body that a cell's bar uses). The name
  and "+N" are written in the tone that reads on that colour; the cells sit
  on the body and keep their own looks, as the tiles inside do in the app.
  A compound tile with no look of its own keeps the dark body the widget
  always had, so no existing widget changes. One rule for both surfaces:
  `compoundFace` / `compoundPlainColor` in `TileSurface.kt` (the tile's two
  copies of the plain rule now call it), `widgetCompoundFace` in
  `PanelWidget.kt`. Test: `CompoundFaceTest`. Within what the widget can
  draw: no animation, corners clipped only where the launcher clips them
  (Android 12 and later), and it moves when the widget is next refreshed.

**Not built yet:**

1. "A goal of its own" on an information tile, and on a compound tile's look
   (an information tile has no metric of its own to judge; a compound tile's
   own goal is built in its settings and followed as "goal progress").
2. Following a compound tile as a whole from another tile (a look can follow
   any metric, not yet a tile's own goal).
3. In the composer: the tile at the top as each kind of tile's own face (a
   compound's is shown as a plain body with its two colours); a card inside
   "of another tile" is changed in its row, not carried.
4. The home-screen widget has no slow redraw for looks that follow the clock.

## 8. Settled by Jim (2026-12-04)

- "Outline" was not a feature.
- New metrics start as today; all of this is opt-in.
- Fill direction: the person chooses (built: four edges).
- Every pairing counts on every kind of tile; none is to be asked about.
