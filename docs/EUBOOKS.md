# eubooks (idea, not a priority) — Jim, 2026-11-26

A reader for the person's own e-books. The big question is bringing over a Kindle life:

- Books are never taken from Amazon (infeasible and illegal). The person supplies their own copies of the same books in any
  standard format (EPUB, PDF, MOBI/AZW3 without DRM, TXT…).
- They bring **My Clippings.txt** (the Kindle's own export of highlights, notes and bookmarks; also obtainable from the
  device's documents folder). Everything goes through one pipeline.
- **Matching books:** fuzzy matching of Kindle titles/authors in My Clippings against the eubooks library (normalised
  titles, author variants, series and edition noise), with the person confirming uncertain pairs.
- **Placing highlights:** each clipping's text is searched in the matched book (fuzzy, tolerant of typographic and OCR
  differences); Kindle locations and the clippings' ORDER narrow the search window (clippings of one book come in reading
  order, so each found one bounds the next). Notes attach to their highlight; a bookmark becomes a position.
- What could not be placed is kept and shown as such, never dropped.
- Raw rows per highlight/note (family rule), eumeter-readable through the seam if the person wants reading in their record.

Steps 1–4 are built in a first form (the Kindle import's core; EPUB; the reader on phone and desktop with the curl; highlights and notes): see "What is built" at the end of the plan. The Kindle import's screens and its automation ("Bring your Kindle": the door that stays ready, the fewest steps per Kindle app) are in "Bring your Kindle (2026-11-28)".

## The plan (Claude's proposal 2026-11-27, Jim's answers the same day)

Jim, 2026-11-27: phone and desktop both. Our own vs an open-source base is a research question; open to our own
(not the most complex app in the family), a light open-source base might kickstart it. The **page flip** is taken
highly seriously: the default, an elegant analogy to real books, pulled with the finger until release (not a canned
animation that either plays or doesn't); switchable off, continuous scroll available. Easy highlighting and notes are
of high value.

Jim, 2026-11-27, on the proposal — **decided**:
- **Who we bring over:** people who read in the Kindle **phone and desktop apps** first; a Kindle e-reader too, but
  it is not the primary case.
- **The curl is the default.** The Kindle apps default to a slide and offer a curl as well; the curl is the one
  meant. eubooks: Curl (default), Slide, None, and continuous scroll.
- **Highlights at once**, the colour changeable right after — the way the Kindle phone and desktop apps work.
- **Books live in eubooks' own library folder**, reachable through eufiles and carried by eusync.
- The rest of the proposal below stands.

### 1. The deciding fact: the page turn wants pages we draw ourselves

A finger-following curl needs the current page and the next one as **pictures** it can bend, every frame.

- In a WebView reader (foliate-js, Readium, epub.js) the page is not ours: it has to be snapshotted out of the
  WebView first. Readest (foliate-js, AGPL) did exactly that when it added its curl in July 2026: PixelCopy capture of
  the WebView on Android, a WebGL mesh over the snapshot, and follow-up fixes ("make the Android page curl start
  instantly", "right the upside-down page curl on iOS"). It works, at the cost of a capture step between the finger and
  the paper.
- The desktop has **no WebView** in Compose. foliate-js there means bundling Chromium (JCEF, ~100+ MB) — which is
  why euview-desktop has no foliate today.
- If the book is laid out by our own Compose code, every page is a composable. Compose 1.7 (the repo's version, on
  phone and Skia desktop alike) can record any composable into a `GraphicsLayer` and hand back a bitmap; the curl
  bends that. Same code on both platforms, no capture hacks, and text selection / highlights are ordinary Compose
  text — the same on both.

So: **our own reading engine in Compose, shared phone + desktop** (the euweather/eutime pattern: `eubooks/` with
`core/` and `shared/` compiled as source by `eubooks-desktop/`), **borrowing the pieces that exist** rather than
forking an app.

### 2. What exists, and what to take from each

| Project | Licence | What it is | Take? |
|---|---|---|---|
| **oleksandrbalan/pagecurl** | Apache-2.0 | Page curl for Jetpack Compose, 458★; `PageCurl(count){…}`, configurable shadow, back page, interaction zones | **Yes, vendored as source.** |
| **Zeyad-37/pagecurl-cmp** (fork) | MIT (README) / Apache upstream | Same curl moved to Compose Multiplatform: gesture, state and curl geometry in common code; only the edge shadow is per platform (Android `setShadowLayer`, iOS a Skia blur). Follows a drag from either edge; 60 fps on device | **The useful shape**: desktop is Skia like iOS, so the iOS shadow is the desktop shadow. Fork targets Kotlin far newer than ours → vendor the source, don't depend. |
| **KReader** (Hysm25) | MIT | KMP reader, Android + JVM desktop. Desktop: Jsoup XHTML/CSS → typed block AST → Compose, "zero browser engine". Highlights anchored as **W3C TextQuoteSelector** (exact/prefix/suffix, NFC) in a JSON file | **Read it, borrow ideas**: exactly our architecture and anchor model. Tiny and young (0★, 79 commits): not a base to depend on. |
| **KitePDF** (yuroyami) | Apache-2.0 | Pure-Kotlin engine: PDF, EPUB 2/3, CBZ, FB2/MOBI/AZW3 via its EPUB path, Compose renderer, no WebView, JVM desktop supported | Closest to a ready engine, but needs Kotlin 2.4 + Compose MP 1.13-**alpha**; we are on 2.0.21 / 1.7.3. **Not now**; revisit when the family moves Kotlin. |
| **Episteme** | AGPL-3.0 | Mature KMP reader (1.4k★), Android + Linux/Windows; PDF (PDFium), EPUB, MOBI/AZW3 (libmobi), FB2, DOCX… | A whole app: forking it means reskinning and tracking its UI forever (euview's rule: embed libraries, don't fork apps). Worth studying; no curl listed. |
| **Readest** | AGPL-3.0 | Tauri + foliate-js, all platforms, slide + WebGL curl since 2026-07 | Proof that users ask for this exact thing (its issue #555: "I'm a huge fan of the page-turning animation on Kindle"). Web stack: not ours. |
| **foliate-js** | MIT | Already in euview (phone) for EPUB/MOBI/AZW3/FB2/CBZ | Its **`mobi.js`** (MOBI/KF8 decoding, plain JS) is the thing to port to Kotlin for MOBI/AZW3. euview stays the "open anything" fallback. |
| **Jsoup** | MIT | HTML parser, JVM + Android | Yes, for chapter XHTML. ui-core already has `ZipBytes` and `MiniXml` for the container and OPF. |
| Book's Story | GPL-3.0 | Compose Android reader | Android only, no contributions accepted, nothing for desktop. |

### 3. The page turn, specified

The Kindle phone and desktop apps default to a slide and offer a curl; Apple Books has Curl / Slide / None
(since iOS 16.4). eubooks makes the curl the default (Jim, 2026-11-27) → One engine, three looks:

- **The engine** is a single number, how far the page is turned (0…1), plus where the finger holds it. The finger
  drives it directly — hold it halfway, go back, let go. On release: velocity and position decide turn or fall back,
  finished with a spring (never a fixed-duration tween), so a flick turns, a slow drag past the middle turns, a slow
  drag back returns.
- **Looks** read that number: **Curl** (the default: the corner follows the finger — grab high and the page lifts
  from the top, grab low from the bottom; the turned-over back shows the page faintly mirrored, as thin paper does; a
  soft shadow on the page beneath), **Slide** (Kindle-app-like), **None**. Plus **continuous scroll** as a separate
  layout, not a look.
- **Same paper for every way of turning:** taps on the edge zones, volume keys (phone), arrows / space / PgDn and the
  mouse wheel (desktop), and a mouse drag on the desktop all run the same turn, just animated by the spring instead of
  the hand. Fast repeated taps queue and skip ahead without dropped turns.
- **Two-page spread** on the desktop and landscape tablets: the turn hinges at the spine.
- **Never late:** the neighbour pages are laid out and recorded ahead, so the first frame of a drag already has both
  pages. Dark by default (family rule); the curl's shading works on the dark page too (Kindle's animation is
  off in dark mode — ours must not be).

### 4. Highlights and notes

As the Kindle phone and desktop apps do it (Jim, 2026-11-27), so a Kindle reader's hands already know it:

- **Press and drag = highlighted on release**, in the last colour used; no menu step first. A small bar appears by
  it with the **colours first** (change it right there), then Note · Copy · Share · Remove. Handles to extend or trim.
  An undo chip, as the family does.
- **Tap a highlight** → the same bar. **Note** opens a field under the text; a highlight with a note carries a small
  mark in the margin; tapping the mark shows the note in place.
- **Desktop:** select with the mouse → highlight; right-click for the bar; keys for colour and note.
- **One list** per book and across the library: every highlight and note, by colour, in reading order, each one
  jumps back to its page. Export to Markdown.
- **The book file is never written to.** Highlights live in eubooks' own store; "a copy with highlights" (or
  KOReader/Calibre annotations) is an export, asked for.

**The anchor** (one model for highlights made in eubooks AND imported from Kindle — that is what makes the pipeline
"one pipeline"): quote + a few words before and after (W3C TextQuoteSelector, NFC-normalised), plus our own position
(spine item + character offset in that chapter's text) for speed, plus an EPUB CFI written for export. Opening a book
re-resolves by the position first, by the quote when the position no longer fits (a replaced edition), and shows
the ones that cannot be found — never dropped. Raw rows, one per highlight / note / bookmark (family rule), readable
by eumeter through the seam.

### 5. The Kindle import, made concrete

Kept as written above, plus what the research adds:

- **The apps first.** The person reads in the Kindle **phone and desktop apps** (Jim, 2026-11-27), so the main
  source is the apps' **Export notebook** (from the book's notebook: Share › Export notebook), one book at a time.
  It carries each highlight's text, **its colour**, page/location and the note under it; the colour is kept.
  It is capped by the publisher's export limit (typically 10–20% of the book: past it, highlights come back cut
  short) → a cut-short quote is matched by its **start**, and its end found in the book at the next sentence
  boundary, or shown to the person to set. This is the import's hardest edge, and the common one.
- **A Kindle e-reader too, second.** Its `My Clippings.txt` has no export limit, but holds only highlights made on
  that e-reader (app highlights are not written to it). Same pipeline; where both sources hold the same highlight,
  the uncut one wins and the app export's colour is kept.
- **My Clippings is an append-only log.** Extending a highlight or adding a note writes a new entry; the old
  one stays; deleted highlights stay. Rule: on the same book, overlapping highlights collapse to the newest; a note
  attaches to the highlight whose location range ends at the note's location. Deletions cannot be known — every
  imported highlight can be removed in eubooks.
- **Localised.** The file name and labels follow the Kindle's language ("Mis recortes.txt"; a German Kindle writes
  German). Parse by **structure** (title line, metadata line, blank, text, `==========`), not by English words; a
  small per-language table only for highlight / note / bookmark. Byte-order mark at the start; titles that contain
  brackets ("Title (Series) (Author)"): the author is the last bracket.
- **Locations** are Kindle-internal; used only as the fraction through the book (location / last location) to choose
  where to search first, then the clippings' order narrows the window (as written above).
- Every step shows its work: matched pairs with their confidence for the person to confirm, placed highlights,
  and an "Unplaced" list with the reason.

The parser, matcher and placer are plain Kotlin in `core/`, testable on the JVM with sample clippings files in each
language — the natural **first** thing to build, since nothing else depends on it and it settles the anchor model.

### 5½. Where books live (Jim, 2026-11-27)

**eubooks' own library folder.** eubooks is the one that writes it; the person's book files go in as they are
(never altered — highlights live beside them, §4).

- **Desktop:** a visible folder (proposed `~/Documents/eubooks/`), so eufiles and any file manager simply open it.
  Books dropped in from outside are picked up.
- **Phone:** the library in eubooks' own storage, shown to eufiles (and to Android's own Files picker) through a
  **documents provider** — eubooks needs no storage permission and stays the one writer, and the library still
  shows as a folder anywhere a file can be chosen; files added there through eufiles land in the library. (No
  family app does this yet; it is the standard Android way and would serve the others' folders too.)
- **eusync carries it** as `eusuite/eubooks/` (docs/EUSUITE.md): the books as write-once files named by their
  content hash (the same book on two devices is one file; nothing to conflict), and highlights, notes, bookmarks and
  the reading place as one append-only journal per device, like every carry file. A book read on the phone opens on
  the desktop with the same highlights, **at this device's own place**; when another device's place is a
  different one, it is shown plainly ("Phone: p. 214" — Go there · Stay) and the person chooses; never a jump,
  never a guess at which is "further" (Jim, 2026-11-27).
  Through the carrier, never forced (family rule).

**Built 2026-12-20** (Jim: "of course want my books across devices!"). One switch, "Keep your books on all your devices",
asked once on the shelf where eusync is, and in Settings › Your devices; on each device. What stands in the carry folder
(core `BookCarry`): each device's notes and places in parts of 400 KB; `books/<device>.jsonl`, a row for every book added or
taken away; and the books, LENT to eusync in pieces straight out of the library's own files (eu-common `CarryLent`), so no
book is kept twice. eusync takes them in a pass of its own (`BooksPass`, docs/EUSUITE.md §2.8): the lines first, the books
after, three minutes at a time. A book that came is put together, checked against its hash and only then put in the library.

- **Removed in eubooks = removed on all devices** (the question says so); highlights and places stay.
- **A file deleted in a file manager, or lost, comes back.** Only eubooks' own Remove takes a book away elsewhere.
- A file still being copied in is not sent: it must have stood unchanged for eight seconds.
- Whatever has not come yet is named in Settings with how much of it is here, and "Not wanted" takes it off.
- The phone's **documents provider** above is not built.

### 6. Formats, in order

**Built 2026-12-20** (Jim: "eubooks needs to take pdfs and mobis and awzs i was very specific ALLL file types"): EPUB, PDF,
MOBI / AZW / AZW3 / PRC, FB2 (zipped too), DOCX, ODT, RTF, TXT, Markdown, HTML, CBZ. A file is known by what is in it, not by
its name (`BookFiles`). EPUB is read as it is; everything else is written once as an EPUB of our own in eubooks' data
(`read/<hash>.epub`, made again whenever missing or when `EpubWriter.MADE` rises), so one reader, one search and one kind of
highlight serve them all. The person's file is never changed.

- **PDF** (`PdfBook`; letters through PDFBox on the computer, its Android port on the phone): running heads and page numbers
  taken off, lines joined to paragraphs, hyphens closed, columns read in order, headings found by their type and by the PDF's own
  outline, footnotes linked, pictures kept, the first page as the cover, every printed page remembered ("p. 12 · 34%").
  "Aa" › **The PDF's own pages** shows it as printed, at the same place. A **scan** has no words: its pages are shown themselves,
  edge to edge, as a comic's are; held, or with the glass at the top, a page is seen large. No text recognition.
- **Highlights in a PDF** are looked for by their words (`Refind`): phone and computer read a PDF with two libraries, and a letter
  more or less moves everything after it.
- **A whole folder at once** (2026-12-21, Jim: "full import any file type"): "Add a folder of books" (the empty shelf, and
  the gear) takes every book in a folder and the folders inside it (eight deep, up to 20,000 files), of every kind above,
  known by what is in it; the rest is left alone. `Books.kt` `addFolder`.
- **Not opened, and said why:** Topaz, CBR, DjVu, LIT, CHM, and any book with a lock. No lock is ever touched. (KFX, CB7, CBT and
  old .doc are read since 2026-12-21: below.)
- **Known limits:** tables in a PDF become lines of text; formulas are read as letters; a two-line footnote under two columns
  may leave its last words in the text. On the phone, seen on an emulator (2026-12-20): PDFs and a Word file made ready, a PDF read as a book, "Aa" with the switch. Not seen there: a PDF's own pages and a scan opened, and no real phone.

#### KFX, and the comic and old formats (2026-12-21, Jim: "ready for full import any file type import from kindle")

**KFX** (`eubooks-core` `Ion.kt`, `Kfx.kt`; `.kfx`, `.azw8`, a `.azw` that is KFX inside, `.kfx-zip`). It is what Kindle for PC
and the newer e-readers download, so the commonest file in a Kindle move. Without a lock it is read into our own EPUB like
every other kind: the words by section, headings, bold / slanted / centred, pictures, the cover, links inside the book and
out of it, the contents, the printed pages, the book's names, and **where each Kindle location begins**.

- **A book in several files.** Kindle for PC keeps one book as `X.azw` + `X.azw.res` (pictures) + `X.azw.md` (names); an
  e-reader as `X.kfx` + a folder `X.sdr/`. "Add a folder of books" (and several files chosen or dropped together, and a zip of
  them through the Kindle door) puts them into the library as ONE file, `X.kfx-zip` (`KindleParts`: stored, not pressed, so
  the same files make the same bytes and the same id on every device). A side file is never a book by itself and says so.
  The book's own file chosen alone still opens: all its words, named by its file, pictures said to be missing. On the phone
  the system's chooser gives one file at a time unless several are ticked; the folder way takes them all.
- **Locations.** The book says where each Kindle location begins (`$550`); those places are written into our EPUB (a hidden
  list `kindle-locations` in its navigation page, `Epub.locations`), and `Placer` uses them as its calibration when the
  highlights found by their words agree with them (four in five within 1,500 letters; another edition's clippings disagree and
  are placed by words alone, as before). So a highlight whose words stand twice goes to the right one, and a bookmark or a
  loose note lands inside its location. Up to 2,000 marks a book; between two marks the place is read off the line between them.
- **Locked books.** A file that begins as Amazon's locked container (`DRMION`), a container or a piece whose lock field is
  set: nothing more is read, and the person is told (the same words for a locked MOBI / AZW): *"This book is locked to the
  shop's own apps (DRM). eubooks opens no locks and takes none off, ever. What you can do: add a copy of the same book that
  has no lock (one sold without, from the publisher or another shop) and your Kindle highlights go into it; or bring the
  highlights alone, and they are kept with their words, unplaced."* A locked file is not kept in the library. **No lock is
  removed, now or later.** Most books bought from Amazon are locked, so most of a Kindle download folder will say this; the
  move for those is the highlights (Bring your Kindle) plus a copy without a lock.
- **What it was written from, and the licence.** Amazon publishes no description of KFX. `Ion.kt` follows the public Ion
  specification (amazon-ion.github.io/ion-docs, "Binary Encoding"). The container (the `CONT` header, the index of 24-byte
  lines, the `ENTY` pieces, the file's own names after Amazon's `YJ_symbols`) and what each numbered piece means follow public
  accounts: MobileRead's threads on KFX, and two programs' sources READ to learn the layout, not copied: the Calibre "KFX
  Input" plugin (jhowell, GPL v3) from memory of its layout, and the Rust crate `boko` (docs.rs), whose table of names
  confirmed the numbers used here (for one, that `$439` is not "hidden" as first assumed). This repo is GPL v3 (`LICENSE`), so
  reading a GPL v3 tool is no conflict; the code here is our own. The reader takes no library: it is some 500 lines.
- **Honest limits.** *No real KFX file was at hand*: none may be fetched, and Jim's own are never read. The reader is
  proven on files written by our own test writer (`KfxFiles.kt`, written from the same descriptions and not with the reader's
  code), so a real file may be made in a way it doesn't know. It then says exactly that: *"This Kindle KFX file could not be
  read (why). eubooks reads KFX from public descriptions of it and was proven only on files made for its own tests, so a real
  one can be made in a way it doesn't know yet. The file stays in your library, nothing is lost, and it is tried again when
  eubooks learns more. The same book as AZW3, MOBI or EPUB opens now."* The file stays on the shelf ("Can't be opened", the
  reason on a tap; `BookException.keep`) and is read again whenever `EpubWriter.MADE` rises. The reason in brackets names
  what was found in it (how many sections, stories, texts, pieces), which is what we need to see to fix it.
  Known not to be read: pages kept as JPEG XR or as PDF pages (print replica, many comics and textbooks: said so, kept);
  tables come out cell after cell; fonts inside the book, drop caps, footnote pop-ups and page layouts are not carried; a
  container of a version above 2 or with packed pieces is said to be unknown.
  **To try with one real file (for Jim):** in Kindle for PC's folder `My Kindle Content`, each book is a folder
  `B0…_EBOK` holding `B0…_EBOK.azw` (the book), `.azw.res`, `.azw.md` and often `.voucher`. Add that whole folder with "Add a
  folder of books". If eubooks says it is locked, it is; if it says it could not be read, the words in brackets are what to
  send back.
- **Tests** (`KfxTest`, 9; `KindleFilesSceneTest` on the desktop's real screens): one file and three files give the same
  book; a zip of them; the side file alone; five ways of being locked; version and packing unknown; 2,350 cut-off and
  scrambled files; sizes that lie (a piece longer than the file, a header 4 GB long), Ion that lies (a list 2^60 long,
  20,000 lists inside one another, four million values), pieces that hold themselves or nest 3,000 deep, 100,000 locations
  that point nowhere, one large piece listed 2,000 times (stopped by how much is read in all: 768 MB), all ending in a plain
  sentence within seconds; highlights with the same words twice placed by location; Ion checked byte by byte against its
  specification.

**The comics and the old formats, each judged:**

- **CB7** (7z) and **CBT** (tar): read (`PlainBooks.cb7`, `cbt`), pictures in their order, ComicInfo.xml, as CBZ. Unpacked by
  Apache Commons Compress 1.21 (Apache-2.0; the last version that brings no further libraries) and XZ for Java (public
  domain), both pure Java, on the phone too; memory for unpacking is capped at 192 MB, a password is said to be one.
- **CBR** (RAR): **not built, and why.** There is no pure-Java RAR reader with a licence that fits: junrar is under the
  unRAR licence, which forbids uses GPL v3 must allow (Debian keeps it in non-free), and it does not read RAR 5, which most
  CBR files of the last ten years are. Writing our own from the unRAR source is what that licence forbids. The message says
  what to do (unpack, zip as .cbz). A "cbr" that is really a zip (common) opens already, since a file is known by what is in it.
- **.doc** (Word 97 to 2003, and plain Word 6 / 95): read as text (`OldWord.kt`, from Microsoft's published [MS-CFB] and
  [MS-DOC]): the main text's paragraphs, fields shown as their result, chapters found as in a text file. No bold, pictures,
  footnote texts or headers: an old Word file's looks lie in tables this does not read. Proven on a file written by hand in
  the test, not on a real one. A password is said to be one. **.docx, .rtf, .odt, .html** were already read (2026-12-20).
- **CHM**: not built. It needs an LZX unpacker and the ITSF/ITSP directory, some 600 lines for a format that was Windows
  help and whose books nearly all exist as EPUB or PDF. Not worth it now; the message stays.
- **LIT**: not built. Dead since 2012; even an "unlocked" LIT is scrambled with a key kept in the file (DES), so reading
  one means undoing a protection, which is not something eubooks does.
- **DjVu**: not built. It needs two decoders of its own (IW44 wavelets, JB2) that exist only as native code or as an
  unmaintained Java port under GPL v2; done badly it shows nothing. Saved as PDF it opens, and the message says so.

**The reader for these kinds** (checked 2026-12-21): every kind becomes our own EPUB, so contents, search in the book and
across the library, the slider and percent, printed pages where the book has them (KFX: the page list), the curl, highlights,
notes and bookmarks are the same code as for an EPUB; `KindleFilesSceneTest` adds a Kindle folder through `Store.addFolder`,
reads the shelf, brings a My Clippings highlight and opens the reader at it, off screen. eusync carries the library's files
whatever their kind (`Store.settle` hands `BookCarry` every file `BookFiles.named`, so `.kfx`, `.kfx-zip`, `.cb7`, `.cbt`,
`.doc` go with the rest, a KFX that can't be read yet included). **Not tried:** any of this on a real phone or in a real
window, between two real devices, or on a real KFX, CB7 from a comic shop, or .doc from Word.

The plan as it was:

1. **EPUB** (reflowable; the bulk of DRM-free books). Fixed-layout EPUB and **CBZ** as page images.
2. **MOBI / AZW3** without DRM: port foliate-js `mobi.js` (MIT) → the same block model.
3. **TXT**, **FB2** (simple XML → block model).
4. **PDF**: fixed pages, drawn by what euview already uses (pdf.js on the phone; poppler on the desktop), curl over
   the page bitmaps; highlights from the text layer — later, it is its own job.

What our own engine will not do as well as a browser: elaborate CSS (floats, complex tables, multi-column). Most
books use little of it. The honest fallback is a "Open in euview" for a book that lays out badly — and the
person's file is never touched.

### 7. Order of work (proposal)

1. `core/`: Kindle import (parse, dedupe, match, place) + the anchor model, with tests.
2. EPUB → block model → Compose pagination; library folder; reading place; Slide / None / scroll.
3. The curl, vendored and moved to common code with a desktop shadow; tuned on the phone first.
4. Highlights, notes, the list, export; the seam rows for eumeter.
5. Kindle import screens (confirm pairs, unplaced list); the library's documents provider and eusync carry.
   Then MOBI/AZW3, TXT/FB2, PDF.

The mark is Jim's choice from candidate sheets, as for every app; nothing drawn until then.

### What is built (2026-11-27)

**Step 1: `eubooks-core`** (plain Kotlin, JVM tests; the phone and desktop apps will both use it):

- `Fold` — text folded for comparison (quotes, dashes, ellipses, ligatures, soft hyphens, accents, case,
  spaces), with the way back to the original characters.
- `Anchor` + `Annotation` — the anchor of §4 and the raw rows: one JSON line each, last row of a uid wins, a
  tombstone removes; imported rows get ids from where they start and how their words begin, so importing the
  same files again, or the same highlight from both Kindle sources, makes no second row.
- `KindleNotebook` (the apps' Export notebook, read tolerantly: the real files have broken HTML) and
  `MyClippings` (read by structure; kind and page / location words in 15 languages; abbreviated ranges
  "180-81"; byte-order mark, Windows line ends; the author is the last bracket of the title line).
- `KindleImport` — one book from several files; an extended or trimmed highlight collapses to its newest
  version, two highlights side by side stay two; both sources' copy of a highlight become one (the
  e-reader's uncut words, the app's colour); notes go onto their highlight.
- `BookMatch` — Kindle book → library book, through edition noise, articles, "&", "Austen, Jane" ↔ "Jane
  Austen"; sure only with a clear margin, otherwise the person confirms.
- `Placer` — placing in the person's copy. **One correction to the plan above:** clippings of one book are
  NOT reliably in reading order (My Clippings is in the order they were made, and rereading breaks it), so
  instead of each clipping bounding the next, the highlights found exactly once **calibrate** the book
  (Kindle location ↔ place, keeping only those that rise together) and the rest are searched where that
  calibration expects them: exact nearest first, then a tolerant match around seed words. A quote ending in
  an ellipsis has its end set at its sentence's end and is marked to check. Bookmarks and loose notes become
  positions. Unfound ones stay, with their words.
- Tests: 15, all passing, incl. a book-sized one (665,000 characters, 300 highlights, a third reworded as
  another edition would): all placed, 1.3 s.

**Steps 2–4, first form (2026-11-27, later):**

- `eubooks-core` `Epub` + `Content`: EPUB 2/3 by the book's own structure (container → package → spine; contents
  from the EPUB 3 navigation page, else the NCX; cover). Each chapter → paragraphs with styled ranges, pictures
  (an `<svg><image>` cover too), rules; ids kept at their words, so links and the contents land right. Each
  chapter's plain text is the very text highlights point into and the Kindle placer searches. Jsoup (MIT) reads
  the XHTML; nothing is run or fetched. Checked on the four real EPUBs in Jim's Downloads (read-only; up to
  1.1 M characters each, all chapters, contents, covers and pictures found, < 350 ms).
- `eubooks/` (phone) and `eubooks-desktop/`, one set of screens (`eubooks/…/shared/`, compiled by both):
  - **Layout** (`Layout.kt`): each paragraph measured once at the page's width, its lines filling pages; a
    heading never ends a page alone; pictures fitted to the page. Serif, justified, 1.5 line height.
  - **The page turn** (`Turn.kt`): the finger holds the page's corner (top, bottom, or the edge between,
    depending on where it took hold); the fold is the line halfway between where the corner was and where it
    is; the page beneath shows in what the fold uncovers, darker under the fold; the turned-over part shows
    the back of the page with its words faintly mirrored, shaded light along the fold to darker at its edge;
    the page can't tear from the spine. Released, a spring finishes the turn or lays the page back, by speed
    and how far. Taps at the edges, arrows / Page keys / space and the mouse wheel turn with the same curl,
    animated; a turn still running finishes at once when the next comes (none dropped). **Curl** (default),
    **Slide**, **None**, and **Scroll** (the same lines in one continuous column). Written for eubooks rather
    than vendoring pagecurl: the pages are our own vector drawing, so the curl bends them directly (no
    picture of the page is taken); the model is the same straight-fold one.
  - **Highlights** (`Reader.kt`): press and hold, drag → highlighted on release in the last colour; the bar
    then shows the four colours first, then Note · Copy · Remove; a tap on a highlight brings the bar back.
    With a mouse, a press on the words selects at once (near the page's edges it turns the page). Rows in
    `notes/<device>.jsonl` (core `Annotation`, the same rows the Kindle import writes).
  - **Reading**: contents, highlights and notes list (unplaced / to-check ones marked), text size, turn, theme;
    a slider through the book; links inside the book jump, outside ones go to the person's own browser.
  - **Places**: kept per device in `places/<device>.jsonl`; another device's different place shown plainly
    ("Phone: 37%" — Go there · Stay).
  - **Library**: covers, titles, authors, how far read; "Add books" copies chosen EPUBs in (the same book twice
    is noticed). Desktop: `~/Documents/eubooks/`; phone: eubooks' own storage.
  - Family: `EuApps.EUBOOKS` (tagline **"know thy library"**, Jim 2026-11-27), the seam's `<queries>`,
    tones bound on both platforms, the desktop's family socket (a second start brings the window forward).
  - Phone APK builds (`:eubooks:assembleDebug`, 10 MB, no permission but the seam's).
  - **Mark: B3a** (Jim, 2026-11-27; `eubooks/art/mark-candidates-2.png`): the cover opening on the left,
    solid; the first page on the right with its text as fine dots in ragged lines. The phone's launcher
    vector is it, sized to the family standard (`scripts/family_icons.py phone --write eubooks`); every
    desktop size is drawn from that vector (`lay eubooks`; up to 1024 px and an SVG in `eubooks/art/out/`),
    checked at 1024 px for edge artifacts (none). Its curves are written as fine segments (96 per curve).
  - Desktop package: `:eubooks-desktop:packageDeb` (the family's menu-entry fixes, memory 512 MB), and
    eubooks is in `install-desktop.sh` and `install-phone.sh`.
- Tests: core 20 (+1 that reads real books only when given a folder); `ReaderSceneTest` draws the real screens
  off screen with a real EPUB and real pointer events — library, page, curl held halfway, the turn, a
  highlight, the bars, settings, the list — and checks the highlight and place rows were written.

**Not yet:** never run on a phone or in a real window (only drawn off screen); the phone's documents provider (the library shown in eufiles) and eusync's carry; "Open with" an EPUB from
another app (an EPUB shared or opened *is* taken in, through the Kindle door below); MOBI/AZW3, TXT/FB2, PDF; two-page spreads; selecting across a page turn. Not yet installed
on Jim's phone or computer. **A real Export notebook and My
Clippings.txt from Jim would be the best next test of the import** (only made-up samples were used).

### Settings, finding and getting about (2026-12-20, Jim: "eubooks settings and navigation etc lacking badly")

- **The library** leads with the book being read, then the shelf by what was read last or added last (never by name).
  Add, Search (titles and everything highlighted) and the gear stand at the top; a book's menu has Remove….
- **Settings** (`shared/Settings.kt`): size, serifs or not, line spacing, margins, even or ragged edges, page turn, order
  of the shelf. The reader's **Aa** shows the same rows.
- **The reader**: Find (Ctrl+F; `core/BookFind.kt`, accents and capitals folded), bookmarks, a slider along the foot.
  After a jump a chip "Back to N%" and Back both return to the page left.
- The phone's lower edges are claimed for the page curl (`Host.pageEdges`), so a corner can be pulled.


### Bring your Kindle (2026-11-28)

Jim, 2026-11-28: "automate the process where we can. ideally users can link their kindle, and then eubooks
gives them instructions for all the stuff it cant do automatically such that the user just follows the fewest
possible steps needed for eubooks to do the rest. remember most users to transfer are coming from kindle APPS,
not kindle devices or other services, but kindle apps especially mobile."

**"Link your Kindle" cannot be a real link, and the flow says so plainly.** Amazon has no public, sanctioned
interface through which another app may read a person's Kindle highlights or library (no API, no OAuth; the
Kindle "Login with Amazon" scopes are profile/shipping only). The services that "sync Kindle" (Readwise,
Glasp, the Obsidian plugin, the many browser extensions) read `read.amazon.com/notebook` with the person's
signed-in session — the scraping of logged-in pages we do not do (and no automated request to Amazon ever
leaves eubooks; eubooks has no internet at all). The books themselves are DRM-locked to Amazon's apps and
are never touched. So the "link" is **a receiving door that stays ready**: the person's own Kindle app hands
eubooks its own export, and everything after that is eubooks' work.

#### What each Kindle can hand over (researched from documentation and widely reported behaviour; ✱ = to check by hand)

| Where they read | What it can export | How it leaves the app | Per-book cap? | Fields |
|---|---|---|---|---|
| **Kindle app, Android** (most people) | **Export notebook** (one book): HTML, citation style None / APA / Chicago / MLA | Book → tap page → notebook icon → Share/Export → *Export notebook* → style → the **Android share sheet** ✱ (some versions/locales are reported to go by email ✱) | **Yes**: the publisher's export limit (typically ~10–20 % of the book; past it highlights come out cut short or are missing — Readwise docs) | title, author(s), section headings, per entry: kind, **colour**, page (when the book has real page numbers), location, the words; a note follows its highlight as its own entry |
| **Kindle app, iPhone/iPad** | the same Export notebook | the same path → the iOS share sheet / a mail draft ✱ | yes, the same | the same |
| **Kindle for PC / Mac** | the same Export notebook ("Export notes" at the top of the notebook panel ✱) | saved as an HTML file and opened in the browser ✱ (on Windows reportedly under Documents\My Kindle Content ✱) | yes, the same | the same |
| **Kindle in a browser** (Cloud Reader; `read.amazon.com/notebook`) | **nothing** — the notebook page lists every Kindle-store book with highlights, one book at a time, with no export button | only what the person does in their own browser: *Save page as… (HTML only)*, or select-all + copy | yes (the page shows "clipping limit" ✱) | title, author, per entry: colour, location (with thousands commas) or page, words, note |
| **Kindle e-reader** | **My Clippings.txt** (all books, all highlights/notes/bookmarks made on *that device*) | USB cable: the Kindle mounts as a drive (older) or by MTP (2021+ models ✱); `documents/My Clippings.txt` (localised names, e.g. "Mis recortes.txt") | **no** cap | title + author line, kind, page, location range, date (localised), words; an append-only log (edits and deletions leave old entries) |
| Kindle e-reader, per book | **Export Notes**: Amazon emails links to a **PDF and a CSV** ✱ | from the book's notes on the device | yes | CSV: banner (title, "by" author, preview link), then *Annotation Type* (with colour), *Location*, *Starred?*, *Annotation* ✱ |
| Personal documents (Send to Kindle) | My Clippings has them; the apps' Export notebook is reported unavailable for them ✱ | | | |
| Highlights made in the apps | are **not** in any e-reader's My Clippings | | | |
| The person's Kindle **library list** | no export in any app ✱; Amazon's "Request your data" may include Kindle files ✱ (takes days; contents unknown to us) | | | |

There is **no bulk export** in any Kindle app: one Export notebook per book is the floor. Only books with
highlights need one; the web notebook's left column is a handy checklist of exactly those.

#### What eubooks now does by itself

Everything after the file reaches it:

- **One door, any shape.** `core/KindleIntake` recognises a file by what it holds, never its name: the app
  notebook (HTML, the real files' broken markup read tolerantly), My Clippings (any language, UTF-8/UTF-16),
  the e-reader's CSV, the web notebook saved as HTML or **pasted as words**, one passage shared from the app's
  selection, an EPUB (straight into the library), a zip (a mail's attachments) opened and read entry by
  entry. Kindle's own book files (AZW/KFX/MOBI) and the export's PDF are named and explained, never opened.
- **Kept as it came** (`kindle/arrived/<hash>.<ext>`, write-once; `kindle/<device>.jsonl` rows: arrived,
  pair, placed). The same file twice is one. Views are worked out from these raw files every time.
- **Put together:** every file's books combined (`KindleImport`): an app export + My Clippings + a CSV of the
  same book are one book; the e-reader's uncut words win, the app's colour is kept; notes go onto their highlight.
- **Matched to the person's own copy** (`BookMatch`): a sure match is taken; a likely one (title alike —
  an author shared by many books is no reason to ask) waits for one tap; none → **waiting**, and placed
  **the moment a matching book comes into the library**, however it comes.
- **Finding the copies:** "Find my copies in a folder" looks through a folder the person chooses (their
  Calibre library, Downloads…), opens the likely EPUBs, and adds the sure matches to the library (their
  files untouched).
- **Placed** (`Placer`) and written as rows. Re-imports are safe: a highlight the person **removed is never
  brought back**; one they recoloured or annotated keeps their colour and note; a better version (uncut words
  arriving after capped ones) replaces the older import. "Not my copy" takes the imported rows out of that
  book again (the person's own highlights there stay), and pairing it back restores them.
- **Desktop looks by itself** while eubooks is open (every 4 s, only new files, each file read once):
  the door folder **`~/Documents/eubooks/From Kindle/`** (anything; EPUBs go to the library), a **connected
  Kindle e-reader**'s `documents/` (mounted drive under /media or /run/media, or GNOME's MTP mount under
  `$XDG_RUNTIME_DIR/gvfs`) when the person said they use one, Kindle for PC's own folder when it runs
  under Wine, and **Downloads only when switched on** (More → "Also look in Downloads"; Kindle notes only,
  never books or anything else). Files dropped on the window go through the same door.
- **Phone:** eubooks is in the **share sheet** (`ReceiveActivity`: SEND / SEND_MULTIPLE of text/*, EPUB,
  zip, octet-stream; VIEW of EPUB/HTML/CSV/TXT, so a mail's attachment opens with it). It opens inside the
  sharing app's task: one sentence says what happened ("Pride and Prejudice: 14 highlights, in your copy:
  13 placed, 1 to check."), and **Next book** returns straight to Kindle. No permission added.

#### The steps a person does (all a person does), as the flow shows them

The flow asks once "Where do you read on Kindle?" (each that applies; phone apps first) and shows only those.

- **Kindle app on Android, eubooks on the same phone** — per book with highlights:
  1. open the book; 2. tap the page, then the notebook icon; 3. Share/Export → *Export notebook* → "None";
  4. choose **eubooks** → *Next book*. About **7 taps per book**, nothing else: matching, placing and keeping
  are eubooks'. (Plus once: add their own EPUBs, or "Find my copies in a folder".)
- **Kindle app on Android/iPhone, eubooks on the computer:** steps 1–3, then move the file over the way they
  usually move files (eubooks recommends nothing) into `From Kindle/` (or drop it on the window).
- **Kindle for PC/Mac:** open book → notebook → Export notes → None → Export; the saved HTML into
  `From Kindle/` (or dropped). Under Wine on this computer: nothing more, it is found by itself.
- **Kindle in a browser:** in their own browser open `read.amazon.com/notebook`, choose a book, then save the
  page into `From Kindle/` — or select all, copy, **Paste** in eubooks (phone too).
- **Kindle e-reader, desktop:** connect it by USB. That is all; reconnect any time for what is new.
  **Phone:** connect by USB-C/adapter → Choose files → Kindle → documents → My Clippings.txt.

#### Built

`eubooks-core`: `KindleIntake` (+ `KindleCsv`, `KindleWebNotebook`, `KindleQuote`), `KindleTransfer` (door,
rows, status, settle), `CopyFinder`; `KindleImport.groups/merge`, `BookMatch.titleSimilarity`,
`Annotation.latest`. Shared screens: `KindleIn` (the work), `KindleScreen` (ways → steps → the door → what
came: to confirm / waiting / in your copy / kept without a copy, each with its highlights listed), the
library's "Bring your Kindle" / "Kindle · N to confirm" and its arrival line; `ArrivedCard`. The steps lead
until something has come; then the list leads and the steps fold to "How to bring more". Phone:
`ReceiveActivity` + manifest door, any-file and folder choosers (`TreeFolder`, no permission). Desktop: the
door folder, the looks, drop on the window, zenity/kdialog choosers.

Tests: `KindleDoorTest` (9) with a **synthesised** sample of every format in
`eubooks-core/src/test/resources/kindle/` (README there: none is a real export) — each format read; keep,
dedupe, wait, place, uncut-replaces-capped, removed-stays-removed, recolour kept, not-my-copy and back,
unsure-asks, copies found; `KindleSceneTest` (desktop, off screen): a notebook shared before the copy waits;
the EPUB put in the door folder is added, matched and placed by itself, and read only once.

**Observed vs compiled:** everything above runs only against synthesised files and throwaway folders. Not
observed: a real Export notebook from today's Android/iOS app, the share sheet path, a real CSV, a saved
notebook page, a real Kindle over MTP, any of it on a phone or in a real window.

#### All books at once (B3, built 2026-12-19, off until switched on)

Jim, 2026-12-19, answering B3: "yes build b3 behind a switch, off by default. include it in the transition guide
as the usage." The one way past one-export-per-book: a **helper the person runs in their own browser, on their own
signed-in notebook page**, that saves every book's highlights in one file. eubooks itself still has no internet,
never contacts Amazon and never runs the helper; it shows it and reads what it saved.

**The switch.** Bring your Kindle › More › **"All books at once from Kindle in a browser"** (phone and desktop;
`Store.kindleAllAtOnce`, settings key `kindleAllAtOnce`, false by default). Off: nothing of it is shown anywhere. On:
the browser way is shown whichever ways were chosen, titled "All your books at once, from Kindle in a browser", with
the helper's steps (`KindleSteps.allAtOnce`):
- desktop: **Open the helper page** (eubooks writes `kindle-helper.html` into its data folder and opens it in the
  person's own browser: the link "eubooks: Kindle notes" to drag to the bookmarks bar, and the same code in a box for
  the console) · open read.amazon.com/notebook signed in · click the bookmark · the file lands in Downloads → into
  `From Kindle/` or dropped on the window; with "Also look in Downloads" on, the step says it is found by itself.
  **Copy the helper** (the bookmarklet) and **Copy it for the console** (the readable script) beside it.
- phone: **Copy the helper** · bookmark any page and paste it as the bookmark's address · on the notebook page type
  the bookmark's name in the address bar and tap it · share the saved file to eubooks (its VIEW/SEND door takes HTML).
  Some phone browsers do not run bookmarklets; the note says to use a computer then.

**The helper** (`eubooks-core/src/main/resources/com/eumeter/eubooks/core/kindle-helper.js`, about 11 KB, readable,
no third-party code; `KindleHelper.script`, `KindleHelper.bookmarklet`, `KindleHelper.page()`):
1. refuses, with one sentence, on any page without the notebook's book list;
2. reads the left column: `.kp-notebook-library-each-book` (its id is the ASIN), `h2.kp-notebook-searchable` (title),
   `p.kp-notebook-searchable` ("By: author");
3. for each book asks the page's own address, as the page does when a book is clicked:
   `GET /notebook?asin=<ASIN>&token=<t>&contentLimitState=<s>` (relative, same origin, the person's own session),
   reads `#kp-notebook-annotations` › `.a-row.a-spacing-base` rows (`#annotationHighlightHeader` /
   `#annotationNoteHeader` "Yellow highlight | Location: 1,234" or "Page: 12", `#kp-annotation-location`,
   `.kp-notebook-highlight-<colour>` › `#highlight`, `#note`), and follows `.kp-notebook-annotations-next-page-start`
   (the next page's token, carried with `.kp-notebook-content-limit-state`) until it is empty;
4. waits one second between requests (never two at once), shows "reading 12 of 87 books: <title>" in a small box
   on the page, with "Stop and save what is read";
5. downloads ONE file, `kindle-notebook-<date>.html`; a book the page refused is named in it ("Not read: …") and in
   the box, and the rest go on.

Amazon's names are all in one table at the top of the script (`PAGE`). They follow the open-source readers of this
page, chiefly the Obsidian Kindle plugin's scraper (hadynz/obsidian-kindle-plugin, `src/scraper/`: the library's
`.kp-notebook-library-each-book` / `kp-notebook-searchable`, the per-book `notebook?asin=…&token=…&contentLimitState=…`
request and its next-page and limit-state inputs, the row ids above), as already used by `KindleWebNotebook` for a
saved page. Never checked against the real page from here (see "To check by hand", 9).

It only reads: it changes nothing on the page or the account (its only addition is its own progress box), sends
nothing anywhere but the page's own read requests, and keeps nothing. Written with block comments and explicit
semicolons only, so it still runs when a browser joins a bookmark into one line; the bookmarklet is the script with
its comments out, on one line, every character outside encodeURIComponent's unreserved set as %XX.

**The file** (ours, versioned): `<meta name="generator" content="eubooks-kindle-notebook 1">`, then per book
`<section class="eubooks-book" data-asin="…">` with `.eubooks-title`, `.eubooks-author`, and per entry
`<div class="eubooks-entry" data-kind="highlight|note" data-colour="…" data-location="1234" data-page="xii">` holding
`.eubooks-where` (words for a person), `.eubooks-words`, `.eubooks-note`. HTML rather than JSON so the person can open
and read it. `KindleIntake` recognises it by that mark before anything else (`Format.WEB_ALL`, "the Kindle notebook
page, every book") and `KindleAllBooks` reads it; a book with no notes, or one not read, brings nothing. Its entries
carry the web notebook's source (`kindle-web`), so the same highlight saved one book at a time and all at once is one.
From there it is the door as before: kept as it came, combined (`KindleImport`), matched, placed, waiting for a copy;
saved again later, nothing doubles and nothing removed comes back.

**Tests.** `kindle_helper_test.py` (`eubooks-core/src/test/browser/`, run through `scripts/eu-run`): the real helper,
started as a bookmarklet, in a headless Chrome with a throwaway profile against a **stand-in notebook page** on
127.0.0.1 (every other host name made to fail; Chrome's background requests off): 5 books, one of 25 highlights over
3 pages, a note alone, colours, location vs page (roman too), odd characters, a book with no notes, a book the page
refuses with 500. 18 checks: every book asked in order, tokens and limit state carried, ≥ 1 s between requests (1.00 s
measured), the box counted, the file's every part. Its output is the fixture `all-books-helper.html`. `KindleDoorTest`
(+4): that file read; 400 books × 15 highlights read and put together; beside the app export of the same book (one
book, location 7 from both is one highlight), the same file twice is one, saved again a month later nothing doubles and
a removed highlight stays removed; the bookmarklet decodes to the script's one line. `KindleSceneTest` (+1, desktop,
off screen): off by default, on shows the steps, the helper's file in the door folder brings every book and places
the one with a copy.

**Not observed:** the real read.amazon.com page (markup, the request, its paging, whether a long library loads in
parts as one scrolls), a real bookmark in Chrome, Firefox or a phone browser, the console route, the file on a phone.

#### To check by hand (✱ above)

1. Android Kindle app, current version: the exact menu words and that Export notebook reaches the share sheet
   (and with which MIME type: text/html as a stream, or HTML as text) — then that eubooks appears in it.
2. A real export from the iOS app and from Kindle for PC/Mac (same HTML as Android?).
3. The e-reader's emailed CSV: its real header and banner rows.
4. A saved `read.amazon.com/notebook` page and its copied words (the class/id names above are as open-source
   readers of the page use them).
5. A Kindle from 2021+ over MTP on GNOME: does `documents/My Clippings.txt` show under gvfs?
6. Whether Export notebook is offered for personal documents and for borrowed (Kindle Unlimited / library) books.
7. What the publisher cap does to an export past the limit: cut with "…", or missing entries.
8. What Amazon's "Request your data" zip holds for Kindle (a library list? annotations?).
9. The helper on the real notebook page (it reads only; run it yourself, signed in): every book found (and whether
   a long list on the left loads in parts as you scroll), the per-book request and its paging, colours, pages, notes.

#### Open questions for Jim (Bring your Kindle)

- **A real export from you** (an Android Export notebook of one book, and My Clippings.txt if you have an
  e-reader) would settle most of the ✱ at once.
- Should the desktop **watch Downloads by default** for people who chose a Kindle app? (Now: off until
  switched on, per "nothing forced".)
- ~~Should a web notebook helper exist?~~ Answered 2026-12-19: built behind a switch, off by default ("All books
  at once" above).
- The phone has no folder door (Android won't let an app watch Downloads without a broad storage permission);
  the share sheet is the door. OK?

### Open for Jim

- The desktop library's place: `~/Documents/eubooks/` proposed (taken unless Jim says otherwise).

Sources: [Lifehacker JP: Kindle page turn animation](https://www.lifehacker.jp/article/2609-kindle-page-turn-animation-setting/) ·
[The eBook Reader: Paperwhite animation](https://blog.the-ebook-reader.com/2022/02/14/do-you-like-the-page-turn-animation-on-the-new-kindle-paperwhite/) ·
[MacRumors: Apple Books curl/slide/none](https://www.macrumors.com/2023/02/28/ios-16-4-apple-books-page-turning-animation) ·
[Readest #555](https://github.com/readest/readest/issues/555) ·
[pagecurl](https://github.com/oleksandrbalan/pagecurl) · [pagecurl-cmp](https://github.com/Zeyad-37/pagecurl-cmp) ·
[KReader](https://github.com/Hysm25/KReader) · [KitePDF](https://github.com/yuroyami/KitePDF) ·
[Episteme](https://github.com/Aryan-Raj3112/episteme) · [foliate-kmp](https://github.com/kazimdsaidul/foliate-kmp) ·
[Book's Story](https://github.com/Acclorite/book-story) ·
[kindle-my-clippings-parser (duplicates)](https://github.com/icyflame/kindle-my-clippings-parser/blob/master/README.org) ·
[chokitto (append-only log)](https://github.com/personads/chokitto) · [AKClipper (localised name)](https://github.com/DazEdword/AKClipper) ·
[flaviocopes: where My Clippings comes from](https://flaviocopes.com/apps/tutorials/kindle-my-clippings-mac/) ·
[Readwise: Kindle export limit](https://docs.readwise.io/readwise/docs/importing-highlights/kindle) ·
[obsidian-kindle-plugin (the notebook page's names and requests)](https://github.com/hadynz/obsidian-kindle-plugin)

## The conversation this started from (2026-11-26, pasted by Jim)

How possible is it to export the contents of a kindle library like highlights notes etc?

Very doable. Highlights and notes are easy to get out. The main catch is a per-book cap that publishers set.

Built-in options

Kindle e-reader: Open a book, go to its notes and choose Export Notes. Amazon sends the file to your account email. This works one book at a time. 
web-highlights
Kindle apps (phone, tablet, desktop): Tap the three-dot icon at the top, select My notebook, then press the Share icon and choose Export notebook. You can also pick a citation style. 
techwiser
My Clippings.txt: Plug the Kindle into your computer by USB and copy this file. It is the most complete source of your highlights: it includes your own sideloaded and personal documents, and it is not limited by the publisher export caps. The downside is that it's one long messy text file, though many tools can tidy it up. 
web-highlights
read.amazon.com/notebook: This page shows every Amazon-bought book with its highlights, but there is currently no export feature on the website. 
techwiser

Third-party tools read that notebook page and export everything at once. Examples are Readwise, Glasp, Clippings.io and the Obsidian Kindle plugin, plus many free Chrome extensions. They can export to Markdown, CSV, Notion and similar formats.

The catch: Publishers require Amazon to place a "copyright export limit" on the amount of highlighted text that can be exported from a particular book. This limit varies from book to book but is typically around 10% to 20% of the text. Past that point, exported highlights come out cut off or with ellipses. This only matters if you highlight heavily. Note too that this covers your annotations, not the books themselves. 
readwise

If you tell me where you want them to end up (Notion, Obsidian, a spreadsheet), I can suggest the simplest route.

I will later build my own tool to automate the pipeline. That sounds promising, but I wonder about placing them back into a ebook copy that is unannotated. If one had the highlights and the ebook in some file type, would it be straightforward by your estimation to get everything back onto ones own system ?

Fairly straightforward for most highlights, with a messy last 10–20%. Positions are the hard part, not the text.

Why positions are hard
Kindle "locations" are Kindle's own internal units. They don't map neatly onto another ebook file, and they shift between editions. So the reliable approach is to search for the highlighted text itself in your copy of the book, not to convert locations.

The basic steps

Pull the plain text out of the book's chapter files. An EPUB is just a zip of HTML files, so this part is easy.
Clean up both sides so they compare fairly: curly vs. straight quotes, dashes, ligatures, soft hyphens, extra spaces.
Find each highlight in the text. Use loose ("fuzzy") matching, and use the Kindle location as a rough guide to which part of the book to search.
Write the matches back, either as highlight tags in the book's HTML or as a separate annotation file. Attach each note to the end of its highlight.

Where it gets messy

Cut-off highlights: past the export limit, you only get the start of a highlight, so you know where it begins but not where it ends. My Clippings.txt avoids this.
Short or repeated phrases can match in more than one place. Use the location to pick the right one.
Highlights that cross paragraphs or chapters have to be split across HTML elements.
Different editions (translations, revised text) make matches fail or come out partial.
Footnotes, images and drop caps break up the text in odd ways.

Choosing the output

Highlights written into the book's HTML: easiest, and works in any reader, but they're fixed in place rather than editable.
A reader's own annotation format: more work, but you get real, editable highlights. Options include KOReader's per-book settings file, Calibre's viewer annotations (which use EPUB CFI, the standard way to point at a spot in an EPUB) and Kobo's database. Kindle's own format for sideloaded books is binary and undocumented, so I'd skip it.

One practical snag: books bought on Kindle are DRM-protected. In Germany, getting around DRM is prohibited even for private use (§95a UrhG). So this works cleanly with DRM-free copies: books from DRM-free shops, public-domain editions, or publishers who sell without DRM.

My estimate: a weekend prototype would place most highlights correctly. Most of the ongoing effort would go into the edge cases above.

What do you mean getting around drm?

Explaining how Kindle book encryption works.

DRM (digital rights management) is the copy protection on most ebooks you buy. Kindle books are stored encrypted, and only Amazon's own devices and apps can unlock them.

So when you "own" a Kindle book, you can't just open its file in another reader, a script or an EPUB tool. The file exists, but without Amazon's software it's unreadable scrambled data. To get the plain text your tool would need, you'd have to remove that encryption first. That's what I meant by getting around DRM, often called "stripping" or "cracking" it.

This affects your project in two ways:

Your highlights and notes are fine. Exporting them uses Amazon's own features or the notebook page, so no DRM is involved.
The book itself is the problem. Your matching tool needs a readable copy of the text. Amazon has also made this harder: since early 2025 it no longer offers the "Download & Transfer via USB" option for purchased books.

On the legal side: German copyright law (§95a UrhG) forbids circumventing "effective technical protection measures," and there's no exception for personal backups or private use. Enforcement against individuals is rare, but it's still not permitted. I'm not a lawyer, so take that as the general picture rather than legal advice.

The practical way around this is to pair your Kindle highlights with a legitimate DRM-free copy of the same book. Shops like Kobo and Google Play mark some titles as DRM-free, and some publishers sell DRM-free directly (Tor, many tech publishers). Public-domain classics are available from Project Gutenberg or Standard Ebooks. The edition may differ slightly, which is one more reason to match on the highlighted text rather than on locations.

Cool yes no I'm only thinking to match on ones where I have an independent epub or other ebook format, nothing to do with Amazon's copy once the highlights and notes are exported

Then you're fine. Matching your exported highlights against a DRM-free EPUB you own is just text processing, and Amazon's copy never comes into it.

Some tips for that setup:

Read the book in order: the EPUB's manifest lists the chapter files in reading order. In Python, ebooklib or plain zipfile with lxml will do.
Keep a position map: when you flatten the HTML to text, record where each character came from (which file, which element, which offset). Then a match in the plain text can be turned back into a spot in the HTML or an EPUB CFI.
Use the location as a hint: dividing a highlight's Kindle location by the book's last location gives roughly how far through the book it is. Search a window around that point first, then widen if nothing matches. This mostly solves the problem of short phrases that appear more than once.
Match loosely: rapidfuzz (or difflib as a fallback) handles small differences between editions. Keep the match score so weak matches can be flagged for review rather than placed silently.
Store matches in a neutral format: save each one as JSON with the quote, a few words before and after it, the CFI and the note. The W3C Web Annotation model already has this "quote plus surrounding text" structure. From one file like that you can generate highlighted EPUBs, KOReader or Calibre annotations, or Markdown notes.

Also, since you're building your own pipeline, use My Clippings.txt as a source where you can. Its highlights aren't cut short by the export limit, which removes the hardest edge case.

Perfect Ty.

You're welcome, good luck with the build! If you want help later with the matching code or the annotation format, just ask.