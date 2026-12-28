# CLAUDE.md — euoffice

euoffice is the eu family's full office app: documents, spreadsheets,
presentations, on the phone AND the Linux desktop. **It is Collabora Office
with a thin layer of ours — built the way eumail is built from Thunderbird
and eubrowser from Firefox** (Jim, 2026-11-20: Collabora chosen for
Microsoft and Zotero compatibility; "internet allowed, not required";
the desktop "is a value item to develop"). euview keeps light office
editing (OpenDocument.core); euoffice is for everything beyond it.
Plan, stages, findings and open questions: `docs/EUOFFICE.md`.

## The one rule

**Upstream's code stays upstream's.** Everything of ours is a layer:

1. **The branding folder** (`branding/`) and **configure switches** — the
   name, app id, vendor line, colours, mark. These are Collabora's own
   supported hooks (`--with-app-name`, `--with-app-package-name`,
   `--with-vendor`, `--with-info-url`, `--with-app-branding`), so most of
   the layer edits nothing of theirs.
2. **Layer-only files** laid beside theirs (`android/layer/`).
3. **Small named PATCHES** (`android/apply.py`, `desktop/apply.py`), each
   starting from upstream's text at the release tag and failing loudly when
   a release moves it.

The patch set stays small and rebaseable; a change that needs more than a
few lines of upstream code needs Jim's sign-off first. That is what keeps
taking a new Collabora release one command (`fetch.sh <tag>`, then build).

## Unlike most eu apps

- **Not a Gradle module** of this repo; not in `settings.gradle.kts`.
- **Collabora's source is NOT in this repo.** `fetch.sh` puts it beside the
  repo: `~/Documents/GitHub/euoffice-collabora/src` (desktop tree) and
  `…/android` (a worktree of the same clone, for the phone: each tree builds
  its own engine in place). One commit, no history, at a pinned `coda-*`
  release tag. Disposable and re-fetchable. Never hand-edit those trees: the
  next apply re-lays every edit from upstream's text.
- Where the source lives (2026-11-20): Gerrit `gerrit.collaboraoffice.com/online`
  is the one monorepo (app + `engine/` = Collabora's LibreOffice core);
  GitHub `CollaboraOnline/online.mirror` is its read-only mirror (fast, used
  for the fetch); GitHub `CollaboraOnline/online` is only the issue tracker.
  Release tags (`coda-*`) exist on Gerrit only.
- **Internet: allowed, never required.** It works fully offline; network
  features (Zotero's web library, AI helpers, remote servers) are off until
  the person sets them up. No telemetry, no update check (none upstream).
- **Never force a family app**: links and sharing go through the system
  chooser / the person's default (upstream already does; keep it so).
  The desktop entry offers euoffice for office files; it never makes itself
  the default.
- **Languages**: `layer.LANGS` (en-US, fr, ja, de; Jim 2026-11-20). Adding one = one
  word there, `fetch.sh` (its translations), rebuild. docs/EUOFFICE.md §9.
- **Trademarks**: nothing we ship is called "Collabora", "Collabora Office",
  "Collabora Online" or "LibreOffice", or carries their logos — Collabora's
  policy requires a modified build to remove their marks; TDF's allows
  "based on LibreOffice". True credits stay true: About says it is built on
  Collabora Office, LibreOffice technology; texts about a *Collabora Online
  server* (connecting to one) stay. The name is **euoffice**, lowercase.
  Known leftovers are listed in docs/EUOFFICE.md §Trademarks.

## What is where

| Path | What |
|---|---|
| `fetch.sh` | Fetches/moves Collabora's source beside the repo (the pinned tag, `latest`, or the one named), and the translations of `layer.LANGS` (`../euoffice-collabora/translations`, linked into both trees as `engine/translations`). |
| `layer.py` | What the scripts share: identity (name, app id, vendor, info URL), `LANGS`, the engine files, the two patches both trees take (`lay_font_aliases`; `lay_simple_markup`: View Changes › Hidden keeps its change bars, Word's "Simple Markup", docs/EUOFFICE.md §14.1; `lay_citation_fields`: citations stay live for Zotero in Word, §4.3; `lay_pptx_fidelity`: the PowerPoint fidelity engine edits, one `t.patch` per file, items named as in docs/EUOFFICE.md §17.4 — new slides take the deck's layout, bullets, sizes and spacing; the symbol font cache; the export keeps bullet sizes, zero spacing, the master's text styles and the deck's font names), and the `Tree` helper (patch from upstream's text, overlay, fail loudly). |
| `layer_show.py` | Pass 13b (2026-12-01, docs/ROUND_2026-11-23.md): the show and the presenter's view as windows of their own (full screen on the screen chosen under Wayland, Exchange, Alt+Tab ids `euoffice-show`/`euoffice-presenter`, Present in Window), table row/column moves and row paste, row borders that reallocate, the animation list's box rows, new paragraphs joining a build, new slides after layouts the import could not name, Set Transparent Color; pass 13d: short paragraph builds shown open in the animation list, the chosen rows' build marked on the slide (`.uno:EuAnimBuild`, EuAnimBuildSection); pass 13e: the step viewer at the bottom of the animation pane (the slide as the show has it after each click, view only: docs/EUOFFICE_ANIM_STEPS.md); pass 13f: the step drawn as the show really has it (motion paths, emphasis end states), objects not shown not hit, the slide panel's pictures the slide as it is, and "Apply changes only to this step" (moves, colours, new objects kept to a click as animations; sd's `euanimstep.hxx`, svx hooks in svdmrkv/svdedtv/svdedtv1, the kit's preview paint in init.cxx). Its edits ride at the end of each upstream file's one list (`Tree.extra`, merged in desktop/apply.py with layer_mouse.py's). |
| `layer_mouse.py` | Pass 13 (2026-12-01, docs/EUOFFICE_MOUSE.md): the mouse and selection in the slide editor as PowerPoint's — the engine's pointer never over a handle, a chosen box's text is text and its edge the box (also while editing, handles kept), one handle frame for several objects with each framed, Shift/picture ratio, 18 px catch areas, snap shown as committed, overflowing text, nudges one undo step, paste in place, the right-click menu off the pointer, contextual tabs offered not switched to; pass 13c: the wheel turns the slides with nothing chosen (item 20); pass 13d: a click anywhere in the text being edited is the text's, also under a picture (item 21). The phone takes it too (2026-12-16); edits ride at the end of each file's one list (`Tree.extra`); engine edits are laid only once built here (`ENGINE_ON`). |
| `layer_board.py` | 2026-12-16 (docs/EUOFFICE_MOUSE.md §L): the area round the slide is drawn, scrolled to and worked in; the engine's busy wheel ends by itself. Desktop and phone. |
| `layer_crop.py` | 2026-12-16 (docs/EUOFFICE_MOUSE.md §M2): a picture cut to a shape keeps its whole picture: cropping it moves the cut, pulling out brings back what was cut, and the file holds both. Desktop and phone. |
| `layer_zoom.py` | 2026-12-17 (docs/EUOFFICE.md §20): the page stays on the screen while it zooms, loads and comes back: no grey bars, tiles of another zoom stand in, the wheel glides, the pinch follows the fingers (text and slides), a chosen zoom is kept. Desktop and phone. Checked by `tests/zoom/`. |
| `layer_comments.py` | 2026-12-17 (docs/EUOFFICE.md §20): on a phone a comment opens where it is touched, and one touch is one click. Phone only. Checked by `tests/phone/comments.sh`. |
| `layer_lend.py` | 2026-12-16 (docs/SHARED_TABS.md §33): a document's tab in another family app's window and back: the window's half, in Qt. The rules are the door's (`desktop/layer/euoffice-family.py`, `Lender`; `tests/lend/door.py`). Desktop only. |
| `layer_undo.py` | 2026-12-02 (Jim: undo back to the saved state takes the orb away): **the save point**. Writer has one upstream (sw's `m_UndoSaveMark`); Calc, Impress and Draw take it in sfx2's `SfxObjectShell::SetModified` (objmisc.cxx): the undo stack's top is marked (svl's `MarkTopUndoAction`) wherever the document becomes unmodified (save, load), and an undo or redo that lands on the mark makes it unmodified again (posted, after the request); a change with no new step at the mark takes the mark away, except while text is edited in a box (svx's svdedxv.cxx tells it: the edit's step comes when it ends; an edit that ends with no step is no change); a step taken while unmodified (Calc's load-time "Edit Drawing Style") moves it along. Writer: typing, overwriting or deleting right after a save starts its own step (it joined the saved one, and redo then called the document unchanged with the new text in it). Desktop only; edits ride in `Tree.extra` like layer_mouse's. |
| `branding/` | **Upstream's branding hook.** `branding.css` (the family's colours over Collabora's CSS variables, light and dark: amber on everything interactive and on every loading bar and spinner, the per-kind tints too; the family's grounds and text for the chrome; 2026-11-23, "eu theme not collabora". The canvas spinner takes it through `layer.lay_eu_colours`, the desktop tab strip loads it by a patch, the phone's platform dialogs take `EuofficeDialog`), `branding.js` (the name, the sidebar closed by default, the routing of Zotero to the person's own Zotero on the desktop, the gallery's Office twins, and the References button when eureferences is installed), `branding-references.js` (the References panel from eureferences, loaded at the first press, docs/EUOFFICE.md §4.5; its look is in `branding.css`, the page refusing script-written styles), `images/` (the mark), `android/` (copied into the phone app's res by upstream's `copyBrandFiles`: launcher icon `ic_launcher_brand`, family colours), `desktop/hicolor/` (menu and window icons). |
| `android/apply.py` | Phone PATCHES: manifest (seam permission, family `<queries>`, provider, link activity, per-app languages from `LANGS`), the native screens' family colours (on `LibreOfficeTheme.Base`: start screen, toolbar, buttons, Settings), new documents as .docx/.xlsx/.pptx, the APK carrying Gelasio/Selawik, the font aliases and the thesaurus files, the show/hide-changes toggle in a phone's top bar; in the editor (`LOActivity`): the author name asked once before the first document, the .txt/.csv convert offer as .docx/.xlsx. 2026-12-08 (docs/EUOFFICE.md §19): 5g the page kept clear of the status bar, the navigation buttons and the keyboard (the bars' sizes asked for again after upstream's listener is set: the set-up comes late since 5f), 5h the comments button kept in a phone's bar while only looking, 5i the pinch (in `layer_zoom.py` since 2026-12-17). |
| `android/layer/java/` | `EuofficeFamilyProvider.java` (the seam: `hello`, `recent`), `EuofficeLinkActivity.java` (`eu://euoffice/doc/<uri>`, `eu://euoffice/home`). Java, as the upstream app module is. |
| `android/layer/lib-java/`, `lib-res/` | Laid into the editor module (`android/lib`): `EuofficeAuthorName.java` (the "Your name" question), `EuofficeTheme.java` (the theme choice told before a screen's context is attached, so the first screen of a process and its dialogs are dark unless Light was chosen; 2026-12-22), `EuofficeOpen.java` (a document from another app copied off the main thread with its progress, earlier copies removed, every failure a message; the unpacked engine files renewed after each update; 2026-11-27) and `eu_strings.xml` (its texts and the "Use DOCX/XLSX Format" button; en, fr, ja, de). |
| `android/build.sh` | Lays, builds the engine (cross, arm64), the app, signs with the family key → `android/out/euoffice.apk`. Hours the first time. |
| `desktop/apply.py` | Desktop PATCHES: own session-bus name, desktop identity and X11 instance name (else a second launch hands files to an installed Collabora Office, and under X11 the window is filed under Collabora's menu entry: docs/EUOFFICE.md §15.1), the Save As window proposing the document's own format with Office's first, command-line texts, new documents as .docx/.xlsx/.pptx (templates keep their own format), the tour's and Zotero's "Collabora Online" swapped for the name at run time, and "local Zotero" (the plugin starts without a web key when local Zotero answers; the page may reach the door at localhost:23129). Both scripts append the font aliases (`engine/fc_euoffice.snippet`) to the engine's fontconfig snippet (`layer.lay_font_aliases`). |
| `desktop/fetch_qt.sh` | Fetches the pinned Qt the desktop package carries where the system's is older than 6.6 (`../euoffice-collabora/qt`). |
| `desktop/layer/` | The launcher `euoffice` (passes upstream's `--edit`: existing documents open ready to edit), the family door `euoffice-family.py` (socket `$XDG_RUNTIME_DIR/eu/euoffice.sock`: hello, status, show, recent, open; and `localhost:23129/api/`, the person's Zotero read for the editor's page only, docs/EUOFFICE.md §4.2; and `localhost:23129/eureferences/`, the page's questions handed to `eureferences --editor` over a pipe, §4.5), the menu entry. |
| `desktop/build.sh` | Lays, builds the engine and the Qt6 app; after the engine, converts the template gallery to .docx/.pptx twins (step 4b, the engine's headless converter; `branding.js` points the gallery at them); packages `desktop/out/euoffice_<ver>_amd64.deb` (installs under `/opt/euoffice`). Hours the first time. |
| `engine/euoffice.xcd` | **The engine's defaults** (a configuration layer read beside the engine's own, laid into its `share/registry` by both build.sh): Microsoft save formats, no "keep format?" question, Office lock files, Excel formula syntax, Excel files recalculated on load, fallback-table rows (a backstop). No replacement-table rows: in this engine only "Always" rows apply and the apps never read the table (docs/EUOFFICE.md §5.3). |
| `engine/fc_euoffice.snippet` | **The preferred font first, else the closest**: fontconfig aliases (Aptos → Selawik, Aptos Serif → Gelasio, Segoe UI → Selawik, Georgia → Gelasio, Wingdings → OpenSymbol …), placed after the named font so an installed one wins; appended to the engine's `postprocess/fontconfig/fc_local.snippet`. |
| `fonts/fetch_fonts.sh` | Fetches Gelasio and Selawik (OFL) and TeX Gyre Adventor/Pagella/Bonum/Schola/Chorus (GUST; Century Gothic, Palatino, Bookman, Schoolbook widths), pinned + sha256, beside the repo (`../euoffice-collabora/fonts`); both build.sh lay them into the engine's font folder. |
| `tests/fidelity/` | **The PPTX fidelity harness** (2026-11-23, docs/EUOFFICE.md §17): `corpus.py` writes 35 decks + what their XML specifies, `probe.py` opens/draws/saves/reopens each in the built engine headless, `report.py` judges; `./run.sh [--fonts bare\|layer\|system]`, about 30 s; then `slideshow.py` (+ `slidelayers.cxx`, built against the engine's headers in seconds) draws every slide's slideshow layers headless as the app's slideshow asks for them and reports empty animated layers and videos with no address (§17.8); `EUFID_EMULATE=obj_as_content,next_master,master_styles` measures the new-slide engine patches through the API before a build; `results/` holds the before/after tables. |
| `tests/zotero/` | **Citations from the person's own Zotero** (2026-12-16, docs/EUOFFICE.md §4.2): `local.test.mjs` and `door.test.sh` (seconds, no build), `run.sh` + `roundtrip.mjs` (the built program with a stand-in Zotero in a closed network: cite, save, read the fields again). Never the person's Zotero, never zotero.org. |
| `tests/references/` | **The References panel from eureferences** (2026-12-19, docs/EUOFFICE.md §4.5): `door.test.sh` (seconds, no build: who the door answers, the helper starting and leaving with the door, the library never written), `run.sh` + `panel.mjs` (the built program, this tree's page files laid over the stage, a made-up library and paper in a closed network: check, Go to, Accept, cite, restyle, a live list, saved as Zotero's fields), `EUR_LONG=1 run.sh` + `long.mjs` (a paper past the editor's 60,000 letters). Needs `scripts/gb :eureferences-core:jar` first. Never the person's Zotero or documents.
| `tests/slidepanel/` | **The slide panel's checks** (2026-11-24, docs/EUOFFICE.md §18; the layer: `layer.lay_slide_panel`): `./run.sh`, about ten seconds, no build. `autoscroll.test.js` (the drag scroll's arithmetic, on the laid file, the tree's mocha), `slideclip.py` + `slideclip.cxx` (cut/copy/paste/move of slides in the built engine, headless, run as the kit runs it, one clipboard for every document as in the desktop app; item 14, copies never renaming the originals, counts with `EUOFFICE_ENGINE_BUILT=1` after the engine build), `dragsim.py` (dragging three selected slides in headless Chrome on the laid file; `--upstream` for upstream's). |
| `tests/recovery/` | **Crash-recovery copies a save has made needless** (2026-12-18, Jim: an Untitled saved as a file was offered at the next start as unsaved): `python3 saved.py`, seconds, no build. `layer_use.RECOVERY_SAME` (a copy is let go only when a file saved since holds the same parts by the zip's CRCs, dates and view left out) compiled alone against QtCore and run on made-up files, and the Save As edit in `desktop/apply.py` (the old appDocId's copy goes in `loaddocument`) checked on upstream's text and the laid tree. |
| `tests/phone/` | **The phone's editor without a phone** (2026-12-08, docs/EUOFFICE.md §19): `./run.sh` (the phone tree's built page) or `./run.sh --apk` (the page inside the built APK), about a minute, no build, nothing installed. The page runs in a private headless Chrome set up as a phone, with a made-up kit in place of the engine (`mock.mjs`): `phone.mjs` (every control on the screen and touchable, looking and editing, at two widths; comments listed, added to, resolved), `pinch.mjs` (two fingers: the page follows, the place stays; `--upstream` reports a build without the fix), `insets.py` (reads the laid `LOActivity.java`). It cannot show Android's bars, the keyboard or anything the engine draws. |
| `templates/blank_office.py` | **The blank documents a new document is a copy of** (2026-11-23), laid by both apply scripts (`layer.lay_blank_office`): a plain 16:9 deck of ours whose new slides have a title and a large bulleted box, and upstream's blank .docx / .xlsx with Word's and Excel's page (named edits). Run by itself it writes them to a folder to look at. docs/EUOFFICE.md §15.4. |
| `art/` | The mark: **E13r** (Jim, 2026-12-27: a paperclip launched up, its dots a trail behind; was E3, 2026-11-20). `candidates.py` writes the sheet `mark-candidates.svg/.png` (E1–E8 beside the family) and each as `mark-En.xml` + `mark-En-512.png`; `lay_mark.py E13r` lays it into `branding/` (also in place of Collabora's start-header logo, and `branding/engine/`: the engine's start picture and logos, put in the desktop package by `desktop/build.sh`). |

## The seam

Phone: `com.eumeter.euoffice.family`, FAMILY_SEAM (signature): `hello`,
`recent` (names and addresses of recent documents, never content).
Desktop: the same over the family socket, plus `show` and `open`.
Links: `eu://euoffice/doc/<uri>?label=…`, `eu://euoffice/home`.

## State

Set up 2026-11-20 against `coda-26.04.5.3-1` (9a9894ea, 2026-11-04);
`fetch.sh` was run (470 MB download, 4.2 GB on disk for both trees). Both
apply scripts were run against those trees and laid cleanly (twice: the
second run writes nothing). The layer's Java compiles against android.jar;
the desktop door was run and answered. Second round the same day (Jim's
decisions: mark E3, local Zotero, Microsoft compatibility first, en/fr/ja/de):
laid cleanly again on both trees; translations and fonts fetched and checked;
`euoffice.xcd` parses as XML. Third round the same day: the everyday flows
walked through in the source (docs/EUOFFICE.md §11–13: flows, Jim's
first-run checklist, risks) and the layer mended (.xcd read order, templates
keep their format, desktop "Open with", door `open`, per-app language on the
phone, engine product name); the .xcd keys checked against the engine's
schema; laid cleanly again. **euoffice has never been BUILT or run**: the
engine builds take hours and were not started, so the engine has never read
`euoffice.xcd` and the Zotero routing has never met a real Zotero. Fourth
round (2026-11-20/21, Jim: "all Microsoft compatibility to start" + the
family look): §6 items 1, 2, 3, 6, 7, 10 laid, 9 (Aptos) looked into and left
as options (no free metric twin); intro documents and the phone's
open-ready-to-edit wait for Jim (docs/EUOFFICE.md §6, §10). Laid cleanly
again on both trees; the layer's Java (app and editor modules) compiles
against android.jar. Still never built. Fifth round (2026-11-21, Jim):
track changes shown/hidden while recording (upstream's Review › View
Changes; a phone top-bar toggle added), the sidebar closed by default, the
look pulled back to a light touch, fonts preferred-then-closest via
fontconfig aliases, the phone kept view-first, Zotero's own sync named in
the docs (docs/EUOFFICE.md §14, §5.3, §4). Laid cleanly on both trees,
second run writes nothing. Still never built. Sixth round (2026-11-21,
Jim): the "Simple Markup" engine patch (hidden changes keep their margin
bars; the deletion case worked through, docs/EUOFFICE.md §14.1; menu names
stay upstream's) and the intro documents settled as ODF (§10). Laid cleanly
on both trees, second run writes nothing. The C++ never compiled; still
never built.

**Builds since 2026-11-24 run on the host** (Ubuntu 26.04: Node 22, Qt 6.10 with H.264/AAC, the
build tools installed by Jim); the 24.04 build root, the carried Qt and the Node copy below were
deleted that day. `build.sh` still fetches and carries a Qt only on a system whose Qt is older than
6.6, and uses `../euoffice-collabora/hostnode` only if it exists and the system has no Node.
The phone's cross configure must run under bash: 26.04's dash has `pipefail`, so upstream's
autogen.sh would otherwise pick it, and dash drops the arguments of `. get_config_variables`,
which leaves every `*_FOR_BUILD` setting empty. `android/build.sh` sets `CONFIG_SHELL` to bash
and reconfigures any configuration made under dash.

**First builds, 2026-11-22** (overnight, no sudo: in an unprivileged Ubuntu
24.04 build root beside the source, `../euoffice-collabora/buildroot/in.sh`,
which holds the build packages and a Node 22, since the release wants Node
20 or newer and 24.04 has 18).
- **Phone: BUILT.** `android/out/euoffice.apk` (`com.eumeter.euoffice`,
  arm64, family debug key). Engine about 70 minutes at 5 jobs. Two things
  it needed: the `pocheck` patch (`layer.lay_cross_pocheck`: upstream's
  cross build runs it but never builds it for the build machine) and
  `ANDROID_HOME` exported in `build.sh`. Never installed or run on a phone.
- **Desktop: BUILT** (`desktop/out/euoffice_26.04.5.3-1+eu1_amd64.deb`,
  about 465 MB). Collabora's Qt app needs Qt 6.6 or newer (`configure.ac`,
  and for real: `coda-qt.cpp` uses `QWebEngineUrlScheme::FetchApiAllowed`)
  and Ubuntu 24.04 has 6.4.2, whatever upstream's qt/README says. Jim
  left the choice to us (2026-11-22): the package CARRIES Qt 6.11.3, the
  line Collabora's own Flatpak brings (`desktop/fetch_qt.sh`, pinned; under
  `/opt/euoffice/lib/qt`, about 360 MB), and `build.sh` uses the system's Qt
  instead as soon as it is 6.6 or newer, so the carried copy goes away with
  a later Ubuntu. A Flatpak was weighed and left: a second install route,
  and a sandbox between euoffice and the family's files and socket. With
  the carried Qt comes `/etc/apparmor.d/euoffice` (`desktop/layer/
  euoffice.apparmor`): like Ubuntu's own QtWebEngineProcess profile it
  confines nothing, it names the program so WebEngine's sandbox may start.
  While we carry Qt, its security updates are ours: a new patch release =
  `QT_VERSION` in `fetch_qt.sh`, rebuild (minutes; the engine is not
  rebuilt). Started offscreen from the staged tree in an empty home: it
  came up and stayed up. Never installed, never seen in a window.

**The phone's look, second pass (2026-11-22 evening, Jim's answers 8 to 10).**
The editor's phone bar reads as a family bar, by CSS alone (`branding.css`):
way out first, undo/redo beside it, tools at the end, "More" last; Back,
Done, Undo, Redo, Add are the family's glyphs. The start screen's bar is flat
on the page with a divider, the new-document labels rounded, Settings on the
family ground with plain section names (`apply.py`, `branding/android/`).
Laid twice on both trees (second run writes nothing); the phone app rebuilt
and the APK carries the new CSS and resources (Gradle re-runs `make` in
`browser/` on every build, so a changed `branding.css` is always picked up).
Seen only in a static mock of the bar in headless Chrome; never on a phone.

**Round of 2026-11-23** (docs/EUOFFICE.md §15): the X11 instance name, the
Save As lists with Office's formats first (`layer.lay_office_first`, both
trees), our own blank documents (`templates/`), Collabora's last carried
logos replaced by the mark (`branding/images/collabora-office-white.svg`,
`branding/engine/`, both written by `art/lay_mark.py`). Laid twice on both trees
(second run writes nothing); the blanks opened and new slides added with the
engine built 2026-11-22, driven headless. **Not built**: neither package
carries any of it yet.

**The phone, usable (2026-12-08, docs/EUOFFICE.md §19).** Jim on the installed app: the Edit
button under the navigation buttons, no bar or menu, no comments, a glitching pinch. Causes: our
own 5f (2026-11-27) set the editor up after Android had handed out the bars' sizes, so upstream's
margins never applied and the page lay under the status bar and the navigation buttons (read, not
run); upstream hides the comments button while only looking (proven in the page); upstream's pinch
draws nothing until the fingers lift, then jumps a level and re-centres (proven in the page). Laid:
5g, 5h, 5i in `android/apply.py`, Undo/Redo's glyphs in `branding.css`; laid twice (second run
writes nothing). `tests/phone/run.sh` passes on the built tree and on the page inside the APK;
on the APK of 2026-11-27 its comment checks fail and `pinch.mjs --upstream` shows the jump.
**Phone: BUILT 2026-12-08** (`android/out/euoffice.apk`, the engine's two files changed by the
layer since 2026-11-27 with it). **Never installed; nothing of this was seen on a phone**: the
bars, the keyboard and a drawn page under a pinch are only seen there.
