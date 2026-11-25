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
| Shadow | mutter draws it for an undecorated window | yes; corners are square |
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
- eushell has not been run with a Wayland guest, or on Ubuntu's own session.

Installing eushell (Jim): `eushell/install.sh`, log out and in,
`gnome-extensions enable eushell@eumeter.com`. Off: `gnome-extensions disable
eushell@eumeter.com`, then `eushell/uninstall.sh`.
