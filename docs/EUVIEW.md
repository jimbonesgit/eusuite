> **Route C is under way (2026-11-20):** euview is our own Compose shell
> with upstream engines for the hard kinds (docs/EUVIEW_BASE.md). Where the
> library picks below were overtaken, they say so. What exists today is in
> "What is built" at the end, and what Jim still decides is under
> "Decisions still open for Jim".

# euview: the plan, and what it is built on

euview is the family's file viewer: whatever another app hands over with
"Open with" or Share, and whatever the person opens from euview itself. It
has no INTERNET permission, and never will. Since 2026-11-21 it has exactly
two others, both optional in use and both for one thing: FOREGROUND_SERVICE
and FOREGROUND_SERVICE_MEDIA_PLAYBACK, so that sound can go on when euview
is left (see "Sound and video"). Both are granted at install; euview asks
for nothing at run time, and the service runs only after the person said
yes. (Plus the family seam's own permission, as every family app has.)

Jim, 2026-11: "euview is absolute shite like even trying to zoom on a
picture it goes dark … it feels lazy and cheap and has some of the most
potential." / "its so bare when you open it fresh" / "in the redo this time
prioritize research and borrowing open source software … big things to
consider are if possible zotero integration."

So this round started with a survey: for each kind of file, what mature,
light, maintained open-source code already exists for Android, and which one
euview should borrow. The picks are below, then what is built
and what is left for Jim to decide.

## Ground rules that shaped the picks

- **No network, no permissions.** A library is only acceptable if it works
  fully offline and adds nothing to the manifest that stays there. (Media3's
  own asks are already stripped in euview's manifest.) The one exception,
  Jim's (2026-11-21): the media-playback foreground service for playing
  on in the background (see "Sound and video").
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

A double tap steps through sizes a person can use (2026-11-22,
`PictureZoom`): from the fitted picture to 100% (one pixel of the picture on
one of the screen), with a stop between for a photo far bigger than the
screen, then the whole picture again; a small picture gets 2.5×. (Telephoto's
own double tap went straight to the deepest zoom allowed, 16 screen pixels to
each pixel of the picture.) A picture's ⋮ also has "Use as…" (wallpaper, a
contact's photo: the system's own chooser), Rotate, and **Crop…** (2026-12-06;
`Crop.kt`, `PictureCrop.kt`, `PictureActs.crop`): the picture with a frame
over it, a corner, an edge or the whole frame dragged, the kept size said in
the picture's own pixels. "Save…" asks before it writes over the original;
"Save a copy…" sits beside it and is the only one for a picture lent to read.
Only the kept part is decoded, at full size. A JPEG is re-encoded once (quality
95), stored upright, and keeps its EXIF's when, camera, shot and place (the
tags in `PictureActs.KEPT_TAGS`; not maker notes or the embedded thumbnail); a
PNG or WebP is written without loss, as Rotate writes it. Compiled and
unit-tested (`CropTest`), never run on a phone.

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

**Superseded (2026-11-20): PDFs now open in pdf.js** (see "What is built").
PDFium was never wired in: PdfiumAndroidKt 1.0.35 turned out to be built
with Kotlin 2.2, which this build (2.0.21) cannot link. What follows is the
earlier reasoning, kept for the record.

**Was picked: PDFium, through PdfiumAndroidKt 1.0.35 — pages drawn as Telephoto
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

**Superseded (2026-11-20): books now open in foliate-js** (see "What is
built"). Readium was never wired in.

**Was picked: Readium kotlin-toolkit 3.1.2** (navigator + streamer).

| | |
|---|---|
| Licence | BSD-3-Clause |
| Size | ~3–4 MB with its dependencies (jsoup, kotlinx-serialization, WebKit, fragment) |
| Maintenance | EDRLab and the Readium Foundation: the reference EPUB toolkit, used by Thorium and many library apps; 3.4 in 2026-09. 3.1.2 (2025-09) is the last built with Kotlin 2.1 |

It reflows EPUB 2 and 3 in the system WebView (local only: euview has no
INTERNET permission), with pagination or scrolling, font size, themes, the
table of contents, search, and decorations for highlights. Fixed-layout EPUB
works too.

Status: **never wired in, and no longer planned.** Books open in foliate-js
instead (2026-11-20; see "What is built"), so nothing of this section is in
the app; it stays as the record of what was weighed.

Weighed and not picked: *MuPDF* (AGPL, renders EPUB as fixed pages; the
one-engine option above); *FBReader* (GPL, old); *KOReader* (AGPL, Lua,
huge); *foliate-js / epub.js* in a WebView (MIT/BSD, needs scripts);
*Book's Story* (GPL-3.0, a Compose reader with its own parser, young).
MOBI/AZW3/FB2: only MuPDF reads these among the light options.

## Office documents (docx, odt, xlsx, ods, pptx, odp, rtf, doc)

**Superseded (2026-11-20): office files now open in OpenDocument.core**,
laid out as pages, with light editing (see "What is built";
docs/EUOFFICE_RESEARCH.md). Its localhost server is not used, so euview
still has no permission. euview's own readers stay as the "Text" view.

**Was picked: keep euview's own readers** (`ui-core/…/files/formats`: Docx, Xlsx,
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

**The player's hands (2026-11-22; `Media.kt`, pure parts in `PlayerLogic.kt`
and `FolderMates.kt`).** Jim: "one finger drag seems worth too, but two
finger zoom should be important … all the handiness things you might expect
or appreciate in one place."
- *One touch is one thing.* One finger: a tap shows or hides the controls; a
  double tap on a side skips 10 s (the middle plays or pauses); drawn
  sideways over the fitted picture it seeks, the time reached and the
  distance shown large (a width of the screen is 90 s, a tenth of a long
  film, never more than the file), and a second finger landing calls the
  seek off: back where it was. A drag that starts at the screen's very edge
  is the system's Back, never a seek. Two fingers: the picture is pinched
  larger (to 8×) and moved, and nothing else can happen. Zoomed, one finger
  moves the picture; a double tap or "Fit" brings the whole picture back.
- *The picture stays a SurfaceView*, scaled and moved by the view's own
  scale and translation inside a clipping box. Since Android 7 (euview's
  floor is 8) a SurfaceView's surface follows its view's transform in step
  with the rest of the window, and it lies behind the window, so whatever
  the window draws outside the box covers it. A TextureView would cost the
  video's direct path to the display (more battery, no HDR, less exact
  frame timing) to gain nothing here.
- *The folder's other files.* Where euview can read the folder (a file://
  path, a folder added to Places) the player has previous and next, in the
  order of the names as people number them ("2" before "10"). A file lent
  for one look has no folder euview may see: no buttons are drawn.
- *More (⋮):* Subtitles (the file's own tracks, and a subtitle file lying
  beside the video: `film.srt`, `film.en.vtt`, `.ssa/.ass`; the first one
  beside it shows as the video opens), the sound track when there are
  several, "At the end" (Stop / Play it again / Play the next, kept for
  every file), "Fill the screen" for a video. Speed keeps its own pill
  (0.5–2×, pitch kept).
- *It plays as it opens* when the person just opened it (Settings › "Play
  as soon as it opens", on); never a file put back after the system closed
  euview.
- *Not built* (ranked in the round's report): the folder playing on while
  euview is in the background (the player lives with the open file, not in
  the service), frame step, A–B repeat, a sleep timer, a frame's
  screenshot, brightness/volume swipes, a rotation lock.

**Playing on in the background, with lock-screen controls (Jim,
2026-11-21; `Background.kt`).**
- *Asked once, only when it matters:* the first time something is playing
  when the person leaves euview or locks the phone, euview asks when they
  come back: "Keep playing when you leave?" — Keep playing / No. Either
  answer is kept; a No (or a tap beside the question) is never asked again.
  Settings › "Keep playing in the background" changes it at any time.
- *Yes:* sound, and a video's sound, go on when euview is left or the phone
  is locked; play/pause and ±10 s sit on the lock screen and in the
  notification, with the track's title, artist and artwork when it has
  them, and Stop (which also takes the notification away). A video still
  goes into its small window when that is on; closing the small window ends
  the video.
- *No (or not asked yet):* everything as before — a video pauses when
  euview is left (unless it went into its small window), a sound goes on for
  as long as Android lets a background app play, with no controls.
- *Permissions:* FOREGROUND_SERVICE and FOREGROUND_SERVICE_MEDIA_PLAYBACK,
  both normal permissions granted at install, needed for Android's
  media-playback service, the only way to keep playing once the app is off
  the screen. The notification is a media session's, which Android 13+
  shows without the notification permission, so POST_NOTIFICATIONS is not
  asked for (it is explicitly kept out of the manifest). No WAKE_LOCK.
- *Built on Android's own MediaSession*, not Media3's MediaSessionService.
  Media3's session module at the player's version (1.5.1) was not on this
  machine and nothing could be downloaded; the one release there (1.11.1)
  is built with Kotlin 2.2, which this build (2.0.21) cannot link — the
  same wall as PdfiumAndroidKt. The player stays ExoPlayer; the service only
  points at it while the file is open (`NowPlaying`) and ends with it. When
  the family moves to a newer Kotlin, Media3's session can replace these
  ~250 lines with the same behaviour.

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

## Zotero: removed (2026-11-21)

Jim, 2026-11-21: Zotero was never meant to be in euview; it is the
reference manager for euoffice. euview's Zotero reader (a start-screen
section, a library browser over a copied `zotero.sqlite` or a BibTeX
export) is removed. euview opens PDFs from wherever they are, Zotero's folders included, like
any other file.

## Other decisions for Jim

1. **Annotating PDFs in euview: settled 2026-11-21** — yes, with pdf.js's
   own editor, written into the PDF (no MuPDF needed). See "PDF".
2. **Office fidelity.** Keep content-first readers (now), or accept a very
   large engine for true layout. Recommended: keep, and hand off with Open
   with.
3. **RAW photos** beyond DNG: LibRaw (LGPL, ~3 MB)?
4. **32-bit phones**: euview is built for arm64 (and the emulator). Adding
   armeabi-v7a costs ~3.5 MB for PDFium.
5. **Upgrading Kotlin/Compose repo-wide** would let every pick here move to
   its current release (Telephoto 0.19, Coil 3.6, PdfiumAndroidKt 2.x,
   Readium 3.4, Highlights 1.2). That is a family-wide change, not euview's.

## What is built (2026-11-20, route C, first stage; daily-use pass the same day)

Written to match the code in the tree, and nothing more. **Compiled and
unit-tested only: none of it has been run on a phone or an emulator.** The
two web host pages were run in desktop Chrome (headless) against the
fetched engines: a PDF loaded, its outline, find counts, thumbnails, go to
page and night all answered; an EPUB loaded with its contents, turned
pages, was searched and jumped to a match. The office engine was checked
only by reading its Java bindings and its embedded scripts; it has not been
run.

APK (debug, arm64-v8a + x86_64): **40.3 MB** for both ABIs; one phone gets about 29 MB (arm64 only). That breaks down as: before office 16.9 MB (pictures, pdf.js 6.6 MB uncompressed, foliate-js 0.3 MB, Media3), and office adds `libodr_jni.so` about 10 MB per ABI after AGP's strip, plus `libc++_shared.so` 1.2 MB

### Engines, and where they come from

| Kind | Engine | Licence | How it gets here |
|---|---|---|---|
| PDF | pdf.js 6.5.438 (`pdfjs-dist`, legacy build) | Apache-2.0 | `euview/fetch.sh`: the npm registry's tarball, SHA-256 pinned |
| EPUB, MOBI/AZW3, FB2/FBZ, CBZ | foliate-js at commit 78914ae (2026-05-01) | MIT | `euview/fetch.sh`: GitHub's archive of that commit, SHA-256 pinned |
| Office | OpenDocument.core 7.8.0 (`app.opendocument:odr-core-android`) | MPL-2.0 | Maven Central, like any dependency |
| Pictures | Telephoto 0.15.1 + Coil 3.1.0 | Apache-2.0 | Maven |
| Code colours | Highlights 1.0.0 | Apache-2.0 | Maven |
| Web host | androidx.webkit 1.12.1 (`WebViewAssetLoader`) | Apache-2.0 | Maven |

**Fetched, not vendored.** pdf.js is about 30 MB unpacked (6.6 MB of it
shipped). Upstream code is never committed, as with eumail. `fetch.sh`
needs only curl and tar: there is no Node and no build step. foliate-js is
plain ES modules (its README: "There's no build step") and ships its own
prebuilt `vendor/zip.js` and `vendor/fflate.js`. Its vendored pdf.js is
left out. The files go to `~/Documents/GitHub/euview-engines`
(`src/` = the archives unpacked, `out/assets/engines/` = what ships, each
with its `LICENSE` and a `VERSION` line). `euview/build.gradle.kts` adds
`out/assets` when it exists. Without it the build still succeeds, says so
in the log, and PDFs and books fall back to the shared viewers. Each
engine's licence file ships inside the APK beside it
(`assets/engines/pdfjs/LICENSE`, `assets/engines/foliate/LICENSE`, and the
wasm decoders' `LICENSE_*` files).

**Still no network.** The engines need no permission (the manifest's two,
since 2026-11-21, are the media player's: see "Sound and video"). Each
engine runs in a WebView (`Engines.kt`) with:
- no file or content access, no storage and no zoom of its own;
- network loads blocked;
- every request answered from inside the app by `WebViewAssetLoader`:
  `/assets/` for our host pages and the engines, `/doc/<token>` for the
  open file (streamed from its grant), `/office/` for the office engine's
  pages. Everything else gets an empty 404.

The host pages carry a strict Content-Security-Policy. A book's own
scripts are blocked by it, because the CSP is inherited by foliate's blob
frames. The page talks back through one method (`euview.post`). Links out
of a document go to the system chooser. A killed renderer (a huge scan)
rebuilds the view twice, then says so, instead of crashing euview.

### By kind

- **Start screen** (`Home.kt`, `Library.kt`):
  - Recents with small pictures, made when a file is opened: a picture
    itself, a PDF's first page, a video's frame. They are kept in euview's
    own files. A recent whose grant has gone says so instead of failing.
    A row says how far the file was read: a PDF's page ("p. 42 of 310"),
    a book's share ("37%"), from the same per-file memory that reopens it
    there (`PrefsResumeStore.progress`). Nothing is said at the start.
    Recents can be switched off in Settings › "Remember recent files"; off
    forgets them.
  - Places: folders added through the system folder picker, with a lasting
    read grant and no storage permission. They are browsed with folders
    first, sort Name/Modified/Size/Kind, and list or grid. Images and
    videos in a folder show their picture.
  - Open a file.
  - Sort and view use the family's `EuListBar`, `EuSortButton` and
    `EuViewToggle`, remembered per screen in `eu_lists`.
- **Pictures** (`Pictures.kt`): Telephoto sub-samples, so zoom is sharp to
  the last pixel and nothing too big is drawn. This is the "goes dark" fix.
  Coil decodes animated GIF/WebP and HEIF/AVIF where the phone can. SVG
  stays on the shared viewer, which can also edit its source.
  - A picture opened from an added folder brings the folder's other
    pictures, in the order shown: swipe to the next (`AlbumPager`), with
    "3 / 24" at the foot. Only the tapped one goes to Recent. A picture
    another app hands over comes alone (euview may not list its folder).
  - Several pictures shared at once (a gallery's selection:
    `SEND_MULTIPLE`, `image/*`) swipe the same way, in the order sent; the
    first goes to Recent. Back leaves to the app that shared them.
- **PDF** (`PdfEngine.kt`, `assets/host/pdf-host.mjs`): pdf.js's
  `PDFViewer` component draws only the pages. Our Compose bar provides:
  - page "3 / 120" (tap to go to a page: the field opens focused, the
    keyboard's Go goes);
  - find, using the shared `FindBar`; pdf.js marks every match and counts
    them;
  - contents (the outline, tap to go);
  - pages (a thumbnail grid rendered by pdf.js, current page marked);
  - night (pages inverted, remembered);
  - pinch zoom (pdf.js's own `TouchManager`); turning the phone keeps the
    page's fit (page width), a pinched zoom stays as it was;
  - double-tap: at the fit, twice as close on the point tapped; zoomed,
    back to the page's width. A pinch, a drag, a link or a form field is
    never read as a tap. While zoomed, a "Fit width" button sits in the
    bar;
  - the ground, ink and accent follow a theme change live;
  - page canvases at pdf.js's own Android cap (5 MP, sharp detail drawn on
    top when zoomed), not the 16 MP set before;
  - selectable text, with the system's Copy and Share;
  - a password prompt;
  - links out of the file go to the chooser.

  The page you were on is remembered per file.

  **Annotating (Jim, 2026-11-21: "if it can be done relatively
  robustly").** pdf.js's own annotation editor (`AnnotationEditorUIManager`,
  the one Firefox ships, desktop and Android), driven from euview's bar:
  - the pen in the bar opens a row of tools: **Highlight** (over words: hold
    and drag to select; elsewhere: a free stroke), **Text** (tap where it
    goes, type), **Draw**, **Picture** (the system's own picker; the
    picture goes in the middle of the page in view, then moves and resizes).
    The chosen tool tapped again puts it down, to scroll and read. While
    annotating, Find, Contents, Pages and Night step aside.
  - each tool's colours (pdf.js's five highlight colours; five inks for
    text and drawing) and a drawing's thickness, remembered per tool;
  - **Undo** and **Redo** (pdf.js's own command stack). A placed annotation
    selected shows pdf.js's own small toolbar (delete, colour);
  - annotations already in the file (made in Zotero, Acrobat or anywhere)
    are drawn as before and **kept** when saving; those of a kind pdf.js
    edits (highlights, ink, text, pictures) can also be moved or deleted
    while annotating;
  - **saved into the PDF itself** (`saveDocument`: the file as it was,
    byte for byte, with the changes appended — an incremental update, so a
    signed PDF keeps its signed part). The office editor's rules: **Save**
    only with a real write grant (the toast says the file itself now holds
    them); otherwise, and always beside it, **Save a copy…** in a place the
    person picks (the toast names the copy). A file lent to read says so
    under the row. Filled-in form fields are saved the same way.
  - **never silently lost:** any stroke counts as unsaved at once (even
    before its tool is put down). Leaving asks first ("Discard changes?"),
    now also for a file another app handed over (Back there used to leave
    without asking — that was true of office edits too, and is fixed for
    both). A theme change, Night or turning the phone never reloads the
    page. If the page engine itself is killed by the system, euview says
    the unsaved annotations went with it. As with office edits, euview
    being closed by the system in the background still loses them.
  - Left out: **comments** (pdf.js 6.5's comment tool needs the full
    viewer's comment sidebar and dialog, which the component does not
    include) and **signatures** (the same: the signature dialog and store
    are the full viewer's). Typing a note is the Text tool.

  Print prints the file as last saved: unsaved annotations are not on the
  paper.
- **Books** (`BookEngine.kt`, `assets/host/book-host.mjs`): EPUB, MOBI,
  AZW3, FB2/FBZ and CBZ as pages, in the family's ground and ink and
  euview's text size. The bar provides:
  - the current chapter;
  - previous and next page (swiping also turns pages);
  - find through the whole book, with every match marked in the accent;
  - contents;
  - a slider through the book with a percentage;
  - the family's gear: text size and theme (euview's own settings, the
    same as the start screen's), followed at once at the same place.

  The place is remembered per book as an EPUB CFI. Not built: TTS,
  dictionary, highlights.
- **Office** (`OfficeEngine.kt`): OpenDocument.core lays documents, every
  sheet and every slide out as HTML pages. Several views appear as chips.
  - **The spike's answer: yes, with no socket.** euview asks the engine
    for each page's bytes (`HtmlService.exists / mimetype / write`) inside
    `shouldInterceptRequest`. Upstream's localhost `HttpServer` (the only
    reason its app has INTERNET) is never started. This is verified in the
    bindings, not on a device (see the top of this section).
  - Find uses the engine's own search (`odr.search`) through the shared
    `FindBar`.
  - **Edit**, offered when the engine lays the file out as editable:
    `odr.editing.enable()` → `odr.generateDiff()` → `Document.edit(diff)`
    → `saveToMemory()`. Then:
    - **Save** writes back through the grant, and is shown only when
      euview holds a write grant (`UriSource.writable`: the sender's or
      the picker's). The toast says the file itself was changed.
    - **Save a copy…** is always there once something changed: the
      system's save-as, in a place the person picks; the toast names the
      copy. A mail attachment (lent to read) is edited all the same and
      kept this way; a line under the bar says so when editing starts.
    - While there are edits, the Pages/Text chips and the other sheets'
      chips are held (leaving the page would drop the edits), and a theme
      change waits instead of laying the file out again.
  - A **Text** chip shows euview's own content readers (the old view).
    They are also offered when the engine can't read a file.
  - Locked files ask for their password.
  - The Kotlin stdlib that the AAR declares (2.2) is excluded, since its
    bindings are plain Java.
  - The AAR declares minCompileSdk 36, and this build's AGP 8.7.3 stops at
    35, so euview's AAR-metadata check is switched off (`build.gradle.kts`)
    until the family moves AGP/compileSdk up.
- **Text and code:** the shared viewers, with code coloured by Highlights
  in the family's colours (`CodeColours.kt`), inside archives too.
- **Share and Open with** go through the system chooser and exclude euview
  itself. Family apps are never forced.
- **Print** (the header's menu, beside Share; `Printing.kt`): Android's
  print dialog, which also offers Save as PDF. A PDF prints its own bytes;
  a picture prints upright, fitted to one page.
  - An office file is laid out again by the engine, read-only and light
    (white paper in a dark theme), in a WebView off screen, and printed
    through WebView's own print adapter (`OfficePrint`). A document prints
    whole; a workbook or deck prints the sheet or slide on screen. It is
    the file as last saved: unsaved typing is not on the paper.
  - Text, code, data, CSV and notes print their words as saved, lines kept
    and wrapped (code and data in a fixed-width face), up to 4 MB.
  - Their look on paper is the WebView's layout, not the program that
    made the file. Audio, video, books and archives have no Print.
- **Shared editors** (text, the Text view's .docx): a Save that fails (a
  read-only grant) now offers **Save a copy…** beside it, and the message
  no longer points at another app.
- **Coming back:** a file opened from the start screen opens again after
  the system closed euview in the background (saved instance state); a
  handed-over file comes back with its intent, as before, and is not added
  to Recent a second time. When the sender lets a grant last, euview keeps
  it, so that file opens again from Recent after a restart.

### Verified

- `:euview:assembleDebug` and `:euview:testDebugUnitTest` pass. The new
  tests (`LibraryRulesTest`) cover:
  - recents and places rules;
  - the engines' MIME types.
- The ui-core hooks (`FilePlatform.bodyFor`, `.highlight`, `.print`) are
  additive with defaults; `:eufiles:compileDebugKotlin` (which compiles the
  same shared viewers) passes.
- The PDF page's refit on resize was run in headless Chrome against the
  fetched pdf.js: page 385 → 784 → 385 px as the frame widened and
  narrowed (the previous page stayed at 385).
- The APK asks no permission but the family seam's and, since 2026-11-21,
  FOREGROUND_SERVICE + FOREGROUND_SERVICE_MEDIA_PLAYBACK (checked in the
  merged manifest: no INTERNET, no POST_NOTIFICATIONS, no WAKE_LOCK).
- **PDF annotating, in headless Chrome against the fetched pdf.js 6.5.438**
  (no network; the host page served from a local folder, euview's bridge
  stood in by a script, touch and mouse sent through Chrome's DevTools as
  real input): on a PDF carrying a Square and a sticky note made
  "elsewhere", a drawing (red, then a second stroke undone), a text box
  typed into, a free highlight with a finger, a highlight over words
  selected with the mouse, and a picture through the pick route were made
  and saved; the saved file, read back, held the Square, the note, Ink,
  FreeText, Highlight, Ink (the free highlight) and Stamp. Opened again,
  everything was drawn; one more drawing saved straight from the Draw tool
  (committed first) kept all eight. A 2.6 MB PDF came back in four pieces
  over the bridge, its first 2,641,253 bytes identical to the original. A
  cancelled picture and a non-picture were refused without leaving an
  empty box. The page reported no errors.

### Daily-use pass (2026-11-20): what was walked and what is left

Walked through the code, flow by flow, as a person using euview daily:
open a PDF from Downloads or Open with; read, zoom, find, go to a page;
reopen from Recent at the same page; an EPUB's text size and theme; a
.docx/.xlsx/.pptx from mail, fix a typo, save; photos; code and text; an
unknown file; share, print, open with; rotation,
dark mode, coming back; big files. The fixes are listed in the sections
above. Still true after the pass:

- **Big PDFs load whole** into the page engine (`disableRange`): the
  asset loader can't answer byte ranges. A very large file can still run
  the renderer out of memory; euview then says so (twice rebuilt first).
- **Unsaved office or text edits** are lost if the system closes euview
  in the background before Save. The file and the place in it come back;
  the typing does not.
- **One picture handed over by another app** doesn't swipe: euview has
  no permission to list the folder it came from. (Several shared at once
  do swipe: see Pictures.)
- **Several shared pictures after a rebuild** (the phone turned, or the
  system closed euview in the background): they come back from the share,
  at the first picture rather than the one reached.

Built after the pass (2026-11-20, second round; not yet seen on a phone):
PDF double-tap zoom and "Fit width"; the page reached (PDF) and the share
read (books) on Recent rows; Print for office files and text; several
pictures shared at once. Each is described in its section above.

Built 2026-11-21 (Jim's decisions of the day; compiled, unit-tested and,
for the PDF page, run in headless Chrome; not yet seen on a phone): PDF
annotating ("PDF") and playing on in the background ("Sound and video").
Phone checks:
1. A PDF from Files (Save offered): pen → Draw a line, Undo it, draw again;
   Text: tap, type; Highlight: hold on a word, drag the handles — does it
   turn into a highlight when you let go? Picture: pick a photo (JPEG/PNG).
   Save: the toast says the file itself holds them; reopen it in euview and
   in another PDF app: all there, and an annotation made elsewhere before
   still there.
2. A PDF attachment from mail (lent to read): the line under the tools says
   so; only "Save a copy…" is offered; the toast names the copy.
3. With unsaved annotations: Back (both from the start screen and from a
   file handed over by mail) asks "Discard changes?"; turning the phone, the
   theme switching, Night: nothing lost.
4. Pinch to zoom and scroll with a tool in hand (two fingers), and with the
   tool put down (tap it again): one finger scrolls.
5. Play a song, lock the phone: the first time, nothing on the lock screen;
   unlock and come back to euview: asked once. Keep playing → lock again:
   the song goes on, with play/pause and ±10 s on the lock screen and in
   the shade; Stop takes the notification away. On Android 13+: the
   controls show although euview was never given the notification
   permission (if they don't, the media session exemption failed and
   POST_NOTIFICATIONS is needed after all).
6. Answer No on another install (or switch it off in Settings): a video
   pauses when you leave, and the question never comes back.
7. A video with background on: leave euview (small window on) — the small
   window; close it — the video stops. Lock the phone — its sound goes on.

Proposals (taste, not built; for Jim):
- a larger text step (1.4×) and a sepia ground for books.


### Not built yet (the next stages, EUVIEW_BASE.md §5.2)

- EPUB annotation. (PDF annotating is built: see "PDF".)
- Reading aloud, and dictionary.
- 7z/RAR archives.
- PDF forms and page reorder.

Built since this list was written: picture rotate and crop (see "Pictures");
**desktop euview** (`euview-desktop/`, 2026-11-22: the shared viewers and
editor, a picture view for a mouse, PDF pages through the system's poppler
tools, a file per tab; animated GIF and WebP play since 2026-12-06,
`Animation.kt`, with Pause / Play on the bar and P, at rest while its tab is
not shown or the window is minimised).

On the desktop since 2026-12-16 (Jim, 2026-11-21: annotate any PDF):
- **Writing on a PDF** (Annotate on the bar; `PdfAnnotate.kt`, `PdfMarks.kt`):
  highlight words, type text, draw, add a picture, remove. poppler draws the
  page, our marks lie over it, and Save adds them to the file as ordinary PDF
  annotations (Apache PDFBox, added at the file's end: nothing already in it
  is rewritten), so any other program shows and edits them. Unsaved marks are
  kept if the window closes.
- **Sound and video** (`Vlc.kt`, `PlayerScreen.kt`): played by the system's VLC
  engine (libvlc5 and vlc-plugin-base, which install-desktop.sh puts on), with
  the phone's own rules: where you left off, what comes next in the folder,
  speed, subtitles and sound tracks. Space or K plays and pauses, the arrows
  step, F fills the screen.

Still absent on the desktop: HEIC / AVIF, books (foliate-js is not wired there).

## Decisions still open for Jim

2. **Office and the internet.** It is not needed: the interception route
   avoids it. Kept here only in case a later engine version drops
   `HtmlService.write`. Full office editing becomes a separate euoffice
   (decided 2026-11-20; EUOFFICE_RESEARCH.md).
4. **Collabora**: settled 2026-11-20 — euoffice is Collabora (docs/EUOFFICE.md).
5. **Where annotations go: settled (Jim, 2026-11-21).** PDFs have purposes
   beyond journal articles: euview annotates them with pdf.js's own editor,
   into the PDF file itself (see "PDF"). Zotero stays the citation workflow
   for now, in Zotero's apps (not in euview). PDF stays on plain pdf.js.
6. **Node on the build machine.** This is not needed today: everything is
   prebuilt.
7. **APK size.** See the line above. The office engine is most of it.

## What euoffice's road to usable teaches euview (Jim, 2026-11-26)

euview is not the editor, but the same work got euoffice to usable and applies here:
- **Real use first:** a real file the person relies on (a talk deck), walked end to end; every complaint reproduced live before
  any fix, measured before and after (open time, page/slide change, first frame), and the whole walk re-run after every round.
- **A live harness:** the built app under a private headless desktop, real pointer and keys, screenshots compared step by step
  against the previous build (euoffice/tests/live/). euview needs the same for PDFs, photos, videos and documents.
- **Fidelity checks:** what the file looks like in its own program versus euview (PDF pages, EXIF rotation, colour profiles,
  subtitles, odd video codecs), as euoffice compares with PowerPoint.
- **The basics people expect, everywhere:** right-click menus that always offer the obvious (copy, open with, show in folder),
  Ctrl+click and Shift+click choosing, keys that work with nothing selected, drag and drop in and out, find (Ctrl+F) in
  text and PDFs, window size and place remembered, tabs always shown with +, one bar for tabs and window buttons.
- **Speed where it is felt:** cache what is decoded, prefetch the next item in the folder, never redo work on a slide/page
  already shown; first picture before the rest.
- **Saving never surprises:** light edits (rotate, crop, annotate a PDF) ask before writing over the original, never autosave
  silently, and keep a recovery copy.
- **Layers over upstream where an upstream app is used** (docs/EUVIEW_BASE.md): small, named, re-laid edits that fail loudly.

## Markdown tables (2026-12-20)

A table in a Markdown file shows as columns that line up where the page is wide enough, and row by row ("heading: value")
where it is not (`MarkdownFences.tables`, ui-core). Find and copy see the same text.

## With euoffice, euview only looks at office files (checked 2026-12-22)

The rule is Jim's of 2026-12-13 (docs/EUOFFICE.md §1.0): one editor in the family. Where euoffice is installed,
euview's Edit on a document, workbook or deck says "Edit in euoffice" and hands over the same file, and euview's own
editing of it (the page edit of OpenDocument.core, the text edit of a .docx's paragraphs) is not offered. Alone, euview
keeps its light editing. The hook is `FilePlatform.editInOffice` (ui-core), answered by each host. Until this day it
had been seen once, for one .docx on the phone. What was looked at, with made-up files only:

**On an Android emulator** (the Pixel 8 image, Android 17, today's debug build of euview, started through
`scripts/eu-run` and ended after):

| | Without euoffice | With euoffice |
|---|---|---|
| .docx, .odt, .xlsx, .pptx, Pages view | "Edit in page"; pressed, it edits and reads "Stop editing" | "Edit in euoffice", and no "Edit in page" |
| the same, Text view | "Edit text" on the .docx, "Save a copy" | "Edit in euoffice", no "Edit text"; "Save a copy" stays |
| a .txt | "Edit text" | "Edit text": it is not an office file |

Pressing "Edit in euoffice": with the real euoffice (the built APK, signed again with the test key so that it could
sit beside a test build of euview) euoffice came to the front, asked for a name as it does at its first start, and
was given `ACTION_EDIT` with read and write on the file. The document inside euoffice was not seen that time: the
emulator filled the temporary disk and was ended. With a stand-in app under euoffice's name that prints what it is
given: the same `content://` address, the file's own kind, all 1,028 bytes read, and "may write: yes"; for a file
that had been lent to euview for reading only, "may write: no", so euoffice gets what euview holds and no more.

**On the computer** (the desktop harness, `ScreensHarnessTest`, with a stand-in program for euoffice): the same two
columns for a .docx, and the stand-in is started with the file's path; every file is byte for byte as it was.

**Wrong, and mended the same day:**

- *The computer offered "Edit in euoffice" on a book and on a web page.* Its hook had no check of the kind, and an
  EPUB reads through the document viewer. Now only a document, workbook or deck that is a file on the computer is
  handed over (`FileKinds.forOffice`, `officeFor` in DeskLogic.kt); a book keeps no edit at all and a page keeps its
  Source view.
- *A workbook had no way to the editor* in the shared sheet view (the computer, and the phone's Text view): euview has
  no editing of sheets there, so nothing said euoffice was a press away. It has "Edit in euoffice" beside "Save as
  CSV" now, on an empty sheet too.
- *The button did not follow euoffice leaving or arriving while a file was open.* Seen on the emulator: euoffice
  removed with a document open, the button still read "Edit in euoffice", and the press ended on the system's "No
  apps can perform this action", with euview's own editing still hidden. The phone now looks each time euview comes
  to the front (`ViewActivity.officeHere`), and the viewers read the answer as state. Seen after the mend, the same
  way: euoffice removed, back in euview the button reads "Edit in page" (and "Edit text" in the Text view) and
  edits; installed again, it reads "Edit in euoffice" and hands the file over.

**Left as it is, on purpose:** text put back from a draft that was never saved still opens in euview's own editor
with euoffice installed, because typed text is never dropped; euview still answers another app's "Edit" for a .docx
(it then shows the document with "Edit in euoffice"). **Not tried:** a real phone; the family-signed builds side by
side (only the test signing was used); euoffice refusing a file (the code then shows "Open with…").

## PDFs: one reader for the family, Firefox's (Jim, 2026-12-24)

Jim: "firefoxs built in pdf reader is pretty good, has text additio and
signing and all of those things. maybe euview should borrow much of this
framework and behaviour for its pdf handling?" and, the same day: "document
that endgoal is euview just reads PDFs like that, same way eumail and eubrowser
do already basically just its own PDF reader is based on that, but since big
job can defer for now."

**The end goal.** euview reads, fills, marks and signs a PDF with pdf.js, the
reader eubrowser and eumail already show on the computer, as euview's own PDF
reader built on it, on the phone and on the computer alike. One reader, one
behaviour, one set of saved signatures in the family.

**Where it stands (read 2026-12-24; steps 1 and 2 built 2026-12-26).**

| Where | Engine | Missing beside Firefox's reader |
|---|---|---|
| euview, phone | pdf.js 6.5.438 in a closed WebView, no internet | comments; its kept signatures are the phone's own file, not yet one set with the computer's |
| euview, computer | poppler draws, PDFBox writes marks; "Open in eubrowser's reader" where eubrowser is installed | alone: forms, signing, comments, outline, choosing words on the page |
| eubrowser, eumail, computer | Firefox's full reader (pdf.js 6.5.273) | nothing; one signature set (`$XDG_DATA_HOME/eu/pdf-signatures.json`) |
| eubrowser, phone | Mozilla's bare viewer | every editing tool (off on Android by Mozilla's own rule) |

**The steps.**

1. *Built 2026-12-26.* Phone: signatures in euview's own pdf.js host
   (`assets/host/sign.mjs`, handed to the page component as its
   `signatureManager`). Annotate › Sign opens a dialog of ours inside the page
   (dark, the family's tones): draw, type or pick a picture; "Keep it on this
   phone for next time", ticked as in Firefox's reader; the kept ones listed
   with Use and Remove (Undo beside it). The signature lands in the middle of
   what is seen, chosen; pdf.js moves and sizes it; the bar's bin removes what
   is chosen and Undo brings it back. It is saved by the rules every mark
   already follows (never over the original unasked). The kept signatures are
   one file of the app's own, `files/eu/pdf-signatures.json`
   (`PdfSignatures.kt`), in the shape the computer's readers keep
   (`{v:1, signatures, gone}`), deleted whole in Settings › PDFs. No
   permission, no network. Tested in a headless page with made-up PDFs
   (`euview/tests/pdf_sign_test.py`, 53 checks, through `scripts/eu-run`),
   by `PdfSignaturesTest`, and walked once on an emulator in airplane mode
   (drawn, placed, moved, removed and brought back, saved into the file, the
   kept one used again, Back, the kept one deleted in Settings).
2. *Built 2026-12-26.* Computer: where eubrowser is installed, a PDF's bar and
   its More menu offer "Open in eubrowser's reader" (`BrowserReader` in
   `DeskLogic.kt`). The file goes through eubrowser's family door as
   `{"op":"pdf","path":…}` (`EubrowserTabs.sys.mjs` `openOwn`, beside
   `openSaved` and under the same checks: a real PDF by its first bytes, an
   absolute path, at most 512 MB) and opens where it lies as a tab of the
   person's own window; unlike `openSaved` nothing is copied into Downloads,
   since the file is already the person's. With eubrowser not running it is
   started with the file. Offered, never forced; nothing is offered where
   eubrowser is absent, and euview alone keeps poppler and PDFBox. Marks made
   in euview and not yet saved are said, since eubrowser reads the file as it
   is on disk. Tested with the real engine in a home of its own
   (`eubrowser/desktop/tests/own_pdf_test.py`) and by `DeskLogicTest` and
   `ScreensHarnessTest`.
3. *Deferred: the end goal on the computer, a big job.* euview's PDF tab
   becomes a window on eubrowser's engine showing pdf.js's reader (the way
   eutube's desktop window stands on that engine), with euview's tabs, recent
   files, remembered page and save rules carried across by a layer, the family
   look on its bar, and poppler kept for a computer without eubrowser.

A "signature" here is drawn, typed or a picture, placed on the page. It is not
a cryptographic signature. eubooks keeps its own painter: it is for reading,
with highlights kept in the family's own rows; euview is for a document.

Not known yet: marking and signing a PDF in euview have never been seen on a
real phone (signing once on an emulator, with strokes sent by adb, never a
finger); typing a signature and picking a picture of one were tried in the test
page only; form filling on the phone is switched on in the host and never
tried; whether the phone's signatures can be one set with the computer's (it
would go through eusync's family door); "Open in eubrowser's reader" has never
been pressed in a real session.
