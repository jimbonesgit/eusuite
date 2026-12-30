# The eu family's common look

The reference every app in the family is held to. eumeter's phone UI is the
model (`app/…/ui/`, shared `ui-core/`); this page writes down what it does so
the other apps can do the same. Custom things stay custom; the core
functional things — colours, icons, bars, menus, dialogs, settings, button
labels — are the same everywhere.

Shared code, so the values are not copied by hand:

| What | Where | Who uses it |
|---|---|---|
| The colours themselves (`EuPalette`: grounds, amber, text, the mark's orange → amber) | `eu-look/kotlin/com/eumeter/look/EuPalette.kt` | every theme reads them: the family theme, eumeter's `ui-core/…/theme/Color.kt`, eusafe's, eusync's `EuColors`, eumessages' |
| Palette roles, type scale, shapes (`EuFamilyTheme`, `EuFamily { }`) | `eu-look/kotlin/com/eumeter/look/EuFamilyTheme.kt` | euview, eufiles, eumessages, eusync (phone and desktop), euhome, euweather |
| Bar, settings rows, confirm dialog, one-line label, icon names (`EuTopBar`, `EuSection`, `EuSwitchRow`, `EuNavRow`, `EuConfirm`, `EuLabel`, `EuDeleteIcon`, `EuIcons`, `EuGearMenu`, `EuGearMenuItems`, `Modifier.euBarBleed`) | `eu-look/kotlin/com/eumeter/look/EuFamilyParts.kt` | the same; eumeter (phone and desktop) uses `EuLabel`, `EuNavRow`, `EuSwitchRow`, `EuGearMenuItems` and `euBarBleed` on its own theme |
| The tide: grounds follow the day and the seasons (`EuTide`; applied by `EuFamily` and eumeter's two themes). Each app keeps its own switch (`EuTones` + `EuTonesRow` in its appearance settings, stored by eu-seam / eu-desk `TonesPref`, bound before the first frame); eumeter's "Apply to all family apps" sets every app's switch once (seam method / socket op `tones`, eumeter only; `TonesFamily` in eu-common) | `eu-look/kotlin/com/eumeter/look/EuTide.kt`, `EuTones.kt` | every family app but eumaps and eubrowser |
| A list's order and view (`EuSortButton`, `EuSortHead`, `EuViewToggle`, `EuViewPick`, `EuListBar`, gear `Sort` / `View`, `EuSortRow` / `EuViewRow`, remembered per screen by `rememberEuSort` / `rememberEuListView`) — §12 | `eu-look/kotlin/com/eumeter/look/EuListControls.kt` | eumeter phone and desktop (cabinet lists, quick notes, Cabinets page); the rest adopting (§12) |
| A box with a field in it, whose buttons stay over a phone's keyboard (`EuFieldBox`) — §7 | `eu-look/kotlin/com/eumeter/look/EuFieldBox.kt` | eubooks |
| Picking several rows of a list (`EuSelection`, `rememberEuSelection`, `EuSelectionBar`), an icon action with its name on demand (`EuIconAction`), the tooltip itself (`EuTooltipBox`, `EuTouchTooltip`, `EuMouseTooltip`; eumeter's `LabelTooltip` draws with it) — §5 | `eu-look/kotlin/com/eumeter/look/EuSelection.kt` | eufiles (folders, record pages), eumessages phone and desktop (inbox) |
| The hold that throws a sitting away (`HoldToDiscardDialog`) | `ui-core/…/ui/util/HoldToDiscard.kt` | eumeter phone and desktop |
| The roles as Firefox's accent variables | `eubrowser/desktop/layer/chrome/*.css`; Android: the "home ground, dark" edits in `eubrowser/android/apply.py` | eubrowser |
| The same roles as CSS variables | `eumaps/web/styles.css` (`:root`) | eumaps |

All of it lives in **`eu-look/`** (package `com.eumeter.look`, since
2026-11-18), a source folder every Compose app compiles as its own
(`srcDir("../eu-look/kotlin")`; the desktop apps that take ui-core as a jar
get it with ui-core). It needs only Compose, Material 3 and Material's core
icons. Before, five apps copied three files out of ui-core at build time
and eusafe, eusync and eumessages kept the colour values by hand.

Each theme still decides its own ROLES — eusafe outlines text fields in a
visible `#5A4E44` and tints "selected" with the accent, where the family
theme uses the subtle divider colour. Bringing those in line is a design
call, not a copy to remove.

## 1. Colour roles

| Role | Dark | Light | Used for |
|---|---|---|---|
| background | `#14110E` | `#F5EFE6` | the page |
| surface | `#1C1815` | `#EDE5D8` | bars, sheets |
| surfaceVariant / surfaceContainer | `#262119` | `#E6DCCB` | cards, chips, menus |
| surfaceContainerHigh | `#2E2820` | `#EBE3D5` | dialogs |
| outline | `#332C26` | `#8A7D6E` | dividers, borders |
| onSurface | `#E4DACD` | `#1A130A` | text |
| onSurfaceVariant | `#9A8878` | `#5E544A` | secondary text, resting icons |
| **primary (the accent)** | **`#D4860A`** amber | `#8A5500` | everything interactive: chosen chip, switch, text button, focus, main button, unread badge |
| error | `#CF4A35` | `#CF4A35` | destructive actions, failures — nothing else |

- The accent is ONE flat colour. Where an app lets the person pick a theme
  colour, that colour takes the accent's place; nothing else changes.
- Logo orange `#FD5F3A` → logo amber `#FBB82E` is the **mark's** gradient:
  launcher icons, the mark drawn in an app. Never a button, badge, chip,
  border or selection.
- Red is spent only on: the trash icon, the word on a destructive button,
  an error message.
- Never pure black, never blue-grey: every Material surface role is set
  (menus, dialogs and sheets otherwise fall back to Material's cold greys).
- **A switch that is off has to be seen** (2026-11-17). Material draws an
  off switch's thumb and border in `outline`, which in the dark palette is
  the divider colour: 1.3:1 on a surface, all but invisible. Every switch
  in the family is therefore `EuSwitch` (`euSwitchColors()` in
  `EuFamilyParts.kt`; eusafe's twin is `LockSwitch`), never a bare Material
  `Switch`:

  | Part | Role | Dark | Light |
  |---|---|---|---|
  | on: track / thumb | `primary` / `onPrimary` (Material's own) | amber | amber |
  | off: thumb and border | `onSurfaceVariant` | `#9A8878` | `#5E544A` |
  | off: track | `surfaceContainerHighest` | `#2E2820` | `#E6DCCB` |

  Off thumb on its track: 4.3:1 dark, 5.4:1 light; off border on the
  surface: 5.2:1 dark, 5.9:1 light (the floor is 3:1;
  `SwitchContrastTest` holds it). `outline` itself stays the quiet colour
  it was — text-field, chip and segment borders read it too — and dividers
  use `outlineVariant`. A disabled switch keeps Material's fading.

## 2. Type and shape

Type scale (Material names): titleLarge 22/28 W500 · titleMedium 16/24 W500 ·
bodyLarge 16/24 · bodyMedium 14/20 · labelLarge 14/20 W500 · labelSmall
11/16 W500. The platform's font; no custom family.

Corners: five steps (4 · 8 · 12 · 20 · 28 dp), square, and the pill. Which
thing takes which, the names they have in code (`EuShapes`) and the check
that holds every app to them are §21.

Page gutter: 16 dp.

## 3. The no-wrap rule

A label on a button, chip, tab or pill is **one line**: `maxLines = 1`,
`softWrap = false`, ellipsis (`EuLabel`; in CSS `white-space: nowrap`). A
word is never broken in half and a label never takes a second line. When a
label does not fit: shorten it, use the icon, or let the row scroll
sideways (chip rows) or wrap whole buttons (action rows). Titles in a bar
are one line with an ellipsis too.

- Labels are sentence case ("Manage tags", "Save changes", "New metric"),
  never Title Case. (Metric type names such as "Text Entry" are written into
  the record's history and stay as they are.)
- The thing on the home grid is a **tile** — a metric's, an app's, a
  drawer's, a door's alike. "Panel" is not used in UI text (it remains in
  code names and stored fields).
- A hint does not live inside a label: "More: label, colours, tags…" is the
  longest a label gets; what a button will do goes in a muted line under it.
- A two-tap confirm keeps a one-line label ("Tap again to leave"); what the
  second tap does is a hint under the button, never inside it.
- In a bubble that holds two actions (eumeter's entry chip: name · Edit |
  Undo) the name gives way with an ellipsis; the action words never shrink.

## 4. Icons

Material **Outlined**, 24 dp inside a 48 dp `IconButton`, tinted
`onSurface` in a bar and `onSurfaceVariant` for quiet tools; `primary`
while a toggle is on. Small inline icons (in a button, beside text) are
18 dp with a 6 dp gap. Every icon-only control carries a
`contentDescription`. An icon replaces the word wherever the meaning is
unambiguous; text glyphs (`←`, `✕`, `⚙`, `↑`) are never used as icons.

One icon per meaning:

| Meaning | Icon (`Icons.Outlined.…`) | Note |
|---|---|---|
| Back | `AutoMirrored.ArrowBack` | first thing in a bar: the way you came |
| Up to the parent | `EuIcons.Up` (Material's `ArrowUpward`) | a folder's bar in a file browser, where the arrow leads to the folder above; at a folder's top, where it leaves, it is Back again |
| Close / dismiss / cancel a mode | `Close` | |
| Add / new | `Add` | |
| Edit | `Edit` (pencil) | editing an existing thing, not creating |
| Delete | `Delete` (trash) | **always `error` tint** (`EuDeleteIcon`) |
| Done / confirm | `Check` | |
| Search / find | `Search` | |
| Settings | `Settings` (gear) | |
| More | `MoreVert` | the one overflow |
| Copy | `ContentCopy` | |
| Cut | `ContentCut` | |
| Share | `Share` | |
| Open in another app / elsewhere | `AutoMirrored.OpenInNew` | |
| Undo / redo | `AutoMirrored.Undo` / `Redo` | |
| Archive | `Archive` | `Unarchive` to bring back |
| Select all | `SelectAll` | in a selection bar |
| Mark read / unread | `MarkChatRead` / `MarkChatUnread` | a conversation (eumessages' selection bar) |
| Mark all read | `DoneAll` | a list's top bar: everything the list shows |
| Folder | `Folder` | `FolderOpen` for "choose a folder" |
| History | `History` | |
| Lock | `Lock` | |
| Sync | `Sync` | |
| Info | `Info` | |
| Tune / options | `Tune` | |
| Colour | `Palette` | |
| Time / later | `Schedule` | `Alarm` for a ringing alarm |
| Notifications | `Notifications` / `NotificationsOff` | |
| Keep / bookmark | `Bookmark` (`BookmarkBorder` when not kept) | |
| Star | `Star` (`StarOutline` when not) | |
| Tags | `Sell` | |
| List / grid view | `EuIcons.ListView` / `EuIcons.GridView` (Material's `AutoMirrored.ViewList` / `GridView`) | never the words "List" / "Grid" (§12) |
| Log: Browse | `EuIcons.Browse` (Material's outlined `Category`) | eumeter's log view of what kinds of data there are; candidates in `docs/icons/log-view-candidates.png` (B1 wired) |
| Log: Timeline | `EuIcons.Timeline` (drawn: a spine of rings, an entry beside each) | the log's view in time order, and the metric data page's way into it; candidates as above (T1 wired) |
| Sort direction | `EuIcons.Ascending` / `EuIcons.Descending` (Material's `ArrowUpward` / `ArrowDownward`) | beside the key's word, never `▲ ▼ ↑ ↓` typed in a label (§12) |
| Resize | `OpenInFull` | |
| Drag | `DragHandle` | |
| Expand / collapse, previous / next | `KeyboardArrowDown` / `KeyboardArrowUp` | a fold shows Down while closed, Up while open — in lists and trees alike |
| Previous / next page, sideways | `AutoMirrored.KeyboardArrowLeft` / `KeyboardArrowRight` | month, home page, a drawer tile's pager |
| Back to the front | `FirstPage` | a drawer tile showing an entry: back to its summary page, or its first entry. Drawn 14 dp in an 18 dp disc, muted, bottom corner; only on a tile at least 2×2 in home-grid cells — the unit of the resize handle (`DrawerFront`); a tile one column wide or one row high takes a double tap instead, as does a 2×2 drawn smaller than 56 dp a side |
| A row that leads somewhere | `AutoMirrored.ArrowForwardIos` | at the row's end, `onSurfaceVariant` |
| Send | `AutoMirrored.Send` | |
| Play / pause | `Filled.PlayArrow` / `Filled.Pause` | the one filled pair |
| My location (eumaps) | `MyLocation` | |

`EuIcons` names the ones every app needs (they are in Material's core set,
plus the ones drawn in `EuGlyphs`: Up, Down, Drag, OpenWith, Into, the
list and grid views, and the log's Browse and Timeline); apps with the extended icon library use the
table for the rest. On the web the same Outlined paths are inline SVG
(`icon()` in `eumaps/web/src/ui.js`).

## 5. Top bar (`EuTopBar`)

- A plain row on the page's own background: no coloured band, no elevation.
- 48 dp high (the icon button's height). Back arrow at the start edge;
  without one the title starts at the 16 dp gutter.
- Title in titleLarge, one line. A quiet second line (bodySmall,
  `onSurfaceVariant`, one line) is allowed under it: `sub = "…"`.
- **Every page's bar is `EuTopBar`; none is drawn by hand** (A2,
  2026-12-21: eumeter's pages on the phone and its two on the computer,
  eufiles' home, folder, record, archive and linked folder, eumessages'
  home on the computer). What a bar needs beyond arrow, title and actions
  is a parameter of the shared one, all optional, none changing a bar that
  does not name it:
  - `sub` — the line under the title (a count, a motto, what the page is);
    `subLines = 2` only where its end must not be cut (a metric's goal);
  - `titleLines = 2` — only for a title that is a sentence (a figure's
    name on "the entries behind it");
  - `onForward` — Forward beside Back (a folder's history), shown when
    there is somewhere forward to go;
  - `up = true` — the arrow leads to the folder above: the Up glyph,
    "Up to the folder above";
  - `lead = { … }` — icon buttons at the very edge before the arrow (the
    places drawer's door; eufiles' Back and Forward as a dimmed pair on a
    computer's home);
  - `start = { … }` — the app's mark (28 dp) before the name on a home;
  - `onTitle` — a title that opens something (a calendar's month);
  - `divider = false` — only where something of the bar's own follows
    before the rule (tabs, crumbs, a search field), which then draws it.
- Order in a bar: `[back] [name] … [this page's actions] [search] [gear,
  last]`. Text buttons (Save, Done, "Past entry") are this page's actions
  and come before search.
- Actions at the end are icon buttons, 4 dp from the edge; rarely used ones
  go behind one `MoreVert`.
- A `HorizontalDivider` under the bar.
- A selection bar is the same row on `secondaryContainer` with `Close` at
  the start: `EuSelectionBar` ("3 selected", a quiet second line where
  there is one, icon actions, rarely used ones behind `MoreVert`). The way
  in is a long press on a row (on the desktop Ctrl+click too); then a tap
  picks or unpicks; Close or Back (Escape) leaves.
- A page that is one padded column with the bar as its first row gives
  the bar `Modifier.euBarBleed(16.dp, 16.dp)` (the gutter, twice), so the
  arrow is at the edge, the last action 4 dp from the other, and the rule
  reaches both. (`euBarBleed()` alone was for a row drawn by hand.)
- On the desktop, a page inside a tab has no bar of its own; where it needs
  a way back it is a `TextButton` with the back arrow and the name of the
  place ("Surveys", "Metrics").

## 6. Menus

Material `DropdownMenu` on `surfaceContainer`. Items are text only
(bodyLarge), one line, no leading icons. Plain actions first; the rest
behind one "More…". Groups are separated by a `HorizontalDivider`. A
destructive item is last, after a divider, its text in `error`, and ends in
"…" when it asks first. Order by meaning or use, never alphabetically.

### The gear (`EuGearMenu`)

Every app's home has the gear (`Settings`) as the LAST action at the top
right. A tap drops down a menu of the few settings worth changing without
leaving the page, and its last item, under a divider, is always **"Open
settings"** — the page with full control. Quick items are written in the
menu's scope: `Switch(label, checked) { … }` flips in place and leaves
the menu open; `Choice(label, options, selected) { … }` shows the chosen
one in the accent and unfolds the others on a tap (with two it just flips);
`Action(label) { … }` does it and closes; `Divider()` between groups. A
quick item is always a setting that also lives on the settings page, never
one that exists only in the menu. Three to six items, ordered by use.

eumeter's home (phone and desktop) draws its own gear button — 34 dp in a
tight row on the phone; in the window's strip on the desktop — so it calls
`EuGearMenuItems` inside its own `DropdownMenu`: the same scope, divider and
"Open settings". Its quick settings lead (phone: "Dark theme", "Sync
button" Quick sync / Full check, "Arrange tiles" — the one act among
them, because edit mode has no other named door; desktop: "Sync button");
the ways in that Jim put behind that gear (manage pages, the log, recent
notes, the shelves, layout import, "Open eusync") follow under a divider.
Anything that names eusync shows only where eusync is installed. euhome is
one page — the page IS its settings — and has no gear.

```kotlin
EuTopBar("eufiles", onBack = null) {
    EuGearMenu(onOpenSettings = { go(Settings) }) {
        Switch("Show hidden files", hidden) { setHidden(it) }
        Choice("View", listOf("List", "Grid"), if (grid) 1 else 0) { setGrid(it == 1) }
    }
}
```

## 7. Dialogs (`EuConfirm`)

Material `AlertDialog` on `surfaceContainerHigh`. Title is the question
("Delete “name”?"); text says what happens and what does not. The action is
the confirm button (right), Cancel the dismiss button (left of it); both
`TextButton`. A destructive action's word is in `error`. Long content
scrolls inside the dialog; shown text is selectable.

**A box with a field in it is `EuFieldBox`** (`EuFieldBox.kt`, 2026-12-27), never an
`AlertDialog`. A phone on its side with its keyboard up leaves some 122 dp, an
`AlertDialog` with a field takes 190, and Android lets it run on under the
keyboard with its buttons (seen in eubooks' note on the emulator). `EuFieldBox`
is drawn as the material box where there is room; under 320 dp it is the field
with its buttons beside it, never higher than what is left, and the rest
scrolls. The field stays the same field, so the keyboard stays up. A computer's
test window squeezes an `AlertDialog` and hides the fault: a drawn test says
what the keyboard covers with `LocalEuCovered` and measures the box against
what is left (eubooks-desktop `LowBoxTest`). First used by eubooks.

**Every app takes it, since 2026-12-30** (the shared screens, eumeter on the phone and the computer, eutime, eusync,
eumessages, eucalendar, eumusic, eustudio, euview, euhome, eufiles, eureferences): a name, a note, a page to go to, a chooser
with its search field, an editor of several fields. What was learnt carrying it there, and holds for the next box:

- **Where there is room it is the material box to the dot**: as wide as what is in it (a field that asks for no width
  keeps its 280 dp and the box does not grow to 560), its buttons on two lines when they do not fit on one, the main act on top. eumeter's
  `LowBoxTest` (desktop) draws the same content in both boxes and compares where every word stands.
- **It scrolls what is in it, so nothing in it scrolls without a height of its own.** A column that scrolled the whole
  text of the old box lost its scroll (`Column(Modifier.verticalScroll(…))` became `Column`); a list under a search
  field keeps its own (`heightIn(max = …)` and its scroll, or a lazy list with a height), so the search stays in sight.
- **Its name is a plain string**, drawn as the box's headline; a computer's small editor says `titleStyle`.
- **It leaves a mark of no size where it is called** (it reads the window's height there). In a row or a column that
  spaces what stands in it, call it beside that row or inside a box of it (eumeter's organise sheet).
- **A drawn test**: eu-look `LowBox` (`eu-look/test/kotlin`, a test source folder of each computer module) draws one box
  on a phone on its side, 914 by 411 with 122 dp left, types into it, measures it and presses its button. One
  `LowBoxTest` per module that has a stage: eumeter (desktop), eutime, eucalendar, eustudio, eumessages, euview, eusync,
  eufiles, eureferences. Each fails with `AlertDialog` put back. A box that opened ready to type in still does: these
  tests type with nothing pressed where the old box took the keys.
- **The look check holds it** (§21, kind `field`): an `AlertDialog(` with a text field written inside it is a finding.
  What waits for its holder is named at every run (`FIELD_WAITS`): eusafe-ui's two, eubrowser's one (its layer),
  eu-widget-kit's hex box (the kit has no eu-look). The rule reads what is written inside the box; a field the box
  only reaches through a part it calls is not seen by it.

A dialog that is a small editor (not a question) has its main act — "Save",
"Done" — as a `FilledTonalButton`; one whose confirm is a weighty commit
(§10) has it as a filled `Button`. An ask with one field (a name, a hex
colour: "Rename", "New folder") is a question, not an editor: both buttons
stay `TextButton`. Throwing away something that cannot be
got back and took time to make (a room session, a recording) is a hold, not
a tap: `HoldToDiscardDialog`, on the phone and the desktop alike; its one
ordinary button is the safe one ("Keep …"), tonal.

System dialogs, tray menus and a desktop's own choosers (zenity/kdialog in
eubrowser) stay the system's: never themed.

## 8. Settings

- Bar "Settings", then one scrolling column in the 16 dp gutter.
- Section (`EuSection`): name in titleMedium, what it is in bodySmall
  `onSurfaceVariant` under it. 16–24 dp between sections.
- Switch row (`EuSwitchRow`): label (bodyMedium; bodySmall note under it)
  at the start, `EuSwitch` at the end; the whole row flips it. A switch
  anywhere else (a form row, a menu item, a dialog) is `EuSwitch` too (§1).
- Row that opens a page (`EuNavRow`): bodyMedium label, 12 dp vertical
  padding, `ArrowForwardIos` at the end.
- One-of-several: a row of `FilterChip`s that scrolls sideways.
- A plain action that changes the setting in place (reset, pick a value,
  test): a `TextButton` aligned with the text (no content padding), label
  one line. A section's act that leaves the page or starts work (opens a
  picker, another app, an import, a sync) is a button, weighed by §10.
- A destructive action is last, in `error`, with the trash icon.
- **Long settings are organised** (`EuSettingsPages`, eu-look
  `EuSettings.kt`; eumessages on the phone is the first user, 2026-11-23):
  the first page is a few named groups (a small icon, the name, one quiet
  line of what is inside) under a search field that reads every setting
  and opens its group's page at it; each group's page is the column
  described above. Groups are in the app's own order, never A to Z;
  moving into a group removes and renames nothing. How an app adopts it
  is written at the top of that file.
  **eusafe and euhome** follow since 2026-12-07 (F4; compiled and
  unit-tested, not run on a device). eusafe: docs/EUSAFE.md, "Settings".
  euhome's one page (`MainActivity`, `HomePages`) keeps "Running now" and
  the status rows on the first page, above the groups; a status row, or a
  link from eumeter, opens the group's page at its section. Its groups, in
  order: eumeter's home screen (screen lock, power menu and shade;
  quick-settings switches; other apps' widgets), Notifications and phone
  use (dots and the bell; phone use), Blocking apps (App blocking, with
  what runs now above it; Let people through a block), Hiding the clock,
  Turn everything off, Appearance. Two sentences in "Let people through a
  block" said "above" for notification access; they now name its group.
  euhome's desktop has no settings screen.
- List section head (in lists and browsers, not settings): labelMedium
  SemiBold `onSurfaceVariant` over a hairline.

## 9. Buttons and chips

- Main action on a page: `FilledTonalButton` (optionally an 18 dp icon,
  6 dp gap, then the label). When it is a filled `Button` instead: §10.
- Secondary and dialog actions: `TextButton`.
- Toggles and choices: `FilterChip` / a pill, the chosen one in the accent
  (tinted fill, accent border). Chip rows scroll sideways.
- An icon-only action: `IconButton`.

## 10. Button weight

How heavy a button looks says how much the press deserves a thought.
Tonal almost everywhere; filled is rare and means "stop and mean it"
(Jim, 2026-11-17).

| Weight | Composable | For |
|---|---|---|
| **Tonal** | `FilledTonalButton` | The default. The main act of a page, sheet, small-editor dialog or settings section: Save, Done, Submit, Add, New …, Start, Open …, Choose …, Sync. One item or one sitting is touched, and it can be put right by editing or deleting that one thing. |
| **Filled** | `Button` (accent) | A weighty commit only — see the test. |
| **Text** | `TextButton` | The way out (Cancel, Back, Not now, Later, Close, Skip); both buttons of an ordinary question (§7); the lesser act beside a tonal or filled one; an in-place settings action (§8). |
| **Destructive** | `TextButton` in `error` / `EuDeleteIcon` / `HoldToDiscardDialog` | Anything that loses data (§6–8). Never a tonal or filled button. |
| **Outlined** | `OutlinedButton` | Two things only: a **value field** — its label is the current value and a tap opens the picker (a date, a time); and the lesser controls of a **running timer** (below). Never an action's weight anywhere else. |

`ElevatedButton` is not used.

**The test — three questions, in this order; the first yes decides.**

1. **Is data lost?** (delete, discard, remove with its contents, overwrite
   with no copy kept) → destructive treatment. This wins over everything
   below: a weighty AND destructive act is destructive, never amber.
2. **Is it a weighty commit?** All of (a) and one of (b):
   - (a) it is the **last press inside the app** before the work runs. A
     button that opens a page, a form, a preview or an ask is not the
     commit — the confirm that follows is. A system file or folder picker
     does not count as a further step: if picking is all that is left, the
     button that opens the picker is the commit.
   - (b) the work **moves, imports, replaces, merges or repaints many
     things at once** — a whole record, folder, vault, room, or a batch
     chosen in one go; or it **joins this record with other people's**
     (join a shared room, link a shared room's folder); or it is the
     **confirm of a warning** the person was just shown ("…: I
     understand"); or it is the **confirm of "this leaves your computer"**:
     the notice just shown says what is sent and to which service, and
     this press sends it (Jim, 2026-12-22, for the whole family).

   → filled.
3. **Otherwise** → tonal if it is the main act of its page, dialog or
   section; text if it is the way out or the lesser act beside the main
   one.

**What does not make a button filled.** Being the only button, being
first-run, being important to us, or needing set-up ("Open eusync…").
Pointing the app at a folder (nothing is moved; choosing again undoes it).
A sync, however much it carries: syncing is everyday. Sharing a room (it
offers; nothing of anyone else's arrives until they join).

**Limits.**

- At most ONE filled button on a screen or dialog. If two acts both pass
  question 2, each gets its own ask, and the opener of each is tonal.
- Filled is never in a list row and never repeated per item. A row's own
  act may be tonal (one per row) or a `TextButton`.
- One main button per group. The lesser act beside it is a `TextButton`.
  Two true equals, neither the default (Quick sync / Full check; Join a
  room / Share a room; Google Drive / My own server), are both tonal.
- A filled button's colours are the accent's. The one other colour allowed
  is a room's own colour on an act that paints with it ("Repaint now").

**A live alarm or timer is its own case.**

- **While it rings, nothing is a button** (Jim, 2026-11-17, after a
  half-asleep stray tap ended his alarm). The alarm screen has one piece
  — the bell in a filled accent disc, 72 dp or more, resting in a drawn
  seat — and one **hole** per choice that the piece visibly fits: "Off"
  in `error` (ring, tint and word; the one place the stopping control may
  be red), each "Snooze 10 min" in outline. Every hole is named in words
  and by its icon, stands at least 120 dp from the seat, and Off is never
  among the snoozes (upright: snoozes above the seat, Off below; on its
  side: snoozes top left, Off alone top right). A choice is the bell
  **let go inside a hole**; the hole lights while the bell is over it.
  Let go anywhere else, the bell glides back and the alarm rings on. A
  tap — on the bell, a hole, or nothing — does nothing to the alarm.
  Back and the volume keys do nothing either, and the screen stays until
  a choice is made. The hint ("Drag the bell onto Off or Snooze", a
  ghost of the bell travelling to each hole, arrows) is quiet until a
  tap, a drop outside a hole, Back, or six seconds without a drag; never
  a dialog. With a screen reader or a switch the choices are the bell's
  accessibility actions. The ring's notification has one button, which
  opens this screen. Rules and geometry: `app/…/ui/alarm/RingChoice.kt`.
- **Snoozed and silent**, the same screen keeps plain buttons: "OFF"
  filled in `error`, "Log as no response" as text.
- **While a timer only runs**, the control that stops it is a filled
  `Button` in the accent ("Stop and record"); the lesser controls beside
  it (Pause, +1 min) are `OutlinedButton` so they still read as buttons.

These are the only places a filled button means urgency rather than
weight.

**A warning about harm is not a weighty commit.** Where the ask warns
that going on may hurt the person (a look-alike page asking for a
password, an unknown sender), the SAFE answer is the main act — tonal,
worded as the act ("Don't fill") — and going on is a `TextButton`
("Fill anyway"). Filled never invites the risky press.

**In a destructive ask** both buttons are `TextButton` (§7): the safe one
plain, the destructive word in `error`. Only in `HoldToDiscardDialog`,
where the destructive act is a hold, is the safe act ("Keep …") a tonal
button.

Examples (as built in eumeter, eusync, euhome, eumessages, eusafe and the
widget kit):

| Button | Where | Class | Why |
|---|---|---|---|
| Save / Save changes / Done | editors, sheets, small-editor dialogs | tonal | one item, edit it again |
| Submit | survey; note version | tonal | one response; delete it |
| New tag / New survey / New metric… / New room… / Add question | list heads | tonal | opens a form |
| Start session | room | tonal | one sitting; stop it |
| Save & end + Pause / Resume + Discard | a room's running session (phone and desktop) | tonal + text + text in `error` | the banner's main act; the lesser act beside it; Discard opens the hold |
| Done | leaving edit mode (home bar and a room's floating button on the phone, the desktop's edit strip); a reminder's row editor and its history note | tonal | the main act of the mode or small editor — in tonal's own colours, never the accent's container (that read as filled) |
| Log / Capture / Log pulse / Save entry | desktop capture | tonal | one row |
| Next / Begin | first-run pages | tonal | paging |
| Choose a folder / Use it / Choose folder | first run (phone, desktop) | tonal | points the app at a folder; nothing moves |
| Open eusync / Open eusync… / Get eusync | settings | tonal | opens another app |
| Quick sync now + Full check now | settings; eusync | tonal, both | equals; a sync is everyday |
| Sync all rooms / Join a room / Share a room | eusync home | tonal | a sync; openers of a flow |
| Import a folder of notes… / Import from Habits… / Import voice notes… | phone settings | tonal | each opens a preview; the preview's "Import" commits |
| Import | the vault, Habits and voice-note previews | **filled** | a batch into the record |
| Import a folder of notes… | desktop settings | **filled** | no preview there: the folder picker is all that is left |
| Import (a pasted survey) / Copy to mine | surveys | tonal | one survey |
| Move record to this phone… | phone settings | **filled** | the whole record; only the folder picker follows |
| Move it: I understand | adding a metric to a room | **filled** | confirm of a warning |
| Repaint now: every metric in this room | room settings, second tap | **filled** (room colour) | every metric at once |
| Join | eusync's join dialog | **filled** | joins the record with other people's |
| Link a shared room folder… | desktop rooms | **filled** | the same join; only the picker follows |
| Pick what to keep | note conflict | tonal | opens the picker; the default answer |
| Keep session / Keep recording / Keep it | hold-to-discard | tonal | the safe act; the discard is the hold |
| Keep + Delete | "Delete “survey”?" | text + text in `error` | an ordinary destructive ask |
| Discard this observation / Delete … | sheets, menus, settings | destructive | data is lost; "Discard this observation" (`EntryEditSheet`) and the desktop row editor's "Delete" ask first (§7: Keep + Discard / Delete in `error`) |
| Cancel / Back / Later / Skip / Close | everywhere | text | the way out |
| Move to… + Add to… | organise sheet | tonal + text | main and lesser of a pair |
| Change folder + Refresh now | desktop settings | text + tonal | lesser and main of a pair |
| a date / a time | backfill, survey answers | outlined | value field |
| Put on home / Put 3 on home | app drawer, apps picked | tonal | adds tiles; each comes off again |
| Done | a widget's colours page | tonal | one widget; open it again |
| Import / Use it | "Import layout from …?", "Use …'s arrangement?" | **filled** | repaints a whole arrangement in one press; an arrangement is not recorded data, so it is not question 1 |
| Restore this version / Make this the current version / Restore (a row) | note versions, eusafe history, shelves | text (tonal for eusafe's deleted entry) | one item; the version it replaces is kept |
| Set it up (recommended) / Pick again / Try again | the record-move asks | **filled** | the same commit as "Move record to this phone…": only the folder picker follows |
| Start the move (recommended) / Continue / Open browser and sign in | eusync's asks | text | opens eumeter, a folder picker that only points, a browser |
| Start carrying / Use this server | eusync's own-server form (phone, desktop) | **filled** | the last press before the whole record meets what that folder holds; its opener "My own server" stays tonal |
| Set up / Share this room | eusync's host-a-room form, share ask | text | sharing only offers |
| Ask Crossref / Ask Open Library (the service's own name) | eureferences' "Check online" notice | **filled** | the confirm of "this leaves your computer": the notice above it lists what is sent and where, and nothing has gone until this press. The same weight for any family app's confirm of that notice; the button that only opens the notice stays tonal |
| Join a room from a folder (no eusync)… | phone rooms | **filled** | the phone's "Link a shared room folder…" |
| Bring in 12 | desktop's bookmark folders ask; eusafe's import preview | **filled** | a batch chosen in one go |
| Import | eumessages' chat-export page | **filled** | a batch of messages |
| Choose Signal's main.jsonl | eumessages settings | **filled** | no preview: the file picker is all that is left before a whole history comes in |
| Send in your mail app / Allow notification access / Choose who goes here | eumessages | tonal | opens another app, a system page, a picker |
| Show my 24 words / I've written them down / Check | eusafe first run, right after the passphrase (2026-12-20) | tonal | paging; the warning on the page is not about the press |
| Choose a folder | eusafe first run; Recovery with no folder yet | tonal | first run does not make it filled; points the vault at a folder |
| Keep it here for now | eusafe "Only on this phone?" | **filled** | confirm of a warning |
| Move to another folder | eusafe Recovery | **filled** | the whole vault is copied; only the folder picker follows |
| Recover | eusafe's recover page; its "One slip found" ask | **filled** (one each) | brings a whole vault onto this device |
| Don't fill + Fill anyway | eusafe "Fill it here?" (a login saved for another site) | tonal + text | a warning about harm: the safe answer leads (below) |
| Unlock / Open / Turn on / Turn off / Use fingerprint / Save | eusafe | tonal | the main act of its page; one setting, one entry |
| Remove | eusafe "Remove from this phone?" | text in `error` | this device's vault goes: destructive, never amber |
| Allow + Don't allow | eusafe's browser pairing ask | text + text | an ordinary question |
| Off + Snooze 10 min | ringing alarm or timer (the alarm screen) | **drag targets**, not buttons: Off's hole in `error`, snoozes in outline | the live alarm case: a choice is the bell let go in a hole |
| Open to turn off or snooze | a ringing alarm's notification | notification action | opens the alarm screen; nothing on the notification ends a sounding alarm |
| OFF + Log as no response | the alarm screen, snoozed and silent | filled in `error` + text | nothing is sounding |
| Stop and record + Pause, +1 min | running timer | filled + outlined | the live timer case |
| Open a file / Open with… (no viewer) / Try again | euview's empty page; a file with no viewer; euweather with no forecast | tonal | the one act of the page |
| Save (+ Cancel / Done) | the text and .docx editors; euweather's condition editor and "name this spot" | tonal + text | one file, one item |
| Paste here / Move here / Copy here | eufiles' clipboard strip and its place chooser | tonal | everyday in a file manager, and the Undo bar takes it back |
| Extract all / Back up now / Link a folder / Allow access to all files | eufiles | tonal | the main act of its page, sheet or section; a backup run is a sync |
| Open + Extract… / Save a copy… | a row's menu inside an archive (eufiles; euview) | menu items (§6) | a tap on the row opens the entry; taking it out is the menu |
| Connect eumeter's folder + Choose another folder… | eufiles settings | tonal + text (text once connected: "… again", "Change") | points eufiles at a folder; main and lesser |
| Back up | eufiles "Back up 2 GB?" | **filled** | the last press before a whole folder is copied into the eumeter folder |
| Back them up + Skip this time | eufiles "Lots changed in …" | **filled** + text | a batch of files at once, after the warning |
| Rename / Create / Save (a folder's name) / OK (a hex) | one-field asks | text | a question (§7) |
| Put back + Delete forever; Empty; Clear | eufiles trash, backup shelf | text + text in `error` | an ordinary destructive ask |
| New condition / Add “Weather now” + Add “Weather graph” / Get it (one large request) / Find the nearest station | euweather settings folds | tonal (the two widgets are equals) | opens a form, the launcher's sheet, or starts a fetch (§8) |
| Take my forecast from … / Search / Arrange / Back to today | euweather | text | an in-place setting; the lesser act beside a field |
| Use my location / Show places matching any / Teach eumaps this word / Ask Claude what it means | eumaps empty states, settings | tonal (`.btn.tonal`) | the one act of that state or section |
| Google Maps + Share, More | eumaps place card | tonal + text (`.btn.text`) | main and lesser; the hand-offs under "More" are text too |
| Clear cached map data / Retry / Refresh | eumaps settings | text | in-place settings actions (map tiles are fetched again: not data loss) |
| Submit + Cancel | desktop's "Submit" ask (`ConfirmDialog`) | text + text | an ordinary question; `destructive = true` only for "Delete “survey”?" |

## 11. What still differs from this page

Brought into line on 2026-11-17, in every app of the family: trash tint,
destructive words, the back arrow's place (and the up arrow where the bar
leads to the parent folder), title case and lowercase page titles, one
icon variant per meaning (Undo, OpenInNew, PlayArrow, folds), settings rows
(`EuNavRow`, `EuSwitchRow`), one-line labels on every button, chip, tab and
menu item, text glyphs used as icons (`←`, `✕`, `⚙`, `▾`, `‹ ›`, `+`, a
row's `›`), button weight (§10) on every `Button`, `FilledTonalButton`,
`OutlinedButton` and weighty `TextButton` confirm, the gear on every home
(§6), and desktop's `ConfirmDialog` (red only with `destructive = true`).

What is still open, each with its reason:

- **eumessages-desktop is not weighed** (§10) and has not been checked
  against this page since its sending work began: it was being rebuilt
  while the rest was done, and is left to that work.
- **eumeter's gear holds more than three to six items.** The quick
  settings and "Open settings" are as §6 says, but the ways in that Jim
  placed behind that gear one by one (manage pages, the log, recent notes,
  "No tile here", "Removed tiles", "Import a layout…", "Open eusync")
  are still in the same menu, under a divider. Moving them is his call.
  "View home as a list" became the gear's `View(label = "Home")` item on
  2026-11-20; it is still not on the settings page, where a quick item
  must also be.
- **eumeter's menus are labelLarge, not bodyLarge** (§6): Material's
  default, the same in every eumeter menu on the phone and the desktop.
  The family's shared menus are bodyLarge. Changing eumeter's is one
  decision for all of its menus (the desktop's would grow), not made here.
- **Marks inside content stay text**: a tile's or home-screen widget's
  face ("room ▸", "drawer ▸", "note ▸"), an annotation's `✎` in a row,
  and `›` between the parts of a path ("Work › Invoices"). They are part
  of what is read, not controls; a widget's face is drawn as text by the
  launcher.
- **eusafe first run**: "Choose a folder" is tonal and the main act, "Not
  now, keep it on this phone" is the text button beside it, and "Keep it
  here for now" in the "Only on this phone?" warning is filled (confirm of
  a warning). Built on the sensible reading of §10; Jim has not said.
- **Metric type names** ("Text Entry") stay Title Case: they are written
  into the record's history (§3).

**Grids, swept 2026-11-20** (§13). Checked, phone and desktop: eumeter
(`app/`, `desktop/`, `ui-core/`), eufiles + eufiles-desktop (ui-core
`filesmanager/`), eumessages + eumessages-desktop, euhome, euweather,
eusafe (+ `eusafe-ui`, `eusafe-desktop`), eutime + eutime-desktop,
eumaps/android, euview, eusync + eusync-desktop, `eu-widget-kit`. Searched
for tile layouts, lazy grids, pagers, page dots, edit modes and arrangers.

- **Now on the shared code:** eufiles' folder grid (phone and desktop) is
  `PagedTileGrid` — `PanelGridLayout` pages (its new lazy mode, `rowWindow`,
  for big folders) under `PageIndicatorDots`, `EditTileGrid` to arrange,
  pages carried by a held drag at the edge (`FolderLayout.Cell.page`), the
  undo chip while arranging; its own band-by-band lazy layout is gone.
  eumessages' people grid is the same `PagedTileGrid`: pages (`grid.gpage`,
  database v10), the undo chip after a move, resize or page carry, and
  eumeter's edit-mode header — the bar's buttons give way to one icon (+,
  who goes on the grid; eumeter's is Organise) and eumeter's tonal Done
  (`EditDoneButton`, now also eumeter's phone header's and eufiles'). Its
  own hint row and ✓ icon in the grid are gone. eumeter phone's private
  page dots are ui-core's `PageIndicatorDots(compact = true)` (the same
  pixels).
- **Not tile grids, left:** euweather's place pager and its page marks (map,
  here, a dot a place, the add page's plus — marks with meanings, not
  page dots); euview's PDF page thumbnails and eumessages' "Found" pictures
  (galleries of content); eumeter's app chooser, icon picker, a drawer
  tile's inner pager and the tutorial; chip rows (`FlowRow`) in eutime,
  eusync and the widget kit. euhome, eusafe, eumaps/android and
  eumessages-desktop draw no grid of tiles.
- **Brought into line, 2026-11-20 (second pass):**
  - eumeter desktop's edit mode says Done **in the header**, as the phone
    does: the window's strip (`App.kt`) shows ui-core's `EditDoneButton`
    while Home is arranging (`LayoutGridScreen.onEditModeChange` /
    `editDoneTick`). The floating banner at the bottom
    (`HomeEditGrid.EditGridBanner`, with its hint line) is gone.
  - eumeter desktop has **the undo chip**: ui-core's `GridUndoState` +
    `UndoChip`, and the pick bar's undo (`EditPickBar.undoLabel`), as the
    phone and `PagedTileGrid` draw them. Every move, bump, corner resize,
    pick-bar size and page carry goes through `PanelOps.undoable`, which
    keeps the surface as it stood (`PanelOps.spotsOf`) and puts it back
    (`restoreSpots`) — the phone's `snapshotPagesOf` / `undoLayout`. Gone
    after ten seconds or when edit mode ends, as on the phone.
  - eufiles' **record navigator has the list/grid toggle** (`EuViewToggle`,
    remembered for the whole navigator: `record.view`, else eufiles' usual
    view). The grid is `PagedTileGrid` — each row a tile, in home's order,
    four to a row as in eufiles' folders, a fold's header a full-width row
    that opens in place (`recordGridBoxes`). eufiles arranges nothing of
    eumeter's, so a hold never enters edit mode there.
  - eufiles' **readable copies** (eumeter's folder, `Virtual` `eumeter:`)
    list in **home's order** — page → row → column of each tile and door,
    as the navigator lists them (`Virtual.homeOrder` over `RecordNav.rows`)
    — by default; the shared sort button offers Home first, then Name,
    Modified, Size, Type, remembered apart from eufiles' own folders
    (`record.sort`).
- **Brought into line, 2026-11-20 (third pass, Jim: "might as well make
  those consistent"; the phone is the model):**
  - **The undo chip follows the same acts on every grid.** The phone's home
    now offers its layout undo after a move, a bump, a corner resize and a
    page carry as well as a pick-bar size (`HomeViewModel.offerLayoutUndoIfMoved`
    — only when something moved; a carry is undone with its page,
    `LayoutUndo.pages`), as eumeter desktop, eufiles and eumessages did. The
    desktop now has the phone's anchored undos too, drawn by `EditTileGrid`'s
    `undos` where the act happened: "Undo merge" under the drawer a
    centre-drop made (three seconds), "Undo remove" where a removed tile
    stood (eight; the tile back with all it held, its things off "No panel
    here", app tiles back from the archive, a deleted empty cabinet revived,
    the shelf row retired), "Undo drawer" after a cabinet-door drop's "Make
    a drawer" / "Into the drawer" (eight). `PanelOps.rowsSnapshot` /
    `restoreRows` are the phone's `undoLastMerge` / `undoDrawerDrop`;
    `RemovedPanels.quietly` keeps an undone act off the shelf.
  - **The header in edit mode.** The desktop strip's whole button row
    (history, +, bell, new note, search, sync, gear) gives way to Organise
    and Done while Home is arranging, as the phone's header does.
  - **Organise is one sheet on both.** The phone's organiser (the layer seen
    whole: every tile kind, where it is, twice, elsewhere, nowhere; Move to /
    Add to / Take off; a drawer's + focuses it) moved to ui-core
    (`com.eumeter.ui.organise`: `OrganiseModel`, `OrganiseSheet`), over
    ui-core's panel models; the phone and the desktop compile the same files.
    Each writes the moves through its own store — the phone's
    `HomeViewModel.organise*`, the desktop's `OrganiseOps`. What an app is
    is passed in: the phone's an APP tile's package (`orgPackageOf`, its
    launcher icon), the desktop's its program (`orgProgramOf`, the menu
    entry's icon). The desktop's drawer view has the phone's + ("Add to
    this drawer").
  - **No tile in the family wears a ⋮.** eumeter's tiles (phone and
    desktop) and eufiles' folder tiles open their menu with a right-click or
    by picking them and using the bar (arranging: the tile's gear); eufiles'
    record tiles already did the same, so nothing changed there. Rows in a
    list keep their ⋮ (§12).
- **Still differs, inside eumeter:**
  - **Organise's "Elsewhere" on the desktop names home and its cabinets,
    not rooms.** A room's arrangement is in the room's own folder on the
    desktop, read only when the room is entered; the phone's database holds
    every room's tiles at once and names the apps found in them. Reading
    every room folder to name an app would cost a walk of all of them each
    time the sheet opens.
  - **eumeter's home is not drawn by `PagedTileGrid`**, on either device,
    and should not be made to be: the phone's home is one pager over many
    surfaces (home, a room, a cabinet; `AnimatedContent` on the room, the
    door animation), with ONE vertical scroll shared by every page (the
    pages slide inside it; `PagedTileGrid` gives each page its own), pages
    that carry their gutters (`bleedHorizontal`), neighbours composed a
    moment after a surface switch (the leave-room freeze), the Home key,
    the list and search views in the same slot, and edit-mode drags that
    leave the grid (edge bars, a drag carried between pages with its bump
    preview, folder popups, anchored undos). The desktop's home is not a
    pager at all: `pageSwipe` over one scroll, the resizable page width
    and its gutters. `PagedTileGrid` was built from these pieces for grids
    that have none of that; swallowing them back would make it eumeter's
    home with switches, and moving eumeter onto it would change what both
    homes do. They share the parts instead — `PanelGridLayout`,
    `EditTileGrid`, `EditPickBar`, `UndoChip`, `PageIndicatorDots`,
    `EditDoneButton`, `GridEdit` — which is where the look and behaviour
    live.
- **Page dots' spacing** is the phone's (`compact`) on phones and 20 dp
  targets where a pointer clicks them (eumeter desktop, eufiles-desktop).

## 12. Lists: sort, filter, view

Jim, 2026-11-20: "when we have several places across the apps with lists
we have sort by versions of, why the f*** is it like 20 bespoke versions of
that? the whole angle is internal consistency in design" — and on eufiles'
"View: List | Grid" written out in words: "the same icons every other
source uses everywhere".

**The rule.** A control appears the same way in every app: the same icon
for the same meaning, or the same word where there is no icon — never an
icon in one app and a word in another. Lists' order and view controls come
from `eu-look/kotlin/com/eumeter/look/EuListControls.kt` and nowhere else:
**no app builds its own.**

### The parts

| Part | Looks like | Where it goes |
|---|---|---|
| `EuSortButton(sort, keys, onSort)` | a quiet text button: the key's word and the arrow ("Modified ↓"); a tap opens the keys (the chosen one in the accent, with its arrow). One key only (a list sorted by date): a tap flips it | above a list, at the start of its row |
| `EuSortHead(key, sort, onSort)` | a table's column heading: the word, and on the sorted column the accent, semibold, and the arrow | the header row of a table (the host keeps its column widths) |
| `EuSortHead(…, onClear = …)` | the same heading for a table with an order of its own: `sort` may be null (in its own order), and a tap goes by `EuSorts.cycle` — its own way, the other way, then `onClear` gives the table its own order back | euweather's `DataTable` (added 2026-11-20; without `onClear` the heading is unchanged) |
| `EuViewToggle(listView, onChange)` | ONE icon button showing the view a tap goes TO (grid glyph while you look at a list); its words `euViewToggleLabel` are the tooltip and the content description | a bar or a list's row, at the end |
| `EuViewPick(listView, onChange)` | both glyphs in one soft pill, the chosen one lit | where a view is chosen rather than flipped: a setting |
| `EuViewPick(options, selected, onSelect, tooltip)` | the same pill for any number of views, each an `EuViewOption(value, icon, label)`; the label is the content description and, where the host passes its `tooltip` (eumeter: `LabelTooltip`), the tooltip | a screen with several views that are not list/grid: eumeter's log (`ui-core/…/log/LogViewPick.kt`: Browse · Timeline · Grid) |
| `EuListBar(sort, keys, onSort, listView, onListView, actions)` | the order at the start, the screen's own actions, the view toggle at the end | the row above a list |
| `EuGearMenuScope.Sort` / `.View` | the gear's rows: "Sort by   Modified ↓" (unfolds the keys) and "View" + `EuViewPick` (any number of views: the overload that takes `options`) | an app's gear (§6) |
| `EuSortRow` / `EuViewRow` | a settings row: label (and muted about) on the left, `EuSortButton` / `EuViewPick` at the end | settings pages (§8) |

- **The pick rule** (`EuSorts.pick`), in every part: picking the key the
  list is already sorted by flips its direction; a new key starts its own
  way — `EuSortKey.startsAscending`: names and kinds A→Z, dates and sizes
  newest / largest first.
- **Direction is the arrow** (`EuIcons.Ascending` / `Descending`): never
  `▲ ▼ ↑ ↓` typed into a label, never the words "Ascending / Descending"
  or "Order" as a separate choice.
- **A view is its icon** (`EuIcons.ListView` / `GridView`), never the word.
- **Remembered per screen, on the device** (`rememberEuSort(screen, …)`,
  `rememberEuListView(screen, …)`): under `list.<screen>.sort` (`"NAME:asc"`,
  the form eumeter's cabinets already stored) and `list.<screen>.view`
  (`list` / `grid`) in the app's `EuListMemory` — two calls over the app's
  own preferences (eumeter phone: `appListMemory`, SharedPreferences
  `eu_lists`; eumeter desktop: `Prefs.listMemory`). Never the record.
  A screen that must keep an older store (eumeter's cabinet sort) passes its
  own value and `onSort` instead.
- **Filters are `FilterChip`s** in a row that scrolls sideways, labels
  through `EuLabel`, "All" first where there is one — as eumeter's log
  does. Not a control of their own here: Material's chip already is one
  look; what drifted is the apps that drew their own (eumessages' `Chip`).
- **Several views that are not list/grid** (eumeter's log: Browse ·
  Timeline · Grid) are glyphs too, in `EuViewPick(options, …)` (Jim,
  2026-11-20: "design icons i think"; "same icons everywhere yes"). The
  Browse and Timeline glyphs wired are the first choices from
  `docs/icons/log-view-candidates.png`; Jim picks.

### Inventory (2026-11-20)

What every list in the family showed before this section, and where it stands.

| App · screen | Control | Sorts / shows | Was | Now |
|---|---|---|---|---|
| eumeter phone + desktop · cabinet list (`ui-core/…/cabinet/DrawerListView.kt`) | table header (wide) / sort chips (narrow) | Name, Kind, Modified, Opened, Size | `▲ ▼` typed after the word; narrow: "Sort" + a chip per column | `EuSortHead` (wide), `EuSortButton` (narrow) |
| eumeter desktop · Cabinets page (`desktop/…/ui/CabinetsScreen.kt`) | the same table | the same | drawn sortable but a click did nothing | sorts, remembered (`list.cabinets.sort`) |
| eumeter phone · Quick notes (`app/…/log/QuickNotesScreen.kt`) | icon button `SwapVert` | newest / oldest | not remembered | `EuSortButton` ("Date ↓"), remembered (`list.quick-notes.sort`) |
| eumeter desktop · Quick notes (`desktop/…/ui/QuickNotesScreen.kt`) | the same `SwapVert` | the same | the same | the same as the phone |
| eumeter phone · cabinet header (`app/…/home/HomeScreen.kt` ~5815) | `GridView` / `ViewList` icon, the view a tap goes to | list ⇄ grid | the model | `EuViewToggle` in `LabelTooltip(euViewToggleLabel(…))` |
| eumeter desktop · cabinet bar (`desktop/…/ui/HomeScreen.kt` ~1125) | the same | the same | the model | `EuViewToggle` (hand cursor), the same tooltip |
| eumeter phone + desktop · gear "View home as a list / grid" | a menu action in words | home as list ⇄ grid | words | the gear's `View(label = "Home")` item, among the quick settings (2026-11-20) |
| eumeter phone + desktop · tile settings, a drawer's front page | `FilterChip`s "List" / "Icons" | names, or tiny versions of what is inside | **words for the view** | `EuViewRow(label = "Front page")` (the grid glyph for the tiny versions) |
| eumeter phone + desktop · metric data page | text button "Timeline" | opens the log's Timeline on this metric | a word | `EuIcons.Timeline` icon button, the word in its tooltip |
| eumeter phone · edit mode "Arrange A–Z" (`SortByAlpha`) | icon | arranges a page's tiles once | an act, not a sort | unchanged |
| eumeter phone + desktop · Log | `FilterChip`s Browse / Timeline / Grid; kind, metric, date filters as chips | views; filters | words | the views: `LogViewPick` (glyphs, tooltips), both apps; the filters stay chips |
| eumeter · Metric data, Period reports, Standing note history | `FilterChip`s (grouping, aggregate, "Final states / All edits", report shapes) | filters, not order | chips | unchanged: already the family's filters |
| eufiles + eufiles-desktop · folder (`ui-core/…/filesmanager/BrowseScreen.kt` 543, 567) | text button "Modified ↓" + menu (`↑ ↓` typed); view `IconButton` | Name, Modified, Size, Type; list ⇄ grid | own copy | to adopt `EuSortButton` + `EuViewToggle` |
| eufiles · gear (`ManagerUi.kt` 479, 481) | `Choice("View", ["List","Grid"])`, `Choice("Sort by", …)` | default view, default order | **words for the view**; no direction | to adopt `View` / `Sort` gear items |
| eufiles · settings page (`ManagerUi.kt` 1059–1062) | chips "View: List · Grid", "Sort by: …", "Order: Ascending · Descending" | the same | **words for the view and the direction** | to adopt `EuViewRow` + `EuSortRow` |
| eumessages phone + desktop · home (`shared/HomeParts.kt` `homeViews()`) | `EuViewPick(options, …)` beside the chips; gear `View(options, …)` (desktop); Settings `EuViewRow(options, …)` | list / grid / by app | adopted 2026-12-20, three views | done |
| eumessages · gear (`MainActivity.kt` ~434) | `Choice("Home", ["List","Grid"])` | the same | **words for the view** | to adopt `View(label = "Home")` |
| eumessages · inbox filters | own `Chip` (pill, accent border) | All, kinds, unread, to answer, spaces, sources, archived | its own chip | kept (Jim, 2026-12-22): a pill drawn by hand beside Material's `FilterChip` elsewhere, §21 |
| euweather · every table of figures (`euweather/…/DataTable.kt`) | header text with `↑ ↓` typed beside the word; "By High ↓" above | any column, three-state (its way, the other, the table's own order) | own header, typed arrows | `EuSortHead(…, onClear)` with `EuSorts.cycle`; the summary line draws `EuSortArrow` |
| euview · folder grid (`euview/…/FolderGrid.kt` 90–103) | text button "Name ↓" + menu (`↑ ↓` typed); own view `IconButton` | name, date, size; list ⇄ grid | own copy | to adopt `EuSortButton` + `EuViewToggle` (euview was being changed by other work on 2026-11-20) |
| eumessages-desktop, eusafe (+ui, desktop), eusync (+desktop), eutime, euhome | — | no list in them is sortable or switches view | — | nothing to change |
| eumaps (web) · results (`index.html` 99–101) | pill buttons "Best match / Nearest / Google rank" | result order | words in pills, no direction | noted only: eumaps is web; it should take the same words and the `ArrowDownward` path when it next changes |

## 13. Grids: one grid, everywhere

Jim, 2026-11-20: "the whole point is its a familiar interface". Every
grid of tiles in every family app, phone and desktop, is ui-core's grid:
`PanelGridLayout` to show it, `EditTileGrid` (with `GridEdit`,
`BumpPreview`, `EditPickBar`) to arrange it. Hold enters edit mode, as in
eumeter. An app only writes a thin adapter (its tiles → GridEdit boxes,
writes through its own store), as `app/` EditPanelGrid, `desktop/`
HomeEditGrid and eufiles do. Apps outside ui-core compile those files as
source the way `eufiles/build.gradle.kts` does. No app has its own
arranger. Picking several tiles while arranging uses `EditPickBar` (it
carries the size chips); picking several rows in any list uses the shared
`EuSelectionBar` (eu-look `EuSelection.kt`), never a bar of an app's own.

**Pages, the undo chip and Done** come with the grid: an app whose grid is
not eumeter's own home draws it with `PagedTileGrid` (ui-core
`grid/TilePages.kt`), which puts eumeter's pieces together as eumeter's
home does — `TilePager` (the dots over the pager), a held drag at the edge
carrying a tile to the next page (`adjacentPage`), `UndoChip` while
arranging (`rememberGridUndo`), and `EditDoneButton` for the header. A grid
of thousands of tiles passes `lazy = true` (`PanelGridLayout`'s
`rowWindow`), never a layout of its own.

**A page of content as tiles** (euweather's place page, 2026-11-22;
`docs/GRID_PRINCIPLE.md`): arranged in the same edit mode (`EditTileGrid`,
`EditPickBar`, `UndoChip`, `EditDoneButton`) and DRAWN by `PanelGridLayout`
with `contentRows = true`: a tile keeps its columns and is as tall as what
it says, a row begins where the tallest tile ending above it ends. The mode
is off unless asked for; a grid of tiles (eumeter's home and every other)
never passes it. No layout of an app's own here either.

**Arranging keeps sizes and places** (Jim, 2026-11-23). In every app the
tiles are arranged at the size and place they have when looked at. For a
grid of tiles that is the same cells in both; for a page of content
`EditTileGrid` is handed the page's own rows (`rowTops`) and draws the
tiles' own faces.

**A hold arranges wherever the screen has no other use for it** (Jim,
2026-11-23): ui-core's `arrangeOnHold` on the whole page, `ownsHold` on a
part whose hold is its own (words that a hold selects). The rule, and
euweather's page tile by tile, are in `docs/GRID_PRINCIPLE.md` §1.

**A resize pushes down, live** (Jim, 2026-11-23): what a growing corner
covers goes straight down, shown while the corner is dragged and put back
if it comes back (`GridEdit.settleDown`, eubrowser's rule). A move still
bumps to the nearest free cell.

**A right-click on a tile** is its hold on the desktop: `panelGestures`
waits for the press with `awaitPanelDown` (primary, secondary or middle;
Compose's `awaitFirstDown` reports only primary mouse presses, so the
right-click and middle-click branches had never fired). Touch is unchanged
(`desktop/…/PanelGesturesButtonsHarnessTest`).

## 14. Notices and chips

**The word after an act is eumeter's chip** (Jim, 2026-11-21: "we want
interapp consistency"): the bubble a recorded metric raises ("Coffee  ✎
Edit | Undo"). One component, eu-look `EuChip` (`EuChip.kt`, package
`com.eumeter.look`): a rounded `surfaceVariant` pill, `labelLarge`, the
far-right action after a hairline, swiped sideways to go. `EuChips` (state:
`say` for a plain word, `offer` with Undo) + `EuChipHost` (bottom centre,
each goes after its time) are what an app holds. Undo where the act can be
taken back, a plain word where it cannot. A label is one line; a word that
is a sentence (a reason something failed) may wrap (`lines`, `EuChipHost`
gives a plain word 3) rather than be cut off; with nothing to tap, the
words can be selected and copied. No chip where there was no word
before; no word dropped.

Not this chip: filters and choices (`FilterChip`, §9), tags, status tags,
progress bars and error banners that stay until dealt with, a status line
in a bar, a toast raised where none of our screens is showing (a receiver,
a trampoline activity that closes at once) or over a dialog or sheet (the
chip stack would sit under that window).

### Inventory (2026-11-21)

(a) already the shared chip · (b) same job, own look → moved onto `EuChip` ·
(c) something else that only looks chip-like, or no screen to hold a chip — left.

| App | What | Where | Verdict |
|---|---|---|---|
| eumeter phone | entry chip (name ✎ Edit \| Undo), notices, "Undone — tap to redo" | `MainActivity` `EumeterRoot` (`EntryUndoStore`) | (a) the model; drawn by `EuChip` |
| eumeter phone + desktop, every `PagedTileGrid` | grid undo pill: layout undo, "Undo merge / remove / drawer" anchored on the grid | ui-core `grid/EditTileGrid.kt` `UndoChip` | (b) `UndoChip` draws `EuChip` |
| eumeter phone | after-a-pulse chip | `PostPulseChip`, two copies (app `pulse/internal`, ui-core `capture`) | (b) one copy (ui-core), drawn by `EuChip` |
| eumeter phone | "Merged with another device's edits" patch | `NoteEditorScreen` | (b) `EuChip` |
| eumeter desktop | "Merged with X's edits" patch (another look) | `StandingNotesScreen` | (b) `EuChip`, the phone's |
| eumeter phone + desktop | "Done · … \| Undo" row after a reminder is checked | ui-core `reminder/ReminderManager.kt` | (b) `EuChip` |
| eumeter phone | toasts "Now in X", "Could not delete X", "Install eufiles…", "No app can open X", "Window added to X", "Filed in X", "Copied #hex" (Log) | `HomeScreen`, `NoteEditorScreen`, `TodoEditorScreen`, `LogScreen` | (b) the chip stack (`EntryUndoStore.say`) |
| eumeter phone | toasts after purge / record ask / delete ask links | `MainActivity` | (b) the chip stack; a notice wraps up to 3 lines |
| eumeter phone | "Copied #hex" in the colour row | `FavouriteColoursRow` (inside sheets) | (c) over a sheet: stays a toast |
| eumeter phone | "X is on your home", "Couldn't add X" | `PinWidgetActivity`, `PinShortcutActivity` | (c) trampolines with no screen: toast |
| eumeter phone + desktop | armed "Repaint" button, log flash on a tile | `HomeScreen`, `RoomSettingsDialog`, `CaptureFlash` | (c) not a notice |
| eufiles phone + desktop | last change "… \| Undo" bar, one-line result bar ("Copied 12 files") | ui-core `filesmanager/ManagerUi.kt` `StatusBars` | (b) `EuChip` |
| eufiles phone + desktop | progress bar, problem banner (✕, selectable) | same | (c) stay until done / dismissed |
| euview | "Picked up at 12:30 \| Start over" | `Media.kt` `ResumedNote` | (b) `EuChip` |
| euview | toasts: saved a copy, saved annotations, print, engine errors, Zotero folder | `ViewActivity`, `PdfEngine`, `OfficeEngine`, `Printing` | (b) the window's `EuChips` |
| euweather (+ desktop) | "Up to date — updated 5 s ago" | the bar's status line | (c) a status line |
| euweather (+ desktop) | "Copied 40 rows." under a table's buttons | `DataTable.kt` | (c) a plain line in place |
| euweather | "X isn't among euweather's places" | `MainActivity` link | (c) arrives with a link, left a toast |
| eutime | "eumeter didn't open. Is it up to date?" | `Give.kt` | (c) left a toast: no chip host in eutime, one rare failure |
| euhome | "euhome is switched off…", "This widget has no settings…" | `ActionReceiver`, `WidgetPickActivity` | (c) no screen: toast |
| eusafe phone + desktop | notice bar (inverse surface, ✕, 8 s): copied, imported, refusals | `eusafe-ui` `Settings.kt` (`LockModel.notice`) | (b) `EuChip`: up to 4 lines, words selectable, swiped away |
| eusafe phone | autofill notice | `fill/FillActivity.kt` | (b) `EuChip` |
| eusafe phone | code scanner failure | `AndroidPlatform` toast | (c) raised by the camera screen's platform side: toast |
| eusync phone + desktop | status tags "hosting", "joined", "drive" | `Theme.kt` `Chip` | (c) tags |
| eumessages desktop | "Marked N read \| Undo" | `Selecting.kt` | (a) |
| eumessages desktop | inbox filter `Chip`, link status line | `Main.kt`, `Link.kt` | (c) filters (§12: kept as pills, Jim 2026-12-22), status line |
| everywhere | `FilterChip` rows, euweather `Pill` / `ModelChip`, `StatChip`, euview `SpeedChip`, `EditPickBar` size chips | | (c) choices and figures |

## 15. Times of day, and hiding them

Jim, 2026-11-22: "when time is hidden i mean hidden across all apps, all
all." eumeter decides when the clock is hidden (a room's rule, a routine's
step: docs/ROUTINES.md §11.4). While it is, **no family surface shows a
time of day**, and no app has a setting of its own for it.

### The one rule

Every place that prints a time of day asks the same helper before it does;
no screen has an `if` of its own.

| Helper | For | While hidden |
|---|---|---|
| `EuClock.time(text)` | a time in a slot of its own: a clock face, a column, a tile's value | "–:–" (the slot stays, and it is plain a time is withheld) |
| `EuClock.phrase(text)` | a time inside a line of other words ("· rings at 14:05") | nothing; the line is written to read whole without it |
| `EuClock.dateTime(date, time)`, `EuClock.pattern(with, dateOnly)` | a date with its time | the date alone |
| `EuClock.ago(text)` | "5 minutes ago", "in 2 hours" | gone, or "today"; a day or more ("3 days ago", "yesterday") stays |

`EuClock` (eu-look) is the Compose face: reading it makes a screen redraw
when the state changes. The rule and the state are `HiddenClock` (eu-common,
plain Kotlin), which code with no screen calls directly (a notification's
words, a widget).

### What counts

- **Hidden:** a clock reading; a time inside a date-time; an age or a wait
  under a day (with any later glimpse of a clock it *is* the hour); a time
  set earlier, where it is merely listed (an alarm's 07:30 on its tile or in
  a list, a routine's "at 09:00", a message's "answer later" time); a strip
  or dial that draws the day's hours (eutime's "next 24 hours", the hands of
  its clock face, the hour labels under euweather's graph).
- **Stays:** dates ("today", "3 Mar", "Tue"); durations and counters (time
  left on a timer or a block, a stopwatch, a session's length, a video's
  position, a one-time code's seconds); an offset between zones ("3 h
  ahead"); and **a time the person is setting**, in the field where they set
  it (an alarm's time picker, an entry's time button, a "later" chooser):
  they chose it, and a blank field cannot be used.
- **Never touched:** what is *recorded*. Entries, exports, history notes,
  backups and logs keep their times exactly; only what a screen prints
  changes. Alarms and timers ring as ever.

### How every app learns it

- **Phone:** eumeter's FamilyContext (`hideClockNow`, `hideClockUntil`),
  the word the family already uses for rooms. eu-seam `ClockFollow` is
  started by the family door every app has: it hears eumeter's broadcast
  while the process lives, asks eumeter's `context` when one of the app's
  screens comes to the front, and keeps the last word (with its end) for
  what is drawn with no screen open. No process is woken for it. Without
  eumeter installed nothing is hidden.
- **Desktop:** eumeter writes `$XDG_RUNTIME_DIR/eu/context.json`; eu-desk
  `DeskClock.follow()` (one line in each app's `main`) reads it every few
  seconds and believes "hidden" only while a running eumeter confirms it.
  The desktop's own panel clock is the system's and stays.
- A set end (a routine's step) travels with the word, so every app shows
  the time again on time with nobody to tell it.

### The bar, and the way back

On the phone, while the clock is hidden each family app hides Android's
status bar over its own window and draws the family's (`EuStatusStrip`:
signal, Wi-Fi, battery; no time, no notification icons) through ONE host,
`EuClockBar` (eu-look/android, compiled as source by every phone app). At
its start it says "Clock hidden"; a tap offers **Show the clock**, which
asks eumeter (`show-clock`) and brings the time back everywhere. On the
desktop the same words are one slim line above the window's content
(`EuClockNote`). eumeter's gear has it too. Never a trap.

### Outside the rule

The layer apps (eubrowser, eumail, euoffice) are other people's code: times
inside their own screens stay, and the option that covers the system's
clock says so. eumaps' web app does not follow yet (it would need the
state passed into the page). What Android itself draws is §11.4's subject.

## 16. Tabs

Jim, 2026-11-23: "tab styles between apps consistentify, for all apps do
consistency check". Three different things are called tabs; each has ONE
look.

**Tabs a person opens** (each a place of its own, closed and moved at
will): `FamilyTabs` (eu-look `FamilyTabs.kt`; `EuTabStrip` for a host with
titles only). ONE LOOK FOR EVERY APP (tester, 2026-11-27: "consistency is
bigger than any existing one being prioritized"): eumeter's, eufiles' and
euview's strips are drawn by it, and euoffice's HTML strip is dressed to the
same numbers (`euoffice/branding/branding.css`, "THE FAMILY'S TABS"). Taken
from the best of each: eumeter's fixed width, wheel and keys, euoffice's
shape. The standard:

- a band in `surface`, 4 dp above the tabs; the chosen tab is the page's
  colour (`background`; a host may give its own: a room's colour, a note's
  paper) continuing up into it: top corners round, 8 dp, and at its foot a
  curve OUTWARD on each side, 8 dp, into the page, so tab and page are one
  surface (euoffice's shape);
- one width for every tab, 120 dp, 32 dp tall (with the band, 36: the
  height of euoffice's Qt strip), no gaps (`EuTabs`): a short line parts two
  tabs, gone beside the chosen one and the one under the pointer, which takes
  `surfaceContainerHigh`; `labelMedium`, one line, ellipsis; words only;
- a 12 dp ✕ on each tab, the last one too (2026-12-01, Jim: "even those
  last tabs can have an x to close the last window … for consistency"):
  the last tab's ✕ does exactly what the app's window close does (quits, or
  the tray where the app lives there, asking about unsaved work where that
  asks); and the window's close closes every tab in it, other apps' and other
  programs' too, as each tab's ✕ would (SHARED_TABS.md §25: a program's own
  "save changes?" is waited for, its Cancel keeps the window); an 18 dp round ground under the pointer; a middle click closes too;
  a round 26 dp + after the last tab opens a new one;
- more tabs than fit: the strip scrolls sideways, the wheel moves it, and
  the chosen tab is brought into view;
- drag to reorder: the dragged tab follows the pointer and swaps with a
  neighbour as it crosses the neighbour's middle.

**A page's fixed sections** (two to four, always all there): Material
`TabRow` + `Tab` with `EuLabel`, the underline in the accent (eumeter's
Manage screen is the model). Pages of one note, which grow: the same in
`ScrollableTabRow`, `edgePadding = 0`.

**An app's main areas**: a bottom `NavigationBar` on the phone; on a
desktop window the same bar, or a `NavigationRail` where the areas are many
(eumeter). One of a few values in a form is a
`SingleChoiceSegmentedButtonRow` or chips (§8, §9): a choice, not a tab.

### Inventory (2026-11-23)

| App · where | Drawn by | Height · shape | Chosen | Close · new | Too many | Verdict |
|---|---|---|---|---|---|---|
| eumeter desktop · the window's tabs (`desktop/…/ui/App.kt`) | was its own Row; **`FamilyTabs` since 2026-11-27** | the family's | page colour (a room's colour, the note's paper, or cut out over a home picture: `TabItem.fill / idleFill / cutout`) | ✕ when ≥ 2, Ctrl+W · +, Ctrl+T (tooltips through `hint`) | scrolls, wheel, side buttons (its own handler on the shared `scroll`); drag to reorder; middle click | its top bar stays above it |
| eufiles phone + desktop · folder tabs (`ui-core/…/filesmanager/ManagerUi.kt` `TabStrip`) | was its own Row | was 40 dp · a pill, all corners 10 dp · 180 dp wide | was `secondaryContainer` | was ✕ in a 32 dp button, middle click · + pinned at the far right | was: scrolls only with a sideways wheel; no reorder | **moved onto `EuTabStrip`** (2026-11-23): the model's look, wheel, drag to reorder, middle click kept |
| eumeter phone · Manage: Metrics / Surveys / Rooms / Tags, and All / Active / Archived (`app/…/manage/ManageScreen.kt`) | Material `TabRow` | 48 dp · underline | accent underline and label | — | all fit | the model for sections |
| eumeter desktop · Metrics: All / Active / Archived (`desktop/…/ui/MetricsScreen.kt`) | Material `TabRow` | the same | the same | — | — | same as the phone |
| eumessages phone + desktop · Messages / Email | Material `TabRow` + `EuLabel` | the same | the same | — | — | same |
| eumeter phone + desktop · a note's pages (`NoteEditorScreen.kt`, `StandingNotesScreen.kt`) | Material `ScrollableTabRow`, `edgePadding = 0` | 48 dp · underline | accent | pages are added and removed from the formatting bar | scrolls | same on both |
| eutime phone + desktop · Clock / Alarms / Timers / Stopwatch / Metronome | Material `NavigationBar` (bottom), both | 80 dp · icon over label | Material's pill behind the icon | — | — | main areas; the desktop keeps the phone's bar (it draws the phone's screens) |
| eumeter desktop · Home / Log / Notes / … | Material `NavigationRail`, collapsible, scrolls | — | Material's pill | — | scrolls | main areas |
| eumeter (both), ui-core · schedule kind, timer form, value kind, panel settings | `SingleChoiceSegmentedButtonRow` | Material | Material | — | — | choices, not tabs |
| eumaps (web) · list / map, result views | `.seg` pill (32 px, outline, the chosen in amber) | — | amber tint | — | — | a choice; web |
| euview desktop · a file per tab (`euview-desktop/…/Main.kt` `Tabs`) | `EuTabStrip` (2026-11-23, FAM-9) | the model's | the model's | ✕ on every tab (the last closes euview, as its window close; 2026-12-01), Ctrl+W · +, Ctrl+T · Ctrl+Tab cycles | scrolls; drag to reorder | one window; a file opened from anywhere is a new tab of it (until then a window per file) |
| euweather, eusafe, eusync, euhome | — | — | — | — | — | no tabs (euweather's places are a pager with its own marks, §11); a link switches the open window to its place / entry and raises it |
| euoffice desktop · a document per tab | Collabora's Qt app strip (HTML), **dressed to the family's numbers** by `branding.css` (2026-11-27) | the family's (120 px, 32 + 4, 8 px corners and feet; no kind picture) | page colour | ✕ when ≥ 2 · round + | scrolls; drag with upstream's drop marker (amber) | same look; its drag is upstream's (a marker, not the tab following the pointer) |
| eumail desktop | Thunderbird's tab strip, **dressed to the family's numbers** by `eumail-chrome.css` (2026-11-29; Jim: "eumail tabs are still quite different") | the family's (120 px, 32 + 4, 8 px corners and feet; words only) | page colour | ✕ when ≥ 2 · round + after the last tab (eumail's own, 2026-12-01: a new folder tab of the folder shown, Thunderbird's "Open in New Tab"); the strip always there, also with one tab | Thunderbird's | on by default; the gear's "The family's tabs" (`eumail.familyTabs`) gives the flat strip back |
| eubrowser desktop | Firefox's tab strip; **the family's shape as a switch**, eubrowser options › Look › "The family's tabs" (`eubrowser.familyTabs`, 2026-11-29) | the family's, with the switch; Firefox's without | page colour (Firefox's toolbar colour) | ✕ when ≥ 2 · round + | Firefox's | off by default: eubrowser changes nothing visible on its own (eubrowser/CLAUDE.md); colours stay Firefox's and the person's theme's |

**A window brought in (2026-12-02, docs/SHARED_TABS.md §22).** Every strip that takes other apps' tabs also takes
another program's window: while one is dragged over it by its title bar, the strip shows where it would go — in
`FamilyTabs` an amber line (the family's accent, `primary`, 3 dp, rounded) at that edge of the guest tab it would stand
before (a window's tab always stands among the guests, after the app's own tabs); in eubrowser Firefox's own drop marker;
in eumail an amber line on that tab's edge. A right click on the strip's + opens a menu: "New tab", then "Bring in: <window>
— <program>" for every open window of another program; every tab's right-click menu ends with "Bring in a window…", which
opens that same menu (where a strip has no +, the menu opens at the strip's end). A window's tab wears its program's own
icon, and its menu says "Give the window back" and "Close". eubrowser's new tab has a quiet "Bring in a window" button above
"Arrange".

**Still differs.**

- ~~eumeter desktop's window strip is not `EuTabStrip` yet~~: moved onto
  `FamilyTabs` 2026-11-27, its colours, cut-out, tooltips and side buttons
  carried as options.
- **Tabs a person opens exist in three apps.** eumeter, eufiles and (since
  FAM-9) euview; euweather, eutime, eusafe and eumessages have one page each; if
  one of them gains tabs ("prefer new tabs to new windows"), it takes
  `EuTabStrip`.

## 17. Dates

Jim, 2026-11-23: "across all apps preferred default date format should be
yyyy/mm/DD, Japanese style, it's the least ambiguous and sorts
alphabetically chronologically".

A full date (one that names its year) is written **`2026/11/23`** on every
screen of every app: eu-common `EuDate` (`EuDate.date(…)`; `EuDate.PATTERN`
`yyyy/MM/dd`, `WITH_DAY` "Mon 2026/11/23", `WITH_LONG_DAY`, `withTime()`
"2026/11/23 14:05" where a formatter is built from a pattern), and eu-look
`EuClock.fullDate(ms, time)` where a time rides with it (the time goes
while the clock is hidden, §15). No screen builds a full date from a
locale's style (`DateFormat.MEDIUM`, `FormatStyle.LONG`) or a pattern of
its own.

- **Display only.** What is stored, exported, named or synced keeps its
  form (`yyyy-MM-dd` keys, file names, CSV columns, period labels and
  period reports written into the record).
- **Stays as it is:** "Today", "Yesterday", weekday names, times of day,
  and a date with no year ("3 Mar", "Mon 3 Mar": a month's name is not
  ambiguous). A month alone stays "Mar 2026".
- A date field a person TYPES into keeps the form it asks for (eumeter
  desktop's import ask: `yyyy-MM-dd HH:mm`; euweather's exact dates).

## 18. On the desktop: icons, notifications, windows

- **The launcher and window icon** of every family app is its mark on the
  family's rounded dark tile (`#0D0A08`, corner 22 % of the side), as the
  phone's icon is the mark on that ground. eumeter and eusync, whose marks
  stood on nothing, got the tile on 2026-11-23 (`eumeter-tile.png`,
  `eusync-tile.png`); the mark alone (`…-icon.png`) is what an app draws
  inside itself. Tray icons stay the system's kind (a bare glyph).
  Every icon, phone and desktop, is drawn to one standard by
  `scripts/family_icons.py`: the tile is the canvas, the mark's span 63 % of
  the tile, centred (LAUNCHER_AND_ICONS.md §7); never draw one by hand.
- **A notification carries the glowing orb** (eu-look `EuOrb`, the light a
  tile wears while its app has a notification): eu-desk `FamilyNotify`
  (`post`, or `FamilyNotify.orb` for an app with its own connection to the
  notification service). A person's face, where eumessages has one, takes
  its place. Which app it is from is said by the app's name and mark.
- **A window reopens as it was left**: size, place, maximised. eu-desk
  `WindowMemory.follow(window, "<app>")`, one line inside each app's
  `Window`; eumeter's own code (its `Main.kt`) is the rule it was written
  from.
- **A pointer's proportions, not a thumb's** (2026-11-28, after "ballooned
  to cartoonish proportions"). Measured at Jim's scale (2880x1800, GNOME
  scale 2): the JVM's scale is right (2, as Xft.dpi 192 says; one dp is one
  GNOME logical pixel; the pointer is the theme's 24 at 48 device pixels) and
  type at 14-16 sp reads as GNOME's 11 pt. What ballooned was Material's
  phone metrics reused 1:1. So on the desktop (eu-look `EuDesk`, a phone is
  unchanged): no 48 dp finger padding round buttons, boxes, switches and
  chips (`EuDeskProportions`, inside `EuFamily` and every app's own theme);
  menu rows 34 dp with 18 dp icons (`EuMenuItem`, used for every
  `DropdownMenuItem`); text fields 40 dp, not 56 (`EuOutlinedTextField`, for
  every `OutlinedTextField`); the switch at 84 % (GNOME's 46 x 26); a phone's
  bottom bar or rail at a pointer's height. New desktop code uses these, never
  the Material originals.

## 19. Dark by default

Jim, 2026-11-23: "users get freedom for light but defaults for everything
always is in the dark mode style."

- **Every family app starts dark**, on the phone and on the desktop, even
  when the system is light: its screens, its start screen, the window's
  ground before the first frame, its desktop icon (the dark tile, §18) and
  its widgets.
- **Light is a choice, and so is following the system.** Where an app has a
  theme setting, Dark is listed first and is the default; Light and "As the
  device" stay offered. The words and the control are one everywhere
  (2026-12-21, SWEEP E1): "Theme: Dark · Light · As the device", drawn by
  eu-look's `EuThemeRow` on a settings page and by the gear's `Theme` item,
  never by an app's own chips, radio buttons or switch. An app without a
  setting of its own also keeps the choice there (`EuTheme`, kept by
  eu-seam / eu-desk `ThemePref`) and draws with `EuFamily(euDark())`; an
  app that keeps its own hands the choice to the same two parts. A choice a person
  made is never changed by a new default.
- **Content stays as it was made.** A web page, a mail, a document, a
  picture, a map's own colours are shown as their authors made them: nothing
  is forced dark or inverted. (A browser in its dark theme tells sites so,
  and a site with a dark version of its own may use it; that is the site's
  design, not ours.)
- **Native chrome stays native**: tray menus, the system's file and print
  dialogs follow the system's theme, never ours.
- Before the first frame: desktop windows get the family's dark ground from
  eu-desk `WindowGround`, laid by `WindowMemory.follow`. On the phone, the
  opening screen below.

### The opening screen is always dark (phone and TV)

Jim, 2026-12-23. The opening screen is what Android shows with an app's mark
before the app itself draws. In every family app it is **dark, whatever the
phone's light or dark mode and whatever theme the person chose in the app**.
Someone who chose Light sees the dark opening for a moment and then their
light app; that cost was accepted. It is the one place where the person's
theme does not decide.

- **The ground is `#0D0A08`**, the one the mark is drawn on (the launcher
  tile's), so the mark stands on the opening as it does on its tile. The
  clock and the navigation icons are light on it. The mark and the line
  under it are never touched by this rule.
- **One place.** `eu-look/res/values*/eu_opening.xml` holds the ground
  (`@color/eu_opening_ground`) and the style `Theme.Eu.Opening`: the window's
  ground (the opening before Android 12, and what stands between the opening
  and the app's first frame on every Android), the start screen's ground from
  Android 12 on, the bars' icons light. It reaches every Gradle phone app
  through eu-seam, the one Android library all of them take. An app's theme
  has `parent="@style/Theme.Eu.Opening"` and adds only its own mark and line
  (`values-v31`) and its bars' colours; it names no ground of its own.
- **No night copy.** Nothing the opening reads may sit in a `values-night`
  folder: that is how an opening comes to follow the phone.
- **The layers**, each in its own `android/apply.py`, name the same ground in
  their upstream's opening theme: eubrowser (Firefox's followed the phone),
  eumail (Thunderbird's did from Android 9), eukeyboard (HeliBoard's settings
  window did), euoffice (the start screen of Android 12 on; before that its
  window's ground still follows the phone, see docs/EUOFFICE.md §24). eutube's
  phone theme names it in its own file; on a TV its opening is SmartTube's
  leanback theme, which is dark by itself, and euinstaller's is the shared
  style like any phone app's.
- **After the opening**, the app sets its own bars as its first frame is
  composed (eu-look `EuBars`, docs/FIRST_FRAME_2026-12.md), so a person on
  Dark sees dark from the tap to the app, in both phone modes.
- Held by `scripts/check-family-look.py`, kind `opening` (§21).

## 20. A window's corners (computer)

Jim, 2026-12-20: "rounded vs sharp corner at app edges, wildly varying!!! make aesthetics CONSISTENT please."

Who draws a window's edge used to decide its corners: GNOME rounds a titled window's top and leaves its foot square,
Firefox and Thunderbird round their own, and a window whose tabs are its title bar was square all round.

- **Every family window has the same four corners: round, radius 15** (the desktop's own, libadwaita's).
- **A window that fills the screen, or its whole height or width, has square ones**, as GNOME's have.
- **A page laid in another window's tab has none of its own**: it takes the curve only where its corner is its host's.
- It is done in ONE place, eushell (`corners.js`), by not drawing what lies outside the curve. **No app rounds, or
  squares, its own window.** A new family app is included by being of the family (eushell knows them by their program).
- No other program's window is touched. Without eushell, or on another desktop, a window has what its desktop gives it.

Checked by `EUT_PLAY=corners eushell/tests/run.sh [folder]`: euhome, eusync and eumeter as built, measured in pictures.
The layer apps (eubrowser, eumail, euoffice) go the same way but were not in that measurement.

## 21. Corners, and the check that holds the look

Jim, 2026-12-21: "make sure the checks of all programs being rounded/sharp corner edges and consistent styling is
validated too." A window's own four corners are §20 (eushell's). This section is every corner drawn INSIDE a window
or a phone screen, in every app.

### The rule

What a thing IS decides its corner, never how large it happens to be drawn. The corners have names, eu-look
`EuShapes` (`EuShapes.kt`), and a screen that draws a corner itself writes the name, never a number:

| Name | Corner | For |
|---|---|---|
| `EuShapes.Square` | none | what reaches an edge: a top bar, a selection bar, a full-width row, a divider, a page, a picture that fills its page, a tab strip's band |
| `EuShapes.Badge` | 4 dp | a badge, a tag, a count, a key cap, a small mark beside words |
| `EuShapes.Small` | 8 dp | what sits INSIDE a card or a row: a row's own ground under a pointer or a press, a field drawn by hand, a thumbnail, a small square button, a cell of a grid of figures |
| `EuShapes.Card` | 12 dp | a tile, a card, a panel on a page, a group's box, a picture shown as a thing of its own |
| `EuShapes.Sheet` | 20 dp | what floats over the page and is not a dialog: a popup, an overlay, a sheet clear of the edges, a field that grows with what is written in it (a message being written) |
| `EuShapes.Full` | 28 dp | a dialog, drawn by hand or Material's; `EuShapes.SheetTop` for a sheet rising from the foot of the screen (28 dp at its top, square where it meets the edges) |
| `EuShapes.Pill` | half its height | a pill, a search field, a status tag, a button (Material's own), a slim bar (a progress line, a drag handle, a scroll thumb), a round control |

- **A thing inside another never has a larger corner than what holds it.** A row in a card is `Small` in `Card`; a
  card in a dialog is `Card` in `Full`.
- **One side only** is the named shape cut: `EuShapes.top(…)`, `bottom(…)`, `start(…)`, `end(…)` (a card's head, the
  two halves of a joined pair).
- **A search field is one part**, eu-look `EuSearchField` (Jim, 2026-12-22): a pill on one line, the search glyph
  before the words, what is looked for as a quiet placeholder, a × once something is typed (or always, where the ×
  closes the search). A screen says what is looked for and what stands after the words (a count, Previous and Next);
  it never passes a shape, a border or an icon of its own. A field that is not a search (a name, a number) is
  `EuOutlinedTextField` with the theme's 4 dp.
- **Words that can be selected and take a place among other things are one part**, eu-look `EuSelectable`
  (2026-12-26): a share of a row, a place in a column, a modifier handed on by a caller. Compose's own
  `SelectionContainer` given that modifier loses it (the check's kind `select`, below). A container with no
  modifier, or with only its own padding, ground or scroll, stays as it is.
- **Material's own parts keep the theme's shapes**, which are the same five numbers in every theme (`EuFamilyTheme.shapes`,
  eumeter's `EumeterShapes` twice): a `FilterChip` 8, a menu and an outlined text field 4, a card 12, a dialog and a
  bottom sheet 28, a button a pill. Nobody passes a `shape =` to one of them to make it differ.
- **On the web and in the layers** the same numbers in px. eumaps has them as variables (`--r-xs` 4, `--r-sm` 8,
  `--r-md` 12, `--r-lg` 20, `--r-xl` 28; a pill is `999px`); the layers over Firefox, Thunderbird and Collabora write
  the number, and only these numbers.
- **Where square is meant:** a window's content against the window's edge (the curve there is eushell's, §20), every
  bar, every row that runs from edge to edge, a tab's foot (§16), a document's page, a table of figures, a
  full-screen picture or video.

### Where the old page and the code disagreed (2026-12-21), and what was taken

- **§2 said "4 dp chips" and, in the next sentence, "pills (chips, search fields) are fully round".** What the apps
  draw: Material's `FilterChip`, 8 dp, everywhere a choice is a chip (eumeter's log, euweather, eusync, eumessages'
  settings); a pill only where a chip is drawn by hand (eumeter's tile composer, eumaps, eumessages' inbox filters).
  Taken: the choice chip is Material's 8, a hand-drawn status pill is `Pill`, a badge is 4. **Jim, 2026-12-22: kept
  so.** A chip that chooses is Material's; a pill drawn by hand says a state.
- **A search field is a pill by §2 and is six things in the apps**: 12 dp outlined (eu-look's settings search: euhome,
  eusync, eusafe, eumessages), 4 dp outlined (eubooks' find, euinstaller, eumeter's ingredient search, eureferences),
  no outline (eumusic), an underline (eutube), a pill (eumaps, eumessages' home and thread). Left as found but for
  eumessages' two, which were 26 dp on a 56 dp field and are now `Pill` (the same curve). **Jim, 2026-12-22: one
  shared search field.** Built as `EuSearchField` and taken by every Compose app: eu-look's settings search, the
  choosers of eumeter and eumusic (`FoldSearchField`), eumeter's log, notes, cabinets, icons and organise sheet,
  eufiles, euview (and the find bar inside a file), euweather's place search, eumessages on the phone and the
  computer, eubooks, eureferences, euinstaller, euhome, eusafe. Not on it: eumaps (the web; its own pill, the same
  curve). **eutube on the phone matches it since 2026-12-22**, drawn by hand because its layer is Android views that
  cannot compile eu-look: one `SearchField` (`eutube/android/layer/eutubephone/…/ui/SearchField.kt`) with the same
  parts (a pill, 56 dp, the outline 1 dp and the accent 2 dp under focus, the glyph, the quiet placeholder, the ×
  once something is typed; tones filled from `EuPalette` by `apply.py`), taken by its three searches: "Find a
  setting" (was an underline), the video search (was bare over a hairline) and films and series (was an underline).
  A change to `EuSearchField`'s look is made there too.
- **10 dp was eumeter's most used corner after 8 and 12** (25 places on the phone, the desktop and ui-core; 48 in the
  family) and is not on the scale. Each became what it is: a card or a strip of words on a page `Card` (12), a row,
  a key of the pulse pad or a field inside something `Small` (8). 6 dp (21 places) became `Small`, 14 and 16 dp
  `Card`, but a dialog drawn by hand at 16 (the tile composer, the goal builder) became `Full` (28) as Material's
  dialogs are; 2, 3 and 5 dp on bars a few dp thick were already half the bar and are `Pill`. **Jim, 2026-12-22:
  kept**: the drawer tile's 8 (was 6) and the two hand-drawn dialogs' 28. eusafe's entry rows stay `Card` (12).
- **eumessages' name and word fields** (a space's name, a sharing word, a blocked word) were 12 dp, alone in the
  family; they take the theme's 4 like every other outlined field (Jim, 2026-12-22).
- **eumeter's themes repeated the palette's values by hand** on the desktop (and the family theme its light paper):
  they read `EuPalette` now, as this page's opening already said they did.

### The check

`scripts/check-family-look.py` reads every app's source (the Compose modules, the layers' CSS and XML, eumaps' web
CSS; nothing is built or started; about three seconds) and prints a table per app and one line. It exits 0 only
when nothing is left. `--list` names each place as `app  file:line  kind  what is there -> the family's`.

| Kind | What it finds |
|---|---|
| `corner` | `RoundedCornerShape(…)`, `CutCornerShape(…)` written anywhere but `EuShapes.kt` and a theme's five slots (which must hold 4, 8, 12, 20, 28); a drawn `CornerRadius(n.dp)` off the scale; in CSS a `border-radius` that is not a variable, a family number or half the thing's height; in XML an `android:radius` off the scale |
| `colour` | `Color(0x…)` written where a role of the theme is meant; a palette value written out is told its `EuPalette` name |
| `amber` | the accent or the mark's colours as a literal. **Listed, never counted**: whether amber is real news there is for a person to read (`--list --kind amber`) |
| `topbar` | Material's `TopAppBar`, or a back arrow beside a `titleLarge` in a file with no `EuTopBar` (§5) |
| `filled` | a filled `Button` (§10: tonal by default) or an `ElevatedButton` |
| `emdash` | an em dash in words a person reads, written as itself or as `\u2014` (in XML also `&#8212;`). Passed over: a line that only writes to a log, and a string that is nothing but the dash (an empty cell's mark, which is not a sentence) |
| `font` | a `fontSize` that is not one of the type scale's (45, 28, 22, 16, 14, 12, 11 sp) |
| `select` | words that can be selected, given a share of a row or a place in a column: `SelectionContainer(` with a modifier that holds `.weight(` or `.align(` (written there or in a `val` of the file), with a modifier the part was handed, or with a weight on what stands directly inside it. Compose's container loses all of these, on the computer and on the phone, and what stands after the words in the row is 0 wide and gone once the words are long (2026-12-26: eureferences' "Merge all", euweather's arrow to the next day). The one form is eu-look `EuSelectable(Modifier.weight(1f)) { … }`. Places in a module that is in another hand are in the script's `SELECT_WAITS`: **printed at every run, never counted**, until they are mended. `scripts/check-family-look-test.py` tries this rule on made-up Kotlin |
| `field` | a box with a field in it that is Material's `AlertDialog` (§7): `AlertDialog(` with `TextField(`, `OutlinedTextField(`, `EuOutlinedTextField(` or a `SearchField(` written inside it. The form is eu-look `EuFieldBox`. Places in another hand, or changed only through a layer, are in the script's `FIELD_WAITS`, each with its holder: **printed at every run, never counted**. `scripts/check-family-look-test.py` tries this rule on made-up Kotlin too |
| `opening` | a phone app whose opening screen is not the family's dark ground whatever the phone's mode (§19): the theme of a screen a launcher can start (a phone's or a TV's) that is not a child of `Theme.Eu.Opening`, names a ground or bar icons of its own, or has a `values-night` copy; the shared style itself changed; a layer whose `apply.py` no longer names the ground in its upstream's opening theme |
| `unseen` | a program on the computer that can go on with no window (it starts with `--hidden`, puts its window away when closed, or marks its window not wanted) in a module with no tray icon (§22). Each such line is a fault, or excused with the reason nobody is left hunting |

**An excuse** is one line of `scripts/family-look-allow.txt`: `kind | path | text on the line, or * | the reason`.
It is for a thing MEANT to differ (a mark, a dial's numerals, a graph's own colours, a message bubble, a widget's
picture, a filled button that is a weighty commit by §10), and the reason is required. What is merely not done yet
is never excused, so the count is honest. `--unused` names excuses that excuse nothing any more.

**A release runs it** (`scripts/publish-release.sh`, beside the store's check): one line when good, and since
2026-12-22, the day the check first said "family look good", **a refusal when not** (`LOOK_MUST_PASS=1` there). The
941 em dashes were rewritten that day, each as the sentence it was (a colon, a comma, a full stop, parentheses; a
` · ` only between two things in a row). Excused, each with its reason: the two
tables that read `&mdash;` in other people's documents, and one pattern that reads a call's notification. The
readable files eumeter writes into the record folder were excused that morning and reworded the same day
(core-sync `RecordProse`); the check holds them now.

What a machine cannot see, and a person still has to look at in pictures: a card inside a card, a sheet's top
against what is under it, amber used for what is not news, a bar drawn by hand in a file that also has an
`EuTopBar`, and anything the layers' upstream code draws by itself.

## 22. Closing an app closes it (computer)

Jim, 2026-12-23. He had closed eumessages three days before. It had gone on with no window and no icon (so
built: "keep listening when the window is closed", on by default, said once by a notification), and he found
out when euinstaller said an update was "waiting for the app to be closed" with nothing on screen to close:
"never have any apps silently stay open when users try to close. i abhor apps that do that. let users close apps
they know what they want. absolutely."

**The rule.**

1. **Closing an app's window closes the app.** Its last window closed, the program ends. (A window with unsaved
   work may ask first; a tab of the app's standing in another family app's window, §16, is seen and closed there,
   and the app ends once it is.)
2. **An app goes on without a window only in the tray**: its own mark as an icon the person can see, with
   **Open** and **Quit** in the icon's menu (the desktop's own menu, never themed), **and only because the person
   chose that**: a switch they turned on, or, for the programs whose icon IS how they are seen running, by
   Jim's word (eusync, the carrier; eusafe, 2026-12-23: "icon always showing", its icon saying locked or
   unlocked).
3. **No tray, no staying.** Where the desktop shows no tray icon (GNOME without the AppIndicator extension),
   closing quits whatever the switch says, and the setting says why in plain words. One state for the icon and
   the words about it, read live, never two.
4. **Never out of sight.** A program with no window whose icon is not in the tray (the tray went away, there
   never was one, the switch was turned off) gets its window back within seconds. Not while the screen is locked:
   GNOME takes its tray away at every lock, and that is not the tray going (eu-desk `ScreenLock`).
   (eusync did not ask until 2026-12-26 and came up at every unlock: docs/EUSYNC_SPEC.md §20.)
5. **A start without a window** (`--hidden`: the login autostart, one app starting another) is a start into the
   tray. With the switch off, or no tray, the window opens. A start at login waits a minute for the desktop's tray
   before deciding, since the tray may come after the app.
6. **No notification stands in for an icon.** "It is still running" said once and then nothing is what this rule
   ends.
7. **A helper a program starts for its own work** (eumessages' windowless browser page and Signal program for the
   services it is linked to) is that program's part: named in its settings, started and ended with it, never left
   behind.

**What became of the old way** (eumessages, `StayChoice.wanted`). Only a choice of the person's own turns the tray
switch on: "keep listening" set by hand (the old setting was written only when its switch was pressed; left alone
it was on by default, which is nobody's choice) or Start with the computer switched on. Someone who merely closed
the window under the old default gets the switch off, and a notice in the window, the family's quiet chip, that
stays until they press OK or swipe it away: eumessages now closes when its window is closed, and where the switch
is. Someone who had switched it off, and someone new, are told nothing.

**The one component.** eu-desk `StayTray` (`StayTray.kt`): the icon from the app's own mark (bitone, `TrayMark`),
the menu ending with "Open <app>" and "Quit <app>", `closeHides` (true only while the icon is in the tray), and
the watcher that brings the window back (`TrayGone`). eumessages (`Stay.kt`) and eusafe (`SafeStay.kt`) use it.
The tray apps are eusync and eusafe (always, while they run), euweather (until switched off) and eumessages (only
by its switch), and no others. A program with a state to show hands `StayTray` its picture, its tooltip and its
menu's first lines, all made from one value (eusafe: `SafeTray`).
euweather and eusync were built before it and keep their own code for the same rule (euweather-desktop `Main.kt`,
eusync-desktop `DeskTray.kt`); a new app that stays uses `StayTray`.

**Closed is GONE** (Jim, 2026-12-25: "euinstaller i closed and reopned but still saus waiting to be closed"). Closing the
window had worked and the program had finished its work, and yet its process stood there for two days: Java's own exit had
frozen. Read from the released package's own threads, which froze by itself once in about 160 closes on the invisible
desktop: a window has just gone; Java's X11 thread asks the X server about it, is told "no such window", and libX11 calls
Java's handler with the display's lock held; at that moment Java leaves and stops every thread for good, that one inside
the handler; the graphics library's last step (libGLX) then waits for that lock for ever. Read in euinstaller; every
desktop program of ours stands on the same parts. eu-desk **`EndSure`** ends it, for every program with a `FamilySocket`:

- the last thing before Java's exit is to take the window kit's own lock and keep it: nobody is inside the X library then
  (the root build file opens `java.base/java.lang` and `java.desktop/sun.awt` to the packages for it);
- for any other exit that never finishes, the kernel ends the process ten seconds after the leaving work is done
  (alarm(2)). **What is being saved is never cut off**: while a shutdown hook runs, the alarm is put off, up to two minutes;
- a Quit still not over after 15 seconds (`EndSure.leaving`) leaves through Java's exit, hooks and all;
- a leftover of an older version is ended by the next start of that app (eumessages asks before it gives way to its lock), and by euinstaller when an update waits for an app
  that answers nobody. Only this account's own, that app's own program file, and only once Java has stopped its timer
  thread, which it does after every shutdown hook has ended; seen so twice, four seconds apart.

**Started again, something shows** (`FamilySocket`, `SelfWindow.asked`, `FamilyQuit.showed`): an app asked for by name whose page stands
behind another tab in another app's window comes home to a window of its own; one that says yes and still shows no window
eight seconds later is asked to quit, and the start that asked goes on in its place.

**Brought forward, it hears the keys** (2026-12-26, seen by the eureferences walk): a window comes to the front by
`SelfWindow.front(window)` and no other way: the keyboard goes back to the part of the window that last had it. Asked of
the window itself (`requestFocus()` on the frame), the frame takes every key and the page none, until something in it is
clicked: eusync, euhome, euview, euweather, eumessages, eubooks, euinstaller, eureferences and eucalendar were deaf like that
after a second start (`EUT_WAYS=keys`, closesall.py).

**Asked to quit.** Every desktop program answers `quit` on its family socket by its own Quit (it saves what it
holds; eusafe locks and clears what it copied; never a kill), and its `hello` says whether it has a window and a
tray icon (eu-desk `FamilyQuit`). euinstaller uses both: a row whose update waits for the app says what is still
running ("eumessages is still running, with no window") and offers **Quit and update**; nothing is started
again, that is the person's, from the menu (docs/EUINSTALLER.md).

**Every program, as of 2026-12-23** (read from the code; "ends" means the process is gone):

| App | Closing the last window | What can stay with no window | What is seen while it does | How it is ended |
|---|---|---|---|---|
| eumeter | ends (every open editor saved first) | nothing. While a tab of its own stands in another family app's window, eumeter goes on to draw it; started to lend a tab and lending none, it ends after a minute. It has no tray icon, decided (Jim, 2026-12-23): closing eumeter ends it, and an alarm missed on the computer is meant, since it rings on the phone and the other devices | the tab, in that app's window | close that tab or that window |
| eusync | goes to the tray (as it always did: it is the carrier); with no tray it ends, also when it was closed before it knew | eusync, carrying | its tray icon; where the desktop has no tray, Java's plain icon; where even that cannot stand, the window opens, says that no tray icon can show, and closing it **quits** (was: minimised) | the icon's menu › Quit eusync |
| euhome | ends | nothing | | |
| eumessages | **ends** (was: stayed, unseen). With Settings › Where messages come from › "Keep listening in the tray when the window is closed" on and the icon in the tray: goes to the tray | eumessages listening, and with it the windowless helpers of the services it is linked to | its tray icon | the icon's menu › Quit eumessages; the gear › Quit eumessages |
| euweather | ends; with Settings › Tray icon on (it is, until switched off) and the icon in the tray: goes to the tray | euweather, renewing home's forecast about hourly | its tray icon with the temperature | the icon's menu › Quit euweather |
| eusafe | goes to the tray, locking by its own rules: as it was while eubrowser's filling, the SSH agent or the terminal command is on, locked where none is (unless the person set "Closing the window locks it" themselves), and locked from a page that holds the 24 words; where no tray icon can show, **ends**. Always in the tray while it runs, by Jim's word 2026-12-23 ("yes build it that way, icon always showing"); before that day it stayed unseen whenever eubrowser's filling, the SSH agent or the terminal command was on | eusafe, for eubrowser, ssh, the terminal command and its own quick unlock. Started by the quick-find key alone on a desktop with no tray: under a minute more, until what was copied is cleared, then it ends | its tray icon, which says locked or unlocked (the mark, and a dot when unlocked), with Unlock… or Lock now in its menu (docs/EUSAFE.md §14.35) | the icon's menu › Quit eusafe |
| eutime | ends | nothing: a timer or alarm of eutime's own rings on the computer only while eutime is open | | |
| eucalendar, eubooks, eureferences, eustudio, euinstaller | ends | nothing (their one page lent to another family app's window is drawn there) | | close it there |
| eufiles | ends | nothing. Started to lend a folder, or by the bus in GNOME Files' place, with no window: it ends once nothing is lent, and after a minute if nothing ever was (**was: stayed for good**) | the folder, in that app's window | close that tab |
| euview | ends (a document with unsaved changes asks first) | nothing; started to lend a tab and lending none, it ends after 20 s | | |
| eubrowser | Firefox's own: the last window closed ends it | nothing of ours. `--for-eumessages … --headless` is eumessages' helper (rule 7) and ends with eumessages | | |
| eumail | Thunderbird's own: closing the main window ends it (its questions first) | nothing of ours | | |
| eutube | ends (a window on YouTube's page in eubrowser's engine; `--tv` is a window too) | nothing of ours | | |
| euoffice | Collabora's own: the last document closed ends it | nothing of ours | | |

Not apps, and they show nothing: `eu-updates-fetch.timer` (once a day, and a quarter of an hour after the
computer starts: `eu-apply-updates fetch` downloads newer builds, then exits) and `eu-updates.path` →
`eu-updates.service` (only while an update is staged: a small root script that looks every two seconds whether
the app has been closed, puts the update on, and exits when nothing waits). "sudo eu-apply-updates fetch off"
switches the daily look off; euinstaller › Settings › Update by itself is the same switch.

**One app starting another without a window.** eumeter starts eusync (`EusyncCall`, Settings › "Launch eusync
with eumeter") and eusafe starts eusync when the vault is to be carried: eusync is in the tray from then on.
eumeter's bell starts eumessages ("Start eumessages", `DesktopBell`): eumessages opens its window unless its
tray switch is on and the icon shows. Nothing starts eusafe, euweather or eumessages unseen.

**The check** (`scripts/check-family-look.py`, kind `unseen`, §21): a desktop module with no tray icon in which a
line starts it with `--hidden`, puts its window away, or marks its window not wanted. What is left is excused
line by line in `scripts/family-look-allow.txt` with the reason nobody is left hunting (a tab standing in
another app's window; a line that starts another program, which has a tray).

**Every program, every way** (2026-12-25): `EUT_PLAY=closesall eushell/tests/run.sh` closes each of the fourteen packaged
Java programs right after its start, after a while, by `quit`, after a second start, after it could not run for a while, with its tab
in euhome's window (that window closed; the tab's own ✕; behind another tab and started again), with a guest tab in its
window, with a tray, and with what froze euinstaller made certain (`closes_xerror.c`, `closes_frozen.c`), and fails when a
process is left that has no icon in the tray. EUT_ONE and EUT_WAYS pick programs and ways.

Before and after, on the invisible desktop, no tray unless said (what the released packages of 2026-12-25 did, then these):

| Way of closing | The released packages | With this |
|---|---|---|
| after a while; started twice; could not run meanwhile; its page or tab closed in euhome; a guest tab in it | gone within a second or two, but eumessages and eusync stayed every time (the 23 December rule was not in that release) | all fourteen gone, eusafe's page and guest ways not being there (it lends no tab and takes none) |
| with a tray | eumessages stayed with no icon; eusync and euweather in the tray, eusafe ended | eusync, eusafe and euweather in the tray, the others gone; eumessages gone with its switch off, in the tray with it on |
| its tab behind another in euhome, started again | nothing showed: eusync, eutime, eucalendar, euweather, eumessages, eubooks, euinstaller, eureferences | every one shows |
| the X server's "no such window" at the last moment | process left behind: euinstaller, eutime, eucalendar, euhome, euview, eusafe, eubooks, eustudio, eumeter (eufiles, euweather and eureferences got through it the once each was tried) | gone by its own exit |
| an exit that never finishes, whatever the cause | stays (tried on euinstaller and eutime) | ended after ten seconds |
| a leftover frozen before, then a new start | its lock kept a new eumessages from ever showing | cleared, and the window opens |

Not tried: Jim's own session, a real computer's sleep (the programs were stopped for twenty seconds and woken), the real updater
behind "Update and open again" (a stand-in), a long job under way in each program, KDE or any desktop but GNOME.

**Seen running** (2026-12-23): `EUT_PLAY=closes eushell/tests/run.sh` starts the packaged eumessages and eusafe
on an invisible GNOME desktop of their own (Ubuntu's tray extension, an empty home, no network) and closes their
windows as the ✕ does: 31 of 31. Closing quits and the process list is empty; with the tray chosen the icon is in
the bar, closing goes there, the menu's Open and Quit do what they say; the tray switched off brings the window
back; `--hidden` with the switch off opens the window; the old default leaves the switch off and the window says
what changed until the notice is put away, while the old switch set by hand becomes the tray switch; `quit` on the
socket ends it. Not tried: Jim's own session, a real login, KDE or any
desktop but GNOME, euinstaller's button against the real helper (its test uses a made-up app).

**What a machine cannot see**: whether the desktop really drew the icon. The state comes from the tray's own
watcher on the session bus (a watcher holds the item: "in the tray"); a watcher that takes the item and draws
nothing would be believed.
