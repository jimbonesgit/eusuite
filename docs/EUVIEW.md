> The base question is re-opened in EUVIEW_BASE.md.

# euview: the plan, and what it is built on

euview is the family's file viewer: whatever another app hands over with
"Open with" or Share, and whatever the person opens from euview itself. It
has no INTERNET permission and no permission of any other kind, and this
plan keeps it that way.

Jim, 2026-11: "euview is absolute shite like even trying to zoom on a
picture it goes dark … it feels lazy and cheap and has some of the most
potential." / "its so bare when you open it fresh" / "in the redo this time
prioritize research and borrowing open source software … big things to
consider are if possible zotero integration."

So this round started with a survey: for each kind of file, what mature,
light, maintained open-source code already exists for Android, and which one
euview should borrow. The picks are below, then Zotero, then what is built
and what is left for Jim to decide.

## Ground rules that shaped the picks

- **No network, no permissions.** A library is only acceptable if it works
  fully offline and adds nothing to the manifest that stays there. (Media3's
  own asks are already stripped in euview's manifest.)
- **Embed libraries, don't fork apps.** A forked app brings its own screens,
  which would then have to be reskinned into the family look and kept in step
  with upstream forever. Libraries slot under euview's own screens, in
  eu-look, with the shared sort and view controls (FAMILY_UI.md §12).
- **The build's Kotlin and Compose.** The repo builds with Kotlin 2.0.21 and
  Compose 1.7 (BOM 2024.12.01). A library compiled with Kotlin 2.2 or later
  will not link against that. Every pick below is pinned to the newest
  release that still fits; each has a newer one waiting for the day the repo
  moves to a newer Kotlin and Compose.
- **Licences.** The family is open source and non-commercial and already
  ships AGPL code (libsignal in eumessages), so GPL and AGPL are acceptable.
  They are named where they appear. Everything picked this round happens to
  be Apache-2.0 or BSD.

Sizes are what each adds to the APK, roughly, for the phone's ABI (arm64).
euview's APK is built for arm64-v8a and x86_64 (the emulator) only, as
eumessages is.

## Pictures

**Picked: Telephoto 0.15.1 (zooming) + Coil 3.1.0 (decoding).**

| | |
|---|---|
| Licence | Apache-2.0, both |
| Size | Telephoto ~0.3 MB; Coil core + compose + gif + svg + video ~1.5 MB (androidsvg included) |
| Maintenance | Telephoto: Saket Narayan, releases every few months (0.19 in 2026-04). Coil: the standard image loader for Compose, monthly releases (3.6 in 2026-09) |

Why the old viewer went dark: it decoded one bitmap (up to 4096 px) and
scaled it with a graphics layer. A deep zoom asked the GPU to draw a huge
scaled texture, and when that failed the picture went dark or blank.

Telephoto does what a good gallery does: **sub-sampling**. The picture is
cut into tiles, and only the tiles on screen are decoded, each at exactly the
resolution the current zoom needs. Zoomed out, a 50 MP photo costs a
screen's worth of pixels; zoomed in, it is sharp to the last pixel. Pinch,
double-tap, fling, the quick-zoom gesture (double tap and drag), keyboard
and mouse zoom, and it works inside a pager (swiping between pictures pans
first, then pages). Being Compose, it takes the family look as is.

Coil decodes what the phone can: JPEG, PNG, WebP, **HEIC/HEIF** (Android 9+),
**AVIF** (Android 12+), BMP, ICO; **GIF and animated WebP** play (coil-gif);
**SVG** draws (coil-svg); and a **video's frame** makes its thumbnail
(coil-video). No network module is included, so Coil here only reads local
files.

- **RAW**: DNG opens where the phone's own decoder reads it. Other RAW
  formats (CR2, NEF, ARW…) would need LibRaw (LGPL-2.1, ~3 MB native):
  left out until Jim wants it.
- **Large TIFF**: not decoded by Android at all; it still opens with
  "Open with". A TIFF decoder (e.g. a libtiff build) is a later option.

Weighed and not picked:

- *subsampling-scale-image-view* (Dave Morrissey, Apache-2.0): the classic,
  View-based, last release 2020. Telephoto is its Compose successor in
  spirit and in method.
- *ZoomImage* (panpf, Apache-2.0): also Compose, also sub-samples, also
  maintained; a close second. Telephoto's pager behaviour and its open
  region-decoder interface (which the PDF viewer below reuses) decided it.
- *Fossify Gallery* (GPL-3.0): a fine gallery, but View-based (Glide +
  subsampling-scale-image-view + its own gestures); forking it would bring a
  second UI to reskin.

## PDF

**Picked: PDFium, through PdfiumAndroidKt 1.0.35 — pages drawn as Telephoto
tiles.**

| | |
|---|---|
| Licence | PDFium (Google, Chrome's PDF engine): BSD-3-Clause, with its bundled FreeType (FTL), libjpeg-turbo, OpenJPEG, lcms2, zlib (all permissive). PdfiumAndroidKt (John Gray): Apache-2.0 |
| Size | ~5 MB per ABI (libpdfium.so 4.7 MB + its JNI 0.4 MB on arm64) |
| Maintenance | PDFium: continuously, by Google. PdfiumAndroidKt: active (2.0.3 in 2026-07); 1.0.35 (2025-11) is the last built with Kotlin 2.0, and 2.x needs Kotlin 2.3 |

What it gives euview:

- **Rendering a region at any scale.** PDFium renders an arbitrary piece of a
  page at an arbitrary size. euview hands Telephoto a page as a very large
  "image" whose tiles PDFium draws on demand, so a PDF zooms exactly as a
  photo does: smooth, sharp at any depth, never dark.
- **The words and where they sit** (character boxes): find with every match
  marked on the page, and select-and-copy by holding on a word and dragging.
- **The outline** (bookmarks) as a contents list, and the page's **links**.
- **Annotations** already in the file are drawn.

Weighed and not picked:

- *Android's PdfRenderer* (what euview used): free in size, but it gives text
  and search only on Android 15 (or 12–14 with SDK extension 13), no outline,
  and annotation editing only on Android 16.
- *androidx.pdf* (Jetpack's PDF viewer, Apache-2.0): search and selection
  built in, but still young (alpha/beta in 2025), View/Fragment-based, and
  it needs the same Android 15 / SDK-extension renderer for its features.
  Worth another look when it is stable.
- *MuPDF* (Artifex, **AGPL-3.0**): the most capable engine — PDF plus EPUB,
  MOBI, FB2, CBZ, XPS; and it can **write annotations** (highlights, notes,
  ink) into the file. Its Android library (`com.artifex.mupdf:fitz` 1.28.5) is
  a 21.6 MB AAR (~12–15 MB per ABI, mostly fonts), published on Artifex's own
  Maven repository rather than Maven Central. AGPL is acceptable for the
  family. **It is the upgrade if Jim wants euview to write highlights and
  notes into PDFs** (see Decisions).
- *AndroidPdfViewer* (barteksc, Apache-2.0): the old pdfium View; abandoned.
- *pdf.js in a WebView* (Apache-2.0): needs scripts on in the WebView;
  heavier and slower on a phone than native PDFium.

## EPUB and other books

**Picked: Readium kotlin-toolkit 3.1.2** (navigator + streamer).

| | |
|---|---|
| Licence | BSD-3-Clause |
| Size | ~3–4 MB with its dependencies (jsoup, kotlinx-serialization, WebKit, fragment) |
| Maintenance | EDRLab and the Readium Foundation: the reference EPUB toolkit, used by Thorium and many library apps; 3.4 in 2026-09. 3.1.2 (2025-09) is the last built with Kotlin 2.1 |

It reflows EPUB 2 and 3 in the system WebView (local only: euview has no
INTERNET permission), with pagination or scrolling, font size, themes, the
table of contents, search, and decorations for highlights. Fixed-layout EPUB
works too.

Status: **not wired in this round** (see "What is built"). Until it is, an
EPUB opens as it did — its chapters read as one document by euview's own
small reader, with its pictures.

Weighed and not picked: *MuPDF* (AGPL, renders EPUB as fixed pages; the
one-engine option above); *FBReader* (GPL, old); *KOReader* (AGPL, Lua,
huge); *foliate-js / epub.js* in a WebView (MIT/BSD, needs scripts);
*Book's Story* (GPL-3.0, a Compose reader with its own parser, young).
MOBI/AZW3/FB2: only MuPDF reads these among the light options.

## Office documents (docx, odt, xlsx, ods, pptx, odp, rtf, doc)

**Picked: keep euview's own readers** (`ui-core/…/files/formats`: Docx, Xlsx,
Pptx, Odf, Rtf, DocLegacy — zip plus a small XML reader, no library). They
show a document's text with headings, lists, tables and pictures, a sheet as
tables, a deck's slides as their words and pictures; a docx's plain
paragraphs can even be edited.

There is no light, open-source, faithful renderer of Office files for
Android:

- *Apache POI* (Apache-2.0): reads everything, but is 15 MB+, slow to start
  and was never made for Android; it extracts, it does not lay out.
- *LibreOffice* (MPL-2.0) is the only real layout engine; its Android viewer
  is 100 MB+.
- *mammoth* (BSD-2) turns docx into clean HTML, but is JavaScript.

So: euview reads Office files for their content; exact layout is "Open
with" (the system chooser). A decision is listed below in case Jim wants
more.

## Text, code and Markdown

**Picked: the shared viewers (find, edit, wrap, tidy) + Highlights 1.0.0
for colour.**

| | |
|---|---|
| Licence | Highlights (SnipMe): Apache-2.0 |
| Size | ~0.1 MB, plus kotlinx-serialization-json (~0.3 MB) |
| Maintenance | active (1.2 in 2026-11); 1.0.0 (2024-11) is the last built with Kotlin 2.0 |

Highlights is pure Kotlin, colours Kotlin, Java, C/C++, C#, Rust, Go, Swift,
Dart, Python, Ruby, PHP, JavaScript/TypeScript, Perl, shell and CoffeeScript,
and colours anything else generically (strings, numbers, comments). The
colours are the family's own (amber keywords, muted comments), not a
foreign theme.

Markdown stays on **eumeter's own note renderer** (`NoteMarkdown.kt`), so a
.md file reads exactly like a note in eumeter — "match eumeter" means its
code. *Markwon* (Apache-2.0, View-based, last release 2021) and
*multiplatform-markdown-renderer* (mikepenz, Apache-2.0, Compose,
maintained) were weighed; either would look unlike eumeter's notes.

## Sound and video

**Kept: Media3 ExoPlayer 1.5.1** (Apache-2.0, already in euview since
2026-11-18): plays nearly every container and codec, seeks exactly,
picture-in-picture, remembers where you were. coil-video now gives videos a
thumbnail in recents and folders.

## Archives

**Kept: euview's own** (zip, tar, tar.gz, gz through `java.util.zip` and a
small tar reader in `ui-core/…/files/core/Archives.kt`): lists an archive,
opens any entry over it, saves an entry out.

*Apache Commons Compress* (Apache-2.0, ~1 MB) would add 7z, bzip2, xz, ar,
cpio when they matter. RAR has no open-source decoder under a free licence
(unrar's licence forbids reimplementing it): RAR stays "Open with".

## Whole apps that were looked at

Fossify Gallery and File Manager (GPL-3.0, View-based), Librera Reader
(GPL-3.0, MuPDF inside), MJ PDF (GPL-3.0, pdf.js), Book's Story (GPL-3.0,
Compose), KOReader (AGPL-3.0). None of them would be a better euview after a
fork: each brings its own UI and architecture, where euview needs the
family's. Their engines are what is worth borrowing, and the engines are
what was borrowed.

## Zotero

What Zotero offers, and what euview can do with it without a network:

| Route | Needs | What it can do |
|---|---|---|
| **Zotero's data folder** (`zotero.sqlite` + `storage/`), copied to the phone by the person's own means (their sync, a cable, later eusync) | nothing: a folder picked in the system picker | everything readable: libraries, collections, items, authors, attachments, notes, **annotations** |
| **A library export** (Zotero's "Export library…" as BibTeX with "Export files", or a Better BibTeX `.bib`) | nothing: a folder picked | items and their files; no collections, no annotations |
| Zotero's **Web API** (api.zotero.org) | INTERNET + an API key | read and write everything, annotations included, from anywhere |
| Zotero 7's **local API** (`localhost:23119/api/`, desktop only, read-only, switched on in Zotero's Advanced settings) | the desktop; a phone would reach it over the network | read the desktop's library live |
| The official **Zotero Android app** | — | keeps its library in its own private storage; as far as can be found it exposes no content or documents provider to other apps, only Share / Open with for one attachment at a time — which euview already receives |
| Zotero's **WebDAV file sync** folder | the person's own WebDAV storage reaching the phone | attachments only, each as `KEY.zip` (+ `KEY.prop`); no titles or collections |

**Built: the data folder, and library exports**, both through the system
folder picker:

- *Set up*: "Add Zotero" asks for the folder that holds `zotero.sqlite`
  (Zotero's data directory, as copied). euview copies the database into its
  own cache — **never writes to the person's copy** — and reads it there.
  When the folder's database changes (a newer copy synced in), euview reads
  it again.
- *Browse*: My Library and group libraries, the collection tree, items in a
  collection with title, authors and year, sorted and viewed with the
  family's controls; Unfiled; search across titles and authors.
- *An item*: its fields (all selectable and copyable), its notes as text,
  its attachments. Stored files (`storage/KEY/file.pdf`) open in euview;
  linked files open when they lie under the picked folder.
- *Annotations*: a PDF opened from Zotero shows the item's Zotero
  highlights and underlines on its pages, and lists every annotation
  (highlight, note, image, ink, underline, text) with its page, text and
  comment, tappable to jump to its page.
- *A library export*: a picked folder with a `.bib` file. Items come from
  BibTeX (Zotero's own export or Better BibTeX); attachment paths are
  resolved relative to the folder (Zotero's "files/…" layout), or by
  `storage/KEY/name`, or by file name.

What euview does **not** do: write anything into Zotero. Zotero itself warns
that its database must only be changed by Zotero, and a written copy would
be overwritten (or conflict) at the next sync anyway.

### Decisions for Jim (Zotero)

1. **Live sync with zotero.org?** That needs INTERNET, which euview must
   never have. Options:
   - (a) *eusync carries it.* eusync is the family's one networked app
     ("eusync = family carrier", stage 8 not built). It could fetch the
     library through the Web API (or copy the desktop's Zotero folder, as it
     copies eumeter's record) into a folder euview reads. Nothing new in
     euview; one carrier more in eusync. **Recommended.**
   - (b) *A separate small "euzotero" helper* with INTERNET that only talks
     to api.zotero.org and writes a folder for euview. Same shape as (a),
     more apps.
   - (c) *Leave it to the person's own sync* (Syncthing, a cable, a cloud
     folder) of the Zotero data folder — works today with what is built.
2. **Writing annotations back.** Options:
   - (a) Through eusync and the Web API (annotations are ordinary Zotero
     items there): highlights made in euview would appear in Zotero
     properly. Needs 1(a).
   - (b) Write standard PDF annotations into the PDF itself (Zotero 7 imports
     annotations it finds in a PDF). PDFium can write them but the wrapper
     euview uses does not expose it; **MuPDF (AGPL, +12–15 MB) can**, today.
   - (c) Read-only, as now.
3. **The desktop**: euview is phone-first. On the desktop, Zotero's local
   API is right there on the same machine; a desktop euview could read it
   with no internet at all. Not built (euview has no desktop app yet).

## Other decisions for Jim

1. **Annotating PDFs in euview** at all (highlight, note, ink) — the MuPDF
   question above. Today euview reads annotations; it does not make them.
2. **Office fidelity.** Keep content-first readers (now), or accept a very
   large engine for true layout. Recommended: keep, and hand off with Open
   with.
3. **RAW photos** beyond DNG: LibRaw (LGPL, ~3 MB)?
4. **32-bit phones**: euview is built for arm64 (and the emulator). Adding
   armeabi-v7a costs ~3.5 MB for PDFium.
5. **Upgrading Kotlin/Compose repo-wide** would let every pick here move to
   its current release (Telephoto 0.19, Coil 3.6, PdfiumAndroidKt 2.x,
   Readium 3.4, Highlights 1.2). That is a family-wide change, not euview's.

## What is built (2026-11-20)

The status lives here and is kept current.

- Start screen: recents with thumbnails, places (folders added through the
  system picker), Zotero, and "Open a file"; the family's sort and view
  controls; the gear.
- Places: a folder browsed in list or grid with thumbnails, sorted by name,
  modified, size or kind; pictures in a folder swipe from one to the next.
- Pictures: Telephoto + Coil, sub-sampled; tap hides the bars.
- PDF: PDFium pages as tiles; find with marks; hold-and-drag to select and
  copy; contents; go to page; links; Zotero annotations shown and listed.
- Code: coloured by Highlights (the shared text viewer, through a new
  `FilePlatform.highlight` hook; eumeter is unaffected).
- Zotero: data folder and library export, read-only, as above.
- Everything else: the shared viewers, unchanged, now able to take a
  host's own viewer for a kind (`FilePlatform.bodyFor`), which is how
  euview's pictures and PDFs also appear for files inside archives and mails.

Not built yet: Readium for EPUB; writing annotations; a desktop euview.
