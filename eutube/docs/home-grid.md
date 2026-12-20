# eutube: the home grid (built on the phone as tiles, on the TV as rows; see the end)

Jim, 2026-12-04: "using a customizable home grid for like recommended,
followed creators, so on so forth would be awesome to bring into theme.
customizable grids belong everywhere really … its all tiles you can then
store anywhere." The principle is docs/GRID_PRINCIPLE.md: a screen made of
separable parts is a **suggested arrangement of tiles**; out of the box it
looks as designed, and the person may move a part, resize it, take it off,
put it back, and return to the suggestion.

## What SmartTube's home is today (32.87)

A leanback "browse" screen: a **side list of sections** on the left, and the
chosen section's content on the right.

| What | Class (module) |
|---|---|
| The screen | `tv/ui/browse/BrowseActivity`, `BrowseFragment` (extends leanback `BrowseSupportFragment`) (smarttubetv) |
| The logic behind it | `common/app/presenters/BrowsePresenter` (common): the section table (`initSectionMapping`: Home, Shorts, Trending, Kids, Sports, Live, My videos, Gaming, News, Music, Channels, Subscriptions, History, Blocked channels, Playlists, Notifications, Queue, Settings), where each section's content comes from (`initRowAndGridMapping`: `ContentService.getHomeObserve()`, `getSubscriptionsObserve()`, `getSubscribedChannelsBy…Observe()`, `getHistoryObserve()`, `getPlaylistRowsObserve()` …), pinned items |
| A section | `common/app/models/data/BrowseSection` (id, title, type: `TYPE_ROW`, `TYPE_GRID`, `TYPE_SHORTS_GRID`, `TYPE_MULTI_GRID`, `TYPE_SETTINGS_GRID`, `TYPE_ERROR`) |
| Which sections, in what order, pinned channels/playlists | `common/app/presenters/service/SidebarService` (`enableSection`, `moveSectionUp/Down`, `renameSection`, `addPinnedItem`, `getBootSectionId`); stored in SmartTube's profile prefs |
| Section → fragment | `tv/ui/browse/BrowseSectionFragmentFactory` |
| Rows of videos (Home: one row per recommended shelf) | `tv/ui/browse/video/VideoRowsFragment` → `MultipleRowsFragment` (leanback `RowsSupportFragment`, a `ListRow` per `VideoGroup`, `tv/adapter/VideoGroupObjectAdapter`, `tv/presenter/CustomListRowPresenter`) |
| A grid of videos (Subscriptions, History) | `tv/ui/browse/video/VideoGridFragment` (`GridFragmentHelper` sizes it), `ShortsGridFragment`, `MultiVideoGridFragment` (Channels: creators left, their uploads right) |
| A card | `tv/presenter/VideoCardPresenter`, `ChannelCardPresenter`, `ShortsCardPresenter`, `SettingsCardPresenter` |
| The data | `common/app/models/data/Video`, `VideoGroup`; fetched by MediaServiceCore (`youtubeapi`), untouched by us |
| The contract between logic and screen | `common/app/views/BrowseView` |

So SmartTube already lets the person **choose, order, rename and pin
sections** (Settings › User interface, and long-press on a section). What it
has no notion of is one page showing several sources at chosen sizes.

## The suggested shape

- **Tiles = sources**, not videos: Recommended (Home's shelves, each shelf
  could be its own tile), Subscriptions (newest from followed creators),
  Followed creators (the faces), one creator, one playlist, History /
  Continue watching, Queue, Search, Now playing. A pinned channel or
  playlist (SmartTube's `SidebarService.getPinnedItems`) is already "a tile
  the person chose"; the grid should read and write the same list rather
  than keep a second one.
- **The suggested arrangement** must look like SmartTube's home does now
  (the principle: out of the box nothing has moved), with the arrangement
  the person's to change from there.
- **A new section type beside theirs**, not a replacement: a file of ours
  (`layer/…/EutubeHomeGridFragment.java`) and a few lines of theirs pointing
  at it (one more `BrowseSection.TYPE_…`, one `case` in
  `BrowseSectionFragmentFactory`, one entry in `BrowsePresenter`'s mapping).
  SmartTube's own Home stays as a section, and one flag in `apply.py` lays
  everything but the grid (eubrowser's `EUBROWSER_HOME_GRID=0` model).
- **Reuse their loading**: each tile asks `BrowsePresenter`/`ContentService`
  for the same `VideoGroup`s the sections use and draws them with their card
  presenters, so playback, long-press menus and continuation keep working.
- **Arranging with a remote**: eumeter's edit mode is touch (drag, corner
  resize). On a TV it has to be D-pad: pick a tile, move it with the arrows,
  resize with a held key, OK to drop. This is the part with no precedent in
  the family and needs Jim's eye before it is built.
- **Tiles that live elsewhere** (a creator on eumeter's home): needs the
  family seam (`eu-seam`, provider `com.eumeter.eutube.family`) on a device
  where both are installed, which is a phone. It waits on the phone/TV
  answer.

## To settle first

1. **Phone, TV or both.** The grid on a TV (leanback, D-pad) and on a phone
   (touch, which SmartTube does not support at all) are two different
   builds. Everything above assumes TV, because that is what SmartTube is.
2. Whether the family's grid code can be used at all: it is Compose
   (`ui-core` `grid/`), SmartTube is Java views on a patched leanback 1.0.0
   with `minSdk` 21 in this flavour. Hosting a Compose view inside their
   fragment is possible in principle; its cost in APK size and in D-pad
   focus handling has to be measured before choosing between that and a
   plain leanback grid drawn to the family's look.
3. What "followed creators" should show: faces only, or each with its
   newest upload.

## Built on the phone (round 4, 2026-12-04): home is arrangeable

Decided by the lead session from jim's words of 2026-12-04; the lead's defaults, his to change.

The phone's home is a strip of places (YouTube's sections, then the
person's sources) over the open place's content. Since round 4 the strip
is the person's (`core/Arrangement.kt`, `ui/PhoneArrangeActivity`):

- **YouTube's sections and the person's sources are equal places.** Any
  can be moved earlier or later, put first, hidden, shown again.
- **Rows or a grid, per place**: *As it comes* (what the section sends),
  *Rows* (shelves), *Grid* (every card in one grid).
- **It starts exactly as before**: with nothing stored, the order is
  SmartTube's sections then the sources in the order they were added,
  nothing hidden, every shape "as it comes". A new source or a section
  SmartTube adds later takes its place at the end of its kind.
- **"Arrange tiles"** is a chip at the end of the strip and a long press on any
  place; Your sources has the button too.
- **"Back to the suggested arrangement"** is on the Arrange screen whenever
  the arrangement is not the suggested one; the Undo chip takes it back.
- Kept in our preferences (`home.arrangement`), and in our settings file
  (sources.md §7).

`ArrangementTest` (14): the suggested order, moving, putting first, hiding
(the last shown place can be hidden; home then says so and offers Arrange),
shapes, a source added or removed later, reset and its undo, a damaged
store, the file there and back.

**What this is not yet**: it is a list with buttons, not tiles dragged on
home itself, and the parts of a place (its shelves) cannot be moved or
resized. That is the grid proper, above; it waits on the same question
(the family's Compose grid inside SmartTube's build, or a plain grid to the
family's look). The TV face is not arrangeable by us at all yet.

## Round 5 (2026-12-04): arranging on home itself, as tiles (built on the phone)

Asked by the lead session: "a list with buttons is not it".

Holding any place in home's strip (or the Arrange tiles chip) turns home into a
**board of tiles**, one per place, hidden ones included and dimmed
(`ui/ArrangeBoard`). A tile held is picked up and **dragged to its
place**; the others step aside as it moves; near the top or bottom the
board scrolls under it; let go, it is kept; a touch taken away, or Back
while a tile is held, puts everything back. On each tile: *Put first*,
*Hide / Show*, and one chip that says how the place is drawn and goes to
the next way when tapped (As it comes → Rows → Grid). Above: *Done*,
*Back to the suggested arrangement* (only when it is not), and *As a
list*. Since 2026-12-20 every change, not only going back to the suggested
arrangement, is taken back by the family's chip (`ui/UndoChip`): a pill at
the bottom for about ten seconds, also after *Done*; a tap again takes back
the change before that; swiped, it goes. Not in an APK yet.

**The list screen stays** (`PhoneArrangeActivity`, "As a list" on the
board and the button in Your sources): the same things by buttons alone,
for a keyboard, a switch or a screen reader. Dragging is not the only way
to do anything.

The rules are pure and tested (`core/Tiles.kt`, `TilesTest` 9): where
tiles sit in a grid of as many columns as fit, which place a point is over
(gaps, past the edges, the empty cell after the last tile), the others
stepping aside, a drop where it began keeping nothing, a drag called off,
how fast an edge scrolls, and a dropped tile kept in the arrangement with
hidden places counted. The view lays tiles where the rules say and is
compiled only: **the feel of the drag has never been seen**.

Still not this: the tiles are home's *places*. The parts inside a place
(its shelves, its cards) are not tiles yet, and nothing is resized. The
TV face is untouched.

## Built 2026-12-16: the phone's home as tiles of content

The phone's home opens on **Home**: Recommended, the newest from people you
follow, the people themselves (faces, those with something new first), History
and the person's own sources, all on one screen as tiles at three sizes (small,
wide, large). Each tile shows the first of what its place holds and opens the
place; Back returns to the tiles. Arranging (hold a tile, or the Arrange chip)
moves them, changes their size, hides them and puts them back, on the same board
as before. Rules: `core/Together.kt` (`TogetherTest`), view:
`ui/TogetherView.kt`; sizes are kept with the arrangement (`core/Arrangement.kt`).
YouTube's own home is the place called Recommended. Signed out, what only an
account fills is not drawn empty: one line says so once and offers to sign in.

## Built 2026-12-16: the TV's home as rows the person chooses

SmartTube's Home is rows moved through with the arrows, so the parts are rows:
Recommended, New from people you follow, People you follow, History, Playlists
(off at first) and More from YouTube. **What Home shows** (hold Home in the side
list, or Settings, User interface) puts each first, second and so on, or takes it
off; "Back to the suggested rows" returns to the beginning. Every row is the same
group its section shows, so playing, holding and going on work as there. Signed
out, Home is SmartTube's as it was. Rules: `layer/common/.../tv/HomeRows.kt`
(`HomeRowsTest`); loading and the choice: `TvHome.kt`. Rows have no size of their
own on the TV; SmartTube's card size (User interface) changes them all.
