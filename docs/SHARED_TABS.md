# Shared tabs

Jim, 2026-11-24: any family app's tab can be dragged into any other, pinned
there, dragged back; the content stays the same, the tab area is shared.

Everything marked *run* was run on 2026-11-24 in a private headless GNOME
Shell 50.1 (2880×1800, scale 2, its own HOME, buses and X server), never in
Jim's session. The prototypes are in `~/.cache/eu-tabs-proto` (throwaway).

## 1. The answer

It can be done. The page is never moved into the other program. **The app the
tab belongs to (the owner) keeps running and drawing it in its own window,
without a frame; that window is laid exactly over the page area of the other
app (the host).** The host's strip shows the tab. To the eye it is one window.

Two ways of laying it, one protocol:

- **By a small GNOME Shell extension of ours** ("glued"): in principle any app
  in any app, Wayland or X11 (run: an X11 guest on a Wayland host). Needs
  Jim's yes: it is a new thing to install, runs inside the desktop shell, and
  needs a look at each GNOME release.
- **By the owner's window following the host's** ("follows"): no install, but
  only between programs on XWayland (all our JVM apps today), and it trails
  while the host is dragged.

Where neither works, the tab is a **link**: pressing it brings the owner's
window forward. A Wayland program cannot place its own windows nor know where
others are; without the extension nothing can glue to eubrowser, eumail or
euoffice while they run on Wayland.

## 2. The candidates

| | glued (extension) | follows (X11) | X11 reparent / XEmbed | drawn (pictures + input) | in one process | HTML by a private protocol | nested compositor |
|---|---|---|---|---|---|---|---|
| State | *run*, works | *run*, works | reparent *run*, **fails**; full XEmbed not run | *run*, works | not run | page access *run*, no HTML app built | not run |
| Which pairs | all (X11 on Wayland run) | JVM ↔ JVM | JVM ↔ JVM (and Firefox on X11) | JVM page in anything; a Mozilla page poorly | JVM ↔ JVM | any page rewritten as HTML, in eubrowser / eumail | Wayland guests in a JVM host |
| Wayland | yes | XWayland only | XWayland only | yes | yes | yes | yes |
| HiDPI | native | native | native | host and guest must agree on pixels | native | native | scale to be carried |
| Keyboard | native | native (*run*: typed) | **lost** | typed letters *run*; the rest by hand | native | native | by hand |
| IME, accessibility, clipboard, drag inside | native by design, not run | native by design, not run | not run | **each to be built; accessibility: none** | native | native | each to be built |
| Latency | none added | none to content; placement trails | none | see §3 | none | not measured | not measured |
| Host crash | owner's window stays by design | owner's window stays (*run*) | window gone, process left (*run*) | owner stays | all die | owner stays | guest loses its display |
| Security | host never sees content | host never sees content | host can read it | host process holds pixels and keys | **host process runs the other app's code: not allowed, §5** | content lives in the browser | host holds pixels |
| Effort (estimate) | 2–3 weeks | 1 week | none worth it | 3–5 weeks for something good | not wanted | every screen again | months |

"Window glue" by a client alone is impossible on Wayland: no client can set or
read positions. The extension can, because it runs in the compositor.

## 3. What was run

**Glued.** Host: Mozilla's own Firefox 160 on Wayland. Guest: a Compose window
on XWayland. The same code an extension would hold was injected into the
private shell; no extension was packaged. Dragged by its strip 200 px: 87
frames painted, 0 with any gap between the two frame rectangles; widened
200 px: 96 frames, 0 gap (the rectangle is the compositor's; an X11 guest's
redraw can arrive a frame later, not measured). Maximise and back by double
click: the guest follows. Focus goes to whichever half is clicked.
`hide_from_window_list()` takes the guest out of Alt-Tab and the overview; the
overview then shows the host without the guest's page. Minimising needs its own
line: an undecorated guest refused `minimize()`.

**Follows.** Undecorated guest, transient for the host, following the host's
bounds: 54 of 120 frames off while dragging, 90th percentile 5 px, worst 29 px;
typing reached the guest. Host killed: the guest stays as an ordinary window.
Both still show in Alt-Tab, and minimising the host did not minimise the guest
(the follower has to do it).

**Reparenting.** A Compose window inside another Compose window's canvas, and
inside Firefox on XWayland: pictures and mouse work, keyboard does not (no key
reached the guest; in the JVM host none reached the host afterwards either, in
Firefox the address bar still took keys). The likely reason: mutter gives the
keyboard to top-level windows only. The guest's menu opened in the wrong place.
Killing the host lost the window while its process lived on. Rejected.

**Drawn.** A Compose scene drawn straight into shared memory (2400×1500, in
software), input over a Unix socket. Machine fairly idle: typing 12 ms (that
run's letters did not land, so it is a redraw figure), hover 15 ms, scroll 17 ms
(p95 22); event to drawn in a Compose host 19 ms (p95 25). A second run with the
machine busy, letters landing: typing 62 ms, scroll 37 ms, hover 27 ms. In an
**unmodified Firefox tab on Wayland**, as a privileged `about:` page with a
canvas: scroll 31 ms (p95 38) in plain JavaScript; clicking and typing worked.
Memory: a bare guest 163 MB, a frame 14 MB, the Compose host 560 MB (it copied
every frame). The other way (Firefox's `drawSnapshot` of a 1200×627 page at
scale 2): 19 ms a picture (p95 33), with input still to solve.

**A privileged page in eubrowser.** `about:eutab` registered by a layer module
without the "safe for untrusted content" flag, its files on a `resource:`
name. A web page tried `fetch`, an iframe, `window.open`, a script tag and
navigation: every one was blocked. (WebExtensions' screenshots not tried.)

**Drag.** JVM program to JVM program, with a custom kind
(`application/x-eu-tab`): the drop arrives with its data. A Firefox tab dropped
on a JVM window: the drop arrives, with a Firefox-only kind. **A JVM tab dropped
on Firefox on Wayland: did not arrive**; nor did a control (Firefox on X11 to
Firefox on Wayland), so it may be mutter or the virtual pointer. Must be tried
by hand. A drop on nothing was not told to the JVM program for at least 8
seconds. (The prototype's drag also carried text; the real one must not, §4.)

**Title bar** (§7) and **window memory** (§8) are below.

## 4. The protocol

Built: `eu-desk` `TabWire.kt`, `TabLender.kt` (owner), `TabGuests.kt` (host),
`SharedTabsTest.kt`. Plain rules; no app calls them yet.

- A tab is an `eu://` link into its owner, an id of the owner's, and a title.
- **One owner, one place.** The owner keeps the state and the window. A tab is
  at home or lent to one host; its place in the owner's strip says "in
  eubrowser" and pressing it brings it home. So a note is never open for
  editing twice: it is open once, in eumeter's process, wherever it is shown.
- **Offer and take.** Beginning a drag (or "Move to…") makes a *ticket*: random,
  one use, 60 s. The drop target sends it to the owner (`take`); the owner
  answers with a *lease*. No ticket, no tab: no family app can pull a tab the
  person did not hand over.
- **Living.** The host says `here` every 5 s; a lease lapses after 15 s.
  - Host closes: every tab goes home. Host crashes: the lease lapses, home.
    Host freezes and returns: its old lease is refused, its tab goes.
  - Owner quit: the tab comes back to the owner (§11, `TabLender.OnQuit`).
    Owner crashes: the host's tab goes. A **pinned** one stays asleep in both.
    Pressing it starts the owner and wakes it by the key made when it was pinned
    (works for that host only).
- **Back**: dragged back, closed in the host, or pressed in the owner.
- **How shown**: each side says what it can (`glued`, `follows`, `drawn`,
  `link`); the best both know is used; `link` always is.
- **What a drag carries**: `application/x-eu-tab` alone (owner, tab, ticket).
  Never text or a URL, so a web page it is dropped on by mistake gets no text.

**Finding the drop target.** The strip takes drops of that kind; nothing else
needs to be known, and no window positions. A drop outside any strip leaves the
tab where it was (§3: the program is not told in time to do more). Beside the
drag, always: the tab's right-click "Move to…", listing the family apps that
answer `hello` with `tab`. It works on every desktop and needs no drag.

## 5. Security

- eumeter never has internet. Glued and follows put no eumeter content in
  another process. With eubrowser as host, web pages get no element, URL,
  message or port belonging to the tab.
- The socket folder is 0700: only the person's own programs, as today. Any
  program running as the person can already read the files; tickets keep family
  apps honest, not a hostile program out.
- **No hosting of app code in another app's process**: euweather's or
  eumessages' code inside eumeter would give eumeter's process the network, and
  eumeter's code elsewhere would open the record twice.
- Glued: the extension must take a window only when owner and host both asked
  over the session bus and the callers' process ids own those windows.
- eusafe lends nothing.
- A web page in eumeter's strip is eubrowser's window over it; eumeter's process
  neither loads nor sees it.

## 6. Stages

Each useful alone; none changes what works.

1. **Done here**: protocol and window memory, in eu-desk only.
2. **Link tabs + "Move to…"** (about a week). Each JVM app's strip (eu-look
   `FamilyTabs.kt`) shows guest tabs, pins them, sends and takes back.
   Files: `desktop/…/ui/App.kt` (strip), `eufiles-desktop/…/Main.kt`,
   `euview-desktop/…/Main.kt`, `euweather-desktop/…/Main.kt`,
   `eumessages-desktop/…/Main.kt`, `eutime-desktop/…/Main.kt`: socket op `tab` to
   `TabLender`/`TabGuests`, a 5 s timer, pins in the app's own settings. New
   `eu-desk/…/TabDrag.kt` (the AWT kind). Weather as a shortcut in eubrowser is a
   tile on its new-tab grid that opens an `eu://euweather/…` link.
3. **One bar** (§7): `eu-desk/…/WindowFrame.kt` + `eu-look/…/EuTitleBar.kt`, then
   one app at a time, eufiles first.
4. **Follows**: JVM pages inside JVM strips. `eu-desk/…/WindowFollow.kt`, an
   undecorated page window per lent tab in each owner. First pair: euview in
   eufiles (a file seen where it came from), then a eumeter note.
5. **eubrowser and eumail in the protocol**, as link tabs:
   `eubrowser/desktop/layer/tabs/EubrowserTabs.sys.mjs`,
   `eumail/desktop/layer/ui/EumailTabs.sys.mjs`, the same JSON; pinned tabs
   across. First test by hand: a JVM tab dropped on Firefox on Wayland.
6. **Glued** (Jim's yes needed): `eu-desk/gnome-extension/eu-tabs@eumeter.com/`
   (`metadata.json`, `extension.js`), off until turned on, installed by
   `install-desktop.sh`. Then every pair: eumail in eubrowser, a note in a
   meeting's tab, weather in eumeter, euoffice anywhere.
7. Only if the extension is refused: **drawn**, for JVM pages in eubrowser.

## 7. Tabs and title bar in one (JVM apps)

Tried and works on GNOME 50 / XWayland: `Window(undecorated = true)` with our own
bar that asks the window manager through X client messages. JNA is already in
eu-desk; nothing to install, no other Java.

| | How | Run |
|---|---|---|
| Move | `_NET_WM_MOVERESIZE` 8, after 8 px of travel so tabs and double click still work | moves, snaps to the top (maximise), tiles to the left edge, drags off again |
| Resize edges | 6 dp strips inside each edge and corner, `_NET_WM_MOVERESIZE` 0–7 | right edge only |
| Double click | maximise / restore | yes |
| Right click | `_GTK_SHOW_WINDOW_MENU`: GNOME's own window menu | yes |
| Shadow | mutter draws it for an undecorated window | yes; corners round, 15, at all four since 2026-12-20 (eushell corners.js, FAMILY_UI.md §20) |
| Buttons and order | `org.gnome.desktop.wm.preferences button-layout`, `action-double-click-titlebar`, `-right-click-`, `-middle-click-` in the same schema | read only; no buttons drawn |

`button-layout` answered `appmenu:close` (close alone) when read; an Ubuntu
session may override it, so the app must read it inside the session, and follow
its changes.

Not the way:
- **JBR custom title bar**: JBR 21 has the classes, but the apps package Temurin
  17, so it would mean changing every app's Java; not run on Linux.
- **Frame without a title** (`_MOTIF_WM_HINTS` border only): mutter draws the
  title bar anyway (run, two values).

eumeter's bar is full, so it keeps the system's, as Jim said.

## 8. Window memory

Run on the old code: **every start put the window one title bar lower**
(y = 100, 119, 138, 157, 176) because AWT reports the inside of the window while
placing its frame. An app started hidden (a tray app) also grew by a title bar,
and one left maximised lost its place when un-maximised.

Now (`WindowMemory.kt`, `X11.frameRect`): the X server is asked where the frame
stands; the place is set, compared and corrected. Run: five reopenings at the
same spot; maximised reopened maximised and un-maximised to the same size and
place; minimised before closing; hidden start, twice; a corner left on the
screen brought into view; a bigger monitor gone, with the kept place untouched
until the window is moved. The first start after the update may sit one title
bar lower, once (the old file held the other number).

To wire (not done; those files are others'):

| App | Where | What |
|---|---|---|
| eumeter | `desktop/…/Main.kt` 105–140, 148–155, 176–218 | Its own older copy of the same approach (the fault is in how AWT is read there too). Replace with `WindowMemory.follow(awt, "eumeter", first = …Prefs…)`; start Floating and let it maximise. |
| euweather | `euweather-desktop/…/Main.kt:123` | first size 600×900 is taller than this screen's 868 (GNOME trims it) |
| eutime | `eutime-desktop/…/Main.kt:197` | 560×860: the whole height at first; 560×760 is kinder |
| eufiles, euview, eumessages, eusafe, eusync | `follow` is called rightly | nothing; hidden windows are handled inside now |
| eubrowser | Firefox's own memory | nothing |
| eumail | `EumailUi.sys.mjs` keepSize | nothing |
| euoffice | Collabora's `qt/TabbedWindow.cpp:43`, `StandaloneWindow.cpp:60` | sets a size; a search found no saving of it: a layer edit (on Wayland size and maximised only, never a place) |

**Opened there, not moved there (2026-11-27; Jim: "works ish but only after
flashing in a different place and size first").** Cause: the window was made
at the app's default size and the window manager's place, shown, and only then
set and corrected (2–3 frames seen); and AWT on XWayland maps a window by its
own guess of the title bar (XWM.guessInsets: 37 px under GNOME), then corrects
to what it really uses (0) once on screen, moving and resizing it. Now: every
app gives `WindowMemory.opening(app, …)` to its Compose WindowState (size,
`WindowPosition` absolute, placement Maximized when left maximised; the floating
size kept), so AWT maps the window there; the insets AWT settled on last time
are handed to it as its guess (`seedInsets`, `--add-opens sun.awt.X11`, now in
every launcher); the difference between what AWT was asked for and where the
frame stood is learnt at each opening and kept as `asked.titled.*` /
`asked.bare.*` beside the place (an app with nothing learnt borrows a
sibling's); the post-show check only acts when off. A window opened maximised
is put back at its floating place on the first un-maximise (GNOME keeps only
its size). A tray app's window shown again comes back see-through
(`_NET_WM_WINDOW_OPACITY`) until it stands right, since AWT still moves it on
re-mapping.

Run in the private headless GNOME (50.1, 1440×900 at scale 2, JVM uiScale 2),
every frame rect mutter gave each window from creation, polled every 2 ms,
counting only frames actually visible. Before: eufiles (own bar) 2 visible
geometries per start (1100×820 default, then the kept one); eutime (title bar)
3 (default, a title bar off, kept). After, 3 starts each: eumeter, eufiles,
euview, euweather, eutime, eumessages, eusafe, eusync each 1 (the kept one)
from the first start; maximised: 1 (maximised), un-maximise lands at the kept
place and size. The one start that still moves: the very first start of the
first titled app after this build, before anything is learnt (AWT's guess).
Shown again from the tray (eusync, 5 times): AWT still moved it 0–4 times,
always see-through; the first visible frame was the kept one, 0.2–0.9 s after
mapping (the price of the veil).

On Wayland no program can choose its place; eubrowser, eumail and euoffice can
remember size and maximised, GNOME places them.

## 9. Not tried

IME (Japanese) in any of them; accessibility; a real touchpad or a real second
monitor; fractional scales; euoffice (Qt) as guest or host; glued between two
Wayland programs; full screen (euview) with the new window memory; hiding and
showing a running window again (only a hidden start was run); Ubuntu's own
shell extensions beside ours.

## 10. Questions for Jim

1. A small GNOME extension of ours ("glued")? It is what makes eumail in
   eubrowser, and anything on Wayland, possible. Without it: JVM apps in each
   other, and link tabs elsewhere.
2. When the owner is quit while a tab is lent: the tab sleeps or goes with it
   (as first built), or the owner stays running for that tab?
3. May a eumeter note be pinned in eubrowser across restarts (its title then
   sits in eubrowser's settings), or only for the session?

## Jim's answers (2026-11-25)

1. A GNOME Shell extension of ours: yes, named **eushell** if it needs a name.
2. An owner app quit while one of its tabs is lent: the tab goes to another window of that app when one is open, else into
   its own window, minimised. Provisional: to be revisited with people's feedback.
3. A eumeter note may stay pinned in eubrowser across restarts (its title then sits in eubrowser's settings).

## 11. Built on 2026-11-25: euview in eufiles, eushell, one bar

Run in the private headless GNOME, the two real programs with a HOME of their
own (compiled classes, not installed packages):

- **Opening there**: eufiles' "Open with…" has "euview, in a tab here" under
  euview, beside every other app; plain opening still follows the person's
  default. euview is started for it without a window of its own (`--wait`).
- **Both ways**: "Move to eufiles" on a euview tab (and in a file's ⋮), drag out
  of either strip into the other, "Move back to euview", ✕ (closes the file;
  unsaved asks, in euview's own window). Unsaved typing went there and back.
- **Glued** (eushell on): 0 of 84 frames off while the host was dragged; one
  entry in Alt-Tab; minimised and back together.
- **Follows** (eushell off, or turned off while a tab is lent): 37 of 83 frames
  off, worst 2 px; two programs on XWayland only.
- **Ends**: eufiles killed → the tab is an ordinary euview window after the lease
  (glued: 15 s; follows: 4 s). euview killed → the page goes, a pinned tab
  sleeps and wakes. euview quit with a tab lent → its own window, minimised
  (`TabLender.OnQuit`, the one place the choice is made).
- **Pin** survives both programs' restarts (`~/.config/euview/pins.json`, eufiles'
  own settings).
- **eushell** refused a program that is not of the family, and a family program
  naming another program's window, as page and as host. The test copy had one
  more path in its list (the test's `java`); the real one lists the installed
  programs only.
- **One bar in eufiles**: move, double click both ways, right-click menu, right
  edge, buttons; switched to the system's title bar and back by a tab's
  right-click menu. The window is made again for it: lent tabs go home first.

Known:
- A guest's page is a window, so what eufiles draws over its page area (a menu
  or dialog opened from its side list) is under it while a guest is in view. The
  tabs' own menus and drags make it stand aside.
- A narrow eufiles (under 840 dp) opened its side drawer by itself when the
  window was shrunk across that width. Seen in the run, in ui-core's drawer;
  not touched here.
- euview shows its own strip from two tabs on, so one lone file is moved by its ⋮.
  (2026-11-26: the strip is always there now, with its +, from one tab.)
- eushell has not been run with a Wayland guest, or on Ubuntu's own session.

Installing eushell (Jim): `eushell/install.sh`, log out and in,
`gnome-extensions enable eushell@eumeter.com`. Off: `gnome-extensions disable
eushell@eumeter.com`, then `eushell/uninstall.sh`.

## 12. eumail as a tab of eubrowser (2026-11-29)

Jim: "would like to be able to pin it to my eubrowser so i can keep workflow that came from
gmail but then its locally available and has all the great thunderbird/eumail features." Then:
"i meant can be pinned or not pinned like normal firefox tabs, just can be a tab in eubrowser,
including if that tab is pinned."

- **What it is.** The real eumail (Thunderbird with our layer, its own program, profile and main
  window). eubrowser's Tools menu and a tab's menu: "Open eumail in a tab". That opens an
  ordinary tab where a new tab goes, `about:eumail` (eubrowser's own page,
  `eubrowser/desktop/layer/tabs/`), with eumail's icon; eumail has one window, so one tab: asked
  again, the open one comes forward. It is a tab like any other: pinned and unpinned with
  Firefox's own pin, moved, dragged to another window. While it is the tab open, eushell lays
  eumail's main window over the page area of the window the tab is in and gives it the keyboard;
  another tab, a menu or panel of eubrowser's, or the address bar's list, and it steps aside. The
  window is the same window: its folders, tabs, writing panes and settings are eumail's as they
  are. Its own window buttons are hidden while it is in the tab (`eu-lent`).
- **Ends.** Only the tab closing (or the window holding it closing), and eubrowser quitting or
  crashing, give eumail its own window back, where it was, maximised if it was. *(Since §16 closing the tab closes
  eumail; since §25 the window closing or eubrowser quitting does too; only a crash still gives it back.)* Pinning,
  unpinning, moving and dragging change nothing for eumail. eumail quit while in its tab: the tab
  says so, with "Open eumail"; choosing the tab starts eumail when it isn't running.
- **Restore.** Firefox's own session brings the tab back as it was: pinned (as Firefox always
  brings pinned tabs back) or unpinned (as Firefox brings every tab back with "Open previous
  windows and tabs" on). The mark that says the tab is eumail's travels with it in the session,
  so a restored tab not yet loaded is known.
- **Limits, as they are.** eumail's own dialogs and new windows open over it as windows of their
  own; single keys typed into eumail are its Gmail keys.
- **Words.** eubrowser ↔ eumail: `$XDG_RUNTIME_DIR/eu/eumail-tabs.sock` (served by
  `eumail/desktop/layer/ui/EumailTabs.sys.mjs`; `lend` → a key, `back`), a connection held open
  while pinned; its end is the lending's end. Each ↔ eushell: eushell's own socket,
  `$XDG_RUNTIME_DIR/eu/eushell.sock` (same JSON as its bus door; a Mozilla program has no bus to
  ask on), each naming its own window by title (Wayland windows have no id), eushell checking the
  asker's program by the kernel's word for the socket's other end.
- **Security.** Nothing of eumail goes into eubrowser's process and nothing of a page reaches
  eumail: two programs, two windows. `about:eumail` has no "safe for web content" flag: a page
  could neither fetch, frame nor open it (run).
- **eushell changes.** The socket door; windows kept while they live (found by title once, then
  followed); the page's own place kept and given back when lent ends; a going window never touched
  again (a move of a window being closed brought the test desktop down once; fixed and run again);
  a Wayland host's inside is its frame (its own bar is inside it); the guest takes the keyboard when
  the person chose its tab.

Run first as a pinned-only tab (private headless GNOME 50, Firefox 161 and Thunderbird 161
copies, private HOME and profiles, a made-up POP account): laid exactly over the page; one Alt-Tab entry; another tab hides
it, the eumail tab shows and focuses it; keys typed reach eumail; eubrowser dragged, eumail follows;
eubrowser's menu opens over it and it steps aside, then back; unpin, eubrowser killed, eubrowser
quit: eumail back where it was each time; pinned tab kept after a restart and eumail started by
choosing it; eumail quit while shown: the tab says so, eushell lets go; eushell off: eumail stays its
own window and the tab says why, "Open eumail" once it is on again shows it here. The JVM pair
(euview in eufiles) run again over eushell's bus door: all as before.

Run again as an ordinary tab (same private desktop): Tools › "Open eumail in a tab" opens an
unpinned tab where a new tab goes, eumail in it; pinned, unpinned, reordered: still there; dragged
to a second eubrowser window (Firefox's own "move to new window"): eumail over that window; the
tab closed (here with its window): eumail its own window where it was, eushell holding nothing;
eubrowser quit with the tab unpinned and with it pinned: eumail its own; started again, the tab
back as it was (unpinned with "Open previous windows and tabs" on), and eumail in it as soon as
the session shows it; eumail quit while in its tab: the tab offers to open it, and choosing the
tab again starts eumail and shows it; a menu of eubrowser's over it: it steps aside. Two bugs
found on the way and fixed: a timer nobody held was collected before it fired (eumail started
from the tab never came), and a tab the session brought back already chosen never asked for
eumail.

Not run: Jim's real profiles; IME; eumail's own new-window
dialogs (they open as windows of their own, over it); the X11 (non-Wayland) Firefox.

## 13. Every family app's tabs, and euhome on the desktop (2026-11-29)

Jim (2026-11-29): any eusuite app's tab into any other's strip, a browser tab in
eumeter or eumail and the other way, eubrowser and eufiles; euhome as the neutral
"head of the family" window on the desktop.

### What is built

- **One door for tabs in every JVM app** (eu-desk `TabDoor`): the `tab` op on the
  app's family socket answers `offer` (a dropped or moved tab), `list` (its own
  tabs that may go) and `give` (send one of them to a named host), then the owner
  ops (`TabLender`) and the host ops (`TabGuests`) as before.
- **Owners** (eu-look/desktop `OwnerTabs` + `OwnerPages`): an owner keeps its page
  in a window of its own, undecorated, laid by eushell over the host's page while
  the guest tab is the open one there. Closing it there closes it; giving it back,
  or the lease running out (the host crashed), bring it home. *(The host quitting closed it since §25.)*
- **Hosts** (eu-look/desktop `HostTabs`): guest tabs in the family strip, kept
  (pinned) guests in the app's own settings file `~/.config/<app>/guests.json`,
  never in the record.
- **Drag between programs** (eu-look/desktop `TabDrag`, eubrowser
  `EubrowserFamily.sys.mjs`): X11 → Wayland drag-and-drop does not cross, so a
  tab dragged out of a strip is followed by the pointer and, on release, eushell's
  new `under` op says which family window is under it; the tab is then offered to
  that app over its socket. Firefox reports a drop onto an X11 window as
  "cancelled": the pointer's place decides, and Escape never tears a tab off.
- **eushell** (version 2): `under`, `windows`, `raise`; windows found by the
  `newest` window after a known `stable_sequence` (titles collide: every Firefox
  window is "Mozilla Firefox" at first); a lent page is laid again whenever it is
  shown, moved or resized.
- **Move to…** beside every drag: eufiles' tab menu, eumeter's guest tabs,
  eubrowser's tab menu ("Move to" ▸ app, "Back to <owner>").
- **euhome-desktop** (new module): a one-bar window, its "Family" tab lists every
  family app (running or not, its windows, its tabs that may go) with Show / Open,
  per-window Show (eushell `raise`), per-tab "Bring here", "Bring its tabs here";
  any app's tab may be dragged into its strip. euhome's own mark, the same file as
  the phone's (`euhome/art/euhome-icon.png`, copied unchanged). The phone app id
  `com.eumeter.eulock` is untouched.

### Each pair, tested live in the private desktop

| Pair | Result |
|---|---|
| eubrowser tab → eumeter (Move to, and a real drag) | works: laid over eumeter's page, hidden on eumeter's own tabs, back by menu or drag, closed in eumeter closes it, eumeter killed → home within the lease |
| eufiles folder tab → eubrowser (give, and a real drag) | works: laid over eubrowser's page, hidden when another tab is chosen, closed in eubrowser closes it |
| eufiles guest dragged out of eubrowser onto eufiles | works (needed the "cancelled" fix above); eufiles keeps its last tab when its only tab is lent, and the tab coming home then is that tab, no second copy |
| eubrowser tab → eufiles (drag) | works |
| eubrowser tab → euhome, eufiles tab → euhome (give / Bring here) | works |
| euview, euweather, eutime, eumessages, eubooks, eumail | see §14 |
| euoffice | see §14 |
| eusafe | lends nothing and hosts nothing: its windows hold secrets and its process stays apart (one runtime shared only within safe groups); a stranger's window laid over the vault would also hide its lock |

### Install (Jim's own session)

`./install-desktop.sh eumeter euhome eufiles euview eubrowser eumail`, then
`eushell/install.sh`, log out and in, and `gnome-extensions enable eushell@eumeter.com`.

## 14. The rest of the family (2026-11-29, second stage)

### Apps of one page: euweather, eutime, eumessages, eubooks

eu-look/desktop `OnePageTabs` + `OnePageStrip` + `OnePageLent`, the same in all four:

- **Host.** Another app's tab goes into a strip over the app's page; the strip is there only
  while it holds one (one page, no strip: the plain case stays plain). The app's own page is
  the strip's first tab; choosing it puts the guest aside. Kept guests: `~/.config/<app>/guests.json`.
- **Owner.** The app's one page is its one tab (`list` / `give` on its socket, the strip's own
  tab dragged out or "Move to…", euhome's "Bring here"). Lent, the page is drawn in a window
  of its own laid over the host's page, and the app's own window steps aside until it comes
  home, so the page is never drawn twice (eutime's clocks and engine now live as long as
  eutime, not as its window). Given back, or the host closed: the app's window again. Closed
  there: as the app's own window closing (euweather to its tray, eumessages keeps listening when
  set to, eutime and eubooks quit as their windows' close always did).
- Its link is the app itself (`eu://<app>/page`), not the place or book on screen.

### euview as a host

Its strip (always there) takes other apps' tabs too (`Guests` in euview-desktop Main.kt, eu-look
HostTabs); its own tabs lend as before (Lending.kt), now dragged out across programs as well (`me`).

### eumail lends itself to any family app

`EumailTabs.sys.mjs` speaks the family's tab words on its door (`eumail-tabs.sock`, which eu-desk
TabDoor and eubrowser now name as eumail's door for tabs). eumail's one tab is its main window,
Thunderbird's own tabs inside it: `give`, `take` → lease, `here` (15 s, else it is its own
window again), `place`, `pinned`, `wake`, `back`. Its gear has "Move to <app>" for every app
taking tabs. Closed in the host, eumail stays running, its window minimised. It hosts no other
app's tab (Thunderbird's strip stays Thunderbird's).

### The first drag after a give (eubrowser)

Cause, reproduced: a Wayland drag let go over an X11 (Java) window that does not answer the drop
never ends; Firefox hears no `dragend` until the next click, so nothing moved. Fix
(EubrowserFamily.sys.mjs, eushell `under` now also says `button`): while a tab is dragged,
eushell is asked whether the button is still down; once it is up and no `dragend` came within
0.4 s, the tab is placed by where the pointer is (another family app: offered there), and
Firefox's open drag session is ended. Over eubrowser itself or over nothing of the family,
Firefox's own ending stands (reordering tabs unchanged).

### euoffice

Not lent when this was written; since 2026-12-16 it is: §33.

### Tested live in the private desktop (second stage)

| Pair | Result |
|---|---|
| euweather page → euhome | laid; euweather's own window steps aside; euhome closed → euweather's window again |
| eubrowser tab → euweather | laid under euweather's new strip; its own tab puts it aside; closed in euweather closes it in eubrowser |
| eutime page → euhome, eubooks page → euhome | laid |
| eubrowser tab → eumessages | laid |
| eumessages page → euview | laid (euview as host) |
| eumail → eumeter | laid over eumeter's page; closed there → eumail's own window, minimised |
| eufiles guest dragged out of eubrowser right after the give | home, three runs of three (was failing) |
| tab reordered inside eubrowser | unchanged: one window, order changed |

## 15. A drag that shows where it can go (2026-12-01)

Jim: "i try to drag a eumail tab, the only tab open, into browser, but not any feedback of being
draggable and droppable"; "eumail itself the tabs arent there … want a new tab button like all the rest".

- **Causes.** (1) Thunderbird never starts a drag of its first tab (`tab.canClose` is false for it), so
  eumail's only tab could not be dragged at all: no picture, nothing. (2) Every cross-program drag was
  decided only after the button came up, by eushell's `under`; nothing in the target ever knew a family
  tab was coming, so nothing showed it, and with eushell absent (Jim's session: copied, never loaded)
  nothing happened at all. (3) The strip itself: Thunderbird collapses it with one tab whenever
  `mail.tabs.autoHide` is on, and it has no + at all.
- **The family's drag type** `application/x-eu-tab`: a drag of eumail (any tab of its strip, the first
  too) carries the family's drag words `{v, owner:"eumail", tab, ticket}` (a ticket of eumail's door, a
  minute long, once) and is shown as the tab itself under the pointer. eubrowser's strip, seeing that
  type from another program (a drag with no source node in eubrowser: never a page's, never its own),
  accepts it as Firefox accepts its own tabs: the drop cursor and Firefox's own insertion marker where
  it would go; dropped, it takes the ticket at eumail's door and the tab goes where the marker stood.
  A Wayland drop between two Wayland programs: eushell is not needed for any of it (Gecko carries the
  type between programs in its custom-types flavour). With eushell, eumail is laid over the page as
  before; without it, eubrowser's own eumail tab opens there and says that eumail shows in it only with
  eushell, meanwhile in its own window. Let go over eubrowser's page area, or over a Java app, eushell's
  `under` decides as before (eumail waits a moment over eubrowser, so a drop eubrowser took is never
  offered twice; a tab whose ticket was taken is never torn off).
- **Security.** What travels is the ticket only, useless without eumail's socket (0600, in the person's
  runtime folder); nothing of a page goes to eumail and nothing of eumail into a page.
- **The strip** (EumailTabs.sys.mjs `attach`, eumail-chrome.css): always there, also with one tab; a
  round + after the last tab, the family's 26 px. It opens a new folder tab of the folder shown, in
  front: exactly Thunderbird's own "Open in New Tab" on a folder (`tabmail.openTab("mail3PaneTab",
  {folderURI})`); over a mail's tab, that mail's folder; with nothing shown, the default Inbox.
  (Thunderbird's Ctrl+T stays "Get messages"; no new key.)
- **Not done.** eubrowser's tabs into the Java apps still show nothing until let go (the Java side would
  have to read Gecko's custom-types flavour through XWayland); eumail hosts no other app's tab, so
  nothing over eumail shows an accept, rightly.

Tested live in the private desktop (headless GNOME 50, private HOME and runtime folder, copies of
Firefox 161 and Thunderbird 161, a made-up POP account), eumail's only tab dragged to eubrowser's strip:

| eushell | Seen | Ends |
|---|---|---|
| on | the tab under the pointer; a no-drop pointer over eumail; over eubrowser's strip the insertion marker after its tab | eumail's tab in eubrowser at the marker, eumail laid over the page, one tab only |
| off | the same | eubrowser's eumail tab at the marker, saying eushell is needed; eumail keeps its tab |
| off, a second (closable) eumail tab | the same | eubrowser's eumail tab chosen; eumail keeps both tabs (no tear-off) |
| on, let go over eubrowser's page | — | eumail laid there (eushell's path, unchanged) |

The strip: one tab and the + after it; the + opened a tab of the same folder; `mail.tabs.autoHide` on
with one tab left: the strip stays.

## 16. One row of tabs, icons, the orb, closing means closing (2026-12-01)

Jim: "when one tab is in another, like eumail in eubrowser, shouldnt have its own tab row in addition"; "tabs
between other devices should have icon same way browser tabs do … ideally also notif orb"; "closed a browser tab
beside a eumail tab and the space is now dead"; "if i close eumail tab and none others open it means i wanted eumail
fully closed"; "eubrowser tab font seems different from like eumeter".

- **One row.** New tab words (eu-desk TabWire): a host asks `take`/`wake`/`lend` with `mirror`; an owner with tabs
  inside its page (eumail: Thunderbird's) then says them, `tabs {tab, lease, tabs:[{id, title, on, fixed}]}`, on every
  change, and hides its own strip while lent so (`eu-mirrored`, eumail-chrome.css). The host shows each as a tab of its
  own strip; choosing one is `pick {sub}`, closing one `shut {sub}`, "New eumail tab" (the tab's menu) `new`. eumail's
  first tab, which Thunderbird never closes, has no ✕ while others are there (`fixed`). eubrowser: both of its ways in
  (about:eumail and the family's about:eutab) share one mirror (EubrowserTabs `mirror`); the Java hosts: HostTabs (each
  of eumail's tabs a strip entry `<guest>#<sub>`). A Java guest was already one page with no strip of its own.
  *The owner closes the tab that is in view here* (2026-12-14; eumail's composer written in a tab of its own, and
  Send): `mirror` brings the owner's open tab into view before it removes the one that went. Firefox alone chose the
  tab to the right, a site, and the person was out of the app they were writing in (eubrowser's `mirror_test.py`).
  The same day, without proof that it was the cause of a window seen out of its tab: eumail tells eushell a changed
  title only once it has stood for a tick, and eushell, told `lend` with a title its held window does not carry, lets
  that window go only when another window of the same program carries the title (a title said a moment early freed
  the window to its own place, maximised if it had been). eushell's part needs `eushell/install.sh` and a new login.
- **Icons.** A guest's tab shows its app's own icon as installed (/opt/<app>/lib/<app>.png, or the icon theme for the
  Mozilla two), as a site's tab shows the site's: eubrowser (about:eutab's and about:eumail's icon), the Java strips
  (StripExtras `guestIcon`, 14 dp, eu-look/desktop `familyIcon`). Never a changed icon. eubrowser's family strip now
  shows every tab's icon (it hid them all before).
- **The orb.** `badge {tab, lease, on}`, owner → host: the guest's tab wears eu-look's EuOrb in the ✕'s place (the ✕
  back under the pointer, as euoffice's unsaved orb; in eubrowser since 2026-12-02 over the tab's icon instead, as eumeter's
  app icons wear it, the same size pinned, hovered or not: Jim, "put the orb over the logo icon of the website") until the person chooses it. eumail says it for a new mail (Inbox
  or any folder but junk, trash, sent, drafts, templates, outbox, archive) that comes while it is lent; the host never
  shows it while eumail is the tab in view. `OwnerTabs.badge(id, on)` lets any Java owner say it; the Java owners' own signals are wired below ("The Java owners' orb").
- **Closing means closing.** `back` with `close` (the person closed the guest's last tab in the host) closes the owner
  when that was all it had: eumail quits (Thunderbird asks first about anything unsent; with another eumail window open
  only the lent window closes). The host's window closing, the host quitting or crashing still give the guest its own
  window back. *(Changed 2026-12-02, §25: the host's window closing and the host quitting close the guest too; only a
  crash gives it back.)* The Java owners already did this (euview quits after its last file, asking about unsaved work; eutime
  and eubooks quit; euweather and eumessages do what their own window's close does: the tray).
- **The dead gap (cause).** eubrowser-chrome.css fixed every unpinned tab at 120 px with `!important` (a user sheet,
  above Firefox's own rules). Firefox closes a tab by narrowing it to 0.1 px and removes it when that narrowing ends
  (its fallback after 3 s also asks whether max-width is 0.1px), so every animated close (✕, middle click, Ctrl+W) left
  the tab in the strip, hidden, for good. Now 120 px only while the tab is there (`[fadein]`); opening and closing tabs
  narrow as Firefox means them to.
- **Type.** eubrowser's and eumail's tab labels in eumeter's labelMedium: Noto Sans Medium 12 px, 0.5 px spacing,
  16 px line (desktop Theme.kt). They were in the desktop's interface face (Ubuntu Sans).

Run in the private headless GNOME 50 (copies of Firefox 161 and Thunderbird 161, private HOME, profiles and runtime
folder, a made-up POP account, new mail put into its Inbox by hand), screenshots in the scratchpad's `tabs5/`:

| Case | Seen |
|---|---|
| "Open eumail in a tab", eumail with 1 then 2 tabs | one eubrowser tab per eumail tab, titled as there, eumail's strip gone; the first without ✕; choosing the other switched eumail |
| new mail while a web tab is shown (both ways in, and euhome as host) | the orb on eumail's tab; gone once it is chosen |
| a web tab beside eumail's closed by its ✕ | the others slide into its place; with the old stylesheet (control) the closed tab stayed, 120 px wide, after 4.5 s |
| one of two eumail tabs closed in eubrowser | that tab closed in eumail, the other stays (now with its ✕) |
| eumail's last tab closed in eubrowser (both ways in), and in euhome | eumail quits |
| eubrowser's window closed, eubrowser quit, with eumail in it | eumail its own window again, running |
| eumail (2 tabs) in euhome (a Java host) | two entries in euhome's strip with eumail's icon, eumail's own strip gone, the first without ✕; choosing the second switched eumail; closing it closed that tab there |
| eushell off | eumail's tab (with its icon) says it needs eushell; eumail keeps its own strip in its own window |

Not done:
`SessionStore.persistTabAttribute` is gone from Firefox 161 (an error in the log since §12), so eubrowser's marks on
its eumail tabs do not travel with a restored session; a restored tab is still known by its page.

### The Java owners' orb (2026-12-01, later)

Each app says `badge` from a signal it already had, nothing new invented. One rule for all (eu-desk `TabNews`,
`OnePageTabs.news(newest)`): what was there before the page was lent is never news; while lent, only a thing newer than
any already known raises the orb, once (the host takes it down when the person chooses the tab and it does not come back
for the same thing); nothing left takes it down. The host never shows it while the guest is the tab in view.

| App | Signal | Orb down |
|---|---|---|
| eumessages | a message come in to a conversation left unread (the inbox's unread state, `Store.newestUnread`; quiet conversations and eumail's mail, which eumail badges itself, never count) | chosen, or everything read |
| eutime | an alarm of its own rang or a countdown ended (the notification it already posts) | chosen |
| euweather | a rain, frost or conditions notice told (DeskTelling, the person's own choice of notices) | chosen |
| eumeter | none: what it tells is its own bell and its alarms, which ring from its window or the tray wherever a tab stands (it lends its tabs since 2026-12-16, §31) | — |
| euhome | none: it hosts tabs and lends none, so there is no lent tab to wear it | — |
| eufiles, euview, eubooks | none: no signal of something new (euview's unsaved mark is not news) | — |

The app's own strip in its own window has no orb for its own tabs (FamilyTabs' own tabs carry none; not added).

### The last tab's ✕ (2026-12-01, later)

Jim: "even those last tabs can have an x to close the last window … for consistency of uses". FamilyTabs shows the ✕ on
the last tab by default (`closeLast` now true); the ✕ does exactly the window's own close: eumeter (flushes its editors,
quits), eufiles (its guests home, quits), euview (asks about unsaved work, quits after its last file), euhome (quits), and
the one-page apps' own tab while guests are in their strip: eumessages (its window close: keeps listening when set),
euweather (to its tray when set), eutime and eubooks (quit). The phone's eufiles keeps its last tab (no window to close;
its strip shows only with two). Ctrl+W on the last tab is unchanged (it does nothing). A guest's tab always had its ✕
(closing it there is §16's "closing means closing").

Found on the way (live): a host whose window hides while the app goes on (eumessages closed while it keeps listening,
euweather to its tray) left its guest's page on screen with no host around it. HostTabsPlacing now counts a hidden or
disposed window as away, like a minimised one: the guest's page is put aside and comes back with the window.


## 17. A family tab comes back working after a restart (2026-12-01)

Jim: "i just reopened it [eubrowser], a pinned eumail tab shows only 'eumail is shown here from eumail'. i want it
to work that as a pinned tab, that loads eumail".

- **Cause.** eumail had come in through the family's tab words (dragged, or "Move to"), so its tab was the family's
  guest page `about:eutab?owner=eumail…` under a lease that lives one run. Firefox 161 has no
  `SessionStore.persistTabAttribute` any more, so the marks that said "a guest of eumail's" (`eu-guest-*`) were gone
  after the restart: the tab was a dead page that knew nothing to ask. (Tools' "Open eumail in a tab", `about:eumail`,
  already came back working: it is known by its address.)
- **One way in for eumail.** A restored `about:eutab` of eumail's that is no live guest of this run (a live guest wears
  `eu-guest-owner`; a restored tab never does) is eumail's tab: when its page loads it replaces itself with
  `about:eumail` (eutab.js, so the session keeps that from then on), and eumail is asked for as for any about:eumail
  tab (EubrowserTabs `formerGuest`): started when it isn't running, taken out of its own window when it is, its tabs
  mirrored. A pinned eumail tab asks at eubrowser's start, as a pinned site loads (shown at once when chosen; hidden
  until then); an unpinned one asks when it is chosen or brought back chosen, as Firefox loads unpinned tabs.
- **Java owners.** A guest's address now also says, while it is pinned here, after its `#`, the owner's pin (its wake key for this
  host, which the Java hosts already keep in guests.json; worthless without the person's own 0600 socket; never a
  lease or ticket). Restored, the tab is known again by its address (`restoredGuest`); pinned, choosing it wakes its
  owner (`wake`, the owner started first); unpinned, or an owner that no longer has that tab: the page says so and
  offers "Open <app> here" (the owner is asked to `give` that tab here again; failing that, it comes forward in its own
  window and the page says where it is).

Run in the private headless GNOME 50 (copies of Firefox 161 and Thunderbird 161, private HOME, profiles and runtime
folder, a made-up POP account; eumail moved in with its door's `give`, the path of a drag or "Move to"), screenshots in
the scratchpad's `rs/shots/`: pinned + chosen, eumail running → about:eumail, eumail laid at once; pinned, another tab
chosen → eumail lent (hidden) at start, shown the moment the tab is chosen; pinned, eumail not running (also chosen
and not) → eumail started and laid; unpinned with "Open previous windows and tabs", eumail running and not → laid at
once when brought back chosen, and on choosing it when it came back unloaded. One eumail window, one tab each time.
eufiles' folder tab given to eubrowser: pinned, restarted → eufiles' folder laid in the tab at once; unpinned,
restarted → "testfolder is eufiles's, not shown here now" with "Open eufiles here", which brought it back. Not run:
a Java owner that no longer has the tab (the "open in its own window" line); hovering eumail's tab (the virtual
pointer raised no preview panel in the headless shell, so the hover rule is unproven; eumail did stay).

## 18. An app's tab is a page like any other; never seen on its way (2026-12-01, third round)

Jim: "on eumail desktop, thers some weirdness when it opens via having browser tab open like a window jumps open
dances around closes, id like a refresh button, or really even make the address bar still visible when an app is in a
tab view … the back button can still be meaningful"; then (through the coordinator): typing an address in the bar of an
app's tab navigates that tab, "your programs are websites like any other and smooth navigation all around", Back returns
to the app; the bar shows the app's name.

- **The dance (cause).** eubrowser started eumail for its pinned tab; Thunderbird opened its main window where it keeps it
  (maximised here), eushell then took it: unmaximised it, moved it over eubrowser's page and, the tab not being the one
  open, hid it. Each step was on screen (frames: about 0.3 s maximised over everything, 0.35 s moving, gone).
- **UNSEEN (eushell v3).** An owner started only to be a page asks eushell *before its window exists* (`lend` with
  `newest`, `after`, `unseen: true`). eushell takes the window at `window-created` and keeps its actor hidden and out of
  the window list until the page is laid; laid, a window just taken in is shown only once it stands where it is laid
  (FRESH: its frame at the place, then ~90 ms for its program to draw that size; at most 0.6 s), and while lent the
  window manager's own re-showing (after unmaximise, resize) is undone at once (`wanted`). Given up before it is laid,
  it is an ordinary window again where the desktop put it. eubrowser starts eumail with `--eu-tab=eubrowser` (the
  launcher turns it into `EUMAIL_TAB_FOR`, cleared at once); eumail asks eushell at its start and marks its first window
  lent (`eu-lent`, `eu-mirrored`) as the document is made. Not asked for by eubrowser within 20 s: its own window, shown.
  A web tab of eubrowser lent to another app asks the same way before its window is made.
- **The toolbar stays on an app's tab** (it always did; now it means something). The bar says the app's name ("eumail";
  a family guest: its owner), never `about:eumail`; Firefox's "Firefox" chip is hidden there. An address typed there loads
  in that same tab: the app is left as a site is left (the tab is AWAY: eumail is not laid over it, the tab keeps the
  eumail tab it stands for, `eu-sub`, so no second one is made) and Back comes back to it, eumail laid again. Back /
  Forward on the app use its own history first (eumail: Thunderbird's Go Back / Go Forward, which it says as `nav` with
  its tabs; words `go {sub, dir}`), then the tab's own. Reload asks the app to refresh (`reload {sub}`; eumail: Get
  Messages for the folder shown, the open mail drawn again). Closing an AWAY tab that stood for eumail's last tab closes
  eumail as closing its tab always did.

Run in the private headless GNOME 50 (copies of Firefox 161 and Thunderbird 161, private HOME/profiles/runtime folder,
a made-up POP account with five made-up threads and a Sent folder), frames every 120 ms by a test-only extension that
also logs every window's life, in the scratchpad's `mg/shots/`:

| Case | Before | After |
|---|---|---|
| eubrowser started, eumail's pinned tab not the one open | eumail's window seen ~0.65 s (maximised, then moving), then gone (`before-other-dance.png`) | no frame shows it; its actor never visible but for 0 ms inside one main-loop turn (`after-other-dance.png`, trace) |
| …the eumail tab then chosen | — | laid at once, toolbar visible, bar "eumail" (`a1-eumail-tab-chosen.png`) |
| started with eumail's tab the one open | — | first seen exactly at its laid place and size (`after-chosen2-sheet.png`) |
| an address typed on eumail's tab, then Back | — | the page in that tab, eumail hidden; Back: eumail again, Forward lit (`a23.png`) |
| Back after reading two mails / Reload | — | eumail back to the mail before; Reload reached eumail (its count went up) |

Not run live: a family guest (Java owner) tab gone AWAY and back; a web tab lent to a Java app with `unseen`; GNOME's
"… is ready" banner appeared for eubrowser's window in runs where Marionette chose tabs or opened windows while eumail
held the keyboard (programmatic focus; not seen with a person's own clicks, not established).

## 19. A lent app's notifications come from the app it is in (2026-12-02)

Jim: "when eumail or other apps are open only in another app, notifs should either come from the app its open in or be
silent if cant easily do it from within. but i think considering eusuite integration could? so then it really does act like
its a tab."

- **The rule.** An app that lives only as a tab in another family app (its page lent, no window of its own) does not post
  notifications as itself: the desktop would show a program the person cannot see. It hands each one to its host over the
  tab wire, and the host shows it as its own: titled "<app>: <what>" ("eumail: 1 new message"), named and marked as the
  host (GNOME's header says "eubrowser"), with the guest's icon in it as its tab wears. Clicked: the host's window comes
  forward with that tab chosen (the right one of eumail's tabs when it says which), and the owner is told, so it opens
  what it was about (eumail: that mail; eumessages: that conversation). Its own window back: its notifications are its
  own again.
- **Words** (eu-desk TabWire, both kinds of host): `notify {tab, lease, id, title, body, urgent, sub?}` owner → host (the
  answer's `ok` says it was shown; the same `id` again replaces it), `unnotify {tab, lease, id}` (seen there: taken
  down; eumessages says it when a conversation is read), `clicked {tab, lease, id}` host → owner. eumail on eubrowser's
  own line: `{act:"notify", id, title, body}` and `{op:"tab", act:"clicked", id}`.
- **Silent when it can't be routed.** A host that does not show it (an older one; gone) answers no, and nothing is
  shown. One exception: an urgent one (an eutime alarm) that no host took is shown as the app's own: an alarm must be
  seen (feedback "alarms must ring").
- **Where it is wired.** Java owners: eu-desk `FamilyNotify.lentTo` (a route the app sets while lent; `post` goes through
  it), set by eu-look `OnePageTabs` (eutime, euweather, eumessages, eubooks) while their page is lent and their window has
  stepped aside, and not while that window stays because it holds other apps' tabs; eumessages' own two posting paths
  (`Bus.deliver`, `Bus.tell`) ask `FamilyNotify.routed` first. eufiles and euview have no notifications; eumeter, euhome
  lend nothing; eusafe lends nothing. eumail: `EumailTabs.sys.mjs` `routeAlerts` wraps Thunderbird's two new-mail alerts
  (`MailNotificationManager._showAlert`, `_showCustomizedAlert`) at run time; its sound stays the person's setting.
  Hosts: eu-look `HostTabs` (every Java host: eumeter, euhome, eufiles, euview, the one-page apps) and eubrowser
  (`EubrowserTabs.hostAlert`, Firefox's own notifications, for eumail's line and every family guest).
- **Found on the way, and fixed for every family app.** A notification posted by a one-shot `gdbus call` (FamilyNotify,
  used by eutime, euweather and the hosts) is taken down by GNOME Shell as soon as `gdbus` leaves the bus
  (notificationDaemon.js `_onNameVanished` destroys an app's source when its sender goes), and its click reaches no one.
  FamilyNotify now posts on a connection kept for the run (eu-desk `NotifyLine`, plain D-Bus as `BusLine`), which also
  hears the click; `gdbus` stays as the fallback.

Run 2026-12-02 in the private headless GNOME 50.1 (private HOME, buses and runtime folder; copies of Firefox 161 and
Thunderbird 161; screenshots in `~/.cache/eu-apptabs2/shots/`), with a stand-in owner speaking the tab words (a script
answering as "eubooks": take, here, back, clicked) and the real hosts:

| Case | Seen |
|---|---|
| euhome (Java host, built from this tree) holding the stand-in's tab; `notify` | GNOME's banner and list: source "euhome", "eubooks: New chapter" / "Ann sent you a book" (N1); the bus call came from euhome's own process with `desktop-entry` euhome |
| that notification clicked (`activate()` on it, in the shell), eubrowser in front | euhome came forward (focus: euhome), the stand-in heard `clicked b1` |
| eubrowser holding the stand-in's tab, another tab chosen; `notify` | source eubrowser (`eubrowser.desktop`), "eubooks: New chapter 2" (N2) |
| that one clicked | eubrowser's chosen tab became the stand-in's, eubrowser in front, `clicked b2` heard |
| eumail lent to eubrowser ("Open eumail in a tab", another tab chosen); Thunderbird's own `_showAlert` called in eumail | no eumail notification at all; eubrowser's: "eumail: Made-up account: 1 new message" / "Hello from Ann — Ann" (M2) |
| that one clicked | eubrowser in front with eumail's tab chosen |
| eu-desk unit tests (LentNotifyTest: words, owner ↔ host, silent when the host shows nothing, FamilyNotify's route; SharedTabsTest; FamilyNotifyTest) | pass |

First try with Firefox's own notifications for eubrowser: `alertshow` answered, nothing reached the desktop (no portal in that
session): hence eu-notify.py. Not run live: a real Java owner (eutime, eumessages) posting while lent (the route is in
`OnePageTabs`, tested by the unit test, not by an alarm ringing in the private desktop); the urgent fallback.

## 20. An app or a program by its name in the address bar (2026-12-02)

Jim: "to open apps in tabs, should be able to just type app name in address bar (if its eusuite) or opens separately
(if not)."

- **A family app's name**, typed whole (eumail, eumeter, eufiles, eutime, … and a former name: eulock, euclock), and Enter:
  that app comes into THIS tab, as its tab; the page that was there stays in the tab's history, so Back returns to it.
  eumail becomes `about:eumail` in the tab (eumail's one window, so an eumail tab already open comes forward instead); a
  Java app is started without a window of its own when it isn't running and gives its tab here (EubrowserFamily
  `openApp`: `list`, then `give`, the guest page loaded into the tab it was typed in). An app that lends no tab (euhome;
  eusafe; eumeter, eusync, eustudio and euoffice lend since 2026-12-16, §31 to §33) or has none to give comes forward in its own window. While typing, the family
  apps whose names begin with what is typed are rows under the search, each with its icon ("eufiles · open in this tab").
  A family name is never an ordinary search word, so it takes Enter.
- **A program's name** (its menu entry's Name, or its program file, case not minded): a row "Open <Name> · program on this
  computer"; it starts in its own window as the dock starts it (eushell `launch`, GNOME's own `app.activate()`; without
  eushell, `gio launch` of its menu entry with eubrowser's own `MOZ_*`/`EUBROWSER_*` settings left out of its
  environment). **What I chose for Enter**: Enter starts it only when the word is clearly a program: one word, no dot,
  colon or slash, and not a word of the system's word list (`/usr/share/dict/words`). So "inkscape" or
  "gnome-text-editor" start the program; "calculator", "files", "gimp", "code", "weather" stay searches, with the program
  one row down (Down, Enter). No word list on the machine: never by Enter, always the row. Names with a space are always
  rows. Family programs are never offered as strangers.
- **How**: `EubrowserAppBar.sys.mjs`, two providers registered with Firefox's own providers manager for the address bar
  (one heuristic, active only for those exact names, then the one result of a higher priority; one offering rows), and
  each window's `pickResult` asked first for our rows (nothing is loaded for them). Firefox's code is not changed; if a
  release moves these names, the bar stays Firefox's and the error is logged.

Run 2026-12-02, same private desktop (rows read from the address bar's own view; Enter as a key event on it):

| Typed | Rows | Enter |
|---|---|---|
| `eum` | the search first, then eumeter · open in its own window (in this tab since §31), eumail · open in this tab, eumessages · open in this tab, with their icons (A0-rows-eum) | — |
| `eufiles` | one row, eufiles · open in this tab | eufiles started (not running before), its home folder came into the web tab it was typed in, laid by eushell (`glued`), the bar saying "eufiles"; Back: the page before (A2) |
| `euclock` | eutime · open in this tab | eutime came into the tab (A6) |
| `gnome-text-editor` | Open Text Editor · program on this computer (one word, not in the word list) | Text Editor opened in its own window, the tab unchanged (A4) |
| `calculator` | the search first, Open Calculator one row down | (not pressed) |

Found on the way and fixed: Firefox's result checks its payload against a schema (no fields of ours: our rows are known by
their provider and `eu://` address); a Java program just started lends a bare link until it has seen eushell (some
seconds): openApp waits for that before asking; eufiles started without a window had no tab to give: its home folder is
opened first. Left: that eufiles start also leaves eufiles' own window open behind (eufiles keeps a window when its only
tab is lent, §13). **Note**: the first run, before the providers worked, sent the test words to the search engine set in
that copy's profile (search suggestions and two searches, from the private profile); suggestions were then turned off in it
and Enter was pressed only on our own rows.

## 21. Any program's window as an eubrowser tab (2026-12-02)

Jim: "not much reason we couldnt have windows of other apps be visible in eubrowser, if its just a viewing storage thing
like if you prefer tab hopping to window hopping or want everything in tabs can do it ... browsers of internet AND local,
any browsing and activities related as shared housing."

- **Session.** Jim's session is GNOME on Wayland (`loginctl`: Type=wayland; GNOME Shell 50.1), with eushell 1 enabled
  and active. On Wayland no program may place another's window; only the compositor can, which is what eushell is.
- **What it is.** Tools › "Bring a window in" (also on a tab's menu) lists the ordinary windows of every program that is
  not of the family (the family's come in by their own words), with their icons. The one picked becomes a tab,
  `about:euwindow`, wearing the program's icon and the window's title (kept up to date). It is that program's own window,
  untouched: eushell lays it over this window's page area while its tab is the open one, takes it out of Alt-Tab and the
  dock's window list meanwhile, keeps it out of sight while another tab is, while a menu of eubrowser's or the address
  bar's list is over the page, and while eubrowser is minimised; it follows eubrowser moved or resized at once (the
  compositor moves both in the same frame). Choosing its tab gives it the keyboard; clicking eubrowser's bars gives it back
  to eubrowser: focus is the compositor's own, so there is nothing to fight.
- **Closing its tab closes the window** (changed 2026-12-02, §22; Jim: "users are smart enough to understand this, more
  organic and natural"), asked exactly as its own ✕ asks, so the program's own "save changes?" still comes, over the tab;
  the tab stays until the window has really gone. Giving the window back is dragging its tab out of the strip, or the
  tab's "Give the window back". The program closing its window closes the tab. eubrowser quitting or crashing, or eushell
  going: every window is given back (eushell drops what a line asked once the line ends). *(Since §25 eubrowser's window
  closing or eubrowser quitting asks each window in it to close; only a crash, or eushell going, gives them back.)* *(First built as "closing the tab
  gives the window back, never closes the program"; that rule is gone.)*
- **eushell 2** (`eushell@eumeter.com`, version-name 2, hello version 4): `others` (every ordinary, non-dialog,
  non-family window), `adopt {key, id}` (the host holds that window as a page, the asker both sides), `adopted {key}`
  (its title, whether it is still there), `launch {id}` (§20). A family program alone may ask (as before: the kernel's
  word for the asker's program); the person picks the window in eubrowser's own chrome, which no page reaches. eusafe's
  windows are the family's, so never offered here.
- **Limits, as they were** (each improved in §22): an X11 program's title bar inside the page; a smallest size larger than
  the page overflowing it; the dock's icon not choosing the tab; after a restart the tab only saying what it held.

Run 2026-12-02, same private desktop, gnome-calculator as the stranger:

| Case | Seen |
|---|---|
| Tools › Bring a window in | the list held Calculator with its icon (F2) |
| picked | a tab "Calculator" with Calculator's icon, the bar saying "Calculator"; the window exactly over the page area, out of Alt-Tab (skip-taskbar), focused (W1, F1) |
| another tab / back | hidden / shown and focused |
| eubrowser's tab menu open | stepped aside |
| eubrowser moved 40 times, 16 ms apart | 0 of 40 frames off (the compositor moves both in the same frame) |
| eubrowser made 800×600 | Calculator followed in width; its own smallest height (616) is more than the page (528): it overflowed below |
| the tab closed | Calculator its own window again, back in Alt-Tab |
| brought in again, Calculator's window closed by itself | the tab went |

Not run: a program with a title bar of mutter's (X11), a real pointer and keyboard (focus was read from the compositor), two
monitors, Ubuntu's own shell extensions beside eushell 2. The family's own windows are left out of the list by their program
file; the test ran a Java app from compiled classes, which the list therefore showed as a stranger (installed, they are
/opt/<app>/bin/<app> and are left out).

### What Jim does

`./install-desktop.sh eubrowser eumail` and the Java apps (`euhome eumessages eutime euweather eubooks eufiles euview eumeter`)
for §19's Java side, then `eushell/install.sh` and **log out and in** (GNOME on Wayland loads a changed extension only at
login); eushell stays enabled. Until then: notifications route and the address bar opens family apps (eushell 1 lays
them as before), program names still start programs (through `gio launch`), and "Bring a window in" says it needs
eushell 2.

## 22. Any program's window in any family strip, dragged in by its title bar (2026-12-02)

Jim: "for windows of other apps in browser tab, should be able to ideally drag windows in, like eumail tabs we just did,
or otherwise on new tab screen a button to bring in a window … the address bar for all apps not only eusuite should open
in the browser area. we can then generalize - no reason only browser … windows are basically for their own purpose but
tabs are interchangeable free to move around very loosely usable." Then: closing such a tab closes the window (§21).

- **Dragged in.** A window of a program that is not the family's, moved by its own title bar (a header bar, or mutter's),
  over a family app's tab strip: eushell follows the move (`grab-op-begin` … `grab-op-end`, the pointer every 40 ms), the
  window turns see-through (opacity 90 of 255) so the strip shows under it, and the host shows where it would go (eubrowser:
  Firefox's own drop marker; the Java strips: an amber line, FAMILY_UI.md §16; eumail: an amber line on that tab's edge).
  Let go there, it is a tab at that spot, laid over the page with nothing seen on the way (held out of sight from the
  release until laid, as UNSEEN). A move that ends anywhere else is the desktop's own, untouched (run: the window stays
  where it was let go, opacity back, no tab). Only windows that "Bring a window in" would list are taken this way.
- **Brought in by a button.** eubrowser's new tab: "Bring in a window" (above "Arrange"); the list is eubrowser's own menu
  (each window with its program's icon), and the one picked becomes that very tab. Tools and the tab menu keep "Bring a
  window in". Every Java strip: a right click on its + ("New tab", then "Bring in: …"), and "Bring in a window…" at the end of
  every tab's menu. eumail: the +'s right click, and "Bring a window in" on a tab's menu.
- **Named in the address bar.** A program started from eubrowser's address bar (the rules for when Enter starts and when it
  searches are §20's, unchanged; the row now reads "Open <Name> here · program on this computer") opens INSIDE the tab it
  was typed in: eushell `launch` with a key starts it as the dock does and holds its first window for that tab the moment it
  is made, before it is shown (a Wayland window that does not yet say whose it is when made is kept out of sight until it
  does, at most a second); a program already running whose start only brings its window forward: that window. The tab's
  page before stays in its history. eushell without this (version 2): its own window, as before.
- **eufiles by name leaves no window behind.** eufiles started for a tab elsewhere (`--wait`) now opens no window of its own
  until something asks for one (`show`, a folder handed in without `quiet`, a lent folder coming home), and ends once
  nothing of it is lent any more and no window was asked for. eubrowser asks for its home folder `quiet`.
- **Everywhere, one design.** eushell holds the window; any family app holds it as a tab by a key only it and eushell know:
  eubrowser (`EubrowserWindows.sys.mjs`), eumail (`layer/ui/EumailWindows.sys.mjs`), and every Java host through eu-look
  `HostTabs` (eumeter, euhome, eufiles, euview, and the one-page apps euweather, eutime, eumessages, eubooks while their
  strip shows, i.e. while they hold another tab: their plain case stays plain). eusafe hosts nothing, as before.
- **Between family strips.** A window's tab dragged out of any strip and let go over another family app's window goes
  there as a tab, like an eu tab: the holder asks eushell for a ticket (`pass`), offers it with the family's words (`offer`
  with owner `window`, eu-desk TabDoor, eubrowser's and eumail's doors), the taker `claim`s it by the ticket (eushell gives
  it a new key, tells the old holder `winout`, and keeps the window out of sight until the new tab lays it). Let go over
  nothing of the family: the window is its own again, at its own size, its top middle where the pointer is (run).
  Firefox's own tear-off never takes it into a window of eubrowser's.
- **Closing its tab closes the window** as its own ✕ (Meta.Window.delete): the program's question comes over the tab,
  centred on the page, its tab chosen (eushell centres a brought-in window's dialog on its page and has the host choose the
  tab, `winwant`, should it come while another tab is open). The tab goes once the window has gone; cancelled, it stays.
  "Give the window back" (the tab's menu) or dragging it out gives it back. A window pulled out of its tab by its own title
  bar comes out (`winout`) and can be let go over another strip.
- **Known limits, improved.**
  - *Smallest size larger than the page*: the window is cut at the page's edges (a clip on its actor, which is then
    drawn at opacity 254 so mutter never counts it as covering what is behind: a clipped window counted so left garbage
    below the host, seen and fixed). What is cut off is out of reach until the window is wider/taller.
  - *X11 title bar*: an X11 program's inside is laid over the page; mutter's title bar stands above the page, under the
    host's own bars, and is cut off (run with xmessage).
  - *The dock's icon* (and Alt-Tab): a brought-in window stays in the window list now (it was taken out); chosen there
    while its tab is not the open one, eushell brings the host forward and the host chooses its tab (`winwant`). A page put
    out of sight never keeps the keyboard: its host takes it (it did, unseen, before).
  - *After a restart*: eubrowser's tab takes its window again when it is clearly the same one: the same program (menu
    entry) and the same title, the only such window, in no other tab (the tab's address follows the window's title so a
    restart can tell). Otherwise it says what it held.
- **eushell 3** (version-name 3, hello version 5): `strip {sid, window|title, x, y, w, h}` / `{sid, gone}`; said unasked
  on the socket line, or kept for the bus's `wait` (held up to 20 s): `winhover {sid, x, y | out}`, `windrop {sid, x, y,
  key, …}`, `winout {key}`, `winwant {key}`, `winborn {key, …}`, `winnone {key}`; `claim {key}` (a window let go over this
  program's strip, within 8 s, else given back), `claim {ticket}`, `pass {key}` → ticket (a minute, once), `close {key}`,
  `drop {key, pointer}`, `launch {id, key}`, `adopt {…, unseen}`. A family program alone may ask, as before. eu-desk
  `EuShell` speaks all of it for the Java apps (`hear` holds one `wait` open on a bus connection of its own).

Run 2026-12-02 in a private headless GNOME Shell 50.1 (private HOME, buses and runtime folder; copies of Firefox 161 and
Thunderbird 161; euhome and eufiles from this tree's jars; gnome-calculator, gnome-text-editor, xmessage and a small GTK
window that asks "Discard the changes?" as test programs; the pointer a virtual device of the shell), screenshots in
`~/.cache/eu-anywin/shots/`:

| Case | Seen |
|---|---|
| Calculator dragged by its header over eubrowser's strip | see-through, Firefox's marker after the New Tab tab (H2); before it (S2a) |
| let go there | a tab "Calculator" with its icon at that spot, laid over the page, cut at the page's bottom (its smallest height 616 > 568) with nothing drawn below (S2c, C2; H3 shows the garbage before the opacity fix) |
| an ordinary move let go on the desktop (control) | the window where it was let go, opacity 255, no tab (S1a-moving-1, log) |
| the same over euhome's strip (a Java host) | see-through, the amber line (J1a); let go: a tab with the program's icon (J1c, J1b-dropped) |
| the same over eumail's strip | see-through, marked (M1a); let go: a tab of eumail's, laid over its page (M1b) |
| eubrowser's new tab, "Bring in a window" | the list with the editor and its icon (B2); picked: that tab became it (fixed on the way: Firefox's `tab.ownerGlobal` is not the window object in a layer module) |
| euhome: a window tab's menu, "Bring in a window…" | Give the window back · Close · Bring in a window… (J2); its list (J3) |
| euhome's window tab dragged onto eubrowser | the tab gone from euhome, a tab of eubrowser's with the window laid (J4b) |
| a window tab dragged out of eubrowser over the desktop | its own window again, its own size, at the pointer (S4b; E2 shows Firefox's tear-off before it was stopped) |
| closing the tab of the asking window (eubrowser) | its "Discard the changes?" centred over the page, the tab kept (D2); Cancel: the tab stays (D3, log); again + Discard: window and tab gone (D4) |
| closing the text editor's tab in eumail | its own "Save Changes?" over the page (M2); Discard: gone (M3) |
| calculator's tab closed (nothing unsaved) | the calculator closed, the tab gone (C4, log) |
| the held window activated as the dock does (`Main.activateWindow`) while another tab is open | its tab chosen, eubrowser in front (S3-dock-activate-window) |
| an X11 window (xmessage) brought in | its inside on the page, mutter's title bar cut off above it (X1) |
| eubrowser 700×360: the calculator's tab | cut at the page (X2) |
| "gnome-text-editor" + Enter in the bar (not running) | the editor in that tab (P1); its window's visibility traced from its creation: shown only for 0 ms twice inside one main-loop turn while it was being held (no frame painted), first really shown at 136 ms where it is laid |
| "eufiles" + Enter, eufiles of this tree started `--wait` | its folder in the tab; no eufiles window of its own on screen (log; the installed /opt build, which the first run picked up, still leaves its window) |
| eubrowser quit with two window tabs, started again | windows given back at their own places on quit; the calculator's tab took its window again; the editor's (its title had changed since) only said what it held (R1) — after that run the tab's address follows the title |

Not run: a real pointer and keyboard (focus read from the shell; the virtual pointer's first press on a just-shown window
often did not start a move, a test artefact); Ubuntu's own session and dock (the dash's click was stood in for by
`Main.activateWindow`, what it calls); two monitors; the one-page apps as hosts of a window; eumeter's own strip (it is
`FamilyTabs` + `HostTabs`, compiled, not run); a window tab passed from eumail to another app.

### What Jim does

`./install-desktop.sh eubrowser eumail eufiles euhome eumeter euview euweather eutime eumessages eubooks` (the strips and
eu-desk are compiled into each), then `eushell/install.sh` and **log out and in** (a changed extension is loaded only at
login on Wayland); eushell stays enabled. Until then: the menu and button lists work with eushell 2; dragging in, the
address bar into a tab, closing a window by its tab and passing between apps wait for eushell 3 (the address bar starts the
program in its own window meanwhile; a tab's ✕ then gives the window back).

## 23. A link clicked in a lent app opens as a tab of the window it is in (2026-12-02)

Jim: "clicking links in eumail also doesnt open in new tab, even when eumail is in the browser itself anyway."

- **What it was.** Thunderbird opens a link in a mail by handing it to the system (its link actor's
  `openLinkExternally` → nsIExternalProtocolService → GIO → the default browser), whatever eumail is in. Lent to
  eubrowser, that went out through xdg-open and came back into eubrowser by Firefox's rule for links from other
  programs: the end of the strip of whichever eubrowser window was last active, if eubrowser is the default at all.
  Nothing tied it to the window or the tab eumail was in. (On the private test desktop the old way did open a tab, at
  the strip's end; Jim's exact failure was not reproduced there, see below.)
- **Lent to eubrowser.** The link goes over the tab wire to the holder, never through xdg-open: a tab of the window
  eumail is shown in, placed as Firefox places a page's link (right after eumail's tab, after the tabs opened from it
  before), chosen and that window forward for a plain click; left in the background for a middle click or Ctrl+click,
  eumail keeping the keyboard. Only http(s); loaded with a null principal, as any page's link. Both of eumail's ways into
  eubrowser: its own line (about:eumail) and the family's words (about:eutab, after a drag or "Move to").
- **Its own window.** The person's default browser, as Thunderbird does (never a family app forced,
  docs/INTEGRATION.md); eubrowser as that default takes it as Firefox takes any program's link (a tab of its most recent
  window, chosen, forward). A middle click, which Thunderbird ignored, now opens the link too.
- **Lent to a Java host** (not a browser): the default browser, as in its own window.
- **Thunderbird's phishing question** ("Link Mismatch Detected": go to the shown address, the real one, or Cancel) is
  asked first exactly as Thunderbird asks it, for clicks and middle clicks; what the person answers is what opens.
- **Words** (owner → host, eubrowser only): eubrowser's line `{act:"open", id, url, bg}`, answered by
  `{op:"tab", act:"opened", id, ok}`; the family's words `{op:"tab", v:1, act:"open", tab, lease, url, bg}` → ok / no.
  No answer within 1.5 s (an older eubrowser): the default browser.
- **Where.** eumail: `layer/ui/EumailLinks.sys.mjs` (wraps Thunderbird's `LinkClickHandlerParent.receiveMessage` at run
  time for its one word `openLinkExternally`, refusing to wrap if that code no longer reads as on 161; the mail menu's
  "Open Link In Browser" via each mail page's own `openLinkExternally`; pref `eumail.links.inHolder`),
  `EumailLinksChild.sys.mjs` (a small actor on mail pages: whether Ctrl was held, the middle click),
  `EumailTabs.sys.mjs` `openInHolder`. eubrowser: `EubrowserTabs.openFor`, used by its eumail line and by
  `EubrowserFamily` (`open`).

Run 2026-12-02 in the private headless GNOME 50 (copies of Firefox 161 and Thunderbird 161, private HOME, profiles,
buses and runtime folder, dead proxy, a made-up POP account; the links point at a server on 127.0.0.1 and at
`*.localhost`); screenshots in `/var/tmp/euml/shots/`:

| Case | Before (the layer without this) | After |
|---|---|---|
| lent (about:eumail), plain click | a tab added at the end of the strip by Firefox's rule for other programs' links, via xdg-open (a1, a3; eumail's tab happened to be the last there) | the tab right after eumail's, chosen, eubrowser forward (a5; conversation view) |
| lent, middle click / Ctrl+click | nothing / as a plain click | a background tab beside it, eumail stays shown with the keyboard (a6, a7) |
| lent, the mismatching link | — | Thunderbird's question over eumail (p2); Cancel: nothing; "Go to … anyway": the real address as a tab (p3) |
| lent, mail menu "Open Link In Browser" | via xdg-open | the tab right after eumail's (m1) |
| eumail as a family guest (about:eutab), moved to the 2nd place | — | the tab right after it, not at the end (w2) |
| own window, eubrowser the default and behind eumail | a tab in eubrowser, forward (b0) | the same (b4); middle click opens too (b6) |
| own window, the mismatching link, "Go to bank.localhost" | — | the question (p5), then the shown address in eubrowser (p6) |
| own window, another browser the default | — | that browser was asked (a stand-in that writes what it gets), eubrowser not touched |

Not run: Jim's real profiles and session (the old way's failure on his machine was not reproduced here; the new way does
not depend on what failed there when eumail is lent); two eubrowser windows; links in compose; eubrowser not running.
Seen on the way, not fixed (tab plumbing, not links): after eumail had been moved from about:eumail to about:eutab by
`give`, the about:eumail tab stayed; closing that stale tab later quit eumail, and once left eumail's window hidden by
eushell after "Back to its own window".

## 24. Locking the computer never takes a program out of its tab (2026-12-02)

Jim: "check that lock unlocking the comp wont take a program out of its tab, just came back and eumail had left its
tab it seems?"

- **Cause.** GNOME turns every extension off when the screen locks (the session goes to `unlock-dialog`) unless the
  extension's metadata.json lists that mode under `session-modes`, and on again after the unlock. eushell listed none,
  so at each lock its `disable()` gave every held window back (eumail out of eubrowser, a Java guest out of its Java
  host, a brought-in program's window out of its tab, whose tab then went), and its `enable()` after the unlock started
  empty: nothing asked again (eumail lends once; a Java owner lends once; a brought-in window's key was gone). A suspend
  locks first (GNOME's own "lock on suspend"), so it took the same road. Reproduced in the private desktop with the
  old metadata: at the lock eushell's state went 1 → 2 (off); eumail stood as its own maximised window
  (`skip_taskbar` false, 1400×868 instead of the page's 1400×784), eutime as its own 800×600 window instead of
  eufiles' page, the editor as its own 700×520 window and its eubrowser tab gone; all three still out after the
  unlock, and the same after a suspend and wake.
- **Fix (eushell 4).** `"session-modes": ["user", "unlock-dialog"]`: eushell stays on through the lock, for this one
  reason only. While the screen is locked (`Main.sessionMode.isLocked`) it keeps pages where their hosts say (windows
  are always below the shell's own lock screen, never over it) and answers the asks that keep a tab alive (`lend`,
  `host`, `drop`, `strip`, `wait`, `adopted`, `under`, `windows`); it refuses `launch`, `raise`, `adopt`, `others` and
  `close` ("locked"), focuses nothing (a page's "take the keyboard" is let go, not kept for later), raises no host to
  choose a tab, follows no focus change, and the tray part leaves a click on a family icon alone. At the unlock every
  page is laid again where its host says now (a screen added or taken away meanwhile). Turned off for real (the
  person turns it off, logs out), every window is given back as before.
- **Also, from the links round (§23).** (1) eumail lent to eubrowser by its own ask (about:eumail) and then asked for
  by eubrowser's family words (about:eutab: a drag, "Move to", the address bar) was refused as "elsewhere"; it is now a
  move like any other: eubrowser is told `moved`, the about:eumail tab goes, and no stale tab is left to quit eumail
  when closed later (EumailTabs `give`). (2) A window could be found by two pages of eushell at once (found by its
  title, which a page of another key could also name, e.g. the UNSEEN page made when eumail was started for a tab):
  the page letting it go showed it, the other hid it again. Now a window held by one page is never found for another,
  and a page that lets its window go never again holds it out of sight as "born for it" (UNSEEN is once, for a window
  not there yet). The second was not seen again here; the rule closes the path found by reading.

Run in the private headless GNOME 50 (own HOME, runtime folder and session bus; copies of Firefox 161 and Thunderbird
161 with a made-up account, the installed eufiles and eutime with the private HOME, GNOME Text Editor as the program
brought in; the lock driven through the shell's own screen shield, `lock()` and `deactivate()`, and a suspend through
its `_prepareForSleep`, by a test-only extension that also writes every window's place and the extensions' states).
eumail in eubrowser's tab (shown), the editor in a second eubrowser tab (hidden), eutime in eufiles: locked, unlocked,
then the editor's tab chosen, then suspend, wake, unlock, the editor's tab again. Before (no `session-modes`): as under
Cause. After: eushell stayed on (state 1) throughout; every window's place, size and window-list state the same before,
during and after the lock and the suspend (eumail 0,116 1400×784 in the page, eutime 281,116 867×784 in eufiles' page,
the editor hidden in its tab and shown in it when chosen); 87 frames taken every 150 ms across the lock and unlock show
eumail in its tab, the lock screen, the shield lifting over eumail in its tab, and no frame with any window out of its
place. eumail given from about:eumail to eufiles and to eubrowser's family guest page: the about:eumail tab went each
time; eufiles quit: eumail its own window, seen, in the window list. Not simulated: a monitor taken away while locked;
logind's own Lock signal (`loginctl lock-session` reaches the same `lock()`); a real suspend.

### What Jim does

`eushell/install.sh`, then log out and in (GNOME reads an extension's metadata only at login). eumail's layer is laid at
its next start (`eumail/desktop/install.sh` as usual, or just restart eumail).

## 25. Closing a window closes what is in it (2026-12-02)

Jim: "change the default that a closed window of many tabs, if one of them is from another program, should close that
program or at least the instance in the tab, not bring up separate window for that tab. so just closes everything that's in
the window you hit x on."

Until now a host's window closing (or the host quitting) gave each guest back: eumail, a Java app's page and every brought-in
program's window popped up as a window of its own. Now a deliberate close of a host's window closes everything in it, exactly
as each tab's ✕ would; the same for quitting the host (Ctrl+Q, a menu's or the tray's Quit), which is closing its windows.

- **A family app's tab** (eumail in eubrowser, a Java app's page, any lent tab): closed in its app with `back` + `close`
  (TabWire, eubrowser's eumail line likewise). The owner then does what its last tab's ✕ always did (§16): eumail quits
  (another eumail window open: only the lent window closes); euview closes the file, asking about unsaved work in its own
  window, and quits after its last; eutime and eubooks quit; euweather and eumessages do what their own window's close does
  (they quit, or go to the tray where the person chose that and the icon shows: docs/FAMILY_UI.md §22); eufiles ends
  once nothing of it is lent and no window was asked for.
- **Another program's window** (§21, §22): asked to close as its own ✕ asks, one at a time, its tab chosen and the host in
  front. **The host waits** with its window open while one closes:
  - gone: the next; all gone: the host's window closes (or the host quits);
  - a question in a window of its own (a GTK "Save changes?" dialog; eushell 5 says `asking`): waited for as long as it is
    open; the window still there 1.5 s after the question went (Cancel) **stops the close**: the host stays, that tab chosen
    (windows already closed stay closed, nothing of the family has been closed yet);
  - a question drawn inside the program's own window (libadwaita's AdwAlertDialog: eushell cannot see it, only the person
    can): waited for while its tab stays the one chosen, up to a minute; choosing another tab means it stays;
  - the host's ✕ (or Quit) pressed again meanwhile: the window is asked again, as a second press of its own ✕.
  These are the only reason a close waits. Family tabs are closed after, so a cancelled close leaves them as they were.
- **Nothing is seen on its way out.** Before letting go, the host tells eushell each page is `ending` (eushell 5, either side
  of a page may say it). A page that is ending and then let go for any reason (the host's window gone, `drop`, the asker's
  line ended) does not give its window back on screen: eushell keeps it out of sight and out of the window list (LINGER)
  until it goes away; shows it at once where it was if a dialog of its own opens (a question must be answerable), and shows
  it where it was after 8 s if it is still there (its program refused or hung: never lost). An owner closing itself after
  `back` + `close` says `ending` too (eumail).
- **A crash is not a close.** A host that crashes or is killed says neither `ending` nor `back`: eushell gives every window
  back when the host's window or line goes, and each owner's lease runs out (its own window again), as before. Nothing but a
  host's own deliberate close path ever says `ending`, so the two cannot be confused.
- **Keeping something** stays explicit: drag the tab out, "Give the window back", "Back to <app>", "Move back to <app>".
- **eubrowser** (`layer/tabs/EubrowserClose.sys.mjs`): Firefox's own questions come first and are unchanged ("Close N tabs?",
  "Quit Firefox or close current tab?" for Ctrl+Q, a page's "Leave page?"): the window's own `onclose` (WindowIsClosing) and
  `goQuitApplication` are wrapped at run time, each calling Firefox's first. Said yes to, the windows held are closed and
  waited for (`EubrowserWindows.closeAndWait`), then, still on screen, eushell is told `ending` and every owner `back` +
  `close` (answers waited for, 2.5 s at most), then the window closes / eubrowser quits. Why before: once Firefox closes its
  windows, what it writes reaches the other end only after they have gone (run: eushell heard `ending` 7 ms after the window
  had gone, and eumail was shown for 0.2 s). The window's `unload` and `quit-application-granted` remain as a fallback for any
  other way (a script's `window.close()`, an update's restart): the same words, not waited for, so there a family window may
  be seen for a moment. Firefox's session keeps the tabs as tabs: the window comes back with "Reopen closed window" or "Open
  previous windows and tabs" with eumail's tab as `about:eumail` (eumail started in it when chosen, pinned at start), a Java
  owner's tab as `about:eutab` (pinned: woken; unpinned: "Open <app> here"); a brought-in window's tab does not come back
  (its window was closed). Nothing comes back as a window of its own.
- **eumail as a host** (`layer/ui/EumailWindows.sys.mjs`): the same for the windows held in its strip: a `close` listener on
  its main window (the desktop's ✕ and eumail's own button both say `close`) and `goQuitApplication` (Thunderbird's own
  `canQuitApplication` first). Found on the way: a second window brought into eumail took the first one's tab (Thunderbird
  switches to an open content tab of the same address instead of opening one), leaving the first held with no tab; each now
  has an address of its own (`about:blank?eu-window=…`).
- **The Java hosts** (eu-look `HostTabs`, every Java host): `closing()` now closes (it gave back); `givingBack()` keeps the old
  rule for eufiles' bar switch (the window is only made again); `closeThen(then)` closes the windows held and waits as above,
  then runs `then` (the app's own end). Wired in eufiles, euhome, and through `OnePageTabs.quit` / `windowClosing` in
  euweather, eutime, eumessages and eubooks (the tray apps' window closing to the tray closes what is in it too; a pinned
  guest stays pinned there, asleep). eumeter (its `onDispose`) and euview (a shutdown hook) call `closing()` without waiting:
  a window still asking when they have gone is shown with its question (LINGER), not waited for in the host. The owners are
  told each on a thread of its own and waited for up to 4 s (they were told on the strip's lane, which could be waiting for
  the very thread that was closing: run, eutime was never told and kept running).
- **Words.** eushell 5 (version-name 5, hello version 6): `ending {key, off?}`; `adopted` answers `asking`. eu-desk
  `EuShell.ending`, `EuShell.closingState`, `TabGuests.closing(close)`, `TabGuests.closeAsleep`.

Run 2026-12-02 in a private headless GNOME Shell 50 (own HOME, runtime folder and buses; copies of Firefox 161 and
Thunderbird 161 with a made-up account; eufiles, eutime from this tree's classes; gnome-calculator and a small GTK window
"Notes (unsaved)" that asks "Discard the changes?" in a dialog of its own; the pointer a virtual device of the shell; a test-only
extension writing every window's visibility change with the code that caused it). Screenshots in `/var/tmp/euhc/shots/`.

| Case | Seen |
|---|---|
| eubrowser holding eumail, eutime, Notes, Calculator (b1-tabs-sheet); its window closed by the window manager's close | Notes' tab chosen, its question over the page, eubrowser waiting (b2-close-10) |
| Cancel | eubrowser stays, Notes' tab stays (log: `answer cancel`; tabs and `__euClosing` false) |
| closed again, Discard | Notes gone, Calculator chosen and gone, eubrowser's window gone, eumail and eutime quit; no window of eumail's or eutime's shown at any moment (trace; d-sheet frames 120 ms apart: the question, Calculator closing, then the empty desktop) |
| eubrowser started again | the session's tabs as tabs (eumail's, eutime's "not shown here now"); no window of its own (b5-restored, trace) |
| Quit (goQuitApplication, also with Ctrl: Firefox's own "Quit Firefox or close current tab?" first, q0) | the same: question, Discard, all closed, nothing shown; before the fix (words said only in quit-application-granted) eumail was shown 0.2 s and eutime 2 s |
| eubrowser killed (-9) | eumail, Notes, Calculator their own windows at once, at their own places; eutime its own window after the lease (k2-killed-20s) |
| eufiles holding eumail, eutime, Notes, Calculator; closed, Cancel | eufiles stays with Notes' tab (e3) |
| closed again, Discard | Notes, Calculator, eufiles' window, eumail all gone, eutime quit; nothing shown |
| eufiles killed (-9) | everything its own window again (k3) |
| eumail holding Notes and Calculator; closed, Cancel / again, Discard | eumail stays / all closed, eumail ends |
| eu-desk tests (SharedTabsTest: the host closing closes everything; a remade window gives back) | pass |

Seen, not established: with the shell's virtual pointer, the first press on a just-shown dialog sometimes went elsewhere
(once it chose another held window's tab); the runs answered the question after activating the dialog, as a person's click
does. While eubrowser closes, the tab chosen after a held window's tab goes may be a Java guest's: its page window is made and
then closes with the rest (shown and hidden inside one main-loop turn twice, no frame painted). Not run: eumeter and euview as
hosts (they call `closing()` without waiting), euhome (compiled, same code as eufiles), the one-page apps' tray close, a
libadwaita in-window question, an update's restart, real pointer and keyboard.

### What Jim does

`./install-desktop.sh eubrowser eumail eufiles euhome eumeter euview euweather eutime eumessages eubooks` (the strips and
eu-desk are compiled into each), then `eushell/install.sh` and **log out and in** (eushell 5; GNOME on Wayland loads a changed
extension only at login). Without eushell 5 the closing still closes everything, but a family window may be seen for a moment
on its way out, and a host does not know a question is open (it waits while the tab stays chosen, up to a minute).

## 26. Never maximised in a tab; its own state stays its own (2026-12-02)

Found in a private test desktop by the eumail round: eumail, remembering it was maximised, lent to eubrowser, stood
maximised over the whole screen instead of in eubrowser's page, until un-maximised by hand.

- **Cause (eushell).** eushell unmaximised a guest once, when it took it (`hook`). A window asks to be maximised before it
  is first shown (Thunderbird restoring `sizemode`, a Java app's `WindowPlacement.Maximized`); the window manager keeps the
  ask for when it places the window and only maximises it then, which can be AFTER `hook` looked (eumail's pinned tab not
  the one open at eubrowser's start: hooked while hidden, maximised later). A maximised window ignores being moved and
  sized, so `layNow` never got it to the page, and FRESH showed it after its half second: over everything. The same for
  anything maximising it later (a double click on a bar, a keyboard shortcut, the program itself).
- **Fix (eushell 6, version-name 6; hello version unchanged).** `Page.unmax()`: any maximising, either way or tiled
  (`get_maximize_flags`), is undone at the start of every `layNow` — shown or not — as well as at `hook`. A window born for
  the tab that maximises while FRESH was asked to open so: given back, it is maximised (`was.max`). A window brought in
  full screen (or one going full screen while FRESH) leaves it and gets it back when given back (`was.full`, also after
  LINGER); going full screen later, while laid (a slideshow, a video), is still the person's whole screen, as before.
  Adopted windows of other programs and Java guests go through the same `layNow`, so the same holds for them.
- **Cause (eumail) and fix.** Thunderbird saves the main window's size, place and maximised (xulstore) for the names in
  its `persist`, also while lent: one lending left eumail's own "maximised" as "normal, 952×652". While lent those names
  are out of `persist` (EumailTabs `keepOwn`); born for a tab they are taken out before Thunderbird reads them
  (`beforeLayout`), so it never opens maximised for a tab; given back, `persist` is whole and a window born for a tab takes
  its kept size, place and maximised (`ownPlace`).
- **Seen live** (private GNOME 50 desktop, copies of Firefox 161 and Thunderbird 161, fresh private profiles, network off;
  eumail's kept state set to maximised): before, eumail maximised while in its tab stays over the whole screen and the
  kept state is overwritten; after, it is unmaximised and laid in the page at once, the kept state stays "maximised", and
  given back (eubrowser killed) eumail is its own maximised window again. The original race itself (maximised after
  `hook`) did not happen on the headless desktop in four tries; the test maximised the lent window instead, which is the
  same state reached the same way.

### What Jim does

`./install-desktop.sh eubrowser eumail` (eubrowser: nothing first-run, eubrowser/CLAUDE.md), then `eushell/install.sh` and
**log out and in** (eushell 6). Nothing else.

## 27. Menus over the page; the page never blanks for one (2026-12-02)

Jim: with eumail's tab open in eubrowser, a right-click on the address bar turned the tab into eumail's bare tab page,
though no other tab was chosen. Cause: any open menu or panel of eubrowser's counted as "covering" the page
(`covered()`, EubrowserTabs), and a covered page was put out of sight, because eushell kept the page's window just above
its host, so the host's menus (windows of their own) could end up drawn under it.

eushell 7: `Page.liftMenus()`, run on every restack and when a window is made, draws every window that belongs to the host
(`get_transient_for() === host`: menus, lists, dialogs) above the page laid over that host. This changes only the drawing
order, never mutter's stack. eubrowser asks eushell `hello` when its line opens. With version 7 or later, `covered()` is
false: the page stays shown under the menu. With an older eushell, the old rule holds (the page is hidden while a menu is
open), so a menu is never drawn under the page. The address bar's own list is drawn inside eubrowser's window, so it
still hides the page while open (`gURLBar.view.isOpen`).

## 28. A lent app's notification goes once what it was about is read (2026-12-03)

Jim: "notifs in eubrowser dont clear when eumail tab mail has been opened and read."

- **Cause.** The words were there (§19: `unnotify`, `badge` off; eubrowser and the Java hosts take a notification down on
  `unnotify`), but eumail never said them. It handed each new-mail alert to its holder as `notify` and the orb as `badge`
  on, and nothing took either back: reading the mail changed nothing in eubrowser. Thunderbird keeps no link between an
  alert and its mail once shown, so nothing upstream would have done it. Also, eubrowser's own line to eumail wore the orb
  for every `badge` it heard, `on` false included.
- **Fix: the rule for every owner.** An owner that told its holder something takes it back when that thing is no longer
  new, whichever way: `unnotify {id}` for the notification, `badge` off once nothing it raised the orb for is left.
  eumail (`EumailTabs.sys.mjs` `told`, `sweep`, `watchRead`): each alert told keeps the mails it was about (Thunderbird's
  own list for that alert), the orb the new mails that raised it. A change of a mail's flags or a folder's unread count
  (opened, marked read, read on another device and synced: IMAP's flag sync marks it read in the same database), a mail
  deleted or moved away: an alert whose mails are all read or gone is withdrawn, and the orb goes once none is unread.
  Only on the lending it was told on. eumessages already did this (`FamilyNotify.withdraw` when a conversation is read);
  eutime and euweather tell things that are not "read" (a ring, a notice), so they say no `unnotify`.
  eubrowser's line (`EubrowserTabs` `onPush`) now takes `badge` with `on` false as orb off, as the family wire always did.
- **Seen live** (private GNOME 50 desktop, network off, copies of Firefox 161 and Thunderbird 161, fresh private profiles,
  a made-up POP account; eumail lent to eubrowser, a web tab chosen; Thunderbird's own `_showAlert` for each mail added to
  the Inbox), the GNOME notification list and eubrowser's tabs read at each step:

  | Step | Before (watchRead left out) | After |
  |---|---|---|
  | mails A, B arrive | 2 notifications "eumail: …" from eubrowser, orb on eumail's tab | same |
  | A read in the database (as synced from another device) | both stay | A's goes, B's stays, orb stays |
  | B marked read | both stay, orb stays | none left, orb off |
  | C arrives; eumail's tab chosen and C opened there | 3 stay (A, B, C) | none left |

### What Jim does

`./install-desktop.sh eumail eubrowser`; eumail and eubrowser take it at their next start. Nothing else.

## 29. A window's edges are its own, also over the tab it holds (2026-12-04)

Jim: "when one window is housed as a tab in another, the edge and corner resize drags should be owned by the window not
the tab."

- **Cause (eushell).** A page is laid over its host's page area, which reaches the host's left, right and bottom edges,
  and is drawn just above the host. So the page's own resize borders lay over the host's: a Wayland window's margin
  outside its frame (its shadow, with GTK's resize border in it, about 12 px), mutter's invisible borders round an X11
  frame, and the 5 px just inside the edges of the family's undecorated one-bar windows (eu-look `EuWindowEdges`, euhome
  and eufiles). A drag there started mutter's resize of the PAGE (logged: `grab-op-begin` RESIZING_E/W on the page, never
  on the host), which `layNow` put back at once: the host was never resized. Mutter starts no second grab while one is on
  (`begin_grab_op` on the host answers false) and ends none from outside (a stage grab did not end it), so the press must
  never reach the page.
- **Fix (eushell 8, version-name 8, hello version 8).**
  - Every page, a family one too, is clipped to its own frame (a brought-in window larger than the page, as before, to
    the page). That takes its outside margin out of what the pointer hits, and the host's own border is found there.
  - Clutter does not look again while the pointer stays where it last found an actor, its clip not counted: coming from
    inside the page, the margin was still the page's (seen live). So eushell lays the host's edges over that margin, where
    it lies beyond the host's edges (at most 16 px), as shell actors just above the page (`Page.edges`); for a host or a
    page that resizes from just inside its edges (an undecorated X11 window) also 5 px inside (12 px corners). They show
    the resize pointer; a press starts the host's own resize there (`begin_grab_op` on the host, as the top bar's drag
    does). They are seen only while the page is (hidden with it, in the overview, on another workspace), stand below
    anything above the page (the host's menus, other windows), and go when the page goes. A page that does not resize
    from inside its frame (a Wayland window) keeps every pixel of its own.
  - Alt+F8 (mutter's "begin-resize") and the window menu's Resize, asked for a page, resize its host
    (`Shell.keyResize`, and `Meta.Window.begin_grab_op` turned for resize ops of a page; both mutter's own again when
    eushell is turned off). Moving a window by its own title bar is untouched (§22: a brought-in window comes out).
- **Seen live** (private headless GNOME Shell 50.1, private HOME, buses and runtime folder; a test copy of eushell counting
  the test's python as family; hosts: a GTK 4 Wayland window with client-side decorations, as Firefox's, and a GTK 4 X11
  undecorated window resizing from 5 px inside its edges, as the Java one-bar windows; pages: a GTK 4 Wayland window, the
  same X11 kind, and euhome from this tree (Compose, X11, `EuWindowEdges`); each drag made with the virtual pointer after a
  click inside the page and a move from there to the edge, as a hand does; mutter's `grab-op-begin` logged):

  | Case | Before | After |
  |---|---|---|
  | Wayland page, host's right/left edge just outside | RESIZING_E / RESIZING_W on the page, host unchanged | on the host; host 900 → 1000 wide, page followed |
  | the same, bottom and bottom-right corner just outside | not run | RESIZING_S / RESIZING_SE on the host, page followed |
  | Wayland page, 2 px inside the host's edge | the page's (content) | the page's (content), unchanged |
  | X11 one-bar page, 2 px inside the host's right edge | RESIZING_E on the page (its own `begin_resize`) | on the host, all four sides and both corners |
  | euhome as the page, 2 px inside the host's edges | nothing on the host | on the host, all sides and corners; euhome follows (D-euhome-corner-in) |
  | X11 one-bar host, Wayland page, inside or outside its edges | not run | on the host |
  | Alt+F8 with the page focused; the window menu's Resize asked for the page | the page's | KEYBOARD_RESIZING on the host, page followed |
  | another window over the host's edge; pressed there | | that window's (the edges stay under it) |
  | the host raised again, the overview shown and left | | the edges just above the page again; hidden in the overview |
  | the page dragged out by its own title bar | | MOVING on the page, out of its tab, its own edges resize it again |
  | eushell turned off | | page given back unclipped, no edges left, Alt+F8 mutter's own |

  Screenshots in the session's scratchpad `rz/shots/` (A: Wayland page, B: X11 page, C: X11 host, D: euhome).

Not run: Firefox or Thunderbird themselves as host or page (their margins are GTK's, the case run), two monitors, touch,
a real pointer (the first press after the shell starts often started nothing, a test artefact seen before and after).
Not covered: a resize mutter starts itself from inside the page (Super with the middle button) would still be the page's,
laid back as before (not run).

### What Jim does

`eushell/install.sh` and **log out and in** (eushell 8; a changed extension is loaded only at login on Wayland). Nothing
else.

## 30. Ctrl+Shift+T brings the last closed tab back, as it was, in every strip (2026-12-14)

Jim: "ctrl shift t in eumeter doesnt work proper, make sure actually recovers last tab as it was across apps,
including cross-app tabs." eumeter's window had no such key at all (Ctrl+T made a new tab, with Shift or without);
eufiles had one of its own, for its own tabs only; a closed guest was gone everywhere.

**One stack per window, in the shared place.** `eu-look` `ClosedTabs` (held by the window's `StripExtras.closed`):
what was closed in this window, newest last, at most 25. Three kinds of entry, each with the place it had in the strip:
a tab of the app's own (`Own`, with whatever the app needs to open it again), another app's tab (`Guest`: owner, tab,
its `eu://` link, title), a program's window (`Window`). `StripExtras.reopenClosed()` takes the newest and opens it;
the strip's menus (`FamilyTabs`: an own tab's and a guest's right-click) carry "Reopen closed tab" while there is
one, and every family window with a strip hears Ctrl+Shift+T (`HostTabsPlacing`, one key listener for the window).
Closing itself does what it did before.

- **eumeter.** A closed tab is kept as the same words a restart keeps for an open one (`workspaceJson`: its screen,
  what was open inside, room), with its place. Ctrl+Shift+T puts it back at that place and shows it. A tab whose note
  has been deleted since is passed over for the one before. The stack is written to Prefs (`closedTabs`), so it
  **survives a restart**. Ctrl+T is still a new tab; Settings › shortcuts names the new key.
- **eufiles, euview.** Moved onto the same stack (eufiles' own list is gone; `TabMenuTest` unchanged and passing). A tab
  that left because it was lent to another window is no longer counted as closed. Their stacks last for the run.
- **Another app's tab (guest).** Closed in the host, it is asked of its owner again with a new wire word,
  `again {tab, link, title, host}` → `{drag}` (`TabDoor`, `TabGuests.again`), and taken as a drop is, at its old
  place. The owner answers with the tab if it is still open there, else opens its link again (`OwnerTabs.offer`); an
  owner that is not running is started first, as a pinned guest's is (§17). If the owner cannot ("elsewhere",
  "closed", a link it does not know), the host says so in one line ("eufiles couldn't bring “Downloads” back.") and
  opens nothing.
- **A program's window brought in as a tab.** Closing its tab closed the program's window (§22); that cannot be
  undone from here, so Ctrl+Shift+T says so by name and goes no further. It never opens a different window.
- **eubrowser.** Ctrl+Shift+T is Firefox's own and stays so. A family tab closed there came back as a dead page;
  now (`EubrowserFamily` `closedHere` / `again`) a guest closed in this run asks its owner again when Firefox restores
  its tab. One closed in an earlier run shows "Open <app> here", as after a restart (§17). As OWNER eubrowser answers
  `again` too: the web tab still open goes as it is, a closed one is opened again from its address (the page afresh,
  not its scroll or form).
- **eumail.** Thunderbird's own "undo close tab" works for mail tabs and is left alone. A brought-in window's tab let go
  by its window no longer enters that list (it came back as an empty page); eumail answers `again` on its tab door.

### Tests

- `:ui-core` `ClosedTabsTest` (3), `:eu-desk` `SharedTabsTest` (24, three new: the owner gives a closed tab again,
  refuses one that is elsewhere, opens a link again), `:desktop` `ClosedTabReopenHarnessTest` (3: three tabs with
  different things, the middle closed and brought back pixel for pixel at its place; several closed come back in
  reverse order; the stack over a restart) and `ClosedGuestTabTest` (3: `HostTabs` against a stand-in owner on a
  socket: back at its place, the honest line when the owner refuses, a closed window), `:eufiles-desktop`
  `TabMenuTest`.
- `eubrowser/desktop/tests/guest_reopen_test.py` (9 checks, headless on a copy of the engine, a stand-in eufiles),
  `eumail/desktop/tests/ui_test.py` (three new checks, `undoClose`).

Not seen on a real screen: all of it ran in harnesses and headless. Not run live: a Java host asking a real second
app (two processes, eushell laying the page); the window-wide key listener (the tests press the key through
Compose).

## 31. eumeter's own tabs in any family app (2026-12-16)

Jim asked for any app's tab in any app's window on six days from 2026-11-23; eumeter could take others' tabs and lend
none. It lends now, the way the other Java apps do (`OwnerTabs`, `OwnerPages`): drag a tab of eumeter's out onto another
app's strip, or "Move to <app>" in the tab's menu; type "eumeter" in eubrowser's address bar; pick it in euhome.

- **One eumeter.** The lent tab is a second window of the same program over the host's page. The record is open once, and
  everything a tab knows about itself (its screen, its way back, its scroll, its caret, a form half filled) is kept by tab
  and not by window (`ui/Shell.kt`), so it goes and comes back as it was. Timers, reminders, resets and routines run once,
  in the window with the strip (`ui/OneEngine.kt`), whether that window shows or not.
- **A note is open for writing once.** Two tabs may name one note. The second, in another window, says "This note is open
  in another of your tabs" and offers to go there or bring it back (`WrittenOnce`), so two editors never save over each other.
- **The strip remembers a lent tab** where it stood. Brought home it stands there again; closed in the other app it is
  closed here too, and Ctrl+Shift+T has it.
- **The last tab out** takes eumeter's window out of sight; eumeter goes on until that tab is closed or comes home. The
  window's own ✕ likewise closes only what is in the window (§25).
- **Keys are each window's own** (`WindowKeys`): Ctrl+F, Escape and the number keys act in the tab they are pressed in;
  Ctrl+T and Ctrl+Tab belong to the strip the tab stands in.

Tests: `desktop/src/test/…/LentTabHarnessTest.kt`, both windows drawn over one record.

## 32. eusync and eustudio share tabs (2026-12-16)

Each is an app of one page (`OnePageTabs`, §14): it can be a tab in any family app, and takes others' tabs over its own page.

- **Closed in the other app is closed at home.** eusync goes to the tray and keeps syncing; eustudio stops its sound and ends.
- **Asked for while lent** (its icon, the tray): the page comes forward where it is if its tab is the one in front, and
  comes home if it is behind another (`OnePageTabs.needed`).
- **Started only for its tab** (`--wait`) neither shows a window of its own first; after half a minute with no taker it does.
- **eustudio has a family socket now** (`show`, `open`, `status`, `tab`). A second eustudio, for another project, still
  opens; only the first one is reachable from the other apps.
- **eusafe still shares none.** A vault's lock drawn inside a browser's window teaches a person to type the passphrase
  where a web page could draw the same thing. Jim's to decide (docs/FOR_JIM_DECISIONS.md).

## 33. euoffice's documents in any family app (2026-12-16)

- **The document's view moves** into a window of euoffice's without a frame or a strip (`euoffice/layer_lend.py`), the way
  Collabora moves a tab dragged out: same process, same undo, caret and unsaved typing. euoffice asks eushell to lay that
  window, because eushell listens only to the family's own programs. The rules (tickets, leases, pins) are its door's
  (`euoffice-family.py`, `Lender`: eu-desk's `TabLender`, rule for rule; `tests/lend/door.py`).
- **How**: drag a document's tab out and let go over another family app; "Move to <app>" in the tab's menu; type
  "euoffice" in eubrowser's address bar; pick it in euhome.
- **Closed in the other app**: closed here. With unsaved changes it comes home first and asks in its own window.
- **What the start screen opens** takes the start screen's place in the same tab. A document opened from a lent document
  opens in euoffice's own window.
- **A pinned document** is found again after a restart, by its file.
- **Without eushell** the tab is a link, and choosing it brings euoffice's own window forward.
- **euoffice takes no other app's tab into its own strip yet.**
