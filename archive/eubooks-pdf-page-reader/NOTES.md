# NOT ACTIVE: the notes of the archived page reader

This is the section "A PDF is its pages" of `docs/EUBOOKS.md` as it stood when the page reader was moved here (see README.md). It describes code that is no longer part of eubooks.

#### A PDF is its pages (2026-12-23)

Jim, 2026-12-23, with his own library on the computer: "pdfs that looks lovely, book views, got butchered to be unreadable
disgusting messes of text broken up on lines in weird ways … and the pdf i brought in i can still open and read wonderfully."

**What was wrong.** Since 2026-12-20 a PDF was *opened* as the text eubooks sets from it (`PdfBook`: letters taken out with
PDFBox, lines guessed into paragraphs, written as an EPUB of our own in `read/<hash>.epub`). The pages as printed were one
switch away under "Aa", off unless switched on, and shown through the reflow engine as plain pictures: no words to choose,
no search, a fixed 1600 px picture. The file itself was never changed; only what was shown was wrong.

**Now.** A PDF is shown as the pages its author made, always, unless the person asks otherwise. Nothing is imported again:
the file in the library is the book; the text set from it is a copy eubooks keeps for the shelf's title and cover and
for "Read as flowing text", and no longer what opens. A PDF just added opens at once (its pages need no making ready).
The old switch (`printed.<book>`) is no longer read.

- **Files**: core `PdfText.kt` (the words under a page, the white round a page, a place by the page), core `PdfSource.kt`
  (what a PDF library gives: now also a page's size, links, the PDF's own page numbers); shared `PdfPages.kt` (how a
  platform draws a page, the choices, the open PDF and what it holds), `PdfView.kt` (where pages lie, zoom, the hand),
  `PdfReader.kt` (the reader round it). Beside the reflow engine, not in it. Hooks in `Reader.kt`: `ReaderScreen` sends a
  PDF there; `ListSheet`, `FindSheet`, `SelectionBar` and `HighlightBar` are shared with it.
- **Drawn by**: PDFBox's renderer on the computer (`PdfDesk.kt`), Android's own `PdfRenderer` on the phone (`PdfPhone.kt`;
  no permission). A part of a page is drawn straight into a picture of the size asked for (`PagePainter.paint`), so the
  memory used is that of what is seen, whatever the closeness.
- **Sharp**: a page is drawn at the very pixels it is shown at (laid pixel on pixel, nothing smoothed) up to 2400 px on
  its longer side (1800 on the phone). Closer than that, only the part in the window is drawn again at that closeness
  once the hand rests, over the page's own picture, which stays under it meanwhile.
- **Memory**: drawn pages are held up to 160 MB on the computer and 72 MB on the phone, the least lately shown going first;
  two close-up parts at most (8 and 4 megapixels); the words of 24 pages. Everything that reads the file runs off the main
  thread, in two lanes of one thread each (one draws, one reads words). On the computer a picture's dots live outside
  Java's own memory and Java does not tidy them by itself (the first test run was ended by the system at 7 GB): a
  picture that leaves the ones held is given back by hand (`PagePainter.release`), two seconds later, or sooner once
  64 MB of newer ones wait behind it, so the window is never drawing one that is gone. At most three pictures wait to
  be written to the cache; pages turned faster than that are not kept that time (this queue was the second thing
  with no bound). **Measured, 2026-12-24, made-up 600-page PDF, this computer**: a page drawn 1000 px wide in 20 ms on
  average, a part at 8 times in 28 ms, the first page of the file shown 0.1 to 0.5 s after opening; pictures held and
  waiting at most 217 MB (held to 240). The whole program, all 600 pages drawn 1200 px wide, read and cached under
  `-Xmx160m`, stands at 540 to 590 MB from page 100 to the end: some 230 MB is Java, Compose and PDFBox before the
  first page, up to 160 MB Java's own memory, the pictures up to 240 MB. The test holds it to no growth between page
  200 and page 575 (under 120 MB) and under 800 MB at any moment. **It was not so until the lanes got threads of their
  own**: runs stood anywhere from 550 to 1000 MB and one grew from 547 MB at page 200 to 799 MB at page 575. Measured
  by kind: Java's own account of itself (native memory tracking) was flat at 250 MB, the pictures held flat at 240 MB,
  and the rest was the C library's: asked to hand back what it had spare, it returned 350 to 440 MB at once. The
  drawing ran as one-at-a-time turns on the shared pool, so on three or four threads in turn, the C library keeps a
  store of memory for each thread, and each store kept the 8 MB pictures given back to it. With one store for all
  (`MALLOC_ARENA_MAX=1`) or big blocks always handed straight back (`MALLOC_MMAP_THRESHOLD_`), tried only to find the
  cause, the same run stood at 450 to 550 MB. The mend is ours and needs no setting: each lane (draw, words, keep) is
  one thread of its own (`PdfDoc.lane`), so a lane's next picture takes the room its last one left; the thread ends
  half a minute after its last work.
  A third thing
  without a bound was found the same way: the PNG bytes Skia hands out for each page written to the cache were left to
  Java's tidying (the program stood at 1040 MB); they are closed now. Under the phone's bounds, run on the computer,
  pictures at most 97 MB, held to 112 (`PdfPagesTest`).
- **Kept on disk**: fitted pages as PNG in the app's cache (`~/.cache/eubooks/pages/<book>/`, the phone's cache folder),
  up to 300 MB on the computer and 100 MB on the phone, the least lately shown going first. Never in the library or in
  what eusync carries.
- **Fast to turn**: the pages before and after are drawn as soon as the open one is.
- **Views** ("View" in the bar; `pdf.properties`, this device's): **One page** fitted (the default), **Continuous** (the
  page's width, scrolled), **Two pages** side by side with "First page alone" (on, so facing pages face). **Zoom** (100% is
  the whole page in the window): Zoom in and out with Ctrl+wheel, two fingers, Ctrl + / -; **Fit page** (Ctrl+0); **Fit
  width** (Ctrl+2: the page's width the window's, from its top; Space then moves down it and turns at its foot); a
  drag moves a page looked at closely; **Rotate** left or right by a quarter. A double click (a mouse) chooses the word,
  as in any book, and does not zoom; a double tap (a finger) goes close to the column under it and back, as in every
  PDF reader on a phone, where an EPUB has no zoom for it to be at odds with (decided 2026-12-24 after the hostile walk). **Cut the white margins**: off,
  each page, or the whole book (one box for all, so nothing jumps), found from a small picture of the page so drawings and
  scans count. **Page turn**: curl, slide or none for a fitted page (the family's `PageTurner`, drawing page pictures).
  **Paper**: as printed (the default: the page is the author's, on the app's dark ground), dark (light turned to dark with
  each colour's hue kept, by a colour matrix: photographs come out wrong), sepia.
- **The wheel**: fitted pages, one push is one page however many events it sends; a page looked at closely is moved, and
  turned only by a new push at its edge; continuous reading glides.
- **Words on the page** (`PageText`): the letters' own boxes from the PDF, put in reading order (columns one after the
  other, a word cut at a line's end joined again). Choosing by a drag (a mouse) or a hold (a finger), then Highlight, Note,
  Copy, Look up, Search, as in any book; a click alone never highlights. Find marks every place on the page. The PDF's
  links are followed (inside: to the page; outside: offered to the person's browser), its outline is Contents, its own
  page numbers ("iv", "12") are shown and taken by "Go to page".
- **Places, bookmarks, highlights are by the page** (`PdfPlace`): the same rows as any book's, the page written where a
  chapter is (raised by 1,000,000) and a highlight's range a place in that page's words, with the words themselves. So
  they are carried like any book's; another device, which reads the PDF with another library, finds a highlight by its
  words on that page or the ones beside it.
- **What an earlier eubooks kept** (a place, highlights, what a Kindle import placed) says a place in the text set from the
  PDF. It is found on the pages by the printed page that text remembers, then by its words there and on the two pages
  each side; words of twelve letters or more are looked for through the whole PDF. What is not found stays in the list,
  marked "Not found on this PDF's pages", and is never dropped or rewritten.
- **A scan** (no words on any of a dozen pages through it): read as its pages like any PDF; Find, the list of highlights
  and View say plainly that there is nothing to search, choose or highlight. No text recognition.
- **Read as flowing text**: at the foot of View, with what it is ("a rough setting made by rule: lines may break in odd
  places, and tables, formulas and the page's design are lost"). While it is open a line over the page says so and "The
  pages" leads back; the place is the same place both ways.
- **Not done, or only in part**: letters that stand another way than the page is shown (a table printed sideways) cannot
  be chosen; a selection does not run from one page to the next; a table is read as its gaps fall; the phone's side
  compiles and holds its bounds in a test on the computer but was never run on a phone or an emulator, so Android's
  renderer, the pinch and the finger's hold are untried; nothing was seen in a real window either, only off screen
  (`PdfSceneTest`: every view, paper, the margins, a highlight made and removed, a long book's contents, search, go to
  page); forms cannot be filled; a PDF with a password is not opened. On the computer a scan stored as JBIG2 is drawn through PDFBox's own
  reader for it, `jbig2-imageio` 3.0.4 (Apache License 2.0, in the build since 2026-12-24; tried on one page whose
  JBIG2 stream is written by hand in the test, never on a real scan). JPEG 2000 has no reader we can ship (the one
  there is carries a licence a public project should not): the page's pictures are asked how they are stored, and a
  page with such a picture says so over the page ("Page 12 holds a picture stored as JPEG 2000, which eubooks cannot
  draw on this device yet: that part is left empty") instead of coming out empty without a word (`PdfSource.undrawn`).
  Android's renderer draws both.
- **After the hostile walk (2026-12-24, finding 5)**: the bar says the page ("Page 1 of 12", "1 / 12") and never a
  percent; a PDF follows any book's rule for reading (core `Reading.counts`: opened and turned once is a look and does
  not put it under "Go on reading"); the keys are any book's (Ctrl+L, Ctrl+G, Ctrl+D, Ctrl+C, F1, F11, Shift+Space) and
  the keyboard is the page's again whenever nothing is open over it; Escape closes what is open (Go to a page, a
  note, a meaning, a sheet) and never the book under it; Back and Escape never jump back to where the person came
  from (the "Back to p." chip alone does, and goes with the first turn or after eight seconds); a note given up
  leaves no highlight, its dialog shows the words and has the keyboard; View says Zoom, Fit page, Fit width, Rotate.
  The shelf's "Making N books ready" no longer counts PDFs: they open at once. Their flowing text is still made
  quietly behind the shelf, because the shelf's title, authors and cover and the placing of Kindle highlights are read
  from it; making it only when "Read as flowing text" is first asked for was not sound without moving those (`PdfWalkTest`).
- **After the second hostile walk (2026-12-24, the findings marked P)**, each built on the one piece any book uses, none
  written twice: a removed highlight says "Highlight removed" with Undo for nine seconds, on the page and in the list
  (5); the sides of the page are `zoneBack` and `ZONE_NEXT` of Reader.kt and are handed to the page turner, so a
  mouse's click there turns at once and two quick ones turn two pages (7; the next page's side was a fifth of the
  width in a PDF and two fifths in a book); a note typed is kept by Escape, Back or a press beside its box, which say
  "Note kept.", and only Cancel lets it go, and a highlight made to carry a note is made when the note is kept, not
  before (3); words chosen over highlights become one with them (core `Highlights.join`, asked with the highlights as
  they lie on the page, wherever they were made), and Remove takes exact twins from before with it (13); the Go to
  box and the note's box keep what is typed before they have the keys (`typedAtOnce`, 17); while "Back to p." is on
  the page Escape and Back take it, it goes with the first page turned or after eight seconds, the place stays at the
  head of Contents ("Where you were: p. 12") until used, and a page still turning is turned before a jump, so Home
  straight after a turn offers the page turned to (4). Two more of the same sweep: the list of highlights reads where
  each one lies while the sheet is composed and hands the list plain values (a worker's finds since were not seen
  inside the list), and nothing a worker finds is written by the worker; the page asks for the keys until it is seen
  to have them. Look up hands its word over through `handOver` alone, which asks first (1); the bar stays while the way
  back or an Undo stands over it; the places found are a press away ("Place 3 of 41", F3 and Shift+F3, Find opens where
  it was left, 18), and a page turned puts them away; a jump inside the pages already shown offers no way back; while
  "This is the last page" stands for its moment in the chip's place, Escape still goes back (a book too); a highlight
  pressed in the list has its bar on its page (the page's change had closed it). Every sheet of a book or a PDF
  (`ListSheet`) answers the list keys and shows a scrollbar on a computer. The PDF library is no longer told "from page 0" (it warned at every PDF opened). (`PdfWalkTwoTest`,
  `PdfPagesTest.thePdfLibraryIsAskedForAPageAsItExpects`.)
