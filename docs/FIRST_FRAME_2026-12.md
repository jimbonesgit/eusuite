# First frames: nothing shown in a wrong form first (2026-12-01/02)

Jim, 2026-12-01: "sometimes loads the thing in one way then corrects to eu
style … check carefully for such bugs." And, the same day: a window left big
on an external monitor reopened past the edge of the laptop's screen; "same
size and place if same screen setup, otherwise scale accordingly; only the
latest setup".

How it was looked at: every Compose desktop app was started in a private
headless GNOME Shell 50.1 (its own HOME, `user.home`, XDG dirs, runtime dir,
D-Bus and XWayland; never Jim's session) with a test-only shell extension
that logs every window's life (made, mapped, each move and resize, with
milliseconds) and screenshots the screen as fast as the shell allows (one
frame every 20 to 90 ms) from the moment a window is made. Each app was
opened, moved, quit and reopened, first as installed in /opt (before), then
from the sources with the fixes (after). The phone side was read and
compiled, never run on a device.

Evidence (window logs, frame crops, before/after tables):
`~/.cache/eu-firstframe-2026-12/` (logs `*.log`, tables
`before-installed-first-frames.txt` / `after-first-frames.txt`, crops `*.png`).
The test extension and scripts: the session scratchpad (`ff/`), throwaway.

## 1. Desktop: what was seen

| # | App(s) | What showed first | Cause | Fixed |
|---|---|---|---|---|
| D1 | every Compose app (eusafe worst) | The window mapped as an **empty pure-black box** (not even the family's dark ground), then the app. Cold start: 1.2 s of black (eusafe, source build). Warm: eusafe 340 ms, eutime 25 ms, euview 50 ms, eumeter 45 ms; the others an empty dark ground for 30-100 ms. | AWT maps the window at once; Compose's first frame waits for its renderer (skiko) to start. `WindowGround` paints the AWT window, but skiko's own surface covers it and is black until it draws. | Yes, shared (eu-desk `WindowMemory`) |
| D2 | euweather, eutime, eubooks, euview, eusafe (every window with the system's title bar) | First frame(s) laid out for the wrong size: content shifted by a title bar, a bottom bar missing, then relaid. Window log: mapped at one height, a resize of 39 px (the title bar) 3 ms to 1.6 s later. | AWT on XWayland learns the title bar's height only after the window is mapped and corrects the size of a window already on screen. What `WindowMemory` learnt about it flips between two states from one X server to the next, so the jump comes back. | Yes: not seen any more (see D1's fix: the window is uncovered only once it stands as it will stay). The AWT correction itself still happens, see gap G1 |
| D3 | eubooks | **Opened at its default size and place, then moved and resized to where it was left** (and at a size taller than the screen at a first start). | Its window was made with `rememberWindowState(size = 760×980)`; only `WindowMemory.follow` knew the kept place, and Compose's state put the default back before the window showed. Every other app passes `WindowMemory.opening`. | Yes (eubooks Main.kt) |
| D4 | eumessages | WM_CLASS `com-eumeter-eumessages-desktop-MainKt`: the dock cannot match the window to its desktop entry (a generic entry, not eumessages'). | The family's WM_CLASS fix (`awtAppClassName` before the first window) was missing in eumessages only. | Yes (eumessages Main.kt) |
| D5 | lent tab pages (eu-look `OwnerTabs`, euview `Lending`) | By reading: a lent page's frameless window was shown at 800×600 at the window manager's place, then moved over its host's page. | Placed by `WindowFollow` only after it was on screen. | Yes, by code (placed before it is shown, `WindowFollow.pageNow`); not run live (needs two apps lending) |
| D6 | all | Monitor setup changed between runs (Jim's report). | The kept place was only "brought into view": a window bigger than the new screen was cut to the screen's size but kept its place and proportions badly; a window spanning two monitors was shrunk even when nothing changed. | Yes, shared (eu-desk `WindowMemory.placeFor`), see §3 |

Not seen anywhere (each app, open and reopen): a light frame before the dark
look, default fonts then family fonts, a tab strip painting empty, navigation
landing elsewhere first. eufiles and euhome (windows that draw their own bar)
open exactly where they were left with no resize at all.

## 2. Desktop: the fixes

**D1 + D2: a new window is see-through until it is ready** (eu-desk
`WindowMemory.Follower.veilFirst`). Every family window already goes through
`WindowMemory.follow` before it is shown. There, the X window AWT has just
made (a Compose window is made before it is shown) gets the window manager's
own opacity 0 before it is mapped, the renderer's first frame is watched (the
skiko layer's render delegate, wrapped once and put back after the first
frame), and the window is uncovered when both its first frame is drawn and it
stands where it was left. At most 3 s; where there is no X server or no skiko
layer, nothing changes. It is not a delay: the window appears at the moment
its first frame exists, which before was the moment the black box turned into
the app. The same see-through was already used when a tray app's hidden
window is shown again (2026-11-27).

After (source builds, warm): every app's window goes straight from nothing to
its first drawn frame at its kept place (ms after mapping): eufiles 230,
euhome 252, eubooks 257, eumeter 261, eutime 279, eusafe 444, euview 472,
eumessages 479, euweather 485; no black frame, and the title-bar resizes AWT
still makes (logged 3-260 ms after mapping) all fall before the window is
uncovered.

**D3:** eubooks makes its window from `WindowMemory.opening`, like the rest.

**D4:** eumessages sets WM_CLASS `eumessages` before its first window.

**D5:** a lent page's window state is set over its host's page (asked of the
X server) before the window is shown.

## 3. Monitors: the same setup exactly, another setup by proportion (D6)

`window.properties` now keeps, with the place, the screens it was left on:
each screen whole and the part a window may use (`screens`, `screen.N`,
`screen.N.work`). Only the latest setup is kept (it is rewritten whenever the
window is moved or resized). On opening (`WindowMemory.placeFor`, before the
window is made, so it opens there and never moves there):

- the same screens: exactly where it was left, also across two monitors;
- the screen it was on is still there and unchanged (an external monitor
  plugged in or out beside it): exactly where it was left;
- otherwise: on the corresponding screen (the same monitor moved elsewhere,
  recognised by its size; else the one in the same position; else the first),
  at the same place and the same share of it, made smaller where needed and
  wholly on that screen;
- a place kept before this change: as before (brought into view).

The kept place stays the person's own until they move the window, so the old
setup coming back gives the old place back. The same monitor found
elsewhere among the screens keeps its place exactly (only kept within the
part a window may use there). Unit tests: eu-desk `WindowMemoryTest` (eight
new cases). Live, the private shell restarted with different virtual
monitors, eutime from source (`mon2-*.log`):

| Left at | Under | Reopened at | Expected |
|---|---|---|---|
| 300,200 960×540 on the 1920×1080 | that + 1280×800 | — | — |
| | 1280×800 only (work area from y 32) | 200,174 640×384 | the same share: 200,174 640×384 |
| | both again | 300,200 960×540 | exactly |
| 100,100 800×600 on 1280×800 alone | 1920×1080 + that 1280×800 (now at x 1920) | 2020,100 800×600 | the same monitor, same place |

Each opened there directly (made there, nothing moved after it was seen).

## 4. Phone (code review + compile, no device)

| # | App(s) | What showed first | Cause | Fixed |
|---|---|---|---|---|
| P1 | eufiles, eusafe (+ its fill sheet), euview, eutime, euweather, eumessages | On a phone in light mode: dark status-bar icons over the dark app and a white veil behind three-button navigation for the first frame(s), then corrected (eufiles, eusafe: never corrected). | `enableEdgeToEdge()` with its defaults (they follow the phone, not the app) in onCreate; the app's own choice was applied from a `LaunchedEffect`, which runs after the first frame is drawn. | Yes: eu-look/android `EuBars` |
| P2 | euhome (+ Blocked), eubooks | The bars set only from a `LaunchedEffect`: the first frame drawn with the theme's opaque bars and not edge to edge, then relaid edge to edge. | as P1 | Yes: `euBarsAtStart` in onCreate + `EuBars` |
| P3 | eumeter (main, alarm ring, both widget choosers) | A chosen theme colour (or light) appeared a moment after the first frame, which was drawn in the default dark amber. | `collectAsState(initial = true / null)` on DataStore flows. | Yes: `SettingsDataStore.lookNow()` read before `setContent` (waits at most 300 ms, else the defaults as before) |

Splash and window backgrounds were already dark in every phone app (`#0D0A08`
or `#14110E`), and every activity that rebuilds on rotation keeps its state.

`EuBars`: `euBarsAtStart(activity)` in onCreate sets edge to edge with the
family's dark bars before anything is drawn; `EuBars(activity, dark)` in the
content applies the app's own choice in a `DisposableEffect`, which runs as the
first composition is applied, before its frame is drawn.

## 5. Evidence

In `~/.cache/eu-firstframe-2026-12/`:
- `before-installed-clean.log`, `before-installed-first-frames.txt`: the
  installed apps, first frames classified (BLACK / app / desktop).
- `before-eusafe-black-first-frames.png`: eusafe from source before the fix,
  22 frames over 1.2 s, all black.
- `before-euweather-eutime-eubooks-first-two-frames.png`: the wrong-size
  first frame next to the corrected one, for each.
- `after-*.log`, `after-first-frames.txt`, `after-eutime-first-frames.png`.
- `mon-*.log`: the monitor runs.

## 6. Gaps

- G1: AWT's own title-bar correction (a 39 px resize 3-20 ms after mapping
  on XWayland) still happens; it is now behind the see-through, so not seen.
  The learnt insets can still flip between two states from one X server to
  the next (seen in the private shell); harmless now, but `learn()` could be
  made steadier.
- G2: lent-page placement (D5) and a tray app's window shown from its tray
  icon (eusync; the test shell could not find the icon to click) were read,
  not run.
- G3: the private shell's title bars are GNOME's default light ones; in a
  dark-themed session they follow that theme (native chrome, not ours).
- G4: eumeter phone: in light mode the status bar's icons stay light (theme
  `windowLightStatusBar=false`, no edge-to-edge style); not a first-frame
  bug, left as it was.
  FIXED 2026-12-02: eumeter never set its bars' appearance at all (only
  `setDecorFitsSystemWindows(false)` and the dark theme's
  `windowLightStatusBar=false`), so the icons stayed light whatever the look.
  Main (+ work task, family link), alarm ring and both widget choosers now
  call `euBarsAtStart(this, lookNow().first)` before `setContent` and
  `EuBars(this, isDark)` in it (live look changes follow). Material's
  ModalBottomSheet sets its own window's icons from the PHONE's mode
  (`isSystemInDarkTheme()`); new eu-look `EuBarsFollow(dark)` gives such
  windows the app's look, used in `EumeterTheme` and eufiles. eubooks'
  ReceiveActivity had no EuBars and ignored the stored look: both added.
  Left: eumeter's translucent dialog activities (pin, capture, share-in)
  sit over another app and keep the platform's dark-theme icons.
- G5: nothing on a device; the phone fixes are compile-checked only.
