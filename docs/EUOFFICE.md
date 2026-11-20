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

5. **The mark: E3** (Jim, later the same day) — the outlined page with
   its corner folded, holding a sheet's 3 × 3 grid of dots growing like
   the dial (`euoffice/art/mark-candidates.png`). Laid by
   `euoffice/art/lay_mark.py E3`.
6. **Local Zotero: yes** — *"local zotero would be awesome"* (§4).
7. **"All microsoft compatibility to start"** (§5): Office save formats,
   no "keep ODF?" question, Office-compatible options on, Gelasio and
   Selawik bundled with their replacement-table entries. Later the same day
   Jim asked for §6's Microsoft items (3, 6, 7, 9), the family look on the
   phone's start screen (10), and the two usability items (1, 2): §6 says
   what was laid and what waits.
8. **Languages to start: English, French, Japanese, German**, easy to
   extend (§9).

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
| `android/app/src/main/res/values/themes.xml`, `res/layout/activity_document_browser.xml` | `LibreOfficeTheme.Base` takes the family surface (toolbar, new-document buttons and labels), amber and ground; recent documents' names readable in dark mode; the ＋ button in the family surface; the About page's toolbar | native screens (start screen, settings). The start screen and Settings are themed with `.Base`, not the app's `LibreOfficeTheme`: the first round's accent on `LibreOfficeTheme` never reached them (found and moved 2026-11-20, §6.10) |
| `android/lib/…/LOActivity.java` (+ layer-only `EuofficeAuthorName.java` and `eu_strings.xml` in en/fr/ja/de) | the author name asked once before the first document (2 lines); the convert offer for .txt/.csv/.xlsb makes .docx/.xlsx and its button names that format (8 one-line edits) | §6.2, §6.6 |
| `qt/DBusService.cpp/.hpp` | session-bus name `com.eumeter.euoffice` | with Collabora's name a second launch would hand files to an installed Collabora Office |
| `qt/coda-qt.cpp` | desktop file name and icon `euoffice`; two command-line texts | the window must belong to euoffice's menu entry and icon, not Collabora's |
| `android/…/FileUtilities.java`, `LibreOfficeUIActivity.java` | new documents .docx/.xlsx/.pptx | Microsoft formats first (§5) |
| `android/lib/build.gradle` | the APK carries Gelasio, Selawik and the thesaurus files | §5, §9 |
| `qt/WebView.cpp` (+ upstream's blank Office files laid as desktop templates) | new documents .docx/.xlsx/.pptx; a document made from a gallery or intro template keeps the template's own format | §5 (an .odt template copied under a .docx name would be OpenDocument inside a Word name) |
| `android/app/src/main/AndroidManifest.xml` (+ `res/xml/eu_locales.xml`, written from `layer.LANGS`) | `android:localeConfig`: Android 13+ offers Settings › Apps › euoffice › Language | §9 |
| `browser/src/control/onboarding/OnboardingSteps.ts`, `Control.Zotero.js` | the tour's "Welcome to Collabora Online" and Zotero's unlink warning name euoffice at run time (translations kept) | §8 |
| `browser/src/app/ServerConnectionService.ts`, `browser/html/cool.html.m4` | "local Zotero": start the plugin when local Zotero answers; let the page reach localhost:23119 | §4.1 |

**Not patches, but ours:** the desktop launcher passes upstream's `--edit`
(existing documents open ready to edit, §6.1); `desktop/build.sh` step 4b
converts the template gallery to Office twins after the engine is built and
`branding.js` points the gallery at them (§6.3).

**Layer files beside the engine:** `engine/euoffice.xcd` (the defaults of §5)
and the two fonts, laid into the engine's runnable tree by both build.sh.

**Configure switches beyond the branding ones:** `--with-lang` (§9),
`--with-vendor`, and `--with-product-name=euoffice` for the engine (both
builds; 2026-11-20 third round): the engine's own dialogs say `%PRODUCTNAME`
("Collabora Office" otherwise). Set before the first build on purpose:
changing it afterwards reconfigures and rebuilds the whole engine.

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
person-initiated: Zotero (§4; local Zotero first on the desktop), the AI helpers (only with a provider the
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
- Upstream switches it on **only when a key is set** (`zoteroAPIKey` in the
  view settings; desktop: Options). No key = no Zotero menu, no network.
- **Not on phones:** upstream starts the plugin only when
  `!isSmallScreenDevice()` — tablets and the desktop get it, phones do not.
- **Interchange with Word/LibreOffice + Zotero desktop:** citations are
  stored as `ADDIN ZOTERO_ITEM CSL_CITATION {…}` fields (or reference
  marks/bookmarks), the same as Zotero's own Word and LibreOffice plugins,
  so a document moves between them and stays live.

### 4.1 The person's own Zotero, on the desktop (built 2026-11-20, Jim: "local zotero would be awesome")

Zotero 7 answers the same API on the same computer:
`http://localhost:23119/api/`, user id `0`, no key, once Zotero ›
Settings › Advanced › **"Allow other applications on this computer to
communicate with Zotero"** is on.

- **The routing is ours, layer-only** (`euoffice/branding/branding.js`):
  on the desktop app it asks Zotero once, while the page loads
  (`GET /api/users/0/items/top?limit=1&v=3`, a plain request with no custom headers, so no CORS preflight). If Zotero answers, **local
  wins**: every request the plugin makes to `api.zotero.org` goes to
  Zotero instead (`users/<anyone>` → `users/0`, the key dropped), and the
  plugin's "whose key is this?" (`/keys/<key>`) is answered in the page
  with the local library. Nothing leaves the computer.
- If Zotero does not answer: with a key set, the web API exactly as
  upstream; with no key, no Zotero (upstream's rule).
- **One named PATCH** (`euoffice/desktop/apply.py`, "local Zotero", two
  edits): `ServerConnectionService.ts` starts the plugin with
  `euofficeZoteroLocalKey()` when the person set no key (it returns a
  stand-in only when local Zotero answered), and the page's
  Content-Security-Policy (`browser/html/cool.html.m4`, `connect-src`)
  admits `http://localhost:23119` — upstream's policy allows `https:` only.
- The plugin's library id while local is `local` (what Zotero itself
  writes in unsynced items' URIs), so its "citations may be unreachable"
  notice stays quiet for documents made with Zotero's own Word/LibreOffice
  plugin from the same unsynced library; a synced library's documents
  (`users/<number>/…`) may show that notice once — harmless.
- Not covered yet: citation **styles** still come from www.zotero.org (the
  plugin's style list); without network, the style already set in a
  document keeps working. If Zotero starts after the document opened, the
  Zotero menu appears on the next document.
- **Unverified until built:** that Zotero's local API supports every
  request the plugin makes (`groups`, `collections`, `include=citation,bib`
  and `format=bib` with a `style`; Zotero's documentation says the local
  API formats with the styles installed in Zotero), and that Zotero
  accepts requests from the editor's page (next).

### 4.2 How to check that Zotero accepts the page's requests (CORS / origin)

The editor page is loaded from `file://`, so its requests carry
`Origin: null`. Zotero's local server guards against web pages; whether it
answers such a request, and with which CORS headers, decides everything.

1. Zotero 7 running, the setting above on.
2. From a terminal, as the page would ask:

       curl -si -H 'Origin: null' \
         'http://localhost:23119/api/users/0/items/top?limit=1&v=3' | head -20

   Good: `HTTP/1.1 200` **and** `Access-Control-Allow-Origin: *` (or
   `null`). A 200 without that header means the page's `fetch` is refused
   by the browser engine even though Zotero answered. A 403 means Zotero
   refuses page-like requests outright.
3. In euoffice itself: start it with `QTWEBENGINE_REMOTE_DEBUGGING=3311
   euoffice`, open `http://localhost:3311` in a browser, pick the document
   page, and in its console:

       fetch('http://localhost:23119/api/users/0/items/top?limit=1&v=3').then(r => r.status)

   `200` = local Zotero works as built. A CORS or network error = use the
   fallback.

### 4.3 The fallback if Zotero refuses the page: through the family door

`euoffice-family.py` (the desktop door, already running beside the
editor) would also open a loopback-only HTTP port (127.0.0.1, a fixed
euoffice port such as 23129) that forwards `GET /api/…` to Zotero
**without** the page's `Origin` and answers the page with
`Access-Control-Allow-Origin: null`. Only `GET`, only `/api/`, only to
`localhost:23119`, nothing written — a reader, not a general proxy.
`branding.js` would then try `LOCAL` = the door's port first, Zotero's
port second (one constant), and the CSP line would admit that port too.
About 40 lines in our own files; no further upstream change. Not built
until the check in §4.2 says it is needed.

### 4.4 Later: Zotero with no Zotero running (phone, or desktop offline)

A picked Zotero data folder (`zotero.sqlite`, read-only), answered by
euoffice itself on the same API paths, with bundled CSL styles
(citeproc-js, MIT; the CSL style repository, CC BY-SA). euview already
reads a picked Zotero folder (`euview/…/ZoteroData.kt`): share that
reading, don't write it twice (INTEGRATION §10.1). On phones the plugin
would also need upstream's small-screen gate lifted (a patch). Stage E4.

No request was ever made to Zotero's web API while building this.

## 5. Microsoft compatibility (Jim: "all microsoft compatibility to start")

### 5.1 Laid (2026-11-20)

| What | How | Where |
|---|---|---|
| New documents are **.docx / .xlsx / .pptx** | phone: the new-document names and the fallback extension; desktop: the start screen's templates and names (upstream's own blank Office files from `android/templates/`, laid as `browser/templates/TextDocument.docx` …) | PATCHES: `android/apply.py` §3, `desktop/apply.py` |
| **The template gallery as Office files** (desktop; §6.3) | each gallery template (7 Writer .odt, 23 Impress .odp) converted once, after the engine build, by the engine's headless converter into a .docx/.pptx twin; the gallery points at the twins | `desktop/build.sh` 4b, `branding/branding.js` |
| **Editing a .txt / .csv on the phone offers a .docx / .xlsx copy** (was .odt/.ods "Use ODF Format"; §6.6) | the offer's extension, save request and button ("Use DOCX Format" / "Use XLSX Format", en/fr/ja/de) | PATCH `android/apply.py` §5b |
| **Save as** offers Word/Excel/PowerPoint first ("Always save as") | `Setup/Office/Factories/*/ooSetupFactoryDefaultFilter` = `MS Word 2007 XML`, `Calc MS Excel 2007 XML`, `Impress MS PowerPoint 2007 XML` | `engine/euoffice.xcd` |
| **No "keep current format / use ODF?" question** | `Common/Save/Document/WarnAlienFormat` = false | `engine/euoffice.xcd` |
| **Office lock files** (Word/Excel users see who has the file open) | `Common/Filter/Microsoft/Import/CreateMSOLockFiles` = true | `engine/euoffice.xcd` |
| **Excel formula syntax** (`Sheet1!A1`, as Excel) | `Calc/Formula/Syntax/Grammar` = 1 (Excel A1) | `engine/euoffice.xcd` |
| **Excel files recalculated on load** (Jim, 2026-11-20: §6.7) | `Calc/Formula/Load/OOXMLRecalcMode` = 0 ("Recalc always"; upstream's default is 1, "never": show the results the file was saved with). Files from Google Sheets, generators or older Excel can carry stale or missing results; what the person sees and saves is the engine's own. Slower to open on big sheets. Key and value checked against `officecfg/registry/schema/org/openoffice/Office/Calc.xcs` (enumeration 0/1/2) and its reader `sc/source/filter/oox/workbookfragment.cxx`. .xlsx/.xlsm only; ODF files keep `ODFRecalcMode`'s default | `engine/euoffice.xcd` |
| **Writer compatibility matching Word** | Writer's compatibility options are per document and set by the .docx import; new documents now start from a .docx, so they carry Word's settings. No global switch needed. | (follows from the templates) |
| **Gelasio** (Georgia's widths, OFL 1.1) and **Selawik** (Segoe UI's, Microsoft's own fallback, OFL 1.1) bundled | fetched pinned + sha256 (`fonts/fetch_fonts.sh`), laid into the engine's `share/fonts/truetype` by both build.sh; the APK takes them (patch to `android/lib/build.gradle`); licences in the .deb under `/usr/share/doc/euoffice/fonts` | `fonts/`, both build.sh |
| **Replacement table** Georgia → Gelasio, Segoe UI → Selawik ("Always" off: a real installed Georgia still wins) + the engine's fallback table with the twins first | `Common/Font/Substitution` + `VCL/FontSubstitutions/en/{georgia,segoeui}` | `engine/euoffice.xcd` |

`engine/euoffice.xcd` is a configuration layer the engine reads beside its
own (`share/registry/*.xcd`, after `main`, and after `writer`, `calc` and
`impress` — optional dependencies added 2026-11-20: the engine reads .xcd
files in directory order, and the save-format entries it changes are created
by those three; read before them, the change was dropped without a word).
Every key was checked against the engine's schema (`officecfg/registry/schema`,
same tree): all exist with the types used. Defaults only, every one still
changeable in the editor's Options where upstream shows it. **Unverified
until built:** that the engine picks the file up in the apps (LibreOffice's
configuration reads every `.xcd` there; the phone's APK carries
`share/registry/**`), and that the replacement table is applied under the
apps' engine kit (the fallback-table rows are there for the case it isn't).

Already from upstream: Carlito (Calibri), Caladea (Cambria), Liberation
Sans/Serif/Mono (Arial, Times New Roman, Courier New), Liberation Sans
Narrow (Arial Narrow), on both phone and desktop.

### 5.2 The other knobs (left at upstream's, for reference)

- Options › Load/Save › Microsoft Office: converting embedded objects
  (MathType↔Math, Office objects), highlighting exported as highlighting
  or shading (`Common/Filter/Microsoft/Export/CharacterHighlighting`).
- Writer › Compatibility (per document): printer metrics, spacing between
  paragraphs and tables, Word-compatible trailing blanks, tab stops
  relative to indent.
- Embedding fonts in a document (File › Properties › Font).

## 6. Likely changes Jim may want

Ranked by how likely Jim is to want each after a first try (walking the
everyday flows, §11). Each is small unless it says otherwise.
**2026-11-20, fourth round:** Jim asked for 1, 2, 3, 6, 7, 9 and 10; each
says below what was laid (never built — see §13) and what waits for his
sign-off. The rest stay proposals.

1. **Open existing documents ready to edit (desktop).** Upstream opens a
   file read-only with an Edit button (`startreadonly`; only new documents
   and templates open editable). For a person double-clicking a .docx that
   is one click too many. One word in our launcher (`coda-qt --edit`, an
   upstream option, applies to every document of that run). The phone does
   the same (a pencil button on first open); changing that is a patch, so
   only if the desktop change is liked.
   **Laid (desktop):** the launcher passes `--edit` (unless `--readonly` is
   given). It holds for the whole run: files a later launch, the menu entry
   or the family door hand to the running window over the session bus open
   ready to edit too. The phone is unchanged (its own sign-off, §10).
2. **The phone's author name.** Comments and tracked changes made on the
   phone are signed "Guest User" until Settings › User Name is filled in
   (the desktop takes the account's real name). Either ask once, the first
   time a comment or change is made, or fill it from the family (the name
   eumeter knows) — a small layer change in the start screen.
   **Laid (phone), asked once BEFORE THE FIRST DOCUMENT, not at the first
   edit:** the engine takes the name once per app process, when the first
   document loads (`androidapp.cpp` keeps it in a `static` string), so a
   name asked at the first edit would sign only the next session's comments.
   A dialog "Your name" (field, OK / Not now; Back = Not now) before the
   first document opens; the answer goes into upstream's own setting
   (Settings › User Name). Not asked again, whatever the answer; not asked
   at all when a name other than "Guest User" is already set. A 2-line
   patch to `LOActivity.loadDocument` + layer-only `EuofficeAuthorName.java`
   and its texts (en/fr/ja/de). Upstream's own limit, unchanged: a name
   changed later in Settings applies from the next start of the app.
   Filling it from the family (eumeter's name) stays a proposal.
3. **Templates in Office formats too.** Blank documents are .docx/.xlsx/.pptx,
   but the desktop's template gallery (letters, CV, presentations) and the
   intro documents are OpenDocument files and now, correctly, stay .odt/.odp/.ods.
   Converting them once at build time with the freshly built engine
   (`soffice --convert-to docx …` in build.sh, laid as templates beside
   upstream's) would make every new document an Office file. Build-script
   work, no upstream edit.
   **Laid (desktop gallery):** `desktop/build.sh` step 4b, a **post-engine
   step** (it needs the engine just built): after `make install`, the
   engine's `instdir/program/soffice --headless --convert-to` turns every
   gallery .odt into .docx and .odp into .pptx beside it in the package,
   with a throw-away profile; the paths that converted are appended to the
   installed `branding.js` (`window.euofficeOfficeTemplates`), and
   `branding.js` (layer, loaded before upstream's `templates.js`) points those
   gallery entries at their twins. A template that fails to convert stays
   ODF with a line in the build log; no list (the phone, a failed step)
   = upstream's gallery. Upstream's code is not edited.
   **Left for Jim — the intro documents** ("Welcome to Spreadsheet",
   "Welcome to Presentation") stay .ods/.odp: their French/Japanese/German
   texts are an `l10n` stream the build adds into the ODF file and the
   editor applies when the copy opens (`create_l10n_intro_docs.py`,
   `kit/Kit.cpp`); a converted .xlsx/.pptx would lose it and open in English
   for everyone. Choose: keep them ODF (as now), Office files in English
   only, or (bigger) one converted file per language at build time.
   **Not on the phone:** its start screen has no gallery (＋ makes blank
   .docx/.xlsx/.pptx already).
4. **Share as PDF in one step on the phone.** Today: Export as › PDF → a
   save dialog (Documents) → share from the Files app. A share sheet straight
   after export is what people expect. A layer change in the native part
   (needs a patch: LOActivity's export result).
5. **Choosing the interface language inside euoffice on the desktop.** The
   phone now has Android's per-app language (§9); the desktop follows the
   session's locale (`LC_ALL` / `LC_MESSAGES` / `LANG` / `LANGUAGE`, in that
   order). A setting in our launcher (one file in `~/.config/euoffice`, the
   launcher exports the locale variables) would do it without an upstream edit.
6. **The phone's "convert to ODF?" offer** (editing .txt / .csv / .xlsb):
   offer .docx / .xlsx instead. Its button says "Use ODF Format" in every
   language, so it is a text change per language (or a new string), not
   just an extension.
   **Laid:** .txt → .docx, .csv → .xlsx, and the read-only .xlsb "copy"
   offer → .xlsx; the button is a new string, "Use DOCX Format" / "Use XLSX
   Format" (fr "Utiliser le format XLSX", de "XLSX-Format verwenden", ja
   "XLSX 形式を使用"; other languages show English). Title and message stay
   upstream's.
7. **Recalculate Excel files on load: "always"** instead of keeping Excel's
   saved results — safer when files come from other programs (Google
   Sheets, older Excel), slower on big sheets. **Laid** (`euoffice.xcd`,
   `OOXMLRecalcMode` 0; §5.1).
8. **Bundle the common citation styles** (APA, Chicago, MLA, IEEE, Harvard,
   Vancouver) so Zotero works fully offline (§4.4).
9. **Aptos** (Office's default font since 2024). **Looked for 2026-11-20,
   nothing laid: no metric-compatible free substitute exists.** Microsoft's
   Aptos is not OFL (it comes with Office / Microsoft's own download and may
   not be bundled); no OFL font is published with Aptos's widths (as Carlito
   is for Calibri, Gelasio for Georgia); nothing on this machine or in the
   engine's own font set (`external/more_fonts`) is one, and the engine's
   fallback table has no Aptos row (it falls to the generic sans). Nothing
   was downloaded. The options, for Jim:
   - **Leave it** (now): an Aptos document is drawn in the engine's sans
     fallback; line and page breaks may move; saving keeps "Aptos" named in
     the file, so it looks right again in Word.
   - **Map Aptos → Carlito** in `euoffice.xcd` (2 entries, like Georgia):
     Calibri's twin, close in feel, not in widths.
   - **The person's own Aptos**: on the desktop the engine should use fonts
     the person installed, so where Aptos is installed (this machine has it,
     `~/.local/share/fonts/microsoft/`) documents use the real one — to be
     seen on the first build. Never bundled by us.
   - Watch for a free metric-compatible Aptos; add it the way Gelasio was.
10. **Family colours on the phone's start screen** beyond the accent: its
    toolbar (`toolbar_background` #FFFFFF) and new-document buttons
    (`background_normal` #F5F5F5, `colorPrimary`) have no dark values
    upstream, so dark mode may show white/grey pieces there. Decide by eye.
    **Laid:** walking the layouts showed the start screen, its toolbar and
    Settings use `LibreOfficeTheme.Base`, not `LibreOfficeTheme` — so the
    first round's accent never reached them. The family colours now go on
    `.Base` (colorPrimary = family surface `#EDE5D8` / dark `#1C1815`, which
    paints the toolbar, the new-document buttons and their labels; accent
    amber; ground); the ＋ button takes the surface with its sign in the
    family text colour; the recent list's names follow the theme's text
    colour (were black: unreadable in dark); the About page's toolbar the
    surface. Upstream's colour names cannot be redefined from the branding
    folder (it is copied into the same res set: a duplicate resource), hence
    a patch of 5 named lines. Kept: the drawer's black header, the per-kind
    icons. Still by eye on the first build.
11. **Exceptions per document kind** (e.g. Word and Excel but ODF for
    presentations). One line per kind in `euoffice.xcd` and the templates.
12. **Office lock files off** for files in synced folders (a `~$name.docx`
    beside each open file may itself get synced around).
13. **English function names in Calc whatever the interface language**
    (`Calc/Formula/Syntax/EnglishFunctionName`) — for someone who knows
    Excel in English but runs euoffice in French or German. Excel itself
    translates function names, so the default matches a French Excel.

## 7. Stages

| Stage | What | State |
|---|---|---|
| **E0** | Folder, fetch, layer (identity, colours, seam, links), install entries, mark candidates, this plan | **set up 2026-11-20**: fetch.sh run (470 MB, 4.2 GB on disk); both apply scripts laid cleanly on `coda-26.04.5.3-1` and re-laid as no-ops; the Java compiles against android.jar; the desktop door ran and answered. **Never built** |
| **E0b** | Jim's decisions: mark E3; local Zotero (§4.1); Microsoft compatibility first (§5.1); en/fr/ja/de (§9) | **laid 2026-11-20**, clean on both trees; translations (≈200 MB) and fonts fetched and checked. **Never built** |
| **E0c** | Everyday flows walked through in the source (§11); layer fixes: .xcd read order, templates keep their format, desktop "Open with" (%F), door `open`, per-app language, About icon, links never dead, engine product name, two Collabora texts | **laid 2026-11-20**, clean on both trees (second run writes nothing); the Java compiles against android.jar. **Never built** |
| **E0d** | §6 items 1, 2, 3, 6, 7, 10 laid; 9 looked into (no free Aptos twin; options in §6.9) | **laid 2026-11-20**, clean on both trees (second run writes nothing); the layer's Java compiles against android.jar; build.sh's template step tried with a stand-in converter; branding.js's gallery rewrite run under gjs. **Never built** |
| E1 | First builds (desktop .deb, phone APK), see it; mend the colours by eye; check §4.2; the remaining "Collabora Online" texts (§8) | waits on Jim running the builds |
| E2 | The family-door fallback for Zotero (§4.3), only if §4.2 says so | waits on E1 |
| E3 | Whatever Jim picks from §6 | waits on Jim |
| E4 | Zotero offline from a picked data folder (phone and desktop), shared with euview's reading; bundled styles | proposed |
| E5 | Family: euview's "Edit fully" hand-off, recent documents in eumeter / eufiles, eusync carrying documents | open |

### Checked for a reason against Collabora (none strong found)

- Licence MPL-2.0 (file-level copyleft; our layer files can stay ours).
- Source open and current: daily commits; release tags exist; the engine
  is in the same tree (no separate core to fetch).
- Branding is a supported, documented configure feature (the layer is
  small because of it).
- Costs that are real but expected: an engine build of hours per platform
  per release; INTERNET in the Android manifest (allowed, Decision 3);
  Zotero hidden on phone-size screens (upstream choice; §4).

## 8. Trademarks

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
- **Done (2026-11-20, third round):** the engine's product name is
  euoffice (`--with-product-name`, both builds); the tour's first step and
  Zotero's unlink warning name euoffice. Those two keep upstream's English
  text as the translation key and swap the name at run time, so French and
  German keep their translations (they name "Collabora Online" too).
- **Known leftovers to remove before euoffice goes to anyone but Jim**
  (E1): the engine's own branding images (`--with-branding=icon-themes/galaxy/brand_cp`
  in upstream's distro config — Collabora's logos, rarely shown in the
  apps); Help › "Report an issue" opens Collabora's GitHub tracker; the
  phone's About links the version hash to `github.com/CollaboraOnline`;
  the phone engine's bootstrap says `ProductKey=Collabora Office` (never
  shown). Changing other English texts in the editor changes their
  translation keys, so use the run-time swap above or do it per language.

## 9. Languages (Jim: English, French, Japanese, German)

- **The list is one line**: `LANGS` in `euoffice/layer.py`
  (`en-US fr ja de`). Both builds pass it to the engine
  (`--with-lang`), and `fetch.sh` fetches exactly those languages'
  translations (Collabora's `translations` repository, branch
  `distro/collabora/co-26.04`, one commit, sparse: `source/<lang>`) into
  `../euoffice-collabora/translations`, linked into both trees as
  `engine/translations`. **To add a language:** add its code (LibreOffice's
  codes: `es`, `pt-BR`, `zh-CN` …), rerun `fetch.sh`, rebuild.
- **Switching the interface language:** phone — Android 13+ Settings ›
  Apps › euoffice › Language lists exactly `LANGS` (`res/xml/eu_locales.xml`,
  written by `android/apply.py`); the native screens, the editor and the
  engine all follow it (the app passes its language to the editor as
  `&lang=`). Below Android 13, the phone's own language. Desktop — the
  session's locale (`LC_ALL`, `LC_MESSAGES`, `LANG`, `LANGUAGE`, first set
  wins), e.g. `LC_ALL=fr_FR.UTF-8 euoffice` (the locale must be generated);
  no setting inside the app (§6.5). A language outside `LANGS` gets the
  editor's texts (all languages ship) but the engine's dialogs in English.
- The editor's own UI texts (`browser/po`) and the desktop window's
  (`qt/translations`) ship for all of upstream's languages anyway — small.
- **Spelling, hyphenation, thesaurus:**
  - desktop: the system's dictionaries (the engine is built to use
    `/usr/share/hunspell`, `hyphen`, `mythes`); the .deb *recommends*
    `hunspell-en-us hunspell-fr hunspell-de-de hyphen-en-us hyphen-fr
    hyphen-de mythes-en-us mythes-fr mythes-de` (to add a language: its
    three packages there);
  - phone: upstream's APK carries the de, en, es, fr, pt-BR dictionaries
    and hyphenation; the layer adds their thesaurus files (`.dat`/`.idx`).
    To add a language there: its `extensions/dict-<lang>` in the same
    list in `android/lib/build.gradle` (a one-word patch);
  - Japanese has no spelling dictionary in LibreOffice (none exists for it).
- **Japanese fonts:** phone — Android's own Noto CJK (the engine's font
  configuration reads `/system/fonts`); desktop — the .deb recommends
  `fonts-noto-cjk`. Nothing bundled.
- Unverified until built: that configure accepts the linked
  `engine/translations` and the four-language list.

## 10. Open questions for Jim

1. Which of §6's remaining proposals to take (ranked there), after a first try (§12).
2. Whether to build the Zotero fallback (§4.3) — decided by the check in
   §4.2 after the first desktop build, not by preference.
3. The intro documents: keep ODF (translated), or Office files (English
   only), or one per language? (§6.3)
4. Aptos: leave as now, or map to Carlito? (§6.9)
5. The phone opening documents ready to edit like the desktop now does
   (a patch to LOActivity; §6.1).

## 11. The everyday flows, walked through in the source (2026-11-20)

Read in upstream's code at `coda-26.04.5.3-1` plus our layer, as a typical
person would meet them. Nothing here has run; "works" means the code path
is there and our layer does not break it.

| Flow | Phone | Desktop |
|---|---|---|
| **Open a .docx from email** | Offered in the system's "Open with" (the editor declares every Office type). Mail apps hand a read-only copy, so it opens read-only with a toast; the pencil offers **"Edit a copy"** → a save dialog, kept as .docx. Never written back into the mail. | Mail clients save to a temporary folder and open it: it opens ready to edit (§6.1, laid), Save writes that temporary copy; "Save As" to keep it. |
| **Open from Downloads, edit, save back** | From the Files app: editable when it hands write access; otherwise upstream asks once for **"All files access"** (Android's special permission, with "View only" and "Do not ask again") so it can save in place. Saves in the file's own format, no question. | Opens ready to edit (§6.1, laid); Save keeps .docx/.xlsx/.pptx with **no "keep format?" question** (`WarnAlienFormat` off; the editor is not expected to show that engine dialog at all). |
| **New document / sheet / slides** | ＋ button → name field (ends .docx/.xlsx/.pptx) → Android's save dialog: the person picks the folder. From upstream's blank Office files. | Start screen › Blank, or the menu entry's new actions (added: New document / spreadsheet / presentation): `~/Documents/Text Document.docx` (numbered), opened ready to edit. Gallery templates make .docx/.pptx (converted at build, §6.3); intro documents stay .ods/.odp (their translations, §6.3). |
| **Recent files** | The start screen's list (documents opened through euoffice's own picker or made in it; files opened from other apps are not added — upstream). The seam's `recent` reads the same list. | The start screen's recent list (`~/.config/euoffice/RecentDocuments.conf`, 15); the door's `recent` reads it. |
| **Share / export as PDF** | File › Export as › PDF → Android's save dialog (starts in Documents); sharing then from the Files app (§6.4). The start screen's long-press › Share sends the document itself. Print → Android's print, "Save as PDF" there too. | File › Export as › PDF → the system's save dialog. |
| **Track changes and comments in a Word file** | Menu › Track changes: record, show, accept/reject all, next/previous; comments in the side list. Author = Settings › User Name, **asked once before the first document** (§6.2, laid); "Guest User" only if skipped. | Review tab, as Word. Author = the account's real name (passwd), no prompt. |
| **Excel formulas** | Formula bar; Excel A1 references (`Sheet1!A1`); an Excel file is recalculated on load (§6.7). XLOOKUP, XMATCH, LET, LAMBDA, FILTER, SORT, UNIQUE, TEXTSPLIT, VSTACK, TAKE … are in the engine. Function names follow the interface language, as Excel does (§6.13). | Same engine, same settings. |
| **Zotero citation** | **Not on phones** (upstream starts the plugin only on larger screens). Existing Zotero citations in a Word file stay as they are (fields), and stay live for Word/LibreOffice + Zotero later. No dead menu entries: they hide while there is no plugin. | Your own Zotero 7, local API on, no key (§4.1): References tab › Add Citation / Bibliography. Styles list from zotero.org (network); the document's style works offline. Without local Zotero and without a key: no Zotero, nothing asked. |
| **Interface language** | Android 13+: Settings › Apps › euoffice › Language (en/fr/ja/de) — added; else the phone's language. | The session's locale (§9); no in-app setting (§6.5). |
| **Dark mode, family colours** | Follows the system (Settings › Theme: system/light/dark). The editor gets the family's dark set (`branding.css`); the native start screen gets the family surface, accent and ground, toolbar and buttons included (§6.10, laid). | Follows the desktop's preference (portal), or View › Dark mode (remembered). Family dark set. The page itself stays the document's colours. |
| **Offered, never default** | Listed in "Open with" for Office/ODF/CSV/PDF; Android asks "Just once / Always" — never chosen for the person. | The menu entry lists the office types (now with macro-enabled .docm/.xlsm/.pptm and .ppsx), so it is in "Open with"; it never writes mimeapps.list (but see §13: a type with no default at all may fall to it). |
| **Family seam and eu:// links** | `recent` (names and addresses); `eu://euoffice/doc/<uri>` opens it when euoffice still holds access, otherwise the start screen (fixed: was a silent dead tap); `eu://euoffice/home`. | Door: hello, status, show, recent, open (fixed: `open` handed the editor a `file://` URI where it takes a path). |
| **First run, nags, branding** | "Preparing for the first start…" once (unpacking); on Android ≤ 12 the storage permission; the All-files-access offer when a file can only be saved that way; no rating prompt (not built), no welcome slideshow, no telemetry. About: euoffice, the E3 mark (fixed: had no icon), "supplied by the eu family (built on Collabora Office…)". | No welcome slideshow (release builds without a branded one). **The tour opens by itself** the first time each kind of document is edited (now titled "Welcome to euoffice"; Help › Show tour again). "Every change is saved as you work" is what the tour says — see §13. |

## 12. First-run checklist for Jim

**Before the first builds (once):**

1. Build packages: the list in `docs/FOR_JIM.md` §3b, **plus the engine's
   own**: enable "Source code" in Software & Updates, then
   `sudo apt build-dep libreoffice` (it brings the JDK, gettext and the rest
   the engine's configure asks for; none of bison/flex/gperf/nasm/libtool/npm
   are installed today).
2. Phone only: the NDK the release names (`sdkmanager "ndk;29.0.14206865"`)
   and Android platform 37 (`sdkmanager "platforms;android-37"`; build-tools
   37.0.0 is already there). Gradle may fetch the platform itself.
3. The first builds use the network (the engine's third-party sources, the
   editor's npm packages, Gradle). euoffice itself never needs it afterwards.
4. One build at a time, nothing else big alongside (memory).

**Desktop, first run (about 15 minutes):**

1. Start euoffice from the menu: a start screen in amber and warm greys,
   titled euoffice, no welcome slideshow.
2. Menu entry › right-click › New document: `~/Documents/Text Document.docx`
   opens ready to edit; type, Save — no "keep format?" question; the file
   opens in Word/LibreOffice as a .docx.
3. Double-click a .docx/.xlsx you own (Files › Open with › euoffice the
   first time): it opens ready to edit, no Edit button to press (§6.1);
   change, Save — still .docx, line breaks of a Georgia/Segoe UI text
   unchanged. If it opens read-only, the launcher's `--edit` did not take.
4. The tour appears on first edit: its first step says "Welcome to euoffice".
5. File › Save As: Word/Excel/PowerPoint formats offered first (`euoffice.xcd`
   read; if it offers ODF first, the .xcd was not read — tell me).
6. A spreadsheet: `=XLOOKUP(…)`, `=Sheet1!A1` style references; a file
   from Excel opens recalculated (§6.7; a big one opens a little slower).
6b. A document with Aptos (from a recent Word): note whether it uses your
   installed Aptos (§6.9).
7. Review tab: track changes on, add a comment — signed with your name.
8. Template gallery: "Business Letter" → `Business Letter.docx`, a
   presentation template → `….pptx` (§6.3; converted at build — if it makes
   an .odt, look in the build log for "no Office twin"). Check that the
   letter and one presentation look like their previews. "Welcome to
   Spreadsheet" still makes an .ods, in your language (§6.3, by design).
9. Dark: View › Dark mode — warm dark greys, amber accent; then the system
   setting.
10. Zotero: §4.2 first (the curl line), then References › Add Citation.
11. Language: `LC_ALL=fr_FR.UTF-8 euoffice` from a terminal (if the fr
    locale is generated) — menus and dialogs in French.
12. A second launch with a file opens it as a tab in the running window
    (session bus `com.eumeter.euoffice`), not in another Collabora install.
13. Help › About: euoffice, the E3 mark, "supplied by the eu family (built on
    Collabora Office, LibreOffice technology)"; note any "Collabora" you see
    anywhere else.

**Phone, first run (about 15 minutes):**

1. Launcher icon: the E3 mark on the dark ground. First open: "Preparing for
   the first start…" once.
2. ＋ › text document: the name ends `.docx`; choose a folder; it opens.
   Type, Save, close; open it in another app: a .docx.
3. Before the first document opens: "Your name" — type it, OK (§6.2).
   Comments and tracked changes then carry it; Settings › User Name shows it.
4. From the Files app, open a .xlsx in Downloads: if it opens read-only,
   the All-files-access offer may appear — choose what you prefer; "View
   only" keeps it read-only, the pencil offers "Edit a copy".
5. From a mail attachment: read-only, pencil → "Edit a copy" → save dialog.
6. File › Export as › PDF: a save dialog; then share it from Files.
7. Track changes and a comment in a Word file; reopen on the desktop.
8. Android Settings › Apps › euoffice › Language → Français: the start
   screen and the editor in French.
9. Dark mode (system): editor in the family's dark set; the start screen's
   toolbar, ＋ button, new-document buttons and recent names in warm darks,
   all readable (§6.10). Light mode the same in warm lights.
9b. Open a .csv and tap the pencil: "Use XLSX Format" makes an .xlsx copy
   (§6.6).
10. About (start screen menu): the E3 mark shows (it had none).
11. From eumeter, if a tile links `eu://euoffice/home` or a recent document:
    it opens (or the start screen if the document is gone).

Send me what differs; the colours are mended by eye at this point (E1).

## 13. Known risks (first build, first run)

**First build:**

- **Never built.** The layer lays cleanly and the Java compiles; nothing of
  the C++, the TypeScript or the Gradle side has been compiled with our
  edits. The browser build runs eslint and tsc on our two small TS/JS edits
  (`ServerConnectionService.ts`, `OnboardingSteps.ts`, `Control.Zotero.js`):
  they use `(window as any)`, which the project's lint rules allow for .ts.
- `--with-product-name=euoffice` is untried with this tree. It is
  upstream's configure switch (LibreOffice distributions use it), only
  substituted into texts and configuration on Linux and Android; if the
  engine's configure or the app trips on it, drop that one line from both
  build.sh — before the first build is the cheap moment either way.
- The engine's configure wants the translations repository as a real
  checkout at `engine/translations`; ours is a symbolic link (it checks for
  `translations/README`, which resolves). If it complains, the build
  stops at once, not hours in.
- The desktop package copies the engine's `instdir` as is (`cp -a`) instead
  of upstream's packaging step (`make distro-pack-install`, used by the
  snap). Should `instdir` hold links into the build tree, the installed
  euoffice would only work while the source tree exists. Check once:
  `find /opt/euoffice/lib/engine -type l -lname '/*'` after installing.
- The phone's APK must be signed with the same key as the other family
  apps (debug key, as now) — the FAMILY_SEAM permission is declared by
  each; a different key fails the install (`INSTALL_FAILED_DUPLICATE_PERMISSION`).

**First run:**

- Opening a file is read-only first on the phone (upstream's choice);
  some will take it for "can't edit" (§6.1). The desktop now opens ready to
  edit — which also means a click-through edit is saved on Save, as in Word.
- The phone asks "Your name" before the very first document, even one only
  being looked at; it is asked once (§6.2).
- The phone's "All files access" offer is a big Android permission. It is
  upstream's, only asked when a document can be saved back no other way,
  with "Do not ask again". Jim's rule for eumeter (no unasked special
  permissions) does not forbid it here, but it is the one permission
  prompt a person may meet.
- "Every change is saved as you work" (the tour's words): true for the
  editor's own autosave of the working copy; on the phone the copy goes back
  to the original on Save (and, as upstream's broker does, when a modified
  document closes) — worth one test: edit, leave with Back, reopen.
- **Default apps on the desktop:** the menu entry never sets a default, but
  for a type nobody has claimed, a desktop may pick any registered app,
  including euoffice. With LibreOffice installed, its defaults stay.
- **The template conversion (§6.3)** runs the engine's `soffice` headless
  at packaging time. The engine is built `--disable-gui` (upstream's
  CPLinux-LOKit config); headless conversion is expected to work there, but
  it has never run on this tree. If it fails, the build still finishes and
  the gallery stays ODF (the log says which). Impress templates converted
  to .pptx may lose some of their design (master pages, effects) — look at
  one (§12 desktop 8).
- `--edit` (§6.1) is upstream's option, used as is; it is process-wide, so
  `euoffice --readonly file` launched while euoffice already runs still
  opens ready to edit (the running window's choice wins — upstream).
- The phone's author-name dialog runs before the first document load, from
  `onCreate`; if Android recreates the activity while it shows (rotation),
  it is shown again (harmless, the answer is not lost because none was
  given yet).
- `install-desktop.sh euoffice` stops a running euoffice before installing
  (pkill); a document open with unsaved changes at that moment would lose
  them. Close euoffice before installing.
- The engine's configuration layer (`euoffice.xcd`) has never been read by
  the engine; the read-order fix is from reading configmgr's source. If
  Save As still offers ODF first, that is where to look (§12 desktop 5).
- Zotero's local API and the page's origin (§4.2) — still the one open
  technical question on the desktop.
