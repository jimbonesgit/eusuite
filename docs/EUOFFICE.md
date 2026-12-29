# euoffice — the family's office

Started 2026-11-20. How the folder works (scripts, layer, where upstream
lives, the one rule): `euoffice/CLAUDE.md`. This file is the plan, the
decisions, the findings and the open questions. Background research:
`docs/EUOFFICE_RESEARCH.md`.

## 1. Decisions made (Jim, 2026-11-20)

0. **One editor in the family (Jim, 2026-12-13, supersedes point 1 where euoffice is installed):** euview's Edit
   on an office file says "Edit in euoffice" and hands over the same file (phone: `ACTION_EDIT` to
   `com.eumeter.euoffice` with euview's grant; desktop: the `euoffice` program started with the file), and
   euview's own editing (OpenDocument.core's in-page edit, the shared viewers' docx text edit) is not offered.
   Without euoffice, euview keeps its light edit: basics alone, richer together. The hook is
   `FilePlatform.editInOffice` (ui-core), filled by each host. Seen on the emulator 2026-12-14: a made-up .docx
   opened in euview shows the button, and it opens the file in euoffice. This is row E5's hand-off, built.
   Checked wider 2026-12-22, with and without euoffice, phone and computer, and three things mended (a book and
   a web page were offered on the computer, a workbook had no button, the button did not follow euoffice being
   removed): docs/EUVIEW.md, "With euoffice, euview only looks at office files".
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

5. **Mark: E13r (Jim, 2026-12-27; was E3)**: a flat paperclip leaning 45
   degrees, launched up and to the right, three equal dots trailing behind
   it at the lower left (`docs/marks/euoffice-candidates-3.png`, drawn by
   `docs/marks/euoffice-candidates-3.py`). Laid by
   `euoffice/art/lay_mark.py E13r`; where it is and what waits for a build:
   §15.2. E3 (Jim, 2026-11-20, later the same day) was the outlined page
   with its corner folded, holding a sheet's 3 × 3 grid of dots growing
   like the dial (`euoffice/art/mark-candidates.png`).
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
- If Zotero starts after the document opened, its menu appears on the next
  document. Styles, and how the page is let in: §4.2.

### 4.2 The page may not ask Zotero itself: the door does (2026-12-16)

Settled by reading Zotero 10's own server (`server.js`, `_processEndpoint`) and
by running the built editor against a stand-in with the same gate:

- Zotero drops every request that looks like a browser's (a `Mozilla/` user
  agent, or an `Origin`) unless it says `Zotero-Allowed-Request`.
- With that header the browser engine first asks Zotero whether the page may
  (a preflight), Zotero's answer carries no cross-site headers, and the engine
  refuses. So as laid until now, local Zotero **could never have worked**.

`euoffice-family.py`, the small program beside the editor, now answers
`http://localhost:23129/api/…` by asking Zotero and handing the answer on.
GET only, `/api/` only, and only to a request whose `Origin` is `file://` and
whose `Host` is its own name: a website sends its own address or `null`, and
cannot choose. Anything else gets 403 and no word of the library. It lives as
long as the editor. Another program on the computer could ask it, as it could
ask Zotero itself.

A second fault, seen on Jim's library: Zotero on the computer gives
`csljson` as **text** holding a list of one, the web API an object. The plugin
would have shown no titles and written a text where Word's Zotero wants the
work. `branding.js` turns it into the object.

Two more, found by citing in the built program as a person would (2026-12-16):

- upstream starts the plugin when the document's saved settings arrive, and the
  desktop app has none until something is saved in Options. `branding.js`
  starts it once Zotero has answered and the document is there.
- a citation needs its style's layout, which came from www.zotero.org alone:
  without the internet, OK did nothing and said nothing. The door hands over
  the styles Zotero keeps on this computer (`/styles/<name>`, its `styles` and
  `styles/hidden` folders, read only); zotero.org is asked for one it has not.
  The list of styles is zotero.org's, else what Zotero has here.

Known: in a paper that also holds a colleague's citations, the plugin says when
it opens that some are not in this library, and it does not refresh the paper's
citations (nothing is changed or lost; a new citation is written as it should).

Checks: `euoffice/tests/zotero/` — `local.test.mjs` (the page's side),
`door.test.sh` (who is answered), `run.sh` with `roundtrip.mjs` (the built
program: a paper with Zotero's citations opened, cited into, saved, its fields
read again), all in a network of their own with invented works.

### 4.4 Later: Zotero with no Zotero running (phone, or desktop offline)

A picked Zotero data folder (`zotero.sqlite`, read-only), answered by
euoffice itself on the same API paths, with bundled CSL styles
(citeproc-js, MIT; the CSL style repository, CC BY-SA). euview already
reads a picked Zotero folder (`euview/…/ZoteroData.kt`): share that
reading, don't write it twice (INTEGRATION §10.1). On phones the plugin
would also need upstream's small-screen gate lifted (a patch). Stage E4.

No request was ever made to Zotero's web API while building this.

### 4.3 Documents that go to and from Word with Zotero (2026-12-15)

Two faults found by reading and by a round trip, patched in the layer
(`layer.lay_citation_fields`, both trees); built on the desktop:

1. **The space before the code.** The engine trims a field's code when it reads
   a .docx and writes it back trimmed (seen with LibreOffice 26.2 too). Zotero's
   Word plugins search for ` ADDIN ZOTERO_` with the space, so after a save here
   a co-author's Zotero may find no citations. The export now writes the space
   before and after, for Zotero's and Mendeley's fields only.
2. **The address of a work.** The plugin wrote the web API's and the website's
   links; Zotero finds a work only by `http://zotero.org/users/<number>/items/<key>`
   (or `groups/`) and otherwise uses the copy inside the document, no longer tied
   to the library. It now writes that address. With it, `branding.js` gives the
   plugin the local library's own number, so the person's own citations are not
   called unreachable.

A document already saved without the spaces is mended by eureferences
(docs/EUREFERENCES.md, "Word documents"). Not tried in Word itself.

### 4.5 References from eureferences (desktop, 2026-12-19)

A text document has a **References** button in the bar beside the tabs when eureferences is installed
(nothing at all otherwise). Its panel checks the document's citations against its list and the library both
ways (findings go to their place), cites from the library as Zotero's own live fields (§4.3's fields, written as
§4.1's plugin writes them), restyles the live citations and list, and proposes corrections accepted one by one.
The library is eureferences' window's, and the person's own Zotero (§4.1, read only) when ticked. The rules stay
in eureferences: the page asks the door (`/eureferences/ask`, the same gate as §4.2), the door hands each question
to `eureferences --editor` over a pipe. Laid by the page files alone (`branding.js`, `branding-references.js`,
`branding.css`; upstream's Makefile copies every `branding*` file) and the door: no engine or page rebuild. Design,
limits and checks: docs/EUREFERENCES.md, "In euoffice". Tests: `euoffice/tests/references/`.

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
| E2 | Zotero through the family door (§4.2) | built 2026-12-16 |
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
2. ~~Whether to build the Zotero fallback~~: needed, and built (§4.2).
3. ~~The intro documents~~ — decided 2026-11-21: they stay ODF, translated,
   as upstream ships them ("intro docs and Office files not so important,
   keep it simple"; §6.3).
4. ~~Aptos~~ — decided 2026-11-21: the person's own, else Selawik (§5.3).
5. ~~The phone opening documents ready to edit~~ — decided 2026-11-21: the
   phone stays view-first (§6.1).
6. ~~Word's "Simple Markup"~~ — decided 2026-11-21: yes, try it. Laid as
   a small engine patch: View Changes › Hidden keeps its change bars (§14.1).
   Needs an engine build to be seen.
7. **From the 2026-11-23 round (§15.5):** (font and paper decided, §16.3); two small engine patches for new slides in decks that come from
   PowerPoint; whether the gallery's presentation templates go.
8. **From the research items (§16.5):** phone dictionaries' size, Ctrl+Enter in
   sheets, F12, PDFs on the phone, your LC_PAPER, desktop autosave.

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
| **Zotero citation** | **Not on phones** (upstream starts the plugin only on larger screens). Existing Zotero citations in a Word file stay as they are (fields), and stay live for Word/LibreOffice + Zotero later. No dead menu entries: they hide while there is no plugin. | Your own Zotero 7, local API on, no key (§4.1): References tab › Add Citation / Bibliography. The styles Zotero has here work with no internet (§4.2); the full list is zotero.org's. Without local Zotero and without a key: no Zotero, nothing asked. |
| **Interface language** | Android 13+: Settings › Apps › euoffice › Language (en/fr/ja/de) — added; else the phone's language. | The session's locale (§9); no in-app setting (§6.5). |
| **Dark mode, family colours** | Follows the system (Settings › Theme: system/light/dark). The editor gets upstream's dark greys with the family's amber accent (`branding.css`, a light touch: §3); the native start screen gets the family surface, accent and ground, toolbar and buttons included (§6.10, laid). | Follows the desktop's preference (portal), or View › Dark mode (remembered). Upstream's greys, amber accent, the start screen in the family's warm ground. The page itself stays the document's colours. |
| **Offered, never default** | Listed in "Open with" for Office/ODF/CSV/PDF; Android asks "Just once / Always" — never chosen for the person. | The menu entry lists the office types (now with macro-enabled .docm/.xlsm/.pptm and .ppsx), so it is in "Open with"; it never writes mimeapps.list (but see §13: a type with no default at all may fall to it). |
| **Family seam and eu:// links** | `recent` (names and addresses); `eu://euoffice/doc/<uri>` opens it when euoffice still holds access, otherwise the start screen (fixed: was a silent dead tap); `eu://euoffice/home`. | Door: hello, status, show, recent, open (fixed: `open` handed the editor a `file://` URI where it takes a path). |
| **First run, nags, branding** | "Preparing for the first start…" once (unpacking); on Android ≤ 12 the storage permission; the All-files-access offer when a file can only be saved that way; no rating prompt (not built), no welcome slideshow, no telemetry. About: euoffice, the mark (E13r; fixed: had no icon), "supplied by the eu family (built on Collabora Office…)". | No welcome slideshow (release builds without a branded one). **The tour opens by itself** the first time each kind of document is edited (now titled "Welcome to euoffice"; Help › Show tour again). "Every change is saved as you work" is what the tour says — see §13. |

## 12. First-run checklist for Jim

**Before the first builds (once):**

1. Build packages (Ubuntu 24.04; from Collabora's qt/README.md):
   `sudo apt install -y autoconf automake build-essential cmake fontconfig git libcap-dev libcppunit-dev libpam0g-dev
   libpng-dev libssl-dev libtool libzstd-dev npm pkg-config python3-lxml python3-polib qt6-base-dev qt6-tools-dev
   qt6-tools-dev-tools qt6-webengine-dev qt6-websockets-dev libnss3-dev bison flex gperf nasm zip unzip`; and for
   spelling, hyphenation, thesaurus and Japanese fonts `sudo apt install hunspell-en-us hunspell-fr hunspell-de-de
   hyphen-en-us hyphen-fr hyphen-de mythes-en-us mythes-fr mythes-de fonts-noto-cjk`; **plus the engine's own**: enable "Source code" in Software & Updates, then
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
10. Zotero open, with its "Allow other applications…" setting on: References › Add Citation.
11. Language: `LC_ALL=fr_FR.UTF-8 euoffice` from a terminal (if the fr
    locale is generated) — menus and dialogs in French.
12. A second launch with a file opens it as a tab in the running window
    (session bus `com.eumeter.euoffice`), not in another Collabora install.
13. Help › About: euoffice, the mark (E13r, the paperclip), "supplied by the eu family (built on
    Collabora Office, LibreOffice technology)"; note any "Collabora" you see
    anywhere else.

**Phone, first run (about 15 minutes):**

1. Launcher icon: the mark (E13r, the paperclip) on the dark ground. First open: "Preparing for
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
10. About (start screen menu): the mark (E13r) shows (it had none).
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
- Zotero's local API and the page's origin: answered 2026-12-16 (§4.2).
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

## 15. The 2026-11-23 round (OFF-1 to OFF-4)

Laid on both trees (second run writes nothing). **Nothing here is built**:
the installed euoffice is still the build of 2026-11-22. `desktop/build.sh`
and `android/build.sh` carry all of it; the engine is not rebuilt by any of
it (the Qt program, the editor's JavaScript, the blanks and the package are).

### 15.1 euoffice and Collabora Office side by side (OFF-4, and most of OFF-1)

**What was wrong, on the desktop under X11** (Jim's session). A window
tells the desktop who it is with two words, (instance, class). Qt takes the
instance from the program file's name, so euoffice's window said
("coda-qt", "euoffice"). The installed Collabora Office (Flatpak) has
`StartupWMClass=coda-qt` in its menu entry, and the desktop matches the
instance first. So euoffice's window was filed under Collabora's entry: it
showed **Collabora's icon and name in the dock**, and Collabora's dock icon
raised euoffice instead of starting Collabora ("can't open both"). Read in
both menu entries and in the built program; not seen on screen by me.

**Laid:** two lines in `qt/coda-qt.cpp` (`desktop/apply.py`, "own X11
instance name"): the instance is `euoffice`, set for this program alone and
taken away once the first window exists, so nothing euoffice starts inherits
it. Under Wayland the desktop file name already did this.

**Everything else was already euoffice's own** (checked 2026-11-23):

| What | euoffice | Collabora Office |
|---|---|---|
| Session-bus name (the single-instance hand-off) | `com.eumeter.euoffice` (in the built program; no `com.collaboraoffice` string left in it) | `com.collaboraoffice.Office` |
| Settings, recent list, the engine's profile, the browser profile | `~/.config/euoffice` (upstream puts the engine's profile under the app's own config folder) | its own, inside the Flatpak |
| Engine single-instance pipe | none: the apps run the engine in-process, no pipe is made | the same |
| Listening ports, lock files, shared memory | none in the Qt app | none |
| Program | `/opt/euoffice/bin/coda-qt`, started by `/usr/bin/euoffice` | `coda-qt` inside the Flatpak |
| Menu entry, icon name | `euoffice.desktop`, `euoffice` | `com.collaboraoffice.Office.desktop`, `com.collaboraoffice.Office.startcenter` |
| File types | both list the office types; neither sets itself default | |
| Phone: app id | `com.eumeter.euoffice` | `com.collabora.libreoffice` |
| Phone: providers | `com.eumeter.euoffice.fileprovider`, `.clipboard`, `.family`, `.androidx-startup` (read from the built APK) | under its own id |
| Phone: shared user id | none | none |

One true thing both share: a document open in one shows as locked in the
other (the lock file beside it). That is the lock working.

### 15.2 The marks (OFF-1)

- **Dock and window under X11:** §15.1. This is what "still like collabora"
  was.
- **The start screen's header** drew Collabora Office's white logo before the
  title. `branding.css` already swaps it for the mark (2026-11-22), but that
  line is newer than the installed build: it shows after the next
  `desktop/build.sh`.
- **Menu entry and its three "New …" actions, window icon, About:** the
  mark already (`Icon=euoffice`, hicolor 16 to 512 and scalable,
  `QIcon::fromTheme("euoffice")`, `#product-logo`). No Collabora menu entry,
  metainfo or icon is in the package.
- **Per-kind icons, file-type icons, a splash:** upstream's Qt app has none
  (one icon, no splash), so there is nothing of Collabora's to replace. The
  kinds are told by upstream's tints inside the app (§3).
- **Collabora's logos still carried, never shown (now replaced):** the
  editor's `images/collabora-office-white.svg` (the start header's logo,
  already covered by `branding.css`; both packages) and, in the desktop
  package only, the engine's start picture and logos
  (`program/intro.png`, `intro-highres.png`, `program/shell/about.svg`,
  `logo*.svg`: "Collabora Office" in purple; the app has no engine splash or
  engine About, so they never showed). `art/lay_mark.py` now writes
  euoffice's versions (`branding/images/collabora-office-white.svg`, which
  upstream's branding hook copies over theirs; `branding/engine/*`, which
  `desktop/build.sh` step 4 puts in place in the package). No engine
  rebuild; the engine's own `--with-branding` switch was not used because a
  changed configure line rebuilds the whole engine.
- **One edge of the X11 fix:** Qt reads the instance name when the first
  window is made, and the program takes it away before its event loop. When
  a start opens no window at all (every file named fails to open), a window
  made later in that run is named `coda-qt` again. Not mended: rare, and the
  next start is right.
- **Ground:** the family's one way, settled this round: the mark on the
  rounded `#0D0A08` tile. euoffice's icons were already drawn so and are
  unchanged. `art/lay_mark.py E13r bare` lays the other way if ever wanted.
- **The mark is E13r since 2026-12-27** (Jim: "e13r"; before it E3). One
  drawing, `docs/marks/euoffice-candidates-3.py`'s, taken as it is by
  `art/lay_mark.py E13r` (the same six paths; the family standard sizes it
  as it sizes every mark, within a thousandth of the sheet's size). Laid in
  the repo: the phone's `branding/android/drawable/eu_mark.xml` (launcher
  foreground, its themed one-colour form, the About picture: all three are
  this one file), `branding/images/*.svg` (About, the start header),
  `branding/engine/*` (the engine's logos and start picture, never shown),
  `branding/desktop/hicolor` (16 to 512 and scalable), eumeter's tile for
  euoffice on the phone and the computer
  (`ui-core/src/marks/family-marks/euoffice.png`, which is also what a tile
  shows where euoffice is not installed) and the store's icon
  (`store/icons/euoffice.webp`). The twenty other apps' tiles were compared
  before and after at 48 and 24 px: identical, pixel for pixel.
  **Seen at the next euoffice build, not before:** the launcher icon and
  the About picture in the built APK; the installed menu, dock and window
  icon, the About dialog and the start header of the desktop package (the
  installed euoffice keeps E3 until then); and eumeter's tile for euoffice
  in the installed eumeter, phone and computer, at their next install.
- `install-desktop.sh`'s euoffice part installs the package as built;
  nothing to change there.

### 15.3 Microsoft formats first when saving (OFF-3)

The engine's defaults were already Office's (§5.1). What still put ODF first
was the editor's own lists, which never ask the engine:

- **The desktop's Save As window** proposed `<name>.odt` with the ODF type
  chosen, for every document, a .docx included (its list starts with ODF and
  the first entry is the proposal). **Laid:** the lists start with Word /
  Excel / PowerPoint, and the document's **own** format is proposed first
  when it is in the list: a .docx as .docx, an .odt still as .odt
  (`qt/DocumentOperations.cpp`, lines moved; `qt/Bridge.cpp`, 12 lines).
- **Save as / Export as menus** (toolbar, menu bar, the phone's menu): Word /
  Excel / PowerPoint first, ODF kept (`layer.lay_office_first`, both trees;
  lines moved in three files, none changed, so translations hold).
- An ODF file opens and saves as ODF, as before. Nothing was removed.

### 15.4 New documents: our own blanks (OFF-2)

A new document is a copy of a blank file the app carries, so the defaults
are that file. Upstream's were LibreOffice's look saved under Office names.
Now made by `euoffice/templates/blank_office.py` and laid by both apply
scripts (`layer.lay_blank_office`): the desktop's `browser/templates/*`, and
in place of upstream's `android/templates/untitled.*` on the phone.

**Presentation** (ours, whole). 16:9 at 13.333 x 7.5 in; white ground, dark
text; the layouts Title Slide, Title and Content, Section Header, Two
Content, Title Only, Blank; fonts named Aptos Display / Aptos; text shrinks
on overflow. Tried with the engine built 2026-11-22, driven headless (open
the blank, add slides with the app's own "new slide" command):

| | New slide's text box | Bullets |
|---|---|---|
| upstream's blank | 25.2 x 1.4 cm, mid-slide | none on the first level |
| ours | 29.2 x 12.1 cm under a title at the top | "•", 28 pt, then 24 / 20 / 18 |

Two things in the engine shaped the file (both read in the source, both
seen in that run):

1. Every layout of a PowerPoint deck is a master page here, and a new slide
   keeps the master of the slide before it and puts its boxes where that
   master's title and subtitle are. After PowerPoint's own title layout the
   text lands in the small subtitle box. So our "Title Slide" layout holds
   its title at the top and its subtitle over the text area, and the first
   slide's two boxes are moved to a cover's places on the slide itself. The
   cover is left-aligned, 44 pt over 24 pt: its look is the layout's, so it
   holds whatever is typed. In PowerPoint the deck opens the same; only that
   layout's thumbnail looks unlike Office's.
2. The engine reads PowerPoint's layout type `obj` ("Title and Content") as
   its old "Title, Object" and gives the next slide an empty object frame.
   Our layout says `tx`, which it reads as title and text; the box stays a
   content placeholder, so PowerPoint still offers table, chart, picture.

Not right yet: the second level's bullet is the engine's "–", not "•". New
slides sit on the master named "Title Slide" (point 1). Sizes, bullet and
box places are PowerPoint's as remembered, not checked against a file made
by PowerPoint; the colours are ours and plain, not Office's palette.

**Document** (upstream's blank, named edits). Aptos 12 pt; 1 inch margins;
tab stops every half inch; no automatic hyphenation (upstream's had it on);
no fixed language (it was en-US: text now takes the language euoffice runs
in); Heading 1 to 4 at Word's sizes (20, 16, 14, 12 italic), Title,
Subtitle. Line spacing 1.15 with 8 pt after, and the headings' spacing, are
**not checked** against a file made by Word; heading colours left as text.
Paper stays US Letter, as upstream's. (Later the same day the document and
the sheet became Calibri, Word's and Excel's of 2013–2022, on the locale's
paper: §16.3.)

**Spreadsheet** (upstream's blank, named edits). Aptos Narrow 11 pt, rows
15 pt, columns 8.43 characters. To check in Excel: the column width.

**Fonts.** Aptos is named, never carried: the person's own Aptos is used
when installed, else Selawik / Liberation Sans Narrow (§5.3). No free font
has Aptos's widths. The engine also warned, on this machine, that the
system's Carlito 1.104 is not metric-compatible with Calibri (it wants
1.103): worth knowing if Calibri is chosen instead.

**Not touched:** the gallery of 23 presentation templates (Jim chooses);
no template-selection dialog exists in the apps, so none is in the way.

### 15.5 Questions for Jim

1. ~~The blanks' font~~ — decided by fidelity first: Calibri for the document
   and the sheet (§16.3); the deck is the fidelity helper's.
2. ~~Paper of a new document~~ — decided: the locale's (A4 blanks, Letter
   twins picked by the locale; §16.3).
3. **Engine patch, one line, not applied:** in
   `sd/source/ui/view/viewshe3.cxx`, where a new slide after a title slide
   becomes "Title and Content", treat the old "Title, Object" the same. It
   would give decks made in PowerPoint a bulleted text box on new slides
   after a "Title and Content" slide, instead of an empty object frame.
4. **Engine patch, about 10 lines, not written:** same place; after a title
   slide in a deck from PowerPoint, the new slide takes the layout that
   follows the title's, as PowerPoint does. With it our blank could carry
   Office's own centred title slide, and other people's decks would behave.
5. **The gallery's presentation templates:** keep, trim, or replace.
6. A cover centred like PowerPoint's, or left-aligned as laid.

### 15.6 docs/research/COLLABORA_COMPLAINTS.md: what this round covers

| Its item (§6) | State |
|---|---|
| 1 our own blank presentation | laid (§15.4); its palette and exact Microsoft numbers unverified |
| 2 new slide after "Title and Content" | not applied: question 3. Our own blank avoids it (`tx`) |
| 3 our own blank document | laid; paper by locale and Word's exact spacing open |
| 4 our own blank workbook | laid; column width to check in Excel |
| 20 every blank opened once in real Word, Excel, PowerPoint | not done: needs Office |
| §0.1's cause of "no big text box" | confirmed with the built engine, and a second cause found (point 1 above) |

## 16. Research items, 2026-11-23 (Writer, Calc, general; dark by default)

Jim, 2026-11-23: the research's complaints "overlap with mine heavily… can be
worked on immediately"; they are the top priority ("everything people normally
want in their apps … and customizable"). And: *"always always dark is
prioritized here. users get freedom for light but defaults for everything
always is in the dark mode style."* Defaults are what most people expect from
Office; the alternative stays reachable. Fonts, font tables and Impress/PPTX
are the fidelity helper's (not here). Item numbers are
`docs/research/COLLABORA_COMPLAINTS.md` §6.

**State of all of it: laid, not built.** Both apply scripts ran twice (second
run writes nothing); `py_compile` of every script; `euoffice.xcd` parses.
Checked with the engine built 2026-11-22 (a hard-linked copy of the desktop
stage with the new `euoffice.xcd`, driven headless over UNO): the engine reads
every new key (case, chart colours, the key table: Ctrl+Alt+1 and 3 →
Heading 1 and 3, Calc Backspace → clear, since made Excel's clear-and-edit: §16.6, Ctrl+R → fill right), and a new sheet
it makes itself is case-insensitive. The new blanks open in that engine as
designed (A4 / Letter, Calibri 11, 1.08 lines, headings). The patched
JavaScript passes `node --check`; `EuofficeShare.java` compiles against
android.jar + Material 1.13; the patched upstream Java and the Qt C++ were not
compiled (the C++ paper test was compiled alone and run: Letter under
`LC_PAPER=en_US`/`en_CA`, A4 under `en_GB` and `C`).

### 16.1 Dark by default

| Where | Upstream | Now | How |
|---|---|---|---|
| Desktop: documents, start screen, tab strip, documents from a server | the saved View › Dark Mode choice, else the system's light/dark (portal) | the saved choice, else **dark** | `desktop/apply.py`: `qt/WebView.cpp` (2 edits), `qt/TabManager.cpp` (1): `getDarkMode().value_or(true)` |
| Phone: start screen, Settings, editor | Settings › Theme "System default" | **Dark**; Light and "As the phone" stay in the list and are remembered | `android/apply.py` 3d, 5d: the stored choice's default `MODE_NIGHT_YES` in `LibreOfficeUIActivity` and in `LOActivity` (the editor also sets the app's night mode itself, so a document opened straight from another app is dark too, status bar included) |
| Phone: the theme list's words | Dark · Light · System default | Dark · Light · **As the phone** (the family's three, eu-look `EuTheme`; mirrored, not depended on) | 3e: `theme_selection.xml`, `SettingsActivity` summary; `eu_theme_as_phone` en/fr/ja/de in `lib-res` |

- **The document page:** Collabora's dark mode **darkens the page by design**
  (`uno:InvertBackground`: the page drawn dark, "automatic" text turned light;
  display only, the file and printing are unchanged). It is kept: it is the
  dark style. **View › Invert Background** (shown only in dark mode, per
  document kind, remembered) gives the white page back. Not changed.
- Native windows of the desktop app (Qt's own dialogs) stay the system's
  (native chrome stays native).

### 16.2 Writer, Calc and general items

| # | Complaint | State | Mechanism |
|---|---|---|---|
| 7 | Charts in LibreOffice's colours | **fixed** (laid) | `euoffice.xcd` `Chart/DefaultColor/Series`: Office 2013–2022 accents, then Excel's darker six for series 7–12. New charts only; a file's charts keep theirs. Also the blanks' theme colours are Office's (the colour picker matches Office) |
| 9 | `="a"="A"` false; case-sensitive lookups | **fixed** | an .xlsx is already case-insensitive (the import sets it, read in `sc/source/filter/oox/workbooksettings.cxx`), so every new sheet (a copy of the blank .xlsx) already was; `euoffice.xcd` `Calc/Calculate/Other/CaseSensitive` = false covers .csv and engine-made sheets (checked in the engine). .ods keeps its own |
| 10 | Spelling missing on the phone (#16306) | **fixed** (cause found) | the APK built 2026-11-22 carried **no dictionary at all**: the engine installs them in `share/dictionaries/dict-*` (its registry points there), upstream's Gradle list still copies `share/extensions/dict-*`. The list now names `layer.LANGS`' own (`dict-en`, `dict-fr`, `dict-de`: spelling, hyphenation, thesaurus; Japanese has none) — `android/apply.py` 4. Cost: about 26 MB more APK, about 118 MB unpacked on the phone at first start (thesauri: de 63 MB, en 22 MB raw). Desktop: the package already carries all 65 bundled dictionaries plus the system's. Blanks carry no fixed language (spelling follows the interface) |
| 11 | Backspace opens "Delete Contents" | **fixed, as Excel** (second pass, §16.6) | Backspace on a cell empties it **and starts editing it**: Escape gives the old content back, Enter leaves it empty, with several cells selected only the active one is touched. `euoffice.xcd` takes upstream's Calc `BACKSPACE` row away (`oor:op="remove"`); the key then reaches the cell's own input, which already behaves so. No engine change. Seen in the engine of 2026-11-22 (keys typed into the grid). Delete still clears the selection at once |
| 12 | Alt+Enter (new line in a cell) | **fixed** | hard-coded in the engine (`ScInputHandler::KeyInput`: Ctrl+Enter = new line, Alt+Enter = fill selection), so the editor swaps the two modifiers for sheets before the key reaches the engine: Alt+Enter = new line, **Ctrl+Enter = fill the selection, as Excel** (`layer.lay_excel_enter`, both trees, `Map.Keyboard.js`) |
| 13 | Word's keys | **fixed** (the ones listed) | Ctrl+Alt+1/2/3 → Heading 1/2/3 beside Ctrl+1…5 (`euoffice.xcd`); **F12 = Save As** in Writer, Calc, Impress, every language (`layer.lay_office_keys`, `Map.KeyboardShortcuts.ts`; upstream had it for German only); numbering stays on Ctrl+Shift+7, Calc's Group in the Data menu. Calc **Ctrl+R = fill right** (Ctrl+D already fills down; align right stays on the toolbar). **Ctrl+Shift+N = Normal style** in text documents (second pass, §16.6) |
| 14 | First letter capitalised | **partly** | cells: already off in this release (`sc/source/ui/app/inputhdl.cxx`: `SetCapitalizeSentenceStart(false)`, Collabora's own change). Slides: kept on — PowerPoint does the same, and the only switch (`Common/AutoCorrect/CapitalAtStartSentence`) would also turn it off in Writer, unlike Word. Left so on purpose (2026-11-23, second pass). Designed if ever wanted: one line in `sd` setting `SetCapitalizeSentenceStart(false)` on the outliner (engine rebuild) |
| 16 | Recalculate on load: per device | **left as is** (always, both) | `OOXMLRecalcMode` 0 stays on both; needs one timing test on a phone with a large workbook (§12) before choosing "prompt" there |
| 17 | Share as PDF in one step on the phone | **fixed** (laid) | after Export as › PDF (both of upstream's paths: `downloadas` and the PDF options' `exportfile`), a bar "PDF saved" with **Share** opens the system share sheet for the saved file (the person's choice of app). Layer-only `EuofficeShare.java` + 4 lines in `LOActivity`; texts en/fr/ja/de |
| 18 | PDFs opening as drawings | **already right** (desktop) | the desktop menu entry lists no PDF type. The phone app's manifest does offer PDF (upstream's); left: question below |
| §2.6 | Word's Compatibility Mode | already right | the blanks keep `compatibilityMode` 15 |
| §2.7 | Word completion, list/bullet autoformat, URL detection | already right | completion off upstream; the others are Word's own defaults |
| §2.4 | Track changes look | already right | insert underline, delete strike-through, by author, bar in the margin (registry defaults) + the Simple Markup patch (§14.1) |
| §3.1 | Formula syntax, separators, wildcards | already right | laid earlier / upstream (Excel A1; `,` or `;` by locale as Excel; wildcards on) |
| §3.2, §3.6 | Text turning into dates | already right (CSV and typed) | CSV: `DetectSpecialNumbers` false upstream. Typed: measured in the second pass (§16.6): gene names and part numbers stay text; only the locale's own date patterns become dates |
| §3.7 | Column widths shift | fixed for new sheets | the blank's default font (Calibri 11) and widths are Excel's |
| §4.1 | Autosave / recovery | **sane, unchanged** | the apps run the server's save loop in-process: a changed document is saved into its own file 30 s after the last change, and every 5 minutes while typing goes on (`per_document.idlesave_duration_secs` 30, `autosave_duration_secs` 300, `wsd/DocumentBroker.cpp`, not guarded for the apps); the engine's AutoRecovery is not used. Desktop: that is the real file (with `--edit`, edits are written without Save, as the tour says); phone: the working copy, put back on Save and on closing a changed document. Phone rotation/backgrounding (§4.4) is a test for the first run |
| §4.2 | Dark mode | done | §16.1 |
| §4.3 | Document language fixed to en-US | fixed | the blanks carry no language (§15.4) |

**Found on the way, fixed:** the desktop build would not have carried the new
blanks of §15.4 at all: the editor's build copies `browser/templates` into its
`dist` only when `templates.js` changes (and the `dist` of 2026-11-22 still held
upstream's). `desktop/apply.py` now makes that copy follow the blank files too
(`browser/Makefile.am`, one rule). The phone copies its templates on every build.

### 16.3 Jim's §15.5 questions 1 and 2, decided by "fidelity first"

1. **The blanks' font: Calibri** (document and sheet). Why: a document made in
   euoffice must look the same when opened in Microsoft Office. Calibri is in
   every Office, and euoffice draws it everywhere — the phone included — with
   Carlito, which has Calibri's widths exactly: lines and pages break the same
   on both sides. Aptos is exact only where Aptos is installed (never on a
   phone, nor for most people); drawn with Selawik, an euoffice document's
   lines move when Word opens it. So the document and sheet are Word's and
   Excel's of 2013–2022 as a whole: Calibri 11, lines 1.08 with 8 pt after,
   1 inch margins, Calibri Light headings 16 / 13 / 12 / 11 italic in the theme's
   blue, Title 28, Office 2013–2022 theme colours; the sheet Calibri 11, rows
   15 pt, columns 8.43. Numbers as remembered, not read from a file made by
   Office (research §5.5 says which file settles them). Documents keep the font
   they name, so an Aptos document stays Aptos. **The deck** is the fidelity
   helper's: the same reasoning points to Calibri Light / Calibri there.
   (The engine warned on this machine that the *system's* Carlito 1.104 is not
   Calibri-compatible; the engine carries its own Carlito — for the fidelity
   helper to confirm which one it draws.)
2. **Paper: the locale's.** The engine itself follows the locale only for
   documents made without a file; a blank .docx/.xlsx holds its own size (and a
   .docx with none reads as Letter). So the blanks are **A4**, with **Letter
   twins** beside them (`TextDocument-Letter.docx`, `Spreadsheet-Letter.xlsx`;
   phone `untitled-letter.*`), and the app picks: desktop by `LC_PAPER`, as the
   engine's own `PaperInfo` reads it (Letter where it is 216 mm wide;
   `qt/WebView.cpp`, a 10-line test); phone by the region of the phone's
   language, in the countries the engine gives Letter (US, PR, CA, VE, CL, MX,
   CO, PH, BZ, CR, GT, NI, PA, SV; `LibreOfficeUIActivity`). Presentations
   have a slide size, not a paper.

### 16.4 Only engine work closes these (designed, sized)

| Complaint | Design | Size |
|---|---|---|
| Capital letters in slides, without touching Writer | `sd`: the outliner's EditEngine `SetCapitalizeSentenceStart(false)`, as Calc does; or a new registry switch read there | 1–10 lines + engine rebuild. **Not laid, on purpose**: PowerPoint capitalises too |
| ~~Backspace in Excel also starts editing the emptied cell~~ | **done without engine work** (§16.6): the engine already does it once the key table lets the key through | 0 lines of C++; one registry row removed |
| ~~Typed text turning into dates (gene names)~~ | **not needed** (§16.6): measured, Calc keeps SEPT2, MARCH1, DEC1, 1-2, 12-5, 2-Sep, 4/2023 as text, where Excel makes dates of all of them. What Calc still converts is what Excel converts by default too (leading zeros, 16+ digits, `1e5`); Excel's 2023 switches to stop those would be an option read in `ScColumn::ParseString` plus a place in the settings | ~40 lines + a settings entry, only if Jim wants the switches |
| ~~Line height / page count against Word~~ | **measured, small** (§16.6): the engine's line pitch is Word's within 0.2 % for the fonts euoffice draws Office documents with; page-count drift comes from missing fonts and from layout rules, not from the leading formula | nothing safe to lay |
| Slicers, LAMBDA, spill, newer charts, threaded comments, SmartArt | engine features | large |

### 16.5 Questions for Jim

1. **Dictionaries on the phone:** keep the thesauri (about 118 MB unpacked on the
   phone with them, about 25 MB without), or spelling and hyphenation only?
2. **Ctrl+Enter in sheets** now fills the selection (Excel); Calc's own habit
   (Ctrl+Enter = new line) is gone. Keep Excel's?
3. **F12 = Save As** everywhere (Writer's numbering key and Calc's Group key give way). Keep?
4. **PDFs on the phone:** upstream's editor offers itself for PDFs ("Open with":
   they open as drawings). Remove it there, as on the desktop (euview views PDFs)?
5. Your desktop session says `LC_PAPER=en_US.UTF-8`, so euoffice will make
   **Letter** documents for you; `LC_PAPER=en_GB.UTF-8` (or fr/de) in the session gives A4.
6. **Desktop autosave into the file itself** (upstream's, 30 s after a change)
   with documents opening ready to edit: keep, or save only on Save/close?


### 16.6 Second pass on the complaints (2026-11-23, Jim: the common complaints are "crucial"; engine patches approved)

**No engine C++ was needed.** Every engine item of §16.4 either closed without one or
turned out, when measured, not to need one, so there is no `layer.lay_complaint_patches`
(nothing to put in it; the fidelity patches stay in `lay_pptx_fidelity`). What was laid:

| Complaint (research) | State | Mechanism | Size |
|---|---|---|---|
| §3.8 / item 11: Backspace on a cell | **fixed, Excel's behaviour** | `engine/euoffice.xcd`: upstream's Calc `BACKSPACE` row removed (`oor:op="remove"`), so the key goes to the cell's input (`ScTabViewShell::TabKeyInput` → `ScInputHandler::KeyInput`), which starts the edit on an emptied cell | 1 registry row (replaces the first pass's `ClearContents` row) |
| §2.8 / item 13: Ctrl+Shift+N = Normal style (Word) | **fixed** | `layer.lay_office_keys` (was `lay_f12_save_as`; both trees, `Map.KeyboardShortcuts.ts`): upstream's row that swallows Ctrl+Shift+N gets a condition "not a text document", and a text-document row sends `.uno:StyleApply` Standard (a .docx's Normal is read as Standard). Two rows may never match one key (the table throws), hence the condition | 2 edits, 5 lines |
| §4.4: the editor reloads the document when a keyboard is attached or the window changes (upstream #7306 "app exits when a Bluetooth keyboard connects") | **fixed** (phone) | `android/apply.py`, the manifest: `smallestScreenSize` and `navigation` added to `LOActivity`'s `configChanges`. Upstream already handles the keyboard in `onConfigurationChanged`, but a keyboard with arrow keys also changes `navigation`, and a resized split screen, a fold or a desktop window (DeX, Chromebook) changes `smallestScreenSize`; with either unlisted Android rebuilt the editor and reopened the document | 1 line |

**Checked with the engine built 2026-11-22** (a copy of `instdir` in the scratch folder,
sharing no file with the build or the installed package, with this `euoffice.xcd`; headless):

*Backspace*, keys typed into the sheet's window (`uitest`), A1 and B1 holding "hello", both selected:

| Keys | First pass (`ClearContents`) | Now | Excel |
|---|---|---|---|
| Backspace, Escape | "", "" | **"hello", "hello"** | "hello", "hello" |
| Backspace, Enter | "", "" | **"", "hello"** | "", "hello" |
| Delete | "", "" | "", "" | "", "" |
| (A1 alone) Backspace, x, Enter | "x" | "x" | "x" |

The phone's on-screen Backspace reaches the same place (the editor turns it into the engine's
Backspace key, `desktop/source/lib/init.cxx` `removeTextContext`).

*Typed text* (`.uno:EnterString`, the typed-input path; T = stays text, else what it became):

| Typed | en-US | fr | de | Excel (en-US, its defaults; its known behaviour, not run here) |
|---|---|---|---|---|
| SEPT2, MARCH1, DEC1, OCT4, MAR1 | T | T | T | dates (the famous gene-name case) |
| 1-2, 12-5, 2-Sep, 4/2023, 1-2023, AB-12 | T | T | T | dates for all but AB-12 |
| 1/2 | 01/02 (Jan 2) | 01/02 (1 Feb) | T | date |
| 3.4.5 | T | 03/04/05 | 03.04.05 | — |
| Sep-2, Jan 5 | date | T | Sep 2002, Jan 2005 | date |
| 2-1-3 | 2002-01-03 | 02/01/03 | 2002-01-03 | 2/1/2003 (another date) |
| 2024-03-01, 10/11/12, 1:30 | date / time | date / time | ISO date, T, time | date / time |
| 00123, 123456789012345678, 1e5 | 123, 1.23E+17, 1E+05 | same | same | same (Excel's 2023 switches can stop each) |

So Calc already recognises only the locale's own date patterns (its date acceptance patterns),
ISO dates and month names, and is stricter than Excel. Nothing laid.

*Line pitch* in Writer, single spacing, measured from the engine's own layout against Word's
formula (the font's win ascent + descent, plus the hhea line gap beyond that, per em):

| Font (drawn as) | 11 pt: engine | Word | 12 pt: engine | Word |
|---|---|---|---|---|
| Calibri (Carlito) | 13.450 | 13.428 | 14.649 | 14.648 |
| Arial (Liberation Sans) | 12.651 | 12.649 | 13.799 | 13.799 |
| Times New Roman (Liberation Serif) | 12.651 | 12.649 | 13.799 | 13.799 |
| Cambria (Caladea) | 12.900 | ≈12.89 (remembered, not computed) | 14.051 | ≈14.06 |

The formula is the same (the engine prefers the win metrics where their total equals hhea's,
and a .docx sets "add external leading" from Word's own setting); the difference is the engine
rounding each line to a twip, at most 0.2 % (Calibri 11: one line in about 600). A Word page of
48 lines is 48 lines here too. So "a different number of pages" is not the leading formula: it
is a font that is missing (drawn wider or narrower: the fidelity work, §17.3) or a layout rule.
Nothing in the formula is worth an engine patch; summing the line heights before rounding would
touch every document, ODF included, for under a point per page. Not laid.

**Phone, touch and the web interface (research §4).** Read in this release's source; none of it
seen on a phone.

| Complaint | State | Where / what it would take |
|---|---|---|
| Keyboard covers the place being edited; search box under the keyboard (#12111) | already handled upstream (Android 11+) | the editor's web view gives up the keyboard's height (`LOActivity` insets: system bars + `ime()`), and on that shrink the editor scrolls the caret, or in a sheet the cell, back into view (`CanvasTileLayer._nonDesktopChecksAfterResizeEvent`). First-run check on a phone |
| Phone: cannot see the full page width at the default zoom (#13126) | already right | text documents open fitted to the width ("smart zoom", on unless turned off in the editor's settings: `setInitialZoom`, `_fitWidthZoom`); slides fit the slide |
| Last-used zoom as everyone's default (#14938) | designed, not laid | text documents and slides fit the window, which is better than a remembered number; for sheets (always 100 %) the editor could keep the last zoom per device in its own preferences (`window.prefs`) and apply it at open: ~15 lines of the editor's JavaScript. Jim's call |
| Reflowable zoom on small screens (#13476) | not a layer matter | an engine view mode that wraps text to the screen: large |
| Dragging a selection handle pans instead of selecting; selecting cells in a Writer table (#2321, #2629) | not a layer matter | the editor's touch handling against the engine's selection: large, and only fixable while watching it on a tablet |
| Slow, choppy scrolling; laggy drawing (#11614) | not a layer matter | upstream performance work (25.04 claims a large gain on Android) |
| Reload on rotation, keyboard attach | **fixed** (above); rotation was already handled | |
| Reload "without saving" after backgrounding | first-run test | Android may end a backgrounded app; the editor saves its working copy 30 s after the last change (§16.2 §4.1), so at most the last 30 s are at risk. A test with a large document on the phone, not a change |
| Toolbars on small screens: the phone bar | already ours | the phone's own bar (`Control.MobileTopBar`), family layout by CSS (euoffice/CLAUDE.md, the phone's look, 2026-11-22) |
| Tabbed toolbar folds badly in narrow windows; the tab row collapses after compact view and never comes back (#16314, #16309) | upstream, open | desktop windows only; not reproduced here; would be a CSS/JS fix in `Control.Notebookbar*` once seen. Watch on the first desktop run |
| Opening speed | known costs | the phone opens read-only first (Jim's choice, §6.1); first start after an install unpacks the engine's files, now with the dictionaries (§16.5 q1: about 118 MB with thesauri, 25 MB without) |
| Saving and sharing | already right / laid | phone: the system's own save and open windows (Storage Access Framework), Share from the start screen's list, Share after Export › PDF (§16.2 item 17); desktop: Save As proposes the document's own format, Office's first (§15.3) |
| New document: cannot choose its name and format (#13598, desktop) | designed, not laid | today a new document is made at once as `~/Documents/Untitled N.docx` and saved there every 30 s; renaming is Save As, which leaves the Untitled file behind. Word's way: the first Save of a never-named new document opens Save As, and the Untitled file is removed when it was never saved elsewhere. In the Qt app (`qt/Bridge.cpp`, `qt/WebView.cpp`), not the engine: ~40 lines. Changes how saving feels: Jim's call (question 7) |
| File picker | already right | phone: the system's document picker; desktop: the system's file window (native chrome stays native) |
| Enter does not move to the next cell on Android (#3058) | first-run test | old report (2021); not traced to a cause in this release |

**Questions for Jim (add to §16.5):**

7. **A new document's name** (desktop): keep upstream's "Untitled N.docx in Documents, saved as
   you go", or Word's "the first Save asks for the name and place"?
8. **Sheets' zoom**: remember the last zoom per device for spreadsheets (text documents and
   slides keep fitting the window)?
9. **Excel's automatic-conversion switches** (keep leading zeros, keep long digit strings, no
   `1e5` as a number): Calc already never turns gene names into dates; want the three switches
   anyway (an engine option + a settings entry)?

**Awaits the build** (`desktop/build.sh`, `android/build.sh`; no engine rebuild is needed for any
of it): the `.xcd` row (laid by both build.sh into `share/registry`), the editor's
JavaScript, the phone manifest.

## 17. Fidelity: PowerPoint decks as authored, and back (2026-11-23)

Jim, 2026-11-23: *"if euoffice could open slideshows made in other places as they
should originally be viewed not transforming them, thats an incredible plus over every
other software. similarly for slides made in euoffice being compatible elsewhere."*
Engine patches aimed at this: approved.

### 17.1 The harness (`euoffice/tests/fidelity/`)

| File | What |
|---|---|
| `corpus.py` | Writes 35 small decks as plain OOXML (nothing downloaded, no python-pptx), one per thing that breaks most (research §1.7): theme fonts and colours, placeholders and layout inheritance, master text styles (03: master boxes empty, as generators write them; 03b: with PowerPoint's own prompt text, "Click to edit Master text styles", which the engine reads by another path), bullets/numbering, autofit (fontScale, lnSpcReduction, spAutoFit), insets and anchoring, vertical text, columns, line spacing, tables (banded style, merges), groups/rotation/flips, custom geometry, fills, effects, charts, SmartArt (with its saved drawing), an embedded font (EOT), 4:3 / Google 16:9 / Keynote 1920 / A4 sizes, footers and fields, notes, transitions (incl. 2010+ and Morph), animations, hyperlinks, cropped pictures, sound, character formatting, a Google Slides-style and a Keynote-style deck, the Aptos theme, 24 Office/Mac fonts, Wingdings/Symbol, all layout types, backgrounds, lines. Beside them `expect.json`: 425 checks of what each deck's XML says (positions, sizes, fonts, colours…). |
| `probe.py` | Runs under the engine's own python: opens each deck headless in the engine built on this machine, dumps the engine's model (shapes, text, pages; and, for three decks, what the app's own "new slide" gives), draws it to PDF, saves it as PPTX, reopens and dumps/draws that. One soffice, one document at a time. |
| `report.py` | Judges: **opens right?** (the model and drawing against the XML; no PowerPoint here, so "right" = "as the OOXML specifies"), **survives save?** (same checks after the round trip + XML features still in the saved file), **how far off**, and per deck the pixel change of the round trip and what the saved XML lost. |
| `run.sh` | All three. `./run.sh` (engine's own fonts only: the phone / a fresh desktop, reproducible), `./run.sh --fonts layer` (plus the fonts and aliases in the repo NOW: a font change measured before any build), `--fonts system` (this machine's fonts). `EUFID_EMULATE=obj_as_content,next_master,master_styles` does the laid "new slide" patches through the API (items 4, 2, 3 and the `obj` line), to measure them before a build; the export patches cannot be emulated. About 80 s. Output beside the source: `../euoffice-collabora/fidelity/<mode>/report.md`. |
| `results/` | `before.md`, `after.md` (the tables below in full) and a few renders. |

### 17.2 Results

Totals (first pass, 34 decks): **before** (engine of 2026-11-22, its own fonts) opens right 380/425,
survives save 390/436; after the fonts and the viewshe3 patch 401/425 and 409/436. **Second pass**
(35 decks, 2026-11-23, after the reboot; the first-pass numbers reproduced exactly first):
before 390/460 and 400/471; **now** (fonts and aliases incl. Wingdings; items 4, 2, 3 emulated)
456/460 and 438/471; **expected after the next engine build** about 457/460 and 467/471 (§17.4).
Rows that were not all right before (first-pass table; second pass in `results/`):

| Feature | Opens right? before → after | Survives save? | How far off / what is left |
|---|---|---|---|
| Office fonts with a metric twin (Calibri, Cambria, Arial, Times, Courier, Arial Narrow, Georgia, Segoe UI, Helvetica, Century Gothic, Book Antiqua, Palatino, Bookman, Century Schoolbook) | 10/16 → **16/16** | 11/16 → 16/16 | before: Helvetica, Century Gothic, Book Antiqua, Palatino, Bookman, Schoolbook drawn in a **serif** (Linux Libertine) where the font is missing |
| Office fonts without a twin (Aptos, Aptos Narrow, Verdana, Tahoma, Consolas, Trebuchet, Garamond, Franklin Gothic, Helvetica Neue) | 2/9 → **9/9** (nearest family) | 2/9 → 9/9 | widths: Verdana→DejaVu Sans −2 %, Trebuchet→Liberation Sans −0.1 %, Aptos→Selawik +2.9 % |
| New slide after a "Title and Content" slide: a text box | 1/2 → **2/2** (patch laid, emulated) | 1/2 → 2/2 | before: an empty object frame |
| New slide: text styles of the deck | 0/25 → 7/25 | 6/25 | bullets are the engine's (● 45 %, – 75 %), spacing the engine's, level sizes 28/20/18/18/20 instead of 28/24/20/18/18: §17.5 items 2–3 |
| New slide after a title slide | 1/3 | 1/3 | stays on the "Title Slide" master, text in the subtitle box: §17.5 item 4 |
| Wingdings text (not bullets) | 0/1 | 0/1 | drawn as letters (ü û Ø): §17.5 item 5 |
| Symbol text | 1/1 (drawn as Greek; the PDF's text layer says "abg") | 1/1 | — |
| Text box when the file names no font at all (generators; PowerPoint files name +mn-lt) | 0/1 | 1/1 | the model says Carlito, not the theme font; drawn the same |
| Embedded font | 0/1 → 1/1 (the corpus had a bug) | 1/1 | the save also embeds "Calibri Light" (the engine's Carlito under Office's name) |
| Footers: date shown flag | 9/11 | 9/11 | a fixed date is drawn, the page's "date visible" flag is off (harmless) |
| Media | 1/1 | 1/2 | the sound survives; its shape name is lost on save (names matter to Morph and animations) |
| Font names on save | 24/24 | 23/24 | **Helvetica is written as Arial** (export's GetSubsFontName): question 3 |
| Lines | 6/6 | 6/7 | double (compound) lines saved as single: the model has no compound lines |
| Round trip, bullets (decks 04, 24) | — | 1.1 % / 7.2 % pixels changed | **bullets shrink after a save**: export omits buSzPct at 100 % and the saved master says 45 %; spcBef 0 omitted (Google decks gain space): §17.5 item 6 |
| Saved master text styles | — | — | the saved master has no bullets, no spacing, and wrong level sizes: new slides added in PowerPoint to a deck saved by euoffice look wrong (§17.5 item 7) |

All right before and after (both columns): theme colours with lumMod/lumOff, placeholder
positions and text styles from layout and master, layouts kept by name, bullets/numbering
levels and starts, line spacing, autofit (fontScale 62.5 %, lnSpcReduction 20 % kept), spAutoFit,
insets/anchoring/vertical text/columns, tables (banded style colours, sizes; merged cells),
groups/rotation/flips, custom geometry and adjust values, fills, shadows/glow/soft edges,
charts, SmartArt from its drawing, slide sizes (4:3, Google, Keynote 1920, A4), notes,
transitions incl. Morph kept in the file, animations, hyperlinks, crops, backgrounds.
Kept visually but lost as structure on save: tableStyleId (cells written directly), theme
links of some colours (schemeClr → RGB), groups' rotation (moved into the children).

### 17.3 Fonts (laid; measured with `--fonts layer`)

- **The engine uses its own Carlito 1.103** (Calibri's widths): it skips a system Carlito
  1.104 and Caladea 1.001 by version (`vcl/unx/generic/fontmanager/fontconfig.cxx`
  `warnIfKnownBadFont`, `continue`), so the "not metrically compatible" line is only a
  warning. Nothing to ship.
- **Added**: TeX Gyre Adventor, Pagella, Bonum, Schola (4 styles each) and Chorus, GUST
  Font License (LPPL 1.3c, free to carry unchanged), about 2.9 MB, pinned + sha256 in
  `fonts/fetch_fonts.sh`, laid by both build.sh (`layer.FONT_FILES`), carried by the APK
  (`texgyre*.otf` in `android/apply.py`), licence in the .deb.
- **Aliases** (`engine/fc_euoffice.snippet`, appended block, binding "same" + accept, so
  an installed font always wins): Century Gothic → TeX Gyre Adventor / URW Gothic, Book
  Antiqua / Palatino (Linotype) → Pagella / P052, Bookman (Old Style) → Bonum / URW Bookman,
  Century Schoolbook → Schola / C059, Monotype Corsiva → Chorus / Z003, Helvetica (+ Neue)
  → Liberation Sans, Verdana / Tahoma / Lucida → DejaVu Sans then Liberation Sans, Trebuchet
  / Franklin Gothic / Gill Sans / Avenir / SF Pro / Open Sans / Roboto / Montserrat →
  Liberation Sans, Corbel / Candara / Lato → Carlito, Consolas / Lucida Console / Courier
  → Liberation Mono, Menlo / Monaco → DejaVu Sans Mono, Garamond / Constantia → Gelasio.
  Measured widths in the snippet's comment. Wingdings, Wingdings 2/3, Webdings, Monotype Sorts,
  MT Extra → OpenSymbol: back in since item 1 is laid (2026-11-23); they must ship with an engine
  that has item 1 (both come with the next build.sh).
- No replacement-table (VCL.xcu) rows: §5.3 still holds (only "Always" rows apply and the
  apps never read the table).

### 17.4 Engine patches laid (both trees; apply.py twice: second run writes nothing)

All in `layer.lay_pptx_fidelity`, one `t.patch` per file, each edit named after its item. Syntax
checked file by file with the engine's headers (`g++ -fsyntax-only` inside the build root, no object
written: `../euoffice-collabora/fidelity/syntax/check.sh`); **not compiled or linked**: the next engine
build does that.

| Item | Where | Size | What it does | Harness rows that should change after the build |
|---|---|---|---|---|
| `obj` layout (first pass) | `sd/.../view/viewshe3.cxx` | 1 line | New slide after "Title and Content": title + bulleted box, not an empty object frame | new slide after a content slide: box 2/2 (emulated) |
| 1 symbol font cache | `vcl/source/font/fontcache.cxx` `IFSD_Equal` | 1 condition + 2 comment lines | Two requests that both end on OpenSymbol (Wingdings, Symbol) no longer share one cached font and its recoding table | Wingdings/Symbol text drawn 1/2 → **2/2** both columns (now, with the aliases back, Symbol text fails — the harness's canary for this bug) |
| 2 master body levels | `oox/source/ppt/slidepersist.cxx` | 2 lines changed + 6 lines | Level N of the master's bodyStyle goes to outline style N+1 (was N), all nine levels; the levels' space before/after reach the styles too (they never did on this path) | new slide text styles (deck 03, generator-style masters): sizes and spacing (emulated: 25/25 with item 3) |
| 3 master bullets | `oox/inc/drawingml/textliststyle.hxx`, `.../textliststyle.cxx`, `oox/source/ppt/pptshape.cxx`, `slidepersist.cxx` | ~30 lines (opt-in parameter; text boxes untouched) | Each level's bullet (character, font, colour, size; 100 % when none named) goes into outline1's numbering rules, on both import paths (prompt text or empty master boxes) | new slide text styles, both rows: bullets "•" 100 % (emulated: 25/25 and 25/25; was 7/25 and 17/25) |
| 4 next layout after a title slide | `viewshe3.cxx` | ~50 lines | After a PowerPoint title slide the new slide takes the first "Title and Content" master after the title's (by the master's `SlideLayout`, which the import sets and the export keeps), before the next title layout; otherwise unchanged | new slide after a title slide 1/3 → **3/3** both columns (emulated) |
| 6 export: bullet size and zero spacing | `oox/source/export/drawingml.cxx` | 3 conditions + 12 lines | `buSzPct` written at 100 % too; a space before/after of 0 set on the paragraph written | per deck: 04 round trip 1.1 % → about 0, 24 0.8 % → about 0 and "lost spcAft" gone (buSzPts stays written as buSzPct: same look) |
| 7 export: master text styles | `sd/source/filter/eppt/pptx-epptooxml.cxx` `WriteTextStyles`, `include/oox/export/drawingml.hxx` (2 writers exported from the oox library) | ~30 lines | `p:titleStyle`/`p:bodyStyle` levels get line spacing, space before/after and the bullet (title: `buNone`); sizes right with item 2 | new slide text styles, **survives save** column: 6/25 → 25/25 and 17/25 → 25/25 (a slide added in PowerPoint to a deck saved by euoffice) |
| decision (c) font names kept | `drawingml.cxx` | 10 lines + 2 conditions | On save a font keeps the deck's name (Helvetica, Times, Courier stay); only the free twins the engine carries (Liberation*, Carlito, Caladea, Arimo, Cousine, Tinos) are written as their Office font | fonts: the name is kept, survives 23/24 → **24/24** |

The fonts, aliases and blank deck need no engine rebuild, only the next `build.sh`.

### 17.5 Designed, not laid

- Item 5 (Wingdings text) is items 1 + the aliases: laid. Item 9 is decision (c): laid.
- **8. Shape names kept for media and footer placeholders on save** (small, export): media row
  1/2 after save, footers "missing (by name)" in deck 17. Not laid this round.
- Left as they are (no fidelity loss a person sees): the text box with no font named reports
  Carlito in the model (drawn the same); the footer's "date visible" flag (a fixed date is drawn);
  double lines saved single (the model has no compound lines: an engine feature, not a patch);
  tableStyleId and theme links of some colours written as direct values (look the same).

### 17.6 Open questions, decided by the lead, for fidelity (2026-11-23; Jim left judgement to us)

1. **The blank deck's fonts: Calibri Light titles over Calibri** (`templates/blank_office.py`
   `FONT`/`FONT_TITLES`), as the document and the sheet already were: exact everywhere through
   Carlito (16/16 metric in the harness), where Aptos is only nearest (+2.9 % with Selawik).
   Decided by the lead, for fidelity. Laid on both trees (the blank's theme now names them).
2. **Item 4 (new slide after a title slide takes the deck's "Title and Content" layout): yes.**
   Decided by the lead, for fidelity. Chosen by layout type, not plain order (safer than the
   designed "next master"). Laid.
3. **On save, keep the font name the deck had** (Helvetica stays Helvetica; upstream wrote Arial).
   The export path made it a small patch (drawingml.cxx, above); the free twins still go out as
   the Office font they stand in for, so a deck made in euoffice with Carlito opens in PowerPoint
   as Calibri. Decided by the lead, for fidelity. Laid.

### 17.6a The research's PowerPoint complaints (docs/research/COLLABORA_COMPLAINTS.md §1), where they stand

| Complaint (research §) | State |
|---|---|
| New slide in a PowerPoint deck has no bulleted box (§1.1, the top one) | Laid: `obj` line + item 4; with items 2–3 the box has the deck's bullets, sizes, spacing. Emulated right; needs the build |
| New slides' odd bullets / sizes (§1.2) | Our blank deck (§15.4, now Calibri) + items 2, 3 for PowerPoint decks |
| Missing fonts make text overflow (§1.4) | Metric twins and nearest aliases (§17.3): 26/26 font rows; Wingdings/Symbol text with item 1 |
| PPTX round trip breaks (§1.7) | Items 6, 7 and (c): bullets keep their size, Google decks keep zero spacing, the saved master carries the deck's text styles, font names kept. Layouts still written as the engine's own after a save (no engine work; unchanged) |
| Layouts become masters, no custom layouts (§1.1), autofit differences (§1.2), Morph/transitions, video, speed (§1.5), SmartArt editing (§1.7) | Unchanged: engine features, not patches |
| Presenter view, templates (§1.6, §1.3) | No layer change needed (first-run checklist; the blank deck) |

### 17.7 Fidelity: where it stands (2026-11-23, second pass done; waiting for an engine build)

- **Done**: the harness (35 decks; 03b added: a master with PowerPoint's prompt text, which showed
  real PowerPoint decks already get sizes and spacing right on new slides and lose only the
  bullets of levels 2–5); fonts; Wingdings aliases back; every designed patch laid (items 1, 2, 3,
  4, 6, 7 and decision (c)) on both trees, apply twice with "0 written", syntax-checked; the three
  open questions decided (§17.6); measured now: 456/460 opens right, 438/471 survives save.
- **Not built.** Nothing in §17.4 is compiled yet; the packages carry none of it.
- **Next**: the lead schedules an engine build (both trees; the oox and sd libraries and vcl
  rebuild, plus everything that includes `include/oox/export/drawingml.hxx`). Then
  `cd euoffice/tests/fidelity && ./run.sh && ./run.sh --fonts layer` with NO emulation and compare
  with `results/after.md`: expected opens about 457/460, survives about 467/471, rows as in §17.4.
  If the Symbol row still fails, item 1 did not take: take the six symbol aliases out again.
- **Left**: item 8 (shape names on save), the items listed under §17.5 as left as they are.

### 17.8 Slideshows: videos and pictures as authored (2026-11-23, night)

Jim, on the installed package (2026-11-22): *"videos didnt work when i went slideshow and some
images werent shown in animations and on screen … it was fairly bad the amount of missing stuff
and unplayed video."* Measured on his conference deck (64 slides, 567 MB; a copy outside the repo,
deleted after) and on the corpus's new deck 32. Nothing of his deck is in the repo.

**How the desktop slideshow works**: Collabora's JS presenter in Qt WebEngine. For each slide it asks
the engine for layers (background, master, slide; one bitmap layer per animated shape:
`sd/source/ui/tools/SlideshowLayerRenderer.cxx`); videos are `<video>` elements fed through the app's
`cool:` media handler (`qt/CoolUrlSchemeHandler.cpp`) from the address the engine names
(`unomodel.cxx` "videos": the media's temporary copy). In the Qt app videos start on slide entry
(`LayerDrawing.ts`); the presenter has no media commands ("Command not implemented"), so PowerPoint's
"play on click" is not followed, and sounds in animations ("Audio not implemented") never play.

Causes (proven = reproduced headless on this machine; suspected = from the source only):

| # | Cause | Proven? | His deck | Remedy |
|---|---|---|---|---|
| A | **The carried Qt 6.11.3 (The Qt Company's binaries, `desktop/fetch_qt.sh`) is built without proprietary codecs**: `config_qtwebengine.summary` "Proprietary Codecs … no"; in a headless WebEngine run `canPlayType` is "" for `avc1`/`mp4a`, an H.264 MP4 fails (`DEMUXER_ERROR_NO_SUPPORTED_STREAMS`), a WebM plays. | proven | 6 embedded MP4s (H.264 High + AAC-LC), slides 22–25, 27, 52: never play. The one WebM (slide 35) plays. | Ubuntu 26.04's own `qt6-webengine` 6.10.2 is built with `FEATURE_webengine_proprietary_codecs=ON` (its Debian rules, read 2026-11-23; not run here). `build.sh` already uses the system's Qt when it is ≥ 6.6: install the Qt packages `build.sh` lists (`qt6-base-dev qt6-webengine-dev qt6-websockets-dev qt6-tools-dev qt6-tools-dev-tools`), and the package stops carrying Qt and depends on Ubuntu's. Codec patents are then Ubuntu's distribution, not ours. **For Jim.** |
| B | **"Set Transparent Color" (`a:clrChange`) on a picture with an alpha channel**: `vcl/source/graphic/UnoGraphic.cxx` compared each pixel's *alpha* with the colour's blue byte. White chosen → every opaque pixel made transparent: the picture vanishes on screen, in PDF and in the slideshow (its animated layer is empty). Black chosen → nothing keyed. | proven (deck 32, his deck) | 11 pictures (RGBA PNGs, white keyed): animated on slides 4 (2), 8, 17, 20, 32, 33 — 7 of 278 animated layers empty; not animated on 5, 41 (2); slide 7's black frame not keyed | **item 10**, laid (UnoGraphic.cxx, ~20 lines): the pixels of the colour take the new alpha |
| C | **Embedded videos whose `a:videoFile` links to an external "NULL"** (PowerPoint writes this after re-inserting/compressing; the file is in `p14:media r:embed`). The import read only `a:videoFile`: the video became a link to a file named NULL — never plays anywhere, and a save drops the video. | proven (deck 32; his deck's engine model: "linked to NULL") | slides 23, 25, 27 (embedded MP4s), 26 (its linked file); the save kept 3 of 6 MP4s | **item 11**, laid (`oox/source/drawingml/graphicshapecontext.cxx`, ~27 lines): `p14:media` used when `a:videoFile` gave no file |
| D | **Linked videos are handed to the slideshow with an empty address** (only embedded media have a temporary copy) | from the source; the empty address measured on his deck | 7 linked MP4s (slides 26, 46–51), and **none of those files is on this machine** (not beside the deck, not elsewhere in his Dropbox): they cannot play in any program | **item 12**, laid (`unomodel.cxx`, ~9 lines): the linked file's path. His files: put them beside the deck, or embed them (PowerPoint: File › Info › Embed media) |
| E | Media commands and sounds in animations: the engine exported them as bare nodes (no target, no command) and the JS presenter dropped them ("not implemented"), which also emptied the video's click step; the Qt app started every video on slide entry | proven: the exported tree has no target (harness: 0/2 video starts seen in deck 32) | all 14 of his videos start "on click" (a `playFrom` step, then `togglePause`) | **item 13**, laid (Jim approved, 2026-11-23): the engine exports each command (`play`/`playFrom` with `mediaTime`/`togglePause`/`stop`) and each sound whose source is a media shape, with the shape's hash, and gives every video the same hash (`unomodel.cxx`, ~50 lines); the presenter runs them on the slide's video (`MediaCommandNode`, appended to `AnimationSetNode.ts`; `SlideAnimations.ts`, `SlideShowPresenter.ts`), and on slide entry starts only videos no animation starts (`LayerDrawing.ts`); ~110 lines of TS. Left: a non-zero `playFrom` time starts from 0; a sound from a file (an effect's sound, a transition sound) is still not played (needs the media handler to serve it: designed, not laid) |
| F | Poster frame drawn a few pixels inset in the slideshow layer (the screen draws it full size); the video itself is drawn over the full box once it plays | proven (deck 32 slide 3, his video slides ~10 % blocks off) | cosmetic, before a video starts | left |
| G | Phone: Android WebView plays H.264/AAC (the platform's codecs); the phone's media handler (`COWebViewClient.java`) answers without byte ranges and without a type, and the phone waits for a click to start a video | suspected (never on a phone) | items 10–12 apply to the phone's engine too | watch on first run |

Also seen: a linked *picture* beside the deck is not drawn (deck 32 slide 2; his deck has none):
not looked into further. His deck: no EMF/WMF, one SVG (slide 1, drawn), no audio.

**Harness additions** (`tests/fidelity/`): deck 32 (pictures with appear/fade/exit animations, a
group, crops, RGB/RGBA PNGs keyed white and black, SVG with a PNG stand-in, WMF, EMF, a linked
picture, a placeholder picture, the master's own picture, two videos with posters, one with the
"NULL" link); `probe.py` reports `media_kind`; **`slideshow.py` + `slidelayers.cxx`**: a slideshow
mode, run by `run.sh` after the report — builds a small client against the engine's headers (g++,
seconds; no engine build), asks the built engine for every slide's slideshow layers through COKit
(`createSlideRenderer`/`renderNextSlideLayer`, what the app asks), and reports empty animated layers
(off-slide shapes excepted), the layers together against the engine's PDF drawing, and videos handed
no address (`slideshow/slideshow.md`; `results/slideshow-before.md`).

Numbers (engine built on this machine, `--fonts layer`): corpus opens right 476/485, survives save
482/497 (deck 32: 21/25 and 21/26; fails: the RGBA keyed picture gone, the black frame not keyed, the
linked picture, the "NULL" video); slideshow layers 8/9 (deck 32's keyed picture). His deck: 271/278
animated layers drawn, 10 of 14 videos handed no address, 6 of the 7 embedded videos in a codec this
Qt cannot play. **Expected after the next build**: deck 32 opens 24/25 (the linked picture left),
slideshow 9/9; his deck 278/278 animated layers and every picture drawn; videos with no address
10 → 0 (items 11, 12; the 7 linked ones then point at files not on this machine), and a save keeps
all six MP4s. Video
playback in the desktop slideshow additionally needs remedy A.

Item 13's check: `slideshow.py` reads the slide's exported animations and counts the videos whose
starting step the slideshow can see (command matched to the video by shape hash); deck 32's videos
now have PowerPoint's "play on click". Now 0/2 (expected 2/2 after the build); his deck 0/14 → 14/14.
Corpus now: opens 476/485, survives 483/498 (the play step survives a save), slideshow layers 10/11.

Laid on both trees by `layer.lay_slideshow_media` (called from `lay_pptx_fidelity`): apply twice,
second run "0 written"; the engine files pass a syntax-only compile with the engine's headers; the
TypeScript passes each tree's own `tsc` (whole project, `--noEmit --allowJs`, 0 errors), `prettier
--check` and `eslint` (the checks the browser build runs). **Not built.**

### 17.9 What opening and saving lost, and slow saves (2026-11-24; `layer.lay_save_losses`)

- **Item 15 (`textbody.cxx`)**: a slide-number field with no cached text (`a:fld` without `a:t`, as
  WPS writes it) was read as an empty text and dropped on opening, so it was not shown and the save
  wrote an empty placeholder. A field with a type is no longer empty. Corpus deck 17b, 2/2 and 2/2.
  A deck already saved without its fields needs them put back.
- **Item 16 (`xmlfilterbase.cxx`)**: JPEG, PNG, GIF, WebP, video and MP3/M4A parts are stored in the
  zip, not deflated again. A 567 MB deck saves in 7.5 s (was 14.1), again in 4.1 s (was 9.8).
- After both, his deck's round trip keeps every text, field, animation effect, media file, note and
  hyperlink; the drawing of every slide matches to anti-aliasing. Left: each save trims shapes' sizes
  by 0.01 mm; notes' slide numbers are cached as "<number>"; empty `p:transition` and empty timing
  nodes are not written; pictures whose file is 0 bytes (broken before euoffice) are dropped.
- Harness: opens right 481/487, survives save 487/500, slideshow 11/11 and 2/2 (`--fonts bare`).

## 18. The slide panel: cut, copy, paste, and dragging many slides (2026-11-24)

Jim, on the installed desktop package (Impress, a long deck): *"cut/paste slides doesnt work, and
dragging slides around when many are selected doesnt like scroll continually while mouse is low
just jumpy janky."* Laid by `layer.lay_slide_panel` (both trees; the keys ride with the other
`Map.Keyboard.js` edits in `lay_excel_enter`). Upstream's text stays upstream's: named edits of
`browser/src/control/Control.PartsPreview.js`, `browser/src/map/Clipboard.js`,
`browser/src/map/handler/Map.Keyboard.js`; and one engine edit, item 14 (§18.2, the coordinator's
go-ahead of 2026-11-24: a fidelity fix).

### 18.1 Causes (proven = reproduced on this machine; read = from the source)

| # | What Jim saw | Cause | Proven? |
|---|---|---|---|
| 1 | Cut does nothing | The panel had no Cut in its menu; Ctrl+X on the panel was turned into a copy (`Clipboard._doCopyCut`: any cut with slides selected became `.uno:CopySlide`); the engine's own `.uno:Cut` acts on the slide's objects and leaves selected slides alone | the engine's side proven (`slideclip`: `.uno:Cut` with two slides selected changes nothing) |
| 2 | Ctrl+V pastes nothing (desktop) | In the desktop app the engine owns the clipboard (`qt/QtClipboard.cpp`) and a copy of slides offers only the engine's own formats (embed source, drawing, metafile, PNG), none of which the page's paste event can read; the editor then gave up ("Nothing we can paste on the clipboard") and never asked the engine | read (the formats in `sdxfer.cxx`, the paste path in `Clipboard.js`); the engine pastes slides fine when asked (proven) |
| 3 | Paste lands in odd places | The engine pastes after the last *selected* slide; the panel only switched the current slide | proven |
| 4 | Dragging many selected slides does not scroll while the mouse is low | While slides are dragged, the space of all but one moves to the end of the panel as padding. The panel is at most 95 % of its column and that limit leaves padding out, so with several slides the panel grew past the column's bottom: its bottom edge, where the drag scrolls, was out of sight. One slide: no padding, so it scrolled | proven (`dragsim.py`, upstream's file: one slide scrolls, three do not; with the fix both do) |
| 5 | Jumpy | The scroll moved a fixed 14 px per animation frame (faster on a faster screen) and stopped the moment the pointer left the panel past its end; where frames are held back during a native drag it moved only when the mouse did | proven for leaving past the end and for no frames (`dragsim.py`); whether the desktop app holds frames back during a drag is not known |
| 6 | (would have) moved the wrong slides | The engine always counts the current slide as selected; after a Ctrl+click that unselects it, a drag, copy or cut took it along | proven (`slideclip`) |
| 7 | Phone: a long press dragged one slide, with no scrolling | Upstream's touch drag selected the pressed slide alone and had no scroll | read |

### 18.2 What is laid

- **Cut**: in the slide menu (as in PowerPoint; not offered when every slide is selected: a
  presentation keeps one; read-only keeps Copy alone) and Ctrl+X on the panel = copy the selected
  slides, then delete them (`.uno:CopySlide`, `.uno:DeletePage`, in that order; the engine's copy of
  slides is a copy of their own, so they paste after the delete, here or in another deck; one undo
  brings them back). Proven headless: cut + paste in the same deck and into another deck put the very
  same slides (same ids) where pasted.
- **Paste after the current slide**: the panel's Paste and Ctrl+V let the other selected slides go
  first. Ctrl+V on the panel asks the engine directly in the desktop and phone apps. In the desktop
  apps, any paste the page cannot read (slides or shapes copied in another tab) now goes to the engine.
  The frame menu's Paste is offered in the desktop apps too.
- **Copy**: unchanged, except that the engine's selection is made the same as the panel's first.
- **The drag**: the dragged slides' space kept inside the panel (`box-sizing: border-box` during the
  drag); the scroll per second, rising with the square of the closeness to the end (64 px zone, up to
  1200 px/s at the end, up to 2400 px/s one zone past it), fractions carried; each tick on the next
  animation frame or a 24 ms timer, whichever comes first, so holding still keeps it scrolling; past
  the panel's top or bottom (in line with it) the drag keeps scrolling, the gap stays and a drop there
  drops at the gap; off to the side the gap closes as before. The insertion point is judged where the
  slides would be without the gap (the gap is an animated margin), so it cannot hop back and forth
  while the panel scrolls. Previews in view are looked for at most every 120 ms during a drag.
- **Many slides moved together, in order**: upstream already did (one `moveselectedclientparts`);
  proven. Before a drag of several selected slides the engine's selection is made the same as the
  panel's (point 6).
- **Phone**: a long press drags the way the mouse does (every selected slide when the pressed one is
  selected, the same gap, scrolling and drop).
- **Item 14, engine (`sd/source/ui/slidesorter/controller/SlsClipboard.cxx`, ~25 lines): copying
  slides never renames the originals.** Upstream renamed a copied slide "Name_clipboard0" when its
  name was also a master's name (so it could be found by name), and the new name stayed and was saved
  with the deck; the engine names imported PowerPoint slides after their layout, which are its masters'
  names, so most copies did it. A copy for the clipboard holds its pages in its own document as soon as
  it is made, so the originals get their names back right then, and so do the copies: pasted into
  another deck a copy keeps the name; pasted beside its original it is left unnamed (shown as "Slide
  N", as the engine does for any pasted slide whose name is taken). A drag inside the engine's own
  slide sorter still uses the unique names (the editor does not drag that way: it moves slides).

### 18.3 Checks (`euoffice/tests/slidepanel/run.sh`, about ten seconds, no build)

- `autoscroll.test.js` (the tree's own mocha, on the laid file of each tree): 11/11.
- `slideclip.py` + `slideclip.cxx` (a client built against the engine's headers, the engine of
  2026-11-22, run the way the kit runs it, with a clipboard shared by every document as in the desktop
  app): 9/9 — copy/paste in a deck, `.uno:Cut` refusing, cut/paste in a deck and to another deck,
  cutting the last slides, moving three non-adjacent slides in order, the current-slide fact and its
  remedy. Plus item 14's case (the originals keep their names, no two slides share one): it shows
  "WAITS (the engine build)" today (the engine of 2026-11-22 renames the originals); after the engine
  build run `EUOFFICE_ENGINE_BUILT=1 ./run.sh`, which counts it.
- Item 14: syntax-only compile of `SlsClipboard.cxx` with the engine's headers (`g++ -fsyntax-only`,
  `../euoffice-collabora/fidelity/syntax/check.sh`): clean; the file is the same in both trees.
- `dragsim.py` (headless Chrome on the laid file with the tree's CSS; transitions off, a 60 Hz frame
  clock standing in for the screen): laid 5/5, upstream 2/5 (fails: three slides dragged low, leaving
  past the bottom, no frames).
- Each tree: `tsc` (whole project, `--noEmit --allowJs`, 0 errors) and `eslint` on the three files;
  `prettier` passes but skips them (upstream lists them in `.beforeprettier`). apply.py twice on both
  trees: second run "0 written".

**Not built**; never run in the app. The editor's part needs only the next package build; item 14
needs the engine build (the sd library).

### 18.4 Questions for Jim

1. Cut with every slide selected copies only (a presentation keeps one slide). PowerPoint lets the
   deck go empty. Keep?
2. (Decided by the coordinator, 2026-11-24: mend it. Laid as item 14.)

## 19. The phone, usable (2026-12-08)

Jim, after testing the Android app: "edit button hidden behind menu buttons at bottom", "can't
even access any menu or nothing … just a buggy thick wall of text and a button hidden that I can't
press", "can't see or interact with comments", "zoom in out glitches". **Nothing below was seen on a
phone.** What ran is the phone's own built editor page in headless Chrome set up as a phone, with a
made-up kit in place of the engine (`euoffice/tests/phone/`), and the app build.

### 19.1 Causes (proven = reproduced on this machine; read = from the source)

| # | What he saw | Cause | How known |
|---|---|---|---|
| 1 | The Edit button under the navigation buttons; no menu, no bar: a wall of text | **Ours.** An app targeting Android 15+ is drawn under the status bar and the navigation buttons. Upstream keeps the editor's page out from under them (and above the keyboard) with a listener on the web view that turns the bars' sizes into margins, set in `onCreate`. Android hands those sizes out once at the start and then only when they change. Our 5f (2026-11-27: a document from another app is copied off the main thread before the editor is set up) moved the set-up, and with it the listener, to after that hand-out: the listener never ran. The page's top bar (Back, comments, More: 38 px) lay under the status bar, the Edit button (16 px above the page's bottom) and the editing toolbar under the navigation buttons, until a keyboard or a rotation changed the sizes. Upstream has the same hole on the first start after an update (its unpacking is asynchronous too). | **read** (the laid `LOActivity.java`; Android's `View.setOnApplyWindowInsetsListener` only stores the listener: SDK sources 36.1). The page itself is whole: in the page run as a phone, Back, comments, More and Edit are on the screen and touchable (proven) |
| 2 | Comments neither seen nor reachable | Two things. The comments button is in the top bar (cause 1). And **upstream's**: while only looking (how every document opens on a phone) the bar hides its editing buttons and shows the comments button again; hiding is queued, showing first asks "is it hidden?" (not yet), so nothing is asked for and the queued hiding then runs. The button was gone until Edit was tapped. | **proven** (`phone.mjs` on the page inside the APK of 2026-11-27: the button has no size while looking) |
| 3 | Pinch zoom glitches | **Upstream's**, this release (its zoom is being moved off the map): while two fingers move nothing is drawn; when they lift, the zoom jumps to the next whole level in that direction however small the move, and the place that was between the fingers is put in the middle of the screen. One owner already: the web view's own zoom is off (upstream's viewport), our desktop zoom keeper in `branding.js` leaves on Android. | **proven** (`pinch.mjs --upstream` on the APK of 2026-11-27: drawn ×1.00 throughout; a 3 % wobble moved a level; the place landed 1 800 to 5 500 twips away, 1 440 = an inch) |
| 4 | Undo and Redo in the bar not in the family's glyphs (found on the way) | Ours: this release numbers the ids of the bar's engine commands (`undo14`; the name is in `modelid`), so `branding.css`'s `#undo` / `#redo` never matched. | proven (the page's own elements) |

### 19.2 What is laid

- **5g, the bars** (`android/apply.py`, one line in `LOActivity`): the sizes are asked for again
  (`requestApplyInsets`) right after upstream's listener is set, wherever the set-up happens.
  Upstream's margins then do the rest: status bar, navigation bar (buttons or gesture line), the
  keyboard, the sides.
- **5h, comments while looking** (one condition in `Control.MobileTopBar.ts`): the comments button
  is not hidden in the first place. Looking: the button lists the comments and their replies.
  Editing (one touch on Edit): upstream's own phone sheet does the rest: ＋ adds, a comment's menu
  has Reply, Remove, Remove Thread, Resolve, Resolve Thread. Nothing of ours is drawn.
- **5i, the pinch** (`ZoomControl.ts`: two methods of ours, three one-line hooks): the page follows
  the fingers, drawn by the layout's own zoom frame (`beginZoom` / `stepZoom` / `endZoom`, what
  upstream's animated zoom from the menu uses); when they lift the zoom settles on the NEAREST level
  (a move of a third of a level or more never falls back to where it began; a wobble changes
  nothing) and what was under the fingers stays under them (the layout centres the point it is
  given: it is given the one that puts the pinched place back). A pinch the system takes away is
  settled too. The multi-page and vector layouts, which place the anchor themselves, keep upstream's
  way. Phone tree only.
- **The bar's Undo and Redo** in the family's glyphs as meant since 2026-11-22, dimmed when there
  is nothing to undo (`branding.css`; both ways of naming them).

### 19.3 Checks (`euoffice/tests/phone/run.sh`, about a minute; `--apk` for the page inside a built APK)

- `phone.mjs`, at 412 and 360 wide: looking, Back, comments, More and Edit are on the screen and a
  finger reaches each; comments listed; More opens the menu; Edit starts editing (the app is told
  `EDITMODE on`); editing, Done, Undo, Redo, formatting, Insert, comments, More and the bottom
  toolbar are on the screen, also with the page shortened as by a keyboard; the comments sheet has
  its add button, a comment's menu its entries, and Resolve asks the engine for that comment.
  On the APK of 2026-11-27: 4 fail (the comments button while looking, both widths).
- `pinch.mjs`: apart, together, a small pinch, a wobble, while looking and while editing, and after
  a pinch cut short: the page follows (drawn at ×1.35, ×1.77 …), the place stays within 4 twips
  (zooming out to the page's width it is centred across again), no script error.
- `insets.py`: the laid Java has the listener, its four margins, and the new request after it. A
  reading, not a run.
- The made-up kit draws no page: tiles, blur and tearing while pinching were NOT seen. The frame
  scales the tiles there are and the engine sends sharp ones after the zoom settles, as in
  upstream's animated zoom.

### 19.4 Still open

- **A phone.** The first thing to look at: open a document from the Files app; the bar is under the
  status bar's clock, the pencil above the navigation buttons; rotate; bring up the keyboard.
- (Entering editing set a text document to 100 %: the zoom stays since 2026-12-17, §20.)
- Reply / add / resolve need Edit first (upstream: looking is read-only). One touch now that the
  pencil is reachable; a "reply" straight from looking would be ours to build.
- The screen's cut-out in landscape is not in upstream's margins (status bar, navigation, keyboard
  only); on most phones the bars' sizes cover it.
- Upstream looks for `branding-mobile.css` and the build has none (a 404 in the page's log, harmless;
  its hook for phone-only CSS, free to use).

## 20. The page stays on the screen, and a comment opens where it is (2026-12-17)

Jim: "euoffice mobile is also very broken - comments dont load, zoom is glitchy and jumpy, desktop also loading is jumpy
weird looks sometimes … dont like when document flahses away with cartoony shadow lines". Measured in the real program with
its engine, every drawn frame looked at (`tests/zoom/zoom.mjs`; before = the package of 2026-12-16):

| Text, desktop | before | now |
|---|---|---|
| frames with grey bars, four quick notches in | 6 of 12 | 0 |
| what is under the pointer moves, at most (up and down) | 279 px | 1 px |
| largest step between two frames | ×1.20 | ×1.05 |

**`layer_zoom.py`, desktop and phone.** Causes: upstream draws a page only from tiles of the exact zoom it is at and paints
a "loading skeleton" (the grey bars) until they come; it dropped the tiles in view half a second after the window lost the
focus; a zoom put what was under the pointer in the middle of the screen; the phone's pinch fix of §19 left slides out; a
resize fitted the page to the width again over a zoom the person had chosen; Edit went to 100 %. What is laid is listed at
the top of the file. Sheets keep upstream's zoom frames.

A note for the next change there: a `SimplePoint` keeps twips, so its pixels change with the zoom. A place on the canvas is
kept as plain pixels.

**`layer_comments.py`, phone.** The comments did load. Touching a commented passage or cell opened nothing (upstream opens
one at its place only on slides, and there only from the middle of the marker), and the touch reached the engine twice, as a
double click that chose a word. Now one touch is one click. Looking: it opens the comment. Editing: it puts the caret there,
and the bar's button opens the comment the caret stands in. Editing one slide, other slides' markers no longer stand on the
empty board.

Checks: `tests/zoom/` (text and slides), `tests/phone/comments.sh` (the phone's page with the real engine, text, sheet and
slides, about three minutes), `tests/phone/run.sh`. `tests/zotero/run.sh` takes another built page with `EUZ_DIST`.
**Not seen on a phone.**

## 21. Comments on the phone (2026-12-20)

Jim: "any comment tap brings up list of all comments, and tapping on a comment from list should jump to where it is in
text. Comment area can use the drag like eumaps list". `layer_comments.py`: a tap on a mark opens that comment alone, with
a way to all of them; a comment chosen in the list moves the page to its place and marks it; the sheet is pulled up and
down by its handle. With it, a document's page fits a phone's width (room was kept for a comment column that a phone never
shows). `euoffice/tests/phone/comments.sh` checks a text, a sheet and slides in the phone's own page. Not tried on a phone.

## 22. Dark from the first screen, also when another app opens the editor (2026-12-22)

Seen: on a fresh install, euview's Edit handed euoffice a document and "Your name" came up light. The dialog is ours
(`EuofficeAuthorName`), and it does follow the app's theme (`EuofficeDialog`, light and night). What was wrong is under it:
the editor's whole context was in the phone's mode. Upstream tells AppCompat the theme choice in `onCreate`. For the first
screen of a process that is after its context is made, so the choice is only written over the resources of a context made
in the phone's own mode, and Android writes it back. Through the start screen nobody saw it: that screen had told the
choice before the editor's context was made. Straight into the editor (euview's Edit, "Open with", an `eu://euoffice/doc`
link) on a phone in light mode, every platform dialog of the editor was light: "Your name", the loading bar, the save and
convert questions.

Laid: `EuofficeTheme.before` (layer-only, `android/layer/lib-java/`), called from `attachBaseContext` of the two screens a
process can start with (`LOActivity`, `LibreOfficeUIActivity`; one named edit each in `android/apply.py`). The choice
(Settings › Theme; Dark when none was made) is then part of the context itself. Nothing the dialog asks or does changed,
and its field still starts empty.

Checked on an emulator (Android 17, the family-signed APK, a made-up document, the editor started with ACTION_EDIT as
euview does): the build before, phone in light mode: "Your name" light. This build, the same: "Your name", the loading bar
and the editor dark; the start screen and Settings › Theme's chooser dark. Light chosen in Settings, phone in dark mode:
the loading bar and the editor light.

**Second pass, the same day.** The status and navigation bars' icons take the tone of the chosen theme from the editor's
first frame: `android:windowLightStatusBar` and `windowLightNavigationBar` on `LibreOfficeTheme.Base`, from `eu_light_bars`
(`branding/android/values*/eu_family.xml`). Upstream sets the tone only once the editor is set up, so with Light chosen
the icons were white on the light ground until then.

Checked on the emulator, the launch captured as a run of pictures and the bars read in each:

| Choice | Phone light | Phone dark |
|---|---|---|
| none (Dark) | dark ground, light icons, from the first frame of ours | the same |
| Light | light ground, dark icons | the same, after one frame while Android turns the icons from its dark opening screen |
| As the device | light ground, dark icons | dark ground, light icons |

Under a dialog the ground is dimmed and Android shows light icons on it, in every case: that is the platform's.
The opening screen (the mark, before the app runs) is Android's; on that day it followed the phone's mode. Since
2026-12-23 it is always dark on Android 12 and later (§24).
The questions were brought up in both themes and follow it: "Confirm File Format" (a .txt), "Opened in read-only mode"
(a document handed over without leave to write), "This document is read-only. Do you want to make a copy for editing?".

**From euview, both installed** (euview's release build and this APK have the same signer; a fresh euoffice, phone in
light mode, a made-up .docx): Edit in euoffice in euview; "Your name" dark, a made-up name typed; the document open in
euoffice; Edit, a word typed into a line, Done: the file euview had opened holds the word (comments kept); opened in
euview again, its Text view shows the word. Back from euoffice returns to euview. The first time round euview was gone
on the way back and Back landed on the home screen: the emulator's WebView had ended euview's process while it was in
the background (SIGILL in WebView's `onTrimMemory`, in its own library), on a 4 GB emulator with the engine loading.

**Not tried on a real phone.**

## 23. The page as wide as the phone when a document opens (2026-12-22)

Seen in §22's round: a made-up text document with comments opened with its page 37 % of the phone's width, though §21
says a page fits it. Two faults, both in the page's first fit, neither the emulator's nor the hand-over's (the same
from the start screen, upright and on its side, with and without the "Your name" ask):

- **Text with comments.** §21 mended one of the two places that keep room beside the page for a column of comments a
  phone never draws. The other is the first zoom as the document opens (`setInitialZoom`). Mended where both meet
  (`_writerDynamicZoom`).
- **Slides while only looking.** A phone shows them one under the other, and the first fit took the height of all of
  them together: it asked for less than the smallest zoom and got the smallest. One slide is what has to fit
  (`_recalcZoom`).

Both in `layer_comments.py` (the phone's page). Measured on the emulator (1080 × 2400, Light chosen, the white page's
width read from the picture; made-up documents handed over with ACTION_EDIT):

| Document | Upright, before | Upright, now | On its side, before | On its side, now |
|---|---|---|---|---|
| A4 text | 93 % | 93 % | 87 % | 87 % |
| A4 text with a comment | 37 % | 93 % | (not turned) | 87 % |
| Letter text | 80 % | 80 % | | |
| Letter text with a comment | 38 % | 80 % | (not turned) | 89 % |
| A5 text | 79 % | 79 % | | |
| A4 text, lying | 91 % | 91 % | | |
| one slide, 16:9 | 87 % | 87 % | | |
| two slides, 4:3 | 94 % | 94 % | 20 % | 42 %, a whole slide in the height |
| eight slides, 16:9 | 60 % | 87 % | 27 % | 56 %, a whole slide in the height |

A4 with a comment from the start screen's Open: 93 %. Entering Edit in the eight slides keeps the slide at 87 %.
A sheet has no page to fit. What is left of the width is the zoom's steps: the page takes the largest of the
editor's zoom levels (each 1.2 times the last) that fits, so Letter and A5 stand a step short at 80 %; the layer's
zoom (§20) glides to those levels on purpose. `tests/phone/run.sh --apk` and `tests/phone/comments.sh` pass.
**Not tried on a real phone.**

## 24. The opening screen is always dark (2026-12-23)

Jim, 2026-12-23: the screen Android shows with the mark before an app draws is dark in every family app, whatever
the phone's mode and whatever theme was chosen (docs/FAMILY_UI.md §19). euoffice's followed the phone: on a phone in
light mode it opened on `#F5EFE6` and then turned dark.

**What was done.** One item in the layer's `LibreOfficeTheme` (`euoffice/android/apply.py`):
`android:windowSplashScreenBackground` is `#0D0A08`, the mark's own ground, in the day and the night resources
alike. Android 12 and later draw the opening from it and choose light bar icons themselves on a dark ground.

**What was not, and why.** On Android 8 to 11 there is no such item: the opening is the window's own ground
(`android:windowBackground`), and Collabora's start screen, its dialogs and the editor's first frame stand on the
same ground. Making it dark for a person who chose Light risks a pale-on-dark page somewhere, and there is no phone
of that age here to look at. Left following the phone there.

**Seen** on the emulator (Android 17, the arm64 APK by translation, network off, three cold starts in each phone
mode, one of them with animations ten times slower): `#0D0A08` with light bar icons, then the start screen on
`#14110E`. No pale picture. `scripts/check-family-look.py` holds the line (kind `opening`).
**Not tried on a real phone, nor on Android older than 12.**
