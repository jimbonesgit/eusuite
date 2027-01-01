# eubrowser — improvements over plain Firefox

Researched 2026-11-13 (Betterfox, arkenfox, Mozilla's policy docs, Firefox's
own source, Hacker News, Play-review analysis, Mozilla Connect recaps).
The rule (Jim): improve **without changing base behaviour** — invisible
fixes go in by default; anything a person would notice is Jim's call.

Status key: **APPLIED** (in `desktop/layer/eubrowser.cfg`), **ASK** (waiting
on Jim), **NO** (researched and rejected).

Limits of the research: Mozilla Connect and Reddit could not be read
directly, so "how common" is a judgment, not a count. Names marked (unverified)
were not checked against Firefox 160's source.

## Applied (desktop) — invisible, all still changeable by the person

| What goes away | Status |
|---|---|
| Usage data, health reports, pings to Mozilla | APPLIED |
| Studies (experiments run on a sample of people) | APPLIED |
| Automatic crash-report sending | APPLIED |
| Paid shortcuts and paid stories on the new tab page | APPLIED |
| Stories, weather and the picture of the day on Firefox's new tab (Mozilla's content services; Jim, 2026-11-22: "absolutely not"): off by default, also for whoever switches back to Firefox's page | APPLIED 2026-11-22 |
| Paid and ad-network suggestions in the address bar | APPLIED |
| Promotions for Mozilla VPN, Relay, the mobile app, "More from Mozilla", feature/extension recommendations, feedback prompts | APPLIED |
| "Make Firefox your default?" nag; "What's new" page after updates; about:config warning page | APPLIED |
| Nothing first-run in front of a new person (2026-12-02): Mozilla's "Welcome to Firefox" Terms of Use modal, which on a fresh profile stood over the toolbar and took the clicks meant for Back (`termsofuse.bypassNotification` true — on Mozilla's Linux builds the modal is switched on at run time, so `browser.preonboarding.enabled` false alone does not hold it; the bypass is the one Mozilla's own unofficial builds use); Mozilla's in-browser messages — spotlight windows, feature callouts at the toolbar, infobars — local and fetched (the four `browser.newtabpage.activity-stream.asrouter.providers.*` with `"enabled":false`); the Firefox View tour. Firefox's own security warnings, update prompts and permission questions are not messages and are untouched. Seen in a private test desktop: before, the modal over a fresh profile; after, nothing, and Back works | APPLIED 2026-12-02 |

All as changeable defaults (`defaultPref`), never policies: a `policies.json`
with anything in it makes Firefox say "Your browser is being managed by your
organization", which is exactly the kind of surprise to avoid.

## Approved 2026-11-13 and applied (desktop)

Jim: "all of the proposals from last messages sounded good, yes."
APPLIED in `eubrowser.cfg`: staged rollouts off; no first-run tour; Global
Privacy Control; no trending rows; no Add-ons recommendations pane; AI
features off by default with Translation kept; real URL on search pages;
find highlights all; middle-click autoscroll. APPLIED in `carry_over.py`:
a once-only "Make eubrowser your default browser?" after the carry-over.
APPLIED in `layer/chrome/`: the one-colour family theme (accent only; since
2026-11-17 the family's interactive amber `#D4860A` dark / `#8A5500` light,
per `docs/FAMILY_UI.md` — the logo's orange → amber is for the mark only).
Android: usage data, sponsored content and remote switches off (`apply.py`);
the home page's dark ground is the family's warm dark instead of navy
(2026-11-17, colours only, `apply.py` "home ground, dark: …").

SWITCHES, NOT DEFAULTS (Jim, same day: "custom is king, and familiar to
Firefox users is the starting point"):
- **Vertical tabs** — left off; it is Firefox's own switch (Settings, or
  right-click the tab bar).
- **Ad blocker** — never pre-installed; the app icon's menu has "Add an ad
  blocker…", which opens the add-on's own page for a one-click install.
Rule from here on: anything visible or opinionated is a switch or an action
the person takes; only invisible fixes are defaults.

## The options window (built 2026-11-13)

24 switches in `desktop/layer/options.json` ("Quiet new tab" went on
2026-11-22: what it did is now the default), all off until the person turns
them on: look (tabs down the side, compact, scrollbars, bookmarks bar, dark
pages), new tab (Firefox's own, blank), warm reading view, tabs (keep window, next
to current, recent order, restore session, bookmarks in new tab,
double-click close, warn on close), full address, privacy (strict, clean
links, https only, no notification asks), features (AI, ask where to save,
nothing plays by itself, backspace back, quiet translation). Tested: every
switch on, then off, through a real start in a scratch profile. Not tested:
each switch's visible effect, and the window itself on screen.

LINK MENU (Jim, 2026-11-14). Android (`apply.py`, in Firefox's shared
context-menu component): "Open link in new tab" goes there at once; a new
"Open link in background tab" opens it and stays; "Open link in private
tab" unchanged (background). Desktop: switch "A link opened in a new tab
comes to the front" (`browser.tabs.loadInBackground` false); a separate
"background tab" item in the desktop right-click menu needs the extension.

WAITING ON THE SIGNED EXTENSION (a browser extension of ours, signed free
by Mozilla under Jim's add-on developer account — release Firefox loads
nothing unsigned): per-site "always open privately", articles opening
straight into reading view, send page/selection to a eumeter note, time on
each site. None of these can be done with settings alone.

More switch ideas, not built: reopen closed tabs after restart, per-site
zoom memory off, picture-in-picture button on every video, search box
separate from the address bar, tab unloading when memory is short,
smooth-scroll off, new-tab shortcuts rows.

The tables below are the original candidate lists, kept for the names.


**Warm reading view: links in the family accent (2026-11-17).** Unvisited
links were logo amber (`#fbb82e`), which the family look keeps for the mark
only; they are now the accent `#d4860a`, and visited links (which had that
colour) the muted text colour `#9a8878`. The view is always the dark ground
(`#14110e`), so the dark accent is the one used; the light accent `#8a5500`
stays as the selection colour. A switch may now list its earlier values
under `"was"` in `options.json`, and the options window reads those as ON
too (`is_on` in `eubrowser_options.py`): someone who had the switch on
still sees it on and keeps the old colours until it is turned off and on
again — nothing is rewritten for them. Checked by hand against `is_on`
(new values, old values, a mix, none); not through a real start.

## Dark by default (Jim, 2026-11-23)

"defaults for everything always is in the dark mode style"; light is a
choice (docs/FAMILY_UI.md §19).

- **Desktop** (`layer/eubrowser.cfg`, last block): on a profile whose theme
  was never chosen (`extensions.activeThemeID` unset or
  `default-theme@mozilla.org`), Firefox's built-in **Dark** theme
  (`firefox-compact-dark@mozilla.org`) is enabled once, at
  `final-ui-startup`, through the AddonManager; `eubrowser.theme.darkDefault`
  marks it done. Any other active theme is left alone; Add-ons › Themes
  changes it back in one click. A carry-over from Firefox replaces prefs.js,
  so the person's own Firefox theme then decides.
- **Android** (`apply.py`, "dark by default (first run)"): Fenix's first run
  writes Dark (`shouldUseDarkTheme`) instead of Follow device theme / Light.
  Installs that already ran keep what was written.
- **Web pages are not restyled.** No forced colours
  (`browser.display.document_color_use` untouched), no inversion, and
  `layout.css.prefers-color-scheme.content-override` left at its default
  (follow the browser's theme). Like any browser in a dark theme, Firefox
  tells sites so, and a site with a dark version of its own may show it —
  the site's design. Settings › Website appearance still picks Light for
  pages, and the "Ask sites for their dark version" switch keeps its meaning
  for someone who picks a light browser theme. Firefox's chrome cannot be
  dark while pages follow the system without a theme of our own (a theme's
  `content_color_scheme`, i.e. an add-on): not done.
- The new tab (`newtab.css`, `color-scheme: light dark`) follows the theme,
  so it is dark by default too.
- Unbuilt and not run: the cfg block parses (gjs); the Android edit's text
  was checked to occur once in the current Firefox source; no apply.py run,
  no build, nothing seen on a screen.

## Tones follow the day and the seasons (Jim, 2026-11-18)

"day/night and seasonal variation in tones … each app deserves them … keeping
the core palette the same, and still prioritizing user freedom of
customization … not needing internet, just by datetime simple recipes". The
family's recipe is eu-look `EuTide.kt`: only the GROUNDS move (backgrounds and
surface steps), never an accent, a text or a chosen colour; continuous; text
kept at 4.5 : 1 or no lower than it was. On by default, each app's own switch.

- **Desktop**: eubrowser's own documents (chrome, `about:` pages, the new tab),
  `scripts/mozilla/EuTones.sys.mjs` + `eu-look/web/eu-tide.js`; never a web page.
  Switch: pref `eu.tones` and `~/.config/eu/tones/eubrowser`.
- **Phone** (2026-12-18; `apply.py` `tide()`, files in `android/layer/tide/`).
  eubrowser's phone keeps Firefox's own palette (the layer only gave the home
  page its warm dark), so it is Firefox's own grounds that move:
  - Compose screens (the toolbar, the home page, the tabs tray, the menus, the
    sheets, most of Settings' newer screens): one line in `FirefoxTheme.kt`
    hands its content to `EubrowserTideOver` (`EubrowserTideTheme.kt`), which
    reads back the scheme Firefox just laid (Material's grounds and Acorn's
    own three: `surfaceDimVariant`, `surfaceContainerSelected`,
    `sheetOutline`), moves them by `EubrowserTide.kt` and lays them again
    through AcornTheme. `EubrowserTide.kt` is eu-look's `EuTide` word for word
    but its name. The clock is read every 5 minutes; a new scheme only when
    one of the tide's 32 steps is crossed.
  - View screens (Settings' preference pages, the older dialogs): one line in
    `ThemeManager.setActivityTheme` lays one of 90 overlays
    (`eubrowser_tide_styles.xml`, `EubrowserTideStyles.kt`, made from EuTide
    itself by `tests/tide_test.sh --write` from Firefox's palette as
    `tests/tide_palette.py` reads it) over the activity's theme. Coarser
    steps (the day in 9, the year in 5), and they change when the activity is
    made again (a new start, a theme change, the switch).
  - The window's ground behind the home page (Firefox sets it outside any
    theme: its surface, or the home's gradient, the family's warm dark in the
    dark theme): one line in `HomepageEdgeToEdgeFeature.setBackground` hands
    it to `EubrowserTones.window`, which sets the same colours moved.
  - **Never moved**: web pages (their own colours, always), a private tab's
    violet, the OLED theme, a wallpaper the person chose, the tab strip's
    tabs on a tablet's home (fixed colours), the launcher icon.
  - **The switch**: Settings › Customize › "Tones follow the day and
    seasons", last under the themes, on by default; kept like eu-seam's
    TonesPref (prefs `eu-tones`, key `follow`). eumeter's "Apply to all
    family apps" reaches it through eubrowser's new family door
    (`EubrowserFamilyProvider`, `com.eumeter.eubrowser.family`: `hello` and
    `tones` only, eumeter only), behind the family's signature-level
    FAMILY_SEAM, which the manifest now declares as every family app does
    (granted silently, only to family-signed apps; no access, nothing asked).
  - Tests: `tests/tide_test.sh` (seconds, no build, nothing fetched): the copy
    answers as EuTide at every quarter hour of leap and common years and on
    every ground of Firefox's palettes; grounds lighter at 13:00 than 01:00
    and warmer at night; nothing but grounds changes and the overlays name
    grounds only; the contrast floor all day all year, extra grounds
    included; off gives Firefox's scheme untouched; the overlays in the layer
    are what EuTide makes today. A one-number change to the copy fails it.
    `tide_palette.py` also fails if Firefox's Compose and View palettes drift
    apart. Not seen on a phone.

## eubrowser's own actions in the browser's menus (Jim, 2026-11-21)

"eubrowser options…", "Bring over from Firefox…" and "Add an ad blocker…"
were only on the launcher icon's right-click (`eubrowser.desktop`, where they
stay). Now also inside the browser: the app menu (≡), right under Settings,
and the menu bar's Tools menu (Alt), at its end. `desktop/layer/menu/
EubrowserMenu.sys.mjs`, loaded by `eubrowser.cfg` like the eusafe module —
Firefox's files untouched; the items are added to the app menu's view
(found through Firefox's own `PanelMultiView.getViewNode`, in its template
or in the window) and one window-wide `command` listener acts on our ids.

- **eubrowser options…** runs the launcher's `--options` (the same window).
- **Bring over from Firefox…** can only copy while eubrowser is closed (the
  carry-over refuses a profile in use). From inside it asks "eubrowser will
  close, ask you what to bring over, then open again", starts a small waiter
  (`/bin/sh`, outlives the browser), and quits eubrowser; once the process
  has ended the waiter runs the launcher's `--carry-over`, which asks its own
  question, copies, and starts eubrowser again. If quitting is called off
  (a "close tabs?" question cancelled), the waiter gives up after a minute.
- **Add an ad blocker…** opens the same add-on page as the launcher action,
  in a new tab.

Only in eubrowser's own windows: the launcher exports `EUBROWSER_LAUNCHER`
(itself) and the module adds nothing without it, so eumessages' unseen
instance (`--for-eumessages`) has no such items. Plain English labels, like
the launcher's. Android: nothing to add — there is no options window or
carry-over on Android, and Firefox's own menu already has Extensions.
Checked: the launcher lays the module beside a stand-in engine and passes
`EUBROWSER_LAUNCHER` (not in eumessages mode); the module and `.cfg` parse.
**Not yet seen in a real eubrowser** (no install or launch was made):
Jim, open ≡ and Tools after the next `install.sh`.

## The new tab: the person's own sites and bookmarks, as a grid (Jim, 2026-11-22)

Jim, first: "the eubrowser new tab screen for example can start by looking
almost same as Firefox default but long hold and then you get grid
customisation". Then, asked whether the page built for that should become
the default: "i do not want the mozilla weather and stories s*** absolutely
not, im talking home made eusuite style grid with familiar bookmarks. im not
talking firefox baseline as starting point, im talking about what shows when
that is off which is either frequent sites or pinned sites if pinned. thats
what can easily become custom eu grid." And for the phone: "some balance is
possible. a simple eusuite style grid would be a great thing to have here."

So the new tab is OUR grid of the person's sites (pinned ones at their place,
the most visited in the places left) and their bookmarks, in the family look,
arranged by a long hold, with nothing from Mozilla's content services. The
family's grid is Kotlin/Compose (`eu-look`, `ui-core`) and cannot be linked
into Firefox, so on both devices the layer carries the rule itself.

### Desktop: built, and the default

`eubrowser.newtab.grid` is a default (`defaultPref` true in `eubrowser.cfg`).
The switch is now **"Firefox's own new tab"** (area "New tab": sets it
false) for whoever wants Firefox's page back; **"Blank new tab"** still gives
a blank one (the module stands down when `browser.newtabpage.enabled` is
false; before, it would have won over it). Everything is in
`desktop/layer/newtab/`:

| File | What |
|---|---|
| `EubrowserNewtab.sys.mjs` (+ `…Parent`, `…Child`) | The browser side, loaded by `eubrowser.cfg` like the eusafe module. Points Firefox's own new-tab door (`AboutNewTab.newTabURL`, the one an extension's new tab uses) and the DEFAULT home page at `resource://eubrowser-newtab/newtab.html`. Hands the page its lists, keeps the arrangement, and does what a page cannot: pin / unpin / edit / dismiss a site, open one in a new or a private window, the search hand-off. |
| `newtab.html`, `newtab.css`, `newtab.js` | The page. An ordinary web-content page of its own site (so its own process): it can do nothing a web page cannot, and asks the browser side for everything through one event pair. |
| `grid.mjs` | The rules as plain data and pure functions: the arrangement (12 columns; move / resize / remove / add / suggested / normalise) and where sites go (`pinAt`, `unpinned`, `merged`, `freePlace`), used by the page AND the browser side. |

Opening fast (Jim, 2026-11-23: "slow to load, it loads old version before
layering customization"). Two causes, measured headless on a copy of the
engine: (1) the page drew the SUGGESTED arrangement, empty, at once and
redrew the person's own only when the browser answered; (2) Firefox keeps a
new tab loaded and unseen in each window only for its own page
(`NewTabPagePreloading.enabled` is false once `AboutNewTab.newTabURL` is
overridden), so every new tab of ours loaded from nothing. Now: the page
draws nothing but its ground (set in `newtab.html` itself) until the answer,
which comes in one round with every list fetched at once; the module lets
Firefox's own preloading keep OUR page ready too (still off with
`browser.newtab.preload` false, never for an extension's new tab) and readies
the first one as each window starts. Measured: first paint 46–71 ms after
Ctrl+T, suggested-then-own redraw → 6–15 ms, own arrangement only.
`newtab_browser_test.py` checks the tab was ready before it was opened.

What the person gets:
- **Out of the box**: a search pill, two rows of their sites, their
  bookmarks. Family colours (docs/FAMILY_UI.md §1, light and dark), 12 px
  tiles, tonal buttons, one amber accent. A quiet "Arrange" bottom right. The
  mark and "Recently visited" are tiles that can be added.
- **A site is a tile**: its icon on a rounded square, its name under it (the
  person's own name for a pinned one, else Firefox's short name, "wikipedia").
  A pinned one carries a small amber dot. A press opens it (middle-click and
  Ctrl-click as on any link). **A right-click, a hold, or the "…" button that
  appears on it opens its menu**: Pin / Unpin · Edit… · Open in new window ·
  Open in private window · Copy address · Dismiss | Arrange the page. Text
  only, on the card colour (FAMILY_UI §6). Shift+right-click is Firefox's own
  menu, as is a right-click anywhere that is not a site, a bookmark or a
  visit.
- **Pinned sites keep their place; the most visited fill the rest.** Pin pins
  a site where it stands. **Dragging a site onto another place pins it
  there** (what stood there and its neighbours move one along; it is the
  browser's own link drag, so a site can still be dragged to the tab bar or
  the bookmarks toolbar). **Edit…** changes name and address in place.
  **Dismiss** ("do not show again") is followed by a pill "Dismissed … |
  Undo" (FAMILY_UI §14) that puts it back, pinned where it was. **Add a
  site** is the first free place (a dashed "+" tile) and a button in the
  arranging bar.
- **Bookmarks**: the bookmarks toolbar's contents first, in the person's own
  order, then "Bookmarks menu", "Other bookmarks" and "Mobile bookmarks" as
  folders when they hold something. A folder opens in place, with Back. A
  bookmark's menu (also a visit's): **Pin to sites** (the first place no pin
  holds; one more row if every place shown is pinned) · Open in new window ·
  Open in private window · Copy address | Arrange the page. A bookmark or a
  visit can also be dragged onto a place among the sites. Bookmarklets and
  other non-web bookmarks are not listed.
- **Hold on any other part of the page** for half a second (or press
  Arrange, or "Arrange the page" in a menu): tiles get outlines, a × and a
  resize corner; a hold on a tile already has it in hand. The bar adds back
  what is off the page, "Add a site", "Suggested arrangement" when the page
  differs from it, "Undo" (every step; also Ctrl+Z), "Done" (also Escape).
  Keyboard: arrows move the focused tile, Shift+arrows resize, Delete takes
  it off. Nothing is shown that cannot be used.
- **Search** is a stand-in field, as Firefox's own is: a press puts the typing
  caret in the address bar (`gURLBar.setHiddenFocus` / `handoff`). A new tab
  opens with the address bar empty and focused exactly as before.
- **The decision on the gesture** (a hold must not fight "hold to arrange"):
  a hold or right-click ON a site, bookmark or visit is that item's menu; a
  hold anywhere else arranges. The item's menu ends in "Arrange the page", so
  arranging is one step away from there too.

Where things are kept:
- Pinned and dismissed sites: where Firefox keeps them
  (`NewTabUtils.pinnedLinks` / `blockedLinks`, i.e.
  `browser.newtabpage.pinned` / `.blocked`), so Firefox's own page shows the
  same sites if the person goes back to it.
  Checked against the Firefox 160 source: `PinnedLinks` has pin / unpin /
  replace and no "set the list"; Firefox's own `TopSitesFeed._saveGroupedPins`
  writes `_links` and calls `save()`, and so does ours. After a change we ask
  Firefox's own top-sites feed to refresh (when it is running), so its page
  and the address bar's empty list follow at once.
- The most visited: `NewTabUtils.activityStreamLinks.getTopSites` with
  Firefox's own measure for shortcuts (30 days, 5 visits; one per site;
  dismissed ones left out). **Not** Firefox's new-tab store: the page works
  whether or not Firefox's own new-tab machinery is running.
- Nothing paid exists in the list at all.
- The arrangement: `eubrowser.newtab.layout` in the profile (absent = the
  suggested arrangement). **Resizing the sites tile no longer writes
  Firefox's "rows of shortcuts" setting** (question 31): our tile shows what
  fits it, Firefox's page keeps its own setting. (A build of earlier the same
  day wrote it when the then-off switch was on; a value it left is
  indistinguishable from the person's own and is left alone.)
- What the page says is checked before anything is done (`cleanSite`: only
  http/https addresses of sane length, a one-line name, nothing else kept;
  `cleanPlace`; a bookmarks folder only by a well-formed id): the page lives
  in a web process and is treated as untrusted.

Mozilla's content: `eubrowser.cfg` now also defaults
`feeds.section.topstories`, `showWeather` and
`widgets.pictureOfTheDay.enabled` to false (beside the paid ones that already
were), so stories and weather are off on FIREFOX'S page too; they can be
turned on only there, in that page's own customise panel. Firefox keeps a
default that autoconfig already set (`ActivityStreamPrefs.sys.mjs`,
`DefaultPrefs.init`). Our page has none of them and loads nothing from
outside itself. The "Quiet new tab" switch is gone (it would now equal the
default).

Also different from Firefox's page, by necessity:
- Private windows keep `about:privatebrowsing` (Firefox's own rule for a new
  tab that is not its own: `browser.newtab.extensionControlled` as a default).
- The home page follows only as a default: a home page the person set is
  theirs. How Settings › Home words the choices has not been seen.
- An extension that sets its own new tab wins over it.
- Firefox's wallpapers do not apply to it.

**A site as a tile of its own** (Jim, 2026-11-22, asked whether a single
site should be placeable anywhere at its own size: "yes"). "Place on the
page" in a site's, a bookmark's or a visit's menu, or, while arranging,
dragging a site's ICON out of the sites tile (the rest of that tile moves the
tile), makes it a tile like any other: moved, resized from one column by two
rows upward, taken off with ×. It is kept in OUR arrangement
(`eubrowser.newtab.layout`: `{ id: "site1"…, url, title, x, y, w, h }`, at
most 24), never in Firefox's pinned list, and is then not shown among the
sites as well. Its own menu: Edit… · Open in new window · Open in private
window · Copy address · Take off the page | Arrange the page. Taking it off
dismisses nothing: the site is one of the sites again if it is pinned or
visited. Outside arranging each of these is followed by a pill with Undo;
while arranging they are steps for the Undo chip (over the bar, about ten seconds, also after Done); "Suggested arrangement"
puts every placed site back.

**Search shortcuts** ("@google", "@amazon": Jim, 2026-11-22: "search
shortcuts are good"): a search shortcut Firefox pinned is shown among the
sites as Firefox shows it, and a press starts a search with that engine in
the address bar (`gURLBar.search`, as Firefox's `PlacesFeed` does; only for a
shortcut that is really pinned and an engine that exists). Its menu: Unpin |
Arrange the page. Firefox's own page is unchanged.

Not done, and why:
- Moving a pinned site by keyboard (the mouse drag and Edit are the ways).

Checked (2026-11-22, second round):
- `tests/newtab_grid_test.mjs` (Node): the arrangement rules, where pinned
  and most-visited sites go, and the checks on what the page hands over, placed sites
  included: 83 checks pass.
- `tests/newtab_page_test.sh`: the real page in a headless Chrome with a
  stand-in for the browser side: the suggested page, a pinned site keeping
  its place, the menu by right-click / hold / button, Pin, Unpin, Open in
  new / private window, Dismiss and Undo, Edit (and a refused non-address),
  Add a site, drag onto a place, bookmarks folders in and back, Pin to
  sites, hold elsewhere → arranging with the tile in hand, move, resize, ×,
  add back, Undo, Suggested, keyboard, no sideways overflow, nothing asked of
  the network; placing a site (menu, bookmark, pulled out while arranging),
  its menu, edit, size, ×, Undo, Suggested arrangement: 84 checks pass. `…/newtab_page_test.html?show` (also
  `&all`, `&arranging`, `&menu`, `&edit`, `&folder`, `&empty`) is the page to
  look at in any browser. It now takes a free port (the fixed one collided
  with another test and "tested" that test's server).
- `tests/newtab_browser_test.py`: a COPY of the engine, a temporary profile
  given a few made-up sites and bookmarks, headless, three runs: 54 checks
  pass (a placed site kept in our arrangement and out of both Firefox's list
  and the sites tile; a search shortcut shown and starting a search). As installed: our page is the new tab, in its own web process,
  address bar empty and focused; it shows the profile's most visited and its
  toolbar bookmarks; Pin, Edit, a pin placed before another, Dismiss, its
  Undo and Unpin, asked for through the page's own door, land in Firefox's
  pinned / dismissed lists and on the page; ten kinds of bad request are
  refused and change nothing; folders open; the site menu opens on the real
  page; a new and a private window open; Firefox's own top-sites list follows
  a pin; stories, weather and the paid things are off. With "Firefox's own new
  tab": Firefox's page, same quiet defaults. With "Blank new tab": not our
  page.

**Not yet seen on a real screen**: favicons from a real history, the search
field's hand-off, the feel of the hold and of dragging a site, the "…" button
on hover, the pill, how the page sits at Jim's window sizes, Settings ›
Home's wording.

### Phone: built (the shortcuts section becomes our grid)

Fenix's home (`home/ui/Homepage.kt`, 160) is one Compose `Column` of
sections in a fixed order: shortcuts, privacy report, jump back in,
bookmarks, recently visited, collections. The "balance" taken: **only the
first section is ours**; the screen, its header, search bar and every other
section stay Firefox's.

- `android/layer/home/EubrowserHomeGrid.kt` is ours (laid by `apply.py` into
  `home/eubrowser/`). It takes exactly the parameters Firefox's
  `TopSitesSection` took, so the upstream edit is **the call's name and one
  import** in `Homepage.kt` (two named edits that fail loudly). Firefox's own
  section stays in the source, unused.
- What it shows: Firefox's own list (pinned, then most visited), never a paid
  one, as family tiles (icon on a rounded square, name under it; an amber pin
  mark on pinned ones), 4 to 8 across by screen width, all of them (no "show
  more").
- A tap opens; **a hold on a tile is its menu**: Open in private tab · Pin
  (most-visited only) · Edit · Remove (pinned) / Take off the grid + Delete
  from history (most-visited) · Arrange. Pin, edit, remove and open go through
  Firefox's own interactor, so the shortcuts screen and sync see them.
- **A hold on empty grid space** (or "Arrange"): tiles get an amber outline
  and a ×; drag to move (the others make room); × takes a tile off the grid
  without unpinning or deleting anything; the bar under the grid has **Add**
  (what was taken off, the person's bookmarks newest first → pinned, or "A
  site by its address…"), **Suggested arrangement** when it
  can do something, **Done**. A change is taken back by the family's Undo
  chip (about ten seconds, also after Done; 2026-12-20). With no site to
  show, one quiet line says a hold there arranges and adds. No resizing
  (not cheap there).
- The arrangement (order, and what was taken off) is two keys in the app's
  own preferences (`eubrowser.home_grid.order` / `.hidden`).
- Our "add a site" is a small dialog of ours, not Firefox's sheet (which
  lists "popular sites" from a manifest shipped in the app).
- **The other sections start off**: in `nimbus.fml.yaml` the defaults of
  jump back in, the trackers-blocked card and stories (and paid stories) go
  to false; bookmarks and recently visited already started off. Each keeps
  its switch in Settings › Homepage, and a switch the person already set
  stays as set. Out of the box: the wordmark, the search bar, our grid.
- `EUBROWSER_HOME_GRID=0 apply.py …` lays everything but this (Firefox's own
  home and section defaults).

Built: `apply.py` twice (second run identical), then `android/build.sh`:
BUILD SUCCESSFUL on the first run, `android/out/eubrowser.apk` (2026-11-22
21:56). **Never run on a phone**: the drag, the hold on empty space (there is
little of it when the rows are full: the menu's "Arrange" is the sure way
in), the look on the dark ground and over a wallpaper are all unseen.

What bookmarks as a section of tiles (folders, in place) would take on the
phone: nothing upstream (the storage is reachable from our file), about 150
more lines of ours.

## Filling logins from eusafe (Jim, 2026-11-15)

Three switches in the options window, area "Passwords", all off until chosen:

- **Fill logins from eusafe** (`eubrowser.eulock.fill`): an eusafe toolbar
  button and Ctrl+\ fill the page from eusafe; a short list appears under a
  focused login box (eusafe's own setting can turn that off); signing in
  somewhere new shows a bar "Save … to eusafe?" / "Update the password of …".
  Since 2026-12-20 eubrowser offers it by itself at a login box and one yes in
  eusafe does all of it, with no restart (docs/EUSAFE.md §14.15). Built in
  `layer/eulock/`; tested headless (`tests/eulock_fill_test.py`).
- **Keep eubrowser's own password saving too** (`eubrowser.eulock.keepOwn`;
  2026-12-14, in place of the opt-in "Let eusafe keep the passwords"). While
  eusafe's filling is in use here (the switch above on AND paired with
  eusafe), Firefox's own password manager stands down by itself (Jim: "they
  conflict"): `signon.rememberSignons`, `signon.autofillForms`,
  `signon.generation.enabled` off and `signon.firefoxRelay.feature`
  "disabled", each put back exactly as it was when eusafe's filling goes off
  or the pairing goes. This switch keeps both. Never touched for a person not
  using eusafe; a value changed by hand meanwhile is left alone; saved
  passwords stay in about:logins; address and card filling: see "No cards or
  identities from eusafe" below (since 2026-12-15 they stand down too). A
  profile that had the old switch on keeps `signon.rememberSignons` false as
  its own value (Firefox's Settings › Passwords turns it back on).
- **No password suggestions from eusafe** (`eubrowser.eulock.suggest` false;
  2026-12-14). Suggested passwords are part of the filling and on with it
  (`defaultPref("eubrowser.eulock.suggest", true)`; Jim: "hold it at once,
  remember per site. build it"): under a new-password box eusafe's list
  carries a password eusafe makes, adjusted right there, held in eusafe the
  moment it is filled or copied, with the bar "Save it as a login?" right
  then. Seen only while "Fill logins from eusafe" is on. This switch turns
  only that off. docs/EUSAFE.md, "suggested passwords".

- **No known-breach check for eusafe** (`eubrowser.eulock.breach` false;
  2026-12-15, Jim 2026-12-14: "yes to all"). eusafe has no internet. Its
  known-breach check (off in eusafe until the person switches it on there)
  needs one kind of request made for it, and with the filling on and this
  browser paired, eubrowser makes it
  (`defaultPref("eubrowser.eulock.breach", true)`,
  `layer/eulock/EulockBreach.sys.mjs`): it asks eusafe for work, is handed
  the first 5 of the 40 characters of a password's SHA-1 hash, fetches
  `https://api.pwnedpasswords.com/range/<those 5>` with `Add-Padding: true`,
  and hands eusafe the answer. Nothing else can be fetched this way: the
  host is a constant, the five characters are checked here, redirects are
  errors. The request has no cookie, no referrer and nothing naming eusafe;
  it is not cached and not in history. A person who never turns the check
  on in eusafe causes no request at all; eusafe then answers "off" to one
  question a minute over the local socket, and nothing leaves the computer.
  This switch makes eubrowser not even ask. Nothing visible in the browser
  either way. Tested headless against a stand-in on 127.0.0.1
  (`tests/eulock_breach_test.py`); **never run against the real service.**
  docs/EUSAFE.md §14.9.

- **No passkeys from eusafe** (`eubrowser.eulock.passkeys` false;
  2026-12-15, Jim 2026-12-14: "yes to all"). Part of the filling and on
  with it (`defaultPref("eubrowser.eulock.passkeys", true)`,
  `layer/eulock/EulockPasskey*.sys.mjs`): when a page asks to make or use a
  passkey, eusafe is asked first. A passkey eusafe keeps for that site is
  offered in a small panel of the browser's own (the site, the account,
  and "Use a security key or another device" for the browser's own
  prompt); making one is
  confirmed in eusafe's window. The site is checked twice, by the browser
  and by eusafe, and the private key never leaves eusafe. With eusafe
  closed, not paired, declined, or holding nothing for the site, the page
  gets the browser's own passkey prompt exactly as before (a security key,
  the system's). Done on the page's side, since the engine is not modified
  and its WebAuthn service cannot be answered from script: what that means
  is said in docs/EUSAFE.md §14.10. This switch turns only that off. Tested
  headless on local https pages with an independent verifier
  (`tests/eulock_passkey_test.py`); **no real site was ever registered
  with.**

- **No cards or identities from eusafe** (`eubrowser.eulock.forms` false;
  2026-12-15, Jim 2026-12-14: eusafe takes over cards and addresses "the
  way it took over passwords"). Part of the filling and on with it
  (`defaultPref("eubrowser.eulock.forms", true)`): clicked into an address or
  card field, eusafe's list offers the person's identities (name and city)
  and cards ("Visa ·· 1111"), and the pick fills that form's empty fields
  that are in view, in the frame the person is in; a card only where the
  frame and everything around it is https; the same choice of how much and
  the same Undo as the address filling below; a sent form with a new address
  or card shows "Save this address / card in eusafe?" (a card's security
  code only if the bar's box is ticked) or "Update …". Which box is which is
  told by Firefox's own recognition, called from `EulockForms.sys.mjs`
  (`FormAutofillHeuristics.getFormInfo`, `AutofillFormFactory`; if an update
  moves them: the `autocomplete` attribute and a few label words, one line
  in the console). **Firefox's own address and card filling stand down**
  with the password manager, by the same `standDown`:
  `extensions.formautofill.addresses.enabled` and
  `extensions.formautofill.creditCards.enabled` (both in the engine's own
  defaults, read in 161.0.1; with them off Firefox neither offers, fills nor
  saves) are remembered, switched off and put back exactly as they were when
  eusafe's filling goes off, the pairing goes, this switch is chosen, eusafe
  says it does not fill forms (its own setting, or an older eusafe), or
  "Keep eubrowser's own password saving too" is chosen (it keeps all of
  Firefox's own; the two fillings then both show their lists). A value
  changed by hand meanwhile is left alone. Saved addresses and cards are
  never deleted; the list opened by hand offers "Bring eubrowser's saved
  addresses into eusafe…" (asks first, copies, leaves them). Saved cards are
  not brought: their numbers are sealed with the system key ring. The rules
  and what a page can still do: docs/EUSAFE.md §14.7. Tested headless
  (`tests/eulock_fill_test.py`, and with the real eusafe behind it); never
  seen on a real screen. While this is in use the "gentle" wrap below has
  nothing to wrap (Firefox's filling is off); it is unchanged and works as
  before whenever Firefox's own filling is on.

Android needs nothing: Firefox for Android hands login forms to Android's
autofill (GeckoView `Autofill.java`: page domain, password/email hints), and
eusafe's autofill service answers there. The person may want to turn off
eubrowser's own "Save passwords" in its settings — not changed for them.
Cards and identities on the phone (2026-12-15) go the same way, through
eusafe's autofill service (docs/EUSAFE.md §14.7); nothing in eubrowser's
Android layer changed. GeckoView hands over text boxes only (no drop-downs)
and each box's own frame origin; eubrowser's own address and card saving on
the phone is not switched off for the person. Compiled only.

**Other password managers on Android (1Password, 2026-11-18).** eubrowser
hands over the page's domain exactly as Firefox does, but an autofill
service only believes that domain from apps on ITS OWN list of known
browsers (any app could claim any domain). Mozilla's service shows the rule:
android-components `feature/autofill/.../ParsedStructure.kt`
`getLookupDomain` uses `webDomain` only when `Browsers.isBrowser(package)`,
otherwise the package name. `com.eumeter.eubrowser` is on nobody's list, so
1Password treats eubrowser as an app called eubrowser: no matches for the
site, and once a login has been filled or saved from it, 1Password ties that
login to the app and offers it on every site. Not fixable in the layer (the
app id must stay ours). The person: remove the eubrowser app link 1Password
added to that login, and ask 1Password to add `com.eumeter.eubrowser` to
its browsers. Desktop is unaffected by this: there the 1Password extension
reads real tab addresses as in any Firefox.

## Your phone, nearby (Jim, 2026-12-02: "build out this bluetooth stuff")

eusync owns the family's phone ↔ computer link (docs/DEVICE_LINK.md); eubrowser only asks eusync's family
socket (`$XDG_RUNTIME_DIR/eu/eusync.sock`, one JSON line each way). No switch of its own: eusync's Nearby
switches (each channel on at both ends) are the opt-in.

- **Open on phone** (app menu under Settings, and Tools): the page in front goes on eusync's `open` channel
  (`linkSend`); the phone shows a notification that opens it in the person's own browser there. When it can't
  go, a prompt says eusync's why (Nearby off, the phone not linked, the switch off). `menu/EubrowserMenu.sys.mjs`.
- **A one-time code from the phone**: when a one-time-code box gets focus, `EulockFill` asks eusync for a fresh
  code (`linkCode`, kept by eusync a few minutes after eumessages on the phone saw it arrive); one row
  "Code from your phone: 482913" under the box fills it. Shown whether or not "Fill logins from eusafe" is
  on; with no fresh code nothing shows (and with eusafe's filling off, nothing else changed: the page side
  now says only a code box's focus, never anything about the page). Codes split over one box per digit are
  not filled yet. Syntax-checked with node; not yet run on a real screen.

## Filling addresses and cards: nothing typed is overwritten (Jim, 2026-11-24)

Jim: "browser autofill is annoying in not giving choice of how much or
overriding past entries … different name same address then go to address
line autofill and it overwrites name." APPLIED (desktop), `layer/autofill/`.

**Why Firefox does it** (`FormAutofillHandler.fillFields`, read in 160.0.1 and
reproduced, the test's control run): besides empty fields it fills (1) a field
whose value equals its `value=""` attribute, taken for the site's own prefill
— sites made with React and the like write what is typed back into that
attribute, so there every typed field passes for a prefill; (2) anything an
earlier fill put in, in any group; (3) every drop-down, also one the person
set.

**What ours does.** Firefox still finds, stores, asks and fills; its page-side
function is called with fewer fields (`EubrowserAutofillChild.sys.mjs` wraps
`FormAutofillHandler.fillFields` / `previewFields` in each page process, so the
preview shows exactly what will be filled):
- the field the entry was picked in is filled; of the others, only empty ones;
- text typed or chosen by the person, and drop-downs they set, are never touched;
- a field an earlier fill put in is replaced only within the same group
  (name · contact · address; card · name on card): another address replaces
  the address and nothing else;
- **how much**: three rows under the entries, the chosen one marked, remembered
  (`eubrowser.autofill.scope`): Everything empty · Only the address (the group
  of the field one is in) · Only this field. Picking one reopens the list;
- **Undo last fill**, beside Firefox's "Clear Autofill Form": each field gets
  back what it held before, except one edited since; a form over several
  frames is undone in all of them.

Off: eubrowser options › Forms › "Firefox's own form filling"
(`eubrowser.autofill.gentle` = false). If an update moves one of the six
functions it leans on, it installs nothing: stock filling, one line in the
console. Not touched: the rows' texts are English only; Smart Form Fill
(Firefox's AI filling) is off in eubrowser and not covered.

Test: `desktop/tests/autofill_test.py` (18 checks, three runs: on, off as the
control, one hook removed), headless, on a copy of Firefox 160.0.1, 2026-11-24:
all pass. Observed only there: never on a real screen; the same code fills
cards, but no card fill was run.

**Phone: not possible in the layer.** The filling code is GeckoView's engine
(the same `FormAutofillHandler`, inside `omni.ja`); Fenix only supplies the
list. GeckoView reads no autoconfig, and a built-in web extension cannot reach
that code. It would need a changed engine, which the one rule forbids, so
nothing was done.

## The family's tabs, as a switch (Jim, 2026-11-29)

Jim asked for eumail's tabs to look like the family's, and eubrowser's the same. The shape
changes how Firefox looks, so for eubrowser it is a switch, off by default: options › Look ›
"The family's tabs" (`eubrowser.familyTabs`; the rules at the end of
`layer/chrome/eubrowser-chrome.css`, gated by `@media -moz-pref(...)`). Tabs 120 px, 32 tall
under a 4 px band, the open one in the toolbar's colour with 8 px corners and feet, a line
between two, words only, ✕ round on hover, a round +. Colours stay Firefox's; pinned tabs, tabs
down the side and dragging are untouched. Run on Firefox 161 (light theme).

## Translate this page: "to" is already the person's language (Jim, 2026-12-07)

Jim: "translate page in eubrowser … default to the 'to' slot being autofilled to the users preferred
standard language because 99% of time thats what they want translated to even if browser hasnt detected what
the website language is".

Measured on Firefox alone: when it takes a page to be in the person's own language, or cannot tell the page's
language, the panel opens with "to" at "Choose a language" (Firefox avoids offering the same language twice
by emptying "to"). `desktop/layer/menu/EubrowserTranslate.sys.mjs` (loaded by EubrowserMenu): when the panel
is shown and "to" is empty, "to" becomes the first of the person's languages the translator writes
(`TranslationsParent.getTopPreferredSupportedToLang()`, Firefox's own choice everywhere else); if "from" held
that same language it is emptied instead, so the one thing left to choose is what the page is in. A "to" the
person or Firefox already set is never changed. Test: `python3 eubrowser/desktop/tests/translate_browser_test.py`
(a copy of the engine, pages from files, nothing fetched): control and layer, 6 checks.
Not done: the panel for selected text.

**On the phone** (Firefox for Android): done as two named edits of the sheet's binding in `android/apply.py`
("the sheet's to", "the sheet's from", 2026-12-17). "to" is the app's own language wherever Firefox leaves it at
"Choose a language": a page it took to be in that language, a page it could not tell, and since 2026-12-21 also a
page it has said nothing about yet (the engine's state still empty); "from" is then left open. A site translated
once stays translated through its links and background tabs by `android/layer/translate/` (one line in Core.kt),
the same rules as the desktop's `EubrowserTranslateSites.sys.mjs`. Tests: `android/tests/translate_site_test.sh`
(the rules, on this computer: all passed 2026-12-21); the edits' anchors were checked against the fetched tree
as Mozilla shipped it (160.0, each found once). The 2026-12-21 change to "to" is in no built APK yet, and none of
this has been seen on a real phone.

## Save this page's reference to eureferences (Jim, 2026-12-21)

Applied, as a default he asked for, each part one switch away (options › References). The design, the complaints
about the Zotero Connector it answers, and the state are in docs/EUREFERENCES_CONNECTOR.md; the rules that must
hold are in eubrowser/CLAUDE.md (`desktop/layer/eureferences/`).

| Pref (ours) | Default | Switch |
|---|---|---|
| `eubrowser.eureferences.catch` | true | "No reference button": the mark, its key and its menu entries go |
| `eubrowser.eureferences.have` | true | "Do not look in my library while browsing": eureferences on this computer is asked only at a press |
| `eubrowser.eureferences.ask.crossref` | true | "Do not ask Crossref" |
| `eubrowser.eureferences.ask.pubmed` | true | "Do not ask PubMed" |
| `eubrowser.eureferences.ask.openlibrary` | true | "Do not ask Open Library" (a book named by its ISBN, with no DOI; 2026-12-22) |
| `eubrowser.eureferences.key` | true | "Ctrl+Shift+S takes a screenshot": the key is Firefox's again |

Kept by itself, not switches: `eubrowser.eureferences.folder` (the folder last saved into), `.file` (whether the
PDF tick was on), `.told` (the first-time sentence was shown). No Firefox setting is changed. Ctrl+Shift+S is taken
from Firefox's screenshot while the key switch is as it comes (a capturing key listener in the window; the
screenshot stays in the page's menu): Jim chose the key from the design, which did not say it was taken.

## Find an archived version (Jim, 2026-12-27)

"Find an archived version" stands under Firefox's "Translate page…" in the app menu, and in Tools
(`desktop/layer/menu/EubrowserArchive.sys.mjs`). A press opens `https://web.archive.org/web/2/<the page's address>` in a
new tab: the Wayback Machine's newest copy, whose own bar goes further back. **Nothing is asked of that service before
the press.** Only http and https pages; a name and password in an address are not sent along. Tested by
`desktop/tests/archive_test.py`, headless, with a stand-in on 127.0.0.1; no test contacts web.archive.org.

**The phone** has the same entry in the menu, under More, where Translate stands (`android/layer/archive/`); it opens the same
address in a new tab. `android/tests/archive_test.sh` tests the address, and the entry was pressed on an emulator with no network.

## Cookie boxes refused (Jim, 2026-12-27; computer only)

Jim: "eubrowser should ideally turn down all the cookies it realistically can for you automatically", then of the
boxes that offer no refusal: he would rather not see them. Firefox took its own cookie-banner handling out of the
engine (bug 2058143), so this is the layer's: `desktop/layer/menu/EubrowserCookies*.sys.mjs`, a page actor.

- **It refuses where a box has a refusal, and hides the box where it has none.** It never accepts: the "accept" part
  of every rule is cut out when the rules are packed. A box it does not know, and one where refusing costs money, is
  left alone.
- **The rules are DuckDuckGo's autoconsent** (MPL-2.0), a pinned copy in the repo: `EubrowserCookiesRules.sys.mjs`,
  2091 rules (339 of them only hide), its head holding the licence and the commit. The large platforms are written after
  the same source in `EubrowserCookiesPlatforms.sys.mjs`. Nothing is fetched while running: at a release somebody
  clones autoconsent and runs `desktop/cookies_rules.py <the clone>`.
- **A rule whose "refuse" was the box's accept is not packed as it was** (2026-12-30: 46 of theirs pressed an accept where
  the box has nothing else). `cookies_rules.py` reads what each press is called, and what the rule presses to accept;
  34 now hide the box, 12 that name no box to hide were left out (alps.museum, azurpromilia.jp, cg-barra-cookies, faphouse,
  heyzine, innogames-cookie-notice, kaggle, kenstechtips, naturalnews, nperf, soleil-sitevision-cookie-message, subaru-ca):
  those boxes stay for the person. A button whose name says nothing cannot be judged so. `desktop/tests/cookies_rules_test.py` fails if one is packed again.
- **The page under a hidden box scrolls**: a page that held its scrolling for the box gets it back, only after a box was hidden.
- A press has the page's own rights and is not a trusted one.
- One switch, "Leave cookie boxes to me" (Privacy; `eubrowser.cookies.refuse`). The site panel, left of the address, says "Cookie box
  refused" or that it was hidden.
- **Tested** on stand-in pages only (`desktop/tests/cookies_test.py`, headless, 127.0.0.1); never seen on a real site.

## Waiting on Jim — small but noticeable

| Change | Setting | Note |
|---|---|---|
| Staged rollouts off | `nimbus.rollouts.enabled = false` | Mozilla switches some features on region by region (sponsored suggestions, VPN, Smart Window). Off = our defaults can't be re-flipped remotely, but new features may arrive later than in Firefox. Left ON for now so eubrowser matches the Firefox people came from. |
| Skip Firefox's first-run tour | `browser.aboutwelcome.enabled = false` | The tour pushes import / pin / default / sign-in. Our carry-over already covers import. |
| Global Privacy Control | `privacy.globalprivacycontrol.enabled = true` | Sends sites a "do not sell my data" signal. Invisible. |
| No "Trending on Google" rows in the empty address bar | `browser.urlbar.trending.featureGate = false` | |
| No pre-seeded shortcut tiles on a fresh new tab | `browser.newtabpage.activity-stream.default.sites = ""` | |
| Hide the "Recommendations" pane in Add-ons | `extensions.getAddons.showPane = false` | |
| Terms of Use prompt | `termsofuse.bypassNotification = true` | Removes a nag, but means accepting Mozilla's terms on the person's behalf. |
| "Make eubrowser the default browser" | ours, not Firefox's | Firefox's own button would register Firefox. Could be offered once, next to the carry-over. |

## Waiting on Jim — visible changes people commonly make

AI
- One switch for AI features off (chatbot sidebar, AI tab grouping, link-preview summaries), keeping on-device Translation. `browser.ai.control.default = "blocked"` + per-feature prefs. A top complaint of 2025–26.

Address bar
- Keep the real URL on search result pages: `browser.urlbar.showSearchTerms.enabled = false`.
- Show the full URL: `browser.urlbar.trimURLs = false`.

Tabs and windows
- Vertical tabs (the most praised feature of other browsers; native, one pref): `sidebar.verticalTabs = true`.
- Closing the last tab keeps the window: `browser.tabs.closeWindowWithLastTab = false`.
- New tabs open next to the current one: `browser.tabs.insertAfterCurrent = true`.
- Ctrl+Tab in recently-used order: `browser.ctrlTab.sortByRecentlyUsed = true`.
- Bookmarks menu stays open on middle-click: `browser.bookmarks.openInTabClosesMenu = false`.

Small comforts
- Find bar highlights all matches: `findbar.highlightAll = true`.
- Shorter "is now full screen" warning: `full-screen-api.warning.timeout = 1250` (0 is a security trade).
- Translation popup doesn't appear by itself: `browser.translations.automaticallyPopup = false`.
- Download panel doesn't pop open: `browser.download.alwaysOpenPanel = false` (reported flaky — test).

Privacy
- Tracking protection "Strict": `browser.contentblocking.category = "strict"` (occasional embed/login breakage).
- Strip tracking parameters from links: `privacy.query_stripping.enabled = true`.

Linux
- Middle-click autoscroll: `general.autoScroll = true`.
- Alt doesn't jump to the menu bar: `ui.key.menuAccessKeyFocuses = false`.
- Desktop's own file chooser: `widget.use-xdg-desktop-portal.file-picker = 1`.
- Force hardware video decoding: `media.hardware-video-decoding.force-enabled = true` (can glitch).

Needs an extension (no native route)
- Ad blocking (uBlock Origin — the most common first install, and the main reason people give for staying on Firefox).
- Web apps on Linux, tree-style tabs, mouse gestures.

Interface CSS (tabs below toolbar, auto-hiding toolbars, multi-row tabs,
tighter menus): all possible in `eubrowser-chrome.css`, all visible, and
all at risk of breaking with each Firefox redesign — add one at a time,
when asked.

## Rejected

Breaks sites or takes away things people use: `privacy.resistFingerprinting`,
first-party isolation, HTTPS-only mode, disabling the disk cache, clearing
data on exit, turning off speculative loading / captive-portal detection /
Safe Browsing download checks, blocking location or WebRTC, turning off
form history / password saving / search suggestions, disabling Sync, DRM,
the PDF viewer, Screenshots or Picture-in-Picture.

Placebo "speed tweaks" (no measured gain, some harmful): raised connection
counts, long DNS cache, network buffer sizes, `content.notify.interval`,
image/font cache sizes, 60-minute media read-ahead, forcing WebRender,
process-count and JIT tweaks, longer session-save interval.

Not possible: turning off the "Nova" redesign (default since 157; its
off-switch is locked in upcoming versions — never build on it).

## What other browsers are praised for, and where Firefox stands

Already in Firefox and on by default: tab groups, split view, profiles,
link previews, tab hover previews, Picture-in-Picture, mini window (160).
One setting away: vertical tabs. Not available without an extension:
built-in ad blocker, workspaces, web apps on Linux.

## Android

Only defaults in Firefox's Android app layer can change (edits in
`android/apply.py`).

APPLIED in `android/apply.py` — invisible, same spirit as desktop:
- Usage data off by default (`pref_key_telemetry`; the daily-usage ping and
  the "Studies" switch take their default from it).
- Sponsored shortcuts off (`pref_key_enable_contile`).
- Sponsored stories off (`pref_key_pocket_sponsored_stories`).

APPLIED 2026-11-16, after the first run on a real phone (it opened with
"Welcome to Firefox", Firefox's terms card, an unasked "Set as default
browser?" and the Firefox logo on the home page). Each line is a named edit:

A quiet first run — the person just starts using it:
- **No Firefox onboarding** (`first run: no Firefox onboarding`): a fresh
  install starts in the state Firefox calls "onboarded"
  (`FenixOnboarding.onboardedVersion` defaults to the current version).
  Chosen over Firefox's own off-switch (`FeatureFlags.onboardingFeatureEnabled`)
  because that one leaves the app "not onboarded" for ever, which makes the
  search widget and the app shortcuts refuse to open a search.
- **Mozilla's Terms of Use are not accepted for the person.** Only the
  onboarding card ever set `pref_key_terms_accepted`; it stays false. Nothing
  in the app layer requires acceptance before use: the later reminder sheet is
  a remote feature that is off in Firefox's own manifest
  (`terms-of-use-prompt.enabled: false`), and the setting otherwise only feeds
  telemetry and a privacy-notice banner shown to people who HAD accepted.
- **No follow-up days** (`first run: no follow-up days`): Firefox's days
  2/3/5/7 (default-browser request twice, sync card, VPN prompt) never start.
  While they count as unfinished Firefox also withholds its repeating
  default-browser ask, its "rate the app" prompt and its wallpaper pop-up.
- **Never asks to be the default browser**: `default-browser-prompt.enabled`
  false in `nimbus.fml.yaml`; the "make default" banner in the menu off
  (`pref_key_show_menu_banner`); the day-3 "Make … your default browser"
  notification removed from `messaging-evergreen-messages.fml.yaml`.
  Settings › "Set as default browser" is untouched.
- **Remote switching really off** (`remote switches off by default`): the
  experiments library keeps its own two answers — studies and "remote
  improvements" (staged rollouts) — both ON until told otherwise, whatever
  the Settings switch shows; stock Firefox tells it from the onboarding card.
  eubrowser tells it once, at the first start: both off. Settings › Data
  collection (Studies) and › Remote improvements still turn them on.
  The list of experiments is still downloaded (it comes with Firefox's
  Remote Settings, which also carries search engines and block lists);
  none is joined.
- **Nothing lost by that** (`as in Firefox: …`): the Firefox 160 release
  ships three finished 100 % rollouts inside the app
  (`res/raw/initial_experiments.json`) that switch on dragging tabs into
  groups, importing bookmarks and the voice-search button in the address
  bar. With rollouts off they would be missing, so they are plain defaults
  in `nimbus.fml.yaml`. Check that file's list again at every Firefox
  release. Not carried over: the one bundled *experiment*
  (`homescreen-default-content-android-new-users-v2`, new installs only: no
  collections on the home page, half without "jump back in").
- **No voice search button by default** (`no voice search button by
  default`; Jim, 2026-11-26: it was tapped by accident too often, and the
  keyboard has its own microphone): `pref_key_show_voice_search` starts off,
  in `Settings.kt` and in the switch's own default in
  `search_settings_preferences.xml`. Settings › Search › "Show voice search"
  still turns it on (address bar, search bar, widget); the display-mode
  rollout above only matters once it is on.

What is sent by default, checked in the 160 source: usage data, daily-usage
ping, studies, rollouts — off (above). Marketing data (Adjust) — off, and
this build has no Adjust token, so it cannot start at all. Crash reports —
never sent by themselves: the default is "Ask" (`CrashReportOption.Ask`),
no Sentry token in this build. If the person turns usage data ON, the pings
go to Mozilla under an app id Mozilla does not know (`com.eumeter.eubrowser`).

The name and the mark:
- **Every text says eubrowser** (`the name in every text`): the two name
  placeholders (`firefox`, `app_name_firefox`) and every literal "Firefox" in
  the app's texts, all languages (~4,900 texts). Kept as "Firefox" on purpose
  (`KEEP_FIREFOX` in `apply.py`): texts about Firefox on the person's other
  devices (pairing, send tab, synced tabs) and "Learn more about Firefox
  Suggest" (Mozilla's page). In other languages the word is swapped as it
  stands, so declined forms read "eubrowserin" and the like.
- **About** (`about: who makes what`): "eubrowser is built on Firefox.
  Firefox is produced by Mozilla." — the stock line would have said eubrowser
  is produced by Mozilla. Wording is Jim's to change.
- **The mark for Firefox's logo**: home wordmark (mark + the word
  "eubrowser", Noto Sans Medium — font not yet chosen by Jim), About
  header, menu / tab-strip / tab-thumbnail icon, notification icon, opening
  screen, private-browsing shortcut, search widget and its preview, the
  trackers-blocked card and shared QR codes.

Still Firefox's, left alone: the fox/"Kit" mascot drawings on empty states
and error screens; the alternative launcher icons (a remote feature, off);
the onboarding pictures (never shown); "Mozilla" wherever it names Mozilla
(account, sync, VPN, privacy notice, crash reporter's "Send to Mozilla").

Top complaints we cannot fix from the layer: since 157 tapping the address
bar clears the URL instead of selecting it, and a new tab no longer opens
the keyboard; the redesigned menu and tab tray; no tab groups or containers.

Candidates for Jim: pull-to-refresh off, inactive-tabs archive off, list
instead of grid tab view, toolbar position, strict tracking protection,
about:config enabled.

APPLIED 2026-12-23 (Jim: the opening screen of every family app is always dark, docs/FAMILY_UI.md §19): the
screen Android shows with the mark before Firefox draws took its ground from the phone's mode, `#FCF3EE` on a phone
in light mode. One named edit in `android/apply.py` gives it the mark's ground `#0D0A08` and light icons in both
bars; nothing of Firefox's own theme is touched. Seen on the emulator in both phone modes (three cold starts each):
`#0D0A08`, then the dark home. In 3 of those 6 starts the engine ended itself a few seconds later (a native crash;
the emulator runs the arm64 engine by translation); the build of before was not run beside it. Not tried on a real
phone.

APPLIED 2026-12-29 (Jim, 2026-12-28: "new tab page should be treated like a real tab"; with a few pages open, a new
tab left in front and the browser opened again later, an older page stood there). Firefox's new tab page is its home
screen and no tab; on a fresh start it goes to the last page read unless four hours have passed. Firefox already
writes down when the home screen and when a page was last in front, so the layer asks that first: whichever was in
front last is what comes back (`android/layer/home/EubrowserNewTabRule.kt`, one named edit on
`Settings.shouldStartOnHome`, `tests/new_tab_test.sh`). Seen on the emulator, pages from 127.0.0.1: the build of
before came back to the older page after the app was ended whole, this one to the new tab page (twice), and a page
left in front still comes back as that page. Not tried on a real phone.

APPLIED 2027-01-01 (T60; Jim: "make empty tabs real tabs but that there can only be 1 max and its the last tab of the
list", and a swipe on past the last open tab as "a shortcut to new tab"). On the phone the new tab page is now a tab.
The base is Firefox's own "homepage as a new tab" switch, turned on in `android/apply.py`. On top of it:

- **One at most, always the last**, ordinary and private each for itself: `android/layer/home/EubrowserEmptyTabs.kt`
  on Firefox's list of tabs, the rule in `EubrowserOneEmptyTab.kt`. It stands behind Firefox's Undo and "recently
  closed", so an empty tab it takes away is in neither. A tab with a page behind it never counts as empty.
- **The swipe**: Firefox's sideways swipe on the bar goes to the empty tab and back; past the last page it makes the
  empty tab, and only when the swipe is carried through. From the empty tab there is nothing further.
- **Nothing loads over an open page.** With Firefox's switch on, what is opened from the new tab page or the history
  loads in the tab in front. So the new tab page never stands over a page's tab (`belongToTheEmptyTab` in
  HomeFragment), and the history opens a tab of its own unless the empty tab is in front.
- What follows from it: the tab count includes the empty tab; the Home button on a page goes to the empty tab.
- **An empty private tab is no private browsing.** Firefox's engine forgets private cookies and logins when its last
  private session closes, and the empty tab held one: closing the last private page would have cleared nothing. It now
  gets no session until something is opened in it. What else hung on "any private tab" counts private tabs with
  something open in them (`privatePages`, `private_pages()` in `apply.py`): the "close private tabs" notification,
  the end of private downloads and the warning before it, and what Translate remembers of private sites. A private tab gone
  back to the new tab page, its page one step forward, still counts. Left as Firefox has it: the lock on private
  tabs (if switched on) also asks when only the empty one is there.
- A tab something is still loading in is not empty, so + pressed meanwhile does not take it away.
- The rule of 2026-12-29 (what was in front comes back) still decides what the app opens on.

Tests: `tests/one_empty_tab_store_test.sh` (Firefox's own store and Undo, private pages), `tests/new_tab_swipe_test.sh` (Firefox's own
gesture code), `tests/new_tab_test.sh`. NOT SEEN running, on a phone or an emulator: the sideways swipe, the picture of
the new tab page during the drag (the first time, before that page was ever shown, there is none stored yet), a restart, the private notification going, private cookies gone after the last private page.

APPLIED 2026-12-23 (Jim, from his phone: "eubrowser lsited as an option for autofill on android - why? thats a eusafe
job, eubrowser shouldnt get that permission?", and a password "not in eusafe" filled in by itself with "the eubrowser or
firefox auto password fill suggestions forced in my way ... which i explicitly asked to be not on when eusafe for
passwords is set up"). Until this date the phone's layer set nothing about passwords: Firefox's own saving ("Ask to
save"), filling ("Autofill in eubrowser"), suggestions under a box, its strong-password offer and its Android autofill
service all ran as Mozilla ships them. The desktop's stand-down (docs/EUSAFE.md §14, 2026-12-14) never had a phone half.
`android/apply.py` `logins()`, with `android/layer/logins/`:

- **eubrowser is no autofill service.** Firefox's `AutofillService` (it fills OTHER apps from Firefox's saved logins)
  leaves the manifest, and its row "Autofill in other apps" leaves Settings › Passwords. Android no longer lists
  eubrowser under "Autofill service". `android/tests/apk_test.sh` reads the built APK and fails if it declares an
  autofill service or a credential (passkey) provider; it takes any family APK, and only eusafe may declare either.
  A phone on which someone had chosen eubrowser there finds that place empty after the update, until a service is chosen.
- **Firefox's own saving, filling, suggestions and password generation stand down where eusafe is the phone's autofill
  service**, unless the person chose otherwise. One new switch, first on Settings › Passwords: "Save and fill
  passwords in eubrowser itself". It is a setting of ours (`eubrowser_own_logins`) that no earlier eubrowser wrote, so
  after the update nobody is taken to have chosen "on" merely because Firefox's own switches stood at their defaults
  (Firefox writes those defaults to disk when its page is only looked at, so they could not be read as a choice).
  Never touched: off exactly where Android's chosen autofill service is `com.eumeter.keys`, and as Firefox ships it
  on a phone without eusafe filling ("not all users will be eusafe users"). Touched: the person's, for good. The
  rule: `layer/logins/EubrowserOwnLoginsRule.kt`, run on the computer by `tests/own_logins_test.sh`. Firefox's two
  own settings keep their values and are greyed while the switch is off; `Settings.shouldPromptToSaveLogins` and
  `shouldAutofillLogins`, which every use in the app reads, answer false then. The engine's own `signon.autofillForms`
  follows at the next start of eubrowser.
- **Nothing already saved is removed.** The same page says "N passwords are still kept in eubrowser" when there are
  any, with Export (the phone's lock is asked first; one CSV in the shape Firefox's own export writes, which eusafe's
  "Bring in passwords" reads) and, separately and only when asked, "Remove from eubrowser". With passwords synced to
  a Mozilla account the removal is of this phone's copy and sync brings them back: said in the question.
- **Where the unasked password came from.** With eusafe not yet unlocked nothing of eusafe's is ever filled; a login
  that goes into a page by itself in eubrowser is Firefox's own store: saved in eubrowser on that phone earlier
  ("Save login?" answered yes), or brought by a Mozilla account with passwords synced. It is filled without a tap
  because that is what Firefox's "Autofill in eubrowser" does. eusafe's "Save in eusafe?" then came from Android,
  which asks the autofill service to save what a form was sent with, whoever typed it.
- **Left as Firefox ships them:** cards and addresses. GeckoView hands a form without a password box to no autofill
  service (docs/EUSAFE.md §14.13, 9a), so on the phone nobody else would fill them.
