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
  it with the **colours first** (change it right there), then Note · Copy · Remove. Handles to extend or trim.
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
the ones that cannot be found — never dropped. (How, since 2026-12-26: "Nothing written, marked or placed is lost", Which book.) Raw rows, one per highlight / note / bookmark (family rule), readable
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

- **PDF** (`PdfBook`; letters through PDFBox on the computer, its Android port on the phone): made into a book and opened
  as one. See "A PDF is made into a book" below. A **scan** has no words and is handed to the person's PDF reader. No
  text recognition.
- **Highlights in a PDF** are looked for by their words (`Refind`): phone and computer read a PDF with two libraries, and a letter
  more or less moves everything after it.
- **A whole folder at once** (2026-12-21, Jim: "full import any file type"): "Add a folder of books" (the empty shelf, and
  the gear) takes every book in a folder and the folders inside it, however many and however deep, of every kind above,
  known by what is in it; the rest is left alone. `Books.kt` `addFolder`.
- **Not opened, and said why:** Topaz, CBR, DjVu, LIT, CHM, and any book with a lock. No lock is ever touched. (KFX, CB7, CBT and
  old .doc are read since 2026-12-21: below.)
- **Known limits:** below, under "A PDF is made into a book". On the phone, seen on an emulator (2026-12-20): PDFs and a
  Word file made ready, a PDF read as a book. No real phone.

#### A PDF is made into a book (2026-12-28)

Jim, 2026-12-23, of the first conversion: "pdfs that looks lovely, book views, got butchered to be unreadable disgusting
messes of text broken up on lines in weird ways". What followed was wrong: instead of mending the conversion, a second
reader that showed a PDF's printed pages was built in two days, with a View menu and rules of its own. Jim, 2026-12-28:
"the whole point was being able to process a pdf to be usable as an epub, the navigation the text editing all of that.
finding chapters, subsections, reformatting and making into a proper, readable ebook." So:

- **The conversion is mended** (`PdfBook.kt`, `EpubWriter.MADE` 7 since 2026-12-30, so every made book is made again once). Contents from
  the file's outline, else from its headings, with numbered sections under their chapters; a printed contents page as
  linked lines; paragraphs whole across lines, pages, figures and tables; a large first letter joined to its paragraph;
  capitals set apart read as words; footnotes and endnotes as notes; lists, quotations, captions; tables as tables, and
  where a table or a drawn figure cannot be read surely, that part of the page as a picture; two columns and an index
  read down their columns; heads, feet and page numbers gone, the printed numbers kept as the page marks (roman ones
  too); the title and author from the title page when the file names none.
- **A PDF opens as that book, in the one reader**, with everything any book has. No switch, no second way.
- **"The original pages"** (⋮ in the bar) hands the PDF itself to the person's PDF reader: on the computer eubrowser's
  where eubrowser is installed (its door's `pdf`, as euview does), else whatever the desktop opens a PDF with; on the
  phone whichever app the person has for PDFs (`BooksHost.openFile`).
- **Parts of a page before its lines** (2026-12-29, `PdfAreas`): what is drawn on a page (its strokes, frames, rules)
  says what stands apart from the text: a figure with its own words is a picture (a plot of level and upright strokes
  too: it is told by its many marks and few words), a sidebar or a quotation pulled out of the text is read by itself, a
  table is what lies between its rules. Only the rest decides columns and paragraphs, and the document's own columns help
  a page that is not clear by itself.
- **One rule for the order of reading** (2026-12-30, `ordered`/`strip`): the tallest upright strip that a run of lines leaves
  empty is looked for, and what stands on its two sides is either two columns (their lines stand at heights of their own,
  or both are running text), or two texts that belong together paragraph by paragraph (a translation beside its original:
  the shorter waits for the longer), or labels with the text that belongs to each, or a word at the right edge of a line,
  or a table's rows. What is above and below the strip, and in each side of it, is read the same way.
- **Two level rules alone are no table** (a page's head and foot have them too): a table between few rules has cells under
  each other; rows whose cells stand under none of those above are another table. A tint behind some words is how they
  look, and so is a line drawn round them: no drawing and no frame, and the room inside its edge is no gap in the line.
- **A letter the file does not name** (nothing says what the drawn shape means) makes its line a picture of itself, at its
  place: no line reads as whole that is not. An underscore drawn as a stroke is a letter of its word.
- **"4. Overview" is a heading by its print** (`named`): larger than the text, bold or in the middle, room over it, and by
  itself. Where 5 follows it at once in the same type, the two are a list's. Those in bold no larger than the text that begin
  at 1 again and again, several to a page, are a manual's steps; a number out in the margin, in the text's own type, is a list's.
- **Notes at the back that begin at 1 again for each chapter** stand under a line that names it: any heading smaller than the
  notes' own with a first note under it is such a line, "Introduction" too, and does not end the notes.
- **A chapter called nearly as its book** ("The Ferry" in "The Dotted Ferry") is one where the title stood on a page before it
  and its text begins under it.
- **What is missing is said, in two sentences and nowhere else.** At the front of a scan whose words a machine read: they may be
  wrong, and the original pages show it as printed. (Told by the file: most pages are a picture as large as the page, with
  letters that are not drawn or lie under it. Words printed on a picture are no scan.) And at the place of a picture that
  could not be read, that it could not be: on the computer those kept as JPEG 2000, for which it has no reader. The phone
  cuts them out of the page as Android draws it (not tried on a phone).
- **An index** (a column whose lines mostly end with their pages) has one entry a paragraph; only numbers, and a line that
  broke off, go on. **A quotation set in smaller letters** without being set in is a quotation.
- **A table's columns are the upright strips its rows leave free** (`grid`), or its upright rules; two cells that nearly
  touch are parted where the columns say so, a head over several columns is one cell as wide, and the rows are those its
  level rules part, else those that begin in the first column. Where the lines do not keep to columns, the whole table is
  one picture.
- **A typewriter's letters stand on a grid**: the room between two of them is so many spaces. So a printed table keeps its
  numbers apart and a program its indents, whatever the font is called (a face is a typewriter's when its widths say so).
- **A formula set apart** whose parts stand over one another, or that has a sum, an integral or a root in it, is the
  picture of its place. An accent, a bar or a root's stroke stays with its letters; what fits in a line is text.
- **A raised number leads to the note of its own page**, the second "2" of a page to the second note 2, and a note that
  found no room to the next page's first. Where that does not come out, there is no link rather than a wrong one.
- **A font may draw its own raised figures** ("6" as a small high 6, on the line and at the size of the text, as many
  typesetters' books have their note marks): a digit whose drawn shape is small and stands high or low is taken as a raised
  or lowered one (`PdfFace.small`, asked once for each figure of a font).
- **What is filled into a form**, or typed over a page, lies beside the page's text in the file. It is read where it
  stands, the fields whose looks the file leaves to the program too; a text longer than its field is kept whole. What is
  hidden on the page is not read.
- **A scan with its words read off it**: how large its letters are was measured line by line, so a line has the size of
  those round it, and what is near the text's size is the text's. Its gaps are wide everywhere, and some stand under each
  other by chance: a gap parts a line only where hardly a line near it runs across.
- **One page never fells the book** (`onPage`): each step that asks something of one page is tried by itself; a page where
  one fails is laid out again as its picture, and the rest goes on. If the whole still fails, the message says that the
  fault is eubooks', not the file's; "damaged" is said only of a file that cannot be opened.
- **No word is lost in silence**: every letter of a page is in the book's text, in a picture there, or in a head or foot
  known for one; a page where that does not come out right, or whose letters come out as nonsense (a font that names
  them wrongly), goes in as its picture. `PdfEveryWordTest` holds this for every test document.
- **A tagged PDF's structure is not used** (measured 2026-12-29): ten of the 41 PDFs at hand have one, all from
  LibreOffice, and nine already come out right from where their letters stand (the tenth names its letters wrongly in
  the tags too); none of the typeset ones has one.
- **A scan** (no words), a scan whose words were read off it so badly that one in five has signs inside it that no language
  writes there, or a PDF whose words all stand sideways or cannot be read, cannot be set as a book: it is handed
  to that PDF reader at once and the page says so. One that is locked or damaged says so and offers "The original pages".
- **What was kept by the page** while the page reader stood: a place lands as far through the made book; a highlight is
  looked for by its words (`Refind`), and one that is not found stays in the list as unplaced. No row is dropped.
- **The page reader is archived, not deleted**: `archive/eubooks-pdf-page-reader/` (its README says what it was, what
  it did well and what it needs; its notes are `NOTES.md` there). What draws a PDF page (`PagePainter`, `PdfDesk.kt`,
  `PdfPhone.kt`, core `PdfSource.kt` and `PdfText.kt`) stays: eureferences' PDF reader stands on it.
- **Tested on** seven made-up PDFs: five in `eubooks-desktop/src/test/resources/pdf/` (made by `gen.py` there: a novel
  with and without an outline, a handbook with sections, table, figure, list, quotation and index, a two-column paper,
  a French text) and two written by `PdfFixtures` (a typeset paper; a small-type table); `PdfMadeBookTest`,
  `PdfOpensAsABookTest`; and 72 small ones drawn in `PdfTypesetTest`, one for each way of typesetting that once came out
  wrong. Looked at page by page (`MadeBookLookTest`) beside one long real scholarly book of Jim's
  choosing, which is in no test and no file here.
- **Known to read badly still** (seen on some 120 PDFs, 2026-12-30):
  - *Tables*: one that goes on over the page's edge is a table on each page; a table with no rules whose cells wander is a
    picture, or lines with their cells apart where it has fewer than two clear rows; two rows may be one where no rule
    parts them and the second has nothing in its first column; a table shown as a picture cannot be searched or
    highlighted; a page that is one large table of odd letters comes out muddled; a table in a program's text stays lines.
  - *Formulas*: one that keeps to a line is read as letters, its small fractions as p/q; a matrix or a tall fraction
    within a sentence may leave a small part of it as a line of its own; the short lines between two formulas may be in
    the formula's picture; a formula's picture cannot be searched.
  - *Figures*: a photograph's or a plot's title a little apart from it stays a line of text; a figure whose plots stand
    far from each other is several pictures; words printed round a drawing that has no line of its own, or in a ring, are
    text. A page that is empty but for a stamp at its side is shown as a picture. Pictures kept as JPEG 2000 are missing
    on the computer, and the book says so at their place. Words with a tint that runs over the line's end part the sentence there.
  - *Notes*: where the PDF itself prints another number at the note than in the text, the link goes by the number; a
    note's own second paragraph is one with the first; notes at the side of the page are quotations in the text.
  - *Paragraphs*: where a book parts them by room and a page ends on a full line with a full stop, two may be read as one;
    the centred lines of a copyright page are each a paragraph; two lines of verse alone at a page's edge may be read as
    a sentence; a term and what is said of it, with room between, are a line with a gap or a small table.
  - *Letters*: a line with a letter the file does not name is a picture: it cannot be searched, and the paragraph it
    stands in is parted there; two letters printed as one may be given as the wrong pair where the file names them wrongly.
  - *Lists*: an item's letter or number in brackets is words at its start, not a list's sign; how deep an item stands
    within another is not shown, nor an index's entry under another.
  - *Links*: those to another place in the same PDF ("see section 3") are plain words; the contents and the notes lead.
  - *Contents*: with no outline in the file, a line in large or bold letters by itself may be taken for a heading,
    and so may a long entry of a printed list of figures; the parts of a book may stand under its preface in the contents.
    A subhead in small capitals, or a box's head, that has no line of its own may run into the text after it. A heading
    with a drawing beside it (a version's badge) is a picture, and is not in the contents.
  - *Forms*: a field's words may touch the word beside them; a form laid out in boxes comes out as small tables and lines.
  - *A scan's* noise (what the machine read in a stamp or a drawing) stands among its text and in its contents.
  - *A scan read badly by a machine* is told by the signs among its words; where those are letters of the wrong word and
    nothing else, or in a script without such signs, it is still made into a book that reads badly.
  **Never tried**: the phone (the conversion's core is shared, the phone's letters come through another library and
  were not run), "The original pages" on a phone, and eubrowser's door on a running desktop.

- **An EPUB with fixed pages** (`rendition:layout` pre-paginated): shown as pages when each page is one picture (comics);
  otherwise its words and pictures are shown in order and a line says so (`FixedPagesNote`). CBZ, CB7, CBT: pages as
  pictures, as before. CBR and DjVu are not opened and say so.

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
  - **Mark: B3n2** (Jim, 2026-12-27; was B3a; `docs/marks/eubooks-candidates-5.png`, laid by
    `eubooks/art/lay_mark.py`): a flat upright page with six dots, two across and three down, the cover a solid
    parallelogram opening on its left. The phone's launcher
    vector is it, sized to the family standard (`scripts/family_icons.py phone --write eubooks`); every
    desktop size is drawn from that vector (`lay eubooks`; up to 1024 px and an SVG in `eubooks/art/out/`),
    Every other app's tile was compared pixel by pixel before and after (20 apps, identical).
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

*(The switch below was taken away on 2026-12-23: see "Bring your Kindle, one plain page". The helper is the first way on
the page now.)*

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

#### Bring your Kindle, one plain page (2026-12-23)

Jim, 2026-12-23, using it for real on the computer: "the kindle import is weird as f***. why is it switches and a 'show
button' - why switches at all its just showing instructions? ... and so without a physical kindle device we still dont
have a method of doing all at once not book by book? i thought there was a method we developed for this no?" The method
existed (the helper above) behind three switches and a "More"; he never found it. This section replaces the page's
design; everything under it (the door, matching, placing) is as written above. Where the two sections disagree, this one
stands.

**The page** (`shared/KindleScreen.kt`). No switch anywhere on it: a switch is for a setting that stays on, not for
opening instructions. One line of what will happen ("Your highlights and notes come over. Your books are your own
copies…"), then the ways as plain rows, the best first (`KindleRoute`):

| | Computer | Phone |
|---|---|---|
| 1 | **Everything at once, from the Kindle website**: its four steps stand open on the page itself, with their buttons | **Everything at once, with a computer**: what a phone cannot do, and how the result reaches the phone |
| 2 | **A Kindle e-reader by USB** | **One book at a time, from the Kindle app on this phone** |
| 3 | **One book at a time, from the Kindle app** (said to be the slow way; Android, iPhone, PC or Mac, and one book saved from the website, each a fold) | **A Kindle e-reader by USB** |
| 4 | **A file you already have** (drop, choose, paste, the door folder) | **A file you already have** (choose, share, paste) |

A row opens that way's own short page; Back returns. "What has come over" stands at the top once anything has.

**What each old switch did, and what became of it.**

| Old | What it really did (in the code) | Now |
|---|---|---|
| "Where do you read on Kindle?", five switches, then **Show the steps** (`Store.kindleWays`) | Chose which step cards were drawn. Two had a second effect: "A Kindle e-reader" made eubooks look at a connected e-reader's `documents/` for as long as eubooks was open, and "Kindle for PC or Mac" at Kindle for PC's folder under Wine (`DeskHost.lookPlaces`). While none was chosen the shelf offered "Bring your Kindle" in words | Gone. Every way is a row. The e-reader and the Wine folder are looked at **by themselves while the page is open**. The shelf offers the page in words until it was opened once (`kindleWays` now only records that) |
| **More › All books at once from Kindle in a browser** (`Store.kindleAllAtOnce`, also in Settings) | Only whether the helper's steps were shown at all. Off by Jim's word of 2026-12-19 | Gone. It is the first way, open on the page. The key is no longer read. The Settings row is gone with it |
| **More › Also look in Downloads** (`Store.kindleDownloads`, also in Settings) | eubooks read Downloads every 4 s for as long as it was open, taking Kindle notes only | **The person's leave**, given with one button in step 4 ("Look in Downloads for it") and taken back there ("Stop looking in Downloads"). It is acted on **only while the page is open** |
| (none) | | **The one standing setting**, Settings › Kindle › **Keep looking for Kindle files** (computer; off unless chosen; `Store.kindleWatch`): Downloads and a connected e-reader are looked at all the time eubooks is open. Whoever had "Also look in Downloads" on, or had chosen the e-reader or Kindle for PC, starts with it on: they keep what they had |

The door folder `From Kindle/` and a drop on the window work whenever eubooks is open, as before. While the page is open
eubooks looks every 2 s (`KindleIn.watching`, `KindleIn.look`, one look at a time); closed, every 4 s at the door folder
alone. From Downloads only Kindle notes are ever taken (HTML, CSV, TXT, zip up to 32 MB that turn out to be Kindle's);
never a book, and nothing is moved or changed there.

**Everything at once, as a person does it** (computer; `KindleSteps.site`):

0. *Why a helper:* one line on the page: eubooks has no internet and cannot sign in to Amazon, so the person runs a small
   helper themselves, in their own browser, on Kindle's own page of their notes.
1. **Open the helper page** (eubooks writes `kindle-helper.html` into its data folder; the system's own handler opens it,
   never a family browser forced) and drag its button "eubooks: Kindle notes" to the bookmarks bar. The weak point is the
   bar, so beside it: **Copy the helper** (then: a new bookmark, pasted as its address), and on the helper page a line
   for each kind of browser (Firefox and eubrowser; Chrome, Edge, Brave, Vivaldi, Opera, where the address bar also works
   if "javascript:" is typed before pasting; Safari), and the console for any browser.
2. Open Kindle's notebook page, signed in. eubooks asks **which Amazon** the person's books are from (eight known sites,
   `KindleSites`; never guessed from the language, none by default), shows the address to copy, and a button **Open
   Kindle's notebook page** that hands the address to the person's own browser when THEY press it. eubooks itself asks
   Amazon for nothing, now or ever.
3. Click the bookmark. The box on Amazon's page counts ("reading 12 of 87 books: …", minutes left, "Keep this page open").
4. The browser saves `kindle-notebook-<date>.html`. With the person's leave it is taken from Downloads the moment it
   lands; otherwise they drop it on the window. eubooks then shows what came.

"If something does not work" is one fold under the steps (truly depth): no bar, no bookmark at all (console), sign-in
half way, the page not as expected, no file.

**The helper, made sure by rule** (`kindle-helper.js`; still never run on the real page from here):

- *A long library.* The list on the left is read to its end before any book: by the page's own "next part" mark
  (`.kp-notebook-library-next-page-start`, asked as `/notebook?library=list&token=…`), and by scrolling the list to its
  end while it grows. 400 books in 8 parts are read in the test.
- *Sign-in half way.* An answer that is a sign-in (401/403, a redirect to `/ap/…` or `signin`, or a page with a sign-in
  form and no notes) stops the run: what was read is saved, the box says after how many of how many, and the ASINs
  already read are remembered **in that tab only** (`sessionStorage`, key `eubooks-kindle-done`, the day's date; nothing
  else is kept). Run again after signing in, only the rest is asked for ("Read all again" overrides); eubooks puts the
  two files together.
- *Amazon busy* (429/503): waits 5, 15, 45 s and asks again; then stops as above, to be run again later.
- *The publisher's limit.* Per book the file says how many highlights Kindle's page says it has
  (`#kp-notebook-highlights-count` → `data-said-highlights`) and whether Kindle marks some as hidden
  (`#kp-notebook-hidden-annotations-summary` shown, or fewer came than said → `data-limit="1"`, and a line a person can
  read). The box counts those books; eubooks lists them on the result page ("Kindle says 40 highlights, 2 came").
- *A changed page.* Every part has fallbacks after its first name (the `PAGE` table). When nothing fits: "this page is
  not what the helper expects", with **what it saw** and a Copy button: counts by each name, the page's ids and classes
  that begin `kp-`, `annotation`, `highlight`, `note`, `library` (ASINs and digits masked), the last answer's status and
  size, the browser. It reads no text for it: no title, author or word of a book can be in it (tested). When the list is
  right but three books in a row answer strangely and none was read, it stops rather than ask hundreds more.
- *The download.* "Save the file again" stays in the box, for a browser that blocked the first.
- It still sends nothing anywhere: its only requests are the page's own, to the page's own address.

**What the helper relies on** (to hold against the first real run; ✱ = remembered from open-source readers of the page,
chiefly hadynz/obsidian-kindle-plugin, never seen by us):

| What | Name | If it differs |
|---|---|---|
| A book in the list ✱ | `.kp-notebook-library-each-book`, its `id` the ASIN | falls back to `[data-get-annotations-for-asin]` (ASIN from that attribute), then any id beginning `B0` inside the list; then the diagnostic |
| Its title and author ✱ | `h2.kp-notebook-searchable`, `p.kp-notebook-searchable` ("By: …") | any `h2` / `p` in the item; a missing author is left empty |
| The list's next part ✱ (least sure) | `.kp-notebook-library-next-page-start` → `GET /notebook?library=list&token=<t>` | if absent, only scrolling is tried; a long library could then come short: **compare the box's "found N books" with Kindle's own count** |
| A book's notes ✱ | `GET /notebook?asin=<ASIN>&token=<t>&contentLimitState=<s>` → `#kp-notebook-annotations` | "the page's answer was not a book's notes" → after three, the diagnostic |
| A row ✱ | `.a-row.a-spacing-base` holding `#annotationHighlightHeader` or `#annotationNoteHeader` | direct children of the notes with an id |
| Words, note, location ✱ | `#highlight`, `#note`, `#kp-annotation-location` (value), header "Yellow highlight \| Location: 1,234" / "Page: 12" | `.kp-notebook-highlight span`, `.kp-notebook-note span:last-child`; location from the header's words |
| Colour ✱ | class `kp-notebook-highlight-<colour>` | the header's first word |
| Next page of a book ✱ | `.kp-notebook-annotations-next-page-start`, `.kp-notebook-content-limit-state` (values) | a book of more than one page would come short: its count against Kindle's shows it |
| Kindle's own counts (unsure) | `#kp-notebook-highlights-count`, `#kp-notebook-notes-count` | no count is kept; the limit is then known only by Kindle's own mark |
| Hidden by the limit (unsure) | `#kp-notebook-hidden-annotations-summary`, shown | only the count comparison says it |
| Signed out | a redirect to `/ap/…` or `signin`, 401/403, `form[name="signIn"]`, `#ap_email` | the book fails as "not a book's notes" → the diagnostic after three |
| The country sites (unsure) | read.amazon.com, read.amazon.co.uk, lesen.amazon.de, lire.amazon.fr, leer.amazon.es, leggi.amazon.it, read.amazon.co.jp, read.amazon.in, each `/notebook` | the person opens their own; the helper's requests are relative, so it works on any |

**The file** is format 2 (`eubooks-kindle-notebook 2`): format 1 plus `data-said-highlights`, `data-said-notes`,
`data-limit`, a readable `.eubooks-limit` line, and `data-listed` (books in Kindle's list) on `.eubooks-about`.
`KindleAllBooks.parse` reads both formats; `KindleAllBooks.report` reads the new attributes.

**The phone.** A phone's browser has no bookmarks bar, and the helper was never run in one, so the phone does not pretend:
"Everything at once, with a computer" says to do it in eubooks on a computer, and how the result reaches the phone
(placed highlights through eusync with "Keep your books on all your devices" on; or the saved file sent over and opened
with or shared to eubooks, whose door takes HTML). The old phone-browser steps are kept under one fold, "Try it in this
phone's browser", said to be untried. What works on the phone itself is next: the Kindle app's Export notebook shared to
eubooks, about seven taps a book. **Kindle books still waiting for a copy are not carried by eusync** (the `kindle/`
folder is not part of `BookCarry`): only highlights already placed in a book travel.

**What came** (`KindleResult`, the same page; opened by itself when something comes while the page is open, and again any
time from "What has come over"): books and highlights and notes that came, how many are placed in the text of how many
of the person's books (and how many of those to check), kept but not found, books waiting for a copy with their
highlights, books needing the person's word, kept without a copy; from the helper's files: how many books Kindle's page
listed and how many of them have no note, which books were not read and why, which have highlights hidden by the
publisher's limit with Kindle's count against what came. Files the person gave that held nothing are listed with why
(`kindle/not-read.txt`, the newest 40; "Clear this list"). Under it every book, as before, with the ways to settle one
that waits: "Find my copies in a folder", "Add my copy", and pairing by hand ("Choose from my books", the shelf's own
picker). All of it is worked out from what is kept each time, so it reads the same whenever opened.

**Tests.** `kindle_helper_test.py` (headless Chrome, stand-in on 127.0.0.1, through `scripts/eu-run`), 60 checks in nine
cases: base (the real helper untouched: list in two parts, 3 pages, colours, a refused book, a limited book, ≥ 1 s between
requests), many (400 books, 8 parts), signout (5 of 12, then the other 7 and no book twice), signin, elsewhere, renamed
(fallback names, said), unknown and strange (the diagnostic, with no title or word in it), busy. `KindleDoorTest`: the new
fixture, `report`, format 1 still read, the bookmark under 60,000 characters, the diagnostic reads no text.
`KindlePageTest` (desktop, the real screens off screen, 5): the main way open with nothing pressed and no switch on the
page; every way one press away and back; Downloads and a made-up e-reader looked at only while the page is open, Downloads
only after the leave, nothing but Kindle notes taken; the old switch carried into the standing setting; the result page's
figures, and the same again from a new eubooks; the phone's page. Under a test no real drive is ever looked at
(`eubooks.drives`, `DeskHost.kindleDocuments`).

**Not tried:** the real Amazon page (every ✱ above), a real bookmark dragged in Firefox or Chrome, a real e-reader, Jim's
library, the phone's page on a phone.

#### After the hostile walk: what came as one list, and what a Kindle highlight's row keeps (2026-12-24)

A hostile first-time walk (finding 14) found the Kindle pages saying things twice, in words of our own, and making a
card for every book. What changed:

- **Nothing is said twice.** "What came from Kindle" no longer repeats the raw sentence of every book above the lists.
  What just came is ONE sentence for that visit ("Just now: 396 books with 4762 highlights came from Kindle. 1 file
  could not be read (below)."), counted as the books stand once put together (a book that came in two files is one).
  `KindleIn.just`, emptied when the page is left; `KindleIn.said` stays for the shelf's one-line notice and the phone's
  share card.
- **"Could not be read"**, never "Not read" (which reads as a book not yet read). The same words in the figures.
- **What to do next** is a card of its own under the figures, the first thing first (`nextLines`): books that ask which
  copy is yours; books that wait for a copy, with Find my copies in a folder and Add books; books the helper could not
  read (run it again). With nothing to do it says so and where the highlights are.
- **The books are one list** (`KindleList`, `BookLine`): a line a book (title, author, how much came), grouped by what
  is still to do in this order: Which copy is yours? · Waiting for your own copy · In your books · Kept without a copy.
  Within a group the books with the most highlights are first, never the alphabet. Up to 8 books every group stands
  open; with more, only "Which copy is yours?" is open and the others are folded with their counts. A search field
  (the family's) stands above the list once there are more than 8: every word typed must be in the title or author,
  and every group opens on what was found. A pressed line opens in place with what can be done (Add my copy, Choose
  from my books, I have no copy, Open, Not my copy), where it came from, and its highlights (the first 40, folded).
  Up to five books that ask "which copy" show their question without a press. "Could not be read" and "Hidden by the
  publisher's limit" show five lines and "Show all N".
- **Plain words.** Where a book came from is said as a person would: "From a Kindle app's export", "From a Kindle
  e-reader's My Clippings file", "From Kindle's website, all books at once" (`KindleIntake.Format.words`). The phone's
  first row reads "The fast way, done on a computer: it needs a computer's web browser. Your highlights then come to
  this phone."
- **The Amazons wrap** onto as many lines as the window needs (a `FlowRow`): none is cut off in a narrow window.
- **Each step says what comes next**: after Open the helper page ("…drag its button to the bookmarks bar there, then
  come back here for step 2"), after Copy the helper, before an Amazon is chosen ("Choose yours and its address shows
  here…"), after Open Kindle's notebook page, and while Downloads is looked at ("…this page shows what came, by itself").
- **"Bring your Kindle" in the shelf's bar is not amber**: an offer is no news. "Kindle · N to confirm" stays amber.

**What a Kindle highlight's row keeps** (`Annotation`, one JSON line per row in the book's notes journal). For
"All highlights" to show and sort by:

| Field | Holds | From |
|---|---|---|
| `source` | `eubooks` for a row made here; `kindle-clippings` (an e-reader's My Clippings), `kindle-notebook` (a Kindle app's export), `kindle-web` (Kindle's website, one book or all), `kindle-csv` (an e-reader's notes file), `kindle-share` (a passage shared from Kindle) | every import; `KindleSource.isKindle(source)`, and `KindleSource.words(source)` gives "Kindle e-reader", "Kindle app", "Kindle website", "Kindle e-reader's notes file", "Shared from Kindle" (null for `eubooks`) |
| `made` | Kindle's own date as Kindle wrote it, in the Kindle's language ("Added on Monday, 2 November 2026 10:11:12"); empty when the export gave none | My Clippings only: the apps' exports and Kindle's website give no date |
| `madeAt` (new) | `made` as a moment, in milliseconds: the clock time it names, taken as it stands (a Kindle writes no time zone); 0 when there is no date | `KindleDates.parse(made)`: English, German, French, Spanish, Italian, Portuguese, Dutch, Japanese and Chinese date words, 12-hour and 24-hour |
| `kindlePage` | Kindle's page, as text ("3"); empty when none | My Clippings, the apps' exports, the website, where they give one |
| `kindleLocation` | Kindle's location, "31" or "31-32"; empty when none | the same |
| `updatedAt` | when eubooks last wrote the row (the day of the import for a Kindle row) | always |

To sort by when a highlight was made: `madeAt` where it is not 0, else `updatedAt`. **Older rows survive**: a row
written before `madeAt` existed has `made` and no `madeAt`, and is read with `madeAt` worked out from `made`
(`Annotation.fromJson`); nothing on disk is rewritten for it. A highlight that first came from an app's export (no
date) and later from the e-reader's My Clippings takes the date, page and location then: the merged highlight carries
them (`KindleImport`), the row is written again for them (`KindleTransfer.better`), and a book is settled again only
when a date is new to it (the date is part of the book's print only where there is one). Tests: `KindleDatesTest`.

**Tests** (`KindlePageTest`, off screen): five books from the three kinds of export at once (an app's notebook, My
Clippings, the helper's file): every sentence on the page stands once, each book is one line, a book that came two
ways says both; 400 books (made up, 40 limited by the publisher, 4 the page refused): fewer than 90 texts on the page
while folded, "Show all 40", a group opened shows lines and no buttons, a search for two words finds its 4 books and
opens one; every Amazon whole in a window 412 wide. **Not tried**: a real phone or the emulator for these pages; a
person's real exports.

**A page that stood without its figures (2026-12-24, found by the whole desktop suite).** `KindleIn` writes its
state (`statuses`, `just`, `unread`, `said`, `busy`, `more`, `arrived`) from a worker thread. Both Kindle pages read
some of it inside their list's own block (`LazyColumn { … }`), which Compose runs as a derived value while it
measures, not while it composes. A write from another thread that lands while that value is being worked out leaves
it old and marked as up to date: the page then stands as it was until something else changes (seen: "Just now: 4
books…" and the list, never the figures; nothing working, nothing changing), or the list is measured against two
lengths in one frame and the window ends ("Index 7, size 7", seen once in `KindleSceneTest`). On the test's stage the
figures themselves were written from a worker thread, which is why the test met it first; in a window the same could
happen with what just came (the books and the "Just now" line), rarely. The rule now, in `KindleScreen.kt`:
**everything a list is built from is read while the page is composed, into plain values, and the list's block reads
only those.** Beside it: the figures are counted one count after another (`snapshotFlow … conflate`), so a count is
never thrown away because something changed meanwhile, the figures before stay until the next are ready, and a count
or a first look that fails ends itself and not every effect of the window. Any screen that reads `KindleIn` or
`Store` state written off the screen's thread keeps to the same rule. `KindlePageTest`'s wait says, when it runs out,
how often the rows and books changed and what every worker thread was doing.

**A change from a worker thread that was never heard (2026-12-30).** `WalkThreeFixesTest`'s note that comes while the
highlight's bar is open failed about one run in ten. It was no short wait: the note was in the store, its state had
been raised, and the page never drew it, not even half a minute later. A plain `mutableStateOf` written off the
window's thread can land in a set of changes Compose has already sent on, and then nobody is told. The app writes the
same way (a file from another device is taken in on a worker), so it could happen there. The states of `Store`,
`Board` and `KindleIn` that workers write are now `by Heard(…)` (`shared/Heard.kt`), which writes each in a snapshot of
its own, and the telling is part of that. New state there that a worker writes uses it too. The rule above, lists
built from plain values, stands beside it. `HeardTest`.

**After the second hostile walk (2026-12-24; findings 14, 16 and two of 19).**
- *Given as Kindle's, or given as a book* (`KindleIn.receive`, `forKindle`). A file comes either on "Bring your
  Kindle" (its buttons, a drop while it is open: `forKindle`, by default whether the page is open) or as a book (Add
  books on the shelf, "Add books" on the result page). Given as Kindle's, a web page or a text that is not Kindle's is
  refused with why ("… Nothing was added. If it is a book of your own, add it from the shelf with Add books.") and
  nothing is made of it: a saved page and a text named My Clippings had become the books "page" and "My Clippings".
  Given as a book, the same file is a book like any other, and a file that is no book is said to be what it is
  (`KindleIntake.kindOf`: a picture, a sound file, a video, a table of figures, a set of slides, a program, by how
  the file begins and then by its name), never "not something from Kindle". The Kindle page's "Could not be read"
  keeps only what was given as Kindle's. Other shapes looked at: a text inside a zip that is not Kindle's was already
  left out; a folder looked through by itself takes only what is Kindle's and says nothing of the rest. Still open:
  the PDF of notes a Kindle e-reader mails, given WITHOUT its CSV, is a PDF like any other and becomes a book.
- *This time and to date.* "Just now: …" counts what came this time; the figures under it are headed "Everything
  from Kindle so far".
- *The shelf* (`Books.kt`, words in `KindleSaid`). "Bring your Kindle" stays in the bar after the page has been seen
  (it left for the gear); the line on what came says "And 10 more like it. Press to see what has come from Kindle."
  where it said "(+10)", and has a Close.
- *All highlights* (`AllMarks.kt`, `NO_DATE`). That Kindle gave no date is said once over the list, when any row
  shown has none, and no longer on every row.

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
   The table "What the helper relies on" lists each name to hold against it; if the box shows "what it saw", copy it.

#### Open questions for Jim (Bring your Kindle)

- **A real export from you** (an Android Export notebook of one book, and My Clippings.txt if you have an
  e-reader) would settle most of the ✱ at once.
- Should the desktop **watch Downloads by default** for people who chose a Kindle app? (Now: off until
  switched on, per "nothing forced".)
- ~~Should a web notebook helper exist?~~ Answered 2026-12-19: built behind a switch, off by default ("All books
  at once" above).
- The phone has no folder door (Android won't let an app watch Downloads without a broad storage permission);
  the share sheet is the door. OK?

### The reader's hands, the shelf's memory, a book's names (2026-12-23)

Jim, 2026-12-23, after a first evening with his own books: nothing shows how to leave a book; a book came in as
"test" by "test"; covers missing; "Go on reading" forced by one opening; no way to say a book is read; "0%"; pages
flipping back for ever at the first page; "one click on a word should never ever highlight", and highlights that
could not be removed; authors written two ways, titles in capitals; "need way more choice about how reading
surfaces presented"; and, the same night, "lets you manage big amounts of books … highlights coherently and
intuitively". What was wrong, and what is there now. (PDFs as pages are another section's.)

**What a hand does on a page** (`Turn.kt` `PageTurner`, `Reader.kt` `tapOn`). The cause of the worst of it was one
line: every press of a mouse on the middle of the page went to the "press" path, which chose the word under it and
wrote a highlight when the button came up. A click therefore never reached the code that shows the bar or opens an
existing highlight's menu, so on a computer nothing was visible and nothing made by accident could be taken away.
Now:

- a click or a tap is one thing only: at the page's edges (the outer fifth of a window, the outer quarter of a
  phone's page) it turns the page; in the middle it shows or hides the bar; on a highlight it opens that
  highlight's menu; on a link it follows it. It never chooses words and never makes anything;
- choosing words is deliberate. Mouse: a drag that starts on words (not in the outer tenth, where a drag is the
  curl) chooses them; a double click a word; a third click its paragraph; Shift and a click reach to there; the two
  ends can be dragged (an end is taken hold of only once it moves: a click on it is still a click). Finger: a long
  press chooses a word and a drag from there extends it. A single click on words waits the moment a double click
  takes; in the outer tenth it does not wait, and clicks there only ever turn, one page each however fast;
- chosen words carry a small menu beside them: Highlight (with the four colours), Note, Copy, Look up, Search.
  Only Highlight (or Note) makes a highlight. Escape, Back or a click elsewhere lets go and leaves nothing;
- a highlight's menu: its colour, Note, Copy, Remove. Remove is at once, with Undo for nine seconds; it is a
  tombstone row in the journal, so it stays removed after a restart, on the other devices, and through a later
  Kindle import. The list of a book's highlights has Remove on every row and picks several (a hold, or Ctrl and a
  click);
- Look up asks a dictionary that is already on the device and nothing else: on the phone Android's own Define, or
  whichever installed program takes selected text; on the computer `wn` (WordNet), a dict server on this computer,
  `sdcv`, or GoldenDict if one is installed. With none, it says so in one sentence. eubooks brings no dictionary and
  fetches none.

**The book's two ends are hard** (`Turn.kt` `launchTurn`). A tap, a key or the wheel ran the whole turn animation
without asking whether there was a page to turn to, and then the same page stood there again: for ever, at the
first page. A turn with no page to go to now never starts: at the first page nothing moves and "The beginning of
the book" is said for a moment; at the last the corner lifts a little and lies back, and "The end of the book"
offers Mark as read and Back to the shelf. The same for a drag, the edges, the wheel, every key, a key held down
and a burst of wheel events (one push is one page: the first event of a burst turns, the rest, until the wheel has
been still for 220 ms or is pushed the other way, turn nothing). A book read right to left (`page-progression-
direction="rtl"`) is the mirror of all of it.

**The reader's bar** is shown and put away by a click or a tap in the middle of the page; on a computer it is also
there while the pointer is at the top or the foot of the window (plain since 2026-12-28: no timer). The keys stay the
page's: when a button that had them goes away (the end's "Mark as read", a sheet), they return to the book. Top: the arrow back to the shelf with the book's name and the chapter one is
in, Find, Bookmark, More (About this book, Go to a page, Use this page's picture as the cover, Full screen, Keys).
Foot: where one is (the page of the chapter's pages, the printed page), a line to move through the book, Contents,
Highlights, View. The first time a book is opened the page's three places are shown once. Keys on the computer are
listed under More › Keys (F1): Esc and Alt+Left leave (first closing what is open), arrows, Page Up/Down, Space,
Home, End, Ctrl+F, Ctrl+L, Ctrl+G, Ctrl+D, F11.

**View** (`View.kt`, `Settings.kt` `ReadingRows`; the same rows in Settings › Reading). Text size; typeface (serif,
sans serif, typewriter, and whichever of a short list of book typefaces the computer has installed; two more of
Android's on the phone); weight; room between lines and between paragraphs; first line set in; margins; line length
on a wide window; straight right edge; long words broken (phone); paper (as eubooks, black, dark, sepia, light, or
the person's own paper and ink from ten of each); page turn (curl, slide, fade, none, scroll); the page dimmed below
the screen's least and warmed, drawn by eubooks itself; on the phone the brightness of eubooks' own window and
"keep the screen on", neither of which needs a permission; what is shown small in the margins while reading (the
chapter's name, the time unless the family's clock is hidden, the battery, the printed page, the page of the
chapter, how far through, the time left in the chapter from this sitting's own page turns, once five pages give a
figure). All of it can be saved under a name ("Evening") and taken again in one press. A sample in the page's own
paper and type follows every change; the page behind is laid out again keeping the place. Not there: the typefaces
inside a book are not used; two pages side by side for a book set as text.

**Names** (`eubooks-core` `BookNames`, its rules in its own comment). The title was the first `dc:title` taken as
it stood. Now a title that is a placeholder (empty, "test", "untitled", a file's name with its kind, only digits,
the same words as its author) gives way to, in order: the title in the book's contents file, the heading of its
title page, the file's name; where the title came from is said on the book's page ("About this book"). A title in
capitals throughout is shown in title case. Authors stand as "First Last"; "Last, First" is turned round with care
for suffixes, particles, institutions and languages where the family name rightly comes first; several in one
field are parted; translators and illustrators are not listed as authors; an author given only in a `<meta>`, in
the contents file, or as a contributor with the author's role is found. **No "test" of ours was ever written into
a book's details**: the only "test" in the import path is a device name in the tests. A book already on a shelf is
read again once for its names and cover (`Store.FACTS`), without being converted again. **What the person writes
on the book's page (Edit details) wins for good**: it is a row in `state/<device>.jsonl` (`BookState`), newest
wins, carried by eusync as the notes and places are, and no later reading of the file touches it. The shelf's
"Check details" lists the books whose names look doubtful, to put right one after another.

**Covers** (`Epub.findCover`). In order: the manifest's `cover-image`; `<meta name="cover">` as an id, then as a
path; the guide's cover; the nav's landmarks; a picture named or identified as cover; any `cover.*` in the file; a
first chapter that is one picture. A page or an SVG that holds the picture is followed to it. Whatever is named
must be a picture by its first bytes, else the next way is tried. Decoded no larger than the shelf shows them and
held by book and cover, so a cover put right replaces the old one. The person can choose a picture of their own
(kept on this device only) or a page's picture from inside the book (carried).

**Read, being read, unread** (`eubooks-core` `Reading`; plain since 2026-12-28, see "Plain rules"). A book never
opened is unread; an opened one is being read, as far as its place; at its last page or by the person's word it is
read. Mark as read / unread: from a book's menu, its page, the end of the book, for
many at once (Select), and for books just added. The place in the book never moves for it and no date is made up.
The shelf filters by All, Unread, Reading, Read, and is left as it was while a book is open (its scroll, its
filter). No percent is shown anywhere for a book at 0. Kindle's exports carry no "read" state, so none is taken
from them.

**Kindle highlights for a badly named book** (`KindleTransfer.look`, `status`). A Kindle book whose title matches
no book is looked for by its highlights' own words: the first 44 letters of up to eight of its longest highlights,
in the words of each library book not yet paired, the badly named first; three found, and three in five of those
tried, pair them; fewer are offered. A book is opened once for all waiting Kindle books and the answer kept; one
call opens at most thirty books and stops after six seconds. A title put right by hand places them at the next
look. And always by hand: "Choose from my books" on the Kindle page, "Bring waiting highlights here" on a book's
page, "Not my copy" to take them out again.

**Many books, many highlights.** The shelf counts its books, can be a list, and orders by last read, newest, title
or author (never the alphabet unless asked). A book with no cover of its own wears its name on a plain one and
the name is not said again underneath. "All highlights" (a chip over the shelf, and in the gear) is one
page of every book's highlights under their books: narrowed by words, by colour, to notes, to bookmarks, to one
book; "Fold all" leaves the books alone with their counts, and a book's heading opens it; "Newest first" is one
list of all of them, each with its book and day; a press opens the book at that place and Back returns to the
same spot of the list; several can be picked and removed (with Undo), given a colour, or copied as text. A book's
own list of highlights says for each where it is: the chapter's name, the printed page, how far through.

Tested (made-up books only, never a real one): `BookNamesTest`, `EpubShapesTest` (every shape of names and covers
above), `KindleWordsRouteTest`, `ReadingTest` in eubooks-core; `ReaderHandsTest`, `NamesOnTheShelfTest`,
`BigLibraryWalkTest` (300 books, 3,000 highlights), `ReaderSceneTest` on the real screens drawn with no window. The phone
build was walked on an emulator with no network (Pixel 8 picture, 40 made-up books, 2026-12-24): the shelf three
covers across, a book's menu and page, the first-opening hint, taps at the edges to the first page and no
further, a held word and its two-line menu, a highlight made, pressed and removed with Undo, View, Contents,
"Go on reading" after three pages, Check details, search, the phone set to light. Once in five such walks the
app's process was gone right after Highlight was pressed (the highlight had been written; nothing in the crash
log; the emulator had just cold-started with its launcher not answering): not seen again, cause not found.
Never tried: a real phone, a real window on a desktop, a real person's books, MOBI/AZW3 files.

On a phone the shelf stands three covers across; the menu over chosen words is two lines there (Highlight and
its colours, then Note, Copy, Look up, Search); a search leaves the shelf where it stood; a book that brings no
list of contents gets one from its parts' headings, and the list says so.

### What a hostile walk found, and what was done (2026-12-24)

Somebody set on finding fault walked eubooks with made-up books. Thirteen of its fifteen groups of faults were the
reader's and the shelf's (the PDF's and the Kindle pages' were other work). Each as it now stands:

- **The place after a jump.** Back and Escape never jump. After Contents, a link, a search or the slider, a chip
  "Back to 12%" is offered until the first page turned or its cross, and only the chip goes back. Leaving
  the book keeps the place one was at. (Escape used to go back to before the jump, for the next five turns, and
  that became the place kept.)
- **Escape closes what is on top.** The note's box, Go to a page, the meaning of a word, a footnote and every menu
  each take Escape before the book does (`host.Back`, newest first). The note's field and the Go to field have the
  keys the moment they open; the note's box shows the words it is about.
- **A note makes nothing until kept.** Note on chosen words used to write a highlight first; given up, it left
  one behind. Now the row is written by Keep, and Cancel leaves the words chosen.
- **Select all shown.** On the shelf it takes the books a search or a filter left, never the library behind them.
  Shift and a click picks from the last book picked to this one; Ctrl and a click picks one. Marking read or
  unread says what it did with an Undo that puts every book back as it stood.
- **All highlights, for a Kindle life.** Narrowed also to From Kindle, Made here, Not placed, To check. A row says
  its book, where it came from (which Kindle way), its chapter, Kindle's page and Kindle's own date, or "no date
  from Kindle" (never the day it was brought in). A short highlight shows the words around it. Nothing goes at one
  press: Remove, Copy, Find its place and It is in the right place are in the row's menu. A row without a place
  opens the book with Find on its first words; the place pressed there becomes the highlight's place. The line of
  the count stays at the top. Everything shown, or what is picked, is saved as a Markdown file where the person
  says (the system's own save window: no permission), or copied as before.
- **One long column on a computer.** Page Down, Page Up, Space and the arrows move it; a drag chooses words and a
  second click a word; the bar no longer speaks of a page of the chapter.
- **The first-time words** are on a plain ground, with the three zones drawn and "Tap anywhere to begin". The
  next page is the whole 40% on the side one reads toward, back a page the outer fifth (a quarter on a phone),
  mirrored in a book read from the right.
- **View** opens beside the page on a wide window and under it on a phone, and the page behind it changes as one
  chooses. The text size is a number. Line length "As a book" (about 65 letters, whatever the size) is the
  default on a wide window; hyphens are on with justified text where the device can hyphenate (the phone; the
  computer cannot yet).
- **The phone.** The volume keys turn pages (a switch in View, on by default; they are the phone's own again as
  soon as a sheet or box is open and outside a book). The Undo chip stands clear of the bar. The shelf's chips
  wrap onto lines of their own. There is no card about eusync on the shelf, ever: carrying is one quiet switch in
  Settings. After Android ends the app in the background it opens again in the book (the book open is kept in the
  window's saved state; the place was always on disk).
- **Names.** An author in capitals is given its usual form; what stands in brackets after a name ("(Translator)")
  is taken as what the person did; a title that reads like a file's name is asked about in Check details; a file
  called only by a code ("b003") no longer stands in for a title of "test"; About says where a name came from in
  words that do not contradict themselves. Check details no longer asks about capitals already put right, has
  "All are right", shows each cover and opens the book's page.
- **About this book** from inside a book lies over the book: Back returns to the page.
- **A selection over a page's end.** With words chosen, Shift and Page Down (or Right, Down) turns the page and
  keeps them, so Shift and a click on the next page reaches there; a drag held at the page's foot turns the page
  and goes on. Not over a chapter's end.
- **Footnotes.** A press on a note's figure (within 14 dp of it) shows the note in a small window with "Go to the
  note". The last line of Arabic or Hebrew text is set from the right. The bar's foot is mirrored in a book read
  from the right. (Tables: see what the walk left, below.)
- **Collections and series.** A book can be in several collections; the shelf shows one at a press on its chip
  and every book again at another. Made, renamed and removed on the shelf (removing one keeps its books). Many
  books picked go in at once. They are rows of the shelf's own state (`@collections` and `in.<id>` in `state/`),
  so they are carried and merged as read marks are. A series is read where the book names one (EPUB 3
  belongs-to-collection, calibre:series): said under the book, and on the book's page with "Show the series",
  which shows its books in their order. Cover size: small, medium, large.
- **A highlight is on disk at once**: `SafeFile.appendLines` flushes and syncs before `Store.write` returns. A test
  starts another program that writes one and is ended in the same breath; the row is there.

**Tried.** `:eubooks-core:test` 132 tests and `:eubooks-desktop:test` 54 tests, none failing (one skipped in
each), with `WalkOneFixesTest` new: the place kept after a jump, Escape closing what is on top, Select all shown
with a Shift range and Undo, a highlight on disk when the program that wrote it is ended at once, scroll mode's
keys, drag and double click, collections and series, a highlight without a place given one, the footnote's
window, the Markdown file. The phone app was built and walked on an emulator (a Pixel 8 picture, no network,
sixteen made-up books): the shelf's chips within its width and no eusync on it, names put right, a collection
made, the first-time words and a tap turning the page, the volume keys, View under the page, Undo clear of the
bar, the book reopened at its page after Android ended the app in the background, a footnote shown. The emulator
needs 4 GB: with the 2 GB it is given by default its own low-memory killer ends the app in front, which is what
"the app was gone once" in earlier walks was.

**Never tried.** A real phone, a real window on the computer, any book of Jim's. Hyphens were not seen made on the
phone. Saving the Markdown file through the system's own save window was only compiled. For a PDF read as its
pages, finding a place for a highlight and the volume keys are not wired.

**Left** (as it stood then; the next section says what of it is now built)**.** Tables as cells one under the other; no hyphens on the computer; only the bar's foot mirrored for a book
read from the right; chosen words do not cross a chapter's end; a series cannot be named by hand and the shelf
has no order by series; in scroll mode the place kept is the page at the top; `Store.say` does more work than it
should when very many books arrive at once.


### What the walk left, built (2026-12-24, Jim: "all recs good, carry on")

- **Tables are tables.** The reader (`XhtmlReader`) keeps a table's words exactly as it always did, as the
  chapter's own paragraphs (a row of plain cells is one paragraph, its cells apart by three spaces; a cell that
  holds paragraphs gives a block for each), so the chapter's text is the same letter for letter and no highlight,
  place or Kindle placing moves. Beside them it records a shape (`TableShape` in core `Content.kt`, on
  `Chapter.tables`): rows, cells, and for each cell which part of which block is its words, with how far a merged
  cell reaches and which rows are the head. A table inside a cell is not a table of its own: its rows are lines of
  that cell. A table with fewer than two cells side by side anywhere (one used to set a page out), or with words
  between its rows that belong to no cell, gets no shape and reads as before.
  `Paginator.table` lays a shape out: each column as wide as its longest cell where the page has room; otherwise
  the columns with little in them keep their width and the others share the rest, none narrower than its longest
  word or some five letters; a table that still does not fit is **wider than the page** and stands in a box
  (`TableBox`) as wide as the text, moved sideways by a drag that starts on it, by the wheel pushed sideways or with
  Shift over it, with a small bar under it that says how far along it stands. A drag sideways that starts on such a
  table never turns the page, also at the table's end (the page is turned beside it, at the edge, or by a key). A
  table longer than a page **breaks between rows**, never inside one; rows that a cell runs down through stay
  together; the head's rows stand again at the top of each page it runs over (drawn again, the same words: a hit on
  them is a hit on the head). A row taller than a whole page cannot stand side by side and is set as paragraphs, the
  table going on after it. A table written from the right (its `dir`, or its first letters) has its first column at
  the right, starts at the right edge and, when wide, at its right end. Every cell is a `TextPiece` like any
  paragraph's lines, so the words under a point, the word around them, a highlight's boxes and a link are found by
  the same code; what differs is that the piece under a point is chosen by its cell as well as its height
  (`Page.textAt`), since cells stand side by side.
- **The column keeps its line.** Read as one long column, the place is the line at the top of the window
  (`Page.lineAt`), kept once the column rests for a third of a second, and the column opens with that line at its
  top (`Page.lineTop`): after leaving, after the text is laid out again at another size, after a jump.
- **Many words said at once** (`Store.sayAll`): marking read, a collection, "All are right" and their Undo write
  their rows in one go and bring what is held in memory up to date, where each word used to be written alone and
  every journal read again for the next. Measured in the test, 2,000 books: marked read together in 13 ms, a
  collection and an undo of the read marks in 16 ms, 2,000 words said one by one in 244 ms (each still on the disk
  before its call returns).
- **A book read from the right.** Its contents start at the right and are set in from there; the Back chip is its
  mirror; the small words in the page's top margin change sides; a list or a quote written from the right is set
  in from the right with its mark at the right. The bar's line through the book was already mirrored, and an Arabic
  paragraph's last line already started at the right: both are now held by tests.
- **A PDF read as its pages** takes the phone's volume keys as any book does, and a highlight that stands nowhere on
  its pages can be given a place: from All highlights, or from the PDF's own list ("Find its place" on a row that
  says "Not found on this PDF's pages"), Find opens on the highlight's first words and a press on a place found puts
  it there.
- **Lists read while they are measured** (the fault the Kindle pages had, looked for in the other screens): the
  shelf's grid read the highlights found by a search inside its own block, All highlights read whether its rows had
  come, the reader's list of notes sorted them there, and Find read its places there. Each is now read while the
  screen is composed and handed to the list as a plain value. In a window these were written on the window's own
  thread, so no fault was seen from them; on the test stage they are written from a worker thread. Not changed,
  because it is another helper's: `PdfReader.kt`'s list of notes reads `placed` in its block, and `placed` is
  written from a worker thread while the highlights are being found on the pages.
- **A name typed for a saved view** lost its first letter once in a test ("vening"). The field had the keys only
  after a click on it; it now has them from the moment the box opens, as every other such box here does. The loss
  itself was not made to happen again, so its cause is not proven.
- **Ctrl+L straight after a book opened did nothing**, once in a full run of the tests (seen twice, in two helpers'
  runs; never alone). The page asked for the keys once when it opened, and if that asking did not land nothing asked
  again until the bar went, seconds later. It now asks until it sees that it has them (`onFocusChanged`), for a
  second at most. Why the one asking failed is not proven: a test that opens a book and presses Ctrl+L in the same
  breath forty times, with every processor kept busy, lost none, with the old code as with the new. The test stays.
  `PdfReader.kt` asks once in the same way (another helper's file).
- **Planned, not built: hyphens on the computer.** Compose for the desktop does not break words (its `Hyphens.Auto`
  does nothing there). It needs our own breaking: the TeX hyphenation patterns for each language we set (English,
  French, German to begin with; they are free to use), a pass over each paragraph that puts soft hyphens (U+00AD) at
  the places the patterns allow before the paragraph is measured, with every offset mapped back so that highlights
  still point into the book's own text, and a check that the line breaker used on the desktop breaks at a soft
  hyphen and draws the hyphen. Also left by decision: a series named by hand, and an order by series.

**Tried.** `:eubooks-core:test` with `TableShapesTest` new (7 tests: a small table, merged cells, paragraphs in a
cell, a table in a cell, from the right, tables that are none, a picture in a cell). `:eubooks-desktop:test` with
`TablesTest` new (10: each made-up table laid out and looked into, an Arabic paragraph and list, the column's line,
and in the real window a touch drag on a wide table that moves it eight times over and turns no page, a hold that
chooses a word in a cell and highlights it, and the same drag under the table that does turn the page) and
`LeftoversTest` new (5: the column's line kept through a new text size, leaving and a store opened afresh; 2,000
books; a book read from the right beside one read from the left; the key straight after opening; a PDF's volume
keys through the host's hook and a highlight placed on a made-up PDF, from All highlights and from the PDF's own
list). The figures are in the commit's message.

**Never tried.** A real phone or a real window; any book of Jim's; the phone app was compiled, not walked on an
emulator for this round. A wide table moved by a mouse (the drag from beside its words, the wheel with Shift) was
not driven in a test, only the touch drag and the box's own moving. Tables inside a PDF's flowing text. A table in
a book read as one long column was laid out by the same code but not driven in the window.


### What the second walk found, and what was done (2026-12-25)

The second hostile walk (judged at 8a0eda1b) left nineteen findings; the reader's and the shelf's are below, each
fixed as its class, each with a test that fails without the fix (`WalkTwoFixesTest`, `WalkTwoCoreTest`, and the
first walk's `thePlaceIsKeptAfterAJump` and `escapeClosesWhatIsOnTopAndNothingMore` changed where the decision
changed). The PDF's and the Kindle page's own lines are those helpers'.

- **1. Words of a book leave eubooks only after a yes (`HandOver.kt`).** Look up on a phone started whichever app
  answers Android's "define", on a stock phone Google's, with up to 80 characters of the book, unsaid. Now a host
  never starts another app with a book's words itself: it lists the apps that could take them and goes
  `HandOver.through`, which asks once, plainly, before the first time: "Look up opens <the app's name>, which is not
  eubooks and may use the internet", with the words that would go, Go on / Not now. Where several apps answer the
  person picks; none is first by eubooks' choice and Go on does nothing until one is picked. After a yes that one app
  is remembered (`handover.properties` in eubooks' own folder) and started by its own name, never "whichever
  answers"; when it is gone from the device the question comes again. Settings › Library › Look up shows what was
  agreed to, with Ask again. On the phone the apps are those that answer `DEFINE` and those that take chosen text
  (`PROCESS_TEXT`); to see them the manifest gained a `<queries>` block, which is no permission. On the computer
  WordNet, a dictd on 127.0.0.1 and sdcv are still asked and shown inside eubooks; only GoldenDict, another program
  that may ask dictionaries on the internet, goes through the question. Every way a book's words can go to another
  app was looked for: Look up is the only one (there is no Share, Translate or web search of chosen words; Copy puts
  them on the clipboard, a link in a book is the book's own address and not its words, Save as Markdown writes a file
  where the person says). The PDF's Look up calls the same host and so has the question too. No test starts a
  program: the stage's host finds none, and a test that wants one hands in a made-up name and a "start" that only
  writes it down.
- **2, 11. The shelf's search looks through everything.** Words typed are looked for in every book, whatever
  Read / Reading / Unread was chosen before (the chips are not shown while one searches, so they must not narrow
  it). A highlight with no place in the book (from Kindle) is found by its words like any other and says "not placed
  in the book yet"; a press opens the book's list, where its place can be found. More than 200 found: the line says
  "the newest 200 of N".
- **3. A typed note is not lost.** A press beside the note's box, or Escape / Back, keeps what was typed exactly as
  Keep does and says "Note kept."; with nothing typed nothing is made. Only Cancel, which says what it does, gives
  typed words up. (The PDF's note box is the PDF helper's.)
- **4. The way back after a jump.** While "Back to 24%" is on the page, Escape / Back takes it and does not leave the
  book; the next one leaves. The chip still goes at the first page turned or after a few seconds, but the place
  jumped from is kept at the head of Contents ("Where you were: 24%") until it is used. A jump made while a page is
  turning or being laid out (Home straight after a turn) takes the place last read at, where it used to find no page
  to ask and offered no way back. A book only opened at a place from All highlights is left by Back as before. Not
  kept across closing the book.
- **6. A mouse's clicks.** Where a click turns the page it turns at once, each click a page: two quick ones are two
  pages and choose no word. In the middle the click does its small thing (the bar) at once and a second one chooses
  the word. The 0.4 s wait is gone from the reader; `PageTurner` keeps it only where no zones are given (the PDF's).
- **8, 9. The shelf.** Its head (how the books stand, All highlights, Check details, the collections) is the first
  thing in the grid and goes with the books; it never stays over them. On a computer the shelf and All highlights
  answer the keys with no click first (`listKeys`, `Keys.kt`): Page Down / Up, Space / Shift+Space, Down / Up, Home /
  End; Ctrl+F opens the search; a letter typed begins a search with that letter. Both show the family's scrollbar
  (eu-look `EuScrollbar`, through the host) and its focus ring.
- **10. All highlights at 5,000.** With more than twelve books it opens with every book folded once (the books
  alone, each with its count; what the person folds or opens after that stands). Chips are one component
  (`ChipLine`): on a computer they wrap, on a phone they stay one line whose cut edge carries a mark that also moves
  the line on; the shelf's filters and every row of choices in View and Settings (`PickRow`) are that. Escape with
  words in a search empties it first and leaves at the next one, on the shelf and in All highlights. (Find in a book
  keeps its words on purpose: they are what the next and previous place go by.)
- **12. Presses at a Kindle life.** See the figures under Tried. What was slow and why: a book's place and notes
  were read on the window's thread at opening (now with the book, off it); what each book is found by was made
  again for all 423 at every letter typed (now once for a shelf); the first search field made in a window cost a
  quarter of a second whatever it held (now made once out of sight, a moment after the shelf is up); marking many
  read wrote them one by one (the leftovers round's `sayAll`).
- **13. One stretch of words, one highlight.** Words chosen over a highlight join it (core `Highlights.join`): the
  same words again change its colour and make no second one; a run over one or several makes one highlight from the
  first word of any to the last, notes kept one under the other. Two that only touch end to start stay two.
  Highlights made twice over the very same words before this go together when one is removed. Overlapping ones made
  before stay as they are until one is highlighted over again.
- **15. Readings over words (ruby).** The small kana over a kanji ran into the text ("漢字かんじ"). They are no
  longer part of the chapter's text: `Para.rubies` holds each reading with the words it stands over, and the page
  draws it small above them, a paragraph that has any being set a little wider apart. So Find and a highlight from
  Kindle (whose words carry no readings) now match such a book. Not done: a reading wider than its words lies over
  its neighbours' room; readings in a table's cell are not drawn; vertical writing is still set across (the store
  page says so). A highlight made earlier in a chapter with readings was counted with the readings in the text: it
  is looked for again by its own words (core Refind, as a PDF's are), and is found unless its words themselves held
  a reading, in which case it stands some letters off until it is made again.
- **17. Keys typed before a field has them are kept (`EarlyKeys`, `typedAtOnce`).** The window tells every key to a
  small keeper before anything sees it and again when nothing took it; a field that is opened asks for the keys the
  moment it is placed, asks until they have landed, and then takes what was typed since it began to open. Go to a
  page, the note's box, Find, the shelf's search, a collection's name are that one way. (The PDF's own Go to box is
  the PDF helper's; `typedAtOnce` is there for it.)
- **18. Find.** The list opens where it was left, the place gone to last marked. After going to a place the page
  says "Place 6 of 41" with the one before and the next a press away; F3 and Shift+F3 do the same.
- **19.** "All are right" in Check details has Undo. Ctrl and +, Ctrl and -, Ctrl+0 make the text larger, smaller
  and as it came. The way out of a book is "Back to your books" everywhere.

Found while doing this, same classes: the bar a mouse brings went after its time while the way back's chip (or
Undo) stood over it, so the chip dropped to the page's foot from under the pointer reaching for it (this was
`thePlaceIsKeptAfterAJump` failing one run in three: the press landed where the chip had been); the bar now stays
while such a chip does, and the keys are the page's again when the chip goes. A page that answers the keys
(`listKeys`) takes Space and letters only while the page itself has them, never from its own search field (a space
typed in All highlights' search was taken for a screen down).

**Tried** (2026-12-25, made-up books, the real screens drawn off-screen at a computer's size, clicked, keyed and
typed; no window, no phone): `WalkTwoFixesTest` (15), `KindleLifeSpeedTest`, `WalkTwoCoreTest` (5), and the tests the
walk changed (`WalkOneFixesTest`, `BigLibraryWalkTest`, `ReaderHandsTest`); `:eubooks-core:test` and
`:eubooks-desktop:test` whole, none failed; the phone app compiles. At 423 books and 5,010 highlights, one book
holding 334, the longest stretch in which the window does not answer, in milliseconds: the first press of Search 16
to 75 (was 247 to 354 before the field was made ahead); a letter typed in the search 7 to 78; 423 books marked as
read 23 to 76 (the walk: 736); taken back 18 to 34 (1,174); put in a collection 22 to 30 (295); the book with 334
highlights opened 20 to 33 (222); Find opened 21 to 43 (308); a letter in Find 18 to 38; a page turned 21 to 29;
All highlights opened 20 to 34; every book opened in it 52 to 73; a screen down 17 to 32. The ranges are over six
runs, some beside other builds. One press stays over a tenth of a second on this stage: the first book opened after
the program starts, 88 to 163 whatever the book (the reading page is made for the first time); the test holds it
to a quarter of a second.

**Never tried**: a real phone or window, an emulator, a book of Jim's. The phone's list of apps that take a word
(`MainActivity.lookUpApps`) and the start of the one chosen by its own name are compiled only, as is the phone's
side of the one line of chips. `EarlyKeys` is tried on the stage, which hands keys as the window does, not in the
window. Readings were looked at in one picture of one made-up line (`walk2-15-readings`), with no Japanese book.
Not done: the way back is not kept across closing the book; the "Place 6 of 41" chip stands over the page's last
line while the way back's chip is under it. In PDFs the same findings (the click that waits, the note box and Go
to, the same words twice, the way back) are the PDF work's, done there with these pieces (`PageTurner(onZone)`,
`typedAtOnce`, `Highlights.join`, `HandOver`); see the PDF section.


### Nothing written, marked or placed is lost (2026-12-26, after the third hostile walk)

The third walk left thirty findings. Eleven of them lost something a person had written, and they were not eleven
mistakes: a write was taken to always succeed, a row said everything when one thing had changed, a book was its file's
bytes, and an act had no way back. These are the rules since; `core/Keeper`, `core/Marks`, `core/TextPrint`,
`shared/Board` and `shared/NoteBox` are where they stand, and there is no second way beside them.

**Writing.** Every write can fail (a full disk, a folder shut). eubooks writes its own files one way, `Keeper`: places,
highlights and notes, what is said of a book, settings, what Kindle's page keeps, a note half typed. It never throws.
What the disk refuses is held in its order and tried again before anything newer, every three seconds and at every
write; the page goes on. The person is told once, over the page they are on (`BoardOver`), why and what to do, and once
more when everything is kept again. Closing the window while something is still held asks first. A file given to eubooks
that cannot be kept is said not to have come, and can be given again; nothing half taken stays.

**Who said what.** A row carries its highlight whole, as ever, and since now names the facts it says (`says`: colour,
note, place, gone), who says them when it is an import (`by`), the notes that stood then (`over`) and, for one that was
joined, what it became one with (`into`). `Marks` works a highlight out of all its rows, fact by fact:
- a colour, a place, a removal: the one said last. A device says each later than anything it had seen of that highlight
  (`Store.put`, the only way a row is written), so a clock ahead wins nothing against what was done knowing it;
- a note is words and is not outvoted. It takes the place of the notes that stood when its box was opened and of no
  other. Two written apart are put together by lines where the note both began from is known (`Merge3`); what collides
  is kept, one under the other, and the list says "Written on two devices at once";
- a removal takes along the notes it had seen. A note it had not seen keeps its highlight, which says so; where the
  highlight had become one with another, the note goes on to that one;
- what an import brings stands only where the person said nothing: an emptied note stays empty, a place given by hand
  stays, one removed stays removed. When a Kindle book goes into another copy, the person's own words go along.

**An older eubooks beside a newer one.** Its rows are read as they are: which one thing each changed is worked out from
the row it was copied from, and where that cannot be told, the reading that loses no words is taken. It in turn reads
only the newest whole row, so where that is not how a highlight stands, the newer one writes a row that says how it
stands and claims nothing (`Marks.toTell`). What the older one sees: notes put together, highlights that came back. What
it cannot do: empty a note it had never seen written; the words are kept. A clock ahead still wins on the older one
itself. Files of the released versions are read as they are, and nothing in them is rewritten.

**Which book.** An id is still the file's bytes. The text is known too, by 64 numbers made of its letters (`TextPrint`,
made behind the shelf once a book). When a book has something kept and no file here, the file whose text is the same
(half of the numbers shared or more) is that book: highlights are found in it by their words, then nearly (as Kindle's
are), the place by the words that stood there, and what was said of it (read, its names, its collections) holds. The two
are tied by a row eusync carries (`found:`, in the state journal), so every device knows; "It is another book" on the
book's page undoes it for good. Between an eighth and a half, or where there is no mark of the old text and its name
alone agrees, the shelf asks: "The same book?". A highlight whose words stand nowhere in the new file is listed as not
placed. A book whose file is simply not here stands at the end of All highlights with everything in it, searched and
exported like any, saying so; "It is one of my books" ties it by hand. With both files on another device, both show the
same highlights; neither file is ever taken away by this.

**The way back.** What takes something away or changes many at once either asks first (Not my copy; Not wanted, which
takes a book off every device) or has Undo (removing, joining, a place given by hand, a colour on many, which copy a
Kindle book is), and Undo stands over every page of eubooks, so leaving the book leaves it. A joined highlight keeps
Kindle's date, location and "from Kindle"; Kindle's own words are shown under a highlight that stands on others, and it
can be given another place at any time.

**Half typed.** A note is on the disk a moment after each letter (`drafts.json`). Closing the window, the phone ending
eubooks, a power cut: the shelf says a note is kept, and the book opens with it in its box, with what it would have
replaced.

### The fourth walk: what counts as a person's wish (2026-12-26)

Twenty-one findings, and again a few causes. eubooks still took things for a person's wish that were none: a file's
date, a folder's contents, letters that look alike. The rules since, each in one place:

**A book taken off, put back, replaced** (`core/BookCarry`). A book leaves a library or comes back to it only by what a
person did with that very file, and that is written down: ADDED, TAKEN OFF, or REPLACED by another file of the same
book. Taking off and replacing name every adding they knew of (`over`); an adding none of them knew of stands. So no
clock decides between a removal and a book, and no file's date counts.

| What stands in the folder | What is concluded |
|---|---|
| a file is not there | nothing. It is brought back when another device has it, and is taken off nowhere |
| the folder is empty, not there, or another one than the books stood in | nothing at all. Nothing is read out of it and nothing is brought into it; the shelf and Settings say so, with "Bring my books here again" for whoever emptied it on purpose. The folder is not made anew in the place of a disk that is away |
| a file this device had, taken off on another | it goes (the wastebasket on a computer), whatever its date, and the shelf says which |
| a file this device did not have, or had taken off itself | a person put it there: added |
| a file that was here and is not, while another file of the same book is | replaced by that one. Which file is the same book is known by its words, a moment after they are read, or the person is asked; until then the missing one is not brought back beside the new one |
| the same file under another name, or twice | that one book. One of two such files removed is one file removed |

On the other device the newer file comes, and the shelf shows it alone. The older file there is NOT thrown away: it is
out of the shelf's sight, named on the book's page, where it can go, or be said to be another book (then both stand
again, everywhere). Removing the book removes it with every older file of it. A DEVICE STILL ON AN OLDER EUBOOKS writes no
`over` and no "replaced". From that silence NOTHING is concluded. Among rows of the older one alone the newest stands, as
it always read them; of an adding made by today's, its removal counts only where there is no other adding it can have
meant. So beside an older one, whatever its clock, the worst is a book that comes back, never one that goes. Where the
newest row says "taken off" of a book that stands, today's says "added" once more, so the older one reads the same.

**Notes** (`core/Marks`, `Store`). A note the person has not been shown is never joined over, dropped, or taken for
another by its letters. The box of a joining remembers which notes it showed when it opened, half typed for days too: a
note that came since goes on to the new highlight. Remove takes the notes that were on the page, and one's own. A removal
is held against what ANY removal since the highlight last stood had seen, so what its own writer removed does not come
back because somebody else removed it too. A highlight that stands only for a note that came after its removal is kept
by whatever the person does with it (a colour, "in the right place", a note, also an emptied one). Two notes are one only
when they are the same words. Undo of a joining gives each highlight its own lines, with those written on the joined one
since (`Merge3.share`).

**Kindle** (`core/KindleImport`, `KindleTransfer`, `Placer`). Where a highlight stands decides before its words do: the
same words at three locations are three highlights, and two of one export are never one. Repeated words go to their
places in the order of their locations; fewer than forty letters that stand in several places are always "to check".
Of several exports the newest says a highlight's colour and note, and that arrives in the book wherever the person has
not touched that colour or note here. It takes the place only of what this device's own files show to be older, so a
device that never saw the newer file does not put the old note back. What was deleted on the Kindle stays here (an
export does not say it), and an ending made shorter on the Kindle shows only through the e-reader's own file. "Undo"
after "This is my copy" takes the highlights out of that book again; what was written on them meanwhile waits with them.
Clippings of a Kindle set to Japanese or Chinese: the page's number stands before its word, and the kind may stand in
the second piece or be missing (the form is that read by a
[published parser made for such files](https://github.com/kanjieater/Smart-Japanese-Kindle-Highlights); no real file has
been tried here).

**Another edition** (`core/Refind`). Words are looked for in the whole book, and what stood round them decides. Words
that stand in several places are sure only where their surroundings are as they were and no other place's nearly so, or
where they stand as far from a sure highlight of the same chapter as before; the rest are shown at the likeliest place,
"to check", and "It is in the right place" (in a PDF's list too) settles that. A highlight with no place in the open
edition answers no press.

**The disk refused** (`core/EpubWriter`: `CantWrite`). A failure to write is never a fault of the book's and never
"done": the book says "Not ready yet", why, and is tried again by itself and at a press; verdicts of that kind kept by
the eubooks before are looked at again. A file in "From Kindle" that could not be kept is read a minute later.

**A ceiling for very long chapters** (`shared/Layout`: `LaidText`). Words measured for the page take some four hundred
bytes a letter, outside Java's memory on a computer. At most 220,000 letters are held measured, over all chapters and
text sizes; a page keeps where its lines begin and end, and its paragraphs are measured again when they are looked at.
What was let go is given back every half million letters. A paragraph over 12,000 letters is set in stretches.

**Which device this is** (`Store.deviceId`). A home folder copied onto a second computer brought the first one's name
along, and each wrote over the other's journal. The name is kept with a mark made of the machine's own id (which no home
folder holds). On a machine that has no mark where another has, a new name is given;
the copy reads what the first wrote as the first's, and keeps its place in every book. THE FIRST START after the update
marks whichever machine it is, so no device is made new by it; where the id cannot be read the name stays, and where it
became another (a system put on anew) the device counts as new and all its old rows are read as ever. The mark is a
one-way hash with a word of eubooks' own before it and stands in `settings.properties` alone; a home used from two machines in turn keeps one name on
each. Two computers that were copied from one another BEFORE this version both take the old name as their own and are
not told apart: on one of them, delete the line `device=` and those beginning `deviceOn.` from eubooks'
`settings.properties` once.

**Words chosen with the keyboard alone**: F7, in books and PDFs. Arrows go from word to word and line to line, Shift
reaches, H highlights, N writes a note, Escape lets go; it is in the list of keys.

**What was tried, and what was not** (2026-12-26). Each finding has a test in `WalkFourCoreTest` or `WalkFourFixesTest`,
and each mend taken out makes its test fail. The upgrade was proved with 37869a54's own classes: its library opened by
today's and by itself again, equal; two devices updated one after the other; and forty and sixty mixed runs of both
versions beside each other, clocks up to a day apart, books put in and taken off. The one book lost there 37869a54 had
thrown away itself (taken off and put back at once with its old date; its file is in the wastebasket). What was
open then (the speed, and the phone by touch) is under "The phone by touch" and "How quick it is" below. No real Kindle
file in any language has been tried.

### The fifth walk (2026-12-26)

Eight causes, each a rule made whole:

- **One adding in two journals is one.** A device that gets another name keeps what it said under the old one there, and
  its own copy of its shelf journal goes by its name (`shelf-<device>.jsonl`). Where an adding was written out twice
  already, what ends the one ends the other: books taken off are no longer on their way again.
- **A note in an app's export belongs to the highlight named right before it**, where that is long enough to reach the
  note's location: the export says only where a highlight begins, and its note stands at its end. What our own example of
  the form shows (highlight 7, note 9) is all we have; no real export has been tried. What an entry is, is the word it
  begins with, and its page and location are the last ones with a number, so a chapter called "Highlights of the Year"
  is no highlight. Where Kindle gives pages and no locations, the same words on two pages are two.
- **A word marked inside a marked sentence is a second highlight**; made longer or shorter is only what keeps its
  beginning or its end. A note written again on the e-reader is the newest one, where one highlight stands at that place
  (with two, whose it is cannot be told, and both are kept). Kindle's line that the publisher's limit was reached is
  counted and said, and is no highlight.
- **Books that come while the library cannot be written wait, whole**, and Settings names the disk; they were called
  damaged and fetched again and again.
- **A library with none of its books in it is away**, also when something else lies there (made narrower by the sixth
  walk, below); a folder that is gone is not made anew for one book given to eubooks: that is said, and the book is not added.
- **One highlight made longer on two devices at once is one** (`Marks.toJoin`): the longest stays, over all the words
  either had, with the note once. The same for one put back on one device after the other had made it a part of a longer one.
- **Undo of a joining** gives what another device wrote on one half to that half alone.
- **Tab** goes on from the note to its buttons.

**What goes on behind the shelf moves nothing** (2026-12-27). "Making N books ready" and "N books on their way here" stood
over the shelf's buttons, and as the line went everything under it jumped up: of 25 presses made on purpose just then, six
were lost. The line stands at the shelf's foot now. "Check details", opened while books are still being read, takes in
those that come after. The shelf's order is made once and asks the disk nothing; it was made at every letter typed.

Tried: a test for each, and each mend taken out makes one fail (since 2026-12-27 the third walk's too: where two guards
hold one rule, with both out); 1,500 made-up runs of joining on two devices; the
upgrade proof once more on these classes.

### The phone by touch (2026-12-27)

A guarded walk on the emulator, offline, from the app of 37869a54 to today's. Seen in pictures or in eubooks' own files:
the highlights, note and place of the older app stand after the update; a page turned by a tap, a swipe, a swipe back, a
slow corner drag and six quick taps; both volume keys; two highlights joined and taken apart by Undo; a PDF turned and
highlighted; the share card; every row there after a kill; and the older app put back reads today's data.

**It found one fault, called mended before from a drawing on the computer**: with the phone on its side and its keyboard
up, a note's Keep and Cancel lay under the keyboard. 122 dp are left there, an `AlertDialog` with a field takes 190, and
Android lets it run on, where a computer's test window squeezes it. eubooks' boxes with a field are now the family's
`EuFieldBox` (docs/FAMILY_UI.md §7), whose buttons go beside the field; `LowBoxTest` measures them against what is left,
and holds that no `AlertDialog` here has a field in it.

A second walk saw it mended: Keep and Cancel over the keyboard for a note, a collection's name and a PDF's note, and the
words standing when the phone is turned with the box open. A note half typed stood on the disk while it was typed and
when eubooks was ended, came back in its box, and was kept; the same through turning, Home and a force-stop, where the
shelf says it is kept. A swipe up or down left the page where it was; with the volume switch off, the keys are the volume's.

### How quick it is (2026-12-27)

Judged with nothing else running (load 1.4 to 2.5), 423 books and 5,010 highlights, against the version of 24 December
(37869a54) on one stage, three rounds each in turn. Twenty-two presses together: 994, 957 and 873 ms then; 1,319, 875 and 866 now
(the first run of the three was slower, cause unknown). Every press's median is under 80 ms in both but one, the first
book of a session: 144 ms in both. More than half of that was Java loading the reading page's code on the window's own
thread; it is loaded behind the shelf now, on another (`makeReaderReady`).

### The sixth walk (2026-12-27)

It found nothing typed lost, and one fault made by the fifth's own mend.

- **Away is the disk gone, not the books changed.** A folder tidied by hand (its books deleted and another put there, or
  every one replaced by a newer edition) was called away for good, and books stopped being carried without a word on the
  shelf. The folder is known by itself now: by a book that stood in it, by being the same folder on the disk as when one
  did (its number in the file system, kept in `library-place.txt`), or by newer editions of its books. So a tidied folder is there: its
  new books are carried, the editions are read as replacements, and those deleted in a file manager come back, as ever.
  An emptied folder is there too: nothing is concluded from it, and it takes a book. Another folder of its name is
  not: that is said on the shelf, over the books in it, with "Bring my books here again".
- **A Kindle export with pages and no locations** keeps each note on the highlight named before it (its page, or the
  next where the highlight is long). This rests on the order an export has where it names locations, and on made-up
  files: no real export with pages alone was seen.
- **Of a long highlight and a short one named after it, the long one's note goes to the long one.** One that has its note
  already gives way, and one that hardly ends at the note's location gives way to one that does. In My Clippings, a note
  written again after its highlight was made longer is the one note, the newest.
- **A finger up or down the page turns nothing**; to the side, or slantwise by the corner, it turns.
- **A held volume key is one page.**
- **Undo of one's own lengthening**, after another device had made the same highlight longer and the two became one, takes
  one's own words back and leaves the other's.

### Plain rules (2026-12-28)

Jim, 28 December: "its just history of last opened… just do the simple, logical thing." Rules nobody asked for went:

- **The books last opened** stand at the shelf's foot (`shared/Backlog.kt`): every opened book, newest first, the newest
  larger at the left with its name; the row scrolls sideways and a press opens the book where it was left. The card
  "Go on reading" at the head is this row now. A read book wears a small grey tick on its cover and its list line.
- **No judging of reading.** Counting pages and minutes to decide whether a book "is being read" (`Reading.counts`) and
  "Not reading this", which only undid it, are gone. Old `reading` rows stay in the state files, read by nothing.
- **The reader's bar** is shown and put away by a click or tap in the middle of the page; on a computer it is also there
  while the pointer is at the top or the foot of the window. No timer shows, keeps or hides it. Escape and Back always
  leave the book; "Where you were" stays at the head of Contents.
- **Add a folder of books** walks the whole folder; it used to stop silently eight folders down or at 20,000 files.

Tests: `ShelfFootTest`, `PlainRulesTest`, `ReadingTest`; pictures of the shelf looked at (computer, phone, phone on its side).

### Three reader faults a tester found (2026-12-29)

A link that is only "#place" lost its chapter's file as the chapter was read (`Epub.kt`), so a tap on a note's number
did nothing where the notes stand in the chapter's own file: every book made of a PDF, many EPUBs. The release of
2026-12-27 has it. A bookmark or a place kept by a PDF's page stands where that page begins in the made book
(`PdfPlace.inBook`, the "pg-N" marks); a place kept in an earlier making of the same PDF is left alone only while its
words stand there, else found by them, else as far through (`Store.within`).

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

## Starting again (2026-12-30)

Settings › Library › "Start again with an empty library", asked once (`shared/StartAgain.kt`). The books, "From
Kindle" and what eubooks kept of them (notes, places, state, covers, `kindle/`, drafts) go by moving into
`Set aside <date>` in the library's folder; what is made from the books is deleted; the person's own folders and other
files there stay. The device gets a new name among the devices. A stop in the middle is finished at the next start.

With books carried it is so on every device. In a carry folder nothing is deleted by being missing, and rows of what was
removed stay, so a START is written (eu-common `FreshStart`): a file `fresh/<time>-<4 letters>`, and all that is said
after it stands in folders of its own (`notes/<start>/`, … `files/<start>/`). A device that carried before that start sets
its own aside and is empty when it next looks, with no book open; one that first carries after it keeps its books. Old
pieces of books are emptied at once, old lines when every device that wrote them has started again. An eubooks from
before this looks into no such folder: it keeps what it has, sees nothing new and gives nothing, until it is updated.
Not carried: this device only. Not tried on a phone or a real Drive.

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