# euview: what to build it on (the base question, re-opened)

Written 2026-11-20 by a research agent. This is research and design only;
no euview code was changed.

Jim, verbatim: *"i dont think you took my point about euview borrowing
from open source tools and having a research agent design that seriously
enough. that could more quickly get euview up to really a competitive
document editor/viewer that we can then customize into eu style and add or
modify features flexibly as users want them."*

`docs/EUVIEW.md` ruled out building on a whole open-source app in one
paragraph ("Embed libraries, don't fork apps … would have to be reskinned
… kept in step with upstream forever"). This family already answers "kept
in step forever". eubrowser is Firefox plus a thin layer, and eumail is
Thunderbird plus a thin layer. In both, upstream's source lives outside the
repo and `apply.py` lays our changes on top, so taking a new release is one
command. This document takes that route seriously, aiming at what Jim
asked for: **a competitive viewer and editor**, then given the eu look.

Every repository named below was shallow-cloned and read (in the session
scratchpad, never in this repo). Facts from the code carry the file or
commit they came from. Anything not checked against a source says **(not
verified)**.

---

## 0. The answer in brief

**Recommended: route C, "family shell plus upstream engines".** euview
stays our own Compose app: start screen, recents, places, the Zotero
library, the family look and the seam. For the hard kinds it hosts whole
upstream **viewer engines**, each fetched outside the repo at a release and
laid with a small `apply.py` layer, the way eumail is built:

- **PDF, EPUB and saved web pages: Zotero's own reader** (`zotero/reader`,
  AGPL-3.0; it is built on pdf.js and epub.js). It is exactly the
  component that Zotero's Android app switched to for PDFs in autumn 2026.
  On Android it is built as a page *view* only: Zotero draws the toolbars
  natively and talks to the view through a 357-line bridge. So our
  Compose chrome goes around their page view, wearing the eu look
  completely. It provides highlight, underline, note, text, ink, eraser,
  image (area), undo/redo, search, outline, thumbnails, reading mode and
  read-aloud segments.
- **Zotero's PDF worker** (`zotero/pdf-worker`, AGPL-3.0). It writes
  annotations *into* the PDF file and imports them, and it rotates and
  deletes pages.
- **Office documents: OpenDocument.core** (MPL-2.0). This is the engine of
  OpenDocument Reader, published as one Maven AAR, so no NDK is needed. It
  shows ODF, OOXML, legacy Office and Apple iWork files laid out as pages,
  and supports light editing: text, formatting, sheet cells with formulas.
- **Other ebook formats (MOBI, AZW3, FB2, CBZ): foliate-js** (MIT), the
  engine behind Readest, Foliate and Librera's no-MuPDF builds.
- **Pictures, media, text and code** stay on the libraries already picked
  (Telephoto + Coil, Media3, the shared viewers + Highlights). For these,
  libraries really are the best fit.

Why this route rather than the others. No single open-source app is
competitive across all of euview's kinds (§2). The two that come closest
in quality for one kind are Zotero's reader (PDF/EPUB annotation) and
LibreOffice (office). Both are *engines* with a cleanly separable UI, and
both are laid exactly the way eubrowser and eumail are laid. The web-based
engines also sidestep the repo's Kotlin 2.0 pin, which today holds every
Kotlin library back (`docs/EUVIEW.md` §"The build's Kotlin and Compose").

Decisions only Jim can make are listed in §5.3.

---

## 1. What "competitive" means

Bar-setters are named for reference only. Proprietary apps are marked (P).
"Open" means open source.

### PDF
Expected: fast rendering at any zoom; text search with every hit marked;
select and copy; outline and links; **annotate** (highlight, underline,
strike, sticky notes, free text, ink/pen with palm rejection, shapes,
stamps/images); **fill forms** (AcroForm); **sign** (drawn or saved
signature); page thumbnails; **reorder, rotate, delete, insert and merge
pages**; **reflow / reading mode** for small screens; night and sepia page
themes; password-protected files; save in place or as a copy; read aloud.
- Bar: Adobe Acrobat Reader (P), Xodo (P), Foxit PDF (P), PDF Expert (P,
  iOS), Samsung Notes PDF annotation (P). Open: Zotero's reader, Firefox's
  pdf.js editor, MuPDF (the full app).

### Office documents
> Deeper office research (2026-11-20; it supersedes the office notes in §2.3, §2.4, §2.14 and §5.3 here): `docs/EUOFFICE_RESEARCH.md`.

Expected: open docx/xlsx/pptx/odt/ods/odp/rtf/doc/xls/ppt **with real
layout** (pages, fonts, tables, charts, slides as drawn); edit text and
formatting; edit cells with formulas that recalculate; light slide edits;
track changes visible; export to PDF; password-protected OOXML.
- Bar: Microsoft Word/Excel/PowerPoint (P), Google Docs/Sheets/Slides (P),
  WPS Office (P), ONLYOFFICE Documents (P-ish: open server, mobile app
  status unclear (not verified)). Open: Collabora Office / LibreOffice
  (full editing), OpenDocument Reader (view and light edit).

### Ebooks and comics
Expected: EPUB 2/3 (reflowable and fixed layout), MOBI/AZW3, FB2, CBZ/CBR,
TXT; fonts, size, margins, themes; paged or scrolled; **reading position
remembered**; highlights and notes with export; **dictionary** lookup on a
held word; **TTS** read aloud with the sentence followed; table of
contents; search; library with covers; collections.
- Bar: Moon+ Reader Pro (P), ReadEra (P), Google Play Books (P), Kindle
  (P), Apple Books (P). Open: KOReader, Readest, Librera, Book's Story,
  Thorium (desktop).

### Images
Expected: deep zoom that stays sharp (sub-sampled tiles); swipe through a
folder; HEIC/AVIF/JPEG XL/WebP/GIF animation/SVG; **RAW** (DNG at least,
CR2/NEF/ARW ideally); EXIF info; **light editing** (crop, rotate, straighten,
exposure/colour, filters, markup); set as wallpaper; share.
- Bar: Google Photos (P), Samsung Gallery (P), Snapseed (P, editing). Open:
  Aves (Flutter), Fossify Gallery.

### Text, code, Markdown
Expected: open huge files quickly; syntax colours; find and replace; line
numbers; soft wrap; encodings; **edit and save back**; Markdown preview
with tables, tasks and code blocks; undo history.
- Bar: Obsidian (P), iA Writer (P). Open: Markor, Acode, Squircle CE.

### Media and archives
Expected: play nearly every codec, subtitles, speed, resume, PiP,
background audio; archives zip/7z/rar/tar.* listed and browsed with
entries opened in place and extracted.
- Bar: VLC (open), MX Player (P), mpv-android (open); ZArchiver (P), RAR
  (P), Material Files (open).

### Reference work (Zotero)
Expected: browse the library (collections, tags, items, notes); open
attachments in a reader whose **annotations are Zotero annotations**
(they appear in Zotero on the desktop); add items; cite.
- Bar: Zotero for Android and iOS (open, AGPL; both now use Zotero's web
  reader). Historically: PaperShip, ZotEZ² (P).

---

## 2. Survey of open-source whole apps

How each one was judged on licence: the family is open source and
non-commercial, and it already ships AGPL code (libsignal in eumessages).
So GPL-3.0, AGPL-3.0 and MPL-2.0 are all acceptable. Combining GPL-3.0 or
AGPL-3.0 code into euview makes the whole of euview that licence when
distributed. MPL-2.0 is copyleft per file only.

"Layer difficulty" means how hard an eubrowser-style layer would be:
rename, family colours, the family seam provider, our start screen,
removing network and telemetry, and a few named patches.

### 2.1 Zotero for Android: `zotero/zotero-android` (AGPL-3.0)
- **Activity:** very active; last commit 2026-11-19 (versionCode 297).
  Corporation for Digital Scholarship staff. No GitHub releases; ships
  through Play.
- **Stack:** Kotlin **2.4.10**, Compose (488 of 1,239 Kotlin files use
  Compose), Hilt, **Realm** database, Retrofit. One `app` module, about
  107k lines. Seven git submodules: `reader`, `document-worker`,
  translators, translate, utilities, styles, locales.
- **Its PDF engine, important:** the build still depends on
  **Nutrient/PSPDFKit 2024.4.0**, a *proprietary commercial SDK* fetched
  from Nutrient's own Maven (`buildSrc/.../Libs.kt`;
  `app/build.gradle.kts` reads `pspdfkit-key.txt`, and without the key it
  logs "Using PSPDFKit without a key"). Twenty-seven source files still
  reference it. However, since September–October 2026 ("Reader v2",
  commit "Fix for ItemDetailsScreen not redirecting to a New Reader Screen
  and instead opening the Nutrient's implementation when opening a PDF",
  2026-10-24), **PDFs, EPUBs and snapshots all open in the new web
  reader** (`AllItemsViewModel`: `application/pdf` → `showReader`). Nutrient
  looks like a legacy path that is on its way out (not verified: whether
  any path still reaches it).
- **Telemetry and network:** Firebase Crashlytics; INTERNET; all content
  comes from zotero.org sync (Web API with the person's login) plus
  optional WebDAV for files. **It cannot read a Zotero data folder.** Its
  library is in Realm in private storage, and it exposes no provider to
  other apps.
- **Separability:** excellent where it matters. The reader's host code
  (`screens/reader`, 138 files, 13.2k lines) touches the database in only
  one file. The page view itself is the web bundle (§2.2).
- **APK size:** not on GitHub or F-Droid (not verified).
- **Build:** Gradle plus `scripts/bundle_*.sh`, which need Node to build
  the reader and worker bundles. No NDK of its own.
- **Features vs §1:** the best open PDF/EPUB annotator on Android, and a
  full Zotero library with sync. No office, images, text editing, archives
  or general file opening.
- **Layer difficulty: medium-hard.** Rename and colours are easy (the
  theme is two files, `uicomponents/theme/Color.kt` and
  `themem3/ColorM3.kt`). Removing Firebase is a small patch. Removing
  Nutrient is **not** small (27 files) unless upstream drops it first.
  It is account-centred: no account means no library.
- **Verdict:** wrong as euview's base. It is a networked Zotero client, not
  a file viewer. Its **reader engine is the prize** (§2.2). A layered
  "euzotero" is a possible separate app later (§4).

### 2.2 Zotero's reader engine: `zotero/reader` (AGPL-3.0), with `zotero/pdf-worker` (AGPL-3.0)
- **Activity:** very active (last commit 2026-11-17). The same code runs in
  Zotero 7/8 desktop, zotero.org, iOS and Android.
- **What it is:** React + a Zotero fork of **pdf.js** + a fork of
  **epub.js**, plus structured-document text, MathJax and darkreader.
  `package.json` has a `build:android` target (`PDFJS_CONFIG=mobile`).
  The Android entry `src/index.android.js` builds **only the `View`** (the
  pages plus the annotation layer). Every toolbar, sidebar and popup is
  drawn by the host app. The bridge is a set of `window.*` calls (createView,
  setTool, addAnnotation, editAnnotation, deleteAnnotations, undo/redo,
  search, navigate, setAppearance, setReadingModeEnabled, renderThumbnails,
  getReadAloudSegments, enterPassword…) and events back (onSaveAnnotations,
  onSetOutline, onChangeUndoHistory, onSelectAnnotations…).
- **Annotations** are posted to the host as Zotero-format JSON (type,
  position, colour, text, comment, pageLabel, sortIndex). The host stores
  them; the reader does not write the PDF.
- **pdf-worker** (`src/index.js` actions) covers the editing the reader
  doesn't: `pdf.writeAnnotations`, `pdf.importAnnotations` (plus Mendeley
  and Citavi imports), `pdf.deletePages`, `pdf.rotatePages`,
  `pdf.getFulltext`, `pdf.renderAnnotations`. It runs headless in a
  WebView, as Zotero Android already bundles it (`pdf-worker/`).
- **Theming:** SCSS theme maps `src/common/stylesheets/themes/_light.scss`
  and `_dark.scss` (accent-blue, accent-gold…). Family colours go there as
  a layer file. Page appearance (dark, sepia) is set by the host via
  `setAppearance`.
- **Network:** read-aloud has a `remote` provider (Zotero's cloud voices)
  and a `browser` provider. In a WebView with no INTERNET the remote one
  simply cannot connect. The layer should hide it, and euview speaks the
  segments through Android's own TextToSpeech instead (Zotero Android has
  no TTS of its own; no `TextToSpeech` in its source).
- **Size:** built bundle (pdf.js mobile + cmaps + standard fonts + wasm
  decoders + epub.js + React + MathJax) estimated 6–15 MB (not verified;
  measure at the first build). For comparison, GrapheneOS's whole pdf.js
  viewer APK is 4.6 MB.
- **Kotlin pin:** irrelevant. It is JavaScript, built by Node.
- **Gaps:** interactive **form filling** in Zotero's pdf.js fork (not
  verified; likely off). No page *reorder/insert/merge* (worker does
  rotate and delete only). Large scanned PDFs pressure WebView memory:
  Zotero fixed a renderer-killed crash on 2026-11-18, and the fix is worth
  copying.
- **Layer difficulty: low.** The UI we would otherwise reskin isn't in the
  bundle. Our layer is a theme file, a CSP and a couple of named patches.

### 2.3 Collabora Office Android / LibreOffice Viewer (MPL-2.0)
- **Activity:** very active. Collabora development moved to Gerrit
  (gerrit.collaboraoffice.com); the GitHub repo `CollaboraOnline/online` is
  now issues plus a read-only mirror (`online.mirror`, last commit
  2026-11-20). The **engine is LibreOffice core**, now an `engine/`
  folder inside the same monorepo. LibreOffice's own Android viewer is on
  F-Droid (`org.documentfoundation.libreoffice`, 26.2.7.3, added
  2026-11-09).
- **Stack:** the Android app (`android/`, about 6.2k lines of Java) is a
  thin shell. Collabora's JavaScript UI runs in a WebView over LibreOfficeKit
  (native). The manifest asks for INTERNET, MANAGE_EXTERNAL_STORAGE and
  WRITE_EXTERNAL_STORAGE.
- **APK size:** LibreOffice on F-Droid is **75–90 MiB per ABI**. Collabora
  is similar (not verified).
- **Build:** the hardest of all. Cross-compiling LibreOffice for Android
  with NDK 27–30, autogen, hours, tens of GB (per `android/README.md`).
  There is no "artifact mode" like Firefox's prebuilt engine (not verified
  that none exists).
- **Features:** the only open, **true-layout office editor** on Android:
  Writer, Calc, Impress, Draw, export to PDF.
- **Layer difficulty:** the shell layer is easy (small Java shell, and the
  web UI themes through CSS). The cost is owning the engine build every
  release.
- **Verdict:** the right answer *only* if Jim wants full office editing.
  Even then, it is a separate app (an "euoffice", laid like eumail), not
  inside euview: 80+ MB and a multi-hour build would dominate a viewer.

### 2.4 OpenDocument Reader: `opendocument-app/OpenDocument.droid` (MPL-2.0; the core `OpenDocument.core` MPL-2.0)
- **Activity:** active. App v4.25.0 and core v7.8.0, both 2026-11-14.
  Small team (Tom Tasche, Andreas Stefl). Note: the app is now MPL-2.0,
  not GPL as the brief remembered.
- **Stack:** Kotlin, Android Views, about 15.7k lines. **The engine is a
  single Maven Central AAR `app.opendocument:odr-core-android`** (Java
  bindings plus `libodr_jni.so`). README: "no NDK, no python, no conan".
  The core (C++) translates a document to HTML shown in a WebView.
- **Network:** the manifest has **INTERNET**, because the core serves
  pages from a **localhost HTTP server** (`CoreLoader.kt`: `HttpServer`,
  `server.bind(…)`, port 29665). Ads, billing and Play review only in the
  "Lite" flavour; the "Foss" flavour links none. Analytics and crash
  reporting log only locally (its CLAUDE.md).
- **APK size:** Foss APK 42.7 MB (GitHub, all ABIs). F-Droid lists about
  39 MiB.
- **Features:** opens ODF, OOXML, doc/xls/ppt (also password-protected),
  Pages/Numbers/Keynote, PDF, text, CSV, Markdown, ZIP and images. Since
  4.25 it shows page headers/footers, numbered headings, slides with
  gradients and shapes. **Editing** (Foss = Pro): paragraphs, formatting,
  sheet cells with formulas that recalculate, "PDF marks". Search, TTS,
  night mode, print.
- **Layer difficulty:** as a whole app, medium (Views, its own landing
  screen). **As an engine, low**: the AAR is a library under our screens.
- **Verdict:** the practical office engine for euview. Much better than
  euview's own text-only readers, far smaller than LibreOffice. The one
  catch is the localhost server, which needs INTERNET (§5.3).

### 2.5 MuPDF Android viewer: `ArtifexSoftware/mupdf-android-viewer` (+ `-fitz`) (AGPL-3.0)
- **Activity:** steady; updated with each MuPDF release (1.28.5,
  2026-09-25).
- **Stack:** Java Views, **3.5k lines**, plus the MuPDF native library (NDK
  build, or Artifex's Maven AAR). README: "a simplified variant of the full
  MuPDF Android app that only supports viewing documents. The annotation
  editing and form filling features are not present here."
- **APK size:** F-Droid 16 MiB.
- **Features:** PDF, XPS, EPUB (as pages), CBZ, FB2, MOBI viewing;
  search; outline. No annotation UI.
- **Verdict:** the viewer app is too thin to be a base. The **engine**
  (`fitz`) remains the strongest native option if form filling, page
  assembly or annotation writing are wanted without a WebView (+12–15 MB).

### 2.6 Librera Reader: `foobnix/LibreraReader` (GPL-3.0)
- **Activity:** very active despite the README's "frozen" notice: releases
  10.1.7 and 10.1.9 both on 2026-11-20.
- **Stack:** Java Views, **1,601 Java files / 270k lines**, MuPDF (a 23 MB
  `libmupdf.so`) plus DjVu, doc/mobi converters and more through its own
  NDK `Builder/`. The newer "JS" flavours drop MuPDF for **PDFium + foliate-js**.
- **Network and permissions:** INTERNET, MANAGE_EXTERNAL_STORAGE,
  biometrics, notifications…; Firebase Analytics and AdMob in the Play
  flavours (F-Droid flavour clean).
- **APK size:** 36 MB arm64 (MuPDF), 14.6 MB arm64 (JS flavour), 123 MB
  universal.
- **Features:** the broadest *reader*: PDF, EPUB, MOBI, AZW3, DjVu, FB2,
  CBZ/CBR, DOC/DOCX, RTF, OPDS catalogues, TTS, dictionaries, PDF
  annotation (highlight, ink). Not an editor of office files.
- **Layer difficulty: hard.** An enormous View UI with its own
  look in hundreds of layouts. Making it "wear the eu look" means many
  large patches, which breaks the small-patch rule. Stripping permissions
  touches its core file browser.
- **Verdict:** a superb engine collection to learn from (and its JS
  flavour shows the same direction recommended here), but not a base.

### 2.7 KOReader: `koreader/koreader` (AGPL-3.0)
- **Activity:** very active (31k stars, commit 2026-11-20; release
  v2026.07.1).
- **Stack:** Lua (210k lines) on its own C base (`koreader-base`:
  MuPDF, crengine, djvulibre…). Draws its **own UI** pixel by pixel (built
  for e-ink); Android is a LuaJIT launcher (`android-luajit-launcher`).
- **Permissions:** INTERNET, MANAGE_EXTERNAL_STORAGE, QUERY_ALL_PACKAGES,
  REQUEST_INSTALL_PACKAGES, WRITE_SETTINGS…
- **APK size:** 28.7 MB arm64.
- **Features:** best-in-class *reading* (typography, highlights, dictionary,
  statistics, sync), PDF reflow (k2pdfopt).
- **Layer difficulty: very hard.** No Android widgets, no Compose. The eu
  look would mean rewriting its widget set. Its Lua toolchain is foreign
  to the family.
- **Verdict:** not a base. Its PDF reflow (k2pdfopt) is a possible idea
  source for "reading mode" (Zotero's reader has its own).

### 2.8 Readest: `readest/readest` (AGPL-3.0)
- **Activity:** very active (26.5k stars; v0.12.20, 2026-11-05).
- **Stack:** Tauri (Rust) + Next.js/React; books rendered by **foliate-js**.
- **Permissions:** INTERNET, MANAGE_EXTERNAL_STORAGE, BILLING, AnkiDroid,
  install packages…; cloud sync, online dictionaries and translation.
- **APK size:** 55 MB arm64.
- **Features:** a modern, polished reader (EPUB, MOBI, AZW3, FB2, CBZ, PDF
  via pdf.js), annotations, TTS, dictionary, sync.
- **Layer difficulty: hard.** Rust plus Node plus Android toolchain. A whole
  React UI to restyle. Many network features to cut.
- **Verdict:** not a base. It shows that **foliate-js** is production-grade.

### 2.9 Book's Story: `Acclorite/book-story` (GPL-3.0)
- **Activity:** last release v1.8.0 (2025-10-13); commits to 2026-11-05.
  The README warns it "will no longer be available" on certified devices
  after Android's developer-verification change.
- **Stack:** Compose (444 files), 46k lines, one module.
- **APK size:** 26.6 MB.
- **Features:** a Material You reader (EPUB, FB2, TXT, PDF, HTML) with its
  own parsers. No annotation of PDFs, no editing.
- **Verdict:** Compose is attractive, but the engines are home-made and the
  future uncertain. Not a base.

### 2.10 Fossify Gallery / File Manager (GPL-3.0)
- **Activity:** active (both 2026-11-18; Gallery 1.14.2, File Manager 1.6.4).
- **Stack:** Kotlin, Views; Gallery uses Glide + subsampling-scale-image-view
  + vanniktech `android-image-cropper` + photo filters + JPEG XL decoder.
- **APK size:** Gallery 16.7 MB arm64; File Manager 9.6 MB.
- **Permissions:** Gallery: READ_MEDIA_*, wallpaper, boot; File Manager:
  MANAGE_EXTERNAL_STORAGE, install packages.
- **Verdict:** not bases (Views, permission-centred). Gallery's **library
  list** is the useful part: the cropper (Apache-2.0) and the JPEG XL
  decoder are exactly what euview's "light editing" and formats need.

### 2.11 Material Files: `zhanghai/MaterialFiles` (GPL-3.0)
- **Activity:** v1.7.5 (2026-09-20); one main maintainer.
- **Stack:** Kotlin, Views, 61k lines; **libarchive** through
  `me.zhanghai.android.libarchive`; SMB/FTP/SFTP/WebDAV clients (hence
  INTERNET).
- **APK size:** 10.4 MB.
- **Verdict:** a file manager, the territory of eufiles, not euview. Worth
  borrowing: **libarchive**, which reads 7z, RAR and RAR5 under the BSD
  licence (libarchive's own readers; not verified through this wrapper).
  That corrects EUVIEW.md's "RAR stays Open with".

### 2.12 Markor: `gsantner/markor` (Apache-2.0)
- **Activity:** v2026.10.0 (2026-10-25), active, one main maintainer.
- **Stack:** Java Views, 41k lines. INTERNET (for link previews and sync
  helpers) and storage permissions.
- **APK size:** 11.3 MB.
- **Features:** Markdown, todo.txt, plain text; highlighting; preview via
  WebView; share-into.
- **Verdict:** euview's text/Markdown already follows eumeter's note code
  ("match eumeter" means its code). Markor is a reference for editor
  behaviours, not a base.

### 2.13 pdf.js-based apps: GrapheneOS PdfViewer (MIT); MJ PDF (GPL-3.0)
- **GrapheneOS PdfViewer:** pdf.js (`pdfjs-dist` ^6.2) in a sandboxed
  WebView. **The manifest declares no permissions at all.** Content
  Security Policy limits it to static APK assets. 4.6 MB APK, release 33
  (2026-07-30), commits to 2026-11-19. Viewing only.
  **It is the proof and the template for running a web engine in euview
  with zero permissions.**
- **MJ PDF:** source on GitLab (GitHub mirror holds only a README); not
  inspected (not verified: engine).
- **pdf.js itself** (Apache-2.0, v6.5.438, 2026-11-01) has an editor
  (`src/display/editor/`: highlight, free text, ink/draw, stamp,
  **signature**, comment, alt text) that saves into the PDF, plus AcroForm
  filling: Firefox's PDF editing. It is the permissive fallback if AGPL is
  refused (§3, C′).

### 2.14 Others found
- **Readium kotlin-toolkit** (BSD-3, 3.4.0, 2026-09-11): the reference
  EPUB toolkit, as already weighed in EUVIEW.md. It is Kotlin, so it is
  held back by the repo's Kotlin pin (3.1.2 is the last that fits).
  Zotero's reader gives EPUB with the *same* annotation model as PDF,
  which Readium does not.
- **foliate-js** (MIT, johnfactotum, commits to 2026-05): EPUB, MOBI,
  AZW3, FB2/FBZ, CBZ, PDF (via pdf.js) in a browser view. Powers Readest
  and Foliate.
- **EmbedPDF** (`embedpdf/embed-pdf-viewer`, Apache-2.0 for the viewer
  packages, a server part under FCL; v3.3.0, 2026-11-16): PDFium compiled
  to WebAssembly, with annotation, forms and redaction plugins. A modern
  alternative to pdf.js worth a later look (not verified on Android
  WebView).
- **Aves** (BSD-3, v1.15.10, 2026-11-10): a superb gallery, but Flutter
  (Dart). Its UI cannot be shared with Compose.
- **ONLYOFFICE Documents for Android**: the official source repo is no
  longer found at GitHub under ONLYOFFICE (only a WebView demo and a third
  party's fork, AGPL). Status unclear (not verified). Not pursued.

### 2.15 Summary table

| Candidate | Licence | Last activity | UI | Engine separable? | APK (arm64) | Covers | Layer difficulty |
|---|---|---|---|---|---|---|---|
| Zotero reader + pdf-worker | AGPL-3.0 | 2026-11-17 | host draws (view only) | **yes, by design** | ~6–15 MB (nv) | PDF, EPUB, HTML: view + annotate | **low** |
| Zotero Android | AGPL-3.0 (+ proprietary Nutrient dep) | 2026-11-19 | Compose | reader yes; app no | (nv) | Zotero library + reader | medium-hard |
| OpenDocument.core (AAR) | MPL-2.0 | 2026-11-14 | (library) | **yes** | ~10 MB (nv) | office view + light edit | low (needs loopback) |
| OpenDocument Reader app | MPL-2.0 | 2026-11-14 | Views | yes | ~39 MB (all ABIs) | office, PDF, text | medium |
| Collabora / LibreOffice | MPL-2.0 | 2026-11-20 | WebView over native | yes (LOKit) | 75–90 MB | full office editing | easy shell, **brutal engine build** |
| MuPDF viewer | AGPL-3.0 | 2026-09-25 | Views (3.5k lines) | yes (fitz) | 16 MB | view only | low, but nothing to gain |
| Librera | GPL-3.0 | 2026-11-20 | Views (270k lines) | partly | 15–36 MB | broad reading | hard |
| KOReader | AGPL-3.0 | 2026-11-20 | own (Lua) | no | 29 MB | reading | very hard |
| Readest | AGPL-3.0 | 2026-11-20 | React in Tauri | foliate-js yes | 55 MB | reading | hard |
| Book's Story | GPL-3.0 | 2026-11-05 | Compose | no | 27 MB | reading | medium |
| Fossify Gallery | GPL-3.0 | 2026-11-18 | Views | libs yes | 17 MB | pictures + edit | medium |
| Material Files | GPL-3.0 | 2026-10-15 | Views | libs yes | 10 MB | files, archives | medium |
| Markor | Apache-2.0 | 2026-11-18 | Views | no | 11 MB | text/Markdown | medium |
| GrapheneOS PdfViewer | MIT | 2026-11-19 | Views + WebView | pdf.js | 4.6 MB | PDF view, **no permissions** | low |

(nv) = not verified.

---

## 3. The routes

The routes are scored on: time until euview is competitive, quality
ceiling, upkeep per upstream release, how fully euview can wear the eu
look, permissions, APK size and licence. euview's manifest declares **no
permissions** today.

Times are rough agent rounds (a round is about a working day of an agent),
to compare routes, not promises.

### A. Libraries under our own screens (the current plan)
Telephoto + Coil, PDFium, Readium, euview's own office readers, Media3,
Highlights.
- **Time to competitive:** viewer in 3–5 rounds. **Editor: effectively
  never** for PDF annotation (PdfiumAndroidKt cannot write annotations; we
  would write a whole annotation UI and writer ourselves) and never for
  office layout.
- **Ceiling:** a good viewer; editor features stay thin.
- **Upkeep:** low per library, but every Kotlin library is frozen at an
  old release until the family's Kotlin/Compose upgrade.
- **Look:** 100% eu.
- **Permissions:** none. **Size:** ~15–20 MB. **Licence:** all permissive.

### B. One strong upstream app plus our layer (eubrowser-style)
Best fits: Zotero Android (annotation), OpenDocument Reader (office),
Librera (reading).
- **Time:** fast for the one kind that app is strong at (2–3 rounds for
  rename, colours, seam); everything else stays where that app leaves it.
- **Ceiling:** that app's ceiling in its kind, low elsewhere. **No single
  app is competitive across PDF, office, books, pictures and text**
  (§2.15).
- **Upkeep:** one command per release *only if* the patches stay small.
  But making a View-based app wear the eu look needs large patches across
  hundreds of layouts (Librera, Fossify, Markor). Zotero Android has the
  right toolkit (Compose) but needs an account and carries Nutrient.
- **Look:** partial (colours, mark, a few screens). Its screens stay its
  own.
- **Permissions:** each candidate needs INTERNET and usually storage
  permissions. Removing them is patching.
- **Size:** 15–55 MB. **Licence:** GPL/AGPL/MPL depending on the app.

### C. Family shell + upstream engines (recommended)
euview is our Compose app. Each hard kind is an **upstream engine fetched
outside the repo at a pinned release and laid with `apply.py`**, the
eumail way. The engines draw only the *page*. All chrome (toolbars,
sidebars, menus, colour pickers, recents, places, Zotero) is ours, in
eu-look, with the shared controls.

| Kind | Engine | Licence | Where it runs |
|---|---|---|---|
| PDF view + annotate | `zotero/reader` (view build) | AGPL-3.0 | sandboxed WebView, local assets only |
| Write annotations into PDF, rotate/delete pages | `zotero/pdf-worker` | AGPL-3.0 | headless WebView |
| EPUB, saved web pages | `zotero/reader` | AGPL-3.0 | same view |
| MOBI, AZW3, FB2, CBZ | foliate-js | MIT | WebView |
| Office view + light edit | OpenDocument.core AAR | MPL-2.0 | native + WebView |
| Pictures | Telephoto + Coil (+ cropper, JPEG XL) | Apache-2.0 | Compose |
| Text, code, Markdown | shared viewers + Highlights | Apache-2.0 | Compose |
| Media | Media3 | Apache-2.0 | native |
| Archives | libarchive (+ wrapper) | BSD / Apache-2.0 (nv) | native |

- **Time to competitive:** PDF and EPUB **annotation-grade in 3–5 rounds**,
  because the engine is done and we build the bridge and the chrome.
  Office (view + light edit) in 2–3 rounds after a one-round spike (§5.2,
  V3). That is roughly 8–12 rounds to "competitive viewer + editor" for
  everything except full office editing and PDF page assembly.
- **Ceiling:** high. It is the same reader Zotero ships on every
  platform, and the same office engine OpenDocument Reader ships. Engines
  can be swapped per kind later (EmbedPDF, MuPDF) without touching the
  rest.
- **Upkeep per release:** per engine, `fetch.sh <tag>` → `apply.py` →
  build. The layer is small (a theme file, a CSP, a couple of named
  patches). **The bridge is the contract to watch**: Zotero changes
  `index.android.js` as Zotero Android needs, so their app is our early
  warning and example (it is open). Web engines don't care about the
  repo's Kotlin version.
- **Look:** effectively full. Only the page itself is theirs (page colours
  are set through `setAppearance` and the theme layer).
- **Permissions:** **none** for the web engines; GrapheneOS PdfViewer
  ships pdf.js with zero permissions. The **one open question is
  OpenDocument.core's localhost server**, which needs INTERNET as written
  (§5.3, decision 3).
- **Size:** ~25–40 MB per ABI with OpenDocument.core, ~20–28 MB without
  (not verified; sum of the pieces above).
- **Licence:** with zotero/reader and pdf-worker, **euview as a whole
  becomes AGPL-3.0**. It is already open; AGPL adds that anyone who gets
  the APK can get the source. The family already ships AGPL. MPL and the
  permissive pieces mix in freely.

### C′. The same, without AGPL
If Jim does not want euview to be AGPL: plain **pdf.js** (Apache-2.0)
with its own editor (highlight, ink, free text, stamp, signature,
**forms**) instead of Zotero's reader. The cost: Zotero annotations would
need converting both ways, and we lose Zotero's EPUB and snapshot
annotation and reading mode. Everything else is identical. Slightly less
time on forms, more on Zotero.

### D. Two other shapes, for completeness
- **D1, a layered Zotero Android as its own app ("euzotero")**, beside
  euview, not as euview. It gives a real Zotero library with sync on the
  phone, eumail-style. It needs INTERNET and a Zotero account, and a patch
  to remove Nutrient (or waiting until upstream drops it). Firebase is
  removed by a patch. Its seam provider could hand euview the library
  read-only. **Complementary, not a base**; only if Jim wants live
  Zotero sync on the phone and prefers it to eusync carrying it (§4).
- **D2, a layered Collabora as its own app ("euoffice")**, for true-layout
  office *editing*. Big (80+ MB) and a heavy engine build each release.
  Only if Jim decides full office editing is in scope.

### Side by side

| | A libraries | B one app | **C shell + engines** | C′ no AGPL |
|---|---|---|---|---|
| Competitive viewer | yes, 3–5 rounds | one kind only | **yes** | yes |
| Competitive editor | no | one kind only | **PDF/EPUB annotate, office light edit** | PDF annotate + forms |
| Ceiling | medium | that app's | **high** | high |
| Upkeep / release | low (Kotlin-pinned) | high if look is patched | **low–medium (bridge)** | low |
| eu look | full | partial | **full chrome** | full chrome |
| Permissions | none | INTERNET + storage | **none** (office: see §5.3) | none |
| Size / ABI | ~15–20 MB | 15–55 MB | **~25–40 MB** | ~22–35 MB |
| Licence of euview | permissive | app's | **AGPL-3.0** | permissive/MPL |

---

## 4. Zotero, seriously

**What Zotero for Android is (from its source):** an AGPL Compose app with
a Realm library in private storage, filled only by syncing with zotero.org
(the person's login; files via Zotero storage or WebDAV). It has
Crashlytics, and a proprietary Nutrient dependency that its own PDFs no
longer use. Its reader is the shared web reader (§2.2).

**Could euview *be* Zotero Android?** Technically yes, as in D1. But then
euview needs INTERNET and an account, its home becomes a reference library
instead of the person's files, and the Nutrient and Firebase removals are
more than "small named patches". It also could not open a Zotero data
folder, which is what works offline today. **No.**

**Could euview *embed* Zotero's parts? Yes, and this is the strong part.**
- The **reader** is built for exactly this embedding: a page view driven
  by a host. euview is a second host beside Zotero Android.
- The reader's annotation JSON **is Zotero's annotation format**. Zotero's
  `itemAnnotations` table holds type, text, comment, colour, pageLabel,
  sortIndex and position (not verified against a real database; no
  personal data was read). Annotations euview reads from a Zotero data
  folder copy therefore go into the reader **as they are**, with
  colours, notes, ink and image areas, and look as they do in Zotero.
- New annotations made in euview on a Zotero PDF can be:
  1. **written into the PDF** by pdf-worker (`pdf.writeAnnotations`).
     Zotero desktop reads annotations embedded in a PDF and can import
     them (not verified: exact import behaviour in Zotero 8). This works
     fully offline.
  2. **queued as Zotero JSON** in euview's own store, for a carrier to push
     through Zotero's Web API later. This is what makes them proper Zotero
     annotations, by key, in the person's library.
  3. kept only in euview (a sidecar per file), the simplest.

**Sync: what each option needs.**

| Option | Network | Account | What Jim gets |
|---|---|---|---|
| Person's own copy of the data folder (Syncthing, cable, cloud folder) | none in euview | none | read everything incl. annotations; new ones via the PDF (1) |
| **eusync carries Zotero** (family carrier, stage 8, not built) | eusync's, not euview's | Jim's own Zotero API key, held by eusync | the library kept fresh in a folder euview reads; annotations pushed back (2) |
| euzotero (D1) | its own | Jim's login | Zotero's full app, family-styled; euview reads it through the seam |
| euview talks to api.zotero.org itself | **INTERNET in euview** | API key in euview | breaks euview's rule; not recommended |

Recommendation: keep euview offline. Read the data folder (as built), and
use the Zotero reader for annotations so they match Zotero exactly. Write
new ones into the PDF first (1). Make **eusync the carrier** for real
two-way Zotero sync when Jim wants it (2); this matches EUVIEW.md's
earlier recommendation. D1 stays an option if Jim would rather have
Zotero's own app, restyled, on the phone.

---

## 5. Recommendation and first steps

### 5.1 Shape on disk (mirroring eumail)

Unlike eumail, **euview stays a Gradle module**: the shell is ours and
shares eu-look, ui-core and eu-seam. Only the engines are upstream. A new
folder `euview/engines/` holds:

| Path | What |
|---|---|
| `euview/engines/fetch.sh` | Clones each engine **beside the repo** at a pinned tag/commit, with submodules: `~/Documents/GitHub/euview-upstream/{zotero-reader,pdf-worker,foliate-js}`. Disposable, re-fetchable. Never hand-edited. |
| `euview/engines/apply.py` | Resets each tree to upstream, then lays the layer: LAYER-ONLY files (family theme SCSS for the reader, a strict CSP, our bridge glue if any) and a few named PATCHES (hide the remote read-aloud provider, any default that leaks network). Fails loudly when a release moves the text an edit expects, exactly like eumail's. |
| `euview/engines/build.sh` | `npm ci` + `npm run build:android` (reader), the worker build, foliate-js copy → `~/Documents/GitHub/euview-upstream/out/assets/…`. |
| `euview/engines/layer/` | The layer's own files. |
| `euview/build.gradle.kts` | Adds `…/euview-upstream/out/assets` as an assets source **if present**. If not, the build still succeeds and those kinds fall back to today's viewers, with a clear note in the build log. |

So the repo keeps its rule that upstream code is never committed. The
family's build machine needs Node for `build.sh`, and `install-phone.sh
euview` builds with whatever engines were last laid.

### 5.2 Stages

| Stage | What | Notes |
|---|---|---|
| **V0** | fetch.sh, apply.py, build.sh for `zotero/reader` only; build once; **measure the bundle**; load it in a sandboxed WebView in euview with zero permissions (GrapheneOS PdfViewer's settings and CSP as the template) | Proves size, permissions, WebView version needs. One round. |
| **V1** | PDF in the Zotero view; Compose chrome in eu-look: tools (highlight, underline, note, text, ink, eraser, area), family colour row, sidebar (thumbnails, outline, annotations), find, undo/redo, page appearance (light, dark, sepia), go to page, password. Annotations stored per file in euview's private store (keyed by content hash). "Save into the PDF" and "Save a copy" through pdf-worker, written back only through the grant euview was handed. Zotero items show their database annotations in the same view. | The core of "competitive editor". Copy the renderer-gone recovery from Zotero Android (commit 2026-11-18). |
| **V2** | EPUB and HTML in the same view; reading position; TTS through Android's TextToSpeech fed by `getReadAloudSegments`; dictionary through the system's own text actions (never forcing an app); foliate-js for MOBI/AZW3/FB2/CBZ | |
| **V3** | **Spike first:** can OpenDocument.core's pages be fed to the WebView by intercepting requests, with no socket? If yes, office view + light edit with **no permission**. If not, Jim decides (§5.3, decision 3). Then wire it as the office viewer, replacing the text-only readers for display (keep them for search, thumbnails and archives). | |
| **V4** | Pictures: crop/rotate (vanniktech cropper), JPEG XL; archives via libarchive (7z, RAR); PDF forms and page reorder/merge (pdf.js form layer or MuPDF, whichever the spike favours); Zotero two-way through eusync when built | |

### 5.3 Decisions only Jim can make

1. **The route.** C (recommended), C′ (no AGPL), or stay on A.
2. **AGPL for euview.** Route C makes euview AGPL-3.0 as a whole, because
   of Zotero's reader and worker. The family already ships AGPL code;
   the practical effect is that the source must be offered with the APK.
3. **Network.** euview keeps **no INTERNET** in every stage *except*
   possibly office. OpenDocument.core serves pages over a localhost socket,
   which Android only allows with the INTERNET permission. If the V3 spike
   can't route around it, the options are:
   (a) accept INTERNET used only for loopback;
   (b) keep office on euview's current text readers and use "Open with"
   for layout;
   (c) put office in a separate small app.
   Separately: Zotero sync through **eusync** (recommended), through an
   **euzotero** layered app, or not at all.
4. **APK size budget.** Route C is about 25–40 MB per ABI with the office
   engine, about 20–28 MB without (to be measured in V0/V3). Full office
   editing (Collabora) would be 80+ MB and belongs in its own app.
5. **Editing scope.**
   - PDF annotation: yes in C.
   - PDF forms and signatures: V4.
   - Page reorder/merge: V4.
   - Office light editing: yes with OpenDocument.core.
   - **Full office editing:** a separate euoffice on Collabora, with a
     multi-hour engine build per release. Yes or no?
6. **Where new annotations on Zotero PDFs go:** into the PDF file
   (offline, works today), into a queue for eusync (proper Zotero
   annotations), or both.
7. **Node on the build machine** for the engines (or a separate build
   step whose output is copied in).

---

## 6. The uncommitted libraries-route work in the tree

As of this writing (files left untouched):

| Piece | Survives route C? |
|---|---|
| Telephoto + Coil in `euview/build.gradle.kts` / `gradle/libs.versions.toml` | **Yes.** Pictures stay native Compose; this is the right picture engine. |
| PdfiumAndroidKt (PDFium) + `abiFilters` | **Partly.** PDF *viewing* moves to Zotero's reader. PDFium stays useful for fast native **thumbnails** in recents and places and for PDFs shown inside archives and mails through `bodyFor`. Keep it until V1 proves itself; then decide whether its ~5 MB earns its place (pdf.js can render thumbnails too). `abiFilters` stays either way (OpenDocument.core is native too). |
| Highlights + `euview/…/CodeColours.kt` | **Yes**, unchanged. |
| `euview/…/Library.kt` (recents, places, Zotero setup) | **Yes**: it is the shell's start screen, which route C keeps. |
| `ui-core/…/files/FileSource.kt` `bodyFor` and `highlight` hooks, and their use in `FileViewers.kt` | **Yes.** `bodyFor` is exactly the seam through which hosted engines appear inside the shared frame (name line, Open with, menu) and for files inside archives. |

One honest note: `docs/EUVIEW.md` §"What is built (2026-11-20)" describes
a PDFium page viewer, find/select, Zotero browsing and annotation overlay.
In the working tree at the time of writing, the only new euview sources
are `Library.kt` and `CodeColours.kt` plus the dependency lines and the
two ui-core hooks. No PDF or Zotero screen files exist yet. Another agent
may still be mid-work; whoever continues should check before relying on
that list.
