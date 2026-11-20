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
   Selawik bundled with their replacement-table entries.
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
| `android/app/src/main/res/values/themes.xml` | `LibreOfficeTheme` takes the family amber + ground | native screens (document browser, settings) |
| `qt/DBusService.cpp/.hpp` | session-bus name `com.eumeter.euoffice` | with Collabora's name a second launch would hand files to an installed Collabora Office |
| `qt/coda-qt.cpp` | desktop file name and icon `euoffice`; two command-line texts | the window must belong to euoffice's menu entry and icon, not Collabora's |
| `android/…/FileUtilities.java`, `LibreOfficeUIActivity.java` | new documents .docx/.xlsx/.pptx | Microsoft formats first (§5) |
| `android/lib/build.gradle` | the APK carries Gelasio, Selawik and the thesaurus files | §5, §9 |
| `qt/WebView.cpp` (+ upstream's blank Office files laid as desktop templates) | new documents .docx/.xlsx/.pptx | §5 |
| `browser/src/app/ServerConnectionService.ts`, `browser/html/cool.html.m4` | "local Zotero": start the plugin when local Zotero answers; let the page reach localhost:23119 | §4.1 |

**Layer files beside the engine:** `engine/euoffice.xcd` (the defaults of §5)
and the two fonts, laid into the engine's runnable tree by both build.sh.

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
| **Save as** offers Word/Excel/PowerPoint first ("Always save as") | `Setup/Office/Factories/*/ooSetupFactoryDefaultFilter` = `MS Word 2007 XML`, `Calc MS Excel 2007 XML`, `Impress MS PowerPoint 2007 XML` | `engine/euoffice.xcd` |
| **No "keep current format / use ODF?" question** | `Common/Save/Document/WarnAlienFormat` = false | `engine/euoffice.xcd` |
| **Office lock files** (Word/Excel users see who has the file open) | `Common/Filter/Microsoft/Import/CreateMSOLockFiles` = true | `engine/euoffice.xcd` |
| **Excel formula syntax** (`Sheet1!A1`, as Excel) | `Calc/Formula/Syntax/Grammar` = 1 (Excel A1) | `engine/euoffice.xcd` |
| **Recalculation on load as Excel shows it** | `Calc/Formula/Load/OOXMLRecalcMode` = 1: open with the results Excel saved; volatile functions still recalculate. (Upstream's default too; stated so it cannot drift.) | `engine/euoffice.xcd` |
| **Writer compatibility matching Word** | Writer's compatibility options are per document and set by the .docx import; new documents now start from a .docx, so they carry Word's settings. No global switch needed. | (follows from the templates) |
| **Gelasio** (Georgia's widths, OFL 1.1) and **Selawik** (Segoe UI's, Microsoft's own fallback, OFL 1.1) bundled | fetched pinned + sha256 (`fonts/fetch_fonts.sh`), laid into the engine's `share/fonts/truetype` by both build.sh; the APK takes them (patch to `android/lib/build.gradle`); licences in the .deb under `/usr/share/doc/euoffice/fonts` | `fonts/`, both build.sh |
| **Replacement table** Georgia → Gelasio, Segoe UI → Selawik ("Always" off: a real installed Georgia still wins) + the engine's fallback table with the twins first | `Common/Font/Substitution` + `VCL/FontSubstitutions/en/{georgia,segoeui}` | `engine/euoffice.xcd` |

`engine/euoffice.xcd` is a configuration layer the engine reads beside its
own (`share/registry/*.xcd`, after `main`): defaults only, every one still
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

Proposals only; nothing here is built. Each is small.

1. **Exceptions per document kind.** "Office formats" is all-or-nothing
   today; one might want Word and Excel but ODF for presentations (or
   for drawings, which stay .odg either way — Office has no format for
   them). One line per kind in `euoffice.xcd` and the templates.
2. **The phone's "convert to ODF?" offer.** Editing a .txt / .csv / .xlsb
   on the phone asks whether to keep the plain format or convert, and its
   button says "Use ODF Format". It could offer .docx / .xlsx instead —
   but its text is translated in every language, so the change is a text
   edit per language (or a new string), not just an extension.
3. **Aptos** (Office's default font since 2024). No free font has its
   widths. Choices: map it to Carlito (Calibri's twin: close in feel, not
   in width — line breaks move), to Selawik, or leave the engine's
   fallback. Worth deciding once a real Aptos document has been seen.
4. **Recalculate Excel files on load: "always"** instead of keeping
   Excel's saved results — safer when files come from other programs
   (Google Sheets, older Excel), slower on big sheets.
5. **Office lock files off** for files that live in synced folders (a
   `~$name.docx` beside each open file may itself get synced around).
6. **Bundle the common citation styles** (APA, Chicago, MLA, IEEE,
   Harvard, Vancouver) so Zotero works fully offline (§4.4).

## 7. Stages

| Stage | What | State |
|---|---|---|
| **E0** | Folder, fetch, layer (identity, colours, seam, links), install entries, mark candidates, this plan | **set up 2026-11-20**: fetch.sh run (470 MB, 4.2 GB on disk); both apply scripts laid cleanly on `coda-26.04.5.3-1` and re-laid as no-ops; the Java compiles against android.jar; the desktop door ran and answered. **Never built** |
| **E0b** | Jim's decisions: mark E3; local Zotero (§4.1); Microsoft compatibility first (§5.1); en/fr/ja/de (§9) | **laid 2026-11-20**, clean on both trees; translations (≈200 MB) and fonts fetched and checked. **Never built** |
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

## 9. Languages (Jim: English, French, Japanese, German)

- **The list is one line**: `LANGS` in `euoffice/layer.py`
  (`en-US fr ja de`). Both builds pass it to the engine
  (`--with-lang`), and `fetch.sh` fetches exactly those languages'
  translations (Collabora's `translations` repository, branch
  `distro/collabora/co-26.04`, one commit, sparse: `source/<lang>`) into
  `../euoffice-collabora/translations`, linked into both trees as
  `engine/translations`. **To add a language:** add its code (LibreOffice's
  codes: `es`, `pt-BR`, `zh-CN` …), rerun `fetch.sh`, rebuild.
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

1. Anything from §6, after a first try.
2. Whether to build the Zotero fallback (§4.3) — decided by the check in
   §4.2 after the first desktop build, not by preference.
