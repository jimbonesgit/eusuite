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
| `layer.py` | What the scripts share: identity (name, app id, vendor, info URL), `LANGS`, the engine files, the two patches both trees take (`lay_font_aliases`; `lay_simple_markup`, the one engine C++ edit: View Changes › Hidden keeps its change bars, Word's "Simple Markup", docs/EUOFFICE.md §14.1), and the `Tree` helper (patch from upstream's text, overlay, fail loudly). |
| `branding/` | **Upstream's branding hook.** `branding.css` (a light touch: the family's amber accent and the start screen's warm ground over Collabora's CSS variables, light and dark; the rest of the chrome stays upstream's), `branding.js` (the name, the sidebar closed by default, the routing of Zotero to the person's own Zotero on the desktop, and the gallery's Office twins), `images/` (the mark), `android/` (copied into the phone app's res by upstream's `copyBrandFiles`: launcher icon `ic_launcher_brand`, family colours), `desktop/hicolor/` (menu and window icons). |
| `android/apply.py` | Phone PATCHES: manifest (seam permission, family `<queries>`, provider, link activity, per-app languages from `LANGS`), the native screens' family colours (on `LibreOfficeTheme.Base`: start screen, toolbar, buttons, Settings), new documents as .docx/.xlsx/.pptx, the APK carrying Gelasio/Selawik, the font aliases and the thesaurus files, the show/hide-changes toggle in a phone's top bar; in the editor (`LOActivity`): the author name asked once before the first document, the .txt/.csv convert offer as .docx/.xlsx. |
| `android/layer/java/` | `EuofficeFamilyProvider.java` (the seam: `hello`, `recent`), `EuofficeLinkActivity.java` (`eu://euoffice/doc/<uri>`, `eu://euoffice/home`). Java, as the upstream app module is. |
| `android/layer/lib-java/`, `lib-res/` | Laid into the editor module (`android/lib`): `EuofficeAuthorName.java` (the "Your name" question) and `eu_strings.xml` (its texts and the "Use DOCX/XLSX Format" button; en, fr, ja, de). |
| `android/build.sh` | Lays, builds the engine (cross, arm64), the app, signs with the family key → `android/out/euoffice.apk`. Hours the first time. |
| `desktop/apply.py` | Desktop PATCHES: own session-bus name and desktop identity (else a second launch hands files to an installed Collabora Office), command-line texts, new documents as .docx/.xlsx/.pptx (templates keep their own format), the tour's and Zotero's "Collabora Online" swapped for the name at run time, and "local Zotero" (the plugin starts without a web key when local Zotero answers; the page may reach localhost:23119). Both scripts append the font aliases (`engine/fc_euoffice.snippet`) to the engine's fontconfig snippet (`layer.lay_font_aliases`). |
| `desktop/fetch_qt.sh` | Fetches the pinned Qt the desktop package carries where the system's is older than 6.6 (`../euoffice-collabora/qt`). |
| `desktop/layer/` | The launcher `euoffice` (passes upstream's `--edit`: existing documents open ready to edit), the family door `euoffice-family.py` (socket `$XDG_RUNTIME_DIR/eu/euoffice.sock`: hello, status, show, recent, open), the menu entry. |
| `desktop/build.sh` | Lays, builds the engine and the Qt6 app; after the engine, converts the template gallery to .docx/.pptx twins (step 4b, the engine's headless converter; `branding.js` points the gallery at them); packages `desktop/out/euoffice_<ver>_amd64.deb` (installs under `/opt/euoffice`). Hours the first time. |
| `engine/euoffice.xcd` | **The engine's defaults** (a configuration layer read beside the engine's own, laid into its `share/registry` by both build.sh): Microsoft save formats, no "keep format?" question, Office lock files, Excel formula syntax, Excel files recalculated on load, fallback-table rows (a backstop). No replacement-table rows: in this engine only "Always" rows apply and the apps never read the table (docs/EUOFFICE.md §5.3). |
| `engine/fc_euoffice.snippet` | **The preferred font first, else the closest**: fontconfig aliases (Aptos → Selawik, Aptos Serif → Gelasio, Segoe UI → Selawik, Georgia → Gelasio …), placed after the named font so an installed one wins; appended to the engine's `postprocess/fontconfig/fc_local.snippet`. |
| `fonts/fetch_fonts.sh` | Fetches Gelasio and Selawik (OFL, pinned + sha256) beside the repo (`../euoffice-collabora/fonts`); both build.sh lay them into the engine's font folder. |
| `art/` | The mark: **E3** (Jim, 2026-11-20). `candidates.py` writes the sheet `mark-candidates.svg/.png` (E1–E8 beside the family) and each as `mark-En.xml` + `mark-En-512.png`; `lay_mark.py E3` lays it into `branding/`. |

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
