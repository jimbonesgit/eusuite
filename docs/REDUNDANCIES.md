# Redundancies across the eu family — 2026-11-17

What is built twice, whether that is a problem, and what to do about it.
Surveyed from the code on 2026-11-17; nothing was built or run. The working
tree was being edited by other sessions at the time, so line numbers are
approximate.

The rule (Jim): **trim duplicated code and data, never features.** Grids
and in-app data pages belong in every app, on shared code, with the same
rows offered to eumeter. Basics offer a choice of app and never force a
family one. `docs/INTEGRATION.md` §10 states the same rule and lists the
concept-level overlaps (reminding, people, device identity, focus modes);
this document does not repeat those. It adds the notes question, the
file-level evidence, sizes and an order of work.

Size: **S** under a day, **M** a few days, **L** a week or more.

---

## 1. Notes: three places to type text

### What exists

| Place | What it is | Code | Editor |
|---|---|---|---|
| **eumeter notes** | The record's notes: standing notes, quick notes, to-dos; versions, tags, three-way merge, sync | phone `app/.../ui/screens/note/NoteEditorScreen.kt` (1633) + `NoteEditorViewModel.kt` (984) + `TodoEditorScreen.kt` (911); desktop `desktop/.../ui/StandingNotesScreen.kt` (2719) + `TodoEditorPane.kt` (556); shared `ui-core/.../ui/note/` (`NoteMarkdown.kt` 1189, `NoteEditing.kt` 346, `MergeReviewView.kt` 340) | live markdown, toolbar, to-do rows |
| **File editor** (euview; reached from eufiles) | Edits a text *file* where it lies; no history, no record | `ui-core/.../ui/files/FileEditor.kt` (237) + `TextEdit.kt` (76). Only euview wires it (`euview/.../ViewActivity.kt:97`, `FilePlatform.save`); eufiles hands files to euview; eumeter never calls it | plain monospace `BasicTextField` and Save; markdown is *rendered* through `NoteMarkdown.kt`, which euview copies in at build time (`euview/build.gradle.kts:65–75`) |
| **eulock "Note"** | A vault entry of `kind = "note"`: title, free text, custom fields, sealed | `eulock-core/.../Entry.kt:48` (`KIND_NOTE`); `eulock-ui/.../VaultScreens.kt` ("+ Note" :133, hint :137, label :161, form :273–294); import maps other managers' secure notes onto it (`Import.kt:164,242`) | a plain `OutlinedTextField`, `minLines = 8` |

Two facts change how this looks:

- **eulock's note kind is almost no code.** A login and a note are the same
  entry shape; every login already has a free-text `notes` field. The "note"
  is a flag that hides user, password and address, makes the text box
  taller, and keeps the entry out of filling (`Matching.kt:38`,
  `Bridge.kt:159,196` take logins only). There is no second editor to
  delete. What feels wrong is the *wording and the invitation*: a "+ Note"
  button and "Add a login or a note" present eulock as a place to keep
  notes, beside eumeter.
- **The file editor and the note editor do different jobs** (a file on disk
  against a row in the record with history and merge). They should share
  their editing parts; they should not be merged into one screen.

### Options for eulock

| | What changes | Code cost | Existing vault notes | Verdict |
|---|---|---|---|---|
| **(a) Drop the kind entirely**: every entry is a login with a notes field; real notes live in eumeter and eulock locks them | Remove `KIND_NOTE`; import turns secure notes into logins without a password | S to write, but it touches the sealed format, `Recover.java`'s output, filling and import tests | The vault is append-only: each note must be re-written as a new `login` version (history grows, old versions still say `note` for ever). Password-less "logins" then appear in fill lists unless a new rule hides them — which is the kind flag again under another name | Not recommended |
| **(a′) Keep the entry, stop calling it a note** — *recommended* | The kind stays in the format. In the screens it becomes **"Other secret"** (recovery codes, PINs, licence keys, the Wi-Fi password): "+ Login", "+ Other". It never gets formatting, tags, folders or an editor. eulock's README and docs say: notes live in eumeter; eulock *locks* them (rooms, then the record, EULOCK.md §8.5–8.7) | S: about ten lines in `VaultScreens.kt`, the category word in `Import.kt:255`, doc wording | None. `"kind":"note"` stays as the stored value, so old eulock builds and `Recover.java` read new entries unchanged | **Do this** |
| **(b) Keep "secure notes" and give them the shared editor** | eulock compiles `ui-core/.../ui/files` and `NoteMarkdown.kt` | M, and it adds eumeter's largest UI code to the one app that should stay small enough to audit | None | Not recommended: it makes eulock a second notes app, which is the thing that feels wrong |
| **(c) As is** | Nothing | None | None | The weirdness stays, and the next request will be "notes in eulock need markdown" |

**Recommendation: (a′).** eulock holds *secrets that are not logins*, as every
password manager must (their exports contain them, and a recovery code has
no business in a record that syncs in plain files today). It does not hold
*notes*. The protected-notes feature Jim describes — eulock as the lock on
eumeter's record — is EULOCK.md §8.5 (encrypted rooms) and §8.7 (the main
record): there the note stays an eumeter note, edited by eumeter's editor,
and only its storage is sealed. Until those are built, eumeter keeps saying
what EULOCK.md §9 already says: nothing truly sensitive in a record yet.

A later, optional bridge that fits the same shape: "Move to eulock" on an
eumeter note that turns out to be a secret (one-way, the note is removed
from the record). Not needed now.

### The file editor and eumeter's editor

Justified as two screens; three real duplications inside them:

| Duplication | Where | Do | Size / risk |
|---|---|---|---|
| The formatting toolbar exists twice | phone `NoteEditorScreen.kt` ~1378–1500 (inline, own `ToolbarButton`) vs `ui-core/.../note/NoteEditing.kt:251` `NoteFormattingToolbar` (desktop only) | Phone uses the ui-core toolbar; "View source" becomes a parameter | S / low |
| `InlineLineEditor` twice | `app/.../note/TodoEditorScreen.kt:898`, `desktop/.../TodoEditorPane.kt:544` | Move to `ui-core/.../note/` | S / low |
| Markdown files are edited as bare monospace in euview while eumeter has live markdown | `FileEditor.kt` vs `NoteMarkdown.kt` `LiveMarkdownTransformation` | For `.md` only, let `FileEditor` take the same transformation and toolbar through `FilePlatform` (euview already receives `NoteMarkdown.kt`). One markdown editing manner in the family | M / medium: caret and ZWSP rules in the note editor were hard-won; keep it opt-in per kind |

Two loose ends in the same area:

- `FilePlatform(...)` is constructed only in euview, so **eufiles and
  eufiles-desktop show markdown raw** if they ever show a file themselves,
  and `FileViewers.kt`'s header says "shared by eumeter on both platforms"
  while eumeter never calls it (FILES_ROADMAP §6 step 6 is open).
- **To check:** a standing note's `standing-notes/*.md` projection is a file
  euview can open and edit, and `RecordView.kt:16` says projections are
  never read back by eumeter. An edit made there would be lost at the next
  projection. Either euview refuses to edit inside a record's projection
  folders, or it hands the note to eumeter. Not verified by running it.

---

## 2. Overlapping features

| Area | What exists where | Duplication? | Recommendation | Size / risk |
|---|---|---|---|---|
| **Browsing files** | eufiles + eufiles-desktop on one `FilesManager` (`ui-core/.../filesmanager/ManagerUi.kt`); eumeter cabinets with a `folderLink` list files through the same ui-core views over eufiles' inventories (`FolderLinkViews.kt`) and open them in eufiles (`HomeScreen.kt` `openInEufiles`; desktop `openInEufilesDesktop`) | No — the model case of one code, three uses. But there are **two `FilesHost` models of a linked folder** (phone `Library.kt` + `Saf.kt`, desktop `DesktopLibrary.kt` 846) | Leave; fold the linked-folder model into `files/core` when either side is next touched | M / medium |
| **Opening a file** | Linked-folder files: eumeter → eufiles → euview. **Drawer files in the record take a second road**: phone `openCabinetFile` (`HomeScreen.kt` ~5647) straight to the system chooser; desktop `CabinetOps.kt:1026` xdg-open. Desktop has no euview at all | Yes, small: two opening paths, and the phone's has its own `humanSize` | One `openFile()` per platform: the person's chosen opener, euview listed among the choices | S / low |
| **Maps** | eumaps (`eumaps/web`) and euweather's map page (`euweather/src/main/assets/map/index.html`, hosted by `MapScreen.kt`). MapLibre itself is **one copy** (`eumaps/android/vendor-assets`, mounted by `euweather/build.gradle.kts:61`) | The library: no. Written twice: the asset-serving `shouldInterceptRequest`, the private origin, renderer-gone recovery, style URLs, the offline plain ground, attribution collapse (`eumaps/.../MainActivity.kt:166–203` vs `MapScreen.kt:118–130`) | A small `MapHost` Kotlin file beside the vendor assets, compiled into both the same way; one JS file for style list + plain ground + attribution | S–M / low |
| **Place lookup, saved places** | euweather: Open-Meteo geocoder + its own place list; eumaps: Nominatim, no list | Two lookups for two ends; saved places only once | INTEGRATION §5.2 (one family place list). Sign-off item | M |
| **Search** | Shared: cabinet search (`ui-core/.../cabinet/CabinetSearch.kt`) on both eumeter apps; `Catalog.search` for files in eumeter and eufiles; log search (`LogEngine.kt`). Separate: eumessages SQL `LIKE` twice (`Store.kt:540`, desktop `Store.kt:296`), eulock inline filter (`VaultScreens.kt:122–151`), eufiles' per-folder `contains` (`BrowseScreen.kt:206`), `QuickNotesScreen.kt:108`, eumaps `search.js` | The matchers differ for reasons (SQL, sealed entries, food knowledge). The **search field** and term-splitting are what is re-made | One `EuSearchField` + one `terms(query)` splitter in the family module; matchers stay | S / low |
| **Settings screens** | A separate scaffold per app (eumeter 1481 + desktop port 914; euview; eulock-ui; eumessages; euweather `MoreScreen`; eusync both). `Section` defined 4×, `SwitchRow` 4×, `Hint` 2× although `ui-core/.../files/EuFamilyParts.kt` already has `EuSection`, `EuSwitchRow`, `EuNavRow`, `EuTopBar` (used by euview only) | Yes: the rows, not the contents | Promote `EuFamilyParts.kt` to the family module; every settings screen uses its rows | M / low |
| **Colour and accent pickers** | `ColourPickerRow` twice (phone `ManageScreen.kt:2668`, desktop `MetricEditorScreen.kt:2046`) over one preset list; `HueWheel` shared, but the phone also has `HuePicker.kt`, `HueArcSwatch.kt`, `FavouriteColoursRow.kt` and desktop its own favourites; eumessages `ColourRow` + `Swatches` twice; euview a fixed `enum Accent`; `withAccent` 4× with different on-colour thresholds; hex parsing 3× | Yes | One `ColourPickerRow` + `withAccent` + hex parser in ui-core/family; eumessages and euview call them | M / low (visual check per app) |
| **"Find your folder"** | Android `OpenDocumentTree` + `takePersistableUriPermission` hand-rolled in eumeter (6 places), eufiles, eusync, eulock. Desktop zenity → kdialog → `JFileChooser` chain copied 4× (`desktop/.../App.kt:111`, `DesktopLibrary.kt:819`, `eulock-desktop/Main.kt:172`, `eusync-desktop/Main.kt:3632`). Every picker opens at the root; three apps ask separately where the eumeter folder is | Yes | `pickFolder(startAt)` per platform in the family module, starting at the folder already known. Whether apps *share* the answer ("the eumeter folder is here") is a placement decision | S / low for the picker; sign-off for sharing the answer |
| **Backup and recovery** | eumeter `BackupUseCase.kt` (5212) into its folder; eulock: 24 words + `vault/*.eulock` + `Recover.java`; eufiles "Back up with eusync" copies into the eumeter folder; eumessages and euweather have none | Different things; no code duplication. Naming trap: eumeter's `VaultImporter` (Obsidian "vault") beside eulock's vault | Leave. Rename eumeter's importer to `NoteFolderImporter` when next touched | S / low |
| **QR** | Scan: eumeter's basic launches another app (`AndroidWidgets.kt:577–590`); eusync uses Play Services' scanner (`MainActivity.kt:~3751`); eulock has an unimplemented `codeScanner` hook (`Model.kt:96`). Draw: ZXing twice (`eusync/Invite.kt`, `eusync-desktop/Main.kt:951`) | Scan: one implementation exists and a second is about to be written | eulock's scanner is the same call eusync makes — one `scanQr()` helper; note eulock has no internet and Play Services' scanner runs outside the app, which is the property wanted (Jim's call per EULOCK.md) | S / low |
| **Notifications, reminding** | eumeter's engines (`app/.../data/time/`), eumessages `Later.kt`, euweather `Background.kt`, eusync worker; channel get-or-create 4×; POST_NOTIFICATIONS asked 4 ways; notification-listener check twice (`Euhome.kt:80`, `NotifService.kt:90`) | Engines: see INTEGRATION §10.2 (eumeter owns reminding). Plumbing: yes | `ensureChannel()` + `askNotifications()` in the family module | S / low |
| **Widgets** | Android widgets: eumeter (Glance) and euweather (`Widget.kt`, with its own bitmap `sparkline()` redrawing the Meteogram). Two "widget choosers" (`app/.../widget/WidgetChooser.kt`, `euhome/WidgetPickActivity.kt`) do different jobs | No | Leave. The gap is the other way: eumeter's weather basic does not list euweather (`AndroidWidgets.kt:593`) | S |
| **Data pages** | eumeter `ui-core/.../data/MetricDataViews.kt` (`LineChart`, `BarChart`); eumessages `Mirror.kt` (own heatmap); euweather `Graph.kt`, `Climate.kt`, `Accuracy.kt` (meteorology-specific) | Mirror: yes, it should draw with the shared views. euweather's meteogram and box strips are a justified difference | Family chart primitives (axis, line, bar, heatmap, box strip) in one place; Mirror moves first. INTEGRATION §10.6 | M / low |
| **The people grid** | eumessages `Grid.kt` (290), "eumeter's panel grid, for people", written afresh beside `ui-core/.../grid/` | Yes | Stays as a feature; re-based on the shared grid | M / medium |
| **Clipboard** | Inline copy in about 15 files; clear-after-30 s only in eulock | Minor | `copy(text, sensitive)` in the family module; eulock's clearing becomes the `sensitive` path | S / low |

---

## 3. Duplicated code

| Piece | Copies | True duplicate? | Single home; others call it | Size / risk |
|---|---|---|---|---|
| **Palette and theme** | `ui-core/.../theme/Color.kt` (the source); re-declared in `desktop/.../ui/Theme.kt:57–71` though desktop depends on ui-core; `ui-core/.../files/EuFamilyTheme.kt`; eumessages `Theme.kt` ×2 (differ by one line); `eulock-ui/.../Theme.kt` (copied from eumessages); euweather `MainActivity.kt:67–100`; eusync `Theme.kt` + `eusync-desktop/Main.kt` (older values: ground `#0D0A08`, not `#14110E`); euhome inline (a third accent `#F6B73C`); `eumaps/web/styles.css`; an unused pair in `euview/.../ViewActivity.kt:326–335` | Yes, about ten; three had the same stock-bluish gap | `EuFamilyTheme.kt` is already the app-neutral one: move it to the family module, give it the accent as a parameter, delete the rest. eumaps' CSS variables generated from the same values by a script | M / low-medium (every app needs one look) |
| **Two accents** | amber `#D4860A`: eumeter, euview, eufiles, eusync, eumaps. orange `#FD5F3A`: euweather, eumessages, eulock, eubrowser | A decision, not a bug | Jim's call (first-run notes §4). With one theme source it is one line | — |
| **app/ and ui-core both compiled into the phone** | Identical but for the package line: `SatRule`, `HueButton`, `NoteButton`, `PostPulseChip`, `PulseArcCanvas`. Near: `GoalExpr` (4 lines), `GoalExprEvaluator` (33), `MetricConfigBridge` (29), `PulseButton`, `HueFieldCanvas`, `EumeterLogo`. **Drifted: `PeriodUtils` (218 vs 327), `Filing` (83 vs 65)** | Yes; goal and period drift is how phone and desktop come to disagree | Delete the `app/` copies of the identical ones now. For the drifted ones, diff, decide which behaviour is right, keep the ui-core one, cover with the existing tests | S for identical; M / **high** for `PeriodUtils`, `GoalExprEvaluator` (reset and goal semantics) |
| **Safe file write** | About twelve, with different suffixes, some fsync, some no fallback (`eulock-core/.../Vault.kt:132` is the most careful; `eusync-desktop/DeskPrefs.kt:46`; `DesktopStore.kt:1014`; euweather `Store.kt:171–199` three inline; eumessages unchecked `renameTo`). **Not atomic at all: `desktop/.../store/Prefs.kt:73` and `eufiles-desktop/DesktopLibrary.kt:56`** (identity and folder links) | Yes | One `atomicWrite()` in the family module, modelled on eulock-core's; fix the two unsafe writers first | S / low; the two unsafe ones are a data-loss fix |
| **Count wording** | `counted()` in `ui-core/.../files/FileSource.kt:133` and again in `eulock-ui/.../Settings.kt:228`; `plural()` in `eusync-core/.../ChangeSummary.kt:26`; `lines()` 3×; inline `if (n == 1)` in about 40 files ("1 items", "1 entries" were both first-run bugs) | Yes | `counted(n, one, many)` in the family module | S / low |
| **Fold** | `euweather/.../Fold.kt` (70) is the only general single disclosure; `ui-core/.../cabinet/FoldedGroups.kt` is a grouped chooser (different thing); about 50 inline `var more by remember`; `GoalPeriodExpander` copied phone/desktop | Partly | Move euweather's `Fold` to the family module as the family's "More"; adopt as screens are touched, no sweep | S / low |
| **Status bars** | `StatusBars` in `ManagerUi.kt:~285` (busy, problem, Undo, last note) is the richest; eusync `StatusLines` vs eusync-desktop `StatusLine` have diverged (red error on desktop, deliberately not on the phone); eumessages-desktop `Notice` | Yes | `StatusBars` becomes the family part; eusync's two adopt it | S–M / low |
| **Markdown** | One renderer (`NoteMarkdown.kt`), shared properly. A second small block parser for panel previews (`ui-core/.../panel/NotePanelContent.kt:295–325`); euview gets the renderer by a build-time file copy | Mostly clean | Leave the preview parser. Replace euview's copy step with a normal dependency once a family module exists | S / low |
| **Time and size wording** | `formatDurationSecs` 3× (two identical, one with different output under the same name); `agoText`/`ago`/`whenText` 4×; `humanSize` 2× (diverged); `dayLabel` 3× | Yes | One `EuFormat` object | S / low |
| **eusync screens written twice** | `ConflictsScreen.kt` (562) vs `ConflictsSection.kt` (565); `DevicesScreen.kt` (326) vs `DevicesSection.kt` (340) | Yes, a hand port | An `eusync-ui` source folder compiled into both, as `eulock-ui` is | M / medium |
| **eumessages phone and desktop** | Store (615 vs 336), Theme, Link (209 vs 226), Look, two hand-written schemas | A full fork; the largest in the family | `eumessages-core` (store, model, schema) + `eumessages-ui`; required before eusync can carry it (INTEGRATION §4) | L / medium. Its desktop side is being edited by another session now |
| **SAF helpers** | `eufiles/.../Saf.kt` (174) and `app/.../data/files/SafRecordAccess.kt` (41) query the same columns | Yes | One `Saf` in the family module (Android half) | S / low |
| **CSV, zip, conflict-copy names, single instance, X11 raise, autostart, desktop notification, QR drawing** | Counted in INTEGRATION §10.3 | Yes | The family module | M in total |
| **The mark** | Launcher vectors differ per app by design. The builders: `eumaps/art/build_icon.py` (838) is imported by path from `eubrowser/art` and `euview/art`; `euview/art/candidates3.py`/`4.py` loaded from eubrowser and eumessages; `col`/`circ`/`wrap` re-declared in four candidate scripts; about 60 `mark-*.xml` candidates left in art folders; `EuMark` twice (in the eumessages theme copy); no generator for the desktop PNGs except eubrowser's | Partly | Move the builder to `scripts/marks/` as the one library; delete candidate sheets for marks already chosen; add the desktop-PNG step | S / none (dev tooling) |

### Where a shared home can live

Today sharing is by compiling the same source folder twice (`ui-core` into
`app`; `ui-core/.../ui/files` into eufiles and euview; `eulock-ui` into both
eulock apps). eusync, euhome, euweather, eumessages, eumaps and eulock reach
none of it. The practical shape is the same trick once more: a
**`eu-family/`** source folder (theme, parts, fold, counted, format,
atomicWrite, pickers, channel helper), pure Compose with no eumeter types,
compiled into every app. It needs no new Gradle wiring beyond a `srcDir`
line per app, and eulock can take only the files it wants and still be read
whole. INTEGRATION §11 question 5 asks for agreement on exactly this.

---

## 4. Order of work

First: internal, no behaviour change, no decision needed. Last: moves where
something lives, so Jim decides.

| # | Step | Size | Risk | Needs sign-off |
|---|---|---|---|---|
| 1 | Make the two unsafe writers atomic (`desktop/.../Prefs.kt:73`, `eufiles-desktop/DesktopLibrary.kt:56`) | S | low | no |
| 2 | Delete the `app/` copies that differ from ui-core only by package line (five files) and the unused theme pair in euview | S | low | no |
| 3 | eulock: "Note" becomes "Other secret"; docs say notes live in eumeter (§1, option a′) | S | none to data | wording only |
| 4 | Create `eu-family/` with theme, `EuFamilyParts`, `Fold`, `counted`, `EuFormat`, `atomicWrite`; move the existing best copy of each, change nothing else | M | low | the module itself (INTEGRATION §11 q5) |
| 5 | Point each app's theme at it, one app per commit, a look at each; then the accent is one value | M | low-medium | which accent |
| 6 | Pickers and plumbing into it: `pickFolder(startAt)`, SAF helper, channel helper, `copy()`, `scanQr()`, QR drawing, CSV/zip | M | low | no |
| 7 | Note editing parts: phone uses `NoteFormattingToolbar`; `InlineLineEditor` to ui-core | S | low | no |
| 8 | Reconcile the drifted eumeter twins (`PeriodUtils`, `Filing`, `GoalExprEvaluator`, `MetricConfigBridge`): diff, pick, test | M | **high** | where behaviours differ, which is right |
| 9 | `MapHost` shared by eumaps and euweather | S–M | low | no |
| 10 | `eusync-ui` for Conflicts and Devices | M | medium | no |
| 11 | Colour picker, settings rows, status bars onto the family parts in eumessages, euview, eusync, eulock | M | low | no |
| 12 | Chart primitives shared; Mirror drawn with them | M | low | no |
| 13 | People grid on the shared grid | M | medium | no (already agreed it stays) |
| 14 | `eumessages-core` + `eumessages-ui` | L | medium | no, but wait for the session working there |
| 15 | Markdown files in euview edited with the note editor's manner; guard on record projections | M | medium | what euview may do inside a record folder |
| 16 | One opener choice for files (record drawer files included) | S | low | the default opener |
| 17 | One answer to "where is the eumeter folder" shared between apps | S | low | **yes** — an app learning another's folder |
| 18 | One family place list (euweather, eumaps) | M | medium | **yes** — where the list lives |
| 19 | One device identity, one people list, reminders handed to eumeter (INTEGRATION §10.2) | L | medium | **yes** — each moves data |
| 20 | Protected notes: encrypted rooms, then the record (EULOCK.md §8.5, §8.7) | L | high | **yes** — already his to stage |

Steps 1–3 can be done today. Step 4 unlocks 5, 6, 11 and most of the small
rows in §3; without it each fix has to be made ten times.

## 5. Not checked

- Nothing was run; "identical" and "diverged" are from diffs and line
  counts, not behaviour.
- The standing-note projection edit (§1) and whether eumessages-desktop
  ingests eumeter's own desktop notifications (INTEGRATION §10.5).
- eufiles vs eufiles-desktop backup hashing and the four desktop folder
  pickers were located, not diffed line by line.
- eubrowser's layer was only read for colours.
