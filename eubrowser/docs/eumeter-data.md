# eubrowser ⇄ eumeter — the person's browsing data, as their own

Jim, 2026-11-13. The reason eubrowser belongs in the family.

**Principle.** Nothing is recorded by default. But whatever a browser keeps
about a person anyway, that person can have — read it, use it, keep it — in
eumeter. Opt-in per kind, a basic level first and a deeper one on request;
turned off it costs nothing.

**Signed off:** eubrowser writes an OUTBOX in its own folder; eumeter
imports from it and is the only writer of its record (and still has no
internet). The opt-in switches live in eumeter. Both levels offered: basic
(site name only) and deeper (full address + title).

The file protocol (request.json / outbox / taken.json), the CSV columns and
where each row comes from are documented at the top of
`desktop/eumeter_outbox.py` — that docstring is the definition.

## State

| Piece | State |
|---|---|
| eubrowser desktop: outbox writer, launcher hook (runs only if opted in) | BUILT, tested against real Firefox history in a throwaway profile |
| eumeter desktop: Settings › eubrowser switches (`EubrowserDataSection`), `store/BrowserUseFiles` (writes request.json, makes the archived metrics, seals finished outbox days into `browser-use/<writer>/<date>.csv`, reads them as entries on home and in the data view), `core-sync` `BrowserUseFormat` | BUILT 2026-11-13, unit-tested (`BrowserUseFormatTest`, `BrowserUseFilesTest`); never run in the real app or against a real record; UNCOMMITTED |
| eumeter phone reading `browser-use/` files | NOT BUILT |
| Time on sites (desktop) | NOT BUILT — needs an extension signed by Mozilla (free, automated; Jim's add-on developer account) |
| eubrowser Android → eumeter | NOT BUILT — needs both apps signed with the same key |

Known gaps on desktop: the outbox is refreshed at eumeter start, when a switch changes, and whenever eubrowser starts or closes — not on a timer, so a browser left open all day shows up late; per-site metrics (`site:<name>`) are read but nothing creates them yet; the Log screen does not list these rows.

The eumeter side mirrors phone-use exactly (`core-sync`
`PhoneUseFormat`, desktop `PhoneUseFiles`): sealed daily files, main record
only, never rooms; metrics are ordinary archived rows marked by a config
key; entries are read from the files where a view needs them.

## Bookmarks into a cabinet (2026-11-14)

Jim: "import bookmarks as eumeter panels or into a cabinet… saves time."
eumeter desktop Settings › eubrowser › Bookmarks › "Bring in…" lists the
bookmark folders (the person's order, none ticked); the chosen ones become
a **Bookmarks** cabinet with a door on home — each folder a drawer, each
bookmark a Website tile (the WEB widget, opens on every device). Identities
are derived, so bringing a folder in again adds only what is new and a
deleted tile stays deleted. eubrowser side: `eumeter_outbox.py --bookmarks`
(on demand; the button press is the consent). eumeter side:
`store/BrowserBookmarks` (+ `BrowserBookmarksTest`), UI in
`EubrowserDataSection`. Store logic unit-tested; the dialog never seen on
screen. Phone: not built.

## A website tile that counts (2026-11-15)

Jim: "bookmarks or quicklink panels that you can turn on time spent as a
view, with normal metric reset options" — then "build it with visits now,
switch to time later".

Any Website tile (bookmark tiles included) has, in its panel settings,
**Count visits: Off · Today · 7 days · 30 days · All**. On = a small number
in the tile's lower corner: the person's visits to that tile's site over
that stretch. It is ordinary metric machinery, nothing widget-specific:
`WidgetSpec.visits` writes the `browserUse: "site:<name>"` key plus the
usual `resetMode`/`periodHours` keys, so `PanelValueEngine` totals it like
any metric and desktop `HomeAdapter` feeds it eubrowser's rows. Shown only
where `WidgetHost.browserCounts` is true (desktop; the phone cannot read
the files yet, so it shows neither the setting nor a number). The number
is 0 unless "Pages visited" is on in Settings › eubrowser.

Files: `ui-core` `widget/Widgets.kt` (`visits`, `siteOf`), 
`widget/WidgetSettingsDialog.kt`, `panel/WidgetPanelContent.kt`,
`panel/PanelCard.kt`; desktop `DesktopWidgets.kt`, `HomeAdapter.kt`. Tests:
`WidgetVisitsTest`, `BrowserUseFilesTest`. Compiles for phone and desktop;
the tile's look has never been seen on screen.

SWITCHING TO TIME (when the signed extension exists): add an `active` row
kind (site, start, end) to the outbox; make `site:<name>` metrics DURATION
totals of those rows; relabel the setting "Time spent". The tile, the
reset choices and the storage stay as they are. Until then the label says
visits and must not say time.

## What a browser holds — the catalogue

Available now from Firefox's own stores (no code inside the browser):

| Kind | One row is | Exported |
|---|---|---|
| visit | a page opened (history) | yes |
| download | a download started | yes |
| bookmark | a bookmark made | yes |
| session | a stretch eubrowser was open | yes |
| blocked | trackers blocked that day, by type (Firefox's own daily count) | yes |
| search | a search typed in the address/search bar (form history) | not yet |
| form entry | a value typed into a site's form field (form history) | not yet — sensitive |
| login use | a saved login used: site, when, how many times (never the password) | not yet — sensitive |
| permission | a site granted camera / location / notifications | not yet |
| cookies | which sites hold cookies, since when | not yet |
| open tabs | tabs open at each close (session store) | not yet |

Needs the signed extension (events the browser sees but does not keep):
time with a site in front (active tab + focused window + not idle), tabs
opened and closed, media playing time, time to first return to a site.

Never: page contents, keystrokes, passwords, private windows.
