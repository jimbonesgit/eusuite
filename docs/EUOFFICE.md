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
   Selawik bundled (drawn only when Georgia / Segoe UI are missing: §5.3). Later the same day
   Jim asked for §6's Microsoft items (3, 6, 7, 9), the family look on the
   phone's start screen (10), and the two usability items (1, 2): §6 says
   what was laid and what waits.
8. **Languages to start: English, French, Japanese, German**, easy to
   extend (§9).

**2026-11-21 (Jim):**

9. **Track changes like Microsoft Office**: recording stays on while the
   markup is shown or hidden, and the person can edit in the "final" view
   without markup (§14.1). **And Word's "Simple Markup"** (yes to trying
   it): the hidden view keeps its change bars in the margin — a small engine
   patch (§14.1).
10. **No sidebar**: *"I don't like their sidebar, keep the tools at the top
    as needed."* Closed by default, the person can still open it (§14.2).
11. **The eu look, "but not too heavily"**: the accent and the start
    screen's ground only (§3 Colours).
12. **Fonts: "look for the preferred font first; when it isn't available,
    choose the closest"** — for Aptos and the other common Office fonts
    (§5.3).
13. **Phone: documents open view-only until Edit is tapped** (upstream's
    way, kept); the desktop keeps opening them ready to edit (§6.1).
14. **Intro documents:** not chosen; they stay ODF and the question stays
    in §10.
15. **Zotero: Zotero's own sync and apps** (Jim uses them on phone and
    desktop and recommends them): euoffice talks to the person's local
    Zotero and has no sync of its own (§4).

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
| `engine/postprocess/fontconfig/fc_local.snippet` (both trees; our text in `euoffice/engine/fc_euoffice.snippet`, appended; + `fc_local.conf` in the APK's font list) | fontconfig aliases: the preferred font first, else its closest free twin (Aptos, Segoe UI, Georgia) | §5.3 |
| `browser/src/control/Control.MobileTopBar.ts` (phone tree, 2 lines) | the show/hide-changes toggle in a phone's top bar, text documents, while editing | §14.1 |

**Not patches, but ours:** the desktop launcher passes upstream's `--edit`
(existing documents open ready to edit, §6.1); `desktop/build.sh` step 4b
converts the template gallery to Office twins after the engine is built and
`branding.js` points the gallery at them (§6.3); `branding.js` gives the
sidebar a closed default (§14.2).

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

**A light touch** (Jim 2026-11-21: "the eu way, but not too heavily").
`branding.css` sets only the family's one accent, amber (`#8A5500` light /
`#D4860A` dark: chosen tab, focus, primary buttons, links, and the
selection tint that follows it), and the family's warm ground on the start
screen ("backstage", the app's own home: `#F5EFE6` light, `#1C1815` dark).
Everything else of the editor's chrome — toolbars, borders, text colours,
the grey around the page, scrollbars, warning and error colours — stays
upstream's neutral greys, so nothing fights the office UI. (The first round
also set every ground, border, text and scrollbar colour to the family's;
pulled back.) Kept from upstream on purpose: the per-kind tints (Writer
blue, Calc green, Impress orange — they tell the document's kind), and the
document's own colours (the page is the person's). The phone's native start
screen keeps the family surface and accent from §6.10. Not seen yet: needs
a build.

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

**Zotero's own sync and apps** (Jim 2026-11-21: he uses them, on the phone
and the desktop, and recommends them to people). The person's library lives
in Zotero and is synced by Zotero (zotero.org sync, or WebDAV for the
attachments), read and annotated in Zotero's own apps. **euoffice has no
sync of its own and keeps no copy of the library**: on the desktop it talks
to the person's local Zotero (§4.1) for citations and bibliographies, and
the citations live in the document as Zotero's own fields. Nothing of
euoffice's sits between Zotero and its sync.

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
| **The preferred font first, else its closest free twin** (2026-11-21, replaces the first round's replacement-table rows, which were dead: §5.3) | fontconfig aliases (Aptos, Segoe UI, Georgia …) + the engine's fallback table rows as a backstop | `engine/fc_euoffice.snippet`, `engine/euoffice.xcd` |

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
`share/registry/**`). (The first round's open question — whether the
replacement table is applied under the apps' engine kit — is answered in
the source: it is not, §5.3.)

Already from upstream: Carlito (Calibri), Caladea (Cambria), Liberation
Sans/Serif/Mono (Arial, Times New Roman, Courier New), Liberation Sans
Narrow (Arial Narrow), on both phone and desktop (§5.3: how the engine
picks them).

### 5.2 The other knobs (left at upstream's, for reference)

- Options › Load/Save › Microsoft Office: converting embedded objects
  (MathType↔Math, Office objects), highlighting exported as highlighting
  or shading (`Common/Filter/Microsoft/Export/CharacterHighlighting`).
- Writer › Compatibility (per document): printer metrics, spacing between
  paragraphs and tables, Word-compatible trailing blanks, tab stops
  relative to indent.
- Embedding fonts in a document (File › Properties › Font).

### 5.3 Fonts: the preferred font first, else the closest (Jim 2026-11-21)

*"Look for the preferred font first; when it isn't available, choose the
closest."* Read in the engine (`vcl/source/font/PhysicalFontCollection.cxx`
`FindFontFamily`), a font named in a document is found in this order:

1. **The font itself, when installed.** Desktop: every font fontconfig
   knows, the person's own included (`~/.local/share/fonts`: Jim's Aptos
   is there). Phone: Android's own fonts and the ones the APK carries
   (nobody installs Aptos on a phone).
2. The replacement table's **"Always"** rows (Options › Fonts) — the only
   rows of that table the engine ever applies (`DirectFontSubstitution`:
   rows without "Always" are stored and never consulted), and in the apps
   the table is not even read at start (it is applied by the full office's
   `Desktop::Main`; the apps' engine kit runs "unipoll" and never runs it).
   "Always" would also draw the twin over an installed font. **So euoffice
   sets no rows there**; the first round's Georgia/Segoe UI rows were dead
   and are gone.
3. **The engine's own metric-compatible map**, only when the font is
   missing: Times New Roman → Liberation Serif, Arial → Liberation Sans,
   Arial Narrow → Liberation Sans Narrow, Courier New → Liberation Mono,
   Cambria → Caladea, Calibri → Carlito. Built in, both platforms, nothing
   to add.
4. **fontconfig**, asked for the font plus its kind (serif/sans): its
   aliases decide. **This is where euoffice adds the rest** — aliases
   `binding="same"` with `<accept>` (the twin is placed right after the
   named font, so an installed one still wins), in
   `euoffice/engine/fc_euoffice.snippet`, appended to the engine's
   `postprocess/fontconfig/fc_local.snippet` (a named patch, both trees;
   the build writes it into `share/fonts/truetype/fc_local.conf`, which the
   engine loads beside its fonts; the APK now carries that file too).
   Upstream's own aliases there already give Calibri Light → Carlito.
5. The engine's fallback table (`VCL/FontSubstitutions`, our rows for
   georgia, segoeui, aptos in `euoffice.xcd`): a backstop, reached only
   when fontconfig has no answer at all.

**The aliases** (nothing proprietary bundled; nothing downloaded — the
twins are the Gelasio and Selawik already fetched and the engine's own
Liberation):

| Office font | Drawn with, when not installed | How close (text widths, measured 2026-11-21 against Jim's own Aptos) |
|---|---|---|
| Aptos, Aptos Display | Selawik | +2.9 % (bold +4.6 %); Carlito −5.4 %, Liberation Sans +4.9 %, Noto Sans +9.4 % |
| Aptos Light / SemiBold | Selawik Light / Semibold | +0.7 % / +5.8 % |
| Aptos Serif | Gelasio | −0.8 % |
| Aptos Narrow | Liberation Sans Narrow | −6.3 % |
| Aptos Mono | Liberation Mono | same advance |
| Segoe UI (+ Light, Semilight, Semibold) | Selawik (+ its weights) | Segoe UI's own widths (Microsoft's fallback font) |
| Georgia | Gelasio | Georgia's widths |
| Calibri, Calibri Light, Cambria, Arial, Arial Narrow, Times New Roman, Courier New | Carlito, Carlito, Caladea, Liberation Sans / Sans Narrow / Serif / Mono | the engine's own, unchanged |

Aptos has **no** metric-compatible free twin: Selawik is the closest found
(Steve Matteson drew both Aptos and Segoe UI), so line and page breaks of an
Aptos document drawn with Selawik may still move a little; the document
keeps "Aptos" as its font name, so it is right again in Word or wherever
Aptos is installed. Selawik has no italics (slanted by the engine). Aptos
Black / ExtraBold fall to fontconfig's nearest sans. Checked with `fc-match`
against a configuration built from the patched snippet: with Jim's Aptos
installed, Aptos, Aptos Serif, Narrow and Mono stay themselves; without
it, each goes to its twin above; Segoe UI → Selawik, Georgia → Gelasio,
Calibri → Carlito. Not checked in the engine itself (never built).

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
   ready to edit too.
   **The phone stays view-only until Edit is tapped** (Jim 2026-11-21):
   upstream opens every document on a phone or tablet read-only with the
   floating pencil (`Permission.js`: `mobileLayout` on first open), new ones
   included. Nothing of ours changes that: the author-name question (§6.2)
   runs before the document loads and does not touch the permission, the
   convert offer (§6.6) is the pencil's own path, and the layer passes no
   edit option on the phone.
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
   **Decided — the intro documents stay ODF** (Jim 2026-11-21: "intro docs
   and Office files not so important, keep it simple") ("Welcome to Spreadsheet",
   "Welcome to Presentation") stay .ods/.odp: their French/Japanese/German
   texts are an `l10n` stream the build adds into the ODF file and the
   editor applies when the copy opens (`create_l10n_intro_docs.py`,
   `kit/Kit.cpp`); a converted .xlsx/.pptx would lose it and open in English
   for everyone. So they stay as upstream ships them, translated; nothing
   is built for them.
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
9. **Aptos** (Office's default font since 2024). **Laid 2026-11-21: the
   person's own Aptos first, else Selawik, the closest measured (§5.3).**
   What follows is the first look (2026-11-20).
   **Looked for 2026-11-20, nothing laid: no metric-compatible free
   substitute exists.** Microsoft's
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
| **E0e** | Jim's 2026-11-21 decisions: track changes shown/hidden while recording (§14.1, phone toggle), no sidebar by default (§14.2), the light-touch look (§3), fonts preferred-then-closest (§5.3), phone view-first kept (§6.1), Zotero's own sync (§4) | **laid 2026-11-21**, clean on both trees (second run writes nothing); the .xcd keys checked against officecfg; the font aliases checked with fc-match; branding.js's new part run under gjs. **Never built** |
| **E0f** | Jim's 2026-11-21 answers: the "Simple Markup" engine patch (§14.1: hidden view keeps its change bars, deletions placed on the line they were in, not in print/PDF); intro documents stay ODF (§6.3, §10) | **laid 2026-11-21**, clean on both trees (second run writes nothing). The C++ never compiled. **Never built** |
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
3. ~~The intro documents~~ — decided 2026-11-21: they stay ODF, translated,
   as upstream ships them ("intro docs and Office files not so important,
   keep it simple"; §6.3).
4. ~~Aptos~~ — decided 2026-11-21: the person's own, else Selawik (§5.3).
5. ~~The phone opening documents ready to edit~~ — decided 2026-11-21: the
   phone stays view-first (§6.1).
6. ~~Word's "Simple Markup"~~ — decided 2026-11-21: yes, try it. Laid as
   a small engine patch: View Changes › Hidden keeps its change bars (§14.1).
   Needs an engine build to be seen.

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
| **Track changes and comments in a Word file** | Menu › Track changes: record, show, accept/reject all, next/previous; comments in the side list; **the show/hide toggle also in the top bar** while editing (§14.1) — hidden, edits are still recorded. Author = Settings › User Name, **asked once before the first document** (§6.2, laid); "Guest User" only if skipped. | Review tab, as Word: Record, and **View Changes › Inline / Side by Side / Hidden** (≈ Word's All Markup / Original beside Final / Simple Markup — Hidden keeps change bars, euoffice's patch; §14.1). Author = the account's real name (passwd), no prompt. |
| **Excel formulas** | Formula bar; Excel A1 references (`Sheet1!A1`); an Excel file is recalculated on load (§6.7). XLOOKUP, XMATCH, LET, LAMBDA, FILTER, SORT, UNIQUE, TEXTSPLIT, VSTACK, TAKE … are in the engine. Function names follow the interface language, as Excel does (§6.13). | Same engine, same settings. |
| **Zotero citation** | **Not on phones** (upstream starts the plugin only on larger screens). Existing Zotero citations in a Word file stay as they are (fields), and stay live for Word/LibreOffice + Zotero later. No dead menu entries: they hide while there is no plugin. | Your own Zotero 7, local API on, no key (§4.1): References tab › Add Citation / Bibliography. Styles list from zotero.org (network); the document's style works offline. Without local Zotero and without a key: no Zotero, nothing asked. |
| **Interface language** | Android 13+: Settings › Apps › euoffice › Language (en/fr/ja/de) — added; else the phone's language. | The session's locale (§9); no in-app setting (§6.5). |
| **Dark mode, family colours** | Follows the system (Settings › Theme: system/light/dark). The editor gets upstream's dark greys with the family's amber accent (`branding.css`, a light touch: §3); the native start screen gets the family surface, accent and ground, toolbar and buttons included (§6.10, laid). | Follows the desktop's preference (portal), or View › Dark mode (remembered). Upstream's greys, amber accent, the start screen in the family's warm ground. The page itself stays the document's colours. |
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
   and Android platform 37 (`sdkmanager "platforms;android-37.0"`; build-tools
   37.0.0 is already there). Gradle may fetch the platform itself.
3. The first builds use the network (the engine's third-party sources, the
   editor's npm packages, Gradle). euoffice itself never needs it afterwards.
4. One build at a time, nothing else big alongside (memory).

**Desktop, first run (about 15 minutes):**

1. Start euoffice from the menu: a start screen on the family's warm ground
   with amber accents, titled euoffice, no welcome slideshow. In a document
   the toolbars are upstream's plain greys with amber for what is chosen
   (§3: a light touch), the tabbed toolbar at the top and **no sidebar on
   the right**; View › Sidebar opens it, and it is then remembered (§14.2).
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
6b. A document with Aptos (from a recent Word): it should use your installed
   Aptos (the font box says Aptos, the text looks like Word's). To see the
   stand-in, move `~/.local/share/fonts/microsoft/Aptos*.ttf` aside for a
   minute and reopen: Selawik draws it, lines break close to Word's (§5.3).
7. Review tab: Record on, add a comment — signed with your name. Then View
   Changes › Hidden: the text reads clean, with a **change bar in the
   margin** beside each changed line (euoffice's "Simple Markup" patch);
   delete a few words in mid-paragraph and a whole line's end — the bar
   lands on the line the text was in; File › Print preview / Export as PDF
   carries no bars. Type and delete something — still recorded (View
   Changes › Inline shows it marked). Side by Side
   shows the original beside the final (§14.1).
8. Template gallery: "Business Letter" → `Business Letter.docx`, a
   presentation template → `….pptx` (§6.3; converted at build — if it makes
   an .odt, look in the build log for "no Office twin"). Check that the
   letter and one presentation look like their previews. "Welcome to
   Spreadsheet" still makes an .ods, in your language (§6.3, by design).
9. Dark: View › Dark mode — upstream's dark greys, amber accent; then the
   system setting.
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
7. Track changes and a comment in a Word file; tap the show/hide-changes
   button in the top bar (beside the comments button), keep typing — the
   changes are still recorded (show them again to see); reopen on the
   desktop. A document opens view-only first; the pencil makes it editable
   (upstream's, kept, §6.1).
8. Android Settings › Apps › euoffice › Language → Français: the start
   screen and the editor in French.
9. Dark mode (system): editor in upstream's dark greys with amber; the start screen's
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

- **The "Simple Markup" engine patch (§14.1)** is the layer's one edit of
  the engine's C++ (`sw/source/core/text/frmpaint.cxx`): a compile error
  there stops the engine build on both platforms. If it does, or the bars
  misbehave, drop `layer.lay_simple_markup(t)` from both apply scripts and
  re-run them — upstream's file comes back as it was.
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
- **Sidebar closed by default (§14.2)** rides on upstream's own preference;
  if the engine pushes the sidebar's contents on load anyway, the editor
  opens it and records "open" (upstream's path for a person who closed it is
  the same, so not expected). If the sidebar shows on first open, that is
  where to look.
- **The phone's show/hide-changes button (§14.1)** adds one icon to a tight
  top bar; on a narrow phone the bar may crowd. It is upstream's own
  command and icon; the hamburger menu has the same toggle.
- **Font aliases (§5.3)** are fontconfig rules loaded by the engine from its
  font folder; checked with `fc-match`, never inside the engine. On the
  phone they depend on `fc_local.conf` landing in the app's `user/fonts`
  (the APK's copy list now names it). If an Aptos/Segoe UI document is drawn
  in a plain sans there, that is where to look.
- Hiding tracked changes on the desktop is saved into a .docx as Word's own
  "show insertions and deletions" off (`w:revisionView`): the file then
  opens in Word with the markup hidden too — as Word itself does.

## 14. Jim's 2026-11-21 decisions, as laid

### 14.1 Track changes like Microsoft Office

**What the engine does (read at `coda-26.04.5.3-1`):** recording is a flag
of the document (`RedlineFlags::On`); showing is a mode of the layout
(`.uno:ShowTrackedChanges` → `SwRootFrame::SetHideRedlines`,
`sw/source/uibase/uiview/view2.cxx`). Hiding the changes leaves recording
on — the code even keeps insert mode while recording — and the hidden view
is editable: it is LibreOffice's "Hide Changes" mode. What is typed or
deleted there is recorded as usual and shows as soon as the markup is shown
again. The engine shows the changes again by itself only where it must
(the Manage Changes dialog; accepting all when a table has deleted rows,
then hides them again).

**What upstream's editor already offers (nothing of ours needed on the
desktop and tablets):** Review tab › **Record** (a menu: off / this view /
all views) and **View Changes**, a menu of three, right beside it:

| View Changes | ≈ Word | What it is |
|---|---|---|
| **Inline** | All Markup | insertions and deletions shown in the text, change bars, the changes in the comment margin |
| **Hidden** | Simple Markup (euoffice's patch, below; upstream's is No Markup) | the text as it will be once every change is accepted, with a change bar in the margin beside each changed line; editable; recording continues; printed or exported as PDF without bars |
| **Side by Side** | Original beside Final | the original (insertions left out) on the left, the final text (deletions left out) on the right |

Word's **Simple Markup** (the final text with a bar in the margin where
something changed) had **no counterpart upstream**: in the hidden mode the
engine deliberately draws no change bars (`sw/source/core/text/frmpaint.cxx`,
`SwTextFrame::PaintExtraData`: the bar is switched off when
`IsHideRedlines()`). Word's **Original** alone exists only as the left half
of Side by Side.

**Laid (Jim 2026-11-21: yes to trying it) — the "Simple Markup" patch.**
One small named patch, `layer.lay_simple_markup`, laid by both apply scripts
(desktop and phone trees), three edits from upstream's text, failing loudly
if a release moves them:

1. the condition: in the hidden view the bars stay on — **on screen only**;
   printing and PDF export of the hidden view stay clean, as upstream's
   (`IsPrinting()` / `IsPDFExport()`), so "hide the changes, export a clean
   PDF" keeps working;
2. which lines get a bar: dropping the condition alone would have drawn
   **nothing**. Read in the source: a line's "has a change" flag is set while
   the line is laid out, by `SwRedlineItr::CheckLine`, which answers only in
   the shown mode (`m_eMode != Mode::Show` → false). So the patch adds a
   small test (`lcl_EuofficeLineHasChange`, ~25 lines in the same file): map
   the line's start and end to document positions (`MapViewToModelPos`) and
   ask the change table (`GetRedlinePos`, a binary search, then the changes
   from there in start order) whether one touches the line;
3. the line loop asks that test only in the hidden view on screen.

**The deletion-only case (§14.1's question), worked through in the code.**
In the hidden view a deletion is not laid out: the paragraph's text is
pieced together from the visible parts (`sw::MergedPara` extents), and a
view position at the join maps to the first character *after* the deletion
(`MapViewToModel`: an index at an extent's end goes to the next extent's
start); the end of the text maps to the end of the last visible piece. So a
deletion is a point between two characters, and the test counts it on:
- a deletion inside a line → that line;
- a deletion exactly at a line break → the **upper** line (the text it
  followed), one bar, not two;
- at the start of a paragraph → its first line; at its end → its last line
  (deleted whole paragraphs are merged into the neighbouring frame in this
  mode, so their bar lands on the line where the join is);
- at a page break between a paragraph's two halves → the last line before
  the break.
Insertions and format changes are visible text and count on the lines they
cover (one starting exactly at a line's start is not counted on the line
before). An empty line counts when a change spans or meets it. Nothing in
the test can misplace beyond one line or crash: positions come from the
frame's own mapping (as upstream's `CalcLine` does), the table walk is
bounded and stops at the first change starting past the line.
**Not covered:** a deleted table row (tracked in a separate table, not the
change table) gets no bar; the margin's change *texts* (the "show changes
in margin" option) are not shown in the hidden view, as upstream. Cost: one
binary search per painted line of a paragraph that has changes; nothing for
paragraphs without.

**The names stay upstream's** ("Inline", "Side by Side", "Hidden",
translated in fr/ja/de). The menu can't honestly call the mode "Simple
Markup" without losing those translations, and "Hidden" stays true: the
changes are hidden; what is new is that **"Hidden" now keeps the margin
bars** where text changed. Turning the bars off altogether is upstream's own
Writer option (change bars' position "none"), which also removes them from
Inline.

**Risks:** an engine change — needs an engine rebuild on both platforms and
has never been compiled (it uses only names already in that file's headers:
`SwPosition` comparisons, `GetRedlinePos`, `IsFollow`/`HasFollow`). To see:
§12's track-changes check, with View Changes › Hidden — bars beside edited
lines, a deletion's bar on the line it was in, none in a printed or PDF copy.

**On a phone** (upstream's phone layout has no Review tab): the hamburger
menu's Track Changes keeps Record and Show; **laid:** the show/hide toggle
(upstream's `.uno:ShowTrackedChanges`, its own icon and pressed state) also
sits in the top bar beside the comments button, for text documents while
editing (`android/apply.py` 5c, two lines in `Control.MobileTopBar.ts`).
Tablets get the Review tab as the desktop does.

Hiding is saved into a .docx the way Word saves it (`w:revisionView`), so a
file left with the markup hidden opens hidden in Word too, and back.

### 14.2 No sidebar, the tools at the top

- **Tools at the top:** upstream already asks for the tabbed toolbar
  (notebookbar) on the desktop (`qt/WebView.cpp`) and on tablets
  (`LOActivity`: large screens); phones have upstream's phone layout (a top
  bar, and a sheet from the bottom for formatting — not a sidebar). Kept.
- **The sidebar starts closed** for documents, spreadsheets, presentations
  and drawings: `branding.js` gives upstream's own preference
  `<kind>.ShowSidebar` a default of false, the way an integrator gives one
  (`window.uiDefaults`; merged into what `global.js` sets as it starts, so
  nothing of upstream's is lost). In the apps the person's own choice wins
  over a default (`savedUIState`), so View › Sidebar — or a button that
  needs a deck (styles, slide transitions, animation) — opens it, and it
  stays open next time; closing it keeps it closed. No upstream code edited.
