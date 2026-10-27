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
