# euoffice — the family's office

Started 2026-11-20. How the folder works (scripts, layer, where upstream
lives, the one rule): `euoffice/CLAUDE.md`. This file is the plan, the
decisions, the findings and the open questions. Background research:
`docs/EUOFFICE_RESEARCH.md`.

## 1. Decisions made (Jim, 2026-11-20)

1. **euview keeps light office editing** (OpenDocument.core, another
   agent's work). euoffice is the separate app for FULL editing; euview may
   offer "Edit fully in euoffice" — offered, never forced.
2. **Base: Collabora Office.** Jim: *"microsoft and zotero compatibility
   are huge. collabora seems more established and more responsive when
   i've explored both of them with explicit zotero support, so maybe that's
   superior unless finding another good reason for onlyoffice instead."*
   Setting up found **no strong reason against it** (§6 lists what was
   checked); one monorepo gives the phone app and the Linux desktop app.
3. **Internet allowed, not required.** *"most users it won't need internet
   but to get styles and future development it's not a hard line."* It
   works fully offline; every network feature is off until set up.
4. **Desktop is in scope now**: *"installed libreoffice/onlyoffice/
   collabora/wps all are used with pros and cons honestly, and none quite
   satisfy me — that is part of the need for euoffice."* The desktop
   euoffice is Collabora's Qt6 app from the same tree, with the same layer.

## 2. What euoffice is

Collabora Office (Collabora Productivity, MPL-2.0; its engine is
Collabora's branch of LibreOffice core) with a thin layer of ours:

- **Source:** one monorepo — Gerrit `gerrit.collaboraoffice.com/online`
  (canonical; `engine/` = the LibreOffice core, `browser/` = the editor UI
  in JavaScript, `android/`, `qt/` = the Linux desktop app, `ios/`,
  `macos/`, `windows/`, `wasm/`). Read-only mirror on GitHub:
  `CollaboraOnline/online.mirror`. `CollaboraOnline/online` on GitHub is
  only the issue tracker now. Release tags `coda-<version>-<n>` (the
  Collabora Office app releases) are on Gerrit only; `fetch.sh` resolves
  the tag there and fetches its single commit from the mirror, checking
  the hash.
- **Pinned release:** `coda-26.04.5.3-1` (commit 9a9894ea, 2026-11-04).
- **Phone:** a small Java shell (document browser, settings) around a
  WebView that runs the editor UI, talking in-process to the engine.
- **Desktop:** the same editor UI in Qt6 WebEngine (`coda-qt`), tabs, the
  new start screen ("backstage"), packaged by us as a .deb under
  `/opt/euoffice`.

## 3. The layer

**Upstream's own branding hooks carry most of it** (found while setting
up; this is why the patch set is tiny):

| Hook (configure) | What euoffice gives it |
|---|---|
| `--with-app-name` | `euoffice` (window titles, About, Qt's config folder `~/.config/euoffice`) |
| `--with-app-package-name` | `com.eumeter.euoffice` (Android application id) |
| `--with-vendor` | "the eu family (built on Collabora Office, LibreOffice technology)" — About's "supplied by" line |
| `--with-info-url` | Collabora's site (a true credit) |
| `--with-app-branding=euoffice/branding` | `branding.css` (colours), `branding.js` (name), `images/` (mark), `android/` (launcher icon `ic_launcher_brand`, family colours; upstream's Gradle `copyBrandFiles` copies it into the app's res) |

**Named patches** (each re-laid from upstream's text every release):

| Where | What | Why |
|---|---|---|
| `android/app/src/main/AndroidManifest.xml` | the FAMILY_SEAM permission, family `<queries>`, the seam provider, the link activity | the seam and eu:// links |
| `android/app/src/main/res/values/themes.xml` | `LibreOfficeTheme` takes the family amber + ground | native screens (document browser, settings) |
| `qt/DBusService.cpp/.hpp` | session-bus name `com.eumeter.euoffice` | with Collabora's name a second launch would hand files to an installed Collabora Office |
| `qt/coda-qt.cpp` | desktop file name and icon `euoffice`; two command-line texts | the window must belong to euoffice's menu entry and icon, not Collabora's |

**Layer-only files:** the phone seam provider and link activity (Java),
the desktop launcher, the desktop family door (`euoffice-family.py`), the
menu entry, icons.

### Colours (FAMILY_UI §1)

`branding.css` sets Collabora's CSS variables to eu-look's values, light
and dark: amber the one accent (`#8A5500` light / `#D4860A` dark), warm
grounds (`#F5EFE6` / `#14110E`), warm borders, family error red. Kept from
upstream on purpose: the per-kind tints (Writer blue, Calc green, Impress
orange — they tell the document's kind), and the document's own colours
(the page is the person's). Not seen yet: needs a build.

### The seam

- Phone `com.eumeter.euoffice.family` (FAMILY_SEAM): `hello`; `recent` →
  `[{"uri","name","kind","link"}]`, read from upstream's own recent list
  (SharedPreferences `EXPLORER_PREFS`/`RECENT_DOCUMENTS_LIST`). Names and
  addresses only.
- Desktop `$XDG_RUNTIME_DIR/eu/euoffice.sock` (eu-desk's protocol): `hello`,
  `status`, `show`, `recent` (from `~/.config/euoffice/RecentDocuments.conf`),
  `open` (file:// only). The door is a small Python program the launcher
  starts beside the editor; it leaves when the editor does. `show`/`open`
  go to the editor over its session bus (`activate`, `openFiles`).
- Links: `eu://euoffice/doc/<uri>?label=<name>`, `eu://euoffice/home`.
- `EuApps.EUOFFICE` added (eu-common); euoffice is in `TonesFamily.WITHOUT`
  (no tones of its own); eu-seam's `<queries>` lists it.

### Never forcing family apps

Upstream already does the right thing: links inside a document open with a
plain ACTION_VIEW (the person's default / the chooser), sharing uses the
system chooser. The layer adds no `setPackage` anywhere. The desktop entry
lists the office types so euoffice appears in "Open with"; it never makes
itself the default.

### Network, telemetry, updates

Checked in the source at the pinned tag: no telemetry and no update check
in the Android or Qt app. Things that reach the network, all opt-in or
person-initiated: Zotero (§4), the AI helpers (only with a provider the
person configures), opening a document from a remote server, the e-signing
service (eideasy, only when used), Help links (open in the browser), and
the Android "rate this app" prompt, which is compiled in only with
`--enable-android-google-play` (never passed). INTERNET stays in the
Android manifest (Decision 3).

## 4. Zotero

**How Collabora's Zotero works** (read in `browser/src/control/Control.Zotero.js`,
`ServerConnectionService.ts`, `qt/WebView.cpp`):

- It is a plugin in the editor UI that talks **directly to Zotero's web
  API** (`api.zotero.org/users/<id>/…`, v3) with **the person's own API
  key**, and fetches citation styles from `www.zotero.org/styles`.
- It switches itself on **only when a key is set** (`zoteroAPIKey` in the
  view settings; desktop: Options). No key = no Zotero menu, no network:
  exactly "optional, off until set up", with no change from us.
- **Not on phones:** upstream starts the plugin only when
  `!isSmallScreenDevice()` — tablets and the desktop get it, phones do not.
- **Interchange with Word/LibreOffice + Zotero desktop:** citations are
  stored as `ADDIN ZOTERO_ITEM CSL_CITATION {…}` fields (or reference
  marks/bookmarks), the same as Zotero's own Word and LibreOffice plugins,
  so a document moves between them and stays live (the code reads item
  URIs the way Zotero desktop writes them).
- The Qt app sets `LocalContentCanAccessRemoteUrls` so the page may reach
  api.zotero.org; nothing else is needed for the online path.

**Offline / local Zotero — possible, not there yet:**

- **Desktop, Zotero 7's local API** (`http://localhost:23119/api/`, turned
  on in Zotero › Settings › Advanced › "Allow other applications on this
  computer to communicate with Zotero"): it answers the same v3 paths with
  user id `0` and no key, and formats citations with Zotero's installed
  styles. Collabora's plugin hard-codes `https://api.zotero.org` (17
  places) and asks `/keys/<key>` for the user id, so using it needs a
  **patch** (a base-URL switch and user id 0 when "local" is chosen) — over
  the few-lines limit, so it waits for Jim's yes. Unverified: whether
  Zotero's local server accepts requests from the editor's page origin
  (it guards against browser pages); if not, the Qt side would forward
  them (a further patch).
- **Phone (and desktop without Zotero running): a picked Zotero data
  folder** (`zotero.sqlite`, read-only): euoffice would answer the same
  v3 paths itself from the database, with bundled CSL styles (MIT-licensed
  citeproc-js + the CSL style repository, CC BY-SA). Larger work: a stage
  of its own (§5, E4). euview already reads a picked Zotero folder
  (`euview/…/ZoteroData.kt`, another agent's work) — share that reading,
  don't write it twice (INTEGRATION §10.1).
- Styles offline: bundle the common styles (APA, Chicago, MLA, IEEE,
  Harvard, Vancouver) so even the online path works without
  `zotero.org/styles` once set up.

No request was ever made to Zotero's API while setting up.

## 5. Microsoft compatibility

**Fonts (metric-compatible, so docx/xlsx/pptx lay out as in Office):**

| Office font | Free match (same widths) | Licence | Bundled? |
|---|---|---|---|
| Calibri | Carlito | SIL OFL 1.1 | yes, phone and desktop (upstream) |
| Cambria | Caladea | Apache 2.0 | yes, phone and desktop (upstream) |
| Arial / Times New Roman / Courier New | Liberation Sans / Serif / Mono 2.1.5 | SIL OFL 1.1 | yes, phone and desktop (upstream) |
| Arial Narrow | Liberation Sans Narrow 1.07 | GPL-2 with font exception | yes (desktop; the phone takes `Liberation*`) |
| Georgia | Gelasio | SIL OFL 1.1 | **no** — the engine substitutes Times New Roman's match (wrong widths) |
| Segoe UI | Selawik (Microsoft) | SIL OFL 1.1 | **no** |
| Aptos (Office's default since 2024) | none known | — | no |

The engine builds with `--with-fonts` (desktop: all of LibreOffice's
bundled fonts in `instdir/share/fonts`; phone: upstream's Gradle copies
`Liberation*`, `Caladea-*`, `Carlito-*`, `Gen*`, `EmojiOne*`, `opens___`
into the APK). The engine's font table (`officecfg/…/VCL.xcu`) already
maps Calibri↔Carlito and Cambria↔Caladea. So the asked-for fonts are
bundled by upstream; euoffice adds nothing yet. Proposed (E2): add Gelasio
and Selawik (OFL) and their two substitution rows, as a layer-only font
folder and a configuration file beside the engine's.

**The fidelity knobs** (LibreOffice engine settings; all reachable as
configuration, so a layer can set defaults without patching code):

- **Default save format** per kind (`Setup/Factories/*/ooSetupFactoryDefaultFilter`,
  Options › Load/Save › "Always save as"): ODF or the Office formats.
  Collabora's apps save back in the format the file came in; on the phone,
  starting to edit an Office file asks whether to convert it to ODF
  (`requestForOdf`) — kept, it is the person's choice.
- **Warn when not saving in ODF** (`Common/Save/Document/WarnAlienFormat`).
- **Microsoft Office options** (Options › Load/Save › Microsoft Office):
  convert embedded objects (MathType↔Math, Word/Excel/PowerPoint objects),
  export character highlighting as highlighting vs shading
  (`Common/Filter/Microsoft/Export/CharacterHighlighting`), create Office
  lock files (`…/Import/CreateMSOLockFiles`) so Office users see the file
  is open.
- **Calc:** recalculation on load for Excel 2007+ files
  (`Calc/Formula/Load/OOXMLRecalcMode`: never / always / ask — "never"
  keeps Excel's cached results, the most faithful view); formula syntax
  (Calc A1 / Excel A1 / Excel R1C1).
- **Writer compatibility options** (Options › Writer › Compatibility; set
  per document by the docx import): printer metrics, spacing between
  paragraphs and tables, MS-Word-compatible trailing blanks, tab stops
  relative to indent, justified lines with manual breaks.
- **Font replacement table** (Options › Fonts) for a person's own
  substitutions; **embed fonts** in a document (File › Properties › Font)
  so it looks the same in Office.

## 6. Stages

| Stage | What | State |
|---|---|---|
| **E0** | Folder, fetch, layer (identity, colours, seam, links), install entries, mark candidates, this plan | **set up 2026-11-20**: fetch.sh run (470 MB, 4.2 GB on disk); both apply scripts laid cleanly on `coda-26.04.5.3-1` and re-laid as no-ops; the Java compiles against android.jar; the desktop door ran and answered. **Never built** |
| E1 | First builds (desktop .deb, phone APK), see it; mend the colours by eye; the remaining "Collabora Online" texts (§7) | waits on Jim running the builds |
| E2 | Fidelity defaults as a configuration layer (Gelasio + Selawik, OOXMLRecalcMode, Office lock files), Jim picks which | proposed |
| E3 | Zotero with the local Zotero on the desktop (patch, needs Jim's yes) | proposed |
| E4 | Zotero offline from a picked data folder (phone and desktop), shared with euview's reading | proposed |
| E5 | Family: euview's "Edit fully" hand-off, recent documents in eumeter / eufiles, eusync carrying documents | open |
| E6 | The mark Jim picks (E1–E8, `euoffice/art/mark-candidates.png`) → `art/lay_mark.py En` | waits on Jim |

### Checked for a reason against Collabora (none strong found)

- Licence MPL-2.0 (file-level copyleft; our layer files can stay ours).
- Source open and current: daily commits; release tags exist; the engine
  is in the same tree (no separate core to fetch).
- Branding is a supported, documented configure feature (the layer is
  small because of it).
- Costs that are real but expected: an engine build of hours per platform
  per release; INTERNET in the Android manifest (allowed, Decision 3);
  Zotero hidden on phone-size screens (upstream choice; §4).

## 7. Trademarks

- **Collabora** (policy at collaboraonline.com/trademark-policy): Collabora,
  Collabora Office, Collabora Online, CODE and the logo are Collabora's
  marks; **distributing a modified build requires removing them**; a
  descriptive use must not suggest more association than exists.
- **LibreOffice** (The Document Foundation's policy): "based on
  LibreOffice" / "derivative of" is allowed for modified software; the
  name and logo as a product name are not.
- So: the name is euoffice; About says "built on Collabora Office,
  LibreOffice technology" and links Collabora's site; the "Collabora Online
  server" texts about connecting to a server stay (true).
- **Known leftovers to remove before euoffice goes to anyone but Jim**
  (E1): the engine's own branding images (`--with-branding=icon-themes/galaxy/brand_cp`
  in upstream's distro config — Collabora's logos, rarely shown in the
  apps); a handful of editor texts ("Welcome to Collabora Online" in the
  onboarding tour, "…prevent Collabora Online from updating citations" in
  Zotero's unlink dialog); the engine's product name (`PRODUCTNAME`, from
  its `AC_INIT`: "Collabora Office" — appears in some dialogs; configure's
  `--with-product-name` sets it, untried). Changing English texts in the
  editor also changes their translation keys, so it is done per language
  or the translations are lost — a design point for E1.

## 8. Open questions for Jim

1. The mark: E1–E8 (`euoffice/art/mark-candidates.png`). E1 is laid as
   the placeholder.
2. Zotero local (E3) — may the layer carry the base-URL patch (~20 lines of
   upstream's plugin)?
3. Fidelity defaults (E2): which, if any, should differ from upstream —
   e.g. "never recalculate Excel files on load", Office lock files on?
4. Languages: the build is English-only unless Collabora's translations
   repository is fetched too (`gerrit.collaboraoffice.com/translations`,
   into `engine/translations`, plus `--with-lang`). Which languages?
