# eumeter as a launcher: the app drawer, the basics, panel icons

Jim, 2026-10-26: "app drawer should look way nicer … this is how users
might be able to make eumeter their launcher, and have a healthier
relationship with phone and digital life … quick icon for gallery and let
users choose gallery app … for basic apps in general … icons available to
customize panels with in general … turn it into icon or upload tiny
image."

Four things, then a second round the same day (§5). All uncommitted and
unverified on devices.

## 1. The app drawer (phone)

`AppDrawerSheet` / `AppGrid` in `app/ui/widgets/AndroidWidgets.kt`. The
APPS widget opens a tall sheet in eumeter's own clothes: the theme's
surface and extra-large corners, a rounded search pill (no keyboard until
it is touched), apps as icons in soft round wells (`surfaceVariant` at 55 %) with
their names beneath, letter headings between groups and an A–Z rail on
the right to drag along. Searching flattens the grid to the matches.
Long-press an app: **Put on home** (an APP widget on the surface you are
looking at, through `HomeViewModel.createWidget`, registered by the home
screen as `AndroidWidgetHost.putOnHome`) or **App info**.

The sheet does not fall at a touch ("swipes down too easily"): a
`NestedScrollConnection` on the grid (`pullGate`) swallows the first
120 dp of a downward pull once the grid is at its top, and a fling that
never got past that, so only a deliberate pull — or the handle — closes
it.

**Batch add** (New widget → App): a long-press on an app starts picking,
further taps add or drop more, and the dialog's button becomes **Add N**;
`HomeViewModel.createWidgets` places them one after another in a single
coroutine so each lands on the next free cell. A plain tap with nothing
picked still adds that one app at once.

The widget's own "Show" setting still applies (icon and name / icon only /
name only — name only is a plain list) and "Icon colour: panel's colours"
tints the app icons in the accent. Apps load off the main thread once per
open; icons load per tile as they come on screen.

The desktop's Programs drawer (`ProgramList`) gets the same pill, letter
headings and rounded rows.

## 2. Home screen

A disabled `activity-alias` `.HomeLauncher` with the HOME category targets
MainActivity. Settings → Appearance → **Use eumeter as a home screen**
enables it (`setComponentEnabledSetting`) and opens Android's Home app
chooser; off, Android never lists eumeter. The other launcher is never
touched. Off by default and findable only there — never prompted.

## 3. The basics

`WidgetKind` gained `basic = true` kinds: Camera, Gallery, Phone, Messages,
Browser, Clock, Calendar, Contacts, Email, Maps, Music, Calculator, Files,
Settings. **Clock is a live clock**: its face is the time itself
(`ClockFace` in `WidgetPanelContent`, `liveTimeText()` re-reads at each
new minute, locale short form), sized to the panel. **A tap does
nothing** on either device — eumeter is the alarm app and never hands off
to another one (Jim). Each basic has a themed Material glyph (`widgetKindIcon`, ui-core
`PanelIcon.kt`) drawn in the panel's content colour, so a home of basics
sits in the theme rather than a row of brand logos. The phone opens its
default app for each (`basicIntents`: the `CATEGORY_APP_*` main selector,
then a plain fallback such as `ACTION_DIAL`, `mailto:`, `geo:`); the
widget's settings offer **Choose an app** (the same app grid) and **Use
the phone's default**. A basic nothing answers says so and opens its
settings. Manifest `<queries>` cover the categories so the chooser can
resolve them.

**A basic's icon is never replaced by an app's** (2026-12-20, Jim: "don't remove the icon and
change it to the app logo … the icon was the whole point"): choosing or changing the app sets what
the tap opens and nothing else, on both devices (`WidgetSpec.keepsOwnFace`). A tile that should look
like an app is an App tile.

On the desktop a basic with an **obvious counterpart** works at once
(`DesktopCounterparts`, §5); the rest are faded until linked (a web
address or a command). The New widget dialogs on both devices show the
basics as a row of themed tiles, then the rest.

## 4. Panel icons

`PanelIcon` (ui-core `panel/PanelIcon.kt`): any panel can wear a glyph —
one of ~150 curated Material icons (`PanelIcons`, searchable by name and
a few plain words) or a tiny picture — beside its name (**Icon and
name**) or instead of it (**Icon**). Stored in the panel's displayConfig
and absent until chosen:

```
"icon": {"name": "Brush", "show": "both"}
"icon": {"image": "<base64 PNG, ≤ 80 px on the long side>", "show": "icon"}
```

A picture is shrunk on pick (phone `encodeTinyIcon` via BitmapFactory
sampling; desktop `encodeTinyIcon` via ImageIO) to a few KB so it rides
with the panel to every device; it is decoded by `LocalImageDecoder`,
which each app provides at its root (BitmapFactory on the phone, Skia in
the desktop theme). Every single-metric face, the widget face and the
compound front page draw their name through `PanelName`, which honours
the setting: a glyph-less panel always shows its name; "Icon" on a panel
that is nothing but its name (boolean, survey) fills the face with one
large glyph, elsewhere the glyph takes the name's top-left slot. Widgets
keep their own "Show" chips; a chosen glyph replaces their kind's.

Both panel settings forms (phone `PanelEditSheet`, desktop
`PanelSettingsDialog`) have an **Icon** section: Name / Icon / Icon and
name, the inline searchable icon grid, **Picture…**, **None**. The phone's
sheet now also carries `textStyle` and `icon` through when it rewrites the
displayConfig (it used to drop the desktop's text styling).

## 5. Second round (26 Oct, later)

Jim: "app launcher swipes down too easily · app vs program distinction
not needed · widget settings: background glow colour like other metrics,
recoloured icon in eumeter colour · top row has so many buttons it covers
the name — view source and new page can move to the bottom · clock widget
as an actual clock · one square of grid: the app's full logo with no grey
border · desktop flashlight should be max brightness · clicking a greyed
widget on the desktop should ask directly whether to select its path ·
some widgets have obvious counterparts (settings, camera, browser)."

- **Drawer pull gate** — §1.
- **App = program.** `WidgetKind.others` is Flashlight, App, Website, App
  drawer. "App" on the phone picks an installed app (`package`); on the
  desktop it is the program list or a command (`desktopTarget`) — "whatever
  makes sense locally"; each device links its own side from the widget's
  settings. `PROGRAM` is kept so an existing one still works, never
  offered.
- **Background: Plain / Glowing** (`WidgetSpec.glow`, config `"glow":
  true`) in the shared `WidgetSettingsSection`, both devices: Glowing wears
  the metric's lit colour (the one a met goal glows in). The panel's own
  Colour section still wins. "Icon colour: panel's colours" (`tintIcon`)
  was already there and recolours an app's icon in the panel's content
  colour.
- **Note editor top row** lost "View source" and "Add page"; both live on
  the formatting bar (source toggle at the end of the scrolling formatting
  group, Add page beside undo/redo). The formatting group now scrolls
  sideways when the row is narrow.
- **Clock** — §3.
- **One-cell face.** `PanelCard` passes `singleCell` (col and row span
  both 1) down to `WidgetPanelContent(single = …)`. On a one-cell widget
  with icons showing, an app's own logo fills the whole square
  (`ContentScale.Crop`, no well, no name, loaded at 216 px —
  `AndroidWidgetHost.panelIcons`, a cache apart from the drawer's 96 px
  one); a themed glyph or a chosen PanelIcon sits large (58 % of the
  square) and alone on the panel's colour. Any bigger panel keeps the
  icon-and-name face as it was.
- **Desktop flashlight at full brightness.** `ScreenBrightness` (desktop)
  pushes the backlight to its maximum while the white window shows and
  puts it back after, on one worker thread so restore never overtakes
  boost. Tried in order: GNOME's power daemon over D-Bus (`gdbus`, no root
  — this is the path on Jim's machine), KDE's (`qdbus`), `brightnessctl`,
  `xbacklight`, the sysfs backlight when writable, `ddcutil` for an
  external monitor; `brightness` on a Mac, WMI on Windows. Nothing found —
  nothing changes.
- **The direct ask.** A click on a faded widget on the desktop now sets
  `DesktopWidgetHost.linkAsk` → "Link “X” here? … Pick the program it
  should open here?" with **Pick a program** (the program list, or a web
  address / command) and **Not now**. The long-press settings form is
  unchanged.
- **Counterparts.** `DesktopCounterparts.of(kind)` finds, once per kind,
  what this computer has, each with a `target` string that
  `DesktopWidgetHost.open` can run (a command, a folder — `open` now opens
  a directory in the file manager — or an address). Three are **obvious**
  and open at once: Browser (`about:blank` in the default browser),
  Settings (gnome-control-center / systemsettings / …), Camera (cheese /
  kamoso / …), with Mac (`open -a`) and Windows (`ms-settings:` and
  friends) equivalents. The rest are a guess — Email (`mailto:`), Files
  (home folder), Gallery (Pictures), Music (a player on the PATH, else the
  Music folder), Calculator, Calendar, Contacts, Maps — so the **first
  click asks**: "Open <it>? … Use it / Something else… / Not now". *Use
  it* writes the target into the widget's `desktopTarget` (linked from
  then on) and opens it; *Something else…* goes straight to the program
  list / address field. A widget with a counterpart is not ghosted; a link
  set in its own settings always wins (desktopTarget → url →
  counterpart). Phone, Messages and Clock have none.

## 6. Third round (27 Oct)

Jim: "app drawer takes ages to open on launch · panel colour instead of
logo should be an overlay hue, not a solid colour · weather widget · screen
off/power widget · double tap to lock screen on dead space if using as
launcher · world clocks as widgets, select time zone or always local."

- **Drawer ready before it is asked for.** `AndroidWidgetHost.start()`
  reads last time's app list from `cacheDir/apps.json` (milliseconds),
  runs the live query behind it, writes the cache back, and warms the
  first forty icons. `AppGrid` shows whatever the host has at once and
  refreshes behind.
- **Icon wash.** `iconWashFilter(color)` (ui-core PanelIcon.kt): a 55 %
  coat of eumeter's accent over the logo (`BlendMode.SrcAtop`) instead of
  a flat silhouette; used by the widget face (both sizes) and the drawer
  tiles. Labels: "Their own colours / Washed in eumeter's colour".
- **Weather** is a BASIC: a loud themed glyph (WbSunny) that opens the
  phone's weather app (the maker's own, then the common ones; none → choose
  an app, like every basic). eumeter fetches nothing — it has no internet
  permission and never will. (A data-fetching version with the INTERNET
  permission was built and reverted within the hour on 27 Oct; that was a
  rule broken, not a feature.)
- **Screen off** (`WidgetKind.SCREEN_OFF`): on the phone through
  `LockScreenService`, an accessibility service that listens to nothing
  and performs one global action, LOCK_SCREEN (the power button; the
  device-admin route disables fingerprint unlock after). Off until the
  person switches it on in Accessibility settings; a tap before that says
  so and opens that page. On the desktop a counterpart: `loginctl
  lock-session` / `xdg-screensaver lock` / GNOME's command, `pmset
  displaysleepnow` on a Mac, `LockWorkStation` on Windows.
- **Double-tap to lock** on home's dead space, only while eumeter is the
  phone's home app (the HomeLauncher alias enabled), through the same
  service; single tap keeps adding a panel. Settings › Appearance says so
  under the home-screen switch and offers the Accessibility page when the
  service is off.
- **World clocks.** `WidgetSpec.zone` (IANA id; blank = here). The clock's
  settings: "Shows the time: Here / <city (UTC+9)>" with `WorldClockPicker`
  (search over the zone list, each row with its offset and time now); the
  chooser has a "World clock" row that makes a clock named after the city.
  The face shows the time there and "tomorrow"/"yesterday" when its date
  is not ours.

## 7. The family's app icons: one standard (23 Nov 2026)

Jim: "I previously raised some being on black square backgrounds some
transparent, but also net size seems somehow imbalanced with some. please
make sure all very consistent in this regard." Settled the same day: every
desktop launcher, dock and window icon is the rounded `#0D0A08` tile with the
app's mark on it (FAMILY_UI.md §18, §19).

Comparison sheet: `docs/marks/desktop-icons-2026-11-23.png` (before and after,
48 and 128 px, dark and light desktop, plus the phone icons under a round mask).

### 7.1 Measured before (512 px; the mark measured on the tile)

"Mark" is the box of every pixel that is not the tile's ground, as a share of
the tile's side; "span" is √(w × h) of that box; "ink" the share of the tile
the mark actually covers; "centre" the box centre's offset from the tile's
centre, % of the side (+ = right / down).

| App | Where measured | Canvas | Ground | Tile / corner | Mark w × h | Span | Ink | Centre |
|---|---|---|---|---|---|---|---|---|
| eumeter | installed (`/opt/eumeter/lib`, and `~/.local/share/icons/eumeter.png`, see 7.5) | 512 | **clear** | — | 90 × 72 | **80** | 17 | −0.1, 0.0 |
| eumeter | repo, not yet installed (`eumeter-tile.png`) | 512 | tile | 100 / 22 | 64 × 52 | 58 | 9 | −0.2, −0.1 |
| eusync | installed | 512 | **clear** | — | 88 × 58 | 72 | 13 | 0.0, −0.1 |
| eusync | repo, not yet installed (`eusync-tile.png`) | 512 | tile | 100 / 22 | 61 × 41 | **50** | 7 | −0.1, −0.1 |
| eufiles | installed = repo | 512 | tile | 100 / 22 | 43 × 46 | **44** | 11 | +2.5, −1.3 |
| euview | installed = repo | 512 | tile | 100 / 22 | 55 × 42 | **48** | 12 | −0.2, +2.4 |
| euweather | installed = repo | 512 | tile | 100 / 23 | 64 × 60 | 62 | 20 | +0.8, −0.1 |
| eumessages | installed = repo | 512 | tile | 100 / 22 | 70 × 58 | 64 | 15 | 0.0, +2.6 |
| eutime | installed = repo | 512 | tile | 100 / 21 | 84 × 84 | **84** | 13 | 0.0, 0.0 |
| eusafe | installed = repo | 512 | tile | 100 / 20 | 52 × 71 | 61 | 23 | 0.0, 0.0 |
| eubrowser | installed (`~/.local/share/icons`) = `art/out` | 512 | tile | 100 / 22 | 77 × 62 | 69 | 13 | +2.1, **+7.7** |
| eumail | installed (`~/.local/share/icons`) | 512 | tile | 100 / 22 | 63 × 45 | 53 | 13 | 0.0, 0.0 |
| euoffice | installed (`/usr/share/icons`) = `branding/desktop` | 512 | tile | 100 / 20 | 45 × 66 | 54 | 14 | 0.0, 0.0 |

euhome and eumaps have no desktop app. So: two grounds (eumeter and eusync
still clear where installed), corners from 20 to 23 %, and marks from 44 % to
84 % of the tile, some up to 8 % off centre. Each icon had been drawn its own
way (eubrowser's builder zoomed the phone vector 1.42×; eumail's candidates
drew a 20 % corner; the Gradle apps' PNGs were drawn one at a time).

### 7.2 The standard

- **Tile = the whole canvas**, rounded **22 %** of its side, `#0D0A08`. That is
  what eubrowser's builder and nine of the eleven icons already had.
- **The tile is the phone's visible icon.** A launcher shows the middle 72
  of the adaptive icon's 108 units, so a desktop tile is the phone's 72 units
  drawn at the tile's size: one drawing, the same proportions on both.
- **The mark's size: its span is 63 % of the tile.** Span = the geometric mean
  of √(box w × h) and √(convex hull area). Why this measure: the box alone
  makes round and sparse marks read small (a disc fills π/4 of its box;
  Material's product-icon keylines give a circle about 11 % more diameter
  than a square for the same weight), and the hull alone over-corrects thin
  diagonal marks (eusync's plane and trail, eumaps' pin and trail) until they
  touch the edges. Ink area was rejected: it would blow up outline marks
  (eumail's envelope, eutime's ring of dots) against solid ones (eusafe's
  lock). 63 % is the middle of where the phone marks already were (62–67 %
  for eight of thirteen), so most phone icons barely move.
- **Limits:** no ink farther from the centre than the phone's safe zone (33 of
  108, 45.8 % of the tile) and no box wider or taller than 80 % of the tile.
  A mark that would cross either is drawn as large as they allow.
- **Centred by its box.**

Tray icons stay bare glyphs (§18). Only eusync has one (`tray-*.png`, 128 px):
the plane, the plane in motion and the error cross are each 84–85 % wide,
57–62 % high, within 5 % of centre: already even, unchanged.

### 7.3 After

All: 512 canvas, tile 100 %, corner 22 %, box centred (≤ 0.1 %).

| App | Mark w × h | √(w·h) | Ink | Span (standard) |
|---|---|---|---|---|
| eumeter | 77 × 62 | 69 | 13 | 63 |
| eusync | 78 × 52 | 63 | 11 | 53 (safe-zone limit) |
| eufiles | 63 × 68 | 66 | 24 | 62 (safe-zone limit) |
| euview | 77 × 59 | 67 | 24 | 63 |
| euweather | 70 × 65 | 68 | 23 | 63 |
| eumessages | 71 × 61 | 66 | 15 | 63 |
| eutime | 68 × 68 | 68 | 9 | 63 |
| eusafe | 56 × 75 | 65 | 26 | 63 |
| eubrowser | 75 × 61 | 68 | 13 | 63 |
| eumail | 75 × 54 | 64 | 18 | 63 |
| euoffice | 52 × 76 | 63 | 18 | 62 (safe-zone limit) |

### 7.4 One generator

`scripts/family_icons.py` draws every icon from each app's phone vector (the
108-unit Android `<vector>` its launcher shows; eumeter's is the traced
`ic_splash_mark.xml`, its launcher foreground being a bitmap), never from a
bitmap: `lay` writes the Gradle desktop apps' 512 px PNGs, `sizes` any set
16–512 plus an SVG, `phone` reports (and `--write` sizes) the phone marks,
`measure` reads any icon file, `sheet` draws the comparison. Its renderer
handles groups, strokes and gradients and shares eumaps' path code.
eubrowser's `art/build_icon.py` (also eumail's install) and euoffice's
`art/lay_mark.py` call it, so a new icon cannot drift. A new app adds one
line to `MARKS` (and `DESKTOP_PNGS`).

Every phone mark (all thirteen) is wrapped in one group, `eu_standard`,
that sizes and centres the drawing inside it to the same standard (the
drawing itself is untouched; rerun `phone --write <app>` after changing a
mark; euoffice's `art/lay_mark.py` does it itself). Before → after, span as %
of the visible 72:

| App | Before | After | Centre before (units of 108) |
|---|---|---|---|
| eusync | 45 | 53 (limit) | −4.5, +1.1 |
| euhome | 78 | 63 | 0, 0 |
| eufiles | 62 | 62 (limit) | +2.7, −1.3 |
| euview | 67 | 63 | −0.2, +2.7 |
| euweather | 64 | 63 | +0.6, −0.1 |
| eumessages | 62 | 63 | −0.3, +3.5 |
| eutime | 77 | 63 | 0, 0 |
| eusafe | 63 | 63 | 0, 0 |
| eumaps | 53 | 57 (limit) | 0, 0 |
| eumeter | 66 | 63 | −0.6, +3.6 |
| eubrowser | 68 | 63 | +1.7, +5.8 (ink was 33.7, just past the safe zone) |
| eumail | 56 | 63 | 0, 0 |
| euoffice | 57 | 62 (limit) | 0, 0 |

- **eumeter**: its launcher bitmaps (`mipmap-*/ic_launcher_foreground.png`,
  and `ic_launcher` / `ic_launcher_round` as the tile and the round tile)
  are now drawn from the traced vector `ic_splash_mark.xml` (`family_icons.py
  mipmaps eumeter app/src/main/res --foreground --round`). The trace matches
  the old bitmap: under 1 % of pixels differ, all on edges; the mark looks
  the same. The start screen and the launcher are one drawing again.
- **eubrowser**: `art/mark.xml` carries the group; `android/apply.py` draws
  the old-phone launcher bitmaps (`ic_launcher*.webp`) with `family_icons.tile`
  and carries its fixed `INK` box through the group
  (`family_icons.standard_square`), so the cropped logos (menu, notification,
  wordmark, widget) still fill their pictures.
- **eumail**: `android/layer/res/drawable/eu_mark_placeholder.xml` carries the
  group; `apply.py`'s `MARK_BOX` is carried through it the same way
  (`mark_box()`); the old-phone `layer/res/mipmap-*/ic_launcher.png` are
  redrawn (`family_icons.py mipmaps eumail eumail/android/layer/res`).
- **euoffice**: `lay_mark.py` gives `eu_mark.xml` the group and draws every
  tile from it: the desktop icons and the in-app `images/euoffice-mark.svg`
  (also `toolbar-bg-logo.svg`, `collabora-office-white.svg` and the engine's
  logo SVGs). Its engine start pictures (`intro*.png`) are a banner, not a
  tile, and stay as they were.

eubrowser's and eumail's `apply.py` were each run twice against their
upstream trees; the second run left the tree identical. Running
`lay_mark.py E3` twice also leaves `branding/` identical (and so does
`lay_mark.py E13r`, the mark since 2026-12-27).

### 7.5 What carries it

- The eight Gradle desktop packages (eumeter, eusync, eufiles, euview,
  euweather, eumessages, eutime, eusafe): new `*-tile.png` / `*-icon.png`
  (launcher and window icon). The stamped icon names that keep GNOME from
  showing a cached old picture moved on (`eumeter-mark-3`, `eusync-mark-3`,
  the others `-mark-2`).
- eubrowser and eumail: drawn at install (`desktop/install.sh`, through `family_icons`).
- euoffice: `branding/desktop/hicolor` (16–512 and the SVG) relaid; its
  desktop build installs them.
- The phone APKs of every app above (eumeter included); eubrowser's and
  eumail's after their `apply.py` (already laid in their trees) and a build;
  euoffice's after its next phone build (`branding/` is copied at build time).
- A stale `~/.local/share/applications/eumeter.desktop` (from before the
  package; `Icon=~/.local/share/icons/eumeter.png`, the bare mark on clear)
  took precedence over the package's entry of the same name and kept the
  clear eumeter icon in the menu; moved away the same day.

## 8. A family app's tile is the same drawing on both (19 Dec 2026)

Jim: "the same app, so same logo, in same size, as in same grid, is totally different in desktop and mobile … on
desktop a lot of them dont even fit in the square they have. should be nearly identical in principle really same logos
same grid same all that."

Cause: the phone's eumeter draws a family app as its adaptive icon's foreground alone (the middle 72 of 108 units, no
ground; `AndroidWidgets.iconOf`), while the desktop drew each program's menu icon, a dark rounded square of its own
with the mark at whatever size that app's installer used (some from older rounds, euhome's tiny, euoffice's and
eubooks' to the edge), scaled to 92 % of the tile: a square in the tile's square.

Now the desktop draws exactly the phone's picture: `python3 scripts/family_icons.py tiles` renders each phone vector
(MARKS, and eutube's T7) the way the phone shows it, at the phone's 216 px, into
`ui-core/src/marks/family-marks/<app>.png` (one folder for both since §9); `FamilyMarks` (desktop) uses it for any family app's tile and in
the Organise sheet, by the tile's family app or the menu entry's program name. Other programs keep their menu icon.
No mark was changed. Run `tiles` again whenever a mark changes; `FamilyMarksTest` fails when an app has no drawing.

## 9. A family app's tile is that app, on it or not (25 Dec 2026)

Jim: "on desktop/mobile, even when a eusuite product isnt on it, it should know the icon and fill in the tiles for it
properly not just the unknown app thing." And: "some actually arent seming linked - eutube for example is on this
device but icon is not proper in eumeter, seems like the family connection might have a bug in those detections."

**One rule** (`WidgetSpec.familyOn`, ui-core, over eu-common `EuApps.forTarget`): an app tile, a live widget, a pinned
shortcut or an eu:// link is the family app it names, by whatever it holds: a phone's package, a computer's program
wherever it was laid when the tile was made (`/opt/<app>/bin`, `~/.local/bin`, `/usr/share/eusuite/<app>/start`,
`/usr/bin`, euoffice's `coda-qt`), a name from before a rename. The device's own choice comes first: a tile whose person
chose another app here is that app here. A basic (Email, Files) keeps its own face (§3) whatever it opens. Nothing is
written back into the record, so an older eumeter reads what it always read.

**The mark** is the drawing of §8, whether the app is here or not, through the same icon styles. One folder,
`ui-core/src/marks/family-marks/`: the computer's resources and the phone's assets (113 KB in the phone app). An
installed app's icon on the phone is still read from the app itself. **The name**: what the person called the tile; a
tile never named, or still carrying its app's own earlier name (euclock), says the app's name of today
(`FamilyTiles.label`).

**Not here** is said by the fade any app that is not on this device already had on its name-and-glyph face (72 %,
`UNLINKED_ALPHA`): plainly not lit, and the mark still known. The 38 % of a phone-only switch hid dark marks. A press
says it in one line ("eubooks isn't on this phone"; "eumusic is an app for phones. There is none for a computer."), and
only where euinstaller is installed and there is such an app for this device, "See it in euinstaller" opens its page
there (`eu://euinstaller/app/<name>`). An app installed later works at once, with its tile, on both: the phone hears of
packages put on and taken off, the computer looks every few seconds while its window is in front.

**What was wrong with eutube**, and with more than eutube: it was not in `EuApps` at all; `FamilyOpen.program` knew only
`/opt` and `~/.local/bin`, so eubrowser, eumail and eutube put on by euinstaller, and euoffice, counted as not installed;
a command was read by its last word, and theirs is `start`; and on the phone an icon once missing was never looked for
again. `EuAppsWholeTest` holds the list against the store's pages, every phone app and every computer package, both ways.
eutube has no door (`EuApps.App.door`): it is named, drawn and opened, and never asked for what it cannot do
(`EuApps.WITH_DOOR`: routines, backups, carrying, tones). eushell has no window and is on no tile (`EuApps.NO_APP`).

## 10. A tile for each newly installed app (27 Dec 2026)

Jim: "should enable in eumeter if as home to automatically add a tile for newly installed apps". A switch in Settings,
Home screen, off to begin with, this phone only. While eumeter is the home screen, an app that comes onto the phone
gets a one-cell tile in the first free place of the home's last page, unless one stands somewhere already, and the
undo chip says so (`HomeViewModel.tilesForNewApps`). New means Android's own first day of the app is after the last
look, so an update is not new. It hears of an install as the app drawer does; no permission was added.
