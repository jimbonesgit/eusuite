# NOT ACTIVE CODE

**Nothing in this folder is compiled, tested or shipped. It is not part of eubooks.**

Written by AI helpers on 2026-12-23 and 24 **in place of the actual request**. Jim asked for a PDF turned into a
proper ebook: chapters and sections found, the text set anew, contents, notes, everything the reader does with an
EPUB. The first conversion was poor. Instead of mending it, this separate page reader was built: a second reader
inside eubooks that showed a PDF's printed pages, with a View menu, settings and rules of its own. Jim never asked
for it.

The request itself was mended on 2026-12-28 (`eubooks-core/.../PdfBook.kt`): a PDF now opens in eubooks as the
book made from it, in the one reader, and "The original pages" hands the file to the person's PDF reader.

## Why it is kept

**As a lesson: a complaint is mended, never replaced.** When what was asked for comes out badly, the work is to
make that good, not to build something else beside it.

**In case parts are useful later.** What it does well:

- **Page drawing lanes and memory bounds** (`PdfPages.kt`, `PdfDoc`): everything that reads the file runs off
  the window's thread in lanes of one thread each (draw, words, cache); drawn pages are held up to a budget of
  bytes, the least lately shown going first; a page looked at closely is drawn only where it is seen.
- **Zoom and pan** (`PdfView.kt`, `PdfViewState`, `PdfSurface`): two fingers and Ctrl+wheel zoom about the point
  under them, a double tap goes close to the column there and back, a drag pans; one page, continuous or two
  pages; margins cut away by what is printed; the page as printed, dark with hues kept, or sepia.
- **Words on the page** (`PdfReader.kt` with core `PageText`): choosing words where they are printed, by touch,
  mouse or keyboard alone; find in the pages; highlights and notes kept by the page and drawn on it.
- **Measured figures** (`tests/PdfLongBookTest.kt`, and the note at `PdfDoc.lane`): 600 pages drawn and read
  under a 160 MB heap with the whole program's memory flat, and why a lane must be one thread of its own.

## What it was

| File | Lines | What |
|---|---|---|
| `PdfReader.kt` | 906 | the page reader's screen: bars, menus, contents, find, highlights by the page |
| `PdfView.kt` | 544 | the view: sheets, zoom, pan, turning, paper tones |
| `PdfPages.kt` | 376 | `PdfDoc` (drawn pages, their words, the lanes) and `PdfPrefs` (`pdf.properties`) |
| `tests/` | 710 | `PdfSceneTest`, `PdfWalkTest`, `PdfWalkTwoTest`, and `PdfLongBookTest` (the two tests of `PdfPagesTest` that measured `PdfDoc`; the rest of that class tests how a PDF page is read and drawn, which is live, and stayed) |

They lived in `eubooks/src/main/kotlin/com/eumeter/eubooks/shared/` and
`eubooks-desktop/src/test/kotlin/com/eumeter/eubooks/desktop/`. Added by `ef8381ca` (2026-12-24). Moved here by
the commit that added this README (`git log --diff-filter=A -- archive/eubooks-pdf-page-reader/README.md`); the
last commit on main with it in place is `139a7866`. It last built with every test of its own passing at `d4b1708c`,
the commit before the conversion was mended (the new conversion cuts chapters elsewhere, which its tests of a place
kept by the page did not expect).

The same commit took out of `Reader.kt` what led into it: the route to `PdfReading`, the "as its own pages"
switch in View, `PdfFlow` and `FlowingNote`, and the older `PrintedPages` path (a PDF's page pictures behind the
made book). Those were lines inside a live file and are in that commit's diff, not in this folder.

## What in the live code it depended on

To build it again it needs, from eubooks as it stood at `d4b1708c`:

- `shared/Store.kt` (`Store`, `Shelved`, `Place`, the notes), `shared/Host.kt` (`BooksHost`, `host.pdf`),
  `shared/Reader.kt` (the bars and lists it shared, `TurnStyle`), `shared/PagePainter.kt` (a page as a picture);
- eubooks-core: `PdfSource.kt` (`PdfSource`, `PdfOpener`, `PdfLink`), `PdfText.kt` (`PageText`, `PdfBox`,
  `PdfPlace`, `PdfMargins`, `PdfMark`), `Epub`, `BookFind`, `Annotation` and the rest of the notes' model;
- the glyph and picture sources: `eubooks-desktop/.../PdfDesk.kt` (PDFBox), `eubooks/.../PdfPhone.kt`;
- eu-look (`EuTopBar`, `EuSwitchRow`, `EuChip`, …) and eu-common `SafeFile`;
- its tests: `Stage.kt` and `PdfFixtures.kt`, which stayed in eubooks-desktop's tests because live tests use them.

All of those stay in the live code: eureferences' PDF reader stands on `PagePainter`, `PdfSource`, `PdfText` and
`PdfDesk`/`PdfPhone` and was asked for.
