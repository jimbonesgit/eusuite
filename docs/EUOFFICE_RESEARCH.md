# euoffice research: which open-source office to build from

Written 2026-11-20 by a research agent. Research and writing only; no app
code was changed. It follows on from `docs/EUVIEW_BASE.md` (§1 "Office
documents", §2.3, §2.4, §2.14, §5.3), which looked at office only briefly.

Jim, verbatim: *"theres a lot of good baselines to start building from
for something that will already be pretty good out of the box"* (he named
Collabora, LibreOffice and WordCraft), and on the shape: *"euoffice could
be a breakaway app if the office stuff would be too heavy to get everything
reasonably in euview as a single app, but single app is nice if reasonable.
whatever is going to work best is fine whether one app or two."*

**How this was checked.** Repositories were shallow-cloned into the
session scratchpad and read there, never into this repo: Euro-Office
`MobileEditors`, `editors-android`, `editors-engine` and
`documents-app-android`; CryptPad `onlyoffice-x2t-wasm` and
`onlyoffice-editor`; OpenDocument.droid and OpenDocument.core;
`storytold/wordcraft`. Licences, dates and download sizes come from the
projects' own GitHub API, release pages, READMEs, F-Droid and Maven
Central. Nothing was built. Anything that could not be checked against a
source says **(not verified)**.

---

## 0. The answer in brief

- **euview keeps office, as a single app.** Use **OpenDocument.core**
  (MPL-2.0, one Maven library, about 40 MB in an APK). It shows every
  common office format laid out as pages and allows light editing: text,
  formatting, and sheet cells whose formulas recalculate. The catch noted
  in EUVIEW_BASE §5.3, that it needs INTERNET for a localhost server, **can
  be avoided**. Its Java bindings already expose `HtmlService.exists /
  mimetype / write`, which are exactly what a WebView request interceptor
  needs, so pages can be served without a socket and euview keeps **no
  permissions**. That was checked in the binding code but has not been run.
- **Full office editing becomes a separate "euoffice" app**, laid like
  eumail. It is too heavy for euview: every real editor costs 80–230 MB and
  an engine of its own. Build it on **Collabora Office** (MPL-2.0). It is
  the one mature, open, full-layout editor for Android, and the *same*
  monorepo also builds Collabora's new Linux desktop app (Qt6). So a single
  layer, mostly CSS and branding over one JavaScript UI, would give us
  euoffice on both the phone and the desktop.
- **On the desktop, until then, LibreOffice itself is the base.** It is
  already the best open office for Linux. Following "never force family
  apps", the family only needs "Open with" and the seam, not a fork.
- **The ONLYOFFICE family is the strong alternative**, and the strongest
  for Word/Excel/PowerPoint fidelity. Two forms are worth knowing:
  - **Euro-Office Mobile**: native Android editors, AGPL, 0.1.0-alpha,
    227 MB APK. It changes every day.
  - **ONLYOFFICE's own JavaScript editors in a WebView, with x2t compiled
    to WebAssembly**. CryptPad and `ranuts/document` already prove this runs
    with no server.

  Either would replace Collabora if it matures, or if Jim prefers OOXML
  fidelity over ODF and build simplicity.
- **WordCraft** is `storytold/wordcraft`: a pure-Rust Word clone,
  Apache/MIT, six weeks old, in alpha, with very fast releases. It is
  impressive on the desktop, but it has **no Android** (Word's phone apps
  are "out of scope" in its own parity doc) and it does Writer only (its
  siblings GridCraft and DeckCraft are separate apps). It is not a base for
  now. Watch it as a possible desktop base later.

---

## 1. Comparison table

Sizes are download sizes of the upstream build. "Phone" and "desktop" mean
how it runs on Android and on Linux.

| Candidate | Licence | Activity (checked 2026-11-20) | Out of the box | Phone | Linux desktop | Network | Size | Build | Fit |
|---|---|---|---|---|---|---|---|---|---|
| **OpenDocument.core / Reader** | MPL-2.0 | core 7.8.0 and app 4.25.0, 2026-11-14; small team | View all formats as pages; light edit (text, formatting, cells, formulas); no slide editing | Native C++ via one AAR, pages shown in a WebView | Core builds on Linux (C++); no desktop app | App asks INTERNET only for its localhost server; avoidable (§2.1) | APK 42.7 MB (all ABIs); AAR 136 MB unstripped | Easy: Maven AAR, no NDK | **euview's office engine** |
| **LibreOffice Android viewer** | MPL-2.0 | 26.2.7.3 on F-Droid, 2026-11-09 | View with true layout; editing "experimental, not ready" | Native LOKit plus a Java tile view | (LibreOffice itself) | **None** (F-Droid lists no INTERNET) | 75–90 MiB **per ABI** | Very hard: LibreOffice cross-build, hours | A viewer only; too big for euview |
| **Collabora Office (Android + new desktop)** | MPL-2.0 | Daily commits (Gerrit; GitHub mirror 2026-11-20); desktop app since 2025-11, 26.04 in 2026 | **Full editing**: Writer, Calc, Impress, Draw; tracked changes; PDF export; ODF best, OOXML good | LibreOffice engine (native) under Collabora's JS UI in a WebView | Same JS UI in Qt6 WebEngine (`qt/`), Flatpak | Manifest asks INTERNET (removable? not verified) | Similar to LibreOffice, ~80–100 MB per ABI (not verified) | Very hard: engine under `engine/`, NDK 27–30, hours, tens of GB | **euoffice base (recommended)** |
| **LibreOffice desktop** | MPL-2.0 | Monthly releases | Everything | n/a | Native | None needed | Distro package | Not needed: use as installed | **Desktop office now** |
| **LibreOffice WASM (LOWA / ZetaOffice)** | MPL-2.0 (zetajs MIT) | ZetaOffice build 24.2.8 beta; zetajs last commit 2026-04 | Full LibreOffice in a browser | WebView: needs SharedArrayBuffer (COOP/COEP), which WebView does not reliably offer; a no-threads JSPI variant needs Chrome 137+ and is untested on WebView | Browser | Offline possible if self-hosted | ~250 MB raw, ~55–80 MB compressed; 1–2 GB of RAM per document | Very hard (Qt5 WASM, link needs up to 64 GB RAM) | Not viable on phones yet |
| **ONLYOFFICE Desktop Editors** | AGPL-3.0 (+ logo/trademark terms, §2.5) | v10.0.0, 2026-10-13 | Full editing; **best OOXML fidelity** in open source; PDF forms | n/a | CEF app; AppImage 406 MB | Offline works | 400 MB AppImage | Prebuilt; source build heavy | Strong desktop alternative |
| **ONLYOFFICE JS editors in a WebView** (sdkjs + web-apps mobile + x2t-wasm) | AGPL-3.0 | sdkjs/web-apps v10, 2026-10-15; CryptPad x2t-wasm 2026-11-03; ranuts/document 2026-11-06 | Full editing of docx/xlsx/pptx with ONLYOFFICE's touch UI (Framework7) | WebView + WASM converter; **no server needed** (proven in browsers by CryptPad and ranuts) | Same in a browser view, or Desktop Editors | Offline once assets are local; WebView offline not tested (not verified) | Editors + fonts, likely 60–150 MB (not verified); x2t.zip 15 MB | Medium: prebuilt JS exists (DocumentServer packages, CryptPad zip); we write the `DocsAPI` shim | **Best alternative euoffice base** |
| **Euro-Office Mobile** (Nextcloud/IONOS fork of ONLYOFFICE) | AGPL-3.0 | 0.1.0-alpha.1 (2026-10-29), commits daily | Native Android editors for documents, sheets, slides and PDF; open, edit, save, co-edit | Native Kotlin UI over sdkjs in V8 via JNI | DesktopEditors fork exists | App shell has INTERNET (cloud accounts); editors offline; extra dictionaries downloaded | **227 MB** alpha APK (arm64) | Docker bake; core + V8 build takes hours; CI publishes core packages | Watch: may become the best phone base in 6–12 months |
| **ONLYOFFICE Documents for Android (official)** | Was AGPL; **source withdrawn** | Official repo deleted (2026); only the WebView demo remains | — | — | — | — | — | — | Not a base (§2.6) |
| **WordCraft** (storytold) | MIT OR Apache-2.0 | v0.18.1, 2026-11-12; repo created 2026-10-07; many commits a day | Writer-class: docx read/write, odt/rtf/md/html/tex, .doc import, PDF export, track changes, comments, ToC, mail merge; "~60% ready for real work" | **None**; phones out of scope | Native Rust + egui; AppImage 106 MB, Flatpak 80 MB | Offline, except self-updater and cloud dictation (both optional) | 80–114 MB desktop; web zip 21 MB | `cargo build`, easy | Desktop curiosity; not a base yet |
| **Calligra** (KDE) | GPL-2.0+ | v26.08.3, 2026-11-03 (KDE Gear cadence) | ODF suite; weak OOXML | Never had an official Android app (2013's third-party "Coffice" viewer is dead) | Native Qt6/KF6 | None | Distro package | — | No |
| **AbiWord / Gnumeric** | GPL | AbiWord 3.0.8 (2026-02); Gnumeric 1.12.62 (2026-09) | Light word processor; excellent spreadsheet engine | No Android | Native GTK | None | Small | — | No (Gnumeric's engine is a curiosity) |
| **CryptPad office** | AGPL-3.0 | 2026.10.1 | Embeds ONLYOFFICE (now Euro-Office's sdkjs/web-apps) with x2t-wasm | Browser | Browser | **Its server** (encrypted collaboration) | — | — | Not a base; its x2t-wasm and editor wrapper are reusable parts |
| **Etherpad / HedgeDoc** | Apache-2.0 / AGPL-3.0 | Both active (Etherpad v3.3.20, HedgeDoc 1.12.2, Nov 2026) | Collaborative plain/Markdown text; no office formats | Browser | Browser | **Server required** | — | — | No (not office) |
| **Univer** | Apache-2.0 core | v1.5.2, 2026-11-16; very active | Sheets/docs/slides SDK in JS; **xlsx/docx import/export is a paid "Pro" server feature** | WebView | Browser | Pro server for files | — | npm | No: the open part can't open files |
| **x-spreadsheet** | MIT | Last push 2024-08 | Spreadsheet widget, no file I/O | — | — | — | — | — | No (dormant) |
| **SheetJS CE** | Apache-2.0 | Moved to git.sheetjs.com; npm frozen at 0.18.5 | Read/write xlsx/xls/ods data (no layout) | JS | JS | None | Small | — | Parts only |
| **docx-preview / mammoth / docx** | Apache-2.0 / BSD-2 / MIT | All maintained (2026) | docx → HTML preview / docx → clean HTML / docx generation | JS | JS | None | Small | — | Parts only |
| **pptx renderers** (PptxViewJS, Pagus, pptx-svg, PPTXjs) | MIT / ISC | Small projects | pptx → canvas/SVG preview | JS | JS | None | Small | — | Parts only |

**Well-known office software that is NOT open source:** Microsoft Office,
Google Docs/Sheets/Slides, Apple iWork, WPS Office, SoftMaker
Office/FreeOffice (TextMaker, PlanMaker), OfficeSuite (MobiSystems),
Polaris Office, Zoho Writer, Hancom Office. ONLYOFFICE's *official Android
and iOS apps* are now effectively closed too (§2.6), although its editors,
server and desktop app are AGPL.

---

## 2. Notes per candidate

### 2.1 OpenDocument.core / OpenDocument Reader (MPL-2.0)

- **What it is.** A C++ core that turns a document into HTML pages, plus
  an Android app (Kotlin, Views) that shows them in a WebView. The core is
  published as one AAR on Maven Central,
  `app.opendocument:odr-core-android` (7.8.0, 2026-11-14). The AAR is
  136 MB with every ABI unstripped, and the app's whole Foss APK is
  42.7 MB.
- **Out of the box.** It opens ODF, OOXML, doc/xls/ppt (also
  password-protected), Pages/Numbers/Keynote, PDF and CSV. It shows page
  headers and footers, numbered headings, and slides with shapes and
  gradients. Editing (JNI: `removeNative`, `insertTextBefore/After`,
  `appendText`, `saveNative`, `saveEncryptedNative`) covers text,
  formatting and sheet cells. There is no tracked-changes UI, no slide
  editing and no true page-exact layout: it is HTML, not a typesetter.
- **The localhost catch, re-checked.** The app's `CoreLoader.kt` starts
  `HttpServer` on port 29665, so the manifest has INTERNET. But
  `jni/src/jni_html.cpp` also exposes:
  - `HtmlService.existsNative(path)`, `mimetypeNative(path)` and
    `writeNative(path, out)`, which together give "is there a resource at
    this path, what type is it, write its bytes";
  - `bringOfflineNative`, which writes every page to a folder.

  Either one lets a WebView be fed through `shouldInterceptRequest` (or
  `WebViewAssetLoader` with a custom handler) on a fake https origin.
  There is no socket, so **no INTERNET**. Upstream's own reason for the
  server is convenience, not need. Status: read in the binding code, not
  run.
- **Phone / desktop.** Android: the AAR. Linux: the core builds natively
  (CMake/conan), but there is no desktop UI. Our Compose desktop could call
  it through a small JNI/JNA wrapper (not verified).
- **Thin layer?** We would not take their app at all. We use the engine
  under euview's own screens, as EUVIEW_BASE route C already says. Upkeep
  is one dependency version bump per release.

### 2.2 LibreOffice: Android viewer, LibreOfficeKit, WASM

- **Android viewer** (`org.documentfoundation.libreoffice`, MPL-2.0,
  source in LibreOffice core's `android/`). 26.2.7.3 on F-Droid,
  2026-11-09. Builds are 75–90 MiB per ABI. **No INTERNET**: F-Droid lists
  only a private receiver permission. It gives true-layout viewing, but
  F-Droid's page says editing is "experimental … not yet ready for
  production use". The UI is an old Java tile view, not the touch UI
  Collabora built later. As a base it gives the cost of the full engine
  without full editing, so it loses to Collabora on the same engine.
- **LibreOfficeKit (LOKit)** is LibreOffice's C API for loading a document,
  painting tiles and posting key/mouse events. Collabora Online, Collabora
  Office and the Android viewer all sit on it. On Linux it is shipped with
  LibreOffice (`libsofficeapp.so`, plus a GTK widget `LOKDocView`). A
  Compose desktop *could* show LibreOffice pages through it via JNA (not
  verified), but this is a big project for little gain over just opening
  LibreOffice.
- **LibreOffice in WebAssembly** (allotropia's "LOWA", sold as ZetaOffice;
  `static/README.wasm.md` in core):
  - **Size:** about 250 MB raw (`soffice.wasm` ~150–166 MB plus
    `soffice.data` ~95–113 MB). Compressed, that is ~55–80 MB.
  - **Memory:** 1–2 GB of WASM memory per document.
  - **Threads:** needs pthreads, so SharedArrayBuffer, so COOP/COEP
    headers (the README tells servers to send them). Android WebView has
    historically not offered cross-origin isolation (not verified for
    2026 WebViews).
  - **A no-threads variant:** `eze-paz/libreoffice-wasm` runs without
    isolation via JSPI, needing Chrome 137+, and its author says it is
    "untested on Android WebView".
  - **Status:** ZetaOffice is "open beta", and its mobile version is
    "coming soon".
  - **Building it:** Qt5-for-WASM, and links needing up to 64 GB of RAM.

  **Verdict: not viable offline on a phone today.** On a desktop it buys
  nothing over native LibreOffice.

### 2.3 Collabora Office: Android, desktop, Online/CODE (MPL-2.0)

- **One monorepo** (Gerrit `gerrit.collaboraoffice.com/online`, read-only
  mirror `CollaboraOnline/online.mirror`, last commit 2026-11-20). The top
  level holds:
  - `engine/` (Collabora's LibreOffice core);
  - `browser/` (the JavaScript UI);
  - `android/`;
  - `qt/` (the Linux desktop app on Qt6 WebEngine, with Flatpak files and
    `com.collaboraoffice.Office.desktop`);
  - `windows/`, `macos/`, `ios/`;
  - `wasm/` (Collabora Online on LOWA, "still a bit immature").

  Licence: MPL-2.0 (`COPYING`).
- **Out of the box.** Full Writer, Calc, Impress and Draw on the
  LibreOffice engine: tracked changes, comments, formulas, PDF export, a
  touch-friendly mobile UI and a new start screen (26.04). Its ODF
  fidelity is the best there is. Its OOXML is good but behind ONLYOFFICE
  for complex docx/pptx (general reputation; not measured here).
- **Phone.** A small Java shell around a WebView running `browser/`, which
  talks to LOKit in the same process. The manifest asks for INTERNET,
  MANAGE_EXTERNAL_STORAGE and WRITE_EXTERNAL_STORAGE. Whether INTERNET can
  be removed without breaking the in-process bridge was **not verified**:
  that is the first spike.
- **Desktop.** The new Collabora Office desktop app (launched 2025-11; the
  old suite is now "Classic") is the *same* JS UI in Qt6 WebEngine. It is
  on Flathub/Snap.
- **Size and build.** The APK is similar to LibreOffice's, about
  80–100 MB per ABI (not verified). Building means:
  - the engine first, with NDK 27–30, an autogen configure, hours of
    compiling and tens of GB of disk;
  - then the Gradle app.

  No prebuilt engine artifacts for third parties were found (not verified
  that none exist). This build is the main cost of the whole route.
- **Thin layer?** Good, and this is its strength:
  - rename and app id in the Gradle shell;
  - family colours through the UI's CSS variables (Collabora's UI is
    themeable; it ships light and dark themes);
  - our start screen instead of theirs, either as a page in `browser/` or
    as a native Compose screen that opens the editor;
  - family seam provider and eu:// links as new files beside theirs;
  - telemetry: none is known in the Android build (not verified).

  The same CSS/branding layer applies to `qt/` on the desktop. Upkeep per
  release is "apply.py + rebuild engine", and the rebuild is the expensive
  part.

### 2.4 ONLYOFFICE editors in a WebView (AGPL-3.0)

- **The parts:**
  - `sdkjs`, the document model and layout in JavaScript;
  - `web-apps`, the UIs: `apps/{document,spreadsheet,presentation}editor/
    {main,mobile,embed}`, where **`mobile` is a Framework7/React touch
    UI**;
  - `core`, whose `x2t` converts docx/xlsx/pptx/odt to the editors'
    internal format and back.

  All are AGPL-3.0 and at v10 (2026-10-15).
- **Fully offline?** **Yes, in principle, and others already do it.**
  ONLYOFFICE's own docs assume a DocumentServer (node, x2t, a socket.io
  co-editing channel), but:
  - **CryptPad** runs the editors in the browser with
    **`cryptpad/onlyoffice-x2t-wasm`**, x2t compiled with emscripten (AGPL;
    release `x2t.zip` 15 MB, 2026-11-03). Its `onlyoffice-editor` wrapper
    now tracks **Euro-Office's** `sdkjs`/`web-apps` at v9.3.2 (its README).
  - **`ranuts/document`** (AGPL, ~2k stars, 2026-11-06) is a static site:
    open, edit, convert and save docx/xlsx/pptx locally, export to PDF,
    and it works offline as a PWA. The fonts are vendored in
    `public/fonts/`, indexed by `sdkjs/common/AllFonts.js`.

  So on Android, the same static files can be served from the APK through
  `WebViewAssetLoader`, with a small `DocsAPI` shim in place of the
  server. That means no INTERNET. **Not verified on Android WebView**:
  memory on mid-range phones and x2t-wasm speed are the risks.
- **Size.** The editors, fonts and x2t.wasm are probably 60–150 MB
  uncompressed (not verified). For comparison, CryptPad's full editor zip
  is 580 MB, but it carries much more than one build needs.
- **Build.** No native build is needed if we take prebuilt JavaScript from
  a DocumentServer package or CryptPad's zip, plus CryptPad's x2t.wasm. A
  build from source uses ONLYOFFICE's `build_tools` (node, grunt; heavy
  but bounded).
- **Thin layer?** Medium:
  - web-apps themes through LESS/CSS and has "theme" JSON;
  - our Compose start screen opens the editor page;
  - the shim and seam are ours.

  Upkeep: re-take the JS bundle each release and keep the shim matching
  the `DocsAPI` contract.
- **Fidelity.** ONLYOFFICE's engine is built around OOXML. Among open
  editors it is generally the most faithful for Word/Excel/PowerPoint
  files (general reputation; not measured here). Its ODF goes through
  conversion.

### 2.5 ONLYOFFICE Desktop Editors and DocumentServer (AGPL-3.0)

- v10.0.0, released 2026-10-12 (DocumentServer) and 2026-10-13 (Desktop
  Editors). Linux AppImage 406 MB; DocumentServer .deb 531 MB.
- Desktop Editors is a CEF shell over the same sdkjs/web-apps, with native
  x2t. It works completely offline.
- **Legal note.** ONLYOFFICE adds AGPL §7 terms: you must keep their logo,
  and they grant no trademark rights. Nextcloud and IONOS (Euro-Office)
  publicly dispute that the logo demand is enforceable. That risk applies
  to rebranding ONLYOFFICE itself. Euro-Office's fork has already done the
  rebranding.

### 2.6 ONLYOFFICE Documents for Android: the real source status (verified)

- The official repo `github.com/ONLYOFFICE/documents-app-android` **returns
  404**. A search of all 279 repos in the ONLYOFFICE GitHub org on
  2026-11-20 found no Android documents app. What remains:
  - `editors-webview-android`, a small AGPL demo of opening the editors in
    a WebView;
  - `projects-mobile`, a project-management app;
  - `documents-ios`, archived in 2022.
- Copies survive in Software Heritage's archive and in forks
  (`fossdd/onlyoffice-android`; `ibeacon-projekt/documents-app-android`
  → Codeberg `euro_Office`, an unrelated group despite the name).
- Euro-Office's analysis (issue #189, June 2026) says that even when the
  app was public, its editors were **not** buildable:
  - the Kotlin editor UI (`document-android-editors`), the JNI layer
    (`core-ext`) and the editor AARs were never published;
  - `libsnapshot` was unidentified.

  In short, the open app was a file-manager shell around closed editor
  binaries. **It is not a base.**

### 2.7 Euro-Office Mobile (AGPL-3.0): the new open ONLYOFFICE-lineage phone editor

- **Who.** Euro-Office is the Nextcloud/IONOS fork of ONLYOFFICE (GitHub
  org `Euro-Office`; DocumentServer v9.3.8, 2026-11-13). Since autumn 2026
  it has had:
  - `MobileEditors`, the orchestrator, version `0.1.0-alpha.1`;
  - `editors-android`, native Kotlin editor UI, ~17k lines;
  - `editors-engine`, C++ that runs current sdkjs in V8 via core's
    doctrenderer and paints pages with core's graphics, ~9k lines;
  - `documents-app-android`, the forked app shell, ~91k lines;
  - `editors-ios`, not started.
- **Status.** The README says: "early development. The Android editors
  open, edit, save and co-edit documents, spreadsheets, presentations and
  PDFs". Release `v0.1.0-alpha.1` (2026-10-29) has APKs of **227 MB**
  (arm64) and 232 MB (x86_64).
- **Network.** The shell asks for INTERNET, accounts, storage and camera,
  because it is a cloud file manager. The editors themselves work offline.
  Spelling dictionaries other than English are downloaded from
  raw.githubusercontent.com.
- **Build.** Docker `buildx bake`. "A first build of core for Android
  takes hours (V8)." CI publishes core packages per commit
  (`fetch-core.sh`), so prebuilt core may become usable to others.
- **Thin layer?** Their own `AGENTS.md` keeps a stable contract between
  the shell and the editors (`EditorsContract.kt`: four activity names and
  intent extras). So we could **drop their cloud shell entirely** and
  start their editor activities from our own small Compose shell. That is
  a clean seam for a layer. But at alpha, with daily churn and 227 MB,
  it is not yet a base. Revisit around mid-2027.

### 2.8 WordCraft: what Jim meant (resolved)

Jim clarified: "wordcraft is a rust-based open source word processor".
It is **`storytold/wordcraft`**: "an open-source, clean-room word
processor in pure Rust", by the ArtCraft team. Many GitHub repos with the
same name and description are forks of it. Treat any that offer a
"Download" as suspect, especially `app-wordcraft/wordcraft`; use only
`storytold/wordcraft`.

- **Licence:** MIT OR Apache-2.0, the easiest licence of any candidate.
- **Activity:** created 2026-10-07; v0.18.1 on 2026-11-12, with releases
  every few days. About 18k stars and 5k forks. Many contributors;
  the commit log shows heavy AI-assisted authorship (one contributor is
  named `claude`).
- **Out of the box (README, ROADMAP):**
  - reads and writes .docx;
  - imports and exports .odt, .rtf, .html, .md, .tex and .txt;
  - imports .doc (97–2003);
  - exports PDF with real text;
  - ribbon UI, styles, tables, track changes, comments, table of
    contents, footnotes, citations, mail merge;
  - offline spelling and grammar (English, Polish).

  Its own estimate is "about 60% ready for real work". Beta still needs
  testing on real-world .docx files and keeping charts and SmartArt
  through a round trip.
- **Architecture.** Layered crates: `geom → doc/fonts → layout/docx/
  formats → render/pdf → engine (422 commands) → mcp → ui-egui`. The UI is
  "swappable" by design. Apps: desktop, CLI, and web (WASM; the release
  `wordcraft-web` zip is 21 MB).
- **Android: none.** `docs/target-app-parity.md`: "Word's
  iPad/iPhone/Android apps are out of scope". A grep of the code finds no
  Android target. Two routes would be technically possible, both
  unexplored (not verified):
  - egui does run on Android, but a ribbon UI is wrong for a phone;
  - the 21 MB web build could run in a WebView, with wgpu over WebGL2.

  Either way it covers documents only: spreadsheets and slides are the
  sibling apps GridCraft (v0.19.1) and DeckCraft (v0.18.1, "early
  development"), each separate.
- **Linux desktop.** Native: AppImage 106 MB, Flatpak 80 MB, .deb/.rpm.
- **Network.** None for editing. It has a self-updater (`ureq`) and cloud
  dictation; both would be layer switches.
- **Verdict.** It is the most *hackable* candidate (Rust, permissive,
  clean layers, a command engine with an MCP server), but six weeks old,
  alpha, Writer-only and desktop-only. **Not a base now.** If it reaches
  beta and grows a touch UI, its engine crates could one day be a
  permissive, Rust-native core under our own screens. It is worth a
  look-back in 2027.

### 2.9 The rest

- **Calligra** (KDE, GPL): alive (v26.08.3, 2026-11; Qt6/KF6 since 4.0 in
  2024). It never had an official Android app. "Gemini" (2015) was a touch
  mode for desktops, and the 2013 "Coffice" Android viewer was a dead
  third-party project. Its OOXML is weak. No.
- **AbiWord** (3.0.8, 2026-02) and **Gnumeric** (1.12.62, 2026-09): GTK
  desktop only, kept alive with small releases. No.
- **CryptPad** (AGPL): end-to-end-encrypted collaboration, with an
  ONLYOFFICE-based office that needs its server. Not a base, but its
  **x2t-wasm** and editor wrapper are the reusable parts behind §2.4.
- **Etherpad / HedgeDoc**: server-based collaborative text and Markdown,
  not office formats. No.
- **Univer** (Apache-2.0, very active): a modern JS office SDK. But
  importing and exporting xlsx/docx is a **Pro feature through a licensed
  Univer Server**, so the open part cannot open Jim's files. No.
- **x-spreadsheet**: dormant since 2024, no file I/O. No.
- **SheetJS CE** (Apache-2.0, now on git.sheetjs.com), **docx-preview**,
  **mammoth**, **docx**, and pptx renderers (**PptxViewJS**, **Pagus**,
  **pptx-svg**, **PPTXjs**): good *parts* for a quick preview or a data
  view, but no layout fidelity. OpenDocument.core already covers this
  better in one engine.

---

## 3. The routes

### Route 1: Office stays in euview, view and light edit (recommended now)

- **Engine:** OpenDocument.core, served by request interception, so euview
  keeps **no permissions**.
- **Cost:** about +40 MB on euview (to be measured).
- **Covers:**
  - opening every common office file, laid out as pages;
  - simple text and formatting edits;
  - sheet cells with live formulas;
  - search, read aloud and print.
- **Doesn't cover:** tracked changes, slide editing, page-exact layout.
- **Desktop:** the euview desktop shows the same HTML pages, or simply
  hands off to LibreOffice.

This is reasonable inside one app, which is what Jim prefers.

### Route 2: A separate euoffice for full editing (recommended next, if Jim wants full editing)

This is a breakaway app laid like eumail: upstream outside the repo,
`apply.py`, a small layer. There are two candidate bases.

- **2a. Collabora Office (recommended).**
  - Gains: one engine (LibreOffice) and one JS UI for **phone and Linux
    desktop** from a single monorepo; MPL licence; mature; the best ODF.
  - Costs: an 80–100 MB APK, and an engine build that takes hours on every
    upstream release.
- **2b. ONLYOFFICE JS editors in a WebView with x2t-wasm.**
  - Gains: the best OOXML fidelity; **no native build** (prebuilt JS and
    WASM exist); the desktop counterpart is ONLYOFFICE or Euro-Office
    Desktop Editors.
  - Costs: AGPL, plus ONLYOFFICE's disputed logo terms (use Euro-Office's
    debranded sdkjs/web-apps, as CryptPad does). WebView memory and speed
    are not yet proven on phones. The `DocsAPI` shim is ours to maintain.
- **Later: Euro-Office Mobile's native editors**, behind our own shell
  through their stable `EditorsContract`, once it leaves alpha.

euview hands a document to euoffice with "Edit fully", offered and never
forced. euview stays light.

### Route 3: Desktop just uses LibreOffice

- **Now:** on Linux, LibreOffice as installed *is* the base. The family
  adds "Open with" (person's choice), the seam (recent documents into
  eumeter if wanted), and nothing else.
- **Later:** if euoffice is built on Collabora, its `qt/` desktop app
  carries the same eu layer, and the desktop gets a family-looking office
  with almost no extra work.
- **Not worth it:** forking LibreOffice's own desktop UI for the family
  look. Branding it is configure-level work, but the VCL UI cannot wear
  the eu look.

### Side by side

| | Route 1 (euview) | Route 2a (euoffice, Collabora) | Route 2b (euoffice, ONLYOFFICE JS) | Route 3 (desktop LibreOffice) |
|---|---|---|---|---|
| Phone editing | Light | Full | Full | — |
| Desktop | Hand-off | Same app (Qt) | ONLYOFFICE / Euro-Office desktop | Native, as installed |
| Permissions | None | INTERNET to be removed (spike) | None (asset loader) | n/a |
| Added size | ~40 MB | ~80–100 MB/ABI | ~60–150 MB (not verified) | 0 |
| Build per release | Bump a version | Engine build: hours | Re-take the JS bundle | None |
| Licence | MPL | MPL | AGPL | MPL |

---

## 4. Recommendation

1. **euview: keep office inside, as one app.** Route 1 (OpenDocument.core,
   intercepted, no permissions). It is light enough, and "single app is
   nice if reasonable" holds here. The first spike is to serve its pages
   through `shouldInterceptRequest` with `HtmlService.write`, and measure
   APK growth.
2. **Split off euoffice only for full editing.** Every full editor is
   80–230 MB with its own engine, and that would swamp a viewer. So full
   editing is a breakaway app, exactly as Jim allowed.
3. **Build euoffice on Collabora Office** (route 2a). It is the only
   mature open full editor on Android, MPL-licensed, and the same source
   gives the Linux desktop app. First spike: build it once, remove
   INTERNET, and confirm the in-process bridge still works. Keep **route 2b
   (ONLYOFFICE JS + x2t-wasm)** as the fallback if the Collabora build
   proves too costly, or if docx/pptx fidelity matters most to Jim.
4. **Desktop: LibreOffice as installed, now** (route 3). The desktop
   euoffice comes free later from Collabora's `qt/` app.
5. **Watch:** Euro-Office Mobile (native ONLYOFFICE-lineage editors, AGPL)
   and WordCraft (permissive Rust, desktop). Re-check both in mid-2027.

---

## 5. Decisions only Jim can make

1. **Full office editing on the phone: yes or not yet?** If not yet,
   route 1 alone is enough, and euoffice waits.
2. **If yes: Collabora (LibreOffice engine, best ODF, MPL, hours-long
   engine build) or ONLYOFFICE lineage (best Word/Excel/PowerPoint
   fidelity, AGPL, no native build via WASM)?** This is mainly the
   question of which files matter more: his own ODF, or other people's
   OOXML.
3. **A breakaway euoffice app** (recommended for full editing) **or
   everything in euview** at about +100–200 MB?
4. **Its mark and name.** "euoffice" is a placeholder. A mark would be
   chosen from candidate sheets, as for every family app.
5. **Network for euoffice.** Fully offline (recommended; remove INTERNET),
   or allow it for future collaboration through a server? Note that
   Euro-Office's editors download extra spelling dictionaries; we would
   bundle the ones he wants instead.
6. **Desktop:** is LibreOffice as installed enough for now, or does he
   want a family-looking desktop office (Collabora's Qt app with our
   layer) from the start?
7. **Build machine budget.** Collabora's engine build needs hours and tens
   of GB per release. Is that acceptable, or should euoffice prefer a base
   with prebuilt parts (route 2b)?
